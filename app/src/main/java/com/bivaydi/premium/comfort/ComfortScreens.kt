package com.bivaydi.premium.comfort

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.AppContainer
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.StatusBadge
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.control.ComfortCommand
import com.bivaydi.premium.core.vehicle.control.ComfortControlPolicy
import com.bivaydi.premium.core.vehicle.control.ComfortDecision
import com.bivaydi.premium.core.vehicle.control.ComfortFeature
import com.bivaydi.premium.core.vehicle.control.ComfortOrigin
import com.bivaydi.premium.core.vehicle.control.ComfortResult
import com.bivaydi.premium.core.vehicle.control.ComfortVehicleContext
import com.bivaydi.premium.core.vehicle.control.DefrostTarget
import com.bivaydi.premium.core.vehicle.control.SeatPos
import com.bivaydi.premium.core.vehicle.control.SupportLevel
import com.bivaydi.premium.core.vehicle.control.WindowPos
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ayarlar → "Araç konfor kontrolleri (deneysel)": ana anahtar (onaylı, açıkken turuncu rozet), kilit açma otomasyonu ek
 * onayı, arka uç tanılaması ve komut günlüğü (CLAUDE.md 2026-12-14).
 */
@Composable
fun ComfortSettingsSection(c: AppContainer) {
    val p = LocalApplePalette.current
    val scope = rememberCoroutineScope()
    val on by c.settings.comfortControls.collectAsStateWithLifecycle()
    val unlockAuto by c.settings.comfortUnlockAutomation.collectAsStateWithLifecycle()
    val diag by c.comfort.diagnostics.collectAsStateWithLifecycle()
    val log by c.comfort.log.collectAsStateWithLifecycle()
    var confirmMaster by remember { mutableStateOf(false) }
    var confirmUnlock by remember { mutableStateOf(false) }
    var showAllLog by remember { mutableStateOf(false) }

    GroupedSection(
        header = "Araç konfor kontrolleri (deneysel)",
        footer = "Açıkken konfor komutları aracın kendi arayüzüyle (önce BYDAuto — şimdilik yalnız klima; sonra CarPropertyManager) " +
            "gönderilir — araç izin veriyorsa. Cam/sunroof her zaman; bagaj yalnız araç dururken (P ya da D). Sürüş komutları (direksiyon, fren, " +
            "gaz, vites, sürüş modu, rejen, ADAS) hiçbir koşulda yoktur. Her komut aşağıdaki günlüğe yazılır.",
    ) {
        GroupedRow(
            "Araç konfor kontrolleri", subtitle = if (on) "Açık · ${diag.summary}" else "Kapalı (varsayılan)",
            icon = Icons.Rounded.AcUnit, iconTint = p.orange,
            trailing = { CupertinoSwitch(on, { v -> if (v) confirmMaster = true else c.settings.setComfortControls(false) }) },
        )
        GroupedRow(
            "Kilit açma otomasyonu", divider = false,
            subtitle = if (!on) "Önce ana anahtarı açın" else if (unlockAuto) "Açık · yalnız P + araç dururken" else "Kapalı (önerilen)",
            icon = Icons.Rounded.LockOpen, iconTint = p.red,
            trailing = {
                CupertinoSwitch(unlockAuto, { v -> if (v) confirmUnlock = true else c.settings.setComfortUnlockAutomation(false) }, enabled = on)
            },
        )
    }

    if (on) {
        GroupedSection(
            header = "Arka uç tanılama · ${diag.backend}",
            footer = "Yazılabilir olmayan özellikler kontrol ekranlarında gizlenir; ilgili düğmeler aracın kendi ekranını açmaya devam eder. " +
                "Ayrıntı: docs/vehicle-controls-research.md",
        ) {
            GroupedRow(
                diag.summary, subtitle = if (diag.probedAtMs > 0) "Tarama: ${fmt(diag.probedAtMs)}" else null,
                icon = Icons.Rounded.Science, iconTint = p.indigo, divider = diag.features.isNotEmpty() || diag.backends.isNotEmpty(),
                trailing = { PillButton("Yeniden tara", { scope.launch { c.comfort.probe() } }) },
            )
            // Arka uç sırası: BYDAuto > CarPropertyManager > desteklenmiyor. Olmayan arka uç gri (hata değil).
            diag.backends.forEachIndexed { i, b ->
                GroupedRow(
                    "${i + 1}. ${b.name}", subtitle = b.summary, divider = true,
                    trailing = {
                        StatusBadge(
                            when { b.selected -> "Seçili"; b.writable > 0 -> "${b.writable} yazılabilir"; else -> "Kullanılmıyor" },
                            when { b.selected -> p.green; b.writable > 0 -> p.blue; else -> p.gray },
                        )
                    },
                )
            }
            diag.features.forEachIndexed { i, f ->
                val tint = when (f.level) {
                    SupportLevel.WRITABLE -> p.green
                    SupportLevel.READ_ONLY -> p.blue
                    SupportLevel.NO_PERMISSION -> p.orange
                    SupportLevel.UNSUPPORTED -> p.gray
                }
                GroupedRow(
                    f.feature.label, subtitle = f.detail, divider = i < diag.features.lastIndex,
                    trailing = { StatusBadge(f.level.label, tint) },
                )
            }
        }
    }

    GroupedSection(header = "Komut günlüğü · ${log.size}/200", footer = if (log.isEmpty()) "Henüz komut yok." else null) {
        val shown = if (showAllLog) log else log.take(12)
        shown.forEachIndexed { i, e ->
            GroupedRow(
                "${e.command} — ${e.kind}", subtitle = "${fmt(e.timeMs)} · ${e.origin.label} · ${e.detail}",
                icon = Icons.Rounded.History, iconTint = if (e.ok) p.green else p.red, divider = true,
            )
        }
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (log.size > 12) PillButton(if (showAllLog) "Son 12" else "Tümü (${log.size})", { showAllLog = !showAllLog })
            PillButton("Günlüğü sil", { c.comfort.clearLog() }, tint = p.red, enabled = log.isNotEmpty())
        }
    }

    if (confirmMaster) {
        AlertDialog(
            onDismissRequest = { confirmMaster = false },
            title = { Text("Araç konfor kontrolleri açılsın mı?") },
            text = {
                Text(
                    "Deneysel. bivaydi, araç izin veriyorsa klima, koltuk, cam, sunroof, bagaj, ışık ve kilit komutlarını aracın kendi " +
                        "arayüzüyle gönderebilir. Cam/sunroof her zaman, bagaj yalnız araç dururken (P ya da D) çalışır. Sürüş komutları hiç yoktur. " +
                        "Ekranda turuncu rozet görünür. Sorumluluk sürücüdedir.",
                )
            },
            confirmButton = { TextButton(onClick = { c.settings.setComfortControls(true); confirmMaster = false }) { Text("Aç") } },
            dismissButton = { TextButton(onClick = { confirmMaster = false }) { Text("Vazgeç") } },
        )
    }
    if (confirmUnlock) {
        AlertDialog(
            onDismissRequest = { confirmUnlock = false },
            title = { Text("Otomasyonlar kapı kilidini açabilsin mi?") },
            text = {
                Text(
                    "Yalnız sizin kurduğunuz otomasyonlar, yalnız vites P'deyken ve araç dururken kilidi açabilir. Araç uyurken " +
                        "multimedya kapalı olduğundan bu otomasyonlar çoğu zaman çalışmaz; anahtarınızı yanınızda bulundurun.",
                )
            },
            confirmButton = { TextButton(onClick = { c.settings.setComfortUnlockAutomation(true); confirmUnlock = false }) { Text("İzin ver") } },
            dismissButton = { TextButton(onClick = { confirmUnlock = false }) { Text("Vazgeç") } },
        )
    }
}

