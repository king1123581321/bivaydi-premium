package com.bivaydi.premium.core.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Duvar kâğıdının çizildiği yüzey: perde koyuluğu ve bulanıklık buna göre seçilir ([WallpaperTokens.scrim]). */
enum class WallpaperSurface { Home, Cockpit, Library }

/** `assets/wallpapers/wallpapers.json` girdisi. [accent] görüntüden örneklenmiştir (bilgi amaçlı; anlam renkleri paletten gelir). */
@Immutable
data class WallpaperInfo(
    val id: String,
    val name: String,
    val dark: Boolean,
    /** Otomatik gece/gündüz eşi (koyu ↔ açık). */
    val pair: String?,
    val accent: Color,
)

/** Katalog: ayrıştırma ve gece/gündüz seçimi (Android'den bağımsız; birim testli). */
data class WallpaperCatalog(val items: List<WallpaperInfo>, val defaultDark: String, val defaultLight: String) {
    private val byId = items.associateBy { it.id }

    fun info(id: String?): WallpaperInfo? = id?.let(byId::get)

    /**
     * Ekranda gösterilecek duvar kâğıdı. [selectedId] = [WallpaperStore.NONE] → yok (düz OLED zemin).
     * Otomatik açıksa ve seçilenin tonu arayüze uymuyorsa eşi (yoksa varsayılan koyu/açık) kullanılır.
     */
    fun effective(selectedId: String, auto: Boolean, darkUi: Boolean): WallpaperInfo? {
        if (selectedId == WallpaperStore.NONE) return null
        val sel = info(selectedId) ?: info(defaultDark) ?: items.firstOrNull() ?: return null
        if (!auto || sel.dark == darkUi) return sel
        return info(sel.pair)?.takeIf { it.dark == darkUi }
            ?: info(if (darkUi) defaultDark else defaultLight)?.takeIf { it.dark == darkUi }
            ?: sel
    }

    companion object {
        val Empty = WallpaperCatalog(emptyList(), "", "")

        fun parse(json: String): WallpaperCatalog = runCatching {
            val root = JSONObject(json)
            val arr = root.getJSONArray("wallpapers")
            val list = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                WallpaperInfo(
                    id = o.getString("id"),
                    name = o.optString("name", o.getString("id")),
                    dark = o.optBoolean("dark", true),
                    pair = o.optString("pair", "").ifBlank { null },
                    accent = parseHex(o.optString("accent", "")) ?: Color(0xFF0A84FF),
                )
            }
            val firstDark = list.firstOrNull { it.dark }?.id ?: list.firstOrNull()?.id ?: ""
            val firstLight = list.firstOrNull { !it.dark }?.id ?: firstDark
            WallpaperCatalog(
                list,
                root.optString("default", "").takeIf { id -> list.any { it.id == id } } ?: firstDark,
                root.optString("defaultLight", "").takeIf { id -> list.any { it.id == id } } ?: firstLight,
            )
        }.getOrDefault(Empty)

        /** "#RRGGBB" → opak renk (android.graphics.Color kullanılmaz: birim testte de çalışır). */
        fun parseHex(hex: String): Color? {
            val h = hex.removePrefix("#")
            if (h.length != 6) return null
            val v = h.toLongOrNull(16) ?: return null
            return Color(0xFF000000L or v)
        }
    }
}

/**
 * Duvar kâğıdı tercihi (kendi SharedPreferences dosyası) + görüntü önbelleği.
 * Tam boy görüntü arka planda bir kez, ekrana yetecek boyutta çözülür; önbellek tek girdilidir (LRU 1).
 * Uygulama Arşivi için ayrıca küçük, yazılımla bulanıklaştırılmış bir kopya tutulur (RenderEffect gerekmez; minSdk 29).
 */
class WallpaperStore private constructor(private val app: Context) {
    private val prefs = app.getSharedPreferences("bivaydi_wallpaper", Context.MODE_PRIVATE)

    val catalog: WallpaperCatalog by lazy {
        runCatching { app.assets.open("$DIR/wallpapers.json").bufferedReader().use { it.readText() } }
            .map { WallpaperCatalog.parse(it) }.getOrDefault(WallpaperCatalog.Empty)
    }

