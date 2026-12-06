package com.bivaydi.premium.core.vehicle.nav

import com.bivaydi.premium.core.vehicle.hud.HudInstruction
import com.bivaydi.premium.core.vehicle.hud.Maneuver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.roundToInt

/**
 * CarPlay (DiPlay ya da yansıtma uygulaması) bildiriminden ayrıştırılan yönlendirme.
 * Bildirimde OLMAYAN her alan null'dır: mesafe, manevra, varış saati uydurulmaz.
 */
data class CarPlayGuidance(
    val packageName: String,
    /** Okunur talimat metni ("Sağa dönün", "Turn right onto Main St"). */
    val instruction: String?,
    val street: String?,
    /** Manevraya kalan mesafe (m). */
    val distanceM: Int?,
    val maneuver: Maneuver?,
    val roundaboutExit: Int?,
    /** Varış saati metni ("14:32"). */
    val eta: String?,
    val remainingKm: Double?,
    val remainingMin: Int?,
) {
    /** HUD / gösterge için talimat: ancak manevra VE mesafe biliniyorsa (yanlış ok gösterilmez). */
    fun toHudInstruction(): HudInstruction? {
        val m = maneuver ?: return null
        val d = distanceM ?: return null
        return HudInstruction(m, d, street.orEmpty(), roundaboutExit)
    }
}

/** Tanılama listesi satırı ("Son navigasyon bildirimleri"). Yalnız bellekte; kaydedilmez. */
data class NavNotificationLog(
    val packageName: String,
    val title: String,
    val text: String,
    val subText: String,
    val bigText: String,
    /** Duvar saati (ms): son görülme. */
    val wallMs: Long,
    /** Ayrıştırma sonucu özeti; anlaşılamadıysa null. */
    val parsed: String?,
)

/**
 * Navigasyon bildirimi metin ayrıştırıcısı (Türkçe + İngilizce; saf, birim testli).
 * DiPlay'in gerçek bildirim biçimi henüz bilinmiyor; araçtan fotoğraf gelince ayarlanacak (tanılama listesi).
 */
object CarPlayNotificationParser {

    /** DiPlay (doğrulandı: DiPlayLiveMap `com.shihab.diplay.*`) ve bilinen yansıtma / harita uygulamaları. */
    val EXACT_PACKAGES = setOf(
        "com.shihab.diplay",
        "cn.manstep.phonemirrorBox",
        "com.google.android.apps.maps",
    )
    private const val CARLINKIT_PREFIX = "com.carlinkit."

    fun isNavSource(pkg: String?): Boolean =
        pkg != null && (pkg in EXACT_PACKAGES || pkg.startsWith(CARLINKIT_PREFIX))

