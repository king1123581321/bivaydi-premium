package com.bivaydi.premium.feature.media.sound

import com.bivaydi.premium.core.vehicle.model.CarPropertyField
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
import kotlin.math.abs
import kotlin.math.sqrt

class CabinSoundTest {
    private val sr = 48_000

    /** [seconds] boyunca sabit girdiyle çalar; son 0,25 sn'yi döndürür. */
    private fun run(voice: SoundVoice, speedNorm: Float, load: Float, seconds: Double = 2.0): FloatArray {
        val block = 240
        val buf = FloatArray(block)
        val tailFrames = sr / 4
        val tail = FloatArray(tailFrames)
        val total = (seconds * sr).toInt() / block * block
        var written = 0
        while (written < total) {
            voice.render(buf, block, speedNorm, load)
            for (i in 0 until block) {
                val idx = written + i - (total - tailFrames)
                if (idx >= 0) tail[idx] = buf[i]
            }
            written += block
        }
        return tail
    }

    private fun rms(x: FloatArray) = sqrt(x.sumOf { (it * it).toDouble() } / x.size)
    private fun zeroCrossings(x: FloatArray) = (1 until x.size).count { (x[it - 1] < 0f) != (x[it] < 0f) }

    // ---- Paketler ----

    @Test fun everyPackIsFiniteBoundedAndAudible() {
        for (pack in CabinSoundPack.entries) {
            for ((s, l) in listOf(0f to 0f, 0.5f to 1f, 1f to -1f, 0.2f to 0.3f)) {
                val out = run(pack.newVoice(sr), s, l, seconds = 1.0)
                assertTrue("$pack sonlu olmalı", out.all { it.isFinite() })
                assertTrue("$pack taşmamalı: ${out.maxOf { abs(it) }}", out.all { abs(it) < 1.5f })
                assertTrue("$pack duyulmalı", rms(out) > 0.005)
            }
        }
    }

    @Test fun atLeastFourOriginalPacksWithUniqueIds() {
        assertTrue(CabinSoundPack.entries.size >= 4)
        assertEquals(CabinSoundPack.entries.size, CabinSoundPack.entries.map { it.id }.toSet().size)
        assertEquals(CabinSoundPack.V8, CabinSoundPack.byId("v8"))
        assertEquals(CabinSoundPack.DEFAULT, CabinSoundPack.byId("yok"))
        assertEquals(CabinSoundPack.DEFAULT, CabinSoundPack.byId(null))
    }

    @Test fun calmPitchRisesWithSpeed() {
        val slow = zeroCrossings(run(CabinSoundPack.CALM.newVoice(sr), 0f, 0f, 3.0))
        val fast = zeroCrossings(run(CabinSoundPack.CALM.newVoice(sr), 1f, 0f, 3.0))
        assertTrue("yavaş=$slow hızlı=$fast", fast > slow * 1.8)
    }

    @Test fun scifiGetsLouderUnderLoad() {
        val cruise = rms(run(CabinSoundPack.SCIFI.newVoice(sr), 0.4f, 0f))
        val push = rms(run(CabinSoundPack.SCIFI.newVoice(sr), 0.4f, 1f))
        assertTrue("seyir=$cruise gaz=$push", push > cruise)
    }

    @Test fun v8GetsLouderUnderLoad() {
        val cruise = rms(run(CabinSoundPack.V8.newVoice(sr), 0.3f, 0f))
        val push = rms(run(CabinSoundPack.V8.newVoice(sr), 0.3f, 1f))
        assertTrue("seyir=$cruise gaz=$push", push > cruise * 1.3)
    }

    @Test fun jetSpoolsUpWithLagAndLoad() {
        val v = JetVoice(sr.toDouble())
        val buf = FloatArray(480)
        v.render(buf, 480, 0f, 0f)
        val start = v.spoolLevel
        v.render(buf, 480, 1f, 1f) // 10 ms sonra: gecikme nedeniyle hâlâ düşük
        assertTrue(v.spoolLevel - start < 0.05)
        repeat(600) { v.render(buf, 480, 1f, 1f) } // 6 sn
        assertTrue(v.spoolLevel > 0.9)
    }

    // ---- Sanal vites kutusu ----

