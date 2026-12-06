package com.bivaydi.premium.core.ui

import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/*
 * Tuş stili sistemi ("Tuş stili", Görünüm → Ana ekranı düzenle).
 *
 * Apple'ın tasarım DİLİNDEN esinlenen 8 özgün stil; Apple görseli / simgesi kopyalanmaz. Tüm kontrol tuşları
 * (dock, RoundIconButton, PillButton, medya kontrolleri, segment seçili kapsülü, ana ekran kısayol kutuları, çipler)
 * [styledButton] ile çizilir; stil [LocalButtonStyle] ile tüm ağaca yayılır. Çizim yalnız Brush/Path ile
 * (RenderEffect yok → minSdk 29). Renk ANLAMI değişmez: birincil eylem her stilde mavi (etkileşim); yalnız
 * malzeme (dolgu, kenar, parlama, gölge, basma tepkisi) değişir.
 */

/** 8 tuş stili. [id] kalıcı saklanan anahtardır (sıra değil): yeniden sıralama tercihi bozmaz. */
enum class ButtonStyle(val id: String, val title: String, val subtitle: String) {
    LIQUID_GLASS("liquid", "Sıvı Cam", "Işığı kıran parlak kenar, duvar kâğıdı tonunda saydam dolgu"),
    FROSTED("frosted", "Buzlu", "Buzlu cam perdesi, içe gömülü yumuşak gölge"),
    VIBRANT("vibrant", "Canlı Renk", "Renkli dolu kapsüller, net seçim"),
    GRAPHITE("graphite", "Grafit", "Düz koyu yüzey, 1px ince kenar"),
    SOFT("soft", "Yumuşak", "Çift gölgeli kabartma; basınca içe göçer"),
    HALO("halo", "Hale", "Basınca ve seçiliyken ışık halkası"),
    AURORA("aurora", "Aurora", "Yavaş akan renkli kenar (sürüşte durur)"),
    PRO_MONO("mono", "Pro Mono", "Siyah üstüne beyaz, keskin köşe, yüksek kontrast");

    companion object {
        /** Varsayılan: spec'teki katmanlı koyu sisteme en yakın stil (mevcut görünüm). */
        val Default = GRAPHITE

        fun fromId(id: String?): ButtonStyle = entries.firstOrNull { it.id == id } ?: Default
    }
}

/**
 * Tuşun anlamsal rolü.
 *  - [Primary]: birincil eylem (Oynat, Ana ekran, "Aç") — her stilde mavi (etkileşim) ya da çağıranın renk tonu.
 *  - [Secondary]: ikincil eylem (ileri/geri, kapsül düğmeler).
 *  - [Selected]: seçili segment kapsülü, seçili dock öğesi, seçili çip.
 *  - [Tile]: büyük kısayol kutusu / kart içi tuş yüzeyi.
 *  - [Ghost]: seçili olmayan segment / dock öğesi: zemin yok, yalnız basma tepkisi.
 */
enum class ButtonRole { Primary, Secondary, Selected, Tile, Ghost }

