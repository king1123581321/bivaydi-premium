package com.bivaydi.premium.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * Araç kontrol çubuğunun kendi çizgi simgeleri (24×24 görünüm kutusu; ince-orta çizgi, yuvarlak uç — SF Symbols hissi).
 * Apple ya da BYD simgesi kopyalanmaz; Material'da karşılığı olmayan kavramlar (koltuk, ön cam buğusu, fan,
 * bölünmüş ekran, sistem ana ekranı) için özgün çizimler. [androidx.compose.material3.Icon] renk tonunu uygular.
 */
object CarBarGlyphs {
    private const val STROKE = 1.9f
    private const val STROKE_THIN = 1.7f

    private fun glyph(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .apply(block).build()

    private fun ImageVector.Builder.line(width: Float = STROKE, pathBuilder: PathBuilder.() -> Unit) {
        path(
            fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = pathBuilder,
        )
    }

    private fun PathBuilder.roundRect(l: Float, t: Float, r: Float, b: Float, rad: Float) {
        moveTo(l + rad, t)
        lineTo(r - rad, t)
        quadTo(r, t, r, t + rad)
        lineTo(r, b - rad)
        quadTo(r, b, r - rad, b)
        lineTo(l + rad, b)
        quadTo(l, b, l, b - rad)
        lineTo(l, t + rad)
        quadTo(l, t, l + rad, t)
        close()
    }

    /** Koltuk (yandan): sırtlık + oturak + ayak. */
    val Seat: ImageVector by lazy {
        glyph("CarBarSeat") {
            line {
                moveTo(7.2f, 4.6f)
                lineTo(8.9f, 13.2f)
                quadTo(9.3f, 15f, 11.1f, 15f)
                lineTo(16.6f, 15f)
                quadTo(18.2f, 15f, 18.2f, 16.6f)
            }
            line {
                moveTo(13.5f, 15f)
                lineTo(13.5f, 19.5f)
                moveTo(10f, 19.5f)
                lineTo(17f, 19.5f)
            }
        }
    }

    /** Ön cam buğu çözme: cam çerçevesi + üç dalgalı yükselen hava. */
    val Defrost: ImageVector by lazy {
        glyph("CarBarDefrost") {
            line {
                moveTo(3.5f, 8.5f)
                quadTo(12f, 4.5f, 20.5f, 8.5f)
                lineTo(18.8f, 18.5f)
                quadTo(12f, 16.8f, 5.2f, 18.5f)
                close()
            }
            line(STROKE_THIN) {
                listOf(8.6f, 12f, 15.4f).forEach { x ->
                    moveTo(x, 15.2f)
                    quadTo(x - 1.2f, 13.9f, x, 12.6f)
                    quadTo(x + 1.2f, 11.3f, x, 10f)
                }
            }
        }
    }

    /** Fan: göbek + üç kanat (120° aralıkla). */
    val Fan: ImageVector by lazy {
        glyph("CarBarFan") {
            line {
                moveTo(13.6f, 12f)
                arcTo(1.6f, 1.6f, 0f, false, true, 10.4f, 12f)
                arcTo(1.6f, 1.6f, 0f, false, true, 13.6f, 12f)
                close()
            }
            line {
                for (k in 0 until 3) {
                    val a = Math.toRadians(k * 120.0)
                    fun rx(x: Float, y: Float) = (12f + (x - 12f) * cos(a) - (y - 12f) * sin(a)).toFloat()
                    fun ry(x: Float, y: Float) = (12f + (x - 12f) * sin(a) + (y - 12f) * cos(a)).toFloat()
                    moveTo(rx(12f, 10.2f), ry(12f, 10.2f))
                    curveTo(rx(11.2f, 6.5f), ry(11.2f, 6.5f), rx(13.5f, 3.8f), ry(13.5f, 3.8f), rx(16f, 4.6f), ry(16f, 4.6f))
                    curveTo(rx(18f, 5.3f), ry(18f, 5.3f), rx(17f, 8.8f), ry(17f, 8.8f), rx(13.6f, 11.1f), ry(13.6f, 11.1f))
                }
            }
        }
    }

    /** Bölünmüş ekran: yan yana iki pencere. */
    val Split: ImageVector by lazy {
        glyph("CarBarSplit") {
            line {
                roundRect(3f, 5f, 10.6f, 19f, 2.4f)
                roundRect(13.4f, 5f, 21f, 19f, 2.4f)
            }
        }
    }

    /** Sistemin (BYD) ana ekranı: 2×2 uygulama ızgarası (kendi Ana ekran simgemizden ayrışsın). */
    val SystemHome: ImageVector by lazy {
        glyph("CarBarSystemHome") {
            line {
                roundRect(4f, 4f, 10.5f, 10.5f, 2.2f)
                roundRect(13.5f, 4f, 20f, 10.5f, 2.2f)
                roundRect(4f, 13.5f, 10.5f, 20f, 2.2f)
                roundRect(13.5f, 13.5f, 20f, 20f, 2.2f)
            }
        }
    }
}
