package com.bivaydi.premium.feature.launcher.widgets

/**
 * Widget ana ekranının saf modeli (Compose/Android yok; birim testli).
 *
 * Yerleşim iOS ana ekranı gibi AKIŞLIDIR: her durum (Park / Sürüş / Şarj) için sıralı bir widget listesi tutulur,
 * ızgaraya sırayla ilk boş yere yerleştirilir ([WidgetGrid.pack]). Böylece aynı düzen yatayda 6, dikeyde 4 sütuna
 * üst üste binmeden ve kırpılmadan dökülür; sürüklemek sırayı, köşeden boyutlandırmak kaplamı değiştirir.
 *
 * Araç kontrolü (klima, cam, kilit…) widget'ı YOKTUR: tüm widget'lar salt okunur ya da yalnız ekran/uygulama açar.
 */

/** Widget kaplamı (sütun × satır). */
data class WidgetSpan(val w: Int, val h: Int) {
    val cells: Int get() = w * h
    override fun toString(): String = "${w}×$h"

    companion object {
        val S1x1 = WidgetSpan(1, 1)
        val S2x1 = WidgetSpan(2, 1)
        val S2x2 = WidgetSpan(2, 2)
        val S4x1 = WidgetSpan(4, 1)
        val S4x2 = WidgetSpan(4, 2)

        fun parse(raw: String?): WidgetSpan? {
            val p = raw?.lowercase()?.split('x', '×')?.mapNotNull { it.trim().toIntOrNull() } ?: return null
            return if (p.size == 2 && p[0] > 0 && p[1] > 0) WidgetSpan(p[0], p[1]) else null
        }
    }
}

/**
 * Widget türleri. [id] JSON'da saklanır (sıra değil): yeni türler herhangi bir yere eklenebilir.
 * [unique] = sayfada en çok bir tane (ör. canlı harita tek bir WebView'dir).
 */
enum class WidgetKind(
    val id: String,
    val title: String,
    val subtitle: String,
    val spans: List<WidgetSpan>,
    val unique: Boolean = false,
) {
    SPEED("speed", "Hız", "GPS hızı ve hız sınırı", listOf(WidgetSpan.S1x1, WidgetSpan.S2x1, WidgetSpan.S2x2)),
    BATTERY("battery", "Menzil ve pil", "Yalnız doğrulanmış araç verisi", listOf(WidgetSpan.S1x1, WidgetSpan.S2x1, WidgetSpan.S2x2, WidgetSpan.S4x2)),
    ENERGY("energy", "Enerji tüketimi", "Ortalama tüketim ve anlık güç", listOf(WidgetSpan.S1x1, WidgetSpan.S2x1, WidgetSpan.S2x2)),
    TIRES("tires", "Lastik basınçları", "Dört lastik (doğrulanınca)", listOf(WidgetSpan.S2x1, WidgetSpan.S2x2)),
    WEATHER("weather", "Hava", "Dış sıcaklık ve gökyüzü", listOf(WidgetSpan.S1x1, WidgetSpan.S2x1)),
    NOW_PLAYING("nowplaying", "Şimdi Çalınıyor", "Müzik ve podcast", listOf(WidgetSpan.S2x1, WidgetSpan.S4x1, WidgetSpan.S2x2, WidgetSpan.S4x2), unique = true),
    NAV("nav", "Harita ve rota", "Canlı harita, sıradaki dönüş", listOf(WidgetSpan.S2x1, WidgetSpan.S2x2, WidgetSpan.S4x2), unique = true),
    CLOCK("clock", "Saat ve tarih", "Büyük saat", listOf(WidgetSpan.S1x1, WidgetSpan.S2x1, WidgetSpan.S2x2)),
    CARPLAY("carplay", "CarPlay", "Telefon yansıtmayı aç", listOf(WidgetSpan.S1x1, WidgetSpan.S2x1)),
    CAMERA("camera", "Kameralar", "360° görüş", listOf(WidgetSpan.S1x1, WidgetSpan.S2x1)),
    APP("app", "Uygulama", "Seçtiğiniz bir uygulama", listOf(WidgetSpan.S1x1)),
    TRIP("trip", "Yol bilgisayarı", "Bugünkü mesafe, enerji, maliyet", listOf(WidgetSpan.S2x1, WidgetSpan.S2x2)),
    SENTRY("sentry", "Nöbetçi ve dashcam", "İzleme ve kayıt durumu", listOf(WidgetSpan.S1x1, WidgetSpan.S2x1)),
    RECENTS("recents", "Son kullanılanlar", "Son açılan uygulamalar", listOf(WidgetSpan.S2x1, WidgetSpan.S4x1), unique = true),
    // Hava ailesi (2026-12): Open-Meteo, 30 dk önbellek; salt okunur, dokununca tam ekran Hava sayfası.
    WX_SKY("wx_sky", "Gökyüzü", "Sıcaklık, canlı gökyüzü, güneş/ay yayı", listOf(WidgetSpan.S2x2)),
    WX_HOURLY("wx_hourly", "Saatlik hava", "12 saat sıcaklık eğrisi ve yağış", listOf(WidgetSpan.S4x1)),
    WX_WEEKLY("wx_weekly", "Haftalık hava", "7 gün en düşük / en yüksek", listOf(WidgetSpan.S4x2)),
    WX_RAIN("wx_rain", "Yağış özeti", "Önümüzdeki 2 saat, 15 dakikalık", listOf(WidgetSpan.S2x1)),
    WX_ROAD("wx_road", "Yol koşulları", "Buzlanma, sis, rüzgâr, UV, hava kalitesi", listOf(WidgetSpan.S2x2)),
    ;

    val defaultSpan: WidgetSpan get() = spans.first()

    companion object {
        fun fromId(id: String?): WidgetKind? = entries.firstOrNull { it.id == id }
    }
}

