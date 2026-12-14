package com.bivaydi.premium.feature.launcher.studio

/*
 * Kadran Atölyesi — bildirimsel gösterge tasarım dili ("bivaydi-kadran", sürüm 1).
 *
 * Bir tasarım, 1920×720 tasarım birimli tuvale yerleştirilmiş öğelerden oluşan bir JSON'dur. Tuval göstergeye
 * (ya da önizlemeye) orantılı ölçeklenir. Öğeler dizideki sırayla çizilir (sonraki üstte). Bu dosya saf Kotlin'dir:
 * model, şema tablosu, doğrulayıcı ve renk çözümü birim testlidir; çizim KadranRenderer.kt'de.
 */

const val KADRAN_FORMAT = "bivaydi-kadran"
const val KADRAN_VERSION = 1
const val KADRAN_W = 1920f
const val KADRAN_H = 720f

// ------------------------------------------------------------------ renk

/** Renk değeri: sabit ARGB, adlı renk (@accent) ya da gece/gündüz çifti. */
sealed interface KColor {
    data class Fixed(val argb: Long) : KColor
    data class Named(val name: String) : KColor
    data class DayNight(val day: KColor, val night: KColor) : KColor
}

object KColors {
    /**
     * Paletten gelen yerleşik adlar (uygulamanın gece/gündüz paleti ve "Kadran temayı izlesin" açıkken seçili temayı izler):
     * `@accent` tema vurgusu, `@accent2` ikincil vurgu, `@glow` vurgu parıltısı (%28), `@surface`/`@material` kart ve cam,
     * `@canvas` zemin. Anlam renkleri (`@green`, `@orange`, `@red`) temadan bağımsızdır.
     */
    val BUILTIN = listOf(
        "accent", "accent2", "glow", "canvas", "material",
        "label", "secondary", "tertiary", "fill", "surface", "separator",
        "blue", "green", "orange", "red", "indigo", "purple", "teal", "pink", "gray", "white", "black", "transparent",
    )
    private val HEX = Regex("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")
    private val NAME = Regex("^@[a-zA-Z][a-zA-Z0-9_]{0,23}$")

    fun parseHex(s: String): Long? {
        if (!HEX.matches(s)) return null
        val h = s.substring(1)
        return if (h.length == 6) (0xFF000000L or h.toLong(16)) else h.toLong(16)
    }

    fun isNameSyntax(s: String) = NAME.matches(s)

    /**
     * Rengi ARGB'ye çözer. [custom] = tasarımın `colors` tablosu, [builtin] = palet adından ARGB.
     * Adlı renk zinciri en çok 4 adım izlenir (döngü koruması); çözülemezse null.
     */
    fun resolve(c: KColor?, dark: Boolean, custom: Map<String, KColor>, builtin: (String) -> Long?, hops: Int = 0): Long? = when (c) {
        null -> null
        is KColor.Fixed -> c.argb
        is KColor.DayNight -> resolve(if (dark) c.night else c.day, dark, custom, builtin, hops)
        is KColor.Named -> if (hops > 4) null else custom[c.name]?.let { resolve(it, dark, custom, builtin, hops + 1) } ?: builtin(c.name)
    }
}

// ------------------------------------------------------------------ veri bağlama

enum class BindKind { NUMBER, TEXT }

/** Veri bağlama anahtarı. Sayısal olanlar yay/bar için, hepsi metin şablonunda `{anahtar}` olarak kullanılabilir. */
enum class KBind(val key: String, val kind: BindKind, val doc: String) {
    SPEED("speed", BindKind.NUMBER, "hız, km/s (GPS; her zaman var)"),
    SOC("soc", BindKind.NUMBER, "batarya %, doğrulanmamışsa boş (—)"),
    RANGE("range", BindKind.NUMBER, "menzil km, doğrulanmamışsa boş"),
    POWER("power", BindKind.NUMBER, "güç kW; eksi = rejenerasyon/şarj; doğrulanmamışsa boş"),
    HEADING("heading", BindKind.NUMBER, "gidiş yönü derece (0 = kuzey)"),
    ALTITUDE("altitude", BindKind.NUMBER, "GPS rakımı m"),
    NAV_DISTANCE("nav.distance", BindKind.NUMBER, "sıradaki dönüşe metre"),
    NAV_THEN_DISTANCE("nav.then.distance", BindKind.NUMBER, "ilk dönüşten sonraki dönüşe metre"),
    NAV_REMAINING_KM("nav.remainingKm", BindKind.NUMBER, "hedefe kalan km"),
    NAV_REMAINING_MIN("nav.remainingMin", BindKind.NUMBER, "hedefe kalan dakika"),
    NAV_LIMIT("nav.limit", BindKind.NUMBER, "yolun hız sınırı km/s"),
    NAV_CAMERA("nav.camera", BindKind.NUMBER, "önündeki hız kamerasına metre"),
    GEAR("gear", BindKind.TEXT, "vites P/R/N/D, doğrulanmamışsa —"),
    CLOCK("clock", BindKind.TEXT, "saat SS:dd"),
    DATE("date", BindKind.TEXT, "tarih, ör. 7 Ara Pzt"),
    HEADING_DIR("heading.dir", BindKind.TEXT, "pusula yönü K, KD, D, GD, G, GB, B, KB"),
    NAV_NEXT("nav.next", BindKind.TEXT, "sıradaki dönüş özeti: \"350 m · Sağa dön · Sokak\""),
    NAV_STREET("nav.street", BindKind.TEXT, "sıradaki dönüşün sokak adı"),
    NAV_MANEUVER("nav.maneuver", BindKind.TEXT, "sıradaki manevra metni, ör. Sağa dön"),
    NAV_DISTANCE_TEXT("nav.distanceText", BindKind.TEXT, "sıradaki dönüşe mesafe metni, ör. 350 m / 1,2 km"),
    NAV_THEN("nav.then", BindKind.TEXT, "ardından gelen dönüş özeti"),
    NAV_ETA("nav.eta", BindKind.TEXT, "varış saati SS:dd");

