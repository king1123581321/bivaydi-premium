package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.camera.BlindSpotHold
import com.bivaydi.premium.core.vehicle.camera.BlindSpotSide
import com.bivaydi.premium.core.vehicle.model.TurnSignalState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlindSpotSignalTest {

    @Test fun signalOpensMatchingSideWhenCameraChosen() {
        assertEquals(BlindSpotSide.LEFT, BlindSpotHold.signalSide(TurnSignalState.LEFT, true, true, 1_000, 2_000))
        assertEquals(BlindSpotSide.RIGHT, BlindSpotHold.signalSide(TurnSignalState.RIGHT, false, true, 1_000, 2_000))
        assertNull(BlindSpotHold.signalSide(TurnSignalState.LEFT, false, true, 1_000, 2_000))
    }

    @Test fun hazardNoneUnknownOrStaleDoNothing() {
        assertNull(BlindSpotHold.signalSide(TurnSignalState.HAZARD, true, true, 1_000, 2_000))
        assertNull(BlindSpotHold.signalSide(TurnSignalState.NONE, true, true, 1_000, 2_000))
        assertNull(BlindSpotHold.signalSide(null, true, true, 1_000, 2_000))
        assertNull(BlindSpotHold.signalSide(TurnSignalState.LEFT, true, true, null, 2_000))
        assertNull(BlindSpotHold.signalSide(TurnSignalState.LEFT, true, true, 1_000, 1_000 + BlindSpotHold.SIGNAL_STALE_AFTER_MS + 1))
    }

    @Test fun signalOnlyWindowIsNotAlertingAndClosesAfterDelay() {
        val h = BlindSpotHold()
        val d = h.update(0L, BlindSpotSide.LEFT, alerting = false)!!
        assertEquals(BlindSpotSide.LEFT, d.side)
        assertFalse(d.alerting)
        // radar uyarısı gelince turuncu (alerting)
        assertTrue(h.update(100L, BlindSpotSide.LEFT)!!.alerting)
        // sinyal kapandı: 2 sn sonra kapanır
        assertFalse(h.update(1_000L, null)!!.alerting)
        assertNull(h.update(100L + BlindSpotHold.CLOSE_DELAY_MS, null))
    }
}
