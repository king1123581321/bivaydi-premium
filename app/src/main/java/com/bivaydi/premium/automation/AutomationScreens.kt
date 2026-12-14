package com.bivaydi.premium.automation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.CupertinoMenuButton
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.CupertinoTextField
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.SecondaryTouchTarget
import com.bivaydi.premium.core.ui.GlassLevel
import com.bivaydi.premium.core.ui.Radius
import com.bivaydi.premium.core.ui.Space
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.glass
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.automation.Action
import com.bivaydi.premium.core.vehicle.automation.AutomationCodec
import com.bivaydi.premium.core.vehicle.automation.AutomationFlow
import com.bivaydi.premium.core.vehicle.automation.AutomationPromptKit
import com.bivaydi.premium.core.vehicle.automation.AutomationTemplates
import com.bivaydi.premium.core.vehicle.automation.AutomationText
import com.bivaydi.premium.core.vehicle.automation.Condition
import com.bivaydi.premium.core.vehicle.automation.DashcamCommand
import com.bivaydi.premium.core.vehicle.automation.Direction
import com.bivaydi.premium.core.vehicle.automation.HomeMode
import com.bivaydi.premium.core.vehicle.automation.HomeStyle
import com.bivaydi.premium.core.vehicle.automation.MediaCommand
import com.bivaydi.premium.core.vehicle.automation.MediaKey
import com.bivaydi.premium.core.vehicle.automation.MusicApp
import com.bivaydi.premium.core.vehicle.automation.PlaceSpec
import com.bivaydi.premium.core.vehicle.automation.Press
import com.bivaydi.premium.core.vehicle.automation.Shortcut
import com.bivaydi.premium.core.vehicle.automation.Signal
import com.bivaydi.premium.core.vehicle.automation.StartupSource
import com.bivaydi.premium.core.vehicle.automation.ThemeChoice
import com.bivaydi.premium.core.vehicle.automation.Tone
import com.bivaydi.premium.core.vehicle.automation.Trigger
import com.bivaydi.premium.core.vehicle.control.ComfortCommand
import com.bivaydi.premium.core.vehicle.control.ComfortCommandCodec
import com.bivaydi.premium.core.vehicle.control.DefrostTarget
import com.bivaydi.premium.core.vehicle.control.SeatPos
import com.bivaydi.premium.core.vehicle.control.WindowPos
import com.bivaydi.premium.core.vehicle.model.Gear
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed interface AutoPage {
    data object List : AutoPage
    data class Editor(val flow: AutomationFlow, val original: AutomationFlow?) : AutoPage
    data object Templates : AutoPage
    data object Ai : AutoPage
    data object Log : AutoPage
}

/** Ekran kimlikleri (Ekran aç / Bölünmüş ekran seçicileri). */
private val ROUTES = listOf(
    "home" to "Ana ekran", "navigation" to "Harita", "ar" to "AR Nav", "media" to "Medya", "iptv" to "TV",
    "cluster" to "Kadran", "carplay" to "CarPlay", "vehicle" to "Araç", "telemetry" to "Sürüş ve enerji",
    "sentry" to "Nöbetçi", "hud" to "Gösterge ve HUD", "browser" to "Tarayıcı", "automations" to "Otomasyonlar",
    "weather" to "Hava",
)
private fun routeLabel(id: String): String = ROUTES.firstOrNull { it.first == id }?.second ?: id

/** "Otomasyonlar" alt sayfası (Araç → Otomasyonlar). */
@Composable
fun AutomationsScreen(runner: AutomationRunner, modifier: Modifier = Modifier) {
    var page by remember { mutableStateOf<AutoPage>(AutoPage.List) }
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        when (val pg = page) {
            AutoPage.List -> ListPage(runner, onOpen = { page = it })
            is AutoPage.Editor -> EditorPage(runner, pg.flow, pg.original, onClose = { page = AutoPage.List })
            AutoPage.Templates -> TemplatesPage(onBack = { page = AutoPage.List }, comfort = runner.comfortEnabled()) { f -> page = AutoPage.Editor(f, null) }
            AutoPage.Ai -> AiPage(runner, onBack = { page = AutoPage.List }) { f -> page = AutoPage.Editor(f, null) }
            AutoPage.Log -> LogPage(runner, onBack = { page = AutoPage.List })
        }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun InnerHeader(title: String, onBack: () -> Unit) {
    val p = LocalApplePalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onBack).padding(end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.ChevronLeft, null, tint = p.blue, modifier = Modifier.size(30.dp))
            Text("Otomasyonlar", style = textStyle(17.sp, FontWeight.Medium, p.blue))
        }
        Spacer(Modifier.width(16.dp))
        Text(title, style = textStyle(24.sp, FontWeight.SemiBold, p.label), maxLines = 1)
    }
}

// ============================================================ liste

@Composable
private fun ListPage(runner: AutomationRunner, onOpen: (AutoPage) -> Unit) {
    val p = LocalApplePalette.current
    val flows by runner.store.flows.collectAsStateWithLifecycle()
    val draft by runner.store.draft.collectAsStateWithLifecycle()
    val log by runner.store.log.collectAsStateWithLifecycle()
    val clip = LocalClipboardManager.current

    if (flows.any { it.enabled && it.hasButton }) {
        GroupedSection(header = "Kısayollar", footer = "Dokunun: akış hemen çalışır (koşulları yine denetlenir).") {
            AutomationShortcutStrip(runner, Modifier.padding(18.dp), all = true)
        }
    }

    GroupedSection(header = "Akışlarım", footer = if (flows.isEmpty()) "Henüz akış yok. Şablondan başlamak en kolayı." else null) {
        draft?.let { d ->
            GroupedRow(
                "Taslağı sürdür: ${d.name.ifBlank { "Adsız" }}", "Kaydedilmeden çıkılmıştı",
                icon = Icons.Rounded.EditNote, iconTint = p.orange,
                onClick = { onOpen(AutoPage.Editor(d, flows.firstOrNull { it.id == d.id })) },
            )
        }
        flows.forEachIndexed { i, f ->
            val last = log.firstOrNull { it.flowId == f.id && it.skipped == null }
            GroupedRow(
                title = f.name,
                subtitle = f.triggers.joinToString(" · ") { AutomationText.trigger(it) } +
                    (last?.let { "\nSon: ${fmtTime(it.timeMs)} ${if (it.ok) "✓" else "✗"}" } ?: ""),
                icon = Icons.Rounded.Bolt, iconTint = if (f.enabled) p.green else p.gray,
                divider = i < flows.lastIndex,
                onClick = { onOpen(AutoPage.Editor(f, f)) },
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (i > 0) RoundIconButton(Icons.Rounded.KeyboardArrowUp, "Yukarı", { runner.store.move(f.id, -1) }, size = 44.dp)
                        if (i < flows.lastIndex) RoundIconButton(Icons.Rounded.KeyboardArrowDown, "Aşağı", { runner.store.move(f.id, 1) }, size = 44.dp)
                        CupertinoSwitch(f.enabled, { on -> runner.store.setEnabled(f.id, on); if (on) runner.onFlowSaved(f.id) })
                    }
                },
            )
        }
    }

    GroupedSection(header = "Ekle") {
        GroupedRow("Yeni akış", "Ne zaman · Hangi koşulda · Ne yapsın", icon = Icons.Rounded.Add, iconTint = p.blue,
            onClick = { onOpen(AutoPage.Editor(newFlow(), null)) })
        GroupedRow("Şablondan", "${AutomationTemplates.all.size} hazır akış", icon = Icons.Rounded.LibraryBooks, iconTint = p.indigo,
            onClick = { onOpen(AutoPage.Templates) })
        GroupedRow("Yapay zekâyla yaz", "İstem kitini kopyala, dönen JSON'u yapıştır", icon = Icons.Rounded.AutoAwesome, iconTint = p.purple,
            onClick = { onOpen(AutoPage.Ai) })
        GroupedRow("Tümünü dışa aktar", "JSON panoya kopyalanır", icon = Icons.Rounded.ContentCopy, iconTint = p.teal,
            onClick = { clip.setText(AnnotatedString(runner.store.exportAll())); runner.showBanner("Panoya kopyalandı", "${flows.size} akış") })
        GroupedRow("Çalışma günlüğü", "Son ${log.size} kayıt", icon = Icons.Rounded.History, iconTint = p.gray, divider = false,
            onClick = { onOpen(AutoPage.Log) })
    }

    Text(
        "Otomasyonlar yalnız bu uygulamanın içinde çalışır: araca (klima, cam, kilit, sürüş modu…) komut göndermez. " +
            "Doğrulanmamış (DEMO) pil/vites verisi tetiklemez. Vale modunda hiçbir akış çalışmaz.",
        style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel), modifier = Modifier.padding(horizontal = 18.dp),
    )
}

