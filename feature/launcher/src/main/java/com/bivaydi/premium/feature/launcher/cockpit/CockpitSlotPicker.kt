package com.bivaydi.premium.feature.launcher.cockpit

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.AppLibraryTokens
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.CockpitSlotTokens
import com.bivaydi.premium.core.ui.ContinuousRoundedShape
import com.bivaydi.premium.core.ui.IconTile
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.StatusGlyph
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.feature.launcher.applibrary.AppEntry
import com.bivaydi.premium.feature.launcher.applibrary.AppIconCache
import com.bivaydi.premium.feature.launcher.applibrary.AppLibraryRepository

/**
 * Yuvaya basılı tutma: içerik (WebView, harita, kamera) dokunuşu kendisi işlese de ilk geçişte (Initial) izlenir, tüketilmez.
 * [CockpitSlotTokens.LongPressMs] boyunca parmak kaymadan basılı kalırsa [onLongPress]; o hareketin geri kalanı tüketilir
 * (alttaki içerik onu tıklama saymaz).
 */
internal fun Modifier.slotLongPress(onLongPress: (() -> Unit)?): Modifier {
    if (onLongPress == null) return this
    return this.pointerInput(onLongPress) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val slop = viewConfiguration.touchSlop
            val cancelled = withTimeoutOrNull(CockpitSlotTokens.LongPressMs) {
                var c = false
                while (!c) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val ch = ev.changes.firstOrNull { it.id == down.id }
                    c = ch == null || !ch.pressed || ev.changes.size > 1 ||
                        (ch.position - down.position).getDistance() > slop
                }
                c
            }
            if (cancelled == null) {
                onLongPress()
                do {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    ev.changes.forEach { it.consume() }
                } while (ev.changes.any { it.pressed })
            }
        }
    }
}

private data class SlotOption(val slot: CockpitSlot, val icon: ImageVector, val tint: Color, val subtitle: String)

private fun options(p: ApplePalette): List<SlotOption> = listOf(
    SlotOption(CockpitSlot.MAP, Icons.Rounded.Map, p.teal, "Rota ve konum"),
    SlotOption(CockpitSlot.DRIVE, Icons.Rounded.DirectionsCar, p.blue, "Şeritler, öndeki araç, kör nokta"),
    SlotOption(CockpitSlot.DIPLAY, Icons.Rounded.CastConnected, p.green, "Canlı CarPlay haritası ya da DiPlay kısayolu"),
    SlotOption(CockpitSlot.IPTV, Icons.Rounded.LiveTv, p.indigo, "Küçük oynatıcı · video yalnız P'de"),
    SlotOption(CockpitSlot.BROWSER, Icons.Rounded.Public, p.blue, "Son açık sekme"),
    SlotOption(CockpitSlot.MEDIA, Icons.Rounded.MusicNote, p.pink, "Şimdi çalınan"),
    SlotOption(CockpitSlot.SCENE, Icons.Rounded.ViewInAr, p.indigo, "Çevredeki araçlar · tahmini"),
    SlotOption(CockpitSlot.CAMERA, Icons.Rounded.Videocam, p.gray, "Ön kamera · kayıt yok"),
)

/**
 * Yuva seçici sayfası (iOS sayfa dili): üstte yuvanın adı, yerleşik içerikler (IconTile + ad + açıklama), altında yüklü
 * uygulamalar. Seçili olan mavi halka + onay işaretiyle. Dışına dokununca ya da "Bitti" ile kapanır.
 */
