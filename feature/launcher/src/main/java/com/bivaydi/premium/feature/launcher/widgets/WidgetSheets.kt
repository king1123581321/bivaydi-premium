package com.bivaydi.premium.feature.launcher.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.AppLibraryTokens
import com.bivaydi.premium.core.ui.ButtonRole
import com.bivaydi.premium.core.ui.CarBarTokens
import com.bivaydi.premium.core.ui.ContinuousRoundedShape
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.CupertinoTextField
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.IconTile
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.WidgetTokens
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.styledButton
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import com.bivaydi.premium.core.vehicle.settings.ClockFormat
import com.bivaydi.premium.core.vehicle.settings.DistanceUnit
import com.bivaydi.premium.core.vehicle.settings.PowerUnit
import com.bivaydi.premium.core.vehicle.settings.PressureUnit
import com.bivaydi.premium.core.vehicle.settings.TempUnit
import com.bivaydi.premium.core.vehicle.settings.UnitPrefs
import com.bivaydi.premium.feature.launcher.applibrary.AppEntry
import com.bivaydi.premium.feature.launcher.applibrary.SearchText

/** Sayfa iskeleti: karartılmış zemin + ortada katmanlı sayfa (başlık, "Bitti", kaydırılan içerik). */
@Composable
private fun Sheet(title: String, onClose: () -> Unit, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalApplePalette.current
    Box(
        Modifier.fillMaxSize()
            .background(AppLibraryTokens.scrim(p))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = WidgetTokens.SheetMaxWidth).fillMaxWidth().fillMaxHeight(0.92f)
                .padding(horizontal = WidgetTokens.Gap)
                .background(CarBarTokens.sheetBackground(p), ContinuousRoundedShape(WidgetTokens.SheetCorner))
                // Sayfa içine dokunuş zemine geçmesin.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .padding(WidgetTokens.SheetPadding),
            verticalArrangement = Arrangement.spacedBy(WidgetTokens.Gap),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = textStyle(CarBarTokens.SheetTitle, FontWeight.SemiBold, p.label), modifier = Modifier.weight(1f), maxLines = 1)
                PillButton("Bitti", onClose, primary = true, modifier = Modifier.height(TouchTarget))
            }
            if (scroll) {
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(WidgetTokens.Gap * 1.5f), content = content)
            } else {
                Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(WidgetTokens.Gap), content = content)
            }
        }
    }
}

// ------------------------------------------------------------------ galeri

