package com.bivaydi.premium.core.vehicle.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

/** 2026-12: Bluetooth / Wi-Fi tetikleri, süreli eşik, gün koşulu, sürüş süresi, güneş yüksekliği ve yeni şablonlar. */
class AutomationNewTriggersTest {
    private val home = 41.0 to 28.0
    private fun engine() = AutomationEngine { ref -> if (ref == PlaceSpec.HOME) home else null }

    private fun sig(t: Long, values: Map<Signal, Double> = emptyMap(), minute: Int = 600, day: Int = 1, lat: Double? = null, lon: Double? = null) =
        AutomationSignals(t, 100, day, minute, values, null, lat, lon, 10f)

    private fun flow(vararg tr: Trigger, cond: List<Condition> = emptyList(), cd: Int = 1) =
        AutomationFlow("f", "Akış", true, cd, tr.toList(), cond, listOf(Action.Notify("x")))

    // ------------------------------------------------------------------ Bluetooth

    @Test fun bluetoothConnectAndDisconnect() {
        val e = engine()
        val on = flow(Trigger.Bluetooth(connected = true))
        val off = flow(Trigger.Bluetooth(connected = false)).copy(id = "g")
        val s = sig(1_000)
        val c = e.onEvent(listOf(on, off), AutomationEvent.BluetoothChanged(true, "Yasir iPhone", "AA:BB:CC:DD:EE:FF"), s, 1_000)
        assertEquals(listOf("f"), c.fires.map { it.flow.id })
        val d = e.onEvent(listOf(on, off), AutomationEvent.BluetoothChanged(false, "Yasir iPhone", "AA:BB:CC:DD:EE:FF"), s, 2_000)
        assertEquals(listOf("g"), d.fires.map { it.flow.id })
    }

    @Test fun bluetoothDeviceFilterByNameOrMac() {
        assertTrue(AutomationEngine.deviceMatches(null, "x", null))
        assertTrue(AutomationEngine.deviceMatches("  ", null, null))
        assertTrue(AutomationEngine.deviceMatches("yasir iphone", "Yasir iPhone", null))
        assertTrue(AutomationEngine.deviceMatches("aa:bb:cc:dd:ee:ff", null, "AA:BB:CC:DD:EE:FF"))
        assertFalse(AutomationEngine.deviceMatches("Yasir", "Yasir iPhone", "AA:BB"))
        assertFalse(AutomationEngine.deviceMatches("Yasir iPhone", null, null))

        val e = engine()
        val f = listOf(flow(Trigger.Bluetooth(true, "Yasir iPhone")))
        assertTrue(e.onEvent(f, AutomationEvent.BluetoothChanged(true, "Kulaklık", null), sig(1), 1).fires.isEmpty())
        assertEquals(1, e.onEvent(f, AutomationEvent.BluetoothChanged(true, "yasir IPHONE", null), sig(1), 1).fires.size)
    }

    @Test fun bluetoothRespectsConditionsAndCooldown() {
        val e = engine()
        val f = listOf(flow(Trigger.Bluetooth(false), cond = listOf(Condition.Range(Signal.SPEED_KMH, max = 3.0)), cd = 300))
        val ev = AutomationEvent.BluetoothChanged(false, null, null)
        // Hız verisi yok → koşul sağlanmaz (sürüşte BT kopması Nöbetçi açmasın).
        val r0 = e.onEvent(f, ev, sig(1_000), 1_000)
        assertTrue(r0.fires.isEmpty()); assertEquals(1, r0.skips.size)
        // Hız 60 → koşul sağlanmaz.
        assertTrue(e.onEvent(f, ev, sig(2_000, mapOf(Signal.SPEED_KMH to 60.0)), 2_000).fires.isEmpty())
        // Duruyor → çalışır; aralık dolmadan tekrar çalışmaz.
        assertEquals(1, e.onEvent(f, ev, sig(3_000, mapOf(Signal.SPEED_KMH to 0.0)), 3_000).fires.size)
        assertTrue(e.onEvent(f, ev, sig(4_000, mapOf(Signal.SPEED_KMH to 0.0)), 4_000).fires.isEmpty())
    }

