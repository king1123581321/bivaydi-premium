package com.bivaydi.premium.carlink

import android.app.Application
import android.content.Context
import com.bivaydi.premium.AppContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/**
 * "Geliştiriciye Yaz": sahibin uygulama içinden geliştiriciye mesaj yazması (CarLink üzerinden).
 *
 * - Gizlilik: YALNIZ Uzaktan bağlantı açıkken gönderir ve yanıt yoklar (20 sn, ETag). Kapalıyken ağ isteği YOK.
 * - Mesajlar yerelde (SharedPreferences JSON, son 200). Gönderilen her mesajla taze status.json, istenirse de
 *   sohbet açılmadan önceki ekranın görüntüsü (yalnız bu uygulamanın penceresi) yüklenir.
 * - Yanıtlar uygulama içi şeritle bildirilir (sistem bildirimi / POST_NOTIFICATIONS YOK) ve istenirse düşük
 *   öncelikle sesli okunur: manevra anonsunu kesmez, manevra yakınken / Vale modunda okunmaz.
 */
class DevChatManager(app: Application, private val c: AppContainer) {

    /** Sohbet açılmadan önce alınan ekran görüntüsü (yalnız bellekte; gönderilene dek hiçbir yere gitmez). */
    class PendingShot(val bytes: ByteArray, val screen: String, val atMs: Long)

    enum class SendResult { OK, EMPTY, OFF, UNAVAILABLE, QUEUE_FAILED }

    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val link get() = c.carLink

    private val _messages = MutableStateFlow(DevChat.fromLocalJson(prefs.getString(KEY_MESSAGES, null)))
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()
    val unread: StateFlow<Int> = _messages.map { DevChat.unreadCount(it) }
        .stateIn(c.scope, SharingStarted.Eagerly, DevChat.unreadCount(_messages.value))

    private val _readAloud = MutableStateFlow(prefs.getBoolean(KEY_READ_ALOUD, true))
    /** "Yanıtları sesli oku" (varsayılan AÇIK). */
    val readAloud: StateFlow<Boolean> = _readAloud.asStateFlow()

    private val _pendingShot = MutableStateFlow<PendingShot?>(null)
    val pendingShot: StateFlow<PendingShot?> = _pendingShot.asStateFlow()
    private val _attachShot = MutableStateFlow(false)
    /** "Ekranı ekle": bekleyen görüntü gönderilecek mi. */
    val attachShot: StateFlow<Boolean> = _attachShot.asStateFlow()

    /** Uygulama içi şerit için son gelen yanıt (sohbet açıkken null kalır). */
    private val _banner = MutableStateFlow<ChatMessage?>(null)
    val banner: StateFlow<ChatMessage?> = _banner.asStateFlow()

    /** Sohbet ekranı açık mı (açıkken gelen yanıtlar hemen okunmuş sayılır). */
    @Volatile var chatVisible = false
        set(v) { field = v; if (v) { markAllRead(); _banner.value = null } }
    /** BivaydiRoot verir: manevraya yakın mı (≤400 m) — yakınsa yanıt okunmaz. */
    @Volatile var maneuverSoon: () -> Boolean = { false }
    /** Sohbet açılmadan önceki ekran (sekme kimliği). */
    @Volatile var originScreen: String? = null
        private set

    private val speech = ArrayDeque<Pair<String, Long>>()

    val available: Boolean get() = link.available
    private val outboxPath get() = CarLinkPaths.chatOutbox(link.deviceId)
    private val repliesPath get() = CarLinkPaths.chatReplies(link.deviceId)

    fun start() {
        // Taşıyıcı sonradan (uygulama içi bağlantı koduyla) da yapılandırılabilir: dinleyici her zaman kurulur.
        link.uploadListener = { path, bytes ->
            if (path == outboxPath) {
                val ids = DevChat.idsInOutbox(bytes.toString(Charsets.UTF_8))
                update { DevChat.markSent(it, ids) }
            }
        }
        c.scope.launch {
            link.state.map { it.enabled }.distinctUntilChanged().collectLatest { on ->
                if (!on) return@collectLatest
                // Bağlantı kapanınca kuyruk silinir: hâlâ "kuyrukta" olan mesajlar yeniden gönderilir.
                if (_messages.value.any { it.fromOwner && it.delivery == ChatDelivery.QUEUED }) enqueueOutbox()
                pollLoop()
            }
        }
        c.scope.launch { speechLoop() }
    }

    fun setReadAloud(on: Boolean) {
        prefs.edit().putBoolean(KEY_READ_ALOUD, on).apply()
        _readAloud.value = on
        if (!on) synchronized(speech) { speech.clear() }
    }

    fun setAttachShot(on: Boolean) { _attachShot.value = on && _pendingShot.value != null }

    fun removePendingShot() { _pendingShot.value = null; _attachShot.value = false }

    fun dismissBanner() { _banner.value = null }

    fun markAllRead() = update { DevChat.markAllRead(it) }

