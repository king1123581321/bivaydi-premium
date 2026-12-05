package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.hud.BydHudPackets
import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BydHudPacketsTest {
    @Test fun leftTurnRecords() {
        val p = BydHudPackets.guidance(HudInstruction(Maneuver.LEFT, 400, ""))!!
        // mesafe 400 = 0x190, dönüş kodu 1 (iki alan)
        assertEquals("43,F0,10,18,04,00,00,01,90,43,F0,10,10,04,00,00,00,01,43,F0,10,30,04,00,00,00,01", p)
    }

    @Test fun roundaboutExitAndLimits() {
        assertTrue(BydHudPackets.guidance(HudInstruction(Maneuver.ROUNDABOUT, 50, "", 3))!!.contains("00,00,00,1B"))
        assertNull(BydHudPackets.guidance(HudInstruction(Maneuver.LEFT, -1, "")))
    }

    @Test fun streetTextIsChunkedIn13ByteRecords() {
        val t = BydHudPackets.text("Ab")
        val bytes = t.split(",")
        // 4 bayt UTF-16LE + uzunluk + toplam = 6 → 7'lik tek parça → 13 bayt
        assertEquals(13, bytes.size)
        assertEquals(listOf("43", "FA", "10", "08", "08", "A1", "04", "41", "00", "62", "00", "A3", "FF"), bytes)
    }

    @Test fun constants() {
        assertEquals("43,E0,00,3A,01,02", BydHudPackets.START)
        assertEquals("43,E0,00,3A,01,01", BydHudPackets.CLEAR)
    }
}
