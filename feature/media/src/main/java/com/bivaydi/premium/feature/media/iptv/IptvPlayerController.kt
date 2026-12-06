package com.bivaydi.premium.feature.media.iptv

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.bivaydi.premium.feature.media.player.MediaPlayerController
import com.bivaydi.premium.feature.media.player.NowPlayingMeta
import com.bivaydi.premium.feature.media.player.PlaybackClient
import com.bivaydi.premium.feature.media.player.PlaybackKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** IPTV sekmesinin görünümü. Mini oynatıcı (uygulama içi PiP) sekme dışındayken kendiliğinden görünür. */
enum class IptvViewMode { FULL, SPLIT }

/** Arayüzün okuduğu oynatıcı durumu (değişmez). */
data class IptvUiState(
    val channel: IptvChannel? = null,
    /** Oturum açık: bir kanal çalıyor / açılmaya çalışılıyor (mini oynatıcı görünür). */
    val active: Boolean = false,
    val playing: Boolean = false,
    val playWhenReady: Boolean = false,
    val buffering: Boolean = false,
    /** Bu adresten görüntü (ya da yalnız ses kanalında ses) geldi mi. */
    val alive: Boolean = false,
    val videoAspect: Float = 16f / 9f,
    /** Kısa durum metni (ör. "Yeniden bağlanıyor…"); null = sorun yok. */
    val status: String? = null,
    /** Hiçbir kanal açılamadı. */
    val failedAll: Boolean = false,
)

/**
 * Canlı TV oturumu. Oynatıcı uygulama ölçeğinde paylaşılır ([MediaPlayerController]: Film & Dizi ile aynı ExoPlayer); tam ekran,
 * Orta (bölünmüş) ve mini oynatıcı aynı örneği kullanır, kap değişince yalnız görüntü yüzeyi ([attachSurface]) değişir.
 * Film & Dizi oynatıcıyı alırsa ([onPreempted]) bu oturum kapanır; Canlı TV'ye dönünce son kanal yeniden açılır.
 *
 * Dayanıklılık: uyarlanabilir HLS (varsayılan iz seçici), mobil için tampon (15–50 sn), canlı pencere gerisi → yeniden
 * yükleme, ağ hatası → 2/4/8 sn beklemeli 3 deneme → aynı kanalın sıradaki adresi → sıradaki çalışan kanal; 10 sn'de ilk
 * kare gelmezse adres ölü sayılır, adresleri biten kanal 24 sa atlanır. Çevrimdışıyken hiçbir kanal ölü sayılmaz.
 *
 * Tüm çağrılar ana iş parçacığından yapılmalıdır (ExoPlayer kuralı).
 */
