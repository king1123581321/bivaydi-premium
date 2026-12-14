package com.bivaydi.premium.feature.media.music

import com.bivaydi.premium.feature.media.NowPlayingMerge
import com.bivaydi.premium.feature.media.NowPlayingSource
import com.bivaydi.premium.feature.media.NowPlayingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyLinksTest {
    @Test fun deepLinks() {
        assertEquals("spotify:search:Sezen%20Aksu%20%C5%9Fark%C4%B1", SpotifyLinks.searchUri(" Sezen Aksu şarkı "))
        assertEquals("spotify:track:4uLU6hMCjMI75M1A2tKUQC", SpotifyLinks.normalizeUri("https://open.spotify.com/intl-tr/track/4uLU6hMCjMI75M1A2tKUQC?si=abc"))
        assertEquals("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M", SpotifyLinks.normalizeUri("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M"))
        assertNull(SpotifyLinks.normalizeUri("https://example.com/track/abc"))
        assertNull(SpotifyLinks.normalizeUri("spotify:user:x"))
        assertEquals("https://open.spotify.com/album/1ATL5GLyefJaxhQzSPVrLX", SpotifyLinks.webUrlOf("spotify:album:1ATL5GLyefJaxhQzSPVrLX"))
        assertNull(SpotifyLinks.webUrlOf("http://x"))
    }

    @Test fun pkceChallengeMatchesRfc7636Example() {
        // RFC 7636 Ek B örneği
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", SpotifyLinks.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        val v = SpotifyLinks.newVerifier()
        assertEquals(64, v.length)
        assertTrue(v.all { it.isLetterOrDigit() || it in "-._~" })
    }

    @Test fun authorizeAndRedirect() {
        val url = SpotifyLinks.authorizeUrl("0123456789abcdef0123456789abcdef", "ch", "st")
        assertTrue(url.startsWith("https://accounts.spotify.com/authorize?response_type=code"))
        assertTrue(url.contains("redirect_uri=bivaydi%3A%2F%2Fspotify"))
        assertTrue(url.contains("code_challenge_method=S256"))
        assertEquals(mapOf("code" to "AQ x", "state" to "st"), SpotifyLinks.parseRedirect("bivaydi://spotify?code=AQ%20x&state=st"))
        assertNull(SpotifyLinks.parseRedirect("https://evil.example/?code=1"))
        assertTrue(SpotifyLinks.isValidClientId("0123456789abcdef0123456789ABCDEF"))
        assertFalse(SpotifyLinks.isValidClientId("kisa"))
    }

    @Test fun parseWebApi() {
        val tok = SpotifyWebParse.token("""{"access_token":"A","token_type":"Bearer","expires_in":3600,"refresh_token":"R"}""")!!
        assertEquals("A", tok.access); assertEquals("R", tok.refresh); assertEquals(3600L, tok.expiresInSec)
        assertNull(SpotifyWebParse.token("""{"error":"invalid_grant"}"""))

        val search = """{"tracks":{"items":[{"uri":"spotify:track:1111111111","name":"Şımarık","duration_ms":200000,
            "artists":[{"name":"Tarkan"}],"album":{"images":[{"url":"big","width":640},{"url":"mid","width":300},{"url":"small","width":64}]}}]},
            "playlists":{"items":[{"uri":"spotify:playlist:2222222222","name":"Yol","owner":{"display_name":"Y"},"tracks":{"total":12},"images":[]}, null]}}"""
        val items = SpotifyWebParse.search(search)
        assertEquals(2, items.size)
        assertEquals("Tarkan", items[0].subtitle)
        assertEquals("mid", items[0].imageUrl)
        assertEquals("Y · 12 şarkı", items[1].subtitle)
        assertNull(items[1].imageUrl)

        val saved = """{"items":[{"track":{"uri":"spotify:track:3333333333","name":"A","artists":[]}},{"track":{"uri":"spotify:track:3333333333","name":"A"}}]}"""
        assertEquals(1, SpotifyWebParse.savedTracks(saved).size)

        assertEquals("d2", SpotifyWebParse.pickDevice("""{"devices":[{"id":"d1","is_restricted":true,"is_active":true},{"id":"d2"}]}"""))
        assertEquals("""{"uris":["spotify:track:1111111111"]}""", SpotifyWebParse.playBody("spotify:track:1111111111"))
        assertEquals("""{"context_uri":"spotify:album:1111111111"}""", SpotifyWebParse.playBody("spotify:album:1111111111"))
    }

    private fun np(title: String, playing: Boolean, source: NowPlayingSource, pkg: String? = null) = NowPlayingState(
        title = title, artist = "", appLabel = null, art = null, playing = playing, durationMs = 0, positionMs = 0,
        positionAtMs = 0, speed = 1f, source = source, packageName = pkg,
    )

    @Test fun mergeWithLocal() {
        val local = np("Yerel", playing = false, NowPlayingSource.LOCAL, "com.bivaydi.premium")
        val spotify = np("Spotify", playing = true, NowPlayingSource.SPOTIFY_BROADCAST, "com.spotify.music")
        // Başkası çalıyorsa o; yerel çalıyorsa yerel; kimse çalmıyorsa yerel (son kullanılan).
        assertSame(spotify, NowPlayingMerge.pick(null, spotify, local, "com.bivaydi.premium"))
        val playingLocal = local.copy(playing = true)
        assertSame(playingLocal, NowPlayingMerge.pick(null, spotify, playingLocal, "com.bivaydi.premium"))
        assertSame(local, NowPlayingMerge.pick(null, spotify.copy(playing = false), local, "com.bivaydi.premium"))
        // Kendi medya oturumumuz (bildirim erişimiyle görünen) yerel varken yinelenmez.
        val ownSession = np("Yerel", playing = true, NowPlayingSource.SESSION, "com.bivaydi.premium")
        assertSame(local, NowPlayingMerge.pick(ownSession, null, local, "com.bivaydi.premium"))
        // Yerel yoksa eski davranış
        assertSame(spotify, NowPlayingMerge.pick(null, spotify, null, "com.bivaydi.premium"))
        assertEquals(MusicSourceKind.SPOTIFY, sourceOf(spotify))
        assertEquals(MusicSourceKind.LOCAL, sourceOf(local))
        assertEquals(MusicSourceKind.YT_MUSIC, sourceOf(np("x", true, NowPlayingSource.SESSION, YtMusic.PACKAGE)))
    }
}
