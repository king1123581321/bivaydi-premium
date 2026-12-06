package com.bivaydi.premium.core.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ClusterThemeTest {
    private val darkWp = WallpaperInfo("wp03", "Lav", dark = true, pair = "wp16", accent = Color(0xFFEB712F))
    private val lightWp = WallpaperInfo("wp17", "Boğaz Sabahı", dark = false, pair = "wp05", accent = Color(0xFF577C9E))

    @Test fun followOffOrNoWallpaperKeepsBase() {
        assertSame(ApplePalette.Dark, ClusterTheme.palette(ApplePalette.Dark, darkWp, follow = false))
        assertSame(ApplePalette.Light, ClusterTheme.palette(ApplePalette.Light, null, follow = true))
    }

    @Test fun toneComesFromWallpaper() {
        assertFalse(ClusterTheme.palette(ApplePalette.Dark, lightWp, true).dark)
        assertTrue(ClusterTheme.palette(ApplePalette.Light, darkWp, true).dark)
        // Anlam renkleri değişmez
        assertEquals(ApplePalette.Light.green, ClusterTheme.palette(ApplePalette.Dark, lightWp, true).green)
    }

    @Test fun accentReplacesBlueWhenReadable() {
        val p = ClusterTheme.palette(ApplePalette.Light, lightWp, true)
        assertEquals(Color(0xFF577C9E), p.blue) // açık zeminde zaten okunur
    }

    @Test fun accentIsClampedToReadableRange() {
        // Koyu zeminde çok koyu vurgu aydınlatılır
        val tooDark = ClusterTheme.readableAccent(Color(0xFF101030), dark = true)
        assertTrue(ClusterTheme.relativeLuminance(tooDark) >= ClusterTheme.DARK_MIN_LUMINANCE)
        // Koyu zeminde beyaz ok okunmayacak kadar parlak vurgu koyulaştırılır
        val tooBright = ClusterTheme.readableAccent(Color(0xFFEFEFA0), dark = true)
        assertTrue(ClusterTheme.relativeLuminance(tooBright) <= ClusterTheme.MAX_LUMINANCE_FOR_WHITE)
        // Açık zeminde açık vurgu koyulaştırılır
        val light = ClusterTheme.readableAccent(Color(0xFF9FE0FF), dark = false)
        assertTrue(ClusterTheme.relativeLuminance(light) <= ClusterTheme.LIGHT_MAX_LUMINANCE)
    }

    @Test fun luminanceEndpoints() {
        assertEquals(0f, ClusterTheme.relativeLuminance(Color.Black), 1e-4f)
        assertEquals(1f, ClusterTheme.relativeLuminance(Color.White), 1e-4f)
    }
}
