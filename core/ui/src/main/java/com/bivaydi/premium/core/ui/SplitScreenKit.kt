package com.bivaydi.premium.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * Bölünmüş ekran yapı taşları (iPadOS Split View dili): iki bölme + sürüklenebilir ayırıcı, bölme başlığı,
 * içerik seçici, tek ekranda üst ortadaki çoklu görev noktaları ve sakin yer tutucular.
 * Ölçüler [SplitTokens]'tan gelir; renkler yalnız [ApplePalette].
 */

/** Bölmelerin dizilişi: yan yana (sol | sağ) ya da üst-alt. */
enum class SplitAxis { SideBySide, Stacked }

/** Ayırıcı oranı (ilk bölmenin payı): sınırlar, yakalama noktaları. Saf mantık (birim testli). */
object SplitRatio {
    const val MIN = 0.25f
    const val MAX = 0.75f
    const val DEFAULT = 0.5f
    /** Bırakınca bu noktalara [SNAP_DISTANCE] içindeyse yaylanarak oturur: 1/3, 1/2, 2/3. */
    val SNAP_POINTS: List<Float> = listOf(1f / 3f, 0.5f, 2f / 3f)
    const val SNAP_DISTANCE = 0.05f

    fun clamp(r: Float): Float = if (r.isNaN() || r.isInfinite()) DEFAULT else r.coerceIn(MIN, MAX)

    /** Bırakma anındaki hedef: en yakın yakalama noktası yeterince yakınsa o, değilse sınırlanmış oran. */
    fun snap(r: Float): Float {
        val c = clamp(r)
        val nearest = SNAP_POINTS.minByOrNull { abs(it - c) } ?: return c
        return if (abs(nearest - c) <= SNAP_DISTANCE) nearest else c
    }

    /** Sürükleme: başlangıç oranı + piksel kayması / toplam uzunluk; her zaman [MIN]..[MAX]. */
    fun dragged(start: Float, deltaPx: Float, totalPx: Float): Float =
        if (totalPx <= 0f) clamp(start) else clamp(clamp(start) + deltaPx / totalPx)
}

/** [SplitPaneLayout] çocuk kimlikleri. */
enum class SplitSlot { Pane, Divider }

/**
 * İki bölme + ayırıcı yerleşimi. Çocuklar [Modifier.layoutId] ile [SplitSlot.Pane] / [SplitSlot.Divider] işaretlenir;
 * bölmeler kompozisyon sırasıyla yerleşir (çağıran `key(id)` ile sıralarsa yer değiştirmede bölme içeriği yeniden
 * oluşturulmaz: kamera/harita/oynatıcı kopmaz). Tek bölme varsa tam alanı alır.
 * [reveal] 0 → yalnız ilk bölme tam alan, 1 → tam bölünmüş (açılış yayı).
 */
@Composable
fun SplitPaneLayout(
    axis: SplitAxis,
    ratio: Float,
    reveal: Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val panes = measurables.filter { it.layoutId == SplitSlot.Pane }
        val divider = measurables.firstOrNull { it.layoutId == SplitSlot.Divider }
        if (panes.size < 2) {
            val p = panes.firstOrNull()?.measure(Constraints.fixed(w, h))
            layout(w, h) { p?.place(0, 0) }
        } else {
            val side = axis == SplitAxis.SideBySide
            val total = if (side) w else h
            val cross = if (side) h else w
            val gap = SplitTokens.DividerTouch.roundToPx().coerceAtMost(total / 4)
            val avail = (total - gap).coerceAtLeast(0)
            val firstTarget = (avail * SplitRatio.clamp(ratio)).roundToInt()
            val secondSize = avail - firstTarget
            val f = reveal.coerceIn(0f, 1f)
            val firstSize = (total + (firstTarget - total) * f).roundToInt().coerceIn(0, total)
            fun fixed(main: Int) = if (side) Constraints.fixed(main, cross) else Constraints.fixed(cross, main)
            val a = panes[0].measure(fixed(firstSize))
            val b = panes[1].measure(fixed(secondSize))
            val d = divider?.measure(fixed(gap))
            layout(w, h) {
                val dividerAt = firstSize
                val secondAt = firstSize + gap
                a.place(0, 0)
                if (side) { d?.place(dividerAt, 0); b.place(secondAt, 0) } else { d?.place(0, dividerAt); b.place(0, secondAt) }
            }
        }
    }
}

/**
 * Ayırıcı: [SplitTokens.DividerTouch] dokunma bandı, ortada görünür 6×64dp tutamak.
 * Sürükleme piksel kaymasını bildirir; bırakınca [onDragEnd] (çağıran yakalama yayını oynatır); çift dokunma 1/2.
 */
