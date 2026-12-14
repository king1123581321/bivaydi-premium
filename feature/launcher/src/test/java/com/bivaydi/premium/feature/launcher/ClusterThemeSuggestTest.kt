package com.bivaydi.premium.feature.launcher

import androidx.compose.ui.graphics.Color
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.WallpaperInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ClusterThemeSuggestTest {
    @Test fun everyStyleHasASuggestion() {
        WallpaperInfo.STYLES.forEach { assertNotNull("$it için öneri yok", ClusterThemeSuggest.forStyle(it)) }
        assertNull(ClusterThemeSuggest.forStyle(null))
        assertNull(ClusterThemeSuggest.forStyle("bilinmeyen"))
        // Atölye tasarımı önerilmez (kullanıcının JSON'u)
        WallpaperInfo.STYLES.forEach { assertNotEquals(ClusterDesign.WORKSHOP, ClusterThemeSuggest.forStyle(it)) }
    }

    @Test fun suggestionOnlyWhenFollowingAndDifferent() {
        assertEquals(ClusterDesign.PRECISION_MINIMAL, ClusterThemeSuggest.suggestion("space", ClusterDesign.RINGS, follow = true))
        assertNull(ClusterThemeSuggest.suggestion("space", ClusterDesign.PRECISION_MINIMAL, follow = true))
        assertNull(ClusterThemeSuggest.suggestion("space", ClusterDesign.RINGS, follow = false))
    }

    @Test fun cockpitColorsFollowThemeButKeepMeaning() {
        assertSame(CockpitColors.Default, CockpitColors.from(ApplePalette.Dark))
        val themed = CockpitColors.from(ApplePalette.Dark.copy(blue = Color(0xFFBC60E1), indigo = Color(0xFF8D9DF5)))
        assertNotEquals(CockpitColors.Default.Blue, themed.Blue)
        assertNotEquals(CockpitColors.Default.Cyan, themed.Cyan)
        assertEquals(CockpitColors.Default.Red, themed.Red)
        assertEquals(CockpitColors.Default.Green, themed.Green)
        assertEquals(CockpitColors.Default.Amber, themed.Amber)
        assertEquals(CockpitColors.Default.Text, themed.Text)
    }
}
