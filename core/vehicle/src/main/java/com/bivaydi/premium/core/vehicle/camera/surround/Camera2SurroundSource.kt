package com.bivaydi.premium.core.vehicle.camera.surround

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
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executor

/**
 * Camera2 ile dört konumun canlı akışı. Tüm Camera2 çağrıları kendi [HandlerThread]'inde koşar (UI bloklanmaz).
 *
 * - Aynı mantıksal kameraya atanmış konumlar TEK aygıt + TEK oturumda açılır; fiziksel alt kamera atanmışsa
 *   OutputConfiguration.setPhysicalCameraId ile akıtılır.
 * - Aygıtlar sırayla açılır; "sınır doldu / meşgul" hatasında kalanlar denenmez ([OpenPlanner]).
 * - Hata asla istisna olarak dışarı sızmaz: ilgili konum [FeedHealth.FAILED] olur.
 * Yalnız ÖNİZLEME: kayıt yok, araca komut yok.
 */
class Camera2SurroundSource(
    context: Context,
    private val assignment: Map<SurroundPosition, CameraRef>,
    private val concurrentSets: List<Set<String>> = emptyList(),
    private val maxOpen: Int = 4,
) : SurroundCameraSource {
    private val app = context.applicationContext
    private val manager: CameraManager? = runCatching { app.getSystemService(CameraManager::class.java) }.getOrNull()
    private val thread = HandlerThread("surround-cam2").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }

    override val kind = SurroundSourceKind.CAMERA2

    private val _feeds = MutableStateFlow(initialFeeds())
    override val feeds: StateFlow<Map<SurroundPosition, FeedStatus>> = _feeds.asStateFlow()

    override val timestampsComparable: Boolean = runCatching {
        val m = manager ?: return@runCatching false
        assignment.values.map { it.physicalId ?: it.cameraId }.distinct().all { id ->
            m.getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) ==
                CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
        }
    }.getOrDefault(false)

    private class Opened(val device: CameraDevice, var session: CameraCaptureSession? = null, val surfaces: MutableList<Surface> = mutableListOf())

    // Yalnız handler iş parçacığında erişilir.
    private val opened = mutableListOf<Opened>()
    private var generation = 0
    @Volatile private var released = false

    private fun initialFeeds() = SurroundPosition.entries.associateWith {
        if (assignment[it] == null) FeedStatus(FeedHealth.NOT_ASSIGNED, "Atanmadı") else FeedStatus(FeedHealth.OPENING, "Bekliyor")
    }

    private fun setFeed(p: SurroundPosition, s: FeedStatus) {
        _feeds.value = _feeds.value.toMutableMap().also { it[p] = s }
    }

    override fun start(targets: Map<SurroundPosition, SurfaceTexture>) {
        if (released) return
        handler.post {
            closeAll()
            val gen = ++generation
            _feeds.value = initialFeeds()
            if (ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                assignment.keys.forEach { setFeed(it, FeedStatus(FeedHealth.FAILED, "Kamera izni yok")) }
                return@post
            }
            val m = manager ?: run {
                assignment.keys.forEach { setFeed(it, FeedStatus(FeedHealth.FAILED, "CameraManager yok")) }
                return@post
            }
            // Mantıksal kimliğe göre grupla; öncelik sırası arka, ön, sol, sağ.
            val groups = LinkedHashMap<String, MutableList<SurroundPosition>>()
            SurroundPosition.OPEN_PRIORITY.forEach { p ->
                val ref = assignment[p] ?: return@forEach
                if (targets[p] == null) return@forEach
                groups.getOrPut(ref.cameraId) { mutableListOf() } += p
            }
            val plan = OpenPlanner.plan(groups.keys.toList(), concurrentSets, maxOpen)
            plan.skipped.forEach { id -> groups[id]?.forEach { setFeed(it, FeedStatus(FeedHealth.FAILED, "Aynı anda açılabilecek kamera sınırı")) } }
            openNext(m, plan.ids, 0, groups, targets, gen)
        }
    }

    @SuppressLint("MissingPermission")
    private fun openNext(
        m: CameraManager, ids: List<String>, index: Int,
        groups: Map<String, List<SurroundPosition>>, targets: Map<SurroundPosition, SurfaceTexture>, gen: Int,
    ) {
        if (gen != generation || released || index >= ids.size) return
        val id = ids[index]
        val positions = groups[id].orEmpty()
        positions.forEach { setFeed(it, FeedStatus(FeedHealth.OPENING, "Açılıyor #$id")) }
        val stopRest = {
            for (j in index + 1 until ids.size) groups[ids[j]]?.forEach {
                setFeed(it, FeedStatus(FeedHealth.FAILED, "Denenmedi: kamera sınırı doldu"))
            }
        }
        try {
            m.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (gen != generation || released) { runCatching { camera.close() }; return }
                    val o = Opened(camera).also { opened += it }
                    startSession(m, o, positions, targets, gen) { openNext(m, ids, index + 1, groups, targets, gen) }
                }
                override fun onDisconnected(camera: CameraDevice) {
                    runCatching { camera.close() }
                    opened.removeAll { it.device === camera }
                    if (gen == generation) positions.forEach {
                        setFeed(it, FeedStatus(FeedHealth.FAILED, "Bağlantı koptu (sistem kamera yöneticisi almış olabilir)"))
                    }
                }
                override fun onError(camera: CameraDevice, error: Int) {
                    runCatching { camera.close() }
                    val wasOpened = opened.removeAll { it.device === camera }
                    if (gen != generation) return
                    positions.forEach { setFeed(it, FeedStatus(FeedHealth.FAILED, SurroundProber.deviceErrorText(error))) }
                    val limit = error == CameraDevice.StateCallback.ERROR_CAMERA_IN_USE ||
                        error == CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE
                    if (!wasOpened) { if (limit) stopRest() else openNext(m, ids, index + 1, groups, targets, gen) }
                }
            }, handler)
        } catch (e: CameraAccessException) {
            positions.forEach { setFeed(it, FeedStatus(FeedHealth.FAILED, SurroundProber.accessErrorText(e))) }
            if (SurroundProber.isLimitError(e)) stopRest() else openNext(m, ids, index + 1, groups, targets, gen)
        } catch (e: SecurityException) {
            positions.forEach { setFeed(it, FeedStatus(FeedHealth.FAILED, "Erişim reddedildi (SYSTEM_CAMERA olabilir)")) }
            openNext(m, ids, index + 1, groups, targets, gen)
        } catch (e: Exception) {
            positions.forEach { setFeed(it, FeedStatus(FeedHealth.FAILED, e.javaClass.simpleName + ": " + (e.message ?: ""))) }
            openNext(m, ids, index + 1, groups, targets, gen)
        }
    }

    private fun startSession(
        m: CameraManager, o: Opened, positions: List<SurroundPosition>,
        targets: Map<SurroundPosition, SurfaceTexture>, gen: Int, then: () -> Unit,
    ) {
        try {
            val outputs = mutableListOf<OutputConfiguration>()
            val sizes = mutableMapOf<SurroundPosition, Size>()
            for (p in positions) {
                val ref = assignment[p] ?: continue
                val st = targets[p] ?: continue
                val charId = ref.physicalId ?: ref.cameraId
                val size = runCatching { chooseSize(m, charId) }.getOrNull()
                    ?: runCatching { chooseSize(m, ref.cameraId) }.getOrNull() ?: Size(1280, 720)
                st.setDefaultBufferSize(size.width, size.height)
                val s = Surface(st)
                o.surfaces += s
                sizes[p] = size
                outputs += OutputConfiguration(s).apply {
                    if (!ref.physicalId.isNullOrBlank() && ref.physicalId != ref.cameraId) setPhysicalCameraId(ref.physicalId)
                }
            }
            if (outputs.isEmpty()) { then(); return }
            val cfg = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, executor,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(cs: CameraCaptureSession) {
                        if (gen != generation || released) { runCatching { cs.close() }; return }
                        o.session = cs
                        try {
                            val req = o.device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                            o.surfaces.forEach { req.addTarget(it) }
                            cs.setRepeatingRequest(req.build(), null, handler)
                            sizes.forEach { (p, s) -> setFeed(p, FeedStatus(FeedHealth.STREAMING, "#${assignment[p]?.label?.removePrefix("#")}", s.width, s.height)) }
                        } catch (e: Exception) {
                            positions.forEach { setFeed(it, FeedStatus(FeedHealth.FAILED, "Önizleme başlatılamadı: ${e.message}")) }
                        }
                        then()
                    }
                    override fun onConfigureFailed(cs: CameraCaptureSession) {
                        if (gen == generation) positions.forEach {
                            setFeed(it, FeedStatus(FeedHealth.FAILED, "Oturum yapılandırılamadı (fiziksel akış desteklenmiyor olabilir)"))
                        }
                        then()
                    }
                })
            o.device.createCaptureSession(cfg)
        } catch (e: Exception) {
            positions.forEach { setFeed(it, FeedStatus(FeedHealth.FAILED, "Oturum hatası: ${e.message}")) }
            then()
        }
    }

    /** 4 kamera aynı anda: kamera başına ≤ 1280×800 (bant genişliği ve GPU belleği için). */
    private fun chooseSize(m: CameraManager, id: String): Size {
        val map = m.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: error("map yok")
        val sizes = map.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
        return sizes.filter { it.width <= 1280 && it.height <= 800 }.maxByOrNull { it.width * it.height }
            ?: sizes.minByOrNull { it.width * it.height } ?: error("boyut yok")
    }

    private fun closeAll() {
        opened.forEach { o ->
            runCatching { o.session?.stopRepeating() }
            runCatching { o.session?.close() }
            runCatching { o.device.close() }
            o.surfaces.forEach { runCatching { it.release() } }
        }
        opened.clear()
    }

    override fun stop() {
        handler.post {
            generation++
            closeAll()
            _feeds.value = initialFeeds()
        }
    }

    override fun release() {
        if (released) return
        released = true
        handler.post {
            generation++
            closeAll()
            thread.quitSafely()
        }
    }
}
