package com.bivaydi.premium.core.vehicle.extras

import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Bozuk yol / çukur noktası (yalnız bu cihazda saklanır; hiçbir yere gönderilmez).
 * [severity] = o noktada ölçülen en büyük dikey ivme sıçraması (m/s²).
 */
data class RoadHazardPoint(
    val latitude: Double,
    val longitude: Double,
    val hits: Int,
    val lastSeenMs: Long,
    val severity: Float,
) {
    /** Aynı noktada en az [RoadHazardStore.CONFIRMED_HITS] kez hissedildi mi (tek seferlik tümsek uyarı vermez). */
    val confirmed: Boolean get() = hits >= RoadHazardStore.CONFIRMED_HITS
    val isPothole: Boolean get() = severity >= BumpDetector.POTHOLE_MS2
    val label: String get() = if (isPothole) "Çukur" else "Bozuk yol"
}

/**
 * Dikey sarsıntı algılayıcı (saf). İvmeölçer eksenleri ünitenin montajına göre değişir; bu yüzden yerçekimi
 * yönü alçak geçiren süzgeçle kestirilir ve doğrusal ivme bu yöne izdüşürülür (dikey bileşen). Olay için
 * hem büyüklük ([thresholdMs2]) hem ani değişim (sarsıntı, [jerkThreshold] m/s³) gerekir: yavaş fren/eğim sayılmaz.
 */
class BumpDetector(
    private val thresholdMs2: Float = 3.5f,
    private val jerkThreshold: Float = 40f,
    private val cooldownMs: Long = 1_500L,
    private val gravityTauMs: Float = 600f,
    private val warmupSamples: Int = 25,
) {
    private var gx = 0f; private var gy = 0f; private var gz = 0f
    private var samples = 0
    private var lastT = 0L
    private var lastVertical = 0f
    private var lastEventMs = Long.MIN_VALUE / 2

    fun reset() { samples = 0; lastVertical = 0f; lastEventMs = Long.MIN_VALUE / 2 }

    /** @return olay varsa dikey ivme sıçramasının büyüklüğü (m/s²), yoksa null. */
    fun onAccel(tMs: Long, x: Float, y: Float, z: Float): Float? {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return null
        if (samples == 0) {
            gx = x; gy = y; gz = z; lastT = tMs; samples = 1; lastVertical = 0f
            return null
        }
        val dtMs = (tMs - lastT).coerceAtLeast(1L).toFloat()
        lastT = tMs
        val alpha = gravityTauMs / (gravityTauMs + dtMs)
        gx = alpha * gx + (1 - alpha) * x
        gy = alpha * gy + (1 - alpha) * y
        gz = alpha * gz + (1 - alpha) * z
        samples++
        val gNorm = sqrt(gx * gx + gy * gy + gz * gz)
        if (gNorm < 6f || gNorm > 13.5f) { lastVertical = 0f; return null } // serbest düşüş / anlamsız okuma
        val vertical = ((x - gx) * gx + (y - gy) * gy + (z - gz) * gz) / gNorm
        val jerk = (vertical - lastVertical) / (dtMs / 1000f)
        lastVertical = vertical
        if (samples < warmupSamples) return null
        if (abs(vertical) < thresholdMs2 || abs(jerk) < jerkThreshold) return null
        if (tMs - lastEventMs < cooldownMs) return null
        lastEventMs = tMs
        return abs(vertical)
    }

    companion object {
        /** Bu büyüklüğün üstü "çukur", altı "bozuk yol". */
        const val POTHOLE_MS2 = 6f
    }
}

/**
 * Bozuk yol noktaları (saf). [mergeM] (15 m) içindeki yeni olay mevcut noktaya eklenir (isabet +1, konum
 * isabet ağırlıklı ortalama); en fazla [cap] (2000) nokta, taşınca en uzun süredir görülmeyen silinir.
 */
class RoadHazardStore(private val cap: Int = 2_000, private val mergeM: Double = 15.0) {
    private val pts = ArrayList<RoadHazardPoint>()

    val size: Int get() = pts.size
    fun points(): List<RoadHazardPoint> = pts.toList()
    fun clear() = pts.clear()

    fun replaceAll(list: List<RoadHazardPoint>) {
        pts.clear()
        pts.addAll(list.sortedByDescending { it.lastSeenMs }.take(cap))
    }

