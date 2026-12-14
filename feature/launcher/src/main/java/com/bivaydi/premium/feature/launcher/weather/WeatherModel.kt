package com.bivaydi.premium.feature.launcher.weather

import com.bivaydi.premium.feature.launcher.WeatherNow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

/** Tam ekran "Hava" sayfasının sekme kimliği (widget'lar ve otomasyon "open_screen" bunu açar). */
const val WEATHER_ROUTE = "weather"

/**
 * Hava durumu modeli (Open-Meteo, anahtarsız). Tüm zamanlar UNIX saniyesi (`timeformat=unixtime`); yerel saat için
 * [WeatherReport.utcOffsetSec] eklenir. İç birimler: °C, km/s, mm, metre.
 */
data class WxCurrent(
    val timeSec: Long,
    val tempC: Double,
    val feelsC: Double?,
    val humidity: Int?,
    val code: Int,
    val isDay: Boolean,
    /** Son saatteki yağış (mm). */
    val precipMm: Double,
    val cloudPct: Int?,
    val windKmh: Double?,
    val windDirDeg: Double?,
    val gustKmh: Double?,
)

data class WxHour(
    val timeSec: Long,
    val tempC: Double,
    val code: Int,
    val precipProb: Int?,
    /** O saatteki yağış (mm ≈ mm/sa). */
    val precipMm: Double,
    val humidity: Int?,
    val dewPointC: Double?,
    val visibilityM: Double?,
    val windKmh: Double?,
    val gustKmh: Double?,
    val uv: Double?,
    val isDay: Boolean,
)

data class WxDay(
    /** Yerel gece yarısı (UNIX sn). */
    val dateSec: Long,
    val code: Int,
    val maxC: Double,
    val minC: Double,
    val sunriseSec: Long?,
    val sunsetSec: Long?,
    val uvMax: Double?,
    val precipProbMax: Int?,
    val precipSumMm: Double?,
    val gustMaxKmh: Double?,
)

/** 15 dakikalık dilim: [precipMm] dilimdeki yağış (×4 ≈ mm/sa). */
data class WxSlot(val timeSec: Long, val precipMm: Double, val code: Int?)

/** Avrupa hava kalitesi endeksi (0–100+) ve partiküller (µg/m³). */
data class WxAir(val europeanAqi: Int?, val pm25: Double?, val pm10: Double?)

data class WeatherReport(
    val fetchedAtMs: Long,
    val lat: Double,
    val lon: Double,
    val utcOffsetSec: Int,
    val current: WxCurrent,
    val hourly: List<WxHour>,
    val daily: List<WxDay>,
    val minutely15: List<WxSlot>,
    val air: WxAir? = null,
) {
    /** Eski arayüzler (üst şerit, Kokpit, sahne) için anlık özet. */
    fun toNow(): WeatherNow = WeatherNow(current.tempC.roundToInt(), current.code)
}

/** İstek adresleri (saf; test edilir). */
object WeatherApi {
    const val FORECAST = "https://api.open-meteo.com/v1/forecast"
    const val AIR = "https://air-quality-api.open-meteo.com/v1/air-quality"

    private const val CURRENT = "temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code," +
        "cloud_cover,wind_speed_10m,wind_direction_10m,wind_gusts_10m"
    private const val HOURLY = "temperature_2m,relative_humidity_2m,dew_point_2m,precipitation_probability,precipitation," +
        "weather_code,visibility,wind_speed_10m,wind_gusts_10m,uv_index,is_day"
    private const val DAILY = "weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,uv_index_max," +
        "precipitation_probability_max,precipitation_sum,wind_gusts_10m_max"

    fun forecastUrl(lat: Double, lon: Double): String = String.format(
        Locale.US,
        "%s?latitude=%.4f&longitude=%.4f&current=%s&hourly=%s&daily=%s&minutely_15=precipitation,weather_code" +
            "&forecast_days=7&forecast_hours=48&forecast_minutely_15=12&timezone=auto&timeformat=unixtime&wind_speed_unit=kmh",
        FORECAST, lat, lon, CURRENT, HOURLY, DAILY,
    )

    fun airUrl(lat: Double, lon: Double): String = String.format(
        Locale.US, "%s?latitude=%.4f&longitude=%.4f&current=european_aqi,pm2_5,pm10&timezone=auto&timeformat=unixtime",
        AIR, lat, lon,
    )
}

/** Open-Meteo JSON → model. Bozuk/eksik yanıt → null (önbellekteki son veri kullanılmaya devam eder). */
object WeatherParse {
    private fun JSONArray?.dbl(i: Int): Double? =
        if (this == null || i >= length() || isNull(i)) null else optDouble(i, Double.NaN).takeIf { it.isFinite() }

