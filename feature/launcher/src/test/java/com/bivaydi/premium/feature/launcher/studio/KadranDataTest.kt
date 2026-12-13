package com.bivaydi.premium.feature.launcher.studio

import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot
import com.bivaydi.premium.core.vehicle.model.VehicleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KadranDataTest {

    private fun state(source: DataSourceKind) = VehicleState(
        VehicleSnapshot(
            source = source, oemSpeedKmh = null, gear = Gear.D, socPercent = 55f, sohPercent = null, hvVoltage = null,
            lv12Voltage = null, powerKw = 30f, rangeKm = 250f, tires = null, turnSignal = TurnSignal.NONE, timestampMs = 0,
        ),
        gps = null, gpsFixAgeMs = null,
    )

    private fun from(s: VehicleState) = KadranData.fromVehicle(s, null, null, null, null, null, null, null, "10:00", "")

    @Test fun `demo kaynakta dogrulanmamis veri bos`() {
        val d = from(state(DataSourceKind.MOCK))
        assertNull(d.socPercent); assertNull(d.rangeKm); assertNull(d.powerKw); assertNull(d.gear)
        assertTrue(d.demo)
        assertFalse(d.sample)
        assertNull(d.text(KBind.SOC))
        assertNull(d.text(KBind.GEAR))
    }

    @Test fun `dogrulanmis kaynakta veri gorunur`() {
        val d = from(state(DataSourceKind.OVERDRIVE))
        assertEquals("55", d.text(KBind.SOC))
        assertEquals("250", d.text(KBind.RANGE))
        assertEquals("D", d.text(KBind.GEAR))
        assertFalse(d.demo)
    }

    @Test fun `ornek surus her zaman ornek isaretli ve senaryolar beklenen veriyi uretir`() {
        for (s in SampleScenario.entries) for (t in 0L until s.periodMs step 500) {
            val d = SampleDrive.frame(s, t)
            assertTrue(d.sample)
            assertTrue(d.speedKmh in 0f..200f)
        }
        val accel = (0L until 6000L step 500).map { SampleDrive.frame(SampleScenario.ACCEL, it).speedKmh }
        assertEquals(accel, accel.sorted())
        assertTrue(SampleDrive.frame(SampleScenario.ACCEL, 12_000).powerKw!! < 0f)
        val turn = SampleDrive.frame(SampleScenario.TURN, 3_000)
        assertEquals(Maneuver.RIGHT, turn.next!!.maneuver)
        assertNotNull(turn.then)
        assertTrue(turn.navActive)
        val charge = SampleDrive.frame(SampleScenario.CHARGE, 7_000)
        assertTrue(charge.charging)
        assertTrue(charge.visible(listOf(KWhen.CHARGING, KWhen.PARKED), dark = true))
        assertFalse(charge.visible(listOf(KWhen.MOVING), dark = true))
        // Döngüsel
        assertEquals(SampleDrive.frame(SampleScenario.TURN, 1000), SampleDrive.frame(SampleScenario.TURN, 1000 + SampleScenario.TURN.periodMs))
    }

    @Test fun `navigasyon metinleri`() {
        val d = KadranData(
            speedKmh = 52f, speedLimit = 50,
            next = HudInstruction(Maneuver.ROUNDABOUT, 1240, "Atatürk Bulvarı", 3),
            then = HudInstruction(Maneuver.LEFT, 180, ""),
            remainingKm = 12.44, headingDeg = 350f,
        )
        assertEquals("1,2 km · Dönel kavşak, 3. çıkış · Atatürk Bulvarı", d.text(KBind.NAV_NEXT))
        assertEquals("180 m · Sola dön", d.text(KBind.NAV_THEN))
        assertEquals("12,4", d.text(KBind.NAV_REMAINING_KM))
        assertEquals("K", d.text(KBind.HEADING_DIR))
        assertFalse(d.overLimit) // 52 ≤ 52,5
        assertTrue(d.copy(speedKmh = 53f).overLimit)
        assertEquals("GB", KadranData.compass(225f))
        assertEquals("D", KadranData.compass(90f))
    }

    @Test fun `yay dolgusu sifirdan iki yone`() {
        val pos = KadranGeometry.fill(80f, -100f, 160f, 0f)!!
        assertFalse(pos.negative)
        assertEquals(100f / 260f, pos.from, 1e-4f)
        val neg = KadranGeometry.fill(-50f, -100f, 160f, 0f)!!
        assertTrue(neg.negative)
        assertEquals(50f / 260f, neg.from, 1e-4f)
        assertNull(KadranGeometry.fill(null, 0f, 100f, null))
        assertNull(KadranGeometry.fill(0f, 0f, 100f, null))
        assertEquals(1f, KadranGeometry.fill(500f, 0f, 200f, null)!!.to, 0f)
    }
}
