package com.bivaydi.companion

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.browser.customtabs.CustomTabsClient
import com.google.androidbrowserhelper.trusted.TwaLauncher

/**
 * Başlatıcı: sunucu adresi kayıtlıysa PWA'yı açar — Chrome (ya da TWA destekli tarayıcı) varsa Trusted Web Activity
 * (Web Push bildirimleri bu uygulamanın kanalına düşer), yoksa ya da kullanıcı seçtiyse uygulama içi WebView.
 * Adres yoksa ya da simgeye uzun basıp "Sunucu adresi" seçildiyse kurulum ekranı.
 */
class MainActivity : Activity() {
    private var twa: TwaLauncher? = null
    private var launched = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Notifications.ensureChannel(this)
        askNotificationPermissionOnce()
        val origin = Prefs.origin(this)
        if (origin == null || intent?.action == ACTION_SETUP) showSetup(origin) else open(origin)
    }

    override fun onRestart() {
        super.onRestart()
        // TWA'dan geri dönüldü: başlatıcı ekranı boş kalmasın.
        if (launched) finish()
    }

    override fun onDestroy() {
        twa?.destroy()
        super.onDestroy()
    }

    private fun askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val p = getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
        if (p.getBoolean(KEY_ASKED, false)) return
        p.edit().putBoolean(KEY_ASKED, true).apply()
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    private fun open(origin: String) {
        val provider = runCatching { CustomTabsClient.getPackageName(this, null) }.getOrNull()
        if (!Prefs.forceWebView(this) && provider != null) {
            launched = true
            twa = TwaLauncher(this).also { it.launch(Uri.parse("$origin/")) }
        } else {
            startActivity(Intent(this, WebShellActivity::class.java).putExtra(WebShellActivity.EXTRA_ORIGIN, origin))
            finish()
        }
    }

    // ------------------------------------------------------------------ kurulum ekranı (koddan; düzen dosyası yok)

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun showSetup(current: String?) {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(56), dp(28), dp(28))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        col.addView(ImageView(this).apply { setImageResource(R.mipmap.ic_launcher) }, LinearLayout.LayoutParams(dp(88), dp(88)))
        col.addView(TextView(this).apply {
            text = "Aracınıza bağlanın"
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f); typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER; setPadding(0, dp(20), 0, dp(8))
        })
        col.addView(TextView(this).apply {
            text = "Bağlantı sunucusunun adresini girin (araçta Ayarlar → Telefon uygulaması ekranında yazar), ör. 1-2-3-4.sslip.io"
            setTextColor(getColor(R.color.text2)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(24))
        })
        val field = EditText(this).apply {
            setText(current ?: BuildConfig.LINK_URL)
            hint = "https://…"
            setTextColor(Color.WHITE); setHintTextColor(getColor(R.color.text2))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            isSingleLine = true
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(getColor(R.color.card)) }
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        col.addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val webOnly = CheckBox(this).apply {
            text = "Uygulama içi görünüm (WebView) kullan"
            setTextColor(getColor(R.color.text2))
            isChecked = Prefs.forceWebView(this@MainActivity)
            setPadding(dp(4), dp(12), 0, dp(12))
        }
        col.addView(webOnly)
        val error = TextView(this).apply { setTextColor(Color.rgb(255, 159, 10)); setPadding(0, dp(4), 0, dp(4)) }
        col.addView(error)
        val go = Button(this).apply {
            text = "Bağlan"
            setTextColor(Color.WHITE); isAllCaps = false; setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(getColor(R.color.blue)) }
        }
        col.addView(go, LinearLayout.LayoutParams(MATCH_PARENT, dp(56)).apply { topMargin = dp(12) })
        col.addView(TextView(this).apply {
            text = "Chrome kuruluysa uygulama Chrome altyapısıyla tam ekran açılır ve nöbetçi bildirimleri arka planda da gelir. " +
                "Görüntü ve ses sunucudan geçmez; araçla telefon arasında uçtan uca şifreli akar."
            setTextColor(getColor(R.color.text2)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setPadding(0, dp(20), 0, 0)
        })

        val submit = {
            val origin = ServerUrl.normalize(field.text?.toString())
            if (origin == null) {
                error.text = "Geçerli bir HTTPS adresi girin (http:// kabul edilmez)."
            } else {
                Prefs.save(this, origin, webOnly.isChecked)
                open(origin)
            }
        }
        go.setOnClickListener { submit() }
        field.setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_GO) { submit(); true } else false }
        setContentView(ScrollView(this).apply { addView(col); setBackgroundColor(getColor(R.color.bg)) })
    }

    companion object {
        const val ACTION_SETUP = "com.bivaydi.companion.SETUP"
        private const val KEY_ASKED = "asked_notifications"
    }
}

object Prefs {
    const val FILE = "companion"
    private const val KEY_ORIGIN = "origin"
    private const val KEY_WEBVIEW = "force_webview"

    /** Kayıtlı adres. İlk açılışta kurulum ekranı derlemedeki adresi (BuildConfig.LINK_URL) önerir; sahibi onaylar. */
    fun origin(c: Context): String? =
        ServerUrl.normalize(c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_ORIGIN, null))

    fun forceWebView(c: Context): Boolean = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_WEBVIEW, false)

    fun save(c: Context, origin: String, webView: Boolean) {
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY_ORIGIN, origin).putBoolean(KEY_WEBVIEW, webView).apply()
    }
}