/** Bir stil + rol için çizim belirteçleri (saf veri; birim testli). */
@Immutable
data class ButtonStyleTokens(
    val style: ButtonStyle,
    val role: ButtonRole,
    /** Dolgu: dikey degrade üst/alt (aynıysa düz). */
    val fillTop: Color,
    val fillBottom: Color,
    /** Köşegen renk tonu (Sıvı Cam: duvar kâğıdı vurgusu). Saydamsa çizilmez. */
    val tint: Color = Color.Transparent,
    val borderWidth: Dp = 0.dp,
    val borderColor: Color = Color.Transparent,
    /** Akan degrade kenar (Aurora). */
    val gradientBorder: Boolean = false,
    /** Speküler kenar + üst ışık süzmesi yoğunluğu (Sıvı Cam). 0 = yok. */
    val rimAlpha: Float = 0f,
    /** İç gölge yoğunluğu (Buzlu, Yumuşak-seçili). 0 = yok. */
    val innerShadowAlpha: Float = 0f,
    /** Dış çift gölge (Yumuşak): sağ-alt koyu, sol-üst açık. */
    val shadowDark: Color = Color.Transparent,
    val shadowLight: Color = Color.Transparent,
    val shadowOffset: Dp = 0.dp,
    /** Hale: sürekli ve basılıyken eklenen ışık halkası yoğunluğu. */
    val glow: Color = Color.Transparent,
    val glowRest: Float = 0f,
    val glowPressed: Float = 0f,
    /** Basılıyken ölçek (iOS dokunma geri bildirimi) ve parlaklık örtüsü (+ beyaz, − siyah). */
    val pressedScale: Float = PressedScale,
    val pressedBrightness: Float = 0.08f,
    /** Köşe tavanı: null = çağıranın şekli; değer → en çok bu yarıçap (Pro Mono keskin köşe). */
    val cornerCap: Dp? = null,
    /** Simge / etiket rengi. */
    val content: Color,
    /** Nötr seçili yüzeyde simge mavi (etkileşim) mi olsun (dock). Dolu renkli seçimde false. */
    val accentContent: Boolean = true,
) {
    companion object {
        const val PressedScale = 0.94f
    }
}

/**
 * Stil + rol → belirteçler. [accent] dekoratif ton (duvar kâğıdı vurgusu; yalnız Sıvı Cam dolgusunda);
 * [tint] verilirse birincil eylemin rengi (ör. kırmızı "Sıfırla"), yoksa [ApplePalette.blue].
 */
