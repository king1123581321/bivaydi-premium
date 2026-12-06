package com.bivaydi.premium.feature.navigation.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

/** Kareye özgü işleme seçenekleri. */
data class FrameOptions(
    /** Ufuk çizgisinin kare yüksekliğine oranı (ön kamera); mesafe/şerit için. */
    val horizonFraction: Float = 0.42f,
    /** Klasik şerit uydurması yapılsın mı (yalnız ileri bakan kamera). */
    val detectLanes: Boolean = true,
    /** Tek kamera mesafe TAHMİNİ hesaplansın mı (balık gözü/yan kameralarda anlamsız → false). */
    val estimateDistance: Boolean = true,
) {
    companion object {
        val DEFAULT = FrameOptions()
        /** 360°/yan kameralar: yalnız kutular. */
        val SURROUND = FrameOptions(detectLanes = false, estimateDistance = false)
    }
}

/**
 * Bitmap dışı kaynaklar (ör. ImageProxy/YUV) için: kaynak kendi karesini istenen boyuta ölçekleyip
 * ARGB_8888 piksel olarak [dst] (satır öncelikli, dstWidth×dstHeight) içine yazar. [LocalAiEngine.offer]
 * içinde eşzamanlı çağrılır; dönüşten sonra kaynak görüntüsünü kapatabilir.
 */
interface AiImage {
    val width: Int
    val height: Int
    fun readArgb(dst: IntArray, dstWidth: Int, dstHeight: Int): Boolean
}

/** Kaynağı belli sonuç (dışa açık akış öğesi). */
data class SourcedResult(val sourceId: String, val timestampNs: Long, val result: VisionResult)

/**
 * Çevrimdışı, cihaz üstü YZ motoru (süreç tekili). Mevcut [VehicleDetector] (EfficientDet-Lite0 int8) +
 * [LaneDetector] üzerine kalıcı/kendini onaran bir cephe:
 *
 * - **Tek, özel, düşük öncelikli iş parçacığı** (`bivaydi-ai`, nice 9): açma, ısınma, çıkarım ve kapatma hep orada
 *   (GPU temsilcisi iş parçacığına bağlıdır). Ana iş parçacığı yalnız küçük bir kare kopyalar.
 * - **Kaynak başına en-son-kare yuvası**: [offer] kareyi motorun 480×270 tamponuna kopyalar; eski kare düşer.
 *   Kaynaklar [wantsFrame] ile pahalı kare alımını atlayabilir. Birden çok kaynak (AR ön kamera, ileride 360°)
 *   adil sırayla işlenir.
 * - **Hızlandırıcı zinciri** NNAPI → GPU → CPU/XNNPACK (2 iş parçacığı): her biri ısınma çıkarımı + süre sınırı +
 *   çıktı tutarlılığıyla doğrulanır; çalışan seçim model sürümü + Build.FINGERPRINT anahtarıyla saklanır;
 *   yerel çökmeye karşı "deneniyor" işareti diske yazılır ([AcceleratorLedger]).
 * - **Isı/bellek**: [RateGovernor] (MODERATE 8, SEVERE 4, CRITICAL+ duraklat; ≤ 5 kare/sn tavan),
 *   bellek azlığında yorumlayıcı kapatılır, sonra yeniden açılır.
 * - **Bekçi**: çıkarım > 250 ms art arda ya da istisna → yeniden oluştur (geri çekilmeli, gerekirse bir alt
 *   hızlandırıcı); 4 sn'den uzun takılmada iş parçacığı terk edilip yenisi açılır; 5 ardışık hata → oturum
 *   boyunca devre dışı ("AI: devre dışı (hata)"), arayüz çalışmaya devam eder.
 * - **Yaşam döngüsü**: son kaynak [attach] tutamacını kapatınca yorumlayıcı, tamponlar, iş parçacığı ve
 *   dinleyiciler bırakılır; kaynak bağlıyken 10 sn kare gelmezse yorumlayıcı kapatılır (sonraki karede açılır).
 *
 * Sonuçlar YALNIZ görsel ipucudur; mesafeler tek kameradan TAHMİNDİR. Araca hiçbir komut gönderilmez.
 */
