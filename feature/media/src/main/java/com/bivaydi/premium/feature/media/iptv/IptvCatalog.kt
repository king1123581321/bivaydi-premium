package com.bivaydi.premium.feature.media.iptv

/**
 * Ham M3U kayıtlarından kanal kataloğu: ad temizleme, aynı adlı kayıtları birleştirme (adresler yedek olur),
 * Türkçe kategori eşlemesi ve "ulusal önce" sıralaması. Saf Kotlin; birim test edilir.
 */
object IptvCatalog {

    /** Sıfır kurulum: ilk açılışta bu sırayla ilk çalışan kanal seçilir (katlanmış anahtarlar). */
    val PREFERRED_ORDER: List<String> = listOf(
        "trt 1", "atv", "show tv", "star tv", "kanal d", "now", "tv8", "trt haber", "haberturk", "kanal 7",
        "teve2", "trt 2", "a haber", "beyaz tv", "tv 100", "trt spor",
    )

    /** Ulusal (genel / eğlence) yayıncılar — katlanmış ad anahtarları. */
    private val NATIONAL = setOf(
        "trt 1", "trt 2", "trt 4k", "trt turk", "trt avaz", "trt kurdi", "trt arapca", "trt world", "atv", "show tv",
        "star tv", "kanal d", "now", "fox", "fox tv", "tv8", "tv8,5", "tv8.5", "tv 8", "tv 8,5", "tv 8.5", "teve2",
        "beyaz tv", "kanal 7", "tv 4", "tv4", "360", "show max", "showmax", "dmax", "tlc", "a2", "a2 tv", "ulke tv",
        "tvnet", "flash tv", "kanal 7 avrupa", "euro d", "euro star", "atv avrupa", "show turk", "tv 360", "tv5",
        "tv 5", "trt muzik", "trt belgesel", "trt cocuk", "trt spor", "trt spor yildiz", "trt haber", "trt 3",
    )

    // ---- metin yardımcıları ----

    private val QUALITY_TAG = Regex("""\(\s*\d{3,4}[pi]\s*\)""", RegexOption.IGNORE_CASE)
    private val BRACKET_TAG = Regex("""\[[^\]]*]""")
    /** Free-TV işaretleri (Ⓖ bölge engelli, Ⓨ YouTube, Ⓢ SD …). */
    private val CIRCLED_MARK = Regex("[\\u24B6-\\u24E9]")
    private val SPACES = Regex("""\s+""")

    /** "TRT 1 (1080p) [Geo-blocked]" → "TRT 1". */
    fun displayName(raw: String): String =
        raw.replace(QUALITY_TAG, " ").replace(BRACKET_TAG, " ").replace(CIRCLED_MARK, " ").replace(SPACES, " ").trim()
            .trim('-', '|', '·', ' ').ifEmpty { raw.trim() }

