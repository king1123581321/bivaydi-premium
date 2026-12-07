package com.bivaydi.premium.feature.media.vod

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.BoxWithConstraints
import com.bivaydi.premium.core.ui.PaneTokens
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.CupertinoTextField
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.feature.media.iptv.GlassIconButton
import com.bivaydi.premium.feature.media.iptv.SoftSpinner
import kotlinx.coroutines.delay

/**
 * Film & Dizi kataloğu (Apple TV+ dili): 8 sn'de bir çapraz geçişle dönen kahraman afişi, yatay satırlar (Kaldığın Yerden Devam
 * Et, Öne Çıkanlar, Yeni Eklenenler, Filmler, Diziler, türler), arama + süzgeçler (tür, yıl, puan ≥, film/dizi).
 */
@Composable
fun VodCatalogScreen(
    controller: VodController,
    onOpenDetail: (VodItem) -> Unit,
    onOpenSources: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val repo = controller.repository
    val items by repo.catalog.collectAsStateWithLifecycle()
    val loaded by repo.loaded.collectAsStateWithLifecycle()
    val syncing by repo.syncing.collectAsStateWithLifecycle()
    val book by repo.resume.book.collectAsStateWithLifecycle()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    var query by rememberSaveable { mutableStateOf("") }
    var genre by rememberSaveable { mutableStateOf<String?>(null) }
    var years by rememberSaveable { mutableStateOf<String?>(null) }
    var minRating by rememberSaveable { mutableStateOf<Double?>(null) }
    var kind by rememberSaveable { mutableStateOf<String?>(null) }
    var filtersOpen by rememberSaveable { mutableStateOf(false) }
    val filter = VodFilter(
        query = query,
        genre = genre?.let { VodGenre.byName(it) },
        years = years?.let { y -> YearRange.entries.firstOrNull { it.name == y } },
        minRating = minRating,
        kind = kind?.let { k -> VodKind.entries.firstOrNull { it.name == k } },
    )
    val rows = remember(items, book) { VodRows.build(items, book) }
    val hero = remember(items) { VodRows.hero(items) }

    BoxWithConstraints(modifier.background(VodTheme.Background)) {
    // Dar bölme (bölünmüşün yarısı): yatay ekranda bile afiş 420dp'lik bölmeyi tamamen kaplıyordu; afiş bölme yüksekliğine
    // göre sınırlanır, yazı/kart küçülür.
    val compact = maxWidth < PaneTokens.CompactWidth
    val cardW = if (landscape && !compact) 180.dp else 150.dp
    Column(Modifier.fillMaxSize()) {
        // ---- arama çubuğu ----
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = VodMetrics.SearchRowPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CupertinoTextField(query, { query = it }, "Film, dizi, oyuncu ara", maxLines = 1, modifier = Modifier.weight(1f))
            if (syncing) SoftSpinner(32.dp)
            GlassIconButton(
                Icons.Rounded.Tune, "Süzgeçler", 64.dp, { filtersOpen = !filtersOpen },
                tint = if (filter.genre != null || filter.years != null || filter.minRating != null || filter.kind != null) VodTheme.Accent else VodTheme.Label,
            )
            GlassIconButton(Icons.Rounded.Settings, "Kaynaklar", 64.dp, onOpenSources)
        }
        AnimatedVisibility(filtersOpen, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChipLine {
                    item { TvChip("Tümü", kind == null) { kind = null } }
                    item { TvChip("Filmler", kind == VodKind.MOVIE.name) { kind = VodKind.MOVIE.name } }
                    item { TvChip("Diziler", kind == VodKind.SERIES.name) { kind = VodKind.SERIES.name } }
                    item { Spacer(Modifier.width(12.dp)) }
                    item { TvChip("Her puan", minRating == null) { minRating = null } }
                    items(listOf(6.0, 7.0, 8.0)) { r -> TvChip("★ ${r.toInt()}+", minRating == r) { minRating = r } }
                }
                ChipLine {
                    item { TvChip("Her tür", genre == null) { genre = null } }
                    items(VodRows.GENRE_ORDER) { g -> TvChip(g.label, genre == g.name) { genre = if (genre == g.name) null else g.name } }
                }
                ChipLine {
                    item { TvChip("Her yıl", years == null) { years = null } }
                    items(YearRange.entries) { y -> TvChip(y.label, years == y.name) { years = if (years == y.name) null else y.name } }
                }
            }
        }

        // Liste alanı: alt dock + araç çubuğu düşüldükten sonra kalan yükseklik. Afiş buna göre sığdırılır (kırpılmaz);
        // en altta yüzen mini oynatıcı kadar pay bırakılır (son satır onun altında kalmaz).
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
        val heroHeight = VodMetrics.heroHeight(maxHeight, wide = landscape && !compact)
        when {
            items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (!loaded || syncing) SoftSpinner(48.dp)
                    Text(
                        if (!loaded || syncing) "Katalog yükleniyor…" else "Katalog boş. Kaynaklar'dan bir kaynak ekleyin ya da açın.",
                        style = textStyle(18.sp, FontWeight.Medium, VodTheme.Secondary),
                    )
                    if (loaded && !syncing) TvButton("Kaynaklar", onOpenSources, icon = Icons.Rounded.Settings)
                }
            }
            filter.active -> {
                val results = remember(items, filter) { filter.apply(items) }
                if (results.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Sonuç yok", style = textStyle(20.sp, FontWeight.Medium, VodTheme.Secondary))
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(cardW),
                        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = VodMetrics.ListBottomReserve),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalArrangement = Arrangement.spacedBy(24.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(results, key = { it.id }) { v ->
                            PosterCard(v, cardW, { onOpenDetail(v) }, book.progressOf(v.id), book.isWatched(v.id))
                        }
                    }
                }
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = VodMetrics.ListBottomReserve),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                if (hero.isNotEmpty()) {
                    item(key = "hero") {
                        HeroBanner(
                            hero,
                            onPlay = { controller.resumeItem(it) },
                            onDetail = onOpenDetail,
                            height = heroHeight,
                            compact = compact,
                        )
                    }
                }
                item(key = "free-platforms") { FreePlatformRow(cardW) }
                items(rows, key = { it.id }) { row ->
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            row.title, style = textStyle(22.sp, FontWeight.Bold, VodTheme.Label),
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            items(row.items, key = { row.id + it.id }) { v ->
                                val progress = row.progress[v.id] ?: book.progressOf(v.id)
                                PosterCard(
                                    v, cardW,
                                    onClick = {
                                        // "Devam Et" satırı doğrudan oynatır (dizide son bölüm); diğerleri ayrıntıya.
                                        if (row.id == "continue") controller.resumeItem(v) else onOpenDetail(v)
                                    },
                                    progress = progress,
                                    watched = v.kind == VodKind.MOVIE && book.isWatched(v.id),
                                )
                            }
                        }
                    }
                }
                item(key = "legal") {
                    Text(
                        "Yalnız kamu malı / açık lisanslı yapımlar, kendi sunucularınız ve resmî ücretsiz platformlar. Üst veri: Internet Archive" +
                            (if (controller.repository.tmdbKey.value.isNotBlank()) " · TMDB (TMDB onayı/sertifikası yoktur)" else "") + ".",
                        style = textStyle(14.sp, FontWeight.Medium, VodTheme.Tertiary),
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
            }
        }
        }
    }
    }
}

