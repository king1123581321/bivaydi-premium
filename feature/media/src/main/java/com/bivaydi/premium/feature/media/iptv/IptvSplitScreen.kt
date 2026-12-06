package com.bivaydi.premium.feature.media.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.CupertinoTextField
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.VehicleState

/** Liste sekmeleri: "Tümü", "Favoriler", sonra mevcut kategoriler. */
private const val TAB_ALL = "all"
private const val TAB_FAV = "fav"

/**
 * Orta (bölünmüş): solda ~%62 video kartı + şimdi çalan satırı, sağda aranabilir kanal listesi
 * (kategori çipleri + Favoriler). Aynı oynatıcı; tam ekran/mini geçişleri akışı yeniden yüklemez.
 */
@Composable
fun IptvSplitScreen(
    controller: IptvPlayerController,
    vehicle: VehicleState,
    onMini: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    val st by controller.state.collectAsStateWithLifecycle()
    val channels by controller.repository.channels.collectAsStateWithLifecycle()
    val favorites by controller.repository.favorites.collectAsStateWithLifecycle()
    val dead by controller.repository.dead.collectAsStateWithLifecycle()
    val loaded by controller.repository.loaded.collectAsStateWithLifecycle()
    val refreshing by controller.repository.refreshing.collectAsStateWithLifecycle()
    val allowed = iptvVideoAllowed(vehicle)
    LaunchedEffect(Unit) { controller.ensurePlaying() }

    var tab by rememberSaveable { mutableStateOf(TAB_ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    val cats = remember(channels) { channels.map { it.category }.distinct().sortedBy { it.ordinal } }
    val visible by remember(channels, favorites, tab, query) {
        derivedStateOf {
            val q = IptvCatalog.fold(query.trim())
            channels.filter { c ->
                when (tab) {
                    TAB_ALL -> true
                    TAB_FAV -> c.id in favorites
                    else -> c.category.name == tab
                } && (q.isEmpty() || IptvCatalog.fold(c.name).contains(q))
            }
        }
    }

    Row(modifier, horizontalArrangement = Arrangement.spacedBy(m.gutter)) {
        // ---- Sol: video + şimdi çalan ----
        Column(Modifier.weight(0.62f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(m.gutter)) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(16f / 9f, matchHeightConstraintsFirst = false)
                    .clip(RoundedCornerShape(m.cardCorner)).background(Color.Black)
                    .border(1.dp, p.border, RoundedCornerShape(m.cardCorner)),
            ) {
                IptvVideoSurface(controller, st.videoAspect, videoVisible = allowed, modifier = Modifier.fillMaxSize())
                if (!allowed) VideoLockedCard(compact = false, modifier = Modifier.fillMaxSize())
                if (allowed && st.active && (!st.alive || st.buffering) && !st.failedAll) {
                    SoftSpinner(48.dp, Modifier.align(Alignment.Center))
                }
                st.status?.let { msg ->
                    Text(
                        msg, style = textStyle(15.sp, FontWeight.SemiBold, IptvGlass.Label), maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp).iptvGlass(18.dp)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                // Mod seçici (Tam · Orta · Mini) video kartının sağ üstünde
                CupertinoSegmented(
                    MODE_LABELS, 1,
                    {
                        when (it) {
                            0 -> controller.setMode(IptvViewMode.FULL)
                            2 -> onMini()
                        }
                    },
                    modifier = Modifier.align(Alignment.TopEnd).padding(14.dp).iptvGlass(14.dp),
                )
                GlassIconButton(
                    Icons.Rounded.Fullscreen, "Tam ekran", 56.dp, { controller.setMode(IptvViewMode.FULL) },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp),
                )
            }
            NowPlayingRow(controller, st, favorite = st.channel?.id in favorites, within = visible)
        }

        // ---- Sağ: arama + çipler + liste ----
        Column(
            Modifier.weight(0.38f).fillMaxHeight().clip(RoundedCornerShape(m.cardCorner)).background(p.surface)
                .border(1.dp, p.border, RoundedCornerShape(m.cardCorner)).padding(m.cardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CupertinoTextField(query, { query = it }, "Kanal ara", maxLines = 1, modifier = Modifier.fillMaxWidth())
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { ListChip("Tümü", tab == TAB_ALL) { tab = TAB_ALL } }
                item { ListChip("Favoriler", tab == TAB_FAV) { tab = TAB_FAV } }
                items(cats, key = { it.name }) { c -> ListChip(c.label, tab == c.name) { tab = c.name } }
            }
            val listState = rememberLazyListState()
            // Açılışta çalan kanala kaydır
            LaunchedEffect(st.channel?.id, visible.size) {
                val idx = visible.indexOfFirst { it.id == st.channel?.id }
                if (idx >= 0 && (idx < listState.firstVisibleItemIndex || idx > listState.firstVisibleItemIndex + 6)) {
                    listState.animateScrollToItem(idx)
                }
            }
            when {
                channels.isEmpty() -> EmptyList(
                    if (!loaded || refreshing) "Kanal listesi yükleniyor…" else "Kanal listesi alınamadı. İnternet bağlantısını kontrol edin.",
                    spinner = !loaded || refreshing,
                )
                visible.isEmpty() -> EmptyList(if (tab == TAB_FAV && query.isBlank()) "Favori yok. Yıldıza dokunarak ekleyin." else "Sonuç yok", false)
                else -> LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(visible, key = { it.id }) { c ->
                        val now = System.currentTimeMillis()
                        ChannelRow(
                            channel = c,
                            playing = c.id == st.channel?.id,
                            favorite = c.id in favorites,
                            dead = dead.isDead(c.id, now),
                            onPlay = { controller.play(c) },
                            onFavorite = { controller.repository.toggleFavorite(c.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingRow(controller: IptvPlayerController, st: IptvUiState, favorite: Boolean, within: List<IptvChannel>) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(m.cardCorner)).background(p.surface)
            .border(1.dp, p.border, RoundedCornerShape(m.cardCorner)).padding(horizontal = m.cardPadding, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ChannelLogo(st.channel, 56.dp)
        Column(Modifier.weight(1f)) {
            Text(
                st.channel?.name ?: "IPTV", style = textStyle(20.sp, FontWeight.SemiBold, p.label),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                st.channel?.category?.label ?: "Canlı TV", style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 1,
            )
        }
        GlassIconButton(Icons.Rounded.SkipPrevious, "Önceki kanal", 64.dp, { controller.step(-1, within) })
        GlassIconButton(
            if (st.playWhenReady) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            if (st.playWhenReady) "Duraklat" else "Oynat", 72.dp, { controller.togglePlayPause() }, filled = true,
        )
        GlassIconButton(Icons.Rounded.SkipNext, "Sonraki kanal", 64.dp, { controller.step(+1, within) })
        st.channel?.let { ch ->
            GlassIconButton(
                if (favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                if (favorite) "Favorilerden çıkar" else "Favorilere ekle", 56.dp,
                { controller.repository.toggleFavorite(ch.id) }, tint = if (favorite) IptvGlass.Star else IptvGlass.Label,
            )
        }
    }
}

@Composable
private fun ListChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val p = LocalApplePalette.current
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.height(48.dp).clip(shape).background(if (selected) p.blue else p.fill).clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = textStyle(15.sp, FontWeight.SemiBold, if (selected) Color.White else p.label), maxLines = 1) }
}

@Composable
private fun ChannelRow(
    channel: IptvChannel, playing: Boolean, favorite: Boolean, dead: Boolean, onPlay: () -> Unit, onFavorite: () -> Unit,
) {
    val p = LocalApplePalette.current
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().height(72.dp).clip(shape)
            .background(if (playing) p.blue.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onPlay).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ChannelLogo(channel, 48.dp)
        Column(Modifier.weight(1f)) {
            Text(
                channel.name, style = textStyle(17.sp, FontWeight.SemiBold, if (dead) p.tertiaryLabel else p.label),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (dead) "${channel.category.label} · şu an açılmıyor" else channel.category.label,
                style = textStyle(14.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 1,
            )
        }
        if (playing) Icon(Icons.Rounded.LiveTv, "Çalıyor", tint = p.blue, modifier = Modifier.size(24.dp))
        Box(
            Modifier.size(56.dp).clip(CircleShape).clickable(onClick = onFavorite),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                if (favorite) "Favorilerden çıkar" else "Favorilere ekle",
                tint = if (favorite) IptvGlass.Star else p.tertiaryLabel, modifier = Modifier.size(26.dp),
            )
        }
    }
}

@Composable
private fun EmptyList(text: String, spinner: Boolean) {
    val p = LocalApplePalette.current
    Column(
        Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        if (spinner) { SoftSpinner(40.dp); Spacer(Modifier.height(16.dp)) }
        Text(text, style = textStyle(16.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 3)
    }
}
