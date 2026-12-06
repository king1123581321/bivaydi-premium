package com.bivaydi.premium.core.vehicle.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StoragePolicyTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 400 * day
    private val ext = "/storage/emulated/0"
    private val own = listOf("/data/user/0/com.bivaydi.premium/cache", "$ext/Android/data/com.bivaydi.premium/files/dashcam")
    private val mb = 1024L * 1024

    @Test fun safePathFilter() {
        assertTrue(StoragePolicy.isSafeToDelete("/data/user/0/com.bivaydi.premium/cache/vod_img/a", own, ext))
        assertFalse(StoragePolicy.isSafeToDelete("/data/user/0/com.bivaydi.premium/cache", own, ext))
        assertFalse(StoragePolicy.isSafeToDelete("/data/user/0/com.bivaydi.premium/cache/../files/settings.xml", own, ext))
        assertFalse(StoragePolicy.isSafeToDelete("/data/user/0/com.other/cache/x", own, ext))
        assertTrue(StoragePolicy.isSafeToDelete("$ext/Download/old.apk", own, ext))
        assertTrue(StoragePolicy.isSafeToDelete("$ext/Download/sub/empty", own, ext))
        assertFalse(StoragePolicy.isSafeToDelete("$ext/Download", own, ext))
        assertFalse(StoragePolicy.isSafeToDelete("$ext/DCIM", own, ext))
        assertFalse(StoragePolicy.isSafeToDelete(ext, own, ext))
        assertFalse(StoragePolicy.isSafeToDelete("$ext/Android/data/com.other/cache/x", own, ext))
        assertFalse(StoragePolicy.isSafeToDelete("$ext/Android/obb/com.game/main.obb", own, ext))
        assertTrue(StoragePolicy.isSafeToDelete("$ext/Android/data/com.bivaydi.premium/files/dashcam/a.mp4", own, ext))
        assertFalse(StoragePolicy.isSafeToDelete("/system/app/x.apk", own, ext))
        assertFalse(StoragePolicy.isSafeToDelete("", own, ext))
        val csv = "$ext/Android/data/com.bivaydi.premium/files/dashcam/events.csv"
        assertFalse(StoragePolicy.isSafeToDelete(csv, own, ext, protectedRoots = listOf(csv)))
        assertTrue(StoragePolicy.isUserMedia("$ext/DCIM/Camera/a.jpg", ext))
        assertFalse(StoragePolicy.isUserMedia("$ext/Download/a.jpg", ext))
    }

    @Test fun apkFamilies() {
        assertEquals("bivaydi-premium", StoragePolicy.apkFamily("bivaydi-premium-release (2).apk"))
        assertEquals("bivaydi-premium", StoragePolicy.apkFamily("bivaydi-premium-release.apk"))
        assertEquals("bivaydi-premium", StoragePolicy.apkFamily("bivaydi-premium-1.4.apk"))
        assertEquals("spotify", StoragePolicy.apkFamily("Spotify_8.9.10.apk"))
        assertEquals("oldgame", StoragePolicy.apkFamily("OldGame-1.0.apk"))
    }

    @Test fun oldApks_keepNewestPerFamily() {
        val files = listOf(
            FileMeta("$ext/Download/bivaydi-premium-release.apk", 12 * mb, now - 10 * day),
            FileMeta("$ext/Download/bivaydi-premium-release (1).apk", 12 * mb, now - 2 * day),
            FileMeta("$ext/Download/bivaydi-premium-release (2).apk", 12 * mb, now - 5 * day),
            FileMeta("$ext/Download/Spotify_8.9.apk", 40 * mb, now - 5 * day),
            FileMeta("$ext/Download/OldGame-1.0.apk", 90 * mb, now - 60 * day),
            FileMeta("$ext/Download/notes.pdf", mb, now - 60 * day),
        )
        val items = StoragePolicy.oldApks(files, now)
        assertEquals(5, items.size)
        val newest = items.first { it.name == "bivaydi-premium-release (1).apk" }
        assertFalse(newest.selectable)
        val sel = StorageSelection.defaults(items)
        assertEquals(
            setOf("$ext/Download/bivaydi-premium-release.apk", "$ext/Download/bivaydi-premium-release (2).apk", "$ext/Download/OldGame-1.0.apk"),
            sel,
        )
        assertFalse(items.first { it.name.startsWith("Spotify") }.selectable)
    }

    @Test fun partialDownloadsOnlyWhenStale() {
        val files = listOf(
            FileMeta("$ext/Download/a.crdownload", mb, now - 2 * day),
            FileMeta("$ext/Download/b.part", mb, now - 60 * 60 * 1000),
            FileMeta("$ext/Download/c.pdf", mb, now - 2 * day),
        )
        assertEquals(listOf("a.crdownload"), StoragePolicy.partialDownloads(files, now).map { it.name })
    }

    @Test fun largeFiles_onlyStaleAndNeverAutoSelected() {
        val files = listOf(
            FileMeta("$ext/Movies/film.mkv", 150 * mb, now - 40 * day, now - 40 * day),
            FileMeta("$ext/Download/iso.img", 300 * mb, now - 40 * day, now - 40 * day),
            FileMeta("$ext/Download/recent.mkv", 300 * mb, now - 40 * day, now - 5 * day),
            FileMeta("$ext/Download/small.bin", 50 * mb, now - 40 * day, now - 40 * day),
        )
        val items = StoragePolicy.largeFiles(files, now, ext)
        assertEquals(listOf("iso.img", "film.mkv"), items.map { it.name })
        assertTrue(StorageSelection.defaults(items).isEmpty())
        val on = StorageSelection.toggleCategory(emptySet(), items, StorageCategory.LARGE_FILES, true)
        assertEquals(setOf("$ext/Download/iso.img"), on) // Movies kişisel klasör: elle seçilir
    }

    @Test fun duplicates_keepNewest_skipSmallAndUnique() {
        val a = FileMeta("$ext/DCIM/a.jpg", 2 * mb, 1)
        val b = FileMeta("$ext/Download/b.jpg", 2 * mb, 3)
        val c = FileMeta("$ext/Download/c.jpg", 2 * mb, 2)
        val d = FileMeta("$ext/Download/d.jpg", 2 * mb, 4)
        val e = FileMeta("$ext/Download/e.jpg", 500 * 1024, 5)
        val f = FileMeta("$ext/Download/f.jpg", 500 * 1024, 6)
        val hashes = mapOf(a to "h1", b to "h1", c to "h1", d to "h2", e to "h1", f to "h1")
        val items = StoragePolicy.duplicates(listOf(a, b, c, d, e, f), ext) { hashes[it] }
        assertEquals(setOf(a.path, b.path, c.path), items.map { it.path }.toSet())
        val keeper = items.first { it.path == b.path }
        assertFalse(keeper.selectable)
        assertEquals(1, items.map { it.group }.distinct().size)
        val on = StorageSelection.toggleCategory(emptySet(), items, StorageCategory.DUPLICATES, true)
        assertEquals(setOf(c.path), on) // a kişisel (DCIM) → elle; b korunan en yeni
        val manual = StorageSelection.toggleItem(on, items.first { it.path == a.path }, true)
        assertEquals(setOf(a.path, c.path), manual)
        assertEquals(manual, StorageSelection.toggleItem(manual, keeper, true)) // korunan seçilemez
    }

    @Test fun partialHash_detectsSameAndDifferentContent() {
        val dir = java.nio.file.Files.createTempDirectory("bvhash").toFile()
        try {
            val big = ByteArray(300 * 1024) { (it % 251).toByte() }
            val f1 = File(dir, "1.bin").apply { writeBytes(big) }
            val f2 = File(dir, "2.bin").apply { writeBytes(big) }
            val f3 = File(dir, "3.bin").apply { writeBytes(big.copyOf().also { it[it.size - 1] = 7 }) }
            val f4 = File(dir, "4.bin").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            assertEquals(StoragePolicy.partialHash(f1), StoragePolicy.partialHash(f2))
            assertNotEquals(StoragePolicy.partialHash(f1), StoragePolicy.partialHash(f3))
            assertTrue(StoragePolicy.partialHash(f4) != null)
            assertNull(StoragePolicy.partialHash(File(dir, "missing.bin")))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun recordingsOnlyOldMediaAndNeedConfirm() {
        val files = listOf(
            FileMeta("$ext/Android/data/com.bivaydi.premium/files/dashcam/old.mp4", 80 * mb, now - 40 * day),
            FileMeta("$ext/Android/data/com.bivaydi.premium/files/dashcam/new.mp4", 80 * mb, now - 3 * day),
            FileMeta("$ext/Android/data/com.bivaydi.premium/files/sentry/events.csv", 1024, now - 90 * day),
        )
        val items = StoragePolicy.oldRecordings(files, now)
        assertEquals(listOf("old.mp4"), items.map { it.name })
        assertTrue(StorageSelection.defaults(items).isEmpty())
        assertTrue(StorageCategory.RECORDINGS.needsConfirm)
    }

    @Test fun categorySelectionAndBytes() {
        val items = listOf(
            StorageItem("/c/a", "a", 10 * mb, 0, StorageCategory.APP_CACHE, isDirectory = true, fileCount = 40),
            StorageItem("/c/b", "b", 5 * mb, 0, StorageCategory.APP_CACHE),
            StorageItem("$ext/Download/x.apk", "x.apk", 20 * mb, 0, StorageCategory.OLD_DOWNLOADS),
            StorageItem("$ext/Download/big.iso", "big.iso", 200 * mb, 0, StorageCategory.LARGE_FILES),
            StorageItem("", "Spotify", 70 * mb, 0, StorageCategory.OTHER_APP_CACHES, selectable = false, packageName = "com.spotify.music"),
        )
        var sel = StorageSelection.defaults(items)
        assertEquals(35 * mb, StorageSelection.selectedBytes(sel, items))
        assertEquals(true, StorageSelection.categoryState(sel, items, StorageCategory.APP_CACHE))
        sel = StorageSelection.toggleItem(sel, items[1], false)
        assertNull(StorageSelection.categoryState(sel, items, StorageCategory.APP_CACHE))
        sel = StorageSelection.toggleCategory(sel, items, StorageCategory.APP_CACHE, false)
        assertEquals(false, StorageSelection.categoryState(sel, items, StorageCategory.APP_CACHE))
        sel = StorageSelection.toggleCategory(sel, items, StorageCategory.OTHER_APP_CACHES, true)
        assertEquals(20 * mb, StorageSelection.selectedBytes(sel, items)) // bilgi öğeleri seçilemez
        assertEquals(false, StorageSelection.categoryState(sel, items, StorageCategory.OTHER_APP_CACHES))
    }

    @Test fun weeklySuggestionAndSchedule() {
        val r1 = StorageHabits.CleanRecord(now - 10 * day, setOf(StorageCategory.APP_CACHE), 30 * mb, false)
        val r2 = StorageHabits.CleanRecord(now - 3 * day, setOf(StorageCategory.OLD_DOWNLOADS), 30 * mb, false)
        val auto = StorageHabits.CleanRecord(now - 1 * day, setOf(StorageCategory.APP_CACHE), 300 * mb, true)
        assertTrue(StorageHabits.suggestWeekly(listOf(r1, r2), now, autoEnabled = false))
        assertFalse(StorageHabits.suggestWeekly(listOf(r1, r2), now, autoEnabled = true))
        assertFalse(StorageHabits.suggestWeekly(listOf(r1, auto), now, autoEnabled = false))
        assertFalse(StorageHabits.suggestWeekly(listOf(r1, r2), now, autoEnabled = false, dismissedAtMs = now - day))
        assertEquals(listOf(r1, r2, auto), StorageHabits.decode(StorageHabits.encode(listOf(r1, r2, auto))))
        assertTrue(StorageHabits.shouldRunWeekly(true, 0, now, driving = false))
        assertFalse(StorageHabits.shouldRunWeekly(true, 0, now, driving = true))
        assertFalse(StorageHabits.shouldRunWeekly(true, now - day, now, driving = false))
        assertFalse(StorageHabits.shouldRunWeekly(false, 0, now, driving = false))
    }

    @Test fun byteFormat() {
        assertEquals("1,2 GB", ByteFormat.human((1.2 * 1024 * mb).toLong()))
        assertEquals("312 MB", ByteFormat.human(312 * mb))
        assertEquals("0 MB", ByteFormat.human(0))
    }
}
