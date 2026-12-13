# Araç içi YZ güvenilirliği (AR kamera)

Bu belge AR ekranındaki görüntü YZ'sinin (araç/yaya kutuları, ≈ mesafe TAHMİNİ, şerit) uçtan uca hattını ve
"AI: …" çipinin/tanılama sayfasının nasıl okunacağını anlatır. Sonuçlar yalnız görsel ipucudur; araca hiçbir komut
gönderilmez.

## Hat

```
Camera2 (DashcamLoopController)
  └─ önizleme boyutu: PreviewSizePolicy (yalnız SurfaceTexture listesi, varsayılan 1280×720)
TextureView (AR ekranı, CameraFit ile döndürülmüş + center-crop)
  └─ VisionEngine.runWhileVisible (ana iş parçacığı, küçük kopya)
       ├─ ~2/sn ham kare → PreviewCorruptionMetric → PreviewHealthTracker
       │     bozuk ≥ 2 sn → DashcamLoopController.reportPreviewCorrupt → bir alt boyut (kalıcı, kamera başına)
       │     temiz ≥ 20 sn → reportPreviewVerified (Otomatik modda 1080p ancak bu işaretle)
       └─ RateGovernor hızında: ham kare → ekrandaki dönüşümle DİK 480×270 → LocalAiEngine.offer
LocalAiEngine (özel "bivaydi-ai" iş parçacığı, nice 9)
  ├─ ModelStore: indirilen model > APK içi yedek (assets/models) > yok
  ├─ AcceleratorLedger: NNAPI → GPU → CPU/XNNPACK (2 iş parçacığı); CPU her zaman son aday
  ├─ InferenceWatchdog: istisna/takılma/hızlandırıcıda yavaşlık → yeniden oluştur; 5 ardışık hata → devre dışı
  ├─ DisableRecovery: devre dışı → 2 dk sonra, sonra her 10 dk yalnız CPU ile yeniden dene
  └─ AiEventLog: son 10 olay (kalıcı) → çipe dokununca görünür, CarLink durum raporunda "ai.events"
```

### Kamera görüntüsü bozulması (2026-12-07 araç fotoğrafı)

1920×1080 istendiğinde bu DiLink kamerası gökkuşağı renkli, yatay sürtülmüş kareler verdi (satır adımı/stride ya da
HAL boyut uyumsuzluğu belirtisi). Önlem:

- Boyut yalnız `getOutputSizes(SurfaceTexture::class.java)` listesinden; kayıt açıksa MediaRecorder listesiyle kesişim.
- Ayarlar → Gösterge ve HUD → **AR kamera → Kamera çözünürlüğü**: *Otomatik* (720p; 1080p yalnız doğrulanmışsa),
  *720p*, *1080p* (listelenmişse dener). Ayar değişince eski "bozuk" işaretleri silinir ve AR kamerası yeniden açılır.
- Bozulma ölçütü (`PreviewCorruptionMetric`, eksenden bağımsız): parlaklık anizotropisi (bir eksende kenar yok,
  diğerinde çok), aynı eksende renk (Cb/Cr) şeritleri, tamamen yeşil kare. Karanlık/düz kare "ölçülemedi" sayılır.
  Hareket bulanıklığı tek başına bozuk sayılmaz (renk şeridi üretmez; anizotropi eşiği 8).

### Kamera yerleşimi ve görüntü iyileştirme (2026-12-13)

- Yerleşim tek saf fonksiyonda: `PreviewFit.values` (core:vehicle). Ekrandaki TextureView matrisi ve model girdisi aynı
  değeri kullanır; her yönde (0/90/180/270) görünümü tam doldurur, oranı korur, merkez kaymaz (`PreviewFitTest`).
- Camera2 önizleme yüzeyine sensör yönünü kendisi uygulayabilir (eksen değişimi) ya da HAL kırpabilir: AR ekranı
  `SurfaceTexture.getTransformMatrix` ile bunu yoklar (`ProducerTransform`), oran hesabına katar; yönü değiştirmez.
  Tanılama "Kamera" satırında görünür (ör. `üretici 90° döndürüyor`, `kırpma 0,67×1,00`, `sensör 90°`).
- HAL kareyi kısmen doldurursa (kenarda tek renk boş bant ≥ %20, 2 sn) `PreviewCoverage` bunu bozuk sayar → bir alt boyut.
- "Görüntü iyileştirme: Kapalı / Otomatik / Güçlü" (varsayılan Otomatik; Ayarlar → AR kamera): yapay zekâ ile netleştirme
  DEĞİL. Küçük kareden parlaklık yüzdelikleri → renk matrisi (seviye germe, gece parlatma, gece doygunluk azaltma) →
  `TextureView.setLayerPaint`; GPU bileşiminde uygulanır, kare hızını düşürmez. Isı SEVERE+ kapalı, MODERATE'te
  Güçlü → Otomatik. Keskinleştirme/uzamsal gürültü azaltma yok (TextureView yerine GL hattı gerekir).

### Model girdisinin yönü

