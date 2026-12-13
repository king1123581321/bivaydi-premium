package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.camera.CameraFit
import com.bivaydi.premium.core.vehicle.camera.PreviewFit
import com.bivaydi.premium.core.vehicle.camera.ProducerTransform
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 2026-12-13 araç fotoğrafı: kamera görüntüsü ekranı tam kaplamıyordu. Önizleme yerleşimi tek saf fonksiyonda
 * ([PreviewFit]); ekrandaki TextureView matrisi ve model girdisi bunu kullanır. Her yön (0/90/180/270), her oran ve
 * üretici dönüşümü (Camera2'nin sensör yönü için eksen değişimi, HAL kırpması) için görünüm TAM dolmalı, oran korunmalı.
 */
class PreviewFitTest {
    private val eps = 0.01f
    private val views = listOf(1920f to 1080f, 1160f to 690f, 1792f to 720f, 960f to 1080f, 720f to 1000f, 440f to 600f)
    private val buffers = listOf(1280 to 720, 1920 to 1080, 1440 to 1080, 640 to 480)
    private val producers = listOf(
        ProducerTransform.IDENTITY,
        ProducerTransform(swapsAxes = true),
        ProducerTransform(cropX = 0.75f),
        ProducerTransform(swapsAxes = true, cropX = 1f, cropY = 0.5f),
    )

    private fun map(m: FloatArray, x: Float, y: Float) = (m[0] * x + m[1] * y + m[2]) to (m[3] * x + m[4] * y + m[5])

    @Test fun alwaysFillsViewWithCorrectAspectForAllRotationsAndProducers() {
        for ((vw, vh) in views) for ((bw, bh) in buffers) for (rot in listOf(0, 90, 180, 270)) for (p in producers) {
            val tag = "view=${vw}x$vh buf=${bw}x$bh rot=$rot producer=$p"
            val m = PreviewFit.values(vw, vh, bw, bh, rot, 0, p)
            val pts = listOf(0f to 0f, vw to 0f, 0f to vh, vw to vh).map { (x, y) -> map(m, x, y) }
            val minX = pts.minOf { it.first }; val maxX = pts.maxOf { it.first }
            val minY = pts.minOf { it.second }; val maxY = pts.maxOf { it.second }
            assertTrue("sol/üst boşluk: $tag", minX <= eps && minY <= eps)
            assertTrue("sağ/alt boşluk: $tag", maxX >= vw - eps && maxY >= vh - eps)
            // Yalnız 90'ın katı: eğiklik (shear) yok — eksenler dik kalır.
            assertEquals("eğik: $tag", 0f, m[0] * m[1] + m[3] * m[4], 1e-3f * vw)
            // İçeriğin görünüm-x kenarı / görünüm-y kenarı = gerçek içerik oranı (üretici dönüşümü dahil).
            val (cw, ch) = p.contentSize(bw, bh)
            val edgeX = hypot(m[0] * vw, m[3] * vw)
            val edgeY = hypot(m[1] * vh, m[4] * vh)
            assertEquals("oran bozuk: $tag", cw / ch, edgeX / edgeY, 0.002f * cw / ch)
            // En az kırpma: bir eksen tam oturur.
            assertTrue("gereğinden çok kırpma: $tag", abs((maxX - minX) - vw) < 0.5f || abs((maxY - minY) - vh) < 0.5f)
            // Merkez merkezde kalır (kayma yok).
            val c = map(m, vw / 2, vh / 2)
            assertEquals("kayık: $tag", vw / 2, c.first, 0.05f)
            assertEquals("kayık: $tag", vh / 2, c.second, 0.05f)
        }
    }

    @Test fun rotationIsClockwiseAsTheRotateButton() {
        val (w, h) = 1600f to 900f
        fun corner(rot: Int) = map(PreviewFit.values(w, h, 1280, 720, rot), 0f, 0f)
        val (x0, y0) = corner(0); assertTrue(x0 <= 0.01f && y0 <= 0.01f) // sol üst
        val (x90, y90) = corner(90); assertTrue(x90 > w / 2 && y90 < h / 2) // sağ üst
        val (x180, y180) = corner(180); assertTrue(x180 > w / 2 && y180 > h / 2) // sağ alt
        val (x270, y270) = corner(270); assertTrue(x270 < w / 2 && y270 > h / 2) // sol alt
    }

    @Test fun displayRotationIsCompensated() {
        assertEquals(270, PreviewFit.totalRotation(0, 90))
        assertEquals(0, PreviewFit.totalRotation(90, 90))
        assertEquals(90, PreviewFit.totalRotation(90))
        assertArrayEquals(PreviewFit.values(1000f, 600f, 1280, 720, 270), PreviewFit.values(1000f, 600f, 1280, 720, 0, 90), 1e-4f)
    }

    @Test fun identityProducerMatchesLegacyCameraFit() {
        for (rot in listOf(0, 90, 180, 270)) {
            assertArrayEquals(CameraFit.centerCrop(1160f, 690f, 1280, 720, rot), PreviewFit.values(1160f, 690f, 1280, 720, rot), 1e-4f)
        }
    }

    /** Model girdisi: ham getBitmap karesi (görünüme gerilmiş) → görünüm → PreviewFit → 480×270 de tam dolmalı. */
    @Test fun modelInputUsesSameFitAndFillsFrame() {
        val (vw, vh) = 1920f to 1080f
        for (rot in listOf(0, 90, 180, 270)) for (p in producers) {
            val rawW = if (rot % 180 == 0) 480f else 270f
            val rawH = if (rot % 180 == 0) 270f else 480f
            val m = PreviewFit.values(vw, vh, 1280, 720, rot, 0, p)
            val pts = listOf(0f to 0f, rawW to 0f, 0f to rawH, rawW to rawH).map { (x, y) ->
                val (vx, vy) = map(m, x * vw / rawW, y * vh / rawH)
                vx * 480f / vw to vy * 270f / vh
            }
            assertTrue("rot=$rot $p", pts.minOf { it.first } <= 0.01f && pts.maxOf { it.first } >= 479.99f)
            assertTrue("rot=$rot $p", pts.minOf { it.second } <= 0.01f && pts.maxOf { it.second } >= 269.99f)
        }
    }

    // ---- SurfaceTexture doku matrisi → üretici dönüşümü ----

    @Test fun textureMatrixDecoding() {
        // Dönüşümsüz kamera karesi: GLConsumer dikey çevirme matrisi.
        val flipV = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)
        assertEquals(ProducerTransform.IDENTITY, ProducerTransform.fromTextureMatrix(flipV))
        // Sensör 90° (eksen değişimi).
        val rot90 = floatArrayOf(0f, -1f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
        val p = ProducerTransform.fromTextureMatrix(rot90)
        assertTrue(p.swapsAxes)
        assertEquals(720f to 1280f, p.contentSize(1280, 720))
        // HAL kırpması: karenin 2/3'ü.
        val crop = floatArrayOf(0.6667f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)
        val pc = ProducerTransform.fromTextureMatrix(crop)
        assertFalse(pc.swapsAxes)
        assertEquals(0.6667f, pc.cropX, 1e-4f)
        assertEquals(1f, pc.cropY, 0f)
        assertTrue(pc.label().contains("kırpma"))
        // Süzgeç payı (%1) kırpma sayılmaz; geçersiz matrisler özdeş.
        val tiny = flipV.copyOf().also { it[0] = 0.995f }
        assertEquals(ProducerTransform.IDENTITY, ProducerTransform.fromTextureMatrix(tiny))
        assertEquals(ProducerTransform.IDENTITY, ProducerTransform.fromTextureMatrix(FloatArray(16)))
        assertEquals(ProducerTransform.IDENTITY, ProducerTransform.fromTextureMatrix(FloatArray(16) { Float.NaN }))
        assertEquals(ProducerTransform.IDENTITY, ProducerTransform.fromTextureMatrix(FloatArray(4)))
        assertEquals("", ProducerTransform.IDENTITY.label())
    }
}
