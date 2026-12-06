package com.bivaydi.premium.core.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WallpaperCatalogTest {
    private val json = """
        {"version":1,"default":"wp01","defaultLight":"wp17","wallpapers":[
          {"id":"wp01","name":"Gece Mavisi","dark":true,"pair":"wp20","accent":"#2357EB"},
          {"id":"wp05","name":"Boğaz Sisi","dark":true,"pair":"wp17","accent":"#54C8EB"},
          {"id":"wp09","name":"Grafit","dark":true,"accent":"#81ADEB"},
          {"id":"wp17","name":"Boğaz Sabahı","dark":false,"pair":"wp05","accent":"#577C9E"},
          {"id":"wp20","name":"Buzul","dark":false,"pair":"wp14","accent":"#577D9E"}
        ]}
    """.trimIndent()

    private val c = WallpaperCatalog.parse(json)

    @Test fun parsesEntriesAndDefaults() {
        assertEquals(5, c.items.size)
        assertEquals("wp01", c.defaultDark)
        assertEquals("wp17", c.defaultLight)
        assertEquals(Color(0xFF2357EB), c.info("wp01")!!.accent)
        assertNull(c.info("wp09")!!.pair)
    }

    @Test fun noneMeansNoWallpaper() {
        assertNull(c.effective(WallpaperStore.NONE, auto = true, darkUi = true))
    }

    @Test fun autoPicksPairWhenToneDiffers() {
        assertEquals("wp01", c.effective("wp01", auto = true, darkUi = true)!!.id)
        assertEquals("wp20", c.effective("wp01", auto = true, darkUi = false)!!.id)
        assertEquals("wp05", c.effective("wp17", auto = true, darkUi = true)!!.id)
    }

    @Test fun autoFallsBackToDefaultOfRightTone() {
        // Grafit'in eşi yok → gündüzde varsayılan açık
        assertEquals("wp17", c.effective("wp09", auto = true, darkUi = false)!!.id)
        // Buzul'un eşi katalogda yok (wp14) → gecede varsayılan koyu
        assertEquals("wp01", c.effective("wp20", auto = true, darkUi = true)!!.id)
    }

    @Test fun manualKeepsSelection() {
        assertEquals("wp01", c.effective("wp01", auto = false, darkUi = false)!!.id)
    }

    @Test fun unknownIdFallsBackToDefault() {
        assertEquals("wp01", c.effective("wp99", auto = false, darkUi = true)!!.id)
    }

    @Test fun brokenJsonIsEmpty() {
        assertTrue(WallpaperCatalog.parse("{").items.isEmpty())
        assertNull(WallpaperCatalog.Empty.effective("wp01", auto = true, darkUi = true))
    }

    /** Gerçek varlıklar: 20 duvar kâğıdı, her birinin karşı tonda eşi var, boyut bütçesi tutuyor. */
    @Test fun bundledAssetsAreConsistent() {
        val dir = listOf(File("src/main/assets/wallpapers"), File("core/ui/src/main/assets/wallpapers")).firstOrNull { it.isDirectory }
        assertNotNull("assets/wallpapers bulunamadı", dir)
        val cat = WallpaperCatalog.parse(File(dir, "wallpapers.json").readText())
        assertEquals(20, cat.items.size)
        assertEquals(20, cat.items.map { it.id }.toSet().size)
        var total = 0L
        cat.items.forEach { w ->
            val pair = cat.info(w.pair)
            assertNotNull("${w.id} eşi yok", pair)
            assertNotEquals("${w.id} eşi aynı tonda", w.dark, pair!!.dark)
            val f = File(dir, "${w.id}.webp")
            assertTrue("${w.id}.webp yok", f.isFile)
            assertTrue("${w.id}.webp > 160 KB", f.length() <= 160 * 1024)
            total += f.length()
        }
        assertTrue("toplam > 3 MB", total <= 3L * 1024 * 1024)
        assertTrue(cat.info(cat.defaultDark)!!.dark)
        assertTrue(!cat.info(cat.defaultLight)!!.dark)
    }
}
