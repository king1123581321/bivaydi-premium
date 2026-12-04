package com.bivaydi.premium.feature.navigation

import com.bivaydi.premium.core.vehicle.TelemetryCalculator
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Aracın yerel koordinatları: [right] sağa (m), [forward] ileri (m). */
data class LocalPoint(val right: Double, val forward: Double)

/** Ekran koordinatı (piksel). */
data class ScreenPoint(val x: Float, val y: Float)

/**
 * Ön kamera için basit pinhole modeli. Varsayılanlar ön cam arkasına takılmış tipik bir
 * kameraya göre: 1.35 m yükseklik, ~62° yatay görüş açısı, ufuk çizgisi ekranın %42'sinde.
 * Değerler AR ekranındaki kalibrasyon kaydırıcılarıyla değiştirilebilir.
 */
data class ArCamera(
    val heightM: Double = 1.35,
    val horizontalFovDeg: Double = 62.0,
    val horizonFraction: Double = 0.42,
    val lateralOffsetM: Double = 0.0,
)

/** GPS + rota geometrisini kamera görüntüsü üzerine izdüşüren saf (Android'siz) matematik. */
object ArProjector {
    private const val M_PER_DEG = 111_320.0

    /** Kuzey=0° yönlü [headingDeg] ile bakan araca göre [lat],[lon] noktasının yerel konumu. */
    fun toLocal(originLat: Double, originLon: Double, headingDeg: Double, lat: Double, lon: Double): LocalPoint {
        val north = (lat - originLat) * M_PER_DEG
        val east = (lon - originLon) * M_PER_DEG * cos(Math.toRadians(originLat))
        val h = Math.toRadians(headingDeg)
        val forward = north * cos(h) + east * sin(h)
        val right = east * cos(h) - north * sin(h)
        return LocalPoint(right, forward)
    }

    /** Yol düzlemindeki noktayı ekrana izdüşür; kameranın arkasında/çok yakınındaysa null. */
    fun project(p: LocalPoint, width: Float, height: Float, cam: ArCamera = ArCamera(), lateralM: Double = 0.0): ScreenPoint? {
        if (p.forward < 1.5 || width <= 0f || height <= 0f) return null
        val focal = (width / 2.0) / tan(Math.toRadians(cam.horizontalFovDeg / 2.0))
        val x = width / 2.0 + focal * (p.right + lateralM - cam.lateralOffsetM) / p.forward
        val y = height * cam.horizonFraction + focal * cam.heightM / p.forward
        return ScreenPoint(x.toFloat(), y.toFloat())
    }

    /**
     * Rotanın araç önündeki kısmı (en fazla [maxMeters]); yerel koordinatlarda, ~[stepM] aralıklı.
     * [fromIndex] araca en yakın rota noktasıdır.
     */
    fun pathAhead(
        coords: List<Pair<Double, Double>>,
        fromIndex: Int,
        lat: Double,
        lon: Double,
        headingDeg: Double,
        maxMeters: Double = 220.0,
        stepM: Double = 6.0,
    ): List<LocalPoint> {
        if (coords.size < 2) return emptyList()
        val out = mutableListOf(LocalPoint(0.0, 0.0))
        var travelled = 0.0
        var prevLat = lat
        var prevLon = lon
        var i = (fromIndex + 1).coerceIn(0, coords.lastIndex)
        while (i <= coords.lastIndex && travelled < maxMeters) {
            val (cLat, cLon) = coords[i]
            val seg = TelemetryCalculator.haversineMeters(prevLat, prevLon, cLat, cLon)
            if (seg > 0.01) {
                val n = maxOf(1, (seg / stepM).toInt())
                for (k in 1..n) {
                    val t = k.toDouble() / n
                    val pLat = prevLat + (cLat - prevLat) * t
                    val pLon = prevLon + (cLon - prevLon) * t
                    out += toLocal(lat, lon, headingDeg, pLat, pLon)
                    if (travelled + seg * t >= maxMeters) break
                }
                travelled += seg
            }
            prevLat = cLat
            prevLon = cLon
            i++
        }
        return out
    }

