package com.bivaydi.premium.feature.navigation.vision

import com.bivaydi.premium.feature.navigation.vision.InferenceWatchdog.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InferenceWatchdogTest {

    @Test
    fun fastInferencesAreOk() {
        val w = InferenceWatchdog()
        repeat(100) { assertEquals(Verdict.Ok, w.onInference(40)) }
        assertEquals(0, w.consecutiveFailures)
    }

    @Test
    fun repeatedSlowTriggersRecreateWithBackoff() {
        val w = InferenceWatchdog(slowMs = 250, slowStreakLimit = 3, baseBackoffMs = 1000)
        assertEquals(Verdict.Slow, w.onInference(300))
        assertEquals(Verdict.Slow, w.onInference(300))
        val v = w.onInference(300)
        assertTrue(v is Verdict.Recreate)
        assertEquals(1000L, (v as Verdict.Recreate).backoffMs)
        assertEquals(1, v.failures)
    }

    @Test
    fun singleSlowFrameIsTolerated() {
        val w = InferenceWatchdog(slowStreakLimit = 3)
        w.onInference(300)
        w.onInference(300)
        assertEquals(Verdict.Ok, w.onInference(50)) // seri bozuldu
        assertEquals(Verdict.Slow, w.onInference(300))
        assertEquals(0, w.consecutiveFailures)
    }

    @Test
    fun fiveConsecutiveFailuresDisable() {
        val w = InferenceWatchdog(maxConsecutiveFailures = 5)
        repeat(4) { assertTrue(w.onError() is Verdict.Recreate) }
        assertEquals(Verdict.Disable, w.onError())
        assertTrue(w.disabled)
        assertEquals(Verdict.Disable, w.onInference(10))
        w.reset()
        assertFalse(w.disabled)
        assertEquals(Verdict.Ok, w.onInference(10))
    }

    @Test
    fun backoffGrowsExponentiallyAndCaps() {
        val w = InferenceWatchdog(baseBackoffMs = 1000, maxBackoffMs = 30_000, maxConsecutiveFailures = 100)
        val seen = (1..7).map { (w.onError() as Verdict.Recreate).backoffMs }
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 16000L, 30000L, 30000L), seen)
    }

    @Test
    fun failuresResetOnlyAfterStableRun() {
        val w = InferenceWatchdog(maxConsecutiveFailures = 5, stableAfter = 20)
        // İyi/kötü salınımı sayacı sıfırlamaz → sonunda devre dışı.
        repeat(4) {
            w.onError()
            repeat(5) { w.onInference(30) }
        }
        assertEquals(4, w.consecutiveFailures)
        assertEquals(Verdict.Disable, w.onError())

        val w2 = InferenceWatchdog(maxConsecutiveFailures = 5, stableAfter = 20)
        repeat(3) { w2.onError() }
        repeat(20) { w2.onInference(30) }
        assertEquals(0, w2.consecutiveFailures)
    }
}
