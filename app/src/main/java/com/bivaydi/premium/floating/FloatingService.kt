package com.bivaydi.premium.floating

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.bivaydi.premium.BivaydiApp
import com.bivaydi.premium.MainActivity
import com.bivaydi.premium.R
import com.bivaydi.premium.core.ui.DockPosition
import com.bivaydi.premium.core.vehicle.perf.RuntimePace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Yüzen bivaydi'nin servisi: TYPE_APPLICATION_OVERLAY penceresinde bir ComposeView taşır.
 *
 * targetSdk 31 / DiLink (Android 12): klasik `startForeground` + en düşük önemli bildirim kanalı. Manifestte
 * `foregroundServiceType` YOK, `FOREGROUND_SERVICE_*` ve `POST_NOTIFICATIONS` izinleri YOK (API 31'de gerekmez).
 *
 * Pencere yalnız gerektiğinde eklenir (ayar açık + izin + ekran açık + bivaydi önde değil); kaldırılınca
 * kompozisyon atılır → veri akışları (araç durumu, kullanım olayları, medya) yalnız görünürken dinlenir.
 */
class FloatingService : Service() {

    companion object {
        private const val CHANNEL = "floating_overlay"
        private const val NOTIFICATION_ID = 1102

        @Volatile var running: Boolean = false
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wm: WindowManager? = null
    private var root: OutsideAwareFrame? = null
    private var owner: OverlayOwner? = null
    private val host = Host()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        startForeground(NOTIFICATION_ID, buildNotification())
        wm = getSystemService(WindowManager::class.java)
        host.updateScreen()
        val settings = (application as BivaydiApp).container.settings
        scope.launch {
            combine(
                settings.floatingMode, FloatingOverlay.permission, RuntimePace.screenOn, FloatingOverlay.mainVisible,
            ) { mode, perm, screenOn, mainVisible ->
                FloatingMode.fromIndex(mode) to FloatingPolicy.shouldAttach(FloatingMode.fromIndex(mode), perm, screenOn, mainVisible)
            }.distinctUntilChanged().collect { (mode, attach) ->
                if (mode == FloatingMode.Off) {
                    detach(); stopSelf(); return@collect
                }
                if (attach) attach() else detach()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService her çağrıldığında yeniden ön plana alınmalı (aksi hâlde sistem ANR sayar).
        startForeground(NOTIFICATION_ID, buildNotification())
        if (!FloatingOverlay.shouldRun(this)) stopSelf()
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        host.updateScreen()
    }

    override fun onDestroy() {
        running = false
        detach()
        scope.cancel()
        super.onDestroy()
    }

    private fun attach() {
        if (root != null) return
        val manager = wm ?: return
        if (!FloatingOverlay.granted(this)) return
        val o = OverlayOwner().also { it.resume() }
        val frame = OutsideAwareFrame(this) { host.outsideTouch() }
        val compose = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent { FloatingPanel(host) }
        }
        frame.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        frame.setViewTreeLifecycleOwner(o)
        frame.setViewTreeSavedStateRegistryOwner(o)
        frame.setViewTreeViewModelStoreOwner(o)
        // Tam ekran sezgisi: sistem çubukları görünürken gizlenirse öndeki uygulama sürükleyici kipe geçmiştir.
        ViewCompat.setOnApplyWindowInsetsListener(frame) { _, insets ->
            val shown = insets.isVisible(WindowInsetsCompat.Type.statusBars()) ||
                insets.isVisible(WindowInsetsCompat.Type.navigationBars())
            host.onBars(shown)
            insets
        }
        val lp = host.newParams()
        if (runCatching { manager.addView(frame, lp) }.isFailure) {
            o.destroy()
            return
        }
        root = frame
        owner = o
        host.attached(frame, lp)
    }

    private fun detach() {
        val r = root ?: return
        root = null
        host.detached()
        runCatching { wm?.removeViewImmediate(r) }
        owner?.destroy()
        owner = null
    }

    /**
     * Kompozisyonun pencereyle konuştuğu yüz: ekran boyutu, kenara bağlama, serbest konum. Tüm çağrılar ana iş
     * parçacığında (Compose ve servis aynı Looper).
     */
    inner class Host {
        private var view: View? = null
        private var params: WindowManager.LayoutParams? = null

        private val _screen = MutableStateFlow(ScreenSize(1920, 1080, 1f))
        val screen: StateFlow<ScreenSize> = _screen.asStateFlow()

        /** Sistem çubukları görünür mü (null = henüz bilinmiyor) ve bu servis ömründe hiç görünür oldu mu. */
        private val _barsVisible = MutableStateFlow<Boolean?>(null)
        val barsVisible: StateFlow<Boolean?> = _barsVisible.asStateFlow()
        @Volatile var barsEverVisible = false
            private set

        /** Pencere dışına dokunma (açık şeridi kapatmak için). */
        private val _outside = MutableStateFlow(0)
        val outside: StateFlow<Int> = _outside.asStateFlow()

        val context: Context get() = this@FloatingService

        fun updateScreen() {
            val m = currentMetrics()
            _screen.value = ScreenSize(m.first, m.second, resources.displayMetrics.density)
        }

        @Suppress("DEPRECATION")
        private fun currentMetrics(): Pair<Int, Int> {
            val manager = wm
            if (manager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val b = manager.currentWindowMetrics.bounds
                return b.width() to b.height()
            }
            val dm = DisplayMetrics()
            manager?.defaultDisplay?.getRealMetrics(dm) ?: return resources.displayMetrics.let { it.widthPixels to it.heightPixels }
            return dm.widthPixels to dm.heightPixels
        }

        internal fun onBars(shown: Boolean) {
            if (shown) barsEverVisible = true
            _barsVisible.value = shown
        }

        internal fun outsideTouch() { _outside.value = _outside.value + 1 }

        internal fun newParams(): WindowManager.LayoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0; y = 0
            title = "bivaydi-floating"
        }

        internal fun attached(v: View, lp: WindowManager.LayoutParams) { view = v; params = lp }
        internal fun detached() { view = null; params = null }

        /** Mini dock: seçilen kenarın ortasına bağlı ([margin] px içeride). */
        fun anchorEdge(edge: DockPosition, margin: Int) {
            val lp = params ?: return
            lp.gravity = when (edge) {
                DockPosition.Left -> Gravity.START or Gravity.CENTER_VERTICAL
                DockPosition.Right -> Gravity.END or Gravity.CENTER_VERTICAL
                DockPosition.Top -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
                DockPosition.Bottom -> Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            }
            lp.x = if (edge.vertical) margin else 0
            lp.y = if (edge.vertical) 0 else margin
            apply(lp)
        }

        /** Balon / bilgi hapı: sol üst köşeden serbest konum (px). */
        fun moveTo(x: Int, y: Int) {
            val lp = params ?: return
            lp.gravity = Gravity.TOP or Gravity.START
            lp.x = x; lp.y = y
            apply(lp)
        }

        /** Serbest konumdaki pencerenin sol üst köşesi (px). */
        fun position(): Pair<Int, Int> = params?.let { it.x to it.y } ?: (0 to 0)

        private fun apply(lp: WindowManager.LayoutParams) {
            val v = view ?: return
            runCatching { wm?.updateViewLayout(v, lp) }
        }
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        runCatching {
            if (nm?.getNotificationChannel(CHANNEL) == null) {
                nm?.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Uygulamaların üstünde", NotificationManager.IMPORTANCE_MIN).apply {
                        setShowBadge(false)
                        setSound(null, null)
                        enableVibration(false)
                    },
                )
            }
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("bivaydi diğer uygulamaların üstünde")
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .build()
    }
}

/** Ekran boyutu (px) + yoğunluk. */
data class ScreenSize(val width: Int, val height: Int, val density: Float) {
    val landscape: Boolean get() = width >= height
}

/** Pencere dışına dokunma (FLAG_WATCH_OUTSIDE_TOUCH → ACTION_OUTSIDE) çocuk görünümlerden önce yakalanır. */
private class OutsideAwareFrame(ctx: Context, private val onOutside: () -> Unit) : FrameLayout(ctx) {
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            onOutside()
            return true
        }
        return super.dispatchTouchEvent(ev)
    }
}

/** Yüzen pencerenin yaşam döngüsü: penceredeyken RESUMED (servisin değil, pencerenin ömrü). */
private class OverlayOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()
    override val lifecycle: Lifecycle get() = registry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    fun resume() {
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        when (registry.currentState) {
            Lifecycle.State.DESTROYED -> return
            Lifecycle.State.INITIALIZED -> Unit
            else -> registry.currentState = Lifecycle.State.DESTROYED
        }
        store.clear()
    }
}