    private val _selected = MutableStateFlow(prefs.getString(KEY_ID, null) ?: catalog.defaultDark.ifBlank { NONE })
    /** Seçili kimlik ya da [NONE]. Varsayılan: katalogdaki koyu varsayılan ("Gece Mavisi"). */
    val selected: StateFlow<String> = _selected.asStateFlow()

    private val _auto = MutableStateFlow(prefs.getBoolean(KEY_AUTO, true))
    /** Otomatik gece/gündüz: arayüz gündüzdeyse seçilenin açık eşi, gecedeyse koyu eşi. */
    val autoDayNight: StateFlow<Boolean> = _auto.asStateFlow()

    fun select(id: String) {
        val v = if (id == NONE || catalog.info(id) != null) id else return
        prefs.edit().putString(KEY_ID, v).apply()
        _selected.value = v
    }

    fun setAutoDayNight(v: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO, v).apply()
        _auto.value = v
    }

    // ---- görüntüler ----
    private class Entry(val key: String, val bitmap: ImageBitmap)

    @Volatile private var full: Entry? = null
    @Volatile private var blurred: Entry? = null
    private val thumbs = LruCache<String, ImageBitmap>(THUMB_CACHE)

    /** Bellekte hazırsa hemen döner (yeniden kompozisyonda boş kare olmasın). */
    fun cached(id: String, blur: Boolean): ImageBitmap? = (if (blur) blurred else full)?.takeIf { it.key == id }?.bitmap

    /** Arka planda çözer; tam boy için ekranın uzun kenarı hedeflenir. Hata → null (düz zemin kalır). */
    suspend fun load(id: String, blur: Boolean): ImageBitmap? {
        cached(id, blur)?.let { return it }
        return withContext(Dispatchers.IO) {
            val dm = app.resources.displayMetrics
            val target = if (blur) WallpaperTokens.BlurWidthPx else maxOf(dm.widthPixels, dm.heightPixels)
            val bmp = decode(id, target) ?: return@withContext null
            val out = if (blur) boxBlur(bmp, WallpaperTokens.BlurRadiusPx).also { bmp.recycle() } else bmp
            out.asImageBitmap().also { img ->
                if (blur) blurred = Entry(id, img) else full = Entry(id, img)
            }
        }
    }

    /** Seçici küçük resmi ([widthPx] genişliğinde). Seçici kapanınca [releaseThumbnails]. */
    suspend fun thumbnail(id: String, widthPx: Int): ImageBitmap? {
        val key = "$id@$widthPx"
        thumbs.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            decode(id, widthPx)?.asImageBitmap()?.also { thumbs.put(key, it) }
        }
    }

    fun releaseThumbnails() = thumbs.evictAll()

    /** inSampleSize ile en az [targetW] genişliğe kadar küçültülmüş çözüm; gerekirse tam hedefe ölçeklenir. */
    private fun decode(id: String, targetW: Int): Bitmap? = runCatching {
        val path = "$DIR/$id.webp"
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        app.assets.open(path).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetW) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888 // 565 koyu geçişlerde bant yapar
        }
        val bmp = app.assets.open(path).use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        if (bmp.width > targetW * 5 / 4) {
            val h = (bmp.height.toLong() * targetW / bmp.width).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bmp, targetW, h, true).also { if (it !== bmp) bmp.recycle() }
        } else bmp
    }.getOrNull()

    companion object {
        /** "Düz" (duvar kâğıdı yok): OLED zemin. */
        const val NONE = "none"
        private const val DIR = "wallpapers"
        private const val KEY_ID = "wallpaper_id"
        private const val KEY_AUTO = "wallpaper_auto_day_night"
        private const val THUMB_CACHE = 24

        @Volatile private var instance: WallpaperStore? = null

        fun get(context: Context): WallpaperStore =
            instance ?: synchronized(this) { instance ?: WallpaperStore(context.applicationContext).also { instance = it } }

        /** 3 geçişli ayrılabilir kutu bulanıklığı (≈ Gauss); küçük bitmap'lerde (≈256 px) birkaç ms. */
        internal fun boxBlur(src: Bitmap, radius: Int, passes: Int = 3): Bitmap {
            val w = src.width
            val h = src.height
            val a = IntArray(w * h)
            src.getPixels(a, 0, w, 0, 0, w, h)
            val b = IntArray(w * h)
            repeat(passes) {
                blurLine(a, b, w, h, radius, horizontal = true)
                blurLine(b, a, w, h, radius, horizontal = false)
            }
            return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
        }

        private fun blurLine(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
            val lines = if (horizontal) h else w
            val len = if (horizontal) w else h
            val div = 2 * r + 1
            for (line in 0 until lines) {
                var sr = 0; var sg = 0; var sb = 0
                for (i in -r..r) {
                    val p = src[at(line, i, len, w, horizontal)]
                    sr += (p shr 16) and 0xFF; sg += (p shr 8) and 0xFF; sb += p and 0xFF
                }
                for (i in 0 until len) {
                    dst[at(line, i, len, w, horizontal)] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                    val out = src[at(line, i - r, len, w, horizontal)]
                    val inn = src[at(line, i + r + 1, len, w, horizontal)]
                    sr += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                    sg += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                    sb += (inn and 0xFF) - (out and 0xFF)
                }
            }
        }

        /** Kenarda sıkıştırılmış (clamp) dizin. */
        private fun at(line: Int, i: Int, len: Int, w: Int, horizontal: Boolean): Int {
            val c = if (i < 0) 0 else if (i >= len) len - 1 else i
            return if (horizontal) line * w + c else c * w + line
        }
    }
}