@Composable
internal fun WidgetGallerySheet(page: List<WidgetItem>, pageTitle: String, onAdd: (WidgetKind) -> Unit, onClose: () -> Unit) {
    val p = LocalApplePalette.current
    Sheet("Widget ekle · $pageTitle", onClose) {
        Text(
            "Widget'lar yalnız bilgi gösterir ya da bir ekranı açar; araca komut göndermez. Doğrulanmamış araç verisi yer tutucuyla gösterilir.",
            style = textStyle(CarBarTokens.SheetBody, FontWeight.Medium, p.secondaryLabel),
        )
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = WidgetTokens.Gap
            val perRow = ((maxWidth + gap) / (WidgetTokens.GalleryTileWidth + gap)).toInt().coerceAtLeast(1)
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                WidgetKind.entries.chunked(perRow).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach { kind ->
                            val ok = WidgetGrid.canAdd(page, kind)
                            Row(
                                Modifier.width(WidgetTokens.GalleryTileWidth).height(WidgetTokens.GalleryTileHeight)
                                    .alpha(if (ok) 1f else 0.4f)
                                    .styledButton(ButtonRole.Tile, ContinuousRoundedShape(WidgetTokens.Corner), { if (ok) onAdd(kind) }, enabled = ok)
                                    .padding(WidgetTokens.Padding),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                IconTile(kindIcon(kind), kindTint(kind, p), 48.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(kind.title, style = textStyle(WidgetTokens.BodyText, FontWeight.SemiBold, p.label), maxLines = 1)
                                    Text(kind.subtitle, style = textStyle(WidgetTokens.EyebrowText, FontWeight.Medium, p.secondaryLabel), maxLines = 2)
                                    Text(
                                        if (ok) kind.spans.joinToString(" · ") else "Bu sayfada zaten var",
                                        style = eyebrow(WidgetTokens.EyebrowText, p.tertiaryLabel), maxLines = 1,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ ayarlar

@Composable
internal fun WidgetSettingsSheet(
    cfg: WidgetHomeConfig,
    units: UnitPrefs,
    settings: AppSettings,
    apps: List<AppEntry>,
    onConfig: (WidgetHomeConfig) -> Unit,
    onUnits: (UnitPrefs) -> Unit,
    onAddApp: () -> Unit,
    onClose: () -> Unit,
) {
    val p = LocalApplePalette.current
    val clipboard = LocalClipboardManager.current
    val appearance by settings.appearance.collectAsStateWithLifecycle()
    var status by remember { mutableStateOf<String?>(null) }
    var pasted by remember { mutableStateOf("") }

    fun import(raw: String) {
        val c = WidgetJson.decode(raw)
        status = if (c != null) { onConfig(c); "Düzen içe aktarıldı." } else "Bu metin geçerli bir bivaydi widget düzeni değil."
    }

    Sheet("Widget ayarları", onClose) {
        GroupedSection("Üst şerit", footer = "Her bilgi solda, sağda ya da kapalı. Doğrulanmamış araç verisi (vites, pil) şeritte hiç görünmez.") {
            cfg.strip.forEachIndexed { i, e ->
                GroupedRow(
                    title = e.item.title, divider = i < cfg.strip.lastIndex,
                    trailing = {
                        CupertinoSegmented(StripSide.entries.map { it.title }, e.side.ordinal, { onConfig(cfg.withStripSide(e.item, StripSide.entries[it])) })
                    },
                )
            }
        }

        GroupedSection("Alt çubuk", footer = "En çok ${WidgetDock.MAX} kısayol. Sistem dock'u ve araç çubuğu ayrı ayarlanır; bu çubuk yalnız Widget düzenindedir.") {
            cfg.dock.forEachIndexed { i, id ->
                val look = dockLook(id, p, apps)
                GroupedRow(
                    title = look.title, icon = look.icon, iconTint = look.tint, divider = true,
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            RoundIconButton(Icons.Rounded.ChevronLeft, "Sola", { onConfig(cfg.copy(dock = WidgetDock.shift(cfg.dock, id, -1))) }, enabled = i > 0)
                            RoundIconButton(Icons.Rounded.ChevronRight, "Sağa", { onConfig(cfg.copy(dock = WidgetDock.shift(cfg.dock, id, 1))) }, enabled = i < cfg.dock.lastIndex)
                            RoundIconButton(Icons.Rounded.RemoveCircleOutline, "Kaldır", { onConfig(cfg.copy(dock = WidgetDock.remove(cfg.dock, id))) }, tint = p.red)
                        }
                    },
                )
            }
            val full = cfg.dock.size >= WidgetDock.MAX
            WidgetDock.CATALOG.filter { it !in cfg.dock }.forEach { id ->
                val look = dockLook(id, p, apps)
                GroupedRow(
                    title = look.title, subtitle = if (full) "Çubuk dolu" else null, icon = look.icon, iconTint = look.tint,
                    onClick = if (full) null else ({ onConfig(cfg.copy(dock = WidgetDock.add(cfg.dock, id))) }),
                    trailing = { Icon(Icons.Rounded.AddCircleOutline, "Ekle", tint = if (full) p.tertiaryLabel else p.green, modifier = Modifier.size(28.dp)) },
                )
            }
            GroupedRow(
                title = "Uygulama ekle…", icon = Icons.Rounded.Apps, iconTint = p.gray, divider = false,
                onClick = if (full) null else onAddApp,
            )
        }

        GroupedSection("Birimler") {
            UnitRow("Mesafe ve hız", DistanceUnit.entries.map { it.title }, units.distance.ordinal) { onUnits(units.copy(distance = DistanceUnit.entries[it])) }
            UnitRow("Sıcaklık", TempUnit.entries.map { it.title }, units.temperature.ordinal) { onUnits(units.copy(temperature = TempUnit.entries[it])) }
            UnitRow("Güç", PowerUnit.entries.map { it.title }, units.power.ordinal) { onUnits(units.copy(power = PowerUnit.entries[it])) }
            UnitRow("Lastik basıncı", PressureUnit.entries.map { it.title }, units.pressure.ordinal) { onUnits(units.copy(pressure = PressureUnit.entries[it])) }
            UnitRow("Saat", ClockFormat.entries.map { it.title }, units.clock.ordinal, divider = false) { onUnits(units.copy(clock = ClockFormat.entries[it])) }
        }

        GroupedSection("Görünüm", footer = "Otomatik: 07.00–19.00 arası gündüz, diğer saatlerde gece (OLED siyah).") {
            GroupedRow(
                title = "Gece / gündüz", divider = false,
                trailing = { CupertinoSegmented(listOf("Otomatik", "Gece", "Gündüz"), appearance, settings::setAppearance) },
            )
        }

        GroupedSection("Yedekle ve aktar", footer = status ?: "Düzen JSON olarak kopyalanır; başka bir araçta ya da telefonda saklayıp geri yükleyebilirsiniz.") {
            GroupedRow("Panoya kopyala (JSON)", onClick = {
                clipboard.setText(AnnotatedString(WidgetJson.encode(cfg)))
                status = "Düzen panoya kopyalandı."
            })
            GroupedRow("Panodan içe aktar", onClick = { import(clipboard.getText()?.text.orEmpty()) })
            GroupedRow("Varsayılan düzene dön", divider = false, onClick = {
                onConfig(WidgetHomeConfig.Default); status = "Varsayılan düzen yüklendi."
            })
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WidgetTokens.Gap)) {
            CupertinoTextField(pasted, { pasted = it }, "JSON'u buraya yapıştırın", Modifier.weight(1f), maxLines = 3)
            PillButton("İçe aktar", { import(pasted) }, enabled = pasted.isNotBlank(), modifier = Modifier.height(TouchTarget))
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun UnitRow(title: String, options: List<String>, selected: Int, divider: Boolean = true, onSelect: (Int) -> Unit) {
    GroupedRow(title = title, divider = divider, trailing = { CupertinoSegmented(options, selected, onSelect) })
}

// ------------------------------------------------------------------ uygulama seçici

@Composable
internal fun AppPickerSheet(apps: List<AppEntry>, onPick: (AppEntry) -> Unit, onClose: () -> Unit) {
    val p = LocalApplePalette.current
    var query by remember { mutableStateOf("") }
    val list = remember(apps, query) { SearchText.filter(apps.filterNot { it.isWeb }, query) }
    Sheet("Uygulama seç", onClose, scroll = false) {
        CupertinoTextField(query, { query = it }, "Ara", Modifier.fillMaxWidth(), maxLines = 1)
        if (list.isEmpty()) {
            Text(
                if (apps.isEmpty()) "Uygulamalar yükleniyor…" else "Eşleşen uygulama yok",
                style = textStyle(WidgetTokens.BodyText, FontWeight.Medium, p.secondaryLabel),
            )
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(list, key = { it.packageName }) { a ->
                Row(
                    Modifier.fillMaxWidth().height(AppLibraryTokens.ListRowHeight)
                        .styledButton(ButtonRole.Ghost, ContinuousRoundedShape(20.dp), { onPick(a) })
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    WidgetAppIcon(a, AppLibraryTokens.ListIcon)
                    Text(a.label, style = textStyle(17.sp, FontWeight.Medium, p.label), maxLines = 1, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
