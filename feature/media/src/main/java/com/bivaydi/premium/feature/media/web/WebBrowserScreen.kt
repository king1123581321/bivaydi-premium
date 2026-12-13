package com.bivaydi.premium.feature.media.web

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bivaydi.premium.core.ui.ContentFullScreen
import com.bivaydi.premium.core.ui.GlassLevel
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.glass
import com.bivaydi.premium.core.ui.LocalCarMetrics
import com.bivaydi.premium.core.ui.PaneTokens
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.StatusBadge
import com.bivaydi.premium.core.ui.WebBrowserTokens
import com.bivaydi.premium.core.ui.WebPageTokens
import com.bivaydi.premium.core.ui.appleSpring
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.DrivingSafetyPolicy
import com.bivaydi.premium.core.vehicle.model.VehicleState
import kotlinx.coroutines.delay

/**
 * Uygulama içi tarayıcı (Chrome kurulu değilse Uygulama Arşivi'ndeki "Google Chrome" kutucuğu buraya açar): ince üst çubuk
 * (geri · yenile · adres/arama · sekmeler · ⋯ · "Tam ekran") + tam alan WebView.
 *  - Sekmeler (iOS Safari): en çok 8; adres + başlık oturumlar arası kalıcı; en çok 3 canlı WebView, kalanlar seçilince yüklenir.
 *  - WebView'ler [WebViewPool]'da: "Tam ekran" geçişi sayfayı kapatmaz/yeniden yüklemez (yalnız çubuklar gizlenir).
 *  - İndirmeler DownloadManager → İndirilenler/bivaydi; APK yalnız uyarı, otomatik kurulum yok.
 *  - Google oturum açma engellenirse açıklama + "Chrome'da aç". Parola alanlarını uygulama doldurmaz. Çerezler kalıcı.
 * Video kuralı: [DrivingSafetyPolicy] izin vermiyorsa sayfadaki videolar durdurulur ve görünmez yapılır (yazı/görsel kalır).
 */
