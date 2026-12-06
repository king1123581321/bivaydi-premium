package com.bivaydi.premium.feature.media.vod

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.CupertinoSlider
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.media.iptv.GlassIconButton
import com.bivaydi.premium.feature.media.iptv.IptvGlass
import com.bivaydi.premium.feature.media.iptv.SoftSpinner
import com.bivaydi.premium.feature.media.iptv.VideoLockedCard
import com.bivaydi.premium.feature.media.iptv.iptvVideoAllowed
import com.bivaydi.premium.feature.media.iptv.iptvGlass
import com.bivaydi.premium.feature.media.player.PlayerVideoSurface
import com.bivaydi.premium.feature.media.player.SubtitleOverlay
import com.bivaydi.premium.feature.media.player.SubtitleSize
import com.bivaydi.premium.feature.media.player.TrackLabels
import kotlinx.coroutines.delay

private enum class Panel(val title: String) {
    SPEED("Oynatma hızı"), AUDIO("Ses"), SUBS("Altyazı"), QUALITY("Kalite"), SOURCE("Kaynak"), INTRO("Giriş işareti"),
}

/**
 * Sinematik VOD oynatıcı (tam ekran, dock'un da üstünde). Dokununca denetimler belirir, 3,5 sn sonra kaybolur. ±10 sn, hız,
 * ses izi, altyazı (gömülü + harici; boyut K/O/B, zemin açık/kapalı), kalite, kaynak; giriş atla; sonraki bölüm geri sayımı.
 * Sürüşte görüntü yerine cam kart (ses sürer) — koşul [com.bivaydi.premium.core.vehicle.DrivingSafetyPolicy].
 *
 * @param onMini tam ekrandan çık, oynatma mini oynatıcıda sürer
 */
@Composable
fun VodPlayerScreen(
    controller: VodController,
    vehicle: VehicleState,
    onMini: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val media = controller.media
    val session by controller.session.collectAsStateWithLifecycle()
    val st by media.state.collectAsStateWithLifecycle()
    val prog by controller.progress.collectAsStateWithLifecycle()
    val prefs by controller.prefs.collectAsStateWithLifecycle()
    val allowed = iptvVideoAllowed(vehicle)
    val s = session
    BackHandler { onMini() }

    var controlsVisible by remember { mutableStateOf(true) }
    var touch by remember { mutableIntStateOf(0) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    LaunchedEffect(controlsVisible, touch, panel, st.playing) {
        if (controlsVisible && panel == null && st.playing) { delay(3_500); controlsVisible = false }
    }
    fun poke() { controlsVisible = true; touch++ }

    CompositionLocalProvider(LocalApplePalette provides ApplePalette.Dark) {
        Box(
            modifier.fillMaxSize().background(Color.Black)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    if (panel != null) panel = null else if (controlsVisible) controlsVisible = false else poke()
                },
        ) {
            PlayerVideoSurface(media, st.videoAspect, videoVisible = allowed, modifier = Modifier.fillMaxSize())
            if (!allowed) VideoLockedCard(compact = false, modifier = Modifier.fillMaxSize())
            if (s != null && s.error == null && (s.loading || st.buffering)) SoftSpinner(64.dp, Modifier.align(Alignment.Center))

            if (allowed) {
                SubtitleOverlay(
                    media, prefs.subtitleSize, prefs.subtitleBackground,
                    Modifier.align(Alignment.BottomCenter).padding(start = 60.dp, end = 60.dp, bottom = if (controlsVisible) 200.dp else 56.dp),
                )
            }

            s?.status?.let { msg ->
                Text(
                    msg, style = textStyle(16.sp, FontWeight.SemiBold, IptvGlass.Label), maxLines = 1,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 28.dp).iptvGlass(20.dp).padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }

            if (s == null) {
                // Oturum bitti (film sonu / kapatıldı): kısa an için boş siyah; çağıran oynatıcıyı kapatır.
                Box(Modifier.fillMaxSize())
            } else {
                AnimatedVisibility(controlsVisible && s.error == null, enter = fadeIn(tween(220)), exit = fadeOut(tween(450)), modifier = Modifier.fillMaxSize()) {
                    Controls(controller, s, prog, st.playWhenReady, st.speed, onMini = onMini, onPoke = ::poke, onPanel = { panel = it; poke() })
                }

                // Giriş atla (denetimler gizliyken de)
                val intro = s.intro
                if (s.error == null && intro != null && intro.contains(prog.positionMs) && s.countdown == null) {
                    TvButton(
                        "Girişi atla", { controller.skipIntro(); poke() }, icon = Icons.Rounded.SkipNext, primary = true,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = if (controlsVisible) 190.dp else 48.dp),
                    )
                }

                // Sonraki bölüm geri sayımı
                val next = s.next
                val left = s.countdown
                if (next != null && left != null) {
                    NextUpCard(
                        next, left, onCancel = controller::cancelNext, onPlay = controller::playNextNow,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = if (controlsVisible) 190.dp else 48.dp),
                    )
                }

                s.error?.let { err -> ErrorCard(controller, s, err, onClose = controller::stop, modifier = Modifier.align(Alignment.Center)) }

                AnimatedVisibility(
                    panel != null,
                    enter = slideInHorizontally(tween(260)) { it / 3 } + fadeIn(),
                    exit = slideOutHorizontally(tween(260)) { it / 3 } + fadeOut(),
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) {
                    panel?.let { pn -> SidePanel(controller, s, pn, onClose = { panel = null }) }
                }
            }
        }
    }
}

