package com.bivaydi.premium.feature.launcher.applibrary

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.util.LruCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import com.bivaydi.premium.core.ui.ContinuousRoundedShape
import com.bivaydi.premium.feature.launcher.cockpit.CockpitLaunchers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Başlatılabilir uygulamaların listesi (manifest `<queries>` MAIN/LAUNCHER sayesinde görünür; targetSdk 31).
 * Son liste bellekte tutulur: arşiv anında açılır, arka planda tazelenir. Bu uygulama listelenmez.
 */
object AppLibraryRepository {
    /** Görünür uygulamalar: gizlenenler ([HiddenAppsStore]) çıkarılmış. Arşiv, arama, widget'lar bunu kullanır. */
    private val _apps = MutableStateFlow<List<AppEntry>?>(null)
    val apps: StateFlow<List<AppEntry>?> = _apps.asStateFlow()
    /** Tüm başlatılabilir uygulamalar (gizliler dahil): yalnız gizli klasör ve Gizlilik ayarları içindir. */
    private val _all = MutableStateFlow<List<AppEntry>?>(null)
    val allApps: StateFlow<List<AppEntry>?> = _all.asStateFlow()
    @Volatile private var hiddenPkgs: Set<String> = emptySet()
    private val refreshLock = Mutex()

    /** Gizli küme değişince görünür liste anında yenilenir (yeniden sorgu yok). */
    fun applyHidden(hidden: Set<String>) {
        hiddenPkgs = hidden
        _apps.value = _all.value?.let { HiddenApps.visible(it, hidden) }
    }

    suspend fun refresh(context: Context) {
        refreshLock.withLock {
            val list = withContext(Dispatchers.IO) { runCatching { query(context) }.getOrNull() }
            if (list != null) {
                hiddenPkgs = HiddenAppsStore.get(context).hidden.value
                _all.value = list
                _apps.value = HiddenApps.visible(list, hiddenPkgs)
                AppIconCache.retainOnly(list.mapTo(HashSet()) { it.packageName })
            }
        }
    }

