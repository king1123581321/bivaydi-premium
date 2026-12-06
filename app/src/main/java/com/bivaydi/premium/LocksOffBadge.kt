package com.bivaydi.premium

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.vehicle.settings.AppSettings

/** "Tüm sürüş kilitlerini kaldır" açıkken üst ortada kalıcı turuncu rozet. */
@Composable
fun LocksOffBadge(settings: AppSettings) {
    val off by settings.allLocksOff.collectAsStateWithLifecycle()
    if (!off) return
    val p = LocalApplePalette.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Text(
            "Kilitler kapalı",
            color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(50)).background(p.orange)
                .padding(horizontal = 14.dp, vertical = 5.dp),
        )
    }
}
