package com.bivaydi.premium.core.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import kotlin.math.pow

/**
 * Canlı harita kaynaklarının (Leaflet WebView, DiPlay gömülü CarPlay haritası) "ilk kare çizildi / artık çizmiyor"
 * bildirimi. Gösterge penceresi ([source] başına) bunu dinler; harita 3 sn içinde kare üretmezse kendi vektör
 * yedeğini çizer. Sağlanmamışsa (null) kimse dinlemiyordur. Yalnız görüntü durumu; araca hiçbir şey yazılmaz.
 */
val LocalMapFrameReporter = staticCompositionLocalOf<((source: String, ready: Boolean) -> Unit)?> { null }

/**
 * "Kadran temayı izlesin": gösterge paleti (projeksiyon tasarımları, Kadran Atölyesi, BYD penceresi kapsülleri)
 * seçili duvar kâğıdının koyu/açık tonunu ve temasını ([WallpaperTheme]) alır.
 * Yalnız arayüz; araca (ortam ışığı dahil) hiçbir komut gönderilmez. Saf fonksiyonlar, birim testli.
 */
object ClusterTheme {
    /** Koyu zeminde vurgu en az bu parlaklıkta (≈ 3:1 kontrast, #0F1115 üstünde). */
    const val DARK_MIN_LUMINANCE = 0.12f
    /** Vurgu kutusundaki beyaz ok okunabilsin (≈ 3:1): vurgu bundan parlak olmaz. */
    const val MAX_LUMINANCE_FOR_WHITE = 0.30f
    /** Açık zeminde (#F2F2F7) ≈ 3:1 kontrast için üst sınır. */
    const val LIGHT_MAX_LUMINANCE = 0.26f

    /** WCAG göreli parlaklık (sRGB → doğrusal). */
    fun relativeLuminance(c: Color): Float {
        fun lin(v: Float): Double = if (v <= 0.04045f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return (0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)).toFloat()
    }

    private fun mix(a: Color, b: Color, t: Float): Color {
        val f = t.coerceIn(0f, 1f)
        // Color(Float…) aralık dışını reddeder: kayan nokta taşmasına karşı sıkıştır.
        fun ch(x: Float, y: Float) = (x + (y - x) * f).coerceIn(0f, 1f)
        return Color(red = ch(a.red, b.red), green = ch(a.green, b.green), blue = ch(a.blue, b.blue), alpha = 1f)
    }

    /**
     * Vurguyu zemine göre okunur aralığa çeker (ton korunur, yalnız beyaz/siyahla karıştırılır):
     * koyu zemin → [DARK_MIN_LUMINANCE, MAX_LUMINANCE_FOR_WHITE], açık zemin → ≤ [LIGHT_MAX_LUMINANCE].
     */
    fun readableAccent(accent: Color, dark: Boolean): Color {
        val opaque = accent.copy(alpha = 1f)
        val min = if (dark) DARK_MIN_LUMINANCE else 0f
        val max = if (dark) MAX_LUMINANCE_FOR_WHITE else LIGHT_MAX_LUMINANCE
        val l = relativeLuminance(opaque)
        if (l in min..max) return opaque
        val target = if (l < min) Color.White else Color.Black
        var c = opaque
        for (step in 1..20) {
            c = mix(opaque, target, step * 0.05f)
            val lc = relativeLuminance(c)
            if (lc in min..max) return c
        }
        return c
    }

    /**
     * Gösterge paleti ("Kadran temayı izlesin"). [follow] kapalıysa ya da duvar kâğıdı yoksa ("Düz") [base] aynen döner.
     * Açıksa ton (koyu/açık) duvar kâğıdından; vurgu, ikincil vurgu, kart/cam tonu, ince ayraç ve ikincil yazı kontrastı
     * seçili temadan ([WallpaperTheme.themedPalette], ≥ 7:1 yazı). Anlam renkleri (yeşil/turuncu/kırmızı) değişmez.
     * Hazır tasarımlar ve Kadran Atölyesi'nin `@accent`, `@accent2`, `@surface`… adlı renkleri bu paletten çözülür.
     */
    fun palette(base: ApplePalette, wallpaper: WallpaperInfo?, follow: Boolean): ApplePalette {
        if (!follow || wallpaper == null) return base
        val tone = when {
            wallpaper.dark == base.dark -> base
            wallpaper.dark -> ApplePalette.Dark
            else -> ApplePalette.Light
        }
        return WallpaperTheme.themedPalette(tone, wallpaper, follow = true)
    }

    /** Palet bir tema vurgusu taşıyor mu (varsayılan sistem mavisi değil): sabit renkli kadranlar buna göre boyanır. */
    fun hasThemeAccent(p: ApplePalette): Boolean = p.blue != ApplePalette.Dark.blue && p.blue != ApplePalette.Light.blue

    /** İkincil vurgu temadan mı geliyor (varsayılan indigo değil). */
    fun hasThemeAccent2(p: ApplePalette): Boolean = p.indigo != ApplePalette.Dark.indigo && p.indigo != ApplePalette.Light.indigo
}
