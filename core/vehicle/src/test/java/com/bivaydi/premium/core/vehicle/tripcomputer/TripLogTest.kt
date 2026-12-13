package com.bivaydi.premium.core.vehicle.tripcomputer

import com.bivaydi.premium.core.vehicle.InMemoryKeyValueStore
import com.bivaydi.premium.core.vehicle.model.Gear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripLogTest {

    /** 1 Hz, sabit hızla [seconds] sürer; enerji [kwhPerKm] ile (null → doğrulanmamış). */
    private fun drive(r: TripRecorder, t0: Long, seconds: Int, kmh: Double, kwhPerKm: Double?, gear: Gear? = Gear.D): TripRecord? {
        var out: TripRecord? = null
        for (i in 0 until seconds) {
            val d = kmh / 3600.0
            r.feed(t0 + i * 1000L, kmh, d, 41.0 + i * 1e-4, 28.7, gear, kwhPerKm?.let { it * d }, 80f - i * 0.01f)?.let { out = it }
        }
        return out
    }

    @Test fun startsAboveThresholdAndEndsOnPark() {
        val r = TripRecorder()
        assertNull(drive(r, 0, 5, 3.0, 0.15))
        assertFalse(r.active)
        drive(r, 10_000, 600, 60.0, 0.15)          // 10 km
        assertTrue(r.active)
        r.addEvent(DrivingEventType.HARD_BRAKE)
        val t = r.feed(700_000, 0.0, 0.0, 41.1, 28.8, Gear.P, 0.0, 70f)
        assertNotNull(t)
        assertFalse(r.active)
        assertEquals(10.0, t!!.distanceKm, 0.01)
        assertEquals(15.0, t.consumptionKwhPer100!!, 0.01)
        assertEquals(1, t.hardBrakes)
        assertEquals(92, t.score)
        assertEquals(41.1, t.endLat!!, 1e-9)
        assertEquals(80f, t.startSoc!!, 1e-3f)
        assertEquals(70f, t.endSoc!!, 1e-3f)
        assertEquals(60.0, t.maxSpeedKmh, 1e-9)
    }

    @Test fun idleEndsTripAtLastMovement() {
        val r = TripRecorder(idleEndMs = 60_000)
        drive(r, 0, 120, 30.0, null, gear = null)        // 1 km, vites bilinmiyor
        var t: TripRecord? = null
        for (i in 0..70) r.feed(120_000L + i * 1000L, 0.0, 0.0, null, null, null, null, null)?.let { t = it }
        assertNotNull(t)
        assertEquals(119_000L, t!!.endMs)
        assertEquals(119_000L, t!!.durationMs)
        assertNull("doğrulanmamış enerji tüketim üretmez", t!!.energyKwh)
        assertNull(t!!.consumptionKwhPer100)
    }

    @Test fun shortManeuverNotSaved() {
        val r = TripRecorder()
        drive(r, 0, 10, 10.0, 0.2)                      // ~28 m
        assertNull(r.feed(20_000, 0.0, 0.0, null, null, Gear.P, 0.0, null))
    }

    @Test fun partialVerifiedEnergyIsDropped() {
        val r = TripRecorder()
        drive(r, 0, 300, 60.0, 0.15)                    // 5 km doğrulanmış
        drive(r, 300_000, 300, 60.0, null)              // 5 km doğrulanmamış
        val t = r.finish()!!
        assertNull(t.energyKwh)
    }

    @Test fun regenTracked() {
        val r = TripRecorder()
        drive(r, 0, 300, 60.0, 0.2)
        drive(r, 300_000, 60, 60.0, -0.1)
        val t = r.finish()!!
        assertEquals(0.1, t.regenKwh!!, 0.01)
        assertEquals(5.0 * 0.2 - 0.1, t.energyKwh!!, 0.01)
    }

    @Test fun avgSpeedAndDuration() {
        val t = TripRecord(0, 30 * 60_000L, 20.0, 25 * 60_000L, 90.0, null, null, null, null, 0, 0, 0, null, null, null, null)
        assertEquals(40.0, t.avgSpeedKmh!!, 1e-9)
        assertNull(t.copy(endMs = 30_000).avgSpeedKmh)
    }

    @Test fun storeRoundTripKeepsNullsAndCaps() {
        val kv = InMemoryKeyValueStore()
        val s = TripLogStore(kv, max = 2)
        val a = TripRecord(1, 2, 3.0, 4, 5.0, 41.0, 28.0, null, null, 1, 2, 3, null, null, 80f, null)
        s.add(a); s.add(a.copy(startMs = 10)); s.add(a.copy(startMs = 20, energyKwh = 1.5, regenKwh = 0.2))
        val l = TripLogStore(kv).load()
        assertEquals(2, l.size)
        assertEquals(20L, l[0].startMs)
        assertEquals(1.5, l[0].energyKwh!!, 1e-9)
        assertEquals(a.copy(startMs = 10), l[1])
        assertEquals(1, s.delete(20).size)
    }

    @Test fun decodeGarbageIsEmpty() {
        assertTrue(TripLogStore.decode("bozuk").isEmpty())
        assertTrue(TripLogStore.decode(null).isEmpty())
    }
}
