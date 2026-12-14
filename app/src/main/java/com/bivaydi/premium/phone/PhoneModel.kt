package com.bivaydi.premium.phone

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/*
 * Telefon ve Rehber — saf mantık (Android'siz; birim test edilir):
 *  • Türkçe katlama (ş/s ç/c ğ/g ı/i ö/o ü/u, büyük/küçük harf duyarsız),
 *  • rehber araması (tam ad › baş › sözcük başı › baş harfler › içerir › numara içinde),
 *  • sesli "X'i ara" çözümü (tek eşleşme → onaylı arama, çok → seçim listesi),
 *  • arama kaydı biçimleri (süre, zaman), BYD telefon uygulaması / içerik sağlayıcısı sezgileri.
 */

data class PhoneNumber(val number: String, val label: String = "")

data class PhoneContact(
    val id: Long,
    val name: String,
    val numbers: List<PhoneNumber>,
    /** Sistem rehberinde yıldızlı (Favoriler). */
    val starred: Boolean = false,
)

enum class CallType(val title: String) {
    INCOMING("Gelen"),
    OUTGOING("Giden"),
    MISSED("Cevapsız"),
    REJECTED("Reddedilen"),
    OTHER("Arama");

    companion object {
        /** `CallLog.Calls.TYPE`: 1 gelen, 2 giden, 3 cevapsız, 4 sesli mesaj, 5 reddedilen, 6 engellenen, 7 başka cihazda yanıtlanan. */
        fun fromAndroid(type: Int): CallType = when (type) {
            1, 7 -> INCOMING
            2 -> OUTGOING
            3 -> MISSED
            5, 6 -> REJECTED
            else -> OTHER
        }
    }
}

data class CallEntry(
    val number: String,
    /** Arama kaydındaki önbellek ad (yoksa rehberden eşlenir). */
    val name: String?,
    val type: CallType,
    val dateMs: Long,
    val durationSec: Long,
)

// ------------------------------------------------------------------ Türkçe metin

object PhoneText {
    private val TR = Locale("tr", "TR")

    /** Türkçe duyarsız katlama: küçük harf (tr), ş→s ç→c ğ→g ı→i ö→o ü→u, noktalama → boşluk, tek boşluk. */
    fun fold(text: String): String {
        val lower = text.lowercase(TR).replace("̇", "")
        val sb = StringBuilder(lower.length)
        for (ch in lower) {
            sb.append(
                when (ch) {
                    'ı', 'î', 'ï', 'í', 'ì' -> 'i'
                    'ş' -> 's'
                    'ç' -> 'c'
                    'ğ' -> 'g'
                    'ö', 'ô', 'ó' -> 'o'
                    'ü', 'û', 'ú', 'ù' -> 'u'
                    'â', 'à', 'á', 'ä' -> 'a'
                    'é', 'è', 'ê', 'ë' -> 'e'
                    else -> if (ch.isLetterOrDigit()) ch else ' '
                },
            )
        }
        return sb.toString().trim().split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    }

    fun digits(text: String): String = text.filter { it in '0'..'9' }

    /**
     * Numara anahtarı (karşılaştırma için): yalnız rakam; "0090…", "+90…" (12 hane), baştaki "0" atılır →
     * Türkiye'de 10 haneli ulusal numara. "+90 532 111 22 33", "0532 111 22 33", "5321112233" aynı anahtar.
     */
    fun numberKey(number: String): String {
        var d = digits(number)
        if (d.startsWith("00")) d = d.drop(2)
        if (d.length == 12 && d.startsWith("90")) d = d.drop(2)
        if (d.length == 11 && d.startsWith("0")) d = d.drop(1)
        return d
    }

    /** Söylenen/yazılan metin bir numara mı (rakam + boşluk/+/-/()); en az [minDigits] hane. */
    fun looksLikeNumber(text: String, minDigits: Int = 3): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        val okChars = t.all { it.isDigit() || it == ' ' || it == '+' || it == '-' || it == '(' || it == ')' || it == '*' || it == '#' }
        return okChars && digits(t).length >= minDigits
    }

    /** Ekranda numara: 10 haneli TR numarası "0532 111 22 33", diğerleri olduğu gibi. */
    fun formatNumber(number: String): String {
        val raw = number.trim()
        val key = numberKey(raw)
        if (key.length == 10 && (raw.startsWith("0") || raw.startsWith("+90") || raw.startsWith("90") || raw.length == 10)) {
            return "0${key.substring(0, 3)} ${key.substring(3, 6)} ${key.substring(6, 8)} ${key.substring(8, 10)}"
        }
        return raw
    }

    /** Ad baş harfleri (avatar): "Ahmet Yılmaz" → "AY", tek sözcük → ilk harf; ad yoksa "#". */
    fun initials(name: String): String {
        val words = name.trim().split(Regex("\\s+")).filter { w -> w.firstOrNull()?.isLetter() == true }
        if (words.isEmpty()) return "#"
        val first = words.first().first()
        val last = words.drop(1).lastOrNull()?.first()
        return buildString {
            append(first.uppercase(TR))
            if (last != null) append(last.uppercase(TR))
        }
    }
}

