package com.bivaydi.premium.core.vehicle.automation

import com.bivaydi.premium.core.vehicle.model.Gear

/** Hazır şablonlar. Eklenince düzenleyicide açılır; kullanıcı kaydedene kadar çalışmaz. */
object AutomationTemplates {
    data class Template(val key: String, val title: String, val subtitle: String, val build: (id: String) -> AutomationFlow)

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
    )
}
