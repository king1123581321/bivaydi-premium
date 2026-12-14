package com.bivaydi.premium.link

import com.bivaydi.premium.core.vehicle.control.ComfortVehicleContext
import com.bivaydi.premium.core.vehicle.model.Gear
import kotlin.math.min

/** Telefon bağlantısının aşaması (sunucuya WebSocket). P2P eşler bundan bağımsız sürebilir. */
enum class LinkPhase(val label: String) {
    OFF("Kapalı"),
    NOT_CONFIGURED("Sunucu adresi girilmedi"),
    REGISTERING("Sunucuya kaydediliyor"),
    CONNECTING("Bağlanıyor"),
    ONLINE("Çevrimiçi"),
    BACKOFF("Yeniden bağlanacak"),
    AUTH_FAILED("Sunucu bu aracı tanımıyor"),
}

/** Oturum anlık görüntüsü (saf, değişmez). */
data class LinkSnapshot(
    val phase: LinkPhase = LinkPhase.OFF,
    /** Veri kanalı açık telefonlar (P2P). */
    val peers: Set<String> = emptySet(),
    val cameraKey: String? = null,
    val talk: Boolean = false,
    val listen: Boolean = false,
    val attempt: Int = 0,
    val lastError: String? = null,
) {
    val remoteActive: Boolean get() = peers.isNotEmpty()
    val cameraLive: Boolean get() = remoteActive && cameraKey != null
    /** Sunucuya bağlanmaya çalışmalı mı. */
    val wantsSocket: Boolean get() = phase == LinkPhase.CONNECTING || phase == LinkPhase.ONLINE || phase == LinkPhase.BACKOFF || phase == LinkPhase.REGISTERING
}

sealed interface LinkEvent {
    data class Enable(val configured: Boolean) : LinkEvent
    object Disable : LinkEvent
    object Registering : LinkEvent
    object SocketOpening : LinkEvent
    object AuthOk : LinkEvent
    data class AuthFailed(val reason: String) : LinkEvent
    data class SocketClosed(val reason: String?) : LinkEvent
    data class PeerUp(val phoneId: String) : LinkEvent
    data class PeerDown(val phoneId: String) : LinkEvent
    /** Telefonun eşleşmesi iptal edildi: o eş hemen düşer. */
    data class PhoneRevoked(val phoneId: String) : LinkEvent
    data class CameraStarted(val key: String) : LinkEvent
    object CameraStopped : LinkEvent
    data class Talk(val on: Boolean) : LinkEvent
    data class Listen(val on: Boolean) : LinkEvent
    /** Ses koşulu kalktı (P'den çıkıldı vb.): iki yönlü ses kapanır. */
    object AudioRevoked : LinkEvent
}

/**
 * Oturum durum makinesi (saf; birim testli). Kurallar:
 *  - Kapatınca her şey (eşler, kamera, ses) sıfırlanır.
 *  - Kamera/ses yalnız en az bir eş bağlıyken açılabilir; son eş düşünce kamera ve ses kendiliğinden kapanır.
 *  - Kimlik reddi (AUTH_FAILED) kendiliğinden yeniden denenmez; kullanıcı yeniden kaydeder.
 *  - Sunucu bağlantısı koparsa (BACKOFF) açık P2P eşler sürer (medya sunucudan geçmez).
 */
object LinkStateMachine {
    fun reduce(s: LinkSnapshot, e: LinkEvent): LinkSnapshot = when (e) {
        is LinkEvent.Enable -> if (e.configured) LinkSnapshot(phase = LinkPhase.CONNECTING) else LinkSnapshot(phase = LinkPhase.NOT_CONFIGURED)
        LinkEvent.Disable -> LinkSnapshot(phase = LinkPhase.OFF)
        LinkEvent.Registering -> if (s.phase.active()) s.copy(phase = LinkPhase.REGISTERING, lastError = null) else s
        LinkEvent.SocketOpening -> if (s.phase.active()) s.copy(phase = LinkPhase.CONNECTING) else s
        LinkEvent.AuthOk -> if (s.phase.active()) s.copy(phase = LinkPhase.ONLINE, attempt = 0, lastError = null) else s
        is LinkEvent.AuthFailed -> if (s.phase.active()) clearMedia(s.copy(phase = LinkPhase.AUTH_FAILED, peers = emptySet(), lastError = e.reason)) else s
        is LinkEvent.SocketClosed -> if (s.phase.active()) s.copy(phase = LinkPhase.BACKOFF, attempt = s.attempt + 1, lastError = e.reason ?: s.lastError) else s
        is LinkEvent.PeerUp -> if (s.phase == LinkPhase.OFF || s.phase == LinkPhase.AUTH_FAILED) s else s.copy(peers = s.peers + e.phoneId)
        is LinkEvent.PeerDown -> dropPeer(s, e.phoneId)
        is LinkEvent.PhoneRevoked -> dropPeer(s, e.phoneId)
        is LinkEvent.CameraStarted -> if (s.remoteActive) s.copy(cameraKey = e.key) else s
        LinkEvent.CameraStopped -> s.copy(cameraKey = null)
        is LinkEvent.Talk -> if (s.remoteActive || !e.on) s.copy(talk = e.on) else s
        is LinkEvent.Listen -> if (s.remoteActive || !e.on) s.copy(listen = e.on) else s
        LinkEvent.AudioRevoked -> s.copy(talk = false, listen = false)
    }

