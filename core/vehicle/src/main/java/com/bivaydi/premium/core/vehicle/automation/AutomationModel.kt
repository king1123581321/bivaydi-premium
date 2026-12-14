package com.bivaydi.premium.core.vehicle.automation

import com.bivaydi.premium.core.vehicle.control.ComfortCommand
import com.bivaydi.premium.core.vehicle.control.ComfortText
import com.bivaydi.premium.core.vehicle.model.Gear

/**
 * Otomasyon akışları: "Ne zaman (tetik, herhangi biri) · Hangi koşulda (hepsi) · Ne yapsın (eylemler)".
 *
 * GÜVENLİK: eylemler uygulama içidir; TEK istisna [Action.Comfort] (CLAUDE.md 2026-12-14): yalnız konfor komutları,
 * yalnız Ayarlar'daki "Araç konfor kontrolleri" ana anahtarı açıkken ve [com.bivaydi.premium.core.vehicle.control.ComfortControlPolicy]
 * koşullarıyla. Sürüş dinamiği (sürüş modu, rejen, direksiyon/fren/gaz/vites, ADAS, CAN, aracı çalıştırma…) bu modelde
 * YOKTUR ve şemaya eklenemez; [AutomationCodec] böyle bir JSON'u reddeder. Tetik/koşullar yalnız DOĞRULANMIŞ veriyle çalışır: demo (isDemo) kaynağın pil/vites gibi
 * değerleri motora hiç girmez ([AutomationSignals]).
 */
data class AutomationFlow(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    /** Yeniden çalışma aralığı: aynı akış bu süre dolmadan tekrar çalışmaz (1 sn – 1 gün). */
    val cooldownSec: Int = DEFAULT_COOLDOWN_SEC,
    val triggers: List<Trigger> = emptyList(),
    val conditions: List<Condition> = emptyList(),
    val actions: List<Action> = emptyList(),
    /** Kısayol: alt çubukta / widget'ta düğme olarak gösterilsin mi. */
    val shortcut: Shortcut? = null,
) {
    companion object {
        const val MAX_TRIGGERS = 6
        const val MAX_CONDITIONS = 8
        const val MAX_ACTIONS = 10
        const val MIN_COOLDOWN_SEC = 1
        const val MAX_COOLDOWN_SEC = 86_400
        const val DEFAULT_COOLDOWN_SEC = 60
        const val MAX_NAME = 40
    }

    val hasButton: Boolean get() = triggers.any { it is Trigger.Button }
}

data class Shortcut(val dock: Boolean = false, val widget: Boolean = false, val icon: String = "bolt")

enum class Direction(val id: String, val label: String) {
    UP("up", "yukarı geçince"), DOWN("down", "aşağı inince");
    companion object { fun of(s: String?) = entries.firstOrNull { it.id == s } }
}

enum class StartupSource(val id: String, val label: String) {
    APP("app", "Uygulama açılınca"), VEHICLE("vehicle", "Araç açılınca"), ANY("any", "Uygulama ya da araç açılınca");
    companion object { fun of(s: String?) = entries.firstOrNull { it.id == s } }
}

enum class MediaKey(val id: String, val label: String) {
    PLAY_PAUSE("play_pause", "Oynat/Duraklat"), NEXT("next", "Sonraki"), PREVIOUS("previous", "Önceki");
    companion object { fun of(s: String?) = entries.firstOrNull { it.id == s } }
}

enum class Press(val id: String, val label: String) {
    SHORT("short", "kısa basış"), LONG("long", "uzun basış");
    companion object { fun of(s: String?) = entries.firstOrNull { it.id == s } }
}

/**
 * Okunabilen sinyaller (eşik tetiği / aralık koşulu). Hepsi salt okunur; doğrulanmamış kaynakta değer yoktur.
 * [hysteresis]: eşik geçişinden sonra yeniden kurulmak için gereken geri dönüş payı (gürültüde tekrar tetiklemesin).
 */
