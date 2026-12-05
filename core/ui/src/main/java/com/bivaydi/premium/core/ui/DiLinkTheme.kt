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

/** Gece (koyu) renkleri; değerler [CarTokens] katmanlı sisteminden gelir. */
object DiLinkColors {
    val Background = CarTokens.BackgroundPrimary
    val Card = CarTokens.SurfaceCard
    val SurfaceElevated = CarTokens.SurfaceElevated
    val Hairline = CarTokens.BorderSubtle
    val BorderSubtle = CarTokens.BorderSubtle
    val Cyan = Color(0xFF64D2FF)
    val Indigo = Color(0xFF5E5CE6)
    val Glow = CarTokens.AccentPrimary
    val Blue = CarTokens.AccentPrimary
    val Green = CarTokens.AccentSuccess
    val Orange = CarTokens.AccentWarning
    val Red = Color(0xFFFF453A)
    val Track = CarTokens.SurfaceElevated
    val TextPrimary = CarTokens.TextPrimary
    val TextSecondary = CarTokens.TextSecondary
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
        DiLinkColors.Background, DiLinkColors.Card, 0.96f, 24.dp, DiLinkColors.Blue, DiLinkColors.Green,
    )
}

private val DiLinkTypography = Typography(
    displayLarge = TextStyle(fontFamily = InterDisplay, fontSize = 72.sp, fontWeight = FontWeight.Light, letterSpacing = (-2.5).sp, fontFeatureSettings = "tnum"),
    headlineMedium = TextStyle(fontFamily = InterDisplay, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp),
    titleLarge = TextStyle(fontFamily = InterText, fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontFamily = InterText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontFamily = InterText, fontSize = 17.sp),
    bodyMedium = TextStyle(fontFamily = InterText, fontSize = 15.sp),
    bodySmall = TextStyle(fontFamily = InterText, fontSize = 14.sp),
    labelLarge = TextStyle(fontFamily = InterText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontFamily = InterText, fontSize = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp, fontFeatureSettings = "tnum"),
    labelSmall = TextStyle(fontFamily = InterText, fontSize = 14.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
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
 * Cam yüzey (kamera/harita üstü katmanlar): SurfaceCard %82 + 1dp BorderSubtle + squircle köşe.
 * Gölge ve parlama yok; katman ayrımı yalnız parlaklık farkıyla (CarPlay katmanlı sistem).
 */
fun Modifier.liquidGlass(corner: Dp = 28.dp, tint: Color = DiLinkColors.Card, alpha: Float = 0.82f): Modifier {
    val shape = RoundedCornerShape(corner)
    return this
        .clip(shape)
        .background(tint.copy(alpha = alpha))
        .border(BorderStroke(1.dp, DiLinkColors.BorderSubtle), shape)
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

/**
 * Uygulama zemini: BackgroundPrimary (#0F1115) + derinde çok hafif mavi/mor ışık (katman hissi, gölge yok).
 * Not: alt sayfaların bir kısmı (telemetri, nöbetçi…) koyu zemine göre çizildiği için zemin gündüz de koyu kalır;
 * gündüz görünümü kartların kendi açık yüzeyleriyle gelir.
 */
@Composable
fun OledBackdrop(modifier: Modifier = Modifier) {
    val base = LocalDiLinkTokens.current.background
    Canvas(modifier) {
        drawRect(base)
        drawRect(
            Brush.radialGradient(
                listOf(DiLinkColors.Glow.copy(alpha = 0.07f), Color.Transparent),
                center = Offset(size.width * 0.18f, size.height * 0.05f),
                radius = size.maxDimension * 0.55f,
            ),
        )
        drawRect(
            Brush.radialGradient(
                listOf(DiLinkColors.Indigo.copy(alpha = 0.05f), Color.Transparent),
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
