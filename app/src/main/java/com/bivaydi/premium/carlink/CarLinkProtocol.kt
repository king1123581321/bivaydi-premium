package com.bivaydi.premium.carlink

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/*
 * Uzaktan Tanılama Bağlantısı (CarLink) — saf (Android'siz) kurallar. Birim testleri doğrudan bunları sınar.
 *
 * Güvenlik özeti: yalnız beyaz listedeki komutlar (status, screenshot, camera, logcat, ui_override, open_screen, cluster_design)
 * çalışır. Hiçbiri araca yazmaz, APK kurmaz, başka uygulamanın verisini okumaz, uygulama dışındaki dosyalara erişmez.
 */

/** GitHub depo yolları: her şey `car/<cihazKısaKimliği>/` altında. */
object CarLinkPaths {
    private val DEVICE_ID = Regex("^[a-z0-9]{6,16}$")
    private val REPO = Regex("^[A-Za-z0-9-]{1,39}/[A-Za-z0-9._-]{1,100}$")

    fun isValidDeviceId(id: String): Boolean = DEVICE_ID.matches(id)
    fun isValidRepo(repo: String): Boolean = REPO.matches(repo) && !repo.contains("..")

    fun root(deviceId: String): String {
        require(isValidDeviceId(deviceId)) { "geçersiz cihaz kimliği" }
        return "car/$deviceId"
    }

    fun status(id: String) = "${root(id)}/status.json"
    fun logcat(id: String) = "${root(id)}/logcat.txt"
    fun commands(id: String) = "${root(id)}/commands.json"
    fun acks(id: String) = "${root(id)}/acks.json"
    fun screen(id: String, tsMs: Long, target: String) = "${root(id)}/screens/${stamp(tsMs)}_${sanitize(target)}.webp"
    fun camera(id: String, tsMs: Long, label: String) = "${root(id)}/camera/${stamp(tsMs)}_${sanitize(label)}.jpg"
    /** Geliştiriciye Yaz: araç yazar (son 100 mesaj), geliştirici [chatReplies] yazar. */
    fun chatOutbox(id: String) = "${root(id)}/chat/outbox.json"
    fun chatReplies(id: String) = "${root(id)}/chat/replies.json"

    /** UTC zaman damgası: 20261206-142233-123 (dosya adında güvenli, sıralanabilir). */
    fun stamp(tsMs: Long): String = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(tsMs))

    /** Dosya adı parçası: yalnız [a-z0-9-], en çok 24 karakter; boşsa "x". */
    fun sanitize(s: String): String =
        s.lowercase(Locale.US).map { if (it in 'a'..'z' || it in '0'..'9' || it == '-') it else '-' }
            .joinToString("").trim('-').take(24).ifEmpty { "x" }

    /** `/repos/{owner}/{repo}/contents/{path}`; her yol parçası ayrı kodlanır, `..` ve boş parça reddedilir. */
    /** Yol `car/` altında olmalı; boş, `.` ya da `..` parça yok. Değilse IllegalArgumentException. */
    fun requireSafePath(path: String): List<String> {
        val parts = path.split('/')
        require(parts.size >= 2 && parts.none { it.isEmpty() || it == "." || it == ".." }) { "geçersiz yol" }
        require(parts.first() == "car") { "yol car/ altında olmalı" }
        return parts
    }

    fun contentsApiPath(repo: String, path: String): String {
        require(isValidRepo(repo)) { "geçersiz depo" }
        val parts = requireSafePath(path)
        val enc = parts.joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return "/repos/$repo/contents/$enc"
    }
}

enum class ScreenshotTarget(val wire: String) { APP("app"), CLUSTER("cluster") }
enum class CameraTarget(val wire: String) { FRONT("front"), SURROUND("surround") }

/** Beyaz listedeki komutlar. Başka hiçbir tür çalıştırılmaz. */
sealed interface CarLinkCommand {
    val id: String
    val type: String