enum class Signal(val id: String, val label: String, val unit: String, val min: Double, val max: Double, val hysteresis: Double) {
    SPEED_KMH("speed_kmh", "Hız", "km/s", 0.0, 250.0, 3.0),
    GRADE_PCT("grade_pct", "Eğim (GPS, yaklaşık)", "%", -30.0, 30.0, 1.0),
    DECEL_MS2("decel_ms2", "Fren yavaşlaması", "m/s²", 0.0, 15.0, 1.0),
    SOC_PCT("soc_pct", "Pil", "%", 0.0, 100.0, 1.0),
    RANGE_KM("range_km", "Menzil", "km", 0.0, 1000.0, 2.0),
    POWER_KW("power_kw", "Güç", "kW", -300.0, 300.0, 2.0),
    PACK_TEMP_C("pack_temp_c", "Batarya sıcaklığı", "°C", -40.0, 80.0, 0.5),
    SOH_PCT("soh_pct", "Batarya sağlığı", "%", 0.0, 100.0, 0.5),
    OUTSIDE_TEMP_C("outside_temp_c", "Dış sıcaklık (hava durumu)", "°C", -40.0, 60.0, 0.5),
    STEERING_DEG("steering_deg", "Direksiyon açısı (mutlak)", "°", 0.0, 720.0, 5.0),
    /** Şu anki yağış (Open-Meteo, 15 dk tahmin / anlık); çevrimdışı ya da 2 saatten eski veride yok. */
    PRECIP_MMH("precip_mmh", "Yağış (hava durumu)", "mm/sa", 0.0, 100.0, 0.1),
    /** Kesintisiz sürüş süresi: ≥10 dk durunca sıfırlanır (GPS hızından, [DriveTimer]). */
    DRIVE_MIN("drive_min", "Kesintisiz sürüş süresi", "dk", 0.0, 1440.0, 1.0),
    /** Güneşin ufka göre yüksekliği (konum + saatten hesaplanır); −0,8° altı = gün batımı. */
    SUN_ELEV_DEG("sun_elev_deg", "Güneş yüksekliği", "°", -90.0, 90.0, 1.0);
    companion object { fun of(s: String?) = entries.firstOrNull { it.id == s } }
}

/** Kayıtlı yer: Ev / İş (Ayarlar'daki kayıtlı yerler) ya da elle koordinat. */
data class PlaceSpec(
    val ref: String,               // "home" | "work" | "custom"
    val name: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val radiusM: Int = 150,
) {
    companion object {
        const val HOME = "home"
        const val WORK = "work"
        const val CUSTOM = "custom"
        const val MIN_RADIUS = 50
        const val MAX_RADIUS = 5_000
    }
    val label: String get() = when (ref) { HOME -> "Ev"; WORK -> "İş"; else -> name?.takeIf { it.isNotBlank() } ?: "Kayıtlı yer" }
}

