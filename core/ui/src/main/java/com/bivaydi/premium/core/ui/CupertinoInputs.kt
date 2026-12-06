package com.bivaydi.premium.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * PIN noktaları (iOS kilit ekranı gibi): girilen hane dolu, kalanlar yalnız ince halka.
 * [error] = turuncu (uyarı) halka.
 */
@Composable
fun PinDots(filled: Int, length: Int, error: Boolean = false, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(length) { i ->
            val on = i < filled
            val c by animateColorAsState(
                when { error -> p.orange; on -> p.label; else -> Color.Transparent }, appleSpring(), label = "pinDot$i",
            )
            Box(
                Modifier.size(ModeTokens.PinDot).clip(CircleShape).background(c)
                    .border(1.5.dp, if (error) p.orange else p.secondaryLabel, CircleShape),
            )
        }
    }
}

/**
 * Sayısal PIN tuş takımı: 3×4, yuvarlak [ModeTokens.PinKey] (76dp) tuşlar, rakam Inter Display.
 * Sol alt boş, sağ alt silme. Basılan rakam [onDigit]'e, silme [onDelete]'e gider; tutma/doğrulama çağıranda.
 */
@Composable
fun PinPad(onDigit: (Char) -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val p = LocalApplePalette.current
    val rows = listOf("123", "456", "789")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        rows.forEach { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) { r.forEach { d -> PinKey(d, enabled) { onDigit(d) } } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(ModeTokens.PinKey))
            PinKey('0', enabled) { onDigit('0') }
            Box(
                Modifier.size(ModeTokens.PinKey).clip(CircleShape)
                    .then(if (enabled) Modifier.clickable(onClick = onDelete) else Modifier),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Backspace, "Sil", tint = if (enabled) p.label else p.tertiaryLabel, modifier = Modifier.size(28.dp)) }
        }
    }
}

@Composable
private fun PinKey(digit: Char, enabled: Boolean, onClick: () -> Unit) {
    val p = LocalApplePalette.current
    Box(
        Modifier.size(ModeTokens.PinKey).clip(CircleShape).background(p.surfaceElevated).border(1.dp, p.border, CircleShape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(digit.toString(), style = displayNumber(32.sp, FontWeight.Normal, if (enabled) p.label else p.tertiaryLabel))
    }
}

/**
 * Apple tarzı tek satır metin alanı (Material çerçevesi yok): dolgu zemin, 16dp sürekli köşe, ≥[TouchTarget] yükseklik,
 * boşken ikincil renkte yer tutucu. [error] = turuncu kenar (uyarı).
 */
@Composable
fun CupertinoTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    error: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Uri,
) {
    val p = LocalApplePalette.current
    val shape = RoundedCornerShape(16.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = textStyle(17.sp, FontWeight.Medium, p.label),
        cursorBrush = SolidColor(p.blue),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = modifier.heightIn(min = TouchTarget).clip(shape).background(p.fill)
            .border(1.dp, if (error) p.orange else p.border, shape),
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().heightIn(min = TouchTarget).padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(placeholder, style = textStyle(17.sp, FontWeight.Normal, p.tertiaryLabel), maxLines = 1)
                inner()
            }
        },
    )
}
