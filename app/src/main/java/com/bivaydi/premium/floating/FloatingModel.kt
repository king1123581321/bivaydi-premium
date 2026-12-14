package com.bivaydi.premium.floating

/**
 * "Uygulamaların üstünde çalış" (yüzen bivaydi) — saf mantık (birim testli). Android tarafı: [FloatingOverlay],
 * [FloatingService], çizim: FloatingPanel.kt. Araca hiçbir komut yok; yalnız kendi penceremiz ve uygulama açma.
 */

/** Ayar (AppSettings.floatingMode): sıra = saklanan değer. */
enum class FloatingMode(val index: Int, val title: String) {
    Off(0, "Kapalı"), Bubble(1, "Balon"), MiniDock(2, "Mini dock"), InfoPill(3, "Bilgi hapı");

    companion object {
        fun fromIndex(i: Int): FloatingMode = entries.firstOrNull { it.index == i } ?: Off
    }
}

/** Ekranda çizilen biçim. Balon ve Bilgi hapı dokununca yanında mini dock şeridi açar ([FloatingLayout.expanded]). */
enum class FloatingForm { Bubble, MiniDock, InfoPill }

data class FloatingLayout(val form: FloatingForm, val expanded: Boolean, val compacted: Boolean)

object FloatingPolicy {
    /** Pencere eklenmeli mi: ayar açık + izin + ekran açık + bivaydi'nin kendi penceresi görünmüyor. */
    fun shouldAttach(mode: FloatingMode, permission: Boolean, screenOn: Boolean, bivaydiVisible: Boolean): Boolean =
        mode != FloatingMode.Off && permission && screenOn && !bivaydiVisible

    /**
     * Çizilecek biçim. Bölünmüş ekranda ya da tam ekran video oynatan uygulamada her biçim balona küçülür
     * ([FloatingLayout.compacted]); kullanıcı balona dokunursa şerit yine açılabilir (kendi isteği).
     */
    fun layout(mode: FloatingMode, splitScreen: Boolean, fullScreenVideo: Boolean, userExpanded: Boolean): FloatingLayout {
        val compact = splitScreen || fullScreenVideo
        return when {
            compact -> FloatingLayout(FloatingForm.Bubble, userExpanded, compacted = mode != FloatingMode.Bubble)
            mode == FloatingMode.MiniDock -> FloatingLayout(FloatingForm.MiniDock, expanded = true, compacted = false)
            mode == FloatingMode.InfoPill -> FloatingLayout(FloatingForm.InfoPill, userExpanded, compacted = false)
            else -> FloatingLayout(FloatingForm.Bubble, userExpanded, compacted = false)
        }
    }

    /**
     * Öndeki uygulama tam ekran video mu (sezgisel):
     *  - Sistem çubukları bu oturumda görünürken gizlendiyse (uygulama sürükleyici kipe geçti) ve gizleyen bizim
     *    "Her yerde" ayarımız değilse. Çubuklar hiç görünmediyse (BYD çubukları ayrı pencere olabilir) bu işaret
     *    kullanılmaz — yoksa yüzen panel her zaman balon kalırdı.
     *  - Ya da öndeki uygulama bilinen bir video uygulaması ve medya çalıyor.
     */
    fun fullScreenVideo(
        barsVisible: Boolean?,
        barsEverVisible: Boolean,
        policyHidesBars: Boolean,
        foregroundPackage: String?,
        mediaPlaying: Boolean,
    ): Boolean {
        val immersive = barsVisible == false && barsEverVisible && !policyHidesBars
        val video = foregroundPackage != null && VideoApps.isVideo(foregroundPackage) && mediaPlaying
        return immersive || video
    }
}

/** Bilinen video oynatıcılar (tam paket + güvenli ipuçları). Müzik uygulamaları (YouTube Music) video sayılmaz. */
object VideoApps {
    private val EXACT = setOf(
        "com.google.android.youtube",
        "com.netflix.mediaclient",
        "com.amazon.avod.thirdpartyclient",
        "com.disney.disneyplus",
        "org.videolan.vlc",
        "org.xbmc.kodi",
        "com.mxtech.videoplayer.ad",
        "com.mxtech.videoplayer.pro",
    )
    private val HINTS = listOf("iptv", "videoplayer", "netflix", "youtube")
    private val NOT_VIDEO = listOf("music", "kids.music")