`TextureView.getBitmap` görünümün dönüşüm matrisini uygulamaz: ham tampon görünüme gerilmiş gelir. Kamera ters ya
da yan takılıysa model ters/yan görüntü görürdü (algılama işe yaramaz) ve kutular ekrandakiyle örtüşmezdi.
Artık kare, ekrandakiyle aynı `CameraFit.centerCrop` dönüşümüyle 480×270'e çizilir: model ekranda görünen
bölgeyi dik görür; kutular/şeritler doğrudan görünüm koordinatlarındadır.

### Kök neden (2026-12-13): model çıktı biçimi

APK'daki (ve indirilen) `efficientdet_lite0/int8/latest` modeli **son işlem operatörü içermiyor**: 2 ham çıktı verir —
skorlar `[1, 19206, 90]` (sigmoid uygulanmış) ve kutu kodları `[1, 19206, 4]` (ty, tx, th, tw). Kod 4 çıktılı
(kutu/sınıf/skor/sayı) model bekliyordu; NNAPI, GPU ve CPU'nun hepsi "Çıktı tensörleri tanınamadı" ile açılamıyor,
5 denemede "AI: devre dışı (hata)" oluyordu (2 dk / 10 dk sonraki denemeler de aynı nedenle düşüyordu). Ayrıca bu hata
NNAPI/GPU'yu yanlışlıkla "kötü" işaretliyordu.

- `DetectorOutputLayout.recognize` iki biçimi de tanır; ham biçimde çapalar `EfficientDetAnchors` ile üretilir (seviye 3–7,
  3 ölçek × 3 oran, anchor_scale 3 — modelin DETECTOR_METADATA sabit çapalarıyla birebir), `RawDetectionDecoder` kutuları
  çözer (YXHW, exp boyut), yalnız izlenen sınıfları tarar, sınıfa göre NMS uygular. 90'lık COCO dizini (boşluklu) 80'lik
  ardışık dizine çevrilir (bank = 14 artık "hayvan" sayılmaz).
- Biçim uyumsuzluğu `ModelFormatException`: hızlandırıcı kötü işaretlenmez, zincir hemen durur, indirilen model yedeğe düşer.
- Doğrulanan (APK `unzip -l`): `assets/models/efficientdet_lite0.tflite` (4,6 MB, sıkıştırmasız), `lib/arm64-v8a/
  libtensorflowlite_jni.so` + `libtensorflowlite_gpu_jni.so`; girdi uint8 `[1,320,320,3]` uyumlu.
- AI çipinin altında tek satır **"Neden: …"** (yalnız devre dışı / yeniden başlatılıyor / model indirilemedi iken): hata
  türü + ileti + ilk uygulama yığın çerçevesi (`… @ VehicleDetector.open:178`). CarLink raporunda `ai.lastError` aynı metni taşır.

### "AI: devre dışı (hata)" neden kalıcı değil

- Normal CPU yavaşlığı artık hata değildir: CPU için hata eşiği 1,5 sn; ölçülen süreye göre kare hızı düşer
  (`RateGovernor.onInferenceCost`, iş parçacığının en çok %50'si, en az 2 kare/sn). Eskiden 250 ms × 3 kare = "hata"
  sayılıyordu; 1080p kayıt yükünde 5 "hata" ile YZ kapanıyordu.
- 5 ardışık gerçek hata → devre dışı, ama 2 dk sonra (sonra her 10 dk) yalnız CPU ile kendiliğinden yeniden denenir.
  AR ekranı yeniden açılınca ya da uygulama yeniden başlayınca hata durumu sıfırlanır.
- Hızlandırıcı defteri anahtarı: model sürümü + uygulama sürümü (versionCode) + `Build.FINGERPRINT` + TFLite. Yeni APK
  ya da yeni model kötü işaretleri ve CPU çökme sayacını sıfırlar.
- CPU yolu iki kez yerel çökmeye yol açtıysa (çökme işareti diskte) çökme döngüsü olmasın diye kapalı kalır; tanılama
  sayfasındaki **Yeniden dene** bu sayacı sıfırlar.

### Nöbetçi kaynağı (2026-12-07)

Park hâlinde `DashcamCoordinator` paylaşılan kamerada **ekransız** oturum açar (`DashcamLoopController.startHeadless`:
MediaRecorder + küçük YUV akışı, önizleme yüzeyi yok). YUV karesi `YuvFrameConverter` ile AR'deki kuralla (saat yönü
dönüş + center-crop) dik 480×270'e çevrilir ve aynı `LocalAiEngine`'e `sentry` kaynağı olarak, en çok 2 kare/sn
verilir (`FrameOptions.SENTRY`: şerit/mesafe yok, COCO hayvan sınıfları `VehicleClass.ANIMAL` olarak dahil; AR'de
hayvanlar yine elenir). Hatalar aynı `AiEventLog`'a düşer. `SentryTriggerFilter`: ≥ 2 karede görülmeyen, kurulumdan
sonraki 5 sn'de zaten orada olan ya da 30 sn yerinden oynamayan nesne uyarı üretmez (park etmiş komşu araçlar).
Ekrandaki bir görünüm (AR, Kokpit) kamerayı alabilir (`DashcamState.isBackground`); dashcam kuralı kayıt istiyorsa
`forceRecord` ile o oturum da kaydeder, görünüm kapanınca ekransız oturum geri gelir.