    private val DISTANCE = Regex(
        """(\d+(?:[.,]\d+)?)\s*(kilometers|kilometer|kilometre|km|meters|meter|metre|miles|mile|mi|feet|ft|yards|yd|m)(?![\p{L}])""",
        RegexOption.IGNORE_CASE,
    )
    private val CLOCK = Regex("""(?<![\d:])([01]?\d|2[0-3])[:.]([0-5]\d)(?![\d:])""")
    private val HOURS = Regex("""(\d+)\s*(saat|sa|hours|hour|hrs|hr|h)(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val MINUTES = Regex("""(\d+)\s*(dakika|dk|minutes|minute|mins|min)(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val SEGMENT_SPLIT = Regex("""\s*[·•|\n]\s*|\s+[-–—]\s+""")
    private val ETA_WORDS = listOf("varış", "arrival", "arrive", "eta", "tahmini").map { normalize(it) }

    fun normalize(s: String): String =
        s.lowercase(Locale.ROOT).replace("\u0307", "").replace('ı', 'i')

    /**
     * [fields]: başlık, metin, alt metin, büyük metin (boş olanlar yok sayılır).
     * Ne manevra ne mesafe bulunursa null (navigasyon bildirimi değil, ör. "CarPlay bağlandı").
     */
    fun parse(packageName: String, title: String?, text: String?, subText: String? = null, bigText: String? = null): CarPlayGuidance? {
        val fields = listOfNotNull(title, text, bigText, subText)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (fields.isEmpty()) return null

        // Özet (varış saati / kalan süre / kalan mesafe) ile talimatı ayır: önce alan, sonra parça ( · • | " - ") düzeyinde.
        val summary = mutableListOf<String>()
        val guidance = mutableListOf<String>()
        for (f in fields) {
            if (isSummary(f) && maneuverOf(f) == null) { summary += f; continue }
            for (seg in f.split(SEGMENT_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }) {
                if (isSummary(seg)) summary += seg else guidance += seg
            }
        }

        var eta: String? = null
        var remainingMin: Int? = null
        var remainingKm: Double? = null
        for (f in summary) {
            if (eta == null) eta = CLOCK.find(f)?.let { "%02d:%s".format(it.groupValues[1].toInt(), it.groupValues[2]) }
            if (remainingMin == null) remainingMin = durationMin(f)
            if (remainingKm == null) remainingKm = DISTANCE.find(f)?.let { metersOf(it) }?.let { it / 1000.0 }
        }

        // Talimat alanları: parçalara ayrılır (· • | " - ").
        var distanceM: Int? = null
        var maneuver: Maneuver? = null
        var exit: Int? = null
        var instruction: String? = null
        var street: String? = null
        val leftovers = mutableListOf<String>()
        for (seg in guidance) {
            val dm = DISTANCE.find(seg)
            if (distanceM == null && dm != null) distanceM = metersOf(dm)?.roundToInt()
            val rest = if (dm != null) seg.removeRange(dm.range).trim() else seg
            val m = maneuverOf(seg)
            if (m != null && maneuver == null) {
                maneuver = m
                exit = roundaboutExit(seg)
                instruction = cleanInstruction(rest)
                if (street == null) street = streetFrom(rest)
            } else if (m == null && rest.isNotEmpty() && rest.any { it.isLetter() } && !isFiller(rest)) {
                leftovers += rest
            }
        }
        if (street == null) street = leftovers.firstOrNull()
        if (maneuver == null && distanceM == null) return null
        return CarPlayGuidance(
            packageName = packageName,
            instruction = instruction ?: leftovers.firstOrNull { it != street },
            street = street?.takeIf { it.isNotBlank() },
            distanceM = distanceM?.takeIf { it in 0..2_000_000 },
            maneuver = maneuver,
            roundaboutExit = exit,
            eta = eta,
            remainingKm = remainingKm,
            remainingMin = remainingMin,
        )
    }

    /** Özet parçası: kalan süre ("18 dk", "1 h 5 min") ya da anahtar sözcüklü saat ("14:32 varış", "ETA 14:32"). */
    private fun isSummary(f: String): Boolean {
        if (MINUTES.containsMatchIn(f) || HOURS.containsMatchIn(f)) return true
        if (CLOCK.find(f) == null) return false
        val n = normalize(f)
        return ETA_WORDS.any { w -> Regex("""(?<![\p{L}])${Regex.escape(w)}(?![\p{L}])""").containsMatchIn(n) }
    }

    private fun durationMin(f: String): Int? {
        val h = HOURS.find(f)?.groupValues?.get(1)?.toIntOrNull()
        val m = MINUTES.find(f)?.groupValues?.get(1)?.toIntOrNull()
        if (h == null && m == null) return null
        return (h ?: 0) * 60 + (m ?: 0)
    }

    /** "1,2 km" → 1200; "1.000 m" (binlik ayırıcı) → 1000; mil/ft/yd çevrilir. */
    internal fun metersOf(m: MatchResult): Double? {
        val rawNum = m.groupValues[1]
        val unit = m.groupValues[2].lowercase(Locale.ROOT)
        val isMeters = unit in setOf("m", "metre", "meter", "meters")
        val num = if (isMeters && Regex("""\d+[.,]\d{3}""").matches(rawNum)) {
            rawNum.replace(".", "").replace(",", "").toDoubleOrNull()
        } else {
            rawNum.replace(',', '.').toDoubleOrNull()
        } ?: return null
        val meters = when (unit) {
            "km", "kilometre", "kilometer", "kilometers" -> num * 1000.0
            "mi", "mile", "miles" -> num * 1609.344
            "ft", "feet" -> num * 0.3048
            "yd", "yards" -> num * 0.9144
            else -> num
        }
        return meters.takeIf { it.isFinite() && it >= 0.0 }
    }

    private fun has(n: String, vararg words: String) = words.any { n.contains(normalize(it)) }
    private fun word(n: String, w: String) = Regex("""(?<![\p{L}])${Regex.escape(normalize(w))}(?![\p{L}])""").containsMatchIn(n)

    /** Manevra türü; emin olunamazsa null (ör. yalnız "çıkış", "birleşin"). */
    fun maneuverOf(s: String): Maneuver? {
        val n = normalize(s)
        val left = has(n, "sola", "soldan", "solda", "sol tarafa", "sol şerit", "sol şerid") || word(n, "left")
        val right = has(n, "sağa", "sağdan", "sağda", "sağ tarafa", "sağ şerit", "sağ şerid") || word(n, "right")
        return when {
            has(n, "hedefe ulaş", "hedefinize ulaş", "varış noktası", "hedef sağda", "hedef solda") ||
                word(n, "arrive") || word(n, "arrived") || word(n, "destination") -> Maneuver.ARRIVE
            has(n, "u dönüşü", "u-dönüşü", "u dönüş", "geri dönün", "u-turn", "u turn", "uturn") -> Maneuver.UTURN
            has(n, "dönel kavşak", "göbek", "roundabout", "rotary", "traffic circle") -> Maneuver.ROUNDABOUT
            has(n, "keskin sol", "sharp left", "sola keskin") -> Maneuver.SHARP_LEFT
            has(n, "keskin sağ", "sharp right", "sağa keskin") -> Maneuver.SHARP_RIGHT
            has(n, "hafif sol", "hafifçe sol", "slight left", "bear left", "keep left", "soldan devam", "solda kal", "sol şeritten devam") -> Maneuver.SLIGHT_LEFT
            has(n, "hafif sağ", "hafifçe sağ", "slight right", "bear right", "keep right", "sağdan devam", "sağda kal", "sağ şeritten devam") -> Maneuver.SLIGHT_RIGHT
            // Çıkış / rampa: taraf yazıyorsa hafif dönüş; yazmıyorsa bilinmiyor.
            has(n, "çıkış", "rampa") || word(n, "exit") || word(n, "ramp") ->
                if (left && !right) Maneuver.SLIGHT_LEFT else if (right && !left) Maneuver.SLIGHT_RIGHT else null
            // Şerit önerisi ("soldaki şeridi kullanın", "use the right lane"): dönüş değil, o tarafa geçiş.
            (has(n, "şerit", "şerid") || word(n, "lane") || word(n, "lanes")) && !has(n, "dön") && !word(n, "turn") ->
                if (left && !right) Maneuver.SLIGHT_LEFT else if (right && !left) Maneuver.SLIGHT_RIGHT else null
            left && !right -> Maneuver.LEFT
            right && !left -> Maneuver.RIGHT
            has(n, "düz devam", "düz gidin", "dümdüz", "devam edin", "ilerleyin", "straight", "continue") -> Maneuver.STRAIGHT
            else -> null
        }
    }

    private val ORDINALS_TR = listOf("birinci", "ikinci", "üçüncü", "dördüncü", "beşinci", "altıncı", "yedinci", "sekizinci")
    private val ORDINALS_EN = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth")

    /** Dönel kavşak çıkış numarası ("2. çıkış", "ikinci çıkış", "3rd exit"); yoksa null. */
    fun roundaboutExit(s: String): Int? {
        val n = normalize(s)
        Regex("""(\d+)\s*\.?\s*(?:ci|cı|cu|cü|nci|ncı|ncu|ncü|inci|ıncı|uncu|üncü|st|nd|rd|th)?\s*(?:çikiş|cikis|exit)""")
            .find(n)?.groupValues?.get(1)?.toIntOrNull()?.let { if (it in 1..10) return it }
        ORDINALS_TR.forEachIndexed { i, w -> if (n.contains(normalize(w) + " ç") || n.contains(normalize(w) + " c")) return i + 1 }
        ORDINALS_EN.forEachIndexed { i, w -> if (Regex("""(?<![\p{L}])$w exit""").containsMatchIn(n)) return i + 1 }
        return null
    }

    /** "300 m sonra sağa dönün" → "Sağa dönün"; baştaki "sonra"/"In ," gibi bağlaçlar atılır. */
    private fun cleanInstruction(rest: String): String? {
        var t = rest.trim().trim(',', ';', ':').trim()
        t = t.replace(Regex("""^(?i)(sonra|içinde|in|after)\b[,\s]*"""), "")
        t = t.replace(Regex("""^(?i)(sonra|içinde)\s+"""), "").trim().trim(',').trim()
        return t.takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase(Locale("tr")) }
    }

    /** Talimattan sokak adı: "… onto/on/toward X", "X yönüne / istikametine / üzerinden …". */
    private fun streetFrom(s: String): String? {
        Regex("""\b(?:onto|toward|towards|on)\s+(.+)$""").find(s)?.groupValues?.get(1)?.trim()?.trimEnd('.')
            ?.takeIf { it.isNotEmpty() }?.let { return it }
        Regex("""^(.+?)\s+(?:yönüne|istikametine|tarafına|üzerinden|caddesine|sokağına)\b""", RegexOption.IGNORE_CASE)
            .find(s)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() && maneuverOf(it) == null }?.let { return it }
        return null
    }

