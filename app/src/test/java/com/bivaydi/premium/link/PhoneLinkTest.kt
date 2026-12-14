package com.bivaydi.premium.link

import com.bivaydi.premium.core.vehicle.control.ComfortCommand
import com.bivaydi.premium.core.vehicle.control.ComfortVehicleContext
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.DoorStates
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.GpsSample
import com.bivaydi.premium.core.vehicle.model.Tire
import com.bivaydi.premium.core.vehicle.model.TireSet
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot
import com.bivaydi.premium.core.vehicle.model.VehicleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneCommandWhitelistTest {
    private fun parse(vararg p: Pair<String, Any?>) = PhoneCommandParser.parse(mapOf(*p))
    private fun ok(r: PhoneCommandResult) = (r as PhoneCommandResult.Ok).command
    private fun rejected(r: PhoneCommandResult) = r as PhoneCommandResult.Rejected

    @Test fun `beyaz listedeki komutlar ayrıştırılır`() {
        assertEquals(PhoneCommand.Status("1"), ok(parse("id" to "1", "cmd" to "status")))
        assertEquals(PhoneCommand.CameraStart("2", "rear"), ok(parse("id" to "2", "cmd" to "camera.start", "camera" to "rear")))
        assertEquals(PhoneCommand.CameraStart("3", "id:4"), ok(parse("id" to "3", "cmd" to "camera.start", "camera" to "id:4")))
        assertEquals(PhoneCommand.SentrySet("4", true), ok(parse("id" to "4", "cmd" to "sentry.set", "on" to true)))
        assertEquals(PhoneCommand.Talk("5", false), ok(parse("id" to "5", "cmd" to "talk", "on" to false)))
        assertEquals(PhoneCommand.SentryImage("6", "a1b2c3"), ok(parse("id" to "6", "cmd" to "sentry.image", "event" to "a1b2c3")))
    }

    @Test fun `bilinmeyen ve sürüş dinamiği komutları reddedilir`() {
        for (name in listOf("steering", "brake", "throttle", "set_gear", "drive_mode", "regen_level", "adas_enable", "can_write", "autopilot")) {
            val r = rejected(parse("id" to "9", "cmd" to name))
            assertTrue(name, r.drivingDynamics)
        }
        assertFalse(rejected(parse("id" to "9", "cmd" to "install_apk")).drivingDynamics)
        assertFalse(rejected(parse("id" to "9", "cmd" to "shell")).drivingDynamics)
    }

    @Test fun `kimlik, kamera ve olay alanları doğrulanır`() {
        assertNull(rejected(parse("cmd" to "status")).id)
        assertNull(rejected(parse("id" to "x".repeat(17), "cmd" to "status")).id)
        rejected(parse("id" to "1", "cmd" to "camera.start", "camera" to "../../etc"))
        rejected(parse("id" to "1", "cmd" to "camera.start"))
        rejected(parse("id" to "1", "cmd" to "sentry.image", "event" to "../x"))
        rejected(parse("id" to "1", "cmd" to "sentry.set", "on" to "evet"))
    }

    @Test fun `konfor yalnız klima alt kümesi`() {
        val power = ok(parse("id" to "1", "cmd" to "comfort", "command" to "climate_power", "on" to true)) as PhoneCommand.Comfort
        assertEquals(ComfortCommand.ClimatePower(true), power.command)
        val temp = ok(parse("id" to "2", "cmd" to "comfort", "command" to "climate_temp", "celsius" to 21.5)) as PhoneCommand.Comfort
        assertEquals(ComfortCommand.SetTemperature(21.5f), temp.command)
        ok(parse("id" to "3", "cmd" to "comfort", "command" to "ac", "on" to false))
        // Kilit, cam, bagaj, sunroof, koltuk, fan: telefondan yok.
        for (c in listOf("door_lock", "window", "trunk", "sunroof", "seat_heat", "fan", "interior_light", "ambient_light")) {
            rejected(parse("id" to "4", "cmd" to "comfort", "command" to c, "lock" to false, "open" to true, "on" to true, "level" to 1))
        }
        assertTrue(rejected(parse("id" to "5", "cmd" to "comfort", "command" to "brake")).drivingDynamics)
        // Sınır dışı sıcaklık codec'te reddedilir.
        rejected(parse("id" to "6", "cmd" to "comfort", "command" to "climate_temp", "celsius" to 40))
    }

    @Test fun `büyük veri parçalara bölünür`() {
        val b64 = "A".repeat(PhoneMessages.BLOB_CHUNK * 2 + 5)
        val parts = PhoneMessages.blobChunks("7", "image/jpeg", b64)
        assertEquals(3, parts.size)
        assertEquals(true, parts.last()["last"])
        assertEquals(false, parts.first()["last"])
        assertEquals(b64, parts.joinToString("") { it["data"] as String })
    }
}

