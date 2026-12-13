package com.bivaydi.premium.feature.navigation.vision

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.FloatBuffer
import kotlin.math.ln

/**
 * 2026-12-13 "AI: devre dışı (hata)" kök nedeni: MediaPipe "latest" EfficientDet-Lite0 int8 modeli son işlem operatörü
 * olmadan 2 ham çıktı veriyor (skor [1,19206,90] + kutu [1,19206,4]). Değerler APK'daki modelin (sha256 0720bf24…)
 * DETECTOR_METADATA sabit çapalarından alınmıştır.
 */
class RawDetectionDecoderTest {
    private val eps = 1e-4f

    // ---- Çapalar ----

    @Test fun featureSizesAndCountMatchModel() {
        assertArrayEquals(intArrayOf(40, 20, 10, 5, 3), EfficientDetAnchors.featureSizes(320))
        assertEquals(19206, EfficientDetAnchors.count(320))
        assertEquals(19206 * 4, EfficientDetAnchors.generate(320).size)
    }

    @Test fun anchorsMatchModelMetadata() {
        val a = EfficientDetAnchors.generate(320)
        fun at(i: Int) = floatArrayOf(a[i * 4], a[i * 4 + 1], a[i * 4 + 2], a[i * 4 + 3]) // yc, xc, h, w
        // Meta veri (x, y, w, h) → (yc, xc, h, w)
        assertArrayEquals(floatArrayOf(0.0125f, 0.0125f, 0.075f, 0.075f), at(0), eps)
        assertArrayEquals(floatArrayOf(0.0125f, 0.0125f, 0.05303f, 0.10607f), at(1), eps)
        assertArrayEquals(floatArrayOf(0.0125f, 0.0125f, 0.10607f, 0.05303f), at(2), eps)
        assertArrayEquals(floatArrayOf(0.0125f, 0.0125f, 0.11906f, 0.11906f), at(6), eps)
        assertArrayEquals(floatArrayOf(0.0125f, 0.0375f, 0.075f, 0.075f), at(9), eps)
        assertArrayEquals(floatArrayOf(0.025f, 0.025f, 0.15f, 0.15f), at(14400), eps)
        assertArrayEquals(floatArrayOf(0.05f, 0.05f, 0.3f, 0.3f), at(18000), eps)
        assertArrayEquals(floatArrayOf(0.83333f, 0.83333f, 1.0f, 1.0f), at(19197), eps)
        assertArrayEquals(floatArrayOf(0.83333f, 0.83333f, 2.24492f, 1.12246f), at(19205), eps)
    }

    // ---- Sınıf dizinleri ----

    @Test fun coco90MapsToContiguousIds() {
        assertEquals(0, Coco90.toContiguous80(0)) // person
        assertEquals(2, Coco90.toContiguous80(2)) // car
        assertEquals(7, Coco90.toContiguous80(7)) // truck
        assertEquals(-1, Coco90.toContiguous80(11)) // ???
        assertEquals(13, Coco90.toContiguous80(14)) // bench
        assertEquals(14, Coco90.toContiguous80(15)) // bird → ANIMAL aralığının başı
        assertEquals(23, Coco90.toContiguous80(24)) // giraffe
        for (id in 0 until 80) assertEquals(id, Coco90.toContiguous80(Coco90.fromContiguous80(id)))
        // Bank (14) hayvan sayılmaz.
        assertFalse(14 in RawDetectionDecoder.rawClassesFor(includeAnimals = true))
        assertTrue(15 in RawDetectionDecoder.rawClassesFor(includeAnimals = true))
        assertFalse(15 in RawDetectionDecoder.rawClassesFor(includeAnimals = false))
        assertArrayEquals(intArrayOf(0, 1, 2, 3, 5, 7), RawDetectionDecoder.rawClassesFor(includeAnimals = false).sortedArray())
    }

    // ---- Çıktı düzeni tanıma ----

    @Test fun recognizesRawMediaPipeLayout() {
        val l = DetectorOutputLayout.recognize(listOf(intArrayOf(1, 19206, 90), intArrayOf(1, 19206, 4)), 320, 320)
        assertEquals(DetectorOutputLayout.Raw(scoresIdx = 0, boxesIdx = 1, numBoxes = 19206, numClasses = 90), l)
        val swapped = DetectorOutputLayout.recognize(listOf(intArrayOf(1, 19206, 4), intArrayOf(1, 19206, 90)), 320, 320)
        assertEquals(DetectorOutputLayout.Raw(scoresIdx = 1, boxesIdx = 0, numBoxes = 19206, numClasses = 90), swapped)
    }

