package com.bivaydi.premium.core.vehicle

import com.bivaydi.premium.core.vehicle.sentry.ImpactAlgorithm
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class SentryImpactAlgorithmTest {

    private fun warm(alg: ImpactAlgorithm, level: Float = 0.05f, n: Int = 200): Long {
        var t = 0L
        repeat(n) { i ->
            alg.feed(t, level + 0.01f * sin(i / 3.0).toFloat()); t += 20
        }
        return t
    }

    @Test
    fun quietNoise_neverTriggers() {
        val alg = ImpactAlgorithm()
        var t = 0L
        repeat(2_000) { i ->
            assertNull(alg.feed(t, 0.05f + 0.02f * sin(i / 2.0).toFloat())); t += 20
        }
    }

    @Test
    fun sharpKnock_triggers() {
        val alg = ImpactAlgorithm()
        val t = warm(alg)
        assertNotNull(alg.feed(t, 2.5f)) // 20 ms'de ~2.4 m/s² sıçrama → ~120 m/s³
    }

    @Test
    fun slowRamp_likeWind_doesNotTrigger_andRaisesFloor() {
        val alg = ImpactAlgorithm()
        var t = warm(alg)
        val floorBefore = alg.floor
        var level = 0.05f
        repeat(500) {
            level += 0.004f // 20 ms'de 0.004 → 0.2 m/s³
            assertNull(alg.feed(t, level)); t += 20
        }
        assertTrue(alg.floor > floorBefore)
    }

    @Test
    fun refractoryPeriod_suppressesDoubleCount() {
        val alg = ImpactAlgorithm()
        var t = warm(alg)
        assertNotNull(alg.feed(t, 3f)); t += 20
        alg.feed(t, 0.05f); t += 20
        assertNull(alg.feed(t, 3f))
    }
}
