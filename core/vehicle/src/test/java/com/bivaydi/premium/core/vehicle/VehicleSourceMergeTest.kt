package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.data.BydAutoMapping
import com.bivaydi.premium.core.vehicle.data.BydAutoReading
import com.bivaydi.premium.core.vehicle.data.CarPropertyReading
import com.bivaydi.premium.core.vehicle.data.snapshotOf
import com.bivaydi.premium.core.vehicle.model.DoorStates
import com.bivaydi.premium.core.vehicle.data.VehicleSourceMerge
import com.bivaydi.premium.core.vehicle.model.CarPropertyField
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.TurnSignalState
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot
import com.bivaydi.premium.core.vehicle.model.VehicleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleSourceMergeTest {
    private val now = 100_000L

    private fun snap(
        source: DataSourceKind,
        gear: Gear = Gear.UNKNOWN,
        speed: Float? = null,
        legacy: TurnSignal = TurnSignal.NONE,
        signal: TurnSignalState? = null,
    ) = VehicleSnapshot(
        source = source, oemSpeedKmh = speed, gear = gear, socPercent = 70f, sohPercent = null, hvVoltage = null,
        lv12Voltage = null, powerKw = null, rangeKm = null, tires = null, turnSignal = legacy, timestampMs = now,
        turnSignalState = signal,
    )

    private fun car(
        speed: Float? = 50f, gear: Gear? = Gear.P, signal: TurnSignalState? = TurnSignalState.LEFT,
        steering: Float? = 3f, at: Long = now,
    ) = CarPropertyReading(speed, gear, signal, steering, at)

    @Test fun overDriveWinsWhereItKnowsCarPropertyFillsTheRest() {
        val m = VehicleSourceMerge.merge(snap(DataSourceKind.OVERDRIVE, gear = Gear.D), car(), now)
        assertEquals(Gear.D, m.gear) // OverDrive > CarProperty
        assertEquals(50f, m.oemSpeedKmh!!, 0.01f) // OverDrive hız vermiyor → CarProperty
        assertEquals(TurnSignalState.LEFT, m.turnSignalState)
        assertEquals(TurnSignal.LEFT, m.turnSignal)
        assertEquals(3f, m.steeringAngleDeg!!, 0.01f)
        assertEquals(setOf(CarPropertyField.SPEED, CarPropertyField.TURN_SIGNAL, CarPropertyField.STEERING), m.carPropertyFields)
        assertEquals(DataSourceKind.OVERDRIVE, m.source)
        assertEquals(now, m.carPropertyAtMs)
    }

    @Test fun overDriveUnknownGearFallsBackToCarProperty() {
        val m = VehicleSourceMerge.merge(snap(DataSourceKind.OVERDRIVE, gear = Gear.UNKNOWN), car(gear = Gear.R), now)
        assertEquals(Gear.R, m.gear)
        assertTrue(CarPropertyField.GEAR in m.carPropertyFields)
    }

    @Test fun carPropertyBeatsAdb() {
        val m = VehicleSourceMerge.merge(snap(DataSourceKind.ADB_BRIDGE, gear = Gear.D, speed = 20f), car(speed = 30f, gear = Gear.N), now)
        assertEquals(Gear.N, m.gear)
        assertEquals(30f, m.oemSpeedKmh!!, 0.01f)
        assertEquals(DataSourceKind.ADB_BRIDGE, m.source)
    }

    @Test fun missingCarFieldsKeepPrimary() {
        val m = VehicleSourceMerge.merge(
            snap(DataSourceKind.ADB_BRIDGE, gear = Gear.D, speed = 20f),
            car(speed = null, gear = null, signal = null, steering = null), now,
        )
        assertEquals(Gear.D, m.gear)
        assertEquals(20f, m.oemSpeedKmh!!, 0.01f)
        assertNull(m.turnSignalState)
        assertTrue(m.carPropertyFields.isEmpty())
    }

    @Test fun staleOrAbsentCarReadingIsIgnored() {
        val stale = VehicleSourceMerge.merge(snap(DataSourceKind.ADB_BRIDGE, gear = Gear.D), car(at = now - 3_001), now)
        assertEquals(Gear.D, stale.gear)
        assertNull(stale.turnSignalState)
        assertNull(stale.carPropertyAtMs)
        val none = VehicleSourceMerge.merge(snap(DataSourceKind.ADB_BRIDGE, gear = Gear.D), null, now)
        assertEquals(Gear.D, none.gear)
        assertTrue(none.carPropertyFields.isEmpty())
    }

    @Test fun hazardIsNotASideForLegacyField() {
        val m = VehicleSourceMerge.merge(snap(DataSourceKind.OVERDRIVE), car(signal = TurnSignalState.HAZARD), now)
        assertEquals(TurnSignalState.HAZARD, m.turnSignalState)
        assertEquals(TurnSignal.NONE, m.turnSignal)
    }

    @Test fun demoSignalIsNotRealButCarPropertySignalIs() {
        // Demo + simülasyon sinyali: eski alan korunur (Nöbetçi simülasyonu), gerçek sinyal bilinmiyor.
        val demoOnly = VehicleSourceMerge.merge(snap(DataSourceKind.MOCK, legacy = TurnSignal.LEFT), null, now)
        assertEquals(TurnSignal.LEFT, demoOnly.turnSignal)
        assertNull(VehicleState(demoOnly, null, null).turnSignal)

        // Demo + gerçek CarProperty okuması: sinyal ve hız gerçek sayılır.
        val withCar = VehicleSourceMerge.merge(snap(DataSourceKind.MOCK, speed = 99f), car(speed = 42f, signal = TurnSignalState.RIGHT), now)
        val st = VehicleState(withCar, null, null)
        assertTrue(st.isDemo)
        assertEquals(TurnSignalState.RIGHT, st.turnSignal)
        assertEquals(42f, st.displaySpeedKmh, 0.01f)
    }

    @Test fun demoSpeedWithoutCarPropertyIsNotShown() {
        val st = VehicleState(VehicleSourceMerge.merge(snap(DataSourceKind.MOCK, speed = 99f), null, now), null, null)
        assertEquals(0f, st.displaySpeedKmh, 0.0f)
    }

    @Test fun overDriveSignalWouldOutrankCarProperty() {
        val m = VehicleSourceMerge.merge(
            snap(DataSourceKind.OVERDRIVE, signal = TurnSignalState.NONE), car(signal = TurnSignalState.LEFT), now,
        )
        assertEquals(TurnSignalState.NONE, m.turnSignalState)
        assertTrue(CarPropertyField.TURN_SIGNAL !in m.carPropertyFields)
    }

    // ---------------------------------------------------------------- BYDAuto (OverDrive > BYDAuto > CarProperty > ADB > demo)

    private fun byd(
        speed: Float? = 60f, gear: Gear? = Gear.R, signal: TurnSignalState? = TurnSignalState.RIGHT, soc: Float? = 55f,
        locked: Boolean? = true, at: Long = now,
    ) = BydAutoReading(
        speedKmh = speed, gear = gear, socPercent = soc, rangeKm = 300f, turnSignal = signal, outsideTempC = 12f,
        doors = DoorStates(frontLeft = false), locked = locked, timestampMs = at,
    )

    @Test fun overDriveBeatsBydWhereItKnows() {
        val m = VehicleSourceMerge.merge(snap(DataSourceKind.OVERDRIVE, gear = Gear.D), byd(), car(), now)
        assertEquals(Gear.D, m.gear) // OverDrive
        assertEquals(60f, m.oemSpeedKmh!!, 0.01f) // OverDrive hız yok → BYDAuto (CarProperty'nin 50'si değil)
        assertEquals(TurnSignalState.RIGHT, m.turnSignalState) // BYDAuto > CarProperty (LEFT)
        assertEquals(70f, m.socPercent!!, 0.01f) // OverDrive SoC'si korunur
        assertEquals(300f, m.rangeKm!!, 0.01f) // OverDrive menzil yok → BYDAuto
        assertEquals(12f, m.outsideTempC!!, 0.01f)
        assertEquals(true, m.locked)
        assertEquals(setOf(CarPropertyField.SPEED, CarPropertyField.TURN_SIGNAL), m.bydAutoFields)
        assertEquals(setOf(CarPropertyField.STEERING), m.carPropertyFields) // direksiyon yalnız CarProperty'de
        assertEquals(DataSourceKind.OVERDRIVE, m.source)
    }

    @Test fun bydBeatsCarPropertyAndAdb() {
        val m = VehicleSourceMerge.merge(snap(DataSourceKind.ADB_BRIDGE, gear = Gear.D, speed = 20f), byd(gear = Gear.P, speed = 0f), car(speed = 30f, gear = Gear.N), now)
        assertEquals(Gear.P, m.gear)
        assertEquals(0f, m.oemSpeedKmh!!, 0.01f)
        assertTrue(CarPropertyField.GEAR in m.bydAutoFields)
        assertTrue(CarPropertyField.GEAR !in m.carPropertyFields)
    }

    @Test fun bydMissingFieldFallsToCarPropertyThenPrimary() {
        val m = VehicleSourceMerge.merge(snap(DataSourceKind.ADB_BRIDGE, gear = Gear.D, speed = 20f), byd(speed = null, gear = null, signal = null), car(speed = 30f, gear = null, signal = null), now)
        assertEquals(30f, m.oemSpeedKmh!!, 0.01f) // CarProperty
        assertEquals(Gear.D, m.gear) // ADB
        assertTrue(m.bydAutoFields.isEmpty())
    }

    @Test fun staleBydIsIgnored() {
        val m = VehicleSourceMerge.merge(snap(DataSourceKind.ADB_BRIDGE, gear = Gear.D), byd(at = now - 3_001), null, now)
        assertEquals(Gear.D, m.gear)
        assertNull(m.locked)
        assertTrue(m.bydAutoFields.isEmpty())
    }

    @Test fun bydNeverMixesIntoDemo() {
        val m = VehicleSourceMerge.merge(snap(DataSourceKind.MOCK, gear = Gear.D, speed = 99f), byd(), null, now)
        assertEquals(DataSourceKind.MOCK, m.source)
        assertTrue(m.bydAutoFields.isEmpty())
        assertNull(m.locked)
        val st = VehicleState(m, null, null)
        assertTrue(st.isDemo)
        assertEquals(0f, st.displaySpeedKmh, 0.0f)
    }

    @Test fun bydAsPrimaryIsNotDemoAndCarPropertyStillFillsGaps() {
        val primary = BydAutoMapping.snapshotOf(byd(signal = null))
        val m = VehicleSourceMerge.merge(primary, byd(signal = TurnSignalState.LEFT), car(signal = TurnSignalState.HAZARD), now)
        assertEquals(DataSourceKind.BYD_AUTO, m.source)
        assertEquals(TurnSignalState.HAZARD, m.turnSignalState) // birincil BYDAuto sinyal bilmiyor → CarProperty
        assertTrue(m.bydAutoFields.isEmpty()) // birincil zaten BYDAuto
        assertEquals(60f, m.oemSpeedKmh!!, 0.01f) // BYDAuto (birincil) > CarProperty (50)
        assertEquals(Gear.R, m.gear)
        assertTrue(CarPropertyField.SPEED !in m.carPropertyFields)
        assertTrue(!VehicleState(m, null, null).isDemo)
    }
}
