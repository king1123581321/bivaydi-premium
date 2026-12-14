package com.bivaydi.premium.link

import android.app.Application
import android.util.Base64
import android.util.Log
import com.bivaydi.premium.AppContainer
import com.bivaydi.premium.SentryForegroundService
import com.bivaydi.premium.carlink.CarLinkCaptures
import com.bivaydi.premium.core.vehicle.camera.CameraRotationStore
import com.bivaydi.premium.core.vehicle.camera.DashcamState
import com.bivaydi.premium.core.vehicle.camera.isBackground
import com.bivaydi.premium.core.vehicle.camera.surround.SurroundPosition
import com.bivaydi.premium.core.vehicle.camera.surround.SurroundStore
import com.bivaydi.premium.core.vehicle.control.ComfortControlPolicy
import com.bivaydi.premium.core.vehicle.control.ComfortFeature
import com.bivaydi.premium.core.vehicle.control.ComfortOrigin
import com.bivaydi.premium.core.vehicle.control.ComfortVehicleContext
import com.bivaydi.premium.core.vehicle.dashcam.DashEvent
import com.bivaydi.premium.core.vehicle.perf.RuntimePace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.random.Random

/**
 * Telefon uygulaması bağlantısı (araç tarafı). Varsayılan KAPALI; sahibi Ayarlar → "Telefon uygulaması"ndan sunucu
 * adresini girip açar. Sunucu (sahibin Oracle sunucusu) yalnız sinyal ve kısa olay metni taşır; durum, komutlar,
 * görüntü ve ses telefonla DOĞRUDAN (WebRTC, DTLS-SRTP) akar.
 *
 * Güvenlik kuralları (CLAUDE.md):
 *  - Komutlar kapalı beyaz liste ([PhoneCommandParser]); sürüş dinamiği komutu YOK.
 *  - Konfor yalnız klima alt kümesi, [ComfortOrigin.REMOTE] ile ComfortController/ComfortControlPolicy'den geçer;
 *    ana anahtar kapalıysa uzaktan da hiçbir şey gitmez.
 *  - İki yönlü ses yalnız doğrulanmış P + duruşta ([AudioGate]); P'den çıkınca kendiliğinden kapanır.
 *  - Kamera tek oturum kuralı: araç ekranındaki görünüm kamerayı kullanıyorsa almaz; nöbetçi/dashcam ekransız
 *    oturumunu devralır (kayıt forceRecord ile sürer) ve bırakınca koordinatör kendi oturumunu yeniden açar.
 *  - Uzak oturum açıkken araç ekranında görünür rozet ([PhoneLinkIndicator]); gizli izleme yok.
 *  - Video-P kuralı araç EKRANI içindir; telefona giden görüntü araç ekranında gösterilmez.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PhoneLinkManager(private val app: Application, private val c: AppContainer) {

    data class PairingCode(val code: String, val expiresAtMs: Long, val qr: String?)
    data class PhoneInfo(val id: String, val name: String, val online: Boolean, val connected: Boolean, val lastSeenMs: Long?)
    data class Ui(
        val enabled: Boolean = false,
        val origin: String? = null,
        val registered: Boolean = false,
        val pairing: PairingCode? = null,
        val phones: List<PhoneInfo> = emptyList(),
        val message: String? = null,
    )

    private data class CamOpt(val key: String, val label: String, val cameraId: String?, val sensorOrientation: Int, val available: Boolean, val note: String?)

    val settings = PhoneLinkSettings(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val _snapshot = MutableStateFlow(LinkSnapshot())
    val snapshot: StateFlow<LinkSnapshot> = _snapshot.asStateFlow()
    private val _ui = MutableStateFlow(Ui(enabled = settings.enabled, origin = settings.origin, registered = settings.token != null))
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    @Volatile private var ws: WebSocket? = null
    private var iceServers: List<IceSpec> = emptyList()
    private var rawPhones: List<PhoneInfo> = emptyList()
    private var loopJob: Job? = null
    private var tickJob: Job? = null
    private var releaseJob: Job? = null
    private var cameraNote: String? = null
    private var cameraStartedAtMs = 0L
    private var lastStatusJson: String? = null
    private var lastStatusAtMs = 0L
    private val cameraToken = Any()
    private val chargeWatcher = ChargeWatcher()

    private val rtc: PhoneLinkRtc = PhoneLinkRtc(app, object : PhoneLinkRtc.Callbacks {
        override fun sendSignal(to: String, data: JSONObject) {
            scope.launch { sendServer(JSONObject().put("t", "signal").put("to", to).put("data", data)) }
        }
        override fun onChannelOpen(phoneId: String) { scope.launch { onPeerUp(phoneId) } }
        override fun onPeerClosed(phoneId: String) {
            scope.launch { if (rtcHas(phoneId)) rtcClose(phoneId) else onPeerDown(phoneId) }
        }
        override fun onMessage(phoneId: String, text: String) { scope.launch { handleCommand(phoneId, text) } }
    })
    private fun rtcHas(id: String): Boolean = rtc.has(id)
    private fun rtcClose(id: String) { rtc.close(id) }

    // ------------------------------------------------------------------ yaşam döngüsü

    fun start() {
        scope.launch { _snapshot.collect { PhoneLinkIndicator.update(PhoneLinkBadge.text(it)) } }
        scope.launch {
            c.tripComputer.charges.collect { list ->
                val newest = list.firstOrNull()
                if (chargeWatcher.update(newest?.endMs) && newest != null) {
                    val soc = newest.endSoc?.let { " · %${it.toInt()}" } ?: ""
                    sendEvent("charge_done", "Şarj tamamlandı", "+%.1f kWh%s".format(Locale("tr"), newest.addedKwh, soc))
                }
            }
        }
        scope.launch { if (settings.enabled) enableInternal() }
    }

    fun setEnabled(on: Boolean) {
        settings.enabled = on
        _ui.update { it.copy(enabled = on, message = null) }
        scope.launch { if (on) enableInternal() else disableInternal() }
    }

    /** Sunucu adresi kaydı. Dönen: null = tamam, değilse hata metni. Adres değişirse araç kaydı sıfırlanır. */
    fun setServer(raw: String): String? {
        val origin = LinkUrls.normalizeOrigin(raw) ?: return "Geçerli bir HTTPS adresi girin (ör. 1-2-3-4.sslip.io)"
        if (origin == settings.origin) return null
        settings.origin = origin
        settings.clearRegistration()
        _ui.update { it.copy(origin = origin, registered = false, phones = emptyList(), pairing = null, message = null) }
        scope.launch { if (settings.enabled) { disableInternal(); enableInternal() } }
        return null
    }

    /** Sunucu aracı tanımıyorsa (veri silindi vb.): yeniden kayıt. Eşleşmiş telefonlar yeniden eşleşmeli. */
    fun resetRegistration() {
        settings.clearRegistration()
        _ui.update { it.copy(registered = false, phones = emptyList(), pairing = null) }
        scope.launch { if (settings.enabled) { disableInternal(); enableInternal() } }
    }

    fun beginPairing() { scope.launch { sendServer(JSONObject().put("t", "pair.begin")) } }

    fun cancelPairing() {
        _ui.update { it.copy(pairing = null) }
        scope.launch { sendServer(JSONObject().put("t", "pair.cancel")) }
    }

    /** Eşleşmeyi iptal: sunucu jetonu iptal listesine ekler; açık P2P oturum da hemen kapanır. */
    fun revoke(phoneId: String) {
        scope.launch {
            sendServer(JSONObject().put("t", "phone.revoke").put("id", phoneId))
            if (rtc.has(phoneId)) rtc.close(phoneId)
            reduce(LinkEvent.PhoneRevoked(phoneId))
            afterPeerChange()
        }
    }

    /** Nöbetçi olayı (SentryEventNotifier): kısa metin sunucu üzerinden telefona + Web Push. Görüntü sunucuya gitmez. */
    fun onSentryEvent(e: DashEvent) {
        val labels = e.labels.joinToString(" · ") { it.label }.ifEmpty { e.kind.label }
        val time = SimpleDateFormat("HH:mm", Locale("tr")).format(Date(e.timeMs))
        sendEvent("sentry", "Nöbetçi: $labels", "$time · kamera ${e.cameraId ?: "?"} · görüntü uygulamada")
    }

    private fun sendEvent(kind: String, title: String, body: String) {
        scope.launch {
            if (!settings.enabled) return@launch
            sendServer(JSONObject().put("t", "event").put("kind", kind).put("title", title.take(80)).put("body", body.take(240)).put("tag", kind))
        }
    }

    private fun reduce(e: LinkEvent) { _snapshot.value = LinkStateMachine.reduce(_snapshot.value, e) }

    private fun enableInternal() {
        val origin = settings.origin
        reduce(LinkEvent.Enable(configured = origin != null))
        if (origin == null) return
        loopJob?.cancel()
        loopJob = scope.launch { connectLoop() }
    }

    private fun disableInternal() {
        loopJob?.cancel(); loopJob = null
        ws?.close(1000, "kapatıldı"); ws = null
        stopCamera()
        rtc.closeAll()
        rtc.releaseIfIdle()
        tickJob?.cancel(); tickJob = null
        reduce(LinkEvent.Disable)
        _ui.update { it.copy(pairing = null) }
    }

    // ------------------------------------------------------------------ sunucu bağlantısı

    private suspend fun connectLoop() {
        while (scope.isActive && _snapshot.value.wantsSocket) {
            val origin = settings.origin ?: break
            if (settings.token == null) {
                reduce(LinkEvent.Registering)
                val err = register(origin)
                if (err != null) {
                    _ui.update { it.copy(message = err) }
                    reduce(LinkEvent.SocketClosed(err))
                    delay(ReconnectBackoff.delayMs(_snapshot.value.attempt + 3, Random.nextDouble()))
                    continue
                }
            }
            reduce(LinkEvent.SocketOpening)
            val closed = CompletableDeferred<String?>()
            val token = settings.token ?: continue
            ws = http.newWebSocket(Request.Builder().url(LinkUrls.webSocket(origin)).build(), Listener(token, closed))
            val reason = closed.await()
            ws = null
            if (!_snapshot.value.wantsSocket) break
            reduce(LinkEvent.SocketClosed(reason))
            delay(RuntimePace.scaled(ReconnectBackoff.delayMs(_snapshot.value.attempt, Random.nextDouble()), maxFactor = 3))
        }
    }

    private inner class Listener(private val token: String, private val closed: CompletableDeferred<String?>) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(JSONObject().put("t", "auth").put("token", token).toString())
        }
        override fun onMessage(webSocket: WebSocket, text: String) {
            scope.launch { if (ws === webSocket) onServer(text) }
        }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            scope.launch {
                if (code == 4401) reduce(LinkEvent.AuthFailed("Sunucu bu aracın jetonunu kabul etmiyor"))
                closed.complete("Bağlantı kapandı ($code)")
            }
        }
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            scope.launch { closed.complete("Bağlantı kapandı ($code)") }
        }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            scope.launch { closed.complete(t.message ?: t.javaClass.simpleName) }
        }
    }

    private suspend fun register(origin: String): String? = withContext(Dispatchers.IO) {
        val body = JSONObject().put("name", "bivaydi · Seal U").toString().toRequestBody("application/json".toMediaType())
        val req = Request.Builder().url("$origin/api/car/register").post(body).build()
        try {
            http.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                val json = runCatching { JSONObject(text) }.getOrNull()
                when {
                    res.code == 201 && json != null -> {
                        val carId = json.optString("carId")
                        val tok = json.optString("token")
                        if (carId.isEmpty() || tok.isEmpty()) return@withContext "Sunucu yanıtı eksik"
                        settings.saveRegistration(carId, tok)
                        _ui.update { it.copy(registered = true, message = null) }
                        null
                    }
                    json?.optString("error") == "registration_closed" -> "Sunucuda yeni araç kaydı kapalı (ALLOW_CAR_REGISTRATION)"
                    json?.optString("error") == "max_cars" -> "Sunucudaki araç sınırı dolu"
                    res.code == 429 -> "Çok sık denendi; biraz sonra yeniden denenecek"
                    else -> "Sunucu kaydı başarısız (HTTP ${res.code})"
                }
            }
        } catch (e: Exception) {
            "Sunucuya ulaşılamadı: ${e.javaClass.simpleName}"
        }
    }

    private fun sendServer(obj: JSONObject): Boolean = ws?.send(obj.toString()) ?: false

    private fun onServer(text: String) {
        val m = runCatching { JSONObject(text) }.getOrNull() ?: return
        when (m.optString("t")) {
            "hello" -> {
                iceServers = parseIce(m.optJSONArray("iceServers"))
                reduce(LinkEvent.AuthOk)
                _ui.update { it.copy(message = null, registered = true) }
                updatePhones(m.optJSONArray("phones"))
            }
            "auth.fail" -> reduce(LinkEvent.AuthFailed("Sunucu bu aracın jetonunu kabul etmiyor"))
            "ice" -> iceServers = parseIce(m.optJSONArray("iceServers"))
            "phones" -> updatePhones(m.optJSONArray("list"))
            "presence" -> m.optJSONArray("phones")?.let { arr ->
                val online = (0 until arr.length()).map { arr.optString(it) }.toSet()
                rawPhones = rawPhones.map { it.copy(online = it.id in online) }
                publishPhones()
            }
            "pair.code" -> {
                val code = m.optString("code")
                val origin = settings.origin ?: return
                _ui.update { it.copy(pairing = PairingCode(code, m.optLong("expiresAt"), LinkUrls.pairingQr(origin, code))) }
            }
            "pair.done" -> {
                val name = m.optJSONObject("phone")?.optString("name").orEmpty().ifEmpty { "Telefon" }
                _ui.update { it.copy(pairing = null, message = "$name eşleşti") }
            }
            "signal" -> {
                val from = m.optString("from")
                val data = m.optJSONObject("data") ?: return
                if (from.isEmpty() || rawPhones.isNotEmpty() && rawPhones.none { it.id == from }) return
                rtc.onSignal(from, data, iceServers)
            }
            "error" -> Log.i(TAG, "Sunucu: ${m.optString("error")}")
        }
    }

    private fun parseIce(arr: JSONArray?): List<IceSpec> {
        arr ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val urls = o.optJSONArray("urls")?.let { u -> (0 until u.length()).map { u.optString(it) } }
                ?: o.optString("urls").takeIf { it.isNotEmpty() }?.let { listOf(it) }
                ?: return@mapNotNull null
            IceSpec(
                urls.filter { it.startsWith("stun:") || it.startsWith("turn:") },
                o.optString("username").takeIf { it.isNotEmpty() },
                o.optString("credential").takeIf { it.isNotEmpty() },
            ).takeIf { it.urls.isNotEmpty() }
        }
    }

    private fun updatePhones(arr: JSONArray?) {
        arr ?: return
        rawPhones = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            PhoneInfo(
                id = o.optString("id"), name = o.optString("name").ifEmpty { "Telefon" },
                online = o.optBoolean("online"), connected = false,
                lastSeenMs = if (o.isNull("lastSeen")) null else o.optLong("lastSeen"),
            )
        }.filter { it.id.isNotEmpty() }
        // Listede artık olmayan (iptal edilmiş) telefonun P2P oturumu da kapanır.
        _snapshot.value.peers.filter { p -> rawPhones.none { it.id == p } }.forEach { revoked ->
            if (rtc.has(revoked)) rtc.close(revoked)
            reduce(LinkEvent.PhoneRevoked(revoked))
        }
        publishPhones()
    }

    private fun publishPhones() {
        val peers = _snapshot.value.peers
        _ui.update { u -> u.copy(phones = rawPhones.map { it.copy(connected = it.id in peers) }) }
    }

    // ------------------------------------------------------------------ eşler (P2P)

    private fun onPeerUp(phoneId: String) {
        reduce(LinkEvent.PeerUp(phoneId))
        if (!_snapshot.value.remoteActive) { rtc.close(phoneId); return }
        releaseJob?.cancel()
        publishPhones()
        sendSession(phoneId)
        sendStatus(phoneId, force = true)
        ensureTicker()
    }

    private fun onPeerDown(phoneId: String) {
        reduce(LinkEvent.PeerDown(phoneId))
        afterPeerChange()
    }

    private fun afterPeerChange() {
        publishPhones()
        if (_snapshot.value.remoteActive) return
        stopCamera()
        applyAudio()
        tickJob?.cancel(); tickJob = null
        releaseJob?.cancel()
        releaseJob = scope.launch { delay(90_000); if (rtc.peerCount == 0) rtc.releaseIfIdle() }
    }

    private fun applyAudio() {
        val s = _snapshot.value
        rtc.setTalk(s.talk)
        rtc.setListen(s.listen)
    }

    private fun ensureTicker() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (isActive && _snapshot.value.remoteActive) {
                delay(RuntimePace.scaled(5_000, maxFactor = 3))
                guardAudio()
                guardCamera()
                sendStatusToAll()
            }
        }
    }

    private fun audioDecision(): AudioDecision = AudioGate.evaluate(
        ComfortVehicleContext.from(c.vehicle.state.value),
        remoteActive = _snapshot.value.remoteActive,
        sentryArmed = c.sentry.armed.value,
    )

    private fun guardAudio() {
        val s = _snapshot.value
        if (!s.talk && !s.listen) return
        val d = audioDecision()
        if (d.allowed) return
        reduce(LinkEvent.AudioRevoked)
        applyAudio()
        broadcastSession()
    }

    private fun guardCamera() {
        val s = _snapshot.value
        if (!s.cameraLive) return
        if (!c.dashcam.isOwnedBy(cameraToken)) {
            reduce(LinkEvent.CameraStopped)
            cameraNote = "Kamera araç ekranına geçti; ekrandaki görünüm kapanınca yeniden seçin"
            broadcastSession()
        } else if (rtc.feed.lastFrameAtMs < cameraStartedAtMs && android.os.SystemClock.elapsedRealtime() - cameraStartedAtMs > 8_000) {
            cameraNote = "Kameradan görüntü gelmiyor (araç bu kamerayı üçüncü taraf uygulamalara vermiyor olabilir)"
            broadcastSession()
        }
    }

    // ------------------------------------------------------------------ veri kanalı iletileri

    private fun reply(phoneId: String, m: Map<String, Any?>) { rtc.send(phoneId, PhoneLinkJson.encode(m)) }

    private fun sessionMap(): Map<String, Any?> {
        val s = _snapshot.value
        val d = audioDecision()
        return PhoneMessages.typed(
            "session",
            "camera" to s.cameraKey, "cameraNote" to cameraNote, "talk" to s.talk, "listen" to s.listen,
            "audioAllowed" to d.allowed, "audioReason" to d.reason,
        )
    }

    private fun sendSession(phoneId: String) = reply(phoneId, sessionMap())
    private fun broadcastSession() { rtc.broadcast(PhoneLinkJson.encode(sessionMap())) }

    private fun statusMap(): Map<String, Any?> {
        val master = c.settings.comfortControls.value
        val diag = c.comfort.diagnostics.value
        val cs = c.comfort.state.value
        val canPower = master && diag.writable(ComfortFeature.CLIMATE_POWER)
        val canTemp = master && diag.writable(ComfortFeature.CLIMATE_TEMP)
        val canAc = master && diag.writable(ComfortFeature.AC)
        val climate = ClimateInfo(
            enabled = canPower || canTemp || canAc,
            reason = if (!master) ComfortControlPolicy.MASTER_OFF else "Bu araçta klima komutu desteklenmiyor (Araç kontrolleri → tanılama)",
            canPower = canPower, canTemp = canTemp, canAc = canAc,
            power = cs.power, setTempC = cs.setTempC, ac = cs.ac, cabinC = cs.cabinTempC,
        )
        val gate = c.dashcamCoordinator.status.value.sentry
        val armed = c.sentry.armed.value
        return PhoneStatusBuilder.build(
            c.vehicle.state.value,
            StatusExtras(sentryArmed = armed, sentryText = if (armed) "${gate.activity.label} · ${gate.detail}" else "Kapalı", climate = climate),
            System.currentTimeMillis(),
        )
    }

    private fun sendStatus(phoneId: String, force: Boolean = false) {
        val json = PhoneLinkJson.encode(PhoneMessages.typed("status", "data" to statusMap()))
        if (force || json != lastStatusJson) rtc.send(phoneId, json)
    }

    private fun sendStatusToAll() {
        val data = statusMap()
        val now = System.currentTimeMillis()
        val core = PhoneLinkJson.encode(data - "updatedAt")
        if (core == lastStatusJson && now - lastStatusAtMs < 30_000) return
        lastStatusJson = core
        lastStatusAtMs = now
        rtc.broadcast(PhoneLinkJson.encode(PhoneMessages.typed("status", "data" to data)))
    }

    private suspend fun sendBlob(phoneId: String, id: String, mime: String, bytes: ByteArray) {
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        for (chunk in PhoneMessages.blobChunks(id, mime, b64)) {
            var waited = 0
            while (rtc.buffered(phoneId) > 512 * 1024 && waited < 5_000) { delay(20); waited += 20 }
            reply(phoneId, chunk)
        }
    }

    private suspend fun handleCommand(phoneId: String, text: String) {
        val map = PhoneLinkJson.decodeObject(text) ?: return
        when (val r = PhoneCommandParser.parse(map)) {
            is PhoneCommandResult.Rejected -> {
                if (r.drivingDynamics) Log.w(TAG, "Sürüş dinamiği komutu reddedildi ($phoneId)")
                r.id?.let { reply(phoneId, PhoneMessages.ack(it, false, r.reason)) }
            }
            is PhoneCommandResult.Ok -> {
                val ack = try {
                    execute(phoneId, r.command)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Log.w(TAG, "Komut hatası", e)
                    PhoneMessages.ack(r.command.id, false, "Hata: ${e.javaClass.simpleName}")
                }
                reply(phoneId, ack)
            }
        }
    }

    private suspend fun execute(phoneId: String, cmd: PhoneCommand): Map<String, Any?> = when (cmd) {
        is PhoneCommand.Status, is PhoneCommand.Location -> {
            sendStatus(phoneId, force = true)
            PhoneMessages.ack(cmd.id, true, "")
        }
        is PhoneCommand.Cameras -> {
            val list = withContext(Dispatchers.IO) { cameraOptions() }
            reply(phoneId, PhoneMessages.typed("cameras", "list" to list.map { mapOf("key" to it.key, "label" to it.label, "available" to it.available, "note" to it.note) }))
            PhoneMessages.ack(cmd.id, true, "")
        }
        is PhoneCommand.CameraStart -> {
            val (ok, msg) = startCamera(cmd.camera)
            broadcastSession()
            PhoneMessages.ack(cmd.id, ok, msg)
        }
        is PhoneCommand.CameraStop -> {
            stopCamera()
            broadcastSession()
            PhoneMessages.ack(cmd.id, true, "Kamera durduruldu")
        }
        is PhoneCommand.Snapshot -> snapshot(phoneId, cmd.id)
        is PhoneCommand.SentrySet -> {
            val (ok, msg) = setSentry(cmd.on)
            sendStatusToAllForce()
            PhoneMessages.ack(cmd.id, ok, msg)
        }
        is PhoneCommand.SentryEvents -> {
            val list = c.dashcamCoordinator.events.value.take(30).map { e ->
                mapOf(
                    "id" to e.id, "time" to e.timeMs, "kind" to e.kind.key,
                    "title" to e.labels.joinToString(" · ") { it.label }.ifEmpty { e.kind.label },
                    "note" to e.note, "camera" to e.cameraId, "hasImage" to (e.snapshot != null),
                )
            }
            reply(phoneId, PhoneMessages.typed("events", "list" to list))
            PhoneMessages.ack(cmd.id, true, "")
        }
        is PhoneCommand.SentryImage -> {
            val ev = c.dashcamCoordinator.events.value.firstOrNull { it.id == cmd.eventId }
            val snap = ev?.snapshot
            val bytes = snap?.let { s -> withContext(Dispatchers.IO) { c.dashcamCoordinator.store.readBytes(s, PhoneMessages.MAX_BLOB_BYTES) } }
            if (bytes == null) PhoneMessages.ack(cmd.id, false, "Olay görüntüsü bulunamadı")
            else { sendBlob(phoneId, cmd.id, "image/jpeg", bytes); PhoneMessages.ack(cmd.id, true, "") }
        }
        is PhoneCommand.Talk -> audio(cmd.id, talk = cmd.on, listen = null)
        is PhoneCommand.Listen -> audio(cmd.id, talk = null, listen = cmd.on)
        is PhoneCommand.Comfort -> {
            // Ana anahtar ve tüm koşullar ComfortController → ComfortControlPolicy'de (REMOTE kaynağıyla) yeniden denetlenir.
            val r = c.comfort.send(cmd.command, ComfortOrigin.REMOTE)
            scope.launch { delay(1_500); sendStatusToAllForce() }
            PhoneMessages.ack(cmd.id, r.ok, "${r.kind}: ${r.detail}")
        }
        is PhoneCommand.Trips -> {
            val list = c.tripComputer.trips.value.take(10).map { t ->
                mapOf(
                    "startMs" to t.startMs, "durationMs" to t.durationMs, "distanceKm" to t.distanceKm,
                    "kwhPer100" to t.consumptionKwhPer100, "score" to t.score,
                )
            }
            reply(phoneId, PhoneMessages.typed("trips", "list" to list))
            PhoneMessages.ack(cmd.id, true, "")
        }
    }

    private fun sendStatusToAllForce() { lastStatusJson = null; sendStatusToAll() }

    private fun audio(id: String, talk: Boolean?, listen: Boolean?): Map<String, Any?> {
        val turningOn = talk == true || listen == true
        if (turningOn) {
            val d = audioDecision()
            if (!d.allowed) return PhoneMessages.ack(id, false, d.reason)
        }
        talk?.let { reduce(LinkEvent.Talk(it)) }
        listen?.let { reduce(LinkEvent.Listen(it)) }
        applyAudio()
        broadcastSession()
        val s = _snapshot.value
        return PhoneMessages.ack(id, true, when {
            talk == true -> "Hoparlör açık"
            listen == true -> "Araç mikrofonu açık"
            !s.talk && !s.listen -> "Ses kapalı"
            else -> ""
        })
    }

    private fun setSentry(on: Boolean): Pair<Boolean, String> {
        if (!on) {
            SentryForegroundService.stop(app)
            c.sentry.disarm()
            return true to "Nöbetçi kapatıldı"
        }
        if (c.sentry.armed.value) return true to "Nöbetçi zaten açık"
        // Android 12: arka plandan ön plan servisi başlatma reddedilebilir → yine de süreç yaşadıkça izle.
        if (runCatching { SentryForegroundService.start(app) }.isSuccess) return true to "Nöbetçi açıldı"
        return if (c.sentry.arm()) true to "Nöbetçi açıldı (uygulama açık kaldıkça izler)" else false to "İvmeölçer yok"
    }

    // ------------------------------------------------------------------ kamera

    private fun cameraOptions(): List<CamOpt> {
        val all = c.cameras.cameras()
        val byId = all.associateBy { it.id }
        val assign = runCatching { SurroundStore(app).loadAssignment() }.getOrDefault(emptyMap())
        val used = HashSet<String>()
        val positions = SurroundPosition.entries.map { pos ->
            val ref = assign[pos]
            var id = ref?.cameraId
            if (id == null && pos == SurroundPosition.FRONT) id = runCatching { CarLinkCaptures.frontCameraId(app, c.cameras)?.first }.getOrNull()
            val info = id?.let { byId[it] }
            val physical = ref?.physicalId != null
            if (info != null && !physical) used += info.id
            CamOpt(
                key = pos.key, label = pos.label, cameraId = info?.id, sensorOrientation = info?.sensorOrientation ?: 0,
                available = info != null && !physical,
                note = when {
                    physical -> "Fiziksel alt kamera uzaktan desteklenmiyor"
                    info == null -> "Eşlenmedi (Araç → 360° Görüş → kamera eşleme)"
                    else -> null
                },
            )
        }
        val extra = all.filter { it.id !in used }.map { CamOpt("id:${it.id}", it.label, it.id, it.sensorOrientation, true, null) }
        return positions + extra
    }

    private suspend fun startCamera(key: String): Pair<Boolean, String> {
        val opt = withContext(Dispatchers.IO) { cameraOptions() }.firstOrNull { it.key == key }
        val id = opt?.cameraId
        if (opt == null || id == null || !opt.available) return false to (opt?.note ?: "Bu kamera araçta erişilebilir değil")
        val st = c.dashcam.state.value
        val mine = c.dashcam.isOwnedBy(cameraToken)
        val onScreen = !mine && (st is DashcamState.Previewing || st is DashcamState.Recording) && !st.isBackground
        if (onScreen) return false to "Kamera şu an araç ekranında kullanımda (AR / 360° / kör nokta). Ekrandaki görünüm kapanınca yeniden deneyin."
        val tookOver = !mine && st.isBackground
        rtc.feed.rotationDeg = CameraRotationStore(app).get(id, opt.sensorOrientation)
        cameraStartedAtMs = android.os.SystemClock.elapsedRealtime()
        c.dashcam.startHeadless(id, record = false, preferHevc = false, by = cameraToken, analyzer = rtc.feed)
        reduce(LinkEvent.CameraStarted(key))
        cameraNote = if (tookOver) "Nöbetçi/dashcam bu kamerayı izleme süresince devretti; kayıt aynı kamerada sürer, YZ algısı duraklar" else null
        return true to "Kamera açıldı: ${opt.label}"
    }

    private fun stopCamera() {
        rtc.feed.cancelSnapshot()
        if (c.dashcam.isOwnedBy(cameraToken)) c.dashcam.stopIfOwner(cameraToken)
        if (_snapshot.value.cameraKey != null) reduce(LinkEvent.CameraStopped)
        cameraNote = null
    }

    private suspend fun snapshot(phoneId: String, id: String): Map<String, Any?> {
        val live = _snapshot.value.cameraLive && c.dashcam.isOwnedBy(cameraToken)
        val bytes: ByteArray? = if (live) {
            withTimeoutOrNull(5_000) {
                suspendCancellableCoroutine<ByteArray?> { cont ->
                    rtc.feed.requestSnapshot { b -> if (cont.isActive) cont.resume(b) }
                    cont.invokeOnCancellation { rtc.feed.cancelSnapshot() }
                }
            }
        } else {
            val cap = CarLinkCaptures.frontCamera(app, c.dashcam, c.cameras, null, cameraToken)
            cap.bytes ?: return PhoneMessages.ack(id, false, cap.error ?: "Görüntü alınamadı")
        }
        if (bytes == null || bytes.size > PhoneMessages.MAX_BLOB_BYTES) return PhoneMessages.ack(id, false, "Görüntü alınamadı")
        sendBlob(phoneId, id, "image/jpeg", bytes)
        return PhoneMessages.ack(id, true, "")
    }

    companion object { private const val TAG = "PhoneLink" }
}
