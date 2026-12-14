package com.bivaydi.premium.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DockPositionTest {
    private val eps = 1e-4f

    @Test fun storedIndicesStayBackwardCompatible() {
        // 0 Sol / 1 Alt eski kayıtlardı; yeni konumlar sona eklendi.
        assertEquals(DockPosition.Left, DockPosition.fromIndex(0))
        assertEquals(DockPosition.Bottom, DockPosition.fromIndex(1))
        assertEquals(DockPosition.Top, DockPosition.fromIndex(2))
        assertEquals(DockPosition.Right, DockPosition.fromIndex(3))
        assertEquals(DockPosition.Left, DockPosition.fromIndex(42))
        assertEquals(DockPosition.Left, DockPosition.fromIndex(-1))
        DockPosition.entries.forEach { assertEquals(it, DockPosition.fromIndex(it.index)) }
    }

    @Test fun pickerOrderIsLeftRightTopBottom() {
        assertEquals(listOf("Sol", "Sağ", "Üst", "Alt"), DockPosition.PickerOrder.map { it.title })
        assertEquals(DockPosition.entries.toSet(), DockPosition.PickerOrder.toSet())
    }

    @Test fun portraitKeepsTopAndBottomOnly() {
        assertEquals(DockPosition.Bottom, DockPosition.effective(DockPosition.Left, landscape = false))
        assertEquals(DockPosition.Bottom, DockPosition.effective(DockPosition.Right, landscape = false))
        assertEquals(DockPosition.Top, DockPosition.effective(DockPosition.Top, landscape = false))
        assertEquals(DockPosition.Bottom, DockPosition.effective(DockPosition.Bottom, landscape = false))
        DockPosition.entries.forEach { assertEquals(it, DockPosition.effective(it, landscape = true)) }
    }

    @Test fun verticalOnlyForSideDocks() {
        assertTrue(DockPosition.Left.vertical)
        assertTrue(DockPosition.Right.vertical)
        assertFalse(DockPosition.Top.vertical)
        assertFalse(DockPosition.Bottom.vertical)
    }

    private fun only(pos: DockPosition) = DockPosition.entries.associateWith { if (it == pos) 1f else 0f }

    @Test fun contentInsetEqualsDockReserveOnItsEdgeOnly() {
        val gutter = 16f; val side = 120f; val bar = 112f
        val l = DockInsets.landscape(only(DockPosition.Left), gutter, side, bar)
        assertEquals(DockInsets.Edges(side, gutter, gutter, gutter), l)
        val r = DockInsets.landscape(only(DockPosition.Right), gutter, side, bar)
        assertEquals(DockInsets.Edges(gutter, gutter, side, gutter), r)
        val t = DockInsets.landscape(only(DockPosition.Top), gutter, side, bar)
        assertEquals(DockInsets.Edges(gutter, bar, gutter, gutter), t)
        val b = DockInsets.landscape(only(DockPosition.Bottom), gutter, side, bar)
        assertEquals(DockInsets.Edges(gutter, gutter, gutter, bar), b)
    }

    @Test fun midTransitionInterpolatesBothEdges() {
        val e = DockInsets.landscape(
            mapOf(DockPosition.Left to 0.5f, DockPosition.Top to 0.5f), gutter = 10f, sideReserve = 110f, barReserve = 90f,
        )
        assertEquals(60f, e.start, eps)
        assertEquals(50f, e.top, eps)
        assertEquals(10f, e.end, eps)
        assertEquals(10f, e.bottom, eps)
    }

    @Test fun hiddenDockGivesEdgeToEdgeContent() {
        val e = DockInsets.landscape(only(DockPosition.Right), 16f, 120f, 112f, hidden = 1f)
        assertEquals(DockInsets.Edges(0f, 0f, 0f, 0f), e)
    }

    @Test fun presenceIsClamped() {
        val e = DockInsets.landscape(mapOf(DockPosition.Bottom to 1.3f), 16f, 120f, 112f, hidden = -1f)
        assertEquals(112f, e.bottom, eps)
    }
}
