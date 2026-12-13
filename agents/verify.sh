#!/usr/bin/env bash
# Yerel release APK'sının DiLink kurallarını denetler.
set -u
APK=${1:-app/build/outputs/apk/release/app-release.apk}
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
fail() { echo "HATA: $*"; exit 1; }
[ -f "$APK" ] || fail "APK yok: $APK"
SIZE=$(stat -c%s "$APK"); echo "Boyut: $((SIZE/1024)) KB"; [ "$SIZE" -le 104857600 ] || fail "100 MB üstü"
"$BT/aapt2" dump badging "$APK" > /tmp/badging.txt
grep -q "targetSdkVersion:'31'" /tmp/badging.txt || fail "targetSdk 31 değil"
grep -q "application-debuggable" /tmp/badging.txt && fail "debuggable"
grep -q "native-code: 'arm64-v8a'" /tmp/badging.txt || echo "Uyarı: native-code arm64 dışı (emülatör derlemesi olabilir)"
X=$("$BT/aapt2" dump xmltree --file AndroidManifest.xml "$APK")
echo "$X" | grep -q "android.intent.category.HOME" && fail "HOME kategorisi"
echo "$X" | grep -q "usesCleartextTraffic" || fail "usesCleartextTraffic yok"
"$BT/aapt2" dump permissions "$APK" | grep -E "FOREGROUND_SERVICE_|NEARBY_WIFI_DEVICES|POST_NOTIFICATIONS" && fail "13/14 izni"
echo "DOĞRULAMA GEÇTİ"
