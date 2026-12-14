package com.bivaydi.premium.core.ui

import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DockItem(val id: String, val label: String, val icon: ImageVector)

@Composable
fun rememberClockText(pattern: String = "HH:mm"): String {
    val fmt = remember(pattern) { SimpleDateFormat(pattern, Locale.getDefault()) }
    var now by remember { mutableStateOf(fmt.format(Date())) }
    LaunchedEffect(fmt) {
        while (true) {
            now = fmt.format(Date())
            delay(1_000)
        }
    }
    return now
}

/**
 * Yatay (16:9): solda/sağda 88dp sabit dock (spec: saat üstte, bağlantı noktaları, gezinme ortada, birincil eylem altta)
 * ya da üstte/altta yüzen çubuk. Dikey (9:16): altta (ya da üstte) dock. Ölçüler pencere yüksekliğinden [CarLayoutMetrics] ile hesaplanır ve
 * [LocalCarMetrics] ile içeriğe aktarılır (≤520dp → kompakt).
 * `MainActivity` configChanges ile yeniden oluşturulmadığı için yön değişiminde durum korunur.
 * Dock gece/gündüz her zaman katmanlı koyu sistemdedir (zemin de koyu; bkz. [OledBackdrop]).
 */
@Composable
fun AdaptiveDiLinkScaffold(
    items: List<DockItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onHome: () -> Unit,
    networkLabel: String,
    socPercent: Int?,
    /** İsteğe bağlı dock eki (ör. bas-konuş mikrofon düğmesi, 56dp); yan dock'ta Ana Ekran'ın üstünde, alt dock'ta saatin solunda. */
    dockAccessory: (@Composable () -> Unit)? = null,
    /**
     * Yatay: Sol/Sağ → 88dp yan kabuk, Üst/Alt → tam genişlikte yüzen çubuk. Dikey: Üst ya da Alt
     * (bkz. [DockPosition.effective]). İçerik payı her kenarda dock kadar; hiçbir ekran dock'un altında kalmaz.
     */
    dockPosition: DockPosition = DockPosition.Left,
    /** OLED zeminin üstüne, dock ve içeriğin altına tam ekran çizilen katman (ör. ana ekran duvar kâğıdı). */
    backdrop: (@Composable () -> Unit)? = null,
    /** Dock öğesine uzun basma (ör. "Yan yana aç": bölünmüş ekranda o içerikle açar). null → yalnız dokunma. */
    onLongSelect: ((String) -> Unit)? = null,
    /**
     * Dock öğelerinin hemen ardından ("Uygulamalar"ın sağı / altı) gelen ek düğme (ör. hızlı bellek temizliği).
     * Parametre: etiket gösterilsin mi; ikinci: sonuç kapsülünün yönü.
     */
    dockTrailing: (@Composable (showLabel: Boolean, pill: QuickCleanPill) -> Unit)? = null,
    /** Tam ekran içerik (ör. web "Tam ekran"): dock yayla çekilir, içerik kenardan kenara yayılır. Kompozisyon yuvası korunur. */
    dockHidden: Boolean = false,
    /**
     * Dock'un durum bölgesindeki rozet (ör. "Kilitler kapalı"): yan dock'ta saatin altında (dikey = true, iki satır),
     * alt dock'larda saatin yanında. İçeriğin üstüne binmez.
     */
    dockBadge: (@Composable (vertical: Boolean) -> Unit)? = null,
    content: @Composable (Modifier) -> Unit,
) {
    val tokens = LocalDiLinkTokens.current
    val hide by animateFloatAsState(if (dockHidden) 1f else 0f, appleSpring(), label = "dockHidden")
    val h = hide.coerceIn(0f, 1f)
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    BoxWithConstraints(Modifier.fillMaxSize().background(tokens.background)) {
        val m = remember(maxHeight) { CarLayoutMetrics.fromHeight(maxHeight) }
        OledBackdrop(Modifier.fillMaxSize())
        backdrop?.invoke()
        CompositionLocalProvider(LocalCarMetrics provides m) {
            if (landscape) {
                // Dört kenar arası geçiş: içerik aynı kompozisyon yuvasında kalır (harita/kamera yeniden açılmaz); yalnız
                // içerik payı yayla değişir, eski dock kendi kenarından kayarak çıkar, yenisi kendi kenarından girer.
                val pos = DockPosition.effective(dockPosition, landscape = true)
                val pL by animateFloatAsState(if (pos == DockPosition.Left) 1f else 0f, appleSpring(), label = "dockLeft")
                val pR by animateFloatAsState(if (pos == DockPosition.Right) 1f else 0f, appleSpring(), label = "dockRight")
                val pT by animateFloatAsState(if (pos == DockPosition.Top) 1f else 0f, appleSpring(), label = "dockTop")
                val pB by animateFloatAsState(if (pos == DockPosition.Bottom) 1f else 0f, appleSpring(), label = "dockBottom")
                val sideReserve = m.sideDockReserve
                val barReserve = m.floatingDockReserve
                val margin = DockTokens.FloatingMargin
                val e = DockInsets.landscape(
                    mapOf(
                        DockPosition.Left to pL, DockPosition.Right to pR,
                        DockPosition.Top to pT, DockPosition.Bottom to pB,
                    ),
                    gutter = m.gutter.value, sideReserve = sideReserve.value, barReserve = barReserve.value, hidden = h,
                )
                // İçerik kendi kutusunda: üst katmanlar (çip, rozet, kör nokta, sheet) bu kutuya göre konumlanır, dock'la çakışmaz.
                Box(
                    Modifier.fillMaxSize().padding(start = e.start.dp, top = e.top.dp, end = e.end.dp, bottom = e.bottom.dp),
                ) { content(Modifier.fillMaxSize()) }
                if (pL > 0f && h < 1f) {
                    SideDock(
                        items, selectedId, onSelect, onHome, selectedId == HOME_ID, networkLabel, socPercent, m,
                        Modifier.align(Alignment.CenterStart).padding(m.gutter).width(m.dockWidth).fillMaxHeight().graphicsLayer {
                            translationX = -sideReserve.toPx() * maxOf(1f - pL, h)
                            alpha = pL * (1f - h)
                        },
                        dockAccessory, onLongSelect, dockTrailing, dockBadge, pill = QuickCleanPill.End,
                    )
                }
                if (pR > 0f && h < 1f) {
                    SideDock(
                        items, selectedId, onSelect, onHome, selectedId == HOME_ID, networkLabel, socPercent, m,
                        Modifier.align(Alignment.CenterEnd).padding(m.gutter).width(m.dockWidth).fillMaxHeight().graphicsLayer {
                            translationX = sideReserve.toPx() * maxOf(1f - pR, h)
                            alpha = pR * (1f - h)
                        },
                        dockAccessory, onLongSelect, dockTrailing, dockBadge, pill = QuickCleanPill.Start,
                    )
                }
                if (pT > 0f && h < 1f) {
                    FloatingBarDock(
                        items, selectedId, onSelect, onHome, selectedId == HOME_ID, networkLabel, socPercent, m,
                        Modifier.align(Alignment.TopCenter)
                            .padding(start = margin, end = margin, top = margin)
                            .fillMaxWidth().height(m.floatingDockHeight)
                            .graphicsLayer {
                                translationY = -(m.floatingDockHeight + margin).toPx() * maxOf(1f - pT, h)
                                alpha = pT * (1f - h)
                            },
                        dockAccessory, onLongSelect, dockTrailing, dockBadge, pill = QuickCleanPill.Below,
                    )
                }
                if (pB > 0f && h < 1f) {
                    FloatingBarDock(
                        items, selectedId, onSelect, onHome, selectedId == HOME_ID, networkLabel, socPercent, m,
                        Modifier.align(Alignment.BottomCenter)
                            .padding(start = margin, end = margin, bottom = margin)
                            .fillMaxWidth().height(m.floatingDockHeight)
                            .graphicsLayer {
                                translationY = (m.floatingDockHeight + margin).toPx() * maxOf(1f - pB, h)
                                alpha = pB * (1f - h)
                            },
                        dockAccessory, onLongSelect, dockTrailing, dockBadge, pill = QuickCleanPill.Above,
                    )
                }
            } else {
                // Dikey: dock üstte ya da altta (Sol/Sağ seçiliyse altta; yan şerit 9:16'da içeriği fazla daraltır).
                val top = DockPosition.effective(dockPosition, landscape = false) == DockPosition.Top
                Column(Modifier.fillMaxSize().padding(lerp(m.gutter, 0.dp, h))) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = top && !dockHidden,
                        enter = androidx.compose.animation.expandVertically(appleSpring(), expandFrom = Alignment.Top) + androidx.compose.animation.fadeIn(appleSpring()),
                        exit = androidx.compose.animation.shrinkVertically(appleSpring(), shrinkTowards = Alignment.Top) + androidx.compose.animation.fadeOut(appleSpring()),
                    ) {
                        BottomDock(
                            items, selectedId, onSelect, onHome, selectedId == HOME_ID, m,
                            Modifier.padding(bottom = m.gutter).fillMaxWidth(), dockAccessory, onLongSelect, dockTrailing, dockBadge,
                            pill = QuickCleanPill.Below,
                        )
                    }
                    // İçerik ve üst katmanları tek kutuda: tam ekran katmanlar (ör. rozet) dock'u itip yerleşimi bozmaz.
                    Box(Modifier.weight(1f).fillMaxWidth()) { content(Modifier.fillMaxSize()) }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !top && !dockHidden,
                        enter = androidx.compose.animation.expandVertically(appleSpring()) + androidx.compose.animation.fadeIn(appleSpring()),
                        exit = androidx.compose.animation.shrinkVertically(appleSpring()) + androidx.compose.animation.fadeOut(appleSpring()),
                    ) {
                        BottomDock(
                            items, selectedId, onSelect, onHome, selectedId == HOME_ID, m,
                            Modifier.padding(top = m.gutter).fillMaxWidth(), dockAccessory, onLongSelect, dockTrailing, dockBadge,
                            pill = QuickCleanPill.Above,
                        )
                    }
                }
            }
        }
    }
}

