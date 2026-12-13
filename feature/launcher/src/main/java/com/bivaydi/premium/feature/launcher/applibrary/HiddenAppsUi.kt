package com.bivaydi.premium.feature.launcher.applibrary

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backspace
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.AppLibraryTokens
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.ButtonRole
import com.bivaydi.premium.core.ui.ContinuousRoundedShape
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.GroupedSection
import com.bivaydi.premium.core.ui.IconTile
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.ModeTokens
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.StatusGlyph
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.styledButton
import com.bivaydi.premium.core.ui.textStyle

private val Tk = AppLibraryTokens

/** Ortak katman: karartılmış zemin + ortada cam kart (dokunuş zemine geçmez). */
@Composable
private fun Layer(p: ApplePalette, onClose: () -> Unit, maxWidth: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
    val shape = ContinuousRoundedShape(Tk.CardCorner + 8.dp)
    Box(
        Modifier.fillMaxSize().background(Tk.scrim(p))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.padding(Tk.ScreenEdge).widthIn(max = maxWidth).fillMaxWidth()
                .background(p.surface, shape).border(1.dp, Tk.glassEdge(p), shape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(Tk.ScreenEdge),
        ) { content() }
    }
}

// ------------------------------------------------------------------ PIN tuş takımı

/** 4–6 haneli PIN girişi (≥64dp tuşlar, noktalar). [onSubmit] true dönerse kapanır, false dönerse sallanmadan temizlenir. */
@Composable
fun PinPad(title: String, subtitle: String, onSubmit: (String) -> Boolean, onCancel: () -> Unit) {
    val p = LocalApplePalette.current
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        StatusGlyph(Icons.Rounded.Lock, p.blue, 64.dp)
        Text(title, style = textStyle(Tk.LargeText, FontWeight.SemiBold, p.label), textAlign = TextAlign.Center)
        Text(error ?: subtitle, style = textStyle(Tk.LabelText, FontWeight.Medium, if (error != null) p.red else p.secondaryLabel), textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(6) { i ->
                val on = i < pin.length
                Box(
                    Modifier.size(ModeTokens.PinDot).background(if (on) p.label else p.fill, CircleShape)
                        .then(if (i >= 4 && !on) Modifier.border(1.dp, p.separator, CircleShape) else Modifier),
                )
            }
        }
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "<")
        keys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { k ->
                    when (k) {
                        "" -> Box(Modifier.size(ModeTokens.PinKey))
                        "<" -> Box(
                            Modifier.size(ModeTokens.PinKey).styledButton(ButtonRole.Ghost, CircleShape, { pin = pin.dropLast(1); error = null }),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Backspace, "Sil", tint = p.label, modifier = Modifier.size(28.dp)) }
                        else -> Box(
                            Modifier.size(ModeTokens.PinKey).styledButton(ButtonRole.Secondary, CircleShape, {
                                if (pin.length < 6) { pin += k; error = null }
                            }),
                            contentAlignment = Alignment.Center,
                        ) { Text(k, style = displayNumber(Tk.LargeText * 1.4f, FontWeight.Medium, p.label)) }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton("Vazgeç", onCancel, modifier = Modifier.height(TouchTarget))
            PillButton("Tamam", {
                if (!PinHash.isValid(pin)) error = "PIN 4–6 rakam olmalı"
                else if (!onSubmit(pin)) { error = "PIN yanlış"; pin = "" }
            }, primary = true, enabled = pin.length >= 4, modifier = Modifier.height(TouchTarget))
        }
    }
}

// ------------------------------------------------------------------ gizli klasör

/**
 * Gizli klasör (Uygulama Arşivi başlığındaki kilit): PIN konmuşsa önce PIN sorar. İçeride gizli uygulamalar açılabilir
 * ya da "Göster" ile geri alınabilir. Klasör her kapanışta yeniden kilitlenir.
 */
