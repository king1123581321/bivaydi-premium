package com.bivaydi.premium.feature.launcher.studio

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.rememberClockText
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.SafetyOverride
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.launcher.ActionButton
import com.bivaydi.premium.feature.launcher.ClusterDesign
import com.bivaydi.premium.feature.launcher.ClusterDesignView
import com.bivaydi.premium.feature.launcher.NavSummary
import com.bivaydi.premium.feature.launcher.PreviewMapSlot
import com.bivaydi.premium.feature.launcher.Segmented
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Atölye'de önizlenen şey: yerleşik tasarım ya da JSON tasarım. */
private sealed interface Previewing {
    data class Builtin(val design: ClusterDesign) : Previewing
    data class Json(val spec: KadranSpec, val ref: KadranRef?) : Previewing
}

/**
 * Kadran Atölyesi (tam ekran diyalog): galeri, yapay zekâya tarif (istem kiti), JSON yapıştır + canlı doğrulama,
 * örnek sürüşle önizleme, düzeltme metni, kaydet/adlandır/içe-dışa aktar, telefondan (CarLink) gelenler.
 * Yalnız tasarım verisi üretir; araca hiçbir komut göndermez.
 *
 * @param onUse göstergede kullanılacak tasarım (JSON için [ClusterDesign.WORKSHOP]); çağıran ayarı yazar.
 */