private const val HOME_ID = "home"

/** Dock zemini: Liquid Glass "kalın" cam (gece/gündüz hep koyu katman; aracın çerçevesiyle bütünleşir). */
private fun Modifier.dockSurface(): Modifier =
    glass(ApplePalette.Dark, DockTokens.ShellCorner, GlassLevel.Thick, fill = DockTokens.ShellSurface)

private fun networkConnected(label: String) = label.isNotBlank() && label != "—" && label != "Bağlantı yok"

@Composable
private fun SideDock(
    items: List<DockItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onHome: () -> Unit,
    homeSelected: Boolean,
    networkLabel: String,
    socPercent: Int?,
    m: CarLayoutMetrics,
    modifier: Modifier,
    accessory: (@Composable () -> Unit)? = null,
    onLongSelect: ((String) -> Unit)? = null,
    trailing: (@Composable (Boolean, QuickCleanPill) -> Unit)? = null,
    badge: (@Composable (Boolean) -> Unit)? = null,
    /** Sonuç kapsülü içeriğe doğru: sol dock'ta sağa ([QuickCleanPill.End]), sağ dock'ta sola ([QuickCleanPill.Start]). */
    pill: QuickCleanPill = QuickCleanPill.End,
) {
    val clock = rememberClockText()
    Column(
        modifier.dockSurface().padding(vertical = m.dockPadding, horizontal = Space.S1),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Üst: saat (eşit genişlikli rakam, titremez) + bağlantı noktaları
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(clock, style = textStyle(20.sp, FontWeight.SemiBold, CarTokens.TextPrimary), maxLines = 1)
            ConnectionDots(networkLabel, socPercent)
            badge?.invoke(true)
        }
        // Orta: gezinme (≥56dp hedef). Etiketler yalnız TÜM öğeler etiketli sığıyorsa gösterilir (CarPlay kenar çubuğu
        // gibi simge dili); sığmazsa yarım kesik etiket yerine yalnız simgeler. Yine sığmazsa kaydırılır.
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().padding(vertical = Space.S1),
            contentAlignment = Alignment.Center,
        ) {
            val gap = if (m.compact) Space.S1 else DockTokens.SideGap
            val labeledItem = m.secondaryTarget + DockTokens.SideLabelHeight + gap
            val showLabels = !m.compact && labeledItem * items.size <= maxHeight + gap
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                items.forEach { item ->
                    DockIcon(item, item.id == selectedId, showLabel = showLabels, m = m, onLongClick = onLongSelect?.let { l -> { l(item.id) } }) { onSelect(item.id) }
                }
            }
        }
        // Alt: (varsa) dock eki + birincil eylem (64dp, AccentPrimary)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Listenin hemen ardı ("Uygulamalar"ın altı), kaydırma dışında: her zaman görünür. Etiketsiz (yer dar).
            CompositionLocalProvider(LocalApplePalette provides ApplePalette.Dark) { trailing?.invoke(false, pill) }
            accessory?.invoke()
            HomeAction(homeSelected, onHome)
        }
    }
}

