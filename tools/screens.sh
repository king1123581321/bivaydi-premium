#!/usr/bin/env bash
# Emülatörde uygulamanın ekran görüntülerini alır. Kullanım: tools/screens.sh <apk> <çıktı-klasörü>
set -u
APK="$1"; OUT="$2"; PKG=com.bivaydi.premium; ACT="$PKG/.MainActivity"
mkdir -p "$OUT"
# Sistem arayüzü yerleşsin; tam ekran onayı ve ANR pencereleri çıkmasın
sleep 45
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell settings put global hide_error_dialogs 1 || true
adb shell settings put secure show_first_crash_dialog_dev_option 0 || true
adb install -r -g "$APK" || exit 1
# DiLink orta ekranı: yatay 1920×1080
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
adb shell wm size 1920x1080
adb shell wm density 240
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb emu geo fix 28.9784 41.0082 || true
shot() {
  sleep "$2"
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1 || true
  sleep 1
  adb exec-out screencap -p > "$OUT/$1.png"; echo "çekildi: $1"
}
go() { adb shell am start -n "$ACT" "$@" >/dev/null; }

go --ei appearance 1 --ei layout_park 0 --es tab home
shot 01-ana-ekran-studyo-gece 25
# Rota: Taksim → Kadıköy iskelesi (OSRM)
adb shell am start -a android.intent.action.VIEW -d "'byddilink://route?lat=40.9906&lon=29.0233&name=Kad%C4%B1k%C3%B6y'" "$PKG" >/dev/null
sleep 15
go --es tab home
shot 02-ana-ekran-studyo-rota 8
go --ei layout_park 1 --es tab home
shot 03-ana-ekran-bolunmus 12
# Klasik dock yatayda altta / üstte (yüzen yatay çubuk) ve sağda (yan kabuk); sonra varsayılana (Sol) dön
go --es dock bottom --ei layout_park 1 --es tab home
shot 03b-ana-ekran-alt-dock 6
go --es dock top --ei layout_park 1 --es tab home
shot 03c-ana-ekran-ust-dock 6
go --es dock right --ei layout_park 1 --es tab home
shot 03d-ana-ekran-sag-dock 6
go --es dock left --es tab home
sleep 2
go --ei layout_park 2 --es tab home
shot 04-ana-ekran-izgara 8
# Widget düzeni (LauncherStyle.WIDGETS = 4): üst şerit, 6×3 widget ızgarası, kendi alt çubuğu; gece ve gündüz
go --ei layout_park 4 --es tab home
shot 04e-ana-ekran-widget 10
go --ei appearance 2 --es tab home
shot 04f-ana-ekran-widget-gunduz 6
go --ei appearance 1 --es tab home
sleep 2
# Kokpit (Tesla tarzı, tam ekran; rota yukarıda açıldı): 16:9 ve 8:3 (1920×720)
go --ei layout_park 3 --es tab home
shot 04a-ana-ekran-kokpit 12
# Uygulama Arşivi (iOS App Library dili) — BACK ile kapanır
go --es tab apps
shot 04c-uygulama-arsivi 6
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell wm size 1920x720
go --es tab home
shot 04b-ana-ekran-kokpit-8x3 10
adb shell wm size 1920x1080
# Kokpit içerik yuvaları: sağ alana Tarayıcı, sola TV (boş yer tutucu); yuva seçici sayfası; sonra varsayılana dön
go --ei layout_park 3 --es cockpit_left iptv --es cockpit_right browser --es tab home
shot 04g-kokpit-yuva-tarayici-tv 14
go --es cockpit_pick right --es tab home
shot 04h-kokpit-yuva-secici 6
adb shell input keyevent KEYCODE_BACK
sleep 1
go --es cockpit_left drive --es cockpit_right map --es tab home
sleep 2
go --ei appearance 2 --ei layout_park 0 --es tab home
shot 05-ana-ekran-studyo-gunduz 8
go --ei appearance 1 --ei cluster_design 0 --ez center_map false --es tab cluster
shot 06-gosterge-halkalar 10
go --ei cluster_design 0 --ez center_map true --es tab cluster
shot 07-gosterge-halkalar-harita 10
go --ei cluster_design 1 --es tab cluster
shot 08-gosterge-ufuk-cizgisi 10
go --ei cluster_design 2 --es tab cluster
shot 09-gosterge-odak 8
go --ei cluster_design 3 --es tab cluster
shot 10-gosterge-tam-ekran-harita 10
go --ei appearance 2 --ei cluster_design 0 --ez center_map false --es tab cluster
shot 11-gosterge-halkalar-gunduz 8
# 7×7 spec kadranlarından birkaçı (sıra: 4 Precision Minimal … 10 Overland)
go --ei appearance 1 --ei cluster_design 4 --es tab cluster
shot 11a-gosterge-precision-minimal 8
go --ei cluster_design 7 --es tab cluster
shot 11b-gosterge-ev-flow 6
go --ei cluster_design 8 --es tab cluster
shot 11c-gosterge-nav-centric 6
go --ei cluster_design 9 --es tab cluster
shot 11d-gosterge-retro-digital 6
go --ei cluster_design 0 --es tab cluster
sleep 2
go --ei appearance 1 --es tab ar
shot 12-ar-navigasyon 12
go --es tab carplay
shot 13-carplay 12
# AR 3D Harita modu: tercih AR sekmesi kapalıyken yazılır, sekme yeniden açılınca okunur
go --ei ar_mode 1 --es tab ar
shot 12b-ar-navigasyon-3d 14
# AR Otomatik + AR demo (sentetik yol, emülatörde kamerasız): dönüşe ~400 m (harita) ve ~120 m (AR açık)
go --es tab carplay
sleep 2
go --ei ar_mode 3 --ez ar_demo true --ei ar_demo_hold_m 400 --es tab ar
shot 12c-ar-demo-400m-harita 14
go --es tab carplay
sleep 2
go --ei ar_demo_hold_m 120 --es tab ar
shot 12d-ar-demo-120m-ar 10
go --ez ar_demo false --ei ar_demo_hold_m -1 --ei ar_mode 0 --es tab carplay
sleep 2
go --es tab media --es media_tab music
shot 14-medya 8
# Müzik (yerel kitaplık + Spotify + YT Music): emülatörde örnek MP3 yok → "Bu araçta müzik bulunamadı" boş durumu
# (izinler -g ile verili). Birleşik Şimdi Çalınıyor: çalan yok → kaynak kısayolları.
go --es tab media --es media_tab musicapp
shot 14f-muzik-ana-sayfa 8
go --es tab media --es media_tab now
shot 14g-simdi-caliniyor 6
# Uygulama içi tarayıcı: sayfa, ⋯ menüsü, sekme ızgarası, İndirilenler (boş durum)
go --es tab browser --es browser_url https://example.com/
shot 14b-tarayici 14
go --es tab browser --es browser_panel menu
shot 14c-tarayici-menu 4
adb shell input keyevent KEYCODE_BACK
sleep 1
go --es tab browser --es browser_panel tabs
shot 14d-tarayici-sekmeler 4
adb shell input keyevent KEYCODE_BACK
sleep 1
go --es tab browser --es browser_panel downloads
shot 14e-tarayici-indirilenler 4
adb shell input keyevent KEYCODE_BACK
sleep 1
go --es tab vehicle
shot 15-arac 10
# 360° Görüş (ayrı etkinlik; emülatörde kamera eşlemesi yok → etiketli simülasyon)
go --es tab surround
shot 15c-360-gorus-simulasyon 14
adb shell input keyevent KEYCODE_BACK
sleep 2
sleep 3
go --ez debug_visual true --es tab navigation
shot 17b-harita-tani 14
go --ez debug_visual false --es tab media
go --ei hud_design 0 --ez hud_mirror false --es tab hud
shot 16-gosterge-ve-hud 8
go --ei hud_design 1 --es tab hud
shot 16a-ekran-hud-nav-first 6
go --ei hud_design 5 --es tab hud
shot 16b-ekran-hud-adas-lane 6
go --ei hud_design 0 --ez hud_mirror true --es tab hud
sleep 2
go --es tab navigation
shot 17-harita 12
go --es tab bridge
shot 18-baglanti-tanilama 8
# IPTV (iptv-org, sıfır kurulum): Tam ekran, Orta ve diğer sekmede mini oynatıcı. Emülatörde akış açılmasa da arayüz görünür.
go --ei iptv_mode 0 --es tab iptv
shot 23-iptv 20
go --ei iptv_mode 1 --es tab iptv
shot 23b-iptv-orta 8
go --es tab carplay
shot 23c-iptv-mini 6
# Sonraki ekranlarda mini oynatıcı görünmesin
go --ez iptv_stop true --es tab carplay
sleep 2
# Film & Dizi (TV merkezi → ikinci bölüm): katalog ve ayrıntı (küratörlü kamu malı / CC katalog; görseller ağdan)
go --es tab vod
shot 25-vod-katalog 16
go --es vod_detail curated:sintel --es tab vod
shot 25b-vod-detay 8
# TV merkezini Canlı TV'ye geri al (sonraki çalıştırmalar için)
go --es tab live
sleep 2
go --es tab carplay
sleep 2
# Duvar kâğıdı seçicisi (Ana ekranı düzenle → Duvar kâğıdı) ve seçilen duvar kâğıdıyla ana ekran
go --ei appearance 1 --ei layout_park 1 --es wallpaper wp02 --es tab wallpaper
shot 24-duvar-kagidi 8
adb shell input keyevent KEYCODE_BACK
sleep 1
go --es tab home
shot 24b-ana-ekran-duvar-kagidi 6
# HMI Kit: tema seçici (koleksiyon sekmesi, çift küçük resim, önerilen kadran satırı), HMI temasıyla ana ekran ve
# kadran (tema renkleri). Tema geçişi 1200 ms → her karede ≥ 6 sn bekleme.
go --ei appearance 1 --ei layout_park 0 --ei cluster_design 0 --es wallpaper hmi01n --es tab wallpaper
shot 24c-tema-secici-hmi-kit 8
adb shell input keyevent KEYCODE_BACK
sleep 1
go --es tab home
shot 24d-ana-ekran-hmi-tema 6
go --ez center_map false --es tab cluster
shot 24e-kadran-hmi-tema-halkalar 10
go --ei cluster_design 4 --es tab cluster
shot 24f-kadran-hmi-tema-precision 8
go --ei appearance 2 --es wallpaper hmi21d --es tab home
shot 24g-ana-ekran-hmi-gunduz 8
go --ei appearance 1 --ei cluster_design 0 --es wallpaper wp01 --ei layout_park 0 --es tab home
sleep 2
# Bölünmüş ekran (yatay, yan yana): solda AR Nav 3D harita kipi, sağda Canlı TV (Orta görünüm); ayırıcı %60.
# AR kipi ekran açılırken okunur → önce başka sekmeye geçilir. Sonda bölünmüş ekran kapatılır ve AR kipi geri alınır.
go --es tab carplay
sleep 2
go --ei appearance 1 --ei ar_mode 1 --ei iptv_mode 1 --es split ar,live --ef split_ratio 0.6 --es split_axis side
shot 26-bolunmus-yatay 14
go --es split off --ei ar_mode 0 --es tab carplay
sleep 2
# Dikey (9:16) birkaç ekran
adb shell wm size 1080x1920
go --ei appearance 1 --ei layout_park 0 --es tab home
shot 19-dikey-ana-ekran 12
go --ei layout_park 4 --es tab home
shot 19b-dikey-widget 10
go --ei layout_park 0 --es tab home
sleep 2
go --es tab carplay
shot 20-dikey-carplay 10
go --es tab ar
shot 21-dikey-ar-navigasyon 10
go --es tab apps
shot 22-dikey-uygulama-arsivi 6
adb shell input keyevent KEYCODE_BACK
# Bölünmüş ekran (dikey, üst-alt): üstte AR Nav 3D harita, altta Canlı TV; ayırıcı %50.
go --es tab carplay
sleep 2
go --ei ar_mode 1 --ei iptv_mode 1 --es split ar,live --ef split_ratio 0.5 --es split_axis stack
shot 26b-bolunmus-dikey 14
go --es split off --ei ar_mode 0 --es tab carplay
sleep 2
adb logcat -d | grep -iE "BivaydiWeb|bivaydi|filament|AndroidRuntime|FATAL" | tail -300 > "$OUT/logcat.txt" || true
ls -la "$OUT"
