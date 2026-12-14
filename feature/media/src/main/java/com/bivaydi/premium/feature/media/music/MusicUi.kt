package com.bivaydi.premium.feature.media.music

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.ButtonRole
import com.bivaydi.premium.core.ui.GlassLevel
import com.bivaydi.premium.core.ui.IconSize
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.Radius
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.SecondaryTouchTarget
import com.bivaydi.premium.core.ui.Space
import com.bivaydi.premium.core.ui.StatusBadge
import com.bivaydi.premium.core.ui.StatusGlyph
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.TypeScale
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.glass
import com.bivaydi.premium.core.ui.styledButton
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.feature.media.NowPlaying
import com.bivaydi.premium.feature.media.PlaybackClock
import kotlinx.coroutines.delay

/** Müzik uygulamasının ölçüleri (belirteçlerden türetilir; ekranlara sabit serpiştirilmez). */
internal object MusicTokens {
    val RailWidth: Dp = 232.dp
    val RailCompact: Dp = 96.dp
    val RowHeight: Dp = 72.dp
    val RowArt: Dp = 48.dp
    val ShelfArt: Dp = 168.dp
    val GridMin: Dp = 184.dp
    val QuickTileHeight: Dp = 80.dp
    val MiniHeight: Dp = 96.dp
    val PlayLarge: Dp = 96.dp
    val SkipLarge: Dp = 72.dp
    val ToggleLarge: Dp = TouchTarget
    /** Kapak yer tutucusu (kapak yoksa): paletten iki renk, içerik adına göre sabit. */
    fun placeholder(seed: String, colors: List<Color>): Pair<Color, Color> {
        val h = (seed.hashCode() and 0x7fffffff)
        return colors[h % colors.size] to colors[(h / 7 + 1) % colors.size]
    }
}

/** Kapak (bit eşlem) ya da renkli nota yer tutucusu. */
@Composable
internal fun ArtBox(bitmap: Bitmap?, seed: String, modifier: Modifier, corner: Dp = Radius.Small, round: Boolean = false) {
    val p = LocalApplePalette.current
    val shape = if (round) CircleShape else RoundedCornerShape(corner)
    val (a, b) = remember(seed, p) { MusicTokens.placeholder(seed, listOf(p.indigo, p.pink, p.blue, p.purple, p.teal)) }
    val img = remember(bitmap) { bitmap?.let { runCatching { it.asImageBitmap() }.getOrNull() } }
    Box(
        modifier.clip(shape).background(Brush.linearGradient(listOf(a, b))),
        contentAlignment = Alignment.Center,
    ) {
        if (img != null) Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.fillMaxSize(0.42f))
    }
}

@Composable
internal fun LocalArt(uri: String?, seed: String, modifier: Modifier, corner: Dp = Radius.Small, px: Int = 192, round: Boolean = false) {
    ArtBox(rememberLocalArt(uri, px), seed, modifier, corner, round)
}