@Composable
fun WebBrowserScreen(state: VehicleState, modifier: Modifier = Modifier) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    WebTabStore.ensureLoaded(ctx)
    WebDesktop.ensureLoaded(ctx)
    val tabs = WebTabStore.tabs
    val current = tabs.selected
    val pageKey = WebTabStore.keyOf(current.id)
    val page = WebViewPool.state(pageKey)
    val full by ContentFullScreen.active.collectAsState()
    val pending by BrowserRequests.pending.collectAsState()
    var overlay by remember { mutableStateOf(BrowserOverlay.NONE) }
    var menuOpen by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    var googleDismissed by remember(pageKey, page.url) { mutableStateOf(false) }

    // Seçili sekmenin adres/başlık değişimleri kalıcı kayda yazılır; canlı WebView sayısı sınırlanır.
    SideEffect {
        val id = current.id
        page.onChange = { url, title -> WebTabStore.update(id, url, title) }
    }
    LaunchedEffect(pageKey) {
        WebViewPool.touch(pageKey)
        WebTabStore.trimLive()
    }
    LaunchedEffect(pending) {
        val url = pending ?: return@LaunchedEffect
        BrowserRequests.consume()
        when {
            // Arşivdeki "Chrome" kutucuğu: yalnız tarayıcıyı açar, açık sekmeler korunur.
            url == BrowserRequests.HOME -> Unit
            url == page.url -> Unit
            WebTabStore.add(url) -> Unit
            else -> page.webView?.loadUrl(url)
        }
    }
    val panelRequest by BrowserRequests.panel.collectAsState()
    LaunchedEffect(panelRequest) {
        val req = panelRequest ?: return@LaunchedEffect
        BrowserRequests.consumePanel()
        when (req) {
            "tabs" -> { overlay = BrowserOverlay.TABS }
            "downloads" -> { overlay = BrowserOverlay.DOWNLOADS }
            "menu" -> { menuOpen = true }
        }
        Unit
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
    // Geri: son kaydedilen işleyici önceliklidir → katmanlar en sonda.
    BackHandler(enabled = page.canGoBack && page.customView == null) { page.webView?.goBack() }
    BackHandler(enabled = page.customView != null) { page.exitCustomView() }
    BackHandler(enabled = full) { ContentFullScreen.set(false) }
    BackHandler(enabled = finding) { page.clearFind(); finding = false }
    BackHandler(enabled = menuOpen || overlay != BrowserOverlay.NONE) { menuOpen = false; overlay = BrowserOverlay.NONE }

    val onAction: (BrowserAction) -> Unit = { a ->
        menuOpen = false
        when (a) {
            BrowserAction.NEW_TAB -> { WebTabStore.add(); overlay = BrowserOverlay.NONE }
            BrowserAction.TABS -> { overlay = BrowserOverlay.TABS }
            BrowserAction.DOWNLOADS -> { overlay = BrowserOverlay.DOWNLOADS }
            BrowserAction.FIND -> { overlay = BrowserOverlay.NONE; finding = true }
            BrowserAction.SHARE -> shareUrl(ctx, page.url, page.title)
            BrowserAction.COPY -> copyUrl(ctx, page.url)
            BrowserAction.CLEAR_HISTORY -> { WebTabStore.clearHistory(); page.canGoBack = false; page.canGoForward = false }
        }
        Unit
    }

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
                Box(Modifier.padding(bottom = metrics.gutter)) {
                    if (finding) {
                        FindBar(page, onDone = { finding = false })
                    } else {
                        WebTopBar(
                            state = page,
                            onBack = { page.webView?.goBack() },
                            onFullScreen = { ContentFullScreen.set(true) },
                            compact = compact,
                            desktopToggle = !compact,
                            center = {
                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    AddressField(
                                        current = page.url.ifEmpty { current.url }, secure = page.url.ifEmpty { current.url }.startsWith("https://"),
                                        onGo = { raw -> AddressInput.resolve(raw)?.let { page.webView?.loadUrl(it) } },
                                        modifier = Modifier.widthIn(max = WebPageTokens.AddressMaxWidth).fillMaxWidth(),
                                    )
                                }
                            },
                            trailing = {
                                if (!allowed && !compact) StatusBadge("Sürüş · video kapalı", p.orange)
                                TabCountButton(tabs.tabs.size) { menuOpen = false; overlay = BrowserOverlay.TABS }
                                Box {
                                    RoundIconButton(Icons.Rounded.MoreHoriz, "Menü", { menuOpen = !menuOpen }, size = WebPageTokens.ButtonSize)
                                    if (menuOpen) {
                                        val shift = with(LocalDensity.current) { (WebPageTokens.ButtonSize + 8.dp).roundToPx() }
                                        Popup(
                                            alignment = Alignment.TopEnd,
                                            offset = IntOffset(0, shift),
                                            onDismissRequest = { menuOpen = false },
                                            properties = PopupProperties(focusable = true),
                                        ) {
                                            CompositionLocalProvider(LocalApplePalette provides p) {
                                                BrowserMenu(
                                                    tabCount = tabs.tabs.size, canAddTab = tabs.canAdd,
                                                    desktop = WebDesktop.enabled,
                                                    onDesktop = { WebDesktop.set(ctx, it) },
                                                    onAction = onAction,
                                                )
                                            }
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(corner)).background(Color.Black)) {
                // Aynı düğüm tam ekranda da kalır; WebView ayrıca havuzda tutulduğu için yeniden kurulum sayfayı kapatmaz.
                WebPage(pageKey, current.url, Modifier.fillMaxSize(), browser = true)
                if (page.googleBlocked && !googleDismissed) {
                    GoogleBlockedCard(
                        pageUrl = page.url, onDismiss = { googleDismissed = true },
                        modifier = Modifier.align(Alignment.BottomCenter).padding(WebBrowserTokens.ScreenEdge),
                    )
                }
                DownloadNoticeHost(onShowDownloads = { WebDownloads.clearNotice(); overlay = BrowserOverlay.DOWNLOADS })
                if (full) FullScreenExitButton { ContentFullScreen.set(false) }
            }
        }
        // Katmanlar (sekmeler / indirilenler): tarayıcı alanının üstünde, karartmalı.
        if (overlay != BrowserOverlay.NONE) {
            Box(Modifier.fillMaxSize()) {
                BrowserScrim { overlay = BrowserOverlay.NONE }
                val sheet = Modifier.align(Alignment.Center).fillMaxSize().padding(WebBrowserTokens.ScreenEdge)
                when (overlay) {
                    BrowserOverlay.TABS -> TabsOverlay(
                        tabs = tabs,
                        onSelect = { WebTabStore.select(it); overlay = BrowserOverlay.NONE },
                        onClose = { WebTabStore.close(it) },
                        onNew = { if (WebTabStore.add()) overlay = BrowserOverlay.NONE },
                        onDone = { overlay = BrowserOverlay.NONE },
                        modifier = sheet,
                    )
                    BrowserOverlay.DOWNLOADS -> DownloadsOverlay(onDone = { overlay = BrowserOverlay.NONE }, modifier = sheet)
                    BrowserOverlay.NONE -> Unit
                }
            }
        }
    }
}

private enum class BrowserOverlay { NONE, TABS, DOWNLOADS }

private fun shareUrl(ctx: Context, url: String, title: String) {
    if (url.isBlank()) return
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
        .apply { if (title.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, title) }
    runCatching { ctx.startActivity(Intent.createChooser(send, "Paylaş").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun copyUrl(ctx: Context, url: String) {
    if (url.isBlank()) return
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    runCatching { cm.setPrimaryClip(ClipData.newPlainText("Adres", url)) }
    // Android 12'de sistem "kopyalandı" bildirimi göstermez: kısa kapsül.
    WebDownloads.showInfo("Adres kopyalandı")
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
                Modifier.fillMaxSize().glass(p, shape, GlassLevel.Regular, fill = p.fill)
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
