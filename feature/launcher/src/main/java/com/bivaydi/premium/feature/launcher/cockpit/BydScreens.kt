package com.bivaydi.premium.feature.launcher.cockpit

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.util.Locale

/** Araç kontrol çubuğunun açtığı BYD ekranları. */
enum class BydScreen(val title: String) {
    SEAT("Koltuk"),
    DEFROST("Buğu çözme"),
    FAN("Fan"),
    VEHICLE("Araç ayarları"),
}

/**
 * BYD'nin kendi koltuk / buğu / fan / araç ayarı ekranlarını bulur ve yalnız AÇAR. Araca HİÇBİR komut göndermez
 * (CLAUDE.md): ayarı kullanıcı BYD'nin ekranında yapar. Yalnız başlatıcıda görünen (LAUNCHER) `com.byd*` etkinlikleri
 * aday olur — kullanıcının zaten açabildiği ekranlar; dışa açık iç etkinlikler (açılışta eylem yapabilecek) denenmez.
 *
 * Sıra: ekranın kendi etkinliği (ad/sınıf anahtar sözcüğü) → koltuk/buğu/fan için BYD klima ekranı
 * ([CockpitLaunchers.climateIntent]; bu ayarlar DiLink'te genellikle orada) → araç ayarları uygulaması → bulunamadı.
 * Paket adları DiLink sürümüne göre değişir; doğrulanmamış adaylardır.
 */
object BydScreens {
    data class Candidate(val packageName: String, val className: String, val label: String)

    /** Ekran başına anahtar sözcükler (TR / EN / ZH). Latin sözcükler tam kelime eşleşir ("fan" ≠ "infant"). */
    private val KEYWORDS: Map<BydScreen, List<String>> = mapOf(
        BydScreen.SEAT to listOf("seat", "seats", "koltuk", "koltuklar", "座椅"),
        BydScreen.DEFROST to listOf("defrost", "defroster", "demist", "defog", "buğu", "除霜", "除雾"),
        BydScreen.FAN to listOf("fan", "blower", "vantilatör", "风量", "风扇"),
        BydScreen.VEHICLE to listOf(
            "vehicle", "araç", "car settings", "vehicle settings", "araç ayarları", "carsettings", "vehiclesettings",
            "carsetting", "vehiclesetting", "车辆", "车辆设置", "车控",
        ),
    )

    private fun isCjk(s: String) = s.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }

    /** "VehicleSettingsActivity" → [vehicle, settings, activity]; "BYDSeatActivity" → [byd, seat, activity]. */
    fun classTokens(className: String): List<String> {
        val simple = className.substringAfterLast('.').substringAfterLast('$')
        return simple.split(Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])|[^A-Za-z0-9]+"))
            .filter { it.isNotBlank() }.map { it.lowercase(Locale.ROOT) }
    }

    private fun labelWords(label: String): List<String> =
        label.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }

    /** Aday bu ekrana benziyor mu (saf; birim testli). Yalnız com.byd* paketleri. */
    fun matches(screen: BydScreen, c: Candidate): Boolean = labelMatches(screen, c) || classMatches(screen, c)

    private fun labelMatches(screen: BydScreen, c: Candidate): Boolean {
        if (!c.packageName.startsWith("com.byd")) return false
        val lower = c.label.lowercase(Locale.ROOT).trim()
        val words = labelWords(c.label)
        val joined = words.joinToString(" ")
        return KEYWORDS.getValue(screen).any { k ->
            when {
                isCjk(k) -> lower.contains(k)
                k.contains(' ') -> joined.contains(k)
                else -> k in words
            }
        }
    }

    private fun classMatches(screen: BydScreen, c: Candidate): Boolean {
        if (!c.packageName.startsWith("com.byd")) return false
        val tokens = classTokens(c.className)
        val compact = tokens.joinToString("")
        return KEYWORDS.getValue(screen).any { k ->
            when {
                isCjk(k) || k.contains(' ') -> false
                k.length >= 10 -> compact.contains(k) // birleşik: carsettings, vehiclesettings
                else -> k in tokens
            }
        }
    }

    /** En iyi aday: önce etiketi eşleşen, sonra sınıf adı eşleşen (saf). */
    fun best(screen: BydScreen, candidates: List<Candidate>): Candidate? =
        candidates.firstOrNull { labelMatches(screen, it) } ?: candidates.firstOrNull { classMatches(screen, it) }

    @Volatile private var cache: List<Candidate>? = null

    /** Başlatıcıda görünen com.byd* etkinlikleri (bir kez okunur; manifestteki LAUNCHER sorgusuyla görünür). */
    fun candidates(context: Context): List<Candidate> {
        cache?.let { return it }
        val pm = context.packageManager
        val list = runCatching {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL)
                .mapNotNull { ri ->
                    val ai = ri.activityInfo ?: return@mapNotNull null
                    if (!ai.packageName.startsWith("com.byd")) return@mapNotNull null
                    Candidate(ai.packageName, ai.name, runCatching { ri.loadLabel(pm).toString() }.getOrDefault(""))
                }
        }.getOrDefault(emptyList())
        cache = list
        return list
    }

    /** Arka planda önceden okur (ilk dokunuşta gecikme olmasın). */
    fun prewarm(context: Context) { runCatching { candidates(context) } }

    private fun Candidate.intent(): Intent =
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(packageName, className)

    /** Ekranın intent'i ya da (yedek zinciriyle) null. */
    fun intentFor(context: Context, screen: BydScreen, climatePackage: String): Intent? {
        val all = candidates(context)
        best(screen, all)?.let { return it.intent() }
        if (screen != BydScreen.VEHICLE) {
            CockpitLaunchers.climateIntent(context, climatePackage)?.let { return it }
        }
        return best(BydScreen.VEHICLE, all)?.intent()
    }

    /** Aç; bulunamazsa / açılamazsa kısa bildirim. Araca komut yok. */
    fun open(context: Context, screen: BydScreen, climatePackage: String): Boolean {
        val ok = intentFor(context, screen, climatePackage)?.let { CockpitLaunchers.start(context, it) } ?: false
        if (!ok) CockpitLaunchers.toast(context, "${screen.title} ekranı bulunamadı")
        return ok
    }
}
