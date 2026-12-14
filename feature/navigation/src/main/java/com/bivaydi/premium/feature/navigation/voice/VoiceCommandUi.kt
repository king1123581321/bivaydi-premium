package com.bivaydi.premium.feature.navigation.voice

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicNone
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import com.bivaydi.premium.core.ui.CupertinoSwitch
import com.bivaydi.premium.core.ui.DiLinkColors
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.SecondaryTouchTarget
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.appleSpring
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.GpsSample
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import kotlinx.coroutines.delay

/**
 * Bas-konuş mikrofon düğmesi (+ yanında kısa geri bildirim baloncuğu). Ayar "Sesli komut (deneysel)" kapalıysa
 * ya da cihazda konuşma tanıma servisi yoksa HİÇ çizilmez. Mikrofon izni yalnız ilk dokunuşta istenir.
 * Sürekli dinleme yoktur: her dokunuş tek bir söz dinler; dinlerken tekrar dokunmak iptal eder.
 */
/**
 * Geri bildirim baloncuğunun yeri: düğmenin yanında (satır içi), üstünde (alt dock), altında (üst dock),
 * sağında (sol dock) ya da solunda (sağ dock). Baloncuk her zaman içeriğe doğru açılır.
 */
enum class VoiceBubblePlacement { Inline, Above, Below, End, Start }

/** Baloncuğu düğmenin üstüne / sağına koyar, pencereden taşırmaz (dock'un yerleşimini itmez). */
private class VoiceBubblePosition(private val placement: VoiceBubblePlacement, private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val maxY = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
        return when (placement) {
            VoiceBubblePlacement.End -> IntOffset(
                (anchorBounds.right + gapPx).coerceIn(0, maxX),
                (anchorBounds.center.y - popupContentSize.height / 2).coerceIn(0, maxY),
            )
            VoiceBubblePlacement.Start -> IntOffset(
                (anchorBounds.left - gapPx - popupContentSize.width).coerceIn(0, maxX),
                (anchorBounds.center.y - popupContentSize.height / 2).coerceIn(0, maxY),
            )
            VoiceBubblePlacement.Below -> IntOffset(
                (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, maxX),
                (anchorBounds.bottom + gapPx).coerceIn(0, maxY),
            )
            VoiceBubblePlacement.Above, VoiceBubblePlacement.Inline -> IntOffset(
                (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, maxX),
                (anchorBounds.top - gapPx - popupContentSize.height).coerceIn(0, maxY),
            )
        }
    }
}

@Composable
fun VoiceCommandButton(
    actions: VoiceActions,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = SecondaryTouchTarget,
    bubble: VoiceBubblePlacement = VoiceBubblePlacement.Inline,
) {
    if (!enabled) return
    val ctx = LocalContext.current
    val controller = remember(actions) { VoiceCommandController(ctx, actions) }
    DisposableEffect(controller) { onDispose { controller.destroy() } }
    if (!controller.available) return
    val state by controller.state.collectAsState()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) controller.listenOnce() else controller.reportError("Mikrofon izni verilmedi")
    }
    LaunchedEffect(state) {
        if (state is VoiceUiState.Done || state is VoiceUiState.Error) {
            delay(4_000)
            controller.clearFeedback()
        }
    }
    val listening = state == VoiceUiState.Listening || state == VoiceUiState.Thinking
    // Apple dili: dock düğmeleriyle aynı yüzey (SurfaceElevated + 1dp kenar); dinlerken mavi (etkileşim).
    val p = LocalApplePalette.current
    val shape = RoundedCornerShape(LocalCarMetrics.current.innerCorner)
    val bg by animateColorAsState(if (listening) p.blue else p.surfaceElevated, appleSpring(), label = "micBg")
    val text = when (val s = state) {
        VoiceUiState.Listening -> "Dinliyor…"
        VoiceUiState.Thinking -> "Anlaşılıyor…"
        is VoiceUiState.Done -> if (s.feedback.heard.isBlank()) s.feedback.reply else "“${s.feedback.heard}” · ${s.feedback.reply}"
        is VoiceUiState.Error -> s.message
        VoiceUiState.Idle -> null
    }
    val warn = state is VoiceUiState.Error || (state as? VoiceUiState.Done)?.feedback?.ok == false
    val bubbleText: @Composable () -> Unit = {
        Text(
            text.orEmpty(), style = textStyle(MinLabelSize, FontWeight.Medium, if (warn) p.orange else p.label),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 360.dp).appleMaterial(p, 22.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
    val gap = with(LocalDensity.current) { 12.dp.roundToPx() }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.size(size).clip(shape).background(bg).border(1.dp, if (listening) p.blue else p.border, shape)
                .clickable {
                    val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (granted) controller.listenOnce() else permission.launch(Manifest.permission.RECORD_AUDIO)
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (listening) Icons.Rounded.Mic else Icons.Rounded.MicNone,
                contentDescription = if (listening) "Dinliyor, iptal için dokunun" else "Sesli komut",
                tint = if (listening) Color.White else p.label,
                modifier = Modifier.size(26.dp),
            )
            // Dock'ta: baloncuk düğmenin üstünde/sağında açılır; dock yerleşimini itmez.
            if (text != null && bubble != VoiceBubblePlacement.Inline) {
                Popup(popupPositionProvider = remember(bubble, gap) { VoiceBubblePosition(bubble, gap) }) { bubbleText() }
            }
        }
        if (text != null && bubble == VoiceBubblePlacement.Inline) bubbleText()
    }
}

