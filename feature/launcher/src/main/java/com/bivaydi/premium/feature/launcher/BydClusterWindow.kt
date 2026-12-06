package com.bivaydi.premium.feature.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.CarTokens
import com.bivaydi.premium.core.ui.MinLabelSize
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
                // Manevra kapsülü: SurfaceCard + 1dp BorderSubtle, AccentPrimary manevra kutusu, tabular rakam
                Row(
                    Modifier.clusterPill(18.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(CarTokens.AccentPrimary),
                        contentAlignment = Alignment.Center,
                    ) { TurnGlyph(ins.maneuver, Color.White, Modifier.size(28.dp)) }
                    Column {
                        if (nav.fromCarPlay) SourceTag()
                        Text(distanceText(ins.distanceMeters), style = textStyle(22.sp, FontWeight.SemiBold, CarTokens.TextPrimary), maxLines = 1)
                        if (ins.street.isNotBlank()) {
                            Text(
                                ins.street, style = textStyle(MinLabelSize, FontWeight.Medium, CarTokens.TextSecondary),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            } else if (nav.fromCarPlay && !nav.sourceText.isNullOrBlank()) {
                // CarPlay talimatı manevra/mesafe olarak ayrıştırılamadı: metni olduğu gibi göster (ok uydurulmaz).
                Column(
                    Modifier.clusterPill(18.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SourceTag()
                    Text(
                        nav.sourceText, style = textStyle(MinLabelSize, FontWeight.SemiBold, CarTokens.TextPrimary),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            nav.cameraAheadM?.let {
                // Dikkat: hız kamerası (AccentWarning)
                Text(
                    "HIZ KAMERASI · $it m",
                    style = textStyle(MinLabelSize, FontWeight.Bold, Color.Black), maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(CarTokens.AccentWarning)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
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
                    style = textStyle(MinLabelSize, FontWeight.SemiBold, CarTokens.TextPrimary),
                    modifier = Modifier.clusterPill(14.dp).padding(horizontal = 12.dp, vertical = 4.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** "CARPLAY" kaynak etiketi (yönlendirme CarPlay bildiriminden geliyorsa). */
@Composable
private fun SourceTag() {
    Text("CARPLAY", style = textStyle(11.sp, FontWeight.Bold, CarTokens.TextSecondary), maxLines = 1)
}

/** Gösterge kapsülü: harita üstünde okunur SurfaceCard (%92) + 1dp BorderSubtle; gece/gündüz aynı (BYD göstergesi koyu). */
private fun Modifier.clusterPill(corner: Dp): Modifier {
    val shape = RoundedCornerShape(corner)
    return this.clip(shape).background(CarTokens.SurfaceCard.copy(alpha = 0.92f)).border(1.dp, CarTokens.BorderSubtle, shape)
}
