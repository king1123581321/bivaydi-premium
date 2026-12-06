package com.bivaydi.premium.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SplitRatioTest {
    private val eps = 1e-5f

    @Test fun clampKeepsRatioBetweenQuarterAndThreeQuarters() {
        assertEquals(0.25f, SplitRatio.clamp(0.05f), eps)
        assertEquals(0.75f, SplitRatio.clamp(0.99f), eps)
        assertEquals(0.4f, SplitRatio.clamp(0.4f), eps)
        assertEquals(SplitRatio.DEFAULT, SplitRatio.clamp(Float.NaN), eps)
        assertEquals(SplitRatio.DEFAULT, SplitRatio.clamp(Float.POSITIVE_INFINITY), eps)
    }

    @Test fun snapsToThirdHalfTwoThirdsWhenReleasedNear() {
        assertEquals(1f / 3f, SplitRatio.snap(0.36f), eps)
        assertEquals(0.5f, SplitRatio.snap(0.47f), eps)
        assertEquals(0.5f, SplitRatio.snap(0.54f), eps)
        assertEquals(2f / 3f, SplitRatio.snap(0.70f), eps)
    }

    @Test fun staysWhereReleasedWhenFarFromSnapPoints() {
        assertEquals(0.42f, SplitRatio.snap(0.42f), eps)
        assertEquals(0.58f, SplitRatio.snap(0.58f), eps)
        assertEquals(0.25f, SplitRatio.snap(0.10f), eps) // önce sınırlanır, 1/3'e uzak
        assertEquals(0.75f, SplitRatio.snap(0.95f), eps)
    }

    @Test fun dragMovesByFractionOfLengthAndClamps() {
        assertEquals(0.6f, SplitRatio.dragged(0.5f, 100f, 1000f), eps)
        assertEquals(0.4f, SplitRatio.dragged(0.5f, -100f, 1000f), eps)
        assertEquals(0.75f, SplitRatio.dragged(0.5f, 900f, 1000f), eps)
        assertEquals(0.25f, SplitRatio.dragged(0.5f, -900f, 1000f), eps)
        assertEquals(0.5f, SplitRatio.dragged(0.5f, 50f, 0f), eps)
    }
}
