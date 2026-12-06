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

    fun start(cameraId: String, texture: SurfaceTexture, record: Boolean, preferHevc: Boolean, by: Any? = null) {
        handler.post {
            closeInternal()
            owner = by
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                _state.value = DashcamState.Error("Kamera izni yok"); return@post
            }
            val m = manager ?: run { _state.value = DashcamState.Error("CameraManager yok"); return@post }
            val size = runCatching { chooseSize(m, cameraId) }.getOrNull()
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
            owner = null
            _state.value = DashcamState.Idle
        }
    }

    /** Yalnız kamerayı en son [by] açtıysa kapatır; başkası devraldıysa hiçbir şey yapmaz. */
    fun stopIfOwner(by: Any) {
        handler.post {
            if (owner !== by) return@post
            closeInternal()
            owner = null
            _state.value = DashcamState.Idle
        }
    }

    private fun chooseSize(m: CameraManager, id: String): Size {
        val map = m.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?: error("map yok")
        val rec = map.getOutputSizes(MediaRecorder::class.java)?.toList().orEmpty()
        val tex = map.getOutputSizes(SurfaceTexture::class.java)?.toSet().orEmpty()
        val candidates = rec.filter { it in tex && it.width <= 1920 && it.height <= 1080 }
            .ifEmpty { rec }.ifEmpty { tex.toList() }
        // Önizleme kalitesi: 1920x1080'e kadar en yüksek çözünürlük (eskiden 1280 ile sınırlıydı → bulanık görüntü).
        return candidates.filter { it.width <= 1920 }.maxByOrNull { it.width * it.height }
            ?: candidates.minBy { it.width * it.height }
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
    }
}
