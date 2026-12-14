package com.bivaydi.premium.feature.launcher.applibrary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicTileTest {
    private fun app(pkg: String, label: String) = AppEntry(pkg, "$pkg.Main", label)

    @Test fun prependsToAudioGroup() {
        val spotify = app("com.spotify.music", "Spotify")
        val g = MusicTile.decorate(listOf(CategoryGroup(LibraryCategory.AUDIO, listOf(spotify))), emptySet())
        assertEquals(listOf("Müzik", "Spotify"), g.single().apps.map { it.label })
        assertEquals(MusicTile.TARGET, g.single().apps.first().webTarget)
        assertTrue(g.single().apps.first().isWeb)
    }

    @Test fun createsAudioGroupAfterInternet() {
        val g = MusicTile.decorate(
            listOf(CategoryGroup(LibraryCategory.INTERNET, emptyList()), CategoryGroup(LibraryCategory.GAMES, emptyList())),
            emptySet(),
        )
        assertEquals(listOf(LibraryCategory.INTERNET, LibraryCategory.AUDIO, LibraryCategory.GAMES), g.map { it.category })
    }

    @Test fun hiddenLeavesGroupsUntouched() {
        val groups = listOf(CategoryGroup(LibraryCategory.AUDIO, emptyList()))
        assertSame(groups, MusicTile.decorate(groups, setOf(MusicTile.TARGET)))
    }
}
