package com.bivaydi.premium.feature.media.vod

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VodEnrichTest {
    private val cfg = VodSourceConfig("archive", VodSourceType.INTERNET_ARCHIVE, "Archive")

    private fun doc(id: String, lic: String = "http://creativecommons.org/publicdomain/mark/1.0/") =
        """{"identifier":"$id","title":"T $id","year":"1925","licenseurl":"$lic"}"""

    private fun search(vararg docs: String) = """{"response":{"docs":[${docs.joinToString(",")}]}}"""

    @Test fun shelvesMergeAndAddGenres() = runBlocking {
        val shelves = listOf(
            InternetArchiveProvider.ArchiveShelf("collection:(silent_films)", 5, listOf(VodGenre.KLASIK)),
            InternetArchiveProvider.ArchiveShelf("collection:(classic_cartoons)", 5, listOf(VodGenre.ANIMASYON)),
            InternetArchiveProvider.ArchiveShelf("collection:(broken)", 5, listOf(VodGenre.KORKU)),
        )
        val http = HttpFetcher { url, _ ->
            when {
                "broken" in url -> throw HttpStatusException(500, url)
                "silent_films" in url -> search(doc("a"), doc("b"))
                "classic_cartoons" in url -> search(doc("b"), doc("c"), doc("x", "http://example.com/rights"))
                else -> search(doc("a"))
            }
        }
        val items = InternetArchiveProvider(cfg, http, rows = 5, shelves = shelves).catalog()
        assertEquals(listOf("archive:a", "archive:b", "archive:c"), items.map { it.id })
        val b = items.first { it.id == "archive:b" }
        assertTrue(VodGenre.KLASIK in b.genres && VodGenre.ANIMASYON in b.genres)
    }

    @Test(expected = HttpStatusException::class)
    fun allShelvesDownFails() {
        runBlocking {
            InternetArchiveProvider(cfg, { u, _ -> throw HttpStatusException(503, u) }, shelves = emptyList()).catalog()
        }
    }

    @Test fun curatedQueryOnlyItemsGetPosterOrAreDropped() = runBlocking {
        val json = """{"version":1,"items":[
          {"id":"found","title":"Found","kind":"movie","license":"PD","overview":"o","archive":{"query":"title:(found)"}},
          {"id":"missing","title":"Missing","kind":"movie","license":"PD","overview":"o","archive":{"query":"title:(missing)"}},
          {"id":"direct","title":"Direct","kind":"movie","license":"PD","overview":"o","poster":"https://p/x.jpg","streams":[{"url":"https://v/x.mp4"}]}
        ]}"""
        val http = HttpFetcher { url, _ -> if ("found" in url) search(doc("found-id")) else search() }
        val archive = InternetArchiveProvider(cfg, http, shelves = emptyList())
        val items = CuratedProvider(VodSourceConfig("curated", VodSourceType.CURATED, "C"), { json }, archive).catalog()
        assertEquals(listOf("curated:found", "curated:direct"), items.map { it.id })
        assertEquals("https://archive.org/services/img/found-id", items[0].posterUrl)
        assertEquals("found-id", items[0].archive?.identifier)
    }

    @Test fun freePlatformsAreHttpsAndUnique() {
        assertTrue(FreePlatforms.ALL.size >= 6)
        assertEquals(FreePlatforms.ALL.size, FreePlatforms.ALL.map { it.url }.toSet().size)
        assertTrue(FreePlatforms.ALL.all { it.url.startsWith("https://") })
    }
}
