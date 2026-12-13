package com.bivaydi.premium.carlink

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.util.Log
import android.view.Display
import android.view.Window
import com.bivaydi.premium.AppContainer
import com.bivaydi.premium.BuildConfig
import com.bivaydi.premium.MainActivity
import com.bivaydi.premium.TabRequests
import com.bivaydi.premium.core.ui.ThemeConfigLoader
import com.bivaydi.premium.core.vehicle.camera.surround.SurroundProbe
import com.bivaydi.premium.core.vehicle.camera.surround.SurroundProber
import com.bivaydi.premium.feature.launcher.ClusterDesign
import com.bivaydi.premium.feature.launcher.LauncherStyle
import com.bivaydi.premium.surround.SurroundViewActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.security.SecureRandom

/**
 * Uzaktan Tanılama Bağlantısı (CarLink). Varsayılan KAPALI; sahibi Araç → Bağlantı ve tanılama'dan açar.
 *
 * - Derlemede yapılandırma yoksa sahibi "bağlantı kodu"nu (`URL|ANAHTAR`, [CarLinkCode]) uygulama içinden girer; ayrı
 *   SharedPreferences'te saklanır, yalnız son 4 karakter gösterilir. Derlemedeki (BuildConfig) yapılandırma önceliklidir.
 * - Taşıma ([CarLinkTransport]): varsayılan sahibinin Google Apps Script web uygulaması ([BuildConfig.CARLINK_URL] +
 *   paylaşılan anahtar [BuildConfig.CARLINK_KEY]; dosyalar Drive'daki "bivaydi car-link" klasörüne). İkinci seçenek:
 *   CARLINK_URL boşsa ve CARLINK_TOKEN varsa GitHub Contents API. Araç yalnız dışarı HTTPS isteği yapar; gelen port YOK.
 * - Açıkken: 30 sn'de bir `status.json`, 20 sn'de bir `commands.json` yoklaması (ETag), komut sonuçları `acks.json`.
 * - 3 saat sonra ya da Vale modunda kendiliğinden kapanır; kapanınca bekleyen kuyruk silinir, hiçbir şey gönderilmez.
 * - Açıkken ekranda kalıcı "Uzaktan bağlantı açık" çipi görünür ve her yüklemede kısa süre parlar.
 * - Komutlar beyaz listededir ([CommandParser]); araca yazma, APK kurma, başka uygulama verisi YOKTUR.
 *   Araç hareket hâlindeyken (>5 km/s) ekran değiştiren komutlar (open_screen, ui_override) reddedilir.
 */
class CarLinkManager(private val app: Application, private val c: AppContainer) {

    data class UiState(
        val enabled: Boolean = false,
        val enabledAtMs: Long = 0L,
        val lastUploadMs: Long = 0L,
        val lastPollMs: Long = 0L,
        val uploads: Int = 0,
        val queueCount: Int = 0,
        val queueBytes: Long = 0L,
        val waitingUntilMs: Long = 0L,
        val lastError: String? = null,
        val lastStopReason: String? = null,
        /** Her yüklemede artar: çip kısa süre parlar. */
        val pulse: Int = 0,
        val uiOverrideActive: Boolean = false,
        /** Taşıyıcı yapılandırılmış mı (uygulama içi kod girilince değişebilir). */
        val available: Boolean = false,
        /** Uygulama içi kod kayıtlıysa yalnız anahtarın son 4 karakteri ("…a1b2"); yoksa null. */
        val codeMasked: String? = null,
    )

    /** Uygulama içinden girilen bağlantı kodu (ayrı dosya; şifresiz). Yalnız derlemede yerleşik yapılandırma yoksa kullanılır. */
    private val codePrefs = app.getSharedPreferences(CODE_PREFS, Context.MODE_PRIVATE)
    /** Derlemeye gömülü taşıyıcı (BuildConfig; her zaman öncelikli). */
    private val builtInTransport: CarLinkTransport? = createTransport()
    /** Derlemede yerleşik bağlantı var mı (varsa uygulama içi kod kullanılmaz). */
    val builtIn: Boolean = builtInTransport != null
    @Volatile private var transport: CarLinkTransport? = builtInTransport ?: transportFromCode()
    /** Taşıyıcı yapılandırılmış mı (yerleşik ya da uygulama içi kod). Yoksa bölüm "bağlantı kodu" ister. */
    val available: Boolean get() = transport != null
    /** Ayarlarda gösterilen hedef (gizli değer içermez). */
    val targetLabel: String get() = transport?.label ?: ""

    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val deviceId: String = prefs.getString(KEY_DEVICE, null)?.takeIf { CarLinkPaths.isValidDeviceId(it) } ?: newDeviceId().also {
        prefs.edit().putString(KEY_DEVICE, it).apply()
    }