private fun newFlow() = AutomationFlow(AutomationCodec.randomId(), "Yeni akış")

private fun fmtTime(ms: Long): String = SimpleDateFormat("dd.MM HH:mm:ss", Locale("tr", "TR")).format(Date(ms))

// ============================================================ düzenleyici

private val STEPS = listOf("Ne zaman", "Hangi koşulda", "Ne yapsın", "Ayarlar", "Özet")

@Composable
private fun EditorPage(runner: AutomationRunner, initial: AutomationFlow, original: AutomationFlow?, onClose: () -> Unit) {
    val p = LocalApplePalette.current
    val clip = LocalClipboardManager.current
    var f by remember(initial.id) { mutableStateOf(initial) }
    var step by remember { mutableIntStateOf(0) }
    var saved by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val cur by rememberUpdatedState(f)

    // Kaydetmeden çıkılırsa (geri, sekme değişimi) taslak saklanır.
    DisposableEffect(initial.id) {
        onDispose { if (!saved && cur != original && cur != initial) runner.store.saveDraft(cur) }
    }

    InnerHeader(if (original == null) "Yeni akış" else f.name, onBack = onClose)
    CupertinoSegmented(STEPS, step, { step = it }, large = true)

    when (step) {
        0 -> ItemList(
            header = "Tetikler (herhangi biri) · ${f.triggers.size}/${AutomationFlow.MAX_TRIGGERS}",
            items = f.triggers, summary = AutomationText::trigger,
            onChange = { f = f.copy(triggers = it) },
            addOptions = TRIGGER_NEW, max = AutomationFlow.MAX_TRIGGERS,
        ) { t, set -> TriggerEditor(runner, t, set) }
        1 -> ItemList(
            header = "Koşullar (hepsi) · ${f.conditions.size}/${AutomationFlow.MAX_CONDITIONS}",
            items = f.conditions, summary = AutomationText::condition,
            onChange = { f = f.copy(conditions = it) },
            addOptions = CONDITION_NEW, max = AutomationFlow.MAX_CONDITIONS,
            footer = "Koşul yoksa tetik yeter. Verisi olmayan (doğrulanmamış) koşul sağlanmamış sayılır.",
        ) { c, set -> ConditionEditor(runner, c, set) }
        2 -> ItemList(
            header = "Eylemler (sırayla) · ${f.actions.size}/${AutomationFlow.MAX_ACTIONS}",
            items = f.actions, summary = AutomationText::action,
            onChange = { f = f.copy(actions = it) },
            addOptions = ACTION_NEW, max = AutomationFlow.MAX_ACTIONS,
            footer = "Yalnız uygulama içi eylemler. Araca komut eylemi yoktur.",
        ) { a, set -> ActionEditor(a, set) }
        3 -> SettingsStep(f) { f = it }
        else -> SummaryStep(runner, f, original, onSave = { nf ->
            saved = true
            runner.store.upsert(nf)
            runner.store.saveDraft(null)
            runner.onFlowSaved(nf.id)
            runner.showBanner("Kaydedildi", nf.name)
            onClose()
        }, onCopy = { clip.setText(AnnotatedString(AutomationCodec.encodeDocument(listOf(it)))) })
    }

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (step > 0) PillButton("Geri", { step-- })
        if (step < STEPS.lastIndex) PillButton("İleri", { step++ }, primary = true)
        Spacer(Modifier.weight(1f))
        if (original != null) {
            if (!confirmDelete) PillButton("Sil", { confirmDelete = true }, tint = p.red)
            else PillButton("Silmeyi onayla", {
                saved = true
                runner.store.delete(original.id)
                runner.store.saveDraft(null)
                onClose()
            }, primary = true, tint = p.red)
        }
        PillButton("Vazgeç", {
            saved = true
            runner.store.saveDraft(null)
            onClose()
        })
    }
}

private typealias NewItem<T> = Pair<String, () -> T>