    @Test fun gearboxIdlesAndShiftsUp() {
        val g = VirtualGearbox()
        assertEquals(VirtualGearbox.IDLE_RPM, g.rpm(0.0, 0.0), 0.0)
        var prevGear = 0
        for (kmh in 0..180 step 5) {
            val rpm = g.rpm(kmh.toDouble(), 0.3)
            assertTrue(rpm in VirtualGearbox.IDLE_RPM..VirtualGearbox.REDLINE_RPM)
            assertTrue("vites geri gitmemeli", g.gear >= prevGear)
            prevGear = g.gear
        }
        assertEquals(5, g.gear)
    }

    @Test fun gearboxHoldsGearLongerUnderLoad() {
        val calm = VirtualGearbox().apply { rpm(30.0, 0.0) }
        val sport = VirtualGearbox().apply { rpm(30.0, 1.0) }
        assertTrue(sport.gear < calm.gear)
    }

    @Test fun gearboxDownshiftsWhenSlowing() {
        val g = VirtualGearbox()
        g.rpm(120.0, 0.0)
        val high = g.gear
        g.rpm(10.0, 0.0)
        assertTrue(g.gear < high)
    }

    // ---- Sürüş sinyali ----

    @Test fun estimatorDerivesAccelerationFromSpeed() {
        val e = DriveSignalEstimator()
        for (i in 0..10) e.sample(i * 1000L, i * 7.2f, null) // her saniye +2 m/s
        val s = e.at(10_000L)
        assertEquals(2.0, e.accelMs2, 0.1)
        assertEquals(2.0f / 3.0f, s.load, 0.05f)
        assertEquals(72f, s.speedKmh, 0.5f)
    }

    @Test fun estimatorExtrapolatesBetweenGpsFixesButCaps() {
        val e = DriveSignalEstimator()
        for (i in 0..10) e.sample(i * 1000L, i * 7.2f, null)
        assertTrue(e.at(10_500L).speedKmh > e.at(10_000L).speedKmh)
        assertEquals(e.at(11_200L).speedKmh, e.at(30_000L).speedKmh, 0.01f)
    }

    @Test fun estimatorPrefersVerifiedPower() {
        val e = DriveSignalEstimator()
        e.sample(0, 50f, 75f)
        e.sample(1000, 50f, 75f)
        assertEquals(0.5f, e.at(1000).load, 0.001f)
        e.sample(2000, 50f, -300f)
        assertEquals(-1f, e.at(2000).load, 0.001f)
    }

    @Test fun estimatorIgnoresDuplicateSamplesAndResetsAfterGap() {
        val e = DriveSignalEstimator()
        e.sample(0, 0f, null)
        e.sample(10, 50f, null) // 10 ms: yok sayılır
        assertEquals(0.0, e.accelMs2, 0.0)
        e.sample(1000, 3.6f, null)
        assertTrue(e.accelMs2 > 0)
        e.sample(10_000, 3.6f, null) // 9 sn boşluk
        assertEquals(0.0, e.accelMs2, 0.0)
        assertEquals(DriveSignal.IDLE, DriveSignalEstimator().at(5))
    }

    private fun state(source: DataSourceKind, gear: Gear, power: Float?, fields: Set<CarPropertyField> = emptySet()) = VehicleState(
        VehicleSnapshot(source, null, gear, null, null, null, null, power, null, null, TurnSignal.NONE, 0L, carPropertyFields = fields),
        null, null,
    )

    @Test fun demoDataIsNeverTreatedAsReal() {
        val demo = state(DataSourceKind.MOCK, Gear.D, 40f)
        assertNull(DriveSignalEstimator.verifiedPowerKw(demo))
        assertEquals(Gear.UNKNOWN, DriveSignalEstimator.trustedGear(demo))
        assertEquals(Gear.D, DriveSignalEstimator.trustedGear(state(DataSourceKind.MOCK, Gear.D, null, setOf(CarPropertyField.GEAR))))
        val real = state(DataSourceKind.OVERDRIVE, Gear.D, 40f)
        assertEquals(40f, DriveSignalEstimator.verifiedPowerKw(real))
        assertEquals(Gear.D, DriveSignalEstimator.trustedGear(real))
    }

    // ---- Politika ----

    private fun gain(
        enabled: Boolean = true, volume: Float = 0.8f, onlyDriving: Boolean = true, driving: Boolean = true,
        preview: Boolean = false, mode: MediaMixMode = MediaMixMode.DUCK, env: AudioEnvironment = AudioEnvironment(),
    ) = CabinSoundPolicy.gain(enabled, volume, onlyDriving, driving, preview, mode, env)

