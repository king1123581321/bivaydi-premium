package com.bivaydi.premium.core.vehicle.camera

import com.bivaydi.premium.core.vehicle.model.CarPropertyField
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.TurnSignalState
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot
import com.bivaydi.premium.core.vehicle.model.VehicleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalCameraTest {

    private val cfg = SignalCameraConfig(enabled = true, leftCameraId = "L", rightCameraId = "R")

    /** Varsayılan: OverDrive birincil + CarProperty'den gerçek sinyal okuması (en yaygın gerçek durum). */
    private fun state(
        signal: TurnSignalState? = TurnSignalState.NONE,
        wall: Long = 10_000L,
        source: DataSourceKind = DataSourceKind.OVERDRIVE,
        fields: Set<CarPropertyField> = setOf(CarPropertyField.TURN_SIGNAL),
        gear: Gear = Gear.D,
        speed: Float? = 40f,
        radarLeft: Boolean? = null,
        radarRight: Boolean? = null,
    ) = VehicleState(
        VehicleSnapshot(
            source = source, oemSpeedKmh = speed, gear = gear, socPercent = null, sohPercent = null, hvVoltage = null,
            lv12Voltage = null, powerKw = null, rangeKm = null, tires = null, turnSignal = TurnSignal.NONE,
            timestampMs = wall, turnSignalState = signal, carPropertyFields = fields,
            carPropertyAtMs = if (CarPropertyField.TURN_SIGNAL in fields) wall else null,
            blindSpotLeft = radarLeft, blindSpotRight = radarRight,
        ),
        gps = null, gpsFixAgeMs = null,
    )

    // ---- Kaynak ----

    @Test fun sourceDetection() {
        assertEquals(SignalSourceStatus.CAR_PROPERTY, SignalSourceStatus.of(state()))
        assertEquals(SignalSourceStatus.OVERDRIVE, SignalSourceStatus.of(state(fields = emptySet())))
        assertEquals(SignalSourceStatus.ADB, SignalSourceStatus.of(state(fields = emptySet(), source = DataSourceKind.ADB_BRIDGE)))
        assertEquals(SignalSourceStatus.NONE, SignalSourceStatus.of(state(signal = null, fields = emptySet())))
        // Demo simülasyonu asla kaynak sayılmaz.
        assertEquals(SignalSourceStatus.NONE, SignalSourceStatus.of(state(fields = emptySet(), source = DataSourceKind.MOCK)))
        // Demo + gerçek CarProperty okuması → kaynak var.
        assertEquals(SignalSourceStatus.CAR_PROPERTY, SignalSourceStatus.of(state(source = DataSourceKind.MOCK)))
    }

    @Test fun noSourceIsReportedAndNothingOpens() {
        val g = SignalCameraGate()
        val t = g.update(cfg, state(signal = null, fields = emptySet()), 10_000, 0)
        assertNull(t.frame)
        assertEquals(SignalCameraBlock.NO_SOURCE, t.block)
        // Demo kaynağın simüle sol sinyali pencere açmaz.
        val d = g.update(cfg, state(signal = TurnSignalState.LEFT, fields = emptySet(), source = DataSourceKind.MOCK), 10_000, 0)
        assertNull(d.frame)
        assertEquals(SignalCameraBlock.NO_SOURCE, d.block)
    }

    // ---- Aç / kapa ----

    @Test fun signalOpensSideAndClosesAfterConfiguredDelay() {
        val g = SignalCameraGate()
        val on = g.update(cfg, state(TurnSignalState.LEFT), 10_000, 1_000).frame!!
        assertEquals(BlindSpotSide.LEFT, on.side)
        assertEquals("L", on.cameraId)
        assertTrue(on.signalActive)
        assertFalse(on.alerting)
        assertEquals(1_000L, on.signalSinceMs)
        // Sinyal sürüyor: başlangıç anı (ritim fazı) değişmez.
        assertEquals(1_000L, g.update(cfg, state(TurnSignalState.LEFT), 10_250, 1_250).frame!!.signalSinceMs)
        // Sinyal bitti: 1,5 sn boyunca açık ama "kapanıyor".
        val closing = g.update(cfg, state(TurnSignalState.NONE), 10_500, 1_500).frame!!
        assertFalse(closing.signalActive)
        assertNull(closing.signalSinceMs)
        assertNotNull(g.update(cfg, state(TurnSignalState.NONE), 11_700, 2_700).frame)
        assertNull(g.update(cfg, state(TurnSignalState.NONE), 11_750, 1_250 + 1_500).frame)
    }

    @Test fun closeDelayIsConfigurable() {
        val g = SignalCameraGate()
        val c = cfg.copy(closeDelayMs = 3_000)
        g.update(c, state(TurnSignalState.RIGHT), 10_000, 0)
        assertNotNull(g.update(c, state(TurnSignalState.NONE), 10_000, 2_999).frame)
        assertNull(g.update(c, state(TurnSignalState.NONE), 10_000, 3_000).frame)
    }

    @Test fun defaultCloseDelayIsOneAndHalfSeconds() {
        assertEquals(1_500L, SignalCameraConfig().closeDelayMs)
        assertFalse(SignalCameraConfig().enabled)
    }

    @Test fun sideSwitchRestartsRhythm() {
        val g = SignalCameraGate()
        g.update(cfg, state(TurnSignalState.LEFT), 10_000, 0)
        val r = g.update(cfg, state(TurnSignalState.RIGHT), 10_000, 400).frame!!
        assertEquals(BlindSpotSide.RIGHT, r.side)
        assertEquals(400L, r.signalSinceMs)
    }

    @Test fun disabledOrUnmappedOrHazardDoesNothing() {
        val g = SignalCameraGate()
        assertEquals(SignalCameraBlock.OFF, g.update(cfg.copy(enabled = false), state(TurnSignalState.LEFT), 10_000, 0).block)
        val noLeft = g.update(cfg.copy(leftCameraId = ""), state(TurnSignalState.LEFT), 10_000, 0)
        assertNull(noLeft.frame)
        assertEquals(SignalCameraBlock.NO_CAMERA, noLeft.block)
        val hz = g.update(cfg, state(TurnSignalState.HAZARD), 10_000, 0)
        assertNull(hz.frame)
        assertEquals(SignalCameraBlock.HAZARD, hz.block)
    }

    @Test fun staleSignalIsIgnored() {
        val g = SignalCameraGate()
        // Okuma 10 sn önce: bayat.
        val t = g.update(cfg, state(TurnSignalState.LEFT, wall = 0L), 10_000, 0)
        assertNull(t.frame)
    }

    // ---- Geri vites ----

    @Test fun reverseHidesImmediatelyWhenGearIsReal() {
        val g = SignalCameraGate()
        g.update(cfg, state(TurnSignalState.LEFT), 10_000, 0)
        val r = g.update(cfg, state(TurnSignalState.LEFT, gear = Gear.R), 10_000, 100)
        assertNull(r.frame)
        assertEquals(SignalCameraBlock.REVERSE, r.block)
        // Ayar kapalıysa R'de de gösterilir.
        assertNotNull(SignalCameraGate().update(cfg.copy(hideInReverse = false), state(TurnSignalState.LEFT, gear = Gear.R), 10_000, 0).frame)
    }

    @Test fun demoGearDoesNotCountAsReverse() {
        // Demo vites (gerçek değil) R gösterse de pencereyi kapatmaz; sinyal CarProperty'den gerçek.
        val t = SignalCameraGate().update(cfg, state(TurnSignalState.LEFT, source = DataSourceKind.MOCK, gear = Gear.R), 10_000, 0)
        assertNotNull(t.frame)
    }

    // ---- Hız eşiği ----

    @Test fun speedLimitBlocksSignalWithHysteresis() {
        val c = cfg.copy(maxSpeedKmh = 60)
        val g = SignalCameraGate()
        val fast = g.update(c, state(TurnSignalState.LEFT, speed = 70f), 10_000, 0)
        assertNull(fast.frame)
        assertEquals(SignalCameraBlock.TOO_FAST, fast.block)
        assertNotNull(g.update(c, state(TurnSignalState.LEFT, speed = 58f), 10_000, 100).frame)
        // Açıkken eşiği biraz aşmak kapatmaz (histerezis), çok aşmak sinyali yok sayar.
        assertTrue(g.update(c, state(TurnSignalState.LEFT, speed = 63f), 10_000, 200).frame!!.signalActive)
        assertFalse(g.update(c, state(TurnSignalState.LEFT, speed = 66f), 10_000, 300).frame!!.signalActive)
    }

    @Test fun radarAlertIgnoresSpeedLimitAndHasPriority() {
        val c = cfg.copy(maxSpeedKmh = 60)
        val g = SignalCameraGate()
        val t = g.update(c, state(TurnSignalState.LEFT, speed = 100f, radarRight = true, radarLeft = false), 10_000, 0).frame!!
        assertEquals(BlindSpotSide.RIGHT, t.side)
        assertTrue(t.alerting)
        assertFalse(t.signalActive)
        // Radar kapalı ayarında radar yok sayılır.
        assertNull(SignalCameraGate().update(c.copy(radarAlerts = false), state(TurnSignalState.NONE, radarRight = true), 10_000, 0).frame)
    }

    // ---- Ritim ----

    @Test fun blinkRhythm() {
        assertTrue(SignalBlink.isOn(0, 0))
        assertTrue(SignalBlink.isOn(349, 0))
        assertFalse(SignalBlink.isOn(350, 0))
        assertFalse(SignalBlink.isOn(699, 0))
        assertTrue(SignalBlink.isOn(700, 0))
        assertEquals(350L, SignalBlink.msToNextEdge(0, 0))
        assertEquals(50L, SignalBlink.msToNextEdge(650, 0))
        // ECE R48: 90 ± 30 çakma/dk.
        val perMin = 60_000.0 / SignalBlink.PERIOD_MS
        assertTrue(perMin in 60.0..120.0)
    }

    @Test fun rimAlphaByState() {
        val active = SignalCameraFrame(BlindSpotSide.LEFT, "L", alerting = false, signalActive = true, signalSinceMs = 0)
        assertEquals(SignalBlink.ON_ALPHA, SignalBlink.rimAlpha(active, 100), 0f)
        assertEquals(SignalBlink.OFF_ALPHA, SignalBlink.rimAlpha(active, 500), 0f)
        assertEquals(SignalBlink.HOLD_ALPHA, SignalBlink.rimAlpha(active.copy(signalActive = false, signalSinceMs = null), 500), 0f)
        assertEquals(SignalBlink.ON_ALPHA, SignalBlink.rimAlpha(active.copy(alerting = true), 500), 0f)
    }

    // ---- Yönlendirme, konum, boyut ----

    @Test fun routing() {
        assertTrue(SignalCameraRouting.onCluster(SignalCameraTarget.CLUSTER_ELSE_CENTER, true))
        assertFalse(SignalCameraRouting.onCenter(SignalCameraTarget.CLUSTER_ELSE_CENTER, true))
        assertFalse(SignalCameraRouting.onCluster(SignalCameraTarget.CLUSTER_ELSE_CENTER, false))
        assertTrue(SignalCameraRouting.onCenter(SignalCameraTarget.CLUSTER_ELSE_CENTER, false))
        assertTrue(SignalCameraRouting.onCluster(SignalCameraTarget.BOTH, true))
        assertTrue(SignalCameraRouting.onCenter(SignalCameraTarget.BOTH, true))
        assertFalse(SignalCameraRouting.onCluster(SignalCameraTarget.CENTER, true))
        assertFalse(SignalCameraRouting.onCenter(SignalCameraTarget.CLUSTER, false))
    }

    @Test fun placement() {
        assertEquals(BlindSpotSide.RIGHT, SignalCameraPlacement.SIGNAL_SIDE.resolve(BlindSpotSide.RIGHT))
        assertEquals(BlindSpotSide.LEFT, SignalCameraPlacement.LEFT.resolve(BlindSpotSide.RIGHT))
        assertEquals(BlindSpotSide.RIGHT, SignalCameraPlacement.RIGHT.resolve(BlindSpotSide.LEFT))
        assertEquals(SignalCameraPlacement.SIGNAL_SIDE, SignalCameraPlacement.fromOrdinal(99))
    }

    @Test fun geometryFitsArea() {
        // Gösterge harita alanı ≈ 1920×480 (dp ölçeği önemsiz): daire yükseklik oranı kadar.
        val c = SignalCameraGeometry.cluster(SignalCameraSize.MEDIUM, SignalCameraShape.CIRCLE, 1280f, 320f)
        assertEquals(c.widthDp, c.heightDp, 0.01f)
        assertEquals(320f * 0.72f, c.heightDp, 0.01f)
        // Dar sade pencere (600×720): genişlik sınırı devreye girer.
        val narrow = SignalCameraGeometry.cluster(SignalCameraSize.LARGE, SignalCameraShape.ROUNDED, 400f, 480f)
        assertTrue(narrow.widthDp <= 400f * SignalCameraGeometry.CLUSTER_MAX_WIDTH_FRACTION + 0.01f)
        assertEquals(4f / 3f, narrow.widthDp / narrow.heightDp, 0.01f)
        // Orta ekran: büyük boyut kısa kenarın %45'ini aşmaz.
        val center = SignalCameraGeometry.center(SignalCameraSize.LARGE, SignalCameraShape.CIRCLE, 1280f, 720f)
        assertEquals(minOf(380f, 720f * 0.45f), center.heightDp, 0.01f)
    }

    // ---- Tekrar deneme ----

    @Test fun retryBackoff() {
        val r = SignalCameraRetry(10_000)
        assertTrue(r.mayOpen("L", 0))
        r.failed("L", 0)
        assertFalse(r.mayOpen("L", 9_999))
        assertTrue(r.mayOpen("R", 5_000))
        assertTrue(r.mayOpen("L", 10_000))
        r.failed("L", 20_000)
        r.succeeded("L")
        assertTrue(r.mayOpen("L", 20_001))
    }

    @Test fun diagLine() {
        val t = SignalCameraGate().update(cfg, state(TurnSignalState.LEFT), 10_000, 0)
        val line = SignalCameraDiagLine.of(t, null, clusterLive = true, target = SignalCameraTarget.CLUSTER_ELSE_CENTER)
        assertTrue(line, line.contains("CarPropertyManager"))
        assertTrue(line, line.contains("sol"))
        assertTrue(line, line.contains("gösterge"))
        val none = SignalCameraDiagLine.of(null, "kamera 3 açılamadı", false, SignalCameraTarget.CLUSTER)
        assertTrue(none, none.contains("Kaynak yok"))
        assertTrue(none, none.contains("gösterge bağlı değil"))
        assertTrue(none, none.contains("kamera 3 açılamadı"))
    }
}
