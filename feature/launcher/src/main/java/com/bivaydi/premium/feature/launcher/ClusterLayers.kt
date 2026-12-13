package com.bivaydi.premium.feature.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * Kadran katmanı yuvası. Başka modüllerin gösterge içerikleri (ör. feature:navigation'daki sürüş sahnesi)
 * launcher'a bağımlılık doğurmadan buradan takılır: uygulama kökü (Presentation `projected` içeriği ve
 * ClusterCastActivity) [LocalClusterLayers] ile sağlar, tasarımlar yuvayı konumlandırır.
 *
 * - [scene]: Atölye tasarımlarındaki `{"type":"layer","layer":"scene"}` öğesinin içine çizilir
 *   (ayarlarda "sürüş sahnesi göstergede" açık değilse null bırakılır → yuva boş kalır).
 * - Sinyal kamerası penceresi yuva istemez: kendi katmanı kadran içeriğinin son çocuğu olarak en üstte çizilir.
 *
 * Yalnız görüntü; hiçbir katman araca komut göndermez.
 */
class ClusterLayerSlots(
    /** (modifier, gece) → sahne. Hız tasarımda zaten var; sahne kendi hızını göstermemeli. */
    val scene: (@Composable (modifier: Modifier, night: Boolean) -> Unit)? = null,
) {
    fun slot(id: String): (@Composable (Modifier, Boolean) -> Unit)? = when (id) {
        SCENE -> scene
        else -> null
    }

    companion object {
        const val SCENE = "scene"
        val Empty = ClusterLayerSlots()
    }
}

val LocalClusterLayers = staticCompositionLocalOf { ClusterLayerSlots.Empty }
