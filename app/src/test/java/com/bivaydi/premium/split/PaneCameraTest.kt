package com.bivaydi.premium.split

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaneCameraTest {
    @Test fun nobodyOwnsWhenNoPaneWantsCamera() {
        assertNull(PaneCamera.resolve("media", "cluster", null))
        assertNull(PaneCamera.resolve("media", "cluster", SplitPane.First))
    }

    @Test fun singleCameraPaneOwnsIt() {
        assertEquals(SplitPane.First, PaneCamera.resolve("ar", "iptv", null))
        assertEquals(SplitPane.Second, PaneCamera.resolve("iptv", "sentry", SplitPane.First))
    }

    @Test fun incumbentKeepsCameraWhenBothWantIt() {
        assertEquals(SplitPane.Second, PaneCamera.resolve("ar", "sentry", SplitPane.Second))
        assertEquals(SplitPane.First, PaneCamera.resolve("ar", "sentry", null))
    }

    @Test fun newcomerWaitsWithCalmCardUntilTakeHere() {
        // Nöbetçi ikinci bölmede kamerayı tutuyor; ilk bölmeye AR gelir → AR bekler.
        var s = SplitRouting.open("media", SplitConfig("media", "sentry")) // media | sentry
        assertEquals(SplitPane.Second, s.cameraPane)
        s = SplitRouting.pick(s, SplitPane.First, "ar")
        assertEquals(SplitPane.Second, s.cameraPane)
        assertTrue(PaneCamera.blocked(s, SplitPane.First))
        assertFalse(PaneCamera.blocked(s, SplitPane.Second))
        // "Buraya al": sahiplik ilk bölmeye geçer, Nöbetçi bekler.
        s = SplitRouting.takeCamera(s, SplitPane.First)
        assertEquals(SplitPane.First, s.cameraPane)
        assertFalse(PaneCamera.blocked(s, SplitPane.First))
        assertTrue(PaneCamera.blocked(s, SplitPane.Second))
        assertEquals(SplitPane.First, s.focus)
    }

    @Test fun ownershipMovesToRemainingCameraPaneWhenOwnerLeaves() {
        var s = SplitRouting.open("ar", SplitConfig("ar", "sentry")) // ar | sentry
        s = SplitRouting.takeCamera(s, SplitPane.Second)
        assertEquals(SplitPane.Second, s.cameraPane)
        s = SplitRouting.pick(s, SplitPane.Second, "media")
        assertEquals(SplitPane.First, s.cameraPane)
        assertFalse(PaneCamera.blocked(s, SplitPane.First))
    }

    @Test fun takeHereIgnoredForNonCameraPaneAndInactiveSplitNeverBlocks() {
        val s = SplitRouting.open("ar", SplitConfig("ar", "media"))
        assertEquals(s, SplitRouting.takeCamera(s, SplitPane.Second))
        assertFalse(PaneCamera.blocked(s.copy(active = false), SplitPane.First))
    }
}
