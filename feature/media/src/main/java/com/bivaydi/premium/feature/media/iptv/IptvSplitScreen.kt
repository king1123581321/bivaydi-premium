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
import com.bivaydi.premium.core.ui.CupertinoMenuButton
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.PaneTokens
import com.bivaydi.premium.core.ui.SecondaryTouchTarget
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.appleSpring
import com.bivaydi.premium.core.ui.horizontalFadeEdges
import com.bivaydi.premium.core.vehicle.model.VehicleState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.ui.input.pointer.pointerInput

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
    val showDead by controller.repository.showDead.collectAsStateWithLifecycle()
    val hiddenCount by controller.repository.hiddenCount.collectAsStateWithLifecycle()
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

    // Kanal listesi geniş düzende sağ sütun, dar düzende video altı ya da alt sayfa: ortak bağımsız değişkenler.
    val listArgs = ChannelListArgs(
        query = query, onQuery = { query = it }, tab = tab, onTab = { tab = it }, cats = cats,
        channels = channels, visible = visible, playingId = st.channel?.id, favorites = favorites,
        isDead = { id -> dead.isDead(id, System.currentTimeMillis()) }, loaded = loaded, refreshing = refreshing,
        onPlay = { c -> controller.play(c) }, onFavorite = { id -> controller.repository.toggleFavorite(id) },
        showDead = showDead, hiddenCount = hiddenCount, onShowDead = { controller.repository.setShowDead(it) },
    )
    val selectMode: (Int) -> Unit = {
        when (it) {
            0 -> controller.setMode(IptvViewMode.FULL)
            2 -> onMini()
        }
    }

    BoxWithConstraints(modifier) {
        // Dar bölme (bölünmüşün yarısı / dikey): yan yana video | liste sığmıyor (liste ~250dp'ye düşüp satırlar kırpılıyordu).
        if (maxWidth >= PaneTokens.CompactWidth) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(m.gutter)) {
                // ---- Sol: video + şimdi çalan ----
                Column(
                    Modifier.weight(0.62f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(m.gutter),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // weight(fill=false) + 16:9: kısa bölmede video küçülür, oranı korunur, şimdi çalan satırı her zaman görünür.
                    VideoCard(
                        controller, st, allowed,
                        Modifier.weight(1f, fill = false).fillMaxWidth().aspectRatio(16f / 9f, matchHeightConstraintsFirst = false),
                    ) {
                        // Mod seçici (Tam · Orta · Mini) video kartının sağ üstünde
                        CupertinoSegmented(
                            MODE_LABELS, 1, selectMode,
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
                ChannelListPanel(listArgs, Modifier.weight(0.38f).fillMaxHeight())
            }
        } else {
            // Dar: video 16:9 üstte, denetim kartı altında. Liste yeterli yükseklik varsa (dikey tam ekran) altta satır içi,
            // yoksa "Kanallar" düğmesiyle açılan alt sayfada.
            val controlsH = PaneTokens.CompactControlsHeight
            val inlineList = maxHeight - maxWidth * (9f / 16f) - controlsH - m.gutter * 2 >= PaneTokens.InlineListMinHeight
            var sheet by rememberSaveable { mutableStateOf(false) }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(m.gutter)) {
                Box(
                    if (inlineList) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    // Video kartı her zaman 16:9; alan kısaysa yüksekliğe göre küçülür (yanlarda zemin kalır, kırpılmaz).
                    VideoCard(controller, st, allowed, Modifier.aspectRatio(16f / 9f, matchHeightConstraintsFirst = false))
                }
                CompactControls(
                    controller, st, favorite = st.channel?.id in favorites, within = visible,
                    onChannels = if (inlineList) null else ({ sheet = true }),
                    onMode = selectMode,
                )
                if (inlineList) ChannelListPanel(listArgs, Modifier.fillMaxWidth().weight(1f))
            }
            if (!inlineList) {
                AnimatedVisibility(
                    visible = sheet, enter = fadeIn(appleSpring()), exit = fadeOut(appleSpring()),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(
                        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
                            .pointerInput(Unit) { detectTapGestures { sheet = false } },
                    )
                }
                AnimatedVisibility(
                    visible = sheet,
                    enter = slideInVertically(appleSpring()) { it } + fadeIn(appleSpring()),
                    exit = slideOutVertically(appleSpring()) { it } + fadeOut(appleSpring()),
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(top = m.gutter * 2),
                ) {
                    // Kanal seçilince alt sayfa kapanır (iOS sayfa davranışı); favori dokunuşu sayfayı açık bırakır.
                    ChannelListPanel(
                        listArgs.copy(onPlay = { c -> controller.play(c); sheet = false }),
                        Modifier.fillMaxWidth().fillMaxHeight(),
                    ) {
                        GlassIconButton(Icons.Rounded.Close, "Kanalları kapat", SecondaryTouchTarget, { sheet = false })
                    }
                }
            }
        }
    }
}