    @Test fun recognizesPostProcessLayout() {
        val l = DetectorOutputLayout.recognize(
            listOf(intArrayOf(1, 25, 4), intArrayOf(1, 25), intArrayOf(1, 25), intArrayOf(1)), 320, 320,
        ) as DetectorOutputLayout.PostProcess
        assertEquals(0, l.boxesIdx)
        assertEquals(3, l.countIdx)
        assertArrayEquals(intArrayOf(1, 2), l.pairIdx)
        assertEquals(25, l.maxDet)
    }

    @Test fun mismatchedModelsGiveReadableFormatError() {
        expectFormatError("Çapa sayısı") {
            DetectorOutputLayout.recognize(listOf(intArrayOf(1, 1000, 90), intArrayOf(1, 1000, 4)), 320, 320)
        }
        expectFormatError("tanınamadı") {
            DetectorOutputLayout.recognize(listOf(intArrayOf(1, 10), intArrayOf(1, 10), intArrayOf(1, 10)), 320, 320)
        }
        expectFormatError("uyuşmuyor") {
            DetectorOutputLayout.recognize(listOf(intArrayOf(1, 19206, 90), intArrayOf(1, 100, 4)), 320, 320)
        }
    }

    private fun expectFormatError(fragment: String, block: () -> Unit) {
        try {
            block()
            fail("ModelFormatException bekleniyordu")
        } catch (e: ModelFormatException) {
            assertTrue(e.message, e.message!!.contains(fragment))
            assertTrue(e is java.io.IOException) // indirilen model geçersiz sayılabilsin
        }
    }

    // ---- Çözme ----

    private val anchors = EfficientDetAnchors.generate(320)
    private val n = 19206
    private val c = 90

    private fun buffers(): Pair<FloatBuffer, FloatBuffer> = FloatBuffer.allocate(n * c) to FloatBuffer.allocate(n * 4)

    /** [i] çapasına ([yc,xc,h,w] hedefi) kodlanmış kutu yazar. */
    private fun encode(boxes: FloatBuffer, i: Int, yc: Float, xc: Float, h: Float, w: Float) {
        val a = i * 4
        boxes.put(a, (yc - anchors[a]) / anchors[a + 2])
        boxes.put(a + 1, (xc - anchors[a + 1]) / anchors[a + 3])
        boxes.put(a + 2, ln(h / anchors[a + 2]))
        boxes.put(a + 3, ln(w / anchors[a + 3]))
    }

    @Test fun decodesCarBoxAndMapsClass() {
        val (scores, boxes) = buffers()
        val i = 18000 + 9 * 5 // seviye 5, birkaç çapa ileride
        encode(boxes, i, yc = 0.6f, xc = 0.5f, h = 0.2f, w = 0.3f)
        scores.put(i * c + 2, 0.9f) // araç
        scores.put(i * c + 0, 0.3f) // yaya (düşük)
        val out = DecodedDetections(25)
        val dec = RawDetectionDecoder(anchors, c)
        assertEquals(1, dec.decode(scores, boxes, RawDetectionDecoder.rawClassesFor(false), 0.45f, out))
        assertArrayEquals(floatArrayOf(0.5f, 0.35f, 0.7f, 0.65f), out.boxes[0], 1e-4f)
        assertEquals(2f, out.classes[0], 0f)
        assertEquals(0.9f, out.scores[0], 0f)
        // Mevcut çözücüyle uçtan uca: VehicleClass.CAR
        val dets = DetectionDecoder.decode(out.boxes, out.classes, out.scores, out.count, 0.45f, 480, 270, 0.42f, DistanceEstimator())
        assertEquals(VehicleClass.CAR, dets.single().cls)
    }

