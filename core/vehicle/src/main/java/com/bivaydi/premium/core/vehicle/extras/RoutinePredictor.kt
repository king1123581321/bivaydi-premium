package com.bivaydi.premium.core.vehicle.extras

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Kendi rota geçmişimizden bir kayıt: hedef + haftanın günü (1 = Pzt … 7 = Paz) + saat (0–23). */
data class RouteVisit(
    val latitude: Double,
    val longitude: Double,
    val name: String?,
    val dayOfWeek: Int,
    val hour: Int,
    val timeMs: Long,
)

/** Bu saat dilimi için önerilen hedef. */
data class RoutineSuggestion(val latitude: Double, val longitude: Double, val name: String?, val count: Int)

/**
 * Rutin hedef tahmini (saf; birim test edilir). Yalnız bu uygulamada istenen rotalardan, yalnız cihazda.
 * Zaman penceresi: aynı gün türü (hafta içi / hafta sonu) ve ±[hourWindow] saat (gece yarısı sarar).
 * Hedefler [clusterM] (200 m) içinde kümelenir; pencerede en az [minCount] kez gidilen en sık küme önerilir.
 * Zaten oradaysak ([hereM] içinde) öneri yok.
 */
class RoutinePredictor(
    private val clusterM: Double = 200.0,
    private val minCount: Int = 3,
    private val hourWindow: Int = 1,
    private val hereM: Double = 500.0,
    private val cap: Int = 500,
    private val dedupeMs: Long = 30 * 60_000L,
) {
    /** Yeni ziyareti ekler; aynı hedef ([clusterM] içinde) [dedupeMs] içinde zaten eklendiyse (yeniden deneme) eklemez. */
    fun record(history: List<RouteVisit>, visit: RouteVisit): List<RouteVisit> {
        val dup = history.any {
            visit.timeMs - it.timeMs in 0..dedupeMs &&
                GeoMath.distanceM(it.latitude, it.longitude, visit.latitude, visit.longitude) <= clusterM
        }
        if (dup) return history
        return (history + visit).sortedBy { it.timeMs }.takeLast(cap)
    }

    fun predict(
        history: List<RouteVisit>, dayOfWeek: Int, hour: Int, curLat: Double?, curLon: Double?,
    ): RoutineSuggestion? {
        val weekend = dayOfWeek >= 6
        val inWindow = history.filter { v ->
            (v.dayOfWeek >= 6) == weekend && hourDistance(v.hour, hour) <= hourWindow
        }
        if (inWindow.size < minCount) return null
        // Basit açgözlü kümeleme: en yeni ziyaretten başlayarak, merkeze ≤ clusterM olanlar aynı küme.
        val clusters = ArrayList<MutableList<RouteVisit>>()
        for (v in inWindow.sortedByDescending { it.timeMs }) {
            val c = clusters.firstOrNull { cl ->
                val (la, lo) = centroid(cl)
                GeoMath.distanceM(la, lo, v.latitude, v.longitude) <= clusterM
            }
            if (c != null) c.add(v) else clusters.add(mutableListOf(v))
        }
        val best = clusters
            .filter { it.size >= minCount }
            .filter { cl ->
                if (curLat == null || curLon == null) return@filter true
                val (la, lo) = centroid(cl)
                GeoMath.distanceM(la, lo, curLat, curLon) > hereM
            }
            .maxWithOrNull(compareBy<MutableList<RouteVisit>> { it.size }.thenBy { cl -> cl.maxOf { it.timeMs } })
            ?: return null
        val (la, lo) = centroid(best)
        val name = best.sortedByDescending { it.timeMs }.firstNotNullOfOrNull { it.name?.takeIf { n -> n.isNotBlank() } }
        return RoutineSuggestion(la, lo, name, best.size)
    }

    private fun centroid(list: List<RouteVisit>): Pair<Double, Double> =
        list.sumOf { it.latitude } / list.size to list.sumOf { it.longitude } / list.size

    companion object {
        fun hourDistance(a: Int, b: Int): Int {
            val d = kotlin.math.abs(a - b) % 24
            return minOf(d, 24 - d)
        }

        /** Epoch ms → (1 = Pzt … 7 = Paz, saat). */
        fun clockOf(ms: Long, tz: TimeZone = TimeZone.getDefault()): Pair<Int, Int> {
            val c = Calendar.getInstance(tz, Locale.US).apply { timeInMillis = ms }
            val dow = when (c.get(Calendar.DAY_OF_WEEK)) {
                Calendar.MONDAY -> 1; Calendar.TUESDAY -> 2; Calendar.WEDNESDAY -> 3; Calendar.THURSDAY -> 4
                Calendar.FRIDAY -> 5; Calendar.SATURDAY -> 6; else -> 7
            }
            return dow to c.get(Calendar.HOUR_OF_DAY)
        }
    }
}

/** Satır başına bir ziyaret: `enlem;boylam;gün;saat;zaman;ad` (ad en sonda, `;` içerebilir). Saf. */
object RouteVisitCodec {
    fun encode(list: List<RouteVisit>): String = list.joinToString("\n") {
        String.format(Locale.US, "%.6f;%.6f;%d;%d;%d;", it.latitude, it.longitude, it.dayOfWeek, it.hour, it.timeMs) +
            (it.name ?: "").replace('\n', ' ').replace('\r', ' ')
    }

    fun decode(text: String?): List<RouteVisit> {
        if (text.isNullOrBlank()) return emptyList()
        return text.lineSequence().mapNotNull { line ->
            val f = line.split(';', limit = 6)
            if (f.size < 6) return@mapNotNull null
            val lat = f[0].toDoubleOrNull() ?: return@mapNotNull null
            val lon = f[1].toDoubleOrNull() ?: return@mapNotNull null
            val dow = f[2].toIntOrNull()?.takeIf { it in 1..7 } ?: return@mapNotNull null
            val hour = f[3].toIntOrNull()?.takeIf { it in 0..23 } ?: return@mapNotNull null
            val t = f[4].toLongOrNull() ?: return@mapNotNull null
            RouteVisit(lat, lon, f[5].ifBlank { null }, dow, hour, t)
        }.toList()
    }
}
