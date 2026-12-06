package com.bivaydi.premium.core.vehicle.camera.surround

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * İSTEĞE BAĞLI (varsayılan kapalı, deneysel) gövde titreşimi dengelemesi: ana ünitenin jiroskobu ile
 * kısa süreli yunuslama/yalpa (high-pass: sızdıran integral, τ≈0,4 sn, ±2° sınır) kestirilir ve kâse
 * izdüşümünde ters yönde uygulanır; zemin sarsıntıda daha sabit durur. Yalnız OKUMA: araca hiçbir veri gitmez.
 *
 * Varsayım (DOĞRULANMADI): ana ünitenin doğal yönü yatay, ekran sürücüye bakıyor →
 * aygıt X ≈ aracın sağı, aygıt Z ≈ aracın arkası. Ekranı dönen (dikey) modda eksenler değişebilir.
 */
class BodyMotionStabilizer(context: Context) {
    private val sm: SensorManager? = runCatching { context.applicationContext.getSystemService(SensorManager::class.java) }.getOrNull()
    private val gyro: Sensor? = sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private var thread: HandlerThread? = null

    val available: Boolean get() = gyro != null

    @Volatile var pitchRad: Float = 0f
        private set
    @Volatile var rollRad: Float = 0f
        private set
    private var lastNs = 0L

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            if (lastNs != 0L) {
                val dt = ((e.timestamp - lastNs) / 1e9f).coerceIn(0f, 0.05f)
                val leak = exp(-dt / TAU)
                // Araç yunuslaması = aygıt X ekseni çevresinde (işaret ters), yalpa = aygıt Z çevresinde (Z arkaya bakar).
                pitchRad = ((pitchRad - e.values[0] * dt) * leak).coerceIn(-LIMIT, LIMIT)
                rollRad = ((rollRad - e.values[2] * dt) * leak).coerceIn(-LIMIT, LIMIT)
            }
            lastNs = e.timestamp
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun start() {
        val s = gyro ?: return
        if (thread != null) return
        val t = HandlerThread("surround-gyro").apply { start() }
        thread = t
        lastNs = 0L
        runCatching { sm?.registerListener(listener, s, SensorManager.SENSOR_DELAY_GAME, Handler(t.looper)) }
    }

    fun stop() {
        runCatching { sm?.unregisterListener(listener) }
        thread?.quitSafely()
        thread = null
        pitchRad = 0f; rollRad = 0f
    }

    companion object {
        private const val TAU = 0.4f
        private val LIMIT = Math.toRadians(2.0).toFloat()

        /**
         * Dünya → gövde 3×3 matrisi (sütun-öncelikli, glUniformMatrix3fv için).
         * Gövde→dünya R = Ry(pitch)·Rx(roll); dünya→gövde = Rᵀ.
         */
        fun worldToBody(pitch: Float, roll: Float): FloatArray {
            val cp = cos(pitch); val sp = sin(pitch); val cr = cos(roll); val sr = sin(roll)
            // R = Ry * Rx (satır-öncelikli)
            val r = arrayOf(
                floatArrayOf(cp, sp * sr, sp * cr),
                floatArrayOf(0f, cr, -sr),
                floatArrayOf(-sp, cp * sr, cp * cr),
            )
            // M = Rᵀ; sütun-öncelikli dizi: M[col][row] = Rᵀ[row][col] = R[col][row] → satır-öncelikli R'nin düz hâli
            return floatArrayOf(
                r[0][0], r[0][1], r[0][2],
                r[1][0], r[1][1], r[1][2],
                r[2][0], r[2][1], r[2][2],
            )
        }
    }
}
