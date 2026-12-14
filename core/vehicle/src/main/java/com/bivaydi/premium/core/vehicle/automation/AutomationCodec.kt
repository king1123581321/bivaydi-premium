package com.bivaydi.premium.core.vehicle.automation

import com.bivaydi.premium.core.vehicle.control.ComfortCommandCodec
import com.bivaydi.premium.core.vehicle.model.Gear

/**
 * Sürümlü JSON şeması (`bivaydi.automation`, sürüm [VERSION]) ↔ [AutomationFlow].
 *
 * Belge biçimleri (hepsi okunur): `{"schema":"bivaydi.automation","version":1,"flows":[…]}`, tek akış nesnesi,
 * ya da akış dizisi. Yapay zekâ yanıtındaki ```json çitleri ve açıklama metni [MiniJson.extract] ile atılır.
 *
 * Herhangi bir HATA (özellikle araca yazma eylemi) varsa belge BÜTÜNÜYLE reddedilir: [DecodeResult.ok] false.
 *
 * Konfor eylemi (`"type":"comfort"`) yalnız [decode]'a `comfortEnabled = true` verilirse kabul edilir: içe aktarma ve
 * düzenleyici bunu Ayarlar'daki ana anahtardan alır; kayıtlı akışların yüklenmesi (AutomationStore) true verir ki anahtar
 * kapatılınca akışlar silinmesin; yürütme anında ana anahtar ayrıca denetlenir (ComfortController).
 */
object AutomationCodec {
    const val SCHEMA = "bivaydi.automation"
    const val VERSION = 1
    /** Süreli eşik üst sınırı (1 saat). */
    const val MAX_HOLD_SEC = 3_600

    data class Issue(val path: String, val message: String, val forbidden: Boolean = false) {
        override fun toString() = if (path.isEmpty()) message else "$path: $message"
    }

    data class DecodeResult(val flows: List<AutomationFlow>, val errors: List<Issue>, val warnings: List<Issue>) {
        val ok: Boolean get() = errors.isEmpty() && flows.isNotEmpty()
        val forbidden: Boolean get() = errors.any { it.forbidden }
    }

    // ------------------------------------------------------------------ çözme

    fun decode(text: String, newId: () -> String = ::randomId, comfortEnabled: Boolean = false): DecodeResult {
        val root = try {
            MiniJson.parse(MiniJson.extract(text))
        } catch (e: MiniJson.ParseError) {
            return DecodeResult(emptyList(), listOf(Issue("", "JSON okunamadı: ${e.message}")), emptyList())
        }
        val ctx = Ctx(newId, comfortEnabled)
        val flowsRaw: List<Any?> = when (root) {
            is Map<*, *> -> {
                val schema = root["schema"] as? String
                if (schema != null && schema != SCHEMA) ctx.err("schema", "Bilinmeyen şema \"$schema\" (beklenen \"$SCHEMA\")")
                val ver = (root["version"] as? Number)?.toInt()
                when {
                    root.containsKey("version") && ver == null -> ctx.err("version", "Sürüm sayı olmalı")
                    ver != null && ver > VERSION -> ctx.err("version", "Sürüm $ver bu uygulamadan yeni (desteklenen: $VERSION)")
                    ver != null && ver < 1 -> ctx.err("version", "Geçersiz sürüm")
                    ver == null && root.containsKey("flows") -> ctx.warn("version", "Sürüm yok; $VERSION varsayıldı")
                }
                when {
                    root["flows"] is List<*> -> root["flows"] as List<*>
                    root["flow"] is Map<*, *> -> listOf(root["flow"])
                    root.containsKey("triggers") || root.containsKey("actions") -> listOf(root)
                    else -> { ctx.err("flows", "\"flows\" dizisi bulunamadı"); emptyList() }
                }
            }
            is List<*> -> root
            else -> { ctx.err("", "JSON nesnesi bekleniyordu"); emptyList() }
        }
        if (flowsRaw.size > 50) ctx.err("flows", "En çok 50 akış içe aktarılabilir")
        val flows = flowsRaw.take(50).mapIndexedNotNull { i, f -> ctx.flow("flows[$i]", f) }
        val ids = flows.groupBy { it.id }.filter { it.value.size > 1 }.keys
        if (ids.isNotEmpty()) ctx.err("flows", "Yinelenen akış kimliği: ${ids.joinToString()}")
        return DecodeResult(flows, ctx.errors, ctx.warnings)
    }

