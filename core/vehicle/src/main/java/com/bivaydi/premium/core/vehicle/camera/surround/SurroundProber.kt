package com.bivaydi.premium.core.vehicle.camera.surround

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.atan

/**
 * Camera2 keşfi. BLOKLAYICIDIR: yalnız arka plan iş parçacığından (Dispatchers.IO) çağırın.
 * Hiçbir koşulda istisna fırlatmaz; açma testinde her kamera tek tek açılır ve HEMEN kapatılır
 * (görüntü alınmaz, aynı anda en fazla bir kamera açık kalır).
 *
 * Kaynak notu: DiLink 5'te çevre kameralarının QCarCam/AIS üzerinden sunulduğu ve Camera2'nin üçüncü taraf
 * uygulamaları SYSTEM_CAMERA ile reddedebildiği bilgisi OverDrive projesinin
 * DILINK5_CAMERA_CAPTURE_DISCOVERY.md belgesinden alınmıştır (OverDrive, yash-srivastava, MIT lisansı).
 * Buraya kod kopyalanmamıştır; yalnız bulgu aktarılmıştır.
 */
class SurroundProber(context: Context) {
    private val app = context.applicationContext
    private val manager: CameraManager? = runCatching { app.getSystemService(CameraManager::class.java) }.getOrNull()

    fun probe(openTest: Boolean, timeoutMs: Long = 2_500L, maxOpenTests: Int = 12): SurroundProbe {
        val permission = ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val notes = mutableListOf<String>()
        val device = "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})"
        val m = manager ?: return SurroundProbe(
            System.currentTimeMillis(), Build.VERSION.SDK_INT, device, permission, false, "CameraManager yok",
            emptyList(), Build.VERSION.SDK_INT >= 30, emptyList(), emptyList(), notes,
        )
        if (isInstalled("com.byd.cameramanager")) notes += "com.byd.cameramanager kurulu: çevre kameralarını o yönetiyor olabilir"
        if (runCatching { app.packageManager.hasSystemFeature("android.hardware.type.automotive") }.getOrDefault(false)) {
            notes += "Android Automotive özelliği var (CarEvsManager yine de sistem izni ister; kullanılmıyor)"
        }

        var listError: String? = null
        val ids = try { m.cameraIdList.toList() } catch (e: Exception) { listError = e.javaClass.simpleName + ": " + (e.message ?: ""); emptyList() }
        if (ids.isEmpty() && listError == null) {
            notes += "Camera2 hiç kamera göstermiyor: sistem kameraları üçüncü taraf uygulamalardan gizlenmiş olabilir (SYSTEM_CAMERA)"
        }

        val descriptors = mutableListOf<SurroundCameraDescriptor>()
        for (id in ids) {
            val d = describe(m, id, null)
            descriptors += d
            for (phys in d.physicalIds) if (phys !in ids) descriptors += describe(m, phys, id)
        }

        val concurrentApi = Build.VERSION.SDK_INT >= 30
        val concurrent = if (concurrentApi) runCatching {
            m.concurrentCameraIds.map { it.toList().sorted() }
        }.getOrElse { notes += "Eşzamanlı küme sorgusu hata verdi: ${it.javaClass.simpleName}"; emptyList() } else emptyList()

        val attempts = mutableListOf<OpenAttempt>()
        if (openTest) {
            when {
                !permission -> notes += "Açma testi atlandı: kamera izni yok"
                ids.isEmpty() -> notes += "Açma testi atlandı: açılacak kimlik yok"
                else -> {
                    val thread = HandlerThread("surround-probe").apply { start() }
                    val handler = Handler(thread.looper)
                    try {
                        ids.take(maxOpenTests).forEach { id -> attempts += tryOpen(m, id, handler, timeoutMs) }
                    } finally {
                        thread.quitSafely()
                    }
                }
            }
        }
        return SurroundProbe(
            System.currentTimeMillis(), Build.VERSION.SDK_INT, device, permission, true, listError,
            descriptors, concurrentApi, concurrent, attempts, notes,
        )
    }

    private fun isInstalled(pkg: String): Boolean = runCatching {
        @Suppress("DEPRECATION")
        app.packageManager.getPackageInfo(pkg, 0); true
    }.getOrDefault(false)

