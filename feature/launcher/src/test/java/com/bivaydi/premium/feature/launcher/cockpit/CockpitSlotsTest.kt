package com.bivaydi.premium.feature.launcher.cockpit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CockpitSlotsTest {
    private val L = CockpitSlotPosition.LEFT
    private val R = CockpitSlotPosition.RIGHT

    @Test fun defaults() {
        assertEquals(CockpitSlot.DRIVE, CockpitSlot.parse(null, L))
        assertEquals(CockpitSlot.MAP, CockpitSlot.parse("", R))
        assertEquals(CockpitSlot.MAP, CockpitSlot.parse("bilinmeyen", R))
        assertEquals(CockpitSlot.DRIVE, CockpitSlot.parse("app", L))
    }

    @Test fun roundTrip() {
        (CockpitSlot.builtIns + CockpitSlot.app("com.spotify.music")).forEach { s ->
            assertEquals(s, CockpitSlot.parse(s.encode(), L))
        }
        assertEquals("app:com.spotify.music", CockpitSlot.app("com.spotify.music").encode())
    }

    @Test fun rejectsBadPackage() {
        assertEquals(CockpitSlot.MAP, CockpitSlot.parse("app:", R))
        assertEquals(CockpitSlot.MAP, CockpitSlot.parse("app:../x", R))
        assertEquals(CockpitSlot.MAP, CockpitSlot.parse("app:tekkelime", R))
    }

    @Test fun exclusiveContentSwapsInsteadOfDuplicating() {
        // TV sağdayken sola TV seçilirse yer değiştirir (tek oynatıcı yüzeyi).
        val (l, r) = CockpitSlots.assign(CockpitSlot.DRIVE, CockpitSlot.IPTV, L, CockpitSlot.IPTV)
        assertEquals(CockpitSlot.IPTV, l)
        assertEquals(CockpitSlot.DRIVE, r)
        val (l2, r2) = CockpitSlots.assign(CockpitSlot.CAMERA, CockpitSlot.MAP, R, CockpitSlot.CAMERA)
        assertEquals(CockpitSlot.MAP, l2)
        assertEquals(CockpitSlot.CAMERA, r2)
    }

    @Test fun sharedContentMayRepeat() {
        val (l, r) = CockpitSlots.assign(CockpitSlot.MAP, CockpitSlot.DRIVE, R, CockpitSlot.MAP)
        assertEquals(CockpitSlot.MAP, l)
        assertEquals(CockpitSlot.MAP, r)
        val app = CockpitSlot.app("com.a.b")
        val (l2, r2) = CockpitSlots.assign(app, CockpitSlot.MAP, R, app)
        assertEquals(app, l2)
        assertEquals(app, r2)
    }

    @Test fun mediaStripOnlyOverPassiveViews() {
        assertTrue(CockpitSlots.showsMediaStrip(CockpitSlot.MAP))
        assertFalse(CockpitSlots.showsMediaStrip(CockpitSlot.BROWSER))
        assertFalse(CockpitSlots.showsMediaStrip(CockpitSlot.IPTV))
        assertFalse(CockpitSlots.showsMediaStrip(CockpitSlot.MEDIA))
    }
}
