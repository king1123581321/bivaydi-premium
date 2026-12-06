package com.bivaydi.premium.feature.navigation

import com.bivaydi.premium.core.vehicle.hud.Maneuver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArDemoTest {

    private fun coordinatorView(f: ArDemoFrame, c: ArNavigationCoordinator = ArNavigationCoordinator()) =
        c.update(ArInput(0, f.maneuverKey, f.instruction.distanceMeters.toDouble(), f.speedMps, CameraFeed.LIVE)).view

    @Test
    fun hold120_isArAndRightTurn() {
        val f = ArDemoScenario(holdDistanceM = 120.0).frameAt(0)
        assertEquals(Maneuver.RIGHT, f.instruction.maneuver)
        assertEquals(120.0, f.instruction.distanceMeters.toDouble(), 1.0)
        assertTrue(f.speedMps > 10.0)
        assertEquals(ArView.AR, coordinatorView(f))
        assertEquals(1, ArSceneGeometry.laneShiftSide(f.lanes))
    }

    @Test
    fun hold400_isMap() {
        val f = ArDemoScenario(holdDistanceM = 400.0).frameAt(10_000)
        assertEquals(400.0, f.instruction.distanceMeters.toDouble(), 1.0)
        assertEquals(ArView.MAP, coordinatorView(f))
    }

    @Test
    fun scene_onDemoRoute_projectsTurnAhead() {
        val f = ArDemoScenario(holdDistanceM = 120.0).frameAt(0)
        val s = ArSceneGeometry.build(
            f.instruction, f.lanes, f.route, f.nearestIndex, f.stepLat, f.stepLon,
            f.gps.latitude, f.gps.longitude, f.gps.bearing.toDouble(),
        )!!
        assertTrue(s.realGeometry)
        assertEquals(120.0, s.maneuverPoint.forward, 1.0)
        assertEquals(0.0, s.maneuverPoint.right, 0.5)
        assertEquals(90.0, s.turnDeltaDeg, 3.0)
    }

    @Test
    fun fullLoop_mapThenArThenMap() {
        val demo = ArDemoScenario()
        val c = ArNavigationCoordinator()
        val views = mutableListOf<ArView>()
        var firstArDistance: Int? = null
        var t = 0L
        while (t < 90_000L) {
            val f = demo.frameAt(t)
            val d = c.update(ArInput(t, f.maneuverKey, f.instruction.distanceMeters.toDouble(), f.speedMps, CameraFeed.LIVE))
            if (views.lastOrNull() != d.view) {
                views += d.view
                if (d.view == ArView.AR && firstArDistance == null) firstArDistance = f.instruction.distanceMeters
            }
            if (f.travelledM >= demo.totalM) break
            t += 100
        }
        assertEquals(ArView.MAP, views[0])
        assertEquals(ArView.AR, views[1])
        // 50 km/s ≈ 13,9 m/sn → ETA 12 sn ≈ 167 m'de açılır
        assertTrue("açılış ${firstArDistance}", firstArDistance!! in 150..170)
        // dönüşten sonra haritaya döner
        assertTrue(views.size >= 3)
        assertEquals(ArView.MAP, views[2])
    }

    @Test
    fun lookback_keepsTurnArrowAfterStepAdvance_untilPassed() {
        val demo = ArDemoScenario()
        fun sceneAt(s: Double): ArScene {
            val f = demo.frameAt(((s / demo.speedMps) * 1000).toLong())
            return ArSceneGeometry.buildWithLookback(
                f.instruction, f.lanes, f.route, f.nearestIndex, f.stepLat, f.stepLon,
                f.gps.latitude, f.gps.longitude, 0.0, f.previousStep,
            )!!
        }
        // Dönüşe 20 m: denetleyici kuralıyla adım ARRIVE'a geçti ama ok hâlâ SAĞA dönüşü gösterir
        val near = sceneAt(demo.approachM - 20.0)
        assertEquals(Maneuver.RIGHT, near.maneuver)
        assertEquals(20.0, near.distanceM, 1.5)
        // 60 m önce: normal (henüz ilk adım)
        assertEquals(Maneuver.RIGHT, sceneAt(demo.approachM - 60.0).maneuver)
        // Dönüş noktası geçildi (yönü kuzeyde tutsak bile önceki nokta artık arkada/yanda) → sıradaki manevra
        val passed = demo.frameAt((((demo.approachM + 30.0) / demo.speedMps) * 1000).toLong())
        val sc = ArSceneGeometry.buildWithLookback(
            passed.instruction, passed.lanes, passed.route, passed.nearestIndex, passed.stepLat, passed.stepLon,
            passed.gps.latitude, passed.gps.longitude, 90.0, passed.previousStep,
        )!!
        assertEquals(Maneuver.ARRIVE, sc.maneuver)
    }

    @Test
    fun route_isStraightThenEast() {
        val d = ArDemoScenario()
        assertEquals(d.originLat, d.route.first().first, 1e-12)
        assertTrue(d.route.any { it.first == d.turnLat && it.second == d.turnLon })
        assertEquals(d.endLon, d.route.last().second, 1e-12)
        // Senaryo sonu (hedefte bekleme): ARRIVE, hız 0
        val end = d.frameAt(((d.totalM / d.speedMps) * 1000).toLong() + 500)
        assertEquals(Maneuver.ARRIVE, end.instruction.maneuver)
        assertEquals(0.0, end.speedMps, 0.0)
    }
}
