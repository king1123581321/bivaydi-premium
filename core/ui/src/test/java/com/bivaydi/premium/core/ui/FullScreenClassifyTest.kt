package com.bivaydi.premium.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FullScreenClassifyTest {
    private fun c(
        enabled: Boolean = true, multi: Boolean = false, status: Boolean = false, nav: Boolean = false,
        w: Int = 1920, h: Int = 1080, dw: Int = 1920, dh: Int = 1080,
    ) = FullScreen.classify(enabled, multi, status, nav, w, h, dw, dh)

    @Test fun offWhenDisabled() = assertEquals(FullScreenStatus.Off, c(enabled = false, status = true))

    @Test fun hiddenWhenWindowCoversDisplayAndBarsInvisible() = assertEquals(FullScreenStatus.Hidden, c())

    @Test fun smallRoundingDifferenceIsIgnored() = assertEquals(FullScreenStatus.Hidden, c(h = 1077))

    @Test fun blockedWhenBarsStillReportedVisible() {
        assertEquals(FullScreenStatus.Blocked, c(status = true))
        assertEquals(FullScreenStatus.Blocked, c(nav = true))
    }

    @Test fun blockedWhenSystemKeepsAreaForItsOwnBars() {
        // BYD üst (≈56px) + alt (≈96px) çubukları ayrı pencere: uygulama penceresi kısalır, inset görünmez.
        assertEquals(FullScreenStatus.Blocked, c(h = 1080 - 56 - 96))
        assertEquals(FullScreenStatus.Blocked, c(w = 1800))
    }

    @Test fun portraitDisplay() {
        assertEquals(FullScreenStatus.Hidden, c(w = 1080, h = 1920, dw = 1080, dh = 1920))
        assertEquals(FullScreenStatus.Blocked, c(w = 1080, h = 1800, dw = 1080, dh = 1920))
    }

    @Test fun multiWindowIsNotReportedAsBlocked() = assertEquals(FullScreenStatus.MultiWindow, c(multi = true, h = 500))

    @Test fun notLaidOutYetIsChecking() {
        assertEquals(FullScreenStatus.Checking, c(w = 0, h = 0))
        assertEquals(FullScreenStatus.Checking, c(dw = 0, dh = 0))
    }
}