fun buttonTokens(
    style: ButtonStyle,
    role: ButtonRole,
    p: ApplePalette,
    accent: Color = p.blue,
    tint: Color? = null,
): ButtonStyleTokens {
    val dark = p.dark
    val action = tint ?: p.blue
    val white = Color.White
    val black = Color.Black
    if (role == ButtonRole.Ghost) {
        return ButtonStyleTokens(
            style, role, Color.Transparent, Color.Transparent,
            content = if (style == ButtonStyle.PRO_MONO && dark) white else p.secondaryLabel,
            pressedBrightness = if (dark) 0.10f else -0.06f,
            cornerCap = if (style == ButtonStyle.PRO_MONO) MonoCorner else null,
        )
    }
    return when (style) {
        ButtonStyle.GRAPHITE -> when (role) {
            ButtonRole.Primary -> ButtonStyleTokens(style, role, action, action, content = white, pressedBrightness = -0.10f, accentContent = false)
            ButtonRole.Selected -> ButtonStyleTokens(
                style, role, if (dark) GraphiteSelected else white, if (dark) GraphiteSelected else white,
                borderWidth = 1.dp, borderColor = p.border, content = p.label,
            )
            else -> ButtonStyleTokens(
                style, role, p.surfaceElevated, p.surfaceElevated, borderWidth = 1.dp, borderColor = p.border,
                content = p.label, pressedBrightness = if (dark) 0.08f else -0.06f,
            )
        }

        ButtonStyle.LIQUID_GLASS -> when (role) {
            ButtonRole.Primary -> ButtonStyleTokens(
                style, role, action.copy(alpha = 0.92f), action.copy(alpha = 0.70f),
                rimAlpha = 0.70f, content = white, pressedBrightness = 0.12f, accentContent = false,
            )
            ButtonRole.Selected -> ButtonStyleTokens(
                style, role,
                if (dark) white.copy(alpha = 0.24f) else white.copy(alpha = 0.92f),
                if (dark) white.copy(alpha = 0.10f) else white.copy(alpha = 0.66f),
                tint = accent.copy(alpha = 0.30f), rimAlpha = 0.80f, content = p.label,
            )
            else -> ButtonStyleTokens(
                style, role,
                if (dark) white.copy(alpha = 0.16f) else white.copy(alpha = 0.74f),
                if (dark) white.copy(alpha = 0.05f) else white.copy(alpha = 0.42f),
                tint = accent.copy(alpha = if (dark) 0.22f else 0.16f), rimAlpha = if (dark) 0.62f else 0.90f,
                content = p.label, pressedBrightness = if (dark) 0.12f else -0.05f,
            )
        }

        ButtonStyle.FROSTED -> when (role) {
            ButtonRole.Primary -> ButtonStyleTokens(
                style, role, lerp(action, white, 0.10f), action, innerShadowAlpha = 0.28f,
                content = white, pressedBrightness = -0.10f, accentContent = false,
            )
            ButtonRole.Selected -> ButtonStyleTokens(
                style, role,
                if (dark) FrostSelected.copy(alpha = 0.92f) else white.copy(alpha = 0.95f),
                if (dark) FrostSelected.copy(alpha = 0.80f) else white.copy(alpha = 0.80f),
                borderWidth = 1.dp, borderColor = white.copy(alpha = if (dark) 0.10f else 0.6f),
                innerShadowAlpha = if (dark) 0.18f else 0.06f, content = p.label,
            )
            else -> ButtonStyleTokens(
                style, role,
                if (dark) FrostFill.copy(alpha = 0.80f) else white.copy(alpha = 0.72f),
                if (dark) FrostFill.copy(alpha = 0.92f) else white.copy(alpha = 0.58f),
                borderWidth = 1.dp, borderColor = white.copy(alpha = if (dark) 0.08f else 0.55f),
                innerShadowAlpha = if (dark) 0.36f else 0.10f, content = p.label,
                pressedBrightness = if (dark) 0.08f else -0.06f,
            )
        }

        ButtonStyle.VIBRANT -> when (role) {
            ButtonRole.Primary, ButtonRole.Selected -> ButtonStyleTokens(
                style, role, lerp(action, white, 0.14f), action, content = white,
                pressedBrightness = -0.12f, accentContent = false,
            )
            ButtonRole.Tile -> ButtonStyleTokens(
                style, role, action.copy(alpha = 0.18f), action.copy(alpha = 0.12f), content = p.label,
                pressedBrightness = if (dark) 0.10f else -0.06f,
            )
            else -> ButtonStyleTokens(
                style, role, action.copy(alpha = 0.22f), action.copy(alpha = 0.22f), content = action,
                pressedBrightness = if (dark) 0.10f else -0.06f, accentContent = false,
            )
        }

        ButtonStyle.SOFT -> {
            val top = if (dark) SoftDarkTop else SoftLightTop
            val bottom = if (dark) SoftDarkBottom else SoftLightBottom
            val sd = if (dark) black.copy(alpha = 0.60f) else black.copy(alpha = 0.16f)
            val sl = if (dark) white.copy(alpha = 0.06f) else white.copy(alpha = 0.95f)
            when (role) {
                ButtonRole.Primary -> ButtonStyleTokens(
                    style, role, lerp(action, white, 0.12f), lerp(action, black, 0.12f),
                    shadowDark = sd, shadowLight = sl, shadowOffset = 4.dp, content = white,
                    pressedBrightness = -0.08f, accentContent = false,
                )
                // Seçili: içe göçmüş (degrade ters, dış gölge yok, iç gölge).
                ButtonRole.Selected -> ButtonStyleTokens(
                    style, role, bottom, top, innerShadowAlpha = if (dark) 0.45f else 0.12f, content = p.label,
                )
                else -> ButtonStyleTokens(
                    style, role, top, bottom, shadowDark = sd, shadowLight = sl, shadowOffset = 4.dp,
                    content = p.label, pressedBrightness = 0f,
                )
            }
        }

        ButtonStyle.HALO -> when (role) {
            ButtonRole.Primary -> ButtonStyleTokens(
                style, role, action, action, glow = action, glowRest = 0.22f, glowPressed = 0.55f,
                content = white, pressedBrightness = 0.06f, accentContent = false,
            )
            ButtonRole.Selected -> ButtonStyleTokens(
                style, role, action.copy(alpha = 0.20f), action.copy(alpha = 0.20f),
                borderWidth = 1.5.dp, borderColor = action.copy(alpha = 0.85f),
                glow = action, glowRest = 0.30f, glowPressed = 0.55f, content = p.label,
            )
            else -> ButtonStyleTokens(
                style, role, if (dark) HaloFill else white, if (dark) HaloFill else white,
                borderWidth = 1.dp, borderColor = action.copy(alpha = 0.32f),
                glow = action, glowRest = 0f, glowPressed = 0.60f, content = p.label, pressedBrightness = 0.04f,
            )
        }

        ButtonStyle.AURORA -> when (role) {
            ButtonRole.Primary -> ButtonStyleTokens(
                style, role, action, lerp(action, p.indigo, 0.55f), content = white,
                pressedBrightness = 0.10f, accentContent = false,
            )
            ButtonRole.Selected -> ButtonStyleTokens(
                style, role,
                if (dark) white.copy(alpha = 0.12f) else white, if (dark) white.copy(alpha = 0.06f) else white,
                borderWidth = 2.dp, gradientBorder = true, content = p.label,
            )
            else -> ButtonStyleTokens(
                style, role, if (dark) AuroraFill else white, if (dark) AuroraFill else white,
                borderWidth = 1.5.dp, gradientBorder = true, content = p.label,
                pressedBrightness = if (dark) 0.10f else -0.05f,
            )
        }

        ButtonStyle.PRO_MONO -> {
            // Gece: siyah zemin + beyaz; gündüz de siyah tuş (açık zeminde en yüksek kontrast). Seçili/birincil ters.
            val inverse = if (dark) white else black
            val inverseContent = if (dark) black else white
            when (role) {
                ButtonRole.Primary, ButtonRole.Selected -> ButtonStyleTokens(
                    style, role, inverse, inverse, content = inverseContent,
                    pressedBrightness = if (dark) -0.14f else 0.18f, cornerCap = MonoCorner, accentContent = false,
                )
                else -> ButtonStyleTokens(
                    style, role, black, black,
                    borderWidth = 1.5.dp, borderColor = white.copy(alpha = if (role == ButtonRole.Tile) 0.30f else 0.85f),
                    content = white, pressedBrightness = 0.18f, cornerCap = MonoCorner, accentContent = false,
                )
            }
        }
    }
}

