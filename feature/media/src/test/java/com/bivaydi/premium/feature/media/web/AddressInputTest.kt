package com.bivaydi.premium.feature.media.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddressInputTest {
    @Test fun keepsHttpUrls() {
        assertEquals("https://example.com/a", AddressInput.resolve("https://example.com/a"))
        assertEquals("http://x.org", AddressInput.resolve("  http://x.org "))
    }

    @Test fun rejectsOtherSchemes() {
        assertNull(AddressInput.resolve("intent://scan/#Intent;end"))
        assertNull(AddressInput.resolve("file:///sdcard/a.html"))
        assertNull(AddressInput.resolve("   "))
    }

    @Test fun hostsGetHttps() {
        assertEquals("https://youtube.com", AddressInput.resolve("youtube.com"))
        assertEquals("https://www.sahibinden.com/ilan", AddressInput.resolve("www.sahibinden.com/ilan"))
    }

    @Test fun localAddressesUseHttp() {
        assertEquals("http://192.168.1.10:8080", AddressInput.resolve("192.168.1.10:8080"))
    }

    @Test fun wordsBecomeSearch() {
        assertEquals(true, AddressInput.resolve("hava durumu istanbul")!!.startsWith("https://www.google.com/search?q="))
    }
}
