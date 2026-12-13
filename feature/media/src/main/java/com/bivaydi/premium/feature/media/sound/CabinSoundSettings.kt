package com.bivaydi.premium.feature.media.sound

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Kabin ses paketi tercihleri (ayrı SharedPreferences dosyası; paylaşılan AppSettings'e dokunmaz). */
class CabinSoundSettings(context: Context) {
    private val prefs = context.getSharedPreferences("bivaydi_cabin_sound", Context.MODE_PRIVATE)

    /** Varsayılan KAPALI. */
    private val _enabled = MutableStateFlow(prefs.getBoolean(K_ENABLED, false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()
    fun setEnabled(v: Boolean) { prefs.edit().putBoolean(K_ENABLED, v).apply(); _enabled.value = v }

    private val _pack = MutableStateFlow(CabinSoundPack.byId(prefs.getString(K_PACK, null)))
    val pack: StateFlow<CabinSoundPack> = _pack.asStateFlow()
    fun setPack(v: CabinSoundPack) { prefs.edit().putString(K_PACK, v.id).apply(); _pack.value = v }

    /** 0..1 (medya çıkışının üstünde ek çarpan; sistem medya düzeyi de geçerli). */
    private val _volume = MutableStateFlow(prefs.getFloat(K_VOLUME, 0.5f).coerceIn(0f, 1f))
    val volume: StateFlow<Float> = _volume.asStateFlow()
    fun setVolume(v: Float, persist: Boolean = true) {
        val c = v.coerceIn(0f, 1f)
        if (persist) prefs.edit().putFloat(K_VOLUME, c).apply()
        _volume.value = c
    }

    private val _mediaMode = MutableStateFlow(
        MediaMixMode.entries.firstOrNull { it.name == prefs.getString(K_MEDIA, null) } ?: MediaMixMode.DUCK,
    )
    val mediaMode: StateFlow<MediaMixMode> = _mediaMode.asStateFlow()
    fun setMediaMode(v: MediaMixMode) { prefs.edit().putString(K_MEDIA, v.name).apply(); _mediaMode.value = v }

    /** Varsayılan AÇIK: P'de ve dururken sessiz. */
    private val _onlyWhileDriving = MutableStateFlow(prefs.getBoolean(K_DRIVING, true))
    val onlyWhileDriving: StateFlow<Boolean> = _onlyWhileDriving.asStateFlow()
    fun setOnlyWhileDriving(v: Boolean) { prefs.edit().putBoolean(K_DRIVING, v).apply(); _onlyWhileDriving.value = v }

    private companion object {
        const val K_ENABLED = "enabled"
        const val K_PACK = "pack"
        const val K_VOLUME = "volume"
        const val K_MEDIA = "media_mode"
        const val K_DRIVING = "only_driving"
    }
}
