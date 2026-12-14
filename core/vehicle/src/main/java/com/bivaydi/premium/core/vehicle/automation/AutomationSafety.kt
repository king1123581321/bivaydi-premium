package com.bivaydi.premium.core.vehicle.automation

import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

/**
 * Otomasyonların güvenlik sınırları (CLAUDE.md: sürüş dinamiğine yazma yok; konfor yalnız ana anahtarla).
 *  - Yalnız beyaz listedeki uygulama içi eylem türleri kabul edilir.
 *  - Araç konfor komutları YALNIZ tek tür altında ([COMFORT_ACTION] = "comfort", kapalı komut listesi) ve YALNIZ
 *    "Araç konfor kontrolleri" ana anahtarı açıkken kabul edilir ([comfortProblem]).
 *  - Araca yazma çağrıştıran diğer tür adları (klima, cam, kilit, sürüş modu, CAN…) AÇIKÇA reddedilir; sürüş
 *    dinamiği konfor komutu adı olarak da reddedilir ([com.bivaydi.premium.core.vehicle.control.DrivingDynamicsFilter]).
 *  - HTTP eylemi aracın kendi yerel servislerine (OverDrive 127.0.0.1:8080, ADB) ulaşamaz: loopback / link-local /
 *    "her yer" adresleri yasak; yönlendirme izlenmez; çözümlenen adres de bağlanmadan önce yeniden denetlenir.
 *  - Uygulama başlatma, HUD/CAN köprüsü ya da autoservice paketlerini açamaz.
 */
object AutomationSafety {
    /** Şemadaki tek geçerli eylem türleri. */
    val ALLOWED_ACTIONS: List<String> = listOf(
        "open_screen", "home_layout", "split", "notify", "sound", "media", "open_music", "navigate",
        "http", "dashcam", "launch_app", "carlink_event", "speak", "sentry", "navigate_charger", "app_theme",
    )

    /**
     * Araca yazma anlamına gelen eylem adlarının parçaları. Tür adı (küçük harf, `-`/boşluk → `_`) bunlardan
     * birini içerirse ya da bir parçası buna eşitse reddedilir.
     */
    val FORBIDDEN_WORDS: List<String> = listOf(
        "climate", "klima", "hvac", "aircon", "air_con", "heater", "isitma", "defrost", "defog", "seat", "koltuk",
        "window", "cam_", "trunk", "bagaj", "tailgate", "frunk", "sunroof", "roof", "tavan", "lock", "kilit", "door", "kapi",
        "mirror", "ayna", "drive_mode", "driving_mode", "surus_modu", "regen", "rejen", "brake_feel", "power_mode",
        "light", "lamp", "isik", "far_", "ambient", "can_", "canbus", "can_bus", "can_write", "vehicle_start", "start_vehicle",
        "start_car", "engine", "ignition", "kontak", "horn", "korna", "steer", "direksiyon", "brake", "fren", "throttle",
        "gaz_", "gear", "vites", "adas", "cruise", "charge_port", "sarj_kapak", "charging", "avas", "pedestrian",
        "autoservice", "clusterdebug", "hud_packet", "car_property", "vhal", "set_property",
    )

    /** Tam eşleşmede de yasak (kısa adlar başka sözcüklerin içinde geçebildiği için ayrı tutulur). */
    private val FORBIDDEN_EXACT = setOf("ac", "cam", "can", "far", "gaz", "lights", "unlock", "kilit_ac", "start", "stop_car")

    fun normalizeType(t: String): String = t.trim().lowercase()
        .replace('ı', 'i').replace('ş', 's').replace('ğ', 'g').replace('ü', 'u').replace('ö', 'o').replace('ç', 'c')
        .replace(Regex("[\\s\\-.]+"), "_")

    /** Konfor komutlarının tek eylem türü (ana anahtara bağlı; [ALLOWED_ACTIONS]'ta DEĞİL). */
    const val COMFORT_ACTION = "comfort"

    /** Konfor eylemi bu koşulda kabul edilmez mi? Sorun yoksa null. */
    fun comfortProblem(comfortEnabled: Boolean): String? =
        if (comfortEnabled) null
        else "Araç konfor eylemi: Ayarlar'da \"Araç konfor kontrolleri (deneysel)\" kapalı. Reddedildi."

