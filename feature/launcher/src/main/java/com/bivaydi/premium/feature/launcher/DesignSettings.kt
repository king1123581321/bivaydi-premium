package com.bivaydi.premium.feature.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.ButtonRole
import com.bivaydi.premium.core.ui.ButtonStyle
import com.bivaydi.premium.core.ui.ContinuousRoundedShape
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.LocalButtonStyle
import com.bivaydi.premium.core.ui.MonoCorner
import com.bivaydi.premium.core.ui.rememberButtonTokens
import com.bivaydi.premium.core.ui.styledButton
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.VehicleState

/** Apple tarzı bölümlü seçici (segmented control); seçili kapsül etkin tuş stiliyle çizilir. */
@Composable
fun Segmented(p: ApplePalette, options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalApplePalette provides p) {
        val on = rememberButtonTokens(ButtonRole.Selected)
        val track = if (LocalButtonStyle.current == ButtonStyle.PRO_MONO) MonoCorner else 14.dp
        Row(
            modifier.clip(ContinuousRoundedShape(track)).background(p.fill).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            options.forEachIndexed { i, label ->
                val sel = i == selected
                Text(
                    label,
                    style = textStyle(15.sp, FontWeight.SemiBold, if (sel) on.content else p.secondaryLabel),
                    maxLines = 1,
                    modifier = Modifier
                        .styledButton(if (sel) ButtonRole.Selected else ButtonRole.Ghost, ContinuousRoundedShape(10.dp), { onSelect(i) })
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                )
            }
        }
    }
}