    data class Status(override val id: String) : CarLinkCommand { override val type = "status" }
    data class Screenshot(override val id: String, val target: ScreenshotTarget) : CarLinkCommand { override val type = "screenshot" }
    data class Camera(override val id: String, val target: CameraTarget) : CarLinkCommand { override val type = "camera" }
    data class Logcat(override val id: String) : CarLinkCommand { override val type = "logcat" }
    data class UiOverride(override val id: String, val override: ValidatedUiOverride) : CarLinkCommand { override val type = "ui_override" }
    data class OpenScreen(override val id: String, val tab: String) : CarLinkCommand { override val type = "open_screen" }
    /** Telefondan Kadran Atölyesi tasarımı (yalnız tasarım verisi; doğrulanmış JSON metni). */
    data class ClusterDesignImport(override val id: String, val json: String, val name: String?, val activate: Boolean) : CarLinkCommand {
        override val type = "cluster_design"
    }
}

data class RejectedCommand(val id: String?, val type: String?, val reason: String)
data class CommandParseResult(val commands: List<CarLinkCommand>, val rejected: List<RejectedCommand>, val error: String? = null)

/**
 * `commands.json` biçimi:
 * ```
 * {"commands":[
 *   {"id":"c1","type":"status"},
 *   {"id":"c2","type":"screenshot","args":{"target":"app"}},      // app | cluster
 *   {"id":"c3","type":"camera","args":{"target":"front"}},        // front | surround
 *   {"id":"c4","type":"logcat"},
 *   {"id":"c5","type":"ui_override","args":{"theme":{"cornerRadius":20},"settings":{"clusterDesign":2}}},
 *   {"id":"c6","type":"open_screen","args":{"tab":"cluster"}},
 *   {"id":"c7","type":"cluster_design","args":{"design":{…kadran JSON…},"name":"Akşam","activate":false}}
 * ]}
 * ```
 * Kök doğrudan dizi de olabilir. Kimlik: [A-Za-z0-9_.-]{1,64}; en çok [MAX_COMMANDS] komut.
 */
object CommandParser {
    const val MAX_COMMANDS = 20
    const val MAX_JSON_CHARS = 64 * 1024
    private val ID = Regex("^[A-Za-z0-9_.-]{1,64}$")

    /** `open_screen` için yalnız bu uygulamanın sekmeleri. */
    val OPEN_SCREEN_TABS: Set<String> = setOf(
        "home", "cluster", "ar", "carplay", "media", "vehicle",
        "navigation", "bridge", "telemetry", "sentry", "hud", "extras", "surround",
    )

