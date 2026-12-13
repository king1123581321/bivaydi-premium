package com.bivaydi.premium.feature.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.VehicleState

/** Navigasyon özetini launcher/göstergeye taşır (navigation modülüne bağımlılık olmadan). */
data class NavSummary(
    val instruction: HudInstruction? = null,
    val remainingKm: Double? = null,
    val remainingMin: Int? = null,
    val eta: String? = null,
    val speedLimit: Int? = null,
    /** Önümüzdeki hız kamerasına kalan metre (OSM), yoksa null. */
    val cameraAheadM: Int? = null,
    /** Yönlendirmenin kaynağı: null = kendi rotamız, "CarPlay" = CarPlay bildirimi (ikincil kaynak; UI etiketler). */
    val source: String? = null,
    /** Kaynağın okunur talimatı (manevra/mesafe tam ayrıştırılamadığında gösterilir); yoksa null. */
    val sourceText: String? = null,
    /** "Ardından": sıradaki dönüşten sonraki dönüş; mesafe ilk dönüşten itibaren (OSRM adım uzunluğu). Yoksa null. */
    val then: HudInstruction? = null,
) {
    val fromCarPlay: Boolean get() = source == SOURCE_CARPLAY

    companion object {
        const val SOURCE_CARPLAY = "CarPlay"
    }
}

/**
 * Gösterge tasarımları. Sıra (ordinal) AppSettings'te saklanır: yeni tasarımlar yalnız SONA eklenir.
 * [cockpit] = docs/design/cluster-hud-7x7-spec.md tasarımları (#0F1115 sabit koyu zemin, harita yok).
 */
enum class ClusterDesign(val title: String, val subtitle: String, val cockpit: Boolean = false) {
    RINGS("Halkalar", "Hız ve güç halkaları, ortada araç ya da harita"),
    HORIZON("Ufuk Çizgisi", "Panel içinde harita, dev hız"),
    FOCUS("Odak", "Sade: dönüş, hız, aktivite halkaları"),
    FULL_MAP("Tam Ekran Harita", "Harita tüm göstergede; hız ve menzil her zaman görünür"),
    PRECISION_MINIMAL("Precision Minimal", "Dev hız, ince 270° yay; altta vites ve menzil", true),
    DUAL_CHRONO("Dual Chrono", "Sol hız, sağ güç (kW) kadranı; ortada vites ve dönüş", true),
    PERFORMANCE_GT("Performance GT", "Üstte güç LED barı, kalın hız ve vites", true),
    EV_FLOW("EV Flow", "Güç/rejen ve batarya yayları, ortada hız", true),
    NAV_CENTRIC("Nav-Centric", "Ortada geniş dönüş kartı, yanlarda hız ve batarya", true),
    RETRO_DIGITAL("Retro Digital", "80'ler neon, segmentli güç blokları", true),
    OVERLAND("Overland", "Hız, GPS pusulası ve rakım", true),
    /** Kadran Atölyesi'nde seçilen JSON tasarımı (studio/KadranStudio.active). */
    WORKSHOP("Kadran Atölyesi", "Atölyede seçtiğiniz ya da yazdığınız JSON tasarım"),
}

/**
 * Ana ekran düzenleri. Sıra (ordinal) AppSettings'te saklanır: yeni düzenler yalnız SONA eklenir.
 * [COCKPIT] = Tesla tarzı kokpit (cockpit/CockpitHome.kt); yalnız yatayda, dock'u kendisindedir (tam ekran).
 */
/** [WIDGETS] = sürüklenip boyutlandırılan widget ızgarası (widgets/WidgetHome.kt); ayarları AppSettings `widget_layout`. */
enum class LauncherStyle(val title: String) { STUDIO("Stüdyo"), SPLIT("Bölünmüş"), GRID("Izgara"), COCKPIT("Kokpit"), WIDGETS("Widget") }

enum class DriveMode(val title: String) { PARK("Park"), DRIVE("Sürüş"), CHARGE("Şarj") }

/** Şarj olurken: P konumu + araca giren güç (yalnızca doğrulanmış veri). */
fun VehicleState.isCharging(): Boolean =
    !isDemo && snapshot.gear == Gear.P && (snapshot.powerKw ?: 0f) < -0.5f

/** Park / sürüş / şarj ayrımı: hız GPS'ten (gerçek), vites/güç yalnızca doğrulanmış kaynaktan. */
fun resolveDriveMode(state: VehicleState): DriveMode = when {
    state.isCharging() -> DriveMode.CHARGE
    state.displaySpeedKmh > 6f -> DriveMode.DRIVE
    !state.isDemo && state.snapshot.gear in setOf(Gear.D, Gear.R) -> DriveMode.DRIVE
    else -> DriveMode.PARK
}

/** Güç yalnızca doğrulanmış kaynaktan gösterilir. */
fun VehicleState.trustedPowerKw(): Float? = snapshot.powerKw?.takeIf { !isDemo }

/**
 * Tasarım ölçeği: tasarımlar sabit bir çizim alanında (ör. 1920×720) piksel ölçüleriyle yazılır,
 * bu kapsam onları ekrana orantılı sığdırır. Böylece gösterge ve önizleme birebir aynı görünür.
 */
// Not: BoxScope'u miras almaz; Compose'un @LayoutScopeMarker'ı iç içe Row/Column içinde
// dış alıcıya erişimi engelleyeceği için kutu hizalaması [align] ile ayrıca sağlanır.
class DesignScope(
    val k: Float,
    private val fontScale: Float,
    private val box: BoxScope,
    /** Yazı alt sınırı (sp); 0 = yalnız orantılı ölçek. Ana ekranda 14sp (spec: etiketler ≥14sp). */
    private val minTextSp: Float = 0f,
) {
    /** Çizim alanı kutusunda hizalama. */
    fun Modifier.align(alignment: Alignment): Modifier = with(box) { this@align.align(alignment) }

    val Number.u: Dp get() = (toFloat() * k).dp
    /** Orantılı yazı boyutu; [minTextSp] verilmişse küçük etiketler bu sınırın altına inmez. */
    val Number.su: TextUnit get() = maxOf(toFloat() * k / fontScale, minTextSp).sp

    /** Çizim alanında mutlak konum + boyut. */
    fun Modifier.at(x: Number, y: Number, w: Number, h: Number): Modifier =
        this.offset(x.u, y.u).size(w.u, h.u)
}

@Composable
fun DesignCanvas(
    designW: Float,
    designH: Float,
    modifier: Modifier = Modifier,
    minTextSp: Float = 0f,
    content: @Composable DesignScope.() -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val k = minOf(maxWidth.value / designW, maxHeight.value / designH)
        Box(Modifier.size((designW * k).dp, (designH * k).dp)) {
            DesignScope(k, fontScale, this, minTextSp).content()
        }
    }
}
