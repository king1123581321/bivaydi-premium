package com.bivaydi.premium.carlink

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/*
 * "Geliştiriciye Yaz" — saf (Android'siz) kurallar; birim testleri doğrudan bunları sınar.
 *
 * Protokol (CarLink taşıyıcısı üzerinden, yalnız bağlantı AÇIKKEN):
 *  - Araç yazar  `car/<id>/chat/outbox.json`  → sahibinin son 100 mesajı (dizi):
 *      {"id","ts","at","text","attachScreenshot","attachStatus":true,"screenName","screenshot"?}
 *  - Geliştirici yazar `car/<id>/chat/replies.json` → dizi (ya da {"replies":[…]}):
 *      {"id":"r1","ts":1796566953123 | "2026-12-06T14:22:33Z","text":"…","inReplyTo":"o-…"?}
 *  - Araç replies.json'u 20 sn'de bir (ETag ile) okur; yeni yanıtlar yerel geçmişe eklenir.
 */

enum class ChatDelivery { QUEUED, SENT }

/** Yerel sohbet kaydı. [fromOwner] = araçtaki sahip (sağ, mavi); değilse geliştirici (sol, gri). */
data class ChatMessage(
    val id: String,
    val ts: Long,
    val text: String,
    val fromOwner: Boolean,
    val inReplyTo: String? = null,
    val attachScreenshot: Boolean = false,
    /** Eklenen ekran görüntüsünün depo yolu (car/<id>/screens/…webp). */
    val screenshotPath: String? = null,
    /** Mesajın yazıldığı sırada açık olan ekran (sekme kimliği). */
    val screenName: String? = null,
    /** Yalnız sahibin mesajları için anlamlı. */
    val delivery: ChatDelivery = ChatDelivery.SENT,
    /** Yalnız geliştirici yanıtları için anlamlı. */
    val read: Boolean = true,
)

data class ChatMergeResult(val messages: List<ChatMessage>, val added: List<ChatMessage>)

