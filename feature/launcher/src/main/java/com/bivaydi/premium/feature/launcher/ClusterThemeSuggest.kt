package com.bivaydi.premium.feature.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.GlassLevel
import com.bivaydi.premium.core.ui.IconSize
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.ui.Radius
import com.bivaydi.premium.core.ui.SecondaryTouchTarget
import com.bivaydi.premium.core.ui.Space
import com.bivaydi.premium.core.ui.TouchTarget
import com.bivaydi.premium.core.ui.TypeScale
import com.bivaydi.premium.core.ui.WallpaperInfo
import com.bivaydi.premium.core.ui.glass
import com.bivaydi.premium.core.ui.textStyle

/**
 * Tema kategorisi ([WallpaperInfo.style]) → önerilen kadran tasarımı. Yalnız öneridir: "Uygula" ile seçilir,
 * kendiliğinden değiştirilmez. Saf; birim testli.
 *  - space (uzay): Precision Minimal — dev hız, ince yay; koyu, boş alan bol.
 *  - nature (doğa): Overland — GPS pusulası ve rakım.
 *  - tech (teknoloji/otopilot): EV Flow — güç/rejen ve batarya yayları.
 *  - abstract (soyut/imza): Halkalar — tema vurgusunu en geniş yüzeyde taşıyan halkalar.
 */
object ClusterThemeSuggest {
    fun forStyle(style: String?): ClusterDesign? = when (style) {
        "space" -> ClusterDesign.PRECISION_MINIMAL
        "nature" -> ClusterDesign.OVERLAND
        "tech" -> ClusterDesign.EV_FLOW
        "abstract" -> ClusterDesign.RINGS
        else -> null
    }

    /** Gösterilecek öneri: tema izleniyor, kategori biliniyor ve önerilen zaten seçili değil. */
    fun suggestion(style: String?, current: ClusterDesign, follow: Boolean): ClusterDesign? =
        forStyle(style)?.takeIf { follow && it != current }
}

/**
 * "Önerilen kadran: X — Uygula" satırı (cam kapsül, ≥64dp). Öneri yoksa hiçbir şey çizmez.
 * [info] = ekrandaki duvar kâğıdı (otomatik gece/gündüz eşi dahil).
 */
@Composable
fun ClusterSuggestionRow(
    p: ApplePalette,
    info: WallpaperInfo?,
    current: ClusterDesign,
    follow: Boolean,
    onApply: (ClusterDesign) -> Unit,
    modifier: Modifier = Modifier,
) {
    val suggested = ClusterThemeSuggest.suggestion(info?.style, current, follow) ?: return
    CompositionLocalProvider(LocalApplePalette provides p) {
        Row(
            modifier.fillMaxWidth().heightIn(min = TouchTarget).glass(p, Radius.Group, GlassLevel.Regular)
                .padding(horizontal = Space.S3, vertical = Space.S1),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.S2),
        ) {
            Icon(Icons.Rounded.Speed, contentDescription = null, tint = p.blue, modifier = Modifier.size(IconSize.Control))
            Column(Modifier.weight(1f)) {
                Text(
                    "Önerilen kadran: ${suggested.title}",
                    style = textStyle(TypeScale.Headline, FontWeight.SemiBold, p.label), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${info?.baseName ?: "Tema"} temasına uyar · renkler temadan gelir",
                    style = textStyle(TypeScale.Footnote, FontWeight.Medium, p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            PillButton("Uygula", onClick = { onApply(suggested) }, primary = true, modifier = Modifier.heightIn(min = SecondaryTouchTarget))
        }
    }
}