@Composable
fun SplitDivider(
    axis: SplitAxis,
    onDragStart: () -> Unit,
    onDrag: (deltaPx: Float) -> Unit,
    onDragEnd: () -> Unit,
    onDoubleTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalApplePalette.current
    var dragging by remember { mutableStateOf(false) }
    val drag by rememberUpdatedState(onDrag)
    val start by rememberUpdatedState(onDragStart)
    val end by rememberUpdatedState(onDragEnd)
    val reset by rememberUpdatedState(onDoubleTap)
    val thick by animateDpAsState(
        if (dragging) SplitTokens.HandleThicknessActive else SplitTokens.HandleThickness, appleSpring(), label = "handle",
    )
    val color by animateColorAsState(if (dragging) p.blue else p.label.copy(alpha = 0.38f), appleSpring(), label = "handleColor")
    val side = axis == SplitAxis.SideBySide
    Box(
        modifier
            .then(if (side) Modifier.fillMaxHeight().width(SplitTokens.DividerTouch) else Modifier.fillMaxWidth().height(SplitTokens.DividerTouch))
            .semantics { contentDescription = "Bölme ayırıcı: sürükleyin, çift dokunun ortalar" }
            .pointerInputDrag(axis, onStart = { dragging = true; start() }, onDelta = { drag(it) }, onEnd = { dragging = false; end() })
            .pointerInputDoubleTap { reset() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .then(if (side) Modifier.width(thick).height(SplitTokens.HandleLength) else Modifier.height(thick).width(SplitTokens.HandleLength))
                .clip(CircleShape)
                .background(color),
        )
    }
}

private fun Modifier.pointerInputDrag(axis: SplitAxis, onStart: () -> Unit, onDelta: (Float) -> Unit, onEnd: () -> Unit): Modifier =
    this.then(
        Modifier.pointerInput(axis) {
            detectDragGestures(
                onDragStart = { onStart() },
                onDragEnd = { onEnd() },
                onDragCancel = { onEnd() },
            ) { change, amount ->
                change.consume()
                onDelta(if (axis == SplitAxis.SideBySide) amount.x else amount.y)
            }
        },
    )

private fun Modifier.pointerInputDoubleTap(onDoubleTap: () -> Unit): Modifier =
    this.then(Modifier.pointerInput(Unit) { detectTapGestures(onDoubleTap = { onDoubleTap() }) })

/** Bölme içeriği seçici öğesi. */
@Immutable
data class SplitPickerOption(val id: String, val title: String, val icon: ImageVector, val tint: Color)

/**
 * Bölme başlığı: küçük cam çubuk. Solda içerik seçici (simge + başlık + ⌄, ≥56dp), sağda yer değiştir ve kapat (56dp).
 * Odaklı bölmede başlık birincil renkte ve yanında mavi nokta; diğerinde ikincil renkte.
 */
@Composable
fun SplitPaneHeader(
    title: String,
    icon: ImageVector,
    tint: Color,
    focused: Boolean,
    axis: SplitAxis,
    onPick: () -> Unit,
    onSwap: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalApplePalette.current
    val titleColor by animateColorAsState(if (focused) p.label else p.secondaryLabel, appleSpring(), label = "paneTitle")
    Row(
        modifier.fillMaxWidth().height(SplitTokens.HeaderHeight).appleMaterial(p, SplitTokens.HeaderCorner),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(SplitTokens.HeaderCorner)).clickable(onClick = onPick)
                .semantics { contentDescription = "Bu bölmenin içeriğini değiştir: $title" }
                .padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IconTile(icon, tint, 32.dp)
            Text(
                title, style = textStyle(SplitTokens.TitleText, FontWeight.SemiBold, titleColor),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            Icon(Icons.Rounded.ExpandMore, null, tint = p.secondaryLabel, modifier = Modifier.size(22.dp))
            if (focused) StatusDot(p.blue, 8.dp)
        }
        HeaderIconButton(if (axis == SplitAxis.SideBySide) Icons.Rounded.SwapHoriz else Icons.Rounded.SwapVert, "Bölmelerin yerini değiştir", onSwap)
        HeaderIconButton(Icons.Rounded.Close, "Bölmeyi kapat", onClose)
    }
}

@Composable
private fun HeaderIconButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    val p = LocalApplePalette.current
    Box(
        Modifier.size(SplitTokens.HeaderHeight).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(p.fill), contentAlignment = Alignment.Center) {
            Icon(icon, description, tint = p.label, modifier = Modifier.size(22.dp))
        }
    }
}

/**
 * Bölme içerik seçicisi (cam pano): kutucuk ızgarası + düzen seçimi (yan yana / üst-alt, o anki ekran yönü için).
 * Çağıran bir Popup içinde gösterir.
 */
