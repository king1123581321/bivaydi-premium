package com.bivaydi.premium.core.vehicle.camera.surround

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLContext
import javax.microedition.khronos.egl.EGLDisplay

/**
 * 360° GL yüzeyi. GLES 3.0 bağlamı denenir, olmazsa 2.0'a düşülür (gölgelendiriciler ikisinde de geçerli GLSL ES 1.00).
 * Yapılandırma seçilemezse bile istisna fırlatmaz (daha düşük derinlik/renk biti dener).
 * Dokunma: tek parmak sürükleme = yörünge, iki parmak = yakınlaştırma (sanal kamera; araca hiçbir şey gitmez).
 */
@SuppressLint("ViewConstructor")
class SurroundGlView(context: Context, val renderer: SurroundRenderer) : GLSurfaceView(context) {
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            renderer.orbit.zoom(detector.scaleFactor)
            return true
        }
    })

    init {
        setEGLConfigChooser(SafeConfigChooser)
        setEGLContextFactory(ContextFactory(renderer))
        setRenderer(renderer)
        renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scale.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lastX = event.x; lastY = event.y; dragging = true }
            MotionEvent.ACTION_POINTER_DOWN -> dragging = false
            MotionEvent.ACTION_MOVE -> if (dragging && event.pointerCount == 1 && !scale.isInProgress) {
                renderer.orbit.drag(event.x - lastX, event.y - lastY)
                lastX = event.x; lastY = event.y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }

    private object SafeConfigChooser : GLSurfaceView.EGLConfigChooser {
        private const val EGL_OPENGL_ES2_BIT = 4

        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig? {
            val attempts = listOf(
                intArrayOf(EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 16,
                    EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL10.EGL_NONE),
                intArrayOf(EGL10.EGL_RED_SIZE, 5, EGL10.EGL_GREEN_SIZE, 6, EGL10.EGL_BLUE_SIZE, 5, EGL10.EGL_DEPTH_SIZE, 16,
                    EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL10.EGL_NONE),
                intArrayOf(EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL10.EGL_NONE),
            )
            for (spec in attempts) {
                val num = IntArray(1)
                val configs = arrayOfNulls<EGLConfig>(8)
                if (egl.eglChooseConfig(display, spec, configs, configs.size, num) && num[0] > 0) {
                    // Tam 8 bit kırmızıyı tercih et (bazı sürücüler 10 bit'i öne koyar).
                    val n = num[0].coerceAtMost(configs.size)
                    val best = (0 until n).mapNotNull { configs[it] }.firstOrNull { c ->
                        val v = IntArray(1)
                        egl.eglGetConfigAttrib(display, c, EGL10.EGL_RED_SIZE, v) && (v[0] == 8 || spec[1] != 8)
                    } ?: configs[0]
                    if (best != null) return best
                }
            }
            return null
        }
    }

    private class ContextFactory(private val renderer: SurroundRenderer) : GLSurfaceView.EGLContextFactory {
        override fun createContext(egl: EGL10, display: EGLDisplay, config: EGLConfig): EGLContext {
            for (version in intArrayOf(3, 2)) {
                val attrs = intArrayOf(EGL_CONTEXT_CLIENT_VERSION, version, EGL10.EGL_NONE)
                val ctx = egl.eglCreateContext(display, config, EGL10.EGL_NO_CONTEXT, attrs)
                if (ctx != null && ctx != EGL10.EGL_NO_CONTEXT) {
                    renderer.glVersion = version
                    return ctx
                }
            }
            return EGL10.EGL_NO_CONTEXT
        }

        override fun destroyContext(egl: EGL10, display: EGLDisplay, context: EGLContext) {
            egl.eglDestroyContext(display, context)
        }

        private companion object {
            const val EGL_CONTEXT_CLIENT_VERSION = 0x3098
        }
    }
}
