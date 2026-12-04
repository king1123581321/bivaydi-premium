#!/usr/bin/env bash
# Emülatörde ekran görüntüsü: agents/shot.sh all | home | cluster | ar | carplay | vehicle | media | hud | navigation
set -u
WHAT=${1:-all}; OUT=${2:-/tmp/shots}; mkdir -p "$OUT"
if ! adb get-state >/dev/null 2>&1; then
  (emulator -avd dilink -no-window -no-audio -gpu swiftshader_indirect -no-snapshot-save -camera-back none >/tmp/emu.log 2>&1 &)
  adb wait-for-device; until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 2; done; sleep 20
fi
gradle -q assembleRelease -PextraAbi=x86_64 >/dev/null
if [ "$WHAT" = all ]; then bash tools/screens.sh app/build/outputs/apk/release/app-release.apk "$OUT"; exit; fi
adb install -r -g app/build/outputs/apk/release/app-release.apk >/dev/null
adb shell wm size 1920x1080; adb shell wm density 240
adb shell am start -n com.bivaydi.premium/.MainActivity --es tab "$WHAT" >/dev/null; sleep 12
adb exec-out screencap -p > "$OUT/$WHAT.png"; echo "$OUT/$WHAT.png"
