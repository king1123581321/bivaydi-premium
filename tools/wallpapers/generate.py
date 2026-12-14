#!/usr/bin/env python3
"""
bivaydi premium — özgün soyut duvar kâğıtları üreticisi.

20 özgün eser (hiçbir Apple duvar kâğıdının kopyası/taklidi değildir): katmanlı yumuşak geçişler, parlayan
lekeler (mesh gradient), ışıklandırılmış ipek dalgalar, kutup ışığı kurdeleleri, buzlu geometrik şekiller,
alan bükmeli (domain-warp) gürültü alanları, katmanlı tepeler.

Yalnız numpy + Pillow. Tohumlar sabittir: aynı girdi → aynı çıktı (bayt düzeyinde aynı WebP).

Kullanım:
    python3 tools/wallpapers/generate.py                  # hepsi
    python3 tools/wallpapers/generate.py wp03 wp07        # seçilenler
    python3 tools/wallpapers/generate.py --out /tmp/wp    # başka klasöre

Çıktı: core/ui/src/main/assets/wallpapers/wpNN.webp (1920×1080) + wallpapers.json
(id, ad, koyu mu, gece/gündüz eşi, arayüz vurgusu için görüntüden örneklenmiş renk).

Boru hattı: 2560×1440 doğrusal-RGB kayan noktalı çizim → sRGB → LANCZOS ile 1920×1080 → film greni +
8×8 Bayer titreşimi (8 bite indirmeden önce; bantlaşmayı önler) → WebP (q≈82).
"""
from __future__ import annotations

import argparse
import colorsys
import io
import json
import math
import os
import sys

import numpy as np
from PIL import Image

RW, RH = 2560, 1440          # çizim çözünürlüğü
OW, OH = 1920, 1080          # çıktı
ASPECT = RW / RH
QUALITY = 92  # q82'de koyu geçişlerde WebP makro blok bantları görünüyor; 92 gren'i korur
QUALITY_LIGHT = 95
MAX_BYTES = 160 * 1024

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
DEFAULT_OUT = os.path.join(ROOT, "core", "ui", "src", "main", "assets", "wallpapers")

F = np.float32


# ----------------------------------------------------------------------------------------------
# Temel araçlar
# ----------------------------------------------------------------------------------------------

def grid(w=RW, h=RH):
    """u ∈ [0, 16/9], v ∈ [0, 1] (v aşağı doğru artar)."""
    u = (np.arange(w, dtype=F) + 0.5) / h
    v = (np.arange(h, dtype=F) + 0.5) / h
    return np.meshgrid(u, v)


def srgb_to_lin(c):
    c = np.asarray(c, dtype=F)
    return np.where(c <= 0.04045, c / 12.92, ((c + 0.055) / 1.055) ** 2.4).astype(F)


def lin_to_srgb(c):
    c = np.clip(c, 0.0, 1.0)
    return np.where(c <= 0.0031308, c * 12.92, 1.055 * np.power(c, 1 / 2.4) - 0.055).astype(F)


def hexc(h: str):
    """'#RRGGBB' → doğrusal RGB (3,)."""
    h = h.lstrip("#")
    return srgb_to_lin([int(h[i:i + 2], 16) / 255.0 for i in (0, 2, 4)])


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3 - 2 * t)


def ramp(t, stops, smooth=0.04):
    """t → renk; stops = [(konum, '#hex'), ...]. Doğrusal RGB'de; duraklardaki kırılmalar (Mach bantları)
    1024'lük tablo Gauss çekirdeğiyle yumuşatılarak giderilir."""
    t = np.clip(t, 0.0, 1.0)
    pos = np.array([s[0] for s in stops], dtype=F)
    cols = np.stack([hexc(s[1]) for s in stops])
    n = 1024
    xs = np.linspace(0, 1, n, dtype=F)
    lut = np.stack([np.interp(xs, pos, cols[:, ch]) for ch in range(3)], axis=1)
    if smooth > 0:
        k = int(smooth * n)
        ker = np.exp(-0.5 * (np.arange(-3 * k, 3 * k + 1) / k) ** 2)
        ker /= ker.sum()
        pad = np.pad(lut, ((3 * k, 3 * k), (0, 0)), mode="edge")
        lut = np.stack([np.convolve(pad[:, ch], ker, mode="valid") for ch in range(3)], axis=1)
    idx = t * (n - 1)
    i0 = np.floor(idx).astype(np.int32)
    i1 = np.minimum(i0 + 1, n - 1)
    fr = (idx - i0)[..., None]
    return (lut[i0] * (1 - fr) + lut[i1] * fr).astype(F)


def mix(a, b, t):
    t = np.asarray(t, dtype=F)
    if t.ndim == 2:
        t = t[..., None]
    return a + (b - a) * t


def solid(c, h=RH, w=RW):
    return np.broadcast_to(np.asarray(c, dtype=F), (h, w, 3)).copy()


class Perlin:
    """Vektörel 2B gradyan gürültüsü (Perlin), tohumlu. Çıktı ≈ [-1, 1]."""

    def __init__(self, seed: int):
        rng = np.random.default_rng(seed)
        p = rng.permutation(256)
        self.perm = np.concatenate([p, p]).astype(np.int32)
        ang = rng.uniform(0, 2 * np.pi, 256)
        self.gx = np.cos(ang).astype(F)
        self.gy = np.sin(ang).astype(F)

    def __call__(self, x, y):
        x = np.asarray(x, dtype=F)
        y = np.asarray(y, dtype=F)
        x0f = np.floor(x)
        y0f = np.floor(y)
        xf = x - x0f
        yf = y - y0f
        xi = x0f.astype(np.int64) & 255
        yi = y0f.astype(np.int64) & 255
        pm = self.perm

        def g(ix, iy, dx, dy):
            h = pm[pm[ix] + iy]
            return self.gx[h] * dx + self.gy[h] * dy

        n00 = g(xi, yi, xf, yf)
        n10 = g(xi + 1, yi, xf - 1, yf)
        n01 = g(xi, yi + 1, xf, yf - 1)
        n11 = g(xi + 1, yi + 1, xf - 1, yf - 1)
        fu = xf * xf * xf * (xf * (xf * 6 - 15) + 10)
        fv = yf * yf * yf * (yf * (yf * 6 - 15) + 10)
        a = n00 + fu * (n10 - n00)
        b = n01 + fu * (n11 - n01)
        return ((a + fv * (b - a)) * 1.41).astype(F)

    def fbm(self, x, y, octaves=4, lac=2.0, gain=0.5):
        s = np.zeros(np.shape(x), dtype=F)
        amp, fr, norm = 1.0, 1.0, 0.0
        for i in range(octaves):
            # Her oktav kaydırılır ve hafif döndürülür: ızgara izi kalmaz.
            c, sn = math.cos(0.5 * i), math.sin(0.5 * i)
            xx = x * fr
            yy = y * fr
            s += amp * self((c * xx - sn * yy) + 17.13 * i, (sn * xx + c * yy) + 31.7 * i)
            norm += amp
            amp *= gain
            fr *= lac
        return s / norm