    fun parse(json: String, limits: UiLimits): CommandParseResult {
        if (json.length > MAX_JSON_CHARS) return CommandParseResult(emptyList(), emptyList(), "commands.json çok büyük")
        val trimmed = json.trim()
        if (trimmed.isEmpty()) return CommandParseResult(emptyList(), emptyList())
        val arr: JSONArray = try {
            if (trimmed.startsWith("[")) JSONArray(trimmed)
            else JSONObject(trimmed).optJSONArray("commands") ?: JSONArray()
        } catch (e: Exception) {
            return CommandParseResult(emptyList(), emptyList(), "commands.json okunamadı")
        }
        val ok = mutableListOf<CarLinkCommand>()
        val bad = mutableListOf<RejectedCommand>()
        val seen = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            if (ok.size + bad.size >= MAX_COMMANDS) { bad += RejectedCommand(null, null, "komut sınırı ($MAX_COMMANDS) aşıldı"); break }
            val o = arr.optJSONObject(i) ?: run { bad += RejectedCommand(null, null, "komut nesne değil"); null } ?: continue
            when (val r = parseOne(o, limits)) {
                is CarLinkCommand -> if (seen.add(r.id)) ok += r else bad += RejectedCommand(r.id, r.type, "yinelenen kimlik")
                is RejectedCommand -> bad += r
            }
        }
        return CommandParseResult(ok, bad)
    }

    /** [CarLinkCommand] ya da [RejectedCommand] döndürür. */
    fun parseOne(o: JSONObject, limits: UiLimits): Any {
        val id = o.opt("id") as? String
        val type = o.opt("type") as? String
        if (id == null || !ID.matches(id)) return RejectedCommand(null, type?.take(32), "geçersiz kimlik")
        if (type == null) return RejectedCommand(id, null, "tür yok")
        val args = when (val a = o.opt("args")) {
            null, JSONObject.NULL -> JSONObject()
            is JSONObject -> a
            else -> return RejectedCommand(id, type, "args nesne olmalı")
        }
        return when (type) {
            "status" -> CarLinkCommand.Status(id)
            "logcat" -> CarLinkCommand.Logcat(id)
            "screenshot" -> {
                val t = argString(args, "target", "app")
                ScreenshotTarget.entries.firstOrNull { it.wire == t }?.let { CarLinkCommand.Screenshot(id, it) }
                    ?: RejectedCommand(id, type, "target app|cluster olmalı")
            }
            "camera" -> {
                val t = argString(args, "target", "front")
                CameraTarget.entries.firstOrNull { it.wire == t }?.let { CarLinkCommand.Camera(id, it) }
                    ?: RejectedCommand(id, type, "target front|surround olmalı")
            }
            "open_screen" -> {
                val t = argString(args, "tab", "")
                if (t != null && t in OPEN_SCREEN_TABS) CarLinkCommand.OpenScreen(id, t)
                else RejectedCommand(id, type, "bilinmeyen sekme")
            }
            "cluster_design" -> ClusterDesignArgs.parse(id, args)
            "ui_override" -> when (val v = UiOverrideValidator.validate(args, limits)) {
                is UiOverrideValidation.Ok -> CarLinkCommand.UiOverride(id, v.value)
                is UiOverrideValidation.Invalid -> RejectedCommand(id, type, v.errors.joinToString("; "))
            }
            else -> RejectedCommand(id, type.take(32), "izin verilmeyen komut")
        }
    }

    private fun argString(args: JSONObject, key: String, default: String): String? = when (val v = args.opt(key)) {
        null, JSONObject.NULL -> default
        is String -> v
        else -> null
    }
}

/**
 * `cluster_design` argümanları: `design` (zorunlu, Kadran Atölyesi JSON nesnesi), `name` (isteğe bağlı, ≤ 40),
 * `activate` (isteğe bağlı boolean). Başka anahtar yok. Tasarım burada tam doğrulanır; geçersizse komut reddedilir.
 * Yalnız tasarım verisidir: kaydedilir, istenirse araç dururken göstergede seçilir.
 */
object ClusterDesignArgs {
    private val KEYS = setOf("design", "name", "activate")

    fun parse(id: String, args: JSONObject): Any {
        val type = "cluster_design"
        for (k in args.keys()) if (k !in KEYS) return RejectedCommand(id, type, "bilinmeyen anahtar: ${k.take(32)}")
        val design = args.opt("design") as? JSONObject ?: return RejectedCommand(id, type, "design nesne olmalı")
        val name = when (val n = args.opt("name")) {
            null, JSONObject.NULL -> null
            is String -> n.trim().takeIf { it.length in 1..40 } ?: return RejectedCommand(id, type, "name 1-40 karakter olmalı")
            else -> return RejectedCommand(id, type, "name metin olmalı")
        }
        val activate = when (val a = args.opt("activate")) {
            null, JSONObject.NULL -> false
            is Boolean -> a
            else -> return RejectedCommand(id, type, "activate boolean olmalı")
        }
        val json = design.toString()
        val r = com.bivaydi.premium.feature.launcher.studio.KadranValidator.parse(json)
        if (!r.ok) return RejectedCommand(id, type, "tasarım geçersiz: " + r.errors.take(3).joinToString("; ") { it.text() }.take(300))
        return CarLinkCommand.ClusterDesignImport(id, json, name, activate)
    }
}

