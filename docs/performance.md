# Performans ve akıcılık (2026-12)

Hedef: araç ekranı 1920×1080, orta sınıf Qualcomm SoC, DiLink 5 (Android 12). İlk kare < 1 sn; ana ekranda
gereksiz yeniden kompozisyon yok; arka planda/ısınmada döngüler yavaşlar. Araca hiçbir komut eklenmedi.

> Not: Bu değişiklikler derleme ortamı olmadan yazıldı; ilk CI derlemesi ve araçta ölçüm doğrulayacak.

## 1. Ölçüm yöntemi

### Açılış
- `StartupTimeline` (app): her bölüm `Trace` ile işaretli (`bivaydi.*`) ve logcat'e yazılır.
  ```bash
  adb logcat -c && adb shell am force-stop com.bivaydi.premium
  adb shell am start -W -n com.bivaydi.premium/.MainActivity     # TotalTime = sistemin ölçtüğü ilk kare
  adb logcat -d -s BivaydiStartup                                # bölüm süreleri + "İLK KARE: süreç +… ms"
  ```
- Ayrıntı için Perfetto: `adb shell perfetto -o /data/misc/perfetto-traces/boot.pftrace -t 10s sched freq gfx view am wm`
  → ui.perfetto.dev'de `bivaydi.Application.onCreate`, `bivaydi.AppContainer`, `bivaydi.vehicle.start`,
  `bivaydi.deferred.*` dilimleri.
- Soğuk açılışı ölçmeden önce profili derlet: `adb shell cmd package compile -m speed-profile -f com.bivaydi.premium`
  (Baseline Profile yoksa `-m verify` ile karşılaştırın).

### Kompozisyon
- Android Studio Layout Inspector → "Show recomposition counts" (ana ekranda 10 sn sürüş simülasyonu).
- Compose derleyici raporları: `gradle assembleRelease -PcomposeReports` → her modülde `build/compose/*-classes.txt`
  (kararlılık) ve `*-composables.txt` (skippable/restartable).

### Kare süresi / ısı
- `adb shell dumpsys gfxinfo com.bivaydi.premium framestats` (janky frames, 90/95/99. yüzdelik).
- `adb shell dumpsys thermalservice` (Thermal Status) — uygulama aynı değeri `PowerManager` dinleyicisiyle okur.

## 2. Yapılanlar

### Açılış (Application.onCreate → ilk kare)
| Ne | Önce | Şimdi |
|---|---|---|
| Araç/GPS durumu (`vehicle.start`) | onCreate | onCreate (**tek kritik iş**: hız/vites → sürüş kilitleri, düzen) |
| Dashcam koordinatörü (+ Nöbetçi görüsü, TFLite yalnız izlemede) | onCreate | ilk kare sonrası 1. adım |
| Yol bilgisayarı, otomasyonlar, kabin sesi | onCreate | ilk kare sonrası |
| Rota HTTP sunucusu, CarLink, Geliştiriciye Yaz | onCreate | ilk kare sonrası |
| IPTV kataloğu (önbellek okuma + ağ) | onCreate | ilk kare sonrası |
| Ana ekran tuşu yönlendirmesi, Spotify köprüsü | onCreate | ilk kare sonrası (ilk adımlar) |
| Yerel ADB otomatik bağlantı, MemoryCleaner | onCreate | ilk kare sonrası (son adımlar) |

- Ertelenenler ana iş parçacığı ilk kez boşalınca (ilk kare çizildikten sonra) ya da en geç 2,5 sn'de, **her biri ayrı
  mesajda ~120 ms arayla** başlar (`StartupTimeline.scheduleDeferred`): hiçbiri ilk kareyi ya da birbirini bloke etmez.
- Zaten tembel olanlar (dokunulmadı): TFLite motoru (`SentryVision` → yalnız nöbetçi izlerken), oynatıcı/VOD/TV,
  TTS (`voice`), kamera oturumları, WebView'lar (yalnız ilgili ekran açılınca; ön ısıtma yok).
