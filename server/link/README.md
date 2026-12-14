# bivaydi link — araç ↔ telefon bağlantı sunucusu

Sahibin Oracle sunucusunda çalışır. Üç parça (docker compose):

| Hizmet | Ne yapar | Port |
|---|---|---|
| **caddy** | Otomatik HTTPS (Let's Encrypt). Telefon uygulamasını (PWA, `companion/web`) sunar; `/api`, `/ws` isteklerini `link`'e iletir. | 80/tcp, 443/tcp (+443/udp HTTP/3) |
| **link** | Node.js 20, **bağımlılıksız**. WebSocket sinyalleşme (oda = araç kimliği), eşleştirme (6 haneli kod), imzalı jetonlar + iptal listesi, oran sınırlama, Web Push (VAPID). | yalnız iç ağ (8080) |
| **coturn** (isteğe bağlı) | TURN aktarma: araç ve telefon ikisi de mobil ağ/NAT arkasındayken. Kısa ömürlü REST kimlik bilgisi. | 3478/udp+tcp, 49152–49200/udp |

Sunucudan **yalnız sinyal (SDP/ICE) ve kısa olay metni** geçer. Görüntü, ses, durum ve komutlar araçla telefon arasında
WebRTC ile **doğrudan** (DTLS-SRTP, uçtan uca şifreli) akar; TURN kullanılsa bile coturn şifreyi çözemez.
Sunucuda görüntü/ses/konum **saklanmaz**. Ayrıntı: [`docs/companion-security.md`](../../docs/companion-security.md).

## 1. Oracle Cloud güvenlik listesi (bir kez, konsoldan)

Networking → Virtual cloud networks → VCN → Security Lists → Default → **Add Ingress Rules** (Source CIDR `0.0.0.0/0`):

| Protokol | Hedef port | Neden |
|---|---|---|
| TCP | `80` | Let's Encrypt doğrulaması + HTTPS'e yönlendirme |
| TCP | `443` | PWA, API, WebSocket |
| UDP | `443` | (isteğe bağlı) HTTP/3 |
| UDP | `3478` | STUN/TURN |
| TCP | `3478` | TURN (UDP'yi engelleyen ağlar) |
| UDP | `49152-49200` | TURN aktarma portları |

Sunucunun kendi `iptables` kurallarını `deploy.sh` açar (`sudo -n` gerekir; yoksa uyarı verir — o zaman elle:
`sudo iptables -I INPUT 5 -p udp --dport 3478 -j ACCEPT` vb. ve `sudo netfilter-persistent save`).

## 2. Docker (bir kez, sunucuda)

```bash
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker $USER
sudo systemctl restart 'actions.runner.*'   # çalıştırıcı servisi docker grubunu görsün
```

## 3. Dağıtım

GitHub → Actions → **"Bağlantı sunucusunu dağıt (bivaydi link)"** → Run workflow.

- `domain`: boş bırakılırsa `<genel-ip-tireli>.sslip.io` (ör. `141-147-1-2.sslip.io`) — alan adı gerekmez.
  Kendi alan adınız varsa A kaydını sunucuya yönlendirip buraya yazın (sonraki dağıtımlar hatırlar).
- `turn`: varsayılan açık (önerilir; mobil ağlarda doğrudan bağlantı çoğu zaman kurulamaz).

İş akışı yalnız elle tetiklenir ve yalnız kendi barındırılan çalıştırıcıda (`BUILD_RUNNER`) koşar. Elle de çalışır:

```bash
cd ~/bivaydi-premium && LINK_TURN=true bash server/link/deploy.sh
```

İlk dağıtımda üretilenler (yalnız sunucuda, depoya girmez):

| Dosya | İçerik |
|---|---|
| `~/.config/bivaydi/link/secrets.env` (0600) | `JWT_SECRET`, `TURN_SECRET` |
| `~/.local/share/bivaydi-link/vapid.json` (0600) | Web Push VAPID anahtar çifti (sunucu üretir) |
| `~/.local/share/bivaydi-link/state.json` (0600) | araçlar, eşleşmiş telefonlar, iptal edilen jeton kimlikleri, push abonelikleri |
| `~/.config/bivaydi/link/url` | `https://<alan adı>` (telefon APK'sı derlemede bunu önerir) |

Değerler hiçbir adımda yazdırılmaz. `secrets.env` silinirse yeni gizli değer üretilir ve **tüm jetonlar geçersiz olur**
(araç "Yeniden kaydol", telefonlar yeniden eşleşir).

## 4. Kullanım

1. Araç: Ayarlar → **Telefon uygulaması** → Sunucu adresi = `https://<alan adı>` → bağlantıyı aç.
   Araç ilk bağlantıda sunucuya kendini kaydeder (araç jetonu yalnız araçta saklanır).
2. Araç: **Telefon ekle** → ekranda 6 haneli kod + QR (5 dk geçerli, tek kullanımlık).
3. iPhone: Safari'de adresi açın → Paylaş → **Ana Ekrana Ekle** → uygulamayı ana ekrandan açıp kodu girin
   (iOS'ta ana ekran uygulamasının depolaması Safari'den ayrıdır; eşleşmeyi uygulama içinde yapın).
   Bildirimler: Ayarlar sekmesi → Bildirimler (iOS 16.4+).
4. Android: `apk-builds` dalındaki `bivaydi-companion.apk` (Chrome varsa Trusted Web Activity, yoksa WebView) ya da
   Chrome'da adres → "Uygulamayı yükle".

Kendi aracınızı kaydettikten sonra yabancı kayıtları kapatmak için sunucuda bir kez
`ALLOW_CAR_REGISTRATION=false bash server/link/deploy.sh` (seçim `~/.config/bivaydi/link/allow_registration`'da
hatırlanır; sonraki iş akışı dağıtımları da kapalı tutar). Varsayılan araç sınırı 3.

## 5. API (özet)

| Uç | Kimlik | Açıklama |
|---|---|---|
| `POST /api/car/register` | — (IP başına 3/saat) | `{name}` → `{carId, token}` |
| `POST /api/pair` | — (IP başına 8/10 dk + genel kilit) | `{code, name}` → `{token, phoneId, carId, carName}` |
| `GET /api/me` | Bearer | jeton doğrulama |
| `GET /api/ice` | Bearer | STUN/TURN listesi (TURN parolası 6 saat geçerli) |
| `POST /api/unpair` | telefon | eşleşmeyi kaldır (jeton iptal) |
| `GET /api/push/key`, `POST /api/push/subscribe`, `/unsubscribe`, `/test` | telefon | Web Push |
| `GET /.well-known/assetlinks.json` | — | Android TWA doğrulaması (imza parmak izi dağıtımda hesaplanır) |
| `WS /ws` | ilk ileti `{t:"auth", token}` | sinyal: `signal`, `ice`, `ping`; araç: `pair.begin`, `pair.cancel`, `phones.list`, `phone.revoke`, `event` |

## 6. Test

```bash
cd server/link && node --test test/*.test.js     # Node 20+ (uçtan uca test Node 22'nin yerleşik WebSocket'iyle)
```

## 7. Sorun giderme

- `docker compose logs -f caddy link coturn` (`~/bivaydi-link/app` içinde).
- Sertifika alınamıyor: 80/443 Oracle güvenlik listesinde açık mı; `curl -I http://<alan adı>`.
- Telefon "Doğrudan bağlantı kurulamadı": TURN açık mı, 3478/udp ve 49152–49200/udp açık mı.
- Yedek: `~/.local/share/bivaydi-link/` ve `~/.config/bivaydi/link/` (ikisi de gizli; başka yere kopyalamayın).
- Kaldırma: `cd ~/bivaydi-link/app && docker compose --profile turn down -v`.
