package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.hud.HudTextChunker
import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import com.bivaydi.premium.core.vehicle.model.Gear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryCalculatorTest {

    @Test
    fun haversine_istanbulToAnkara_isAbout350km() {
        val m = TelemetryCalculator.haversineMeters(41.0082, 28.9784, 39.9334, 32.8597)
        assertEquals(350_000.0, m, 6_000.0)
    }

    @Test
    fun consumptionAndRange() {
        assertNull(TelemetryCalculator.consumptionKwhPer100Km(1.0, 0.05))
        assertEquals(16.0, TelemetryCalculator.consumptionKwhPer100Km(16.0, 100.0)!!, 1e-9)
        assertEquals(500.0, TelemetryCalculator.estimatedRangeKm(100.0, 82.5, 16.5), 1e-6)
        assertEquals(0.0, TelemetryCalculator.estimatedRangeKm(50.0, 82.5, 0.0), 0.0)
    }

    @Test
    fun energyIntegrationAndSavings() {
        assertEquals(1.0, TelemetryCalculator.energyKwh(60.0, 60_000), 1e-9)
        assertEquals(50.0, TelemetryCalculator.distanceKm(100.0, 1_800_000), 1e-9)
        // 100 km: ICE 7 L × 45 = 315; EV 16 kWh × 8 = 128 → 187
        assertEquals(187.0, TelemetryCalculator.savingsVsIce(100.0, 16.0, 8.0, 7.0, 45.0), 1e-9)
    }

    @Test
    fun dbfs() {
        assertEquals(-120.0, TelemetryCalculator.dbfs(ShortArray(100), 100), 0.0)
        val full = ShortArray(100) { Short.MAX_VALUE }
        assertEquals(0.0, TelemetryCalculator.dbfs(full, 100), 0.01)
        val half = ShortArray(100) { 16_384 }
        assertEquals(-6.02, TelemetryCalculator.dbfs(half, 100), 0.05)
    }

    @Test
    fun accelerationTimer_measuresWithInterpolation() {
        val t = AccelerationTimer()
        assertNull(t.feed(0, 0f))                 // IDLE → ARMED
        assertEquals(AccelerationTimer.Phase.ARMED, t.phase)
        // 10 km/s her 400 ms → 100 km/s'ye 4 s'de; 4. s'de tam 100
        var result: Long? = null
        var time = 0L
        var speed = 0f
        while (result == null && time < 10_000) {
            time += 400; speed += 10f
            result = t.feed(time, speed)
        }
        assertEquals(AccelerationTimer.Phase.FINISHED, t.phase)
        // Başlangıç 1.5 km/s geçişine (60 ms) enterpole edilir → ≈ 3940 ms
        assertEquals(3_940.0, result!!.toDouble(), 30.0)
    }

    @Test
    fun accelerationTimer_abortsWhenStopping() {
        val t = AccelerationTimer()
        t.feed(0, 0f); t.feed(500, 10f); t.feed(1_000, 0.5f)
        assertEquals(AccelerationTimer.Phase.ARMED, t.phase)
    }

    @Test
    fun safetyPolicy() {
        val p = DrivingSafetyPolicy
        // Mock vites "P" dese de güvenilmez; GPS yoksa video yok.
        assertFalse(p.isVideoAllowed(DataSourceKind.MOCK, Gear.P, null, null, null))
        // Mock + taze GPS duruyor → izin.
        assertTrue(p.isVideoAllowed(DataSourceKind.MOCK, Gear.P, null, 0.8f, 1_000))
        // Mock + taze GPS hareketli → yasak.
        assertFalse(p.isVideoAllowed(DataSourceKind.MOCK, Gear.P, null, 30f, 1_000))
        // Doğrulanmış vites D → GPS dursa bile yasak.
        assertFalse(p.isVideoAllowed(DataSourceKind.ADB_BRIDGE, Gear.D, 0f, 0f, 500))
        // Doğrulanmış P, GPS yok → izin.
        assertTrue(p.isVideoAllowed(DataSourceKind.ADB_BRIDGE, Gear.P, 0f, null, null))
        // Doğrulanmış P ama GPS hızlı → yasak.
        assertFalse(p.isVideoAllowed(DataSourceKind.ADB_BRIDGE, Gear.P, 0f, 40f, 500))
        // Bayat GPS fix'i durağanlık kanıtı sayılmaz.
        assertFalse(p.isVideoAllowed(DataSourceKind.ADB_BRIDGE, Gear.UNKNOWN, null, 0f, 60_000))
    }

    @Test
    fun hudChunker_respects48UnitsAndSurrogates() {
        val long = "A".repeat(100)
        assertEquals(listOf(48, 48, 4), HudTextChunker.chunk(long).map { it.length })

        val emoji = "🚗" // 🚗 (2 UTF-16 birimi)
        val text = "B".repeat(47) + emoji + "C"
        val parts = HudTextChunker.chunk(text)
        assertEquals(47, parts[0].length)
        assertTrue(parts[1].startsWith(emoji))
        assertEquals(text, parts.joinToString(""))
        assertEquals(4, HudTextChunker.toUtf16Le("Şı").size)
    }
}
