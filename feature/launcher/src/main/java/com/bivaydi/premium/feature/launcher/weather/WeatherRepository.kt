package com.bivaydi.premium.feature.launcher.weather

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.location.LocationManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Uygulama ölçeğinde tek hava kaynağı (Open-Meteo tahmin + hava kalitesi). 30 dk önbellek; ağ yoksa son veri
 * gösterilmeye devam eder ([offline] + "güncellendi hh:mm"). Konum: GPS → son kaydedilen konum → sistemin son konumu
 * → İstanbul. Araçla hiçbir ilgisi yok (yalnız internetten okur).
 */
object WeatherRepository {
    private const val TAG = "BivaydiWeather"
    const val TTL_MS = 30 * 60_000L
    /** Konum bu kadar değişince önbellek yeniden çekilir. */
    const val MOVE_REFRESH_M = 5_000.0
    val ISTANBUL = 41.0082 to 28.9784

    private val _report = MutableStateFlow<WeatherReport?>(null)
    val report: StateFlow<WeatherReport?> = _report.asStateFlow()

    private val _offline = MutableStateFlow(false)
    /** Son deneme başarısız oldu (gösterilen veri önbellekten). */
    val offline: StateFlow<Boolean> = _offline.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val mutex = Mutex()
    @Volatile private var prefs: SharedPreferences? = null

    /** Önbelleği bir kez yükler (ucuz; ana iş parçacığında çağrılabilir). */
    fun init(ctx: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val p = ctx.applicationContext.getSharedPreferences("weather_cache", Context.MODE_PRIVATE)
            prefs = p
            if (_report.value == null) _report.value = runCatching { loadCached(p) }.getOrNull()
        }
    }

    private fun loadCached(p: SharedPreferences): WeatherReport? {
        val raw = p.getString(K_FORECAST, null) ?: return null
        val at = p.getLong(K_AT, 0L)
        val lat = p.getString(K_LAT, null)?.toDoubleOrNull() ?: return null
        val lon = p.getString(K_LON, null)?.toDoubleOrNull() ?: return null
        val air = WeatherParse.air(p.getString(K_AIR, null))
        return WeatherParse.forecast(raw, at, lat, lon, air)
    }

    /** Otomasyon "Yağış" sinyali: veri 2 saatten eskiyse null. */
    fun precipNowMmH(nowMs: Long): Double? {
        val r = _report.value ?: return null
        if (nowMs - r.fetchedAtMs > WeatherInsights.STALE_MS) return null
        return WeatherInsights.precipNowMmH(r, nowMs / 1000)
    }

    /**
     * Gerekirse yeniler. [lat]/[lon] null → son bilinen konum. Önbellek tazeyse (30 dk) ve konum 5 km'den az
     * değiştiyse ağa çıkmaz. Başarısızlıkta null döner, [report] korunur. Arka plan iş parçacığında çalışır.
     */
    suspend fun refresh(ctx: Context, lat: Double?, lon: Double?, force: Boolean = false): WeatherReport? = withContext(Dispatchers.IO) {
        init(ctx)
        mutex.withLock {
            val p = prefs ?: return@withLock null
            val loc = if (lat != null && lon != null && lat.isFinite() && lon.isFinite()) {
                p.edit().putString(K_LOC_LAT, lat.toString()).putString(K_LOC_LON, lon.toString()).apply()
                lat to lon
            } else fallbackLocation(ctx, p)
            val cached = _report.value
            val now = System.currentTimeMillis()
            if (!force && cached != null && now - cached.fetchedAtMs in 0 until TTL_MS &&
                distanceM(cached.lat, cached.lon, loc.first, loc.second) < MOVE_REFRESH_M
            ) return@withLock cached
            _loading.value = true
            try {
                val raw = get(WeatherApi.forecastUrl(loc.first, loc.second))
                val airRaw = runCatching { get(WeatherApi.airUrl(loc.first, loc.second)) }.getOrNull()
                val air = WeatherParse.air(airRaw)
                    ?: cached?.let { old -> old.air?.takeIf { distanceM(old.lat, old.lon, loc.first, loc.second) < MOVE_REFRESH_M } }
                val r = WeatherParse.forecast(raw, now, loc.first, loc.second, air) ?: error("yanıt okunamadı")
                p.edit()
                    .putString(K_FORECAST, raw).putString(K_AIR, airRaw ?: p.getString(K_AIR, null))
                    .putLong(K_AT, now).putString(K_LAT, loc.first.toString()).putString(K_LON, loc.second.toString())
                    .apply()
                _report.value = r
                _offline.value = false
                r
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Hava durumu alınamadı: ${e.message}")
                _offline.value = true
                null
            } finally {
                _loading.value = false
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun fallbackLocation(ctx: Context, p: SharedPreferences): Pair<Double, Double> {
        val lat = p.getString(K_LOC_LAT, null)?.toDoubleOrNull()
        val lon = p.getString(K_LOC_LON, null)?.toDoubleOrNull()
        if (lat != null && lon != null) return lat to lon
        // Sistemin son konumu (izin yoksa SecurityException → yut).
        runCatching {
            val lm = ctx.getSystemService(LocationManager::class.java)
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
                .mapNotNull { pr -> runCatching { lm?.getLastKnownLocation(pr) }.getOrNull() }
                .maxByOrNull { it.time }
        }.getOrNull()?.let { return it.latitude to it.longitude }
        return ISTANBUL
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 12_000
            c.setRequestProperty("User-Agent", "bivaydi-premium/2.0")
            val code = c.responseCode
            if (code !in 200..299) error("HTTP $code")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    private const val K_FORECAST = "forecast"
    private const val K_AIR = "air"
    private const val K_AT = "at"
    private const val K_LAT = "lat"
    private const val K_LON = "lon"
    private const val K_LOC_LAT = "loc_lat"
    private const val K_LOC_LON = "loc_lon"
}
