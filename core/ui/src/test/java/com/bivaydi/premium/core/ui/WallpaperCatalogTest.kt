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

    /** Gerçek varlıklar: 20 özgün + 25 HMI Kit çifti (50), her birinin karşı tonda eşi var, boyut bütçesi tutuyor. */
    @Test fun bundledAssetsAreConsistent() {
        val dir = listOf(File("src/main/assets/wallpapers"), File("core/ui/src/main/assets/wallpapers")).firstOrNull { it.isDirectory }
        assertNotNull("assets/wallpapers bulunamadı", dir)
        val cat = WallpaperCatalog.parse(File(dir, "wallpapers.json").readText())
        assertEquals(70, cat.items.size)
        assertEquals(70, cat.items.map { it.id }.toSet().size)
        assertEquals(20, cat.items.count { it.collection == WallpaperInfo.ORIGINAL })
        assertEquals(50, cat.items.count { it.collection == WallpaperInfo.HMI_KIT })
        assertEquals(listOf(WallpaperInfo.ORIGINAL, WallpaperInfo.HMI_KIT), cat.collections)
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
        // Bütçe: özgün 20 ≈ 1,2 MB + HMI Kit 50 ≈ 1,3 MB (WebP q85, 1920×1080).
        assertTrue("toplam > 4 MB", total <= 4L * 1024 * 1024)
        assertTrue(cat.info(cat.defaultDark)!!.dark)
        assertTrue(!cat.info(cat.defaultLight)!!.dark)
    }

    /** HMI Kit: gündüz/gece çifti tek küçük resim; arayüz tonuna uyan üye gösterilir, eşi de "seçili" sayılır. */
    @Test fun hmiPairsCollapseInPicker() {
        val json = """
            {"version":2,"default":"wp01","defaultLight":"wp17","wallpapers":[
              {"id":"wp01","name":"Gece Mavisi","dark":true,"pair":"wp17","accent":"#2357EB"},
              {"id":"wp17","name":"Boğaz Sabahı","dark":false,"pair":"wp01","accent":"#577C9E"},
              {"id":"hmi01d","name":"Satürn Halkaları · Gündüz","dark":false,"pair":"hmi01n","accent":"#5A8FFF","collection":"HMI Kit","style":"space"},
              {"id":"hmi01n","name":"Satürn Halkaları · Gece","dark":true,"pair":"hmi01d","accent":"#4490ED","collection":"HMI Kit","style":"space"}
            ]}
        """.trimIndent()
        val cat = WallpaperCatalog.parse(json)
        assertEquals(listOf("hmi01n"), cat.pickerItems(WallpaperInfo.HMI_KIT, darkUi = true).map { it.id })
        assertEquals(listOf("hmi01d"), cat.pickerItems(WallpaperInfo.HMI_KIT, darkUi = false).map { it.id })
        assertEquals(2, cat.pickerItems(WallpaperInfo.ORIGINAL, darkUi = true).size)
        val night = cat.info("hmi01n")!!
        assertTrue(cat.isSelected(night, "hmi01d"))
        assertEquals("Satürn Halkaları", night.baseName)
        assertEquals("space", night.style)
        // Otomatik gece/gündüz: gündüz seçiliyken gece arayüzünde eşi
        assertEquals("hmi01n", cat.effective("hmi01d", auto = true, darkUi = true)!!.id)
        // Eski girdiler: koleksiyon "Özgün", kategori yok
        assertEquals(WallpaperInfo.ORIGINAL, cat.info("wp01")!!.collection)
        assertNull(cat.info("wp01")!!.style)
    }
}