class LinkStateMachineTest {
    private fun run(vararg e: LinkEvent) = e.fold(LinkSnapshot()) { s, ev -> LinkStateMachine.reduce(s, ev) }

    @Test fun `açılış, kimlik ve kopma`() {
        assertEquals(LinkPhase.NOT_CONFIGURED, run(LinkEvent.Enable(false)).phase)
        var s = run(LinkEvent.Enable(true), LinkEvent.SocketOpening, LinkEvent.AuthOk)
        assertEquals(LinkPhase.ONLINE, s.phase)
        s = LinkStateMachine.reduce(s, LinkEvent.PeerUp("p1"))
        s = LinkStateMachine.reduce(s, LinkEvent.SocketClosed("ağ"))
        assertEquals(LinkPhase.BACKOFF, s.phase)
        assertEquals(1, s.attempt)
        assertTrue("sunucu kopunca P2P eş sürer", s.remoteActive)
        s = LinkStateMachine.reduce(s, LinkEvent.AuthOk)
        assertEquals(0, s.attempt)
    }

    @Test fun `kamera ve ses yalnız eş varken, son eş düşünce kapanır`() {
        var s = run(LinkEvent.Enable(true), LinkEvent.AuthOk, LinkEvent.CameraStarted("front"), LinkEvent.Talk(true))
        assertNull("eş yokken kamera açılmaz", s.cameraKey)
        assertFalse(s.talk)
        s = run(LinkEvent.Enable(true), LinkEvent.AuthOk, LinkEvent.PeerUp("p1"), LinkEvent.PeerUp("p2"),
            LinkEvent.CameraStarted("front"), LinkEvent.Talk(true), LinkEvent.Listen(true))
        assertTrue(s.cameraLive); assertTrue(s.talk); assertTrue(s.listen)
        s = LinkStateMachine.reduce(s, LinkEvent.PeerDown("p1"))
        assertTrue("başka eş varken sürer", s.cameraLive)
        s = LinkStateMachine.reduce(s, LinkEvent.PhoneRevoked("p2"))
        assertFalse(s.remoteActive); assertNull(s.cameraKey); assertFalse(s.talk); assertFalse(s.listen)
    }

    @Test fun `ses iptali ve kapatma her şeyi sıfırlar`() {
        var s = run(LinkEvent.Enable(true), LinkEvent.AuthOk, LinkEvent.PeerUp("p"), LinkEvent.Talk(true), LinkEvent.Listen(true))
        s = LinkStateMachine.reduce(s, LinkEvent.AudioRevoked)
        assertFalse(s.talk); assertFalse(s.listen); assertTrue(s.remoteActive)
        s = LinkStateMachine.reduce(s, LinkEvent.CameraStarted("rear"))
        s = LinkStateMachine.reduce(s, LinkEvent.Disable)
        assertEquals(LinkSnapshot(), s)
    }

    @Test fun `kimlik reddi kendiliğinden yeniden denenmez ve eşleri düşürür`() {
        var s = run(LinkEvent.Enable(true), LinkEvent.AuthOk, LinkEvent.PeerUp("p"), LinkEvent.AuthFailed("jeton"))
        assertEquals(LinkPhase.AUTH_FAILED, s.phase)
        assertFalse(s.wantsSocket); assertFalse(s.remoteActive)
        s = LinkStateMachine.reduce(s, LinkEvent.SocketClosed(null))
        assertEquals(LinkPhase.AUTH_FAILED, s.phase)
        s = LinkStateMachine.reduce(s, LinkEvent.PeerUp("p"))
        assertFalse(s.remoteActive)
    }

    @Test fun `görünür rozet metni`() {
        assertNull(PhoneLinkBadge.text(run(LinkEvent.Enable(true), LinkEvent.AuthOk)))
        val s = run(LinkEvent.Enable(true), LinkEvent.AuthOk, LinkEvent.PeerUp("p"), LinkEvent.CameraStarted("front"))
        assertEquals("Telefon bağlı · kamera izleniyor", PhoneLinkBadge.text(s))
        assertEquals("Telefon bağlı · kamera izleniyor · mikrofon açık", PhoneLinkBadge.text(LinkStateMachine.reduce(s, LinkEvent.Listen(true))))
    }

    @Test fun `yeniden bağlanma gecikmesi üstel ve sınırlı`() {
        assertEquals(1_000L, ReconnectBackoff.delayMs(0, 0.0))
        assertEquals(8_000L, ReconnectBackoff.delayMs(3, 0.0))
        assertEquals(ReconnectBackoff.MAX_MS + 1_000, ReconnectBackoff.delayMs(50, 1.0))
    }
}

