package com.bivaydi.premium.core.vehicle.extras

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Aşama 6" ek özelliklerinin tercihleri (ayrı dosya: `bivaydi_extras`; AppSettings'e dokunmaz).
 * Hepsi uygulama içidir; hiçbiri araca yazmaz.
 */
class ExtrasSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("bivaydi_extras", Context.MODE_PRIVATE)

    private fun bool(key: String, def: Boolean) = MutableStateFlow(prefs.getBoolean(key, def))
    private fun putBool(key: String, flow: MutableStateFlow<Boolean>, v: Boolean) { prefs.edit().putBoolean(key, v).apply(); flow.value = v }

    /** Yorgunluk hatırlatıcısı (2 sa kesintisiz sürüşte mola önerisi). Varsayılan AÇIK. */
    private val _fatigue = bool("fatigue_reminder", true)
    val fatigueReminder: StateFlow<Boolean> = _fatigue.asStateFlow()
    fun setFatigueReminder(v: Boolean) = putBool("fatigue_reminder", _fatigue, v)

    /** Bozuk yol hafızası (ivmeölçer + GPS, yalnız bu cihazda). Varsayılan AÇIK. */
    private val _hazards = bool("road_hazards", true)
    val roadHazards: StateFlow<Boolean> = _hazards.asStateFlow()
    fun setRoadHazards(v: Boolean) = putBool("road_hazards", _hazards, v)

    /** Rutin hedef önerisi ("Eve mi gidiyorsunuz?"). Varsayılan AÇIK. */
    private val _routine = bool("routine_suggestions", true)
    val routineSuggestions: StateFlow<Boolean> = _routine.asStateFlow()
    fun setRoutineSuggestions(v: Boolean) = putBool("routine_suggestions", _routine, v)

    /** Gelen mesajları sesli oku (WhatsApp/SMS/Telegram). Varsayılan KAPALI. */
    private val _readMessages = bool("read_messages", false)
    val readMessages: StateFlow<Boolean> = _readMessages.asStateFlow()
    fun setReadMessages(v: Boolean) = putBool("read_messages", _readMessages, v)

    /** Mola modunda ekran açık kalsın. Varsayılan AÇIK. */
    private val _restKeepOn = bool("rest_keep_screen_on", true)
    val restKeepScreenOn: StateFlow<Boolean> = _restKeepOn.asStateFlow()
    fun setRestKeepScreenOn(v: Boolean) = putBool("rest_keep_screen_on", _restKeepOn, v)

    /** Home Assistant "eve varış" webhook'u. Varsayılan KAPALI. */
    private val _haEnabled = bool("ha_enabled", false)
    val homeAssistantEnabled: StateFlow<Boolean> = _haEnabled.asStateFlow()
    fun setHomeAssistantEnabled(v: Boolean) = putBool("ha_enabled", _haEnabled, v)

    private val _haUrl = MutableStateFlow(prefs.getString("ha_url", "") ?: "")
    val homeAssistantUrl: StateFlow<String> = _haUrl.asStateFlow()
    fun setHomeAssistantUrl(v: String) { val t = v.trim(); prefs.edit().putString("ha_url", t).apply(); _haUrl.value = t }
}