def glow(u, v, cx, cy, rx, ry=None, power=2.0):
    ry = rx if ry is None else ry
    d2 = ((u - cx) / rx) ** 2 + ((v - cy) / ry) ** 2
    if power == 2.0:
        return np.exp(-d2).astype(F)
    return np.exp(-np.power(d2, power / 2)).astype(F)


def add_glow(img, u, v, color, cx, cy, rx, ry=None, strength=1.0):
    img += glow(u, v, cx, cy, rx, ry)[..., None] * (hexc(color) * strength)


def vignette(u, v, strength=0.45, cx=None, cy=0.5, r=1.05):
    cx = ASPECT / 2 if cx is None else cx
    d = np.sqrt(((u - cx) / ASPECT * 1.25) ** 2 + (v - cy) ** 2) / r
    return (1.0 - strength * smoothstep(0.25, 1.0, d)).astype(F)


def soft_shoulder(img, knee=0.75):
    """0..knee doğrusal, üstü yumuşak sıkıştırma (karanlık tonlar aynen kalır)."""
    out = img.copy()
    m = img > knee
    out[m] = knee + (1 - knee) * (1 - np.exp(-(img[m] - knee) / (1 - knee)))
    return out


# ----------------------------------------------------------------------------------------------
# Teknik yapı taşları
# ----------------------------------------------------------------------------------------------

def silk_height(u, v, nz: Perlin, waves, warp=0.35, warp_scale=0.9):
    """Kıvrımlı ipek yüzeyi: bükülmüş koordinatlarda birkaç sinüs dalgasının toplamı."""
    wu = u + warp * nz.fbm(u * warp_scale, v * warp_scale, 3)
    wv = v + warp * nz.fbm(u * warp_scale + 9.1, v * warp_scale + 4.2, 3)
    h = np.zeros_like(u)
    for (amp, freq, ang, phase, bend) in waves:
        ca, sa = math.cos(ang), math.sin(ang)
        t = wu * ca + wv * sa
        n = -wu * sa + wv * ca
        h += amp * np.sin(2 * np.pi * freq * (t + bend * np.sin(2 * np.pi * 0.35 * n + phase)) + phase)
    return h


def shade(h, light=(-0.45, -0.75, 0.55), relief=1.0, shininess=60.0):
    """Yükseklik alanından normal → (yayınık, parlama)."""
    dv, du = np.gradient(h * relief * RH)
    nx, ny, nz = -du, -dv, np.ones_like(h)
    inv = 1.0 / np.sqrt(nx * nx + ny * ny + nz * nz)
    nx *= inv; ny *= inv; nz *= inv
    L = np.array(light, dtype=F); L /= np.linalg.norm(L)
    diff = np.clip(nx * L[0] + ny * L[1] + nz * L[2], 0, 1)
    Hv = L + np.array([0, 0, 1], dtype=F); Hv /= np.linalg.norm(Hv)
    spec = np.clip(nx * Hv[0] + ny * Hv[1] + nz * Hv[2], 0, 1) ** shininess
    return diff.astype(F), spec.astype(F)


def domain_warp(u, v, nz: Perlin, scale=1.6, k=3.2, octaves=5):
    """Inigo Quilez tarzı iki kademeli alan bükme: f(p + k·r), r = f(p + k·q)."""
    px, py = u * scale, v * scale
    qx = nz.fbm(px, py, octaves)
    qy = nz.fbm(px + 5.2, py + 1.3, octaves)
    rx = nz.fbm(px + k * qx + 1.7, py + k * qy + 9.2, octaves)
    ry = nz.fbm(px + k * qx + 8.3, py + k * qy + 2.8, octaves)
    f = nz.fbm(px + k * rx, py + k * ry, octaves)
    return f, np.sqrt(qx * qx + qy * qy), rx


def ridge_curve(u, nz: Perlin, base, amp, freq, phase, noise_amp=0.0, noise_freq=1.5, seed_off=0.0):
    y = base + amp * np.sin(2 * np.pi * freq * u + phase)
    if noise_amp:
        y = y + noise_amp * nz.fbm(u * noise_freq + seed_off, np.full_like(u, seed_off * 0.37), 4)
    return y


def layered_hills(u, v, nz: Perlin, layers, edge_px=1.6, light_dir=1.0, cast=0.0, cast_w=0.035):
    """Arkadan öne katmanlar. layers: [(ridge(u), üst renk, alt renk, sırt parlaklığı), ...].
    cast > 0: öndeki katman arkadakine kenarı boyunca yumuşak gölge düşürür (kâğıt katman derinliği)."""
    img = None
    aa = edge_px / RH
    for ridge, top, bottom, rim in layers:
        y = ridge(u[0])[None, :]
        if img is not None and cast > 0:
            above = np.clip(y - v, 0, None)
            img = img * (1 - cast * np.exp(-above / cast_w) * (v < y))[..., None]
        dy = np.gradient(y[0])[None, :] * RH
        depth = np.clip((v - y) / 0.35, 0, 1)
        col = mix(solid(hexc(top)), solid(hexc(bottom)), smoothstep(0, 1, depth))
        # Sırta bakan yüz aydınlık, öbürü gölgede (kum tepesi / dağ yüzü hissi).
        face = 0.5 + 0.5 * np.tanh(-dy * 6.0 * light_dir)
        col *= (0.82 + 0.3 * face * np.exp(-np.clip(v - y, 0, None) / 0.12))[..., None]
        if rim:
            col += (np.exp(-np.clip(v - y, 0, None) / 0.004) * rim)[..., None] * col
        a = smoothstep(-aa, aa, v - y)
        img = col * a[..., None] if img is None else mix(img, col, a)
    return img


def sd_round_box(u, v, cx, cy, w, h, r, ang):
    ca, sa = math.cos(ang), math.sin(ang)
    x = (u - cx) * ca + (v - cy) * sa
    y = -(u - cx) * sa + (v - cy) * ca
    qx = np.abs(x) - (w / 2 - r)
    qy = np.abs(y) - (h / 2 - r)
    outside = np.sqrt(np.maximum(qx, 0) ** 2 + np.maximum(qy, 0) ** 2)
    inside = np.minimum(np.maximum(qx, qy), 0)
    return (outside + inside - r).astype(F)


