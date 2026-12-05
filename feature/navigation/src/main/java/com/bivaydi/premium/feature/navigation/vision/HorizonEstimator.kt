package com.bivaydi.premium.feature.navigation.vision

import kotlin.math.abs

/**
 * Kendi kendine ufuk / sapma (yaw) kalibrasyonu (saf Kotlin, Android'siz).
 *
 * Düz yolda sol ve sağ şerit çizgileri ufuktaki kaybolma noktasında kesişir. Her karede iki şerit
 * uydurmasının alt kısımdaki teğetleri kesiştirilir; kesişimin y'si ufku, x − 0,5'i kameranın yatay
 * sapmasını verir. Yalnız güvenilir örnekler kabul edilir (güven ≥ [minConfidence], iki çizgi de var,
 * nokta makul bölgede, hız ≥ [minSpeedKmh] → büyük olasılıkla düz sürüş). Son [window] örneğin medyanı
 * aykırı değerleri eler, üstüne EMA titremeyi alır; en az [minSamples] örnekten sonra yayınlanır.
 *
 * Kalıcılık (kamera başına) bu sınıfın dışında, Android tarafında yapılır: [seed] ile geri yüklenir.
 */
class HorizonEstimator(
    private val minConfidence: Float = 0.55f,
    private val minSpeedKmh: Float = 25f,
    private val window: Int = 40,
    private val minSamples: Int = 15,
    private val emaAlpha: Float = 0.15f,
    private val yMin: Float = 0.2f,
    private val yMax: Float = 0.7f,
    private val xMin: Float = 0.3f,
    private val xMax: Float = 0.7f,
) {
    /** Tek bir kaybolma noktası örneği (normalize: x soldan, y yukarıdan). */
    data class VanishingPoint(val x: Float, val y: Float)

    private val ys = ArrayDeque<Float>()
    private val xs = ArrayDeque<Float>()
    private var emaY: Float? = null
    private var emaX: Float? = null
    private var seeded = false

    /** Toplam kabul edilen örnek sayısı (pencereden düşenler dahil). */
    var acceptedCount: Int = 0
        private set

    /** Öğrenilen ufuk (kare yüksekliğinin oranı); yeterli örnek ya da kayıtlı değer yoksa null. */
    val horizonFraction: Float?
        get() = if (isReady) emaY else null

    /** Kaybolma noktası x − 0,5 (kare genişliğinin oranı, + sağ), ±[MAX_YAW] ile sınırlı; hazır değilse null. */
    val yawOffsetFraction: Float?
        get() = if (isReady) emaX?.let { (it - 0.5f).coerceIn(-MAX_YAW, MAX_YAW) } else null

    /** Pencerede kaç örnek var (öğrenme ilerlemesi için). */
    val sampleCount: Int get() = ys.size

    val isReady: Boolean get() = emaY != null && (seeded || ys.size >= minSamples)

    /** Önceki oturumda öğrenilmiş değerle hemen başla. */
    fun seed(horizonFraction: Float, yawOffsetFraction: Float = 0f) {
        if (!horizonFraction.isFinite() || !yawOffsetFraction.isFinite()) return
        emaY = horizonFraction.coerceIn(yMin, yMax)
        emaX = 0.5f + yawOffsetFraction.coerceIn(-MAX_YAW, MAX_YAW)
        seeded = true
    }

    fun reset() {
        ys.clear(); xs.clear(); emaY = null; emaX = null; seeded = false; acceptedCount = 0
    }

    /** Görüntü YZ sonucundan bir örnek sun; kabul edildiyse true. */
    fun offer(r: VisionResult, speedKmh: Float): Boolean = offer(r.leftFit, r.rightFit, r.laneConfidence, speedKmh)

    fun offer(left: LaneFit?, right: LaneFit?, confidence: Float, speedKmh: Float): Boolean {
        if (!(speedKmh >= minSpeedKmh)) return false
        if (!(confidence >= minConfidence)) return false
        val vp = vanishingPoint(left ?: return false, right ?: return false) ?: return false
        if (vp.y < yMin || vp.y > yMax) return false
        if (vp.x < xMin || vp.x > xMax) return false
        ys.addLast(vp.y); xs.addLast(vp.x)
        while (ys.size > window) { ys.removeFirst(); xs.removeFirst() }
        acceptedCount++
        if (ys.size >= minSamples || seeded) {
            val my = median(ys)
            val mx = median(xs)
            val py = emaY
            val px = emaX
            // Kayıtlı değer yoksa ilk yayın doğrudan medyandır; sonra EMA.
            emaY = if (py == null) my else py + (my - py) * emaAlpha
            emaX = if (px == null) mx else px + (mx - px) * emaAlpha
        }
        return true
    }

    companion object {
        const val MAX_YAW = 0.15f

        /**
         * Sol ve sağ uydurmanın alt uçtaki teğetlerinin kesişimi. Teğetler ortak bir satırda
         * (iki uydurmanın alt sınırlarından küçüğü) alınır. Çizgiler yukarı doğru yakınsamıyorsa null.
         */
        fun vanishingPoint(left: LaneFit, right: LaneFit): VanishingPoint? {
            val y0 = minOf(left.yBottom, right.yBottom).toDouble()
            val xl = left.xAt(y0)
            val xr = right.xAt(y0)
            if (xr - xl < 0.02) return null
            val sl = 2.0 * left.a * y0 + left.b // dx/dy
            val sr = 2.0 * right.a * y0 + right.b
            val ds = sl - sr
            if (abs(ds) < 1e-6) return null
            // xl + sl·(y − y0) = xr + sr·(y − y0)
            val y = y0 + (xr - xl) / ds
            if (!y.isFinite() || y >= y0) return null // kesişim aşağıda/kaputta: yakınsamıyor
            val x = xl + sl * (y - y0)
            if (!x.isFinite()) return null
            return VanishingPoint(x.toFloat(), y.toFloat())
        }

        fun median(v: Collection<Float>): Float {
            val s = v.sorted()
            val n = s.size
            if (n == 0) return Float.NaN
            return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2f
        }
    }
}
