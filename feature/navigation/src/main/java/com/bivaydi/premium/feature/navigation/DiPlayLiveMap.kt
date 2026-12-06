package com.bivaydi.premium.feature.navigation

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.util.Log
import android.view.SurfaceControlViewHost
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/**
 * DiPlay'in belgelenmiş "Embedded live map" protokolü (docs/LAUNCHER_INTEGRATION.md, Messenger):
 * CarPlay'in gösterge haritasını [SurfaceView] içine alır. DiPlay kurulu değilse, paylaşım kapalıysa
 * ya da CarPlay haritası akmıyorsa [fallback] (kendi haritamız) görünür. Yalnızca görüntü alınır;
 * DiPlay'e komut gönderilmez. Android 11+ gerekir.
 */
/** [com.bivaydi.premium.core.ui.LocalMapFrameReporter] kaynak adı: DiPlay'in gömülü CarPlay haritası. */
const val MAP_SOURCE_DIPLAY = "diplay"

@Composable
fun DiPlayLiveMap(modifier: Modifier = Modifier, fallback: @Composable (Modifier) -> Unit) {
    // DiPlay çözücüsü + içteki yedek harita tek canlı harita sayılır (içteki yeniden pay istemez).
    LiveMapGate(modifier) { DiPlayLiveMapLive(modifier, fallback) }
}

@Composable
private fun DiPlayLiveMapLive(modifier: Modifier, fallback: @Composable (Modifier) -> Unit) {
    val ctx = LocalContext.current
    val available = remember { Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && DiPlayEmbed.find(ctx) != null }
    if (!available) {
        fallback(modifier)
        return
    }
    var streaming by remember { mutableStateOf(false) }
    // Gösterge penceresi dinliyorsa: CarPlay haritası akıyor mu (akmıyorsa içteki Leaflet kendi durumunu bildirir).
    val frameReporter = com.bivaydi.premium.core.ui.LocalMapFrameReporter.current
    androidx.compose.runtime.LaunchedEffect(streaming, frameReporter) { frameReporter?.invoke(MAP_SOURCE_DIPLAY, streaming) }
    DisposableEffect(frameReporter) { onDispose { frameReporter?.invoke(MAP_SOURCE_DIPLAY, false) } }
    Box(modifier) {
        if (!streaming) fallback(Modifier.fillMaxSize())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val client = remember { DiPlayEmbed(ctx.applicationContext) { streaming = it; DiPlayStream.report(it) } }
            DisposableEffect(client) { onDispose { client.release(); DiPlayStream.report(false) } }
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c -> SurfaceView(c).also { client.attachTo(it) } },
                update = { it.visibility = if (streaming) View.VISIBLE else View.INVISIBLE },
            )
        }
    }
}

@RequiresApi(Build.VERSION_CODES.R)
internal class DiPlayEmbed(private val ctx: Context, private val onStreaming: (Boolean) -> Unit) {
    companion object {
        const val ACTION = "com.shihab.diplay.action.EMBED_MAP"
        private const val ATTACH = 1
        private const val RESIZE = 2
        private const val DETACH = 3
        private const val ATTACHED = 101
        private const val STREAM_STATE = 102
        private const val ERROR = 199
        private const val TAG = "BivaydiDiPlay"

        fun find(ctx: Context): ComponentName? = runCatching {
            ctx.packageManager.queryIntentServices(Intent(ACTION), 0).firstOrNull()?.serviceInfo
                ?.let { ComponentName(it.packageName, it.name) }
        }.getOrNull()
    }

    private var service: Messenger? = null
    private var view: SurfaceView? = null
    private var bound = false
    private var attached = false
    private var released = false

    private val replies = Messenger(
        Handler(Looper.getMainLooper()) { m ->
            when (m.what) {
                ATTACHED -> {
                    @Suppress("DEPRECATION")
                    val pkg = m.data.getParcelable<SurfaceControlViewHost.SurfacePackage>("surfacePackage")
                    if (pkg != null) view?.setChildSurfacePackage(pkg)
                    onStreaming(m.data.getBoolean("streamActive", false))
                }
                STREAM_STATE -> onStreaming(m.data.getBoolean("streamActive", false))
                ERROR -> {
                    Log.i(TAG, "DiPlay haritası yok: ${m.data.getString("error")}")
                    onStreaming(false)
                }
            }
            true
        },
    )

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = binder?.let(::Messenger)
            attach() // DiPlay yeniden başlarsa yeniden bağlanınca tekrar ister
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            attached = false
            onStreaming(false)
        }
    }

    fun attachTo(v: SurfaceView) {
        view = v
        v.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = attach()
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (!attached) attach() else send(RESIZE, Bundle().apply { putInt("width", width); putInt("height", height) })
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
        })
        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(x: View) = attach()
            override fun onViewDetachedFromWindow(x: View) = Unit
        })
        val cn = find(ctx) ?: return
        bound = runCatching { ctx.bindService(Intent(ACTION).setComponent(cn), connection, Context.BIND_AUTO_CREATE) }
            .getOrDefault(false)
    }

    private fun attach() {
        val v = view ?: return
        val token = v.hostToken ?: return
        val display = v.display ?: return
        if (service == null || v.width == 0 || v.height == 0) return
        attached = true
        send(
            ATTACH,
            Bundle().apply {
                putBinder("hostToken", token)
                putInt("displayId", display.displayId)
                putInt("width", v.width)
                putInt("height", v.height)
            },
        )
    }

    private fun send(what: Int, data: Bundle?) {
        val s = service ?: return
        runCatching {
            s.send(Message.obtain(null, what).apply { data?.let { this.data = it }; replyTo = replies })
        }.onFailure { Log.w(TAG, "DiPlay'e ileti gönderilemedi", it) }
    }

    fun release() {
        if (released) return
        released = true
        send(DETACH, null)
        if (bound) runCatching { ctx.unbindService(connection) }
        service = null
        view = null
    }
}

/**
 * DiPlay canlı CarPlay haritasının akış durumu (yalnız okunur; ana ekranın telefon kartı "Bağlı" satırı için).
 * Değer yalnız bir [DiPlayLiveMap] ekrandayken bilinir; harita kapanınca false olur.
 */
object DiPlayStream {
    private val _active = kotlinx.coroutines.flow.MutableStateFlow(false)
    val active: kotlinx.coroutines.flow.StateFlow<Boolean> = _active

    internal fun report(streaming: Boolean) {
        _active.value = streaming
    }
}
