package com.bivaydi.premium.core.vehicle.perf

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Arka plan döngülerinin temposu (performans/ısınma). Yalnız okur: ön planda etkinlik var mı, ekran açık mı,
 * işlemci ısınma düzeyi (PowerManager termal durumu). Araca hiçbir komut yok.
 *
 * Kullanım: `delay(RuntimePace.scaled(1_000))` — ön planda + serinken 1 sn, arka planda 3 sn, ekran kapalıyken 8 sn;
 * ısınmada ayrıca ×2 / ×3. Güvenlikle ilgili döngüler (dashcam, sürüş kilidi hızı) bunu KULLANMAZ;
 * kör nokta kamerası gibi arka planda da hızlı kalması gerekenler yalnız [thermalScaled] kullanır.
 */
object RuntimePace {
    /** Uygulamanın görünür (STARTED) bir etkinliği var mı. */
    private val _foreground = MutableStateFlow(false)
    val foreground: StateFlow<Boolean> = _foreground.asStateFlow()

    private val _screenOn = MutableStateFlow(true)
    val screenOn: StateFlow<Boolean> = _screenOn.asStateFlow()

    /** PowerManager.THERMAL_STATUS_* (0 = yok … 6 = kapanma). */
    private val _thermal = MutableStateFlow(0)
    val thermal: StateFlow<Int> = _thermal.asStateFlow()

    @Volatile private var installed = false
    private var started = 0

    /** Application.onCreate'te bir kez (ucuz: dinleyici kaydı). */
    fun install(app: Application) {
        if (installed) return
        installed = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) { started++; _foreground.value = started > 0 }
            override fun onActivityStopped(activity: Activity) { started = (started - 1).coerceAtLeast(0); _foreground.value = started > 0 }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        runCatching {
            val pm = app.getSystemService(PowerManager::class.java)
            _screenOn.value = pm?.isInteractive ?: true
            _thermal.value = pm?.currentThermalStatus ?: 0
            pm?.addThermalStatusListener(app.mainExecutor) { status -> _thermal.value = status }
        }
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            app.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    when (intent.action) {
                        Intent.ACTION_SCREEN_ON -> _screenOn.value = true
                        Intent.ACTION_SCREEN_OFF -> _screenOn.value = false
                    }
                }
            }, filter)
        }
    }

    /** Saf çarpan hesabı (birim testli). */
    fun factor(foreground: Boolean, screenOn: Boolean, thermalStatus: Int): Int {
        val base = when {
            !screenOn -> SCREEN_OFF_FACTOR
            !foreground -> BACKGROUND_FACTOR
            else -> 1
        }
        return base * thermalFactor(thermalStatus)
    }

    /** Isınma çarpanı: MODERATE(2) ×2, SEVERE(3)+ ×3. */
    fun thermalFactor(thermalStatus: Int): Int = when {
        thermalStatus >= THERMAL_SEVERE -> 3
        thermalStatus >= THERMAL_MODERATE -> 2
        else -> 1
    }

    /** Şu anki çarpan. */
    fun currentFactor(): Int = factor(_foreground.value, _screenOn.value, _thermal.value)

    /** [baseMs] × çarpan; [maxFactor] ile üst sınır (ör. otomasyon arka planda da makul tepki versin). */
    fun scaled(baseMs: Long, maxFactor: Int = Int.MAX_VALUE): Long = baseMs * currentFactor().coerceIn(1, maxFactor.coerceAtLeast(1))

    /** Yalnız ısınmaya göre yavaşlatma (arka planda da tepkisi önemli döngüler). */
    fun thermalScaled(baseMs: Long): Long = baseMs * thermalFactor(_thermal.value)

    /** Isınma "orta" ya da üstü mü (kare hızı düşürmek isteyen ekranlar için). */
    val isHot: Boolean get() = _thermal.value >= THERMAL_MODERATE

    const val BACKGROUND_FACTOR = 3
    const val SCREEN_OFF_FACTOR = 8
    const val THERMAL_MODERATE = 2 // PowerManager.THERMAL_STATUS_MODERATE
    const val THERMAL_SEVERE = 3 // PowerManager.THERMAL_STATUS_SEVERE
}
