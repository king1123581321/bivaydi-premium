package com.bivaydi.premium.memory

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.storage.StorageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.StatusBadge
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.WallpaperStore
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.memory.AnimationScales
import com.bivaydi.premium.core.vehicle.memory.AutoCleanReason
import com.bivaydi.premium.core.vehicle.memory.ByteFormat
import com.bivaydi.premium.core.vehicle.memory.StorageCategory
import com.bivaydi.premium.core.vehicle.memory.StorageHealth
import com.bivaydi.premium.core.vehicle.memory.StorageItem
import com.bivaydi.premium.core.vehicle.memory.StorageSelection
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Büyük eylem düğmesi yüksekliği (araç içi, eldivenli parmak). */
private val BigButton = 72.dp

private fun mb(bytes: Long) = ByteFormat.human(bytes)

/**
 * "Bellek ve Depolama" — Araç merkezindeki "Bellek temizle" döşemesi. Üç sekme: Bellek · Depolama · Performans.
 * Dürüst: Android'in izin verdiği sınırlar ekranda açıkça yazılır; ölçülemeyen değer uydurulmaz.
 */
@Composable
fun MemoryHubScreen(settings: AppSettings, modifier: Modifier = Modifier, initialTab: Int = 0) {
    var tab by rememberSaveable { mutableStateOf(initialTab.coerceIn(0, 2)) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        CupertinoSegmented(listOf("Bellek", "Depolama", "Performans"), tab, { tab = it }, large = true)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (tab) {
                0 -> MemoryTab(Modifier.fillMaxSize())
                1 -> StorageTab(Modifier.fillMaxSize())
                else -> PerformanceTab(settings, onOpenStorage = { tab = 1 }, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

// =====================================================================================================  BELLEK

@Composable
private fun MemoryTab(modifier: Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val cleaner = remember { MemoryCleaner.get(ctx) }
    val st by cleaner.state.collectAsState()
    var learned by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        cleaner.start()
        var tick = 0
        while (true) {
            cleaner.refresh(withPlan = tick % 5 == 0)
            learned = cleaner.learnedCount()
            tick++
            delay(3_000)
        }
    }

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth > 760.dp
            if (wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    RingCard(st, Modifier.weight(1.2f).height(300.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        OwnUsageCard(st, Modifier.fillMaxWidth())
                        CleanButton(st, cleaner::cleanNow)
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    RingCard(st, Modifier.fillMaxWidth().height(280.dp))
                    OwnUsageCard(st, Modifier.fillMaxWidth())
                    CleanButton(st, cleaner::cleanNow)
                }
            }
        }

        st.result?.let { ResultCard(it) }

        Card(p) {
            ToggleRow(
                "Akıllı otomatik temizlik",
                "Boş bellek %15'in altına inince ya da sürüşte 30 dakikada bir, en uygun adayları kapatır. Sürerken navigasyon ve müzik korunur." +
                    if (st.lastAutoMs > 0) " Son otomatik: ${time(st.lastAutoMs)}." else "",
                st.autoEnabled, cleaner::setAuto,
            )
        }

        Card(p) {
            Text("NASIL KARAR VERİLİYOR", style = eyebrow(14.sp, p.secondaryLabel))
            Text(
                "Cihaz üzerinde, internete hiçbir şey gönderilmeden: son kullanım, kullanım sıklığı, günün saati, sürüş durumu ve " +
                    "(varsa) uygulamanın bellek kullanımıyla puan verilir. Kapattığınız bir uygulamayı 10 dakika içinde yeniden açarsanız " +
                    "o uygulama bir dahaki sefere daha geç kapatılır." + if (learned > 0) " Şu an $learned uygulama için öğrenilmiş tercih var." else "",
                style = textStyle(15.sp, FontWeight.Normal, p.secondaryLabel),
            )
            if (learned > 0) PillButton("Öğrenileni sıfırla", { cleaner.forgetLearning(); learned = 0 }, modifier = Modifier.height(TouchTarget))
            st.preview?.let { plan ->
                if (plan.targets.isNotEmpty()) {
                    Text("SIRADAKİ ADAYLAR", style = eyebrow(14.sp, p.secondaryLabel), modifier = Modifier.padding(top = 6.dp))
                    plan.targets.take(6).forEach { c ->
                        AppLine(c.label, c.reasons.joinToString(" · "), "%.0f".format(c.score * 100))
                    }
                } else {
                    Text("Şu an kapatmaya uygun aday yok.", style = textStyle(15.sp, FontWeight.Medium, p.label))
                }
                val kept = plan.kept.groupingBy { it.reason }.eachCount()
                if (kept.isNotEmpty()) {
                    Text(
                        "Korunanlar: " + kept.entries.sortedByDescending { it.value }.joinToString(" · ") { "${it.key} (${it.value})" },
                        style = textStyle(14.sp, FontWeight.Normal, p.tertiaryLabel),
                    )
                }
            }
        }

        Card(p) {
            Text("ERİŞİM", style = eyebrow(14.sp, p.secondaryLabel))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Kullanım erişimi", style = textStyle(17.sp, FontWeight.SemiBold, p.label))
                    Text(
                        if (st.usageAccess) "Verildi: hangi uygulamayı ne zaman kullandığınız (yalnız bu cihazda) puanlamaya katılır."
                        else "Verilmezse yalnız bu uygulamadan açtığınız uygulamalar bilinir; sıralama kaba kalır. Ayarlar'da bir anahtardır, istediğinizde kapatabilirsiniz.",
                        style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel),
                    )
                }
                if (!st.usageAccess) {
                    PillButton("Erişim ver", { UsageAccess.openSettings(ctx) }, primary = true, modifier = Modifier.height(TouchTarget))
                    // DiLink ayar sayfasını gizliyorsa: uygulama içi yerel ADB ile tek dokunuş (appops).
                    com.bivaydi.premium.feature.media.adb.AdbGrantButton(com.bivaydi.premium.feature.media.adb.AdbGrantKind.UsageAccess)
                } else StatusBadge("Açık", p.green)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("ADB kabuğu", style = textStyle(17.sp, FontWeight.SemiBold, p.label))
                    Text(
                        when (st.privilegedShell) {
                            true -> "Bağlı: uygulamalar `am kill` ile kapatılır, bellek kullanımları ölçülür (yalnız önbellekli süreçler; zorla durdurma yok)."
                            false -> "Yok: uygulama Android'in genel izniyle (yalnız arka plandaki süreçler) temizlik yapar. Bu normaldir."
                            null -> "Denetleniyor…"
                        },
                        style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel),
                    )
                }
                StatusBadge(if (st.privilegedShell == true) "Bağlı" else "Yok", if (st.privilegedShell == true) p.green else p.gray)
            }
        }

        Text(
            "Android, arka plandaki uygulamaları gerektiğinde zaten kapatır; temizlik en çok bu uygulamanın önbelleklerinde ve arka planda " +
                "biriken uygulamalarda işe yarar. Ekranda açık olan, müzik çalan, navigasyon yapan uygulamalara, sistem ve BYD uygulamalarına, " +
                "DiPlay/OverDrive/Carlinkit gibi araç köprülerine dokunulmaz. Kapatılan uygulama bir sonraki açılışta biraz daha geç açılabilir.",
            style = textStyle(14.sp, FontWeight.Normal, p.tertiaryLabel),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun RingCard(st: MemoryUiState, modifier: Modifier) {
    val p = LocalApplePalette.current
    val snap = st.snapshot
    val frac by animateFloatAsState(snap?.usedFraction ?: 0f, tween(700), label = "ram")
    val ringColor = when {
        snap == null -> p.gray
        snap.lowMemory || frac > 0.85f -> p.red
        frac > 0.7f -> p.orange
        else -> p.green
    }
    Row(
        modifier.appleMaterial(p, 36.dp).padding(24.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = 22.dp.toPx()
                val inset = w / 2
                val arc = Size(size.width - w, size.height - w)
                drawArc(p.fill, -90f, 360f, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
                drawArc(ringColor, -90f, 360f * frac, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (snap == null) "—" else "%${(frac * 100).toInt()}", style = displayNumber(52.sp, FontWeight.Light, p.label))
                Text("kullanımda", style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("BELLEK (RAM)", style = eyebrow(14.sp, p.secondaryLabel))
            if (snap != null) {
                Text("${mb(snap.availBytes)} boş", style = displayNumber(34.sp, FontWeight.SemiBold, p.label), maxLines = 1)
                Text("${mb(snap.usedBytes)} / ${mb(snap.totalBytes)} kullanımda", style = textStyle(16.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 2)
                Text("Sistem sınırı: ${mb(snap.thresholdBytes)}", style = textStyle(14.sp, FontWeight.Normal, p.tertiaryLabel))
                if (snap.lowMemory) StatusBadge("Bellek az", p.red)
            } else {
                Text("Ölçülüyor…", style = textStyle(18.sp, FontWeight.Medium, p.secondaryLabel))
            }
        }
    }
}

@Composable
private fun OwnUsageCard(st: MemoryUiState, modifier: Modifier) {
    val p = LocalApplePalette.current
    val s = st.snapshot
    Column(modifier.appleMaterial(p, 30.dp).padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("BU UYGULAMA", style = eyebrow(14.sp, p.secondaryLabel))
        if (s == null) { Text("—", style = textStyle(18.sp, FontWeight.Medium, p.label)); return@Column }
        Text("${mb(s.ownPssKb * 1024)} (PSS)", style = displayNumber(28.sp, FontWeight.SemiBold, p.label))
        Text(
            "Java ${mb(s.ownJavaBytes)} · yerel ${mb(s.ownNativeBytes)} · önbellekler ${mb(s.cachesBytes)}",
            style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CleanButton(st: MemoryUiState, onClean: () -> Unit) {
    val p = LocalApplePalette.current
    val prog by animateFloatAsState(if (st.running) st.progress else 0f, tween(400), label = "clean")
    Box(
        Modifier.fillMaxWidth().height(BigButton).clip(RoundedCornerShape(50))
            .background(if (st.running) p.fill else p.blue)
            .clickable(enabled = !st.running, onClick = onClean),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (st.running) Box(Modifier.fillMaxWidth(prog.coerceIn(0f, 1f)).height(BigButton).background(p.blue.copy(alpha = 0.55f)))
        Text(
            if (st.running) st.step.ifBlank { "Temizleniyor…" } else "Temizle",
            style = textStyle(22.sp, FontWeight.SemiBold, if (st.running) p.label else Color.White),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun ResultCard(r: CleanResult) {
    val p = LocalApplePalette.current
    Card(p, tint = if (r.freedBytes >= 50L * 1024 * 1024) p.green else null) {
        Text(
            when (r.auto) {
                AutoCleanReason.LOW_MEMORY -> "OTOMATİK · BELLEK AZALDI · ${time(r.atMs)}"
                AutoCleanReason.PERIODIC_DRIVING -> "OTOMATİK · SÜRÜŞ · ${time(r.atMs)}"
                null -> "SONUÇ · ${time(r.atMs)}"
            },
            style = eyebrow(14.sp, p.secondaryLabel),
        )
        Text("≈ ${mb(r.freedBytes)} boşaldı", style = displayNumber(40.sp, FontWeight.SemiBold, p.label))
        Text(
            if (r.freedBytes < 20L * 1024 * 1024)
                "Ölçülen fark küçük: Android bu uygulamaları zaten kapatmış ya da hemen yeniden başlatmış olabilir. Bu normaldir."
            else "Sistemin boş belleği temizlikten 2 saniye sonra ölçüldü (önce ${mb(r.availBefore)}, sonra ${mb(r.availAfter)}).",
            style = textStyle(15.sp, FontWeight.Normal, p.secondaryLabel),
        )
        Text(
            "Bu uygulama: önbelleklerden ${mb(r.cachesFreedBytes)} bırakıldı" +
                (if (r.ownFreedKb > 0) ", PSS ${mb(r.ownFreedKb * 1024)} azaldı" else "") + ".",
            style = textStyle(15.sp, FontWeight.Medium, p.label),
        )
        if (r.apps.isEmpty()) {
            Text("Kapatılacak arka plan uygulaması bulunmadı.", style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel))
        } else {
            Text("KAPATILAN ARKA PLAN UYGULAMALARI (${r.apps.size})", style = eyebrow(14.sp, p.secondaryLabel), modifier = Modifier.padding(top = 4.dp))
            r.apps.forEach { a -> AppLine(a.label, a.reasons.joinToString(" · "), a.method) }
        }
        if (!r.usageAccess) Text("Kullanım erişimi olmadan sıralama kaba bir tahmindir.", style = textStyle(14.sp, FontWeight.Normal, p.tertiaryLabel))
    }
}

@Composable
private fun AppLine(title: String, subtitle: String, trailing: String) {
    val p = LocalApplePalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = textStyle(16.sp, FontWeight.SemiBold, p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(trailing, style = textStyle(14.sp, FontWeight.Medium, p.tertiaryLabel), maxLines = 1)
    }
}

// =====================================================================================================  DEPOLAMA

@Composable
private fun StorageTab(modifier: Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val cleaner = remember { StorageCleaner.get(ctx) }
    val st by cleaner.state.collectAsState()
    val scope = rememberCoroutineScope()
    var confirmClean by remember { mutableStateOf(false) }
    var confirmRecordings by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(setOf<StorageCategory>()) }
    var otherMsg by remember { mutableStateOf<String?>(null) }

    val readPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { cleaner.refreshStatus() }
    val systemDelete = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        cleaner.onSystemDeleteResult(res.resultCode == Activity.RESULT_OK)
    }
    val clearCaches = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { cleaner.refreshStatus() }
    LaunchedEffect(Unit) { cleaner.refreshStatus() }
    LaunchedEffect(st.systemDeleteRequest) {
        val s = st.systemDeleteRequest ?: return@LaunchedEffect
        runCatching { systemDelete.launch(IntentSenderRequest.Builder(s).build()) }.onFailure { cleaner.onSystemDeleteResult(false) }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            FreeSpaceCard(st.freeBytes, st.totalBytes)

            if (!st.readAccess || (FilesAccess.supported && !st.allFilesAccess)) {
                Card(p) {
                    Text("DOSYA ERİŞİMİ", style = eyebrow(14.sp, p.secondaryLabel))
                    Text(
                        "Bu uygulamanın kendi önbellekleri izinsiz temizlenir. İndirilenler ve diğer klasörleri taramak için okuma izni, " +
                            "başka uygulamaların bıraktığı dosyaları doğrudan silmek için \"Tüm dosyalara erişim\" gerekir. " +
                            "Bu erişim yoksa silme, Android'in toplu onay penceresiyle sorulur. Fotoğraf, müzik ve belgeleriniz hiçbir zaman kendiliğinden seçilmez.",
                        style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!st.readAccess) PillButton("Okuma izni", { readPerm.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE) }, primary = true, modifier = Modifier.height(TouchTarget))
                        if (FilesAccess.supported && !st.allFilesAccess) PillButton("Tüm dosyalara erişim", { FilesAccess.openAllFilesSettings(ctx) }, modifier = Modifier.height(TouchTarget))
                    }
                }
            }

            if (st.suggestWeekly) {
                Card(p, tint = p.indigo) {
                    Text("ÖNERİ", style = eyebrow(14.sp, p.secondaryLabel))
                    Text("Önbellekleri ve eski indirmeleri sık temizliyorsunuz. Her hafta otomatik temizlensin mi?", style = textStyle(17.sp, FontWeight.SemiBold, p.label))
                    Text("Yalnız bu uygulamanın önbellekleri ile eski APK/yarım indirmeler; başka hiçbir kategori. Sürerken çalışmaz.", style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PillButton("Evet, haftalık", { cleaner.setAutoWeekly(true) }, primary = true, modifier = Modifier.height(TouchTarget))
                        PillButton("Şimdi değil", cleaner::dismissSuggestion, modifier = Modifier.height(TouchTarget))
                    }
                }
            }

            Card(p) {
                ToggleRow(
                    "Haftalık otomatik temizlik",
                    "Yalnız bu uygulamanın önbellekleri + eski APK ve yarım indirmeler. Varsayılan kapalı.",
                    st.autoWeekly, cleaner::setAutoWeekly,
                )
            }

            st.message?.let { Text(it, style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel), modifier = Modifier.padding(horizontal = 8.dp)) }
            st.result?.let { StorageResultCard(it) }

            if (st.scanning) {
                Card(p) {
                    Text("TARANIYOR", style = eyebrow(14.sp, p.secondaryLabel))
                    Text(st.scanStep.ifBlank { "…" }, style = textStyle(18.sp, FontWeight.SemiBold, p.label))
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)), color = p.blue, trackColor = p.fill)
                    PillButton("İptal", cleaner::cancel, modifier = Modifier.height(TouchTarget))
                }
            } else if (!st.scanned) {
                PillButton("Tara", cleaner::scan, primary = true, modifier = Modifier.fillMaxWidth().height(BigButton))
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton("Yeniden tara", cleaner::scan, modifier = Modifier.height(TouchTarget))
                }
                val otherFooter: @Composable () -> Unit = {
                    OtherCachesActions(otherMsg, onTrim = {
                        scope.launch {
                            val msg = cleaner.trimOtherAppCaches()
                            when {
                                msg != null -> otherMsg = msg
                                FilesAccess.allFiles() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                                    runCatching { clearCaches.launch(Intent(StorageManager.ACTION_CLEAR_APP_CACHE)) }
                                        .onFailure { otherMsg = "Sistem önbellek temizleme penceresi açılamadı." }
                                else -> otherMsg = "ADB kabuğu ya da \"Tüm dosyalara erişim\" olmadan Android, başka uygulamaların önbelleğini silmeye izin vermez. Listeden bir uygulamaya dokunup \"Depolama › Önbelleği temizle\" diyebilirsiniz."
                            }
                        }
                    })
                }
                StorageCategory.values().forEach { cat ->
                    val items = st.items.filter { it.category == cat }
                    if (items.isEmpty() && cat != StorageCategory.APP_CACHE) return@forEach
                    CategoryCard(
                        cat, items, st.selected, expanded = cat in expanded,
                        onExpand = { expanded = if (cat in expanded) expanded - cat else expanded + cat },
                        onToggleCategory = { on ->
                            if (on && cat.needsConfirm) confirmRecordings = true else cleaner.toggleCategory(cat, on)
                        },
                        onToggleItem = { item, on -> cleaner.toggleItem(item, on) },
                        footer = if (cat == StorageCategory.OTHER_APP_CACHES) otherFooter else null,
                    )
                }
                if (st.usageAccess.not()) {
                    Text("Diğer uygulamaların önbellek boyutlarını görmek için Bellek sekmesinden kullanım erişimi verin.", style = textStyle(14.sp, FontWeight.Normal, p.tertiaryLabel), modifier = Modifier.padding(horizontal = 8.dp))
                }
            }
        }

        // Alt sabit eylem düğmesi.
        if (st.scanned && !st.scanning) {
            val bytes = StorageSelection.selectedBytes(st.selected, st.items)
            val count = StorageSelection.selectedItems(st.selected, st.items).size
            if (st.cleaning) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Siliniyor…", style = textStyle(17.sp, FontWeight.SemiBold, p.label))
                        LinearProgressIndicator({ st.cleanProgress }, Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)), color = p.blue, trackColor = p.fill)
                    }
                    PillButton("İptal", cleaner::cancel, modifier = Modifier.height(BigButton))
                }
            } else {
                PillButton(
                    if (count == 0) "Seçili öğe yok" else "Seçilenleri temizle · ${mb(bytes)}",
                    { confirmClean = true }, primary = true, enabled = count > 0,
                    modifier = Modifier.fillMaxWidth().height(BigButton),
                )
            }
        }
    }

    if (confirmClean) {
        val sel = StorageSelection.selectedItems(st.selected, st.items)
        AlertDialog(
            onDismissRequest = { confirmClean = false },
            title = { Text("Seçilenler silinsin mi?") },
            text = {
                Text(
                    "${sel.size} öğe, ${mb(sel.sumOf { it.sizeBytes })}. " +
                        sel.map { it.category }.distinct().joinToString(", ") { it.title } +
                        ". Silinen dosyalar geri alınamaz. Son 2 dakikada yazılmış dosyalara dokunulmaz.",
                )
            },
            confirmButton = { TextButton({ confirmClean = false; cleaner.cleanSelected() }) { Text("Sil", color = p.red) } },
            dismissButton = { TextButton({ confirmClean = false }) { Text("Vazgeç") } },
        )
    }
    if (confirmRecordings) {
        AlertDialog(
            onDismissRequest = { confirmRecordings = false },
            title = { Text("Eski kayıtlar seçilsin mi?") },
            text = { Text("30 günden eski Nöbetçi ve yol kaydı görüntüleri seçilecek. Olay günlüğü korunur. Önemli bir kaydınız varsa önce dışarı aktarın.") },
            confirmButton = { TextButton({ confirmRecordings = false; cleaner.toggleCategory(StorageCategory.RECORDINGS, true) }) { Text("Seç") } },
            dismissButton = { TextButton({ confirmRecordings = false }) { Text("Vazgeç") } },
        )
    }
}

