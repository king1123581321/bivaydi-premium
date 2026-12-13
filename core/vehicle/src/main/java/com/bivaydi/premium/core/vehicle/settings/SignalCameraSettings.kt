package com.bivaydi.premium.core.vehicle.settings

import android.content.Context
import com.bivaydi.premium.core.vehicle.camera.SignalCameraConfig
import com.bivaydi.premium.core.vehicle.camera.SignalCameraPlacement
import com.bivaydi.premium.core.vehicle.camera.SignalCameraShape
import com.bivaydi.premium.core.vehicle.camera.SignalCameraSize
import com.bivaydi.premium.core.vehicle.camera.SignalCameraTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Sinyal kamerası tercihleri (süreç tekili, kendi SharedPreferences dosyası). Kamera kimlikleri burada DEĞİL:
 * kör nokta penceresiyle aynı eşleme ([AppSettings.blindSpotLeftCameraId] / [AppSettings.blindSpotRightCameraId])
 * kullanılır, kullanıcı tarafları bir kez eşler.
 */
class SignalCameraSettings private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("bivaydi_signal_camera", Context.MODE_PRIVATE)

    private fun b(key: String, def: Boolean) = MutableStateFlow(prefs.getBoolean(key, def))
    private fun i(key: String, def: Int) = MutableStateFlow(prefs.getInt(key, def))

    private val _enabled = b(K_ENABLED, false)
    /** Açıkken eski köşe penceresinin (BlindSpotCameraOverlay) yerini alır; radar uyarısını da bu pencere gösterir. */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()
    fun setEnabled(v: Boolean) { prefs.edit().putBoolean(K_ENABLED, v).apply(); _enabled.value = v }

    private val _target = i(K_TARGET, SignalCameraTarget.CLUSTER_ELSE_CENTER.ordinal)
    val target: StateFlow<Int> = _target.asStateFlow()
    fun setTarget(v: Int) { prefs.edit().putInt(K_TARGET, v).apply(); _target.value = v }

    private val _placement = i(K_PLACEMENT, SignalCameraPlacement.SIGNAL_SIDE.ordinal)
    val placement: StateFlow<Int> = _placement.asStateFlow()
    fun setPlacement(v: Int) { prefs.edit().putInt(K_PLACEMENT, v).apply(); _placement.value = v }

    private val _shape = i(K_SHAPE, SignalCameraShape.CIRCLE.ordinal)
    val shape: StateFlow<Int> = _shape.asStateFlow()
    fun setShape(v: Int) { prefs.edit().putInt(K_SHAPE, v).apply(); _shape.value = v }

    private val _size = i(K_SIZE, SignalCameraSize.MEDIUM.ordinal)
    val size: StateFlow<Int> = _size.asStateFlow()
    fun setSize(v: Int) { prefs.edit().putInt(K_SIZE, v).apply(); _size.value = v }

    private val _closeDelayMs = i(K_CLOSE_DELAY, SignalCameraConfig.DEFAULT_CLOSE_DELAY_MS.toInt())
    val closeDelayMs: StateFlow<Int> = _closeDelayMs.asStateFlow()
    fun setCloseDelayMs(v: Int) { prefs.edit().putInt(K_CLOSE_DELAY, v).apply(); _closeDelayMs.value = v }

    private val _maxSpeedKmh = i(K_MAX_SPEED, 0)
    val maxSpeedKmh: StateFlow<Int> = _maxSpeedKmh.asStateFlow()
    fun setMaxSpeedKmh(v: Int) { prefs.edit().putInt(K_MAX_SPEED, v).apply(); _maxSpeedKmh.value = v }

    private val _hideInReverse = b(K_HIDE_R, true)
    val hideInReverse: StateFlow<Boolean> = _hideInReverse.asStateFlow()
    fun setHideInReverse(v: Boolean) { prefs.edit().putBoolean(K_HIDE_R, v).apply(); _hideInReverse.value = v }

    private val _radarAlerts = b(K_RADAR, true)
    val radarAlerts: StateFlow<Boolean> = _radarAlerts.asStateFlow()
    fun setRadarAlerts(v: Boolean) { prefs.edit().putBoolean(K_RADAR, v).apply(); _radarAlerts.value = v }

    /** Eşleme sihirbazı tamamlandı mı (ayarda "kullanıcı eşledi" rozeti; DiLink eşlemesi doğrulanmış sayılmaz). */
    private val _mappedByUser = b(K_MAPPED, false)
    val mappedByUser: StateFlow<Boolean> = _mappedByUser.asStateFlow()
    fun setMappedByUser(v: Boolean) { prefs.edit().putBoolean(K_MAPPED, v).apply(); _mappedByUser.value = v }

    /** Güncel değerlerden yapılandırma (kimlikler [app]'teki kör nokta eşlemesinden). */
    fun config(app: AppSettings): SignalCameraConfig = SignalCameraConfig(
        enabled = enabled.value,
        target = SignalCameraTarget.fromOrdinal(target.value),
        placement = SignalCameraPlacement.fromOrdinal(placement.value),
        shape = SignalCameraShape.fromOrdinal(shape.value),
        size = SignalCameraSize.fromOrdinal(size.value),
        closeDelayMs = closeDelayMs.value.toLong(),
        maxSpeedKmh = maxSpeedKmh.value,
        hideInReverse = hideInReverse.value,
        radarAlerts = radarAlerts.value,
        leftCameraId = app.blindSpotLeftCameraId.value,
        rightCameraId = app.blindSpotRightCameraId.value,
    )

    companion object {
        private const val K_ENABLED = "enabled"
        private const val K_TARGET = "target"
        private const val K_PLACEMENT = "placement"
        private const val K_SHAPE = "shape"
        private const val K_SIZE = "size"
        private const val K_CLOSE_DELAY = "close_delay_ms"
        private const val K_MAX_SPEED = "max_speed_kmh"
        private const val K_HIDE_R = "hide_in_reverse"
        private const val K_RADAR = "radar_alerts"
        private const val K_MAPPED = "mapped_by_user"

        @Volatile private var instance: SignalCameraSettings? = null
        fun get(context: Context): SignalCameraSettings =
            instance ?: synchronized(this) { instance ?: SignalCameraSettings(context).also { instance = it } }
    }
}
