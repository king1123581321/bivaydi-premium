package com.bivaydi.premium.core.vehicle.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComfortMappingTest {
    /** Sahte araç yapılandırması: özellik → alanlar, aralıklar. */
    private class FakeConfig(
        val areas: Map<Int, List<Int>>,
        val ints: Map<Pair<Int, Int>, IntRange> = emptyMap(),
        val floats: Map<Pair<Int, Int>, ClosedFloatingPointRange<Float>> = emptyMap(),
    ) : VhalConfigView {
        override fun areaIds(propId: Int) = areas[propId]
        override fun intRange(propId: Int, areaId: Int) = ints[propId to areaId]
        override fun floatRange(propId: Int, areaId: Int) = floats[propId to areaId]
    }

    private val ids = VhalComfortIds
    private val driverZone = 0x1 or 0x2 // ROW_1_LEFT | ROW_1_CENTER
    private val cfg = FakeConfig(
        areas = mapOf(
            ids.HVAC_POWER_ON to listOf(driverZone, 0x4),
            ids.HVAC_TEMPERATURE_SET to listOf(driverZone, 0x4),
            ids.HVAC_FAN_SPEED to listOf(driverZone or 0x4),
            ids.HVAC_DEFROSTER to listOf(ids.WIN_FRONT_WINDSHIELD, ids.WIN_REAR_WINDSHIELD),
            ids.HVAC_SEAT_TEMPERATURE to listOf(ids.SEAT_ROW_1_LEFT, ids.SEAT_ROW_1_RIGHT),
            ids.WINDOW_POS to listOf(ids.WIN_ROW_1_LEFT, ids.WIN_ROW_1_RIGHT, ids.WIN_ROW_2_LEFT, ids.WIN_ROW_2_RIGHT),
            ids.DOOR_LOCK to listOf(0x1, 0x4, 0x10, 0x40, ids.DOOR_REAR),
            ids.DOOR_POS to listOf(ids.DOOR_REAR),
            ids.CABIN_LIGHTS_SWITCH to listOf(0),
        ),
        ints = mapOf(
            (ids.HVAC_FAN_SPEED to (driverZone or 0x4)) to 1..7,
            (ids.HVAC_SEAT_TEMPERATURE to ids.SEAT_ROW_1_LEFT) to -3..3,
            (ids.WINDOW_POS to ids.WIN_ROW_1_LEFT) to 0..100,
            (ids.WINDOW_POS to ids.WIN_ROW_1_RIGHT) to 0..100,
            (ids.WINDOW_POS to ids.WIN_ROW_2_LEFT) to 0..100,
            (ids.WINDOW_POS to ids.WIN_ROW_2_RIGHT) to 0..100,
            (ids.DOOR_POS to ids.DOOR_REAR) to 0..10,
        ),
        floats = mapOf((ids.HVAC_TEMPERATURE_SET to driverZone) to 16f..32f),
    )

    private fun writes(p: VhalPlan) = (p as VhalPlan.Writes).writes
    private val none: (Int, Int) -> Any? = { _, _ -> null }

    @Test fun idsFollowAospBitLayout() {
        // Mevcut, araçta okunan PERF_VEHICLE_SPEED ile aynı düzen: kimlik | SYSTEM | tür | alan.
        assertEquals(0x15600503, ids.HVAC_TEMPERATURE_SET)
        assertEquals(0x15200510, ids.HVAC_POWER_ON)
        assertEquals(0x13200504, ids.HVAC_DEFROSTER)
        assertEquals(0x16200B02, ids.DOOR_LOCK)
        assertEquals(0x13400BC0, ids.WINDOW_POS)
    }

    @Test fun climateTargetsDriverZone() {
        assertEquals(listOf(VhalWrite(ids.HVAC_POWER_ON, driverZone, true)), writes(VhalComfortMapping.plan(ComfortCommand.ClimatePower(true), cfg, none)))
        assertEquals(listOf(VhalWrite(ids.HVAC_TEMPERATURE_SET, driverZone, 22f)), writes(VhalComfortMapping.plan(ComfortCommand.SetTemperature(22f), cfg, none)))
        assertTrue(VhalComfortMapping.plan(ComfortCommand.SetTemperature(33f), cfg, none) is VhalPlan.Invalid)
    }

    @Test fun stepCommandsNeedCurrentValue() {
        assertTrue(VhalComfortMapping.plan(ComfortCommand.StepTemperature(true), cfg, none) is VhalPlan.Invalid)
        val cur: (Int, Int) -> Any? = { id, _ -> if (id == ids.HVAC_TEMPERATURE_SET) 21.5f else if (id == ids.HVAC_FAN_SPEED) 7 else null }
        assertEquals(22f, writes(VhalComfortMapping.plan(ComfortCommand.StepTemperature(true), cfg, cur)).single().value)
        // Fan en üstte: wrap yoksa sınırda kalır (gönderilmez), wrap varsa en alta döner.
        assertTrue(VhalComfortMapping.plan(ComfortCommand.StepFan(true), cfg, cur) is VhalPlan.Invalid)
        assertEquals(1, writes(VhalComfortMapping.plan(ComfortCommand.StepFan(true, wrap = true), cfg, cur)).single().value)
    }

    @Test fun defrostSeatWindowTrunkLockAreas() {
        assertEquals(ids.WIN_REAR_WINDSHIELD, writes(VhalComfortMapping.plan(ComfortCommand.Defrost(DefrostTarget.REAR, true), cfg, none)).single().areaId)
        assertEquals(VhalWrite(ids.HVAC_SEAT_TEMPERATURE, ids.SEAT_ROW_1_LEFT, 2), writes(VhalComfortMapping.plan(ComfortCommand.SeatHeat(SeatPos.DRIVER, 2), cfg, none)).single())
        // Yolcu koltuğunun aralığı bilinmiyor → tahmin yok.
        assertTrue(VhalComfortMapping.plan(ComfortCommand.SeatHeat(SeatPos.PASSENGER, 2), cfg, none) is VhalPlan.Invalid)
        assertEquals(4, writes(VhalComfortMapping.plan(ComfortCommand.Window(WindowPos.ALL, false), cfg, none)).size)
        assertEquals(VhalWrite(ids.WINDOW_POS, ids.WIN_ROW_1_LEFT, 100), writes(VhalComfortMapping.plan(ComfortCommand.Window(WindowPos.DRIVER, true), cfg, none)).single())
        assertEquals(VhalWrite(ids.DOOR_POS, ids.DOOR_REAR, 10), writes(VhalComfortMapping.plan(ComfortCommand.Trunk(true), cfg, none)).single())
        // Kilit yalnız yolcu kapılarına (bagaj alanı hariç).
        val lock = writes(VhalComfortMapping.plan(ComfortCommand.DoorLock(true), cfg, none))
        assertEquals(listOf(0x1, 0x4, 0x10, 0x40), lock.map { it.areaId })
        assertTrue(lock.all { it.value == true })
    }

    @Test fun unsupportedWhenVehicleDoesNotReport() {
        assertTrue(VhalComfortMapping.plan(ComfortCommand.Sunroof(true), cfg, none) is VhalPlan.Unsupported)
        assertTrue(VhalComfortMapping.plan(ComfortCommand.AmbientLight(0xFF0000, 50), cfg, none) is VhalPlan.Unsupported)
        assertTrue(VhalComfortMapping.plan(ComfortCommand.Sunshade(true), cfg, none) is VhalPlan.Unsupported)
        assertTrue(VhalComfortMapping.plan(ComfortCommand.AirConditioning(true), cfg, none) is VhalPlan.Unsupported)
    }

    @Test fun readbackMatching() {
        assertTrue(VhalComfortMapping.matches(22f, 22.1f))
        assertFalse(VhalComfortMapping.matches(22f, 23f))
        assertTrue(VhalComfortMapping.matches(true, true))
        assertFalse(VhalComfortMapping.matches(true, null))
        assertTrue(VhalComfortMapping.matches(3, 3))
        assertTrue(VhalComfortMapping.isMotion(ids.WINDOW_POS))
    }

    @Test fun commandCodecRoundTripAndRejections() {
        val all = listOf(
            ComfortCommand.ClimatePower(true), ComfortCommand.SetTemperature(22.5f), ComfortCommand.StepTemperature(false),
            ComfortCommand.AirConditioning(false), ComfortCommand.SetFan(3), ComfortCommand.StepFan(true, true),
            ComfortCommand.Defrost(DefrostTarget.REAR, true), ComfortCommand.SeatHeat(SeatPos.PASSENGER, 2),
            ComfortCommand.SeatVent(SeatPos.DRIVER, 1), ComfortCommand.Window(WindowPos.REAR_LEFT, true),
            ComfortCommand.Sunroof(false), ComfortCommand.Sunshade(true), ComfortCommand.Trunk(true),
            ComfortCommand.InteriorLight(true), ComfortCommand.AmbientLight(0x12AB34, 80), ComfortCommand.DoorLock(false),
        )
        for (c in all) {
            val d = ComfortCommandCodec.decode(ComfortCommandCodec.encode(c))
            assertEquals(c.toString(), ComfortCommandCodec.Decoded.Ok(c), d)
        }
        fun err(m: Map<String, Any?>) = ComfortCommandCodec.decode(m) as ComfortCommandCodec.Decoded.Error
        assertTrue(err(mapOf("command" to "drive_mode", "mode" to "sport")).drivingDynamics)
        assertTrue(err(mapOf("command" to "regen_level")).drivingDynamics)
        assertTrue(err(mapOf("command" to "steering_heat_x")).drivingDynamics)
        assertTrue(err(mapOf("command" to "brake")).drivingDynamics)
        assertTrue(err(mapOf("command" to "can_write")).drivingDynamics)
        assertFalse(err(mapOf("command" to "teleport")).drivingDynamics)
        assertEquals("celsius", err(mapOf("command" to "climate_temp", "celsius" to 40)).field)
        assertEquals("level", err(mapOf("command" to "seat_heat", "level" to 9)).field)
        assertEquals("color", err(mapOf("command" to "ambient_light", "color" to "red")).field)
    }

    @Test fun logKeepsLast200AndRoundTrips() {
        var l = emptyList<ComfortLogEntry>()
        repeat(230) { l = ComfortLog.append(l, ComfortLogEntry(it.toLong(), ComfortOrigin.USER, "Kilitle\tx", "Reddedildi", false, "satır\nsonu")) }
        assertEquals(200, l.size)
        assertEquals(229L, l.first().timeMs)
        val back = ComfortLog.decode(ComfortLog.encode(l))
        assertEquals(200, back.size)
        assertEquals("Kilitle x", back.first().command)
        assertEquals("satır sonu", back.first().detail)
    }
}