    fun randomId(): String = java.util.UUID.randomUUID().toString().replace("-", "").take(10)

    private class Ctx(val newId: () -> String, val comfortEnabled: Boolean) {
        val errors = ArrayList<Issue>()
        val warnings = ArrayList<Issue>()
        fun err(p: String, m: String, forbidden: Boolean = false) { errors += Issue(p, m, forbidden) }
        fun warn(p: String, m: String) { warnings += Issue(p, m) }

        fun obj(p: String, v: Any?): Map<*, *>? = v as? Map<*, *> ?: run { err(p, "Nesne bekleniyordu"); null }
        fun str(m: Map<*, *>, k: String): String? = when (val v = m[k]) { is String -> v.trim(); is Number, is Boolean -> v.toString(); else -> null }
        fun dbl(m: Map<*, *>, k: String): Double? = when (val v = m[k]) {
            is Number -> v.toDouble().takeIf { it.isFinite() }
            is String -> v.trim().replace(',', '.').toDoubleOrNull()
            else -> null
        }
        fun int(m: Map<*, *>, k: String): Int? = dbl(m, k)?.let { Math.round(it).toInt() }
        fun bool(m: Map<*, *>, k: String, def: Boolean): Boolean = when (val v = m[k]) {
            is Boolean -> v
            is String -> v.equals("true", true) || v == "1" || v.equals("evet", true)
            is Number -> v.toInt() != 0
            else -> def
        }

        fun flow(p: String, raw: Any?): AutomationFlow? {
            val m = obj(p, raw) ?: return null
            val errBefore = errors.size
            var name = str(m, "name").orEmpty()
            if (name.isBlank()) err("$p.name", "Ad gerekli")
            if (name.length > AutomationFlow.MAX_NAME) { warn("$p.name", "Ad ${AutomationFlow.MAX_NAME} karaktere kısaltıldı"); name = name.take(AutomationFlow.MAX_NAME) }
            val id = str(m, "id")?.takeIf { it.matches(Regex("^[A-Za-z0-9_\\-]{1,40}$")) } ?: newId()
            var cd = int(m, "cooldownSec") ?: AutomationFlow.DEFAULT_COOLDOWN_SEC
            if (cd !in AutomationFlow.MIN_COOLDOWN_SEC..AutomationFlow.MAX_COOLDOWN_SEC) {
                warn("$p.cooldownSec", "Yeniden çalışma aralığı 1 sn – 1 gün olmalı; sınıra çekildi")
                cd = cd.coerceIn(AutomationFlow.MIN_COOLDOWN_SEC, AutomationFlow.MAX_COOLDOWN_SEC)
            }
            val trg = (m["triggers"] as? List<*>) ?: run { err("$p.triggers", "Tetik listesi gerekli"); emptyList<Any?>() }
            val cnd = (m["conditions"] as? List<*>) ?: emptyList<Any?>().also { if (m.containsKey("conditions") && m["conditions"] != null) err("$p.conditions", "Dizi bekleniyordu") }
            val act = (m["actions"] as? List<*>) ?: run { err("$p.actions", "Eylem listesi gerekli"); emptyList<Any?>() }
            if (trg.isEmpty() && m["triggers"] is List<*>) err("$p.triggers", "En az bir tetik gerekli")
            if (trg.size > AutomationFlow.MAX_TRIGGERS) err("$p.triggers", "En çok ${AutomationFlow.MAX_TRIGGERS} tetik")
            if (cnd.size > AutomationFlow.MAX_CONDITIONS) err("$p.conditions", "En çok ${AutomationFlow.MAX_CONDITIONS} koşul")
            if (act.isEmpty() && m["actions"] is List<*>) err("$p.actions", "En az bir eylem gerekli")
            if (act.size > AutomationFlow.MAX_ACTIONS) err("$p.actions", "En çok ${AutomationFlow.MAX_ACTIONS} eylem")
            val triggers = trg.mapIndexedNotNull { i, t -> trigger("$p.triggers[$i]", t) }
            val conditions = cnd.mapIndexedNotNull { i, c -> condition("$p.conditions[$i]", c) }
            val actions = act.mapIndexedNotNull { i, a -> action("$p.actions[$i]", a) }
            val sc = (m["shortcut"] as? Map<*, *>)?.let { s ->
                Shortcut(bool(s, "dock", false), bool(s, "widget", false), str(s, "icon")?.takeIf { it.matches(Regex("^[a-z_]{1,24}$")) } ?: "bolt")
            }
            if (sc != null && (sc.dock || sc.widget) && triggers.none { it is Trigger.Button }) {
                warn("$p.shortcut", "Kısayol için \"button\" tetiği eklendi")
            }
            if (errors.size > errBefore) return null
            val finalTriggers = if (sc != null && (sc.dock || sc.widget) && triggers.none { it is Trigger.Button } && triggers.size < AutomationFlow.MAX_TRIGGERS) {
                triggers + Trigger.Button
            } else triggers
            return AutomationFlow(id, name, bool(m, "enabled", true), cd, finalTriggers, conditions, actions, sc)
        }