@Composable
internal fun BoxScope.CockpitSlotPicker(
    p: ApplePalette,
    position: CockpitSlotPosition,
    current: CockpitSlot,
    onPick: (CockpitSlot) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val apps by AppLibraryRepository.apps.collectAsState()
    LaunchedEffect(Unit) { if (AppLibraryRepository.apps.value == null) AppLibraryRepository.refresh(ctx) }
    Box(
        Modifier.matchParentSize().background(AppLibraryTokens.scrim(p))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    )
    Column(
        Modifier.align(Alignment.Center).widthIn(max = CockpitSlotTokens.SheetMaxWidth).fillMaxWidth()
            .padding(CockpitSlotTokens.SheetPadding)
            .appleMaterial(p, CockpitSlotTokens.SheetCorner)
            // Sayfanın içine dokunmak kapatmaz.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .padding(CockpitSlotTokens.SheetPadding),
        verticalArrangement = Arrangement.spacedBy(CockpitSlotTokens.OptionGap),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (position == CockpitSlotPosition.LEFT) "SOL KART" else "SAĞ ALAN",
                    style = eyebrow(MinLabelSize, p.secondaryLabel), maxLines = 1,
                )
                Text(
                    "Burada ne görünsün?", style = textStyle(CockpitSlotTokens.HeadlineText, FontWeight.SemiBold, p.label), maxLines = 1,
                )
            }
            PillButton("Bitti", onDismiss, primary = true, modifier = Modifier.height(TouchTarget))
        }
        val opts = remember(p) { options(p) }
        val appList = apps.orEmpty().filter { !it.isWeb }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(CockpitSlotTokens.AppCell),
            horizontalArrangement = Arrangement.spacedBy(CockpitSlotTokens.OptionGap),
            verticalArrangement = Arrangement.spacedBy(CockpitSlotTokens.OptionGap),
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
        ) {
            items(opts, key = { it.slot.encode() }, span = { GridItemSpan(minOf(2, maxLineSpan)) }) { o ->
                OptionTile(p, o, selected = current == o.slot) { onPick(o.slot) }
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "apps-header") {
                Column(Modifier.padding(top = 8.dp)) {
                    Text("UYGULAMALAR", style = eyebrow(MinLabelSize, p.secondaryLabel), maxLines = 1)
                    Text(
                        "Android 12'de başka bir uygulama bu yuvanın içine gömülemez: yuva simgesini, adını ve \"Aç\" düğmesini gösterir.",
                        style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel), maxLines = 2,
                    )
                }
            }
            items(appList, key = { "app:" + it.packageName }) { app ->
                val slot = CockpitSlot.app(app.packageName)
                AppOption(p, app, selected = current == slot) { onPick(slot) }
            }
        }
    }
}

