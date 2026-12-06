package com.bivaydi.premium.core.vehicle.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import androidx.core.content.ContextCompat
import com.bivaydi.premium.core.vehicle.model.TurnSignalState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class BlindSpotSide { LEFT, RIGHT }

/** Ekranda gösterilecek kör nokta penceresi: hangi taraf, araç şu an uyarıyor mu. */
data class BlindSpotDisplay(val side: BlindSpotSide, val alerting: Boolean)

/**
 * Kör nokta penceresinin aç/kapa zamanlaması (saf mantık, birim testli).
 *
 * - Araç bir tarafta taşıt bildirince (ve o tarafa kamera seçiliyse) pencere açılır.
 * - Uyarı bitince pencere [closeDelayMs] (2 sn) daha açık kalır, sonra kapanır.
 * - İki taraf birden uyarırsa açık olan taraf korunur; ilk açılışta SOL (sollama tarafı) öncelikli.
 * - Bayat veri (OverDrive yanıtı [staleAfterMs]'den eski) uyarı sayılmaz: kopan bağlantı pencereyi açık tutmaz.
 * - Sinyal (gerçek okuma, [signalSide]) o tarafa kamera seçiliyse pencereyi radar uyarısı olmadan da açar
 *   (yeşil kenar); radar uyarısı her zaman önceliklidir (turuncu kenar).
 */
class BlindSpotHold(
    private val closeDelayMs: Long = CLOSE_DELAY_MS,
    private val staleAfterMs: Long = STALE_AFTER_MS,
) {
    private var shown: BlindSpotSide? = null
    private var lastAlertMs: Long = 0L

    /** Araç verisinden şu an uyarı veren ve kamerası seçili taraf (yoksa null). */
    fun alertingSide(
        left: Boolean?, right: Boolean?,
        leftCameraChosen: Boolean, rightCameraChosen: Boolean,
        snapshotMs: Long, nowWallMs: Long,
    ): BlindSpotSide? {
        if (nowWallMs - snapshotMs > staleAfterMs) return null
        val l = left == true && leftCameraChosen
        val r = right == true && rightCameraChosen
        return when {
            l && r -> shown ?: BlindSpotSide.LEFT
            l -> BlindSpotSide.LEFT
            r -> BlindSpotSide.RIGHT
            else -> null
        }
    }

    /**
     * [nowMs] monoton saat (elapsedRealtime). [side] = şu an gösterilmesi gereken taraf ya da null.
     * [alerting] = aracın radarı uyarıyor mu (false: yalnız sinyal açık).
     */
    fun update(nowMs: Long, side: BlindSpotSide?, alerting: Boolean = side != null): BlindSpotDisplay? {
        if (side != null) {
            shown = side
            lastAlertMs = nowMs
            return BlindSpotDisplay(side, alerting = alerting)
        }
        val s = shown ?: return null
        if (nowMs - lastAlertMs >= closeDelayMs) {
            shown = null
            return null
        }
        return BlindSpotDisplay(s, alerting = false)
    }

    /** Kapanmaya kalan süre (ms); pencere kapalıysa 0. */
    fun msUntilClose(nowMs: Long): Long =
        if (shown == null) 0L else (closeDelayMs - (nowMs - lastAlertMs)).coerceAtLeast(0L)

    fun reset() { shown = null; lastAlertMs = 0L }

    companion object {
        const val CLOSE_DELAY_MS = 2_000L
        const val STALE_AFTER_MS = 6_000L
        /** Sinyal okuması (~4 Hz) bu süreden eskiyse yok sayılır. */
        const val SIGNAL_STALE_AFTER_MS = 3_000L

        /**
         * Sinyalin gösterdiği ve kamerası seçili taraf. Dörtlü / yok / bilinmiyor (null) / bayat okuma → null.
         * [signalAtMs] = sinyalin okunduğu duvar saati (CarProperty); null ise bilinmiyor sayılır.
         */
        fun signalSide(
            signal: TurnSignalState?,
            leftCameraChosen: Boolean, rightCameraChosen: Boolean,
            signalAtMs: Long?, nowWallMs: Long,
            staleAfterMs: Long = SIGNAL_STALE_AFTER_MS,
        ): BlindSpotSide? {
            val at = signalAtMs ?: return null
            if (nowWallMs - at > staleAfterMs) return null
            return when (signal) {
                TurnSignalState.LEFT -> BlindSpotSide.LEFT.takeIf { leftCameraChosen }
                TurnSignalState.RIGHT -> BlindSpotSide.RIGHT.takeIf { rightCameraChosen }
                TurnSignalState.NONE, TurnSignalState.HAZARD, null -> null
            }
        }
    }
}

sealed interface PreviewState {
    data object Idle : PreviewState
    data object Opening : PreviewState
    data class Streaming(val size: Size) : PreviewState
    /** [busy] = kamera başka bir yerde açık / sınır doldu; değilse erişim reddi ya da donanım hatası. */
    data class Failed(val busy: Boolean, val message: String) : PreviewState
}

