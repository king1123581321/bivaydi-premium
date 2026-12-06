package com.bivaydi.premium.feature.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClusterDiagnosticsTest {

    // ---- yedek çizim zamanlaması ----
    @Test fun fallbackOnlyAfterTimeoutWhenMapNotReady() {
        assertFalse(ClusterFallbackPolicy.showFallback(mapReady = false, startedAtMs = 1_000, nowMs = 1_000))
        assertFalse(ClusterFallbackPolicy.showFallback(false, 1_000, 3_999))
        assertTrue(ClusterFallbackPolicy.showFallback(false, 1_000, 4_000))
        assertTrue(ClusterFallbackPolicy.showFallback(false, 1_000, 60_000))
    }

    @Test fun noFallbackWhenMapReady() {
        assertFalse(ClusterFallbackPolicy.showFallback(mapReady = true, startedAtMs = 0, nowMs = 60_000))
        assertEquals(0L, ClusterFallbackPolicy.remainingMs(true, 0, 100))
    }

    @Test fun remainingCountsDownAndClampsAtZero() {
        assertEquals(3_000L, ClusterFallbackPolicy.remainingMs(false, 500, 500))
        assertEquals(1_000L, ClusterFallbackPolicy.remainingMs(false, 500, 2_500))
        assertEquals(0L, ClusterFallbackPolicy.remainingMs(false, 500, 9_000))
    }

    // ---- tanı satırı ----
    @Test fun emptyLineWhenDetached() {
        assertEquals("", ClusterDiagnostics.line(ClusterDiag()))
    }

    @Test fun lineListsDisplayLayoutModeAndMapState() {
        val d = ClusterDiag(
            displayId = 7, displayName = "shared_fission_bg_XDJAScreenProjection_1", width = 1920, height = 720,
            layout = ClusterLayout.SIMPLE, via = "Presentation", mode = ClusterContentMode.FALLBACK, mapReady = false,
        )
        assertEquals(
            "Ekran #7 shared_fission_bg_XDJAScreenProjection_1 1920×720 · yerleşim _1 · Presentation · " +
                "BYD penceresi · yedek çizim · harita kare üretmedi",
            ClusterDiagnostics.line(d),
        )
        assertTrue(ClusterDiagnostics.line(d.copy(mode = ClusterContentMode.MAP, mapReady = true)).endsWith("harita hazır"))
        // Tasarım kipinde harita durumu yazılmaz
        assertTrue(ClusterDiagnostics.line(d.copy(mode = ClusterContentMode.DESIGN)).endsWith("kadran tasarımı"))
    }

    // ---- test deseni ----
    @Test fun testPatternLastsTenSeconds() {
        val until = 5_000L + ClusterTestPattern.DURATION_MS
        assertTrue(ClusterTestPattern.isActive(until, 5_000))
        assertEquals(10, ClusterTestPattern.secondsLeft(until, 5_000))
        assertEquals(1, ClusterTestPattern.secondsLeft(until, 14_500))
        assertFalse(ClusterTestPattern.isActive(until, 15_000))
        assertEquals(0, ClusterTestPattern.secondsLeft(until, 15_000))
        assertFalse(ClusterTestPattern.isActive(0L, 0L))
    }

    // ---- geometri ve ekran seçimi ----
    @Test fun fullCanvasDetection() {
        assertTrue(ClusterGeometry.isFullClusterCanvas(1920f, 720f))
        assertTrue(ClusterGeometry.isFullClusterCanvas(1280f, 480f))
        assertFalse(ClusterGeometry.isFullClusterCanvas(600f, 720f))
        assertFalse(ClusterGeometry.isFullClusterCanvas(1920f, 480f)) // 4:1 harita şeridi kendisi ekran
        assertFalse(ClusterGeometry.isFullClusterCanvas(0f, 720f))
    }

    @Test fun safeAreaWideVsNarrowWindow() {
        val wide = ClusterGeometry.safeArea(1594f, 398f)
        assertEquals(0.355f, wide.left, 1e-6f)
        val narrow = ClusterGeometry.safeArea(498f, 598f)
        assertTrue(narrow.width > 0.8f)
    }

    @Test fun layoutFollowsSharedDisplaySuffix() {
        val s0 = "shared_fission_bg_XDJAScreenProjection_0"
        val s1 = "shared_fission_bg_XDJAScreenProjection_1"
        assertEquals(ClusterLayout.MAP, ClusterDisplayRanking.layoutFor(s0, ClusterLayout.SIMPLE))
        assertEquals(ClusterLayout.SIMPLE, ClusterDisplayRanking.layoutFor(s1, ClusterLayout.MAP))
        assertEquals(ClusterLayout.SIMPLE, ClusterDisplayRanking.layoutFor("HDMI", ClusterLayout.SIMPLE))
    }

    @Test fun rankPrefersVisibleSharedDisplay() {
        val s0 = "shared_fission_bg_XDJAScreenProjection_0"
        val s1 = "shared_fission_bg_XDJAScreenProjection_1"
        assertEquals(0, ClusterDisplayRanking.rank(s0, true, ClusterLayout.MAP))
        assertEquals(1, ClusterDisplayRanking.rank(s1, true, ClusterLayout.MAP))
        // Sade pencere açık, harita ekranı kapalıysa açık olan önce gelir
        assertTrue(ClusterDisplayRanking.rank(s1, true, ClusterLayout.MAP, isOn = true) <
            ClusterDisplayRanking.rank(s0, true, ClusterLayout.MAP, isOn = false))
        // Paylaşımlı ekranlar kapalı olsa da otomatik bağlanma eşiğinde (≤ 3) kalır
        assertTrue(ClusterDisplayRanking.rank(s1, true, ClusterLayout.MAP, isOn = false) <= 3)
        assertEquals(6, ClusterDisplayRanking.rank("fission_bg_XDJAScreenProjection", true, ClusterLayout.MAP))
    }
}