private fun fmt(ms: Long): String = SimpleDateFormat("dd.MM HH:mm:ss", Locale("tr", "TR")).format(Date(ms))

/**
 * "Araç" kontrol sayfası: klima, koltuk, camlar, sunroof, bagaj, iç/ortam ışığı, kilit. Yalnız ana anahtar açıkken ve
 * araç özelliği yazılabilir bildiriyorsa satır görünür (desteklenmeyen özellik gizli). Kilit açma ikinci onay ister.
 */
@Composable
fun VehicleControlsScreen(c: AppContainer, state: VehicleState, onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val scope = rememberCoroutineScope()
    val on by c.settings.comfortControls.collectAsStateWithLifecycle()
    val diag by c.comfort.diagnostics.collectAsStateWithLifecycle()
    val cs by c.comfort.state.collectAsStateWithLifecycle()
    var last by remember { mutableStateOf<String?>(null) }
    var confirmUnlock by remember { mutableStateOf(false) }
    LaunchedEffect(on) { if (on) c.comfort.refreshState() }

    fun send(cmd: ComfortCommand, origin: ComfortOrigin = ComfortOrigin.USER) {
        scope.launch {
            val r: ComfortResult = c.comfort.send(cmd, origin)
            last = "${com.bivaydi.premium.core.vehicle.control.ComfortText.label(cmd)}: ${r.kind}" + (if (r.ok) "" else " — ${r.detail}")
        }
    }
    fun has(f: ComfortFeature) = on && diag.writable(f)
    val v = ComfortVehicleContext.from(state)
    val bodyOk = ComfortControlPolicy.rules(ComfortCommand.Trunk(true), ComfortOrigin.USER, true, false, v) == ComfortDecision.Allow

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        if (!on) {
            GroupedSection(footer = "Komutlar varsayılan olarak kapalıdır. Açınca araç desteklediği ölçüde buradaki denetimler görünür.") {
                GroupedRow(
                    "Araç konfor kontrolleri kapalı", subtitle = "Ayarlar → Araç konfor kontrolleri (deneysel)",
                    icon = Icons.Rounded.Warning, iconTint = p.orange, divider = false,
                    trailing = { PillButton("Ayarlar", onOpenSettings, primary = true) },
                )
            }
            return@Column
        }
        last?.let { Text(it, style = textStyle(16.sp, FontWeight.Medium, p.secondaryLabel), modifier = Modifier.padding(horizontal = 18.dp)) }
        if (!diag.anyWritable) {
            GroupedSection(footer = "Ayrıntı: Ayarlar → Araç konfor kontrolleri → Arka uç tanılama.") {
                GroupedRow(
                    "Bu araçta yazılabilir konfor özelliği bulunamadı", subtitle = diag.summary,
                    icon = Icons.Rounded.Warning, iconTint = p.gray, divider = false,
                    trailing = { PillButton("Yeniden tara", { scope.launch { c.comfort.probe() } }) },
                )
            }
        }

        // ---- Klima
        val climateRows = listOf(ComfortFeature.CLIMATE_POWER, ComfortFeature.CLIMATE_TEMP, ComfortFeature.AC, ComfortFeature.FAN,
            ComfortFeature.DEFROST_FRONT, ComfortFeature.DEFROST_REAR, ComfortFeature.SEAT_HEAT, ComfortFeature.SEAT_VENT).filter(::has)
        if (climateRows.isNotEmpty()) {
            GroupedSection(header = "Klima ve koltuk") {
                climateRows.forEachIndexed { i, f ->
                    val div = i < climateRows.lastIndex
                    when (f) {
                        ComfortFeature.CLIMATE_POWER -> GroupedRow("Klima", value = cs.power?.let { if (it) "Açık" else "Kapalı" }, icon = Icons.Rounded.AcUnit, iconTint = p.teal, divider = div,
                            trailing = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PillButton("Aç", { send(ComfortCommand.ClimatePower(true)) }); PillButton("Kapat", { send(ComfortCommand.ClimatePower(false)) })
                            } })
                        ComfortFeature.CLIMATE_TEMP -> GroupedRow("Sürücü sıcaklığı", value = cs.setTempC?.let { "%.1f °C".format(it) }, divider = div,
                            trailing = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PillButton("−", { send(ComfortCommand.StepTemperature(false)) }); PillButton("+", { send(ComfortCommand.StepTemperature(true)) })
                            } })
                        ComfortFeature.AC -> GroupedRow("A/C", value = cs.ac?.let { if (it) "Açık" else "Kapalı" }, divider = div,
                            trailing = { CupertinoSwitch(cs.ac == true, { send(ComfortCommand.AirConditioning(it)) }) })
                        ComfortFeature.FAN -> GroupedRow("Fan", value = cs.fan?.toString(), divider = div,
                            trailing = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PillButton("−", { send(ComfortCommand.StepFan(false)) }); PillButton("+", { send(ComfortCommand.StepFan(true)) })
                            } })
                        ComfortFeature.DEFROST_FRONT -> GroupedRow("Ön cam buz çözme", divider = div,
                            trailing = { CupertinoSwitch(cs.defrostFront == true, { send(ComfortCommand.Defrost(DefrostTarget.FRONT, it)) }) })
                        ComfortFeature.DEFROST_REAR -> GroupedRow("Arka cam ısıtma", divider = div,
                            trailing = { CupertinoSwitch(cs.defrostRear == true, { send(ComfortCommand.Defrost(DefrostTarget.REAR, it)) }) })
                        ComfortFeature.SEAT_HEAT -> SeatRow("Koltuk ısıtma", cs.seatHeat, cs.seatHeatRange?.last, div) { s, l -> send(ComfortCommand.SeatHeat(s, l)) }
                        ComfortFeature.SEAT_VENT -> SeatRow("Koltuk havalandırma", cs.seatVent, cs.seatVentRange?.last, div) { s, l -> send(ComfortCommand.SeatVent(s, l)) }
                        else -> Unit
                    }
                }
            }
        }

        // ---- Gövde (yalnız P + duruş)
        val bodyRows = listOf(ComfortFeature.WINDOWS, ComfortFeature.SUNROOF, ComfortFeature.SUNSHADE, ComfortFeature.TRUNK).filter(::has)
        if (bodyRows.isNotEmpty()) {
            GroupedSection(
                header = "Camlar, sunroof, bagaj",
                footer = if (bodyOk) "Cam, sunroof ve perde her zaman; bagaj araç dururken (P ya da D)." else "Cam, sunroof ve perde her zaman; bagaj şu an kullanılamaz: araç dururken (P ya da D, vites/hız doğrulanmalı).",
            ) {
                bodyRows.forEachIndexed { i, f ->
                    val div = i < bodyRows.lastIndex
                    when (f) {
                        ComfortFeature.WINDOWS -> WindowPos.entries.forEach { w ->
                            GroupedRow(w.label, icon = Icons.Rounded.DirectionsCar, iconTint = p.blue, divider = div || w != WindowPos.entries.last(),
                                trailing = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PillButton("Aç", { send(ComfortCommand.Window(w, true)) }, enabled = true)
                                    PillButton("Kapat", { send(ComfortCommand.Window(w, false)) }, enabled = true)
                                } })
                        }
                        ComfortFeature.SUNROOF -> OpenCloseRow("Sunroof", true, div) { send(ComfortCommand.Sunroof(it)) }
                        ComfortFeature.SUNSHADE -> OpenCloseRow("Güneş perdesi", true, div) { send(ComfortCommand.Sunshade(it)) }
                        ComfortFeature.TRUNK -> OpenCloseRow("Bagaj", bodyOk, div) { send(ComfortCommand.Trunk(it)) }
                        else -> Unit
                    }
                }
            }
        }

        // ---- Işık
        val lightRows = listOf(ComfortFeature.INTERIOR_LIGHT, ComfortFeature.AMBIENT_LIGHT).filter(::has)
        if (lightRows.isNotEmpty()) {
            GroupedSection(header = "Işıklar") {
                if (ComfortFeature.INTERIOR_LIGHT in lightRows) {
                    GroupedRow("İç ışık", icon = Icons.Rounded.Lightbulb, iconTint = p.orange, divider = ComfortFeature.AMBIENT_LIGHT in lightRows,
                        trailing = { CupertinoSwitch(cs.interiorLight == true, { send(ComfortCommand.InteriorLight(it)) }) })
                }
                if (ComfortFeature.AMBIENT_LIGHT in lightRows) {
                    // Standart VHAL'de karşılığı yok; bir arka uç desteklerse görünür.
                    val colors = listOf(0xFFFFFF to "Beyaz", 0x2F7BFF to "Mavi", 0xFF8A00 to "Turuncu", 0xB04CFF to "Mor")
                    GroupedRow("Ortam ışığı", icon = Icons.Rounded.Lightbulb, iconTint = p.purple, divider = false,
                        trailing = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            colors.forEach { (rgb, name) -> PillButton(name, { send(ComfortCommand.AmbientLight(rgb, null)) }) }
                            PillButton("%30", { send(ComfortCommand.AmbientLight(null, 30)) })
                            PillButton("%100", { send(ComfortCommand.AmbientLight(null, 100)) })
                        } })
                }
            }
        }

        // ---- Kilit
        if (has(ComfortFeature.DOOR_LOCK)) {
            GroupedSection(header = "Kapılar", footer = "Kilit açma ikinci onay ister ve yalnız P'de, araç dururken çalışır.") {
                GroupedRow(
                    "Kapı kilidi", value = cs.locked?.let { if (it) "Kilitli" else "Açık" }, icon = Icons.Rounded.Lock, iconTint = p.indigo, divider = false,
                    trailing = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("Kilitle", { send(ComfortCommand.DoorLock(true)) }, primary = true)
                        PillButton("Kilidi aç", { confirmUnlock = true }, tint = p.red)
                    } },
                )
            }
        }
    }

    if (confirmUnlock) {
        AlertDialog(
            onDismissRequest = { confirmUnlock = false },
            title = { Text("Kapı kilidi açılsın mı?") },
            text = { Text("Tüm kapıların kilidi açılır. Yalnız vites P'deyken ve araç dururken gönderilir.") },
            confirmButton = {
                TextButton(onClick = { confirmUnlock = false; send(ComfortCommand.DoorLock(false), ComfortOrigin.USER_CONFIRMED) }) { Text("Kilidi aç") }
            },
            dismissButton = { TextButton(onClick = { confirmUnlock = false }) { Text("Vazgeç") } },
        )
    }
}

@Composable
private fun OpenCloseRow(title: String, enabled: Boolean, divider: Boolean, onSet: (Boolean) -> Unit) {
    GroupedRow(title, divider = divider, trailing = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Aç", { onSet(true) }, enabled = enabled)
            PillButton("Kapat", { onSet(false) }, enabled = enabled)
        }
    })
}

@Composable
private fun SeatRow(title: String, levels: Map<SeatPos, Int>, max: Int?, divider: Boolean, onSet: (SeatPos, Int) -> Unit) {
    // Aralığın üstü okunamazsa kademe düğmesi yok (tahmin yok).
    val top = max?.takeIf { it > 0 } ?: return
    SeatPos.entries.forEachIndexed { i, s ->
        GroupedRow(
            "$title · ${s.label}", value = levels[s]?.let { if (it <= 0) "Kapalı" else "Kademe $it" },
            divider = divider || i < SeatPos.entries.lastIndex,
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    (0..top).forEach { l -> PillButton(if (l == 0) "Kapalı" else "$l", { onSet(s, l) }, primary = levels[s] == l) }
                }
            },
        )
    }
}
