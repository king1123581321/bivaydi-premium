package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.data.OverDriveDataSource
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverDriveDataSourceTest {
    private val full = """
        {"ts":1,"vehicle":{"modelId":"seal-u"},
         "state":{"acc":"on","gear":"D","locked":false,"parked":false},
         "range":{"totalKm":412,"elecKm":412,"fuelKm":null,"fuelPct":null,"socPct":78.5},
         "battery":{"socPct":78.5,"usableKwh":71.8,"healthPct":98,"tempC":24},
         "tyres":{"flBar":2.5,"frBar":2.5,"rlBar":2.4,"rrBar":2.4,"loBar":2.2,"hiBar":3.0},
         "power":{"packKw":-12.3}}
    """.trimIndent()

    @Test fun parsesRealValues() {
        val s = OverDriveDataSource.parse(full, 42L)!!
        assertEquals(DataSourceKind.OVERDRIVE, s.source)
        assertEquals(78.5f, s.socPercent!!, 0.01f)
        assertEquals(412f, s.rangeKm!!, 0.01f)
        assertEquals(98f, s.sohPercent!!, 0.01f)
        assertEquals(Gear.D, s.gear)
        assertEquals(250f, s.tires!!.frontLeft.pressureKpa, 0.5f)
        assertEquals(-12.3f, s.powerKw!!, 0.01f)
        assertNull(s.oemSpeedKmh)
        assertEquals(71.8f, s.usableKwh!!, 0.01f)
    }

    @Test fun nullsStayNull() {
        val s = OverDriveDataSource.parse(
            """{"state":{"gear":null},"range":null,"battery":{"socPct":null},"tyres":{"flBar":2.5,"frBar":null}}""", 0L,
        )!!
        assertNull(s.socPercent)
        assertNull(s.rangeKm)
        assertNull(s.tires)
        assertNull(s.usableKwh)
        assertEquals(Gear.UNKNOWN, s.gear)
    }

    @Test fun errorEnvelopeIsRejected() {
        assertNull(OverDriveDataSource.parse("""{"ok":false,"error":"internal error"}""", 0L))
        assertNull(OverDriveDataSource.parse("not json", 0L))
    }

    @Test fun availabilityAndFlowEndAfterFailures() = runTest {
        var up = true
        val src = OverDriveDataSource(periodMs = 1, maxFailures = 2, fetch = { if (up) full else null })
        assertTrue(src.isAvailable())
        up = false
        assertFalse(src.isAvailable())
        // Kapalıyken akış 2 hatadan sonra biter (sonsuza kadar asılı kalmaz).
        assertEquals(0, src.snapshots().toList().size)
    }
}
