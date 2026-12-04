package com.bivaydi.premium.feature.navigation

import com.bivaydi.premium.core.vehicle.TelemetryCalculator
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** GMS'siz ağ katmanı: düz HttpURLConnection. Tüm çağrılar arka plan iş parçacığında yapılmalıdır. */
internal object Http {
    const val USER_AGENT = "bivaydi-premium/1.0 (Android; GMS-free BYD head unit app)"

    fun get(url: String, timeoutMs: Int = 15_000): String = request(url, "GET", null, timeoutMs)

    fun postForm(url: String, body: String, timeoutMs: Int = 30_000): String = request(url, "POST", body, timeoutMs)

    private fun request(url: String, method: String, body: String?, timeoutMs: Int): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.setRequestProperty("User-Agent", USER_AGENT)
            c.setRequestProperty("Accept", "application/json")
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IOException("HTTP $code: ${text.take(200)}")
            return text
        } finally {
            c.disconnect()
        }
    }
}

private fun Double.fmt() = String.format(Locale.US, "%.6f", this)

/** OSRM sürüş rotası. Varsayılan: herkese açık demo sunucusu (yoğun kullanım için kendi sunucunuzu verin). */
object OsrmClient {
    @Volatile var baseUrl = "https://router.project-osrm.org"

    fun route(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): RouteResult? {
        val url = "$baseUrl/route/v1/driving/${fromLon.fmt()},${fromLat.fmt()};${toLon.fmt()},${toLat.fmt()}" +
            "?overview=full&geometries=geojson&steps=true"
        return RouteParser.parseOsrm(Http.get(url))
    }
}

/** OpenStreetMap Overpass API: `amenity=charging_station`. */
object OverpassClient {
    @Volatile var endpoint = "https://overpass-api.de/api/interpreter"

    fun buildQuery(lat: Double, lon: Double, radiusM: Int): String {
        val around = "around:$radiusM,${lat.fmt()},${lon.fmt()}"
        return "[out:json][timeout:25];(" +
            "node[\"amenity\"=\"charging_station\"]($around);" +
            "way[\"amenity\"=\"charging_station\"]($around);" +
            "relation[\"amenity\"=\"charging_station\"]($around);" +
            ");out center 80;"
    }

    fun chargingStations(lat: Double, lon: Double, radiusM: Int = 10_000): List<ChargingStation> {
        val body = "data=" + URLEncoder.encode(buildQuery(lat, lon, radiusM), "UTF-8")
        return RouteParser.parseOverpass(Http.postForm(endpoint, body))
            .sortedBy { TelemetryCalculator.haversineMeters(lat, lon, it.latitude, it.longitude) }
    }
}

/** Nominatim adres arama (kullanım politikası: saniyede en fazla 1 istek, tanımlayıcı User-Agent). */
object NominatimClient {
    fun search(query: String, nearLat: Double? = null, nearLon: Double? = null): List<GeocodeResult> {
        val q = URLEncoder.encode(query, "UTF-8")
        val bias = if (nearLat != null && nearLon != null) {
            val d = 0.5
            "&viewbox=${(nearLon - d).fmt()},${(nearLat + d).fmt()},${(nearLon + d).fmt()},${(nearLat - d).fmt()}"
        } else ""
        return RouteParser.parseNominatim(
            Http.get("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=6&accept-language=tr&q=$q$bias"),
        )
    }
}

/** Aracın bulunduğu yolun OSM `maxspeed` değeri (Overpass). Yoksa null; asla tahmin edilmez. */
object SpeedLimitClient {
    fun buildQuery(lat: Double, lon: Double, radiusM: Int = 25): String =
        "[out:json][timeout:10];way(around:$radiusM,${lat.fmt()},${lon.fmt()})[\"highway\"][\"maxspeed\"];out tags 5;"

    fun maxSpeedKmh(lat: Double, lon: Double): Int? {
        val body = "data=" + URLEncoder.encode(buildQuery(lat, lon), "UTF-8")
        return parse(Http.postForm(OverpassClient.endpoint, body, timeoutMs = 12_000))
    }

    fun parse(json: String?): Int? {
        val root = runCatching { org.json.JSONObject(json ?: return null) }.getOrNull() ?: return null
        val els = root.optJSONArray("elements") ?: return null
        for (i in 0 until els.length()) {
            val tag = els.optJSONObject(i)?.optJSONObject("tags")?.optString("maxspeed")
            SpeedLimitParser.parse(tag)?.let { return it }
        }
        return null
    }
}
