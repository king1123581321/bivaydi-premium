package com.bivaydi.premium.feature.media.music

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Yerel müzik çalma servisi (Media3 ExoPlayer + MediaSessionService). Platform medya oturumu açar →
 * direksiyon medya tuşları, sistemin/aracın medya alanı, göstergedeki medya bilgisi ve bildirim bu oturumu görür.
 * Uygulama içi şeritler [MusicPlayer] → `NowPlaying` (LOCAL) üzerinden.
 *
 *  - Gapless: ExoPlayer çalma listesi (MP3 LAME/iTunes, AAC, FLAC boşluk bilgisi).
 *  - Ses odağı: arama/navigasyon anonsunda kısılır/durur; kulaklık/BT çıkınca durur.
 *  - Kaldığı yerden devam: kuyruk + sıra + konum + karıştır/tekrar kaydedilir (duraklatınca, parça değişince, çalarken
 *    15 sn'de bir); servis yeniden kurulunca duraklatılmış hâlde geri yüklenir.
 *  - Ses dengesi YOK (aracın sistem ses ayarlarında var).
 */
@OptIn(UnstableApi::class)
class MusicService : MediaSessionService() {
    private var session: MediaSession? = null
    private val handler = Handler(Looper.getMainLooper())

    private val periodicSave = object : Runnable {
        override fun run() {
            save()
            if (session?.player?.isPlaying == true) handler.postDelayed(this, SAVE_EVERY_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(listener)
        val builder = MediaSession.Builder(this, player)
            .setId(SESSION_ID)
            .setCallback(callback)
        sessionActivity()?.let { builder.setSessionActivity(it) }
        session = builder.build()
        restore(player)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Uygulama son görevlerden kaldırıldı: çalmıyorsa servis kapanır (çalıyorsa müzik sürer). */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) {
            save()
            stopSelf()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(periodicSave)
        save()
        session?.run {
            player.removeListener(listener)
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private val callback = object : MediaSession.Callback {
        /**
         * Denetleyiciden gelen öğelerde yerel adres (localConfiguration) süreçler arası taşınmaz: adres
         * requestMetadata.mediaUri'den (ya da mediaId'den) yeniden kurulur.
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.map { item ->
                val uri = item.requestMetadata.mediaUri ?: item.localConfiguration?.uri ?: Uri.parse(item.mediaId)
                item.buildUpon().setUri(uri).build()
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }
    }

    /** Bu parça için çalma sayısı yazıldı mı (aynı parça duraklat/oynat ile tekrar sayılmaz). */
    private var recordedFor: String? = null

    private fun recordIfPlaying() {
        val p = session?.player ?: return
        val uri = p.currentMediaItem?.mediaId ?: return
        if (!p.isPlaying || uri == recordedFor) return
        recordedFor = uri
        runCatching { MusicHistory.recordPlay(this, uri) }
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            handler.removeCallbacks(periodicSave)
            if (isPlaying) {
                recordIfPlaying()
                handler.postDelayed(periodicSave, SAVE_EVERY_MS)
            } else save()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            recordedFor = null
            recordIfPlaying()
            save()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = save()
        override fun onRepeatModeChanged(repeatMode: Int) = save()
    }

    private fun save() {
        val p = session?.player ?: return
        val n = p.mediaItemCount
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (n == 0) { prefs.edit().remove(KEY_RESUME).apply(); return }
        // Çok uzun kuyrukta yalnız çalan parçanın çevresi (en çok 1000) kaydedilir.
        val cur = p.currentMediaItemIndex.coerceIn(0, n - 1)
        val from = (cur - MusicLogic.RESUME_MAX_ITEMS / 2).coerceAtLeast(0).coerceAtMost((n - MusicLogic.RESUME_MAX_ITEMS).coerceAtLeast(0))
        val to = minOf(n, from + MusicLogic.RESUME_MAX_ITEMS)
        val items = (from until to).map { i ->
            val it = p.getMediaItemAt(i)
            val md = it.mediaMetadata
            MusicLogic.SavedItem(it.mediaId, md.title?.toString().orEmpty(), md.artist?.toString().orEmpty(), md.albumTitle?.toString().orEmpty())
        }
        val repeat = when (p.repeatMode) {
            Player.REPEAT_MODE_ONE -> RepeatKind.ONE
            Player.REPEAT_MODE_ALL -> RepeatKind.ALL
            else -> RepeatKind.OFF
        }
        val r = MusicLogic.Resume(items, cur - from, p.currentPosition.coerceAtLeast(0L), p.shuffleModeEnabled, repeat)
        prefs.edit().putString(KEY_RESUME, MusicLogic.encodeResume(r)).apply()
    }

    private fun restore(player: ExoPlayer) {
        val r = MusicLogic.decodeResume(getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_RESUME, null)) ?: return
        val items = r.items.map { mediaItemOf(it.uri, it.title, it.artist, it.album) }
        player.setMediaItems(items, r.index, r.positionMs)
        player.shuffleModeEnabled = r.shuffle
        player.repeatMode = when (r.repeat) {
            RepeatKind.ONE -> Player.REPEAT_MODE_ONE
            RepeatKind.ALL -> Player.REPEAT_MODE_ALL
            RepeatKind.OFF -> Player.REPEAT_MODE_OFF
        }
        player.playWhenReady = false
        player.prepare()
    }

    /** Bildirime/sistem medya alanına dokununca: bivaydi → Medya → Şimdi Çalınıyor. */
    private fun sessionActivity(): PendingIntent? = runCatching {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        launch.putExtra("tab", "media").putExtra("media_tab", "now").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        PendingIntent.getActivity(this, 7301, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }.getOrNull()

    companion object {
        const val SESSION_ID = "bivaydi-music"
        const val PREFS = "bivaydi_music_player"
        private const val KEY_RESUME = "resume"
        private const val SAVE_EVERY_MS = 15_000L

        /** Kuyruk öğesi: mediaId = içerik adresi; adres requestMetadata'da da taşınır (denetleyici → servis). */
        fun mediaItemOf(uri: String, title: String, artist: String, album: String, trackNo: Int = 0): MediaItem {
            val u = Uri.parse(uri)
            val md = MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .apply { if (trackNo > 0) setTrackNumber(trackNo % 1000) }
                .build()
            return MediaItem.Builder()
                .setMediaId(uri)
                .setUri(u)
                .setMediaMetadata(md)
                .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(u).build())
                .build()
        }
    }
}
