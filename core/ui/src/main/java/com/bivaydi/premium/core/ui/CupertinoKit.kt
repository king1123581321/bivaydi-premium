package com.bivaydi.premium.core.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

/*
 * Cupertino bileşen seti — Apple HIG kalıpları:
 *  • Büyük başlık + geri "‹" kapsülü (alt sayfalar)
 *  • Inset-grouped listeler (yuvarlak grup, ince ayraçlar, sağda değer/kontrol)
 *  • Squircle simge kutucukları, segmented control, yeşil anahtar
 *  • Siri benzeri canlı ses küresi
 */

/** Alt sayfa iskeleti: geri kapsülü + büyük başlık + içerik. */
@Composable
fun SubPage(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    backLabel: String = "Geri",
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalApplePalette.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                Row(
                    Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onBack).padding(end = 12.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.ChevronLeft, null, tint = p.blue, modifier = Modifier.size(32.dp))
                    Text(backLabel, style = textStyle(18.sp, FontWeight.Medium, p.blue))
                }
            }
            Box(Modifier.weight(1f))
            if (trailing != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), content = trailing)
        }
        Text(title, style = displayNumber(40.sp, FontWeight.SemiBold, p.label).copy(fontFeatureSettings = null))
        content()
    }
}

/** Inset-grouped bölüm. */
@Composable
fun GroupedSection(
    header: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalApplePalette.current
    Column(modifier) {
        if (header != null) {
            Text(header.uppercase(), style = eyebrow(MinLabelSize, p.secondaryLabel), modifier = Modifier.padding(start = 18.dp, bottom = 8.dp))
        }
        Column(Modifier.fillMaxWidth().appleMaterial(p, 22.dp), content = content)
        if (footer != null) {
            Text(footer, style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel), modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 8.dp))
        }
    }
}

/** Grup satırı; [divider] son satırda false verilir. */
@Composable
fun GroupedRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    value: String? = null,
    divider: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val p = LocalApplePalette.current
    Column {
        Row(
            Modifier.fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (icon != null) IconTile(icon, iconTint ?: p.blue, 34.dp)
            Column(Modifier.weight(1f)) {
                Text(title, style = textStyle(17.sp, FontWeight.Medium, p.label), maxLines = 1)
                if (subtitle != null) Text(subtitle, style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel), maxLines = 2)
            }
            if (value != null) Text(value, style = textStyle(16.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
            if (trailing != null) trailing()
            else if (onClick != null) Icon(Icons.Rounded.ChevronRight, null, tint = p.tertiaryLabel)
        }
        if (divider) Box(Modifier.fillMaxWidth().padding(start = if (icon != null) 66.dp else 18.dp).height(1.dp).background(p.separator))
    }
}

/** Squircle simge kutucuğu (Ayarlar uygulaması gibi). */
@Composable
fun IconTile(icon: ImageVector, tint: Color, size: Dp = 44.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.27f))
            .background(Brush.verticalGradient(listOf(tint, tint.copy(red = tint.red * 0.78f, green = tint.green * 0.78f, blue = tint.blue * 0.78f)))),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.58f)) }
}

@Composable
fun CupertinoSwitch(checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val p = LocalApplePalette.current
    Switch(
        checked = checked, onCheckedChange = onChange, enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedTrackColor = p.green, checkedThumbColor = Color.White, checkedBorderColor = Color.Transparent,
            uncheckedTrackColor = p.fill, uncheckedThumbColor = Color.White, uncheckedBorderColor = Color.Transparent,
        ),
    )
}

/**
 * Segmented control. [large] = araç içi boyut: toplam yükseklik [TouchTarget] (64dp, eldivenli parmak),
 * 17sp etiket; ekranın ana kaynak/sekme seçicisi için.
 */