    @Test fun listensOnlyWhenNeeded() {
        val e = engine()
        assertFalse(e.listensBluetooth(listOf(flow(Trigger.Button))))
        assertTrue(e.listensBluetooth(listOf(flow(Trigger.Bluetooth()))))
        assertFalse(e.listensBluetooth(listOf(flow(Trigger.Bluetooth()).copy(enabled = false))))
        assertTrue(e.listensWifi(listOf(flow(Trigger.Wifi()))))
    }

    // ------------------------------------------------------------------ Wi-Fi

    @Test fun wifiSsidMatchingIgnoresQuotes() {
        assertEquals("EvAgi", AutomationEngine.cleanSsid("\"EvAgi\""))
        assertNull(AutomationEngine.cleanSsid("<unknown ssid>"))
        assertNull(AutomationEngine.cleanSsid(""))
        assertTrue(AutomationEngine.ssidMatches(null, null))
        assertTrue(AutomationEngine.ssidMatches("EvAgi", "\"EvAgi\""))
        assertFalse(AutomationEngine.ssidMatches("EvAgi", "<unknown ssid>"))
        assertFalse(AutomationEngine.ssidMatches("EvAgi", "Ofis"))

        val e = engine()
        val f = listOf(flow(Trigger.Wifi(true, "EvAgi")))
        assertTrue(e.onEvent(f, AutomationEvent.WifiChanged(true, "Ofis"), sig(1), 1).fires.isEmpty())
        assertTrue(e.onEvent(f, AutomationEvent.WifiChanged(false, "EvAgi"), sig(1), 1).fires.isEmpty())
        assertEquals(1, e.onEvent(f, AutomationEvent.WifiChanged(true, "\"EvAgi\""), sig(1), 1).fires.size)
    }

    @Test fun wifiWithHomeCondition() {
        val e = engine()
        val f = listOf(flow(Trigger.Wifi(), cond = listOf(Condition.Location(PlaceSpec(PlaceSpec.HOME, radiusM = 300), true))))
        val ev = AutomationEvent.WifiChanged(true, null)
        assertTrue(e.onEvent(f, ev, sig(1, lat = 41.1, lon = 28.1), 1).fires.isEmpty())
        assertEquals(1, e.onEvent(f, ev, sig(2, lat = 41.0005, lon = 28.0), 2).fires.size)
    }

    // ------------------------------------------------------------------ süreli eşik

    private fun speed(e: AutomationEngine, f: List<AutomationFlow>, t: Long, v: Double?) =
        e.onSignals(f, sig(t, if (v == null) emptyMap() else mapOf(Signal.SPEED_KMH to v))).fires.size

    @Test fun thresholdHoldFiresAfterSustainedSeconds() {
        val e = engine()
        val f = listOf(flow(Trigger.Threshold(Signal.SPEED_KMH, 120.0, Direction.UP, holdSec = 30), cd = 1))
        assertEquals(0, speed(e, f, 0, 100.0))          // taban: kurulu
        assertEquals(0, speed(e, f, 1_000, 125.0))      // sayaç başlar
        assertEquals(0, speed(e, f, 20_000, 130.0))
        assertEquals(0, speed(e, f, 30_000, 119.0))     // histerezis içinde: sayaç sürer
        assertEquals(1, speed(e, f, 31_000, 125.0))     // 30 sn doldu
        assertEquals(0, speed(e, f, 70_000, 125.0))     // bir kez
        assertEquals(0, speed(e, f, 71_000, 110.0))     // yeniden kurulur
        assertEquals(0, speed(e, f, 72_000, 125.0))
        assertEquals(0, speed(e, f, 90_000, 125.0))
        assertEquals(1, speed(e, f, 102_000, 125.0))
    }

    @Test fun thresholdHoldResetsWhenDroppingBelowOrDataLost() {
        val e = engine()
        val f = listOf(flow(Trigger.Threshold(Signal.SPEED_KMH, 120.0, Direction.UP, holdSec = 30)))
        speed(e, f, 0, 100.0)
        speed(e, f, 1_000, 125.0)
        assertEquals(0, speed(e, f, 20_000, 110.0))     // eşik altına düştü → sayaç sıfır
        assertEquals(0, speed(e, f, 21_000, 125.0))
        assertEquals(0, speed(e, f, 45_000, 125.0))     // 24 sn: henüz değil
        assertEquals(0, speed(e, f, 46_000, null))      // GPS kesildi → sayaç sıfır
        assertEquals(0, speed(e, f, 47_000, 125.0))
        assertEquals(0, speed(e, f, 70_000, 125.0))
        assertEquals(1, speed(e, f, 77_000, 125.0))
    }

