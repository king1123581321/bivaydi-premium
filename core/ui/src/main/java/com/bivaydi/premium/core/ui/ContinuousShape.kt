package com.bivaydi.premium.core.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.min

/**
 * Apple "sürekli köşe" (continuous corner / squircle): köşe eğriliği düz kenara aniden değil, yumuşakça geçer.
 * iOS'un yuvarlak dikdörtgen eğrisinin yaygın yaklaşımı (köşe başına 3 kübik eğri, kenara 1.5287·r'den başlar).
 * [corner] = görünen köşe yarıçapı; kısa kenarın yarısına göre sınırlanır.
 * [fraction] verilirse yarıçap kısa kenarın oranıdır (uygulama simgesi: ≈0.2237).
 */
@Immutable
class ContinuousRoundedShape private constructor(private val corner: Dp?, private val fraction: Float?) : Shape {

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val shortSide = min(size.width, size.height)
        val wanted = fraction?.let { shortSide * it } ?: with(density) { (corner ?: Dp(0f)).toPx() }
        val r = min(wanted, shortSide / 2f / EDGE).coerceAtLeast(0f)
        return Outline.Generic(continuousPath(size, r))
    }

    override fun equals(other: Any?): Boolean =
        other is ContinuousRoundedShape && other.corner == corner && other.fraction == fraction

    override fun hashCode(): Int = 31 * (corner?.hashCode() ?: 0) + (fraction?.hashCode() ?: 0)

    override fun toString(): String = "ContinuousRoundedShape(corner=$corner, fraction=$fraction)"

    companion object {
        /** Sabit köşe yarıçapı (kartlar, 28–44dp). */
        operator fun invoke(corner: Dp) = ContinuousRoundedShape(corner, null)

        /** Kısa kenarın oranı kadar yarıçap (uygulama simgesi squircle'ı). */
        fun ofFraction(fraction: Float) = ContinuousRoundedShape(null, fraction)

        /** Uygulama simgesi maskesi (iOS simge oranı). */
        val AppIcon = ofFraction(0.2237f)

        private const val EDGE = 1.52866483f

        /**
         * Bir köşenin eğri noktaları (u = gelen kenar boyunca köşeden uzaklık, v = giden kenar boyunca), r birimiyle.
         * Sıra: [line, c1, c2, end, line, c1, c2, end, line, c1, c2, end] biçiminde düz okunur.
         */
        private val CORNER = floatArrayOf(
            1.52866471f, 0f,
            1.08849323f, 0f, 0.86840689f, 0f, 0.66993427f, 0.06549600f,
            0.63149399f, 0.07491100f,
            0.37282392f, 0.16905899f, 0.16905899f, 0.37282392f, 0.07491100f, 0.63149399f,
            0.06549600f, 0.66993427f,
            0f, 0.86840689f, 0f, 1.08849323f, 0f, 1.52866471f,
        )

        /** Sürekli köşeli yol (Compose [Path]); bitmap maskesi için `asAndroidPath()` ile de kullanılır. */
        fun continuousPath(size: Size, r: Float): Path {
            val w = size.width
            val h = size.height
            val path = Path()
            if (r <= 0f) {
                path.addRect(androidx.compose.ui.geometry.Rect(0f, 0f, w, h))
                return path
            }
            // Köşe: (köşe noktası, gelen yön, giden yön) — saat yönünde TR, BR, BL, TL.
            val corners = arrayOf(
                floatArrayOf(w, 0f, 1f, 0f, 0f, 1f),
                floatArrayOf(w, h, 0f, 1f, -1f, 0f),
                floatArrayOf(0f, h, -1f, 0f, 0f, -1f),
                floatArrayOf(0f, 0f, 0f, -1f, 1f, 0f),
            )
            fun pt(c: FloatArray, u: Float, v: Float) = Offset(
                c[0] - u * r * c[2] + v * r * c[4],
                c[1] - u * r * c[3] + v * r * c[5],
            )
            path.moveTo(EDGE * r, 0f)
            for (c in corners) {
                val k = CORNER
                pt(c, k[0], k[1]).let { path.lineTo(it.x, it.y) }
                cubic(path, pt(c, k[2], k[3]), pt(c, k[4], k[5]), pt(c, k[6], k[7]))
                pt(c, k[8], k[9]).let { path.lineTo(it.x, it.y) }
                cubic(path, pt(c, k[10], k[11]), pt(c, k[12], k[13]), pt(c, k[14], k[15]))
                pt(c, k[16], k[17]).let { path.lineTo(it.x, it.y) }
                cubic(path, pt(c, k[18], k[19]), pt(c, k[20], k[21]), pt(c, k[22], k[23]))
            }
            path.close()
            return path
        }

        private fun cubic(path: Path, a: Offset, b: Offset, end: Offset) =
            path.cubicTo(a.x, a.y, b.x, b.y, end.x, end.y)
    }
}
