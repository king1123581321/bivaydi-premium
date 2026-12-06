package com.bivaydi.premium.feature.media.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvSourcesTest {

    /** Free-TV/IPTV biçiminde örnek (group-title = ülke; Ⓖ bölge engelli, Ⓨ YouTube). */
    private val freeTv = """
        #EXTM3U
        #EXTINF:-1 tvg-name="TRT 1" tvg-logo="https://i.imgur.com/trt1.png" tvg-id="TRT1.tr" group-title="Turkey",TRT 1
        https://tv-trt1.medya.trt.com.tr/master.m3u8
        #EXTINF:-1 tvg-name="ATV Ⓖ" tvg-id="atv.tr" group-title="Turkey",ATV Ⓖ
        https://trkvz-live.ercdn.net/atvhd/atvhd.m3u8
        #EXTINF:-1 tvg-name="Kanal D Ⓨ" group-title="Turkey",Kanal D Ⓨ
        https://www.youtube.com/watch?v=abc
        #EXTINF:-1 tvg-name="TV 8" group-title="Turkey",TV 8
        https://tv8.daioncdn.net/tv8/tv8.m3u8
        #EXTINF:-1 tvg-name="Kanal Yerel" group-title="Turkey",Kanal Yerel
        https://yerel.example/live.m3u8
        #EXTINF:-1 tvg-name="DW English" group-title="Germany",DW English
        https://dwamdstream102.akamaized.net/hls/live/2015525/dwstream102/index.m3u8
        #EXTINF:-1 tvg-name="DW Español" group-title="Germany",DW Español
        https://dwamdstream104.akamaized.net/hls/live/2015530/dwstream104/index.m3u8
        #EXTINF:-1 tvg-name="Das Erste" group-title="Germany",Das Erste
        https://daserste.example/master.m3u8
        #EXTINF:-1 tvg-name="France 24 English" group-title="France",France 24 English
        https://f24.example/en.m3u8
        #EXTINF:-1 tvg-name="France 24 Français" group-title="France",France 24 Français
        https://f24.example/fr.m3u8
        #EXTINF:-1 tvg-name="Al Jazeera English" group-title="Qatar",Al Jazeera English
        https://aje.example/live.m3u8
        #EXTINF:-1 tvg-name="Rai 1" group-title="Italy",Rai 1
        https://rai.example/1.m3u8
        #EXTINF:-1 tvg-name="Sky News" group-title="United Kingdom",Sky News
        https://skynews.example/live.m3u8
    """.trimIndent()

    /** iptv-org tr.m3u biçiminde örnek. */
    private val iptvOrgTr = """
        #EXTM3U
        #EXTINF:-1 tvg-id="TRT1.tr@SD" tvg-logo="https://x/trt1.png" group-title="General",TRT 1 (1080p)
        http://tv-trt1.medya.trt.com.tr/master.m3u8
        #EXTINF:-1 tvg-id="TV8.tr@SD" group-title="Entertainment",TV8 (720p)
        https://tv8-old.example/tv8.m3u8
        #EXTINF:-1 tvg-id="ATV.tr@SD" group-title="General",ATV (1080p) [Not 24/7]
        https://atv-alt.example/atv.m3u8
    """.trimIndent()

    private fun freeTvEntries() =
        M3uParser.parse(freeTv, IptvSources.FREE_TV).filter(IptvSources::freeTvFilter).map(IptvSources::freeTvTransform)

    @Test fun freeTvFilterKeepsTurkeyAndEnglishNewsOnly() {
        val names = freeTvEntries().map { IptvCatalog.displayName(it.rawName) }
        assertEquals(
            listOf("TRT 1", "ATV", "TV 8", "Kanal Yerel", "DW English", "France 24 English", "Al Jazeera English", "Sky News"),
            names,
        )
    }

    @Test fun freeTvTransformMapsCountryGeoAndGroups() {
        val e = freeTvEntries()
        val atv = e.first { it.url.contains("atvhd") }
        assertTrue(atv.rawName.contains("[Geo-blocked]"))
        assertFalse(atv.rawName.contains('Ⓖ'))
        assertEquals("tr", atv.country)
        assertTrue(atv.groups.isEmpty())
        val dw = e.first { it.rawName.startsWith("DW") }
        assertEquals("de", dw.country)
        assertEquals(listOf("News"), dw.groups)
    }

    @Test fun mergeWithFreeTvDedupesAndCategorizes() {
        val entries = M3uParser.parse(iptvOrgTr, IptvSources.TR_COUNTRY) + freeTvEntries()
        val merged = IptvCatalog.merge(entries) { if (it.url.contains("old") || it.url.contains("alt") || it.url.startsWith("http://tv-trt1")) "tr" else null }
        val byId = merged.associateBy { it.id }

        // http ↔ https aynı adres tek kalır (ilk görülen tutulur)
        val trt1 = byId.getValue("trt 1")
        assertEquals(listOf("http://tv-trt1.medya.trt.com.tr/master.m3u8"), trt1.streams.map { it.url })
        assertEquals(IptvCategory.ULUSAL, trt1.category)

        // "TV8" (iptv-org) ve "TV 8" (Free-TV) aynı kanal; yeni adres yedek olur
        val tv8 = byId.getValue("tv8")
        assertEquals(listOf("https://tv8-old.example/tv8.m3u8", "https://tv8.daioncdn.net/tv8/tv8.m3u8"), tv8.streams.map { it.url })

        // Bölge engelli Free-TV adresi, 24/7 olmayanın da arkasına
        val atv = byId.getValue("atv")
        assertEquals(listOf("https://atv-alt.example/atv.m3u8", "https://trkvz-live.ercdn.net/atvhd/atvhd.m3u8"), atv.streams.map { it.url })
        assertTrue(atv.streams.last().geoBlocked)

        // YouTube adresi listeye girmez
        assertTrue(merged.none { s -> s.streams.any { "youtube" in it.url } })

        assertEquals(IptvCategory.YEREL, byId.getValue("kanal yerel").category)
        assertEquals(IptvCategory.HABER, byId.getValue("dw english").category)
        assertEquals(IptvCategory.HABER, byId.getValue("al jazeera english").category)
        assertNotNull(byId["sky news"])
    }

    @Test fun unplayableUrls() {
        assertTrue(IptvCatalog.isUnplayableUrl("https://www.youtube.com/watch?v=x"))
        assertTrue(IptvCatalog.isUnplayableUrl("https://youtu.be/x"))
        assertTrue(IptvCatalog.isUnplayableUrl("https://www.twitch.tv/kanal"))
        assertTrue(IptvCatalog.isUnplayableUrl("https://cdn.example/live/manifest.mpd?x=1"))
        assertFalse(IptvCatalog.isUnplayableUrl("https://cdn.example/live/master.m3u8"))
        assertFalse(IptvCatalog.isUnplayableUrl("https://notyoutube.example/live.m3u8"))
    }

    @Test fun urlKeyIgnoresSchemeHostCaseAndTrailingSlash() {
        assertEquals(IptvCatalog.urlKey("http://CDN.Example/a/b.m3u8"), IptvCatalog.urlKey("https://cdn.example/a/b.m3u8"))
        assertEquals(IptvCatalog.urlKey("https://cdn.example/a/"), IptvCatalog.urlKey("https://cdn.example/a"))
        assertFalse(IptvCatalog.urlKey("https://cdn.example/A.m3u8") == IptvCatalog.urlKey("https://cdn.example/a.m3u8"))
    }

    @Test fun keyAliasesMergeSpellingVariants() {
        assertEquals("tv8", IptvCatalog.key("TV 8 HD"))
        assertEquals("trt 1", IptvCatalog.key("TRT1"))
        assertEquals("haberturk", IptvCatalog.key("Haber Türk"))
        assertEquals("now", IptvCatalog.key("NOW TV"))
        assertEquals("trt 1", IptvCatalog.key("TRT 1 Ⓢ"))
    }

    @Test fun defaultSourcesIncludeFreeTvAfterPrimary() {
        val urls = IptvSources.DEFAULT.map { it.url }
        assertEquals(IptvSources.TR_COUNTRY, urls.first())
        assertTrue(IptvSources.DEFAULT.first().required)
        assertTrue(IptvSources.FREE_TV in urls)
        assertFalse(IptvSources.DEFAULT.first { it.url == IptvSources.FREE_TV }.required)
    }
}
