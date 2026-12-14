# bivaydi premium — proje notları (Claude Code için)

BYD **Seal U EV** (beyaz), **DiLink 5.0 / Android 12** için Apple CarPlay Ultra tarzı ana ekran + gösterge + AR navigasyon uygulaması.
Sahibi Türkçe konuşur: yanıtlar Türkçe.

## Değiştirilemez kurallar
- `targetSdk = 31`, `minSdk = 29`, `compileSdk = 34`. targetSdk 34 → DiLink'te "Fail in installation of desktop apps".
- Release APK: `debuggable=false`, **v1 + v2** imza (CI apksigner ile yeniden imzalar), 2048-bit RSA, yalnız `arm64-v8a`, **< 100 MB** (sahibinin onayıyla 2026-12-13; önceden 15 MB).
- Manifestte `HOME` kategorisi yok, `usesCleartextTraffic="true"` var, Android 13/14'e özel izin (`FOREGROUND_SERVICE_*`, `NEARBY_WIFI_DEVICES`, `POST_NOTIFICATIONS`) yok.
- **Sürüş dinamiğine hiçbir yazma komutu yok** (direksiyon, fren, gaz, vites, sürüş modu, rejenerasyon, ADAS/otonom sürüş, ham CAN). Doğrulanmamış OEM verisi (SoC, menzil, güç, TPMS) `isDemo` iken gerçek gibi gösterilmez.
- **Konfor komutları (sahibin kararı 2026-12-14, Yasir: "araca yazma yok" kuralı konfor işlevleri için kaldırıldı):** klima/fan/sıcaklık/buz çözme, koltuk ısıtma-havalandırma, camlar, sunroof/perde, bagaj, iç aydınlatma, ortam ışığı, kapı kilidi yalnız aracın kendi OEM arayüzleri (CarPropertyManager / BYD hizmetleri) üzerinden gönderilebilir. Koşullar: Ayarlar'da ana anahtar "Araç konfor kontrolleri (deneysel)" varsayılan KAPALI ve onaylı; her komut kullanıcı dokunuşu ya da kullanıcının kendi kurduğu otomasyonla tetiklenir; cam/sunroof/bagaj yalnız araç dururken (hız 0; vites P ya da D — sahibin kararı 2026-12-14); kilit AÇMA otomasyonu ek onay ve P + kontak kapalı/duruş koşulu ister; desteklenmeyen/okunamayan özellik gizlenir; her komut günlüğe yazılır.
- Video yalnızca P'de. **Sahibin isteğiyle (2026-12-06, Yasir):** Ayarlar'da "Tüm sürüş kilitlerini kaldır" anahtarı var (varsayılan KAPALI, onaylı, açıkken turuncu rozet; `SafetyOverride`). Açıkken video-P, 360° P/R ve "yalnız dururken" kontrolleri kalkar. CarLink'in hareket hâlinde uzaktan ekran değiştirme reddi bundan etkilenmez.
- **Kullanıcı onaylı tek istisna (2026-12-05, Yasir):** "Aracın HUD'una gönder (deneysel)" — varsayılan KAPALI; açılırsa yalnız
  HUD ok/mesafe/sokak adı paketleri (`BydHudPackets`) `com.byd.clusterdebug` alıcısına gider (alıcı bunları CAN'a yazar).
  Başka hiçbir özellik kimliği, başka hiçbir alıcı eklenemez; gösterge projeksiyon modu komutları (autoservice) eklenmez.
- CarPlay görüntüsünü DiPlay alır (Apple MFi); bu uygulama onunla birlikte çalışır, iPhone USB olayını üstlenmez.
- 3D araç görünümü kullanıcı isteğiyle kaldırıldı (2026-12-05): Filament ve model indirme yok. Geri eklenmeden önce sahibine sorulmalı.

## Modüller
`core:ui` (Apple dili: `AppleDesign.kt`, `CupertinoKit.kt`, Inter fontları), `core:vehicle` (GPS, kamera, sensör, ayarlar, HUD),
`feature:launcher` (ana ekran düzenleri, 4 gösterge tasarımı, `BydClusterWindow` aracın göstergesi), `feature:navigation` (Leaflet/CARTO harita, OSRM, AR, TTS),
`feature:media` (Şimdi Çalınıyor), `feature:telemetry`, `feature:sentry`, `app` (kök, dock, CarPlay/Araç merkezleri).

## Komutlar (Oracle sunucusunda)
```bash
gradle testDebugUnitTest              # birim testleri
gradle assembleRelease                # imzalı release (v1'i CI'daki apksigner adımı ekler)
gradle assembleRelease -PextraAbi=x86_64   # emülatörde denemek için
bash tools/screens.sh app/build/outputs/apk/release/app-release.apk screens   # emülatör açıkken ekran görüntüleri
emulator -avd dilink -no-window -gpu swiftshader_indirect &                    # KVM varsa
```
Leaflet CI'da `assets/leaflet/` içine gömülür; yerelde yoksa harita CDN'e düşer.

## İş akışı
- Dal: `claude/bivaydi-ultra`. `main`'e dokunma.
- Push → GitHub Actions (`BUILD_RUNNER` değişkeni varsa bu sunucuda koşar) → `apk-builds` dalına `bivaydi-premium-release.apk`.
- Commit mesajında `[screens]` → emülatörde ekran görüntüleri → `screens` dalı.
