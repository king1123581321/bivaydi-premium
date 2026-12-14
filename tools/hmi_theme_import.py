#!/usr/bin/env python3
"""
bivaydi premium — "HMI Kit" duvar kâğıdı + tema içe aktarıcı (sahibinin gönderdiği varlık paketi).

Girdi (paket kökü):  wallpapers/NN_ad_{day,night}.png (1920×1080) + themes/NN_ad_{day,night}_theme.json
Çıktı (assets/wallpapers):  hmiNN{d,n}.webp (q85, 1920×1080) + wallpapers.json içine "HMI Kit" koleksiyonu
(mevcut özgün 20 giriş olduğu gibi kalır; eski hmi* girişleri yenilenir).

Paket teması → bizim `theme` (WallpaperTheme) eşlemesi ve "geliştirmeler":
  accent-primary / accent-secondary → accent / accent2. Ton anlam rengine (kırmızı/turuncu/yeşil, HSV ile
      WallpaperTheme.isSemanticHue ile aynı sınırlar) düşüyorsa OKLCH'te ton döndürülür (L ve C korunur, sRGB'ye
      sığmazsa C azaltılır): etkileşim rengi hiçbir zaman "uyarı/tehlike/iyi" ile karışmaz (ör. altın → leylak).
  oklch.surfaceTint → gece kart tonu (cardTint, en çok %22); gündüz: aynı tonun çok açık hâli (L 0.97).
  surface-glass alfa (0.70/0.76) → cardOpacity en az 0.94 (sürüşte okunur; cam hissi PanelAlpha'dan gelir).
  glow-tint → glassTint = vurgu, glassTintAmount = parıltı alfası × 0.4.
  border-hairline → hairline (gece ≥ 0.10; gündüz siyah %12). Paketin gündüz temaları koyu cam kullanıyor; bizim
      gündüz arayüzümüz açık (güneşte okunurluk) — bu yüzden gündüz eşi açık camla eşlenir.
  text-secondary → contrast; çalışma anında ikincil yazı ayrıca ≥ 7:1'e zorlanır (WallpaperTheme.enforceContrast).
  category → style (space→space, earth→nature, tesla→tech, signature→abstract): önerilen kadran tasarımı için.

Kullanım:  python3 -I tools/hmi_theme_import.py /yol/hmikit core/ui/src/main/assets/wallpapers
Yalnız Pillow (cwebp gerekmez).
"""
from __future__ import annotations

import colorsys
import glob
import json
import math
import os
import re
import sys

from PIL import Image

QUALITY = 85
COLLECTION = "HMI Kit"
STYLE = {"space": "space", "earth": "nature", "tesla": "tech", "signature": "abstract"}
BUTTON = {"space": "liquid", "nature": "frosted", "tech": "graphite", "abstract": "aurora"}
NAMES = {
    "01": "Satürn Halkaları", "02": "Mars Kanyonu", "03": "Yaratılış Sütunları", "04": "Dünya Doğuşu",
    "05": "Samanyolu Kemeri", "06": "Dolomit Akşamı", "07": "Kuzey Fiyordu", "08": "Serengeti",
    "09": "Pasifik Kayalıkları", "10": "Kyoto Bambu", "11": "Otopilot Izgarası", "12": "Mat Karbon",
    "13": "LiDAR Bulutu", "14": "Nöbetçi Halesi", "15": "Gece Otoyolu", "16": "Güneş Küresi",
    "17": "Yanardöner Cıva", "18": "Obsidyen İpek", "19": "Titanyum Kıvrım", "20": "Zümrüt Kadife",
    "21": "Turkuaz Kumsal", "22": "Buzul Erimesi", "23": "Volkanik Kum", "24": "Prizma Kırılması",
    "25": "Nebula Altın",
}


# ------------------------------------------------------------------ renk

def hex_rgb(h: str) -> tuple[float, float, float]:
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) / 255 for i in (0, 2, 4))


