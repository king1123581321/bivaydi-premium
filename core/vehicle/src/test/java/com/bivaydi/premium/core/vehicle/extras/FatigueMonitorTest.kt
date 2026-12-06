package com.bivaydi.premium.core.vehicle.extras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FatigueMonitorTest {
    private val min = FatigueMonitor.MINUTE_MS

    /** [from, to) aralığında her 5 sn'de bir örnek; ilk hatırlatmanın zamanlarını döndürür. */
    private fun drive(m: FatigueMonitor, fromMs: Long, toMs: Long, speed: Float, out: MutableList<Long>) {
        var t = fromMs
        while (t < toMs) {
            if (m.onSample(t, speed) != null) out += t
            t += 5_000
        }
    }

    @Test
    fun remindsAtTwoHoursThenEveryThirtyMinutes() {
        val m = FatigueMonitor()
        val fired = mutableListOf<Long>()
        drive(m, 0, 3 * 60 * min + 1, 80f, fired)
        assertEquals(3, fired.size) // 2:00, 2:30, 3:00
        assertTrue(fired[0] in (120 * min)..(120 * min + 10_000))
        assertTrue(fired[1] in (150 * min)..(150 * min + 10_000))
    }

    @Test
    fun shortPauseDoesNotReset() {
        val m = FatigueMonitor()
        val fired = mutableListOf<Long>()
        drive(m, 0, 60 * min, 70f, fired)
        drive(m, 60 * min, 64 * min, 0f, fired) // 4 dk trafik ışığı / kısa duraklama
        drive(m, 64 * min, 125 * min, 70f, fired)
        assertEquals(1, fired.size)
        // durak süresi sayılmaz: ~60 + 61 dk sürüş
        assertTrue(m.drivingMs in (120 * min)..(122 * min))
    }

    @Test
    fun longPauseResets() {
        val m = FatigueMonitor()
        val fired = mutableListOf<Long>()
        drive(m, 0, 110 * min, 90f, fired)
        drive(m, 110 * min, 116 * min, 0f, fired) // 6 dk mola
        drive(m, 116 * min, 200 * min, 90f, fired)
        assertTrue(fired.isEmpty())
        assertTrue(m.drivingMs < 90 * min)
    }

    @Test
    fun slowCrawlBelowTenKmhIsNotDriving() {
        val m = FatigueMonitor()
        val fired = mutableListOf<Long>()
        drive(m, 0, 3 * 60 * min, 8f, fired)
        assertTrue(fired.isEmpty())
        assertEquals(0L, m.drivingMs)
    }

    @Test
    fun gpsGapIsNotCounted() {
        val m = FatigueMonitor()
        assertNull(m.onSample(0, 50f))
        assertNull(m.onSample(4 * min, 50f)) // 4 dk sinyal yok (tünel): eklenmez, sıfırlamaz
        assertEquals(0L, m.drivingMs)
        assertNull(m.onSample(4 * min + 5_000, 50f))
        assertEquals(5_000L, m.drivingMs)
    }

    @Test
    fun currentDrivingIsZeroAfterLongStop() {
        val m = FatigueMonitor()
        val fired = mutableListOf<Long>()
        drive(m, 0, 30 * min, 60f, fired)
        assertTrue(m.currentDrivingMs(30 * min) > 0)
        assertEquals(0L, m.currentDrivingMs(40 * min))
    }

    @Test
    fun texts() {
        assertEquals("2 saat", FatigueText.duration(120 * min))
        assertEquals("2 saat 30 dakika", FatigueText.duration(150 * min))
        assertEquals("45 dakika", FatigueText.duration(45 * min))
        assertEquals("2 saattir", FatigueText.durationSince(121 * min))
        assertEquals("2 saat 30 dakikadır", FatigueText.durationSince(151 * min))
        assertNotNull(FatigueText.speech(120 * min).takeIf { it.startsWith("2 saattir") })
    }
}
