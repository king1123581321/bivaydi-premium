package com.bivaydi.premium.feature.media.player

import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.textStyle

/**
 * Paylaşılan oynatıcının görüntü yüzeyi. Her kap kendi TextureView'ini bağlar; tek oynatıcı son bağlanana çizer (akış yeniden
 * yüklenmez). TextureView: yuvarlak köşe kırpma, sürükleme ve saydamlık Compose ile uyumlu (SurfaceView değil).
 * [videoVisible] false ise görüntü katmanı tamamen saydamlaşır (oynatma ve ses sürer; geri açılınca anında görünür).
 */
@Composable
fun PlayerVideoSurface(media: MediaPlayerController, aspect: Float, videoVisible: Boolean, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        val a = aspect.takeIf { it.isFinite() && it > 0.2f } ?: (16f / 9f)
        val boxA = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else a
        val w: Dp
        val h: Dp
        if (boxA > a) { h = maxHeight; w = maxHeight * a } else { w = maxWidth; h = maxWidth / a }
        AndroidView(
            factory = { ctx -> TextureView(ctx).also { media.attachSurface(it) } },
            update = { v ->
                media.attachSurface(v)
                v.alpha = if (videoVisible) 1f else 0f
            },
            onRelease = { v -> media.detachSurface(v) },
            modifier = Modifier.size(w, h),
        )
    }
}

/** Altyazı boyutu (Ayarlar: K / O / B). */
enum class SubtitleSize(val label: String, val textSp: Int) { S("Küçük", 24), M("Orta", 32), L("Büyük", 42) }

/**
 * Altyazı katmanı: Player.Listener.onCues → Compose metni (media3-ui yok). [background] açıkken yarı saydam siyah zemin,
 * kapalıyken gölgeli beyaz metin (tvOS altyazı stili).
 */
@Composable
fun SubtitleOverlay(
    media: MediaPlayerController,
    size: SubtitleSize,
    background: Boolean,
    modifier: Modifier = Modifier,
) {
    val cues by media.cues.collectAsStateWithLifecycle()
    if (cues.isEmpty()) return
    val shadow = if (background) null else Shadow(Color.Black, Offset(0f, 2f), 6f)
    Column(
        modifier.widthIn(max = 1400.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        cues.forEach { line ->
            Text(
                line,
                style = textStyle(size.textSp.sp, FontWeight.SemiBold, Color.White).merge(TextStyle(shadow = shadow, lineHeight = (size.textSp * 1.25f).sp)),
                textAlign = TextAlign.Center,
                modifier = if (background) {
                    Modifier.background(Color(0xB3000000), RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 4.dp)
                } else Modifier,
            )
        }
    }
}