def rgb_hex(c) -> str:
    return "#" + "".join(f"{max(0, min(255, round(v * 255))):02X}" for v in c)


def rgba(s: str) -> tuple[tuple[float, float, float], float]:
    n = [float(x) for x in re.findall(r"[\d.]+", s)]
    return (n[0] / 255, n[1] / 255, n[2] / 255), (n[3] if len(n) > 3 else 1.0)


def oklch_parse(s: str) -> tuple[float, float, float]:
    l, c, h = (float(x) for x in re.findall(r"[\d.]+", s)[:3])
    return l, c, h


def oklch_to_rgb(l: float, c: float, h: float):
    a, b = c * math.cos(math.radians(h)), c * math.sin(math.radians(h))
    l_ = (l + 0.3963377774 * a + 0.2158037573 * b) ** 3
    m_ = (l - 0.1055613458 * a - 0.0638541728 * b) ** 3
    s_ = (l - 0.0894841775 * a - 1.2914855480 * b) ** 3
    lin = (4.0767416621 * l_ - 3.3077115913 * m_ + 0.2309699292 * s_,
           -1.2684380046 * l_ + 2.6097574011 * m_ - 0.3413193965 * s_,
           -0.0041960863 * l_ - 0.7034186147 * m_ + 1.7076147010 * s_)

    def enc(v):
        return 12.92 * v if v <= 0.0031308 else 1.055 * v ** (1 / 2.4) - 0.055
    return tuple(enc(v) for v in lin)


def rgb_to_oklch(c):
    def dec(v):
        return v / 12.92 if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4
    r, g, b = (dec(v) for v in c)
    l = (0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b) ** (1 / 3)
    m = (0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b) ** (1 / 3)
    s = (0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b) ** (1 / 3)
    L = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
    A = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
    B = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
    return L, math.hypot(A, B), math.degrees(math.atan2(B, A)) % 360


def in_gamut(c) -> bool:
    return all(-1e-4 <= v <= 1 + 1e-4 for v in c)


def oklch_clip(l, c, h):
    """sRGB'ye sığana kadar kromayı azaltır (ton ve açıklık korunur)."""
    while c > 0 and not in_gamut(oklch_to_rgb(l, c, h)):
        c -= 0.005
    return tuple(min(1.0, max(0.0, v)) for v in oklch_to_rgb(l, max(c, 0), h))


def hsv_hue(c) -> float:
    mx, mn = max(c), min(c)
    if mx - mn < 0.08:
        return -1
    return colorsys.rgb_to_hsv(*c)[0] * 360


def semantic(c) -> bool:
    """Kotlin WallpaperTheme.isSemanticHue ile aynı sınırlar (kırmızı ≥340/≤50, yeşil 80–160)."""
    h = hsv_hue(c)
    return h >= 0 and (h >= 340 or h <= 50 or 80 <= h <= 160)


def cool(c) -> bool:
    """İçe aktarımda daha sıkı güvenli bant: 175–335° (sarı 50–80° de turuncu uyarıya çok yakın görünür)."""
    h = hsv_hue(c)
    return h >= 0 and 175 <= h <= 335


def safe_accent(c, avoid=None):
    """Güvenli bantta değilse OKLCH'te en yakın güvenli tona döndür (L korunur, C gerekirse azalır)."""
    if cool(c) and (avoid is None or hue_dist(c, avoid) > 25):
        return c
    l, ch, h = rgb_to_oklch(c)
    for step in range(5, 200, 5):
        for sign in (1, -1):
            cand = oklch_clip(l, ch, (h + sign * step) % 360)
            if cool(cand) and (avoid is None or hue_dist(cand, avoid) > 25):
                return cand
    return c


def hue_dist(a, b) -> float:
    ha, hb = hsv_hue(a), hsv_hue(b)
    if ha < 0 or hb < 0:
        return 180
    d = abs(ha - hb) % 360
    return min(d, 360 - d)


# ------------------------------------------------------------------ eşleme

