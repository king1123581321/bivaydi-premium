package com.bivaydi.premium.core.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Erişilebilirlik: paketlenen her tema (20 özgün + 50 HMI Kit), hem kendi tonunda hem karşı tonda (otomatik eş kapalı),
 * sürüşteki en kötü duvar kâğıdı pikseli üstündeki kartta birincil ve ikincil yazı ≥ 7:1; anlam renkleri değişmez;
 * gündüz camı yeterince opak.
 */
class ThemeContrastTest {
    private val catalog: WallpaperCatalog = run {
        val dir = listOf(File("src/main/assets/wallpapers"), File("core/ui/src/main/assets/wallpapers")).firstOrNull { it.isDirectory }
        assertNotNull("assets/wallpapers bulunamadı", dir)
        WallpaperCatalog.parse(File(dir, "wallpapers.json").readText())
    }

    @Test fun ratioEndpoints() {
        assertEquals(21f, ThemeContrast.ratio(Color.White, Color.Black), 0.01f)
        assertEquals(1f, ThemeContrast.ratio(Color.Gray, Color.Gray), 0.001f)
    }

    @Test fun everyThemeMeetsDriveContrast() {
        assertTrue(catalog.items.size >= 70)
        for (w in catalog.items) {
            for (base in listOf(ApplePalette.Dark, ApplePalette.Light)) {
                val p = WallpaperTheme.themedPalette(base, w, follow = true)
                val tone = if (base.dark) "gece" else "gündüz"
                val label = ThemeContrast.onDriveCard(p, p.label)
                val secondary = ThemeContrast.onDriveCard(p, p.secondaryLabel)
                assertTrue("${w.id} ($tone) birincil yazı $label:1 < 7:1", label >= WallpaperTokens.DriveTextContrast)
                assertTrue("${w.id} ($tone) ikincil yazı $secondary:1 < 7:1", secondary >= WallpaperTokens.DriveTextContrast)
                // Anlam renkleri sabit
                assertEquals(base.green, p.green)
                assertEquals(base.orange, p.orange)
                assertEquals(base.red, p.red)
                assertEquals(base.dark, p.dark)
                // Etkileşim rengi anlam renklerine kaymaz
                assertFalse("${w.id} vurgu anlam renginde", WallpaperTheme.isSemanticHue(p.blue))
                assertFalse("${w.id} ikincil vurgu anlam renginde", WallpaperTheme.isSemanticHue(p.indigo))
                if (!base.dark) {
                    assertTrue("${w.id} gündüz camı saydam", p.material.alpha >= WallpaperTokens.ThemeLightGlassMinAlpha - 0.005f)
                    assertTrue("${w.id} gündüz kartı saydam", p.surface.alpha >= WallpaperTokens.ThemeLightCardMinAlpha - 0.005f)
                }
            }
        }
    }

    /** Gösterge paleti de aynı garantiyi taşır (tasarımlar + Kadran Atölyesi bu paletten çözülür). */
    @Test fun clusterPaletteFollowsThemeAndStaysReadable() {
        for (w in catalog.items) {
            val p = ClusterTheme.palette(ApplePalette.Dark, w, follow = true)
            assertEquals(w.dark, p.dark)
            assertTrue(ThemeContrast.onDriveCard(p, p.secondaryLabel) >= WallpaperTokens.DriveTextContrast)
            assertEquals(WallpaperTheme.themedPalette(if (w.dark) ApplePalette.Dark else ApplePalette.Light, w, true).blue, p.blue)
        }
    }

    @Test fun lowContrastSecondaryIsLifted() {
        // Varsayılan gündüz ikincil yazısı (%60 gri) sürüş kartında 7:1'in altında: zorlama ile netleşir.
        assertTrue(ThemeContrast.onDriveCard(ApplePalette.Light, ApplePalette.Light.secondaryLabel) < 7f)
        val fixed = ThemeContrast.enforce(ApplePalette.Light)
        assertTrue(ThemeContrast.onDriveCard(fixed, fixed.secondaryLabel) >= 7f)
        assertEquals(ApplePalette.Light.blue, fixed.blue)
    }
}
