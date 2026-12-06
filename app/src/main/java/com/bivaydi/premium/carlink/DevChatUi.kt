package com.bivaydi.premium.carlink

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicNone
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.ChatTokens
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.CupertinoTextField
import com.bivaydi.premium.core.ui.IconTile
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.SecondaryTouchTarget
import com.bivaydi.premium.core.ui.StatusGlyph
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Sekme kimliği → ekranda okunan ad (ek açıklaması için). */
private val SCREEN_TITLES = mapOf(
    "home" to "Ana Ekran", "cluster" to "Kadran", "ar" to "AR Nav", "carplay" to "CarPlay", "media" to "Medya",
    "vehicle" to "Araç", "navigation" to "Harita", "bridge" to "Bağlantı", "telemetry" to "Sürüş ve enerji",
    "sentry" to "Nöbetçi", "hud" to "Gösterge ve HUD", "extras" to "Modlar",
)

fun devChatScreenTitle(tab: String?): String = SCREEN_TITLES[tab] ?: "Uygulama"

/**
 * "Geliştirici" sayfası: iMessage düzeni (sahip sağda/mavi, geliştirici solda/gri), zaman + teslim durumu,
 * yazma alanı + bas-konuş dikte + gönder, "Ekranı ekle". Bağlantı kapalıyken yazma alanı yerine tek dokunuşla
 * açma kartı. Sürüşte de yazma serbesttir (sahibi çoğunlukla yolcu koltuğunda; sahibinin kararı).
 */
@Composable
fun DevChatScreen(manager: DevChatManager, carLink: CarLinkManager, valet: Boolean, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val messages by manager.messages.collectAsStateWithLifecycle()
    val readAloud by manager.readAloud.collectAsStateWithLifecycle()
    val link by carLink.state.collectAsStateWithLifecycle()

    DisposableEffect(manager) {
        manager.chatVisible = true
        onDispose { manager.chatVisible = false }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Üst şerit: beklenti notu + "Yanıtları sesli oku".
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val note: @Composable (Modifier) -> Unit = { m ->
                Row(m, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.Info, null, tint = p.secondaryLabel, modifier = Modifier.size(22.dp))
                    Text(
                        "Yanıtlar geliştirici çevrimiçi olduğunda gelir; anında değildir.",
                        style = textStyle(ChatTokens.MetaText, FontWeight.Medium, p.secondaryLabel),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val toggle: @Composable () -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Yanıtları sesli oku", style = textStyle(ChatTokens.BodyText, FontWeight.Medium, p.label), maxLines = 1)
                    CupertinoSwitch(readAloud, manager::setReadAloud)
                }
            }
            if (maxWidth > 760.dp) {
                Row(
                    Modifier.fillMaxWidth().appleMaterial(p, 28.dp).padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    note(Modifier.weight(1f))
                    toggle()
                }
            } else {
                Column(
                    Modifier.fillMaxWidth().appleMaterial(p, 28.dp).padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    note(Modifier.fillMaxWidth())
                    toggle()
                }
            }
        }

        // Mesajlar.
        Box(Modifier.fillMaxWidth().weight(1f).appleMaterial(p, 36.dp)) {
            if (messages.isEmpty()) EmptyChat(Modifier.align(Alignment.Center).padding(32.dp))
            else MessageList(messages, linkOn = link.enabled, modifier = Modifier.fillMaxSize())
        }

        // Alt: yazma alanı ya da bağlantı kartı.
        when {
            !link.available -> InfoCard(
                icon = Icons.Rounded.CloudOff, tint = p.gray,
                title = "Uzaktan bağlantı ayarlanmadı",
                subtitle = "Araç → Bağlantı sayfasında bağlantı kodunu girin; sonra buradan yazabilirsiniz.",
            )
            !link.enabled -> InfoCard(
                icon = Icons.Rounded.CloudOff, tint = p.orange,
                title = "Mesaj göndermek için Uzaktan bağlantıyı açın",
                subtitle = if (valet) "Vale modunda açılamaz."
                else "Mesajlar ve yanıtlar yalnız bağlantı açıkken iletilir; 3 saat sonra kendiliğinden kapanır.",
            ) {
                PillButton(
                    "Bağlantıyı aç", { carLink.setEnabled(true) }, primary = true, enabled = !valet,
                    modifier = Modifier.height(TouchTarget),
                )
            }
            else -> Composer(manager)
        }
    }
}

