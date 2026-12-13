package com.bivaydi.premium.carbar

import android.content.Context
import com.bivaydi.premium.core.vehicle.adb.LocalAdb
import com.bivaydi.premium.core.vehicle.adb.SystemBarKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** "Aracın kontrol çubuğunu gizle" seçenekleri. Kapalı ↔ Tam ekran kapalı; Yalnız bivaydi'de ↔ Tam ekran açık. */
enum class SystemBarMode(val label: String) {
    OFF("Kapalı"),
    APP_ONLY("Yalnız bivaydi'de"),
    EVERYWHERE("Her yerde (deneysel)"),
}

/** BYD'ye özgü aday anahtar (`settings list` çıktısında görüldü). */
data class BarKeyCandidate(val namespace: String, val key: String, val value: String) {
    val id: String get() = "$namespace/$key"
}

/** Yazdığımız ve geri alınacak BYD anahtarı. */
data class AppliedBarKey(val namespace: String, val key: String, val original: String, val written: String)

data class SystemBarUiState(
    val everywhere: Boolean = false,
    val busy: Boolean = false,
    /** Son okunan `global policy_control` (null = boş). */
    val policyValue: String? = null,
    /** policy_control'ü biz yazdık (geri alınacak). */
    val policyApplied: Boolean = false,
    val candidates: List<BarKeyCandidate> = emptyList(),
    val scanned: Boolean = false,
    val appliedKeys: List<AppliedBarKey> = emptyList(),
    /** Son işlem / sınama sonucu (kullanıcıya dürüstçe). */
    val message: String? = null,
    /** Son sınama: true = başka uygulamalarda da çalışıyor görünüyor, false = etkisiz, null = ölçülmedi. */
    val works: Boolean? = null,
)

/**
 * "Her yerde (deneysel)": diğer uygulamalarda da sistem çubuğunu gizlemeyi yerel ADB (UID 2000) ile GERİ ALINABİLİR
 * sistem ayarlarıyla dener. Yalnız [SystemBarKeys] / AdbCommandPolicy beyaz listesindeki komutlar geçer:
 *  - `settings put global policy_control immersive.full=apps` — YALNIZ değer boşken yazılır (başkasının değeri ezilmez);
 *    Geri al → `settings delete global policy_control` (önceki hâl: boş).
 *  - BYD anahtarı: yalnız `settings list`'te görünen, adı gezinme/sistem çubuğu olan 0/1 değerli anahtar, kullanıcı
 *    tek tek "Dene" derse; önceki değer kaydedilir, Geri al onu geri yazar.
 * Paket devre dışı bırakma, SystemUI'yi öldürme, overscan / wm size YOK. Araca komut yok.
 *
 * Ayarlar kalıcıdır (yeniden başlatmada da kalır) ve uygulama kaldırılınca KENDİLİĞİNDEN GERİ ALINMAZ: kaldırmadan önce
 * "Geri al"; kaldırıldıysa bilgisayardan `adb shell settings delete global policy_control` (ve BYD anahtarı için
 * ekranda yazan `settings put …` satırı).
 */
