package com.bivaydi.premium.core.vehicle.extras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class RoutinePredictorTest {
    private val home = 41.0800 to 28.7000
    private val work = 41.0400 to 29.0100
    private val gym = 41.0600 to 28.9000
    private val day = 24 * 3_600_000L

    private fun visit(p: Pair<Double, Double>, dow: Int, hour: Int, t: Long, name: String? = null) =
        RouteVisit(p.first, p.second, name, dow, hour, t)

    @Test
    fun suggestsHomeOnWeekdayEvenings() {
        val h = listOf(
            visit(home, 1, 18, 1 * day, "Ev"), visit(home, 2, 19, 2 * day, "Ev"), visit(home, 3, 18, 3 * day, "Ev"),
            visit(work, 1, 8, 1 * day), visit(work, 2, 8, 2 * day), visit(work, 3, 9, 3 * day),
            visit(gym, 2, 18, 2 * day + 1), // tek sefer
        )
        val p = RoutinePredictor()
        val s = p.predict(h, dayOfWeek = 4, hour = 18, curLat = work.first, curLon = work.second)
        assertNotNull(s)
        assertEquals("Ev", s!!.name)
        assertEquals(3, s.count)
        assertEquals(home.first, s.latitude, 1e-4)
        // Sabah işe
        assertEquals(work.first, p.predict(h, 5, 8, home.first, home.second)!!.latitude, 1e-4)
    }

    @Test
    fun noSuggestionWithFewVisitsOrOnWeekendOrWhenAlreadyThere() {
        val h = listOf(visit(home, 1, 18, 1), visit(home, 2, 18, 2), visit(home, 3, 18, 3))
        val p = RoutinePredictor()
        assertNull(p.predict(h.take(2), 4, 18, null, null))
        assertNull(p.predict(h, 6, 18, null, null)) // hafta sonu
        assertNull(p.predict(h, 4, 12, null, null)) // başka saat
        assertNull(p.predict(h, 4, 18, home.first + 0.001, home.second)) // zaten evde (~110 m)
        assertNotNull(p.predict(h, 4, 17, null, null)) // ±1 saat
    }

    @Test
    fun hourWindowWrapsMidnight() {
        assertEquals(1, RoutinePredictor.hourDistance(23, 0))
        assertEquals(2, RoutinePredictor.hourDistance(1, 23))
        val h = listOf(visit(home, 1, 23, 1), visit(home, 2, 23, 2), visit(home, 3, 0, 3))
        assertNotNull(RoutinePredictor().predict(h, 4, 0, null, null))
    }

    @Test
    fun recordDedupesRetriesAndCaps() {
        val p = RoutinePredictor(cap = 5)
        var h = emptyList<RouteVisit>()
        h = p.record(h, visit(home, 1, 18, 0))
        val same = p.record(h, visit(home, 1, 18, 10 * 60_000L)) // 10 dk sonra aynı hedef (yeniden deneme)
        assertSame(h, same)
        h = p.record(h, visit(home, 1, 19, 40 * 60_000L))
        assertEquals(2, h.size)
        repeat(10) { i -> h = p.record(h, visit(work, 2, 8, day * (i + 1))) }
        assertEquals(5, h.size)
        assertTrue(h.all { it.latitude == work.first })
    }

    @Test
    fun clockOfIsMondayBased() {
        val utc = TimeZone.getTimeZone("UTC")
        // 2024-01-01 Pazartesi 08:30 UTC
        assertEquals(1 to 8, RoutinePredictor.clockOf(1_704_097_800_000L, utc))
        // 2024-01-07 Pazar
        assertEquals(7, RoutinePredictor.clockOf(1_704_097_800_000L + 6 * day, utc).first)
    }

    @Test
    fun codecRoundTripKeepsNamesWithSeparators() {
        val list = listOf(visit(home, 1, 18, 5, "Ev; bahçe"), visit(work, 7, 0, 6, null))
        val back = RouteVisitCodec.decode(RouteVisitCodec.encode(list))
        assertEquals(2, back.size)
        assertEquals("Ev; bahçe", back[0].name)
        assertNull(back[1].name)
        assertEquals(7, back[1].dayOfWeek)
        assertTrue(RouteVisitCodec.decode("çöp\n1;2;9;0;0;x").isEmpty())
    }
}
