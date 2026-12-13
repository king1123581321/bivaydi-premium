package com.bivaydi.premium.core.vehicle.dashcam

import java.nio.ByteBuffer

/**
 * YUV_420_888 → ARGB_8888 (saf Kotlin, birim testli). Ekrandaki AR görünümüyle aynı kural ([CameraFit]): kaynak
 * saat yönünde [rotationDeg] döndürülür ve hedef orana center-crop edilir; en yakın komşu örnekleme (480×270 için
 * yeterli ve ucuz). Böylece model nöbetçide de DİK görüntü görür (yan/ters takılı kamerada algılama bozulmaz).
 *
 * Düzlemler `Image.getPlanes()` ile aynı: Y (pixelStride 1), U/V (pixelStride 1 ya da 2, NV12/NV21 aralıklı).
 */
object YuvFrameConverter {

    class Planes(
        val y: ByteBuffer, val yRowStride: Int, val yPixelStride: Int,
        val u: ByteBuffer, val v: ByteBuffer, val uvRowStride: Int, val uvPixelStride: Int,
    )

    fun convert(
        p: Planes,
        srcW: Int,
        srcH: Int,
        rotationDeg: Int,
        dst: IntArray,
        dstW: Int,
        dstH: Int,
    ): Boolean {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0 || dst.size < dstW * dstH) return false
        val rot = (((rotationDeg / 90) * 90) % 360 + 360) % 360
        val upW = if (rot % 180 == 0) srcW else srcH
        val upH = if (rot % 180 == 0) srcH else srcW
        val scale = maxOf(dstW.toFloat() / upW, dstH.toFloat() / upH)
        val offX = (upW - dstW / scale) / 2f
        val offY = (upH - dstH / scale) / 2f
        val yLimit = p.y.limit()
        val uLimit = p.u.limit()
        val vLimit = p.v.limit()
        for (dy in 0 until dstH) {
            val uy = (offY + (dy + 0.5f) / scale).toInt().coerceIn(0, upH - 1)
            for (dx in 0 until dstW) {
                val ux = (offX + (dx + 0.5f) / scale).toInt().coerceIn(0, upW - 1)
                // Dik (upright) koordinattan kaynak koordinata: kaynak saat yönünde rot döndürülerek dik görüntü oluşur.
                val sx: Int
                val sy: Int
                when (rot) {
                    90 -> { sx = uy; sy = srcH - 1 - ux }
                    180 -> { sx = srcW - 1 - ux; sy = srcH - 1 - uy }
                    270 -> { sx = srcW - 1 - uy; sy = ux }
                    else -> { sx = ux; sy = uy }
                }
                val yi = sy * p.yRowStride + sx * p.yPixelStride
                val ci = (sy shr 1) * p.uvRowStride + (sx shr 1) * p.uvPixelStride
                val yv = if (yi in 0 until yLimit) p.y.get(yi).toInt() and 0xFF else 0
                val uv = (if (ci in 0 until uLimit) p.u.get(ci).toInt() and 0xFF else 128) - 128
                val vv = (if (ci in 0 until vLimit) p.v.get(ci).toInt() and 0xFF else 128) - 128
                // BT.601 (tam aralık yaklaşık), tamsayı: 1.402, 0.344, 0.714, 1.772 × 1024
                val r = (yv + ((1436 * vv) shr 10)).coerceIn(0, 255)
                val g = (yv - ((352 * uv + 731 * vv) shr 10)).coerceIn(0, 255)
                val b = (yv + ((1815 * uv) shr 10)).coerceIn(0, 255)
                dst[dy * dstW + dx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return true
    }
}
