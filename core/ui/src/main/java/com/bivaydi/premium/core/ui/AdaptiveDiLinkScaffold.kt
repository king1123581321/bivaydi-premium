package com.bivaydi.premium.core.ui

import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
 * Yatay (16:9): solda 88dp sabit dock (spec: saat üstte, bağlantı noktaları, gezinme ortada, birincil eylem altta).
 * Dikey (9:16): altta dock. Ölçüler pencere yüksekliğinden [CarLayoutMetrics] ile hesaplanır ve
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
    content: @Composable (Modifier) -> Unit,
) {
    val tokens = LocalDiLinkTokens.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    BoxWithConstraints(Modifier.fillMaxSize().background(tokens.background)) {
        val m = remember(maxHeight) { CarLayoutMetrics.fromHeight(maxHeight) }
        OledBackdrop(Modifier.fillMaxSize())
        CompositionLocalProvider(LocalCarMetrics provides m) {
            if (landscape) {
                Row(Modifier.fillMaxSize().padding(m.gutter), horizontalArrangement = Arrangement.spacedBy(m.gutter)) {
                    SideDock(items, selectedId, onSelect, onHome, selectedId == HOME_ID, networkLabel, socPercent, m,
                        Modifier.width(m.dockWidth).fillMaxHeight(), dockAccessory)
                    content(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize().padding(m.gutter), verticalArrangement = Arrangement.spacedBy(m.gutter)) {
                    content(Modifier.weight(1f).fillMaxWidth())
                    BottomDock(items, selectedId, onSelect, onHome, selectedId == HOME_ID, m, Modifier.fillMaxWidth(), dockAccessory)
                }
            }
        }
    }
}

private const val HOME_ID = "home"

/** Dock zemini: SurfaceCard + 1dp BorderSubtle (gölge yok). */
private fun Modifier.dockSurface(m: CarLayoutMetrics): Modifier {
    val shape = RoundedCornerShape(m.cardCorner)
    return this.clip(shape).background(CarTokens.SurfaceCard).border(1.dp, CarTokens.BorderSubtle, shape)
}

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
) {
    val clock = rememberClockText()
    Column(
        modifier.dockSurface(m).padding(vertical = m.dockPadding, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Üst: saat (eşit genişlikli rakam, titremez) + bağlantı noktaları
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(clock, style = textStyle(20.sp, FontWeight.SemiBold, CarTokens.TextPrimary), maxLines = 1)
            ConnectionDots(networkLabel, socPercent)
        }
        // Orta: gezinme (≥56dp hedef); kompakt yükseklikte etiketsiz, gerekirse kaydırılır
        Column(
            Modifier.weight(1f, fill = false).padding(vertical = 8.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (m.compact) 6.dp else 10.dp),
        ) {
            items.forEach { item ->
                DockIcon(item, item.id == selectedId, showLabel = !m.compact, m = m) { onSelect(item.id) }
            }
        }
        // Alt: (varsa) dock eki + birincil eylem (64dp, AccentPrimary)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
) {
    val clock = rememberClockText()
    Row(
        modifier.dockSurface(m).padding(horizontal = m.dockPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(m.gutter),
    ) {
        HomeAction(homeSelected, onHome)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceEvenly) {
            items.forEach { item -> DockIcon(item, item.id == selectedId, showLabel = !m.compact, m = m) { onSelect(item.id) } }
        }
        accessory?.invoke()
        // Dikey ekranda kompakt durum: yalnız saat (dock'u kalabalıklaştırmaz)
        Text(clock, style = textStyle(20.sp, FontWeight.SemiBold, CarTokens.TextPrimary), maxLines = 1)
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

/** Ana ekran: dock'un birincil eylemi (64dp, mavi = etkileşim). */
@Composable
private fun HomeAction(selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(
        if (selected) CarTokens.AccentPrimary else CarTokens.SurfaceElevated, appleSpring(), label = "homeBg",
    )
    val fg by animateColorAsState(if (selected) Color.White else CarTokens.AccentPrimary, appleSpring(), label = "homeFg")
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier.size(TouchTarget).clip(shape).background(bg).border(1.dp, CarTokens.BorderSubtle, shape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Home, contentDescription = "Ana ekran", tint = fg, modifier = Modifier.size(30.dp)) }
}

/** Dock simgesi: 56dp hedef; etkin sekme SurfaceElevated + ince kenar + mavi simge (yay geçişi). */
@Composable
private fun DockIcon(item: DockItem, selected: Boolean, showLabel: Boolean, m: CarLayoutMetrics, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) CarTokens.SurfaceElevated else Color.Transparent, appleSpring(), label = "dockBg")
    val edge by animateColorAsState(if (selected) CarTokens.BorderSubtle else Color.Transparent, appleSpring(), label = "dockEdge")
    val fg by animateColorAsState(if (selected) CarTokens.AccentPrimary else CarTokens.TextSecondary, appleSpring(), label = "dockFg")
    val shape = RoundedCornerShape(m.innerCorner)
    Column(
        Modifier.width(72.dp).clip(RoundedCornerShape(m.innerCorner)).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(m.secondaryTarget).clip(shape).background(bg).border(1.dp, edge, shape),
            contentAlignment = Alignment.Center,
        ) { Icon(item.icon, contentDescription = item.label, tint = fg, modifier = Modifier.size(28.dp)) }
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
