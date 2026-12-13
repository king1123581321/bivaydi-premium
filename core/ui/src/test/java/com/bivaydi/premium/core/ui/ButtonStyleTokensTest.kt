package com.bivaydi.premium.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ButtonStyleTokensTest {
    private val dark = ApplePalette.Dark
    private val light = ApplePalette.Light

    private fun Color.rgb() = Triple(red, green, blue)

    @Test fun eightStylesWithUniqueStableIds() {
        assertEquals(8, ButtonStyle.entries.size)
        assertEquals(8, ButtonStyle.entries.map { it.id }.toSet().size)
        ButtonStyle.entries.forEach { assertEquals(it, ButtonStyle.fromId(it.id)) }
    }

    @Test fun unknownOrMissingIdFallsBackToDefault() {
        assertEquals(ButtonStyle.GRAPHITE, ButtonStyle.Default)
        assertEquals(ButtonStyle.Default, ButtonStyle.fromId(null))
        assertEquals(ButtonStyle.Default, ButtonStyle.fromId("glass-v2"))
        assertEquals(ButtonStyle.LIQUID_GLASS, ButtonStyle.fromId("liquid"))
    }

    @Test fun everyStyleAndRolePressesWithAppleScale() {
        for (s in ButtonStyle.entries) for (r in ButtonRole.entries) for (p in listOf(dark, light)) {
            val t = buttonTokens(s, r, p)
            assertEquals(Motion.PressedScale, t.pressedScale, 0.0001f)
            assertEquals(0.96f, t.pressedScale, 0.0001f)
            assertEquals(s, t.style)
            assertEquals(r, t.role)
        }
    }

    @Test fun ghostHasNoSurface() {
        for (s in ButtonStyle.entries) {
            val t = buttonTokens(s, ButtonRole.Ghost, dark)
            assertEquals(0f, t.fillTop.alpha, 0f)
            assertEquals(0f, t.fillBottom.alpha, 0f)
            assertEquals(0.dp, t.borderWidth)
        }
    }

    @Test fun graphitePrimaryIsInteractionBlueAndTintOverrides() {
        assertEquals(dark.blue, buttonTokens(ButtonStyle.GRAPHITE, ButtonRole.Primary, dark).fillTop)
        assertEquals(dark.red, buttonTokens(ButtonStyle.GRAPHITE, ButtonRole.Primary, dark, tint = dark.red).fillTop)
        assertEquals(Color.White, buttonTokens(ButtonStyle.GRAPHITE, ButtonRole.Primary, dark).content)
    }

    @Test fun primaryKeepsBlueMeaningAcrossColoredStyles() {
        for (s in listOf(ButtonStyle.GRAPHITE, ButtonStyle.VIBRANT, ButtonStyle.FROSTED, ButtonStyle.HALO, ButtonStyle.AURORA, ButtonStyle.LIQUID_GLASS)) {
            val t = buttonTokens(s, ButtonRole.Primary, dark)
            assertTrue("$s", t.fillTop.rgb() == dark.blue.rgb() || t.fillBottom.rgb() == dark.blue.rgb())
        }
    }

    @Test fun proMonoIsSharpAndHighContrast() {
        for (r in ButtonRole.entries) assertEquals(MonoCorner, buttonTokens(ButtonStyle.PRO_MONO, r, dark).cornerCap)
        for (s in ButtonStyle.entries - ButtonStyle.PRO_MONO) assertNull(buttonTokens(s, ButtonRole.Secondary, dark).cornerCap)
        val primary = buttonTokens(ButtonStyle.PRO_MONO, ButtonRole.Primary, dark)
        assertEquals(Color.White, primary.fillTop)
        assertEquals(Color.Black, primary.content)
        val secondary = buttonTokens(ButtonStyle.PRO_MONO, ButtonRole.Secondary, dark)
        assertEquals(Color.Black, secondary.fillTop)
        assertEquals(Color.White, secondary.content)
        assertFalse(secondary.accentContent)
    }

    @Test fun liquidGlassTakesWallpaperAccentAndHasSpecularRim() {
        val accent = Color(0xFF2357EB)
        val t = buttonTokens(ButtonStyle.LIQUID_GLASS, ButtonRole.Secondary, dark, accent = accent)
        assertEquals(accent.rgb(), t.tint.rgb())
        assertTrue(t.rimAlpha > 0f)
        assertTrue(t.fillTop.alpha < 1f) // saydam cam
    }

    @Test fun styleSpecificEffects() {
        assertTrue(buttonTokens(ButtonStyle.AURORA, ButtonRole.Secondary, dark).gradientBorder)
        assertFalse(buttonTokens(ButtonStyle.GRAPHITE, ButtonRole.Secondary, dark).gradientBorder)
        val halo = buttonTokens(ButtonStyle.HALO, ButtonRole.Secondary, dark)
        assertTrue(halo.glowPressed > halo.glowRest)
        assertTrue(buttonTokens(ButtonStyle.HALO, ButtonRole.Selected, dark).glowRest > 0f)
        val soft = buttonTokens(ButtonStyle.SOFT, ButtonRole.Secondary, dark)
        assertTrue(soft.shadowDark.alpha > 0f && soft.shadowLight.alpha > 0f && soft.shadowOffset > 0.dp)
        val softSel = buttonTokens(ButtonStyle.SOFT, ButtonRole.Selected, dark)
        assertEquals(0.dp, softSel.shadowOffset)
        assertTrue(softSel.innerShadowAlpha > 0f)
        assertTrue(buttonTokens(ButtonStyle.FROSTED, ButtonRole.Secondary, dark).innerShadowAlpha > 0f)
    }

    @Test fun lightPaletteSurfacesAreLight() {
        val t = buttonTokens(ButtonStyle.GRAPHITE, ButtonRole.Selected, light)
        assertEquals(Color.White, t.fillTop)
        assertNotNull(t.content)
        assertEquals(light.label, t.content)
    }
}