/** Pro Mono: keskin köşe tavanı. */
val MonoCorner: Dp = 10.dp

private val GraphiteSelected = Color(0xFF3A3F4A)
private val FrostFill = Color(0xFF2A2F3A)
private val FrostSelected = Color(0xFF454B58)
private val SoftDarkTop = Color(0xFF1E222B)
private val SoftDarkBottom = Color(0xFF13161C)
private val SoftLightTop = Color(0xFFF7F8FA)
private val SoftLightBottom = Color(0xFFE1E4EA)
private val HaloFill = Color(0xFF181B22)
private val AuroraFill = Color(0xFF15181F)

/** Aurora kenarının renkleri (paletin sistem renkleri; döngü kapalı). */
fun auroraColors(p: ApplePalette): List<Color> = listOf(p.indigo, p.pink, p.teal, p.blue, p.indigo)

/** Basma yayı: ~250 ms'de oturur, hafif canlılık (iOS dokunma). */
private val PressSpring = spring<Float>(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium)

// ------------------------------------------------------------------ CompositionLocal'ler

/** Etkin tuş stili. Sağlanmadıysa [ButtonStyle.Default] (ör. aracın göstergesi penceresi). */
val LocalButtonStyle = staticCompositionLocalOf { ButtonStyle.Default }

/** Dekoratif vurgu (duvar kâğıdı rengi); null → paletin mavisi. */
val LocalButtonAccent = staticCompositionLocalOf<Color?> { null }