/** Kadran sekmesi: tasarım önizlemesi + seçiciler + göstergeye yansıtma / CarPlay devri. */
@Composable
fun ClusterDialScreen(
    p: ApplePalette,
    state: VehicleState,
    nav: NavSummary,
    paintArgb: Int,
    design: ClusterDesign,
    appearance: Int,
    centerMap: Boolean,
    yieldToCarPlay: Boolean,
    mapSlot: MapSlot,
    onDesign: (ClusterDesign) -> Unit,
    onAppearance: (Int) -> Unit,
    onCenterMap: (Boolean) -> Unit,
    onYieldToCarPlay: (Boolean) -> Unit,
    onMirror: () -> Unit,
    onHandToCarPlay: () -> Unit,
    modifier: Modifier = Modifier,
    /** (bağlı mı, açıklama): aracın gerçek göstergesine bağlantı durumu. */
    clusterStatus: Pair<Boolean, String>? = null,
    /** Aracın göstergesinde seçili tasarım mı (true) yoksa yalnız harita mı (false) çizilir. */
    showDesignOnCar: Boolean = false,
    onShowDesignOnCar: (Boolean) -> Unit = {},
    /** "Kadran temayı izlesin" (null → satır gösterilmez). */
    followWallpaper: Boolean = true,
    onFollowWallpaper: ((Boolean) -> Unit)? = null,
    /** Önizlemelerin paleti: göstergeye giden temalı palet (ClusterTheme.palette); null → [p]. */
    clusterPalette: ApplePalette? = null,
    /** "Göstergeye test görüntüsü gönder": sonucu metin olarak döner (null → düğme gösterilmez). */
    onTestPattern: (() -> String)? = null,
) {
    var testStatus by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    // Önizleme göstergede görüneceği gibi: "Kadran temayı izlesin" açıkken temanın renkleriyle.
    val cp = clusterPalette ?: p
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        clusterStatus?.let { (ok, text) ->
            Row(
                Modifier.fillMaxWidth().appleMaterial(p, 22.dp).padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                com.bivaydi.premium.core.ui.StatusDot(if (ok) p.green else p.orange, 12.dp)
                Text(text, style = textStyle(16.sp, FontWeight.Medium, p.label))
            }
        }
        // Önizleme (gerçek 1920×720 oranı)
        ClusterDesignView(
            design, cp, state, nav, paintArgb, centerMap, mapSlot,
            Modifier.fillMaxWidth().aspectRatio(1920f / 720f).clip(RoundedCornerShape(28.dp)).border(1.dp, p.separator, RoundedCornerShape(28.dp)),
        )
        Text("GÖSTERGE TASARIMI · ${ClusterDesign.entries.size}", style = eyebrow(14.sp, p.secondaryLabel))
        // Tema seçici çubuk: canlı mini önizlemeler (harita yerine düz zemin; canlı harita yalnız büyük önizlemede).
        ThemePickerBar(
            p = p, items = ClusterDesign.entries, selected = design,
            title = { it.title }, subtitle = { it.subtitle }, onSelect = onDesign,
            previewAspect = 1920f / 720f,
        ) { d, m -> ClusterDesignView(d, cp, state, nav, paintArgb, centerMap, PreviewMapSlot, m) }
        // Kadran Atölyesi: JSON tasarım dili, yapay zekâ istem kiti, hazır galeri (studio/).
        var studioOpen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ActionButton(p, "Kadran Atölyesi", p.indigo) { studioOpen = true }
            Text(
                "Kendi kadranını tarif et ya da JSON yapıştır; 30+ hazır tasarım, örnek sürüşle önizleme",
                style = textStyle(14.sp, FontWeight.Medium, p.secondaryLabel), modifier = Modifier.weight(1f),
            )
        }
        if (studioOpen) {
            com.bivaydi.premium.feature.launcher.studio.KadranStudioDialog(
                p, state, nav, paintArgb, centerMap, design, onUse = onDesign, onDismiss = { studioOpen = false },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Görünüm", style = textStyle(17.sp, FontWeight.SemiBold, p.label))
            Segmented(p, listOf("Otomatik", "Gece", "Gündüz"), appearance, onAppearance)
        }
        if (design == ClusterDesign.RINGS) {
            ToggleRow(p, "Ortada araç yerine harita", centerMap, onCenterMap)
        }
        ToggleRow(p, "Aracın göstergesinde seçili tasarımı göster (kapalı: yalnız harita)", showDesignOnCar, onShowDesignOnCar)
        if (onFollowWallpaper != null) {
            ToggleRow(p, "Kadran temayı izlesin", followWallpaper, onFollowWallpaper)
            // Tema kategorisine uygun kadran önerisi (yalnız öneri; "Uygula" ile seçilir).
            ClusterSuggestionRow(p, com.bivaydi.premium.core.ui.rememberWallpaper(p), design, followWallpaper, onDesign)
        }
        ToggleRow(p, "CarPlay (DiPlay) bağlanınca göstergeyi ona bırak", yieldToCarPlay, onYieldToCarPlay)
        // Gösterge harita penceresi: araçla dönen harita (varsayılan) ya da kuzey yukarı. Yalnız görünüm.
        val navCtx = androidx.compose.ui.platform.LocalContext.current
        androidx.compose.runtime.remember { ClusterNavPrefs.ensure(navCtx) }
        val headingUp by ClusterNavPrefs.headingUp.collectAsState()
        ToggleRow(p, "Gösterge haritası araçla dönsün (kapalı: kuzey yukarı)", headingUp) { ClusterNavPrefs.setHeadingUp(navCtx, it) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionButton(p, "Göstergeye yansıt", p.blue, onMirror)
            ActionButton(p, "Göstergeyi CarPlay'e bırak", null, onHandToCarPlay)
        }
        if (onTestPattern != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ActionButton(p, "Göstergeye test görüntüsü gönder", p.orange) { testStatus = onTestPattern() }
                Text(
                    testStatus ?: "10 sn parlak desen: göstergede görünüyorsa projeksiyon ulaşıyor",
                    style = textStyle(14.sp, FontWeight.Medium, p.secondaryLabel),
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            "CarPlay haritasını göstergeye DiPlay taşır; bu uygulama o sırada göstergeyi boş bırakır. " +
                "Tam Ekran Harita tasarımında hız ve menzil her zaman köşelerde görünür. " +
                "Seal U EV'de devir yoktur: spor tasarımlarda bar ve yaylar batarya gücünü (±150 kW) gösterir; " +
                "araç verisi doğrulanmamışsa (DEMO) vites, güç, batarya ve menzil \"—\" görünür.",
            style = textStyle(14.sp, FontWeight.Medium, p.tertiaryLabel),
        )
    }
}

