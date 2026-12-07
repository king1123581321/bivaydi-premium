package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.camera.FrameVerdict
import com.bivaydi.premium.core.vehicle.camera.PreviewCorruptionMetric
import com.bivaydi.premium.core.vehicle.camera.PreviewHealthTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class PreviewCorruptionMetricTest {
    private val w = 160
    private val h = 90

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    /** Yol sahnesi benzeri: gökyüzü gradyanı, gri yol, beyaz eğik şerit çizgileri, kutu (araç), hafif gürültü. */
    private fun cleanRoad(seed: Int = 1): IntArray {
        val rnd = Random(seed)
        val px = IntArray(w * h)
        val horizon = (h * 0.42f).toInt()
        for (y in 0 until h) for (x in 0 until w) {
            var c = if (y < horizon) rgb(110 + y, 140 + y, 190) else rgb(85, 85, 90)
            if (y >= horizon) {
                val t = (y - horizon).toFloat() / (h - horizon)
                val lx = (w / 2 - t * w * 0.45f).toInt()
                val rx = (w / 2 + t * w * 0.45f).toInt()
                if (abs(x - lx) <= 1 || abs(x - rx) <= 1) c = rgb(230, 230, 230)
            }
            if (x in 70..95 && y in 40..58) c = rgb(150, 30, 35)
            if (x in 20..40 && y in 20..60) c = rgb(60, 70, 60) // ağaç/direk
            val n = rnd.nextInt(-6, 7)
            px[y * w + x] = rgb(((c shr 16) and 0xFF) + n, ((c shr 8) and 0xFF) + n, (c and 0xFF) + n)
        }
        return px
    }

    /** Stride hatası benzeri: her satır yatayda sürtülmüş (yavaş değişen) ve satırdan satıra rastgele renk/parlaklık. */
    private fun bandedRainbow(seed: Int = 2): IntArray {
        val rnd = Random(seed)
        val px = IntArray(w * h)
        for (y in 0 until h) {
            val r = rnd.nextInt(256); val g = rnd.nextInt(256); val b = rnd.nextInt(256)
            for (x in 0 until w) {
                val drift = x / 40
                px[y * w + x] = rgb(r + drift, g - drift, b + drift)
            }
        }
        return px
    }

    /** Gri sürtünme (renk yok, satır boyunca sabit). */
    private fun grayStreaks(seed: Int = 3): IntArray {
        val rnd = Random(seed)
        val px = IntArray(w * h)
        for (y in 0 until h) { val v = rnd.nextInt(30, 220); for (x in 0 until w) px[y * w + x] = rgb(v, v, v) }
        return px
    }

    /** Sütun boyunca şerit (kamera 90° döndürülmüş gibi). */
    private fun transpose(src: IntArray): Pair<IntArray, Pair<Int, Int>> {
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) out[x * h + y] = src[y * w + x]
        return out to (h to w)
    }

    @Test
    fun cleanRoadIsClean() {
        for (seed in 1..5) {
            val s = PreviewCorruptionMetric.analyze(cleanRoad(seed), w, h)
            assertEquals("seed $seed: $s", FrameVerdict.CLEAN, s.verdict)
            assertTrue(s.anisotropy < PreviewCorruptionMetric.SMEAR_MODERATE)
        }
    }

    @Test
    fun rainbowBandsAreCorrupt() {
        val s = PreviewCorruptionMetric.analyze(bandedRainbow(), w, h)
        assertEquals(s.toString(), FrameVerdict.CORRUPT, s.verdict)
        assertTrue(s.lumaV > s.lumaH * 4)
        assertTrue(s.chromaV > s.chromaH * 2)
    }

    @Test
    fun grayStreaksAreCorrupt() {
        assertEquals(FrameVerdict.CORRUPT, PreviewCorruptionMetric.analyze(grayStreaks(), w, h).verdict)
    }

    @Test
    fun verdictIsAxisIndependent() {
        val (t, dims) = transpose(bandedRainbow())
        assertEquals(FrameVerdict.CORRUPT, PreviewCorruptionMetric.analyze(t, dims.first, dims.second).verdict)
        val (c, d2) = transpose(cleanRoad())
        assertEquals(FrameVerdict.CLEAN, PreviewCorruptionMetric.analyze(c, d2.first, d2.second).verdict)
    }

    /** Viraj/hareket bulanıklığı: satır boyunca kutu bulanıklığı — sürtünmeye benzer ama renk şeridi yok → bozuk DEĞİL. */
    @Test
    fun horizontalMotionBlurIsNotCorrupt() {
        val src = cleanRoad(7)
        val out = IntArray(w * h)
        val r = 12
        for (y in 0 until h) for (x in 0 until w) {
            var sr = 0; var sg = 0; var sb = 0; var n = 0
            for (k in -r..r) {
                val p = src[y * w + (x + k).coerceIn(0, w - 1)]
                sr += (p shr 16) and 0xFF; sg += (p shr 8) and 0xFF; sb += p and 0xFF; n++
            }
            out[y * w + x] = rgb(sr / n, sg / n, sb / n)
        }
        val s = PreviewCorruptionMetric.analyze(out, w, h)
        assertTrue(s.toString(), s.verdict != FrameVerdict.CORRUPT)
    }

    @Test
    fun darkOrFlatFrameIsUnknown() {
        val dark = IntArray(w * h) { rgb(4, 4, 6) }
        assertEquals(FrameVerdict.UNKNOWN, PreviewCorruptionMetric.analyze(dark, w, h).verdict)
        val rnd = Random(4)
        val night = IntArray(w * h) { val v = 10 + rnd.nextInt(4); rgb(v, v, v) }
        assertEquals(FrameVerdict.UNKNOWN, PreviewCorruptionMetric.analyze(night, w, h).verdict)
    }

    @Test
    fun greenFrameIsCorrupt() {
        val green = IntArray(w * h) { rgb(0, 135, 0) }
        assertEquals(FrameVerdict.CORRUPT, PreviewCorruptionMetric.analyze(green, w, h).verdict)
    }

    @Test
    fun trackerNeedsTwoSecondsOfCorruption() {
        val t = PreviewHealthTracker(corruptHoldMs = 2_000, minCorruptSamples = 3)
        assertNull(t.onSample(0, FrameVerdict.CORRUPT))
        assertNull(t.onSample(500, FrameVerdict.CORRUPT))
        assertNull(t.onSample(1_000, FrameVerdict.CLEAN)) // tek temiz kare diziyi bozmaz
        assertNull(t.onSample(1_500, FrameVerdict.CORRUPT))
        assertEquals(PreviewHealthTracker.Event.CORRUPT, t.onSample(2_000, FrameVerdict.CORRUPT))
        assertNull(t.onSample(2_500, FrameVerdict.CORRUPT)) // bir kez
        t.reset()
        assertNull(t.onSample(3_000, FrameVerdict.CORRUPT))
    }

    @Test
    fun trackerResetsOnTwoCleanFramesAndIgnoresUnknown() {
        val t = PreviewHealthTracker(corruptHoldMs = 2_000, minCorruptSamples = 3)
        t.onSample(0, FrameVerdict.CORRUPT)
        t.onSample(500, FrameVerdict.CORRUPT)
        t.onSample(1_000, FrameVerdict.CLEAN)
        t.onSample(1_500, FrameVerdict.CLEAN)
        assertNull(t.onSample(2_000, FrameVerdict.CORRUPT))
        assertNull(t.onSample(2_500, FrameVerdict.UNKNOWN))
        assertNull(t.onSample(3_000, FrameVerdict.CORRUPT))
        assertEquals(PreviewHealthTracker.Event.CORRUPT, t.onSample(4_000, FrameVerdict.CORRUPT))
    }

    @Test
    fun trackerVerifiesAfterLongCleanRun() {
        val t = PreviewHealthTracker(verifyAfterMs = 20_000)
        var ev: PreviewHealthTracker.Event? = null
        var ms = 0L
        while (ms <= 20_000) { ev = t.onSample(ms, FrameVerdict.CLEAN) ?: ev; ms += 500 }
        assertEquals(PreviewHealthTracker.Event.VERIFIED, ev)
        // bozuk kare temiz sayacı sıfırlar
        val t2 = PreviewHealthTracker(verifyAfterMs = 20_000)
        t2.onSample(0, FrameVerdict.CLEAN)
        t2.onSample(10_000, FrameVerdict.CORRUPT)
        assertNull(t2.onSample(20_000, FrameVerdict.CLEAN))
    }
}
