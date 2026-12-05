package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsumptionTrackerTest {

    private fun drive(t: ConsumptionTracker, km: Double, kwhPerKm: Double, step: Double = 0.5) {
        var left = km
        while (left > 1e-9) {
            val d = minOf(step, left)
            t.add(DataSourceKind.OVERDRIVE, d, d * kwhPerKm)
            left -= d
        }
    }

    @Test fun nullUntilMinimumDistance() {
        val t = ConsumptionTracker(InMemoryKeyValueStore())
        drive(t, 19.5, 0.18)
        assertNull(t.avgKwhPerKm())
        drive(t, 1.0, 0.18)
        assertEquals(0.18, t.avgKwhPerKm()!!, 1e-6)
    }

    @Test fun mockSourceIsIgnored() {
        val t = ConsumptionTracker(InMemoryKeyValueStore())
        repeat(100) { assertFalse(t.add(DataSourceKind.MOCK, 1.0, 0.2)) }
        assertEquals(0.0, t.totalKm, 0.0)
        assertNull(t.avgKwhPerKm())
    }

    @Test fun unknownEnergyAndGarbageIgnored() {
        val t = ConsumptionTracker(InMemoryKeyValueStore())
        assertFalse(t.add(DataSourceKind.OVERDRIVE, 1.0, null))
        assertFalse(t.add(DataSourceKind.OVERDRIVE, Double.NaN, 0.1))
        assertFalse(t.add(DataSourceKind.OVERDRIVE, -1.0, 0.1))
        assertFalse(t.add(DataSourceKind.OVERDRIVE, 0.0, 0.0))
        assertTrue(t.add(DataSourceKind.OVERDRIVE, 1.0, 0.2))
        assertEquals(1.0, t.totalKm, 1e-9)
    }

    @Test fun regenIsNetted() {
        val t = ConsumptionTracker(InMemoryKeyValueStore())
        drive(t, 20.0, 0.20)
        t.add(DataSourceKind.OVERDRIVE, 0.0, -1.0) // rejenerasyon net enerjiden düşülür
        assertEquals((4.0 - 1.0) / 20.0, t.avgKwhPerKm()!!, 1e-6)
    }

    @Test fun nonPositiveAverageIsNull() {
        val t = ConsumptionTracker(InMemoryKeyValueStore())
        drive(t, 30.0, -0.05) // uzun yokuş aşağı: net şarj
        assertNull(t.avgKwhPerKm())
    }

    @Test fun windowKeepsRoughlyLast300Km() {
        val t = ConsumptionTracker(InMemoryKeyValueStore())
        drive(t, 300.0, 0.30, step = 2.5) // eski, yüksek tüketim
        drive(t, 300.0, 0.15, step = 2.5) // yeni, düşük tüketim
        assertTrue(t.totalKm <= 300.0 + 1e-6)
        assertTrue(t.totalKm >= 290.0)
        assertEquals(0.15, t.avgKwhPerKm()!!, 1e-6)
    }

    @Test fun windowMixesOldAndNew() {
        val t = ConsumptionTracker(InMemoryKeyValueStore())
        drive(t, 300.0, 0.30, step = 2.0)
        drive(t, 150.0, 0.10, step = 2.0)
        // Pencerede ~150 km eski (0.30) + 150 km yeni (0.10) → ~0.20
        assertEquals(0.20, t.avgKwhPerKm()!!, 0.01)
    }

    @Test fun persistsAcrossInstances() {
        val store = InMemoryKeyValueStore()
        val a = ConsumptionTracker(store)
        drive(a, 47.0, 0.17)
        a.flush()
        val b = ConsumptionTracker(store)
        assertEquals(a.totalKm, b.totalKm, 1e-3)
        assertEquals(0.17, b.avgKwhPerKm()!!, 1e-4)
    }

    @Test fun savesWithoutExplicitFlush() {
        val store = InMemoryKeyValueStore()
        val a = ConsumptionTracker(store)
        drive(a, 25.0, 0.2)
        val b = ConsumptionTracker(store)
        assertTrue(b.totalKm >= 24.0)
        assertNotNull(b.avgKwhPerKm())
    }

    @Test fun corruptStoreStartsEmpty() {
        val store = InMemoryKeyValueStore()
        store.putString(ConsumptionTracker.KEY, "çöp|veri:x;;")
        val t = ConsumptionTracker(store)
        assertEquals(0.0, t.totalKm, 0.0)
        assertNull(t.avgKwhPerKm())
    }

    @Test fun clearResets() {
        val store = InMemoryKeyValueStore()
        val t = ConsumptionTracker(store)
        drive(t, 50.0, 0.2)
        t.clear()
        assertEquals(0.0, t.totalKm, 0.0)
        assertEquals(0.0, ConsumptionTracker(store).totalKm, 0.0)
    }

    @Test fun personalRangeFormula() {
        // 71.8 kWh × %50 = 35.9 kWh; 0.18 kWh/km → 199.44 km
        assertEquals(199.444, ConsumptionTracker.personalRangeKm(false, 71.8f, 50f, 0.18)!!, 0.01)
    }

    @Test fun personalRangeNullWhenDemoOrMissing() {
        assertNull(ConsumptionTracker.personalRangeKm(true, 71.8f, 50f, 0.18))
        assertNull(ConsumptionTracker.personalRangeKm(false, null, 50f, 0.18))
        assertNull(ConsumptionTracker.personalRangeKm(false, 71.8f, null, 0.18))
        assertNull(ConsumptionTracker.personalRangeKm(false, 71.8f, 50f, null))
        assertNull(ConsumptionTracker.personalRangeKm(false, 71.8f, 50f, 0.0))
        assertNull(ConsumptionTracker.personalRangeKm(false, 71.8f, 120f, 0.18))
    }
}
