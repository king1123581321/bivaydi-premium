package com.bivaydi.premium.memory

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import com.bivaydi.premium.core.ui.WallpaperStore
import com.bivaydi.premium.core.vehicle.memory.AnimationScales
import com.bivaydi.premium.core.vehicle.memory.InstalledApp
import com.bivaydi.premium.core.vehicle.memory.TweakLedger
import com.bivaydi.premium.core.vehicle.memory.TweakRecord
import com.bivaydi.premium.core.vehicle.memory.UnusedApps
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import com.bivaydi.premium.feature.launcher.applibrary.LaunchStatsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PerfUiState(
    /** Anahtar → güncel ölçek (null = varsayılan 1). */
    val animScales: Map<String, Float?> = emptyMap(),
    val privilegedShell: Boolean? = null,
    val ledger: List<TweakRecord> = emptyList(),
    val unused: List<InstalledApp> = emptyList(),
    val unusedLoading: Boolean = false,
    val usageAccess: Boolean = false,
    val freeBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val projectionFps: Int = 30,
    val wallpaperId: String = WallpaperStore.NONE,
    /** AR görünümü: 0 Kamera · 1 3D · 2 Hibrit · 3 Otomatik. */
    val arMode: Int = 3,
    val message: String? = null,
    /** ADB yokken kopyalanacak komut metni. */
    val copyableCommands: String? = null,
)

/**
 * Geri alınabilir performans ayarları. Her değişiklik [TweakLedger]'a İLK önceki değeriyle yazılır;
 * "Geri al" / "Tümünü geri al" o değeri geri koyar.
 * YOK: pm disable(-user), arka plan işlem sınırı, root, force-stop, sessiz kaldırma. Araca komut yok.
 */
