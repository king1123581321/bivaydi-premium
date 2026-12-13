package com.bivaydi.premium.feature.media.web

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * "Masaüstü sayfası": web sayfalarını (YouTube, YT Music, tarayıcı) masaüstü sürümüyle açar. Varsayılan AÇIK (otomatik
 * masaüstü). Seçim kalıcıdır; üst çubuktaki "Masaüstü / Mobil" düğmesi değiştirir ve açık sayfayı yeniden yükler.
 */
object WebDesktop {
    private const val PREFS = "bivaydi_web"
    private const val KEY = "desktop_mode"
    private var loaded = false

    var enabled by mutableStateOf(true)
        private set

    fun ensureLoaded(ctx: Context) {
        if (loaded) return
        loaded = true
        enabled = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)
    }

    fun set(ctx: Context, on: Boolean) {
        enabled = on
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }

    /**
     * WebView'in varsayılan (mobil) kimliğinden masaüstü Chrome kimliği türetir; Chrome sürümü gerçek kalır.
     * "Linux; Android 12; XYZ Build/..; wv" → "X11; Linux x86_64", "Version/4.0 " ve " Mobile" atılır.
     */
    fun desktopUserAgent(mobileUa: String): String {
        var ua = mobileUa.replace(Regex("\\([^)]*Android[^)]*\\)"), "(X11; Linux x86_64)")
        ua = ua.replace(Regex("Version/\\d+(\\.\\d+)*\\s*"), "")
        ua = ua.replace(" Mobile", "")
        if ("Chrome/" !in ua) ua = FALLBACK
        return ua.replace(Regex("\\s+"), " ").trim()
    }

    private const val FALLBACK =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
}
