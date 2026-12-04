#!/usr/bin/env bash
# Otonom ajan sistemini kurar: gizli bilgiler (yalnız bu sunucuda, chmod 600) + systemd zamanlayıcısı (30 dk).
set -euo pipefail
mkdir -p ~/.config/bivaydi && chmod 700 ~/.config/bivaydi
ENV=~/.config/bivaydi/agents.env
echo "== bivaydi otonom geliştirme kurulumu =="
read -rsp "Telegram bot token'ı (BotFather'dan; görünmez): " TGT; echo
echo "Şimdi Telegram'da botunuza herhangi bir mesaj gönderin (ör. 'merhaba'), sonra Enter'a basın."; read -r _
CHAT=$(curl -s "https://api.telegram.org/bot$TGT/getUpdates" | jq -r '[.result[].message.chat.id // empty] | last // empty')
[ -n "$CHAT" ] || { echo "Sohbet kimliği bulunamadı. Bota mesaj gönderip tekrar deneyin."; exit 1; }
echo "Sohbet kimliği: $CHAT"
echo
echo "Claude aboneliği için uzun ömürlü token: yeni bir terminalde 'claude setup-token' çalıştırıp çıkan token'ı buraya yapıştırın."
read -rsp "CLAUDE_CODE_OAUTH_TOKEN (görünmez): " OAT; echo
echo
echo "İsteğe bağlı: abonelik sınırı dolunca kesintisiz sürmesi için Anthropic API anahtarı (ücretli, günlük bütçe sınırlı). Boş geçebilirsiniz."
read -rsp "ANTHROPIC_API_KEY (boş = yok): " AK; echo
BUD=5; [ -n "$AK" ] && { read -rp "Günlük API bütçesi USD [5]: " B; BUD=${B:-5}; }
umask 077
cat > "$ENV" <<E
TELEGRAM_BOT_TOKEN=$TGT
TELEGRAM_CHAT_ID=$CHAT
CLAUDE_CODE_OAUTH_TOKEN=$OAT
ANTHROPIC_API_KEY=$AK
DAILY_API_BUDGET_USD=$BUD
E
chmod 600 "$ENV"
# Telegram'dan son mesaj ofsetini atla (kurulum mesajı iş olarak alınmasın)
mkdir -p ~/.local/state/bivaydi
LAST=$(curl -s "https://api.telegram.org/bot$TGT/getUpdates" | jq -r '[.result[].update_id] | max // 0'); echo $((LAST+1)) > ~/.local/state/bivaydi/tg_offset

sudo tee /etc/systemd/system/bivaydi-agents.service >/dev/null <<S
[Unit]
Description=bivaydi premium otonom geliştirme turu
After=network-online.target
[Service]
Type=oneshot
User=$USER
WorkingDirectory=$HOME/bivaydi-premium
ExecStart=/usr/bin/bash $HOME/bivaydi-premium/agents/orchestrator.sh
TimeoutStartSec=3h
S
sudo tee /etc/systemd/system/bivaydi-agents.timer >/dev/null <<T
[Unit]
Description=bivaydi premium otonom geliştirme (30 dk)
[Timer]
OnBootSec=3min
OnUnitActiveSec=30min
Persistent=true
[Install]
WantedBy=timers.target
T
# Telegram komutlarına hızlı yanıt: 1 dk'lık hafif yoklama (yalnız gelen kutusu)
sudo systemctl daemon-reload
sudo systemctl enable --now bivaydi-agents.timer
curl -s -X POST "https://api.telegram.org/bot$TGT/sendMessage" -d chat_id="$CHAT" --data-urlencode text="✅ bivaydi otonom geliştirme sistemi kuruldu.
Komutlar: /durum · /dur · /devam · /apk
Herhangi bir mesaj = yeni istek (iş listesine eklenir).
İlk tur 3 dk içinde başlar; her yeni APK buraya gelir." >/dev/null
echo "Kuruldu. İlk tur birkaç dakika içinde başlar. Günlükler: ~/.local/state/bivaydi/"