    @Test fun thresholdHoldAlreadyAboveAtStartDoesNotFire() {
        val e = engine()
        val f = listOf(flow(Trigger.Threshold(Signal.SPEED_KMH, 120.0, Direction.UP, holdSec = 5)))
        assertEquals(0, speed(e, f, 0, 130.0))
        assertEquals(0, speed(e, f, 60_000, 130.0))
    }

    @Test fun instantThresholdUnchanged() {
        val e = engine()
        val f = listOf(flow(Trigger.Threshold(Signal.PRECIP_MMH, 0.3, Direction.UP)))
        fun rain(t: Long, v: Double) = e.onSignals(f, sig(t, mapOf(Signal.PRECIP_MMH to v))).fires.size
        assertEquals(0, rain(0, 0.0))
        assertEquals(1, rain(1_000, 0.5))
        assertEquals(0, rain(2_000, 2.0))
        assertEquals(0, rain(3_000, 0.25))   // histerezis içinde
        assertEquals(0, rain(4_000, 0.0))
        assertEquals(1, rain(5_000, 0.4))
    }

    // ------------------------------------------------------------------ gün koşulu

    @Test fun timeRangeWithWeekdays() {
        val e = engine()
        val f = flow(Trigger.Button, cond = listOf(Condition.TimeRange(7 * 60, 9 * 60, setOf(1, 2, 3, 4, 5))))
        assertNull(e.failedCondition(f, sig(0, minute = 8 * 60, day = 3)))
        assertNotNull(e.failedCondition(f, sig(0, minute = 8 * 60, day = 6)))     // cumartesi
        assertNotNull(e.failedCondition(f, sig(0, minute = 10 * 60, day = 3)))
        val any = flow(Trigger.Button, cond = listOf(Condition.TimeRange(7 * 60, 9 * 60)))
        assertNull(e.failedCondition(any, sig(0, minute = 8 * 60, day = 7)))
    }

    // ------------------------------------------------------------------ sürüş süresi

    @Test fun driveTimerCountsAndResetsOnBreak() {
        val d = DriveTimer()
        val min = 60_000L
        assertNull(d.onSample(0, 0.0))
        assertNull(d.onSample(min, null))
        assertEquals(0.0, d.onSample(2 * min, 50.0)!!, 1e-9)
        assertEquals(60.0, d.onSample(62 * min, 80.0)!!, 1e-9)
        // Kısa duruş (5 dk) sayacı sıfırlamaz.
        d.onSample(63 * min, 0.0)
        assertEquals(66.0, d.onSample(68 * min, 0.0)!!, 1e-9)
        assertEquals(68.0, d.onSample(70 * min, 60.0)!!, 1e-9)
        // 10 dk mola → sıfır.
        d.onSample(71 * min, 0.0)
        assertNull(d.onSample(81 * min, 0.0))
        assertEquals(0.0, d.onSample(82 * min, 40.0)!!, 1e-9)
    }

    @Test fun driveMinutesTriggerAt120() {
        val e = engine()
        val f = listOf(flow(Trigger.Threshold(Signal.DRIVE_MIN, 120.0, Direction.UP)))
        fun at(t: Long, v: Double) = e.onSignals(f, sig(t, mapOf(Signal.DRIVE_MIN to v))).fires.size
        assertEquals(0, at(0, 0.0))
        assertEquals(0, at(1_000, 119.0))
        assertEquals(1, at(2_000, 120.0))
        assertEquals(0, at(3_000, 150.0))
    }