    fun add(lat: Double, lon: Double, severity: Float, nowMs: Long): RoadHazardPoint {
        var bestI = -1
        var bestD = Double.MAX_VALUE
        for (i in pts.indices) {
            val d = GeoMath.distanceM(lat, lon, pts[i].latitude, pts[i].longitude)
            if (d < bestD) { bestD = d; bestI = i }
        }
        if (bestI >= 0 && bestD <= mergeM) {
            val o = pts[bestI]
            val n = o.hits + 1
            val merged = RoadHazardPoint(
                latitude = (o.latitude * o.hits + lat) / n,
                longitude = (o.longitude * o.hits + lon) / n,
                hits = n,
                lastSeenMs = maxOf(o.lastSeenMs, nowMs),
                severity = maxOf(o.severity, severity),
            )
            pts[bestI] = merged
            return merged
        }
        val p = RoadHazardPoint(lat, lon, 1, nowMs, severity)
        pts.add(p)
        if (pts.size > cap) {
            val oldest = pts.indices.minByOrNull { pts[it].lastSeenMs } ?: 0
            pts.removeAt(oldest)
        }
        return p
    }

    fun nearby(lat: Double, lon: Double, radiusM: Double, limit: Int = Int.MAX_VALUE): List<RoadHazardPoint> =
        pts.asSequence()
            .map { it to GeoMath.distanceM(lat, lon, it.latitude, it.longitude) }
            .filter { it.second <= radiusM }
            .sortedBy { it.second }
            .take(limit)
            .map { it.first }
            .toList()

    companion object {
        const val CONFIRMED_HITS = 3
    }
}

/** Önümüzdeki doğrulanmış bozuk yol noktası (saf). */
object HazardAhead {
    data class Ahead(val point: RoadHazardPoint, val distanceM: Int)

    /** Hız (km/s) → bakılacak mesafe: ≈ 8 sn, 120–300 m arası. */
    fun lookAheadM(speedKmh: Float): Double = (speedKmh / 3.6 * 8.0).coerceIn(120.0, 300.0)

    /**
     * Gidiş yönünün ±[coneDeg] içinde, [lookAheadM] mesafesinde, en az 3 isabetli en yakın nokta.
     * Hız [minSpeedKmh]'in altındaysa ya da yön bilinmiyorsa uyarı yok.
     */
    fun find(
        points: List<RoadHazardPoint>,
        lat: Double, lon: Double, bearingDeg: Float, hasBearing: Boolean, speedKmh: Float,
        minSpeedKmh: Float = 30f, coneDeg: Double = 25.0,
    ): Ahead? {
        if (!hasBearing || !speedKmh.isFinite() || speedKmh < minSpeedKmh) return null
        val range = lookAheadM(speedKmh)
        var best: Ahead? = null
        for (p in points) {
            if (!p.confirmed) continue
            val d = GeoMath.distanceM(lat, lon, p.latitude, p.longitude)
            if (d < 10.0 || d > range) continue
            val b = GeoMath.bearingDeg(lat, lon, p.latitude, p.longitude)
            if (GeoMath.angleDiffDeg(b, bearingDeg.toDouble()) > coneDeg) continue
            if (best == null || d < best.distanceM) best = Ahead(p, d.toInt())
        }
        return best
    }
}

/** Yerel JSON dosyası biçimi: `[[enlem,boylam,isabet,sonGörülme,şiddet],…]` (saf; Room yok). */
object RoadHazardCodec {
    fun encode(list: List<RoadHazardPoint>): String = list.joinToString(",", "[", "]") {
        String.format(Locale.US, "[%.6f,%.6f,%d,%d,%.2f]", it.latitude, it.longitude, it.hits, it.lastSeenMs, it.severity)
    }

    private val ROW = Regex("""\[([^\[\]]*)]""")

    /** Bozuk satırlar atlanır; dosya bozuksa boş liste. */
    fun decode(text: String?): List<RoadHazardPoint> {
        if (text.isNullOrBlank()) return emptyList()
        return ROW.findAll(text).mapNotNull { m ->
            val f = m.groupValues[1].split(',').map { it.trim() }
            if (f.size < 5) return@mapNotNull null
            val lat = f[0].toDoubleOrNull() ?: return@mapNotNull null
            val lon = f[1].toDoubleOrNull() ?: return@mapNotNull null
            val hits = f[2].toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            val last = f[3].toLongOrNull() ?: return@mapNotNull null
            val sev = f[4].toFloatOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
            RoadHazardPoint(lat, lon, hits, last, sev)
        }.toList()
    }
}
