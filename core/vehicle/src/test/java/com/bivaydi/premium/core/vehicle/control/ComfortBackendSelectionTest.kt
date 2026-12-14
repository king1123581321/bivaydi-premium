package com.bivaydi.premium.core.vehicle.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComfortBackendSelectionTest {
    private fun diag(name: String, vararg writable: ComfortFeature) = ComfortDiagnostics(
        name, "$name özet",
        ComfortFeature.entries.map {
            FeatureSupport(it, if (it in writable) SupportLevel.WRITABLE else SupportLevel.UNSUPPORTED, it in writable, "")
        },
        1L,
    )

    @Test fun bydAutoWinsWhenWritable() {
        val all = listOf(diag("BYDAuto", ComfortFeature.CLIMATE_POWER), diag("CarPropertyManager", ComfortFeature.WINDOWS))
        assertEquals(0, ComfortBackendSelection.choose(all))
        val d = ComfortBackendSelection.combine(all, 9L)
        assertEquals("BYDAuto", d.backend)
        assertTrue(d.writable(ComfortFeature.CLIMATE_POWER))
        assertFalse(d.writable(ComfortFeature.WINDOWS)) // tek arka uç seçilir; karışım yok
        assertEquals(listOf(true, false), d.backends.map { it.selected })
    }

    @Test fun fallsBackToCarPropertyThenUnsupported() {
        val next = listOf(diag("BYDAuto"), diag("CarPropertyManager", ComfortFeature.FAN))
        assertEquals(1, ComfortBackendSelection.choose(next))
        assertEquals("CarPropertyManager", ComfortBackendSelection.combine(next, 9L).backend)

        val none = listOf(diag("BYDAuto"), diag("CarPropertyManager"))
        assertNull(ComfortBackendSelection.choose(none))
        val d = ComfortBackendSelection.combine(none, 9L)
        assertEquals("Desteklenmiyor", d.backend)
        assertFalse(d.anyWritable)
        assertEquals(2, d.backends.size)
        assertTrue(d.backends.none { it.selected })
    }

    @Test fun emptyListIsUnsupported() {
        val d = ComfortBackendSelection.combine(emptyList(), 9L)
        assertFalse(d.anyWritable)
        assertEquals(9L, d.probedAtMs)
    }
}
