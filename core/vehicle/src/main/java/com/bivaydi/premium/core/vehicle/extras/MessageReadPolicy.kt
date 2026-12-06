package com.bivaydi.premium.core.vehicle.extras

/** Bildirimden süzülmüş gelen mesaj (yalnız bellekte; saklanmaz). */
data class IncomingMessage(
    val packageName: String,
    val title: String?,
    val text: String?,
    val isGroupSummary: Boolean,
    val ongoing: Boolean,
    val postTimeMs: Long,
)

/**
 * Mesajları sesli okuma kuralları (saf; birim test edilir). Yalnız bilinen mesajlaşma paketleri, yalnız
 * ayar açıkken ve Vale modu kapalıyken; aynı mesaj 60 sn içinde tekrar okunmaz; okumalar arası en az 8 sn.
 * Manevra anonsu konuşurken okuma kararı çağıranda ([shouldRead] `guidanceBusy`).
 */
class MessageReadPolicy(
    private val dedupeMs: Long = 60_000L,
    private val minGapMs: Long = 8_000L,
    private val maxChars: Int = 160,
) {
    private val recent = LinkedHashMap<String, Long>()
    private var lastReadMs = Long.MIN_VALUE / 2

    /** Okunacak metin ya da null. */
    fun shouldRead(m: IncomingMessage, nowMs: Long, enabled: Boolean, valet: Boolean, guidanceBusy: Boolean): String? {
        if (!enabled || valet || guidanceBusy) return null
        val app = APPS[m.packageName] ?: return null
        if (m.isGroupSummary || m.ongoing) return null
        val title = m.title?.trim().orEmpty()
        val text = m.text?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (SUMMARY.matches(text.lowercase())) return null
        val key = "${m.packageName}|$title|$text"
        recent.entries.removeAll { nowMs - it.value > dedupeMs }
        if (recent.containsKey(key)) return null
        if (nowMs - lastReadMs < minGapMs) return null
        recent[key] = nowMs
        lastReadMs = nowMs
        return format(app, title, text)
    }

    fun format(app: String, title: String, text: String): String {
        val body = if (text.length > maxChars) text.take(maxChars).trimEnd() + "…" else text
        return if (title.isBlank()) "$app mesajı. $body" else "$app, $title: $body"
    }

    companion object {
        /** Okunabilecek mesajlaşma uygulamaları → sesli etiket. */
        val APPS: Map<String, String> = mapOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp Business",
            "org.telegram.messenger" to "Telegram",
            "org.telegram.messenger.web" to "Telegram",
            "org.thunderdog.challegram" to "Telegram",
            "com.google.android.apps.messaging" to "SMS",
            "com.android.mms" to "SMS",
            "com.android.messaging" to "SMS",
            "com.samsung.android.messaging" to "SMS",
        )

        /** "3 yeni mesaj", "5 new messages", "2 sohbetten 4 mesaj" gibi özet satırları. */
        private val SUMMARY = Regex("""^\d+\s+(yeni\s+mesaj|new\s+messages?|mesaj|messages?).*|^\d+\s+sohbetten.*|^\d+ messages from \d+ chats.*""")
    }
}
