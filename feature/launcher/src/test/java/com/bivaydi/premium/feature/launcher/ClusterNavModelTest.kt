package com.bivaydi.premium.feature.launcher

import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClusterNavModelTest {

    @Test fun `kuzey yukarida aci sifir`() {
        assertEquals(0f, ClusterNavModel.rotation(false, 120f, 50f, 33f), 0f)
    }

    @Test fun `arac yukarida harita gidis yonunun tersine doner`() {
        assertEquals(-90f, ClusterNavModel.rotation(true, 90f, 50f, 0f), 1e-3f)
    }

    @Test fun `yavaskken ya da yon yokken son aci korunur`() {
        assertEquals(-45f, ClusterNavModel.rotation(true, 200f, 2f, -45f), 0f)
        assertEquals(-45f, ClusterNavModel.rotation(true, null, 60f, -45f), 0f)
    }

    @Test fun `359dan 1e gecis en kisa yoldan`() {
        val a = ClusterNavModel.rotation(true, 359f, 50f, 0f)
        assertEquals(1f, a, 1e-3f) // -359 yerine +1
        val b = ClusterNavModel.rotation(true, 1f, 50f, a)
        assertEquals(-1f, b, 1e-3f)
        assertEquals(180f, ClusterNavModel.shortestDelta(0f, 180f), 0f)
        assertEquals(-170f, ClusterNavModel.shortestDelta(10f, 200f), 1e-3f)
    }

    @Test fun `kosegen kare`() {
        assertEquals(5f, ClusterNavModel.rotatedSide(3f, 4f), 1e-4f)
    }

    @Test fun `ardindan karti`() {
        val next = HudInstruction(Maneuver.RIGHT, 400, "A")
        val then = HudInstruction(Maneuver.LEFT, 150, "B")
        assertTrue(ClusterNavModel.showThen(next, then))
        assertTrue(ClusterNavModel.thenSoon(then))
        assertFalse(ClusterNavModel.thenSoon(then.copy(distanceMeters = 900)))
        assertFalse(ClusterNavModel.showThen(next.copy(maneuver = Maneuver.ARRIVE), then))
        assertFalse(ClusterNavModel.showThen(next, null))
        assertFalse(ClusterNavModel.showThen(next, then.copy(distanceMeters = 0)))
    }

    @Test fun `varis hucreleri`() {
        assertEquals(
            listOf("VARIŞ" to "14:32", "KALAN" to "8,4 km", "SÜRE" to "1 sa 5 dk"),
            ClusterNavModel.etaCells("14:32", 8.44, 65),
        )
        assertEquals(listOf("KALAN" to "124 km"), ClusterNavModel.etaCells(null, 124.6, null))
        assertTrue(ClusterNavModel.etaCells(" ", null, null).isEmpty())
    }

    @Test fun `hiz siniri durumu ve cikis`() {
        assertEquals(0, ClusterNavModel.limitState(null, 80f))
        assertEquals(1, ClusterNavModel.limitState(50, 52f))
        assertEquals(2, ClusterNavModel.limitState(50, 53f))
        assertEquals(1, ClusterNavModel.limitState(50, null))
        assertEquals("2. çıkış", ClusterNavModel.exitLabel(HudInstruction(Maneuver.ROUNDABOUT, 100, "", 2)))
        assertNull(ClusterNavModel.exitLabel(HudInstruction(Maneuver.RIGHT, 100, "", 2)))
    }
}