        fun place(p: String, v: Any?): PlaceSpec? {
            if (v is String) return when (v.lowercase()) {
                "home", "ev" -> PlaceSpec(PlaceSpec.HOME)
                "work", "is", "iş" -> PlaceSpec(PlaceSpec.WORK)
                else -> { err(p, "Bilinmeyen yer \"$v\" (home, work ya da {ref:custom, lat, lon})"); null }
            }
            val m = obj(p, v) ?: return null
            val ref = (str(m, "ref") ?: if (m.containsKey("lat")) PlaceSpec.CUSTOM else null)?.lowercase()
            var r = int(m, "radiusM") ?: 150
            if (r !in PlaceSpec.MIN_RADIUS..PlaceSpec.MAX_RADIUS) { warn("$p.radiusM", "Yarıçap 50–5000 m'ye çekildi"); r = r.coerceIn(PlaceSpec.MIN_RADIUS, PlaceSpec.MAX_RADIUS) }
            return when (ref) {
                PlaceSpec.HOME, PlaceSpec.WORK -> PlaceSpec(ref, radiusM = r)
                PlaceSpec.CUSTOM -> {
                    val lat = dbl(m, "lat"); val lon = dbl(m, "lon")
                    if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) { err(p, "Geçerli lat/lon gerekli"); null }
                    else PlaceSpec(PlaceSpec.CUSTOM, str(m, "name")?.take(30), lat, lon, r)
                }
                else -> { err("$p.ref", "ref: home, work ya da custom"); null }
            }
        }

        fun hm(p: String, v: Any?): Int? {
            if (v is Number) return v.toInt().takeIf { it in 0 until 1440 } ?: run { err(p, "Dakika 0–1439"); null }
            val s = (v as? String)?.trim() ?: run { err(p, "Saat \"SS:DD\" biçiminde olmalı"); return null }
            val mt = Regex("^(\\d{1,2})[:.](\\d{2})$").find(s) ?: run { err(p, "Saat \"SS:DD\" biçiminde olmalı"); return null }
            val h = mt.groupValues[1].toInt(); val mi = mt.groupValues[2].toInt()
            if (h > 23 || mi > 59) { err(p, "Geçersiz saat"); return null }
            return h * 60 + mi
        }

        private val dayNames = mapOf(
            "mon" to 1, "pzt" to 1, "tue" to 2, "sal" to 2, "wed" to 3, "car" to 3, "çar" to 3, "thu" to 4, "per" to 4,
            "fri" to 5, "cum" to 5, "sat" to 6, "cmt" to 6, "sun" to 7, "paz" to 7,
        )
        fun days(p: String, v: Any?): Set<Int>? {
            if (v == null) return emptySet()
            val l = v as? List<*> ?: run { err(p, "Gün dizisi bekleniyordu (1=Pzt … 7=Paz)"); return null }
            val out = mutableSetOf<Int>()
            for (d in l) {
                val n = when (d) {
                    is Number -> d.toInt()
                    is String -> d.trim().toIntOrNull() ?: dayNames[d.trim().lowercase().take(3)]
                    else -> null
                }
                if (n == null || n !in 1..7) { err(p, "Geçersiz gün \"$d\" (1=Pzt … 7=Paz)"); return null }
                out += n
            }
            return out
        }

