# Araç konfor komutları — araştırma (2026-12-14)

Soru: DiLink 5 / Android 12 tabanlı BYD Seal U EV'de üçüncü taraf, yandan yüklenmiş (sideload) bir uygulama
konfor komutu (klima, koltuk, cam, sunroof, bagaj, ışık, kilit) nasıl gönderebilir?

Kural çerçevesi (CLAUDE.md, 2026-12-14): sürüş dinamiğine yazma YASAK; konfor komutları yalnız aracın kendi OEM
arayüzleri (CarPropertyManager / BYD hizmetleri) üzerinden, ana anahtar + P/duruş koşullarıyla. Ham CAN yok.

## 0. Yöntem ve sınırlar (dürüstlük notu)

- (2026-12-15 güncellemesi: §3 GitHub kod araması parçalarıyla yeniden yazıldı; ayrıntı §3 başında.)
- **İlk oturumda web araştırması YAPILAMADI.** Ajan vekil sunucusu şu adresleri reddetti (HTTP 403):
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
| CarPropertyManager (yansıma, `android.car` kütüphanesi isteğe bağlı) | `core/vehicle/.../data/CarPropertySource.kt` | **Araçta sonuç (sahibin fotoğrafı, 2026-12-14): "Kütüphane: yok · Otomotiv özelliği: yok · android.car yok (ClassNotFoundException)"** → bu DiLink AAOS değil; CarProperty okuma ve `CarPropertyComfortBackend` bu araçta çalışmaz. Tanılamada artık gri "Bu araç Android Automotive değil — normal". |
| BYDAuto (yansıma, `android.hardware.bydauto.*`) | `core/vehicle/.../data/BydAutoSource.kt`, `BydAutoReflect.kt`, `BydAutoApi.kt` | Salt okunur: hız, vites, SoC, menzil, sinyal, lastik basıncı, dış sıcaklık, kapı, kilit (§3). Öncelik OverDrive > BYDAuto > CarProperty > ADB > demo. **Araçta denenmedi.** |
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

## 3. BYD'nin kendi API'si `android.hardware.bydauto.*` (güncelleme 2026-12-15)

**Yöntem:** bu oturumda GitHub kod araması (API, metin eşleşme parçaları) erişilebildi; `raw.githubusercontent.com`
ve depo içeriği API'si vekilde kapalıydı. Yani aşağıdakiler **dosyaların tamamı değil, arama parçaları** okunarak
derlendi. Hiçbir BYD/OverDrive/DiPlay kodu depoya kopyalanmadı; yalnız sınıf/yöntem/izin ADLARI ve sabit değerleri.
Bu araçta (Seal U EV, DiLink 5 / Android 12) hiçbiri **denenmedi** → tanılama ekranı ilk gerçek sonucu verecek.

Kaynaklar (depo · dosya):
- [A] `yash-srivastava/Overdrive-release` (MIT) — `PermissionGranter.java`, `BydVehicleData.java`, `GearMonitor.java`,
  `DiLink5DoorLockControl.java`, `BydEvent.java`, `AccOffReaders.java`
- [B] `angoikon/byd-trip-stats` — `docs/DILINK5-PORT.md`, `docs/DILINK5.md`, `AndroidManifest.xml`, `AdbPermissionManager.kt`,
  `Dilink5SdkInjector.kt`, `website/llms.txt`
- [C] `Peacemaker105/SharkHub` — `probe/2026-09-28/permissions-car-byd.txt`, `probe/2026-09-28/bydauto-device-methods.txt`
  (Shark 6 aracından alınmış izin ve yöntem dökümü), `CarBackend.kt`, `HANDOVER.md`
