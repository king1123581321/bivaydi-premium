package com.bivaydi.premium.core.vehicle.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppBadgeCountsTest {

    private fun src(pkg: String, ongoing: Boolean = false, summary: Boolean = false, number: Int = 0) =
        BadgeSource(pkg, ongoing, summary, number)

    @Test
    fun ongoingNotificationsAreIgnored() {
        assertTrue(AppBadgeCounts.count(listOf(src("music", ongoing = true))).isEmpty())
    }

    @Test
    fun countsNotificationsPerPackage() {
        val r = AppBadgeCounts.count(listOf(src("a"), src("a"), src("b")))
        assertEquals(mapOf("a" to 2, "b" to 1), r)
    }

    @Test
    fun groupSummaryNotCountedWhenChildrenExist() {
        val r = AppBadgeCounts.count(listOf(src("chat", summary = true), src("chat"), src("chat")))
        assertEquals(2, r["chat"])
    }

    @Test
    fun loneGroupSummaryCountsAsOne() {
        assertEquals(1, AppBadgeCounts.count(listOf(src("mail", summary = true)))["mail"])
    }

    @Test
    fun appReportedNumberWinsWhenLarger() {
        val r = AppBadgeCounts.count(listOf(src("wa", summary = true, number = 598), src("wa", number = 3)))
        assertEquals(598, r["wa"])
    }
}
