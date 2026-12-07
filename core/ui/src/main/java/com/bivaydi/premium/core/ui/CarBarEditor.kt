package com.bivaydi.premium.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val TurkishLocale = java.util.Locale("tr", "TR")

/** Bu çubuğun dürüst açıklaması (ayarlar ve düzenleyicide aynı metin). */
const val CarBarHonestyText = "Bu çubuk araca komut göndermez; klima ve araç ayarları BYD'nin kendi ekranında açılır."

/**
 * "Kontrol çubuğunu düzenle" (çubuğa uzun basınca ya da Ayarlar'dan): alttan açılan sayfa.
 * Üstte çubuğun canlı önizlemesi; genel ayarlar (aç/kapa, yükseklik 64/72/84, Kokpit'te göster); gruplar listesi
 * (göster/gizle, ‹yukarı/aşağı› ile sıralama, dokununca 7 tasarımın canlı minyatürleriyle tasarım seçici).
 * Her değişiklik [onChange] ile anında kaydedilir; önizleme ve gerçek çubuk aynı anda değişir.
 */
@Composable
fun CarBarEditorSheet(
    config: CarBarConfig,
    onChange: (CarBarConfig) -> Unit,
    onDismiss: () -> Unit,
    live: CarBarLive = CarBarLive(),
) {
    val p = LocalApplePalette.current
    var expanded by remember { mutableStateOf<CarBarGroup?>(null) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        FullScreenDialogEffect()
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            // Sayfanın dışına dokunma → kapat.
            Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss))
            val sheetShape = RoundedCornerShape(topStart = CarBarTokens.SheetCorner, topEnd = CarBarTokens.SheetCorner)
            Column(
                Modifier.widthIn(max = CarBarTokens.SheetMaxWidth).fillMaxWidth()
                    .heightIn(max = maxHeight - CarBarTokens.SheetPadding)
                    .clip(sheetShape)
                    .background(CarBarTokens.sheetBackground(p))
                    // Sayfa içindeki boş alana dokunma dışarı (kapat) geçmesin.
                    .clickable(remember { MutableInteractionSource() }, null) {}
                    .verticalScroll(rememberScrollState())
                    .padding(CarBarTokens.SheetPadding),
                verticalArrangement = Arrangement.spacedBy(CarBarTokens.SheetGap),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Kontrol çubuğunu düzenle", style = textStyle(CarBarTokens.SheetTitle, FontWeight.SemiBold, p.label), maxLines = 1)
                        Text(CarBarHonestyText, style = textStyle(CarBarTokens.SheetBody, FontWeight.Medium, p.secondaryLabel), maxLines = 2)
                    }
                    PillButton("Bitti", onDismiss, primary = true, modifier = Modifier.height(TouchTarget))
                }

                BarPreview(config, live)

                GroupedSection(header = "Genel") {
                    GroupedRow(
                        "Kontrol çubuğu",
                        subtitle = if (config.enabled) "Ekranın en altında, tam genişlik" else "Kapalı",
                        icon = Icons.Rounded.Dashboard, iconTint = p.blue,
                        trailing = { CupertinoSwitch(config.enabled, { onChange(config.copy(enabled = it)) }) },
                    )
                    GroupedRow(
                        "Yükseklik",
                        subtitle = if (config.visibleEntries.any { it.style == CarBarStyle.BIG_TOUCH }) "Büyük Dokunma seçili: en az 72dp" else "Dokunma hedefi en az 64dp",
                        icon = Icons.Rounded.UnfoldMore, iconTint = p.teal,
                        trailing = {
                            CupertinoSegmented(
                                options = CarBarLayout.Heights.map { "$it" },
                                selected = CarBarLayout.Heights.indexOf(CarBarLayout.snapHeight(config.heightDp)).coerceAtLeast(0),
                                onSelect = { onChange(config.withHeight(CarBarLayout.Heights[it])) },
                                large = true,
                            )
                        },
                    )
                    GroupedRow(
                        "Kokpit'te göster",
                        subtitle = "Kokpit kendi alt çubuğunu korur; bu çubuk onun altında durur",
                        icon = Icons.Rounded.Tune, iconTint = p.indigo, divider = false,
                        trailing = { CupertinoSwitch(config.showInCockpit, { onChange(config.copy(showInCockpit = it)) }) },
                    )
                }

                GroupedSection(
                    header = "Gruplar",
                    footer = "Listede üstteki grup çubukta solda durur. Bir gruba dokunup tasarımını seçin. Dikey ekranda çubuk " +
                        "sığmazsa yana kaydırılır; daha az grup göstermek okunurluğu artırır.",
                ) {
                    config.entries.forEachIndexed { i, e ->
                        // Sıra değişince satır ve açılır seçici kendi grubuyla birlikte taşınsın.
                        key(e.group) {
                        val g = e.group
                        val open = expanded == g
                        GroupedRow(
                            g.title,
                            subtitle = if (e.visible) e.style.title else "Gizli · ${e.style.title}",
                            icon = groupIcon(g), iconTint = groupTint(g, p),
                            divider = i < config.entries.lastIndex || open,
                            onClick = { expanded = if (open) null else g },
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    RoundIconButton(
                                        Icons.Rounded.KeyboardArrowUp, "${g.title}: sola taşı",
                                        { onChange(config.move(g, -1)) }, enabled = config.canMove(g, -1),
                                    )
                                    RoundIconButton(
                                        Icons.Rounded.KeyboardArrowDown, "${g.title}: sağa taşı",
                                        { onChange(config.move(g, 1)) }, enabled = config.canMove(g, 1),
                                    )
                                    CupertinoSwitch(e.visible, { onChange(config.withVisible(g, it)) })
                                }
                            },
                        )
                        AnimatedVisibility(
                            visible = open,
                            enter = expandVertically(appleSpring()) + fadeIn(appleSpring()),
                            exit = shrinkVertically(appleSpring()) + fadeOut(appleSpring()),
                        ) {
                            StylePicker(g, e.style, live,
                                onPick = { onChange(config.withStyle(g, it)) },
                                onApplyAll = { onChange(config.withStyleForAll(e.style)) },
                                divider = i < config.entries.lastIndex,
                            )
                        }
                        }
                    }
                }
            }
        }
    }
}