    private fun isFiller(s: String): Boolean = normalize(s.trim().trim(',', '.')) in setOf("sonra", "in", "now", "şimdi", "simdi", "then", "ardından")
}

/**
 * CarPlay yönlendirmesinin uygulama içi merkezi (bildirim dinleyicisi yazar; HUD / gösterge / Kokpit / ses okur).
 * İkincil kaynaktır: kendi rotamız yokken ve son [FRESH_MS] içinde doğrulandıysa kullanılır.
 */
object CarPlayGuidanceHub {
    const val FRESH_MS = 10_000L
    const val LOG_SIZE = 10

    private val _guidance = MutableStateFlow<CarPlayGuidance?>(null)
    /** Son ayrıştırılan yönlendirme (içerik değişince yayılır). Tazelik için [fresh] kullanın. */
    val guidance: StateFlow<CarPlayGuidance?> = _guidance.asStateFlow()

    private val _recent = MutableStateFlow<List<NavNotificationLog>>(emptyList())
    /** Son 10 navigasyon bildirimi (ayrıştırılamayanlar dahil): DiPlay'in gerçek biçimini öğrenmek için. */
    val recent: StateFlow<List<NavNotificationLog>> = _recent.asStateFlow()

    @Volatile private var confirmedAtMs = 0L
    @Volatile private var sourceKey: String? = null
    @Volatile private var step = 0
    private var stepSignature: Pair<Maneuver?, String?>? = null
    private var stepDistance: Int? = null

