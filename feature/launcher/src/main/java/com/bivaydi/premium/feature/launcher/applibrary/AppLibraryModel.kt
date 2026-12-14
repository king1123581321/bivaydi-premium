package com.bivaydi.premium.feature.launcher.applibrary

import java.text.Collator
import java.text.Normalizer
import java.util.Locale
import kotlin.math.pow

/*
 * Uygulama Arşivi — saf mantık (Android'siz; birim test edilir):
 *  • kategori sezgisi (ApplicationInfo.category + paket/etiket ipuçları),
 *  • başlatma sayacı (zamanla yarılanan puan) → "Öneriler",
 *  • Türkçe duyarlı arama normalleştirme ve alfabetik bölümler,
 *  • kart yerleşimi (3 büyük + 2×2 mini küme) ve rozet metni.
 */

/** Başlatılabilir bir uygulama (MAIN/LAUNCHER etkinliği). */
data class AppEntry(
    val packageName: String,
    /** Başlatılacak etkinlik sınıfı (boşsa paketin başlatma intent'i kullanılır). */
    val activityName: String,
    val label: String,
    /** `ApplicationInfo.category` (−1 = tanımsız). */
    val androidCategory: Int = AppCategorizer.CATEGORY_UNDEFINED,
    /** `PackageInfo.firstInstallTime` (0 = bilinmiyor). */
    val firstInstallTime: Long = 0L,
    /** Sistem uygulaması (ön yüklü). */
    val system: Boolean = false,
    /**
     * Web kutucuğu (uygulama kurulu değil): uygulama içi hedef ([WebApps] kimliği, ör. "web:youtube"). null = gerçek uygulama.
     * Kurulu gerçek uygulama varsa kutucuk onun girdisidir (kendi simgesiyle açılır).
     */
    val webTarget: String? = null,
) {
    val isWeb: Boolean get() = webTarget != null
}

/** Arşiv kategorileri (sıra = ekrandaki sıra). */
enum class LibraryCategory(val title: String) {
    SUGGESTIONS("Öneriler"),
    RECENT("Son Eklenenler"),
    INTERNET("İnternet"),
    VEHICLE("Araç"),
    NAVIGATION("Navigasyon & Seyahat"),
    AUDIO("Müzik & Ses"),
    SOCIAL("Sosyal"),
    VIDEO("Video & İzlenceler"),
    PRODUCTIVITY("Üretkenlik"),
    NEWS("Haberler"),
    IMAGE("Fotoğraf"),
    GAMES("Oyunlar"),
    UTILITIES("Araçlar"),
    OTHER("Diğer"),
}

data class CategoryGroup(val category: LibraryCategory, val apps: List<AppEntry>)

// ------------------------------------------------------------------ arama metni

object SearchText {
    private val TR = Locale("tr", "TR")
    private val MARKS = Regex("\\p{Mn}+")
    private val SPACES = Regex("\\s+")

    /** Türkçe küçük harf (İ→i, I→ı) + ı→i + aksan/çengel atma (ç→c, ğ→g, ö→o, ş→s, ü→u) + boşluk sadeleştirme. */
    fun normalize(s: String): String {
        val lower = s.trim().lowercase(TR).replace('ı', 'i')
        return Normalizer.normalize(lower, Normalizer.Form.NFD).replace(MARKS, "").replace(SPACES, " ")
    }

    /** Eşleşme sırası: 0 = baştan, 1 = bir kelimenin başından, 2 = içinde; eşleşmezse null. */
    fun matchRank(label: String, query: String): Int? {
        val q = normalize(query)
        if (q.isEmpty()) return 0
        val l = normalize(label)
        return when {
            l.startsWith(q) -> 0
            l.split(' ', '-', '.', '_').any { it.startsWith(q) } -> 1
            l.contains(q) -> 2
            else -> null
        }
    }

    /** Canlı süzme: eşleşenler, önce eşleşme sırası sonra Türkçe alfabe. */
    fun filter(apps: List<AppEntry>, query: String): List<AppEntry> {
        if (normalize(query).isEmpty()) return Alphabet.sorted(apps)
        val c = Alphabet.collator()
        return apps.mapNotNull { a -> matchRank(a.label, query)?.let { it to a } }
            .sortedWith(compareBy<Pair<Int, AppEntry>> { it.first }.thenComparator { x, y -> c.compare(x.second.label, y.second.label) })
            .map { it.second }
    }
}