    companion object {
        private val byKey = entries.associateBy { it.key }
        fun of(key: String): KBind? = byKey[key]
        val NUMERIC = entries.filter { it.kind == BindKind.NUMBER }
    }
}

/** Görünürlük koşulu (`when`): dizi verilirse hepsi sağlanmalı (VE). */
enum class KWhen(val key: String, val doc: String) {
    ALWAYS("always", "her zaman (varsayılan)"),
    DAY("day", "gündüz görünümünde"),
    NIGHT("night", "gece görünümünde"),
    NAV("nav", "rota varken"),
    NO_NAV("noNav", "rota yokken"),
    MOVING("moving", "hız > 5 km/s"),
    PARKED("parked", "hız ≤ 5 km/s"),
    CHARGING("charging", "şarj olurken (doğrulanmış veri)"),
    OVER_LIMIT("overLimit", "hız sınırı %5 aşılınca"),
    LOW_BATTERY("lowBattery", "batarya < %20"),
    CAMERA("camera", "önde hız kamerası varken");

    companion object {
        private val byKey = entries.associateBy { it.key }
        fun of(key: String): KWhen? = byKey[key]
    }
}

// ------------------------------------------------------------------ öğe türleri ve şema tablosu

enum class PropKind { NUMBER, INT, BOOL, TEXT, COLOR, COLOR_LIST, BIND, ENUM, TEMPLATE, WHEN }

data class PropDef(
    val key: String,
    val kind: PropKind,
    val doc: String,
    val min: Double = -1e9,
    val max: Double = 1e9,
    val values: List<String> = emptyList(),
    val required: Boolean = false,
)

private val WEIGHTS = listOf("thin", "light", "regular", "medium", "semibold", "bold", "heavy")
private val ALIGNS = listOf("left", "center", "right")
val KADRAN_ICONS = listOf(
    "bolt", "battery", "leaf", "clock", "pin", "flag", "camera", "warning", "compass", "mountain",
    "road", "signal-left", "signal-right", "plug", "thermometer", "moon", "sun",
)
private val COLOR_DOC = "renk: \"#RRGGBB\", \"#AARRGGBB\", \"@ad\" ya da {\"day\":…,\"night\":…}"

