# Görsel yenileme — Aralık 2026 ("Liquid Glass" çizgisi)

Amaç: iOS 26 / CarPlay Ultra çizgisinde **tek** tasarım dili. Belirteçler yalnız `core/ui/.../AppleDesign.kt` içinde;
ekranlar bunlardan beslenir. Bu belge `carplay-ui-spec.md`'deki renk HEX'lerinin yerini alır (yapı aynı, değerler yenilendi).

## 1. Envanter (önce) — en zayıf 8 ekran

Kaynak: `/tmp/scr/*.png` (emülatör, 1920×1080 @ 240 dpi = 1280×720 dp).

| # | Ekran | Sorun |
|---|---|---|
| 1 | Yan dock (tüm yatay ekranlar) | 6 öğe + etiket sığmıyor: "TV" etiketi kesik ("—" gibi görünüyor), kaydırma göstergesi yok; bazı öğeler etiketli bazıları değil. |
| 2 | 15 · Araç merkezi | 4 sütunda başlıklar kesik ("Sürüş ve e…", "Gösterge …", "Bellek tem…"); 52dp simge + › ok metne yer bırakmıyor. |
| 3 | 01/05 · Stüdyo | Dev "—— km" + boş çubuk demo yer tutucusu; üst sağdaki kapsüller farklı yükseklikte (Kokpit 64dp, Park ~44dp); "Bugün" kartında 2. satır alttan kırpılıyor. |
| 4 | 04e · Widget | Medya 2×1 hücresinde "ŞİMDİ …/Müzi…/Bildirim…": kapak tüm yüksekliği alıyor, "Erişim ver" kapsülü metni eziyor. |
| 5 | 04a · Kokpit | İki alt çubuk üst üste (Kokpit dock + araç çubuğu); "Rotayı İptal Et" / "Klima" düğmeleri elle çizilmiş, tuş stilini izlemiyor. |
| 6 | 12 · AR navigasyon | Harita üstündeki çipler farklı köşe/opaklıkta (10/12/14/16dp), segment harita yazılarıyla karışıyor. |
| 7 | 14b · Tarayıcı | Adres çubuğu düz %8 dolgu, diğer cam yüzeylerden kopuk; sayfa içeriği koyu üstüne koyu (WebView koyulaştırma — bu yenilemenin dışında, bkz. açık konular). |
| 8 | 23 · TV / 04c Arşiv | TV/Film kendi renk ailesini (`IptvGlass`, `VodTheme` sabit HEX) kullanıyor; Arşiv kartları ve sheet'leri elle `background+border`. |

Tutarsızlıklar: köşe yarıçapı 10–50dp arası dağınık; basma ölçeği 0.92 / 0.94 / 0.95 üç farklı değer; cam üç ayrı yerde
(`appleMaterial`, `liquidGlass`, `iptvGlass`) üç ayrı biçimde; ikincil yazı #9CA3AF kart üstünde ≈6.9:1 (sürüşte 7:1 altı).

## 2. Belirteçler (sonra)

### Renk / yüzey (gece; gündüz paleti iOS sistem renkleri, cam daha opak)

| Belirteç | Önce | Sonra | Not |
|---|---|---|---|
| `CarTokens.BackgroundPrimary` | #0F1115 | **#0A0B0E** | OLED'e yakın; gece düşük parlaklık |
| `CarTokens.SurfaceCard` | #181B22 | **#15171C** | kart / dock |
| `CarTokens.SurfaceElevated` | #222630 | **#1F2229** | aktif düğme, kapak |
| `CarTokens.BorderSubtle` | %10 beyaz | **%12 beyaz** | cam kenarının tabanı |
| `CarTokens.TextSecondary` | #9CA3AF | **#A3AAB6** | kart üstünde ≈7.6:1 |
| `ApplePalette.Light.material` | #9EFFFFFF | **#C7FFFFFF** | güneşte okunurluk |
| `ApplePalette.Light.materialEdge` | #B3FFFFFF | **#E6FFFFFF** | gündüz kenar parıltısı |
| `liquidGlass` varsayılan opaklık | 0.82 | **0.86** | harita/kamera üstü çip kontrastı |

Anlam renkleri değişmedi (mavi=etkileşim, yeşil=iyi/şarj, turuncu=uyarı, kırmızı=tehlike). Duvar kâğıdı temaları
(`wallpapers.json` → `theme`) `surface`/`material`/`blue`/`indigo` alanlarını karıştırmaya devam eder; cam bu alanlardan
çizildiği için temalar otomatik uyumlu.

