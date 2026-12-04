package com.bivaydi.premium.core.ui

import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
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
 * Yatay (16:9): solda dikey cam dock. Dikey (9:16): altta cam dock.
 * `MainActivity` configChanges ile yeniden oluşturulmadığı için yön değişiminde durum korunur.
 */
@Composable
fun AdaptiveDiLinkScaffold(
    items: List<DockItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onHome: () -> Unit,
    networkLabel: String,
    socPercent: Int?,
    content: @Composable (Modifier) -> Unit,
) {
    val tokens = LocalDiLinkTokens.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Box(Modifier.fillMaxSize().background(tokens.background)) {
        OledBackdrop(Modifier.fillMaxSize())
        if (landscape) {
            Row(Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassDock(
                    vertical = true, items = items, selectedId = selectedId, onSelect = onSelect,
                    onHome = onHome, networkLabel = networkLabel, socPercent = socPercent,
                    modifier = Modifier.width(104.dp).fillMaxHeight(),
                )
                content(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                content(Modifier.weight(1f).fillMaxWidth())
                GlassDock(
                    vertical = false, items = items, selectedId = selectedId, onSelect = onSelect,
                    onHome = onHome, networkLabel = networkLabel, socPercent = socPercent,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun GlassDock(
    vertical: Boolean,
    items: List<DockItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onHome: () -> Unit,
    networkLabel: String,
    socPercent: Int?,
    modifier: Modifier,
) {
    val t = LocalDiLinkTokens.current
    val clock = rememberClockText()
    val base = modifier
        .liquidGlass(t.corner, t.card, t.cardAlpha)
        .padding(10.dp)

    val status: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(clock, style = TabularDigits, fontSize = 24.sp, color = DiLinkColors.TextPrimary)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(networkLabel, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = DiLinkColors.TextSecondary)
                if (socPercent != null) BatteryGlyph(socPercent)
            }
        }
    }
    val icons: @Composable () -> Unit = {
        items.forEach { item ->
            DockIcon(item, item.id == selectedId) { onSelect(item.id) }
        }
    }
    val home: @Composable () -> Unit = {
        Box(
            Modifier.size(56.dp).liquidGlass(18.dp, DiLinkColors.Track, 0.9f).clickable(onClick = onHome),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Apps, contentDescription = "Ana ekran", tint = DiLinkColors.TextPrimary) }
    }

    if (vertical) {
        Column(base, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            status()
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { icons() }
            home()
        }
    } else {
        Row(base, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            home()
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceEvenly) { icons() }
            // Dikey ekranda kompakt durum: yalnız saat (dock'u kalabalıklaştırmaz)
            Text(clock, style = TabularDigits, fontSize = 20.sp, color = DiLinkColors.TextPrimary, modifier = Modifier.padding(horizontal = 6.dp))
        }
    }
}

/** Küçük pil simgesi + yüzde (CarPlay durum çubuğu gibi). */
@Composable
private fun BatteryGlyph(percent: Int) {
    val p = percent.coerceIn(0, 100)
    val fill = when {
        p <= 15 -> DiLinkColors.Red
        p <= 30 -> DiLinkColors.Orange
        else -> DiLinkColors.Green
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("$p%", style = TabularDigits, fontSize = 11.sp, color = DiLinkColors.TextSecondary)
        Canvas(Modifier.size(width = 20.dp, height = 10.dp)) {
            val body = Size(size.width - 2.dp.toPx(), size.height)
            drawRoundRect(
                color = DiLinkColors.TextSecondary, size = body,
                cornerRadius = CornerRadius(2.5.dp.toPx()), style = Stroke(1.dp.toPx()),
            )
            val inset = 1.8.dp.toPx()
            drawRoundRect(
                color = fill, topLeft = Offset(inset, inset),
                size = Size((body.width - inset * 2) * p / 100f, body.height - inset * 2),
                cornerRadius = CornerRadius(1.5.dp.toPx()),
            )
            drawRect(
                DiLinkColors.TextSecondary,
                topLeft = Offset(body.width + 0.5.dp.toPx(), size.height * 0.3f),
                size = Size(1.5.dp.toPx(), size.height * 0.4f),
            )
        }
    }
}

/** Squircle ikon; aktif uygulama mavi cam + dış parlama + alt nokta ile gösterilir. */
@Composable
private fun DockIcon(item: DockItem, selected: Boolean, onClick: () -> Unit) {
    val t = LocalDiLinkTokens.current
    val glow by animateFloatAsState(if (selected) 1f else 0f, tween(320), label = "dockGlow")
    Column(
        Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(54.dp)
                .drawBehind {
                    if (glow > 0f) {
                        drawCircle(
                            Brush.radialGradient(
                                listOf(t.accent.copy(alpha = 0.55f * glow), Color.Transparent),
                                center = center, radius = size.minDimension * 0.95f,
                            ),
                            radius = size.minDimension * 0.95f,
                        )
                    }
                }
                .clip(RoundedCornerShape(17.dp))
                .background(
                    Brush.verticalGradient(
                        if (selected) listOf(t.accent.copy(alpha = 0.95f), DiLinkColors.Indigo.copy(alpha = 0.85f))
                        else listOf(Color(0xFF263044), Color(0xFF161D2B)),
                    ),
                )
                .border(BorderStroke(1.dp, GlassEdgeBrush), RoundedCornerShape(17.dp)),
            contentAlignment = Alignment.Center,
        ) { Icon(item.icon, contentDescription = item.label, tint = DiLinkColors.TextPrimary) }
        Text(
            item.label, fontSize = 10.sp, maxLines = 1,
            color = if (selected) DiLinkColors.TextPrimary else DiLinkColors.TextSecondary,
            style = MaterialTheme.typography.labelMedium,
        )
        Box(
            Modifier.padding(top = 2.dp).size(width = 14.dp, height = 3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(t.accent.copy(alpha = glow)),
        )
    }
}