/**
 * Duvar kâğıdı üstünde kullanılacak palet: kart ([ApplePalette.surface]) ve cam ([ApplePalette.material]) dolguları
 * [WallpaperTokens.PanelAlpha] (sürüşte [WallpaperTokens.PanelAlphaDrive]) saydamlığına iner; renk anlamları değişmez.
 */
fun ApplePalette.overWallpaper(drive: Boolean): ApplePalette {
    val a = if (drive) WallpaperTokens.PanelAlphaDrive else WallpaperTokens.PanelAlpha
    return copy(
        surface = surface.copy(alpha = minOf(surface.alpha, a)),
        material = material.copy(alpha = minOf(material.alpha, a)),
    )
}

@Composable
fun rememberWallpaperStore(): WallpaperStore {
    val ctx = LocalContext.current
    return remember { WallpaperStore.get(ctx) }
}

/** Arayüzün o anki tonuna ([palette]) göre gösterilecek duvar kâğıdı; "Düz" seçiliyse null. */
@Composable
fun rememberWallpaper(palette: ApplePalette = LocalApplePalette.current): WallpaperInfo? {
    val store = rememberWallpaperStore()
    val id by store.selected.collectAsState()
    val auto by store.autoDayNight.collectAsState()
    return remember(id, auto, palette.dark) { store.catalog.effective(id, auto, palette.dark) }
}

/**
 * Tam ekran duvar kâğıdı + okunurluk perdesi. "Düz" seçiliyse hiçbir şey çizmez (altındaki OLED zemin görünür).
 * [visible] yay ile soluklaşır (sekme değişimi); görüntü değişimi çapraz geçişle olur. [drive] → perde koyulaşır.
 * [WallpaperSurface.Library] → küçük bulanık kopya (Uygulama Arşivi buzlu zemini).
 */
@Composable
fun WallpaperBackdrop(
    palette: ApplePalette,
    modifier: Modifier = Modifier,
    surface: WallpaperSurface = WallpaperSurface.Home,
    drive: Boolean = false,
    visible: Boolean = true,
) {
    val info = rememberWallpaper(palette)
    val alpha by animateFloatAsState(if (visible && info != null) 1f else 0f, appleSpring(), label = "wallpaperAlpha")
    if (info == null || alpha <= 0.001f) return
    val store = rememberWallpaperStore()
    val blur = surface == WallpaperSurface.Library
    val bitmap by produceState(store.cached(info.id, blur), info.id, blur) { value = store.load(info.id, blur) }
    val scrim by animateColorAsState(
        WallpaperTokens.scrim(palette, info.dark, surface, drive), appleSpring(), label = "wallpaperScrim",
    )
    Box(modifier.graphicsLayer { this.alpha = alpha }) {
        Crossfade(targetState = bitmap, animationSpec = appleSpring(), label = "wallpaper") { b ->
            if (b != null) {
                Image(
                    b, contentDescription = null, modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop, filterQuality = FilterQuality.High,
                )
            }
        }
        Box(Modifier.fillMaxSize().background(scrim))
    }
}