// ------------------------------------------------------------------ alfabe

object Alphabet {
    private val TR = Locale("tr", "TR")
    const val OTHER_SECTION = "#"

    fun collator(): Collator = Collator.getInstance(TR).apply { strength = Collator.SECONDARY }

    fun sorted(apps: List<AppEntry>): List<AppEntry> {
        val c = collator()
        return apps.sortedWith { a, b -> c.compare(a.label, b.label) }
    }

    /** Bölüm harfi: etiketin ilk harfi (Türkçe büyük harf: i→İ, ç→Ç); harf değilse "#". */
    fun sectionOf(label: String): String {
        val ch = label.trim().firstOrNull() ?: return OTHER_SECTION
        if (!ch.isLetter()) return OTHER_SECTION
        return ch.toString().uppercase(TR)
    }

    /** Alfabetik bölümler ("#" en sonda). */
    fun sections(apps: List<AppEntry>): List<Pair<String, List<AppEntry>>> {
        val c = collator()
        val grouped = sorted(apps).groupBy { sectionOf(it.label) }
        val keys = grouped.keys.sortedWith { a, b ->
            when {
                a == OTHER_SECTION && b != OTHER_SECTION -> 1
                b == OTHER_SECTION && a != OTHER_SECTION -> -1
                else -> c.compare(a, b)
            }
        }
        return keys.map { it to grouped.getValue(it) }
    }
}

// ------------------------------------------------------------------ kategori sezgisi

object AppCategorizer {
    // android.content.pm.ApplicationInfo.CATEGORY_* (API 26+); Android'siz test için sabit kopyalar.
    const val CATEGORY_UNDEFINED = -1
    const val CATEGORY_GAME = 0
    const val CATEGORY_AUDIO = 1
    const val CATEGORY_VIDEO = 2
    const val CATEGORY_IMAGE = 3
    const val CATEGORY_SOCIAL = 4
    const val CATEGORY_NEWS = 5
    const val CATEGORY_MAPS = 6
    const val CATEGORY_PRODUCTIVITY = 7
    const val CATEGORY_ACCESSIBILITY = 8

    /** Araç: BYD sistem uygulamaları, DiPlay (CarPlay köprüsü), OverDrive (araç verisi), projeksiyon kutuları. */
    private val VEHICLE_PREFIXES = listOf("com.byd.", "com.bydauto.", "com.shihab.diplay", "com.carlinkit.", "cn.manstep.")
    private val VEHICLE_HINTS = listOf("overdrive", "diplay", "dilink", "autokit", "carlinkit")

    /** Ayarlar / sistem araçları (paket içinde geçerse). */
    private val UTILITY_HINTS = listOf(
        "settings", "calculator", "calculator2", "deskclock", "filemanager", "documentsui", "fileexplorer",
        "packageinstaller", "vending", "appstore", "appmarket", "browser", "chrome", "firefox", "opera",
        "soundrecorder", "systemui", "updater",
    )
    private val UTILITY_SEGMENTS = setOf("files", "clock", "calc", "update", "market")
    private val UTILITY_WORDS = setOf("ayarlar", "settings", "hesap makinesi", "saat", "dosyalar", "dosya yoneticisi", "guncelleme")