enum class KType(val key: String, val doc: String, val props: List<PropDef>) {
    SPEED("speed", "Büyük hız sayısı (her tasarımda zorunlu, her zaman görünür)", listOf(
        PropDef("size", PropKind.NUMBER, "yazı boyu (birim)", 20.0, 400.0),
        PropDef("weight", PropKind.ENUM, "kalınlık", values = WEIGHTS),
        PropDef("align", PropKind.ENUM, "hizalama", values = ALIGNS),
        PropDef("color", PropKind.COLOR, COLOR_DOC),
        PropDef("limitColor", PropKind.COLOR, "sınır aşılınca renk (varsayılan @red)"),
        PropDef("unit", PropKind.BOOL, "altta KM/S etiketi (varsayılan true)"),
    )),
    ARC("arc", "Kadran yayı: sayısal veriyi yay boyunca doldurur", listOf(
        PropDef("bind", PropKind.BIND, "sayısal veri", required = true),
        PropDef("min", PropKind.NUMBER, "alt değer (varsayılan 0)"),
        PropDef("max", PropKind.NUMBER, "üst değer (varsayılan 200)"),
        PropDef("zero", PropKind.NUMBER, "dolgunun başladığı değer (güç için 0)"),
        PropDef("start", PropKind.NUMBER, "başlangıç açısı derece, 0 = sağ, 90 = alt (varsayılan 135)", -360.0, 360.0),
        PropDef("sweep", PropKind.NUMBER, "yay açısı (varsayılan 270)", 10.0, 360.0),
        PropDef("thickness", PropKind.NUMBER, "çizgi kalınlığı (varsayılan 20)", 1.0, 120.0),
        PropDef("color", PropKind.COLOR, COLOR_DOC),
        PropDef("gradient", PropKind.COLOR_LIST, "2-4 renkli geçiş (color yerine)"),
        PropDef("negativeColor", PropKind.COLOR, "zero altındaki değerler (rejen) için renk"),
        PropDef("track", PropKind.COLOR, "boş yay rengi (varsayılan @fill)"),
        PropDef("ticks", PropKind.INT, "çentik sayısı 0-60", 0.0, 60.0),
        PropDef("glow", PropKind.BOOL, "gece hafif parıltı"),
    )),
    BAR("bar", "Düz bar ya da LED bloklar", listOf(
        PropDef("bind", PropKind.BIND, "sayısal veri", required = true),
        PropDef("min", PropKind.NUMBER, "alt değer"),
        PropDef("max", PropKind.NUMBER, "üst değer"),
        PropDef("zero", PropKind.NUMBER, "dolgunun başladığı değer"),
        PropDef("direction", PropKind.ENUM, "yön", values = listOf("horizontal", "vertical")),
        PropDef("color", PropKind.COLOR, COLOR_DOC),
        PropDef("gradient", PropKind.COLOR_LIST, "2-4 renkli geçiş"),
        PropDef("negativeColor", PropKind.COLOR, "zero altı renk"),
        PropDef("track", PropKind.COLOR, "boş bar rengi"),
        PropDef("segments", PropKind.INT, "LED blok sayısı 0-40 (0 = düz)", 0.0, 40.0),
        PropDef("corner", PropKind.NUMBER, "köşe yarıçapı", 0.0, 360.0),
    )),
    TEXT("text", "Metin; {bağlama} yer tutucularıyla canlı değer", listOf(
        PropDef("text", PropKind.TEMPLATE, "ör. \"Varış {nav.eta} · {nav.remainingKm} km\"", required = true),
        PropDef("size", PropKind.NUMBER, "yazı boyu", 8.0, 400.0),
        PropDef("weight", PropKind.ENUM, "kalınlık", values = WEIGHTS),
        PropDef("align", PropKind.ENUM, "hizalama", values = ALIGNS),
        PropDef("font", PropKind.ENUM, "display = rakam yazısı, text = gövde, caps = aralıklı büyük harf", values = listOf("display", "text", "caps")),
        PropDef("color", PropKind.COLOR, COLOR_DOC),
        PropDef("maxLines", PropKind.INT, "en çok satır 1-3", 1.0, 3.0),
    )),
    ICON("icon", "Simge", listOf(
        PropDef("icon", PropKind.ENUM, "simge adı", values = KADRAN_ICONS, required = true),
        PropDef("color", PropKind.COLOR, COLOR_DOC),
    )),
    MAP("map", "Canlı harita yuvası (uygulamanın kendi haritası)", listOf(
        PropDef("corner", PropKind.NUMBER, "köşe yarıçapı", 0.0, 360.0),
        PropDef("border", PropKind.COLOR, "kenar rengi"),
    )),
    GEAR("gear", "Vites P R N D", listOf(
        PropDef("style", PropKind.ENUM, "row = PRND sırası, single = yalnız etkin vites", values = listOf("row", "single")),
        PropDef("size", PropKind.NUMBER, "yazı boyu", 8.0, 300.0),
        PropDef("color", PropKind.COLOR, "etkin vites rengi"),
        PropDef("dimColor", PropKind.COLOR, "diğer vitesler"),
    )),
    BATTERY("battery", "Batarya göstergesi", listOf(
        PropDef("style", PropKind.ENUM, "gösterim", values = listOf("ring", "bar", "text")),
        PropDef("thickness", PropKind.NUMBER, "halka/bar kalınlığı", 1.0, 120.0),
        PropDef("color", PropKind.COLOR, "dolu renk (düşükte otomatik turuncu)"),
        PropDef("track", PropKind.COLOR, "boş renk"),
        PropDef("showText", PropKind.BOOL, "yüzde yazısı (varsayılan true)"),
        PropDef("size", PropKind.NUMBER, "yazı boyu", 8.0, 300.0),
    )),
    RANGE("range", "Menzil (km)", listOf(
        PropDef("size", PropKind.NUMBER, "yazı boyu", 8.0, 300.0),
        PropDef("weight", PropKind.ENUM, "kalınlık", values = WEIGHTS),
        PropDef("align", PropKind.ENUM, "hizalama", values = ALIGNS),
        PropDef("color", PropKind.COLOR, COLOR_DOC),
        PropDef("label", PropKind.BOOL, "altta \"menzil\" etiketi"),
    )),
    CLOCK("clock", "Saat", listOf(
        PropDef("size", PropKind.NUMBER, "yazı boyu", 8.0, 300.0),
        PropDef("weight", PropKind.ENUM, "kalınlık", values = WEIGHTS),
        PropDef("align", PropKind.ENUM, "hizalama", values = ALIGNS),
        PropDef("color", PropKind.COLOR, COLOR_DOC),
    )),
    NAV("nav", "Navigasyon kartı: ok + mesafe + sokak, isteğe bağlı \"ardından\" ve varış", listOf(
        PropDef("style", PropKind.ENUM, "card = büyük kart, pill = kapsül, minimal = yalnız ok ve mesafe", values = listOf("card", "pill", "minimal")),
        PropDef("showThen", PropKind.BOOL, "ardından gelen dönüş (varsayılan true)"),
        PropDef("showEta", PropKind.BOOL, "varış/kalan km/süre satırı (varsayılan false)"),
        PropDef("color", PropKind.COLOR, "ok kutusu rengi (varsayılan @accent)"),
        PropDef("material", PropKind.BOOL, "cam kart zemini (varsayılan true)"),
    )),
    ALERTS("alerts", "Uyarı alanı: hız kamerası, sınır aşımı, düşük batarya, örnek/DEMO verisi", listOf(
        PropDef("size", PropKind.NUMBER, "yazı boyu", 8.0, 120.0),
        PropDef("align", PropKind.ENUM, "hizalama", values = ALIGNS),
    )),
    LIMIT("limit", "Hız sınırı rozeti (yalnız sınır biliniyorsa görünür)", listOf()),
    PANEL("panel", "Süs/kart zemini (dikdörtgen)", listOf(
        PropDef("color", PropKind.COLOR, COLOR_DOC),
        PropDef("gradient", PropKind.COLOR_LIST, "2-4 renkli geçiş"),
        PropDef("direction", PropKind.ENUM, "geçiş yönü", values = listOf("horizontal", "vertical", "radial")),
        PropDef("corner", PropKind.NUMBER, "köşe yarıçapı", 0.0, 360.0),
        PropDef("border", PropKind.COLOR, "kenar rengi"),
        PropDef("material", PropKind.BOOL, "uygulamanın cam kart stili"),
    )),
    LAYER("layer", "Kadran katmanı yuvası: scene = sürüş sahnesi (şeritler, çevredeki araçlar; ayarlardan açıksa). Sinyal kamerası penceresi kendiliğinden en üstte çıkar, yuva gerekmez", listOf(
        PropDef("layer", PropKind.ENUM, "katman kimliği", values = listOf("scene"), required = true),
    ));

