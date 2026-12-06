package com.bivaydi.premium.feature.media.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.media.iptv.GlassIconButton
import com.bivaydi.premium.feature.media.iptv.IptvGlass
import com.bivaydi.premium.feature.media.iptv.SoftSpinner
import com.bivaydi.premium.feature.media.iptv.VideoLockedCard
import com.bivaydi.premium.feature.media.iptv.iptvVideoAllowed
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val MINI_W = 320.dp
private val MINI_H = 180.dp
private val MINI_CORNER = 20.dp
private val MINI_MARGIN = 24.dp

/**
 * Uygulama içi yüzen mini oynatıcı (sistem PiP değil: etkinlik PiP'i başlatıcıyı gizlerdi). Ne çalıyorsa onu gösterir —
 * Canlı TV kanalı ya da film/bölüm — doğru başlıkla. Diğer ekranların üstünde kalır; sürüklenir, bırakınca yayla en yakın köşeye
 * oturur. Kapat (oturumu kapatır) ve Büyüt ([onExpand], içerik türüyle) düğmeleri. Sürüşte görüntü yerine kompakt cam kart, ses sürer.
 *
 * Tam ekran kaplayan bir katman olarak çağrılır; mini kartın dışındaki dokunmalar alttaki ekrana geçer. [insets] dock gibi
 * kaçınılacak kenarlar.
 */
@Composable
fun MiniPlayerOverlay(
    media: MediaPlayerController,
    vehicle: VehicleState,
    onExpand: (PlaybackKind) -> Unit,
    modifier: Modifier = Modifier,
    insets: PaddingValues = PaddingValues(0.dp),
) {
    val meta by media.nowPlaying.collectAsStateWithLifecycle()
    val st by media.state.collectAsStateWithLifecycle()
    val now = meta ?: return
    val allowed = iptvVideoAllowed(vehicle)
    val density = LocalDensity.current
    val dir = LocalLayoutDirection.current
    val scope = rememberCoroutineScope()
    // 0 sol üst · 1 sağ üst · 2 sol alt · 3 sağ alt
    var corner by rememberSaveable { mutableIntStateOf(3) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val wPx = with(density) { MINI_W.toPx() }
        val hPx = with(density) { MINI_H.toPx() }
        val left = with(density) { (MINI_MARGIN + insets.calculateStartPadding(dir)).toPx() }
        val top = with(density) { (MINI_MARGIN + insets.calculateTopPadding()).toPx() }
        val right = with(density) { (maxWidth - MINI_MARGIN - insets.calculateEndPadding(dir)).toPx() } - wPx
        val bottom = with(density) { (maxHeight - MINI_MARGIN - insets.calculateBottomPadding()).toPx() } - hPx
        fun target(c: Int) = Offset(
            if (c % 2 == 0) left else right.coerceAtLeast(left),
            if (c < 2) top else bottom.coerceAtLeast(top),
        )
        val offset = remember { Animatable(target(corner), Offset.VectorConverter) }
        // Ekran boyutu (yön) ya da kaçınılacak kenarlar değişince köşeye yeniden otur
        LaunchedEffect(maxWidth, maxHeight, left, top, right, bottom) { offset.snapTo(target(corner)) }
        val snapSpring = spring<Offset>(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
        val shape = RoundedCornerShape(MINI_CORNER)

        Box(
            Modifier
                .offset { IntOffset(offset.value.x.roundToInt(), offset.value.y.roundToInt()) }
                .size(MINI_W, MINI_H)
                .shadow(18.dp, shape)
                .clip(shape)
                .background(Color.Black)
                .border(1.dp, IptvGlass.Edge, shape)
                .pointerInput(maxWidth, maxHeight) {
                    detectDragGestures(
                        onDrag = { change, drag ->
                            change.consume()
                            scope.launch { offset.snapTo(offset.value + drag) }
                        },
                        onDragEnd = {
                            val cx = offset.value.x + wPx / 2
                            val cy = offset.value.y + hPx / 2
                            val c = (if (cy < constraints.maxHeight / 2f) 0 else 2) + (if (cx < constraints.maxWidth / 2f) 0 else 1)
                            corner = c
                            scope.launch { offset.animateTo(target(c), snapSpring) }
                        },
                        onDragCancel = { scope.launch { offset.animateTo(target(corner), snapSpring) } },
                    )
                },
        ) {
            PlayerVideoSurface(media, st.videoAspect, videoVisible = allowed, modifier = Modifier.fillMaxSize())
            if (!allowed) VideoLockedCard(compact = true, modifier = Modifier.fillMaxSize())
            if (allowed && st.buffering) SoftSpinner(32.dp, Modifier.align(Alignment.Center))
            // Alt: başlık (+ bölüm / kategori), okunabilirlik için hafif karartma
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000))))
                    .padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 10.dp),
            ) {
                Text(
                    now.title, style = textStyle(14.sp, FontWeight.SemiBold, IptvGlass.Label), maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                now.subtitle?.takeIf { it.isNotBlank() }?.let { s ->
                    Text(
                        s, style = textStyle(14.sp, FontWeight.Medium, IptvGlass.Secondary), maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            GlassIconButton(
                Icons.Rounded.Close, "Kapat", 52.dp, { media.stopAll() },
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
            )
            GlassIconButton(
                Icons.Rounded.OpenInFull, "Büyüt", 52.dp, { onExpand(now.kind) },
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            )
        }
    }
}
