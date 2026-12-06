package com.bivaydi.premium.core.vehicle.home

/**
 * "Ana ekran tuşu bivaydi'yi açsın" kararı (saf Kotlin, birim testli; Android bağımlılığı yok).
 *
 * Girdi: UsageStats'tan gelen "şu paket/etkinlik ön plana geldi" olayları (ACTIVITY_RESUMED / MOVE_TO_FOREGROUND),
 * zaman sırasıyla. Çıktı: bu olay için bivaydi'ye yönlendirilsin mi.
 *
 * Kurallar:
 *  - Yalnız sistem başlatıcısı ([launcherPackages]; biliniyorsa yalnız [launcherClasses] etkinlikleri) ön plana
 *    BAŞKA bir paketten geçince yönlendirilir. Başlatıcı zaten öndeyken gelen yinelenen olaylar yok sayılır.
 *  - Kaçış (çift basış): yönlendirmeden sonra [escapeWindowMs] içinde başlatıcı yeniden gelirse yönlendirilmez →
 *    ev tuşuna 3 sn içinde iki kez basan BYD ana ekranına ulaşır. Kaçış bir kez kullanılır.
 *  - Sönümleme: iki yönlendirme arasında en az [debounceMs].
 *  - Uygulamanın kendisi başlatıcıyı açtıysa ([noteSelfLaunchedLauncher]) bir sonraki başlatıcı olayı yönlendirilmez.
 *  - [staleMs]'den eski olaylar (hizmet yeni başladı, sorgu penceresi geride kaldı) yalnız durumu günceller.
 *  - Yinelenen olaylar (örtüşen sorgu pencereleri) zaman + paket + sınıf ile ayıklanır.
 */
class HomeRedirectPolicy(
    private val ownPackage: String,
    launcherPackages: Set<String>,
    launcherClasses: Set<String> = emptySet(),
    private val debounceMs: Long = DEBOUNCE_MS,
    private val escapeWindowMs: Long = ESCAPE_WINDOW_MS,
    private val staleMs: Long = STALE_MS,
) {
    data class Event(val timeMs: Long, val packageName: String, val className: String? = null)

    /** Kendi paketimiz hiçbir zaman başlatıcı sayılmaz. */
    private val launchers: Set<String> = launcherPackages.filter { it.isNotBlank() && it != ownPackage }.toSet()
    private val launcherClassSet: Set<String> = launcherClasses.filter { it.isNotBlank() }.toSet()

    /** En son ön plana gelen paket (null = henüz bilinmiyor). */
    var foregroundPackage: String? = null
        private set

    /** Son ön plan olayı başlatıcının HOME etkinliği miydi. */
    var homeInFront = false
        private set

    private var lastRedirectMs: Long = NEVER
    private var escapeArmed = false
    private var selfLaunchUntilMs: Long = NEVER

    private var lastEventMs: Long = NEVER
    private val seenAtLastMs = HashSet<String>()

    val hasLauncher: Boolean get() = launchers.isNotEmpty()

    fun isLauncher(pkg: String, cls: String?): Boolean {
        if (pkg !in launchers) return false
        // Sınıf biliniyorsa yalnız HOME etkinliği sayılır (başlatıcının "son uygulamalar" vb. ekranları değil).
        if (launcherClassSet.isEmpty() || cls.isNullOrBlank()) return true
        return cls in launcherClassSet
    }

    /** Uygulama kendi isteğiyle BYD ana ekranını açmak üzere: bir sonraki başlatıcı olayını yönlendirme. */
    fun noteSelfLaunchedLauncher(nowMs: Long) {
        selfLaunchUntilMs = nowMs + escapeWindowMs
    }

    /** Olayı işler; true → bivaydi açılmalı. Olaylar zaman sırasıyla verilmelidir. */
    fun onForeground(e: Event, nowMs: Long): Boolean {
        if (isDuplicate(e)) return false
        val wasHome = homeInFront
        val launcher = isLauncher(e.packageName, e.className)
        foregroundPackage = e.packageName
        homeInFront = launcher
        if (!launcher) return false
        // Ana ekran zaten öndeydi (yinelenen RESUMED / ana ekranda ikinci basış).
        if (wasHome) return false
        if (nowMs - e.timeMs > staleMs) return false
        if (selfLaunchUntilMs != NEVER && e.timeMs <= selfLaunchUntilMs) {
            selfLaunchUntilMs = NEVER
            return false
        }
        if (lastRedirectMs != NEVER) {
            val since = e.timeMs - lastRedirectMs
            if (escapeArmed && since in 0..escapeWindowMs) {
                // Çift basış: kullanıcı BYD ana ekranını istiyor.
                escapeArmed = false
                return false
            }
            if (since in 0 until debounceMs) return false
        }
        lastRedirectMs = e.timeMs
        escapeArmed = true
        return true
    }

    private fun isDuplicate(e: Event): Boolean {
        val key = e.packageName + "/" + (e.className ?: "")
        return when {
            e.timeMs < lastEventMs -> true
            e.timeMs == lastEventMs -> !seenAtLastMs.add(key)
            else -> {
                lastEventMs = e.timeMs
                seenAtLastMs.clear()
                seenAtLastMs.add(key)
                false
            }
        }
    }

    companion object {
        const val POLL_MS = 400L
        const val DEBOUNCE_MS = 1_500L
        const val ESCAPE_WINDOW_MS = 3_000L
        const val STALE_MS = 5_000L
        /** Sorgu pencereleri arasındaki örtüşme (geç kaydedilen olaylar kaçmasın; yinelenenler ayıklanır). */
        const val QUERY_OVERLAP_MS = 1_500L
        private const val NEVER = Long.MIN_VALUE
    }
}

/** Sistem ana ekranı tespiti için saf yardımcılar (birim testli). */
object HomeLauncherParser {
    /** Ana ekran sayılmayanlar: çözümleyici ("android") ve açılış sırasındaki FallbackHome (Ayarlar). */
    val NOT_A_LAUNCHER = setOf("android", "com.android.settings")

    private val COMPONENT = Regex("""^([A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)/([A-Za-z0-9_.$]+)$""")

    fun isCandidate(pkg: String?, ownPackage: String): Boolean =
        !pkg.isNullOrBlank() && pkg != ownPackage && pkg !in NOT_A_LAUNCHER

    /**
     * `cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME` çıktısından
     * ana ekran paketini çıkarır. Örnek çıktı:
     * ```
     * priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=true
     * com.byd.launcher/.Launcher
     * ```
     * "No activity found", çözümleyici (android/...ResolverActivity) ya da kendi paketimiz → null.
     */
    fun parseResolveActivity(output: String?, ownPackage: String): String? {
        val last = output?.lineSequence()?.map { it.trim() }?.lastOrNull { it.isNotEmpty() } ?: return null
        val m = COMPONENT.matchEntire(last) ?: return null
        val pkg = m.groupValues[1]
        return pkg.takeIf { isCandidate(it, ownPackage) }
    }
}
