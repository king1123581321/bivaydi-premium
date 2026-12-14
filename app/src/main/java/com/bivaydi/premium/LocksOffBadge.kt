package com.bivaydi.premium

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.StatusDot
import com.bivaydi.premium.core.ui.TopBadgeTokens
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.settings.AppSettings

/**
 * "Tüm sürüş kilitlerini kaldır" ve/veya "Araç konfor kontrolleri (deneysel)" açıkken kalıcı turuncu kapsül(ler). Varsayılan: içerik alanının sağ üst köşesi (kart
 * köşesinin kavsine oturur; üst ortadaki segment seçicileri ve bölünmüş ekran noktalarını örtmez). Tam ekran
 * katmanlarda çağıran [alignment] verir.
 */
@Composable
fun LocksOffBadge(settings: AppSettings, alignment: Alignment = Alignment.TopEnd) {
    val off by settings.allLocksOff.collectAsStateWithLifecycle()
    val comfort by settings.comfortControls.collectAsStateWithLifecycle()
    // Telefon uygulaması uzak oturumu: "Telefon bağlı · kamera izleniyor" (gizli izleme yok; her üst katmanda görünür).
    val phone by com.bivaydi.premium.link.PhoneLinkIndicator.text.collectAsStateWithLifecycle()
    if (!off && !comfort && phone == null) return
    val p = LocalApplePalette.current
    Box(Modifier.fillMaxSize().padding(TopBadgeTokens.Inset), contentAlignment = alignment) {
        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            phone?.let { OrangeCapsule(it, p.blue) }
            if (off) OrangeCapsule("Kilitler kapalı")
            // Konfor komutları açık (CLAUDE.md 2026-12-14: açıkken turuncu rozet).
            if (comfort) OrangeCapsule("Araç komutları açık")
        }
    }
}

@Composable
private fun OrangeCapsule(text: String, color: Color? = null) {
    val p = LocalApplePalette.current
    Row(
        Modifier.height(TopBadgeTokens.Height).clip(RoundedCornerShape(50)).background(color ?: p.orange)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(Color.White, 6.dp)
        Text(
            text,
            style = textStyle(TopBadgeTokens.Text, FontWeight.SemiBold, Color.White),
            maxLines = 1, modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/**
 * Dock'taki "kilitler kapalı" kapsülü (klasik dock: saatin altı / yanı). Dock'un durum bölgesi dar olduğundan kısa metin
 * ("Kilit yok"; erişilebilirlik açıklaması tam). [vertical] → yan dock (88dp): iki satır, ortalı.
 * İçerik alanına binmez; tam ekran içerikte dock çekildiğinde [LocksOffBadge] köşede gösterilir.
 */
@Composable
fun LocksOffDockBadge(settings: AppSettings, vertical: Boolean) {
    val off by settings.allLocksOff.collectAsStateWithLifecycle()
    val comfort by settings.comfortControls.collectAsStateWithLifecycle()
    if (!off && !comfort) return
    val p = LocalApplePalette.current
    val shape = RoundedCornerShape(if (vertical) 12.dp else 50.dp)
    // İkisi birden açıksa kısa ortak metin; dock dar.
    val label = when {
        off && comfort -> if (vertical) "Kilit yok\nKomut" else "Kilit yok · Komut"
        off -> if (vertical) "Kilit\nyok" else "Kilit yok"
        else -> if (vertical) "Araç\nkomut" else "Araç komut"
    }
    Text(
        label,
        style = textStyle(TopBadgeTokens.Text, FontWeight.SemiBold, Color.White),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        maxLines = 2,
        modifier = Modifier.semantics {
            contentDescription = listOfNotNull(
                "Tüm sürüş kilitleri kapalı".takeIf { off }, "Araç konfor komutları açık".takeIf { comfort },
            ).joinToString(", ")
        }
            .clip(shape).background(p.orange)
            .padding(horizontal = if (vertical) 10.dp else 12.dp, vertical = 4.dp),
    )
}
