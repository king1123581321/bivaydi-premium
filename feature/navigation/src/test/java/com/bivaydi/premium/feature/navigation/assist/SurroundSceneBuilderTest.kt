package com.bivaydi.premium.feature.navigation.assist

import com.bivaydi.premium.core.ui.scene.SceneAlertLevel
import com.bivaydi.premium.core.ui.scene.SceneObjectKind
import com.bivaydi.premium.core.ui.scene.SceneSide
import com.bivaydi.premium.core.ui.scene.SceneWeather
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.feature.navigation.assist.DriveSceneAutoSwitch.Action
import com.bivaydi.premium.feature.navigation.vision.Detection
import com.bivaydi.premium.feature.navigation.vision.LaneFit
import com.bivaydi.premium.feature.navigation.vision.NBox
import com.bivaydi.premium.feature.navigation.vision.ThermalLevel
import com.bivaydi.premium.feature.navigation.vision.VehicleClass
import com.bivaydi.premium.feature.navigation.vision.VisionResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SurroundSceneBuilderTest {
    private val step = 100L

    private fun det(cls: VehicleClass, d: Float?, cx: Float = 0.5f, score: Float = 0.9f, inLane: Boolean = true) =
        Detection(cls, score, NBox(cx - 0.05f, 0.4f, cx + 0.05f, 0.5f), d, inLane)

    private fun vision(vararg d: Detection, lanes: Double? = null, conf: Float = 0.8f) = VisionResult(
        detections = d.toList(),
        leftFit = lanes?.let { LaneFit(0.0, 0.0, 0.2 + it, 0.5f, 1f, conf) },
        rightFit = lanes?.let { LaneFit(0.0, 0.0, 0.8 + it, 0.5f, 1f, conf) },
        laneConfidence = if (lanes != null) conf else 0f,
        running = true,
    )

    private fun input(t: Long, speed: Float, v: VisionResult, signal: TurnSignal = TurnSignal.NONE, age: Long? = 50L, wx: Int? = null, demo: Boolean = false) =
        SceneInput(t, speed, signal, v, age, weatherCode = wx, isDemo = demo)

    @Test fun noCameraShowsOnlyRoadAndSpeed() {
        val b = SurroundSceneBuilder()
        val s = b.build(input(0, 50f, VisionResult.EMPTY, age = null))
        assertFalse(s.visionActive)
        assertFalse(s.isDemo)
        assertTrue(s.objects.isEmpty())
        assertNull(s.laneOffsetFraction)
        assertEquals(50f, s.speedKmh, 0f)
    }

    @Test fun staleResultIsIgnored() {
        val b = SurroundSceneBuilder()
        val s = b.build(input(0, 50f, vision(det(VehicleClass.CAR, 20f)), age = 5_000L))
        assertFalse(s.visionActive)
        assertTrue(s.objects.isEmpty())
    }

    @Test fun demoOnlyWhenDemoAndLabelled() {
        val b = SurroundSceneBuilder()
        val s = b.build(input(0, 40f, VisionResult.EMPTY, age = null, demo = true))
        assertTrue(s.isDemo)
        assertTrue(s.objects.isNotEmpty())
        // Gerçek veride kamera yokken asla sahte nesne yok.
        assertTrue(b.build(input(0, 40f, VisionResult.EMPTY, age = null, demo = false)).objects.isEmpty())
    }

    @Test fun mapsClassesAndDropsLowConfidenceAndUnknownDistance() {
        val b = SurroundSceneBuilder()
        val objs = b.toObjects(
            listOf(
                det(VehicleClass.CAR, 20f),
                det(VehicleClass.TRUCK, 30f, cx = 0.8f, inLane = false),
                det(VehicleClass.BUS, 40f, cx = 0.2f, inLane = false),
                det(VehicleClass.MOTORCYCLE, 15f, cx = 0.3f, inLane = false),
                det(VehicleClass.PERSON, 10f, cx = 0.9f, inLane = false),
                det(VehicleClass.BICYCLE, 12f, cx = 0.1f, inLane = false),
                det(VehicleClass.CAR, 25f, score = 0.3f), // düşük güven
                det(VehicleClass.CAR, null), // mesafe yok
                det(VehicleClass.CAR, 500f), // makul değil
            ),
        )
        assertEquals(6, objs.size)
        assertEquals(listOf(10f, 12f, 15f, 20f, 30f, 40f), objs.map { it.distanceM })
        assertEquals(SceneObjectKind.PEDESTRIAN, objs[0].kind)
        assertEquals(SceneObjectKind.BICYCLE, objs[1].kind)
        assertEquals(SceneObjectKind.MOTORCYCLE, objs[2].kind)
        assertEquals(SceneObjectKind.CAR, objs[3].kind)
        assertEquals(SceneObjectKind.HEAVY, objs[4].kind)
        assertEquals(SceneObjectKind.HEAVY, objs[5].kind)
        // Yanal işaret: sağdaki tır +, soldaki otobüs −.
        assertTrue(objs[4].lateralM > 0f)
        assertTrue(objs[5].lateralM < 0f)
        assertTrue(objs[3].inOurLane)
    }

    @Test fun leadCautionThenWarningAfterSustainAndHold() {
        val b = SurroundSceneBuilder()
        // 72 km/s = 20 m/sn; 25 m → 1.25 sn (dikkat).
        var t = 0L
        var s = b.build(input(t, 72f, vision(det(VehicleClass.CAR, 25f))))
        assertEquals(SceneAlertLevel.NONE, s.leadAlert) // süre dolmadı
        while (t < 800) { t += step; s = b.build(input(t, 72f, vision(det(VehicleClass.CAR, 25f)))) }
        assertEquals(SceneAlertLevel.CAUTION, s.leadAlert)
        assertTrue(s.objects.first().highlighted)
        // 15 m → 0.75 sn (uyarı).
        val start = t
        while (t < start + 800) { t += step; s = b.build(input(t, 72f, vision(det(VehicleClass.CAR, 15f)))) }
        assertEquals(SceneAlertLevel.WARNING, s.leadAlert)
        // Koşul kalkınca kısa süre tutulur, sonra söner.
        t += step
        s = b.build(input(t, 72f, vision(det(VehicleClass.CAR, 60f))))
        assertEquals(SceneAlertLevel.WARNING, s.leadAlert)
        t += 1_500
        s = b.build(input(t, 72f, vision(det(VehicleClass.CAR, 60f))))
        assertEquals(SceneAlertLevel.NONE, s.leadAlert)
    }

    @Test fun leadSilentAtLowSpeedOrWhenDisabled() {
        val b = SurroundSceneBuilder()
        var s = b.build(input(0, 20f, vision(det(VehicleClass.CAR, 5f))))
        for (t in 1..20) s = b.build(input(t * step, 20f, vision(det(VehicleClass.CAR, 5f))))
        assertEquals(SceneAlertLevel.NONE, s.leadAlert)
        val off = SceneToggles(lead = false)
        for (t in 1..20) s = b.build(input(10_000 + t * step, 90f, vision(det(VehicleClass.CAR, 5f))), off)
        assertEquals(SceneAlertLevel.NONE, s.leadAlert)
    }

    @Test fun pedestrianNeedsTwoFramesAndConfidence() {
        val b = SurroundSceneBuilder()
        val weak = vision(det(VehicleClass.PERSON, 12f, score = 0.52f, inLane = true))
        var s = b.build(input(0, 30f, weak))
        s = b.build(input(step, 30f, weak))
        assertFalse("düşük güvende sus", s.pedestrianAlert)
        val strong = vision(det(VehicleClass.PERSON, 12f, score = 0.8f, inLane = true))
        s = b.build(input(2 * step, 30f, strong))
        assertFalse(s.pedestrianAlert)
        s = b.build(input(3 * step, 30f, strong))
        assertTrue(s.pedestrianAlert)
        assertTrue(s.objects.single().highlighted)
        // Kapalıysa asla.
        val b2 = SurroundSceneBuilder()
        b2.build(input(0, 30f, strong), SceneToggles(pedestrian = false))
        assertFalse(b2.build(input(step, 30f, strong), SceneToggles(pedestrian = false)).pedestrianAlert)
    }

    @Test fun farOrSidePedestrianIgnored() {
        val b = SurroundSceneBuilder()
        val far = vision(det(VehicleClass.PERSON, 40f, inLane = true))
        b.build(input(0, 30f, far))
        assertFalse(b.build(input(step, 30f, far)).pedestrianAlert)
        val side = vision(det(VehicleClass.PERSON, 10f, cx = 0.95f, inLane = false))
        b.build(input(2 * step, 30f, side))
        assertFalse(b.build(input(3 * step, 30f, side)).pedestrianAlert)
    }

    @Test fun laneOffsetAndAlertRespectSignal() {
        val b = SurroundSceneBuilder()
        // Şeritler sağa 0.25 kaydı → araç şeridin solunda (≈ −0.42).
        var s = b.build(input(0, 80f, vision(lanes = 0.25)))
        assertTrue(s.laneOffsetFraction!! < -0.3f)
        assertNull(s.laneAlert)
        for (i in 1..5) s = b.build(input(i * step, 80f, vision(lanes = 0.25)))
        assertEquals(SceneSide.LEFT, s.laneAlert)
        // Sol sinyal verilince susar.
        val b2 = SurroundSceneBuilder()
        for (i in 0..5) s = b2.build(input(i * step, 80f, vision(lanes = 0.25), signal = TurnSignal.LEFT))
        assertNull(s.laneAlert)
        // Varsayılan anahtar kapalıysa yok.
        val b3 = SurroundSceneBuilder()
        for (i in 0..5) s = b3.build(input(i * step, 80f, vision(lanes = 0.25)), SceneToggles(lane = false))
        assertNull(s.laneAlert)
        assertTrue(s.laneDetected)
    }

    @Test fun lowLaneConfidenceMeansNoLanePosition() {
        val b = SurroundSceneBuilder()
        val s = b.build(input(0, 80f, vision(lanes = 0.0, conf = 0.2f)))
        assertNull(s.laneOffsetFraction)
    }

    @Test fun blindSpotOnlyWithDataAndToggle() {
        val b = SurroundSceneBuilder()
        val base = input(0, 50f, vision())
        assertNull(b.build(base).blindSpotLeft)
        assertEquals(true, b.build(base.copy(blindSpotLeft = true)).blindSpotLeft)
        assertNull(b.build(base.copy(blindSpotLeft = true), SceneToggles(blindSpot = false)).blindSpotLeft)
    }

    @Test fun weatherFromCodeAndToggle() {
        val b = SurroundSceneBuilder()
        assertEquals(SceneWeather.RAIN, b.build(input(0, 50f, vision(), wx = 61)).weather)
        assertEquals(SceneWeather.SNOW, b.build(input(0, 50f, VisionResult.EMPTY, age = null, wx = 75)).weather)
        assertEquals(SceneWeather.CLEAR, b.build(input(0, 50f, vision(), wx = 61), SceneToggles(weather = false)).weather)
    }

    @Test fun sceneFpsFollowsThermalAndNeverAbove30() {
        ThermalLevel.entries.forEach { assertTrue(SceneFps.forThermal(it) <= 30) }
        assertEquals(30, SceneFps.forThermal(ThermalLevel.NONE))
        assertEquals(15, SceneFps.forThermal(ThermalLevel.MODERATE))
        assertEquals(0, SceneFps.forThermal(ThermalLevel.CRITICAL))
    }

    @Test fun autoSwitchOnlyOnTrustedTransitions() {
        assertEquals(Action.NONE, DriveSceneAutoSwitch.decide(false, true, Gear.P, Gear.D, false)) // varsayılan kapalı
        assertEquals(Action.NONE, DriveSceneAutoSwitch.decide(true, false, Gear.P, Gear.D, false)) // demo vites
        assertEquals(Action.OPEN, DriveSceneAutoSwitch.decide(true, true, Gear.P, Gear.D, false))
        assertEquals(Action.NONE, DriveSceneAutoSwitch.decide(true, true, Gear.D, Gear.D, false)) // kullanıcı çıktı
        assertEquals(Action.CLOSE, DriveSceneAutoSwitch.decide(true, true, Gear.D, Gear.P, true))
        assertEquals(Action.NONE, DriveSceneAutoSwitch.decide(true, true, Gear.D, Gear.UNKNOWN, true))
        assertEquals(Action.NONE, DriveSceneAutoSwitch.decide(true, true, Gear.D, Gear.R, false))
    }
}
