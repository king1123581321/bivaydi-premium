package com.bivaydi.premium.link

import com.bivaydi.premium.core.vehicle.control.ComfortCommand
import com.bivaydi.premium.core.vehicle.control.ComfortCommandCodec
import com.bivaydi.premium.core.vehicle.control.ComfortControlPolicy
import com.bivaydi.premium.core.vehicle.control.DrivingDynamicsFilter

/**
 * Telefon → araç komutları (P2P veri kanalı "ctl", JSON). KAPALI BEYAZ LİSTE: aşağıdaki dışında hiçbir komut yoktur.
 * Sürüş dinamiği (direksiyon, fren, gaz, vites, sürüş modu, rejenerasyon, ADAS, ham CAN) komutu YOKTUR ve eklenmez;
 * öyle bir ad gelirse açıklayıcı ret döner. Konfor yalnız klima alt kümesi; ComfortController/ComfortControlPolicy
 * araçta YENİDEN denetler (ana anahtar kapalıysa uzaktan da hiçbir şey gitmez).
 * Saf (Android'siz, org.json'suz): JSON → Map dönüşümü [PhoneLinkJson]'da.
 */
sealed interface PhoneCommand {
    val id: String

    data class Status(override val id: String) : PhoneCommand
    data class Cameras(override val id: String) : PhoneCommand
    /** [camera]: "front" | "rear" | "left" | "right" | "id:<Camera2 kimliği>". */
    data class CameraStart(override val id: String, val camera: String) : PhoneCommand
    data class CameraStop(override val id: String) : PhoneCommand
    data class Snapshot(override val id: String) : PhoneCommand
    data class SentrySet(override val id: String, val on: Boolean) : PhoneCommand
    data class SentryEvents(override val id: String) : PhoneCommand
    data class SentryImage(override val id: String, val eventId: String) : PhoneCommand
    /** Telefon mikrofonu → araç hoparlörü. */
    data class Talk(override val id: String, val on: Boolean) : PhoneCommand
    /** Araç mikrofonu → telefon. */
    data class Listen(override val id: String, val on: Boolean) : PhoneCommand
    data class Comfort(override val id: String, val command: ComfortCommand) : PhoneCommand
    data class Location(override val id: String) : PhoneCommand
    data class Trips(override val id: String) : PhoneCommand
}

sealed interface PhoneCommandResult {
    data class Ok(val command: PhoneCommand) : PhoneCommandResult
    data class Rejected(val id: String?, val reason: String, val drivingDynamics: Boolean = false) : PhoneCommandResult
}

object PhoneCommandParser {
    val COMMANDS: Set<String> = setOf(
        "status", "cameras", "camera.start", "camera.stop", "snapshot", "sentry.set", "sentry.events", "sentry.image",
        "talk", "listen", "comfort", "location", "trips",
    )

    /** Telefondan kabul edilen konfor komut adları (ComfortCommandCodec adları). */
    val REMOTE_COMFORT: Set<String> = setOf("climate_power", "climate_temp", "climate_temp_step", "ac")

    val CAMERA_POSITIONS: List<String> = listOf("front", "rear", "left", "right")

    private val ID = Regex("^[A-Za-z0-9_-]{1,16}$")
    private val CAMERA_ID = Regex("^id:[A-Za-z0-9_./-]{1,32}$")
    private val EVENT_ID = Regex("^[A-Za-z0-9_-]{1,40}$")

    private fun bool(m: Map<String, Any?>, k: String): Boolean? = m[k] as? Boolean

