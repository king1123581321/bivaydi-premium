package com.bivaydi.premium.feature.media.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvCacheCodecTest {

    @Test fun roundTrip() {
        val channels = listOf(
            IptvChannel(
                id = "trt 1", name = "TRT 1",
                streams = listOf(
                    IptvStream("https://a/1.m3u8", userAgent = "UA", referrer = "https://r/"),
                    IptvStream("https://b/1.m3u8", geoBlocked = true, notAlwaysOn = true),
                ),
                logo = "https://l/1.png", groups = listOf("General", "Entertainment"), country = "tr", tvgId = "TRT1.tr",
                category = IptvCategory.ULUSAL,
            ),
            IptvChannel(id = "x", name = "X", streams = listOf(IptvStream("https://x/x.ts"))),
        )
        val snap = IptvCacheCodec.Snapshot(42L, channels)
        assertEquals(snap, IptvCacheCodec.decode(IptvCacheCodec.encode(snap)))
    }

    @Test fun corruptOrOldCacheReturnsNull() {
        assertNull(IptvCacheCodec.decode("{bozuk"))
        assertNull(IptvCacheCodec.decode("""{"v":0,"channels":[]}"""))
    }

    @Test fun unknownCategoryFallsBackToDiger() {
        val json = """{"v":1,"savedAt":1,"channels":[{"id":"a","name":"A","cat":"YOK","s":[{"u":"https://a"}]}]}"""
        assertEquals(IptvCategory.DIGER, IptvCacheCodec.decode(json)!!.channels.single().category)
    }

    @Test fun deadMapRoundTrip() {
        val d = DeadChannels(mapOf("a" to 10L, "b c" to 20L))
        assertEquals(d, IptvCacheCodec.decodeDead(IptvCacheCodec.encodeDead(d)))
        assertTrue(IptvCacheCodec.decodeDead(null).until.isEmpty())
        assertFalse(IptvCacheCodec.decodeDead("çöp").isDead("a", 0))
    }

    @Test fun progressiveDetection() {
        assertTrue(IptvStreamKind.isProgressive("https://x/live/stream.ts?token=1"))
        assertTrue(IptvStreamKind.isProgressive("https://x/radio.mp3"))
        assertFalse(IptvStreamKind.isProgressive("https://x/master.m3u8"))
        assertFalse(IptvStreamKind.isProgressive("https://x/live/playlist"))
    }
}
