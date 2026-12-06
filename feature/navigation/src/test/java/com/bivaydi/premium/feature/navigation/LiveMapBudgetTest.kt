package com.bivaydi.premium.feature.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveMapBudgetTest {
    @Test fun atMostTwoLiveMapsThirdWaits() {
        val b = LiveMapBudget()
        val a = Any(); val c = Any(); val d = Any()
        b.request(a); b.request(c); b.request(d)
        assertTrue(b.isLive(a))
        assertTrue(b.isLive(c))
        assertFalse(b.isLive(d))
    }

    @Test fun waitingMapWakesWhenOneCloses() {
        val b = LiveMapBudget()
        val a = Any(); val c = Any(); val d = Any()
        listOf(a, c, d).forEach(b::request)
        b.release(a)
        assertTrue(b.isLive(d))
        assertEquals(2, b.size)
    }

    @Test fun unregisteredMapIsLiveOnlyIfRoomLeft() {
        val b = LiveMapBudget()
        val a = Any(); val c = Any()
        assertTrue(b.isLive(Any()))
        b.request(a); b.request(c)
        assertFalse(b.isLive(Any()))
    }

    @Test fun unlimitedCapKeepsEverythingLiveAndDuplicateRequestsCountOnce() {
        var cap = LiveMapBudget.UNLIMITED
        val b = LiveMapBudget(capSource = { cap })
        val maps = List(5) { Any() }
        maps.forEach(b::request)
        b.request(maps[0])
        assertEquals(5, b.size)
        assertTrue(maps.all(b::isLive))
        cap = 2
        assertTrue(b.isLive(maps[1]))
        assertFalse(b.isLive(maps[2]))
    }
}
