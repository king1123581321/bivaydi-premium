package com.bivaydi.premium.feature.launcher.applibrary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebTilesTest {
    private fun app(pkg: String, label: String) = AppEntry(pkg, "$pkg.Main", label)

    @Test fun virtualWhenNotInstalledRealWhenInstalled() {
        val yt = app("com.google.android.youtube", "YouTube")
        val tiles = WebApps.tiles(listOf(yt, app("com.spotify.music", "Spotify")))
        assertEquals(3, tiles.size)
        assertFalse(tiles[0].isWeb)
        assertEquals(yt, tiles[0])
        assertEquals(WebApps.YOUTUBE_MUSIC, tiles[1].webTarget)
        assertEquals(WebApps.BROWSER, tiles[2].webTarget)
        assertEquals("Google Chrome", tiles[2].label)
    }

    @Test fun decorateAddsSuggestionsAndInternet() {
        val now = 1_000_000L
        val apps = listOf(app("com.waze", "Waze"))
        val tiles = WebApps.tiles(apps)
        val g = WebApps.decorate(AppLibraryBuilder.build(apps, mapOf("com.waze" to LaunchScore(1.0, now)), emptySet(), now), tiles, emptySet())
        assertEquals(LibraryCategory.SUGGESTIONS, g[0].category)
        assertEquals(listOf("YouTube", "YouTube Music", "Google Chrome", "Waze"), g[0].apps.map { it.label })
        val internet = g.first { it.category == LibraryCategory.INTERNET }
        assertEquals(3, internet.apps.size)
    }

    @Test fun hiddenTilesLeaveSuggestionsButStayInInternet() {
        val tiles = WebApps.tiles(emptyList())
        val hidden = tiles.map { it.packageName }.toSet()
        val g = WebApps.decorate(emptyList(), tiles, hidden)
        assertFalse(g.any { it.category == LibraryCategory.SUGGESTIONS })
        assertEquals(LibraryCategory.INTERNET, g.single().category)
    }

    @Test fun designsAndPaging() {
        assertEquals(LibraryDesign.ARCHIVE, LibraryDesign.fromId(null))
        assertEquals(LibraryDesign.LAUNCHPAD, LibraryDesign.fromId("launchpad"))
        assertEquals(5, LibraryDesign.entries.size)
        val many = (1..50).map { app("p$it", "A$it") }
        val pages = ShelfPaging.pages(many, 24)
        assertEquals(listOf(24, 24, 2), pages.map { it.size })
        assertTrue(ShelfPaging.pages(emptyList(), 24).isEmpty())
    }

    @Test fun sizeText() {
        assertNull(SizeText.format(null))
        assertEquals("< 1 MB", SizeText.format(1000))
        assertEquals("84 MB", SizeText.format(84L * 1024 * 1024))
        assertEquals("1,2 GB", SizeText.format(1229L * 1024 * 1024))
    }
}