    /**
     * Sohbeti açmadan ÖNCE çağrılır: o anki ekranı (yalnız bu uygulamanın penceresi) yerelde bekleyen eke alır.
     * En çok ~1,5 sn sürer; başarısızsa ek olmadan açılır.
     */
    suspend fun prepareFrom(screen: String) {
        originScreen = DevChat.sanitizeScreen(screen)
        if (!link.available) return
        val cap = withTimeoutOrNull(1_500L) { runCatching { link.captureAppScreen() }.getOrNull() }
        val bytes = cap?.bytes
        if (bytes != null) {
            _pendingShot.value = PendingShot(bytes, originScreen ?: "app", System.currentTimeMillis())
            _attachShot.value = true
        }
    }

    /** Mesajı yerelde kaydeder ve (bağlantı açıksa) ekran + durum + outbox'ı kuyruğa ekler. */
    fun send(raw: String): SendResult {
        val text = DevChat.cleanText(raw)
        if (text.isEmpty()) return SendResult.EMPTY
        if (!link.available) return SendResult.UNAVAILABLE
        if (!link.state.value.enabled) return SendResult.OFF
        val ts = System.currentTimeMillis()
        val id = DevChat.newOwnerId(ts, (1..4).map { ALPHABET[Random.nextInt(ALPHABET.length)] }.joinToString(""))
        val shot = _pendingShot.value?.takeIf { _attachShot.value }
        var shotPath: String? = null
        if (shot != null) {
            val path = CarLinkPaths.screen(link.deviceId, ts, "chat-${shot.screen}")
            if (link.enqueueFile(path, shot.bytes, "chat screenshot")) shotPath = path
        }
        link.uploadStatusSoon()
        val msg = ChatMessage(
            id = id, ts = ts, text = text, fromOwner = true, attachScreenshot = shotPath != null, screenshotPath = shotPath,
            screenName = originScreen ?: shot?.screen, delivery = ChatDelivery.QUEUED,
        )
        update { DevChat.trim(it + msg) }
        removePendingShot()
        return if (enqueueOutbox()) SendResult.OK else SendResult.QUEUE_FAILED
    }

    private fun enqueueOutbox(): Boolean =
        link.enqueueFile(outboxPath, DevChat.outboxJson(_messages.value).toByteArray(Charsets.UTF_8), "chat outbox")

    private suspend fun pollLoop() {
        var etag = prefs.getString(KEY_ETAG, null)
        while (kotlin.coroutines.coroutineContext.isActive) {
            val r = link.fetchText(repliesPath, etag)
            if (r != null && r.code == 200 && r.body != null) {
                etag = r.etag
                prefs.edit().putString(KEY_ETAG, etag).apply()
                onReplies(r.body)
            }
            delay(CarLinkSessionPolicy.POLL_INTERVAL_MS)
        }
    }

    private fun onReplies(body: String) {
        val incoming = DevChat.parseReplies(body, System.currentTimeMillis())
        if (incoming.isEmpty()) return
        var added: List<ChatMessage> = emptyList()
        update { local ->
            val r = DevChat.merge(local, incoming)
            added = r.added
            if (chatVisible) DevChat.markAllRead(r.messages) else r.messages
        }
        if (added.isEmpty()) return
        if (!chatVisible && !c.modes.valet.value) _banner.value = added.last()
        if (_readAloud.value) {
            val now = System.currentTimeMillis()
            synchronized(speech) {
                added.forEach { speech.addLast(("Geliştiriciden yanıt: " + it.text.take(400)) to now) }
                while (speech.size > 5) speech.removeFirst()
            }
        }
    }

    /** Düşük öncelikli okuma: TTS boşken, manevra yakın değilken, Vale kapalıyken; 5 dk içinde okunamayan atılır. */
    private suspend fun speechLoop() {
        while (kotlin.coroutines.coroutineContext.isActive) {
            delay(3_000)
            val next = synchronized(speech) {
                val now = System.currentTimeMillis()
                while (speech.isNotEmpty() && now - speech.first().second > 5 * 60_000L) speech.removeFirst()
                speech.firstOrNull()
            } ?: continue
            if (!_readAloud.value || c.modes.valet.value) { synchronized(speech) { speech.clear() }; continue }
            val busy = try { maneuverSoon() } catch (e: CancellationException) { throw e } catch (e: Exception) { false }
            if (busy) continue
            if (c.voice.speakLowPriority(next.first)) synchronized(speech) { if (speech.firstOrNull() === next) speech.removeFirst() }
        }
    }

    private fun update(f: (List<ChatMessage>) -> List<ChatMessage>) {
        val before = _messages.value
        _messages.update(f)
        val after = _messages.value
        if (after != before) prefs.edit().putString(KEY_MESSAGES, DevChat.toLocalJson(after)).apply()
    }

    private companion object {
        const val PREFS = "bivaydi_devchat"
        const val KEY_MESSAGES = "messages"
        const val KEY_ETAG = "replies_etag"
        const val KEY_READ_ALOUD = "read_aloud"
        const val ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"
    }
}
