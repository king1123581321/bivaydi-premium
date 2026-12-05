package com.bivaydi.premium

import com.bivaydi.premium.core.vehicle.model.DataSourceKind
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Cable
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.IconTile
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.VoiceOrb
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.launcher.CarStage
import com.bivaydi.premium.feature.launcher.MapSlot
import com.bivaydi.premium.feature.launcher.NavSummary
import com.bivaydi.premium.feature.launcher.TurnGlyph
import com.bivaydi.premium.feature.launcher.distanceText
import com.bivaydi.premium.feature.media.NowPlayingCard
import kotlinx.coroutines.delay

/** Sesli asistanı başlatır (yüklü olana göre: Asistan → sesli komut → konuşma tanıma). */
fun launchVoiceAssistant(ctx: Context): Boolean {
    val candidates = listOf(
        Intent(Intent.ACTION_ASSIST),
        Intent(Intent.ACTION_VOICE_COMMAND),
        Intent(RecognizerIntent.ACTION_WEB_SEARCH),
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM),
    )
    for (i in candidates) {
        if (runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return true
    }
    return false
}

/**
 * CarPlay sekmesi — CarPlay Ultra tarzı bölünmüş ekran:
 * solda canlı harita + manevra, sağda Şimdi Çalınıyor, ses küresi ve DiPlay/CarPlay kartı.
 */
@Composable
fun CarPlayHomeScreen(
    state: VehicleState,
    nav: NavSummary,
    mapSlot: MapSlot,
    onOpen: (String) -> Unit,
    onHandClusterToCarPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    var diPlayInstalled by remember { mutableStateOf(false) }
    var iPhoneUsb by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            diPlayInstalled = DiPlayBridge.isInstalled(ctx)
            iPhoneUsb = DiPlayBridge.iPhoneOnUsb(ctx)
            delay(4_000)
        }
    }
    LaunchedEffect(listening) { if (listening) { delay(2_500); listening = false } }

    val mapPane: @Composable (Modifier) -> Unit = { m ->
        Box(m.clip(RoundedCornerShape(40.dp)).clickable { onOpen("navigation") }) {
            mapSlot(Modifier.fillMaxSize(), !p.dark)
            val ins = nav.instruction
            if (ins != null) {
                Row(
                    Modifier.padding(22.dp).appleMaterial(p, 30.dp).padding(horizontal = 22.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Box(Modifier.size(72.dp).clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(p.blue, p.indigo))), contentAlignment = Alignment.Center) {
                        TurnGlyph(ins.maneuver, Color.White, Modifier.size(46.dp))
                    }
                    Column {
                        Text(distanceText(ins.distanceMeters), style = displayNumber(38.sp, FontWeight.SemiBold, p.label))
                        Text(ins.street.ifBlank { "—" }, style = textStyle(17.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
                    }
                }
            }
            Row(
                Modifier.align(Alignment.BottomStart).padding(22.dp).appleMaterial(p, 50.dp).padding(horizontal = 22.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${state.displaySpeedKmh.toInt()} km/s", style = textStyle(20.sp, FontWeight.SemiBold, p.label))
                if (nav.eta != null) {
                    Text("Varış ${nav.eta}", style = textStyle(20.sp, FontWeight.SemiBold, p.secondaryLabel))
                    Text("${nav.remainingKm?.let { "%.0f km".format(it) } ?: "—"}", style = textStyle(20.sp, FontWeight.SemiBold, p.secondaryLabel))
                }
            }
        }
    }

    val orbCard: @Composable (Modifier) -> Unit = { m ->
        Column(
            m.appleMaterial(p, 36.dp).clickable { listening = true; launchVoiceAssistant(ctx) }.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            VoiceOrb(Modifier.weight(1f).aspectRatio(1f), listening)
            Text(if (listening) "Dinliyor…" else "Konuşmak için dokunun", style = textStyle(15.sp, FontWeight.SemiBold, p.secondaryLabel))
        }
    }

    val carPlayCard: @Composable (Modifier) -> Unit = { m ->
        Column(m.appleMaterial(p, 36.dp, if (iPhoneUsb) p.green else null).padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("CARPLAY", style = eyebrow(13.sp, p.secondaryLabel))
            Text(
                when {
                    iPhoneUsb && diPlayInstalled -> "iPhone bağlı"
                    diPlayInstalled -> "DiPlay hazır"
                    else -> "DiPlay bulunamadı"
                },
                style = textStyle(26.sp, FontWeight.SemiBold, p.label),
            )
            Text(
                if (diPlayInstalled) "CarPlay görüntüsünü DiPlay alır; gösterge paneline de o taşır."
                else "Kablolu/kablosuz CarPlay için DiPlay gibi bir alıcı gerekir.",
                style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 3,
            )
            Box(Modifier.weight(1f))
            // Dar kartta düğmeler alt alta (metin kırılmasın)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("CarPlay'i aç", { DiPlayBridge.launch(ctx) }, primary = true, enabled = diPlayInstalled)
                PillButton("Göstergeyi bırak", onHandClusterToCarPlay)
            }
        }
    }

    val linkRow: @Composable (Modifier) -> Unit = { m ->
        Row(
            m.appleMaterial(p, 26.dp).clickable { onOpen("bridge") }.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconTile(Icons.Rounded.Cable, p.indigo, 34.dp)
            Text("Bağlantı ve tanılama", style = textStyle(17.sp, FontWeight.Medium, p.label), modifier = Modifier.weight(1f))
            Icon(Icons.Rounded.ChevronRight, null, tint = p.tertiaryLabel)
        }
    }

    BoxWithConstraints(modifier) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                mapPane(Modifier.weight(1.35f).fillMaxHeight())
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    NowPlayingCard(Modifier.fillMaxWidth().height(210.dp), onOpenMedia = { onOpen("media") })
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        orbCard(Modifier.weight(0.85f).fillMaxHeight())
                        carPlayCard(Modifier.weight(1.15f).fillMaxHeight())
                    }
                    linkRow(Modifier.fillMaxWidth())
                }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                mapPane(Modifier.fillMaxWidth().aspectRatio(1.1f))
                NowPlayingCard(Modifier.fillMaxWidth().height(190.dp), onOpenMedia = { onOpen("media") })
                Row(Modifier.fillMaxWidth().height(300.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    orbCard(Modifier.weight(1f).fillMaxHeight())
                    carPlayCard(Modifier.weight(1.2f).fillMaxHeight())
                }
                linkRow(Modifier.fillMaxWidth())
            }
        }
    }
}

