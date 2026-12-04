# bivaydi premium

BYD Seal / DiLink 5.0 (Android 12) ve Android telefonlar için, Google Play Services gerektirmeyen,
abonelik/lisans kilidi olmayan, Apple CarPlay tarzı modüler bilgi-eğlence uygulaması.

- `minSdk 29` · `targetSdk 34` · `compileSdk 34` · Kotlin 1.9.24 · Jetpack Compose · AGP 8.5.2 · Gradle 8.7
- Paket: `com.bivaydi.premium`

## Bilgisayarsız APK derleme (GitHub Actions)

1. Bu klasörü yeni bir GitHub deposuna yükleyin (`.github/workflows/build-apk.yml` dahil).
2. **Actions → Build APK** iş akışı her push'ta çalışır (elle de başlatılabilir: *Run workflow*).
3. İş bitince **Artifacts → `bivaydi-premium-debug-apk`** zip'ini indirin; içinde `app-debug.apk` var.

İş akışı: JDK 17 → Gradle 8.7 → `gradle testDebugUnitTest` → `gradle assembleDebug --no-daemon` → `actions/upload-artifact@v4`.

`keystore/debug.keystore` sabit bir debug anahtarıdır; her derleme aynı imzayla çıkar, araçta güncellemek için
kaldır-kur gerekmez. **Yayın için kendi anahtarınızı üretin.**

Yerelde: `./gradlew assembleDebug` (Android SDK gerekli).

## Araca kurulum (DiLink 5.0)

DiLink'e APK kurulumu bölge/yazılım sürümüne göre değişir; genel yol: geliştirici seçenekleri → USB/kablosuz
hata ayıklama → `adb install -r app-debug.apk`. Ayrıntı için: DeBondor/byd-unlocking-guide ve baolab.au rehberi.
Kurulumu araç park hâlindeyken yapın.

## Modüller

| Modül | İçerik |
|---|---|
| `:core:ui` | `DiLinkTheme`, `GlassCard`, `AdaptiveDiLinkScaffold` (yatayda sol dock / dikeyde alt dock), `ui_config.json` tema + widget motoru |
| `:core:vehicle` | `VehicleTelemetryRepository`, `MockVehicleDataSource`, `AdbBridgeDataSource`, `GpsTelemetryTracker`, `SentryImpactDetector`, `DashcamLoopController`, `CameraRepository`, `DecibelMonitor`, `ConnectivityDiagnostics`, `MdnsDiagnosticsScanner`, `HudBroadcaster`, `TelemetryCalculator`, `DrivingSafetyPolicy` |
| `:feature:launcher` | Ana ekran, Apple kadranı (`ClusterDialScreen`), `ClusterPresentationManager` + `ClusterHudControlScreen`, `CarPlayBridgeScreen` |
| `:feature:navigation` | Leaflet + OSM + OSRM harita (`assets/map.html`), Overpass şarj istasyonları, Nominatim arama, `byddilink://route`, yerel HTTP `8765` rota alıcısı |
| `:feature:telemetry` | SoC/SOH, 12V/HV, 4 lastik TPMS, güç/hız grafiği, tüketim/tasarruf, GPS 0–100 kronometresi |
| `:feature:sentry` | İvmeölçer darbe algılama, Camera2 önizleme, segmentli MP4 döngü kaydı, dairesel kör nokta görünümü, mikrofon dBFS |
| `:feature:media` | GMS'siz YouTube / YT Music WebView; video yalnızca park hâlinde |

## Gerçekte ne çalışıyor, ne çalışmıyor (dürüst rapor)

### %100 gerçek Android API'leri — her cihazda çalışır
| Özellik | API |
|---|---|
| Hız, konum, mesafe, 0–100 | `LocationManager` (GPS_PROVIDER; Fused/GMS yok) |
| Park darbe algılama | `SensorManager` (`TYPE_LINEAR_ACCELERATION`, yoksa yerçekimi süzülmüş ivmeölçer) |
| Kamera önizleme + döngü kaydı | `Camera2` + `TextureView` + `MediaRecorder` (`setNextOutputFile` ile kesintisiz segment) |
| Kabin ses seviyesi | `AudioRecord` → dBFS (ses kaydedilmez) |
| Wi-Fi/BT/USB/IP teşhisi | `WifiManager`, `BluetoothManager`, `UsbManager`, `NetworkInterface` |
| AirPlay/RAOP/Cast keşfi | `NsdManager` (`_airplay._tcp.`, `_raop._tcp.`, `_googlecast._tcp.`) |
| Harita / rota / şarj / arama | OSM karoları + OSRM + Overpass `amenity=charging_station` + Nominatim (internet gerekir) |
| Telefondan rota | `byddilink://route?lat=&lon=&name=`, `geo:` URI, `http://<araç-ip>:8765` |
| Gösterge ekranına yansıtma | `DisplayManager` + `Presentation`, olmazsa `ActivityOptions.setLaunchDisplayId` |
| YouTube / YT Music | Sistem WebView (GMS gerekmez) |

