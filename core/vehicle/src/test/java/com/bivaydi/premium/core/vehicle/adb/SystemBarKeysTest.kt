package com.bivaydi.premium.core.vehicle.adb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemBarKeysTest {
    private val policy = AdbCommandPolicy(ownPackage = "com.bivaydi.premium", ownPid = { 1 })

    @Test fun candidateKeys() {
        assertTrue(SystemBarKeys.isCandidateKey("hide_navigation_bar"))
        assertTrue(SystemBarKeys.isCandidateKey("navigationbar_is_hidden"))
        assertTrue(SystemBarKeys.isCandidateKey("byd_nav_bar_show"))
        assertTrue(SystemBarKeys.isCandidateKey("system_bar_enable"))
        // Gezinme çubuğuyla ilgisiz / tehlikeli / görünüm ayarları
        assertFalse(SystemBarKeys.isCandidateKey("adb_enabled"))
        assertFalse(SystemBarKeys.isCandidateKey("navigation_mode"))
        assertFalse(SystemBarKeys.isCandidateKey("navigation_bar_color_show"))
        assertFalse(SystemBarKeys.isCandidateKey("navigation_bar_gesture_hide"))
        assertFalse(SystemBarKeys.isCandidateKey("navigation_bar_height"))
        assertFalse(SystemBarKeys.isCandidateKey("policy_control"))
        assertFalse(SystemBarKeys.isCandidateKey("hide_navigation_bar;reboot"))
    }

    @Test fun hideValues() {
        assertEquals("1", SystemBarKeys.hideValue("hide_navigation_bar"))
        assertEquals("1", SystemBarKeys.hideValue("navbar_disable"))
        assertEquals("0", SystemBarKeys.hideValue("show_navigation_bar"))
        assertEquals("0", SystemBarKeys.hideValue("system_bar_enable"))
    }

    @Test fun parseListOutput() {
        val out = """
            adb_enabled=1
            hide_navigation_bar=0
            show_navigation_bar=2
            navigation_bar_color_show=1
            system_bar_visible=1
        """.trimIndent()
        assertEquals(listOf("hide_navigation_bar" to "0", "system_bar_visible" to "1"), SystemBarKeys.parseCandidates(out))
    }

    @Test fun normalize() {
        assertNull(SystemBarKeys.normalizeGet("null\n"))
        assertNull(SystemBarKeys.normalizeGet(" "))
        assertEquals("immersive.full=apps", SystemBarKeys.normalizeGet("immersive.full=apps\n"))
    }

    @Test fun policyAllowsOnlyReversibleBarCommands() {
        listOf(
            SystemBarKeys.GET_POLICY, SystemBarKeys.PUT_POLICY, SystemBarKeys.DELETE_POLICY,
            "settings list global", "settings list secure", "settings list system",
            "settings get system hide_navigation_bar",
            "settings put system hide_navigation_bar 1",
            "settings put secure show_navigation_bar 0",
        ).forEach { assertTrue(it, policy.isAllowed(it)) }
        listOf(
            "settings put global policy_control immersive.full=*",
            "settings put global policy_control immersive.full=com.x",
            "settings put global policy_control",
            "settings delete global adb_enabled",
            "settings delete system hide_navigation_bar",
            "settings put system hide_navigation_bar 2",
            "settings put system navigation_mode 1",
            "settings list all",
            "settings put global adb_enabled 0",
            "wm overscan 0,0,0,-80",
            "wm size 1920x1200",
            "pm disable com.android.systemui",
            "pm hide com.byd.systemui",
            "am kill com.android.systemui",
        ).forEach { assertFalse(it, policy.isAllowed(it)) }
    }
}
