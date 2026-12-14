# Araç konfor komutları — araştırma (2026-12-14)

Soru: DiLink 5 / Android 12 tabanlı BYD Seal U EV'de üçüncü taraf, yandan yüklenmiş (sideload) bir uygulama
konfor komutu (klima, koltuk, cam, sunroof, bagaj, ışık, kilit) nasıl gönderebilir?

Kural çerçevesi (CLAUDE.md, 2026-12-14): sürüş dinamiğine yazma YASAK; konfor komutları yalnız aracın kendi OEM
arayüzleri (CarPropertyManager / BYD hizmetleri) üzerinden, ana anahtar + P/duruş koşullarıyla. Ham CAN yok.

## 0. Yöntem ve sınırlar (dürüstlük notu)

- **Bu oturumda web araştırması YAPILAMADI.** Ajan vekil sunucusu şu adresleri reddetti (HTTP 403):
  `android.googlesource.com`, `raw.githubusercontent.com`; GitHub API'si de bu oturumda kapalı.
  "Erişilebilen bir adres bulana kadar denemek" yapılmadı.
- Aşağıdaki maddeler üç sınıftadır:
  - **[repo]**: bu depodaki kod ve belgelerden, doğrudan okunarak.
  - **[bilgi, doğrulanmadı]**: AOSP/Android hakkındaki genel bilgim; bu oturumda kaynağından okunmadı. Kaynak
    adresi yazıldı; sahibi ya da sonraki oturum açıp doğrulamalı.
  - **[bilinmiyor]**: elde hiçbir dayanak yok.
- Hiçbir BYD'ye özgü komut kodu, özellik kimliği ya da izin adı burada "doğru" diye verilmemiştir.

## 1. Repodaki mevcut okuma yolları [repo]

