# Müzik uygulaması — inceleme notu ve bivaydi tasarımı (Aralık 2026)

Amaç: araçta **tek** müzik yeri: yerel dosyalar (USB dahil), Spotify ve YouTube Music. Apple Music, Spotify ve
YouTube Music'in araç/geniş ekran düzenleri incelendi; aşağıdaki bivaydi tasarımı onlardan **ilke** alır —
logo, simge, görsel, renk kimliği ya da metin kopyalanmaz. Belirteçler `AppleDesign.kt` (`Space`, `Radius`,
`TypeScale`, `Motion`, `glass(level)`, `styledButton`); başka sabit serpiştirilmez.

## 1. İnceleme (kısa)

| Konu | Apple Music (CarPlay / iPad yatay) | Spotify (Car View / tablet) | YouTube Music (Android Auto / tablet) |
|---|---|---|---|
| Geniş ekran düzeni | Sol kenar çubuğu (Dinle, Göz At, Kitaplık, Ara) + içerik ızgarası; Şimdi Çalınıyor tam sayfa | Sol kenar çubuğu (Ana Sayfa, Ara, Kitaplığın) + sağda "Şimdi çalınıyor" paneli | Alt/sol sekme (Ana Sayfa, Keşfet, Kitaplık) + üstte arama; Auto'da liste odaklı |
| Ana sayfa | Büyük kapak rafları ("Son çalınanlar", öneri istasyonları) | Selamlama + 6–8'lik hızlı ızgara (son çalınanlar) + yatay raflar | "Hızlı seçimler" (liste) + karışık raflar |
| Kitaplık | Kategori listesi: Çalma Listeleri, Sanatçılar, Albümler, Şarkılar, İndirilenler | Filtre çipleri (Çalma listeleri / Albümler / Sanatçılar) + sıralama | Çip filtreleri + "Beğenilen müzikler" |
| Ara | Tek alan; sonuçlar türe göre segmentli (Apple Music / Kitaplığınız) | Tek alan; sonuçlar tür çipleri | Tek alan + sesli arama; şarkı/video ayrımı |
| Şimdi Çalınıyor | Kapak büyük, zemin kapaktan türeyen akışkan renk; altında başlık, ilerleme, 3 büyük tuş; sözler/kuyruk alt düğmeleri | Kapak + kapaktan türeyen düz renk zemin; karıştır/tekrar yanlarda; kuyruk ve "Sözler" kartı aşağı kaydırınca | Kapak/video geçişi; "Sıradaki · Sözler · İlgili" sekmeleri |
| Sözler | Satır satır senkron, etkin satır büyük ve parlak, geçmiş satırlar soluk; dokununca o ana atlar | Senkron, kapak renginde kart | Çoğunlukla düz metin, bazen senkron |
| Kuyruk | "Sıradaki" + sürükle-bırak; karıştır/tekrar burada | "Sırada" + "Sonraki: çalma listesinden" | "Sıradaki" listesi, otomatik oynatma |
| Araç kipi | CarPlay: sade liste + büyük dokunma hedefleri, kaydırma sınırlı | Car View: yalnız kapak + 3 dev tuş | Auto: listeler kısaltılır, video yok |

Ortak dersler: (1) solda kalıcı gezinme, (2) Şimdi Çalınıyor'da kapaktan türeyen zemin rengi ve tek odak,
(3) sözler/kuyruk aynı sayfada sekme, (4) sürüşte içerik azalır, tuşlar büyür, (5) arama kaynağa göre ayrılır.

## 2. bivaydi Müzik — tasarım

### Gezinme (sol ray, `Thick` cam, `Radius.Panel`)
`Ana Sayfa · Ara · Kitaplık · Kaynaklar` — simge + etiket, satır ≥64dp. Rayın altında **mini oynatıcı** kapsülü
(kapak 48dp, başlık, Oynat 64dp); dokununca Medya'nın "Şimdi Çalınıyor" sekmesi (birleşik ekran).