        fun gear(p: String, v: Any?): Gear? = when ((v as? String)?.trim()?.uppercase()) {
            "P" -> Gear.P; "R" -> Gear.R; "N" -> Gear.N; "D" -> Gear.D
            else -> { err(p, "Vites P, R, N ya da D olmalı"); null }
        }

        fun signal(p: String, v: String?): Signal? {
            val s = when (v?.lowercase()) {
                "speed", "hiz" -> Signal.SPEED_KMH
                "grade", "slope", "egim" -> Signal.GRADE_PCT
                "decel", "brake", "hard_brake", "fren" -> Signal.DECEL_MS2
                "soc", "battery", "pil" -> Signal.SOC_PCT
                "range", "menzil" -> Signal.RANGE_KM
                "power", "guc" -> Signal.POWER_KW
                "outside_temp", "temp", "sicaklik" -> Signal.OUTSIDE_TEMP_C
                "rain", "precip", "yagis", "yagmur" -> Signal.PRECIP_MMH
                "drive_time", "driving_min", "surus_suresi" -> Signal.DRIVE_MIN
                "sun", "sun_elevation", "gunes" -> Signal.SUN_ELEV_DEG
                else -> Signal.of(v)
            }
            if (s == null) err(p, "Bilinmeyen sinyal \"$v\" (${Signal.entries.joinToString { it.id }})")
            return s
        }

        fun dir(p: String, m: Map<*, *>): Direction? {
            val d = str(m, "direction") ?: return Direction.UP
            return Direction.of(d.lowercase()) ?: run { err("$p.direction", "direction: up ya da down"); null }
        }

        fun trigger(p: String, raw: Any?): Trigger? {
            val m = obj(p, raw) ?: return null
            return when (val type = str(m, "type")?.lowercase()) {
                "button" -> Trigger.Button
                "startup" -> StartupSource.of(str(m, "source")?.lowercase() ?: "any")?.let { Trigger.Startup(it) }
                    ?: run { err("$p.source", "source: app, vehicle ya da any"); null }
                "battery" -> {
                    val pct = int(m, "percent")
                    if (pct == null || pct !in 1..100) { err("$p.percent", "Yüzde 1–100"); null }
                    else dir(p, m)?.let { Trigger.Battery(pct, it) }
                }
                "time" -> {
                    val at = hm("$p.at", m["at"]); val d = days("$p.days", m["days"])
                    if (at == null || d == null) null else Trigger.Time(at, d)
                }
                "geofence" -> {
                    val pl = place("$p.place", m["place"])
                    val ev = str(m, "event")?.lowercase() ?: "enter"
                    if (ev != "enter" && ev != "exit") { err("$p.event", "event: enter ya da exit"); null }
                    else pl?.let { Trigger.Geofence(it, ev == "enter") }
                }
                "gear" -> gear("$p.to", m["to"] ?: "P")?.let { Trigger.GearChange(it) }
                "threshold" -> {
                    val s = signal("$p.signal", str(m, "signal")); val v = dbl(m, "value")
                    if (v == null) err("$p.value", "Eşik değeri gerekli")
                    val hold = int(m, "holdSec") ?: 0
                    if (hold !in 0..MAX_HOLD_SEC) { err("$p.holdSec", "Süre 0–$MAX_HOLD_SEC sn"); null }
                    else if (s != null && v != null && v !in s.min..s.max) { err("$p.value", "${s.label} için ${AutomationText.num(s.min)}–${AutomationText.num(s.max)}"); null }
                    else if (s == null || v == null) null else dir(p, m)?.let { Trigger.Threshold(s, v, it, hold) }
                }
                "media_key" -> {
                    val k = MediaKey.of(str(m, "key")?.lowercase())
                    val pr = Press.of(str(m, "press")?.lowercase() ?: "short")
                    if (k == null) { err("$p.key", "key: play_pause, next ya da previous"); null }
                    else if (pr == null) { err("$p.press", "press: short ya da long"); null }
                    else Trigger.MediaKeyPress(k, pr)
                }
                "bluetooth" -> {
                    val ev = connEvent(p, m) ?: return null
                    val dev = str(m, "device")?.takeIf { it.isNotBlank() }
                    if (dev != null && dev.length > 64) { err("$p.device", "Cihaz adı en çok 64 karakter"); null }
                    else Trigger.Bluetooth(ev, dev)
                }
                "wifi" -> {
                    val ev = connEvent(p, m) ?: return null
                    val ssid = str(m, "ssid")?.takeIf { it.isNotBlank() }
                    if (ssid != null && ssid.length > 32) { err("$p.ssid", "SSID en çok 32 karakter"); null }
                    else Trigger.Wifi(ev, ssid)
                }
                null -> { err("$p.type", "Tetik türü gerekli"); null }
                else -> { err("$p.type", "Bilinmeyen tetik \"$type\""); null }
            }
        }