def frosted_shapes(img, u, v, shapes, light=(-0.6, -0.8)):
    """Buzlu cam: yumuşatılmış iç (açılmış + doygunluğu düşmüş zemin), üstten ışık alan 1px kenar, yumuşak altlık gölgesi."""
    aa = 1.4 / RH
    lx, ly = light
    for (cx, cy, w, h, r, ang, tint, opacity) in shapes:
        d = sd_round_box(u, v, cx, cy, w, h, r, ang)
        # altlık gölgesi (hafif, aşağı kaymış)
        ds = sd_round_box(u, v - 0.018, cx, cy, w, h, r, ang)
        img *= (1 - 0.35 * opacity * (1 - smoothstep(-0.02, 0.06, ds)) * smoothstep(-aa, aa, d))[..., None]
        inside = 1 - smoothstep(-aa, aa, d)
        lum = img.mean(axis=2, keepdims=True)
        frost = mix(img, np.broadcast_to(lum, img.shape), 0.35) * 1.25 + hexc(tint) * 0.18
        grad_light = (0.9 + 0.25 * (1 - np.clip((v - (cy - h / 2)) / h, 0, 1)))[..., None]
        frost = frost * grad_light
        img[:] = mix(img, frost, inside * opacity)
        # kenar: SDF gradyanı ile ışığa bakan taraf parlak
        gy, gx = np.gradient(d)
        n = np.sqrt(gx * gx + gy * gy) + 1e-9
        facing = np.clip(-(gx / n * lx + gy / n * ly), 0, 1)
        rim = np.exp(-(d / (1.2 / RH)) ** 2) * (0.25 + 0.75 * facing) * opacity
        img += rim[..., None] * (hexc("#ffffff") * 0.55)
    return img


# ----------------------------------------------------------------------------------------------
# 20 eser
# ----------------------------------------------------------------------------------------------
# Her işlev doğrusal-RGB (H, W, 3) döndürür.

def wp_gece_mavisi(u, v):
    """Gece Mavisi — derin lacivert; bükülmüş mavi/çivit ışık lekeleri ve tek ince ışık yayı."""
    nz = Perlin(101)
    wu = u + 0.18 * nz.fbm(u * 0.7, v * 0.7, 3)
    wv = v + 0.18 * nz.fbm(u * 0.7 + 3.3, v * 0.7 + 1.1, 3)
    img = ramp(v, [(0, "#03040b"), (0.6, "#050817"), (1, "#020309")])
    add_glow(img, wu, wv, "#0f3bd9", 0.30, 1.05, 0.62, 0.40, 0.42)
    add_glow(img, wu, wv, "#2a1fb8", 1.40, 0.05, 0.55, 0.38, 0.30)
    add_glow(img, wu, wv, "#0a7be0", 1.30, 1.05, 0.40, 0.28, 0.22)
    # ince ışık yayı: büyük bir elipsin kenarı, uçlara doğru söner
    cx, cy, R = 1.55, 1.55, 1.35
    d = np.sqrt(((u - cx) / 1.25) ** 2 + (v - cy) ** 2) - R
    ang = np.arctan2(v - cy, (u - cx) / 1.25)
    fade = np.exp(-((ang + 2.05) / 0.42) ** 2)
    arc = (np.exp(-(d / 0.0025) ** 2) * 0.55 + np.exp(-(d / 0.03) ** 2) * 0.10 + np.exp(-np.maximum(d, 0) / 0.18) * (d < 0) * 0.0) * fade
    img += arc[..., None] * hexc("#8ec5ff")
    inner = np.exp(-np.maximum(-d, 0) / 0.25) * (d < 0) * fade * 0.08
    img += inner[..., None] * hexc("#2f6bff")
    img = soft_shoulder(img)
    return img * vignette(u, v, 0.35)[..., None]


def wp_kuzey_isigi(u, v):
    """Kuzey Işığı — gece göğünde kıvrılan, yukarı doğru ışınlarla sönen kutup ışığı perdeleri."""
    nz = Perlin(202)
    img = ramp(v, [(0, "#01030a"), (0.6, "#020914"), (1, "#010306")])
    total = np.zeros_like(img)
    ribbons = [
        # (sol taban, sağ taban, faz, ışın boyu, alt renk, üst renk, güç)
        (0.74, 0.38, 0.3, 0.22, "#2bff9a", "#4a4dff", 1.0),
        (0.58, 0.26, 2.1, 0.14, "#46ffd6", "#a04dff", 0.5),
    ]
    for i, (b0, b1, ph, up, c0, c1, pw) in enumerate(ribbons):
        uu = u / ASPECT
        # perde kıvrımları: birkaç frekanslı sinüs + gürültü
        y0 = b0 + (b1 - b0) * smoothstep(-0.1, 1.1, uu) \
            + 0.05 * np.sin(2 * np.pi * 0.6 * u + ph) + 0.018 * np.sin(2 * np.pi * 1.9 * u + 2 * ph) \
            + 0.03 * nz.fbm(u * 1.4 + i * 7, np.full_like(u, i * 3.1), 3)
        d = v - y0
        height = up * (0.45 + 0.9 * np.clip(0.5 + 0.6 * nz.fbm(u * 2.2 + i * 9, np.full_like(u, 1.7 + i), 3), 0, 1))
        above = np.exp(np.minimum(d, 0) / height) * (d <= 0)
        below = (np.exp(-(np.maximum(d, 0) / 0.008) ** 2) + 0.12 * np.exp(-np.maximum(d, 0) / 0.06)) * (d > 0)
        rays = 0.5 * nz(u * 30 + 2.0 * nz.fbm(u * 1.1 + i, v * 0.4, 2) + i * 13, v * 0.7 + i) \
            + 0.5 * nz(u * 71 + i * 5, v * 0.9 + 3 * i)
        rays = np.clip(0.65 + 0.45 * rays, 0, 1)
        presence = 0.25 + 0.75 * smoothstep(-0.45, 0.3, nz.fbm(u * 0.8 + i * 5.3, np.full_like(u, 2.0 + i), 3))
        edge = np.exp(-(d / 0.010) ** 2)
        inten = ((above + below) * (0.25 + 0.75 * rays) * 0.42 + edge * 0.5 * (0.5 + 0.5 * rays)) * presence
        hgt = np.clip(-d / (height * 1.8), 0, 1)
        col = mix(solid(hexc(c0)), solid(hexc(c1)), smoothstep(0.05, 1, hgt))
        total += col * (inten * pw)[..., None]
    img += total * 0.85
    img += (np.exp(-((v - 1.0) / 0.12) ** 2) * 0.025)[..., None] * hexc("#2ad1a8")
    img = soft_shoulder(img, 0.7)
    return img * vignette(u, v, 0.4)[..., None]


