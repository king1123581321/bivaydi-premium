package com.bivaydi.premium.feature.media.vod

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.feature.media.iptv.GlassIconButton
import com.bivaydi.premium.feature.media.iptv.IptvGlass
import com.bivaydi.premium.feature.media.iptv.SoftSpinner
import com.bivaydi.premium.feature.media.player.TrackLabels

/**
 * Ayrıntı: büyük arka plan, afiş, özet, yıl/süre/puan, oyuncular, LİSANS / emek satırı. Dizide sezon sekmeleri + bölüm listesi
 * (küçük resim, ad, süre, ilerleme çubuğu / izlendi işareti).
 */
@Composable
fun VodDetailScreen(
    controller: VodController,
    itemId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val repo = controller.repository
    val catalog by repo.catalog.collectAsStateWithLifecycle()
    val book by repo.resume.book.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)
    val item = remember(catalog, itemId) { repo.item(itemId) }

    Box(modifier.background(VodTheme.Background)) {
        if (item == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { SoftSpinner(48.dp) }
        } else {
            DetailBody(controller, item, book)
        }
        GlassIconButton(
            Icons.AutoMirrored.Rounded.ArrowBack, "Geri", 64.dp, onBack,
            modifier = Modifier.align(Alignment.TopStart).padding(20.dp),
        )
    }
}

@Composable
private fun DetailBody(controller: VodController, item: VodItem, book: ResumeBook) {
    val repo = controller.repository
    val seasons by produceState<List<VodSeason>?>(if (item.seasons.isNotEmpty()) item.seasons else null, item.id) {
        value = if (item.kind == VodKind.SERIES) runCatching { repo.seasons(item) }.getOrDefault(emptyList()) else emptyList()
    }
    var seasonIdx by rememberSaveable(item.id) { mutableStateOf(0) }
    val episodesBySeason = remember(item.id) { mutableStateMapOf<String, List<VodEpisode>>() }
    val loadErrors = remember(item.id) { mutableStateMapOf<String, Boolean>() }
    val currentSeason = seasons?.getOrNull(seasonIdx)
    LaunchedEffect(item.id, currentSeason?.id) {
        val s = currentSeason ?: return@LaunchedEffect
        if (episodesBySeason[s.id] == null) {
            val r = runCatching { repo.episodes(item, s) }
            r.getOrNull()?.let { episodesBySeason[s.id] = it } ?: run { loadErrors[s.id] = true }
        }
    }

    // Görünür alan (alt dock + araç çubuğu açıkken kısalır): başlık afişi buna sığdırılır, kırpılmaz.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    val headerH = VodMetrics.detailHeader(maxHeight)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = VodMetrics.ListBottomReserve)) {
        item(key = "header") { Header(controller, item, book, seasons, episodesBySeason, headerH) }

        if (item.kind == VodKind.SERIES) {
            item(key = "seasons") {
                val list = seasons
                Column(Modifier.padding(horizontal = 40.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when {
                        list == null -> SoftSpinner(36.dp)
                        list.isEmpty() -> Text("Sezon bilgisi alınamadı.", style = textStyle(16.sp, FontWeight.Medium, VodTheme.Secondary))
                        else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            itemsIndexed(list, key = { _, s -> s.id }) { i, s -> TvChip(s.title, i == seasonIdx) { seasonIdx = i } }
                        }
                    }
                }
            }
            val s = currentSeason
            val eps = s?.let { episodesBySeason[it.id] }
            if (s != null && eps == null) {
                item(key = "eps-loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        if (loadErrors[s.id] == true) {
                            Text("Bölümler alınamadı.", style = textStyle(16.sp, FontWeight.Medium, VodTheme.Secondary))
                        } else SoftSpinner(36.dp)
                    }
                }
            }
            if (eps != null) {
                items(eps, key = { it.id }) { ep ->
                    EpisodeRow(ep, book, onClick = { controller.play(item, ep) })
                }
            }
        }

        if (item.cast.isNotEmpty()) {
            item(key = "cast") {
                Column(Modifier.padding(horizontal = 40.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Oyuncular", style = textStyle(20.sp, FontWeight.Bold, VodTheme.Label))
                    Text(item.cast.joinToString(", "), style = textStyle(16.sp, FontWeight.Medium, VodTheme.Secondary), maxLines = 3)
                }
            }
        }
        item(key = "license") { LicenseCard(item, repo.sourceName(item.sourceId)) }
    }
    }
}