/** Çubuğun canlı önizlemesi (dokunulmaz). Kapalıysa soluk; tüm gruplar gizliyse açıklama. */
@Composable
private fun BarPreview(config: CarBarConfig, live: CarBarLive) {
    val p = LocalApplePalette.current
    val shape = ContinuousRoundedShape(CarBarTokens.PreviewCorner)
    val fade by animateFloatAsState(if (config.enabled) 1f else 0.4f, appleSpring(), label = "barPreviewAlpha")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("ÖNİZLEME", style = eyebrow(CarBarTokens.EyebrowText, p.secondaryLabel), modifier = Modifier.padding(start = 18.dp))
        Box(
            Modifier.fillMaxWidth().clip(shape).background(CarTokens.BackgroundPrimary).border(1.dp, p.separator, shape)
                .graphicsLayer { alpha = fade },
            contentAlignment = Alignment.Center,
        ) {
            if (config.visibleEntries.isEmpty()) {
                Text(
                    "Tüm gruplar gizli · çubuk görünmez",
                    style = textStyle(CarBarTokens.SheetBody, FontWeight.Medium, CarTokens.TextSecondary),
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                CarControlBar(config.copy(enabled = true), live, onItem = {}, onEdit = {}, interactive = false)
            }
        }
    }
}

@Composable
private fun StylePicker(
    group: CarBarGroup,
    selected: CarBarStyle,
    live: CarBarLive,
    onPick: (CarBarStyle) -> Unit,
    onApplyAll: () -> Unit,
    divider: Boolean,
) {
    val p = LocalApplePalette.current
    Column {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${group.title.uppercase(TurkishLocale)} · TASARIM", style = eyebrow(CarBarTokens.EyebrowText, p.secondaryLabel),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                PillButton("Tümüne uygula", onApplyAll, modifier = Modifier.height(TouchTarget))
            }
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = (selected.ordinal - 1).coerceAtLeast(0))
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(CarBarTokens.StyleCardGap),
            ) {
                items(CarBarStyle.entries, key = { it.id }) { s ->
                    StyleCard(group, s, s == selected, live) { onPick(s) }
                }
            }
        }
        if (divider) Box(Modifier.fillMaxWidth().padding(start = 18.dp).height(1.dp).background(p.separator))
    }
}

/** Bir tasarım kartı: o grubun bu tasarımla çizilmiş gerçek minyatürü (aynı bileşen, ölçekli). */
@Composable
private fun StyleCard(group: CarBarGroup, style: CarBarStyle, selected: Boolean, live: CarBarLive, onClick: () -> Unit) {
    val p = LocalApplePalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) WallpaperTokens.PressedScale else 1f, appleSpring(), label = "barStyleScale")
    val ring by animateColorAsState(if (selected) p.blue else p.separator, appleSpring(), label = "barStyleRing")
    val shape = ContinuousRoundedShape(CarBarTokens.StyleCardCorner)
    Column(
        Modifier.width(CarBarTokens.StyleCardWidth)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(CarBarTokens.StyleCardHeight).clip(shape)
                .background(Brush.verticalGradient(listOf(CarBarTokens.SurfaceTop, CarBarTokens.SurfaceBottom)))
                .border(if (selected) CarBarTokens.SelectedRing else 1.dp, ring, shape),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalApplePalette provides ApplePalette.Dark) {
                Box(
                    Modifier.wrapContentSize(unbounded = true).graphicsLayer {
                        scaleX = CarBarTokens.StylePreviewScale; scaleY = CarBarTokens.StylePreviewScale
                    },
                ) {
                    CarBarGroupView(group, style, CarBarLayout.MIN_TARGET, dense = true, live = live, onItem = null, onEdit = null)
                }
            }
            if (selected) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp)
                        .clip(CircleShape).background(p.blue).border(2.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Check, contentDescription = "Seçili", tint = Color.White, modifier = Modifier.size(16.dp)) }
            }
        }
        Text(
            style.title,
            style = textStyle(CarBarTokens.SheetBody, if (selected) FontWeight.SemiBold else FontWeight.Medium, if (selected) p.label else p.secondaryLabel),
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            style.subtitle, style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun groupIcon(g: CarBarGroup): ImageVector = when (g) {
    CarBarGroup.NAV -> Icons.Rounded.Home
    CarBarGroup.CLIMATE -> Icons.Rounded.AcUnit
    CarBarGroup.COMFORT -> CarBarGlyphs.Seat
    CarBarGroup.MEDIA -> Icons.Rounded.MusicNote
    CarBarGroup.APPS -> Icons.Rounded.Apps
}

private fun groupTint(g: CarBarGroup, p: ApplePalette): Color = when (g) {
    CarBarGroup.NAV -> p.blue
    CarBarGroup.CLIMATE -> p.teal
    CarBarGroup.COMFORT -> p.indigo
    CarBarGroup.MEDIA -> p.pink
    CarBarGroup.APPS -> p.gray
}
