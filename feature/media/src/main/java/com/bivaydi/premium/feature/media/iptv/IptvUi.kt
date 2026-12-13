package com.bivaydi.premium.feature.media.iptv

import android.content.Context
import android.media.AudioManager
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.CupertinoSlider
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.ui.glass
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.PaneTokens
import androidx.compose.foundation.layout.BoxWithConstraints
import com.bivaydi.premium.core.vehicle.DrivingSafetyPolicy
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlinx.coroutines.delay

/** tvOS koyu cam belirteçleri (IPTV katmanları; gece/gündüz fark etmeksizin video üstünde koyu). */
internal object IptvGlass {
    // 2026-12 yenileme: TV/Film ekranları ortak katmanlı koyu sistemden (CarTokens) beslenir; ayrı renk ailesi yok.
    val Fill = com.bivaydi.premium.core.ui.CarTokens.SurfaceCard.copy(alpha = 0.72f)
    val FillStrong = com.bivaydi.premium.core.ui.CarTokens.SurfaceCard.copy(alpha = 0.90f)
    val Edge = com.bivaydi.premium.core.ui.CarTokens.BorderSubtle
    val Label = com.bivaydi.premium.core.ui.CarTokens.TextPrimary
    val Secondary = com.bivaydi.premium.core.ui.CarTokens.TextSecondary
    val Tertiary = Color(0x66EBEBF5)
    val Accent = com.bivaydi.premium.core.ui.CarTokens.AccentPrimary
    val Star = Color(0xFFFFD60A)
    val Warn = com.bivaydi.premium.core.ui.CarTokens.AccentWarning
}

/** Cam katman: ortak Liquid Glass ([com.bivaydi.premium.core.ui.glass]) — video üstünde "berrak", panelde "kalın". */
internal fun Modifier.iptvGlass(corner: Dp, strong: Boolean = false): Modifier = glass(
    com.bivaydi.premium.core.ui.ApplePalette.Dark, corner,
    if (strong) com.bivaydi.premium.core.ui.GlassLevel.Thick else com.bivaydi.premium.core.ui.GlassLevel.Clear,
    fill = if (strong) IptvGlass.FillStrong else IptvGlass.Fill,
)

/** Sürüş güvenliği: koşul [DrivingSafetyPolicy]'de (Tüm sürüş kilitlerini kaldır anahtarı da orada). Burada değiştirilmez. */
fun iptvVideoAllowed(state: VehicleState): Boolean = DrivingSafetyPolicy.isVideoAllowed(
    source = state.snapshot.source,
    gear = state.snapshot.gear,
    oemSpeedKmh = state.snapshot.oemSpeedKmh,
    gpsSpeedKmh = state.gps?.speedKmh,
    gpsFixAgeMs = state.gpsFixAgeMs,
)

/**
 * Oynatıcının görüntü yüzeyi (paylaşılan [com.bivaydi.premium.feature.media.player.PlayerVideoSurface]). Her kap kendi TextureView'ini bağlar; tek oynatıcı son bağlanana çizer (akış yeniden
 * yüklenmez). TextureView: yuvarlak köşe kırpma, sürükleme ve saydamlık Compose ile uyumlu (SurfaceView değil).
 * [videoVisible] false ise görüntü katmanı tamamen saydamlaşır (oynatma ve ses sürer; geri açılınca anında görünür).
 */
@Composable
internal fun IptvVideoSurface(controller: IptvPlayerController, aspect: Float, videoVisible: Boolean, modifier: Modifier = Modifier) =
    com.bivaydi.premium.feature.media.player.PlayerVideoSurface(controller.media, aspect, videoVisible, modifier)

/**
 * Sürüşte video kapalı: görüntünün üstünde sakin, opak cam kart. Ses sürer; siyah yanıp sönme yok
 * (oynatıcı aynı kalır, izin dönünce görüntü anında açılır).
 * Boyuta uyar: büyük kart (≥640×340dp), dar bölmede orta kart (başlık [PaneTokens.PlaceholderTitle], çok darda
 * [PaneTokens.PlaceholderTitleMin]; kısa alanda açıklama gizlenir), çok küçükte tek satırlık hap — metin kırpılmaz.
 */
