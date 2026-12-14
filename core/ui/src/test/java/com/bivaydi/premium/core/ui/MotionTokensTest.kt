package com.bivaydi.premium.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** HMI Kit hareket değerlerinin Compose karşılıkları. */
class MotionTokensTest {
    @Test fun springResponseMapsToStiffness() {
        // ω = 2π / 0.42 s ≈ 14.96 rad/s → k = ω² ≈ 223.8
        assertEquals(223.8f, Motion.stiffnessForResponse(Motion.ScreenResponseSec), 0.5f)
        assertEquals(0.82f, Motion.ScreenDamping, 1e-6f)
        // Daha kısa yanıt → daha sert yay
        assertTrue(Motion.stiffnessForResponse(0.3f) > Motion.stiffnessForResponse(0.42f))
    }

    @Test fun themeTransitionMatchesKit() {
        assertEquals(1200, Motion.ThemeTransitionMs)
        // cubic-bezier(0.22, 1, 0.36, 1): uçlar sabit, erken hızlı (yarı sürede ≥ %90)
        assertEquals(0f, Motion.ThemeEasing.transform(0f), 1e-4f)
        assertEquals(1f, Motion.ThemeEasing.transform(1f), 1e-4f)
        assertTrue(Motion.ThemeEasing.transform(0.5f) > 0.9f)
    }
}
