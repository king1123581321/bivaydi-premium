package com.bivaydi.premium.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Sürüş durumu (Park → Sürüş). Kökte sağlanır; ekran geçişleri sürüşte sadeleşir (ölçek yok, kısa soluklaşma).
 * Sağlanmamışsa false (park).
 */
val LocalDriving = compositionLocalOf { false }

/**
 * Paletin tüm renklerini [Motion.theme] (1200 ms, cubic-bezier(0.22, 1, 0.36, 1)) ile hedefe kaydırır:
 * duvar kâğıdı teması değişince ya da gece↔gündüz geçişinde arayüz yumuşakça yeni renklere oturur.
 * Ton bayrağı ([ApplePalette.dark]) hemen değişir; renkler akar.
 */
@Composable
fun animatePalette(target: ApplePalette, spec: AnimationSpec<Color> = Motion.theme()): ApplePalette {
    val background = anim(target.background, spec, "pBg")
    val label = anim(target.label, spec, "pLabel")
    val secondaryLabel = anim(target.secondaryLabel, spec, "pLabel2")
    val tertiaryLabel = anim(target.tertiaryLabel, spec, "pLabel3")
    val separator = anim(target.separator, spec, "pSep")
    val fill = anim(target.fill, spec, "pFill")
    val material = anim(target.material, spec, "pMat")
    val materialEdge = anim(target.materialEdge, spec, "pMatEdge")
    val blue = anim(target.blue, spec, "pBlue")
    val green = anim(target.green, spec, "pGreen")
    val orange = anim(target.orange, spec, "pOrange")
    val red = anim(target.red, spec, "pRed")
    val indigo = anim(target.indigo, spec, "pIndigo")
    val purple = anim(target.purple, spec, "pPurple")
    val teal = anim(target.teal, spec, "pTeal")
    val pink = anim(target.pink, spec, "pPink")
    val gray = anim(target.gray, spec, "pGray")
    val surface = anim(target.surface, spec, "pSurface")
    val surfaceElevated = anim(target.surfaceElevated, spec, "pSurface2")
    val border = anim(target.border, spec, "pBorder")
    return ApplePalette(
        dark = target.dark, background = background, label = label, secondaryLabel = secondaryLabel,
        tertiaryLabel = tertiaryLabel, separator = separator, fill = fill, material = material, materialEdge = materialEdge,
        blue = blue, green = green, orange = orange, red = red, indigo = indigo, purple = purple, teal = teal, pink = pink,
        gray = gray, surface = surface, surfaceElevated = surfaceElevated, border = border,
    )
}

@Composable
private fun anim(c: Color, spec: AnimationSpec<Color>, label: String): Color = animateColorAsState(c, spec, label = label).value

/**
 * Ekran girişi (HMI Kit `transitionScreens`): park hâlinde 0.94 → 1 ölçek + saydamlık, [Motion.screen] yayı
 * (response 0.42 s, damping 0.82). Sürüşte ([drive]) ölçek yok, [Motion.ShortMs] soluklaşma — dikkat dağıtmaz.
 * Bulanıklık kullanılmaz (minSdk 29, canlı harita/kamera üstünde sabit kare süresi).
 */
@Composable
fun Modifier.screenEnter(drive: Boolean = LocalDriving.current): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (drive) progress.animateTo(1f, tween(Motion.ShortMs)) else progress.animateTo(1f, Motion.screen())
    }
    return this.graphicsLayer {
        val v = progress.value
        alpha = v.coerceIn(0f, 1f)
        if (!drive) {
            val s = Motion.ScreenEnterScale + (1f - Motion.ScreenEnterScale) * v
            scaleX = s
            scaleY = s
        }
    }
}
