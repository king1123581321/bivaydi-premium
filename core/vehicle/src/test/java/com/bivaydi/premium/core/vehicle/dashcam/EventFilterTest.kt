package com.bivaydi.premium.core.vehicle.dashcam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class EventFilterTest {
    private val events = listOf(
        DashEvent("a", 1, DashEventKind.SENTRY, setOf(SentryLabel.PERSON)),
        DashEvent("b", 3, DashEventKind.SENTRY, setOf(SentryLabel.ANIMAL, SentryLabel.VEHICLE)),
        DashEvent("c", 2, DashEventKind.HARD_BRAKE),
        DashEvent("d", 4, DashEventKind.MANUAL),
        DashEvent("e", 5, DashEventKind.IMPACT),
    )

    @Test fun filtersAndSortsNewestFirst() {
        assertEquals(listOf("e", "d", "b", "c", "a"), EventFilter.apply(events, EventFilter.Kind.ALL).map { it.id })
        assertEquals(listOf("a"), EventFilter.apply(events, EventFilter.Kind.PERSON).map { it.id })
        assertEquals(listOf("b"), EventFilter.apply(events, EventFilter.Kind.VEHICLE).map { it.id })
        assertEquals(listOf("e", "c"), EventFilter.apply(events, EventFilter.Kind.BRAKE).map { it.id })
        assertEquals(listOf("d"), EventFilter.apply(events, EventFilter.Kind.MARK).map { it.id })
    }

    @Test fun dayTitles() {
        val c = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 7, 10, 0, 0) }
        val now = c.timeInMillis
        assertEquals("Bugün", EventFilter.dayTitle(now - 3_600_000L, now))
        assertEquals("Dün", EventFilter.dayTitle(now - 20 * 3_600_000L, now))
        assertTrue(EventFilter.dayTitle(now - 2 * 86_400_000L, now).contains("Aralık"))
    }
}
