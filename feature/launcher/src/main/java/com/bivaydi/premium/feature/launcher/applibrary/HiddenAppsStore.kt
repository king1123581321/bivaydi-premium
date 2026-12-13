package com.bivaydi.premium.feature.launcher.applibrary

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Gizli uygulamalar (yalnız bu cihazda, SharedPreferences): paket kümesi + isteğe bağlı gizli klasör PIN'i
 * ([PinHash] tuzlu özeti; düz PIN saklanmaz). Değişiklik anında [AppLibraryRepository.apps]'e yansır; böylece
 * Uygulama Arşivi, arama, widget'lar, alt çubuk ve son kullanılanlar gizli uygulamayı göstermez.
 * Sistem uygulama listesine dokunulmaz; uygulama devre dışı bırakılmaz ya da kaldırılmaz.
 */
class HiddenAppsStore private constructor(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _hidden = MutableStateFlow(prefs.getStringSet(KEY_HIDDEN, emptySet())?.toSet() ?: emptySet())
    val hidden: StateFlow<Set<String>> = _hidden.asStateFlow()

    private val _hasPin = MutableStateFlow(!prefs.getString(KEY_PIN, null).isNullOrBlank())
    val hasPin: StateFlow<Boolean> = _hasPin.asStateFlow()

    fun setHidden(packageName: String, hide: Boolean) {
        val next = if (hide) _hidden.value + packageName else _hidden.value - packageName
        if (next == _hidden.value) return
        _hidden.value = next
        prefs.edit().putStringSet(KEY_HIDDEN, HashSet(next)).apply()
        AppLibraryRepository.applyHidden(next)
    }

    /** PIN koyar ya da değiştirir; geçersizse false. */
    fun setPin(pin: String): Boolean {
        val rec = PinHash.record(pin) ?: return false
        prefs.edit().putString(KEY_PIN, rec).apply()
        _hasPin.value = true
        return true
    }

    fun clearPin() {
        prefs.edit().remove(KEY_PIN).apply()
        _hasPin.value = false
    }

    fun verifyPin(pin: String): Boolean = PinHash.verify(pin, prefs.getString(KEY_PIN, null))

    companion object {
        private const val PREFS = "hidden_apps"
        private const val KEY_HIDDEN = "hidden"
        private const val KEY_PIN = "pin_record"

        @Volatile private var instance: HiddenAppsStore? = null

        fun get(context: Context): HiddenAppsStore =
            instance ?: synchronized(this) {
                instance ?: HiddenAppsStore(context.applicationContext).also { instance = it }
            }
    }
}
