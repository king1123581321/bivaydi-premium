package com.bivaydi.premium.feature.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.VehicleState

/** Apple tarzı bölümlü seçici (segmented control). */
@Composable
fun Segmented(p: ApplePalette, options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(p.fill).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Text(
                label,
                style = textStyle(15.sp, FontWeight.SemiBold, if (on) p.label else p.secondaryLabel),
                modifier = Modifier.clip(RoundedCornerShape(10.dp))
                    .background(if (on) (if (p.dark) Color(0xFF636366) else Color.White) else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            )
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
) {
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
            design, p, state, nav, paintArgb, centerMap, mapSlot,
            Modifier.fillMaxWidth().aspectRatio(1920f / 720f).clip(RoundedCornerShape(28.dp)).border(1.dp, p.separator, RoundedCornerShape(28.dp)),
        )
        Text("GÖSTERGE TASARIMI", style = eyebrow(13.sp, p.secondaryLabel))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ClusterDesign.entries.forEach { d ->
                val on = d == design
                Column(
                    Modifier.widthIn(min = 220.dp).appleMaterial(p, 22.dp, if (on) p.blue else null)
                        .clickable { onDesign(d) }.padding(16.dp),
                ) {
                    Text(d.title, style = textStyle(18.sp, FontWeight.SemiBold, p.label))
                    Text(d.subtitle, style = textStyle(13.sp, FontWeight.Medium, p.secondaryLabel), modifier = Modifier.widthIn(max = 240.dp))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Görünüm", style = textStyle(17.sp, FontWeight.SemiBold, p.label))
            Segmented(p, listOf("Otomatik", "Gece", "Gündüz"), appearance, onAppearance)
        }
        if (design == ClusterDesign.RINGS) {
            ToggleRow(p, "Ortada araç yerine harita", centerMap, onCenterMap)
        }
        ToggleRow(p, "CarPlay (DiPlay) bağlanınca göstergeyi ona bırak", yieldToCarPlay, onYieldToCarPlay)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionButton(p, "Göstergeye yansıt", p.blue, onMirror)
            ActionButton(p, "Göstergeyi CarPlay'e bırak", null, onHandToCarPlay)
        }
        Text(
            "CarPlay haritasını göstergeye DiPlay taşır; bu uygulama o sırada göstergeyi boş bırakır. " +
                "Tam Ekran Harita tasarımında hız ve menzil her zaman köşelerde görünür.",
            style = textStyle(13.sp, FontWeight.Medium, p.tertiaryLabel),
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
    Text(
        label,
        style = textStyle(16.sp, FontWeight.SemiBold, if (tint != null) Color.White else p.label),
        modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(tint ?: p.fill).clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 14.dp),
    )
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
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints {
            Column(
                Modifier.widthIn(max = 720.dp).clip(RoundedCornerShape(32.dp))
                    .background(if (p.dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7))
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

