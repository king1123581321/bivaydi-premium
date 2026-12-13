package com.bivaydi.premium.feature.media.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadNamesTest {
    @Test fun safeFileNameStripsPathsAndControlChars() {
        assertEquals("rapor.pdf", DownloadNames.safeFileName("../../etc/rapor.pdf"))
        assertEquals("a_b.txt", DownloadNames.safeFileName("a:b.txt"))
        assertEquals("gizli", DownloadNames.safeFileName(".gizli"))
        assertEquals("indirme", DownloadNames.safeFileName("  "))
        assertEquals("indirme", DownloadNames.safeFileName(null))
    }

    @Test fun longNamesKeepExtension() {
        val n = DownloadNames.safeFileName("x".repeat(300) + ".zip")
        assertTrue(n.length <= 120)
        assertTrue(n.endsWith(".zip"))
    }

    @Test fun detectsApk() {
        assertTrue(DownloadNames.isApk("uygulama.APK", null))
        assertTrue(DownloadNames.isApk("dosya.bin", DownloadNames.APK_MIME))
        assertTrue(DownloadNames.isApk("paket.xapk", "application/octet-stream"))
        assertFalse(DownloadNames.isApk("belge.pdf", "application/pdf"))
    }

    @Test fun sizeText() {
        assertNull(DownloadNames.sizeText(-1))
        assertEquals("512 B", DownloadNames.sizeText(512))
        assertEquals("2 KB", DownloadNames.sizeText(2048))
        assertEquals("12,5 MB", DownloadNames.sizeText((12.5 * 1048576).toLong()))
    }
}
