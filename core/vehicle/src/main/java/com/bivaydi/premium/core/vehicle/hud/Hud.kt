package com.bivaydi.premium.core.vehicle.hud

import android.content.Context
import android.content.Intent

enum class Maneuver { STRAIGHT, LEFT, RIGHT, SLIGHT_LEFT, SLIGHT_RIGHT, SHARP_LEFT, SHARP_RIGHT, UTURN, ROUNDABOUT, ARRIVE }

data class HudInstruction(
    val maneuver: Maneuver,
    val distanceMeters: Int,
    val street: String,
    val roundaboutExit: Int? = null,
)

/**
 * DiPlay `BYD_NAVIGATION.md`: sokak adı, kurulu HAL'in UTF-16LE parça protokolüyle
 * en fazla 48 UTF-16 birimlik parçalar hâlinde gönderilir; vekil (surrogate) çift bölünmez.
 */
object HudTextChunker {
    const val MAX_UNITS = 48

    fun chunk(text: String, maxUnits: Int = MAX_UNITS): List<String> {
        require(maxUnits >= 2)
        if (text.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            var end = minOf(start + maxUnits, text.length)
            if (end < text.length && Character.isHighSurrogate(text[end - 1])) end--
            out += text.substring(start, end)
            start = end
        }
        return out
    }

    fun toUtf16Le(s: String): ByteArray = s.toByteArray(Charsets.UTF_16LE)
}

/**
 * BYD HUD navigasyon paketi (deneysel). Biçim: DiPlay'in yayımladığı belgeler/kaynaktan çıkarılan
 * olgular (özellik kimlikleri, kayıt düzeni); bu proje için ayrıca yazıldı.
 * Her kayıt: 4 bayt özellik + 1 bayt uzunluk + değer. Yalnız HUD'un ok/mesafe/sokak alanları.
 */
object BydHudPackets {
    const val START = "43,E0,00,3A,01,02"
    const val CLEAR = "43,E0,00,3A,01,01"
    private const val FEATURE_DISTANCE = 0x43F01018
    private const val FEATURE_TURN = 0x43F01010
    private const val FEATURE_TURN_2 = 0x43F01030
    private const val FEATURE_TEXT_BASE = 0x43FA1008
    const val MAX_DISTANCE = 16_777_214

    /** Manevra → gösterge ikon kodu. Bilinmeyen manevra için null (yanlış ok gösterilmez). */
    fun turnCode(m: Maneuver, roundaboutExit: Int?): Int? = when (m) {
        Maneuver.LEFT -> 1
        Maneuver.RIGHT -> 2
        Maneuver.SLIGHT_LEFT -> 3
        Maneuver.SLIGHT_RIGHT -> 5
        Maneuver.SHARP_LEFT -> 7
        Maneuver.SHARP_RIGHT -> 8
        Maneuver.UTURN -> 9
        Maneuver.STRAIGHT -> 11
        Maneuver.ARRIVE -> 48
        Maneuver.ROUNDABOUT -> if (roundaboutExit != null && roundaboutExit in 1..10) roundaboutExit + 24 else 13
    }

    fun guidance(ins: HudInstruction): String? {
        val code = turnCode(ins.maneuver, ins.roundaboutExit) ?: return null
        if (ins.distanceMeters !in 0..MAX_DISTANCE) return null
        val records = record(FEATURE_DISTANCE, ins.distanceMeters) + record(FEATURE_TURN, code) + record(FEATURE_TURN_2, code)
        val road = ins.street.takeIf { it.isNotBlank() }?.let { "," + text(it) } ?: ""
        return hex(records) + road
    }