    private fun JSONArray?.lng(i: Int): Long? = dbl(i)?.toLong()
    private fun JSONArray?.int(i: Int): Int? = dbl(i)?.roundToInt()

    private fun JSONObject.dbl(k: String): Double? =
        if (!has(k) || isNull(k)) null else optDouble(k, Double.NaN).takeIf { it.isFinite() }

    fun forecast(json: String?, fetchedAtMs: Long, lat: Double, lon: Double, air: WxAir? = null): WeatherReport? {
        val root = runCatching { JSONObject(json ?: return null) }.getOrNull() ?: return null
        val cur = root.optJSONObject("current") ?: return null
        val temp = cur.dbl("temperature_2m") ?: return null
        val current = WxCurrent(
            timeSec = cur.dbl("time")?.toLong() ?: (fetchedAtMs / 1000),
            tempC = temp,
            feelsC = cur.dbl("apparent_temperature"),
            humidity = cur.dbl("relative_humidity_2m")?.roundToInt(),
            code = cur.dbl("weather_code")?.toInt() ?: -1,
            isDay = (cur.dbl("is_day") ?: 1.0) >= 0.5,
            precipMm = cur.dbl("precipitation") ?: 0.0,
            cloudPct = cur.dbl("cloud_cover")?.roundToInt(),
            windKmh = cur.dbl("wind_speed_10m"),
            windDirDeg = cur.dbl("wind_direction_10m"),
            gustKmh = cur.dbl("wind_gusts_10m"),
        )

        val h = root.optJSONObject("hourly")
        val hourly = ArrayList<WxHour>()
        val ht = h?.optJSONArray("time")
        if (h != null && ht != null) for (i in 0 until ht.length()) {
            val t = ht.lng(i) ?: continue
            val tc = h.optJSONArray("temperature_2m").dbl(i) ?: continue
            hourly += WxHour(
                timeSec = t, tempC = tc,
                code = h.optJSONArray("weather_code").int(i) ?: -1,
                precipProb = h.optJSONArray("precipitation_probability").int(i),
                precipMm = h.optJSONArray("precipitation").dbl(i) ?: 0.0,
                humidity = h.optJSONArray("relative_humidity_2m").int(i),
                dewPointC = h.optJSONArray("dew_point_2m").dbl(i),
                visibilityM = h.optJSONArray("visibility").dbl(i),
                windKmh = h.optJSONArray("wind_speed_10m").dbl(i),
                gustKmh = h.optJSONArray("wind_gusts_10m").dbl(i),
                uv = h.optJSONArray("uv_index").dbl(i),
                isDay = (h.optJSONArray("is_day").dbl(i) ?: 1.0) >= 0.5,
            )
        }

        val d = root.optJSONObject("daily")
        val daily = ArrayList<WxDay>()
        val dt = d?.optJSONArray("time")
        if (d != null && dt != null) for (i in 0 until dt.length()) {
            val t = dt.lng(i) ?: continue
            val mx = d.optJSONArray("temperature_2m_max").dbl(i) ?: continue
            val mn = d.optJSONArray("temperature_2m_min").dbl(i) ?: continue
            daily += WxDay(
                dateSec = t, code = d.optJSONArray("weather_code").int(i) ?: -1, maxC = mx, minC = mn,
                sunriseSec = d.optJSONArray("sunrise").lng(i), sunsetSec = d.optJSONArray("sunset").lng(i),
                uvMax = d.optJSONArray("uv_index_max").dbl(i),
                precipProbMax = d.optJSONArray("precipitation_probability_max").int(i),
                precipSumMm = d.optJSONArray("precipitation_sum").dbl(i),
                gustMaxKmh = d.optJSONArray("wind_gusts_10m_max").dbl(i),
            )
        }

        val m = root.optJSONObject("minutely_15")
        val slots = ArrayList<WxSlot>()
        val mt = m?.optJSONArray("time")
        if (m != null && mt != null) for (i in 0 until mt.length()) {
            val t = mt.lng(i) ?: continue
            slots += WxSlot(t, m.optJSONArray("precipitation").dbl(i) ?: continue, m.optJSONArray("weather_code").int(i))
        }

        return WeatherReport(
            fetchedAtMs = fetchedAtMs, lat = lat, lon = lon,
            utcOffsetSec = root.optInt("utc_offset_seconds", 0),
            current = current, hourly = hourly, daily = daily, minutely15 = slots, air = air,
        )
    }

    fun air(json: String?): WxAir? {
        val cur = runCatching { JSONObject(json ?: return null).optJSONObject("current") }.getOrNull() ?: return null
        val aqi = cur.dbl("european_aqi")?.roundToInt()
        val pm25 = cur.dbl("pm2_5")
        val pm10 = cur.dbl("pm10")
        return if (aqi == null && pm25 == null && pm10 == null) null else WxAir(aqi, pm25, pm10)
    }
}