| Yol | Dosya | Durum |
|---|---|---|
| CarPropertyManager (yansıma, `android.car` kütüphanesi isteğe bağlı) | `core/vehicle/.../data/CarPropertySource.kt` | Hız, vites, sinyal, direksiyon açısı OKUR. `uses-library android.car required=false`. DiLink'in AAOS olup olmadığı belirsiz; tanılama ekranı ("Bağlantı & Tanılama") kütüphane/izin/okuma durumunu gösteriyor. Araçta sonucu bu belgeye işlenmedi → **doğrulanmadı**. |
| OverDrive yerel API | `core/vehicle/.../data/OverDriveDataSource.kt` | `GET http://127.0.0.1:8080/api/launcher/v1/summary` salt okunur. OverDrive'ın araç komut uçları (`POST /vehicle/*`) var gibi görünüyor, ancak bu proje onları **kullanmaz** (proje kuralı ve CLAUDE.md'nin "yalnız OEM arayüzü" şartı; OverDrive OEM değildir). |
| Yerleşik yerel ADB istemcisi (UID 2000 kabuk) | `core/vehicle/.../adb/LocalAdb.kt`, `AdbCommandPolicy.kt` | Beyaz listeli komutlar; `service call`, `autoservice`, `setprop`, CAN hiçbir biçimde geçmez. |
| ADB köprüsü okuma | `core/vehicle/.../data/AdbBridgeDataSource.kt` | `service call autoservice 7 i32 1013 i32 -1807745016` (hız), `... 5 i32 1011 i32 555745336` (vites). Kaynak: DiPlay `docs/BYD_NAVIGATION.md` (DiLink 5.1'de denenmiş, ADB kabuğunda). Değer ölçeği ve vites eşlemesi **doğrulanmadı**. |
| HUD istisnası | `core/vehicle/.../hud/Hud.kt` (`BydHudPackets`) | Yalnız HUD ok/mesafe/sokak paketleri `com.byd.clusterdebug` alıcısına. CLAUDE.md: başka özellik kimliği / alıcı eklenemez. Konfor için **kullanılamaz**. |

## 2. Android Automotive `CarPropertyManager.setProperty` [bilgi, doğrulanmadı]

Kaynak (açılıp doğrulanmalı): AOSP `packages/services/Car/service/AndroidManifest.xml` (android12-release),
`hardware/interfaces/automotive/vehicle/2.0/types.hal`, `packages/services/Car/car-lib/src/android/car/VehiclePropertyIds.java`.

- Yazma API'si: `CarPropertyManager.setBooleanProperty / setIntProperty / setFloatProperty(propId, areaId, value)`
  (genel `setProperty(Class, propId, areaId, value)`). Yazma eşzamansızdır; sonuç geri okumayla anlaşılır.
- Konfor özelliklerinin izinleri (bilgime göre):
  - Klima (HVAC_*; koltuk ısıtma/havalandırma da HVAC grubunda): `android.car.permission.CONTROL_CAR_CLIMATE`
  - Kapı (DOOR_POS, DOOR_LOCK; bagaj = DOOR alanı REAR): `android.car.permission.CONTROL_CAR_DOORS`
  - Cam / sunroof (WINDOW_POS, WINDOW_MOVE; sunroof = WINDOW alanı ROOF_TOP_1): `android.car.permission.CONTROL_CAR_WINDOWS`
  - Koltuk konumu (SEAT_*): `android.car.permission.CONTROL_CAR_SEATS` (konfor kapsamında koltuk konumu YOK)
  - İç aydınlatma (CABIN_LIGHTS_SWITCH): `android.car.permission.CONTROL_CAR_INTERIOR_LIGHTS`
  - Dış ışıklar: `CONTROL_CAR_EXTERIOR_LIGHTS` (kapsam dışı)
- **Koruma düzeyi**: bu `CONTROL_CAR_*` izinlerinin hepsi bildiğim kadarıyla `signature|privileged`. Yani yalnız
  platform imzalı ya da `/system/priv-app` + `privapp-permissions` izin listesindeki uygulamalara verilir.
- **`adb shell pm grant`**: yalnız "runtime" (dangerous) ve `development` bayraklı izinleri verebilir;
  `signature|privileged` izinde "is not a changeable permission type" hatası beklenir. Yani ADB ile verilemez
  (bilgi; araçta denenmedi → **doğrulanmadı**).
- Okuma tarafında `CAR_SPEED` gibi bazı izinler `dangerous` olduğundan çalışma anında verilebilir; mevcut
  okuma yolu bunu kullanıyor.
- **Ortam ışığı ve güneş perdesi**: Android 12 standart VHAL'inde karşılığı yok (Android 13+ bazı yeni kimlikler
  ekledi; Android 12'de yok). Bu yüzden bu arka uçta "desteklenmiyor".
- **Sonuç**: CarPropertyManager yolu ancak (a) DiLink 5 gerçekten `android.car` + araç servisini sunuyorsa ve
  (b) BYD bu izinleri üçüncü taraf uygulamaya açmışsa (beklenmez) çalışır. Uygulamada denenebilir, çünkü zararsızdır:
  izin yoksa `SecurityException` alınır ve tanılama "izin yok" gösterir. **Araçta denenmedi.**

## 3. BYD'nin kendi API'leri ("autoservice", `android.hardware.bydauto.*`) [bilgi/bilinmiyor]

- Topluluk kaynaklarında DiLink çerçevesinde `android.hardware.bydauto` paketinde `BYDAutoAcDevice`,
  `BYDAutoBodyworkDevice` vb. sınıfların ve `BYDAUTO_*` adlı izinlerin olduğu anlatılır. Bu oturumda hiçbir
  birincil kaynak okunamadı → sınıf adları, yöntem imzaları, izin adları ve koruma düzeyleri **doğrulanmadı**.
- Repodaki `VehicleDataSource.kt` notu: SDK tescilli ve imza korumalı kabul edilmiş; doğrudan çağrılmıyor.
- `service call autoservice …` ile OKUMA, DiPlay belgesine göre yalnız ADB kabuğunda (UID 2000) çalışıyor [repo].
  Aynı arayüzün YAZMA işlem kodları, özellik kimlikleri ve değer biçimleri için elimizde **hiçbir doğrulanmış
  kaynak yok**. Yanlış bir kimlik başka bir araç işlevine (sürüş dinamiği dahil) yazabilir; bu yüzden tahminle
  kod yazılmadı. Ayrıca CLAUDE.md HUD maddesi "autoservice" gösterge komutlarını açıkça yasaklıyor.
- **Sonuç**: autoservice ile konfor yazma **uygulanmadı**. Yapılabilmesi için: belgelenmiş (kaynağı belli) komut
  tablosu + sahibin ayrıca onayı + `AdbCommandPolicy` beyaz listesine yalnız o tam komutların eklenmesi gerekir.

## 4. Yerel ADB ile `cmd car_service set-property-value` [bilgi, doğrulanmadı]

- AAOS'ta `adb shell cmd car_service set-property-value <prop> <area> <değer>` hata ayıklama komutu vardır.
  Kullanıcı (user) derlemesinde izin denetimine takılıp takılmadığını ve DiLink'te `car_service`'in var olup
  olmadığını bilmiyoruz → **doğrulanmadı**. Beyaz listeye eklenmedi (CLAUDE.md'de "OEM arayüzü" tanımına
  sokulup sokulamayacağı da sahibine sorulmalı).
- Araçta güvenli bir salt okunur deneme önerisi (sahibin kendi ADB'siyle): `adb shell cmd car_service help`
  ve `adb shell dumpsys car_service` çıktısı → servis var mı, hangi HVAC özellikleri bildiriliyor.

## 5. OverDrive (MIT) komutları [repo + bilinmiyor]

- OverDrive'ın klima/cam komutlarını HANGİ yolla yaptığı (root, ADB kabuğu, BYD hizmeti, CAN) bu oturumda
  belgeden okunamadı → **bilinmiyor**.
- Bu proje OverDrive'ın araç komut uçlarını (`POST /vehicle/*`) **çağırmaz**: (1) proje entegrasyon kuralı,
  (2) CLAUDE.md konfor komutlarını "aracın kendi OEM arayüzleri"ne sınırlıyor, OverDrive üçüncü taraf bir köprü.
  `AutomationSafety` HTTP eylemi de 127.0.0.1'i zaten yasaklıyor.

## 6. Yoldaş / SealNav [repo + bilinmiyor]

- `docs/product/yoldas-inceleme-2026-12-07.md`: sahibinin paylaştığı ekran kaydına göre Yoldaş klima, buz çözme,
  cam, bagaj, sunroof, kilit, ortam ışığı denetimi sunuyor. Bunu hangi teknik yolla yaptıklarına dair kamuya açık
  bir açıklama bu oturumda okunamadı → **bilinmiyor**. Varsayım yapılmadı.

## 7. Karar: uygulanan yollar

| Arka uç | Durum | Neden |
|---|---|---|
| `CarPropertyComfortBackend` | **Uygulandı** (yansıma, `android.car` derleme bağımlılığı yok) | Tek belgelenmiş, OEM'in kendi API'si olan yol. İzin yoksa zararsızca "izin yok" döner. Her yazma geri okunarak doğrulanır. Standart AOSP kimlikleri (VehiclePropertyIds) kullanılır; kimlik değerleri `types.hal` bit düzeninden türetildi ve mevcut, araçta okunan `PERF_VEHICLE_SPEED = 0x11600207` ile aynı düzende (bkz. `VhalComfortIds`). **Araçta denenmedi.** |
| OverDrive komut ucu | Uygulanmadı | Bkz. §5. |
| `service call autoservice` (yazma) | Uygulanmadı | Bkz. §3: kod tablosu doğrulanmadı; yanlış kimlik riski. |
| `cmd car_service set-property-value` | Uygulanmadı | Bkz. §4: varlığı/izni doğrulanmadı. |
| `UnsupportedComfortBackend` | **Uygulandı** | Hiçbir özellik yazılabilir değilse; UI desteklenmeyen özellikleri gizler, eski davranış (BYD ekranını açma) sürer. |

Beklenen gerçekçi sonuç: DiLink 5'te CarPropertyManager konfor yazması büyük olasılıkla "izin yok" ya da
"kütüphane yok" çıkacak; bu durumda tüm konfor düğmeleri eski davranışta kalır. Tanılama ekranı (Ayarlar →
Araç konfor kontrolleri → Arka uç tanılama) bunu araçta tek bakışta gösterir; ekran görüntüsü bu belgeye eklenmeli.

## 8. Araçta doğrulanacaklar (sahibi için kontrol listesi)

1. Ayarlar → "Araç konfor kontrolleri (deneysel)" aç → "Arka uç tanılama" → her özelliğin durumu.
2. `adb shell dumpsys package com.bivaydi.premium | grep car.permission` → `CONTROL_CAR_*` izinleri `granted=false` mı?
3. `adb shell pm grant com.bivaydi.premium android.car.permission.CONTROL_CAR_CLIMATE` → beklenen hata metni.
4. `adb shell cmd car_service help` → servis var mı (yalnız okuma).
