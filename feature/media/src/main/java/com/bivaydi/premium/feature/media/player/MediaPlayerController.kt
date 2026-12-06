package com.bivaydi.premium.feature.media.player

import android.content.Context
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Çalan içeriğin türü: canlı (IPTV) ya da isteğe bağlı (Film & Dizi). Mini oynatıcının "Büyüt" hedefi buna göre seçilir. */
enum class PlaybackKind { LIVE, VOD }

/** Mini oynatıcı ve "şimdi çalıyor" için başlık bilgisi (oynatıcının o anki sahibi verir). */
data class NowPlayingMeta(
    val title: String,
    val subtitle: String? = null,
    val kind: PlaybackKind,
    val artworkUrl: String? = null,
)

/** Oynatıcının genel durumu (sahibinden bağımsız). */
data class PlayerState(
    val playing: Boolean = false,
    val playWhenReady: Boolean = false,
    val buffering: Boolean = false,
    val ended: Boolean = false,
    val videoAspect: Float = 16f / 9f,
    val speed: Float = 1f,
)

/** Ses / altyazı / kalite menüsündeki tek seçenek. [groupIndex]/[trackIndex] seçim anında güncel izlerden çözülür. */
data class TrackOption(
    val id: String,
    val label: String,
    val selected: Boolean,
    val groupIndex: Int,
    val trackIndex: Int,
    val language: String? = null,
)

/** Oynatılan akışın seçilebilir izleri (Tracks API). */
data class TrackMenu(
    val audio: List<TrackOption> = emptyList(),
    val text: List<TrackOption> = emptyList(),
    /** Altyazı kapalı (hiçbir metin izi seçili değil). */
    val textOff: Boolean = true,
    /** Kalite seçenekleri (yükseklik başına bir iz, yüksekten düşüğe). */
    val video: List<TrackOption> = emptyList(),
    /** Kalite "Otomatik" (uyarlanabilir; elle seçim yok). */
    val videoAuto: Boolean = true,
)

/**
 * Oynatıcıyı kullanan taraf (IPTV ya da Film & Dizi). Oynatıcı aynı anda tek sahibe aittir; yeni sahip [MediaPlayerController.acquire]
 * çağırınca eskisine [onPreempted] bildirilir (o an oynatıcı hâlâ eski içerikte: konum kaydedilebilir).
 */
interface PlaybackClient {
    /** Bu sahibin olay dinleyicisi; yalnız sahipken oynatıcıya bağlıdır. */
    val listener: Player.Listener

    /** Başka bir sahip oynatıcıyı aldı: kendi oturum durumunu kapatır (oynatıcıyı bırakmaz). */
    fun onPreempted()

    /** Mini oynatıcıdan "Kapat": sahip kendi kapanışını yapar ve [MediaPlayerController.release] çağırır. */
    fun onStopRequested()
}

/**
 * Uygulama ölçeğinde TEK Media3 ExoPlayer: Canlı TV ve Film & Dizi aynı örneği paylaşır. Tam / Orta / Mini kaplar yalnız görüntü
 * yüzeyini ([attachSurface]) değiştirir; akış yeniden yüklenmez. Oynatıcı ilk sahibinde oluşturulur, sahibi bırakınca (Kapat)
 * serbest bırakılır (çözücü belleği boşalır).
 *
 * Biçimler: HLS (media3-exoplayer-hls), MP4/MOV, MKV/WebM (Matroska), TS — varsayılan ayıklayıcılar. DASH bilinçli olarak yok (APK boyutu).
 * Altyazı ipuçları ([cues]) Compose'da çizilir (media3-ui yok).
 *
 * Tüm çağrılar ana iş parçacığından yapılmalıdır (ExoPlayer kuralı).
 */
@OptIn(UnstableApi::class)
class MediaPlayerController(context: Context) {
    private val app = context.applicationContext

    private var player: ExoPlayer? = null
    private var surface: TextureView? = null
    private var owner: PlaybackClient? = null
    private var ownerListener: Player.Listener? = null

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _meta = MutableStateFlow<NowPlayingMeta?>(null)
    /** Oturum açıkken (bir sahip oynatıyorken) dolu; mini oynatıcı buna göre görünür. */
    val nowPlaying: StateFlow<NowPlayingMeta?> = _meta.asStateFlow()