### Cam — `Modifier.glass(palette, corner|shape, level, tint, fill)`

Bulanıklık yok (minSdk 29; canlı harita/kamera üstünde sabit kare süresi). Katmanlar: dolgu → (isteğe bağlı köşegen ton) →
üst %45 ışık süzmesi → alt kenarda iç gölge → 1dp ayraç + üstten aydınlanan beyaz kenar parıltısı.

| Seviye | Dolgu | Kenar üst/alt (gece) | Kullanım |
|---|---|---|---|
| `Clear` | `material` × 0.62 | 0.30 / 0.04 | harita/kamera/video üstü çipler, Arşiv kartları |
| `Regular` | `material` | 0.20 / 0.04 | `appleMaterial`: sheet, menü, gruplu liste, widget |
| `Thick` | `surface` | 0.20 / 0.04 | `carCard`, dock kabuğu, Arşiv sheet/menü |

Gündüz: kenar 0.95 / 0.35, süzme 0.30, iç gölge 0.05. `appleMaterial`, `carCard`, `liquidGlass`, `iptvGlass` artık
hepsi `glass`'a yönlenir (≈90 çağrı yeri tek değişiklikle yenilendi).

`Modifier.staticBlur(radius)`: yalnız API 31+ ve yalnız statik zemin (Uygulama Arşivi duvar kâğıdı, 6dp). Altında no-op.

### Köşe — `Radius`

| Small | Control | Group | Card | CardCompact | Sheet | Panel |
|---|---|---|---|---|---|---|
| 12 | 16 | 28 | 28 (önce 24) | 24 (önce 18) | 36 | 44 |

### Boşluk — `Space` (8dp ızgara)

`Half 4 · S1 8 · S2 16 · S3 24 · S4 32 · S5 40 · S6 48 · S8 64`; ekran kenarı `S4` (≥32dp).

### Tipografi — `TypeScale` (Inter / Inter Display, rakamlar tabular)

| Display | LargeTitle | Title | Headline | Body | Callout | Footnote / Eyebrow |
|---|---|---|---|---|---|---|
| 64 | 34 (önce SubPage 40) | 22 | 17 SemiBold | 17 | 16 | 14 (alt sınır) |

### Simge — `IconSize`

`Inline 20 · Row 24 · Control 28 · TileRow 36 · Tile 48 · App 72`.

### Hareket — `Motion`

| Belirteç | Değer |
|---|---|
| `PressedScale` | **0.96** (tek kaynak; önce 0.92 / 0.94 / 0.95) |
| `press()` | yay, sönüm 0.78, StiffnessMedium (~200 ms; önce 0.62 → belirgin zıplama) |
| `standard()` | `appleSpring` (sönüm 0.92, ~280–350 ms) |
| `drive()` | sönüm 1.0 — sürüşte zıplamasız |
| Süreler | Short 200 · Medium 280 · Long 350 ms |

## 3. Uygulanan yüzeyler

- **Yan dock**: `Thick` cam, 36dp köşe; etiketler yalnız tüm öğeler etiketli sığarsa (yoksa CarPlay kenar çubuğu gibi
  yalnız simge) — kesik etiket yok. Alt/yüzen dock da aynı cam.
- **Araç merkezi**: döşemelerde › kaldırıldı, simge 48dp, başlık Headline 17, alt yazı 2 satır → 4 sütunda kesilme yok.
- **Stüdyo**: üst sağ kapsüller tek yükseklik (≥64dp); menzil yoksa "MENZİL / Araç verisi bekleniyor" yer tutucusu,
  çubuk yalnız gerçek SoC'de; "Bugün" tek satır ("Maliyet: enerji verisi bekleniyor"); kart iç boşluğu 24.