private val TRIGGER_NEW: List<NewItem<Trigger>> = listOf(
    "Kısayol düğmesi" to { Trigger.Button },
    "Açılış" to { Trigger.Startup(StartupSource.ANY) },
    "Pil yüzdesi" to { Trigger.Battery(80, Direction.UP) },
    "Saat" to { Trigger.Time(8 * 60, setOf(1, 2, 3, 4, 5)) },
    "Konum" to { Trigger.Geofence(PlaceSpec(PlaceSpec.HOME), true) },
    "Vites" to { Trigger.GearChange(Gear.P) },
    "Eşik" to { Trigger.Threshold(Signal.SPEED_KMH, 100.0, Direction.UP) },
    "Direksiyon tuşu" to { Trigger.MediaKeyPress(MediaKey.NEXT, Press.LONG) },
    "Bluetooth cihazı (telefon)" to { Trigger.Bluetooth(connected = true) },
    "Wi-Fi ağı" to { Trigger.Wifi(connected = true) },
)
private val CONDITION_NEW: List<NewItem<Condition>> = listOf(
    "Pil" to { Condition.Range(Signal.SOC_PCT, min = 20.0) },
    "Dış sıcaklık" to { Condition.Range(Signal.OUTSIDE_TEMP_C, max = 5.0) },
    "Hız" to { Condition.Range(Signal.SPEED_KMH, max = 5.0) },
    "Saat aralığı" to { Condition.TimeRange(22 * 60, 6 * 60) },
    "Konum içinde/dışında" to { Condition.Location(PlaceSpec(PlaceSpec.HOME), true) },
    "Vites" to { Condition.GearIn(setOf(Gear.P)) },
)
private val ACTION_NEW: List<NewItem<Action>> = listOf(
    "Ekran aç" to { Action.OpenScreen("navigation") },
    "Ana ekran düzeni" to { Action.HomeLayout(HomeStyle.STUDIO, HomeMode.ALL) },
    "Bölünmüş ekran" to { Action.Split("navigation", "media", 0.6f) },
    "Mesaj" to { Action.Notify("Başlık", "") },
    "Ses" to { Action.Sound(Tone.CHIME) },
    "Medya" to { Action.Media(MediaCommand.PAUSE) },
    "Müzik uygulaması" to { Action.OpenMusic(MusicApp.SPOTIFY) },
    "Rota" to { Action.Navigate(PlaceSpec(PlaceSpec.HOME)) },
    "HTTP isteği" to { Action.Http("POST", "https://", null, 8) },
    "Dashcam" to { Action.Dashcam(DashcamCommand.MARK) },
    "Uygulama başlat" to { Action.LaunchApp("com.spotify.music") },
    "CarLink olayı" to { Action.CarLinkEvent("otomasyon", null) },
    "Sesli oku" to { Action.Speak("Merhaba") },
    "Nöbetçi" to { Action.Sentry(on = true) },
    "Yakın şarj istasyonu" to { Action.NavigateCharger(15) },
    "Uygulama teması" to { Action.AppTheme(ThemeChoice.NIGHT) },
    // Ana anahtar kapalıyken eklenebilir ama Özet adımında "kapalı" hatası verir ve kaydedilemez.
    "Araç konfor komutu (deneysel)" to { Action.Comfort(ComfortCommand.ClimatePower(true)) },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ItemList(
    header: String,
    items: List<T>,
    summary: (T) -> String,
    onChange: (List<T>) -> Unit,
    addOptions: List<NewItem<T>>,
    max: Int,
    footer: String? = null,
    editor: @Composable (T, (T) -> Unit) -> Unit,
) {
    val p = LocalApplePalette.current
    var open by remember { mutableIntStateOf(if (items.isEmpty()) -1 else 0) }
    GroupedSection(header = header, footer = footer) {
        if (items.isEmpty()) GroupedRow("Henüz yok", "Aşağıdan ekleyin", divider = false)
        items.forEachIndexed { i, item ->
            GroupedRow(
                title = summary(item), divider = i < items.lastIndex || open == i,
                onClick = { open = if (open == i) -1 else i },
                trailing = {
                    RoundIconButton(Icons.Rounded.Delete, "Kaldır", {
                        onChange(items.filterIndexed { j, _ -> j != i }); open = -1
                    }, size = 44.dp, tint = p.red)
                },
            )
            if (open == i) {
                // Düzenleyici satırın altında; anahtar: indeks + tür (alan durumları karışmasın).
                androidx.compose.runtime.key(i, item!!::class) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        editor(item) { nv -> onChange(items.mapIndexed { j, x -> if (j == i) nv else x }) }
                    }
                }
            }
        }
    }
    if (items.size < max) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            addOptions.forEach { (label, make) ->
                PillButton("+ $label", { onChange(items + make()); open = items.size })
            }
        }
    }
}

// ---- alan yardımcıları

@Composable
private fun FieldRow(label: String, content: @Composable () -> Unit) {
    val p = LocalApplePalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(label, style = textStyle(16.sp, FontWeight.Medium, p.secondaryLabel), modifier = Modifier.widthIn(min = 120.dp))
        content()
    }
}

@Composable
private fun NumField(label: String, value: Double?, unit: String, onValue: (Double?) -> Unit) {
    var text by remember { mutableStateOf(value?.let { AutomationText.num(it) } ?: "") }
    FieldRow(label) {
        CupertinoTextField(
            text, { t -> text = t; onValue(t.trim().replace(',', '.').toDoubleOrNull()) },
            placeholder = unit, modifier = Modifier.width(180.dp), maxLines = 1,
        )
        Text(unit, style = textStyle(16.sp, FontWeight.Medium, LocalApplePalette.current.secondaryLabel))
    }
}

@Composable
private fun TextFieldRow(label: String, value: String, placeholder: String, maxLines: Int = 1, onValue: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    FieldRow(label) {
        CupertinoTextField(text, { t -> text = t; onValue(t) }, placeholder = placeholder, modifier = Modifier.widthIn(min = 280.dp, max = 560.dp), maxLines = maxLines)
    }
}

@Composable
private fun <E> Choice(label: String, options: List<E>, selected: E, title: (E) -> String, onSelect: (E) -> Unit) {
    val p = LocalApplePalette.current
    FieldRow(label) {
        CupertinoMenuButton(
            options = options.map(title), selected = options.indexOf(selected).coerceAtLeast(0),
            onSelect = { onSelect(options[it]) }, modifier = Modifier.appleMaterial(p, 16.dp),
        )
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    FieldRow(label) { CupertinoSwitch(checked, onChange) }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = textStyle(14.sp, FontWeight.Normal, LocalApplePalette.current.secondaryLabel))
}

@Composable
private fun DaysPicker(days: Set<Int>, onChange: (Set<Int>) -> Unit) {
    val p = LocalApplePalette.current
    val names = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")
    FieldRow("Günler") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            names.forEachIndexed { i, n ->
                val d = i + 1
                val on = days.isEmpty() || d in days
                Box(
                    Modifier.size(SecondaryTouchTarget).clip(RoundedCornerShape(14.dp)).background(if (on) p.blue else p.fill)
                        .clickable {
                            val base = if (days.isEmpty()) (1..7).toSet() else days
                            val next = if (d in base) base - d else base + d
                            onChange(if (next.size == 7) emptySet() else next)
                        },
                    contentAlignment = Alignment.Center,
                ) { Text(n, style = textStyle(15.sp, FontWeight.SemiBold, if (on) Color.White else p.label)) }
            }
        }
    }
}

