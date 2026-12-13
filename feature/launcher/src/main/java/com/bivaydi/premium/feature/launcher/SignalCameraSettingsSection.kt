package com.bivaydi.premium.feature.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.camera.BlindSpotSide
import com.bivaydi.premium.core.vehicle.camera.CameraMappingWizard
import com.bivaydi.premium.core.vehicle.camera.CameraRepository
import com.bivaydi.premium.core.vehicle.camera.CameraRole
import com.bivaydi.premium.core.vehicle.camera.CameraRotationStore
import com.bivaydi.premium.core.vehicle.camera.PreviewState
import com.bivaydi.premium.core.vehicle.camera.SignalCameraConfig
import com.bivaydi.premium.core.vehicle.camera.SignalCameraPlacement
import com.bivaydi.premium.core.vehicle.camera.SignalCameraShape
import com.bivaydi.premium.core.vehicle.camera.SignalCameraSize
import com.bivaydi.premium.core.vehicle.camera.SignalCameraTarget
import com.bivaydi.premium.core.vehicle.camera.SignalSourceStatus
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import com.bivaydi.premium.core.vehicle.settings.SignalCameraSettings

/**
 * "Sinyal kamerası" ayar bölümü. DiLink'te Camera2 kimliği → fiziksel kamera eşlemesi DOĞRULANMADI; bu yüzden
 * kullanıcı sihirbazda her kamerayı canlı önizleyip "sol"/"sağ" atar. Hiçbir kimlik tahminle atanmaz.
 */
