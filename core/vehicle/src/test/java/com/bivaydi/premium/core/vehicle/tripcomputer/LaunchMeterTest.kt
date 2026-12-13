package com.bivaydi.premium.core.vehicle.tripcomputer

import com.bivaydi.premium.core.vehicle.InMemoryKeyValueStore
import com.bivaydi.premium.core.vehicle.model.Gear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchMeterTest {

    /** 0'dan sabit ivmeyle hızlanma, [hz] örnekleme; 100'e [secTo100] saniyede ulaşır. */
    private fun accelerate(m: LaunchMeter, t0: Long, secTo100: Double, hz: Double, src: SpeedSource = SpeedSource.GPS_DOPPLER): LaunchRun? {
        val step = (1000.0 / hz).toLong()
        var t = t0
        // durağan örnekler
        repeat(3) { m.feed(t, 0f, src); t += step }
        val launchAt = t - step / 2
        while (t - launchAt < (secTo100 + 2) * 1000) {
            val v = ((t - launchAt) / 1000.0 / secTo100 * 100.0).toFloat().coerceAtLeast(0f)
            m.feed(t, v, src)?.let { return it }
            t += step
        }
        return null
    }

    @Test fun autoArmsOnlyOnTrustedParkToDrive() {
        val m = LaunchMeter()
        m.onGear(Gear.D, trusted = true, nowMs = 0)
        assertEquals(LaunchMeter.Phase.OFF, m.phase)
        m.onGear(Gear.P, trusted = true, nowMs = 1)
        m.onGear(Gear.D, trusted = true, nowMs = 2)
        assertEquals(LaunchMeter.Phase.ARMED, m.phase)
        assertTrue(m.autoArmed)
    }

    @Test fun untrustedGearIgnored() {
        val m = LaunchMeter()
        m.onGear(Gear.P, trusted = false, nowMs = 0)
        m.onGear(Gear.D, trusted = false, nowMs = 1)
        assertEquals(LaunchMeter.Phase.OFF, m.phase)
    }

    @Test fun neutralToDriveDoesNotArm() {
        val m = LaunchMeter()
        m.onGear(Gear.N, true, 0); m.onGear(Gear.D, true, 1)
        assertEquals(LaunchMeter.Phase.OFF, m.phase)
    }

    @Test fun measuresAccelerationWithinUncertainty() {
        val m = LaunchMeter()
        m.onGear(Gear.P, true, 0); m.onGear(Gear.D, true, 0)
        val run = accelerate(m, 0, secTo100 = 4.5, hz = 1.0)
        assertNotNull(run)
        assertEquals(4500.0, run!!.durationMs.toDouble(), 500.0)
        assertEquals(LaunchMeter.Phase.DONE, m.phase)
        assertEquals(SpeedSource.GPS_DOPPLER, run.source)
        assertEquals(1000L, run.avgSampleIntervalMs)
        assertEquals(0.707, run.uncertaintySec, 0.01)
        assertTrue(run.accuracyNote.contains("1,0 Hz"))
    }

    @Test fun positionSpeedDoublesUncertainty() {
        val m = LaunchMeter()
        m.arm(0)
        val run = accelerate(m, 0, 6.0, 2.0, SpeedSource.GPS_POSITION)!!
        assertEquals(SpeedSource.GPS_POSITION, run.source)
        assertEquals(2 * Math.sqrt(2.0) * 0.25, run.uncertaintySec, 0.01)
    }

    @Test fun offIgnoresSamples() {
        val m = LaunchMeter()
        assertNull(accelerate(m, 0, 5.0, 2.0))
    }

    @Test fun armTimesOut() {
        val m = LaunchMeter(armTimeoutMs = 10_000)
        m.arm(0)
        m.feed(5_000, 0f, SpeedSource.GPS_DOPPLER)
        assertEquals(LaunchMeter.Phase.ARMED, m.phase)
        m.feed(11_000, 0f, SpeedSource.GPS_DOPPLER)
        assertEquals(LaunchMeter.Phase.OFF, m.phase)
    }

    @Test fun slowTrafficRunIsDiscarded() {
        val m = LaunchMeter(maxRunMs = 30_000)
        m.arm(0)
        assertNull(accelerate(m, 0, 40.0, 1.0))
        assertEquals(LaunchMeter.Phase.OFF, m.phase)
    }

    @Test fun parkCancelsArming() {
        val m = LaunchMeter()
        m.onGear(Gear.P, true, 0); m.onGear(Gear.D, true, 1)
        m.onGear(Gear.P, true, 2)
        assertEquals(LaunchMeter.Phase.OFF, m.phase)
    }

    @Test fun historyStoreRoundTripAndCap() {
        val kv = InMemoryKeyValueStore()
        val s = LaunchHistoryStore(kv, max = 3)
        repeat(5) { i -> s.add(LaunchRun(i.toLong(), 4000L + i, SpeedSource.VEHICLE, 500)) }
        val l = LaunchHistoryStore(kv).load()
        assertEquals(3, l.size)
        assertEquals(4L, l.first().atMs)
        assertEquals(SpeedSource.VEHICLE, l.first().source)
    }

    @Test fun historyDecodeSkipsGarbage() {
        val l = LaunchHistoryStore.decode("1,4000,GPS_DOPPLER,1000;bozuk;2,-1,GPS_DOPPLER,1000;3,5000,YOK,1000")
        assertEquals(1, l.size)
    }
}
