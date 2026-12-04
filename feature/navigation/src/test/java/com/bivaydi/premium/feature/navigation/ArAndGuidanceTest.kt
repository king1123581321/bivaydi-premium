package com.bivaydi.premium.feature.navigation

import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ArProjectorTest {
    private val lat = 41.0
    private val lon = 29.0

    @Test
    fun pointNorth_isAhead_whenHeadingNorth() {
        val p = ArProjector.toLocal(lat, lon, 0.0, lat + 0.0009, lon) // ~100 m kuzey
        assertTrue(p.forward in 95.0..105.0)
        assertTrue(abs(p.right) < 0.5)
    }

    @Test
    fun pointNorth_isOnLeft_whenHeadingEast() {
        val p = ArProjector.toLocal(lat, lon, 90.0, lat + 0.0009, lon)
        assertTrue(abs(p.forward) < 0.5)
        assertTrue(p.right < -95.0)
    }

    @Test
    fun projection_centersStraightAhead_andRisesTowardHorizon() {
        val near = ArProjector.project(LocalPoint(0.0, 5.0), 1920f, 720f)!!
        val far = ArProjector.project(LocalPoint(0.0, 80.0), 1920f, 720f)!!
        assertEquals(960f, near.x, 0.5f)
        assertTrue(far.y < near.y)
        assertTrue(far.y > 720f * 0.42f)
    }

    @Test
    fun projection_behindCamera_isNull() {
        assertNull(ArProjector.project(LocalPoint(0.0, -3.0), 1920f, 720f))
        assertNull(ArProjector.project(LocalPoint(0.0, 0.5), 1920f, 720f))
    }

    @Test
    fun rightPoint_projectsRightOfCenter() {
        val p = ArProjector.project(LocalPoint(3.0, 20.0), 1920f, 720f)!!
        assertTrue(p.x > 960f)
    }

    @Test
    fun pathAhead_followsRouteForward() {
        val coords = (0..20).map { (lat + it * 0.0001) to lon } // kuzeye düz yol, ~11 m aralık
        val path = ArProjector.pathAhead(coords, 0, lat, lon, 0.0, maxMeters = 100.0)
        assertTrue(path.size > 5)
        assertTrue(path.zipWithNext().all { (a, b) -> b.forward >= a.forward - 0.01 })
        assertTrue(path.last().forward in 90.0..125.0)
        assertTrue(path.all { abs(it.right) < 0.5 })
    }

    @Test
    fun bend_growsAsTurnApproaches() {
        val far = ArProjector.bendFor(-1, 240.0)
        val near = ArProjector.bendFor(-1, 20.0)
        assertTrue(near < far)            // sola: daha negatif
        assertEquals(0.0, ArProjector.bendFor(0, 10.0), 1e-9)
        assertTrue(ArProjector.bendFor(1, 0.0) <= 1.0)
    }

    @Test
    fun syntheticPath_bendsInManeuverDirection() {
        val right = ArProjector.syntheticPath(0.9, 30.0)
        val left = ArProjector.syntheticPath(-0.9, 30.0)
        assertTrue(right.last().right > 5.0)
        assertTrue(left.last().right < -5.0)
        assertEquals(0.0, right.first().right, 1e-9)
    }
}

class RouteProgressTest {
    private val coords = (0..100).map { (41.0 + it * 0.0001) to 29.0 } // ~1.1 km kuzeye

    @Test
    fun nearestIndex_findsClosestPoint() {
        assertEquals(50, RouteProgress.nearestIndex(coords, 41.0050, 29.0, hint = 40))
    }

    @Test
    fun remaining_decreasesAlongRoute() {
        val a = RouteProgress.remainingMeters(coords, 10, 41.0010, 29.0)
        val b = RouteProgress.remainingMeters(coords, 60, 41.0060, 29.0)
        assertTrue(a > b)
        assertTrue(a in 950.0..1050.0)
    }