### Ana Sayfa
Üstte kaynak durumu çipleri (Yerel · Spotify · YT Music: bağlı / kurulum gerekli). Raflar:
**Son çalınanlar** (yatay, 160dp kapak), **Sık çalınanlar** (6'lı hızlı ızgara, satır 72dp), **Albümler** (raf).
Kitaplık boşsa anlamlı boş durum: "Bu araçta müzik bulunamadı — USB bellek takın ya da Kaynaklar'dan Spotify/YT Music".

### Kitaplık
Üstte segment: `Şarkılar · Albümler · Sanatçılar · Klasörler · Listeler`. Albüm ızgarası (`Radius.Card` kapak),
listeler 72dp satır. Klasörler birim (Dahili / USB) + göreli yol. "Tümünü karıştır" birincil düğme.

### Ara
Kapsül arama alanı + mikrofon (sistem konuşma tanıma, tr-TR, çevrimdışı tercih). Sekmeler:
`Kitaplık · Spotify · YT Music`. Spotify: Web API bağlıysa sonuç listesi, değilse "Spotify'da ara" (uygulama
derin bağlantısı). YT Music: her zaman "YT Music'te ara" (uygulama kuruluysa uygulamada, değilse Medya'daki web
sayfasında `music.youtube.com/search?q=`).

### Kaynaklar
- **Yerel**: izin durumu + "İzin ver" / "Yeniden tara" / "Tüm dosyalara erişim (sözler için)".
- **Spotify**: kurulu mu, bildirim erişimi var mı (tam kontrol); Web API bölümü: Client ID girilmemişse adım adım
  kurulum kartı (developer.spotify.com → uygulama oluştur → Redirect URI `bivaydi://spotify` → Client ID'yi yapıştır).
  Anahtar/ID koda gömülmez; Client ID ve jetonlar yalnız cihazda (uygulamanın özel tercihleri).
- **YT Music**: uygulama kurulu mu; değilse uygulama içi web sayfası.

### Birleşik Şimdi Çalınıyor (Medya → "Şimdi Çalınıyor")
Hangi kaynak çalıyorsa aynı ekran: sol yarıda kapak (`Radius.Sheet`), sağda kaynak rozeti (Yerel / Spotify /
YT Music / uygulama adı), başlık `LargeTitle`, sanatçı · albüm `Title`, sürüklenebilir ilerleme, kontroller
**Karıştır 64 · Önceki 72 · Oynat 96 · Sonraki 72 · Tekrar 64**. Zemin: kapağın baskın renginden koyulaştırılmış
iki duraklı degrade (gece en çok %32 parlaklık — metin kontrastı ≥7:1). Sağ altta sekme: `Sıradaki · Sözler`
(sözler yalnız yerel parçada `.lrc` varsa; etkin satır büyük, dokununca o ana atlar).
Spotify/YT Music çalarken: kontroller o uygulamanın medya oturumuna (bildirim erişimi varsa) ya da medya tuşuna
gider; karıştır/tekrar/kuyruk/sözler o uygulamada (bilgi satırı ile "Uygulamada aç").

### Sürüş (sade kip)
Araç P'de değilken (ya da hız > 5 km/s; `DrivingSafetyPolicy`, "Tüm sürüş kilitleri" anahtarı geçerli):
Ana Sayfa yalnız 6 hızlı seçim + büyük mini oynatıcı; listeler ilk 12 öğe ("Tümü"ne basınca P'de); Şimdi
Çalınıyor'da sözler tek satır, kuyruk 5 öğe; geçişler `Motion.drive()`. Video hiçbir zaman yok (yerel kitaplık
yalnız ses koleksiyonu; YT Music web'de video öğeleri mevcut kuralla gizli).

## 3. Teknik özet
- Yerel çalma: Media3 ExoPlayer + `MusicService` (MediaSessionService). Platform medya oturumu → direksiyon
  tuşları, sistem medya alanı, bildirim ve aracın göstergesi bu oturumu görür; uygulama içi şeritler `NowPlaying`
  (yeni `LOCAL` kaynak) üzerinden. Kuyruk, karıştır/tekrar, kaldığı yerden devam, gapless (ExoPlayer çalma listesi).
  Ses dengesi eklenmez (sistemde var).
- İzin: `READ_EXTERNAL_STORAGE` (Android 13'e özel medya izinleri yok). `.lrc` okumak için isteğe bağlı
  "Tüm dosyalara erişim"; yoksa sözler sekmesi bunu açıklar.
- Spotify: yayın köprüsü (mevcut) + bildirim erişimiyle MediaController + `spotify:` derin bağlantıları +
  isteğe bağlı Web API (PKCE, yönlendirme `bivaydi://spotify` uygulama içi oturum penceresinde yakalanır).
- APK: yalnız `media3-session` eklendi (≈0,5 MB).