/** Aurora kenar evresi (0..1). null → durağan (sürüşte ya da başka stil). */
val LocalAuroraPhase = staticCompositionLocalOf<State<Float>?> { null }

/**
 * Seçili tuş stilini ve duvar kâğıdı vurgusunu sağlar (uygulama kökünde ve diyaloglarda).
 * [reduceMotion] (sürüş) → Aurora kenarı durur (dikkat dağıtan sürekli animasyon yok) ve kare üretimi tamamen kesilir.
 */
@Composable
fun ProvideButtonStyle(
    reduceMotion: Boolean = false,
    /** Verilirse aynı anda [LocalApplePalette] olarak da sağlanır (kök tek sarmalayıcıyla). */
    palette: ApplePalette? = null,
    content: @Composable () -> Unit,
) {
    val store = rememberButtonStyleStore()
    val style by store.style.collectAsState()
    val p = palette ?: LocalApplePalette.current
    val accent = rememberWallpaper(p)?.accent
    val phase: State<Float>? = if (style == ButtonStyle.AURORA && !reduceMotion) {
        val t = rememberInfiniteTransition(label = "aurora")
        t.animateFloat(0f, 1f, infiniteRepeatable(tween(AuroraPeriodMs, easing = LinearEasing)), label = "auroraPhase")
    } else null
    CompositionLocalProvider(
        LocalApplePalette provides p,
        LocalButtonStyle provides style,
        LocalButtonAccent provides accent,
        LocalAuroraPhase provides phase,
        content = content,
    )
}

/** Aurora kenarının bir tam dönüşü (yavaş: göz ucuyla fark edilir, dikkat çekmez). */
const val AuroraPeriodMs = 14_000

/** Etkin stil + rol için belirteçler (bileşenlerin içerik rengi vb. için). */
@Composable
fun rememberButtonTokens(role: ButtonRole, tint: Color? = null): ButtonStyleTokens {
    val style = LocalButtonStyle.current
    val p = LocalApplePalette.current
    val accent = LocalButtonAccent.current ?: p.blue
    return remember(style, role, p, accent, tint) { buttonTokens(style, role, p, accent, tint) }
}

/** Stilin şekli: Pro Mono köşe tavanı uygular (daire / kapsül → keskin squircle; yarıçap kısa kenarla sınırlı). */
fun ButtonStyleTokens.shapeFor(base: Shape): Shape = cornerCap?.let { ContinuousRoundedShape(it) } ?: base

// ------------------------------------------------------------------ Modifier

/**
 * Stilize tuş yüzeyi + dokunma. Sıra: basma ölçeği (yay, 0.94) → yüzey çizimi (gölge/hale dışarı taşabilir) →
 * şekle kırpma → tıklama (dalga efekti yok; Apple gibi parlaklık örtüsü). [onClick] null → yalnız yüzey (ör. seçili
 * segment kapsülü; tıklamayı kapsayıcı alır — [interactionSource] verilirse basma tepkisi yine çizilir).
 * [enabled] false → %45 opaklık, dokunma yok.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.styledButton(
    role: ButtonRole,
    shape: Shape,
    onClick: (() -> Unit)?,
    enabled: Boolean = true,
    tint: Color? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    semanticRole: Role? = Role.Button,
    /** Dokunmayı kapsayıcı alıyorsa (ör. dock: simge + etiket) onun kaynağı; basma tepkisi yine bu yüzeyde görünür. */
    interactionSource: MutableInteractionSource? = null,
): Modifier = composed {
    val t = rememberButtonTokens(role, tint)
    val own = remember { MutableInteractionSource() }
    val source = interactionSource ?: own
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed && enabled) 1f else 0f, PressSpring, label = "press")
    val aurora = LocalAuroraPhase.current
    val p = LocalApplePalette.current
    val ring = remember(p) { auroraColors(p) }
    val effShape = t.shapeFor(shape)
    this
        .graphicsLayer {
            val s = 1f - (1f - t.pressedScale) * press
            scaleX = s
            scaleY = s
            alpha = if (enabled) 1f else 0.45f
        }
        .buttonSurface(t, effShape, { press }, aurora, ring)
        .clip(effShape)
        .then(
            if (onClick != null && enabled) Modifier.combinedClickable(
                interactionSource = source, indication = null, role = semanticRole,
                onLongClick = onLongClick, onLongClickLabel = onLongClickLabel, onClick = onClick,
            ) else Modifier,
        )
}

