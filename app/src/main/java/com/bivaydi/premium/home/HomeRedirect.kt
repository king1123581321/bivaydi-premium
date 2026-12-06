package com.bivaydi.premium.home

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.bivaydi.premium.BivaydiApp
import com.bivaydi.premium.MainActivity
import com.bivaydi.premium.core.vehicle.adb.AdbCommandPolicy
import com.bivaydi.premium.core.vehicle.home.HomeLauncherParser
import com.bivaydi.premium.memory.PrivilegedShell
import com.bivaydi.premium.memory.UsageAccess
import com.bivaydi.premium.memory.openAppInfo

/**
 * "Ana ekran tuşu bivaydi'yi açsın" (isteğe bağlı, varsayılan KAPALI).
 *
 * bivaydi HOME başlatıcısı OLMAZ (CLAUDE.md: manifestte HOME kategorisi yok). Bunun yerine [HomeRedirectService]
 * kullanım olaylarından (UsageStatsManager) sistem başlatıcısının öne geldiğini algılar ve bivaydi'yi öne getirir.
 * Arka plandan etkinlik başlatmak için Android 10+'da "Diğer uygulamaların üzerinde gösterme" (SYSTEM_ALERT_WINDOW)
 * izni gerekir. Araca hiçbir komut gönderilmez; yalnız kendi etkinliğimiz açılır.
 */
object HomeRedirect {
    private const val PREFS = "home_redirect"
    private const val KEY_LAUNCHER = "launcher_pkg"

    /**
     * Sistem başlatıcısı paket(ler)i (hızlı; ana iş parçacığında çağrılabilir):
     *  1) PackageManager: varsayılan HOME çözülebiliyorsa yalnız o; değilse tüm HOME adayları. Paket görünürlüğü
     *     (targetSdk 30+) yüzünden başlatıcı görünmeyebilir — manifeste HOME <intent> sorgusu EKLENEMEZ (CI reddeder).
     *  2) Önbellek: daha önce yerel ADB ile bulunan paket ([detectViaShell]).
     * DiLink'te büyük olasılıkla bir com.byd.* başlatıcısı (doğrulanmadı; Ayarlar'da gösterilir).
     */
    fun systemLaunchers(ctx: Context): Set<String> {
        val own = ctx.packageName
        val out = LinkedHashSet<String>()
        val pm = ctx.packageManager
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val default = runCatching {
            pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        }.getOrNull()
        if (HomeLauncherParser.isCandidate(default, own)) {
            out += default!!
        } else {
            runCatching {
                pm.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY)
                    .mapNotNull { it.activityInfo?.packageName }
                    .filterTo(out) { HomeLauncherParser.isCandidate(it, own) }
            }
        }
        if (out.isEmpty()) cachedLauncher(ctx)?.let { out += it }
        return out
    }

    private fun cachedLauncher(ctx: Context): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAUNCHER, null)
            ?.takeIf { HomeLauncherParser.isCandidate(it, ctx.packageName) }

    /**
     * Yerel ADB (ya da UID 2000 kabuğu) ile varsayılan ana ekranı SORGULAR ve önbelleğe yazar. Yalnız salt okunur,
     * beyaz listedeki [AdbCommandPolicy.RESOLVE_HOME] çalışır. ENGELLER: yalnız arka plan iş parçacığında çağırın.
     */
    fun detectViaShell(ctx: Context): String? {
        val out = PrivilegedShell.run(AdbCommandPolicy.RESOLVE_HOME, 4_000)
        val pkg = HomeLauncherParser.parseResolveActivity(out, ctx.packageName) ?: return null
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LAUNCHER, pkg).apply()
        return pkg
    }

    @Volatile private var rescanRequested = false

    /** Ayarlar'da "ADB ile bul" sonrası: servis başlatıcı listesini hemen yenilesin. */
    fun requestRescan() { rescanRequested = true }

    internal fun consumeRescan(): Boolean = rescanRequested.also { if (it) rescanRequested = false }

    fun enabled(ctx: Context): Boolean = runCatching {
        (ctx.applicationContext as BivaydiApp).container.settings.homeButtonRedirect.value
    }.getOrDefault(false)

    fun overlayGranted(ctx: Context): Boolean = runCatching { Settings.canDrawOverlays(ctx) }.getOrDefault(false)

    fun usageGranted(ctx: Context): Boolean = UsageAccess.granted(ctx)

    /**
     * Servis çalışmalı mı: anahtar açık + iki izin. Başlatıcı henüz bilinmiyorsa servis onu yerel ADB ile bulmayı
     * kendi iş parçacığında dener (bulunana dek yönlendirme yapılmaz).
     */
    fun shouldRun(ctx: Context): Boolean = enabled(ctx) && usageGranted(ctx) && overlayGranted(ctx)

    /** Anahtar / izin değişince ve uygulama açılışında: servisi başlatır ya da durdurur; açılış alıcısını eşler. */
    fun sync(ctx: Context) {
        val app = ctx.applicationContext
        setBootReceiverEnabled(app, enabled(app))
        val svc = Intent(app, HomeRedirectService::class.java)
        if (shouldRun(app)) {
            // targetSdk 31: SYSTEM_ALERT_WINDOW sahibi uygulama arka plandan da ön plan servisi başlatabilir; yine de korumalı.
            if (!HomeRedirectService.running) runCatching { ContextCompat.startForegroundService(app, svc) }
        } else {
            runCatching { app.stopService(svc) }
        }
    }

    /** bivaydi'yi öne getir (ana ekran sekmesi). */
    fun openApp(ctx: Context) {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION,
            )
            .putExtra("tab", "home")
        runCatching { ctx.startActivity(i) }
    }

    /**
     * Uygulama içinden BYD ana ekranını kendisi açacaksa önce bunu çağırmalı: bir sonraki başlatıcı olayı
     * yönlendirilmez (aksi hâlde kullanıcı geri bivaydi'ye atılırdı).
     */
    fun noteOpeningSystemHome() {
        HomeRedirectService.selfLaunchRequestMs = System.currentTimeMillis()
    }

    fun openOverlaySettings(ctx: Context) {
        val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { ctx.startActivity(i) }.isFailure) openAppInfo(ctx, ctx.packageName)
    }

    /** Açılış alıcısı yalnız özellik açıkken etkin: kapalıyken açılışta süreç hiç başlatılmaz. */
    private fun setBootReceiverEnabled(ctx: Context, on: Boolean) {
        runCatching {
            val pm = ctx.packageManager
            val cn = ComponentName(ctx, HomeBootReceiver::class.java)
            val want = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            if (pm.getComponentEnabledSetting(cn) != want) {
                pm.setComponentEnabledSetting(cn, want, PackageManager.DONT_KILL_APP)
            }
        }
    }
}

/**
 * Açılışta (ve uygulama güncellenince) özellik açıksa servisi başlatır. Manifestte `enabled="false"`;
 * yalnız anahtar açıkken [HomeRedirect.sync] etkinleştirir. RECEIVE_BOOT_COMPLETED normal izindir.
 */
class HomeBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> HomeRedirect.sync(context)
        }
    }
}
