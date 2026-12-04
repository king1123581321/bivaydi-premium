package com.bivaydi.premium.feature.launcher

import android.content.Context
import android.view.Choreographer
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.filament.Colors
import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.View
import com.google.android.filament.android.UiHelper
import com.google.android.filament.utils.Float3
import com.google.android.filament.utils.Manipulator
import com.google.android.filament.utils.ModelViewer
import com.google.android.filament.utils.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Lisanslı 3D araç modeli (GLB) nereden yüklenir:
 *  1) Uygulama içi: `assets/models/seal.glb`
 *  2) Derlemeden bağımsız: `Android/data/com.bivaydi.premium/files/models/seal.glb`
 *     (USB bellekten dosya yöneticisiyle kopyalanabilir; uygulama yeniden derlenmez.)
 * Model yoksa vektör Seal çizimi gösterilir.
 */
object CarModelSource {
    const val ASSET_PATH = "models/seal.glb"
    fun externalFile(ctx: Context): File = File(ctx.getExternalFilesDir("models") ?: File(ctx.filesDir, "models"), "seal.glb")

    fun load(ctx: Context): ByteArray? {
        externalFile(ctx).takeIf { it.isFile && it.length() > 1024 }?.let { f -> return runCatching { f.readBytes() }.getOrNull() }
        return runCatching { ctx.assets.open(ASSET_PATH).use { it.readBytes() } }.getOrNull()
    }
}

private object FilamentInit {
    val ok: Boolean by lazy { runCatching { Utils.init(); true }.getOrDefault(false) }
}

/** Ana ekrandaki araç sahnesi: 3D model varsa Filament PBR, yoksa vektör çizim. */
@Composable
fun CarStage(paintArgb: Int, dark: Boolean, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val model by produceState<ByteArray?>(null) { value = withContext(Dispatchers.IO) { CarModelSource.load(ctx) } }
    val bytes = model
    if (bytes != null && FilamentInit.ok) {
        Filament3DCar(bytes, paintArgb, modifier)
    } else {
        VectorSeal(paintArgb, dark, modifier)
    }
}

@Composable
private fun Filament3DCar(glb: ByteArray, paintArgb: Int, modifier: Modifier) {
    var viewer by remember { mutableStateOf<ModelViewer?>(null) }
    DisposableEffect(Unit) {
        val choreographer = Choreographer.getInstance()
        val cb = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                choreographer.postFrameCallback(this)
                runCatching { viewer?.render(frameTimeNanos) }
            }
        }
        choreographer.postFrameCallback(cb)
        onDispose { choreographer.removeFrameCallback(cb) }
    }
    LaunchedEffect(viewer, paintArgb) { viewer?.let { applyPaint(it, paintArgb) } }

    AndroidView(
        modifier = modifier,
        factory = { c ->
            TextureView(c).also { tv ->
                val ui = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK).apply { isOpaque = false }
                val manip = Manipulator.Builder()
                    .targetPosition(0f, -0.15f, 0f)
                    .orbitHomePosition(2.9f, 0.85f, 3.3f)
                    .viewport(1, 1)
                    .zoomSpeed(0.03f)
                    .build(Manipulator.Mode.ORBIT)
                val mv = ModelViewer(tv, uiHelper = ui, manipulator = manip)
                tv.setOnTouchListener(mv)
                mv.view.blendMode = View.BlendMode.TRANSLUCENT
                mv.renderer.clearOptions = mv.renderer.clearOptions.apply { clear = true }
                mv.scene.skybox = null
                // Stüdyo ışığı: SH dolgu ışığı + üstten yumuşak anahtar + yandan kenar ışığı.
                mv.scene.indirectLight = IndirectLight.Builder()
                    .irradiance(1, floatArrayOf(0.85f, 0.88f, 0.95f))
                    .intensity(38_000f)
                    .build(mv.engine)
                val rim = EntityManager.get().create()
                LightManager.Builder(LightManager.Type.DIRECTIONAL)
                    .color(0.75f, 0.85f, 1.0f)
                    .intensity(60_000f)
                    .direction(-0.8f, -0.2f, -0.6f)
                    .build(mv.engine, rim)
                mv.scene.addEntity(rim)

                val buf = ByteBuffer.allocateDirect(glb.size).order(ByteOrder.nativeOrder())
                buf.put(glb)
                buf.rewind()
                runCatching {
                    mv.loadModelGlb(buf)
                    mv.transformToUnitCube(Float3(0f, 0f, 0f))
                }
                viewer = mv
            }
        },
    )
}

/** Boya malzemelerini (ad: paint/body/carpaint/exterior…) seçilen renge boyar. */
private fun applyPaint(mv: ModelViewer, argb: Int) {
    val asset = mv.asset ?: return
    val rm = mv.engine.renderableManager
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val paintWords = listOf("paint", "body", "carpaint", "exterior", "car_color", "bodywork", "karoser")
    val avoid = listOf("glass", "window", "tire", "tyre", "rim", "chrome", "light", "lamp", "interior", "seat", "rubber", "logo", "plate")
    for (e in asset.renderableEntities) {
        val inst = rm.getInstance(e)
        if (inst == 0) continue
        for (p in 0 until rm.getPrimitiveCount(inst)) {
            val mi = runCatching { rm.getMaterialInstanceAt(inst, p) }.getOrNull() ?: continue
            val name = (mi.name ?: "").lowercase()
            if (paintWords.none { it in name } || avoid.any { it in name }) continue
            if (mi.material.hasParameter("baseColorFactor")) {
                mi.setParameter("baseColorFactor", Colors.RgbaType.SRGB, r, g, b, 1f)
            }
        }
    }
}