    /** Bilinen paket/etiket ipuçları → kategori (tanımsız kategori için). Sıra önemlidir. */
    private val HINTS: List<Triple<LibraryCategory, List<String>, Set<String>>> = listOf(
        Triple(
            LibraryCategory.NAVIGATION,
            listOf("maps", "navi", "waze", "sygic", "osmand", "here.app", "yandexnavi", "tomtom", "booking", "airbnb",
                "uber", "ubercab", "bitaksi", "marti", "trip", "flight", "turkishairlines", "pegasus", "evcharge", "zes", "esarj", "voltrun", "trugo"),
            setOf("harita", "haritalar", "navigasyon", "maps", "navigation"),
        ),
        Triple(
            LibraryCategory.AUDIO,
            listOf("spotify", "music", "radio", "podcast", "deezer", "fizy", "soundcloud", "audible", "shazam", "tunein", "muzik", "radyo"),
            setOf("muzik", "radyo", "music", "radio", "podcast"),
        ),
        Triple(
            LibraryCategory.VIDEO,
            listOf("youtube", "netflix", "video", "exxen", "blutv", "disney", "primevideo", "twitch", "vlc", "mxtech", "tabii", "gain"),
            setOf("video", "tv", "film", "dizi"),
        ),
        Triple(
            LibraryCategory.SOCIAL,
            listOf("whatsapp", "telegram", "instagram", "facebook", "twitter", "tiktok", "musically", "snapchat", "discord",
                "securesms", "messenger", "messaging", "mms", "linkedin", "bip", "dialer", "contacts", "incallui", "bluetooth.phone", "btphone"),
            setOf("mesajlar", "mesaj", "telefon", "rehber", "kisiler", "messages", "phone", "contacts"),
        ),
        Triple(
            LibraryCategory.PRODUCTIVITY,
            listOf("gmail", "gm", "mail", "calendar", "docs", "drive", "office", "notes", "keep", "openai", "chatgpt", "anthropic",
                "claude", "gemini", "translate", "github", "slack", "teams", "zoom", "notion", "bank", "wallet"),
            setOf("takvim", "notlar", "posta", "e-posta", "calendar", "notes", "mail", "gmail"),
        ),
        Triple(LibraryCategory.NEWS, listOf("news", "haber", "flipboard"), setOf("haberler", "haber", "news")),
        Triple(
            LibraryCategory.IMAGE,
            listOf("camera", "photo", "gallery", "album", "snapseed", "lightroom"),
            setOf("kamera", "galeri", "fotograflar", "fotograf", "camera", "gallery", "photos"),
        ),
        Triple(LibraryCategory.GAMES, listOf("game", "games", "oyun"), setOf("oyun", "oyunlar", "games")),
    )

    fun fromAndroidCategory(category: Int): LibraryCategory? = when (category) {
        CATEGORY_GAME -> LibraryCategory.GAMES
        CATEGORY_AUDIO -> LibraryCategory.AUDIO
        CATEGORY_VIDEO -> LibraryCategory.VIDEO
        CATEGORY_IMAGE -> LibraryCategory.IMAGE
        CATEGORY_SOCIAL -> LibraryCategory.SOCIAL
        CATEGORY_NEWS -> LibraryCategory.NEWS
        CATEGORY_MAPS -> LibraryCategory.NAVIGATION
        CATEGORY_PRODUCTIVITY -> LibraryCategory.PRODUCTIVITY
        CATEGORY_ACCESSIBILITY -> LibraryCategory.UTILITIES
        else -> null
    }

    fun isVehicle(packageName: String, label: String = ""): Boolean {
        val pkg = packageName.lowercase(Locale.ROOT)
        if (VEHICLE_PREFIXES.any { pkg.startsWith(it) } || pkg == "com.byd") return true
        val l = SearchText.normalize(label).replace(" ", "")
        return VEHICLE_HINTS.any { pkg.contains(it) || l.contains(it) }
    }

    /** Tek uygulamanın otomatik kategorisi (Öneriler / Son Eklenenler dışında; her uygulama tam bir otomatik kategoride). */
    fun categorize(app: AppEntry): LibraryCategory {
        val pkg = app.packageName.lowercase(Locale.ROOT)
        val segments = pkg.split('.')
        val label = SearchText.normalize(app.label)
        if (isVehicle(app.packageName, app.label)) return LibraryCategory.VEHICLE
        fromAndroidCategory(app.androidCategory)?.let { return it }
        if (UTILITY_HINTS.any { pkg.contains(it) } || segments.any { it in UTILITY_SEGMENTS } || label in UTILITY_WORDS) {
            return LibraryCategory.UTILITIES
        }
        for ((cat, pkgHints, labelWords) in HINTS) {
            // Kısa ipuçları (≤4 harf: "maps", "bip", "vlc") yalnız tam paket parçasıyla eşleşir; uzunlar içerikte aranır.
            if (pkgHints.any { h -> if (h.length <= 4) segments.any { it == h } else pkg.contains(h) }) return cat
            if (label in labelWords || label.split(' ').any { it in labelWords }) return cat
        }
        return if (app.system) LibraryCategory.UTILITIES else LibraryCategory.OTHER
    }
}

