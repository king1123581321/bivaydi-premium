package com.bivaydi.premium.feature.navigation

import com.bivaydi.premium.core.vehicle.hud.Maneuver
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

data class RouteRequest(val latitude: Double, val longitude: Double, val name: String? = null)

data class RouteStep(
    val maneuver: Maneuver,
    val roundaboutExit: Int?,
    val street: String,
    val distanceM: Double,
    val latitude: Double,
    val longitude: Double,
    /** Manevraya yaklaşırken şeritler (soldan sağa). OSRM şerit verisi yoksa boş. */
    val lanes: List<Lane> = emptyList(),
)

/**
 * Tek şerit (OSRM `intersections[].lanes[]`). [indications] OSRM değerleri:
 * "left", "slight left", "sharp left", "straight", "slight right", "right", "sharp right", "uturn", "none".
 * [valid]: bu şerit sıradaki manevra için kullanılabilir mi.
 */
data class Lane(val indications: List<String>, val valid: Boolean)

data class RouteResult(
    val distanceM: Double,
    val durationS: Double,
    /** (enlem, boylam) */
    val coordinates: List<Pair<Double, Double>>,
    val steps: List<RouteStep>,
)

data class ChargingStation(
    val id: Long,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val operator: String?,
    val sockets: List<String>,
    val capacity: Int?,
)

data class GeocodeResult(val name: String, val latitude: Double, val longitude: Double)

/** Saf ayrıştırıcılar (org.json + java.net). Hepsi hatalı girdide null/boş döner, çökmez. */
object RouteParser {

    private fun valid(lat: Double, lon: Double) =
        !lat.isNaN() && !lon.isNaN() && lat in -90.0..90.0 && lon in -180.0..180.0 && !(lat == 0.0 && lon == 0.0)

    private fun decode(s: String): String = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    fun queryParams(rawQuery: String?): Map<String, String> =
        rawQuery.orEmpty().split('&').filter { it.isNotBlank() }.associate { kv ->
            val i = kv.indexOf('=')
            if (i < 0) decode(kv) to "" else decode(kv.substring(0, i)) to decode(kv.substring(i + 1))
        }

    /** `?lat=..&lon=..&name=..` veya `?dest=lat,lon` (lng/longitude da kabul edilir). */
    fun parseQuery(rawQuery: String?): RouteRequest? {
        val p = queryParams(rawQuery)
        val name = p["name"] ?: p["label"] ?: p["q"]?.takeIf { it.toDoubleOrNull() == null && !it.contains(',') }
        p["dest"]?.let { d ->
            val parts = d.split(',')
            val lat = parts.getOrNull(0)?.trim()?.toDoubleOrNull()
            val lon = parts.getOrNull(1)?.trim()?.toDoubleOrNull()
            if (lat != null && lon != null && valid(lat, lon)) return RouteRequest(lat, lon, name)
        }
        val lat = (p["lat"] ?: p["latitude"])?.toDoubleOrNull() ?: return null
        val lon = (p["lon"] ?: p["lng"] ?: p["longitude"])?.toDoubleOrNull() ?: return null
        return if (valid(lat, lon)) RouteRequest(lat, lon, name) else null
    }

    /**
     * Desteklenen:
     *  byddilink://route?lat=41.04&lon=29.01&name=Ev
     *  byddilink://route?dest=41.04,29.01
     *  geo:41.04,29.01
     *  geo:0,0?q=41.04,29.01(Ev)
     */
    fun parseDeepLink(uri: String?): RouteRequest? {
        if (uri.isNullOrBlank()) return null
        val u = runCatching { URI(uri.trim().replace(" ", "%20")) }.getOrNull() ?: return null
        return when (u.scheme?.lowercase()) {
            "byddilink" -> if (u.host.equals("route", true)) parseQuery(u.rawQuery) else null
            "geo" -> parseGeo(u.rawSchemeSpecificPart)
            else -> null
        }
    }

