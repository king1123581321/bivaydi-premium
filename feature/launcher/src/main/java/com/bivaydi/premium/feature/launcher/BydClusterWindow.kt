package com.bivaydi.premium.feature.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.textStyle

/**
 * Aracın kendi göstergesindeki BYD harita penceresi için görünüm (DiLink 5 "shared_…_0" ekranı).
 * BYD hız, kW, batarya, menzil ve vitesi zaten kendi alanlarında gösterir; burada TEKRAR EDİLMEZ.
 * Pencereyi harita doldurur; bilgi, BYD okumalarından uzak güvenli orta bölgeye (genişliğin ~%35–64'ü,
 * yüksekliğin ~%16–75'i; DiPlay'in ölçümü) sığdırılır.
 */
@Composable
fun BydClusterWindow(p: ApplePalette, nav: NavSummary, mapSlot: MapSlot, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black)) {
        val w = maxWidth
        val h = maxHeight
        mapSlot(Modifier.fillMaxSize(), !p.dark)
        // Okunurluk için kenarlara doğru kararan örtü (BYD okumaları kenarlarda)
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 0.55f), 0.3f to Color.Transparent,
                    0.7f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f),
                ),
            ),
        )
        val safeW = w * 0.29f
        val left = w * 0.355f
        val ins = nav.instruction
        Column(
            Modifier.offset(x = left, y = h * 0.16f).width(safeW),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (ins != null) {
                Row(
                    Modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xE60B111C))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(p.blue), contentAlignment = Alignment.Center) {
                        TurnGlyph(ins.maneuver, Color.White, Modifier.size(24.dp))
                    }
                    Column {
                        Text(distanceText(ins.distanceMeters), style = textStyle(22.sp, FontWeight.SemiBold, Color.White), maxLines = 1)
                        if (ins.street.isNotBlank()) {
                            Text(ins.street, style = textStyle(12.sp, FontWeight.Medium, Color(0xFFB8C0CC)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            nav.cameraAheadM?.let {
                Text(
                    "HIZ KAMERASI · $it m",
                    style = textStyle(12.sp, FontWeight.Bold, Color.White),
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(p.orange).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        // Alt: varış · kalan km · süre (yalnız rota varken)
        if (nav.eta != null || nav.remainingKm != null) {
            Row(
                Modifier.offset(x = left, y = h * 0.66f).width(safeW).height(28.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val parts = listOfNotNull(
                    nav.eta,
                    nav.remainingKm?.let { "%.1f km".format(it).replace('.', ',') },
                    nav.remainingMin?.let { "$it dk" },
                ).joinToString("  ·  ")
                Text(
                    parts,
                    style = textStyle(14.sp, FontWeight.SemiBold, Color.White),
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xCC0B111C)).padding(horizontal = 12.dp, vertical = 4.dp),
                    maxLines = 1,
                )
            }
        }
    }
}