class LocalAiEngine private constructor(context: Context) {
    private val app = context.applicationContext
    private val store = ModelStore.get(app)
    val modelState: StateFlow<ModelState> get() = store.state

    private val governor = RateGovernor()
    private val watchdog = InferenceWatchdog()
    private val prefs = app.getSharedPreferences("bivaydi_ai_accel", Context.MODE_PRIVATE)
    private val kv = object : KeyValueStore {
        override fun getString(key: String): String? = prefs.getString(key, null)
        override fun putString(key: String, value: String?, durable: Boolean) {
            val e = prefs.edit()
            if (value == null) e.remove(key) else e.putString(key, value)
            if (durable) e.commit() else e.apply()
        }
    }
    @Volatile private var ledger: AcceleratorLedger? = null

    private val pool = PixelPool(FRAME_W * FRAME_H, maxPooled = 4)
    private val slots = LatestFrameSlots<PendingFrame> { pool.recycle(it) }
    private val signal = Channel<Unit>(Channel.CONFLATED)

    private val _status = MutableStateFlow(AiStatus())
    /** Motor durumu (çip metni için [AiStatusText.chip]). */
    val status: StateFlow<AiStatus> = _status.asStateFlow()

    private val _latest = MutableStateFlow<SourcedResult?>(null)
    /** Herhangi bir kaynaktan en son sonuç. */
    val latest: StateFlow<SourcedResult?> = _latest.asStateFlow()
    private val perSource = ConcurrentHashMap<String, MutableStateFlow<VisionResult>>()

    private val clients = ConcurrentHashMap<String, AtomicInteger>()
    private val lastAccepted = ConcurrentHashMap<String, Long>()
    private val monitors = AiSystemMonitors(app, ::onThermal, ::onTrim)

    private val lock = Any()
    @Volatile private var worker: Worker? = null
    private val generation = AtomicInteger(0)
    @Volatile private var backoffUntilMs = 0L
    @Volatile private var releaseRequested = false

    // Ana iş parçacığı dışından gelen boyut dönüşümü için (Bitmap boyutu farklıysa).
    private val scaleLock = Any()
    private var scaleBitmap: Bitmap? = null
    private var scaleCanvas: Canvas? = null
    private val scalePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val scaleDst = Rect(0, 0, FRAME_W, FRAME_H)

    init {
        // Bellek Temizleyici: AR görünmüyorken (kaynak yok) havuzlanmış kare tamponları bırakılabilir.
        com.bivaydi.premium.core.vehicle.memory.MemoryTrimRegistry.register(
            "ai-frame-buffers",
            bytes = { pool.pooled().toLong() * FRAME_W * FRAME_H * 4 + (synchronized(scaleLock) { scaleBitmap?.byteCount ?: 0 }).toLong() },
        ) { trimIdle() }
    }

    /**
     * Kaynak bağlı değilse (AR ekranı kapalı) havuzdaki kare tamponlarını ve ölçek bitmap'ini bırakır.
     * Yorumlayıcı zaten son kaynak ayrılınca kapanır; AR açıkken hiçbir şeye dokunmaz. Dönen: yaklaşık bayt.
     */
    fun trimIdle(): Long {
        if (clients.isNotEmpty()) return 0L
        var freed = pool.clear().toLong() * FRAME_W * FRAME_H * 4
        synchronized(scaleLock) {
            scaleBitmap?.let { freed += it.byteCount; it.recycle() }
            scaleBitmap = null
            scaleCanvas = null
        }
        return freed
    }

    // ------------------------------------------------------------------ dış API

    /** Model yoksa arka planda indirir / haftalık güncellemeyi denetler (engellemez). */
    fun prepare() = store.ensure()

    /**
     * [sourceId] kaynağından kare göndermeye başla. Dönen tutamaç kapatılınca kaynak ayrılır; son kaynak
     * ayrılınca yorumlayıcı ve iş parçacığı serbest bırakılır.
     */
    fun attach(sourceId: String): AutoCloseable {
        clients.getOrPut(sourceId) { AtomicInteger(0) }.incrementAndGet()
        store.ensure()
        synchronized(lock) { if (worker == null) startWorkerLocked() }
        monitors.start()
        return object : AutoCloseable {
            private var closed = false
            override fun close() {
                if (closed) return
                closed = true
                detach(sourceId)
            }
        }
    }