## Tanılamayı okuma

AR ekranının sol altındaki **AI çipine dokunun** (dokunma alanı ≥ 56 dp):

| Satır | Anlamı |
|---|---|
| Model | `hazır · indirilen` / `hazır · APK içi yedek` / `yok · <neden>` |
| Durum | aşama · hızlandırıcı · `kurtarma (yalnız CPU)` · kare/sn tavanı · son çıkarım süresi |
| Son hata | motorun kaydettiği son gerçek neden |
| Kamera | kamera kimliği · tampon boyutu · çözünürlük ayarı · dönüş |
| Önizleme | `temiz` / `bozuk görünüyor` / `karanlık/düz` · anizotropi · renk şeridi (yatay/dikey) |

**Son olaylar** (en yeni üstte, turuncu = sorun):

| Tür | Örnek | Ne yapmalı |
|---|---|---|
| Model | `Model indirilemedi: IOException: HTTP 403 · APK içi yedek kullanılıyor` | Yedekle çalışır; ağ gelince haftalık denetim indirir |
| Model | `İndirilen model kullanılamadı (…); siliniyor, yedeğe geçiliyor` | Dosya bozuk/uyumsuz; kendiliğinden çözülür |
| Hızlandırıcı | `NNAPI yorumlayıcı oluşturulamadı: …` / `GPU ısınma başarısız: sıcak çıkarım 612 ms` | Bir alt hızlandırıcıya geçildi; bilgi amaçlı |
| Hızlandırıcı | `Önceki açılışta NNAPI denenirken uygulama çöktü → NNAPI kalıcı olarak atlanıyor` | Yerel çökme yakalandı; yeni APK sıfırlar |
| Çıkarım | `CPU çıkarım istisnası: IllegalArgumentException: …` | Tekrarlıyorsa CarLink raporuyla bildirin |
| Bellek | `Çıkarımda bellek yetersiz …` | Duraklatıldı; 30 sn sonra yeniden açılır |
| Zaman aşımı | `GPU çıkarımı 4 sn'den uzun sürdü (takıldı)` | İş parçacığı yenilendi, hızlandırıcı düşürüldü |
| Devre dışı | `Art arda hata: … son neden: … · ~2 dk sonra yalnız CPU ile yeniden denenecek` | Bekleyin ya da **Yeniden dene** |
| Kamera | `Kamera 0 1920×1080 önizlemesi bozuk …; daha küçük boyuta geçiliyor` | Otomatik; Ayarlar'dan 1080p seçip yeniden denenebilir |

Aynı olay art arda gelirse yalnız zamanı güncellenir (günlük tek hatayla dolmaz). Aynı bilgiler CarLink durum
raporunda `ai.lastError`, `ai.modelSource`, `ai.cpuOnly`, `ai.events` alanlarındadır.

## APK içi model (CI)

`.github/workflows/build-apk.yml` → "YZ modelini göm": modeli aynı storage.googleapis.com adresinden indirir, `TFL3`
imzası ve boyut (1–8 MB) doğrular; depo değişkeni `AI_MODEL_SHA256` tanımlıysa SHA-256 de eşleşmeli. Başarısızsa
sunucudaki önbellek kopyası, o da yoksa adım atlanır (APK yine derlenir, uygulama ilk açılışta indirir). Logda gömülen
dosyanın SHA-256'sı yazılır; sabitlemek için bu değeri `AI_MODEL_SHA256` olarak tanımlayın. APK 15 MB sınırı
imza doğrulama adımında denetlenmeye devam eder (≈ 9,3 MB + 4,4 MB).

## Testler

- `core/vehicle/src/test/.../PreviewSizePolicyTest.kt`: listelenen boyutlardan seçim, doğrulama/bozuk işaretleri, alt boyut.
- `core/vehicle/src/test/.../PreviewCorruptionMetricTest.kt`: temiz yol vs gökkuşağı şerit / gri sürtünme / yeşil kare,
  eksen bağımsızlığı, hareket bulanıklığı, 2 sn histerezis ve 20 sn doğrulama.
- `feature/navigation/src/test/.../RawDetectionDecoderTest.kt`: çapalar (model meta verisiyle), sınıf eşlemesi, biçim tanıma,
  kutu çözme, NMS, ısınma tutarlılığı. `AiReasonLineTest.kt`: çip altı neden satırı, yığın özeti, biçim hatasında defter.
- `core/vehicle/src/test/.../PreviewFitTest.kt`, `ImageEnhancerTest.kt`; `feature/navigation/src/test/.../PreviewCoverageTest.kt`.
- `feature/navigation/src/test/.../AiReliabilityTest.kt`: yeniden deneme takvimi, CPU yavaşlığı, yük tavanı, model kaynağı
  seçimi, olay günlüğü, sürüm değişiminde defter sıfırlama, çip geri sayımı.