/** Ana ekran durumu (DriveMode'un saf karşılığı; sıra DriveMode ile aynı: Park, Sürüş, Şarj). */
enum class WidgetMode(val id: String, val title: String) {
    PARK("park", "Park"), DRIVE("drive", "Sürüş"), CHARGE("charge", "Şarj");

    companion object {
        fun fromId(id: String?): WidgetMode? = entries.firstOrNull { it.id == id }
    }
}

/** Izgaradaki tek widget. [arg]: türe özgü (APP için paket adı). */
data class WidgetItem(val id: String, val kind: WidgetKind, val span: WidgetSpan, val arg: String = "")

/** Yerleştirilmiş widget (ızgara hücresi cinsinden). */
data class PlacedWidget(val item: WidgetItem, val col: Int, val row: Int, val w: Int, val h: Int) {
    fun contains(c: Int, r: Int): Boolean = c in col until col + w && r in row until row + h
}

// ------------------------------------------------------------------ üst şerit

/** Üst şeritteki bilgi öğeleri. */
enum class StripItem(val id: String, val title: String) {
    CLOCK("clock", "Saat"),
    DATE("date", "Tarih"),
    MODE("mode", "Durum (Park/Sürüş/Şarj)"),
    GEAR("gear", "Vites"),
    BATTERY("battery", "Pil"),
    NETWORK("network", "Bağlantı"),
    TEMP("temp", "Dış sıcaklık"),
    SLOPE("slope", "Eğim"),
    ;

    companion object {
        fun fromId(id: String?): StripItem? = entries.firstOrNull { it.id == id }
    }
}

enum class StripSide(val id: String, val title: String) {
    LEFT("L", "Sol"), RIGHT("R", "Sağ"), OFF("off", "Kapalı");

    companion object {
        fun fromId(id: String?): StripSide? = entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }
}

data class StripEntry(val item: StripItem, val side: StripSide)

// ------------------------------------------------------------------ alt çubuk

/**
 * Alt çubuğa konabilen kısayollar. "app:<paket>" biçimi seçilen uygulamadır. [RECENTS_ID] son kullanılanlar panelini,
 * [APPS_ID] Uygulama Arşivi'ni açar. Kimlikler uygulama kökünün sekme kimlikleridir (salt gezinme).
 */
object WidgetDock {
    const val RECENTS_ID = "recents"
    const val APPS_ID = "apps"
    const val APP_PREFIX = "app:"
    const val MAX = 8

    /** Sabit hedefler (sıra = seçicideki sıra). */
    val CATALOG = listOf(
        "navigation", "ar", "carplay", "media", "iptv", "cluster", "vehicle", "sentry", "telemetry", "surround",
        APPS_ID, RECENTS_ID,
    )

    fun isValid(id: String): Boolean = id in CATALOG || (id.startsWith(APP_PREFIX) && id.length > APP_PREFIX.length)

    fun add(dock: List<String>, id: String): List<String> =
        if (!isValid(id) || id in dock || dock.size >= MAX) dock else dock + id

    fun remove(dock: List<String>, id: String): List<String> = dock - id

    /** [id]'yi [delta] kadar kaydırır (−1 sola, +1 sağa); sınırda değişmez. */
    fun shift(dock: List<String>, id: String, delta: Int): List<String> {
        val i = dock.indexOf(id)
        if (i < 0) return dock
        val j = (i + delta).coerceIn(0, dock.lastIndex)
        if (i == j) return dock
        return dock.toMutableList().apply { add(j, removeAt(i)) }
    }
}

// ------------------------------------------------------------------ tüm yapılandırma

