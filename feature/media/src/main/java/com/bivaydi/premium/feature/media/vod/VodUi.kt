package com.bivaydi.premium.feature.media.vod

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.feature.media.iptv.IptvGlass

/** Apple TV+ koyu sahne belirteçleri. */
internal object VodTheme {
    val Background = Color(0xFF07080B)
    val Card = Color(0xFF161922)
    val Label = IptvGlass.Label
    val Secondary = IptvGlass.Secondary
    val Tertiary = IptvGlass.Tertiary
    val Edge = IptvGlass.Edge
    val Accent = IptvGlass.Accent
    val Star = IptvGlass.Star
    val Watched = Color(0xFF30D158)
}

/**
 * Film & Dizi yerleşim ölçüleri: alt dock + araç kontrol çubuğu açıkken içerik alanı kısalır (≈ 400–520dp); afiş ve
 * ayrıntı başlığı kalan yüksekliğe sığdırılır, liste sonunda yüzen mini oynatıcı (180dp + 24dp kenar) kadar pay bırakılır.
 */
internal object VodMetrics {
    val SearchRowPadding: Dp = 8.dp
    /** Mini oynatıcı yüksekliği + kenar + nefes payı. */
    val ListBottomReserve: Dp = 220.dp
    /** Kahraman afiş: tercih edilen yükseklik (geniş / dar) ve liste alanına oranı. */
    val HeroWide: Dp = 420.dp
    val HeroNarrow: Dp = 360.dp
    val HeroMin: Dp = 240.dp
    const val HeroFraction = 0.82f
    /** Bu yükseklikten kısa afişte başlık tek satır, özet gizli. */
    val HeroTwoLineMin: Dp = 320.dp
    /** Ayrıntı başlığı: tercih / en az yükseklik ve görünür alana oranı; afiş (poster) genişliği. */
    val DetailHeader: Dp = 520.dp
    val DetailHeaderMin: Dp = 300.dp
    const val DetailHeaderFraction = 0.92f
    val DetailPoster: Dp = 220.dp

    fun heroHeight(listHeight: Dp, wide: Boolean): Dp {
        val pref = if (wide) HeroWide else HeroNarrow
        return minOf(pref, listHeight * HeroFraction).coerceAtLeast(minOf(HeroMin, listHeight))
    }

    fun detailHeader(viewport: Dp): Dp =
        minOf(DetailHeader, viewport * DetailHeaderFraction).coerceAtLeast(minOf(DetailHeaderMin, viewport))
}

/** Basınca yay ile hafif küçülen tıklanabilir alan (tvOS odak hissi). */
@Composable
internal fun Modifier.springClick(onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.95f else 1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow), label = "press",
    )
    return this.graphicsLayer { scaleX = scale; scaleY = scale }.clickable(interactionSource = src, indication = null, onClick = onClick)
}

/** Görsel ya da (yoksa) başlıklı degrade yer tutucu. */
@Composable
internal fun VodImage(url: String?, targetPx: Int, fallbackTitle: String, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val img = rememberVodImage(url, targetPx)
    Box(modifier, contentAlignment = Alignment.Center) {
        if (img != null) {
            Image(img, null, contentScale = contentScale, modifier = Modifier.fillMaxSize())
        } else {
            val hue = (fallbackTitle.hashCode() and 0xFFFFFF)
            val c1 = Color(0xFF000000.toInt() or (hue and 0x3F3F3F) or 0x101828)
            Box(
                Modifier.fillMaxSize().background(Brush.linearGradient(listOf(c1, Color(0xFF0B0D12)))),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    fallbackTitle, style = textStyle(18.sp, FontWeight.SemiBold, VodTheme.Secondary), textAlign = TextAlign.Center,
                    maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(14.dp),
                )
            }
        }
    }
}

/** İnce ilerleme çubuğu (Kaldığın yerden / bölüm). */
@Composable
internal fun ProgressLine(fraction: Float, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    Box(modifier.height(height).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.22f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).clip(RoundedCornerShape(50)).background(Color.White))
    }
}

/** 2:3 afiş kartı: cam kenar, yay basma, alt satırda ad; yarım kalmışsa ilerleme, izlendiyse yeşil tik. */
@Composable
internal fun PosterCard(
    item: VodItem,
    width: Dp,
    onClick: () -> Unit,
    progress: Float? = null,
    watched: Boolean = false,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.width(width).springClick(onClick), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).background(VodTheme.Card).border(1.dp, VodTheme.Edge, shape)) {
            VodImage(item.posterUrl ?: item.backdropUrl, POSTER_PX, item.title, Modifier.fillMaxSize())
            if (progress != null) {
                ProgressLine(progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp))
            }
            if (watched) {
                Icon(
                    Icons.Rounded.CheckCircle, "İzlendi", tint = VodTheme.Watched,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
                )
            }
        }
        Text(item.title, style = textStyle(15.sp, FontWeight.SemiBold, VodTheme.Label), maxLines = 1, overflow = TextOverflow.Ellipsis)
        val sub = listOfNotNull(item.year?.toString(), item.genres.firstOrNull()?.label, if (item.kind == VodKind.SERIES) "Dizi" else null)
        if (sub.isNotEmpty()) {
            Text(sub.joinToString(" · "), style = textStyle(14.sp, FontWeight.Medium, VodTheme.Tertiary), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Apple TV düğmesi: birincil beyaz dolgu / ikincil cam; ≥64dp. */
@Composable
internal fun TvButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier.heightIn(min = 64.dp).clip(shape)
            .background(if (primary) Color.White.copy(alpha = 0.94f) else IptvGlass.Fill)
            .border(1.dp, if (primary) Color.Transparent else VodTheme.Edge, shape)
            .springClick(onClick)
            .padding(horizontal = 26.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, null, tint = if (primary) Color.Black else VodTheme.Label, modifier = Modifier.size(26.dp))
        Text(label, style = textStyle(18.sp, FontWeight.SemiBold, if (primary) Color.Black else VodTheme.Label), maxLines = 1)
    }
}

/** Seçilebilir kapsül çip (süzgeçler, sezonlar). */
@Composable
internal fun TvChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier.height(52.dp).clip(shape)
            .background(if (selected) Color.White.copy(alpha = 0.92f) else IptvGlass.Fill)
            .border(1.dp, VodTheme.Edge, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = textStyle(16.sp, FontWeight.SemiBold, if (selected) Color.Black else VodTheme.Label), maxLines = 1) }
}

/** "1968 · 1 sa 36 dk · ★ 7,8 · Korku, Klasik" */
internal fun metaLine(item: VodItem): String = listOfNotNull(
    item.year?.toString(),
    if (item.kind == VodKind.SERIES) "Dizi" else com.bivaydi.premium.feature.media.player.TrackLabels.runtime(item.runtimeMin),
    item.rating?.let { "★ " + String.format(java.util.Locale("tr"), "%.1f", it) },
    item.genres.take(3).joinToString(", ") { it.label }.ifEmpty { null },
).joinToString(" · ")
