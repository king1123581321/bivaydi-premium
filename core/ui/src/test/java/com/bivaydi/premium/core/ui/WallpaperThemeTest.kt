package com.bivaydi.premium.core.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WallpaperThemeTest {
    private val json = """
        {"version":2,"default":"wp01","defaultLight":"wp17","wallpapers":[
          {"id":"wp01","name":"Gece Mavisi","dark":true,"pair":"wp17","accent":"#2357EB",
           "theme":{"accent":"#3D7BFF","accent2":"#7D7AFF","cardTint":"#16244A","cardTintAmount":0.9,
                    "cardOpacity":0.5,"glassTint":"#2357EB","glassTintAmount":0.1,"contrast":0.04,"buttonStyle":"liquid"}},
          {"id":"wp17","name":"Boğaz Sabahı","dark":false,"pair":"wp01","accent":"#577C9E"}
        ]}
    """.trimIndent()
    private val c = WallpaperCatalog.parse(json)

    @Test fun parsesAndClampsTheme() {
        val t = c.info("wp01")!!.theme!!
        assertEquals(Color(0xFF3D7BFF), t.accent)
        assertEquals(WallpaperTokens.ThemeTintMax, t.cardTintAmount, 1e-6f)
        assertEquals(0.85f, t.cardOpacity, 1e-6f)
        assertEquals("liquid", t.buttonStyle)
        // theme alanı olmayan eski girdi: tema yok (vurgudan türetilir).
        assertEquals(null, c.info("wp17")!!.theme)
    }

    @Test fun followOffOrNoWallpaperKeepsBase() {
        assertSame(ApplePalette.Dark, WallpaperTheme.themedPalette(ApplePalette.Dark, c.info("wp01"), follow = false))
        assertSame(ApplePalette.Dark, WallpaperTheme.themedPalette(ApplePalette.Dark, null, follow = true))
    }

    @Test fun semanticColorsNeverChange() {
        val out = WallpaperTheme.themedPalette(ApplePalette.Dark, c.info("wp01"), follow = true)
        assertEquals(ApplePalette.Dark.red, out.red)
        assertEquals(ApplePalette.Dark.green, out.green)
        assertEquals(ApplePalette.Dark.orange, out.orange)
        assertTrue(out.dark)
        assertFalse(out.blue == ApplePalette.Dark.blue)
    }

    @Test fun semanticHueAccentIsRejected() {
        assertTrue(WallpaperTheme.isSemanticHue(Color(0xFF30D158))) // yeşil
        assertTrue(WallpaperTheme.isSemanticHue(Color(0xFFFF9F0A))) // turuncu
        assertTrue(WallpaperTheme.isSemanticHue(Color(0xFFFF453A))) // kırmızı
        assertFalse(WallpaperTheme.isSemanticHue(Color(0xFF0A84FF)))
        assertEquals(ApplePalette.Dark.blue, WallpaperTheme.safeAccent(Color(0xFF30D158), true, ApplePalette.Dark.blue))
    }

    /** Gerçek katalog: 70 duvar kâğıdının hepsinde tema ve kategori var, vurgular anlam renklerinden ayrık. */
    @Test fun bundledThemesAreComplete() {
        val dir = listOf(File("src/main/assets/wallpapers"), File("core/ui/src/main/assets/wallpapers")).firstOrNull { it.isDirectory }
        assertNotNull(dir)
        val cat = WallpaperCatalog.parse(File(dir, "wallpapers.json").readText())
        assertEquals(70, cat.items.size)
        cat.items.forEach { w -> assertTrue("${w.id} kategorisi (${w.style}) bilinmiyor", w.style in WallpaperInfo.STYLES) }
        cat.items.forEach { w ->
            assertNotNull("${w.id} teması yok", w.theme)
            val t = w.theme!!
            assertFalse("${w.id} vurgusu anlam renginde", WallpaperTheme.isSemanticHue(t.accent))
            assertFalse("${w.id} ikincil vurgusu anlam renginde", WallpaperTheme.isSemanticHue(t.accent2))
            assertTrue(ButtonStyle.entries.any { it.id == t.buttonStyle })
        }
    }

    @Test fun quickCleanText() {
        assertEquals("Temizlik zaten sürüyor", QuickCleanText.result(null))
        assertEquals("Bellek zaten rahat", QuickCleanText.result(1000))
        assertEquals("≈ 180 MB boşaldı", QuickCleanText.result(180L * 1024 * 1024 + 5))
        assertEquals("≈ 1,5 GB boşaldı", QuickCleanText.result(1536L * 1024 * 1024))
    }
}
