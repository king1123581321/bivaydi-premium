package com.bivaydi.premium.feature.media.music

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.Motion
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.Radius
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.Space
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.TypeScale
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.feature.media.FullAccessLink
import com.bivaydi.premium.feature.media.NowPlaying
import com.bivaydi.premium.feature.media.NowPlayingState
import com.bivaydi.premium.feature.media.PlaybackClock

private enum class NpPane(val label: String) { COVER("Kapak"), LYRICS("Sözler"), QUEUE("Sıradaki") }

/**
 * Birleşik "Şimdi Çalınıyor": yerel, Spotify, YT Music ya da başka bir uygulama — hangisi çalıyorsa aynı ekran.
 * Zemin kapaktan türeyen iki duraklı degrade; solda kapak / sözler / sıradaki, sağda bilgi + ilerleme + kontroller
 * (Karıştır 64 · Önceki 72 · Oynat 96 · Sonraki 72 · Tekrar 64). Karıştır/tekrar/sözler/kuyruk düzenleme yerel
 * parçada; diğer kaynaklarda "Uygulamada aç". Sürüşte sözler 3 satır, kuyruk 5 öğe, geçişler zıplamasız.
 */
@Composable
fun UnifiedNowPlaying(driving: Boolean, onOpenLibrary: () -> Unit, onOpenYtWeb: (String) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { MusicPlayer.connect(ctx) }
    val npRaw by NowPlaying.state.collectAsState()
    val local by MusicPlayer.state.collectAsState()
    val s = npRaw?.takeIf { it.title.isNotBlank() }
    val kind = sourceOf(s)
    var pane by rememberSaveable { mutableStateOf(NpPane.COVER) }

    val base = remember(s?.art) { s?.art?.let { MusicArtwork.dominant(it) } }
    val (topArgb, bottomArgb) = remember(base, p.dark) {
        if (base == null) (if (p.dark) 0xFF15171C.toInt() to 0xFF0A0B0E.toInt() else 0xFFF2F2F7.toInt() to 0xFFFFFFFF.toInt())
        else MusicLogic.backgroundTones(base, p.dark)
    }
    val top by animateColorAsState(Color(topArgb), tween(Motion.LongMs), label = "npTop")
    val bottom by animateColorAsState(Color(bottomArgb), tween(Motion.LongMs), label = "npBottom")

    BoxWithConstraints(modifier.background(Brush.verticalGradient(listOf(top, bottom)))) {
        if (s == null) {
            IdleNowPlaying(onOpenLibrary, onOpenYtWeb, Modifier.fillMaxSize())
            return@BoxWithConstraints
        }
        val wide = maxWidth > maxHeight
        val left: @Composable (Modifier) -> Unit = { m ->
            Crossfade(pane, m, animationSpec = tween(if (driving) Motion.ShortMs else Motion.MediumMs), label = "npPane") { which ->
                when (which) {
                    NpPane.COVER -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ArtBox(s.art, s.album.ifBlank { s.title }, Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true), Radius.Sheet)
                    }
                    NpPane.LYRICS -> LyricsPane(s, local, kind, driving, Modifier.fillMaxSize())
                    NpPane.QUEUE -> QueuePane(local, kind, driving, Modifier.fillMaxSize())
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize().padding(Space.S5), horizontalArrangement = Arrangement.spacedBy(Space.S5), verticalAlignment = Alignment.CenterVertically) {
                left(Modifier.weight(0.46f).fillMaxHeight())
                InfoAndControls(s, local, kind, driving, pane, { pane = it }, Modifier.weight(0.54f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize().padding(Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
                left(Modifier.fillMaxWidth().weight(1f))
                InfoAndControls(s, local, kind, driving, pane, { pane = it }, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun InfoAndControls(
    s: NowPlayingState,
    local: LocalPlayback,
    kind: MusicSourceKind,
    driving: Boolean,
    pane: NpPane,
    onPane: (NpPane) -> Unit,
    modifier: Modifier,
) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val isLocal = kind == MusicSourceKind.LOCAL
    val now = rememberTicker(s.playing)
    val pos = PlaybackClock.positionAt(s.positionMs, s.positionAtMs, s.playing, s.speed, s.durationMs, now)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.S3, Alignment.CenterVertically)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
            SourceBadge(kind, s.appLabel)
            Box(Modifier.weight(1f))
            when (kind) {
                MusicSourceKind.SPOTIFY -> PillButton("Spotify'da aç", { SpotifyApp.open(ctx) }, modifier = Modifier.height(TouchTarget))
                MusicSourceKind.YT_MUSIC -> PillButton("YT Music'te aç", { YtMusic.open(ctx) }, modifier = Modifier.height(TouchTarget))
                else -> Unit
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Space.Half)) {
            Text(s.title, style = TypeScale.largeTitle(p.label), maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = listOf(s.artist, s.album).filter { it.isNotBlank() }.distinct().joinToString(" · ")
            if (sub.isNotBlank()) Text(sub, style = textStyle(TypeScale.Title, FontWeight.Medium, p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (isLocal && local.error != null) Text(local.error, style = TypeScale.footnote(p.orange), maxLines = 1)
        }
        if (s.durationMs > 0) SeekBar(pos, s.durationMs, enabled = NowPlaying.canSeek) { NowPlaying.seekTo(it) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            if (isLocal) {
                RoundIconButton(Icons.Rounded.Shuffle, if (local.shuffle) "Karıştır: açık" else "Karıştır: kapalı", { MusicPlayer.toggleShuffle() },
                    size = MusicTokens.ToggleLarge, tint = if (local.shuffle) p.blue else null)
            } else Box(Modifier.size(MusicTokens.ToggleLarge))
            RoundIconButton(Icons.Rounded.SkipPrevious, "Önceki", { NowPlaying.previous() }, size = MusicTokens.SkipLarge)
            RoundIconButton(
                if (s.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (s.playing) "Duraklat" else "Oynat",
                { NowPlaying.playPause() }, size = MusicTokens.PlayLarge, filled = true,
            )
            RoundIconButton(Icons.Rounded.SkipNext, "Sonraki", { NowPlaying.next() }, size = MusicTokens.SkipLarge)
            if (isLocal) {
                val label = when (local.repeat) { RepeatKind.OFF -> "Tekrar: kapalı"; RepeatKind.ALL -> "Tekrar: tümü"; RepeatKind.ONE -> "Tekrar: bu parça" }
                RoundIconButton(if (local.repeat == RepeatKind.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, label, { MusicPlayer.cycleRepeat() },
                    size = MusicTokens.ToggleLarge, tint = if (local.repeat != RepeatKind.OFF) p.blue else null)
            } else Box(Modifier.size(MusicTokens.ToggleLarge))
        }
        CupertinoSegmented(NpPane.entries.map { it.label }, pane.ordinal, { onPane(NpPane.entries[it]) }, Modifier.align(Alignment.CenterHorizontally), large = true)
        if (!NowPlaying.hasAccess(ctx) && !isLocal) FullAccessLink(Modifier.align(Alignment.CenterHorizontally))
    }
}

/** Sürüklenebilir ilerleme çubuğu (dokunma alanı 48dp, çizgi 6dp) + geçen / kalan süre. */
@Composable
private fun SeekBar(posMs: Long, durationMs: Long, enabled: Boolean, onSeek: (Long) -> Unit) {
    val p = LocalApplePalette.current
    var widthPx by remember { mutableFloatStateOf(1f) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val f = drag ?: (posMs.toFloat() / durationMs).coerceIn(0f, 1f)
    Column {
        Box(
            Modifier.fillMaxWidth().height(48.dp).onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .then(
                    if (!enabled) Modifier else Modifier
                        .pointerInput(durationMs) {
                            detectTapGestures { o -> onSeek(((o.x / widthPx).coerceIn(0f, 1f) * durationMs).toLong()) }
                        }
                        .pointerInput(durationMs) {
                            detectHorizontalDragGestures(
                                onDragStart = { o -> drag = (o.x / widthPx).coerceIn(0f, 1f) },
                                onDragEnd = { drag?.let { onSeek((it * durationMs).toLong()) }; drag = null },
                                onDragCancel = { drag = null },
                            ) { change, amount ->
                                change.consume()
                                drag = ((drag ?: 0f) + amount / widthPx).coerceIn(0f, 1f)
                            }
                        },
                ),
            contentAlignment = Alignment.CenterStart,
        ) {
            val h = if (drag != null) 10.dp else 6.dp
            Box(Modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(h / 2)).background(p.label.copy(alpha = 0.18f))) {
                Box(Modifier.fillMaxWidth(f).height(h).background(p.label.copy(alpha = 0.92f)))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            val shown = (f * durationMs).toLong()
            Text(MusicLogic.clock(shown), style = TypeScale.footnote(p.secondaryLabel), maxLines = 1)
            Box(Modifier.weight(1f))
            Text("−" + MusicLogic.clock(durationMs - shown), style = TypeScale.footnote(p.secondaryLabel), maxLines = 1)
        }
    }
}

/** Senkron sözler (.lrc): etkin satır büyük ve parlak, dokununca o ana atlar. Sürüşte yalnız 3 satır. */
@Composable
private fun LyricsPane(s: NowPlayingState, local: LocalPlayback, kind: MusicSourceKind, driving: Boolean, modifier: Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val uri = local.current?.uri.takeIf { kind == MusicSourceKind.LOCAL }
    if (uri == null) {
        EmptyState(
            Icons.Rounded.LibraryMusic, p.indigo, "Sözler uygulamada",
            "Bu kaynağın sözleri kendi uygulamasında. Yerel parçalarda aynı adlı .lrc dosyası varsa sözler burada akar.",
            modifier,
        )
        return
    }
    var result by remember(uri) { mutableStateOf<MusicLyrics.Result?>(null) }
    LaunchedEffect(uri) { result = MusicLyrics.load(ctx, uri) }
    when (val r = result) {
        null -> Box(modifier)
        is MusicLyrics.Result.Missing -> EmptyState(
            Icons.Rounded.LibraryMusic, p.indigo, "Söz bulunamadı",
            if (r.needsAccess) "Şarkıyla aynı klasörde aynı adlı .lrc dosyası okunabilmesi için \"Tüm dosyalara erişim\" gerekir."
            else "Şarkıyla aynı klasöre aynı adlı .lrc dosyası koyun (ör. Parça.mp3 → Parça.lrc).",
            modifier,
        ) {
            if (r.needsAccess && Build.VERSION.SDK_INT >= 30) {
                PillButton("Erişim ver", {
                    runCatching {
                        ctx.startActivity(
                            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + ctx.packageName))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }, primary = true, modifier = Modifier.height(TouchTarget))
            }
        }
        is MusicLyrics.Result.Found -> {
            val now = rememberTicker(s.playing)
            val pos = PlaybackClock.positionAt(s.positionMs, s.positionAtMs, s.playing, s.speed, s.durationMs, now)
            val active = MusicLogic.activeLine(r.lines, pos)
            if (driving) {
                Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.S2, Alignment.CenterVertically)) {
                    for (i in (active - 1)..(active + 1)) {
                        val line = r.lines.getOrNull(i) ?: continue
                        Text(
                            line.text,
                            style = textStyle(if (i == active) 34.sp else 22.sp, FontWeight.SemiBold, if (i == active) p.label else p.label.copy(alpha = 0.4f)),
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                val list = rememberLazyListState()
                LaunchedEffect(active) { if (active >= 0) list.animateScrollToItem((active - 2).coerceAtLeast(0)) }
                LazyColumn(modifier, state = list, verticalArrangement = Arrangement.spacedBy(Space.S2)) {
                    itemsIndexed(r.lines) { i, line ->
                        Text(
                            line.text,
                            style = textStyle(if (i == active) 30.sp else 24.sp, FontWeight.SemiBold, if (i == active) p.label else p.label.copy(alpha = if (i < active) 0.32f else 0.5f)),
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.Small))
                                .pointerInput(line.timeMs) { detectTapGestures { MusicPlayer.seekTo(line.timeMs) } }
                                .padding(vertical = Space.Half),
                        )
                    }
                }
            }
        }
    }
}

/** Sıradaki: yerel kuyruk (karıştırma sırasıyla) ya da uygulamanın yayınladığı oturum kuyruğu. */
@Composable
private fun QueuePane(local: LocalPlayback, kind: MusicSourceKind, driving: Boolean, modifier: Modifier) {
    val p = LocalApplePalette.current
    if (kind == MusicSourceKind.LOCAL) {
        val items = local.upNext.take(if (driving) 5 else 60)
        Column(modifier) {
            Text(
                if (local.upNext.isEmpty()) "Sırada parça yok" else "Sıradaki · ${local.queueSize} parçalık kuyruk",
                style = TypeScale.headline(p.secondaryLabel), modifier = Modifier.padding(bottom = Space.S1),
            )
            LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(items, key = { _, e -> "${e.index}:${e.uri}" }) { _, e ->
                    val remove: (@Composable () -> Unit)? = if (driving) null else {
                        { RoundIconButton(Icons.Rounded.Close, "Kuyruktan çıkar", { MusicPlayer.removeAt(e.index) }, size = 56.dp) }
                    }
                    ListRow(
                        e.title, e.artist, { MusicPlayer.playAt(e.index) },
                        leading = { LocalArt(e.uri, e.album, Modifier.size(MusicTokens.RowArt)) },
                        trailing = remove,
                    )
                }
            }
        }
        return
    }
    val queue = remember(local) { NowPlaying.sessionQueue() }
    if (queue.isEmpty()) {
        EmptyState(Icons.Rounded.LibraryMusic, p.indigo, "Sıradakiler uygulamada", "Bu uygulama sırasını paylaşmıyor; kuyruğu kendi ekranından yönetin.", modifier)
        return
    }
    LazyColumn(modifier) {
        itemsIndexed(queue.take(if (driving) 5 else 60)) { _, q ->
            val d = q.description
            ListRow(
                d.title?.toString().orEmpty(), d.subtitle?.toString().orEmpty(), { NowPlaying.skipToQueueItem(q.queueId) },
                leading = { ArtBox(d.iconBitmap, d.title?.toString().orEmpty(), Modifier.size(MusicTokens.RowArt)) },
            )
        }
    }
}

/** Çalan yok: kaynak kısayolları. */
@Composable
private fun IdleNowPlaying(onOpenLibrary: () -> Unit, onOpenYtWeb: (String) -> Unit, modifier: Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        EmptyState(
            Icons.Rounded.LibraryMusic, p.blue, "Çalan bir şey yok",
            "Kitaplığınızdan, Spotify'dan ya da YouTube Music'ten başlatın; hangisi çalarsa burada aynı ekranda görünür.",
        ) {
            PillButton("Kitaplık", onOpenLibrary, primary = true, modifier = Modifier.height(TouchTarget))
            PillButton("Spotify", { SpotifyApp.open(ctx) }, modifier = Modifier.height(TouchTarget))
            PillButton("YT Music", { if (!YtMusic.open(ctx)) onOpenYtWeb(YtMusic.HOME_URL) }, modifier = Modifier.height(TouchTarget))
        }
        if (!NowPlaying.hasAccess(ctx)) {
            Text(
                "Spotify ve diğer uygulamaların tam kontrolü için bildirim erişimi isteğe bağlıdır.",
                style = TypeScale.footnote(p.secondaryLabel), textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 640.dp),
            )
            FullAccessLink()
        }
    }
}