    private fun describe(m: CameraManager, id: String, physicalOf: String?): SurroundCameraDescriptor = try {
        val ch = m.getCameraCharacteristics(id)
        val facing = when (ch.get(CameraCharacteristics.LENS_FACING)) {
            CameraCharacteristics.LENS_FACING_BACK -> "BACK"
            CameraCharacteristics.LENS_FACING_FRONT -> "FRONT"
            CameraCharacteristics.LENS_FACING_EXTERNAL -> "EXTERNAL"
            else -> "?"
        }
        val level = when (ch.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "?"
        }
        val pixel = ch.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val phys = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val focals = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.toList().orEmpty()
        val hfov = if (phys != null && focals.isNotEmpty() && focals[0] > 0f) {
            Math.toDegrees(2.0 * atan(phys.width / (2.0 * focals[0]))).toFloat()
        } else null
        val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = runCatching { map?.getOutputSizes(SurfaceTexture::class.java)?.toList() }.getOrNull().orEmpty()
        val maxPrev = sizes.maxByOrNull { it.width.toLong() * it.height }
        val tsSource = when (ch.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE)) {
            CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME -> "REALTIME"
            CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_UNKNOWN -> "UNKNOWN"
            else -> "?"
        }
        val caps = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toList()?.mapNotNull { c -> capName(c) }.orEmpty()
        val physicalIds = runCatching { ch.physicalCameraIds.toList().sorted() }.getOrDefault(emptyList())
        SurroundCameraDescriptor(
            id = id, physicalOf = physicalOf, physicalIds = physicalIds, lensFacing = facing, hardwareLevel = level,
            sensorOrientation = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0,
            pixelArray = pixel?.let { "${it.width}x${it.height}" },
            physicalSizeMm = phys?.let { "%.2fx%.2f".format(it.width, it.height) },
            focalLengthsMm = focals, approxHfovDeg = hfov,
            maxPreviewSize = maxPrev?.let { "${it.width}x${it.height}" }, outputSizeCount = sizes.size,
            timestampSource = tsSource,
            lensIntrinsics = ch.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)?.toList(),
            lensDistortion = if (Build.VERSION.SDK_INT >= 28) ch.get(CameraCharacteristics.LENS_DISTORTION)?.toList() else null,
            capabilities = caps,
        )
    } catch (e: Exception) {
        SurroundCameraDescriptor(id = id, physicalOf = physicalOf, error = e.javaClass.simpleName + ": " + (e.message ?: ""))
    }

    private fun capName(c: Int): String? = when (c) {
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA -> "LOGICAL_MULTI_CAMERA"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MONOCHROME -> "MONOCHROME"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW -> "RAW"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT -> "DEPTH"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_SYSTEM_CAMERA -> "SYSTEM_CAMERA"
        else -> null
    }

    @SuppressLint("MissingPermission")
    private fun tryOpen(m: CameraManager, id: String, handler: Handler, timeoutMs: Long): OpenAttempt {
        val t0 = SystemClock.elapsedRealtime()
        val latch = CountDownLatch(1)
        val result = AtomicReference<Pair<Boolean, String>?>(null)
        val opened = AtomicReference<CameraDevice?>(null)
        try {
            m.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    opened.set(camera)
                    result.compareAndSet(null, true to "açıldı")
                    latch.countDown()
                }
                override fun onDisconnected(camera: CameraDevice) {
                    runCatching { camera.close() }
                    result.compareAndSet(null, false to "bağlantı koptu (başka uygulama, muhtemelen sistem kamera yöneticisi)")
                    latch.countDown()
                }
                override fun onError(camera: CameraDevice, error: Int) {
                    runCatching { camera.close() }
                    result.compareAndSet(null, false to deviceErrorText(error))
                    latch.countDown()
                }
            }, handler)
        } catch (e: CameraAccessException) {
            return OpenAttempt(id, false, accessErrorText(e), SystemClock.elapsedRealtime() - t0)
        } catch (e: SecurityException) {
            return OpenAttempt(id, false, "erişim reddedildi (SYSTEM_CAMERA olabilir)", SystemClock.elapsedRealtime() - t0)
        } catch (e: Exception) {
            return OpenAttempt(id, false, e.javaClass.simpleName + ": " + (e.message ?: ""), SystemClock.elapsedRealtime() - t0)
        }
        val done = runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        val ms = SystemClock.elapsedRealtime() - t0
        // Kamerayı her durumda bırak (zaman aşımında geç gelen onOpened da kapatılır).
        handler.post { runCatching { opened.get()?.close() } }
        if (!done) {
            result.compareAndSet(null, false to "zaman aşımı (${timeoutMs} ms)")
            // Geç açılırsa kapat
            handler.postDelayed({ runCatching { opened.get()?.close() } }, timeoutMs)
        }
        // Kapanmanın tamamlanması için kısa bekleme: bir sonraki kimlik "kamera meşgul" görmesin.
        runCatching { Thread.sleep(150) }
        val r = result.get() ?: (false to "yanıt yok")
        return OpenAttempt(id, r.first, r.second, ms)
    }

    companion object {
        fun deviceErrorText(error: Int): String = when (error) {
            CameraDevice.StateCallback.ERROR_CAMERA_IN_USE -> "başka uygulama kullanıyor"
            CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE -> "aynı anda açık kamera sınırı doldu"
            CameraDevice.StateCallback.ERROR_CAMERA_DISABLED -> "politika ile kapalı"
            CameraDevice.StateCallback.ERROR_CAMERA_DEVICE -> "kamera aygıt hatası"
            CameraDevice.StateCallback.ERROR_CAMERA_SERVICE -> "kamera servisi hatası"
            else -> "hata $error"
        }

        fun accessErrorText(e: CameraAccessException): String = when (e.reason) {
            CameraAccessException.CAMERA_DISABLED -> "politika ile kapalı"
            CameraAccessException.CAMERA_DISCONNECTED -> "bağlantı yok"
            CameraAccessException.CAMERA_ERROR -> "kamera hatası"
            CameraAccessException.CAMERA_IN_USE -> "başka uygulama kullanıyor"
            CameraAccessException.MAX_CAMERAS_IN_USE -> "aynı anda açık kamera sınırı doldu"
            else -> e.message ?: "erişim hatası"
        }

        fun isLimitError(e: CameraAccessException) =
            e.reason == CameraAccessException.MAX_CAMERAS_IN_USE || e.reason == CameraAccessException.CAMERA_IN_USE
    }
}
