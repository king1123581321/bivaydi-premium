#!/usr/bin/env bash
# bivaydi link — Oracle sunucusunda dağıtım (deploy-link.yml çağırır; elle de çalışır: bash server/link/deploy.sh).
# Ne yapar:
#   1) Gizli değerleri (JWT_SECRET, TURN_SECRET) ilk dağıtımda ~/.config/bivaydi/link/secrets.env içinde üretir (0600).
#      Değerler hiçbir zaman yazdırılmaz, depoya girmez. VAPID anahtarını sunucu kendisi veri klasöründe üretir.
#   2) Alan adı: LINK_DOMAIN_INPUT > kayıtlı alan adı > "<genel-ip-tireli>.sslip.io".
#   3) Sunucu + PWA dosyalarını ~/bivaydi-link/ altına kopyalar, coturn yapılandırmasını yazar.
#   4) Sunucunun iptables güvenlik duvarında gerekli portları açar (Oracle Cloud güvenlik listesi ayrıca gerekir, README).
#   5) docker compose up -d --build; HTTPS sağlık denetimi.
# Ortam: LINK_DOMAIN_INPUT (isteğe bağlı), LINK_TURN=true|false, ANDROID_CERT_SHA256 (isteğe bağlı, TWA doğrulaması),
#        ALLOW_CAR_REGISTRATION=false (kendi aracınızı kaydettikten sonra; seçim hatırlanır).
set -euo pipefail

REPO_ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
LINK_HOME="${LINK_HOME:-$HOME/bivaydi-link}"
CFG="$HOME/.config/bivaydi/link"
DATA="$HOME/.local/share/bivaydi-link"
TURN="${LINK_TURN:-true}"
log() { printf '\n\033[1;34m==> %s\033[0m\n' "$*"; }
die() { echo "::error::$*"; echo "HATA: $*" >&2; exit 1; }

umask 077
mkdir -p "$CFG" "$DATA" "$LINK_HOME/private"
chmod 700 "$CFG" "$DATA" "$LINK_HOME/private"
umask 022

log "Docker"
if docker info >/dev/null 2>&1; then DOCKER=(docker)
elif sudo -n docker info >/dev/null 2>&1; then DOCKER=(sudo -n docker)
else die "Docker yok ya da erişilemiyor. Sunucuda bir kez: curl -fsSL https://get.docker.com | sudo sh && sudo usermod -aG docker \$USER && sudo systemctl restart actions.runner.* (README)"
fi
"${DOCKER[@]}" compose version >/dev/null 2>&1 || die "docker compose eklentisi yok (Docker Engine 20.10+ ve compose v2 gerekli)"