def theme_for(t: dict, mode: str) -> tuple[dict, str, str]:
    css, ok = t["cssVariables"], t["oklch"]
    style = STYLE.get(t.get("category", ""), "abstract")
    p1, p2 = hex_rgb(css["--accent-primary"]), hex_rgb(css["--accent-secondary"])
    if not cool(p1) and cool(p2):  # ör. Mars gündüz: turuncu birincil → mavi ikincil birincil olur
        p1, p2 = p2, p1
    a1 = safe_accent(p1)
    a2 = safe_accent(p2, avoid=a1)
    _, glow_a = rgba(css["--glow-tint"])
    _, hair_a = rgba(css["--border-hairline"])
    sl, sc, sh = oklch_parse(ok["surfaceTint"])
    if mode == "night":
        card = oklch_clip(sl, sc, sh)
        theme = {
            "accent": rgb_hex(a1), "accent2": rgb_hex(a2),
            "cardTint": rgb_hex(card), "cardTintAmount": 0.22, "cardOpacity": 0.94,
            "glassTint": rgb_hex(a1), "glassTintAmount": round(min(0.22, glow_a * 0.4), 2),
            "contrast": 0.08, "hairline": round(max(0.10, hair_a), 2), "buttonStyle": BUTTON[style],
        }
    else:
        card = oklch_clip(0.97, min(sc, 0.02), sh)
        theme = {
            "accent": rgb_hex(a1), "accent2": rgb_hex(a2),
            "cardTint": rgb_hex(card), "cardTintAmount": 0.12, "cardOpacity": 0.97,
            "glassTint": rgb_hex(oklch_clip(0.93, min(sc * 2, 0.04), sh)),
            "glassTintAmount": round(min(0.22, glow_a * 0.4), 2),
            "contrast": 0.15, "hairline": 0.12, "buttonStyle": BUTTON[style],
        }
    return theme, style, rgb_hex(hex_rgb(css["--accent-primary"]))


def main(argv: list[str]) -> int:
    if len(argv) != 3:
        print(__doc__)
        return 2
    kit, out = argv[1], argv[2]
    meta_path = os.path.join(out, "wallpapers.json")
    root = json.load(open(meta_path, encoding="utf-8"))
    entries = [e for e in root["wallpapers"] if not e["id"].startswith("hmi")]
    total = 0
    for night in sorted(glob.glob(os.path.join(kit, "themes", "*_night_theme.json"))):
        base = os.path.basename(night)[: -len("_night_theme.json")]
        num = base[:2]
        for mode, suffix in (("day", "d"), ("night", "n")):
            t = json.load(open(os.path.join(kit, "themes", f"{base}_{mode}_theme.json"), encoding="utf-8"))
            png = os.path.join(kit, "wallpapers", f"{base}_{mode}.png")
            wid = f"hmi{num}{suffix}"
            im = Image.open(png).convert("RGB")
            if im.size != (1920, 1080):
                im = im.resize((1920, 1080), Image.LANCZOS)
            path = os.path.join(out, wid + ".webp")
            im.save(path, "WEBP", quality=QUALITY, method=6)
            total += os.path.getsize(path)
            theme, style, accent = theme_for(t, mode)
            entries.append({
                "id": wid,
                "name": f"{NAMES.get(num, base)} · {'Gece' if mode == 'night' else 'Gündüz'}",
                "dark": mode == "night",
                "pair": f"hmi{num}{'d' if mode == 'night' else 'n'}",
                "accent": accent,
                "collection": COLLECTION,
                "style": style,
                "theme": theme,
            })
    root["wallpapers"] = entries
    with open(meta_path, "w", encoding="utf-8") as fh:
        json.dump(root, fh, ensure_ascii=False, indent=1)
        fh.write("\n")
    print(f"HMI Kit: {sum(1 for e in entries if e['id'].startswith('hmi'))} giriş, {total / 1024 / 1024:.2f} MB")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
