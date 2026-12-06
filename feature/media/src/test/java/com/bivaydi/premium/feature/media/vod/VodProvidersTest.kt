package com.bivaydi.premium.feature.media.vod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VodProvidersTest {

    // ---------------- VodJson ----------------

    private val catalogJson = """
        {"version":1,"items":[
          {"id":"sintel","title":"Sintel","year":2010,"runtime":15,"rating":7.5,"genres":["Animasyon","Fantasy"],
           "poster":"https://p/s.jpg","license":"CC BY 3.0","credit":"© Blender","featured":2,"added":"2024-05-01",
           "streams":[{"url":"https://a/s.mp4","label":"MP4"},"https://b/s.m3u8",{"url":"ftp://x/bad"}],
           "subtitles":[{"url":"https://a/s_tr.srt","lang":"tr","label":"Türkçe"}],"intro":{"start":0,"end":42}},
          {"title":"Dizi","kind":"series","seasons":[
             {"number":2,"episodes":[{"number":2,"title":"B"},{"number":1,"title":"A","streams":["https://e/1.mp4"]}]},
             {"number":1,"episodes":[{"number":1,"title":"Pilot","archive":{"id":"x1"}}]}]},
          {"broken":true},
          {"title":"Sintel","id":"sintel"}
        ]}
    """.trimIndent()

    @Test fun parsesCatalogSchema() {
        val items = VodJson.parseCatalog(catalogJson, "src")
        assertEquals(2, items.size) // bozuk öğe ve tekrar kimlik atlanır
        val s = items[0]
        assertEquals("src:sintel", s.id)
        assertEquals(listOf(VodGenre.ANIMASYON, VodGenre.FANTASTIK), s.genres)
        assertEquals(2, s.streams.size) // ftp atlanır, düz dize kabul
        assertEquals("tr", s.subtitles.single().language)
        assertEquals(IntroRange(0, 42_000), s.intro)
        assertEquals(VodJson.parseIsoDate("2024-05-01"), s.addedAt)
        assertTrue(s.addedAt > 0)
        val d = items[1]
        assertEquals(VodKind.SERIES, d.kind)
        assertEquals(listOf(1, 2), d.seasons.map { it.number })
        assertEquals(listOf("A", "B"), d.seasons[1].episodes.map { it.title })
        assertEquals("x1", d.seasons[0].episodes[0].archive?.identifier)
    }

    @Test fun encodeDecodeRoundTrip() {
        val items = VodJson.parseCatalog(catalogJson, "src")
        assertEquals(items, VodJson.parseCatalog(VodJson.encodeCatalog(items), "src"))
    }

    @Test fun curatedAssetIsValidAndLegal() {
        val f = listOf("src/main/assets/vod/curated.json", "feature/media/src/main/assets/vod/curated.json").map(::File).first { it.isFile }
        val items = VodJson.parseCatalog(f.readText(), "curated")
        assertTrue(items.size >= 15)
        assertEquals(items.size, items.map { it.id }.toSet().size)
        for (i in items) {
            assertNotNull("lisans: ${i.title}", i.license)
            assertNotNull("özet: ${i.title}", i.overview)
            val playable = i.streams.isNotEmpty() || i.archive != null ||
                i.seasons.flatMap { it.episodes }.all { it.streams.isNotEmpty() || it.archive != null }
            assertTrue("adres: ${i.title}", playable)
        }
        assertTrue(items.any { it.kind == VodKind.SERIES })
    }

    // ---------------- Internet Archive ----------------

    @Test fun archiveSearchKeepsOnlyOpenLicenses() {
        val json = """{"response":{"numFound":3,"docs":[
          {"identifier":"notld","title":"Night of the Living Dead","year":"1968","licenseurl":"http://creativecommons.org/publicdomain/mark/1.0/",
           "subject":["Horror","zombies"],"downloads":12345,"description":"<p>Classic &amp; scary</p>","runtime":"1:36:00","addeddate":"2008-01-02T10:00:00Z"},
          {"identifier":"x","title":"Lisanssız","year":"2001"},
          {"identifier":"cc","title":["CC Film"],"date":"2011-05-05","licenseurl":"https://creativecommons.org/licenses/by-nc-sa/3.0/"}
        ]}}"""
        val items = InternetArchiveProvider.parseSearch(json, "archive")
        assertEquals(listOf("archive:notld", "archive:cc"), items.map { it.id })
        val n = items[0]
        assertEquals(1968, n.year)
        assertEquals(96, n.runtimeMin)
        assertEquals("Classic & scary", n.overview)
        assertTrue(VodGenre.KORKU in n.genres && VodGenre.KLASIK in n.genres)
        assertEquals("Kamu malı (Public Domain)", n.license)
        assertEquals(12345L, n.popularity)
        assertEquals("CC BY-NC-SA 3.0", items[1].license)
        assertEquals(2011, items[1].year)
    }

    @Test fun archiveMetadataPrefersH264Mp4() {
        val json = """{"metadata":{"licenseurl":"http://creativecommons.org/publicdomain/mark/1.0/"},"files":[
          {"name":"film.ogv","format":"Ogg Video","size":"900"},
          {"name":"film_512kb.mp4","format":"512Kb MPEG4","size":"100"},
          {"name":"film.mp4","format":"h.264","size":"500","height":"480"},
          {"name":"film trailer.mp4","format":"h.264","size":"50"},
          {"name":"sub/film_en.srt","format":"SubRip"}
        ]}"""
        val f = InternetArchiveProvider.parseMetadata(json, "film-id")
        assertEquals(listOf("https://archive.org/download/film-id/film.mp4", "https://archive.org/download/film-id/film_512kb.mp4"), f.streams.map { it.url })
        assertEquals("MP4 · 480p", f.streams[0].label)
        assertEquals("https://archive.org/download/film-id/sub/film_en.srt", f.subtitles.single().url)
        assertEquals("en", f.subtitles.single().language)
        assertTrue(f.licensed)
        val restricted = InternetArchiveProvider.parseMetadata("""{"metadata":{"licenseurl":"http://example.com/all-rights"},"files":[]}""", "y")
        assertFalse(restricted.licensed)
    }

    @Test fun archiveHelpers() {
        assertEquals("CC0 · Kamu malı", InternetArchiveProvider.licenseLabel("https://creativecommons.org/publicdomain/zero/1.0/"))
        assertEquals("CC BY 4.0", InternetArchiveProvider.licenseLabel("https://creativecommons.org/licenses/by/4.0/"))
        assertNull(InternetArchiveProvider.licenseLabel(null))
        assertEquals(96, InternetArchiveProvider.parseRuntime("96 min"))
        assertEquals(96, InternetArchiveProvider.parseRuntime("1:36"))
        assertEquals(8, InternetArchiveProvider.parseRuntime("7:45"))
        assertNull(InternetArchiveProvider.parseRuntime("bilinmiyor"))
        assertTrue(InternetArchiveProvider.searchUrl("a b", 5).contains("q=a+b"))
        assertEquals("https://archive.org/download/id/a%20b.mp4", InternetArchiveProvider.downloadUrl("id", "a b.mp4"))
    }

    // ---------------- Jellyfin ----------------

    @Test fun jellyfinItemsSeasonsEpisodes() {
        val items = JellyfinProvider.parseItems(
            """{"Items":[
              {"Id":"abc","Name":"Film","Type":"Movie","ProductionYear":2001,"Overview":"O","Genres":["Science Fiction"],
               "CommunityRating":7.1,"RunTimeTicks":54000000000,"DateCreated":"2024-01-02T03:04:05.0000000Z",
               "People":[{"Name":"A","Type":"Actor"},{"Name":"D","Type":"Director"}],"ImageTags":{"Primary":"t1"},"BackdropImageTags":["b1"]},
              {"Id":"ser","Name":"Dizi","Type":"Series"},
              {"Id":"x","Name":"Klasör","Type":"Folder"}
            ]}""",
            "jf", "http://h:8096",
        )
        assertEquals(listOf("jf:abc", "jf:ser"), items.map { it.id })
        val f = items[0]
        assertEquals(90, f.runtimeMin)
        assertEquals(listOf("A"), f.cast)
        assertEquals(listOf(VodGenre.BILIM_KURGU), f.genres)
        assertEquals("http://h:8096/Items/abc/Images/Primary?quality=85&maxHeight=600&tag=t1", f.posterUrl)
        assertEquals("http://h:8096/Items/abc/Images/Backdrop/0?quality=85&maxWidth=1280&tag=b1", f.backdropUrl)
        assertTrue(f.addedAt > 0)
        assertEquals(VodKind.SERIES, items[1].kind)

        val seasons = JellyfinProvider.parseSeasons("""{"Items":[{"Id":"s2","Name":"Season 2","IndexNumber":2},{"Id":"s1","Name":"Season 1","IndexNumber":1}]}""")
        assertEquals(listOf("s1", "s2"), seasons.map { it.id })
        val eps = JellyfinProvider.parseEpisodes(
            """{"Items":[{"Id":"e2","Name":"İki","IndexNumber":2,"ParentIndexNumber":1},{"Id":"e1","Name":"Bir","IndexNumber":1,"ParentIndexNumber":1,"RunTimeTicks":27000000000}]}""",
            "jf", "http://h", 1,
        )
        assertEquals(listOf("jf:e1", "jf:e2"), eps.map { it.id })
        assertEquals(45, eps[0].runtimeMin)
    }

    @Test fun jellyfinUsersStreamsIntro() {
        val users = """[{"Name":"Gizli","Id":"h","Policy":{"IsHidden":true}},{"Name":"Yasak","Id":"d","Policy":{"IsDisabled":true}},{"Name":"Yasir","Id":"y","Policy":{}}]"""
        assertEquals("y", JellyfinProvider.pickUser(users, "yasir"))
        assertEquals("y", JellyfinProvider.pickUser(users, ""))
        val s = JellyfinProvider.streamsFor("http://h", "id1", "k")
        assertEquals("http://h/Videos/id1/stream?static=true&api_key=k", s[0].url)
        assertEquals("hls", VodFormats.streamFormat(s[1]))
        assertEquals(IntroRange(1_000, 61_000), JellyfinProvider.parseMediaSegments("""{"Items":[{"Type":"Outro","StartTicks":1},{"Type":"Intro","StartTicks":10000000,"EndTicks":610000000}]}"""))
        assertEquals(IntroRange(12_500, 74_000), JellyfinProvider.parseIntroSkipper("""{"Valid":true,"IntroStart":12.5,"IntroEnd":74.0}"""))
        assertNull(JellyfinProvider.parseIntroSkipper("""{"Valid":false,"IntroStart":1,"IntroEnd":2}"""))
        val subs = JellyfinProvider.parseExternalSubtitles(
            """{"MediaSources":[{"Id":"ms","MediaStreams":[{"Type":"Subtitle","Index":3,"IsExternal":true,"Language":"tur","DisplayTitle":"Türkçe"},{"Type":"Subtitle","Index":4,"IsExternal":false}]}]}""",
            "http://h", "id1", "k",
        )
        assertEquals("http://h/Videos/id1/ms/Subtitles/3/0/Stream.vtt?api_key=k", subs.single().url)
    }

    // ---------------- Plex ----------------

    @Test fun plexParsing() {
        assertEquals(listOf("1" to "movie", "2" to "show", "3" to "artist"),
            PlexProvider.parseSections("""{"MediaContainer":{"Directory":[{"key":"1","type":"movie"},{"key":"2","type":"show"},{"key":"3","type":"artist"}]}}"""))
        val items = PlexProvider.parseMetadataList(
            """{"MediaContainer":{"Metadata":[
              {"ratingKey":"10","type":"movie","title":"Film","year":1999,"summary":"S","audienceRating":8.1,"duration":5400000,
               "thumb":"/library/metadata/10/thumb/1","art":"/a","addedAt":1700000000,"Genre":[{"tag":"Comedy"}],"Role":[{"tag":"X"}]},
              {"ratingKey":"20","type":"show","title":"Dizi"},{"ratingKey":"30","type":"clip","title":"Klip"}]}}""",
            "plex", "http://p:32400", "tok",
        )
        assertEquals(listOf("plex:10", "plex:20"), items.map { it.id })
        assertEquals(90, items[0].runtimeMin)
        assertEquals(1_700_000_000_000L, items[0].addedAt)
        assertEquals(listOf(VodGenre.KOMEDI), items[0].genres)
        assertTrue(items[0].posterUrl!!.startsWith("http://p:32400/photo/:/transcode?width=400&height=600"))
        val part = PlexProvider.parsePart(
            """{"MediaContainer":{"Metadata":[{"Media":[{"Part":[{"key":"/library/parts/5/1/file.mkv","container":"mkv",
               "Stream":[{"streamType":3,"key":"/library/streams/9","languageCode":"tur","codec":"srt"},{"streamType":2}]}]}]}]}}""",
        )!!
        assertEquals("/library/parts/5/1/file.mkv", part.key)
        assertEquals("/library/streams/9", part.subtitles.single().url)
        assertEquals("http://p/x?X-Plex-Token=t", PlexProvider.withToken("http://p/x", "t"))
        val eps = PlexProvider.parseEpisodes(
            """{"MediaContainer":{"Metadata":[{"ratingKey":"e2","type":"episode","index":2,"parentIndex":1,"title":"İki"},{"ratingKey":"e1","type":"episode","index":1,"parentIndex":1,"title":"Bir"}]}}""",
            "plex", "http://p", "t", 1,
        )
        assertEquals(listOf("plex:e1", "plex:e2"), eps.map { it.id })
    }

    // ---------------- M3U / JSON liste ----------------

    @Test fun playlistGroupsEpisodesIntoSeries() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-logo="https://l/a.jpg" group-title="Belgesel",Doğa Yolculuğu (2019)
            https://v/doga.mp4
            #EXTINF:-1 group-title="Komedi",Benim Dizim S01E02 Kayıp Anahtar
            https://v/s1e2.mp4
            #EXTINF:-1 group-title="Komedi",Benim Dizim S01E01
            https://v/s1e1.mp4
            #EXTINF:-1 group-title="Komedi",Benim Dizim S02E01
            https://v/s2e1.mp4
            #EXTINF:-1 group-title="Komedi",Benim Dizim S01E01
            https://yedek/s1e1.mp4
        """.trimIndent()
        val items = PlaylistProvider.parse(m3u, "https://v/list.m3u", "pl")
        assertEquals(2, items.size)
        val movie = items.first { it.kind == VodKind.MOVIE }
        assertEquals("Doğa Yolculuğu", movie.title)
        assertEquals(2019, movie.year)
        assertEquals(listOf(VodGenre.BELGESEL), movie.genres)
        val series = items.first { it.kind == VodKind.SERIES }
        assertEquals("Benim Dizim", series.title)
        assertEquals(listOf(1, 2), series.seasons.map { it.number })
        val s1 = series.seasons[0].episodes
        assertEquals(listOf(1, 2), s1.map { it.number })
        assertEquals(2, s1[0].streams.size) // yedek adres
        assertEquals("Kayıp Anahtar", s1[1].title)
        // JSON da kabul edilir
        assertEquals(1, PlaylistProvider.parse("""[{"title":"X","streams":["https://x/x.mp4"]}]""", null, "pl").size)
    }

    // ---------------- TMDB ----------------

    @Test fun tmdbSearchMatchesTitleAndYear() {
        val json = """{"results":[
          {"id":1,"title":"Night of the Living Dead","release_date":"1990-10-19","poster_path":"/r.jpg"},
          {"id":2,"title":"Yaşayan Ölülerin Gecesi","original_title":"Night of the Living Dead","release_date":"1968-10-04",
           "poster_path":"/p.jpg","backdrop_path":"/b.jpg","overview":"Türkçe özet","vote_average":7.5,"vote_count":3000,"genre_ids":[27,53]}
        ]}"""
        val m = TmdbClient.parseSearch(json, listOf("Night of the Living Dead"), 1968, VodKind.MOVIE)!!
        assertEquals(2, m.id)
        assertEquals("https://image.tmdb.org/t/p/w500/p.jpg", m.posterUrl)
        assertEquals("https://image.tmdb.org/t/p/w1280/b.jpg", m.backdropUrl)
        assertEquals(listOf(VodGenre.KORKU, VodGenre.GERILIM), m.genres)
        assertNull(TmdbClient.parseSearch(json, listOf("Başka Film"), 1968, VodKind.MOVIE))
        val t = TmdbClient.parseTrending("""{"results":[{"media_type":"movie","title":"A","release_date":"2024-01-01"},{"media_type":"person","name":"P"},{"media_type":"tv","name":"B"}]}""")
        assertEquals(listOf(VodKind.MOVIE, VodKind.SERIES), t.map { it.kind })
    }

    // ---------------- kaynak ayarları ----------------

    @Test fun sourceConfigRoundTrip() {
        val list = VodSourceConfig.DEFAULTS + VodSourceConfig("jf1", VodSourceType.JELLYFIN, "Ev", "http://h:8096", "key", "yasir", false)
        assertEquals(list, VodSourceConfig.decodeList(VodSourceConfig.encodeList(list)))
        val fromAsset = VodSourceConfig.decodeList("""{"sources":[{"type":"plex","url":"http://p:32400","token":"t"},{"type":"YOK"}]}""")
        assertEquals(VodSourceType.PLEX, fromAsset.single().type)
        assertEquals("http://p:32400", normalizeServer("p:32400/"))
    }
}
