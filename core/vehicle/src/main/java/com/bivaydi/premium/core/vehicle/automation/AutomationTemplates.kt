package com.bivaydi.premium.core.vehicle.automation

import com.bivaydi.premium.core.vehicle.control.ComfortCommand
import com.bivaydi.premium.core.vehicle.model.Gear

/** Hazır şablonlar. Eklenince düzenleyicide açılır; kullanıcı kaydedene kadar çalışmaz. */
object AutomationTemplates {
    data class Template(val key: String, val title: String, val subtitle: String, val build: (id: String) -> AutomationFlow)

    /**
     * Şablonlar ekranındaki not. Konfor komutları (klima, kilit…) yalnız Ayarlar'daki ana anahtar açıkken ve araç
     * destekliyorsa çalışır ([comfort]); sürüş dinamiği komutu hiçbir koşulda yoktur ([AutomationSafety]).
     */
    const val VEHICLE_COMMAND_NOTE = "Klima/kilit gibi araç konfor komutları yalnız Ayarlar → Araç konfor kontrolleri açıkken çalışır; sürüş komutları hiç yoktur."

    private val WEEKDAYS = setOf(1, 2, 3, 4, 5)

    val all: List<Template> = listOf(
        Template("charge80", "Şarj %80 olunca bildir", "Pil %80'e ulaşınca ekran mesajı + zil (P'de)") { id ->
            AutomationFlow(
                id, "Şarj %80 olunca bildir", cooldownSec = 3_600,
                triggers = listOf(Trigger.Battery(80, Direction.UP)),
                conditions = listOf(Condition.GearIn(setOf(Gear.P))),
                actions = listOf(Action.Notify("Şarj %80", "Pil {pil} · menzil {menzil}", banner = true), Action.Sound(Tone.CHIME)),
            )
        },
        Template("home_arrive", "Eve gelince müziği durdur", "Ev konumuna girince müziği duraklat ve mesaj göster") { id ->
            AutomationFlow(
                id, "Eve gelince müziği durdur", cooldownSec = 600,
                triggers = listOf(Trigger.Geofence(PlaceSpec(PlaceSpec.HOME, radiusM = 120), enter = true)),
                actions = listOf(Action.Media(MediaCommand.PAUSE), Action.Notify("Eve hoş geldiniz", "Saat {saat} · dışarısı {sicaklik}")),
            )
        },
        Template("hard_brake", "Sert frende kaydı koru", "≥ 4,5 m/s² yavaşlamada dashcam anını işaretle") { id ->
            AutomationFlow(
                id, "Sert frende kaydı koru", cooldownSec = 20,
                triggers = listOf(Trigger.Threshold(Signal.DECEL_MS2, 4.5, Direction.UP)),
                actions = listOf(Action.Dashcam(DashcamCommand.MARK), Action.Notify("Kayıt korundu", "Sert fren algılandı")),
            )
        },
        Template("morning", "Sabah 8'de hava + rota", "Hafta içi 08:00: hava durumu mesajı ve işe rota") { id ->
            AutomationFlow(
                id, "Sabah hava + rota", cooldownSec = 3_600,
                triggers = listOf(Trigger.Time(8 * 60, setOf(1, 2, 3, 4, 5))),
                actions = listOf(Action.Notify("Günaydın", "Dışarısı {sicaklik} · pil {pil}"), Action.Navigate(PlaceSpec(PlaceSpec.WORK))),
            )
        },
        Template("enter_car", "Araca binince Spotify", "Araç açılınca Spotify'ı başlat") { id ->
            AutomationFlow(
                id, "Araca binince Spotify", cooldownSec = 600,
                triggers = listOf(Trigger.Startup(StartupSource.VEHICLE)),
                actions = listOf(Action.OpenMusic(MusicApp.SPOTIFY)),
            )
        },
        Template("speed120", "120 km/s uyarısı", "Hız 120'yi geçince uyarı sesi + mesaj") { id ->
            AutomationFlow(
                id, "120 km/s uyarısı", cooldownSec = 120,
                triggers = listOf(Trigger.Threshold(Signal.SPEED_KMH, 120.0, Direction.UP)),
                actions = listOf(Action.Sound(Tone.ALERT), Action.Notify("Hız {hiz}", "")),
            )
        },
        Template("park_media", "P'de film ekranı", "Vites P'ye alınınca TV'yi aç") { id ->
            AutomationFlow(
                id, "P'de TV", cooldownSec = 300,
                triggers = listOf(Trigger.GearChange(Gear.P)),
                actions = listOf(Action.OpenScreen("iptv")),
            )
        },
        Template("garage", "Eve yaklaşınca garaj (HTTP)", "Ev'e 300 m kala kendi ev otomasyonu adresine POST") { id ->
            AutomationFlow(
                id, "Garaj kapısı (HTTP)", enabled = false, cooldownSec = 900,
                triggers = listOf(Trigger.Geofence(PlaceSpec(PlaceSpec.HOME, radiusM = 300), enter = true)),
                actions = listOf(Action.Http("POST", "https://ev-sunucum.example/api/webhook/garaj", "{\"event\":\"arriving_home\"}", 8)),
            )
        },
        Template("mark_key", "Uzun bas: anı kaydet", "Direksiyonda 'Sonraki'ye uzun basınca dashcam işaretle") { id ->
            AutomationFlow(
                id, "Uzun bas: anı kaydet", cooldownSec = 5,
                triggers = listOf(Trigger.MediaKeyPress(MediaKey.NEXT, Press.LONG)),
                actions = listOf(Action.Dashcam(DashcamCommand.MARK), Action.Sound(Tone.SUCCESS)),
            )
        },
        Template("shortcut_split", "Kısayol: Harita + Medya", "Alt çubukta tek dokunuşla bölünmüş ekran") { id ->
            AutomationFlow(
                id, "Harita + Medya", cooldownSec = 1,
                triggers = listOf(Trigger.Button),
                actions = listOf(Action.Split("navigation", "media", 0.6f)),
                shortcut = Shortcut(dock = true, widget = true, icon = "split"),
            )
        },
        // ---------------------------------------------------------------- telefon / ağ / hava / sürüş (2026-12)
        Template(
            "bt_welcome", "Telefonum bağlanınca karşılama",
            "Telefon araca Bluetooth ile bağlanınca 'Hoş geldin' mesajı ve son çalan müziği sürdür",
        ) { id ->
            AutomationFlow(
                id, "Telefon bağlanınca karşılama", cooldownSec = 600,
                triggers = listOf(Trigger.Bluetooth(connected = true)),
                actions = listOf(
                    Action.Notify("Hoş geldin", "Saat {saat} · dışarısı {sicaklik} · pil {pil}"),
                    Action.Media(MediaCommand.PLAY),
                ),
            )
        },
        Template(
            "bt_leave_sentry", "Araçtan inince Nöbetçi",
            "Telefon ayrılınca (araç dururken) uygulamanın Nöbetçi/dashcam izlemesini aç ve bildirim gönder",
        ) { id ->
            AutomationFlow(
                id, "Araçtan inince Nöbetçi", cooldownSec = 300,
                triggers = listOf(Trigger.Bluetooth(connected = false)),
                // Sürüşte Bluetooth kopması Nöbetçi'yi açmasın: araç duruyor olmalı.
                conditions = listOf(Condition.Range(Signal.SPEED_KMH, max = 3.0)),
                actions = listOf(
                    Action.Sentry(on = true),
                    Action.Notify("Nöbetçi açıldı", "Telefon ayrıldı · dashcam izliyor", banner = false),
                ),
            )
        },
        Template(
            "home_wifi_sync", "Ev Wi-Fi'sinde kayıt hatırlatıcı",
            "Evdeyken Wi-Fi'ye bağlanınca dashcam/Nöbetçi kayıtlarını aktarmayı hatırlat (ağ adını düzenleyicide yazın)",
        ) { id ->
            AutomationFlow(
                id, "Ev Wi-Fi: kayıtları aktar", cooldownSec = 6 * 3_600,
                triggers = listOf(Trigger.Wifi(connected = true)),
                conditions = listOf(Condition.Location(PlaceSpec(PlaceSpec.HOME, radiusM = 300), inside = true)),
                actions = listOf(
                    Action.Notify("Kayıtları aktarın", "Ev ağındasınız: dashcam ve Nöbetçi kayıtlarını telefona/NAS'a alabilirsiniz", banner = false),
                ),
            )
        },
        Template(
            "rain_start", "Yağmur başlayınca uyarı",
            "Yağış başlayınca (hava durumu) uyarı sesi + mesaj ve Hava ekranını aç",
        ) { id ->
            AutomationFlow(
                id, "Yağmur başladı", cooldownSec = 2 * 3_600,
                triggers = listOf(Trigger.Threshold(Signal.PRECIP_MMH, 0.3, Direction.UP)),
                actions = listOf(
                    Action.Sound(Tone.CHIME),
                    Action.Notify("Yağmur başladı", "Takip mesafesini artırın · dışarısı {sicaklik}"),
                    Action.OpenScreen("weather"),
                ),
            )
        },
        Template(
            "speed120_hold", "120 üstünde 30 sn: sesli uyarı",
            "Hız 30 sn boyunca 120 km/s'nin üstünde kalırsa uyarı tonu ve sesli hatırlatma",
        ) { id ->
            AutomationFlow(
                id, "120 üstü 30 sn", cooldownSec = 300,
                triggers = listOf(Trigger.Threshold(Signal.SPEED_KMH, 120.0, Direction.UP, holdSec = 30)),
                actions = listOf(
                    Action.Sound(Tone.ALERT),
                    Action.Speak("Yarım dakikadır saatte yüz yirmi kilometrenin üstündesiniz."),
                    Action.Notify("Hız {hiz}", "30 sn'dir 120 km/s üstü"),
                ),
            )
        },
        Template(
            "low_battery_charger", "Pil %20 altında şarj rotası",
            "Pil %20'nin altına inince en yakın şarj istasyonuna rota (OpenStreetMap, 15 km içinde)",
        ) { id ->
            AutomationFlow(
                id, "Pil düşük: şarj rotası", cooldownSec = 3_600,
                triggers = listOf(Trigger.Battery(20, Direction.DOWN)),
                actions = listOf(
                    Action.Notify("Pil {pil}", "En yakın şarj istasyonuna rota aranıyor · menzil {menzil}"),
                    Action.NavigateCharger(radiusKm = 15),
                ),
            )
        },
        Template(
            "morning_commute", "Sabah işe rota (hafta içi 07–09)",
            "Hafta içi 07:00–09:00 arası araç açılınca ya da telefon bağlanınca işe rota ve varış süresi",
        ) { id ->
            AutomationFlow(
                id, "Sabah işe rota", cooldownSec = 3 * 3_600,
                triggers = listOf(Trigger.Startup(StartupSource.VEHICLE), Trigger.Bluetooth(connected = true)),
                conditions = listOf(Condition.TimeRange(7 * 60, 9 * 60, WEEKDAYS)),
                actions = listOf(
                    Action.Navigate(PlaceSpec(PlaceSpec.WORK)),
                    Action.Notify("Günaydın", "İşe rota hazır · dışarısı {sicaklik}"),
                ),
            )
        },
        Template(
            "home_5min", "Akşam eve 5 dk kala mesaj",
            "17–22 arası eve ~3 km kala 'Eve 5 dk' mesajı. İsteğe bağlı: düzenleyicide HTTP adımı ekleyip ev otomasyonunuza gönderin",
        ) { id ->
            AutomationFlow(
                id, "Eve 5 dk", cooldownSec = 3_600,
                triggers = listOf(Trigger.Geofence(PlaceSpec(PlaceSpec.HOME, radiusM = 3_000), enter = true)),
                conditions = listOf(Condition.TimeRange(17 * 60, 22 * 60)),
                actions = listOf(Action.Notify("Eve 5 dk", "Saat {saat} · dışarısı {sicaklik}")),
            )
        },
        Template(
            "long_drive_break", "2 saat sürüşte mola önerisi",
            "2 saat kesintisiz sürüşte sesli mola önerisi (10 dk durunca sayaç sıfırlanır)",
        ) { id ->
            AutomationFlow(
                id, "Mola önerisi", cooldownSec = 3_600,
                triggers = listOf(Trigger.Threshold(Signal.DRIVE_MIN, 120.0, Direction.UP)),
                actions = listOf(
                    Action.Speak("İki saattir kesintisiz sürüyorsunuz. Kısa bir mola iyi gelebilir."),
                    Action.Notify("Mola zamanı", "2 saattir kesintisiz sürüş"),
                ),
            )
        },
        Template(
            "sunset_night_theme", "Gün batınca gece teması",
            "Gün batımında uygulama temasını gece temasına al (ekran parlaklığı değişmez)",
        ) { id ->
            AutomationFlow(
                id, "Gece teması", cooldownSec = 6 * 3_600,
                triggers = listOf(Trigger.Threshold(Signal.SUN_ELEV_DEG, -0.8, Direction.DOWN)),
                actions = listOf(Action.AppTheme(ThemeChoice.NIGHT)),
            )
        },
    )

