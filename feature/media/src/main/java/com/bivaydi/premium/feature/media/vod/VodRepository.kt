package com.bivaydi.premium.feature.media.vod

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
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
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Kaynağın son eşitleme durumu ("Kaynaklar" ekranı). */
data class SourceStatus(
    val count: Int = 0,
    val syncedAt: Long = 0L,
    val error: String? = null,
    val syncing: Boolean = false,
)

/**
 * Film & Dizi kataloğu: kaynak ayarları, eşitleme (açılışta + 6 sa'te bir), dosya önbelleği (files/vod/cache), TMDB süsleme,
 * izleme defteri. Kaynak sırası: kullanıcının kendi sunucuları/listeleri → Seçkiler → Internet Archive; aynı eser tek kart olur.
 */
class VodRepository(
    context: Context,
    private val scope: CoroutineScope,
    private val http: HttpFetcher = VodHttp,
) {
    private val app = context.applicationContext
    private val dir = File(app.filesDir, "vod")
    private val cacheDir = File(dir, "cache")
    private val sourcesFile = File(dir, "sources.json")
    private val tmdbFile = File(dir, "tmdb.json")
    private val prefs = app.getSharedPreferences("bivaydi_vod", Context.MODE_PRIVATE)
    private val syncMutex = Mutex()

    val resume = VodResumeStore(app, scope)

    private val _sources = MutableStateFlow(loadSources())
    val sources: StateFlow<List<VodSourceConfig>> = _sources.asStateFlow()

    private val bySource = ConcurrentHashMap<String, List<VodItem>>()

    private val _all = MutableStateFlow<List<VodItem>>(emptyList())
    /** Tüm kaynakların tüm öğeleri (alternatif adresler için). */
    val all: StateFlow<List<VodItem>> = _all.asStateFlow()

    private val _catalog = MutableStateFlow<List<VodItem>>(emptyList())
    /** Gösterilen katalog (tekilleştirilmiş, TMDB ile süslenmiş). */
    val catalog: StateFlow<List<VodItem>> = _catalog.asStateFlow()

    private val _status = MutableStateFlow<Map<String, SourceStatus>>(emptyMap())
    val status: StateFlow<Map<String, SourceStatus>> = _status.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _tmdbKey = MutableStateFlow(prefs.getString(KEY_TMDB, null)?.takeIf { it.isNotBlank() } ?: BUILD_TMDB_KEY)
    /** Etkin TMDB anahtarı (Kaynaklar ekranından girilen, yoksa derlemedeki TMDB_KEY; ikisi de boşsa TMDB kapalı). */
    val tmdbKey: StateFlow<String> = _tmdbKey.asStateFlow()

    private val tmdbCache = ConcurrentHashMap<String, Pair<Long, TmdbMatch?>>()
    @Volatile private var trending: List<TmdbTrend> = emptyList()

    private val providers = ConcurrentHashMap<String, Pair<VodSourceConfig, VodProvider>>()
    private val seasonCache = ConcurrentHashMap<String, List<VodSeason>>()
    private val episodeCache = ConcurrentHashMap<String, List<VodEpisode>>()

    private var loop: Job? = null

    /** Film & Dizi ilk açıldığında: önbellek + seçkiler hemen, ardından eşitleme ve 6 sa'te bir yenileme. Tekrar çağrı yok sayılır. */
    fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch(Dispatchers.IO) {
            loadCaches()
            publish()
            _loaded.value = true
            while (isActive) {
                syncAll()
                delay(REFRESH_EVERY_MS)
            }
        }
    }

    /** Elle yenileme ("Kaynaklar" → Şimdi eşitle). */
    fun refreshNow() {
        scope.launch(Dispatchers.IO) { syncAll() }
    }

    // ---- kaynak ayarları ----

    fun addSource(cfg: VodSourceConfig) {
        val id = cfg.id.ifBlank { "${cfg.type.name.lowercase()}-${System.currentTimeMillis().toString(36)}" }
        saveSources(_sources.value.filter { it.id != id } + cfg.copy(id = id))
        scope.launch(Dispatchers.IO) { syncOne(cfg.copy(id = id)); publish() }
    }

    fun updateSource(cfg: VodSourceConfig) {
        saveSources(_sources.value.map { if (it.id == cfg.id) cfg else it })
        providers.remove(cfg.id)
        scope.launch(Dispatchers.IO) { if (cfg.enabled) syncOne(cfg); publish() }
    }

    fun setEnabled(id: String, enabled: Boolean) {
        val cfg = _sources.value.firstOrNull { it.id == id } ?: return
        updateSource(cfg.copy(enabled = enabled))
    }

    fun removeSource(id: String) {
        val cfg = _sources.value.firstOrNull { it.id == id } ?: return
        if (cfg.builtIn) { setEnabled(id, false); return }
        saveSources(_sources.value.filter { it.id != id })
        providers.remove(id)
        bySource.remove(id)
        _status.update { it - id }
        runCatching { File(cacheDir, "$id.json").delete() }
        scope.launch(Dispatchers.IO) { publish() }
    }

    /** Bağlantı testi (kaydetmeden). */
    suspend fun test(cfg: VodSourceConfig): Result<String> = withContext(Dispatchers.IO) {
        runCatching { createProvider(cfg).test() }.recoverCatching { e -> throw IllegalStateException(friendly(e), e) }
    }

    fun setTmdbKey(key: String) {
        prefs.edit().putString(KEY_TMDB, key.trim()).apply()
        _tmdbKey.value = key.trim().ifEmpty { BUILD_TMDB_KEY }
        scope.launch(Dispatchers.IO) { enrich(force = false); publish() }
    }

    // ---- ayrıntı / oynatma ----

    fun item(id: String): VodItem? = _catalog.value.firstOrNull { it.id == id } ?: _all.value.firstOrNull { it.id == id }

    fun alternatesFor(item: VodItem): List<VodItem> = VodRows.alternatesOf(item, _all.value)

    fun sourceName(sourceId: String): String = _sources.value.firstOrNull { it.id == sourceId }?.name ?: sourceId

    suspend fun seasons(item: VodItem): List<VodSeason> {
        if (item.seasons.isNotEmpty()) return item.seasons
        seasonCache[item.id]?.let { return it }
        val p = provider(item.sourceId) ?: return emptyList()
        return withContext(Dispatchers.IO) { p.seasons(item) }.also { if (it.isNotEmpty()) seasonCache[item.id] = it }
    }

    suspend fun episodes(item: VodItem, season: VodSeason): List<VodEpisode> {
        if (season.episodes.isNotEmpty()) return season.episodes
        val key = item.id + "|" + season.id
        episodeCache[key]?.let { return it }
        val p = provider(item.sourceId) ?: return emptyList()
        return withContext(Dispatchers.IO) { p.episodes(item, season) }.also { if (it.isNotEmpty()) episodeCache[key] = it }
    }

    /** Sonraki bölüm (sezon sonunda bir sonraki sezonun ilki). */
    suspend fun nextEpisode(item: VodItem, current: VodEpisode): VodEpisode? = runCatching {
        val seasons = seasons(item)
        val si = seasons.indexOfFirst { it.number == current.seasonNumber }.takeIf { it >= 0 } ?: return@runCatching null
        val eps = episodes(item, seasons[si])
        val i = eps.indexOfFirst { it.id == current.id }
        eps.getOrNull(i + 1)?.takeIf { i >= 0 } ?: seasons.getOrNull(si + 1)?.let { episodes(item, it).firstOrNull() }
    }.getOrNull()

    suspend fun streamsFor(item: VodItem, episode: VodEpisode?): List<VodStream> {
        val p = provider(item.sourceId) ?: return episode?.streams ?: item.streams
        return withContext(Dispatchers.IO) { p.streamUrls(item, episode) }
    }

    suspend fun subtitlesFor(item: VodItem, episode: VodEpisode?): List<VodSubtitle> {
        val p = provider(item.sourceId) ?: return episode?.subtitles ?: item.subtitles
        return runCatching { withContext(Dispatchers.IO) { p.subtitles(item, episode) } }.getOrDefault(emptyList())
    }

    /** Giriş aralığı: kullanıcının bu dizi için işaretlediği (öncelikli) ya da kaynaktan gelen. */
    suspend fun introFor(item: VodItem, episode: VodEpisode?): IntroRange? {
        userIntro(item.id)?.let { return it }
        val p = provider(item.sourceId) ?: return episode?.intro ?: item.intro
        return runCatching { withContext(Dispatchers.IO) { p.intro(item, episode) } }.getOrNull()
    }

    /** Dizi başına kullanıcı giriş işareti (sn hassasiyetinde; null → sil). */
    fun setUserIntro(itemId: String, range: IntroRange?) {
        val e = prefs.edit()
        if (range == null || !range.valid) e.remove(KEY_INTRO + itemId) else e.putString(KEY_INTRO + itemId, "${range.startMs},${range.endMs}")
        e.apply()
    }

    fun userIntro(itemId: String): IntroRange? {
        val v = prefs.getString(KEY_INTRO + itemId, null) ?: return null
        val a = v.split(',').mapNotNull { it.trim().toLongOrNull() }
        return if (a.size == 2) IntroRange(a[0], a[1]).takeIf { it.valid } else null
    }

    // ---- iç ----

    private fun provider(sourceId: String): VodProvider? {
        val cfg = _sources.value.firstOrNull { it.id == sourceId } ?: return null
        val cached = providers[sourceId]
        if (cached != null && cached.first == cfg) return cached.second
        return createProvider(cfg).also { providers[sourceId] = cfg to it }
    }

    private val archiveForCurated by lazy {
        InternetArchiveProvider(VodSourceConfig("archive-resolver", VodSourceType.INTERNET_ARCHIVE, "Internet Archive"), http)
    }

    private fun createProvider(cfg: VodSourceConfig): VodProvider = when (cfg.type) {
        VodSourceType.CURATED -> CuratedProvider(cfg, { app.assets.open(CURATED_ASSET).bufferedReader().use { it.readText() } }, archiveForCurated)
        VodSourceType.INTERNET_ARCHIVE -> InternetArchiveProvider(cfg, http)
        VodSourceType.JELLYFIN, VodSourceType.EMBY -> JellyfinProvider(cfg, http)
        VodSourceType.PLEX -> PlexProvider(cfg, http)
        VodSourceType.PLAYLIST -> PlaylistProvider(cfg, http)
    }

    private fun loadSources(): List<VodSourceConfig> {
        val saved = runCatching { if (sourcesFile.isFile) sourcesFile.readText() else null }.getOrNull()
        if (saved != null) {
            val list = VodSourceConfig.decodeList(saved)
            // Yerleşik kaynaklar hep listede (kapatılabilir, silinemez)
            val missing = VodSourceConfig.DEFAULTS.filter { d -> list.none { it.id == d.id } }
            return missing + list
        }
        val fromAsset = runCatching { app.assets.open(SOURCES_ASSET).bufferedReader().use { it.readText() } }.getOrNull()
        return VodSourceConfig.DEFAULTS + VodSourceConfig.decodeList(fromAsset).filter { c -> VodSourceConfig.DEFAULTS.none { it.id == c.id } }
    }

    private fun saveSources(list: List<VodSourceConfig>) {
        _sources.value = list
        scope.launch(Dispatchers.IO) {
            runCatching {
                dir.mkdirs()
                val tmp = File(dir, "sources.json.tmp")
                tmp.writeText(VodSourceConfig.encodeList(_sources.value))
                if (!tmp.renameTo(sourcesFile)) { sourcesFile.delete(); tmp.renameTo(sourcesFile) }
            }
        }
    }

    private suspend fun loadCaches() {
        for (cfg in _sources.value) {
            if (cfg.type == VodSourceType.CURATED) {
                runCatching { createProvider(cfg).catalog() }.getOrNull()?.let { bySource[cfg.id] = it }
                continue
            }
            val f = File(cacheDir, "${cfg.id}.json")
            if (!f.isFile) continue
            runCatching { VodJson.parseCatalog(f.readText(), cfg.id) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let {
                bySource[cfg.id] = it
                _status.update { m -> m + (cfg.id to SourceStatus(it.size, f.lastModified())) }
            }
        }
        loadTmdbCache()
    }

    private suspend fun syncAll() = syncMutex.withLock {
        _syncing.value = true
        try {
            coroutineScope {
                _sources.value.filter { it.enabled }.map { cfg -> async { syncOne(cfg) } }.awaitAll()
            }
            publish()
            if (enrich(force = false)) publish()
        } finally {
            _syncing.value = false
        }
    }

    private suspend fun syncOne(cfg: VodSourceConfig) {
        _status.update { it + (cfg.id to (it[cfg.id] ?: SourceStatus()).copy(syncing = true)) }
        val result = runCatching { provider(cfg.id)?.catalog() ?: createProvider(cfg).catalog() }
        result.onSuccess { items ->
            bySource[cfg.id] = items
            _status.update { it + (cfg.id to SourceStatus(items.size, System.currentTimeMillis())) }
            if (cfg.type != VodSourceType.CURATED) {
                runCatching {
                    cacheDir.mkdirs()
                    val tmp = File(cacheDir, "${cfg.id}.json.tmp")
                    tmp.writeText(VodJson.encodeCatalog(items))
                    val f = File(cacheDir, "${cfg.id}.json")
                    if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "${cfg.name}: ${e.message}")
            _status.update { it + (cfg.id to (it[cfg.id] ?: SourceStatus()).copy(syncing = false, error = friendly(e))) }
        }
    }

    /** Katalog yayını: etkin kaynaklar öncelik sırasıyla, TMDB süslemesi, tekilleştirme. */
    private fun publish() {
        val enabled = _sources.value.filter { it.enabled }
        val ordered = enabled.filter { !it.builtIn } +
            enabled.filter { it.type == VodSourceType.CURATED } + enabled.filter { it.type == VodSourceType.INTERNET_ARCHIVE }
        val raw = ordered.flatMap { bySource[it.id].orEmpty() }
        val decorated = applyTrending(raw.map(::applyTmdb))
        _all.value = decorated
        _catalog.value = VodRows.dedupe(decorated)
    }

    private fun tmdbKeyOf(it: VodItem) = it.matchKey + "|" + it.kind.name

    private fun applyTmdb(item: VodItem): VodItem {
        val m = tmdbCache[tmdbKeyOf(item)]?.second ?: return item
        val fromArchive = item.posterUrl?.contains("archive.org/services/img") == true
        val englishOverview = item.sourceId == "archive" || item.overview == null
        return item.copy(
            posterUrl = if (item.posterUrl == null || fromArchive) m.posterUrl ?: item.posterUrl else item.posterUrl,
            backdropUrl = item.backdropUrl ?: m.backdropUrl,
            overview = if (englishOverview) m.overview ?: item.overview else item.overview,
            rating = item.rating ?: m.rating,
            genres = item.genres.ifEmpty { m.genres },
            cast = item.cast.ifEmpty { m.cast },
            tmdbId = item.tmdbId ?: m.id,
        )
    }

    private fun applyTrending(items: List<VodItem>): List<VodItem> {
        val t = trending
        if (t.isEmpty()) return items
        return items.map { item ->
            val rank = t.indexOfFirst { tr ->
                tr.kind == item.kind && (VodText.sameWork(tr.title, tr.year, item.title, item.year) ||
                    (tr.originalTitle != null && VodText.sameWork(tr.originalTitle, tr.year, item.title, item.year)))
            }
            when {
                rank >= 0 -> item.copy(featured = rank + 1)
                item.featured != null -> item.copy(featured = item.featured + 100)
                else -> item
            }
        }
    }

    /** TMDB'den eksik üst veriyi tamamlar (eşitleme başına en çok [TMDB_LOOKUPS_PER_SYNC] sorgu). Değişiklik olduysa true. */
    private fun enrich(force: Boolean): Boolean {
        val client = TmdbClient(_tmdbKey.value, http)
        if (!client.enabled) return false
        var changed = false
        var lookups = 0
        val now = System.currentTimeMillis()
        for (item in VodRows.dedupe(_sources.value.filter { it.enabled }.flatMap { bySource[it.id].orEmpty() })) {
            val k = tmdbKeyOf(item)
            val prev = tmdbCache[k]
            val fresh = prev != null && (prev.second != null || now - prev.first < TMDB_MISS_RETRY_MS)
            if (fresh && !force) continue
            val needs = item.posterUrl == null || item.backdropUrl == null || item.overview == null || item.cast.isEmpty() ||
                item.sourceId == "archive"
            if (!needs) continue
            if (lookups++ >= TMDB_LOOKUPS_PER_SYNC) break
            val r = runCatching { client.lookup(item.title, item.originalTitle, item.year, item.kind) }
            val err = r.exceptionOrNull()
            if (err != null) {
                // Anahtar geçersizse bu eşitlemede başka sorgu yapma; geçici ağ hatasında sonraki öğeye geç.
                if (err is HttpStatusException && err.code == 401) break
                continue
            }
            tmdbCache[k] = now to r.getOrNull()
            changed = true
        }
        runCatching { client.trending() }.getOrNull()?.let { trending = it; changed = true }
        if (changed) saveTmdbCache()
        return changed
    }

    private fun loadTmdbCache() {
        runCatching {
            if (!tmdbFile.isFile) return
            val o = JSONObject(tmdbFile.readText())
            for (k in o.keys()) {
                val e = o.optJSONObject(k) ?: continue
                val t = e.optLong("t", 0L)
                val m = e.optJSONObject("m")?.let { j ->
                    TmdbMatch(
                        id = j.optInt("id"),
                        kind = if (j.optString("kind") == "SERIES") VodKind.SERIES else VodKind.MOVIE,
                        title = j.optString("title"),
                        year = j.optIntOrNull("year"),
                        posterUrl = j.str("poster"),
                        backdropUrl = j.str("backdrop"),
                        overview = j.str("overview"),
                        rating = j.optDoubleOrNull("rating"),
                        genres = j.optJSONArray("genres")?.strings()?.mapNotNull { VodGenre.byName(it) }.orEmpty(),
                        cast = j.optJSONArray("cast")?.strings().orEmpty(),
                    )
                }
                tmdbCache[k] = t to m
            }
        }
    }

    private fun saveTmdbCache() {
        runCatching {
            val o = JSONObject()
            tmdbCache.forEach { (k, v) ->
                val e = JSONObject().put("t", v.first)
                v.second?.let { m ->
                    val j = JSONObject().put("id", m.id).put("kind", m.kind.name).put("title", m.title)
                    m.year?.let { j.put("year", it) }
                    m.posterUrl?.let { j.put("poster", it) }
                    m.backdropUrl?.let { j.put("backdrop", it) }
                    m.overview?.let { j.put("overview", it) }
                    m.rating?.let { j.put("rating", it) }
                    j.put("genres", org.json.JSONArray(m.genres.map { it.name }))
                    j.put("cast", org.json.JSONArray(m.cast))
                    e.put("m", j)
                }
                o.put(k, e)
            }
            dir.mkdirs()
            tmdbFile.writeText(o.toString())
        }
    }

    companion object {
        private const val TAG = "BivaydiVod"
        const val REFRESH_EVERY_MS = 6L * 60 * 60 * 1000
        private const val TMDB_LOOKUPS_PER_SYNC = 80
        private const val TMDB_MISS_RETRY_MS = 30L * 24 * 60 * 60 * 1000
        const val CURATED_ASSET = "vod/curated.json"
        const val SOURCES_ASSET = "vod/vod_sources.json"
        private const val KEY_TMDB = "tmdb_key"
        private const val KEY_INTRO = "intro_"

        /** CI'da GitHub Secret `TMDB_KEY` → BuildConfig; yerelde boş (TMDB kapalı). */
        private val BUILD_TMDB_KEY: String = runCatching { com.bivaydi.premium.feature.media.BuildConfig.TMDB_KEY }.getOrDefault("")

        /** Kullanıcıya gösterilecek kısa hata. */
        fun friendly(e: Throwable): String = when {
            e is HttpStatusException && (e.code == 401 || e.code == 403) -> "Yetki reddedildi (anahtar/belirteç yanlış)"
            e is HttpStatusException && e.code == 404 -> "Adres bulunamadı (404)"
            e is HttpStatusException -> "Sunucu hatası (HTTP ${e.code})"
            e is java.net.UnknownHostException -> "Sunucu adı çözülemedi"
            e is java.net.ConnectException -> "Sunucuya bağlanılamadı"
            e is java.net.SocketTimeoutException -> "Sunucu yanıt vermedi (zaman aşımı)"
            e is org.json.JSONException -> "Yanıt okunamadı (biçim tanınmadı)"
            e is java.net.MalformedURLException -> "Adres geçersiz"
            else -> e.message?.take(120) ?: "Bilinmeyen hata"
        }
    }
}
