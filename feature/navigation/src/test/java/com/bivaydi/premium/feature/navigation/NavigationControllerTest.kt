package com.bivaydi.premium.feature.navigation

import com.bivaydi.premium.core.vehicle.hud.Maneuver
import com.bivaydi.premium.core.vehicle.model.GpsSample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class NavigationControllerTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private val here = GpsSample(41.0, 29.0, 0f, 0f, 5f, 0L, 0L, false)
    private val dest = RouteRequest(41.01, 29.01, "Hedef")
    private fun fakeRoute(km: Double) = RouteResult(
        km * 1000, km * 60, listOf(41.0 to 29.0, 41.01 to 29.01),
        listOf(
            RouteStep(Maneuver.STRAIGHT, null, "A", km * 1000, 41.0, 29.0),
            RouteStep(Maneuver.ARRIVE, null, "B", 0.0, 41.01, 29.01),
        ),
    )

    private fun NavigationController.awaitIdle() {
        val end = System.currentTimeMillis() + 3_000
        while (busy && System.currentTimeMillis() < end) Thread.sleep(10)
        Thread.sleep(30)
    }

    @Test fun successClearsStatusAndBusy() {
        val c = NavigationController().apply { router = { _, _, _, _ -> Thread.sleep(200); fakeRoute(1.0) } }
        c.requestRoute(here, dest)
        assertTrue(c.busy)
        assertEquals("Rota hesaplanıyor…", c.status)
        c.awaitIdle()
        assertFalse(c.busy)
        assertNull(c.status)
        assertNotNull(c.route)
    }

    @Test fun failedRerouteKeepsOldRouteSilently() {
        val c = NavigationController().apply { router = { _, _, _, _ -> fakeRoute(1.0) } }
        c.requestRoute(here, dest); c.awaitIdle()
        val old = c.route
        c.router = { _, _, _, _ -> throw IOException("timeout") }
        c.requestRoute(here, dest, reroute = true); c.awaitIdle()
        assertEquals(old, c.route)
        assertNull(c.status)
        assertFalse(c.busy)
    }

    @Test fun newDestinationReplacesInFlightRequest() {
        val c = NavigationController()
        c.router = { _, _, _, _ -> Thread.sleep(400); fakeRoute(1.0) }
        c.requestRoute(here, dest)
        c.router = { _, _, _, _ -> fakeRoute(5.0) }
        c.requestRoute(here, RouteRequest(41.05, 29.05, "Yeni"))
        Thread.sleep(600); c.awaitIdle()
        assertEquals(5000.0, c.route!!.distanceM, 0.1)
        assertNull(c.status)
        assertFalse(c.busy)
    }

    @Test fun destinationWithoutRouteAsksForRouteOnGps() {
        val c = NavigationController()
        c.destination = dest
        assertTrue(c.onGps(here))
    }
}
