#!/usr/bin/env bash
# ============================================================================
# bivaydi premium — otonom geliştirme döngüsü (systemd zamanlayıcısı her 30 dk çağırır)
#   Telegram gelen kutusu → yönetici + uzman yapay zekalar → doğrulama → push → CI → APK Telegram'a
# Kullanım sınırı: önce abonelik (CLAUDE_CODE_OAUTH_TOKEN). Sınır dolarsa ANTHROPIC_API_KEY varsa
# günlük bütçe sınırıyla API'ye geçer; yoksa sınır sıfırlanana kadar bekler (sonraki turlar kendiliğinden dener).
# ============================================================================
set -uo pipefail
exec 9>/tmp/bivaydi-agents.lock; flock -n 9 || exit 0
set -a; source ~/.config/bivaydi/agents.env; set +a          # TELEGRAM_BOT_TOKEN, TELEGRAM_CHAT_ID, CLAUDE_CODE_OAUTH_TOKEN, [ANTHROPIC_API_KEY, DAILY_API_BUDGET_USD]
source ~/.bashrc >/dev/null 2>&1 || true
export PATH="$HOME/.local/bin:$PATH"
REPO_DIR=~/bivaydi-premium; BRANCH=claude/bivaydi-ultra; STATE=~/.local/state/bivaydi; mkdir -p "$STATE"
LOG="$STATE/run-$(date +%Y%m%d-%H%M).log"; exec >>"$LOG" 2>&1
cd "$REPO_DIR" || exit 1
TG="https://api.telegram.org/bot${TELEGRAM_BOT_TOKEN}"
say()  { curl -s -X POST "$TG/sendMessage" -d chat_id="$TELEGRAM_CHAT_ID" --data-urlencode text="$1" >/dev/null; }
send() { curl -s -F chat_id="$TELEGRAM_CHAT_ID" -F document=@"$1" -F caption="$2" "$TG/sendDocument" >/dev/null; }
photo(){ curl -s -F chat_id="$TELEGRAM_CHAT_ID" -F photo=@"$1" -F caption="$2" "$TG/sendPhoto" >/dev/null; }

# ---- 1) Telegram gelen kutusu: yalnız sahibin sohbetinden ----
OFF=$(cat "$STATE/tg_offset" 2>/dev/null || echo 0)
UPD=$(curl -s "$TG/getUpdates?offset=$OFF&timeout=0")
echo "$UPD" | jq -c '.result[]?' | while read -r u; do
  id=$(echo "$u" | jq -r .update_id); echo $((id+1)) > "$STATE/tg_offset"
  chat=$(echo "$u" | jq -r '.message.chat.id // empty'); txt=$(echo "$u" | jq -r '.message.text // empty')
  [ "$chat" = "$TELEGRAM_CHAT_ID" ] && [ -n "$txt" ] || continue
  case "$txt" in
    /dur*)   touch "$STATE/PAUSED"; say "⏸ Geliştirme durduruldu. /devam ile sürer." ;;
    /devam*) rm -f "$STATE/PAUSED"; say "▶️ Geliştirme sürüyor." ;;
    /durum*) say "Durum: $( [ -f "$STATE/PAUSED" ] && echo duraklatıldı || echo çalışıyor ). Son tur: $(tail -c 600 agents/CHANGELOG.md 2>/dev/null)" ;;
    /apk*)   touch "$STATE/SEND_APK" ;;
    *)       printf -- "- [ ] (Telegram, %s) %s\n" "$(date '+%d.%m %H:%M')" "$txt" >> agents/INBOX.md; say "📝 Not aldım, sıradaki turda işlenecek: $txt" ;;
  esac
done
[ -f "$STATE/PAUSED" ] && { echo "duraklatıldı"; exit 0; }

# ---- 2) Depoyu güncelle ----
git fetch -q origin "$BRANCH" && git checkout -q "$BRANCH" && git reset -q --hard "origin/$BRANCH" 2>/dev/null || true
# INBOX yerel dosya; reset'ten korumak için durumda tutulur
[ -s "$STATE/INBOX.keep" ] && cat "$STATE/INBOX.keep" >> agents/INBOX.md
cp agents/INBOX.md "$STATE/INBOX.keep"
BEFORE=$(git rev-parse HEAD)

