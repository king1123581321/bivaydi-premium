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
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Cable
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Camera
import androidx.compose.material.icons.rounded.Tune
import com.bivaydi.premium.surround.SurroundViewActivity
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.IconTile
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.StatusBadge
import com.bivaydi.premium.core.ui.StatusDot
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.VoiceOrb
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.IconSize
import com.bivaydi.premium.core.ui.Radius
import com.bivaydi.premium.core.ui.Space
import com.bivaydi.premium.core.ui.TypeScale
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.launcher.CarStage
import com.bivaydi.premium.feature.launcher.MapSlot
import com.bivaydi.premium.feature.launcher.NavSummary
import com.bivaydi.premium.feature.launcher.PersonalRange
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

    // Kompakt ses düğmesi: küre + tek satır etiket (dar sütunda metin kırılmasın).
    val orbCard: @Composable (Modifier) -> Unit = { m ->
        Row(
            m.appleMaterial(p, 32.dp).clickable { listening = true; launchVoiceAssistant(ctx) }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            VoiceOrb(Modifier.size(56.dp), listening)
            Column {
                Text("SES", style = eyebrow(14.sp, p.secondaryLabel), maxLines = 1)
                Text(
                    if (listening) "Dinliyor…" else "Konuşun",
                    style = textStyle(17.sp, FontWeight.SemiBold, p.label), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    val carPlayCard: @Composable (Modifier) -> Unit = { m ->
        // Renk anlamı: yeşil = iPhone bağlı, mavi = hazır, turuncu = alıcı eksik.
        val statusColor = when {
            iPhoneUsb && diPlayInstalled -> p.green
            diPlayInstalled -> p.blue
            else -> p.orange
        }
        Column(m.appleMaterial(p, 36.dp, if (iPhoneUsb && diPlayInstalled) p.green else null).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatusDot(statusColor)
                Text("CARPLAY", style = eyebrow(14.sp, p.secondaryLabel))
            }
            Text(
                when {
                    iPhoneUsb && diPlayInstalled -> "iPhone bağlı"
                    diPlayInstalled -> "DiPlay hazır"
                    else -> "DiPlay bulunamadı"
                },
                style = textStyle(26.sp, FontWeight.SemiBold, p.label), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (diPlayInstalled) "CarPlay görüntüsünü DiPlay alır; gösterge paneline de o taşır."
                else "CarPlay için DiPlay gibi bir alıcı gerekir. Ayrıntılar Tanılama'da.",
                style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Box(Modifier.weight(1f))
            // Yan yana, eşit genişlik, 64dp dokunma hedefi. Alıcı yoksa ölü (devre dışı) düğme gösterme.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (diPlayInstalled) {
                    PillButton("CarPlay'i aç", { DiPlayBridge.launch(ctx) }, primary = true, modifier = Modifier.weight(1f).height(TouchTarget))
                } else {
                    PillButton("Tanılama", { onOpen("bridge") }, primary = true, modifier = Modifier.weight(1f).height(TouchTarget))
                }
                PillButton("Göstergeyi bırak", onHandClusterToCarPlay, modifier = Modifier.weight(1f).height(TouchTarget))
            }
        }
    }

    val linkRow: @Composable (Modifier) -> Unit = { m ->
        Row(
            m.appleMaterial(p, 32.dp).clickable { onOpen("bridge") }.padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconTile(Icons.Rounded.Cable, p.indigo, 40.dp)
            Column(Modifier.weight(1f)) {
                Text("Bağlantı", style = textStyle(17.sp, FontWeight.SemiBold, p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Wi-Fi · USB", style = textStyle(14.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = p.tertiaryLabel)
        }
    }

    // Alt sıra: ses + bağlantı yan yana, 88dp yükseklik (≥64dp dokunma hedefi).
    val bottomRow: @Composable (Modifier) -> Unit = { m ->
        Row(m.height(88.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            orbCard(Modifier.weight(1f).fillMaxHeight())
            linkRow(Modifier.weight(1.35f).fillMaxHeight())
        }
    }

    // Kart → Medya'daki birleşik "Şimdi Çalınıyor" (yerel / Spotify / YT Music aynı ekran).
    val openNowPlaying = {
        com.bivaydi.premium.feature.media.web.MediaWeb.request(com.bivaydi.premium.feature.media.web.MediaWeb.NOW)
        onOpen("media")
    }
    BoxWithConstraints(modifier) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                mapPane(Modifier.weight(1.35f).fillMaxHeight())
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    NowPlayingCard(Modifier.fillMaxWidth().height(200.dp), onOpenMedia = openNowPlaying)
                    carPlayCard(Modifier.fillMaxWidth().weight(1f))
                    bottomRow(Modifier.fillMaxWidth())
                }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                mapPane(Modifier.fillMaxWidth().aspectRatio(1.5f))
                NowPlayingCard(Modifier.fillMaxWidth().height(190.dp), onOpenMedia = openNowPlaying)
                carPlayCard(Modifier.fillMaxWidth().height(250.dp))
                bottomRow(Modifier.fillMaxWidth())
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
    /** Kişisel menzil (km); demo / 20 km'den az gerçek sürüş → null. */
    personalRangeKm: Double? = null,
    /** Geliştiriciye Yaz: okunmamış yanıt sayısı (döşeme alt yazısında). */
    devChatUnread: Int = 0,
) {
    val p = LocalApplePalette.current
    val hubContext = LocalContext.current
    // Bellek döşemesi alt yazısı: sistemin boş belleği (ActivityManager, hafif); otomatik temizlik döngüsü de burada güvenceye alınır.
    var ramText by remember { mutableStateOf("Bellek, depolama, performans") }
    LaunchedEffect(Unit) {
        com.bivaydi.premium.memory.MemoryCleaner.get(hubContext).start()
        while (true) {
            val mi = android.app.ActivityManager.MemoryInfo()
            runCatching { hubContext.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(mi) }
            if (mi.totalMem > 0) {
                ramText = "%${((mi.totalMem - mi.availMem) * 100 / mi.totalMem)} dolu · " +
                    com.bivaydi.premium.core.vehicle.memory.ByteFormat.human(mi.availMem) + " boş"
            }
            delay(5_000)
        }
    }
    val tiles = listOf(
        HubTile("sentry", "Nöbetçi", if (sentryArmed) "İzliyor · $sentryEvents olay" else "Kapalı · $sentryEvents olay", Icons.Rounded.Shield, if (sentryArmed) p.green else p.gray),
        HubTile("surround", "360° Görüş", "Çevre kameraları · park", Icons.Rounded.Camera, p.purple),
        HubTile("telemetry", "Sürüş ve enerji", "%.1f km bu yolculuk".format(tripKm), Icons.Rounded.Analytics, p.teal),
        HubTile("navigation", "Harita", "Rota, şarj istasyonları", Icons.Rounded.Map, p.green),
        HubTile("hud", "Gösterge ve HUD", "Yansıtma, boyut, ön cam", Icons.Rounded.Dashboard, p.indigo),
        HubTile("bridge", "Bağlantı", "Wi-Fi, USB, tanılama", Icons.Rounded.Cable, p.blue),
        HubTile("edit", "Görünüm", "Düzen, renk, gece/gündüz", Icons.Rounded.Palette, p.pink),
        HubTile("extras", "Modlar ve ayarlar", "Vale, yıkama, mola, sesli komut", Icons.Rounded.Tune, p.gray),
        HubTile("memory", "Bellek temizle", ramText, Icons.Rounded.Memory, p.orange),
        HubTile("automations", "Otomasyonlar", "Tetik, koşul, kısayol", Icons.Rounded.Bolt, p.purple),
        // Araç konfor kontrolleri (deneysel; ana anahtar kapalıysa sayfa Ayarlar'a yönlendirir).
        HubTile("comfort", "Araç kontrolleri", "Klima, cam, kilit · deneysel", Icons.Rounded.DirectionsCar, p.orange),
        HubTile("devchat", "Geliştiriciye yaz", if (devChatUnread > 0) "$devChatUnread yeni yanıt" else "Sorun, istek, fikir", Icons.Rounded.ChatBubble, p.blue),
    )
    val hero: @Composable (Modifier, Boolean) -> Unit = { m, wide ->
        Box(m.appleMaterial(p, Radius.Panel)) {
            CarStage(paintArgb, p.dark, Modifier.fillMaxHeight().fillMaxWidth(if (wide) 0.62f else 0.55f).align(Alignment.CenterEnd).padding(16.dp))
            Column(
                Modifier.fillMaxHeight().fillMaxWidth(if (wide) 0.42f else 0.52f).padding(horizontal = 32.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Text("SEAL U EV", style = eyebrow(14.sp, p.secondaryLabel))
                val range = state.snapshot.rangeKm?.takeIf { !state.isDemo }
                if (range != null) {
                    Text("${range.toInt()} km", style = displayNumber(72.sp, FontWeight.Light, p.label), maxLines = 1)
                    // Kişisel menzil OEM değerinin hemen altında, ikincil satırın başında: "Kişisel ≈ 388 km · 80% batarya".
                    Text(
                        listOfNotNull(
                            personalRangeKm?.let { PersonalRange.value(it) },
                            state.snapshot.socPercent?.let { "${it.toInt()}% batarya" } ?: "Batarya verisi yok",
                            when (state.snapshot.source) {
                                DataSourceKind.OVERDRIVE -> "OverDrive"
                                DataSourceKind.BYD_AUTO -> "BYD"
                                else -> null
                            },
                        ).joinToString(" · "),
                        style = textStyle(17.sp, FontWeight.Medium, p.secondaryLabel),
                        maxLines = if (wide) 1 else 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (personalRangeKm == null) {
                        Text(PersonalRange.PENDING, style = textStyle(14.sp, FontWeight.Medium, p.tertiaryLabel), maxLines = if (wide) 1 else 2, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    // Boş/demo durum: dev "—" yerine açık bir yer tutucu; demo verisi gerçek gibi görünmez.
                    if (state.isDemo) StatusBadge("Demo", p.orange)
                    Text("Araç verisi bekleniyor", style = textStyle(28.sp, FontWeight.SemiBold, p.label), maxLines = if (wide) 1 else 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        "Menzil ve batarya, araca OverDrive kurulunca burada görünür.",
                        style = textStyle(17.sp, FontWeight.Medium, p.secondaryLabel), maxLines = if (wide) 2 else 3, overflow = TextOverflow.Ellipsis,
                    )
                    PillButton("Bağlantıyı kontrol et", { onOpen("bridge") }, modifier = Modifier.padding(top = 6.dp).height(TouchTarget))
                }
            }
        }
    }

    val tile: @Composable (HubTile, Modifier) -> Unit = { t, m ->
        Row(
            m.appleMaterial(p, Radius.Card)
                .clickable {
                    when (t.id) {
                        "edit" -> onEditHome()
                        // 360° Görüş ayrı etkinlik: kamera yaşam döngüsünü kendisi yönetir.
                        "surround" -> SurroundViewActivity.start(hubContext)
                        else -> onOpen(t.id)
                    }
                }
                .padding(horizontal = Space.S2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.S2),
        ) {
            // 2026-12: 4 sütunda başlık kesilmesin diye ok (›) kaldırıldı (döşemenin tamamı dokunulur, iOS widget dili);
            // başlık Headline 17sp, alt yazı 2 satıra kadar.
            IconTile(t.icon, t.tint, IconSize.Tile)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(t.title, style = TypeScale.headline(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.subtitle, style = TypeScale.footnote(p.secondaryLabel), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    val attribution: @Composable () -> Unit = {
        Text(
            "Araç verisi: OverDrive (yash-srivastava, MIT) yerel API'si, yalnızca okuma.",
            style = textStyle(14.sp, FontWeight.Normal, p.tertiaryLabel), maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
        )
    }

    BoxWithConstraints(modifier) {
        val wide = maxWidth > maxHeight
        // 10 döşeme: yatayda 4 sütun (3 satır) — kahraman kart yer kaybetmesin.
        val cols = if (wide) (if (tiles.size > 9) 4 else 3) else 2
        val rows: @Composable () -> Unit = {
            tiles.chunked(cols).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { t -> tile(t, Modifier.weight(1f).height(112.dp)) }
                    repeat(cols - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
        if (wide) {
            // Yatayda kaydırma yok: tüm döşemeler tek bakışta görünür, kahraman kart kalan alanı alır.
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                hero(Modifier.fillMaxWidth().weight(1f), true)
                rows()
                attribution()
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                hero(Modifier.fillMaxWidth().height(360.dp), false)
                rows()
                attribution()
            }
        }
    }
}
