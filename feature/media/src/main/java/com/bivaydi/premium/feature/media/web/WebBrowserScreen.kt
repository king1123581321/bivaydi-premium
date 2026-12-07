package com.bivaydi.premium.feature.media.web

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.ContentFullScreen
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.PaneTokens
import com.bivaydi.premium.core.ui.StatusBadge
import com.bivaydi.premium.core.ui.WebPageTokens
import com.bivaydi.premium.core.ui.appleSpring
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.DrivingSafetyPolicy
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlinx.coroutines.delay

/**
 * Uygulama içi tarayıcı (Chrome kurulu değilse Uygulama Arşivi'ndeki "Google Chrome" kutucuğu buraya açar): ince üst çubuk
 * (geri · yenile · adres/arama · "Tam ekran") + tam alan WebView. Sekme yok. Çerezler kalıcı.
 * Video kuralı: [DrivingSafetyPolicy] izin vermiyorsa sayfadaki videolar durdurulur ve görünmez yapılır (yazı/görsel kalır).
 */
@Composable
fun WebBrowserScreen(state: VehicleState, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val page = remember { WebPageState() }
    val full by ContentFullScreen.active.collectAsState()
    val pending by BrowserRequests.pending.collectAsState()
    var start by rememberSaveable { mutableStateOf(pending ?: BrowserRequests.HOME) }
    LaunchedEffect(pending) {
        val url = pending ?: return@LaunchedEffect
        BrowserRequests.consume()
        // Aynı başlangıç adresi yeniden istenirse açık sayfa korunur.
        if (url != start) { start = url; page.webView?.loadUrl(url) }
    }
    DisposableEffect(Unit) { onDispose { ContentFullScreen.set(false) } }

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
    LaunchedEffect(page.customView) { if (page.customView != null) ContentFullScreen.set(true) }
    BackHandler(enabled = page.canGoBack && page.customView == null) { page.webView?.goBack() }
    BackHandler(enabled = page.customView != null) { page.exitCustomView() }
    BackHandler(enabled = full) { ContentFullScreen.set(false) }

    val metrics = LocalCarMetrics.current
    val corner by animateDpAsState(if (full) 0.dp else WebPageTokens.PageCorner, appleSpring(), label = "browserCorner")
    BoxWithConstraints(modifier) {
        val compact = maxWidth < PaneTokens.CompactWidth
        Column(Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = !full,
                enter = expandVertically(appleSpring()) + fadeIn(appleSpring()),
                exit = shrinkVertically(appleSpring()) + fadeOut(appleSpring()),
            ) {
                WebTopBar(
                    state = page,
                    onBack = { page.webView?.goBack() },
                    onFullScreen = { ContentFullScreen.set(true) },
                    modifier = Modifier.padding(bottom = metrics.gutter),
                    compact = compact,
                    center = {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            AddressField(
                                current = page.url, secure = page.url.startsWith("https://"),
                                onGo = { raw -> AddressInput.resolve(raw)?.let { page.webView?.loadUrl(it) } },
                                modifier = Modifier.widthIn(max = WebPageTokens.AddressMaxWidth).fillMaxWidth(),
                            )
                        }
                    },
                    trailing = { if (!allowed && !compact) StatusBadge("Sürüş · video kapalı", p.orange) },
                )
            }
            Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(corner)).background(Color.Black)) {
                WebPage(page, start, Modifier.fillMaxSize())
                if (full) FullScreenExitButton { ContentFullScreen.set(false) }
            }
        }
    }
}

/**
 * Adres/arama kapsülü: odakta değilken sayfanın adresi (kilit = https), odakta düzenlenebilir; klavyedeki "Git" yükler.
 * Yükseklik 64dp (dokunma hedefi).
 */
@Composable
private fun AddressField(current: String, secure: Boolean, onGo: (String) -> Unit, modifier: Modifier) {
    val p = LocalApplePalette.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    LaunchedEffect(current, focused) { if (!focused) text = displayUrl(current) }
    val shape = RoundedCornerShape(50)
    BasicTextField(
        value = text,
        onValueChange = { text = it },
        singleLine = true,
        textStyle = textStyle(WebPageTokens.TitleText, FontWeight.Medium, p.label),
        cursorBrush = SolidColor(p.blue),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrect = false),
        keyboardActions = KeyboardActions(onGo = {
            onGo(text)
            focus.clearFocus()
            keyboard?.hide()
        }),
        modifier = modifier.height(WebPageTokens.BarHeight).onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) text = current
        },
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxSize().clip(shape).background(p.fill).border(1.dp, p.separator, shape)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (secure && !focused) Icons.Rounded.Lock else Icons.Rounded.Public, contentDescription = null,
                    tint = p.secondaryLabel, modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) {
                        Text("Ara ya da adres yaz", style = textStyle(WebPageTokens.TitleText, FontWeight.Normal, p.tertiaryLabel), maxLines = 1)
                    }
                    inner()
                }
            }
        },
    )
}

/** Odak dışında kısa adres: şema ve "www." atılır. */
private fun displayUrl(url: String): String =
    url.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')
