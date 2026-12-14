package com.bivaydi.premium.floating

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.bivaydi.premium.BivaydiApp
import com.bivaydi.premium.MainActivity
import com.bivaydi.premium.home.HomeRedirect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Uygulamaların üstünde göster" denetleyicisi: bivaydi'nin kendi (orta ekran) penceresi görünür mü, izin var mı,
 * servis çalışmalı mı. Gösterge etkinlikleri (ClusterCast / ClusterMirror) sayılmaz: onlar başka ekranda durur,
 * orta ekranda başka bir uygulama öndeyken yüzen panel yine görünmeli.
 *
 * İzin: SYSTEM_ALERT_WINDOW (manifestte zaten var; API 31'de kullanıcı "Diğer uygulamaların üzerinde gösterme"
 * sayfasından verir). DiLink sayfayı açmazsa yerel ADB: `appops set <bu paket> SYSTEM_ALERT_WINDOW allow`
 * (AdbCommandPolicy beyaz listesi yalnız kendi paketimiz için).
 */
object FloatingOverlay {
    private val _mainVisible = MutableStateFlow(false)
    /** bivaydi'nin orta ekran etkinliklerinden biri STARTED mı (öyleyse yüzen panel gizli). */
    val mainVisible: StateFlow<Boolean> = _mainVisible.asStateFlow()

    private val _permission = MutableStateFlow(false)
    val permission: StateFlow<Boolean> = _permission.asStateFlow()

    @Volatile private var installed = false
    private var started = 0

    /** Application.onCreate'te bir kez (yalnız dinleyici kaydı; ucuz). */
    fun install(app: Application) {
        if (installed) return
        installed = true
        _permission.value = granted(app)
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (!counts(activity)) return
                started++; _mainVisible.value = started > 0
            }
            override fun onActivityStopped(activity: Activity) {
                if (!counts(activity)) return
                started = (started - 1).coerceAtLeast(0); _mainVisible.value = started > 0
            }
            override fun onActivityResumed(activity: Activity) {
                // Ayarlar'dan izin verip dönünce: durum ve servis hemen eşlensin.
                if (activity is MainActivity) sync(activity)
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** Gösterge ekranındaki etkinlikler orta ekranı kaplamaz (sınıf denetimi; R8 adları kısaltsa da doğru). */
    private fun counts(activity: Activity): Boolean =
        activity !is com.bivaydi.premium.cluster.ClusterCastActivity &&
            activity !is com.bivaydi.premium.feature.launcher.ClusterMirrorActivity

    fun granted(ctx: Context): Boolean = HomeRedirect.overlayGranted(ctx)

    fun mode(ctx: Context): FloatingMode = runCatching {
        FloatingMode.fromIndex((ctx.applicationContext as BivaydiApp).container.settings.floatingMode.value)
    }.getOrDefault(FloatingMode.Off)

    /** Servis çalışmalı mı: ayar açık + izin. (Ekran/ön plan durumunu servis kendisi izler.) */
    fun shouldRun(ctx: Context): Boolean = mode(ctx) != FloatingMode.Off && granted(ctx)

    /** Ayar / izin değişince ve uygulama açılışında: izin durumunu tazeler, servisi başlatır ya da durdurur. */
    fun sync(ctx: Context) {
        val app = ctx.applicationContext
        _permission.value = granted(app)
        val svc = Intent(app, FloatingService::class.java)
        if (shouldRun(app)) {
            if (!FloatingService.running) runCatching { ContextCompat.startForegroundService(app, svc) }
        } else if (FloatingService.running) {
            runCatching { app.stopService(svc) }
        }
    }

    /** İzin sayfası (DiLink açmazsa uygulama bilgisi sayfasına düşer; ayrıca ADB düğmesi önerilir). */
    fun openPermissionSettings(ctx: Context) = HomeRedirect.openOverlaySettings(ctx)

    /** İzin sayfası bu cihazda var mı (yoksa Ayarlar satırı doğrudan ADB yolunu önerir). */
    fun permissionPageExists(ctx: Context): Boolean = runCatching {
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).resolveActivity(ctx.packageManager) != null
    }.getOrDefault(false)

    // ---- Konum (kalıcı): balon / bilgi hapı kenarı ve yükseklik oranı ----
    private const val PREFS = "floating_overlay"
    private const val KEY_SIDE = "side"
    private const val KEY_Y = "y_fraction"

    fun loadSpot(ctx: Context): Pair<FloatingSnap.Side, Float> {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val side = if (p.getInt(KEY_SIDE, 1) == 0) FloatingSnap.Side.Start else FloatingSnap.Side.End
        return side to p.getFloat(KEY_Y, 0.3f)
    }

    fun saveSpot(ctx: Context, side: FloatingSnap.Side, yFraction: Float) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_SIDE, if (side == FloatingSnap.Side.Start) 0 else 1)
            .putFloat(KEY_Y, yFraction.coerceIn(0f, 1f))
            .apply()
    }

    /** bivaydi'yi öne getir (isteğe bağlı sekme). SYSTEM_ALERT_WINDOW sahibi uygulama arka plandan etkinlik açabilir. */
    fun openApp(ctx: Context, tab: String? = null) {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        if (tab != null) i.putExtra("tab", tab)
        runCatching { ctx.startActivity(i) }
    }

    /** Başka bir uygulamayı aç (son uygulamalar). */
    fun launch(ctx: Context, pkg: String): Boolean = runCatching {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
        true
    }.getOrDefault(false)
}