    /** Bu kaynak şimdi kare göndermeli mi (pahalı kare alımını atlamak için). */
    fun wantsFrame(sourceId: String, nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        if (watchdog.disabled || worker == null) return false
        if (nowMs < backoffUntilMs) return false
        if (store.state.value !is ModelState.Ready) {
            // İndirme sürerken kare alma; başarısız indirme ModelStore'un kendi aralığıyla (60 sn) yeniden denenir.
            store.ensure()
            return false
        }
        val d = governor.decide(nowMs)
        if (d.paused) return false
        val last = lastAccepted[sourceId] ?: 0L
        return nowMs - last >= d.periodMs * 8 / 10
    }

    /** Kaynaklar için önerilen bekleme (ms): çalışırken kare aralığı, duraklatılmışken 500 ms. */
    fun suggestedDelayMs(nowMs: Long = SystemClock.elapsedRealtime()): Long {
        val d = governor.decide(nowMs)
        return if (d.paused || watchdog.disabled) 500L else d.periodMs.coerceIn(66L, 1000L)
    }

    /** Bitmap kare (her boyut). Motor pikselleri kopyalar; çağıran bitmap'i hemen yeniden kullanabilir. */
    fun offer(frame: Bitmap, timestampNs: Long, sourceId: String, options: FrameOptions = FrameOptions.DEFAULT): Boolean {
        if (frame.isRecycled || frame.width <= 0 || frame.height <= 0) return false
        return offerInternal(timestampNs, sourceId, options) { px ->
            if (frame.width == FRAME_W && frame.height == FRAME_H && frame.config == Bitmap.Config.ARGB_8888) {
                frame.getPixels(px, 0, FRAME_W, 0, 0, FRAME_W, FRAME_H)
            } else synchronized(scaleLock) {
                val b = scaleBitmap ?: Bitmap.createBitmap(FRAME_W, FRAME_H, Bitmap.Config.ARGB_8888).also {
                    scaleBitmap = it
                    scaleCanvas = Canvas(it)
                }
                scaleCanvas!!.drawBitmap(frame, null, scaleDst, scalePaint)
                b.getPixels(px, 0, FRAME_W, 0, 0, FRAME_W, FRAME_H)
            }
            true
        }
    }

    /** Bitmap dışı kare (ImageProxy benzeri); bkz. [AiImage]. */
    fun offer(image: AiImage, timestampNs: Long, sourceId: String, options: FrameOptions = FrameOptions.DEFAULT): Boolean =
        offerInternal(timestampNs, sourceId, options) { px -> image.readArgb(px, FRAME_W, FRAME_H) }

    /** Kaynağa özgü sonuç akışı (şerit, araç kutuları, ≈ mesafe). Kaynak ayrılınca [VisionResult.EMPTY]. */
    fun resultFor(sourceId: String): StateFlow<VisionResult> = flowFor(sourceId).asStateFlow()

    // ------------------------------------------------------------------ iç

    private fun flowFor(id: String) = perSource.getOrPut(id) { MutableStateFlow(VisionResult.EMPTY) }