    /** Sokak adı: UTF-16LE, en fazla 48 birim, boşluklar teke indirilir; 7 baytlık içerik parçaları. */
    fun text(value: String): String {
        val sb = StringBuilder()
        var lastSpace = false
        var i = 0
        while (i < value.length && sb.length < 48) {
            val c = value[i++]
            when {
                Character.isHighSurrogate(c) -> if (i < value.length && Character.isLowSurrogate(value[i]) && sb.length <= 46) {
                    sb.append(c).append(value[i++]); lastSpace = false
                } else if (i < value.length && Character.isLowSurrogate(value[i])) i++
                Character.isLowSurrogate(c) -> Unit
                c.isWhitespace() || Character.isISOControl(c) -> { if (!lastSpace) sb.append(' '); lastSpace = true }
                else -> { sb.append(c); lastSpace = false }
            }
        }
        val clean = sb.toString().trim().ifEmpty { " " }
        val bytes = clean.toByteArray(Charsets.UTF_16LE)
        val payloadLen = bytes.size + 2
        val content = ByteArray((payloadLen + 6) / 7 * 7) { 0xFF.toByte() }
        content[0] = bytes.size.toByte()
        System.arraycopy(bytes, 0, content, 1, bytes.size)
        content[bytes.size + 1] = bytes.fold(0) { acc, b -> acc + (b.toInt() and 0xFF) }.toByte()
        val out = java.io.ByteArrayOutputStream()
        for (part in 0 until content.size / 7) {
            val feature = FEATURE_TEXT_BASE + (part shl 12)
            out.write(int32(feature))
            out.write(8)
            out.write((feature ushr 12) and 0xFF)
            out.write(content, part * 7, 7)
        }
        return hex(out.toByteArray())
    }

    private fun int32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
    private fun record(feature: Int, value: Int) = int32(feature) + byteArrayOf(4) + int32(value)
    private fun hex(b: ByteArray) = b.joinToString(",") { "%02X".format(it.toInt() and 0xFF) }
}

/**
 * Aracın kendi ön cam HUD'una navigasyon (DENEYSEL, kullanıcı onaylı istisna — CLAUDE.md).
 *
 * Yöntem: BYD'nin `com.byd.clusterdebug` alıcısına (`BroadcastReceiverCAN`) `byd.hud.NAVIGATION`
 * yayını, `normal` extra'sında paket. Alıcı bu kayıtları aracın iç ağına (CAN) yazar; bu yüzden:
 *  - varsayılan KAPALI, yalnız kullanıcı açarsa;
 *  - yalnız HUD ok/mesafe/sokak alanları ([BydHudPackets]); başka özellik gönderilmez;
 *  - en fazla ~4/sn, aynı paket en fazla saniyede bir (canlı tutma);
 *  - rota bitince/kapatınca CLEAR; uygulama çökerse bir sonraki açılışta CLEAR (kalıcı işaret).
 * DiPlay bu yolu yalnız DiLink 5.1 / Android 13, build 20260722'de doğrulamıştır; diğer yazılımlarda denenmemiştir.
 */
class HudBroadcaster(private val context: Context) {

    companion object {
        const val ACTION = "byd.hud.NAVIGATION"
        const val TARGET_PACKAGE = "com.byd.clusterdebug"
        const val TARGET_CLASS = "com.byd.clusterdebug.BroadcastReceiverCAN"
        private const val MIN_INTERVAL_MS = 250L
        private const val KEEPALIVE_MS = 1_000L
    }

    sealed interface SendResult {
        data object Sent : SendResult
        data object Skipped : SendResult
        data object NotConfigured : SendResult
        data object ReceiverMissing : SendResult
        data class Failed(val message: String) : SendResult
    }

    private val prefs = context.getSharedPreferences("bivaydi_hud", Context.MODE_PRIVATE)
    private var showing = prefs.getBoolean("pending_clear", false)
    private var lastPacket: String? = null
    private var lastSendMs = 0L
    /** Test talimatı birkaç saniye ekranda kalsın diye otomatik temizlemeyi erteler. */
    @Volatile private var holdUntilMs = 0L

    fun isReceiverInstalled(): Boolean = runCatching {
        context.packageManager.getPackageInfo(TARGET_PACKAGE, 0); true
    }.getOrDefault(false)

