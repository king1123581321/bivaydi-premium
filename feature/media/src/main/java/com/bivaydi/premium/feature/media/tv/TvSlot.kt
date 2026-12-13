package com.bivaydi.premium.feature.media.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.CockpitSlotTokens
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.StatusGlyph
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.media.iptv.GlassIconButton
import com.bivaydi.premium.feature.media.iptv.IptvGlass
import com.bivaydi.premium.feature.media.iptv.SoftSpinner
import com.bivaydi.premium.feature.media.iptv.VideoLockedCard
import com.bivaydi.premium.feature.media.iptv.iptvVideoAllowed
import com.bivaydi.premium.feature.media.player.PlayerVideoSurface

/**
 * Kokpit yuvasında TV (paylaşılan tek oynatıcı, küçük kip): ne çalıyorsa (kanal / film) görüntü + başlık.
 * Video yalnız P'de ([iptvVideoAllowed]; "Tüm sürüş kilitlerini kaldır" orada): sürüşte görüntü yerine kilit kartı, ses sürer.
 * Bu yuva görünürken uygulama kökü yüzen mini oynatıcıyı çizmez (tek yüzey). Hiçbir şey çalmıyorsa sakin yer tutucu.
 */
@Composable
fun TvSlotView(hub: TvHub, vehicle: VehicleState, onOpenTv: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val m = LocalCarMetrics.current
    val meta by hub.media.nowPlaying.collectAsStateWithLifecycle()
    val st by hub.media.state.collectAsStateWithLifecycle()
    val now = meta
    if (now == null) {
        Column(
            modifier.background(p.surface).padding(m.cardPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(m.gutter, Alignment.CenterVertically),
        ) {
            StatusGlyph(Icons.Rounded.LiveTv, p.indigo, CockpitSlotTokens.CardIcon)
            Text("TV", style = textStyle(CockpitSlotTokens.HeadlineText, FontWeight.SemiBold, p.label), maxLines = 1)
            Text(
                "Bir kanal ya da film başlatın; burada küçük oynatıcıda sürer. Video yalnız P'de.",
                style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel), textAlign = TextAlign.Center, maxLines = 3,
            )
            PillButton("TV'yi aç", onOpenTv, primary = true, modifier = Modifier.height(TouchTarget))
        }
        return
    }
    val allowed = iptvVideoAllowed(vehicle)
    Box(modifier.background(Color.Black)) {
        PlayerVideoSurface(hub.media, st.videoAspect, videoVisible = allowed, modifier = Modifier.fillMaxSize())
        if (!allowed) VideoLockedCard(compact = false, modifier = Modifier.fillMaxSize())
        if (allowed && st.buffering) SoftSpinner(40.dp, Modifier.align(Alignment.Center))
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000))))
                .padding(start = m.cardPadding, end = m.cardPadding, top = 24.dp, bottom = m.cardPadding),
        ) {
            Text(
                now.title, style = textStyle(CockpitSlotTokens.TitleText, FontWeight.SemiBold, IptvGlass.Label),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            now.subtitle?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = textStyle(MinLabelSize, FontWeight.Medium, IptvGlass.Secondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        GlassIconButton(
            Icons.Rounded.Close, "Kapat", m.secondaryTarget, { hub.media.stopAll() },
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
        )
        GlassIconButton(
            Icons.Rounded.OpenInFull, "Büyüt", m.secondaryTarget,
            {
                if (now.kind == com.bivaydi.premium.feature.media.player.PlaybackKind.LIVE) hub.setTab(TvTab.LIVE)
                else { hub.setTab(TvTab.VOD); hub.vod.openPlayer() }
                onOpenTv()
            },
            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
        )
    }
}
