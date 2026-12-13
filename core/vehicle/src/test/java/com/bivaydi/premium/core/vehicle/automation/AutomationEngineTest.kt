package com.bivaydi.premium.core.vehicle.automation

import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.VehicleSnapshot
import com.bivaydi.premium.core.vehicle.model.VehicleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationEngineTest {
    private val home = 41.0 to 28.0
    private fun engine() = AutomationEngine { ref -> if (ref == PlaceSpec.HOME) home else null }

    private var t = 1_000_000L
    private fun sig(
        soc: Double? = null, speed: Double? = null, gear: Gear? = null, minute: Int = 600, day: Int = 1, epochDay: Long = 100,
        lat: Double? = null, lon: Double? = null, acc: Float = 10f, temp: Double? = null, decel: Double? = null,
    ): AutomationSignals {
        t += 1_000
        val v = buildMap {
            soc?.let { put(Signal.SOC_PCT, it) }; speed?.let { put(Signal.SPEED_KMH, it) }
            temp?.let { put(Signal.OUTSIDE_TEMP_C, it) }; decel?.let { put(Signal.DECEL_MS2, it) }
        }
        return AutomationSignals(t, epochDay, day, minute, v, gear, lat, lon, acc)
    }

    private fun flow(vararg tr: Trigger, cond: List<Condition> = emptyList(), cd: Int = 1, enabled: Boolean = true) =
        AutomationFlow("f", "Akış", enabled, cd, tr.toList(), cond, listOf(Action.Notify("x")))

    @Test fun batteryFiresOnceOnCrossingNotAtBaseline() {
        val e = engine(); val f = listOf(flow(Trigger.Battery(80)))
        assertTrue(e.onSignals(f, sig(soc = 79.0)).fires.isEmpty())   // taban
        assertEquals(1, e.onSignals(f, sig(soc = 80.0)).fires.size)
        assertTrue(e.onSignals(f, sig(soc = 81.0)).fires.isEmpty())
        assertTrue(e.onSignals(f, sig(soc = 79.5)).fires.isEmpty())   // histerezis içinde
        assertTrue(e.onSignals(f, sig(soc = 80.0)).fires.isEmpty())   // kurulmadı
        assertTrue(e.onSignals(f, sig(soc = 78.0)).fires.isEmpty())
        assertEquals(1, e.onSignals(f, sig(soc = 80.0)).fires.size)
    }

    @Test fun alreadyAboveAtStartDoesNotFire() {
        val e = engine(); val f = listOf(flow(Trigger.Battery(80)))
        assertTrue(e.onSignals(f, sig(soc = 85.0)).fires.isEmpty())
        assertTrue(e.onSignals(f, sig(soc = 86.0)).fires.isEmpty())
    }

    @Test fun missingSocNeverFires() {
        val e = engine(); val f = listOf(flow(Trigger.Battery(80)))
        repeat(5) { assertTrue(e.onSignals(f, sig(soc = null)).fires.isEmpty()) }
    }

    @Test fun demoVehicleStateHasNoBatteryOrGear() {
        val snap = VehicleSnapshot(DataSourceKind.MOCK, 50f, Gear.P, 80f, 95f, null, null, 10f, 300f, null, TurnSignal.NONE, 0L)
        val s = AutomationSignals.fromVehicle(VehicleState(snap, null, null), 0, 0, 1, 0)
        assertNull(s.values[Signal.SOC_PCT]); assertNull(s.values[Signal.RANGE_KM]); assertNull(s.gear)
        assertNull(s.values[Signal.SPEED_KMH])  // demo OEM hızı doğrulanmamış
        val real = AutomationSignals.fromVehicle(VehicleState(snap.copy(source = DataSourceKind.OVERDRIVE), null, null), 0, 0, 1, 0)
        assertEquals(80.0, real.values[Signal.SOC_PCT]!!, 0.0); assertEquals(Gear.P, real.gear)
    }

    @Test fun speedThresholdDownAndCooldown() {
        val e = engine(); val f = listOf(flow(Trigger.Threshold(Signal.SPEED_KMH, 30.0, Direction.DOWN), cd = 60))
        e.onSignals(f, sig(speed = 50.0))
        assertEquals(1, e.onSignals(f, sig(speed = 29.0)).fires.size)
        e.onSignals(f, sig(speed = 40.0))
        val r = e.onSignals(f, sig(speed = 20.0))  // 60 sn dolmadı
        assertTrue(r.fires.isEmpty()); assertEquals(1, r.skips.size)
    }

    @Test fun gearToParkNeedsKnownPreviousGear() {
        val e = engine(); val f = listOf(flow(Trigger.GearChange(Gear.P)))
        assertTrue(e.onSignals(f, sig(gear = Gear.P)).fires.isEmpty())
        assertTrue(e.onSignals(f, sig(gear = null)).fires.isEmpty())
        assertTrue(e.onSignals(f, sig(gear = Gear.P)).fires.isEmpty())   // önceki bilinmiyor
        e.onSignals(f, sig(gear = Gear.D))
        assertEquals(1, e.onSignals(f, sig(gear = Gear.P)).fires.size)
    }

    @Test fun geofenceEnterExitWithHysteresisAndAccuracy() {
        val e = engine()
        val enter = AutomationFlow("in", "Gir", true, 1, listOf(Trigger.Geofence(PlaceSpec(PlaceSpec.HOME, radiusM = 100), true)), emptyList(), listOf(Action.Notify("x")))
        val exit = AutomationFlow("out", "Çık", true, 1, listOf(Trigger.Geofence(PlaceSpec(PlaceSpec.HOME, radiusM = 100), false)), emptyList(), listOf(Action.Notify("x")))
        val f = listOf(enter, exit)
        val far = home.first + 0.01   // ~1.1 km
        val edge = home.first + 0.0011 // ~122 m: ara bölge (100 < d ≤ 130)
        assertTrue(e.onSignals(f, sig(lat = far, lon = home.second)).fires.isEmpty())
        assertTrue(e.onSignals(f, sig(lat = home.first, lon = home.second, acc = 200f)).fires.isEmpty())  // kötü doğruluk
        assertEquals(listOf("in"), e.onSignals(f, sig(lat = home.first, lon = home.second)).fires.map { it.flow.id })
        assertTrue(e.onSignals(f, sig(lat = edge, lon = home.second)).fires.isEmpty())
        assertTrue(e.onSignals(f, sig(lat = home.first, lon = home.second)).fires.isEmpty())
        assertEquals(listOf("out"), e.onSignals(f, sig(lat = far, lon = home.second)).fires.map { it.flow.id })
    }

    @Test fun unknownSavedPlaceNeverFires() {
        val e = engine(); val f = listOf(flow(Trigger.Geofence(PlaceSpec(PlaceSpec.WORK), true)))
        e.onSignals(f, sig(lat = 1.0, lon = 1.0)); assertTrue(e.onSignals(f, sig(lat = 0.0, lon = 0.0)).fires.isEmpty())
    }

    @Test fun timeTriggerOncePerDayWithCatchUpAndDays() {
        val e = engine(); val f = listOf(flow(Trigger.Time(8 * 60, setOf(1, 2, 3, 4, 5))))
        e.onSignals(f, sig(minute = 479))
        assertEquals(1, e.onSignals(f, sig(minute = 480)).fires.size)
        assertTrue(e.onSignals(f, sig(minute = 480)).fires.isEmpty())
        assertTrue(e.onSignals(f, sig(minute = 481)).fires.isEmpty())
        // Ertesi gün uyku sonrası 08:04'te uyanınca (≤10 dk gecikme) yakalanır.
        e.onSignals(f, sig(minute = 470, epochDay = 101, day = 2))
        assertEquals(1, e.onSignals(f, sig(minute = 484, epochDay = 101, day = 2)).fires.size)
        // Cumartesi çalışmaz.
        e.onSignals(f, sig(minute = 479, epochDay = 105, day = 6))
        assertTrue(e.onSignals(f, sig(minute = 480, epochDay = 105, day = 6)).fires.isEmpty())
        // 30 dk gecikme: kaçırılır (eski bildirim yağmuru yok).
        e.onSignals(f, sig(minute = 470, epochDay = 107, day = 1))
        assertTrue(e.onSignals(f, sig(minute = 510, epochDay = 107, day = 1)).fires.isEmpty())
    }

    @Test fun startupLateDoesNotFireTime() {
        val e = engine(); val f = listOf(flow(Trigger.Time(8 * 60)))
        assertTrue(e.onSignals(f, sig(minute = 485)).fires.isEmpty())
    }

    @Test fun conditionsAllMustHold() {
        val e = engine()
        val f = listOf(flow(Trigger.Threshold(Signal.DECEL_MS2, 4.5), cond = listOf(Condition.GearIn(setOf(Gear.D)), Condition.Range(Signal.SPEED_KMH, min = 20.0))))
        e.onSignals(f, sig(decel = 0.0, gear = Gear.D, speed = 50.0))
        val r = e.onSignals(f, sig(decel = 6.0, gear = Gear.D, speed = 10.0))
        assertTrue(r.fires.isEmpty()); assertTrue(r.skips.single().reason.contains("Hız"))
        e.onSignals(f, sig(decel = 0.0, gear = Gear.D, speed = 50.0))
        assertEquals(1, e.onSignals(f, sig(decel = 6.0, gear = Gear.D, speed = 45.0)).fires.size)
    }

    @Test fun conditionWithUnverifiedDataFails() {
        val e = engine()
        val f = flow(Trigger.Button, cond = listOf(Condition.Range(Signal.SOC_PCT, max = 50.0)))
        val r = e.onEvent(listOf(f), AutomationEvent.ButtonPress("f"), sig(soc = null), t)
        assertTrue(r.fires.isEmpty()); assertTrue(r.skips.single().reason.contains("doğrulanmamış"))
    }

    @Test fun buttonIgnoresLongCooldownButDebounces() {
        val e = engine(); val f = listOf(flow(Trigger.Button, cd = 3_600))
        assertEquals(1, e.onEvent(f, AutomationEvent.ButtonPress("f"), null, 10_000).fires.size)
        assertTrue(e.onEvent(f, AutomationEvent.ButtonPress("f"), null, 10_500).fires.isEmpty())
        assertEquals(1, e.onEvent(f, AutomationEvent.ButtonPress("f"), null, 12_000).fires.size)
    }

    @Test fun disabledFlowNeverRuns() {
        val e = engine(); val f = listOf(flow(Trigger.Button, Trigger.Battery(80), enabled = false))
        assertEquals("Akış pasif", e.onEvent(f, AutomationEvent.ButtonPress("f"), null, 1).skips.single().reason)
        e.onSignals(f, sig(soc = 70.0)); assertTrue(e.onSignals(f, sig(soc = 80.0)).fires.isEmpty())
    }

    @Test fun startupSourceMatching() {
        val e = engine()
        val app = AutomationFlow("a", "a", true, 1, listOf(Trigger.Startup(StartupSource.APP)), emptyList(), listOf(Action.Notify("x")))
        val veh = AutomationFlow("v", "v", true, 1, listOf(Trigger.Startup(StartupSource.VEHICLE)), emptyList(), listOf(Action.Notify("x")))
        val any = AutomationFlow("n", "n", true, 1, listOf(Trigger.Startup(StartupSource.ANY)), emptyList(), listOf(Action.Notify("x")))
        assertEquals(setOf("a", "n"), e.onEvent(listOf(app, veh, any), AutomationEvent.Startup(StartupSource.APP), null, 5_000).fires.map { it.flow.id }.toSet())
        assertEquals(setOf("v", "n"), e.onEvent(listOf(app, veh, any), AutomationEvent.Startup(StartupSource.VEHICLE), null, 10_000).fires.map { it.flow.id }.toSet())
    }

    @Test fun mediaKeyListenAndPress() {
        val e = engine()
        val f = listOf(flow(Trigger.MediaKeyPress(MediaKey.NEXT, Press.LONG)))
        assertTrue(e.listens(f, MediaKey.NEXT)); assertFalse(e.listens(f, MediaKey.PREVIOUS))
        assertTrue(e.onEvent(f, AutomationEvent.MediaKeyEvent(MediaKey.NEXT, Press.SHORT), null, 1).fires.isEmpty())
        assertEquals(1, e.onEvent(f, AutomationEvent.MediaKeyEvent(MediaKey.NEXT, Press.LONG), null, 1).fires.size)
    }

    @Test fun mediaKeyClassifier() {
        val c = MediaKeyClassifier(600)
        assertNull(c.onDown(MediaKey.NEXT, 0, 0)); assertEquals(Press.SHORT, c.onUp(MediaKey.NEXT, 200))
        assertNull(c.onDown(MediaKey.NEXT, 1_000, 0)); assertNull(c.onDown(MediaKey.NEXT, 1_300, 1))
        assertEquals(Press.LONG, c.onDown(MediaKey.NEXT, 1_650, 2)); assertNull(c.onDown(MediaKey.NEXT, 1_700, 3))
        assertNull(c.onUp(MediaKey.NEXT, 2_000))
        // Tekrar olayı gelmeyen sistemlerde bırakışta süre ölçülür.
        c.onDown(MediaKey.PLAY_PAUSE, 5_000, 0); assertEquals(Press.LONG, c.onUp(MediaKey.PLAY_PAUSE, 5_900))
    }

    @Test fun timeRangeWrapsMidnight() {
        val e = engine()
        assertTrue(e.inTimeRange(23 * 60, 22 * 60, 6 * 60)); assertTrue(e.inTimeRange(60, 22 * 60, 6 * 60))
        assertFalse(e.inTimeRange(12 * 60, 22 * 60, 6 * 60)); assertTrue(e.inTimeRange(9 * 60, 8 * 60, 17 * 60))
    }

    @Test fun decelEstimator() {
        val d = DecelEstimator()
        assertNull(d.onSample(0, 72.0))
        assertEquals(0.0, d.onSample(1_000, 72.0)!!, 0.01)
        val v = d.onSample(2_000, 36.0)!!  // 72→36 km/s, 1–2 sn: pencere ilk örneği (0 ms) 2 sn önce
        assertTrue("$v", v in 4.9..10.1)
    }

    @Test fun gradeEstimatorClimbs() {
        val g = GradeEstimator(100.0)
        var lat = 41.0; var alt = 100.0
        var last: Double? = null
        repeat(20) { lat += 0.0002; alt += 1.1; last = g.onSample(lat, 28.0, alt, 50f, 5f) }  // ~22 m adım, %5 eğim
        assertTrue("$last", last!! in 3.5..6.5)
        assertNull(GradeEstimator().onSample(41.0, 28.0, null, 50f, 5f))
    }

    @Test fun textTemplate() {
        val s = sig(soc = 81.4, speed = 52.0, temp = 7.6, minute = 8 * 60 + 5)
        assertEquals("08:05 %81 52 km/s 8° —", TextTemplate.render("{saat} {pil} {hiz} {sicaklik} {menzil}", s))
    }
}
