package com.bivaydi.premium.core.vehicle.extras

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Kendi rota geçmişimiz (yalnız bu uygulamada istenen rotalar; CarPlay/DiPlay rotaları değil).
 * SharedPreferences'ta [RouteVisitCodec] satırları; en fazla 500 kayıt. Hiçbir yere gönderilmez.
 */
class RouteHistoryStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("bivaydi_routes", Context.MODE_PRIVATE)
    private val predictor = RoutinePredictor()

    private val _visits = MutableStateFlow(RouteVisitCodec.decode(prefs.getString(KEY, null)))
    val visits: StateFlow<List<RouteVisit>> = _visits.asStateFlow()

    @Synchronized
    fun record(latitude: Double, longitude: Double, name: String?, nowMs: Long = System.currentTimeMillis()) {
        val (dow, hour) = RoutinePredictor.clockOf(nowMs)
        val next = predictor.record(_visits.value, RouteVisit(latitude, longitude, name, dow, hour, nowMs))
        if (next === _visits.value) return
        _visits.value = next
        prefs.edit().putString(KEY, RouteVisitCodec.encode(next)).apply()
    }

    fun predict(nowMs: Long, curLat: Double?, curLon: Double?): RoutineSuggestion? {
        val (dow, hour) = RoutinePredictor.clockOf(nowMs)
        return predictor.predict(_visits.value, dow, hour, curLat, curLon)
    }

    @Synchronized
    fun clear() {
        _visits.value = emptyList()
        prefs.edit().remove(KEY).apply()
    }

    private companion object { const val KEY = "visits_v1" }
}