@Composable
private fun ChipLine(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** Kahraman afişi: büyük arka plan, ad, kısa özet, Oynat / Detay; 8 sn'de bir çapraz geçiş, sayfa noktaları dokunulabilir. */
@Composable
private fun HeroBanner(
    items: List<VodItem>,
    onPlay: (VodItem) -> Unit,
    onDetail: (VodItem) -> Unit,
    height: androidx.compose.ui.unit.Dp,
    compact: Boolean = false,
) {
    var index by remember { mutableIntStateOf(0) }
    var touch by remember { mutableIntStateOf(0) }
    LaunchedEffect(items.size, touch) {
        while (items.size > 1) {
            delay(8_000)
            index = (index + 1) % items.size
        }
    }
    val safe = index.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    Box(Modifier.fillMaxWidth().height(height)) {
        Crossfade(targetState = items[safe], animationSpec = tween(900), label = "hero") { item ->
            Box(Modifier.fillMaxSize().clickable { onDetail(item) }) {
                VodImage(item.backdropUrl ?: item.posterUrl, BACKDROP_PX, item.title, Modifier.fillMaxSize())
                // Okunabilirlik: soldan ve alttan koyulaşma
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xE607080B), Color(0x6607080B), Color.Transparent))))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent, VodTheme.Background))))
                Column(
                    Modifier.align(Alignment.BottomStart)
                        .padding(start = if (compact) 24.dp else 40.dp, end = if (compact) 24.dp else 0.dp, bottom = if (compact) 24.dp else 36.dp)
                        .widthIn(max = 620.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        item.title, style = textStyle(if (compact) 28.sp else 42.sp, FontWeight.Bold, VodTheme.Label),
                        maxLines = if (compact || height < VodMetrics.HeroTwoLineMin) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        metaLine(item), style = textStyle(16.sp, FontWeight.Medium, VodTheme.Secondary), maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // Kısa afişte özet gizlenir (başlık + düğmeler sığsın).
                    if (height >= 300.dp) item.overview?.let {
                        Text(it, style = textStyle(16.sp, FontWeight.Normal, VodTheme.Secondary), maxLines = if (compact) 2 else 3, overflow = TextOverflow.Ellipsis)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 6.dp)) {
                        TvButton("Oynat", { onPlay(item) }, icon = Icons.Rounded.PlayArrow, primary = true)
                        TvButton("Detay", { onDetail(item) }, icon = Icons.Rounded.Info)
                    }
                }
            }
        }
        if (items.size > 1) {
            Row(
                // Sağ üstte: sağ alttaki yüzen mini oynatıcı noktaları örtmesin.
                Modifier.align(Alignment.TopEnd).padding(end = 24.dp, top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items.indices.forEach { i ->
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).clickable { index = i; touch++ },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(if (i == safe) 10.dp else 8.dp).clip(CircleShape)
                                .background(if (i == safe) Color.White else Color.White.copy(alpha = 0.35f)),
                        )
                    }
                }
            }
        }
    }
}


/** Resmî ücretsiz platformlar (Türk dizileri): uygulama içi tarayıcıda platformun kendi sitesini açar. */
@Composable
private fun FreePlatformRow(cardW: androidx.compose.ui.unit.Dp) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text("Türk Dizileri · Resmî Ücretsiz Platformlar", style = textStyle(22.sp, FontWeight.Bold, VodTheme.Label))
            Text(
                "Kanalların kendi sitelerinde ücretsiz yayınladığı bölümler · uygulama içinde tam sayfa açılır",
                style = textStyle(14.sp, FontWeight.Medium, VodTheme.Tertiary),
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(FreePlatforms.ALL, key = { it.url }) { p ->
                val c = Color(p.color)
                Column(
                    Modifier.width(cardW * 1.4f).height(128.dp).clip(RoundedCornerShape(18.dp))
                        .background(Brush.linearGradient(listOf(c, c.copy(alpha = 0.55f), Color(0xFF14161B))))
                        .clickable { com.bivaydi.premium.feature.media.web.BrowserRequests.open(p.url) }
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(p.name, style = textStyle(26.sp, FontWeight.Bold, Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(p.note, style = textStyle(14.sp, FontWeight.Medium, Color.White.copy(alpha = 0.85f)), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
