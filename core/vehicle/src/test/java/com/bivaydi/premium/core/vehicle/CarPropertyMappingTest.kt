package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.data.CarPropertyMapping
import com.bivaydi.premium.core.vehicle.data.TurnSignalLatch
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignalState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarPropertyMappingTest {

    @Test fun gearMapsVhalValues() {
        assertEquals(Gear.N, CarPropertyMapping.gearOf(1))
        assertEquals(Gear.R, CarPropertyMapping.gearOf(2))
        assertEquals(Gear.P, CarPropertyMapping.gearOf(4))
        assertEquals(Gear.D, CarPropertyMapping.gearOf(8))
        // GEAR_1 … GEAR_9 (0x10 … 0x1000) ileri vites sayılır
        assertEquals(Gear.D, CarPropertyMapping.gearOf(0x10))
        assertEquals(Gear.D, CarPropertyMapping.gearOf(0x1000))
    }

    @Test fun unknownGearIsNullNeverDrive() {
        assertNull(CarPropertyMapping.gearOf(null))
        assertNull(CarPropertyMapping.gearOf(0)) // GEAR_UNKNOWN
        assertNull(CarPropertyMapping.gearOf(3)) // geçersiz bileşim
        assertNull(CarPropertyMapping.gearOf(0x30)) // iki bit
        assertNull(CarPropertyMapping.gearOf(0x2000))
        assertNull(CarPropertyMapping.gearOf(-1))
    }

    @Test fun turnSignalMapsVhalValues() {
        assertEquals(TurnSignalState.NONE, CarPropertyMapping.turnSignalOf(0))
        assertEquals(TurnSignalState.RIGHT, CarPropertyMapping.turnSignalOf(1))
        assertEquals(TurnSignalState.LEFT, CarPropertyMapping.turnSignalOf(2))
        assertEquals(TurnSignalState.HAZARD, CarPropertyMapping.turnSignalOf(3))
        assertNull(CarPropertyMapping.turnSignalOf(4))
        assertNull(CarPropertyMapping.turnSignalOf(null))
    }

    @Test fun speedIsKmhAbsoluteAndSane() {
        assertEquals(36f, CarPropertyMapping.speedKmhOf(10f)!!, 0.01f)
        assertEquals(18f, CarPropertyMapping.speedKmhOf(-5f)!!, 0.01f) // geri vites
        assertNull(CarPropertyMapping.speedKmhOf(Float.NaN))
        assertNull(CarPropertyMapping.speedKmhOf(100f)) // 360 km/s anlamsız
        assertNull(CarPropertyMapping.speedKmhOf(null))
    }

    @Test fun steeringRejectsNonsense() {
        assertEquals(-12.5f, CarPropertyMapping.steeringOf(-12.5f)!!, 0.001f)
        assertNull(CarPropertyMapping.steeringOf(Float.POSITIVE_INFINITY))
        assertNull(CarPropertyMapping.steeringOf(5000f))
    }

    @Test fun latchBridgesBlinkOffPhase() {
        val l = TurnSignalLatch(holdMs = 1_200)
        assertEquals(TurnSignalState.LEFT, l.update(TurnSignalState.LEFT, 0))
        // lamba söndü ama sinyal hâlâ açık sayılır
        assertEquals(TurnSignalState.LEFT, l.update(TurnSignalState.NONE, 500))
        assertEquals(TurnSignalState.LEFT, l.update(TurnSignalState.LEFT, 800))
        assertEquals(TurnSignalState.LEFT, l.update(TurnSignalState.NONE, 1_900))
        // 1,2 sn boyunca yanmadı → kapalı
        assertEquals(TurnSignalState.NONE, l.update(TurnSignalState.NONE, 2_000))
        assertEquals(TurnSignalState.NONE, l.update(TurnSignalState.NONE, 2_100))
    }

    @Test fun latchUnknownStaysUnknown() {
        val l = TurnSignalLatch()
        l.update(TurnSignalState.RIGHT, 0)
        assertNull(l.update(null, 100)) // okuma başarısız → bilinmiyor (yok sayılmaz)
        assertEquals(TurnSignalState.NONE, l.update(TurnSignalState.NONE, 200)) // önceki tutma da silindi
    }
}
