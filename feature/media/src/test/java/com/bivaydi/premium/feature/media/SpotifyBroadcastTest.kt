package com.bivaydi.premium.feature.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyBroadcastTest {
    private val t0 = 1_000_000L          // elapsedRealtime
    private val wall = 1_700_000_000_000L // duvar saati

    private fun meta(
        id: String = "spotify:track:6rqhFgbbKwnb9MLmUQDhG6",
        track: String = "Şarkı",
        artist: String = "Sanatçı",
        album: String = "Albüm",
        length: Any? = 215_000,
        extra: Map<String, Any?> = emptyMap(),
    ): Map<String, Any?> = mapOf("id" to id, "track" to track, "artist" to artist, "album" to album, "length" to length) + extra

    private fun reduce(prev: SpotifyNowPlaying?, action: String, x: Map<String, Any?>, now: Long = t0, w: Long = wall) =
        SpotifyBroadcast.reduce(prev, action, x, now, w)

    // ---- metadatachanged ----

    @Test fun metadataMapsToModel() {
        val s = reduce(null, SpotifyBroadcast.ACTION_METADATA, meta())!!
        assertEquals("spotify:track:6rqhFgbbKwnb9MLmUQDhG6", s.trackId)
        assertEquals("Şarkı", s.title)
        assertEquals("Sanatçı", s.artist)
        assertEquals("Albüm", s.album)
        assertEquals(215_000L, s.durationMs)
        assertFalse(s.playing)
        assertEquals(0L, s.positionMs)
        assertEquals(t0, s.positionAtMs)
    }

    @Test fun lengthInSecondsIsNormalized() {
        assertEquals(215_000L, reduce(null, SpotifyBroadcast.ACTION_METADATA, meta(length = 215))!!.durationMs)
        assertEquals(215_000L, reduce(null, SpotifyBroadcast.ACTION_METADATA, meta(length = 215_000L))!!.durationMs)
        assertEquals(0L, reduce(null, SpotifyBroadcast.ACTION_METADATA, meta(length = null))!!.durationMs)
        assertEquals(0L, SpotifyBroadcast.normalizeLengthMs(-5))
    }

    @Test fun metadataWithPlayingAndPosition() {
        val s = reduce(null, SpotifyBroadcast.ACTION_METADATA, meta(extra = mapOf("playing" to true, "playbackPosition" to 30_000)))!!
        assertTrue(s.playing)
        assertEquals(30_000L, s.positionMs)
    }

    @Test fun emptyMetadataIsIgnored() {
        val prev = reduce(null, SpotifyBroadcast.ACTION_METADATA, meta())
        assertSame(prev, reduce(prev, SpotifyBroadcast.ACTION_METADATA, mapOf("artist" to "x")))
    }

    @Test fun newTrackResetsPositionButKeepsPlaying() {
        val a = reduce(null, SpotifyBroadcast.ACTION_METADATA, meta(extra = mapOf("playing" to true, "playbackPosition" to 100_000)))!!
        val b = reduce(a, SpotifyBroadcast.ACTION_METADATA, meta(id = "spotify:track:0000000000000000000001", track = "Sonraki"), now = t0 + 5_000)!!
        assertEquals("Sonraki", b.title)
        assertTrue(b.playing)
        assertEquals(0L, b.positionMs)
        assertEquals(t0 + 5_000, b.positionAtMs)
    }

    @Test fun sameTrackKeepsProjectedPosition() {
        val a = reduce(null, SpotifyBroadcast.ACTION_METADATA, meta(extra = mapOf("playing" to true, "playbackPosition" to 10_000)))!!
        val b = reduce(a, SpotifyBroadcast.ACTION_METADATA, meta(artist = "Yeni sanatçı adı"), now = t0 + 4_000)!!
        assertEquals(14_000L, b.positionMs)
        assertEquals("Yeni sanatçı adı", b.artist)
    }

    // ---- playbackstatechanged ----

    @Test fun playbackUpdatesStateAndPosition() {
        val a = reduce(null, SpotifyBroadcast.ACTION_METADATA, meta())!!
        val b = reduce(a, SpotifyBroadcast.ACTION_PLAYBACK, mapOf("playing" to true, "playbackPosition" to 42_000), now = t0 + 1_000)!!
        assertTrue(b.playing)
        assertEquals(42_000L, b.positionMs)
        assertEquals(t0 + 1_000, b.positionAtMs)
        assertEquals("Şarkı", b.title)
        val c = reduce(b, SpotifyBroadcast.ACTION_PLAYBACK, mapOf("playing" to false), now = t0 + 3_000)!!
        assertFalse(c.playing)
        assertEquals(44_000L, c.positionMs) // 2 sn çaldıktan sonra duraklatıldı
    }

    @Test fun timeSentCorrectionOnlyWhenPlayingAndSane() {
        val a = reduce(null, SpotifyBroadcast.ACTION_METADATA, meta())!!
        val delayed = reduce(a, SpotifyBroadcast.ACTION_PLAYBACK, mapOf("playing" to true, "playbackPosition" to 10_000, "timeSent" to wall - 300L))!!
        assertEquals(10_300L, delayed.positionMs)
        val skewed = reduce(a, SpotifyBroadcast.ACTION_PLAYBACK, mapOf("playing" to true, "playbackPosition" to 10_000, "timeSent" to wall - 60_000L))!!
        assertEquals(10_000L, skewed.positionMs)
        val paused = reduce(a, SpotifyBroadcast.ACTION_PLAYBACK, mapOf("playing" to false, "playbackPosition" to 10_000, "timeSent" to wall - 300L))!!
        assertEquals(10_000L, paused.positionMs)
    }

    @Test fun playbackBeforeMetadataIsInherited() {
        val a = reduce(null, SpotifyBroadcast.ACTION_PLAYBACK, mapOf("playing" to true, "playbackPosition" to 5_000))!!
        assertEquals("", a.title)
        val b = reduce(a, SpotifyBroadcast.ACTION_METADATA, meta(), now = t0 + 2_000)!!
        assertTrue(b.playing)
        assertEquals(7_000L, b.positionMs)
    }

    @Test fun positionClampedToDuration() {
        val a = reduce(null, SpotifyBroadcast.ACTION_METADATA, meta(length = 60_000))!!
        val b = reduce(a, SpotifyBroadcast.ACTION_PLAYBACK, mapOf("playing" to true, "playbackPosition" to 90_000))!!
        assertEquals(60_000L, b.positionMs)
    }

    @Test fun queueAndUnknownActionsKeepState() {
        val a = reduce(null, SpotifyBroadcast.ACTION_METADATA, meta())
        assertSame(a, reduce(a, SpotifyBroadcast.ACTION_QUEUE, emptyMap()))
        assertSame(a, SpotifyBroadcast.reduce(a, "com.example.other", emptyMap(), t0, wall))
        assertNull(reduce(null, SpotifyBroadcast.ACTION_QUEUE, emptyMap()))
    }

    @Test fun stringTypedExtrasAreTolerated() {
        val s = reduce(null, SpotifyBroadcast.ACTION_METADATA, meta(length = "215000", extra = mapOf("playing" to "true", "playbackPosition" to "1000")))!!
        assertEquals(215_000L, s.durationMs)
        assertTrue(s.playing)
        assertEquals(1_000L, s.positionMs)
    }

    @Test fun toggledFlipsAndFreezesPosition() {
        val a = reduce(null, SpotifyBroadcast.ACTION_METADATA, meta(extra = mapOf("playing" to true, "playbackPosition" to 1_000)))!!
        val b = SpotifyBroadcast.toggled(a, t0 + 2_000)
        assertFalse(b.playing)
        assertEquals(3_000L, b.positionMs)
        assertEquals(t0 + 2_000, b.positionAtMs)
    }

    // ---- arayüz modeline eşleme ----

    @Test fun mapsToNowPlayingState() {
        val a = reduce(null, SpotifyBroadcast.ACTION_METADATA, meta(extra = mapOf("playing" to true)))!!
        val n = SpotifyBroadcast.toNowPlaying(a, null)
        assertEquals("Şarkı", n.title)
        assertEquals("Sanatçı", n.artist)
        assertEquals("Albüm", n.album)
        assertEquals("Spotify", n.appLabel)
        assertEquals(NowPlayingSource.SPOTIFY_BROADCAST, n.source)
        assertTrue(n.playing)
        assertEquals(215_000L, n.durationMs)
        assertNull(n.art)
        // sanatçı yoksa albüm
        assertEquals("Albüm", SpotifyBroadcast.toNowPlaying(a.copy(artist = ""), null).artist)
    }

    @Test fun mergePrefersPlayingSource() {
        val spotify = SpotifyBroadcast.toNowPlaying(reduce(null, SpotifyBroadcast.ACTION_METADATA, meta(extra = mapOf("playing" to true)))!!, null)
        val session = spotify.copy(title = "Radyo", playing = false, source = NowPlayingSource.SESSION, appLabel = "Radyo")
        assertSame(spotify, NowPlayingMerge.pick(session, spotify))
        val playingSession = session.copy(playing = true)
        assertSame(playingSession, NowPlayingMerge.pick(playingSession, spotify))
        assertSame(spotify, NowPlayingMerge.pick(null, spotify))
        assertSame(session, NowPlayingMerge.pick(session, spotify.copy(playing = false)))
        assertNull(NowPlayingMerge.pick(null, null))
    }

    // ---- oEmbed ----

    @Test fun oembedUrlFromUri() {
        assertEquals(
            "https://open.spotify.com/oembed?url=https%3A%2F%2Fopen.spotify.com%2Ftrack%2F6rqhFgbbKwnb9MLmUQDhG6",
            SpotifyBroadcast.oembedUrl("spotify:track:6rqhFgbbKwnb9MLmUQDhG6"),
        )
        assertEquals("https://open.spotify.com/episode/512ojhOuo1ktJprKbVcKyQ", SpotifyBroadcast.webUrl("spotify:episode:512ojhOuo1ktJprKbVcKyQ"))
        assertNull(SpotifyBroadcast.oembedUrl("spotify:local:Artist:Album:Song:215"))
        assertNull(SpotifyBroadcast.oembedUrl("spotify:track:../../etc"))
        assertNull(SpotifyBroadcast.oembedUrl(null))
    }

    @Test fun thumbnailOnlyFromSpotifyCdn() {
        assertEquals(
            "https://image-cdn-ak.spotifycdn.com/image/ab67616d00001e02abc",
            SpotifyBroadcast.thumbnailFrom("""{"title":"x","thumbnail_url":"https://image-cdn-ak.spotifycdn.com/image/ab67616d00001e02abc"}"""),
        )
        assertEquals("https://i.scdn.co/image/abc", SpotifyBroadcast.thumbnailFrom("""{"thumbnail_url":"https://i.scdn.co/image/abc"}"""))
        assertNull(SpotifyBroadcast.thumbnailFrom("""{"thumbnail_url":"http://i.scdn.co/image/abc"}"""))
        assertNull(SpotifyBroadcast.thumbnailFrom("""{"thumbnail_url":"https://evil.example/scdn.co.png"}"""))
        assertNull(SpotifyBroadcast.thumbnailFrom("""{"thumbnail_url":"https://notscdn.co/x"}"""))
        assertNull(SpotifyBroadcast.thumbnailFrom("""{"title":"x"}"""))
        assertNull(SpotifyBroadcast.thumbnailFrom("bozuk"))
        assertNull(SpotifyBroadcast.thumbnailFrom(null))
    }
}

