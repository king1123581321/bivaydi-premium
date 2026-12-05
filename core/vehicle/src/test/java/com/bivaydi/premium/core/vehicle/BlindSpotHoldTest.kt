package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.camera.BlindSpotDisplay
import com.bivaydi.premium.core.vehicle.camera.BlindSpotHold
import com.bivaydi.premium.core.vehicle.camera.BlindSpotSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BlindSpotHoldTest {

    @Test fun opensOnAlertAndClosesTwoSecondsAfterItClears() {
        val h = BlindSpotHold()
        assertNull(h.update(0, null))
        assertEquals(BlindSpotDisplay(BlindSpotSide.RIGHT, true), h.update(1_000, BlindSpotSide.RIGHT))
        assertEquals(BlindSpotDisplay(BlindSpotSide.RIGHT, true), h.update(3_000, BlindSpotSide.RIGHT))
        // Uyarı bitti: 2 sn boyunca açık kalır (yeşil kenar), sonra kapanır.
        assertEquals(BlindSpotDisplay(BlindSpotSide.RIGHT, false), h.update(3_500, null))
        assertEquals(1_500L, h.msUntilClose(3_500))
        assertEquals(BlindSpotDisplay(BlindSpotSide.RIGHT, false), h.update(4_999, null))
        assertNull(h.update(5_000, null))
        assertEquals(0L, h.msUntilClose(5_000))
    }

    @Test fun aNewAlertDuringTheTailRestartsTheHold() {
        val h = BlindSpotHold()
        h.update(0, BlindSpotSide.LEFT)
        h.update(1_500, null)
        assertEquals(BlindSpotDisplay(BlindSpotSide.LEFT, true), h.update(1_900, BlindSpotSide.LEFT))
        assertEquals(BlindSpotDisplay(BlindSpotSide.LEFT, false), h.update(3_800, null))
        assertNull(h.update(3_900, null))
    }

    @Test fun sideSwitchesImmediatelyToTheNewAlert() {
        val h = BlindSpotHold()
        h.update(0, BlindSpotSide.LEFT)
        assertEquals(BlindSpotDisplay(BlindSpotSide.RIGHT, true), h.update(500, BlindSpotSide.RIGHT))
    }

    @Test fun alertingSideNeedsAChosenCameraAndFreshData() {
        val h = BlindSpotHold()
        val now = 100_000L
        assertEquals(BlindSpotSide.LEFT, h.alertingSide(true, false, true, true, now, now))
        assertEquals(BlindSpotSide.RIGHT, h.alertingSide(false, true, true, true, now, now))
        // Kamera seçilmemiş taraf pencere açmaz.
        assertNull(h.alertingSide(true, false, false, true, now, now))
        // Bilinmiyor (null) uyarı değildir.
        assertNull(h.alertingSide(null, null, true, true, now, now))
        // Bayat veri (6 sn'den eski) uyarı sayılmaz.
        assertNull(h.alertingSide(true, true, true, true, now - 6_001, now))
        assertEquals(BlindSpotSide.LEFT, h.alertingSide(true, false, true, true, now - 6_000, now))
    }

    @Test fun bothSidesKeepTheOpenSideOtherwiseLeft() {
        val h = BlindSpotHold()
        assertEquals(BlindSpotSide.LEFT, h.alertingSide(true, true, true, true, 0, 0))
        h.update(0, BlindSpotSide.RIGHT)
        assertEquals(BlindSpotSide.RIGHT, h.alertingSide(true, true, true, true, 0, 0))
    }
}