@Composable
internal fun HiddenFolderSheet(p: ApplePalette, onClose: () -> Unit, onLaunch: (AppEntry) -> Unit) {
    val ctx = LocalContext.current
    val store = remember { HiddenAppsStore.get(ctx) }
    val hidden by store.hidden.collectAsState()
    val hasPin by store.hasPin.collectAsState()
    val all by AppLibraryRepository.allApps.collectAsState()
    var unlocked by remember { mutableStateOf(false) }
    val apps = remember(all, hidden) { Alphabet.sorted(HiddenApps.hiddenEntries(all.orEmpty(), hidden)) }

    Layer(p, onClose, if (hasPin && !unlocked) 520.dp else Tk.FolderMaxWidth) {
        if (hasPin && !unlocked) {
            PinPad("Gizli uygulamalar", "PIN'inizi girin", onSubmit = { pin -> store.verifyPin(pin).also { if (it) unlocked = true } }, onCancel = onClose)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Gizli uygulamalar", style = textStyle(Tk.LargeText, FontWeight.SemiBold, p.label))
                        Text(
                            "Yalnız bu başlatıcıda gizli; sistemde kurulu ve çalışır durumda kalır.",
                            style = textStyle(Tk.LabelText, FontWeight.Medium, p.secondaryLabel),
                        )
                    }
                    PillButton("Bitti", onClose, primary = true, modifier = Modifier.height(TouchTarget))
                }
                if (apps.isEmpty()) {
                    Text(
                        "Gizli uygulama yok. Bir uygulamaya uzun basıp \"Gizle\"yi seçin.",
                        style = textStyle(Tk.LabelText, FontWeight.Medium, p.secondaryLabel),
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(Tk.FolderCell),
                        modifier = Modifier.fillMaxWidth().height(420.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(apps, key = { it.packageName }) { a ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    Modifier.size(TouchTarget + 16.dp).styledButton(ButtonRole.Ghost, ContinuousRoundedShape.AppIcon, { onLaunch(a) }),
                                    contentAlignment = Alignment.Center,
                                ) { HiddenAppIcon(a, Tk.FolderIcon - 8.dp) }
                                Text(a.label, style = textStyle(Tk.LabelText, FontWeight.Medium, p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                PillButton("Göster", { store.setHidden(a.packageName, false) }, modifier = Modifier.height(TouchTarget))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HiddenAppIcon(app: AppEntry, size: androidx.compose.ui.unit.Dp) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bmp by produceState<ImageBitmap?>(AppIconCache.peek(app.packageName), app.packageName) {
        if (value == null) value = AppIconCache.load(ctx, app, px)
    }
    val b = bmp
    if (b != null) Image(b, app.label, Modifier.size(size)) else IconTile(Icons.Rounded.Lock, p.gray, size)
}

// ------------------------------------------------------------------ Ayarlar → Gizlilik

/** Ayarlar → Gizlilik: gizli uygulamalar listesi (göster/geri al) ve gizli klasör PIN'i. */
@Composable
fun HiddenAppsSettingsSection(modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val store = remember { HiddenAppsStore.get(ctx) }
    val hidden by store.hidden.collectAsState()
    val hasPin by store.hasPin.collectAsState()
    val all by AppLibraryRepository.allApps.collectAsState()
    LaunchedEffect(Unit) { AppLibraryRepository.refresh(ctx) }
    var pinStep by remember { mutableStateOf<PinStep?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    val entries = remember(all, hidden) { Alphabet.sorted(HiddenApps.hiddenEntries(all.orEmpty(), hidden)) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        GroupedSection(
            "Gizlilik · Gizli uygulamalar",
            footer = "Gizlenen uygulamalar Uygulama Arşivi'nde, aramada, ana ekranda ve son kullanılanlarda görünmez; " +
                "Arşiv'in başlığındaki kilitten açılır. Sistem listesine dokunulmaz, uygulama kaldırılmaz ya da devre dışı bırakılmaz.",
        ) {
            if (entries.isEmpty()) {
                GroupedRow("Gizli uygulama yok", subtitle = "Arşivde bir uygulamaya uzun basıp \"Gizle\"yi seçin", divider = false)
            }
            entries.forEachIndexed { i, a ->
                GroupedRow(
                    title = a.label, divider = i < entries.lastIndex,
                    trailing = { PillButton("Göster", { store.setHidden(a.packageName, false) }, modifier = Modifier.height(TouchTarget)) },
                )
            }
        }
        GroupedSection("Gizli klasör PIN'i", footer = status ?: "PIN bu cihazda yalnız tuzlu özet olarak saklanır. Unutulursa uygulama verisi silinince sıfırlanır.") {
            if (hasPin) {
                GroupedRow("PIN'i değiştir", icon = Icons.Rounded.Lock, iconTint = p.blue, onClick = { pinStep = PinStep.Verify(next = PinStep.New) })
                GroupedRow("PIN'i kaldır", divider = false, onClick = { pinStep = PinStep.Verify(next = null) })
            } else {
                GroupedRow("PIN koy (4–6 hane)", icon = Icons.Rounded.Lock, iconTint = p.blue, divider = false, onClick = { pinStep = PinStep.New })
            }
        }
    }

    val step = pinStep
    if (step != null) {
        // Ayarlar kaydırılan bir sütun: PIN tuş takımı ayrı pencerede (tam ekran katman) açılır.
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { pinStep = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) { Layer(p, { pinStep = null }, 520.dp) {
            when (step) {
                is PinStep.Verify -> PinPad("Geçerli PIN", "Devam etmek için mevcut PIN'i girin", onSubmit = { pin ->
                    store.verifyPin(pin).also { ok ->
                        if (ok) {
                            if (step.next == null) { store.clearPin(); status = "PIN kaldırıldı."; pinStep = null } else pinStep = step.next
                        }
                    }
                }, onCancel = { pinStep = null })
                PinStep.New -> PinPad("Yeni PIN", "4–6 rakam seçin", onSubmit = { pin -> pinStep = PinStep.Confirm(pin); true }, onCancel = { pinStep = null })
                is PinStep.Confirm -> PinPad("PIN'i yeniden girin", "Onaylamak için aynı PIN", onSubmit = { pin ->
                    (pin == step.first).also { same ->
                        if (same) { store.setPin(pin); status = "PIN kaydedildi."; pinStep = null }
                    }
                }, onCancel = { pinStep = null })
            }
        } }
    }
}

private sealed interface PinStep {
    data class Verify(val next: PinStep?) : PinStep
    data object New : PinStep
    data class Confirm(val first: String) : PinStep
}

// ------------------------------------------------------------------ AirPlay bilgi sayfası

/** AirPlay kutucuğu, cihazda alıcı uygulaması yoksa: ne olduğunu ve ne yapılacağını anlatan sayfa. */
@Composable
internal fun AirPlayInfoSheet(p: ApplePalette, onClose: () -> Unit) {
    Layer(p, onClose, 640.dp) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StatusGlyph(Icons.Rounded.Cast, p.blue, 88.dp)
            Text("AirPlay alıcı uygulaması kurulu değil", style = textStyle(Tk.LargeText, FontWeight.SemiBold, p.label), textAlign = TextAlign.Center)
            Text(
                "iPhone ekranını ya da sesini bu ekrana AirPlay ile göndermek için araca bir AirPlay alıcı uygulaması " +
                    "(ör. AirScreen, AirReceiver) kurun. Kurulduğunda bu kutucuk onu doğrudan açar.",
                style = textStyle(Tk.LabelText, FontWeight.Medium, p.secondaryLabel), textAlign = TextAlign.Center,
            )
            Text(
                "BIVAYDI AIRPLAY PROTOKOLÜNÜ KENDİSİ UYGULAMAZ · CARPLAY İÇİN DIPLAY KULLANILIR",
                style = eyebrow(Tk.BadgeText, p.tertiaryLabel), textAlign = TextAlign.Center,
            )
            PillButton("Tamam", onClose, primary = true, modifier = Modifier.height(TouchTarget).width(200.dp))
        }
    }
}
