package com.bivaydi.premium.feature.media.web

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bivaydi.premium.core.ui.ButtonRole
import com.bivaydi.premium.core.ui.CarTokens
import com.bivaydi.premium.core.ui.RoundIconButton
import com.bivaydi.premium.core.ui.WebPageTokens
import com.bivaydi.premium.core.ui.appleSpring
import com.bivaydi.premium.core.ui.rememberButtonTokens
import com.bivaydi.premium.core.ui.styledButton
import com.bivaydi.premium.core.ui.textStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Uygulama Arşivi kutucuklarından ve kısayollardan Medya ekranına sekme isteği ([NOW], [YOUTUBE], [MUSIC]).
 * Medya ekranı açılınca okunur ve temizlenir.
 */
object MediaWeb {
    const val NOW = "now"
    const val YOUTUBE = "youtube"
    const val MUSIC = "music"

    private val _pending = MutableStateFlow<String?>(null)
    val pending: StateFlow<String?> = _pending.asStateFlow()

    fun request(tab: String) { _pending.value = tab }
    internal fun consume() { _pending.value = null }
}

/** Uygulama içi tarayıcıya açılış isteği (adres). Tarayıcı ekranı açılınca okunur ve temizlenir. */
object BrowserRequests {
    const val HOME = "https://www.google.com/"
    private val _pending = MutableStateFlow<String?>(null)
    val pending: StateFlow<String?> = _pending.asStateFlow()

    fun open(url: String = HOME) { _pending.value = url }
    internal fun consume() { _pending.value = null }
}

/** Sürüş kuralı için sayfaya enjekte edilen küçük betikler (yalnız bu uygulamanın WebView'inde). */
internal object WebScripts {
    const val PAUSE_VIDEOS =
        "(function(){document.querySelectorAll('video').forEach(function(v){try{v.pause()}catch(e){}})})()"
    /** Video öğelerini görünmez yapar (ses sürer): YT Music sürüşte yalnız ses + kapak/kontroller. */
    const val HIDE_VIDEO =
        "(function(){if(document.getElementById('bv-drive'))return;var s=document.createElement('style');s.id='bv-drive';" +
            "s.textContent='video{visibility:hidden !important}';(document.head||document.documentElement).appendChild(s)})()"
    const val SHOW_VIDEO = "(function(){var s=document.getElementById('bv-drive');if(s)s.remove()})()"
}

/** Adres çubuğu girdisi → yüklenecek adres (saf; birim testli). Adres değilse Google araması. */
object AddressInput {
    private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")
    private val HOSTLIKE = Regex("^[^\\s/]+\\.[a-zA-Z]{2,}(:\\d+)?(/.*)?$")
    private val IPLIKE = Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?(/.*)?$")

    fun resolve(raw: String): String? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        if (SCHEME.containsMatchIn(t)) {
            val scheme = t.substringBefore("://").lowercase()
            return if (scheme == "http" || scheme == "https") t else null
        }
        if (HOSTLIKE.matches(t) || IPLIKE.matches(t) || t.startsWith("localhost")) return "https://$t".let {
            // Yerel ağ adresleri çoğunlukla düz HTTP'dir (usesCleartextTraffic açık).
            if (IPLIKE.matches(t) || t.startsWith("localhost")) "http://$t" else it
        }
        return "https://www.google.com/search?q=" + java.net.URLEncoder.encode(t, "UTF-8")
    }
}

/** Bir WebView sayfasının Compose durumu (geri/ileri, yükleniyor, başlık, HTML5 tam ekran video görünümü). */
@Stable
class WebPageState {
    var webView by mutableStateOf<WebView?>(null)
        internal set
    var canGoBack by mutableStateOf(false)
        internal set
    var canGoForward by mutableStateOf(false)
        internal set
    var loading by mutableStateOf(false)
        internal set
    var url by mutableStateOf("")
        internal set
    var title by mutableStateOf("")
        internal set
    /** Her sayfa yüklemesinde artar (enjekte edilen kurallar yeniden uygulanır). */
    var pageStamp by mutableIntStateOf(0)
        internal set
    /** Sayfanın kendi tam ekran video görünümü (onShowCustomView). */
    var customView by mutableStateOf<View?>(null)
        internal set
    internal var customCallback: WebChromeClient.CustomViewCallback? = null

