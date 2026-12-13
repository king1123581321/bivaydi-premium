package com.bivaydi.premium.feature.media.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleSignInTest {
    @Test fun detectsSignInHost() {
        assertTrue(GoogleSignIn.isSignInUrl("https://accounts.google.com/v3/signin/identifier?continue=x"))
        assertFalse(GoogleSignIn.isSignInUrl("https://www.google.com/search?q=accounts.google.com"))
        assertFalse(GoogleSignIn.isSignInUrl(null))
    }

    @Test fun detectsBlockedPageByUrlOrTitle() {
        assertTrue(GoogleSignIn.isBlockedPage("https://accounts.google.com/v3/signin/rejected?x=1", ""))
        assertTrue(GoogleSignIn.isBlockedPage("https://accounts.google.com/o/oauth2/auth?error=disallowed_useragent", null))
        assertTrue(GoogleSignIn.isBlockedPage("https://accounts.google.com/x", "Couldn't sign you in"))
        assertTrue(GoogleSignIn.isBlockedPage("https://accounts.google.com/x", "Oturum açılamadı"))
        assertFalse(GoogleSignIn.isBlockedPage("https://accounts.google.com/v3/signin/identifier", "Oturum açın - Google Hesapları"))
        assertFalse(GoogleSignIn.isBlockedPage("https://example.com/signin/rejected", ""))
    }

    @Test fun chromeTargetUsesContinueOrAccounts() {
        val t = GoogleSignIn.chromeTarget(
            "https://accounts.google.com/v3/signin/rejected?continue=https%3A%2F%2Fmail.google.com%2Fmail%2F&flowName=x",
        )
        assertEquals("https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmail.google.com%2Fmail%2F", t)
        assertEquals("https://accounts.google.com/", GoogleSignIn.chromeTarget("https://accounts.google.com/v3/signin/rejected"))
        assertEquals("https://accounts.google.com/", GoogleSignIn.chromeTarget("https://accounts.google.com/x?continue=javascript%3Aalert(1)"))
    }
}