@Composable
private fun TimeFieldRow(label: String, minute: Int, onMinute: (Int) -> Unit) {
    var text by remember { mutableStateOf(AutomationText.hm(minute)) }
    FieldRow(label) {
        CupertinoTextField(text, { t ->
            text = t
            Regex("^(\\d{1,2})[:.](\\d{2})$").find(t.trim())?.let { m ->
                val h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
                if (h in 0..23 && mi in 0..59) onMinute(h * 60 + mi)
            }
        }, placeholder = "SS:DD", modifier = Modifier.width(140.dp), maxLines = 1)
    }
}

@Composable
private fun PlaceEditor(runner: AutomationRunner, place: PlaceSpec, onChange: (PlaceSpec) -> Unit) {
    Choice("Yer", listOf(PlaceSpec.HOME, PlaceSpec.WORK, PlaceSpec.CUSTOM), place.ref,
        { when (it) { PlaceSpec.HOME -> "Ev"; PlaceSpec.WORK -> "İş"; else -> "Özel konum" } }) { ref ->
        onChange(if (ref == PlaceSpec.CUSTOM) place.copy(ref = ref, lat = place.lat ?: runner.lastSignals?.lat, lon = place.lon ?: runner.lastSignals?.lon) else place.copy(ref = ref))
    }
    if (place.ref == PlaceSpec.CUSTOM) {
        TextFieldRow("Ad", place.name.orEmpty(), "ör. Ofis") { onChange(place.copy(name = it.take(30))) }
        androidx.compose.runtime.key(place.lat, place.lon) {
            NumField("Enlem", place.lat, "°") { onChange(place.copy(lat = it)) }
            NumField("Boylam", place.lon, "°") { onChange(place.copy(lon = it)) }
        }
        PillButton("Şu anki konumu kullan", {
            val s = runner.lastSignals
            if (s?.lat != null && s.lon != null) onChange(place.copy(lat = s.lat, lon = s.lon)) else runner.showBanner("Konum yok", "GPS bekleniyor")
        })
    } else Hint("Ev/İş konumu Ayarlar'daki kayıtlı yerlerden alınır.")
    NumField("Yarıçap", place.radiusM.toDouble(), "m") { it?.let { r -> onChange(place.copy(radiusM = r.toInt().coerceIn(PlaceSpec.MIN_RADIUS, PlaceSpec.MAX_RADIUS))) } }
}

private val GEARS = listOf(Gear.P, Gear.R, Gear.N, Gear.D)

@Composable
private fun TriggerEditor(runner: AutomationRunner, t: Trigger, set: (Trigger) -> Unit) {
    when (t) {
        Trigger.Button -> Hint("Kısayol düğmesi. Alt çubuğa / widget'a eklemek için Ayarlar adımına bakın.")
        is Trigger.Startup -> {
            Choice("Ne zaman", StartupSource.entries, t.source, { it.label }) { set(t.copy(source = it)) }
            Hint("Araç açılışı: DiLink yeniden başlayınca ya da (OverDrive bağlıysa) kontak açılınca.")
        }
        is Trigger.Battery -> {
            NumField("Yüzde", t.percent.toDouble(), "%") { it?.let { v -> set(t.copy(percent = v.toInt().coerceIn(1, 100))) } }
            Choice("Yön", Direction.entries, t.direction, { if (it == Direction.UP) "Yükselince (şarj)" else "Düşünce" }) { set(t.copy(direction = it)) }
            Hint("Yalnız doğrulanmış pil verisiyle çalışır (DEMO'da çalışmaz).")
        }
        is Trigger.Time -> {
            TimeFieldRow("Saat", t.minuteOfDay) { set(t.copy(minuteOfDay = it)) }
            DaysPicker(t.days) { set(t.copy(days = it)) }
        }
        is Trigger.Geofence -> {
            PlaceEditor(runner, t.place) { set(t.copy(place = it)) }
            Choice("Olay", listOf(true, false), t.enter, { if (it) "Girince" else "Çıkınca" }) { set(t.copy(enter = it)) }
        }
        is Trigger.GearChange -> {
            Choice("Vites", GEARS, t.to, { it.name }) { set(t.copy(to = it)) }
            Hint("Yalnız doğrulanmış vites verisiyle.")
        }
        is Trigger.Threshold -> {
            Choice("Sinyal", Signal.entries, t.signal, { it.label }) { set(t.copy(signal = it, value = it.min.coerceAtLeast(0.0).coerceAtMost(it.max))) }
            androidx.compose.runtime.key(t.signal) {
                NumField("Eşik", t.value, t.signal.unit) { it?.let { v -> set(t.copy(value = v.coerceIn(t.signal.min, t.signal.max))) } }
            }
            Choice("Yön", Direction.entries, t.direction, { it.label }) { set(t.copy(direction = it)) }
            NumField("Süre (isteğe bağlı)", t.holdSec.takeIf { it > 0 }?.toDouble(), "sn") { v ->
                set(t.copy(holdSec = (v ?: 0.0).toInt().coerceIn(0, AutomationCodec.MAX_HOLD_SEC)))
            }
            if (t.holdSec > 0) Hint("Değer ${t.holdSec} sn kesintisiz eşiğin öbür yanında kalınca çalışır.")
            if (t.signal == Signal.DECEL_MS2) Hint("Sert fren ≈ 4–6 m/s² (GPS hızından).")
            if (t.signal == Signal.PRECIP_MMH) Hint("Hava durumundan (Open-Meteo, 15 dk tahmin). 0,3 mm/sa ≈ çiseleme başlangıcı.")
            if (t.signal == Signal.DRIVE_MIN) Hint("Kesintisiz sürüş: 10 dk durunca sayaç sıfırlanır.")
            if (t.signal == Signal.SUN_ELEV_DEG) Hint("Konum ve saatten hesaplanır: −0,8° aşağı inince = gün batımı, yukarı geçince = gün doğumu.")
            if (t.signal == Signal.GRADE_PCT) Hint("GPS rakımından yaklaşık; ±%2 sapabilir.")
        }
        is Trigger.MediaKeyPress -> {
            Choice("Tuş", MediaKey.entries, t.key, { it.label }) { set(t.copy(key = it)) }
            Choice("Basış", Press.entries, t.press, { it.label }) { set(t.copy(press = it)) }
            Hint("Yalnız bivaydi ön plandayken ve DiLink tuşu uygulamaya iletiyorsa çalışır.")
        }
        is Trigger.Bluetooth -> {
            Choice("Olay", listOf(true, false), t.connected, { if (it) "Bağlanınca" else "Ayrılınca" }) { set(t.copy(connected = it)) }
            TextFieldRow("Cihaz", t.device.orEmpty(), "Boş = herhangi bir cihaz (ör. iPhone'um)") { set(t.copy(device = it.trim().take(64).ifEmpty { null })) }
            BluetoothPermissionRow()
            Hint("Telefon aracın Bluetooth'una bağlanınca/ayrılınca. Cihaz adı ya da MAC tam yazılır. Yalnız okuma: kilit/klima gibi araç komutları desteklenmez.")
        }
        is Trigger.Wifi -> {
            Choice("Olay", listOf(true, false), t.connected, { if (it) "Bağlanınca" else "Bağlantı kopunca" }) { set(t.copy(connected = it)) }
            TextFieldRow("Ağ adı (SSID)", t.ssid.orEmpty(), "Boş = herhangi bir ağ") { set(t.copy(ssid = it.trim().take(32).ifEmpty { null })) }
            Hint("Ağ adını okumak için konum izni ve açık konum gerekir. Uygulama açıldığında zaten bağlıysa tetiklenmez.")
        }
    }
}

