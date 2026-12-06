package com.bivaydi.premium.feature.media.vod

import com.bivaydi.premium.feature.media.player.TrackLabels
import com.bivaydi.premium.feature.media.player.TrackOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VodLogicTest {

    // ---------------- izleme defteri ----------------

    @Test fun resumeRules() {
        var b = ResumeBook()
        b = b.update("m1", "m1", null, 5_000, 100_000, 1)
        assertEquals(0L, b.positionFor("m1")) // < 10 sn → baştan
        assertNull(b.progressOf("m1"))
        b = b.update("m1", "m1", null, 40_000, 100_000, 2)
        assertEquals(40_000L, b.positionFor("m1"))
        assertEquals(0.4f, b.progressOf("m1")!!, 0.001f)
        b = b.update("m1", "m1", null, 96_000, 100_000, 3) // > %95 → izlendi
        assertTrue(b.isWatched("m1"))
        assertEquals(0L, b.positionFor("m1"))
        assertTrue(b.continueWatching().isEmpty())
        // Yeniden izlerken baştan başlayınca izlendi işareti kalır; ilerleyince yarım sayılır
        b = b.update("m1", "m1", null, 2_000, 100_000, 4)
        assertTrue(b.isWatched("m1"))
        b = b.update("m1", "m1", null, 30_000, 100_000, 5)
        assertFalse(b.isWatched("m1"))
    }

    @Test fun continueWatchingPerItemNewestFirst() {
        var b = ResumeBook()
        b = b.update("s:e1", "s", "s:e1", 20_000, 60_000, 10)
        b = b.update("s:e2", "s", "s:e2", 30_000, 60_000, 20)
        b = b.update("m", "m", null, 50_000, 600_000, 15)
        val c = b.continueWatching()
        assertEquals(listOf("s:e2", "m"), c.map { it.key })
    }

    @Test fun resumeEncodeDecode() {
        var b = ResumeBook()
        b = b.update("a", "a", null, 20_000, 60_000, 10)
        b = b.setWatched("s:e1", "s", "s:e1", true, 11)
        assertEquals(b, ResumeBook.decode(b.encode()))
        assertEquals(ResumeBook(), ResumeBook.decode("{bozuk"))
    }

    // ---------------- bölüm sırası ----------------

    private fun ep(s: Int, n: Int) = VodEpisode("x:s${s}e$n", s, n, "B$n")
    private val seasons = listOf(
        VodSeason("2", 2, "2. Sezon", listOf(ep(2, 1))),
        VodSeason("1", 1, "1. Sezon", listOf(ep(1, 2), ep(1, 1))),
    )

    @Test fun nextEpisodeCrossesSeasons() {
        assertEquals("x:s1e2", EpisodeNavigator.next(seasons, "x:s1e1")?.id)
        assertEquals("x:s2e1", EpisodeNavigator.next(seasons, "x:s1e2")?.id)
        assertNull(EpisodeNavigator.next(seasons, "x:s2e1"))
        assertNull(EpisodeNavigator.next(seasons, "yok"))
    }

    @Test fun resumeTarget() {
        assertEquals("x:s1e1", EpisodeNavigator.resumeTarget(seasons, ResumeBook())?.id)
        val inProgress = ResumeBook().update("x:s1e2", "x", "x:s1e2", 30_000, 600_000, 5)
        assertEquals("x:s1e2", EpisodeNavigator.resumeTarget(seasons, inProgress)?.id)
        val finished = ResumeBook().setWatched("x:s1e1", "x", "x:s1e1", true, 5)
        assertEquals("x:s1e2", EpisodeNavigator.resumeTarget(seasons, finished)?.id)
        assertNull(EpisodeNavigator.resumeTarget(emptyList(), ResumeBook()))
    }

    // ---------------- süzgeç / satırlar ----------------

    private val items = listOf(
        VodItem("c:1", "c", "Night of the Living Dead", year = 1968, rating = 7.8, genres = listOf(VodGenre.KORKU, VodGenre.KLASIK), cast = listOf("Duane Jones"), featured = 2),
        VodItem("c:2", "c", "Sintel", year = 2010, rating = 7.4, genres = listOf(VodGenre.ANIMASYON), featured = 1, addedAt = 3),
        VodItem("c:3", "c", "Şeker Dizi", kind = VodKind.SERIES, year = 2021, genres = listOf(VodGenre.KOMEDI), addedAt = 5),
        VodItem("a:9", "a", "The Night of the Living Dead", year = 1968, posterUrl = "p", addedAt = 4),
    )

    @Test fun filters() {
        assertEquals(listOf("c:1", "a:9"), VodFilter(query = "living 1968").apply(items).map { it.id })
        assertEquals(listOf("c:3"), VodFilter(query = "seker").apply(items).map { it.id }) // Türkçe katlama
        assertEquals(listOf("c:1"), VodFilter(query = "duane").apply(items).map { it.id }) // oyuncu
        assertEquals(listOf("c:1"), VodFilter(genre = VodGenre.KORKU).apply(items).map { it.id })
        assertEquals(listOf("c:2"), VodFilter(years = YearRange.Y2010).apply(items).map { it.id })
        assertEquals(listOf("c:3"), VodFilter(years = YearRange.Y2020).apply(items).map { it.id })
        assertEquals(listOf("c:1"), VodFilter(minRating = 7.5).apply(items).map { it.id })
        assertEquals(listOf("c:3"), VodFilter(kind = VodKind.SERIES).apply(items).map { it.id })
        assertFalse(VodFilter().active)
    }

    @Test fun dedupeAndAlternates() {
        val d = VodRows.dedupe(items)
        assertEquals(3, d.size)
        val notld = d.first { it.id == "c:1" }
        assertEquals("p", notld.posterUrl) // eksik alan diğer kaynaktan
        assertEquals(listOf("a:9"), VodRows.alternatesOf(items[0], items).map { it.id })
    }

    @Test fun rowsOrder() {
        val book = ResumeBook().update("c:2", "c:2", null, 60_000, 600_000, 9)
        val rows = VodRows.build(VodRows.dedupe(items), book)
        assertEquals("continue", rows.first().id)
        assertEquals(listOf("c:2"), rows.first().items.map { it.id })
        val featured = rows.first { it.id == "featured" }
        assertEquals(listOf("c:2", "c:1"), featured.items.map { it.id })
        assertTrue(rows.any { it.id == "recent" })
        assertTrue(rows.any { it.id == "series" })
        assertTrue(rows.none { it.id.startsWith("genre:") }) // < 3 öğeli tür satırı yok
        assertEquals(listOf("a:9"), VodRows.hero(items).map { it.id }) // yalnız görseli olanlar
    }

    // ---------------- türler / metin ----------------

    @Test fun genres() {
        assertEquals(listOf(VodGenre.BILIM_KURGU, VodGenre.FANTASTIK), VodGenre.fromLabel("Sci-Fi & Fantasy"))
        assertEquals(listOf(VodGenre.BILIM_KURGU), VodGenre.fromLabel("Science Fiction"))
        assertEquals(listOf(VodGenre.KORKU), VodGenre.fromLabel("Horror Films"))
        assertEquals(listOf(VodGenre.SUC), VodGenre.fromLabel("Suç"))
        assertEquals(listOf(VodGenre.AKSIYON, VodGenre.MACERA), VodGenre.fromTmdbIds(listOf(10759)))
        assertTrue(VodGenre.fromLabel("melodrama").isEmpty())
    }

    @Test fun textHelpers() {
        assertEquals("night of the living dead", VodText.normTitle("The Night of the Living Dead (1968)"))
        assertTrue(VodText.sameWork("Nosferatu", 1922, "nosferatu", 1923))
        assertFalse(VodText.sameWork("Nosferatu", 1922, "Nosferatu", 1979))
        assertEquals("Satır 1\nSatır 2", VodText.stripHtml("<p>Satır 1</p><br/>Satır&nbsp;2"))
        assertEquals("hls", VodFormats.streamFormat(VodStream("https://x/a/master.m3u8?k=1")))
        assertEquals("mkv", VodFormats.streamFormat(VodStream("https://x/a.mkv")))
        assertEquals("vtt", VodFormats.subtitleFormat(VodSubtitle("https://x/a.vtt?x")))
        assertTrue(IntroRange(0, 30_000).contains(10_000))
        assertFalse(IntroRange(0, 30_000).contains(29_500))
    }

    // ---------------- iz etiketleri ----------------

    @Test fun trackLabels() {
        assertEquals("Türkçe · Dublaj · 5.1", TrackLabels.audio("tur", null, 6, dub = true, ordinal = 1))
        assertEquals("İngilizce · Orijinal", TrackLabels.audio("en", null, 2, dub = false, ordinal = 0))
        assertEquals("Yorum", TrackLabels.audio("en", "Yorum", 2, dub = false, ordinal = 2))
        assertEquals("Ses 2", TrackLabels.audio("und", null, 2, dub = false, ordinal = 1))
        assertEquals("Türkçe · Zorunlu", TrackLabels.text("tr-TR", null, forced = true))
        assertEquals("4K", TrackLabels.quality(2160))
        assertEquals("720p", TrackLabels.quality(720))
        assertEquals("12:34", TrackLabels.formatTime(754_000))
        assertEquals("1:02:03", TrackLabels.formatTime(3_723_000))
        assertEquals("1 sa 36 dk", TrackLabels.runtime(96))
        val d = TrackLabels.disambiguate(listOf(TrackOption("a", "Türkçe", false, 0, 0), TrackOption("b", "Türkçe", false, 0, 1)))
        assertEquals(listOf("Türkçe", "Türkçe (2)"), d.map { it.label })
    }
}
