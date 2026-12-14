package com.bivaydi.premium.feature.media.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicLogicTest {
    private fun t(
        id: Long, title: String, artist: String = "Sezen Aksu", album: String = "Gülümse", albumId: Long = 1,
        trackNo: Int = 0, dur: Long = 200_000, vol: String = "external_primary", rel: String = "Music/", added: Long = 0,
    ) = Track(id, "content://media/external/audio/media/$id", title, artist, album, albumId, dur, trackNo, 1991, vol, rel, "$title.mp3", "/sdcard/$rel$title.mp3", added)

    @Test fun normalizeTurkish() {
        assertEquals("sarki icin guzel", MusicLogic.normalize("Şarkı İÇİN  Güzel!"))
        assertEquals("ozgur coskun", MusicLogic.normalize("Özgür Çoşkun"))
        assertEquals("beatles", MusicLogic.sortKey("The Beatles"))
    }

    @Test fun cleanUnknown() {
        assertEquals(MusicLogic.UNKNOWN_ARTIST, MusicLogic.clean("<unknown>", MusicLogic.UNKNOWN_ARTIST))
        assertEquals("Tarkan", MusicLogic.clean(" Tarkan ", "x"))
        assertEquals("Benim Sarkim", MusicLogic.titleFromFile("Benim_Sarkim.mp3"))
    }

    @Test fun buildGroupsAlbumsArtistsFolders() {
        val lib = MusicLogic.buildLibrary(
            listOf(
                t(1, "Hadi Bakalım", trackNo = 2),
                t(2, "Gülümse", trackNo = 1),
                t(3, "Şımarık", artist = "Tarkan", album = "Ölürüm Sana", albumId = 2, vol = "1a2b-3c4d", rel = "Tarkan/"),
                t(4, "kısa", dur = 5_000), // 15 sn altı → atlanır
                t(1, "Hadi Bakalım", trackNo = 2), // yinelenen adres
            ),
        )
        assertEquals(3, lib.tracks.size)
        assertEquals(2, lib.albums.size)
        val gulumse = lib.albums.first { it.title == "Gülümse" }
        assertEquals(listOf("Gülümse", "Hadi Bakalım"), gulumse.tracks.map { it.title }) // parça numarasına göre
        assertEquals(listOf("Sezen Aksu", "Tarkan"), lib.artists.map { it.name })
        assertEquals(2, lib.folders.size)
        assertEquals("Tarkan", lib.folders.first { it.volume == "1a2b-3c4d" }.name)
    }

    @Test fun searchMatchesAllTokensAccentInsensitive() {
        val lib = MusicLogic.buildLibrary(listOf(t(1, "Şımarık", artist = "Tarkan", albumId = 2), t(2, "Gülümse"), t(3, "Kaçamak", artist = "Tarkan", albumId = 3)))
        val r = MusicLogic.search(lib, "simarik")
        assertEquals(listOf("Şımarık"), r.tracks.map { it.title })
        assertEquals(2, MusicLogic.search(lib, "tarkan").tracks.size)
        assertEquals(1, MusicLogic.search(lib, "tarkan kac").tracks.size)
        assertTrue(MusicLogic.search(lib, "   ").isEmpty)
        assertEquals(listOf("Tarkan"), MusicLogic.search(lib, "TARK").artists.map { it.name })
    }

    @Test fun recentAndFrequent() {
        var r = emptyList<String>()
        r = MusicLogic.pushRecent(r, "a"); r = MusicLogic.pushRecent(r, "b"); r = MusicLogic.pushRecent(r, "a")
        assertEquals(listOf("a", "b"), r)
        assertEquals(listOf("x", "y"), MusicLogic.pushRecent(listOf("y", "z"), "x", max = 2))
        val f = MusicLogic.frequent(mapOf("a" to 5, "b" to 5, "c" to 1, "d" to 3), mapOf("a" to 10L, "b" to 20L), 3)
        assertEquals(listOf("b", "a", "d"), f) // eşit sayıda son çalınan önce; 1 kez çalınan yok
    }

    @Test fun parseLrcWithOffsetAndMultiTags() {
        val lrc = """
            [ar:Sanatçı]
            [offset:+500]
            [00:12.50]Birinci satır
            [00:05.1][01:00.123]Tekrar
            [00:20.00]
            düz metin
        """.trimIndent()
        val lines = MusicLogic.parseLrc(lrc)
        assertEquals(listOf(4_600L, 12_000L, 19_500L, 59_623L), lines.map { it.timeMs })
        assertEquals("Tekrar", lines[0].text)
        assertEquals("♪", lines[2].text)
        assertEquals(-1, MusicLogic.activeLine(lines, 1_000))
        assertEquals(1, MusicLogic.activeLine(lines, 12_000))
        assertEquals(3, MusicLogic.activeLine(lines, 600_000))
    }

    @Test fun lrcCandidates() {
        assertEquals(listOf("/m/a.b/Parça.lrc", "/m/a.b/Parça.LRC"), MusicLogic.lrcCandidates("/m/a.b/Parça.mp3"))
        assertTrue(MusicLogic.lrcCandidates(null).isEmpty())
    }

    @Test fun dominantPrefersSaturatedHue() {
        val red = 0xFFD02020.toInt()
        val gray = 0xFF808080.toInt()
        val px = IntArray(100) { if (it < 30) red else gray }
        val c = MusicLogic.dominantColor(px)
        assertTrue((c shr 16 and 0xFF) > 0xB0 && (c shr 8 and 0xFF) < 0x40)
        // Hiç renkli piksel yoksa ortalama gri
        assertEquals(gray, MusicLogic.dominantColor(IntArray(10) { gray }))
    }

    @Test fun darkBackgroundStaysDark() {
        val (top, bottom) = MusicLogic.backgroundTones(0xFFFFE066.toInt(), dark = true)
        fun v(c: Int) = maxOf(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF)
        assertTrue(v(top) <= (0.34 * 255 + 1).toInt())
        assertTrue(v(bottom) <= (0.14 * 255 + 1).toInt())
        val (lt, _) = MusicLogic.backgroundTones(0xFF2040C0.toInt(), dark = false)
        assertTrue(v(lt) >= 240)
    }

    @Test fun resumeRoundTrip() {
        val r = MusicLogic.Resume(
            listOf(MusicLogic.SavedItem("content://1", "Başlık\u001Fx", "Sanatçı", "Albüm"), MusicLogic.SavedItem("content://2", "İki", "", "")),
            1, 42_000L, true, RepeatKind.ALL,
        )
        val d = MusicLogic.decodeResume(MusicLogic.encodeResume(r))!!
        assertEquals(2, d.items.size)
        assertEquals("Başlık x", d.items[0].title)
        assertEquals(1, d.index)
        assertEquals(42_000L, d.positionMs)
        assertTrue(d.shuffle)
        assertEquals(RepeatKind.ALL, d.repeat)
        assertNull(MusicLogic.decodeResume("bozuk"))
        assertNull(MusicLogic.decodeResume(null))
    }

    @Test fun repeatCycleAndDriveLimit() {
        assertEquals(RepeatKind.ALL, MusicLogic.nextRepeat(RepeatKind.OFF))
        assertEquals(RepeatKind.ONE, MusicLogic.nextRepeat(RepeatKind.ALL))
        assertEquals(RepeatKind.OFF, MusicLogic.nextRepeat(RepeatKind.ONE))
        assertEquals(12, MusicLogic.driveLimit(true, 500))
        assertEquals(500, MusicLogic.driveLimit(false, 500))
        assertEquals("3:05", MusicLogic.clock(185_000))
        assertEquals("1:00:00", MusicLogic.clock(3_600_000))
    }
}