sealed interface Trigger {
    /** Ekran kısayolu / widget / alt çubuk düğmesi. */
    data object Button : Trigger
    data class Startup(val source: StartupSource = StartupSource.ANY) : Trigger
    /** Pil %[percent]'e ulaşınca (yalnız doğrulanmış SoC). */
    data class Battery(val percent: Int, val direction: Direction = Direction.UP) : Trigger
    /** Belirli saat; [days] ISO gün (1=Pzt … 7=Paz), boş = her gün. */
    data class Time(val minuteOfDay: Int, val days: Set<Int> = emptySet()) : Trigger
    data class Geofence(val place: PlaceSpec, val enter: Boolean = true) : Trigger
    /** Vites [to]'ya alınınca (yalnız doğrulanmış vites). */
    data class GearChange(val to: Gear = Gear.P) : Trigger
    /**
     * Eşik geçilince. [holdSec] > 0 ise değer eşiğin öbür yanında bu kadar KESİNTİSİZ kalınca (ör. 120 km/s üstünde
     * 30 sn); histerezis payı içindeki küçük dalgalanma süreyi sıfırlamaz.
     */
    data class Threshold(val signal: Signal, val value: Double, val direction: Direction = Direction.UP, val holdSec: Int = 0) : Trigger
    /** Direksiyon medya tuşu: yalnız uygulama odaktayken KeyEvent geliyorsa. */
    data class MediaKeyPress(val key: MediaKey, val press: Press = Press.SHORT) : Trigger
    /**
     * Bluetooth cihazı (telefon) araca bağlanınca / ayrılınca. [device]: cihaz adı ya da MAC; boş = herhangi biri.
     * Yalnız OKUMA (sistem yayını); araca bir şey yazılmaz. Android 12'de "Yakındaki cihazlar" izni gerekir.
     */
    data class Bluetooth(val connected: Boolean = true, val device: String? = null) : Trigger
    /** Wi-Fi ağına bağlanınca / ayrılınca. [ssid] boş = herhangi bir ağ (SSID okumak konum izni ister). */
    data class Wifi(val connected: Boolean = true, val ssid: String? = null) : Trigger
}

sealed interface Condition {
    /** Sinyal aralığı (pil, dış sıcaklık, hız…); değer yoksa koşul SAĞLANMAZ. */
    data class Range(val signal: Signal, val min: Double? = null, val max: Double? = null) : Condition
    /** Saat aralığı; [fromMin] > [toMin] ise gece yarısını aşar (22:00–06:00). [days] ISO gün; boş = her gün. */
    data class TimeRange(val fromMin: Int, val toMin: Int, val days: Set<Int> = emptySet()) : Condition
    data class Location(val place: PlaceSpec, val inside: Boolean = true) : Condition
    data class GearIn(val gears: Set<Gear>) : Condition
}

enum class Tone(val id: String, val label: String) {
    CHIME("chime", "Zil"), BEEP("beep", "Bip"), ALERT("alert", "Uyarı"), SUCCESS("success", "Tamam");
    companion object { fun of(s: String?) = entries.firstOrNull { it.id == s } }
}

enum class MediaCommand(val id: String, val label: String) {
    PLAY("play", "Oynat"), PAUSE("pause", "Duraklat"), TOGGLE("toggle", "Oynat/Duraklat"),
    NEXT("next", "Sonraki"), PREVIOUS("previous", "Önceki"), MUTE("mute", "Sessize al"), UNMUTE("unmute", "Sesi aç");
    companion object { fun of(s: String?) = entries.firstOrNull { it.id == s } }
}

enum class MusicApp(val id: String, val label: String) {
    SPOTIFY("spotify", "Spotify"), YT_MUSIC("ytmusic", "YouTube Music");
    companion object { fun of(s: String?) = entries.firstOrNull { it.id == s } }
}

enum class DashcamCommand(val id: String, val label: String) {
    START("start", "Kaydı başlat"), STOP("stop", "Kaydı durdur"), MARK("mark", "Anı işaretle (koru)");
    companion object { fun of(s: String?) = entries.firstOrNull { it.id == s } }
}

enum class HomeStyle(val id: String, val label: String) {
    STUDIO("studio", "Stüdyo"), SPLIT("split", "Bölünmüş"), GRID("grid", "Izgara"), COCKPIT("cockpit", "Kokpit");
    companion object { fun of(s: String?) = entries.firstOrNull { it.id == s } }
}

enum class HomeMode(val id: String, val label: String) {
    PARK("park", "Park"), DRIVE("drive", "Sürüş"), CHARGE("charge", "Şarj"), ALL("all", "Hepsi");
    companion object { fun of(s: String?) = entries.firstOrNull { it.id == s } }
}

