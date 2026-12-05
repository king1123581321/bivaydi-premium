package com.bivaydi.premium.feature.launcher

import android.content.Context
import android.util.Log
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
import androidx.compose.ui.geometry.Rect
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

private const val TAG = "BivaydiCar"

/** Yalnız tanı için (ekran görüntüsü testleri): 3D alanını opak kırmızıyla temizler; Filament'in ekrana basıp basmadığı görülür. */
object CarStageDebug {
    @Volatile var redBackdrop = false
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
    var failed by remember { mutableStateOf(false) }
    if (bytes != null && FilamentInit.ok && !failed) {
        Filament3DCar(bytes, paintArgb, modifier, onFailed = { failed = true })
    } else {
        VectorSeal(paintArgb, dark, modifier)
    }
}

@Composable
private fun Filament3DCar(glb: ByteArray, paintArgb: Int, modifier: Modifier, onFailed: () -> Unit) {
    var viewer by remember { mutableStateOf<ModelViewer?>(null) }
    DisposableEffect(Unit) {
        val choreographer = Choreographer.getInstance()
        var frames = 0
        val cb = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                choreographer.postFrameCallback(this)
                val mv = viewer ?: return
                runCatching { mv.render(frameTimeNanos) }.onFailure { Log.e(TAG, "render", it) }
                if (++frames == 90) {
                    val vp = mv.view.viewport
                    Log.i(TAG, "90 kare: sahnede ${mv.scene.renderableCount} çizilebilir, görünüm ${vp.width}x${vp.height}")
                }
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
                    // Sabit arka görünüm (kullanıcı isteği): kamera aracın tam arkasında, hafif yukarıda.
                    // Modelde ön +Z yönünde; arka -Z.
                    .targetPosition(0f, 0.02f, 0f)
                    .orbitHomePosition(0f, 0.26f, -1.95f)
                    .viewport(1, 1)
                    .zoomSpeed(0.03f)
                    .build(Manipulator.Mode.ORBIT)
                val mv = ModelViewer(tv, uiHelper = ui, manipulator = manip)
                // Döndürme kapalı: araç hep aynı açıdan görünür.
                mv.view.blendMode = View.BlendMode.TRANSLUCENT
                // Filament'in standart (her GPU'da sınanmış) yolu: hafif son işleme = ton eşleme + FXAA.
                // MSAA + son işleme kapalı, "blitLow" çözümleme gölgelendiricisine düşüyor ve bazı
                // GPU'larda (SwiftShader dahil) aracı hiç çizmiyordu.
                mv.view.isPostProcessingEnabled = true
                mv.view.antiAliasing = View.AntiAliasing.FXAA
                mv.view.multiSampleAntiAliasingOptions = mv.view.multiSampleAntiAliasingOptions.apply { enabled = false }
                // Stop lambası şeridi hafif parlasın (düşük maliyetli bloom).
                mv.view.bloomOptions = mv.view.bloomOptions.apply { enabled = true; strength = 0.12f; resolution = 256; levels = 6 }
                mv.view.ambientOcclusionOptions = mv.view.ambientOcclusionOptions.apply { enabled = false }
                mv.view.dithering = View.Dithering.NONE
                mv.view.dynamicResolutionOptions = mv.view.dynamicResolutionOptions.apply { enabled = false }
                mv.renderer.clearOptions = mv.renderer.clearOptions.apply {
                    clear = true
                    if (CarStageDebug.redBackdrop) clearColor = floatArrayOf(1f, 0f, 0f, 1f)
                }
                if (CarStageDebug.redBackdrop) mv.view.blendMode = View.BlendMode.OPAQUE
                mv.scene.skybox = null
                // Koyu stüdyo (arka görünüm): loş dolgu + arka yüzü aydınlatan yumuşak anahtar + soldan mor, sağdan mavi kenar.
                mv.scene.indirectLight = IndirectLight.Builder()
                    .irradiance(1, floatArrayOf(0.78f, 0.8f, 0.9f))
                    .intensity(20_000f)
                    .build(mv.engine)
                fun dirLight(r: Float, g: Float, b: Float, lux: Float, x: Float, y: Float, z: Float) {
                    val e = EntityManager.get().create()
                    LightManager.Builder(LightManager.Type.DIRECTIONAL).color(r, g, b).intensity(lux).direction(x, y, z).castShadows(false).build(mv.engine, e)
                    mv.scene.addEntity(e)
                }
                dirLight(0.92f, 0.94f, 1.0f, 25_000f, 0f, -0.55f, 0.85f) // arka yüz (kameradan araca)
                dirLight(0.58f, 0.36f, 1.0f, 55_000f, 0.9f, -0.15f, 0.25f) // soldan mor kenar
                dirLight(0.35f, 0.55f, 1.0f, 35_000f, -0.9f, -0.15f, 0.25f) // sağdan mavi kenar

                val buf = ByteBuffer.allocateDirect(glb.size).order(ByteOrder.nativeOrder())
                buf.put(glb)
                buf.rewind()
                val loaded = runCatching {
                    mv.loadModelGlb(buf)
                    fitToUnitCube(mv)
                    mv.asset != null
                }.onFailure { Log.e(TAG, "GLB yüklenemedi", it) }.getOrDefault(false)
                val a = mv.asset
                Log.i(
                    TAG,
                    "GLB ${glb.size / 1024} KB: yüklendi=$loaded varlık=${a?.entities?.size} " +
                        "çizilebilir=${a?.renderableEntities?.size} kutu=${a?.boundingBox?.halfExtent?.joinToString()}",
                )
                if (!loaded || a == null || a.renderableEntities.isEmpty()) {
                    tv.post { onFailed() }
                } else {
                    viewer = mv
                }
            }
        },
    )
}