    private val _state = MutableStateFlow(UiState(uiOverrideActive = hasUiOverride(), available = transport != null, codeMasked = storedCodeMask()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** Görünüm (ui_override) değişince artar; MainActivity temayı yeniden yükler. */
    private val _themeVersion = MutableStateFlow(0)
    val themeVersion: StateFlow<Int> = _themeVersion.asStateFlow()

    private val queue = CarLinkUploadQueue(File(app.filesDir, "carlink/queue"))
    private val status = CarLinkStatusCollector(app, c)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val commandLock = Mutex()
    private val captureOwner = Any()
    @Volatile private var session: Job? = null
    @Volatile private var blockedUntilMs = 0L
    @Volatile private var surroundProbe: SurroundProbe? = null
    private var acks: List<CarLinkAck> = emptyList()

    // ---- Etkinlik izleme (yalnız bu uygulamanın pencereleri) ----
    @Volatile private var resumed: WeakReference<Activity>? = null
    /** MainActivity verir: göstergedeki Presentation penceresi. */
    @Volatile var clusterWindowProvider: (() -> Window?)? = null

    fun start() {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) {
                // Ana ekran görüntüsü için yalnız varsayılan ekrandaki etkinlik (gösterge etkinliği ayrı tutulur).
                if (displayIdOf(a) == Display.DEFAULT_DISPLAY) resumed = WeakReference(a)
            }
            override fun onActivityPaused(a: Activity) { if (resumed?.get() === a) resumed = null }
            override fun onActivityDestroyed(a: Activity) { if (resumed?.get() === a) resumed = null }
            override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
            override fun onActivityStarted(a: Activity) = Unit
            override fun onActivityStopped(a: Activity) = Unit
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
        })
        c.scope.launch { c.modes.valet.collect { valet -> if (valet && _state.value.enabled) disable("Vale modu açıldı") } }
        if (!available) { queue.clear(); return }
        // Önceki oturum (süreç yeniden başladıysa): süre dolmadıysa sürer, dolduysa kapalı kalır.
        val on = prefs.getBoolean(KEY_ENABLED, false)
        val at = prefs.getLong(KEY_ENABLED_AT, 0L)
        if (on && !CarLinkSessionPolicy.shouldStop(at, System.currentTimeMillis(), c.modes.valet.value)) {
            _state.update { it.copy(enabled = true, enabledAtMs = at) }
            startSession()
        } else {
            if (on) disable("Süre doldu (3 saat)") else queue.clear()
        }
    }

    // ------------------------------------------------------------------ uygulama içi bağlantı kodu

    /**
     * "URL|ANAHTAR" kodunu doğrular ve kaydeder. Derlemede yerleşik bağlantı varsa kaydedilmez (o öncelikli).
     * Açık oturum varsa kapatılır (yeni hedefe eski kuyruk gitmez). Dönen değer: null = tamam, değilse hata metni.
     * Kod/anahtar günlüğe yazılmaz.
     */
    fun saveLinkCode(raw: String): String? {
        if (builtIn) return "Bu derlemede yerleşik bağlantı var; kod kullanılmaz"
        val ok = when (val r = CarLinkCode.parse(raw)) {
            is CarLinkCode.Result.Invalid -> return r.reason
            is CarLinkCode.Result.Ok -> r
        }
        val t = runCatching { AppsScriptTransport(ok.url, ok.key) }.getOrNull() ?: return "Geçersiz adres"
        if (_state.value.enabled) disable("Bağlantı ayarı değişti")
        codePrefs.edit().putString(KEY_CODE_URL, ok.url).putString(KEY_CODE_KEY, ok.key).apply()
        transport = t
        _state.update { it.copy(available = true, codeMasked = CarLinkCode.maskedKey(ok.key), lastError = null) }
        return null
    }

    /** Uygulama içi kodu siler (bağlantı açıksa kapatılır). */
    fun clearLinkCode() {
        if (builtIn) return
        if (_state.value.enabled) disable("Bağlantı ayarı silindi")
        codePrefs.edit().clear().apply()
        transport = null
        queue.clear()
        _state.update { it.copy(available = false, codeMasked = null) }
    }

    private fun transportFromCode(): CarLinkTransport? {
        if (builtInTransport != null) return null
        val url = codePrefs.getString(KEY_CODE_URL, null) ?: return null
        val key = codePrefs.getString(KEY_CODE_KEY, null) ?: return null
        return (CarLinkCode.parse("$url|$key") as? CarLinkCode.Result.Ok)?.let { runCatching { AppsScriptTransport(it.url, it.key) }.getOrNull() }
    }

    private fun storedCodeMask(): String? =
        if (builtIn) null else codePrefs.getString(KEY_CODE_KEY, null)?.takeIf { transport != null }?.let { CarLinkCode.maskedKey(it) }

    fun setEnabled(on: Boolean) {
        if (!available) return
        if (on) {
            if (c.modes.valet.value) { _state.update { it.copy(lastStopReason = "Vale modunda açılamaz") }; return }
            val now = System.currentTimeMillis()
            prefs.edit().putBoolean(KEY_ENABLED, true).putLong(KEY_ENABLED_AT, now).apply()
            _state.update { it.copy(enabled = true, enabledAtMs = now, lastError = null, lastStopReason = null) }
            startSession()
        } else disable("Kapatıldı")
    }

    private fun disable(reason: String) {
        session?.cancel()
        session = null
        prefs.edit().putBoolean(KEY_ENABLED, false).apply()
        queue.clear()
        blockedUntilMs = 0L
        _state.update { it.copy(enabled = false, queueCount = 0, queueBytes = 0L, waitingUntilMs = 0L, lastStopReason = reason) }
        Log.i(TAG, "Uzaktan bağlantı kapandı: $reason")
    }

    // ------------------------------------------------------------------ oturum

    private fun startSession() {
        session?.cancel()
        session = c.scope.launch {
            launch { uploaderLoop() }
            launch { statusLoop() }
            launch { pollLoop() }
            launch {
                while (isActive) {
                    val s = _state.value
                    if (CarLinkSessionPolicy.shouldStop(s.enabledAtMs, System.currentTimeMillis(), c.modes.valet.value)) {
                        disable(if (c.modes.valet.value) "Vale modu açıldı" else "Süre doldu (3 saat)")
                        break
                    }
                    delay(15_000)
                }
            }
        }
        Log.i(TAG, "Uzaktan bağlantı açıldı (cihaz $deviceId)")
    }

    /** Yalnız açıkken kuyruğa ekler. */
    private fun enqueue(path: String, bytes: ByteArray, message: String): Boolean {
        if (!_state.value.enabled) return false
        val ok = queue.enqueue(path, bytes, message) { dropped ->
            _state.update { it.copy(lastError = "Kuyruk dolu: en eski $dropped dosya atıldı") }
        }
        refreshQueueStats()
        wake.trySend(Unit)
        return ok
    }

    private fun refreshQueueStats() {
        val (n, b) = queue.stats()
        _state.update { it.copy(queueCount = n, queueBytes = b) }
    }

    private suspend fun uploaderLoop() {
        val cl = transport ?: return
        var netAttempt = 0
        while (coroutineContextActive()) {
            val wait = blockedUntilMs - System.currentTimeMillis()
            if (wait > 0) { delay(wait.coerceAtMost(30_000L)); continue }
            val e = queue.oldest()
            if (e == null) {
                refreshQueueStats()
                withTimeoutOrNull(30_000L) { wake.receive() }
                continue
            }
            try {
                val bytes = withContext(Dispatchers.IO) { e.bin.readBytes() }
                withContext(Dispatchers.IO) { cl.put(e.item.path, bytes, CarLinkContentTypes.forPath(e.item.path), e.message) }
                queue.remove(e)
                runCatching { uploadListener?.invoke(e.item.path, bytes) }
                netAttempt = 0
                _state.update { it.copy(lastUploadMs = System.currentTimeMillis(), uploads = it.uploads + 1, pulse = it.pulse + 1, lastError = null, waitingUntilMs = 0L) }
                refreshQueueStats()
            } catch (ce: CancellationException) {
                throw ce
            } catch (r: RateLimitedException) {
                blockedUntilMs = System.currentTimeMillis() + r.retryInMs
                _state.update { it.copy(waitingUntilMs = blockedUntilMs, lastError = "Hız sınırı/kota: ${r.retryInMs / 1000} sn bekleniyor") }
            } catch (h: HttpFailureException) {
                if (h.code >= 500) {
                    delay(BackoffPolicy.networkDelayMs(netAttempt++))
                } else {
                    // Kalıcı hata: bu dosya atılır (kuyruğu tıkamasın). Yetki/depo hatasında 5 dk beklenir.
                    queue.remove(e)
                    refreshQueueStats()
                    if (h.code == 401 || h.code == 403 || h.code == 404) {
                        blockedUntilMs = System.currentTimeMillis() + 5 * 60_000L
                        _state.update { it.copy(waitingUntilMs = blockedUntilMs) }
                    }
                }
                _state.update { it.copy(lastError = h.message) }
            } catch (io: IOException) {
                val d = BackoffPolicy.networkDelayMs(netAttempt++)
                _state.update { it.copy(lastError = "Ağ yok ya da sunucuya ulaşılamıyor; kuyrukta bekliyor (${d / 1000} sn sonra)") }
                delay(d)
            } catch (ex: Exception) {
                queue.remove(e)
                _state.update { it.copy(lastError = "Yükleme hatası: ${ex.javaClass.simpleName}") }
            }
        }
    }

    private suspend fun statusLoop() {
        // Çevre kamerası listesi (açma testi YOK: hiçbir kamera açılmaz).
        surroundProbe = withContext(Dispatchers.IO) { runCatching { SurroundProber(app).probe(openTest = false) }.getOrNull() }
        while (coroutineContextActive()) {
            uploadStatus()
            delay(CarLinkSessionPolicy.STATUS_INTERVAL_MS)
        }
    }

    private suspend fun uploadStatus() {
        val json = withContext(Dispatchers.IO) {
            val s = _state.value
            val extra = JSONObject()
                .put("remainingMin", CarLinkSessionPolicy.remainingMs(s.enabledAtMs, System.currentTimeMillis()) / 60_000)
                .put("queueCount", s.queueCount).put("queueBytes", s.queueBytes)
                .put("uploads", s.uploads).put("lastError", s.lastError ?: JSONObject.NULL)
                .put("uiOverrideActive", s.uiOverrideActive)
            val act = resumed?.get()
            val clusterShown = withContext(Dispatchers.Main) { clusterWindowProvider?.invoke() != null }
            status.build(deviceId, extra, act?.javaClass?.simpleName, act is SurroundViewActivity, clusterShown, surroundProbe)
        }
        enqueue(CarLinkPaths.status(deviceId), json.toString(2).toByteArray(Charsets.UTF_8), "status")
    }

    private suspend fun pollLoop() {
        val cl = transport ?: return
        var etag: String? = prefs.getString(KEY_ETAG, null)
        var netAttempt = 0
        acks = loadAcks()
        while (coroutineContextActive()) {
            if (blockedUntilMs <= System.currentTimeMillis()) {
                try {
                    val r = withContext(Dispatchers.IO) { cl.getRaw(CarLinkPaths.commands(deviceId), etag) }
                    netAttempt = 0
                    _state.update { it.copy(lastPollMs = System.currentTimeMillis()) }
                    if (r.code == 200 && r.body != null) {
                        etag = r.etag
                        prefs.edit().putString(KEY_ETAG, etag).apply()
                        handleCommands(r.body)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (rl: RateLimitedException) {
                    blockedUntilMs = System.currentTimeMillis() + rl.retryInMs
                    _state.update { it.copy(waitingUntilMs = blockedUntilMs, lastError = "Hız sınırı/kota: ${rl.retryInMs / 1000} sn bekleniyor") }
                } catch (h: HttpFailureException) {
                    _state.update { it.copy(lastError = "Komut yoklama: ${h.message}") }
                    if (h.code == 401 || h.code == 403) blockedUntilMs = System.currentTimeMillis() + 5 * 60_000L
                } catch (io: IOException) {
                    delay(BackoffPolicy.networkDelayMs(netAttempt++).coerceAtMost(60_000L))
                    continue
                }
            }
            delay(CarLinkSessionPolicy.POLL_INTERVAL_MS)
        }
    }

    // ------------------------------------------------------------------ Geliştiriciye Yaz (DevChatManager kullanır)

    /** Başarılı her yüklemeden sonra (yol, içerik) ile çağrılır (IO/arka plan iş parçacığı). */
    @Volatile var uploadListener: ((String, ByteArray) -> Unit)? = null

    /** Yalnız bağlantı açıkken kuyruğa ekler (kapalıyken false; hiçbir şey gönderilmez). */
    fun enqueueFile(path: String, bytes: ByteArray, message: String): Boolean = enqueue(path, bytes, message)

    /** Bağlantı açıkken taze status.json'u kuyruğa ekler. */
    fun uploadStatusSoon() {
        if (!_state.value.enabled) return
        c.scope.launch { runCatching { uploadStatus() } }
    }

    /**
     * Koşullu okuma (ETag). Bağlantı kapalıysa, taşıyıcı yoksa ya da hız sınırı beklemesindeyse null;
     * ağ/sunucu hatasında da null (bir sonraki yoklamada yeniden denenir).
     */
    suspend fun fetchText(path: String, etag: String?): RawResult? {
        val cl = transport ?: return null
        if (!_state.value.enabled || blockedUntilMs > System.currentTimeMillis()) return null
        return try {
            withContext(Dispatchers.IO) { cl.getRaw(path, etag) }
        } catch (ce: CancellationException) {
            throw ce
        } catch (rl: RateLimitedException) {
            blockedUntilMs = System.currentTimeMillis() + rl.retryInMs
            _state.update { it.copy(waitingUntilMs = blockedUntilMs, lastError = "Hız sınırı/kota: ${rl.retryInMs / 1000} sn bekleniyor") }
            null
        } catch (h: HttpFailureException) {
            _state.update { it.copy(lastError = "Mesaj yoklama: ${h.message}") }
            null
        } catch (io: IOException) {
            null
        }
    }

    /** Ön plandaki ana etkinliğin (yalnız bu uygulama) ekran görüntüsü; yerelde kalır, gönderilmez. */
    suspend fun captureAppScreen(): Capture {
        val window = withContext(Dispatchers.Main) { resumed?.get()?.takeIf { !it.isFinishing }?.window }
        return CarLinkCaptures.screenshot(window)
    }

    // ------------------------------------------------------------------ komutlar

    private fun uiLimits() = UiLimits(appearances = 3, clusterDesigns = ClusterDesign.entries.size, launcherStyles = LauncherStyle.entries.size)

    private suspend fun handleCommands(body: String) = commandLock.withLock {
        val parsed = CommandParser.parse(body, uiLimits())
        val done = loadProcessed()
        val results = mutableListOf<CarLinkAck>()
        val now = System.currentTimeMillis()
        parsed.error?.let { results += CarLinkAck("_file", null, false, it, null, now) }
        parsed.rejected.filter { it.id == null || it.id !in done }.forEach { r ->
            results += CarLinkAck(r.id ?: "_invalid", r.type, false, "Reddedildi: ${r.reason}", null, now)
        }
        val fresh = parsed.commands.filter { it.id !in done }
        for (cmd in fresh) {
            if (!_state.value.enabled) break
            val ack = try {
                execute(cmd)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                CarLinkAck(cmd.id, cmd.type, false, "Hata: ${e.javaClass.simpleName}", null, System.currentTimeMillis())
            }
            results += ack
        }
        val newIds = fresh.map { it.id } + parsed.rejected.mapNotNull { it.id }
        if (newIds.isNotEmpty()) saveProcessed(ProcessedIds.add(done, newIds))
        if (results.isNotEmpty()) {
            acks = AckLog.append(acks, results)
            saveAcks(acks)
            enqueue(CarLinkPaths.acks(deviceId), AckLog.toJson(acks).toByteArray(Charsets.UTF_8), "acks")
        }
    }

    private fun ack(cmd: CarLinkCommand, ok: Boolean, msg: String, path: String? = null) =
        CarLinkAck(cmd.id, cmd.type, ok, msg, path, System.currentTimeMillis())

    private fun moving(): Boolean = c.vehicle.state.value.displaySpeedKmh > 5f

    private suspend fun execute(cmd: CarLinkCommand): CarLinkAck = when (cmd) {
        is CarLinkCommand.Status -> {
            uploadStatus()
            ack(cmd, true, "Durum yüklendi", CarLinkPaths.status(deviceId))
        }
        is CarLinkCommand.Logcat -> {
            val cap = CarLinkCaptures.logcat(transport?.secrets.orEmpty())
            val path = CarLinkPaths.logcat(deviceId)
            if (cap.bytes != null && enqueue(path, cap.bytes, "logcat")) ack(cmd, true, "Günlük kuyruğa alındı", path)
            else ack(cmd, false, cap.error ?: "Kuyruğa alınamadı")
        }
        is CarLinkCommand.Screenshot -> {
            val window = withContext(Dispatchers.Main) {
                when (cmd.target) {
                    ScreenshotTarget.APP -> resumed?.get()?.takeIf { !it.isFinishing }?.window
                    ScreenshotTarget.CLUSTER -> clusterWindowProvider?.invoke()
                }
            }
            val cap = CarLinkCaptures.screenshot(window)
            val path = CarLinkPaths.screen(deviceId, System.currentTimeMillis(), cmd.target.wire)
            if (cap.bytes != null && enqueue(path, cap.bytes, "screenshot ${cmd.target.wire}")) ack(cmd, true, "Ekran görüntüsü kuyruğa alındı", path)
            else ack(cmd, false, cap.error ?: "Kuyruğa alınamadı")
        }
        is CarLinkCommand.Camera -> when (cmd.target) {
            CameraTarget.FRONT -> {
                val cap = CarLinkCaptures.frontCamera(app, c.dashcam, c.cameras, resumed?.get(), captureOwner)
                val path = CarLinkPaths.camera(deviceId, System.currentTimeMillis(), "front")
                if (cap.bytes != null && enqueue(path, cap.bytes, "camera front")) ack(cmd, true, "Kare kuyruğa alındı (${cap.note ?: "kamera"})", path)
                else ack(cmd, false, cap.error ?: "Kuyruğa alınamadı")
            }
            CameraTarget.SURROUND -> surroundCapture(cmd)
        }
        is CarLinkCommand.OpenScreen -> when {
            moving() -> ack(cmd, false, "Araç hareket hâlinde: uzaktan ekran değişikliği yapılmaz")
            cmd.tab == SurroundViewActivity.TAB_ID -> {
                val front = withContext(Dispatchers.Main) {
                    val a = resumed?.get()
                    if (a != null) { SurroundViewActivity.start(a); true } else false
                }
                if (front) ack(cmd, true, "360° Görüş açıldı") else ack(cmd, false, "Uygulama ön planda değil")
            }
            else -> {
                TabRequests.pending.value = cmd.tab
                val fg = resumed?.get() is MainActivity
                ack(cmd, true, if (fg) "Sekme açıldı: ${cmd.tab}" else "Sekme isteği kaydedildi (uygulama ön planda değil): ${cmd.tab}")
            }
        }
        is CarLinkCommand.ClusterDesignImport -> {
            // Yalnız tasarım verisi: kaydedilir; hareket hâlindeyken göstergede seçilmez (uzaktan ekran değişikliği yok).
            val activate = cmd.activate && !moving()
            val (ok, msg, _) = withContext(Dispatchers.Main) {
                val r = com.bivaydi.premium.feature.launcher.studio.KadranStudio.receiveFromPhone(app, cmd.json, cmd.name, activate)
                if (r.first && activate) {
                    c.settings.setClusterDesign(com.bivaydi.premium.feature.launcher.ClusterDesign.WORKSHOP.ordinal)
                    c.settings.setClusterShowDesign(true)
                }
                r
            }
            ack(cmd, ok, if (ok && cmd.activate && !activate) "$msg (araç hareket hâlinde: göstergede seçilmedi)" else msg)
        }
        is CarLinkCommand.UiOverride -> when {
            moving() -> ack(cmd, false, "Araç hareket hâlinde: uzaktan görünüm değişikliği yapılmaz")
            else -> {
                applyUiOverride(cmd.override)
                ack(cmd, true, if (cmd.override.reset) "Görünüm varsayılana döndü" else
                    "Uygulandı: " + (cmd.override.theme.keys + cmd.override.settings.keys).joinToString(", "))
            }
        }
    }

    private suspend fun surroundCapture(cmd: CarLinkCommand): CarLinkAck {
        if (resumed?.get() is SurroundViewActivity) return ack(cmd, false, "360° Görüş ekranı açık (kameralar onda): screenshot app kullanın")
        val probe = withContext(Dispatchers.IO) { runCatching { SurroundProber(app).probe(openTest = false) }.getOrNull() }
            ?: return ack(cmd, false, "Kamera listesi alınamadı")
        surroundProbe = probe
        val ids = probe.cameras.filter { it.physicalOf == null && it.error == null }.map { it.id }.take(6)
        if (ids.isEmpty()) return ack(cmd, false, "Camera2 çevre kamerası göstermiyor${probe.listError?.let { " ($it)" } ?: ""}")
        val results = mutableListOf<String>()
        var firstPath: String? = null
        for (d in probe.cameras.filter { it.id in ids }) {
            val cap = CarLinkCaptures.still(c.dashcam, d.id, d.sensorOrientation, captureOwner)
            if (cap.bytes != null) {
                val path = CarLinkPaths.camera(deviceId, System.currentTimeMillis(), "surround-${d.id}")
                if (enqueue(path, cap.bytes, "camera surround ${d.id}")) { firstPath = firstPath ?: path; results += "${d.id}: tamam" }
                else results += "${d.id}: kuyruk"
            } else results += "${d.id}: ${cap.error}"
        }
        return ack(cmd, firstPath != null, results.joinToString("; "), firstPath)
    }

    // ------------------------------------------------------------------ görünüm (ui_override)

    private fun hasUiOverride(): Boolean =
        ThemeConfigLoader.overrideFile(app).isFile || prefs.getString(KEY_SETTINGS_BACKUP, null) != null

    private suspend fun applyUiOverride(o: ValidatedUiOverride) = withContext(Dispatchers.Main) {
        if (o.reset) { resetUiOverrideInternal(); return@withContext }
        if (o.theme.isNotEmpty()) {
            val f = ThemeConfigLoader.overrideFile(app)
            val existing = f.takeIf { it.isFile }?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }
            val merged = UiOverrideValidator.mergeTheme(existing, o.theme)
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(merged.toString(2))
            if (!tmp.renameTo(f)) { f.writeText(merged.toString(2)); tmp.delete() }
        }
        if (o.settings.isNotEmpty()) {
            // İlk uzaktan değişiklikten önceki değerler saklanır: "Varsayılana dön" bunlara geri döner.
            val backup = prefs.getString(KEY_SETTINGS_BACKUP, null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
            for (k in o.settings.keys) if (!backup.has(k)) backup.put(k, currentSetting(k))
            prefs.edit().putString(KEY_SETTINGS_BACKUP, backup.toString()).apply()
            for ((k, v) in o.settings) applySetting(k, v)
        }
        _themeVersion.value++
        _state.update { it.copy(uiOverrideActive = true) }
    }

    /** Yerel "Varsayılana dön" düğmesi (bağlantı kapalıyken de çalışır). */
    fun resetUiOverride() { c.scope.launch(Dispatchers.Main) { resetUiOverrideInternal() } }

    private fun resetUiOverrideInternal() {
        ThemeConfigLoader.overrideFile(app).delete()
        prefs.getString(KEY_SETTINGS_BACKUP, null)?.let { runCatching { JSONObject(it) }.getOrNull() }?.let { b ->
            for (k in b.keys()) b.opt(k)?.let { v -> applySetting(k, v) }
        }
        prefs.edit().remove(KEY_SETTINGS_BACKUP).apply()
        _themeVersion.value++
        _state.update { it.copy(uiOverrideActive = false) }
    }

    private fun currentSetting(k: String): Any = with(c.settings) {
        when (k) {
            "appearance" -> appearance.value
            "clusterDesign" -> clusterDesign.value
            "layoutPark" -> layoutPark.value
            "layoutDrive" -> layoutDrive.value
            "layoutCharge" -> layoutCharge.value
            "homeCockpit" -> homeCockpit.value
            "ringsCenterMap" -> ringsCenterMap.value
            else -> JSONObject.NULL
        }
    }

    /** Yalnız [UiOverrideValidator.SETTINGS_KEYS]; tür uymazsa yok sayılır. */
    private fun applySetting(k: String, v: Any) = with(c.settings) {
        when (k) {
            "appearance" -> (v as? Number)?.let { setAppearance(it.toInt()) }
            "clusterDesign" -> (v as? Number)?.let { setClusterDesign(it.toInt()) }
            "layoutPark" -> (v as? Number)?.let { setLayout(0, it.toInt()) }
            "layoutDrive" -> (v as? Number)?.let { setLayout(1, it.toInt()) }
            "layoutCharge" -> (v as? Number)?.let { setLayout(2, it.toInt()) }
            "homeCockpit" -> (v as? Boolean)?.let { setHomeCockpit(it) }
            "ringsCenterMap" -> (v as? Boolean)?.let { setRingsCenterMap(it) }
            else -> Unit
        }
        Unit
    }

    // ------------------------------------------------------------------ kalıcılık

    private fun loadProcessed(): List<String> =
        prefs.getString(KEY_PROCESSED, null)?.let { s -> runCatching { JSONArray(s).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrNull() }
            ?: emptyList()

    private fun saveProcessed(ids: List<String>) = prefs.edit().putString(KEY_PROCESSED, JSONArray(ids).toString()).apply()

    private fun loadAcks(): List<CarLinkAck> = prefs.getString(KEY_ACKS, null)?.let { s ->
        runCatching {
            val a = JSONObject(s).getJSONArray("acks")
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                CarLinkAck(o.getString("id"), o.optString("type").ifBlank { null }, o.optBoolean("ok"), o.optString("message"),
                    o.optString("path").takeIf { it.isNotBlank() && it != "null" }, o.optLong("atMs"))
            }
        }.getOrNull()
    } ?: emptyList()

    private fun saveAcks(list: List<CarLinkAck>) {
        val a = JSONArray()
        list.forEach { a.put(it.toJson().put("atMs", it.atMs)) }
        prefs.edit().putString(KEY_ACKS, JSONObject().put("acks", a).toString()).apply()
    }

    private suspend fun coroutineContextActive(): Boolean = kotlin.coroutines.coroutineContext.isActive

    /**
     * Taşıyıcı seçimi: CARLINK_URL + CARLINK_KEY doluysa Apps Script (varsayılan); değilse CARLINK_TOKEN doluysa GitHub;
     * hiçbiri yoksa null (özellik gizli). Gizli değerler yalnız taşıyıcının içinde kalır.
     */
    private fun createTransport(): CarLinkTransport? {
        val url = BuildConfig.CARLINK_URL.trim()
        val key = BuildConfig.CARLINK_KEY.trim()
        if (url.isNotEmpty() && key.length >= MIN_KEY_LEN) {
            return runCatching { AppsScriptTransport(url, key) }.getOrNull()
        }
        val token = BuildConfig.CARLINK_TOKEN.trim()
        val repo = BuildConfig.CARLINK_REPO.trim().ifBlank { DEFAULT_REPO }
        if (url.isEmpty() && token.isNotEmpty() && CarLinkPaths.isValidRepo(repo)) {
            return runCatching { GitHubContentsClient(repo, token) }.getOrNull()
        }
        return null
    }

    /** Activity.getDisplay() API 30+; minSdk 29 için WindowManager yolu. */
    @Suppress("DEPRECATION")
    private fun displayIdOf(a: Activity): Int =
        runCatching { a.windowManager.defaultDisplay.displayId }.getOrDefault(Display.DEFAULT_DISPLAY)

    private fun newDeviceId(): String {
        val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
        val r = SecureRandom()
        return (1..10).map { alphabet[r.nextInt(alphabet.length)] }.joinToString("")
    }

    companion object {
        const val DEFAULT_REPO = "king1123581321/bivaydi-car-link"
        /** Paylaşılan anahtar en az bu uzunlukta olmalı (kısa anahtarla özellik açılmaz). */
        const val MIN_KEY_LEN = 24
        private const val TAG = "CarLink"
        private const val PREFS = "bivaydi_carlink"
        private const val KEY_DEVICE = "device_id"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_ENABLED_AT = "enabled_at"
        private const val KEY_ETAG = "commands_etag"
        private const val KEY_PROCESSED = "processed_ids"
        private const val KEY_ACKS = "acks"
        private const val KEY_SETTINGS_BACKUP = "settings_backup"
        private const val CODE_PREFS = "bivaydi_carlink_code"
        private const val KEY_CODE_URL = "url"
        private const val KEY_CODE_KEY = "key"
    }
}