/**
 * 3D model gelene kadar: BYD Seal U EV silüeti (kompakt SUV), sürekli eğrilerle çizilmiş
 * (marka logosu/ticari görsel içermez), stüdyo zemin yansıması ve tavan parlaması.
 */
@Composable
fun VectorSeal(paintArgb: Int, dark: Boolean, modifier: Modifier = Modifier) {
    val paint = Color(paintArgb)
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val vw = 1000f
            val vh = 300f
            val k = minOf(size.width / vw, size.height / vh)
            val ox = (size.width - vw * k) / 2f
            val oy = (size.height - vh * k) / 2f
            translate(ox, oy) { scale(k, k, pivot = Offset.Zero) { drawSealSide(paint, dark) } }
        }
    }
}

private fun lighten(c: Color, f: Float) = Color(c.red + (1 - c.red) * f, c.green + (1 - c.green) * f, c.blue + (1 - c.blue) * f, 1f)
private fun darken(c: Color, f: Float) = Color(c.red * (1 - f), c.green * (1 - f), c.blue * (1 - f), 1f)

private fun DrawScope.drawSealSide(paint: Color, dark: Boolean) {
    // zemin gölgesi
    drawOval(
        Brush.radialGradient(listOf(Color.Black.copy(alpha = if (dark) 0.6f else 0.25f), Color.Transparent), Offset(505f, 262f), 480f),
        topLeft = Offset(35f, 238f), size = Size(940f, 48f),
    )
    // Seal U EV: kompakt SUV — yüksek tavan, kısa çıkıntılar, eğimli arka cam.
    val body = Path().apply {
        moveTo(52f, 200f)
        cubicTo(50f, 176f, 66f, 160f, 110f, 152f)
        lineTo(232f, 136f)
        cubicTo(300f, 86f, 380f, 56f, 480f, 50f)
        lineTo(720f, 50f)
        cubicTo(800f, 54f, 860f, 80f, 910f, 120f)
        cubicTo(948f, 132f, 966f, 150f, 966f, 186f)
        lineTo(964f, 228f)
        cubicTo(962f, 240f, 954f, 246f, 942f, 246f)
        lineTo(862f, 246f)
        arcTo(androidx.compose.ui.geometry.Rect(718f, 170f, 862f, 314f), 0f, -180f, false)
        lineTo(324f, 246f)
        arcTo(androidx.compose.ui.geometry.Rect(180f, 170f, 324f, 314f), 0f, -180f, false)
        lineTo(80f, 246f)
        cubicTo(62f, 246f, 54f, 236f, 52f, 222f)
        close()
    }
    drawPath(
        body,
        Brush.verticalGradient(
            0f to lighten(paint, 0.55f), 0.42f to paint, 0.7f to darken(paint, 0.3f), 1f to darken(paint, 0.6f),
            startY = 50f, endY = 246f,
        ),
    )
    // alt koruma kaplaması (SUV)
    val cladding = Path().apply {
        moveTo(60f, 224f); lineTo(176f, 228f)
        moveTo(330f, 236f); lineTo(712f, 236f)
        moveTo(868f, 232f); lineTo(960f, 226f)
    }
    drawPath(cladding, Color(0xFF1B1F26), style = Stroke(14f, cap = StrokeCap.Round))
    val glass = Path().apply {
        moveTo(258f, 134f)
        cubicTo(320f, 96f, 390f, 68f, 482f, 64f)
        lineTo(712f, 64f)
        cubicTo(780f, 68f, 832f, 90f, 872f, 126f)
        lineTo(268f, 138f); close()
    }
    drawPath(glass, Brush.linearGradient(listOf(Color(0xFF3B4E6B), Color(0xFF121A28), Color(0xFF05080D)), Offset(258f, 64f), Offset(872f, 138f)))
    drawLine(Color(0xFF0B0F15), Offset(500f, 64f), Offset(494f, 137f), 8f)
    drawLine(Color(0xFF0B0F15), Offset(720f, 64f), Offset(732f, 133f), 8f)
    // tavan rayı
    drawLine(Color(0xFF15191F), Offset(430f, 48f), Offset(760f, 48f), 5f, StrokeCap.Round)
    // omuz çizgisi + tavan parlaması
    val shoulder = Path().apply { moveTo(80f, 170f); cubicTo(300f, 160f, 700f, 158f, 955f, 168f) }
    drawPath(shoulder, Color.White.copy(alpha = if (dark) 0.28f else 0.6f), style = Stroke(2f))
    val roof = Path().apply { moveTo(420f, 54f); lineTo(740f, 54f) }
    drawPath(roof, Color.White.copy(alpha = 0.35f), style = Stroke(3f, cap = StrokeCap.Round))
    // far + stop
    drawLine(Color(0xFFE8F4FF), Offset(96f, 156f), Offset(190f, 146f), 6f, StrokeCap.Round)
    drawLine(Color(0xFFFF453A), Offset(918f, 132f), Offset(962f, 140f), 7f, StrokeCap.Round)
    // tekerlekler
    for (cx in listOf(252f, 790f)) {
        drawCircle(Color(0xFF07090C), 64f, Offset(cx, 242f))
        drawCircle(
            Brush.radialGradient(0.55f to Color(0xFF2A313C), 0.8f to Color(0xFF9CA6B4), 1f to Color(0xFF0B0E13), center = Offset(cx, 242f), radius = 48f),
            48f, Offset(cx, 242f),
        )
        for (i in 0 until 5) {
            val a = Math.toRadians(i * 72.0 - 90.0)
            drawLine(
                Color(0xFF1A1F27), Offset(cx, 242f),
                Offset(cx + (Math.cos(a) * 42).toFloat(), 242f + (Math.sin(a) * 42).toFloat()), 7f, StrokeCap.Round,
            )
        }
        drawCircle(Color(0xFF0B0E13), 10f, Offset(cx, 242f))
    }
}