@Composable
fun CupertinoSegmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false,
) {
    val p = LocalApplePalette.current
    val inset = 3.dp
    val outer = if (large) 16.dp else 12.dp
    Row(
        modifier.clip(RoundedCornerShape(outer)).background(p.fill).padding(inset),
        horizontalArrangement = Arrangement.spacedBy(inset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.clip(RoundedCornerShape(outer - inset))
                    .background(if (on) (if (p.dark) Color(0xFF636366) else Color.White) else Color.Transparent)
                    .clickable { onSelect(i) }
                    .then(if (large) Modifier.height(TouchTarget - inset * 2).padding(horizontal = 28.dp) else Modifier.padding(horizontal = 14.dp, vertical = 8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = textStyle(if (large) 17.sp else 14.sp, FontWeight.SemiBold, if (on) p.label else p.secondaryLabel),
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Yuvarlak simge düğmesi; varsayılan boyut [TouchTarget] (64dp).
 * [filled] = birincil eylem (ör. Oynat): AccentPrimary (mavi = etkileşim) dolu daire, beyaz simge; spec 64–72dp.
 * Diğerleri = ikincil eylem: SurfaceElevated daire (spec ≥56dp, bkz. [SecondaryTouchTarget]).
 */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = TouchTarget,
    filled: Boolean = false,
    enabled: Boolean = true,
) {
    val p = LocalApplePalette.current
    val bg = when {
        filled && enabled -> p.blue
        filled -> p.fill
        else -> p.surfaceElevated
    }
    val fg = when {
        !enabled -> p.tertiaryLabel
        filled -> Color.White
        else -> p.label
    }
    Box(
        modifier.size(size).clip(CircleShape).background(bg)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription, tint = fg, modifier = Modifier.size(size * 0.5f)) }
}

/** Boş / kilitli durum simgesi: anlam renginin %16'lık dairesi içinde simge (yer tutucu ekranlar için). */
@Composable
fun StatusGlyph(tint: Color, size: Dp = 88.dp, content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
fun StatusGlyph(icon: ImageVector, tint: Color, size: Dp = 88.dp) {
    StatusGlyph(tint, size) { Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.5f)) }
}

/**
 * Dolgu (birincil) ya da gri (ikincil) düğme.
 * [modifier] ile boyut verilebilir (ör. araçta ≥64dp dokunma hedefi: `Modifier.height(TouchTarget)`); etiket ortalanır.
 */
@Composable
fun PillButton(
    label: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    tint: Color? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val p = LocalApplePalette.current
    val bg = when {
        !enabled -> p.fill
        primary -> tint ?: p.blue
        else -> p.fill
    }
    Box(
        modifier.clip(RoundedCornerShape(50)).background(bg)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 22.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = textStyle(16.sp, FontWeight.SemiBold, if (primary && enabled) Color.White else if (enabled) (tint ?: p.blue) else p.tertiaryLabel),
            maxLines = 1, softWrap = false,
        )
    }
}

/**
 * iOS mesaj alanı: kapsül dolgu, ince kenar, yer tutucu; en az [TouchTarget] yükseklik, en çok [maxLines] satır.
 * [onSend] verilirse klavyenin "Gönder" tuşu onu çağırır. Material TextField görünümü kullanılmaz.
 */
@Composable
fun CupertinoTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    maxLines: Int = 4,
    onSend: (() -> Unit)? = null,
    /** Gizli değer (ör. bağlantı kodu): parola gibi gizlenir, otomatik düzeltme/öneri yok. */
    secret: Boolean = false,
) {
    val p = LocalApplePalette.current
    val shape = RoundedCornerShape(32.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        maxLines = maxLines,
        textStyle = textStyle(17.sp, FontWeight.Normal, p.label),
        cursorBrush = SolidColor(p.blue),
        keyboardOptions = KeyboardOptions(
            capitalization = if (secret) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
            autoCorrect = !secret,
            keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text,
            imeAction = if (onSend != null) ImeAction.Send else ImeAction.Default,
        ),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        singleLine = secret,
        keyboardActions = KeyboardActions(onSend = { onSend?.invoke() }),
        modifier = modifier.heightIn(min = TouchTarget),
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().heightIn(min = TouchTarget).clip(shape).background(p.fill)
                    .border(1.dp, p.separator, shape).padding(horizontal = 22.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(placeholder, style = textStyle(17.sp, FontWeight.Normal, p.tertiaryLabel), maxLines = 2)
                }
                inner()
            }
        },
    )
}

/** Küçük renkli durum noktası (yeşil=bağlı, mavi=hazır, turuncu=eksik/uyarı, kırmızı=hata). */
@Composable
fun StatusDot(color: Color, size: Dp = 10.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(50)).background(color))
}

/** Küçük renkli kapsül etiket (ör. turuncu "DEMO"): veri gerçek değilse açıkça işaretler. */
@Composable
fun StatusBadge(label: String, color: Color) {
    Text(
        label.uppercase(),
        style = eyebrow(MinLabelSize, color),
        maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f))
            .padding(horizontal = 12.dp, vertical = 5.dp),
    )
}

/**
 * Siri benzeri ses küresi: dönen renkli ışık lobları + cam parlaması.
 * [listening] iken loblar büyür ve hızlanır.
 */
@Composable
fun VoiceOrb(modifier: Modifier = Modifier, listening: Boolean = false) {
    val t = rememberInfiniteTransition(label = "orb")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(if (listening) 2400 else 7000, easing = LinearEasing)), label = "spin")
    val breathe by t.animateFloat(0.9f, 1.08f, infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "br")
    val colors = listOf(Color(0xFF0A84FF), Color(0xFFBF5AF2), Color(0xFFFF375F), Color(0xFF64D2FF))
    Canvas(modifier) {
        val r = size.minDimension / 2f
        drawCircle(Brush.radialGradient(listOf(Color(0xFF1B1B3A), Color(0xFF05050C)), center, r), r)
        colors.forEachIndexed { i, c ->
            val a = Math.toRadians((spin * (if (i % 2 == 0) 1 else -1) + i * 90f).toDouble())
            val off = r * 0.28f * breathe
            val ctr = Offset(center.x + (cos(a) * off).toFloat(), center.y + (sin(a) * off).toFloat())
            drawCircle(
                Brush.radialGradient(listOf(c.copy(alpha = 0.85f), c.copy(alpha = 0f)), ctr, r * 0.75f * breathe),
                r * 0.75f * breathe, ctr,
            )
        }
        // cam kenarı ve üst parlama
        drawCircle(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)), center, r), r)
        drawCircle(
            Brush.radialGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent), Offset(center.x - r * 0.3f, center.y - r * 0.4f), r * 0.6f),
            r * 0.6f, Offset(center.x - r * 0.3f, center.y - r * 0.4f),
        )
    }
}
