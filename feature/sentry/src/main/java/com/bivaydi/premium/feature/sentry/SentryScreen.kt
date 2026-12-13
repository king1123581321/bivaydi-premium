package com.bivaydi.premium.feature.sentry

import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bivaydi.premium.core.ui.Caption
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.ui.GlassCard
import com.bivaydi.premium.core.ui.SectionTitle
import com.bivaydi.premium.core.vehicle.audio.DecibelMonitor
import com.bivaydi.premium.core.vehicle.camera.CameraRepository
import com.bivaydi.premium.core.vehicle.camera.DashcamLoopController
import com.bivaydi.premium.core.vehicle.camera.DashcamState
import com.bivaydi.premium.core.vehicle.model.TurnSignal
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.core.vehicle.sentry.SentryRepository
import com.bivaydi.premium.core.vehicle.dashcam.DashcamCoordinator
import com.bivaydi.premium.core.ui.CupertinoSegmented
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SentryScreen(
    state: VehicleState,
    sentry: SentryRepository,
    cameras: CameraRepository,
    dashcam: DashcamLoopController,
    decibel: DecibelMonitor,
    preferHevc: Boolean,
    onSimulateTurnSignal: (TurnSignal) -> Unit,
    onArmedChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** Dashcam + Nöbetçi koordinatörü (null → yalnız eski canlı görünüm). */
    coordinator: DashcamCoordinator? = null,
) {
    val armed by sentry.armed.collectAsState()
    val events by sentry.events.collectAsState()
    val sensitivity by sentry.sensitivity.collectAsState()
    val live by sentry.detector.liveMagnitude.collectAsState()
    val camState by dashcam.state.collectAsState()
    val cameraList = remember { cameras.cameras() }
    var cameraId by rememberSaveable { mutableStateOf(cameraList.firstOrNull()?.id) }
    var record by rememberSaveable { mutableStateOf(false) }
    var texture by remember { mutableStateOf<SurfaceTexture?>(null) }
    var micOn by remember { mutableStateOf(false) }
    var dbfs by remember { mutableStateOf<Double?>(null) }
    val signal = state.snapshot.turnSignal

    LaunchedEffect(micOn) {
        if (micOn) decibel.levels().collect { dbfs = it } else dbfs = null
    }

    val screenOwner = remember { Any() }
    var tab by rememberSaveable { mutableStateOf(0) }
    val requested by SentryTabRequest.pending.collectAsState()
    LaunchedEffect(requested) { requested?.let { tab = it; SentryTabRequest.pending.value = null } }

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (coordinator != null) {
            CupertinoSegmented(listOf("Canlı", "Olaylar", "Ayarlar"), tab, { tab = it }, large = true)
            when (tab) {
                1 -> SentryEventsPane(coordinator, state)
                2 -> DashcamSettingsPane(coordinator, cameras)
                else -> SentryStatusCard(coordinator)
            }
        }
        if (coordinator == null || tab == 0) {
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SectionTitle("Nöbetçi (darbe + kamera)")
                    Caption(
                        if (!sentry.detector.hasSensor) "Bu cihazda ivmeölçer yok"
                        else "Uyarlanır taban + başlangıç hızı · canlı %.2f m/s² · taban %.2f".format(live, sentry.detector.algorithm.floor),
                    )
                }
                Switch(checked = armed, onCheckedChange = { on ->
                    if (on) sentry.arm() else sentry.disarm()
                    onArmedChanged(on)
                })
            }
            Caption("Hassasiyet")
            Slider(value = sensitivity, onValueChange = sentry::setSensitivity)
            if (events.isEmpty()) Caption("Darbe kaydı yok") else {
                val fmt = remember { SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()) }
                events.take(8).forEach { e ->
                    Caption("• ${fmt.format(Date(e.wallClockMs))}  %.2f m/s²  şiddet %.1f×".format(e.magnitude, e.severity),
                        color = if (e.severity > 3) DiLinkColors.Red else DiLinkColors.Orange)
                }
                OutlinedButton(onClick = sentry::clear) { Text("Listeyi temizle") }
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            SectionTitle("Kamera & dashcam döngü kaydı")
            if (cameraList.isEmpty()) {
                Caption("Camera2 ile erişilebilir kamera yok. DiLink'te araç kameraları sistem tarafından tutulabilir; USB/UVC kamera deneyin.")
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    cameraList.forEach { c ->
                        FilterChip(selected = c.id == cameraId, onClick = { cameraId = c.id }, label = { Text(c.label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Döngüsel MP4 kayıt", color = DiLinkColors.TextPrimary, modifier = Modifier.weight(1f))
                    Switch(checked = record, onCheckedChange = { record = it })
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = texture != null && cameraId != null, onClick = {
                        val t = texture; val id = cameraId
                        if (t != null && id != null) dashcam.start(id, t, record, preferHevc, by = screenOwner)
                    }) { Text(if (record) "Kaydı başlat" else "Önizlemeyi başlat") }
                    OutlinedButton(onClick = { dashcam.stopIfOwner(screenOwner) }) { Text("Durdur") }
                }
                Caption(
                    when (val s = camState) {
                        DashcamState.Idle -> "Beklemede"
                        is DashcamState.Previewing -> "Önizleme ${s.size.width}×${s.size.height}"
                        is DashcamState.Recording -> "● Kayıt ${s.size.width}×${s.size.height} ${if (s.hevc) "HEVC" else "H.264"} · segment ${s.segments} · ${s.currentFile}"
                        is DashcamState.Error -> s.message
                    },
                    color = when (camState) {
                        is DashcamState.Recording -> DiLinkColors.Red
                        is DashcamState.Error -> DiLinkColors.Orange
                        else -> DiLinkColors.TextSecondary
                    },
                )
                Caption("Klasör: ${dashcam.outputDir.absolutePath} · en fazla ${dashcam.maxSegments} segment; darbe anındaki segment korunur.")
            }

            // Önizleme: sinyal varken dairesel kör nokta görünümüne dönüşür (yeşil, yanıp sönen çerçeve).
            val blink by rememberInfiniteTransition(label = "blink").animateFloat(
                0.35f, 1f, infiniteRepeatable(tween(450), RepeatMode.Reverse), label = "rim",
            )
            val blindSpot = signal != TurnSignal.NONE
            Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = if (signal == TurnSignal.LEFT) Alignment.CenterStart else if (signal == TurnSignal.RIGHT) Alignment.CenterEnd else Alignment.Center) {
                val shape = if (blindSpot) CircleShape else RoundedCornerShape(18.dp)
                Box(
                    (if (blindSpot) Modifier.height(240.dp).aspectRatio(1f) else Modifier.fillMaxSize())
                        .clip(shape)
                        .background(Color.Black)
                        .border(if (blindSpot) 6.dp else 1.dp, if (blindSpot) DiLinkColors.Green.copy(alpha = blink) else DiLinkColors.Hairline, shape),
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { texture = st }
                                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit
                                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                        texture = null
                                        // Yalnız bu ekranın oturumu: ekransız dashcam/nöbetçi oturumu kapanmasın.
                                        dashcam.stopIfOwner(screenOwner)
                                        return true
                                    }
                                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                                }
                            }
                        },
                    )
                }
            }
            Caption("Kör nokta görünümü: ${if (state.isDemo) "sinyal verisi demo, test düğmeleri:" else "OEM sinyaline bağlı"}")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onSimulateTurnSignal(TurnSignal.LEFT) }) { Text("◀ Sol sinyal") }
                OutlinedButton(onClick = { onSimulateTurnSignal(TurnSignal.NONE) }) { Text("Kapat") }
                OutlinedButton(onClick = { onSimulateTurnSignal(TurnSignal.RIGHT) }) { Text("Sağ sinyal ▶") }
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SectionTitle("Kabin ses seviyesi (mikrofon)")
                    Caption("Gerçek AudioRecord ölçümü; ses kaydedilmez.")
                }
                Switch(checked = micOn, onCheckedChange = { micOn = it })
            }
            val v = dbfs
            Text(v?.let { "%.1f dBFS".format(it) } ?: "—", fontSize = 32.sp, color = DiLinkColors.TextPrimary)
            LinearProgressIndicator(
                progress = { (((v ?: -90.0) + 90.0) / 90.0).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp).width(10.dp),
                color = if ((v ?: -90.0) > -12) DiLinkColors.Red else DiLinkColors.Green,
            )
            if (micOn && !decibel.hasPermission()) Caption("Mikrofon izni verilmemiş", color = DiLinkColors.Orange)
        }
        }
    }
}