/** Yalnız yüzey (tıklamasız, basılı değil): önizlemeler ve seçili kapsül için. */
fun Modifier.styledSurface(role: ButtonRole, shape: Shape): Modifier = styledButton(role, shape, onClick = null)

/** Yüzey çizimi: Path + Brush; her kare yalnız basma/aurora evresi okunur (yeniden kompozisyon yok). */
private fun Modifier.buttonSurface(
    t: ButtonStyleTokens,
    shape: Shape,
    press: () -> Float,
    aurora: State<Float>?,
    ring: List<Color>,
): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = Path().apply { addOutline(outline) }
    val fill = if (t.fillTop == t.fillBottom) SolidColor(t.fillTop) else Brush.verticalGradient(listOf(t.fillTop, t.fillBottom))
    val tintBrush = if (t.tint.alpha > 0f) Brush.linearGradient(
        listOf(t.tint, Color.Transparent), start = Offset.Zero, end = Offset(size.width, size.height),
    ) else null
    val rim = if (t.rimAlpha > 0f) Brush.linearGradient(
        0f to Color.White.copy(alpha = t.rimAlpha),
        0.42f to Color.White.copy(alpha = t.rimAlpha * 0.10f),
        0.70f to Color.Transparent,
        1f to Color.White.copy(alpha = t.rimAlpha * 0.38f),
        start = Offset.Zero, end = Offset(size.width * 0.7f, size.height),
    ) else null
    val sheen = if (t.rimAlpha > 0f) Brush.verticalGradient(
        0f to Color.White.copy(alpha = t.rimAlpha * 0.26f), 0.48f to Color.Transparent,
        startY = 0f, endY = size.height,
    ) else null
    // Sıvı Cam: alt kenarda ışığın kırıldığı ince renkli süzme (duvar kâğıdı tonu).
    val caustic = if (t.rimAlpha > 0f && t.tint.alpha > 0f) Brush.verticalGradient(
        0.72f to Color.Transparent, 1f to t.tint.copy(alpha = minOf(1f, t.tint.alpha * 1.6f)),
        startY = 0f, endY = size.height,
    ) else null
    val bw = t.borderWidth.toPx()
    val off = t.shadowOffset.toPx()
    val hairline = 1.dp.toPx()
    val glowStep = 3.dp.toPx()
    val innerWide = 10.dp.toPx()
    val innerNarrow = 3.dp.toPx()
    val dy = 1.5.dp.toPx()
    val r = maxOf(size.width, size.height) / 2f
    val c = Offset(size.width / 2f, size.height / 2f)
    onDrawBehind {
        val pr = press()
        // 1) Yumuşak: dış çift gölge (3 katman ≈ bulanıklık); basınca söner (içe göçme).
        if (off > 0f) {
            val k = 1f - pr
            if (k > 0.01f) for (i in 1..3) {
                val f = i / 3f
                translate(off * f, off * f) { drawPath(path, t.shadowDark.copy(alpha = t.shadowDark.alpha / 3f * k)) }
                translate(-off * f, -off * f) { drawPath(path, t.shadowLight.copy(alpha = t.shadowLight.alpha / 3f * k)) }
            }
        }
        // 2) Hale: kenarın dışına taşan yumuşak ışık halkaları.
        val glowA = t.glowRest + (t.glowPressed - t.glowRest) * pr
        if (glowA > 0.005f) for (i in 1..3) {
            drawPath(path, t.glow.copy(alpha = glowA / (i * 1.6f)), style = Stroke(width = glowStep * i * 2f))
        }
        // 3) Dolgu + ton.
        drawPath(path, fill)
        tintBrush?.let { drawPath(path, it) }
        // 4) İç gölge (Buzlu / Yumuşak seçili): üstte daha koyu, kenarda yumuşak bant.
        val inner = t.innerShadowAlpha + if (t.style == ButtonStyle.SOFT && t.role != ButtonRole.Selected) 0.30f * pr else 0f
        if (inner > 0.005f) clipPath(path) {
            translate(0f, dy) { drawPath(path, Color.Black.copy(alpha = inner * 0.55f), style = Stroke(width = innerWide)) }
            drawPath(path, Color.Black.copy(alpha = inner * 0.45f), style = Stroke(width = innerNarrow))
        }
        // 5) Sıvı Cam: üst ışık süzmesi + alt kırılma + speküler kenar.
        if (sheen != null) clipPath(path) {
            drawRect(sheen)
            caustic?.let { drawRect(it) }
        }
        rim?.let { drawPath(path, it, style = Stroke(width = hairline * 1.5f)) }
        // 6) Kenar: Aurora akan degrade, diğerleri düz.
        if (t.gradientBorder && bw > 0f) {
            val a = (aurora?.value ?: 0.125f) * 2f * Math.PI.toFloat()
            val dx = cos(a) * r
            val dyy = sin(a) * r
            drawPath(
                path,
                Brush.linearGradient(ring, start = Offset(c.x - dx, c.y - dyy), end = Offset(c.x + dx, c.y + dyy)),
                style = Stroke(width = bw),
            )
        } else if (bw > 0f && t.borderColor.alpha > 0f) {
            drawPath(path, t.borderColor, style = Stroke(width = bw))
        }
        // 7) Basma parlaklığı (Apple: dalga yok, yüzey aydınlanır / kararır).
        val b = t.pressedBrightness * pr
        if (abs(b) > 0.003f) drawPath(path, (if (b > 0f) Color.White else Color.Black).copy(alpha = abs(b)))
    }
}