/** Ayar değerlerinin geçerli aralıkları (enum boyutları çalışma anında verilir). */
data class UiLimits(val appearances: Int = 3, val clusterDesigns: Int, val launcherStyles: Int)

/** Doğrulanmış uzaktan görünüm değişikliği. [theme] → ui_config anahtarları; [settings] → AppSettings görünüm ayarları. */
data class ValidatedUiOverride(
    val reset: Boolean,
    val theme: Map<String, Any>,
    val settings: Map<String, Any>,
)

sealed interface UiOverrideValidation {
    data class Ok(val value: ValidatedUiOverride) : UiOverrideValidation
    data class Invalid(val errors: List<String>) : UiOverrideValidation
}

/**
 * `ui_override` doğrulayıcısı. KATI: bilinmeyen anahtar, yanlış tür ya da aralık dışı değer komutun tamamını reddeder.
 *
 * args = {"reset":true}                       → yerel "Varsayılana dön" ile aynı
 * args.theme    (ui_config.json anahtarları):  background/card/accent/success ("#RRGGBB" | "#AARRGGBB"),
 *                                              cardAlpha (0..1), cornerRadius (tam sayı 0..64),
 *                                              widgets ([{id, enabled?, order? (0..50)}], id WidgetIds içinde)
 * args.settings (görünüm ayarları):            appearance (0..2), clusterDesign, layoutPark/Drive/Charge (enum aralığı),
 *                                              homeCockpit, ringsCenterMap (boolean)
 */
object UiOverrideValidator {
    val COLOR_KEYS = setOf("background", "card", "accent", "success")
    val THEME_KEYS = COLOR_KEYS + setOf("cardAlpha", "cornerRadius", "widgets")
    val SETTINGS_KEYS = setOf("appearance", "clusterDesign", "layoutPark", "layoutDrive", "layoutCharge", "homeCockpit", "ringsCenterMap")
    /** core:ui WidgetIds.ALL ile aynı (app modülü testleri core:ui'ye bağımlı olmasın diye kopya; testte eşitliği sınanır). */
    val WIDGET_IDS = setOf("speed", "battery", "navigation", "tpms", "sentry", "media")
    private val HEX = Regex("^#?([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")

    fun validate(args: JSONObject, limits: UiLimits): UiOverrideValidation {
        val errors = mutableListOf<String>()
        for (k in args.keys()) if (k !in setOf("reset", "theme", "settings")) errors += "bilinmeyen anahtar: ${k.take(32)}"
        val reset = when (val r = args.opt("reset")) {
            null, JSONObject.NULL -> false
            is Boolean -> r
            else -> { errors += "reset boolean olmalı"; false }
        }
        val theme = linkedMapOf<String, Any>()
        val settings = linkedMapOf<String, Any>()

        when (val t = args.opt("theme")) {
            null, JSONObject.NULL -> Unit
            is JSONObject -> for (k in t.keys()) {
                val v = t.opt(k)
                when (k) {
                    in COLOR_KEYS -> if (v is String && HEX.matches(v.trim())) theme[k] = "#" + v.trim().removePrefix("#").uppercase(Locale.US)
                        else errors += "$k renk (#RRGGBB) olmalı"
                    "cardAlpha" -> {
                        val d = (v as? Number)?.toDouble()
                        if (d != null && !d.isNaN() && d in 0.0..1.0) theme[k] = d else errors += "cardAlpha 0..1 olmalı"
                    }
                    "cornerRadius" -> intIn(v, 0, 64)?.let { theme[k] = it } ?: run { errors += "cornerRadius 0..64 tam sayı olmalı" }
                    "widgets" -> validateWidgets(v, errors)?.let { theme[k] = it }
                    else -> errors += "bilinmeyen tema anahtarı: ${k.take(32)}"
                }
            }
            else -> errors += "theme nesne olmalı"
        }

        when (val s = args.opt("settings")) {
            null, JSONObject.NULL -> Unit
            is JSONObject -> for (k in s.keys()) {
                val v = s.opt(k)
                when (k) {
                    "appearance" -> intIn(v, 0, limits.appearances - 1)?.let { settings[k] = it } ?: run { errors += "appearance 0..${limits.appearances - 1}" }
                    "clusterDesign" -> intIn(v, 0, limits.clusterDesigns - 1)?.let { settings[k] = it } ?: run { errors += "clusterDesign 0..${limits.clusterDesigns - 1}" }
                    "layoutPark", "layoutDrive", "layoutCharge" ->
                        intIn(v, 0, limits.launcherStyles - 1)?.let { settings[k] = it } ?: run { errors += "$k 0..${limits.launcherStyles - 1}" }
                    "homeCockpit", "ringsCenterMap" -> if (v is Boolean) settings[k] = v else errors += "$k boolean olmalı"
                    else -> errors += "bilinmeyen ayar: ${k.take(32)}"
                }
            }
            else -> errors += "settings nesne olmalı"
        }

        if (errors.isEmpty() && !reset && theme.isEmpty() && settings.isEmpty()) errors += "değişiklik yok"
        if (reset && (theme.isNotEmpty() || settings.isNotEmpty())) errors += "reset başka anahtarla birlikte kullanılamaz"
        return if (errors.isEmpty()) UiOverrideValidation.Ok(ValidatedUiOverride(reset, theme, settings))
        else UiOverrideValidation.Invalid(errors)
    }

