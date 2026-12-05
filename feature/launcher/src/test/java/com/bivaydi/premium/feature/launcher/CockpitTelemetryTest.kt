package com.bivaydi.premium.feature.launcher

import com.bivaydi.premium.core.vehicle.hud.AssistLive
import com.bivaydi.premium.core.vehicle.hud.AssistReading
import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.GpsSample
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot
import com.bivaydi.premium.core.vehicle.model.VehicleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CockpitTelemetryTest {

    // ---------------------------------------------------------------- güç oranı

    @Test
    fun powerRatioScalesAndClamps() {
        assertEquals(0.5f, CockpitMath.powerRatio(75f)!!, 1e-4f)
        assertEquals(-0.2f, CockpitMath.powerRatio(-30f)!!, 1e-4f)
        assertEquals(1f, CockpitMath.powerRatio(400f)!!, 0f)
        assertEquals(-1f, CockpitMath.powerRatio(-400f)!!, 0f)
        assertEquals(0.5f, CockpitMath.powerRatio(50f, scaleKw = 100f)!!, 1e-4f)
    }

    @Test
    fun powerRatioNullForMissingOrInvalid() {
        assertNull(CockpitMath.powerRatio(null))
        assertNull(CockpitMath.powerRatio(Float.NaN))
        assertNull(CockpitMath.powerRatio(Float.POSITIVE_INFINITY))
        assertNull(CockpitMath.powerRatio(10f, scaleKw = 0f))
    }

    @Test
    fun litSegmentsRoundsAndIgnoresNegativeAndNull() {
        assertEquals(0, CockpitMath.litSegments(null, 10))
        assertEquals(0, CockpitMath.litSegments(-0.5f, 10))
        assertEquals(5, CockpitMath.litSegments(0.5f, 10))
        assertEquals(10, CockpitMath.litSegments(1.7f, 10))
        assertEquals(6, CockpitMath.litSegments(0.48f, 12))
        assertEquals(0, CockpitMath.litSegments(0.5f, 0))
    }

    // ---------------------------------------------------------------- renk seçimi

    @Test
    fun overLimitIsStrictOnDisplayedSpeed() {
        assertFalse(CockpitMath.isOverLimit(90f, 90))
        assertFalse(CockpitMath.isOverLimit(90.4f, 90)) // ekranda 90
        assertTrue(CockpitMath.isOverLimit(90.6f, 90))  // ekranda 91
        assertFalse(CockpitMath.isOverLimit(150f, null))
        assertFalse(CockpitMath.isOverLimit(150f, 0))
        assertEquals(Tone.ALERT, CockpitMath.speedTone(120f, 90))
        assertEquals(Tone.NORMAL, CockpitMath.speedTone(80f, 90))
        assertEquals(Tone.NORMAL, CockpitMath.speedTone(80f, null))
    }

    @Test
    fun regenIsGreenPowerIsAccentMissingIsNeutral() {
        assertEquals(Tone.REGEN, CockpitMath.powerTone(-12f))
        assertEquals(Tone.POWER, CockpitMath.powerTone(40f))
        assertEquals(Tone.POWER, CockpitMath.powerTone(0f))
        assertEquals(Tone.NORMAL, CockpitMath.powerTone(null))
        assertEquals(Tone.NORMAL, CockpitMath.powerTone(Float.NaN))
    }

    @Test
    fun lowRangeWarnsOnRangeOrSoc() {
        assertEquals(Tone.WARNING, CockpitMath.rangeTone(30f, 60f))
        assertEquals(Tone.WARNING, CockpitMath.rangeTone(200f, 15f))
        assertEquals(Tone.WARNING, CockpitMath.rangeTone(null, 10f))
        assertEquals(Tone.NORMAL, CockpitMath.rangeTone(320f, 76f))
        assertEquals(Tone.NORMAL, CockpitMath.rangeTone(null, null))
        assertEquals(Tone.NORMAL, CockpitMath.rangeTone(50f, 20f)) // eşikler hariç
    }

    // ---------------------------------------------------------------- metinler

    @Test
    fun nullValuesRenderAsDash() {
        assertEquals("—", CockpitMath.gearLabel(null))
        assertEquals("—", CockpitMath.gearLabel(Gear.UNKNOWN))
        assertEquals("D", CockpitMath.gearLabel(Gear.D))
        assertEquals("— kW", CockpitMath.kwText(null))
        assertEquals("-12 kW", CockpitMath.kwText(-12.2f))
        assertEquals("— km", CockpitMath.rangeText(null))
        assertEquals("—%", CockpitMath.socText(null))
        assertEquals("— sn", CockpitMath.gapText(null))
        assertEquals("1,8 sn", CockpitMath.gapText(1.8f))
        assertEquals("— m", CockpitMath.altitudeText(null))
        assertEquals("≈ 185 m", CockpitMath.altitudeText(184.6))
        assertEquals("—", CockpitMath.speedText(Float.NaN))
        assertEquals("0", CockpitMath.speedText(-3f))
    }

    @Test
    fun headingNeedsMovementAndRealBearing() {
        assertNull(CockpitMath.headingOrNull(42f, hasBearing = true, speedKmh = 2f))
        assertNull(CockpitMath.headingOrNull(42f, hasBearing = false, speedKmh = 60f))
        assertEquals(42f, CockpitMath.headingOrNull(42f, true, 60f)!!, 0f)
        assertEquals(350f, CockpitMath.headingOrNull(-10f, true, 60f)!!, 1e-3f)
        assertEquals("KD · 42°", CockpitMath.headingText(42f))
        assertEquals("K · 350°", CockpitMath.headingText(350f))
        assertEquals("G · 180°", CockpitMath.headingText(180f))
        assertEquals("—", CockpitMath.headingText(null))
    }

    // ---------------------------------------------------------------- eşleme

    private fun snapshot(source: DataSourceKind) = VehicleSnapshot(
        source = source, oemSpeedKmh = 70f, gear = Gear.D, socPercent = 76f, sohPercent = null,
        hvVoltage = null, lv12Voltage = null, powerKw = -20f, rangeKm = 340f, tires = null,
        turnSignal = TurnSignal.NONE, timestampMs = 0L,
    )

    private val gps = GpsSample(41.0, 29.0, 84f, 42f, 5f, 0L, 0L, true, altitudeM = 120.0, hasBearing = true)

    @Test
    fun demoHidesUnverifiedOemValues() {
        val t = CockpitTelemetry.from(
            VehicleState(snapshot(DataSourceKind.MOCK), gps, 100L),
            NavSummary(speedLimit = 90), assist = null, nowElapsedMs = 0L,
        )
        assertTrue(t.isDemo)
        assertNull(t.gear); assertNull(t.powerKw); assertNull(t.socPercent); assertNull(t.rangeKm)
        assertEquals(84f, t.speedKmh, 0f) // GPS hızı gerçektir
        assertEquals(90, t.speedLimitKmh)
        assertEquals(42f, t.headingDeg!!, 0f)
        assertEquals(120.0, t.altitudeM!!, 0.0)
    }

    @Test
    fun verifiedSourcePassesValuesThrough() {
        val ins = HudInstruction(Maneuver.RIGHT, 250, "Atatürk Blv.")
        val t = CockpitTelemetry.from(
            VehicleState(snapshot(DataSourceKind.OVERDRIVE), null, null),
            NavSummary(instruction = ins, speedLimit = 0), assist = null, nowElapsedMs = 0L,
        )
        assertFalse(t.isDemo)
        assertEquals(Gear.D, t.gear)
        assertEquals(-20f, t.powerKw!!, 0f)
        assertEquals(76f, t.socPercent!!, 0f)
        assertEquals(340f, t.rangeKm!!, 0f)
        assertEquals(70f, t.speedKmh, 0f) // GPS yok → doğrulanmış OEM hızı
        assertNull("0 sınırı bilinmiyor sayılır", t.speedLimitKmh)
        assertNull(t.headingDeg); assertNull(t.altitudeM)
        assertEquals(ins, t.instruction)
    }

    @Test
    fun staleGpsAndStaleAssistAreDropped() {
        val t = CockpitTelemetry.from(
            VehicleState(snapshot(DataSourceKind.OVERDRIVE), gps, 10_000L),
            NavSummary(), AssistReading(1.2f, 0.1f, elapsedRealtimeMs = 1_000L), nowElapsedMs = 5_000L,
        )
        assertNull(t.headingDeg); assertNull(t.altitudeM)
        assertNull(t.gapSeconds); assertNull(t.laneOffset)
        val fresh = CockpitTelemetry.from(
            VehicleState(snapshot(DataSourceKind.OVERDRIVE), gps, 100L),
            NavSummary(), AssistReading(1.2f, 0.1f, elapsedRealtimeMs = 4_500L), nowElapsedMs = 5_000L,
        )
        assertEquals(1.2f, fresh.gapSeconds!!, 0f)
        assertEquals(0.1f, fresh.laneOffset!!, 0f)
    }

    @Test
    fun assistFreshnessWindow() {
        val r = AssistReading(1f, null, 1_000L)
        assertEquals(r, AssistLive.fresh(r, 2_000L))
        assertEquals(r, AssistLive.fresh(r, 1_000L + AssistLive.STALE_MS))
        assertNull(AssistLive.fresh(r, 1_001L + AssistLive.STALE_MS))
        assertNull("Gelecekten gelen zaman damgası kabul edilmez", AssistLive.fresh(r, 500L))
        assertNull(AssistLive.fresh(null, 0L))
    }
}
