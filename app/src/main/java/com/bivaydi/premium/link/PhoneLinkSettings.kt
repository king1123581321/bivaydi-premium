package com.bivaydi.premium.link

import android.content.Context

/**
 * Telefon bağlantısı ayarları (uygulamaya özel SharedPreferences). Sunucu adresi VARSAYILAN BOŞ: sahibi girer.
 * Araç jetonu sunucunun verdiği imzalı jetondur; yalnız bu cihazda durur, günlüğe/ekrana yazılmaz.
 */
class PhoneLinkSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("bivaydi_phonelink", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(v) { prefs.edit().putBoolean(KEY_ENABLED, v).apply() }

    /** "https://host[:port]" ya da null. */
    var origin: String?
        get() = LinkUrls.normalizeOrigin(prefs.getString(KEY_ORIGIN, null))
        set(v) { prefs.edit().putString(KEY_ORIGIN, v).apply() }

    val carId: String? get() = prefs.getString(KEY_CAR, null)
    val token: String? get() = prefs.getString(KEY_TOKEN, null)

    fun saveRegistration(carId: String, token: String) {
        prefs.edit().putString(KEY_CAR, carId).putString(KEY_TOKEN, token).apply()
    }

    fun clearRegistration() {
        prefs.edit().remove(KEY_CAR).remove(KEY_TOKEN).apply()
    }

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_ORIGIN = "origin"
        const val KEY_CAR = "car_id"
        const val KEY_TOKEN = "car_token"
    }
}