/**
 * Ayarlar bölümü: "Sesli komut (deneysel)" anahtarı (varsayılan KAPALI) + Ev/İş kayıtlı yerleri
 * ("Buradayım" ile o anki GPS konumu ya da elle "enlem, boylam"). Klimanın sesle ayarlanmadığını açıklar.
 */
@Composable
fun VoiceCommandSettings(settings: AppSettings, currentGps: () -> GpsSample?, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val on by settings.voiceCommandsEnabled.collectAsState()
    val home by settings.homePlace.collectAsState()
    val work by settings.workPlace.collectAsState()
    val available = remember { runCatching { android.speech.SpeechRecognizer.isRecognitionAvailable(ctx) }.getOrDefault(false) }
    GroupedSection(
        header = "Sesli komut (deneysel)",
        footer = buildString {
            append("Yalnız mikrofon düğmesine basınca bir söz dinlenir; sürekli dinleme yok. ")
            append("Komutlar: müziği durdur/oynat, sonraki, önceki, eve git, işe git, AR aç, harita, kadran, “Ahmet'i ara”, son aramalar, rehberi aç. ")
            append("Klima sesle ayarlanmaz; araç kendi ekranından ayarlanır.")
            if (!available) append("\nBu cihazda konuşma tanıma servisi bulunamadı: düğme gizli kalır.")
            else append("\nÇevrimdışı çalışması için sistemde Türkçe çevrimdışı konuşma paketi kurulu olmalı.")
        },
        modifier = modifier,
    ) {
        GroupedRow(
            title = "Sesli komut",
            subtitle = if (available) "Bas-konuş mikrofon düğmesi" else "Konuşma tanıma servisi yok",
            trailing = { CupertinoSwitch(on, settings::setVoiceCommandsEnabled, enabled = available) },
        )
        PlaceRow(PlaceKind.HOME, home, settings::setHomePlace, currentGps, divider = true)
        PlaceRow(PlaceKind.WORK, work, settings::setWorkPlace, currentGps, divider = false)
    }
}

@Composable
private fun PlaceRow(kind: PlaceKind, stored: String, save: (String) -> Unit, currentGps: () -> GpsSample?, divider: Boolean) {
    var editing by remember { mutableStateOf(false) }
    var text by remember(stored) { mutableStateOf(stored) }
    val place = SavedPlace.parse(stored)
    GroupedRow(
        title = kind.label,
        icon = if (kind == PlaceKind.HOME) Icons.Rounded.Home else Icons.Rounded.Work,
        iconTint = if (kind == PlaceKind.HOME) DiLinkColors.Green else DiLinkColors.Indigo,
        subtitle = place?.let { "%.5f, %.5f".format(java.util.Locale.US, it.latitude, it.longitude) } ?: "Kayıtlı değil",
        divider = divider && !editing,
        trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton("Buradayım", onClick = {
                    currentGps()?.let { g -> save(SavedPlace(g.latitude, g.longitude).format()) }
                }, enabled = currentGps() != null)
                PillButton(if (editing) "Kapat" else "Düzenle", onClick = { editing = !editing })
                if (place != null) PillButton("Sil", onClick = { save("") }, tint = DiLinkColors.Red)
            }
        },
    )
    if (editing) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                label = { Text("enlem, boylam (ör. 41.0151, 28.9795)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                isError = text.isNotBlank() && SavedPlace.parse(text) == null,
                modifier = Modifier.weight(1f),
            )
            PillButton("Kaydet", onClick = {
                SavedPlace.parse(text)?.let { save(it.format()); editing = false }
            }, primary = true, enabled = SavedPlace.parse(text) != null)
        }
    }
}
