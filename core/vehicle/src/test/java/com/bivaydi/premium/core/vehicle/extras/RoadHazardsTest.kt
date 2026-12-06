package com.bivaydi.premium.core.vehicle.extras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoadHazardsTest {

    // ---------------- BumpDetector
    private fun steady(d: BumpDetector, fromMs: Long, n: Int, x: Float = 0f, y: Float = 0f, z: Float = 9.81f): Long {
        var t = fromMs
        repeat(n) { assertNull(d.onAccel(t, x, y, z)); t += 20 }
        return t
    }

    @Test
    fun verticalSpikeIsABump() {
        val d = BumpDetector()
        val t = steady(d, 0, 100)
        val sev = d.onAccel(t, 0f, 0f, 9.81f + 8f)
        assertNotNull(sev)
        assertTrue(sev!! > BumpDetector.POTHOLE_MS2)
    }

    @Test
    fun tiltedMountStillDetectsVerticalSpike() {
        // Ünite ~45° eğik: yerçekimi y ve z'ye bölünür; sarsıntı da aynı yönde.
        val g = 9.81f / kotlin.math.sqrt(2f)
        val d = BumpDetector()
        val t = steady(d, 0, 100, y = g, z = g)
        assertNotNull(d.onAccel(t, 0f, g + 3.5f, g + 3.5f))
    }

    @Test
    fun horizontalBrakingIsNotABump() {
        val d = BumpDetector()
        var t = steady(d, 0, 100)
        // Ani fren: yatay eksende 6 m/s² — dikey bileşen yok.
        repeat(50) { assertNull(d.onAccel(t, -6f, 0f, 9.81f)); t += 20 }
    }

    @Test
    fun smallVibrationIgnoredAndCooldownApplies() {
        val d = BumpDetector()
        var t = steady(d, 0, 100)
        assertNull(d.onAccel(t, 0f, 0f, 9.81f + 1.5f)); t += 20
        t = steady(d, t, 50)
        assertNotNull(d.onAccel(t, 0f, 0f, 9.81f + 5f)); t += 20
        t = steady(d, t, 10) // 200 ms sonra ikinci sarsıntı: soğuma süresinde
        assertNull(d.onAccel(t, 0f, 0f, 9.81f + 5f))
    }

    @Test
    fun warmupSuppressesEarlyEvents() {
        val d = BumpDetector()
        assertNull(d.onAccel(0, 0f, 0f, 9.81f))
        assertNull(d.onAccel(20, 0f, 0f, 20f))
    }

    // ---------------- RoadHazardStore
    private val lat = 41.0151
    private val lon = 28.9795
    /** ~1 m enlem. */
    private val m = 1.0 / 111_195.0

    @Test
    fun mergesWithinFifteenMeters() {
        val s = RoadHazardStore()
        s.add(lat, lon, 4f, 1)
        s.add(lat + 10 * m, lon, 7f, 2)
        val p = s.add(lat + 5 * m, lon, 3f, 3)
        assertEquals(1, s.size)
        assertEquals(3, p.hits)
        assertEquals(7f, p.severity)
        assertEquals(3L, p.lastSeenMs)
        assertTrue(p.confirmed)
        assertTrue(p.isPothole)
        s.add(lat + 40 * m, lon, 4f, 4)
        assertEquals(2, s.size)
    }

    @Test
    fun capEvictsOldest() {
        val s = RoadHazardStore(cap = 3)
        s.add(lat, lon, 4f, 10)
        s.add(lat + 100 * m, lon, 4f, 5) // en eski
        s.add(lat + 200 * m, lon, 4f, 20)
        s.add(lat + 300 * m, lon, 4f, 30)
        assertEquals(3, s.size)
        assertTrue(s.points().none { it.lastSeenMs == 5L })
    }

    @Test
    fun defaultCapIsTwoThousand() {
        val s = RoadHazardStore()
        repeat(2_050) { i -> s.add(lat + i * 30 * m, lon, 4f, i.toLong()) }
        assertEquals(2_000, s.size)
    }

    // ---------------- HazardAhead
    private fun confirmedAt(dLatM: Double, dLonM: Double = 0.0) =
        RoadHazardPoint(lat + dLatM * m, lon + dLonM * m / kotlin.math.cos(Math.toRadians(lat)), 3, 0, 4f)

    @Test
    fun warnsOnlyForConfirmedPointAheadAtSpeed() {
        val ahead = confirmedAt(100.0)
        val res = HazardAhead.find(listOf(ahead), lat, lon, 0f, true, 60f)
        assertNotNull(res)
        assertTrue(res!!.distanceM in 95..105)
        // geride
        assertNull(HazardAhead.find(listOf(confirmedAt(-100.0)), lat, lon, 0f, true, 60f))
        // yavaş
        assertNull(HazardAhead.find(listOf(ahead), lat, lon, 0f, true, 20f))
        // yön bilinmiyor
        assertNull(HazardAhead.find(listOf(ahead), lat, lon, 0f, false, 60f))
        // tek isabet (doğrulanmamış)
        assertNull(HazardAhead.find(listOf(ahead.copy(hits = 2)), lat, lon, 0f, true, 60f))
        // yan yolda (90°)
        assertNull(HazardAhead.find(listOf(confirmedAt(0.0, 100.0)), lat, lon, 0f, true, 60f))
        // çok uzak (60 km/s → 133 m bakış)
        assertNull(HazardAhead.find(listOf(confirmedAt(250.0)), lat, lon, 0f, true, 60f))
    }

    @Test
    fun picksNearest() {
        val res = HazardAhead.find(listOf(confirmedAt(200.0), confirmedAt(60.0)), lat, lon, 0f, true, 120f)
        assertTrue(res!!.distanceM in 55..65)
    }

    // ---------------- Codec
    @Test
    fun codecRoundTripAndTolerance() {
        val list = listOf(RoadHazardPoint(41.015123, 28.979456, 3, 1_700_000_000_000, 6.5f), RoadHazardPoint(-1.5, -70.25, 1, 5, 3.6f))
        val back = RoadHazardCodec.decode(RoadHazardCodec.encode(list))
        assertEquals(2, back.size)
        assertEquals(41.015123, back[0].latitude, 1e-6)
        assertEquals(3, back[0].hits)
        assertEquals(1_700_000_000_000, back[0].lastSeenMs)
        assertEquals(6.5f, back[0].severity, 0.01f)
        assertEquals(-70.25, back[1].longitude, 1e-6)
        assertTrue(RoadHazardCodec.decode("bozuk").isEmpty())
        assertTrue(RoadHazardCodec.decode(null).isEmpty())
        assertEquals(1, RoadHazardCodec.decode("[[1,2,1,3,4],[x,2,1,3,4],[95,2,1,3,4]]").size)
    }

    @Test
    fun geoMath() {
        assertEquals(100.0, GeoMath.distanceM(lat, lon, lat + 100 * m, lon), 0.5)
        assertEquals(0.0, GeoMath.bearingDeg(lat, lon, lat + 100 * m, lon), 0.5)
        assertEquals(20.0, GeoMath.angleDiffDeg(350.0, 10.0), 1e-9)
        assertEquals(180.0, GeoMath.angleDiffDeg(0.0, 180.0), 1e-9)
    }
}
