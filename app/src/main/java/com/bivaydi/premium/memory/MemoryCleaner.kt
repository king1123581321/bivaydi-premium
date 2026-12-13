package com.bivaydi.premium.memory

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import com.bivaydi.premium.carlink.CarLinkUiBus
import com.bivaydi.premium.core.ui.WallpaperStore
import com.bivaydi.premium.core.vehicle.memory.AppUsage
import com.bivaydi.premium.core.vehicle.memory.AutoCleanPolicy
import com.bivaydi.premium.core.vehicle.memory.AutoCleanReason
import com.bivaydi.premium.core.vehicle.memory.CleanContext
import com.bivaydi.premium.core.vehicle.memory.CleanPlan
import com.bivaydi.premium.core.vehicle.memory.KeptApp
import com.bivaydi.premium.core.vehicle.memory.MemoryTrimRegistry
import com.bivaydi.premium.core.vehicle.memory.PackageNames
import com.bivaydi.premium.core.vehicle.memory.ReopenTracker
import com.bivaydi.premium.core.vehicle.memory.ShellParsers
import com.bivaydi.premium.core.vehicle.memory.SmartCleanPolicy
import com.bivaydi.premium.core.vehicle.memory.TrimReport
import com.bivaydi.premium.feature.launcher.applibrary.LaunchRanking
import com.bivaydi.premium.feature.launcher.applibrary.LaunchStatsStore
import com.bivaydi.premium.feature.navigation.vision.LocalAiEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

data class MemSnapshot(
    val totalBytes: Long,
    val availBytes: Long,
    val thresholdBytes: Long,
    val lowMemory: Boolean,
    /** Bu uygulamanın PSS'i (KB). */
    val ownPssKb: Long,
    val ownJavaBytes: Long,
    val ownNativeBytes: Long,
    /** Kayıtlı süreç içi önbelleklerin toplamı. */
    val cachesBytes: Long,
    val atMs: Long,
) {
    val usedBytes: Long get() = (totalBytes - availBytes).coerceAtLeast(0L)
    val usedFraction: Float get() = if (totalBytes > 0) usedBytes.toFloat() / totalBytes else 0f
}

data class CleanedApp(val packageName: String, val label: String, val method: String, val reasons: List<String>)

data class CleanResult(
    val atMs: Long,
    val availBefore: Long,
    val availAfter: Long,
    val ownPssBeforeKb: Long,
    val ownPssAfterKb: Long,
    val caches: List<TrimReport>,
    val apps: List<CleanedApp>,
    val kept: List<KeptApp>,
    val auto: AutoCleanReason?,
    val privileged: Boolean,
    val usageAccess: Boolean,
) {
    /** Sistem genelinde ölçülen boş bellek artışı (2 sn yerleşme sonrası). Negatifse 0 (dürüst). */
    val freedBytes: Long get() = (availAfter - availBefore).coerceAtLeast(0L)
    val ownFreedKb: Long get() = (ownPssBeforeKb - ownPssAfterKb).coerceAtLeast(0L)
    val cachesFreedBytes: Long get() = caches.sumOf { it.freedBytes ?: 0L }
}

data class MemoryUiState(
    val snapshot: MemSnapshot? = null,
    val running: Boolean = false,
    val progress: Float = 0f,
    val step: String = "",
    val result: CleanResult? = null,
    val usageAccess: Boolean = false,
    /** null = henüz yoklanmadı. */
    val privilegedShell: Boolean? = null,
    val autoEnabled: Boolean = false,
    val preview: CleanPlan? = null,
    val lastAutoMs: Long = 0L,
)

/**
 * Bellek Temizleyici. Gerçekte yapabildikleri (Android sınırları içinde):
 *  - Bu uygulamanın kendi önbellekleri: [MemoryTrimRegistry] (simge, logo, afiş, AI tamponları), duvar kâğıdı küçük resimleri.
 *  - Diğer uygulamalar: yalnız ARKA PLANDAKİ önbelleklenmiş süreçleri `killBackgroundProcesses` ile kapatır
 *    (ön plandaki/servisli süreçler etkilenmez); ayrıcalıklı kabuk varsa `am kill` (yine yalnız önbellekli süreçler).
 *  - force-stop, kill-all, sistem/BYD/projeksiyon paketleri YOK. Araca hiçbir komut yok.
 * "Yapay zekâ": [SmartCleanPolicy] — cihaz üzerinde, açıklanabilir puan + yeniden açmadan öğrenme.
 */