// ------------------------------------------------------------------ başlatma puanı

/** Bir paketin başlatma puanı: her açılış +1, zamanla yarılanır. */
data class LaunchScore(val score: Double, val lastMs: Long)

object LaunchRanking {
    /** Yarılanma süresi: bir hafta açılmayan uygulamanın puanı yarıya iner. */
    const val HALF_LIFE_MS = 7L * 24 * 60 * 60 * 1000
    /** Bu puanın altı "öneri" sayılmaz (≈ 2 aydır açılmamış tek açılış). */
    const val MIN_SUGGEST_SCORE = 0.01

    fun decayed(s: LaunchScore, nowMs: Long): Double {
        val dt = (nowMs - s.lastMs).coerceAtLeast(0L).toDouble()
        return s.score * 0.5.pow(dt / HALF_LIFE_MS)
    }

    fun bump(prev: LaunchScore?, nowMs: Long): LaunchScore =
        LaunchScore((prev?.let { decayed(it, nowMs) } ?: 0.0) + 1.0, nowMs)

    fun encode(s: LaunchScore): String = "${s.score};${s.lastMs}"

    fun decode(raw: String?): LaunchScore? {
        val parts = raw?.split(';') ?: return null
        if (parts.size != 2) return null
        val score = parts[0].toDoubleOrNull() ?: return null
        val last = parts[1].toLongOrNull() ?: return null
        if (score.isNaN() || score < 0) return null
        return LaunchScore(score, last)
    }

    /** Öneriler: yalnız kurulu, gizlenmemiş, puanı eşiği geçen paketler; puan ↓, eşitlikte son açılış ↓. */
    fun suggestions(
        stats: Map<String, LaunchScore>, available: Set<String>, hidden: Set<String>, nowMs: Long, limit: Int,
    ): List<String> = stats.asSequence()
        .filter { (pkg, _) -> pkg in available && pkg !in hidden }
        .map { (pkg, s) -> Triple(pkg, decayed(s, nowMs), s.lastMs) }
        .filter { it.second >= MIN_SUGGEST_SCORE }
        .sortedWith(compareByDescending<Triple<String, Double, Long>> { it.second }.thenByDescending { it.third })
        .take(limit)
        .map { it.first }
        .toList()
}

// ------------------------------------------------------------------ arşiv kurulumu

object AppLibraryBuilder {
    const val SUGGESTION_LIMIT = 12
    const val RECENT_LIMIT = 16

    /** Öneriler · Son Eklenenler · otomatik kategoriler (boşlar gizli). */
    fun build(
        apps: List<AppEntry>,
        stats: Map<String, LaunchScore>,
        hidden: Set<String>,
        nowMs: Long,
    ): List<CategoryGroup> {
        if (apps.isEmpty()) return emptyList()
        val byPkg = apps.associateBy { it.packageName }
        val c = Alphabet.collator()
        val score: (AppEntry) -> Double = { a -> stats[a.packageName]?.let { LaunchRanking.decayed(it, nowMs) } ?: 0.0 }
        val usageOrder = Comparator<AppEntry> { a, b ->
            val d = score(b).compareTo(score(a))
            if (d != 0) d else c.compare(a.label, b.label)
        }
        val out = ArrayList<CategoryGroup>()

        val suggested = LaunchRanking.suggestions(stats, byPkg.keys, hidden, nowMs, SUGGESTION_LIMIT).mapNotNull { byPkg[it] }
        if (suggested.isNotEmpty()) out += CategoryGroup(LibraryCategory.SUGGESTIONS, suggested)

        val recent = recentlyAdded(apps)
        if (recent.isNotEmpty()) out += CategoryGroup(LibraryCategory.RECENT, recent)

        val auto = apps.groupBy { AppCategorizer.categorize(it) }
        LibraryCategory.entries
            .filter { it != LibraryCategory.SUGGESTIONS && it != LibraryCategory.RECENT }
            .forEach { cat -> auto[cat]?.takeIf { it.isNotEmpty() }?.let { out += CategoryGroup(cat, it.sortedWith(usageOrder)) } }
        return out
    }

