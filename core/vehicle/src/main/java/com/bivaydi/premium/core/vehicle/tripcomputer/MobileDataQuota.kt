package com.bivaydi.premium.core.vehicle.tripcomputer

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Aracın SIM'inde bu dönem kullanılan mobil veri durumu. */
sealed interface MobileDataState {
    /** Henüz okunmadı. */
    object Unknown : MobileDataState
    /** "Kullanım erişimi" (PACKAGE_USAGE_STATS) verilmemiş; kullanıcı Ayarlar'dan vermeli. */
    object NoPermission : MobileDataState
    /** Takılı/hazır SIM yok. */
    object NoSim : MobileDataState
    /** Sistem istatistik vermedi (OEM kısıtı vb.). */
    data class Unavailable(val reason: String) : MobileDataState
    data class Ok(
        val usedBytes: Long,
        val periodStartMs: Long,
        val quotaBytes: Long?,
        val operatorName: String?,
    ) : MobileDataState {
        val remainingBytes: Long? get() = MobileDataQuota.remaining(quotaBytes, usedBytes)
        val usedFraction: Double? get() = MobileDataQuota.usedFraction(quotaBytes, usedBytes)
    }
}

/** Kota dönemi ve kalan veri hesapları (saf). */
object MobileDataQuota {
    const val GB = 1_000_000_000L
    const val MB = 1_000_000L

    /**
     * Kota döneminin başlangıcı: [resetDay] (1–31) günü 00:00. Ay o günü içermiyorsa ayın son günü kullanılır
     * (ör. 31 → Şubat'ta 28/29). Bugün sıfırlama gününden önceyse önceki ayın sıfırlama günü.
     */
    fun periodStartMs(nowMs: Long, resetDay: Int, zone: TimeZone = TimeZone.getDefault()): Long {
        val day = resetDay.coerceIn(1, 31)
        val now = Calendar.getInstance(zone).apply { timeInMillis = nowMs }
        fun candidate(monthOffset: Int): Calendar = Calendar.getInstance(zone).apply {
            timeInMillis = nowMs
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            add(Calendar.MONTH, monthOffset)
            set(Calendar.DAY_OF_MONTH, minOf(day, getActualMaximum(Calendar.DAY_OF_MONTH)))
        }
        val thisMonth = candidate(0)
        return if (!thisMonth.after(now)) thisMonth.timeInMillis else candidate(-1).timeInMillis
    }

    fun remaining(quotaBytes: Long?, usedBytes: Long): Long? {
        if (quotaBytes == null || quotaBytes <= 0) return null
        return (quotaBytes - usedBytes.coerceAtLeast(0)).coerceAtLeast(0)
    }

    fun usedFraction(quotaBytes: Long?, usedBytes: Long): Double? {
        if (quotaBytes == null || quotaBytes <= 0) return null
        return (usedBytes.coerceAtLeast(0).toDouble() / quotaBytes).coerceIn(0.0, 1.0)
    }

    /** "1,24 GB" / "640 MB" (ondalık birimler, operatörlerin kullandığı gibi). */
    fun format(bytes: Long): String {
        val b = bytes.coerceAtLeast(0)
        return if (b >= GB) String.format(Locale.US, "%.2f GB", b.toDouble() / GB).replace('.', ',')
        else String.format(Locale.US, "%.0f MB", b.toDouble() / MB)
    }

    /** Kullanıcı girdisi "10", "7,5" → bayt (GB). Geçersizse null; 0 → kota yok. */
    fun parseGb(text: String): Long? {
        val v = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
        if (!v.isFinite() || v < 0 || v > 10_000) return null
        return (v * GB).toLong()
    }
}
