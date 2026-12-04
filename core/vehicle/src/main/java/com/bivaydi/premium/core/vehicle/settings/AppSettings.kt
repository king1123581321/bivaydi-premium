package com.bivaydi.premium.core.vehicle.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Basit, kalıcı kullanıcı tercihleri (SharedPreferences + StateFlow). */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("bivaydi_settings", Context.MODE_PRIVATE)

    private fun intFlow(key: String, def: Int) = MutableStateFlow(prefs.getInt(key, def))
    private fun boolFlow(key: String, def: Boolean) = MutableStateFlow(prefs.getBoolean(key, def))
    private fun floatFlow(key: String, def: Float) = MutableStateFlow(prefs.getFloat(key, def))

    private val _projectionFps = intFlow("projection_fps", 30)
    val projectionFps: StateFlow<Int> = _projectionFps.asStateFlow()
    fun setProjectionFps(v: Int) { prefs.edit().putInt("projection_fps", v).apply(); _projectionFps.value = v }

    private val _preferHevc = boolFlow("prefer_hevc", false)
    val preferHevc: StateFlow<Boolean> = _preferHevc.asStateFlow()
    fun setPreferHevc(v: Boolean) { prefs.edit().putBoolean("prefer_hevc", v).apply(); _preferHevc.value = v }

    /** 0 = 12.3", 1 = 10.25", 2 = 8.8" */
    private val _clusterProfile = intFlow("cluster_profile", 1)
    val clusterProfile: StateFlow<Int> = _clusterProfile.asStateFlow()
    fun setClusterProfile(v: Int) { prefs.edit().putInt("cluster_profile", v).apply(); _clusterProfile.value = v }

    /** 0 = harita (_0), 1 = sade (_1) */
    private val _clusterLayout = intFlow("cluster_layout", 0)
    val clusterLayout: StateFlow<Int> = _clusterLayout.asStateFlow()
    fun setClusterLayout(v: Int) { prefs.edit().putInt("cluster_layout", v).apply(); _clusterLayout.value = v }

    private val _hudMirror = boolFlow("hud_mirror", true)
    val hudMirror: StateFlow<Boolean> = _hudMirror.asStateFlow()
    fun setHudMirror(v: Boolean) { prefs.edit().putBoolean("hud_mirror", v).apply(); _hudMirror.value = v }

    private val _hudBroadcastEnabled = boolFlow("hud_broadcast", false)
    val hudBroadcastEnabled: StateFlow<Boolean> = _hudBroadcastEnabled.asStateFlow()
    fun setHudBroadcastEnabled(v: Boolean) { prefs.edit().putBoolean("hud_broadcast", v).apply(); _hudBroadcastEnabled.value = v }

    private val _electricityPrice = floatFlow("electricity_price", 8.0f)
    val electricityPrice: StateFlow<Float> = _electricityPrice.asStateFlow()
    fun setElectricityPrice(v: Float) { prefs.edit().putFloat("electricity_price", v).apply(); _electricityPrice.value = v }

    private val _fuelPrice = floatFlow("fuel_price", 45.0f)
    val fuelPrice: StateFlow<Float> = _fuelPrice.asStateFlow()
    fun setFuelPrice(v: Float) { prefs.edit().putFloat("fuel_price", v).apply(); _fuelPrice.value = v }

    private val _iceConsumption = floatFlow("ice_l_100", 7.0f)
    val iceConsumption: StateFlow<Float> = _iceConsumption.asStateFlow()
    fun setIceConsumption(v: Float) { prefs.edit().putFloat("ice_l_100", v).apply(); _iceConsumption.value = v }
}