    /**
     * Son eklenenler: kurulum zamanı ↓. Ön yüklü sistem uygulamaları (hepsi fabrika tarihli) hariç;
     * kullanıcı kurulumu hiç yoksa kategori gizlenir.
     */
    fun recentlyAdded(apps: List<AppEntry>, limit: Int = RECENT_LIMIT): List<AppEntry> =
        apps.filter { !it.system && it.firstInstallTime > 0L }
            .sortedByDescending { it.firstInstallTime }
            .take(limit)
}

// ------------------------------------------------------------------ web kutucukları

/**
 * Her zaman görünen web kutucukları (Öneriler + "İnternet"): YouTube, YouTube Music, Google Chrome. Gerçek uygulama
 * kuruluysa kutucuk o uygulamadır (kendi simgesi, kendisi açılır); değilse uygulama içi tam sayfa web görünümü açılır.
 */
object WebApps {
    data class WebApp(val target: String, val label: String, val packages: List<String>)

    const val YOUTUBE = "web:youtube"
    const val YOUTUBE_MUSIC = "web:music"
    const val BROWSER = "web:browser"

    val ALL = listOf(
        WebApp(YOUTUBE, "YouTube", listOf("com.google.android.youtube", "com.google.android.apps.youtube.unplugged")),
        WebApp(YOUTUBE_MUSIC, "YouTube Music", listOf("com.google.android.apps.youtube.music")),
        WebApp(BROWSER, "Google Chrome", listOf("com.android.chrome", "com.chrome.beta", "com.chrome.dev")),
    )

    /** Sanal kutucuk paket adı (rozet/öneri gizleme anahtarı): "web:youtube". */
    fun virtual(w: WebApp): AppEntry = AppEntry(packageName = w.target, activityName = "", label = w.label, webTarget = w.target)

    /** Kutucuklar: kuruluysa gerçek girdi, değilse sanal web girdisi (sıra sabit). */
    fun tiles(installed: List<AppEntry>): List<AppEntry> {
        val byPkg = installed.associateBy { it.packageName }
        return ALL.map { w -> w.packages.firstNotNullOfOrNull { byPkg[it] } ?: virtual(w) }
    }

    /**
     * Kurulumdan sonraki gruplara web kutucuklarını ekler: Öneriler'in başına (gizlenmemişse; grup yoksa oluşturulur) ve
     * Son Eklenenler'den sonra "İnternet" grubu. Aynı paket Öneriler'de iki kez görünmez.
     */
    fun decorate(groups: List<CategoryGroup>, tiles: List<AppEntry>, hidden: Set<String>): List<CategoryGroup> {
        if (tiles.isEmpty()) return groups
        val out = groups.toMutableList()
        val sIdx = out.indexOfFirst { it.category == LibraryCategory.SUGGESTIONS }
        val suggestTiles = tiles.filter { it.packageName !in hidden }
        if (suggestTiles.isNotEmpty()) {
            if (sIdx >= 0) {
                val rest = out[sIdx].apps.filter { a -> suggestTiles.none { it.packageName == a.packageName } }
                out[sIdx] = CategoryGroup(LibraryCategory.SUGGESTIONS, (suggestTiles + rest).take(AppLibraryBuilder.SUGGESTION_LIMIT))
            } else out.add(0, CategoryGroup(LibraryCategory.SUGGESTIONS, suggestTiles))
        }
        val after = out.indexOfLast { it.category == LibraryCategory.SUGGESTIONS || it.category == LibraryCategory.RECENT }
        out.add(after + 1, CategoryGroup(LibraryCategory.INTERNET, tiles))
        return out
    }
}

// ------------------------------------------------------------------ telefon kutucukları

/**
 * Uygulama içi "Telefon" ve "Rehber" kutucukları (her zaman): bivaydi'nin telefon ekranını açar (uygulama içi hedef,
 * [AppEntry.webTarget] yolu). Öneriler'de değil, "Araç" grubunun başında durur (grup yoksa oluşturulur).
 */
object PhoneTiles {
    const val PHONE = "app:phone"
    const val CONTACTS = "app:contacts"

