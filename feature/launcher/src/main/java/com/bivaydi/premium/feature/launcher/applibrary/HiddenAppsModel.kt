package com.bivaydi.premium.feature.launcher.applibrary

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

/*
 * Gizli uygulamalar + AirPlay kutucuğu — saf mantık (birim testli).
 * Gizleme YALNIZ bu başlatıcıdaki görünürlüğü değiştirir: sistem uygulama listesine dokunulmaz, uygulama devre dışı
 * bırakılmaz ya da kaldırılmaz.
 */

object HiddenApps {
    /** Görünür liste: gizli paketler çıkarılır (sıra korunur). */
    fun visible(apps: List<AppEntry>, hidden: Set<String>): List<AppEntry> =
        if (hidden.isEmpty()) apps else apps.filterNot { it.packageName in hidden }

    /** Gizli klasörün içeriği: kurulu ve gizlenmiş olanlar (silinmiş paketler listelenmez). */
    fun hiddenEntries(all: List<AppEntry>, hidden: Set<String>): List<AppEntry> =
        all.filter { it.packageName in hidden }

    /**
     * Web kutucukları: gerçek uygulaması gizlenmiş bir kutucuk (ör. YouTube) web yedeğine dönüşüp yeniden belirmesin.
     * [tiles] = görünür listeden üretilmiş kutucuklar.
     */
    fun visibleTiles(tiles: List<AppEntry>, hidden: Set<String>): List<AppEntry> = tiles.filterNot { t ->
        val web = WebApps.ALL.firstOrNull { it.target == t.webTarget } ?: return@filterNot false
        web.packages.any { it in hidden }
    }
}

/**
 * Gizli klasör PIN'i: 4–6 hane, yerelde rastgele 16 baytlık tuz + yinelemeli SHA-256 olarak saklanır ("v1$tuz$özet",
 * onaltılık). Düz PIN hiçbir yerde tutulmaz. Not: 4–6 haneli PIN kaba kuvvete dayanıklı değildir; amaç meraklı göze
 * karşı gizlemektir (cihaz şifrelemesi yerine geçmez).
 */
object PinHash {
    private const val ITERATIONS = 20_000
    private const val PREFIX = "v1"

    fun isValid(pin: String): Boolean = pin.length in 4..6 && pin.all { it in '0'..'9' }

    fun newSalt(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }

    fun hash(pin: String, salt: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        var h = md.digest(salt + pin.toByteArray(Charsets.UTF_8))
        repeat(ITERATIONS - 1) { md.reset(); h = md.digest(h + salt) }
        return h
    }

    /** Kayıt dizgesi; PIN geçersizse null. */
    fun record(pin: String, salt: ByteArray = newSalt()): String? =
        if (!isValid(pin)) null else "$PREFIX$${hex(salt)}$${hex(hash(pin, salt))}"

    fun verify(pin: String, record: String?): Boolean {
        if (record.isNullOrBlank() || !isValid(pin)) return false
        val parts = record.split('$')
        if (parts.size != 3 || parts[0] != PREFIX) return false
        val salt = unhex(parts[1]) ?: return false
        val expected = unhex(parts[2]) ?: return false
        return MessageDigest.isEqual(expected, hash(pin, salt))
    }

    private fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

    private fun unhex(s: String): ByteArray? {
        if (s.length % 2 != 0) return null
        return runCatching { ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }.getOrNull()
    }
}

/**
 * Uygulama Arşivi'ndeki "AirPlay" kutucuğu: cihazda kurulu bir AirPlay ALICI uygulaması varsa onu açar. AirPlay
 * protokolünü bu uygulama uygulamaz. Paket adları doğrulanmamış adaylardır; ayrıca etiket ipuçlarıyla aranır.
 */
object AirPlayReceivers {
    const val TARGET = "web:airplay"
    const val LABEL = "AirPlay"

    /** Bilinen alıcı paketleri (öncelik sırası; doğrulanmamış adaylar). */
    val KNOWN_PACKAGES = listOf(
        "com.ionitech.airscreen",
        "com.waxrain.airplaydmr",
        "com.waxrain.airplaydmr3",
        "com.softmedia.receiver.lite",
        "com.softmedia.receiver",
        "com.xindawn",
    )

    private val LABEL_HINTS = listOf("airplay", "airscreen", "airreceiver", "air receiver")

    fun matches(packageName: String, label: String): Boolean {
        if (packageName in KNOWN_PACKAGES) return true
        val l = label.lowercase(Locale.ROOT)
        return LABEL_HINTS.any { l.contains(it) }
    }

    /** Kurulu alıcı: önce bilinen paketler (sırayla), sonra etiketinde ipucu geçen ilk uygulama. */
    fun find(apps: List<AppEntry>): AppEntry? {
        val real = apps.filterNot { it.isWeb }
        KNOWN_PACKAGES.forEach { pkg -> real.firstOrNull { it.packageName == pkg }?.let { return it } }
        return real.firstOrNull { matches(it.packageName, it.label) }
    }

    /** Kutucuk: kuruluysa sanal "AirPlay" girdisi alıcıyı açar; yoksa bilgi sayfası. Her iki durumda hedef [TARGET]. */
    fun tile(): AppEntry = AppEntry(packageName = TARGET, activityName = "", label = LABEL, webTarget = TARGET)
}
