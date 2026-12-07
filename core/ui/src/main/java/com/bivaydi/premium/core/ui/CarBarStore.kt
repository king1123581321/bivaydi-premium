package com.bivaydi.premium.core.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Araç kontrol çubuğu ayarı (kendi SharedPreferences dosyası; [ButtonStyleStore] gibi). Biçim: [CarBarConfig.encode]. */
class CarBarStore private constructor(app: Context) {
    private val prefs = app.getSharedPreferences("bivaydi_car_bar", Context.MODE_PRIVATE)
    private val _config = MutableStateFlow(CarBarConfig.decode(prefs.getString(KEY, null)))
    val config: StateFlow<CarBarConfig> = _config.asStateFlow()

    fun update(c: CarBarConfig) {
        if (c == _config.value) return
        _config.value = c
        prefs.edit().putString(KEY, c.encode()).apply()
    }

    fun setEnabled(on: Boolean) = update(_config.value.copy(enabled = on))

    companion object {
        private const val KEY = "config"
        @Volatile private var instance: CarBarStore? = null
        fun get(context: Context): CarBarStore =
            instance ?: synchronized(this) { instance ?: CarBarStore(context.applicationContext).also { instance = it } }
    }
}

@Composable
fun rememberCarBarStore(): CarBarStore {
    val ctx = LocalContext.current
    return remember { CarBarStore.get(ctx) }
}