class MemoryCleaner private constructor(private val app: Context) {
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val am: ActivityManager? = app.getSystemService(ActivityManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private var autoJob: Job? = null

    private val _state = MutableStateFlow(
        MemoryUiState(autoEnabled = prefs.getBoolean(KEY_AUTO, false), lastAutoMs = prefs.getLong(KEY_LAST_AUTO, 0L)),
    )
    val state: StateFlow<MemoryUiState> = _state.asStateFlow()

    /** Otomatik döngüyü başlatır (tekrar çağrılması zararsız). Uygulama açılışında çağrılmalı. */
    fun start() {
        if (autoJob?.isActive == true) return
        autoJob = scope.launch {
            delay(20_000) // açılışın ilk saniyelerini rahat bırak
            while (isActive) {
                runCatching { autoTick() }
                delay(com.bivaydi.premium.core.vehicle.perf.RuntimePace.scaled(60_000L, maxFactor = 3))
            }
        }
    }

    fun setAuto(on: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO, on).apply()
        _state.update { it.copy(autoEnabled = on) }
    }

    /** Ölçümü ve önizleme planını tazeler (ekran açıkken birkaç saniyede bir). */
    fun refresh(withPlan: Boolean = false) {
        scope.launch(Dispatchers.IO) {
            val snap = measure()
            val usage = UsageAccess.granted(app)
            val priv = PrivilegedShell.isPrivileged()
            val plan = if (withPlan) runCatching { buildPlan(System.currentTimeMillis(), priv) }.getOrNull() else _state.value.preview
            _state.update { it.copy(snapshot = snap, usageAccess = usage, privilegedShell = priv, preview = plan) }
        }
    }