    @Test
    fun remainingSeconds_scalesWithDistance() {
        assertEquals(300.0, RouteProgress.remainingSeconds(1000.0, 600.0, 500.0), 1e-6)
        assertEquals(0.0, RouteProgress.remainingSeconds(0.0, 600.0, 500.0), 1e-6)
    }
}

class SpeedLimitAndChargeTest {
    @Test
    fun parsesOsmMaxspeed() {
        assertEquals(50, SpeedLimitParser.parse("50"))
        assertEquals(80, SpeedLimitParser.parse("50 mph"))
        assertEquals(50, SpeedLimitParser.parse("TR:urban"))
        assertEquals(90, SpeedLimitParser.parse("TR:rural"))
        assertEquals(120, SpeedLimitParser.parse("TR:motorway"))
        assertNull(SpeedLimitParser.parse("none"))
        assertNull(SpeedLimitParser.parse(null))
        assertNull(SpeedLimitParser.parse("signals"))
    }

    @Test
    fun parsesOverpassResponse() {
        val json = """{"elements":[{"type":"way","tags":{"highway":"primary"}},{"type":"way","tags":{"maxspeed":"70"}}]}"""
        assertEquals(70, SpeedLimitClient.parse(json))
        assertNull(SpeedLimitClient.parse("{}"))
        assertNull(SpeedLimitClient.parse("bozuk"))
    }

    @Test
    fun chargeAdvice() {
        assertNull(ChargePlanner.advise(100.0, null))
        assertEquals(ChargePlanner.Advice.OK, ChargePlanner.advise(100.0, 400.0))
        assertEquals(ChargePlanner.Advice.TIGHT, ChargePlanner.advise(360.0, 400.0))
        assertEquals(ChargePlanner.Advice.CHARGE_NEEDED, ChargePlanner.advise(450.0, 400.0))
    }
}

class VoiceAnnouncerTest {
    private fun ins(m: Int, man: Maneuver = Maneuver.LEFT) = HudInstruction(man, m, "Atatürk Caddesi")

    @Test
    fun announcesEachBandOnce_inOrder() {
        val v = VoiceAnnouncer(turkish = true)
        assertNull(v.phraseFor(1, ins(1500)))
        assertEquals("800 metre sonra sola dönün, Atatürk Caddesi", v.phraseFor(1, ins(780)))
        assertNull(v.phraseFor(1, ins(700)))
        assertNotNull(v.phraseFor(1, ins(290)))
        assertEquals("Şimdi sola dönün, Atatürk Caddesi", v.phraseFor(1, ins(40)))
        assertNull(v.phraseFor(1, ins(45)))
    }

    @Test
    fun gpsJitter_doesNotRepeatFartherBand() {
        val v = VoiceAnnouncer()
        assertNotNull(v.phraseFor(2, ins(50)))
        assertNull(v.phraseFor(2, ins(250)))   // titreme ile geri sıçrama
        assertNotNull(v.phraseFor(3, ins(250))) // yeni adım
    }

    @Test
    fun englishAndRoundabout() {
        val v = VoiceAnnouncer(turkish = false)
        val p = v.build(HudInstruction(Maneuver.ROUNDABOUT, 300, "Main St", 2), now = false)
        assertEquals("In 300 meters, at the roundabout take exit 2 onto Main St", p)
    }

    @Test
    fun turkishKilometres() {
        val v = VoiceAnnouncer(turkish = true)
        assertEquals("1,2 kilometre", v.distanceText(1234))
        assertEquals("2 kilometre", v.distanceText(2000))
    }

    @Test
    fun speedWarning_hasCooldown() {
        val v = VoiceAnnouncer()
        assertNull(v.speedWarning(52f, 50, 0L))
        assertEquals("Hız sınırı 50", v.speedWarning(60f, 50, 100_000L))
        assertNull(v.speedWarning(60f, 50, 110_000L))
        assertNotNull(v.speedWarning(60f, 50, 140_000L))
        assertNull(v.speedWarning(60f, null, 200_000L))
    }
}
