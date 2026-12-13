package com.bivaydi.premium.core.vehicle.tripcomputer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class MobileDataQuotaTest {
    private val ist = TimeZone.getTimeZone("Europe/Istanbul")

    private fun ms(y: Int, m: Int, d: Int, h: Int = 0) = Calendar.getInstance(ist).apply {
        clear(); set(y, m - 1, d, h, 0, 0)
    }.timeInMillis

    @Test fun periodStartsThisMonthAfterResetDay() {
        assertEquals(ms(2026, 12, 5), MobileDataQuota.periodStartMs(ms(2026, 12, 7, 14), 5, ist))
    }

    @Test fun periodStartsLastMonthBeforeResetDay() {
        assertEquals(ms(2026, 11, 15), MobileDataQuota.periodStartMs(ms(2026, 12, 7, 14), 15, ist))
    }

    @Test fun resetDayOnSameDayStartsToday() {
        assertEquals(ms(2026, 12, 7), MobileDataQuota.periodStartMs(ms(2026, 12, 7, 0), 7, ist))
    }

    @Test fun day31ClampsToShortMonth() {
        // 10 Mart → dönem 28 Şubat 2027'de başlamış.
        assertEquals(ms(2027, 2, 28), MobileDataQuota.periodStartMs(ms(2027, 3, 10), 31, ist))
        // 1 Ocak 2027, gün 1 → bugün.
        assertEquals(ms(2027, 1, 1), MobileDataQuota.periodStartMs(ms(2027, 1, 1, 9), 1, ist))
        // 5 Ocak, gün 20 → 20 Aralık (yıl geçişi).
        assertEquals(ms(2026, 12, 20), MobileDataQuota.periodStartMs(ms(2027, 1, 5), 20, ist))
    }

    @Test fun remainingAndFraction() {
        assertEquals(3 * MobileDataQuota.GB, MobileDataQuota.remaining(10 * MobileDataQuota.GB, 7 * MobileDataQuota.GB))
        assertEquals(0L, MobileDataQuota.remaining(1 * MobileDataQuota.GB, 2 * MobileDataQuota.GB))
        assertNull(MobileDataQuota.remaining(null, 5))
        assertNull(MobileDataQuota.remaining(0, 5))
        assertEquals(0.7, MobileDataQuota.usedFraction(10 * MobileDataQuota.GB, 7 * MobileDataQuota.GB)!!, 1e-9)
        assertEquals(1.0, MobileDataQuota.usedFraction(1, 5)!!, 1e-9)
    }

    @Test fun okStateComputesRemaining() {
        val s = MobileDataState.Ok(2 * MobileDataQuota.GB, 0, 5 * MobileDataQuota.GB, "Operatör")
        assertEquals(3 * MobileDataQuota.GB, s.remainingBytes)
        assertNull(MobileDataState.Ok(1, 0, null, null).remainingBytes)
    }

    @Test fun formatAndParse() {
        assertEquals("1,24 GB", MobileDataQuota.format(1_240_000_000))
        assertEquals("640 MB", MobileDataQuota.format(640_000_000))
        assertEquals("0 MB", MobileDataQuota.format(-5))
        assertEquals(7_500_000_000L, MobileDataQuota.parseGb("7,5"))
        assertEquals(0L, MobileDataQuota.parseGb("0"))
        assertNull(MobileDataQuota.parseGb("abc"))
        assertNull(MobileDataQuota.parseGb("-1"))
    }
}