        /** "event": connected | disconnected (varsayılan connected). */
        fun connEvent(p: String, m: Map<*, *>): Boolean? = when (str(m, "event")?.lowercase() ?: "connected") {
            "connected", "connect", "baglandi" -> true
            "disconnected", "disconnect", "ayrildi" -> false
            else -> { err("$p.event", "event: connected ya da disconnected"); null }
        }

        fun range(p: String, m: Map<*, *>, s: Signal): Condition? {
            val lo = dbl(m, "min"); val hi = dbl(m, "max")
            if (lo == null && hi == null) { err(p, "min ya da max gerekli"); return null }
            if (lo != null && hi != null && lo > hi) { err(p, "min, max'tan büyük olamaz"); return null }
            return Condition.Range(s, lo, hi)
        }

        fun condition(p: String, raw: Any?): Condition? {
            val m = obj(p, raw) ?: return null
            return when (val type = str(m, "type")?.lowercase()) {
                "range" -> signal("$p.signal", str(m, "signal"))?.let { range(p, m, it) }
                "battery" -> range(p, m, Signal.SOC_PCT)
                "outside_temp" -> range(p, m, Signal.OUTSIDE_TEMP_C)
                "speed" -> range(p, m, Signal.SPEED_KMH)
                "time_range" -> {
                    val f = hm("$p.from", m["from"]); val t = hm("$p.to", m["to"]); val d = days("$p.days", m["days"])
                    if (f == null || t == null || d == null) null else Condition.TimeRange(f, t, d)
                }
                "location" -> place("$p.place", m["place"])?.let { Condition.Location(it, bool(m, "inside", true)) }
                "gear" -> {
                    val l = m["in"] as? List<*>
                    if (l.isNullOrEmpty()) { err("$p.in", "Vites listesi gerekli (ör. [\"P\"])"); null }
                    else {
                        val g = l.mapIndexed { i, x -> gear("$p.in[$i]", x) }
                        if (g.any { it == null }) null else Condition.GearIn(g.filterNotNull().toSet())
                    }
                }
                null -> { err("$p.type", "Koşul türü gerekli"); null }
                else -> { err("$p.type", "Bilinmeyen koşul \"$type\""); null }
            }
        }

