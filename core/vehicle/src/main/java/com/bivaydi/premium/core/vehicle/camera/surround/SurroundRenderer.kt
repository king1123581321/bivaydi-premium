package com.bivaydi.premium.core.vehicle.camera.surround

import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLongArray
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 360° kâse çizicisi (GLSurfaceView.Renderer). Tüm GL işi GL iş parçacığındadır; UI bloklanmaz.
 *
 * Kare akışı: kamera → SurfaceTexture (OES) → her yeni kare kamera başına 4 yuvalı 2B doku halkasına
 * kopyalanır → [FrameSynchronizer] ≤16 ms'lik kümeyi seçer → kâse gölgelendiricisi seçilen yuvaları
 * balıkgözü düzeltmesi + dış parametrelerle zemine/duvara yansıtır, dikişleri açıyla yumuşatır,
 * kamera başına pozlama kazancı uygular. Düşen kameranın çeyreği düz zemin karosuna solar.
 * Ortada düz, üstten 2B araç silueti (3B model YOK).
 */
class SurroundRenderer(initial: SurroundCalibration) : GLSurfaceView.Renderer {
    @Volatile var calibration: SurroundCalibration = initial
    val orbit = OrbitCameraController()
    @Volatile var speedKmh: Float = 0f
    /** Sağda ek kuşbakışı görünüm (geri/ileri manevra). */
    @Volatile var split: Boolean = false
    @Volatile var useSensorTimestamps: Boolean = true
    @Volatile var dark: Boolean = true
    @Volatile var body: BodyMotionStabilizer? = null
    /** EGL bağlam fabrikasının gerçekten oluşturduğu sürüm (3 ya da 2). */
    @Volatile var glVersion: Int = 2

    /** GL iş parçacığından çağrılır: yeni SurfaceTexture'lar hazır (kaynak bunlara yazmalı). */
    @Volatile var onTargetsReady: ((Map<SurroundPosition, SurfaceTexture>) -> Unit)? = null

    private val aspects = FloatArray(N) { 1.6f }
    fun setAspect(p: SurroundPosition, aspect: Float) { if (aspect > 0.2f) aspects[p.ordinal] = aspect }

    private val _stats = MutableStateFlow(SurroundRenderStats())
    val stats: StateFlow<SurroundRenderStats> = _stats.asStateFlow()

    // ---- kare bildirimi (kendi iş parçacığı; ana iş parçacığına yük bindirmez) ----
    private val frameThread = HandlerThread("surround-frames").apply { start() }
    private val frameHandler = Handler(frameThread.looper)
    private val frameAvailable = Array(N) { AtomicBoolean(false) }
    private val arrivalNs = AtomicLongArray(N)

    // ---- GL durumu (yalnız GL iş parçacığı) ----
    private val oesTex = IntArray(N)
    @Volatile private var surfaceTextures: Array<SurfaceTexture?> = arrayOfNulls(N)
    private val texMatrix = Array(N) { FloatArray(16) }
    private val slotTex = Array(N) { IntArray(DEPTH) }
    private val slotFbo = Array(N) { IntArray(DEPTH) }
    private val slotW = IntArray(N)
    private val slotH = IntArray(N)
    private val nextSlot = IntArray(N)
    private val lastSlot = IntArray(N) { -1 }
    private val thumbTex = IntArray(1)
    private val thumbFbo = IntArray(1)
    private val thumbBuf: ByteBuffer = ByteBuffer.allocateDirect(TW * TH * 4).order(ByteOrder.nativeOrder())
    private val thumbs = Array(N) { FloatArray(TW * TH) }
    private val thumbValid = BooleanArray(N)
    private val thumbCounter = IntArray(N)
    private var blackTex = 0

    private var copyProg = 0
    private var bowlProg = 0
    private var carProg = 0
    private var mesh: BowlMesh.Mesh? = null
    private var meshCal: SurroundCalibration? = null
    private var meshVerts: FloatBuffer? = null
    private var meshIdx: ShortBuffer? = null
    private val quad: FloatBuffer = floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private var carQuad: FloatBuffer? = null