@Composable
private fun BottomDock(
    items: List<DockItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onHome: () -> Unit,
    homeSelected: Boolean,
    m: CarLayoutMetrics,
    modifier: Modifier,
    accessory: (@Composable () -> Unit)? = null,
    onLongSelect: ((String) -> Unit)? = null,
    trailing: (@Composable (Boolean, QuickCleanPill) -> Unit)? = null,
    badge: (@Composable (Boolean) -> Unit)? = null,
    pill: QuickCleanPill = QuickCleanPill.Above,
) {
    val clock = rememberClockText()
    Row(
        modifier.dockSurface().padding(horizontal = m.dockPadding, vertical = Space.S1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(m.gutter),
    ) {
        HomeAction(homeSelected, onHome)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceEvenly) {
            // Eşit pay (en çok 72dp): 9:16'da 7 öğe de sığar, etiketler gerekirse kısaltılır.
            items.forEach { item ->
                DockIcon(
                    item, item.id == selectedId, showLabel = !m.compact, m = m, modifier = Modifier.weight(1f).widthIn(max = 72.dp),
                    onLongClick = onLongSelect?.let { l -> { l(item.id) } },
                ) {
                    onSelect(item.id)
                }
            }
        }
        CompositionLocalProvider(LocalApplePalette provides ApplePalette.Dark) { trailing?.invoke(!m.compact, pill) }
        accessory?.invoke()
        badge?.invoke(false)
        // Dikey ekranda kompakt durum: yalnız saat (dock'u kalabalıklaştırmaz)
        Text(clock, style = textStyle(20.sp, FontWeight.SemiBold, CarTokens.TextPrimary), maxLines = 1)
    }
}

