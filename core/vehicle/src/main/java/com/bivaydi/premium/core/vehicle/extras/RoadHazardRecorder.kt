package com.bivaydi.premium.core.vehicle.extras

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.util.Log
import com.bivaydi.premium.core.vehicle.model.GpsSample
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Bozuk yol hafızası: ivmeölçer (dikey sarsıntı, [BumpDetector]) + GPS konumu → [RoadHazardStore].
 * Yalnız bu cihazda, uygulamanın özel klasöründe `road_hazards.json` (Room yok). Hiçbir yere gönderilmez.
 * Algılayıcı yalnız [setActive] true iken (ayar açık, hareket hâlinde) dinlenir.
 */
class RoadHazardRecorder(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val file = File(app.filesDir, "road_hazards.json")
    private val store = RoadHazardStore()
    private val detector = BumpDetector()
    private val lock = Any()

    private val _points = MutableStateFlow<List<RoadHazardPoint>>(emptyList())
    val points: StateFlow<List<RoadHazardPoint>> = _points.asStateFlow()

    /** Son GPS örneği (kökten güncellenir). */
    @Volatile var lastGps: GpsSample? = null

    private val sensorManager = app.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accel: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    val available: Boolean get() = accel != null
    private var active = false
    private var saveJob: Job? = null

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            if (e.values.size < 3) return
            val tMs = e.timestamp / 1_000_000L
            val sev = detector.onAccel(tMs, e.values[0], e.values[1], e.values[2]) ?: return
            onBump(sev)
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    init {
        scope.launch(Dispatchers.IO) {
            val loaded = runCatching { if (file.exists()) RoadHazardCodec.decode(file.readText()) else emptyList() }
                .getOrElse { Log.w(TAG, "Bozuk yol dosyası okunamadı", it); emptyList() }
            synchronized(lock) { store.replaceAll(loaded); _points.value = store.points() }
        }
    }

    /** Dinlemeyi aç/kapat (idempotent). */
    fun setActive(on: Boolean) {
        val sm = sensorManager ?: return
        val s = accel ?: return
        if (on == active) return
        active = on
        if (on) {
            detector.reset()
            runCatching { sm.registerListener(listener, s, SensorManager.SENSOR_DELAY_GAME) }
        } else {
            runCatching { sm.unregisterListener(listener) }
        }
    }

    private fun onBump(severity: Float) {
        val g = lastGps ?: return
        val age = SystemClock.elapsedRealtime() - g.elapsedRealtimeMs
        // Yalnız taze, doğru konum ve hareket hâlinde (park/yıkamada kapı çarpması sayılmaz).
        if (age > 3_000 || g.accuracyM > 25f || g.speedKmh < 15f) return
        synchronized(lock) {
            store.add(g.latitude, g.longitude, severity, System.currentTimeMillis())
            _points.value = store.points()
        }
        scheduleSave()
    }

    fun clear() {
        synchronized(lock) { store.clear(); _points.value = emptyList() }
        scheduleSave(immediate = true)
    }

    private fun scheduleSave(immediate: Boolean = false) {
        saveJob?.cancel()
        saveJob = scope.launch(Dispatchers.IO) {
            if (!immediate) delay(10_000)
            val text = synchronized(lock) { RoadHazardCodec.encode(store.points()) }
            runCatching {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(file)) { file.writeText(text); tmp.delete() }
            }.onFailure { Log.w(TAG, "Bozuk yol dosyası yazılamadı", it) }
        }
    }

    private companion object { const val TAG = "BivaydiHazard" }
}