    fun isVideo(pkg: String): Boolean {
        val p = pkg.lowercase()
        if (p in EXACT) return true
        if (NOT_VIDEO.any { p.contains(it) }) return false
        return HINTS.any { p.contains(it) }
    }
}

/**
 * Balon / bilgi hapı kenara yapışır: yatayda en yakın kenar (sol/sağ), dikeyde ekran yüksekliğinin oranı olarak saklanır
 * (yön değişince de doğru yerde kalır). Tüm değerler piksel.
 */
object FloatingSnap {
    enum class Side { Start, End }

    fun side(centerX: Float, screenW: Float): Side = if (centerX < screenW / 2f) Side.Start else Side.End

    fun xFor(side: Side, w: Float, screenW: Float, margin: Float): Float =
        if (side == Side.Start) margin else (screenW - w - margin).coerceAtLeast(margin)

    /** Üst kenar → oran (0 = en üst, 1 = en alt). */
    fun fraction(top: Float, h: Float, screenH: Float, margin: Float): Float {
        val room = screenH - h - margin * 2f
        if (room <= 0f) return 0.5f
        return ((top - margin) / room).coerceIn(0f, 1f)
    }

    /** Oran → üst kenar (ekrandan taşmaz). */
    fun topFor(fraction: Float, h: Float, screenH: Float, margin: Float): Float {
        val room = (screenH - h - margin * 2f).coerceAtLeast(0f)
        val f = if (fraction.isNaN()) 0.5f else fraction.coerceIn(0f, 1f)
        return margin + f * room
    }
}

/**
 * Kullanım olaylarından (UsageStatsManager) öndeki uygulama, bölünmüş ekran ve son uygulamalar. Olaylar sırayla
 * verilir; durum çağrılar arasında korunur. Görünür = RESUMED (DURAKLATILDI hâlâ görünür; bölünmüş ekranda odakta
 * olmayan bölme) ve henüz STOPPED gelmemiş etkinlik.
 */
class ForegroundTracker(
    private val ownPackage: String,
    /** Sayılmayan paketler (sistem arayüzü, BYD ana ekranı). */
    private val ignored: (String) -> Boolean = { false },
) {
    private val visible = LinkedHashMap<String, Long>()
    private val order = ArrayDeque<String>()
    private var lastResumed: String? = null

    fun onEvent(pkg: String, cls: String?, type: Int, timeMs: Long) {
        val key = "$pkg/${cls.orEmpty()}"
        when (type) {
            RESUMED -> {
                visible[key] = timeMs
                lastResumed = pkg
                if (pkg != ownPackage && !ignored(pkg)) {
                    order.remove(pkg)
                    order.addFirst(pkg)
                    while (order.size > MAX_RECENT) order.removeLast()
                }
            }
            STOPPED -> visible.remove(key)
            else -> Unit
        }
    }

    /** Görünür (bizim ve yok sayılanlar hariç) paketler. */
    fun visiblePackages(): Set<String> =
        visible.keys.map { it.substringBefore('/') }.filterTo(LinkedHashSet()) { it != ownPackage && !ignored(it) }

    /** İki farklı uygulama aynı anda görünür → bölünmüş ekran. */
    fun splitScreen(): Boolean = visiblePackages().size >= 2

    /** Son öne gelen uygulama (bizimki ya da yok sayılan olabilir). */
    fun foreground(): String? = lastResumed

    /** En yeni önce, en çok [n]; [exclude] (ör. şu an öndeki) hariç. */
    fun recent(n: Int, exclude: Set<String> = emptySet()): List<String> = order.filter { it !in exclude }.take(n)

    companion object {
        /** UsageEvents.Event.ACTIVITY_RESUMED / ACTIVITY_PAUSED / ACTIVITY_STOPPED (API 29). */
        const val RESUMED = 1
        const val PAUSED = 2
        const val STOPPED = 23
        const val MAX_RECENT = 12
    }
}

/** Bilgi hapı metinleri (saf). */
object FloatingText {
    /** Mesafe: 1 km altı 10 m'ye yuvarlı, üstü bir ondalık ("1,4 km"). */
    fun distance(m: Int): String =
        if (m >= 1000) String.format(java.util.Locale("tr", "TR"), "%.1f km", m / 1000f) else "${(m + 5) / 10 * 10} m"
}