    private fun parseGeo(ssp: String?): RouteRequest? {
        if (ssp == null) return null
        val coordPart = ssp.substringBefore('?')
        val query = ssp.substringAfter('?', "")
        val c = coordPart.split(',', ';')
        val lat = c.getOrNull(0)?.toDoubleOrNull()
        val lon = c.getOrNull(1)?.toDoubleOrNull()
        if (lat != null && lon != null && valid(lat, lon)) {
            return RouteRequest(lat, lon, queryParams(query)["q"]?.takeIf { it.isNotBlank() })
        }
        val q = queryParams(query)["q"] ?: return null
        val m = Regex("""^\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*(?:\((.*)\))?\s*$""").find(q) ?: return null
        val qLat = m.groupValues[1].toDouble()
        val qLon = m.groupValues[2].toDouble()
        return if (valid(qLat, qLon)) RouteRequest(qLat, qLon, m.groupValues[3].ifBlank { null }) else null
    }

    /** POST gövdesi: JSON {"lat":..,"lon":..,"name":..} veya form-urlencoded. */
    fun parseBody(body: String?): RouteRequest? {
        val b = body?.trim().orEmpty()
        if (b.isEmpty()) return null
        if (b.startsWith("{")) {
            val o = runCatching { JSONObject(b) }.getOrNull() ?: return null
            val lat = o.optDouble("lat", o.optDouble("latitude", Double.NaN))
            val lon = o.optDouble("lon", o.optDouble("lng", o.optDouble("longitude", Double.NaN)))
            val name = o.optString("name", "").ifBlank { null }
            return if (valid(lat, lon)) RouteRequest(lat, lon, name) else null
        }
        return parseQuery(b)
    }

    fun osrmManeuver(type: String, modifier: String?): Maneuver = when {
        type == "arrive" -> Maneuver.ARRIVE
        type == "roundabout" || type == "rotary" || type == "roundabout turn" -> Maneuver.ROUNDABOUT
        modifier == "uturn" -> Maneuver.UTURN
        modifier == "sharp left" -> Maneuver.SHARP_LEFT
        modifier == "sharp right" -> Maneuver.SHARP_RIGHT
        modifier == "slight left" -> Maneuver.SLIGHT_LEFT
        modifier == "slight right" -> Maneuver.SLIGHT_RIGHT
        modifier == "left" -> Maneuver.LEFT
        modifier == "right" -> Maneuver.RIGHT
        else -> Maneuver.STRAIGHT
    }

    /** OSRM `route/v1/driving/...?overview=full&geometries=geojson&steps=true` yanıtı. */
    fun parseOsrm(json: String?): RouteResult? {
        val root = runCatching { JSONObject(json ?: return null) }.getOrNull() ?: return null
        if (root.optString("code") != "Ok") return null
        val route = root.optJSONArray("routes")?.optJSONObject(0) ?: return null
        val coordsJson = route.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return null
        val coords = ArrayList<Pair<Double, Double>>(coordsJson.length())
        for (i in 0 until coordsJson.length()) {
            val c = coordsJson.optJSONArray(i) ?: continue
            coords += c.optDouble(1) to c.optDouble(0)
        }
        val steps = mutableListOf<RouteStep>()
        val legs = route.optJSONArray("legs")
        if (legs != null) for (l in 0 until legs.length()) {
            val arr = legs.optJSONObject(l)?.optJSONArray("steps") ?: continue
            for (s in 0 until arr.length()) {
                val st = arr.optJSONObject(s) ?: continue
                val man = st.optJSONObject("maneuver") ?: continue
                val loc = man.optJSONArray("location") ?: continue
                val type = man.optString("type")
                val street = st.optString("name").ifBlank { st.optString("ref") }
                steps += RouteStep(
                    maneuver = osrmManeuver(type, man.optString("modifier").ifBlank { null }),
                    roundaboutExit = if (man.has("exit")) man.optInt("exit") else null,
                    street = street,
                    distanceM = st.optDouble("distance", 0.0),
                    latitude = loc.optDouble(1),
                    longitude = loc.optDouble(0),
                    lanes = maneuverLanes(st),
                )
            }
        }
        return RouteResult(route.optDouble("distance", 0.0), route.optDouble("duration", 0.0), coords, steps)
    }

