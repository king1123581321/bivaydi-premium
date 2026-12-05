#!/usr/bin/env bash
# bivaydi premium — uygulama içi güncelleme sunucusu (Oracle sunucusunda, sahibi tarafından BİR KEZ elle çalıştırılır).
# Ne yapar:
#   1) ~/bivaydi-updates/<rastgele-anahtar>/ klasörünü oluşturur (adres tahmin edilemez; kök dizin listelenmez).
#   2) Bu klasörü 8787 portundan sunan küçük bir systemd hizmeti kurar (python3 http.server, yalnız okuma).
#   3) Sunucunun güvenlik duvarında (iptables) 8787'yi açar.
#   4) CI'ın kullanacağı adresi ~/.config/bivaydi/update_url ve klasörü update_dir dosyalarına yazar.
# Ayrıca Oracle Cloud konsolunda VCN güvenlik listesine 8787/TCP giriş kuralı eklemeniz gerekir (betik sonunda yazar).
set -euo pipefail
PORT=8787
CFG="$HOME/.config/bivaydi"; mkdir -p "$CFG"
ROOT="$HOME/bivaydi-updates"; mkdir -p "$ROOT"
[ -f "$ROOT/index.html" ] || echo "ok" > "$ROOT/index.html"
if [ -s "$CFG/update_dir" ]; then D=$(cat "$CFG/update_dir"); else
  TOKEN=$(head -c 64 /dev/urandom | sha256sum | cut -c1-24)
  D="$ROOT/$TOKEN"; echo "$D" > "$CFG/update_dir"
fi
mkdir -p "$D"; chmod 700 "$CFG"
IP=$(curl -fsS --max-time 5 https://api.ipify.org || hostname -I | awk '{print $1}')
echo "http://$IP:$PORT/$(basename "$D")/" > "$CFG/update_url"

sudo tee /etc/systemd/system/bivaydi-updates.service >/dev/null <<EOF
[Unit]
Description=bivaydi premium guncelleme sunucusu (salt okunur)
After=network-online.target
[Service]
User=$(id -un)
ExecStart=/usr/bin/python3 -m http.server $PORT --bind 0.0.0.0 --directory $ROOT
Restart=always
[Install]
WantedBy=multi-user.target
EOF
sudo systemctl daemon-reload
sudo systemctl enable --now bivaydi-updates
sudo iptables -C INPUT -p tcp --dport $PORT -j ACCEPT 2>/dev/null || sudo iptables -I INPUT 5 -p tcp --dport $PORT -j ACCEPT
sudo netfilter-persistent save 2>/dev/null || true

echo
echo "Kuruldu. Güncelleme adresi: $(cat "$CFG/update_url")"
echo "SON ADIM (Oracle Cloud konsolu): Networking → Virtual cloud networks → VCN'iniz → Security Lists → Default →"
echo "  Add Ingress Rules: Source CIDR 0.0.0.0/0, IP Protocol TCP, Destination Port Range $PORT"
echo "Sonraki derlemeden itibaren uygulama bu adresten güncellenir."