class PerformanceManager private constructor(private val app: Context) {
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val arPrefs = app.getSharedPreferences("bivaydi_ar", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(PerfUiState(ledger = ledger().values.sortedBy { it.atMs }))
    val state: StateFlow<PerfUiState> = _state.asStateFlow()

    private fun ledger(): Map<String, TweakRecord> = TweakLedger.decode(prefs.getString(KEY_LEDGER, null))
    private fun saveLedger(l: Map<String, TweakRecord>) {
        prefs.edit().putString(KEY_LEDGER, TweakLedger.encode(l)).apply()
        _state.update { it.copy(ledger = l.values.sortedBy { r -> r.atMs }) }
    }

    fun refresh(settings: AppSettings) {
        scope.launch {
            val (free, total) = StorageCleaner.get(app).freeSpace()
            _state.update {
                it.copy(
                    animScales = AnimationScales.KEYS.associateWith { k -> readScale(k) },
                    privilegedShell = PrivilegedShell.isPrivileged(),
                    usageAccess = UsageAccess.granted(app),
                    freeBytes = free, totalBytes = total,
                    projectionFps = settings.projectionFps.value,
                    wallpaperId = WallpaperStore.get(app).selected.value,
                    arMode = arPrefs.getInt("ar_mode", 3).coerceIn(0, 3),
                )
            }
        }
    }

    /** Okuma herkese açıktır (Settings.Global); null = hiç ayarlanmamış (varsayılan 1). */
    private fun readScale(key: String): Float? =
        AnimationScales.parse(runCatching { Settings.Global.getString(app.contentResolver, key) }.getOrNull())

    // ------------------------------------------------------------------ 1) animasyon ölçekleri

    fun setAnimationScale(v: Float) {
        scope.launch {
            if (!PrivilegedShell.isPrivileged()) {
                _state.update {
                    it.copy(
                        copyableCommands = AnimationScales.commandsFor(v),
                        message = "ADB kabuğu yok: bu ayarı Android yalnız ADB ya da Geliştirici seçenekleri ile değiştirmeye izin verir. Komutları bilgisayardan çalıştırabilirsiniz.",
                    )
                }
                return@launch
            }
            var l = ledger()
            val now = System.currentTimeMillis()
            for (k in AnimationScales.KEYS) {
                val cur = readScale(k) ?: 1f
                PrivilegedShell.run(AnimationScales.putCommand(k, AnimationScales.format(v)), 3_000)
                l = TweakLedger.apply(l, "anim:$k", AnimationScales.LABELS[k] ?: k, AnimationScales.format(cur), AnimationScales.format(v), now)
            }
            saveLedger(l)
            _state.update { s ->
                s.copy(
                    animScales = AnimationScales.KEYS.associateWith { k -> readScale(k) }, copyableCommands = null,
                    message = "Animasyonlar ${AnimationScales.label(v)} yapıldı.",
                )
            }
        }
    }

    // ------------------------------------------------------------------ 4) uygulama içi ağır özellikler

    fun setProjectionFps(settings: AppSettings, fps: Int) {
        val cur = settings.projectionFps.value
        settings.setProjectionFps(fps)
        saveLedger(TweakLedger.apply(ledger(), ID_FPS, "Gösterge yansıtma kare hızı", cur.toString(), fps.toString(), System.currentTimeMillis()))
        _state.update { it.copy(projectionFps = fps) }
    }

    fun setPlainWallpaper(on: Boolean) {
        val store = WallpaperStore.get(app)
        val cur = store.selected.value
        val l = ledger()
        val target = if (on) WallpaperStore.NONE else (l[ID_WALLPAPER]?.previous ?: cur)
        store.select(target)
        saveLedger(TweakLedger.apply(l, ID_WALLPAPER, "Duvar kâğıdı", cur, target, System.currentTimeMillis()))
        _state.update { it.copy(wallpaperId = target) }
    }

    /** AR'da 3D/Hibrit/Otomatik WebGL harita yerine Kamera görünümü (AR ekranı yeniden açılınca geçerli). */
    fun setArCameraOnly(on: Boolean) {
        val cur = arPrefs.getInt("ar_mode", 3).coerceIn(0, 3)
        val l = ledger()
        val target = if (on) 0 else (l[ID_AR]?.previous?.toIntOrNull() ?: cur)
        arPrefs.edit().putInt("ar_mode", target).apply()
        saveLedger(TweakLedger.apply(l, ID_AR, "AR görünümü", cur.toString(), target.toString(), System.currentTimeMillis()))
        _state.update { it.copy(arMode = target) }
    }

    // ------------------------------------------------------------------ 5) geri alma

    fun revert(id: String, settings: AppSettings) {
        scope.launch {
            val l = ledger()
            val (rec, rest) = TweakLedger.revert(l, id)
            // Geri yazılamadıysa (ör. ADB kabuğu artık yok) kayıt silinmez; komut kopyalanabilir gösterilir.
            if (rec != null && restore(rec, settings)) saveLedger(rest)
            refresh(settings)
        }
    }

    fun revertAll(settings: AppSettings) {
        scope.launch {
            val l = ledger()
            val failed = l.values.filterNot { restore(it, settings) }
            saveLedger(failed.associateBy { it.id })
            _state.update {
                it.copy(message = if (failed.isEmpty()) "Tüm değişiklikler geri alındı." else "${failed.size} ayar ADB olmadan geri alınamadı; komutlar aşağıda.")
            }
            refresh(settings)
        }
    }

    /** Önceki değeri geri yazar; yazılamadıysa false. */
    private fun restore(r: TweakRecord, settings: AppSettings): Boolean = when {
        r.id.startsWith("anim:") -> {
            val key = r.id.removePrefix("anim:")
            when {
                key !in AnimationScales.KEYS -> true // tanınmayan eski kayıt: at
                PrivilegedShell.isPrivileged() -> { PrivilegedShell.run(AnimationScales.putCommand(key, r.previous), 3_000); true }
                else -> {
                    val cmd = "adb shell " + AnimationScales.putCommand(key, r.previous)
                    _state.update { s -> s.copy(copyableCommands = listOfNotNull(s.copyableCommands, cmd).joinToString("\n")) }
                    false
                }
            }
        }
        r.id == ID_FPS -> { r.previous.toIntOrNull()?.let { settings.setProjectionFps(it) }; true }
        r.id == ID_WALLPAPER -> { WallpaperStore.get(app).select(r.previous); true }
        r.id == ID_AR -> { r.previous.toIntOrNull()?.let { arPrefs.edit().putInt("ar_mode", it.coerceIn(0, 3)).apply() }; true }
        else -> true
    }

    fun clearMessage() = _state.update { it.copy(message = null, copyableCommands = null) }

    // ------------------------------------------------------------------ 2) kullanılmayan uygulamalar

    fun loadUnused() {
        scope.launch {
            _state.update { it.copy(unusedLoading = true) }
            val now = System.currentTimeMillis()
            val pm = app.packageManager
            val usage = UsageAccess.aggregate(app, now - 90L * DAY, now)
            val launch = LaunchStatsStore.get(app).stats.value
            val ssm = app.getSystemService(StorageStatsManager::class.java)
            val user = Process.myUserHandle()
            val apps = launchablePackages(app).mapNotNull { pkg ->
                val ai = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return@mapNotNull null
                val first = runCatching { pm.getPackageInfo(pkg, 0).firstInstallTime }.getOrDefault(0L)
                val last = listOfNotNull(usage?.get(pkg)?.lastTimeUsed?.takeIf { it > 0 }, launch[pkg]?.lastMs).maxOrNull()
                val size = runCatching {
                    ssm?.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkg, user)?.let { it.appBytes + it.dataBytes + it.cacheBytes }
                }.getOrNull()
                InstalledApp(pkg, runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pkg), ai.isSystemApp(), first, last, size)
            }
            val sel = UnusedApps.select(apps, now, usageKnown = usage != null, ownPackage = app.packageName)
            _state.update { it.copy(unused = sel, unusedLoading = false, usageAccess = usage != null) }
        }
    }

    companion object {
        private const val PREFS = "perf_tweaks"
        private const val KEY_LEDGER = "ledger"
        const val ID_FPS = "projection_fps"
        const val ID_WALLPAPER = "wallpaper"
        const val ID_AR = "ar_mode"
        private const val DAY = 24L * 60 * 60 * 1000

        @Volatile private var instance: PerformanceManager? = null

        fun get(context: Context): PerformanceManager =
            instance ?: synchronized(this) { instance ?: PerformanceManager(context.applicationContext).also { instance = it } }
    }
}