    /**
     * Alıcının ayrıntılı durumu (yalnız PackageManager sorgusu; hiçbir şey gönderilmez): paket, alıcı sınıfı,
     * dışa açıklık, istenen izin. Gönderim kuralını değiştirmez.
     */
    fun receiverCheck(): HudReceiverCheck = runCatching {
        val pm = context.packageManager
        try {
            pm.getPackageInfo(TARGET_PACKAGE, 0)
        } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
            return@runCatching HudReceiverCheck(HudReceiverStatus.PACKAGE_MISSING)
        }
        val info = try {
            @Suppress("DEPRECATION")
            pm.getReceiverInfo(
                android.content.ComponentName(TARGET_PACKAGE, TARGET_CLASS),
                android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS,
            )
        } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
            return@runCatching HudReceiverCheck(HudReceiverStatus.RECEIVER_MISSING)
        }
        val perm = info.permission
        when {
            !info.enabled -> HudReceiverCheck(HudReceiverStatus.DISABLED)
            !info.exported -> HudReceiverCheck(HudReceiverStatus.NOT_EXPORTED)
            perm != null && context.checkSelfPermission(perm) != android.content.pm.PackageManager.PERMISSION_GRANTED ->
                HudReceiverCheck(HudReceiverStatus.PERMISSION_REQUIRED, perm)
            else -> HudReceiverCheck(HudReceiverStatus.OK)
        }
    }.getOrDefault(HudReceiverCheck(HudReceiverStatus.PACKAGE_MISSING))

    /** Ayarlar ekranı için: alıcı sürümü ve araç yazılımı. */
    fun diagnostics(): String = buildString {
        val v = runCatching {
            val pi = context.packageManager.getPackageInfo(TARGET_PACKAGE, 0)
            if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toString() else pi.versionCode.toString()
        }.getOrNull()
        append(if (v != null) "Alıcı kurulu (sürüm $v)" else "Alıcı bulunamadı")
        append(" · Yazılım ").append(android.os.Build.DISPLAY)
    }

    private fun dispatch(packet: String) {
        val intent = Intent(ACTION)
            .setComponent(android.content.ComponentName(TARGET_PACKAGE, TARGET_CLASS))
            .putExtra("normal", packet)
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        context.sendBroadcast(intent)
    }

    /** Talimatı gönderir (gerekirse önce START). [force]: test düğmesi için hız sınırını yok say. */
    @Synchronized
    fun send(instruction: HudInstruction, force: Boolean = false): SendResult {
        if (!isReceiverInstalled()) return SendResult.ReceiverMissing
        val packet = BydHudPackets.guidance(instruction) ?: return SendResult.NotConfigured
        val now = System.currentTimeMillis()
        if (!force && now - lastSendMs < MIN_INTERVAL_MS) return SendResult.Skipped
        if (!force && packet == lastPacket && now - lastSendMs < KEEPALIVE_MS) return SendResult.Skipped
        return runCatching {
            if (!showing) {
                prefs.edit().putBoolean("pending_clear", true).commit()
                showing = true
                dispatch(BydHudPackets.START)
            }
            dispatch(packet)
            lastPacket = packet
            lastSendMs = now
            if (force) holdUntilMs = now + 8_000
            SendResult.Sent
        }.getOrElse { SendResult.Failed(it.message ?: it.javaClass.simpleName) }
    }

    /** HUD'u temizler (gösteriliyorsa ya da önceki oturumdan kalmışsa). */
    @Synchronized
    fun clear(force: Boolean = false) {
        if (!showing) return
        if (!force && System.currentTimeMillis() < holdUntilMs) return
        runCatching { if (isReceiverInstalled()) dispatch(BydHudPackets.CLEAR) }
        prefs.edit().putBoolean("pending_clear", false).apply()
        showing = false
        lastPacket = null
        lastSendMs = 0L
    }
}
