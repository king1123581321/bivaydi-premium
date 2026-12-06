package com.bivaydi.premium.split

import com.bivaydi.premium.core.ui.SplitAxis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitRoutingTest {
    private val cfg = SplitConfig(first = "ar", second = "iptv")

    @Test fun openKeepsCurrentContentAndFocusesNewPane() {
        val s = SplitRouting.open("cluster", cfg)
        assertTrue(s.active)
        assertEquals("cluster", s.first)
        assertEquals("iptv", s.second)
        assertEquals(SplitPane.Second, s.focus)
    }

    @Test fun openRestoresLastLayoutWhenCurrentContentIsInIt() {
        val s = SplitRouting.open("iptv", cfg)
        assertEquals("ar", s.first)
        assertEquals("iptv", s.second)
        assertEquals(SplitPane.First, s.focus)
        val home = SplitRouting.open("home", cfg)
        assertEquals("ar", home.first)
        assertEquals("iptv", home.second)
    }

    @Test fun openWithDockItemPutsItInSecondPaneWithoutDuplicates() {
        val s = SplitRouting.open("media", cfg, with = "cluster")
        assertEquals("media", s.first)
        assertEquals("cluster", s.second)
        val same = SplitRouting.open("ar", cfg, with = "ar")
        assertEquals("iptv", same.first)
        assertEquals("ar", same.second)
    }

    @Test fun dockTapReplacesFocusedPaneOrJumpsToExistingPane() {
        val s = SplitRouting.open("cluster", cfg) // cluster | iptv, odak ikinci
        val replaced = SplitRouting.navigate(s, "media")
        assertEquals("cluster", replaced.first)
        assertEquals("media", replaced.second)
        val jumped = SplitRouting.navigate(replaced, "cluster")
        assertEquals("cluster", jumped.first)
        assertEquals("media", jumped.second)
        assertEquals(SplitPane.First, jumped.focus)
    }

    @Test fun nonPaneableContentIsIgnoredByRouting() {
        val s = SplitRouting.open("cluster", cfg)
        assertEquals(s, SplitRouting.navigate(s, "home"))
        assertEquals(s, SplitRouting.pick(s, SplitPane.First, "apps"))
        assertFalse(SplitRouting.canPane("home"))
        assertTrue(SplitRouting.canPane("navigation"))
    }

    @Test fun pickingOtherPanesContentSwapsPanes() {
        val s = SplitRouting.open("cluster", cfg) // cluster | iptv
        val p = SplitRouting.pick(s, SplitPane.First, "iptv")
        assertEquals("iptv", p.first)
        assertEquals("cluster", p.second)
        assertEquals(SplitPane.First, p.focus)
    }

    @Test fun navigateFromPaneFocusesThatPane() {
        val s = SplitRouting.open("vehicle", cfg) // vehicle | iptv
        val n = SplitRouting.navigateFrom(s, SplitPane.First, "sentry")
        assertEquals("sentry", n.first)
        assertEquals(SplitPane.First, n.focus)
    }

    @Test fun swapMovesFocusAndCameraWithContent() {
        val s = SplitRouting.open("ar", SplitConfig("ar", "media")) // ar | media, kamera ilk bölmede
        assertEquals(SplitPane.First, s.cameraPane)
        val w = SplitRouting.swap(s)
        assertEquals("media", w.first)
        assertEquals("ar", w.second)
        assertEquals(SplitPane.Second, w.cameraPane)
        assertEquals(SplitPane.First, w.focus)
    }

    @Test fun closeKeepsOtherPane() {
        val s = SplitRouting.open("cluster", cfg)
        assertEquals("iptv", SplitRouting.survivorOnClose(s, SplitPane.First))
        assertEquals("cluster", SplitRouting.survivorOnClose(s, SplitPane.Second))
    }

    @Test fun configRoundTripsAndRepairsBadData() {
        val c = SplitConfig("ar", "iptv", 0.6f, 1f / 3f, SplitAxis.Stacked, SplitAxis.SideBySide)
        assertEquals(c, SplitConfig.decode(c.encode()))
        assertEquals(SplitConfig(), SplitConfig.decode(""))
        assertEquals(SplitConfig(), SplitConfig.decode("v0;a;b"))
        val bad = SplitConfig.decode("v1;home;home;9;x;Nope;Stacked")
        assertEquals(SplitConfig.DEFAULT_FIRST, bad.first)
        assertTrue(bad.second != bad.first)
        assertEquals(0.75f, bad.ratioLandscape, 1e-5f)
        assertEquals(0.5f, bad.ratioPortrait, 1e-5f)
        assertEquals(SplitAxis.SideBySide, bad.axisLandscape)
        assertEquals(SplitAxis.Stacked, bad.axisPortrait)
    }

    @Test fun ratioAndAxisArePerOrientation() {
        val c = SplitConfig().withRatio(landscape = true, r = 0.9f).withAxis(landscape = false, a = SplitAxis.SideBySide)
        assertEquals(0.75f, c.ratio(true), 1e-5f)
        assertEquals(0.5f, c.ratio(false), 1e-5f)
        assertEquals(SplitAxis.SideBySide, c.axis(true))
        assertEquals(SplitAxis.SideBySide, c.axis(false))
    }

    @Test fun splitRequestParsing() {
        val r = SplitRequests.parse("AR, live", 0.6f, "stack")!!
        assertEquals("ar", r.first)
        assertEquals("live", r.second)
        assertEquals(0.6f, r.ratio!!, 1e-5f)
        assertEquals(SplitAxis.Stacked, r.axis)
        assertTrue(SplitRequests.parse("off", null, null)!!.off)
        assertNull(SplitRequests.parse(null, null, null))
        assertNull(SplitRequests.parse(" , ", null, null))
    }
}
