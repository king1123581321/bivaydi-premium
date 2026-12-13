package com.bivaydi.premium.feature.launcher

import android.content.Context
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.MinLabelSize
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Gösterge navigasyon tercihleri (yalnız arayüz): harita araçla dönsün mü (araç-yukarı) yoksa kuzey-yukarı mı.
 * Varsayılan araç-yukarı. Presentation ve ClusterCastActivity aynı süreçte [headingUp] akışını izler.
 */
object ClusterNavPrefs {
    private const val PREFS = "cluster_nav"
    private const val KEY_HEADING_UP = "heading_up"
    private val _headingUp = MutableStateFlow(true)
    val headingUp: StateFlow<Boolean> = _headingUp.asStateFlow()
    @Volatile private var loaded = false

    fun ensure(context: Context) {
        if (loaded) return
        loaded = true
        _headingUp.value = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_HEADING_UP, true)
    }

    fun setHeadingUp(context: Context, v: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_HEADING_UP, v).apply()
        _headingUp.value = v
        loaded = true
    }
}

/**
 * Harita yuvasını araçla döndürür ([ClusterNavModel.rotation]). Köşeler boş kalmasın diye harita, pencerenin
 * köşegeni kadar kare çizilip ortadan kırpılır. [headingDeg] null (CarPlay akışı, yön yok) ya da kuzey-yukarı
 * seçiliyse harita dönmez. Kuzey-yukarıda ölçek değişmez (fazladan karo yüklenmez).
 */
@Composable
fun HeadingMap(
    headingUp: Boolean,
    headingDeg: Float?,
    speedKmh: Float,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    val rotate = headingUp && headingDeg != null
    // Kesintisiz açı (durum değil: kompozisyon içinde yazılır, okuma döngüsü oluşturmaz).
    val last = remember { FloatArray(1) }
    val target = ClusterNavModel.rotation(rotate, headingDeg, speedKmh, last[0])
    last[0] = target
    val angle by animateFloatAsState(target, spring(dampingRatio = 1f, stiffness = Spring.StiffnessVeryLow), label = "mapRot")
    BoxWithConstraints(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        if (!rotate) {
            content(Modifier.fillMaxSize())
        } else {
            val side = ClusterNavModel.rotatedSide(maxWidth.value, maxHeight.value).dp
            Box(Modifier.requiredSize(side).graphicsLayer { rotationZ = angle }) { content(Modifier.fillMaxSize()) }
        }
    }
}

/** Sıradaki dönüş kartı: ok kutusu, mesafe, manevra/çıkış, sokak; altında "ardından" satırı. */
@Composable
fun ClusterTurnCard(
    p: ApplePalette,
    ins: HudInstruction,
    then: HudInstruction?,
    fromCarPlay: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier.clusterCard(p, 18.dp).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(13.dp)).background(p.blue), contentAlignment = Alignment.Center) {
                TurnGlyph(ins.maneuver, Color.White, Modifier.size(34.dp))
            }
            Column(Modifier.weight(1f)) {
                if (fromCarPlay) Text("CARPLAY", style = textStyle(11.sp, FontWeight.Bold, p.secondaryLabel), maxLines = 1)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(distanceText(ins.distanceMeters), style = displayNumber(26.sp, FontWeight.SemiBold, p.label), maxLines = 1)
                    ClusterNavModel.exitLabel(ins)?.let {
                        Text(it, style = textStyle(MinLabelSize, FontWeight.SemiBold, p.blue), maxLines = 1, modifier = Modifier.padding(bottom = 3.dp))
                    }
                }
                if (ins.street.isNotBlank()) {
                    Text(ins.street, style = textStyle(MinLabelSize, FontWeight.Medium, p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (then != null && ClusterNavModel.showThen(ins, then)) {
            val soon = ClusterNavModel.thenSoon(then)
            Box(Modifier.padding(vertical = 6.dp).fillMaxWidth().height(1.dp).background(p.separator))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Ardından", style = textStyle(MinLabelSize, FontWeight.Medium, p.secondaryLabel), maxLines = 1)
                Box(
                    Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(if (soon) p.orange else p.fill),
                    contentAlignment = Alignment.Center,
                ) { TurnGlyph(then.maneuver, if (soon) Color.Black else p.label, Modifier.size(18.dp)) }
                Text(
                    distanceText(then.distanceMeters) + (then.street.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                    style = textStyle(MinLabelSize, FontWeight.SemiBold, p.label), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Varış kartı: VARIŞ | KALAN | SÜRE sütunları (yalnız dolu hücreler). */
@Composable
fun ClusterEtaCard(p: ApplePalette, cells: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    if (cells.isEmpty()) return
    Row(
        modifier.clusterCard(p, 16.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
    ) {
        cells.forEachIndexed { i, (label, value) ->
            if (i > 0) Box(Modifier.width(1.dp).height(28.dp).background(p.separator))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, style = textStyle(11.sp, FontWeight.Bold, p.secondaryLabel), maxLines = 1)
                Text(value, style = textStyle(MinLabelSize, FontWeight.SemiBold, p.label), maxLines = 1)
            }
        }
    }
}

/** Hız sınırı rozeti (beyaz, kırmızı halka); aşılınca halka kalınlaşır ve zemin kırmızılaşır. */
@Composable
fun ClusterLimitBadge(limit: Int, over: Boolean, size: Dp = 48.dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(CircleShape).background(if (over) Color(0xFFFFE5E5) else Color.White)
            .border(size * if (over) 0.14f else 0.1f, Color(0xFFE5242B), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text("$limit", style = textStyle((size.value * 0.38f).sp, FontWeight.Bold, Color.Black), maxLines = 1) }
}

internal fun Modifier.clusterCard(p: ApplePalette, corner: Dp): Modifier {
    val shape = RoundedCornerShape(corner)
    return this.clip(shape).background(p.surface.copy(alpha = 0.92f)).border(1.dp, p.border, shape)
}