def wp_lav(u, v):
    """Lav — siyah zeminde turuncu-kızıl, ışıklandırılmış akışkan ipek kıvrımları."""
    nz = Perlin(303)
    h = silk_height(u, v, nz, [
        (0.030, 1.0, 0.55, 0.0, 0.18),
        (0.012, 2.2, 0.95, 1.7, 0.10),
    ], warp=0.12, warp_scale=0.8)
    diff, spec = shade(h, light=(-0.3, -0.85, 0.45), relief=9.0, shininess=30)
    c = 0.60 - 0.16 * (u - 0.9) + 0.05 * np.sin(2 * np.pi * 0.5 * u)
    band = np.exp(-((v - c) / 0.26) ** 2)
    base = ramp(diff, [(0, "#050000"), (0.35, "#2a0400"), (0.65, "#a0200a"), (0.88, "#ff5a14"), (1, "#ffa040")])
    img = base * band[..., None]
    img += spec[..., None] * band[..., None] * hexc("#ffd29a") * 0.55
    img += ramp(v, [(0, "#020101"), (1, "#060201")])
    img = soft_shoulder(img, 0.7)
    return img * vignette(u, v, 0.35)[..., None]


def wp_ipek_gece(u, v):
    """İpek Gece — grafit tonlarında, yumuşak ışık alan geniş ipek kıvrımları (beyaz araca yakışan nötr)."""
    nz = Perlin(404)
    h = silk_height(u, v, nz, [
        (0.040, 0.70, -0.6, 0.4, 0.22),
        (0.014, 1.5, -0.25, 2.2, 0.12),
    ], warp=0.12, warp_scale=0.7)
    diff, spec = shade(h, light=(-0.55, -0.6, 0.6), relief=7.0, shininess=24)
    img = ramp(diff, [(0, "#010102"), (0.4, "#0c0d11"), (0.7, "#2c3038"), (0.9, "#6c7280"), (1, "#b4bac6")])
    img += spec[..., None] * hexc("#e6ecf5") * 0.25
    img *= (0.35 + 0.65 * smoothstep(1.15, 0.15, v + 0.2 * (u - 0.9)))[..., None]
    img = soft_shoulder(img, 0.7)
    return img * vignette(u, v, 0.45)[..., None]


def wp_bogaz_sisi(u, v):
    """Boğaz Sisi — sisli gece, üst üste yumuşak deniz-tepe katmanları, ufukta soğuk ışık."""
    nz = Perlin(505)
    sky = ramp(v, [(0, "#04070d"), (0.45, "#0b1a26"), (0.62, "#1b3a48"), (1, "#05090d")])
    add_glow(sky, u, v, "#3fa3b8", 1.05, 0.55, 0.7, 0.18, 0.22)
    layers = []
    specs = [
        (0.56, 0.020, 0.6, 0.4, "#1c3540", "#0f1f28", 0.25),
        (0.63, 0.030, 0.45, 1.9, "#152a35", "#0a161d", 0.22),
        (0.71, 0.035, 0.38, 3.1, "#0e1e27", "#071017", 0.2),
        (0.80, 0.045, 0.30, 0.9, "#0a151c", "#04090d", 0.18),
        (0.91, 0.040, 0.26, 2.6, "#060d12", "#020507", 0.15),
    ]
    for i, (b, a, f, ph, top, bot, rim) in enumerate(specs):
        layers.append((lambda uu, b=b, a=a, f=f, ph=ph, i=i: ridge_curve(uu, nz, b, a, f, ph, 0.025, 1.4, i * 3.7),
                       top, bot, rim))
    hills = layered_hills(u, v, nz, layers)
    first = ridge_curve(u[0], nz, specs[0][0], specs[0][1], specs[0][2], specs[0][3], 0.025, 1.4, 0)[None, :]
    a = smoothstep(-1.5 / RH, 1.5 / RH, v - first)
    img = mix(sky, hills, a)
    # katmanlar arası sis: v'ye göre yükselen, gürültüyle dalgalanan pus
    fog = np.exp(-((v - 0.66) / 0.13) ** 2) * (0.6 + 0.4 * nz.fbm(u * 2.2, v * 6.0, 3))
    img += (fog * 0.07)[..., None] * hexc("#9fd6e0")
    img = soft_shoulder(img, 0.7)
    return img * vignette(u, v, 0.35)[..., None]


def wp_mor_saat(u, v):
    """Mor Saat — mor, eflatun ve gece mavisinin akışkan ışık lekeleri."""
    nz = Perlin(606)
    wu = u + 0.3 * nz.fbm(u * 0.6, v * 0.6, 3)
    wv = v + 0.3 * nz.fbm(u * 0.6 + 7.7, v * 0.6 + 2.2, 3)
    img = solid(hexc("#06030c"))
    add_glow(img, wu, wv, "#7a2cff", 0.45, 0.35, 0.55, 0.45, 0.45)
    add_glow(img, wu, wv, "#ff2d8a", 1.35, 0.85, 0.5, 0.35, 0.35)
    add_glow(img, wu, wv, "#2d3bff", 1.25, 0.15, 0.45, 0.3, 0.30)
    add_glow(img, wu, wv, "#ff7ad9", 1.0, 0.6, 0.38, 0.26, 0.10)
    add_glow(img, wu, wv, "#3a0f6e", 0.2, 0.95, 0.5, 0.3, 0.25)
    img = soft_shoulder(img)
    return img * vignette(u, v, 0.4)[..., None]


def wp_okyanus(u, v):
    """Okyanus Derinliği — alan bükmeli geniş akıntılar; derin camgöbeği ve gece mavisi."""
    nz = Perlin(707)
    f, q, r = domain_warp(u, v, nz, scale=0.75, k=2.2, octaves=3)
    t = np.clip(f * 1.1 + 0.5, 0, 1)
    img = ramp(t, [(0, "#00030a"), (0.4, "#011422"), (0.62, "#04364a"), (0.82, "#0a7088"), (1, "#5fd6d9")], smooth=0.06)
    img = mix(img, img * hexc("#4b6bff") * 3.0, np.clip(r * 0.8, 0, 0.35))
    img *= (0.35 + 0.8 * np.clip(q * 1.2, 0, 1))[..., None]
    img = soft_shoulder(img, 0.65)
    return img * vignette(u, v, 0.5)[..., None]


