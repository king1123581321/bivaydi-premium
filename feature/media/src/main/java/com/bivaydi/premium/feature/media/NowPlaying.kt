package com.bivaydi.premium.feature.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NowPlayingState(
    val title: String,
    val artist: String,
    val appLabel: String?,
    val art: Bitmap?,
    val playing: Boolean,
    val durationMs: Long,
    val positionMs: Long,
    val positionAtMs: Long,
    val speed: Float,
)

/**
 * Herhangi bir uygulamanın (YT Music, Spotify, radyo, BYD müzik…) aktif medya oturumu.
 * Bildirim erişimi verildiğinde [NowPlayingListenerService] üzerinden doldurulur.
 */
object NowPlaying {
    private val _state = MutableStateFlow<NowPlayingState?>(null)
    val state: StateFlow<NowPlayingState?> = _state.asStateFlow()

    @Volatile internal var controller: MediaController? = null

    fun hasAccess(ctx: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    fun openAccessSettings(ctx: Context) {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun playPause() {
        val c = controller ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
    }
    fun next() { controller?.transportControls?.skipToNext() }
    fun previous() { controller?.transportControls?.skipToPrevious() }

    internal fun publish(ctx: Context, c: MediaController?) {
        if (c == null) { _state.value = null; return }
        val md = c.metadata
        val ps = c.playbackState
        val label = runCatching {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(c.packageName, 0)).toString()
        }.getOrNull()
        _state.value = NowPlayingState(
            title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "",
            artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "",
            appLabel = label,
            art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
            playing = ps?.state == PlaybackState.STATE_PLAYING,
            durationMs = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            positionMs = ps?.position ?: 0L,
            positionAtMs = ps?.lastPositionUpdateTime ?: 0L,
            speed = ps?.playbackSpeed ?: 1f,
        )
    }
}

/** Bildirim dinleyicisi: medya oturumlarını izler (bildirim içeriğini saklamaz/okumaz). */
class NowPlayingListenerService : NotificationListenerService() {
    private var msm: MediaSessionManager? = null
    private var current: MediaController? = null

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = NowPlaying.publish(this@NowPlayingListenerService, current)
        override fun onPlaybackStateChanged(state: PlaybackState?) = NowPlaying.publish(this@NowPlayingListenerService, current)
        override fun onSessionDestroyed() = pick(msm?.getActiveSessions(component()))
    }
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { pick(it) }

    private fun component() = ComponentName(this, NowPlayingListenerService::class.java)

    private fun pick(list: List<MediaController>?) {
        val next = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list?.firstOrNull()
        if (next?.sessionToken != current?.sessionToken) {
            runCatching { current?.unregisterCallback(callback) }
            current = next
            runCatching { next?.registerCallback(callback) }
        }
        NowPlaying.controller = current
        NowPlaying.publish(this, current)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        runCatching {
            val m = getSystemService(MediaSessionManager::class.java)
            msm = m
            m.addOnActiveSessionsChangedListener(sessionsListener, component())
            pick(m.getActiveSessions(component()))
        }
    }

    override fun onListenerDisconnected() {
        runCatching { msm?.removeOnActiveSessionsChangedListener(sessionsListener) }
        runCatching { current?.unregisterCallback(callback) }
        current = null
        NowPlaying.controller = null
        NowPlaying.publish(this, null)
        super.onListenerDisconnected()
    }
}

/** "Şimdi Çalınıyor" kartı: kapak, başlık, ilerleme, önceki / oynat / sonraki. */
@Composable
fun NowPlayingCard(modifier: Modifier = Modifier, onOpenMedia: (() -> Unit)? = null) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val np by NowPlaying.state.collectAsState()
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(np?.playing) {
        while (np?.playing == true) { now = android.os.SystemClock.elapsedRealtime(); delay(500) }
    }
    Row(
        modifier.appleMaterial(p, 36.dp).then(if (onOpenMedia != null) Modifier.clickable(onClick = onOpenMedia) else Modifier).padding(22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        val s = np
        Box(
            Modifier.fillMaxHeight().aspectRatio(1f).clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(p.pink, p.indigo, p.blue))),
            contentAlignment = Alignment.Center,
        ) {
            val art = s?.art
            if (art != null) Image(art.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
            else Icon(Icons.Rounded.MusicNote, null, tint = Color.White, modifier = Modifier.size(44.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text((s?.appLabel ?: "ŞİMDİ ÇALINIYOR").uppercase(), style = eyebrow(12.sp, p.secondaryLabel), maxLines = 1)
            when {
                s != null && s.title.isNotBlank() -> {
                    Text(s.title, style = textStyle(24.sp, FontWeight.SemiBold, p.label), maxLines = 1)
                    Text(s.artist, style = textStyle(17.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
                    if (s.durationMs > 0) {
                        val pos = if (s.playing) s.positionMs + ((now - s.positionAtMs) * s.speed).toLong() else s.positionMs
                        val f = (pos.toFloat() / s.durationMs).coerceIn(0f, 1f)
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.fill)) {
                            Box(Modifier.fillMaxWidth(f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.label))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.SkipPrevious, "Önceki", tint = p.label, modifier = Modifier.size(40.dp).clickable { NowPlaying.previous() })
                        Icon(
                            if (s.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Oynat/Duraklat", tint = p.label,
                            modifier = Modifier.size(48.dp).clickable { NowPlaying.playPause() },
                        )
                        Icon(Icons.Rounded.SkipNext, "Sonraki", tint = p.label, modifier = Modifier.size(40.dp).clickable { NowPlaying.next() })
                    }
                }
                !NowPlaying.hasAccess(ctx) -> {
                    Text("Çalan müziği göster", style = textStyle(22.sp, FontWeight.SemiBold, p.label))
                    Text("Müziği buradan yönetmek için bildirim erişimi verin.", style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    PillButton("Erişim ver", { NowPlaying.openAccessSettings(ctx) }, primary = true)
                }
                else -> {
                    Text("Çalan bir şey yok", style = textStyle(22.sp, FontWeight.SemiBold, p.label))
                    Text("Müzik başlatınca burada görünür", style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel))
                }
            }
        }
    }
}