@Composable
private fun Controls(
    controller: VodController,
    s: VodSession,
    prog: VodProgress,
    playWhenReady: Boolean,
    speed: Float,
    onMini: () -> Unit,
    onPoke: () -> Unit,
    onPanel: (Panel) -> Unit,
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().align(Alignment.TopCenter).background(Brush.verticalGradient(listOf(Color(0xA6000000), Color.Transparent))).padding(bottom = 140.dp))
        Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xC0000000)))).padding(top = 260.dp))

        // Üst: geri · başlık · mini
        Row(
            Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(horizontal = 32.dp, vertical = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Geri", 64.dp, onMini)
            Column(Modifier.weight(1f)) {
                Text(s.title, style = textStyle(26.sp, FontWeight.Bold, IptvGlass.Label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                s.subtitle?.let { Text(it, style = textStyle(16.sp, FontWeight.Medium, IptvGlass.Secondary), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            GlassIconButton(Icons.Rounded.PictureInPictureAlt, "Mini oynatıcı", 64.dp, onMini)
            GlassIconButton(Icons.Rounded.Close, "Kapat", 64.dp, controller::stop)
        }

        // Orta: -10 · oynat/duraklat · +10
        Row(
            Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(56.dp),
        ) {
            GlassIconButton(Icons.Rounded.Replay10, "10 sn geri", 80.dp, { onPoke(); controller.seekBy(-10_000) })
            GlassIconButton(
                if (playWhenReady) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (playWhenReady) "Duraklat" else "Oynat", 104.dp, { onPoke(); controller.togglePlayPause() }, filled = true,
            )
            GlassIconButton(Icons.Rounded.Forward10, "10 sn ileri", 80.dp, { onPoke(); controller.seekBy(10_000) })
        }

        // Alt: zaman çubuğu + seçenekler
        Column(
            Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(horizontal = 40.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val dur = prog.durationMs.coerceAtLeast(0L)
            val shown = drag?.toLong() ?: prog.positionMs
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(TrackLabels.formatTime(shown), style = textStyle(16.sp, FontWeight.SemiBold, IptvGlass.Label), modifier = Modifier.widthIn(min = 72.dp))
                CupertinoSlider(
                    value = shown.toFloat(),
                    onValueChange = { v -> drag = v; onPoke() },
                    range = 0f..(if (dur > 0) dur.toFloat() else 1f),
                    onFinished = { drag?.let { controller.seekTo(it.toLong()) }; drag = null },
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (dur > 0) "-" + TrackLabels.formatTime(dur - shown) else "--:--",
                    style = textStyle(16.sp, FontWeight.SemiBold, IptvGlass.Secondary), textAlign = TextAlign.End,
                    modifier = Modifier.widthIn(min = 84.dp),
                )
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                item { OptionChip(Icons.Rounded.Speed, "Hız ${speedLabel(speed)}") { onPanel(Panel.SPEED) } }
                item { OptionChip(Icons.Rounded.Audiotrack, "Ses") { onPanel(Panel.AUDIO) } }
                item { OptionChip(Icons.Rounded.Subtitles, "Altyazı") { onPanel(Panel.SUBS) } }
                item { OptionChip(Icons.Rounded.HighQuality, "Kalite") { onPanel(Panel.QUALITY) } }
                if (s.streams.size > 1) item { OptionChip(Icons.Rounded.SwapHoriz, "Kaynak") { onPanel(Panel.SOURCE) } }
                if (s.episode != null) item { OptionChip(Icons.Rounded.Timer, "Giriş işareti") { onPanel(Panel.INTRO) } }
            }
        }
    }
}

private fun speedLabel(v: Float): String = (if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString().replace('.', ',')) + "×"

@Composable
private fun OptionChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 64.dp).iptvGlass(20.dp).clickable(onClick = onClick).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, tint = IptvGlass.Label, modifier = Modifier.size(24.dp))
        Text(label, style = textStyle(17.sp, FontWeight.SemiBold, IptvGlass.Label), maxLines = 1)
    }
}

