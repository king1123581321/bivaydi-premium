package com.bivaydi.premium.core.vehicle.perf

import org.junit.Assert.assertEquals
import org.junit.Test

class RuntimePaceTest {
    @Test fun foregroundCoolIsOne() = assertEquals(1, RuntimePace.factor(foreground = true, screenOn = true, thermalStatus = 0))
    @Test fun backgroundSlows() = assertEquals(RuntimePace.BACKGROUND_FACTOR, RuntimePace.factor(false, true, 0))
    @Test fun screenOffWins() = assertEquals(RuntimePace.SCREEN_OFF_FACTOR, RuntimePace.factor(true, false, 1))
    @Test fun thermalMultiplies() {
        assertEquals(2, RuntimePace.factor(true, true, 2))
        assertEquals(3, RuntimePace.factor(true, true, 4))
        assertEquals(RuntimePace.BACKGROUND_FACTOR * 3, RuntimePace.factor(false, true, 3))
    }
    @Test fun scaledRespectsCap() {
        // Kurulmamış (JVM testi): ön plan false, ekran açık, serin → arka plan çarpanı; sınır 2.
        assertEquals(2_000L, RuntimePace.scaled(1_000L, maxFactor = 2))
        assertEquals(1_000L, RuntimePace.thermalScaled(1_000L))
    }
}
