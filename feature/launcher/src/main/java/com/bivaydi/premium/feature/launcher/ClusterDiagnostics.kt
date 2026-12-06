package com.bivaydi.premium.feature.launcher

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs

/** Göstergede o an ne çiziliyor (tanı satırı için). */
enum class ClusterContentMode(val label: String) {
    DESIGN("kadran tasarımı"),
    MAP("BYD penceresi · harita"),
    FALLBACK("BYD penceresi · yedek çizim"),
}

/** Gösterge projeksiyonunun anlık durumu: hangi ekran, hangi yerleşim, ne çiziliyor, harita kare üretti mi. */
data class ClusterDiag(
    val displayId: Int? = null,
    val displayName: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val layout: ClusterLayout? = null,
    /** "Presentation" / "Etkinlik". */
    val via: String? = null,
    val mode: ClusterContentMode? = null,
    val mapReady: Boolean = false,
)

/**
 * Gösterge tanısı: ayarlardaki durum satırına ve CarLink durumuna yazılır. Yalnız okunur bilgi.
 * Ekran bilgisini [ClusterPresentationManager], içerik kipini/harita durumunu göstergedeki [BydClusterWindow] yazar.
 */
object ClusterDiagnostics {
    private val _state = MutableStateFlow(ClusterDiag())
    val state: StateFlow<ClusterDiag> = _state.asStateFlow()

    fun attached(displayId: Int, name: String, width: Int, height: Int, layout: ClusterLayout, via: String) =
        _state.update { it.copy(displayId = displayId, displayName = name, width = width, height = height, layout = layout, via = via) }

    fun detached() = _state.update { ClusterDiag() }

    fun content(mode: ClusterContentMode, mapReady: Boolean) =
        _state.update { if (it.mode == mode && it.mapReady == mapReady) it else it.copy(mode = mode, mapReady = mapReady) }

    /** Tek satırlık tanı metni (saf; birim testli). Bağlı değilse boş. */
    fun line(d: ClusterDiag): String {
        if (d.displayId == null) return ""
        val parts = mutableListOf<String>()
        parts += "Ekran #${d.displayId} ${d.displayName ?: "?"} ${d.width}×${d.height}"
        d.layout?.let { parts += "yerleşim ${it.suffix}" }
        d.via?.let { parts += it }
        d.mode?.let { parts += it.label }
        if (d.mode == ClusterContentMode.MAP || d.mode == ClusterContentMode.FALLBACK) {
            parts += if (d.mapReady) "harita hazır" else "harita kare üretmedi"
        }
        return parts.joinToString(" · ")
    }
}

/** Harita kare üretmezse yedek çizime geçiş zamanlaması (saf; birim testli). */
object ClusterFallbackPolicy {
    const val TIMEOUT_MS = 3_000L

    /** Harita hazır değilse ve pencere [TIMEOUT_MS]'den uzun süredir açıksa yedek çizim gösterilir. */
    fun showFallback(mapReady: Boolean, startedAtMs: Long, nowMs: Long): Boolean =
        !mapReady && nowMs - startedAtMs >= TIMEOUT_MS

    /** Yedeğe geçmek için kalan süre (ms); geçildiyse ya da harita hazırsa 0. */
    fun remainingMs(mapReady: Boolean, startedAtMs: Long, nowMs: Long): Long =
        if (mapReady) 0L else (TIMEOUT_MS - (nowMs - startedAtMs)).coerceAtLeast(0L)
}

/**
 * "Göstergeye test görüntüsü gönder": projeksiyon gösterge ekranına ulaşıyor mu, sahibi gözüyle doğrulasın diye
 * tüm ekranı [DURATION_MS] boyunca parlak bir desenle kaplar. Saat: SystemClock.elapsedRealtime.
 */
object ClusterTestPattern {
    const val DURATION_MS = 10_000L
    private val _until = MutableStateFlow(0L)
    /** Desenin biteceği an (elapsedRealtime ms); 0 = kapalı. */
    val until: StateFlow<Long> = _until.asStateFlow()

    fun start(nowMs: Long) { _until.value = nowMs + DURATION_MS }
    fun stop() { _until.value = 0L }

    fun isActive(untilMs: Long, nowMs: Long): Boolean = untilMs > 0L && nowMs < untilMs

    /** Ekrandaki geri sayım (tam saniye, yukarı yuvarlanır). */
    fun secondsLeft(untilMs: Long, nowMs: Long): Int =
        if (!isActive(untilMs, nowMs)) 0 else ((untilMs - nowMs + 999) / 1000).toInt()
}

/** Gösterge ekranı geometrisi (saf; birim testli). */
object ClusterGeometry {
    private const val FULL_ASPECT = 1920f / 720f

    /**
     * Ekran tam gösterge tuvali mi (≈ 1920×720 oranı)? Değilse ekranın kendisi BYD penceresidir
     * (ör. 600×720 sade pencere) ve içerik tüm ekranı doldurur; yerleşim kırpması uygulanmaz.
     */
    fun isFullClusterCanvas(width: Float, height: Float): Boolean =
        width > 0f && height > 0f && abs(width / height - FULL_ASPECT) < 0.35f

    /**
     * BYD penceresinde bilginin konacağı güvenli bölge (genişlik/yükseklik kesirleri: sol, üst, genişlik).
     * Geniş pencere (harita profili): BYD okumaları kenarlarda → orta %35–64. Dar pencere (sade profil): neredeyse tamamı.
     */
    fun safeArea(width: Float, height: Float): SafeArea =
        if (height > 0f && width / height < 1.3f) SafeArea(0.06f, 0.10f, 0.88f) else SafeArea(0.355f, 0.16f, 0.29f)

    data class SafeArea(val left: Float, val top: Float, val width: Float)
}