    private fun validateWidgets(v: Any?, errors: MutableList<String>): List<Map<String, Any>>? {
        val arr = v as? JSONArray ?: run { errors += "widgets dizi olmalı"; return null }
        if (arr.length() > WIDGET_IDS.size) { errors += "widgets en çok ${WIDGET_IDS.size} öğe"; return null }
        val out = mutableListOf<Map<String, Any>>()
        val seen = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            val o = arr.opt(i) as? JSONObject ?: run { errors += "widgets[$i] nesne olmalı"; return null }
            for (k in o.keys()) if (k !in setOf("id", "enabled", "order")) { errors += "widgets[$i] bilinmeyen anahtar"; return null }
            val id = o.opt("id") as? String
            if (id == null || id !in WIDGET_IDS || !seen.add(id)) { errors += "widgets[$i] geçersiz/yinelenen id"; return null }
            val m = linkedMapOf<String, Any>("id" to id)
            when (val e = o.opt("enabled")) {
                null, JSONObject.NULL -> m["enabled"] = true
                is Boolean -> m["enabled"] = e
                else -> { errors += "widgets[$i].enabled boolean olmalı"; return null }
            }
            when (val ord = o.opt("order")) {
                null, JSONObject.NULL -> m["order"] = i
                else -> m["order"] = intIn(ord, 0, 50) ?: run { errors += "widgets[$i].order 0..50"; return null }
            }
            out += m
        }
        return out
    }

    /** Yalnız tam sayı değerli sayılar (3 ya da 3.0); dize kabul edilmez. */
    private fun intIn(v: Any?, min: Int, max: Int): Int? {
        val n = v as? Number ?: return null
        val d = n.toDouble()
        if (d.isNaN() || d != Math.floor(d) || d < min || d > max) return null
        return d.toInt()
    }

    /**
     * Kalıcı tema geçersiz kılmasına yeni anahtarları ekler (öncekiler korunur, aynı anahtar değişir).
     * Dönen nesne `ui_override.json` olarak yazılır ve ThemeConfigLoader tarafından ui_config üstüne bindirilir.
     */
    fun mergeTheme(existing: JSONObject?, theme: Map<String, Any>): JSONObject {
        val out = JSONObject(existing?.toString() ?: "{}")
        for ((k, v) in theme) {
            out.put(k, when (v) {
                is List<*> -> JSONArray().also { arr -> v.forEach { item -> arr.put(JSONObject(item as Map<*, *>)) } }
                else -> v
            })
        }
        return out
    }
}

