package com.bivaydi.premium.core.vehicle.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class UnitsTest {
    private val metric = UnitPrefs.Default
    private val imperial = UnitPrefs(DistanceUnit.MI, TempUnit.F, PowerUnit.HP, PressureUnit.PSI, ClockFormat.H12)

    @Test fun encodeDecodeRoundTrip() {
        assertEquals("km,c,kw,bar,24", metric.encode())
        assertEquals(imperial, UnitPrefs.decode(imperial.encode()))
        assertEquals(metric, UnitPrefs.decode(metric.encode()))
    }

    @Test fun decodeIsTolerant() {
        assertEquals(UnitPrefs.Default, UnitPrefs.decode(null))
        assertEquals(UnitPrefs.Default, UnitPrefs.decode(""))
        assertEquals(UnitPrefs.Default.copy(distance = DistanceUnit.MI), UnitPrefs.decode("MI,xx"))
    }

    @Test fun speed() {
        assertEquals(UnitValue("100", "km/s"), Units.speed(100.0, metric))
        assertEquals(UnitValue("62", "mph"), Units.speed(100.0, imperial))
        assertEquals("0", Units.speed(-3.0, metric).value)
    }

    @Test fun distanceAndRange() {
        assertEquals(UnitValue("12,5", "km"), Units.distance(12.5, metric))
        assertEquals(UnitValue("312", "km"), Units.distance(312.4, metric))
        assertEquals(UnitValue("194", "mil"), Units.wholeDistance(312.0, imperial))
    }

    @Test fun shortDistance() {
        assertEquals(UnitValue("350", "m"), Units.shortDistance(347, metric))
        assertEquals(UnitValue("1,2", "km"), Units.shortDistance(1200, metric))
        assertEquals(UnitValue("0,5", "mi"), Units.shortDistance(805, imperial))
        assertEquals(UnitValue("330", "ft"), Units.shortDistance(100, imperial))
    }

    @Test fun temperaturePowerPressure() {
        assertEquals("21°", Units.temperature(21.2, metric))
        assertEquals("70°", Units.temperature(21.2, imperial))
        assertEquals(UnitValue("150", "kW"), Units.power(150.0, metric))
        assertEquals(UnitValue("201", "hp"), Units.power(150.0, imperial))
        assertEquals(UnitValue("2,5", "bar"), Units.pressure(250.0, metric))
        assertEquals(UnitValue("36", "psi"), Units.pressure(250.0, imperial))
    }

    @Test fun consumption() {
        assertEquals(UnitValue("16,0", "kWh/100 km"), Units.consumption(0.16, metric))
        assertEquals(UnitValue("25,7", "kWh/100 mi"), Units.consumption(0.16, imperial))
    }

    @Test fun clock() {
        assertEquals("09:05", Units.clock(9, 5, metric))
        assertEquals("9:05", Units.clock(9, 5, imperial))
        assertEquals("12:00", Units.clock(0, 0, imperial))
        assertEquals("12:30", Units.clock(12, 30, imperial))
        assertEquals("11:59", Units.clock(23, 59, imperial))
        assertEquals("HH:mm", Units.clockPattern(metric))
        assertEquals("h:mm", Units.clockPattern(imperial))
    }
}