/** Uygulama teması (Ayarlar → Görünüm); ekran parlaklığına dokunulmaz. */
enum class ThemeChoice(val id: String, val label: String, val appearance: Int) {
    AUTO("auto", "Otomatik (saate göre)", 0), NIGHT("night", "Gece", 1), DAY("day", "Gündüz", 2);
    companion object { fun of(s: String?) = entries.firstOrNull { it.id == s } }
}

/** Uygulama içi eylemler + tek araç eylemi [Comfort] (konfor). Sürüş dinamiği eylemi EKLENMEZ. */
sealed interface Action {
    /** Ekran aç: sekme/alt sayfa kimliği (home, navigation, media, iptv, telemetry…). */
    data class OpenScreen(val route: String) : Action
    data class HomeLayout(val style: HomeStyle, val mode: HomeMode = HomeMode.ALL) : Action
    /** Bölünmüş ekran: iki içerik ya da [off]. */
    data class Split(val first: String? = null, val second: String? = null, val ratio: Float? = null, val off: Boolean = false) : Action
    /** Ekran mesajı ([banner]) ya da sistem bildirimi. Metinde {saat} {pil} {hiz} {sicaklik} {menzil} yer tutucuları. */
    data class Notify(val title: String, val text: String = "", val banner: Boolean = true) : Action
    data class Sound(val tone: Tone? = Tone.CHIME, val file: String? = null) : Action
    data class Media(val command: MediaCommand) : Action
    data class OpenMusic(val app: MusicApp) : Action
    /** Kayıtlı yere rota (uygulama içi navigasyon). */
    data class Navigate(val place: PlaceSpec) : Action
    /** Kullanıcının kendi sunucusuna HTTP isteği (ev otomasyonu). Yerel/loopback adresler yasak ([HttpPolicy]). */
    data class Http(val method: String = "POST", val url: String, val body: String? = null, val timeoutSec: Int = 8) : Action
    data class Dashcam(val command: DashcamCommand) : Action
    data class LaunchApp(val packageName: String) : Action
    data class CarLinkEvent(val event: String, val message: String? = null) : Action
    /** Uygulamanın sesli yönlendirme motoruyla (TTS) kısa cümle okur. Yer tutucular [Notify] ile aynı. */
    data class Speak(val text: String) : Action
    /** Uygulamanın kendi Nöbetçi'sini (ivmeölçer + dashcam izleme) aç/kapat. Araca komut DEĞİL. */
    data class Sentry(val on: Boolean = true) : Action
    /** OpenStreetMap'ten [radiusKm] içindeki en yakın şarj istasyonuna uygulama içi rota. */
    data class NavigateCharger(val radiusKm: Int = 15) : Action
    /** Uygulama temasını değiştir (gece/gündüz/otomatik). */
    data class AppTheme(val theme: ThemeChoice) : Action
    /**
     * Araç KONFOR komutu (klima, koltuk, cam, bagaj, ışık, kilit). Yalnız ana anahtar açıkken içe aktarılır/çalışır;
     * cam/bagaj/kilit için P + duruş, kilit açma için ayrıca ek onay (ComfortControlPolicy).
     */
    data class Comfort(val command: ComfortCommand) : Action
}

/** Kullanıcıya gösterilen kısa metinler (Özet adımı, günlük, liste). */
object AutomationText {
    fun hm(min: Int): String = "%02d:%02d".format(min / 60, min % 60)
    private val DAY = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")
    fun days(d: Set<Int>): String = when {
        d.isEmpty() || d.size == 7 -> "her gün"
        d == setOf(1, 2, 3, 4, 5) -> "hafta içi"
        d == setOf(6, 7) -> "hafta sonu"
        else -> d.sorted().joinToString(", ") { DAY.getOrElse(it - 1) { "?" } }
    }
    fun num(v: Double): String = if (v == Math.rint(v)) v.toLong().toString() else "%.1f".format(v)