def wp_bakir_dalga(u, v):
    """Bakır Dalga — siyah zeminde bakır-altın tonlu, kıvrımlı ipek kurdele."""
    nz = Perlin(808)
    h = silk_height(u, v, nz, [
        (0.020, 1.6, 1.25, 0.8, 0.30),
        (0.008, 3.2, 1.05, 2.0, 0.12),
    ], warp=0.08, warp_scale=0.8)
    diff, spec = shade(h, light=(-0.7, -0.5, 0.5), relief=8.0, shininess=40)
    c = 0.52 + 0.20 * np.sin(2 * np.pi * 0.42 * u + 0.6) - 0.08 * (u - 0.9)
    band = np.exp(-((v - c) / (0.12 + 0.05 * np.sin(2 * np.pi * 0.3 * u))) ** 2)
    base = ramp(diff, [(0, "#030100"), (0.4, "#2a0f03"), (0.72, "#94461a"), (0.92, "#e8a060"), (1, "#ffd8a8")])
    img = base * band[..., None]
    img += (spec * band)[..., None] * hexc("#ffe6c0") * 0.5
    img += solid(hexc("#040303"))
    add_glow(img, u, v, "#5a2206", 1.2, 0.45, 0.7, 0.35, 0.07)
    img = soft_shoulder(img, 0.7)
    return img * vignette(u, v, 0.4)[..., None]


def wp_grafit(u, v):
    """Grafit — antrasit zeminde üst üste binen buzlu cam karolar."""
    nz = Perlin(909)
    img = ramp(v, [(0, "#0c0d10"), (1, "#050608")])
    add_glow(img, u, v, "#3a4a63", 1.3, 0.2, 0.6, 0.45, 0.35)
    add_glow(img, u, v, "#2b2f3a", 0.3, 0.9, 0.55, 0.4, 0.4)
    img += (nz.fbm(u * 1.2, v * 1.2, 3) * 0.006)[..., None]
    shapes = [
        (1.18, 0.42, 0.62, 0.62, 0.11, 0.18, "#6f87a8", 0.55),
        (0.62, 0.62, 0.52, 0.52, 0.10, -0.12, "#8a8fa0", 0.45),
        (1.42, 0.78, 0.36, 0.36, 0.08, 0.42, "#7aa0c8", 0.45),
        (0.32, 0.28, 0.24, 0.24, 0.06, 0.30, "#9aa3b5", 0.35),
    ]
    img = frosted_shapes(img, u, v, shapes)
    img = soft_shoulder(img, 0.7)
    return img * vignette(u, v, 0.35)[..., None]


def wp_gun_batimi(u, v):
    """Gün Batımı — mercan-ametist gökyüzü önünde koyulaşan katmanlı tepeler."""
    nz = Perlin(1010)
    sky = ramp(v, [(0, "#0b0a26"), (0.28, "#2a1550"), (0.46, "#8a2f5c"), (0.58, "#ff7a4a"), (0.66, "#ffb36b")])
    add_glow(sky, u, v, "#ffcf8a", 1.15, 0.64, 0.25, 0.08, 0.6)
    specs = [
        (0.60, 0.025, 0.55, 0.2, "#6a2a5a", "#3a1a40", 0.15),
        (0.67, 0.035, 0.42, 1.7, "#45204a", "#251433", 0.12),
        (0.75, 0.040, 0.33, 3.3, "#2a1436", "#150b22", 0.10),
        (0.85, 0.050, 0.27, 0.6, "#160b22", "#090512", 0.08),
        (0.94, 0.035, 0.22, 2.2, "#08040f", "#030106", 0.05),
    ]
    layers = [(lambda uu, b=b, a=a, f=f, ph=ph, i=i: ridge_curve(uu, nz, b, a, f, ph, 0.02, 1.3, i * 2.9), top, bot, rim)
              for i, (b, a, f, ph, top, bot, rim) in enumerate(specs)]
    hills = layered_hills(u, v, nz, layers, light_dir=-1.0)
    first = ridge_curve(u[0], nz, specs[0][0], specs[0][1], specs[0][2], specs[0][3], 0.02, 1.3, 0)[None, :]
    img = mix(sky, hills, smoothstep(-1.5 / RH, 1.5 / RH, v - first))
    img += (np.exp(-((v - 0.66) / 0.06) ** 2) * 0.05)[..., None] * hexc("#ff9a6a")
    img = soft_shoulder(img, 0.7)
    return img * vignette(u, v, 0.3)[..., None]


def wp_zumrut(u, v):
    """Zümrüt — üst üste dalgalanan, birbirine gölge düşüren zümrüt yeşili katmanlar."""
    nz = Perlin(1111)
    specs = [
        (0.16, 0.10, 0.40, 0.4, "#06261c", "#031510", 0.3),
        (0.32, 0.12, 0.34, 2.2, "#083626", "#041c14", 0.3),
        (0.48, 0.12, 0.30, 4.1, "#0b4a34", "#05261a", 0.3),
        (0.64, 0.12, 0.27, 0.9, "#0f6446", "#073222", 0.28),
        (0.80, 0.10, 0.24, 2.9, "#15825a", "#09402b", 0.25),
        (0.95, 0.07, 0.21, 5.0, "#1fa070", "#0c4e34", 0.2),
    ]
    layers = [(lambda uu, b=b, a=a, f=f, ph=ph, i=i: b + a * np.sin(2 * np.pi * f * uu + ph) * (0.65 + 0.35 * np.sin(2 * np.pi * 0.21 * uu + 1.3 * i))
               + 0.015 * nz.fbm(uu * 1.2 + i * 2.3, np.full_like(uu, i * 1.7), 3), top, bot, rim)
              for i, (b, a, f, ph, top, bot, rim) in enumerate(specs)]
    img = solid(hexc("#020d09"))
    hills = layered_hills(u, v, nz, layers, light_dir=-1.0, cast=0.6, cast_w=0.05)
    first = layers[0][0](u[0])[None, :]
    img = mix(img, hills, smoothstep(-1.5 / RH, 1.5 / RH, v - first))
    img *= (0.45 + 0.75 * glow(u, v, 0.6, 0.75, 1.1, 0.8))[..., None]
    add_glow(img, u, v, "#3cffb0", 0.55, 0.75, 0.5, 0.3, 0.04)
    img = soft_shoulder(img, 0.7)
    return img * vignette(u, v, 0.4)[..., None]


