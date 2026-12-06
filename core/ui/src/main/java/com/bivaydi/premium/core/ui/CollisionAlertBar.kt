package com.bivaydi.premium.core.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * ≈ çarpışma UYARISI görseli: ekranın üst kenarında nabız gibi atan kırmızı şerit + kısa etiket.
 * Tahmine dayalıdır ("Tahmini · yalnız uyarı"); araca hiçbir komut göndermez. Yalnız uyarı etkinken çizilir
 * (en fazla birkaç saniye), bu yüzden nabız sürüşte kalıcı dikkat dağıtmaz.
 *
 * @param showLabel Dar yerlerde (Kokpit yol görünümü) yalnız şerit için false.
 */
@Composable
fun CollisionAlertBar(
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    color: Color = LocalApplePalette.current.red,
) {
    val pulse = rememberInfiniteTransition(label = "fcw")
    val a by pulse.animateFloat(
        0.55f, 1f, infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse), label = "fcwAlpha",
    )
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            drawRect(Brush.verticalGradient(listOf(color.copy(alpha = a), color.copy(alpha = 0f))))
        }
        if (showLabel) {
            Text(
                "≈ Çarpışma riski · Tahmini · yalnız uyarı",
                style = textStyle(14.sp, FontWeight.SemiBold, Color.White),
                maxLines = 1,
                modifier = Modifier
                    .background(color.copy(alpha = 0.92f), RoundedCornerShape(50))
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
    }
}