class PlaybackClockTest {
    @Test fun ticksWhilePlaying() {
        assertEquals(15_000L, PlaybackClock.positionAt(10_000, 1_000, playing = true, speed = 1f, durationMs = 200_000, nowMs = 6_000))
    }

    @Test fun frozenWhenPaused() {
        assertEquals(10_000L, PlaybackClock.positionAt(10_000, 1_000, playing = false, speed = 1f, durationMs = 200_000, nowMs = 60_000))
    }

    @Test fun respectsSpeed() {
        assertEquals(20_000L, PlaybackClock.positionAt(10_000, 1_000, playing = true, speed = 2f, durationMs = 200_000, nowMs = 6_000))
    }

    @Test fun clampsToDurationAndZero() {
        assertEquals(200_000L, PlaybackClock.positionAt(199_000, 1_000, playing = true, speed = 1f, durationMs = 200_000, nowMs = 60_000))
        assertEquals(0L, PlaybackClock.positionAt(-500, 1_000, playing = false, speed = 1f, durationMs = 200_000, nowMs = 1_000))
    }

    @Test fun clockGoingBackwardsDoesNotRewind() {
        assertEquals(10_000L, PlaybackClock.positionAt(10_000, 5_000, playing = true, speed = 1f, durationMs = 0, nowMs = 4_000))
    }

    @Test fun unknownTimestampDoesNotJump() {
        assertEquals(10_000L, PlaybackClock.positionAt(10_000, 0, playing = true, speed = 1f, durationMs = 200_000, nowMs = 9_999_999))
    }
}

class NotificationAccessTest {
    @Test fun adbCommandText() {
        assertEquals(
            "adb shell cmd notification allow_listener com.bivaydi.premium/com.bivaydi.premium.feature.media.NowPlayingListenerService",
            NotificationAccess.adbCommand("com.bivaydi.premium"),
        )
        assertEquals(
            "cmd notification allow_listener com.bivaydi.premium/com.bivaydi.premium.feature.media.NowPlayingListenerService",
            NotificationAccess.shellCommand("com.bivaydi.premium"),
        )
    }

    @Test fun listenerConstantMatchesClass() {
        assertEquals(NowPlayingListenerService::class.java.name, NotificationAccess.LISTENER_CLASS)
    }
}