/** Sağdan kayan cam seçenek paneli; her satır ≥64dp. */
@Composable
private fun SidePanel(controller: VodController, s: VodSession, panel: Panel, onClose: () -> Unit) {
    val tracks by controller.media.tracks.collectAsStateWithLifecycle()
    val st by controller.media.state.collectAsStateWithLifecycle()
    val prefs by controller.prefs.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxHeight().width(440.dp).padding(vertical = 24.dp, horizontal = 24.dp).iptvGlass(28.dp, strong = true)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(panel.title, style = textStyle(24.sp, FontWeight.Bold, IptvGlass.Label), modifier = Modifier.weight(1f))
            GlassIconButton(Icons.Rounded.Close, "Kapat", 56.dp, onClose)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when (panel) {
                Panel.SPEED -> items(VodController.SPEEDS) { v ->
                    OptionRow(if (v == 1f) "Normal (1×)" else speedLabel(v), kotlin.math.abs(st.speed - v) < 0.01f) { controller.setSpeed(v) }
                }
                Panel.AUDIO -> {
                    if (tracks.audio.isEmpty()) item { Hint("Bu yayında tek ses izi var.") }
                    items(tracks.audio, key = { it.id }) { o -> OptionRow(o.label, o.selected) { controller.selectAudio(o) } }
                }
                Panel.SUBS -> {
                    item { OptionRow("Kapalı", tracks.textOff) { controller.selectSubtitle(null) } }
                    items(tracks.text, key = { it.id }) { o -> OptionRow(o.label, o.selected) { controller.selectSubtitle(o) } }
                    if (tracks.text.isEmpty()) item { Hint("Bu yayında altyazı bulunamadı.") }
                    item { SectionLabel("Boyut") }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SubtitleSize.entries.forEach { sz -> TvChip(sz.label, prefs.subtitleSize == sz, { controller.setSubtitleSize(sz) }) }
                        }
                    }
                    item { SectionLabel("Arka plan") }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TvChip("Açık", prefs.subtitleBackground, { controller.setSubtitleBackground(true) })
                            TvChip("Kapalı", !prefs.subtitleBackground, { controller.setSubtitleBackground(false) })
                        }
                    }
                }
                Panel.QUALITY -> {
                    item { OptionRow("Otomatik", tracks.videoAuto) { controller.selectQuality(null) } }
                    items(tracks.video, key = { it.id }) { o -> OptionRow(o.label, o.selected) { controller.selectQuality(o) } }
                    if (tracks.video.isEmpty()) item { Hint("Bu yayın tek kalitede.") }
                }
                Panel.SOURCE -> itemsIndexed(s.streams) { i, stream ->
                    OptionRow(stream.label ?: "Adres ${i + 1}", i == s.streamIndex) { controller.switchStream(i) }
                }
                Panel.INTRO -> {
                    item { Hint("Bu dizinin girişini (jenerik) işaretleyin; sonraki bölümlerde \"Girişi atla\" görünür.") }
                    item { OptionRow("Giriş başı = şimdi", false) { controller.markIntroStart() } }
                    item { OptionRow("Giriş sonu = şimdi", false) { controller.markIntroEnd() } }
                    s.intro?.let { r ->
                        item { Hint("Şu an: ${TrackLabels.formatTime(r.startMs)} – ${TrackLabels.formatTime(r.endMs)}") }
                        item { OptionRow("İşareti temizle", false) { controller.clearIntro() } }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(16.dp))
            .background(if (selected) Color.White.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = textStyle(18.sp, FontWeight.SemiBold, IptvGlass.Label), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Rounded.Check, "Seçili", tint = IptvGlass.Accent, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun SectionLabel(t: String) =
    Text(t, style = textStyle(15.sp, FontWeight.SemiBold, IptvGlass.Secondary), modifier = Modifier.padding(top = 12.dp, start = 4.dp))

@Composable
private fun Hint(t: String) =
    Text(t, style = textStyle(15.sp, FontWeight.Medium, IptvGlass.Secondary), modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))

@Composable
private fun NextUpCard(next: VodEpisode, left: Int, onCancel: () -> Unit, onPlay: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.widthIn(max = 520.dp).iptvGlass(24.dp, strong = true).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Sonraki bölüm $left sn içinde başlıyor", style = textStyle(20.sp, FontWeight.Bold, IptvGlass.Label))
        Text(
            "S${next.seasonNumber} · B${next.number} · ${next.title}", style = textStyle(16.sp, FontWeight.Medium, IptvGlass.Secondary),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("İptal", onCancel)
            TvButton("Şimdi oynat", onPlay, icon = Icons.Rounded.PlayArrow, primary = true)
        }
    }
}

