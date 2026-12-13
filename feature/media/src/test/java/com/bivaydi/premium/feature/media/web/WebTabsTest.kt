package com.bivaydi.premium.feature.media.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebTabsTest {
    private val home = "https://www.google.com/"

    @Test fun addSelectsNewAndStopsAtEight() {
        var s = WebTabs.initial(home)
        repeat(WebTabs.MAX_TABS - 1) { s = WebTabs.add(s, "https://a$it.com/")!! }
        assertEquals(8, s.tabs.size)
        assertEquals(s.tabs.last().id, s.selectedId)
        assertFalse(s.canAdd)
        assertNull(WebTabs.add(s, "https://x.com/"))
    }

    @Test fun closeSelectedPicksRightNeighbourThenLeft() {
        var s = WebTabs.initial(home)
        s = WebTabs.add(s, "https://b.com/")!!
        s = WebTabs.add(s, "https://c.com/")!!
        val (a, b, c) = s.tabs.map { it.id }
        s = WebTabs.select(s, b)
        s = WebTabs.close(s, b, home)
        assertEquals(c, s.selectedId)
        s = WebTabs.close(s, c, home)
        assertEquals(a, s.selectedId)
    }

    @Test fun closingLastTabOpensFreshHome() {
        val s0 = WebTabs.initial(home)
        val s = WebTabs.close(s0, s0.selectedId, home)
        assertEquals(1, s.tabs.size)
        assertEquals(home, s.selected.url)
        assertTrue(s.selectedId != s0.selectedId)
    }

    @Test fun updateIgnoresNonWebUrlsAndCleansTitle() {
        val s0 = WebTabs.initial(home)
        val id = s0.selectedId
        val s1 = WebTabs.update(s0, id, "about:blank", "Başlık\tiki\nsatır")
        assertEquals(home, s1.selected.url)
        assertEquals("Başlık iki satır", s1.selected.title)
        val s2 = WebTabs.update(s1, id, "https://ornek.com/a", null)
        assertEquals("https://ornek.com/a", s2.selected.url)
    }

    @Test fun encodeDecodeRoundTrip() {
        var s = WebTabs.initial(home)
        s = WebTabs.add(s, "https://b.com/x?y=1")!!
        s = WebTabs.update(s, s.selectedId, null, "B sayfası")
        s = WebTabs.select(s, s.tabs.first().id)
        val back = WebTabs.decode(WebTabs.encode(s), home)
        assertEquals(s, back)
    }

    @Test fun decodeRejectsGarbage() {
        assertEquals(WebTabs.initial(home), WebTabs.decode(null, home))
        assertEquals(WebTabs.initial(home), WebTabs.decode("bozuk", home))
        assertEquals(WebTabs.initial(home), WebTabs.decode("v1\t5\n5\tjavascript:alert(1)\tx", home))
        val s = WebTabs.decode("v1\t99\n3\thttps://a.com/\tA\n3\thttps://dup.com/\tD", home)
        assertEquals(1, s.tabs.size)
        assertEquals(3L, s.selectedId)
    }

    @Test fun evictKeepsSelectedAndMostRecent() {
        // En son kullanılan başta: 4, 2, 7, 1; seçili 1 → 1, 4, 2 kalır; 7 atılır.
        assertEquals(listOf(7L), WebTabs.evict(listOf(4L, 2L, 7L, 1L), protect = 1L, max = 3))
        assertEquals(emptyList<Long>(), WebTabs.evict(listOf(1L, 2L), protect = 1L, max = 3))
        // Seçili henüz canlı değilse de payı ayrılır.
        assertEquals(listOf(3L), WebTabs.evict(listOf(1L, 2L, 3L), protect = 9L, max = 3))
    }

    @Test fun hostStripsSchemeAndWww() {
        assertEquals("youtube.com", WebTabs.host("https://www.youtube.com/watch?v=1"))
        assertEquals("192.168.1.2:8080", WebTabs.host("http://192.168.1.2:8080/"))
    }
}
