package com.bivaydi.premium.core.vehicle.dashcam

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Dashcam + Nöbetçi tercihleri (kendi prefs dosyası; AppSettings ile çakışmaz). */
class DashcamSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("bivaydi_dashcam", Context.MODE_PRIVATE)

    private fun <T> flow(v: T) = MutableStateFlow(v)

    // ---- Dashcam
    private val _enabled = flow(prefs.getBoolean("enabled", false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()
    fun setEnabled(v: Boolean) { prefs.edit().putBoolean("enabled", v).apply(); _enabled.value = v }

    private val _mode = flow(RecordMode.fromKey(prefs.getString("mode", null)))
    val mode: StateFlow<RecordMode> = _mode.asStateFlow()
    fun setMode(v: RecordMode) { prefs.edit().putString("mode", v.key).apply(); _mode.value = v }

    private val _clip = flow(ClipLength.fromKey(prefs.getString("clip", null)))
    val clipLength: StateFlow<ClipLength> = _clip.asStateFlow()
    fun setClipLength(v: ClipLength) { prefs.edit().putString("clip", v.key).apply(); _clip.value = v }

    /** Döngüsel kota (GB). */
    private val _quotaGb = flow(prefs.getInt("quota_gb", 8))
    val quotaGb: StateFlow<Int> = _quotaGb.asStateFlow()
    fun setQuotaGb(v: Int) { val c = v.coerceIn(1, 128); prefs.edit().putInt("quota_gb", c).apply(); _quotaGb.value = c }

    private val _autoProtect = flow(prefs.getBoolean("auto_protect", true))
    val autoProtectHardBrake: StateFlow<Boolean> = _autoProtect.asStateFlow()
    fun setAutoProtectHardBrake(v: Boolean) { prefs.edit().putBoolean("auto_protect", v).apply(); _autoProtect.value = v }

    /** Sert fren hassasiyeti 0..1 (0 = 8 m/s², 1 = 4 m/s²). */
    private val _brakeSens = flow(prefs.getFloat("brake_sens", 0.5f))
    val brakeSensitivity: StateFlow<Float> = _brakeSens.asStateFlow()
    fun setBrakeSensitivity(v: Float) { val c = v.coerceIn(0f, 1f); prefs.edit().putFloat("brake_sens", c).apply(); _brakeSens.value = c }

    /** Seçilen kamera kümesi (ilk = birincil). Boş → AR'nin seçtiği/ilk kamera. */
    private val _cameras = flow(prefs.getString("cameras", "").orEmpty().split(',').filter { it.isNotBlank() })
    val cameras: StateFlow<List<String>> = _cameras.asStateFlow()
    fun setCameras(v: List<String>) {
        val c = v.distinct().take(4)
        prefs.edit().putString("cameras", c.joinToString(",")).apply(); _cameras.value = c
    }

    // ---- Nöbetçi
    private val _sentryVision = flow(prefs.getBoolean("sentry_vision", true))
    /** Nöbetçide kamera + cihaz üstü algılama (kapalıysa yalnız ivmeölçer darbe algısı). */
    val sentryVision: StateFlow<Boolean> = _sentryVision.asStateFlow()
    fun setSentryVision(v: Boolean) { prefs.edit().putBoolean("sentry_vision", v).apply(); _sentryVision.value = v }

    private val _labels = flow(
        prefs.getString("sentry_labels", null)?.split(',')?.mapNotNull { SentryLabel.fromKey(it) }?.toSet()
            ?: SentryLabel.entries.toSet(),
    )
    val sentryLabels: StateFlow<Set<SentryLabel>> = _labels.asStateFlow()
    fun setSentryLabels(v: Set<SentryLabel>) { prefs.edit().putString("sentry_labels", v.joinToString(",") { it.key }).apply(); _labels.value = v }

    private val _notifyPhone = flow(prefs.getBoolean("notify_phone", true))
    /** CarLink açıksa olay meta verisi + küçük JPEG telefona gider. */
    val notifyPhone: StateFlow<Boolean> = _notifyPhone.asStateFlow()
    fun setNotifyPhone(v: Boolean) { prefs.edit().putBoolean("notify_phone", v).apply(); _notifyPhone.value = v }

    private val _safeRadius = flow(prefs.getInt("safe_radius_m", 150))
    val safeRadiusM: StateFlow<Int> = _safeRadius.asStateFlow()
    fun setSafeRadiusM(v: Int) { val c = v.coerceIn(50, 1000); prefs.edit().putInt("safe_radius_m", c).apply(); _safeRadius.value = c }

    private val _safeHome = flow(prefs.getBoolean("safe_home", true))
    val safeAtHome: StateFlow<Boolean> = _safeHome.asStateFlow()
    fun setSafeAtHome(v: Boolean) { prefs.edit().putBoolean("safe_home", v).apply(); _safeHome.value = v }

    private val _safeWork = flow(prefs.getBoolean("safe_work", true))
    val safeAtWork: StateFlow<Boolean> = _safeWork.asStateFlow()
    fun setSafeAtWork(v: Boolean) { prefs.edit().putBoolean("safe_work", v).apply(); _safeWork.value = v }

    /** Pil eşiği (%) — doğrulanmış SoC altına inince nöbetçi durur. */
    private val _socThreshold = flow(prefs.getInt("soc_threshold", 20))
    val socThreshold: StateFlow<Int> = _socThreshold.asStateFlow()
    fun setSocThreshold(v: Int) { val c = v.coerceIn(5, 80); prefs.edit().putInt("soc_threshold", c).apply(); _socThreshold.value = c }

    /** SoC okunamıyorsa nöbetçi en çok bu kadar saat çalışır. */
    private val _unverifiedHours = flow(prefs.getInt("unverified_hours", 6))
    val unverifiedMaxHours: StateFlow<Int> = _unverifiedHours.asStateFlow()
    fun setUnverifiedMaxHours(v: Int) { val c = v.coerceIn(1, 48); prefs.edit().putInt("unverified_hours", c).apply(); _unverifiedHours.value = c }
}
