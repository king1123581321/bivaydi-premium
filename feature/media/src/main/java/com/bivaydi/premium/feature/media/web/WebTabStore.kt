package com.bivaydi.premium.feature.media.web

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Tarayıcı sekmelerinin kalıcı deposu (yalnız adres + başlık; [WebTabs] biçimi). Seçili sekme ve sıra da saklanır.
 * WebView'ler [WebViewPool]'da "tab:<id>" anahtarıyla; en çok [WebTabs.MAX_LIVE] canlı.
 */
internal object WebTabStore {
    private const val PREFS = "bivaydi_web"
    private const val KEY = "tabs_v1"
    const val KEY_PREFIX = "tab:"
    private var appCtx: Context? = null

    var tabs by mutableStateOf(WebTabs.initial(BrowserRequests.HOME))
        private set

    fun ensureLoaded(ctx: Context) {
        if (appCtx != null) return
        appCtx = ctx.applicationContext
        tabs = WebTabs.decode(prefs()?.getString(KEY, null), BrowserRequests.HOME)
    }

    private fun prefs() = appCtx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun set(next: WebTabsState) {
        if (next == tabs) return
        tabs = next
        prefs()?.edit()?.putString(KEY, WebTabs.encode(next))?.apply()
    }

    fun keyOf(id: Long) = "$KEY_PREFIX$id"

    /** Yeni sekme; 8 sekme doluysa false. */
    fun add(url: String = BrowserRequests.HOME): Boolean {
        val next = WebTabs.add(tabs, url) ?: return false
        set(next)
        return true
    }

    fun close(id: Long) {
        WebViewPool.forget(keyOf(id))
        set(WebTabs.close(tabs, id, BrowserRequests.HOME))
    }

    fun select(id: Long) = set(WebTabs.select(tabs, id))

    fun update(id: Long, url: String?, title: String?) = set(WebTabs.update(tabs, id, url, title))

    /** Seçili sekme dışında en çok [WebTabs.MAX_LIVE] − 1 WebView canlı kalır; fazlası kapatılır (adres saklı). */
    fun trimLive() {
        val sel = tabs.selectedId
        val recent = WebViewPool.liveKeys(KEY_PREFIX).mapNotNull { it.removePrefix(KEY_PREFIX).toLongOrNull() }
        WebTabs.evict(recent, sel).forEach { WebViewPool.release(keyOf(it)) }
    }

    /** "Geçmişi temizle": tüm canlı sekmelerin geri/ileri geçmişi (çerezler ve oturumlar kalır). */
    fun clearHistory() { WebViewPool.forEachLive(KEY_PREFIX) { it.clearHistory() } }
}