@Composable
fun SignalCameraSettingsSection(settings: AppSettings, cameras: CameraRepository, state: VehicleState) {
    val p = LocalApplePalette.current
    val context = LocalContext.current
    val sig = remember { SignalCameraSettings.get(context.applicationContext) }
    val enabled by sig.enabled.collectAsState()
    val target by sig.target.collectAsState()
    val placement by sig.placement.collectAsState()
    val shape by sig.shape.collectAsState()
    val size by sig.size.collectAsState()
    val closeDelay by sig.closeDelayMs.collectAsState()
    val maxSpeed by sig.maxSpeedKmh.collectAsState()
    val hideR by sig.hideInReverse.collectAsState()
    val radar by sig.radarAlerts.collectAsState()
    val mapped by sig.mappedByUser.collectAsState()
    val leftId by settings.blindSpotLeftCameraId.collectAsState()
    val rightId by settings.blindSpotRightCameraId.collectAsState()
    val diag by SignalCameraHub.diag.collectAsState()
    val source = SignalSourceStatus.of(state)
    var wizardOpen by remember { mutableStateOf(false) }

    GroupedSection(
        header = "Sinyal kamerası",
        footer = "Sinyal verilen tarafın kamerası göstergede ya da orta ekranda açılır; çerçeve sinyalle birlikte yeşil " +
            "yanıp söner, aracın kör nokta radarı uyarırsa turuncu olur. Ritim sinyal başlangıcından üretilir, lambayla eş " +
            "zamanlı değildir. Güvenlik önizlemesidir: kayıt yok. Sinyal yalnız okunur, araca komut gönderilmez. " +
            "Açıkken yukarıdaki köşe penceresinin yerini alır.",
    ) {
        GroupedRow("Sinyal kamerası", subtitle = "Sinyalde o tarafın kamerasını göster",
            icon = Icons.Rounded.Videocam, iconTint = p.green,
            trailing = { CupertinoSwitch(enabled, sig::setEnabled) })
        GroupedRow("Sinyal kaynağı", icon = Icons.Rounded.SettingsInputAntenna, iconTint = if (source.available) p.green else p.gray,
            subtitle = if (source.available) "Sinyal araçtan okunuyor"
            else "Okunamıyor: CarPropertyManager sinyal vermiyor, OverDrive/ADB köprüsü de sağlamıyor. Pencere yalnız radar uyarısında açılır.",
            value = source.label)
        GroupedRow(
            "Kamera eşleme",
            subtitle = when {
                leftId.isBlank() && rightId.isBlank() -> "Eşlenmedi · sihirbazla her kamerayı önizleyip taraf seçin"
                mapped -> "Sizin eşlemeniz (araçta doğrulayın)"
                else -> "Elle seçildi"
            },
            value = "Sol ${leftId.ifBlank { "—" }} · Sağ ${rightId.ifBlank { "—" }}",
            icon = Icons.Rounded.CameraAlt, iconTint = p.blue,
            onClick = { wizardOpen = !wizardOpen },
        )
        if (wizardOpen) {
            CameraMappingWizardPanel(cameras, leftId, rightId, onSave = { l, r ->
                settings.setBlindSpotLeftCameraId(l)
                settings.setBlindSpotRightCameraId(r)
                sig.setMappedByUser(true)
                wizardOpen = false
            }, onCancel = { wizardOpen = false })
        }
        SegRow("Nerede", listOf("Otomatik", "Gösterge", "Orta ekran", "İkisi"), target.coerceIn(0, 3), sig::setTarget,
            subtitle = SignalCameraTarget.fromOrdinal(target).label)
        SegRow("Konum", SignalCameraPlacement.entries.map { it.label }, placement.coerceIn(0, 2), sig::setPlacement)
        SegRow("Şekil", SignalCameraShape.entries.map { it.label }, shape.coerceIn(0, 1), sig::setShape)
        SegRow("Boyut", SignalCameraSize.entries.map { it.label }, size.coerceIn(0, 2), sig::setSize)
        val delays = SignalCameraConfig.CLOSE_DELAY_OPTIONS_MS
        SegRow("Kapanma", delays.map { secondsLabel(it) }, delays.indexOf(closeDelay.toLong()).coerceAtLeast(0),
            { sig.setCloseDelayMs(delays[it].toInt()) }, subtitle = "Sinyal bittikten sonra")
        val speeds = SignalCameraConfig.SPEED_LIMIT_OPTIONS
        SegRow("Hız sınırı", speeds.map { if (it == 0) "Yok" else "< $it" }, speeds.indexOf(maxSpeed).coerceAtLeast(0),
            { sig.setMaxSpeedKmh(speeds[it]) }, subtitle = "km/s · yalnız bu hızın altında (radar uyarısı her hızda)")
        GroupedRow("Geri viteste gösterme", subtitle = "R'de geri görüş kamerası öncelikli",
            trailing = { CupertinoSwitch(hideR, sig::setHideInReverse) })
        GroupedRow("Radar uyarısında da aç", subtitle = "Aracın kör nokta radarı (OverDrive) taşıt bildirince, turuncu",
            trailing = { CupertinoSwitch(radar, sig::setRadarAlerts) })
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Dene (6 sn)", style = textStyle(17.sp, FontWeight.Medium, p.label), modifier = Modifier.weight(1f))
            PillButton("Sol", { SignalCameraHub.test(BlindSpotSide.LEFT) }, enabled = enabled && leftId.isNotBlank(), modifier = Modifier.height(TouchTarget))
            PillButton("Sağ", { SignalCameraHub.test(BlindSpotSide.RIGHT) }, enabled = enabled && rightId.isNotBlank(), modifier = Modifier.height(TouchTarget))
        }
        GroupedRow("Tanılama", subtitle = diag.ifBlank { if (enabled) "Pencere ilk açıldığında dolar" else "Kapalı" },
            icon = Icons.Rounded.Info, iconTint = p.gray, divider = false)
    }
}

private fun secondsLabel(ms: Long): String {
    val whole = ms / 1000
    val tenth = (ms % 1000) / 100
    return if (tenth == 0L) "$whole sn" else "$whole,$tenth sn"
}

@Composable
private fun SegRow(title: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit, subtitle: String? = null) {
    GroupedRow(title, subtitle = subtitle, trailing = { CupertinoSegmented(options, selected, onSelect) })
}

/**
 * Eşleme sihirbazı: Camera2 listesindeki her kamera sırayla canlı önizlenir; kullanıcı "Sol ayna tarafı",
 * "Sağ ayna tarafı" ya da "Bu değil" der. Bitince özet + Kaydet. Açıkken sinyal penceresi açılmaz
 * (aynı kamerayı iki kez açmayız).
 */