    private val sync = FrameSynchronizer(N, DEPTH)
    private val equalizer = ExposureEqualizer(N)
    private val live = FloatArray(N)
    private val fpsCount = IntArray(N)
    private var renderCount = 0
    private var lastStatsNs = 0L
    private var lastFrameNs = 0L
    private var lastSel: FrameSynchronizer.Selection? = null
    private var viewW = 1
    private var viewH = 1
    private var error: String? = null

    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val mvp = FloatArray(16)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            error = null
            // Önceki bağlamın nesneleri geçersiz: kimlikleri unut (silmeye çalışma).
            for (i in 0 until N) { slotW[i] = 0; slotH[i] = 0; lastSlot[i] = -1; thumbValid[i] = false; live[i] = 0f }
            meshCal = null
            sync.resetAll(); equalizer.reset()
            copyProg = program(SurroundShaders.COPY_VS, SurroundShaders.COPY_FS, "kopya")
            bowlProg = program(SurroundShaders.BOWL_VS, SurroundShaders.BOWL_FS, "kâse")
            carProg = program(SurroundShaders.CAR_VS, SurroundShaders.CAR_FS, "araç")
            blackTex = createTexture2D(1, 1)
            createFbo(thumbTex, thumbFbo, TW, TH)
            createTargets()
        } catch (e: Exception) {
            error = "GL hazırlığı: ${e.message}"
            Log.e(TAG, "onSurfaceCreated", e)
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewW = width.coerceAtLeast(1); viewH = height.coerceAtLeast(1)
    }

    /** GL iş parçacığında (view.queueEvent ile): yeni hedef yüzeyler üret (kaynak değişince). */
    fun recreateTargets() {
        try { createTargets() } catch (e: Exception) { error = "Hedef yüzeyler: ${e.message}" }
    }

    private fun createTargets() {
        releaseSurfaceTextures()
        for (i in 0 until N) { sync.reset(i); lastSlot[i] = -1; frameAvailable[i].set(false); live[i] = 0f }
        GLES20.glGenTextures(N, oesTex, 0)
        val sts = arrayOfNulls<SurfaceTexture>(N)
        for (i in 0 until N) {
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex[i])
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            val st = SurfaceTexture(oesTex[i])
            val idx = i
            st.setOnFrameAvailableListener({
                arrivalNs.set(idx, System.nanoTime())
                frameAvailable[idx].set(true)
            }, frameHandler)
            sts[i] = st
        }
        surfaceTextures = sts
        val map = SurroundPosition.entries.associateWith { sts[it.ordinal]!! }
        onTargetsReady?.invoke(map)
    }

    private fun releaseSurfaceTextures() {
        val old = surfaceTextures
        surfaceTextures = arrayOfNulls(N)
        old.forEach { st -> runCatching { st?.setOnFrameAvailableListener(null); st?.release() } }
    }

    /** Her iş parçacığından güvenli: yüzeyleri bırakır ve kare iş parçacığını kapatır. */
    fun release() {
        onTargetsReady = null
        releaseSurfaceTextures()
        frameThread.quitSafely()
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = if (lastFrameNs == 0L) 0.016f else ((now - lastFrameNs) / 1e9f).coerceIn(0f, 0.1f)
        lastFrameNs = now
        try {
            drawFrameInternal(now, dt)
        } catch (e: Exception) {
            error = e.javaClass.simpleName + ": " + (e.message ?: "")
            Log.e(TAG, "onDrawFrame", e)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        }
        publishStats(now)
    }

    private fun drawFrameInternal(now: Long, dt: Float) {
        if (bowlProg == 0 || copyProg == 0) {
            GLES20.glClearColor(0f, 0f, 0f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT); return
        }
        val sts = surfaceTextures
        var newThumb = false
        // 1) Yeni kareleri halkaya kopyala
        for (i in 0 until N) {
            if (!frameAvailable[i].getAndSet(false)) continue
            val st = sts[i] ?: continue
            try { st.updateTexImage() } catch (e: Exception) { continue }
            val arrival = arrivalNs.get(i)
            val sensorTs = st.timestamp
            val ts = if (useSensorTimestamps && sensorTs != 0L) sensorTs else arrival
            st.getTransformMatrix(texMatrix[i])
            ensureSlots(i)
            val slot = nextSlot[i]
            nextSlot[i] = (slot + 1) % DEPTH
            copyOes(i, slotFbo[i][slot], slotW[i], slotH[i])
            if (thumbCounter[i]++ % THUMB_EVERY == 0) { readThumb(i); newThumb = true }
            sync.push(i, ts, slot, arrival)
            fpsCount[i]++
        }
        // 2) Eşleme
        val sel = sync.select(now)
        lastSel = sel
        val fade = 1f - exp(-dt / FADE_SEC)
        for (i in 0 until N) {
            if (sel.slots[i] >= 0) lastSlot[i] = sel.slots[i]
            val target = if (sel.alive[i] && lastSlot[i] >= 0) 1f else 0f
            live[i] += (target - live[i]) * fade
            if (live[i] < 0.002f) live[i] = 0f
        }
        // 3) Pozlama eşitleme (yeni küçük görüntü geldiyse)
        if (newThumb) updateExposure(sel)
        // 4) Sanal kamera
        val pose = orbit.step(dt, speedKmh)
        // 5) Çiz
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        val hz = horizon()
        GLES20.glClearColor(hz[0], hz[1], hz[2], 1f)
        GLES20.glViewport(0, 0, viewW, viewH)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val cal = calibration
        ensureMesh(cal)
        if (split && viewW > viewH) {
            val mainW = (viewW * 0.62f).roundToInt()
            drawScene(cal, pose, 0, 0, mainW, viewH)
            drawScene(cal, OrbitPose.BIRDS_EYE, mainW, 0, viewW - mainW, viewH)
        } else {
            drawScene(cal, pose, 0, 0, viewW, viewH)
        }
        renderCount++
    }

    private fun horizon(): FloatArray = if (dark) floatArrayOf(0.035f, 0.04f, 0.055f) else floatArrayOf(0.90f, 0.91f, 0.94f)

    // ---------------------------------------------------------------- kopya / halka
    private fun ensureSlots(i: Int) {
        val a = aspects[i].coerceIn(0.5f, 3f)
        val w = SLOT_W
        val h = (SLOT_W / a).roundToInt().coerceIn(240, 960)
        if (slotW[i] == w && slotH[i] == h) return
        if (slotW[i] != 0) {
            GLES20.glDeleteFramebuffers(DEPTH, slotFbo[i], 0)
            GLES20.glDeleteTextures(DEPTH, slotTex[i], 0)
        }
        for (s in 0 until DEPTH) {
            val t = IntArray(1); val f = IntArray(1)
            createFbo(t, f, w, h)
            slotTex[i][s] = t[0]; slotFbo[i][s] = f[0]
        }
        slotW[i] = w; slotH[i] = h
        nextSlot[i] = 0
        sync.reset(i); lastSlot[i] = -1
    }

    private fun copyOes(i: Int, fbo: Int, w: Int, h: Int) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(copyProg)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex[i])
        GLES20.glUniform1i(GLES20.glGetUniformLocation(copyProg, "uTex"), 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(copyProg, "uTexMatrix"), 1, false, texMatrix[i], 0)
        val aPos = GLES20.glGetAttribLocation(copyProg, "aPos")
        quad.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
    }

    private fun readThumb(i: Int) {
        copyOes(i, thumbFbo[0], TW, TH)
        thumbBuf.position(0)
        GLES20.glReadPixels(0, 0, TW, TH, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, thumbBuf)
        val out = thumbs[i]
        for (p in 0 until TW * TH) {
            val r = thumbBuf.get(p * 4).toInt() and 0xFF
            val g = thumbBuf.get(p * 4 + 1).toInt() and 0xFF
            val b = thumbBuf.get(p * 4 + 2).toInt() and 0xFF
            out[p] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        }
        thumbValid[i] = true
    }

    private fun updateExposure(sel: FrameSynchronizer.Selection) {
        val cal = calibration
        val samples = mutableListOf<ExposureEqualizer.OverlapSample>()
        for ((a, b, angle) in SurroundProjection.seams(cal)) {
            if (!thumbValid[a] || !thumbValid[b] || !sel.alive[a] || !sel.alive[b]) continue
            val ca = cal.cameras[a]; val cb = cal.cameras[b]
            val ba = SurroundProjection.basis(ca); val bb = SurroundProjection.basis(cb)
            var sa = 0f; var sb = 0f; var n = 0
            for (pt in SurroundProjection.seamSamplePoints(angle)) {
                val ua = SurroundProjection.project(ca, ba, aspects[a], pt[0], pt[1], 0f) ?: continue
                val ub = SurroundProjection.project(cb, bb, aspects[b], pt[0], pt[1], 0f) ?: continue
                sa += thumbLum(a, ua); sb += thumbLum(b, ub); n++
            }
            if (n >= 2) samples += ExposureEqualizer.OverlapSample(a, b, sa / n, sb / n)
        }
        if (samples.isNotEmpty()) equalizer.update(samples)
    }

    /** Küçük görüntüde (u sağa, v aşağı) parlaklık; satır 0 = görüntünün altı. */
    private fun thumbLum(cam: Int, uv: FloatArray): Float {
        val x = (uv[0] * TW).toInt().coerceIn(0, TW - 1)
        val y = ((1f - uv[1]) * TH).toInt().coerceIn(0, TH - 1)
        return thumbs[cam][y * TW + x]
    }

    // ---------------------------------------------------------------- sahne
    private fun ensureMesh(cal: SurroundCalibration) {
        val mc = meshCal
        if (mesh != null && mc != null && mc.flatRadiusM == cal.flatRadiusM && mc.maxRadiusM == cal.maxRadiusM &&
            mc.wallHeightM == cal.wallHeightM && mc.ellipseX == cal.ellipseX && mc.lengthM == cal.lengthM && mc.widthM == cal.widthM
        ) return
        val m = BowlMesh.build(cal)
        mesh = m
        meshVerts = floatBuffer(m.vertices)
        meshIdx = ByteBuffer.allocateDirect(m.indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(m.indices); position(0) }
        val hx = cal.lengthM / 2f + 0.4f; val hy = cal.widthM / 2f + 0.45f
        carQuad = floatBuffer(floatArrayOf(-hx, -hy, hx, -hy, -hx, hy, hx, hy))
        meshCal = cal
    }

    private fun drawScene(cal: SurroundCalibration, pose: OrbitPose, x: Int, y: Int, w: Int, h: Int) {
        GLES20.glViewport(x, y, w, h)
        val aspect = w.toFloat() / h.coerceAtLeast(1)
        Matrix.perspectiveM(proj, 0, if (aspect < 1f) 70f else 55f, aspect, 0.1f, 100f)
        val yaw = Math.toRadians(pose.yawDeg.toDouble())
        val pitch = Math.toRadians(pose.pitchDeg.toDouble())
        val ex = pose.targetX + (pose.distanceM * cos(pitch) * cos(yaw)).toFloat()
        val ey = (pose.distanceM * cos(pitch) * sin(yaw)).toFloat()
        val ez = 0.2f + (pose.distanceM * sin(pitch)).toFloat()
        Matrix.setLookAtM(view, 0, ex, ey, ez, pose.targetX, 0f, 0.2f, 0f, 0f, 1f)
        Matrix.multiplyMM(mvp, 0, proj, 0, view, 0)

        // Kâse
        val m = mesh ?: return
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(bowlProg)
        val p = bowlProg
        GLES20.glUniformMatrix4fv(loc(p, "uMvp"), 1, false, mvp, 0)
        val b = body
        val bodyM = if (b != null) BodyMotionStabilizer.worldToBody(b.pitchRad, b.rollRad) else IDENTITY3
        GLES20.glUniformMatrix3fv(loc(p, "uBody"), 1, false, bodyM, 0)

        val r = FloatArray(12); val d = FloatArray(12); val f = FloatArray(12); val c = FloatArray(12)
        val intr = FloatArray(16); val k = FloatArray(16); val misc = FloatArray(16); val sec = FloatArray(8)
        val sectors = SurroundProjection.sectors(cal)
        val gains = equalizer.gains
        for (i in 0 until N) {
            val cc = cal.cameras[i]
            val bs = SurroundProjection.basis(cc)
            for (j in 0 until 3) { r[i * 3 + j] = bs.r[j]; d[i * 3 + j] = bs.d[j]; f[i * 3 + j] = bs.f[j]; c[i * 3 + j] = bs.c[j] }
            intr[i * 4] = cc.effectiveFocal; intr[i * 4 + 1] = cc.cx; intr[i * 4 + 2] = cc.cy; intr[i * 4 + 3] = aspects[i]
            k[i * 4] = cc.k1; k[i * 4 + 1] = cc.k2; k[i * 4 + 2] = cc.k3; k[i * 4 + 3] = cc.k4
            misc[i * 4] = if (cc.flipX) 1f else 0f
            misc[i * 4 + 1] = Math.toRadians(cc.maxThetaDeg.toDouble()).toFloat()
            misc[i * 4 + 2] = gains[i]
            misc[i * 4 + 3] = if (lastSlot[i] >= 0) live[i] else 0f
            sec[i * 2] = sectors[i][0]; sec[i * 2 + 1] = sectors[i][1]
        }
        GLES20.glUniform3fv(loc(p, "uR"), N, r, 0)
        GLES20.glUniform3fv(loc(p, "uD"), N, d, 0)
        GLES20.glUniform3fv(loc(p, "uF"), N, f, 0)
        GLES20.glUniform3fv(loc(p, "uC"), N, c, 0)
        GLES20.glUniform4fv(loc(p, "uIntr"), N, intr, 0)
        GLES20.glUniform4fv(loc(p, "uK"), N, k, 0)
        GLES20.glUniform4fv(loc(p, "uMisc"), N, misc, 0)
        GLES20.glUniform2fv(loc(p, "uSector"), N, sec, 0)
        GLES20.glUniform1f(loc(p, "uFeather"), Math.toRadians(cal.featherDeg.toDouble()).toFloat().coerceAtLeast(0.001f))
        if (dark) {
            GLES20.glUniform3f(loc(p, "uTileA"), 0.085f, 0.095f, 0.115f)
            GLES20.glUniform3f(loc(p, "uTileB"), 0.16f, 0.17f, 0.20f)
        } else {
            GLES20.glUniform3f(loc(p, "uTileA"), 0.80f, 0.81f, 0.84f)
            GLES20.glUniform3f(loc(p, "uTileB"), 0.68f, 0.69f, 0.73f)
        }
        val hz = horizon()
        GLES20.glUniform3f(loc(p, "uHorizon"), hz[0], hz[1], hz[2])
        for (i in 0 until N) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + i)
            val slot = lastSlot[i]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (slot >= 0 && slotW[i] != 0) slotTex[i][slot] else blackTex)
            GLES20.glUniform1i(loc(p, "uTex$i"), i)
        }
        val aPos = GLES20.glGetAttribLocation(p, "aPos")
        val vb = meshVerts ?: return
        val ib = meshIdx ?: return
        vb.position(0); ib.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, vb)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, m.indices.size, GLES20.GL_UNSIGNED_SHORT, ib)
        GLES20.glDisableVertexAttribArray(aPos)

        // Araç silueti (düz, zemin üstünde; derinlik testi kapalı, en üstte)
        val cq = carQuad ?: return
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUseProgram(carProg)
        GLES20.glUniformMatrix4fv(loc(carProg, "uMvp"), 1, false, mvp, 0)
        GLES20.glUniform2f(loc(carProg, "uHalf"), cal.lengthM / 2f, cal.widthM / 2f)
        GLES20.glUniform3f(loc(carProg, "uPaint"), 0.95f, 0.955f, 0.965f)
        GLES20.glUniform3f(loc(carProg, "uGlass"), 0.10f, 0.12f, 0.15f)
        GLES20.glUniform3f(loc(carProg, "uAccent"), 0.90f, 0.16f, 0.13f)
        val aCar = GLES20.glGetAttribLocation(carProg, "aPos")
        cq.position(0)
        GLES20.glEnableVertexAttribArray(aCar)
        GLES20.glVertexAttribPointer(aCar, 2, GLES20.GL_FLOAT, false, 0, cq)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aCar)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun publishStats(now: Long) {
        if (lastStatsNs == 0L) { lastStatsNs = now; return }
        val el = (now - lastStatsNs) / 1e9f
        if (el < 0.5f) return
        val sel = lastSel
        _stats.value = SurroundRenderStats(
            glVersion = glVersion,
            error = error,
            cameraFps = List(N) { fpsCount[it] / el },
            alive = List(N) { sel?.alive?.get(it) ?: false },
            synced = sel?.synced ?: false,
            spreadMs = (sel?.spreadNs ?: 0L) / 1e6f,
            gains = equalizer.gains.toList(),
            renderFps = renderCount / el,
            sensorTimestamps = useSensorTimestamps,
        )
        fpsCount.fill(0); renderCount = 0; lastStatsNs = now
    }

    // ---------------------------------------------------------------- GL yardımcıları
    private val locCache = HashMap<Long, Int>()
    private fun loc(prog: Int, name: String): Int {
        val key = (prog.toLong() shl 32) xor name.hashCode().toLong()
        return locCache.getOrPut(key) { GLES20.glGetUniformLocation(prog, name) }
    }

    private fun program(vs: String, fs: String, label: String): Int {
        locCache.clear()
        val v = shader(GLES20.GL_VERTEX_SHADER, vs, label)
        val f = shader(GLES20.GL_FRAGMENT_SHADER, fs, label)
        if (v == 0 || f == 0) return 0
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v); GLES20.glAttachShader(p, f)
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            error = "$label programı bağlanamadı: ${GLES20.glGetProgramInfoLog(p)}"
            Log.e(TAG, error ?: "")
            GLES20.glDeleteProgram(p); return 0
        }
        return p
    }

    private fun shader(type: Int, src: String, label: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            error = "$label gölgelendiricisi derlenemedi: ${GLES20.glGetShaderInfoLog(s)}"
            Log.e(TAG, error ?: "")
            GLES20.glDeleteShader(s); return 0
        }
        return s
    }

    private fun createTexture2D(w: Int, h: Int): Int {
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        return t[0]
    }

    private fun createFbo(tex: IntArray, fbo: IntArray, w: Int, h: Int) {
        tex[0] = createTexture2D(w, h)
        GLES20.glGenFramebuffers(1, fbo, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex[0], 0)
        val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
        if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) error = "FBO eksik: 0x${Integer.toHexString(status)}"
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    companion object {
        private const val TAG = "BivaydiSurround"
        const val N = 4
        /** Kamera başına halka derinliği (son 4 kare). */
        const val DEPTH = 4
        /** Halka dokusu genişliği: 4 kamera × 4 yuva × 960×600 RGBA ≈ 37 MB GPU belleği. */
        private const val SLOT_W = 960
        private const val TW = 32
        private const val TH = 20
        private const val THUMB_EVERY = 6
        private const val FADE_SEC = 0.3f
        private val IDENTITY3 = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

        private fun floatBuffer(a: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }
    }
}
