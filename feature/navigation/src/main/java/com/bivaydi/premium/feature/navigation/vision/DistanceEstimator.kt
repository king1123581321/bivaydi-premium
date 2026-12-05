package com.bivaydi.premium.feature.navigation.vision

import kotlin.math.tan

/**
 * Tek kameradan yaklaşık mesafe (saf Kotlin). Bu bir TAHMİNDİR; güvenlik sistemi değildir.
 *
 * İki bağımsız kestirim:
 *  1) Genişlik: d ≈ gerçekGenişlik · f / kutuGenişliğiPx
 *  2) Yer düzlemi: d ≈ kameraYüksekliği · f / (kutuAltıPx − ufukPx)
 * İkisi de geçerliyse ortalaması alınır; sonuç 2..150 m dışındaysa null.
 */
class DistanceEstimator(
    val horizontalFovDeg: Double = 100.0,
    val cameraHeightM: Double = 1.3,
    val minM: Double = 2.0,
    val maxM: Double = 150.0,
) {
    fun focalPx(imageWidthPx: Int): Double = (imageWidthPx / 2.0) / tan(Math.toRadians(horizontalFovDeg / 2.0))

    /** Kutu genişliğinden; kutu kare kenarına değiyorsa (kesik) güvenilmez → null. */
    fun byWidth(cls: VehicleClass, box: NBox, imageWidthPx: Int): Double? {
        if (imageWidthPx <= 0) return null
        if (box.left <= EDGE || box.right >= 1f - EDGE) return null
        val wPx = box.width * imageWidthPx
        if (wPx < 2f) return null
        return cls.realWidthM * focalPx(imageWidthPx) / wPx
    }

    /** Kutunun alt kenarının ufuk çizgisine uzaklığından (düz yol varsayımı). */
    fun byGround(box: NBox, imageWidthPx: Int, imageHeightPx: Int, horizonFraction: Float): Double? {
        if (imageWidthPx <= 0 || imageHeightPx <= 0) return null
        if (box.bottom >= 1f - EDGE) return null // alt kenar kadrajın dışında olabilir
        val dy = (box.bottom - horizonFraction) * imageHeightPx
        if (dy < 2f) return null
        return cameraHeightM * focalPx(imageWidthPx) / dy
    }

    fun estimate(cls: VehicleClass, box: NBox, imageWidthPx: Int, imageHeightPx: Int, horizonFraction: Float): Double? {
        val sane = minM * 0.5..maxM * 1.5
        val w = byWidth(cls, box, imageWidthPx)?.takeIf { it in sane }
        val g = byGround(box, imageWidthPx, imageHeightPx, horizonFraction)?.takeIf { it in sane }
        val d = when {
            w != null && g != null -> (w + g) / 2.0
            w != null -> w
            g != null -> g
            else -> return null
        }
        return d.takeIf { it in minM..maxM }
    }

    companion object {
        private const val EDGE = 0.005f

        /** Kutu merkezi karenin orta %30'unda mı (kendi şeridimizde öndeki). */
        fun isAheadInLane(box: NBox): Boolean = box.centerX in 0.35f..0.65f
    }
}
