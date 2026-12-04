package com.bivaydi.premium.feature.launcher

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Open-Meteo (anahtarsız, GMS'siz) anlık hava durumu. Arka plan iş parçacığında çağrılmalıdır. */
object WeatherClient {
    fun fetch(lat: Double, lon: Double): WeatherNow? {
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code",
            lat, lon,
        )
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            c.setRequestProperty("User-Agent", "bivaydi-premium/2.0")
            if (c.responseCode !in 200..299) return null
            parse(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    }

    fun parse(json: String?): WeatherNow? {
        val cur = runCatching { JSONObject(json ?: return null).optJSONObject("current") }.getOrNull() ?: return null
        if (!cur.has("temperature_2m")) return null
        return WeatherNow(Math.round(cur.optDouble("temperature_2m")).toInt(), cur.optInt("weather_code", -1))
    }
}
