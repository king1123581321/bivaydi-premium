package com.bivaydi.premium.feature.launcher.widgets

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Process
import android.provider.Settings
import com.bivaydi.premium.feature.launcher.applibrary.AppEntry
import com.bivaydi.premium.feature.launcher.applibrary.AppLibraryRepository
import com.bivaydi.premium.feature.launcher.applibrary.LaunchStatsStore
import com.bivaydi.premium.feature.launcher.cockpit.CockpitLaunchers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Son kullanılan uygulamalar. "Kullanım erişimi" (PACKAGE_USAGE_STATS, manifestte zaten var; çalışma zamanı izni değil)
 * verilmişse Android'in kullanım istatistiklerinden, yoksa bivaydi'nin kendi açılış sayacından ([LaunchStatsStore]).
 * Yalnız okuma; hiçbir yere gönderilmez.
 */
object RecentApps {
    data class Result(val apps: List<AppEntry>, val source: RecentSource)

    /** Son 3 gün. */
    private const val WINDOW_MS = 3L * 24 * 60 * 60 * 1000

    fun hasUsageAccess(context: Context): Boolean = runCatching {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) ==
            AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    /** Android "Kullanım erişimi" ayar sayfası (DiLink gizliyorsa uygulama ayrıntılarına düşer). */
    fun openUsageAccessSettings(context: Context) {
        val ok = CockpitLaunchers.start(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        if (!ok) AppLibraryRepository.openAppInfo(context, context.packageName)
    }

    suspend fun load(context: Context, limit: Int = RecentAppsRanking.LIMIT): Result = withContext(Dispatchers.IO) {
        if (AppLibraryRepository.apps.value == null) AppLibraryRepository.refresh(context)
        val installed = AppLibraryRepository.apps.value.orEmpty()
        val byPkg = installed.associateBy { it.packageName }
        val exclude = setOf(context.packageName) + homePackages(context)
        val system = if (hasUsageAccess(context)) systemUsage(context) else null
        val usage = system ?: LaunchStatsStore.get(context).stats.value.map { (pkg, s) -> pkg to s.lastMs }
        val ranked = RecentAppsRanking.rank(usage, byPkg.keys, exclude, limit)
        Result(ranked.mapNotNull { byPkg[it] }, if (system != null) RecentSource.SYSTEM else RecentSource.OWN)
    }

    private fun systemUsage(context: Context): List<Pair<String, Long>>? = runCatching {
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val now = System.currentTimeMillis()
        usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - WINDOW_MS, now)
            ?.filter { it.totalTimeInForeground > 0 }
            ?.map { it.packageName to it.lastTimeUsed }
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** Sistem başlatıcıları listede görünmesin. */
    private fun homePackages(context: Context): Set<String> = runCatching {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        context.packageManager.queryIntentActivities(home, 0).mapNotNull { it.activityInfo?.packageName }.toSet()
    }.getOrDefault(emptySet())
}