    private fun LinkPhase.active() = this != LinkPhase.OFF && this != LinkPhase.NOT_CONFIGURED && this != LinkPhase.AUTH_FAILED

    private fun dropPeer(s: LinkSnapshot, id: String): LinkSnapshot {
        val peers = s.peers - id
        val next = s.copy(peers = peers)
        return if (peers.isEmpty()) clearMedia(next) else next
    }

    private fun clearMedia(s: LinkSnapshot) = s.copy(cameraKey = null, talk = false, listen = false)
}

/** Araç ekranındaki görünür rozet metni (gizli izleme yok). Eş yoksa null. */
object PhoneLinkBadge {
    fun text(s: LinkSnapshot): String? {
        if (!s.remoteActive) return null
        val parts = mutableListOf("Telefon bağlı")
        if (s.cameraLive) parts += "kamera izleniyor"
        if (s.listen) parts += "mikrofon açık"
        if (s.talk) parts += "telefon konuşuyor"
        return parts.joinToString(" · ")
    }
}

/** Yeniden bağlanma gecikmesi: 1, 2, 4 … 60 sn (+ en çok 1 sn titreşim). */
object ReconnectBackoff {
    const val MAX_MS = 60_000L
    fun delayMs(attempt: Int, jitter01: Double): Long {
        val exp = min(attempt.coerceAtLeast(0), 6)
        val base = min(1_000L shl exp, MAX_MS)
        return base + (jitter01.coerceIn(0.0, 1.0) * 1_000).toLong()
    }
}

data class AudioDecision(val allowed: Boolean, val reason: String)

/**
 * İki yönlü ses kapısı: yalnız doğrulanmış P + duruş VE (uzak oturum açık ya da nöbetçi kurulu). Bilinmeyen vites/hız
 * "izin yok" sayılır. "Tüm sürüş kilitlerini kaldır" bu kuralı ETKİLEMEZ (ses sürüşte dikkat dağıtır, gizli dinleme olmamalı).
 */
object AudioGate {
    fun evaluate(v: ComfortVehicleContext, remoteActive: Boolean, sentryArmed: Boolean): AudioDecision = when {
        !remoteActive && !sentryArmed -> AudioDecision(false, "Uzak oturum ya da nöbetçi açık değil")
        v.gear == null -> AudioDecision(false, "Vites doğrulanamıyor; ses yalnız P'de")
        v.gear != Gear.P -> AudioDecision(false, "Ses yalnız araç P'deyken kullanılabilir")
        v.speedKmh == null -> AudioDecision(false, "Hız doğrulanamıyor; ses yalnız araç dururken")
        !v.stationary -> AudioDecision(false, "Araç hareket ediyor")
        else -> AudioDecision(true, "")
    }
}

/**
 * "Şarj bitti" olayı: yol bilgisayarının şarj günlüğüne YENİ bir oturum eklendiğinde bir kez. İlk gözlem yalnız taban
 * çizgisidir (uygulama açılışında eski oturum için bildirim gitmez).
 */
class ChargeWatcher {
    private var baselineSet = false
    private var lastEndMs: Long? = null

    /** [latestEndMs]: günlükteki en yeni oturumun bitişi (yoksa null). Yeni oturumsa true. */
    fun update(latestEndMs: Long?): Boolean {
        if (!baselineSet) { baselineSet = true; lastEndMs = latestEndMs; return false }
        if (latestEndMs == null) return false
        val prev = lastEndMs
        if (prev != null && latestEndMs <= prev) return false
        lastEndMs = latestEndMs
        return true
    }
}

/** Sunucu adresi (yalnız HTTPS köken) ve QR yükü. */
object LinkUrls {
    private val HOST = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")
    private val CODE = Regex("^\\d{6}$")

    /** "ornek.sslip.io" / "https://Ornek.sslip.io/" → "https://ornek.sslip.io"; http ya da bozuksa null. */
    fun normalizeOrigin(raw: String?): String? {
        var s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val lower = s.lowercase()
        s = when {
            lower.startsWith("https://") -> s.substring(8)
            "://" in s -> return null
            else -> s
        }
        val hostPort = s.substringBefore('/').substringBefore('#').substringBefore('?').lowercase()
        if ('@' in hostPort) return null
        val host = hostPort.substringBefore(':')
        val port = hostPort.substringAfter(':', "")
        if (!HOST.matches(host)) return null
        if (port.isEmpty() || port == "443") return "https://$host"
        val p = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        return "https://$host:$p"
    }

    fun webSocket(origin: String): String = "wss://" + origin.removePrefix("https://") + "/ws"

    /** QR içeriği: telefon kamerasıyla okutulunca PWA açılır ve kod hazır gelir. */
    fun pairingQr(origin: String, code: String): String? = if (CODE.matches(code)) "$origin/#pair=$code" else null
}