    /**
     * Konfor şablonları: yalnız "Araç konfor kontrolleri (deneysel)" açıkken gösterilir. Koşullar yürütmede de
     * ComfortControlPolicy ile yeniden denetlenir (P + duruş, kilit açma ek onayı).
     */
    val comfort: List<Template> = listOf(
        Template("comfort_climate22", "Araca binince klimayı 22 °C aç", "Araç açılınca klimayı aç ve sürücü sıcaklığını 22 °C yap (araç destekliyorsa)") { id ->
            AutomationFlow(
                id, "Klima 22 °C", cooldownSec = 1_800,
                triggers = listOf(Trigger.Startup(StartupSource.VEHICLE)),
                actions = listOf(Action.Comfort(ComfortCommand.ClimatePower(true)), Action.Comfort(ComfortCommand.SetTemperature(22f))),
            )
        },
        Template(
            "comfort_lock_on_leave", "Telefon ayrılınca kilitle",
            "Telefonun Bluetooth bağlantısı kopunca kapıları kilitle. Yalnız P'de ve araç dururken çalışır",
        ) { id ->
            AutomationFlow(
                id, "Ayrılınca kilitle", cooldownSec = 120,
                triggers = listOf(Trigger.Bluetooth(connected = false)),
                conditions = listOf(Condition.GearIn(setOf(Gear.P)), Condition.Range(Signal.SPEED_KMH, max = 1.0)),
                actions = listOf(Action.Comfort(ComfortCommand.DoorLock(true))),
            )
        },
        Template(
            "comfort_unlock_on_connect", "Telefon bağlanınca kilidi aç (pasif)",
            "PASİF eklenir. Ayarlar'da \"Kilit açma otomasyonu\" ek onayı + P + duruş gerekir. Araç uyurken multimedya " +
                "kapalı olduğundan bivaydi çalışmaz; bu akış çoğu zaman tetiklenmeyebilir, anahtarınızı yanınızda bulundurun",
        ) { id ->
            AutomationFlow(
                id, "Bağlanınca kilidi aç", enabled = false, cooldownSec = 300,
                triggers = listOf(Trigger.Bluetooth(connected = true)),
                conditions = listOf(Condition.GearIn(setOf(Gear.P)), Condition.Range(Signal.SPEED_KMH, max = 1.0)),
                actions = listOf(Action.Comfort(ComfortCommand.DoorLock(false))),
            )
        },
    )
}