class SystemBarHider private constructor(private val app: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val adb get() = LocalAdb.get(app)

    private val _state = MutableStateFlow(
        SystemBarUiState(
            everywhere = prefs.getBoolean(KEY_EVERYWHERE, false),
            policyApplied = prefs.getBoolean(KEY_POLICY_APPLIED, false),
            appliedKeys = decodeApplied(prefs.getString(KEY_APPLIED_KEYS, null)),
        ),
    )
    val state: StateFlow<SystemBarUiState> = _state.asStateFlow()

    /** Geri alınacak bir sistem değişikliği var mı. */
    val hasSystemChanges: Boolean get() = _state.value.policyApplied || _state.value.appliedKeys.isNotEmpty()

    /** ADB bağlı mı (ya da daha önce onaylanmış, sessiz bağlanabilir). */
    fun adbReady(): Boolean = adb.isConnected || adb.wasAuthorized

    /** Açılışta (ertelenmiş): yalnız okur, durumu tazeler. Yazma yok. */
    fun refreshAsync() {
        if (!_state.value.everywhere && !hasSystemChanges) return
        scope.launch { mutex.withLock { readPolicy() } }
    }

    /** "Her yerde" aç/kapa. Açınca policy_control denenir; kapatınca bizim yaptığımız her şey geri alınır. */
    fun setEverywhere(on: Boolean, onDone: () -> Unit = {}) {
        prefs.edit().putBoolean(KEY_EVERYWHERE, on).apply()
        _state.update { it.copy(everywhere = on) }
        scope.launch {
            mutex.withLock { if (on) applyPolicy() else restoreAll() }
            onDone()
        }
    }

    /** Her şeyi geri al (Ayarlar → "Geri al"; Kapalı / Yalnız bivaydi'de seçilince de). */
    fun restore(onDone: () -> Unit = {}) {
        prefs.edit().putBoolean(KEY_EVERYWHERE, false).apply()
        _state.update { it.copy(everywhere = false) }
        scope.launch { mutex.withLock { restoreAll() }; onDone() }
    }

    /** `settings list global/secure/system` içinde adı gezinme/sistem çubuğu olan 0/1 anahtarları ara (yalnız okuma). */
    fun scan() {
        scope.launch {
            mutex.withLock {
                busy(true)
                if (!ensureAdb()) return@withLock
                val found = ArrayList<BarKeyCandidate>()
                for (ns in listOf("global", "secure", "system")) {
                    val out = adb.shell(SystemBarKeys.list(ns), LIST_TIMEOUT_MS).getOrNull() ?: continue
                    SystemBarKeys.parseCandidates(out).forEach { (k, v) -> found += BarKeyCandidate(ns, k, v) }
                }
                _state.update {
                    it.copy(
                        busy = false, scanned = true, candidates = found,
                        message = if (found.isEmpty()) "Sistem ayarlarında gezinme/sistem çubuğuyla ilgili bir anahtar bulunamadı." else
                            "${found.size} aday anahtar bulundu. Yalnız denemek istediğinize dokunun; geri alınabilir.",
                    )
                }
            }
        }
    }

    /** Tek bir BYD anahtarını dene: önceki değeri kaydet, gizleme değerini yaz, geri oku. */
    fun tryKey(c: BarKeyCandidate, onDone: () -> Unit = {}) {
        scope.launch {
            mutex.withLock {
                busy(true)
                if (!ensureAdb()) return@withLock
                val current = SystemBarKeys.normalizeGet(adb.shell(SystemBarKeys.get(c.namespace, c.key)).getOrNull())
                if (current == null || (current != "0" && current != "1")) {
                    done("${c.key}: değer 0/1 değil (${current ?: "boş"}); dokunulmadı.")
                    return@withLock
                }
                val target = SystemBarKeys.hideValue(c.key)
                if (current == target) {
                    done("${c.key} zaten $target; değiştirilmedi.")
                    return@withLock
                }
                val existing = _state.value.appliedKeys.firstOrNull { it.namespace == c.namespace && it.key == c.key }
                val record = existing ?: AppliedBarKey(c.namespace, c.key, original = current, written = target)
                if (existing == null) saveApplied(_state.value.appliedKeys + record)
                val ok = adb.shell(SystemBarKeys.put(c.namespace, c.key, target)).isSuccess &&
                    SystemBarKeys.normalizeGet(adb.shell(SystemBarKeys.get(c.namespace, c.key)).getOrNull()) == target
                done(
                    if (ok) "${c.key} = $target yazıldı. Etkisini sınayın ya da başka bir uygulamayı açıp bakın; işe yaramazsa Geri al."
                    else "${c.key} yazılamadı (sistem reddetti)."
                )
            }
            onDone()
        }
    }

    /** Prob sonucu (MainActivity penceresinde ölçülür, UI çağırır). */
    fun reportProbe(works: Boolean?, detail: String) {
        _state.update {
            it.copy(
                works = works,
                message = when (works) {
                    true -> "Çalışıyor görünüyor: bivaydi çubuğu göstermeyi istediği hâlde sistem gizli tuttu ($detail). " +
                        "Başka bir uygulamayı açıp kontrol edin."
                    false -> "Bu araçta etkisiz: sistem ayarı yazıldı ama gezinme çubuğu yine görünüyor ($detail). " +
                        "Android 11+ bu ayarı çoğu yazılımda okumuyor. Geri almanız önerilir."
                    null -> "Ölçülemedi ($detail)."
                },
            )
        }
    }

    // ------------------------------------------------------------------ iç (mutex altında, IO)

    private suspend fun ensureAdb(): Boolean {
        val ok = adb.isConnected || (adb.wasAuthorized && adb.connectNow(interactive = false))
        if (!ok) done("Yerel ADB bağlı değil. Önce \"ADB'yi bağla\" ile araç ekranında izni onaylayın.")
        return ok
    }

    private suspend fun readPolicy() {
        if (!ensureAdb()) return
        val v = SystemBarKeys.normalizeGet(adb.shell(SystemBarKeys.GET_POLICY).getOrNull())
        _state.update { it.copy(policyValue = v, busy = false) }
    }

    private suspend fun applyPolicy() {
        busy(true)
        if (!ensureAdb()) return
        val current = adb.shell(SystemBarKeys.GET_POLICY)
        if (current.isFailure) { done("policy_control okunamadı: ${current.exceptionOrNull()?.message}"); return }
        val v = SystemBarKeys.normalizeGet(current.getOrNull())
        if (v != null && v != SystemBarKeys.POLICY_VALUE) {
            // Başkasının (kullanıcının / sistemin) değeri: ezmiyoruz.
            _state.update { it.copy(policyValue = v) }
            done("policy_control zaten başka bir değer taşıyor (\"$v\"); üzerine yazılmadı.")
            return
        }
        if (v == null) {
            setPolicyApplied(true) // yazmadan ÖNCE kaydet: yazma yarıda kalsa da Geri al çalışır
            if (adb.shell(SystemBarKeys.PUT_POLICY).isFailure) { done("policy_control yazılamadı."); return }
        } else if (!_state.value.policyApplied) {
            // Değer zaten bizimkiyle aynı (ör. önceki kurulumdan kalma): geri alınabilir say.
            setPolicyApplied(true)
        }
        val back = SystemBarKeys.normalizeGet(adb.shell(SystemBarKeys.GET_POLICY).getOrNull())
        _state.update { it.copy(policyValue = back) }
        done(
            if (back == SystemBarKeys.POLICY_VALUE) "policy_control = ${SystemBarKeys.POLICY_VALUE} yazıldı. Etkisi sınanıyor…"
            else "Yazıldı ama geri okunan değer farklı (\"${back ?: "boş"}\"); sistem bu ayarı desteklemiyor olabilir."
        )
    }

    private suspend fun restoreAll() {
        busy(true)
        val s = _state.value
        if (!s.policyApplied && s.appliedKeys.isEmpty()) { done("Geri alınacak sistem değişikliği yok."); return }
        if (!ensureAdb()) return
        val notes = ArrayList<String>()
        if (s.policyApplied) {
            val v = SystemBarKeys.normalizeGet(adb.shell(SystemBarKeys.GET_POLICY).getOrNull())
            when (v) {
                null -> setPolicyApplied(false)
                SystemBarKeys.POLICY_VALUE -> {
                    if (adb.shell(SystemBarKeys.DELETE_POLICY).isSuccess) { setPolicyApplied(false); notes += "policy_control silindi" }
                    else notes += "policy_control silinemedi"
                }
                else -> { setPolicyApplied(false); notes += "policy_control başkası tarafından değiştirilmiş (\"$v\"); dokunulmadı" }
            }
            _state.update { it.copy(policyValue = SystemBarKeys.normalizeGet(adb.shell(SystemBarKeys.GET_POLICY).getOrNull())) }
        }
        val remaining = ArrayList<AppliedBarKey>()
        for (k in s.appliedKeys) {
            val ok = adb.shell(SystemBarKeys.put(k.namespace, k.key, k.original)).isSuccess
            if (ok) notes += "${k.key} = ${k.original} geri yazıldı" else { remaining += k; notes += "${k.key} geri yazılamadı" }
        }
        saveApplied(remaining)
        _state.update { it.copy(works = null) }
        done(notes.joinToString("; ").ifEmpty { "Geri alındı." })
    }

    private fun busy(b: Boolean) = _state.update { it.copy(busy = b) }
    private fun done(msg: String) = _state.update { it.copy(busy = false, message = msg) }

    private fun setPolicyApplied(v: Boolean) {
        prefs.edit().putBoolean(KEY_POLICY_APPLIED, v).apply()
        _state.update { it.copy(policyApplied = v) }
    }

    private fun saveApplied(list: List<AppliedBarKey>) {
        prefs.edit().putString(KEY_APPLIED_KEYS, encodeApplied(list)).apply()
        _state.update { it.copy(appliedKeys = list) }
    }

    companion object {
        private const val PREFS = "bivaydi_system_bar"
        private const val KEY_EVERYWHERE = "everywhere"
        private const val KEY_POLICY_APPLIED = "policy_applied"
        private const val KEY_APPLIED_KEYS = "applied_keys"
        private const val LIST_TIMEOUT_MS = 15_000L

        /** Kaldırıldıktan sonra bilgisayardan elle geri alma komutu. */
        const val MANUAL_UNDO = "adb shell settings delete global policy_control"

        fun encodeApplied(list: List<AppliedBarKey>): String =
            list.joinToString("\n") { "${it.namespace}|${it.key}|${it.original}|${it.written}" }

        fun decodeApplied(raw: String?): List<AppliedBarKey> =
            raw.orEmpty().lineSequence().mapNotNull { line ->
                val p = line.split('|')
                if (p.size == 4 && p[0] in SystemBarKeys.NAMESPACES && SystemBarKeys.isCandidate(p[1], p[2])) {
                    AppliedBarKey(p[0], p[1], p[2], p[3])
                } else null
            }.toList()

        @Volatile private var instance: SystemBarHider? = null
        fun get(ctx: Context): SystemBarHider =
            instance ?: synchronized(this) { instance ?: SystemBarHider(ctx.applicationContext).also { instance = it } }
    }
}
