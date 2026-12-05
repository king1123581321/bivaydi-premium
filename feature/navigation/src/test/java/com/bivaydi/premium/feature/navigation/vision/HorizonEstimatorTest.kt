package com.bivaydi.premium.feature.navigation.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HorizonEstimatorTest {

    /** (vx, vy) kaybolma noktasından geçen, alt kenarda (y=1) [xBottom]'da olan düz çizgi. */
    private fun line(vx: Double, vy: Double, xBottom: Double, conf: Float = 0.8f): LaneFit {
        val b = (xBottom - vx) / (1.0 - vy)
        val c = vx - b * vy
        return LaneFit(0.0, b, c, (vy + 0.1).toFloat(), 0.95f, conf)
    }

    private fun pair(vx: Double, vy: Double) = line(vx, vy, 0.15) to line(vx, vy, 0.85)

    private fun HorizonEstimator.feed(vx: Double, vy: Double, n: Int, speed: Float = 60f, conf: Float = 0.8f): Int {
        var ok = 0
        repeat(n) {
            val (l, r) = pair(vx, vy)
            if (offer(l, r, conf, speed)) ok++
        }
        return ok
    }

    @Test
    fun vanishingPointOfStraightLines() {
        val (l, r) = pair(0.52, 0.44)
        val vp = HorizonEstimator.vanishingPoint(l, r)
        assertNotNull(vp)
        assertEquals(0.52f, vp!!.x, 1e-4f)
        assertEquals(0.44f, vp.y, 1e-4f)
    }

    @Test
    fun vanishingPointUsesBottomTangentOfCurvedFits() {
        // Hafif kavisli çizgiler: alt uçtaki (y=0.95) teğetlerin kesişimi beklenir.
        val l = LaneFit(0.3, -0.9, 0.6, 0.55f, 0.95f, 0.8f)
        val r = LaneFit(0.3, 0.1, 0.4, 0.55f, 0.95f, 0.8f)
        val y0 = 0.95
        val sl = 2 * 0.3 * y0 - 0.9
        val sr = 2 * 0.3 * y0 + 0.1
        val xl = l.xAt(y0)
        val xr = r.xAt(y0)
        val ey = y0 + (xr - xl) / (sl - sr)
        val ex = xl + sl * (ey - y0)
        val vp = HorizonEstimator.vanishingPoint(l, r)!!
        assertEquals(ey.toFloat(), vp.y, 1e-4f)
        assertEquals(ex.toFloat(), vp.x, 1e-4f)
    }

    @Test
    fun parallelOrDivergingLinesRejected() {
        val l = LaneFit(0.0, 0.0, 0.3, 0.5f, 0.95f, 0.8f)
        val r = LaneFit(0.0, 0.0, 0.7, 0.5f, 0.95f, 0.8f)
        assertNull(HorizonEstimator.vanishingPoint(l, r))
        // Yukarı doğru açılan çizgiler: kesişim aşağıda → red.
        val l2 = LaneFit(0.0, 0.5, -0.1, 0.5f, 0.95f, 0.8f)
        val r2 = LaneFit(0.0, -0.5, 1.1, 0.5f, 0.95f, 0.8f)
        assertNull(HorizonEstimator.vanishingPoint(l2, r2))
    }

    @Test
    fun publishesOnlyAfterMinSamples() {
        val est = HorizonEstimator()
        assertEquals(14, est.feed(0.5, 0.45, 14))
        assertNull(est.horizonFraction)
        assertNull(est.yawOffsetFraction)
        est.feed(0.5, 0.45, 1)
        assertEquals(0.45f, est.horizonFraction!!, 1e-3f)
        assertEquals(0f, est.yawOffsetFraction!!, 1e-3f)
    }

    @Test
    fun rejectsSlowLowConfidenceMissingSideAndOutOfRegion() {
        val est = HorizonEstimator()
        val (l, r) = pair(0.5, 0.45)
        assertFalse(est.offer(l, r, 0.8f, 20f)) // < 25 km/s
        assertFalse(est.offer(l, r, 0.5f, 60f)) // güven < 0.55
        assertFalse(est.offer(null, r, 0.8f, 60f))
        assertFalse(est.offer(l, null, 0.8f, 60f))
        assertFalse(est.offer(l, r, Float.NaN, 60f))
        assertEquals(0, est.feed(0.5, 0.15, 5)) // ufuk çok yukarıda
        assertEquals(0, est.feed(0.5, 0.75, 5)) // ufuk çok aşağıda
        assertEquals(0, est.feed(0.25, 0.45, 5)) // orta %40'ın dışında (sol)
        assertEquals(0, est.feed(0.75, 0.45, 5)) // orta %40'ın dışında (sağ)
        assertEquals(0, est.acceptedCount)
        assertTrue(est.offer(l, r, 0.8f, 60f))
    }

    @Test
    fun medianIgnoresOutliers() {
        val est = HorizonEstimator()
        // 40'lık pencerede 30 doğru (0.45) + 10 aykırı (0.66), karışık sırayla.
        repeat(10) {
            est.feed(0.5, 0.45, 3)
            est.feed(0.5, 0.66, 1)
        }
        assertEquals(40, est.sampleCount)
        assertEquals(0.45f, est.horizonFraction!!, 0.005f)
    }

    @Test
    fun followsSlowlyWhenCameraMoved() {
        val est = HorizonEstimator()
        est.feed(0.5, 0.40, 40)
        assertEquals(0.40f, est.horizonFraction!!, 1e-3f)
        est.feed(0.5, 0.50, 60)
        assertEquals(0.50f, est.horizonFraction!!, 0.01f)
    }

    @Test
    fun yawOffsetFromVanishingPointAndClamped() {
        val est = HorizonEstimator()
        est.feed(0.56, 0.45, 20)
        assertEquals(0.06f, est.yawOffsetFraction!!, 2e-3f)

        val est2 = HorizonEstimator()
        est2.feed(0.68, 0.45, 20)
        assertEquals(HorizonEstimator.MAX_YAW, est2.yawOffsetFraction!!, 1e-6f)
    }

    @Test
    fun seededValueAvailableImmediatelyAndRefined() {
        val est = HorizonEstimator()
        est.seed(0.38f, -0.03f)
        assertTrue(est.isReady)
        assertEquals(0.38f, est.horizonFraction!!, 1e-6f)
        assertEquals(-0.03f, est.yawOffsetFraction!!, 1e-6f)
        est.feed(0.5, 0.48, 1)
        val h = est.horizonFraction!!
        assertTrue(h > 0.38f && h < 0.48f)
    }

    @Test
    fun medianHelper() {
        assertEquals(2f, HorizonEstimator.median(listOf(3f, 1f, 2f)), 0f)
        assertEquals(2.5f, HorizonEstimator.median(listOf(4f, 1f, 2f, 3f)), 0f)
    }
}
