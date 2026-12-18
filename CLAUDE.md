# bivaydi premium — proje notları (Claude Code için)

BYD **Seal U EV** (beyaz), **DiLink 5.0 / Android 12** için Apple CarPlay Ultra tarzı ana ekran + gösterge + AR navigasyon uygulaması.
Sahibi Türkçe konuşur: yanıtlar Türkçe.

## Değiştirilemez kurallar
- `targetSdk = 31`, `minSdk = 29`, `compileSdk = 34`. targetSdk 34 → DiLink'te "Fail in installation of desktop apps".
- Release APK: `debuggable=false`, **v1 + v2** imza (CI apksigner ile yeniden imzalar), 2048-bit RSA, yalnız `arm64-v8a`, **< 100 MB** (sahibinin onayıyla 2026-12-13; önceden 15 MB).
- Manifestte `HOME` kategorisi yok, `usesCleartextTraffic="true"` var, Android 13/14'e özel izin (`FOREGROUND_SERVICE_*`, `NEARBY_WIFI_DEVICES`, `POST_NOTIFICATIONS`) yok.
- **Sürüş dinamiğine hiçbir yazma komutu yok** (direksiyon, fren, gaz, vites, sürüş modu, rejenerasyon, ADAS/otonom sürüş, ham CAN). Doğrulanmamış OEM verisi (SoC, menzil, güç, TPMS) `isDemo` iken gerçek gibi gösterilmez.
- **Konfor komutları (sahibin kararı 2026-12-14, Yasir: "araca yazma yok" kuralı konfor işlevleri için kaldırıldı):** klima/fan/sıcaklık/buz çözme, koltuk ısıtma-havalandırma, camlar, sunroof/perde, bagaj, iç aydınlatma, ortam ışığı, kapı kilidi yalnız aracın kendi OEM arayüzleri (CarPropertyManager / BYD hizmetleri) üzerinden gönderilebilir. Koşullar: Ayarlar'da ana anahtar "Araç konfor kontrolleri (deneysel)" varsayılan KAPALI ve onaylı; her komut kullanıcı dokunuşu ya da kullanıcının kendi kurduğu otomasyonla tetiklenir; cam/sunroof/perde her zaman (aracın kendi düğmeleri gibi — sahibin kararı 2026-12-18); bagaj yalnız araç dururken (hız 0; vites P ya da D); kilit AÇMA otomasyonu ek onay ve P + kontak kapalı/duruş koşulu ister; desteklenmeyen/okunamayan özellik gizlenir; her komut günlüğe yazılır.
- Video yalnızca P'de. **Sahibin isteğiyle (2026-12-06, Yasir):** Ayarlar'da "Tüm sürüş kilitlerini kaldır" anahtarı var (varsayılan KAPALI, onaylı, açıkken turuncu rozet; `SafetyOverride`). Açıkken video-P, 360° P/R ve "yalnız dururken" kontrolleri kalkar. CarLink'in hareket hâlinde uzaktan ekran değiştirme reddi bundan etkilenmez.
- **Kullanıcı onaylı tek istisna (2026-12-05, Yasir):** "Aracın HUD'una gönder (deneysel)" — varsayılan KAPALI; açılırsa yalnız
  HUD ok/mesafe/sokak adı paketleri (`BydHudPackets`) `com.byd.clusterdebug` alıcısına gider (alıcı bunları CAN'a yazar).
  Başka hiçbir özellik kimliği, başka hiçbir alıcı eklenemez; gösterge projeksiyon modu komutları (autoservice) eklenmez.
- CarPlay görüntüsünü DiPlay alır (Apple MFi); bu uygulama onunla birlikte çalışır, iPhone USB olayını üstlenmez.
- **Telefon uygulaması (sahibin isteği 2026-12-15):** `app/.../link/` + `server/link/` (sahibin Oracle sunucusu) + `companion/`.
  Varsayılan KAPALI, sunucu adresi varsayılan boş. Sunucudan yalnız sinyal ve kısa olay metni geçer; görüntü/ses/durum P2P
  (WebRTC). Telefon komutları kapalı beyaz liste (`PhoneCommandParser`); sürüş dinamiği komutu yok. Uzaktan konfor yalnız
  klima (`ComfortOrigin.REMOTE`, `ComfortControlPolicy.REMOTE_ALLOWED`; ana anahtar kapalıysa uzaktan da yok). İki yönlü ses
  yalnız doğrulanmış P + duruşta (`AudioGate`; SafetyOverride etkilemez). Uzak oturumda araç ekranında görünür rozet
  (`PhoneLinkIndicator`). Gizli değerler (JWT/TURN/VAPID) yalnız sunucuda üretilir/saklanır. Ayrıntı: `docs/companion-security.md`.
- 3D araç görünümü kullanıcı isteğiyle kaldırıldı (2026-12-05): Filament ve model indirme yok. Geri eklenmeden önce sahibine sorulmalı.

## Modüller
`core:ui` (Apple dili: `AppleDesign.kt`, `CupertinoKit.kt`, Inter fontları), `core:vehicle` (GPS, kamera, sensör, ayarlar, HUD),
`feature:launcher` (ana ekran düzenleri, 4 gösterge tasarımı, `BydClusterWindow` aracın göstergesi), `feature:navigation` (Leaflet/CARTO harita, OSRM, AR, TTS),
`feature:media` (Şimdi Çalınıyor), `feature:telemetry`, `feature:sentry`, `app` (kök, dock, CarPlay/Araç merkezleri; `link/` telefon bağlantısı).
Gradle dışı: `server/link` (Node 20, bağımlılıksız sinyal sunucusu + Caddy + coturn), `companion/web` (iPhone/Android PWA),
`companion/android` (AYRI bağımsız Gradle derlemesi `com.bivaydi.companion`, targetSdk 34 — telefon uygulaması; DiLink kuralları ona uygulanmaz).

## Komutlar (Oracle sunucusunda)
```bash
gradle testDebugUnitTest              # birim testleri
gradle assembleRelease                # imzalı release (v1'i CI'daki apksigner adımı ekler)
gradle assembleRelease -PextraAbi=x86_64   # emülatörde denemek için
bash tools/screens.sh app/build/outputs/apk/release/app-release.apk screens   # emülatör açıkken ekran görüntüleri
emulator -avd dilink -no-window -gpu swiftshader_indirect &                    # KVM varsa
gradle -p companion/android testDebugUnitTest assembleRelease                  # telefon APK'sı (ayrı derleme)
(cd server/link && node --test test/*.test.js)                                 # sinyal sunucusu testleri
```
Bağlantı sunucusu dağıtımı: Actions → "Bağlantı sunucusunu dağıt" (yalnız elle, yalnız BUILD_RUNNER) → `server/link/deploy.sh`.
Leaflet CI'da `assets/leaflet/` içine gömülür; yerelde yoksa harita CDN'e düşer.

## İş akışı
- Dal: `claude/bivaydi-ultra`. `main`'e dokunma.
- Push → GitHub Actions (`BUILD_RUNNER` değişkeni varsa bu sunucuda koşar) → `apk-builds` dalına `bivaydi-premium-release.apk`
  (+ `bivaydi-companion.apk`; telefon APK'sı adımı `continue-on-error`, araç APK'sını bozmaz).
- Commit mesajında `[screens]` → emülatörde ekran görüntüleri → `screens` dalı.