/** API 31+: "Yakındaki cihazlar" (BLUETOOTH_CONNECT) izni yoksa izin düğmesi. */
@Composable
private fun BluetoothPermissionRow() {
    if (android.os.Build.VERSION.SDK_INT < 31) return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun granted() = androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.BLUETOOTH_CONNECT) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
    var ok by remember { mutableStateOf(granted()) }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { ok = it || granted() }
    if (ok) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Hint("Bluetooth olaylarını almak için \"Yakındaki cihazlar\" izni gerekli.")
        PillButton("İzin ver", { launcher.launch(android.Manifest.permission.BLUETOOTH_CONNECT) }, primary = true)
    }
}

@Composable
private fun ConditionEditor(runner: AutomationRunner, c: Condition, set: (Condition) -> Unit) {
    when (c) {
        is Condition.Range -> {
            Choice("Sinyal", Signal.entries, c.signal, { it.label }) { set(c.copy(signal = it)) }
            androidx.compose.runtime.key(c.signal) {
                NumField("En az", c.min, c.signal.unit) { set(c.copy(min = it)) }
                NumField("En çok", c.max, c.signal.unit) { set(c.copy(max = it)) }
            }
        }
        is Condition.TimeRange -> {
            TimeFieldRow("Başlangıç", c.fromMin) { set(c.copy(fromMin = it)) }
            TimeFieldRow("Bitiş", c.toMin) { set(c.copy(toMin = it)) }
            DaysPicker(c.days) { set(c.copy(days = it)) }
        }
        is Condition.Location -> {
            PlaceEditor(runner, c.place) { set(c.copy(place = it)) }
            Choice("Durum", listOf(true, false), c.inside, { if (it) "İçindeyken" else "Dışındayken" }) { set(c.copy(inside = it)) }
        }
        is Condition.GearIn -> {
            val p = LocalApplePalette.current
            FieldRow("Vitesler") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GEARS.forEach { g ->
                        val on = g in c.gears
                        Box(
                            Modifier.size(SecondaryTouchTarget).clip(RoundedCornerShape(14.dp)).background(if (on) p.blue else p.fill)
                                .clickable { val n = if (on) c.gears - g else c.gears + g; if (n.isNotEmpty()) set(c.copy(gears = n)) },
                            contentAlignment = Alignment.Center,
                        ) { Text(g.name, style = textStyle(17.sp, FontWeight.SemiBold, if (on) Color.White else p.label)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionEditor(a: Action, set: (Action) -> Unit) {
    when (a) {
        is Action.OpenScreen -> Choice("Ekran", ROUTES.map { it.first }, a.route, ::routeLabel) { set(a.copy(route = it)) }
        is Action.HomeLayout -> {
            Choice("Düzen", HomeStyle.entries, a.style, { it.label }) { set(a.copy(style = it)) }
            Choice("Mod", HomeMode.entries, a.mode, { it.label }) { set(a.copy(mode = it)) }
        }
        is Action.Split -> {
            Toggle("Kapat", a.off) { set(if (it) Action.Split(off = true) else Action.Split("navigation", "media", 0.6f)) }
            if (!a.off) {
                val panes = ROUTES.map { it.first }.filter { it != "home" && it != "automations" }
                Choice("Sol / üst", panes, a.first ?: "navigation", ::routeLabel) { set(a.copy(first = it)) }
                Choice("Sağ / alt", panes, a.second ?: "media", ::routeLabel) { set(a.copy(second = it)) }
                NumField("Oran", (a.ratio ?: 0.5f).toDouble(), "0.2–0.8") { it?.let { r -> set(a.copy(ratio = r.toFloat().coerceIn(0.2f, 0.8f))) } }
            }
        }
        is Action.Notify -> {
            TextFieldRow("Başlık", a.title, "Başlık") { set(a.copy(title = it.take(60))) }
            TextFieldRow("Metin", a.text, "İsteğe bağlı", maxLines = 3) { set(a.copy(text = it.take(200))) }
            Choice("Biçim", listOf(true, false), a.banner, { if (it) "Ekran mesajı" else "Sistem bildirimi" }) { set(a.copy(banner = it)) }
            Hint("Yer tutucular: {saat} {pil} {hiz} {sicaklik} {menzil} (doğrulanmamış değer \"—\").")
        }
        is Action.Sound -> {
            val opts: List<Tone?> = Tone.entries + listOf<Tone?>(null)
            Choice("Ses", opts, if (a.file != null) null else a.tone, { it?.label ?: "Yerel dosya" }) { t ->
                set(if (t == null) Action.Sound(null, a.file ?: "/sdcard/Music/") else Action.Sound(t, null))
            }
            a.file?.let { f -> TextFieldRow("Dosya", f, "/sdcard/Music/ses.mp3") { set(a.copy(file = it.trim())) } }
        }
        is Action.Media -> Choice("Komut", MediaCommand.entries, a.command, { it.label }) { set(a.copy(command = it)) }
        is Action.OpenMusic -> Choice("Uygulama", MusicApp.entries, a.app, { it.label }) { set(a.copy(app = it)) }
        is Action.Navigate -> {
            Choice("Hedef", listOf(PlaceSpec.HOME, PlaceSpec.WORK), a.place.ref, { if (it == PlaceSpec.HOME) "Ev" else "İş" }) { set(a.copy(place = PlaceSpec(it))) }
            Hint("Özel koordinat JSON ile verilebilir.")
        }
        is Action.Http -> {
            Choice("Yöntem", listOf("GET", "POST"), a.method, { it }) { set(a.copy(method = it)) }
            TextFieldRow("Adres", a.url, "https://ev-sunucum/api/webhook/…") { set(a.copy(url = it.trim())) }
            if (a.method == "POST") TextFieldRow("Gövde", a.body.orEmpty(), "{\"event\":\"…\"}", maxLines = 4) { set(a.copy(body = it.ifBlank { null })) }
            NumField("Zaman aşımı", a.timeoutSec.toDouble(), "sn") { it?.let { v -> set(a.copy(timeoutSec = v.toInt().coerceIn(1, 30))) } }
            Hint("Yalnız kendi sunucunuz (ev otomasyonu). Aracın yerel servisleri (127.0.0.1, localhost) yasak; sonuç günlüğe yazılır.")
        }
        is Action.Dashcam -> {
            Choice("Komut", DashcamCommand.entries, a.command, { it.label }) { set(a.copy(command = it)) }
            Hint("İşaretle: o anki klip korunur. Dashcam çalışmıyorsa adım günlüğe \"dashcam kapalı\" olarak yazılır.")
        }
        is Action.LaunchApp -> TextFieldRow("Paket", a.packageName, "com.ornek.uygulama") { set(a.copy(packageName = it.trim())) }
        is Action.CarLinkEvent -> {
            TextFieldRow("Olay adı", a.event, "kucuk_harf") { set(a.copy(event = it.trim().lowercase())) }
            TextFieldRow("Mesaj", a.message.orEmpty(), "İsteğe bağlı") { set(a.copy(message = it.ifBlank { null })) }
            Hint("Yalnız CarLink açıkken gönderilir.")
        }
        is Action.Speak -> {
            TextFieldRow("Metin", a.text, "Okunacak cümle", maxLines = 3) { set(a.copy(text = it.take(200))) }
            Hint("Uygulamanın sesli yönlendirme sesiyle okunur (Ses kapalıysa okunmaz). Yer tutucular: {saat} {pil} {hiz} {sicaklik} {menzil}.")
        }
        is Action.Sentry -> {
            Choice("Nöbetçi", listOf(true, false), a.on, { if (it) "Aç" else "Kapat" }) { set(a.copy(on = it)) }
            Hint("Uygulamanın kendi darbe + dashcam izlemesi. Araca komut göndermez.")
        }
        is Action.NavigateCharger -> {
            NumField("Arama yarıçapı", a.radiusKm.toDouble(), "km") { it?.let { v -> set(a.copy(radiusKm = v.toInt().coerceIn(1, 50))) } }
            Hint("OpenStreetMap'teki en yakın şarj istasyonuna uygulama içi rota (GPS gerekli).")
        }
        is Action.AppTheme -> {
            Choice("Tema", ThemeChoice.entries, a.theme, { it.label }) { set(a.copy(theme = it)) }
            Hint("Yalnız uygulama teması değişir; ekran parlaklığına dokunulmaz.")
        }
        is Action.Comfort -> ComfortActionEditor(a.command) { set(Action.Comfort(it)) }
    }
}

/** Konfor komutu türleri (düzenleyici seçicisi); her biri varsayılan bir komut üretir. */
private val COMFORT_KINDS: List<Pair<String, () -> ComfortCommand>> = listOf(
    "Klima aç/kapat" to { ComfortCommand.ClimatePower(true) },
    "Sıcaklık" to { ComfortCommand.SetTemperature(22f) },
    "Sıcaklık ±" to { ComfortCommand.StepTemperature(true) },
    "A/C" to { ComfortCommand.AirConditioning(true) },
    "Fan kademesi" to { ComfortCommand.SetFan(3) },
    "Fan ±" to { ComfortCommand.StepFan(true) },
    "Buz çözme" to { ComfortCommand.Defrost(DefrostTarget.FRONT, true) },
    "Koltuk ısıtma" to { ComfortCommand.SeatHeat(SeatPos.DRIVER, 2) },
    "Koltuk havalandırma" to { ComfortCommand.SeatVent(SeatPos.DRIVER, 2) },
    "Cam" to { ComfortCommand.Window(WindowPos.ALL, false) },
    "Sunroof" to { ComfortCommand.Sunroof(false) },
    "Güneş perdesi" to { ComfortCommand.Sunshade(false) },
    "Bagaj" to { ComfortCommand.Trunk(false) },
    "İç ışık" to { ComfortCommand.InteriorLight(false) },
    "Ortam ışığı" to { ComfortCommand.AmbientLight(null, 50) },
    "Kapı kilidi" to { ComfortCommand.DoorLock(true) },
)

@Composable
private fun ComfortActionEditor(c: ComfortCommand, set: (ComfortCommand) -> Unit) {
    val kinds = COMFORT_KINDS.map { it.first }
    val current = COMFORT_KINDS.indexOfFirst { it.second()::class == c::class }.coerceAtLeast(0)
    Choice("Komut", kinds, kinds[current], { it }) { label -> COMFORT_KINDS.firstOrNull { it.first == label }?.let { set(it.second()) } }
    // Tür değişince alanların iç durumu (NumField/TextFieldRow) sıfırlansın.
    androidx.compose.runtime.key(current) { ComfortParams(c, set) }
    Hint(
        "Yalnız Ayarlar → Araç konfor kontrolleri açıkken ve araç bu özelliği destekliyorsa çalışır. Cam/sunroof/bagaj ve " +
            "otomasyonla kilitleme yalnız P'de ve araç dururken; kilit açma ayrıca Ayarlar'da ek onay ister. Sonuç günlüğe yazılır.",
    )
}

@Composable
private fun ComfortParams(c: ComfortCommand, set: (ComfortCommand) -> Unit) {
    val onOff = listOf(true, false)
    when (c) {
        is ComfortCommand.ClimatePower -> Choice("Durum", onOff, c.on, { if (it) "Aç" else "Kapat" }) { set(c.copy(on = it)) }
        is ComfortCommand.SetTemperature -> NumField("Sıcaklık", c.celsius.toDouble(), "°C") { v ->
            v?.let { set(c.copy(celsius = it.toFloat().coerceIn(ComfortCommand.TEMP_MIN_C, ComfortCommand.TEMP_MAX_C))) }
        }
        is ComfortCommand.StepTemperature -> Choice("Yön", onOff, c.up, { if (it) "Artır (+0,5 °C)" else "Azalt (−0,5 °C)" }) { set(c.copy(up = it)) }
        is ComfortCommand.AirConditioning -> Choice("Durum", onOff, c.on, { if (it) "Aç" else "Kapat" }) { set(c.copy(on = it)) }
        is ComfortCommand.SetFan -> NumField("Kademe", c.level.toDouble(), "") { v ->
            v?.let { set(c.copy(level = it.toInt().coerceIn(0, ComfortCommand.FAN_LEVEL_MAX))) }
        }
        is ComfortCommand.StepFan -> Choice("Yön", onOff, c.up, { if (it) "Artır" else "Azalt" }) { set(c.copy(up = it)) }
        is ComfortCommand.Defrost -> {
            Choice("Cam", DefrostTarget.entries, c.target, { it.label }) { set(c.copy(target = it)) }
            Choice("Durum", onOff, c.on, { if (it) "Aç" else "Kapat" }) { set(c.copy(on = it)) }
        }
        is ComfortCommand.SeatHeat -> {
            Choice("Koltuk", SeatPos.entries, c.seat, { it.label }) { set(c.copy(seat = it)) }
            Choice("Kademe", (0..ComfortCommand.SEAT_LEVEL_MAX).toList(), c.level, { if (it == 0) "Kapalı" else "$it" }) { set(c.copy(level = it)) }
        }
        is ComfortCommand.SeatVent -> {
            Choice("Koltuk", SeatPos.entries, c.seat, { it.label }) { set(c.copy(seat = it)) }
            Choice("Kademe", (0..ComfortCommand.SEAT_LEVEL_MAX).toList(), c.level, { if (it == 0) "Kapalı" else "$it" }) { set(c.copy(level = it)) }
        }
        is ComfortCommand.Window -> {
            Choice("Cam", WindowPos.entries, c.which, { it.label }) { set(c.copy(which = it)) }
            Choice("Durum", onOff, c.open, { if (it) "Aç" else "Kapat" }) { set(c.copy(open = it)) }
        }
        is ComfortCommand.Sunroof -> Choice("Durum", onOff, c.open, { if (it) "Aç" else "Kapat" }) { set(c.copy(open = it)) }
        is ComfortCommand.Sunshade -> Choice("Durum", onOff, c.open, { if (it) "Aç" else "Kapat" }) { set(c.copy(open = it)) }
        is ComfortCommand.Trunk -> Choice("Durum", onOff, c.open, { if (it) "Aç" else "Kapat" }) { set(c.copy(open = it)) }
        is ComfortCommand.InteriorLight -> Choice("Durum", onOff, c.on, { if (it) "Aç" else "Kapat" }) { set(c.copy(on = it)) }
        is ComfortCommand.AmbientLight -> {
            TextFieldRow("Renk", c.rgb?.let { "#%06X".format(it and 0xFFFFFF) }.orEmpty(), "#FF8800") { t ->
                set(c.copy(rgb = if (t.isBlank()) null else ComfortCommandCodec.parseColor(t) ?: c.rgb))
            }
            NumField("Parlaklık", c.brightnessPct?.toDouble(), "%") { v -> set(c.copy(brightnessPct = v?.toInt()?.coerceIn(0, 100))) }
        }
        is ComfortCommand.DoorLock -> Choice("İşlem", onOff, c.lock, { if (it) "Kilitle" else "Kilidi aç" }) { set(c.copy(lock = it)) }
    }
}

private val COOLDOWNS = listOf(1 to "1 sn", 10 to "10 sn", 60 to "1 dk", 600 to "10 dk", 3_600 to "1 sa", 86_400 to "1 gün")

@Composable
private fun SettingsStep(f: AutomationFlow, set: (AutomationFlow) -> Unit) {
    GroupedSection(header = "Ayarlar") {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            TextFieldRow("Ad", f.name, "Akış adı") { set(f.copy(name = it.take(AutomationFlow.MAX_NAME))) }
            Toggle("Etkin", f.enabled) { set(f.copy(enabled = it)) }
            FieldRow("Yeniden çalışma") {
                CupertinoSegmented(COOLDOWNS.map { it.second }, COOLDOWNS.indexOfFirst { it.first == f.cooldownSec }, { set(f.copy(cooldownSec = COOLDOWNS[it].first)) })
            }
            androidx.compose.runtime.key(f.cooldownSec) {
                NumField("Elle", f.cooldownSec.toDouble(), "sn") { it?.let { v -> set(f.copy(cooldownSec = v.toInt().coerceIn(1, 86_400))) } }
            }
            Hint("Aynı akış bu süre dolmadan tekrar çalışmaz (kısayol düğmesinde 1 sn).")
        }
    }
    GroupedSection(header = "Kısayol", footer = "Açınca akışa \"Kısayol düğmesi\" tetiği eklenir; başlatıcıdaki uzun bas menüsünde de görünür.") {
        val sc = f.shortcut ?: Shortcut()
        fun withShortcut(n: Shortcut): AutomationFlow {
            val on = n.dock || n.widget
            val tr = if (on && f.triggers.none { it is Trigger.Button } && f.triggers.size < AutomationFlow.MAX_TRIGGERS) f.triggers + Trigger.Button else f.triggers
            return f.copy(shortcut = if (on) n else null, triggers = tr)
        }
        GroupedRow("Alt çubuğa ekle", trailing = { CupertinoSwitch(sc.dock, { set(withShortcut(sc.copy(dock = it))) }) })
        GroupedRow("Widget'a ekle", divider = false, trailing = { CupertinoSwitch(sc.widget, { set(withShortcut(sc.copy(widget = it))) }) })
    }
}

@Composable
private fun SummaryStep(
    runner: AutomationRunner, f: AutomationFlow, original: AutomationFlow?,
    onSave: (AutomationFlow) -> Unit, onCopy: (AutomationFlow) -> Unit,
) {
    val p = LocalApplePalette.current
    val check = remember(f) { AutomationCodec.decode(AutomationCodec.encodeFlow(f), { f.id }, comfortEnabled = runner.comfortEnabled()) }
    GroupedSection(header = "Özet") {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(f.name.ifBlank { "Adsız" }, style = textStyle(22.sp, FontWeight.SemiBold, p.label))
            SummaryLine("NE ZAMAN", f.triggers.joinToString("\nya da ") { AutomationText.trigger(it) }.ifBlank { "— (tetik ekleyin)" })
            SummaryLine("HANGİ KOŞULDA", f.conditions.joinToString("\nve ") { AutomationText.condition(it) }.ifBlank { "Koşulsuz" })
            SummaryLine("NE YAPSIN", f.actions.mapIndexed { i, a -> "${i + 1}. ${AutomationText.action(a)}" }.joinToString("\n").ifBlank { "— (eylem ekleyin)" })
            SummaryLine("AYARLAR", "${if (f.enabled) "Etkin" else "Pasif"} · yeniden çalışma ${f.cooldownSec} sn" +
                (f.shortcut?.let { s -> listOfNotNull("alt çubuk".takeIf { s.dock }, "widget".takeIf { s.widget }).joinToString(prefix = " · ") } ?: ""))
        }
    }
    if (!check.ok) {
        GroupedSection(header = "Kaydetmeden önce düzeltin") {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                check.errors.forEach { Text("• ${it.message}", style = textStyle(15.sp, FontWeight.Medium, p.red)) }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PillButton(if (original == null) "Kaydet" else "Değişiklikleri kaydet", { check.flows.firstOrNull()?.let(onSave) }, primary = true, enabled = check.ok)
        PillButton("Şimdi dene", { runner.tryNow(f) }, enabled = f.actions.isNotEmpty())
        PillButton("JSON'u kopyala", { onCopy(f) })
    }
}

@Composable
private fun SummaryLine(label: String, text: String) {
    val p = LocalApplePalette.current
    Column {
        Text(label, style = textStyle(13.sp, FontWeight.SemiBold, p.secondaryLabel))
        Text(text, style = textStyle(17.sp, FontWeight.Normal, p.label))
    }
}

// ============================================================ şablonlar

@Composable
private fun TemplatesPage(onBack: () -> Unit, comfort: Boolean = false, onPick: (AutomationFlow) -> Unit) {
    val p = LocalApplePalette.current
    InnerHeader("Şablonlar", onBack)
    // "Telefonla yaklaşınca kilidi aç" gibi istekler araca yazma komutudur: şemada yok.
    Row(
        Modifier.padding(horizontal = 18.dp).fillMaxWidth()
            .glass(p, Radius.Control, GlassLevel.Regular, tint = p.orange).padding(Space.S2),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S1 + Space.Half),
    ) {
        Icon(Icons.Rounded.Lock, null, tint = p.orange, modifier = Modifier.size(24.dp))
        Text(AutomationTemplates.VEHICLE_COMMAND_NOTE, style = textStyle(16.sp, FontWeight.Medium, p.label))
    }
    GroupedSection(footer = "Şablon düzenleyicide açılır; kaydedene kadar çalışmaz.") {
        AutomationTemplates.all.forEachIndexed { i, t ->
            GroupedRow(t.title, t.subtitle, icon = Icons.Rounded.Bolt, iconTint = p.indigo, divider = i < AutomationTemplates.all.lastIndex,
                onClick = { onPick(t.build(AutomationCodec.randomId())) })
        }
    }
    // Konfor şablonları yalnız ana anahtar açıkken (CLAUDE.md 2026-12-14).
    if (comfort) {
        GroupedSection(
            header = "Araç konfor (deneysel)",
            footer = "Araç destekliyorsa çalışır; her komut Ayarlar → Araç konfor kontrolleri → Komut günlüğü'ne yazılır. " +
                "Kilit açma şablonu PASİF eklenir ve ayrıca Ayarlar'da ek onay ister.",
        ) {
            AutomationTemplates.comfort.forEachIndexed { i, t ->
                GroupedRow(t.title, t.subtitle, icon = Icons.Rounded.Bolt, iconTint = p.orange, divider = i < AutomationTemplates.comfort.lastIndex,
                    onClick = { onPick(t.build(AutomationCodec.randomId())) })
            }
        }
    }
}

// ============================================================ yapay zekâyla yaz

@Composable
private fun AiPage(runner: AutomationRunner, onBack: () -> Unit, onEdit: (AutomationFlow) -> Unit) {
    val p = LocalApplePalette.current
    val clip = LocalClipboardManager.current
    var wish by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<AutomationCodec.DecodeResult?>(null) }
    InnerHeader("Yapay zekâyla yaz", onBack)

    GroupedSection(header = "1 · İsteğinizi yazın", footer = "İstem kiti şemayı, izinli eylemleri ve yasakları içerir. Uygulama hiçbir yapay zekâya kendisi bağlanmaz.") {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CupertinoTextField(wish, { wish = it }, placeholder = "ör. Hafta içi 18:00'de işten çıkınca eve rota ve Spotify", maxLines = 3, modifier = Modifier.fillMaxWidth())
            PillButton("İstem kitini kopyala", {
                clip.setText(AnnotatedString(AutomationPromptKit.build(wish, runner.comfortEnabled())))
                runner.showBanner("İstem kopyalandı", "Sohbet yapay zekânıza yapıştırın")
            }, primary = true)
        }
    }
    GroupedSection(header = "2 · Gelen JSON'u yapıştırın") {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CupertinoTextField(answer, { answer = it; result = null }, placeholder = "{ \"schema\": \"bivaydi.automation\", … }", maxLines = 10, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Panodan yapıştır", { clip.getText()?.text?.let { answer = it; result = null } })
                PillButton("Doğrula", { result = AutomationCodec.decode(answer, comfortEnabled = runner.comfortEnabled()) }, primary = true, enabled = answer.isNotBlank())
            }
        }
    }
    val r = result ?: return
    if (r.ok) {
        GroupedSection(header = "Geçerli · ${r.flows.size} akış", footer = "İçe aktarılan akışlar PASİF eklenir; inceleyip açın.") {
            r.flows.forEachIndexed { i, f ->
                GroupedRow(f.name, f.triggers.joinToString(" · ") { AutomationText.trigger(it) } + " → " + f.actions.size + " eylem",
                    icon = Icons.Rounded.Bolt, iconTint = p.green, divider = i < r.flows.lastIndex,
                    onClick = { onEdit(f.copy(id = AutomationCodec.randomId(), enabled = false)) })
            }
        }
        r.warnings.forEach { Hint("Not: $it") }
        PillButton("Hepsini ekle (pasif)", {
            val n = runner.store.importAll(r.flows.map { it.copy(enabled = false) })
            runner.showBanner("$n akış eklendi", "Pasif; listeden açabilirsiniz")
            onBack()
        }, primary = true)
    } else {
        GroupedSection(header = if (r.forbidden) "Reddedildi: araca yazma eylemi" else "Geçersiz") {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (r.forbidden) Text("Sürüş dinamiği komutu (sürüş modu, rejen, direksiyon/fren/gaz/vites, ADAS, CAN…) hiçbir koşulda gönderilmez; konfor komutları yalnız \"comfort\" türüyle ve ana anahtar açıkken. Bu eylemler kaldırılmadan içe aktarılamaz.",
                    style = textStyle(15.sp, FontWeight.SemiBold, p.red))
                r.errors.forEach { Text("• $it", style = textStyle(15.sp, FontWeight.Medium, p.red)) }
            }
        }
        PillButton("Düzeltme metnini kopyala", {
            clip.setText(AnnotatedString(AutomationPromptKit.fixRequest(r)))
            runner.showBanner("Kopyalandı", "Yapay zekâya geri gönderin")
        })
    }
}

// ============================================================ günlük

@Composable
private fun LogPage(runner: AutomationRunner, onBack: () -> Unit) {
    val p = LocalApplePalette.current
    val log by runner.store.log.collectAsStateWithLifecycle()
    InnerHeader("Çalışma günlüğü", onBack)
    if (log.isEmpty()) { Hint("Henüz çalışma yok."); return }
    GroupedSection(header = "Son ${log.size} (en çok 100)") {
        log.forEachIndexed { i, r ->
            val status = when { r.skipped != null -> "Çalışmadı: ${r.skipped}"; r.ok -> "Tamam"; else -> "Hatalı adım var" }
            val tint = when { r.skipped != null -> p.gray; r.ok -> p.green; else -> p.red }
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${fmtTime(r.timeMs)} · ${r.flowName}", style = textStyle(17.sp, FontWeight.Medium, p.label), maxLines = 1)
                Text("${r.trigger} — $status", style = textStyle(14.sp, FontWeight.Medium, tint))
                r.steps.forEach { Text(it, style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel)) }
            }
            if (i < log.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 18.dp).height(1.dp).background(p.separator))
        }
    }
    PillButton("Günlüğü temizle", { runner.store.clearLog() }, tint = p.red)
}
