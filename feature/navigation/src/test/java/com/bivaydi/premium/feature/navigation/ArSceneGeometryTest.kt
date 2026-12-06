package com.bivaydi.premium.feature.navigation

import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos

class ArSceneGeometryTest {
    private val g = ArSceneGeometry

    @Test
    fun rightTurnArrow_cornersAtManeuverPoint_andExitsRight() {
        val m = LocalPoint(0.0, 50.0)
        val line = g.turnArrowCenterline(m, 0.0, 90.0, approachLen = 16.0, exitLen = 14.0, radiusM = 6.0)
        assertEquals(0.0, line.first().right, 1e-6)
        assertEquals(34.0, line.first().forward, 1e-6)
        // Yay (6,50)'de biter, çıkış kolu 14 m sağa
        assertEquals(20.0, line.last().right, 0.01)
        assertEquals(50.0, line.last().forward, 0.01)
        assertTrue(line.any { abs(it.right - 6.0) < 0.01 && abs(it.forward - 50.0) < 0.01 })
        // Köşe yayı manevra noktasına yakın geçer (≤ R·(√2−1) ≈ 2,5 m)
        val closest = line.minOf { kotlin.math.hypot(it.right - m.right, it.forward - m.forward) }
        assertTrue(closest < 2.6)
    }

    @Test
    fun leftTurnArrow_isMirror() {
        val r = g.turnArrowCenterline(LocalPoint(0.0, 50.0), 0.0, 90.0)
        val l = g.turnArrowCenterline(LocalPoint(0.0, 50.0), 0.0, -90.0)
        assertEquals(r.size, l.size)
        r.zip(l).forEach { (a, b) ->
            assertEquals(a.right, -b.right, 1e-6)
            assertEquals(a.forward, b.forward, 1e-6)
        }
    }

    @Test
    fun uTurn_endsBackwardOnTheLeft() {
        val m = LocalPoint(0.0, 40.0)
        val line = g.turnArrowCenterline(m, 0.0, -180.0)
        assertTrue(line.last().forward < m.forward)
        assertTrue(line.last().right < -6.0)
    }

    @Test
    fun straightArrow_continuesPastManeuver() {
        val line = g.turnArrowCenterline(LocalPoint(0.0, 50.0), 0.0, 0.0)
        assertEquals(64.0, line.last().forward, 0.01)
        assertTrue(line.all { abs(it.right) < 1e-9 })
    }

    @Test
    fun syntheticScene_putsManeuverStraightAhead() {
        val s = g.build(HudInstruction(Maneuver.RIGHT, 120, "X"), emptyList(), null, 0, null, null, null, null, null)!!
        assertFalse(s.realGeometry)
        assertEquals(LocalPoint(0.0, 120.0), s.maneuverPoint)
        assertEquals(90.0, s.turnDeltaDeg, 0.0)
        assertTrue(s.approach.last().forward >= 119.9)
    }

    private val lat0 = 41.0
    private val lon0 = 29.0
    private val mLat = 111_320.0
    private val mLon = 111_320.0 * cos(Math.toRadians(lat0))

    /** Kuzeye 300 m, sonra doğuya (sign=+1) ya da batıya (−1) 200 m; 10 m aralık. */
    private fun lRoute(sign: Int): List<Pair<Double, Double>> =
        (0..30).map { (lat0 + it * 10 / mLat) to lon0 } +
            (1..20).map { (lat0 + 300 / mLat) to (lon0 + sign * it * 10 / mLon) }

    @Test
    fun realScene_projectsManeuverAndTurnAngle_right() {
        val coords = lRoute(+1)
        val carLat = lat0 + 200 / mLat
        val s = g.build(
            HudInstruction(Maneuver.RIGHT, 100, "Y"), emptyList(), coords, 20,
            lat0 + 300 / mLat, lon0, carLat, lon0, 0.0,
        )!!
        assertTrue(s.realGeometry)
        assertEquals(100.0, s.maneuverPoint.forward, 0.5)
        assertEquals(0.0, s.maneuverPoint.right, 0.5)
        assertEquals(90.0, s.turnDeltaDeg, 3.0)
        assertEquals(0.0, s.approachRad, 0.02)
        assertTrue(s.approach.size > 5)
        assertTrue(s.approach.last().forward in 95.0..106.0)
    }

