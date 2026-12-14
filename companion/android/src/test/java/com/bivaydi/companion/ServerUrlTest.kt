package com.bivaydi.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerUrlTest {
    @Test fun `şema yoksa https eklenir, yol ve parça atılır`() {
        assertEquals("https://1-2-3-4.sslip.io", ServerUrl.normalize("1-2-3-4.sslip.io"))
        assertEquals("https://ornek.sslip.io", ServerUrl.normalize(" HTTPS://Ornek.sslip.io/#durum "))
        assertEquals("https://ornek.com:8443", ServerUrl.normalize("https://ornek.com:8443/"))
        assertEquals("https://ornek.com", ServerUrl.normalize("ornek.com:443"))
    }

    @Test fun `http, kullanıcı bilgisi ve bozuk adres reddedilir`() {
        assertNull(ServerUrl.normalize("http://ornek.com"))
        assertNull(ServerUrl.normalize("https://kullanici@ornek.com"))
        assertNull(ServerUrl.normalize("ftp://ornek.com"))
        assertNull(ServerUrl.normalize("localhost"))
        assertNull(ServerUrl.normalize("ornek.com:99999"))
        assertNull(ServerUrl.normalize(""))
        assertNull(ServerUrl.normalize(null))
    }

    @Test fun `aynı köken denetimi alt alan adı hilesini yakalar`() {
        val o = "https://ornek.sslip.io"
        assertTrue(ServerUrl.sameOrigin(o, "https://ornek.sslip.io/#nobetci"))
        assertTrue(ServerUrl.sameOrigin(o, "https://ornek.sslip.io"))
        assertFalse(ServerUrl.sameOrigin(o, "https://ornek.sslip.io.saldirgan.com/"))
        assertFalse(ServerUrl.sameOrigin(o, "https://maps.apple.com/?ll=1,2"))
    }
}
