package com.bivaydi.premium.core.ui

import android.content.res.Configuration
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
        if (landscape) {
            Row(Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassDock(
                    vertical = true, items = items, selectedId = selectedId, onSelect = onSelect,
                    onHome = onHome, networkLabel = networkLabel, socPercent = socPercent,
                    modifier = Modifier.width(96.dp).fillMaxHeight(),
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
    val shape = RoundedCornerShape(t.corner)
    val clock = rememberClockText()
    val base = modifier
        .clip(shape)
        .background(t.card.copy(alpha = t.cardAlpha))
        .border(1.dp, DiLinkColors.Hairline, shape)
        .padding(10.dp)

    val status: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(clock, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = DiLinkColors.TextPrimary)
            Text(
                networkLabel + (socPercent?.let { " · %$it" } ?: ""),
                fontSize = 11.sp, color = DiLinkColors.TextSecondary,
            )
        }
    }
    val icons: @Composable () -> Unit = {
        items.forEach { item ->
            DockIcon(item, item.id == selectedId) { onSelect(item.id) }
        }
    }
    val home: @Composable () -> Unit = {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(18.dp))
                .background(DiLinkColors.Track).clickable(onClick = onHome),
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
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) { icons() }
            status()
        }
    }
}

@Composable
private fun DockIcon(item: DockItem, selected: Boolean, onClick: () -> Unit) {
    val t = LocalDiLinkTokens.current
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(52.dp).clip(RoundedCornerShape(16.dp))
                .background(if (selected) t.accent else DiLinkColors.Track),
            contentAlignment = Alignment.Center,
        ) { Icon(item.icon, contentDescription = item.label, tint = DiLinkColors.TextPrimary) }
        Text(
            item.label, fontSize = 10.sp, maxLines = 1,
            color = if (selected) DiLinkColors.TextPrimary else DiLinkColors.TextSecondary,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
