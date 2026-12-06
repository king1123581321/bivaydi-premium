package com.bivaydi.premium.feature.media.iptv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Kanal logoları: arka planda indirilir, küçük boyuta örneklenip bayt sınırlı LRU'da ImageBitmap olarak tutulur
 * (Uygulama Arşivi simge önbelleği yaklaşımı; Coil yok). Çözülemeyen (ör. SVG) ya da alınamayan logolar hatırlanır,
 * yeniden denenmez; arayüz baş harf rozetine düşer.
 */
object IptvLogoCache {
    private const val MAX_BYTES = 12 * 1024 * 1024
    private const val TARGET_PX = 160
    private const val MAX_DOWNLOAD = 2 * 1024 * 1024

    private val cache = object : LruCache<String, ImageBitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }
    init { com.bivaydi.premium.core.vehicle.memory.MemoryTrimRegistry.registerLru("iptv-logos", cache) }
    private val failed = java.util.Collections.synchronizedSet(HashSet<String>())
    /** Aynı anda en çok 4 indirme (liste hızlı kaydırılınca ağ boğulmasın). */
    private val gate = Semaphore(4)

    fun peek(url: String?): ImageBitmap? = url?.let { cache.get(it) }

    suspend fun load(url: String?): ImageBitmap? {
        if (url.isNullOrBlank() || url in failed) return null
        cache.get(url)?.let { return it }
        return gate.withPermit {
            cache.get(url)?.let { return@withPermit it }
            withContext(Dispatchers.IO) {
                val bmp = runCatching { decode(fetch(url)) }.getOrNull()
                if (bmp == null) { failed += url; null } else bmp.asImageBitmap().also { cache.put(url, it) }
            }
        }
    }

    private fun fetch(url: String): ByteArray {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 10_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12)")
        }
        try {
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            val out = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val r = input.read(buf)
                    if (r < 0) break
                    out.write(buf, 0, r)
                    if (out.size() > MAX_DOWNLOAD) error("logo çok büyük")
                }
            }
            return out.toByteArray()
        } finally {
            conn.disconnect()
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= TARGET_PX && bounds.outHeight / (sample * 2) >= TARGET_PX / 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val scale = TARGET_PX.toFloat() / maxOf(bmp.width, bmp.height)
        if (scale >= 1f) return bmp
        val w = (bmp.width * scale).toInt().coerceAtLeast(1)
        val h = (bmp.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bmp, w, h, true).also { if (it !== bmp) bmp.recycle() }
    }
}