@Composable
fun ToggleRow(p: ApplePalette, label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().appleMaterial(p, 18.dp).clickable { onChange(!value) }.padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = textStyle(16.sp, FontWeight.Medium, p.label), modifier = Modifier.weight(1f))
        Switch(
            checked = value, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = p.green, checkedThumbColor = Color.White, uncheckedTrackColor = p.fill),
        )
    }
}

@Composable
fun ActionButton(p: ApplePalette, label: String, tint: Color?, onClick: () -> Unit) {
    CompositionLocalProvider(LocalApplePalette provides p) {
        val role = if (tint != null) ButtonRole.Primary else ButtonRole.Secondary
        val t = rememberButtonTokens(role, tint)
        Text(
            label,
            style = textStyle(16.sp, FontWeight.SemiBold, t.content),
            maxLines = 1,
            modifier = Modifier.styledButton(role, ContinuousRoundedShape(16.dp), onClick, tint = tint)
                .padding(horizontal = 22.dp, vertical = 14.dp),
        )
    }
}

private val PAINTS = listOf(
    0xFFF2F3F5.toInt() to "Beyaz",
    0xFF1C1F24.toInt() to "Siyah",
    0xFF8E949C.toInt() to "Gri",
    0xFF2F4A6B.toInt() to "Mavi",
    0xFF6E7B5E.toInt() to "Yeşil",
)

/** Ana ekran düzen editörü: Park / Sürüş / Şarj için düzen, renk, görünüm. */
@Composable
fun LayoutEditorDialog(
    p: ApplePalette,
    layouts: List<Int>,
    appearance: Int,
    paintArgb: Int,
    onLayout: (mode: Int, style: Int) -> Unit,
    onAppearance: (Int) -> Unit,
    onPaint: (Int) -> Unit,
    onDismiss: () -> Unit,
    /** Klasik dock'un yeri (DockPosition.index: 0 Sol, 1 Alt, 2 Üst, 3 Sağ). [onDockPosition] null ise satır gösterilmez. */
    dockPosition: Int = 0,
    onDockPosition: ((Int) -> Unit)? = null,
    /** Seçili kadran + seçici: tema seçilince "Önerilen kadran: X — Uygula" (null → öneri gösterilmez). */
    clusterDesign: ClusterDesign? = null,
    clusterFollowTheme: Boolean = true,
    onClusterDesign: ((ClusterDesign) -> Unit)? = null,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints {
            Column(
                // Duvar kâğıdı seçicisiyle 720dp'lik yatay ekrana sığmayabilir: diyalog içinde kaydırılır.
                Modifier.widthIn(max = 720.dp).heightIn(max = maxHeight - 32.dp).clip(RoundedCornerShape(32.dp))
                    .background(if (p.dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7))
                    .verticalScroll(rememberScrollState())
                    .padding(26.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Ana ekranı düzenle", style = textStyle(24.sp, FontWeight.SemiBold, p.label))
                Text(
                    "Düzen, aracın durumuna göre kendiliğinden değişir.",
                    style = textStyle(14.sp, FontWeight.Medium, p.secondaryLabel),
                )
                DriveMode.entries.forEachIndexed { i, mode ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(mode.title, style = textStyle(17.sp, FontWeight.SemiBold, p.label), modifier = Modifier.widthIn(min = 80.dp))
                        Segmented(p, LauncherStyle.entries.map { it.title }, layouts.getOrElse(i) { 0 }, { onLayout(i, it) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Görünüm", style = textStyle(17.sp, FontWeight.SemiBold, p.label), modifier = Modifier.widthIn(min = 80.dp))
                    Segmented(p, listOf("Otomatik", "Gece", "Gündüz"), appearance, onAppearance)
                }
                com.bivaydi.premium.core.ui.WallpaperPicker(p, Modifier.fillMaxWidth()) { shown ->
                    if (clusterDesign != null && onClusterDesign != null) {
                        ClusterSuggestionRow(p, shown, clusterDesign, clusterFollowTheme, onClusterDesign)
                    }
                }
                // Tuş stili: 8 özgün stil; seçim tüm kontrol tuşlarına anında yansır (bu diyalog dahil).
                com.bivaydi.premium.core.ui.ButtonStylePicker(p, Modifier.fillMaxWidth())
                MediaSlotRow(p)
                LibraryDesignRow(p)
                if (onDockPosition != null) DockPositionRow(p, dockPosition, onDockPosition)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Araç rengi", style = textStyle(17.sp, FontWeight.SemiBold, p.label), modifier = Modifier.widthIn(min = 80.dp))
                    PAINTS.forEach { (argb, _) ->
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(Color(argb))
                                .border(if (argb == paintArgb) 3.dp else 1.dp, if (argb == paintArgb) p.blue else p.separator, CircleShape)
                                .clickable { onPaint(argb) },
                        )
                    }
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    ActionButton(p, "Bitti", p.blue, onDismiss)
                }
            }
        }
    }
}