@Composable
private fun FreeSpaceCard(free: Long, total: Long) {
    val p = LocalApplePalette.current
    val low = StorageHealth.isLow(free, total)
    val usedFrac = if (total > 0) (1f - free.toFloat() / total).coerceIn(0f, 1f) else 0f
    Card(p, tint = if (low) p.orange else null) {
        Text("DAHİLİ DEPOLAMA", style = eyebrow(14.sp, p.secondaryLabel))
        Text(if (total > 0) "${mb(free)} boş · %${(StorageHealth.freeRatio(free, total) * 100).toInt()}" else "—", style = displayNumber(30.sp, FontWeight.SemiBold, p.label))
        LinearProgressIndicator({ usedFrac }, Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)), color = if (low) p.orange else p.blue, trackColor = p.fill)
        Text("Toplam ${mb(total)}", style = textStyle(14.sp, FontWeight.Normal, p.tertiaryLabel))
    }
}

@Composable
private fun CategoryCard(
    cat: StorageCategory,
    items: List<StorageItem>,
    selected: Set<String>,
    expanded: Boolean,
    onExpand: () -> Unit,
    onToggleCategory: (Boolean) -> Unit,
    onToggleItem: (StorageItem, Boolean) -> Unit,
    footer: (@Composable () -> Unit)?,
) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val total = items.sumOf { it.sizeBytes }
    val selectable = items.any { it.selectable }
    val state = when (StorageSelection.categoryState(selected, items, cat)) {
        true -> ToggleableState.On
        false -> ToggleableState.Off
        null -> ToggleableState.Indeterminate
    }
    Column(Modifier.fillMaxWidth().appleMaterial(p, 26.dp).animateContentSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onExpand).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(TouchTarget), contentAlignment = Alignment.Center) {
                if (selectable) TriStateCheckbox(state, { onToggleCategory(state != ToggleableState.On) }, colors = checkColors(p))
            }
            Column(Modifier.weight(1f)) {
                Text(cat.title, style = textStyle(18.sp, FontWeight.SemiBold, p.label), maxLines = 2)
                Text(
                    "${mb(total)} · ${items.size} öğe" + when (cat) {
                        StorageCategory.LARGE_FILES, StorageCategory.DUPLICATES -> " · kendiliğinden seçilmez"
                        StorageCategory.RECORDINGS -> " · onay ister"
                        StorageCategory.OTHER_APP_CACHES -> " · yalnız bilgi"
                        else -> ""
                    },
                    style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel),
                )
            }
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = p.tertiaryLabel, modifier = Modifier.size(32.dp))
        }
        if (expanded) {
            if (items.isEmpty()) Text("Temizlenecek bir şey yok.", style = textStyle(15.sp, FontWeight.Normal, p.secondaryLabel), modifier = Modifier.padding(start = 72.dp, bottom = 8.dp))
            items.take(200).forEach { item ->
                val on = item.id in selected
                Row(
                    Modifier.fillMaxWidth().clickable {
                        val pkg = item.packageName
                        if (pkg != null) openAppInfo(ctx, pkg) else if (item.selectable) onToggleItem(item, !on)
                    },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                        if (item.selectable) TriStateCheckbox(if (on) ToggleableState.On else ToggleableState.Off, { onToggleItem(item, !on) }, colors = checkColors(p))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(item.name, style = textStyle(15.sp, FontWeight.Medium, if (item.selectable || item.packageName != null) p.label else p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = listOfNotNull(
                            item.note,
                            if (item.isDirectory && item.fileCount > 0) "${item.fileCount} dosya" else null,
                            if (item.modifiedMs > 0 && item.category != StorageCategory.APP_CACHE) date(item.modifiedMs) else null,
                            if (item.packageName != null) "Dokun: uygulama bilgisi" else null,
                        ).joinToString(" · ")
                        if (sub.isNotBlank()) Text(sub, style = textStyle(13.sp, FontWeight.Normal, p.tertiaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(mb(item.sizeBytes), style = textStyle(14.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 1, modifier = Modifier.padding(end = 8.dp))
                }
            }
            if (items.size > 200) Text("… ve ${items.size - 200} öğe daha", style = textStyle(13.sp, FontWeight.Normal, p.tertiaryLabel), modifier = Modifier.padding(start = 72.dp))
            footer?.invoke()
        }
    }
}

@Composable
private fun checkColors(p: ApplePalette) = CheckboxDefaults.colors(checkedColor = p.blue, uncheckedColor = p.tertiaryLabel, checkmarkColor = Color.White)

@Composable
private fun OtherCachesActions(message: String?, onTrim: () -> Unit) {
    val p = LocalApplePalette.current
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Önbellek, uygulamanın yeniden oluşturabildiği geçici veridir; silmek oturumları ve ayarları etkilemez.",
            style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel),
        )
        PillButton("Tüm uygulama önbelleklerini sistemle temizle", onTrim, modifier = Modifier.height(TouchTarget))
        message?.let { Text(it, style = textStyle(14.sp, FontWeight.Medium, p.label)) }
    }
}