/** Disk kuyruğundaki bir öğe (yükleme bekleyen dosya). */
data class QueuedItem(val key: String, val path: String, val sizeBytes: Long, val seq: Long)
data class QueuePlan(val accept: Boolean, val drop: List<String>)

/**
 * Çevrimdışı kuyruk politikası: en çok [MAX_BYTES] (20 MB). Aynı yola giden eski öğe (ör. status.json) yenisiyle değişir;
 * yer yoksa EN ESKİ öğeler atılır; tek başına sınırı aşan öğe kabul edilmez.
 */
object QueuePolicy {
    const val MAX_BYTES: Long = 20L * 1024 * 1024

    fun plan(existing: List<QueuedItem>, incomingPath: String, incomingBytes: Long, maxBytes: Long = MAX_BYTES): QueuePlan {
        if (incomingBytes > maxBytes) return QueuePlan(false, emptyList())
        val drop = mutableListOf<String>()
        val remaining = existing.sortedBy { it.seq }.toMutableList()
        remaining.filter { it.path == incomingPath }.forEach { drop += it.key; remaining.remove(it) }
        var total = remaining.sumOf { it.sizeBytes }
        while (total + incomingBytes > maxBytes && remaining.isNotEmpty()) {
            val oldest = remaining.removeAt(0)
            drop += oldest.key
            total -= oldest.sizeBytes
        }
        return QueuePlan(true, drop)
    }
}

/** GitHub hız sınırı / ağ hatası bekleme kuralları. Başlık anahtarları küçük harfle verilir. */
object BackoffPolicy {
    const val SECONDARY_BASE_MS = 60_000L
    const val MAX_RATE_WAIT_MS = 60L * 60_000L
    const val NETWORK_BASE_MS = 5_000L
    const val NETWORK_MAX_MS = 5L * 60_000L

    /**
     * Hız sınırı yanıtıysa beklenecek süre (ms), değilse null.
     * - `retry-after` varsa o kadar saniye;
     * - `x-ratelimit-remaining: 0` ise `x-ratelimit-reset` (epoch sn) zamanına kadar;
     * - 429 ya da gövdesinde "rate limit" geçen 403 (ikincil sınır) → 60 sn × 2^deneme (en çok 1 sa).
     * Başka 403 (yetki/izin) hız sınırı sayılmaz.
     */
    fun rateLimitDelayMs(code: Int, headers: Map<String, String?>, body: String?, nowEpochMs: Long, attempt: Int): Long? {
        if (code != 403 && code != 429) return null
        headers["retry-after"]?.trim()?.toLongOrNull()?.let { return (it * 1000L).coerceIn(1_000L, MAX_RATE_WAIT_MS) }
        if (headers["x-ratelimit-remaining"]?.trim() == "0") {
            val reset = headers["x-ratelimit-reset"]?.trim()?.toLongOrNull()
            if (reset != null) return (reset * 1000L - nowEpochMs + 1_000L).coerceIn(1_000L, MAX_RATE_WAIT_MS)
            return exponential(SECONDARY_BASE_MS, attempt, MAX_RATE_WAIT_MS)
        }
        val looksLikeLimit = code == 429 || (body?.contains("rate limit", ignoreCase = true) == true)
        return if (looksLikeLimit) exponential(SECONDARY_BASE_MS, attempt, MAX_RATE_WAIT_MS) else null
    }

    /** Ağ yok / 5xx: 5 sn × 2^deneme, en çok 5 dk. */
    fun networkDelayMs(attempt: Int): Long = exponential(NETWORK_BASE_MS, attempt, NETWORK_MAX_MS)

    private fun exponential(base: Long, attempt: Int, max: Long): Long {
        val shift = attempt.coerceIn(0, 20)
        return (base shl shift).coerceAtMost(max).coerceAtLeast(base)
    }
}

