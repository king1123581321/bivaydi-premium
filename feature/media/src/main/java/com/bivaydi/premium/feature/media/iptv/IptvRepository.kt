package com.bivaydi.premium.feature.media.iptv

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Process
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream

/**
 * Kanal listesi: açılışta önbellekten anında (files/iptv/channels.json), ardından arka planda listelerden yenileme;
 * uygulama açık kaldıkça 6 sa'te bir tekrar. Son iyi liste dosyaya yazılır; ağ yoksa önbellek kalır.
 * Son kanal, favoriler, ölü kanal kaydı ve "Çalışmayanları göster" SharedPreferences'ta ("bivaydi_iptv").
 *
 * Kanal sağlığı: liste indirildikten sonra ve ağ (Wi-Fi / mobil) geldiğinde arka planda [ChannelProber] adresleri
 * denetler (düşük öncelikli 4 iş parçacığı, istek başına 6 sn). Tam denetim en çok 12 sa'te bir, ölüler 24 sa'ten önce
 * yeniden denenmez ([ProbePlanner]); sonuçlar files/iptv/health.tsv'de. Oynatıcı da öğretir: ilk kare → OK,
 * adres açılamadı → DEAD ([recordPlayback]).
 *
 * [channels] = arayüzün göstereceği liste: sağlığa göre sıralı (kategoride çalışan önce, kanalın adresleri çalışan
 * önce), "Çalışmayanları göster" kapalıyken ölü kanallar çıkarılmış. [allChannels] = gizlenenler dahil tüm liste.
 * [dead] = oynatıcının 24 sa'lik ölü kaydı + denetimde tüm adresleri ölü çıkan kanallar.
 */