data class WidgetHomeConfig(
    val pages: Map<WidgetMode, List<WidgetItem>>,
    val strip: List<StripEntry>,
    val dock: List<String>,
) {
    fun page(mode: WidgetMode): List<WidgetItem> = pages[mode].orEmpty()

    fun withPage(mode: WidgetMode, items: List<WidgetItem>): WidgetHomeConfig = copy(pages = pages + (mode to items))

    fun sideOf(item: StripItem): StripSide = strip.firstOrNull { it.item == item }?.side ?: StripSide.OFF

    fun withStripSide(item: StripItem, side: StripSide): WidgetHomeConfig {
        val has = strip.any { it.item == item }
        return copy(strip = if (has) strip.map { if (it.item == item) it.copy(side = side) else it } else strip + StripEntry(item, side))
    }

    /** Bir taraftaki öğeler, yapılandırma sırasıyla. */
    fun stripSide(side: StripSide): List<StripItem> = strip.filter { it.side == side }.map { it.item }

    companion object {
        val DEFAULT_STRIP = listOf(
            StripEntry(StripItem.CLOCK, StripSide.LEFT),
            StripEntry(StripItem.DATE, StripSide.LEFT),
            StripEntry(StripItem.MODE, StripSide.OFF),
            StripEntry(StripItem.GEAR, StripSide.RIGHT),
            StripEntry(StripItem.TEMP, StripSide.RIGHT),
            StripEntry(StripItem.NETWORK, StripSide.RIGHT),
            StripEntry(StripItem.BATTERY, StripSide.RIGHT),
            StripEntry(StripItem.SLOPE, StripSide.OFF),
        )

        val DEFAULT_DOCK = listOf("navigation", "carplay", "media", "cluster", "surround", WidgetDock.APPS_ID, WidgetDock.RECENTS_ID)

        private fun w(n: Int, kind: WidgetKind, span: WidgetSpan) = WidgetItem("d$n", kind, span)

        /** Varsayılan sayfalar (yatay 6×3 tam dolu; dikeyde 4 sütuna dökülür). */
        fun defaultPage(mode: WidgetMode): List<WidgetItem> = when (mode) {
            // Park: harita + menzil önde, altta medya ve kısayollar.
            WidgetMode.PARK -> listOf(
                w(1, WidgetKind.NAV, WidgetSpan.S4x2),
                w(2, WidgetKind.BATTERY, WidgetSpan.S2x1),
                w(3, WidgetKind.CLOCK, WidgetSpan.S1x1),
                w(4, WidgetKind.WEATHER, WidgetSpan.S1x1),
                w(5, WidgetKind.NOW_PLAYING, WidgetSpan.S2x1),
                w(6, WidgetKind.ENERGY, WidgetSpan.S1x1),
                w(7, WidgetKind.SENTRY, WidgetSpan.S1x1),
                w(8, WidgetKind.CARPLAY, WidgetSpan.S1x1),
                w(9, WidgetKind.CAMERA, WidgetSpan.S1x1),
            )
            // Sürüş: bir bakışta hız en büyük; harita ortada, menzil yanında. Kısayol yok, az öğe.
            WidgetMode.DRIVE -> listOf(
                w(1, WidgetKind.SPEED, WidgetSpan.S2x2),
                w(2, WidgetKind.NAV, WidgetSpan.S2x2),
                w(3, WidgetKind.BATTERY, WidgetSpan.S2x1),
                w(4, WidgetKind.ENERGY, WidgetSpan.S2x1),
                w(5, WidgetKind.NOW_PLAYING, WidgetSpan.S4x1),
                w(6, WidgetKind.CLOCK, WidgetSpan.S1x1),
                w(7, WidgetKind.WEATHER, WidgetSpan.S1x1),
            )
            // Şarj: pil en büyük; yanında yol bilgisayarı, altta medya ve son uygulamalar.
            WidgetMode.CHARGE -> listOf(
                w(1, WidgetKind.BATTERY, WidgetSpan.S4x2),
                w(2, WidgetKind.CLOCK, WidgetSpan.S2x1),
                w(3, WidgetKind.TRIP, WidgetSpan.S2x1),
                w(4, WidgetKind.NOW_PLAYING, WidgetSpan.S2x1),
                w(5, WidgetKind.RECENTS, WidgetSpan.S2x1),
                w(6, WidgetKind.WEATHER, WidgetSpan.S1x1),
                w(7, WidgetKind.SENTRY, WidgetSpan.S1x1),
            )
        }

        val Default = WidgetHomeConfig(
            pages = WidgetMode.entries.associateWith { defaultPage(it) },
            strip = DEFAULT_STRIP,
            dock = DEFAULT_DOCK,
        )
    }
}

// ------------------------------------------------------------------ ızgara işlemleri

