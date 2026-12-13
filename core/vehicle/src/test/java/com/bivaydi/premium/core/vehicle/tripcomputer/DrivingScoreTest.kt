package com.bivaydi.premium.core.vehicle.tripcomputer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrivingScoreTest {

    /** Sabit ivmeli hız profili besler (1 Hz), olay listesini döner. */
    private fun profile(d: DrivingEventDetector, t0: Long, v0: Double, aMps2: Double, seconds: Int, bearing: Double? = null): List<DrivingEvent> {
        val out = ArrayList<DrivingEvent>()
        for (i in 0..seconds) {
            val v = (v0 + aMps2 * i * 3.6).coerceAtLeast(0.0)
            out += d.feed(t0 + i * 1000L, v, bearing)
        }
        return out
    }

    @Test fun hardBrakeCountedOnce() {
        val d = DrivingEventDetector()
        profile(d, 0, 60.0, 0.0, 3)
        val ev = profile(d, 4_000, 60.0, -4.0, 4)
        assertEquals(1, ev.count { it.type == DrivingEventType.HARD_BRAKE })
        assertTrue(ev.none { it.type == DrivingEventType.HARD_ACCEL })
    }

    @Test fun gentleBrakeNotCounted() {
        val d = DrivingEventDetector()
        profile(d, 0, 60.0, 0.0, 3)
        assertTrue(profile(d, 4_000, 60.0, -1.5, 8).isEmpty())
    }

    @Test fun hardAccelAndReleaseThenAgain() {
        val d = DrivingEventDetector()
        var ev = profile(d, 0, 0.0, 4.0, 4)
        assertEquals(1, ev.count { it.type == DrivingEventType.HARD_ACCEL })
        ev = profile(d, 5_000, 57.6, 0.0, 3)   // sabit hız → serbest
        assertTrue(ev.isEmpty())
        ev = profile(d, 9_000, 57.6, 4.0, 3)
        assertEquals(1, ev.count { it.type == DrivingEventType.HARD_ACCEL })
    }

    @Test fun hardCornerFromBearingRate() {
        val d = DrivingEventDetector()
        // 50 km/s ≈ 13,9 m/s; 15°/s ≈ 0,262 rad/s → yanal 3,6 m/s²
        var b = 0.0
        val ev = ArrayList<DrivingEvent>()
        for (i in 0..5) { ev += d.feed(i * 1000L, 50.0, b); b += 15.0 }
        assertEquals(1, ev.count { it.type == DrivingEventType.HARD_CORNER })
    }

    @Test fun bearingWrapsAround() {
        assertEquals(-20.0, DrivingEventDetector.wrapDeg(350.0 - 10.0), 1e-9)   // 10° → 350°
        assertEquals(20.0, DrivingEventDetector.wrapDeg(10.0 - 350.0), 1e-9)    // 350° → 10°
        assertEquals(-170.0, DrivingEventDetector.wrapDeg(190.0), 1e-9)
    }

    @Test fun noCornerAtLowSpeed() {
        val d = DrivingEventDetector()
        var b = 0.0
        val ev = ArrayList<DrivingEvent>()
        for (i in 0..5) { ev += d.feed(i * 1000L, 10.0, b); b += 40.0 }
        assertTrue(ev.isEmpty())
    }

    @Test fun accelerometerVetoesGpsNoise() {
        val d = DrivingEventDetector()
        profile(d, 0, 60.0, 0.0, 3)
        // İvmeölçer sakin (0,3 m/s²) ama GPS hız atlaması gösteriyor → sayılmaz.
        for (t in 3_000L..8_000L step 200) d.feedAccelerometer(t, 0.3)
        val ev = profile(d, 4_000, 60.0, -4.0, 3)
        assertTrue(ev.isEmpty())
    }

    @Test fun accelerometerConfirmsRealEvent() {
        val d = DrivingEventDetector()
        profile(d, 0, 60.0, 0.0, 3)
        for (t in 3_000L..8_000L step 200) d.feedAccelerometer(t, 3.8)
        val ev = profile(d, 4_000, 60.0, -4.0, 3)
        assertEquals(1, ev.size)
    }

    @Test fun horizontalMagnitudeRemovesGravityComponent() {
        // Yerçekimi z'de; lineer ivmenin z bileşeni (yol tümseği) sayılmaz.
        assertEquals(5.0, DrivingEventDetector.horizontalMagnitude(3.0, 4.0, 2.0, 0.0, 0.0, 9.81), 1e-9)
        // Cihaz eğik: yerçekimi x'te.
        assertEquals(3.0, DrivingEventDetector.horizontalMagnitude(7.0, 3.0, 0.0, 9.81, 0.0, 0.0), 1e-9)
    }

    @Test fun gapResetsDerivative() {
        val d = DrivingEventDetector()
        d.feed(0, 0.0, null)
        // 10 sn tünel sonrası 80 km/s: türev hesaplanmamalı.
        assertTrue(d.feed(10_000, 80.0, null).isEmpty())
        assertTrue(d.feed(11_000, 80.0, null).isEmpty())
    }

    @Test fun scoreNeedsDistance() {
        assertNull(DrivingScore.score(0.5, 0, 0, 0))
        assertEquals(100, DrivingScore.score(5.0, 0, 0, 0))
    }

    @Test fun scoreNormalizedPer10Km() {
        // Kısa yolculukta (<10 km) tam ceza: 1 fren = 8.
        assertEquals(92, DrivingScore.score(3.0, 1, 0, 0))
        // 40 km'de 4 fren = 10 km başına 1 → yine 92.
        assertEquals(92, DrivingScore.score(40.0, 4, 0, 0))
        assertEquals(0, DrivingScore.score(5.0, 20, 0, 0))
        assertEquals(100 - 8 - 5 - 6, DrivingScore.score(10.0, 1, 1, 1))
    }

    @Test fun tipFollowsDominantEvent() {
        assertTrue(DrivingScore.tip(90, 0, 3, 0).contains("Kalkış"))
        assertTrue(DrivingScore.tip(90, 2, 0, 0).contains("mesafe"))
        assertTrue(DrivingScore.tip(90, 0, 0, 2).contains("Viraj"))
        assertTrue(DrivingScore.tip(100, 0, 0, 0).contains("Akıcı"))
        assertTrue(DrivingScore.tip(null, 0, 0, 0).contains("1 km"))
    }
}
