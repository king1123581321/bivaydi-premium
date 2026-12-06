package com.bivaydi.premium.feature.media.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uParserTest {

    @Test fun basicIptvOrgEntry() {
        val text = """
            #EXTM3U x-tvg-url="https://epg.example/guide.xml"
            #EXTINF:-1 tvg-id="TRT1.tr@SD" tvg-logo="https://i.imgur.com/trt1.png" group-title="General",TRT 1 (1080p)
            https://tv-trt1.medya.trt.com.tr/master.m3u8
        """.trimIndent()
        val e = M3uParser.parse(text).single()
        assertEquals("TRT 1 (1080p)", e.rawName)
        assertEquals("https://tv-trt1.medya.trt.com.tr/master.m3u8", e.url)
        assertEquals("TRT1.tr@SD", e.tvgId)
        assertEquals("https://i.imgur.com/trt1.png", e.logo)
        assertEquals(listOf("General"), e.groups)
    }

    @Test fun bomAndCrlfAndBlankLines() {
        val text = "﻿#EXTM3U\r\n\r\n#EXTINF:-1,Kanal A\r\nhttp://a.example/a.m3u8\r\n#EXTINF:-1,Kanal B\rhttp://b.example/b.m3u8\n"
        val list = M3uParser.parse(text)
        assertEquals(listOf("Kanal A", "Kanal B"), list.map { it.rawName })
        assertEquals("http://b.example/b.m3u8", list[1].url)
    }

    @Test fun missingHeaderStillParses() {
        val list = M3uParser.parse("#EXTINF:0,Tek\nhttps://x.example/live.m3u8")
        assertEquals("Tek", list.single().rawName)
    }

    @Test fun commasInNameAndQuotedAttributes() {
        val line = "#EXTINF:-1 tvg-name=\"Haber, Spor\" group-title=\"News;Sports\" tvg-logo='https://l.example/a,b.png',Show, TV, Türkiye"
        val e = M3uParser.parse("$line\nhttps://s.example/1.m3u8").single()
        assertEquals("Show, TV, Türkiye", e.rawName)
        assertEquals("Haber, Spor", e.tvgName)
        assertEquals(listOf("News", "Sports"), e.groups)
        assertEquals("https://l.example/a,b.png", e.logo)
    }

    @Test fun unquotedAttributes() {
        val e = M3uParser.parse("#EXTINF:-1 tvg-id=ATV.tr tvg-country=TR group-title=General,ATV\nhttps://a.example/atv.m3u8").single()
        assertEquals("ATV.tr", e.tvgId)
        assertEquals("TR", e.country)
        assertEquals(listOf("General"), e.groups)
        assertEquals("ATV", e.rawName)
    }

    @Test fun attributeKeysCaseInsensitive() {
        val e = M3uParser.parse("#EXTINF:-1 TVG-LOGO=\"https://l/x.png\" Group-Title=\"Kids\",Minika\nhttps://m/x.m3u8").single()
        assertEquals("https://l/x.png", e.logo)
        assertEquals(listOf("Kids"), e.groups)
    }

    @Test fun nameFallsBackToTvgNameWhenTitleEmpty() {
        val e = M3uParser.parse("#EXTINF:-1 tvg-name=\"Kanal 7\",\nhttps://k/7.m3u8").single()
        assertEquals("Kanal 7", e.rawName)
    }

    @Test fun extVlcOptAppliesToNextUrlOnly() {
        val text = """
            #EXTM3U
            #EXTINF:-1,Bir
            #EXTVLCOPT:http-user-agent=Mozilla/5.0 (X11)
            #EXTVLCOPT:http-referrer=https://site.example/
            #KODIPROP:inputstream.adaptive.license_type=clearkey
            https://one.example/1.m3u8
            #EXTINF:-1,İki
            https://two.example/2.m3u8
        """.trimIndent()
        val (a, b) = M3uParser.parse(text)
        assertEquals("Mozilla/5.0 (X11)", a.userAgent)
        assertEquals("https://site.example/", a.referrer)
        assertNull(b.userAgent)
        assertNull(b.referrer)
    }

    @Test fun httpRefererSpellingVariant() {
        val e = M3uParser.parse("#EXTINF:-1,X\n#EXTVLCOPT:http-referer=https://r.example\nhttps://x/1.m3u8").single()
        assertEquals("https://r.example", e.referrer)
    }

    @Test fun kodiPipeHeaders() {
        val e = M3uParser.parse("#EXTINF:-1,X\nhttps://x.example/1.m3u8|User-Agent=VLC%2F3.0&Referer=https://r.example/").single()
        assertEquals("https://x.example/1.m3u8", e.url)
        assertEquals("VLC/3.0", e.userAgent)
        assertEquals("https://r.example/", e.referrer)
    }

    @Test fun relativeUrlsResolvedAgainstBase() {
        val text = "#EXTINF:-1 tvg-logo=\"logos/a.png\",A\nstreams/a.m3u8\n#EXTINF:-1,B\n/abs/b.m3u8\n#EXTINF:-1,C\n//cdn.example/c.m3u8"
        val list = M3uParser.parse(text, "https://host.example/lists/tr.m3u")
        assertEquals("https://host.example/lists/streams/a.m3u8", list[0].url)
        assertEquals("https://host.example/lists/logos/a.png", list[0].logo)
        assertEquals("https://host.example/abs/b.m3u8", list[1].url)
        assertEquals("https://cdn.example/c.m3u8", list[2].url)
    }

    @Test fun relativeWithoutBaseIsDropped() {
        assertTrue(M3uParser.parse("#EXTINF:-1,A\nstreams/a.m3u8").isEmpty())
    }

    @Test fun unsupportedSchemesDropped() {
        val text = "#EXTINF:-1,R\nrtmp://r.example/live\n#EXTINF:-1,U\nudp://@239.0.0.1:1234\n#EXTINF:-1,H\nhttp://ok.example/h.m3u8"
        val list = M3uParser.parse(text)
        assertEquals(listOf("H"), list.map { it.rawName })
    }

    @Test fun extGrpUsedWhenNoGroupTitle() {
        val e = M3uParser.parse("#EXTINF:-1,X\n#EXTGRP:Haber\nhttps://x/1.m3u8").single()
        assertEquals(listOf("Haber"), e.groups)
    }

    @Test fun plainUrlWithoutExtinfGetsNameFromPath() {
        val e = M3uParser.parse("#EXTM3U\nhttps://x.example/live/kanal33.m3u8?token=1").single()
        assertEquals("kanal33", e.rawName)
    }

    @Test fun unterminatedQuoteDoesNotCrash() {
        val e = M3uParser.parse("#EXTINF:-1 tvg-logo=\"https://broken,Oops\nhttps://x/1.m3u8").single()
        assertEquals("https://x/1.m3u8", e.url)
    }

    @Test fun extinfWithoutUrlIsDiscarded() {
        val list = M3uParser.parse("#EXTINF:-1,Yetim\n#EXTINF:-1,Asıl\nhttps://x/1.m3u8")
        assertEquals(listOf("Asıl"), list.map { it.rawName })
    }

    @Test fun durationWithDecimalsAndNoAttributes() {
        val (attrs, title) = M3uParser.parseExtInfAttributes("#EXTINF:123.5,Başlık")
        assertTrue(attrs.isEmpty())
        assertEquals("Başlık", title)
    }
}
