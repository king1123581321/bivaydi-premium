package com.bivaydi.premium.core.vehicle.tripcomputer

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** Yol bilgisayarı metin biçimleri (Türkçe ondalık virgül). Saf; birim testli. */
object TripFormat {
    private fun dec(v: Double, digits: Int) = String.format(Locale.US, "%.${digits}f", v).replace('.', ',')

    /** "45 sn", "12 dk", "1 sa 05 dk". */
    fun duration(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0) / 1000.0).roundToLong()
        if (totalSec < 60) return "$totalSec sn"
        val totalMin = totalSec / 60
        if (totalMin < 60) return "$totalMin dk"
        return String.format(Locale.US, "%d sa %02d dk", totalMin / 60, totalMin % 60)
    }

    /** "6,84 s" (0–100). */
    fun seconds(ms: Long): String = dec(ms / 1000.0, 2) + " s"

    fun km(v: Double): String = if (v < 10) dec(v, 2) + " km" else dec(v, 1) + " km"

    /** "+4,2 %" / "−3,0 %" / "0,0 %". */
    fun grade(percent: Double): String {
        val r = Math.round(percent * 10) / 10.0
        val sign = when { r > 0 -> "+"; r < 0 -> "−"; else -> "" }
        return sign + dec(abs(r), 1) + " %"
    }

    /** kWh/100 km; null → null (UI "—" ve açıklama gösterir). */
    fun consumption(kwhPer100: Double?): String? = kwhPer100?.takeIf { it.isFinite() }?.let { dec(it, 1) + " kWh/100 km" }

    fun kwh(v: Double): String = dec(v, 1) + " kWh"

    /** "0,42 g". */
    fun g(v: Double): String = dec(if (v.isFinite()) v else 0.0, 2) + " g"
}
