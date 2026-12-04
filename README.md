# bivaydi premium — Ultra (BYD Seal EV · DiLink 5.0)

CarPlay Ultra / Liquid Glass tarzı, GMS gerektirmeyen ana ekran + gösterge + AR navigasyon uygulaması.

## Modüller
| Modül | İçerik |
|---|---|
| `core:ui` | Liquid Glass tema (`#030508` OLED zemin, `#0F1624` %82 cam, 1dp solan kenar, 28dp köşe), CarPlay yüzen dock |
| `core:vehicle` | Gerçek GPS (`LocationManager`), Camera2 döngüsel MP4 dashcam, ivmeölçer darbe algılama (adaptive floor + onset rate), mikrofon dBFS, mDNS (`_airplay._tcp.`, `_raop._tcp.`), USB/Bluetooth teşhisi, HUD UTF-16LE parçalayıcı, `MockVehicleDataSource` + `AdbBridgeDataSource` |
| `feature:launcher` | Ultra kadran: 270° çift katmanlı hız + kW güç/rejenerasyon yayı, nefes alan SoC/SOH/menzil halkası, vektörel Seal çizimi, Dynamic Island kapsülü, gösterge `Presentation` yöneticisi |
| `feature:navigation` | Leaflet + OSM koyu harita, OSRM rota, Overpass şarj istasyonları ve hız sınırı, **AR sürüş kamerası**, TR/EN `TextToSpeech`, `byddilink://route` + yerel HTTP `8765` rota alıcısı, GMS varsa Google Haritalar'a devir |
| `feature:telemetry`, `feature:sentry`, `feature:media` | Telemetri ve 0–100 km/s kronometresi, Nöbetçi modu, yalnızca P'de video |

## DiLink 5.0 kurulum kuralları (uygulandı)
- `minSdk 29`, **`targetSdk 31`**, `compileSdk 34`, `abiFilters arm64-v8a, armeabi-v7a`
- Android 13/14'e özel izin yok (`FOREGROUND_SERVICE_*`, `NEARBY_WIFI_DEVICES`, `POST_NOTIFICATIONS`)
- `app-release.apk`: `debuggable=false`, **v1 + v2** imza, **2048-bit RSA** (`keystore/bivaydi-release.jks`)
- İş akışı derlemeden sonra `apksigner verify` ve `aapt2 dump badging` ile bunları denetler; biri tutmazsa derleme başarısız olur.

## Derleme
GitHub'a bu klasörün **içeriğini** depo köküne yükleyin (`.github/workflows/build-apk.yml` dahil).
Actions → *Build signed release APK* → çıktı: `bivaydi-premium-release-apk` artifact'i ve `apk-builds` dalındaki
`bivaydi-premium-release.apk`.

Yerelde (Android SDK + JDK 17): `gradle testDebugUnitTest assembleRelease`

### Kendi anahtarınızı kullanmak (önerilir)
Depodaki anahtar kişisel yan-yükleme içindir. Kendi anahtarınız için Actions Secrets:
`BIVAYDI_KEYSTORE_B64` (jks'nin base64'ü), `BIVAYDI_KEYSTORE_PASSWORD`, `BIVAYDI_KEY_ALIAS`, `BIVAYDI_KEY_PASSWORD`.
Anahtarı değiştirirseniz araçtaki eski sürümü bir kez kaldırmanız gerekir.

## Güvenlik
Direksiyon, fren, gaz, vites, ADAS veya CAN'a **hiçbir yazma komutu yoktur**. HV batarya/TPMS gibi doğrulanmamış
OEM verileri `DEMO` rozetiyle gösterilir; HUD yayını, extra anahtarları doğrulanmadıkça hiçbir şey göndermez.

## Oracle Cloud derleme sunucusu + Claude Code
Ücretli **x86_64** Oracle sunucusu (Ubuntu 22.04/24.04; ARM/Ampere uygun değil) her zaman açık derleme makinesi,
GitHub Actions runner'ı ve Claude Code çalışma alanı olur. Kurulum: aşağıdaki "Kurulum" adımları ve `tools/oracle/setup.sh`.