@Composable
fun SplitPickerSheet(
    options: List<SplitPickerOption>,
    selectedId: String?,
    axis: SplitAxis,
    axisCaption: String,
    onPick: (String) -> Unit,
    onAxis: (SplitAxis) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalApplePalette.current
    Column(
        modifier.widthIn(max = SplitTokens.PickerTileWidth * SplitTokens.PickerColumns + SplitTokens.PickerPadding * 2 + 16.dp)
            .appleMaterial(p, SplitTokens.PickerCorner)
            .verticalScroll(rememberScrollState())
            .padding(SplitTokens.PickerPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("BU BÖLMEDE AÇ", style = eyebrow(SplitTokens.EyebrowText, p.secondaryLabel), modifier = Modifier.padding(start = 8.dp))
        options.chunked(SplitTokens.PickerColumns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { o -> PickerTile(o, o.id == selectedId) { onPick(o.id) } }
            }
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(1.dp).background(p.separator))
        Text(axisCaption.uppercase(), style = eyebrow(SplitTokens.EyebrowText, p.secondaryLabel), modifier = Modifier.padding(start = 8.dp))
        CupertinoSegmented(
            options = listOf("Yan yana", "Üst-alt"),
            selected = if (axis == SplitAxis.SideBySide) 0 else 1,
            onSelect = { onAxis(if (it == 0) SplitAxis.SideBySide else SplitAxis.Stacked) },
            large = true,
        )
    }
}

@Composable
private fun PickerTile(o: SplitPickerOption, selected: Boolean, onClick: () -> Unit) {
    val p = LocalApplePalette.current
    val shape = RoundedCornerShape(20.dp)
    val bg by animateColorAsState(if (selected) p.blue.copy(alpha = 0.16f) else Color.Transparent, appleSpring(), label = "tileBg")
    Row(
        Modifier.width(SplitTokens.PickerTileWidth).height(SplitTokens.PickerTile).clip(shape).background(bg)
            .border(1.dp, if (selected) p.blue.copy(alpha = 0.6f) else Color.Transparent, shape)
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconTile(o.icon, o.tint, SplitTokens.PickerIcon)
        Text(
            o.title, style = textStyle(SplitTokens.LabelText, FontWeight.Medium, p.label),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Çoklu görev noktaları (iPadOS): tek ekranda içerik alanının üst ortasında üç küçük nokta. Dokununca bölünmüş ekran açılır.
 * Görsel küçük, dokunma alanı [SplitTokens.QuickControlWidth]×[SplitTokens.QuickControlHeight].
 */
@Composable
fun SplitQuickControl(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    Box(
        modifier.width(SplitTokens.QuickControlWidth).height(SplitTokens.QuickControlHeight)
            .clip(RoundedCornerShape(50)).clickable(onClick = onClick)
            .semantics { contentDescription = "Bölünmüş ekran" },
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(
            Modifier.padding(top = 4.dp).clip(RoundedCornerShape(50)).background(p.fill).padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(SplitTokens.DotGap),
        ) {
            repeat(3) { Box(Modifier.size(SplitTokens.DotSize).clip(CircleShape).background(p.label.copy(alpha = 0.55f))) }
        }
    }
}

/** Kamera öbür bölmedeyken bu bölmede: sakin kart + "Buraya al" (sahipliği devralır). */
@Composable
fun CameraElsewhereCard(title: String, onTakeHere: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    CalmPlaceholder(
        icon = Icons.Rounded.Videocam,
        tint = p.gray,
        eyebrowText = title,
        headline = "Kamera diğer bölmede",
        body = "Araçta tek kamera görüntüsü açılabilir. Bu bölmede göstermek için buraya alın; öbür bölme beklemeye geçer.",
        modifier = modifier,
    ) {
        PillButton("Buraya al", onClick = onTakeHere, primary = true, modifier = Modifier.height(TouchTarget))
    }
}

/** Canlı harita sınırı dolunca: duran harita yer tutucusu (ekranda en fazla 2 canlı harita). */
@Composable
fun PausedMapPlaceholder(modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    CalmPlaceholder(
        icon = Icons.Rounded.Map,
        tint = p.gray,
        eyebrowText = "Harita",
        headline = "Harita beklemede",
        body = "Ekranda aynı anda en fazla 2 canlı harita açık kalır. Öbür haritalardan biri kapanınca burası canlanır.",
        modifier = modifier,
        compactBody = true,
    )
}

@Composable
private fun CalmPlaceholder(
    icon: ImageVector,
    tint: Color,
    eyebrowText: String,
    headline: String,
    body: String,
    modifier: Modifier,
    compactBody: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    val p = LocalApplePalette.current
    Box(
        modifier.clip(ContinuousRoundedShape(SplitTokens.PaneCorner))
            .background(Brush.verticalGradient(listOf(p.surface, p.background)))
            .border(1.dp, p.border, ContinuousRoundedShape(SplitTokens.PaneCorner)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(32.dp).widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatusGlyph(icon, tint, 72.dp)
            Text(eyebrowText.uppercase(), style = eyebrow(SplitTokens.EyebrowText, p.secondaryLabel), maxLines = 1)
            Text(headline, style = textStyle(SplitTokens.HeadlineText, FontWeight.SemiBold, p.label), textAlign = TextAlign.Center, maxLines = 2)
            Text(
                body, style = textStyle(SplitTokens.LabelText, FontWeight.Normal, p.secondaryLabel),
                textAlign = TextAlign.Center, maxLines = if (compactBody) 3 else 4, overflow = TextOverflow.Ellipsis,
            )
            if (action != null) { Spacer(Modifier.height(4.dp)); action() }
        }
    }
}
