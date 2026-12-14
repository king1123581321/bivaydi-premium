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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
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
        DiPlayEmbedSurface(Modifier.fillMaxSize(), streaming) { streaming = it }
    }
}

/**
 * DiPlay çözücüsünün [SurfaceView]'i: akış yokken görünmez bekler (altındaki içerik görünür). Dokunma olayları DiPlay'e
 * İLETİLMEZ: belgelenmiş protokolde yalnız ATTACH/RESIZE/DETACH var (MotionEvent aktarımı yok) ve SurfaceView varsayılan
 * Z-sırasında ana pencerenin altında; bu yüzden ana ekranda gömülü haritaya dokununca DiPlay tam ekran açılır ([HomeMap]).
 */
@Composable
private fun DiPlayEmbedSurface(modifier: Modifier, streaming: Boolean, onStreaming: (Boolean) -> Unit) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val ctx = LocalContext.current
        val report by androidx.compose.runtime.rememberUpdatedState(onStreaming)
        val client = remember { DiPlayEmbed(ctx.applicationContext) { report(it); DiPlayStream.report(it) } }
        DisposableEffect(client) { onDispose { client.release(); DiPlayStream.report(false) } }
        AndroidView(
            modifier = modifier,
            factory = { c -> SurfaceView(c).also { client.attachTo(it) } },
            update = { it.visibility = if (streaming) View.VISIBLE else View.INVISIBLE },
        )
    }
}

/**
 * Tek yüzey kuralı (ana ekran): aynı anda yalnız bir alan DiPlay çözücüsünü tutar (ör. Kokpit'te DiPlay yuvası + harita
 * alanı). "DiPlay" seçili alan "Otomatik"ten önce gelir; diğeri kart gösterir, sahibi kapanınca sıradaki canlanır.
 */
private val HomeDiPlayLease = SurfaceLease(androidx.compose.runtime.mutableStateListOf())

private class DiPlayLeaseTicket(private val lease: SurfaceLease, private val priority: Int) : androidx.compose.runtime.RememberObserver {
    val token = Any()
    override fun onRemembered() = lease.request(token, priority)
    override fun onForgotten() = lease.release(token)
    override fun onAbandoned() = lease.release(token)
}

/**
 * Ana ekran harita alanı: [source]'a göre kendi haritamız ([ownMap]), DiPlay'in canlı CarPlay haritası ya da
 * "DiPlay'i aç" kartı ([card]). Karar [HomeMapPolicy]'de (saf). DiPlay canlıyken dokunma DiPlay'i tam ekran açar.
 * Yalnız görüntü alınır; DiPlay'e komut gönderilmez (belgelenmiş EMBED_MAP protokolü, docs/LAUNCHER_INTEGRATION.md).
 */
@Composable
fun HomeMap(
    source: HomeMapSource,
    modifier: Modifier,
    ownMap: @Composable (Modifier) -> Unit,
    card: @Composable (Modifier, DiPlayCardReason) -> Unit,
) {
    if (source == HomeMapSource.BIVAYDI) {
        ownMap(modifier)
        return
    }
    val ctx = LocalContext.current
    val available = rememberDiPlayEmbedAvailable()
    if (!HomeMapPolicy.wantsSurface(source, available)) {
        val d = HomeMapPolicy.decide(source, available, holdsSurface = false, streaming = false, streamingElsewhere = false)
        if (d.shown == HomeMapShown.CARD) card(modifier, d.reason ?: DiPlayCardReason.NOT_AVAILABLE) else ownMap(modifier)
        return
    }
    val ticket = remember(source) { DiPlayLeaseTicket(HomeDiPlayLease, SurfaceLease.priorityOf(source)) }
    if (!HomeDiPlayLease.holds(ticket.token)) {
        val elsewhere by DiPlayStream.active.collectAsState()
        val d = HomeMapPolicy.decide(source, true, holdsSurface = false, streaming = false, streamingElsewhere = elsewhere)
        if (d.shown == HomeMapShown.CARD) card(modifier, d.reason ?: DiPlayCardReason.IN_USE_ELSEWHERE) else ownMap(modifier)
        return
    }
    // Çözücü + içteki yedek harita tek canlı harita sayılır (LiveMapGate: içteki MapPanel yeniden pay istemez).
    LiveMapGate(modifier) {
        var streaming by remember { mutableStateOf(false) }
        val d = HomeMapPolicy.decide(source, true, holdsSurface = true, streaming = streaming, streamingElsewhere = false)
        Box(modifier) {
            when (d.shown) {
                HomeMapShown.OWN_MAP -> ownMap(Modifier.fillMaxSize())
                HomeMapShown.CARD -> card(Modifier.fillMaxSize(), d.reason ?: DiPlayCardReason.NOT_STREAMING)
                HomeMapShown.DIPLAY -> Unit
            }
            if (d.attachEmbed) DiPlayEmbedSurface(Modifier.fillMaxSize(), streaming) { streaming = it }
            if (d.shown == HomeMapShown.DIPLAY) {
                // Dokunma DiPlay'e iletilmiyor (bkz. DiPlayEmbedSurface) → DiPlay tam ekran açılır.
                Box(
                    Modifier.fillMaxSize().clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClickLabel = "DiPlay'i tam ekran aç",
                    ) { DiPlayLauncher.open(ctx) },
                )
            }
        }
    }
}

