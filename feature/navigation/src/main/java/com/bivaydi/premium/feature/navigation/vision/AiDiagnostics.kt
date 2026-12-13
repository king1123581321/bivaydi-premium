package com.bivaydi.premium.feature.navigation.vision

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * YZ güvenilirlik tanılaması (saf kısımlar Android'siz, birim testli):
 *  - [AiEventLog]: son 10 olay (model indirme/dosya, yorumlayıcı/temsilci açma, çıkarım istisnası, bellek, takılma,
 *    devre dışı/yeniden deneme, kamera) kalıcı halka tampon. AI çipine dokununca gösterilir.
 *  - [DisableRecovery]: 5 ardışık hatadan sonraki devre dışı hâl kalıcı DEĞİL: 2 dk sonra, sonra her 10 dk'da
 *    yalnız CPU ile yeniden dener; AR yeniden açılınca / uygulama yeniden başlayınca sıfırlanır.
 *  - [ModelSourceSelector]: indirilmiş/güncellenmiş model > APK'ya gömülü model > yok.
 */
enum class AiEventKind(val label: String) {
    MODEL("Model"),
    DELEGATE("Hızlandırıcı"),
    INFERENCE("Çıkarım"),
    MEMORY("Bellek"),
    TIMEOUT("Zaman aşımı"),
    DISABLED("Devre dışı"),
    RETRY("Yeniden deneme"),
    CAMERA("Kamera"),
    INFO("Bilgi"),
}

data class AiEvent(val wallMs: Long, val kind: AiEventKind, val message: String)

/** Kalıcı son-[capacity]-olay günlüğü. İş parçacığı güvenli. */
class AiEventLog(private val store: KeyValueStore, private val capacity: Int = 10) {
    private val _events = MutableStateFlow(load())
    /** En yeni en sonda. */
    val events: StateFlow<List<AiEvent>> = _events.asStateFlow()

    /** Aynı tür + aynı metin art arda gelirse yalnız zaman güncellenir (günlük tek hatayla dolmasın). */
    @Synchronized fun add(kind: AiEventKind, message: String, wallMs: Long = System.currentTimeMillis()) {
        val msg = sanitize(message)
        val cur = _events.value
        val last = cur.lastOrNull()
        val next = if (last != null && last.kind == kind && last.message == msg) {
            cur.dropLast(1) + last.copy(wallMs = wallMs)
        } else {
            (cur + AiEvent(wallMs, kind, msg)).takeLast(capacity)
        }
        _events.value = next
        store.putString(KEY, encode(next))
    }

    /** En son hata metni (INFO/RETRY hariç) — çip ve CarLink için. */
    fun lastProblem(): AiEvent? = _events.value.lastOrNull { it.kind != AiEventKind.INFO && it.kind != AiEventKind.RETRY }

    @Synchronized fun clear() {
        _events.value = emptyList()
        store.putString(KEY, null)
    }

    private fun load(): List<AiEvent> = decode(store.getString(KEY)).takeLast(capacity)

    companion object {
        private const val KEY = "events"
        private const val MAX_MSG = 220

        fun sanitize(s: String): String =
            s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim().take(MAX_MSG).ifEmpty { "(açıklama yok)" }

        fun encode(list: List<AiEvent>): String = list.joinToString("\n") { "${it.wallMs}\t${it.kind.name}\t${it.message}" }

        fun decode(s: String?): List<AiEvent> = s.orEmpty().split('\n').mapNotNull { line ->
            val p = line.split('\t', limit = 3)
            if (p.size != 3) return@mapNotNull null
            val t = p[0].toLongOrNull() ?: return@mapNotNull null
            val k = AiEventKind.entries.firstOrNull { it.name == p[1] } ?: return@mapNotNull null
            AiEvent(t, k, p[2])
        }

        /** Hata metni: tür + ileti (yığın izi yok). */
        fun describe(t: Throwable): String {
            val m = t.message?.takeIf { it.isNotBlank() }
            return if (m != null) "${t.javaClass.simpleName}: $m" else t.javaClass.simpleName
        }

        /**
         * Tek satır yığın özeti: "IOException: ileti @ VehicleDetector.open:178". Uygulamanın kendi ilk çerçevesi
         * (com.bivaydi…) tercih edilir; yoksa ilk çerçeve. Kök neden (cause) farklıysa "← Tür: ileti" eklenir.
         */
        fun describeWithSite(t: Throwable): String {
            val site = siteOf(t)
            val root = generateSequence(t.cause) { c -> c.cause?.takeIf { it !== c } }.take(8).lastOrNull()
            return buildString {
                append(describe(t))
                if (site != null) append(" @ ").append(site)
                if (root != null) append(" ← ").append(describe(root))
            }
        }

        /** "Sınıf.yöntem:satır" (paket ve iç sınıf öneki atılır); çerçeve yoksa null. */
        fun siteOf(t: Throwable): String? {
            val frames = t.stackTrace ?: return null
            val f = frames.firstOrNull { it.className.startsWith("com.bivaydi") } ?: frames.firstOrNull() ?: return null
            val cls = f.className.substringAfterLast('.').substringBefore('$')
            return if (f.lineNumber > 0) "$cls.${f.methodName}:${f.lineNumber}" else "$cls.${f.methodName}"
        }

        @Volatile private var instance: AiEventLog? = null

        /** Süreç tekili (SharedPreferences "bivaydi_ai_events"). */
        fun get(context: Context): AiEventLog = instance ?: synchronized(this) {
            instance ?: run {
                val prefs = context.applicationContext.getSharedPreferences("bivaydi_ai_events", Context.MODE_PRIVATE)
                AiEventLog(object : KeyValueStore {
                    override fun getString(key: String): String? = prefs.getString(key, null)
                    override fun putString(key: String, value: String?, durable: Boolean) {
                        val e = prefs.edit()
                        if (value == null) e.remove(key) else e.putString(key, value)
                        if (durable) e.commit() else e.apply()
                    }
                }).also { instance = it }
            }
        }

        /** Oluşturulmuşsa (tanılama raporu için). */
        fun peek(): AiEventLog? = instance
    }
}

/**
 * Devre dışı kalma sonrası otomatik yeniden deneme takvimi (saf; iş parçacığı güvenli).
 * 1. devre dışı → [schedule][0] (2 dk) sonra, 2. → [schedule][1] (10 dk), sonrakiler son aralıkla (10 dk).
 * Yeniden denemeler yalnız CPU (XNNPACK) ile yapılır. [reset]: AR yeniden açıldı / uygulama yeniden başladı /
 * kullanıcı "Yeniden dene"ye bastı.
 */
class DisableRecovery(private val schedule: List<Long> = listOf(2 * 60_000L, 10 * 60_000L)) {
    init { require(schedule.isNotEmpty()) }

    var disableCount = 0
        private set
    /** elapsedRealtime; 0 = planlı deneme yok. */
    var retryAtMs = 0L
        private set

    /** Devre dışı kalındığında çağrılır; planlanan yeniden deneme zamanını döndürür. */
    @Synchronized fun onDisabled(nowMs: Long): Long {
        val wait = schedule[disableCount.coerceAtMost(schedule.size - 1)]
        disableCount++
        retryAtMs = nowMs + wait
        return retryAtMs
    }

    /** Yeniden deneme zamanı geldiyse true ve plan tüketilir (bir kez). */
    @Synchronized fun takeDue(nowMs: Long): Boolean {
        if (retryAtMs <= 0L || nowMs < retryAtMs) return false
        retryAtMs = 0L
        return true
    }

    /** En az bir kez devre dışı kalındıysa sonraki açılışlar yalnız CPU. */
    val cpuOnly: Boolean @Synchronized get() = disableCount > 0

    @Synchronized fun reset() {
        disableCount = 0
        retryAtMs = 0L
    }
}

enum class ModelSource(val label: String) {
    /** filesDir'e indirilen / haftalık güncellenen. */
    DOWNLOADED("indirilen"),
    /** APK assets/models içindeki çevrimdışı yedek. */
    BUNDLED("APK içi yedek"),
}

/** Model kaynağı seçimi (saf): geçerli indirilmiş dosya > geçerli gömülü kopya > yok. */
object ModelSourceSelector {
    fun select(downloadedValid: Boolean, bundledValid: Boolean): ModelSource? = when {
        downloadedValid -> ModelSource.DOWNLOADED
        bundledValid -> ModelSource.BUNDLED
        else -> null
    }
}
