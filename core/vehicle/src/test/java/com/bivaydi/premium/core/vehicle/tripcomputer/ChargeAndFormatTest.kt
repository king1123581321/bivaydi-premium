package com.bivaydi.premium.core.vehicle.tripcomputer

import com.bivaydi.premium.core.vehicle.InMemoryKeyValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeAndFormatTest {

    @Test fun chargeSessionIntegratesEnergy() {
        val c = ChargeSessionDetector()
        // 1 saat, 10 sn'de bir örnek, -11 kW.
        for (i in 0..360) c.feed(i * 10_000L, false, -11.0, 0.0, 50f + i * 0.05f)
        assertTrue(c.charging)
        val s = c.feed(3_600_000L + 200_000L, false, 0.0, 0.0, 68f)
        assertNotNull(s)
        assertEquals(11.0, s!!.addedKwh, 0.05)
        assertEquals(11.0, s.peakKw, 1e-9)
        assertEquals(50f, s.startSoc!!, 1e-3f)
        assertEquals(11.0, s.avgKw!!, 0.05)
    }

    @Test fun demoNeverCharges() {
        val c = ChargeSessionDetector()
        for (i in 0..100) c.feed(i * 10_000L, true, -50.0, 0.0, 50f)
        assertFalse(c.charging)
        assertNull(c.end())
    }

    @Test fun regenWhileMovingIsNotCharging() {
        val c = ChargeSessionDetector()
        for (i in 0..100) c.feed(i * 1000L, false, -30.0, 40.0, 50f)
        assertFalse(c.charging)
    }

    @Test fun drivingAwayEndsSession() {
        val c = ChargeSessionDetector()
        for (i in 0..400) c.feed(i * 10_000L, false, -7.0, 0.0, null)
        assertNotNull(c.feed(4_010_000L, false, 5.0, 10.0, null))
    }

    @Test fun tinySessionDiscarded() {
        val c = ChargeSessionDetector()
        for (i in 0..5) c.feed(i * 10_000L, false, -3.0, 0.0, null)
        assertNull(c.end())
    }

    @Test fun chargeLogRoundTrip() {
        val kv = InMemoryKeyValueStore()
        val st = ChargeLogStore(kv, max = 2)
        st.add(ChargeSession(1, 2, 10.5, 11.0, 40f, null))
        st.add(ChargeSession(3, 4, 20.25, 50.0, null, 90f))
        st.add(ChargeSession(5, 6, 1.0, 2.0, 10f, 12f))
        val l = ChargeLogStore(kv).load()
        assertEquals(2, l.size)
        assertEquals(5L, l[0].startMs)
        assertEquals(20.25, l[1].addedKwh, 1e-9)
        assertNull(l[1].startSoc)
        assertEquals(90f, l[1].endSoc!!, 1e-3f)
    }

    @Test fun formats() {
        assertEquals("45 sn", TripFormat.duration(45_000))
        assertEquals("12 dk", TripFormat.duration(12 * 60_000L))
        assertEquals("1 sa 05 dk", TripFormat.duration(65 * 60_000L))
        assertEquals("6,84 s", TripFormat.seconds(6_840))
        assertEquals("+4,2 %", TripFormat.grade(4.24))
        assertEquals("−3,0 %", TripFormat.grade(-2.96))
        assertEquals("0,0 %", TripFormat.grade(-0.04))
        assertEquals("3,25 km", TripFormat.km(3.251))
        assertEquals("15,9 kWh/100 km", TripFormat.consumption(15.94))
        assertNull(TripFormat.consumption(null))
        assertEquals("0,42 g", TripFormat.g(0.4249))
        assertEquals("0,00 g", TripFormat.g(Double.NaN))
    }
}
