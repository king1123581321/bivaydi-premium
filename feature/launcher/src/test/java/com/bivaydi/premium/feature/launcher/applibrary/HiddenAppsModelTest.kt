package com.bivaydi.premium.feature.launcher.applibrary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HiddenAppsModelTest {
    private fun app(pkg: String, label: String = pkg) = AppEntry(pkg, "Main", label)

    @Test fun visibleRemovesHiddenKeepsOrder() {
        val apps = listOf(app("a"), app("b"), app("c"))
        assertEquals(listOf("a", "c"), HiddenApps.visible(apps, setOf("b", "gone")).map { it.packageName })
        assertEquals(apps, HiddenApps.visible(apps, emptySet()))
        assertEquals(listOf("b"), HiddenApps.hiddenEntries(apps, setOf("b", "gone")).map { it.packageName })
    }

    @Test fun hiddenRealAppDoesNotReappearAsWebTile() {
        val tiles = WebApps.tiles(emptyList()) // hepsi sanal
        val vis = HiddenApps.visibleTiles(tiles, setOf("com.google.android.youtube"))
        assertFalse(vis.any { it.webTarget == WebApps.YOUTUBE })
        assertEquals(tiles.size - 1, vis.size)
    }

    @Test fun pinValidation() {
        assertTrue(PinHash.isValid("1234"))
        assertTrue(PinHash.isValid("123456"))
        assertFalse(PinHash.isValid("123"))
        assertFalse(PinHash.isValid("1234567"))
        assertFalse(PinHash.isValid("12a4"))
        assertNull(PinHash.record("12"))
    }

    @Test fun pinSaltedHashVerifies() {
        val r1 = PinHash.record("4821")!!
        val r2 = PinHash.record("4821")!!
        assertNotEquals("tuz her seferinde farklı", r1, r2)
        assertFalse("düz PIN saklanmaz", r1.contains("4821"))
        assertTrue(PinHash.verify("4821", r1))
        assertTrue(PinHash.verify("4821", r2))
        assertFalse(PinHash.verify("4822", r1))
        assertFalse(PinHash.verify("4821", null))
        assertFalse(PinHash.verify("4821", "bozuk"))
        assertFalse(PinHash.verify("4821", "v1\$zz\$00"))
    }

    @Test fun airPlayReceiverDetection() {
        assertNull(AirPlayReceivers.find(listOf(app("com.spotify.music", "Spotify"))))
        val byLabel = app("com.example.mirror", "My AirScreen Receiver")
        assertEquals(byLabel, AirPlayReceivers.find(listOf(app("x"), byLabel)))
        val known = app("com.waxrain.airplaydmr", "AirReceiver")
        assertEquals(known, AirPlayReceivers.find(listOf(byLabel, known)))
        assertTrue(AirPlayReceivers.matches("p", "AIRPLAY alıcı"))
        assertNull(AirPlayReceivers.find(listOf(AirPlayReceivers.tile())))
    }
}