/** Gömülü harita servisi var mı; uygulama her öne geldiğinde yeniden sorulur (DiPlay güncellenince yeniden başlatma gerekmez). */
@Composable
fun rememberDiPlayEmbedAvailable(): Boolean {
    val ctx = LocalContext.current
    var available by remember { mutableStateOf(DiPlayLauncher.embedAvailable(ctx)) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) available = DiPlayLauncher.embedAvailable(ctx)
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return available
}

/** Kurulu DiPlay'in kimliği (tanılama ve kart metni için). */
data class DiPlayInstall(val packageName: String, val versionName: String?, val hasEmbedService: Boolean)

/** DiPlay'i (gömülü harita servisini sunan paketi) tam ekran açar. Paket adı sabitlenmez: servis sorgusundan bulunur. */
object DiPlayLauncher {
    fun embedAvailable(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && servicePackage(ctx) != null

    /** Servisi sunan paket; yoksa bilinen paket adı ya da adında "diplay" geçen başlatıcı (eski sürümler). */
    fun install(ctx: Context): DiPlayInstall? = runCatching {
        val pm = ctx.packageManager
        val svc = servicePackage(ctx)
        val pkg = svc ?: listOf("com.shihab.diplay").firstOrNull { p ->
            runCatching { pm.getPackageInfo(p, 0); true }.getOrDefault(false)
        } ?: pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .firstOrNull { it.activityInfo.packageName.contains("diplay", ignoreCase = true) }?.activityInfo?.packageName
        pkg?.let { p -> DiPlayInstall(p, runCatching { pm.getPackageInfo(p, 0).versionName }.getOrNull(), svc != null) }
    }.getOrNull()

    fun servicePackage(ctx: Context): String? = runCatching {
        ctx.packageManager.queryIntentServices(Intent(DIPLAY_EMBED_ACTION), 0).firstOrNull()?.serviceInfo?.packageName
    }.getOrNull()

    fun open(ctx: Context): Boolean = runCatching {
        val pkg = servicePackage(ctx) ?: return false
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}

/** Belgelenmiş gömülü harita eylemi (manifest `<queries>` ile görünür). */
const val DIPLAY_EMBED_ACTION = "com.shihab.diplay.action.EMBED_MAP"

@RequiresApi(Build.VERSION_CODES.R)
internal class DiPlayEmbed(private val ctx: Context, private val onStreaming: (Boolean) -> Unit) {
    companion object {
        const val ACTION = DIPLAY_EMBED_ACTION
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
                    DiPlayStream.reportError(null)
                    @Suppress("DEPRECATION")
                    val pkg = m.data.getParcelable<SurfaceControlViewHost.SurfacePackage>("surfacePackage")
                    if (pkg != null) view?.setChildSurfacePackage(pkg)
                    onStreaming(m.data.getBoolean("streamActive", false))
                }
                STREAM_STATE -> onStreaming(m.data.getBoolean("streamActive", false))
                ERROR -> {
                    val err = m.data.getString("error")
                    Log.i(TAG, "DiPlay haritası yok: $err")
                    DiPlayStream.reportError(err)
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

    /** DiPlay'in son ERROR yanıtı: "disabled" (paylaşım kapalı), "unsupported", "bad_request"; ATTACHED gelince null. */
    private val _lastError = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val lastError: kotlinx.coroutines.flow.StateFlow<String?> = _lastError

    internal fun reportError(e: String?) {
        _lastError.value = e
    }
}
