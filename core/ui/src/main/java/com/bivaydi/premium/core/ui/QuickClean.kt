package com.bivaydi.premium.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/** Sonuç kapsülünün metni (saf; birim testli). null bayt → temizlik zaten sürüyordu. */
object QuickCleanText {
    private const val MB = 1024L * 1024L

    fun result(freedBytes: Long?): String = when {
        freedBytes == null -> "Temizlik zaten sürüyor"
        freedBytes < MB -> "Bellek zaten rahat"
        freedBytes >= 1024 * MB -> "≈ " + String.format(Locale("tr", "TR"), "%.1f", freedBytes / (1024.0 * MB)) + " GB boşaldı"
        else -> "≈ ${freedBytes / MB} MB boşaldı"
    }
}

/** Sonuç kapsülünün yeri: alt dock'ta düğmenin üstünde, üst dock'ta altında, sol dock'ta sağında, sağ dock'ta solunda. */
enum class QuickCleanPill { Above, Below, End, Start }

/**
 * Dock'taki "Hızlı bellek temizliği" düğmesi (bellek çipi + parıltı). Dokun → [onClean] (boşalan bayt; null = zaten
 * sürüyor), sonuç küçük cam kapsülde birkaç saniye görünür ("≈ 180 MB boşaldı"). Uzun bas → [onLongPress] (Bellek ekranı).
 * Görünüm dock simgeleriyle aynı: [SecondaryTouchTarget] yüzey, etkin tuş stili, [role] (yan/alt dock: Ghost, Kokpit: Secondary).
 * Temizlik sürerken simge sakin biçimde söner (dönen/yanıp sönen animasyon yok).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QuickCleanButton(
    onClean: suspend () -> Long?,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
    showLabel: Boolean = false,
    label: String = "Temizle",
    role: ButtonRole = ButtonRole.Ghost,
    corner: Dp = 16.dp,
    pill: QuickCleanPill = QuickCleanPill.Above,
) {
    val p = LocalApplePalette.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var running by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var stamp by remember { mutableStateOf(0) }
    val t = rememberButtonTokens(role)
    val dim by animateFloatAsState(if (running) 0.45f else 1f, appleSpring(), label = "cleanDim")
    val fg by animateColorAsState(if (running) p.secondaryLabel else t.content, appleSpring(), label = "cleanFg")
    val source = remember { MutableInteractionSource() }
    val shape = ContinuousRoundedShape(corner)

    LaunchedEffect(stamp) {
        if (message != null) {
            delay(QuickCleanTokens.PillMs)
            message = null
        }
    }

    Box(modifier, contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.clip(shape).combinedClickable(
                interactionSource = source, indication = null,
                onClickLabel = "Belleği hızlı temizle",
                onLongClickLabel = "Bellek ekranını aç",
                onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLongPress() },
                onClick = {
                    if (!running) {
                        running = true
                        scope.launch {
                            val freed = runCatching { onClean() }.getOrElse { null }
                            running = false
                            message = QuickCleanText.result(freed)
                            stamp++
                        }
                    }
                },
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(SecondaryTouchTarget).styledButton(role, shape, onClick = null, interactionSource = source),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(QuickCleanTokens.Glyph).graphicsLayer { alpha = dim }) {
                    Icon(Icons.Rounded.Memory, contentDescription = "Hızlı bellek temizliği", tint = fg, modifier = Modifier.size(QuickCleanTokens.Glyph))
                    Icon(
                        Icons.Rounded.AutoAwesome, contentDescription = null, tint = fg,
                        modifier = Modifier.size(QuickCleanTokens.Glyph * 0.5f).align(Alignment.TopEnd)
                            .offset(x = QuickCleanTokens.Glyph * 0.22f, y = -QuickCleanTokens.Glyph * 0.22f),
                    )
                }
            }
            if (showLabel) {
                Text(
                    if (running) "Temizleniyor" else label,
                    style = textStyle(MinLabelSize, FontWeight.Medium, p.secondaryLabel),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        val gap = with(LocalDensity.current) { QuickCleanTokens.PillGap.roundToPx() }
        val pillH = with(LocalDensity.current) { QuickCleanTokens.PillHeight.roundToPx() }
        val targetPx = with(LocalDensity.current) { SecondaryTouchTarget.roundToPx() }
        if (message != null) {
            // Kapsül her zaman içeriğe doğru açılır (dock'un kendisine ya da ekran dışına değil).
            Popup(
                alignment = when (pill) {
                    QuickCleanPill.Above -> Alignment.TopCenter
                    // Alt kenara hizalı: etiket gösteriliyorsa kapsül etiketin altında açılır.
                    QuickCleanPill.Below -> Alignment.BottomCenter
                    QuickCleanPill.End -> Alignment.TopStart
                    QuickCleanPill.Start -> Alignment.TopEnd
                },
                offset = when (pill) {
                    QuickCleanPill.Above -> IntOffset(0, -(pillH + gap))
                    QuickCleanPill.Below -> IntOffset(0, pillH + gap)
                    QuickCleanPill.End -> IntOffset(targetPx + gap, (targetPx - pillH) / 2)
                    QuickCleanPill.Start -> IntOffset(-(targetPx + gap), (targetPx - pillH) / 2)
                },
            ) {
                ResultPill(message.orEmpty())
            }
        }
    }
}

@Composable
private fun ResultPill(text: String) {
    val p = LocalApplePalette.current
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    AnimatedVisibility(
        visible = shown,
        enter = fadeIn(appleSpring()) + scaleIn(appleSpring(), initialScale = 0.9f),
        exit = fadeOut(appleSpring()) + scaleOut(appleSpring(), targetScale = 0.9f),
    ) {
        val shape = RoundedCornerShape(50)
        Row(
            Modifier.height(QuickCleanTokens.PillHeight).clip(shape).background(p.surfaceElevated)
                .border(1.dp, p.border, shape).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StatusDot(if (text.startsWith("≈")) p.green else p.gray, 10.dp)
            Text(text, style = textStyle(QuickCleanTokens.PillText, FontWeight.SemiBold, p.label), maxLines = 1)
        }
    }
}