/**
 * Yalnız ÖNİZLEME için küçük Camera2 denetleyicisi (kayıt yok, dashcam denetleyicisinden bağımsız).
 * Tüm Camera2 çağrıları kendi arka plan [HandlerThread]'inde koşar.
 *
 * DiLink notu: OverDrive'ın DiLink 5 araştırması (DILINK5_CAMERA_CAPTURE_DISCOVERY.md, MIT) Camera2'nin bazı
 * DiLink 5 sürümlerinde üçüncü taraf uygulamaları `SYSTEM_CAMERA` izniyle reddettiğini, çevre kameralarının
 * QCarCam/AIS yoluyla sunulduğunu bildirir. Bu yüzden açma hatası beklenen bir durumdur: çökmez,
 * [PreviewState.Failed] olarak raporlanır. Bu sınıf araca hiçbir komut göndermez.
 */
class BlindSpotPreviewController(context: Context, name: String = "blindspot-cam") {
    private val appContext = context.applicationContext
    private val manager: CameraManager? = appContext.getSystemService(CameraManager::class.java)
    private val thread = HandlerThread(name).apply { start() }
    private val handler = Handler(thread.looper)

    private val _state = MutableStateFlow<PreviewState>(PreviewState.Idle)
    val state: StateFlow<PreviewState> = _state.asStateFlow()

    // Yalnız handler iş parçacığında erişilir.
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var surface: Surface? = null
    private var generation = 0
    @Volatile private var released = false

    @SuppressLint("MissingPermission")
    fun open(cameraId: String, texture: SurfaceTexture) {
        if (released) return
        handler.post {
            closeInternal()
            val gen = ++generation
            if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                _state.value = PreviewState.Failed(false, "Kamera izni yok"); return@post
            }
            val m = manager ?: run { _state.value = PreviewState.Failed(false, "CameraManager yok"); return@post }
            val size = runCatching { chooseSize(m, cameraId) }.getOrNull() ?: Size(1280, 720)
            _state.value = PreviewState.Opening
            try {
                m.openCamera(cameraId, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (gen != generation || released) { runCatching { camera.close() }; return }
                        device = camera
                        startSession(camera, texture, size, gen)
                    }
                    override fun onDisconnected(camera: CameraDevice) {
                        runCatching { camera.close() }
                        if (gen == generation) { device = null; _state.value = PreviewState.Failed(true, "Kamera başka uygulamaya geçti") }
                    }
                    override fun onError(camera: CameraDevice, error: Int) {
                        runCatching { camera.close() }
                        if (gen == generation) {
                            device = null
                            val busy = error == CameraDevice.StateCallback.ERROR_CAMERA_IN_USE ||
                                error == CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE
                            _state.value = PreviewState.Failed(busy, "Kamera hatası: $error")
                        }
                    }
                }, handler)
            } catch (e: CameraAccessException) {
                val busy = e.reason == CameraAccessException.CAMERA_IN_USE ||
                    e.reason == CameraAccessException.MAX_CAMERAS_IN_USE
                _state.value = PreviewState.Failed(busy, e.message ?: "Kamera açılamadı")
            } catch (e: SecurityException) {
                // DiLink 5'te beklenen: SYSTEM_CAMERA izni gerekiyor.
                _state.value = PreviewState.Failed(false, "Sistem kamerasına erişim yok")
            } catch (e: Exception) {
                _state.value = PreviewState.Failed(false, e.message ?: "Kamera açılamadı")
            }
        }
    }

    fun close() {
        handler.post {
            generation++
            closeInternal()
            _state.value = PreviewState.Idle
        }
    }

    /** Kamerayı bırakır ve iş parçacığını sonlandırır; sonrasında [open] etkisizdir. */
    fun release() {
        if (released) return
        released = true
        handler.post {
            generation++
            closeInternal()
            _state.value = PreviewState.Idle
            thread.quitSafely()
        }
    }

    @Suppress("DEPRECATION")
    private fun startSession(camera: CameraDevice, texture: SurfaceTexture, size: Size, gen: Int) {
        try {
            texture.setDefaultBufferSize(size.width, size.height)
            val s = Surface(texture).also { surface = it }
            camera.createCaptureSession(listOf(s), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(cs: CameraCaptureSession) {
                    if (gen != generation) { runCatching { cs.close() }; return }
                    session = cs
                    try {
                        val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(s) }
                        cs.setRepeatingRequest(req.build(), null, handler)
                        _state.value = PreviewState.Streaming(size)
                    } catch (e: Exception) {
                        _state.value = PreviewState.Failed(false, "Önizleme başlatılamadı: ${e.message}")
                    }
                }
                override fun onConfigureFailed(cs: CameraCaptureSession) {
                    if (gen == generation) _state.value = PreviewState.Failed(false, "Kamera oturumu yapılandırılamadı")
                }
            }, handler)
        } catch (e: Exception) {
            _state.value = PreviewState.Failed(false, "Önizleme hazırlanamadı: ${e.message}")
        }
    }

    private fun closeInternal() {
        runCatching { session?.close() }
        session = null
        runCatching { device?.close() }
        device = null
        runCatching { surface?.release() }
        surface = null
    }

    /** Önizleme için ≤ 1280×720 en büyük boyut (küçük pencere; gereksiz bant genişliği yok). */
    private fun chooseSize(m: CameraManager, id: String): Size {
        val map = m.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?: error("map yok")
        val sizes = map.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
        return sizes.filter { it.width <= 1280 && it.height <= 720 }.maxByOrNull { it.width * it.height }
            ?: sizes.minByOrNull { it.width * it.height }
            ?: error("boyut yok")
    }
}
