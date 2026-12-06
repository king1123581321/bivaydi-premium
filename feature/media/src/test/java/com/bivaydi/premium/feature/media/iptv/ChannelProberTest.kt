package com.bivaydi.premium.feature.media.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ChannelProberTest {

    /** Sahte ağ: adres → yanıt (ya da atılacak hata). İstekleri kaydeder. */
    private class FakeFetcher(private val routes: Map<String, () -> FetchResponse>) : HttpFetcher {
        val calls = ArrayList<Triple<String, Map<String, String>, Boolean>>()
        override fun get(url: String, headers: Map<String, String>, maxBytes: Int, range: Boolean): FetchResponse {
            calls += Triple(url, headers, range)
            val r = routes[url] ?: return FetchResponse(404, url, ByteArray(0))
            return r()
        }
    }

    private fun ok(url: String, body: String, finalUrl: String = url) = url to { FetchResponse(200, finalUrl, body.toByteArray()) }
    private fun code(url: String, c: Int) = url to { FetchResponse(c, url, ByteArray(0)) }
    private fun bytes(url: String, n: Int, c: Int = 206) = url to { FetchResponse(c, url, ByteArray(n) { 0x47 }) }
    private fun fails(url: String, e: IOException) = url to { throw e }

    private val master = """
        #EXTM3U
        #EXT-X-VERSION:3
        #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720
        720/index.m3u8?token=abc
        #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
        360/index.m3u8
    """.trimIndent()

    private val liveMedia = """
        #EXTM3U
        #EXT-X-TARGETDURATION:6
        #EXT-X-MEDIA-SEQUENCE:100
        #EXTINF:6.0,
        seg100.ts
        #EXTINF:6.0,
        seg101.ts
        #EXTINF:6.0,
        seg102.ts
    """.trimIndent()

    private val vodMedia = """
        #EXTM3U
        #EXT-X-PLAYLIST-TYPE:VOD
        #EXTINF:4.0,
        https://cdn.example/a/0.ts
        #EXTINF:4.0,
        https://cdn.example/a/1.ts
        #EXT-X-ENDLIST
    """.trimIndent()

    private fun stream(url: String, ua: String? = null, ref: String? = null) = IptvStream(url, userAgent = ua, referrer = ref)

    // ---- HLS ayrıştırma ----

    @Test fun parseMasterPicksFirstVariantResolvedAgainstBase() {
        val d = HlsProbe.parse(master, "https://tv.example/live/master.m3u8")
        assertEquals(HlsDoc.Master("https://tv.example/live/720/index.m3u8?token=abc"), d)
    }

    @Test fun parseLiveMediaPicksNewestSegment() {
        val d = HlsProbe.parse(liveMedia, "https://tv.example/live/720/index.m3u8") as HlsDoc.Media
        assertEquals("https://tv.example/live/720/seg102.ts", d.segment)
        assertTrue(d.live)
        assertEquals(3, d.segmentCount)
    }

    @Test fun parseVodMediaPicksFirstSegment() {
        val d = HlsProbe.parse(vodMedia, "https://x/y.m3u8") as HlsDoc.Media
        assertEquals("https://cdn.example/a/0.ts", d.segment)
        assertEquals(false, d.live)
    }

    @Test fun parseRejectsHtmlAndEmpty() {
        assertTrue(HlsProbe.parse("<html><body>Erişim yok</body></html>", "https://x/") is HlsDoc.Invalid)
        assertTrue(HlsProbe.parse("\n\n", "https://x/") is HlsDoc.Invalid)
        assertTrue(HlsProbe.parse("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n", "https://x/") is HlsDoc.Invalid)
    }

    @Test fun parseHandlesBomAndCrlf() {
        val d = HlsProbe.parse("\uFEFF#EXTM3U\r\n#EXTINF:5,\r\na.ts\r\n", "http://h/p/l.m3u8") as HlsDoc.Media
        assertEquals("http://h/p/a.ts", d.segment)
    }

    // ---- sınıflandırma ----

    @Test fun masterVariantSegmentOk() {
        val f = FakeFetcher(
            mapOf(
                ok("https://tv.example/live/master.m3u8", master),
                ok("https://tv.example/live/720/index.m3u8?token=abc", liveMedia),
                bytes("https://tv.example/live/720/seg102.ts", 65536),
            ),
        )
        val r = ChannelProber(f).probe(stream("https://tv.example/live/master.m3u8"))
        assertEquals(ProbeStatus.OK, r.status)
        assertEquals(3, f.calls.size)
        assertEquals(listOf(false, false, true), f.calls.map { it.third })
    }

    @Test fun relativeUrlsResolveAgainstRedirectTarget() {
        val f = FakeFetcher(
            mapOf(
                ok("http://old.example/tv.m3u8", master, finalUrl = "https://cdn.example/x/tv.m3u8"),
                ok("https://cdn.example/x/720/index.m3u8?token=abc", liveMedia),
                bytes("https://cdn.example/x/720/seg102.ts", 1000, c = 200),
            ),
        )
        assertEquals(ProbeStatus.OK, ChannelProber(f).probe(stream("http://old.example/tv.m3u8")).status)
    }

    @Test fun geoBlocked403IsDead() {
        val f = FakeFetcher(mapOf(code("https://a/m.m3u8", 403)))
        val r = ChannelProber(f).probe(stream("https://a/m.m3u8"))
        assertEquals(ProbeStatus.DEAD, r.status)
        assertTrue(r.reason.contains("403"))
    }

    @Test fun httpErrorsAreDeadButRateLimitIsUnknown() {
        assertEquals(ProbeStatus.DEAD, ChannelProber(FakeFetcher(mapOf(code("u", 404)))).probe(stream("u")).status)
        assertEquals(ProbeStatus.DEAD, ChannelProber(FakeFetcher(mapOf(code("u", 503)))).probe(stream("u")).status)
        assertEquals(ProbeStatus.UNKNOWN, ChannelProber(FakeFetcher(mapOf(code("u", 429)))).probe(stream("u")).status)
    }

    @Test fun variantOrSegmentFailureIsDead() {
        val variant403 = FakeFetcher(mapOf(ok("https://a/m.m3u8", master), code("https://a/720/index.m3u8?token=abc", 403)))
        assertEquals(ProbeStatus.DEAD, ChannelProber(variant403).probe(stream("https://a/m.m3u8")).status)

        val seg404 = FakeFetcher(
            mapOf(ok("https://a/m.m3u8", master), ok("https://a/720/index.m3u8?token=abc", liveMedia), code("https://a/720/seg102.ts", 404)),
        )
        val r = ChannelProber(seg404).probe(stream("https://a/m.m3u8"))
        assertEquals(ProbeStatus.DEAD, r.status)
        assertTrue(r.reason.startsWith("bölüm"))

        val segEmpty = FakeFetcher(
            mapOf(ok("https://a/m.m3u8", master), ok("https://a/720/index.m3u8?token=abc", liveMedia), bytes("https://a/720/seg102.ts", 0)),
        )
        assertEquals(ProbeStatus.DEAD, ChannelProber(segEmpty).probe(stream("https://a/m.m3u8")).status)
    }

    @Test fun emptyOrNonPlaylistBodyIsDead() {
        assertEquals(ProbeStatus.DEAD, ChannelProber(FakeFetcher(mapOf(ok("u", "")))).probe(stream("u")).status)
        assertEquals(ProbeStatus.DEAD, ChannelProber(FakeFetcher(mapOf(ok("u", "<html>captive</html>")))).probe(stream("u")).status)
        assertEquals(ProbeStatus.DEAD, ChannelProber(FakeFetcher(mapOf(ok("u", "#EXTM3U\n#EXT-X-TARGETDURATION:6\n")))).probe(stream("u")).status)
    }

    @Test fun networkExceptionsAreDead() {
        assertEquals(ProbeStatus.DEAD, ChannelProber(FakeFetcher(mapOf(fails("u", SocketTimeoutException())))).probe(stream("u")).status)
        assertEquals(ProbeStatus.DEAD, ChannelProber(FakeFetcher(mapOf(fails("u", UnknownHostException("x"))))).probe(stream("u")).status)
        assertEquals(ProbeStatus.DEAD, ChannelProber(FakeFetcher(mapOf(fails("u", IOException("reset"))))).probe(stream("u")).status)
    }

    @Test fun unexpectedExceptionIsUnknown() {
        val f = HttpFetcher { _, _, _, _ -> throw IllegalStateException("x") }
        assertEquals(ProbeStatus.UNKNOWN, ChannelProber(f).probe(stream("u")).status)
    }

    @Test fun progressiveStreamNeedsOnlyFirstBytes() {
        val f = FakeFetcher(mapOf(bytes("http://radio.example/live.mp3", 4096, c = 200)))
        assertEquals(ProbeStatus.OK, ChannelProber(f).probe(stream("http://radio.example/live.mp3")).status)
        assertEquals(1, f.calls.size)
    }

    @Test fun sendsExtVlcOptHeadersOnEveryRequest() {
        val f = FakeFetcher(
            mapOf(ok("https://a/m.m3u8", master), ok("https://a/720/index.m3u8?token=abc", liveMedia), bytes("https://a/720/seg102.ts", 10)),
        )
        ChannelProber(f).probe(stream("https://a/m.m3u8", ua = "VLC/3.0", ref = "https://www.kanal.example/canli"))
        for ((_, h, _) in f.calls) {
            assertEquals("VLC/3.0", h["User-Agent"])
            assertEquals("https://www.kanal.example/canli", h["Referer"])
            assertEquals("https://www.kanal.example", h["Origin"])
        }
    }

    @Test fun defaultUserAgentWhenListHasNone() {
        val h = ChannelProber(FakeFetcher(emptyMap()), defaultUserAgent = "UA-X").headersFor(stream("u"))
        assertEquals(mapOf("User-Agent" to "UA-X"), h)
    }
}