    private val _cues = MutableStateFlow<List<String>>(emptyList())
    /** O an gösterilecek altyazı satırları (metin ipuçları; resim altyazıları desteklenmez). */
    val cues: StateFlow<List<String>> = _cues.asStateFlow()

    private val _tracks = MutableStateFlow(TrackMenu())
    val tracks: StateFlow<TrackMenu> = _tracks.asStateFlow()

    val hasSurface: Boolean get() = surface != null

    fun isOwner(client: PlaybackClient): Boolean = owner === client

    /** Sahibin oynatıcısı (sahip değilse ya da oynatıcı yoksa null). */
    fun playerFor(client: PlaybackClient): ExoPlayer? = if (owner === client) player else null

    /**
     * Oynatıcıyı [client]'a verir (gerekirse oluşturur). Sahip değişirse eski sahip bilgilendirilir, oynatıcı durdurulur ve
     * oturum ayarları (hız, iz seçimleri) sıfırlanır.
     */
    fun acquire(client: PlaybackClient): ExoPlayer {
        val prev = owner
        if (prev !== client) {
            if (prev != null) {
                runCatching { prev.onPreempted() }
                ownerListener?.let { l -> player?.removeListener(l) }
                ownerListener = null
                player?.let { p ->
                    p.stop()
                    p.clearMediaItems()
                    resetSession(p)
                }
            }
            owner = client
            _meta.value = null
            _cues.value = emptyList()
        }
        val p = ensurePlayer()
        if (ownerListener !== client.listener) {
            ownerListener?.let { p.removeListener(it) }
            p.addListener(client.listener)
            ownerListener = client.listener
        }
        return p
    }

    fun setMeta(client: PlaybackClient, meta: NowPlayingMeta?) {
        if (owner === client) _meta.value = meta
    }

    /** Sahip oturumu kapatır: oynatıcı serbest bırakılır, mini oynatıcı kaybolur. Sahip değilse bir şey yapmaz. */
    fun release(client: PlaybackClient) {
        if (owner !== client) return
        player?.let { p ->
            ownerListener?.let { p.removeListener(it) }
            surface?.let { p.clearVideoTextureView(it) }
            p.release()
        }
        player = null
        owner = null
        ownerListener = null
        _meta.value = null
        _cues.value = emptyList()
        _tracks.value = TrackMenu()
        _state.value = PlayerState()
    }

    /** Mini oynatıcının "Kapat"ı: hangi içerik çalıyorsa sahibine kapatmasını söyler. */
    fun stopAll() {
        owner?.let { runCatching { it.onStopRequested() } }
    }

    // ---- görüntü yüzeyi ----

    /** Görünür kap kendi TextureView'ini bağlar; son bağlayan kazanır. Akış yeniden yüklenmez (yalnız çıkış yüzeyi değişir). */
    fun attachSurface(view: TextureView) {
        if (surface === view) return
        surface = view
        player?.setVideoTextureView(view)
    }

    /** Yalnız hâlâ etkin yüzeyse çözer (kap değişiminde yeni kap önce bağlanmış olabilir). */
    fun detachSurface(view: TextureView) {
        if (surface !== view) return
        player?.clearVideoTextureView(view)
        surface = null
    }

    // ---- konum / hız ----

    fun positionMs(): Long = player?.currentPosition?.coerceAtLeast(0L) ?: 0L

    fun durationMs(): Long = player?.duration?.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L

    fun bufferedMs(): Long = player?.bufferedPosition?.coerceAtLeast(0L) ?: 0L

    fun setSpeed(client: PlaybackClient, speed: Float) {
        playerFor(client)?.setPlaybackSpeed(speed.coerceIn(0.25f, 4f))
    }

    // ---- iz seçimi (ses / altyazı / kalite) ----