    @Test fun nmsKeepsStrongestOfOverlappingSameClass() {
        val (scores, boxes) = buffers()
        val dec = RawDetectionDecoder(anchors, c)
        // Aynı nesne iki komşu çapada + uzakta ikinci araç + aynı yerde yaya (farklı sınıf → bastırılmaz).
        encode(boxes, 18000, 0.5f, 0.5f, 0.3f, 0.3f); scores.put(18000 * c + 2, 0.8f)
        encode(boxes, 18001, 0.51f, 0.5f, 0.3f, 0.31f); scores.put(18001 * c + 2, 0.7f)
        encode(boxes, 18100, 0.2f, 0.85f, 0.1f, 0.1f); scores.put(18100 * c + 7, 0.6f)
        encode(boxes, 18002, 0.5f, 0.5f, 0.3f, 0.3f); scores.put(18002 * c + 0, 0.55f)
        val out = DecodedDetections(25)
        assertEquals(3, dec.decode(scores, boxes, RawDetectionDecoder.rawClassesFor(false), 0.45f, out))
        assertEquals(listOf(0.8f, 0.6f, 0.55f), (0 until 3).map { out.scores[it] })
        assertEquals(listOf(2f, 7f, 0f), (0 until 3).map { out.classes[it] })
    }

    @Test fun ignoresUntrackedClassesAndLowScores() {
        val (scores, boxes) = buffers()
        val dec = RawDetectionDecoder(anchors, c)
        encode(boxes, 100, 0.5f, 0.5f, 0.2f, 0.2f)
        scores.put(100 * c + 14, 0.95f) // bank
        scores.put(100 * c + 2, 0.40f) // eşik altı araç
        scores.put(200 * c + 15, 0.9f) // kuş: AR'da taranmaz
        encode(boxes, 200, 0.3f, 0.3f, 0.1f, 0.1f)
        val out = DecodedDetections(25)
        assertEquals(0, dec.decode(scores, boxes, RawDetectionDecoder.rawClassesFor(false), 0.45f, out))
        assertEquals(1, dec.decode(scores, boxes, RawDetectionDecoder.rawClassesFor(true), 0.45f, out))
        assertEquals(VehicleClass.ANIMAL, VehicleClass.fromCocoId(out.classes[0].toInt()))
    }

    @Test fun outputLimitedToCapacity() {
        val (scores, boxes) = buffers()
        val dec = RawDetectionDecoder(anchors, c)
        // 40 ayrık araç (seviye 3 ızgarasında birbirinden uzak çapalar).
        for (k in 0 until 40) {
            val i = k * 40 * 9 // seviye 3: her biri farklı satırın ilk çapası
            encode(boxes, i, anchors[i * 4], anchors[i * 4 + 1], 0.02f, 0.02f)
            scores.put(i * c + 2, 0.5f + k * 0.01f)
        }
        val out = DecodedDetections(25)
        assertEquals(25, dec.decode(scores, boxes, RawDetectionDecoder.rawClassesFor(false), 0.45f, out))
        assertEquals(0.89f, out.scores[0], 1e-5f) // en güçlü önce
    }

    @Test fun warmUpSanity() {
        val (scores, boxes) = buffers()
        assertTrue(RawDetectionDecoder.outputSane(scores, boxes, n, c))
        scores.put(97 * 3, Float.NaN)
        assertFalse(RawDetectionDecoder.outputSane(scores, boxes, n, c))
        scores.put(97 * 3, 3f) // sigmoid dışı
        assertFalse(RawDetectionDecoder.outputSane(scores, boxes, n, c))
        scores.put(97 * 3, 0.5f)
        boxes.put(0, Float.POSITIVE_INFINITY)
        assertFalse(RawDetectionDecoder.outputSane(scores, boxes, n, c))
    }

    @Test fun iou() {
        assertEquals(1f, RawDetectionDecoder.iou(floatArrayOf(0f, 0f, 1f, 1f), floatArrayOf(0f, 0f, 1f, 1f)), 1e-6f)
        assertEquals(0f, RawDetectionDecoder.iou(floatArrayOf(0f, 0f, 0.5f, 0.5f), floatArrayOf(0.5f, 0.5f, 1f, 1f)), 1e-6f)
        assertEquals(1f / 3f, RawDetectionDecoder.iou(floatArrayOf(0f, 0f, 1f, 1f), floatArrayOf(0f, 0.5f, 1f, 1.5f)), 1e-6f)
    }
}
