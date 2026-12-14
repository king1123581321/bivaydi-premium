package com.bivaydi.premium.mapsource

import com.bivaydi.premium.feature.navigation.DiPlayCardReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiPlayCardTextTest {
    @Test fun oldVersionAsksForUpdateWithVersion() {
        val (t, d) = DiPlayCardText.of(DiPlayCardReason.NOT_AVAILABLE, true, "0.2.6", hasEmbedService = false, lastError = null)
        assertEquals("DiPlay güncellemesi gerekiyor", t)
        assertTrue("0.2.6" in d && "Share the live map" in d)
    }

    @Test fun sharingDisabledError() {
        assertEquals("DiPlay'de harita paylaşımı kapalı",
            DiPlayCardText.of(DiPlayCardReason.NOT_STREAMING, true, "1.0", true, "disabled").first)
    }

    @Test fun notInstalled() {
        assertEquals("DiPlay kurulu değil", DiPlayCardText.of(DiPlayCardReason.NOT_AVAILABLE, false, null, false, null).first)
    }
}