@Composable
fun KadranStudioDialog(
    p: ApplePalette,
    state: VehicleState,
    nav: NavSummary,
    paintArgb: Int,
    centerMap: Boolean,
    current: ClusterDesign,
    onUse: (ClusterDesign) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    remember { KadranStudio.ensure(context) }
    val clipboard = LocalClipboardManager.current
    val designs by KadranStudio.designs.collectAsState()
    val activeRef by KadranStudio.activeRef.collectAsState()
    val phoneUnseen by KadranStudio.phoneUnseen.collectAsState()
    val gallery = remember { KadranStudio.gallery() }

    var tab by remember { mutableStateOf(0) }
    var scenario by remember { mutableStateOf(1) } // 0 hızlanma, 1 dönüş, 2 şarj, 3 canlı
    var night by remember { mutableStateOf(p.dark) }
    var note by remember { mutableStateOf<String?>(null) }
    var previewing by remember {
        mutableStateOf<Previewing>(
            if (current == ClusterDesign.WORKSHOP) KadranStudio.active.value?.let { Previewing.Json(it, activeRef) } ?: Previewing.Builtin(current)
            else Previewing.Builtin(current),
        )
    }
    var tarif by remember { mutableStateOf("") }
    var jsonText by remember { mutableStateOf("") }
    var saveName by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<String?>(null) }
    val result = remember(jsonText) { if (jsonText.isBlank()) null else KadranValidator.parse(jsonText) }
    LaunchedEffect(result) { result?.spec?.let { previewing = Previewing.Json(it, editingId?.let { id -> KadranRef.User(id) }) } }
    LaunchedEffect(note) { if (note != null) { delay(5_000); note = null } }

    val moving = state.displaySpeedKmh > 5f && !SafetyOverride.allLocksOff
    val pal = if (night) ApplePalette.Dark else ApplePalette.Light

    // Örnek sürüş saati (100 ms; yaylar kendi yayıyla yumuşar)
    var tMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(scenario) { while (true) { delay(100); tMs = tMs + 100L } }
    val clock = rememberClockText()
    val date = remember { SimpleDateFormat("d MMM EEE", Locale("tr")).format(Date()) }
    val data = if (scenario == 3) kadranDataFrom(state, nav, clock, date)
        else SampleDrive.frame(SampleScenario.entries[scenario], tMs, clock, date)

    // İçe / dışa aktarma (dosya)
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use { s -> s.readBytes().takeIf { it.size <= KadranJson.MAX_CHARS * 4 }?.toString(Charsets.UTF_8) }
        }.getOrNull()
        if (text == null) note = "Dosya okunamadı ya da çok büyük" else { jsonText = text; editingId = null; tab = 2; note = "Dosya yüklendi: kaydetmeden önce doğrulamayı kontrol edin" }
    }
    var exportText by remember { mutableStateOf<String?>(null) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val t = exportText
        if (uri != null && t != null) {
            note = if (runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(t.toByteArray(Charsets.UTF_8)) } }.isSuccess) "Dışa aktarıldı" else "Yazılamadı"
        }
        exportText = null
    }
    fun share(name: String, json: String) {
        runCatching {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Kadran: $name")
                putExtra(Intent.EXTRA_TEXT, json)
            }, "Tasarımı paylaş").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { note = "Paylaşım açılamadı; JSON panoya kopyalandı" }
        clipboard.setText(AnnotatedString(json))
    }
    fun useJson(spec: KadranSpec, ref: KadranRef) {
        KadranStudio.setActive(ref)
        onUse(ClusterDesign.WORKSHOP)
        previewing = Previewing.Json(spec, ref)
        note = "Göstergede: ${spec.name}"
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(if (p.dark) Color(0xFF0B0C0F) else Color(0xFFF2F2F7))
                .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Kadran Atölyesi", style = textStyle(28.sp, FontWeight.Bold, p.label))
                    Text(
                        "Tarif et, yapay zekâya yazdır, yapıştır, örnek sürüşte dene, göstergede kullan.",
                        style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel),
                    )
                }
                ActionButton(p, "Kapat", null, onDismiss)
            }
            note?.let { Text(it, style = textStyle(16.sp, FontWeight.SemiBold, p.blue)) }
            if (phoneUnseen.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().appleMaterial(p, 18.dp).padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Telefondan ${phoneUnseen.size} yeni tasarım geldi (CarLink)", style = textStyle(16.sp, FontWeight.SemiBold, p.label), modifier = Modifier.weight(1f))
                    ActionButton(p, "Göster", p.blue) { tab = 3; KadranStudio.clearPhoneUnseen() }
                }
            }

            // ---- Önizleme
            Box(Modifier.fillMaxWidth().aspectRatio(1920f / 720f).clip(RoundedCornerShape(24.dp)).border(1.dp, p.separator, RoundedCornerShape(24.dp))) {
                when (val pv = previewing) {
                    is Previewing.Builtin -> ClusterDesignView(pv.design, pal, state, nav, paintArgb, centerMap, PreviewMapSlot, Modifier.fillMaxSize())
                    is Previewing.Json -> KadranView(pv.spec, data, pal, PreviewMapSlot, Modifier.fillMaxSize(), preview = true)
                }
                val tag = when {
                    previewing is Previewing.Builtin -> "CANLI VERİ"
                    scenario == 3 -> if (state.isDemo) "CANLI · DEMO" else "CANLI VERİ"
                    else -> "ÖRNEK VERİ · ${SampleScenario.entries[scenario].title}"
                }
                Text(
                    tag, style = eyebrow(13.sp, Color.White),
                    modifier = Modifier.align(Alignment.TopStart).padding(10.dp).clip(RoundedCornerShape(8.dp))
                        .background(Color(0xB3000000)).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Önizleme verisi", style = textStyle(16.sp, FontWeight.SemiBold, p.label))
                Segmented(p, listOf("Hızlanma", "Dönüş", "Şarj", "Canlı"), scenario, { scenario = it; tMs = 0 })
                Segmented(p, listOf("Gece", "Gündüz"), if (night) 0 else 1, { night = it == 0 })
                when (val pv = previewing) {
                    is Previewing.Json -> pv.ref?.let { r -> ActionButton(p, "Göstergede kullan", p.blue) { useJson(pv.spec, r) } }
                    is Previewing.Builtin -> ActionButton(p, "Göstergede kullan", p.blue) { onUse(pv.design); note = "Göstergede: ${pv.design.title}" }
                }
            }

            Segmented(p, listOf("Galeri", "Yapay zekâya tarif et", "JSON yapıştır", "Kayıtlı · ${designs.size}"), tab, { tab = it })
            if (moving && tab != 0) {
                Text(
                    "Araç hareket hâlinde: tasarım yazma ve düzenleme yalnız dururken. Galeriden seçebilirsiniz.",
                    style = textStyle(16.sp, FontWeight.SemiBold, p.orange),
                )
            }
            if (!(moving && tab != 0)) when (tab) {
                // ------------------------------------------------ Galeri
                0 -> {
                    Text("HAZIR GALERİ · ${ClusterDesign.entries.size - 1 + gallery.size} TASARIM", style = eyebrow(14.sp, p.secondaryLabel))
                    val items: List<Previewing> = ClusterDesign.entries.filter { it != ClusterDesign.WORKSHOP }.map { Previewing.Builtin(it) } +
                        gallery.map { Previewing.Json(it.spec, KadranRef.Gallery(it.file)) }
                    items.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { item ->
                                val title = when (item) { is Previewing.Builtin -> item.design.title; is Previewing.Json -> item.spec.name }
                                val sub = when (item) { is Previewing.Builtin -> item.design.subtitle; is Previewing.Json -> item.spec.description ?: "" }
                                val on = when (item) {
                                    is Previewing.Builtin -> current == item.design
                                    is Previewing.Json -> current == ClusterDesign.WORKSHOP && activeRef == item.ref
                                }
                                Column(
                                    Modifier.weight(1f).appleMaterial(p, 20.dp)
                                        .border(if (on) 2.dp else 0.dp, if (on) p.blue else Color.Transparent, RoundedCornerShape(20.dp))
                                        .clickable { previewing = item }.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(Modifier.fillMaxWidth().aspectRatio(1920f / 720f).clip(RoundedCornerShape(12.dp))) {
                                        when (item) {
                                            is Previewing.Builtin -> ClusterDesignView(item.design, pal, state, nav, paintArgb, centerMap, PreviewMapSlot, Modifier.fillMaxSize())
                                            is Previewing.Json -> KadranView(item.spec, data, pal, PreviewMapSlot, Modifier.fillMaxSize())
                                        }
                                    }
                                    Text(title, style = textStyle(16.sp, FontWeight.SemiBold, p.label), maxLines = 1)
                                    Text(sub, style = textStyle(14.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ActionButton(p, if (on) "Seçili" else "Kullan", if (on) null else p.blue) {
                                            when (item) {
                                                is Previewing.Builtin -> { onUse(item.design); previewing = item; note = "Göstergede: ${item.design.title}" }
                                                is Previewing.Json -> useJson(item.spec, item.ref!!)
                                            }
                                        }
                                        if (item is Previewing.Json) {
                                            val g = gallery.firstOrNull { KadranRef.Gallery(it.file) == item.ref }
                                            if (g != null) ActionButton(p, "Kopyala ve düzenle", null) { jsonText = g.json; editingId = null; saveName = g.spec.name + " (kopya)"; tab = 2 }
                                        }
                                    }
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                // ------------------------------------------------ Tarif
                1 -> {
                    Steps(p, listOf(
                        "Aşağıya istediğiniz kadranı anlatın (renkler, nerede ne olsun, harita, gece/gündüz).",
                        "\"İstem kitini kopyala\": şema, kurallar ve örneklerle birlikte panoya alınır.",
                        "Kiti istediğiniz yapay zekâ sohbetine yapıştırın, dönen JSON'u \"JSON yapıştır\" sekmesine yapıştırın.",
                    ))
                    OutlinedTextField(
                        tarif, { tarif = it.take(1500) }, Modifier.fillMaxWidth().heightIn(min = 140.dp),
                        label = { Text("Tarifiniz") },
                        placeholder = { Text("Ör. Gece lacivert zemin, solda büyük hız yayı, sağda batarya halkası ve menzil, ortada dönüş kartı; sade ve okunaklı.") },
                        textStyle = textStyle(17.sp, FontWeight.Medium, p.label), colors = fieldColors(p),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ActionButton(p, "İstem kitini kopyala", p.blue) { clipboard.setText(AnnotatedString(KadranPrompts.kit(tarif))); note = "İstem kiti panoya kopyalandı" }
                        ActionButton(p, "Yalnız şemayı kopyala", null) { clipboard.setText(AnnotatedString(KadranPrompts.schemaDoc())); note = "Şema panoya kopyalandı" }
                        ActionButton(p, "JSON yapıştır →", null) { tab = 2 }
                    }
                    Text("İSTEM KİTİ", style = eyebrow(14.sp, p.secondaryLabel))
                    MonoBox(p, KadranPrompts.kit(tarif), 260)
                }
                // ------------------------------------------------ JSON
                2 -> {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ActionButton(p, "Panodan yapıştır", p.blue) {
                            val t = clipboard.getText()?.text
                            if (t.isNullOrBlank()) note = "Pano boş" else { jsonText = t.take(KadranJson.MAX_CHARS + 1); editingId = null }
                        }
                        ActionButton(p, "Dosyadan içe aktar", null) { importer.launch(arrayOf("application/json", "text/*")) }
                        ActionButton(p, "Örnekle başla", null) { jsonText = KadranPrompts.EXAMPLE_MINIMAL; editingId = null }
                        ActionButton(p, "Temizle", null) { jsonText = ""; editingId = null; saveName = "" }
                    }
                    OutlinedTextField(
                        jsonText, { jsonText = it }, Modifier.fillMaxWidth().height(360.dp),
                        label = { Text(if (editingId != null) "JSON (kayıtlı tasarımı düzenliyorsunuz)" else "Kadran JSON'u") },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = p.label),
                        colors = fieldColors(p),
                    )
                    val r = result
                    if (r != null) {
                        if (r.ok) {
                            Text(
                                "Geçerli · ${r.spec?.elements?.size} öğe · ${r.spec?.name}" + if (r.warnings.isNotEmpty()) " · ${r.warnings.size} uyarı" else "",
                                style = textStyle(16.sp, FontWeight.SemiBold, p.green),
                            )
                        } else {
                            Text("${r.errors.size} hata: tasarım kaydedilemez", style = textStyle(16.sp, FontWeight.SemiBold, p.red))
                        }
                        r.issues.take(14).forEach {
                            Text("• " + it.text(), style = textStyle(15.sp, FontWeight.Medium, if (it.error) p.red else p.orange))
                        }
                        if (r.issues.size > 14) Text("… ${r.issues.size - 14} sorun daha", style = textStyle(14.sp, FontWeight.Medium, p.secondaryLabel))
                        if (!r.ok || r.warnings.isNotEmpty()) {
                            ActionButton(p, "Düzeltme metnini kopyala (yapay zekâya gönder)", p.orange) {
                                clipboard.setText(AnnotatedString(KadranPrompts.fix(jsonText, r))); note = "Düzeltme metni panoya kopyalandı"
                            }
                        }
                        if (r.ok) {
                            OutlinedTextField(
                                saveName, { saveName = it.take(40) }, Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                                label = { Text("Ad (boşsa JSON'daki ad)") }, singleLine = true,
                                textStyle = textStyle(17.sp, FontWeight.Medium, p.label), colors = fieldColors(p),
                            )
                            fun doSave(use: Boolean) {
                                when (val s = KadranStudio.save(jsonText, KadranStore.SOURCE_STUDIO, saveName.ifBlank { null }, editingId)) {
                                    is KadranStore.SaveResult.Ok -> {
                                        editingId = s.design.id
                                        note = "Kaydedildi: ${s.design.name}"
                                        if (use) KadranValidator.parse(s.design.json).spec?.let { useJson(it, KadranRef.User(s.design.id)) }
                                    }
                                    is KadranStore.SaveResult.Invalid -> note = "Geçersiz: ${s.result.errors.firstOrNull()?.text()}"
                                    is KadranStore.SaveResult.Failed -> note = s.reason
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                ActionButton(p, if (editingId != null) "Değişiklikleri kaydet" else "Kaydet", null) { doSave(false) }
                                ActionButton(p, "Kaydet ve göstergede kullan", p.blue) { doSave(true) }
                            }
                        }
                    } else {
                        Text(
                            "Yapay zekânın verdiği JSON'u yapıştırın. Satır ve alan yoluyla Türkçe hata gösterilir; hata varsa düzeltme metnini kopyalayıp yapay zekâya geri gönderin.",
                            style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel),
                        )
                    }
                }
                // ------------------------------------------------ Kayıtlı
                else -> {
                    if (designs.isEmpty()) Text("Henüz kayıtlı tasarım yok.", style = textStyle(16.sp, FontWeight.Medium, p.secondaryLabel))
                    designs.forEach { d ->
                        SavedRow(
                            p, d, active = current == ClusterDesign.WORKSHOP && activeRef == KadranRef.User(d.id),
                            onPreview = { KadranValidator.parse(d.json).spec?.let { previewing = Previewing.Json(it, KadranRef.User(d.id)) } },
                            onUse = { KadranValidator.parse(d.json).spec?.let { useJson(it, KadranRef.User(d.id)) } },
                            onEdit = { jsonText = d.json; editingId = d.id; saveName = d.name; tab = 2 },
                            onRename = { n -> note = when (val r = KadranStudio.rename(d.id, n)) { is KadranStore.SaveResult.Ok -> "Adlandırıldı: ${r.design.name}"; else -> "Adlandırılamadı" } },
                            onShare = { share(d.name, d.json) },
                            onExportFile = { exportText = d.json; exporter.launch(KadranStore.slug(d.name) + ".json") },
                            onDelete = { KadranStudio.delete(d.id); note = "Silindi: ${d.name}" },
                        )
                    }
                    Text("TELEFONDAN GÖNDER (CarLink)", style = eyebrow(14.sp, p.secondaryLabel))
                    Text(
                        "CarLink açıkken telefonunuzdan commands.json'a şu komutu ekleyin; tasarım doğrulanıp \"Kayıtlı\"ya düşer. " +
                            "activate: true ise araç dururken göstergede seçilir (yalnız tasarım verisi taşır).",
                        style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel),
                    )
                    MonoBox(p, "{\"id\":\"k1\",\"type\":\"cluster_design\",\"args\":{\"activate\":false,\"design\":{ …kadran JSON… }}}", 80)
                    Spacer(Modifier.height(8.dp))
                    ActionButton(p, "Dosyadan içe aktar", null) { importer.launch(arrayOf("application/json", "text/*")) }
                }
            }
        }
    }
}