// ------------------------------------------------------------------ rehber araması

object ContactSearch {
    const val EXACT = 100
    const val PREFIX = 90
    const val ALL_WORDS = 75
    const val WORD_PREFIX = 70
    const val INITIALS = 60
    const val NUMBER = 50
    const val CONTAINS = 40

    /** Eşleşme puanı; 0 = eşleşmez. Boş sorgu herkesle eşleşir (1). */
    fun score(contact: PhoneContact, query: String): Int {
        val q = PhoneText.fold(query)
        if (q.isEmpty()) return 1
        val name = PhoneText.fold(contact.name)
        val words = name.split(' ').filter { it.isNotEmpty() }
        val qWords = q.split(' ')
        var best = 0
        if (name.isNotEmpty()) {
            best = when {
                name == q -> EXACT
                name.startsWith(q) -> PREFIX
                qWords.size > 1 && qWords.all { qw -> words.any { it.startsWith(qw) } } -> ALL_WORDS
                words.any { it.startsWith(q) } -> WORD_PREFIX
                isInitials(q, words) -> INITIALS
                name.contains(q) -> CONTAINS
                else -> 0
            }
        }
        if (best < NUMBER && PhoneText.looksLikeNumber(query)) {
            val qd = PhoneText.digits(query)
            val qk = PhoneText.numberKey(query)
            val hit = contact.numbers.any { n ->
                val d = PhoneText.digits(n.number)
                d.contains(qd) || (qk.length >= 3 && PhoneText.numberKey(n.number).contains(qk))
            }
            if (hit) best = NUMBER
        }
        return best
    }

    /** "ay" → "Ahmet Yılmaz": sorgu (boşluksuz, en az 2 harf) sözcüklerin baş harflerinin başıdır. */
    private fun isInitials(q: String, words: List<String>): Boolean {
        if (q.length < 2 || q.contains(' ') || words.size < 2 || !q.all { it.isLetter() }) return false
        val initials = words.mapNotNull { it.firstOrNull() }.joinToString("")
        return initials.startsWith(q)
    }

    /** Puana göre (eşitse yıldızlı önce, sonra ada göre) sıralı eşleşmeler. */
    fun search(contacts: List<PhoneContact>, query: String, limit: Int = Int.MAX_VALUE): List<PhoneContact> {
        val collator = java.text.Collator.getInstance(Locale("tr", "TR"))
        return contacts.asSequence()
            .map { it to score(it, query) }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<PhoneContact, Int>> { it.second }
                    .thenByDescending { it.first.starred }
                    .thenComparator { a, b -> collator.compare(a.first.name, b.first.name) },
            )
            .take(limit)
            .map { it.first }
            .toList()
    }

    /** Alfabetik bölüm harfi (Türkçe harfler kendi bölümünde: Ç, Ş, Ü…); harf değilse "#". */
    fun sectionOf(name: String): String {
        val c = name.trim().firstOrNull() ?: return "#"
        return if (c.isLetter()) c.toString().uppercase(Locale("tr", "TR")) else "#"
    }
}

// ------------------------------------------------------------------ sesli arama

data class CallOption(val name: String?, val number: PhoneNumber)

sealed interface VoiceCallResolution {
    /** Tek hedef: onaylı arama kartı (geri sayım + İptal). */
    data class Single(val option: CallOption) : VoiceCallResolution
    /** Birden çok kişi ya da numara: seçim listesi. */
    data class Choose(val query: String, val options: List<CallOption>) : VoiceCallResolution
    data class NotFound(val query: String) : VoiceCallResolution
}

object VoiceCallResolver {
    const val MAX_OPTIONS = 8

    /** Türkçe belirtme/yönelme eki ("ahmeti", "ayseyi", "annemi") — ekli ve eksiz biçim birlikte denenir. */
    private val SUFFIXES = listOf("yi", "yu", "ye", "ya", "ni", "nu", "i", "u", "e", "a")

    fun variants(query: String): List<String> {
        val q = PhoneText.fold(query)
        if (q.isEmpty()) return emptyList()
        val words = q.split(' ')
        val last = words.last()
        val stripped = SUFFIXES.firstOrNull { last.endsWith(it) && last.length - it.length >= 3 }
            ?.let { (words.dropLast(1) + last.dropLast(it.length)).joinToString(" ") }
        return listOfNotNull(q, stripped).distinct()
    }

