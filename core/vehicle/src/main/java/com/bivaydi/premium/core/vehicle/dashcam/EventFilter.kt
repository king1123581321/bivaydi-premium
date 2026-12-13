package com.bivaydi.premium.core.vehicle.dashcam

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Olay zaman çizelgesi süzgeci (saf, birim testli). */
object EventFilter {
    enum class Kind(val label: String) { ALL("Tümü"), PERSON("Kişi"), ANIMAL("Hayvan"), VEHICLE("Araç"), BRAKE("Sert fren"), MARK("İşaret") }

    fun apply(events: List<DashEvent>, k: Kind): List<DashEvent> = events.filter { e ->
        when (k) {
            Kind.ALL -> true
            Kind.PERSON -> SentryLabel.PERSON in e.labels
            Kind.ANIMAL -> SentryLabel.ANIMAL in e.labels
            Kind.VEHICLE -> SentryLabel.VEHICLE in e.labels
            Kind.BRAKE -> e.kind == DashEventKind.HARD_BRAKE || e.kind == DashEventKind.IMPACT
            Kind.MARK -> e.kind == DashEventKind.MANUAL
        }
    }.sortedByDescending { it.timeMs }

    /** Gün başlığı: "Bugün", "Dün" ya da "5 Aralık". */
    fun dayTitle(timeMs: Long, nowMs: Long, locale: Locale = Locale.forLanguageTag("tr")): String {
        val day = 86_400_000L
        val cal = Calendar.getInstance()
        fun startOf(t: Long): Long { cal.timeInMillis = t; cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0); return cal.timeInMillis }
        val diff = (startOf(nowMs) - startOf(timeMs) + day / 2) / day
        return when (diff) {
            0L -> "Bugün"
            1L -> "Dün"
            else -> SimpleDateFormat("d MMMM", locale).format(Date(timeMs))
        }
    }
}

