package com.bivaydi.premium.core.vehicle.automation

/**
 * "Yapay zekâyla yaz" istem kiti: kullanıcı bunu kopyalayıp istediği sohbet yapay zekâsına yapıştırır,
 * isteğini altına yazar; dönen JSON uygulamaya yapıştırılınca [AutomationCodec.decode] ile doğrulanır.
 * Kit yalnız metindir; uygulama hiçbir yapay zekâ servisine kendiliğinden bağlanmaz.
 */
object AutomationPromptKit {
    fun build(userRequest: String = "", comfortEnabled: Boolean = false): String = buildString {
        appendLine("Bir araç ana ekran uygulaması (bivaydi) için otomasyon JSON'u yaz. YALNIZ JSON döndür, açıklama yazma.")
        appendLine()
        appendLine("ŞEMA (sürüm ${AutomationCodec.VERSION}):")
        appendLine("""{"schema":"${AutomationCodec.SCHEMA}","version":${AutomationCodec.VERSION},"flows":[FLOW, ...]}""")
        appendLine("""FLOW = {"name":"en çok 40 karakter","enabled":true,"cooldownSec":60,"triggers":[...],"conditions":[...],"actions":[...],"shortcut":{"dock":false,"widget":false}}""")
        appendLine("- triggers: 1–${AutomationFlow.MAX_TRIGGERS} tane, HERHANGİ BİRİ olunca çalışır. conditions: HEPSİ sağlanmalı (boş olabilir). actions: 1–${AutomationFlow.MAX_ACTIONS}, sırayla.")
        appendLine("- cooldownSec: aynı akışın yeniden çalışma aralığı, 1–86400 sn.")
        appendLine()
        appendLine("TETİKLER (type):")
        appendLine("""- {"type":"button"}  ekran kısayolu / widget / alt çubuk düğmesi""")
        appendLine("""- {"type":"startup","source":"app|vehicle|any"}  uygulama ya da araç açılınca""")
        appendLine("""- {"type":"battery","percent":80,"direction":"up|down"}  pil yüzdesine ulaşınca""")
        appendLine("""- {"type":"time","at":"08:00","days":[1,2,3,4,5]}  1=Pzt … 7=Paz, boş dizi = her gün""")
        appendLine("""- {"type":"geofence","place":PLACE,"event":"enter|exit"}""")
        appendLine("""- {"type":"gear","to":"P|R|N|D"}  vites o konuma alınınca""")
        appendLine("""- {"type":"threshold","signal":SIGNAL,"value":120,"direction":"up|down","holdSec":0}  eşik geçilince (holdSec>0: o kadar sn kesintisiz kalınca)""")
        appendLine("""- {"type":"media_key","key":"play_pause|next|previous","press":"short|long"}  direksiyon medya tuşu""")
        appendLine("""- {"type":"bluetooth","event":"connected|disconnected","device":"iPhone"}  telefon araca bağlanınca/ayrılınca (device boş = herhangi)""")
        appendLine("""- {"type":"wifi","event":"connected|disconnected","ssid":"EvAgi"}  Wi-Fi ağına bağlanınca/kopunca (ssid boş = herhangi)""")
        appendLine("SIGNAL: " + Signal.entries.joinToString(", ") { "${it.id} (${it.label}, ${it.unit})" })
        appendLine("""PLACE: "home" | "work" | {"ref":"custom","name":"Ofis","lat":41.0,"lon":28.9,"radiusM":150}  (radiusM 50–5000)""")
        appendLine()
        appendLine("KOŞULLAR (type):")
        appendLine("""- {"type":"range","signal":SIGNAL,"min":20,"max":80}  (min ya da max yeter)""")
        appendLine("""- {"type":"time_range","from":"07:00","to":"09:00","days":[1,2,3,4,5]}  (days isteğe bağlı)""")
        appendLine("""- {"type":"location","place":PLACE,"inside":true}""")
        appendLine("""- {"type":"gear","in":["P","N"]}""")
        appendLine()
        appendLine("EYLEMLER (type) — YALNIZ BUNLAR:")
        appendLine("""- {"type":"open_screen","route":"home|navigation|ar|media|iptv|telemetry|sentry|cluster|carplay|vehicle|weather"}""")
        appendLine("""- {"type":"home_layout","style":"studio|split|grid|cockpit","mode":"park|drive|charge|all"}""")
        appendLine("""- {"type":"split","first":"navigation","second":"media","ratio":0.6}  ya da {"type":"split","off":true}""")
        appendLine("""- {"type":"notify","title":"...","text":"...","style":"banner|notification"}  metinde {saat} {pil} {hiz} {sicaklik} {menzil} kullanılabilir""")
        appendLine("""- {"type":"sound","tone":"chime|beep|alert|success"}  ya da {"type":"sound","file":"/sdcard/Music/x.mp3"}""")
        appendLine("""- {"type":"media","command":"play|pause|toggle|next|previous|mute|unmute"}""")
        appendLine("""- {"type":"open_music","app":"spotify|ytmusic"}""")
        appendLine("""- {"type":"navigate","place":PLACE}""")
        appendLine("""- {"type":"http","method":"GET|POST","url":"https://...","body":"...","timeoutSec":8}  kullanıcının kendi sunucusu; localhost/127.0.0.1 YASAK""")
        appendLine("""- {"type":"dashcam","command":"start|stop|mark"}""")
        appendLine("""- {"type":"launch_app","package":"com.ornek.uygulama"}""")
        appendLine("""- {"type":"carlink_event","event":"kucuk_harf_ad","message":"..."}""")
        appendLine("""- {"type":"speak","text":"..."}  uygulamanın sesiyle okur""")
        appendLine("""- {"type":"sentry","on":true}  uygulamanın Nöbetçi/dashcam izlemesi (araca komut değil)""")
        appendLine("""- {"type":"navigate_charger","radiusKm":15}  en yakın şarj istasyonuna rota""")
        appendLine("""- {"type":"app_theme","theme":"night|day|auto"}  uygulama teması""")
        if (comfortEnabled) {
            appendLine("""- {"type":"comfort","command":KOMUT,...}  araç KONFOR komutu (kullanıcı Ayarlar'da açtı). KOMUT yalnız şunlar:""")
            appendLine("""  climate_power {"on":true} · climate_temp {"celsius":22} · climate_temp_step {"up":true} · ac {"on":true} · fan {"level":3} · fan_step {"up":true}""")
            appendLine("""  defrost {"target":"front|rear","on":true} · seat_heat / seat_vent {"seat":"driver|passenger","level":0-3}""")
            appendLine("""  window {"which":"driver|passenger|rear_left|rear_right|all","open":true} · sunroof / sunshade / trunk {"open":true}""")
            appendLine("""  interior_light {"on":true} · ambient_light {"color":"#RRGGBB","brightness":0-100} · door_lock {"lock":true}""")
            appendLine("  Cam/sunroof/bagaj/kilit yalnız P'de ve araç dururken çalışır; kilit açma (lock:false) ayrıca kullanıcı onayı ister.")
            appendLine()
            appendLine("YASAK (uygulama REDDEDER): sürüş modu, rejenerasyon, korna, dış ışıklar, direksiyon/fren/gaz/vites komutu, ADAS,")
            appendLine("şarj kapağı/şarj başlatma, CAN, aracı çalıştırma. Konfor komutları YALNIZ \"comfort\" türüyle yazılır.")
        } else {
            appendLine()
            appendLine("YASAK (araca yazma komutu, uygulama bunları REDDEDER): klima/ısıtma/buz çözme, koltuk, cam, bagaj, sunroof, kilit/kapı,")
            appendLine("sürüş modu, rejenerasyon, ışıklar, korna, direksiyon/fren/gaz/vites komutu, ADAS, şarj kapağı/şarj başlatma, CAN, aracı çalıştırma.")
        }
        appendLine("Bunlardan biri istenirse o eylemi YAZMA; yerine notify ile hatırlatma koy.")
        appendLine()
        appendLine("ÖRNEK:")
        appendLine(AutomationCodec.encodeDocument(listOf(AutomationTemplates.all.first().build("ornek1")), pretty = false))
        appendLine()
        append("İSTEĞİM: ")
        append(userRequest.ifBlank { "<buraya ne istediğini yaz>" })
    }

    /** Reddedilen JSON için yapay zekâya gönderilecek düzeltme metni. */
    fun fixRequest(result: AutomationCodec.DecodeResult): String = buildString {
        appendLine("bivaydi bu otomasyon JSON'unu reddetti. Aşağıdaki sorunları düzelt ve YALNIZ düzeltilmiş JSON'u döndür:")
        result.errors.forEach { appendLine("- $it") }
        if (result.forbidden) appendLine("Not: araca yazma eylemleri hiçbir koşulda kabul edilmez; onları tamamen çıkar.")
    }
}
