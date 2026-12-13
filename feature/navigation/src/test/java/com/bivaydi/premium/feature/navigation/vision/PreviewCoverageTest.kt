package com.bivaydi.premium.feature.navigation.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** HAL kareyi kısmen dolduruyorsa (kenarda tek renk boş bant) yakalanır; doğal sahneler yanlış alarm vermez. */
class PreviewCoverageTest {
    private val w = 160
    private val h = 90

    private fun grey(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v

    /** Dokulu sahne; [band] sol sütunlar tek renk [bandValue]. */
    private fun frame(leftBand: Int = 0, rightBand: Int = 0, bandValue: Int = 0, seed: Int = 1): IntArray {
        val r = Random(seed)
        return IntArray(w * h) { i ->
            val x = i % w
            if (x < leftBand || x >= w - rightBand) grey(bandValue) else grey(40 + r.nextInt(170))
        }
    }

    @Test fun fullFrameIsNotPartial() {
        val res = PreviewCoverage.analyze(frame(), w, h, rowStep = 1)
        assertTrue(res.measurable)
        assertFalse(res.partial)
        assertEquals("tam", res.describe())
    }

    @Test fun leftEmptyBandDetected() {
        val res = PreviewCoverage.analyze(frame(leftBand = 64), w, h, rowStep = 1)
        assertTrue(res.partial)
        assertEquals(0.4f, res.leftBand, 0.01f)
        assertTrue(res.describe().contains("solda"))
    }

    @Test fun rightBandOfAnyFlatColourDetected() {
        val res = PreviewCoverage.analyze(frame(rightBand = 50, bandValue = 120), w, h, rowStep = 1)
        assertTrue(res.partial)
        assertEquals(50f / w, res.rightBand, 0.01f)
    }

    @Test fun thinBandAndDarkFramesAreIgnored() {
        assertFalse(PreviewCoverage.analyze(frame(leftBand = 10), w, h, rowStep = 1).partial)
        val dark = IntArray(w * h) { grey(3) }
        assertFalse(PreviewCoverage.analyze(dark, w, h, rowStep = 1).measurable)
    }

    @Test fun naturalDarkSkyRowsDoNotTrigger() {
        // Üst %40 karanlık gökyüzü (satır bandı) — yalnız sütun bantlarına bakıldığı için kısmi sayılmaz.
        val r = Random(3)
        val px = IntArray(w * h) { i -> if (i / w < h * 4 / 10) grey(5) else grey(30 + r.nextInt(200)) }
        assertFalse(PreviewCoverage.analyze(px, w, h, rowStep = 1).partial)
    }

    @Test fun trackerNeedsTwoSecondsAndFiresOnce() {
        val t = CoverageTracker()
        assertFalse(t.onSample(0, true))
        assertFalse(t.onSample(1_500, true))
        assertTrue(t.onSample(2_000, true))
        assertFalse(t.onSample(2_500, true))
        t.reset()
        assertFalse(t.onSample(3_000, true))
        assertFalse(t.onSample(4_000, false)) // kesinti sıfırlar
        assertFalse(t.onSample(5_500, true))
        assertTrue(t.onSample(7_600, true))
    }
}