@OptIn(UnstableApi::class)
class IptvPlayerController(
    context: Context,
    val repository: IptvRepository,
    /** Paylaşılan oynatıcı (Canlı TV + Film & Dizi). */
    val media: MediaPlayerController,
) : PlaybackClient {
    private val app = context.applicationContext
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = app.getSharedPreferences("bivaydi_iptv", Context.MODE_PRIVATE)
    private val policy = FailoverPolicy()

    private val _state = MutableStateFlow(IptvUiState())
    val state: StateFlow<IptvUiState> = _state.asStateFlow()

    private val _mode = MutableStateFlow(
        IptvViewMode.entries.getOrElse(prefs.getInt(KEY_MODE, IptvViewMode.FULL.ordinal)) { IptvViewMode.FULL },
    )
    val mode: StateFlow<IptvViewMode> = _mode.asStateFlow()

    /** Paylaşılan oynatıcı yalnız bu oturum sahibiyken görünür. */
    private val player: ExoPlayer? get() = media.playerFor(this)
    private var urlIndex = 0
    private var retries = 0
    private var probeJob: Job? = null
    private var retryJob: Job? = null
    private var pendingAutoplay = false
    /** Bu otomatik geçiş zincirinde denenmiş kanallar (sonsuz döngü olmasın). */
    private val triedInChain = LinkedHashSet<String>()

    init {
        main.launch {
            // Tüm liste (gizlenen ölüler dahil): çalan kanal listeden gizlense de güncel kalır.
            repository.allChannels.collect { list ->
                if (list.isEmpty()) return@collect
                // Yenilenen listede aynı kanal (aynı kimlik) varsa güncel adreslerle değiştir (çalan akışa dokunmadan).
                // Adres sırası sağlığa göre değişebilir: çalan adresin yeni sırası bulunur; bulunamazsa eski kayıt kalır.
                _state.value.channel?.let { cur ->
                    list.firstOrNull { it.id == cur.id }?.takeIf { it != cur }?.let { fresh ->
                        val curUrl = cur.streams.getOrNull(urlIndex)?.url
                        val idx = if (curUrl == null) -1 else fresh.streams.indexOfFirst { it.url == curUrl }
                        if (idx >= 0) {
                            urlIndex = idx
                            _state.update { it.copy(channel = fresh) }
                        } else if (!_state.value.active) {
                            _state.update { it.copy(channel = fresh) } // oturum kapalı: sonraki açılış güncel adreslerle
                        }
                    }
                }
                if (pendingAutoplay) {
                    pendingAutoplay = false
                    pickInitial(repository.channels.value.ifEmpty { list })?.let { play(it, userInitiated = false) }
                }
            }
        }
    }

    fun setMode(m: IptvViewMode) {
        _mode.value = m
        prefs.edit().putInt(KEY_MODE, m.ordinal).apply()
    }

    /** Sıfır kurulum: oturum yoksa hemen son kanal (yoksa TRT 1 / ulusal sıra) çalar; liste henüz yoksa gelince çalar. */
    fun ensurePlaying() {
        repository.start()
        if (_state.value.active) return
        val list = repository.channels.value.ifEmpty { repository.allChannels.value }
        val first = pickInitial(list)
        if (first == null) {
            pendingAutoplay = true
            _state.update { it.copy(active = true, status = "Kanal listesi yükleniyor…", failedAll = false) }
        } else {
            play(first, userInitiated = false)
        }
    }

    private fun pickInitial(list: List<IptvChannel>) =
        ChannelPicker.initial(list, repository.lastChannelId, repository.dead.value, System.currentTimeMillis())

    /** Kanalı çalar. Kullanıcı seçimiyse ölü işareti olsa da denenir ve otomatik geçiş zinciri sıfırlanır. */
    fun play(channel: IptvChannel, userInitiated: Boolean = true, status: String? = null) {
        cancelJobs()
        if (userInitiated) triedInChain.clear()
        triedInChain += channel.id
        urlIndex = 0
        retries = 0
        repository.setLastChannel(channel.id)
        _state.update {
            it.copy(channel = channel, active = true, alive = false, status = status, failedAll = false, buffering = true)
        }
        startCurrentUrl()
    }

    /** Önceki / sonraki kanal ([within] verilirse o liste içinde, ör. seçili kategori); ölü kanallar atlanır. */
    fun step(dir: Int, within: List<IptvChannel>? = null) {
        val list = within?.takeIf { it.isNotEmpty() } ?: repository.channels.value
        val cur = _state.value.channel?.id
        val next = ChannelPicker.neighbor(list, cur, dir, repository.dead.value, System.currentTimeMillis())
            ?: ChannelPicker.neighbor(list, cur, dir, repository.dead.value, System.currentTimeMillis(), includeDead = true)
            ?: return
        play(next, userInitiated = true)
    }

    fun togglePlayPause() {
        val p = player
        if (p == null) {
            _state.value.channel?.let { play(it) } ?: ensurePlaying()
            return
        }
        if (p.playWhenReady) p.pause() else {
            // Canlı yayında duraklatmadan dönünce canlı uca atla.
            if (p.isCurrentMediaItemLive) p.seekToDefaultPosition()
            if (p.playbackState == Player.STATE_IDLE) p.prepare()
            p.play()
        }
    }

    /** Oturumu kapatır: paylaşılan oynatıcı bırakılır (çözücü belleği boşalır), mini oynatıcı kaybolur. */
    fun stop() {
        cancelJobs()
        pendingAutoplay = false
        media.release(this)
        _state.update { IptvUiState(channel = it.channel) }
    }

    /** Film & Dizi oynatıcıyı aldı: oturum kapanır (kanal hatırlanır; Canlı TV'ye dönünce yeniden açılır). */
    override fun onPreempted() {
        cancelJobs()
        pendingAutoplay = false
        _state.update { IptvUiState(channel = it.channel) }
    }

    /** Mini oynatıcıdan Kapat. */
    override fun onStopRequested() = stop()

    // ---- görüntü yüzeyi (paylaşılan oynatıcıya iletilir) ----

    /** Görünür kap kendi TextureView'ini bağlar; son bağlayan kazanır. Akış yeniden yüklenmez (yalnız çıkış yüzeyi değişir). */
    fun attachSurface(view: TextureView) = media.attachSurface(view)

    /** Yalnız hâlâ etkin yüzeyse çözer (kap değişiminde yeni kap önce bağlanmış olabilir). */
    fun detachSurface(view: TextureView) = media.detachSurface(view)

    // ---- oynatma ----

    private fun ensurePlayer(): ExoPlayer = media.acquire(this)

    private fun startCurrentUrl() {
        val ch = _state.value.channel ?: return
        val stream = ch.streams.getOrNull(urlIndex) ?: run { onError(StreamErrorKind.FATAL); return }
        val p = ensurePlayer()
        media.setMeta(this, NowPlayingMeta(ch.name, ch.category.label, PlaybackKind.LIVE, ch.logo))
        _state.update { it.copy(alive = false, buffering = true) }
        p.setMediaSource(buildSource(stream))
        p.prepare()
        p.playWhenReady = true
        startProbe()
    }

    private fun buildSource(stream: IptvStream): MediaSource {
        val ds = DefaultHttpDataSource.Factory()
            .setUserAgent(stream.userAgent ?: DEFAULT_UA)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)
        stream.referrer?.let { ref ->
            val headers = HashMap<String, String>()
            headers["Referer"] = ref
            originOf(ref)?.let { headers["Origin"] = it }
            ds.setDefaultRequestProperties(headers)
        }
        val progressive = IptvStreamKind.isProgressive(stream.url)
        val item = MediaItem.Builder()
            .setUri(stream.url)
            .apply { if (!progressive) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .build()
        return if (progressive) ProgressiveMediaSource.Factory(ds).createMediaSource(item)
        else HlsMediaSource.Factory(ds).createMediaSource(item)
    }

    private fun startProbe() {
        probeJob?.cancel()
        probeJob = main.launch {
            delay(PROBE_TIMEOUT_MS)
            if (_state.value.alive) return@launch
            val p = player
            // Görüntü gelmedi ama ses çalıyor (yalnız ses / yüzey yok) → canlı say.
            if (p != null && p.isPlaying) markAlive() else onError(StreamErrorKind.PROBE_TIMEOUT)
        }
    }

    private fun markAlive() {
        if (_state.value.alive) return
        probeJob?.cancel()
        retries = 0
        triedInChain.clear()
        _state.value.channel?.let { ch ->
            ch.streams.getOrNull(urlIndex)?.let { repository.recordPlayback(it.url, ok = true) }
            repository.clearDead(ch.id)
        }
        _state.update { it.copy(alive = true, status = null, failedAll = false) }
    }

    private fun onError(kind: StreamErrorKind) {
        val ch = _state.value.channel ?: return
        probeJob?.cancel()
        retryJob?.cancel()
        val action = policy.decide(kind, retries, urlIndex, ch.streams.size, isOnline())
        Log.i(TAG, "${ch.name} #$urlIndex: $kind → $action")
        // Çevrimiçiyken bırakılan adres ölü öğrenilir (denetçi 24 sa sonra yeniden dener). Kayıt eylemden SONRA yazılır:
        // yeniden sıralanan liste hemen yayımlanır ve urlIndex eşlemesi yeni adrese göre yapılmalı.
        val abandonedUrl = if (action is FailoverAction.NextUrl || action == FailoverAction.NextChannel) {
            ch.streams.getOrNull(urlIndex)?.url
        } else null
        when (action) {
            FailoverAction.Reload -> player?.let { p ->
                p.seekToDefaultPosition()
                p.prepare()
                p.playWhenReady = true
            }
            is FailoverAction.Retry -> {
                _state.update { it.copy(status = "Yeniden bağlanıyor…", buffering = true) }
                retryJob = main.launch {
                    delay(action.delayMs)
                    retries++
                    player?.let { p -> p.prepare(); p.playWhenReady = true }
                    if (!_state.value.alive) startProbe()
                }
            }
            is FailoverAction.NextUrl -> {
                urlIndex = action.index
                retries = 0
                _state.update { it.copy(status = "Yedek yayına geçiliyor…") }
                startCurrentUrl()
            }
            FailoverAction.WaitForNetwork -> {
                _state.update { it.copy(status = "İnternet bağlantısı bekleniyor", buffering = true) }
                retryJob = main.launch {
                    while (!isOnline()) delay(3_000)
                    _state.update { it.copy(status = "Yeniden bağlanıyor…") }
                    player?.let { p -> p.prepare(); p.playWhenReady = true }
                    if (!_state.value.alive) startProbe()
                }
            }
            FailoverAction.NextChannel -> {
                repository.markDead(ch.id)
                triedInChain += ch.id
                // Tüm listede ara: az önce ölü işaretlenen kanal görünür listeden düşmüş olabilir (konum kaybolmasın);
                // ölüler [repository.dead] ile zaten atlanır.
                val next = ChannelPicker.neighbor(
                    repository.allChannels.value, ch.id, +1, repository.dead.value, System.currentTimeMillis(), skip = triedInChain,
                )
                if (next == null || triedInChain.size >= MAX_AUTO_SKIPS) {
                    player?.stop()
                    _state.update { it.copy(status = "Şu an açılabilen kanal bulunamadı", failedAll = true, buffering = false, alive = false) }
                } else {
                    play(next, userInitiated = false, status = "${ch.name} açılamadı · ${next.name} açılıyor")
                }
            }
        }
        abandonedUrl?.let { repository.recordPlayback(it, ok = false) }
    }

    override val listener: Player.Listener = object : Player.Listener {
        override fun onRenderedFirstFrame() = markAlive()

        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.update { it.copy(buffering = playbackState == Player.STATE_BUFFERING) }
            if (playbackState == Player.STATE_READY) {
                val p = player ?: return
                // Görüntü izi yoksa (radyo benzeri) ya da yüzey yoksa ilk kare beklenmez.
                if (!media.hasSurface || !p.currentTracks.containsType(C.TRACK_TYPE_VIDEO)) markAlive()
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val p = player ?: return
            if (p.playbackState == Player.STATE_READY && !tracks.containsType(C.TRACK_TYPE_VIDEO)) markAlive()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(playing = isPlaying) }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            _state.update { it.copy(playWhenReady = playWhenReady) }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width <= 0 || videoSize.height <= 0) return
            val a = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            if (a.isFinite() && a > 0.2f) _state.update { it.copy(videoAspect = a) }
        }

        override fun onPlayerError(error: PlaybackException) = onError(classify(error))
    }

    private fun classify(e: PlaybackException): StreamErrorKind = when (e.errorCode) {
        PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> StreamErrorKind.BEHIND_LIVE_WINDOW
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_TIMEOUT,
        -> StreamErrorKind.NETWORK
        else -> StreamErrorKind.FATAL
    }

    private fun cancelJobs() {
        probeJob?.cancel(); probeJob = null
        retryJob?.cancel(); retryJob = null
    }

    private fun isOnline(): Boolean = runCatching {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)

    companion object {
        private const val TAG = "BivaydiIptv"
        private const val KEY_MODE = "mode"
        const val PROBE_TIMEOUT_MS = 10_000L
        /** Bir otomatik zincirde en çok bu kadar kanal denenir (sonra "kanal bulunamadı"). */
        private const val MAX_AUTO_SKIPS = 25
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

        private fun originOf(url: String): String? = runCatching {
            val u = java.net.URI(url)
            if (u.scheme == null || u.host == null) null
            else u.scheme + "://" + u.host + (if (u.port > 0) ":${u.port}" else "")
        }.getOrNull()
    }
}
