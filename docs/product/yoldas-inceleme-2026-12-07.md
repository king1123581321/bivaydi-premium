# Rakip inceleme: Yoldaş (yoldas.io), 2026-12-07

Sahibi (Yasir) yoldas.io sitesinin ekran kaydını paylaştı ve bu özellikleri **bivaydi'nin kendi tasarım diliyle** yeniden kurmamızı istedi.
Yoldaş'ın adı, logosu, ekran düzeni, metinleri ve görselleri kopyalanmaz; yalnız özellik fikirleri alınır.

## Karar özeti (sahibin yanıtları, 2026-12-07)
- **3B araç görünümü eklenmez** ("araç görüntüsü olmasına gerek yok şimdilik"). Sahneler araçsız ya da basit 2B işaretle çizilir.
- **Ürün geliştirme yapay zekâsı her gün** araştırıp öneri sorar.

## Kapsam dışı
CLAUDE.md'deki "araca yazma komutu yok" kuralı nedeniyle şunlar yapılmaz:
- Klima, buz çözme, hava dolaşımı, cam, bagaj, sunroof.
- Kilit; telefon ya da anahtarla yaklaşınca aç/uzaklaşınca kilitle.
- Sürüş modu, rejenerasyon, fren hissi, güç modu, ortam ışığı.
- Aracı çalıştırma/durdurma, dış yaya uyarı sesi.

## Kapsamdaki özellikler ve sorumlu uzmanlar

| # | Özellik | Uzman |
|---|---------|-------|
| 1 | Widget ana ekranı: sürükle/boyutlandır ızgara, üst şerit (bilgi sola/sağa/kapalı), kendi alt çubuğun, 2'li/3'lü bölme, P/Sürüş/Şarj için ayrı düzen, son uygulamalar paneli, birimler, otomatik gece/gündüz | ui-designer |
| 2 | Kadran Atölyesi: bildirimsel (JSON) kadran tasarım dili. Akış: yapay zekâya tarif → JSON yapıştır → örnek sürüşte canlı önizleme → hata varsa yapay zekâya gönderilecek düzeltme metni → içe/dışa aktar, telefondan gönder (CarLink). Hazır tasarım galerisi | cluster-hud |
| 3 | Sürüş sahnesi (vites D): şeritler, çevredeki araçlar (otomobil/motosiklet/tır/yaya, kameradan), kör nokta kırmızısı, kar/yağmur modu. Aynı sahne kadranda da kullanılır | driver-assist |
| 4 | Dashcam + nöbetçi: klip uzunluğu (15 sn/1 dk/5 dk), sert frende otomatik koruma, elle işaretleme. Nöbetçi: kişi/hayvan/araç algılayınca kayıt + telefona bildirim (CarLink), güvenli yerlerde (ev/iş) çalışmaz. Kayıtlar görünür klasörde. Sinyal kamerası | vision-ai |
| 5 | Yol bilgisayarı: 0-100 ölçer, sürüş puanı (sert fren/hızlanma sayacı), eğim, araç SIM'inde kalan veri, şarj ve tüketim | energy-range |
| 6 | Otomasyonlar ve kısayollar: tetik (düğme, uygulama/araç açılışı, pil %100, saat+gün, konum gir/çık, vites P, hız/eğim/fren eşiği, okunan araç verisi, direksiyon tuşu okunabiliyorsa) + koşul + **yalnız uygulama içi eylemler**. Eylemler: ekran/düzen aç, bildirim, ses çal, medya, HTTP isteği, dashcam başlat/durdur. En çok 6 tetik, yeniden çalışma aralığı, günlük, şablonlar, "yapay zekâyla yaz" metin kiti | claude (genel) |
| 7 | Kabin ses paketleri: hızlanmaya göre değişen sentez motor sesi, yalnız araç içi medya sesinden. P'de deneme kaydırıcısı, ses düzeyi | media-carplay |

## SealNav (sealnav.com) ekran görüntüleri, 14:22
Sahibi ayrıca SealNav sitesinin 4 ekran görüntüsünü gönderdi. Kapsama eklenenler:

| # | Özellik | Uzman |
|---|---------|-------|
| 8 | Sinyal kamerası göstergede yuvarlak pencerede: yeşil çerçeve sinyalle birlikte yanıp söner, sinyal bitince kapanır. Orta ekran seçeneği, konum ve boyut ayarı var | blindspot-camera |
| 9 | Gösterge navigasyonu: sıradaki dönüş + mesafe + sokak, ardından gelen dönüş; ETA, kalan km ve varış saati; araçla birlikte dönen harita (mevcut BydClusterWindow iyileştirmesi) | cluster-hud |

Klima/koltuk/cam/bagaj/sunroof ("konfor kontrolleri") yine kapsam dışı. Telefondan canlı kamera ve park koruması (Guard) "sonraya kalanlar"a eklendi.

## Sonraya kalanlar (ürün YZ sahibine soracak)
- Telefon tamamlayıcı web uygulaması (salt okunur durum, nöbetçi olayları, telefondan kamera anlık görüntüsü; SealNav Guard benzeri).
- İmzalı kendini güncelleme ve test kanalı.
- 17 dil.
- Topluluk tasarım paylaşımı (sunucu gerekir).