def wp_nebula(u, v):
    """Nebula — çivit ve eflatun geniş bulut akıntıları (alan bükme), yumuşak çekirdek ışığı."""
    nz = Perlin(1212)
    f, q, r = domain_warp(u, v, nz, scale=0.5, k=2.0, octaves=3)
    t = np.clip(f * 1.2 + 0.5, 0, 1)
    base = ramp(t, [(0, "#020108"), (0.4, "#0b0726"), (0.65, "#2d1a6e"), (0.86, "#8a3fd1"), (1, "#ffb3f0")], smooth=0.08)
    img = base * (0.35 + 0.85 * np.clip(q * 1.3, 0, 1) ** 1.2)[..., None]
    img += (np.clip(r, 0, 1) ** 2 * 0.2)[..., None] * hexc("#3a7bff")
    core = glow(u, v, 1.05, 0.5, 0.75, 0.55)
    img *= (0.3 + 0.85 * core)[..., None]
    img = soft_shoulder(img, 0.65)
    return img * vignette(u, v, 0.3)[..., None]


def wp_inci_gece(u, v):
    """İnci Gece — kömür zeminde süzülen inci-beyaz kurdeleler (beyaz Seal U'ya eşlik eder)."""
    nz = Perlin(1313)
    img = ramp(v, [(0, "#08090c"), (1, "#030305")])
    add_glow(img, u, v, "#1d2533", 1.2, 0.35, 0.7, 0.45, 0.5)
    for i, (base, amp, fr, ph, w, s) in enumerate([
        (0.40, 0.16, 0.38, 0.2, 0.010, 1.0),
        (0.47, 0.14, 0.40, 0.9, 0.006, 0.7),
        (0.55, 0.13, 0.36, 1.6, 0.004, 0.5),
        (0.63, 0.15, 0.34, 2.4, 0.008, 0.6),
    ]):
        c = base + amp * np.sin(2 * np.pi * fr * u + ph) + 0.04 * nz.fbm(u * 0.9 + i * 4, np.full_like(u, i), 3)
        d = v - c
        width = w * (0.6 + 0.8 * (0.5 + 0.5 * np.sin(2 * np.pi * 0.5 * u + i)))
        core = np.exp(-(d / width) ** 2)
        haze = np.exp(-(d / (width * 9)) ** 2) * 0.12
        irid = mix(solid(hexc("#f4f1ea")), solid(hexc("#cfe0ff")), 0.5 + 0.5 * np.sin(2 * np.pi * 0.7 * u + i * 1.3))
        img += irid * ((core * 0.55 + haze) * s)[..., None]
    img = soft_shoulder(img, 0.7)
    return img * vignette(u, v, 0.4)[..., None]


def wp_lacivert_prizma(u, v):
    """Lacivert Prizma — mavi ışıklı derin zeminde döndürülmüş buzlu cam levhalar."""
    nz = Perlin(1414)
    img = ramp(v, [(0, "#02040c"), (1, "#050a1c")])
    add_glow(img, u, v, "#0a5cff", 1.0, 0.7, 0.6, 0.5, 0.55)
    add_glow(img, u, v, "#00c2ff", 1.45, 0.2, 0.35, 0.3, 0.25)
    add_glow(img, u, v, "#4b2cff", 0.35, 0.3, 0.45, 0.35, 0.25)
    img += (nz.fbm(u, v, 3) * 0.01)[..., None]
    shapes = [
        (0.95, 0.52, 0.70, 0.46, 0.09, -0.35, "#4d8dff", 0.5),
        (1.35, 0.62, 0.42, 0.62, 0.08, 0.25, "#38c8ff", 0.45),
        (0.48, 0.70, 0.36, 0.36, 0.07, 0.55, "#6a6aff", 0.4),
    ]
    img = frosted_shapes(img, u, v, shapes)
    img = soft_shoulder(img, 0.7)
    return img * vignette(u, v, 0.4)[..., None]


def wp_ay_isigi(u, v):
    """Ay Işığı — gümüş ay ışığıyla aydınlanan gece kum tepeleri."""
    nz = Perlin(1515)
    sky = ramp(v, [(0, "#03050c"), (0.5, "#0c1424"), (0.7, "#1a2638")])
    md = np.sqrt((u - 1.3) ** 2 + (v - 0.24) ** 2)
    sky += (1 - smoothstep(0.036, 0.0375, md))[..., None] * hexc("#e8eeff") * 0.9
    sky += (np.exp(-(md / 0.06) ** 2) * 0.18 + np.exp(-(md / 0.3) ** 2) * 0.12)[..., None] * hexc("#7f96d0")
    specs = [
        (0.60, 0.04, 0.35, 0.5, "#2a3650", "#141c2c", 0.25),
        (0.70, 0.06, 0.28, 2.0, "#1e2840", "#0c1220", 0.22),
        (0.82, 0.07, 0.22, 3.5, "#141c2e", "#070b14", 0.18),
        (0.93, 0.05, 0.18, 1.2, "#0a0f1a", "#030509", 0.12),
    ]
    layers = [(lambda uu, b=b, a=a, f=f, ph=ph, i=i: ridge_curve(uu, nz, b, a, f, ph, 0.015, 1.0, i * 5.1), top, bot, rim)
              for i, (b, a, f, ph, top, bot, rim) in enumerate(specs)]
    hills = layered_hills(u, v, nz, layers, light_dir=-1.0)
    first = ridge_curve(u[0], nz, specs[0][0], specs[0][1], specs[0][2], specs[0][3], 0.015, 1.0, 0)[None, :]
    img = mix(sky, hills, smoothstep(-1.5 / RH, 1.5 / RH, v - first))
    img = soft_shoulder(img, 0.75)
    return img * vignette(u, v, 0.3)[..., None]


# ---- Gündüz (açık) ----

def wp_kum_tepesi(u, v):
    """Kum Tepesi — sıcak kum ve şeftali tonlarında, yumuşak ışıklı katmanlı tepeler."""
    nz = Perlin(1616)
    sky = ramp(v, [(0, "#f6efe6"), (0.45, "#f3dcc6"), (0.6, "#efc9a8")])
    add_glow(sky, u, v, "#fff6e8", 0.5, 0.35, 0.6, 0.35, 0.35)
    specs = [
        (0.55, 0.05, 0.32, 0.8, "#e8bf98", "#d9a47c", 0.15),
        (0.66, 0.06, 0.27, 2.4, "#dfaa80", "#c98d64", 0.15),
        (0.78, 0.07, 0.22, 4.0, "#d39570", "#b87855", 0.12),
        (0.90, 0.05, 0.18, 1.5, "#c4805c", "#a86645", 0.10),
    ]
    layers = [(lambda uu, b=b, a=a, f=f, ph=ph, i=i: ridge_curve(uu, nz, b, a, f, ph, 0.02, 1.2, i * 3.3), top, bot, rim)
              for i, (b, a, f, ph, top, bot, rim) in enumerate(specs)]
    hills = layered_hills(u, v, nz, layers)
    first = ridge_curve(u[0], nz, specs[0][0], specs[0][1], specs[0][2], specs[0][3], 0.02, 1.2, 0)[None, :]
    img = mix(sky, hills, smoothstep(-1.5 / RH, 1.5 / RH, v - first))
    return soft_shoulder(img, 0.85)


