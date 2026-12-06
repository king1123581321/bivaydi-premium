package com.bivaydi.premium.feature.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArNavigationCoordinatorTest {
    private val k1 = ArNavigationCoordinator.maneuverKey(7, 1)
    private val k2 = ArNavigationCoordinator.maneuverKey(7, 2)

    private fun ArNavigationCoordinator.at(
        t: Long, d: Double?, v: Double = 10.0, key: Long? = k1, feed: CameraFeed = CameraFeed.LIVE,
    ) = update(ArInput(t, if (d == null) null else key, d, v, feed))

    @Test
    fun farFromManeuver_staysOnMap() {
        val c = ArNavigationCoordinator()
        assertEquals(ArView.MAP, c.at(0, 900.0).view)
        assertEquals(ArView.MAP, c.at(1_000, 600.0, v = 8.0).view)
    }

    @Test
    fun within150m_switchesToAr() {
        val c = ArNavigationCoordinator()
        c.at(0, 400.0, v = 5.0)
        val d = c.at(5_000, 149.0, v = 5.0)
        assertEquals(ArView.AR, d.view)
        assertTrue(d.autoWantsAr)
        assertFalse(d.bigTurnCard)
    }

    @Test
    fun etaTrigger_isSpeedBased() {
        // 300 m @ 30 m/s → 10 sn ≤ 12 sn → AR
        assertEquals(ArView.AR, ArNavigationCoordinator().at(0, 300.0, v = 30.0).view)
        // 300 m @ 10 m/s → 30 sn → harita
        assertEquals(ArView.MAP, ArNavigationCoordinator().at(0, 300.0, v = 10.0).view)
        // Durunca ETA anlamsız
        assertNull(ArNavigationCoordinator().etaSeconds(300.0, 0.5))
    }

    @Test
    fun etaTrigger_isCappedFar() {
        // 700 m @ 70 m/s → 10 sn ama 600 m sınırının ötesinde
        assertEquals(ArView.MAP, ArNavigationCoordinator().at(0, 700.0, v = 70.0).view)
    }

    @Test
    fun hysteresis_noFlappingAround150m() {
        val c = ArNavigationCoordinator()
        assertEquals(ArView.AR, c.at(0, 149.0, v = 0.5).view)
        var t = 0L
        repeat(40) { i ->
            t += 500
            val d = if (i % 2 == 0) 152.0 else 148.0
            assertEquals("t=$t", ArView.AR, c.at(t, d, v = 0.5).view)
        }
        // GPS sıçraması 230 m (bant içinde, aynı manevra) → AR kalır
        assertEquals(ArView.AR, c.at(t + 500, 230.0, v = 0.5).view)
    }

    @Test
    fun afterTurn_farNextManeuver_returnsToMap_afterHoldAndDwell() {
        val c = ArNavigationCoordinator()
        assertEquals(ArView.AR, c.at(0, 140.0, v = 20.0).view)
        // 0,5 sn sonra adım ilerledi (denetleyici 30 m kala ilerletir), sıradaki manevra 1 km
        assertEquals(ArView.AR, c.at(500, 1_000.0, v = 20.0, key = k2).view)
        // Dönüş tutması (3 sn + 35 m) sürüyor
        assertEquals(ArView.AR, c.at(2_000, 990.0, v = 20.0, key = k2).view)
        // Tutma bitti ama girişten bu yana 4 sn dolmadı → hâlâ AR
        assertEquals(ArView.AR, c.at(3_600, 960.0, v = 20.0, key = k2).view)
        // 4 sn doldu → harita
        assertEquals(ArView.MAP, c.at(4_100, 950.0, v = 20.0, key = k2).view)
    }

    @Test
    fun afterTurn_vehicleStoppedMidTurn_keepsAr() {
        val c = ArNavigationCoordinator()
        c.at(0, 140.0, v = 10.0)
        c.at(1_000, 900.0, v = 0.0, key = k2)
        // Araç dönüş ortasında duruyor (yaya): 35 m kat edilmedi → AR kalır
        assertEquals(ArView.AR, c.at(9_000, 900.0, v = 0.0, key = k2).view)
        // ama sonsuza dek değil (20 sn üst sınır)
        assertEquals(ArView.MAP, c.at(22_000, 900.0, v = 0.0, key = k2).view)
    }

    @Test
    fun afterTurn_nextManeuverInBand_staysAr() {
        val c = ArNavigationCoordinator()
        c.at(0, 140.0, v = 10.0)
        var t = 0L
        // Sıradaki manevra 200 m (150–250 bandı): uzun süre sonra bile AR kalır
        repeat(20) { t += 500; assertEquals(ArView.AR, c.at(t, 200.0 - it, v = 1.0, key = k2).view) }
    }

    @Test
    fun movingAwayFromLatchedManeuver_exits() {
        val c = ArNavigationCoordinator()
        c.at(0, 140.0)
        assertEquals(ArView.AR, c.at(5_000, 240.0).view) // 150–250 bandı
        assertEquals(ArView.MAP, c.at(6_000, 420.0).view) // yanlış yol: uzaklaşıyor
    }

    @Test
    fun etaEntry_stopAtLight_doesNotFlap() {
        val c = ArNavigationCoordinator()
        // Otoyol hızıyla 400 m'de ETA ile girildi
        assertEquals(ArView.AR, c.at(0, 400.0, v = 40.0).view)
        // Trafik ışığında durdu (ETA yok), 380 m: aynı manevraya kilitli → AR kalır
        var t = 0L
        repeat(30) { t += 500; assertEquals(ArView.AR, c.at(t, 380.0, v = 0.0).view) }
        // Girişten 60 m'den fazla uzaklaştı → çıkar
        assertEquals(ArView.MAP, c.at(t + 500, 470.0, v = 5.0).view)
    }

    @Test
    fun dwell_preventsQuickReentry() {
        val c = ArNavigationCoordinator()
        c.at(0, 140.0, v = 0.0)
        c.at(1_000, 900.0, v = 0.0, key = k2) // dönüş geçti
        c.at(21_000, 900.0, v = 0.0, key = k2) // tutma üst sınırı → harita
        assertEquals(ArView.MAP, c.decision.view)
        val k3 = ArNavigationCoordinator.maneuverKey(8, 1)
        // Hemen yeni bir yakın manevra (yeniden rota): 4 sn bekleme
        assertEquals(ArView.MAP, c.at(22_000, 120.0, v = 0.0, key = k3).view)
        assertEquals(ArView.AR, c.at(25_100, 120.0, v = 0.0, key = k3).view)
    }

    @Test
    fun manualOff_respectedUntilManeuverPasses() {
        val c = ArNavigationCoordinator()
        assertEquals(ArView.AR, c.at(0, 120.0).view)
        assertEquals(ArManual.FORCE_MAP, c.toggleManual(k1))
        assertEquals(ArView.MAP, c.at(100, 110.0).view)
        assertEquals(ArView.MAP, c.at(6_000, 60.0).view)
        // Manevra geçti; sıradaki 100 m → elle seçim kalkar, otomatik beklemeden AR
        val d = c.at(6_500, 100.0, key = k2)
        assertEquals(ArManual.NONE, d.manual)
        assertEquals(ArView.AR, d.view)
    }

    @Test
    fun manualOn_farAway_thenSecondPressReturnsToAuto() {
        val c = ArNavigationCoordinator()
        assertEquals(ArView.MAP, c.at(0, 2_000.0).view)
        assertEquals(ArManual.FORCE_AR, c.toggleManual(k1))
        assertEquals(ArView.AR, c.at(100, 1_990.0).view)
        assertEquals(ArManual.NONE, c.toggleManual(k1))
        assertEquals(ArView.MAP, c.at(200, 1_980.0).view)
    }

    @Test
    fun manualOn_releasedAfterManeuver_autoTakesOverInAr() {
        val c = ArNavigationCoordinator()
        c.at(0, 2_000.0, v = 15.0)
        c.toggleManual(k1)
        assertEquals(ArView.AR, c.at(100, 1_000.0, v = 15.0).view)
        // Manevra geçti, sıradaki uzak: AR dönüş tutması kadar kalır, sonra haritaya
        val d = c.at(200, 1_500.0, v = 15.0, key = k2)
        assertEquals(ArManual.NONE, d.manual)
        assertEquals(ArView.AR, d.view)
        var t = 200L
        // Elle seçimin bırakıldığı andan (t=200) itibaren 4 sn boyunca AR
        while (t < 3_950L) { t += 250; assertEquals("t=$t", ArView.AR, c.at(t, 1_450.0, v = 15.0, key = k2).view) }
        assertEquals(ArView.MAP, c.at(4_400, 1_440.0, v = 15.0, key = k2).view)
    }

    @Test
    fun cameraFailures_fallBackToMapWithBigCard_neverAr() {
        for (feed in listOf(CameraFeed.DARK, CameraFeed.LOST, CameraFeed.UNAVAILABLE)) {
            val d = ArNavigationCoordinator().at(0, 100.0, feed = feed)
            assertEquals(feed.name, ArView.MAP, d.view)
            assertEquals(feed, d.fallback)
            assertTrue(d.bigTurnCard)
            assertTrue(d.wantsAr)
        }
    }

    @Test
    fun cameraStarting_showsMapWithoutFailure_thenAr() {
        val c = ArNavigationCoordinator()
        val d = c.at(0, 100.0, feed = CameraFeed.STARTING)
        assertEquals(ArView.MAP, d.view)
        assertNull(d.fallback)
        assertEquals(ArView.AR, c.at(300, 97.0).view)
    }

    @Test
    fun darkness_recovered_returnsToAr() {
        val c = ArNavigationCoordinator()
        assertEquals(ArView.AR, c.at(0, 140.0).view)
        assertEquals(ArView.MAP, c.at(500, 135.0, feed = CameraFeed.DARK).view) // anında, beklemesiz
        assertEquals(ArView.AR, c.at(1_000, 130.0).view)
    }

    @Test
    fun routeCleared_exitsImmediately() {
        val c = ArNavigationCoordinator()
        c.at(0, 100.0)
        val d = c.at(300, null)
        assertEquals(ArView.MAP, d.view)
        assertFalse(d.bigTurnCard)
    }

    @Test
    fun cameraWarmup_startsBeforeTrigger() {
        val c = ArNavigationCoordinator()
        assertFalse(c.at(0, 1_000.0, v = 10.0).keepCameraWarm)
        assertTrue(c.at(100, 280.0, v = 10.0).keepCameraWarm)
        assertEquals(ArView.MAP, c.decision.view)
    }

    @Test
    fun feedResolver_coversStates() {
        val r = CameraFeedResolver
        assertEquals(CameraFeed.UNAVAILABLE, r.resolve(false, false, null, null, 0, false))
        assertEquals(CameraFeed.UNAVAILABLE, r.resolve(true, true, 0, 100, 200, false))
        assertEquals(CameraFeed.STARTING, r.resolve(true, false, 1_000, null, 2_000, false))
        assertEquals(CameraFeed.UNAVAILABLE, r.resolve(true, false, 1_000, null, 6_000, false))
        assertEquals(CameraFeed.LIVE, r.resolve(true, false, 1_000, 5_900, 6_000, false))
        assertEquals(CameraFeed.LOST, r.resolve(true, false, 1_000, 3_000, 6_000, false))
        assertEquals(CameraFeed.DARK, r.resolve(true, false, 1_000, 5_900, 6_000, true))
        // Eski oturumdan kalan kare yeni açılışı "canlı" yapmaz
        assertEquals(CameraFeed.STARTING, r.resolve(true, false, 5_000, 4_900, 5_500, false))
    }

    @Test
    fun darkness_hasHysteresisAndHoldTime() {
        val det = DarknessDetector(enterLuma = 16.0, exitLuma = 26.0, holdMs = 2_000)
        assertFalse(det.update(10.0, 0))
        assertFalse(det.update(10.0, 1_500))
        assertTrue(det.update(10.0, 2_100))
        // 20: eşikler arası → karanlık kalır
        assertTrue(det.update(20.0, 5_000))
        assertTrue(det.update(30.0, 6_000))
        assertTrue(det.update(30.0, 7_000))
        assertFalse(det.update(30.0, 8_100))
    }

    @Test
    fun meanLuma_ofWhiteAndBlack() {
        assertEquals(0.0, DarknessDetector.meanLuma(IntArray(4) { 0xFF000000.toInt() }), 0.01)
        assertEquals(255.0, DarknessDetector.meanLuma(IntArray(4) { 0xFFFFFFFF.toInt() }), 1.0)
        assertEquals(0.0, DarknessDetector.meanLuma(IntArray(0)), 0.0)
    }
}