/** Bölüm başlığı (Title) + isteğe bağlı sağ eylem. */
@Composable
internal fun SectionTitle(title: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    val p = LocalApplePalette.current
    Row(modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = TypeScale.title(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (trailing != null) Row(horizontalArrangement = Arrangement.spacedBy(Space.S1), verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

/** Sayfa başlığı (LargeTitle) + sağ eylemler. */
@Composable
internal fun PageTitle(title: String, trailing: (@Composable RowScope.() -> Unit)? = null) {
    val p = LocalApplePalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = TouchTarget), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = TypeScale.largeTitle(p.label), maxLines = 1, modifier = Modifier.weight(1f))
        if (trailing != null) Row(horizontalArrangement = Arrangement.spacedBy(Space.S1), verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

/**
 * Parça satırı (72dp): kapak · başlık/sanatçı · süre · (sürüşte değilse) Beğen + Sıraya ekle.
 * [current] → başlık mavi (çalan parça).
 */
@Composable
internal fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    current: Boolean = false,
    driving: Boolean = false,
    favorite: Boolean = false,
    onFavorite: (() -> Unit)? = null,
    onQueue: (() -> Unit)? = null,
    showArt: Boolean = true,
    index: Int? = null,
) {
    val p = LocalApplePalette.current
    Row(
        Modifier.fillMaxWidth().height(MusicTokens.RowHeight)
            .styledButton(ButtonRole.Ghost, RoundedCornerShape(Radius.Control), onClick)
            .padding(horizontal = Space.S1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S2),
    ) {
        if (index != null) {
            Text("$index", style = textStyle(TypeScale.Callout, FontWeight.Medium, p.secondaryLabel), textAlign = TextAlign.End, modifier = Modifier.width(32.dp), maxLines = 1)
        } else if (showArt) {
            LocalArt(track.uri, track.album, Modifier.size(MusicTokens.RowArt))
        }
        Column(Modifier.weight(1f)) {
            Text(track.title, style = textStyle(TypeScale.Headline, FontWeight.SemiBold, if (current) p.blue else p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${track.artist} · ${track.album}", style = TypeScale.footnote(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (track.durationMs > 0) Text(MusicLogic.clock(track.durationMs), style = TypeScale.footnote(p.secondaryLabel), maxLines = 1)
        if (!driving) {
            if (onFavorite != null) {
                RoundIconButton(
                    if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    if (favorite) "Beğenilerden çıkar" else "Beğen", onFavorite, size = SecondaryTouchTarget,
                    tint = if (favorite) p.pink else null,
                )
            }
            if (onQueue != null) RoundIconButton(Icons.Rounded.PlaylistAdd, "Sıraya ekle", onQueue, size = SecondaryTouchTarget)
        }
    }
}

/** Genel liste satırı (sanatçı, klasör, liste, Spotify öğesi). */
@Composable
internal fun ListRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    badge: String? = null,
) {
    val p = LocalApplePalette.current
    Row(
        Modifier.fillMaxWidth().height(MusicTokens.RowHeight)
            .styledButton(ButtonRole.Ghost, RoundedCornerShape(Radius.Control), onClick)
            .padding(horizontal = Space.S1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S2),
    ) {
        leading()
        Column(Modifier.weight(1f)) {
            Text(title, style = TypeScale.headline(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, style = TypeScale.footnote(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (badge != null) StatusBadge(badge, p.green)
        trailing?.invoke()
    }
}

/** Kare kapak + başlık + alt başlık (raf ve ızgara). */
@Composable
internal fun CoverTile(title: String, subtitle: String, art: Bitmap?, seed: String, onClick: () -> Unit, modifier: Modifier = Modifier, round: Boolean = false) {
    val p = LocalApplePalette.current
    Column(
        modifier.styledButton(ButtonRole.Ghost, RoundedCornerShape(Radius.Card), onClick).padding(Space.S1),
        verticalArrangement = Arrangement.spacedBy(Space.Half),
    ) {
        ArtBox(art, seed, Modifier.fillMaxWidth().aspectRatio(1f), Radius.CardCompact, round)
        Text(title, style = TypeScale.headline(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = Space.Half))
        Text(subtitle, style = TypeScale.footnote(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun AlbumTile(album: Album, onClick: () -> Unit, modifier: Modifier = Modifier) {
    CoverTile(album.title, album.artist, rememberLocalArt(album.cover.uri, 320), album.title, onClick, modifier)
}

/** Hızlı seçim (Ana Sayfa 3 sütun): yatay cam satır, kapak solda. */
@Composable
internal fun QuickTile(title: String, subtitle: String, art: Bitmap?, seed: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    Row(
        modifier.height(MusicTokens.QuickTileHeight)
            .glass(p, Radius.Control, GlassLevel.Regular)
            .styledButton(ButtonRole.Ghost, RoundedCornerShape(Radius.Control), onClick)
            .padding(end = Space.S2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S2),
    ) {
        ArtBox(art, seed, Modifier.fillMaxHeightSquare(), 0.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = TypeScale.headline(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = TypeScale.footnote(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun Modifier.fillMaxHeightSquare(): Modifier = this.size(MusicTokens.QuickTileHeight)

/** Boş / izin durumu: simge → başlık → açıklama → eylemler. */
@Composable
internal fun EmptyState(icon: ImageVector, tint: Color, title: String, body: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    val p = LocalApplePalette.current
    Column(
        modifier.padding(Space.S4),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.S2, Alignment.CenterVertically),
    ) {
        StatusGlyph(icon, tint, 88.dp)
        Text(title, style = TypeScale.title(p.label), textAlign = TextAlign.Center, maxLines = 2)
        Text(body, style = TypeScale.body(p.secondaryLabel), textAlign = TextAlign.Center, maxLines = 4, modifier = Modifier.widthIn(max = 640.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = Space.S1), content = actions)
    }
}

/** Cam kart (Kaynaklar, kurulum). */
@Composable
internal fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalApplePalette.current
    Column(modifier.glass(p, Radius.Card, GlassLevel.Regular).padding(Space.S3), verticalArrangement = Arrangement.spacedBy(Space.S2), content = content)
}

/** Kart içi küçük büyük-harf etiket. */
@Composable
internal fun Eyebrow(text: String, color: Color? = null) {
    val p = LocalApplePalette.current
    Text(text.uppercase(), style = eyebrow(TypeScale.Eyebrow, color ?: p.secondaryLabel), maxLines = 1)
}

/** Çalarken yarım saniyede bir ilerleyen elapsedRealtime. */
@Composable
internal fun rememberTicker(playing: Boolean): Long {
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(playing) {
        now = android.os.SystemClock.elapsedRealtime()
        while (playing) { delay(500); now = android.os.SystemClock.elapsedRealtime() }
    }
    return now
}

/**
 * Mini oynatıcı (Müzik'in altında): hangi kaynak çalıyorsa (NowPlaying). Kapak + başlık + kaynak rozeti +
 * Önceki 64 · Oynat 72 · Sonraki 64. Dokununca birleşik Şimdi Çalınıyor. Çalan yoksa çizilmez.
 */
@Composable
internal fun MiniPlayer(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val np by NowPlaying.state.collectAsState()
    val s = np?.takeIf { it.title.isNotBlank() } ?: return
    val now = rememberTicker(s.playing)
    val frac = if (s.durationMs > 0) {
        PlaybackClock.positionAt(s.positionMs, s.positionAtMs, s.playing, s.speed, s.durationMs, now).toFloat() / s.durationMs
    } else 0f
    Box(modifier.height(MusicTokens.MiniHeight).glass(p, Radius.Sheet, GlassLevel.Thick)) {
        Row(
            Modifier.fillMaxSize().styledButton(ButtonRole.Ghost, RoundedCornerShape(Radius.Sheet), onOpen).padding(horizontal = Space.S2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.S2),
        ) {
            ArtBox(s.art, s.album.ifBlank { s.title }, Modifier.size(64.dp), Radius.Small)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S1)) {
                    Text(s.title, style = TypeScale.headline(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    SourceBadge(sourceOf(s), s.appLabel)
                }
                Text(s.artist, style = TypeScale.footnote(p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            RoundIconButton(Icons.Rounded.SkipPrevious, "Önceki", { NowPlaying.previous() }, size = TouchTarget)
            RoundIconButton(
                if (s.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (s.playing) "Duraklat" else "Oynat",
                { NowPlaying.playPause() }, size = 72.dp, filled = true,
            )
            RoundIconButton(Icons.Rounded.SkipNext, "Sonraki", { NowPlaying.next() }, size = TouchTarget)
        }
        // İnce ilerleme çizgisi (alt kenar, iç boşluk içinde).
        Box(Modifier.align(Alignment.BottomStart).padding(horizontal = Space.S4).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(p.fill)) {
            Box(Modifier.fillMaxWidth(frac.coerceIn(0f, 1f)).height(3.dp).background(p.blue))
        }
    }
}

/** Kaynak rozeti (Yerel / Spotify / YT Music / uygulama adı). Renkler anlam taşımaz: yeşil yalnız Spotify bağlantısı. */
@Composable
internal fun SourceBadge(kind: MusicSourceKind, appLabel: String?) {
    val p = LocalApplePalette.current
    when (kind) {
        MusicSourceKind.LOCAL -> StatusBadge(kind.label, p.blue)
        MusicSourceKind.SPOTIFY -> StatusBadge(kind.label, p.green)
        MusicSourceKind.YT_MUSIC -> StatusBadge(kind.label, p.pink)
        MusicSourceKind.OTHER -> StatusBadge(appLabel ?: kind.label, p.gray)
    }
}

@Composable
internal fun rememberFavoriteSet(): Set<String> {
    val h by MusicHistory.state.collectAsState()
    return remember(h.favorites) { h.favorites.toHashSet() }
}

@Composable
internal fun rememberCurrentUri(): String? {
    val s by MusicPlayer.state.collectAsState()
    return s.current?.uri
}

/** Kitaplık: Toast yardımcıları. */
@Composable
internal fun rememberToaster(): (String) -> Unit {
    val ctx = LocalContext.current
    return remember(ctx) { { msg: String -> android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show() } }
}

/** Simge boyutu kısayolu (cam satırlarda). */
internal val RowIcon: Dp get() = IconSize.Row
