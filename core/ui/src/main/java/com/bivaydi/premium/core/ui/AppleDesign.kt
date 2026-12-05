package com.bivaydi.premium.core.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Apple Human Interface Guidelines tabanlı tasarım dili:
 * SF Pro'ya en yakın açık lisanslı yazı (Inter / Inter Display, SIL OFL), Apple sistem renkleri,
 * "material" buzlu cam katmanları, 0.5–1pt ayraçlar, eşit genişlikli rakamlar, sürekli köşeler.
 */
val InterDisplay = FontFamily(
    Font(R.font.inter_display_extralight, FontWeight.ExtraLight),
    Font(R.font.inter_display_light, FontWeight.Light),
    Font(R.font.inter_display_regular, FontWeight.Normal),
    Font(R.font.inter_display_medium, FontWeight.Medium),
    Font(R.font.inter_display_semibold, FontWeight.SemiBold),
)

val InterText = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

/** Apple sistem renkleri (koyu / açık görünüm). */
@Immutable
data class ApplePalette(
    val dark: Boolean,
    val background: Color,
    val label: Color,
    val secondaryLabel: Color,
    val tertiaryLabel: Color,
    val separator: Color,
    val fill: Color,
    val material: Color,
    val materialEdge: Color,
    val blue: Color,
    val green: Color,
    val orange: Color,
    val red: Color,
    val indigo: Color,
    val purple: Color,
    val teal: Color,
    val pink: Color,
    /** systemGray: kapalı/pasif durumlar (anlam taşımayan nötr). */
    val gray: Color = Color(0xFF8E8E93),
) {
    companion object {
        val Dark = ApplePalette(
            dark = true,
            background = Color(0xFF000000),
            label = Color.White,
            secondaryLabel = Color(0x9EEBEBF5),
            tertiaryLabel = Color(0x52EBEBF5),
            separator = Color(0x1AFFFFFF),
            fill = Color(0x1FFFFFFF),
            material = Color(0x941C1C20),
            materialEdge = Color(0x17FFFFFF),
            blue = Color(0xFF0A84FF), green = Color(0xFF30D158), orange = Color(0xFFFF9F0A),
            red = Color(0xFFFF453A), indigo = Color(0xFF5E5CE6), purple = Color(0xFFBF5AF2),
            teal = Color(0xFF64D2FF), pink = Color(0xFFFF375F),
        )
        val Light = ApplePalette(
            dark = false,
            background = Color(0xFFF2F2F7),
            label = Color.Black,
            secondaryLabel = Color(0x993C3C43),
            tertiaryLabel = Color(0x4D3C3C43),
            separator = Color(0x1F000000),
            fill = Color(0x14000000),
            material = Color(0x9EFFFFFF),
            materialEdge = Color(0xB3FFFFFF),
            blue = Color(0xFF007AFF), green = Color(0xFF34C759), orange = Color(0xFFFF9500),
            red = Color(0xFFFF3B30), indigo = Color(0xFF5856D6), purple = Color(0xFFAF52DE),
            teal = Color(0xFF32ADE6), pink = Color(0xFFFF2D55),
        )
    }
}

val LocalApplePalette = staticCompositionLocalOf { ApplePalette.Dark }

/** Araç içi asgari dokunma hedefi (eldivenli parmak). */
val TouchTarget: Dp = 64.dp

/**
 * Apple yay hareketi: kritik sönümlemeye yakın, ~250–350 ms'de oturur (sekme, Park→Sürüş, gece→gündüz).
 * Taşma/zıplama yok; sürüşte dikkat dağıtmaz.
 */
fun <T> appleSpring(): SpringSpec<T> = spring(dampingRatio = 0.92f, stiffness = Spring.StiffnessMediumLow)

/** Büyük, ince rakamlar (hız, menzil): Inter Display + tabular. */
fun displayNumber(size: TextUnit, weight: FontWeight = FontWeight.Light, color: Color = Color.Unspecified) = TextStyle(
    fontFamily = InterDisplay, fontWeight = weight, fontSize = size, color = color,
    fontFeatureSettings = "tnum", letterSpacing = (-0.035f * size.value).sp,
)

/** Metin stili (Inter + tabular rakamlar). */
fun textStyle(size: TextUnit, weight: FontWeight = FontWeight.Medium, color: Color = Color.Unspecified) = TextStyle(
    fontFamily = InterText, fontWeight = weight, fontSize = size, color = color, fontFeatureSettings = "tnum",
)

/** Küçük büyük harfli başlık (Apple "caption" + izleme). */
fun eyebrow(size: TextUnit, color: Color) = TextStyle(
    fontFamily = InterText, fontWeight = FontWeight.SemiBold, fontSize = size, color = color, letterSpacing = (size.value * 0.06f).sp,
)

/** Apple "material" katmanı: yarı saydam dolgu + üst iç parlama + ince kenar. */
fun Modifier.appleMaterial(palette: ApplePalette, corner: Dp = 36.dp, tint: Color? = null): Modifier {
    val shape = RoundedCornerShape(corner)
    val edge = Brush.verticalGradient(
        listOf(palette.materialEdge.copy(alpha = if (palette.dark) 0.22f else 0.9f), palette.materialEdge.copy(alpha = 0.04f)),
    )
    return this.clip(shape)
        .background(palette.material)
        .then(if (tint != null) Modifier.background(Brush.linearGradient(listOf(tint.copy(alpha = 0.38f), Color.Transparent))) else Modifier)
        .border(BorderStroke(1.dp, edge), shape)
}

/** Gece/gündüz paleti seçer: 0 = otomatik (07–19 gündüz), 1 = gece, 2 = gündüz. */
fun paletteFor(mode: Int, hourOfDay: Int): ApplePalette = when (mode) {
    1 -> ApplePalette.Dark
    2 -> ApplePalette.Light
    else -> if (hourOfDay in 7..18) ApplePalette.Light else ApplePalette.Dark
}

@Composable
fun rememberHour(): Int {
    val clock = rememberClockText("HH")
    return clock.toIntOrNull() ?: 12
}
