package com.bivaydi.premium.feature.sentry

import android.graphics.BitmapFactory
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.IconTile
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.StatusBadge
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.DrivingSafetyPolicy
import com.bivaydi.premium.core.vehicle.dashcam.DashEvent
import com.bivaydi.premium.core.vehicle.dashcam.DashEventKind
import com.bivaydi.premium.core.vehicle.dashcam.DashcamActions
import com.bivaydi.premium.core.vehicle.dashcam.DashcamCoordinator
import com.bivaydi.premium.core.vehicle.dashcam.EventFilter
import com.bivaydi.premium.core.vehicle.dashcam.SentryLabel
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SentryEventsPane(coordinator: DashcamCoordinator, state: VehicleState, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val events by coordinator.events.collectAsState()
    var filter by rememberSaveable { mutableStateOf(EventFilter.Kind.ALL) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val list = remember(events, filter) { EventFilter.apply(events, filter) }
    val hm = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val now = System.currentTimeMillis()

    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                EventFilter.Kind.entries.forEach { k -> Chip(k.label, k == filter) { filter = k } }
            }
            PillButton("Şimdi işaretle", onClick = { DashcamActions.mark("ekran") }, primary = true)
        }
        if (list.isEmpty()) {
            Text(if (events.isEmpty()) "Henüz olay yok. Nöbetçi, sert fren ve elle işaretler burada görünür." else "Bu süzgeçte olay yok.",
                style = textStyle(16.sp, FontWeight.Normal, p.secondaryLabel), modifier = Modifier.padding(18.dp))
        }
        list.groupBy { EventFilter.dayTitle(it.timeMs, now) }.forEach { (day, dayEvents) ->
            GroupedSection(day) {
                dayEvents.forEachIndexed { i, e ->
                    EventRow(e, hm.format(Date(e.timeMs)), coordinator, open = openId == e.id, divider = i < dayEvents.lastIndex) {
                        openId = if (openId == e.id) null else e.id
                    }
                    if (openId == e.id) EventDetail(e, coordinator, state) { openId = null }
                }
            }
        }
    }
}

@Composable
private fun EventRow(e: DashEvent, time: String, c: DashcamCoordinator, open: Boolean, divider: Boolean, onClick: () -> Unit) {
    val p = LocalApplePalette.current
    val (icon, tint) = when (e.kind) {
        DashEventKind.SENTRY -> Icons.Rounded.Shield to p.red
        DashEventKind.HARD_BRAKE -> Icons.Rounded.Speed to p.orange
        DashEventKind.IMPACT -> Icons.Rounded.Warning to p.orange
        DashEventKind.MANUAL -> Icons.Rounded.Bookmark to p.blue
    }
    val thumb = rememberSnapshot(c, e.snapshot, 240)
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconTile(icon, tint, 40.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(time, style = textStyle(17.sp, FontWeight.SemiBold, p.label))
                    Text(e.kind.label, style = textStyle(15.sp, FontWeight.Medium, p.secondaryLabel))
                    e.labels.forEach { StatusBadge(it.label, labelColor(it)) }
                }
                Text(
                    buildString {
                        append(e.note)
                        e.cameraId?.let { append(" · kamera $it") }
                        if (e.clipIds.isNotEmpty()) append(" · ${e.clipIds.size} klip korundu")
                    },
                    style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel), maxLines = if (open) 4 else 1,
                )
            }
            if (thumb != null) {
                Image(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.width(96.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)))
            }
        }
        if (divider && !open) Box(Modifier.fillMaxWidth().padding(start = 72.dp).height(1.dp).background(p.separator))
    }
}

@Composable
private fun EventDetail(e: DashEvent, c: DashcamCoordinator, state: VehicleState, onClose: () -> Unit) {
    val p = LocalApplePalette.current
    // Video yalnız P'de (DrivingSafetyPolicy; "Tüm sürüş kilitlerini kaldır" açıksa o karar verir).
    val videoAllowed = DrivingSafetyPolicy.isVideoAllowed(
        state.snapshot.source, state.snapshot.gear, state.snapshot.oemSpeedKmh, state.gps?.speedKmh, state.gpsFixAgeMs,
    )
    var playing by remember(e.id) { mutableStateOf<String?>(null) }
    val big = rememberSnapshot(c, e.snapshot, 1280)
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val clip = playing
        if (clip != null && videoAllowed) {
            key(clip) {
                AndroidView(
                    factory = { ctx -> VideoView(ctx).apply { setVideoURI(c.store.uriOf(clip)); setOnPreparedListener { it.isLooping = false; start() } } },
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(Color.Black),
                )
            }
        } else if (big != null) {
            Image(big, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(Color.Black))
        }
        if (playing != null && !videoAllowed) {
            Text("Oynatma yalnız P'de. Araç hareket edince durduruldu.", style = textStyle(15.sp, FontWeight.Medium, p.orange))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            e.clipIds.forEachIndexed { i, id ->
                PillButton(
                    if (playing == id) "Oynatılıyor" else "Klip ${i + 1}",
                    onClick = { playing = id }, enabled = videoAllowed, primary = playing == id,
                )
            }
            if (e.clipIds.isEmpty()) Text("Bu olayda korunan klip yok.", style = textStyle(15.sp, FontWeight.Normal, p.secondaryLabel))
            Box(Modifier.weight(1f))
            PillButton("Sil", onClick = { c.store.deleteEvent(e.id, deleteMedia = true); onClose() }, tint = p.red)
        }
        if (!videoAllowed && e.clipIds.isNotEmpty()) {
            Text("Video yalnız P'de oynatılır. Klipler Filmler › bivaydi klasöründe de görünür.", style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel))
        }
        Text("Sil: olay listeden kalkar, anlık görüntü silinir, klipler korumadan çıkar (döngüde zamanla silinir).",
            style = textStyle(MinLabelSize, FontWeight.Normal, p.tertiaryLabel))
    }
}

@Composable
private fun rememberSnapshot(c: DashcamCoordinator, id: String?, maxW: Int): ImageBitmap? {
    val v by produceState<ImageBitmap?>(null, id, maxW) {
        value = if (id == null) null else withContext(Dispatchers.IO) {
            runCatching {
                val bytes = c.store.readBytes(id) ?: return@runCatching null
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                var sample = 1
                while (o.outWidth / (sample * 2) >= maxW) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }.getOrNull()
        }
    }
    return v
}

@Composable
internal fun labelColor(l: SentryLabel): Color {
    val p = LocalApplePalette.current
    return when (l) {
        SentryLabel.PERSON -> p.red
        SentryLabel.ANIMAL -> p.green
        SentryLabel.VEHICLE -> p.blue
    }
}