    fun tiles(): List<AppEntry> = listOf(
        AppEntry(packageName = PHONE, activityName = "", label = "Telefon", webTarget = PHONE),
        AppEntry(packageName = CONTACTS, activityName = "", label = "Rehber", webTarget = CONTACTS),
    )

    fun isPhoneTile(target: String?): Boolean = target == PHONE || target == CONTACTS

    /** Gizlenmemiş telefon kutucuklarını "Araç" grubunun başına ekler (grup yoksa İnternet'ten sonra/sona açılır). */
    fun decorate(groups: List<CategoryGroup>, hidden: Set<String>): List<CategoryGroup> {
        val tiles = tiles().filter { it.packageName !in hidden }
        if (tiles.isEmpty()) return groups
        val out = groups.toMutableList()
        val i = out.indexOfFirst { it.category == LibraryCategory.VEHICLE }
        if (i >= 0) {
            out[i] = CategoryGroup(LibraryCategory.VEHICLE, tiles + out[i].apps.filter { a -> tiles.none { it.packageName == a.packageName } })
        } else {
            val after = out.indexOfLast {
                it.category == LibraryCategory.SUGGESTIONS || it.category == LibraryCategory.RECENT || it.category == LibraryCategory.INTERNET
            }
            out.add(after + 1, CategoryGroup(LibraryCategory.VEHICLE, tiles))
        }
        return out
    }
}

// ------------------------------------------------------------------ arşiv tasarımları

/** Uygulama Arşivi'nin 5 tasarımı (başlıktaki "⋯" ve Görünüm'den). Hepsi aynı arama, rozet ve uzun basma menüsünü paylaşır. */
enum class LibraryDesign(val id: String, val title: String, val subtitle: String) {
    ARCHIVE("archive", "iOS Arşiv", "Kategori kartları, 3 büyük simge + mini küme"),
    GRID("grid", "Izgara", "Büyük simgeler, A–Z bölümleri"),
    LIST("list", "Liste", "Simge, ad, kategori ve boyut"),
    LAUNCHPAD("launchpad", "Dock Rafı", "Sayfalar hâlinde 6×4, sayfa noktaları"),
    SHELVES("shelves", "Kategori Sütunları", "Her kategori yatay bir raf"),
    ;

    companion object {
        val Default = ARCHIVE
        fun fromId(id: String?): LibraryDesign = entries.firstOrNull { it.id == id } ?: Default
    }
}

/** Dock Rafı sayfalaması (saf; birim testli). */
object ShelfPaging {
    fun pages(apps: List<AppEntry>, perPage: Int): List<List<AppEntry>> =
        if (perPage <= 0 || apps.isEmpty()) emptyList() else apps.chunked(perPage)
}

/** Liste tasarımındaki boyut metni ("84 MB", "1,2 GB"; bilinmiyorsa null). */
object SizeText {
    private const val MB = 1024.0 * 1024.0
    fun format(bytes: Long?): String? = when {
        bytes == null || bytes <= 0L -> null
        bytes >= 1024 * MB -> String.format(Locale("tr", "TR"), "%.1f GB", bytes / (1024 * MB))
        bytes >= MB -> "${(bytes / MB).toLong().coerceAtLeast(1)} MB"
        else -> "< 1 MB"
    }
}

// ------------------------------------------------------------------ kart yerleşimi ve rozet

object CardLayout {
    const val LARGE_WITH_CLUSTER = 3
    const val CLUSTER_SIZE = 4

    /** ≤4 uygulama: hepsi büyük (2×2). Fazlası: 3 büyük + sağ alt çeyrekte 2×2 mini küme (en çok 4 küçük simge). */
    fun split(apps: List<AppEntry>): Pair<List<AppEntry>, List<AppEntry>> =
        if (apps.size <= 4) apps to emptyList()
        else apps.take(LARGE_WITH_CLUSTER) to apps.drop(LARGE_WITH_CLUSTER).take(CLUSTER_SIZE)
}

object BadgeText {
    const val CAP = 99

    /** iOS rozeti: 0 → yok, 1…99, fazlası "99+". */
    fun format(count: Int): String? = when {
        count <= 0 -> null
        count > CAP -> "$CAP+"
        else -> count.toString()
    }
}