    /**
     * Manevra kavşağındaki yaklaşma şeritleri. OSRM'de bir adımın `intersections[0]`'ı manevra
     * noktasının kendisidir (konumu `maneuver.location` ile aynı) ve `lanes` dizisi o kavşağa
     * yaklaşırken yoldaki şeritleri soldan sağa verir. Veri yoksa boş liste (uydurma yok).
     */
    internal fun maneuverLanes(step: JSONObject): List<Lane> {
        val first = step.optJSONArray("intersections")?.optJSONObject(0) ?: return emptyList()
        return parseLanes(first.optJSONArray("lanes"))
    }

    internal fun parseLanes(arr: org.json.JSONArray?): List<Lane> {
        if (arr == null || arr.length() == 0) return emptyList()
        val out = ArrayList<Lane>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: return emptyList()
            val ind = o.optJSONArray("indications")
            val list = ArrayList<String>()
            if (ind != null) for (j in 0 until ind.length()) {
                ind.optString(j).trim().takeIf { it.isNotEmpty() }?.let { list += it }
            }
            out += Lane(list.ifEmpty { listOf("none") }, o.optBoolean("valid", false))
        }
        return out
    }

    private val socketNames = mapOf(
        "type2" to "Type 2 (AC)",
        "type2_combo" to "CCS2 (DC)",
        "chademo" to "CHAdeMO",
        "type2_cable" to "Type 2 kablolu",
        "schuko" to "Schuko",
        "gb_t" to "GB/T",
    )

    /** Overpass `[out:json]` yanıtı (node + way/relation `center`). */
    fun parseOverpass(json: String?): List<ChargingStation> {
        val root = runCatching { JSONObject(json ?: return emptyList()) }.getOrNull() ?: return emptyList()
        val els = root.optJSONArray("elements") ?: return emptyList()
        val out = mutableListOf<ChargingStation>()
        for (i in 0 until els.length()) {
            val e = els.optJSONObject(i) ?: continue
            val center = e.optJSONObject("center")
            val lat = if (e.has("lat")) e.optDouble("lat") else center?.optDouble("lat") ?: continue
            val lon = if (e.has("lon")) e.optDouble("lon") else center?.optDouble("lon") ?: continue
            val tags = e.optJSONObject("tags") ?: JSONObject()
            val sockets = mutableListOf<String>()
            tags.keys().forEach { k ->
                if (k.startsWith("socket:") && k.count { it == ':' } == 1) {
                    val key = k.removePrefix("socket:")
                    val count = tags.optString(k)
                    if (count != "no" && count != "0") {
                        sockets += (socketNames[key] ?: key) + (count.toIntOrNull()?.let { " ×$it" } ?: "")
                    }
                }
            }
            val name = tags.optString("name").ifBlank { tags.optString("operator").ifBlank { tags.optString("brand").ifBlank { "Şarj istasyonu" } } }
            out += ChargingStation(
                id = e.optLong("id"),
                name = name,
                latitude = lat,
                longitude = lon,
                operator = tags.optString("operator").ifBlank { null },
                sockets = sockets.sorted(),
                capacity = tags.optString("capacity").toIntOrNull(),
            )
        }
        return out
    }

    fun parseNominatim(json: String?): List<GeocodeResult> {
        val arr = runCatching { org.json.JSONArray(json ?: return emptyList()) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<GeocodeResult>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val lat = o.optString("lat").toDoubleOrNull() ?: continue
            val lon = o.optString("lon").toDoubleOrNull() ?: continue
            out += GeocodeResult(o.optString("display_name", "?"), lat, lon)
        }
        return out
    }
}
