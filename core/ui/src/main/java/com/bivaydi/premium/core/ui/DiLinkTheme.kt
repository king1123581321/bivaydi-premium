package com.bivaydi.premium.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object DiLinkColors {
    val Background = Color(0xFF05070B)
    val Card = Color(0xFF111722)
    val Hairline = Color(0x2EFFFFFF)
    val Blue = Color(0xFF0A84FF)
    val Green = Color(0xFF30D158)
    val Orange = Color(0xFFFF9F0A)
    val Red = Color(0xFFFF453A)
    val Track = Color(0xFF1C2433)
    val TextPrimary = Color(0xFFF5F7FA)
    val TextSecondary = Color(0xFF8E96A3)
}

data class DiLinkTokens(
    val background: Color,
    val card: Color,
    val cardAlpha: Float,
    val corner: Dp,
    val accent: Color,
    val success: Color,
)

val LocalDiLinkTokens = staticCompositionLocalOf {
    DiLinkTokens(
        DiLinkColors.Background, DiLinkColors.Card, 0.86f, 24.dp, DiLinkColors.Blue, DiLinkColors.Green,
    )
}

private val DiLinkTypography = Typography(
    displayLarge = TextStyle(fontSize = 72.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-2).sp),
    headlineMedium = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 17.sp),
    bodyMedium = TextStyle(fontSize = 15.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
)

@Composable
fun DiLinkTheme(config: ThemeConfig = ThemeConfig.Default, content: @Composable () -> Unit) {
    val tokens = remember(config) {
        DiLinkTokens(
            background = Color(config.backgroundArgb),
            card = Color(config.cardArgb),
            cardAlpha = config.cardAlpha,
            corner = config.cornerRadiusDp.dp,
            accent = Color(config.accentArgb),
            success = Color(config.successArgb),
        )
    }
    val scheme = darkColorScheme(
        primary = tokens.accent,
        onPrimary = Color.White,
        secondary = tokens.success,
        background = tokens.background,
        onBackground = DiLinkColors.TextPrimary,
        surface = tokens.card,
        onSurface = DiLinkColors.TextPrimary,
        surfaceVariant = DiLinkColors.Track,
        onSurfaceVariant = DiLinkColors.TextSecondary,
        error = DiLinkColors.Red,
    )
    CompositionLocalProvider(LocalDiLinkTokens provides tokens) {
        MaterialTheme(colorScheme = scheme, typography = DiLinkTypography, content = content)
    }
}

/** CarPlay tarzı cam kart: %86 opak yüzey + 1dp hairline + squircle köşe. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = LocalDiLinkTokens.current
    val shape = RoundedCornerShape(t.corner)
    Column(
        modifier
            .clip(shape)
            .background(t.card.copy(alpha = t.cardAlpha))
            .border(1.dp, DiLinkColors.Hairline, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.titleMedium, color = DiLinkColors.TextPrimary)
}

@Composable
fun Caption(text: String, modifier: Modifier = Modifier, color: Color = DiLinkColors.TextSecondary) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.labelMedium, color = color)
}

/** Simüle veriyi asla gerçek gibi göstermemek için her ekranda kullanılan rozet. */
@Composable
fun DemoBadge(modifier: Modifier = Modifier, text: String = "DEMO VERİ") {
    Text(
        text,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(DiLinkColors.Orange.copy(alpha = 0.18f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = DiLinkColors.Orange,
        style = MaterialTheme.typography.labelMedium,
    )
}
