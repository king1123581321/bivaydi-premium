package com.bivaydi.premium.feature.launcher.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12 hava widget ailesi: beş tür, istenen kaplamlar, ızgaraya çakışmasız yerleşim. */
class WeatherWidgetKindsTest {
    private val wx = listOf(WidgetKind.WX_SKY, WidgetKind.WX_HOURLY, WidgetKind.WX_WEEKLY, WidgetKind.WX_RAIN, WidgetKind.WX_ROAD)

    @Test fun fiveKindsWithRequestedSpans() {
        assertEquals(WidgetSpan.S2x2, WidgetKind.WX_SKY.defaultSpan)
        assertEquals(WidgetSpan.S4x1, WidgetKind.WX_HOURLY.defaultSpan)
        assertEquals(WidgetSpan.S4x2, WidgetKind.WX_WEEKLY.defaultSpan)
        assertEquals(WidgetSpan.S2x1, WidgetKind.WX_RAIN.defaultSpan)
        assertEquals(WidgetSpan.S2x2, WidgetKind.WX_ROAD.defaultSpan)
        wx.forEach { assertEquals(it, WidgetKind.fromId(it.id)); assertFalse(it.unique) }
        assertEquals(WidgetKind.entries.size, WidgetKind.entries.map { it.id }.toSet().size)
    }

    @Test fun allFivePackWithoutOverlap() {
        var page = emptyList<WidgetItem>()
        wx.forEach { page = WidgetGrid.add(page, it) }
        assertEquals(5, page.size)
        for (cols in listOf(WidgetGrid.LANDSCAPE_COLS, WidgetGrid.PORTRAIT_COLS)) {
            val placed = WidgetGrid.pack(page, cols)
            for (a in placed) for (b in placed) if (a !== b) {
                val overlap = a.col < b.col + b.w && b.col < a.col + a.w && a.row < b.row + b.h && b.row < a.row + a.h
                assertFalse("$cols sütunda çakışma", overlap)
            }
            assertTrue(placed.all { it.col + it.w <= cols })
        }
    }
}
