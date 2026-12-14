package com.bivaydi.premium.feature.media.music

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.bivaydi.premium.feature.media.LocalTransport
import com.bivaydi.premium.feature.media.NowPlaying
import com.bivaydi.premium.feature.media.NowPlayingSource
import com.bivaydi.premium.feature.media.NowPlayingState
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * Yerel oynatıcının uygulama içi yüzü: [MusicService]'e Media3 MediaController ile bağlanır (tembel: Müzik ilk
 * açıldığında ya da ilk komutta), durumu [state] olarak yayar ve `NowPlaying`'e LOCAL kaynak olarak bildirir
 * (bildirim erişimi gerekmez) → Şimdi Çalınıyor kartları, dock/araç çubuğu medya düğmeleri, sesli komut ve
 * otomasyonlar yerel oynatıcıyı yönetir. Tüm çağrılar ana iş parçacığına aktarılır (MediaController kuralı).
 */
object MusicPlayer {
    /** Kuyruğa en çok bu kadar parça (çok büyük kitaplıkta "Tümünü karıştır" için yeterli; IPC hafif kalır). */
    const val MAX_QUEUE = 2000

    private val _state = MutableStateFlow(LocalPlayback())
    val state: StateFlow<LocalPlayback> = _state.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var app: Context? = null
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = ArrayList<(MediaController) -> Unit>()
    private var artFor: String? = null
    private var art: Bitmap? = null
    private var errorsInRow = 0

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    /** Servise bağlan (zaten bağlıysa bir şey yapmaz). Bağlanınca kayıtlı kuyruk duraklatılmış hâlde görünür. */
    fun connect(ctx: Context): Unit = onMain {
        val a = ctx.applicationContext
        app = a
        NowPlaying.attach(a)
        if (future != null) return@onMain
        val token = SessionToken(a, ComponentName(a, MusicService::class.java))
        val f: ListenableFuture<MediaController> = MediaController.Builder(a, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) { onDisconnectedInternal() }
            })
            .buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull()
            if (c == null) { future = null; return@addListener }
            controller = c
            c.addListener(listener)
            NowPlaying.local = transport
            val queued = pending.toList()
            pending.clear()
            queued.forEach { runCatching { it(c) } }
            refresh()
        }, ContextCompat.getMainExecutor(a))
    }

    private fun onDisconnectedInternal() {
        controller?.removeListener(listener)
        controller = null
        future = null
        if (NowPlaying.local === transport) NowPlaying.local = null
        _state.value = LocalPlayback()
        NowPlaying.publishLocal(null)
    }

    private fun withController(ctx: Context?, block: (MediaController) -> Unit) = onMain {
        val c = controller
        if (c != null) { block(c); return@onMain }
        pending += block
        (ctx ?: app)?.let { connect(it) }
    }

    // ------------------------------------------------------------------ komutlar

    /** Listeyi çal: [start] < 0 ve [shuffle] → rastgele parçadan başlar ("Tümünü karıştır"). */
    fun playTracks(ctx: Context, tracks: List<Track>, start: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        val from = if (tracks.size > MAX_QUEUE) (start.coerceAtLeast(0) - MAX_QUEUE / 2).coerceIn(0, tracks.size - MAX_QUEUE) else 0
        val window = tracks.subList(from, minOf(tracks.size, from + MAX_QUEUE))
        val startIdx = if (start < 0) (if (shuffle) Random.nextInt(window.size) else 0) else (start - from).coerceIn(0, window.size - 1)
        val items = window.map { itemOf(it) }
        errorsInRow = 0
        withController(ctx) { c ->
            c.shuffleModeEnabled = shuffle
            c.setMediaItems(items, startIdx, 0L)
            c.prepare()
            c.play()
        }
    }

    fun playNext(ctx: Context, t: Track) = withController(ctx) { c ->
        if (c.mediaItemCount == 0) { c.setMediaItem(itemOf(t)); c.prepare(); c.play() }
        else c.addMediaItem(c.currentMediaItemIndex + 1, itemOf(t))
    }

    fun addToQueue(ctx: Context, t: Track) = withController(ctx) { c ->
        if (c.mediaItemCount == 0) { c.setMediaItem(itemOf(t)); c.prepare(); c.play() } else c.addMediaItem(itemOf(t))
    }

    fun playAt(index: Int) = withController(null) { c ->
        if (index in 0 until c.mediaItemCount) { c.seekToDefaultPosition(index); c.prepare(); c.play() }
    }

    fun removeAt(index: Int) = withController(null) { c -> if (index in 0 until c.mediaItemCount) c.removeMediaItem(index) }

    fun playPause() = withController(null) { c ->
        if (c.isPlaying) c.pause() else resume(c)
    }

    private fun resume(c: MediaController) {
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
        c.play()
    }

    fun play() = withController(null) { resume(it) }
    fun pause() = withController(null) { it.pause() }
    fun next() = withController(null) { it.seekToNext() }
    fun previous() = withController(null) { it.seekToPrevious() }
    fun seekTo(ms: Long) = withController(null) { it.seekTo(ms.coerceAtLeast(0L)) }
    fun toggleShuffle() = withController(null) { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    fun cycleRepeat() = withController(null) { c ->
        c.repeatMode = when (MusicLogic.nextRepeat(repeatOf(c.repeatMode))) {
            RepeatKind.OFF -> Player.REPEAT_MODE_OFF
            RepeatKind.ALL -> Player.REPEAT_MODE_ALL
            RepeatKind.ONE -> Player.REPEAT_MODE_ONE
        }
    }

    private val transport = object : LocalTransport {
        override fun playPause() = MusicPlayer.playPause()
        override fun play() = MusicPlayer.play()
        override fun pause() = MusicPlayer.pause()
        override fun next() = MusicPlayer.next()
        override fun previous() = MusicPlayer.previous()
        override fun seekTo(positionMs: Long) = MusicPlayer.seekTo(positionMs)
    }

    // ------------------------------------------------------------------ durum

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()

        override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) errorsInRow = 0 }

        /** Dosya okunamadı (ör. USB çıkarıldı): sıradakine geç; art arda 3 hatada durur. */
        override fun onPlayerError(error: PlaybackException) {
            val c = controller ?: return
            errorsInRow++
            if (errorsInRow <= 3 && c.hasNextMediaItem()) {
                c.seekToNextMediaItem()
                c.prepare()
                c.play()
            }
        }
    }

    private fun repeatOf(mode: Int): RepeatKind = when (mode) {
        Player.REPEAT_MODE_ONE -> RepeatKind.ONE
        Player.REPEAT_MODE_ALL -> RepeatKind.ALL
        else -> RepeatKind.OFF
    }

    private fun entryOf(index: Int, item: MediaItem): QueueEntry {
        val md = item.mediaMetadata
        return QueueEntry(index, item.mediaId, md.title?.toString().orEmpty(), md.artist?.toString().orEmpty(), md.albumTitle?.toString().orEmpty())
    }

    /** Çalma sırasına göre sıradakiler (karıştırma açıksa karışık sıra; zaman çizelgesinden). */
    private fun upcoming(c: MediaController, limit: Int): List<QueueEntry> {
        val tl = c.currentTimeline
        if (tl.isEmpty) return emptyList()
        val out = ArrayList<QueueEntry>()
        var i = c.currentMediaItemIndex
        while (out.size < limit) {
            i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
            if (i == C.INDEX_UNSET || i >= c.mediaItemCount) break
            out += entryOf(i, c.getMediaItemAt(i))
        }
        return out
    }

    private fun refresh() {
        val c = controller ?: return
        val idx = c.currentMediaItemIndex
        val cur = c.currentMediaItem?.let { entryOf(idx, it) }
        val err = c.playerError?.let { "Bu dosya çalınamadı" }
        val s = LocalPlayback(
            connected = true,
            current = cur,
            playing = c.isPlaying,
            buffering = c.playbackState == Player.STATE_BUFFERING,
            positionMs = c.currentPosition.coerceAtLeast(0L),
            positionAtMs = SystemClock.elapsedRealtime(),
            durationMs = c.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L,
            shuffle = c.shuffleModeEnabled,
            repeat = repeatOf(c.repeatMode),
            upNext = upcoming(c, 60),
            queueSize = c.mediaItemCount,
            error = err,
        )
        _state.value = s
        publish(s)
    }

    private fun publish(s: LocalPlayback) {
        val cur = s.current
        if (cur == null) { NowPlaying.publishLocal(null); return }
        if (artFor != cur.uri) {
            artFor = cur.uri
            art = null
            val a = app
            if (a != null) scope.launch {
                val b = MusicArtwork.local(a, cur.uri, 512)
                if (artFor == cur.uri) { art = b; publish(_state.value) }
            }
        }
        NowPlaying.publishLocal(
            NowPlayingState(
                title = cur.title.ifBlank { "Bilinmeyen parça" },
                artist = cur.artist,
                appLabel = "Müzik",
                art = art,
                playing = s.playing,
                durationMs = s.durationMs,
                positionMs = s.positionMs,
                positionAtMs = s.positionAtMs,
                speed = 1f,
                album = cur.album,
                source = NowPlayingSource.LOCAL,
                packageName = app?.packageName,
            ),
        )
    }

    private fun itemOf(t: Track): MediaItem = MusicService.mediaItemOf(t.uri, t.title, t.artist, t.album, t.trackNo)
}
