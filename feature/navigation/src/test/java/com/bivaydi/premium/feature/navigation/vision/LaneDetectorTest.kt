package com.bivaydi.premium.feature.navigation.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class LaneDetectorTest {
    private val w = 480
    private val h = 270
    private val horizon = 0.42f
    private val vpX = 250.0
    private val vpY = horizon * h // kaybolma noktası ufukta

    /** Sol/sağ çizginin alt kenardaki x'i [xl], [xr]; ikisi de (vpX, vpY) noktasına yakınsar. */
    private fun lineX(xBottom: Double, y: Double): Double {
        val t = (y - vpY) / (h - 1 - vpY)
        return vpX + (xBottom - vpX) * t
    }

    private fun synthetic(xl: Double, xr: Double, dashed: Boolean = false, noise: Int = 0): IntArray {
        val rnd = Random(7)
        val img = IntArray(w * h) { 70 + if (noise > 0) rnd.nextInt(noise) else 0 }
        for (y in (vpY.toInt() + 1) until h) {
            val t = (y - vpY) / (h - 1 - vpY)
            val half = 1.0 + 4.0 * t
            for (xb in listOf(xl, xr)) {
                // Kesikli çizgi: sağ çizgi her 20 satırda 12 satır boyalı.
                if (dashed && xb == xr && (y / 10) % 3 == 0) continue
                val cx = lineX(xb, y.toDouble())
                val from = (cx - half).toInt().coerceAtLeast(0)
                val to = (cx + half).toInt().coerceAtMost(w - 1)
                for (x in from..to) img[y * w + x] = 225
            }
        }
        // Birkaç rastgele parlak leke (gürültü/aykırı değer)
        repeat(40) {
            val x = rnd.nextInt(w); val y = (vpY + 10 + rnd.nextInt((h - vpY - 12).toInt())).toInt()
            img[y * w + x] = 230
        }
        return img
    }

    @Test
    fun detectsBothLines_onSyntheticRoad() {
        val xl = 110.0; val xr = 430.0
        val d = LaneDetector().detect(synthetic(xl, xr), w, h, horizon)
        assertNotNull(d.left)
        assertNotNull(d.right)
        val l = d.left!!
        val r = d.right!!
        for (yn in listOf(0.6, 0.75, 0.9)) {
            val y = yn * h
            assertEquals(lineX(xl, y) / w, l.xAt(yn), 0.012)
            assertEquals(lineX(xr, y) / w, r.xAt(yn), 0.012)
        }
        assertTrue("sol güven ${l.confidence}", l.confidence > 0.5f)
        assertTrue("sağ güven ${r.confidence}", r.confidence > 0.5f)
        assertTrue(d.confidence > 0.5f)
        assertTrue(l.yTop >= horizon && l.yBottom <= 1f)

        // Şerit ortası: (xl+xr)/2 = 270 px → +20 px sağda (alt kenarda); 0.9 satırında oransal.
        val res = VisionResult(leftFit = l, rightFit = r, laneConfidence = d.confidence)
        val yn = 0.9f
        val expected = ((lineX(xl, yn * h.toDouble()) + lineX(xr, yn * h.toDouble())) / 2.0 / w - 0.5).toFloat()
        assertEquals(expected, res.laneCenterOffsetAt(yn)!!, 0.012f)
        assertTrue(res.laneCenterOffsetAt(yn)!! > 0f)
    }

    @Test
    fun dashedLine_andNoise_stillFit() {
        val xl = 60.0; val xr = 400.0
        val d = LaneDetector().detect(synthetic(xl, xr, dashed = true, noise = 8), w, h, horizon)
        assertNotNull(d.left)
        assertNotNull(d.right)
        assertEquals(lineX(xr, 0.85 * h) / w, d.right!!.xAt(0.85), 0.015)
    }

    @Test
    fun emptyRoad_noLanes() {
        val img = IntArray(w * h) { 90 }
        val d = LaneDetector().detect(img, w, h, horizon)
        assertNull(d.left)
        assertNull(d.right)
        assertEquals(0f, d.confidence, 0f)
        assertNull(VisionResult().laneCenterOffsetAt(0.8f))
    }

    @Test
    fun badInput_isSafe() {
        assertNull(LaneDetector().detect(IntArray(10), w, h, horizon).left)
    }

    @Test
    fun smoother_emaAndDecay() {
        val s = LaneSmoother(alpha = 0.5, decay = 0.5f)
        val a = LaneFit(0.0, 0.0, 0.30, 0.5f, 0.95f, 0.8f)
        val b = LaneFit(0.0, 0.0, 0.34, 0.5f, 0.95f, 0.8f)
        s.update(LaneDetection(a, null))
        val out = s.update(LaneDetection(b, null)).left!!
        assertTrue(out.c > 0.30 && out.c < 0.34)
        // Kayıp karelerde güven azalır, sonunda düşer.
        var last: LaneFit? = out
        repeat(6) { last = s.update(LaneDetection.NONE).left }
        assertNull(last)
        // Büyük sıçrama: sıfırlanır ama güven düşük tutulur.
        s.update(LaneDetection(a, null))
        val jump = s.update(LaneDetection(LaneFit(0.0, 0.0, 0.10, 0.5f, 0.95f, 0.9f), null)).left!!
        assertEquals(0.10, jump.c, 1e-9)
        assertTrue(jump.confidence < 0.5f)
    }

    @Test
    fun solve3_quadraticExact() {
        val m = LaneDetector.solveExact(doubleArrayOf(0.3, 0.5), doubleArrayOf(0.25, 0.7), doubleArrayOf(0.4, 0.95))!!
        assertEquals(0.3, LaneDetector.eval(m, 0.5), 1e-9)
        assertEquals(0.25, LaneDetector.eval(m, 0.7), 1e-9)
        assertEquals(0.4, LaneDetector.eval(m, 0.95), 1e-9)
        assertTrue(abs(m[0]) > 0)
    }
}