    fun trigger(t: Trigger): String = when (t) {
        Trigger.Button -> "Kısayol düğmesine basınca"
        is Trigger.Startup -> t.source.label
        is Trigger.Battery -> "Pil %${t.percent} ${if (t.direction == Direction.UP) "olunca (şarjda)" else "altına inince"}"
        is Trigger.Time -> "Saat ${hm(t.minuteOfDay)} · ${days(t.days)}"
        is Trigger.Geofence -> "${t.place.label} ${if (t.enter) "konumuna girince" else "konumundan çıkınca"} (${t.place.radiusM} m)"
        is Trigger.GearChange -> "Vites ${t.to.name}'ye alınınca"
        is Trigger.Threshold -> "${t.signal.label} ${num(t.value)} ${t.signal.unit} ${t.direction.label}" +
            (if (t.holdSec > 0) " · ${t.holdSec} sn boyunca" else "")
        is Trigger.MediaKeyPress -> "Direksiyon ${t.key.label} tuşu · ${t.press.label}"
        is Trigger.Bluetooth -> "${t.device?.takeIf { it.isNotBlank() } ?: "Bluetooth cihazı"} ${if (t.connected) "bağlanınca" else "ayrılınca"}"
        is Trigger.Wifi -> "${t.ssid?.takeIf { it.isNotBlank() }?.let { "\"$it\" Wi-Fi ağına" } ?: "Bir Wi-Fi ağına"} ${if (t.connected) "bağlanınca" else "bağlantı kopunca"}"
    }

    fun condition(c: Condition): String = when (c) {
        is Condition.Range -> {
            val u = c.signal.unit
            when {
                c.min != null && c.max != null -> "${c.signal.label} ${num(c.min)}–${num(c.max)} $u"
                c.min != null -> "${c.signal.label} ≥ ${num(c.min)} $u"
                c.max != null -> "${c.signal.label} ≤ ${num(c.max)} $u"
                else -> c.signal.label
            }
        }
        is Condition.TimeRange -> "Saat ${hm(c.fromMin)}–${hm(c.toMin)} arası" + (if (c.days.isNotEmpty()) " · ${days(c.days)}" else "")
        is Condition.Location -> "${c.place.label} ${if (c.inside) "içinde" else "dışında"}"
        is Condition.GearIn -> "Vites: ${c.gears.joinToString("/") { it.name }}"
    }

    fun action(a: Action): String = when (a) {
        is Action.OpenScreen -> "Ekranı aç: ${a.route}"
        is Action.HomeLayout -> "Ana ekran düzeni: ${a.style.label} (${a.mode.label})"
        is Action.Split -> if (a.off) "Bölünmüş ekranı kapat" else "Bölünmüş ekran: ${a.first} + ${a.second}"
        is Action.Notify -> "${if (a.banner) "Ekran mesajı" else "Bildirim"}: ${a.title}"
        is Action.Sound -> "Ses çal: ${a.file?.substringAfterLast('/') ?: a.tone?.label ?: "—"}"
        is Action.Media -> "Medya: ${a.command.label}"
        is Action.OpenMusic -> "${a.app.label} aç"
        is Action.Navigate -> "Rota: ${a.place.label}"
        is Action.Http -> "HTTP ${a.method} ${HttpPolicy.hostOf(a.url) ?: a.url}"
        is Action.Dashcam -> "Dashcam: ${a.command.label}"
        is Action.LaunchApp -> "Uygulama başlat: ${a.packageName}"
        is Action.CarLinkEvent -> "CarLink olayı: ${a.event}"
        is Action.Speak -> "Sesli oku: ${a.text.take(40)}"
        is Action.Sentry -> if (a.on) "Nöbetçiyi aç" else "Nöbetçiyi kapat"
        is Action.NavigateCharger -> "En yakın şarj istasyonuna rota (${a.radiusKm} km içinde)"
        is Action.AppTheme -> "Uygulama teması: ${a.theme.label}"
        is Action.Comfort -> "Araç: ${ComfortText.label(a.command)}"
    }
}