@Composable
private fun EmptyChat(modifier: Modifier) {
    val p = LocalApplePalette.current
    Column(modifier.widthIn(max = 560.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StatusGlyph(Icons.Rounded.ChatBubbleOutline, p.blue)
        Text("Henüz mesaj yok", style = textStyle(ChatTokens.BodyText, FontWeight.SemiBold, p.label), textAlign = TextAlign.Center)
        Text(
            "Bir sorun, istek ya da fikir yazın. Mesajla birlikte uygulamanın durumu ve isterseniz az önceki ekranın " +
                "görüntüsü de gider.",
            style = textStyle(ChatTokens.MetaText, FontWeight.Medium, p.secondaryLabel), textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun MessageList(messages: List<ChatMessage>, linkOn: Boolean, modifier: Modifier) {
    val state = rememberLazyListState()
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) state.animateScrollToItem(messages.size - 1) }
    BoxWithConstraints(modifier) {
        val maxBubble = minOf(maxWidth * ChatTokens.BubbleMaxFraction, ChatTokens.BubbleMaxWidth)
        LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 24.dp)) {
            itemsIndexed(messages, key = { _, m -> (if (m.fromOwner) "o:" else "d:") + m.id }) { i, m ->
                val prev = messages.getOrNull(i - 1)
                val next = messages.getOrNull(i + 1)
                val top = when {
                    prev == null -> 0.dp
                    prev.fromOwner != m.fromOwner -> ChatTokens.SenderGap
                    else -> ChatTokens.GroupGap
                }
                val showMeta = next == null || next.fromOwner != m.fromOwner || next.ts - m.ts > ChatTokens.MetaGapMs
                Bubble(m, showMeta, linkOn, maxBubble, Modifier.padding(top = top))
            }
        }
    }
}

