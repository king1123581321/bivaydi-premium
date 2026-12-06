package com.bivaydi.premium.memory

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.session.MediaSessionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import com.bivaydi.premium.BivaydiApp
import com.bivaydi.premium.core.vehicle.adb.LocalAdb
import com.bivaydi.premium.core.vehicle.data.RuntimeShellExecutor
import com.bivaydi.premium.core.vehicle.data.ShellExecutor
import com.bivaydi.premium.core.vehicle.memory.PackageNames
import com.bivaydi.premium.core.vehicle.memory.ShellParsers
import com.bivaydi.premium.core.vehicle.model.Gear

/**
 * Kullanım erişimi (PACKAGE_USAGE_STATS): çalışma zamanı izni DEĞİL, Ayarlar'daki özel erişim anahtarı.
 * API 21+'da var; Android 13/14'e özgü değildir.
 */
object UsageAccess {
    fun granted(ctx: Context): Boolean = runCatching {
        val ops = ctx.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        if (mode == AppOpsManager.MODE_DEFAULT) {
            ctx.checkCallingOrSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
        } else mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    fun openSettings(ctx: Context) {
        val withPkg = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { ctx.startActivity(withPkg) }.isFailure) {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    /** Paket → son kullanım / ön plan süresi; erişim yoksa null. */
    fun aggregate(ctx: Context, fromMs: Long, toMs: Long): Map<String, UsageStats>? {
        if (!granted(ctx)) return null
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return null
        return runCatching { usm.queryAndAggregateUsageStats(fromMs, toMs) }.getOrNull()
    }

    /** Son olaylara göre şu an ön planda (RESUMED olup PAUSED/STOPPED olmamış) paketler. */
    fun foreground(ctx: Context, nowMs: Long): Set<String> {
        if (!granted(ctx)) return emptySet()
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return emptySet()
        val last = HashMap<String, Int>()
        runCatching {
            val ev = usm.queryEvents(nowMs - 15 * 60_000L, nowMs)
            val e = UsageEvents.Event()
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e)
                when (e.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED, UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED ->
                        last[e.packageName] = e.eventType
                }
            }
        }
        return last.filterValues { it == UsageEvents.Event.ACTIVITY_RESUMED }.keys
    }
}

/** Tüm dosyalara erişim (MANAGE_EXTERNAL_STORAGE, API 30+; Android 13'e özgü değil) ve okuma izni. */
object FilesAccess {
    /** API 30+ özel erişim; API 29'da yoktur (false). */
    val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun allFiles(): Boolean = supported && runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)

    fun read(ctx: Context): Boolean = allFiles() ||
        ctx.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun openAllFilesSettings(ctx: Context) {
        if (!supported) { openAppInfo(ctx, ctx.packageName); return }
        val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { ctx.startActivity(i) }.isFailure) {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}

fun openAppInfo(ctx: Context, pkg: String) {
    runCatching {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Kaldırma: sistemin kendi onay penceresi (REQUEST_DELETE_PACKAGES). Sessiz kaldırma YOK. */
fun requestUninstall(ctx: Context, pkg: String) {
    if (!PackageNames.isValid(pkg)) return
    runCatching { ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/**
 * Ayrıcalıklı kabuk. Öncelik:
 *  1) Uygulama içi yerel ADB ([LocalAdb], 127.0.0.1:5555, UID 2000) bağlıysa (ya da daha önce onaylandıysa sessizce
 *     yeniden bağlanabiliyorsa) komutlar oradan gider — yalnız [com.bivaydi.premium.core.vehicle.adb.AdbCommandPolicy]
 *     beyaz listesindekiler; diğerleri null döner.
 *  2) Aksi halde [RuntimeShellExecutor] `sh`'yi uygulamanın kendi UID'siyle çalıştırır; yalnız UID 2000/0 ise kullanılır.
 * Hiçbiri yoksa yalnız genel API'ler kullanılır.
 */
object PrivilegedShell {
    @Volatile private var cached: Boolean? = null
    var executor: ShellExecutor = RuntimeShellExecutor()

    /** Bağlı (gerekirse sessizce yeniden bağlanmış) yerel ADB; IO iş parçacığında çağrılmalı. */
    private fun adb(): LocalAdb? = LocalAdb.peek()?.takeIf { it.ensureConnectedBlocking() }

    /** Uygulamanın kendi kabuğu UID 2000/0 mı (bir kez yoklar). */
    private fun selfPrivileged(): Boolean =
        cached ?: ShellParsers.isPrivilegedUid(ShellParsers.uid(executor.run("id -u", 1_500))).also { cached = it }

    /** IO iş parçacığında çağrılmalı. */
    fun isPrivileged(): Boolean = adb() != null || selfPrivileged()

    /** Engellemeden son bilinen durum. */
    fun peek(): Boolean? = if (LocalAdb.peek()?.isConnected == true) true else cached

    /** Yerel ADB üzerinden mi çalışıyor (UI rozeti için). */
    fun viaLocalAdb(): Boolean = LocalAdb.peek()?.isConnected == true

    fun run(command: String, timeoutMs: Long = 5_000): String? {
        adb()?.let { return it.shellBlocking(command, timeoutMs).getOrNull() }
        return if (selfPrivileged()) executor.run(command, timeoutMs) else null
    }
}

/** Asla dokunulmayacak, o an kullanımda olan paketler (klavye, başlatıcı, medya oturumu, canlı duvar kâğıdı, erişilebilirlik). */
object InUsePackages {
    private const val LISTENER = "com.bivaydi.premium.feature.media.NowPlayingListenerService"

    fun collect(ctx: Context): Set<String> {
        val out = HashSet<String>()
        out += ctx.packageName
        runCatching {
            ctx.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.forEach { out += it.packageName }
        }
        runCatching { Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')?.let { out += it } }
        runCatching {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            ctx.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName?.let { out += it }
        }
        out += mediaSessionPackages(ctx)
        runCatching { android.app.WallpaperManager.getInstance(ctx).wallpaperInfo?.packageName?.let { out += it } }
        runCatching {
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.split(':')?.map { it.substringBefore('/') }?.filter { it.isNotBlank() }?.let { out += it }
        }
        return out
    }

    /** Aktif medya oturumları (bildirim erişimi verilmişse). */
    fun mediaSessionPackages(ctx: Context): Set<String> = runCatching {
        val msm = ctx.getSystemService(MediaSessionManager::class.java) ?: return emptySet()
        msm.getActiveSessions(ComponentName(ctx, LISTENER)).map { it.packageName }.toSet()
    }.getOrDefault(emptySet())
}

/** Sürüş durumu (hız > 5 km/s ya da doğrulanmış D/R vitesi). Kapsayıcı yoksa false. */
fun isDriving(ctx: Context): Boolean = runCatching {
    val s = (ctx.applicationContext as BivaydiApp).container.vehicle.state.value
    s.displaySpeedKmh > 5f || (!s.isDemo && s.snapshot.gear in setOf(Gear.D, Gear.R))
}.getOrDefault(false)

fun ApplicationInfo.isSystemApp(): Boolean = flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0

/** Başlatıcıda görünen (kurulu, açılabilir) paketler. */
fun launchablePackages(ctx: Context): Set<String> = runCatching {
    ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .mapNotNullTo(HashSet()) { it.activityInfo?.packageName }
}.getOrDefault(emptySet())