class IptvRepository(
    context: Context,
    private val scope: CoroutineScope,
    private val sources: List<IptvSource> = IptvSources.DEFAULT,
) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("bivaydi_iptv", Context.MODE_PRIVATE)
    private val cacheFile = File(File(app.filesDir, "iptv"), "channels.json")
    private val healthFile = File(File(app.filesDir, "iptv"), "health.tsv")
    private val mutex = Mutex()
    private val publishLock = Any()

    /** Birleştirilmiş, sağlıktan bağımsız liste (önbellekteki biçim). */
    @Volatile private var base: List<IptvChannel> = emptyList()

    private val _channels = MutableStateFlow<List<IptvChannel>>(emptyList())
    /** Görünür liste (ölüler "Çalışmayanları göster" kapalıyken çıkarılmış), sağlığa göre sıralı. */
    val channels: StateFlow<List<IptvChannel>> = _channels.asStateFlow()

    private val _all = MutableStateFlow<List<IptvChannel>>(emptyList())
    /** Gizlenenler dahil tüm kanallar (aynı sıra). */
    val allChannels: StateFlow<List<IptvChannel>> = _all.asStateFlow()

    /** Önbellek okundu mu (boş liste "henüz yüklenmedi" ile "gerçekten boş"u ayırmak için). */
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _favorites = MutableStateFlow(prefs.getStringSet(KEY_FAVS, emptySet())!!.toSet())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    /** Oynatıcının ölü kaydı (kalıcı). */
    private val _playbackDead =
        MutableStateFlow(IptvCacheCodec.decodeDead(prefs.getString(KEY_DEAD, null)).pruned(System.currentTimeMillis()))

    private val _dead = MutableStateFlow(_playbackDead.value)
    /** Oynatıcı ölü kaydı + denetimde tüm adresleri ölü çıkan kanallar. */
    val dead: StateFlow<DeadChannels> = _dead.asStateFlow()

    private val _health = MutableStateFlow(StreamHealthBook())
    val health: StateFlow<StreamHealthBook> = _health.asStateFlow()

    private val _showDead = MutableStateFlow(prefs.getBoolean(KEY_SHOW_DEAD, false))
    /** "Çalışmayanları göster" (varsayılan kapalı). */
    val showDead: StateFlow<Boolean> = _showDead.asStateFlow()

    private val _hiddenCount = MutableStateFlow(0)
    /** Çalışmayan (gizlenen / gösterilse de ölü) kanal sayısı — anahtarın yanında gösterilebilir. */
    val hiddenCount: StateFlow<Int> = _hiddenCount.asStateFlow()

    private val _probing = MutableStateFlow(false)
    /** Arka plan kanal denetimi sürüyor mu. */
    val probing: StateFlow<Boolean> = _probing.asStateFlow()

    val lastChannelId: String? get() = prefs.getString(KEY_LAST, null)

    private var loop: Job? = null
    private var probeJob: Job? = null
    @Volatile private var lastProbeTriggerMs = 0L
    /** Ağ sorunu koruması devreye girdiyse bu zamana dek yeni denetim başlamaz. */
    @Volatile private var probeHoldUntilMs = 0L
    private val prober = ChannelProber(UrlConnectionFetcher())

    /** Denetim iş parçacıkları: en çok 4 eşzamanlı, düşük öncelik (oynatma ve arayüzle yarışmasın). */
    private val probeDispatcher by lazy {
        val n = AtomicInteger()
        Executors.newFixedThreadPool(PROBE_CONCURRENCY) { r ->
            Thread({
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
                r.run()
            }, "iptv-probe-${n.incrementAndGet()}").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
        }.asCoroutineDispatcher()
    }

    /** Uygulama açılışında bir kez: önbellek → hemen yenileme (+ denetim) → 6 sa'te bir. Tekrar çağrılırsa yok sayılır. */
    fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch(Dispatchers.IO) {
            loadCache()
            watchNetwork()
            while (isActive) {
                refresh()
                probeIfDue()
                delay(REFRESH_EVERY_MS)
            }
        }
    }

    private fun loadCache() {
        if (_health.value.records.isEmpty()) {
            _health.value = runCatching { if (healthFile.isFile) StreamHealthCodec.decode(healthFile.readText()) else null }
                .getOrNull() ?: StreamHealthBook()
        }
        if (base.isEmpty()) {
            runCatching { if (cacheFile.isFile) IptvCacheCodec.decode(cacheFile.readText()) else null }
                .getOrNull()?.channels?.takeIf { it.isNotEmpty() }?.let { base = it }
        }
        publish()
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
                    val parsed = M3uParser.parse(text, src.url).filter(src.accept).map(src.transform)
                    src.defaultCountry?.let { c -> parsed.forEach { defaultCountry[it] = c } }
                    entries += parsed
                }
                val merged = IptvCatalog.sort(IptvCatalog.merge(entries) { defaultCountry[it] })
                // Birincil liste gelmediyse ve önbellek varsa, eksik listeyle önbelleğin üzerine yazma.
                if (merged.isEmpty() || (requiredFailed && base.isNotEmpty())) return@withContext false
                base = merged
                val urls = merged.flatMapTo(HashSet()) { c -> c.streams.map { it.url } }
                _health.update { it.retainOnly(urls) }
                publish()
                saveHealth()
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

    /**
     * Sağlık + ölü kaydı + "göster" ayarından görünür listeyi yeniden kurar. Yayım sırası: [dead] → [channels] →
     * [allChannels] (oynatıcı [allChannels]'ı dinler ve o anda [channels]'ı da okur).
     */
    private fun publish() = synchronized(publishLock) {
        val now = System.currentTimeMillis()
        val book = _health.value
        val ordered = ChannelHealth.apply(base, book)
        val dead = ChannelHealth.combinedDead(ordered, book, _playbackDead.value)
        val visible = ChannelHealth.visible(ordered, dead, now, _showDead.value)
        _dead.value = dead
        _hiddenCount.value = ordered.count { dead.isDead(it.id, now) }
        _channels.value = visible
        _all.value = ordered
    }

    fun setLastChannel(id: String) {
        if (prefs.getString(KEY_LAST, null) != id) prefs.edit().putString(KEY_LAST, id).apply()
    }

    fun toggleFavorite(id: String) {
        val next = _favorites.value.toMutableSet().apply { if (!add(id)) remove(id) }.toSet()
        _favorites.value = next
        prefs.edit().putStringSet(KEY_FAVS, next).apply()
    }

    /** "Çalışmayanları göster": açıkken ölü kanallar da listede ("şu an açılmıyor" etiketiyle). */
    fun setShowDead(show: Boolean) {
        if (_showDead.value == show) return
        _showDead.value = show
        prefs.edit().putBoolean(KEY_SHOW_DEAD, show).apply()
        publish()
    }

    fun markDead(id: String) = updateDead { it.mark(id, System.currentTimeMillis()) }
    fun clearDead(id: String) = updateDead { it.clear(id) }

    private fun updateDead(f: (DeadChannels) -> DeadChannels) {
        val next = f(_playbackDead.value).pruned(System.currentTimeMillis())
        if (next == _playbackDead.value) return
        _playbackDead.value = next
        prefs.edit().putString(KEY_DEAD, IptvCacheCodec.encodeDead(next)).apply()
        publish()
    }

    /** Oynatıcıdan öğrenme: [ok] = ilk kare / ses geldi; false = adres açılamadı (çevrimiçiyken). */
    fun recordPlayback(url: String, ok: Boolean) {
        val now = System.currentTimeMillis()
        val before = _health.value
        val status = if (ok) ProbeStatus.OK else ProbeStatus.DEAD
        _health.update { it.record(url, status, now, HealthSource.PLAYBACK) }
        if (_health.value == before) return
        publish()
        scope.launch(Dispatchers.IO) { saveHealth() }
    }

    // ---- kanal denetimi ----

    /** Zamanı geldiyse (ve ağ varsa) arka plan denetimini başlatır; sürüyorsa ya da gerek yoksa hiçbir şey yapmaz. */
    @Synchronized
    fun probeIfDue() {
        if (probeJob?.isActive == true) return
        val now = System.currentTimeMillis()
        if (now < probeHoldUntilMs || _all.value.isEmpty() || !isOnline()) return
        lastProbeTriggerMs = now
        probeJob = scope.launch(Dispatchers.IO) {
            runCatching { runProbe() }.onFailure { Log.w(TAG, "kanal denetimi: ${it.message}") }
        }
    }

    private suspend fun runProbe() {
        val startMs = System.currentTimeMillis()
        val streams = LinkedHashMap<String, IptvStream>()
        for (c in _all.value) for (s in c.streams) streams.putIfAbsent(s.url, s)
        val plan = ProbePlanner.plan(streams.keys.toList(), _health.value, startMs)
        if (plan.urls.isEmpty()) {
            if (plan.full) { _health.update { it.withFullProbe(startMs) }; saveHealth() }
            return
        }
        Log.i(TAG, "kanal denetimi: ${plan.urls.size} adres (tam=${plan.full})")
        _probing.value = true
        try {
            val seen = ArrayList<Pair<ProbeStatus, ProbeStatus>>()
            for (chunk in plan.urls.chunked(PROBE_CHUNK)) {
                if (!isOnline()) { Log.i(TAG, "kanal denetimi: ağ yok, durduruldu"); return }
                val results = coroutineScope {
                    chunk.map { u -> async(probeDispatcher) { u to prober.probe(streams.getValue(u)) } }.awaitAll()
                }
                // Denetim sürerken ağ gittiyse bu parçanın sonuçları güvenilmez.
                if (!isOnline()) { Log.i(TAG, "kanal denetimi: ağ koptu, sonuçlar atıldı"); return }
                val book = _health.value
                results.forEach { (u, r) -> seen += book.statusOf(u) to r.status }
                if (ProbeRunGuard.looksLikeNetworkFailure(seen)) {
                    Log.w(TAG, "kanal denetimi: neredeyse hepsi ölü → bağlantı sorunu sayıldı, sonuçlar yazılmadı")
                    probeHoldUntilMs = System.currentTimeMillis() + GUARD_HOLD_MS
                    return
                }
                val t = System.currentTimeMillis()
                _health.update { b -> results.fold(b) { acc, (u, r) -> acc.record(u, r.status, t, HealthSource.PROBE) } }
                results.filter { it.second.status != ProbeStatus.OK }.take(3).forEach { (u, r) -> Log.d(TAG, "${r.status} ${r.reason}: $u") }
                publish()
                saveHealth()
            }
            if (plan.full) { _health.update { it.withFullProbe(startMs) }; saveHealth() }
            Log.i(TAG, "kanal denetimi bitti: ${_hiddenCount.value} kanal çalışmıyor")
        } finally {
            _probing.value = false
        }
    }

    private fun saveHealth() = synchronized(healthFile) {
        runCatching {
            healthFile.parentFile?.mkdirs()
            val tmp = File(healthFile.parentFile, "health.tsv.tmp")
            tmp.writeText(StreamHealthCodec.encode(_health.value))
            if (!tmp.renameTo(healthFile)) { healthFile.delete(); tmp.renameTo(healthFile) }
        }
    }

    /** İnternet (Wi-Fi / mobil / Ethernet) gelince denetimi tetikler (dakikada en çok bir kez). */
    private fun watchNetwork() {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return
                    if (System.currentTimeMillis() - lastProbeTriggerMs < NETWORK_TRIGGER_GAP_MS) return
                    probeIfDue()
                }
            })
        }.onFailure { Log.w(TAG, "ağ izlenemiyor: ${it.message}") }
    }

    private fun isOnline(): Boolean = runCatching {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        // VALIDATED istenmez: bazı araç yazılımları ağı hiç "doğrulanmış" işaretlemez. Kapalı portal / yarım bağlantı
        // durumunu [ProbeRunGuard] yakalar.
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    }.getOrDefault(true)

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
        private const val KEY_SHOW_DEAD = "show_dead"
        private const val PROBE_CONCURRENCY = 4
        private const val PROBE_CHUNK = 24
        private const val NETWORK_TRIGGER_GAP_MS = 60_000L
        private const val GUARD_HOLD_MS = 60L * 60 * 1000
    }
}