    fun selectTrack(client: PlaybackClient, type: Int, option: TrackOption) {
        val p = playerFor(client) ?: return
        val g = p.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        if (g.type != type || option.trackIndex !in 0 until g.length) return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, option.trackIndex))
            .build()
    }

    fun disableText(client: PlaybackClient) {
        val p = playerFor(client) ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }

    fun autoQuality(client: PlaybackClient) {
        val p = playerFor(client) ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
    }

    /** Oturum başında dil tercihleri: [audioLang] tercih edilen ses dili; [textLang] null ise altyazı kapalı. */
    fun applyLanguagePrefs(client: PlaybackClient, audioLang: String?, textLang: String?) {
        val p = playerFor(client) ?: return
        val b = p.trackSelectionParameters.buildUpon().clearOverrides()
        if (audioLang != null) b.setPreferredAudioLanguage(audioLang)
        if (textLang == null) {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setPreferredTextLanguage(textLang)
        }
        p.trackSelectionParameters = b.build()
    }

    // ---- iç ----

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 50_000,
                /* bufferForPlaybackMs = */ 2_500,
                /* bufferForPlaybackAfterRebufferMs = */ 5_000,
            )
            .build()
        val p = ExoPlayer.Builder(app)
            .setLoadControl(loadControl)
            .setTrackSelector(DefaultTrackSelector(app)) // uyarlanabilir (ABR) varsayılan
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        p.addListener(internalListener)
        surface?.let { p.setVideoTextureView(it) }
        player = p
        return p
    }

    private fun resetSession(p: ExoPlayer) {
        p.setPlaybackSpeed(1f)
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setPreferredTextLanguage(null)
            .build()
        _tracks.value = TrackMenu()
        _state.update { PlayerState() }
    }

    private fun rebuildMenu() {
        val p = player ?: return
        _tracks.value = buildMenu(p.currentTracks, p.trackSelectionParameters)
    }

    private val internalListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(playing = isPlaying) }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            _state.update { it.copy(playWhenReady = playWhenReady) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.update {
                it.copy(buffering = playbackState == Player.STATE_BUFFERING, ended = playbackState == Player.STATE_ENDED)
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width <= 0 || videoSize.height <= 0) return
            val a = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            if (a.isFinite() && a > 0.2f) _state.update { it.copy(videoAspect = a) }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            _state.update { it.copy(speed = playbackParameters.speed) }
        }

        override fun onTracksChanged(tracks: Tracks) = rebuildMenu()

        override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) = rebuildMenu()

        override fun onCues(cueGroup: CueGroup) {
            _cues.value = cueGroup.cues.mapNotNull { c -> c.text?.toString()?.trim()?.takeIf { it.isNotEmpty() } }
        }
    }

    private fun buildMenu(tracks: Tracks, params: TrackSelectionParameters): TrackMenu {
        val audio = ArrayList<TrackOption>()
        val text = ArrayList<TrackOption>()
        val videoByHeight = LinkedHashMap<Int, Pair<TrackOption, Int>>()
        var anyTextSelected = false
        var audioOrdinal = 0
        tracks.groups.forEachIndexed { gi, g ->
            for (ti in 0 until g.length) {
                if (!g.isTrackSupported(ti)) continue
                val f = g.getTrackFormat(ti)
                val sel = g.isTrackSelected(ti)
                when (g.type) {
                    C.TRACK_TYPE_AUDIO -> {
                        audio += TrackOption(
                            "a$gi.$ti",
                            TrackLabels.audio(
                                language = f.language, label = f.label, channels = f.channelCount,
                                dub = f.roleFlags and C.ROLE_FLAG_DUB != 0, ordinal = audioOrdinal,
                                main = f.roleFlags and C.ROLE_FLAG_MAIN != 0,
                            ),
                            sel, gi, ti, f.language,
                        )
                        audioOrdinal++
                    }
                    C.TRACK_TYPE_TEXT -> {
                        if (sel) anyTextSelected = true
                        text += TrackOption(
                            "t$gi.$ti",
                            TrackLabels.text(f.language, f.label, forced = f.selectionFlags and C.SELECTION_FLAG_FORCED != 0),
                            sel, gi, ti, f.language,
                        )
                    }
                    C.TRACK_TYPE_VIDEO -> if (f.height > 0) {
                        val prev = videoByHeight[f.height]
                        if (prev == null || f.bitrate > prev.second) {
                            videoByHeight[f.height] = TrackOption("v$gi.$ti", TrackLabels.quality(f.height), sel, gi, ti) to f.bitrate
                        }
                    }
                }
            }
        }
        val videoOverride = params.overrides.values.any { it.type == C.TRACK_TYPE_VIDEO }
        val video = videoByHeight.entries.sortedByDescending { it.key }.map { it.value.first }
            .map { if (!videoOverride) it.copy(selected = false) else it }
        return TrackMenu(
            audio = TrackLabels.disambiguate(audio),
            text = TrackLabels.disambiguate(text),
            textOff = !anyTextSelected,
            video = if (video.size > 1) video else emptyList(),
            videoAuto = !videoOverride,
        )
    }
}