    /** Ses anonsları için adım kimliği (manevra/sokak değişince ya da mesafe belirgin artınca artar). */
    val stepKey: Int get() = STEP_BASE + step

    /**
     * Bir bildirim görüldü (yeni ya da güncellendi; dinleyici 3 sn'de bir etkin bildirimleri yeniden okur).
     * [elapsedMs] monoton saat, [wallMs] duvar saati (yalnız tanılama). Dönen değer: ayrıştırılmış yönlendirme ya da null.
     */
    @Synchronized
    fun onNotification(
        key: String, packageName: String,
        title: String?, text: String?, subText: String?, bigText: String?,
        elapsedMs: Long, wallMs: Long,
    ): CarPlayGuidance? {
        if (!CarPlayNotificationParser.isNavSource(packageName)) return null
        val g = CarPlayNotificationParser.parse(packageName, title, text, subText, bigText)
        log(NavNotificationLog(packageName, title.orEmpty(), text.orEmpty(), subText.orEmpty(), bigText.orEmpty(), wallMs, g?.let { describe(it) }))
        if (g == null) {
            // Aynı bildirim artık yönlendirme içermiyorsa (ör. rota bitti) eski yönlendirme bırakılır.
            if (key == sourceKey) clear()
            return null
        }
        advanceStep(g)
        sourceKey = key
        confirmedAtMs = elapsedMs
        if (_guidance.value != g) _guidance.value = g
        return g
    }

    /** Bildirim kaldırıldı. */
    @Synchronized
    fun onRemoved(key: String) { if (key == sourceKey) clear() }

    @Synchronized
    fun clear() {
        sourceKey = null
        confirmedAtMs = 0L
        _guidance.value = null
    }

    /** Son [FRESH_MS] içinde doğrulanmış yönlendirme; değilse null. */
    fun fresh(nowElapsedMs: Long): CarPlayGuidance? {
        val g = _guidance.value ?: return null
        val age = nowElapsedMs - confirmedAtMs
        return g.takeIf { confirmedAtMs > 0L && age in 0 until FRESH_MS }
    }

    private fun advanceStep(g: CarPlayGuidance) {
        val sig = g.maneuver to g.street
        val prevD = stepDistance
        val jumpedBack = prevD != null && g.distanceM != null && g.distanceM > prevD + 150
        if (sig != stepSignature || jumpedBack) {
            step = (step + 1) % 1_000_000
            stepSignature = sig
        }
        stepDistance = g.distanceM
    }

    /** Aynı içerik yeniden görülürse yalnız zamanı güncellenip başa alınır (liste her saniye dolmasın). */
    private fun log(e: NavNotificationLog) {
        val rest = _recent.value.filterNot {
            it.packageName == e.packageName && it.title == e.title && it.text == e.text &&
                it.subText == e.subText && it.bigText == e.bigText
        }
        _recent.value = (listOf(e) + rest).take(LOG_SIZE)
    }

    fun describe(g: CarPlayGuidance): String = listOfNotNull(
        g.maneuver?.name,
        g.roundaboutExit?.let { "çıkış $it" },
        g.distanceM?.let { "$it m" },
        g.street,
        g.eta?.let { "varış $it" },
        g.remainingKm?.let { "%.1f km".format(Locale.ROOT, it) },
        g.remainingMin?.let { "$it dk" },
    ).joinToString(" · ")

    /** Kendi rotamızın adım indeksleriyle çakışmasın. */
    private const val STEP_BASE = 10_000_000

    /** Yalnız testler için. */
    @Synchronized
    fun resetForTest() {
        clear()
        _recent.value = emptyList()
        step = 0
        stepSignature = null
        stepDistance = null
    }
}
