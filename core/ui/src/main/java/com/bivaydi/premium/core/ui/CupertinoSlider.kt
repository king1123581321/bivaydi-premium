package com.bivaydi.premium.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * iOS tarzı kaydırıcı: ince ray, mavi dolgu, beyaz yuvarlak tutamak. Dokunma yüksekliği [TouchTarget] (64dp).
 * [onFinished] parmak kalkınca bir kez çağrılır (ör. kalıcı kayıt için).
 */
@Composable
fun CupertinoSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onFinished: () -> Unit = {},
) {
    val p = LocalApplePalette.current
    val change by rememberUpdatedState(onValueChange)
    val finished by rememberUpdatedState(onFinished)
    val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
    val frac = ((value - range.start) / span).coerceIn(0f, 1f)
    BoxWithConstraints(modifier.height(TouchTarget), contentAlignment = Alignment.CenterStart) {
        val thumb = 28.dp
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val toValue = { x: Float -> range.start + (x / widthPx).coerceIn(0f, 1f) * span }
        Box(
            Modifier.fillMaxWidth().height(TouchTarget)
                .pointerInput(range) {
                    detectTapGestures(onTap = { change(toValue(it.x)); finished() })
                }
                .pointerInput(range) {
                    detectHorizontalDragGestures(
                        onDragStart = { change(toValue(it.x)) },
                        onDragEnd = { finished() },
                        onDragCancel = { finished() },
                        onHorizontalDrag = { c, _ -> c.consume(); change(toValue(c.position.x)) },
                    )
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(p.fill))
            Box(Modifier.fillMaxWidth(frac).height(6.dp).clip(RoundedCornerShape(50)).background(p.blue))
            Box(
                Modifier.offset(x = (this@BoxWithConstraints.maxWidth - thumb) * frac)
                    .size(thumb).shadow(3.dp, CircleShape).clip(CircleShape).background(Color.White),
            )
        }
    }
}

/** Etiket + değer + kaydırıcı satırı (Ayarlar uygulaması gibi). */
@Composable
fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onFinished: () -> Unit = {},
) {
    val p = LocalApplePalette.current
    Column(modifier.padding(horizontal = 18.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = textStyle(17.sp, FontWeight.Medium, p.label), modifier = Modifier.weight(1f), maxLines = 1)
            Text(valueText, style = textStyle(16.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
        }
        CupertinoSlider(value, onValueChange, range, Modifier.fillMaxWidth(), onFinished)
    }
}
