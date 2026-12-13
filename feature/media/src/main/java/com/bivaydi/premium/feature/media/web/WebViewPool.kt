package com.bivaydi.premium.feature.media.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.graphics.toArgb
import com.bivaydi.premium.core.ui.CarTokens

/** WebView kurulumu: [allowHost] false dönen alan adlarına geçilmez; [browser] = indirme + Google oturum açma desteği. */
internal data class WebPageConfig(
    val allowHost: (String) -> Boolean = { true },
    val browser: Boolean = false,
)

/**
 * WebView sahipliği ekran düzeyinde: WebView'ler kompozisyondan bağımsız olarak burada [key] ile tutulur. Böylece "Tam ekran"
 * geçişi (ya da başka bir yeniden kurulum) sayfayı kapatmaz/yeniden yüklemez — aynı WebView yeni yere taşınır.
 * Etkinlik değişse bile görünüm [MutableContextWrapper] ile güncel etkinliğe bağlanır (sızıntı yok: ayrılınca uygulama bağlamı).
 *
 * Bellek: tarayıcı sekmeleri en çok [WebTabs.MAX_LIVE] canlı WebView ([trim]); Medya ve kokpit yuvası ekran ayrılınca kısa
 * gecikmeyle ([releaseLater]) kapatılır — geri gelirse iptal edilir.
 */
internal object WebViewPool {
    private class Slot(val state: WebPageState) {
        var view: WebView? = null
        var lastUsed = 0L
        var pendingRelease: Runnable? = null
        /** Her [obtain]'da artar: eski yerin geç gelen "ayrıldı" çağrısı yeni yerden koparmasın. */
        var generation = 0
    }

    private val slots = HashMap<String, Slot>()
    private val main = Handler(Looper.getMainLooper())

    /** Anahtarın kalıcı Compose durumu (WebView yokken de: adres/başlık son bilinen). */
    fun state(key: String): WebPageState = slots.getOrPut(key) { Slot(WebPageState()) }.state

    fun isLive(key: String): Boolean = slots[key]?.view != null

    /** En son kullanılan başta: [prefix] ile başlayan canlı anahtarlar. */
    fun liveKeys(prefix: String): List<String> =
        slots.entries.filter { it.key.startsWith(prefix) && it.value.view != null }
            .sortedByDescending { it.value.lastUsed }.map { it.key }

    /** Görünür olacak WebView: varsa eskisini ebeveyninden ayırıp verir, yoksa kurar ve [initialUrl]'i yükler. */
    fun obtain(ctx: Context, key: String, initialUrl: String, config: WebPageConfig): WebView {
        val slot = slots.getOrPut(key) { Slot(WebPageState()) }
        slot.pendingRelease?.let { main.removeCallbacks(it) }
        slot.pendingRelease = null
        slot.lastUsed = SystemClock.uptimeMillis()
        slot.generation++
        slot.view?.let { w ->
            (w.parent as? ViewGroup)?.removeView(w)
            (w.context as? MutableContextWrapper)?.baseContext = ctx
            return w
        }
        val w = create(ctx, slot.state, config)
        slot.view = w
        slot.state.webView = w
        w.loadUrl(initialUrl)
        return w
    }

    fun touch(key: String) { slots[key]?.lastUsed = SystemClock.uptimeMillis() }

    fun generation(key: String): Int = slots[key]?.generation ?: 0

    /**
     * Kompozisyondan ayrıldı: WebView canlı kalır, etkinlik bağlamı bırakılır. [generation] eskiyse (WebView zaten yeni
     * yerine taşındı) hiçbir şey yapılmaz.
     */
    fun detach(key: String, view: WebView, generation: Int) {
        val slot = slots[key]
        if (slot != null && (slot.view !== view || slot.generation != generation)) return
        (view.parent as? ViewGroup)?.removeView(view)
        (view.context as? MutableContextWrapper)?.let { it.baseContext = it.applicationContext ?: it.baseContext }
    }

    /** [delayMs] sonra kapatır (o sürede yeniden [obtain] edilirse iptal). */
    fun releaseLater(key: String, delayMs: Long = 1_500L) {
        val slot = slots[key] ?: return
        slot.pendingRelease?.let { main.removeCallbacks(it) }
        val r = Runnable { slot.pendingRelease = null; release(key) }
        slot.pendingRelease = r
        main.postDelayed(r, delayMs)
    }

