package com.bivaydi.premium.floating

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingModelTest {
    private val eps = 1e-4f
    private val own = "com.bivaydi.premium"

    @Test fun modeIndicesAndDefault() {
        assertEquals(FloatingMode.Off, FloatingMode.fromIndex(0))
        assertEquals(FloatingMode.Bubble, FloatingMode.fromIndex(1))
        assertEquals(FloatingMode.MiniDock, FloatingMode.fromIndex(2))
        assertEquals(FloatingMode.InfoPill, FloatingMode.fromIndex(3))
        assertEquals(FloatingMode.Off, FloatingMode.fromIndex(9))
        assertEquals(listOf("Kapalı", "Balon", "Mini dock", "Bilgi hapı"), FloatingMode.entries.map { it.title })
    }

    @Test fun attachesOnlyWhenEnabledPermittedScreenOnAndBivaydiHidden() {
        assertTrue(FloatingPolicy.shouldAttach(FloatingMode.Bubble, permission = true, screenOn = true, bivaydiVisible = false))
        assertFalse(FloatingPolicy.shouldAttach(FloatingMode.Off, true, true, false))
        assertFalse(FloatingPolicy.shouldAttach(FloatingMode.MiniDock, permission = false, screenOn = true, bivaydiVisible = false))
        assertFalse(FloatingPolicy.shouldAttach(FloatingMode.MiniDock, permission = true, screenOn = false, bivaydiVisible = false))
        assertFalse(FloatingPolicy.shouldAttach(FloatingMode.InfoPill, permission = true, screenOn = true, bivaydiVisible = true))
    }

    @Test fun layoutFollowsModeAndCompactsToBubble() {
        assertEquals(FloatingLayout(FloatingForm.MiniDock, true, false), FloatingPolicy.layout(FloatingMode.MiniDock, false, false, false))
        assertEquals(FloatingLayout(FloatingForm.InfoPill, false, false), FloatingPolicy.layout(FloatingMode.InfoPill, false, false, false))
        assertEquals(FloatingLayout(FloatingForm.Bubble, true, false), FloatingPolicy.layout(FloatingMode.Bubble, false, false, true))
        // Bölünmüş ekran / tam ekran video: her biçim balona döner.
        assertEquals(FloatingLayout(FloatingForm.Bubble, false, true), FloatingPolicy.layout(FloatingMode.MiniDock, true, false, false))
        assertEquals(FloatingLayout(FloatingForm.Bubble, false, true), FloatingPolicy.layout(FloatingMode.InfoPill, false, true, false))
        assertEquals(FloatingLayout(FloatingForm.Bubble, false, false), FloatingPolicy.layout(FloatingMode.Bubble, true, true, false))
        // Kullanıcı balona dokunursa küçülmüşken de şerit açılabilir.
        assertTrue(FloatingPolicy.layout(FloatingMode.MiniDock, true, false, userExpanded = true).expanded)
    }

    @Test fun fullScreenVideoHeuristic() {
        // Çubuklar görünürken gizlendi → sürükleyici kip.
        assertTrue(FloatingPolicy.fullScreenVideo(false, barsEverVisible = true, policyHidesBars = false, foregroundPackage = null, mediaPlaying = false))
        // Çubuklar hiç görünmediyse (BYD ayrı pencere) bu işaret kullanılmaz.
        assertFalse(FloatingPolicy.fullScreenVideo(false, barsEverVisible = false, policyHidesBars = false, foregroundPackage = null, mediaPlaying = false))
        // Gizleyen bizim "Her yerde" ayarımızsa sayılmaz.
        assertFalse(FloatingPolicy.fullScreenVideo(false, true, policyHidesBars = true, foregroundPackage = "com.spotify.music", mediaPlaying = true))
        assertFalse(FloatingPolicy.fullScreenVideo(null, true, false, null, false))
        // Bilinen video uygulaması + medya çalıyor.
        assertTrue(FloatingPolicy.fullScreenVideo(true, true, false, "com.google.android.youtube", mediaPlaying = true))
        assertFalse(FloatingPolicy.fullScreenVideo(true, true, false, "com.google.android.youtube", mediaPlaying = false))
        assertFalse(FloatingPolicy.fullScreenVideo(true, true, false, "com.spotify.music", mediaPlaying = true))
    }

    @Test fun videoAppsExcludeMusic() {
        assertTrue(VideoApps.isVideo("com.google.android.youtube"))
        assertTrue(VideoApps.isVideo("com.netflix.mediaclient"))
        assertTrue(VideoApps.isVideo("org.videolan.vlc"))
        assertTrue(VideoApps.isVideo("com.example.iptvsmarters"))
        assertFalse(VideoApps.isVideo("com.google.android.apps.youtube.music"))
        assertFalse(VideoApps.isVideo("com.spotify.music"))
        assertFalse(VideoApps.isVideo("com.google.android.apps.maps"))
        assertFalse(VideoApps.isVideo("com.shihab.diplay"))
    }

    @Test fun snapPicksNearestSideAndKeepsInsideScreen() {
        assertEquals(FloatingSnap.Side.Start, FloatingSnap.side(500f, 1920f))
        assertEquals(FloatingSnap.Side.End, FloatingSnap.side(1500f, 1920f))
        assertEquals(32f, FloatingSnap.xFor(FloatingSnap.Side.Start, 160f, 1920f, 32f), eps)
        assertEquals(1920f - 160f - 32f, FloatingSnap.xFor(FloatingSnap.Side.End, 160f, 1920f, 32f), eps)
        // Pencere ekrandan genişse sol kenarda kalır (negatif x yok).
        assertEquals(32f, FloatingSnap.xFor(FloatingSnap.Side.End, 3000f, 1920f, 32f), eps)
    }

    @Test fun verticalFractionRoundTripsAndClamps() {
        val h = 160f; val sh = 1080f; val m = 32f
        val f = FloatingSnap.fraction(400f, h, sh, m)
        assertEquals(400f, FloatingSnap.topFor(f, h, sh, m), eps)
        assertEquals(0f, FloatingSnap.fraction(-200f, h, sh, m), eps)
        assertEquals(1f, FloatingSnap.fraction(5000f, h, sh, m), eps)
        assertEquals(m, FloatingSnap.topFor(-3f, h, sh, m), eps)
        assertEquals(sh - h - m, FloatingSnap.topFor(7f, h, sh, m), eps)
        // Yön değişince aynı oran yeni yükseklikte de içeride.
        val portraitTop = FloatingSnap.topFor(f, h, 1920f, m)
        assertTrue(portraitTop >= m && portraitTop + h <= 1920f - m)
        assertEquals(0.5f, FloatingSnap.fraction(10f, 2000f, 1080f, m), eps)
        assertEquals(m, FloatingSnap.topFor(Float.NaN, 2000f, 1080f, m), eps)
    }

    private fun tracker() = ForegroundTracker(own) { it == "com.android.systemui" || it == "com.byd.launcher" }

    @Test fun trackerFollowsForegroundAndRecents() {
        val t = tracker()
        t.onEvent("com.spotify.music", "Main", ForegroundTracker.RESUMED, 1)
        t.onEvent("com.spotify.music", "Main", ForegroundTracker.PAUSED, 2)
        t.onEvent("com.spotify.music", "Main", ForegroundTracker.STOPPED, 3)
        t.onEvent("com.google.android.apps.maps", "Maps", ForegroundTracker.RESUMED, 4)
        t.onEvent("com.google.android.apps.maps", "Maps", ForegroundTracker.PAUSED, 5)
        t.onEvent("com.google.android.apps.maps", "Maps", ForegroundTracker.STOPPED, 6)
        t.onEvent("com.byd.launcher", "Home", ForegroundTracker.RESUMED, 7)
        t.onEvent(own, "MainActivity", ForegroundTracker.RESUMED, 8)
        t.onEvent(own, "MainActivity", ForegroundTracker.STOPPED, 9)
        t.onEvent("com.google.android.youtube", "Watch", ForegroundTracker.RESUMED, 10)
        assertEquals("com.google.android.youtube", t.foreground())
        assertFalse(t.splitScreen())
        // Bizim paket ve ana ekran son uygulamalarda yok; öndeki hariç tutulabilir.
        assertEquals(
            listOf("com.google.android.apps.maps", "com.spotify.music"),
            t.recent(3, exclude = setOf("com.google.android.youtube")),
        )
        assertEquals(listOf("com.google.android.youtube", "com.google.android.apps.maps", "com.spotify.music"), t.recent(3))
    }

    @Test fun trackerDetectsSplitScreen() {
        val t = tracker()
        t.onEvent("com.google.android.apps.maps", "Maps", ForegroundTracker.RESUMED, 1)
        t.onEvent("com.spotify.music", "Main", ForegroundTracker.RESUMED, 2)
        // Odak Spotify'a geçti: Haritalar duraklatıldı ama görünür (bölünmüş ekran).
        t.onEvent("com.google.android.apps.maps", "Maps", ForegroundTracker.PAUSED, 3)
        assertTrue(t.splitScreen())
        t.onEvent("com.google.android.apps.maps", "Maps", ForegroundTracker.STOPPED, 4)
        assertFalse(t.splitScreen())
        // Sistem arayüzü ikinci görünür paket sayılmaz.
        t.onEvent("com.android.systemui", "Recents", ForegroundTracker.RESUMED, 5)
        assertFalse(t.splitScreen())
    }

    @Test fun recentListIsBounded() {
        val t = tracker()
        repeat(30) { i -> t.onEvent("app.n$i", "A", ForegroundTracker.RESUMED, i.toLong()) }
        assertEquals(ForegroundTracker.MAX_RECENT, t.recent(100).size)
        assertEquals("app.n29", t.recent(1).single())
        assertNull(ForegroundTracker(own).foreground())
    }

    @Test fun distanceText() {
        assertEquals("350 m", FloatingText.distance(347))
        assertEquals("1,4 km", FloatingText.distance(1400))
    }
}