@Composable
private fun ErrorCard(controller: VodController, s: VodSession, message: String, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.widthIn(max = 640.dp).iptvGlass(32.dp, strong = true).padding(horizontal = 32.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(Icons.Rounded.ErrorOutline, null, tint = IptvGlass.Warn, modifier = Modifier.size(48.dp))
        Text(s.title, style = textStyle(24.sp, FontWeight.Bold, IptvGlass.Label), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(message, style = textStyle(17.sp, FontWeight.Medium, IptvGlass.Secondary), textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (s.streams.isNotEmpty()) TvButton("Tekrar dene", { controller.switchStream(s.streamIndex) }, icon = Icons.Rounded.Replay)
            TvButton("Kapat", onClose)
        }
        if (s.alternates.isNotEmpty()) {
            Spacer(Modifier.size(4.dp))
            Text("Başka kaynak dene", style = textStyle(18.sp, FontWeight.SemiBold, IptvGlass.Label), modifier = Modifier.fillMaxWidth())
            LazyColumn(Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(s.alternates) { a ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.06f)).clickable { controller.tryAlternate(a) }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Rounded.SwapHoriz, null, tint = IptvGlass.Accent, modifier = Modifier.size(26.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.label, style = textStyle(17.sp, FontWeight.SemiBold, IptvGlass.Label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(a.detail, style = textStyle(14.sp, FontWeight.Medium, IptvGlass.Secondary), maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
