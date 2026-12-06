package com.bivaydi.premium.feature.navigation.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RateGovernorTest {

    @Test
    fun thermalTableMatchesOwnerSpec() {
        assertEquals(15, RateGovernor.fpsForThermal(ThermalLevel.NONE))
        assertEquals(15, RateGovernor.fpsForThermal(ThermalLevel.LIGHT))
        assertEquals(8, RateGovernor.fpsForThermal(ThermalLevel.MODERATE))
        assertEquals(4, RateGovernor.fpsForThermal(ThermalLevel.SEVERE))
        assertEquals(0, RateGovernor.fpsForThermal(ThermalLevel.CRITICAL))
        assertEquals(0, RateGovernor.fpsForThermal(ThermalLevel.EMERGENCY))
        assertEquals(0, RateGovernor.fpsForThermal(ThermalLevel.SHUTDOWN))
    }

    @Test
    fun uncappedGovernorFollowsTable() {
        val g = RateGovernor(ceilingFps = 15)
        assertEquals(15, g.decide(0).fps)
        assertEquals(66L, g.decide(0).periodMs)
        g.onThermal(ThermalLevel.MODERATE)
        assertEquals(8, g.decide(0).fps)
        assertTrue(g.decide(0).thermalLimited)
        g.onThermal(ThermalLevel.SEVERE)
        assertEquals(4, g.decide(0).fps)
        assertEquals(250L, g.decide(0).periodMs)
        g.onThermal(ThermalLevel.CRITICAL)
        val d = g.decide(0)
        assertTrue(d.paused)
        assertFalse(d.releaseInterpreter)
        assertEquals(Long.MAX_VALUE, d.periodMs)
        g.onThermal(ThermalLevel.NONE)
        assertFalse(g.decide(0).paused)
        assertFalse(g.decide(0).thermalLimited)
    }

    @Test
    fun defaultCeilingKeepsFiveFpsPolicy() {
        val g = RateGovernor()
        assertEquals(5, g.decide(0).fps)
        assertEquals(200L, g.decide(0).periodMs)
        g.onThermal(ThermalLevel.MODERATE)
        assertEquals(5, g.decide(0).fps)
        assertTrue(g.decide(0).thermalLimited)
        g.onThermal(ThermalLevel.SEVERE)
        assertEquals(4, g.decide(0).fps)
    }

    @Test
    fun lowMemoryPausesAndReleasesThenRecovers() {
        val g = RateGovernor(memoryCooldownMs = 30_000)
        g.onLowMemory(1_000)
        val d = g.decide(2_000)
        assertTrue(d.paused)
        assertTrue(d.memoryPaused)
        assertTrue(d.releaseInterpreter)
        assertTrue(g.decide(30_999).paused)
        assertFalse(g.decide(31_000).paused)
        assertFalse(g.decide(31_000).releaseInterpreter)
    }

    @Test
    fun thermalStatusMapping() {
        assertEquals(ThermalLevel.NONE, ThermalLevel.fromPowerManager(-1))
        assertEquals(ThermalLevel.NONE, ThermalLevel.fromPowerManager(0))
        assertEquals(ThermalLevel.MODERATE, ThermalLevel.fromPowerManager(2))
        assertEquals(ThermalLevel.CRITICAL, ThermalLevel.fromPowerManager(4))
        assertEquals(ThermalLevel.SHUTDOWN, ThermalLevel.fromPowerManager(6))
        assertEquals(ThermalLevel.SHUTDOWN, ThermalLevel.fromPowerManager(42))
    }

    @Test
    fun trimLevelMapping() {
        assertEquals(TrimAction.NONE, TrimAction.forTrimLevel(5)) // RUNNING_MODERATE
        assertEquals(TrimAction.PAUSE_AND_RELEASE, TrimAction.forTrimLevel(10)) // RUNNING_LOW
        assertEquals(TrimAction.PAUSE_AND_RELEASE, TrimAction.forTrimLevel(15)) // RUNNING_CRITICAL
        assertEquals(TrimAction.RELEASE, TrimAction.forTrimLevel(20)) // UI_HIDDEN
        assertEquals(TrimAction.PAUSE_AND_RELEASE, TrimAction.forTrimLevel(40)) // BACKGROUND
        assertEquals(TrimAction.PAUSE_AND_RELEASE, TrimAction.forTrimLevel(80)) // COMPLETE
    }
}