/**
 * Modeli dünya koordinatlarına göre merkezler ve en uzun kenarı 2 birim olacak şekilde ölçekler.
 * `ModelViewer.transformToUnitCube` KHR_mesh_quantization'lı modelde kuantize (ham int16) kutuyu
 * kullanıyor; araç ~16.000 kat küçülüp görünmez oluyordu. Burada her parçanın kutusu, düğüm
 * dönüşümleriyle (kuantizasyon ölçeği dahil) dünyaya taşınarak toplanır.
 */
private fun fitToUnitCube(mv: ModelViewer) {
    val asset = mv.asset ?: return
    val rm = mv.engine.renderableManager
    val tm = mv.engine.transformManager
    val min = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
    val max = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
    val box = com.google.android.filament.Box()
    val m = FloatArray(16)
    for (e in asset.renderableEntities) {
        val ri = rm.getInstance(e)
        val ti = tm.getInstance(e)
        if (ri == 0 || ti == 0) continue
        rm.getAxisAlignedBoundingBox(ri, box)
        tm.getWorldTransform(ti, m)
        val c = box.center
        val h = box.halfExtent
        for (sx in -1..1 step 2) for (sy in -1..1 step 2) for (sz in -1..1 step 2) {
            val x = c[0] + sx * h[0]; val y = c[1] + sy * h[1]; val z = c[2] + sz * h[2]
            val wx = m[0] * x + m[4] * y + m[8] * z + m[12]
            val wy = m[1] * x + m[5] * y + m[9] * z + m[13]
            val wz = m[2] * x + m[6] * y + m[10] * z + m[14]
            min[0] = minOf(min[0], wx); min[1] = minOf(min[1], wy); min[2] = minOf(min[2], wz)
            max[0] = maxOf(max[0], wx); max[1] = maxOf(max[1], wy); max[2] = maxOf(max[2], wz)
        }
    }
    if (min[0] > max[0]) { mv.transformToUnitCube(Float3(0f, 0f, 0f)); return }
    val extent = maxOf(max[0] - min[0], max[1] - min[1], max[2] - min[2]).coerceAtLeast(1e-6f)
    val scale = 2f / extent
    val cx = (min[0] + max[0]) / 2f; val cy = (min[1] + max[1]) / 2f; val cz = (min[2] + max[2]) / 2f
    // Kök dönüşümü: önce merkeze taşı, sonra ölçekle (sütun-öncelikli 4x4).
    val root = floatArrayOf(
        scale, 0f, 0f, 0f,
        0f, scale, 0f, 0f,
        0f, 0f, scale, 0f,
        -cx * scale, -cy * scale, -cz * scale, 1f,
    )
    tm.setTransform(tm.getInstance(asset.root), root)
    Log.i(TAG, "dünya boyutu: ${max[0] - min[0]} x ${max[1] - min[1]} x ${max[2] - min[2]} → ölçek $scale")
}