/** "Medya alanı": ana ekrandaki müzik kartının yerine telefon yansıtma kısayolları (CarPlay / Android Auto / DiPlay). */
@Composable
private fun MediaSlotRow(p: ApplePalette) {
    val store = rememberHomeSlotStore()
    val content by store.content.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Medya alanı", style = textStyle(17.sp, FontWeight.SemiBold, p.label), modifier = Modifier.widthIn(min = 80.dp))
            Segmented(
                p, listOf("Müzik", "Telefon", "CarPlay", "Android Auto", "DiPlay"),
                HomeSlotContent.entries.indexOf(content), { store.set(HomeSlotContent.entries[it]) },
            )
        }
        Text(
            "Ana ekrandaki medya kartının yeri. Telefon: üç kısayol birden. Ana ekranda alana basılı tutarak da değiştirebilirsiniz.",
            style = textStyle(14.sp, FontWeight.Medium, p.secondaryLabel),
        )
    }
}

/** "Uygulama Arşivi" tasarımı (5 seçenek; arşiv başlığındaki "⋯" ile aynı ayar). */
@Composable
private fun LibraryDesignRow(p: ApplePalette) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val store = androidx.compose.runtime.remember { com.bivaydi.premium.feature.launcher.applibrary.LaunchStatsStore.get(ctx) }
    val design by store.design.collectAsState()
    val all = com.bivaydi.premium.feature.launcher.applibrary.LibraryDesign.entries
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Uygulama Arşivi", style = textStyle(17.sp, FontWeight.SemiBold, p.label))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Segmented(p, all.map { it.title }, all.indexOf(design), { store.setDesign(all[it]) })
        }
        Text(design.subtitle + ". Arşivin başlığındaki ⋯ düğmesinden de değiştirilebilir.", style = textStyle(14.sp, FontWeight.Medium, p.secondaryLabel))
    }
}

/** "Dock konumu": Sol / Sağ / Üst / Alt + yayla kayan küçük canlı önizleme (seçilen kenar mavi = etkileşim). */
@Composable
private fun DockPositionRow(p: ApplePalette, position: Int, onChange: (Int) -> Unit) {
    val order = com.bivaydi.premium.core.ui.DockPosition.PickerOrder
    val current = com.bivaydi.premium.core.ui.DockPosition.fromIndex(position)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Dock konumu", style = textStyle(17.sp, FontWeight.SemiBold, p.label), modifier = Modifier.widthIn(min = 80.dp))
            androidx.compose.runtime.CompositionLocalProvider(com.bivaydi.premium.core.ui.LocalApplePalette provides p) {
                com.bivaydi.premium.core.ui.CupertinoSegmented(
                    options = order.map { it.title }, selected = order.indexOf(current).coerceAtLeast(0),
                    onSelect = { i -> onChange(order[i].index) }, large = true,
                )
            }
            DockPositionPreview(p, current)
        }
        Text(
            "Dikey ekranda Sol ve Sağ alta düşer; Üst korunur. Kokpit kendi alt çubuğunu kullanır. " +
                "\"Uygulamaların üstünde\" mini dock'u da bu kenarda durur.",
            style = textStyle(14.sp, FontWeight.Medium, p.secondaryLabel),
        )
    }
}

