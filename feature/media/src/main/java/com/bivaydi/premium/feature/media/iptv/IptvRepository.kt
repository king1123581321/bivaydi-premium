package com.bivaydi.premium.feature.media.iptv

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * Kanal listesi: açılışta önbellekten anında (files/iptv/channels.json), ardından arka planda iptv-org listelerinden
 * yenileme; uygulama açık kaldıkça 6 sa'te bir tekrar. Son iyi liste dosyaya yazılır; ağ yoksa önbellek kalır.
 * Son kanal, favoriler ve ölü kanal kaydı SharedPreferences'ta ("bivaydi_iptv").
 */
class IptvRepository(
    context: Context,
    private val scope: CoroutineScope,
    private val sources: List<IptvSource> = IptvSources.DEFAULT,
) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("bivaydi_iptv", Context.MODE_PRIVATE)
    private val cacheFile = File(File(app.filesDir, "iptv"), "channels.json")
    private val mutex = Mutex()

    private val _channels = MutableStateFlow<List<IptvChannel>>(emptyList())
    val channels: StateFlow<List<IptvChannel>> = _channels.asStateFlow()

    /** Önbellek okundu mu (boş liste "henüz yüklenmedi" ile "gerçekten boş"u ayırmak için). */
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _favorites = MutableStateFlow(prefs.getStringSet(KEY_FAVS, emptySet())!!.toSet())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    private val _dead = MutableStateFlow(IptvCacheCodec.decodeDead(prefs.getString(KEY_DEAD, null)).pruned(System.currentTimeMillis()))
    val dead: StateFlow<DeadChannels> = _dead.asStateFlow()

    val lastChannelId: String? get() = prefs.getString(KEY_LAST, null)

    private var loop: Job? = null

    /** Uygulama açılışında bir kez: önbellek → hemen yenileme → 6 sa'te bir. Tekrar çağrılırsa yok sayılır. */
    fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch(Dispatchers.IO) {
            loadCache()
            while (isActive) {
                refresh()
                delay(REFRESH_EVERY_MS)
            }
        }
    }

    private fun loadCache() {
        if (_channels.value.isEmpty()) {
            runCatching { if (cacheFile.isFile) IptvCacheCodec.decode(cacheFile.readText()) else null }
                .getOrNull()?.channels?.takeIf { it.isNotEmpty() }?.let { _channels.value = it }
        }
        _loaded.value = true
    }

    /** Listeleri indirir, birleştirir; en az bir kanal çıkarsa yayımlar ve önbelleğe yazar. */
    suspend fun refresh(): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            _refreshing.value = true
            try {
                val entries = ArrayList<M3uEntry>()
                val defaultCountry = HashMap<M3uEntry, String>()
                var requiredFailed = false
                for (src in sources) {
                    val text = runCatching { download(src.url) }
                        .onFailure { Log.w(TAG, "liste alınamadı: ${src.url} (${it.message})") }
                        .getOrNull()
                    if (text == null) { if (src.required) requiredFailed = true; continue }
                    val parsed = M3uParser.parse(text, src.url).filter(src.accept)
                    src.defaultCountry?.let { c -> parsed.forEach { defaultCountry[it] = c } }
                    entries += parsed
                }
                val merged = IptvCatalog.sort(IptvCatalog.merge(entries) { defaultCountry[it] })
                // Birincil liste gelmediyse ve önbellek varsa, eksik listeyle önbelleğin üzerine yazma.
                if (merged.isEmpty() || (requiredFailed && _channels.value.isNotEmpty())) return@withContext false
                _channels.value = merged
                runCatching {
                    cacheFile.parentFile?.mkdirs()
                    val tmp = File(cacheFile.parentFile, "channels.json.tmp")
                    tmp.writeText(IptvCacheCodec.encode(IptvCacheCodec.Snapshot(System.currentTimeMillis(), merged)))
                    if (!tmp.renameTo(cacheFile)) { cacheFile.delete(); tmp.renameTo(cacheFile) }
                }
                true
            } finally {
                _refreshing.value = false
            }
        }
    }

    fun setLastChannel(id: String) {
        if (prefs.getString(KEY_LAST, null) != id) prefs.edit().putString(KEY_LAST, id).apply()
    }

    fun toggleFavorite(id: String) {
        val next = _favorites.value.toMutableSet().apply { if (!add(id)) remove(id) }.toSet()
        _favorites.value = next
        prefs.edit().putStringSet(KEY_FAVS, next).apply()
    }

    fun markDead(id: String) = updateDead { it.mark(id, System.currentTimeMillis()) }
    fun clearDead(id: String) = updateDead { it.clear(id) }

    private fun updateDead(f: (DeadChannels) -> DeadChannels) {
        val next = f(_dead.value).pruned(System.currentTimeMillis())
        if (next == _dead.value) return
        _dead.value = next
        prefs.edit().putString(KEY_DEAD, IptvCacheCodec.encodeDead(next)).apply()
    }

    private fun download(url: String): String {
        var current = url
        repeat(5) { // http ↔ https yönlendirmelerini elle izle
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("Accept-Encoding", "gzip")
                setRequestProperty("User-Agent", "bivaydi-premium")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    current = conn.getHeaderField("Location")?.let { URL(URL(current), it).toString() } ?: error("yönlendirme adresi yok")
                    return@repeat
                }
                if (code !in 200..299) error("HTTP $code")
                val raw = conn.inputStream
                val input = if ("gzip".equals(conn.contentEncoding, ignoreCase = true)) GZIPInputStream(raw) else raw
                return input.use { readLimited(it, MAX_LIST_BYTES) }.toString(Charsets.UTF_8)
            } finally {
                conn.disconnect()
            }
        }
        error("çok fazla yönlendirme")
    }

    private fun readLimited(input: InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val r = input.read(buf)
            if (r < 0) break
            out.write(buf, 0, r)
            if (out.size() > max) error("liste çok büyük")
        }
        return out.toByteArray()
    }

    companion object {
        private const val TAG = "BivaydiIptv"
        const val REFRESH_EVERY_MS = 6L * 60 * 60 * 1000
        private const val MAX_LIST_BYTES = 8 * 1024 * 1024
        private const val KEY_LAST = "last_channel"
        private const val KEY_FAVS = "favorites"
        private const val KEY_DEAD = "dead"
    }
}
