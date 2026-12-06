package com.bivaydi.premium.core.vehicle.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRedirectPolicyTest {
    private val own = "com.bivaydi.premium"
    private val byd = "com.byd.launcher"
    private val home = "com.byd.launcher.Launcher"
    private val other = "com.spotify.music"

    private fun policy(classes: Set<String> = emptySet()) = HomeRedirectPolicy(own, setOf(byd), classes)

    /** Olayı "şimdi" gelmiş gibi işler. */
    private fun HomeRedirectPolicy.fg(t: Long, pkg: String, cls: String? = null) =
        onForeground(HomeRedirectPolicy.Event(t, pkg, cls), nowMs = t + 100)

    @Test fun launcherAfterOtherAppRedirects() {
        val p = policy()
        assertFalse(p.fg(1_000, other))
        assertTrue(p.fg(10_000, byd))
    }

    @Test fun launcherAfterOwnAppRedirects() {
        val p = policy()
        assertFalse(p.fg(1_000, own))
        assertTrue(p.fg(10_000, byd))
    }

    @Test fun firstEventLauncherRedirects() {
        assertTrue(policy().fg(5_000, byd))
    }

    @Test fun nonLauncherNeverRedirects() {
        val p = policy()
        assertFalse(p.fg(1_000, other))
        assertFalse(p.fg(2_000, own))
        assertFalse(p.fg(3_000, "com.android.settings"))
    }

    @Test fun doublePressWithinThreeSecondsReachesBydHome() {
        val p = policy()
        p.fg(1_000, other)
        assertTrue(p.fg(10_000, byd))      // 1. basış → bivaydi
        assertFalse(p.fg(10_300, own))     // bivaydi öne geldi
        assertFalse(p.fg(12_000, byd))     // 2. basış (2 sn sonra) → BYD ana ekranı kalır
    }

    @Test fun escapeIsConsumedOnce() {
        val p = policy()
        p.fg(1_000, other)
        assertTrue(p.fg(10_000, byd))
        p.fg(10_300, own)
        assertFalse(p.fg(12_000, byd))     // kaçış kullanıldı
        p.fg(20_000, other)
        assertTrue(p.fg(30_000, byd))      // sonraki normal basış yine yönlendirir
    }

    @Test fun secondPressAfterEscapeWindowRedirectsAgain() {
        val p = policy()
        p.fg(1_000, other)
        assertTrue(p.fg(10_000, byd))
        p.fg(10_300, own)
        assertTrue(p.fg(13_500, byd))      // 3,5 sn sonra → yeni basış sayılır
    }

    @Test fun launcherAlreadyInFrontIsIgnored() {
        val p = policy()
        p.fg(1_000, other)
        p.fg(10_000, byd)
        p.fg(10_300, own)
        assertFalse(p.fg(12_000, byd))     // kaçış
        assertFalse(p.fg(20_000, byd))     // ana ekrandayken yinelenen RESUMED
    }

    @Test fun debounceWithoutEscape() {
        val p = HomeRedirectPolicy(own, setOf(byd), escapeWindowMs = 0)
        p.fg(1_000, other)
        assertTrue(p.fg(10_000, byd))
        p.fg(10_200, own)
        assertFalse(p.fg(11_000, byd))     // 1,0 sn < 1,5 sn
        p.fg(11_200, own)
        assertTrue(p.fg(12_000, byd))      // 2,0 sn ≥ 1,5 sn
    }

    @Test fun selfLaunchedLauncherIsNotRedirected() {
        val p = policy()
        p.fg(1_000, own)
        p.noteSelfLaunchedLauncher(5_000)
        assertFalse(p.fg(5_200, byd))
        p.fg(9_000, other)
        assertTrue(p.fg(15_000, byd))      // bastırma bir kez
    }

    @Test fun staleEventsOnlyUpdateState() {
        val p = policy()
        assertFalse(p.onForeground(HomeRedirectPolicy.Event(1_000, byd), nowMs = 20_000))
        assertEquals(byd, p.foregroundPackage)
    }

    @Test fun duplicateEventsFromOverlappingQueriesAreIgnored() {
        val p = policy()
        p.fg(1_000, other)
        assertTrue(p.fg(10_000, byd))
        // Örtüşen sorgu aynı olayları yeniden verir.
        assertFalse(p.fg(1_000, other))
        assertFalse(p.fg(10_000, byd))
        assertEquals(byd, p.foregroundPackage)
    }

    @Test fun sameTimestampDifferentPackagesBothProcessed() {
        val p = policy()
        p.fg(1_000, other)
        assertTrue(p.fg(1_000, byd))
    }

    @Test fun recentsActivityOfLauncherDoesNotRedirectWhenClassKnown() {
        val p = policy(setOf(home))
        p.fg(1_000, other)
        assertFalse(p.fg(5_000, byd, "com.byd.launcher.RecentsActivity"))
        assertTrue(p.fg(9_000, byd, home))  // son uygulamalardan ana ekrana
    }

    @Test fun unknownClassFallsBackToPackageMatch() {
        val p = policy(setOf(home))
        p.fg(1_000, other)
        assertTrue(p.fg(5_000, byd, null))
    }

    @Test fun ownPackageIsNeverALauncher() {
        val p = HomeRedirectPolicy(own, setOf(own, ""))
        assertFalse(p.hasLauncher)
        assertFalse(p.fg(1_000, own))
    }
}

class HomeLauncherParserTest {
    private val own = "com.bivaydi.premium"

    @Test fun parsesBriefOutput() {
        val out = "priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=true\ncom.byd.launcher/.Launcher\n"
        assertEquals("com.byd.launcher", HomeLauncherParser.parseResolveActivity(out, own))
    }

    @Test fun parsesFullClassName() {
        assertEquals(
            "com.android.launcher3",
            HomeLauncherParser.parseResolveActivity("com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher", own),
        )
    }

    @Test fun rejectsResolverNoneAndSelf() {
        assertEquals(null, HomeLauncherParser.parseResolveActivity("No activity found", own))
        assertEquals(null, HomeLauncherParser.parseResolveActivity("android/com.android.internal.app.ResolverActivity", own))
        assertEquals(null, HomeLauncherParser.parseResolveActivity("com.android.settings/.FallbackHome", own))
        assertEquals(null, HomeLauncherParser.parseResolveActivity("$own/.MainActivity", own))
        assertEquals(null, HomeLauncherParser.parseResolveActivity("", own))
        assertEquals(null, HomeLauncherParser.parseResolveActivity(null, own))
        assertEquals(null, HomeLauncherParser.parseResolveActivity("Error: something; rm -rf /x/y", own))
    }

    @Test fun candidateFilter() {
        assertTrue(HomeLauncherParser.isCandidate("com.byd.launcher", own))
        assertFalse(HomeLauncherParser.isCandidate("android", own))
        assertFalse(HomeLauncherParser.isCandidate(own, own))
        assertFalse(HomeLauncherParser.isCandidate(null, own))
    }
}
