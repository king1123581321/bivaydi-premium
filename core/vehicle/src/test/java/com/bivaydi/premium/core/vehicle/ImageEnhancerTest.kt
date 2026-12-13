package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.camera.EnhanceParams
import com.bivaydi.premium.core.vehicle.camera.EnhanceSmoother
import com.bivaydi.premium.core.vehicle.camera.ImageEnhanceMode
import com.bivaydi.premium.core.vehicle.camera.ImageEnhancer
import com.bivaydi.premium.core.vehicle.camera.LumaStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Hafif görüntü iyileştirme (renk matrisi; YZ netleştirme değil): karar, ısı koruması, titremesiz yumuşatma. */
class ImageEnhancerTest {

    private fun apply(p: EnhanceParams, v: Float): Float {
        val m = p.colorMatrix()
        return (m[0] * v + m[1] * v + m[2] * v + m[4]).coerceIn(0f, 255f) // gri girdi
    }

    @Test fun modeLabelsAndDefault() {
        assertEquals(listOf("Kapalı", "Otomatik", "Güçlü"), ImageEnhanceMode.entries.map { it.label })
        assertEquals(ImageEnhanceMode.AUTO, ImageEnhanceMode.DEFAULT)
        assertEquals(ImageEnhanceMode.AUTO, ImageEnhanceMode.fromOrdinal(99))
    }

    @Test fun thermalTurnsItselfOff() {
        assertEquals(ImageEnhanceMode.STRONG, ImageEnhancer.effectiveMode(ImageEnhanceMode.STRONG, 1))
        assertEquals(ImageEnhanceMode.AUTO, ImageEnhancer.effectiveMode(ImageEnhanceMode.STRONG, 2))
        assertEquals(ImageEnhanceMode.AUTO, ImageEnhancer.effectiveMode(ImageEnhanceMode.AUTO, 2))
        assertEquals(ImageEnhanceMode.OFF, ImageEnhancer.effectiveMode(ImageEnhanceMode.AUTO, 3))
        assertEquals(ImageEnhanceMode.OFF, ImageEnhancer.effectiveMode(ImageEnhanceMode.STRONG, 6))
        assertEquals(ImageEnhanceMode.OFF, ImageEnhancer.effectiveMode(ImageEnhanceMode.OFF, 0))
    }

    @Test fun offOrUnmeasurableIsIdentity() {
        assertTrue(ImageEnhancer.target(ImageEnhanceMode.OFF, LumaStats(10f, 50f, 90f)).isIdentity)
        assertTrue(ImageEnhancer.target(ImageEnhanceMode.AUTO, null).isIdentity)
    }

    @Test fun hazyDayIsStretchedWithinLimits() {
        val hazy = LumaStats(p5 = 80f, p50 = 130f, p95 = 180f)
        val auto = ImageEnhancer.target(ImageEnhanceMode.AUTO, hazy)
        val strong = ImageEnhancer.target(ImageEnhanceMode.STRONG, hazy)
        assertEquals(1.5f, auto.gain, 1e-4f) // sınır
        assertTrue(strong.gain > auto.gain && strong.gain <= 2.2f)
        // Kontrast iki yönde artar: koyular koyulaşır, açıklar açılır (beyazlar karartılmaz).
        assertTrue(apply(auto.copy(saturation = 1f), 80f) < 80f)
        assertTrue(apply(auto.copy(saturation = 1f), 180f) > 180f)
        assertEquals(124f, apply(auto.copy(saturation = 1f), 130f), 1f)
        assertTrue(auto.saturation > 1f)
    }

    @Test fun nightIsBrightenedAndDesaturated() {
        val night = LumaStats(p5 = 4f, p50 = 20f, p95 = 90f)
        val auto = ImageEnhancer.target(ImageEnhanceMode.AUTO, night)
        val strong = ImageEnhancer.target(ImageEnhanceMode.STRONG, night)
        assertTrue(apply(auto, 20f) > 35f)
        assertTrue(apply(auto, 4f) <= 9f) // siyahlar griye kalkmaz
        assertTrue(apply(strong, 20f) > apply(auto, 20f))
        assertTrue(auto.gain <= 2.0f && strong.gain <= 2.8f)
        assertTrue(auto.saturation < 1f && strong.saturation < 1f) // renk gürültüsü bastırma
    }

    @Test fun wellExposedDayStaysNearlyUntouched() {
        val good = LumaStats(p5 = 6f, p50 = 120f, p95 = 245f)
        val auto = ImageEnhancer.target(ImageEnhanceMode.AUTO, good)
        assertTrue(auto.gain in 1f..1.06f)
        assertTrue(abs(apply(auto.copy(saturation = 1f), 120f) - 120f) < 10f)
    }

    @Test fun saturationKeepsGreyGrey() {
        val m = EnhanceParams(gain = 1f, offset = 0f, saturation = 1.3f).colorMatrix()
        val r = m[0] * 100 + m[1] * 100 + m[2] * 100
        val g = m[5] * 100 + m[6] * 100 + m[7] * 100
        val b = m[10] * 100 + m[11] * 100 + m[12] * 100
        assertEquals(100f, r, 0.01f); assertEquals(100f, g, 0.01f); assertEquals(100f, b, 0.01f)
        assertEquals(1f, m[18], 0f) // alfa korunur
    }

    @Test fun lumaStatsPercentiles() {
        val px = IntArray(100) { i -> val v = i * 2; (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        val s = LumaStats.of(px)!!
        assertEquals(10f, s.p5, 1.5f)
        assertEquals(100f, s.p50, 1.5f)
        assertEquals(190f, s.p95, 1.5f)
        assertNull(LumaStats.of(IntArray(0)))
    }

    @Test fun smootherConvergesWithoutOvershootAndIsStableUnderFeedback() {
        val sm = EnhanceSmoother()
        val target = EnhanceParams(2f, -40f, 1.1f)
        var last = 1f
        repeat(30) {
            val p = sm.update(target)
            assertTrue(p.gain >= last && p.gain <= 2f)
            last = p.gain
        }
        assertEquals(2f, sm.current.gain, 0.01f)
        // Okuma filtreyi içeriyorsa: gözlenen yayılım = kazanç × ham yayılım. Salınım sönümlenmeli.
        val fb = EnhanceSmoother()
        val rawSpan = 100f
        val gains = ArrayList<Float>()
        repeat(60) {
            val observedSpan = rawSpan * fb.current.gain
            val t = ImageEnhancer.target(ImageEnhanceMode.STRONG, LumaStats(50f, 100f, 50f + observedSpan))
            gains += fb.update(t).gain
        }
        val tail = gains.takeLast(10)
        assertTrue("salınım: $tail", tail.max() - tail.min() < 0.02f)
        sm.reset()
        assertTrue(sm.current.isIdentity)
    }
}
