package com.bivaydi.premium.feature.media.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Kapaklar: yerel parçada dosyaya gömülü resim (MediaStore küçük resmi; olmazsa MediaMetadataRetriever),
 * Spotify Web API öğelerinde ağdan. Bayt sınırlı LruCache (8 MB) + aynı anda en çok 3 çözme (kaydırırken akıcılık).
 */
object MusicArtwork {
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    /** Kapağı olmayanlar (yeniden denenmez; kitaplık yenilenince temizlenir). */
    private val missing = HashSet<String>()
    private val gate = Semaphore(3)

    init { runCatching { com.bivaydi.premium.core.vehicle.memory.MemoryTrimRegistry.registerLru("music-art", cache) } }

    fun cached(key: String, px: Int): Bitmap? = cache.get("$key@$px")

    /** Yerel parçanın kapağı ([uri] içerik adresi), en çok [px] kenar. */
    suspend fun local(ctx: Context, uri: String, px: Int): Bitmap? {
        val key = "$uri@$px"
        cache.get(key)?.let { return it }
        synchronized(missing) { if (key in missing) return null }
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                val app = ctx.applicationContext
                val u = Uri.parse(uri)
                val bmp = runCatching { app.contentResolver.loadThumbnail(u, Size(px, px), null) }.getOrNull()
                    ?: runCatching { embedded(app, u, px) }.getOrNull()
                if (bmp != null) cache.put(key, bmp) else synchronized(missing) { missing += key }
                bmp
            }
        }
    }

    private fun embedded(ctx: Context, uri: Uri, px: Int): Bitmap? {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            val bytes = r.embeddedPicture ?: return null
            return decode(bytes, px)
        } finally {
            runCatching { r.release() }
        }
    }

    /** Ağdan kapak (Spotify Web API resim adresi). */
    suspend fun remote(url: String, px: Int): Bitmap? {
        val key = "$url@$px"
        cache.get(key)?.let { return it }
        synchronized(missing) { if (key in missing) return null }
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                val bmp = runCatching { decode(fetch(url), px) }.getOrNull()
                if (bmp != null) cache.put(key, bmp) else synchronized(missing) { missing += key }
                bmp
            }
        }
    }

    fun clearMissing() = synchronized(missing) { missing.clear() }

    private fun decode(bytes: ByteArray, px: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= px && bounds.outHeight / (sample * 2) >= px) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun fetch(url: String): ByteArray {
        val c = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 8_000; readTimeout = 10_000 }
        try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            val out = ByteArrayOutputStream()
            c.inputStream.use { s ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val r = s.read(buf)
                    if (r < 0) break
                    out.write(buf, 0, r)
                    if (out.size() > 3 * 1024 * 1024) error("çok büyük")
                }
            }
            return out.toByteArray()
        } finally {
            c.disconnect()
        }
    }

    /** Baskın renk (24×24 örnek). */
    fun dominant(bmp: Bitmap): Int = runCatching {
        val small = Bitmap.createScaledBitmap(bmp, 24, 24, true)
        val px = IntArray(24 * 24)
        small.getPixels(px, 0, 24, 0, 0, 24, 24)
        if (small !== bmp) small.recycle()
        MusicLogic.dominantColor(px)
    }.getOrDefault(0xFF2A2D35.toInt())
}

/** Yerel parça kapağı (yoksa null → çağıran yer tutucu çizer). */
@Composable
fun rememberLocalArt(uri: String?, px: Int = 256): Bitmap? {
    val ctx = LocalContext.current
    val art by produceState(uri?.let { MusicArtwork.cached(it, px) }, uri, px) {
        value = if (uri == null) null else MusicArtwork.local(ctx, uri, px)
    }
    return art
}

@Composable
fun rememberRemoteArt(url: String?, px: Int = 256): Bitmap? {
    val art by produceState(url?.let { MusicArtwork.cached(it, px) }, url, px) {
        value = if (url == null) null else MusicArtwork.remote(url, px)
    }
    return art
}