    @Test fun offByDefaultMeansSilent() {
        assertEquals(0f, gain(enabled = false))
        assertEquals(0.8f, gain())
    }

    @Test fun onlyWhileDrivingSilencesWhenParked() {
        assertEquals(0f, gain(driving = false))
        assertEquals(0.8f, gain(driving = false, onlyDriving = false))
    }

    @Test fun mediaModes() {
        val media = AudioEnvironment(mediaPlaying = true)
        assertEquals(0.8f * CabinSoundPolicy.DUCK_FACTOR, gain(env = media), 1e-6f)
        assertEquals(0f, gain(env = media, mode = MediaMixMode.MUTE))
        assertEquals(0.8f, gain(env = media, mode = MediaMixMode.KEEP))
    }

    @Test fun callsAlwaysWinPromptsDuck() {
        assertEquals(0f, gain(env = AudioEnvironment(callActive = true)))
        assertEquals(0f, gain(preview = true, env = AudioEnvironment(callActive = true)))
        assertEquals(0.8f * CabinSoundPolicy.PROMPT_FACTOR, gain(env = AudioEnvironment(promptActive = true)), 1e-6f)
    }

    @Test fun previewPlaysEvenWhenDisabledOrParked() {
        assertEquals(0.8f, gain(enabled = false, driving = false, preview = true))
    }

    @Test fun drivingDetection() {
        assertTrue(CabinSoundPolicy.isDriving(Gear.D, 0f))
        assertTrue(CabinSoundPolicy.isDriving(Gear.R, 0f))
        assertFalse(CabinSoundPolicy.isDriving(Gear.P, 0f))
        assertFalse(CabinSoundPolicy.isDriving(Gear.UNKNOWN, 1f))
        assertTrue(CabinSoundPolicy.isDriving(Gear.UNKNOWN, 20f))
    }

    @Test fun previewOnlyInPark() {
        assertTrue(CabinSoundPolicy.previewAllowed(Gear.P, 0f, false))
        assertFalse(CabinSoundPolicy.previewAllowed(Gear.D, 0f, false))
        assertFalse(CabinSoundPolicy.previewAllowed(Gear.UNKNOWN, 30f, false))
        assertTrue(CabinSoundPolicy.previewAllowed(Gear.UNKNOWN, 0f, false))
        assertTrue(CabinSoundPolicy.previewAllowed(Gear.D, 50f, true)) // sahibin "tüm kilitler kapalı" anahtarı
    }

    // ---- Deneme simülatörü ----

    @Test fun simulatorAcceleratesBrakesAndCoasts() {
        val sim = PreviewSimulator()
        repeat(100) { sim.step(0.05f, 1f, 0f) } // 5 sn tam gaz
        val v = sim.speedKmh
        assertTrue("v=$v", v in 40f..80f)
        assertTrue(sim.load > 0.5f)
        sim.step(0.05f, 0f, 0f)
        assertTrue(sim.load < 0f) // bırakınca rejenerasyon
        repeat(60) { sim.step(0.05f, 0f, 1f) }
        assertEquals(0f, sim.speedKmh, 0f)
        assertEquals(0f, sim.load, 0f)
    }

    @Test fun simulatorRespectsMaxSpeedAndClampsDt() {
        val sim = PreviewSimulator()
        repeat(10_000) { sim.step(5f, 1f, 0f) }
        assertTrue(sim.speedKmh <= CabinSoundPack.MAX_KMH)
    }

    // ---- DSP ----

    @Test fun softClipIsMonotonicAndBounded() {
        assertEquals(0.5, softClip(0.5), 0.0)
        assertTrue(softClip(10.0) <= 1.0)
        assertTrue(softClip(-10.0) >= -1.0)
        assertTrue(softClip(1.2) > softClip(1.0))
    }

    @Test fun noiseIsDeterministicAndInRange() {
        val a = Noise(7)
        val b = Noise(7)
        repeat(1000) {
            val x = a.next()
            assertEquals(x, b.next(), 0.0)
            assertTrue(x >= -1.0 && x < 1.0)
        }
    }

    @Test fun phaseWraps() {
        val p = Phase()
        var wraps = 0
        repeat(48_000) { p.step(100.0, 48_000.0); if (p.wrapped) wraps++ }
        assertTrue(wraps in 99..100)
    }
}