@Composable
private fun StorageResultCard(r: StorageCleanResult) {
    val p = LocalApplePalette.current
    Card(p, tint = if (r.freedBytes > 0) p.green else null) {
        Text(if (r.cancelled) "İPTAL EDİLDİ" else "SONUÇ", style = eyebrow(14.sp, p.secondaryLabel))
        Text("${mb(r.freedBytes)} silindi", style = displayNumber(36.sp, FontWeight.SemiBold, p.label))
        Text(
            listOfNotNull(
                "${r.deletedFiles} dosya",
                if (r.failed > 0) "${r.failed} öğe silinemedi (izin yok ya da kullanımda)" else null,
                if (r.awaitingSystem > 0) "${r.awaitingSystem} dosya sistem onayı bekliyor" else null,
            ).joinToString(" · "),
            style = textStyle(15.sp, FontWeight.Normal, p.secondaryLabel),
        )
    }
}

// =====================================================================================================  PERFORMANS

@Composable
private fun PerformanceTab(settings: AppSettings, onOpenStorage: () -> Unit, modifier: Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val perf = remember { PerformanceManager.get(ctx) }
    val st by perf.state.collectAsState()
    LaunchedEffect(Unit) {
        perf.refresh(settings)
        perf.loadUnused()
    }

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // 3) Depolama durumu
        val low = StorageHealth.isLow(st.freeBytes, st.totalBytes)
        Card(p, tint = if (low) p.orange else null) {
            Text("DEPOLAMA", style = eyebrow(14.sp, p.secondaryLabel))
            Text(
                if (st.totalBytes > 0) "%${(StorageHealth.freeRatio(st.freeBytes, st.totalBytes) * 100).toInt()} boş · ${mb(st.freeBytes)}" else "—",
                style = displayNumber(30.sp, FontWeight.SemiBold, p.label),
            )
            if (low) {
                Text("Boş alan %15'in altında: sistem yavaşlayabilir, güncellemeler kurulamayabilir.", style = textStyle(15.sp, FontWeight.Medium, p.orange))
                PillButton("Depolama'yı temizle", onOpenStorage, primary = true, tint = p.orange, modifier = Modifier.height(TouchTarget))
            }
        }

        // 1) Animasyon ölçekleri
        Card(p) {
            Text("ANİMASYON HIZI", style = eyebrow(14.sp, p.secondaryLabel))
            Text(
                AnimationScales.KEYS.joinToString(" · ") { k -> "${AnimationScales.LABELS[k]?.substringBefore(' ')} ${AnimationScales.label(st.animScales[k] ?: 1f)}" },
                style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel),
            )
            val current = st.animScales.values.map { it ?: 1f }.distinct().singleOrNull()
            CupertinoSegmented(
                AnimationScales.OPTIONS.map { if (it == 0.5f) "0,5× (önerilen)" else AnimationScales.label(it) },
                AnimationScales.OPTIONS.indexOf(current).coerceAtLeast(-1),
                { i -> perf.setAnimationScale(AnimationScales.OPTIONS[i]) },
                large = true,
            )
            Text(
                if (st.privilegedShell == true) "ADB kabuğu bağlı: tek dokunuşla uygulanır, önceki değer saklanır."
                else "ADB kabuğu yok: Android bu ayarı uygulamaların değiştirmesine izin vermez. Seçince bilgisayardan çalıştıracağınız komutlar gösterilir (ya da Geliştirici seçeneklerinden elle).",
                style = textStyle(14.sp, FontWeight.Normal, p.tertiaryLabel),
            )
        }

        st.message?.let { msg ->
            Card(p) {
                Text(msg, style = textStyle(15.sp, FontWeight.Medium, p.label))
                st.copyableCommands?.let { cmds ->
                    Text(cmds, style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel).copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PillButton("Kopyala", { clipboard.setText(AnnotatedString(cmds)) }, primary = true, modifier = Modifier.height(TouchTarget))
                        PillButton("Kapat", perf::clearMessage, modifier = Modifier.height(TouchTarget))
                    }
                } ?: PillButton("Tamam", perf::clearMessage, modifier = Modifier.height(TouchTarget))
            }
        }

        // 4) Uygulama içi ağır özellikler
        Card(p) {
            Text("BU UYGULAMADAKİ AĞIR ÖZELLİKLER", style = eyebrow(14.sp, p.secondaryLabel))
            Text("Gösterge yansıtma kare hızı: ${st.projectionFps} fps" + if (st.projectionFps > 30) " (30 önerilir)" else "", style = textStyle(16.sp, FontWeight.SemiBold, p.label))
            val fpsOptions = listOf(24, 30, 45, 60)
            CupertinoSegmented(fpsOptions.map { "$it" }, fpsOptions.indexOf(st.projectionFps), { i -> perf.setProjectionFps(settings, fpsOptions[i]) }, large = true)
            ToggleRow(
                "Düz zemin (duvar kâğıdı yok)",
                "Duvar kâğıdı ve bulanık kopyası bellekte birkaç on MB tutar.",
                st.wallpaperId == WallpaperStore.NONE, perf::setPlainWallpaper,
            )
            ToggleRow(
                "AR'da 3D harita yerine kamera görünümü",
                "3D/Hibrit/Otomatik görünüm WebGL harita çizer. Kamera görünümü kamera + yapay zekâ kullanır; hangisinin daha hafif olduğu araca göre değişir. AR ekranı yeniden açılınca geçerli olur.",
                st.arMode == 0, perf::setArCameraOnly,
            )
            Text(
                "Yapay zekâ (AR şerit/araç algılama): kare hızı ısıya ve belleğe göre kendiliğinden düşürülür; AR ekranı kapalıyken model belleği bırakılır.",
                style = textStyle(14.sp, FontWeight.Normal, p.tertiaryLabel),
            )
        }

        // 5) Uygulanan değişiklikler
        Card(p) {
            Text("UYGULANAN DEĞİŞİKLİKLER", style = eyebrow(14.sp, p.secondaryLabel))
            if (st.ledger.isEmpty()) {
                Text("Henüz değişiklik yok.", style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel))
            } else {
                st.ledger.forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(r.label, style = textStyle(16.sp, FontWeight.SemiBold, p.label))
                            Text("${pretty(r.previous)} → ${pretty(r.applied)} · ${time(r.atMs)}", style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel))
                        }
                        PillButton("Geri al", { perf.revert(r.id, settings) }, modifier = Modifier.height(TouchTarget))
                    }
                }
                PillButton("Tümünü geri al", { perf.revertAll(settings) }, primary = true, tint = p.orange, modifier = Modifier.fillMaxWidth().height(BigButton))
            }
        }

        // 2) Kullanılmayan uygulamalar
        Card(p) {
            Text("KULLANILMAYAN UYGULAMALAR (30+ GÜN)", style = eyebrow(14.sp, p.secondaryLabel))
            when {
                !st.usageAccess -> {
                    Text(
                        "DiLink başlatıcısından açtığınız uygulamaları görebilmek için kullanım erişimi gerekir; yoksa yanlışlıkla \"kullanılmıyor\" denebilirdi, o yüzden liste boş bırakılır.",
                        style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel),
                    )
                    PillButton("Kullanım erişimi ver", { UsageAccess.openSettings(ctx) }, primary = true, modifier = Modifier.height(TouchTarget))
                }
                st.unusedLoading -> Text("Hesaplanıyor…", style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel))
                st.unused.isEmpty() -> Text("30 gündür açılmamış kullanıcı uygulaması yok.", style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel))
                else -> st.unused.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(a.label, style = textStyle(16.sp, FontWeight.SemiBold, p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(
                                    a.sizeBytes?.let { mb(it) },
                                    a.lastUsedMs?.let { "son: ${date(it)}" } ?: "kullanım kaydı yok",
                                ).joinToString(" · "),
                                style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel),
                            )
                        }
                        PillButton("Bilgi", { openAppInfo(ctx, a.packageName) }, modifier = Modifier.height(TouchTarget))
                        PillButton("Kaldır", { requestUninstall(ctx, a.packageName) }, tint = p.red, modifier = Modifier.height(TouchTarget))
                    }
                }
            }
            if (st.usageAccess) PillButton("Listeyi yenile", perf::loadUnused, modifier = Modifier.height(TouchTarget))
            Text("Kaldırma her zaman Android'in kendi onay penceresiyle yapılır.", style = textStyle(13.sp, FontWeight.Normal, p.tertiaryLabel))
        }

        Text(
            "Bu ayarlar aracı bozmaz ve geri alınabilir. Sistem/BYD uygulamaları devre dışı bırakılmaz, arka plan işlem sınırı değiştirilmez, root kullanılmaz.",
            style = textStyle(14.sp, FontWeight.Normal, p.tertiaryLabel),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

// =====================================================================================================  ortak

@Composable
private fun Card(p: ApplePalette, tint: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().appleMaterial(p, 30.dp, tint).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
    )
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalApplePalette.current
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = textStyle(17.sp, FontWeight.SemiBold, p.label))
            Text(subtitle, style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel))
        }
        Box(Modifier.width(72.dp).height(TouchTarget), contentAlignment = Alignment.Center) { CupertinoSwitch(checked, onChange) }
    }
}

private fun time(ms: Long): String = SimpleDateFormat("HH:mm", Locale("tr")).format(Date(ms))
private fun date(ms: Long): String = SimpleDateFormat("d MMM yyyy", Locale("tr")).format(Date(ms))

private fun pretty(v: String): String = when (v) {
    WallpaperStore.NONE -> "düz"
    else -> v.replace('.', ',')
}
