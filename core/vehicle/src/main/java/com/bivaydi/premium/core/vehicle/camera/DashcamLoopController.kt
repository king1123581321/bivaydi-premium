package com.bivaydi.premium.core.vehicle.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.graphics.ImageFormat
import android.media.ImageReader
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface DashcamState {
    data object Idle : DashcamState
    data class Previewing(val cameraId: String, val size: Size) : DashcamState
    data class Recording(val cameraId: String, val size: Size, val currentFile: String, val segments: Int, val hevc: Boolean) : DashcamState
    data class Error(val message: String) : DashcamState
}

/**
 * Gerçek `Camera2` + `MediaRecorder` döngüsel kayıt.
 * Kesintisiz segment geçişi: `setMaxFileSize` + `MEDIA_RECORDER_INFO_MAX_FILESIZE_APPROACHING`
 * olayında `setNextOutputFile()` (API 26+). Her yeni segmentte en eski dosyalar silinir;
 * darbe anındaki segment [protectCurrentSegment] ile korunur.
 * Ses kaydedilmez (mikrofon dBFS ölçümüyle çakışmasın diye).
 */
class DashcamLoopController(
    private val context: Context,
    val outputDir: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "dashcam"),
) {
    @Volatile var segmentBytes: Long = 45L * 1024 * 1024   // ~60 sn @ 6 Mbps
    @Volatile var maxSegments: Int = 10
    @Volatile var bitRate: Int = 6_000_000

    private val _state = MutableStateFlow<DashcamState>(DashcamState.Idle)
    val state: StateFlow<DashcamState> = _state.asStateFlow()

    private val thread = HandlerThread("dashcam").apply { start() }
    private val handler = Handler(thread.looper)
    private val manager = context.getSystemService(CameraManager::class.java)

    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var recorder: MediaRecorder? = null
    private var previewSurface: Surface? = null
    private var currentFile: File? = null
    private var pendingFile: File? = null
    private val protected = mutableSetOf<String>()
    private var segmentCount = 0

    fun isHevcEncoderAvailable(): Boolean = runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, true) }
        }
    }.getOrDefault(false)

    fun protectCurrentSegment() {
        handler.post { currentFile?.name?.let { protected += it } }
    }

    fun segments(): List<File> =
        outputDir.listFiles { f -> f.extension == "mp4" }?.sortedByDescending { it.lastModified() } ?: emptyList()

    @SuppressLint("MissingPermission")
    /** Kayıt dosyasına yazılacak dönüş (derece); null = kameranın bildirdiği SENSOR_ORIENTATION. */
    @Volatile var orientationOverride: Int? = null

    /**
     * Kamerayı en son açan (yalnız [start]'a `by` verildiyse; AR ekranı/Nöbetçi null verir). Paylaşılan tek
     * kamera sahibi kuralı: Kokpit'in küçük AR görünümü kamerayı yalnız boştayken açar ve [stopIfOwner] ile
     * yalnız kendi oturumunu kapatır (geçiş animasyonunda AR ekranının oturumunu düşürmez).
     */
    @Volatile private var owner: Any? = null

    fun isOwnedBy(by: Any): Boolean = owner === by

    private val sizeStore = PreviewSizeStore.get(context)

    /** Son [start] parametreleri: bozuk önizlemede aynı oturumu daha küçük boyutla yeniden açmak için. */
    private class StartArgs(val cameraId: String, val texture: SurfaceTexture, val record: Boolean, val preferHevc: Boolean, val by: Any?)
    @Volatile private var lastStart: StartArgs? = null
    /** Şu an açık oturumun kamerası/boyutu (yalnız dashcam iş parçacığında yazılır). */
    @Volatile private var activeCameraId: String? = null
    @Volatile private var activeSize: PxSize? = null

    /**
     * Önizleme bozuk görünüyor (gökkuşağı şerit / sürtünme, [PreviewHealthTracker]): bu boyut bu kamera için kalıcı
     * "bozuk" işaretlenir ve oturum bir alt listelenmiş boyutla yeniden açılır. Oturum bu arada değiştiyse yok sayılır.
     * Dönen: yeniden açma planlandıysa true (en küçük boyuttaysa false).
     */
    fun reportPreviewCorrupt(cameraId: String, width: Int, height: Int): Boolean {
        val s = PxSize(width, height)
        if (activeCameraId != cameraId || activeSize != s) return false
        val m = manager ?: return false
        val lower = runCatching {
            val (tex, rec) = listSizes(m, cameraId)
            PreviewSizePolicy.nextLower(s, tex, if (lastStart?.record == true) rec else null, sizeStore.bad(cameraId))
        }.getOrNull()
        sizeStore.markBad(cameraId, s)
        if (lower == null) return false
        handler.post {
            val a = lastStart ?: return@post
            if (a.cameraId != cameraId || activeSize != s) return@post
            start(a.cameraId, a.texture, a.record, a.preferHevc, a.by)
        }
        return true
    }

    /** Önizleme bu boyutta kesintisiz temiz çalıştı: Otomatik modda 1080p ancak bu işaretle seçilir. */
    fun reportPreviewVerified(cameraId: String, width: Int, height: Int) {
        val s = PxSize(width, height)
        if (activeCameraId == cameraId && activeSize == s) sizeStore.markVerified(cameraId, s)
    }

    fun start(cameraId: String, texture: SurfaceTexture, record: Boolean, preferHevc: Boolean, by: Any? = null) {
        handler.post {
            closeInternal()
            owner = by
            lastStart = StartArgs(cameraId, texture, record, preferHevc, by)
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                _state.value = DashcamState.Error("Kamera izni yok"); return@post
            }
            val m = manager ?: run { _state.value = DashcamState.Error("CameraManager yok"); return@post }
            val size = runCatching { chooseSize(m, cameraId, record) }.getOrNull()
                ?: run { _state.value = DashcamState.Error("Kamera $cameraId boyut listesi okunamadı"); return@post }
            try {
                m.openCamera(cameraId, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        device = camera
                        createSession(camera, cameraId, texture, size, record, preferHevc)
                    }
                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close(); device = null
                        _state.value = DashcamState.Error("Kamera bağlantısı koptu (başka uygulama almış olabilir)")
                    }
                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close(); device = null
                        _state.value = DashcamState.Error("Kamera hatası: $error")
                    }
                }, handler)
            } catch (e: Exception) {
                _state.value = DashcamState.Error("Kamera açılamadı: ${e.message}")
            }
        }
    }

    fun stop() {
        handler.post {
            closeInternal()
            lastStart = null
            owner = null
            _state.value = DashcamState.Idle
        }
    }

    /** Yalnız kamerayı en son [by] açtıysa kapatır; başkası devraldıysa hiçbir şey yapmaz. */
    fun stopIfOwner(by: Any) {
        handler.post {
            if (owner !== by) return@post
            closeInternal()
            lastStart = null
            owner = null
            _state.value = DashcamState.Idle
        }
    }

    // ---- Tek kare (Uzaktan Tanılama Bağlantısı) ----
    private var stillReader: ImageReader? = null
    private var stillCallback: ((ByteArray?, String?) -> Unit)? = null

    /**
     * Kamera BOŞTAYSA tek bir JPEG kare alır ve kamerayı hemen bırakır. Hiçbir zaman başka sahibin oturumunu
     * kapatmaz: bu denetleyicide açık oturum varsa, başka bir sahip kayıtlıysa ya da Camera2 kimliği şu an
     * herhangi bir istemcide (kör nokta önizlemesi, sistem/başka uygulama) açıksa reddeder. Çekim sırasında
     * başka ekran [start] çağırırsa o kazanır; bu çekim "kamera başka ekrana geçti" ile biter.
     * [onResult] dashcam iş parçacığında çağrılır: (jpeg, null) ya da (null, hata).
     */
    @SuppressLint("MissingPermission")
    fun captureStill(cameraId: String, by: Any, timeoutMs: Long = 6_000L, onResult: (ByteArray?, String?) -> Unit) {
        val m = manager ?: run { onResult(null, "CameraManager yok"); return }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            onResult(null, "Kamera izni yok"); return
        }
        // Kamera kimliğinin sistem genelinde boş olup olmadığı: geri çağrı kayıt anında mevcut durumu bildirir.
        val availability = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
        val cb = object : CameraManager.AvailabilityCallback() {
            override fun onCameraAvailable(id: String) { availability[id] = true }
            override fun onCameraUnavailable(id: String) { availability[id] = false }
        }
        runCatching { m.registerAvailabilityCallback(cb, handler) }
        handler.postDelayed({
            runCatching { m.unregisterAvailabilityCallback(cb) }
            val busyHere = device != null || session != null || owner != null || stillCallback != null
            val s = _state.value
            when {
                busyHere || s is DashcamState.Previewing || s is DashcamState.Recording ->
                    onResult(null, "Kamera uygulama içinde kullanımda (sahibi bırakmadı)")
                availability[cameraId] == false -> onResult(null, "Kamera şu an başka bir istemcide açık")
                else -> openForStill(m, cameraId, by, timeoutMs, onResult)
            }
        }, 400L)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun openForStill(m: CameraManager, cameraId: String, by: Any, timeoutMs: Long, onResult: (ByteArray?, String?) -> Unit) {
        val size = runCatching {
            val map = m.getCameraCharacteristics(cameraId).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val jpeg = map?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
            jpeg.filter { it.width <= 1920 }.maxByOrNull { it.width * it.height } ?: jpeg.minByOrNull { it.width * it.height }
        }.getOrNull() ?: run { onResult(null, "Kamera $cameraId JPEG boyutu yok"); return }
        owner = by
        stillCallback = onResult
        val reader = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 2)
        stillReader = reader
        var frames = 0
        val startedAt = android.os.SystemClock.elapsedRealtime()
        reader.setOnImageAvailableListener({ r ->
            val img = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                frames++
                // Pozlama otursun: ilk ~0,8 sn / 6 kare atlanır.
                if (frames < 6 && android.os.SystemClock.elapsedRealtime() - startedAt < 800L) return@setOnImageAvailableListener
                val buf = img.planes[0].buffer
                val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
                finishStill(bytes, null)
            } finally {
                runCatching { img.close() }
            }
        }, handler)
        handler.postDelayed({ if (stillReader === reader) finishStill(null, "Zaman aşımı") }, timeoutMs)
        try {
            m.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (stillReader !== reader) { runCatching { camera.close() }; return }
                    device = camera
                    try {
                        camera.createCaptureSession(listOf(reader.surface), object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(s: CameraCaptureSession) {
                                if (stillReader !== reader) { runCatching { s.close() }; return }
                                session = s
                                runCatching {
                                    val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(reader.surface) }
                                    s.setRepeatingRequest(req.build(), null, handler)
                                }.onFailure { finishStill(null, "Çekim başlatılamadı: ${it.message}") }
                            }
                            override fun onConfigureFailed(s: CameraCaptureSession) { finishStill(null, "Kamera oturumu yapılandırılamadı") }
                        }, handler)
                    } catch (e: Exception) {
                        finishStill(null, "Oturum açılamadı: ${e.message}")
                    }
                }
                override fun onDisconnected(camera: CameraDevice) {
                    runCatching { camera.close() }
                    if (device === camera) device = null
                    if (stillReader === reader) finishStill(null, "Kamera başka istemciye geçti")
                }
                override fun onError(camera: CameraDevice, error: Int) {
                    runCatching { camera.close() }
                    if (device === camera) device = null
                    if (stillReader === reader) finishStill(null, "Kamera hatası: $error")
                }
            }, handler)
        } catch (e: Exception) {
            finishStill(null, "Kamera açılamadı: ${e.message}")
        }
    }

    /** Yalnız dashcam iş parçacığında. Tek kare oturumunu kapatır ve sonucu bir kez bildirir. */
    private fun finishStill(bytes: ByteArray?, error: String?) {
        val cb = stillCallback ?: return
        stillCallback = null
        val reader = stillReader
        stillReader = null
        runCatching { session?.stopRepeating() }
        runCatching { session?.close() }
        session = null
        runCatching { device?.close() }
        device = null
        runCatching { reader?.close() }
        owner = null
        cb(bytes, error)
    }

    /** (SurfaceTexture boyutları, MediaRecorder boyutları) — HAL'in gerçekten listelediği çıkışlar. */
    private fun listSizes(m: CameraManager, id: String): Pair<List<PxSize>, List<PxSize>> {
        val map = m.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?: error("map yok")
        val tex = map.getOutputSizes(SurfaceTexture::class.java)?.map { PxSize(it.width, it.height) }.orEmpty()
        val rec = map.getOutputSizes(MediaRecorder::class.java)?.map { PxSize(it.width, it.height) }.orEmpty()
        return tex to rec
    }

    /**
     * YALNIZ SurfaceTexture çıkış listesinden ([PreviewSizePolicy]): varsayılan 1280×720; 1920×1080 ayarla ya da bu
     * kamerada doğrulanmışsa. (2026-12-07: 1920×1080 bu DiLink kamerasında gökkuşağı şeritli/kaymış görüntü verdi.)
     */
    private fun chooseSize(m: CameraManager, id: String, record: Boolean): Size {
        val (tex, rec) = listSizes(m, id)
        val s = PreviewSizePolicy.choose(
            textureSizes = tex,
            recorderSizes = if (record) rec else null,
            mode = sizeStore.mode.value,
            verified = sizeStore.verified(id),
            bad = sizeStore.bad(id),
        ) ?: error("SurfaceTexture boyutu yok")
        return Size(s.width, s.height)
    }

    @Suppress("DEPRECATION")
    private fun createSession(
        camera: CameraDevice, cameraId: String, texture: SurfaceTexture, size: Size,
        record: Boolean, preferHevc: Boolean,
    ) {
        try {
            texture.setDefaultBufferSize(size.width, size.height)
            val preview = Surface(texture).also { previewSurface = it }
            val surfaces = mutableListOf(preview)
            val hevc = preferHevc && isHevcEncoderAvailable()
            if (record) {
                outputDir.mkdirs()
                val rec = buildRecorder(size, hevc, cameraId)
                recorder = rec
                surfaces += rec.surface
            }
            camera.createCaptureSession(surfaces, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    session = s
                    try {
                        val req = camera.createCaptureRequest(
                            if (record) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW,
                        ).apply { surfaces.forEach { addTarget(it) } }
                        s.setRepeatingRequest(req.build(), null, handler)
                        activeCameraId = cameraId
                        activeSize = PxSize(size.width, size.height)
                        if (record) {
                            recorder?.start()
                            segmentCount = 1
                            _state.value = DashcamState.Recording(cameraId, size, currentFile?.name ?: "", segmentCount, hevc)
                        } else {
                            _state.value = DashcamState.Previewing(cameraId, size)
                        }
                    } catch (e: Exception) {
                        _state.value = DashcamState.Error("Oturum başlatılamadı: ${e.message}")
                    }
                }
                override fun onConfigureFailed(s: CameraCaptureSession) {
                    _state.value = DashcamState.Error("Kamera oturumu yapılandırılamadı")
                }
            }, handler)
        } catch (e: Exception) {
            _state.value = DashcamState.Error("Kayıt hazırlanamadı: ${e.message}")
        }
    }

    private fun newFile(): File {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        return File(outputDir, "bivaydi_$ts.mp4")
    }

    @Suppress("DEPRECATION")
    private fun buildRecorder(size: Size, hevc: Boolean, cameraId: String): MediaRecorder {
        val rec = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        val first = newFile()
        currentFile = first
        val orientation = orientationOverride ?: runCatching {
            manager?.getCameraCharacteristics(cameraId)?.get(CameraCharacteristics.SENSOR_ORIENTATION)
        }.getOrNull() ?: 0
        rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        rec.setOutputFile(first)
        rec.setVideoEncodingBitRate(bitRate)
        rec.setVideoFrameRate(30)
        rec.setVideoSize(size.width, size.height)
        rec.setVideoEncoder(if (hevc) MediaRecorder.VideoEncoder.HEVC else MediaRecorder.VideoEncoder.H264)
        rec.setOrientationHint(orientation)
        rec.setMaxFileSize(segmentBytes)
        rec.setOnInfoListener { r, what, _ ->
            when (what) {
                MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_APPROACHING -> runCatching {
                    val next = newFile()
                    pendingFile = next
                    r.setNextOutputFile(next)
                }
                MediaRecorder.MEDIA_RECORDER_INFO_NEXT_OUTPUT_FILE_STARTED -> {
                    pendingFile?.let { currentFile = it }
                    pendingFile = null
                    segmentCount++
                    prune()
                    val s = _state.value
                    if (s is DashcamState.Recording) {
                        _state.value = s.copy(currentFile = currentFile?.name ?: "", segments = segmentCount)
                    }
                }
            }
        }
        rec.prepare()
        return rec
    }

    private fun prune() {
        val files = outputDir.listFiles { f -> f.extension == "mp4" }?.sortedBy { it.lastModified() } ?: return
        val removable = files.filter { it.name !in protected && it != currentFile }
        val excess = files.size - maxSegments
        if (excess > 0) removable.take(excess).forEach { it.delete() }
    }

    private fun closeInternal() {
        activeCameraId = null
        activeSize = null
        // Tek kare çekimi sürerken başka ekran kamerayı istedi: çekim iptal, kamera onundur.
        val stillCb = stillCallback
        val stillR = stillReader
        stillCallback = null
        stillReader = null
        runCatching { session?.stopRepeating() }
        runCatching { session?.close() }
        session = null
        recorder?.let { r ->
            runCatching { r.stop() }
            runCatching { r.reset() }
            runCatching { r.release() }
        }
        recorder = null
        runCatching { device?.close() }
        device = null
        runCatching { previewSurface?.release() }
        previewSurface = null
        runCatching { stillR?.close() }
        stillCb?.invoke(null, "Kamera başka ekrana geçti")
    }
}
