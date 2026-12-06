package com.bivaydi.premium.core.vehicle.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartCleanPolicyTest {
    private val hour = 3_600_000L
    private val day = 24 * hour
    /** 100. günün başı (UTC) → saat 0. */
    private val now = 100 * day
    private val own = "com.bivaydi.premium"
    private fun ctx(driving: Boolean = false, fg: Set<String> = emptySet(), prot: Set<String> = emptySet()) =
        CleanContext(nowMs = now, driving = driving, hourOfDay = 0, foreground = fg, protectedPackages = prot)

    @Test fun neverTouch_systemBydProjectionAndOwn() {
        assertTrue(SmartCleanPolicy.isNeverTouch("com.byd.media", false))
        assertTrue(SmartCleanPolicy.isNeverTouch("com.android.chrome", false))
        assertTrue(SmartCleanPolicy.isNeverTouch("android", false))
        assertTrue(SmartCleanPolicy.isNeverTouch("com.google.android.gms", false))
        assertTrue(SmartCleanPolicy.isNeverTouch("com.shihab.diplay", false))
        assertTrue(SmartCleanPolicy.isNeverTouch("io.github.someone.overdrive", false))
        assertTrue(SmartCleanPolicy.isNeverTouch("cn.manstep.phonemirrorbox", false))
        assertTrue(SmartCleanPolicy.isNeverTouch("com.example.app", true))
        assertTrue(SmartCleanPolicy.isNeverTouch(own, false, own))
        assertTrue(SmartCleanPolicy.isNeverTouch("bad name; rm -rf /", false))
        assertFalse(SmartCleanPolicy.isNeverTouch("com.example.game", false))
        assertFalse(SmartCleanPolicy.isNeverTouch("com.androidx.fake", false)) // "com.android." öneki değil
    }

    @Test fun recentAppKept_oldAppTargeted_frequentRankedLower() {
        val recent = AppUsage("com.example.recent", lastUsedMs = now - 5 * 60_000)
        val old = AppUsage("com.example.old", lastUsedMs = now - 2 * day - 6 * hour)
        val frequent = AppUsage("com.example.frequent", lastUsedMs = now - 2 * day - 6 * hour, launchScore = 9.0)
        val plan = SmartCleanPolicy.plan(listOf(recent, frequent, old), ctx(), emptyMap(), own)
        assertEquals(listOf("com.example.old", "com.example.frequent"), plan.targets.map { it.packageName })
        assertTrue(plan.targets[0].score > 0.99)
        assertEquals(0.475, plan.targets[1].score, 0.01)
        assertTrue(plan.kept.any { it.packageName == "com.example.recent" })
    }

    @Test fun foregroundProtectedAndDrivingRulesKeepApps() {
        val longAgo = now - 5 * day
        val apps = listOf(
            AppUsage("com.example.fg", lastUsedMs = longAgo),
            AppUsage("com.example.music", lastUsedMs = longAgo),
            AppUsage("com.waze", lastUsedMs = longAgo),
            AppUsage("com.spotify.music", lastUsedMs = longAgo),
            AppUsage("com.example.podcast", lastUsedMs = longAgo, androidCategory = 1),
        )
        val driving = SmartCleanPolicy.plan(apps, ctx(driving = true, fg = setOf("com.example.fg"), prot = setOf("com.example.music")), emptyMap(), own)
        assertTrue(driving.targets.isEmpty())
        assertEquals("Sürüşte navigasyon korunur", driving.kept.first { it.packageName == "com.waze" }.reason)
        assertEquals("Ekranda açık", driving.kept.first { it.packageName == "com.example.fg" }.reason)

        val parked = SmartCleanPolicy.plan(apps, ctx(), emptyMap(), own)
        assertTrue(parked.targets.any { it.packageName == "com.waze" })
        assertTrue(parked.targets.any { it.packageName == "com.spotify.music" })
    }

    @Test fun navigationUsedRecentlyIsKeptEvenWhenParked() {
        val nav = AppUsage("com.waze", lastUsedMs = now - 20 * 60_000)
        val plan = SmartCleanPolicy.plan(listOf(nav), ctx(), emptyMap(), own)
        assertTrue(plan.targets.isEmpty())
        assertEquals("Navigasyon az önce kullanıldı", plan.kept.single().reason)
    }

    @Test fun learnedPenaltyLowersScore() {
        val app = AppUsage("com.example.old", lastUsedMs = now - 2 * day - 6 * hour)
        val noPen = SmartCleanPolicy.score(app, ctx(), null).score
        val p1 = SmartCleanPolicy.onReopened(null, now)
        assertEquals(0.35, p1.value, 1e-9)
        val p3 = SmartCleanPolicy.onReopened(SmartCleanPolicy.onReopened(p1, now), now)
        assertEquals(SmartCleanPolicy.PENALTY_MAX, p3.value, 1e-9)
        val withPen = SmartCleanPolicy.score(app, ctx(), p3).score
        assertEquals(noPen * 0.1, withPen, 1e-6)
        val plan = SmartCleanPolicy.plan(listOf(app), ctx(), mapOf(app.packageName to p3), own)
        assertTrue(plan.targets.isEmpty())
    }

    @Test fun penaltyDecaysAndRecovers() {
        val p = Penalty(0.8, now)
        assertEquals(0.4, SmartCleanPolicy.penaltyNow(p, now + SmartCleanPolicy.PENALTY_HALF_LIFE_MS), 1e-9)
        val r = SmartCleanPolicy.onStayedClosed(p, now)!!
        assertEquals(0.72, r.value, 1e-9)
        assertNull(SmartCleanPolicy.onStayedClosed(Penalty(0.05, now), now))
    }

    @Test fun penaltiesRoundTrip() {
        val m = mapOf("com.a.b" to Penalty(0.35, 123L), "com.c.d" to Penalty(0.7, 456L))
        assertEquals(m, SmartCleanPolicy.decodePenalties(SmartCleanPolicy.encodePenalties(m)))
        assertTrue(SmartCleanPolicy.decodePenalties("garbage\nx;y;z").isEmpty())
    }

    @Test fun memoryEstimateRaisesScore() {
        val base = AppUsage("com.example.big", lastUsedMs = now - 3 * hour)
        val small = SmartCleanPolicy.score(base, ctx(), null).score
        val big = SmartCleanPolicy.score(base.copy(estimatedPssKb = 400L * 1024), ctx(), null).score
        assertEquals(small * 1.5, big, 1e-9)
    }

    @Test fun reopenTracker() {
        val t = now
        val pending = mapOf("com.a.reopen" to t, "com.b.late" to t, "com.c.wait" to now + 10 * 60_000)
        val used = mapOf("com.a.reopen" to t + 5 * 60_000, "com.b.late" to t + 20 * 60_000)
        val o = ReopenTracker.reconcile(pending, used, now + 11 * 60_000)
        assertEquals(setOf("com.a.reopen"), o.reopened)
        assertEquals(setOf("com.b.late"), o.stayedClosed)
        assertEquals(setOf("com.c.wait"), o.stillPending.keys)
        assertEquals(pending, ReopenTracker.decode(ReopenTracker.encode(pending)))
    }

    @Test fun autoCleanDecision() {
        val gb = 1024L * 1024 * 1024
        assertNull(AutoCleanPolicy.decide(false, gb / 10, 4 * gb, true, true, 0, now))
        assertEquals(AutoCleanReason.LOW_MEMORY, AutoCleanPolicy.decide(true, 4 * gb / 10, 4 * gb, false, false, 0, now))
        assertEquals(AutoCleanReason.LOW_MEMORY, AutoCleanPolicy.decide(true, 2 * gb, 4 * gb, true, false, 0, now))
        assertNull(AutoCleanPolicy.decide(true, gb / 10, 4 * gb, true, false, now - 60_000, now))
        assertEquals(AutoCleanReason.PERIODIC_DRIVING, AutoCleanPolicy.decide(true, 2 * gb, 4 * gb, false, true, now - 31 * 60_000, now))
        assertNull(AutoCleanPolicy.decide(true, 2 * gb, 4 * gb, false, true, now - 10 * 60_000, now))
        assertNull(AutoCleanPolicy.decide(true, 2 * gb, 4 * gb, false, false, 0, now))
    }

    @Test fun shellParsers() {
        assertEquals(2000, ShellParsers.uid("2000\n"))
        assertEquals(10123, ShellParsers.uid("uid=10123(u0_a123) gid=10123(u0_a123)"))
        assertNull(ShellParsers.uid(""))
        assertTrue(ShellParsers.isPrivilegedUid(2000))
        assertTrue(ShellParsers.isPrivilegedUid(0))
        assertFalse(ShellParsers.isPrivilegedUid(10123))
        assertFalse(ShellParsers.isPrivilegedUid(null))
        val out = """
            Applications Memory Usage (in Kilobytes):
            Total PSS by process:
                312,456K: system (pid 1000)
                245,123K: com.spotify.music (pid 1234 / activities)
                 12,000K: com.spotify.music:remote (pid 1240)
                  8,500K: com.waze (pid 2000)

            Total PSS by OOM adjustment:
                 99,999K: com.should.not.count (pid 1)
        """.trimIndent()
        assertEquals(mapOf("com.spotify.music" to 257_123L, "com.waze" to 8_500L), ShellParsers.meminfoByPackage(out))
        assertTrue(ShellParsers.meminfoByPackage("nothing").isEmpty())
    }

    @Test fun packageNameValidation() {
        assertTrue(PackageNames.isValid("com.example.app_2"))
        assertFalse(PackageNames.isValid("com.example;reboot"))
        assertFalse(PackageNames.isValid("noDots"))
        assertFalse(PackageNames.isValid("com.example app"))
    }

    @Test fun registryTrimsAndReports() {
        MemoryTrimRegistry.clearForTest()
        var bytes = 1000L
        MemoryTrimRegistry.register("t", bytes = { bytes }) { aggressive -> bytes = if (aggressive) 0 else bytes / 2 }
        MemoryTrimRegistry.register("boom", bytes = { error("x") }) { error("y") }
        assertEquals(1000L, MemoryTrimRegistry.totalBytes())
        val r = MemoryTrimRegistry.trimAll(aggressive = false).first { it.name == "t" }
        assertEquals(500L, r.freedBytes)
        MemoryTrimRegistry.trimAll(aggressive = true)
        assertEquals(0L, MemoryTrimRegistry.totalBytes())
        MemoryTrimRegistry.clearForTest()
    }
}