    @Test
    fun realScene_leftTurn_andHeadingOffset() {
        val coords = lRoute(-1)
        val carLat = lat0 + 200 / mLat
        // Araç yönü 10° sapık (GPS yönü): manevra noktası biraz solda görünür, açı yine ≈ −90
        val s = g.build(
            HudInstruction(Maneuver.LEFT, 100, "Z"), emptyList(), coords, 20,
            lat0 + 300 / mLat, lon0, carLat, lon0, 10.0,
        )!!
        assertTrue(s.realGeometry)
        assertTrue(s.maneuverPoint.right < -10.0)
        assertEquals(-90.0, s.turnDeltaDeg, 3.0)
    }

    @Test
    fun sanitizeDelta_rejectsContradictingGeometry() {
        assertEquals(90.0, g.sanitizeDelta(-80.0, Maneuver.RIGHT), 0.0)
        assertEquals(90.0, g.sanitizeDelta(5.0, Maneuver.RIGHT), 0.0)
        assertEquals(70.0, g.sanitizeDelta(70.0, Maneuver.RIGHT), 0.0)
        assertEquals(-180.0, g.sanitizeDelta(30.0, Maneuver.UTURN), 0.0)
        assertEquals(-100.0, g.sanitizeDelta(260.0, Maneuver.LEFT), 1e-9)
    }

    @Test
    fun roundabout_exitAngles() {
        assertEquals(90.0, g.roundaboutExitThetaDeg(1, null), 0.0)
        assertEquals(0.0, g.roundaboutExitThetaDeg(2, null), 0.0)
        assertEquals(-90.0, g.roundaboutExitThetaDeg(3, null), 0.0)
        assertEquals(45.0, g.roundaboutExitThetaDeg(2, 45.0), 0.0)
        // U dönüşü: neredeyse tam tur
        assertTrue(g.roundaboutExitThetaDeg(4, 175.0) < -180.0)
    }

    @Test
    fun roundaboutPath_goesRightFirst_andExitsOutward() {
        val m = LocalPoint(0.0, 40.0)
        val path = g.roundaboutPath(m, 0.0, 0.0) // 2. çıkış (düz)
        val c = g.roundaboutCenter(m, 0.0)
        assertEquals(49.0, c.forward, 1e-9)
        // Girişten sonra ilk yay noktaları sağda (sağdan dolaşma)
        val firstArc = path.first { it.forward > 40.5 }
        assertTrue(firstArc.right > 0.0)
        // Çıkış kolu merkezin ötesinde, ileri
        assertTrue(path.last().forward > c.forward + 9.0 + 11.0)
        assertEquals(0.0, path.last().right, 1e-6)
    }

    @Test
    fun laneShift_side() {
        val r = listOf(Lane(listOf("straight"), false), Lane(listOf("straight"), false), Lane(listOf("right"), true))
        val l = listOf(Lane(listOf("left"), true), Lane(listOf("straight"), false))
        val all = listOf(Lane(listOf("straight"), true), Lane(listOf("straight"), true))
        val mid = listOf(Lane(listOf("left"), false), Lane(listOf("straight"), true), Lane(listOf("right"), false))
        assertEquals(1, g.laneShiftSide(r))
        assertEquals(-1, g.laneShiftSide(l))
        assertEquals(0, g.laneShiftSide(all))
        assertEquals(0, g.laneShiftSide(mid))
        assertEquals(0, g.laneShiftSide(emptyList()))
        val p = g.laneShiftPath(1)
        assertEquals(0.0, p.first().right, 1e-9)
        assertEquals(3.3, p.last().right, 1e-9)
    }

    @Test
    fun clipNear_interpolatesCrossing() {
        val pts = listOf(LocalPoint(0.0, 0.0), LocalPoint(1.0, 4.0), LocalPoint(1.0, 10.0))
        val c = g.clipNear(pts, 2.0)
        assertEquals(2.0, c.first().forward, 1e-9)
        assertEquals(0.5, c.first().right, 1e-9)
        assertEquals(3, c.size)
    }

