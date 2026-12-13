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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Sinyal kamerası için tek Camera2 oturumu, BİRDEN ÇOK yüzeye (gösterge Presentation'ı + orta ekran penceresi).
 * Aynı kamerayı iki pencere ayrı ayrı açsaydı Camera2 ilkini düşürürdü; bu sınıf kamerayı bir kez açar ve tüm bağlı
 * yüzeylere aynı önizlemeyi gönderir. Yalnız ÖNİZLEME (kayıt yok); araca hiçbir komut gönderilmez.
 *
 * Yaşam döngüsü (sızıntı yok):
 *  - Kamera yalnız [setCamera] bir kimlik verdiyse VE en az bir yüzey bağlıysa açıktır.
 *  - Son yüzey ayrılınca ya da [setCamera] `null` alınca oturum + cihaz + Surface'ler hemen kapatılır.
 *  - [release] her şeyi kapatır ve iş parçacığını bitirir.
 * Açılamazsa (DiLink 5'te Camera2 üçüncü taraf uygulamayı reddedebilir; bkz. [BlindSpotPreviewController] notu)
 * çökmez: [PreviewState.Failed] yayınlar ve aynı kimlik için [setCamera] yeniden değişene kadar tekrar denemez.
 * Tüm Camera2 çağrıları kendi [HandlerThread]'inde koşar.
 */
class SignalCameraSession(context: Context, name: String = "signal-cam") {
    private val app = context.applicationContext
    private val manager: CameraManager? = runCatching { app.getSystemService(CameraManager::class.java) }.getOrNull()
    private val sizeStore = PreviewSizeStore.get(app)
    private val thread = HandlerThread(name).apply { start() }
    private val handler = Handler(thread.looper)

    private val _state = MutableStateFlow<PreviewState>(PreviewState.Idle)
    val state: StateFlow<PreviewState> = _state.asStateFlow()

    private class Target(val texture: SurfaceTexture) { var surface: Surface? = null }

    // ---- Yalnız handler iş parçacığında ----
    private val targets = LinkedHashMap<Any, Target>()
    private var wantedId: String? = null
    private var openId: String? = null
    private var opening = false
    private var failed = false
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var size: PxSize = PxSize.HD
    private var generation = 0
    @Volatile private var released = false

    /** Gösterilecek kamera; `null` = kapat. Aynı değer tekrar verilirse bir şey yapmaz. */
    fun setCamera(cameraId: String?) = post {
        val id = cameraId?.takeIf { it.isNotBlank() }
        if (id == wantedId) return@post
        wantedId = id
        failed = false
        reconcile()
    }

    /** Bir pencerenin yüzeyini bağlar ([key] pencereye özgü). */
    fun attach(key: Any, texture: SurfaceTexture) = post {
        targets.remove(key)?.let { old -> if (old.texture !== texture) old.surface?.release() }
        targets[key] = Target(texture)
        reconcile(reconfigure = true)
    }

    /**
     * Yüzeyi ayırır. Önce oturum bu yüzeysiz yeniden kurulur ya da kapatılır, SONRA Surface (ve istenirse
     * [releaseTexture]) bırakılır: kamera serbest bırakılmış tampona yazmaz. [releaseTexture] bu anahtar zaten
     * ayrılmış olsa da bırakılır (TextureView'dan `false` döndürülen doku sahipsiz kalmasın).
     */
    fun detach(key: Any, releaseTexture: SurfaceTexture?) {
        if (released) { runCatching { releaseTexture?.release() }; return }
        handler.post {
            val t = targets.remove(key)
            if (t != null && !released) reconcile(reconfigure = true)
            runCatching { t?.surface?.release() }
            runCatching { releaseTexture?.release() }
        }
    }

    fun release() {
        if (released) return
        released = true
        handler.post {
            generation++
            closeDevice()
            targets.values.forEach { runCatching { it.surface?.release() } }
            targets.clear()
            _state.value = PreviewState.Idle
            thread.quitSafely()
        }
    }

    private fun post(block: () -> Unit) {
        if (released) return
        handler.post { if (!released) block() }
    }

    private fun reconcile(reconfigure: Boolean = false) {
        val id = wantedId
        if (id == null || targets.isEmpty()) {
            closeDevice()
            _state.value = PreviewState.Idle
            return
        }
        if (failed) return
        if (openId != id) {
            closeDevice()
            open(id)
            return
        }
        if (reconfigure && !opening) device?.let { configure(it, generation) }
    }

    @SuppressLint("MissingPermission")
    private fun open(cameraId: String) {
        val gen = ++generation
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            fail("Kamera izni yok"); return
        }
        val m = manager ?: run { fail("CameraManager yok"); return }
        size = runCatching { chooseSize(m, cameraId) }.getOrNull() ?: PxSize.HD
        openId = cameraId
        opening = true
        _state.value = PreviewState.Opening
        try {
            m.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (gen != generation || released) { runCatching { camera.close() }; return }
                    opening = false
                    device = camera
                    configure(camera, gen)
                }
                override fun onDisconnected(camera: CameraDevice) {
                    runCatching { camera.close() }
                    if (gen == generation) { device = null; fail("Kamera başka uygulamaya geçti", busy = true) }
                }
                override fun onError(camera: CameraDevice, error: Int) {
                    runCatching { camera.close() }
                    if (gen == generation) {
                        device = null
                        val busy = error == CameraDevice.StateCallback.ERROR_CAMERA_IN_USE ||
                            error == CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE
                        fail("Kamera hatası $error", busy)
                    }
                }
            }, handler)
        } catch (e: CameraAccessException) {
            fail("Açılamadı: ${e.reason}", busy = e.reason == CameraAccessException.CAMERA_IN_USE || e.reason == CameraAccessException.MAX_CAMERAS_IN_USE)
        } catch (e: SecurityException) {
            fail("Sistem kamerasına erişim yok")
        } catch (e: Exception) {
            fail(e.javaClass.simpleName + (e.message?.let { ": $it" } ?: ""))
        }
    }

    @Suppress("DEPRECATION")
    private fun configure(camera: CameraDevice, gen: Int) {
        runCatching { session?.stopRepeating() }
        runCatching { session?.close() }
        session = null
        if (targets.isEmpty()) return
        try {
            val surfaces = targets.values.map { t ->
                t.surface ?: run {
                    t.texture.setDefaultBufferSize(size.width, size.height)
                    Surface(t.texture).also { t.surface = it }
                }
            }
            camera.createCaptureSession(surfaces, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(cs: CameraCaptureSession) {
                    if (gen != generation || device !== camera) { runCatching { cs.close() }; return }
                    // Bu arada yüzey listesi değiştiyse yeni oturum zaten istenmiştir; eski yüzeylere istek gönderme.
                    val live = targets.values.mapNotNull { it.surface }
                    if (live.isEmpty() || !live.containsAll(surfaces) || live.size != surfaces.size) { runCatching { cs.close() }; return }
                    session = cs
                    try {
                        val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { surfaces.forEach { addTarget(it) } }
                        cs.setRepeatingRequest(req.build(), null, handler)
                        _state.value = PreviewState.Streaming(Size(size.width, size.height))
                    } catch (e: Exception) {
                        fail("Önizleme başlatılamadı")
                    }
                }
                override fun onConfigureFailed(cs: CameraCaptureSession) {
                    if (gen == generation) fail("Kamera oturumu kurulamadı")
                }
            }, handler)
        } catch (e: Exception) {
            fail("Önizleme hazırlanamadı")
        }
    }

    private fun fail(message: String, busy: Boolean = false) {
        failed = true
        closeDevice()
        _state.value = PreviewState.Failed(busy, message)
    }

    private fun closeDevice() {
        generation++
        runCatching { session?.stopRepeating() }
        runCatching { session?.close() }
        session = null
        runCatching { device?.close() }
        device = null
        openId = null
        opening = false
        // Surface'ler bir sonraki oturumda yeniden kullanılabilir; boyut değişebileceği için bırakılıp yeniden kurulur.
        targets.values.forEach { t -> runCatching { t.surface?.release() }; t.surface = null }
    }

    /** ≤ 720p (küçük pencere): ortak [PreviewSizePolicy] + kamera başına "bozuk/doğrulandı" işaretleri. */
    private fun chooseSize(m: CameraManager, id: String): PxSize? {
        val map = m.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return null
        val sizes = map.getOutputSizes(SurfaceTexture::class.java)?.map { PxSize(it.width, it.height) }.orEmpty()
        return PreviewSizePolicy.choose(sizes, null, PreviewResolutionMode.P720, sizeStore.verified(id), sizeStore.bad(id))
    }
}