    companion object {
        private val byKey = entries.associateBy { it.key }
        fun of(key: String): KType? = byKey[key]

        /** Her öğede geçerli ortak alanlar. */
        val COMMON = listOf(
            PropDef("type", PropKind.TEXT, "öğe türü", required = true),
            PropDef("id", PropKind.TEXT, "isteğe bağlı ad"),
            PropDef("x", PropKind.NUMBER, "sol kenar 0-1920", 0.0, 1920.0, required = true),
            PropDef("y", PropKind.NUMBER, "üst kenar 0-720", 0.0, 720.0, required = true),
            PropDef("w", PropKind.NUMBER, "genişlik", 1.0, 1920.0, required = true),
            PropDef("h", PropKind.NUMBER, "yükseklik", 1.0, 720.0, required = true),
            PropDef("when", PropKind.WHEN, "görünürlük koşulu ya da koşul dizisi"),
            PropDef("opacity", PropKind.NUMBER, "saydamlık 0-1", 0.0, 1.0),
        )
    }
}

// ------------------------------------------------------------------ model

data class KElement(
    val type: KType,
    val id: String?,
    val x: Float, val y: Float, val w: Float, val h: Float,
    val show: List<KWhen>,
    val opacity: Float,
    /** Türe özel alanlar (doğrulanmış): Double, Int, Boolean, String, KColor, List<KColor>, KBind. */
    val props: Map<String, Any>,
) {
    fun num(k: String, d: Float): Float = (props[k] as? Double)?.toFloat() ?: d
    fun int(k: String, d: Int): Int = props[k] as? Int ?: d
    fun bool(k: String, d: Boolean): Boolean = props[k] as? Boolean ?: d
    fun str(k: String, d: String): String = props[k] as? String ?: d
    fun color(k: String): KColor? = props[k] as? KColor
    @Suppress("UNCHECKED_CAST")
    fun colors(k: String): List<KColor> = props[k] as? List<KColor> ?: emptyList()
    val bind: KBind? get() = props["bind"] as? KBind
}

data class KBackground(val colors: List<KColor>, val direction: String)

data class KadranSpec(
    val name: String,
    val description: String?,
    val author: String?,
    val colors: Map<String, KColor>,
    val background: KBackground?,
    val elements: List<KElement>,
    /** Kaydetme/dışa aktarma için özgün (doğrulanmış) JSON ağacı. */
    val source: JNode.Obj,
)

// ------------------------------------------------------------------ doğrulama

data class KadranIssue(val error: Boolean, val line: Int, val col: Int, val path: String, val message: String) {
    fun text(): String = buildString {
        append(if (error) "Hata" else "Uyarı")
        if (line > 0) append(" · satır ").append(line)
        if (path.isNotEmpty()) append(" · ").append(path)
        append(": ").append(message)
    }
}

data class KadranResult(val spec: KadranSpec?, val issues: List<KadranIssue>) {
    val ok: Boolean get() = spec != null
    val errors: List<KadranIssue> get() = issues.filter { it.error }
    val warnings: List<KadranIssue> get() = issues.filter { !it.error }
}

object KadranValidator {
    const val MAX_ELEMENTS = 80
    const val MAX_COLORS = 24

    private val ROOT_KEYS = setOf("format", "version", "name", "description", "author", "colors", "background", "elements")