object DevChat {
    const val MAX_LOCAL = 200
    const val MAX_OUTBOX = 100
    const val MAX_TEXT = 2000
    const val MAX_REPLY_TEXT = 4000
    const val MAX_REPLIES = 200
    const val MAX_REPLIES_JSON_CHARS = 512 * 1024
    private val ID = Regex("^[A-Za-z0-9_.-]{1,64}$")
    private val SCREEN = Regex("^[a-z0-9_-]{1,32}$")
    /** Satır sonu ve sekme dışındaki denetim karakterleri atılır. */
    private val CONTROL = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]")

    fun isValidId(id: String?): Boolean = id != null && ID.matches(id)

    /** Kullanıcı/geliştirici metni: CRLF → LF, denetim karakterleri yok, kırpılmış, en çok [max] karakter. */
    fun cleanText(raw: String, max: Int = MAX_TEXT): String =
        CONTROL.replace(raw.replace("\r\n", "\n").replace('\r', '\n'), "").trim().take(max).trim()

    /** Sahip mesajı kimliği: "o-20261206-142233-123-x7k2" (dosya/JSON için güvenli, sıralanabilir). */
    fun newOwnerId(tsMs: Long, suffix: String): String {
        val s = suffix.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.take(8).ifEmpty { "0" }
        return "o-${CarLinkPaths.stamp(tsMs)}-$s"
    }

    // ------------------------------------------------------------------ outbox (araç → geliştirici)

    /** Sahibin son [max] mesajı, eskiden yeniye. */
    fun outboxMessages(all: List<ChatMessage>, max: Int = MAX_OUTBOX): List<ChatMessage> =
        all.filter { it.fromOwner }.sortedBy { it.ts }.takeLast(max)

    fun outboxJson(all: List<ChatMessage>, max: Int = MAX_OUTBOX): String {
        val arr = JSONArray()
        outboxMessages(all, max).forEach { m ->
            arr.put(JSONObject()
                .put("id", m.id)
                .put("ts", m.ts)
                .put("at", CarLinkPaths.stamp(m.ts))
                .put("text", m.text)
                .put("attachScreenshot", m.attachScreenshot)
                .put("attachStatus", true)
                .put("screenName", m.screenName ?: JSONObject.NULL)
                .put("screenshot", m.screenshotPath ?: JSONObject.NULL))
        }
        return arr.toString(2)
    }

    /** Yüklenen outbox.json içindeki kimlikler (yükleme başarılı olunca bunlar "gönderildi" olur). */
    fun idsInOutbox(json: String): Set<String> = runCatching {
        val a = JSONArray(json.trim())
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.optString("id")?.takeIf { isValidId(it) } }.toSet()
    }.getOrDefault(emptySet())

    fun markSent(all: List<ChatMessage>, ids: Set<String>): List<ChatMessage> =
        if (ids.isEmpty()) all else all.map {
            if (it.fromOwner && it.delivery == ChatDelivery.QUEUED && it.id in ids) it.copy(delivery = ChatDelivery.SENT) else it
        }

    // ------------------------------------------------------------------ replies (geliştirici → araç)

    /**
     * replies.json çözümleyici. Geçersiz öğeler sessizce atlanır (kimlik [A-Za-z0-9_.-]{1,64}, boş olmayan metin).
     * Aynı kimlik ikinci kez gelirse ilki geçerlidir. Sonuç okunmamış (read=false) geliştirici mesajlarıdır.
     */
    fun parseReplies(json: String, nowMs: Long): List<ChatMessage> {
        if (json.length > MAX_REPLIES_JSON_CHARS) return emptyList()
        val t = json.trim()
        if (t.isEmpty()) return emptyList()
        val arr = runCatching {
            if (t.startsWith("[")) JSONArray(t) else JSONObject(t).optJSONArray("replies") ?: JSONArray()
        }.getOrNull() ?: return emptyList()
        val out = mutableListOf<ChatMessage>()
        val seen = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            if (out.size >= MAX_REPLIES) break
            val o = arr.optJSONObject(i) ?: continue
            val id = o.opt("id") as? String ?: continue
            if (!isValidId(id) || !seen.add(id)) continue
            val text = cleanText(o.opt("text") as? String ?: continue, MAX_REPLY_TEXT)
            if (text.isEmpty()) continue
            val reply = (o.opt("inReplyTo") as? String)?.takeIf { isValidId(it) }
            out += ChatMessage(id = id, ts = parseTs(o.opt("ts"), nowMs), text = text, fromOwner = false,
                inReplyTo = reply, read = false)
        }
        return out
    }

    /** Zaman: ms (sayı), saniye (< 1e12 sayı) ya da ISO-8601 dize; okunamazsa [nowMs]. */
    fun parseTs(v: Any?, nowMs: Long): Long = when (v) {
        is Number -> {
            val d = v.toDouble()
            when {
                d.isNaN() || d <= 0 -> nowMs
                d < 1e12 -> (d * 1000).toLong()
                else -> d.toLong()
            }
        }
        is String -> runCatching { Instant.parse(v.trim()).toEpochMilli() }.getOrNull()
            ?: v.trim().toLongOrNull()?.let { parseTs(it, nowMs) } ?: nowMs
        else -> nowMs
    }

    /**
     * Gelen yanıtları yerel geçmişe ekler: aynı kimlikli geliştirici mesajı yeniden eklenmez (okundu durumu korunur),
     * sahibin mesajlarıyla kimlik çakışması sorun değildir (ayrı ad alanı). Zamana göre sıralı (kararlı), en çok [max].
     */
    fun merge(local: List<ChatMessage>, incoming: List<ChatMessage>, max: Int = MAX_LOCAL): ChatMergeResult {
        val known = local.filter { !it.fromOwner }.map { it.id }.toMutableSet()
        val added = incoming.filter { !it.fromOwner && known.add(it.id) }
        if (added.isEmpty()) return ChatMergeResult(trim(local, max), emptyList())
        val all = trim((local + added).sortedBy { it.ts }, max)
        val kept = all.filter { !it.fromOwner }.map { it.id }.toSet()
        return ChatMergeResult(all, added.filter { it.id in kept })
    }

    /** En yeni [max] kayıt (eskiler atılır). */
    fun trim(all: List<ChatMessage>, max: Int = MAX_LOCAL): List<ChatMessage> = if (all.size <= max) all else all.takeLast(max)

    fun unreadCount(all: List<ChatMessage>): Int = all.count { !it.fromOwner && !it.read }

    fun markAllRead(all: List<ChatMessage>): List<ChatMessage> =
        if (all.none { !it.fromOwner && !it.read }) all else all.map { if (!it.fromOwner && !it.read) it.copy(read = true) else it }

    fun sanitizeScreen(tab: String?): String? = tab?.lowercase()?.takeIf { SCREEN.matches(it) }

    // ------------------------------------------------------------------ yerel kalıcılık

    fun toLocalJson(all: List<ChatMessage>): String {
        val a = JSONArray()
        all.forEach { m ->
            a.put(JSONObject().put("id", m.id).put("ts", m.ts).put("text", m.text).put("own", m.fromOwner)
                .put("re", m.inReplyTo ?: JSONObject.NULL).put("shot", m.attachScreenshot)
                .put("shotPath", m.screenshotPath ?: JSONObject.NULL).put("screen", m.screenName ?: JSONObject.NULL)
                .put("q", m.delivery == ChatDelivery.QUEUED).put("read", m.read))
        }
        return a.toString()
    }

    fun fromLocalJson(json: String?): List<ChatMessage> {
        if (json.isNullOrBlank()) return emptyList()
        val a = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id")
            if (!isValidId(id)) return@mapNotNull null
            ChatMessage(
                id = id, ts = o.optLong("ts"), text = o.optString("text"), fromOwner = o.optBoolean("own"),
                inReplyTo = o.optStringOrNull("re"), attachScreenshot = o.optBoolean("shot"),
                screenshotPath = o.optStringOrNull("shotPath"), screenName = o.optStringOrNull("screen"),
                delivery = if (o.optBoolean("q")) ChatDelivery.QUEUED else ChatDelivery.SENT,
                read = o.optBoolean("read", true),
            )
        }.let { trim(it) }
    }

    private fun JSONObject.optStringOrNull(k: String): String? =
        if (!has(k) || isNull(k)) null else optString(k).takeIf { it.isNotEmpty() }
}