class AudioGateAndStatusTest {
    @Test fun `ses yalnız doğrulanmış P ve duruşta`() {
        assertTrue(AudioGate.evaluate(ComfortVehicleContext(Gear.P, 0f), remoteActive = true, sentryArmed = false).allowed)
        assertTrue(AudioGate.evaluate(ComfortVehicleContext(Gear.P, 0f), remoteActive = false, sentryArmed = true).allowed)
        assertFalse(AudioGate.evaluate(ComfortVehicleContext(Gear.P, 0f), remoteActive = false, sentryArmed = false).allowed)
        assertFalse(AudioGate.evaluate(ComfortVehicleContext(Gear.D, 0f), true, false).allowed)
        assertFalse(AudioGate.evaluate(ComfortVehicleContext(Gear.P, 12f), true, false).allowed)
        assertFalse("bilinmeyen vites", AudioGate.evaluate(ComfortVehicleContext(null, 0f), true, false).allowed)
        assertFalse("bilinmeyen hız", AudioGate.evaluate(ComfortVehicleContext(Gear.P, null), true, false).allowed)
    }

    @Test fun `şarj izleyici yalnız yeni oturumda bir kez`() {
        val w = ChargeWatcher()
        assertFalse("ilk gözlem taban", w.update(1000L))
        assertFalse(w.update(1000L))
        assertTrue(w.update(2000L))
        assertFalse(w.update(2000L))
        assertFalse(w.update(null))
        val empty = ChargeWatcher()
        assertFalse(empty.update(null))
        assertTrue(empty.update(5L))
    }

    @Test fun `sunucu adresi ve QR`() {
        assertEquals("https://1-2-3-4.sslip.io", LinkUrls.normalizeOrigin("1-2-3-4.sslip.io/"))
        assertNull(LinkUrls.normalizeOrigin("http://ornek.com"))
        assertNull(LinkUrls.normalizeOrigin("https://a@b.com"))
        assertEquals("wss://ornek.com/ws", LinkUrls.webSocket("https://ornek.com"))
        assertEquals("https://ornek.com/#pair=012345", LinkUrls.pairingQr("https://ornek.com", "012345"))
        assertNull(LinkUrls.pairingQr("https://ornek.com", "12345"))
    }

    private fun state(source: DataSourceKind) = VehicleState(
        snapshot = VehicleSnapshot(
            source = source, oemSpeedKmh = 0f, gear = Gear.P, socPercent = 81.26f, sohPercent = null, hvVoltage = null,
            lv12Voltage = null, powerKw = null, rangeKm = 402f,
            tires = TireSet(Tire(250f, 21f), Tire(251f, null), Tire(210f, 20f), Tire(249f, 20f)),
            turnSignal = TurnSignal.NONE, timestampMs = 0L, outsideTempC = 12.34f,
            doors = DoorStates(frontLeft = false, frontRight = true), locked = false,
        ),
        gps = GpsSample(41.0, 28.9, 0f, 0f, 7.6f, 123L, 0L, false),
        gpsFixAgeMs = 100L,
    )

    private val extras = StatusExtras(sentryArmed = true, sentryText = "İzliyor", climate = ClimateInfo(enabled = false, reason = "kapalı"))

    @Test fun `demo kaynakta OEM verisi gönderilmez, konum gönderilir`() {
        val m = PhoneStatusBuilder.build(state(DataSourceKind.MOCK), extras, 99L)
        assertEquals(true, m["demo"])
        assertNull(m["battery"]); assertNull(m["tires"]); assertNull(m["doors"]); assertNull(m["locked"]); assertNull(m["gear"])
        assertNull((m["temps"] as Map<*, *>)["outside"])
        assertEquals(41.0, (m["location"] as Map<*, *>)["lat"])
    }

    @Test fun `gerçek kaynakta pil, lastik ve kapılar`() {
        val m = PhoneStatusBuilder.build(state(DataSourceKind.BYD_AUTO), extras, 99L)
        val b = m["battery"] as Map<*, *>
        assertEquals(81.3, b["soc"])
        assertEquals(402.0, b["rangeKm"])
        val rl = (m["tires"] as Map<*, *>)["rl"] as Map<*, *>
        assertEquals(2.1, rl["bar"]); assertEquals(true, rl["low"])
        assertEquals(true, (m["doors"] as Map<*, *>)["anyOpen"])
        assertEquals(12.3, (m["temps"] as Map<*, *>)["outside"])
        assertEquals(true, (m["sentry"] as Map<*, *>)["armed"])
    }
}