def wp_bogaz_sabahi(u, v):
    """Boğaz Sabahı — açık mavi-gri sabah pusu, yumuşak tepe katmanları."""
    nz = Perlin(1717)
    sky = ramp(v, [(0, "#e9eef4"), (0.5, "#dbe6ef"), (0.65, "#cfdde8")])
    add_glow(sky, u, v, "#ffffff", 1.1, 0.5, 0.6, 0.2, 0.4)
    specs = [
        (0.58, 0.020, 0.6, 0.4, "#b9cbd9", "#aabfcf", 0.08),
        (0.66, 0.030, 0.45, 1.9, "#9fb6c9", "#8fa9be", 0.08),
        (0.75, 0.035, 0.38, 3.1, "#849fb6", "#7290aa", 0.06),
        (0.86, 0.045, 0.30, 0.9, "#67849f", "#56738f", 0.05),
    ]
    layers = [(lambda uu, b=b, a=a, f=f, ph=ph, i=i: ridge_curve(uu, nz, b, a, f, ph, 0.025, 1.4, i * 3.7), top, bot, rim)
              for i, (b, a, f, ph, top, bot, rim) in enumerate(specs)]
    hills = layered_hills(u, v, nz, layers)
    first = ridge_curve(u[0], nz, specs[0][0], specs[0][1], specs[0][2], specs[0][3], 0.025, 1.4, 0)[None, :]
    img = mix(sky, hills, smoothstep(-1.5 / RH, 1.5 / RH, v - first))
    fog = np.exp(-((v - 0.7) / 0.14) ** 2) * (0.6 + 0.4 * nz.fbm(u * 2.2, v * 6.0, 3))
    img = mix(img, solid(hexc("#eef3f7")), fog * 0.35)
    return soft_shoulder(img, 0.85)


def wp_inci(u, v):
    """İnci — inci beyazı ipek kıvrımları; pastel yanardöner yansımalar (gündüz)."""
    nz = Perlin(1818)
    h = silk_height(u, v, nz, [
        (0.040, 0.75, -0.5, 0.3, 0.2),
        (0.014, 1.6, -0.15, 1.9, 0.1),
    ], warp=0.12, warp_scale=0.7)
    diff, spec = shade(h, light=(-0.5, -0.7, 0.7), relief=8.0, shininess=22)
    base = ramp(diff, [(0, "#b4b8c6"), (0.45, "#d8dae2"), (0.8, "#f0f0f4"), (1, "#ffffff")])
    irid = ramp(0.5 + 0.5 * np.sin(2 * np.pi * (h * 6 + u * 0.3)), [(0, "#ffe0ec"), (0.35, "#f4ecff"), (0.65, "#e0ecff"), (1, "#fff4e4")])
    img = base * mix(solid(hexc("#ffffff")), irid, 0.7)
    img += spec[..., None] * 0.18
    return soft_shoulder(img, 0.88)


def wp_safak(u, v):
    """Şafak — şeftali, gül ve leylak tonlarında açık ışık lekeleri."""
    nz = Perlin(1919)
    wu = u + 0.3 * nz.fbm(u * 0.6, v * 0.6, 3)
    wv = v + 0.3 * nz.fbm(u * 0.6 + 4.4, v * 0.6 + 8.1, 3)
    img = solid(hexc("#f5eef4"))
    for col, cx, cy, rx, ry, s in [
        ("#ffb59a", 0.35, 0.85, 0.6, 0.45, 0.55),
        ("#ff8fb8", 1.35, 0.7, 0.5, 0.4, 0.45),
        ("#b6a4ff", 1.2, 0.1, 0.55, 0.4, 0.55),
        ("#9fd2ff", 0.3, 0.1, 0.45, 0.3, 0.4),
    ]:
        g = glow(wu, wv, cx, cy, rx, ry)[..., None] * s
        img = mix(img, solid(hexc(col)), g)
    return soft_shoulder(img, 0.88)


def wp_buzul(u, v):
    """Buzul — buz mavisi zeminde buzlu cam levhalar (gündüz)."""
    nz = Perlin(2020)
    img = ramp(v, [(0, "#eaf2f8"), (1, "#d3e3ef")])
    for col, cx, cy, rx, ry, s in [("#a8d4ff", 1.35, 0.25, 0.55, 0.4, 0.6), ("#c7f0ff", 0.4, 0.85, 0.6, 0.4, 0.6)]:
        img = mix(img, solid(hexc(col)), glow(u, v, cx, cy, rx, ry)[..., None] * s)
    img = mix(img, solid(hexc("#7fb6e6")), glow(u, v, 1.1, 0.75, 0.3, 0.22)[..., None] * 0.35)
    img += (nz.fbm(u, v, 3) * 0.01)[..., None]
    shapes = [
        (1.05, 0.48, 0.66, 0.66, 0.12, 0.2, "#bfe4ff", 0.30),
        (0.52, 0.42, 0.40, 0.40, 0.09, -0.25, "#d6f2ff", 0.26),
        (1.5, 0.82, 0.32, 0.32, 0.07, 0.5, "#bfe4ff", 0.26),
    ]
    img = frosted_shapes(img, u, v, shapes, light=(-0.6, -0.8))
    img = np.minimum(img, 1.0)
    return soft_shoulder(img, 0.88)


