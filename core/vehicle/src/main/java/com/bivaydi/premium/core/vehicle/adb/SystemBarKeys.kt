package com.bivaydi.premium.core.vehicle.adb

/**
 * "Aracın kontrol çubuğunu gizle → Her yerde (deneysel)" için izin verilen sistem ayarları (saf Kotlin, birim testli).
 *
 * Yalnız GERİ ALINABİLİR ayar değerleri: `settings put/get/delete`. Paket devre dışı bırakma, SystemUI'yi öldürme,
 * overscan / `wm size` YOK (aracın ekranını kurtarılamaz duruma düşürebilir). Araca komut yok.
 *
 *  - [POLICY_KEY] (`global policy_control`): AOSP'de Android 10'a kadar vardı, 11'de kaldırıldı; bazı üretici
 *    ROM'ları hâlâ okur. Değer [POLICY_VALUE] = `immersive.full=apps`: yalnız UYGULAMA pencereleri tam ekran olur
 *    (`*` sistem pencerelerini de kapsardı; ayrıca `*` kabukta glob karakteridir).
 *  - BYD'ye özgü anahtar: yalnız `settings list` çıktısında GÖRÜNÜYORSA, adı açıkça gezinme/sistem çubuğuyla ilgiliyse,
 *    göster/gizle anlamı taşıyorsa ve değeri 0/1 ise ([isCandidate]). Renk, yükseklik, jest/mod anahtarları dışarıda.
 */
object SystemBarKeys {
    const val POLICY_KEY = "policy_control"
    const val POLICY_VALUE = "immersive.full=apps"

    val NAMESPACES = setOf("global", "secure", "system")

    private val BAR_WORDS = listOf("navigation_bar", "navigationbar", "nav_bar", "navbar", "system_bar", "systembar")
    private val TOGGLE_WORDS = listOf("hide", "hidden", "gone", "immersive", "show", "visible", "enable", "disable")
    private val EXCLUDED_WORDS = listOf("color", "colour", "mode", "gesture", "height", "width", "size", "position", "alpha", "anim", "contrast")
    private val KEY_CHARS = Regex("""^[A-Za-z0-9_.-]{3,80}$""")

    /** Anahtar adı gizleme denemesi için uygun mu. */
    fun isCandidateKey(key: String): Boolean {
        if (!KEY_CHARS.matches(key)) return false
        if (key == POLICY_KEY) return false
        val k = key.lowercase()
        return BAR_WORDS.any { k.contains(it) } && TOGGLE_WORDS.any { k.contains(it) } && EXCLUDED_WORDS.none { k.contains(it) }
    }

    /** Değer de uygun mu (yalnız 0/1). */
    fun isCandidate(key: String, value: String?): Boolean = isCandidateKey(key) && (value == "0" || value == "1")

    /** Gizlemek için yazılacak değer: adı "gizle/kapat" diyorsa 1, "göster/aç" diyorsa 0. */
    fun hideValue(key: String): String {
        val k = key.lowercase()
        return when {
            listOf("hide", "hidden", "gone", "immersive", "disable").any { k.contains(it) } -> "1"
            else -> "0"
        }
    }

    /** `settings list <ns>` çıktısından aday satırlar (anahtar → değer). */
    fun parseCandidates(listOutput: String): List<Pair<String, String>> =
        listOutput.lineSequence()
            .map { it.trim() }
            .filter { '=' in it }
            .map { it.substringBefore('=') to it.substringAfter('=') }
            .filter { (k, v) -> isCandidate(k, v) }
            .distinctBy { it.first }
            .toList()

    /** `settings get` çıktısını normalleştir: boş / "null" → null. */
    fun normalizeGet(output: String?): String? = output?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

    // ---- Hazır komut kurucular (yalnız bunlar beyaz listede) ----
    const val GET_POLICY = "settings get global $POLICY_KEY"
    const val PUT_POLICY = "settings put global $POLICY_KEY $POLICY_VALUE"
    const val DELETE_POLICY = "settings delete global $POLICY_KEY"
    fun list(ns: String) = "settings list $ns"
    fun get(ns: String, key: String) = "settings get $ns $key"
    fun put(ns: String, key: String, value: String) = "settings put $ns $key $value"
}