@Composable
private fun CameraMappingWizardPanel(
    cameras: CameraRepository,
    savedLeft: String,
    savedRight: String,
    onSave: (String, String) -> Unit,
    onCancel: () -> Unit,
) {
    val p = LocalApplePalette.current
    val context = LocalContext.current
    var scanKey by remember { mutableIntStateOf(0) }
    val list = remember(scanKey) { cameras.cameras() }
    var wiz by remember(scanKey) { mutableStateOf(CameraMappingWizard.start(list.map { it.id }, savedLeft, savedRight)) }
    val rotStore = remember { CameraRotationStore(context.applicationContext) }
    DisposableEffect(Unit) {
        SignalCameraHub.wizardActive = true
        onDispose { SignalCameraHub.wizardActive = false }
    }

    Column(
        Modifier.fillMaxWidth().background(p.fill.copy(alpha = p.fill.alpha * 0.5f)).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (list.isEmpty()) {
            Text(
                "Camera2 hiç kamera göstermiyor. DiLink 5'te çevre kameraları üçüncü taraf uygulamalara kapalı olabilir " +
                    "(sistem kamerası izni gerekir). Bu durumda sinyal penceresi kamera yerine yön oku gösterir.",
                style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Yeniden tara", { scanKey++ }, modifier = Modifier.height(TouchTarget))
                PillButton("Kapat", onCancel, modifier = Modifier.height(TouchTarget))
            }
            return@Column
        }
        val currentId = wiz.current
        if (currentId == null) {
            Text("Eşleme özeti", style = textStyle(17.sp, FontWeight.SemiBold, p.label))
            Text(
                "Sol: ${wiz.leftId.ifBlank { "seçilmedi" }} · Sağ: ${wiz.rightId.ifBlank { "seçilmedi" }}",
                style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Kaydet", { onSave(wiz.leftId, wiz.rightId) }, primary = true, modifier = Modifier.height(TouchTarget))
                PillButton("Geri", { wiz = wiz.back() }, modifier = Modifier.height(TouchTarget))
                PillButton("İptal", onCancel, modifier = Modifier.height(TouchTarget))
            }
            return@Column
        }
        val cam = list.firstOrNull { it.id == currentId }
        var rotation by remember(currentId) { mutableIntStateOf(rotStore.get(currentId, cam?.sensorOrientation ?: 0)) }
        val role = wiz.roleOf(currentId)
        Text(
            "Kamera ${wiz.progress} · ${cam?.label ?: "#$currentId"}" +
                when (role) { CameraRole.LEFT -> " · şu an SOL"; CameraRole.RIGHT -> " · şu an SAĞ"; CameraRole.NONE -> "" },
            style = textStyle(17.sp, FontWeight.SemiBold, p.label),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(320.dp, 180.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                BlindSpotCameraView(currentId, rotation, Modifier.size(320.dp, 180.dp), threadName = "signal-wizard") { st ->
                    val msg = when (st) {
                        is PreviewState.Failed -> if (st.busy) "Kamera meşgul" else "Açılamadı: ${st.message}"
                        PreviewState.Opening -> "Açılıyor…"
                        else -> null
                    }
                    if (msg != null) Text(msg, style = textStyle(14.sp, FontWeight.Medium, Color.White),
                        textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Görüntü hangi aynanın tarafını gösteriyor?", style = textStyle(14.sp, FontWeight.Normal, p.secondaryLabel))
                PillButton("Döndür 90°", {
                    rotation = CameraRotationStore.normalize(rotation + 90)
                    rotStore.set(currentId, rotation)
                }, modifier = Modifier.height(TouchTarget))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton("Sol ayna tarafı", { wiz = wiz.assign(CameraRole.LEFT) }, primary = true, modifier = Modifier.height(TouchTarget))
            PillButton("Sağ ayna tarafı", { wiz = wiz.assign(CameraRole.RIGHT) }, primary = true, modifier = Modifier.height(TouchTarget))
            PillButton("Bu değil", { wiz = wiz.assign(CameraRole.NONE) }, modifier = Modifier.height(TouchTarget))
            if (wiz.index > 0) PillButton("Geri", { wiz = wiz.back() }, modifier = Modifier.height(TouchTarget))
            PillButton("İptal", onCancel, modifier = Modifier.height(TouchTarget))
        }
    }
}