- [D] `homeo26/byd-dashvoice` (MIT) — `README.md`, `CHANGELOG.md`, `src/.../BydAcApi.java` (Di2.1H / Android 9, gerçek donanımda klima)
- [E] `adricl/byd-tablet-decompiled` — `byd-framework-stubs/README.md` ve stub kaynakları (sabitler, javadoc'taki izinler)
- [F] `tonysmith1sme/Car-Staus-Helper`, `luizfasiqueira/byd-car-sdk`, `rewin0087/byd_dashboard_auto` — stub sabitleri
- [G] `shihabal3amri/DiPlay` (GPL-3; yalnız belgeleri okundu) — `README.md`, `docs/RELEASE-NOTES-0.2.1x.md`;
  `jollyboy95/d-play-gwm-h7` içindeki `docs/COMPATIBILITY.md` kopyası

### 3.1 Sınıflar ve okunan yöntemler (bu uygulamanın kullandıkları)

| Cihaz sınıfı (`android.hardware.bydauto.…`) | Yöntem | Anlam | Kaynak | Durum |
|---|---|---|---|---|
| `speed.BYDAutoSpeedDevice` | `getSpeedValue()` (float km/s, D5) / `getCurrentSpeed()` (D3 int, Shark 6 double) | hız | B, C | ad doğrulandı; değer bu araçta doğrulanmadı |
| `gearbox.BYDAutoGearboxDevice` | `getGearboxAutoModeType()` | vites; `GEARBOX_AUTO_MODE_P=1,R=2,N=3,D=4,M=5` | A, C, F | sabitler iki stub'da aynı; çalışma anında sınıftan okunur |
| `statistic.BYDAutoStatisticDevice` | `getElecPercentageValue()` (double %), `getElecDrivingRangeValue()` (int km) | SoC, menzil | B, C | D5'te "✓" (B) |
| `tyre.BYDAutoTyreDevice` | `getTyrePressureValue(alan)` int kPa; alan `TYRE_COMMAND_AREA_LF=1,RF=2,LR=3,RR=4` | lastik basıncı | A, C, E, F | birim (kPa) yalnız A'da yazıyor → doğrulanmadı |
| `instrument.BYDAutoInstrumentDevice` | `getOutCarTemperature()` | dış sıcaklık | A, B, C | B: D5'te dinleyicisiz 0 okunuyor; A: "°C×10 olabilir" → **doğrulanmadı**; 0 ve −40..60 dışı atılır |
| `light.BYDAutoLightDevice` | `getTurnLightFlashState()` bit0 sol, bit1 sağ | sinyal | A, E | E: **gizli API** (normal uygulamada NoSuchMethodError olabilir); A: kişi başına `getTurnLightState` bu yazılımda ölü |
| `bodywork.BYDAutoBodyworkDevice` | `getDoorState(alan)`; `BODYWORK_CMD_DOOR_LEFT_FRONT=1, LEFT_REAR=3, HOOD=5`; `BODYWORK_STATE_CLOSED=0, OPEN=1, UNDEFINED=255` | kapılar | C, E | sağ kapı/bagaj alan sabitleri görülmedi → yalnız sınıftan okunursa |
| `doorlock.BYDAutoDoorLockDevice` | `getDoorLockStatus(alan)`; `DOOR_LOCK_STATE_UNLOCK=1, LOCK=2, INVALID=0` | kilit | A, C, E | A sürücü kapısı için alan 1 kullanıyor |
| `ac.BYDAutoAcDevice` | `getAcStartState()` (`AC_POWER_ON=1`), `getAcWindLevel()`, `getTemprature(bölge)` | klima durumu | C, D, E, F | D gerçek donanımda |

Örnek alma: tüm cihazlarda `public static synchronized X getInstance(Context)` (E). Dinleyiciler soyut
`AbsBYDAuto*Listener` sınıflarıdır (B, F); bu uygulama dinleyici KULLANMAZ (alt sınıf için aynı sınıf yükleyici gerekir — B),
yalnız periyodik getter okur.

### 3.2 Sınıflar nerede?
- DiLink 3 / DiLink 100: çerçevede (boot classpath) — `Class.forName` yeter (B).
- **DiLink 5: çerçevede DEĞİL**; `com.byd.data.collect` APK'sının içinde (B: "on D5 the classes are NOT on the boot classpath").
  Shark 6'da `/system/app/BydHvac` (`com.byd.hvac`) içinde (C).
- Bu uygulama: önce çerçeve, sonra `com.byd.data.collect`, `com.byd.hvac`, `com.byd.autoservice` sistem paketlerinden
  `createPackageContext(CONTEXT_INCLUDE_CODE)` sınıf yükleyicisi (yalnız `FLAG_SYSTEM`). Hangisinden yüklendiği tanılamada yazar.
- B'ye göre D5'te bazı iç çağrılar gizli API'ye (`com.ts.*`) takılıyor; B `settings put global hidden_api_policy 1`
  ve `hidden_api_blacklist_exemptions` ile çözüyor (cihaz genelinde, yeniden başlatmada sıfırlanan ayar). **Bu uygulama
  bunu YAPMAZ** (AdbCommandPolicy'de yok); gerekiyorsa sahibine sorulmalı. Tanılamada `getInstance` hatası olarak görünür.

### 3.3 İzinler: `android.permission.BYDAUTO_<CİHAZ>_{COMMON,GET,SET}`
- Adlar doğrulandı (A, B, C, E): ör. `BYDAUTO_SPEED_GET`, `BYDAUTO_STATISTIC_COMMON`, `BYDAUTO_DOOR_LOCK_COMMON`, `BYDAUTO_AC_SET`.
- `COMMON` → `getInstance` kapısı; `GET`/`SET` → yöntem kapısı (D, E). Koruma düzeyi **yazılıma göre değişir**:
  - Shark 6 (C): neredeyse hepsi `normal`; `BODYWORK_COMMON`, `STATISTIC_COMMON`, `GEARBOX_COMMON` `dangerous`.
  - DiLink 5 (B): `STATISTIC_COMMON` `dangerous` → `adb shell pm grant <paket> android.permission.BYDAUTO_STATISTIC_COMMON`;
    `CHARGING/SPEED_COMMON` normal; "getInstance enforces *_COMMON server-side".
  - Tablet yazılımı (E): `*_GET/*_SET` `com.byd.auto.permission` içinde **signature** → yandan yüklenen uygulama
    SecurityException alır, `pm grant` verilemez. B: DiLink 3'te `INSTRUMENT_GET` signature ve verilmemiş olduğu hâlde
    okumalar çalışıyor (servis denetlemiyor).
- `pm grant` yalnız `dangerous` izinde çalışır; `normal` zaten kurulumda verilir, `signature` verilemez (A'nın notu da aynı).
- **Topluluk yöntemi (KULLANILMADI):** D ve A, `getInstance`'a izin denetimini yutan bir `ContextWrapper` veriyor
  (istemci tarafı denetimi atlatma). Bu uygulama izin denetimini atlatmaz; sahibi isterse ayrıca karar verilmeli.

### 3.4 Konfor yazmaları (klima)
- D (gerçek donanım, Di2.1H): `start(0)` / `stop(0)`, `setAcWindLevel(1..7, 0)`, `setAcTemperature(bölge, °C, 0, aşama)`
  iki aşamalı (aşama 1 → ~500 ms → aşama 2), dönüş kodu güvenilmez → `getTemprature(bölge)` ile geri okuma. Sürücü
  bölgesi 1 (A: "Driver = area 1, passenger = area 2"). C'deki Shark 6 dökümünde imzalar aynı.
- → `BydAutoComfortBackend` yalnız bu dördünü, geri okumayla uygular. **DiLink 5'te denenmedi.**
- Bulundu ama **doğrulanmadı** (çağrılmaz, tanılamada listelenir): `setWindowOpenPercent(int,int)`,
  `setWindowControlState`, `settingLuggage(int)` (C), `setAllDoorsLock(int)` (A: değer alanı belirsiz; A kendisi
  "unverified state domain"da kapalı başarısız oluyor), sunroof/ışık setter'ları.
- Sürüş dinamiği setter'ları (vites, sürüş modu, rejen, EPB, ADAS, direksiyon) ve genel/ham kanallar (`set`, `setInt`,
  `setBuffer` — E/wheregoes notu: özellik kimliğiyle MCU'ya her şeyi yazabiliyor) `BydAutoMethodPolicy` ile her
  çağrıdan önce reddedilir; birim testli.

### 3.5 DiPlay pil verisini nasıl okuyor? (yalnız belgeleri)
- G: "Core CarPlay does not require ADB; optional dashboard, **battery**, wheel-speed and parked-video features do."
  COMPATIBILITY: "Speed, gear, battery, range over the **autoservice binder via ADB**". Yani DiPlay BYDAuto değil,
  ADB kabuğunda `service call autoservice …` kullanıyor (bizim `AdbBridgeDataSource` ile aynı yol; özellik kimlikleri
  DiPlay `docs/BYD_NAVIGATION.md`'den). Kod okunmadı/kopyalanmadı.

### 3.6 `service call autoservice` (yazma) — değişmedi
- Yazma işlem kodları için doğrulanmış kaynak yok; CLAUDE.md HUD maddesi autoservice gösterge komutlarını yasaklıyor → uygulanmadı.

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
| `BydAutoComfortBackend` | **Uygulandı** (yalnız klima: aç/kapa, fan, sürücü sıcaklığı) | §3.4. Öncelik BYDAuto > CarProperty > desteklenmiyor. Geri okumayla doğrulanır. **Araçta denenmedi.** |
| OverDrive komut ucu | Uygulanmadı | Bkz. §5. |
| `service call autoservice` (yazma) | Uygulanmadı | Bkz. §3: kod tablosu doğrulanmadı; yanlış kimlik riski. |
| `cmd car_service set-property-value` | Uygulanmadı | Bkz. §4: varlığı/izni doğrulanmadı. |
| `UnsupportedComfortBackend` | **Uygulandı** | Hiçbir özellik yazılabilir değilse; UI desteklenmeyen özellikleri gizler, eski davranış (BYD ekranını açma) sürer. |

Beklenen gerçekçi sonuç: DiLink 5'te CarPropertyManager konfor yazması büyük olasılıkla "izin yok" ya da
"kütüphane yok" çıkacak; bu durumda tüm konfor düğmeleri eski davranışta kalır. Tanılama ekranı (Ayarlar →
Araç konfor kontrolleri → Arka uç tanılama) bunu araçta tek bakışta gösterir; ekran görüntüsü bu belgeye eklenmeli.

## 8. Araçta doğrulanacaklar (sahibi için kontrol listesi)

0. CarPlay → Bağlantı & Tanılama → **Araç verisi kaynakları**: BYDAuto satırı ("Bu araçta yok" / "İzin gerekli" /
   "Okunuyor"), sınıfların yüklendiği yer, cihaz başına izin düzeyi ve örnek değerler. Fotoğrafı bu belgeye işlenmeli.
   "İzin gerekli" ise önce yerel ADB'yi bağlayıp "İzin ver (ADB)".

1. Ayarlar → "Araç konfor kontrolleri (deneysel)" aç → "Arka uç tanılama" → her özelliğin durumu.
2. `adb shell dumpsys package com.bivaydi.premium | grep car.permission` → `CONTROL_CAR_*` izinleri `granted=false` mı?
3. `adb shell pm grant com.bivaydi.premium android.car.permission.CONTROL_CAR_CLIMATE` → beklenen hata metni.
4. `adb shell cmd car_service help` → servis var mı (yalnız okuma).
