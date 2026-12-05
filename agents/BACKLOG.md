# İş listesi (yönetici yapay zeka günceller)

## 3D araç (vehicle-3d)
- [x] 3D araç görünmüyordu: kuantize modelde kutu ham int16 birimindeydi; kuantizasyon kapatıldı, araç görünüyor.
- [ ] Araç sahnesine stüdyo zemini yansıması ve yumuşak gölge; yavaş otomatik dönüş (parmakla döndürülebilir kalsın).
- [ ] Boya rengi seçimi gerçekten modele uygulanıyor mu doğrula (malzeme adları "BYD_Song_Plus_Car_Paint_*").

## Arayüz (ui-designer)
- [ ] Ana ekran Stüdyo: araç alanı boş kalırsa dolgu; menzil yokken "—" yerine şık "Araç verisi bekleniyor" yerleşimi.
- [ ] Yatay 1920×1080 ve dikey 1080×1920 için tüm sekmelerde taşma/kırpılma taraması ve düzeltme.
- [ ] Dock: aktif sekme animasyonu, dokunma geri bildirimi (ölçek), simgeler SF Symbols benzeri ince çizgi stilinde.
- [ ] Gece/gündüz geçişinde yumuşak animasyon.

## Navigasyon / AR (navigation-ar)
- [ ] Harita panellerinde karoların yüklendiğini ekran görüntüsüyle doğrula (CARTO); yüklenmiyorsa düzelt.
- [x] "Rota hesaplanıyor…" durumunun takılı kalması (rota varken) hatası.
- [ ] Arama kutusu: Nominatim ile adres arama sonuçları listesi Apple Haritalar tarzında.

## Gösterge / HUD (cluster-hud)
- [ ] 4 tasarımın gündüz görünümlerini gözden geçir, kontrastı artır.
- [ ] Gösterge önizlemesinde canlı geçiş animasyonu (tasarım değişince).

## Medya / CarPlay (media-carplay)
- [ ] Şimdi Çalınıyor kartında kapak renginden dinamik arka plan.
- [ ] CarPlay sekmesinde DiPlay durumu için daha net görsel durum (bağlı/hazır/yok).

## Kalite (qa-release)
- [ ] Her turda tüm ekranların görüntüsünü al, bozuk olanları listeye ekle.

## Emsal incelemesi (2026-12-05)
- [x] OverDrive (MIT): yerel launcher API'si ile gerçek araç verisi (salt okuma) bağlandı.
- [x] DiPlay (GPL-3, kod kopyalanmaz): belgelenmiş EMBED_MAP protokolüyle canlı CarPlay haritası göstergede.
- [ ] DiPlay docs/BYD_NAVIGATION.md: doğrulanmış BYD HUD extra anahtarlarını oku; doğrulanmışsa HUD yayınını aç.

## Sürüş güvenliği (speed-safety)
- [x] Hız kamerası uyarısı (OSM), göstergede + sesli.
- [ ] Ortalama hız koridoru (OSM enforcement=average_speed) başlangıç/bitiş ve ortalama hız.
- [ ] Kamera uyarısını AR ekranına ve harita paneline de ekle.

## Enerji ve menzil (energy-range)
- [~] Kişisel menzil: veri katmanı hazır (ConsumptionTracker, personalRangeKm); arayüzde gösterim bekliyor.
- [ ] Eğim göstergesi (yokuş yukarı/aşağı %), güvenilmezse gizle.
- [ ] Şarj oturumu kaydı (başlangıç/bitiş SoC, eklenen kWh, süre).

## Kör nokta kamerası (blindspot-camera)
- [ ] Camera2 kamera listesini tanılama ekranında göster; DiLink 5 sol/sağ kamera eşlemesini kullanıcıya seçtir.
- [ ] Sinyal verince göstergede yuvarlak kamera penceresi (SealNav/Yoldaş tarzı), orta ekranda seçenek.

## Araç verisi (vehicle-data)
- [ ] OverDrive'dan sinyal, kapı/kilit durumu, lastik sıcaklığı, 12 V'yi salt okunur ekle.
- [ ] CarPlay sekmesinde DiPlay canlı harita durumu (bağlı / paylaşım kapalı / kurulu değil).

## Sürüş asistanı uyarıları (driver-assist) — yalnız uyarı, araç komutu yok
- [x] Şerit dışına çıkma uyarısı (varsayılan kapalı; sinyal kaynağı gerekli → vehicle-data: OverDrive sinyal alanı).
- [x] Takip mesafesi uyarısı (zaman aralığı < 1 sn, ≥ 30 km/s).
- [ ] Öndeki araç kalktı bildirimi (dururken).
- [ ] Kör nokta uyarısı (blindspot-camera ile).

## Arayüz (ui-designer) — 3D kaldırıldı
- [ ] Araç görseli yerine bilgi: ana ekran düzenlerindeki ve Araç sekmesindeki boşalan alanları Apple tarzı bilgi kartlarıyla doldur (menzil/kişisel menzil, sonraki dönüş, hava, şarj). 3D geri eklenmez.
- [ ] Gösterge (BYD penceresi) görünümünü araç fotoğraflarına göre iyileştir: güvenli orta alan (genişlik %35–64, yükseklik %16–75).
