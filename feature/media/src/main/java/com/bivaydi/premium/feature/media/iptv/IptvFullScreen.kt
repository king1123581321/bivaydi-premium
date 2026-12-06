package com.bivaydi.premium.feature.media.iptv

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.VehicleState
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.delay

/** Mod seçici etiketleri: Tam · Orta · Mini (Mini = sekmeden çık, mini oynatıcı sürer). */
internal val MODE_LABELS = listOf("Tam", "Orta", "Mini")

/**
 * Tam ekran (sinematik): video tüm ekranı kaplar; dokununca denetimler belirir, 3,5 sn sonra yumuşakça kaybolur.
 * Kanal değişince sol altta logo + ad + kategori şeridi 3 sn görünür. Sürüşte görüntü yerine cam kart; ses sürer.
 *
 * @param onMini mini oynatıcıya geç (çağıran önceki sekmeye döner; oynatma kesilmez)
 */
@Composable
fun IptvFullScreen(
    controller: IptvPlayerController,
    vehicle: VehicleState,
    onMini: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val st by controller.state.collectAsStateWithLifecycle()
    val channels by controller.repository.channels.collectAsStateWithLifecycle()
    val favorites by controller.repository.favorites.collectAsStateWithLifecycle()
    val allowed = iptvVideoAllowed(vehicle)
    LaunchedEffect(Unit) { controller.ensurePlaying() }
    BackHandler { controller.setMode(IptvViewMode.SPLIT) }

    // Denetimler: her etkileşim sayacı artırır → 3,5 sn sayacı yeniden başlar.
    var controlsVisible by remember { mutableStateOf(true) }
    var touch by remember { mutableIntStateOf(0) }
    LaunchedEffect(controlsVisible, touch) {
        if (controlsVisible) { delay(3_500); controlsVisible = false }
    }
    fun poke() { controlsVisible = true; touch++ }

    // Kanal bilgi şeridi: kanal değişince 3 sn
    val chId = st.channel?.id
    var showInfo by remember { mutableStateOf(false) }
    LaunchedEffect(chId) {
        if (chId == null) return@LaunchedEffect
        showInfo = true
        delay(3_000)
        showInfo = false
    }

    CompositionLocalProvider(LocalApplePalette provides ApplePalette.Dark) {
        Box(
            modifier.fillMaxSize().background(Color.Black)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    if (controlsVisible) controlsVisible = false else poke()
                },
        ) {
            IptvVideoSurface(controller, st.videoAspect, videoVisible = allowed, modifier = Modifier.fillMaxSize())
            if (!allowed) VideoLockedCard(compact = false, modifier = Modifier.fillMaxSize())
            if (allowed && st.active && (!st.alive || st.buffering) && !st.failedAll) {
                SoftSpinner(56.dp, Modifier.align(Alignment.Center))
            }

            // Durum kapsülü (yeniden bağlanma, yedek adres, kanal atlandı…)
            st.status?.let { msg ->
                Text(
                    msg, style = textStyle(16.sp, FontWeight.SemiBold, IptvGlass.Label), maxLines = 1,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 28.dp).iptvGlass(20.dp)
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }

            // Kanal bilgi şeridi (sol alt)
            AnimatedVisibility(
                visible = (showInfo || controlsVisible) && st.channel != null,
                enter = fadeIn(tween(250)) + slideInHorizontally(tween(300)) { -it / 6 },
                exit = fadeOut(tween(400)) + slideOutHorizontally(tween(400)) { -it / 6 },
                modifier = Modifier.align(Alignment.BottomStart)
                    .padding(start = 40.dp, bottom = if (controlsVisible) 132.dp else 40.dp),
            ) { st.channel?.let { ChannelInfoStrip(it) } }

            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(tween(220)),
                exit = fadeOut(tween(450)),
                modifier = Modifier.fillMaxSize(),
            ) {
                FullControls(
                    controller = controller, st = st, channels = channels,
                    favorite = st.channel?.id in favorites,
                    onAnyTouch = ::poke, onMini = onMini,
                )
            }
        }
    }
}

@Composable
private fun FullControls(
    controller: IptvPlayerController,
    st: IptvUiState,
    channels: List<IptvChannel>,
    favorite: Boolean,
    onAnyTouch: () -> Unit,
    onMini: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        // Okunabilirlik için üst ve alt kenarda hafif karartma
        Box(
            Modifier.fillMaxWidth().padding(0.dp).align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent)))
                .padding(bottom = 120.dp),
        )
        Box(
            Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000))))
                .padding(top = 220.dp),
        )

        // Üst: mod seçici · favori
        Row(
            Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(horizontal = 40.dp, vertical = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CupertinoSegmented(
                MODE_LABELS, 0,
                {
                    onAnyTouch()
                    when (it) {
                        1 -> controller.setMode(IptvViewMode.SPLIT)
                        2 -> onMini()
                    }
                },
                large = true,
                modifier = Modifier.iptvGlass(16.dp),
            )
            Spacer(Modifier.weight(1f))
            st.channel?.let { ch ->
                GlassIconButton(
                    if (favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    if (favorite) "Favorilerden çıkar" else "Favorilere ekle", 64.dp,
                    { onAnyTouch(); controller.repository.toggleFavorite(ch.id) },
                    tint = if (favorite) IptvGlass.Star else IptvGlass.Label,
                )
            }
        }

        // Orta: önceki · oynat/duraklat · sonraki
        Row(
            Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(48.dp),
        ) {
            GlassIconButton(Icons.Rounded.SkipPrevious, "Önceki kanal", 72.dp, { onAnyTouch(); controller.step(-1) })
            GlassIconButton(
                if (st.playWhenReady) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (st.playWhenReady) "Duraklat" else "Oynat", 96.dp,
                { onAnyTouch(); controller.togglePlayPause() }, filled = true,
            )
            GlassIconButton(Icons.Rounded.SkipNext, "Sonraki kanal", 72.dp, { onAnyTouch(); controller.step(+1) })
        }

        // Alt: kategori çipleri (dokununca o kategorinin ilk çalışan kanalı) · ses
        Row(
            Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(horizontal = 40.dp, vertical = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            val cats = remember(channels) { channels.map { it.category }.distinct().sortedBy { it.ordinal } }
            val now = System.currentTimeMillis()
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(cats, key = { it.name }) { cat ->
                    GlassChip(cat.label, selected = st.channel?.category == cat, onClick = {
                        onAnyTouch()
                        if (st.channel?.category != cat) {
                            val inCat = channels.filter { it.category == cat }
                            val dead = controller.repository.dead.value
                            (inCat.firstOrNull { !dead.isDead(it.id, now) } ?: inCat.firstOrNull())?.let { controller.play(it) }
                        }
                    })
                }
            }
            Column(Modifier.widthIn(min = 280.dp).width(320.dp).iptvGlass(20.dp).padding(horizontal = 16.dp)) {
                VolumeSlider(Modifier.fillMaxWidth())
            }
        }
    }
}
