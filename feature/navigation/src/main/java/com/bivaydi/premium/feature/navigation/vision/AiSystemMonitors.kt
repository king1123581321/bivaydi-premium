package com.bivaydi.premium.feature.navigation.vision

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.PowerManager
import android.util.Log

/**
 * Isı (PowerManager, API 29+) ve bellek (ComponentCallbacks2) dinleyicileri. Yalnız [start]–[stop] arasında
 * kayıtlıdır; motor boşa çıkınca kaldırılır (sızıntı yok). Geri çağrılar ana iş parçacığında gelir.
 */
internal class AiSystemMonitors(
    context: Context,
    private val onThermal: (ThermalLevel) -> Unit,
    private val onTrim: (TrimAction) -> Unit,
) {
    private val app = context.applicationContext
    private val pm = app.getSystemService(PowerManager::class.java)
    private var started = false

    private val thermalListener = PowerManager.OnThermalStatusChangedListener { status ->
        onThermal(ThermalLevel.fromPowerManager(status))
    }

    private val callbacks = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            val a = TrimAction.forTrimLevel(level)
            if (a != TrimAction.NONE) onTrim(a)
        }
        @Deprecated("ComponentCallbacks")
        override fun onLowMemory() = onTrim(TrimAction.PAUSE_AND_RELEASE)
        override fun onConfigurationChanged(newConfig: Configuration) = Unit
    }

    @Synchronized fun start() {
        if (started) return
        started = true
        runCatching {
            pm?.addThermalStatusListener(app.mainExecutor, thermalListener)
            onThermal(ThermalLevel.fromPowerManager(pm?.currentThermalStatus ?: 0))
        }.onFailure { Log.w(TAG, "Isı dinleyicisi eklenemedi", it) }
        runCatching { app.registerComponentCallbacks(callbacks) }
    }

    @Synchronized fun stop() {
        if (!started) return
        started = false
        runCatching { pm?.removeThermalStatusListener(thermalListener) }
        runCatching { app.unregisterComponentCallbacks(callbacks) }
    }

    private companion object { const val TAG = "BivaydiAI" }
}
