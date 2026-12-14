# Telefon uygulaması — gizlilik ve güvenlik notu (2026-12)

Kapsam: araç uygulaması (`app/.../link/`), bağlantı sunucusu (`server/link/`), telefon uygulaması (PWA `companion/web/`,
Android kabuğu `companion/android/`). Sunucu sahibin kendi Oracle sunucusudur; üçüncü taraf bulut hizmeti yoktur
(Web Push'ta tarayıcının kendi push hizmeti — Apple/Google/Mozilla — yalnız şifreli kısa bildirimi taşır).

## 1. Varlıklar

| Varlık | Nerede | Koruma |
|---|---|---|
| Canlı görüntü, iki yönlü ses | araç ↔ telefon (P2P) | WebRTC DTLS-SRTP; sunucudan geçmez, saklanmaz |
| Durum, konum, komutlar, olay görüntüleri | P2P veri kanalı (SCTP/DTLS) | aynı; sunucu görmez |
| Kısa olay metni ("Nöbetçi: Kişi · 22:14") | sunucu → telefon (WS / Web Push) | TLS; push yükü aes128gcm ile telefona şifreli |
| Araç jetonu | araç (uygulamaya özel tercihler) | ekranda/günlükte gösterilmez |
| Telefon jetonu | telefon (localStorage; iOS'ta ana ekran uygulamasına özel) | TLS dışına çıkmaz |
| `JWT_SECRET`, `TURN_SECRET`, VAPID özel anahtarı | yalnız sunucu dosyaları (0600) | depoya, CI günlüğüne girmez |

## 2. Tehdit modeli

| Tehdit | Önlem |
|---|---|
| Yabancının telefonu eşleştirmesi | 6 haneli kod yalnız araç ekranında; 5 dk geçerli, tek kullanımlık, araç başına tek etkin kod; IP başına 8 deneme/10 dk; tüm sunucuda 10 dk'da 60 hatalı denemede geçici kilit. Kodu görmek araca fiziksel erişim ister. |
| Çalınan / kaybolan telefon | Araç → Ayarlar → Telefon uygulaması → **Kaldır**: jeton kimliği (jti) iptal listesine girer, açık WS ve P2P oturum hemen kapanır. Telefon kendi de "eşleşmeyi kaldır" yapabilir. |
| Jeton sahteciliği | HS256 imza (`JWT_SECRET` ≥ 32 bayt, sabit zamanlı karşılaştırma), algoritma sabit, süre (2 yıl), kayıtlı jti eşleşmesi, iptal listesi. |
| Telefonun araca zararlı komut göndermesi | Kapalı beyaz liste (`PhoneCommandParser`): durum, kameralar, kamera başlat/durdur, anlık görüntü, nöbetçi aç/kapa, olaylar, olay görüntüsü, bas-konuş, dinle, klima, konum, yolculuklar. **Sürüş dinamiği komutu yoktur** (direksiyon, fren, gaz, vites, sürüş modu, rejenerasyon, ADAS, ham CAN); öyle bir ad açıklamalı retle döner ve günlüğe yazılır. Uygulama kurma, kabuk, dosya erişimi yok. |
| Uzaktan konfor kötüye kullanımı | Yalnız klima (aç/kapa, sıcaklık, A/C) — `ComfortOrigin.REMOTE` + `ComfortControlPolicy.REMOTE_ALLOWED`. Kilit, cam, sunroof, bagaj, ışık, koltuk uzaktan **hiç** yok. Araç uygulamasının ana anahtarı ("Araç konfor kontrolleri (deneysel)", varsayılan KAPALI) kapalıysa uzaktan da hiçbir şey gitmez; her komut araçta yeniden denetlenir, sıklık sınırına tabidir ve konfor günlüğüne "Telefon (uzak)" kaynağıyla yazılır. |
| Gizli izleme / dinleme | Uzak oturum açıkken araç ekranında her yerleşimde görünür mavi rozet: "Telefon bağlı · kamera izleniyor · mikrofon açık". Araç mikrofonu ve hoparlörü varsayılan sessiz; ses yalnız doğrulanmış **P + duruşta** ve uzak oturum/nöbetçi açıkken; P'den çıkılınca kendiliğinden kapanır ("Tüm sürüş kilitlerini kaldır" bunu etkilemez). |
| Sürücünün dikkati | Telefona giden görüntü araç ekranında gösterilmez (video-P kuralı araç ekranı içindir). Uzak oturum araç ekranını değiştirmez. |
| Kameranın ekrandaki görünümden çalınması | Tek oturum kuralı: AR / 360° / kör nokta kamerayı kullanıyorsa uzak istek reddedilir. Nöbetçi/dashcam'in ekransız oturumu devralınırsa kayıt aynı kamerada sürer (`forceRecord`), izleme bitince koordinatör kendi oturumunu yeniden açar. |
| Kötü niyetli/ele geçirilmiş sunucu | Sunucu sahibe aittir ve güvenilir kabul edilir. Sunucu SDP'yi değiştirebileceğinden ortadaki-adam saldırısı yapabilir (DTLS parmak izi sinyalle gelir); bu yüzden sunucu yalnız sahibin makinesinde, gizli değerler yalnız orada. İleri adım (yapılmadı): eşleştirmede araç kimlik anahtarı ile DTLS parmak izini imzalamak. |
| Sunucuya yük/SSRF | Tüm uçlarda IP/soket başına oran sınırı, 16 KB gövde ve 64 KB WS ileti sınırı, ileti şeması doğrulaması (yalnız `offer/answer/candidate/bye/restart` alanları), Web Push uç noktası yalnız bilinen push hizmetleri (Apple/Google/Mozilla/Microsoft), TURN'de özel ağ adreslerine aktarma yasak (`denied-peer-ip`), araç kaydı IP başına 3/saat ve en çok 3 araç (`ALLOW_CAR_REGISTRATION=false` ile kapatılabilir). |
| Yerel ağ / ağ dinleme | Sunucu yalnız HTTPS/WSS (Caddy, HSTS); uygulama adresi yalnız `https://` kabul eder. Medya DTLS-SRTP. |
| Telefonun kaybolan oturumu | Jeton telefonda; iOS'ta ana ekran uygulamasına özel depoda. Telefon kilidi telefonun sorumluluğundadır. |

## 3. Veri akışı

```
Araç (bivaydi)  ──WSS (sinyal, olay metni)──►  link sunucusu  ◄──WSS──  Telefon (PWA)
      │                                              │ Web Push (şifreli kısa metin)
      └────────── WebRTC P2P: DTLS-SRTP (video/ses) + SCTP (durum/komut) ──────────┘
                  (NAT engellerse coturn aktarır; şifreyi çözemez)
```

## 4. Sunucuda tutulanlar

`state.json`: araç kimliği + adı + jti, telefon kimliği + adı + jti + son görülme + push aboneliği (uç nokta ve
anahtarlar), iptal edilen jti listesi (en çok 5000). Konum, görüntü, ses, durum, komut **yok**. Günlükte yalnız
"telefon eşleşti / eşleşme iptal edildi" ve kimlikler; jeton yok, IP adresi Caddy erişim günlüğünde (5 MB × 3 döner).

## 5. Bilinen sınırlar

- Araç tarafı Android SDK olmadan yazıldı; ilk CI derlemesi ve araçta deneme gerekir (DiLink'te Camera2'nin
  çevre kameralarını üçüncü taraf uygulamaya verip vermediği araca bağlıdır; vermezse kamera listesi boş/"görüntü gelmiyor").
- iOS'ta PWA arka plandayken WebRTC/WS askıya alınır; bildirimler Web Push ile gelir, uygulama öne gelince yeniden bağlanır.
- Android WebView kabuğunda Web Push yoktur (Chrome/TWA kipinde vardır); WebView kipinde bildirim uygulama açıkken gelir.