// ------------------------------------------------------------------ kalıcılık

/** Tuş stili tercihi (kendi SharedPreferences dosyası; [WallpaperStore] gibi core:ui içinde). */
class ButtonStyleStore private constructor(app: Context) {
    private val prefs = app.getSharedPreferences("bivaydi_button_style", Context.MODE_PRIVATE)
    private val _style = MutableStateFlow(ButtonStyle.fromId(prefs.getString(KEY, null)))
    val style: StateFlow<ButtonStyle> = _style.asStateFlow()

    fun select(style: ButtonStyle) {
        _style.value = style
        prefs.edit().putString(KEY, style.id).apply()
    }

    companion object {
        private const val KEY = "button_style"
        @Volatile private var instance: ButtonStyleStore? = null
        fun get(context: Context): ButtonStyleStore =
            instance ?: synchronized(this) { instance ?: ButtonStyleStore(context.applicationContext).also { instance = it } }
    }
}

@Composable
fun rememberButtonStyleStore(): ButtonStyleStore {
    val ctx = LocalContext.current
    return remember { ButtonStyleStore.get(ctx) }
}

/** Önizleme için yalnız tek bir stili sağlar (seçicideki kartlar; Aurora önizlemesi durağan). */
@Composable
fun PreviewButtonStyle(style: ButtonStyle, content: @Composable () -> Unit) {
    val still = remember { mutableStateOf(0.125f) }
    CompositionLocalProvider(
        LocalButtonStyle provides style,
        LocalAuroraPhase provides (if (style == ButtonStyle.AURORA) LocalAuroraPhase.current ?: still else null),
        content = content,
    )
}