# (id, ad, koyu mu, gece/gündüz eşi, işlev)
WALLPAPERS = [
    ("wp01", "Gece Mavisi", True, "wp20", wp_gece_mavisi),
    ("wp02", "Kuzey Işığı", True, "wp17", wp_kuzey_isigi),
    ("wp03", "Lav", True, "wp16", wp_lav),
    ("wp04", "İpek Gece", True, "wp18", wp_ipek_gece),
    ("wp05", "Boğaz Sisi", True, "wp17", wp_bogaz_sisi),
    ("wp06", "Mor Saat", True, "wp19", wp_mor_saat),
    ("wp07", "Okyanus Derinliği", True, "wp20", wp_okyanus),
    ("wp08", "Bakır Dalga", True, "wp16", wp_bakir_dalga),
    ("wp09", "Grafit", True, "wp20", wp_grafit),
    ("wp10", "Gün Batımı", True, "wp19", wp_gun_batimi),
    ("wp11", "Zümrüt", True, "wp17", wp_zumrut),
    ("wp12", "Nebula", True, "wp19", wp_nebula),
    ("wp13", "İnci Gece", True, "wp18", wp_inci_gece),
    ("wp14", "Lacivert Prizma", True, "wp20", wp_lacivert_prizma),
    ("wp15", "Ay Işığı", True, "wp16", wp_ay_isigi),
    ("wp16", "Kum Tepesi", False, "wp15", wp_kum_tepesi),
    ("wp17", "Boğaz Sabahı", False, "wp05", wp_bogaz_sabahi),
    ("wp18", "İnci", False, "wp13", wp_inci),
    ("wp19", "Şafak", False, "wp06", wp_safak),
    ("wp20", "Buzul", False, "wp14", wp_buzul),
]


# ----------------------------------------------------------------------------------------------
# Çıktı: küçültme, gren, titreşim, WebP, vurgu rengi
# ----------------------------------------------------------------------------------------------

BAYER8 = np.array([
    [0, 32, 8, 40, 2, 34, 10, 42], [48, 16, 56, 24, 50, 18, 58, 26],
    [12, 44, 4, 36, 14, 46, 6, 38], [60, 28, 52, 20, 62, 30, 54, 22],
    [3, 35, 11, 43, 1, 33, 9, 41], [51, 19, 59, 27, 49, 17, 57, 25],
    [15, 47, 7, 39, 13, 45, 5, 37], [63, 31, 55, 23, 61, 29, 53, 21],
], dtype=F) / 64.0 - 0.5 + 1 / 128.0


def finish(lin, seed: int, grain: float, dark: bool) -> Image.Image:
    srgb = lin_to_srgb(lin)
    chans = [Image.fromarray(srgb[..., c].astype(np.float32), mode="F").resize((OW, OH), Image.LANCZOS) for c in range(3)]
    out = np.stack([np.asarray(c, dtype=F) for c in chans], axis=-1) * 255.0
    rng = np.random.default_rng(seed)
    # Film greni: parlaklıkta (renk gürültüsü yok), orta tonlarda biraz daha güçlü.
    luma = out.mean(axis=2, keepdims=True) / 255.0
    amp = grain * (0.7 + 0.6 * (4 * luma * (1 - luma)))
    out += rng.standard_normal((OH, OW, 1)).astype(F) * amp
    bay = np.tile(BAYER8, (OH // 8 + 1, OW // 8 + 1))[:OH, :OW][..., None]
    out += bay
    return Image.fromarray(np.clip(np.round(out), 0, 255).astype(np.uint8), "RGB")


def encode(img: Image.Image, q: int) -> bytes:
    buf = io.BytesIO()
    img.save(buf, "WEBP", quality=q, method=6)
    return buf.getvalue()


def accent(img: Image.Image, dark: bool) -> str:
    """Görüntünün en canlı (doygun × parlak) renklerinin ortalaması → arayüz vurgusu (okunur parlaklığa çekilir)."""
    small = np.asarray(img.resize((96, 54), Image.BILINEAR), dtype=F) / 255.0
    px = small.reshape(-1, 3)
    hsv = np.array([colorsys.rgb_to_hsv(*p) for p in px], dtype=F)
    score = hsv[:, 1] ** 1.2 * hsv[:, 2] ** 0.8
    top = px[score >= np.quantile(score, 0.9)]
    r, g, b = top.mean(axis=0)
    h, s, val = colorsys.rgb_to_hsv(r, g, b)
    if s < 0.12:  # nötr görüntü: hafif soğuk gümüş
        h, s = 0.6, max(s, 0.10)
    s = min(max(s, 0.45 if s >= 0.12 else s), 0.85)
    val = 0.92 if dark else 0.62
    r, g, b = colorsys.hsv_to_rgb(h, s, val)
    return "#%02X%02X%02X" % (round(r * 255), round(g * 255), round(b * 255))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("ids", nargs="*")
    ap.add_argument("--out", default=DEFAULT_OUT)
    ap.add_argument("--grain", type=float, default=1.3)
    args = ap.parse_args()
    os.makedirs(args.out, exist_ok=True)
    u, v = grid()
    meta_path = os.path.join(args.out, "wallpapers.json")
    existing = {}
    if os.path.exists(meta_path):
        try:
            existing = {e["id"]: e for e in json.load(open(meta_path, encoding="utf-8"))["wallpapers"]}
        except Exception:
            existing = {}
    total = 0
    for idx, (wid, name, dark, pair, fn) in enumerate(WALLPAPERS):
        path = os.path.join(args.out, wid + ".webp")
        if args.ids and wid not in args.ids:
            if os.path.exists(path):
                total += os.path.getsize(path)
            continue
        lin = fn(u, v).astype(F)
        img = finish(lin, seed=7000 + idx, grain=args.grain, dark=dark)
        # Açık zeminlerde WebP parlak düz alanları daha kaba nicemler; dosyalar küçük olduğundan kalite artırılır.
        q = QUALITY if dark else QUALITY_LIGHT
        data = encode(img, q)
        while len(data) > MAX_BYTES and q > 60:
            q -= 4
            data = encode(img, q)
        with open(path, "wb") as fh:
            fh.write(data)
        total += len(data)
        entry = {"id": wid, "name": name, "dark": dark, "pair": pair, "accent": accent(img, dark)}
        # El ile ayarlanmış tema (vurgu, kart/cam tonu, kontrast, tuş stili önerisi) yeniden üretimde korunur.
        for keep in ("theme", "style", "collection"):
            if keep in existing.get(wid, {}):
                entry[keep] = existing[wid][keep]
        existing[wid] = entry
        print(f"{wid} {name:<20} q={q} {len(data) / 1024:6.1f} KB  accent={existing[wid]['accent']}", flush=True)
    entries = [existing[w[0]] for w in WALLPAPERS if w[0] in existing]
    # Başka araçların eklediği koleksiyonlar (ör. tools/hmi_theme_import.py → "HMI Kit") korunur.
    own = {w[0] for w in WALLPAPERS}
    entries += [e for k, e in existing.items() if k not in own]
    with open(meta_path, "w", encoding="utf-8") as fh:
        json.dump({"version": 2, "default": "wp01", "defaultLight": "wp17", "wallpapers": entries},
                  fh, ensure_ascii=False, indent=1)
        fh.write("\n")
    print(f"toplam {total / 1024:.0f} KB ({len(entries)} giriş)")


if __name__ == "__main__":
    sys.exit(main())
