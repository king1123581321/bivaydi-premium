package com.bivaydi.premium.feature.launcher.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetModelTest {
    private fun item(id: String, kind: WidgetKind, span: WidgetSpan) = WidgetItem(id, kind, span)

    private fun noOverlap(placed: List<PlacedWidget>, cols: Int) {
        val seen = HashSet<Pair<Int, Int>>()
        for (p in placed) {
            assertTrue("sütun taşması ${p.item.id}", p.col >= 0 && p.col + p.w <= cols)
            for (r in p.row until p.row + p.h) for (c in p.col until p.col + p.w) assertTrue("çakışma ${p.item.id}", seen.add(c to r))
        }
    }

    @Test fun defaultPagesFillLandscapeGridExactly() {
        for (mode in WidgetMode.entries) {
            val placed = WidgetGrid.pack(WidgetHomeConfig.Default.page(mode), WidgetGrid.LANDSCAPE_COLS)
            noOverlap(placed, WidgetGrid.LANDSCAPE_COLS)
            assertEquals("$mode satır", WidgetGrid.LANDSCAPE_ROWS, WidgetGrid.rows(placed))
            assertEquals("$mode hücre", WidgetGrid.LANDSCAPE_COLS * WidgetGrid.LANDSCAPE_ROWS, placed.sumOf { it.w * it.h })
        }
    }

    @Test fun defaultPagesReflowInPortraitWithoutOverlap() {
        for (mode in WidgetMode.entries) {
            val placed = WidgetGrid.pack(WidgetHomeConfig.Default.page(mode), WidgetGrid.PORTRAIT_COLS)
            noOverlap(placed, WidgetGrid.PORTRAIT_COLS)
            assertTrue(WidgetGrid.rows(placed) <= 6)
        }
    }

    @Test fun packIsDenseFirstFit() {
        val placed = WidgetGrid.pack(
            listOf(item("a", WidgetKind.NAV, WidgetSpan.S4x2), item("b", WidgetKind.CLOCK, WidgetSpan.S1x1), item("c", WidgetKind.TRIP, WidgetSpan.S2x2)),
            6,
        )
        assertEquals(PlacedWidget(placed[0].item, 0, 0, 4, 2), placed[0])
        assertEquals(4 to 0, placed[1].col to placed[1].row)
        // 2×2 0. satırda sığmaz (b orada) → ilk uygun yer: sağ sütunlarda 1. satır (boşluk kalmaz).
        assertEquals(4 to 1, placed[2].col to placed[2].row)
    }

    @Test fun wideWidgetClampedToColumns() {
        val placed = WidgetGrid.pack(listOf(item("a", WidgetKind.NAV, WidgetSpan.S4x2)), 2)
        assertEquals(2, placed[0].w)
    }

    @Test fun targetIndexAndMove() {
        val items = WidgetHomeConfig.Default.page(WidgetMode.PARK)
        val placed = WidgetGrid.pack(items, 6)
        assertEquals(0, WidgetGrid.targetIndex(placed, 1, 1)) // harita
        assertEquals(1, WidgetGrid.targetIndex(placed, 5, 0)) // pil
        assertEquals(placed.lastIndex, WidgetGrid.targetIndex(placed, 0, 9))
        val moved = WidgetGrid.move(items, 0, 3)
        assertEquals(items[0], moved[3])
        assertEquals(items.size, moved.size)
        assertEquals(items, WidgetGrid.move(items, 99, 0))
    }

    @Test fun spanSnapping() {
        assertEquals(WidgetSpan.S2x2, WidgetGrid.snapSpan(WidgetKind.NAV, 3, 2))
        assertEquals(WidgetSpan.S4x2, WidgetGrid.snapSpan(WidgetKind.NAV, 5, 3))
        assertEquals(WidgetSpan.S1x1, WidgetGrid.snapSpan(WidgetKind.APP, 4, 4))
        assertEquals(WidgetSpan.S2x1, WidgetGrid.snapSpan(WidgetKind.TIRES, 1, 1))
        assertEquals(WidgetSpan.S2x2, WidgetGrid.nextSpan(WidgetKind.CLOCK, WidgetSpan.S2x1))
        assertEquals(WidgetSpan.S1x1, WidgetGrid.nextSpan(WidgetKind.CLOCK, WidgetSpan.S2x2))
    }

    @Test fun addRespectsUniqueAndLimit() {
        val page = WidgetHomeConfig.Default.page(WidgetMode.PARK)
        assertFalse(WidgetGrid.canAdd(page, WidgetKind.NAV))
        assertEquals(page, WidgetGrid.add(page, WidgetKind.NAV))
        val added = WidgetGrid.add(page, WidgetKind.SPEED)
        assertEquals(page.size + 1, added.size)
        assertEquals(added.size, added.map { it.id }.toSet().size)
        var many = emptyList<WidgetItem>()
        repeat(40) { many = WidgetGrid.add(many, WidgetKind.CLOCK) }
        assertEquals(WidgetGrid.MAX_ITEMS, many.size)
    }

    @Test fun resizeOnlyAllowedSpans() {
        val page = listOf(item("a", WidgetKind.APP, WidgetSpan.S1x1))
        assertEquals(page, WidgetGrid.resize(page, "a", WidgetSpan.S4x2))
        val clock = listOf(item("c", WidgetKind.CLOCK, WidgetSpan.S1x1))
        assertEquals(WidgetSpan.S2x2, WidgetGrid.resize(clock, "c", WidgetSpan.S2x2)[0].span)
    }

    @Test fun noVehicleControlWidgets() {
        val ids = WidgetKind.entries.map { it.id }
        listOf("climate", "ac", "klima", "window", "lock", "trunk", "drivemode").forEach { assertFalse(it in ids) }
    }

    @Test fun stripSides() {
        val cfg = WidgetHomeConfig.Default.withStripSide(StripItem.SLOPE, StripSide.LEFT)
        assertEquals(StripSide.LEFT, cfg.sideOf(StripItem.SLOPE))
        assertEquals(listOf(StripItem.CLOCK, StripItem.DATE, StripItem.SLOPE), cfg.stripSide(StripSide.LEFT))
        assertEquals(StripSide.OFF, WidgetHomeConfig.Default.copy(strip = emptyList()).sideOf(StripItem.CLOCK))
    }

    @Test fun dockOps() {
        var d = listOf("navigation", "carplay")
        d = WidgetDock.add(d, "media")
        d = WidgetDock.add(d, "media")
        d = WidgetDock.add(d, "bogus")
        d = WidgetDock.add(d, "app:com.spotify.music")
        assertEquals(listOf("navigation", "carplay", "media", "app:com.spotify.music"), d)
        assertEquals(listOf("carplay", "navigation", "media", "app:com.spotify.music"), WidgetDock.shift(d, "navigation", 1))
        assertEquals(d, WidgetDock.shift(d, "navigation", -1))
        assertEquals(listOf("navigation", "carplay", "media"), WidgetDock.remove(d, "app:com.spotify.music"))
        assertFalse(WidgetDock.isValid("app:"))
    }

    @Test fun jsonRoundTrip() {
        val cfg = WidgetHomeConfig.Default
            .withPage(WidgetMode.PARK, WidgetGrid.add(WidgetHomeConfig.Default.page(WidgetMode.PARK), WidgetKind.APP, "com.\"x\".app"))
            .withStripSide(StripItem.SLOPE, StripSide.RIGHT)
            .copy(dock = listOf("ar", "app:com.spotify.music"))
        val back = WidgetJson.decode(WidgetJson.encode(cfg))
        assertEquals(cfg, back)
    }

    @Test fun jsonTolerant() {
        assertNull(WidgetJson.decode(""))
        assertNull(WidgetJson.decode("{bozuk"))
        assertNull(WidgetJson.decode("{\"format\":\"baska\"}"))
        val raw = """
            {"v":1,"pages":{"park":[
              {"id":"a","kind":"nav","span":"3x3"},
              {"id":"b","kind":"klima","span":"1x1"},
              {"id":"c","kind":"nav","span":"2x1"},
              {"kind":"clock"}
            ]},"strip":[{"item":"temp","side":"L"},{"item":"nope","side":"R"}],"dock":["ar","ar","hack"]}
        """.trimIndent()
        val cfg = WidgetJson.decode(raw)
        assertNotNull(cfg)
        cfg!!
        val park = cfg.page(WidgetMode.PARK)
        assertEquals(listOf(WidgetKind.NAV, WidgetKind.CLOCK), park.map { it.kind })
        assertEquals(WidgetSpan.S2x2, park[0].span)
        assertEquals(WidgetHomeConfig.Default.page(WidgetMode.DRIVE), cfg.page(WidgetMode.DRIVE))
        assertEquals(StripSide.LEFT, cfg.sideOf(StripItem.TEMP))
        assertEquals(StripSide.OFF, cfg.sideOf(StripItem.CLOCK))
        assertEquals(StripItem.entries.size, cfg.strip.size)
        assertEquals(listOf("ar"), cfg.dock)
    }

    @Test fun recentRanking() {
        val r = RecentAppsRanking.rank(
            listOf("a" to 10L, "b" to 30L, "c" to 20L, "own" to 99L, "gone" to 50L, "b" to 5L, "never" to 0L),
            launchable = setOf("a", "b", "c", "own", "never"),
            exclude = setOf("own"),
            limit = 2,
        )
        assertEquals(listOf("b", "c"), r)
    }
}