        fun action(p: String, raw: Any?): Action? {
            val m = obj(p, raw) ?: return null
            val type = str(m, "type") ?: run { err("$p.type", "Eylem türü gerekli"); return null }
            if (AutomationSafety.normalizeType(type) == AutomationSafety.COMFORT_ACTION) {
                AutomationSafety.comfortProblem(comfortEnabled)?.let { err("$p.type", it); return null }
                return when (val d = ComfortCommandCodec.decode(m)) {
                    is ComfortCommandCodec.Decoded.Ok -> Action.Comfort(d.command)
                    is ComfortCommandCodec.Decoded.Error -> { err("$p.${d.field}", d.message, forbidden = d.drivingDynamics); null }
                }
            }
            if (AutomationSafety.isForbiddenActionType(type, comfortEnabled)) {
                err("$p.type", "\"$type\" araca yazma eylemidir; bivaydi araca komut göndermez. Reddedildi.", forbidden = true)
                return null
            }
            return when (AutomationSafety.normalizeType(type)) {
                "open_screen" -> {
                    val r = str(m, "route")?.lowercase()
                    if (r == null || !AutomationSafety.isValidRoute(r)) { err("$p.route", "Geçerli ekran kimliği gerekli"); null } else Action.OpenScreen(r)
                }
                "home_layout" -> {
                    val s = HomeStyle.of(str(m, "style")?.lowercase()); val md = HomeMode.of(str(m, "mode")?.lowercase() ?: "all")
                    if (s == null) { err("$p.style", "style: ${HomeStyle.entries.joinToString { it.id }}"); null }
                    else if (md == null) { err("$p.mode", "mode: ${HomeMode.entries.joinToString { it.id }}"); null }
                    else Action.HomeLayout(s, md)
                }
                "split" -> {
                    if (bool(m, "off", false)) Action.Split(off = true)
                    else {
                        val a = str(m, "first")?.lowercase(); val b = str(m, "second")?.lowercase()
                        val ratio = dbl(m, "ratio")?.toFloat()
                        when {
                            a == null || b == null || !AutomationSafety.isValidRoute(a) || !AutomationSafety.isValidRoute(b) -> { err(p, "first ve second ekran kimlikleri gerekli (ya da off:true)"); null }
                            a == b -> { err(p, "İki bölme aynı olamaz"); null }
                            ratio != null && ratio !in 0.2f..0.8f -> { err("$p.ratio", "Oran 0.2–0.8"); null }
                            else -> Action.Split(a, b, ratio)
                        }
                    }
                }
                "notify" -> {
                    val t = str(m, "title").orEmpty()
                    val style = str(m, "style")?.lowercase() ?: "banner"
                    when {
                        t.isBlank() -> { err("$p.title", "Başlık gerekli"); null }
                        style != "banner" && style != "notification" -> { err("$p.style", "style: banner ya da notification"); null }
                        else -> Action.Notify(t.take(60), str(m, "text").orEmpty().take(200), style == "banner")
                    }
                }
                "sound" -> {
                    val f = str(m, "file")?.takeIf { it.isNotBlank() }
                    if (f != null) {
                        if (!(f.startsWith("/") || f.startsWith("content://")) || f.contains("..") || f.length > 300) { err("$p.file", "Mutlak dosya yolu ya da content:// gerekli"); null }
                        else Action.Sound(null, f)
                    } else Tone.of(str(m, "tone")?.lowercase() ?: "chime")?.let { Action.Sound(it) }
                        ?: run { err("$p.tone", "tone: ${Tone.entries.joinToString { it.id }}"); null }
                }
                "media" -> MediaCommand.of(str(m, "command")?.lowercase())?.let { Action.Media(it) }
                    ?: run { err("$p.command", "command: ${MediaCommand.entries.joinToString { it.id }}"); null }
                "open_music" -> MusicApp.of(str(m, "app")?.lowercase())?.let { Action.OpenMusic(it) }
                    ?: run { err("$p.app", "app: spotify ya da ytmusic"); null }
                "navigate" -> place("$p.place", m["place"])?.let { Action.Navigate(it) }
                "http" -> {
                    val url = str(m, "url").orEmpty()
                    val method = (str(m, "method") ?: "POST").uppercase()
                    val body = str(m, "body")
                    val to = int(m, "timeoutSec") ?: 8
                    val prob = HttpPolicy.urlProblem(url)
                    when {
                        prob != null -> { err("$p.url", prob); null }
                        method !in HttpPolicy.METHODS -> { err("$p.method", "Yalnız GET ya da POST"); null }
                        body != null && body.length > HttpPolicy.MAX_BODY -> { err("$p.body", "Gövde en çok ${HttpPolicy.MAX_BODY} karakter"); null }
                        to !in HttpPolicy.MIN_TIMEOUT..HttpPolicy.MAX_TIMEOUT -> { err("$p.timeoutSec", "Zaman aşımı 1–30 sn"); null }
                        else -> Action.Http(method, url.trim(), body?.takeIf { method == "POST" }, to)
                    }
                }
                "dashcam" -> DashcamCommand.of(str(m, "command")?.lowercase())?.let { Action.Dashcam(it) }
                    ?: run { err("$p.command", "command: start, stop ya da mark"); null }
                "launch_app" -> {
                    val pkg = str(m, "package").orEmpty()
                    val prob = AutomationSafety.packageProblem(pkg)
                    if (prob != null) { err("$p.package", prob, forbidden = prob.startsWith("Araç")); null } else Action.LaunchApp(pkg)
                }
                "carlink_event" -> {
                    val e = str(m, "event").orEmpty()
                    if (!e.matches(Regex("^[a-z0-9_\\-]{1,40}$"))) { err("$p.event", "Olay adı: küçük harf, rakam, _ ya da - (en çok 40)"); null }
                    else Action.CarLinkEvent(e, str(m, "message")?.take(200))
                }
                "speak" -> {
                    val t = str(m, "text").orEmpty()
                    if (t.isBlank()) { err("$p.text", "Okunacak metin gerekli"); null } else Action.Speak(t.take(200))
                }
                "sentry" -> Action.Sentry(bool(m, "on", true))
                "navigate_charger" -> {
                    val r = int(m, "radiusKm") ?: 15
                    if (r !in 1..50) { err("$p.radiusKm", "Arama yarıçapı 1–50 km"); null } else Action.NavigateCharger(r)
                }
                "app_theme" -> ThemeChoice.of(str(m, "theme")?.lowercase())?.let { Action.AppTheme(it) }
                    ?: run { err("$p.theme", "theme: ${ThemeChoice.entries.joinToString { it.id }}"); null }
                else -> { err("$p.type", "Bilinmeyen eylem \"$type\" (izinli: ${AutomationSafety.ALLOWED_ACTIONS.joinToString()})"); null }
            }
        }
    }

    // ------------------------------------------------------------------ kodlama

    fun encodeDocument(flows: List<AutomationFlow>, pretty: Boolean = true): String =
        MiniJson.write(linkedMapOf("schema" to SCHEMA, "version" to VERSION, "flows" to flows.map(::flowMap)), pretty)

    fun encodeFlow(f: AutomationFlow, pretty: Boolean = true): String = MiniJson.write(flowMap(f), pretty)

    fun flowMap(f: AutomationFlow): Map<String, Any?> = linkedMapOf<String, Any?>(
        "id" to f.id, "name" to f.name, "enabled" to f.enabled, "cooldownSec" to f.cooldownSec,
        "triggers" to f.triggers.map(::triggerMap),
        "conditions" to f.conditions.map(::conditionMap),
        "actions" to f.actions.map(::actionMap),
    ).apply { f.shortcut?.let { put("shortcut", linkedMapOf("dock" to it.dock, "widget" to it.widget, "icon" to it.icon)) } }

    fun placeMap(p: PlaceSpec): Map<String, Any?> = linkedMapOf<String, Any?>("ref" to p.ref).apply {
        if (p.ref == PlaceSpec.CUSTOM) { p.name?.let { put("name", it) }; put("lat", p.lat); put("lon", p.lon) }
        put("radiusM", p.radiusM)
    }

    fun triggerMap(t: Trigger): Map<String, Any?> = when (t) {
        Trigger.Button -> linkedMapOf("type" to "button")
        is Trigger.Startup -> linkedMapOf("type" to "startup", "source" to t.source.id)
        is Trigger.Battery -> linkedMapOf("type" to "battery", "percent" to t.percent, "direction" to t.direction.id)
        is Trigger.Time -> linkedMapOf("type" to "time", "at" to AutomationText.hm(t.minuteOfDay), "days" to t.days.sorted())
        is Trigger.Geofence -> linkedMapOf("type" to "geofence", "place" to placeMap(t.place), "event" to if (t.enter) "enter" else "exit")
        is Trigger.GearChange -> linkedMapOf("type" to "gear", "to" to t.to.name)
        is Trigger.Threshold -> linkedMapOf<String, Any?>("type" to "threshold", "signal" to t.signal.id, "value" to t.value, "direction" to t.direction.id)
            .apply { if (t.holdSec > 0) put("holdSec", t.holdSec) }
        is Trigger.MediaKeyPress -> linkedMapOf("type" to "media_key", "key" to t.key.id, "press" to t.press.id)
        is Trigger.Bluetooth -> linkedMapOf<String, Any?>("type" to "bluetooth", "event" to if (t.connected) "connected" else "disconnected")
            .apply { t.device?.let { put("device", it) } }
        is Trigger.Wifi -> linkedMapOf<String, Any?>("type" to "wifi", "event" to if (t.connected) "connected" else "disconnected")
            .apply { t.ssid?.let { put("ssid", it) } }
    }

    fun conditionMap(c: Condition): Map<String, Any?> = when (c) {
        is Condition.Range -> linkedMapOf<String, Any?>("type" to "range", "signal" to c.signal.id).apply {
            c.min?.let { put("min", it) }; c.max?.let { put("max", it) }
        }
        is Condition.TimeRange -> linkedMapOf<String, Any?>("type" to "time_range", "from" to AutomationText.hm(c.fromMin), "to" to AutomationText.hm(c.toMin))
            .apply { if (c.days.isNotEmpty()) put("days", c.days.sorted()) }
        is Condition.Location -> linkedMapOf("type" to "location", "place" to placeMap(c.place), "inside" to c.inside)
        is Condition.GearIn -> linkedMapOf("type" to "gear", "in" to c.gears.map { it.name }.sorted())
    }

    fun actionMap(a: Action): Map<String, Any?> = when (a) {
        is Action.OpenScreen -> linkedMapOf("type" to "open_screen", "route" to a.route)
        is Action.HomeLayout -> linkedMapOf("type" to "home_layout", "style" to a.style.id, "mode" to a.mode.id)
        is Action.Split -> if (a.off) linkedMapOf("type" to "split", "off" to true)
            else linkedMapOf<String, Any?>("type" to "split", "first" to a.first, "second" to a.second).apply { a.ratio?.let { put("ratio", it.toDouble()) } }
        is Action.Notify -> linkedMapOf("type" to "notify", "title" to a.title, "text" to a.text, "style" to if (a.banner) "banner" else "notification")
        is Action.Sound -> if (a.file != null) linkedMapOf("type" to "sound", "file" to a.file) else linkedMapOf("type" to "sound", "tone" to (a.tone ?: Tone.CHIME).id)
        is Action.Media -> linkedMapOf("type" to "media", "command" to a.command.id)
        is Action.OpenMusic -> linkedMapOf("type" to "open_music", "app" to a.app.id)
        is Action.Navigate -> linkedMapOf("type" to "navigate", "place" to placeMap(a.place))
        is Action.Http -> linkedMapOf<String, Any?>("type" to "http", "method" to a.method, "url" to a.url).apply {
            a.body?.let { put("body", it) }; put("timeoutSec", a.timeoutSec)
        }
        is Action.Dashcam -> linkedMapOf("type" to "dashcam", "command" to a.command.id)
        is Action.LaunchApp -> linkedMapOf("type" to "launch_app", "package" to a.packageName)
        is Action.CarLinkEvent -> linkedMapOf<String, Any?>("type" to "carlink_event", "event" to a.event).apply { a.message?.let { put("message", it) } }
        is Action.Speak -> linkedMapOf("type" to "speak", "text" to a.text)
        is Action.Sentry -> linkedMapOf("type" to "sentry", "on" to a.on)
        is Action.NavigateCharger -> linkedMapOf("type" to "navigate_charger", "radiusKm" to a.radiusKm)
        is Action.AppTheme -> linkedMapOf("type" to "app_theme", "theme" to a.theme.id)
        is Action.Comfort -> linkedMapOf<String, Any?>("type" to AutomationSafety.COMFORT_ACTION).apply { putAll(ComfortCommandCodec.encode(a.command)) }
    }
}
