package com.bivaydi.premium.feature.media.vod

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Afiş / arka plan görselleri: bellek (bayt sınırlı LRU) + disk önbelleği (cache/vod_img, 64 MB'ı aşınca eskiler silinir).
 * Coil yok (APK boyutu). Afişler ~360 px, arka planlar ~1280 px genişliğe örneklenir. Alınamayan adres oturum boyunca yeniden
 * denenmez; arayüz baş harfli degrade karta düşer.
 */
object VodImageCache {
    private const val MEM_BYTES = 40 * 1024 * 1024
    private const val DISK_BYTES = 64L * 1024 * 1024
    private const val MAX_DOWNLOAD = 6 * 1024 * 1024

    private val mem = object : LruCache<String, ImageBitmap>(MEM_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }
    init { com.bivaydi.premium.core.vehicle.memory.MemoryTrimRegistry.registerLru("vod-posters", mem) }
    private val failed = java.util.Collections.synchronizedSet(HashSet<String>())
    private val gate = Semaphore(4)
    @Volatile private var diskDir: File? = null

    fun init(context: Context) {
        if (diskDir == null) diskDir = File(context.applicationContext.cacheDir, "vod_img").apply { mkdirs() }
    }

    private fun key(url: String, targetW: Int) = "$targetW|$url"

    fun peek(url: String?, targetW: Int): ImageBitmap? = url?.let { mem.get(key(it, targetW)) }

    suspend fun load(url: String?, targetW: Int): ImageBitmap? {
        if (url.isNullOrBlank() || url in failed) return null
        val k = key(url, targetW)
        mem.get(k)?.let { return it }
        return gate.withPermit {
            mem.get(k)?.let { return@withPermit it }
            withContext(Dispatchers.IO) {
                val bytes = runCatching { readDisk(url) ?: fetch(url).also { writeDisk(url, it) } }.getOrNull()
                val bmp = bytes?.let { runCatching { decode(it, targetW) }.getOrNull() }
                if (bmp == null) { failed += url; null } else bmp.asImageBitmap().also { mem.put(k, it) }
            }
        }
    }

    private fun fileFor(url: String): File? {
        val d = diskDir ?: return null
        val h = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(d, h)
    }

    private fun readDisk(url: String): ByteArray? = fileFor(url)?.takeIf { it.isFile && it.length() > 0 }?.let { f ->
        f.setLastModified(System.currentTimeMillis())
        f.readBytes()
    }

    private fun writeDisk(url: String, bytes: ByteArray) {
        val f = fileFor(url) ?: return
        runCatching {
            f.writeBytes(bytes)
            val d = f.parentFile ?: return
            val files = d.listFiles()?.sortedBy { it.lastModified() } ?: return
            var total = files.sumOf { it.length() }
            for (old in files) {
                if (total <= DISK_BYTES) break
                total -= old.length()
                old.delete()
            }
        }
    }

    private fun fetch(url: String): ByteArray {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12) bivaydi-premium")
        }
        try {
            var c = conn
            var code = c.responseCode
            // archive.org/services/img → https yönlendirmesi; HttpURLConnection protokol değiştiren yönlendirmeyi izlemez
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: error("HTTP $code")
                c.disconnect()
                c = (URL(URL(url), loc).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000; readTimeout = 15_000; instanceFollowRedirects = true
                }
                code = c.responseCode
            }
            if (code !in 200..299) error("HTTP $code")
            val out = ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val r = input.read(buf)
                    if (r < 0) break
                    out.write(buf, 0, r)
                    if (out.size() > MAX_DOWNLOAD) error("görsel çok büyük")
                }
            }
            c.disconnect()
            return out.toByteArray()
        } finally {
            conn.disconnect()
        }
    }

    private fun decode(bytes: ByteArray, targetW: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetW) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        if (bmp.width <= targetW * 1.25f) return bmp
        val h = (bmp.height * targetW.toFloat() / bmp.width).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bmp, targetW, h, true).also { if (it !== bmp) bmp.recycle() }
    }
}

/** Afiş genişliği (px) ve arka plan genişliği (px). */
internal const val POSTER_PX = 360
internal const val BACKDROP_PX = 1280

@Composable
internal fun rememberVodImage(url: String?, targetW: Int): ImageBitmap? {
    val img by produceState(VodImageCache.peek(url, targetW), url, targetW) { value = VodImageCache.load(url, targetW) }
    return img
}