@Composable
private fun OptionTile(p: ApplePalette, o: SlotOption, selected: Boolean, onClick: () -> Unit) {
    val shape = ContinuousRoundedShape(LocalCarMetrics.current.innerCorner)
    Row(
        Modifier.fillMaxWidth().height(CockpitSlotTokens.OptionHeight).clip(shape).background(p.surfaceElevated)
            .border(if (selected) 2.dp else 1.dp, if (selected) p.blue else p.border, shape)
            .clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconTile(o.icon, o.tint, CockpitSlotTokens.OptionIcon)
        Column(Modifier.weight(1f)) {
            Text(
                CockpitSlots.title(o.slot), style = textStyle(CockpitSlotTokens.TitleText, FontWeight.SemiBold, p.label),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(o.subtitle, style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(Icons.Rounded.Check, "Seçili", tint = p.blue, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun AppOption(p: ApplePalette, app: AppEntry, selected: Boolean, onClick: () -> Unit) {
    val shape = ContinuousRoundedShape(LocalCarMetrics.current.innerCorner)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .then(if (selected) Modifier.background(p.blue.copy(alpha = 0.14f)).border(2.dp, p.blue, shape) else Modifier)
            .clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppIconImage(p, app, CockpitSlotTokens.AppIcon)
        Text(
            app.label, style = textStyle(MinLabelSize, FontWeight.Medium, p.label), maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun AppIconImage(p: ApplePalette, app: AppEntry, size: androidx.compose.ui.unit.Dp) {
    val ctx = LocalContext.current
    val px = with(LocalDensity.current) { AppLibraryTokens.IconRenderSize.roundToPx() }
    val img by produceState<ImageBitmap?>(AppIconCache.peek(app.packageName), app.packageName, px) {
        if (value == null) value = AppIconCache.load(ctx, app, px)
    }
    val bmp = img
    if (bmp != null) Image(bmp, contentDescription = null, modifier = Modifier.size(size))
    else Box(Modifier.size(size).clip(ContinuousRoundedShape(size * 0.24f)).background(p.surfaceElevated))
}

/**
 * Yüklü uygulamanın kısayol kartı (yuvada). Android 12'de başka bir uygulamanın penceresi bu yuvanın içine gömülemez:
 * simge + ad + "Aç" (uygulamayı tam ekran açar). Uygulama kaldırılmışsa sakin bir açıklama.
 */
@Composable
internal fun CockpitAppCard(p: ApplePalette, packageName: String?, modifier: Modifier) {
    val ctx = LocalContext.current
    val m = LocalCarMetrics.current
    val all by AppLibraryRepository.allApps.collectAsState()
    LaunchedEffect(Unit) { if (AppLibraryRepository.allApps.value == null) AppLibraryRepository.refresh(ctx) }
    val app = all?.firstOrNull { it.packageName == packageName }
    Column(
        modifier.background(p.surface).padding(m.cardPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(m.gutter, Alignment.CenterVertically),
    ) {
        if (app != null) {
            AppIconImage(p, app, CockpitSlotTokens.CardIcon)
            Text(
                app.label, style = textStyle(CockpitSlotTokens.HeadlineText, FontWeight.SemiBold, p.label),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            PillButton("Aç", { AppLibraryRepository.launch(ctx, app) }, primary = true, modifier = Modifier.height(TouchTarget))
            Text(
                "Uygulama tam ekran açılır · değiştirmek için basılı tutun",
                style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel), maxLines = 2, textAlign = TextAlign.Center,
            )
        } else {
            StatusGlyph(Icons.Rounded.Widgets, p.gray, CockpitSlotTokens.CardIcon)
            Text(
                if (all == null) "Uygulamalar yükleniyor" else "Uygulama bulunamadı",
                style = textStyle(CockpitSlotTokens.HeadlineText, FontWeight.SemiBold, p.label), maxLines = 1,
            )
            if (all != null) {
                Text(
                    "Kaldırılmış olabilir · başka içerik seçmek için basılı tutun",
                    style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel), maxLines = 2, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Sağlayıcısı olmayan içerik (ör. önizleme / test): boş yuva yerine açıklama. */
@Composable
internal fun CockpitSlotUnavailable(p: ApplePalette, slot: CockpitSlot, modifier: Modifier) {
    val m = LocalCarMetrics.current
    Column(
        modifier.background(p.surface).padding(m.cardPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(m.gutter, Alignment.CenterVertically),
    ) {
        StatusGlyph(Icons.Rounded.Widgets, p.gray, CockpitSlotTokens.CardIcon)
        Text(CockpitSlots.title(slot), style = textStyle(CockpitSlotTokens.HeadlineText, FontWeight.SemiBold, p.label), maxLines = 1)
        Text(
            "Bu içerik burada şu an gösterilemiyor · başka içerik seçmek için basılı tutun",
            style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel), maxLines = 2, textAlign = TextAlign.Center,
        )
    }
}

/**
 * CarPlay (DiPlay) yuvasının yedeği: DiPlay'in gömülü canlı haritası (EMBED_MAP) yoksa ya da akmıyorsa gösterilir.
 * DiPlay kuruluysa "DiPlay'i aç" (CarPlay tam ekran DiPlay'de); değilse yalnız açıklama. DiPlay'e komut gönderilmez.
 */
@Composable
fun CockpitDiPlayCard(p: ApplePalette, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val m = LocalCarMetrics.current
    val launch = remember { CockpitLaunchers.launchIntentFor(ctx, com.bivaydi.premium.feature.launcher.ProjectionResolver.DIPLAY_PACKAGE) }
    Column(
        modifier.background(p.surface).padding(m.cardPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(m.gutter, Alignment.CenterVertically),
    ) {
        StatusGlyph(Icons.Rounded.CastConnected, p.green, CockpitSlotTokens.CardIcon)
        Text("CarPlay", style = textStyle(CockpitSlotTokens.HeadlineText, FontWeight.SemiBold, p.label), maxLines = 1)
        Text(
            if (launch != null) "iPhone bağlanıp DiPlay haritayı paylaşınca canlı CarPlay haritası burada görünür."
            else "DiPlay kurulu değil · CarPlay görüntüsünü DiPlay alır.",
            style = textStyle(MinLabelSize, FontWeight.Normal, p.secondaryLabel), maxLines = 3, textAlign = TextAlign.Center,
        )
        if (launch != null) {
            PillButton("DiPlay'i aç", { CockpitLaunchers.start(ctx, launch) }, primary = true, modifier = Modifier.height(TouchTarget))
        }
    }
}