    private fun query(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val own = context.packageName
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .mapNotNull { it.activityInfo }
            .filter { it.packageName != own }
            .distinctBy { it.packageName }
            .map { ai ->
                val app: ApplicationInfo? = ai.applicationInfo
                val label = runCatching { ai.loadLabel(pm).toString() }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                    ?: runCatching { app?.loadLabel(pm)?.toString() }.getOrNull()
                    ?: ai.packageName
                val firstInstall = runCatching { pm.getPackageInfo(ai.packageName, 0).firstInstallTime }.getOrDefault(0L)
                val flags = app?.flags ?: 0
                AppEntry(
                    packageName = ai.packageName,
                    activityName = ai.name.orEmpty(),
                    label = label,
                    androidCategory = app?.category ?: AppCategorizer.CATEGORY_UNDEFINED,
                    firstInstallTime = firstInstall,
                    system = (flags and ApplicationInfo.FLAG_SYSTEM) != 0 && (flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0,
                )
            }
    }

    /** Uygulamayı açar (önce kendi etkinliği, olmazsa paketin başlatma intent'i) ve sayacı artırır. */
    fun launch(context: Context, app: AppEntry): Boolean {
        val direct = app.activityName.takeIf { it.isNotBlank() }?.let {
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(ComponentName(app.packageName, it))
                .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        val ok = (direct?.let { CockpitLaunchers.start(context, it) } ?: false) ||
            (CockpitLaunchers.launchIntentFor(context, app.packageName)?.let { CockpitLaunchers.start(context, it) } ?: false)
        if (ok) LaunchStatsStore.get(context).recordLaunch(app.packageName)
        return ok
    }

    private val sizes = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Liste tasarımı için kurulum boyutu (APK + bölünmüş APK'lar; veri/önbellek dahil değil — izinsiz okunamaz).
     * Bilinmiyorsa null. Sonuç bellekte tutulur.
     */
    suspend fun installSize(context: Context, packageName: String): Long? {
        sizes[packageName]?.let { return it.takeIf { v -> v > 0 } }
        return withContext(Dispatchers.IO) {
            val ai = runCatching { context.packageManager.getApplicationInfo(packageName, 0) }.getOrNull() ?: return@withContext null
            val files = listOfNotNull(ai.sourceDir) + (ai.splitSourceDirs?.toList() ?: emptyList())
            val total = files.sumOf { runCatching { java.io.File(it).length() }.getOrDefault(0L) }
            sizes[packageName] = total
            total.takeIf { it > 0 }
        }
    }

    fun peekSize(packageName: String): Long? = sizes[packageName]?.takeIf { it > 0 }

    /** Android "Uygulama bilgisi" ekranı. */
    fun openAppInfo(context: Context, packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        if (!CockpitLaunchers.start(context, intent)) CockpitLaunchers.start(context, Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS))
    }
}

/**
 * Simge önbelleği: PackageManager'dan arka planda (IO) yüklenir, bir kez `AppLibraryTokens.IconRenderSize` boyutunda çizilir ve
 * bayt sınırlı LRU'da ImageBitmap olarak tutulur. Uyarlanabilir simgeler sürekli köşeli squircle'a çizilir;
 * eski tip kare simgeler de aynı maskeyle kırpılır (köşeleri zaten saydam olanlar olduğu gibi kalır).
 */
object AppIconCache {
    private const val MAX_BYTES = 24 * 1024 * 1024
    private val cache = object : LruCache<String, ImageBitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    // Bellek Temizleyici simgeleri boşaltabilsin (görünenler bir sonraki çizimde yeniden yüklenir).
    init { com.bivaydi.premium.core.vehicle.memory.MemoryTrimRegistry.registerLru("app-icons", cache) }

    fun peek(packageName: String): ImageBitmap? = cache.get(packageName)

    suspend fun load(context: Context, app: AppEntry, px: Int): ImageBitmap? {
        cache.get(app.packageName)?.let { return it }
        return withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val drawable = runCatching {
                if (app.activityName.isNotBlank()) pm.getActivityIcon(ComponentName(app.packageName, app.activityName))
                else pm.getApplicationIcon(app.packageName)
            }.recoverCatching { pm.getApplicationIcon(app.packageName) }.getOrNull() ?: return@withContext null
            val bmp = runCatching { render(drawable, px.coerceIn(48, 256)) }.getOrNull() ?: return@withContext null
            bmp.asImageBitmap().also { cache.put(app.packageName, it) }
        }
    }

    /** Liste tazelenince kaldırılmış paketlerin simgeleri bırakılır. */
    fun retainOnly(packages: Set<String>) {
        cache.snapshot().keys.filter { it !in packages }.forEach { cache.remove(it) }
    }

    private fun mask(px: Int) = ContinuousRoundedShape.continuousPath(
        Size(px.toFloat(), px.toFloat()), px * ICON_CORNER_FRACTION,
    ).asAndroidPath()

    private fun render(source: Drawable, px: Int): Bitmap {
        val d = source.mutate()
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        if (d is AdaptiveIconDrawable) {
            // Katmanlar 108 birim, görünen alan 72: her yandan 18/72 = %25 taşar.
            val inset = (px * 0.25f).toInt()
            canvas.save()
            canvas.clipPath(mask(px))
            val bg = d.background
            if (bg != null) {
                bg.setBounds(-inset, -inset, px + inset, px + inset)
                bg.draw(canvas)
            } else {
                canvas.drawColor(AColor.WHITE)
            }
            d.foreground?.let { fg ->
                fg.setBounds(-inset, -inset, px + inset, px + inset)
                fg.draw(canvas)
            }
            canvas.restore()
            return out
        }
        // Eski tip simge: önce düz çiz; köşeler opaksa (kare simge) squircle maskesiyle yeniden çiz.
        val raw = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, px, px)
        d.draw(Canvas(raw))
        val corner = (px * 0.04f).toInt().coerceAtLeast(1)
        val squareCorners = AColor.alpha(raw.getPixel(corner, corner)) > 200 &&
            AColor.alpha(raw.getPixel(px - 1 - corner, px - 1 - corner)) > 200
        if (!squareCorners) {
            out.recycle()
            return raw
        }
        canvas.save()
        canvas.clipPath(mask(px))
        canvas.drawBitmap(raw, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
        raw.recycle()
        return out
    }

    /** iOS simge köşe oranı ([ContinuousRoundedShape.AppIcon] ile aynı). */
    private const val ICON_CORNER_FRACTION = 0.2237f
}
