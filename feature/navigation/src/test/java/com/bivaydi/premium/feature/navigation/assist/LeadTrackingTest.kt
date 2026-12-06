package com.bivaydi.premium.feature.navigation.assist

import com.bivaydi.premium.feature.navigation.vision.LaneFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class LeadTrackingTest {

    // ---------------------------------------------------------------- ScalarKalman

    @Test
    fun scalarFirstMeasurementIsEstimate() {
        val k = ScalarKalman(processNoisePerS = 0.1, measurementNoise = 1.0)
        assertEquals(7.0, k.update(7.0, 0.2), 1e-9)
        assertTrue(k.initialized)
    }

    @Test
    fun scalarConvergesAndReducesNoise() {
        val k = ScalarKalman(processNoisePerS = 0.05, measurementNoise = 1.0)
        val rnd = Random(42)
        var rawErr = 0.0
        var estErr = 0.0
        repeat(200) { i ->
            val z = 10.0 + (rnd.nextDouble() - 0.5) * 2.0 // ±1
            val e = k.update(z, 0.1)
            if (i >= 50) {
                rawErr += abs(z - 10.0)
                estErr += abs(e - 10.0)
            }
        }
        assertTrue("yumuşatılmış hata ham hatanın yarısından az olmalı", estErr < rawErr * 0.5)
        assertEquals(10.0, k.estimate, 0.3)
    }

    @Test
    fun scalarLowConfidenceMovesLess() {
        val hi = ScalarKalman(0.1, 1.0).apply { update(0.0, 0.1) }
        val lo = ScalarKalman(0.1, 1.0).apply { update(0.0, 0.1) }
        val eHi = hi.update(10.0, 0.1, confidence = 1f)
        val eLo = lo.update(10.0, 0.1, confidence = 0.2f)
        assertTrue(eLo < eHi)
        assertTrue(eLo > 0.0)
    }

    @Test
    fun scalarIgnoresNonFinite() {
        val k = ScalarKalman(0.1, 1.0)
        k.update(5.0, 0.1)
        assertEquals(5.0, k.update(Double.NaN, 0.1), 1e-9)
        k.reset()
        assertFalse(k.initialized)
    }

    // ---------------------------------------------------------------- LeadRangeTracker

    @Test
    fun leadTrackerEstimatesClosingSpeed() {
        val t = LeadRangeTracker()
        var last: LeadTrack? = null
        // 50 m'den 10 m/sn yaklaşan araç, 10 kare/sn.
        for (i in 0..20) last = t.update(i * 100L, (50.0 - i * 1.0).toFloat())
        val tr = last!!
        assertEquals(-10f, tr.rangeRateMps, 1.0f)
        assertEquals(30f, tr.distanceM, 1.0f)
        assertEquals(21, tr.updates)
        assertFalse(tr.coasting)
    }

    @Test
    fun leadTrackerSmoothsNoiseAtConstantRange() {
        val t = LeadRangeTracker()
        val rnd = Random(7)
        var maxRate = 0f
        var maxDev = 0f
        for (i in 0..100) {
            val z = 20f + (rnd.nextFloat() - 0.5f) * 2f // ±1 m
            val tr = t.update(i * 100L, z)!!
            if (i >= 20) {
                maxRate = maxOf(maxRate, abs(tr.rangeRateMps))
                maxDev = maxOf(maxDev, abs(tr.distanceM - 20f))
            }
        }
        assertTrue("gürültüden büyük yaklaşma hızı çıkmamalı: $maxRate", maxRate < 2.0f)
        assertTrue("mesafe sapması: $maxDev", maxDev < 0.8f)
    }

    @Test
    fun leadTrackerResetsOnJump() {
        val t = LeadRangeTracker()
        for (i in 0..5) t.update(i * 100L, 30f)
        val g0 = t.update(600L, 30f)!!.generation
        // Başka araç öne geçti: 30 → 12 m
        val tr = t.update(700L, 12f)!!
        assertNotEquals(g0, tr.generation)
        assertEquals(12f, tr.distanceM, 1e-4f)
        assertEquals(1, tr.updates)
        assertEquals(0f, tr.rangeRateMps, 1e-6f)
    }

    @Test
    fun leadTrackerCoastsThenDrops() {
        val t = LeadRangeTracker(maxCoastMs = 600L)
        for (i in 0..5) t.update(i * 100L, 25f)
        val c = t.update(800L, null)
        assertNotNull(c)
        assertTrue(c!!.coasting)
        assertEquals(6, c.updates)
        assertNull(t.update(1_200L, null)) // son ölçümden 700 ms
        assertFalse(t.isActive)
        // Ölçümsüz başlangıç: iz yok
        assertNull(LeadRangeTracker().update(0L, null))
    }

    @Test
    fun leadTrackerRestartsAfterLongGapOrClockJump() {
        val t = LeadRangeTracker()
        for (i in 0..5) t.update(i * 100L, (40 - i).toFloat())
        val g = t.update(600L, 34f)!!.generation
        val late = t.update(2_000L, 33f)!!
        assertEquals(g + 1, late.generation)
        assertEquals(1, late.updates)
        val back = t.update(1_000L, 33f)!! // saat geri gitti
        assertEquals(g + 2, back.generation)
    }

    @Test
    fun leadTrackerIgnoresInvalidMeasurement() {
        val t = LeadRangeTracker()
        assertNull(t.update(0L, -3f))
        assertNull(t.update(0L, Float.NaN))
        assertNotNull(t.update(0L, 10f))
    }

    // ---------------------------------------------------------------- LaneFitTracker

    private fun fit(c: Double, conf: Float = 0.8f) = LaneFit(0.0, 0.0, c, 0.5f, 1f, conf)

    @Test
    fun laneTrackerReducesJitter() {
        val t = LaneFitTracker()
        val rnd = Random(3)
        var raw = 0.0
        var sm = 0.0
        for (i in 0..100) {
            val c = 0.3 + (rnd.nextDouble() - 0.5) * 0.04
            val out = t.update(fit(c), i * 100L)!!
            if (i >= 10) {
                raw += abs(c - 0.3)
                sm += abs(out.c - 0.3)
            }
        }
        assertTrue("sm=$sm raw=$raw", sm < raw * 0.8)
    }

    @Test
    fun laneTrackerFollowsSlowDriftWithSmallLag() {
        val t = LaneFitTracker()
        var out: LaneFit? = null
        for (i in 0..30) out = t.update(fit(0.2 + 0.01 * i), i * 200L)
        // 0.01/kare kaymada gecikme bir kareden az kalmalı
        assertEquals(0.5, out!!.c, 0.012)
    }

    @Test
    fun laneTrackerResetsOnJumpAndLoss() {
        val t = LaneFitTracker()
        for (i in 0..5) t.update(fit(0.2), i * 100L)
        // 0.2 → 0.5 sıçrama: yumuşatma yok, yeni değer aynen
        assertEquals(0.5, t.update(fit(0.5), 600L)!!.c, 1e-9)
        assertNull(t.update(null, 700L))
        assertEquals(0.3, t.update(fit(0.3), 800L)!!.c, 1e-9)
        // uzun kesinti → yeniden başla
        assertEquals(0.31, t.update(fit(0.31), 2_000L)!!.c, 1e-9)
    }

    // ---------------------------------------------------------------- TTC

    @Test
    fun ttcBasic() {
        // 72 km/s, öndeki araç 20 m, 10 m/sn yaklaşıyor → 2 sn
        assertEquals(2f, CollisionMath.timeToCollisionS(20f, -10f, 72f)!!, 1e-4f)
    }

    @Test
    fun ttcNullWhenNotClosing() {
        assertNull(CollisionMath.timeToCollisionS(20f, 0f, 72f))
        assertNull(CollisionMath.timeToCollisionS(20f, 3f, 72f))
        assertNull(CollisionMath.timeToCollisionS(20f, -0.5f, 72f)) // < 1 m/sn yaklaşma
        assertNull(CollisionMath.timeToCollisionS(0f, -10f, 72f))
        assertNull(CollisionMath.timeToCollisionS(Float.NaN, -10f, 72f))
    }

    @Test
    fun ttcClosingCappedByEgoSpeed() {
        // 36 km/s = 10 m/sn; ölçülen yaklaşma 30 m/sn gürültü → 11.5 m/sn ile sınırlı
        assertEquals(23f / 11.5f, CollisionMath.timeToCollisionS(23f, -30f, 36f)!!, 1e-3f)
        // Duruyoruz: en fazla 1.5 m/sn → 10 m'de ≈ 6.7 sn
        assertEquals(10f / 1.5f, CollisionMath.timeToCollisionS(10f, -20f, 0f)!!, 1e-3f)
    }
}