@Composable
internal fun VideoLockedCard(compact: Boolean, modifier: Modifier = Modifier) {
    BoxWithConstraints(
        modifier.background(Brush.verticalGradient(listOf(Color(0xFF10131A), Color(0xFF07080B)))),
        contentAlignment = Alignment.Center,
    ) {
        val tier = when {
            compact || maxHeight < 150.dp || maxWidth < 300.dp -> 0
            maxWidth >= 640.dp && maxHeight >= 340.dp -> 2
            else -> 1
        }
        when (tier) {
            0 -> Row(
                Modifier.widthIn(max = maxWidth - 16.dp).iptvGlass(16.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.VideocamOff, null, tint = IptvGlass.Warn, modifier = Modifier.size(20.dp))
                Column {
                    Text("Video yalnız P'de", style = textStyle(14.sp, FontWeight.SemiBold, IptvGlass.Label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Ses devam ediyor", style = textStyle(14.sp, FontWeight.Medium, IptvGlass.Secondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            1 -> {
                val small = maxWidth < 420.dp || maxHeight < 220.dp
                Column(
                    Modifier.widthIn(max = maxWidth - 32.dp).iptvGlass(24.dp).padding(horizontal = 24.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(IptvGlass.Warn.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.VideocamOff, null, tint = IptvGlass.Warn, modifier = Modifier.size(24.dp)) }
                    Text(
                        "Video yalnız P'de · Ses devam ediyor",
                        style = textStyle(if (small) PaneTokens.PlaceholderTitleMin else PaneTokens.PlaceholderTitle, FontWeight.SemiBold, IptvGlass.Label),
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (this@BoxWithConstraints.maxHeight >= 200.dp) Text(
                        "Park edince görüntü kaldığı yerden açılır.",
                        style = textStyle(MinLabelSize, FontWeight.Medium, IptvGlass.Secondary),
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            else -> Column(
                Modifier.iptvGlass(32.dp).padding(horizontal = 40.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier.size(72.dp).clip(CircleShape).background(IptvGlass.Warn.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.VideocamOff, null, tint = IptvGlass.Warn, modifier = Modifier.size(36.dp)) }
                Text(
                    "Video yalnız P'de · Ses devam ediyor",
                    style = textStyle(24.sp, FontWeight.SemiBold, IptvGlass.Label), textAlign = TextAlign.Center, maxLines = 2,
                )
                Text(
                    "Park edince görüntü kaldığı yerden açılır.",
                    style = textStyle(16.sp, FontWeight.Medium, IptvGlass.Secondary), textAlign = TextAlign.Center, maxLines = 2,
                )
            }
        }
    }
}

/** Yumuşak yükleme göstergesi: ince dönen yay (tvOS etkinlik göstergesi hissi). */
@Composable
internal fun SoftSpinner(size: Dp = 48.dp, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "iptvSpin")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart), label = "a")
    Canvas(modifier.size(size).graphicsLayer { rotationZ = angle }) {
        val sw = this.size.minDimension * 0.08f
        val inset = sw / 2
        drawArc(
            color = Color.White.copy(alpha = 0.16f), startAngle = 0f, sweepAngle = 360f, useCenter = false,
            topLeft = Offset(inset, inset), size = Size(this.size.width - sw, this.size.height - sw), style = Stroke(sw),
        )
        drawArc(
            color = Color.White.copy(alpha = 0.85f), startAngle = 0f, sweepAngle = 90f, useCenter = false,
            topLeft = Offset(inset, inset), size = Size(this.size.width - sw, this.size.height - sw),
            style = Stroke(sw, cap = StrokeCap.Round),
        )
    }
}

/** Kanal logosu (önbellekten / arka planda); yoksa baş harf rozeti. */
@Composable
internal fun ChannelLogo(channel: IptvChannel?, size: Dp, modifier: Modifier = Modifier) {
    val url = channel?.logo
    val img by produceState(IptvLogoCache.peek(url), url) { value = IptvLogoCache.load(url) }
    val shape = RoundedCornerShape(size * 0.24f)
    Box(
        modifier.size(size).clip(shape).background(Color(0xFF222630)).border(1.dp, IptvGlass.Edge, shape),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = img
        if (bmp != null) {
            Image(bmp, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(size * 0.12f))
        } else {
            val initials = channel?.name?.split(' ')?.filter { it.isNotBlank() }?.take(2)
                ?.joinToString("") { it.take(1).uppercase() }.orEmpty().ifEmpty { "TV" }
            Text(initials, style = textStyle((size.value * 0.32f).sp, FontWeight.Bold, IptvGlass.Secondary), maxLines = 1)
        }
    }
}

/** Kanal bilgi şeridi: logo + ad + kategori (kanal değişince 3 sn görünür). */
@Composable
internal fun ChannelInfoStrip(channel: IptvChannel, modifier: Modifier = Modifier) {
    Row(
        modifier.iptvGlass(24.dp).padding(start = 14.dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ChannelLogo(channel, 56.dp)
        Column {
            Text(
                channel.name, style = textStyle(24.sp, FontWeight.SemiBold, IptvGlass.Label),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 420.dp),
            )
            Text(channel.category.label, style = textStyle(16.sp, FontWeight.Medium, IptvGlass.Secondary), maxLines = 1)
        }
    }
}

/** Medya ses düzeyi (ünitenin kendi medya akışı; araca komut değil). Açıkken 1 sn'de bir dışarıdan değişim okunur. */
@Composable
internal fun VolumeSlider(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val am = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val max = remember { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var vol by remember { mutableFloatStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            if (!dragging) vol = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
        }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Rounded.VolumeDown, "Ses", tint = IptvGlass.Secondary, modifier = Modifier.size(26.dp))
        CupertinoSlider(
            value = vol,
            onValueChange = { v ->
                dragging = true
                vol = v
                val idx = v.toInt().coerceIn(0, max)
                if (idx != am.getStreamVolume(AudioManager.STREAM_MUSIC)) {
                    runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, idx, 0) }
                }
            },
            range = 0f..max.toFloat(),
            onFinished = { dragging = false },
            modifier = Modifier.weight(1f),
        )
        Icon(Icons.Rounded.VolumeUp, null, tint = IptvGlass.Secondary, modifier = Modifier.size(26.dp))
    }
}

/** Yuvarlak cam düğme (tvOS): ≥56dp hedef. */
@Composable
internal fun GlassIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = IptvGlass.Label,
    filled: Boolean = false,
) {
    Box(
        modifier.size(size).clip(CircleShape)
            .background(if (filled) Color.White.copy(alpha = 0.92f) else IptvGlass.Fill)
            .border(1.dp, IptvGlass.Edge, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = if (filled) Color.Black else tint, modifier = Modifier.size(size * 0.46f)) }
}

/** Cam kapsül çip (kategori / sekme). */
@Composable
internal fun GlassChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier.clip(shape)
            .background(if (selected) Color.White.copy(alpha = 0.92f) else IptvGlass.Fill)
            .border(1.dp, IptvGlass.Edge, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = textStyle(16.sp, FontWeight.SemiBold, if (selected) Color.Black else IptvGlass.Label), maxLines = 1)
    }
}