    /** Türkçe harfleri ASCII'ye katlar ve küçültür (İ/I/ı → i, ş → s, ğ → g, ü → u, ö → o, ç → c). */
    fun fold(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            sb.append(
                when (c) {
                    'İ', 'I', 'ı', 'i' -> 'i'
                    'Ş', 'ş' -> 's'
                    'Ğ', 'ğ' -> 'g'
                    'Ü', 'ü' -> 'u'
                    'Ö', 'ö' -> 'o'
                    'Ç', 'ç' -> 'c'
                    'Â', 'â' -> 'a'
                    'Î', 'î' -> 'i'
                    'Û', 'û' -> 'u'
                    else -> c.lowercaseChar()
                },
            )
        }
        return sb.toString()
    }

    private val KEY_DROP = setOf("hd", "fhd", "sd", "tv-hd", "canli", "live")

    /**
     * Farklı listelerde farklı yazılan aynı kanallar (katlanmış anahtar → ortak anahtar). Yalnız kesin eşleşmeler;
     * ortak anahtar mevcut kimliklerden biridir (favoriler / son kanal bozulmasın).
     */
    private val KEY_ALIASES = mapOf(
        "tv 8" to "tv8", "tv 8,5" to "tv8,5", "tv 8.5" to "tv8.5", "trt1" to "trt 1", "trt2" to "trt 2",
        "haber turk" to "haberturk", "showtv" to "show tv", "startv" to "star tv", "kanald" to "kanal d", "now tv" to "now",
    )

    /** Birleştirme anahtarı: temiz ad, katlanmış; "HD/FHD/SD" sözcükleri ve noktalama sadeleşir. "TRT 1 HD" == "trt 1". */
    fun key(raw: String): String {
        val words = fold(displayName(raw))
            .replace(Regex("""[^a-z0-9,.+&]+"""), " ")
            .trim().split(' ').filter { it.isNotEmpty() && it !in KEY_DROP }
        val k = words.joinToString(" ").ifEmpty { fold(raw.trim()) }
        return KEY_ALIASES[k] ?: k
    }

    // ---- adresler ----

    /** Oynatıcının açamayacağı adresler (YouTube/Twitch sayfaları, DASH .mpd): listeye alınmaz. */
    fun isUnplayableUrl(url: String): Boolean {
        val u = url.lowercase()
        val host = runCatching { java.net.URI(url.trim()).host?.lowercase() }.getOrNull() ?: ""
        if (host == "youtu.be" || host.endsWith("youtube.com") || host.endsWith("twitch.tv")) return true
        return u.substringBefore('?').substringBefore('#').endsWith(".mpd")
    }

    /** Tekrar denetimi için adres anahtarı: şema yok sayılır (http ↔ https aynı), alan adı küçük harf, sondaki "/" atılır. */
    fun urlKey(url: String): String {
        val t = url.trim()
        val noScheme = t.substringAfter("://", t)
        val slash = noScheme.indexOf('/')
        val host = (if (slash < 0) noScheme else noScheme.substring(0, slash)).lowercase()
        val rest = if (slash < 0) "" else noScheme.substring(slash)
        return (host + rest).trimEnd('/')
    }

    /** tvg-country yoksa iptv-org tvg-id'sinden ülke: "TRT1.tr@SD" → "tr". */
    fun countryOf(e: M3uEntry): String? {
        e.country?.let { c -> return fold(c.split(';', ',').first().trim()).takeIf { it.isNotEmpty() } }
        val id = e.tvgId ?: return null
        val base = id.substringBefore('@')
        val dot = base.lastIndexOf('.')
        if (dot < 0 || dot == base.length - 1) return null
        return fold(base.substring(dot + 1)).takeIf { it.length in 2..3 }
    }

    // ---- kategori ----

    private fun words(s: String): List<String> = fold(s).split(Regex("""[^a-z0-9]+""")).filter { it.isNotEmpty() }

    private fun hasAny(ws: List<String>, vararg needles: String) = needles.any { it in ws }
    private fun startsAny(ws: List<String>, vararg prefixes: String) = ws.any { w -> prefixes.any { w.startsWith(it) } }

    /**
     * Kategori: önce addaki güçlü ipuçları ("Haber", "News", "Spor", "Belgesel", "Çocuk", "Müzik"…), sonra group-title
     * anahtar sözcükleri (iptv-org: News, Sports, Documentary, Kids, Music, Religious…), sonra ulusal yayıncı listesi;
     * genel/eğlence içerikli ama ulusal olmayan TR kanalları Yerel; kalanlar Diğer.
     */
    fun categorize(name: String, groups: List<String>, country: String?, defaultCountry: String? = null): IptvCategory {
        val n = words(displayName(name))
        val k = key(name)
        val g = groups.flatMap { words(it) }

        // 1a) Addaki açık kategori sözcükleri ("TGRT Belgesel" → Belgesel, "beIN Sports Haber" → Spor)
        when {
            startsAny(n, "spor", "sport") -> return IptvCategory.SPOR
            startsAny(n, "belgesel", "documentar") -> return IptvCategory.BELGESEL
            startsAny(n, "cocuk", "kids") -> return IptvCategory.COCUK
            startsAny(n, "muzik", "music") -> return IptvCategory.MUZIK
            startsAny(n, "haber") || hasAny(n, "news") -> return IptvCategory.HABER
            hasAny(n, "diyanet", "dini", "semerkand", "lalegul", "hilal", "mekameleen", "quran", "kuran") -> return IptvCategory.DINI
        }
        // 1b) Bilinen marka adları
        when {
            hasAny(n, "bein", "eurosport", "tjk", "fb", "gs", "bjk", "aspor") -> return IptvCategory.SPOR
            hasAny(n, "discovery", "geographic", "history", "animal", "planet", "viasat", "dmax") -> return IptvCategory.BELGESEL
            hasAny(n, "minika", "cartoon", "baby", "disney", "nickelodeon", "nick", "yumurcak", "toon", "zarok") -> return IptvCategory.COCUK
            hasAny(n, "kral", "pop", "dream", "number1", "power", "turku", "fm", "radyo", "radio", "mtv", "hits") -> return IptvCategory.MUZIK
            hasAny(n, "cnn", "ntv", "tgrt", "ulusal", "halk", "sozcu", "ekol", "bloomberg", "cnbc", "euronews", "tele1", "krt", "haberturk") ->
                return IptvCategory.HABER
        }
        // 2) group-title
        when {
            hasAny(g, "news", "haber", "business", "weather", "legislative") -> return IptvCategory.HABER
            hasAny(g, "sports", "sport", "spor") -> return IptvCategory.SPOR
            hasAny(g, "documentary", "belgesel", "science", "outdoor", "travel", "nature") -> return IptvCategory.BELGESEL
            hasAny(g, "kids", "animation", "cocuk", "children") -> return IptvCategory.COCUK
            hasAny(g, "music", "muzik") -> return IptvCategory.MUZIK
            hasAny(g, "religious", "dini", "religion") -> return IptvCategory.DINI
            hasAny(g, "local", "yerel") -> return IptvCategory.YEREL
        }
        // 3) Ulusal yayıncılar
        if (k in NATIONAL) return IptvCategory.ULUSAL
        // 4) Genel / eğlence: TR ise yerel, değilse diğer
        val c = country ?: defaultCountry
        val generalish = g.isEmpty() || hasAny(
            g, "general", "entertainment", "movies", "series", "comedy", "family", "culture", "lifestyle", "cooking",
            "classic", "undefined", "education", "relax", "auto", "shop", "genel", "eglence",
        )
        if (generalish && c == "tr") return IptvCategory.YEREL
        return IptvCategory.DIGER
    }

    // ---- birleştirme ----

    /**
     * Kayıtları kanallara birleştirir: aynı anahtar → tek kanal; adresler ilk görülme sırasıyla, tekrarlar ([urlKey]:
     * http/https farkı dahil) atılarak
     * yedek olarak eklenir ("[Geo-blocked]" / "[Not 24/7]" adresler sona). Logo/grup/ülke ilk dolu değerden.
     * [defaultCountry]: kaynağın ülkesi (ör. tr.m3u → "tr"), kayıt ülke taşımıyorsa kategori için kullanılır.
     */
    fun merge(entries: List<M3uEntry>, defaultCountry: (M3uEntry) -> String? = { null }): List<IptvChannel> {
        class Acc(val key: String, var name: String) {
            val streams = ArrayList<IptvStream>()
            val urlKeys = HashSet<String>()
            var logo: String? = null
            val groups = LinkedHashSet<String>()
            var country: String? = null
            var tvgId: String? = null
            var fallbackCountry: String? = null
        }
        val map = LinkedHashMap<String, Acc>()
        for (e in entries) {
            val name = displayName(e.rawName)
            if (name.isBlank() || e.url.isBlank() || isUnplayableUrl(e.url)) continue
            val k = key(e.rawName)
            val acc = map.getOrPut(k) { Acc(k, name) }
            val uk = urlKey(e.url)
            if (acc.urlKeys.add(uk)) {
                val tags = fold(e.rawName)
                acc.streams += IptvStream(
                    url = e.url, userAgent = e.userAgent, referrer = e.referrer,
                    geoBlocked = "geo-blocked" in tags || "geo blocked" in tags,
                    notAlwaysOn = "not 24/7" in tags,
                )
            }
            if (acc.logo == null) acc.logo = e.logo
            acc.groups += e.groups
            if (acc.country == null) acc.country = countryOf(e)
            if (acc.fallbackCountry == null) acc.fallbackCountry = defaultCountry(e)
            if (acc.tvgId == null) acc.tvgId = e.tvgId
        }
        return map.values.map { a ->
            val ordered = a.streams.sortedBy { (if (it.geoBlocked) 2 else 0) + (if (it.notAlwaysOn) 1 else 0) }
            val groups = a.groups.toList()
            IptvChannel(
                id = a.key, name = a.name, streams = ordered, logo = a.logo, groups = groups,
                country = a.country, tvgId = a.tvgId,
                category = categorize(a.name, groups, a.country, a.fallbackCountry),
            )
        }
    }

    /**
     * Liste sırası: tercihli ulusal kanallar (PREFERRED_ORDER sırasıyla), sonra kategori sırası; aynı kategoride önce
     * [rank] (sağlık: çalışan 0, bilinmeyen 1, ölü 2), sonra kaynak sırası.
     */
    fun sort(channels: List<IptvChannel>, rank: (IptvChannel) -> Int = { 0 }): List<IptvChannel> {
        val pref = PREFERRED_ORDER.withIndex().associate { it.value to it.index }
        return channels.withIndex().sortedWith(
            compareBy<IndexedValue<IptvChannel>> { pref[it.value.id] ?: Int.MAX_VALUE }
                .thenBy { it.value.category.ordinal }
                .thenBy { rank(it.value) }
                .thenBy { it.index },
        ).map { it.value }
    }
}