    private inline fun offerInternal(ts: Long, sourceId: String, options: FrameOptions, fill: (IntArray) -> Boolean): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (!wantsFrame(sourceId, now)) return false
        val buf = pool.obtain()
        val ok = try { fill(buf.pixels) } catch (t: Throwable) { Log.w(TAG, "Kare kopyalanamadı", t); false }
        if (!ok) { pool.recycle(buf); return false }
        buf.timestampNs = ts
        buf.options = options
        lastAccepted[sourceId] = now
        slots.put(sourceId, buf)
        signal.trySend(Unit)
        return true
    }

    private fun detach(sourceId: String) {
        val left = clients[sourceId]?.decrementAndGet() ?: 0
        if (left <= 0) {
            clients.remove(sourceId)
            slots.clear(sourceId)
            lastAccepted.remove(sourceId)
            perSource[sourceId]?.value = VisionResult.EMPTY
            if (_latest.value?.sourceId == sourceId) _latest.value = null
        }
        if (clients.isEmpty()) {
            monitors.stop()
            synchronized(lock) {
                val w = worker ?: return
                worker = null
                w.shutdown()
            }
            setStatus(AiPhase.IDLE, null)
        }
    }

    private fun onThermal(level: ThermalLevel) {
        governor.onThermal(level)
        refreshPauseStatus()
        signal.trySend(Unit)
    }

    private fun onTrim(a: TrimAction) {
        when (a) {
            TrimAction.NONE -> return
            TrimAction.RELEASE -> releaseRequested = true
            TrimAction.PAUSE_AND_RELEASE -> { governor.onLowMemory(SystemClock.elapsedRealtime()); releaseRequested = true }
        }
        Log.i(TAG, "Bellek uyarısı: $a")
        slots.clear()
        refreshPauseStatus()
        signal.trySend(Unit)
    }

    private fun refreshPauseStatus() {
        val d = governor.decide(SystemClock.elapsedRealtime())
        val s = _status.value
        val phase = when {
            watchdog.disabled -> AiPhase.DISABLED
            d.memoryPaused -> AiPhase.PAUSED_MEMORY
            d.paused -> AiPhase.PAUSED_THERMAL
            s.phase == AiPhase.PAUSED_MEMORY || s.phase == AiPhase.PAUSED_THERMAL -> AiPhase.STARTING
            else -> s.phase
        }
        _status.value = s.copy(phase = phase, fpsCap = d.fps, thermal = d.thermal, thermalLimited = d.thermalLimited)
    }

    private fun setStatus(phase: AiPhase, accel: Accelerator?, ms: Long = _status.value.lastInferenceMs) {
        val d = governor.decide(SystemClock.elapsedRealtime())
        _status.value = AiStatus(
            phase = phase, accelerator = accel, fpsCap = d.fps, thermal = d.thermal,
            thermalLimited = d.thermalLimited, lastInferenceMs = ms, consecutiveFailures = watchdog.consecutiveFailures,
        )
    }

    private fun startWorkerLocked() {
        val w = Worker(generation.incrementAndGet())
        worker = w
        w.start()
    }

    private fun ledger(): AcceleratorLedger = ledger ?: AcceleratorLedger(
        kv, "${store.modelVersion()}|${Build.FINGERPRINT}|tflite-$TFLITE_VERSION",
    ).also { l ->
        l.recoverFromCrash()?.let { Log.w(TAG, "Önceki denemede yerel çökme: $it kötü işaretlendi") }
        ledger = l
    }

    /** Takılma: iş parçacığını terk et (yerel çağrı kesilemez), hızlandırıcıyı düşür, yeni işçi aç. */
    private fun onHang(w: Worker, accel: Accelerator?, probing: Boolean) {
        synchronized(lock) {
            if (worker !== w) return
            Log.e(TAG, "Çıkarım takıldı (${accel?.label}); iş parçacığı terk ediliyor")
            w.abandon()
            worker = null
            ledger?.let { l -> if (accel != null) { if (probing) l.endProbe(accel, ok = false) else l.markBad(accel) } }
            when (val v = watchdog.onError("takılma")) {
                is InferenceWatchdog.Verdict.Recreate -> backoffUntilMs = SystemClock.elapsedRealtime() + v.backoffMs
                else -> Unit
            }
            if (clients.isNotEmpty() && !watchdog.disabled) startWorkerLocked()
        }
        setStatus(if (watchdog.disabled) AiPhase.DISABLED else AiPhase.RECOVERING, null)
    }

    /** Bir nesil işçi: kendi iş parçacığı, yorumlayıcısı ve tamponları. Takılınca bütünüyle terk edilir. */
    private inner class Worker(val gen: Int) {
        private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
            Thread({
                // nice 9: düşük öncelik ama Android'in arka plan cgroup'una (≥10) düşmez.
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE) }
                r.run()
            }, "bivaydi-ai-$gen").apply { isDaemon = true }
        }
        private val dispatcher: ExecutorCoroutineDispatcher = executor.asCoroutineDispatcher()
        private val scope = CoroutineScope(SupervisorJob() + dispatcher)
        private var watchJob: Job? = null

        @Volatile var abandoned = false
            private set
        @Volatile private var busySinceMs = 0L
        @Volatile private var busyAccel: Accelerator? = null
        @Volatile private var busyProbing = false

        // Yalnız işçi iş parçacığında erişilir:
        private var detector: VehicleDetector? = null
        private var work: Bitmap? = null
        private val lum = IntArray(FRAME_W * FRAME_H)
        private val lanes = HashMap<String, Pair<LaneDetector, LaneSmoother>>()
        private var lastStartMs = 0L

        fun start() {
            scope.launch { loop() }
            watchJob = CoroutineScope(Dispatchers.Default + SupervisorJob()).launch {
                while (isActive && !abandoned) {
                    delay(1_000)
                    val since = busySinceMs
                    val limit = if (busyProbing) PROBE_HANG_MS else HANG_MS
                    if (since > 0 && SystemClock.elapsedRealtime() - since > limit) {
                        onHang(this@Worker, busyAccel, busyProbing)
                        break
                    }
                }
            }
        }

        /** Düzenli kapanış: yorumlayıcı işçi iş parçacığında kapatılır, sonra iş parçacığı biter. */
        fun shutdown() {
            watchJob?.cancel()
            scope.launch {
                releaseResources()
                scope.cancel()
            }.invokeOnCompletion { runCatching { dispatcher.close() } }
        }

        /** Takılma: iş parçacığı yerel çağrıda; kaynakları DOKUNMADAN bırak (dönerse kendisi kapatır). */
        fun abandon() {
            abandoned = true
            watchJob?.cancel()
            scope.cancel()
            executor.shutdown()
        }

        private suspend fun loop() {
            try {
                while (coroutineContext.isActive && !abandoned) {
                    val got = withTimeoutOrNull(IDLE_RELEASE_MS) { signal.receive() }
                    if (got == null) {
                        if (detector != null) { Log.i(TAG, "10 sn kare yok: yorumlayıcı kapatılıyor"); releaseResources() }
                        val now = SystemClock.elapsedRealtime()
                        val d = governor.decide(now)
                        when {
                            watchdog.disabled -> Unit
                            d.paused -> setStatus(if (d.memoryPaused) AiPhase.PAUSED_MEMORY else AiPhase.PAUSED_THERMAL, null)
                            now < backoffUntilMs -> setStatus(AiPhase.RECOVERING, null)
                            else -> setStatus(AiPhase.IDLE, null)
                        }
                        continue
                    }
                    drain()
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Log.e(TAG, "İşçi döngüsü beklenmedik hata", t)
            } finally {
                if (abandoned) releaseResourcesIfReturned()
            }
        }

        private suspend fun drain() {
            while (coroutineContext.isActive && !abandoned) {
                if (releaseRequested) { releaseRequested = false; releaseResources() }
                val now = SystemClock.elapsedRealtime()
                if (watchdog.disabled) { slots.clear(); releaseResources(); setStatus(AiPhase.DISABLED, null); return }
                val d = governor.decide(now)
                if (d.paused) {
                    slots.clear()
                    if (d.releaseInterpreter) releaseResources()
                    setStatus(if (d.memoryPaused) AiPhase.PAUSED_MEMORY else AiPhase.PAUSED_THERMAL, detector?.accelerator)
                    return
                }
                if (now < backoffUntilMs) { slots.clear(); return }
                if (!slots.hasPending()) return
                // Kare hızı tavanı: beklerken yeni gelen kare eskisinin yerini alır (en tazesi işlenir).
                val wait = lastStartMs + d.periodMs - now
                if (wait > 0) delay(wait)
                val (src, frame) = slots.take() ?: return
                try {
                    process(src, frame)
                } finally {
                    pool.recycle(frame)
                }
            }
        }

        private fun process(src: String, frame: PendingFrame) {
            val model = store.state.value
            if (model !is ModelState.Ready) {
                store.ensure()
                setStatus(AiPhase.WAITING_MODEL, null)
                return
            }
            val det = detector ?: open(model.file) ?: return
            val bmp = work ?: Bitmap.createBitmap(FRAME_W, FRAME_H, Bitmap.Config.ARGB_8888).also { work = it }
            val opts = frame.options
            lastStartMs = SystemClock.elapsedRealtime()
            busyAccel = det.accelerator
            busyProbing = false
            busySinceMs = lastStartMs
            val raw: List<Detection>? = try {
                bmp.setPixels(frame.pixels, 0, FRAME_W, 0, 0, FRAME_W, FRAME_H)
                det.detect(bmp, opts.horizonFraction)
            } catch (t: Throwable) {
                if (!abandoned) Log.w(TAG, "Çıkarım hatası (${det.accelerator.label})", t)
                null
            } finally {
                busySinceMs = 0L
            }
            val inferMs = SystemClock.elapsedRealtime() - lastStartMs
            if (abandoned) return
            if (raw == null) {
                handle(watchdog.onError("istisna"))
                return
            }
            val dets = if (opts.estimateDistance) raw else raw.map { it.copy(distanceM = null, aheadInLane = false) }

            var lane = LaneDetection.NONE
            if (opts.detectLanes) {
                val px = frame.pixels
                for (i in px.indices) {
                    val p = px[i]
                    lum[i] = (((p shr 16) and 0xFF) * 77 + ((p shr 8) and 0xFF) * 150 + (p and 0xFF) * 29) shr 8
                }
                val (ld, sm) = lanes.getOrPut(src) { LaneDetector() to LaneSmoother() }
                lane = runCatching { sm.update(ld.detect(lum, FRAME_W, FRAME_H, opts.horizonFraction)) }.getOrDefault(LaneDetection.NONE)
            }
            val res = VisionResult(
                detections = dets,
                laneLeft = lane.left?.polyline().orEmpty(),
                laneRight = lane.right?.polyline().orEmpty(),
                laneConfidence = lane.confidence,
                inferenceMs = inferMs,
                leftFit = lane.left,
                rightFit = lane.right,
                running = true,
            )
            // Kaynak bu arada ayrıldıysa yayınlama (ekranda eski kutular kalmasın).
            if (clients.containsKey(src)) {
                flowFor(src).value = res
                _latest.value = SourcedResult(src, frame.timestampNs, res)
            }
            val v = watchdog.onInference(inferMs)
            if (v is InferenceWatchdog.Verdict.Ok || v is InferenceWatchdog.Verdict.Slow) {
                setStatus(AiPhase.RUNNING, det.accelerator, inferMs)
            } else {
                handle(v)
            }
        }

        private fun handle(v: InferenceWatchdog.Verdict) {
            val accel = detector?.accelerator
            when (v) {
                InferenceWatchdog.Verdict.Ok, InferenceWatchdog.Verdict.Slow -> Unit
                is InferenceWatchdog.Verdict.Recreate -> {
                    Log.w(TAG, "Yorumlayıcı yeniden oluşturulacak: ${v.reason} (hata ${v.failures}, ${v.backoffMs} ms)")
                    releaseResources()
                    if (accel != null && accel != Accelerator.CPU) {
                        val next = ledger().demote(accel)
                        Log.w(TAG, "Hızlandırıcı düşürüldü: ${accel.label} → ${next.label}")
                    }
                    backoffUntilMs = SystemClock.elapsedRealtime() + v.backoffMs
                    setStatus(AiPhase.RECOVERING, null)
                }
                InferenceWatchdog.Verdict.Disable -> {
                    Log.e(TAG, "Art arda hata: YZ katmanı bu oturumda devre dışı")
                    releaseResources()
                    slots.clear()
                    clearResults()
                    setStatus(AiPhase.DISABLED, null)
                }
            }
        }

        /** Zinciri dener: aç → ısınma (süre + tutarlılık) → seçimi kaydet. Hiçbiri olmazsa null. */
        private fun open(file: File): VehicleDetector? {
            val l = ledger()
            if (l.disabledForConfig) {
                Log.e(TAG, "CPU yolu daha önce çöktü: YZ bu yapılandırmada kapalı")
                handle(InferenceWatchdog.Verdict.Disable)
                return null
            }
            setStatus(AiPhase.STARTING, null)
            for (accel in l.candidates()) {
                if (abandoned) return null
                l.beginProbe(accel)
                busyAccel = accel
                busyProbing = true
                busySinceMs = SystemClock.elapsedRealtime()
                var det: VehicleDetector? = null
                val ok = try {
                    det = VehicleDetector.open(file, accel)
                    val t0 = SystemClock.elapsedRealtime()
                    val sane1 = det.warmUp()
                    val first = SystemClock.elapsedRealtime() - t0
                    // İkinci (sıcak) koşu: hızlandırıcılarda derleme sonrası gerçek süre.
                    val t1 = SystemClock.elapsedRealtime()
                    val sane2 = if (accel == Accelerator.CPU) true else det.warmUp()
                    val second = SystemClock.elapsedRealtime() - t1
                    Log.i(TAG, "Isınma ${accel.label}: ilk $first ms, sıcak $second ms, tutarlı=${sane1 && sane2}")
                    sane1 && sane2 && first <= WARMUP_TIMEOUT_MS && second <= WARMUP_HOT_MAX_MS
                } catch (t: Throwable) {
                    Log.w(TAG, "${accel.label} açılamadı", t)
                    false
                } finally {
                    busySinceMs = 0L
                    busyProbing = false
                }
                if (abandoned) { runCatching { det?.close() }; return null }
                l.endProbe(accel, ok)
                if (ok && det != null) {
                    detector = det
                    return det
                }
                runCatching { det?.close() }
            }
            handle(watchdog.onError("hiçbir hızlandırıcı açılamadı"))
            return null
        }

        private fun releaseResources() {
            detector?.let { runCatching { it.close() } }
            detector = null
            work?.recycle()
            work = null
            lanes.clear()
        }

        /** Terk edilmiş iş parçacığı yerel çağrıdan döndüyse kendi kaynaklarını kapatır. */
        private fun releaseResourcesIfReturned() = runCatching { releaseResources() }
    }

    private fun clearResults() {
        perSource.values.forEach { it.value = VisionResult.EMPTY }
        _latest.value = null
    }

    /** Havuzlanmış piksel tamponu. */
    internal class PendingFrame(size: Int) {
        val pixels = IntArray(size)
        var timestampNs = 0L
        var options: FrameOptions = FrameOptions.DEFAULT
    }

    private class PixelPool(private val size: Int, private val maxPooled: Int) {
        private val free = ArrayDeque<PendingFrame>()
        @Synchronized fun obtain(): PendingFrame = free.removeLastOrNull() ?: PendingFrame(size)
        @Synchronized fun recycle(f: PendingFrame) { if (free.size < maxPooled) free.addLast(f) }
        @Synchronized fun pooled(): Int = free.size
        @Synchronized fun clear(): Int { val n = free.size; free.clear(); return n }
    }

    companion object {
        private const val TAG = "BivaydiAI"
        const val FRAME_W = 480
        const val FRAME_H = 270
        const val TFLITE_VERSION = "2.16.1"
        /** Bu süre kare gelmezse yorumlayıcı kapatılır. */
        private const val IDLE_RELEASE_MS = 10_000L
        /** Çalışırken tek çıkarımın takılma sınırı. */
        private const val HANG_MS = 4_000L
        /** Açma + ısınma (GPU gölgelendirici derlemesi dahil) takılma sınırı. */
        private const val PROBE_HANG_MS = 8_000L
        private const val WARMUP_TIMEOUT_MS = 3_000L
        private const val WARMUP_HOT_MAX_MS = 400L

        /** AR ön kamera kaynak kimliği. */
        const val SOURCE_AR_FRONT = "ar-front"

        @Volatile private var instance: LocalAiEngine? = null

        /** Motor oluşturulmuşsa onu döndürür; oluşturmaz (tanılama/durum raporu için). */
        fun peek(): LocalAiEngine? = instance

        fun get(context: Context): LocalAiEngine =
            instance ?: synchronized(this) { instance ?: LocalAiEngine(context).also { instance = it } }
    }
}
