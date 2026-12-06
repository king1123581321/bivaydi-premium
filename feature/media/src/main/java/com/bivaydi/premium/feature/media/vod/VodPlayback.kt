package com.bivaydi.premium.feature.media.vod

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import com.bivaydi.premium.feature.media.player.MediaPlayerController
import com.bivaydi.premium.feature.media.player.NowPlayingMeta
import com.bivaydi.premium.feature.media.player.PlaybackClient
import com.bivaydi.premium.feature.media.player.PlaybackKind
import com.bivaydi.premium.feature.media.player.SubtitleSize
import com.bivaydi.premium.feature.media.player.TrackOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** "Başka kaynak dene" seçeneği: aynı öğenin başka adresi ya da başka kaynaktaki aynı eser. */
data class VodAlternate(val label: String, val detail: String, val streamIndex: Int? = null, val item: VodItem? = null)

/** Oynatma oturumu (değişmez). */
data class VodSession(
    val item: VodItem,
    val episode: VodEpisode? = null,
    val streams: List<VodStream> = emptyList(),
    val streamIndex: Int = 0,
    val subtitles: List<VodSubtitle> = emptyList(),
    /** Harici altyazılar akışa eklendi mi (bozuk altyazı dosyası oynatmayı düşürürse onlarsız yeniden denenir). */
    val sideSubs: Boolean = true,
    val loading: Boolean = true,
    /** Kullanıcıya gösterilen hata; null = sorun yok. */
    val error: String? = null,
    val alternates: List<VodAlternate> = emptyList(),
    val intro: IntroRange? = null,
    val next: VodEpisode? = null,
    /** Sonraki bölüm geri sayımı (sn); null = yok. */
    val countdown: Int? = null,
    val nextDismissed: Boolean = false,
    val status: String? = null,
) {
    val resumeKey: String get() = episode?.id ?: item.id
    val title: String get() = item.title
    val subtitle: String?
        get() = episode?.let { "S${it.seasonNumber} · B${it.number} · ${it.title}" } ?: item.year?.toString()
}

data class VodProgress(val positionMs: Long = 0L, val durationMs: Long = 0L, val bufferedMs: Long = 0L)

/** Oynatıcı tercihleri (kalıcı). */
data class VodPrefs(
    val subtitleSize: SubtitleSize = SubtitleSize.M,
    val subtitleBackground: Boolean = true,
    /** Son seçilen altyazı dili; null = kapalı. */
    val subtitleLang: String? = null,
    val audioLang: String? = null,
)

/**
 * Film & Dizi oynatma: paylaşılan oynatıcının ([MediaPlayerController]) VOD sahibi. Kaldığı yerden başlatır, 5 sn'de bir ve
 * duraklatma/çıkışta konumu kaydeder (%95 = izlendi), sonraki bölüm geri sayımı, giriş atlama, hata → yedek adres / başka kaynak.
 * Ana iş parçacığından çağrılır.
 */
