package com.bivaydi.premium.core.vehicle.extras

import com.bivaydi.premium.core.vehicle.model.Gear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModeLogicTest {

    @Test
    fun pinHashIsSaltedAndVerifies() {
        val s1 = PinHasher.newSalt()
        val s2 = PinHasher.newSalt()
        assertEquals(16, s1.size)
        val h1 = PinHasher.hash("1234", s1)
        assertEquals(64, h1.length)
        assertNotEquals(h1, PinHasher.hash("1234", s2))
        assertTrue(PinHasher.matches("1234", s1, h1))
        assertFalse(PinHasher.matches("1235", s1, h1))
        assertFalse(PinHasher.matches("12a4", s1, h1))
        // Hex ↔ bayt
        with(PinHasher) { assertTrue(PinHasher.hexToBytes(s1.toHex())!!.contentEquals(s1)) }
        assertNull(PinHasher.hexToBytes("abc"))
    }

    @Test
    fun knownSha256Vector() {
        // SHA-256("" ‖ "1234")
        assertEquals("03ac674216f3e15c761ee1a5e255f067953623c8b388b4459e13f978d7c846f4", PinHasher.hash("1234", ByteArray(0)))
    }

    @Test
    fun pinValidation() {
        assertTrue(PinHasher.isValidPin("0000"))
        assertFalse(PinHasher.isValidPin("123"))
        assertFalse(PinHasher.isValidPin("12345"))
        assertFalse(PinHasher.isValidPin("١٢٣٤")) // Arapça-Hint rakamları kabul edilmez
    }

    @Test
    fun limiterLocksAfterFiveWrong() {
        val l = PinAttemptLimiter()
        repeat(4) { l.onResult(false, 0) }
        assertTrue(l.canTry(0))
        assertEquals(1, l.attemptsLeft)
        l.onResult(false, 1_000)
        assertFalse(l.canTry(1_000))
        assertEquals(30_000L, l.remainingLockMs(1_000))
        assertTrue(l.canTry(31_000))
        l.onResult(true, 31_000)
        assertEquals(5, l.attemptsLeft)
    }

    @Test
    fun restDrainUsesOnlyRealValues() {
        val s = RestSession(0, 80f, 400f, Gear.P)
        val d = RestRules.drain(s, 78.5f, 392f)
        assertEquals(-1.5f, d.socDelta!!, 1e-4f)
        assertEquals(-8f, d.rangeDeltaKm!!, 1e-4f)
        val demo = RestRules.drain(RestSession(0, null, null, null), 78f, 390f)
        assertNull(demo.socDelta)
        assertNull(demo.rangeDeltaKm)
    }

    @Test
    fun restEndsOnGearChangeOnlyWithGearData() {
        assertTrue(RestRules.shouldEnd(Gear.P, Gear.D))
        assertFalse(RestRules.shouldEnd(Gear.P, Gear.P))
        assertFalse(RestRules.shouldEnd(Gear.P, null))
        assertFalse(RestRules.shouldEnd(Gear.P, Gear.UNKNOWN))
        assertFalse(RestRules.shouldEnd(null, null))
        assertFalse(RestRules.shouldEnd(null, Gear.P))
        assertTrue(RestRules.shouldEnd(null, Gear.R))
        assertTrue(RestRules.canStart(0f))
        assertFalse(RestRules.canStart(30f))
        assertEquals("1 sa 5 dk", RestRules.elapsedText(65 * 60_000L))
    }

    @Test
    fun homeArrivalFiresOncePerArrival() {
        val d = HomeArrivalDetector()
        assertFalse(d.onDistance(100.0)) // uygulama evde açıldı: tetiklenmez
        assertFalse(d.onDistance(5_000.0))
        assertFalse(d.onDistance(450.0))
        assertTrue(d.onDistance(290.0))
        assertFalse(d.onDistance(100.0))
        assertFalse(d.onDistance(400.0)) // histerezis içinde gidip gelme
        assertFalse(d.onDistance(250.0))
        assertFalse(d.onDistance(700.0))
        assertTrue(d.onDistance(200.0))
    }

    @Test
    fun webhookUrlValidation() {
        assertTrue(HomeAssistantWebhook.isValidUrl("http://192.168.1.10:8123/api/webhook/abc"))
        assertTrue(HomeAssistantWebhook.isValidUrl("https://ev.example.org/api/webhook/x"))
        assertFalse(HomeAssistantWebhook.isValidUrl("ftp://x/y"))
        assertFalse(HomeAssistantWebhook.isValidUrl(""))
        assertFalse(HomeAssistantWebhook.isValidUrl("javascript:alert(1)"))
        assertEquals("""{"event":"arriving_home"}""", HomeAssistantWebhook.PAYLOAD)
    }

    @Test
    fun messagePolicy() {
        val p = MessageReadPolicy()
        fun m(pkg: String = "com.whatsapp", title: String? = "Ahmet", text: String? = "Geliyorum", summary: Boolean = false) =
            IncomingMessage(pkg, title, text, summary, false, 0)
        assertEquals("WhatsApp, Ahmet: Geliyorum", p.shouldRead(m(), 0, enabled = true, valet = false, guidanceBusy = false))
        // aynı mesaj tekrar okunmaz
        assertNull(p.shouldRead(m(), 20_000, true, false, false))
        // kapalı / vale / anons sırasında okunmaz
        assertNull(p.shouldRead(m(text = "a"), 30_000, false, false, false))
        assertNull(p.shouldRead(m(text = "b"), 30_000, true, true, false))
        assertNull(p.shouldRead(m(text = "c"), 30_000, true, false, true))
        // bilinmeyen paket, özet, grup özeti
        assertNull(p.shouldRead(m(pkg = "com.example.bank"), 40_000, true, false, false))
        assertNull(p.shouldRead(m(text = "3 yeni mesaj"), 40_000, true, false, false))
        assertNull(p.shouldRead(m(summary = true, text = "x"), 40_000, true, false, false))
        // SMS, başlıksız
        assertEquals("SMS mesajı. Kod 1234", p.shouldRead(m(pkg = "com.google.android.apps.messaging", title = "", text = "Kod 1234"), 50_000, true, false, false))
        // en az 8 sn aralık
        assertNull(p.shouldRead(m(text = "yeni"), 52_000, true, false, false))
        // uzun metin kısaltılır
        val long = p.shouldRead(m(text = "x".repeat(400)), 70_000, true, false, false)!!
        assertTrue(long.endsWith("…"))
        assertTrue(long.length < 200)
    }
}
