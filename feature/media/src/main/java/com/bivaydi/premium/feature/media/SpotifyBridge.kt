package com.bivaydi.premium.feature.media

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.LruCache
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Spotify'a özel izinsiz köprü (uygulama ölçeğinde, [start] BivaydiApp'ten bir kez çağrılır):
 *  - Spotify'ın `metadatachanged` / `playbackstatechanged` / `queuechanged` yayınlarını çalışma zamanında dinler
 *    (yalnız Spotify'da "Cihaz yayın durumu" açıksa gelir) ve [NowPlaying]'e "Spotify" kaynağı olarak iletir;
 *  - kapağı Spotify oEmbed'den (kimlik doğrulamasız) alır, küçük bir önbellekte tutar; alınamazsa arayüz renkli
 *    yer tutucuya düşer.
 * Yayınlar yalnız gösterim içindir; Spotify'a / araca hiçbir komut gönderilmez (kontroller [NowPlaying] medya tuşlarıyla).
 */
object SpotifyBridge {
    private val _state = MutableStateFlow<SpotifyNowPlaying?>(null)
    val state: StateFlow<SpotifyNowPlaying?> = _state.asStateFlow()

    /** Son Spotify yayınının duvar saati (ms); hiç gelmediyse 0. CarLink tanılaması için. */
    @Volatile var lastSeenWallMs: Long = 0L
        private set
    val seen: Boolean get() = lastSeenWallMs > 0L

    @Volatile private var started = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Kapak önbelleği: parça kimliği → küçük bit eşlem (~320px; en çok 4 MB ≈ 10 kapak).
    private val artCache = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    init { runCatching { com.bivaydi.premium.core.vehicle.memory.MemoryTrimRegistry.registerLru("spotify-art", artCache) } }
    /** Alınamayan kapaklar → hata anı; araçta bağlantı kopabileceği için 10 dk sonra yeniden denenir. */
    private val artFailedAt = HashMap<String, Long>()
    private var artFor: String? = null
    private var art: Bitmap? = null
    private var artJob: Job? = null
    private var artJobFor: String? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            runCatching { handle(intent.action, extrasOf(intent)) }
        }
    }

    fun start(ctx: Context) {
        val app = ctx.applicationContext
        NowPlaying.attach(app)
        synchronized(this) {
            if (started) return
            started = true
        }
        val filter = IntentFilter().apply { SpotifyBroadcast.ACTIONS.forEach { addAction(it) } }
        // Başka uygulamadan (Spotify) gelen yayın → dışa açık alıcı. targetSdk 31'de bayrak zorunlu değil; açıkça veriliyor.
        runCatching { ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_EXPORTED) }
    }

    @Synchronized
    internal fun handle(action: String?, extras: Map<String, Any?>) {
        if (action !in SpotifyBroadcast.ACTIONS) return
        val next = SpotifyBroadcast.reduce(_state.value, action, extras, SystemClock.elapsedRealtime(), System.currentTimeMillis())
        lastSeenWallMs = System.currentTimeMillis()
        _state.value = next
        ensureArt(next?.trackId)
        publish()
    }

    /** Medya tuşuyla Oynat/Duraklat gönderildi: onay yayını gelene kadar arayüz hemen çevrilir. */
    @Synchronized
    internal fun optimisticToggle() {
        val cur = _state.value ?: return
        if (cur.title.isBlank()) return
        _state.value = SpotifyBroadcast.toggled(cur, SystemClock.elapsedRealtime())
        publish()
    }

    private fun publish() {
        val s = _state.value
        if (s == null) { NowPlaying.publishSpotify(null); return }
        val cover = if (s.trackId.isNotEmpty() && artFor == s.trackId) art else null
        NowPlaying.publishSpotify(SpotifyBroadcast.toNowPlaying(s, cover))
    }

    private fun ensureArt(id: String?) {
        if (id.isNullOrEmpty() || artFor == id) return
        artCache.get(id)?.let { artFor = id; art = it; return }
        val failedAt = artFailedAt[id]
        if (failedAt != null && SystemClock.elapsedRealtime() - failedAt < ART_RETRY_MS) return
        if (artJobFor == id) return
        val url = SpotifyBroadcast.oembedUrl(id) ?: return
        artJob?.cancel()
        artJobFor = id
        artJob = scope.launch {
            val bmp = runCatching { loadArt(url) }.getOrNull()
            synchronized(this@SpotifyBridge) {
                if (artJobFor == id) artJobFor = null
                if (bmp == null) {
                    artFailedAt[id] = SystemClock.elapsedRealtime()
                } else {
                    artFailedAt.remove(id)
                    artCache.put(id, bmp)
                    if (_state.value?.trackId == id) { artFor = id; art = bmp; publish() }
                }
            }
        }
    }

    // ---- Spotify uygulaması ----

    fun launchIntent(ctx: Context): Intent? =
        runCatching { ctx.packageManager.getLaunchIntentForPackage(SpotifyBroadcast.PACKAGE) }.getOrNull()

    fun isInstalled(ctx: Context): Boolean = launchIntent(ctx) != null

    /** Spotify'ı ön plana getirir; kurulu değilse false. */
    fun open(ctx: Context): Boolean {
        val i = launchIntent(ctx) ?: return false
        return runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    // ---- yardımcılar ----

    private fun extrasOf(intent: Intent): Map<String, Any?> {
        val b = intent.extras ?: return emptyMap()
        return runCatching {
            b.keySet().associateWith { k ->
                @Suppress("DEPRECATION")
                b.get(k)
            }
        }.getOrDefault(emptyMap())
    }

    private fun loadArt(oembed: String): Bitmap? {
        val json = String(fetch(oembed, 64 * 1024), Charsets.UTF_8)
        val thumb = SpotifyBroadcast.thumbnailFrom(json) ?: return null
        return decode(fetch(thumb, 2 * 1024 * 1024))
    }

    private fun fetch(url: String, max: Int): ByteArray {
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
                    if (out.size() > max) error("yanıt çok büyük")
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
        while (bounds.outWidth / (sample * 2) >= ART_PX && bounds.outHeight / (sample * 2) >= ART_PX) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private const val ART_PX = 320
    private const val ART_RETRY_MS = 10 * 60_000L
}
