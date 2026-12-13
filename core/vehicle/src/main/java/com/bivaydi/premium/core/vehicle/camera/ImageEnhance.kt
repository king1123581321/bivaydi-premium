package com.bivaydi.premium.core.vehicle.camera

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * AR kamera görüntüsü için HAFİF görüntü iyileştirme (yapay zekâ ile netleştirme DEĞİL): otomatik seviye
 * (siyah/beyaz noktası germe), gece parlatma ve renk doygunluğu — tek bir 4×5 renk matrisi. TextureView'ın katman
 * boyasına (`setLayerPaint` + ColorMatrixColorFilter) verilir; GPU bileşimde uygular, kare hızına etkisi yoktur.
 * Keskinleştirme (unsharp mask) ve uzamsal gürültü azaltma renk matrisiyle yapılamaz; gece yalnız renk (kroma)
 * gürültüsü doygunluk düşürülerek bastırılır.
 */
enum class ImageEnhanceMode(val label: String) {
    OFF("Kapalı"),
    AUTO("Otomatik"),
    STRONG("Güçlü");

    companion object {
        val DEFAULT = AUTO
        fun fromOrdinal(i: Int): ImageEnhanceMode = entries.getOrNull(i) ?: DEFAULT
    }
}

/** Ayar deposu (süreç tekili): "Görüntü iyileştirme", varsayılan Otomatik. */
class ImageEnhanceStore private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("bivaydi_camera_enhance", Context.MODE_PRIVATE)
    private val _mode = MutableStateFlow(ImageEnhanceMode.fromOrdinal(prefs.getInt(K_MODE, ImageEnhanceMode.DEFAULT.ordinal)))
    val mode: StateFlow<ImageEnhanceMode> = _mode.asStateFlow()

    fun setMode(m: ImageEnhanceMode) {
        prefs.edit().putInt(K_MODE, m.ordinal).apply()
        _mode.value = m
    }

    companion object {
        private const val K_MODE = "mode"
        @Volatile private var instance: ImageEnhanceStore? = null
        fun get(context: Context): ImageEnhanceStore =
            instance ?: synchronized(this) { instance ?: ImageEnhanceStore(context).also { instance = it } }
    }
}

/** Küçük karenin parlaklık yüzdelikleri (0..255). */
data class LumaStats(val p5: Float, val p50: Float, val p95: Float) {
    companion object {
        /** ARGB pikselleri ([n] adet) → yüzdelikler (256 kutulu histogram). Boşsa null. */
        fun of(argb: IntArray, n: Int = argb.size): LumaStats? {
            val count = n.coerceAtMost(argb.size)
            if (count <= 0) return null
            val hist = IntArray(256)
            for (i in 0 until count) {
                val p = argb[i]
                val y = (((p shr 16) and 0xFF) * 54 + ((p shr 8) and 0xFF) * 183 + (p and 0xFF) * 19) shr 8
                hist[y.coerceIn(0, 255)]++
            }
            fun pct(q: Float): Float {
                val target = (count * q).toInt().coerceIn(0, count - 1)
                var acc = 0
                for (v in 0..255) { acc += hist[v]; if (acc > target) return v.toFloat() }
                return 255f
            }
            return LumaStats(pct(0.05f), pct(0.5f), pct(0.95f))
        }
    }
}

/** Renk matrisi parametreleri: çıktı = kazanç·(doygunluk(girdi)) + kayma. */
data class EnhanceParams(val gain: Float = 1f, val offset: Float = 0f, val saturation: Float = 1f) {
    /** Etkisi algılanamayacak kadar küçükse true (filtre kaldırılır). */
    val isIdentity: Boolean get() = abs(gain - 1f) < 0.03f && abs(offset) < 3f && abs(saturation - 1f) < 0.03f

