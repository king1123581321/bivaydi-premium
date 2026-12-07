package com.bivaydi.premium.core.ui

import kotlin.math.abs

/*
 * "Araç kontrol çubuğu": BYD'nin kendi alt çubuğunun (geri / ev / sıcaklık ‹ › / koltuk / buğu / fan / araç) yerine,
 * uygulamanın diliyle çizilen alt çubuk. YALNIZ OKUR VE UYGULAMA AÇAR — araca hiçbir komut göndermez (CLAUDE.md):
 * klima / koltuk / buğu / fan / araç öğeleri BYD'nin KENDİ ekranını açar; sıcaklığı biz değiştirmeyiz.
 *
 * Bu dosya saf mantıktır (Compose/Android yok; birim testli): gruplar, öğeler, 7 tasarım, kalıcı biçim ve yerleşim planı.
 * Çizim: [CarControlBar] (CarControlBar.kt). Görsel belirteçler: [CarBarTokens] (AppleDesign.kt).
 */

/** Çubuğun grupları; her grup ayrı gösterilir/gizlenir, sıralanır ve kendi tasarımını alır. [id] kalıcı anahtardır. */
enum class CarBarGroup(val id: String, val title: String, val subtitle: String) {
    NAV("nav", "Gezinme", "Geri · Ana ekran · BYD ana ekranı"),
    CLIMATE("climate", "Klima", "Sıcaklık · BYD klima ekranını açar"),
    COMFORT("comfort", "Koltuk · Buğu · Fan · Araç", "BYD'nin kendi ayar ekranlarını açar"),
    MEDIA("media", "Medya", "Oynat/Duraklat · Sonraki · Ses"),
    APPS("apps", "Uygulama", "Uygulama Arşivi · Bölünmüş ekran · Ayarlar");

    val items: List<CarBarItem> get() = CarBarItem.entries.filter { it.group == this }