@Composable
private fun Steps(p: ApplePalette, steps: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        steps.forEachIndexed { i, s -> Text("${i + 1}. $s", style = textStyle(16.sp, FontWeight.Medium, p.label)) }
    }
}

@Composable
private fun MonoBox(p: ApplePalette, text: String, heightDp: Int) {
    SelectionContainer {
        Text(
            text, style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = p.secondaryLabel),
            modifier = Modifier.fillMaxWidth().heightIn(max = heightDp.dp).clip(RoundedCornerShape(14.dp)).background(p.fill)
                .verticalScroll(rememberScrollState()).padding(14.dp),
        )
    }
}

@Composable
private fun fieldColors(p: ApplePalette) = OutlinedTextFieldDefaults.colors(
    focusedTextColor = p.label, unfocusedTextColor = p.label, focusedBorderColor = p.blue, unfocusedBorderColor = p.separator,
    focusedLabelColor = p.blue, unfocusedLabelColor = p.secondaryLabel, cursorColor = p.blue,
    focusedPlaceholderColor = p.tertiaryLabel, unfocusedPlaceholderColor = p.tertiaryLabel,
)

@Composable
private fun SavedRow(
    p: ApplePalette, d: SavedKadran, active: Boolean,
    onPreview: () -> Unit, onUse: () -> Unit, onEdit: () -> Unit, onRename: (String) -> Unit,
    onShare: () -> Unit, onExportFile: () -> Unit, onDelete: () -> Unit,
) {
    var renaming by remember(d.id) { mutableStateOf(false) }
    var newName by remember(d.id) { mutableStateOf(d.name) }
    var confirmDelete by remember(d.id) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().appleMaterial(p, 18.dp).clickable(onClick = onPreview).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(d.name + if (active) " · göstergede" else "", style = textStyle(17.sp, FontWeight.SemiBold, if (active) p.blue else p.label), maxLines = 1)
                Text(
                    "${d.source} · " + SimpleDateFormat("d MMM HH:mm", Locale("tr")).format(Date(d.savedAtMs)),
                    style = textStyle(14.sp, FontWeight.Medium, p.secondaryLabel),
                )
            }
        }
        if (renaming) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(newName, { newName = it.take(40) }, Modifier.weight(1f), singleLine = true,
                    textStyle = textStyle(16.sp, FontWeight.Medium, p.label), colors = fieldColors(p))
                ActionButton(p, "Tamam", p.blue) { if (newName.isNotBlank()) onRename(newName.trim()); renaming = false }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(p, "Kullan", p.blue, onUse)
            ActionButton(p, "Düzenle", null, onEdit)
            ActionButton(p, "Adlandır", null) { renaming = !renaming }
            ActionButton(p, "Paylaş", null, onShare)
            ActionButton(p, "Dosyaya aktar", null, onExportFile)
            ActionButton(p, if (confirmDelete) "Silmeyi onayla" else "Sil", if (confirmDelete) p.red else null) {
                if (confirmDelete) onDelete() else confirmDelete = true
            }
        }
    }
}
