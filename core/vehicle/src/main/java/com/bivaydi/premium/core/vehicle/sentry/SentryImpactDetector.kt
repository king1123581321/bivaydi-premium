package com.bivaydi.premium.core.vehicle.sentry

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

data class ImpactEvent(
    val timeMs: Long,
    val wallClockMs: Long,
    val magnitude: Float,
    val floor: Float,
    val onsetRate: Float,
    val severity: Float,
)

/**
 * Saf algoritma (Android'den bağımsız, birim test edilir). SealNav'ın açıkladığı iki kapı:
 *  1) Uyarlanır taban (adaptive floor): sinyal, aracın o anki gürültü tabanından
 *     [sigmaK] × sapma kadar yükselmeli. Rüzgârda taban da yükselir.
 *  2) Başlangıç hızı (onset rate): darbe çok hızlı yükselir (m/s³); rüzgâr/geçen kamyon yavaş.
 * Taban yalnızca olay olmayan örneklerden öğrenir.
 */
class ImpactAlgorithm(
    var sigmaK: Float = 6f,
    var minExcess: Float = 0.25f,
    var onsetRateThreshold: Float = 20f,
    private val floorAlpha: Float = 0.02f,
    private val devAlpha: Float = 0.02f,
    private val refractoryMs: Long = 2_000L,
    private val warmupSamples: Int = 50,
) {
    var floor = 0f; private set
    var deviation = 0.05f; private set
    private var prevMag = 0f
    private var prevTime = -1L
    private var samples = 0
    private var lastTrigger = Long.MIN_VALUE / 2

    fun reset() {
        floor = 0f; deviation = 0.05f; prevMag = 0f; prevTime = -1L; samples = 0
        lastTrigger = Long.MIN_VALUE / 2
    }

    /** Sensitivity 0 (az hassas) .. 1 (çok hassas). */
    fun applySensitivity(s: Float) {
        val c = s.coerceIn(0f, 1f)
        sigmaK = 10f - 7f * c          // 10σ .. 3σ
        onsetRateThreshold = 35f - 27f * c // 35 .. 8 m/s³
        minExcess = 0.5f - 0.4f * c    // 0.5 .. 0.1 m/s²
    }

    fun feed(timeMs: Long, magnitude: Float, wallClockMs: Long = timeMs): ImpactEvent? {
        val dtSec = if (prevTime < 0) 0f else ((timeMs - prevTime).coerceAtLeast(1L)) / 1000f
        val rate = if (dtSec > 0f) (magnitude - prevMag) / dtSec else 0f
        prevMag = magnitude
        prevTime = timeMs

        if (samples < warmupSamples) {
            samples++
            learn(magnitude)
            return null
        }
        val excess = magnitude - floor
        val threshold = max(sigmaK * deviation, minExcess)
        val fire = excess > threshold && rate > onsetRateThreshold && timeMs - lastTrigger > refractoryMs
        return if (fire) {
            lastTrigger = timeMs
            ImpactEvent(timeMs, wallClockMs, magnitude, floor, rate, excess / threshold)
        } else {
            learn(magnitude)
            null
        }
    }

    private fun learn(m: Float) {
        floor += floorAlpha * (m - floor)
        deviation += devAlpha * (abs(m - floor) - deviation)
        deviation = deviation.coerceAtLeast(0.005f)
    }
}

/** Gerçek ivmeölçer (`SensorManager`). Lineer ivme sensörü yoksa ham ivmeden yerçekimi süzülür. */
class SentryImpactDetector(context: Context) : SensorEventListener {
    private val sm = context.getSystemService(SensorManager::class.java)
    val algorithm = ImpactAlgorithm()

    private val _events = MutableSharedFlow<ImpactEvent>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events: SharedFlow<ImpactEvent> = _events.asSharedFlow()

    private val _live = MutableStateFlow(0f)
    val liveMagnitude: StateFlow<Float> = _live.asStateFlow()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private var usingRaw = false
    private val gravity = FloatArray(3)

    val hasSensor: Boolean
        get() = sm?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) != null ||
            sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null

    fun start(sensitivity: Float): Boolean {
        val manager = sm ?: return false
        if (_running.value) stop()
        algorithm.reset()
        algorithm.applySensitivity(sensitivity)
        val linear = manager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        val sensor = linear ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return false
        usingRaw = linear == null
        gravity.fill(0f)
        val ok = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        _running.value = ok
        return ok
    }

    fun stop() {
        sm?.unregisterListener(this)
        _running.value = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        var x = event.values[0]; var y = event.values[1]; var z = event.values[2]
        if (usingRaw) {
            val a = 0.9f
            gravity[0] = a * gravity[0] + (1 - a) * x
            gravity[1] = a * gravity[1] + (1 - a) * y
            gravity[2] = a * gravity[2] + (1 - a) * z
            x -= gravity[0]; y -= gravity[1]; z -= gravity[2]
        }
        val mag = sqrt(x * x + y * y + z * z)
        _live.value = mag
        val tMs = event.timestamp / 1_000_000L
        algorithm.feed(tMs, mag, System.currentTimeMillis())?.let { _events.tryEmit(it) }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