/** Oturum kuralları: 3 saat sonra ya da Vale modunda kendiliğinden kapanır. */
object CarLinkSessionPolicy {
    const val AUTO_OFF_MS: Long = 3L * 60 * 60 * 1000
    const val STATUS_INTERVAL_MS = 30_000L
    const val POLL_INTERVAL_MS = 20_000L

    fun shouldStop(enabledAtWallMs: Long, nowWallMs: Long, valet: Boolean): Boolean =
        valet || nowWallMs - enabledAtWallMs >= AUTO_OFF_MS || nowWallMs < enabledAtWallMs - 5 * 60_000L

    fun remainingMs(enabledAtWallMs: Long, nowWallMs: Long): Long =
        (enabledAtWallMs + AUTO_OFF_MS - nowWallMs).coerceIn(0L, AUTO_OFF_MS)
}

/** Komut sonucu (`acks.json`). */
data class CarLinkAck(val id: String, val type: String?, val ok: Boolean, val message: String, val path: String?, val atMs: Long) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("type", type ?: JSONObject.NULL).put("ok", ok)
        .put("message", message).put("path", path ?: JSONObject.NULL).put("at", CarLinkPaths.stamp(atMs))
}

object AckLog {
    const val MAX = 50
    /** En yeni başta; en çok [MAX]. Aynı kimliğin eski kaydı atılır. */
    fun append(existing: List<CarLinkAck>, new: List<CarLinkAck>, max: Int = MAX): List<CarLinkAck> {
        val ids = new.map { it.id }.toSet()
        return (new.reversed() + existing.filter { it.id !in ids }).take(max)
    }

    fun toJson(acks: List<CarLinkAck>): String =
        JSONObject().put("acks", JSONArray().also { a -> acks.forEach { a.put(it.toJson()) } }).toString(2)
}

/** Daha önce işlenen komut kimlikleri (yeniden çalıştırmayı önler); en çok [MAX] tutulur. */
object ProcessedIds {
    const val MAX = 300
    fun add(existing: List<String>, ids: List<String>, max: Int = MAX): List<String> =
        (existing.filter { it !in ids } + ids).takeLast(max)
}

/** Kalan süre: "2 sa 41 dk" / "12 dk". */
fun carLinkRemainingText(ms: Long): String {
    val min = (ms / 60_000L).coerceAtLeast(0)
    return if (min >= 60) "${min / 60} sa ${min % 60} dk" else "$min dk"
}

/** Günlük metninde gizli değerleri ve Authorization başlıklarını maskeler (saf; birim testli). */
object LogRedactor {
    private val BEARER = Regex("(?i)(bearer|token)\\s+[A-Za-z0-9_\\-.]{8,}")
    private val GH_TOKEN = Regex("\\b(gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})\\b")

    fun redact(text: String, secrets: List<String>): String {
        var out = text
        secrets.filter { it.length >= 8 }.forEach { out = out.replace(it, "***") }
        out = GH_TOKEN.replace(out, "***")
        out = BEARER.replace(out) { m -> m.groupValues[1] + " ***" }
        return out
    }
}

/** Yola göre içerik türü; metin türleri ham, ikili türler base64 gönderilir. */
object CarLinkContentTypes {
    fun forPath(path: String): String = when (path.substringAfterLast('.', "").lowercase(Locale.US)) {
        "json" -> "application/json"
        "txt" -> "text/plain"
        "webp" -> "image/webp"
        "jpg", "jpeg" -> "image/jpeg"
        else -> "application/octet-stream"
    }

    fun isText(contentType: String): Boolean = contentType == "application/json" || contentType.startsWith("text/")
}

/**
 * Google Apps Script web uygulaması protokolü (saf; birim testli). Apps Script HTTP durum kodu ve başlık
 * döndüremez/okuyamaz: anahtar `k` sorgu parametresidir, sonuç her zaman JSON zarftır:
 * `{"ok":true,"status":200,"content":"...","etag":"..."}`, `{"ok":false,"status":404}`,
 * `{"ok":false,"status":401,"error":"..."}`, `{"ok":false,"status":429,"retryAfterS":3600}`.
 */