    fun resolve(contacts: List<PhoneContact>, query: String): VoiceCallResolution {
        val spoken = query.trim()
        if (PhoneText.looksLikeNumber(spoken, minDigits = 7)) {
            return VoiceCallResolution.Single(CallOption(null, PhoneNumber(PhoneText.digits(spoken).let { d ->
                if (spoken.trim().startsWith("+")) "+$d" else d
            })))
        }
        val forms = variants(spoken)
        if (forms.isEmpty()) return VoiceCallResolution.NotFound(spoken)
        // Her ad biçimi (ekli/eksiz) için en iyi puan; yalnız en yüksek puanlı kişiler aday olur.
        val scored = contacts.filter { it.numbers.isNotEmpty() }.map { c ->
            c to forms.maxOf { v -> ContactSearch.score(c, v) }
        }.filter { it.second >= ContactSearch.CONTAINS }
        if (scored.isEmpty()) return VoiceCallResolution.NotFound(spoken)
        val top = scored.maxOf { it.second }
        val best = scored.filter { it.second == top }.map { it.first }
        val options = best.flatMap { c -> c.numbers.map { CallOption(c.name, it) } }
        return if (options.size == 1) VoiceCallResolution.Single(options.first())
        else VoiceCallResolution.Choose(spoken, options.take(MAX_OPTIONS))
    }
}

// ------------------------------------------------------------------ arama kaydı biçimleri

object CallLogFormat {
    /** "45 sn", "3 dk 05 sn", "1 sa 02 dk"; 0 → "—" (cevapsız/bağlanmadı). */
    fun duration(sec: Long): String = when {
        sec <= 0 -> "—"
        sec < 60 -> "$sec sn"
        sec < 3600 -> "${sec / 60} dk ${"%02d".format(sec % 60)} sn"
        else -> "${sec / 3600} sa ${"%02d".format((sec % 3600) / 60)} dk"
    }

    /** Görüşme sayacı "01:23" / "1:02:03". */
    fun clock(sec: Long): String {
        val s = sec.coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
    }

    private val MONTHS = listOf("Oca", "Şub", "Mar", "Nis", "May", "Haz", "Tem", "Ağu", "Eyl", "Eki", "Kas", "Ara")