@Composable
private fun Bubble(m: ChatMessage, showMeta: Boolean, linkOn: Boolean, maxWidth: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    val p = LocalApplePalette.current
    val own = m.fromOwner
    val r = ChatTokens.BubbleCorner
    val tail = ChatTokens.BubbleTailCorner
    val shape = if (own) RoundedCornerShape(r, r, tail, r) else RoundedCornerShape(r, r, r, tail)
    val fg = if (own) Color.White else p.label
    Column(modifier.fillMaxWidth(), horizontalAlignment = if (own) Alignment.End else Alignment.Start) {
        Column(
            Modifier.widthIn(max = maxWidth).clip(shape).background(if (own) p.blue else p.surfaceElevated)
                .padding(horizontal = ChatTokens.BubblePadH, vertical = ChatTokens.BubblePadV),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (own && m.attachScreenshot) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.PhotoCamera, null, tint = fg.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                    Text(
                        "Ekran: ${devChatScreenTitle(m.screenName)}",
                        style = textStyle(ChatTokens.MetaText, FontWeight.Medium, fg.copy(alpha = 0.8f)), maxLines = 1,
                    )
                }
            }
            Text(m.text, style = textStyle(ChatTokens.BodyText, FontWeight.Normal, fg))
        }
        if (showMeta) {
            val time = chatTime(m.ts)
            val (meta, color) = when {
                !own -> "Geliştirici · $time" to p.secondaryLabel
                m.delivery == ChatDelivery.SENT -> "$time · Gönderildi" to p.secondaryLabel
                linkOn -> "$time · Kuyrukta" to p.secondaryLabel
                // Kuyrukta ve bağlantı kapalı: bağlantı açılınca gider (turuncu = dikkat).
                else -> "$time · Kuyrukta, bağlantı açılınca gider" to p.orange
            }
            Text(
                meta, style = textStyle(ChatTokens.MetaText, FontWeight.Medium, color), maxLines = 1,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun InfoCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    action: (@Composable () -> Unit)? = null,
) {
    val p = LocalApplePalette.current
    Row(
        Modifier.fillMaxWidth().appleMaterial(p, 32.dp).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        IconTile(icon, tint, 52.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = textStyle(ChatTokens.BodyText, FontWeight.SemiBold, p.label), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = textStyle(ChatTokens.MetaText, FontWeight.Medium, p.secondaryLabel), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        action?.invoke()
    }
}

@Composable
private fun Composer(manager: DevChatManager) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    var draft by rememberSaveable { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    val shot by manager.pendingShot.collectAsStateWithLifecycle()
    val attach by manager.attachShot.collectAsStateWithLifecycle()

    val dictation = remember { DictationRecognizer(ctx) { t -> draft = if (draft.isBlank()) t else draft.trimEnd() + " " + t } }
    DisposableEffect(dictation) { onDispose { dictation.destroy() } }
    val dict by dictation.state.collectAsStateWithLifecycle()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) dictation.toggle() else dictation.reportError("Mikrofon izni yok")
    }
    LaunchedEffect(dict) { if (dict is DictationRecognizer.State.Error) { delay(4_000); dictation.clearError() } }
    LaunchedEffect(notice) { if (notice != null) { delay(4_000); notice = null } }

    fun send() {
        when (manager.send(draft)) {
            DevChatManager.SendResult.OK -> { draft = ""; notice = null }
            DevChatManager.SendResult.EMPTY -> Unit
            DevChatManager.SendResult.OFF -> notice = "Uzaktan bağlantı kapalı"
            DevChatManager.SendResult.UNAVAILABLE -> notice = "Uzaktan bağlantı ayarlanmadı"
            DevChatManager.SendResult.QUEUE_FAILED -> { draft = ""; notice = "Kaydedildi; bağlantı açılınca gönderilecek" }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Ek satırı: "Ekranı ekle" + küçük resim (kaldırılabilir) + dikte / bildirim metni.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val canAttach = shot != null
            val on = canAttach && attach
            Row(
                Modifier.height(SecondaryTouchTarget).clip(RoundedCornerShape(50))
                    .background(if (on) p.blue.copy(alpha = 0.16f) else p.fill)
                    .then(if (canAttach) Modifier.clickable { manager.setAttachShot(!attach) } else Modifier)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val c = when { on -> p.blue; canAttach -> p.label; else -> p.tertiaryLabel }
                Icon(Icons.Rounded.PhotoCamera, null, tint = c, modifier = Modifier.size(22.dp))
                Text(
                    if (canAttach) "Ekranı ekle" else "Ekran görüntüsü yok",
                    style = textStyle(ChatTokens.BodyText, FontWeight.SemiBold, c), maxLines = 1,
                )
            }
            val s = shot
            AnimatedVisibility(on && s != null, enter = fadeIn(), exit = fadeOut()) {
                if (s != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val bmp = remember(s) { runCatching { BitmapFactory.decodeByteArray(s.bytes, 0, s.bytes.size)?.asImageBitmap() }.getOrNull() }
                        if (bmp != null) {
                            Image(
                                bmp, contentDescription = "Eklenecek ekran: ${devChatScreenTitle(s.screen)}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(ChatTokens.ThumbWidth, ChatTokens.ThumbHeight).clip(RoundedCornerShape(ChatTokens.ThumbCorner)),
                            )
                        }
                        Text(devChatScreenTitle(s.screen), style = textStyle(ChatTokens.MetaText, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
                        RoundIconButton(Icons.Rounded.Close, "Eki kaldır", manager::removePendingShot, size = SecondaryTouchTarget)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            val status = when (val d = dict) {
                is DictationRecognizer.State.Listening -> (if (d.partial.isBlank()) "Dinliyor…" else "“${d.partial}”") to p.blue
                is DictationRecognizer.State.Error -> d.message to p.orange
                DictationRecognizer.State.Idle -> notice?.let { it to p.orange }
            }
            if (status != null) {
                Text(
                    status.first, style = textStyle(ChatTokens.MetaText, FontWeight.Medium, status.second),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 420.dp),
                )
            }
        }
        // Yazma satırı: alan + mikrofon + gönder (hepsi 64dp).
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CupertinoTextField(
                value = draft, onValueChange = { draft = it.take(DevChat.MAX_TEXT) },
                placeholder = "Geliştiriciye yazın…",
                modifier = Modifier.weight(1f), onSend = { send() },
            )
            if (dictation.available) {
                val listening = dict is DictationRecognizer.State.Listening
                RoundIconButton(
                    if (listening) Icons.Rounded.Mic else Icons.Rounded.MicNone,
                    if (listening) "Dinliyor, durdurmak için dokunun" else "Sesle yaz",
                    onClick = {
                        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                        if (granted || listening) dictation.toggle() else permission.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    filled = listening,
                )
            }
            RoundIconButton(Icons.Rounded.ArrowUpward, "Gönder", onClick = { send() }, filled = true, enabled = draft.isNotBlank())
        }
    }
}

/**
 * Uygulama içi yanıt şeridi (sistem bildirimi DEĞİL; POST_NOTIFICATIONS yok). Popup: ekran görüntüsüne girmez.
 * 12 sn sonra kendiliğinden kapanır. Vale modunda yöneticisi şeridi hiç doldurmaz.
 */
@Composable
fun DevChatBanner(manager: DevChatManager, onOpen: () -> Unit) {
    val msg by manager.banner.collectAsStateWithLifecycle()
    val m = msg ?: return
    val p = LocalApplePalette.current
    LaunchedEffect(m.id) { delay(12_000); manager.dismissBanner() }
    Popup(alignment = Alignment.TopCenter) {
        Row(
            Modifier.padding(top = 96.dp, start = 32.dp, end = 32.dp).widthIn(max = 880.dp)
                .appleMaterial(p, 28.dp).clickable { manager.dismissBanner(); onOpen() }
                .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            IconTile(Icons.Rounded.ChatBubble, p.blue, 44.dp)
            Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("GELİŞTİRİCİDEN YANIT", style = eyebrow(ChatTokens.MetaText, p.secondaryLabel), maxLines = 1)
                Text(m.text, style = textStyle(ChatTokens.BodyText, FontWeight.Medium, p.label), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            PillButton("Aç", { manager.dismissBanner(); onOpen() }, primary = true, modifier = Modifier.height(SecondaryTouchTarget))
            RoundIconButton(Icons.Rounded.Close, "Kapat", manager::dismissBanner, size = SecondaryTouchTarget)
        }
    }
}

/** CarLink çipinin yanındaki sohbet düğmesi (okunmamış yanıt varken; mavi rozet = sayı). */
@Composable
internal fun DevChatBubbleButton(unread: Int, onClick: () -> Unit) {
    val p = LocalApplePalette.current
    Box(Modifier.size(SecondaryTouchTarget)) {
        Box(
            Modifier.size(SecondaryTouchTarget).clip(CircleShape).background(Color(0xFF1C1C1E).copy(alpha = 0.92f)).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.ChatBubble, "Geliştirici yanıtları ($unread okunmamış)", tint = Color.White, modifier = Modifier.size(26.dp)) }
        Text(
            if (unread > 9) "9+" else unread.toString(),
            style = textStyle(ChatTokens.MetaText, FontWeight.SemiBold, Color.White), maxLines = 1, textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.TopEnd).widthIn(min = 24.dp).clip(RoundedCornerShape(50)).background(p.blue)
                .padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

private fun chatTime(ms: Long): String {
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = ms }
    val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) "HH:mm" else "d MMM HH:mm"
    return SimpleDateFormat(pattern, Locale("tr", "TR")).format(Date(ms))
}