    fun parse(text: String): KadranResult {
        val root = try { KadranJson.parse(text) } catch (e: KadranJsonException) {
            return KadranResult(null, listOf(KadranIssue(true, e.line, e.col, "", "JSON okunamadı: ${e.message}")))
        }
        return validate(root)
    }

    fun validate(root: JNode): KadranResult {
        val issues = mutableListOf<KadranIssue>()
        fun err(n: JNode?, path: String, msg: String) { issues += KadranIssue(true, n?.line ?: 0, n?.col ?: 0, path, msg) }
        fun warn(n: JNode?, path: String, msg: String) { issues += KadranIssue(false, n?.line ?: 0, n?.col ?: 0, path, msg) }

        if (root !is JNode.Obj) { err(root, "", "Kök bir nesne olmalı ({ … })"); return KadranResult(null, issues) }

        for ((k, v) in root.fields) if (k !in ROOT_KEYS) warn(v, k, "Bilinmeyen alan yok sayıldı. Geçerli kök alanlar: ${ROOT_KEYS.joinToString()}")

        when (val f = root["format"]) {
            null -> err(root, "format", "Eksik: \"format\": \"$KADRAN_FORMAT\" yazılmalı")
            is JNode.Str -> if (f.value != KADRAN_FORMAT) err(f, "format", "\"$KADRAN_FORMAT\" olmalı (yazılan: \"${f.value.take(40)}\")")
            else -> err(f, "format", "Metin olmalı: \"$KADRAN_FORMAT\"")
        }
        when (val v = root["version"]) {
            null -> err(root, "version", "Eksik: \"version\": $KADRAN_VERSION yazılmalı")
            is JNode.Num -> if (v.value != KADRAN_VERSION.toDouble()) err(v, "version", "Bu uygulama yalnız sürüm $KADRAN_VERSION'i okur (yazılan: ${KadranJson.numText(v.value)})")
            else -> err(v, "version", "Sayı olmalı: $KADRAN_VERSION")
        }
        val name = when (val n = root["name"]) {
            null -> { err(root, "name", "Eksik: tasarıma bir ad verin (\"name\": \"…\")"); "" }
            is JNode.Str -> n.value.trim().also { if (it.isEmpty() || it.length > 40) err(n, "name", "Ad 1-40 karakter olmalı") }
            else -> { err(n, "name", "Metin olmalı"); "" }
        }
        val description = optText(root["description"], "description", 160, ::err)
        val author = optText(root["author"], "author", 40, ::err)

        // colors
        val colors = linkedMapOf<String, KColor>()
        when (val c = root["colors"]) {
            null -> Unit
            is JNode.Obj -> {
                if (c.fields.size > MAX_COLORS) err(c, "colors", "En çok $MAX_COLORS adlı renk")
                for ((k, v) in c.fields) {
                    if (!Regex("^[a-zA-Z][a-zA-Z0-9_]{0,23}$").matches(k)) { err(v, "colors.$k", "Renk adı harfle başlamalı, yalnız harf/rakam/_ (en çok 24)"); continue }
                    color(v, "colors.$k", ::err, allowNamed = true)?.let { colors[k] = it }
                }
            }
            else -> err(c, "colors", "Nesne olmalı: {\"ad\": \"#RRGGBB\"}")
        }

        // background
        val background: KBackground? = when (val b = root["background"]) {
            null -> null
            is JNode.Obj -> if (b["day"] != null || b["night"] != null) color(b, "background", ::err)?.let { KBackground(listOf(it), "vertical") } else {
                for ((k, v) in b.fields) if (k !in setOf("color", "gradient", "direction")) warn(v, "background.$k", "Bilinmeyen alan (color, gradient, direction)")
                val dir = (b["direction"] as? JNode.Str)?.value ?: "vertical"
                if (dir !in listOf("vertical", "horizontal", "radial")) err(b["direction"], "background.direction", "vertical, horizontal ya da radial olmalı")
                val list = when {
                    b["gradient"] != null -> colorList(b["gradient"]!!, "background.gradient", ::err)
                    b["color"] != null -> listOfNotNull(color(b["color"]!!, "background.color", ::err))
                    else -> { err(b, "background", "color ya da gradient verin"); emptyList() }
                }
                if (list.isEmpty()) null else KBackground(list, dir)
            }
            else -> color(b, "background", ::err)?.let { KBackground(listOf(it), "vertical") }
        }

        // elements
        val elements = mutableListOf<KElement>()
        when (val e = root["elements"]) {
            null -> err(root, "elements", "Eksik: \"elements\": [ … ] öğe dizisi gerekli")
            is JNode.Arr -> {
                if (e.items.isEmpty()) err(e, "elements", "En az bir öğe gerekli (en azından bir speed öğesi)")
                if (e.items.size > MAX_ELEMENTS) err(e, "elements", "En çok $MAX_ELEMENTS öğe (yazılan ${e.items.size})")
                e.items.take(MAX_ELEMENTS).forEachIndexed { i, item -> element(item, "elements[$i]", colors, ::err, ::warn)?.let { elements += it } }
            }
            else -> err(e, "elements", "Dizi olmalı: [ {…}, {…} ]")
        }

        // Adlı renk başvuruları (öğelerdekiler öğe ayrıştırılırken, satırıyla denetlenir)
        colors.forEach { (k, v) -> checkNamed(v, colors, "colors.$k", (root["colors"] as? JNode.Obj)?.get(k), ::err) }
        background?.colors?.forEach { checkNamed(it, colors, "background", root["background"], ::err) }

        // Güvenlik/okunurluk kuralları
        val rawTypes = (root["elements"] as? JNode.Arr)?.items?.mapNotNull { ((it as? JNode.Obj)?.get("type") as? JNode.Str)?.value }?.toSet().orEmpty()
        safetyRules(elements, rawTypes, root["elements"], ::err)

        val hasError = issues.any { it.error }
        val spec = if (hasError) null else KadranSpec(name, description, author, colors, background, elements, root)
        return KadranResult(spec, issues.sortedWith(compareBy({ !it.error }, { it.line })))
    }

