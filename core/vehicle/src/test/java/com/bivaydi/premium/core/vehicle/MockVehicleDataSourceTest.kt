package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.data.AdbBridgeDataSource
import com.bivaydi.premium.core.vehicle.data.MockVehicleDataSource
import com.bivaydi.premium.core.vehicle.data.ServiceCallParser
import com.bivaydi.premium.core.vehicle.data.ShellExecutor
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MockVehicleDataSourceTest {

    private val mock = MockVehicleDataSource(periodMs = 1, clock = { 1_000L })

    @Test
    fun isDeterministicAndLabelledMock() {
        assertEquals(mock.snapshotAt(42), mock.snapshotAt(42))
        assertEquals(DataSourceKind.MOCK, mock.snapshotAt(0).source)
        assertNull("Mock OEM hızı vermemeli; hız GPS'ten gelir", mock.snapshotAt(0).oemSpeedKmh)
    }

    @Test
    fun valuesStayInPlausibleRanges() {
        for (tick in 0L..5_000L step 37) {
            val s = mock.snapshotAt(tick)
            assertTrue(s.socPercent!! in 5f..100f)
            assertTrue(s.lv12Voltage!! in 12f..15f)
            s.tires!!.all().forEach { (_, t) ->
                assertTrue(t.pressureKpa in 200f..300f)
                assertFalse(t.isLow)
            }
        }
    }

    @Test
    fun socDrainsOverTime() {
        assertTrue(mock.snapshotAt(6_000).socPercent!! < mock.snapshotAt(0).socPercent!!)
    }

    @Test
    fun gearAndSignalOnlyChangeWhenSimulated() {
        assertEquals(Gear.P, mock.snapshotAt(10).gear)
        mock.simulatedGear = Gear.D
        assertEquals(Gear.D, mock.snapshotAt(10).gear)
        assertTrue(mock.snapshotAt(10).powerKw!! > 1f)
    }

    @Test
    fun flowEmits() = runTest {
        val list = mock.snapshots().take(3).toList()
        assertEquals(3, list.size)
    }

    @Test
    fun serviceCallParser_parsesSingleAndMultiLine() {
        val single = ServiceCallParser.parse("Result: Parcel(00000000 0000001e   '........')")
        assertNotNull(single)
        assertEquals(0, single!!.status)
        assertEquals(30, single.firstValue)

        val multi = ServiceCallParser.parse("Result: Parcel(\n  0x00000000: 00000000 3f800000 '........')")
        assertEquals(0, multi!!.status)
        assertEquals(1f, Float.fromBits(multi.firstValue!!), 0f)

        assertNull(ServiceCallParser.parse("service: permission denial"))
        assertNull(ServiceCallParser.parse(null))
    }

    @Test
    fun adbBridge_unavailableWhenShellDenied_soRepositoryFallsBackToMock() = runTest {
        val denied = AdbBridgeDataSource(shell = ShellExecutor { _, _ -> "Error: SecurityException" })
        assertFalse(denied.isAvailable())

        val ok = AdbBridgeDataSource(shell = ShellExecutor { cmd, _ ->
            if (cmd == AdbBridgeDataSource.CMD_SPEED) "Result: Parcel(00000000 00000032 '....2...')"
            else "Result: Parcel(00000000 00000004 '........')"
        })
        assertTrue(ok.isAvailable())
        val snap = ok.readOnce()
        assertEquals(50f, snap.oemSpeedKmh!!, 0f)
        assertEquals("Vites eşlemesi doğrulanmadığı için UNKNOWN olmalı", Gear.UNKNOWN, snap.gear)
        assertEquals("4", snap.rawReadings["gear_raw"])
    }
}
