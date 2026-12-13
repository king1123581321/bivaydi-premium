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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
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
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.S2)) {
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
        Text(title, style = TypeScale.largeTitle(p.label).copy(fontFeatureSettings = null), maxLines = 1)
        content()
    }
}

/** iOS Ayarlar gruplu liste ölçüleri (8dp ızgara; satır ≥ [TouchTarget]). */
object GroupedTokens {
    val RowPadH: Dp = Space.S3
    /** Dikey iç boşluk; yükseklik zaten ≥64dp ([TouchTarget]) tutulur. */
    val RowPadV: Dp = Space.S1 + Space.Half
}

/** Inset-grouped bölüm: Liquid Glass "normal" cam, [Radius.Group] sürekli köşe. */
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
            Text(header.uppercase(), style = eyebrow(TypeScale.Eyebrow, p.secondaryLabel), modifier = Modifier.padding(start = GroupedTokens.RowPadH, bottom = Space.S1))
        }
        Column(Modifier.fillMaxWidth().appleMaterial(p, Radius.Group), content = content)
        if (footer != null) {
            Text(footer, style = TypeScale.footnote(p.secondaryLabel), modifier = Modifier.padding(start = GroupedTokens.RowPadH, end = GroupedTokens.RowPadH, top = Space.S1))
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
                .heightIn(min = TouchTarget)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = GroupedTokens.RowPadH, vertical = GroupedTokens.RowPadV),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.S2),
        ) {
            if (icon != null) IconTile(icon, iconTint ?: p.blue, IconSize.TileRow)
            Column(Modifier.weight(1f)) {
                Text(title, style = textStyle(TypeScale.Headline, FontWeight.Medium, p.label), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = TypeScale.footnote(p.secondaryLabel), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (value != null) Text(value, style = textStyle(TypeScale.Callout, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
            if (trailing != null) trailing()
            else if (onClick != null) Icon(Icons.Rounded.ChevronRight, null, tint = p.tertiaryLabel, modifier = Modifier.size(IconSize.Row))
        }
        // iOS: ayraç metnin başladığı yerden başlar (simge varsa simgenin sağından).
        if (divider) Box(
            Modifier.fillMaxWidth()
                .padding(start = if (icon != null) GroupedTokens.RowPadH + IconSize.TileRow + Space.S2 else GroupedTokens.RowPadH)
                .height(1.dp).background(p.separator),
        )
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
    // Seçili kapsül etkin tuş stiliyle çizilir (LocalButtonStyle); seçili olmayanlar zeminsiz, yalnız basma tepkisi.
    val onTokens = rememberButtonTokens(ButtonRole.Selected)
    val track = LocalButtonStyle.current.let { if (it == ButtonStyle.PRO_MONO) MonoCorner else outer }
    Row(
        modifier.clip(ContinuousRoundedShape(track)).background(p.fill).padding(inset),
        horizontalArrangement = Arrangement.spacedBy(inset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.styledButton(
                    if (on) ButtonRole.Selected else ButtonRole.Ghost, ContinuousRoundedShape(outer - inset), { onSelect(i) },
                    semanticRole = androidx.compose.ui.semantics.Role.Tab,
                )
                    .then(if (large) Modifier.height(TouchTarget - inset * 2).padding(horizontal = 28.dp) else Modifier.padding(horizontal = 14.dp, vertical = 8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = textStyle(if (large) 17.sp else 14.sp, FontWeight.SemiBold, if (on) onTokens.content else p.secondaryLabel),
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Dar alanlar için segment yerine menü kapsülü (iOS "pull-down" düğmesi): seçili etiket + aşağı ok; dokununca altında
 * cam bir seçenek listesi açılır (satırlar [PaneTokens.MenuRowHeight] ≥56dp, seçili satır mavi + onay işareti).
 * Zemin/cam çağıranın [modifier]'ından gelir (ör. `liquidGlass`). [leading] verilirse etiketin solunda küçük simge.
 */
@Composable
fun CupertinoMenuButton(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    leading: ImageVector? = null,
    contentDescription: String? = null,
    /** Ekranın altındaki satırlarda menü düğmenin ÜSTÜNE açılır. */
    openAbove: Boolean = false,
) {
    val p = LocalApplePalette.current
    var open by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    Box(modifier) {
        Row(
            Modifier.height(PaneTokens.MenuRowHeight)
                .clickable { open = true }
                .padding(start = 18.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (leading != null) Icon(leading, contentDescription, tint = p.secondaryLabel, modifier = Modifier.size(20.dp))
            Text(options.getOrElse(selected) { "" }, style = textStyle(16.sp, FontWeight.SemiBold, p.label), maxLines = 1)
            Icon(Icons.Rounded.ExpandMore, null, tint = p.secondaryLabel, modifier = Modifier.size(22.dp))
        }
        if (open) {
            val shift = with(density) { (PaneTokens.MenuRowHeight + PaneTokens.MenuGap).roundToPx() }
            Popup(
                alignment = if (openAbove) Alignment.BottomEnd else Alignment.TopEnd,
                offset = IntOffset(0, if (openAbove) -shift else shift),
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true),
            ) {
                Column(
                    Modifier.widthIn(min = PaneTokens.MenuMinWidth).width(IntrinsicSize.Max)
                        .appleMaterial(p, PaneTokens.MenuCorner),
                ) {
                    options.forEachIndexed { i, label ->
                        val on = i == selected
                        Row(
                            Modifier.fillMaxWidth().height(PaneTokens.MenuRowHeight)
                                .clickable { open = false; onSelect(i) }
                                .padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                label, style = textStyle(17.sp, FontWeight.Medium, if (on) p.blue else p.label),
                                maxLines = 1, modifier = Modifier.weight(1f),
                            )
                            // Onay işareti yeri her satırda ayrılır: seçim değişince genişlik oynamaz.
                            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                                if (on) Icon(Icons.Rounded.Check, "Seçili", tint = p.blue, modifier = Modifier.size(22.dp))
                            }
                        }
                        if (i < options.lastIndex) {
                            Box(Modifier.fillMaxWidth().padding(start = 20.dp).height(1.dp).background(p.separator))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Yatay kaydırılan satırın (çipler) kenarlarını yumuşakça soldurur: içerik kesik değil, "devamı var" görünür.
 * [start]/[end]: o kenarda daha içerik varsa true (ör. `listState.canScrollBackward/Forward`).
 */
fun Modifier.horizontalFadeEdges(start: Boolean, end: Boolean, width: Dp = PaneTokens.FadeEdge): Modifier =
    this.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
        drawContent()
        val w = width.toPx().coerceAtMost(size.width / 3f)
        if (start) drawRect(
            Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = w),
            topLeft = Offset.Zero, size = androidx.compose.ui.geometry.Size(w, size.height), blendMode = BlendMode.DstIn,
        )
        if (end) drawRect(
            Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - w, endX = size.width),
            topLeft = Offset(size.width - w, 0f), size = androidx.compose.ui.geometry.Size(w, size.height), blendMode = BlendMode.DstIn,
        )
    }

/**
 * Yuvarlak simge düğmesi; varsayılan boyut [TouchTarget] (64dp). Yüzey etkin tuş stilinden ([LocalButtonStyle]).
 * [filled] = birincil eylem (ör. Oynat): her stilde mavi (etkileşim) ya da [tint]; spec 64–72dp.
 * Diğerleri = ikincil eylem (spec ≥56dp, bkz. [SecondaryTouchTarget]). Basınca yayla 0.94'e küçülür.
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
    tint: Color? = null,
) {
    val p = LocalApplePalette.current
    val role = if (filled && enabled) ButtonRole.Primary else ButtonRole.Secondary
    val t = rememberButtonTokens(role, tint)
    val fg = if (!enabled) p.tertiaryLabel else t.content
    Box(
        modifier.size(size).styledButton(role, CircleShape, onClick, enabled = enabled, tint = tint),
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
 * Dolgu (birincil) ya da ikincil kapsül düğme; yüzey etkin tuş stilinden ([LocalButtonStyle]).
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
    val role = if (primary && enabled) ButtonRole.Primary else ButtonRole.Secondary
    val t = rememberButtonTokens(role, tint)
    val fg = when {
        !enabled -> p.tertiaryLabel
        role == ButtonRole.Primary -> t.content
        // Nötr ikincil yüzeyde etiket eylem renginde (mavi ya da çağıranın tonu, ör. kırmızı "Sil").
        t.accentContent -> tint ?: p.blue
        else -> t.content
    }
    Box(
        modifier.styledButton(role, RoundedCornerShape(50), onClick, enabled = enabled, tint = tint)
            .padding(horizontal = 22.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = textStyle(16.sp, FontWeight.SemiBold, fg), maxLines = 1, softWrap = false)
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
