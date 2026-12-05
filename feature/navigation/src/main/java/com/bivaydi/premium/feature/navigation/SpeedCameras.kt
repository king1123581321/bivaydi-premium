package com.bivaydi.premium.feature.navigation

import com.bivaydi.premium.core.vehicle.TelemetryCalculator
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** OpenStreetMap'te işaretli sabit hız kamerası (`highway=speed_camera`). */
data class SpeedCamera(val id: Long, val latitude: Double, val longitude: Double, val maxSpeedKmh: Int?)

/** Önümüzdeki kamera ve ona kalan düz mesafe. */
data class CameraAhead(val camera: SpeedCamera, val distanceM: Int)

/** Overpass ile çevredeki hız kameraları. Ağ çağrısı: arka plan iş parçacığında. */
object SpeedCameraClient {
    fun buildQuery(lat: Double, lon: Double, radiusM: Int): String =
        String.format(Locale.US, "[out:json][timeout:20];node[\"highway\"=\"speed_camera\"](around:%d,%.6f,%.6f);out 300;", radiusM, lat, lon)

    fun fetch(lat: Double, lon: Double, radiusM: Int = 5_000): List<SpeedCamera> {
        val body = "data=" + URLEncoder.encode(buildQuery(lat, lon, radiusM), "UTF-8")
        return parse(Http.postForm(OverpassClient.endpoint, body, timeoutMs = 20_000))
    }

    fun parse(json: String?): List<SpeedCamera> {
        val els = runCatching { JSONObject(json ?: return emptyList()).optJSONArray("elements") }.getOrNull()
            ?: return emptyList()
        return (0 until els.length()).mapNotNull { i ->
            val e = els.optJSONObject(i) ?: return@mapNotNull null
            if (!e.has("lat") || !e.has("lon")) return@mapNotNull null
            val tag = e.optJSONObject("tags")?.optString("maxspeed")
            SpeedCamera(e.optLong("id"), e.optDouble("lat"), e.optDouble("lon"), SpeedLimitParser.parse(tag))
        }
    }
}

/** Kamera listesi ve konuma göre "önümde kamera var mı" kararı (saf mantık, test edilebilir). */
object SpeedCameraWatch {
    /** Bu mesafeden yakın kamera ve gidiş yönüne göre bu açının içinde kalanlar sayılır. */
    const val WARN_DISTANCE_M = 700.0
    const val CONE_DEG = 35.0
    /** Önbellek: araç ilk sorgu noktasından bu kadar uzaklaşınca yeniden sorgulanır. */
    const val REFRESH_MOVE_M = 2_500.0

    fun ahead(
        cams: List<SpeedCamera>,
        lat: Double,
        lon: Double,
        headingDeg: Float,
        speedKmh: Float,
    ): CameraAhead? {
        if (speedKmh < 10f) return null // durağan/yavaş: yön güvenilmez
        return cams.asSequence()
            .map { it to TelemetryCalculator.haversineMeters(lat, lon, it.latitude, it.longitude) }
            .filter { (c, d) -> d <= WARN_DISTANCE_M && angleDiff(bearing(lat, lon, c.latitude, c.longitude), headingDeg.toDouble()) <= CONE_DEG }
            .minByOrNull { it.second }
            ?.let { (c, d) -> CameraAhead(c, d.toInt()) }
    }

    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    fun angleDiff(a: Double, b: Double): Double {
        val d = abs(a - b) % 360.0
        return if (d > 180.0) 360.0 - d else d
    }
}
