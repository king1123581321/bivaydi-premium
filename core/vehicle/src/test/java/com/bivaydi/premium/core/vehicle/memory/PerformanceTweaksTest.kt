package com.bivaydi.premium.core.vehicle.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceTweaksTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 500 * day

    @Test fun ledgerKeepsOriginalPreviousValueAndReverts() {
        var l = TweakLedger.apply(emptyMap(), "anim_window", "Pencere", current = "1.0", newValue = "0.5", nowMs = 1)
        assertEquals("1.0", l["anim_window"]!!.previous)
        l = TweakLedger.apply(l, "anim_window", "Pencere", current = "0.5", newValue = "0", nowMs = 2)
        assertEquals("1.0", l["anim_window"]!!.previous) // ilk değer korunur
        assertEquals("0", l["anim_window"]!!.applied)
        l = TweakLedger.apply(l, "fps", "Yansıtma fps", current = "60", newValue = "30", nowMs = 3)
        assertEquals(l, TweakLedger.decode(TweakLedger.encode(l)))
        val (rec, rest) = TweakLedger.revert(l, "anim_window")
        assertEquals("1.0", rec!!.previous)
        assertEquals(setOf("fps"), rest.keys)
        assertNull(TweakLedger.revert(rest, "missing").first)
    }

    @Test fun returningToOriginalRemovesRecord() {
        var l = TweakLedger.apply(emptyMap(), "anim", "A", current = "1", newValue = "0.5", nowMs = 1)
        l = TweakLedger.apply(l, "anim", "A", current = "0.5", newValue = "1.0", nowMs = 2)
        assertTrue(l.isEmpty())
        assertTrue(TweakLedger.decode("bozuk\tsatır").isEmpty())
    }

    @Test fun animationCommands() {
        assertEquals("settings put global window_animation_scale 0.5", AnimationScales.putCommand("window_animation_scale", "0.5"))
        assertEquals("settings put global animator_duration_scale 0", AnimationScales.putCommand("animator_duration_scale", "0"))
        assertEquals("settings put global animator_duration_scale 1.0", AnimationScales.putCommand("animator_duration_scale", "çöp"))
        assertEquals(3, AnimationScales.commandsFor(0.5f).lines().size)
        assertTrue(AnimationScales.commandsFor(0.5f).lines().all { it.startsWith("adb shell settings put global ") && it.endsWith(" 0.5") })
        assertNull(AnimationScales.parse("null"))
        assertEquals(0.5f, AnimationScales.parse("0.5\n"))
        assertEquals("0,5×", AnimationScales.label(0.5f))
    }

    @Test(expected = IllegalArgumentException::class)
    fun animationCommandRejectsUnknownKey() {
        AnimationScales.putCommand("adb_enabled", "1")
    }

    @Test fun unusedAppSelection() {
        val apps = listOf(
            InstalledApp("com.example.old", "Eski", false, now - 90 * day, now - 45 * day, 200L),
            InstalledApp("com.example.never", "Hiç", false, now - 90 * day, null, 500L),
            InstalledApp("com.example.recent", "Yeni kullanılan", false, now - 90 * day, now - 2 * day, 900L),
            InstalledApp("com.example.fresh", "Yeni kurulan", false, now - 5 * day, null, 900L),
            InstalledApp("com.byd.music", "BYD", false, now - 90 * day, null, 900L),
            InstalledApp("com.shihab.diplay", "DiPlay", false, now - 90 * day, null, 900L),
            InstalledApp("com.vendor.tool", "Sistem", true, now - 90 * day, null, 900L),
            InstalledApp("com.bivaydi.premium", "Biz", false, now - 90 * day, null, 900L),
        )
        assertEquals(
            listOf("com.example.never", "com.example.old"),
            UnusedApps.select(apps, now, usageKnown = true, ownPackage = "com.bivaydi.premium").map { it.packageName },
        )
        assertTrue(UnusedApps.select(apps, now, usageKnown = false, ownPackage = null).isEmpty())
    }

    @Test fun storageHealth() {
        assertTrue(StorageHealth.isLow(10, 100))
        assertTrue(!StorageHealth.isLow(20, 100))
        assertTrue(!StorageHealth.isLow(0, 0))
    }
}
