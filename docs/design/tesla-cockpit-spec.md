Rol: Kıdemli Android Automotive / HMI Mimarı ve Jetpack Compose Uzmanı.

Görev: Mevcut Android projemi baştan sona ayrıntılı şekilde incele ve mevcut uygulamayı bozmadan, Tesla Model 3 bilgi-eğlence ekranı estetiğinde, sürüş güvenliğine uygun, yatay (landscape) ve sorunsuz çalışan yeni bir "Araç Kokpit Arayüzü (Tesla-Style HMI)" ekle.

---
### AŞAMA 1: TÜM SİSTEMİ AYRINTILI İNCELE (KOD YAZMADAN ÖNCE)
Kod yazmaya başlamadan önce proje dizinini tara ve aşağıdaki maddeleri analiz edip kısa bir teknik özet çıkar:
1. **Proje Yapısı & Bağımlılıklar:** `build.gradle.kts` / `libs.versions.toml` dosyalarını incele (Compose BOM, Material 3, Navigation, Hilt/Koin, Coroutines, Harita/Konum SDK'ları, Media3/MediaSession, OBD2/CAN-Bus/Araç sensör kütüphaneleri).
2. **Mevcut Mimari & State Yönetimi:** ViewModel, Repository, UseCase, UI State sınıfları ve `AndroidManifest.xml` (izinler, orientation, activity flags) yapısını tespit et.
3. **Mevcut Servisler & Veri Kaynakları:** Konum/Navigasyon, Medya oynatma (`MediaSession` / `MediaController`), Bluetooth/Wi-Fi durumu, araç telemetrisi (hız, vites, batarya/menzil, lastik basıncı, sıcaklık) için projede halihazırda hangi gerçek veya mock veri kaynaklarının olduğunu belirle.
4. **Çakışma ve Eksik Analizi:** Yeni arayüzün mevcut ekranlarla (ör. mevcut Car Launcher veya ana uygulama aktivitesi) nasıl geçiş yapacağını ve eksik olan bağımlılık/izinleri listele.

---
### AŞAMA 2: HEDEF ARAYÜZ MİMARİSİ (GÖRSELDEKİ TESLA HMI DÜZENİ)
İnceleme sonrasında mevcut mimariye tam uyumlu olacak şekilde aşağıdaki 3 ana katmandan oluşan arayüzü tasarla ve kodla:

1. **Sol Sürüş & Araç Durum Paneli (%32–%35 Genişlik):**
   - **Üst Telemetri Şeridi:** Büyük tabular rakamlı anlık hız (`fontFeatureSettings = "tnum"`), vites seçici göstergesi (`P R N D`), batarya/menzil çubuğu, otopilot/hız sabitleyici ikonları ve hız limiti tabelası rozeti.
   - **Orta Sürüş Görselleştirmesi:** Perspektif şerit çizgileri, merkezdeki araç silüeti ve çevredeki araç/engel algılama görselleştirmesi (Compose `Canvas` ile hafif ve 60fps akıcı çizim; veri yoksa sade "Sürüşe Hazır" görünümü).
   - **Alt Araç Kısayolları:** Şarj/enerji, sesli komut, kamera/silecek hızlı aksiyon ikonları ve sayfa göstergesi (`...`) ile kaydırılabilir alt kartlar (ör. anlık tüketim / lastik basıncı).

2. **Sağ Ana Alan — Tam Ekran Harita & Yüzen Kartlar (%65–%68 Genişlik):**
   - **Üst Durum Çubuğu:** Kilit durumu, Bluetooth, Wi-Fi/sinyal, sürücü profili, bildirim, dış sıcaklık ve tabular saat.
   - **Harita Zemini:** Projede harita SDK'sı varsa onu koyu temada tam alan kaplayacak şekilde bağla; yoksa koyu vektörel harita placeholder'ı ve rota çizimi sun.
   - **Yüzen Navigasyon Kartı (Sol Üst):** Sıradaki dönüş manevraları, mesafe, varış süresi (ETA) ve tek dokunuşla `"Rotayı İptal Et"` butonu. Aktif rota yoksa kompakt `"Hedef Ara"` çubuğu.
   - **Yüzen Medya Oynatıcı Kartı (Alt):** Albüm kapağı, parça adı ve sanatçı (uzun metinlerde `TextOverflow.Ellipsis`), önceki / oynat-duraklat / sonraki ve arama butonları. Mevcut `MediaSession` varsa doğrudan ona bağla.
   - **İsteğe Bağlı Açılır Araç Bilgi Modalı ("Aracım Hakkında" / Hızlı Ayarlar):** Kapatılabilir (`X`) yüzen kart içinde araç modeli, menzil/şarj ve temel durum özeti.

3. **Alt Sabit Kontrol & Klima Dock'u (Tam Genişlik, 68dp–76dp Yükseklik):**
   - **Sol:** Araç ayarları ikonu, mevcut ana uygulamaya/diğer launcher'a dönüş butonu.
   - **Orta (Klima & Koltuk):** Sürücü ve yolcu sıcaklık kontrolleri (`-` / `20°` / `+` dokunma hedefleri en az `56dp`), fan hızı, ön/arka cam buğu çözme ve koltuk ısıtma kısayolları.
   - **Sağ:** Uygulama çekmecesi (App Drawer), müzik, telefon ve ses seviyesi kontrolleri.

---
### AŞAMA 3: TEKNİK, ERGONOMİK VE KALİTE KURALLARI
- **Çözünürlük & Taşma Koruması:** `BoxWithConstraints` ile `16:9` (1280x720) ve ultra geniş `8:3` (`1280x480`, `1920x720`) ekranlarda dikey taşma olmadan çalışmalı. `maxHeight <= 520.dp` durumunda kompakt padding, font ve dock yüksekliği otomatik devreye girmeli.
- **Dokunma Hedefleri & Okunabilirlik:** Tüm butonlar minimum `56dp`, ana aksiyonlar `64dp–72dp`. Minimum `14sp` etiketler, koyu katmanlı yüzeyler (`#0F1115`, `#181B22`, `#222630`) ve `1dp` yarı saydam kenarlıklar (`#1AFFFFFF`).
- **Gerçek Veri + Güvenli Fallback:** Projede bağlı olan gerçek veri akışlarını (`StateFlow`) doğrudan kullan; bağlı olmayan sensör/telemetri alanları için çökme yaratmayan temiz bir fallback/simülasyon katmanı (Interface + Mock/Real implementation) kur.
- **Performans & Yaşam Döngüsü:** Gereksiz recomposition'ı önle (`@Immutable` state modelleri, `remember`, `derivedStateOf`), konfigürasyon değişikliklerinde ve arka plana geçip dönüldüğünde durum kaybı olmasın.

---
### ÇIKTI VE DOĞRULAMA BEKLENTİSİ
1. Önce Aşama 1'deki **Sistem İnceleme Raporunu** sun ve entegrasyon planını netleştir.
2. Ardından tüm bileşenleri mevcut paket yapısına uygun dosyalara bölerek temiz, modüler Compose kodu olarak uygula.
3. Mevcut navigasyon grafiğine veya aktiviteye bu yeni kokpit arayüzünü açan bağlantıyı ekle ("Mevcut Uygulamama Dön" ve "Klasik/Tesla Görünüm Geçişi" dahil).
4. Son olarak projeyi derle (`./gradlew assembleDebug` veya ilgili build komutu), varsa derleme/lint hatalarını tamamen çöz ve değiştirilen tüm dosyalar ile test/doğrulama adımlarını özetle.