    /**
     * Araca yazma çağrıştıran tür mü? (beyaz listedeki türler asla yasak sayılmaz). [comfortEnabled] açıkken yalnız
     * "comfort" türü serbest kalır; içindeki komut ayrıca kapalı listeden ve sürüş dinamiği süzgecinden geçer.
     */
    fun isForbiddenActionType(type: String, comfortEnabled: Boolean = false): Boolean {
        val n = normalizeType(type)
        if (n in ALLOWED_ACTIONS) return false
        if (n == COMFORT_ACTION) return !comfortEnabled
        if (n in FORBIDDEN_EXACT) return true
        val padded = n + "_"
        if (n.split('_').any { it in FORBIDDEN_EXACT }) return true
        return FORBIDDEN_WORDS.any { w -> if (w.endsWith("_")) padded.contains(w) || n.startsWith(w) else n.contains(w) }
    }

    private val ROUTE = Regex("^[a-z0-9_:\\-]{1,40}$")
    fun isValidRoute(r: String) = ROUTE.matches(r)

    private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
    /** Açılamayacak paketler: HUD/CAN köprüsü, araç servisleri, bu uygulamanın kendisi. */
    fun packageProblem(pkg: String, ownPackage: String = "com.bivaydi.premium"): String? = when {
        !PACKAGE.matches(pkg) || pkg.length > 120 -> "Geçersiz paket adı"
        pkg == ownPackage -> "bivaydi kendini başlatamaz"
        pkg.lowercase().let { it.contains("clusterdebug") || it.contains("autoservice") || it.contains("vehicleservice") || it.contains(".can") } ->
            "Araç servis/köprü paketleri açılamaz"
        else -> null
    }
}

object HttpPolicy {
    const val MAX_BODY = 4_096
    const val MIN_TIMEOUT = 1
    const val MAX_TIMEOUT = 30
    val METHODS = listOf("GET", "POST")

    fun hostOf(url: String): String? = runCatching { URI(url.trim()).host }.getOrNull()

    /** URL denetimi; sorun yoksa null. Çözümleme yapılmaz (saf). */
    fun urlProblem(url: String): String? {
        val u = runCatching { URI(url.trim()) }.getOrNull() ?: return "Geçersiz adres"
        val scheme = u.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return "Yalnız http/https"
        if (u.userInfo != null) return "Adreste kullanıcı adı/parola olamaz (gövde/sorgu kullanın)"
        val host = u.host?.lowercase()?.trim('[', ']') ?: return "Ana makine adı yok"
        if (host.isBlank()) return "Ana makine adı yok"
        if (isLocalHostName(host)) return "Aracın kendi yerel servislerine (127.0.0.1, localhost) istek yasak"
        return null
    }

    /** Ad/IP metni yerel mi (loopback, her yer, link-local, ondalık/onaltılık IP hileleri). */
    fun isLocalHostName(h: String): Boolean {
        val host = h.lowercase().trimEnd('.')
        if (host == "localhost" || host.endsWith(".localhost") || host == "ip6-localhost" || host == "ip6-loopback") return true
        if (host.all { it.isDigit() }) return true                      // 2130706433 = 127.0.0.1
        if (host.startsWith("0x")) return true                          // 0x7f000001
        val parts = host.split('.')
        if (parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.all { it.isDigit() } }) {
            val a = parts.map { it.toIntOrNull() ?: 999 }
            if (a.any { it > 255 }) return true
            if (parts.any { it.length > 1 && it.startsWith("0") }) return true  // sekizlik yazım (0177.0.0.1)
            if (a[0] == 127 || a[0] == 0) return true
            if (a[0] == 169 && a[1] == 254) return true
            return false
        }
        if (host.contains(':')) {
            if (host == "::1" || host == "::" || host.replace("0", "").replace(":", "") == "1" || host.matches(Regex("^[0:]+$"))) return true
            if (host.startsWith("fe8") || host.startsWith("fe9") || host.startsWith("fea") || host.startsWith("feb")) return true
            if (host.startsWith("::ffff:")) return isLocalHostName(host.removePrefix("::ffff:"))
        }
        return false
    }

    /** Bağlanmadan önce çözümlenen adresin denetimi (DNS ile 127.0.0.1'e çıkan adlara karşı). */
    fun addressAllowed(a: InetAddress): Boolean {
        if (a.isLoopbackAddress || a.isAnyLocalAddress || a.isLinkLocalAddress || a.isMulticastAddress) return false
        if (a is Inet6Address) {
            val b = a.address
            // IPv4 eşlemeli ::ffff:a.b.c.d
            if (b.size == 16 && (0 until 10).all { b[it].toInt() == 0 } && b[10].toInt() == -1 && b[11].toInt() == -1) {
                val v4 = InetAddress.getByAddress(b.copyOfRange(12, 16))
                return addressAllowed(v4)
            }
        }
        return true
    }
}
