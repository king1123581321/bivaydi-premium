package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.camera.CameraFit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Kamera önizlemesi center-crop matematiği: görünüm her zaman tam dolar (siyah şerit yok), görüntü oranı korunur
 * (basıklık yok), kırpma en azdır (bir eksen görünüme tam oturur); 90/270'te genişlik/yükseklik yer değiştirir.
 */
class CameraFitTest {
    private val eps = 0.01f

    private data class Quad(val minX: Float, val maxX: Float, val minY: Float, val maxY: Float, val aspect: Float)

    /** TextureView içeriği başlangıçta görünüm dikdörtgenini kaplar; matrisle nereye gittiğine bakılır. */
    private fun mapped(viewW: Float, viewH: Float, bw: Int, bh: Int, rot: Int): Quad {
        val m = CameraFit.centerCrop(viewW, viewH, bw, bh, rot)
        fun x(px: Float, py: Float) = m[0] * px + m[1] * py + m[2]
        fun y(px: Float, py: Float) = m[3] * px + m[4] * py + m[5]
        val pts = listOf(0f to 0f, viewW to 0f, 0f to viewH, viewW to viewH).map { (px, py) -> x(px, py) to y(px, py) }
        // İçeriğin x kenarı karenin genişliğine, y kenarı yüksekliğine karşılık gelir: oranları kare oranı olmalı.
        val edgeW = hypot(m[0] * viewW, m[3] * viewW)
        val edgeH = hypot(m[1] * viewH, m[4] * viewH)
        return Quad(pts.minOf { it.first }, pts.maxOf { it.first }, pts.minOf { it.second }, pts.maxOf { it.second }, edgeW / edgeH)
    }

    private val views = listOf(1160f to 690f, 1792f to 720f, 720f to 1000f, 670f to 520f, 440f to 600f)
    private val buffers = listOf(1920 to 1080, 1440 to 1080, 1280 to 720, 640 to 480)

    @Test fun fillsViewWithoutBarsOrDistortionForAllQuarterTurns() {
        for ((vw, vh) in views) for ((bw, bh) in buffers) for (rot in listOf(0, 90, 180, 270)) {
            val q = mapped(vw, vh, bw, bh, rot)
            val tag = "view=${vw}x$vh buf=${bw}x$bh rot=$rot"
            assertTrue("sol/üst boşluk: $tag", q.minX <= eps && q.minY <= eps)
            assertTrue("sağ/alt boşluk: $tag", q.maxX >= vw - eps && q.maxY >= vh - eps)
            assertEquals("oran bozuk: $tag", bw.toFloat() / bh, q.aspect, 0.001f)
            val tight = abs((q.maxX - q.minX) - vw) < eps || abs((q.maxY - q.minY) - vh) < eps
            assertTrue("gereğinden çok kırpma: $tag", tight)
        }
    }

    @Test fun quarterTurnSwapsVisibleWidthAndHeight() {
        // 16:9 kare, 90° döndürülünce dikey (9:16) görünür: görünen genişlik < yükseklik.
        val q = mapped(1000f, 1000f, 1920, 1080, 90)
        assertTrue(q.maxX - q.minX < q.maxY - q.minY)
        val q0 = mapped(1000f, 1000f, 1920, 1080, 0)
        assertTrue(q0.maxX - q0.minX > q0.maxY - q0.minY)
    }

    @Test fun matchingAspectIsIdentity() {
        val m = CameraFit.centerCrop(1920f, 1080f, 1920, 1080, 0)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f), m, 1e-4f)
    }

    @Test fun invalidSizesGiveIdentity() {
        assertArrayEquals(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f), CameraFit.centerCrop(0f, 100f, 1920, 1080, 90), 0f)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f), CameraFit.centerCrop(100f, 100f, 0, 1080, 0), 0f)
    }
}