@Composable
private fun Header(
    controller: VodController,
    item: VodItem,
    book: ResumeBook,
    seasons: List<VodSeason>?,
    episodesBySeason: Map<String, List<VodEpisode>>,
    height: androidx.compose.ui.unit.Dp = VodMetrics.DetailHeader,
) {
    // Kısa alanda poster ve özet küçülür; başlık + düğmeler her zaman görünür.
    val short = height < VodMetrics.DetailHeader * 0.8f
    val posterW = minOf(VodMetrics.DetailPoster, (height - 48.dp) * (2f / 3f) * 0.82f)
    Box(Modifier.fillMaxWidth().height(height)) {
        VodImage(item.backdropUrl ?: item.posterUrl, BACKDROP_PX, "", Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x5507080B), Color(0xB307080B), VodTheme.Background))))
        Row(
            Modifier.align(Alignment.BottomStart).padding(start = 40.dp, end = 40.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            val shape = RoundedCornerShape(18.dp)
            Box(Modifier.width(posterW).aspectRatio(2f / 3f).clip(shape).border(1.dp, VodTheme.Edge, shape)) {
                VodImage(item.posterUrl ?: item.backdropUrl, POSTER_PX, item.title, Modifier.fillMaxSize())
            }
            Column(Modifier.widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(item.title, style = textStyle(if (short) 32.sp else 40.sp, FontWeight.Bold, VodTheme.Label), maxLines = if (short) 1 else 2, overflow = TextOverflow.Ellipsis)
                item.originalTitle?.let { Text(it, style = textStyle(16.sp, FontWeight.Medium, VodTheme.Tertiary), maxLines = 1) }
                Text(metaLine(item), style = textStyle(17.sp, FontWeight.Medium, VodTheme.Secondary), maxLines = 1)
                item.overview?.let {
                    Text(it, style = textStyle(17.sp, FontWeight.Normal, VodTheme.Secondary), maxLines = if (short) 2 else 5, overflow = TextOverflow.Ellipsis)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 6.dp)) {
                    if (item.kind == VodKind.MOVIE) {
                        val pos = book.positionFor(item.id)
                        if (pos > 0) {
                            TvButton("Devam Et · ${TrackLabels.formatTime(pos)}", { controller.play(item) }, icon = Icons.Rounded.PlayArrow, primary = true)
                            TvButton("Baştan Başlat", { controller.play(item, fromStart = true) }, icon = Icons.Rounded.Replay)
                        } else {
                            TvButton("Oynat", { controller.play(item) }, icon = Icons.Rounded.PlayArrow, primary = true)
                        }
                    } else {
                        val filled = seasons.orEmpty().map { s -> s.copy(episodes = episodesBySeason[s.id] ?: s.episodes) }
                        val target = EpisodeNavigator.resumeTarget(filled, book)
                        val label = when {
                            target == null -> "Oynat"
                            book.positionFor(target.id) > 0 -> "Devam Et · S${target.seasonNumber} B${target.number}"
                            else -> "Oynat · S${target.seasonNumber} B${target.number}"
                        }
                        TvButton(label, { if (target != null) controller.play(item, target) else controller.resumeItem(item) }, icon = Icons.Rounded.PlayArrow, primary = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(ep: VodEpisode, book: ResumeBook, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 8.dp).springClick(onClick),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(220.dp).aspectRatio(16f / 9f).clip(shape).background(VodTheme.Card).border(1.dp, VodTheme.Edge, shape)) {
            VodImage(ep.thumbUrl, POSTER_PX, "${ep.number}", Modifier.fillMaxSize())
            Icon(
                Icons.Rounded.PlayArrow, null, tint = Color.White,
                modifier = Modifier.align(Alignment.Center).size(44.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f)),
            )
            book.progressOf(ep.id)?.let { ProgressLine(it, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp)) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${ep.number}. ${ep.title}", style = textStyle(19.sp, FontWeight.SemiBold, VodTheme.Label),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (book.isWatched(ep.id)) Icon(Icons.Rounded.CheckCircle, "İzlendi", tint = VodTheme.Watched, modifier = Modifier.size(24.dp))
            }
            TrackLabels.runtime(ep.runtimeMin)?.let { Text(it, style = textStyle(15.sp, FontWeight.Medium, VodTheme.Tertiary)) }
            ep.overview?.let {
                Text(it, style = textStyle(15.sp, FontWeight.Normal, VodTheme.Secondary), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Lisans / emek kartı (kamu malı ya da CC atfı zorunlu bilgi). */
@Composable
private fun LicenseCard(item: VodItem, sourceName: String) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.padding(horizontal = 40.dp, vertical = 16.dp).fillMaxWidth().clip(shape).background(IptvGlass.Fill)
            .border(1.dp, VodTheme.Edge, shape).padding(18.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Verified, null, tint = VodTheme.Accent, modifier = Modifier.size(28.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "Lisans: " + (item.license ?: if (item.builtInSource()) "Kamu malı / açık lisans" else "Kendi arşivin (kişisel kullanım)"),
                style = textStyle(16.sp, FontWeight.SemiBold, VodTheme.Label),
            )
            Text(
                listOfNotNull(item.credit, "Kaynak: $sourceName").joinToString(" · "),
                style = textStyle(14.sp, FontWeight.Medium, VodTheme.Secondary), maxLines = 2,
            )
        }
    }
}

private fun VodItem.builtInSource() = sourceId == "curated" || sourceId == "archive"