private data class HubTile(val id: String, val title: String, val subtitle: String, val icon: ImageVector, val tint: Color)

/** Araç sekmesi: üstte araç + menzil, altta ikincil sayfalara büyük döşemeler. */
@Composable
fun VehicleHubScreen(
    state: VehicleState,
    paintArgb: Int,
    sentryArmed: Boolean,
    sentryEvents: Int,
    tripKm: Double,
    onOpen: (String) -> Unit,
    onEditHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalApplePalette.current
    val tiles = listOf(
        HubTile("sentry", "Nöbetçi", if (sentryArmed) "İzliyor · $sentryEvents olay" else "Kapalı · $sentryEvents olay", Icons.Rounded.Shield, if (sentryArmed) p.green else p.red),
        HubTile("telemetry", "Sürüş ve enerji", "%.1f km bu yolculuk".format(tripKm), Icons.Rounded.Analytics, p.orange),
        HubTile("navigation", "Harita", "Rota, şarj istasyonları", Icons.Rounded.Map, p.green),
        HubTile("hud", "Gösterge ve HUD", "Yansıtma, boyut, ön cam", Icons.Rounded.Dashboard, p.indigo),
        HubTile("bridge", "Bağlantı ve tanılama", "Wi-Fi, USB, AirPlay keşfi", Icons.Rounded.Cable, p.blue),
        HubTile("edit", "Görünüm", "Düzen, renk, gece/gündüz", Icons.Rounded.Palette, p.pink),
    )
    BoxWithConstraints(modifier) {
        val wide = maxWidth > maxHeight
        val cols = if (wide) 3 else 2
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Box(Modifier.fillMaxWidth().height(if (wide) 300.dp else 260.dp).appleMaterial(p, 40.dp)) {
                CarStage(paintArgb, p.dark, Modifier.fillMaxHeight().fillMaxWidth(if (wide) 0.62f else 1f).align(Alignment.CenterEnd).padding(16.dp))
                Column(Modifier.padding(30.dp)) {
                    Text("SEAL U EV", style = eyebrow(14.sp, p.secondaryLabel))
                    Text(
                        state.snapshot.rangeKm?.takeIf { !state.isDemo }?.let { "${it.toInt()} km" } ?: "— km",
                        style = displayNumber(64.sp, FontWeight.Light, p.label),
                    )
                    Text(
                        when {
                            state.isDemo -> "Demo · gerçek veri için araca OverDrive kurun"
                            else -> listOfNotNull(
                                state.snapshot.socPercent?.let { "${it.toInt()}% batarya" } ?: "Batarya verisi yok",
                                if (state.snapshot.source == DataSourceKind.OVERDRIVE) "OverDrive" else null,
                            ).joinToString(" · ")
                        },
                        style = textStyle(17.sp, FontWeight.Medium, p.secondaryLabel),
                    )
                }
            }
            tiles.chunked(cols).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    row.forEach { t ->
                        Column(
                            Modifier.weight(1f).height(170.dp).appleMaterial(p, 34.dp)
                                .clickable { if (t.id == "edit") onEditHome() else onOpen(t.id) }
                                .padding(22.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            IconTile(t.icon, t.tint, 48.dp)
                            Box(Modifier.weight(1f))
                            Text(t.title, style = textStyle(21.sp, FontWeight.SemiBold, p.label), maxLines = 1)
                            Text(t.subtitle, style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
                        }
                    }
                    repeat(cols - row.size) { Box(Modifier.weight(1f)) }
                }
            }
            Text(
                "3D model: “Byd Song Plus” — MattDoesBlender (Sketchfab), CC BY 4.0. Uygulama için sadeleştirildi. " +
                    "Araç verisi: OverDrive (yash-srivastava, MIT) yerel API'si, yalnızca okuma.",
                style = textStyle(12.sp, FontWeight.Normal, p.tertiaryLabel),
                modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
            )
        }
    }
}