object WidgetGrid {
    /** Yatay ekranda sütun ve görünür satır sayısı; dikeyde sütun sayısı. */
    const val LANDSCAPE_COLS = 6
    const val LANDSCAPE_ROWS = 3
    const val PORTRAIT_COLS = 4
    /** Bir sayfada en çok widget (dikkat dağıtmasın; dikeyde de taşmasın). */
    const val MAX_ITEMS = 16

    /**
     * Sıralı listeyi [cols] sütunlu ızgaraya yoğun ilk-uygun yerleştirir (üst-sol öncelikli). Hiçbir iki widget
     * üst üste binmez; sütundan geniş widget [cols]'a daraltılır.
     */
    fun pack(items: List<WidgetItem>, cols: Int): List<PlacedWidget> {
        require(cols > 0)
        val occupied = ArrayList<BooleanArray>()
        fun row(r: Int): BooleanArray { while (occupied.size <= r) occupied += BooleanArray(cols); return occupied[r] }
        fun fits(c: Int, r: Int, w: Int, h: Int): Boolean {
            if (c + w > cols) return false
            for (y in r until r + h) for (x in c until c + w) if (row(y)[x]) return false
            return true
        }
        val out = ArrayList<PlacedWidget>(items.size)
        for (item in items) {
            val w = item.span.w.coerceIn(1, cols)
            val h = item.span.h.coerceAtLeast(1)
            var r = 0
            var placed = false
            while (!placed) {
                for (c in 0..(cols - w)) {
                    if (fits(c, r, w, h)) {
                        for (y in r until r + h) for (x in c until c + w) row(y)[x] = true
                        out += PlacedWidget(item, c, r, w, h)
                        placed = true
                        break
                    }
                }
                r++
            }
        }
        return out
    }

    /** Yerleşimin kapladığı satır sayısı. */
    fun rows(placed: List<PlacedWidget>): Int = placed.maxOfOrNull { it.row + it.h } ?: 0

    /**
     * Sürüklenen widget'ın bırakılacağı sıra: parmağın altındaki hücrede bir widget varsa onun sırası; boş hücrede
     * kendisinden sonraki ilk widget'ın sırası; yerleşimin sonrasındaysa en son.
     */
    fun targetIndex(placed: List<PlacedWidget>, col: Int, row: Int): Int {
        if (placed.isEmpty()) return 0
        placed.indexOfFirst { it.contains(col, row) }.takeIf { it >= 0 }?.let { return it }
        val after = placed.indexOfFirst { it.row > row || (it.row == row && it.col > col) }
        return if (after >= 0) after else placed.lastIndex
    }

    fun move(items: List<WidgetItem>, from: Int, to: Int): List<WidgetItem> {
        if (from !in items.indices) return items
        val t = to.coerceIn(0, items.lastIndex)
        if (from == t) return items
        return items.toMutableList().apply { add(t, removeAt(from)) }
    }

    /** İstenen kaplamı türün izinli kaplamlarından en yakınına yuvarlar (eşitlikte küçük olan). */
    fun snapSpan(kind: WidgetKind, w: Int, h: Int): WidgetSpan =
        kind.spans.minWith(compareBy<WidgetSpan>({ (it.w - w) * (it.w - w) + (it.h - h) * (it.h - h) }, { it.cells }))

    /** Dokunarak boyutlandırma: türün bir sonraki kaplamı (sonda başa döner). */
    fun nextSpan(kind: WidgetKind, current: WidgetSpan): WidgetSpan {
        val i = kind.spans.indexOf(current)
        return kind.spans[(i + 1).mod(kind.spans.size)]
    }

    fun canAdd(items: List<WidgetItem>, kind: WidgetKind): Boolean =
        items.size < MAX_ITEMS && (!kind.unique || items.none { it.kind == kind })

    fun add(items: List<WidgetItem>, kind: WidgetKind, arg: String = ""): List<WidgetItem> =
        if (!canAdd(items, kind)) items else items + WidgetItem(newId(items), kind, kind.defaultSpan, arg)

    fun remove(items: List<WidgetItem>, id: String): List<WidgetItem> = items.filterNot { it.id == id }

    fun resize(items: List<WidgetItem>, id: String, span: WidgetSpan): List<WidgetItem> =
        items.map { if (it.id == id && span in it.kind.spans) it.copy(span = span) else it }

    fun setArg(items: List<WidgetItem>, id: String, arg: String): List<WidgetItem> =
        items.map { if (it.id == id) it.copy(arg = arg) else it }

    fun newId(items: List<WidgetItem>): String {
        val used = items.mapTo(HashSet()) { it.id }
        var n = items.size + 1
        while ("w$n" in used) n++
        return "w$n"
    }
}
