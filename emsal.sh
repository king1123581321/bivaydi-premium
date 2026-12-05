#!/usr/bin/env bash
# Emsal uygulamaları emülatörde kullanıcı gibi açar ve ekran görüntüsü alır (kod açılmaz/çözülmez).
set -u
OUT=${1:-emsal-out}; mkdir -p "$OUT"
adb shell settings put global window_animation_scale 0; adb shell settings put global transition_animation_scale 0
adb shell settings put secure immersive_mode_confirmations confirmed
shot() { sleep "${2:-8}"; adb exec-out screencap -p > "$OUT/$1.png"; echo "shot $1"; }
AAPT=$(ls "$ANDROID_HOME"/build-tools/*/aapt2 2>/dev/null | tail -1)
for a in sealnav yoldas; do
  pkg=$("$AAPT" dump badging apk/$a.apk 2>/dev/null | sed -n "s/^package: name='\([^']*\)'.*/\1/p")
  echo "== $a paket: $pkg"
  "$AAPT" dump badging apk/$a.apk 2>/dev/null | grep -E "^(package|sdkVersion|targetSdkVersion|launchable-activity|native-code)" > "$OUT/$a-bilgi.txt"
  adb install -r -g apk/$a.apk > "$OUT/$a-kurulum.txt" 2>&1; cat "$OUT/$a-kurulum.txt"
  adb logcat -c
  adb shell monkey -p "$pkg" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  shot "$a-1-acilis" 20
  # İzin/kurulum diyalogları varsa geç: ortaya ve sağ alta dokun, ekranı kaydır
  adb shell input keyevent KEYCODE_ENTER; shot "$a-2" 6
  adb shell input tap 1500 900; shot "$a-3" 6
  adb shell input swipe 1600 600 300 600 300; shot "$a-4" 6
  adb shell input tap 960 540; shot "$a-5" 6
  adb logcat -d | grep -iE "$pkg|AndroidRuntime|FATAL" | tail -200 > "$OUT/$a-logcat.txt"
  adb shell am force-stop "$pkg"
done
adb shell dumpsys display | grep -E "mDisplayId|DisplayDeviceInfo" | head -10 > "$OUT/ekranlar.txt"
ls -la "$OUT"
