package com.bivaydi.premium.feature.launcher.cockpit

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.CarLayoutMetrics
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.StatusGlyph
import com.bivaydi.premium.core.ui.labelStyle
import com.bivaydi.premium.core.ui.secondaryStyle
import com.bivaydi.premium.core.ui.titleStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
data class DrawerApp(val packageName: String, val label: String, val icon: ImageBitmap?)

/** Başlatılabilir uygulamalar (manifest `<queries>` MAIN/LAUNCHER sayesinde görünür), bu uygulama hariç. */
fun loadDrawerApps(context: Context, iconPx: Int = 128): List<DrawerApp> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    // Gizli uygulamalar (yalnız bu başlatıcıda) çekmecede de görünmez.
    val hidden = com.bivaydi.premium.feature.launcher.applibrary.HiddenAppsStore.get(context).hidden.value
    return runCatching {
        pm.queryIntentActivities(intent, 0)
            .filter { it.activityInfo?.packageName != null && it.activityInfo.packageName != context.packageName }
            .filter { it.activityInfo.packageName !in hidden }
            .distinctBy { it.activityInfo.packageName }
            .map { ri ->
                DrawerApp(
                    packageName = ri.activityInfo.packageName,
                    label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(ri.activityInfo.packageName),
                    icon = runCatching { ri.loadIcon(pm).toBitmap(iconPx, iconPx).asImageBitmap() }.getOrNull(),
                )
            }
            .sortedBy { it.label.lowercase() }
    }.getOrDefault(emptyList())
}

/**
 * Yedek basit uygulama çekmecesi (pencere + düz ızgara). Ana yol artık Uygulama Arşivi'dir
 * ([com.bivaydi.premium.feature.launcher.applibrary.AppLibraryOverlay]); bu yalnız gerekirse geri dönüş için durur.
 */
@Composable
fun CockpitAppDrawer(p: ApplePalette, m: CarLayoutMetrics, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<DrawerApp>?>(null) }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { loadDrawerApps(ctx) } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(m.cardCorner + 8.dp)
        Column(
            Modifier.fillMaxWidth(0.86f).fillMaxHeight(0.84f).clip(shape).background(p.surface).border(1.dp, p.border, shape)
                .padding(m.cardPadding),
            verticalArrangement = Arrangement.spacedBy(m.gutter),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Uygulamalar", style = m.titleStyle(p.label), maxLines = 1, modifier = Modifier.weight(1f))
                RoundIconButton(Icons.Rounded.Close, "Kapat", onDismiss, size = m.secondaryTarget)
            }
            when (val list = apps) {
                null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Uygulamalar yükleniyor…", style = m.secondaryStyle(p.secondaryLabel))
                }
                else -> if (list.isEmpty()) {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        StatusGlyph(Icons.Rounded.Apps, p.blue, 72.dp)
                        Text("Başlatılabilir uygulama bulunamadı", style = m.secondaryStyle(p.secondaryLabel), modifier = Modifier.padding(top = m.gutter))
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(128.dp),
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(m.gutter),
                        verticalArrangement = Arrangement.spacedBy(m.gutter),
                    ) {
                        items(list, key = { it.packageName }) { app ->
                            Column(
                                Modifier.heightIn(min = m.primaryTarget).clip(RoundedCornerShape(m.innerCorner))
                                    .clickable {
                                        CockpitLaunchers.launchIntentFor(ctx, app.packageName)?.let { CockpitLaunchers.start(ctx, it) }
                                        onDismiss()
                                    }
                                    .padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val icon = app.icon
                                if (icon != null) {
                                    Image(icon, null, modifier = Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)))
                                } else {
                                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(p.surfaceElevated))
                                }
                                Text(
                                    app.label, style = m.labelStyle(p.label), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
