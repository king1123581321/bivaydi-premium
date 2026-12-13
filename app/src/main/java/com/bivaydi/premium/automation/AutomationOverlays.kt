package com.bivaydi.premium.automation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.IconTile
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.automation.AutomationFlow
import kotlinx.coroutines.delay

/** Otomasyon ekran mesajı: üst ortada cam kart, 6 sn sonra (ya da dokununca) kapanır. Kökte bir kez çağrılır. */
@Composable
fun AutomationBannerHost(runner: AutomationRunner) {
    val b by runner.banner.collectAsStateWithLifecycle()
    val cur = b ?: return
    LaunchedEffect(cur.atMs) { delay(6_000); if (runner.banner.value?.atMs == cur.atMs) runner.dismissBanner() }
    val p = LocalApplePalette.current
    Popup(alignment = Alignment.TopCenter) {
        Row(
            Modifier.padding(top = 24.dp).widthIn(max = 640.dp).appleMaterial(p, 28.dp)
                .clickable { runner.dismissBanner() }.padding(horizontal = 22.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            IconTile(Icons.Rounded.Bolt, p.orange, 44.dp)
            Column {
                Text("OTOMASYON", style = eyebrow(14.sp, p.secondaryLabel))
                Text(cur.title, style = textStyle(20.sp, FontWeight.SemiBold, p.label), maxLines = 1)
                if (cur.text.isNotBlank()) Text(cur.text, style = textStyle(16.sp, FontWeight.Normal, p.secondaryLabel), maxLines = 2)
            }
        }
    }
}

/**
 * Kısayol düğmeleri. ALT ÇUBUK / WIDGET entegrasyonu için (özellik 1, ui-designer):
 *  - `AutomationShortcuts.dock(runner)` / `.widget(runner)` → gösterilecek akışlar,
 *  - `runner.press(flow.id)` → çalıştır.
 * Bu bileşen hazır bir şerit sunar ([forWidget] true → widget'a işaretlenenler, false → alt çubuğa işaretlenenler).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutomationShortcutStrip(runner: AutomationRunner, modifier: Modifier = Modifier, forWidget: Boolean = false, all: Boolean = false) {
    val flows by runner.store.flows.collectAsStateWithLifecycle()
    val running by runner.running.collectAsStateWithLifecycle()
    val list = AutomationShortcuts.select(flows, forWidget, all)
    if (list.isEmpty()) return
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        list.forEach { f ->
            PillButton(
                label = if (f.id in running) "${f.name} …" else f.name,
                onClick = { runner.press(f.id) },
                primary = true,
                modifier = Modifier.padding(0.dp).widthIn(min = 120.dp).then(Modifier),
            )
        }
    }
}

object AutomationShortcuts {
    fun select(flows: List<AutomationFlow>, forWidget: Boolean, all: Boolean = false): List<AutomationFlow> =
        flows.filter { f -> f.enabled && f.hasButton && (all || (if (forWidget) f.shortcut?.widget == true else f.shortcut?.dock == true)) }

    fun dock(runner: AutomationRunner) = select(runner.store.flows.value, forWidget = false)
    fun widget(runner: AutomationRunner) = select(runner.store.flows.value, forWidget = true)

    /** Dokunma hedefi (alt çubuk düğmeleri için önerilen yükseklik). */
    val ButtonHeight = TouchTarget
}