# ---- 3) Yönetici yapay zeka ----
run_claude() {
  timeout 100m claude -p "$(cat agents/MANAGER_PROMPT.md)" \
    --permission-mode dontAsk --max-turns 250 --output-format json "$@" > "$STATE/last.json" 2>"$STATE/last.err"
}
unset ANTHROPIC_API_KEY_ACTIVE
API_KEY_SAVED="${ANTHROPIC_API_KEY:-}"; unset ANTHROPIC_API_KEY   # önce abonelik
run_claude; RC=$?
if grep -qiE "usage limit|rate limit|limit reached|quota|429|credit" "$STATE/last.err" "$STATE/last.json" 2>/dev/null; then
  SPENT=$(cat "$STATE/api_spent_$(date +%F)" 2>/dev/null || echo 0)
  if [ -n "$API_KEY_SAVED" ] && awk "BEGIN{exit !($SPENT < ${DAILY_API_BUDGET_USD:-5})}"; then
    say "⚡ Abonelik sınırı doldu; API anahtarıyla devam ediyorum (bugün harcanan ≈ \$$SPENT / \$${DAILY_API_BUDGET_USD:-5})."
    LEFT=$(awk "BEGIN{print ${DAILY_API_BUDGET_USD:-5} - $SPENT}")
    ANTHROPIC_API_KEY="$API_KEY_SAVED" CLAUDE_CODE_OAUTH_TOKEN="" run_claude --max-budget-usd "$LEFT"; RC=$?
    COST=$(jq -r '.total_cost_usd // 0' "$STATE/last.json" 2>/dev/null || echo 0)
    awk "BEGIN{print $SPENT + $COST}" > "$STATE/api_spent_$(date +%F)"
  else
    [ -f "$STATE/limit_notified_$(date +%F-%H)" ] || { say "⏳ Kullanım sınırı doldu; sınır sıfırlanınca kendiliğinden devam edeceğim."; touch "$STATE/limit_notified_$(date +%F-%H)"; }
    exit 0
  fi
fi
SUMMARY=$(jq -r '.result // empty' "$STATE/last.json" 2>/dev/null | head -c 3500)
rm -f "$STATE/INBOX.keep"

# ---- 4) Yeni commit varsa: push → CI (bu sunucudaki runner) → APK + ekran görüntüleri ----
AFTER=$(git rev-parse HEAD)
if [ "$AFTER" != "$BEFORE" ]; then
  git push -q origin "$BRANCH" || { say "❌ Push başarısız"; exit 1; }
  sleep 20
  RUN=$(gh run list -b "$BRANCH" -L 1 --json databaseId -q '.[0].databaseId')
  gh run watch "$RUN" --exit-status >/dev/null 2>&1; OK=$?
  if [ $OK -eq 0 ]; then
    rm -rf /tmp/apkb && git clone -q --depth 1 -b apk-builds "https://github.com/$(gh repo view --json nameWithOwner -q .nameWithOwner)" /tmp/apkb
    V=$(grep -o "versionName='[^']*'" /tmp/apkb/badging.txt | cut -d"'" -f2)
    send /tmp/apkb/bivaydi-premium-release.apk "bivaydi premium $V ✅ imza v1+v2, targetSdk 31

$SUMMARY"
    rm -rf /tmp/scr && git clone -q --depth 1 -b screens "https://github.com/$(gh repo view --json nameWithOwner -q .nameWithOwner)" /tmp/scr 2>/dev/null \
      && for f in /tmp/scr/01-*.png /tmp/scr/06-*.png /tmp/scr/13-*.png; do [ -f "$f" ] && photo "$f" "$(basename "$f" .png)"; done
    echo "CI başarılı: $V" > agents/LAST_RESULT.md
  else
    gh run view "$RUN" --log-failed 2>/dev/null | grep -E "e: |error:|HATA|FAILED" | head -40 > agents/LAST_RESULT.md
    say "⚠️ Derleme hattı başarısız oldu; sıradaki turda yönetici düzeltecek.
$(head -c 800 agents/LAST_RESULT.md)"
  fi
  git add agents/LAST_RESULT.md && git commit -qm "agents: son sonuç [skip ci]" && git push -q origin "$BRANCH" || true
elif [ -f "$STATE/SEND_APK" ]; then
  rm -f "$STATE/SEND_APK"
  rm -rf /tmp/apkb && git clone -q --depth 1 -b apk-builds "https://github.com/$(gh repo view --json nameWithOwner -q .nameWithOwner)" /tmp/apkb && send /tmp/apkb/bivaydi-premium-release.apk "Son sürüm"
else
  [ -n "$SUMMARY" ] && say "ℹ️ Bu turda değişiklik yok.
$SUMMARY"
fi
find "$STATE" -name 'run-*.log' -mtime +7 -delete
