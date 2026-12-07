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
 * "Tüm sürüş kilitlerini kaldır" açıkken kalıcı turuncu kapsül. Varsayılan: içerik alanının sağ üst köşesi (kart
 * köşesinin kavsine oturur; üst ortadaki segment seçicileri ve bölünmüş ekran noktalarını örtmez). Tam ekran
 * katmanlarda çağıran [alignment] verir.
 */
@Composable
fun LocksOffBadge(settings: AppSettings, alignment: Alignment = Alignment.TopEnd) {
    val off by settings.allLocksOff.collectAsStateWithLifecycle()
    if (!off) return
    val p = LocalApplePalette.current
    Box(Modifier.fillMaxSize().padding(TopBadgeTokens.Inset), contentAlignment = alignment) {
        Row(
            Modifier.height(TopBadgeTokens.Height).clip(RoundedCornerShape(50)).background(p.orange)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(Color.White, 6.dp)
            Text(
                "Kilitler kapalı",
                style = textStyle(TopBadgeTokens.Text, FontWeight.SemiBold, Color.White),
                maxLines = 1, modifier = Modifier.padding(start = 8.dp),
            )
        }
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
    if (!off) return
    val p = LocalApplePalette.current
    val shape = RoundedCornerShape(if (vertical) 12.dp else 50.dp)
    Text(
        if (vertical) "Kilit\nyok" else "Kilit yok",
        style = textStyle(TopBadgeTokens.Text, FontWeight.SemiBold, Color.White),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        maxLines = 2,
        modifier = Modifier.semantics { contentDescription = "Tüm sürüş kilitleri kapalı" }
            .clip(shape).background(p.orange)
            .padding(horizontal = if (vertical) 10.dp else 12.dp, vertical = 4.dp),
    )
}