    /**
     * Hız her tasarımda koşulsuz görünür olmalı; büyük harita (tuvalin ≥ %45'i) varsa menzil de koşulsuz görünür olmalı.
     * Hız/menzil öğesi, kendinden sonra çizilen harita/panel/katman tarafından tamamen örtülemez.
     */
    private fun safetyRules(els: List<KElement>, rawTypes: Set<String>, at: JNode?, err: (JNode?, String, String) -> Unit) {
        if (at !is JNode.Arr) return
        val speeds = els.withIndex().filter { (_, e) -> e.type == KType.SPEED && e.show.all { it == KWhen.ALWAYS } && e.opacity >= 0.6f }
        // Hız öğesi yazılmış ama kendi hatası varsa o hata yeterli; hiç yazılmamışsa ya da koşulluysa bu kural.
        val speedBroken = "speed" in rawTypes && els.none { it.type == KType.SPEED }
        if (speeds.isEmpty() && !speedBroken) err(at, "elements", "Hız her zaman görünmeli: koşulsuz (when yok/always) ve opacity ≥ 0.6 bir \"speed\" öğesi ekleyin")
        val bigMap = els.any { it.type == KType.MAP && it.w * it.h >= KADRAN_W * KADRAN_H * 0.45f }
        val ranges = els.withIndex().filter { (_, e) ->
            e.show.all { it == KWhen.ALWAYS } && e.opacity >= 0.6f &&
                (e.type == KType.RANGE || (e.type == KType.TEXT && (e.props["text"] as? String)?.contains("{range}") == true))
        }
        if (bigMap && ranges.isEmpty()) err(at, "elements", "Büyük harita varken menzil de her zaman görünmeli: koşulsuz bir \"range\" öğesi ekleyin")
        for ((idx, s) in speeds + ranges) {
            val cover = els.drop(idx + 1).firstOrNull { o ->
                o.type in setOf(KType.MAP, KType.PANEL, KType.LAYER) && o.opacity >= 0.95f && o.show.all { it == KWhen.ALWAYS } &&
                    o.x <= s.x && o.y <= s.y && o.x + o.w >= s.x + s.w && o.y + o.h >= s.y + s.h &&
                    !(o.type == KType.PANEL && o.bool("material", false))
            }
            if (cover != null) err(at, "elements[$idx]", "\"${s.type.key}\" öğesi kendisinden sonra gelen \"${cover.type.key}\" öğesinin altında kalıyor: sırasını sona alın")
        }
    }

    private fun checkNamed(c: KColor, custom: Map<String, KColor>, path: String, e: JNode?, err: (JNode?, String, String) -> Unit) {
        when (c) {
            is KColor.Named -> if (c.name !in custom && c.name !in KColors.BUILTIN) err(e, path, "Bilinmeyen renk adı @${c.name}. Yerleşik: ${KColors.BUILTIN.joinToString { "@$it" }} ya da colors içinde tanımlayın")
            is KColor.DayNight -> { checkNamed(c.day, custom, path, e, err); checkNamed(c.night, custom, path, e, err) }
            is KColor.Fixed -> Unit
        }
    }

    private fun optText(n: JNode?, path: String, max: Int, err: (JNode?, String, String) -> Unit): String? = when (n) {
        null, is JNode.Null -> null
        is JNode.Str -> n.value.trim().take(max).also { if (n.value.length > max) err(n, path, "En çok $max karakter") }
        else -> { err(n, path, "Metin olmalı"); null }
    }