- Bilerek açılışta kalan: `AppContainer` kurucuları (yalnız SharedPreferences + sistem servisi tutamakları),
  `RuntimePace.install` (dinleyici kaydı).

### Compose
- **Kararlılık yapılandırması** (`compose_stability.conf`, 7 Compose modülüne derleyici seçeneği): `core:vehicle`
  modülünde Compose derleyicisi olmadığı için `VehicleState`, `VehicleSnapshot`, `GpsSample`, `TripStats`… ve
  `AppSettings` Compose'a *kararsız* görünüyordu → onları parametre alan **hiçbir** bileşen atlanamıyordu; kök her araç
  güncellemesinde (GPS ~1 Hz, CarProperty ~4 Hz) yeniden kompoze olunca dock, kartlar, kadranlar da baştan çalışıyordu.
  Bu sınıflar gerçekten değişmez (yalnız `val`, salt okunur Map/Set) → artık eşitlikle atlanabilirler.
  **Bu dosyaya `var` ya da değiştirilebilir koleksiyon içeren sınıf eklemeyin.**
- `ClusterDial`: hız/güç animasyonu yalnız çizim fazında okunur; ortadaki hız metni `derivedStateOf` ile yalnız tam
  sayı değişince güncellenir (önceden 350 ms'lik her animasyonda her karede yeniden kompozisyon).
- Saat (`rememberClockText`) zaten yalnız metin değişince kompozisyon tetikliyor (yapısal eşitlik) — dokunulmadı.

### Baseline Profile + R8
- `app/src/main/baseline-prof.txt` (el yazımı): Application/MainActivity/kapsayıcı, kök kompozisyon ve dock,
  Apple tasarım dili, duvar kâğıdı, ana ekran düzenleri/kokpit/widget'lar, kadran ve gösterge, uygulama arşivi,
  Şimdi Çalınıyor, araç modelleri. `androidx.profileinstaller` 1.3.1 eklendi (kurulumdan sonra arka planda derler).
- R8: release'de `isMinifyEnabled` + `isShrinkResources` zaten açıktı. Yansıma envanteri: yalnız `CarPropertySource`
  → platformun `android.car.*` sınıfları (R8 dokunmaz). JS köprüleri `@JavascriptInterface` kuralıyla, TFLite ve
  modeller mevcut kurallarla korunuyor; kotlinx.serialization yok.

### Arka plan döngüleri (`core:vehicle/perf/RuntimePace`)
Çarpan: ön plan + serin ×1 · arka plan ×3 · ekran kapalı ×8 · ısınma MODERATE ×2, SEVERE+ ×3 (çarpılır).

| Döngü | Önce | Şimdi |
|---|---|---|
| Otomasyon sinyal döngüsü | 1 sn (tetik varsa) / 5 sn | × çarpan, **en çok ×3** (CarPlay öndeyken de geofence/vites makul) |
| Kabin sesi | 50 ms çalarken / 400 ms boşta | çalarken sabit (ses akıcılığı); boştayken × çarpan |
| Sinyal/kör nokta kamerası | 250 ms | yalnız ısınmada ×2/×3 (arka planda da hızlı kalmalı) |
| Sürüş sahnesi verisi | 100 ms | yalnız ısınmada (çizim zaten termal FPS tablosuyla) |
| Yol bilgisayarı SIM verisi | 60 sn | × çarpan |
| Bellek temizleyici | 60 sn | × çarpan, en çok ×3 |
| Yapay zekâ çıkarımı / bekçi | termal FPS tablosu (RateGovernor) | değişmedi (zaten termal-duyarlı) |
| Dashcam koordinatörü, araç verisi, GPS | 1 sn / kaynak hızı | **değişmedi** (kayıt + sürüş kilitleri güvenlik) |

### Bellek
- Duvar kâğıtları zaten `inSampleSize` ile ekranın uzun kenarına örneklenip tek tam + tek bulanık kopya tutuluyor;
  küçük resimler LruCache'te. İkon (uygulama arşivi), IPTV logo, VOD afiş, Spotify kapak önbellekleri bayt sınırlı
  LruCache. `onTrimMemory` → `MemoryTrimRegistry.trimAll`. Ek değişiklik gerekmedi.

### Tam ekran / aracın kontrol çubuğu
- Kaydırınca görünen çubuk bazı DiLink yazılımlarında kalıcı kalıyordu: `MainActivity` yerleşim değişince çubuk
  görünürse 3 sn sonra yeniden gizler (WebView tam ekran çıkışı, sheet/diyalog kapanışı dahil); odak/onResume'da
  zaten yeniden uygulanıyordu. Araç gizlemeye izin vermiyorsa (Blocked) döngüye girmez.
- Ayarlar → Ekran ve araç çubuğu → **Aracın kontrol çubuğunu gizle: Kapalı / Yalnız bivaydi'de / Her yerde (deneysel)**
  (eski "Tam ekran" anahtarının yerini aldı). "Her yerde": yerel ADB ile yalnız `settings put global policy_control
  immersive.full=apps` (değer boşsa; başkasının değeri ezilmez) ve isteğe bağlı, `settings list`'te görünen,
  adı gezinme/sistem çubuğu olan 0/1 BYD anahtarı (tek tek, kullanıcı seçer). Önceki değer kaydedilir, "Geri al" var;
  etkisi bivaydi penceresinde ölçülür (çubuğu göster deyip sistemin yine gizleyip gizlemediğine bakılır) ve dürüstçe
  yazılır. `pm disable/hide`, SystemUI öldürme, overscan / `wm size` yok (ADB beyaz listesi bunları reddeder).
  Uygulama kaldırılırsa ayar kendiliğinden geri alınmaz: `adb shell settings delete global policy_control`.

## 3. Araçta bakılacaklar
1. `adb logcat -s BivaydiStartup` → "İLK KARE" < 1000 ms mi? Değilse en uzun bölümü (`AppContainer`/`vehicle.start`) not edin.
2. `am start -W` TotalTime (soğuk, `force-stop` sonrası) — profil kurulduktan sonra (kurulumdan ~birkaç dk / `compile -m speed-profile`).
3. Sürüşte (ya da demo kaynakla) Layout Inspector: dock ve uygulama arşivi kutucuklarında yeniden kompozisyon sayısı artmamalı.
4. `dumpsys gfxinfo` janky frames: ana ekran ↔ uygulama arşivi ↔ medya geçişleri.
5. "Her yerde (deneysel)": aç → Ayarlar'daki durum satırı ne diyor? Başka bir uygulamayı açıp alt çubuğa bakın.
   Etkisizse "Geri al". BYD anahtarı aramasında çıkan adları geliştiriciye iletin.
6. Isınma: uzun AR/kamera kullanımında `dumpsys thermalservice` ≥ 2 iken otomasyon/kabin sesi boş döngüsünün seyreldiğini
   ve kör nokta kamerasının çalışmaya devam ettiğini doğrulayın.

## 4. Sonraki adımlar (yapılmadı)
- `BivaydiRoot` hâlâ `vehicle.state`'i kökte topluyor (≈1–4 Hz kök kompozisyon). Tam çözüm: hız/GPS'i yalnız kullanan
  küçük bileşenlerde toplamak ya da `() -> VehicleState` sağlayıcı geçirmek — çok sayıda ekran imzası değiştiği ve
  görsel yenileme sürdüğü için ayrı bir işte, araçta ölçümden sonra.
- `CockpitClusters` / `KadranRenderer` animasyonlarında `ClusterDial`'daki gibi çizim fazında okuma.
- Makrobenchmark ile otomatik Baseline Profile üretimi (ayrı `:baselineprofile` modülü + emülatör gerektirir).
