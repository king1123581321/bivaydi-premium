package com.bivaydi.premium.feature.media.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvCatalogTest {

    private fun cat(name: String, vararg groups: String, country: String? = "tr") =
        IptvCatalog.categorize(name, groups.toList(), country)

    @Test fun displayNameStripsIptvOrgTags() {
        assertEquals("TRT 1", IptvCatalog.displayName("TRT 1 (1080p)"))
        assertEquals("ATV", IptvCatalog.displayName("ATV (720p) [Geo-blocked]"))
        assertEquals("Kanal D", IptvCatalog.displayName("Kanal D [Not 24/7]"))
    }

    @Test fun keyFoldsTurkishAndDropsHd() {
        assertEquals("trt 1", IptvCatalog.key("TRT 1 HD"))
        assertEquals(IptvCatalog.key("TRT 1"), IptvCatalog.key("TRT 1 (1080p)"))
        assertEquals("haberturk", IptvCatalog.key("HABERTÜRK"))
        assertEquals("ulke tv", IptvCatalog.key("Ülke TV"))
        assertEquals("trt cocuk", IptvCatalog.key("TRT Çocuk"))
        assertEquals("izmir", IptvCatalog.fold("İZMİR"))
    }

    @Test fun countryFromTvgId() {
        assertEquals("tr", IptvCatalog.countryOf(M3uEntry("x", "u", tvgId = "TRT1.tr@SD")))
        assertEquals("us", IptvCatalog.countryOf(M3uEntry("x", "u", tvgId = "CNN.us")))
        assertEquals("tr", IptvCatalog.countryOf(M3uEntry("x", "u", tvgId = "A.de", country = "TR")))
        assertEquals(null, IptvCatalog.countryOf(M3uEntry("x", "u")))
    }

    @Test fun categoriesFromNames() {
        assertEquals(IptvCategory.HABER, cat("TRT Haber", "General"))
        assertEquals(IptvCategory.HABER, cat("Habertürk"))
        assertEquals(IptvCategory.HABER, cat("CNN Türk"))
        assertEquals(IptvCategory.HABER, cat("Euronews English", country = "int"))
        assertEquals(IptvCategory.SPOR, cat("TRT Spor", "General"))
        assertEquals(IptvCategory.SPOR, cat("beIN Sports Haber"))
        assertEquals(IptvCategory.BELGESEL, cat("TRT Belgesel"))
        assertEquals(IptvCategory.BELGESEL, cat("TGRT Belgesel"))
        assertEquals(IptvCategory.COCUK, cat("TRT Çocuk"))
        assertEquals(IptvCategory.COCUK, cat("Minika Go"))
        assertEquals(IptvCategory.MUZIK, cat("TRT Müzik"))
        assertEquals(IptvCategory.MUZIK, cat("Kral Pop TV"))
        assertEquals(IptvCategory.DINI, cat("Diyanet TV"))
        assertEquals(IptvCategory.DINI, cat("Semerkand TV"))
    }

    @Test fun categoriesFromGroups() {
        assertEquals(IptvCategory.HABER, cat("Bilinmeyen 1", "News"))
        assertEquals(IptvCategory.SPOR, cat("Bilinmeyen 2", "Sports"))
        assertEquals(IptvCategory.BELGESEL, cat("Bilinmeyen 3", "Documentary"))
        assertEquals(IptvCategory.COCUK, cat("Bilinmeyen 4", "Animation", "Kids"))
        assertEquals(IptvCategory.MUZIK, cat("Bilinmeyen 5", "Music"))
        assertEquals(IptvCategory.DINI, cat("Bilinmeyen 6", "Religious"))
    }

    @Test fun nationalLocalAndOther() {
        assertEquals(IptvCategory.ULUSAL, cat("TRT 1", "General"))
        assertEquals(IptvCategory.ULUSAL, cat("Show TV", "Entertainment"))
        assertEquals(IptvCategory.ULUSAL, cat("Kanal D"))
        assertEquals(IptvCategory.ULUSAL, cat("TV8"))
        assertEquals(IptvCategory.YEREL, cat("Kanal 33", "General"))
        assertEquals(IptvCategory.YEREL, cat("Ege TV", "Undefined"))
        assertEquals(IptvCategory.DIGER, cat("Some Foreign TV", "General", country = "de"))
        assertEquals(IptvCategory.DIGER, cat("Shopping Channel", "Shop", country = null))
    }

    @Test fun defaultCountryUsedWhenEntryHasNone() {
        assertEquals(IptvCategory.YEREL, IptvCatalog.categorize("Kanal 3", listOf("General"), null, defaultCountry = "tr"))
        assertEquals(IptvCategory.DIGER, IptvCatalog.categorize("Kanal 3", listOf("General"), null, defaultCountry = null))
    }

    @Test fun mergeSameNameIntoFallbackUrls() {
        val entries = listOf(
            M3uEntry("TRT 1 (1080p) [Geo-blocked]", "https://geo/trt1.m3u8", tvgId = "TRT1.tr", groups = listOf("General")),
            M3uEntry("TRT 1 (720p)", "https://a/trt1.m3u8", logo = "https://l/trt1.png", groups = listOf("General")),
            M3uEntry("TRT 1 HD", "https://a/trt1.m3u8"), // tekrar adres → atılır
            M3uEntry("TRT 1 [Not 24/7]", "https://b/trt1.m3u8"),
            M3uEntry("ATV", "https://atv/atv.m3u8", tvgId = "ATV.tr"),
        )
        val merged = IptvCatalog.merge(entries)
        assertEquals(2, merged.size)
        val trt = merged.first { it.id == "trt 1" }
        assertEquals("TRT 1", trt.name)
        // Normal → Not 24/7 → Geo-blocked sırası
        assertEquals(listOf("https://a/trt1.m3u8", "https://b/trt1.m3u8", "https://geo/trt1.m3u8"), trt.streams.map { it.url })
        assertTrue(trt.streams.last().geoBlocked)
        assertTrue(trt.streams[1].notAlwaysOn)
        assertEquals("https://l/trt1.png", trt.logo)
        assertEquals("tr", trt.country)
        assertEquals(IptvCategory.ULUSAL, trt.category)
    }

    @Test fun mergeKeepsHeadersPerStream() {
        val merged = IptvCatalog.merge(
            listOf(
                M3uEntry("X", "https://1/x.m3u8", userAgent = "UA1"),
                M3uEntry("X", "https://2/x.m3u8", referrer = "https://r/"),
            ),
        )
        val s = merged.single().streams
        assertEquals("UA1", s[0].userAgent)
        assertEquals("https://r/", s[1].referrer)
    }

    @Test fun sortPutsPreferredNationalFirst() {
        val list = IptvCatalog.merge(
            listOf(
                M3uEntry("Kanal 33", "https://1", groups = listOf("General")),
                M3uEntry("ATV", "https://2"),
                M3uEntry("TRT Haber", "https://3"),
                M3uEntry("TRT 1", "https://4"),
                M3uEntry("Minika Çocuk", "https://5"),
            ),
        ) { "tr" }
        val sorted = IptvCatalog.sort(list)
        assertEquals(listOf("trt 1", "atv", "trt haber"), sorted.take(3).map { it.id })
        // Kalanlar kategori sırasıyla: Çocuk (4) < Yerel (7)
        assertEquals(listOf("minika cocuk", "kanal 33"), sorted.drop(3).map { it.id })
    }

    @Test fun newsFilterKeepsTurkishAndEnglishOnly() {
        assertTrue(IptvSources.newsFilter(M3uEntry("CNN International", "u", tvgId = "CNNInternational.us")))
        assertTrue(IptvSources.newsFilter(M3uEntry("Habertürk", "u", tvgId = "Haberturk.tr")))
        assertFalse(IptvSources.newsFilter(M3uEntry("Россия 24", "u", tvgId = "Russia24.ru")))
        assertFalse(IptvSources.newsFilter(M3uEntry("France 24", "u", tvgId = "France24.fr")))
        assertFalse(IptvSources.newsFilter(M3uEntry("Bilinmeyen", "u")))
    }
}
