package com.bivaydi.premium.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object DiLinkColors {
    val Background = Color(0xFF030508)
    val Card = Color(0xFF0F1624)
    val Hairline = Color(0x2EFFFFFF)
    val Cyan = Color(0xFF64D2FF)
    val Indigo = Color(0xFF5E5CE6)
    val Glow = Color(0xFF0A84FF)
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
        DiLinkColors.Background, DiLinkColors.Card, 0.82f, 28.dp, DiLinkColors.Blue, DiLinkColors.Green,
    )
}

private val DiLinkTypography = Typography(
    displayLarge = TextStyle(fontFamily = InterDisplay, fontSize = 72.sp, fontWeight = FontWeight.Light, letterSpacing = (-2.5).sp, fontFeatureSettings = "tnum"),
    headlineMedium = TextStyle(fontFamily = InterDisplay, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp),
    titleLarge = TextStyle(fontFamily = InterText, fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontFamily = InterText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontFamily = InterText, fontSize = 17.sp),
    bodyMedium = TextStyle(fontFamily = InterText, fontSize = 15.sp),
    bodySmall = TextStyle(fontFamily = InterText, fontSize = 13.sp),
    labelLarge = TextStyle(fontFamily = InterText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontFamily = InterText, fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontFamily = InterText, fontSize = 11.sp, fontWeight = FontWeight.Medium),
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

/** Üstten alta solan 1dp parlak kenar yansıması (Liquid Glass). */
val GlassEdgeBrush: Brush = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.34f),
    0.35f to Color.White.copy(alpha = 0.10f),
    1f to Color.White.copy(alpha = 0.02f),
)

/** Cam yüzeyin üst kısmındaki yumuşak ışık süzmesi. */
val GlassSheenBrush: Brush = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.07f),
    0.45f to Color.Transparent,
)

/**
 * Liquid Glass yüzey: `#0F1624` %82 opak buzlu cam + üst ışık süzmesi + üstten alta solan
 * 1dp kenar + 28dp squircle köşe. Tüm paneller bunu kullanır (düz Material kart yok).
 */
fun Modifier.liquidGlass(corner: Dp = 28.dp, tint: Color = DiLinkColors.Card, alpha: Float = 0.82f): Modifier {
    val shape = RoundedCornerShape(corner)
    return this
        .clip(shape)
        .background(tint.copy(alpha = alpha))
        .background(GlassSheenBrush)
        .border(BorderStroke(1.dp, GlassEdgeBrush), shape)
}

/** CarPlay Ultra tarzı cam panel. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = LocalDiLinkTokens.current
    Column(
        modifier
            .liquidGlass(t.corner, t.card, t.cardAlpha)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

/** Çok katmanlı OLED zemin: siyah + derinde mavi/mor yumuşak ışık havuzları. */
@Composable
fun OledBackdrop(modifier: Modifier = Modifier) {
    val base = LocalDiLinkTokens.current.background
    Canvas(modifier) {
        drawRect(base)
        drawRect(
            Brush.radialGradient(
                listOf(DiLinkColors.Glow.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(size.width * 0.18f, size.height * 0.05f),
                radius = size.maxDimension * 0.55f,
            ),
        )
        drawRect(
            Brush.radialGradient(
                listOf(DiLinkColors.Indigo.copy(alpha = 0.12f), Color.Transparent),
                center = Offset(size.width * 0.92f, size.height * 1.0f),
                radius = size.maxDimension * 0.6f,
            ),
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.titleMedium, color = DiLinkColors.TextPrimary)
}

@Composable
fun Caption(text: String, modifier: Modifier = Modifier, color: Color = DiLinkColors.TextSecondary) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.labelMedium, color = color)
}

/** Kadranlar için eşit genişlikli (tabular) rakam stili. */
val TabularDigits = TextStyle(fontFamily = InterDisplay, fontFeatureSettings = "tnum", fontWeight = FontWeight.SemiBold)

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

/** Bu kompozisyon gösterge ekranında (Presentation) mı çiziliyor? Canlı CarPlay haritası yalnız orada istenir. */
val LocalOnCluster = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Yalnız ekran görüntüsü testlerinde tanı amaçlı görsel işaretler (ör. WebView zeminini kırmızı yap). */
object VisualDebug {
    @Volatile var enabled = false
}
