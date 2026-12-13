package com.bivaydi.premium.feature.media.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDesktopTest {
    @Test fun derivesDesktopUaKeepingChromeVersion() {
        val m = "Mozilla/5.0 (Linux; Android 12; DiLink Build/SKQ1; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/119.0.6045.193 Mobile Safari/537.36"
        val d = WebDesktop.desktopUserAgent(m)
        assertEquals("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.6045.193 Safari/537.36", d)
        assertFalse("Android" in d || "Mobile" in d || "wv" in d)
    }

    @Test fun fallsBackWhenNoChrome() {
        assertTrue("Chrome/" in WebDesktop.desktopUserAgent("Foo/1.0"))
    }
}
