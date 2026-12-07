package com.bivaydi.premium.core.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Araç kontrol çubuğu: ekranın en altında tam genişlik, BYD'nin kendi çubuğunun yerine uygulamanın dilinde.
 * HİÇBİR öğe araca komut göndermez: [onItem] çağıranın (uygulama kökü) eylemidir — geri/ana ekran/BYD ana ekranı,
 * BYD'nin kendi klima/koltuk/buğu/fan/araç ekranlarını AÇMAK, medya tuşu ve ünitenin medya sesi, uygulama içi sayfalar.
 *
 * Her grup kendi tasarımıyla ([CarBarStyle]) çizilir; çubuk sığmazsa önce sıkışır, sonra yana kayar (kenar solması).
 * Uzun basma (herhangi bir öğe ya da boş zemin) → [onEdit] ("Kontrol çubuğunu düzenle").
 * [interactive] false → önizleme (dokunma yok).
 */
@Composable
fun CarControlBar(
    config: CarBarConfig,
    live: CarBarLive,
    onItem: (CarBarItem) -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
) {
    // Çubuk dock gibi gece/gündüz hep katmanlı koyu (aracın çerçevesiyle bütün).
    CompositionLocalProvider(LocalApplePalette provides ApplePalette.Dark) {
        BoxWithConstraints(modifier.fillMaxWidth()) {
            val plan = remember(config, maxWidth) { CarBarLayout.plan(config, maxWidth.value.toInt()) }
            if (plan.isEmpty) return@BoxWithConstraints
            val h = plan.heightDp.dp
            val scroll = rememberScrollState()
            val viewport = maxWidth
            val bgSource = remember { MutableInteractionSource() }
            Box(
                Modifier.fillMaxWidth().height(h)
                    .background(Brush.verticalGradient(listOf(CarBarTokens.SurfaceTop, CarBarTokens.SurfaceBottom)))
                    .then(
                        if (interactive) Modifier.longPressOnly(bgSource, onEdit) else Modifier,
                    ),
            ) {
                // Üst kenarda 1dp ince ayraç (gölge yok; katman farkı).
                Box(Modifier.fillMaxWidth().height(1.dp).background(CarBarTokens.Hairline).align(Alignment.TopCenter))
                Row(
                    Modifier.fillMaxSize()
                        .horizontalFadeEdges(scroll.canScrollBackward, scroll.canScrollForward)
                        .horizontalScroll(scroll),
                ) {
                    Row(
                        // En az görünüm genişliği: gruplar çubuğa yayılır (BYD çubuğu gibi); sığmazsa içerik kadar uzar ve kayar.
                        Modifier.widthIn(min = viewport).fillMaxHeight().padding(horizontal = plan.edgeDp.dp),
                        horizontalArrangement = if (plan.entries.size >= 3 && !plan.scroll) Arrangement.SpaceBetween
                        else Arrangement.spacedBy(plan.groupGapDp.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        plan.entries.forEachIndexed { i, e ->
                            if (i > 0 && !e.style.island && !plan.entries[i - 1].style.island) {
                                // Şerit grupları arasında ince dikey ayraç (adacıklar zaten ayrık).
                                GroupSeparator(h)
                            }
                            CarBarGroupView(e.group, e.style, plan.heightDp, plan.dense, live, if (interactive) onItem else null, if (interactive) onEdit else null)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupSeparator(barHeight: Dp) {
    Box(Modifier.width(1.dp).height(barHeight * CarBarTokens.SeparatorHeightFraction).background(CarBarTokens.Hairline))
}

/**
 * Tek bir grup, verilen tasarımla. Önizlemelerde de kullanılır ([onItem] null → dokunma yok).
 * Tuş yüzeyi o grubun [CarBarStyle.buttonStyle]'ı ile çizilir (genel tuş stilinden bağımsız).
 */
@Composable
internal fun CarBarGroupView(
    group: CarBarGroup,
    style: CarBarStyle,
    heightDp: Int,
    dense: Boolean,
    live: CarBarLive,
    onItem: ((CarBarItem) -> Unit)?,
    onEdit: (() -> Unit)?,
) {
    PreviewButtonStyle(style.buttonStyle) {
        val inset = if (style.island) CarBarLayout.islandInset(heightDp).dp else 0.dp
        val rowH = heightDp.dp - inset * 2
        val pad = CarBarLayout.groupPad(style, dense).dp
        Row(
            Modifier.height(rowH)
                .then(if (style.island) Modifier.styledSurface(ButtonRole.Tile, ContinuousRoundedShape(CarBarTokens.IslandCorner)) else Modifier)
                .padding(horizontal = pad),
            horizontalArrangement = Arrangement.spacedBy(CarBarLayout.itemGap(style, dense).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            group.items.forEach { item ->
                CarBarItemView(item, style, dense, rowH, live, onItem, onEdit)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CarBarItemView(
    item: CarBarItem,
    style: CarBarStyle,
    dense: Boolean,
    height: Dp,
    live: CarBarLive,
    onItem: ((CarBarItem) -> Unit)?,
    onEdit: (() -> Unit)?,
) {
    val p = LocalApplePalette.current
    val selected = item == CarBarItem.HOME && live.homeSelected || item == CarBarItem.SPLIT && live.splitActive
    val role = when {
        selected -> ButtonRole.Selected
        style.filled -> ButtonRole.Secondary
        else -> ButtonRole.Ghost
    }
    val tokens = rememberButtonTokens(role)
    val fg: Color = when {
        selected -> if (tokens.accentContent) p.blue else tokens.content
        // Hayalet yüzeyde (şerit, adacık, metin) simgeler tam parlaklıkta (BYD çubuğundaki beyaz simgeler gibi).
        role == ButtonRole.Ghost -> p.label
        else -> tokens.content
    }
    val width = CarBarLayout.itemWidth(item, style, dense).dp
    val source = remember { MutableInteractionSource() }
    val shape = ContinuousRoundedShape(CarBarTokens.ItemCorner)
    val vInset = if (style.filled) ((height - CarBarTokens.FilledMaxHeight) / 2).coerceAtLeast(CarBarTokens.GhostInset) else CarBarTokens.GhostInset
    val hInset = if (style.filled) CarBarTokens.FilledInsetH else 0.dp
    val desc = when (item) {
        CarBarItem.PLAY_PAUSE -> if (live.playing) "Duraklat" else "Oynat"
        else -> item.label
    }
    // Dokunma hedefi: tüm yükseklik × öğe genişliği (≥64dp); görünür yüzey içeride, basma tepkisi yüzeyde.
    Box(
        Modifier.width(width).height(height)
            .semantics { contentDescription = desc }
            .then(
                if (onItem != null) Modifier.combinedClickable(
                    interactionSource = source, indication = null, role = Role.Button,
                    onLongClickLabel = "Kontrol çubuğunu düzenle",
                    onLongClick = onEdit, onClick = { onItem(item) },
                ) else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = hInset, vertical = vInset)
                .styledButton(role, shape, onClick = null, interactionSource = source),
            contentAlignment = Alignment.Center,
        ) {
            ItemContent(item, style, live, fg)
        }
    }
}

@Composable
private fun ItemContent(item: CarBarItem, style: CarBarStyle, live: CarBarLive, fg: Color) {
    val p = LocalApplePalette.current
    if (item == CarBarItem.CLIMATE_TEMP) {
        val readout = live.temperatureReadout()
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (readout != null) {
                Text(readout.first, style = displayNumber(CarBarTokens.TempText, FontWeight.Medium, fg), maxLines = 1)
                Text(readout.second, style = eyebrow(CarBarTokens.EyebrowText, p.secondaryLabel), maxLines = 1)
            } else {
                // Değer yok: "—" yerine klima simgesi + etiket (zarif yer tutucu; uydurma sıcaklık yok).
                if (!style.textOnly) Icon(Icons.Rounded.AcUnit, null, tint = fg, modifier = Modifier.size(CarBarTokens.TempGlyph))
                Text("KLİMA", style = eyebrow(CarBarTokens.EyebrowText, if (style.textOnly) fg else p.secondaryLabel), maxLines = 1)
            }
        }
        return
    }
    if (style.textOnly && !item.alwaysIcon) {
        val text = if (item == CarBarItem.PLAY_PAUSE) (if (live.playing) "Duraklat" else "Oynat") else item.shortLabel
        Text(text, style = textStyle(CarBarTokens.LabelText, FontWeight.SemiBold, fg), maxLines = 1, softWrap = false)
        return
    }
    val icon = iconFor(item, live)
    val size = if (style.textOnly) 28.dp else style.iconSize.dp
    Icon(icon, null, tint = fg, modifier = Modifier.size(size))
}

private fun iconFor(item: CarBarItem, live: CarBarLive): ImageVector = when (item) {
    CarBarItem.BACK -> Icons.AutoMirrored.Rounded.ArrowBack
    CarBarItem.HOME -> Icons.Rounded.Home
    CarBarItem.BYD_HOME -> CarBarGlyphs.SystemHome
    CarBarItem.CLIMATE_LOWER -> Icons.Rounded.ChevronLeft
    CarBarItem.CLIMATE_TEMP -> Icons.Rounded.AcUnit
    CarBarItem.CLIMATE_RAISE -> Icons.Rounded.ChevronRight
    CarBarItem.SEAT -> CarBarGlyphs.Seat
    CarBarItem.DEFROST -> CarBarGlyphs.Defrost
    CarBarItem.FAN -> CarBarGlyphs.Fan
    CarBarItem.VEHICLE -> Icons.Rounded.DirectionsCar
    CarBarItem.PLAY_PAUSE -> if (live.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow
    CarBarItem.NEXT -> Icons.Rounded.SkipNext
    CarBarItem.VOLUME_DOWN -> Icons.Rounded.VolumeDown
    CarBarItem.VOLUME_UP -> Icons.Rounded.VolumeUp
    CarBarItem.APP_LIBRARY -> Icons.Rounded.Apps
    CarBarItem.SPLIT -> CarBarGlyphs.Split
    CarBarItem.SETTINGS -> Icons.Rounded.Settings
}

/** Zemin için: yalnız uzun basma (dalga efekti yok; kısa dokunma bir şey yapmaz). */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.longPressOnly(source: MutableInteractionSource, onLongClick: () -> Unit): Modifier =
    this.combinedClickable(
        interactionSource = source, indication = null,
        onClick = {}, onLongClick = onLongClick, onLongClickLabel = "Kontrol çubuğunu düzenle",
    )

/** Çubuğun gerçek yüksekliği (dp): kök yerleşim ve mini oynatıcı payları için. 0 = görünmüyor. */
fun CarBarConfig.barHeightDp(inCockpit: Boolean): Int =
    if (!enabled || (inCockpit && !showInCockpit) || visibleEntries.isEmpty()) 0 else CarBarLayout.effectiveHeight(this)