    fun measure(): MemSnapshot {
        val mi = ActivityManager.MemoryInfo()
        runCatching { am?.getMemoryInfo(mi) }
        val pss = runCatching { Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }.totalPss.toLong() }.getOrDefault(0L)
        val rt = Runtime.getRuntime()
        return MemSnapshot(
            totalBytes = mi.totalMem, availBytes = mi.availMem, thresholdBytes = mi.threshold, lowMemory = mi.lowMemory,
            ownPssKb = pss, ownJavaBytes = rt.totalMemory() - rt.freeMemory(),
            ownNativeBytes = Debug.getNativeHeapAllocatedSize(),
            cachesBytes = MemoryTrimRegistry.totalBytes(), atMs = System.currentTimeMillis(),
        )
    }

    /** Kullanıcının "Temizle" düğmesi. */
    fun cleanNow() {
        if (_state.value.running) return
        scope.launch { mutex.withLock { doClean(null) } }
    }

    /**
     * Dock'taki hızlı temizlik: "Temizle" ile aynı güvenli adımlar (yalnız önbellekler + arka plandaki önbellekli süreçler),
     * bitince ölçülen boş bellek artışı (bayt) döner. Zaten bir temizlik sürüyorsa null (ikinci kez başlatılmaz).
     */
    suspend fun quickClean(): Long? {
        if (_state.value.running || mutex.isLocked) return null
        return mutex.withLock {
            val previous = _state.value.result?.atMs
            doClean(null)
            // Başarısız temizlikte eski sonuç kalır: onu yeni sonuç gibi göstermeyiz (dürüst 0).
            _state.value.result?.takeIf { it.atMs != previous }?.freedBytes ?: 0L
        }
    }

    // ------------------------------------------------------------------ iç

    private suspend fun autoTick() {
        val driving = isDriving(app)
        runCatching { StorageCleaner.get(app).maybeAutoWeekly(driving) }
        val now = System.currentTimeMillis()
        if (!prefs.getBoolean(KEY_AUTO, false)) { withContext(Dispatchers.IO) { reconcileReopens(now) }; return }
        val m = withContext(Dispatchers.IO) { measure() }
        val reason = AutoCleanPolicy.decide(true, m.availBytes, m.totalBytes, m.lowMemory, driving, prefs.getLong(KEY_LAST_AUTO, 0L), now)
        if (reason == null) { withContext(Dispatchers.IO) { reconcileReopens(now) }; return }
        prefs.edit().putLong(KEY_LAST_AUTO, now).apply()
        _state.update { it.copy(lastAutoMs = now) }
        mutex.withLock { doClean(reason) }
    }

    private fun progress(p: Float, step: String) = _state.update { it.copy(running = true, progress = p, step = step) }

    private suspend fun doClean(auto: AutoCleanReason?) = withContext(Dispatchers.IO) {
        val manual = auto == null
        try {
            progress(0.05f, "Bellek ölçülüyor")
            val before = measure()
            val now = System.currentTimeMillis()
            reconcileReopens(now)

            progress(0.15f, "Bu uygulamanın önbellekleri")
            // AR görünmüyorsa AI tamponları da (yorumlayıcı zaten kapalıdır) bırakılır; görünürse dokunulmaz.
            if (CarLinkUiBus.activeTab.value != "ar") runCatching { LocalAiEngine.peek()?.trimIdle() }
            val caches = MemoryTrimRegistry.trimAll(aggressive = manual)
            // Duvar kâğıdı: yalnız seçici küçük resimleri; ekrandaki (seçili) görsel bırakılmaz.
            runCatching { WallpaperStore.get(app).releaseThumbnails() }
            System.gc()

            progress(0.3f, "Uygulamalar inceleniyor")
            val priv = PrivilegedShell.isPrivileged()
            val plan = buildPlan(now, priv)
            val cleaned = ArrayList<CleanedApp>()
            val pending = ReopenTracker.decode(prefs.getString(KEY_PENDING, null)).toMutableMap()
            val n = plan.targets.size.coerceAtLeast(1)
            plan.targets.forEachIndexed { i, t ->
                progress(0.3f + 0.5f * i / n, "Kapatılıyor: ${t.label}")
                val method = kill(t.packageName, priv) ?: return@forEachIndexed
                cleaned += CleanedApp(t.packageName, t.label, method, t.reasons)
                pending[t.packageName] = now
            }
            prefs.edit().putString(KEY_PENDING, ReopenTracker.encode(pending)).apply()

            progress(0.85f, "Sistem yerleşiyor…")
            delay(2_000)
            val after = measure()
            val result = CleanResult(
                atMs = System.currentTimeMillis(), availBefore = before.availBytes, availAfter = after.availBytes,
                ownPssBeforeKb = before.ownPssKb, ownPssAfterKb = after.ownPssKb, caches = caches, apps = cleaned,
                kept = plan.kept, auto = auto, privileged = priv, usageAccess = UsageAccess.granted(app),
            )
            prefs.edit()
                .putLong(KEY_LAST_AT, result.atMs)
                .putLong(KEY_LAST_FREED, result.freedBytes)
                .putInt(KEY_LAST_APPS, cleaned.size)
                .apply()
            _state.update {
                it.copy(running = false, progress = 1f, step = "Bitti", result = result, snapshot = after, preview = null, privilegedShell = priv)
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _state.update { it.copy(running = false, progress = 0f, step = "Temizlik tamamlanamadı: ${e.javaClass.simpleName}") }
        }
    }

    /** Kapatma; dönen değer kullanılan yöntem (null = atlandı). */
    private fun kill(pkg: String, privileged: Boolean): String? {
        if (!PackageNames.isValid(pkg) || SmartCleanPolicy.isNeverTouch(pkg, false, app.packageName)) return null
        if (privileged) {
            // `am kill` yalnız güvenle öldürülebilecek (önbellekli) süreçleri kapatır; force-stop DEĞİL.
            PrivilegedShell.run("am kill $pkg", 3_000)
            return "am kill"
        }
        return runCatching { am?.killBackgroundProcesses(pkg); "arka plan süreci" }.getOrNull()
    }

    private fun buildPlan(now: Long, privileged: Boolean): CleanPlan {
        val pm = app.packageManager
        val stats = UsageAccess.aggregate(app, now - 7L * DAY, now)
        val launch = LaunchStatsStore.get(app).stats.value
        val pss: Map<String, Long> = if (privileged) ShellParsers.meminfoByPackage(PrivilegedShell.run("dumpsys meminfo", 10_000)) else emptyMap()

        val names = HashSet<String>()
        names += launchablePackages(app)
        stats?.keys?.let { names += it }
        names += launch.keys
        // Ayrıcalıklı kabukta yalnız GERÇEKTEN çalışan süreçler; yoksa yakın zamanda kullanılanlar + başlatıcıdakiler.
        val pool = if (pss.isNotEmpty()) names.filter { it in pss } else names.toList()

        val apps = pool.mapNotNull { pkg ->
            val ai = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return@mapNotNull null
            val s = stats?.get(pkg)
            val lastUsage = s?.lastTimeUsed?.takeIf { it > 0 }
            val lastLaunch = launch[pkg]?.lastMs
            val last = listOfNotNull(lastUsage, lastLaunch).maxOrNull()
            // Kullanım erişimi varken 3 günden eski uygulamaların süreci büyük olasılıkla zaten yoktur.
            if (stats != null && pss.isEmpty() && (last == null || now - last > 3 * DAY)) return@mapNotNull null
            AppUsage(
                packageName = pkg,
                label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pkg),
                lastUsedMs = last,
                launchScore = launch[pkg]?.let { LaunchRanking.decayed(it, now) } ?: 0.0,
                foregroundMinutes7d = s?.totalTimeInForeground?.let { it / 60_000.0 },
                estimatedPssKb = pss[pkg],
                isSystem = ai.isSystemApp(),
                androidCategory = ai.category,
            )
        }
        val cal = Calendar.getInstance()
        val ctx = CleanContext(
            nowMs = now,
            driving = isDriving(app),
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            foreground = UsageAccess.foreground(app, now) + app.packageName,
            protectedPackages = InUsePackages.collect(app),
            tzOffsetMs = TimeZone.getDefault().getOffset(now).toLong(),
        )
        val penalties = SmartCleanPolicy.decodePenalties(prefs.getString(KEY_PENALTIES, null))
        return SmartCleanPolicy.plan(apps, ctx, penalties, app.packageName)
    }

    /** Kapatılan uygulama 10 dk içinde yeniden açıldıysa cezayı artırır, açılmadıysa azaltır (öğrenme). */
    private fun reconcileReopens(now: Long) {
        val pending = ReopenTracker.decode(prefs.getString(KEY_PENDING, null))
        if (pending.isEmpty()) return
        val lastUsed = HashMap<String, Long>()
        UsageAccess.aggregate(app, now - DAY, now)?.forEach { (pkg, s) -> if (s.lastTimeUsed > 0) lastUsed[pkg] = s.lastTimeUsed }
        LaunchStatsStore.get(app).stats.value.forEach { (pkg, s) -> lastUsed[pkg] = maxOf(lastUsed[pkg] ?: 0L, s.lastMs) }
        val o = ReopenTracker.reconcile(pending, lastUsed, now)
        if (o.reopened.isEmpty() && o.stayedClosed.isEmpty()) return
        val pen = SmartCleanPolicy.decodePenalties(prefs.getString(KEY_PENALTIES, null)).toMutableMap()
        o.reopened.forEach { pen[it] = SmartCleanPolicy.onReopened(pen[it], now) }
        o.stayedClosed.forEach { pkg ->
            val next = SmartCleanPolicy.onStayedClosed(pen[pkg], now)
            if (next == null) pen.remove(pkg) else pen[pkg] = next
        }
        prefs.edit()
            .putString(KEY_PENALTIES, SmartCleanPolicy.encodePenalties(pen))
            .putString(KEY_PENDING, ReopenTracker.encode(o.stillPending))
            .apply()
    }

    /** Öğrenilenleri sıfırla (Ayarlar düğmesi). */
    fun forgetLearning() {
        prefs.edit().remove(KEY_PENALTIES).remove(KEY_PENDING).apply()
    }

    fun learnedCount(): Int = SmartCleanPolicy.decodePenalties(prefs.getString(KEY_PENALTIES, null)).size

    /** CarLink status.json için küçük özet (paket adları yok). */
    fun carLinkSummary(): JSONObject = JSONObject()
        .put("autoEnabled", prefs.getBoolean(KEY_AUTO, false))
        .put("privilegedShell", PrivilegedShell.peek() ?: JSONObject.NULL)
        .put("usageAccess", UsageAccess.granted(app))
        .put("lastCleanAtMs", prefs.getLong(KEY_LAST_AT, 0L))
        .put("lastFreedMb", prefs.getLong(KEY_LAST_FREED, 0L) / (1024 * 1024))
        .put("lastAppsClosed", prefs.getInt(KEY_LAST_APPS, 0))
        .put("lastAutoMs", prefs.getLong(KEY_LAST_AUTO, 0L))
        .put("registeredCaches", MemoryTrimRegistry.names().size)
        .put("cachesMb", MemoryTrimRegistry.totalBytes() / (1024 * 1024))

    companion object {
        private const val PREFS = "memory_cleaner"
        private const val KEY_AUTO = "auto"
        private const val KEY_LAST_AUTO = "last_auto"
        private const val KEY_PENALTIES = "penalties"
        private const val KEY_PENDING = "pending_reopen"
        private const val KEY_LAST_AT = "last_at"
        private const val KEY_LAST_FREED = "last_freed"
        private const val KEY_LAST_APPS = "last_apps"
        private const val DAY = 24L * 60 * 60 * 1000

        @Volatile private var instance: MemoryCleaner? = null

        fun peek(): MemoryCleaner? = instance

        fun get(context: Context): MemoryCleaner =
            instance ?: synchronized(this) { instance ?: MemoryCleaner(context.applicationContext).also { instance = it } }
    }
}
