package com.bivaydi.premium.feature.media.web

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle

/**
 * Google hesabıyla oturum açma: Google gömülü WebView'de oturum açmayı engelleyebilir. Önce WebView'de (masaüstü kimliğiyle)
 * denenir; "güvenli olmayan tarayıcı" sayfası algılanırsa kullanıcıya açıklama + "Chrome'da aç" gösterilir.
 * Parola alanları bu uygulama tarafından doldurulmaz; çerezler WebView'in kendi deposunda kalıcıdır.
 */
object GoogleSignIn {
    private const val ACCOUNTS_HOST = "accounts.google.com"
    private const val CHROME = "com.android.chrome"

    private val BLOCKED_TITLES = listOf(
        "couldn't sign you in", "could not sign you in", "oturum açılamadı", "oturumunuz açılamadı",
        "this browser or app may not be secure", "bu tarayıcı veya uygulama güvenli olmayabilir",
        "disallowed_useragent",
    )

    private fun hostOf(url: String?): String? =
        url?.let { runCatching { java.net.URI(it.trim()).host }.getOrNull() }?.lowercase()

    /** Google hesap sayfası mı (oturum açma akışı)? */
    fun isSignInUrl(url: String?): Boolean = hostOf(url) == ACCOUNTS_HOST

    /** "Güvenli olmayan tarayıcı" / "disallowed_useragent" engel sayfası (adres ya da başlıktan). */
    fun isBlockedPage(url: String?, title: String?): Boolean {
        val u = url.orEmpty().lowercase()
        if (hostOf(url) == ACCOUNTS_HOST && ("/signin/rejected" in u || "disallowed_useragent" in u)) return true
        val t = title.orEmpty().lowercase()
        return t.isNotBlank() && BLOCKED_TITLES.any { it in t }
    }

    /**
     * Chrome'da açılacak adres: engel sayfasının "continue" hedefi (http/https) varsa oturum açma o hedefe döner; yoksa hesap
     * sayfası. Engel sayfasının kendisi açılmaz (Chrome'da da "reddedildi" görünürdü).
     */
    fun chromeTarget(url: String?): String {
        val fallback = "https://accounts.google.com/"
        val query = url?.let { runCatching { java.net.URI(it.trim()).rawQuery }.getOrNull() } ?: return fallback
        val cont = query.split('&').firstOrNull { it.startsWith("continue=") }?.substringAfter('=')
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: return fallback
        return "https://accounts.google.com/ServiceLogin?continue=" + java.net.URLEncoder.encode(cont, "UTF-8")
    }

    fun chromeInstalled(ctx: Context): Boolean =
        runCatching { ctx.packageManager.getPackageInfo(CHROME, 0); true }.getOrDefault(false)

    /**
     * Adresi Chrome'da açar: Chrome kuruluysa Custom Tab (kütüphanesiz: oturum ekstrası ile), değilse herhangi bir tarayıcıda
     * ACTION_VIEW. Başarısızsa false.
     */
    fun openInChrome(ctx: Context, url: String): Boolean {
        val uri = Uri.parse(url)
        val base = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (chromeInstalled(ctx)) {
            val tab = Intent(base).setPackage(CHROME).apply {
                // androidx.browser olmadan Custom Tab: oturum anahtarı (boş bağlayıcı) Chrome'a "özel sekme" der.
                putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })
            }
            if (start(ctx, tab)) return true
        }
        return start(ctx, base)
    }

    private fun start(ctx: Context, intent: Intent): Boolean = try {
        ctx.startActivity(intent); true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