    /**
     * Gerçek rota izdüşümü yoksa (yön bilinmiyor/rota yok) kullanılan sentetik şerit:
     * [bend] −1 (tam sol) … +1 (tam sağ). Dönüşe yaklaştıkça bend büyür; kurdele bükülür.
     */
    fun syntheticPath(bend: Double, turnAtM: Double, lengthM: Double = 120.0, stepM: Double = 4.0): List<LocalPoint> {
        val out = mutableListOf<LocalPoint>()
        var f = 0.0
        while (f <= lengthM) {
            val past = (f - turnAtM).coerceAtLeast(0.0)
            // Dönüş noktasından sonra yanal kayma ikinci dereceden büyür (yumuşak kavis).
            val right = bend * past * past / 12.0
            val forward = if (past > 0) turnAtM + past * (1.0 - 0.6 * kotlin.math.abs(bend)) else f
            out += LocalPoint(right, forward)
            f += stepM
        }
        return out
    }

    /** Manevra + mesafeden kurdele bükülme oranı (yaklaştıkça 0 → ±1). */
    fun bendFor(maneuverSign: Int, distanceM: Double, startBendingAtM: Double = 250.0): Double {
        if (maneuverSign == 0) return 0.0
        val k = (1.0 - distanceM / startBendingAtM).coerceIn(0.0, 1.0)
        return maneuverSign * (0.15 + 0.85 * k)
    }
}

/** Rotada ilerleme: en yakın nokta, kalan mesafe ve süre. */
object RouteProgress {

    /** [hint] çevresinde (pencere içinde) araca en yakın rota noktasının indeksi. */
    fun nearestIndex(coords: List<Pair<Double, Double>>, lat: Double, lon: Double, hint: Int = 0, window: Int = 600): Int {
        if (coords.isEmpty()) return 0
        val from = (hint - 20).coerceAtLeast(0)
        val to = (hint + window).coerceAtMost(coords.lastIndex)
        var best = from
        var bestD = Double.MAX_VALUE
        for (i in from..to) {
            val d = TelemetryCalculator.haversineMeters(lat, lon, coords[i].first, coords[i].second)
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }

    /** Araçtan rota sonuna kalan yol (m). */
    fun remainingMeters(coords: List<Pair<Double, Double>>, nearest: Int, lat: Double, lon: Double): Double {
        if (coords.isEmpty()) return 0.0
        val start = (nearest + 1).coerceAtMost(coords.lastIndex)
        var sum = TelemetryCalculator.haversineMeters(lat, lon, coords[start].first, coords[start].second)
        for (i in start until coords.lastIndex) {
            sum += TelemetryCalculator.haversineMeters(coords[i].first, coords[i].second, coords[i + 1].first, coords[i + 1].second)
        }
        return sum
    }

    /** OSRM toplam süresini kalan mesafeye oranlar. */
    fun remainingSeconds(totalDistanceM: Double, totalDurationS: Double, remainingM: Double): Double =
        if (totalDistanceM <= 1.0) 0.0 else totalDurationS * (remainingM / totalDistanceM).coerceIn(0.0, 1.0)
}

/** OSM `maxspeed` etiketini km/s'ye çevirir (Türkiye örtük değerleri dahil). */
object SpeedLimitParser {
    fun parse(tag: String?): Int? {
        val t = tag?.trim()?.lowercase() ?: return null
        if (t.isEmpty() || t == "none" || t == "signals" || t == "variable") return null
        when (t) {
            "tr:urban" -> return 50
            "tr:rural" -> return 90
            "tr:trunk", "tr:motorroad" -> return 110
            "tr:motorway" -> return 120
            "walk", "tr:living_street" -> return 20
        }
        val m = Regex("""^(\d{1,3})(?:\s*(mph|km/h|kmh))?""").find(t) ?: return null
        val v = m.groupValues[1].toIntOrNull() ?: return null
        return if (m.groupValues[2] == "mph") Math.round(v * 1.609f) else v
    }
}

/** Kalan rota ile menzili kıyaslayan şarj planlayıcı. Menzil bilinmiyorsa karar vermez. */
object ChargePlanner {
    enum class Advice { OK, TIGHT, CHARGE_NEEDED }

    fun advise(remainingKm: Double, rangeKm: Double?, reserveFraction: Double = 0.15): Advice? {
        val r = rangeKm ?: return null
        if (r <= 0.0) return Advice.CHARGE_NEEDED
        return when {
            remainingKm > r -> Advice.CHARGE_NEEDED
            remainingKm > r * (1.0 - reserveFraction) -> Advice.TIGHT
            else -> Advice.OK
        }
    }
}