    /** Android `ColorMatrix` sırası (4×5, satır öncelikli; kayma 0..255 ölçeğinde). */
    fun colorMatrix(): FloatArray {
        val s = saturation
        val lr = 0.2126f * (1f - s)
        val lg = 0.7152f * (1f - s)
        val lb = 0.0722f * (1f - s)
        val g = gain
        return floatArrayOf(
            g * (lr + s), g * lg, g * lb, 0f, offset,
            g * lr, g * (lg + s), g * lb, 0f, offset,
            g * lr, g * lg, g * (lb + s), 0f, offset,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    companion object { val IDENTITY = EnhanceParams() }
}

/**
 * Saf iyileştirme kararı. `PowerManager.THERMAL_STATUS_*` (0..6) ile: SEVERE (3) ve üstünde kapalı, MODERATE (2)'de
 * Güçlü → Otomatik.
 */
object ImageEnhancer {
    const val THERMAL_MODERATE = 2
    const val THERMAL_SEVERE = 3

    fun effectiveMode(mode: ImageEnhanceMode, thermalStatus: Int): ImageEnhanceMode = when {
        mode == ImageEnhanceMode.OFF -> ImageEnhanceMode.OFF
        thermalStatus >= THERMAL_SEVERE -> ImageEnhanceMode.OFF
        thermalStatus >= THERMAL_MODERATE && mode == ImageEnhanceMode.STRONG -> ImageEnhanceMode.AUTO
        else -> mode
    }

    /** Gece sayılan ortanca parlaklık (0..255). */
    const val NIGHT_MEDIAN = 55f

    /**
     * Hedef parametreler. p5..p95 aralığı ~8..240'a gerilir; kazanç sınırlı (Otomatik 1,5 /
     * Güçlü 2,2; gece 2,0 / 2,8). Gece ortanca çok düşükse ek parlatma; doygunluk gece düşürülür (renk gürültüsü).
     * Kare ölçülemiyorsa (null) ya da mod kapalıysa [EnhanceParams.IDENTITY].
     */
    fun target(mode: ImageEnhanceMode, stats: LumaStats?): EnhanceParams {
        if (mode == ImageEnhanceMode.OFF || stats == null) return EnhanceParams.IDENTITY
        val strong = mode == ImageEnhanceMode.STRONG
        val night = stats.p50 < NIGHT_MEDIAN
        val maxGain = when {
            night && strong -> 2.8f
            night -> 2.0f
            strong -> 2.2f
            else -> 1.5f
        }
        val minGain = if (strong) 1.12f else 1.04f
        val lo = stats.p5.coerceIn(0f, 200f)
        val hi = stats.p95.coerceIn(lo + 1f, 255f)
        val span = (hi - lo).coerceAtLeast(24f)
        var gain = (232f / span).coerceIn(minGain, maxGain)
        if (night) {
            // Ortanca hedefi: Otomatik ~70, Güçlü ~90 (kazanç sınırı içinde).
            val want = if (strong) 90f else 70f
            val needed = want / (stats.p50 - lo + 8f).coerceAtLeast(8f)
            gain = maxOf(gain, needed.coerceAtMost(maxGain))
        }
        // Gündüz: aralığın ortası hedef ortaya (124) — kontrast iki yönde artar, beyazlar kararmaz; siyahlar 8'in altına
        // çekilmez. Gece: siyah noktası 8'e sabit (siyahlar griye kalkmasın, gürültü büyümesin). Kayma sınırlı.
        val blackAnchored = 8f - gain * lo
        val offset = (if (night) blackAnchored else maxOf(blackAnchored, 124f - gain * (lo + hi) / 2f)).coerceIn(-120f, 40f)
        val sat = when {
            night && strong -> 0.85f
            night -> 0.9f
            strong -> 1.2f
            else -> 1.08f
        }
        return EnhanceParams(gain, offset, sat)
    }
}

/**
 * Titremeyi önleyen üstel yumuşatma (saf). Ayrıca görüntü okuması (getBitmap) uygulanmış filtreyi İÇERSE bile kararlı
 * kalır: geri besleme döngüsünde α ≤ 0,3 ile salınım sönümlenir (etki yalnız biraz zayıflar).
 */
class EnhanceSmoother(private val alpha: Float = 0.25f) {
    var current: EnhanceParams = EnhanceParams.IDENTITY
        private set

    fun update(target: EnhanceParams): EnhanceParams {
        val c = current
        current = EnhanceParams(
            gain = c.gain + (target.gain - c.gain) * alpha,
            offset = c.offset + (target.offset - c.offset) * alpha,
            saturation = c.saturation + (target.saturation - c.saturation) * alpha,
        )
        return current
    }

    /** Kapalı/ısı: hemen özdeşe dön (yavaş sönme yok). */
    fun reset() { current = EnhanceParams.IDENTITY }
}
