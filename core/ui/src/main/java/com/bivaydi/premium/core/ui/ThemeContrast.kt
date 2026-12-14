package com.bivaydi.premium.core.ui

import androidx.compose.ui.graphics.Color

/**
 * Tema okunurluk denetimi (saf; birim testli). Sürüşteki en kötü durum hesaplanır: duvar kâğıdının en parlak
 * (gecede beyaz) ya da en koyu (gündüzde siyah) pikseli, sürüş perdesi ([WallpaperTokens.scrim], `drive = true`)
 * ve sürüş kart saydamlığı ([WallpaperTokens.PanelAlphaDrive]) üstünde kart; yazı o kartın üstünde.
 * Birincil ve ikincil yazı bu kart üstünde en az [WallpaperTokens.DriveTextContrast] (7:1, WCAG AAA) olmalı.
 */
object ThemeContrast {
    /** WCAG kontrast oranı (1…21); iki renk de opak sayılır. */
    fun ratio(a: Color, b: Color): Float {
        val la = ClusterTheme.relativeLuminance(a.copy(alpha = 1f))
        val lb = ClusterTheme.relativeLuminance(b.copy(alpha = 1f))
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }

    /** [top] rengini (alfasıyla) opak [bottom] üstüne bindirir. */
    fun over(top: Color, bottom: Color): Color {
        val a = top.alpha.coerceIn(0f, 1f)
        fun ch(t: Float, b: Float) = (t * a + b * (1f - a)).coerceIn(0f, 1f)
        return Color(ch(top.red, bottom.red), ch(top.green, bottom.green), ch(top.blue, bottom.blue), 1f)
    }

    /** Sürüşte, en kötü duvar kâğıdı pikseli üstündeki kartın görünen (opak) rengi. */
    fun driveCard(p: ApplePalette): Color {
        val worstPixel = if (p.dark) Color.White else Color.Black
        val scrim = WallpaperTokens.scrim(p, wallpaperDark = p.dark, surface = WallpaperSurface.Home, drive = true)
        val backdrop = over(scrim, worstPixel)
        val card = p.surface.copy(alpha = minOf(p.surface.alpha, WallpaperTokens.PanelAlphaDrive))
        return over(card, backdrop)
    }

    /** Yazının ([text], alfasıyla) sürüş kartı üstündeki kontrastı. */
    fun onDriveCard(p: ApplePalette, text: Color): Float {
        val card = driveCard(p)
        return ratio(over(text, card), card)
    }

    /**
     * İkincil (ve gerekirse birincil) yazıyı birincil yazıya doğru adım adım netleştirerek ≥ 7:1'e çeker.
     * Ton (gece/gündüz), vurgu ve anlam renkleri değişmez.
     */
    fun enforce(p: ApplePalette): ApplePalette {
        val target = WallpaperTokens.DriveTextContrast
        val strongest = if (p.dark) Color.White else Color.Black
        val label = toward(p, p.label, strongest, target)
        val secondary = toward(p, p.secondaryLabel, label, target)
        return if (label == p.label && secondary == p.secondaryLabel) p else p.copy(label = label, secondaryLabel = secondary)
    }

    private fun toward(p: ApplePalette, from: Color, to: Color, target: Float): Color {
        if (onDriveCard(p, from) >= target) return from
        for (step in 1..20) {
            val c = androidx.compose.ui.graphics.lerp(from, to, step * 0.05f)
            if (onDriveCard(p, c) >= target) return c
        }
        return to
    }
}
