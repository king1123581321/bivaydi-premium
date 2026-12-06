package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.data.CarPropertyReading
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
}