### OEM / ADB gerektiren — `interface` arkasında, varsayılan DEMO
| Veri | Durum |
|---|---|
| HV SoC/SOH, 12V, HV gerilim, güç, TPMS, sinyal | BYD `android.hardware.bydauto` SDK'sı tescilli ve imza korumalı. Uygulama bunları **DEMO** rozetiyle `MockVehicleDataSource`'tan gösterir. `BatteryManager` araç HV/12V bataryasını vermez (head unit'in kendi pili yoktur). |
| Hız / vites (OEM) | `AdbBridgeDataSource`, DiPlay'in belgelediği `service call autoservice 7 i32 1013 …` (hız) ve `… 5 i32 1011 …` (vites) komutlarını ayrıştırır. Bu komutlar **yalnızca ADB shell (UID 2000)** ile çalışır; uygulama UID'siyle izin hatası verir ve otomatik olarak demo'ya düşer. Hız ölçeği ve vites ham değer → P/R/N/D eşlemesi **doğrulanmadı**; ham değerler gösterilir, `gearMap` araçta kalibre edilmeli. |
| Ön cam HUD yayını | Alıcı (`com.byd.clusterdebug`, action `com.byd.cluster.spi`) ve 48 UTF-16 birimlik UTF-16LE parça kuralı doğrulandı. **Intent extra anahtarları hiçbir açık kaynakta yok**, uydurulmadı: `HudBroadcaster.extraKeys` boşken gönderim yapılmaz. DiPlay/DiAuto kaynak kodundan doğrulayıp doldurun. HUD önizlemesi (Mirror-X) her durumda çalışır. |
| Araç kameraları (AVM / kör nokta) | DiLink'te `com.byd.cameramanager` tarafından tutulur; Camera2 ile üçüncü taraf uygulamaya açılmayabilir. USB/UVC kameralar `EXTERNAL` olarak görünür. Kör nokta görünümü, seçili kameranın önizlemesini sinyal yönünde daireye çevirir. |
| Gösterge ekranı adları / geometrisi | DiPlay (DiLink 5.1, 1920×720): `shared_fission_bg_XDJAScreenProjection_0` harita (y=144, 1920×480), `_1` sade (x=1320, 600×720). 12.3"/10.25"/8.8" profilleri DiPlay'in %100/%83/%67 ölçeklerine eşlendi; fiziksel ekran eşlemesi araçta doğrulanmalı. |

### Bilinçli olarak yapılmayanlar
- Direksiyon, fren, gaz, vites, ADAS veya CAN bus'a **hiçbir yazma** yoktur; tüm araç katmanı salt okunurdur.
- CarPlay / AirPlay protokolü uygulanmaz (Apple MFi gerektirir). CarPlay ekranı teşhis + harici uygulama (DiPlay vb.) başlatıcıdır.
- Video güvenlik kuralı (`DrivingSafetyPolicy`): demo vitese güvenilmez; video ancak doğrulanmış **P** vitesi veya **taze GPS fix'i ile ≤ 5 km/s** olduğunda açılır. GPS fix'i yoksa (kapalı otopark) ve OEM vites okunamıyorsa video kapalı kalır — bilinçli olarak muhafazakâr.

## Kullanım ipuçları

**Tema değiştirme (yeniden derlemeden):**
```
adb push ui_config.json /sdcard/Android/data/com.bivaydi.premium/files/ui_config.json
```
Alanlar: `background`, `card`, `cardAlpha`, `cornerRadius`, `accent`, `success`, `widgets[{id, enabled, order}]`
(`speed`, `battery`, `navigation`, `tpms`, `sentry`, `media`).

**Telefondan rota gönderme:** Araç ve telefon aynı Wi-Fi/hotspot'ta olsun. Harita ekranının altında gösterilen
`http://<ip>:8765` adresini telefon tarayıcısında açın, koordinatı yapıştırın veya "Telefonumun konumu"na dokunun.
Ya da: `curl "http://<ip>:8765/route?lat=41.0428&lon=29.0083&name=Ofis"`

**Nöbetçi modu:** Ekran kapalıyken de çalışması için ön plan servisi başlatılır. Darbe olunca bildirim gelir,
olay `Android/data/com.bivaydi.premium/files/sentry/events.csv`'ye yazılır, kayıt açıksa o anki MP4 segmenti silinmeye karşı korunur.

**Varsayılan ana ekran:** Manifest `HOME` kategorisi içerir; isterseniz sistemin ana ekran uygulaması olarak seçebilirsiniz.

## Testler
- `ThemeConfigParserTest` (core:ui)
- `MockVehicleDataSourceTest` — mock determinizmi, aralıklar, `service call` ayrıştırıcı, ADB→mock geri düşüş (core:vehicle)
- `TelemetryCalculatorTest` — haversine, tüketim/menzil/tasarruf, dBFS, 0–100 enterpolasyonu, güvenlik politikası, HUD UTF-16 parçalayıcı (core:vehicle)
- `SentryImpactAlgorithmTest` — gürültü/darbe/rüzgâr rampası/refrakter süre (core:vehicle)
- `RouteParserTest` — deep link, `geo:`, HTTP gövdesi, OSRM, Overpass, Nominatim (feature:navigation)

## Kaynaklar
- DiPlay `docs/BYD_NAVIGATION.md` — gösterge ekranları, geometri, `autoservice` komutları, UTF-16LE sınırı
- adricl/byd-tablet-decompiled `BYD_apps.md` — `com.byd.clusterdebug` / `com.byd.cluster.spi`, kamera paketleri
- angoikon/byd-trip-stats `docs/DILINK5.md` — tescilli `bydauto` SDK, ADB yetkilendirmesi
- SealNav Sentry — uyarlanır taban + başlangıç hızı yaklaşımı, kör nokta dairesi
- OSM Overpass, OSRM, Leaflet, Nominatim, openairplay spec, Android resmî API belgeleri

Harita verisi © OpenStreetMap katkıcıları (ODbL). Herkese açık OSRM demo sunucusu ve OSM karo sunucusu
yoğun kullanım için değildir; çok kullanıcılı dağıtımda kendi sunucunuzu `OsrmClient.baseUrl` ile verin.
