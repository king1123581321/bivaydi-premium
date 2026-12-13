package com.bivaydi.premium.feature.media.web

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.vehicle.DrivingSafetyPolicy
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlinx.coroutines.delay

private const val SLOT_PAGE_KEY = "slot"

/**
 * Kokpit yuvasındaki küçük tarayıcı: tarayıcının seçili sekmesinin kayıtlı adresiyle açılır (kendi WebView'i; yuvadan
 * ayrılınca kapanır). Video kuralı tarayıcıdakiyle aynı: sürüşte videolar durdurulur ve görünmez. Köşedeki düğme
 * tam tarayıcıyı aynı adresle açar.
 */
@Composable
fun WebSlotView(state: VehicleState, onOpenBrowser: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    WebTabStore.ensureLoaded(ctx)
    val startUrl = remember { WebTabStore.tabs.selected.url }
    val page = WebViewPool.state(SLOT_PAGE_KEY)
    DisposableEffect(Unit) { onDispose { WebViewPool.releaseLater(SLOT_PAGE_KEY) } }
    val allowed = DrivingSafetyPolicy.isVideoAllowed(
        source = state.snapshot.source,
        gear = state.snapshot.gear,
        oemSpeedKmh = state.snapshot.oemSpeedKmh,
        gpsSpeedKmh = state.gps?.speedKmh,
        gpsFixAgeMs = state.gpsFixAgeMs,
    )
    LaunchedEffect(allowed, page.webView, page.pageStamp) {
        val w = page.webView ?: return@LaunchedEffect
        if (allowed) { w.evaluateJavascript(WebScripts.SHOW_VIDEO, null); return@LaunchedEffect }
        if (page.customView != null) page.exitCustomView()
        while (true) {
            w.evaluateJavascript(WebScripts.PAUSE_VIDEOS, null)
            w.evaluateJavascript(WebScripts.HIDE_VIDEO, null)
            delay(2_000)
        }
    }
    val m = LocalCarMetrics.current
    Box(modifier.background(Color.Black)) {
        WebPage(SLOT_PAGE_KEY, startUrl, Modifier.fillMaxSize(), browser = true)
        RoundIconButton(
            Icons.Rounded.OpenInFull, "Tarayıcıda aç",
            {
                val url = page.url.takeIf { WebTabs.isWebUrl(it) }
                if (url != null && url != WebTabStore.tabs.selected.url) BrowserRequests.open(url)
                onOpenBrowser()
            },
            size = m.secondaryTarget,
            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
        )
    }
}
