#!/usr/bin/env bash
# ============================================================================
# bivaydi premium — Oracle Cloud (x86_64, Ubuntu 22.04/24.04) derleme sunucusu
#   • JDK 17 + Android SDK (+ KVM varsa Android 12 emülatörü)
#   • Gradle 8.7, sıcak önbellek
#   • GitHub Actions self-hosted runner (etiket: oracle) — servis olarak
#   • Claude Code (tmux içinde çalıştırılır)
#   • Depo değişkeni BUILD_RUNNER → iş akışı bu sunucuda koşar
# Ön koşul: gh auth login yapılmış ve depo klonlanmış olmalı (README'deki adımlar).
# Kullanım:  bash tools/oracle/setup.sh
# ============================================================================
set -euo pipefail
REPO="king1123581321/bivaydi-premium"
SDK="$HOME/android-sdk"
log() { printf '\n\033[1;34m==> %s\033[0m\n' "$*"; }

[ "$(uname -m)" = "x86_64" ] || { echo "HATA: x86_64 sunucu gerekli. Android'in aapt2 aracı ARM Linux'ta çalışmaz (Ampere şekilleri uygun değil)."; exit 1; }
command -v gh >/dev/null && gh auth status >/dev/null 2>&1 || { echo "HATA: önce 'gh auth login' çalıştırın."; exit 1; }

log "Sistem paketleri"
sudo apt-get update -y -qq
sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq openjdk-17-jdk-headless unzip zip git curl jq tmux \
  libpulse0 libgl1 libnss3 libxcomposite1 libxcursor1 libxi6 libxtst6 libxdamage1 libxrandr2 libdrm2 libgbm1 >/dev/null
sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq libasound2t64 >/dev/null 2>&1 || sudo apt-get install -y -qq libasound2 >/dev/null 2>&1 || true
if ! command -v node >/dev/null; then
  curl -fsSL https://deb.nodesource.com/setup_22.x | sudo -E bash - >/dev/null && sudo apt-get install -y -qq nodejs >/dev/null
fi

# Düşük RAM'de Gradle için takas alanı
MEM_GB=$(awk '/MemTotal/ {printf "%d", $2/1024/1024}' /proc/meminfo)
if [ "$MEM_GB" -lt 12 ] && ! swapon --show | grep -q .; then
  log "Takas alanı (8 GB) — RAM ${MEM_GB} GB"
  sudo fallocate -l 8G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile >/dev/null && sudo swapon /swapfile
  echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab >/dev/null
fi

log "Android SDK"
if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
  mkdir -p "$SDK/cmdline-tools"
  curl -fsSLo /tmp/clt.zip https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
  rm -rf /tmp/clt && unzip -q /tmp/clt.zip -d /tmp/clt && mv /tmp/clt/cmdline-tools "$SDK/cmdline-tools/latest"
fi
export ANDROID_HOME="$SDK" ANDROID_SDK_ROOT="$SDK"
export PATH="$SDK/cmdline-tools/latest/bin:$SDK/platform-tools:$SDK/emulator:$PATH"
yes | sdkmanager --licenses >/dev/null || true
sdkmanager --install "platform-tools" "platforms;android-34" "build-tools;34.0.0" >/dev/null

KVM=no
if [ -e /dev/kvm ]; then
  KVM=yes
  log "KVM var → Android 12 emülatörü (ekran görüntüleri ve test için)"
  sudo usermod -aG kvm "$USER" || true
  sudo chmod 666 /dev/kvm || true
  sdkmanager --install "emulator" "system-images;android-31;google_apis;x86_64" >/dev/null
  echo no | avdmanager create avd -n dilink -k "system-images;android-31;google_apis;x86_64" -d pixel_c --force >/dev/null
else
  echo "Not: /dev/kvm yok → emülatör kurulmadı (ekran görüntüleri GitHub'ın makinesinde alınır). Bare-metal ya da iç içe sanallaştırma destekli şekil seçilirse betiği yeniden çalıştırın."
fi

log "Gradle 8.7"
if [ ! -x /opt/gradle-8.7/bin/gradle ]; then
  curl -fsSLo /tmp/gradle.zip https://services.gradle.org/distributions/gradle-8.7-bin.zip
  sudo unzip -q -o /tmp/gradle.zip -d /opt
fi
sudo ln -sf /opt/gradle-8.7/bin/gradle /usr/local/bin/gradle
mkdir -p ~/.gradle
grep -q "org.gradle.caching" ~/.gradle/gradle.properties 2>/dev/null || cat >> ~/.gradle/gradle.properties <<PROPS
org.gradle.daemon=true
org.gradle.caching=true
org.gradle.parallel=true
org.gradle.jvmargs=-Xmx$(( MEM_GB > 8 ? 6 : 3 ))g -XX:+UseParallelGC
PROPS

# Kalıcı ortam değişkenleri
grep -q ANDROID_HOME ~/.bashrc || cat >> ~/.bashrc <<RC
export ANDROID_HOME=$SDK
export ANDROID_SDK_ROOT=$SDK
export JAVA_HOME=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
export PATH=\$HOME/.local/bin:$SDK/cmdline-tools/latest/bin:$SDK/platform-tools:$SDK/emulator:\$PATH
RC

log "GitHub Actions runner (etiket: oracle)"
RUN_DIR="$HOME/actions-runner"
if [ ! -f "$RUN_DIR/.runner" ]; then
  mkdir -p "$RUN_DIR" && cd "$RUN_DIR"
  VER=$(curl -fsSL https://api.github.com/repos/actions/runner/releases/latest | jq -r .tag_name | sed 's/^v//')
  curl -fsSLo runner.tgz "https://github.com/actions/runner/releases/download/v${VER}/actions-runner-linux-x64-${VER}.tar.gz"
  tar xzf runner.tgz && rm runner.tgz
  TOKEN=$(gh api -X POST "repos/$REPO/actions/runners/registration-token" -q .token)
  ./config.sh --url "https://github.com/$REPO" --token "$TOKEN" --name "oracle-$(hostname)" --labels "oracle" --unattended --replace
  cat > .env <<ENV
ANDROID_HOME=$SDK
ANDROID_SDK_ROOT=$SDK
JAVA_HOME=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
ENV
  sudo ./svc.sh install "$USER" >/dev/null && sudo ./svc.sh start >/dev/null
  cd - >/dev/null
else
  echo "Runner zaten kurulu."
fi

log "İş akışını bu sunucuya yönlendir"
gh variable set BUILD_RUNNER --repo "$REPO" --body '["self-hosted","oracle"]'
gh variable set ORACLE_KVM --repo "$REPO" --body "$KVM"

log "Claude Code"
command -v claude >/dev/null || curl -fsSL https://claude.ai/install.sh | bash

log "Gradle önbelleğini ısıt (ilk derleme)"
cd "$(git rev-parse --show-toplevel)"
export JAVA_HOME=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
gradle assembleRelease --no-configuration-cache -q || echo "İlk derleme başarısız; Claude Code ile birlikte bakılabilir."

cat <<DONE

✅ Kurulum tamam.
  • GitHub iş akışı artık bu sunucuda koşar (geri almak için: gh variable delete BUILD_RUNNER)
  • Emülatör: $KVM
  • Claude Code'u başlatmak için:
        tmux new -A -s claude
        cd ~/bivaydi-premium && claude
    (İlk açılışta giriş bağlantısını telefon tarayıcısında açın. Bağlantı kopsa da tmux oturumu sürer:
     tekrar bağlanınca 'tmux attach -t claude'.)
DONE
