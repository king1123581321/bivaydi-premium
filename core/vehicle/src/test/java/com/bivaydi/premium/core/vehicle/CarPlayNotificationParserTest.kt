package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.hud.Maneuver
import com.bivaydi.premium.core.vehicle.nav.CarPlayGuidanceHub
import com.bivaydi.premium.core.vehicle.nav.CarPlayNotificationParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CarPlayNotificationParserTest {
    private val pkg = "com.shihab.diplay"
    private fun parse(title: String?, text: String?, sub: String? = null, big: String? = null) =
        CarPlayNotificationParser.parse(pkg, title, text, sub, big)

    @Before fun reset() = CarPlayGuidanceHub.resetForTest()

    @Test fun knownSources() {
        assertTrue(CarPlayNotificationParser.isNavSource("com.shihab.diplay"))
        assertTrue(CarPlayNotificationParser.isNavSource("cn.manstep.phonemirrorBox"))
        assertTrue(CarPlayNotificationParser.isNavSource("com.carlinkit.carplay"))
        assertTrue(CarPlayNotificationParser.isNavSource("com.google.android.apps.maps"))
        assertFalse(CarPlayNotificationParser.isNavSource("com.whatsapp"))
        assertFalse(CarPlayNotificationParser.isNavSource(null))
    }

    @Test fun turkishStreetDistanceAndEta() {
        val g = parse("Atatürk Caddesi yönüne sağa dönün", "300 m", "14:32 varış")!!
        assertEquals(Maneuver.RIGHT, g.maneuver)
        assertEquals(300, g.distanceM)
        assertEquals("Atatürk Caddesi", g.street)
        assertEquals("14:32", g.eta)
        assertNull(g.remainingKm)
        assertNull(g.remainingMin)
        val hud = g.toHudInstruction()!!
        assertEquals(Maneuver.RIGHT, hud.maneuver)
        assertEquals(300, hud.distanceMeters)
    }

    @Test fun turkishDistanceInsideInstruction() {
        val g = parse("Büyükdere Caddesi", "300 m sonra sağa dönün")!!
        assertEquals(Maneuver.RIGHT, g.maneuver)
        assertEquals(300, g.distanceM)
        assertEquals("Büyükdere Caddesi", g.street)
        assertEquals("Sağa dönün", g.instruction)
    }

    @Test fun englishWithSummary() {
        val g = parse("Turn right onto Main St", "0.2 mi", "Arrival 14:45 · 12 km · 18 min")!!
        assertEquals(Maneuver.RIGHT, g.maneuver)
        assertEquals(322, g.distanceM)
        assertEquals("Main St", g.street)
        assertEquals("Turn right onto Main St", g.instruction)
        assertEquals("14:45", g.eta)
        assertEquals(12.0, g.remainingKm!!, 0.001)
        assertEquals(18, g.remainingMin)
    }

    @Test fun englishLeadingDistance() {
        val g = parse(null, "In 400 m, turn left onto Oak Avenue")!!
        assertEquals(Maneuver.LEFT, g.maneuver)
        assertEquals(400, g.distanceM)
        assertEquals("Oak Avenue", g.street)
        assertEquals("Turn left onto Oak Avenue", g.instruction)
    }

    @Test fun kilometersWithCommaAndThousands() {
        assertEquals(1200, parse("1,2 km", "Sola dönün")!!.distanceM)
        assertEquals(1000, parse("1.000 m", "Sola dönün")!!.distanceM)
        assertEquals(Maneuver.LEFT, parse("1,2 km", "Sola dönün")!!.maneuver)
    }

    @Test fun summaryWithHoursAndMinutes() {
        val g = parse("2 km", "Düz devam edin", "Varış 15:10 · 1 sa 5 dk · 85 km")!!
        assertEquals(Maneuver.STRAIGHT, g.maneuver)
        assertEquals(2000, g.distanceM)
        assertEquals("15:10", g.eta)
        assertEquals(65, g.remainingMin)
        assertEquals(85.0, g.remainingKm!!, 0.001)
    }

    @Test fun roundaboutExits() {
        val tr = parse("500 m", "Dönel kavşaktan 2. çıkışı kullanın")!!
        assertEquals(Maneuver.ROUNDABOUT, tr.maneuver)
        assertEquals(2, tr.roundaboutExit)
        assertEquals(2, tr.toHudInstruction()!!.roundaboutExit)
        val en = parse("200 m", "At the roundabout, take the 3rd exit")!!
        assertEquals(Maneuver.ROUNDABOUT, en.maneuver)
        assertEquals(3, en.roundaboutExit)
        val word = parse("200 m", "Göbekten ikinci çıkıştan çıkın")!!
        assertEquals(Maneuver.ROUNDABOUT, word.maneuver)
        assertEquals(2, word.roundaboutExit)
    }

    @Test fun otherManeuvers() {
        assertEquals(Maneuver.SLIGHT_LEFT, CarPlayNotificationParser.maneuverOf("Keep left"))
        assertEquals(Maneuver.SLIGHT_RIGHT, CarPlayNotificationParser.maneuverOf("Sağdan devam edin"))
        assertEquals(Maneuver.SLIGHT_RIGHT, CarPlayNotificationParser.maneuverOf("Sağ şeride geçin"))
        assertEquals(Maneuver.SHARP_LEFT, CarPlayNotificationParser.maneuverOf("Keskin sola dönün"))
        assertEquals(Maneuver.UTURN, CarPlayNotificationParser.maneuverOf("U dönüşü yapın"))
        assertEquals(Maneuver.UTURN, CarPlayNotificationParser.maneuverOf("Make a U-turn"))
        assertEquals(Maneuver.ARRIVE, CarPlayNotificationParser.maneuverOf("Varış noktası sağda"))
        assertEquals(Maneuver.ARRIVE, CarPlayNotificationParser.maneuverOf("Your destination is on the left"))
        assertEquals(Maneuver.SLIGHT_RIGHT, CarPlayNotificationParser.maneuverOf("Take exit 12 on the right"))
        assertEquals(Maneuver.LEFT, CarPlayNotificationParser.maneuverOf("SOLA DÖNÜN"))
    }

    @Test fun unsureManeuverStaysNull() {
        assertNull(CarPlayNotificationParser.maneuverOf("Çıkışı kullanın"))
        assertNull(CarPlayNotificationParser.maneuverOf("Kuzey Marmara Otoyolu"))
        assertNull(CarPlayNotificationParser.maneuverOf("Merge"))
    }

    @Test fun distanceWithoutManeuverHasNoHudInstruction() {
        val g = parse("1,2 km", "Kuzey Marmara Otoyolu")!!
        assertEquals(1200, g.distanceM)
        assertNull(g.maneuver)
        assertEquals("Kuzey Marmara Otoyolu", g.street)
        assertNull(g.toHudInstruction()) // ok uydurulmaz
    }

    @Test fun nonNavigationNotificationIsIgnored() {
        assertNull(parse("DiPlay", "CarPlay bağlandı"))
        assertNull(parse("Spotify", "Now playing"))
        assertNull(parse(null, null))
        assertNull(parse("", "  "))
    }

    @Test fun noInventedDefaults() {
        val g = parse(null, "Sağa dönün")!!
        assertNull(g.distanceM)
        assertNull(g.eta)
        assertNull(g.remainingKm)
        assertNull(g.remainingMin)
        assertNull(g.street)
        assertNull(g.toHudInstruction())
    }

    @Test fun minutesAreNotMeters() {
        val g = parse("Sola dönün", null, "18 min")!!
        assertNull(g.distanceM)
        assertEquals(18, g.remainingMin)
    }

    // ---- CarPlayGuidanceHub ----

    @Test fun hubIgnoresOtherPackages() {
        assertNull(CarPlayGuidanceHub.onNotification("k", "com.whatsapp", "300 m", "Sağa dönün", null, null, 0L, 0L))
        assertTrue(CarPlayGuidanceHub.recent.value.isEmpty())
        assertNull(CarPlayGuidanceHub.guidance.value)
    }

    @Test fun hubFreshnessAndRemoval() {
        val g = CarPlayGuidanceHub.onNotification("k1", pkg, "300 m", "Sağa dönün", null, null, 1_000L, 5L)
        assertNotNull(g)
        assertNotNull(CarPlayGuidanceHub.fresh(1_000L + 9_999))
        assertNull(CarPlayGuidanceHub.fresh(1_000L + 10_000))
        // yeniden okuma tazeliği uzatır
        CarPlayGuidanceHub.onNotification("k1", pkg, "300 m", "Sağa dönün", null, null, 9_000L, 6L)
        assertNotNull(CarPlayGuidanceHub.fresh(15_000L))
        CarPlayGuidanceHub.onRemoved("other")
        assertNotNull(CarPlayGuidanceHub.guidance.value)
        CarPlayGuidanceHub.onRemoved("k1")
        assertNull(CarPlayGuidanceHub.guidance.value)
        assertNull(CarPlayGuidanceHub.fresh(15_000L))
    }

    @Test fun hubClearsWhenSameNotificationStopsGuiding() {
        CarPlayGuidanceHub.onNotification("k1", pkg, "300 m", "Sağa dönün", null, null, 1_000L, 1L)
        CarPlayGuidanceHub.onNotification("k1", pkg, "DiPlay", "Rota sona erdi", null, null, 2_000L, 2L)
        assertNull(CarPlayGuidanceHub.guidance.value)
    }

    @Test fun hubLogKeepsLastTenAndDeduplicates() {
        repeat(3) { CarPlayGuidanceHub.onNotification("k", pkg, "300 m", "Sağa dönün", null, null, it.toLong(), it.toLong()) }
        assertEquals(1, CarPlayGuidanceHub.recent.value.size)
        assertEquals(2L, CarPlayGuidanceHub.recent.value.first().wallMs)
        assertNotNull(CarPlayGuidanceHub.recent.value.first().parsed)
        repeat(12) { i -> CarPlayGuidanceHub.onNotification("s$i", pkg, "DiPlay", "durum $i", null, null, 100L + i, 100L + i) }
        val r = CarPlayGuidanceHub.recent.value
        assertEquals(CarPlayGuidanceHub.LOG_SIZE, r.size)
        assertEquals("durum 11", r.first().text)
        assertNull(r.first().parsed) // ayrıştırılamayan da listelenir (biçimi öğrenmek için)
    }

    @Test fun hubStepKeyAdvancesOnNewManeuverOnly() {
        CarPlayGuidanceHub.onNotification("k", pkg, "500 m", "Sağa dönün", null, null, 0L, 0L)
        val a = CarPlayGuidanceHub.stepKey
        CarPlayGuidanceHub.onNotification("k", pkg, "300 m", "Sağa dönün", null, null, 1L, 1L)
        assertEquals(a, CarPlayGuidanceHub.stepKey)
        CarPlayGuidanceHub.onNotification("k", pkg, "800 m", "Sola dönün", null, null, 2L, 2L)
        assertNotEquals(a, CarPlayGuidanceHub.stepKey)
    }
}