    /** WebView'i kapatır (durum kalır; yeniden gösterilince kayıtlı adresten yüklenir). */
    fun release(key: String) {
        val slot = slots[key] ?: return
        slot.pendingRelease?.let { main.removeCallbacks(it) }
        slot.pendingRelease = null
        val w = slot.view ?: return
        slot.view = null
        runCatching { CookieManager.getInstance().flush() }
        slot.state.exitCustomView()
        slot.state.webView = null
        slot.state.loading = false
        (w.parent as? ViewGroup)?.removeView(w)
        runCatching { w.stopLoading(); w.destroy() }
    }

    /** Anahtarı tümüyle unutur (sekme kapandı). */
    fun forget(key: String) {
        release(key)
        slots.remove(key)
    }

    fun forEachLive(prefix: String, block: (WebView) -> Unit) {
        slots.entries.filter { it.key.startsWith(prefix) }.mapNotNull { it.value.view }.forEach(block)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(ctx: Context, state: WebPageState, config: WebPageConfig): WebView =
        WebView(MutableContextWrapper(ctx)).apply {
            WebDesktop.ensureLoaded(ctx)
            state.mobileUa = settings.userAgentString
            if (WebDesktop.enabled) settings.userAgentString = WebDesktop.desktopUserAgent(state.mobileUa)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            // Parola/form verisi WebView tarafından da saklanmaz (biz doldurmayız).
            @Suppress("DEPRECATION")
            settings.saveFormData = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setBackgroundColor(CarTokens.BackgroundPrimary.toArgb())
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            setFindListener { active, count, _ ->
                state.findIndex = if (count > 0) active + 1 else 0
                state.findCount = count
            }
            if (config.browser) {
                setDownloadListener { url, ua, disposition, mime, _ ->
                    WebDownloads.enqueue(context.applicationContext, url, ua, disposition, mime)
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onReceivedTitle(view: WebView, title: String?) {
                    state.title = title.orEmpty()
                    if (config.browser) state.googleBlocked = GoogleSignIn.isBlockedPage(view.url, title)
                    state.onChange?.invoke(view.url, title)
                }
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
                    if (!config.allowHost(request.url.host.orEmpty().lowercase())) return true
                    // Google oturum açma: önce bu WebView'de masaüstü kimliğiyle denenir (mobil "wv" kimliği reddedilir).
                    if (config.browser && request.isForMainFrame && GoogleSignIn.isSignInUrl(request.url.toString()) &&
                        ensureDesktopUa(view, state)
                    ) {
                        view.loadUrl(request.url.toString())
                        return true
                    }
                    return false
                }
                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    state.loading = true
                    state.url = url.orEmpty()
                    // Adres çubuğundan doğrudan açılan oturum sayfası (shouldOverride çağrılmaz).
                    if (config.browser && GoogleSignIn.isSignInUrl(url) && ensureDesktopUa(view, state)) {
                        view.stopLoading()
                        url?.let(view::loadUrl)
                    } else if (config.browser && !WebDesktop.enabled && !GoogleSignIn.isSignInUrl(url) &&
                        state.mobileUa.isNotEmpty() && view.settings.userAgentString != state.mobileUa
                    ) {
                        // Oturum sayfasından çıkınca kullanıcının "Mobil" seçimine dönülür (sonraki istekler).
                        view.settings.userAgentString = state.mobileUa
                    }
                }
                override fun onPageFinished(view: WebView, url: String?) {
                    state.loading = false
                    state.url = url.orEmpty()
                    state.pageStamp++
                    if (config.browser) state.googleBlocked = GoogleSignIn.isBlockedPage(url, view.title)
                    state.onChange?.invoke(url, view.title)
                    runCatching { CookieManager.getInstance().flush() }
                }
                override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                    state.canGoBack = view.canGoBack()
                    state.canGoForward = view.canGoForward()
                    state.url = url.orEmpty()
                }
            }
        }

    /** Masaüstü kimliğine geçer; zaten masaüstüyse false (yeniden yükleme gerekmez). */
    private fun ensureDesktopUa(view: WebView, state: WebPageState): Boolean {
        val base = state.mobileUa.ifEmpty { view.settings.userAgentString }
        val desktop = WebDesktop.desktopUserAgent(base)
        if (view.settings.userAgentString == desktop) return false
        view.settings.userAgentString = desktop
        return true
    }
}