    fun exitCustomView() {
        runCatching { customCallback?.onCustomViewHidden() }
        customCallback = null
        customView = null
    }

    fun reloadOrStop() { webView?.let { if (loading) it.stopLoading() else it.reload() } }
}

/**
 * Tam alan WebView: çerezler kalıcı (üçüncü taraf dahil: oturum açma), donanım hızlandırmalı pencere, yalnız http/https;
 * `intent://`, Play Store yönlendirmeleri engellenir. [allowHost] false dönen alan adlarına geçilmez.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun WebPage(
    state: WebPageState,
    initialUrl: String,
    modifier: Modifier = Modifier,
    allowHost: (String) -> Boolean = { true },
) {
    DisposableEffect(Unit) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            state.exitCustomView()
            state.webView?.destroy()
            state.webView = null
        }
    }
    var mobileUa by remember { mutableStateOf("") }
    // "Masaüstü / Mobil" değişince kimliği değiştir ve sayfayı yeniden yükle.
    val desktop = WebDesktop.enabled
    LaunchedEffect(desktop) {
        val wv = state.webView ?: return@LaunchedEffect
        if (mobileUa.isEmpty()) return@LaunchedEffect
        val want = if (desktop) WebDesktop.desktopUserAgent(mobileUa) else mobileUa
        if (wv.settings.userAgentString != want) { wv.settings.userAgentString = want; wv.reload() }
    }
    Box(modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    WebDesktop.ensureLoaded(ctx)
                    mobileUa = settings.userAgentString
                    if (WebDesktop.enabled) settings.userAgentString = WebDesktop.desktopUserAgent(mobileUa)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    setBackgroundColor(CarTokens.BackgroundPrimary.toArgb())
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webChromeClient = object : WebChromeClient() {
                        override fun onReceivedTitle(view: WebView, title: String?) { state.title = title.orEmpty() }
                        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                            state.customView?.let { state.exitCustomView() }
                            state.customCallback = callback
                            state.customView = view
                        }
                        override fun onHideCustomView() {
                            state.customCallback = null
                            state.customView = null
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val scheme = request.url.scheme?.lowercase()
                            if (scheme != "http" && scheme != "https") return true
                            return !allowHost(request.url.host.orEmpty().lowercase())
                        }
                        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                            state.loading = true
                            state.url = url.orEmpty()
                        }
                        override fun onPageFinished(view: WebView, url: String?) {
                            state.loading = false
                            state.url = url.orEmpty()
                            state.pageStamp++
                            runCatching { CookieManager.getInstance().flush() }
                        }
                        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                            state.canGoBack = view.canGoBack()
                            state.canGoForward = view.canGoForward()
                            state.url = url.orEmpty()
                        }
                    }
                    loadUrl(initialUrl)
                    state.webView = this
                }
            },
        )
        // Sayfanın kendi tam ekran videosu (YouTube "tam ekran" düğmesi): WebView'in üstünde aynı kutuda.
        state.customView?.let { v ->
            key(v) {
                AndroidView(
                    modifier = Modifier.fillMaxSize().background(Color.Black),
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            (v.parent as? ViewGroup)?.removeView(v)
                            addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                        }
                    },
                    onRelease = { it.removeAllViews() },
                )
            }
        }
    }
}

/**
 * İnce üst çubuk (64dp, dokunma hedefi): geri · yenile/durdur · [center] (segment / adres) · [trailing] · "Tam ekran".
 */