- **Şimdi Çalınıyor şeridi** (Kokpit, widget 2×1): kapak ≤72dp; 520dp altında yalnız Oynat, "Erişim ver" gizli
  (karta dokununca Medya'daki ayrıntılı kart).
- **Kokpit**: "Rotayı İptal Et" ve "Klima" tuş stili sisteminden (basma 0.96 + parlaklık).
- **Ayarlar (gruplu liste)**: satır ≥64dp, 24dp iç kenar, 36dp simge kutusu, ayraç metin hizasından; başlık LargeTitle 34.
- **Uygulama Arşivi**: arama kapsülü + kategori kartları `Clear`, sheet/menü/seçici `Thick`; duvar kâğıdı API 31+ yumuşatma.
- **TV / Film & Dizi**: `IptvGlass`/`VodTheme` renkleri `CarTokens`'tan; `iptvGlass` ortak cam.
- **Tarayıcı**: adres ve "sayfada bul" çubukları `Regular` cam.
- **AR üst katman**: `liquidGlass` ortak cam + 0.86 opaklık.

## 4. Ekran görüntüleri

`tools/screens.sh` kareleri değişmedi: tüm kareler intent ekstralarıyla açılıyor, yenileme gezinme/durum değiştirmiyor.
Sonraki `[screens]` commit'inde özellikle 01, 04a, 04c, 04e, 05, 12, 14b, 15, 23 karşılaştırılmalı.

## 5. Açık konular (bu yenilemede yapılmadı)

- Kokpit'te iki alt çubuk (Kokpit dock + araç çubuğu) — birleştirme davranış değişikliği; sahibine sorulmalı.
- Tarayıcıda sayfa içeriği koyu üstüne koyu (WebView zorla koyulaştırma / sürüş karartması) — web modülü sahibi incelemeli.
- `SplitScreenKit`, `VodDetailScreen`, `IptvSplitScreen`, `CarBarEditor`'da kalan elle `background+border` yüzeyler `glass`'a taşınabilir.

## 6. HMI Kit temaları ve kadran entegrasyonu (2026-12-14)

Kaynak: sahibinin gönderdiği varlık paketi (25 duvar kâğıdı × gündüz/gece, OKLCH tema JSON'ları, yay fiziği).
İçe aktarıcı: `python3 -I tools/hmi_theme_import.py <paket> core/ui/src/main/assets/wallpapers` (yalnız Pillow).

- **Duvar kâğıtları**: `hmiNN{d,n}.webp` (q85, 1920×1080, toplam ≈ 1,3 MB), `wallpapers.json` → `"collection": "HMI Kit"`,
  `"style"` (space / nature / tech / abstract). Seçicide "Özgün · HMI Kit" bölümlü seçimi; HMI çifti tek küçük resim,
  otomatik gece/gündüz eşi seçer. Özgün 20 duvar kâğıdı da `style` aldı; `tools/wallpapers/generate.py` bunları korur.
- **Tema eşlemesi** (`theme`): `--accent-primary/secondary` → `accent/accent2` (anlam tonuna düşen — turuncu, altın,
  yeşil — OKLCH'te 175–335° bandına döndürülür; birincil anlam tonundaysa ikincil birincil olur), `oklch.surfaceTint` →
  gece kart tonu, `--glow-tint` → cam tonu, `--border-hairline` → `hairline`. Paketin gündüz temaları koyu cam
  kullanıyordu; bizde gündüz açık cam (kart ≥ 0.94, cam ≥ 0.86 opak).
- **Kontrast**: `ThemeContrast.enforce` — sürüşteki en kötü durumda (en parlak/koyu duvar kâğıdı pikseli + sürüş perdesi +
  sürüş kartı) birincil ve ikincil yazı ≥ 7:1. `ThemeContrastTest` 70 temayı iki tonda sınar.
- **Hareket**: `Motion.theme()` 1200 ms `cubic-bezier(0.22, 1, 0.36, 1)` → `animatePalette` (uygulama kökü + gösterge);
  `Motion.screen()` yayı = response 0.42 s, sönüm 0.82 (k = (2π/0.42)² ≈ 224) → `Modifier.screenEnter()` (0.94 → 1 + soluklaşma);
  sürüşte (`LocalDriving`) ölçek yok, 200 ms soluklaşma.
- **Kadran**: "Kadran temayı izlesin" (varsayılan açık; önceki "Kadran rengi duvar kâğıdını izlesin" anahtarı) →
  `ClusterTheme.palette` artık tam tema paletini verir: hazır tasarımlar, kokpit tasarımları (`CockpitColors.from`: vurgu,
  Retro neon = ikincil vurgu; anlam renkleri sabit) ve Atölye adlı renkleri (`@accent`, `@accent2`, `@glow`, `@surface`,
  `@material`, `@canvas`). Önerilen kadran (`ClusterThemeSuggest`): space → Precision Minimal, nature → Overland,
  tech → EV Flow, abstract → Halkalar; "Uygula" ile (otomatik değiştirme yok).
