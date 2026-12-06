package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.hud.AssistLive
import com.bivaydi.premium.core.vehicle.hud.AssistReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistLiveTest {
    @Test
    fun newFieldsDefaultToNoAlert() {
        // Eski 3 argümanlı kullanım geçerli kalır; çarpışma uyarısı varsayılan kapalı.
        val r = AssistReading(1.2f, 0.1f, 1_000L)
        assertNull(r.leadDistanceM)
        assertNull(r.ttcSeconds)
        assertFalse(r.collisionAlert)
    }

    @Test
    fun collisionReadingFreshness() {
        val r = AssistReading(0.6f, null, 1_000L, leadDistanceM = 12f, ttcSeconds = 1.4f, collisionAlert = true)
        assertTrue(AssistLive.fresh(r, 1_500L)!!.collisionAlert)
        assertEquals(1.4f, AssistLive.fresh(r, 1_500L)!!.ttcSeconds!!, 1e-6f)
        // Bayat tahmin (AR ekranı kapandı / kamera durdu) uyarı göstermez
        assertNull(AssistLive.fresh(r, 1_001L + AssistLive.STALE_MS))
    }
}