/** Video kartı: yüzey + sürüş kilidi kartı + yükleniyor + durum hapı; [overlay] köşe denetimleri (geniş düzen). */
@Composable
private fun VideoCard(
    controller: IptvPlayerController,
    st: IptvUiState,
    allowed: Boolean,
    modifier: Modifier,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    Box(
        modifier.clip(RoundedCornerShape(m.cardCorner)).background(Color.Black)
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
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp, start = 16.dp, end = 16.dp)
                    .iptvGlass(18.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        overlay()
    }
}

/**
 * Dar düzen denetim kartı (iki satır, 1px ayraç):
 *  1) logo · kanal adı/kategori · önceki · oynat/duraklat · sonraki
 *  2) [Kanallar] (alt sayfa; satır içi listede yok) · favori · görünüm menüsü (Tam · Orta · Mini)
 * Tüm hedefler ≥56dp; yazı boyutları 17/14/16sp.
 */
@Composable
private fun CompactControls(
    controller: IptvPlayerController,
    st: IptvUiState,
    favorite: Boolean,
    within: List<IptvChannel>,
    onChannels: (() -> Unit)?,
    onMode: (Int) -> Unit,
) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(m.cardCorner)).background(p.surface)
            .border(1.dp, p.border, RoundedCornerShape(m.cardCorner))
            .padding(horizontal = m.cardPadding, vertical = 8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(72.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChannelLogo(st.channel, 48.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    st.channel?.name ?: "Canlı TV", style = textStyle(17.sp, FontWeight.SemiBold, p.label),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    st.channel?.category?.label ?: "Kanal seçin", style = textStyle(MinLabelSize, FontWeight.Medium, p.secondaryLabel),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            GlassIconButton(Icons.Rounded.SkipPrevious, "Önceki kanal", SecondaryTouchTarget, { controller.step(-1, within) })
            GlassIconButton(
                if (st.playWhenReady) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (st.playWhenReady) "Duraklat" else "Oynat", TouchTarget, { controller.togglePlayPause() }, filled = true,
            )
            GlassIconButton(Icons.Rounded.SkipNext, "Sonraki kanal", SecondaryTouchTarget, { controller.step(+1, within) })
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(p.separator))
        Row(
            Modifier.fillMaxWidth().height(PaneTokens.MenuRowHeight + 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (onChannels != null) {
                Row(
                    Modifier.height(SecondaryTouchTarget).clip(RoundedCornerShape(50)).background(p.fill)
                        .clickable(onClick = onChannels).padding(start = 16.dp, end = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.List, null, tint = p.blue, modifier = Modifier.size(22.dp))
                    Text("Kanallar", style = textStyle(16.sp, FontWeight.SemiBold, p.label), maxLines = 1)
                }
            }
            Spacer(Modifier.weight(1f))
            st.channel?.let { ch ->
                GlassIconButton(
                    if (favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    if (favorite) "Favorilerden çıkar" else "Favorilere ekle", SecondaryTouchTarget,
                    { controller.repository.toggleFavorite(ch.id) }, tint = if (favorite) IptvGlass.Star else IptvGlass.Label,
                )
            }
            // Tam · Orta · Mini: video kartının üstünden buraya (dar videoda sürüş kilidi kartıyla çakışıyordu).
            CupertinoMenuButton(
                options = MODE_LABELS, selected = 1, onSelect = onMode,
                leading = Icons.Rounded.PictureInPictureAlt, contentDescription = "Görünüm",
                openAbove = true,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(p.fill),
            )
        }
    }
}

/** [ChannelListPanel] verisi (üç yerleşimde aynı). */
private data class ChannelListArgs(
    val query: String,
    val onQuery: (String) -> Unit,
    val tab: String,
    val onTab: (String) -> Unit,
    val cats: List<IptvCategory>,
    val channels: List<IptvChannel>,
    val visible: List<IptvChannel>,
    val playingId: String?,
    val favorites: Set<String>,
    val isDead: (String) -> Boolean,
    val loaded: Boolean,
    val refreshing: Boolean,
    val onPlay: (IptvChannel) -> Unit,
    val onFavorite: (String) -> Unit,
    val showDead: Boolean = false,
    val hiddenCount: Int = 0,
    val onShowDead: (Boolean) -> Unit = {},
)

/** Arama + kategori çipleri (kenarı solan yatay şerit) + kanal listesi. [trailing]: arama yanında (ör. alt sayfayı kapat). */
@Composable
private fun ChannelListPanel(
    args: ChannelListArgs,
    modifier: Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val query = args.query
    val tab = args.tab
    val visible = args.visible
    val playingId = args.playingId
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    Column(
        modifier.clip(RoundedCornerShape(m.cardCorner)).background(p.surface)
            .border(1.dp, p.border, RoundedCornerShape(m.cardCorner)).padding(m.cardPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CupertinoTextField(query, args.onQuery, "Kanal ara", maxLines = 1, modifier = Modifier.weight(1f))
            trailing?.invoke()
        }
        val chipState = rememberLazyListState()
        LazyRow(
            Modifier.fillMaxWidth().horizontalFadeEdges(start = chipState.canScrollBackward, end = chipState.canScrollForward),
            state = chipState,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { ListChip("Tümü", tab == TAB_ALL) { args.onTab(TAB_ALL) } }
            item { ListChip("Favoriler", tab == TAB_FAV) { args.onTab(TAB_FAV) } }
            items(args.cats, key = { it.name }) { c -> ListChip(c.label, tab == c.name) { args.onTab(c.name) } }
            if (args.showDead || args.hiddenCount > 0) {
                item {
                    ListChip(
                        if (args.showDead) "Çalışmayanları gizle" else "Çalışmayanları göster (${args.hiddenCount})", args.showDead,
                    ) { args.onShowDead(!args.showDead) }
                }
            }
        }
        val listState = rememberLazyListState()
        // Açılışta çalan kanala kaydır
        LaunchedEffect(playingId, visible.size) {
            val idx = visible.indexOfFirst { it.id == playingId }
            if (idx >= 0 && (idx < listState.firstVisibleItemIndex || idx > listState.firstVisibleItemIndex + 6)) {
                listState.animateScrollToItem(idx)
            }
        }
        when {
            args.channels.isEmpty() -> EmptyList(
                if (!args.loaded || args.refreshing) "Kanal listesi yükleniyor…" else "Kanal listesi alınamadı. İnternet bağlantısını kontrol edin.",
                spinner = !args.loaded || args.refreshing,
            )
            visible.isEmpty() -> EmptyList(if (tab == TAB_FAV && query.isBlank()) "Favori yok. Yıldıza dokunarak ekleyin." else "Sonuç yok", false)
            else -> LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(visible, key = { it.id }) { c ->
                    ChannelRow(
                        channel = c,
                        playing = c.id == playingId,
                        favorite = c.id in args.favorites,
                        dead = args.isDead(c.id),
                        onPlay = { args.onPlay(c) },
                        onFavorite = { args.onFavorite(c.id) },
                    )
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
        Modifier.height(SecondaryTouchTarget).clip(shape).background(if (selected) p.blue else p.fill).clickable(onClick = onClick)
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
