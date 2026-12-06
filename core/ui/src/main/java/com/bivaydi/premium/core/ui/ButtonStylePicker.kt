package com.bivaydi.premium.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * "Tuş stili" seçici (Ana ekranı düzenle): 8 kart yatay kaydırılır; her kart o stille çizilmiş örnek bir tuş kümesi
 * (önceki · oynat · sonraki + iki parçalı segment) gösterir, adı altında. Seçili kart mavi halka + onay; basınca yayla
 * küçülür. Seçim [ButtonStyleStore]'a yazılır ve tüm tuşlar (dock, medya, segment, kısayollar) anında değişir.
 */
@Composable
fun ButtonStylePicker(p: ApplePalette, modifier: Modifier = Modifier) {
    val store = rememberButtonStyleStore()
    val selected by store.style.collectAsState()
    val accent = rememberWallpaper(p)?.accent ?: p.blue
    CompositionLocalProvider(LocalApplePalette provides p, LocalButtonAccent provides accent) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Tuş stili", style = textStyle(17.sp, FontWeight.SemiBold, p.label), modifier = Modifier.weight(1f))
                Text(selected.subtitle, style = textStyle(ButtonStyleUiTokens.LabelText, FontWeight.Medium, p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1.4f))
            }
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = (selected.ordinal - 1).coerceAtLeast(0))
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonStyleUiTokens.CardGap),
            ) {
                items(ButtonStyle.entries, key = { it.id }) { s ->
                    StyleCard(p, s, accent, s == selected) { store.select(s) }
                }
            }
        }
    }
}

@Composable
private fun StyleCard(p: ApplePalette, style: ButtonStyle, accent: Color, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) WallpaperTokens.PressedScale else 1f, appleSpring(), label = "styleCardScale")
    val ring by animateColorAsState(if (selected) p.blue else p.separator, appleSpring(), label = "styleCardRing")
    val shape = ContinuousRoundedShape(ButtonStyleUiTokens.CardCorner)
    Column(
        Modifier.width(ButtonStyleUiTokens.CardWidth)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().height(ButtonStyleUiTokens.CardHeight).clip(shape)
                // Cam stilleri ancak renkli bir zeminde okunur: duvar kâğıdı vurgusundan yumuşak bir ışık.
                .background(p.background)
                .background(
                    Brush.radialGradient(
                        listOf(accent.copy(alpha = if (p.dark) 0.55f else 0.35f), Color.Transparent),
                        center = Offset(0f, 0f), radius = 520f,
                    ),
                )
                .border(if (selected) ButtonStyleUiTokens.SelectedRing else 1.dp, ring, shape),
            contentAlignment = Alignment.Center,
        ) {
            PreviewButtonStyle(style) { SampleCluster(p) }
            if (selected) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp)
                        .clip(CircleShape).background(p.blue).border(2.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Check, contentDescription = "Seçili", tint = Color.White, modifier = Modifier.size(16.dp)) }
            }
        }
        Text(
            style.title,
            style = textStyle(ButtonStyleUiTokens.LabelText, if (selected) FontWeight.SemiBold else FontWeight.Medium, if (selected) p.label else p.secondaryLabel),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = ButtonStyleUiTokens.LabelGap),
        )
    }
}

/** Örnek küme: önceki · oynat (birincil) · sonraki, altında seçili + seçili olmayan segment. */
@Composable
private fun SampleCluster(p: ApplePalette) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SampleRound(Icons.Rounded.SkipPrevious, ButtonRole.Secondary, ButtonStyleUiTokens.SampleSmall)
            SampleRound(Icons.Rounded.PlayArrow, ButtonRole.Primary, ButtonStyleUiTokens.SampleLarge)
            SampleRound(Icons.Rounded.SkipNext, ButtonRole.Secondary, ButtonStyleUiTokens.SampleSmall)
        }
        val seg = ContinuousRoundedShape(10.dp)
        Row(
            Modifier.width(132.dp).height(ButtonStyleUiTokens.SampleSegmentHeight).clip(ContinuousRoundedShape(12.dp))
                .background(p.fill).padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val on = rememberButtonTokens(ButtonRole.Selected)
            Box(Modifier.weight(1f).fillMaxSize().styledSurface(ButtonRole.Selected, seg), contentAlignment = Alignment.Center) {
                Text("Gece", style = textStyle(MinLabelSize, FontWeight.SemiBold, on.content), maxLines = 1)
            }
            Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Gündüz", style = textStyle(MinLabelSize, FontWeight.SemiBold, p.secondaryLabel), maxLines = 1)
            }
        }
    }
}

@Composable
private fun SampleRound(icon: ImageVector, role: ButtonRole, size: Dp) {
    val t = rememberButtonTokens(role)
    Box(Modifier.size(size).styledSurface(role, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = t.content, modifier = Modifier.size(size * 0.5f))
    }
}