    /** "14:05" (bugün), "Dün 09:12", "12 Ara 18:40"; başka yıl "12 Ara 2025". */
    fun time(dateMs: Long, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(zone).apply { timeInMillis = dateMs }
        val n = Calendar.getInstance(zone).apply { timeInMillis = nowMs }
        val hm = "%02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        val sameYear = c.get(Calendar.YEAR) == n.get(Calendar.YEAR)
        val dayDiff = run {
            val a = Calendar.getInstance(zone).apply { timeInMillis = dateMs; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
            val b = Calendar.getInstance(zone).apply { timeInMillis = nowMs; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
            Math.round((b.timeInMillis - a.timeInMillis) / 86_400_000.0).toInt()
        }
        return when {
            dayDiff == 0 -> hm
            dayDiff == 1 -> "Dün $hm"
            sameYear -> "${c.get(Calendar.DAY_OF_MONTH)} ${MONTHS[c.get(Calendar.MONTH)]} $hm"
            else -> "${c.get(Calendar.DAY_OF_MONTH)} ${MONTHS[c.get(Calendar.MONTH)]} ${c.get(Calendar.YEAR)}"
        }
    }

    /** Kayıttaki ad, yoksa rehberden numara eşlemesi, o da yoksa biçimli numara ("Bilinmeyen numara" boşsa). */
    fun displayName(entry: CallEntry, byNumberKey: Map<String, PhoneContact>): String {
        entry.name?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        byNumberKey[PhoneText.numberKey(entry.number)]?.let { return it.name }
        return entry.number.trim().takeIf { it.isNotEmpty() }?.let(PhoneText::formatNumber) ?: "Bilinmeyen numara"
    }

    /**
     * Sık arananlar (yıldızlı kişi yoksa Favoriler yerine): son kayıtlarda en çok geçen numaralar (cevapsızlar hariç),
     * eşitlikte en yeni önce. Ad rehberden/kayıttan.
     */
    fun frequent(calls: List<CallEntry>, byNumberKey: Map<String, PhoneContact>, limit: Int = 8): List<CallOption> {
        data class Agg(var count: Int, var last: Long, val entry: CallEntry)
        val agg = LinkedHashMap<String, Agg>()
        calls.filter { it.type != CallType.MISSED && PhoneText.numberKey(it.number).length >= 3 }.forEach { e ->
            val k = PhoneText.numberKey(e.number)
            val a = agg.getOrPut(k) { Agg(0, 0L, e) }
            a.count++
            if (e.dateMs > a.last) a.last = e.dateMs
        }
        return agg.values.sortedWith(compareByDescending<Agg> { it.count }.thenByDescending { it.last })
            .take(limit)
            .map { a ->
                val c = byNumberKey[PhoneText.numberKey(a.entry.number)]
                val name = c?.name ?: a.entry.name?.trim()?.takeIf { it.isNotEmpty() }
                val label = c?.numbers?.firstOrNull { PhoneText.numberKey(it.number) == PhoneText.numberKey(a.entry.number) }?.label.orEmpty()
                CallOption(name, PhoneNumber(a.entry.number, label))
            }
    }

    /** Numara anahtarı → kişi (aynı numara iki kişide ise ilki). */
    fun indexByNumber(contacts: List<PhoneContact>): Map<String, PhoneContact> {
        val out = HashMap<String, PhoneContact>()
        contacts.forEach { c -> c.numbers.forEach { n -> PhoneText.numberKey(n.number).takeIf { it.length >= 3 }?.let { out.putIfAbsent(it, c) } } }
        return out
    }
}

// ------------------------------------------------------------------ BYD telefon uygulaması / sağlayıcı sezgileri

object PhoneAppPicker {
    /** Bilinen adaylar (öncelik sırası; DiLink'te doğrulanmamış). */
    val KNOWN_PACKAGES = listOf("com.byd.bluetooth", "com.byd.btphone", "com.byd.phone", "com.byd.bt", "com.android.dialer")
    private val LABEL_HINTS = listOf("telefon", "phone", "bluetooth", " bt ", "dialer", "arama", "rehber", "contacts")

    /**
     * Yüklü başlatılabilir uygulamalar (paket, etiket) içinden aracın telefon uygulaması: önce bilinen paketler,
     * sonra etiketi telefon/bluetooth olan com.byd.* paketi, sonra etiketi telefon olan herhangi biri. [self] hariç.
     */
    fun pick(apps: List<Pair<String, String>>, self: String = ""): String? {
        val list = apps.filter { it.first != self }
        KNOWN_PACKAGES.forEach { k -> list.firstOrNull { it.first == k }?.let { return it.first } }
        fun hinted(label: String): Boolean {
            val l = " " + PhoneText.fold(label) + " "
            return LABEL_HINTS.any { l.contains(it) }
        }
        list.firstOrNull { it.first.startsWith("com.byd") && hinted(it.second) }?.let { return it.first }
        list.firstOrNull { (a, label) -> a.contains("dialer") || PhoneText.fold(label).let { l -> l == "telefon" || l == "phone" } }
            ?.let { return it.first }
        return null
    }
}

/** BYD'ye özgü bir rehber içerik sağlayıcısı (content://) adayı mı — yalnız okuma denemesi için. */
object BydPhonebookProvider {
    private val HINTS = listOf("contact", "phonebook", "pbap", "bluetooth", "btphone", "calllog", "phone")

    fun isCandidate(authority: String, packageName: String): Boolean {
        val a = authority.lowercase(Locale.ROOT)
        val p = packageName.lowercase(Locale.ROOT)
        val byd = p.startsWith("com.byd") || a.contains("byd")
        return byd && HINTS.any { a.contains(it) }
    }

    /** Denenecek yollar (sırayla). */
    val PATHS = listOf("contacts", "phonebook", "contact", "")

    private val NAME_COLUMNS = listOf("display_name", "displayname", "name", "contact_name", "contactname", "username", "person")
    private val NUMBER_COLUMNS = listOf("number", "phone_number", "phonenumber", "phone", "tel", "telephone", "mobile", "data1")

    /** İmleç sütunlarından (ad, numara) sütun sırası; bulunamazsa null. */
    fun pickColumns(columns: List<String>): Pair<Int, Int>? {
        val lower = columns.map { it.lowercase(Locale.ROOT) }
        val name = NAME_COLUMNS.firstNotNullOfOrNull { c -> lower.indexOf(c).takeIf { it >= 0 } } ?: return null
        val number = NUMBER_COLUMNS.firstNotNullOfOrNull { c -> lower.indexOf(c).takeIf { it >= 0 && it != name } } ?: return null
        return name to number
    }

    /** Satırları (ad, numara) kişilere toplar: aynı ad tek kişi, numaralar anahtarına göre tekil. */
    fun toContacts(rows: List<Pair<String?, String?>>): List<PhoneContact> {
        val byName = LinkedHashMap<String, MutableList<PhoneNumber>>()
        rows.forEach { (n, num) ->
            val number = num?.trim().orEmpty()
            if (PhoneText.digits(number).length < 3) return@forEach
            val name = n?.trim().takeUnless { it.isNullOrEmpty() } ?: PhoneText.formatNumber(number)
            val list = byName.getOrPut(name) { mutableListOf() }
            if (list.none { PhoneText.numberKey(it.number) == PhoneText.numberKey(number) }) list += PhoneNumber(number)
        }
        var id = -1L
        return byName.map { (name, nums) -> PhoneContact(id--, name, nums) }
    }
}