    @Test
    fun arrowPolygon_hasBodyAndHead() {
        val center = listOf(LocalPoint(0.0, 10.0), LocalPoint(0.0, 20.0), LocalPoint(0.0, 30.0))
        val poly = g.arrowPolygon(center, 2.0)
        assertEquals(center.size * 2 + 3, poly.size)
        val tip = poly[center.size + 1]
        assertEquals(30.0 + 2.6, tip.forward, 1e-9)
        assertEquals(-1.0, poly.first().right, 1e-9)
    }

    @Test
    fun arrowWidth_growsFar_andIsBounded() {
        assertEquals(2.2, g.arrowWidthM(10.0), 1e-9)
        assertEquals(3.4, g.arrowWidthM(500.0), 1e-9)
        assertTrue(g.arrowWidthM(150.0) > g.arrowWidthM(60.0))
    }

    @Test
    fun projection_matchesArProjector_andGrowsWhenNear() {
        val cam = ArCamera(horizonFraction = 0.45)
        val a = g.project(LocalPoint(1.5, 30.0), 1920f, 1080f, cam)!!
        val b = ArProjector.project(LocalPoint(1.5, 30.0), 1920f, 1080f, cam)!!
        assertEquals(b.x, a.x, 0.01f)
        assertEquals(b.y, a.y, 0.01f)
        // Aynı 2 m genişlik: 20 m'de 100 m'dekinden 5 kat geniş görünür (ok yaklaştıkça büyür)
        fun widthAt(z: Double) = g.project(LocalPoint(1.0, z), 1920f, 1080f, cam)!!.x - g.project(LocalPoint(-1.0, z), 1920f, 1080f, cam)!!.x
        assertEquals(5.0, (widthAt(20.0) / widthAt(100.0)).toDouble(), 0.01)
        assertNotNull(g.project(LocalPoint(0.0, 0.8), 100f, 100f, cam))
    }

    @Test
    fun chevrons_flowForwardWithPhase() {
        val s0 = g.chevronStations(60.0, 8.0, 0.0)
        val s1 = g.chevronStations(60.0, 8.0, 0.5)
        assertEquals(5.0, s0.first(), 1e-9)
        assertEquals(9.0, s1.first(), 1e-9)
        assertTrue(s0.all { it < 60.0 })
        val (p, th) = g.pointAtStation(listOf(LocalPoint(0.0, 0.0), LocalPoint(0.0, 10.0), LocalPoint(10.0, 10.0)), 15.0)!!
        assertEquals(5.0, p.right, 1e-9)
        assertEquals(10.0, p.forward, 1e-9)
        assertEquals(Math.PI / 2, th, 1e-9)
    }

    @Test
    fun deadReckoning_movesAlongBearing() {
        val (la, lo) = g.predict(41.0, 29.0, 10.0, 0.0, 1.0)
        assertEquals(10.0, (la - 41.0) * 111_320.0, 0.01)
        assertEquals(29.0, lo, 1e-12)
        // en fazla 1,2 sn ileri
        val (la2, _) = g.predict(41.0, 29.0, 10.0, 0.0, 5.0)
        assertEquals(12.0, (la2 - 41.0) * 111_320.0, 0.01)
    }

    @Test
    fun pill_usesVoiceInstructionWording() {
        assertEquals("45 m • Sağa dönün", ArText.pill(HudInstruction(Maneuver.RIGHT, 44, "A")))
        assertEquals("120 m • Hafif sola dönün", ArText.pill(HudInstruction(Maneuver.SLIGHT_LEFT, 118, "")))
        assertEquals(
            "80 m • Dönel kavşaktan 2. çıkışa girin",
            ArText.pill(HudInstruction(Maneuver.ROUNDABOUT, 81, "", roundaboutExit = 2)),
        )
        assertEquals("1,2 km • Hedefinize ulaşacaksınız", ArText.pill(HudInstruction(Maneuver.ARRIVE, 1_200, "")))
    }
}