/**
 * Yatay + "Alt" / "Üst": tam genişlikte yüzen cam çubuk (84/72dp, 24dp köşe, kenarlardan 12dp).
 * Solda saat (20sp tnum) + bağlantı noktası; ortada gezinme simgeleri (56dp hedef, gerçekten ortalı);
 * sağda dock eki (mikrofon) + Ana ekran (64dp, birincil). Dar genişlikte / kompakt yükseklikte etiketler gizlenir.
 */
@Composable
private fun FloatingBarDock(
    items: List<DockItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onHome: () -> Unit,
    homeSelected: Boolean,
    networkLabel: String,
    socPercent: Int?,
    m: CarLayoutMetrics,
    modifier: Modifier,
    accessory: (@Composable () -> Unit)? = null,
    onLongSelect: ((String) -> Unit)? = null,
    trailing: (@Composable (Boolean, QuickCleanPill) -> Unit)? = null,
    badge: (@Composable (Boolean) -> Unit)? = null,
    /** Alt çubukta kapsül yukarı, üst çubukta aşağı (içeriğe doğru) açılır. */
    pill: QuickCleanPill = QuickCleanPill.Above,
) {
    val clock = rememberClockText()
    BoxWithConstraints(
        modifier.glass(ApplePalette.Dark, DockTokens.FloatingCorner, GlassLevel.Thick, fill = DockTokens.FloatingSurface),
    ) {
        val labels = !m.compact && maxWidth >= DockTokens.LabelMinWidth
        Row(
            Modifier.fillMaxSize().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Sol ve sağ eşit ağırlıkta → simgeler tam ortada kalır.
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(clock, style = textStyle(20.sp, FontWeight.SemiBold, CarTokens.TextPrimary), maxLines = 1)
                ConnectionDots(networkLabel, socPercent)
                badge?.invoke(false)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (labels) 8.dp else 12.dp),
            ) {
                items.forEach { item ->
                    DockIcon(
                        item, item.id == selectedId, showLabel = labels, m = m,
                        modifier = Modifier.width(if (labels) DockTokens.LabeledItemWidth else m.secondaryTarget),
                        onLongClick = onLongSelect?.let { l -> { l(item.id) } },
                    ) { onSelect(item.id) }
                }
                // "Uygulamalar"ın sağındaki boşluk: hızlı bellek temizliği (sonuç kapsülü düğmenin üstünde).
                if (trailing != null) {
                    Box(Modifier.width(if (labels) DockTokens.LabeledItemWidth else m.secondaryTarget), contentAlignment = Alignment.Center) {
                        CompositionLocalProvider(LocalApplePalette provides ApplePalette.Dark) { trailing(labels, pill) }
                    }
                }
            }
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            ) {
                accessory?.invoke()
                HomeAction(homeSelected, onHome)
            }
        }
    }
}