    companion object {
        fun fromId(id: String?): CarBarGroup? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Çubuk öğeleri. [label] erişilebilirlik / uzun ad; [shortLabel] "Minimal Metin" tasarımında görünen yazı.
 * Klima öğelerinin üçü de (‹, sıcaklık, ›) yalnız BYD'nin klima ekranını AÇAR.
 */
enum class CarBarItem(val id: String, val group: CarBarGroup, val label: String, val shortLabel: String) {
    BACK("back", CarBarGroup.NAV, "Geri", "Geri"),
    HOME("home", CarBarGroup.NAV, "Ana ekran", "Ana ekran"),
    BYD_HOME("byd_home", CarBarGroup.NAV, "BYD ana ekranı", "BYD"),

    CLIMATE_LOWER("climate_lower", CarBarGroup.CLIMATE, "Klima ekranını aç", "‹"),
    CLIMATE_TEMP("climate_temp", CarBarGroup.CLIMATE, "Klima ekranını aç", "Klima"),
    CLIMATE_RAISE("climate_raise", CarBarGroup.CLIMATE, "Klima ekranını aç", "›"),

    SEAT("seat", CarBarGroup.COMFORT, "Koltuk ayarları", "Koltuk"),
    DEFROST("defrost", CarBarGroup.COMFORT, "Buğu çözme ayarları", "Buğu"),
    FAN("fan", CarBarGroup.COMFORT, "Fan ayarları", "Fan"),
    VEHICLE("vehicle", CarBarGroup.COMFORT, "Araç ayarları", "Araç"),

    PLAY_PAUSE("play_pause", CarBarGroup.MEDIA, "Oynat / Duraklat", "Oynat"),
    NEXT("next", CarBarGroup.MEDIA, "Sonraki", "Sonraki"),
    VOLUME_DOWN("volume_down", CarBarGroup.MEDIA, "Sesi azalt", "Ses −"),
    VOLUME_UP("volume_up", CarBarGroup.MEDIA, "Sesi artır", "Ses +"),

    APP_LIBRARY("app_library", CarBarGroup.APPS, "Uygulama Arşivi", "Uygulamalar"),
    SPLIT("split", CarBarGroup.APPS, "Bölünmüş ekran", "Böl"),
    SETTINGS("settings", CarBarGroup.APPS, "Ayarlar", "Ayarlar");

    /** Klima öğeleri (ok ve sıcaklık): sıcaklığı değiştirmez, yalnız BYD klima ekranını açar. */
    val opensClimate: Boolean get() = group == CarBarGroup.CLIMATE

    /** Simge değil yazı/ok olarak çizilen öğe (‹ ›: "Minimal Metin"de de simge kalır). */
    val alwaysIcon: Boolean get() = this == CLIMATE_LOWER || this == CLIMATE_RAISE
}

/**
 * 7 çubuk tasarımı (grup başına seçilir). Her biri `ButtonStyles` belirteçleri üzerine kurulur ([buttonStyle]);
 * renk anlamı değişmez (mavi = etkileşim). Sayılar dp; dokunma hedefi her tasarımda ≥ 64dp.
 *  - [island]: grup kendi cam adacığında (aksi hâlde şeridin üstünde, gruplar arası ince ayraç).
 *  - [filled]: her öğenin görünür bir tuş yüzeyi var (aksi hâlde yalnız basınca aydınlanır).
 *  - [itemWidth]: ferah yerleşimde öğe genişliği; sıkışınca [CarBarLayout.DENSE_ITEM] (Büyük Dokunma hariç).
 */
enum class CarBarStyle(
    val id: String,
    val title: String,
    val subtitle: String,
    val buttonStyle: ButtonStyle,
    val island: Boolean,
    val filled: Boolean,
    val textOnly: Boolean,
    val itemWidth: Int,
    val iconSize: Int,
    val itemGap: Int,
    val groupPad: Int,
) {
    GLASS_STRIP("strip", "Cam Şerit", "Tek parça cam şerit, ince ayraçlar", ButtonStyle.LIQUID_GLASS, false, false, false, 72, 28, 4, 4),
    ISLANDS("islands", "Yüzen Adacıklar", "Her grup ayrı bir cam adacık", ButtonStyle.LIQUID_GLASS, true, false, false, 68, 28, 0, 12),
    COMPACT_MONO("mono", "Kompakt Mono", "Sıkı dizilim, siyah-beyaz, keskin köşe", ButtonStyle.PRO_MONO, false, true, false, 64, 24, 4, 0),
    BIG_TOUCH("big", "Büyük Dokunma", "72dp hedef, iri simgeler", ButtonStyle.FROSTED, false, true, false, 88, 34, 8, 4),
    NEON_EDGE("neon", "Neon Kenar", "Mavi ışıklı ince kenar", ButtonStyle.HALO, false, true, false, 72, 28, 8, 4),
    GRAPHITE_CLASSIC("graphite", "Grafit Klasik", "Düz koyu kutular, 1px kenar", ButtonStyle.GRAPHITE, false, true, false, 72, 28, 8, 4),
    MINIMAL_TEXT("text", "Minimal Metin", "Simgesiz, yalnız yazı", ButtonStyle.GRAPHITE, false, false, true, 64, 0, 4, 4);

    companion object {
        val Default = GLASS_STRIP
        fun fromId(id: String?): CarBarStyle = entries.firstOrNull { it.id == id } ?: Default
    }
}

/** Bir grubun çubuktaki ayarı. */
data class CarBarEntry(val group: CarBarGroup, val visible: Boolean = true, val style: CarBarStyle = CarBarStyle.Default)

/**
 * Çubuk yapılandırması (kalıcı; [encode]/[decode]). [entries] her grubu tam bir kez, görünüm sırasıyla içerir.
 * [heightDp] 64/72/84 ([CarBarLayout.Heights]); [showInCockpit] false → Kokpit ana ekranında çubuk gizlenir.
 */
data class CarBarConfig(
    val enabled: Boolean = true,
    val entries: List<CarBarEntry> = DefaultEntries,
    val heightDp: Int = 72,
    val showInCockpit: Boolean = true,
) {
    val visibleEntries: List<CarBarEntry> get() = entries.filter { it.visible }

    fun entry(group: CarBarGroup): CarBarEntry = entries.first { it.group == group }

    fun withVisible(group: CarBarGroup, visible: Boolean) = copy(entries = entries.map { if (it.group == group) it.copy(visible = visible) else it })

    fun withStyle(group: CarBarGroup, style: CarBarStyle) = copy(entries = entries.map { if (it.group == group) it.copy(style = style) else it })

    /** Tüm gruplara aynı tasarım ("Tümüne uygula"). */
    fun withStyleForAll(style: CarBarStyle) = copy(entries = entries.map { it.copy(style = style) })

    fun withHeight(dp: Int) = copy(heightDp = CarBarLayout.snapHeight(dp))

    /** Grubu [delta] kadar (−1 yukarı/sola, +1 aşağı/sağa) taşır; uçlarda değişmez. */
    fun move(group: CarBarGroup, delta: Int): CarBarConfig {
        val from = entries.indexOfFirst { it.group == group }
        if (from < 0) return this
        val to = (from + delta).coerceIn(0, entries.lastIndex)
        if (to == from) return this
        val list = entries.toMutableList()
        val e = list.removeAt(from)
        list.add(to, e)
        return copy(entries = list)
    }

    fun canMove(group: CarBarGroup, delta: Int): Boolean {
        val i = entries.indexOfFirst { it.group == group }
        return i >= 0 && (i + delta) in entries.indices
    }

    /** "v=1;on=1;h=72;ck=1;g=nav:1:strip,climate:1:islands,…" */
    fun encode(): String = buildString {
        append("v=1;on=").append(if (enabled) 1 else 0)
        append(";h=").append(heightDp)
        append(";ck=").append(if (showInCockpit) 1 else 0)
        append(";g=")
        append(entries.joinToString(",") { "${it.group.id}:${if (it.visible) 1 else 0}:${it.style.id}" })
    }

    companion object {
        /** Varsayılan sıra BYD çubuğuyla aynı mantıkta: gezinme · klima · konfor · medya · uygulama. Klima ortada adacık. */
        val DefaultEntries: List<CarBarEntry> = listOf(
            CarBarEntry(CarBarGroup.NAV, true, CarBarStyle.GLASS_STRIP),
            CarBarEntry(CarBarGroup.CLIMATE, true, CarBarStyle.ISLANDS),
            CarBarEntry(CarBarGroup.COMFORT, true, CarBarStyle.GLASS_STRIP),
            CarBarEntry(CarBarGroup.MEDIA, true, CarBarStyle.GLASS_STRIP),
            CarBarEntry(CarBarGroup.APPS, true, CarBarStyle.GLASS_STRIP),
        )

        val Default = CarBarConfig()

        /**
         * Hoşgörülü çözümleme: bilinmeyen anahtar/grup/tasarım yok sayılır, yinelenen grup ilk hâliyle kalır,
         * eksik gruplar varsayılan ayarıyla sona eklenir, yükseklik en yakın 64/72/84'e oturur. Boş/bozuk → varsayılan.
         */
        fun decode(s: String?): CarBarConfig {
            if (s.isNullOrBlank()) return Default
            val kv = s.split(';').mapNotNull { part ->
                val i = part.indexOf('=')
                if (i <= 0) null else part.substring(0, i).trim() to part.substring(i + 1).trim()
            }.toMap()
            if (kv.isEmpty()) return Default
            val seen = LinkedHashMap<CarBarGroup, CarBarEntry>()
            kv["g"]?.split(',')?.forEach { token ->
                val f = token.split(':')
                val g = CarBarGroup.fromId(f.getOrNull(0)?.trim()) ?: return@forEach
                if (g in seen) return@forEach
                val visible = f.getOrNull(1)?.trim() != "0"
                seen[g] = CarBarEntry(g, visible, CarBarStyle.fromId(f.getOrNull(2)?.trim()))
            }
            DefaultEntries.forEach { d -> if (d.group !in seen) seen[d.group] = d }
            return CarBarConfig(
                enabled = kv["on"] != "0",
                entries = seen.values.toList(),
                heightDp = CarBarLayout.snapHeight(kv["h"]?.toIntOrNull() ?: Default.heightDp),
                showInCockpit = kv["ck"] != "0",
            )
        }
    }
}

/** Yerleşim planı: hangi gruplar, hangi yükseklik/boşluklarla; sığmazsa çubuk yana kayar ([scroll]). */
data class CarBarPlan(
    val entries: List<CarBarEntry>,
    val heightDp: Int,
    /** Sıkı yerleşim: öğeler [CarBarLayout.DENSE_ITEM] genişliğinde, boşluklar dar. */
    val dense: Boolean,
    val edgeDp: Int,
    val groupGapDp: Int,
    /** Sıkı yerleşimde de sığmıyor: yatay kaydırma + kenar solması. */
    val scroll: Boolean,
    /** Tahmini içerik genişliği (kenarlar dahil). */
    val contentWidthDp: Int,
) {
    val isEmpty: Boolean get() = entries.isEmpty()
}

/** Saf yerleşim kuralları (birim testli). */
object CarBarLayout {
    val Heights = listOf(64, 72, 84)

    /** Asgari dokunma hedefi (eldivenli parmak) ve Büyük Dokunma hedefi. */
    const val MIN_TARGET = 64
    const val BIG_TARGET = 72

    /** Sıkı yerleşimde öğe genişliği ve sıcaklık öğesinin genişlikleri. */
    const val DENSE_ITEM = 64
    const val TEMP_ITEM = 104
    const val TEMP_ITEM_DENSE = 88

    /** Çubuğun yan kenar boşluğu ve gruplar arası boşluk (ferah / sıkı). */
    const val EDGE = 32
    const val EDGE_DENSE = 16
    const val GROUP_GAP = 24
    const val GROUP_GAP_DENSE = 8

    /** "Minimal Metin": 16sp SemiBold Inter için karakter başına ortalama genişlik + yatay iç boşluk. */
    const val TEXT_CHAR = 9
    const val TEXT_PAD = 36
    const val TEXT_PAD_DENSE = 24

    fun snapHeight(h: Int): Int = Heights.minBy { abs(it - h) }

    /** Büyük Dokunma görünür bir grupta seçiliyse çubuk en az 72dp olur (72dp hedef sözü). */
    fun effectiveHeight(config: CarBarConfig): Int {
        val h = snapHeight(config.heightDp)
        val big = config.visibleEntries.any { it.style == CarBarStyle.BIG_TOUCH }
        return if (big) maxOf(h, BIG_TARGET) else h
    }

    /** Adacığın üst/alt boşluğu: adacık içindeki dokunma hedefi 64dp'nin altına inmez. */
    fun islandInset(heightDp: Int): Int = ((heightDp - MIN_TARGET) / 2).coerceAtLeast(0)

    /** Öğenin dokunma genişliği (dp). */
    fun itemWidth(item: CarBarItem, style: CarBarStyle, dense: Boolean): Int = when {
        item == CarBarItem.CLIMATE_TEMP -> if (dense) TEMP_ITEM_DENSE else TEMP_ITEM
        style.textOnly && !item.alwaysIcon ->
            maxOf(MIN_TARGET, item.shortLabel.length * TEXT_CHAR + if (dense) TEXT_PAD_DENSE else TEXT_PAD)
        style == CarBarStyle.BIG_TOUCH -> if (dense) BIG_TARGET + 8 else style.itemWidth
        dense -> DENSE_ITEM
        else -> style.itemWidth
    }

    fun itemGap(style: CarBarStyle, dense: Boolean): Int = if (dense) minOf(style.itemGap, 2) else style.itemGap

    fun groupPad(style: CarBarStyle, dense: Boolean): Int = if (dense) minOf(style.groupPad, 8) else style.groupPad

    fun groupWidth(group: CarBarGroup, style: CarBarStyle, dense: Boolean): Int {
        val items = group.items
        return items.sumOf { itemWidth(it, style, dense) } +
            itemGap(style, dense) * (items.size - 1).coerceAtLeast(0) +
            groupPad(style, dense) * 2
    }

    private fun total(entries: List<CarBarEntry>, dense: Boolean): Int {
        val edge = if (dense) EDGE_DENSE else EDGE
        val gap = if (dense) GROUP_GAP_DENSE else GROUP_GAP
        return entries.sumOf { groupWidth(it.group, it.style, dense) } + gap * (entries.size - 1).coerceAtLeast(0) + edge * 2
    }

    /** Önce ferah, olmazsa sıkı yerleşim; o da sığmazsa sıkı + yatay kaydırma. */
    fun plan(config: CarBarConfig, availableWidthDp: Int): CarBarPlan {
        val entries = config.visibleEntries
        val h = effectiveHeight(config)
        for (dense in listOf(false, true)) {
            val w = total(entries, dense)
            if (w <= availableWidthDp) {
                return CarBarPlan(
                    entries, h, dense, if (dense) EDGE_DENSE else EDGE, if (dense) GROUP_GAP_DENSE else GROUP_GAP, false, w,
                )
            }
        }
        return CarBarPlan(entries, h, true, EDGE_DENSE, GROUP_GAP_DENSE, true, total(entries, true))
    }
}

/** Çubuğun gösterdiği canlı (yalnız okunan) değerler. Kabin sıcaklığı doğrulanmış kaynak yoksa null. */
data class CarBarLive(
    /** Aracın kabin sıcaklığı (°C) — yalnız gerçek, doğrulanmış kaynaktan; şu an böyle bir kaynak yok → null. */
    val cabinTempC: Int? = null,
    /** Dış hava (°C, hava durumu servisi; araç sensörü değil). */
    val outsideTempC: Int? = null,
    val playing: Boolean = false,
    val homeSelected: Boolean = false,
    val splitActive: Boolean = false,
) {
    /** Sıcaklık öğesinin metni ve etiketi: kabin → "21°"/KABİN, yoksa dış → "12°"/DIŞARI, yoksa null (yalnız simge + KLİMA). */
    fun temperatureReadout(): Pair<String, String>? = when {
        cabinTempC != null -> "$cabinTempC°" to "KABİN"
        outsideTempC != null -> "$outsideTempC°" to "DIŞARI"
        else -> null
    }
}
