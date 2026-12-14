package com.bivaydi.premium.core.vehicle.data

import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.TurnSignalState
import com.bivaydi.premium.core.vehicle.model.VehicleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BydAutoApiTest {

    // ---------------------------------------------------------------- izin adları

    @Test fun permissionNamesFollowBydPattern() {
        assertEquals("android.permission.BYDAUTO_SPEED_GET", BydAutoPermissions.name(BydAutoDevice.SPEED, BydAutoPermissions.Kind.GET))
        assertEquals("android.permission.BYDAUTO_DOOR_LOCK_COMMON", BydAutoPermissions.name(BydAutoDevice.DOOR_LOCK, BydAutoPermissions.Kind.COMMON))
        BydAutoPermissions.DECLARED.forEach { assertTrue(it, BydAutoPermissions.isWellFormed(it)) }
    }

    @Test fun onlyClimateSetIsDeclared() {
        val sets = BydAutoPermissions.DECLARED.filter { it.endsWith("_SET") }
        assertEquals(listOf("android.permission.BYDAUTO_AC_SET"), sets)
    }

    @Test fun grantableOnlyDeclaredWellFormedNames() {
        assertTrue(BydAutoPermissions.isGrantable("android.permission.BYDAUTO_STATISTIC_COMMON"))
        assertTrue(BydAutoPermissions.isGrantable("android.permission.BYDAUTO_GEARBOX_COMMON")) // okuma için
        assertTrue(BydAutoPermissions.isGrantable("android.permission.BYDAUTO_AC_SET"))
        // Sürüş dinamiği / bildirilmemiş yazma izinleri
        assertFalse(BydAutoPermissions.isGrantable("android.permission.BYDAUTO_GEARBOX_SET"))
        assertFalse(BydAutoPermissions.isGrantable("android.permission.BYDAUTO_SPEED_SET"))
        assertFalse(BydAutoPermissions.isGrantable("android.permission.BYDAUTO_ADAS_SET"))
        assertFalse(BydAutoPermissions.isGrantable("android.permission.BYDAUTO_TEST_COMMON"))
        assertFalse(BydAutoPermissions.isGrantable("android.permission.BYDAUTO_BODYWORK_SET"))
        // Biçim
        assertFalse(BydAutoPermissions.isGrantable("android.permission.WRITE_SECURE_SETTINGS"))
        assertFalse(BydAutoPermissions.isGrantable("android.permission.bydauto_speed_get"))
        assertFalse(BydAutoPermissions.isGrantable("android.permission.BYDAUTO_SPEED_GET extra"))
        assertFalse(BydAutoPermissions.isGrantable("android.permission.BYDAUTO_SPEED_GET;reboot"))
        assertFalse(BydAutoPermissions.isWellFormed("android.permission.BYDAUTO__GET"))
    }

    @Test fun grantCommandIsExact() {
        assertEquals("pm grant com.bivaydi.premium android.permission.BYDAUTO_TYRE_COMMON",
            BydAutoPermissions.grantCommand("com.bivaydi.premium", "android.permission.BYDAUTO_TYRE_COMMON"))
        assertNull(BydAutoPermissions.grantCommand("com.bivaydi.premium", "android.permission.BYDAUTO_GEARBOX_SET"))
    }

    // ---------------------------------------------------------------- yansıma beyaz listesi

    private fun allowed(d: BydAutoDevice, m: String, n: Int) =
        assertEquals("$m izinli olmalı", BydAutoMethodPolicy.Verdict.Allowed, BydAutoMethodPolicy.check(d, m, n))
    private fun rejected(d: BydAutoDevice?, m: String, n: Int): BydAutoMethodPolicy.Verdict.Rejected {
        val v = BydAutoMethodPolicy.check(d, m, n)
        assertTrue("$m reddedilmeli", v is BydAutoMethodPolicy.Verdict.Rejected)
        return v as BydAutoMethodPolicy.Verdict.Rejected
    }

    @Test fun whitelistedReadsAndClimateWritesPass() {
        BydAutoMethodPolicy.READS.forEach { allowed(it.device, it.method, it.params) }
        BydAutoMethodPolicy.COMFORT_WRITES.forEach { allowed(it.device, it.method, it.params) }
    }

    @Test fun drivingDynamicsWritesAreRejected() {
        val cases = listOf(
            BydAutoDevice.GEARBOX to "setGearboxAutoModeType",
            BydAutoDevice.GEARBOX to "setGear",
            BydAutoDevice.SPEED to "setSpeedLimit",
            BydAutoDevice.AC to "setDriveMode",
            BydAutoDevice.BODYWORK to "setSteeringAssistLevel",
            BydAutoDevice.BODYWORK to "setEnergyFeedbackLevel",
            BydAutoDevice.LIGHT to "setRegenLevel",
            BydAutoDevice.BODYWORK to "setEpbState",
            BydAutoDevice.AC to "setAdasState",
            BydAutoDevice.BODYWORK to "setCruiseControl",
            BydAutoDevice.DOOR_LOCK to "setBrakeMode",
        )
        cases.forEach { (d, m) ->
            listOf(0, 1, 2).forEach { n ->
                val v = rejected(d, m, n)
                assertTrue("$m sürüş dinamiği işaretlenmeli", v.drivingDynamics)
            }
        }
    }

    @Test fun rawGenericChannelsAreRejected() {
        listOf("set", "setInt", "setBuffer", "setDouble", "postEvent").forEach { m ->
            BydAutoDevice.entries.forEach { d -> listOf(1, 2, 3).forEach { n -> rejected(d, m, n) } }
        }
    }

    @Test fun unverifiedComfortSettersAreNeverCalled() {
        BydAutoMethodPolicy.UNVERIFIED_COMFORT.forEach { (d, ms) ->
            ms.forEach { m -> (0..4).forEach { n -> rejected(d, m, n) } }
        }
    }

    @Test fun readsMustMatchExactlyAndWritesOnlyOnClimate() {
        rejected(BydAutoDevice.SPEED, "getCurrentSpeed", 1) // parametre sayısı
        rejected(BydAutoDevice.GEARBOX, "getAllStatus", 0) // liste dışı getter
        rejected(BydAutoDevice.TYRE, "start", 1) // start yalnız klimada
        rejected(BydAutoDevice.BODYWORK, "stop", 1)
        rejected(BydAutoDevice.AC, "setAcTemperature", 2) // imza
        rejected(null, "getCurrentSpeed", 0) // bilinmeyen sınıf
        assertTrue(BydAutoMethodPolicy.check("android.hardware.bydauto.gearbox.BYDAutoGearboxDevice", "setGearboxAutoModeType", 1)
            is BydAutoMethodPolicy.Verdict.Rejected)
        assertEquals(BydAutoMethodPolicy.Verdict.Allowed, BydAutoMethodPolicy.check("BYDAutoAcDevice", "start", 1))
    }

    @Test fun whitelistedWritesNeverLookLikeDrivingDynamics() {
        BydAutoMethodPolicy.COMFORT_WRITES.forEach {
            assertFalse(it.method, BydAutoMethodPolicy.isDrivingDynamicsWrite(it.method))
            assertEquals(BydAutoDevice.AC, it.device)
        }
    }

    // ---------------------------------------------------------------- eşleme

    @Test fun gearUsesRuntimeConstantsFirst() {
        assertEquals(Gear.P, BydAutoMapping.gearOf(1))
        assertEquals(Gear.R, BydAutoMapping.gearOf(2))
        assertEquals(Gear.N, BydAutoMapping.gearOf(3))
        assertEquals(Gear.D, BydAutoMapping.gearOf(4))
        assertEquals(Gear.D, BydAutoMapping.gearOf(5)) // M
        assertNull(BydAutoMapping.gearOf(0))
        assertNull(BydAutoMapping.gearOf(99))
        assertNull(BydAutoMapping.gearOf(null))
        val consts = mapOf("GEARBOX_AUTO_MODE_P" to 10, "GEARBOX_AUTO_MODE_D" to 13)
        assertEquals(Gear.P, BydAutoMapping.gearOf(10, consts))
        assertEquals(Gear.D, BydAutoMapping.gearOf(13, consts))
    }

    @Test fun numericSanity() {
        assertEquals(42.5f, BydAutoMapping.speedKmhOf(42.5)!!, 0.001f)
        assertEquals(12f, BydAutoMapping.speedKmhOf(-12)!!, 0.001f)
        assertNull(BydAutoMapping.speedKmhOf(Double.NaN))
        assertNull(BydAutoMapping.speedKmhOf(400))
        assertEquals(80f, BydAutoMapping.socOf(80.0)!!, 0.001f)
        assertNull(BydAutoMapping.socOf(0.0))
        assertNull(BydAutoMapping.socOf(101))
        assertNull(BydAutoMapping.rangeOf(0))
        assertEquals(420f, BydAutoMapping.rangeOf(420)!!, 0.001f)
        assertNull(BydAutoMapping.outsideTempOf(0)) // D5'te dinleyicisiz 0 okunuyor
        assertEquals(-3f, BydAutoMapping.outsideTempOf(-3)!!, 0.001f)
        assertNull(BydAutoMapping.outsideTempOf(250))
    }

    @Test fun tiresNeedAllFour() {
        val t = BydAutoMapping.tiresOf(250, 251, 248, 249)
        assertNotNull(t)
        assertEquals(2.5f, t!!.frontLeft.pressureBar, 0.001f)
        assertNull(BydAutoMapping.tiresOf(250, null, 248, 249))
        assertNull(BydAutoMapping.tiresOf(250, 4094, 248, 249)) // TYRE_PRESSURE_VALUE_MAX: geçersiz
    }

    @Test fun signalDoorsAndLock() {
        assertEquals(TurnSignalState.NONE, BydAutoMapping.turnSignalOf(0))
        assertEquals(TurnSignalState.LEFT, BydAutoMapping.turnSignalOf(1))
        assertEquals(TurnSignalState.RIGHT, BydAutoMapping.turnSignalOf(2))
        assertEquals(TurnSignalState.HAZARD, BydAutoMapping.turnSignalOf(3))
        assertNull(BydAutoMapping.turnSignalOf(7))
        assertEquals(true, BydAutoMapping.doorOpenOf(1))
        assertEquals(false, BydAutoMapping.doorOpenOf(0))
        assertNull(BydAutoMapping.doorOpenOf(255))
        assertEquals(true, BydAutoMapping.lockedOf(2))
        assertEquals(false, BydAutoMapping.lockedOf(1))
        assertNull(BydAutoMapping.lockedOf(0))
        assertEquals(true, BydAutoMapping.acPowerOf(1))
        assertNull(BydAutoMapping.acPowerOf(5))
    }

    @Test fun bydSnapshotIsRealNotDemoAndUnknownStaysNull() {
        val s = BydAutoMapping.snapshotOf(BydAutoReading(speedKmh = 30f, gear = Gear.D, socPercent = 64f, turnSignal = TurnSignalState.LEFT, timestampMs = 5L))
        assertEquals(DataSourceKind.BYD_AUTO, s.source)
        assertEquals(TurnSignal.LEFT, s.turnSignal)
        assertNull(s.powerKw)
        assertNull(s.rangeKm)
        assertNull(s.locked)
        val st = VehicleState(s, null, null)
        assertFalse(st.isDemo)
        assertEquals(30f, st.displaySpeedKmh, 0.001f)
        assertEquals(TurnSignalState.LEFT, st.turnSignal)
    }

    // ---------------------------------------------------------------- tanılama satırları

    @Test fun missingAndroidCarIsInfoNotError() {
        val p = CarPropertyProbe(true, false, false, false, "android.car kütüphanesi yok (ClassNotFoundException)", emptyList(), 1L)
        val l = VehicleSourceStatus.carProperty(p)
        assertEquals(SourceTone.INFO, l.tone)
        assertTrue(l.detail!!.contains("Android Automotive değil"))
    }

    @Test fun bydStatusTones() {
        assertEquals(SourceTone.INFO, VehicleSourceStatus.bydAuto(BydAutoProbe(true, null, emptyList(), "yok", 1L), DataSourceKind.MOCK).tone)
        val perm = BydPermState("android.permission.BYDAUTO_STATISTIC_COMMON", true, "dangerous", false)
        assertTrue(perm.needsAdbGrant)
        val dev = BydDeviceStatus(BydAutoDevice.STATISTIC, true, false, "SecurityException", listOf(perm))
        val p = BydAutoProbe(true, "paket: com.byd.data.collect", listOf(dev), null, 1L)
        assertEquals(listOf(perm.name), p.missingGrants)
        assertEquals(SourceTone.WARN, VehicleSourceStatus.bydAuto(p, DataSourceKind.MOCK).tone)
        val ok = BydDeviceStatus(BydAutoDevice.SPEED, true, true, null, emptyList(), listOf("getSpeedValue" to "0.0"))
        assertEquals(SourceTone.OK, VehicleSourceStatus.bydAuto(p.copy(devices = listOf(ok)), DataSourceKind.BYD_AUTO).tone)
        // Hata örneği okunabilir sayılmaz
        val bad = ok.copy(samples = listOf("getSpeedValue" to "✗ SecurityException"))
        assertFalse(bad.readable)
        // signature izni ADB ile verilemez
        assertFalse(perm.copy(protection = "signature").needsAdbGrant)
    }

    @Test fun demoIsTheOnlyDemo() {
        assertEquals(SourceTone.WARN, VehicleSourceStatus.demo(DataSourceKind.MOCK).tone)
        DataSourceKind.entries.filter { it != DataSourceKind.MOCK }.forEach {
            assertEquals(SourceTone.INFO, VehicleSourceStatus.demo(it).tone)
            assertEquals(SourceTone.OK, VehicleSourceStatus.active(it).tone)
        }
    }
}
