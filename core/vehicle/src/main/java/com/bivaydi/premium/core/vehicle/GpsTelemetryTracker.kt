package com.bivaydi.premium.core.vehicle

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.bivaydi.premium.core.vehicle.model.GpsSample
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * GMS'siz konum: doğrudan `LocationManager` (GPS_PROVIDER, varsa NETWORK_PROVIDER).
 * Fused Location kullanılmaz; Google Play Services gerekmez.
 */
class GpsTelemetryTracker(internal val context: Context) {

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun samples(minTimeMs: Long = 500L): Flow<GpsSample> = callbackFlow {
        val lm = context.getSystemService(LocationManager::class.java)
        if (lm == null || !hasPermission()) {
            close()
            return@callbackFlow
        }
        var previous: Location? = null

        fun toSample(loc: Location): GpsSample {
            val prev = previous
            val speedKmh = when {
                loc.hasSpeed() -> loc.speed * 3.6f
                prev != null -> TelemetryCalculator.speedKmhFromPositions(
                    prev.latitude, prev.longitude, prev.time, loc.latitude, loc.longitude, loc.time,
                ) ?: 0f
                else -> 0f
            }
            previous = loc
            return GpsSample(
                latitude = loc.latitude,
                longitude = loc.longitude,
                speedKmh = speedKmh,
                bearing = if (loc.hasBearing()) loc.bearing else 0f,
                accuracyM = if (loc.hasAccuracy()) loc.accuracy else -1f,
                timeMs = loc.time,
                elapsedRealtimeMs = loc.elapsedRealtimeNanos / 1_000_000L,
                speedFromDoppler = loc.hasSpeed(),
                altitudeM = if (loc.hasAltitude()) loc.altitude else null,
                hasBearing = loc.hasBearing(),
            )
        }

        // API 29'da LocationListener'ın varsayılan metotları yok → hepsini açıkça uygula.
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                trySend(toSample(location))
            }
            @Deprecated("API 29 uyumluluğu")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }

        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { it in lm.allProviders }
        providers.forEach { p ->
            runCatching { lm.requestLocationUpdates(p, minTimeMs, 0f, listener, Looper.getMainLooper()) }
        }
        runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
            ?.takeIf { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 30_000_000_000L }
            ?.let { trySend(toSample(it)) }

        awaitClose { lm.removeUpdates(listener) }
    }
}