    // ------------------------------------------------------------------ güneş

    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int) = LocalDateTime.of(y, mo, d, h, mi).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test fun sunElevationIstanbul() {
        val lat = 41.0082; val lon = 28.9784
        // 21 Haziran 10:10 UTC ≈ İstanbul öğle: ~72°
        assertEquals(72.0, SunPosition.elevationDeg(lat, lon, ms(2026, 6, 21, 10, 10)), 1.5)
        // Gece yarısı: ufkun çok altında
        assertTrue(SunPosition.elevationDeg(lat, lon, ms(2026, 6, 21, 21, 0)) < -20)
        // 14 Aralık gün batımı ≈ 17:37 yerel (UTC+3 → 14:37 UTC): ufka yakın
        assertEquals(-0.8, SunPosition.elevationDeg(lat, lon, ms(2026, 12, 14, 14, 37)), 1.5)
        // Aralık öğlesi ≈ 25,6°
        assertEquals(25.6, SunPosition.elevationDeg(lat, lon, ms(2026, 12, 14, 10, 0)), 1.5)
    }

    @Test fun sunsetTriggerFiresOnceGoingDown() {
        val e = engine()
        val f = listOf(flow(Trigger.Threshold(Signal.SUN_ELEV_DEG, -0.8, Direction.DOWN)))
        fun at(t: Long, v: Double) = e.onSignals(f, sig(t, mapOf(Signal.SUN_ELEV_DEG to v))).fires.size
        assertEquals(0, at(0, 5.0))
        assertEquals(0, at(1_000, 0.0))
        assertEquals(1, at(2_000, -1.0))
        assertEquals(0, at(3_000, -10.0))
    }

    // ------------------------------------------------------------------ şablonlar ve güvenlik

    private val newKeys = listOf(
        "bt_welcome", "bt_leave_sentry", "home_wifi_sync", "rain_start", "speed120_hold",
        "low_battery_charger", "morning_commute", "home_5min", "long_drive_break", "sunset_night_theme",
    )

    @Test fun tenNewTemplatesPresentWithTurkishDescriptions() {
        val byKey = AutomationTemplates.all.associateBy { it.key }
        assertEquals(AutomationTemplates.all.size, byKey.size)  // anahtarlar benzersiz
        newKeys.forEach { k ->
            val t = byKey[k]
            assertNotNull("şablon yok: $k", t)
            assertTrue(t!!.title.isNotBlank() && t.subtitle.length >= 20)
        }
        assertEquals(
            "Klima/kilit gibi araç konfor komutları yalnız Ayarlar → Araç konfor kontrolleri açıkken çalışır; sürüş komutları hiç yoktur.",
            AutomationTemplates.VEHICLE_COMMAND_NOTE,
        )
    }

    @Test fun everyTemplatePassesAutomationSafety() {
        var n = 0
        for (t in AutomationTemplates.all) {
            val f = t.build("t${++n}")
            assertTrue(t.key, f.triggers.isNotEmpty() && f.actions.isNotEmpty())
            assertTrue(t.key, f.triggers.size <= AutomationFlow.MAX_TRIGGERS && f.actions.size <= AutomationFlow.MAX_ACTIONS)
            for (a in f.actions) {
                val type = AutomationCodec.actionMap(a)["type"] as String
                assertTrue("${t.key}: $type izinli değil", type in AutomationSafety.ALLOWED_ACTIONS)
                assertFalse("${t.key}: $type yasak", AutomationSafety.isForbiddenActionType(type))
                if (a is Action.OpenScreen) assertTrue(AutomationSafety.isValidRoute(a.route))
                if (a is Action.Http) assertNull(HttpPolicy.urlProblem(a.url))
            }
            // Şablon JSON'u codec doğrulamasından (araca yazma reddi dahil) geçer ve aynen geri okunur.
            val r = AutomationCodec.decode(AutomationCodec.encodeFlow(f))
            assertTrue("${t.key}: ${r.errors}", r.ok)
            assertFalse(r.forbidden)
            assertEquals(f, r.flows.single())
        }
    }

    @Test fun noTemplateMentionsLockOrClimateCommands() {
        val words = listOf("unlock", "lock", "kilit", "klima", "climate", "door", "kapı")
        for (t in AutomationTemplates.all) {
            val json = AutomationCodec.encodeFlow(t.build("x"), pretty = false).lowercase()
            words.forEach { w -> assertFalse("${t.key} içinde '$w'", json.contains("\"type\":\"$w")) }
        }
    }

    @Test fun newActionTypesAreAllowedButVehicleWritesStillRejected() {
        listOf("speak", "sentry", "navigate_charger", "app_theme").forEach {
            assertTrue(it in AutomationSafety.ALLOWED_ACTIONS); assertFalse(AutomationSafety.isForbiddenActionType(it))
        }
        val doc = """{"name":"Yaklaşınca aç","triggers":[{"type":"bluetooth","event":"connected"}],"actions":[{"type":"unlock_doors"}]}"""
        val r = AutomationCodec.decode(doc)
        assertFalse(r.ok); assertTrue(r.forbidden)
        val lock = """{"name":"Uzaklaşınca kilitle","triggers":[{"type":"bluetooth","event":"disconnected"}],"actions":[{"type":"lock"}]}"""
        assertTrue(AutomationCodec.decode(lock).forbidden)
        val kilit = """{"name":"Kilit","triggers":[{"type":"wifi"}],"actions":[{"type":"kilit_ac"}]}"""
        assertTrue(AutomationCodec.decode(kilit).forbidden)
    }

    // ------------------------------------------------------------------ codec

    @Test fun codecNewTypesRoundTrip() {
        val f = AutomationFlow(
            "r1", "Hepsi", true, 60,
            triggers = listOf(
                Trigger.Bluetooth(true, "Yasir iPhone"), Trigger.Bluetooth(false), Trigger.Wifi(true, "EvAgi"), Trigger.Wifi(false),
                Trigger.Threshold(Signal.SPEED_KMH, 120.0, Direction.UP, 30),
            ),
            conditions = listOf(Condition.TimeRange(420, 540, setOf(1, 2, 3, 4, 5))),
            actions = listOf(
                Action.Speak("Merhaba"), Action.Sentry(false), Action.NavigateCharger(25), Action.AppTheme(ThemeChoice.DAY),
            ),
        )
        val r = AutomationCodec.decode(AutomationCodec.encodeFlow(f))
        assertTrue(r.errors.toString(), r.ok)
        assertEquals(f, r.flows.single())
    }

    @Test fun codecValidatesNewFields() {
        fun errs(json: String) = AutomationCodec.decode(json).errors.joinToString()
        assertTrue(errs("""{"name":"a","triggers":[{"type":"bluetooth","event":"maybe"}],"actions":[{"type":"notify","title":"x"}]}""").contains("event"))
        assertTrue(errs("""{"name":"a","triggers":[{"type":"threshold","signal":"speed","value":120,"holdSec":99999}],"actions":[{"type":"notify","title":"x"}]}""").contains("holdSec"))
        assertTrue(errs("""{"name":"a","triggers":[{"type":"button"}],"actions":[{"type":"navigate_charger","radiusKm":500}]}""").contains("radiusKm"))
        assertTrue(errs("""{"name":"a","triggers":[{"type":"button"}],"actions":[{"type":"app_theme","theme":"pink"}]}""").contains("theme"))
        assertTrue(errs("""{"name":"a","triggers":[{"type":"button"}],"actions":[{"type":"speak","text":""}]}""").contains("text"))
        // Takma adlar
        val ok = AutomationCodec.decode("""{"name":"a","triggers":[{"type":"threshold","signal":"rain","value":0.5}],"actions":[{"type":"sentry"}]}""")
        assertTrue(ok.errors.toString(), ok.ok)
        assertEquals(Signal.PRECIP_MMH, (ok.flows.single().triggers.single() as Trigger.Threshold).signal)
        assertEquals(Action.Sentry(true), ok.flows.single().actions.single())
    }

    @Test fun textsAreTurkish() {
        assertEquals("Yasir iPhone bağlanınca", AutomationText.trigger(Trigger.Bluetooth(true, "Yasir iPhone")))
        assertEquals("Bluetooth cihazı ayrılınca", AutomationText.trigger(Trigger.Bluetooth(false)))
        assertEquals("\"EvAgi\" Wi-Fi ağına bağlanınca", AutomationText.trigger(Trigger.Wifi(true, "EvAgi")))
        assertTrue(AutomationText.trigger(Trigger.Threshold(Signal.SPEED_KMH, 120.0, Direction.UP, 30)).endsWith("30 sn boyunca"))
        assertEquals("Saat 07:00–09:00 arası · hafta içi", AutomationText.condition(Condition.TimeRange(420, 540, setOf(1, 2, 3, 4, 5))))
    }
}
