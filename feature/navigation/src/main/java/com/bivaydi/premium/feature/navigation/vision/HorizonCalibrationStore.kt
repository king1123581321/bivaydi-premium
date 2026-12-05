package com.bivaydi.premium.feature.navigation.vision

import android.content.Context

/**
 * Kamera başına ufuk kalibrasyonu: YZ'nin öğrendiği ufuk/sapma ve kullanıcının elle ayarı.
 * Bir sonraki açılışta [HorizonEstimator.seed] ile hemen kullanılır.
 */
class HorizonCalibrationStore(context: Context) {
    private val prefs = context.getSharedPreferences("bivaydi_horizon", Context.MODE_PRIVATE)

    data class Learned(val horizonFraction: Float, val yawOffsetFraction: Float)

    fun learned(cameraId: String): Learned? {
        val h = prefs.getFloat("h_$cameraId", Float.NaN)
        if (!h.isFinite()) return null
        return Learned(h, prefs.getFloat("y_$cameraId", 0f))
    }

    fun saveLearned(cameraId: String, horizonFraction: Float, yawOffsetFraction: Float) {
        prefs.edit().putFloat("h_$cameraId", horizonFraction).putFloat("y_$cameraId", yawOffsetFraction).apply()
    }

    fun isManual(cameraId: String): Boolean = prefs.getBoolean("m_$cameraId", false)

    /** Elle ayarlanmış ufuk (yoksa null). */
    fun manualHorizon(cameraId: String): Float? = prefs.getFloat("mh_$cameraId", Float.NaN).takeIf { it.isFinite() }

    fun setManual(cameraId: String, manual: Boolean, horizonFraction: Float? = null) {
        val e = prefs.edit().putBoolean("m_$cameraId", manual)
        if (horizonFraction != null) e.putFloat("mh_$cameraId", horizonFraction)
        e.apply()
    }
}
