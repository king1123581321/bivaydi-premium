package com.bivaydi.premium.core.vehicle.control

import com.bivaydi.premium.core.vehicle.model.CarPropertyField
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot
import com.bivaydi.premium.core.vehicle.model.VehicleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComfortControlPolicyTest {
    private val parked = ComfortVehicleContext(Gear.P, 0f)
    private val driving = ComfortVehicleContext(Gear.D, 60f)

    private fun rules(
        cmd: ComfortCommand,
        v: ComfortVehicleContext = parked,
        origin: ComfortOrigin = ComfortOrigin.USER,
        master: Boolean = true,
        unlockAuto: Boolean = false,
    ) = ComfortControlPolicy.rules(cmd, origin, master, unlockAuto, v)

    private fun denied(d: ComfortDecision) = d is ComfortDecision.Deny
    private fun allowed(d: ComfortDecision) = d == ComfortDecision.Allow

    @Test fun masterSwitchOffDeniesEverything() {
        val all = listOf(
            ComfortCommand.ClimatePower(true), ComfortCommand.SetTemperature(22f), ComfortCommand.SeatHeat(SeatPos.DRIVER, 2),
            ComfortCommand.Window(WindowPos.ALL, false), ComfortCommand.DoorLock(true), ComfortCommand.InteriorLight(false),
        )
        for (c in all) {
            val d = rules(c, master = false)
            assertTrue(c.toString(), denied(d))
            assertEquals(ComfortControlPolicy.MASTER_OFF, (d as ComfortDecision.Deny).reason)
        }
    }

    @Test fun climateAllowedWhileDriving() {
        assertTrue(allowed(rules(ComfortCommand.SetTemperature(21f), driving)))
        assertTrue(allowed(rules(ComfortCommand.StepFan(true), driving)))
        assertTrue(allowed(rules(ComfortCommand.Defrost(DefrostTarget.FRONT, true), driving)))
        assertTrue(allowed(rules(ComfortCommand.SeatHeat(SeatPos.DRIVER, 3), ComfortVehicleContext.Unknown)))
    }

    @Test fun windowsSunroofSunshadeAnytime() {
        val bodies = listOf(ComfortCommand.Window(WindowPos.DRIVER, true), ComfortCommand.Sunroof(true), ComfortCommand.Sunshade(false),
            ComfortCommand.Window(WindowPos.ALL, false))
        for (c in bodies) {
            assertTrue(c.toString(), allowed(rules(c, parked)))
            assertTrue(c.toString(), allowed(rules(c, driving)))
            assertTrue(c.toString(), allowed(rules(c, ComfortVehicleContext.Unknown)))
        }
    }

    @Test fun trunkOnlyStationaryInParkOrDrive() {
        val t = ComfortCommand.Trunk(true)
        assertTrue(allowed(rules(t, parked)))
        assertTrue(allowed(rules(t, ComfortVehicleContext(Gear.D, 0f))))
        assertTrue(denied(rules(t, driving)))
        assertTrue(denied(rules(t, ComfortVehicleContext(Gear.P, 4f))))
        assertTrue(denied(rules(t, ComfortVehicleContext(Gear.R, 0f))))
        assertTrue(denied(rules(t, ComfortVehicleContext(Gear.N, 0f))))
        assertTrue(denied(rules(t, ComfortVehicleContext(null, 0f))))
        assertTrue(denied(rules(t, ComfortVehicleContext(Gear.D, null))))
        assertTrue(denied(rules(t, ComfortVehicleContext.Unknown)))
    }

    @Test fun unlockNeedsSecondConfirmationAndPark() {
        val unlock = ComfortCommand.DoorLock(false)
        assertTrue(denied(rules(unlock, parked, ComfortOrigin.USER)))
        assertTrue(allowed(rules(unlock, parked, ComfortOrigin.USER_CONFIRMED)))
        assertTrue(denied(rules(unlock, driving, ComfortOrigin.USER_CONFIRMED)))
        assertTrue(denied(rules(unlock, ComfortVehicleContext(Gear.P, null), ComfortOrigin.USER_CONFIRMED)))
    }

    @Test fun unlockAutomationNeedsExtraApprovalAndPark() {
        val unlock = ComfortCommand.DoorLock(false)
        assertTrue(denied(rules(unlock, parked, ComfortOrigin.AUTOMATION, unlockAuto = false)))
        assertTrue(allowed(rules(unlock, parked, ComfortOrigin.AUTOMATION, unlockAuto = true)))
        assertTrue(denied(rules(unlock, driving, ComfortOrigin.AUTOMATION, unlockAuto = true)))
        assertTrue(denied(rules(unlock, ComfortVehicleContext.Unknown, ComfortOrigin.AUTOMATION, unlockAuto = true)))
        // Ana anahtar kapalıysa ek onay da işe yaramaz.
        assertTrue(denied(rules(unlock, parked, ComfortOrigin.AUTOMATION, master = false, unlockAuto = true)))
    }

    @Test fun lockByUserAnytimeButAutomationOnlyParked() {
        val lock = ComfortCommand.DoorLock(true)
        assertTrue(allowed(rules(lock, driving, ComfortOrigin.USER)))
        assertTrue(allowed(rules(lock, parked, ComfortOrigin.AUTOMATION)))
        assertTrue(denied(rules(lock, driving, ComfortOrigin.AUTOMATION)))
    }

    @Test fun interiorLightSpeedLimit() {
        assertTrue(denied(rules(ComfortCommand.InteriorLight(true), ComfortVehicleContext(Gear.D, 50f))))
        assertTrue(allowed(rules(ComfortCommand.InteriorLight(true), ComfortVehicleContext(Gear.D, 5f))))
        assertTrue(allowed(rules(ComfortCommand.InteriorLight(false), ComfortVehicleContext(Gear.D, 120f))))
    }

    @Test fun rateLimitAndBodyGap() {
        val p = ComfortControlPolicy(maxPerWindow = 3, windowMs = 5_000, bodyGapMs = 3_000)
        fun send(c: ComfortCommand, t: Long) = p.checkAndRecord(c, ComfortOrigin.USER, true, false, parked, t)
        assertTrue(allowed(send(ComfortCommand.StepTemperature(true), 0)))
        assertTrue(allowed(send(ComfortCommand.StepTemperature(true), 100)))
        assertTrue(allowed(send(ComfortCommand.StepTemperature(true), 200)))
        assertTrue(denied(send(ComfortCommand.StepTemperature(true), 300)))
        // Pencere geçince yeniden izin
        assertTrue(allowed(send(ComfortCommand.Trunk(true), 5_100)))
        // Aynı gövde özelliği 3 sn içinde ikinci kez → red
        assertTrue(denied(send(ComfortCommand.Trunk(false), 6_000)))
        assertTrue(allowed(send(ComfortCommand.Trunk(false), 8_200)))
        // Reddedilen komut geçmişe yazılmaz
        val q = ComfortControlPolicy(maxPerWindow = 1)
        assertTrue(denied(q.checkAndRecord(ComfortCommand.Trunk(true), ComfortOrigin.USER, true, false, driving, 0)))
        assertTrue(allowed(q.checkAndRecord(ComfortCommand.ClimatePower(true), ComfortOrigin.USER, true, false, driving, 1)))
    }

    private fun state(source: DataSourceKind, gear: Gear, oemSpeed: Float?, fields: Set<CarPropertyField> = emptySet()) = VehicleState(
        VehicleSnapshot(
            source = source, oemSpeedKmh = oemSpeed, gear = gear, socPercent = null, sohPercent = null, hvVoltage = null,
            lv12Voltage = null, powerKw = null, rangeKm = null, tires = null, turnSignal = TurnSignal.NONE, timestampMs = 0L,
            carPropertyFields = fields,
        ),
        gps = null, gpsFixAgeMs = null,
    )

    @Test fun contextIgnoresDemoData() {
        // Demo kaynağın "P, 0 km/s"si doğrulanmış sayılmaz.
        val demo = ComfortVehicleContext.from(state(DataSourceKind.MOCK, Gear.P, 0f))
        assertNull(demo.gear); assertNull(demo.speedKmh)
        assertTrue(denied(rules(ComfortCommand.Trunk(true), demo)))
        // CarPropertyManager'dan gerçekten okunduysa demo kaynakta da güvenilir.
        val cp = ComfortVehicleContext.from(state(DataSourceKind.MOCK, Gear.P, 0f, setOf(CarPropertyField.GEAR, CarPropertyField.SPEED)))
        assertEquals(Gear.P, cp.gear); assertEquals(0f, cp.speedKmh)
        // OverDrive (gerçek kaynak); UNKNOWN vites → null.
        assertEquals(Gear.P, ComfortVehicleContext.from(state(DataSourceKind.OVERDRIVE, Gear.P, 0f)).gear)
        assertNull(ComfortVehicleContext.from(state(DataSourceKind.OVERDRIVE, Gear.UNKNOWN, 0f)).gear)
    }

    @Test fun remotePhoneOnlyClimate() {
        val remote = ComfortOrigin.REMOTE
        // Klima aç/kapa, sıcaklık, A/C: sürüşte bile izinli (klima sürüş dinamiği değildir).
        assertTrue(allowed(rules(ComfortCommand.ClimatePower(true), driving, remote)))
        assertTrue(allowed(rules(ComfortCommand.SetTemperature(21f), parked, remote)))
        assertTrue(allowed(rules(ComfortCommand.StepTemperature(true), parked, remote)))
        assertTrue(allowed(rules(ComfortCommand.AirConditioning(false), parked, remote)))
        // Kilit (açma VE kilitleme), cam, bagaj, sunroof, ışık, koltuk: uzaktan hiçbir koşulda.
        val forbidden = listOf(
            ComfortCommand.DoorLock(false), ComfortCommand.DoorLock(true), ComfortCommand.Window(WindowPos.ALL, true),
            ComfortCommand.Trunk(true), ComfortCommand.Sunroof(true), ComfortCommand.InteriorLight(true),
            ComfortCommand.SeatHeat(SeatPos.DRIVER, 1), ComfortCommand.SetFan(3),
        )
        for (c in forbidden) assertTrue(c.toString(), denied(rules(c, parked, remote)))
        // Ana anahtar kapalıysa uzaktan da yok.
        val d = rules(ComfortCommand.ClimatePower(true), parked, remote, master = false)
        assertEquals(ComfortControlPolicy.MASTER_OFF, (d as ComfortDecision.Deny).reason)
    }
}
