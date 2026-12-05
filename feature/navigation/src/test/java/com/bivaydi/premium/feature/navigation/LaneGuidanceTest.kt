package com.bivaydi.premium.feature.navigation

import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import com.bivaydi.premium.core.vehicle.model.GpsSample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LaneParsingTest {

    // Gerçek OSRM yanıt yapısı (kısaltılmış): her adımın intersections[0]'ı manevra noktasıdır,
    // `lanes` o kavşağa yaklaşırken yoldaki şeritlerdir (soldan sağa).
    private val osrm = """
        {"code":"Ok","routes":[{"distance":1200.0,"duration":120.0,
          "geometry":{"type":"LineString","coordinates":[[29.0,41.0],[29.0,41.01],[29.01,41.01]]},
          "legs":[{"steps":[
            {"name":"Atatürk Caddesi","distance":1100.0,
             "maneuver":{"type":"depart","location":[29.0,41.0]},
             "intersections":[
               {"location":[29.0,41.0],"out":0},
               {"location":[29.0,41.005],"in":0,"out":1,
                "lanes":[{"indications":["left"],"valid":false},{"indications":["straight"],"valid":true}]}
             ]},
            {"name":"Büyükdere Caddesi","distance":100.0,
             "maneuver":{"type":"turn","modifier":"right","location":[29.0,41.01]},
             "intersections":[
               {"location":[29.0,41.01],"in":2,"out":1,
                "lanes":[
                  {"indications":["left"],"valid":false},
                  {"indications":["straight"],"valid":false},
                  {"indications":["straight","right"],"valid":true},
                  {"indications":["right"],"valid":true}
                ]},
               {"location":[29.005,41.01],"in":0,"out":1}
             ]},
            {"name":"","distance":0.0,
             "maneuver":{"type":"arrive","location":[29.01,41.01]},
             "intersections":[{"location":[29.01,41.01],"in":0}]}
          ]}]}]}
    """.trimIndent()

    @Test
    fun lanesAttachedToManeuverStep() {
        val r = RouteParser.parseOsrm(osrm)!!
        assertEquals(3, r.steps.size)
        // Kalkış adımının kendi manevra kavşağında şerit yok; ara kavşağın şeritleri buraya ait değil.
        assertTrue(r.steps[0].lanes.isEmpty())
        val turn = r.steps[1]
        assertEquals(Maneuver.RIGHT, turn.maneuver)
        assertEquals(4, turn.lanes.size)
        assertEquals(listOf(false, false, true, true), turn.lanes.map { it.valid })
        assertEquals(listOf("straight", "right"), turn.lanes[2].indications)
        assertEquals(listOf("left"), turn.lanes[0].indications)
        assertTrue(r.steps[2].lanes.isEmpty())
    }

    @Test
    fun missingOrEmptyIndicationsBecomeNone() {
        val lanes = RouteParser.parseLanes(org.json.JSONArray("""[{"indications":[],"valid":true},{"valid":false}]"""))
        assertEquals(listOf(Lane(listOf("none"), true), Lane(listOf("none"), false)), lanes)
        assertTrue(RouteParser.parseLanes(null).isEmpty())
        assertTrue(RouteParser.parseLanes(org.json.JSONArray("[]")).isEmpty())
    }

    @Test
    fun routeStepDefaultHasNoLanes() {
        assertTrue(RouteStep(Maneuver.LEFT, null, "X", 10.0, 41.0, 29.0).lanes.isEmpty())
    }
}

class LaneAdviceTest {
    private val tr = VoiceAnnouncer(turkish = true)
    private fun lanes(vararg v: Boolean) = v.map { Lane(listOf("straight"), it) }

    @Test fun noLanesOrAllValidOrNoneValid_isNull() {
        assertNull(tr.laneAdvice(emptyList()))
        assertNull(tr.laneAdvice(lanes(true)))
        assertNull(tr.laneAdvice(lanes(true, true, true)))
        assertNull(tr.laneAdvice(lanes(false, false)))
    }

    @Test fun rightSide() {
        assertEquals("Sağdaki iki şeridi kullanın", tr.laneAdvice(lanes(false, false, true, true)))
        assertEquals("Sağdaki şeridi kullanın", tr.laneAdvice(lanes(false, false, true)))
    }

    @Test fun leftSide() {
        assertEquals("Soldaki şeridi kullanın", tr.laneAdvice(lanes(true, false, false)))
        assertEquals("Soldaki üç şeridi kullanın", tr.laneAdvice(lanes(true, true, true, false)))
    }

    @Test fun middle() {
        assertEquals("Ortadaki şeritleri kullanın", tr.laneAdvice(lanes(false, true, true, false)))
        assertEquals("Ortadaki şeridi kullanın", tr.laneAdvice(lanes(false, true, false)))
    }

    @Test fun nonContiguousGroups() {
        assertEquals("Sol üç şeritten birini kullanın", tr.laneAdvice(lanes(true, false, true, false)))
        assertEquals("Sağ üç şeritten birini kullanın", tr.laneAdvice(lanes(false, true, false, true)))
        assertEquals("İşaretli şeritlerden birini kullanın", tr.laneAdvice(lanes(true, false, true)))
    }

    @Test fun english() {
        val en = VoiceAnnouncer(turkish = false)
        assertEquals("Use the 2 right lanes", en.laneAdvice(lanes(false, true, true)))
    }

    @Test fun spokenOncePerStepInsideBand() {
        val a = VoiceAnnouncer(turkish = true)
        val l = lanes(true, false)
        assertNull(a.laneAdviceFor(1, 700, l)) // bant dışı
        assertEquals("Soldaki şeridi kullanın", a.laneAdviceFor(1, 590, l))
        assertNull(a.laneAdviceFor(1, 300, l)) // aynı adımda tekrar yok
        assertEquals("Soldaki şeridi kullanın", a.laneAdviceFor(2, 500, l))
        assertNull(a.laneAdviceFor(3, 40, l)) // "şimdi" bandında söylenmez
        a.reset()
        assertEquals("Soldaki şeridi kullanın", a.laneAdviceFor(1, 590, l))
    }

    @Test fun phraseForUnaffected() {
        val a = VoiceAnnouncer(turkish = true)
        assertTrue(a.phraseFor(1, HudInstruction(Maneuver.RIGHT, 500, "X", null))!!.startsWith("500 metre sonra"))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LiveLanesTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun gps(lat: Double) = GpsSample(lat, 29.0, 0f, 0f, 5f, 0L, 0L, false)

    @Test fun lanesOnlyWithin800m() {
        val turnLanes = listOf(Lane(listOf("left"), false), Lane(listOf("right"), true))
        val c = NavigationController()
        c.route = RouteResult(
            2200.0, 200.0, listOf(41.0 to 29.0, 41.01 to 29.0, 41.02 to 29.0),
            listOf(
                RouteStep(Maneuver.STRAIGHT, null, "A", 1100.0, 41.0, 29.0),
                RouteStep(Maneuver.RIGHT, null, "B", 1100.0, 41.01, 29.0, turnLanes),
                RouteStep(Maneuver.ARRIVE, null, "C", 0.0, 41.02, 29.0),
            ),
        )
        c.stepIndex = 1
        c.onGps(gps(41.0)) // ~1112 m
        assertTrue(c.liveLanes.isEmpty())
        c.onGps(gps(41.005)) // ~556 m
        assertEquals(turnLanes, c.liveLanes)
        c.clear()
        assertTrue(c.liveLanes.isEmpty())
    }
}
