package com.bivaydi.premium.feature.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class ArOrientationTest {

    @Test
    fun criticallyDamped_convergesWithoutOvershoot() {
        val f = CriticallyDampedFilter(0.3)
        f.update(0.0, 0.0)
        var maxSeen = 0.0
        repeat(200) { maxSeen = maxOf(maxSeen, f.update(1.0, 1.0 / 60)) }
        assertEquals(1.0, f.value, 1e-3)
        assertTrue("aşma: $maxSeen", maxSeen <= 1.0 + 1e-9)
        // Büyük dt'de de kararlı
        f.update(-5.0, 10.0)
        assertTrue(f.value.isFinite())
    }

    private fun upFor(pitchDeg: Double, rollDeg: Double): DoubleArray {
        // Dik duran ekran: yukarı ≈ +Y; ileri = −Z; sağ = +X
        val p = Math.toRadians(pitchDeg)
        val r = Math.toRadians(rollDeg)
        // burun yukarı → dünya-yukarı ileri (−Z) eğilir; sağ aşağı → dünya-yukarı sola (−X) eğilir
        return doubleArrayOf(-sin(r), cos(p) * cos(r), -sin(p))
    }

    @Test
    fun relativeTilt_signs() {
        val base = doubleArrayOf(0.0, 1.0, 0.0)
        val up = TiltSmoother.relativeTilt(base, upFor(2.0, 0.0))
        assertEquals(2.0, up.pitchDeg, 1e-6)
        assertEquals(0.0, up.rollDeg, 1e-6)
        val rr = TiltSmoother.relativeTilt(base, upFor(0.0, 3.0))
        assertEquals(3.0, rr.rollDeg, 1e-6)
        assertEquals(0.0, rr.pitchDeg, 1e-6)
    }

    @Test
    fun relativeTilt_independentOfScreenRotation() {
        // Ekran 90° döndürülmüş (dikey): yukarı ≈ +X; ileri yine −Z
        val base = doubleArrayOf(1.0, 0.0, 0.0)
        val p = Math.toRadians(2.0)
        val t = TiltSmoother.relativeTilt(base, doubleArrayOf(cos(p), 0.0, -sin(p)))
        assertEquals(2.0, t.pitchDeg, 1e-6)
    }

    @Test
    fun smoother_tracksDynamicPitch_andIgnoresStaticMount() {
        val s = TiltSmoother()
        // Ekran 20° arkaya yatık montaj: taban bunu yutar
        val mount = Math.toRadians(20.0)
        var t = 0L
        repeat(100) { t += 20; s.update(0.0, cos(mount), sin(mount), t, 10.0) }
        assertEquals(0.0, s.current.pitchDeg, 0.05)
        // Fren: burun 2° aşağı (kısa süreli) → arkaya yatık ekran 22° yatık görünür
        val dive = Math.toRadians(20.0 + 2.0)
        repeat(50) { t += 20; s.update(0.0, cos(dive), sin(dive), t, 10.0) }
        assertTrue("pitch=${s.current.pitchDeg}", s.current.pitchDeg < -1.5 && s.current.pitchDeg > -2.1)
    }

    @Test
    fun smoother_deadbandWhenStopped_andClamp() {
        val s = TiltSmoother()
        var t = 0L
        repeat(10) { t += 20; s.update(0.0, 1.0, 0.0, t, 10.0) }
        val big = upFor(9.0, 0.0)
        repeat(100) { t += 20; s.update(big[0], big[1], big[2], t, 10.0) }
        assertTrue(s.current.pitchDeg <= 4.0 + 1e-9)
        assertTrue(s.current.pitchDeg > 3.5)
        // Dur: çıktı sıfıra iner
        repeat(150) { t += 20; s.update(big[0], big[1], big[2], t, 0.0) }
        assertEquals(0.0, s.current.pitchDeg, 0.05)
    }

    @Test
    fun horizonShift_nosUp_movesHorizonDown() {
        val f = TiltSmoother.horizonShiftFraction(2.0, 1920f, 1080f, 62.0)
        assertTrue(f > 0.0)
        // f = (960 / tan 31°) · tan 2° / 1080 ≈ 0,0517
        assertEquals(0.0517, f, 0.001)
    }

    @Test
    fun bearing_wrapsAroundNorth() {
        val b = BearingSmoother(tauS = 0.5)
        b.update(350.0, true, 10.0, 0)
        val after = b.update(10.0, true, 10.0, 1_000)!!
        // 350 → 10: kuzeyden geçer (180'den değil)
        assertTrue("after=$after", after > 350.0 || after < 10.0)
        repeat(20) { i -> b.update(10.0, true, 10.0, 2_000L + i * 500) }
        assertEquals(10.0, b.bearingDeg!!, 0.5)
    }

    @Test
    fun bearing_frozenWhenSlowOrMissing() {
        val b = BearingSmoother()
        assertNull(b.update(90.0, true, 0.5, 0))
        b.update(90.0, true, 10.0, 100)
        assertEquals(90.0, b.update(270.0, true, 0.2, 600)!!, 1e-9)
        assertEquals(90.0, b.update(270.0, false, 10.0, 1_100)!!, 1e-9)
    }

    @Test
    fun bearing_rateLimited() {
        val b = BearingSmoother(tauS = 0.01, maxRateDegPerS = 60.0)
        b.update(0.0, true, 10.0, 0)
        val v = b.update(170.0, true, 10.0, 500)!!
        assertEquals(30.0, v, 1e-6)
        assertTrue(abs(BearingSmoother.wrap180(190.0) + 170.0) < 1e-9)
    }
}