/** Ağ noktası (yeşil = bağlı, gri = yok) + batarya yüzdesi (yalnız doğrulanmış veri). */
@Composable
private fun ConnectionDots(networkLabel: String, socPercent: Int?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatusDot(if (networkConnected(networkLabel)) CarTokens.AccentSuccess else CarTokens.TextSecondary.copy(alpha = 0.4f), 8.dp)
        if (socPercent != null) {
            val pct = socPercent.coerceIn(0, 100)
            val c = when {
                pct <= 10 -> DiLinkColors.Red
                pct <= 20 -> CarTokens.AccentWarning
                else -> CarTokens.TextSecondary
            }
            Text("$pct%", style = textStyle(MinLabelSize, FontWeight.Medium, c), maxLines = 1)
        }
    }
}

/**
 * Ana ekran: dock'un birincil eylemi (64dp). Seçiliyken etkin tuş stilinin birincil yüzeyi (mavi = etkileşim),
 * değilken ikincil yüzey + mavi simge; iki yüzey yayla çapraz geçer. Dock her zaman koyu katmanlı → koyu palet.
 */
@Composable
private fun HomeAction(selected: Boolean, onClick: () -> Unit) {
    CompositionLocalProvider(LocalApplePalette provides ApplePalette.Dark) {
        val sel by animateFloatAsState(if (selected) 1f else 0f, appleSpring(), label = "homeSel")
        val primary = rememberButtonTokens(ButtonRole.Primary)
        val secondary = rememberButtonTokens(ButtonRole.Secondary)
        val fg = androidx.compose.ui.graphics.lerp(
            if (secondary.accentContent) CarTokens.AccentPrimary else secondary.content, primary.content, sel,
        )
        val shape = ContinuousRoundedShape(18.dp)
        Box(
            Modifier.size(TouchTarget).styledButton(ButtonRole.Secondary, shape, onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (sel > 0.01f) Box(Modifier.matchParentSize().graphicsLayer { alpha = sel }.styledSurface(ButtonRole.Primary, shape))
            Icon(Icons.Rounded.Home, contentDescription = "Ana ekran", tint = fg, modifier = Modifier.size(30.dp))
        }
    }
}

/**
 * Dock simgesi: 56dp hedef; etkin sekme = tuş stilinin seçili yüzeyi (yayla belirir) + mavi simge.
 * Dokunma tüm sütunda (simge + etiket); basma tepkisi (0.94 + parlaklık) simge yüzeyinde.
 * [onLongClick] verilirse uzun basma "Yan yana aç" eylemidir (bölünmüş ekran).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockIcon(
    item: DockItem, selected: Boolean, showLabel: Boolean, m: CarLayoutMetrics,
    modifier: Modifier = Modifier.width(72.dp), onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) = CompositionLocalProvider(LocalApplePalette provides ApplePalette.Dark) {
    val sel by animateFloatAsState(if (selected) 1f else 0f, appleSpring(), label = "dockSel")
    val on = rememberButtonTokens(ButtonRole.Selected)
    val off = rememberButtonTokens(ButtonRole.Ghost)
    val fg by animateColorAsState(
        if (selected) (if (on.accentContent) CarTokens.AccentPrimary else on.content) else off.content,
        appleSpring(), label = "dockFg",
    )
    val shape = ContinuousRoundedShape(m.innerCorner)
    val source = remember { MutableInteractionSource() }
    Column(
        modifier.clip(shape).combinedClickable(
            interactionSource = source, indication = null,
            onLongClickLabel = if (onLongClick != null) "Yan yana aç" else null,
            onLongClick = onLongClick, onClick = onClick,
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(m.secondaryTarget).styledButton(ButtonRole.Ghost, shape, onClick = null, interactionSource = source),
            contentAlignment = Alignment.Center,
        ) {
            if (sel > 0.01f) Box(Modifier.matchParentSize().graphicsLayer { alpha = sel }.styledSurface(ButtonRole.Selected, shape))
            Icon(item.icon, contentDescription = item.label, tint = fg, modifier = Modifier.size(IconSize.Control))
        }
        if (showLabel) {
            Text(
                item.label,
                style = textStyle(m.labelSize, FontWeight.Medium, if (selected) CarTokens.TextPrimary else CarTokens.TextSecondary),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}
