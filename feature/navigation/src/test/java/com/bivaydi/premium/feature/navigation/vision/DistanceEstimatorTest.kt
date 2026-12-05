package com.bivaydi.premium.feature.navigation.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.tan

class DistanceEstimatorTest {
    private val est = DistanceEstimator()
    private val w = 480
    private val h = 270
    private val horizon = 0.42f
    private val f = (w / 2.0) / tan(Math.toRadians(50.0))

    /** d metre öndeki, gerçek genişliği [realW] olan nesnenin ideal kutusu (düz yol, pinhole). */
    private fun boxAt(d: Double, realW: Double, cx: Float = 0.5f): NBox {
        val wNorm = (realW * f / d / w).toFloat()
        val bottom = horizon + (1.3 * f / d / h).toFloat()
        val top = bottom - (1.5 * f / d / h).toFloat()
        return NBox(cx - wNorm / 2, top, cx + wNorm / 2, bottom)
    }

    @Test
    fun focal_matches100DegreeFov() {
        assertEquals(240.0 / tan(Math.toRadians(50.0)), est.focalPx(480), 1e-9)
    }

    @Test
    fun car_at20m_bothMethodsAgree() {
        val b = boxAt(20.0, 1.8)
        assertEquals(20.0, est.byWidth(VehicleClass.CAR, b, w)!!, 0.2)
        assertEquals(20.0, est.byGround(b, w, h, horizon)!!, 0.2)
        assertEquals(20.0, est.estimate(VehicleClass.CAR, b, w, h, horizon)!!, 0.2)
    }

    @Test
    fun combined_isAverage_whenMethodsDisagree() {
        // Kamyon genişliğiyle 10 m'lik kutu, ama "araba" sanılırsa genişlik tahmini 10·1.8/2.5 = 7.2 m.
        val b = boxAt(10.0, 2.5)
        val d = est.estimate(VehicleClass.CAR, b, w, h, horizon)!!
        assertEquals((7.2 + 10.0) / 2.0, d, 0.15)
    }

    @Test
    fun truncatedBox_fallsBackToGround() {
        val b = boxAt(8.0, 1.8).copy(left = 0f)
        assertNull(est.byWidth(VehicleClass.CAR, b, w))
        assertEquals(8.0, est.estimate(VehicleClass.CAR, b, w, h, horizon)!!, 0.2)
    }

    @Test
    fun implausible_returnsNull() {
        // Çok yakın: kutu neredeyse tüm kareyi kaplıyor ve alt kenar dışarıda.
        assertNull(est.estimate(VehicleClass.CAR, NBox(0.01f, 0.1f, 0.99f, 1f), w, h, horizon))
        // Çok uzak: 1 px genişlik, ufkun hemen altında.
        assertNull(est.estimate(VehicleClass.CAR, NBox(0.5f, 0.41f, 0.502f, 0.421f), w, h, horizon))
        // Alt kenar ufkun üstünde ve kesik → ikisi de geçersiz.
        assertNull(est.estimate(VehicleClass.PERSON, NBox(0f, 0.1f, 0.2f, 0.3f), w, h, horizon))
    }

    @Test
    fun person_usesNarrowWidth() {
        val b = boxAt(12.0, 0.5, cx = 0.3f)
        assertEquals(12.0, est.estimate(VehicleClass.PERSON, b, w, h, horizon)!!, 0.2)
        assertNotNull(est.byWidth(VehicleClass.PERSON, b, w))
    }

    @Test
    fun aheadInLane_middle30Percent() {
        assertTrue(DistanceEstimator.isAheadInLane(NBox(0.45f, 0.5f, 0.55f, 0.6f)))
        assertTrue(DistanceEstimator.isAheadInLane(NBox(0.30f, 0.5f, 0.42f, 0.6f))) // merkez 0.36
        assertFalse(DistanceEstimator.isAheadInLane(NBox(0.1f, 0.5f, 0.3f, 0.6f)))
        assertFalse(DistanceEstimator.isAheadInLane(NBox(0.6f, 0.5f, 0.8f, 0.6f))) // merkez 0.70
    }

    @Test
    fun decoder_picksClassesByIntegralValues_andFilters() {
        val boxes = arrayOf(
            floatArrayOf(0.5f, 0.45f, 0.6f, 0.55f),
            floatArrayOf(0.5f, 0.1f, 0.6f, 0.2f),
            floatArrayOf(0.5f, 0.7f, 0.6f, 0.8f),
            floatArrayOf(0f, 0f, 0f, 0f),
        )
        val classes = floatArrayOf(2f, 16f, 7f, 0f)    // araç, köpek (izlenmez), kamyon
        val scores = floatArrayOf(0.81f, 0.9f, 0.40f, 0f)
        assertEquals(false, DetectionDecoder.firstIsClasses(scores, classes, 3))
        assertEquals(true, DetectionDecoder.firstIsClasses(classes, scores, 3))
        val unknown = mutableListOf<Int>()
        val dets = DetectionDecoder.decode(boxes, classes, scores, 3, 0.45f, w, h, horizon, est, onUnknownClass = { unknown += it })
        assertEquals(1, dets.size)
        assertEquals(VehicleClass.CAR, dets[0].cls)
        assertTrue(dets[0].aheadInLane)
        assertEquals(listOf(16), unknown)
    }

    @Test
    fun laneGeometry_lateralMeters() {
        // 0.75·(1−0.42)+0.42 satırında 0.05 sağa sapma, 480×270, h=1.35 → dx_px·h/dy_px
        val y = 0.42f + 0.58f * 0.75f
        val m = LaneGeometry.lateralMeters(0.05f, y, 0.42f, 480f, 270f, 1.35)!!
        assertEquals(0.05 * 480 * 1.35 / ((y - 0.42) * 270), m, 1e-3)
        assertNull(LaneGeometry.lateralMeters(0.05f, 0.42f, 0.42f, 480f, 270f, 1.35))
    }
}