    fun parse(m: Map<String, Any?>): PhoneCommandResult {
        val id = (m["id"] as? String)?.takeIf { ID.matches(it) }
            ?: return PhoneCommandResult.Rejected(null, "Geçersiz istek kimliği")
        val name = (m["cmd"] as? String)?.trim()
            ?: return PhoneCommandResult.Rejected(id, "Komut adı yok")
        if (name !in COMMANDS) {
            return if (DrivingDynamicsFilter.isDrivingDynamics(name)) {
                PhoneCommandResult.Rejected(id, "\"${name.take(40)}\" sürüş dinamiği komutudur; hiçbir koşulda gönderilmez", drivingDynamics = true)
            } else PhoneCommandResult.Rejected(id, "Bilinmeyen komut")
        }
        val cmd: PhoneCommand = when (name) {
            "status" -> PhoneCommand.Status(id)
            "cameras" -> PhoneCommand.Cameras(id)
            "camera.start" -> {
                val cam = (m["camera"] as? String)?.trim()
                    ?: return PhoneCommandResult.Rejected(id, "Kamera seçilmedi")
                if (cam !in CAMERA_POSITIONS && !CAMERA_ID.matches(cam)) return PhoneCommandResult.Rejected(id, "Geçersiz kamera")
                PhoneCommand.CameraStart(id, cam)
            }
            "camera.stop" -> PhoneCommand.CameraStop(id)
            "snapshot" -> PhoneCommand.Snapshot(id)
            "sentry.set" -> PhoneCommand.SentrySet(id, bool(m, "on") ?: return PhoneCommandResult.Rejected(id, "on: true/false"))
            "sentry.events" -> PhoneCommand.SentryEvents(id)
            "sentry.image" -> {
                val ev = (m["event"] as? String)?.takeIf { EVENT_ID.matches(it) }
                    ?: return PhoneCommandResult.Rejected(id, "Geçersiz olay")
                PhoneCommand.SentryImage(id, ev)
            }
            "talk" -> PhoneCommand.Talk(id, bool(m, "on") ?: return PhoneCommandResult.Rejected(id, "on: true/false"))
            "listen" -> PhoneCommand.Listen(id, bool(m, "on") ?: return PhoneCommandResult.Rejected(id, "on: true/false"))
            "comfort" -> return parseComfort(id, m)
            "location" -> PhoneCommand.Location(id)
            "trips" -> PhoneCommand.Trips(id)
            else -> return PhoneCommandResult.Rejected(id, "Bilinmeyen komut")
        }
        return PhoneCommandResult.Ok(cmd)
    }

    private fun parseComfort(id: String, m: Map<String, Any?>): PhoneCommandResult {
        val raw = (m["command"] as? String)?.trim().orEmpty()
        val norm = DrivingDynamicsFilter.normalize(raw)
        if (DrivingDynamicsFilter.isDrivingDynamics(norm)) {
            return PhoneCommandResult.Rejected(id, "Sürüş dinamiği komutu; hiçbir koşulda gönderilmez", drivingDynamics = true)
        }
        if (norm !in REMOTE_COMFORT) return PhoneCommandResult.Rejected(id, "Telefondan yalnız klima komutları (aç/kapa, sıcaklık, A/C)")
        return when (val d = ComfortCommandCodec.decode(m)) {
            is ComfortCommandCodec.Decoded.Error -> PhoneCommandResult.Rejected(id, d.message, d.drivingDynamics)
            is ComfortCommandCodec.Decoded.Ok -> {
                // Çift güvence: çözülen komutun özelliği politikanın uzak listesinde olmalı.
                if (d.command.feature !in ComfortControlPolicy.REMOTE_ALLOWED) PhoneCommandResult.Rejected(id, "Telefondan gönderilemez")
                else PhoneCommandResult.Ok(PhoneCommand.Comfort(id, d.command))
            }
        }
    }
}

/** Araç → telefon iletileri (veri kanalı). Değerler Map/List/String/Number/Boolean/null; JSON'a [PhoneLinkJson] çevirir. */
object PhoneMessages {
    fun ack(id: String, ok: Boolean, msg: String, data: Any? = null): Map<String, Any?> =
        mapOf("type" to "ack", "id" to id, "ok" to ok, "msg" to msg, "data" to data)

    fun typed(type: String, vararg pairs: Pair<String, Any?>): Map<String, Any?> = mapOf("type" to type) + pairs

    /** Büyük ikili veri (JPEG) base64 parçalarına bölünür; her parça ayrı ileti (veri kanalı ileti sınırı ~16 KB). */
    fun blobChunks(id: String, mime: String, base64: String, chunk: Int = BLOB_CHUNK): List<Map<String, Any?>> {
        if (base64.isEmpty()) return listOf(mapOf("type" to "blob", "id" to id, "seq" to 0, "last" to true, "mime" to mime, "data" to ""))
        val parts = base64.chunked(chunk)
        return parts.mapIndexed { i, p -> mapOf("type" to "blob", "id" to id, "seq" to i, "last" to (i == parts.lastIndex), "mime" to mime, "data" to p) }
    }

    const val BLOB_CHUNK = 12_000
    /** Telefona gönderilecek en büyük görüntü (base64 öncesi). */
    const val MAX_BLOB_BYTES = 2_500_000
}