    private fun color(n: JNode, path: String, err: (JNode?, String, String) -> Unit, allowNamed: Boolean = true): KColor? = when (n) {
        is JNode.Str -> {
            val s = n.value.trim()
            when {
                s.startsWith("#") -> KColors.parseHex(s)?.let { KColor.Fixed(it) } ?: run { err(n, path, "Geçersiz renk \"$s\": #RRGGBB ya da #AARRGGBB olmalı"); null }
                s.startsWith("@") && allowNamed -> if (KColors.isNameSyntax(s)) KColor.Named(s.substring(1)) else { err(n, path, "Geçersiz renk adı \"$s\""); null }
                else -> { err(n, path, "Renk \"#RRGGBB\" ya da \"@ad\" olmalı (yazılan \"${s.take(24)}\")"); null }
            }
        }
        is JNode.Obj -> {
            val d = n["day"]; val nt = n["night"]
            if (d == null || nt == null || n.fields.size != 2) { err(n, path, "Gece/gündüz rengi yalnız {\"day\": renk, \"night\": renk} olmalı"); null }
            else {
                val dc = if (d is JNode.Obj) { err(d, "$path.day", "İç içe gece/gündüz olamaz"); null } else color(d, "$path.day", err)
                val nc = if (nt is JNode.Obj) { err(nt, "$path.night", "İç içe gece/gündüz olamaz"); null } else color(nt, "$path.night", err)
                if (dc != null && nc != null) KColor.DayNight(dc, nc) else null
            }
        }
        else -> { err(n, path, "Renk metin ya da {day, night} olmalı, ${n.kind} değil"); null }
    }

    private fun colorList(n: JNode, path: String, err: (JNode?, String, String) -> Unit): List<KColor> {
        if (n !is JNode.Arr) { err(n, path, "2-4 renkli dizi olmalı"); return emptyList() }
        if (n.items.size !in 2..4) { err(n, path, "2-4 renk olmalı (yazılan ${n.items.size})"); return emptyList() }
        val out = n.items.mapIndexedNotNull { i, c -> color(c, "$path[$i]", err) }
        return if (out.size == n.items.size) out else emptyList()
    }

    private fun element(
        n: JNode, path: String, colors: Map<String, KColor>,
        err: (JNode?, String, String) -> Unit, warn: (JNode?, String, String) -> Unit,
    ): KElement? {
        if (n !is JNode.Obj) { err(n, path, "Öğe nesne olmalı"); return null }
        val tn = n["type"]
        val type = when (tn) {
            null -> { err(n, "$path.type", "Eksik: öğe türü. Geçerli: ${KType.entries.joinToString { it.key }}"); return null }
            is JNode.Str -> KType.of(tn.value) ?: run {
                err(tn, "$path.type", "Bilinmeyen tür \"${tn.value.take(24)}\". Geçerli: ${KType.entries.joinToString { it.key }}"); return null
            }
            else -> { err(tn, "$path.type", "Metin olmalı"); return null }
        }
        val defs = (KType.COMMON + type.props).associateBy { it.key }
        var bad = false
        val e2: (JNode?, String, String) -> Unit = { a, b, c -> bad = true; err(a, b, c) }
        for ((k, v) in n.fields) if (k !in defs) {
            val near = defs.keys.firstOrNull { it.equals(k, ignoreCase = true) }
            warn(v, "$path.$k", "\"${type.key}\" öğesinde bilinmeyen alan yok sayıldı" + (near?.let { ". \"$it\" mi demek istediniz?" } ?: ". Geçerli: ${type.props.joinToString { it.key }.ifEmpty { "(yalnız ortak alanlar)" }}"))
        }
        for (d in defs.values) if (d.required && n[d.key] == null) e2(n, "$path.${d.key}", "Eksik zorunlu alan \"${d.key}\" (${d.doc})")

        fun number(k: String): Double? {
            val v = n[k] ?: return null
            val d = defs.getValue(k)
            if (v !is JNode.Num) { e2(v, "$path.$k", "Sayı olmalı, ${v.kind} değil"); return null }
            if (v.value < d.min || v.value > d.max) { e2(v, "$path.$k", "${KadranJson.numText(d.min)}-${KadranJson.numText(d.max)} arasında olmalı (yazılan ${KadranJson.numText(v.value)})"); return null }
            return v.value
        }

        val x = number("x")?.toFloat() ?: 0f
        val y = number("y")?.toFloat() ?: 0f
        val w = number("w")?.toFloat() ?: 1f
        val h = number("h")?.toFloat() ?: 1f
        if (x + w > KADRAN_W + 0.5f) e2(n["w"] ?: n, "$path.w", "Tuvalden taşıyor: x + w = ${KadranJson.numText((x + w).toDouble())} > 1920")
        if (y + h > KADRAN_H + 0.5f) e2(n["h"] ?: n, "$path.h", "Tuvalden taşıyor: y + h = ${KadranJson.numText((y + h).toDouble())} > 720")
        val opacity = number("opacity")?.toFloat() ?: 1f
        val idNode = n["id"]
        val id = when (idNode) { null -> null; is JNode.Str -> idNode.value.take(40); else -> { e2(idNode, "$path.id", "Metin olmalı"); null } }

        val show = when (val wn = n["when"]) {
            null -> listOf(KWhen.ALWAYS)
            is JNode.Str -> listOfNotNull(whenOf(wn, "$path.when", e2))
            is JNode.Arr -> wn.items.mapIndexedNotNull { i, it ->
                if (it is JNode.Str) whenOf(it, "$path.when[$i]", e2) else { e2(it, "$path.when[$i]", "Metin olmalı"); null }
            }.ifEmpty { listOf(KWhen.ALWAYS) }
            else -> { e2(wn, "$path.when", "Metin ya da metin dizisi olmalı"); listOf(KWhen.ALWAYS) }
        }

        val props = linkedMapOf<String, Any>()
        for (d in type.props) {
            val v = n[d.key] ?: continue
            val p = "$path.${d.key}"
            when (d.kind) {
                PropKind.NUMBER -> number(d.key)?.let { props[d.key] = it }
                PropKind.INT -> number(d.key)?.let { if (it != Math.floor(it)) e2(v, p, "Tam sayı olmalı") else props[d.key] = it.toInt() }
                PropKind.BOOL -> if (v is JNode.Bool) props[d.key] = v.value else e2(v, p, "true ya da false olmalı")
                PropKind.TEXT -> if (v is JNode.Str) props[d.key] = v.value else e2(v, p, "Metin olmalı")
                PropKind.ENUM -> if (v is JNode.Str && v.value in d.values) props[d.key] = v.value
                    else e2(v, p, "Şunlardan biri olmalı: ${d.values.joinToString()}" + ((v as? JNode.Str)?.let { " (yazılan \"${it.value.take(24)}\")" } ?: ""))
                PropKind.COLOR -> color(v, p, e2)?.let { checkNamed(it, colors, p, v, e2); props[d.key] = it }
                PropKind.COLOR_LIST -> colorList(v, p, e2).takeIf { it.isNotEmpty() }?.let { l -> l.forEach { checkNamed(it, colors, p, v, e2) }; props[d.key] = l }
                PropKind.BIND -> if (v is JNode.Str) {
                    val b = KBind.of(v.value)
                    when {
                        b == null -> e2(v, p, "Bilinmeyen veri \"${v.value.take(32)}\". Sayısal veriler: ${KBind.NUMERIC.joinToString { it.key }}")
                        b.kind != BindKind.NUMBER -> e2(v, p, "\"${b.key}\" metin verisidir; yay/bar için sayısal veri seçin: ${KBind.NUMERIC.joinToString { it.key }}")
                        else -> props[d.key] = b
                    }
                } else e2(v, p, "Metin olmalı, ör. \"speed\"")
                PropKind.TEMPLATE -> if (v is JNode.Str) {
                    val unknown = KadranTemplate.unknownTokens(v.value)
                    if (unknown.isNotEmpty()) e2(v, p, "Bilinmeyen yer tutucu: ${unknown.joinToString { "{$it}" }}. Geçerli: ${KBind.entries.joinToString { "{${it.key}}" }}")
                    else props[d.key] = v.value
                } else e2(v, p, "Metin olmalı")
                PropKind.WHEN -> Unit
            }
        }
        // Tür içi tutarlılık
        if (type == KType.ARC || type == KType.BAR) {
            val b = props["bind"] as? KBind
            val min = (props["min"] as? Double) ?: defaultMin(b)
            val max = (props["max"] as? Double) ?: defaultMax(b)
            if (max <= min) e2(n["max"] ?: n, "$path.max", "max, min'den büyük olmalı")
            if (props["color"] != null && props["gradient"] != null) warn(n["gradient"], "$path.gradient", "color ve gradient birlikte: gradient kullanılır")
        }
        if (bad) return null
        return KElement(type, id, x, y, w, h, show, opacity, props)
    }

