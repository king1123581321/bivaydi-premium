package com.bivaydi.premium.feature.launcher.cockpit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BydScreensTest {
    private fun c(pkg: String, cls: String, label: String) = BydScreens.Candidate(pkg, cls, label)

    @Test fun classTokensSplitCamelCaseAndAcronyms() {
        assertEquals(listOf("vehicle", "settings", "activity"), BydScreens.classTokens("com.byd.x.VehicleSettingsActivity"))
        assertEquals(listOf("byd", "seat", "activity"), BydScreens.classTokens("com.byd.x.BYDSeatActivity"))
        assertEquals(listOf("fan", "activity"), BydScreens.classTokens("com.byd.x.Main\$FanActivity"))
    }

    @Test fun matchesByLabelInTurkishEnglishChinese() {
        assertTrue(BydScreens.matches(BydScreen.SEAT, c("com.byd.seat", "a.MainActivity", "Koltuk")))
        assertTrue(BydScreens.matches(BydScreen.DEFROST, c("com.byd.ac", "a.MainActivity", "Ön cam buğu")))
        assertTrue(BydScreens.matches(BydScreen.DEFROST, c("com.byd.ac", "a.MainActivity", "前除霜")))
        assertTrue(BydScreens.matches(BydScreen.FAN, c("com.byd.ac", "a.MainActivity", "Fan")))
        assertTrue(BydScreens.matches(BydScreen.VEHICLE, c("com.byd.carsettings", "a.MainActivity", "Araç ayarları")))
        assertTrue(BydScreens.matches(BydScreen.VEHICLE, c("com.byd.carsettings", "a.MainActivity", "Vehicle Settings")))
        assertTrue(BydScreens.matches(BydScreen.VEHICLE, c("com.byd.vs", "a.MainActivity", "车辆设置")))
    }

    @Test fun matchesByClassName() {
        assertTrue(BydScreens.matches(BydScreen.SEAT, c("com.byd.comfort", "com.byd.comfort.SeatHeatActivity", "Konfor")))
        assertTrue(BydScreens.matches(BydScreen.VEHICLE, c("com.byd.x", "com.byd.x.CarSettingsActivity", "Ayar")))
    }

    @Test fun wholeWordOnly() {
        // "fan" ≠ "infant", "fantastik"; "seat" ≠ "seattle"
        assertFalse(BydScreens.matches(BydScreen.FAN, c("com.byd.x", "com.byd.x.InfantModeActivity", "Fantastik")))
        assertFalse(BydScreens.matches(BydScreen.SEAT, c("com.byd.x", "a.MainActivity", "Seattle radyo")))
    }

    @Test fun onlyBydPackages() {
        assertFalse(BydScreens.matches(BydScreen.SEAT, c("com.other.seat", "a.SeatActivity", "Koltuk")))
        assertFalse(BydScreens.matches(BydScreen.VEHICLE, c("org.vehicle", "a.MainActivity", "Vehicle")))
    }

    @Test fun bestPrefersLabelMatchOverClassMatch() {
        val byClass = c("com.byd.a", "com.byd.a.FanActivity", "Hava")
        val byLabel = c("com.byd.b", "com.byd.b.MainActivity", "Fan")
        assertEquals(byLabel, BydScreens.best(BydScreen.FAN, listOf(byClass, byLabel)))
        assertEquals(byClass, BydScreens.best(BydScreen.FAN, listOf(byClass)))
        assertNull(BydScreens.best(BydScreen.SEAT, listOf(byClass, byLabel)))
    }
}
