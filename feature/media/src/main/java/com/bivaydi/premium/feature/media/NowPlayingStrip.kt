package com.bivaydi.premium.feature.media

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.NowPlayingTokens
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.secondaryStyle
import com.bivaydi.premium.core.ui.titleStyle

/**
 * Yüzen yatay "Şimdi Çalınıyor" şeridi (Kokpit haritasının altı): kapak · uygulama / başlık / sanatçı · kontroller.
 * Tek satırlık metinler üç noktayla kısalır; yükseklik çağırandan (≈88–96dp; kontroller 56/64/56dp).
 * Durumlar: çalıyor (oturum ya da "Spotify" rozetli yayın) / erişim yok + Spotify kurulu ("Cihaz yayın durumu" ipucu,
 * medya tuşlu kontroller) / erişim yok + Spotify yok ("Erişim ver") / çalan yok (kontroller medya tuşuyla).
 * Ayrıntılı yönlendirme (Spotify'ı aç, tam erişim) şeride dokununca açılan Medya ekranındaki kartta.
 */
@Composable
fun NowPlayingStrip(modifier: Modifier = Modifier, onOpenMedia: (() -> Unit)? = null) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    val ctx = LocalContext.current
    val np by NowPlaying.state.collectAsState()
    val s = np?.takeIf { it.title.isNotBlank() }
    val hasAccess = NowPlaying.hasAccess(ctx)
    val spotify = rememberSpotifyInstalled()
    val needsAccessCta = s == null && !hasAccess && !spotify
    val art = s?.art
    val artImage = remember(art) { art?.let { runCatching { it.asImageBitmap() }.getOrNull() } }
    val playing = s?.playing == true

    BoxWithConstraints(
        modifier.appleMaterial(p, m.cardCorner)
            .then(if (onOpenMedia != null) Modifier.clickable(onClick = onOpenMedia) else Modifier)
            .padding(horizontal = m.gutter, vertical = 10.dp),
    ) {
    // 2026-12: dar hücrede (widget 2×1) metin sıkışmasın — kapak en çok [NowPlayingTokens.StripArtMax], "Erişim ver"
    // kapsülü ve ileri/geri gizlenir (karta dokununca Medya ekranındaki ayrıntılı kart açılır); yalnız Oynat kalır.
    val narrow = maxWidth < NowPlayingTokens.StripFullMinWidth
    Row(
        Modifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(m.gutter),
    ) {
        Box(
            Modifier.heightIn(max = NowPlayingTokens.StripArtMax).fillMaxHeight().aspectRatio(1f).clip(RoundedCornerShape(m.innerCorner - 4.dp))
                .background(if (s != null) Brush.linearGradient(listOf(p.pink, p.indigo, p.blue)) else Brush.linearGradient(listOf(p.fill, p.fill))),
            contentAlignment = Alignment.Center,
        ) {
            if (artImage != null) {
                Image(artImage, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Rounded.MusicNote, null, tint = if (s != null) Color.White else p.tertiaryLabel, modifier = Modifier.fillMaxSize(0.45f))
            }
        }
        Column(Modifier.weight(1f)) {
            SourceRow(s, hasAccess = true, showLink = false, labelSize = m.labelSize)
            val (title, body) = if (s != null) s.title to s.artist else idleTexts(hasAccess, spotify, long = false)
            Text(title, style = m.titleStyle(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(body.ifBlank { " " }, style = m.secondaryStyle(p.secondaryLabel), maxLines = if (narrow) 2 else 1, overflow = TextOverflow.Ellipsis)
        }
        if (needsAccessCta) {
            if (!narrow) PillButton("Erişim ver", { NowPlaying.openAccessSettings(ctx) }, primary = true, modifier = Modifier.height(m.secondaryTarget))
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!narrow) RoundIconButton(Icons.Rounded.SkipPrevious, "Önceki", { NowPlaying.previous() }, size = m.secondaryTarget)
                RoundIconButton(
                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (playing) "Duraklat" else "Oynat",
                    { NowPlaying.playPause() },
                    size = TouchTarget, filled = true,
                )
                if (!narrow) RoundIconButton(Icons.Rounded.SkipNext, "Sonraki", { NowPlaying.next() }, size = m.secondaryTarget)
            }
        }
    }
    }
}