log "Adres"
PUBLIC_IP=$(curl -fsS --max-time 5 https://api.ipify.org 2>/dev/null || true)
[[ "$PUBLIC_IP" =~ ^[0-9]{1,3}(\.[0-9]{1,3}){3}$ ]] || die "Genel IP öğrenilemedi"
PRIVATE_IP=$(hostname -I | awk '{print $1}')
DOMAIN="$(echo "${LINK_DOMAIN_INPUT:-}" | tr '[:upper:]' '[:lower:]' | tr -d '[:space:]')"
[ -z "$DOMAIN" ] && [ -s "$CFG/domain" ] && DOMAIN=$(cat "$CFG/domain")
[ -z "$DOMAIN" ] && DOMAIN="${PUBLIC_IP//./-}.sslip.io"
[[ "$DOMAIN" =~ ^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$ ]] || die "Geçersiz alan adı: $DOMAIN"
echo "$DOMAIN" > "$CFG/domain"
echo "https://$DOMAIN" > "$CFG/url"
echo "Alan adı: $DOMAIN (genel IP $PUBLIC_IP)"

log "Gizli değerler (yalnız bu sunucuda)"
SECRETS="$CFG/secrets.env"
if [ ! -s "$SECRETS" ]; then
  ( umask 077
    { echo "JWT_SECRET=$(openssl rand -hex 32)"; echo "TURN_SECRET=$(openssl rand -hex 32)"; } > "$SECRETS" )
  echo "Üretildi: $SECRETS (0600)"
else
  echo "Mevcut: $SECRETS"
fi
chmod 600 "$SECRETS"
grep -q '^JWT_SECRET=.\{32,\}' "$SECRETS" || die "secrets.env içinde JWT_SECRET yok/kısa"

log "Dosyalar → $LINK_HOME"
rm -rf "$LINK_HOME/app.new" "$LINK_HOME/web.new"
mkdir -p "$LINK_HOME/app.new" "$LINK_HOME/web.new"
cp -r "$REPO_ROOT/server/link/src" "$REPO_ROOT/server/link/package.json" "$REPO_ROOT/server/link/Dockerfile" \
  "$REPO_ROOT/server/link/docker-compose.yml" "$REPO_ROOT/server/link/Caddyfile" "$LINK_HOME/app.new/"
cp -r "$REPO_ROOT/companion/web/." "$LINK_HOME/web.new/"
rm -rf "$LINK_HOME/app" "$LINK_HOME/web"
mv "$LINK_HOME/app.new" "$LINK_HOME/app"
mv "$LINK_HOME/web.new" "$LINK_HOME/web"

TURN_CONF="$LINK_HOME/private/turnserver.conf"
if [ "$TURN" = "true" ]; then
  log "coturn yapılandırması"
  TURN_SECRET=$(grep '^TURN_SECRET=' "$SECRETS" | cut -d= -f2-)
  [ -n "$TURN_SECRET" ] || die "secrets.env içinde TURN_SECRET yok"
  # Dosya 0644 ama 0700 klasörde: sunucudaki başka kullanıcılar okuyamaz, kapsayıcı (nobody) bağlanan dosyayı okur.
  cat > "$TURN_CONF" <<EOF
listening-port=3478
realm=$DOMAIN
server-name=$DOMAIN
external-ip=$PUBLIC_IP/$PRIVATE_IP
min-port=49152
max-port=49200
fingerprint
use-auth-secret
static-auth-secret=$TURN_SECRET
no-cli
no-tls
no-dtls
no-tcp-relay
no-multicast-peers
no-software-attribute
stale-nonce=600
user-quota=12
total-quota=60
denied-peer-ip=0.0.0.0-0.255.255.255
denied-peer-ip=10.0.0.0-10.255.255.255
denied-peer-ip=100.64.0.0-100.127.255.255
denied-peer-ip=127.0.0.0-127.255.255.255
denied-peer-ip=169.254.0.0-169.254.255.255
denied-peer-ip=172.16.0.0-172.31.255.255
denied-peer-ip=192.0.0.0-192.0.0.255
denied-peer-ip=192.168.0.0-192.168.255.255
denied-peer-ip=198.18.0.0-198.19.255.255
denied-peer-ip=::1
log-file=stdout
simple-log
EOF
  unset TURN_SECRET
  chmod 644 "$TURN_CONF"
else
  rm -f "$TURN_CONF"; : > "$TURN_CONF"
fi

# Yeni araç kaydı (kalıcı seçim): ALLOW_CAR_REGISTRATION=false ile bir kez çalıştırınca hatırlanır.
ALLOW_REG="${ALLOW_CAR_REGISTRATION:-$(cat "$CFG/allow_registration" 2>/dev/null || echo true)}"
[ "$ALLOW_REG" = "false" ] || ALLOW_REG=true
echo "$ALLOW_REG" > "$CFG/allow_registration"

cat > "$LINK_HOME/app/.env" <<EOF
LINK_DOMAIN=$DOMAIN
LINK_UID=$(id -u)
LINK_GID=$(id -g)
LINK_DATA=$DATA
LINK_WEB=$LINK_HOME/web
LINK_SECRETS=$SECRETS
LINK_TURN_CONF=$TURN_CONF
TURN_ENABLED=$TURN
ALLOW_CAR_REGISTRATION=$ALLOW_REG
ANDROID_CERT_SHA256=${ANDROID_CERT_SHA256:-}
EOF

log "Güvenlik duvarı (sunucu iptables)"
open_port() {
  sudo -n iptables -C INPUT -p "$1" --dport "$2" -j ACCEPT 2>/dev/null \
    || sudo -n iptables -I INPUT 5 -p "$1" --dport "$2" -j ACCEPT 2>/dev/null \
    || { echo "::warning::iptables kuralı eklenemedi ($1 $2); sudo izni yoksa elle ekleyin (README)"; return 0; }
}
open_port tcp 80; open_port tcp 443; open_port udp 443
if [ "$TURN" = "true" ]; then open_port udp 3478; open_port tcp 3478; open_port udp 49152:49200; fi
sudo -n netfilter-persistent save >/dev/null 2>&1 || true

log "docker compose up"
cd "$LINK_HOME/app"
if [ "$TURN" = "true" ]; then
  "${DOCKER[@]}" compose --profile turn up -d --build --remove-orphans
else
  "${DOCKER[@]}" compose --profile turn rm -sf coturn >/dev/null 2>&1 || true
  "${DOCKER[@]}" compose up -d --build --remove-orphans
fi
"${DOCKER[@]}" image prune -f >/dev/null 2>&1 || true

log "Sağlık denetimi (ilk dağıtımda sertifika alınması 1-2 dk sürebilir)"
ok=no
for i in $(seq 1 24); do
  if curl -fsS --max-time 5 "https://$DOMAIN/api/health" >/dev/null 2>&1; then ok=yes; break; fi
  sleep 5
done
if [ "$ok" = yes ]; then
  echo "Hazır: https://$DOMAIN"
else
  echo "::warning::https://$DOMAIN henüz yanıt vermiyor. Oracle Cloud güvenlik listesinde 80/443 açık mı? (README) Kayıtlar: docker compose logs caddy"
  "${DOCKER[@]}" compose logs --tail 30 caddy link || true
fi

cat <<DONE

Bağlantı sunucusu: https://$DOMAIN
  • Araçta: Ayarlar → Telefon uygulaması → Sunucu adresi = https://$DOMAIN
  • iPhone: Safari'de https://$DOMAIN → Paylaş → Ana Ekrana Ekle → uygulamayı açıp araçtaki 6 haneli kodu girin
  • Android: bivaydi-companion.apk (apk-builds dalı) ya da Chrome'da aynı adres → Uygulamayı yükle
  • TURN: $TURN
DONE
