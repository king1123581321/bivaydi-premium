package com.bivaydi.premium.core.vehicle.hud

import org.junit.Assert.assertEquals
import org.junit.Test

class HudLinkStatusTest {
    private val sent = HudBroadcaster.SendResult.Sent

    @Test fun offWins() {
        assertEquals(HudLinkState.Off, HudLinkStatus.from(false, true, true, sent))
        assertEquals(HudLinkState.Off, HudLinkStatus.from(false, false, false, null))
        assertEquals("Kapalı", HudLinkStatus.text(HudLinkState.Off))
    }

    @Test fun receiverMissingBeforeRoute() {
        assertEquals(HudLinkState.ReceiverMissing, HudLinkStatus.from(true, false, false, null))
        assertEquals(HudLinkState.ReceiverMissing, HudLinkStatus.from(true, true, true, HudBroadcaster.SendResult.ReceiverMissing))
        assertEquals("Alıcı bulunamadı: com.byd.clusterdebug", HudLinkStatus.text(HudLinkState.ReceiverMissing))
    }

    @Test fun noRoute() {
        val s = HudLinkStatus.from(true, true, false, null)
        assertEquals(HudLinkState.NoRoute, s)
        assertEquals("Açık · rota yok, gönderilecek bir şey yok", HudLinkStatus.text(s))
    }

    @Test fun sendingIncludesKeepaliveSkips() {
        assertEquals(HudLinkState.Sending, HudLinkStatus.from(true, true, true, sent))
        assertEquals(HudLinkState.Sending, HudLinkStatus.from(true, true, true, HudBroadcaster.SendResult.Skipped))
        assertEquals("Açık · gönderiliyor (ok/mesafe/sokak)", HudLinkStatus.text(HudLinkState.Sending))
    }

    @Test fun failuresAreVisible() {
        assertEquals(HudLinkState.Failed("x"), HudLinkStatus.from(true, true, true, HudBroadcaster.SendResult.Failed("x")))
        assertEquals(HudLinkState.Unencodable, HudLinkStatus.from(true, true, true, HudBroadcaster.SendResult.NotConfigured))
        assertEquals("Açık · gönderilemedi: x", HudLinkStatus.text(HudLinkState.Failed("x")))
    }

    @Test fun receiverTexts() {
        assertEquals("Alıcı kurulu: com.byd.clusterdebug", HudLinkStatus.receiverText(HudReceiverCheck(HudReceiverStatus.OK)))
        assertEquals(
            "Alıcı izin istiyor (byd.permission.X): yayın düşebilir",
            HudLinkStatus.receiverText(HudReceiverCheck(HudReceiverStatus.PERMISSION_REQUIRED, "byd.permission.X")),
        )
    }
}