@OptIn(UnstableApi::class)
class VodController(
    context: Context,
    val repository: VodRepository,
    val media: MediaPlayerController,
) : PlaybackClient {
    private val app = context.applicationContext
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefsStore = app.getSharedPreferences("bivaydi_vod_player", Context.MODE_PRIVATE)

    private val _session = MutableStateFlow<VodSession?>(null)
    val session: StateFlow<VodSession?> = _session.asStateFlow()

    private val _playerOpen = MutableStateFlow(false)
    /** Tam ekran oynatıcı açık mı (kapalıyken oturum mini oynatıcıda sürer). */
    val playerOpen: StateFlow<Boolean> = _playerOpen.asStateFlow()

    private val _progress = MutableStateFlow(VodProgress())
    val progress: StateFlow<VodProgress> = _progress.asStateFlow()

    private val _prefs = MutableStateFlow(loadPrefs())
    val prefs: StateFlow<VodPrefs> = _prefs.asStateFlow()

    private var loadJob: Job? = null
    private var tickJob: Job? = null
    private var countdownJob: Job? = null
    private var networkRetries = 0

    // ---- genel ----

    /** Oynat: [episode] verilmezse film; [fromStart] true ise kaldığı yer yok sayılır. */
    fun play(item: VodItem, episode: VodEpisode? = null, fromStart: Boolean = false) {
        saveProgress()
        cancelJobs()
        networkRetries = 0
        _playerOpen.value = true
        _session.value = VodSession(item, episode, loading = true, status = "Hazırlanıyor…")
        _progress.value = VodProgress()
        loadJob = main.launch {
            val streams = runCatching { repository.streamsFor(item, episode) }.getOrDefault(emptyList())
            if (streams.isEmpty()) {
                _session.update { it?.copy(loading = false, status = null, error = "Bu içerik için oynatılabilir adres bulunamadı.", alternates = alternatesFor(item, emptyList(), -1)) }
                return@launch
            }
            val subs = runCatching { repository.subtitlesFor(item, episode) }.getOrDefault(emptyList())
            val intro = runCatching { repository.introFor(item, episode) }.getOrNull()
            val start = if (fromStart) 0L else repository.resume.book.value.positionFor(episode?.id ?: item.id)
            _session.update { it?.copy(streams = streams, subtitles = subs, intro = intro, status = null) }
            startStream(0, start, sideSubs = true)
            // Sonraki bölüm arka planda (sunucu kaynaklarında ağ isteği olabilir)
            if (episode != null) {
                val next = runCatching { repository.nextEpisode(item, episode) }.getOrNull()
                _session.update { s -> if (s?.episode?.id == episode.id) s.copy(next = next) else s }
            }
        }
    }

    /**
     * "Oynat / Devam Et" (katalog, kahraman, Devam satırı): film → kaldığı yerden; dizi → yarım kalan bölüm, yoksa sıradaki
     * izlenmemiş bölüm ([EpisodeNavigator.resumeTarget]).
     */
    fun resumeItem(item: VodItem) {
        if (item.kind == VodKind.MOVIE) { play(item); return }
        main.launch {
            val target = runCatching {
                val seasons = repository.seasons(item).map { s -> s.copy(episodes = repository.episodes(item, s)) }
                EpisodeNavigator.resumeTarget(seasons, repository.resume.book.value)
            }.getOrNull()
            if (target != null) play(item, target)
            else {
                _playerOpen.value = true
                _session.value = VodSession(item, loading = false, error = "Bu dizinin bölümleri alınamadı.")
            }
        }
    }

    fun openPlayer() { if (_session.value != null) _playerOpen.value = true }

    /** Tam ekrandan çık: oturum mini oynatıcıda sürer. */
    fun closePlayer() { _playerOpen.value = false; saveProgress() }

    /** Oturumu kapatır (konum kaydedilir), oynatıcı bırakılır. */
    fun stop() {
        saveProgress()
        cancelJobs()
        media.release(this)
        _session.value = null
        _playerOpen.value = false
        _progress.value = VodProgress()
    }

    override fun onPreempted() {
        // Canlı TV oynatıcıyı aldı: o an oynatıcı hâlâ bu içerikte → konum kaydedilir.
        saveProgress()
        cancelJobs()
        _session.value = null
        _playerOpen.value = false
        _progress.value = VodProgress()
    }

    override fun onStopRequested() = stop()

    // ---- denetimler ----

    fun togglePlayPause() {
        val p = media.playerFor(this)
        val s = _session.value ?: return
        if (p == null) { play(s.item, s.episode); return }
        if (p.playWhenReady) { p.pause(); saveProgress() } else {
            if (p.playbackState == Player.STATE_IDLE) p.prepare()
            if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
            p.play()
        }
    }

    fun seekBy(deltaMs: Long) {
        val p = media.playerFor(this) ?: return
        seekTo(p.currentPosition + deltaMs)
    }

    fun seekTo(ms: Long) {
        val p = media.playerFor(this) ?: return
        val dur = media.durationMs()
        val target = if (dur > 0) ms.coerceIn(0L, (dur - 1_000L).coerceAtLeast(0L)) else ms.coerceAtLeast(0L)
        p.seekTo(target)
        _progress.update { it.copy(positionMs = target) }
        // Geri sarınca geri sayım iptal (yeniden yaklaşınca tekrar başlar)
        if (_session.value?.countdown != null && dur - target > NEXT_TRIGGER_MS) cancelCountdown(dismiss = false)
    }

    fun skipIntro() {
        val intro = _session.value?.intro ?: return
        seekTo(intro.endMs)
    }

    fun setSpeed(speed: Float) = media.setSpeed(this, speed)

    fun selectAudio(o: TrackOption) {
        media.selectTrack(this, C.TRACK_TYPE_AUDIO, o)
        updatePrefs(_prefs.value.copy(audioLang = o.language))
    }

    fun selectSubtitle(o: TrackOption?) {
        if (o == null) media.disableText(this) else media.selectTrack(this, C.TRACK_TYPE_TEXT, o)
        updatePrefs(_prefs.value.copy(subtitleLang = o?.language ?: if (o == null) null else "und"))
    }

    fun selectQuality(o: TrackOption?) {
        if (o == null) media.autoQuality(this) else media.selectTrack(this, C.TRACK_TYPE_VIDEO, o)
    }

    fun setSubtitleSize(s: SubtitleSize) = updatePrefs(_prefs.value.copy(subtitleSize = s))
    fun setSubtitleBackground(on: Boolean) = updatePrefs(_prefs.value.copy(subtitleBackground = on))

    /** Elle adres değiştir (ayarlardaki "Kaynak" listesi ya da hata kartı). Konum korunur. */
    fun switchStream(index: Int) {
        val s = _session.value ?: return
        if (index !in s.streams.indices) return
        val pos = media.positionMs().takeIf { media.isOwner(this) && it > 0 } ?: repository.resume.book.value.positionFor(s.resumeKey)
        networkRetries = 0
        startStream(index, pos, sideSubs = true)
    }

    fun tryAlternate(a: VodAlternate) {
        when {
            a.streamIndex != null -> switchStream(a.streamIndex)
            a.item != null -> play(a.item, null)
        }
    }

    fun playNextNow() {
        val s = _session.value ?: return
        val next = s.next ?: return
        cancelCountdown(dismiss = false)
        repository.resume.setWatched(s.resumeKey, s.item.id, s.episode?.id, true)
        play(s.item, next, fromStart = false)
    }

    fun cancelNext() = cancelCountdown(dismiss = true)

    /** Kullanıcı giriş işareti: bu dizi için şimdiki konumu giriş başı/sonu yap. */
    fun markIntroStart() {
        val s = _session.value ?: return
        val pos = media.positionMs()
        val end = s.intro?.endMs?.takeIf { it > pos } ?: (pos + 60_000L)
        setIntro(s, IntroRange(pos, end))
    }

    fun markIntroEnd() {
        val s = _session.value ?: return
        val pos = media.positionMs()
        val start = s.intro?.startMs?.takeIf { it < pos } ?: 0L
        setIntro(s, IntroRange(start, pos))
    }

    fun clearIntro() {
        val s = _session.value ?: return
        repository.setUserIntro(s.item.id, null)
        _session.update { it?.copy(intro = null) }
    }

    private fun setIntro(s: VodSession, r: IntroRange) {
        if (!r.valid) return
        repository.setUserIntro(s.item.id, r)
        _session.update { it?.copy(intro = r) }
    }

    // ---- iç ----

    private fun startStream(index: Int, startMs: Long, sideSubs: Boolean) {
        val s = _session.value ?: return
        val stream = s.streams.getOrNull(index) ?: return
        val p = media.acquire(this)
        media.setMeta(this, NowPlayingMeta(s.title, s.subtitle, PlaybackKind.VOD, s.episode?.thumbUrl ?: s.item.posterUrl))
        val pr = _prefs.value
        media.applyLanguagePrefs(this, pr.audioLang, pr.subtitleLang)
        _session.update { it?.copy(streamIndex = index, sideSubs = sideSubs, loading = true, error = null, alternates = emptyList()) }
        p.setMediaSource(buildSource(stream, if (sideSubs) s.subtitles else emptyList()), startMs.coerceAtLeast(0L))
        p.prepare()
        p.playWhenReady = true
        startTicker()
    }

    private fun buildSource(stream: VodStream, subs: List<VodSubtitle>): MediaSource {
        val ds = DefaultHttpDataSource.Factory()
            .setUserAgent(stream.headers["User-Agent"] ?: USER_AGENT)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(20_000)
            .setAllowCrossProtocolRedirects(true)
        val extra = stream.headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
        if (extra.isNotEmpty()) ds.setDefaultRequestProperties(extra)
        val subConfigs = subs.map { sub ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(
                    when (VodFormats.subtitleFormat(sub)) {
                        "vtt" -> MimeTypes.TEXT_VTT
                        "ass" -> MimeTypes.TEXT_SSA
                        else -> MimeTypes.APPLICATION_SUBRIP
                    },
                )
                .setLanguage(sub.language)
                .setLabel(sub.label)
                .build()
        }
        val item = MediaItem.Builder()
            .setUri(stream.url)
            .apply { if (VodFormats.streamFormat(stream) == "hls") setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setSubtitleConfigurations(subConfigs)
            .build()
        // DefaultMediaSourceFactory: HLS / ilerlemeli (MP4, MKV, WebM, TS) + harici altyazıların birleştirilmesi.
        return DefaultMediaSourceFactory(ds).createMediaSource(item)
    }

    private fun startTicker() {
        tickJob?.cancel()
        tickJob = main.launch {
            var sinceSave = 0L
            while (isActive) {
                delay(TICK_MS)
                if (!media.isOwner(this@VodController)) break
                val pos = media.positionMs()
                val dur = media.durationMs()
                _progress.value = VodProgress(pos, dur, media.bufferedMs())
                if (media.state.value.playing) {
                    sinceSave += TICK_MS
                    if (sinceSave >= SAVE_EVERY_MS) { sinceSave = 0; saveProgress() }
                }
                maybeStartCountdown(pos, dur, ended = media.state.value.ended)
            }
        }
    }

    private fun maybeStartCountdown(pos: Long, dur: Long, ended: Boolean) {
        val s = _session.value ?: return
        if (s.next == null || s.nextDismissed || s.countdown != null || countdownJob?.isActive == true) return
        val near = dur > 60_000L && dur - pos <= NEXT_TRIGGER_MS
        if (!near && !ended) return
        countdownJob = main.launch {
            for (left in NEXT_COUNTDOWN_S downTo 1) {
                _session.update { it?.copy(countdown = left) }
                delay(1_000)
            }
            playNextNow()
        }
    }

    private fun cancelCountdown(dismiss: Boolean) {
        countdownJob?.cancel()
        countdownJob = null
        _session.update { cur -> cur?.let { c -> c.copy(countdown = null, nextDismissed = c.nextDismissed || dismiss) } }
    }

    /** Konumu izleme defterine yazar (oynatıcı bu oturumdaysa). */
    fun saveProgress() {
        val s = _session.value ?: return
        if (!media.isOwner(this)) return
        val dur = media.durationMs()
        val pos = media.positionMs()
        if (dur <= 0 && pos <= 0) return
        repository.resume.update(s.resumeKey, s.item.id, s.episode?.id, pos, dur)
    }

    private fun onEnded() {
        val s = _session.value ?: return
        repository.resume.setWatched(s.resumeKey, s.item.id, s.episode?.id, true)
        if (s.next != null && !s.nextDismissed) {
            maybeStartCountdown(0, 0, ended = true)
        } else if (s.next == null) {
            // Film / son bölüm bitti: oynatıcıyı kapat, ayrıntıya dön (dinleyici geri çağrısının dışında bırakılır).
            cancelJobs()
            _session.value = null
            _playerOpen.value = false
            android.os.Handler(android.os.Looper.getMainLooper()).post { media.release(this@VodController) }
        }
    }

    private fun onError(e: PlaybackException) {
        val s = _session.value ?: return
        Log.w(TAG, "${s.title} #${s.streamIndex}: ${e.errorCodeName} ${e.message}")
        val pos = media.positionMs()
        // 1) Harici altyazı dosyası bozuk olabilir → aynı adres altyazısız
        if (s.sideSubs && s.subtitles.isNotEmpty() && isLikelyParseOrIo(e)) {
            _session.update { it?.copy(status = "Altyazı yüklenemedi; altyazısız açılıyor") }
            startStream(s.streamIndex, pos, sideSubs = false)
            return
        }
        // 2) Geçici ağ hatası → 2 kez yeniden dene
        if (isNetwork(e) && networkRetries < 2) {
            networkRetries++
            _session.update { it?.copy(status = "Yeniden bağlanıyor…") }
            main.launch {
                delay(2_000L * networkRetries)
                media.playerFor(this@VodController)?.let { p -> p.prepare(); p.playWhenReady = true }
            }
            return
        }
        // 3) Hata kartı: bu öğenin diğer adresleri + başka kaynaklardaki aynı eser
        saveProgress()
        _session.update {
            it?.copy(
                loading = false, status = null,
                error = errorText(e),
                alternates = alternatesFor(s.item, s.streams, s.streamIndex),
            )
        }
    }

    private fun alternatesFor(item: VodItem, streams: List<VodStream>, current: Int): List<VodAlternate> {
        val out = ArrayList<VodAlternate>()
        streams.forEachIndexed { i, st ->
            if (i != current) out += VodAlternate(st.label ?: "Adres ${i + 1}", repository.sourceName(item.sourceId), streamIndex = i)
        }
        if (_session.value?.episode == null) {
            repository.alternatesFor(item).forEach { alt ->
                out += VodAlternate(alt.title + (alt.year?.let { " ($it)" } ?: ""), repository.sourceName(alt.sourceId), item = alt)
            }
        }
        return out
    }

    private fun isNetwork(e: PlaybackException) = e.errorCode in setOf(
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
    )

    private fun isLikelyParseOrIo(e: PlaybackException) = e.errorCode in setOf(
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_UNSPECIFIED,
    )

    private fun errorText(e: PlaybackException): String = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
            "Yayın adresi yanıt vermiyor (kaldırılmış ya da yetki gerekiyor)."
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            "Bağlantı kurulamadı. İnternet bağlantısını kontrol edin."
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
            "Bu dosyanın biçimi bu cihazda çözülemiyor."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "Dosya biçimi desteklenmiyor."
        else -> "Bu yayın açılamadı (${e.errorCodeName})."
    }

    override val listener: Player.Listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> {
                    networkRetries = 0
                    _session.update { it?.copy(loading = false, status = null) }
                }
                Player.STATE_ENDED -> onEnded()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) saveProgress()
        }

        override fun onPlayerError(error: PlaybackException) = onError(error)
    }

    private fun cancelJobs() {
        loadJob?.cancel(); loadJob = null
        tickJob?.cancel(); tickJob = null
        countdownJob?.cancel(); countdownJob = null
    }

    private fun loadPrefs() = VodPrefs(
        subtitleSize = SubtitleSize.entries.getOrElse(prefsStore.getInt("sub_size", SubtitleSize.M.ordinal)) { SubtitleSize.M },
        subtitleBackground = prefsStore.getBoolean("sub_bg", true),
        subtitleLang = prefsStore.getString("sub_lang", null),
        audioLang = prefsStore.getString("audio_lang", null),
    )

    private fun updatePrefs(p: VodPrefs) {
        _prefs.value = p
        prefsStore.edit()
            .putInt("sub_size", p.subtitleSize.ordinal)
            .putBoolean("sub_bg", p.subtitleBackground)
            .putString("sub_lang", p.subtitleLang)
            .putString("audio_lang", p.audioLang)
            .apply()
    }

    companion object {
        private const val TAG = "BivaydiVod"
        private const val TICK_MS = 500L
        const val SAVE_EVERY_MS = 5_000L
        const val NEXT_TRIGGER_MS = 12_000L
        const val NEXT_COUNTDOWN_S = 10
        val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) bivaydi-premium"
    }
}