/** 16:9 mini ekran: içerik alanı + dock. Kenarlar arası geçiş uygulamadaki gibi yayla kayar. */
@Composable
private fun DockPositionPreview(p: ApplePalette, position: com.bivaydi.premium.core.ui.DockPosition) {
    val spring = com.bivaydi.premium.core.ui.appleSpring<Float>()
    val l = androidx.compose.animation.core.animateFloatAsState(if (position == com.bivaydi.premium.core.ui.DockPosition.Left) 1f else 0f, spring, label = "pvL")
    val r = androidx.compose.animation.core.animateFloatAsState(if (position == com.bivaydi.premium.core.ui.DockPosition.Right) 1f else 0f, spring, label = "pvR")
    val t = androidx.compose.animation.core.animateFloatAsState(if (position == com.bivaydi.premium.core.ui.DockPosition.Top) 1f else 0f, spring, label = "pvT")
    val b = androidx.compose.animation.core.animateFloatAsState(if (position == com.bivaydi.premium.core.ui.DockPosition.Bottom) 1f else 0f, spring, label = "pvB")
    val shape = RoundedCornerShape(12.dp)
    androidx.compose.foundation.Canvas(
        Modifier.size(width = 112.dp, height = 63.dp).clip(shape).background(p.fill).border(1.dp, p.separator, shape),
    ) {
        val fl = l.value.coerceIn(0f, 1f); val fr = r.value.coerceIn(0f, 1f)
        val ft = t.value.coerceIn(0f, 1f); val fb = b.value.coerceIn(0f, 1f)
        val pad = 5.dp.toPx()
        val side = 12.dp.toPx()
        val bar = 10.dp.toPx()
        val cr = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx())
        // İçerik alanı: dock'un bıraktığı yeri doldurur (uygulamadaki içerik payıyla aynı mantık).
        val left = pad + (side + pad) * fl
        val right = size.width - pad - (side + pad) * fr
        val top = pad + (bar + pad) * ft
        val bottom = size.height - pad - (bar + pad) * fb
        drawRoundRect(
            p.secondaryLabel.copy(alpha = 0.30f),
            topLeft = androidx.compose.ui.geometry.Offset(left, top),
            size = androidx.compose.ui.geometry.Size(right - left, bottom - top),
            cornerRadius = cr,
        )
        val dock = p.blue
        if (fl > 0f) drawRoundRect(
            dock.copy(alpha = fl), topLeft = androidx.compose.ui.geometry.Offset(pad - (side + pad) * (1f - fl), pad),
            size = androidx.compose.ui.geometry.Size(side, size.height - pad * 2), cornerRadius = cr,
        )
        if (fr > 0f) drawRoundRect(
            dock.copy(alpha = fr), topLeft = androidx.compose.ui.geometry.Offset(size.width - pad - side + (side + pad) * (1f - fr), pad),
            size = androidx.compose.ui.geometry.Size(side, size.height - pad * 2), cornerRadius = cr,
        )
        if (ft > 0f) drawRoundRect(
            dock.copy(alpha = ft), topLeft = androidx.compose.ui.geometry.Offset(pad, pad - (bar + pad) * (1f - ft)),
            size = androidx.compose.ui.geometry.Size(size.width - pad * 2, bar), cornerRadius = cr,
        )
        if (fb > 0f) drawRoundRect(
            dock.copy(alpha = fb), topLeft = androidx.compose.ui.geometry.Offset(pad, size.height - pad - bar + (bar + pad) * (1f - fb)),
            size = androidx.compose.ui.geometry.Size(size.width - pad * 2, bar), cornerRadius = cr,
        )
    }
}