    private fun whenOf(n: JNode.Str, path: String, err: (JNode?, String, String) -> Unit): KWhen? =
        KWhen.of(n.value) ?: run { err(n, path, "Bilinmeyen koşul \"${n.value.take(24)}\". Geçerli: ${KWhen.entries.joinToString { it.key }}"); null }

    fun defaultMin(b: KBind?): Double = when (b) { KBind.POWER -> -100.0; else -> 0.0 }
    fun defaultMax(b: KBind?): Double = when (b) {
        KBind.SPEED, null -> 200.0
        KBind.SOC -> 100.0
        KBind.RANGE -> 520.0
        KBind.POWER -> 160.0
        KBind.HEADING -> 360.0
        KBind.ALTITUDE -> 3000.0
        KBind.NAV_DISTANCE, KBind.NAV_THEN_DISTANCE, KBind.NAV_CAMERA -> 1000.0
        KBind.NAV_REMAINING_KM -> 500.0
        KBind.NAV_REMAINING_MIN -> 300.0
        KBind.NAV_LIMIT -> 140.0
        else -> 100.0
    }
}

// ------------------------------------------------------------------ metin şablonu

object KadranTemplate {
    private val TOKEN = Regex("\\{([a-zA-Z.]+)\\}")

    fun unknownTokens(t: String): List<String> = TOKEN.findAll(t).map { it.groupValues[1] }.filter { KBind.of(it) == null }.distinct().toList()

    fun tokens(t: String): List<KBind> = TOKEN.findAll(t).mapNotNull { KBind.of(it.groupValues[1]) }.toList()

    /** `{anahtar}` yer tutucularını [value] ile doldurur; değer yoksa "—". */
    fun fill(t: String, value: (KBind) -> String?): String = TOKEN.replace(t) { m ->
        KBind.of(m.groupValues[1])?.let { value(it) ?: "—" } ?: m.value
    }
}