@Composable
internal fun WebTopBar(
    state: WebPageState,
    onBack: () -> Unit,
    onFullScreen: () -> Unit,
    modifier: Modifier = Modifier,
    /** Dar bölme: "Tam ekran" yalnız simge. */
    compact: Boolean = false,
    /** false → geri/yenile/tam ekran gizli (ör. Medya "Şimdi Çalınıyor" sekmesi: sayfa arkada). */
    webControls: Boolean = true,
    center: @Composable RowScope.() -> Unit,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().height(WebPageTokens.BarHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WebPageTokens.BarGap),
    ) {
        if (webControls) {
            RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Geri", onBack, size = WebPageTokens.ButtonSize, enabled = state.canGoBack)
            RoundIconButton(
                if (state.loading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                if (state.loading) "Durdur" else "Yenile",
                state::reloadOrStop, size = WebPageTokens.ButtonSize,
            )
        }
        center()
        trailing()
        if (webControls) DesktopToggle(compact)
        if (webControls) {
            if (compact) RoundIconButton(Icons.Rounded.Fullscreen, "Tam ekran", onFullScreen, size = WebPageTokens.ButtonSize)
            else FullScreenButton(onFullScreen)
        }
    }
}

/** "Masaüstü / Mobil" sayfa düğmesi: seçim kalıcı; açıkken sayfalar otomatik masaüstü sürümüyle açılır. */
@Composable
private fun DesktopToggle(compact: Boolean) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    WebDesktop.ensureLoaded(ctx)
    val on = WebDesktop.enabled
    val label = if (on) "Masaüstü" else "Mobil"
    val icon = if (on) Icons.Rounded.Computer else Icons.Rounded.PhoneAndroid
    if (compact) {
        RoundIconButton(icon, "Sayfa görünümü: $label (değiştir)", { WebDesktop.set(ctx, !on) }, size = WebPageTokens.ButtonSize)
        return
    }
    val t = rememberButtonTokens(if (on) ButtonRole.Primary else ButtonRole.Secondary)
    Row(
        Modifier.height(WebPageTokens.ButtonSize)
            .styledButton(if (on) ButtonRole.Primary else ButtonRole.Secondary, RoundedCornerShape(50), onClick = { WebDesktop.set(ctx, !on) })
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = t.content, modifier = Modifier.size(24.dp))
        Text(label, style = textStyle(WebPageTokens.TitleText, FontWeight.SemiBold, t.content), maxLines = 1)
    }
}

/** "Tam ekran" kapsülü (simge + etiket; 64dp yükseklik). */
@Composable
private fun FullScreenButton(onClick: () -> Unit) {
    val t = rememberButtonTokens(ButtonRole.Secondary)
    Row(
        Modifier.height(WebPageTokens.ButtonSize).styledButton(ButtonRole.Secondary, RoundedCornerShape(50), onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.Fullscreen, contentDescription = null, tint = t.content, modifier = Modifier.size(26.dp))
        Text("Tam ekran", style = textStyle(WebPageTokens.TitleText, FontWeight.SemiBold, t.content), maxLines = 1)
    }
}

/** Tam ekranda köşede yüzen çıkış düğmesi; birkaç saniye dokunulmazsa sakinleşir (söner, kaybolmaz). */
@Composable
internal fun BoxScope.FullScreenExitButton(onExit: () -> Unit) {
    var idle by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(WebPageTokens.ExitIdleMs); idle = true }
    val a by animateFloatAsState(if (idle) WebPageTokens.ExitIdleAlpha else 1f, appleSpring(), label = "exitAlpha")
    RoundIconButton(
        Icons.Rounded.FullscreenExit, "Tam ekrandan çık", onExit, size = WebPageTokens.ExitButton,
        modifier = Modifier.align(Alignment.TopEnd).padding(WebPageTokens.ExitMargin).graphicsLayer { alpha = a },
    )
}
