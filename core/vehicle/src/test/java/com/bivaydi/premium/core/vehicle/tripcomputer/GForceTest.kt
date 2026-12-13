package com.bivaydi.premium.core.vehicle.tripcomputer

import com.bivaydi.premium.core.vehicle.InMemoryKeyValueStore
import com.bivaydi.premium.core.vehicle.model.Gear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class GForceTest {
    // Cihaz araca eğik ve dönük takılı: araç eksenlerinin cihaz eksenindeki karşılıkları.
    private val upD = Vec3(0.2, 0.9, 0.4).unit()!!
    private val fwdD = Vec3(1.0, 0.0, 0.0).projectOnPlane(upD).unit()!!

    private fun raw(longMps2: Double, latMps2: Double, up: Vec3 = upD, fwd: Vec3 = fwdD) =
        up * STANDARD_G + fwd * longMps2 + (fwd cross up) * latMps2

    private var t = 0L

    /** [sec] saniye, 50 Hz sabit ivme. Son örneği döner. */
    private fun hold(c: GForceCalibrator, longMps2: Double, latMps2: Double, sec: Double, up: Vec3 = upD, fwd: Vec3 = fwdD): GSample? {
        var last: GSample? = null
        repeat((sec * 50).toInt()) { t += 20; last = c.feedAccel(t, raw(longMps2, latMps2, up, fwd)) ?: last }
        return last
    }

    /** Düz yolda hızlanma/fren çiftleri (GPS türeviyle eşleşmiş). */
    private fun calibrate(c: GForceCalibrator, pairs: Int = 12, fwd: Vec3 = fwdD): Boolean {
        var done = false
        repeat(pairs) { i ->
            val a = if (i % 2 == 0) 1.8 else -1.8
            hold(c, a, 0.0, 1.0, fwd = fwd)
            done = c.onGpsAccel(a, 0.1, 50.0) || done
        }
        return done
    }

    @Test fun vectorBasics() {
        val a = Vec3(1.0, 2.0, 3.0)
        assertEquals(Vec3(0.0, 0.0, 1.0), Vec3(1.0, 0.0, 0.0) cross Vec3(0.0, 1.0, 0.0))
        assertEquals(0.0, a.projectOnPlane(Vec3(0.0, 0.0, 1.0)).z, 1e-12)
        assertEquals(90.0, Vec3(1.0, 0.0, 0.0).angleDeg(Vec3(0.0, 1.0, 0.0)), 1e-9)
        assertNull(Vec3.ZERO.unit())
        // Sağ eksen = ileri × yukarı (x ileri, z yukarı → −y sağ).
        assertEquals(Vec3(0.0, -1.0, 0.0), Vec3(1.0, 0.0, 0.0) cross Vec3(0.0, 0.0, 1.0))
    }

    @Test fun uncalibratedShowsOnlyTotal() {
        val c = GForceCalibrator()
        hold(c, 0.0, 0.0, 2.0)
        val s = hold(c, 0.0, 2.0, 0.5)!!            // 0,2 g yanal
        assertEquals(GSource.ACCELEROMETER_UNCALIBRATED, s.source)
        assertNull(s.longG); assertNull(s.latG)
        assertEquals(2.0 / STANDARD_G, s.totalG, 0.02)
        assertFalse(c.calibrated)
    }

    @Test fun calibratesForwardAxisAndRotates() {
        val c = GForceCalibrator()
        hold(c, 0.0, 0.0, 2.0)
        assertTrue(calibrate(c))
        assertTrue(c.calibrated)
        assertTrue("ileri eksen sapması", c.forward!!.angleDeg(fwdD) < 3.0)
        val s = hold(c, -3.0, 0.0, 0.5)!!           // fren
        assertEquals(GSource.ACCELEROMETER, s.source)
        assertEquals(-3.0 / STANDARD_G, s.longG!!, 0.02)
        assertEquals(0.0, s.latG!!, 0.02)
        val r = hold(c, 0.0, 4.0, 0.5)!!            // sağa viraj
        assertEquals(4.0 / STANDARD_G, r.latG!!, 0.03)
        val l = hold(c, 0.0, -4.0, 0.5)!!           // sola
        assertEquals(-4.0 / STANDARD_G, l.latG!!, 0.03)
    }

    @Test fun signFollowsGpsNotSensorOrientation() {
        // Cihaz ters takılı (ileri ekseni −x yönünde) olsa da işaret GPS türevinden gelir.
        val rev = fwdD * -1.0
        val c = GForceCalibrator()
        hold(c, 0.0, 0.0, 2.0, fwd = rev)
        assertTrue(calibrate(c, fwd = rev))
        assertTrue(c.forward!!.angleDeg(rev) < 3.0)
        val s = hold(c, 2.5, 0.0, 0.5, fwd = rev)!!
        assertEquals(2.5 / STANDARD_G, s.longG!!, 0.02)
    }

    @Test fun corneringPairsIgnored() {
        val c = GForceCalibrator()
        hold(c, 0.0, 0.0, 2.0)
        repeat(20) { i ->
            val a = if (i % 2 == 0) 1.8 else -1.8
            hold(c, a, 3.0, 1.0)
            c.onGpsAccel(a, 3.0, 50.0)               // GPS yanal ivmesi büyük → sayılmaz
        }
        assertFalse(c.calibrated)
        assertEquals(0.0, c.progress, 1e-9)
    }

    @Test fun incoherentPairsDoNotCalibrate() {
        val c = GForceCalibrator()
        hold(c, 0.0, 0.0, 2.0)
        // Sensör hep "ileri" ivme gösterirken GPS işareti rastgele: tutarlılık düşük.
        repeat(12) { i ->
            hold(c, 1.8, 0.0, 1.0)
            c.onGpsAccel(if (i % 2 == 0) 1.8 else -1.8, 0.0, 50.0)
        }
        assertFalse(c.calibrated)
    }

    @Test fun lowSpeedAndWeakPairsIgnored() {
        val c = GForceCalibrator()
        hold(c, 0.0, 0.0, 2.0)
        repeat(20) { hold(c, 1.8, 0.0, 1.0); c.onGpsAccel(1.8, 0.0, 5.0) }      // < 10 km/s
        repeat(20) { hold(c, 0.3, 0.0, 1.0); c.onGpsAccel(0.3, 0.0, 50.0) }     // zayıf
        assertFalse(c.calibrated)
    }

    @Test fun calibrationPersistsAndRecalibrateClears() {
        val kv = InMemoryKeyValueStore()
        val c = GForceCalibrator(kv)
        hold(c, 0.0, 0.0, 2.0)
        calibrate(c)
        val c2 = GForceCalibrator(kv)
        assertTrue(c2.calibrated)
        assertTrue(c2.forward!!.angleDeg(fwdD) < 3.0)
        c2.recalibrate()
        assertFalse(c2.calibrated)
        assertFalse(GForceCalibrator(kv).calibrated)
    }

    @Test fun deviceMovedInvalidatesCalibration() {
        val c = GForceCalibrator()
        hold(c, 0.0, 0.0, 2.0)
        calibrate(c)
        val newUp = Vec3(0.0, 0.0, 1.0)
        hold(c, 0.0, 0.0, 120.0, up = newUp, fwd = Vec3(1.0, 0.0, 0.0))
        assertFalse(c.calibrated)
    }

    @Test fun gravityNotDraggedBySustainedAcceleration() {
        val c = GForceCalibrator()
        hold(c, 0.0, 0.0, 2.0)
        calibrate(c)
        val s = hold(c, 3.0, 0.0, 10.0)!!           // 10 sn sürekli 0,3 g
        assertEquals(3.0 / STANDARD_G, s.longG!!, 0.02)
    }

    @Test fun lowPassAttenuatesVibration() {
        val lp = LowPass(5.0)
        var maxOut = 0.0
        for (i in 0 until 500) {                       // 200 Hz örnek, 40 Hz titreşim
            val tt = i * 5L
            val x = sin(2 * PI * 40.0 * tt / 1000.0)
            val y = lp.feed(tt, Vec3(x, 0.0, 0.0)).x
            if (i > 100) maxOut = maxOf(maxOut, kotlin.math.abs(y))
        }
        assertTrue("40 Hz bastırılmalı: $maxOut", maxOut < 0.3)
        // Sabit girişte değere oturur.
        val lp2 = LowPass(5.0)
        var y = 0.0
        lp2.feed(0, Vec3.ZERO)
        for (i in 1..100) y = lp2.feed(i * 10L, Vec3(1.0, 0.0, 0.0)).x
        assertEquals(1.0, y, 1e-3)
    }

    @Test fun peakTracker() {
        val p = GPeakTracker()
        p.feed(0.3, 0.1); p.feed(-0.6, -0.4); p.feed(0.1, 0.5); p.feed(null, null); p.feed(Double.NaN, null)
        assertEquals(GPeaks(brakeG = 0.6, accelG = 0.3, leftG = 0.4, rightG = 0.5), p.peaks)
        assertEquals(0.5, p.peaks.maxLateralG, 1e-12)
        p.reset()
        assertEquals(GPeaks(), p.peaks)
    }

    @Test fun trailKeepsWindow() {
        val tr = GTrail(windowMs = 3_000)
        var l = emptyList<GSample>()
        for (i in 0..100) l = tr.add(GSample(i * 100L, 0.0, 0.0, 0.0, GSource.GPS))
        assertEquals(31, l.size)
        assertEquals(7_000L, l.first().timeMs)
    }

    @Test fun gpsFallback() {
        val s = GForceCalibrator.fromGps(5, -STANDARD_G * 0.3, STANDARD_G * 0.4)!!
        assertEquals(-0.3, s.longG!!, 1e-9)
        assertEquals(0.4, s.latG!!, 1e-9)
        assertEquals(0.5, s.totalG, 1e-9)
        assertEquals(GSource.GPS, s.source)
        assertNull(GForceCalibrator.fromGps(5, null, 1.0))
    }

    @Test fun tripRecordsPeakG() {
        val r = TripRecorder()
        r.noteG(-0.9, 0.0)                              // yolculuk yokken sayılmaz
        for (i in 0 until 120) r.feed(i * 1000L, 30.0, 30.0 / 3600, null, null, Gear.D, null, null)
        r.noteG(-0.45, 0.1); r.noteG(0.3, -0.35)
        val t = r.finish()!!
        assertEquals(0.45, t.peakBrakeG!!, 1e-9)
        assertEquals(0.3, t.peakAccelG!!, 1e-9)
        assertEquals(0.35, t.peakLateralG!!, 1e-9)
        val back = TripLogStore.decode(TripLogStore.encode(listOf(t))).single()
        assertEquals(0.35, back.peakLateralG!!, 1e-9)
    }

    @Test fun tripWithoutGHasNullPeaks() {
        val r = TripRecorder()
        for (i in 0 until 120) r.feed(i * 1000L, 30.0, 30.0 / 3600, null, null, Gear.D, null, null)
        val t = r.finish()!!
        assertNull(t.peakBrakeG)
        assertNotNull(t.distanceKm)
    }
}
