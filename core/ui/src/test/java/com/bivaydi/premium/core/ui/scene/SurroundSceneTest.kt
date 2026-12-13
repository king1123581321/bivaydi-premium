package com.bivaydi.premium.core.ui.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SurroundSceneTest {

    @Test fun weatherFromWmo() {
        assertEquals(SceneWeather.CLEAR, SceneWeather.fromWmoCode(null))
        assertEquals(SceneWeather.CLEAR, SceneWeather.fromWmoCode(0))
        assertEquals(SceneWeather.CLEAR, SceneWeather.fromWmoCode(3))
        assertEquals(SceneWeather.CLEAR, SceneWeather.fromWmoCode(45)) // sis: efekt yok
        assertEquals(SceneWeather.RAIN, SceneWeather.fromWmoCode(51))
        assertEquals(SceneWeather.RAIN, SceneWeather.fromWmoCode(63))
        assertEquals(SceneWeather.RAIN, SceneWeather.fromWmoCode(81))
        assertEquals(SceneWeather.RAIN, SceneWeather.fromWmoCode(95))
        assertEquals(SceneWeather.SNOW, SceneWeather.fromWmoCode(73))
        assertEquals(SceneWeather.SNOW, SceneWeather.fromWmoCode(86))
        assertEquals(SceneWeather.CLEAR, SceneWeather.fromWmoCode(-1))
    }

    @Test fun slipperyAndAnimated() {
        assertFalse(SurroundScene.EMPTY.slippery)
        assertFalse(SurroundScene.EMPTY.animated) // dururken, yağış yok → çizim döngüsü yok
        assertTrue(SurroundScene(weather = SceneWeather.SNOW).slippery)
        assertTrue(SurroundScene(weather = SceneWeather.RAIN).animated)
        assertTrue(SurroundScene(speedKmh = 40f).animated)
    }

    @Test fun captionPriorityAndLanguage() {
        assertNull(SceneTexts.alertCaption(SurroundScene.EMPTY))
        val lead = SurroundScene(leadAlert = SceneAlertLevel.WARNING, leadDistanceM = 12.7f, pedestrianAlert = true, blindSpotLeft = true)
        val text = SceneTexts.alertCaption(lead)!!
        assertTrue(text.contains("≈ 12 m"))
        assertTrue(text.contains("uyarı"))
        assertTrue(SceneTexts.alertIsSevere(lead))
        assertEquals("Önde yaya/bisikletli olabilir · uyarı", SceneTexts.alertCaption(SurroundScene(pedestrianAlert = true, blindSpotRight = true)))
        assertEquals("Kör noktada araç · sağ", SceneTexts.alertCaption(SurroundScene(blindSpotRight = true)))
        assertTrue(SceneTexts.alertIsSevere(SurroundScene(blindSpotRight = true)))
        assertEquals("Sol şerit çizgisine yaklaşıldı", SceneTexts.alertCaption(SurroundScene(laneAlert = SceneSide.LEFT)))
        // Veri yoksa (null) kör nokta satırı yok.
        assertNull(SceneTexts.alertCaption(SurroundScene(blindSpotLeft = null, blindSpotRight = false)))
    }

    @Test fun noSafetySystemWording() {
        val all = listOf(
            SceneTexts.DEMO, SceneTexts.SLIPPERY, SceneTexts.NO_CAMERA,
            SceneTexts.alertCaption(SurroundScene(leadAlert = SceneAlertLevel.CAUTION, leadDistanceM = 20f))!!,
        )
        all.forEach { assertFalse(it, it.lowercase().contains("güvenlik sistemi")) }
    }

    @Test fun perspectiveIsMonotonicAndCentered() {
        val p = ScenePerspective(1000f, 600f)
        assertEquals(p.egoY, p.y(0f), 0.01f)
        assertEquals(500f, p.x(0f, 30f), 0.01f)
        var prev = p.y(0f)
        for (d in listOf(5f, 10f, 20f, 50f, 100f)) {
            val y = p.y(d)
            assertTrue("uzak nokta ufka yaklaşmalı", y < prev && y > p.horizonY)
            prev = y
        }
        // Aynı yanal sapma uzakta daha küçük görünür.
        assertTrue(p.x(3.5f, 5f) - 500f > p.x(3.5f, 40f) - 500f)
        assertTrue(p.x(-3.5f, 10f) < 500f)
        assertTrue(p.metersToPx(1.8f, 10f) < p.metersToPx(1.8f, 0f))
        // Araç arkası (negatif) ekranın altına taşar ama sonsuza gitmez.
        assertTrue(p.y(-4f) > p.egoY && p.y(-100f).isFinite())
    }

    @Test fun stripesFlowWithSpeedAndStopWhenStopped() {
        assertEquals(0f, StripeFlow.advance(0f, 0f, 1000), 0.0001f)
        // 36 km/s = 10 m/sn → 100 ms'de 1 m.
        assertEquals(1f, StripeFlow.advance(0f, 36f, 100), 0.001f)
        // Periyotla sarılır.
        assertEquals(1f, StripeFlow.advance(11f, 36f, 200), 0.001f)
        // Uzun duraklama sıçrama yapmaz (≤ 500 ms sayılır).
        assertEquals(StripeFlow.advance(0f, 36f, 500), StripeFlow.advance(0f, 36f, 10_000), 0.0001f)
        assertEquals(0f, StripeFlow.advance(0f, Float.NaN, 100), 0f)
    }

    @Test fun dashesCoverRangeAndMoveTowardCar() {
        val a = StripeFlow.dashes(0f, 0f, 60f)
        assertTrue(a.isNotEmpty())
        a.forEach { (s, e) -> assertTrue(s >= 0f && e <= 60f && e > s && e - s <= StripeFlow.DASH_M + 0.001f) }
        val b = StripeFlow.dashes(1f, 0f, 60f)
        // Faz 1 m ilerleyince tam kesikler 1 m araca yaklaşır.
        val fullA = a.filter { it.second - it.first > 2.99f }.map { it.first }
        val fullB = b.filter { it.second - it.first > 2.99f }.map { it.first }
        assertTrue(fullA.containsAll(listOf(0f, 12f, 24f)))
        assertTrue(fullB.containsAll(listOf(11f, 23f, 35f)))
        assertTrue(StripeFlow.dashes(0f, 10f, 5f).isEmpty())
    }

    @Test fun frameLimiterCapsAt30() {
        val l = FrameLimiter(60)
        assertEquals(30, l.fps)
        var drawn = 0
        var t = 0L
        while (t < 1000L) { if (l.tryFrame(t)) drawn++; t += 16 } // 60 Hz vsync
        assertTrue("çizilen $drawn", drawn in 28..31)
        val still = FrameLimiter(0)
        assertFalse(still.tryFrame(0))
        assertEquals(Long.MAX_VALUE, still.periodMs)
        val slow = FrameLimiter(8)
        var n = 0; t = 0
        while (t < 1000L) { if (slow.tryFrame(t)) n++; t += 16 }
        assertTrue("8 fps → $n", n in 7..9)
    }

    @Test fun precipitationStaysInBounds() {
        assertEquals(0, PrecipField.count(SceneWeather.CLEAR))
        for (w in listOf(SceneWeather.RAIN, SceneWeather.SNOW)) {
            for (i in 0 until PrecipField.count(w)) {
                for (t in listOf(0L, 1234L, 99_999L, 5_000_000L)) {
                    val (x, y) = PrecipField.position(i, t, w)
                    assertTrue(x in 0f..1f && y in 0f..1f)
                }
            }
        }
        // Belirlenimli.
        assertEquals(PrecipField.position(7, 500L, SceneWeather.RAIN), PrecipField.position(7, 500L, SceneWeather.RAIN))
    }
}