object AppsScriptProtocol {
    data class Envelope(val status: Int, val content: String?, val etag: String?, val error: String?, val retryAfterS: Long?)

    fun isValidBaseUrl(url: String): Boolean =
        url.startsWith("https://") && url.length in 12..400 && url.none { it.isWhitespace() || it == '?' || it == '#' }

    /** `base?op=..&path=..&k=..` (parametre sırası korunur, değerler URL kodlanır). */
    fun buildUrl(base: String, params: List<Pair<String, String>>): String =
        base + "?" + params.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8").replace("+", "%20") }

    /** Zarfı çözer; JSON değilse null (ör. Google giriş/hata HTML sayfası). */
    fun parseEnvelope(body: String?): Envelope? {
        val o = runCatching { JSONObject(body?.trim() ?: return null) }.getOrNull() ?: return null
        val status = when {
            o.has("status") -> o.optInt("status", 500)
            o.optBoolean("ok", false) -> 200
            else -> 500
        }
        return Envelope(
            status = status,
            content = if (o.has("content") && !o.isNull("content")) o.optString("content") else null,
            etag = if (o.has("etag") && !o.isNull("etag")) o.optString("etag") else null,
            error = if (o.has("error") && !o.isNull("error")) o.optString("error").take(120) else null,
            retryAfterS = if (o.has("retryAfterS")) o.optLong("retryAfterS").takeIf { it > 0 } else null,
        )
    }

    /** Yönlendirme takibi: 301/302/303/307/308 ve Location varsa. Apps Script sonucu almak için GET bekler. */
    fun isRedirect(code: Int): Boolean = code in setOf(301, 302, 303, 307, 308)
}

/**
 * Uygulama içinden girilen "bağlantı kodu": `URL|ANAHTAR` (yapıştırma; baştaki/sondaki boşluk ve satır sonları atılır).
 * URL yalnız Apps Script web uygulaması (`https://script.google.com/macros/s/<kimlik>/exec`), anahtar en az 24
 * karakter, boşluk ve `|` içermez. Kod ve anahtar hiçbir yerde gösterilmez/günlüğe yazılmaz; yalnız [maskedKey].
 */
object CarLinkCode {
    const val MIN_KEY_LEN = 24
    private val URL = Regex("^https://script\\.google\\.com/macros/s/[A-Za-z0-9_-]{10,200}/exec$")
    private val KEY = Regex("^[\\x21-\\x7E]{$MIN_KEY_LEN,256}$")

    sealed interface Result {
        data class Ok(val url: String, val key: String) : Result
        data class Invalid(val reason: String) : Result
    }

    fun parse(raw: String): Result {
        val code = raw.trim().replace("\n", "").replace("\r", "")
        if (code.isEmpty()) return Result.Invalid("Kod boş")
        val sep = code.indexOf('|')
        if (sep < 0 || code.indexOf('|', sep + 1) >= 0) return Result.Invalid("Biçim URL|ANAHTAR olmalı")
        val url = code.substring(0, sep).trim()
        val key = code.substring(sep + 1).trim()
        if (!URL.matches(url)) return Result.Invalid("Adres https://script.google.com/macros/s/…/exec olmalı")
        if (key.length < MIN_KEY_LEN) return Result.Invalid("Anahtar en az $MIN_KEY_LEN karakter olmalı")
        if (!KEY.matches(key)) return Result.Invalid("Anahtar boşluk ya da geçersiz karakter içeriyor")
        if (!AppsScriptProtocol.isValidBaseUrl(url)) return Result.Invalid("Geçersiz adres")
        return Result.Ok(url, key)
    }

    /** Yalnız son 4 karakter: "…a1b2". */
    fun maskedKey(key: String): String = "…" + key.takeLast(4)
}