/** Boya malzemelerini (ad: paint/body/carpaint/exterior…) seçilen renge boyar. */
private fun applyPaint(mv: ModelViewer, argb: Int) {
    val asset = mv.asset ?: return
    val rm = mv.engine.renderableManager
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val paintWords = listOf("paint", "body", "carpaint", "exterior", "car_color", "bodywork", "karoser")
    // Örn. "BYD_Song_Plus_Car_Paint_Hood_shader" boyanır; cam/krom/far/iç mekân boyanmaz.
    val avoid = listOf("glass", "window", "tire", "tyre", "rim", "chrome", "chome", "lamp", "interior", "_int", "seat", "rubber", "logo", "plate", "leather")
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
            val vw = 600f
            val vh = 260f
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
    drawOval(Color.Black.copy(alpha = if (dark) 0.6f else 0.22f), topLeft = Offset(8f, 230f), size = Size(584f, 28f))
    // Seal U EV: kompakt SUV oranları (uzunluk/yükseklik ≈ 2,9), dingil mesafesi ≈ %58.
    val body = Path().apply {
        moveTo(20f, 182f)
        cubicTo(18f, 160f, 30f, 146f, 64f, 140f)
        lineTo(150f, 126f)
        cubicTo(190f, 92f, 240f, 66f, 300f, 60f)
        lineTo(440f, 58f)
        cubicTo(500f, 60f, 540f, 78f, 566f, 110f)
        cubicTo(578f, 124f, 582f, 140f, 582f, 170f)
        lineTo(580f, 214f)
        cubicTo(578f, 224f, 572f, 228f, 562f, 228f)
        lineTo(522f, 228f)
        arcTo(Rect(418f, 176f, 522f, 280f), 0f, -180f, false)
        lineTo(202f, 228f)
        arcTo(Rect(98f, 176f, 202f, 280f), 0f, -180f, false)
        lineTo(36f, 228f)
        cubicTo(26f, 228f, 20f, 220f, 20f, 208f)
        close()
    }
    drawPath(
        body,
        Brush.verticalGradient(
            0f to lighten(paint, 0.6f), 0.45f to paint, 0.72f to darken(paint, 0.22f), 1f to darken(paint, 0.52f),
            startY = 58f, endY = 228f,
        ),
    )
    // alt koruma kaplamaları
    val clad = Path().apply {
        moveTo(28f, 212f); lineTo(94f, 215f)
        moveTo(206f, 221f); lineTo(414f, 221f)
        moveTo(528f, 219f); lineTo(576f, 213f)
    }
    drawPath(clad, Color(0xFF1B1F26), style = Stroke(11f, cap = StrokeCap.Round))
    val glass = Path().apply {
        moveTo(168f, 124f)
        cubicTo(205f, 96f, 250f, 74f, 302f, 70f)
        lineTo(436f, 69f)
        cubicTo(490f, 72f, 528f, 88f, 550f, 112f)
        lineTo(176f, 126f); close()
    }
    drawPath(glass, Brush.linearGradient(listOf(Color(0xFF3B4E6B), Color(0xFF121A28), Color(0xFF05080D)), Offset(168f, 70f), Offset(550f, 126f)))
    drawLine(Color(0xFF0B0F15), Offset(330f, 70f), Offset(327f, 125f), 6f)
    drawLine(Color(0xFF0B0F15), Offset(448f, 70f), Offset(458f, 120f), 6f)
    drawLine(Color(0xFF15191F), Offset(286f, 56f), Offset(452f, 55f), 4f, StrokeCap.Round)
    val shoulder = Path().apply { moveTo(40f, 160f); cubicTo(200f, 152f, 420f, 150f, 578f, 156f) }
    drawPath(shoulder, Color.White.copy(alpha = if (dark) 0.5f else 0.8f), style = Stroke(1.5f))
    drawLine(Color(0xFFE8F4FF), Offset(40f, 150f), Offset(104f, 141f), 5f, StrokeCap.Round)
    drawLine(Color(0xFFFF453A), Offset(560f, 118f), Offset(582f, 124f), 5f, StrokeCap.Round)
    for (cx in listOf(150f, 470f)) {
        val c = Offset(cx, 224f)
        drawCircle(Color(0xFF07090C), 48f, c)
        drawCircle(
            Brush.radialGradient(0.5f to Color(0xFF2A313C), 0.8f to Color(0xFFA8B1BE), 1f to Color(0xFF0B0E13), center = c, radius = 36f),
            36f, c,
        )
        for (i in 0 until 5) {
            val a = Math.toRadians(i * 72.0 - 90.0)
            drawLine(Color(0xFF1A1F27), c, Offset(cx + (Math.cos(a) * 31).toFloat(), 224f + (Math.sin(a) * 31).toFloat()), 5f, StrokeCap.Round)
        }
        drawCircle(Color(0xFF0B0E13), 7f, c)
    }
}
