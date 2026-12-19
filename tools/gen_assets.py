#!/usr/bin/env python3
"""
ShutterRig asset generator.

  python3 tools/gen_assets.py            # textures + models + particle + lang-free json
  python3 tools/gen_assets.py --preview  # also renders preview PNGs into build/preview/

All geometry is authored in millimetres and converted with MM (1 model unit = 7.5 mm),
using the measured sizes of the reference gear:
  - body   : a6400-class APS-C mirrorless, 120 x 66.9 x 59.7 mm, rangefinder layout
  - lens   : 18-50 F2.8 DC DN class standard zoom, dia ~65 x 74.5 mm + petal hood
  - flash  : TT350-class mini speedlite, 62 x 140 x 38 mm (W x H x D)
  - grip   : shooting-grip / mini tripod class, 49.5 x 173 x 42 mm
  - finder : oversize semi-oval eyecup, 3" LCD loupe
Cylinders are built from 8 overlapping strips (16-gon), hoods/eyecups from 16 thin panels so
they stay hollow. No brand marks are painted anywhere.
"""
import json, math, os, sys
import numpy as np
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "src/main/resources/assets/shutter_rig")
TEX_DIR = os.path.join(ASSETS, "textures/item/rig")
MODEL_DIR = os.path.join(ASSETS, "models/item")
NS = "shutter_rig"
MM = 1.0 / 7.5
T16 = math.tan(math.radians(11.25))
T8 = math.tan(math.radians(22.5))

TEXTURES = {}   # name -> PIL image


def rnd(seed):
    return np.random.default_rng(seed)


# ----------------------------------------------------------------------------------------------
# tiny 3x5 pixel font for printed markings
FONT = {
    "0": ["111", "101", "101", "101", "111"], "1": ["010", "110", "010", "010", "111"],
    "2": ["111", "001", "111", "100", "111"], "3": ["111", "001", "011", "001", "111"],
    "4": ["101", "101", "111", "001", "001"], "5": ["111", "100", "111", "001", "111"],
    "6": ["111", "100", "111", "101", "111"], "7": ["111", "001", "010", "010", "010"],
    "8": ["111", "101", "111", "101", "111"], "9": ["111", "101", "111", "001", "111"],
    "M": ["101", "111", "111", "101", "101"], "F": ["111", "100", "110", "100", "100"],
    "A": ["010", "101", "111", "101", "101"], "O": ["111", "101", "101", "101", "111"],
    "N": ["101", "111", "111", "111", "101"], "T": ["111", "010", "010", "010", "010"],
    "W": ["101", "101", "111", "111", "101"], "X": ["101", "101", "010", "101", "101"],
    "C": ["111", "100", "100", "100", "111"], "-": ["000", "000", "111", "000", "000"],
    ".": ["000", "000", "000", "000", "010"], ":": ["000", "010", "000", "010", "000"],
    " ": ["000", "000", "000", "000", "000"],
    "S": ["111", "100", "111", "001", "111"], "B": ["110", "101", "110", "101", "110"],
    "Y": ["101", "101", "010", "010", "010"], "K": ["101", "110", "100", "110", "101"],
    "P": ["111", "101", "111", "100", "100"], "H": ["101", "101", "111", "101", "101"],
    "I": ["111", "010", "010", "010", "111"], "/": ["001", "001", "010", "100", "100"],
    "E": ["111", "100", "110", "100", "111"], "R": ["110", "101", "110", "101", "101"],
    "L": ["100", "100", "100", "100", "111"], "V": ["101", "101", "101", "101", "010"],
    "D": ["110", "101", "101", "101", "110"],
}


def draw_text(arr, x, y, text, color):
    cx = x
    for ch in text:
        g = FONT.get(ch, FONT[" "])
        for j, row in enumerate(g):
            for i, c in enumerate(row):
                if c == "1" and 0 <= y + j < arr.shape[0] and 0 <= cx + i < arr.shape[1]:
                    arr[y + j, cx + i] = color
        cx += 4


def text_width(text):
    return len(text) * 4 - 1


# ----------------------------------------------------------------------------------------------
# texture helpers (RGBA uint8 arrays)
def solid(w, h, rgb, noise=0, seed=0, alpha=255):
    a = np.zeros((h, w, 4), np.float32)
    a[..., :3] = rgb
    if noise:
        n = rnd(seed).normal(0, noise, (h, w, 1))
        a[..., :3] += n
    a[..., 3] = alpha
    return a


def finish(a):
    return np.clip(a, 0, 255).astype(np.uint8)


def save_tex(name, a):
    img = Image.fromarray(finish(a), "RGBA")
    TEXTURES[name] = img
    os.makedirs(TEX_DIR, exist_ok=True)
    img.save(os.path.join(TEX_DIR, name + ".png"))


def radial_tex(name, size, fn, ss=4):
    """fn(r, theta) -> (r,g,b,a) arrays; r normalised so 1.0 = edge of the disc (inscribed)."""
    n = size * ss
    yy, xx = np.mgrid[0:n, 0:n].astype(np.float32)
    cx = (n - 1) / 2.0
    dx, dy = (xx - cx) / (n / 2.0), (yy - cx) / (n / 2.0)
    r = np.sqrt(dx * dx + dy * dy)
    th = np.arctan2(dy, dx)
    rgba = fn(r, th)
    img = np.stack(rgba, -1).astype(np.float32)
    img = img.reshape(size, ss, size, ss, 4).mean(axis=(1, 3))
    save_tex(name, img)


def band(r, a, b):
    return ((r >= a) & (r < b)).astype(np.float32)


def mix(*pairs, base=(0, 0, 0)):
    """pairs: (mask, (r,g,b)) painted in order."""
    out = [np.full_like(pairs[0][0], base[i]) for i in range(3)]
    for m, col in pairs:
        for i in range(3):
            c = col[i] if np.isscalar(col[i]) else col[i]
            out[i] = out[i] * (1 - m) + m * c
    return out


def make_textures():
    # --- body shell & trim --------------------------------------------------------------------
    a = solid(32, 32, (40, 41, 45), noise=3.0, seed=1)
    a[..., :3] += rnd(2).normal(0, 1.5, (32, 32, 1)) * (rnd(3).random((32, 32, 1)) > 0.85)
    save_tex("body_matte", a)

    # pebbled grip leather: voronoi edges
    pts = rnd(4).random((40, 2)) * 32
    yy, xx = np.mgrid[0:32, 0:32]
    d = np.full((32, 32), 1e9); d2 = np.full((32, 32), 1e9)
    for ox in (-32, 0, 32):
        for oy in (-32, 0, 32):
            for p in pts:
                dd = (xx - p[0] - ox) ** 2 + (yy - p[1] - oy) ** 2
                m = dd < d
                d2 = np.where(m, d, np.minimum(d2, dd)); d = np.where(m, dd, d)
    edge = np.clip((np.sqrt(d2) - np.sqrt(d)) / 2.2, 0, 1)
    a = solid(32, 32, (24, 24, 26))
    a[..., :3] += (edge[..., None] * 13.0) - 4 + rnd(5).normal(0, 1.2, (32, 32, 1))
    save_tex("leather", a)

    save_tex("rubber", solid(32, 32, (24, 23, 23), noise=1.6, seed=6))

    a = solid(32, 32, (176, 180, 186))
    a[..., :3] += rnd(7).normal(0, 9, (32, 1, 1)) + rnd(8).normal(0, 3, (32, 32, 1))
    save_tex("metal_silver", a)
    a = solid(32, 32, (58, 61, 66), noise=3, seed=9)
    a[..., :3] += rnd(10).normal(0, 4, (32, 1, 1))
    save_tex("metal_dark", a)
    a = solid(32, 32, (40, 41, 45), noise=2, seed=11)
    a[0, :, :3] += 18; a[:, 0, :3] += 10; a[-1, :, :3] -= 8
    save_tex("button", a)

    # knurl: vertical ridges (u = circumferential, ridges run along v)
    a = solid(16, 16, (22, 23, 25))
    for x in range(16):
        a[:, x, :3] += [16, 7, -3, 7][x % 4]
    save_tex("knurl", a)

    # sensor: iridescent dichroic stack
    yy, xx = np.mgrid[0:32, 0:48].astype(np.float32)
    t = (xx / 47 + yy / 31) / 2
    a = np.zeros((32, 48, 4), np.float32)
    a[..., 0] = 70 + 60 * np.sin(t * 5.0 + 0.5) ** 2
    a[..., 1] = 40 + 90 * np.sin(t * 4.0 + 2.1) ** 2
    a[..., 2] = 110 + 90 * np.sin(t * 3.0 + 1.0) ** 2
    a[..., :3] *= 0.85
    a[(xx.astype(int) % 2 == 0) & (yy.astype(int) % 2 == 0), :3] *= 0.92
    a[..., 3] = 255
    a[:1, :, :3] = 18; a[-1:, :, :3] = 18; a[:, :1, :3] = 18; a[:, -1:, :3] = 18
    save_tex("sensor", a)

    # LCD: dark gloss with a diagonal reflection + faint guide lines
    yy, xx = np.mgrid[0:40, 0:64].astype(np.float32)
    a = solid(64, 40, (13, 15, 17))
    refl = np.clip(1.0 - np.abs((xx * 0.55 + yy) - 26) / 14.0, 0, 1) ** 2
    a[..., :3] += refl[..., None] * np.array([22, 25, 30])
    a[..., :3] += (1 - yy[..., None] / 40.0) * 6
    a[0, :, :3] = 34; a[-1, :, :3] = 34; a[:, 0, :3] = 34; a[:, -1, :3] = 34
    save_tex("lcd", a)

    yy, xx = np.mgrid[0:16, 0:16].astype(np.float32)
    a = solid(16, 16, (9, 11, 16))
    a[..., :3] += np.clip(1 - np.hypot(xx - 5, yy - 4) / 5, 0, 1)[..., None] * np.array([30, 48, 70])
    save_tex("evf_glass", a)

    a = solid(16, 16, (30, 31, 34), noise=1.5, seed=12)
    for y in range(2, 15, 3):
        for x in range(2, 15, 3):
            a[y, x, :3] = 8
    save_tex("grille", a)

    a = solid(32, 16, (20, 21, 23), noise=1.5, seed=13)
    for x in range(4, 29, 3):
        a[5:11, x, :3] = (196, 158, 74)
    save_tex("shoe_contacts", a)

    a = solid(32, 32, (25, 24, 24), noise=1.4, seed=14)
    a[3, 3:29, :3] -= 10; a[28, 3:29, :3] -= 10; a[3:29, 3, :3] -= 10; a[3:29, 28, :3] -= 10
    save_tex("port_door", a)

    a = solid(64, 32, (30, 31, 34), noise=2.5, seed=15)
    yy, xx = np.mgrid[0:32, 0:64].astype(np.float32)
    ring = np.abs(np.hypot(xx - 29, yy - 16) - 3.2) < 0.9
    a[ring, :3] = (120, 124, 130)
    a[np.hypot(xx - 29, yy - 16) < 2.2, :3] = (14, 14, 15)
    a[4, 44:62, :3] -= 12; a[27, 44:62, :3] -= 12; a[4:28, 44, :3] -= 12; a[4:28, 61, :3] -= 12
    save_tex("body_bottom", a)

    yy, xx = np.mgrid[0:16, 0:16].astype(np.float32)
    a = solid(16, 16, (120, 70, 20))
    a[..., :3] += np.clip(1 - np.hypot(xx - 6, yy - 6) / 8, 0, 1)[..., None] * np.array([110, 90, 40])
    save_tex("af_lamp", a)

    # --- radial caps (16-fold symmetric so the 8 rotated strips line up) --------------------
    def mount_face(r, th):
        c = mix((band(r, 0.0, 0.74), (11, 11, 13)),
                (band(r, 0.74, 0.79), (34, 35, 38)),
                (band(r, 0.79, 0.97), (186, 190, 196)),
                (band(r, 0.97, 9), (60, 62, 66)), base=(0, 0, 0))
        chrome = band(r, 0.79, 0.97) * (20 * np.sin((r - 0.79) / 0.18 * math.pi * 2))
        c = [c[0] + chrome, c[1] + chrome, c[2] + chrome]
        deep = band(r, 0, 0.74) * (r / 0.74) * 10
        c = [c[i] + deep for i in range(3)]
        return c + [np.full_like(r, 255)]
    radial_tex("mount_face", 64, mount_face)

    def dial_cap(r, th):
        lathe = np.sin(r * 90) * 5
        c = mix((band(r, 0, 0.92), (44, 45, 49)), (band(r, 0.92, 9), (64, 66, 70)))
        return [c[0] + lathe, c[1] + lathe, c[2] + lathe, np.full_like(r, 255)]
    radial_tex("dial_cap", 32, dial_cap)

    def wheel_face(r, th):
        ridges = (np.sin(th * 48) > 0).astype(np.float32)
        c = mix((band(r, 0, 0.55), (128, 131, 136)), (band(r, 0.55, 0.62), (14, 14, 16)),
                (band(r, 0.62, 9), (30, 31, 34)))
        k = band(r, 0.62, 9) * ridges * 16 + band(r, 0, 0.55) * np.sin(r * 70) * 6
        return [c[0] + k, c[1] + k, c[2] + k, np.full_like(r, 255)]
    radial_tex("wheel_face", 32, wheel_face)

    def movie_btn(r, th):
        c = mix((band(r, 0, 0.5), (36, 37, 40)), (band(r, 0.5, 0.82), (196, 36, 38)),
                (band(r, 0.82, 9), (36, 37, 40)))
        return c + [np.full_like(r, 255)]
    radial_tex("movie_btn", 16, movie_btn)

    def glass(r, core, rings, rim_r):
        g = np.clip(1 - r / rim_r, 0, 1)
        out = [np.full_like(r, core[i]) + g * 8 for i in range(3)]
        for rr, w, col in rings:
            m = np.exp(-((r - rr) / w) ** 2)
            for i in range(3):
                out[i] = out[i] + m * col[i]
        return out

    def lens_front_factory(glass_r, ring_cols, rim=(18, 18, 19), extra=None):
        def fn(r, th):
            gl = glass(r, (9, 12, 20), ring_cols, glass_r)
            ridges = (np.sin(th * 96) > 0).astype(np.float32)
            outer = [np.full_like(r, rim[i]) for i in range(3)]
            knurl = band(r, 0.90, 0.97) * ridges * 10
            outer = [outer[i] + knurl for i in range(3)]
            thread = band(r, glass_r, glass_r + 0.06)
            m_g = band(r, 0, glass_r)
            out = [outer[i] * (1 - m_g) + gl[i] * m_g for i in range(3)]
            out = [out[i] * (1 - thread) + thread * (26 + 10 * np.sin(r * 400)) for i in range(3)]
            edge = band(r, 0.97, 9)
            out = [out[i] * (1 - edge) + edge * 42 for i in range(3)]
            if extra:
                out = extra(r, th, out)
            return out + [np.full_like(r, 255)]
        return fn

    radial_tex("lens_front", 64, lens_front_factory(0.72, [(0.58, 0.05, (30, 70, 55)), (0.36, 0.06, (70, 30, 80)),
                                                         (0.12, 0.05, (60, 70, 90))]))
    radial_tex("wide_front", 64, lens_front_factory(0.84, [(0.72, 0.05, (40, 80, 60)), (0.48, 0.07, (80, 40, 90)),
                                                         (0.22, 0.06, (40, 60, 95))]))
    radial_tex("tele_front", 64, lens_front_factory(0.86, [(0.70, 0.04, (30, 55, 80)), (0.45, 0.05, (55, 85, 60)),
                                                         (0.18, 0.05, (90, 50, 80))]))

    def macro_extra(r, th, out):
        # deep recessed front: matte black well with a small glass core
        well = band(r, 0.38, 0.90)
        depth = 6 + (r - 0.38) * 18
        return [out[i] * (1 - well) + well * depth for i in range(3)]
    radial_tex("macro_front", 64, lens_front_factory(0.38, [(0.26, 0.04, (40, 80, 70)), (0.12, 0.04, (80, 40, 70))],
                                                     rim=(150, 154, 160), extra=macro_extra))

    def lens_rear(r, th):
        c = mix((band(r, 0, 0.62), (10, 22, 18)), (band(r, 0.62, 0.8), (16, 16, 17)),
                (band(r, 0.8, 9), (188, 192, 198)))
        sh = band(r, 0, 0.62) * (np.exp(-((r - 0.35) / 0.06) ** 2) * 40)
        return [c[0] + sh * 0.6, c[1] + sh, c[2] + sh * 0.8, np.full_like(r, 255)]
    radial_tex("lens_rear", 32, lens_rear)

    def loupe_glass(r, th):
        c = glass(r, (8, 12, 18), [(0.5, 0.08, (30, 60, 90)), (0.2, 0.06, (40, 80, 60))], 1.0)
        return c + [np.full_like(r, 255)]
    radial_tex("loupe_glass", 32, loupe_glass)

    def rubber_pad(r, th):
        rings = (np.sin(r * 60) > 0.3).astype(np.float32) * 6
        c = mix((band(r, 0, 0.22), (150, 154, 160)), (band(r, 0.22, 9), (26, 25, 25)))
        return [c[0] + rings * band(r, 0.22, 9), c[1] + rings * band(r, 0.22, 9),
                c[2] + rings * band(r, 0.22, 9), np.full_like(r, 255)]
    radial_tex("rubber_pad", 32, rubber_pad)

    # --- lens barrels ------------------------------------------------------------------------
    save_tex("lens_barrel", solid(32, 32, (28, 28, 30), noise=1.4, seed=20))
    a = solid(32, 32, (17, 17, 18))
    for x in range(32):  # coarse ribs, vertical (run along the lens axis)
        a[:, x, :3] += [20, 14, 2, -4][x % 4]
    a[..., :3] += rnd(21).normal(0, 1, (32, 32, 1))
    save_tex("lens_rib_coarse", a)
    a = solid(32, 32, (17, 17, 18))
    for x in range(32):
        a[:, x, :3] += [14, -3][x % 2]
    save_tex("lens_rib_fine", a)
    a = solid(32, 32, (150, 154, 161))
    a[..., :3] += rnd(22).normal(0, 6, (1, 32, 1)) + rnd(23).normal(0, 2, (32, 32, 1))
    save_tex("macro_silver", a)
    save_tex("hood_outer", solid(32, 32, (30, 30, 32), noise=1.2, seed=24))
    save_tex("hood_inner", solid(32, 32, (9, 9, 10), noise=2.2, seed=25))
    save_tex("badge_silver", solid(8, 8, (200, 204, 210), noise=6, seed=26))
    save_tex("index_white", solid(8, 8, (236, 236, 232)))
    save_tex("accent_orange", solid(8, 8, (232, 120, 32)))

    def scale_tex(name, labels, rgb=(19, 19, 20)):
        a = solid(16 * len(labels), 8, rgb, noise=1.2, seed=27)
        for i, lab in enumerate(labels):
            x0 = i * 16 + (16 - text_width(lab)) // 2
            draw_text(a, x0, 1, lab, (225, 225, 220, 255))
            a[7, i * 16 + 7: i * 16 + 9, :3] = 225
        save_tex(name, a)
    scale_tex("scale_std", ["18", "24", "35", "50"])
    scale_tex("scale_tele", ["70", "135", "200", "350"])
    scale_tex("scale_wide", ["10", "12", "14", "18"])

    a = solid(32, 32, (20, 20, 21), noise=1.2, seed=28)
    for k, y0 in enumerate((5, 18)):
        a[y0:y0 + 9, 9:23, :3] = 10
        a[y0 + 1:y0 + 8, (10 if k == 0 else 16):(16 if k == 0 else 22), :3] = (110, 112, 118)
    draw_text(a, 2, 1, "AF", (210, 210, 205, 255))
    draw_text(a, 2, 14, "ON", (210, 210, 205, 255))
    save_tex("tele_switch", a)

    # --- flash ---------------------------------------------------------------------------------
    save_tex("flash_body", solid(32, 32, (27, 27, 29), noise=1.6, seed=30))
    a = solid(32, 20, (228, 228, 222))
    for y in range(20):
        a[y, :, :3] -= (y % 3 == 0) * 16
    a[:, :2, :3] -= 18; a[:, -2:, :3] -= 18
    save_tex("flash_fresnel", a)
    a = solid(16, 16, (110, 16, 18))
    a[..., :3] += np.clip(1 - np.hypot(*(np.mgrid[0:16, 0:16] - 6)) / 9, 0, 1)[..., None] * np.array([80, 20, 20])
    save_tex("flash_sensor", a)
    a = solid(64, 64, (26, 26, 28), noise=1.2, seed=31)
    a[4:22, 6:58, :3] = (12, 12, 13)
    a[6:20, 8:56, :3] = (176, 120, 38)               # amber back-lit LCD
    draw_text(a, 10, 8, "M 1-16", (60, 36, 8, 255))
    draw_text(a, 10, 14, "24MM", (60, 36, 8, 255))
    for i, x in enumerate((8, 22, 36, 50)):
        a[27:33, x:x + 8, :3] = (48, 49, 53)
    yy, xx = np.mgrid[0:64, 0:64]
    dial = np.hypot(xx - 32, yy - 46)
    a[dial < 10, :3] = (40, 41, 45)
    a[(dial < 10) & (np.sin(np.arctan2(yy - 46, xx - 32) * 24) > 0), :3] += 10
    a[dial < 4.5, :3] = (62, 64, 68)
    a[42:50, 6:14, :3] = (168, 30, 30)              # test / power
    save_tex("flash_panel", a)
    a = solid(32, 32, (26, 26, 28), noise=1.2, seed=32)
    a[5:12, 6:26, :3] = (170, 116, 36)
    for x in (6, 14, 22):
        a[18:23, x:x + 5, :3] = (50, 51, 55)
    save_tex("flash_mini_panel", a)
    a = solid(32, 32, (70, 73, 78), noise=2, seed=33)
    for x in range(6, 27, 4):
        a[10:22, x, :3] = (190, 150, 70)
    save_tex("flash_foot", a)

    # --- grip / cage / finder ------------------------------------------------------------------
    a = solid(32, 32, (25, 25, 27), noise=1.4, seed=40)
    a[:, 10, :3] -= 9; a[:, 21, :3] -= 9                # tripod leg seams
    save_tex("grip_body", a)
    a = solid(32, 32, (25, 25, 27), noise=1.2, seed=41)
    a[3:9, 6:26, :3] = (46, 47, 51); draw_text(a, 8, 4, "T  W", (200, 200, 196, 255))
    yy, xx = np.mgrid[0:32, 0:32]
    a[np.hypot(xx - 10, yy - 17) < 3.4, :3] = (50, 51, 55)
    a[np.hypot(xx - 22, yy - 17) < 3.4, :3] = (178, 34, 36)
    a[np.hypot(xx - 16, yy - 26) < 2.4, :3] = (50, 51, 55)
    save_tex("grip_panel", a)
    a = solid(32, 32, (34, 35, 39), noise=2, seed=42)
    for y in range(4, 32, 8):
        for x in range(4, 32, 8):
            d = np.hypot(xx - x, yy - y)
            a[d < 2.0, :3] = 10
            a[(d >= 2.0) & (d < 2.6), :3] += 18
    save_tex("cage", a)
    a = solid(32, 32, (34, 35, 39), noise=2, seed=43)
    a[10:13, :, :3] = 14; a[20:23, :, :3] = 14; a[9, :, :3] += 22; a[19, :, :3] += 22
    save_tex("cage_rail", a)
    save_tex("loupe_body", solid(32, 32, (28, 28, 30), noise=1.5, seed=44))


# ----------------------------------------------------------------------------------------------
# model building
FACE_DIRS = ("north", "south", "east", "west", "up", "down")


class Model:
    def __init__(self, name):
        self.name = name
        self.elements = []
        self.textures = {}

    def t(self, key):
        self.textures[key] = f"{NS}:block/{key}" if key.startswith(("wb_", "lt_")) else f"{NS}:item/rig/{key}"
        return "#" + key

    def box(self, frm, to, mat, faces=None, skip=(), uv_scale=1.0, rot=None, over=None, name=None):
        """mat: texture key for all faces; over: {face: key | (key, uv) | (key, uv, rotation)}"""
        frm = [round(v, 4) for v in frm]; to = [round(v, 4) for v in to]
        el = {"from": frm, "to": to, "faces": {}}
        if name:
            el["name"] = name
        if rot:
            el["rotation"] = rot
        dims = {"north": (to[0] - frm[0], to[1] - frm[1]), "south": (to[0] - frm[0], to[1] - frm[1]),
                "east": (to[2] - frm[2], to[1] - frm[1]), "west": (to[2] - frm[2], to[1] - frm[1]),
                "up": (to[0] - frm[0], to[2] - frm[2]), "down": (to[0] - frm[0], to[2] - frm[2])}
        use = faces if faces else FACE_DIRS
        for f in use:
            if f in skip:
                continue
            key, uv, frot = mat, None, 0
            if over and f in over:
                o = over[f]
                if o is None:
                    continue
                if isinstance(o, str):
                    key = o
                else:
                    key = o[0]; uv = o[1] if len(o) > 1 else None; frot = o[2] if len(o) > 2 else 0
            if uv is None:
                w, h = dims[f]
                uv = [0, 0, round(min(16, max(0.01, w * uv_scale)), 3), round(min(16, max(0.01, h * uv_scale)), 3)]
            face = {"uv": uv, "texture": self.t(key)}
            if frot:
                face["rotation"] = frot
            el["faces"][f] = face
        self.elements.append(el)
        return el

    def rbox(self, frm, to, b, mat, axis="z", over=None, skip=()):
        """box with chamfered edges parallel to `axis` (union of two slabs)."""
        x0, y0, z0 = frm; x1, y1, z1 = to
        if axis == "z":
            self.box([x0 + b, y0, z0], [x1 - b, y1, z1], mat, over=over, skip=skip)
            self.box([x0, y0 + b, z0 + 0.002], [x1, y1 - b, z1 - 0.002], mat, over=over,
                     skip=tuple(skip) + ("up", "down"))
        elif axis == "y":
            self.box([x0 + b, y0, z0], [x1 - b, y1, z1], mat, over=over, skip=skip)
            self.box([x0, y0 + 0.002, z0 + b], [x1, y1 - 0.002, z1 - b], mat, over=over,
                     skip=tuple(skip) + ("north", "south"))
        else:
            self.box([x0, y0 + b, z0], [x1, y1 - b, z1], mat, over=over, skip=skip)
            self.box([x0 + 0.002, y0, z0 + b], [x1 - 0.002, y1, z1 - b], mat, over=over,
                     skip=tuple(skip) + ("east", "west"))

    # 16-gon solid cylinder along an axis, built from 8 strips
    def cyl(self, axis, c1, c2, r, a0, a1, side, cap_lo=None, cap_hi=None, side_scale=(1.0, 1.0),
            side_over=None, segs=16):
        """axis 'z': c1=x c2=y, extent a0..a1 along z.  cap_lo = face at a0 side, cap_hi at a1 side.
        side_over: {angle_deg: (key, uv)} overrides individual outer faces (angle measured from +first-axis
        toward +second-axis, right-hand about the cylinder axis)."""
        w = r * (T16 if segs == 16 else T8)
        if segs == 16:
            strips = [("A", 0), ("A", 22.5), ("A", 45), ("B", -22.5), ("B", 0), ("B", 22.5), ("B", 45), ("A", -22.5)]
        else:
            strips = [("A", 0), ("A", 45), ("B", 0), ("B", 45)]
        su, sa = side_scale
        circ = round(min(16, 2 * w * su * 2), 3)
        ax_len = round(min(16, abs(a1 - a0) * sa), 3)
        for k, (base, ang) in enumerate(strips):
            e = k * 0.0025
            lo, hi = a0 - e, a1 + e
            if axis == "z":
                if base == "A":
                    frm, to = [c1 - r, c2 - w, lo], [c1 + r, c2 + w, hi]
                    pos, neg, lo_f, hi_f, rot_side = "east", "west", "north", "south", 90
                else:
                    frm, to = [c1 - w, c2 - r, lo], [c1 + w, c2 + r, hi]
                    pos, neg, lo_f, hi_f, rot_side = "up", "down", "north", "south", 0
                origin = [c1, c2, (a0 + a1) / 2]
            elif axis == "y":
                # first axis x, second axis z.  rotation about +y maps +z -> +x, so angle sign flips
                if base == "A":
                    frm, to = [c1 - r, lo, c2 - w], [c1 + r, hi, c2 + w]
                    pos, neg, lo_f, hi_f, rot_side = "east", "west", "down", "up", 0
                else:
                    frm, to = [c1 - w, lo, c2 - r], [c1 + w, hi, c2 + r]
                    pos, neg, lo_f, hi_f, rot_side = "south", "north", "down", "up", 0
                origin = [c1, (a0 + a1) / 2, c2]
            else:  # axis x: first axis y, second axis z
                if base == "A":
                    frm, to = [lo, c1 - r, c2 - w], [hi, c1 + r, c2 + w]
                    pos, neg, lo_f, hi_f, rot_side = "up", "down", "west", "east", 90
                else:
                    frm, to = [lo, c1 - w, c2 - r], [hi, c1 + w, c2 + r]
                    pos, neg, lo_f, hi_f, rot_side = "south", "north", "west", "east", 0
                origin = [(a0 + a1) / 2, c1, c2]
            over = {}
            base_ang = 0 if base == "A" else 90
            for face, face_ang in ((pos, base_ang + ang), (neg, base_ang + ang + 180)):
                fa = face_ang % 360
                if side_over and round(fa, 1) in side_over:
                    key, uv = side_over[round(fa, 1)]
                    over[face] = (key, uv, 0)
                else:
                    over[face] = (side, [0, 0, circ, ax_len], rot_side)
            capw = 8 * w / r
            cap_uv = [0, 8 - capw, 16, 8 + capw] if base == "A" else [8 - capw, 0, 8 + capw, 16]
            if axis == "x":
                cap_uv = [8 - capw, 0, 8 + capw, 16] if base == "A" else [0, 8 - capw, 16, 8 + capw]
            over[lo_f] = (cap_lo, cap_uv) if cap_lo else None
            over[hi_f] = (cap_hi, cap_uv) if cap_hi else None
            rot = None
            if ang != 0:
                rot = {"origin": [round(v, 4) for v in origin], "axis": axis, "angle": ang}
            self.box(frm, to, side, faces=(pos, neg, lo_f, hi_f), over=over, rot=rot)

    # hollow 16-panel tube along z
    def tube_z(self, cx, cy, r, t, z_back, z_front_fn, outer, inner, edge, back_edge=None):
        """z_front_fn(angle_deg) -> front z (smaller z = further forward). z_back = rear edge."""
        hw = r * T16
        table = {0: ("R", 0), 22.5: ("R", 22.5), 45: ("R", 45), 67.5: ("T", -22.5), 90: ("T", 0),
                 112.5: ("T", 22.5), 135: ("T", 45), 157.5: ("L", -22.5), 180: ("L", 0), 202.5: ("L", 22.5),
                 225: ("L", 45), 247.5: ("D", -22.5), 270: ("D", 0), 292.5: ("D", 22.5), 315: ("D", 45),
                 337.5: ("R", -22.5)}
        for k, (angle, (base, rot)) in enumerate(sorted(table.items())):
            zf = z_front_fn(angle) - (k % 2) * 0.002
            zb = z_back + (k % 2) * 0.002
            if base == "R":
                frm, to = [cx + r - t, cy - hw, zf], [cx + r, cy + hw, zb]; of, inf = "east", "west"
            elif base == "L":
                frm, to = [cx - r, cy - hw, zf], [cx - r + t, cy + hw, zb]; of, inf = "west", "east"
            elif base == "T":
                frm, to = [cx - hw, cy + r - t, zf], [cx + hw, cy + r, zb]; of, inf = "up", "down"
            else:
                frm, to = [cx - hw, cy - r, zf], [cx + hw, cy - r + t, zb]; of, inf = "down", "up"
            over = {of: outer, inf: inner, "north": edge, "south": back_edge or edge}
            r_ = None
            if rot:
                r_ = {"origin": [cx, cy, round((zf + zb) / 2, 4)], "axis": "z", "angle": rot}
            self.box(frm, to, outer, faces=(of, inf, "north", "south"), over=over, rot=r_)

    def bounds(self):
        lo = np.array([1e9] * 3); hi = -lo
        for el in self.elements:
            lo = np.minimum(lo, el["from"]); hi = np.maximum(hi, el["to"])
        return lo, hi

    def json(self, parent=None, display=None, particle=None):
        d = {}
        if parent:
            d["parent"] = parent
        tex = dict(self.textures)
        tex["particle"] = particle or next(iter(tex.values()))
        d["textures"] = tex
        if display:
            d["display"] = display
        d["elements"] = self.elements
        return d

    def save(self, path, **kw):
        full = os.path.join(MODEL_DIR, path + ".json")
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w") as f:
            json.dump(self.json(**kw), f, indent=1)


def zc(anchor_z, d_mm):
    """distance in front of an anchor plane (lens mounts face -z)"""
    return anchor_z - d_mm * MM


# ----------------------------------------------------------------------------------------------
# camera body (a6400-class)   x: 0..16 (grip at +x, viewed from behind)  y: 4..12.6  z: front 6 / back 10
MOUNT_C = (7.2, 8.9)
MOUNT_Z = 5.5


def build_body():
    m = Model("camera_body_base")
    # shell
    m.rbox([0.0, 4.0, 6.0], [16.0, 12.6, 10.0], 0.35, "body_matte", axis="z",
           over={"down": ("body_bottom", [0, 0, 16, 16])})
    m.box([0.35, 12.6, 6.25], [15.65, 12.68, 9.75], "body_matte", skip=("down",))           # top plate lip
    # grip (leather) protruding forward
    m.rbox([12.15, 4.3, 3.45], [15.7, 11.75, 6.0], 0.4, "leather", axis="y")
    m.rbox([12.45, 4.55, 3.04], [15.4, 11.45, 3.45], 0.35, "leather", axis="y", skip=("south",))
    m.box([11.8, 4.6, 3.9], [12.15, 11.4, 6.0], "leather", skip=("east",))                   # finger curve
    m.box([12.3, 11.75, 3.6], [15.55, 12.15, 6.0], "body_matte", skip=("down",))            # grip top
    # shutter release + power collar
    m.cyl("y", 13.9, 4.55, 0.85, 12.15, 12.32, "knurl", cap_hi="dial_cap", cap_lo="dial_cap")
    m.cyl("y", 13.9, 4.55, 0.55, 12.32, 12.58, "metal_silver", cap_hi="dial_cap")
    m.box([13.55, 12.15, 3.25], [14.25, 12.3, 3.75], "metal_dark")                          # power lever
    # top controls: C1, movie, mode dial, control dial
    m.cyl("y", 12.3, 8.0, 0.38, 12.6, 12.78, "button", cap_hi="dial_cap", segs=8)
    m.cyl("y", 11.0, 8.9, 0.34, 12.6, 12.74, "button", cap_hi="movie_btn", segs=8)
    m.cyl("y", 13.65, 8.55, 1.15, 12.62, 13.38, "knurl", cap_hi="dial_cap")
    m.cyl("y", 13.65, 9.45, 1.25, 12.1, 12.6, "knurl", cap_hi="dial_cap", cap_lo="dial_cap")
    # multi-interface hot shoe
    m.box([6.05, 12.6, 6.6], [8.35, 12.75, 9.45], "metal_dark", skip=("down",))
    m.box([6.5, 12.75, 6.9], [7.9, 12.77, 8.1], "shoe_contacts", faces=("up",), over={"up": ("shoe_contacts", [0, 0, 16, 16])})
    m.box([5.95, 12.75, 6.6], [6.3, 12.98, 9.45], "metal_silver")
    m.box([8.1, 12.75, 6.6], [8.45, 12.98, 9.45], "metal_silver")
    m.box([5.95, 12.98, 6.6], [6.6, 13.06, 9.45], "metal_silver")
    m.box([7.8, 12.98, 6.6], [8.45, 13.06, 9.45], "metal_silver")
    # mic / speaker grilles
    m.box([4.0, 12.68, 6.7], [5.1, 12.7, 7.4], "grille", faces=("up",), over={"up": ("grille", [0, 0, 16, 16])})
    m.box([9.3, 12.68, 6.7], [10.4, 12.7, 7.4], "grille", faces=("up",), over={"up": ("grille", [0, 0, 16, 16])})
    m.box([1.2, 12.68, 8.6], [3.2, 12.7, 9.4], "grille", faces=("up",), over={"up": ("grille", [0, 0, 16, 16])})
    # E-mount
    mx, my = MOUNT_C
    m.cyl("z", mx, my, 3.75, 5.86, 6.0, "body_matte", cap_lo="body_matte")
    m.cyl("z", mx, my, 3.5, MOUNT_Z, 5.86, "metal_silver", cap_lo="mount_face")
    m.box([mx - 1.8, my - 1.25, MOUNT_Z - 0.014], [mx + 1.8, my + 1.25, MOUNT_Z - 0.006], "body_matte",
          faces=("north",), over={"north": ("rubber", [0, 0, 4, 4])})
    m.box([mx - 1.565, my - 1.04, MOUNT_Z - 0.022], [mx + 1.565, my + 1.04, MOUNT_Z - 0.016], "sensor",
          faces=("north",), over={"north": ("sensor", [0, 0, 16, 16])})
    m.cyl("z", 11.15, 6.05, 0.42, 5.62, 6.0, "metal_silver", cap_lo="dial_cap", segs=8)       # lens release
    m.box([10.9, 11.3, 5.94], [11.6, 11.95, 6.0], "af_lamp", faces=("north",), over={"north": ("af_lamp", [0, 0, 16, 16])})
    # strap lugs + left port door
    m.box([-0.32, 11.05, 7.6], [0.0, 11.75, 8.45], "metal_silver", skip=("east",))
    m.box([16.0, 11.05, 7.6], [16.32, 11.75, 8.45], "metal_silver", skip=("west",))
    m.box([-0.03, 5.3, 6.7], [0.0, 10.6, 9.3], "port_door", faces=("west",), over={"west": ("port_door", [0, 0, 16, 16])})
    # rear: tilting LCD
    m.box([0.85, 4.45, 10.0], [10.75, 10.45, 10.6], "body_matte", skip=("north",))
    m.box([1.1, 4.7, 10.6], [10.5, 10.2, 10.74], "lcd", faces=("south", "east", "west", "up", "down"),
          over={"south": ("lcd", [0, 0, 16, 16])})
    m.box([1.3, 10.45, 10.0], [10.3, 10.72, 10.38], "metal_dark", skip=("north",))
    # rear: EVF + eyecup
    m.box([0.55, 10.72, 10.0], [3.95, 12.45, 10.55], "body_matte", skip=("north",))
    m.rbox([0.45, 10.62, 10.55], [4.05, 12.52, 11.25], 0.25, "rubber", axis="z")
    m.box([1.1, 11.0, 11.25], [3.4, 12.15, 11.27], "evf_glass", faces=("south",), over={"south": ("evf_glass", [0, 0, 16, 16])})
    # rear: thumb rest, wheel and buttons
    m.rbox([11.0, 10.3, 10.0], [15.65, 12.3, 10.45], 0.2, "leather", axis="z", skip=("north",))
    m.cyl("z", 13.55, 6.75, 1.18, 10.0, 10.3, "knurl", cap_hi="wheel_face")
    for (bx, by, r) in ((12.25, 4.95, 0.34), (14.85, 4.95, 0.34), (14.9, 8.75, 0.36), (12.2, 8.75, 0.36),
                        (5.4, 11.75, 0.3), (14.95, 11.3, 0.32)):
        m.cyl("z", bx, by, r, 10.0, 10.16, "button", cap_hi="dial_cap", segs=8)
    m.box([11.6, 9.7, 10.0], [12.6, 10.1, 10.22], "metal_dark", skip=("north",))            # AF/MF lever
    return m


# ----------------------------------------------------------------------------------------------
# lenses.  Local anchor = (8, 8, 24): flange plane centre, lens extends toward -z.
LA = (8.0, 8.0, 24.0)


def lens_common(m, mount_r=26.0):
    cx, cy, az = LA
    m.cyl("z", cx, cy, mount_r * MM, zc(az, 2.5), zc(az, -0.15), "metal_silver", cap_hi="lens_rear")


def build_lens_std():
    m = Model("lens_sigma_18_50")
    cx, cy, az = LA
    lens_common(m)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 5.0, 30.0, "lens_barrel", cap_hi="lens_barrel")
    seg(5.0, 20.0, 32.4, "lens_barrel", cap_hi="lens_barrel")
    scale = {135.0: ("scale_std", [0, 0, 4, 16]), 112.5: ("scale_std", [4, 0, 8, 16]),
             90.0: ("scale_std", [8, 0, 12, 16]), 67.5: ("scale_std", [12, 0, 16, 16])}
    seg(20.0, 24.0, 32.6, "lens_barrel", side_over=scale)
    seg(24.0, 42.0, 33.0, "lens_rib_coarse", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(42.0, 47.0, 32.2, "lens_barrel")
    seg(47.0, 62.0, 32.8, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(62.0, 74.5, 31.6, "lens_barrel", cap_lo="lens_front")
    # badge + index marks
    r = 32.4 * MM; zb = zc(az, 12)
    m.box([cx + r - 0.02, cy - 0.26, zb - 0.26], [cx + r + 0.05, cy + 0.26, zb + 0.26], "badge_silver", skip=("west",))
    zi = zc(az, 17)
    m.box([cx - 0.07, cy + r - 0.02, zi - 0.07], [cx + 0.07, cy + r + 0.03, zi + 0.07], "index_white", skip=("down",))
    # petal hood
    hz = lambda d: zc(az, d)
    m.tube_z(cx, cy, 35.0 * MM, 2.4 * MM, hz(63), lambda a: hz(80), "hood_outer", "hood_inner", "hood_outer")
    m.tube_z(cx, cy, 40.0 * MM, 7.4 * MM, hz(79), lambda a: hz(81.2), "hood_outer", "hood_inner", "hood_outer")
    petal = {0: 92, 22.5: 94, 45: 98, 67.5: 101, 90: 102.5}

    def pf(a):
        a = a % 180
        a = 180 - a if a > 90 else a
        return hz(petal[min(petal, key=lambda k: abs(k - a))])
    m.tube_z(cx, cy, 41.2 * MM, 1.6 * MM, hz(81), pf, "hood_outer", "hood_inner", "hood_outer")
    zt = hz(70)
    m.box([cx - 0.08, cy + 35.0 * MM - 0.02, zt - 0.3], [cx + 0.08, cy + 35.0 * MM + 0.03, zt + 0.3], "index_white", skip=("down",))
    return m


def build_lens_tele():
    m = Model("lens_telephoto")
    cx, cy, az = LA
    lens_common(m)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 10.0, 34.0, "lens_barrel", cap_hi="lens_barrel")
    seg(10.0, 40.0, 38.5, "lens_barrel", cap_hi="lens_barrel")
    scale = {135.0: ("scale_tele", [0, 0, 4, 16]), 112.5: ("scale_tele", [4, 0, 8, 16]),
             90.0: ("scale_tele", [8, 0, 12, 16]), 67.5: ("scale_tele", [12, 0, 16, 16])}
    seg(40.0, 45.0, 38.7, "lens_barrel", side_over=scale)
    seg(45.0, 80.0, 39.0, "lens_rib_coarse", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(80.0, 94.0, 38.2, "lens_barrel")
    seg(94.0, 114.0, 38.8, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(114.0, 142.0, 39.2, "lens_barrel", cap_lo="tele_front", cap_hi="lens_barrel")
    # switch panel on the left side (-x)
    r = 38.5 * MM
    m.box([cx - r - 0.12, cy - 1.15, zc(az, 34)], [cx - r + 0.02, cy + 1.05, zc(az, 16)], "lens_barrel",
          over={"west": ("tele_switch", [0, 0, 16, 16])}, skip=("east",))
    # accent ring + index
    m.cyl("z", cx, cy, 39.3 * MM, zc(az, 81.5), zc(az, 80.5), "accent_orange")
    zi = zc(az, 86)
    m.box([cx - 0.08, cy + 38.2 * MM - 0.02, zi - 0.08], [cx + 0.08, cy + 38.2 * MM + 0.03, zi + 0.08], "index_white", skip=("down",))
    # round hood
    hz = lambda d: zc(az, d)
    m.tube_z(cx, cy, 42.6 * MM, 3.2 * MM, hz(130), lambda a: hz(134), "hood_outer", "hood_inner", "hood_outer")
    m.tube_z(cx, cy, 43.4 * MM, 1.6 * MM, hz(133.5), lambda a: hz(172), "hood_outer", "hood_inner", "hood_outer")
    return m


def build_lens_wide():
    m = Model("lens_wide")
    cx, cy, az = LA
    lens_common(m)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 8.0, 31.0, "lens_barrel", cap_hi="lens_barrel")
    scale = {135.0: ("scale_wide", [0, 0, 4, 16]), 112.5: ("scale_wide", [4, 0, 8, 16]),
             90.0: ("scale_wide", [8, 0, 12, 16]), 67.5: ("scale_wide", [12, 0, 16, 16])}
    seg(8.0, 12.0, 34.6, "lens_barrel", side_over=scale, cap_hi="lens_barrel")
    seg(12.0, 28.0, 35.0, "lens_rib_coarse", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(28.0, 34.0, 34.4, "lens_barrel")
    seg(34.0, 50.0, 35.0, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(50.0, 63.5, 35.0, "lens_barrel", cap_lo="wide_front")
    hz = lambda d: zc(az, d)
    m.tube_z(cx, cy, 37.6 * MM, 2.2 * MM, hz(52), lambda a: hz(64.5), "hood_outer", "hood_inner", "hood_outer")
    m.tube_z(cx, cy, 44.0 * MM, 8.6 * MM, hz(64), lambda a: hz(66), "hood_outer", "hood_inner", "hood_outer")
    petal = {0: 70, 22.5: 72, 45: 77.5, 67.5: 81.5, 90: 83}

    def pf(a):
        a = a % 180
        a = 180 - a if a > 90 else a
        return hz(petal[min(petal, key=lambda k: abs(k - a))])
    m.tube_z(cx, cy, 45.2 * MM, 1.6 * MM, hz(65.8), pf, "hood_outer", "hood_inner", "hood_outer")
    zi = zc(az, 6)
    m.box([cx - 0.08, cy + 31 * MM - 0.02, zi - 0.08], [cx + 0.08, cy + 31 * MM + 0.03, zi + 0.08], "index_white", skip=("down",))
    return m


def build_lens_macro():
    m = Model("lens_macro")
    cx, cy, az = LA
    lens_common(m)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 10.0, 29.5, "macro_silver", cap_hi="macro_silver")
    seg(10.0, 34.0, 31.0, "macro_silver", cap_hi="macro_silver")
    seg(34.0, 48.0, 31.4, "lens_rib_fine", cap_hi="macro_silver", cap_lo="macro_silver", side_scale=(2.0, 1.0))
    seg(48.0, 55.5, 30.6, "macro_silver", cap_lo="macro_front")
    m.cyl("z", cx, cy, 31.2 * MM, zc(az, 20.6), zc(az, 20.0), "lens_barrel")
    zi = zc(az, 30)
    m.box([cx - 0.08, cy + 31 * MM - 0.02, zi - 0.08], [cx + 0.08, cy + 31 * MM + 0.03, zi + 0.08], "lens_barrel", skip=("down",))
    return m


# ----------------------------------------------------------------------------------------------
# flashes.  Local anchor = (8, 2, 8): bottom centre of the hot-shoe foot.
FA = (8.0, 2.0, 8.0)


def flash_foot(m):
    cx, y0, cz = FA
    m.box([cx - 1.2, y0, cz - 1.3], [cx + 1.2, y0 + 0.27, cz + 1.3], "flash_foot",
          over={"down": ("flash_foot", [0, 0, 16, 16])})
    m.box([cx - 1.0, y0 + 0.27, cz - 1.1], [cx + 1.0, y0 + 0.6, cz + 1.1], "metal_dark")
    m.cyl("y", cx, cz, 1.45, y0 + 0.6, y0 + 1.0, "knurl", cap_hi="dial_cap", cap_lo="dial_cap")


def build_flash_speedlite():
    m = Model("flash_speedlite")
    cx, y0, cz = FA
    flash_foot(m)
    W, D = 62 * MM / 2, 38 * MM / 2
    yb0, yb1 = y0 + 1.0, y0 + 1.0 + 66 * MM
    m.rbox([cx - W, yb0, cz - D], [cx + W, yb1, cz + D], 0.35, "flash_body", axis="y")
    m.box([cx - 1.3, yb1 - 2.1, cz - D - 0.02], [cx + 1.3, yb1 - 1.0, cz - D], "flash_sensor",
          faces=("north",), over={"north": ("flash_sensor", [0, 0, 16, 16])})
    m.box([cx - W + 0.5, yb0 + 0.55, cz + D], [cx + W - 0.5, yb1 - 0.55, cz + D + 0.06], "flash_body",
          over={"south": ("flash_panel", [0, 0, 16, 16])}, skip=("north",))
    # swivel neck
    m.box([cx - 2.4, yb1, cz - 1.6], [cx + 2.4, yb1 + 0.6, cz + 1.6], "metal_dark")
    m.cyl("y", cx, cz, 1.9, yb1 + 0.6, yb1 + 0.9, "flash_body", cap_hi="flash_body", cap_lo="flash_body")
    # head
    hy0, hy1 = yb1 + 0.9, yb1 + 0.9 + 38 * MM
    hz0, hz1 = cz - 3.9, cz + 2.9
    m.rbox([cx - W, hy0, hz0], [cx + W, hy1, hz1], 0.45, "flash_body", axis="x")
    m.box([cx - W + 0.55, hy0 + 0.5, hz0 - 0.04], [cx + W - 0.55, hy1 - 0.5, hz0], "flash_fresnel",
          faces=("north",), over={"north": ("flash_fresnel", [0, 0, 16, 16])})
    m.box([cx - W - 0.03, hy0 + 1.2, cz - 1.5], [cx - W, hy0 + 2.4, cz + 1.5], "metal_dark", faces=("west",))
    return m


def build_flash_mini():
    m = Model("flash_mini")
    cx, y0, cz = FA
    flash_foot(m)
    W = 56 * MM / 2
    yb0, yb1 = y0 + 1.0, y0 + 1.0 + 4.0
    m.rbox([cx - W, yb0, cz - 3.4], [cx + W, yb1, cz + 2.5], 0.4, "flash_body", axis="y")
    m.box([cx - W + 0.6, yb0 + 0.5, cz + 2.5], [cx + W - 0.6, yb1 - 0.5, cz + 2.55], "flash_body",
          over={"south": ("flash_mini_panel", [0, 0, 16, 16])}, skip=("north",))
    # bounce head tilted up 22.5 deg around its rear edge
    rot = {"origin": [cx, yb1, cz + 1.6], "axis": "x", "angle": 22.5}
    m.rbox([cx - W + 0.15, yb1, cz - 3.3], [cx + W - 0.15, yb1 + 3.1, cz + 1.6], 0.35, "flash_body", axis="x")
    for el in m.elements[-2:]:
        el["rotation"] = rot
    m.box([cx - W + 0.6, yb1 + 0.45, cz - 3.34], [cx + W - 0.6, yb1 + 2.65, cz - 3.3], "flash_fresnel",
          faces=("north",), over={"north": ("flash_fresnel", [0, 0, 16, 16])}, rot=rot)
    m.cyl("x", yb1 - 0.3, cz + 1.6, 0.45, cx - W - 0.05, cx + W + 0.05, "metal_dark", cap_lo="dial_cap", cap_hi="dial_cap", segs=8)
    return m


# ----------------------------------------------------------------------------------------------
# grips.  Shooting grip anchor = (8, 28, 8) top centre.  Cage is authored in body space.
GA = (8.0, 28.0, 8.0)


def build_grip_shooting():
    m = Model("grip_shooting")
    cx, ty, cz = GA
    m.cyl("y", cx, cz, 2.6, ty - 0.4, ty, "rubber", cap_hi="rubber_pad", cap_lo="rubber")
    m.box([cx - 1.6, ty - 2.2, cz - 1.6], [cx + 1.6, ty - 0.4, cz + 1.6], "metal_dark")
    m.cyl("x", ty - 1.3, cz, 0.9, cx + 1.6, cx + 2.5, "knurl", cap_hi="dial_cap")
    m.box([cx - 2.2, ty - 3.4, cz - 1.9], [cx + 2.2, ty - 2.2, cz + 1.9], "grip_body")
    m.rbox([cx - 3.3, ty - 7.6, cz - 2.8], [cx + 3.3, ty - 3.4, cz + 2.8], 0.6, "grip_body", axis="y")
    m.box([cx - 2.6, ty - 7.1, cz + 2.8], [cx + 2.6, ty - 3.9, cz + 2.86], "grip_panel",
          faces=("south",), over={"south": ("grip_panel", [0, 0, 16, 16])})
    m.rbox([cx - 3.0, ty - 16.0, cz - 2.6], [cx + 3.0, ty - 7.6, cz + 2.6], 0.75, "grip_body", axis="y")
    m.rbox([cx - 3.25, ty - 22.8, cz - 2.78], [cx + 3.25, ty - 16.0, cz + 2.78], 0.8, "grip_body", axis="y")
    m.rbox([cx - 3.0, ty - 23.1, cz - 2.55], [cx + 3.0, ty - 22.8, cz + 2.55], 0.6, "rubber", axis="y")
    for k in range(3):   # finger ridges on the front
        y = ty - 9.2 - k * 2.1
        m.box([cx - 2.3, y - 0.35, cz - 2.72], [cx + 2.3, y + 0.35, cz - 2.6], "rubber", skip=("south",))
    m.box([cx + 3.25, ty - 22.4, cz - 0.4], [cx + 3.7, ty - 21.2, cz + 0.4], "metal_dark")
    return m


CAGE_ANCHOR = (7.2, 4.0, 8.0)


def build_grip_cage():
    m = Model("grip_cage")
    m.box([-0.45, 3.0, 5.2], [16.45, 4.0, 10.7], "cage",
          over={"east": ("cage_rail", [0, 0, 16, 2]), "west": ("cage_rail", [0, 0, 16, 2])})
    m.box([12.0, 3.0, 3.1], [15.8, 4.0, 5.2], "cage", skip=("south",))
    m.box([-1.35, 3.0, 5.6], [-0.45, 8.2, 10.3], "cage")
    m.box([-1.35, 10.6, 5.6], [-0.45, 12.0, 10.3], "cage")
    m.box([-1.35, 8.2, 5.6], [-0.45, 10.6, 6.6], "cage")
    m.box([-1.35, 8.2, 9.6], [-0.45, 10.6, 10.3], "cage")
    m.box([-1.35, 12.0, 6.2], [-0.45, 12.7, 9.8], "cage")
    m.box([-1.35, 12.7, 6.2], [4.6, 13.55, 9.8], "cage", over={"up": ("cage_rail", [0, 0, 16, 8], 90)})
    m.box([1.0, 13.55, 6.7], [3.2, 13.75, 9.3], "metal_dark")
    m.cyl("y", 7.2, 8.0, 0.95, 2.45, 3.0, "knurl", cap_lo="dial_cap")
    return m


# ----------------------------------------------------------------------------------------------
# finders.  Eyecup anchor = (8,8,8) at rear face of the built-in eyepiece; loupe anchor = LCD centre.
def build_finder_eyecup():
    m = Model("finder_eyecup")
    cx, cy, z0 = 7.4, 8.0, 8.0
    d = 2.6
    m.box([cx - 2.8, cy + 1.3, z0], [cx + 3.0, cy + 2.5, z0 + d], "rubber")
    m.box([cx - 2.8, cy - 2.4, z0], [cx + 3.0, cy - 1.3, z0 + d], "rubber")
    m.box([cx - 3.4, cy - 1.8, z0], [cx - 2.0, cy + 1.9, z0 + d], "rubber")
    m.box([cx + 2.0, cy - 1.8, z0], [cx + 3.5, cy + 1.9, z0 + d], "rubber")
    for sx in (-1, 1):   # rounded corners
        for sy in (-1, 1):
            x0 = cx + (2.8 if sx > 0 else -3.15); y0c = cy + (1.75 if sy > 0 else -2.15)
            m.box([x0 - 0.05, y0c - 0.2, z0 + 0.003], [x0 + 0.4, y0c + 0.6, z0 + d - 0.003], "rubber")
    # soft rear lip: thin rings slightly larger than the cup
    m.box([cx - 3.0, cy + 2.5, z0 + d - 0.4], [cx + 3.2, cy + 2.7, z0 + d], "rubber")
    m.box([cx - 3.0, cy - 2.6, z0 + d - 0.4], [cx + 3.2, cy - 2.4, z0 + d], "rubber")
    m.box([cx - 3.6, cy - 1.9, z0 + d - 0.4], [cx - 3.4, cy + 2.0, z0 + d], "rubber")
    m.box([cx + 3.5, cy - 1.9, z0 + d - 0.4], [cx + 3.7, cy + 2.0, z0 + d], "rubber")
    m.box([cx - 2.0, cy - 1.3, z0 + 0.02], [cx + 2.0, cy + 1.3, z0 + 0.1], "evf_glass",
          faces=("south",), over={"south": ("evf_glass", [0, 0, 16, 16])})
    return m


def build_finder_loupe():
    m = Model("finder_loupe")
    cx, cy, z0 = 8.0, 8.0, 8.0
    m.box([cx - 5.15, cy - 3.35, z0], [cx + 5.15, cy + 3.35, z0 + 0.4], "metal_dark")
    m.rbox([cx - 4.8, cy - 3.0, z0 + 0.4], [cx + 4.8, cy + 3.0, z0 + 2.6], 0.4, "loupe_body", axis="z")
    m.rbox([cx - 3.6, cy - 2.4, z0 + 2.6], [cx + 3.6, cy + 2.4, z0 + 3.8], 0.5, "loupe_body", axis="z")
    m.cyl("z", cx, cy, 2.0, z0 + 3.8, z0 + 5.4, "loupe_body", cap_hi="loupe_glass")
    m.cyl("z", cx, cy, 2.18, z0 + 4.2, z0 + 4.9, "knurl")
    m.tube_z(cx, cy, 2.45, 0.42, z0 + 6.6, lambda a: z0 + 5.3, "rubber", "rubber", "rubber")
    m.box([cx + 4.8, cy - 0.5, z0 + 1.0], [cx + 4.86, cy + 0.5, z0 + 2.0], "accent_orange", faces=("east",))
    return m


# ----------------------------------------------------------------------------------------------
# display transforms
def rot_xyz(deg):
    x, y, z = [math.radians(v) for v in deg]
    rx = np.array([[1, 0, 0], [0, math.cos(x), -math.sin(x)], [0, math.sin(x), math.cos(x)]])
    ry = np.array([[math.cos(y), 0, math.sin(y)], [0, 1, 0], [-math.sin(y), 0, math.cos(y)]])
    rz = np.array([[math.cos(z), -math.sin(z), 0], [math.sin(z), math.cos(z), 0], [0, 0, 1]])
    return rx @ ry @ rz


def centred(rotation, scale, centre, extra=(0, 0, 0)):
    """translation (in 1/16 block) that puts model point `centre` at the origin after rotate+scale."""
    c = (np.array(centre) - 8.0)
    t = -(rot_xyz(rotation) @ (c * scale)) + np.array(extra)
    t = np.clip(t, -80, 80)
    return [round(float(v), 3) for v in t]


def disp(rotation, scale, centre, extra=(0, 0, 0)):
    return {"rotation": rotation, "translation": centred(rotation, scale, centre, extra), "scale": [scale] * 3}


def part_display(m, gui_rot=(25, 150, 0), size=13.0):
    lo, hi = m.bounds()
    c = (lo + hi) / 2
    ext = float(np.max(hi - lo))
    s = round(min(1.0, size / ext), 3)
    return {
        "gui": disp(list(gui_rot), s, c),
        "ground": disp([0, 0, 0], round(s * 0.5, 3), c, (0, 2, 0)),
        "fixed": disp([0, 180, 0], round(s * 0.9, 3), c),
        "thirdperson_righthand": disp([75, 45, 0], round(s * 0.45, 3), c, (0, 2.5, 0)),
        "firstperson_righthand": disp([0, 45, 0], round(s * 0.5, 3), c, (0, 1, 0)),
        "firstperson_lefthand": disp([0, -45, 0], round(s * 0.5, 3), c, (0, 1, 0)),
        "head": disp([0, 180, 0], round(s * 0.8, 3), c, (0, 6, 0)),
    }


BODY_CENTRE = (8.0, 8.4, 7.2)


def camera_display():
    c = BODY_CENTRE
    return {
        "gui": disp([24, 152, 0], 0.62, c, (0.6, 0, 0)),
        "ground": disp([0, 0, 0], 0.32, c, (0, 2, 0)),
        "fixed": disp([0, 180, 0], 0.62, c),
        "head": disp([0, 180, 0], 0.7, c, (0, 5, 0)),
        # 애니메이션이 꺼졌을 때의 기본값 (tools/gen_poses.py --fallback 로 계산: 그립이 주먹에, 렌즈는 앞).
        # 평소엔 CameraPoseAnimation 이 rightItem 으로 카메라를 양손 자세에 맞춰 옮깁니다.
        "thirdperson_righthand": {"rotation": [82.0, 0.0, 0.0], "translation": [-2.688, -3.254, 1.431], "scale": [0.42] * 3},
        "firstperson_righthand": disp([0, -6, 0], 0.34, c, (-3.4, 2.4, -1.6)),
        "firstperson_lefthand": disp([0, -6, 0], 0.34, c, (-3.4, 2.4, -1.6)),
    }


# ----------------------------------------------------------------------------------------------
# tiny software renderer for previews
def element_faces(el):
    f, t = np.array(el["from"], float), np.array(el["to"], float)
    x0, y0, z0 = f; x1, y1, z1 = t
    corners = {   # TL, TR, BR, BL as seen from outside, matching MC uv orientation
        "north": [(x1, y1, z0), (x0, y1, z0), (x0, y0, z0), (x1, y0, z0)],
        "south": [(x0, y1, z1), (x1, y1, z1), (x1, y0, z1), (x0, y0, z1)],
        "east": [(x1, y1, z1), (x1, y1, z0), (x1, y0, z0), (x1, y0, z1)],
        "west": [(x0, y1, z0), (x0, y1, z1), (x0, y0, z1), (x0, y0, z0)],
        "up": [(x0, y1, z0), (x1, y1, z0), (x1, y1, z1), (x0, y1, z1)],
        "down": [(x0, y0, z1), (x1, y0, z1), (x1, y0, z0), (x0, y0, z0)],
    }
    R = None
    if "rotation" in el:
        r = el["rotation"]; a = math.radians(r["angle"]); o = np.array(r["origin"], float)
        c, s = math.cos(a), math.sin(a)
        if r["axis"] == "x":
            R = np.array([[1, 0, 0], [0, c, -s], [0, s, c]])
        elif r["axis"] == "y":
            R = np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])
        else:
            R = np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]])
    out = []
    for name, face in el["faces"].items():
        pts = np.array(corners[name], float)
        if R is not None:
            pts = (pts - o) @ R.T + o
        out.append((name, pts, face))
    return out


def render(models, rotation, size=512, scale=None, centre=(8, 8, 8), bg=(238, 238, 236, 255)):
    """models: list of (Model, offset(dx,dy,dz)).  Orthographic, like the GUI."""
    Rv = rot_xyz(rotation)
    tris = []
    for item in models:
        m, off = item[0], item[1]
        piv, sc = (np.array(item[2]), item[3]) if len(item) > 2 else (np.zeros(3), 1.0)
        for el in m.elements:
            for name, pts, face in element_faces(el):
                key = m.textures[face["texture"][1:]].split("/")[-1]
                tex = TEXTURES[key]
                q = piv + sc * (pts + np.array(off) - piv)
                p = (q - np.array(centre)) @ Rv.T
                tris.append((p, face, tex))
    allp = np.concatenate([t[0] for t in tris])
    if scale is None:
        ext = max(np.ptp(allp[:, 0]), np.ptp(allp[:, 1]))
        scale = size * 0.86 / ext
        mid = (allp.min(0) + allp.max(0)) / 2
    else:
        mid = np.zeros(3)
    img = np.zeros((size, size, 3), np.float32); img[:] = bg[:3]
    zbuf = np.full((size, size), -1e9, np.float32)
    L = np.array([-0.35, 0.8, 0.55]); L /= np.linalg.norm(L)
    for p, face, tex in tris:
        s = (p - mid) * scale
        sx = s[:, 0] + size / 2; sy = -s[:, 1] + size / 2; sz = s[:, 2]
        n = np.cross(p[3] - p[0], p[1] - p[0])
        nl = np.linalg.norm(n)
        if nl < 1e-9:
            continue
        n /= nl
        if n[2] <= 0:      # back-face culled (viewer at +z)
            continue
        shade = 0.42 + 0.58 * max(0.0, float(n @ L)) + 0.12 * max(0.0, n[2])
        uv = face["uv"]; tw, th = tex.size
        u0, v0, u1, v1 = [c / 16.0 for c in uv]
        quv = [(u0, v0), (u1, v0), (u1, v1), (u0, v1)]
        rot = face.get("rotation", 0) // 90
        quv = quv[-rot:] + quv[:-rot] if rot else quv
        tarr = np.asarray(tex, np.float32)
        for tri in ((0, 1, 2), (0, 2, 3)):
            ax, ay = sx[list(tri)], sy[list(tri)]
            xmin, xmax = int(max(0, math.floor(ax.min()))), int(min(size - 1, math.ceil(ax.max())))
            ymin, ymax = int(max(0, math.floor(ay.min()))), int(min(size - 1, math.ceil(ay.max())))
            if xmin > xmax or ymin > ymax:
                continue
            yy, xx = np.mgrid[ymin:ymax + 1, xmin:xmax + 1].astype(np.float32) + 0.5
            (x0, x1, x2), (y0, y1, y2) = ax, ay
            den = (y1 - y2) * (x0 - x2) + (x2 - x1) * (y0 - y2)
            if abs(den) < 1e-9:
                continue
            w0 = ((y1 - y2) * (xx - x2) + (x2 - x1) * (yy - y2)) / den
            w1 = ((y2 - y0) * (xx - x2) + (x0 - x2) * (yy - y2)) / den
            w2 = 1 - w0 - w1
            inside = (w0 >= -1e-4) & (w1 >= -1e-4) & (w2 >= -1e-4)
            if not inside.any():
                continue
            zz = w0 * sz[tri[0]] + w1 * sz[tri[1]] + w2 * sz[tri[2]]
            uu = w0 * quv[tri[0]][0] + w1 * quv[tri[1]][0] + w2 * quv[tri[2]][0]
            vv = w0 * quv[tri[0]][1] + w1 * quv[tri[1]][1] + w2 * quv[tri[2]][1]
            ti = np.clip((uu * tw).astype(int), 0, tw - 1); tj = np.clip((vv * th).astype(int), 0, th - 1)
            col = tarr[tj, ti]
            sub = zbuf[ymin:ymax + 1, xmin:xmax + 1]
            m = inside & (zz > sub) & (col[..., 3] > 127)
            sub[m] = zz[m]
            img[ymin:ymax + 1, xmin:xmax + 1][m] = col[..., :3][m] * shade
    return Image.fromarray(np.clip(img, 0, 255).astype(np.uint8))


# ----------------------------------------------------------------------------------------------
SOCKETS = {   # body-space socket anchors (must match AttachmentSlot.java)
    "lens": (MOUNT_C[0], MOUNT_C[1], MOUNT_Z - 0.02),
    "flash": (7.2, 12.75, 8.0),
    "grip": (7.2, 4.0, 8.0),
    "viewfinder": (2.25, 11.56, 11.27),
    "viewfinder_loupe": (5.8, 7.45, 10.74),
}


def offset(socket, anchor):
    return tuple(np.array(SOCKETS[socket]) - np.array(anchor))


def main():
    make_textures()
    body = build_body()
    parts = {
        "lens_sigma_18_50": (build_lens_std(), "lens", LA, "lens"),
        "lens_telephoto": (build_lens_tele(), "lens", LA, "lens"),
        "lens_wide": (build_lens_wide(), "lens", LA, "lens"),
        "lens_macro": (build_lens_macro(), "lens", LA, "lens"),
        "flash_speedlite": (build_flash_speedlite(), "flash", FA, "flash"),
        "flash_mini": (build_flash_mini(), "flash", FA, "flash"),
        "grip_shooting": (build_grip_shooting(), "grip", GA, "grip"),
        "grip_cage": (build_grip_cage(), "grip", CAGE_ANCHOR, "grip"),
        "finder_eyecup": (build_finder_eyecup(), "viewfinder", (8.0, 8.0, 8.0), "viewfinder"),
        "finder_loupe": (build_finder_loupe(), "viewfinder", (8.0, 8.0, 8.0), "viewfinder_loupe"),
    }
    body.save("rig/camera_body_base", particle=f"{NS}:item/rig/body_matte")
    for name, (m, slot, anchor, sock) in parts.items():
        m.save("rig/" + name)
        gui_rot = {"lens": (25, 155, 0), "viewfinder": (25, 35, 0)}.get(slot, (25, 215, 0))
        item = {"parent": f"{NS}:item/rig/{name}", "display": part_display(m, gui_rot=gui_rot)}
        with open(os.path.join(MODEL_DIR, name + ".json"), "w") as f:
            json.dump(item, f, indent=2)
    cam = {"parent": "builtin/entity", "gui_light": "side",
           "textures": {"particle": f"{NS}:item/rig/body_matte"}, "display": camera_display()}
    with open(os.path.join(MODEL_DIR, "camera_body.json"), "w") as f:
        json.dump(cam, f, indent=2)

    # particle texture: focus bracket "[ + ]"
    a = np.zeros((32, 32, 4), np.float32)
    w = (255, 255, 255, 255)
    for (x0, y0, dx, dy) in ((2, 2, 1, 1), (29, 2, -1, 1), (2, 29, 1, -1), (29, 29, -1, -1)):
        for i in range(8):
            for t in range(2):
                a[y0 + t * dy, x0 + i * dx] = w; a[y0 + i * dy, x0 + t * dx] = w
    a[15:17, 11:21] = w; a[11:21, 15:17] = w
    pdir = os.path.join(ASSETS, "textures/particle"); os.makedirs(pdir, exist_ok=True)
    Image.fromarray(finish(a), "RGBA").save(os.path.join(pdir, "focus_bracket.png"))
    with open(os.path.join(ASSETS, "particles/focus_bracket.json") if os.path.isdir(os.path.join(ASSETS, "particles"))
              else (os.makedirs(os.path.join(ASSETS, "particles")) or os.path.join(ASSETS, "particles/focus_bracket.json")), "w") as f:
        json.dump({"textures": [f"{NS}:focus_bracket"]}, f, indent=2)

    print("elements:", "body", len(body.elements), {k: len(v[0].elements) for k, v in parts.items()})

    if "--preview" in sys.argv or "--icon" in sys.argv:
        out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
        full = [(body, (0, 0, 0)), (parts["lens_sigma_18_50"][0], offset("lens", LA))]
        icon = render(full, [24, 152, 0], size=128)
        icon.save(os.path.join(ASSETS, "icon.png"))
        if "--preview" in sys.argv:
            render([(body, (0, 0, 0))], [20, 150, 0]).save(os.path.join(out, "body_front.png"))
            render([(body, (0, 0, 0))], [20, -30, 0]).save(os.path.join(out, "body_back.png"))
            render(full, [24, 152, 0]).save(os.path.join(out, "rig_std.png"))
            render(full, [10, 90, 0]).save(os.path.join(out, "rig_side.png"))
            loaded = [(body, (0, 0, 0)), (parts["lens_telephoto"][0], offset("lens", LA)),
                      (parts["flash_speedlite"][0], offset("flash", FA)),
                      (parts["grip_shooting"][0], offset("grip", GA)),
                      (parts["finder_loupe"][0], offset("viewfinder_loupe", (8, 8, 8)))]
            render(loaded, [18, 140, 0]).save(os.path.join(out, "rig_full_front.png"))
            render(loaded, [18, -40, 0]).save(os.path.join(out, "rig_full_back.png"))
            alt = [(body, (0, 0, 0)), (parts["lens_wide"][0], offset("lens", LA)),
                   (parts["flash_mini"][0], offset("flash", FA)),
                   (parts["grip_cage"][0], offset("grip", CAGE_ANCHOR)),
                   (parts["finder_eyecup"][0], offset("viewfinder", (8, 8, 8)))]
            render(alt, [22, 145, 0]).save(os.path.join(out, "rig_alt_front.png"))
            render(alt, [22, -35, 0]).save(os.path.join(out, "rig_alt_back.png"))
            render([(body, (0, 0, 0)), (parts["lens_macro"][0], offset("lens", LA))], [24, 152, 0]).save(
                os.path.join(out, "rig_macro.png"))
            for name, (m, *_r) in parts.items():
                render([(m, (0, 0, 0))], [25, 155, 0] if "lens" in name else [25, 215, 0], size=256).save(
                    os.path.join(out, "part_" + name + ".png"))


if __name__ == "__main__":
    main()


# ----------------------------------------------------------------------------------------------
# Create 가공 재료 스프라이트 (16x16, 평면 아이템)
MAT_DIR = os.path.join(ASSETS, "textures/item")


def _sprite():
    return np.zeros((16, 16, 4), np.float32)


def _px(a, x, y, rgb, alpha=255):
    if 0 <= x < 16 and 0 <= y < 16:
        a[y, x, :3] = rgb
        a[y, x, 3] = alpha


def _disc(a, cx, cy, r, fn):
    for y in range(16):
        for x in range(16):
            d = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            if d <= r:
                c = fn(x, y, d / r)
                if c is not None:
                    _px(a, x, y, c[:3], c[3] if len(c) > 3 else 255)


def _outline(a, rgb):
    """1px 어두운 외곽선 (바닐라 아이템 느낌)."""
    m = a[..., 3] > 0
    out = a.copy()
    for y in range(16):
        for x in range(16):
            if m[y, x]:
                continue
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                xx, yy = x + dx, y + dy
                if 0 <= xx < 16 and 0 <= yy < 16 and m[yy, xx]:
                    out[y, x, :3] = rgb
                    out[y, x, 3] = 255
                    break
    return out


def save_sprite(name, a):
    os.makedirs(MAT_DIR, exist_ok=True)
    Image.fromarray(finish(a), "RGBA").save(os.path.join(MAT_DIR, name + ".png"))
    with open(os.path.join(MODEL_DIR, name + ".json"), "w") as f:
        json.dump({"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/{name}"}}, f, indent=2)


def make_material_sprites():
    # 광학 유리 원판: 두꺼운 반투명 청록 원판, 연마 전이라 서리 낀 표면
    a = _sprite()
    rng = rnd(101)
    _disc(a, 8, 8.5, 6.6, lambda x, y, r: (
        [150 + rng.integers(-10, 10), 205 + rng.integers(-10, 8), 205 + rng.integers(-8, 10), 235] if r < 0.8
        else [110, 165, 170, 245]))
    for x in range(3, 13):            # 두께(아래 옆면)
        _px(a, x, 15, (80, 125, 130))
    a = _outline(a, (40, 66, 72))
    save_sprite("optical_glass_blank", a)

    # 렌즈 엘리먼트: 양볼록 렌즈, 코팅 반사(보라/초록) + 하이라이트
    a = _sprite()

    def lens(x, y, r):
        base = np.array([196, 226, 236]) * (1 - 0.25 * r)
        if 0.55 < r < 0.72 and x < 8:
            base = np.array([170, 120, 220])
        if 0.55 < r < 0.72 and x >= 8 and y >= 8:
            base = np.array([110, 210, 150])
        if r > 0.86:
            base = np.array([150, 170, 182])
        return list(base) + [235]
    _disc(a, 8, 8, 6.9, lens)
    for (x, y) in ((5, 4), (6, 4), (4, 5), (4, 6), (5, 5)):
        _px(a, x, y, (250, 252, 255))
    a = _outline(a, (52, 64, 76))
    save_sprite("lens_element", a)

    # 조리개 날: 둥근 띠 모양 금속 날(초승달) + 양 끝 피벗 핀 / 구동 핀
    a = _sprite()
    for y in range(16):
        for x in range(16):
            d1 = math.hypot(x + 0.5 - 8.0, y + 0.5 - 15.0)
            d2 = math.hypot(x + 0.5 - 8.0, y + 0.5 - 19.0)
            if d1 < 12.0 and d2 > 11.2 and y < 14:
                edge = d1 > 11.0
                shade = 74 + int(26 * (x / 15))
                _px(a, x, y, (170, 174, 182) if edge else (shade, shade + 3, shade + 9))
    for (x, y, c) in ((2, 9, (196, 156, 72)), (13, 9, (20, 20, 22)), (8, 4, (120, 124, 132))):
        if a[y, x, 3] > 0:
            _px(a, x, y, c)
    a = _outline(a, (24, 25, 28))
    save_sprite("aperture_blade", a)

    # 헬리코이드: 비스듬히 본 황동 통 (위 입구 타원 + 대각 나사산)
    a = _sprite()
    for y in range(4, 14):
        for x in range(3, 13):
            ex = (x + 0.5 - 8) / 5.0
            if abs(ex) > 1:
                continue
            thread = (x + 2 * y) % 4
            c = (222, 180, 92) if thread == 0 else (182, 138, 62) if thread in (1, 3) else (138, 98, 42)
            if x in (3, 12):
                c = (120, 86, 36)
            _px(a, x, y, c)
    for y in range(1, 8):
        for x in range(3, 13):
            e = ((x + 0.5 - 8) / 5.0) ** 2 + ((y + 0.5 - 4.2) / 2.6) ** 2
            if e <= 1.0:
                inner = ((x + 0.5 - 8) / 3.4) ** 2 + ((y + 0.5 - 4.4) / 1.5) ** 2
                _px(a, x, y, (34, 26, 16) if inner <= 1.0 else (236, 204, 128))
    a = _outline(a, (64, 44, 18))
    save_sprite("lens_helicoid", a)

    # 셔터 유닛: 황동 프레임 + 검은 막(슬랫) + 작은 톱니
    def shutter(done):
        a = _sprite()
        for y in range(2, 14):
            for x in range(2, 14):
                if x in (2, 13) or y in (2, 13):
                    _px(a, x, y, (206, 162, 76) if (x + y) % 2 else (176, 134, 60))
                else:
                    slat = (y - 3) // 2
                    if done or slat < 2:
                        _px(a, x, y, (30, 30, 33) if y % 2 else (52, 53, 58))
                    else:
                        _px(a, x, y, (120, 92, 46))
        for (x, y) in ((12, 1), (13, 1), (14, 1), (14, 2), (14, 3), (12, 3), (13, 3)):
            _px(a, x, y, (150, 154, 160))
        _px(a, 13, 2, (60, 62, 66))
        return _outline(a, (60, 42, 16))
    save_sprite("shutter_unit", shutter(True))
    save_sprite("incomplete_shutter_unit", shutter(False))

    # 이미지 센서: 세라믹 패키지 + 무지갯빛 다이 + 금 핀
    def sensor(done):
        a = _sprite()
        body = (48, 46, 52) if done else (214, 150, 170)
        for y in range(3, 13):
            for x in range(2, 14):
                _px(a, x, y, body)
        for y in range(5, 11):
            for x in range(4, 12):
                if done:
                    t = (x - 4) / 7 + (y - 5) / 5
                    _px(a, x, y, (int(90 + 70 * math.sin(t * 2.2) ** 2), int(60 + 120 * math.sin(t * 1.7 + 1.2) ** 2),
                                  int(140 + 90 * math.sin(t * 1.3 + 0.4) ** 2)))
                elif (x + y) % 3 == 0:
                    _px(a, x, y, (200, 170, 90))
        for x in range(3, 13, 2):
            _px(a, x, 2, (214, 176, 80)); _px(a, x, 13, (214, 176, 80))
        return _outline(a, (26, 24, 28) if done else (110, 60, 80))
    save_sprite("image_sensor", sensor(True))
    save_sprite("incomplete_image_sensor", sensor(False))


if __name__ == "__main__" and "--materials" in sys.argv:
    make_material_sprites()


# ----------------------------------------------------------------------------------------------
# 광학 작업대 블록 (앞 = north, 서랍이 설치한 사람 쪽)
BLOCK_TEX_DIR = os.path.join(ASSETS, "textures/block")


def save_block_tex(name, a):
    img = Image.fromarray(finish(a), "RGBA")
    TEXTURES[name] = img
    os.makedirs(BLOCK_TEX_DIR, exist_ok=True)
    img.save(os.path.join(BLOCK_TEX_DIR, name + ".png"))


def make_workbench_textures():
    a = solid(16, 16, (58, 62, 68), noise=2.5, seed=201)          # 강철 캐비닛 옆면
    a[0, :, :3] += 16; a[-1, :, :3] -= 12; a[:, 0, :3] += 8; a[:, -1, :3] -= 8
    save_block_tex("wb_side", a)
    a = solid(16, 16, (58, 62, 68), noise=2.0, seed=202)          # 앞면: 서랍 3단 + 손잡이
    for y0 in (1, 6, 11):
        a[y0, 1:15, :3] = 30; a[y0 + 4, 1:15, :3] = 30; a[y0:y0 + 5, 1, :3] = 30; a[y0:y0 + 5, 14, :3] = 30
        a[y0 + 1, 2:14, :3] += 12
        a[y0 + 2, 6:10, :3] = (176, 180, 186)
        a[y0 + 3, 6:10, :3] = (120, 124, 130)
    a[1:4, 11:13, :3] = (232, 120, 32)                             # 주황 라벨
    save_block_tex("wb_front", a)
    a = solid(16, 16, (44, 47, 52), noise=2.0, seed=203)          # 상판
    a[0, :, :3] += 20; a[:, 0, :3] += 12
    save_block_tex("wb_top", a)
    a = solid(16, 16, (46, 92, 70), noise=1.5, seed=204)          # 커팅 매트 (격자)
    for i in range(0, 16, 4):
        a[i, :, :3] = (88, 140, 112); a[:, i, :3] = (88, 140, 112)
    a[8, :, :3] = (150, 196, 170); a[:, 8, :3] = (150, 196, 170)
    save_block_tex("wb_mat", a)
    a = solid(16, 16, (132, 98, 62), noise=3.0, seed=205)         # 타공판
    for y in range(2, 16, 3):
        for x in range(2, 16, 3):
            a[y, x, :3] = (52, 36, 22)
    save_block_tex("wb_pegboard", a)
    a = solid(16, 16, (250, 236, 196))                             # 스탠드 불빛
    yy, xx = np.mgrid[0:16, 0:16]
    a[..., :3] -= (np.hypot(xx - 7.5, yy - 7.5)[..., None] * 3.0)
    save_block_tex("wb_lamp", a)
    save_block_tex("wb_red", solid(16, 16, (178, 38, 40), noise=4, seed=206))
    save_block_tex("wb_yellow", solid(16, 16, (220, 176, 52), noise=4, seed=207))


def build_workbench():
    m = Model("optics_workbench")
    S = "wb_side"
    m.box([0.5, 0.0, 1.0], [15.5, 11.0, 15.5], S, over={"north": ("wb_front", [0, 0, 16, 16]),
                                                      "down": ("wb_top", [0, 0, 16, 16])})
    m.box([0.0, 11.0, 0.0], [16.0, 12.5, 16.0], "wb_top", over={"up": ("wb_top", [0, 0, 16, 16])})
    m.box([1.0, 12.5, 1.0], [11.0, 12.6, 9.5], "wb_mat", faces=("up", "north", "east", "west", "south"),
          over={"up": ("wb_mat", [0, 0, 16, 16])})
    # 뒤 타공판 + 공구
    m.box([0.5, 12.5, 14.5], [15.5, 16.0, 15.5], "wb_pegboard", over={"north": ("wb_pegboard", [0, 0, 16, 7])})
    for x, tex, h in ((2.2, "wb_red", 2.2), (3.6, "wb_yellow", 1.8), (5.0, "wb_red", 2.6)):
        m.box([x, 15.2 - h, 14.0], [x + 0.6, 15.2, 14.5], tex)                       # 드라이버 손잡이
        m.box([x + 0.2, 13.2 - h + 0.6, 14.1], [x + 0.4, 15.2 - h, 14.3], "metal_silver")  # 날
    m.cyl("z", 9.0, 14.3, 1.1, 14.0, 14.5, "metal_dark", cap_lo="lens_rear", segs=8)    # 걸어 둔 렌즈 캡
    # 스탠드 조명 (오른쪽 뒤)
    m.cyl("y", 13.6, 12.0, 1.2, 12.5, 12.95, "metal_dark", cap_hi="dial_cap")
    m.box([13.3, 12.95, 11.7], [13.9, 15.6, 12.3], "metal_dark")
    m.box([10.4, 15.1, 11.7], [13.9, 15.7, 12.3], "metal_dark")
    m.box([9.2, 14.3, 10.8], [11.4, 15.4, 13.2], "lens_barrel", over={"down": ("wb_lamp", [0, 0, 16, 16])})
    # 매트 위: 렌즈 하나 + 조리개 날 + 미니 정밀 드라이버
    m.cyl("z", 4.4, 13.65, 1.05, 3.4, 5.6, "lens_rib_coarse", cap_lo="lens_front", cap_hi="lens_rear")
    m.box([6.6, 12.6, 6.2], [9.2, 12.8, 6.7], "metal_silver")
    m.box([7.2, 12.6, 3.2], [9.8, 12.85, 3.55], "wb_yellow")
    m.box([9.8, 12.65, 3.3], [10.9, 12.8, 3.45], "metal_silver")
    return m


def save_workbench():
    make_workbench_textures()
    m = build_workbench()
    bdir = os.path.join(ASSETS, "models/block")
    os.makedirs(bdir, exist_ok=True)
    d = m.json(particle=f"{NS}:block/wb_side")
    d["display"] = {
        "gui": {"rotation": [30, 225, 0], "translation": [0, 0, 0], "scale": [0.625] * 3},
        "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.25] * 3},
        "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [0.5] * 3},
        "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.375] * 3},
        "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, 0, 0], "scale": [0.4] * 3},
        "firstperson_lefthand": {"rotation": [0, 225, 0], "translation": [0, 0, 0], "scale": [0.4] * 3},
    }
    with open(os.path.join(bdir, "optics_workbench.json"), "w") as f:
        json.dump(d, f, indent=1)
    with open(os.path.join(MODEL_DIR, "optics_workbench.json"), "w") as f:
        json.dump({"parent": f"{NS}:block/optics_workbench"}, f, indent=2)
    bs = os.path.join(ASSETS, "blockstates"); os.makedirs(bs, exist_ok=True)
    with open(os.path.join(bs, "optics_workbench.json"), "w") as f:
        json.dump({"variants": {f"facing={k}": ({"model": f"{NS}:block/optics_workbench", "y": v} if v else
                                              {"model": f"{NS}:block/optics_workbench"})
                                for k, v in (("north", 0), ("east", 90), ("south", 180), ("west", 270))}}, f, indent=2)
    return m


if __name__ == "__main__" and "--workbench" in sys.argv:
    make_textures()
    wb = save_workbench()
    out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
    render([(wb, (0, 0, 0))], [25, 200, 0], size=360).save(os.path.join(out, "workbench.png"))
    render([(wb, (0, 0, 0))], [35, 135, 0], size=360).save(os.path.join(out, "workbench2.png"))


# ==============================================================================================
# 1.4.0 추가 부착물 (렌즈 4 · 플래시 2 · 그립 2 · 파인더 2 · 필터 4)
def glass(r, core, rings, rim_r):
    g = np.clip(1 - r / rim_r, 0, 1)
    out = [np.full_like(r, core[i]) + g * 8 for i in range(3)]
    for rr, w, col in rings:
        mm = np.exp(-((r - rr) / w) ** 2)
        for i in range(3):
            out[i] = out[i] + mm * col[i]
    return out


def make_extra_textures():
    a = solid(32, 32, (226, 222, 210), noise=2.0, seed=301)      # 흰색 망원 (G 렌즈 계열 크림 화이트)
    save_tex("lens_white", a)
    a = solid(32, 32, (226, 222, 210))
    for x in range(32):
        a[:, x, :3] += [6, 2, -6, -10][x % 4]
    save_tex("lens_white_rib", a)
    radial_tex("fisheye_front", 64, lambda r, th: glass(r, (8, 12, 22), [(0.78, 0.05, (60, 40, 90)), (0.55, 0.07, (30, 80, 60)),
                                                                        (0.3, 0.06, (70, 60, 110)), (0.1, 0.05, (90, 100, 120))], 1.0)
               + [np.full_like(r, 255)])
    a = solid(32, 32, (24, 24, 26), noise=1.0, seed=302)          # LED 패널: 6x6 LED + 확산판 테두리
    for y in range(3, 29, 4):
        for x in range(3, 29, 4):
            a[y:y + 2, x:x + 2, :3] = (250, 244, 218)
            a[y - 1:y + 3, x - 1:x + 3, :3] = np.maximum(a[y - 1:y + 3, x - 1:x + 3, :3], 70)
            a[y:y + 2, x:x + 2, :3] = (252, 248, 226)
    save_tex("led_panel", a)
    a = solid(32, 32, (28, 28, 30), noise=1.0, seed=303)          # 트리거 뒷면 LCD + 버튼
    a[4:14, 4:28, :3] = (60, 120, 170); draw_text(a, 6, 6, "CH 1", (220, 236, 250, 255))
    for x in (5, 13, 21):
        a[18:22, x:x + 6, :3] = (52, 53, 58)
    a[25:28, 12:20, :3] = (170, 30, 30)
    save_tex("trigger_panel", a)
    a = solid(32, 32, (40, 41, 45), noise=2.0, seed=304)          # 배터리 그립 뒷면 (버튼·다이얼)
    for (x, y) in ((22, 8), (26, 14), (22, 20)):
        a[y:y + 3, x:x + 3, :3] = (24, 24, 26)
    yy, xx = np.mgrid[0:32, 0:32]
    a[np.hypot(xx - 25, yy - 25) < 3.2, :3] = (70, 72, 76)
    save_tex("battery_panel", a)
    # 흰 바탕 위 검은 글씨로 다시 그리기
    a = solid(64, 8, (226, 222, 210))
    for i, lab in enumerate(["200", "300", "400", "600"]):
        draw_text(a, i * 16 + (16 - text_width(lab)) // 2, 1, lab, (30, 30, 30, 255))
        a[7, i * 16 + 7:i * 16 + 9, :3] = 30
    save_tex("scale_super", a)

    def filt(name, base, rings, alpha=255, rays=False):
        def fn(r, th):
            c = glass(r, base, rings, 1.0)
            if rays:
                ray = (np.abs(np.sin(th * 8)) < 0.05).astype(np.float32) * band(r, 0.05, 0.95) * 90
                c = [c[i] + ray for i in range(3)]
            return c + [np.full_like(r, alpha)]
        radial_tex(name, 64, fn)
    filt("filter_nd", (22, 22, 24), [(0.6, 0.12, (20, 20, 22)), (0.25, 0.08, (14, 14, 16))])
    filt("filter_cpl", (18, 26, 26), [(0.7, 0.06, (40, 70, 60)), (0.35, 0.08, (60, 40, 70))])
    filt("filter_star", (40, 60, 80), [(0.7, 0.05, (60, 90, 120)), (0.35, 0.05, (50, 70, 110))], rays=True)
    filt("filter_ir", (40, 4, 8), [(0.6, 0.1, (60, 6, 12)), (0.2, 0.08, (30, 2, 6))])


def build_lens_fisheye():
    m = Model("lens_fisheye")
    cx, cy, az = LA
    lens_common(m)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 10.0, 30.0, "lens_barrel", cap_hi="lens_barrel")
    seg(10.0, 38.0, 36.0, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(38.0, 55.0, 37.0, "lens_barrel", cap_lo="lens_barrel")
    seg(55.0, 60.0, 30.0, "lens_barrel", cap_lo="fisheye_front")       # 볼록 돔 (계단)
    seg(60.0, 63.5, 25.0, "lens_barrel", cap_lo="fisheye_front")
    seg(63.5, 65.5, 18.0, "lens_barrel", cap_lo="fisheye_front")
    hz = lambda d: zc(az, d)
    petal = {0: 58, 22.5: 60, 45: 66, 67.5: 69.5, 90: 70.5}

    def pf(a):
        a = a % 180
        a = 180 - a if a > 90 else a
        return hz(petal[min(petal, key=lambda k: abs(k - a))])
    m.tube_z(cx, cy, 38.6 * MM, 1.6 * MM, hz(50), pf, "hood_outer", "hood_inner", "hood_outer")
    m.box([cx - 0.08, cy + 36 * MM - 0.02, zc(az, 30) - 0.08], [cx + 0.08, cy + 36 * MM + 0.03, zc(az, 30) + 0.08],
          "accent_orange", skip=("down",))
    return m


def build_lens_portrait():
    m = Model("lens_portrait")
    cx, cy, az = LA
    lens_common(m)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 8.0, 30.0, "lens_barrel", cap_hi="lens_barrel")
    seg(8.0, 18.0, 33.0, "lens_barrel", cap_hi="lens_barrel")
    seg(18.0, 44.0, 33.4, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(44.0, 59.5, 33.0, "lens_barrel", cap_lo="wide_front")
    m.tube_z(cx, cy, 35.6 * MM, 1.5 * MM, zc(az, 50), lambda a: zc(az, 70), "hood_outer", "hood_inner", "hood_outer")
    m.box([cx + 33.0 * MM - 0.02, cy - 0.22, zc(az, 12) - 0.22], [cx + 33.0 * MM + 0.05, cy + 0.22, zc(az, 12) + 0.22],
          "badge_silver", skip=("west",))
    return m


def build_lens_pancake():
    m = Model("lens_pancake")
    cx, cy, az = LA
    lens_common(m)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 13.0, 31.3, "macro_silver", cap_hi="macro_silver")
    seg(13.0, 18.0, 31.0, "lens_rib_fine", cap_hi="macro_silver", side_scale=(2.0, 1.0))
    seg(18.0, 20.4, 29.5, "macro_silver", cap_lo="lens_front")
    return m


def build_lens_superzoom():
    """200-600mm F5.6-6.3 급 흰색 초망원 (삼각대 칼라·발). 300mm 까지 (모델 범위 한계)."""
    m = Model("lens_superzoom")
    cx, cy, az = LA
    lens_common(m, mount_r=26.0)
    seg = lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)
    seg(2.5, 14.0, 34.0, "lens_barrel", cap_hi="lens_barrel")
    seg(14.0, 40.0, 41.0, "lens_white", cap_hi="lens_white")
    scale = {135.0: ("scale_super", [0, 0, 4, 16]), 112.5: ("scale_super", [4, 0, 8, 16]),
             90.0: ("scale_super", [8, 0, 12, 16]), 67.5: ("scale_super", [12, 0, 16, 16])}
    seg(40.0, 46.0, 43.0, "lens_white", side_over=scale, cap_hi="lens_white")
    seg(46.0, 100.0, 44.0, "lens_rib_coarse", cap_lo="lens_white", side_scale=(2.0, 1.0))
    seg(100.0, 116.0, 43.0, "lens_white")
    seg(116.0, 132.0, 46.0, "lens_barrel", cap_hi="lens_white", cap_lo="lens_white")           # 삼각대 칼라
    zf0, zf1 = zc(az, 130), zc(az, 118)
    m.box([cx - 0.7, cy - 46 * MM - 2.2, zf0], [cx + 0.7, cy - 46 * MM + 0.2, zf1], "lens_barrel")  # 칼라 다리
    m.box([cx - 1.5, cy - 46 * MM - 2.9, zc(az, 150)], [cx + 1.5, cy - 46 * MM - 2.2, zc(az, 104)], "cage_rail",
          over={"down": ("cage", [0, 0, 16, 16])})                                                    # 아르카 발
    seg(132.0, 170.0, 47.0, "lens_white")
    seg(170.0, 205.0, 52.0, "lens_rib_fine", cap_hi="lens_white", cap_lo="lens_white", side_scale=(2.0, 1.0))
    seg(205.0, 262.0, 52.5, "lens_white", cap_hi="lens_white")
    seg(262.0, 268.0, 53.0, "lens_barrel")
    seg(268.0, 299.5, 56.0, "lens_white", cap_lo="tele_front", cap_hi="lens_white")
    r = 47.0 * MM
    m.box([cx - r - 0.12, cy - 1.2, zc(az, 165)], [cx - r + 0.02, cy + 1.1, zc(az, 140)], "lens_white",
          over={"west": ("tele_switch", [0, 0, 16, 16])}, skip=("east",))
    m.cyl("z", cx, cy, 52.8 * MM, zc(az, 207.5), zc(az, 205.5), "accent_orange")
    return m


def build_flash_led():
    m = Model("flash_led")
    cx, y0, cz = FA
    m.box([cx - 1.2, y0, cz - 1.3], [cx + 1.2, y0 + 0.27, cz + 1.3], "flash_foot", over={"down": ("flash_foot", [0, 0, 16, 16])})
    m.cyl("y", cx, cz, 0.7, y0 + 0.27, y0 + 1.6, "metal_dark", cap_hi="dial_cap", segs=8)
    m.cyl("x", y0 + 2.0, cz, 0.75, cx - 0.75, cx + 0.75, "metal_silver", cap_lo="dial_cap", cap_hi="dial_cap", segs=8)  # 볼헤드
    W, H, D = 80 * MM / 2, 55 * MM, 16 * MM
    py0 = y0 + 2.4
    m.rbox([cx - W, py0, cz - D / 2], [cx + W, py0 + H, cz + D / 2], 0.3, "flash_body", axis="z",
           over={"north": ("led_panel", [0, 0, 16, 16]), "south": ("trigger_panel", [0, 0, 16, 16])})
    return m


def build_flash_trigger():
    m = Model("flash_trigger")
    cx, y0, cz = FA
    flash_foot(m)
    W, D = 60 * MM / 2, 46 * MM / 2
    yb0, yb1 = y0 + 1.0, y0 + 1.0 + 40 * MM
    m.rbox([cx - W, yb0, cz - D], [cx + W, yb1, cz + D], 0.35, "flash_body", axis="y",
           over={"south": ("trigger_panel", [0, 0, 16, 16])})
    m.box([cx - W + 0.6, yb1, cz - D + 0.4], [cx + W - 0.6, yb1 + 0.9, cz + D - 1.2], "flash_body")       # 윗 혹
    m.box([cx - 1.6, yb1 - 1.4, cz - D - 0.04], [cx + 1.6, yb1 - 0.4, cz - D], "flash_sensor", faces=("north",),
          over={"north": ("flash_sensor", [0, 0, 16, 16])})
    m.cyl("y", cx + W - 0.9, cz + D - 0.7, 0.35, yb1, yb1 + 3.4, "flash_body", cap_hi="dial_cap", segs=8)   # 안테나
    return m


BODY_ANCHOR = CAGE_ANCHOR


def build_grip_battery():
    m = Model("grip_battery")
    m.rbox([0.3, -2.7, 6.1], [15.7, 4.0, 9.9], 0.35, "body_matte", axis="z",
           over={"south": ("battery_panel", [0, 0, 16, 16]), "down": ("body_bottom", [0, 0, 16, 16])})
    m.rbox([12.15, -2.4, 3.45], [15.7, 3.8, 6.1], 0.4, "leather", axis="y")              # 세로 그립
    m.rbox([12.45, -2.2, 3.04], [15.4, 3.4, 3.45], 0.35, "leather", axis="y", skip=("south",))
    m.cyl("x", -1.6, 4.6, 0.55, 15.7, 16.05, "metal_silver", cap_hi="dial_cap", segs=8)   # 세로 셔터 버튼 (옆)
    m.box([0.6, -2.72, 7.2], [3.6, -2.69, 8.8], "metal_dark", faces=("down",))
    return m


def build_grip_l_bracket():
    m = Model("grip_l_bracket")
    m.box([-0.2, 3.2, 5.6], [16.2, 4.0, 10.2], "cage", over={"east": ("cage_rail", [0, 0, 16, 2]), "west": ("cage_rail", [0, 0, 16, 2]),
                                                           "north": ("cage_rail", [0, 0, 16, 2])})
    m.box([-1.0, 3.2, 5.9], [-0.2, 10.6, 9.9], "cage", over={"west": ("cage_rail", [0, 0, 4, 16], 90)})
    m.box([-1.0, 10.6, 6.6], [-0.2, 11.4, 9.2], "cage")
    m.cyl("y", 7.2, 8.0, 0.8, 2.75, 3.2, "knurl", cap_lo="dial_cap")
    return m


def build_finder_angle():
    m = Model("finder_angle")
    cx, cy, z0 = 7.4, 8.0, 8.0
    m.rbox([cx - 1.9, cy - 1.4, z0], [cx + 1.9, cy + 1.4, z0 + 2.2], 0.3, "loupe_body", axis="z")      # 접안부 어댑터
    m.rbox([cx - 1.6, cy - 1.2, z0 + 2.2], [cx + 1.6, cy + 1.6, z0 + 4.4], 0.4, "loupe_body", axis="z")  # 프리즘 상자
    m.cyl("y", cx, z0 + 3.3, 1.35, cy + 1.6, cy + 3.4, "loupe_body", cap_hi="loupe_glass")              # 위로 꺾인 접안
    m.cyl("y", cx, z0 + 3.3, 1.45, cy + 2.2, cy + 2.8, "knurl")
    m.box([cx - 1.6, cy + 3.4, z0 + 1.9], [cx + 1.6, cy + 3.9, z0 + 4.7], "rubber", skip=("down",))   # 아이컵 테
    m.box([cx + 1.6, cy - 0.2, z0 + 3.0], [cx + 1.7, cy + 0.6, z0 + 3.6], "accent_orange", faces=("east",))
    return m


def build_finder_hood():
    m = Model("finder_hood")
    cx, cy, z0 = 8.0, 8.0, 8.0
    m.box([cx - 5.0, cy - 3.0, z0], [cx + 5.0, cy + 3.0, z0 + 0.25], "metal_dark", skip=("south",))      # 프레임 (LCD 둘레)
    m.box([cx - 5.0, cy + 2.75, z0 + 0.25], [cx + 5.0, cy + 3.0, z0 + 4.2], "rubber",
          over={"down": ("hood_inner", [0, 0, 16, 16])})                                                  # 위 덮개
    m.box([cx - 5.0, cy - 3.0, z0 + 0.25], [cx - 4.75, cy + 2.75, z0 + 3.4], "rubber", over={"east": ("hood_inner", [0, 0, 16, 16])})
    m.box([cx + 4.75, cy - 3.0, z0 + 0.25], [cx + 5.0, cy + 2.75, z0 + 3.4], "rubber", over={"west": ("hood_inner", [0, 0, 16, 16])})
    return m


def build_filter(name, tex, cpl=False):
    m = Model(name)
    cx, cy, z0 = 8.0, 8.0, 8.0
    r = 27.5 * MM
    m.cyl("z", cx, cy, r, z0 - 0.55, z0, "metal_dark", cap_lo=tex, cap_hi=tex)
    m.cyl("z", cx, cy, r + 0.08, z0 - 0.5, z0 - 0.15, "knurl")
    if cpl:
        m.cyl("z", cx, cy, r + 0.2, z0 - 0.95, z0 - 0.55, "knurl", cap_lo="metal_dark")
        m.box([cx - 0.06, cy + r + 0.18, z0 - 0.9], [cx + 0.06, cy + r + 0.24, z0 - 0.6], "index_white", faces=("up",))
    return m


# 소켓 (미리보기용): 필터는 렌즈 앞 나사산
EXTRA_LENS_FILTER = {   # 렌즈: (마운트→필터 나사산 거리 px, 필터 크기 배율)
    "lens_sigma_18_50": (74.5 * MM, 1.0), "lens_telephoto": (142 * MM, 1.31), "lens_wide": (63.5 * MM, 1.13),
    "lens_macro": (55.5 * MM, 0.89), "lens_fisheye": (70.5 * MM, 1.4), "lens_portrait": (59.5 * MM, 1.0),
    "lens_pancake": (20.4 * MM, 0.89), "lens_superzoom": (300 * MM, 1.73),
}


def extra_parts():
    make_extra_textures()
    return {
        "lens_fisheye": (build_lens_fisheye(), "lens", LA, "lens"),
        "lens_portrait": (build_lens_portrait(), "lens", LA, "lens"),
        "lens_pancake": (build_lens_pancake(), "lens", LA, "lens"),
        "lens_superzoom": (build_lens_superzoom(), "lens", LA, "lens"),
        "flash_led": (build_flash_led(), "flash", FA, "flash"),
        "flash_trigger": (build_flash_trigger(), "flash", FA, "flash"),
        "grip_battery": (build_grip_battery(), "grip", BODY_ANCHOR, "grip"),
        "grip_l_bracket": (build_grip_l_bracket(), "grip", BODY_ANCHOR, "grip"),
        "finder_angle": (build_finder_angle(), "viewfinder", (8.0, 8.0, 8.0), "viewfinder"),
        "finder_hood": (build_finder_hood(), "viewfinder", (8.0, 8.0, 8.0), "viewfinder_loupe"),
        "filter_nd": (build_filter("filter_nd", "filter_nd"), "filter", (8.0, 8.0, 8.0), None),
        "filter_cpl": (build_filter("filter_cpl", "filter_cpl", cpl=True), "filter", (8.0, 8.0, 8.0), None),
        "filter_star": (build_filter("filter_star", "filter_star"), "filter", (8.0, 8.0, 8.0), None),
        "filter_ir": (build_filter("filter_ir", "filter_ir"), "filter", (8.0, 8.0, 8.0), None),
    }


def save_extra_parts():
    parts = extra_parts()
    for name, (m, slot, anchor, sock) in parts.items():
        m.save("rig/" + name)
        gui_rot = {"lens": (25, 155, 0), "viewfinder": (25, 35, 0), "filter": (20, 160, 0)}.get(slot, (25, 215, 0))
        item = {"parent": f"{NS}:item/rig/{name}", "display": part_display(m, gui_rot=gui_rot)}
        with open(os.path.join(MODEL_DIR, name + ".json"), "w") as f:
            json.dump(item, f, indent=2)
    return parts


if __name__ == "__main__" and "--extra" in sys.argv:
    make_textures()
    parts = save_extra_parts()
    out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
    body = build_body()
    for name, (m, *_r) in parts.items():
        render([(m, (0, 0, 0))], [25, 155, 0] if "lens" in name or "filter" in name else [25, 215, 0], size=256).save(
            os.path.join(out, "part_" + name + ".png"))
    sup = parts["lens_superzoom"][0]
    render([(body, (0, 0, 0)), (sup, offset("lens", LA), SOCKETS["lens"], 0.8),
            (parts["grip_battery"][0], (0, 0, 0)), (parts["flash_led"][0], offset("flash", FA), SOCKETS["flash"], 0.7),
            (parts["finder_angle"][0], offset("viewfinder", (8, 8, 8)), SOCKETS["viewfinder"], 0.9)],
           [18, 140, 0], size=512).save(os.path.join(out, "rig_extra1.png"))
    fe = parts["lens_fisheye"][0]
    dz, fs = EXTRA_LENS_FILTER["lens_portrait"]
    lens_p = parts["lens_portrait"][0]
    lpiv = SOCKETS["lens"]
    fpiv = (lpiv[0], lpiv[1], lpiv[2] - dz * 0.9)
    render([(body, (0, 0, 0)), (lens_p, offset("lens", LA), lpiv, 0.9),
            (parts["filter_cpl"][0], tuple(np.array(fpiv) - np.array((8, 8, 8))), fpiv, fs * 0.9),
            (parts["flash_trigger"][0], offset("flash", FA), SOCKETS["flash"], 0.8),
            (parts["grip_l_bracket"][0], (0, 0, 0)),
            (parts["finder_hood"][0], offset("viewfinder_loupe", (8, 8, 8)), SOCKETS["viewfinder_loupe"], 1.0)],
           [20, 150, 0], size=512).save(os.path.join(out, "rig_extra2.png"))
    render([(body, (0, 0, 0)), (fe, offset("lens", LA), lpiv, 0.9)], [20, 150, 0], size=512).save(os.path.join(out, "rig_extra3.png"))
    render([(body, (0, 0, 0)), (parts["lens_pancake"][0], offset("lens", LA), lpiv, 0.95),
            (parts["finder_hood"][0], offset("viewfinder_loupe", (8, 8, 8)), SOCKETS["viewfinder_loupe"], 1.0)],
           [18, -35, 0], size=512).save(os.path.join(out, "rig_extra4.png"))


# ==============================================================================================
# 1.5.0: 풀 케이지 (탑 플레이트 + 케이블 클램프) · 5.5" 외장 모니터 (차양, 콜드슈 틸트 마운트) · HDMI 선
def make_monitor_textures():
    a = solid(32, 32, (34, 35, 38), noise=1.5, seed=401)
    for y in range(4, 28, 3):
        a[y, 6:26, :3] -= 10                                  # 뒷면 방열 홈
    save_tex("monitor_back", a)
    a = solid(64, 64, (24, 25, 27), noise=1.0, seed=402)      # 앞 베젤 (화면 자리는 렌더러가 덮음)
    a[3:59, 3:61, :3] = 8
    for x in (6, 10, 14):
        a[61:63, x:x + 2, :3] = (90, 92, 96)                  # 아래 버튼
    save_tex("monitor_bezel", a)
    save_tex("knob_red", solid(16, 16, (196, 34, 52), noise=6, seed=403))
    a = solid(16, 16, (18, 18, 19))
    for y in range(16):
        a[y, :, :3] += [10, 4, 0, 4][y % 4]
    save_tex("cable", a)
    # 대기 화면 (다른 플레이어 / 인벤토리 아이콘): 숲길 느낌의 흐린 장면 (아틀라스가 아닌 직접 텍스처)
    W, H = 256, 156
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
    a = np.zeros((H, W, 4), np.float32); a[..., 3] = 255
    sky = np.array([150, 178, 196], np.float32); leaf = np.array([46, 78, 40], np.float32); road = np.array([92, 92, 86], np.float32)
    rng = np.random.default_rng(7)
    blob = np.zeros((H, W), np.float32)
    for octv, amp in ((6, 0.55), (12, 0.25), (24, 0.13), (48, 0.07)):
        g = rng.random((int(H * octv / W) + 2, octv + 2)).astype(np.float32)
        blob += amp * np.array(Image.fromarray((g * 255).astype(np.uint8)).resize((W, H), Image.BICUBIC), np.float32) / 255
    blob = np.clip((blob - 0.35) * 2.2, 0, 1)
    horizon = 0.62 * H
    t = np.clip((yy - horizon) / (H - horizon), 0, 1)[..., None]
    base = sky * (1 - t) + road * t
    canopy = np.clip(blob * 1.5 - (yy / H) * 1.1 + 0.25, 0, 1)[..., None]
    a[..., :3] = base * (1 - canopy) + leaf * (0.7 + 0.5 * blob[..., None]) * canopy
    a[..., :3] *= (1 - 0.35 * ((xx - W / 2) ** 2 / (W / 2) ** 2 + (yy - H / 2) ** 2 / (H / 2) ** 2))[..., None]
    a[..., :3] *= 0.82
    mdir = os.path.join(ASSETS, "textures/misc"); os.makedirs(mdir, exist_ok=True)
    Image.fromarray(finish(a), "RGBA").save(os.path.join(mdir, "monitor_standby.png"))
    # OSD 오버레이 (투명): 위·아래 정보 막대, 3분할선, AF 프레임, 히스토그램 — 상표 없음
    o = np.zeros((H, W, 4), np.float32)
    o[0:11, :, :] = (0, 0, 0, 120); o[H - 11:H, :, :] = (0, 0, 0, 120)
    wht, dim, red = (235, 238, 242, 255), (170, 176, 184, 255), (232, 60, 60, 255)
    draw_text(o, 4, 3, "STBY", wht)
    draw_text(o, 30, 3, "4K 60P", dim)
    draw_text(o, 70, 3, "1H27M", dim)
    draw_text(o, W - 46, 3, "HDMI", dim)
    o[3:8, W - 22:W - 7, :] = (235, 238, 242, 255); o[4:7, W - 21:W - 8, :] = (0, 0, 0, 200); o[4:7, W - 21:W - 12, :] = wht; o[4:7, W - 7:W - 5, :] = wht
    draw_text(o, 4, H - 8, "F2.8", wht)
    draw_text(o, 28, H - 8, "1/125", wht)
    draw_text(o, 58, H - 8, "ISO 800", wht)
    draw_text(o, 98, H - 8, "AWB", dim)
    o[H - 7:H - 4, W - 10:W - 7, :] = red
    for fx in (W // 3, 2 * W // 3):
        o[11:H - 11, fx, :] = (255, 255, 255, 46)
    for fy in (H // 3, 2 * H // 3):
        o[fy, :, :] = (255, 255, 255, 46)
    cxo, cyo, bw, bh = W // 2, H // 2, 18, 12
    for sx in (-1, 1):
        for sy in (-1, 1):
            x0_, y0_ = cxo + sx * bw, cyo + sy * bh
            o[min(y0_, y0_ - sy * 4):max(y0_, y0_ - sy * 4) + 1, x0_, :] = wht
            o[y0_, min(x0_, x0_ - sx * 6):max(x0_, x0_ - sx * 6) + 1, :] = wht
    hx, hy = W - 52, H - 30
    o[hy:hy + 17, hx:hx + 44, :] = (0, 0, 0, 90)
    hist = np.exp(-((np.arange(42) - 15) ** 2) / 60.0) * 0.8 + np.exp(-((np.arange(42) - 31) ** 2) / 30.0) * 0.5
    for i, v in enumerate(hist):
        hgt = int(v * 15)
        if hgt:
            o[hy + 16 - hgt:hy + 16, hx + 1 + i, :] = (230, 232, 236, 170)
    Image.fromarray(np.clip(o, 0, 255).astype(np.uint8), "RGBA").save(os.path.join(mdir, "monitor_osd.png"))
    # 바디 뒷면 LCD 용: HDMI 대신 AF-C
    o[2:10, W - 48:W - 26, :] = (0, 0, 0, 120)
    draw_text(o, W - 46, 3, "AF-C", dim)
    Image.fromarray(np.clip(o, 0, 255).astype(np.uint8), "RGBA").save(os.path.join(mdir, "lcd_osd.png"))


def build_grip_cage_full():
    m = Model("grip_cage_full")
    m.box([-0.45, 3.0, 5.2], [16.45, 4.0, 10.7], "cage",
          over={"east": ("cage_rail", [0, 0, 16, 2]), "west": ("cage_rail", [0, 0, 16, 2])})
    m.box([12.0, 3.0, 3.1], [15.8, 4.0, 5.2], "cage", skip=("south",))
    # 왼쪽 판: 포트 창(가운데 비움)
    m.box([-1.35, 3.0, 5.6], [-0.45, 8.2, 10.3], "cage")
    m.box([-1.35, 10.6, 5.6], [-0.45, 13.2, 10.3], "cage")
    m.box([-1.35, 8.2, 5.6], [-0.45, 10.6, 6.6], "cage")
    m.box([-1.35, 8.2, 9.6], [-0.45, 10.6, 10.3], "cage")
    # 케이블 클램프 (왼쪽 판 바깥)
    m.box([-2.25, 10.9, 7.1], [-1.35, 12.2, 8.5], "metal_dark")
    m.box([-2.35, 11.2, 7.3], [-2.25, 11.9, 8.3], "knob_red", faces=("west",))
    # 앞 탑 플레이트 (핫슈 앞을 가로질러 카메라에 닿지 않게)
    m.box([-1.35, 13.2, 4.6], [16.45, 14.0, 6.6], "cage", over={"up": ("cage_rail", [0, 0, 16, 4], 90)})
    m.box([15.75, 11.9, 4.6], [16.45, 13.2, 6.6], "cage")                       # 오른쪽 기둥 (그립 바깥)
    for cx in (1.0, 7.2, 13.4):                                                  # 콜드슈 3개
        m.box([cx - 1.0, 14.0, 4.85], [cx + 1.0, 14.25, 6.35], "metal_dark")
        m.box([cx - 1.1, 14.25, 4.85], [cx - 0.75, 14.45, 6.35], "metal_silver")
        m.box([cx + 0.75, 14.25, 4.85], [cx + 1.1, 14.45, 6.35], "metal_silver")
    m.cyl("y", 7.2, 8.0, 0.95, 2.45, 3.0, "knurl", cap_lo="dial_cap")
    return m


MON_A = (8.0, 2.0, 8.0)       # 모니터 앵커: 콜드슈 발 바닥
MON_W, MON_H, MON_D = 140 * MM, 88 * MM, 22 * MM


def build_monitor_field(name="monitor_field", MW=None, MH=None, MD=None, hood=5.5):
    MW = MW or MON_W; MH = MH or MON_H; MD = MD or MON_D
    m = Model(name)
    cx, y0, cz = MON_A
    m.box([cx - 1.1, y0, cz - 1.1], [cx + 1.1, y0 + 0.3, cz + 1.1], "metal_dark", over={"down": ("flash_foot", [0, 0, 16, 16])})
    m.cyl("y", cx, cz, 1.2, y0 + 0.3, y0 + 0.8, "knurl", cap_hi="dial_cap", cap_lo="dial_cap")
    m.box([cx - 0.7, y0 + 0.8, cz - 0.6], [cx + 0.7, y0 + 3.0, cz + 0.6], "metal_dark")          # 브래킷 기둥
    m.cyl("x", y0 + 3.4, cz, 0.8, cx - 1.0, cx + 1.0, "metal_dark", cap_lo="dial_cap", cap_hi="dial_cap", segs=8)
    m.cyl("x", y0 + 3.4, cz, 0.9, cx + 1.0, cx + 1.6, "knob_red", cap_hi="knob_red", segs=8)       # 빨간 잠금 손잡이
    m.box([cx + 1.6, y0 + 2.7, cz - 0.55], [cx + 2.0, y0 + 4.1, cz + 0.55], "knob_red")
    m.box([cx - 0.6, y0 + 3.6, cz - 0.6], [cx + 0.6, y0 + 4.5, cz + 0.6], "metal_dark")
    by0 = y0 + 4.5
    bz0, bz1 = cz - MD / 2, cz + MD / 2
    m.rbox([cx - MW / 2, by0, bz0], [cx + MW / 2, by0 + MH, bz1], 0.45, "monitor_back", axis="z",
           over={"south": ("monitor_bezel", [0, 0, 16, 16])})
    m.box([cx - MW / 2 - 0.5, by0 + 1.3, cz - 0.62], [cx - MW / 2, by0 + 2.3, cz + 0.62], "metal_dark")   # HDMI 플러그 쉘
    m.box([cx - MW / 2 - 1.4, by0 + 1.38, cz - 0.55], [cx - MW / 2 - 0.5, by0 + 2.22, cz + 0.55], "cable")     # 플러그 부트
    # 차양 (위·양옆 덮개, 촬영자 쪽으로)
    hz1 = bz1 + hood
    m.box([cx - MW / 2 - 0.25, by0 + MH, bz1 - 0.2], [cx + MW / 2 + 0.25, by0 + MH + 0.25, hz1], "rubber",
          over={"down": ("hood_inner", [0, 0, 16, 16])})
    m.box([cx - MW / 2 - 0.25, by0 + 0.4, bz1 - 0.2], [cx - MW / 2, by0 + MH, hz1 - 1.0], "rubber",
          over={"east": ("hood_inner", [0, 0, 16, 16])})
    m.box([cx + MW / 2, by0 + 0.4, bz1 - 0.2], [cx + MW / 2 + 0.25, by0 + MH, hz1 - 1.0], "rubber",
          over={"west": ("hood_inner", [0, 0, 16, 16])})
    return m


def monitor_parts():
    make_monitor_textures()
    return {
        "grip_cage_full": (build_grip_cage_full(), "grip", CAGE_ANCHOR, "grip"),
        "monitor_field": (build_monitor_field(), "monitor", MON_A, None),
    }


if __name__ == "__main__" and "--monitor" in sys.argv:
    make_textures()
    make_extra_textures()
    parts = monitor_parts()
    for name, (m, slot, anchor, sock) in parts.items():
        m.save("rig/" + name)
        gui_rot = (25, 35, 0) if slot == "monitor" else (25, 215, 0)
        with open(os.path.join(MODEL_DIR, name + ".json"), "w") as f:
            json.dump({"parent": f"{NS}:item/rig/{name}", "display": part_display(m, gui_rot=gui_rot)}, f, indent=2)
    # 낡은 케이지에도 포트 창
    cage = build_grip_cage()
    cage.save("rig/grip_cage")
    out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
    body = build_body()
    lens = build_lens_std()
    top = (7.2, 14.0, 5.7)
    mon = parts["monitor_field"][0]
    rig = [(body, (0, 0, 0)), (lens, offset("lens", LA), SOCKETS["lens"], 0.9), (parts["grip_cage_full"][0], (0, 0, 0)),
           (mon, tuple(np.array(top) - np.array(MON_A)), top, 0.72)]
    render(rig, [16, -30, 0], size=512).save(os.path.join(out, "monitor_back.png"))
    render(rig, [16, 150, 0], size=512).save(os.path.join(out, "monitor_front.png"))
    render([(m, (0, 0, 0)) for m in [parts["monitor_field"][0]]], [20, 30, 0], size=256).save(os.path.join(out, "part_monitor.png"))


# ==============================================================================================
# 1.6.0: 새 바디 4종 (상표·로고 없음). 렌즈 마운트 중심은 모두 (7.2, 8.9), 앞면 z 6.0 → 렌즈 소켓 그대로.
def _emount(m, front=6.0, ring="metal_silver", collar=3.75):
    mx, my = MOUNT_C
    m.cyl("z", mx, my, collar, front - 0.14, front, "body_matte", cap_lo="body_matte")
    m.cyl("z", mx, my, 3.5, MOUNT_Z, front - 0.14, ring, cap_lo="mount_face")
    m.box([mx - 1.8, my - 1.25, MOUNT_Z - 0.014], [mx + 1.8, my + 1.25, MOUNT_Z - 0.006], "body_matte",
          faces=("north",), over={"north": ("rubber", [0, 0, 4, 4])})
    m.box([mx - 1.565, my - 1.04, MOUNT_Z - 0.022], [mx + 1.565, my + 1.04, MOUNT_Z - 0.016], "sensor",
          faces=("north",), over={"north": ("sensor", [0, 0, 16, 16])})
    m.cyl("z", 11.15, 6.05, 0.42, front - 0.38, front, "metal_silver", cap_lo="dial_cap", segs=8)


def _shoe(m, cx, y, z0, z1):
    m.box([cx - 1.15, y, z0], [cx + 1.15, y + 0.15, z1], "metal_dark", skip=("down",))
    m.box([cx - 0.7, y + 0.15, z0 + 0.3], [cx + 0.7, y + 0.17, z0 + 1.5], "shoe_contacts", faces=("up",),
          over={"up": ("shoe_contacts", [0, 0, 16, 16])})
    for sx in (-1, 1):
        m.box([cx + sx * 1.25 - 0.18, y + 0.15, z0], [cx + sx * 1.25 + 0.18, y + 0.38, z1], "metal_silver")
        x0, x1 = (cx - 1.25, cx - 0.6) if sx < 0 else (cx + 0.6, cx + 1.25)
        m.box([x0, y + 0.38, z0], [x1, y + 0.46, z1], "metal_silver")


def _lcd(m, x0, y0, x1, y1, zb, depth=0.6, hinge=True):
    m.box([x0 - 0.25, y0 - 0.25, zb], [x1 + 0.25, y1 + 0.25, zb + depth], "body_matte", skip=("north",))
    m.box([x0, y0, zb + depth], [x1, y1, zb + depth + 0.14], "lcd", faces=("south", "east", "west", "up", "down"),
          over={"south": ("lcd", [0, 0, 16, 16])})
    if hinge:
        m.box([x0 + 0.2, y1 + 0.25, zb], [x1 - 0.2, y1 + 0.52, zb + 0.38], "metal_dark", skip=("north",))


def _buttons(m, z, pts):
    for (bx, by, r) in pts:
        m.cyl("z", bx, by, r, z, z + 0.16, "button", cap_hi="dial_cap", segs=8)


def build_body_ff():
    """풀프레임 미러리스 (α7 계열 비율 126×67(+EVF 혹)×59mm). EVF 가 가운데 혹 위, 핫슈는 혹 꼭대기."""
    m = Model("camera_body_ff_base")
    m.rbox([-0.4, 4.0, 6.0], [16.4, 12.9, 10.4], 0.4, "body_matte", axis="z", over={"down": ("body_bottom", [0, 0, 16, 16])})
    m.rbox([12.0, 4.2, 2.7], [16.2, 12.0, 6.0], 0.5, "leather", axis="y")
    m.rbox([12.3, 4.5, 2.25], [15.9, 11.7, 2.7], 0.4, "leather", axis="y", skip=("south",))
    m.box([11.6, 4.6, 3.3], [12.0, 11.6, 6.0], "leather", skip=("east",))
    m.box([12.2, 12.0, 2.9], [16.0, 12.45, 6.0], "body_matte", skip=("down",))
    # EVF 혹 (계단식 프리즘)
    m.box([4.2, 12.9, 6.3], [10.2, 14.1, 10.4], "body_matte", skip=("down",))
    m.box([4.6, 14.1, 6.8], [9.8, 14.8, 10.2], "body_matte", skip=("down",))
    m.box([5.0, 14.8, 7.2], [9.4, 15.0, 10.0], "body_matte", skip=("down",))
    m.box([4.6, 12.9, 6.0], [9.8, 13.6, 6.3], "body_matte", skip=("south", "down"))
    _shoe(m, 7.2, 15.0, 7.25, 9.85)
    # EVF 아이컵
    m.rbox([5.3, 12.75, 10.4], [9.1, 14.75, 11.4], 0.3, "rubber", axis="z")
    m.box([5.85, 13.15, 11.4], [8.55, 14.35, 11.42], "evf_glass", faces=("south",), over={"south": ("evf_glass", [0, 0, 16, 16])})
    # 셔터·전면 다이얼·후면 다이얼·모드 다이얼·노출 보정
    m.cyl("y", 13.9, 4.1, 0.9, 12.45, 12.62, "knurl", cap_hi="dial_cap", cap_lo="dial_cap")
    m.cyl("y", 13.9, 4.1, 0.55, 12.62, 12.9, "metal_silver", cap_hi="dial_cap")
    m.cyl("z", 13.3, 11.6, 0.95, 2.55, 2.9, "knurl", cap_lo="dial_cap")
    m.cyl("y", 13.8, 8.4, 1.25, 12.9, 13.7, "knurl", cap_hi="dial_cap")
    m.cyl("y", 11.4, 9.3, 0.95, 12.9, 13.5, "knurl", cap_hi="dial_cap")
    m.cyl("y", 2.4, 8.6, 1.05, 12.9, 13.55, "knurl", cap_hi="dial_cap")
    m.cyl("y", 10.9, 7.4, 0.36, 12.9, 13.08, "button", cap_hi="movie_btn", segs=8)
    _emount(m)
    m.box([10.9, 11.3, 5.94], [11.6, 11.95, 6.0], "af_lamp", faces=("north",), over={"north": ("af_lamp", [0, 0, 16, 16])})
    m.box([-0.72, 11.2, 7.6], [-0.4, 11.9, 8.45], "metal_silver", skip=("east",))
    m.box([16.4, 11.2, 7.6], [16.72, 11.9, 8.45], "metal_silver", skip=("west",))
    m.box([-0.43, 5.2, 6.7], [-0.4, 10.8, 9.6], "port_door", faces=("west",), over={"west": ("port_door", [0, 0, 16, 16])})
    m.box([16.4, 5.6, 7.0], [16.43, 10.2, 9.6], "port_door", faces=("east",), over={"east": ("port_door", [0, 0, 16, 16])})
    _lcd(m, 1.1, 4.7, 10.5, 10.2, 10.4)
    m.rbox([11.0, 10.4, 10.4], [16.0, 12.5, 10.85], 0.2, "leather", axis="z", skip=("north",))
    m.cyl("z", 13.6, 6.9, 1.2, 10.4, 10.7, "knurl", cap_hi="wheel_face")
    m.box([12.4, 9.0, 10.4], [13.4, 10.0, 10.75], "rubber", skip=("north",))                 # 조이스틱
    _buttons(m, 10.4, ((12.3, 4.9, 0.34), (14.9, 4.9, 0.34), (15.0, 9.4, 0.36), (11.8, 11.6, 0.3), (3.4, 11.4, 0.3)))
    return m


def build_body_vlog():
    """브이로그 컴팩트 (ZV-E10 계열 115×63×45mm). EVF 없음, 큰 3캡슐 마이크, 녹화 버튼, 줌 레버."""
    m = Model("camera_body_vlog_base")
    m.rbox([0.4, 4.0, 6.0], [15.6, 12.4, 9.6], 0.35, "body_matte", axis="z", over={"down": ("body_bottom", [0, 0, 16, 16])})
    m.rbox([12.3, 4.3, 3.7], [15.4, 11.5, 6.0], 0.45, "leather", axis="y")
    m.box([12.4, 11.5, 3.9], [15.3, 11.9, 6.0], "body_matte", skip=("down",))
    # 마이크 (윈드스크린 받침 + 망)
    m.rbox([4.6, 12.4, 6.15], [9.8, 12.95, 7.6], 0.2, "body_matte", axis="y")
    m.box([4.9, 12.95, 6.35], [9.5, 12.97, 7.4], "grille", faces=("up",), over={"up": ("grille", [0, 0, 16, 16])})
    _shoe(m, 7.2, 12.4, 7.75, 9.35)
    # 셔터 + 줌 레버, 큰 녹화 버튼, 전원
    m.cyl("y", 13.9, 4.8, 0.95, 11.9, 12.05, "metal_dark", cap_hi="dial_cap", cap_lo="dial_cap")
    m.box([12.8, 11.92, 3.75], [15.0, 12.05, 4.3], "metal_dark")
    m.cyl("y", 13.9, 4.8, 0.55, 12.05, 12.3, "metal_silver", cap_hi="dial_cap")
    m.cyl("y", 13.6, 7.6, 0.62, 12.4, 12.62, "button", cap_hi="movie_btn")
    m.cyl("y", 11.6, 8.6, 0.38, 12.4, 12.55, "button", cap_hi="dial_cap", segs=8)
    m.cyl("y", 10.7, 8.6, 0.38, 12.4, 12.55, "button", cap_hi="dial_cap", segs=8)
    _emount(m, collar=3.6)
    m.box([2.0, 11.3, 5.95], [2.6, 11.9, 6.0], "movie_btn", faces=("north",), over={"north": ("movie_btn", [0, 0, 16, 16])})  # 탈리 램프
    m.box([0.08, 11.0, 7.0], [0.4, 11.7, 7.8], "metal_silver", skip=("east",))
    m.box([15.6, 11.0, 7.0], [15.92, 11.7, 7.8], "metal_silver", skip=("west",))
    # 옆으로 펼치는 LCD (닫힌 상태로 뒤를 봄) + 왼쪽 힌지
    _lcd(m, 1.0, 4.45, 10.6, 10.55, 9.6, depth=0.55, hinge=False)
    m.box([0.4, 4.6, 9.6], [0.75, 10.4, 10.15], "metal_dark", skip=("north",))
    m.box([0.0, 5.6, 6.6], [0.4, 10.4, 9.2], "port_door", faces=("west",), over={"west": ("port_door", [0, 0, 16, 16])})
    m.cyl("z", 13.5, 7.0, 1.05, 9.6, 9.85, "knurl", cap_hi="wheel_face")
    _buttons(m, 9.6, ((12.3, 4.95, 0.32), (14.8, 4.95, 0.32), (14.8, 9.6, 0.34), (12.3, 9.6, 0.34)))
    return m


def build_body_film():
    """레트로 필름 감성 바디 (FM2 / Zf 계열 144×103×49mm). 은색 윗판·아랫판, 가죽 몸통, 프리즘 혹, 다이얼."""
    m = Model("camera_body_film_base")
    m.box([-0.2, 4.0, 6.0], [16.2, 4.8, 10.0], "metal_silver")
    m.box([0.0, 4.8, 6.05], [16.0, 11.2, 9.95], "leather", over={"north": ("leather", [0, 0, 16, 8]), "south": ("leather", [0, 0, 16, 8])})
    m.box([-0.2, 11.2, 6.0], [16.2, 12.6, 10.0], "metal_silver")
    m.rbox([13.4, 5.0, 5.3], [15.7, 10.9, 6.05], 0.3, "leather", axis="y")             # 작은 그립 혹
    # 프리즘 혹
    m.box([4.4, 12.6, 6.3], [10.0, 14.3, 9.8], "metal_silver", skip=("down",))
    m.box([4.8, 14.3, 6.8], [9.6, 15.2, 9.5], "metal_silver", skip=("down",))
    m.box([5.4, 13.0, 6.22], [9.0, 14.1, 6.3], "body_matte", faces=("north",))          # 앞 명판 (빈칸)
    _shoe(m, 7.2, 15.2, 6.95, 9.3)
    # 둥근 접안부
    m.cyl("z", 7.2, 13.6, 0.95, 9.8, 10.6, "rubber", cap_hi="evf_glass")
    # 셔터 다이얼 + 셔터 버튼(가운데), 노출 보정, ISO/되감기 다이얼
    m.cyl("y", 12.6, 8.2, 1.45, 12.6, 13.55, "knurl", cap_hi="dial_cap")
    m.cyl("y", 12.6, 8.2, 0.42, 13.55, 13.85, "metal_silver", cap_hi="dial_cap")
    m.cyl("y", 15.0, 7.2, 0.8, 12.6, 13.25, "knurl", cap_hi="dial_cap")
    m.cyl("y", 3.0, 8.0, 1.45, 12.6, 13.5, "knurl", cap_hi="dial_cap")
    m.box([2.2, 13.5, 7.85], [3.8, 13.62, 8.15], "metal_silver")                          # 되감기 크랭크
    m.box([10.5, 12.6, 9.0], [13.0, 12.8, 9.4], "metal_silver")                           # 와인딩 레버
    m.cyl("y", 10.6, 9.2, 0.3, 12.6, 12.9, "metal_silver", cap_hi="dial_cap", segs=8)
    _emount(m, ring="metal_silver", collar=3.95)
    m.cyl("z", 2.0, 7.6, 0.45, 5.7, 6.05, "metal_silver", cap_lo="dial_cap", segs=8)       # 셀프타이머 레버
    m.box([1.75, 7.0, 5.62], [2.25, 7.6, 5.75], "metal_silver")
    m.box([-0.52, 10.4, 7.6], [-0.2, 11.1, 8.4], "metal_silver", skip=("east",))
    m.box([16.2, 10.4, 7.6], [16.52, 11.1, 8.4], "metal_silver", skip=("west",))
    m.box([-0.03, 5.4, 6.8], [0.0, 10.4, 9.2], "port_door", faces=("west",), over={"west": ("port_door", [0, 0, 16, 16])})
    _lcd(m, 1.2, 4.9, 10.2, 10.4, 10.0, depth=0.5)
    _buttons(m, 10.0, ((12.0, 5.2, 0.32), (14.6, 5.2, 0.32), (14.6, 9.8, 0.34), (12.0, 9.8, 0.34), (13.3, 7.5, 0.5)))
    return m


def build_body_cine():
    """시네마 박스 (FX3 계열 130×78×84mm). 위쪽 방열 핀, 측면 통풍구, 일체형 탑 핸들(콜드슈), EVF 없음."""
    m = Model("camera_body_cine_base")
    m.rbox([-0.3, 4.0, 5.8], [16.3, 12.4, 10.9], 0.35, "body_matte", axis="z", over={"down": ("body_bottom", [0, 0, 16, 16])})
    m.rbox([12.2, 4.2, 2.9], [16.1, 11.8, 5.8], 0.5, "leather", axis="y")
    m.box([12.3, 11.8, 3.1], [16.0, 12.2, 5.8], "body_matte", skip=("down",))
    # 방열 핀 (위 뒤쪽) + 옆 통풍구
    for i in range(9):
        x = 0.8 + i * 1.2
        m.box([x, 12.4, 8.3], [x + 0.55, 12.95, 10.7], "body_matte", skip=("down",))
    for side, x in (("west", -0.33), ("east", 16.3)):
        xx = [x, x + 0.03] if side == "east" else [x, x + 0.03]
        m.box([xx[0], 9.4, 8.4], [xx[1], 11.8, 10.6], "grille", faces=(side,), over={side: ("grille", [0, 0, 16, 16])})
    # 1/4" 나사 구멍
    for (x, z) in ((3.0, 6.6), (11.4, 6.6), (14.2, 8.8)):
        m.cyl("y", x, z, 0.32, 12.4, 12.45, "metal_dark", cap_hi="dial_cap", segs=8)
    # 탑 핸들 (기둥 2 + 손잡이 + 콜드슈 + XLR 2구)
    for x0 in (1.0, 11.8):
        m.box([x0, 12.4, 6.2], [x0 + 1.3, 14.6, 7.8], "body_matte")
    m.rbox([0.5, 14.6, 5.9], [13.6, 15.6, 8.1], 0.3, "rubber", axis="x")
    _shoe(m, 7.2, 15.6, 6.0, 8.0)
    for x in (2.2, 4.4):
        m.cyl("z", x, 15.1, 0.42, 5.7, 5.9, "metal_silver", cap_lo="dial_cap", segs=8)
    # 셔터·녹화(빨강)·줌 레버
    m.cyl("y", 13.9, 4.3, 0.9, 12.2, 12.35, "metal_dark", cap_hi="dial_cap", cap_lo="dial_cap")
    m.cyl("y", 13.9, 4.3, 0.55, 12.35, 12.6, "metal_silver", cap_hi="dial_cap")
    m.cyl("y", 14.6, 7.0, 0.62, 12.4, 12.62, "button", cap_hi="movie_btn")
    m.cyl("y", 13.6, 9.6, 1.1, 12.4, 12.9, "knurl", cap_hi="dial_cap")
    _emount(m, front=5.8)
    m.box([1.6, 11.2, 5.75], [2.2, 11.8, 5.8], "movie_btn", faces=("north",), over={"north": ("movie_btn", [0, 0, 16, 16])})  # 탈리
    m.box([-0.33, 5.0, 6.4], [-0.3, 9.0, 8.4], "port_door", faces=("west",), over={"west": ("port_door", [0, 0, 16, 16])})
    _lcd(m, 1.0, 4.5, 10.6, 10.6, 10.9, depth=0.55)
    m.cyl("z", 13.6, 7.2, 1.2, 10.9, 11.2, "knurl", cap_hi="wheel_face")
    _buttons(m, 10.9, ((12.3, 4.9, 0.34), (14.9, 4.9, 0.34), (14.9, 9.6, 0.36), (12.3, 9.6, 0.36), (14.9, 11.6, 0.32)))
    return m


NEW_BODIES = {"ff": build_body_ff, "vlog": build_body_vlog, "film": build_body_film, "cine": build_body_cine}


if __name__ == "__main__" and "--bodies" in sys.argv:
    make_textures()
    make_extra_textures()
    make_monitor_textures()
    base = json.load(open(os.path.join(MODEL_DIR, "camera_body.json")))
    out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
    sheet = Image.new("RGB", (1024, 256 * len(NEW_BODIES)))
    lens = build_lens_std()
    for i, (key, fn) in enumerate(NEW_BODIES.items()):
        m = fn()
        m.save("rig/camera_body_%s_base" % key)
        item = dict(base)
        item["textures"] = {"particle": base["textures"]["particle"]}
        with open(os.path.join(MODEL_DIR, "camera_body_%s.json" % key), "w") as f:
            json.dump(item, f, indent=2)
        rig = [(m, (0, 0, 0)), (lens, offset("lens", LA), SOCKETS["lens"], 0.9)]
        for j, ang in enumerate(([20, 30, 0], [15, 150, 0], [20, -60, 0], [70, 30, 0])):
            sheet.paste(render(rig if j != 1 else [(m, (0, 0, 0))], ang, size=256), (j * 256, i * 256))
    sheet.save(os.path.join(out, "bodies.png"))



# ==============================================================================================
# 1.6.0: SD 카드 · 앨범 스프라이트, 노트북 블록, 인화 사진 모델, 사진 보조 텍스처
def make_photo_assets():
    # SD 카드 3종: 모서리 잘린 카드 + 금속 단자 + 색 라벨
    for name, body, label, stripe in (("sd_card_16", (40, 44, 52), (60, 120, 210), (230, 232, 236)),
                                      ("sd_card_64", (24, 24, 28), (200, 50, 50), (240, 240, 240)),
                                      ("sd_card_256", (30, 28, 24), (214, 170, 60), (250, 236, 190))):
        a = _sprite()
        for y in range(2, 15):
            for x in range(4, 13):
                if y < 4 and x > 10 - (y - 2):
                    continue
                _px(a, x, y, body)
        for x in (5, 6, 7, 8, 9):
            for y in (2, 3):
                if not (y < 4 and x > 10 - (y - 2)):
                    _px(a, x, y, (205, 175, 80))
        for y in range(6, 13):
            for x in range(5, 12):
                _px(a, x, y, label)
        for x in range(5, 12):
            _px(a, x, 9, stripe)
        _px(a, 12, 7, (150, 150, 150)); _px(a, 12, 8, (150, 150, 150))
        _outline(a, (12, 12, 14))
        save_sprite(name, a)
    # 앨범: 갈색 가죽 표지 + 꽂힌 사진 + 실 제본
    a = _sprite()
    for y in range(2, 14):
        for x in range(3, 14):
            _px(a, x, y, (112 - (x == 3) * 30, 72 - (x == 3) * 20, 46 - (x == 3) * 12))
    for y in range(5, 10):
        for x in range(6, 12):
            _px(a, x, y, (240, 240, 236))
    for y in range(6, 9):
        for x in range(7, 11):
            _px(a, x, y, (90 + (y - 6) * 30, 150 - (y - 6) * 20, 190 - (y - 6) * 50))
    for y in range(3, 13, 2):
        _px(a, 4, y, (220, 210, 190))
    _outline(a, (40, 24, 16))
    save_sprite("photo_album", a)

    mdir = os.path.join(ASSETS, "textures/misc"); os.makedirs(mdir, exist_ok=True)
    p = solid(32, 32, (238, 236, 230), noise=2.0, seed=601)
    Image.fromarray(finish(p), "RGBA").save(os.path.join(mdir, "photo_back.png"))
    l = solid(48, 32, (34, 37, 42), noise=1.0, seed=602)
    for i, x in enumerate((18, 23, 28)):
        l[15:18, x:x + 3, :3] = 120 + i * 30
    Image.fromarray(finish(l), "RGBA").save(os.path.join(mdir, "photo_loading.png"))

    # 인화 사진 아이템 모델 (builtin, 앞면 +Z)
    with open(os.path.join(MODEL_DIR, "photo_print.json"), "w") as f:
        json.dump({"parent": "builtin/entity", "gui_light": "front",
                   "textures": {"particle": f"{NS}:item/photo_album"},
                   "display": {
                       "gui": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]},
                       "ground": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.5, 0.5, 0.5]},
                       "fixed": {"rotation": [0, 180, 0], "translation": [0, 0, 0], "scale": [1.5, 1.5, 1.5]},
                       "head": {"rotation": [0, 180, 0], "translation": [0, 13, 7], "scale": [1, 1, 1]},
                       "thirdperson_righthand": {"rotation": [0, 0, 0], "translation": [0, 3, 1], "scale": [0.55, 0.55, 0.55]},
                       "thirdperson_lefthand": {"rotation": [0, 0, 0], "translation": [0, 3, 1], "scale": [0.55, 0.55, 0.55]},
                       "firstperson_righthand": {"rotation": [0, -90, 25], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68]},
                       "firstperson_lefthand": {"rotation": [0, 90, -25], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68]}}},
                  f, indent=2)

    # 노트북 블록 텍스처
    save_block_tex("lt_shell", solid(16, 16, (150, 154, 160), noise=2.0, seed=610))
    k = solid(16, 16, (150, 154, 160), noise=1.5, seed=611)
    for ry in range(1, 8, 2):
        for rx in range(1, 15, 2):
            k[ry, rx, :3] = (34, 36, 40)
    k[2:3, 4:12:1, :3] = (34, 36, 40) if False else k[2:3, 4:12, :3]
    k[7, 4:12, :3] = (34, 36, 40)
    k[10:15, 5:11, :3] = (128, 132, 138)                                # 트랙패드
    save_block_tex("lt_keys", k)
    sc = solid(32, 32, (14, 16, 20), noise=0.5, seed=612)
    sc[0:3, :, :3] = (30, 34, 40)
    rng = np.random.default_rng(9)
    for r in range(3):
        for c in range(4):
            x0, y0 = 2 + c * 7, 5 + r * 8
            col = rng.integers(60, 200, 3)
            sc[y0:y0 + 5, x0:x0 + 6, :3] = col
            sc[y0 + 3:y0 + 5, x0:x0 + 6, :3] = col * 0.6
    sc[29:31, 2:30, :3] = (60, 66, 74)
    save_block_tex("lt_screen", sc)
    save_block_tex("lt_lid", solid(16, 16, (138, 142, 148), noise=1.5, seed=613))


def build_laptop():
    m = Model("photo_laptop")
    m.box([1.0, 0.0, 2.0], [15.0, 1.2, 13.0], "lt_shell", over={"up": ("lt_keys", [0, 0, 16, 16])})
    lid_rot = {"origin": [8, 1.2, 12.5], "axis": "x", "angle": 22.5}
    m.box([1.0, 1.2, 12.0], [15.0, 10.6, 12.9], "lt_lid", rot=lid_rot, over={"north": ("lt_screen", [0, 0, 16, 16])})
    m.box([1.4, 1.2, 12.9], [14.6, 1.6, 13.0], "lt_shell")
    return m


def save_photo_assets():
    make_textures()
    make_photo_assets()
    m = build_laptop()
    bdir = os.path.join(ASSETS, "models/block"); os.makedirs(bdir, exist_ok=True)
    d = m.json(particle=f"{NS}:block/lt_shell")
    d["display"] = {
        "gui": {"rotation": [30, 225, 0], "translation": [0, 0, 0], "scale": [0.625] * 3},
        "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.25] * 3},
        "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [0.5] * 3},
        "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.375] * 3},
        "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, 0, 0], "scale": [0.4] * 3},
        "firstperson_lefthand": {"rotation": [0, 225, 0], "translation": [0, 0, 0], "scale": [0.4] * 3},
    }
    with open(os.path.join(bdir, "photo_laptop.json"), "w") as f:
        json.dump(d, f, indent=1)
    with open(os.path.join(MODEL_DIR, "photo_laptop.json"), "w") as f:
        json.dump({"parent": f"{NS}:block/photo_laptop"}, f, indent=2)
    bs = os.path.join(ASSETS, "blockstates"); os.makedirs(bs, exist_ok=True)
    with open(os.path.join(bs, "photo_laptop.json"), "w") as f:
        json.dump({"variants": {f"facing={k}": ({"model": f"{NS}:block/photo_laptop", "y": v} if v else
                                              {"model": f"{NS}:block/photo_laptop"})
                                for k, v in (("north", 0), ("east", 90), ("south", 180), ("west", 270))}}, f, indent=2)
    out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
    render([(m, (0, 0, 0))], [25, 200, 0], size=256).save(os.path.join(out, "laptop.png"))


if __name__ == "__main__" and "--photo" in sys.argv:
    save_photo_assets()


# ==============================================================================================
# 1.7.0: 부품 13종 추가 (렌즈 5 · 플래시/마이크 2 · 그립 2 · 필터 3 · 7" 모니터)
def make_more_textures():
    a = solid(32, 32, (128, 84, 50), noise=4.0, seed=701)                  # 호두나무 그립
    yy, xx = np.mgrid[0:32, 0:32].astype(np.float32)
    a[..., :3] += (np.sin(xx * 0.55 + np.sin(yy * 0.21) * 2.4) * 14)[..., None] * np.array([1.0, 0.7, 0.45])
    save_tex("wood", a)
    save_tex("softbox", solid(16, 16, (236, 236, 232), noise=1.5, seed=702))
    f = solid(16, 16, (70, 72, 76), noise=10.0, seed=703)                  # 마이크 폼 윈드스크린
    save_tex("foam", f)
    save_tex("mic_body", solid(16, 16, (38, 39, 42), noise=1.2, seed=704))
    save_tex("gimbal", solid(16, 16, (30, 31, 34), noise=1.5, seed=705))
    a = solid(32, 16, (30, 31, 34), noise=1.0, seed=706)                   # 짐벌 손잡이 버튼판
    a[4:12, 10:22, :3] = (52, 54, 58); a[6:10, 14:18, :3] = (200, 40, 40)
    save_tex("gimbal_panel", a)

    def filt(name, base, rings, alpha=255, dots=False):
        def fn(r, th):
            c = glass(r, base, rings, 1.0)
            if dots:
                d = ((np.sin(r * 90) * np.sin(th * 23)) > 0.92).astype(np.float32) * 40
                c = [c[i] + d for i in range(3)]
            return c + [np.full_like(r, alpha)]
        radial_tex(name, 64, fn)
    filt("filter_mist", (54, 56, 60), [(0.6, 0.12, (80, 82, 88)), (0.25, 0.1, (66, 68, 72))], dots=True)
    filt("filter_vnd", (16, 16, 18), [(0.75, 0.1, (34, 30, 40)), (0.3, 0.12, (10, 10, 12))])
    filt("filter_red", (150, 18, 20), [(0.6, 0.1, (190, 40, 40)), (0.25, 0.08, (120, 10, 14))])
    filt("anamorphic_front", (12, 16, 30), [(0.75, 0.06, (40, 60, 120)), (0.4, 0.08, (70, 46, 110))])


def _lens_seg(m):
    cx, cy, az = LA
    return lambda d0, d1, rmm, tex, **kw: m.cyl("z", cx, cy, rmm * MM, zc(az, d1), zc(az, d0), tex, **kw)


def build_lens_24_70():
    """풀프레임 표준 줌 24-70mm F2.8 (87.6×136mm, 82mm 필터) + 꽃잎 후드."""
    m = Model("lens_24_70")
    cx, cy, az = LA
    lens_common(m)
    seg = _lens_seg(m)
    seg(2.5, 12.0, 38.0, "lens_barrel", cap_hi="lens_barrel")
    seg(12.0, 46.0, 43.8, "lens_rib_coarse", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(46.0, 70.0, 43.4, "lens_barrel", cap_lo="lens_barrel")
    seg(70.0, 100.0, 43.8, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(100.0, 126.0, 43.0, "lens_barrel", cap_lo="lens_front")
    hz = lambda d: zc(az, d)
    petal = {0: 142, 22.5: 144, 45: 150, 67.5: 156, 90: 158}

    def pf(a):
        a = a % 180
        a = 180 - a if a > 90 else a
        return hz(petal[min(petal, key=lambda k: abs(k - a))])
    m.tube_z(cx, cy, 46.0 * MM, 1.6 * MM, hz(116), pf, "hood_outer", "hood_inner", "hood_outer")
    m.box([cx + 43.4 * MM - 0.02, cy - 0.25, zc(az, 58) - 0.3], [cx + 43.4 * MM + 0.05, cy + 0.25, zc(az, 58) + 0.3],
          "accent_orange", skip=("west",))
    return m


def build_lens_135():
    """135mm F1.8 망원 단렌즈 (89.5×127mm, 82mm 필터) + 둥근 후드."""
    m = Model("lens_135")
    cx, cy, az = LA
    lens_common(m)
    seg = _lens_seg(m)
    seg(2.5, 14.0, 38.0, "lens_barrel", cap_hi="lens_barrel")
    seg(14.0, 40.0, 44.7, "lens_barrel", cap_hi="lens_barrel")
    seg(40.0, 88.0, 44.9, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(88.0, 127.0, 44.2, "lens_barrel", cap_lo="lens_front")
    m.tube_z(cx, cy, 47.0 * MM, 1.6 * MM, zc(az, 118), lambda a: zc(az, 170), "hood_outer", "hood_inner", "hood_outer")
    m.box([cx + 44.7 * MM - 0.02, cy - 0.3, zc(az, 26) - 0.3], [cx + 44.7 * MM + 0.06, cy + 0.3, zc(az, 26) + 0.3],
          "badge_silver", skip=("west",))
    return m


def build_lens_tilt_shift():
    """24mm 틸트·시프트 (틸트 손잡이·시프트 레일, 큰 볼록 앞알)."""
    m = Model("lens_tilt_shift")
    cx, cy, az = LA
    lens_common(m)
    seg = _lens_seg(m)
    seg(2.5, 14.0, 34.0, "lens_barrel", cap_hi="lens_barrel")
    m.box([cx - 36 * MM, cy - 40 * MM, zc(az, 30)], [cx + 36 * MM, cy + 40 * MM, zc(az, 14)], "metal_dark")    # 틸트 블록
    m.cyl("x", cy, zc(az, 22), 0.75, cx + 36 * MM, cx + 36 * MM + 1.0, "knurl", cap_hi="dial_cap", segs=8)    # 틸트 손잡이
    m.cyl("y", cx, zc(az, 22), 0.6, cy + 40 * MM, cy + 40 * MM + 0.9, "knurl", cap_hi="dial_cap", segs=8)     # 시프트 손잡이
    m.box([cx - 0.3, cy - 40 * MM - 0.2, zc(az, 29)], [cx + 0.3, cy - 40 * MM, zc(az, 15)], "metal_silver")   # 레일 눈금
    seg(30.0, 70.0, 41.0, "lens_rib_fine", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(70.0, 88.0, 41.0, "lens_barrel", cap_lo="lens_barrel")
    seg(88.0, 96.0, 38.0, "lens_barrel", cap_lo="lens_front")
    seg(96.0, 101.0, 32.0, "lens_barrel", cap_lo="lens_front")
    return m


def build_lens_anamorphic():
    """50mm 아나모픽 시네 렌즈 (기어 링 하우징 + 가로로 긴 앞 유리)."""
    m = Model("lens_anamorphic")
    cx, cy, az = LA
    lens_common(m)
    seg = _lens_seg(m)
    seg(2.5, 10.0, 36.0, "lens_barrel", cap_hi="lens_barrel")
    seg(10.0, 34.0, 41.0, "lens_rib_coarse", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(3.0, 1.0))
    seg(34.0, 44.0, 39.0, "lens_barrel", cap_lo="lens_barrel")
    seg(44.0, 66.0, 41.0, "lens_rib_coarse", cap_hi="lens_barrel", cap_lo="lens_barrel", side_scale=(3.0, 1.0))
    m.rbox([cx - 40 * MM, cy - 26 * MM, zc(az, 88)], [cx + 40 * MM, cy + 26 * MM, zc(az, 66)], 0.4, "lens_barrel", axis="z",
           over={"north": ("anamorphic_front", [0, 0, 16, 16])})
    m.box([cx - 40 * MM - 0.04, cy - 0.25, zc(az, 80)], [cx - 40 * MM, cy + 0.25, zc(az, 72)], "accent_orange", faces=("west",))
    return m


def build_lens_helios():
    """빈티지 58mm F2 수동 렌즈 + 어댑터 (은색 조리개 링)."""
    m = Model("lens_helios")
    lens_common(m)
    seg = _lens_seg(m)
    seg(2.5, 9.0, 30.0, "metal_silver", cap_hi="metal_silver")
    seg(9.0, 40.0, 30.5, "lens_rib_fine", cap_hi="metal_silver", cap_lo="lens_barrel", side_scale=(2.0, 1.0))
    seg(40.0, 50.0, 31.0, "metal_silver", cap_lo="metal_silver")
    seg(50.0, 58.0, 30.0, "knurl", cap_lo="lens_barrel")
    seg(58.0, 64.0, 28.5, "lens_barrel", cap_lo="lens_front")
    return m


def build_flash_softbox():
    """스피드라이트 + 접이식 미니 소프트박스 (헤드 앞을 흰 천 상자로 덮음)."""
    m = build_flash_speedlite()
    m.name = "flash_softbox"
    cx, y0, cz = FA
    W = 62 * MM / 2
    yb1 = y0 + 1.0 + 66 * MM
    hy0, hy1 = yb1 + 0.9, yb1 + 0.9 + 38 * MM
    hz0 = cz - 3.9
    m.box([cx - W - 1.4, hy0 - 1.0, hz0 - 3.2], [cx + W + 1.4, hy1 + 1.0, hz0 - 0.1], "softbox",
          over={"south": ("hood_inner", [0, 0, 16, 16])})
    m.box([cx - W - 0.1, hy0 - 0.1, hz0 - 0.1], [cx + W + 0.1, hy1 + 0.1, hz0 + 0.6], "rubber")
    return m


def build_mic_shotgun():
    """샷건 마이크 (쇼크 마운트 + 폼 윈드스크린), 핫슈. 앞(-Z)을 향함."""
    m = Model("mic_shotgun")
    cx, y0, cz = FA
    flash_foot(m)
    m.box([cx - 0.35, y0 + 1.0, cz - 0.35], [cx + 0.35, y0 + 2.0, cz + 0.35], "metal_dark")
    yc = y0 + 3.0
    for z in (cz - 1.4, cz + 1.6):                                                   # 쇼크 마운트 링 2개
        m.cyl("z", cx, yc, 1.45, z - 0.25, z + 0.25, "rubber", cap_lo="rubber", cap_hi="rubber")
    m.box([cx - 0.3, y0 + 1.9, cz - 1.6], [cx + 0.3, yc - 1.2, cz + 1.8], "metal_dark")
    m.cyl("z", cx, yc, 0.85, cz - 3.5, cz + 3.6, "mic_body", cap_hi="metal_dark")
    m.cyl("z", cx, yc, 1.25, cz - 13.0, cz - 3.5, "foam", cap_lo="foam", cap_hi="foam")
    return m


def build_grip_gimbal():
    """3축 핸드헬드 짐벌 (바디 아래 퀵릴리즈 → 틸트·롤 모터 → 세로 손잡이). 바디 좌표, 크게 줄여 씀."""
    m = Model("grip_gimbal")
    m.box([2.0, 3.1, 6.2], [13.5, 4.0, 9.8], "metal_dark")                          # 퀵릴리즈 판
    m.box([13.5, 3.1, 7.0], [16.8, 4.0, 9.0], "gimbal")                             # 판 → 틸트 모터 팔
    m.cyl("x", 8.0, 8.0, 1.6, 16.8, 18.0, "gimbal", cap_lo="dial_cap", cap_hi="dial_cap")   # 틸트 모터 (오른쪽)
    m.box([16.9, -2.0, 7.2], [17.9, 8.0, 8.8], "gimbal")                            # 세로 팔
    m.box([7.0, -3.0, 7.2], [17.9, -2.0, 8.8], "gimbal")                            # 아래 가로 팔
    m.cyl("z", 7.8, -2.5, 1.7, 8.8, 10.2, "gimbal", cap_lo="dial_cap", cap_hi="dial_cap")   # 롤 모터 (뒤)
    m.cyl("y", 7.8, 9.5, 1.5, -6.0, -3.6, "gimbal", cap_hi="dial_cap", cap_lo="dial_cap")    # 팬 모터
    m.rbox([6.4, -15.5, 8.1], [9.2, -6.0, 10.9], 0.5, "rubber", axis="y", over={"south": ("gimbal_panel", [0, 0, 16, 16])})
    m.cyl("y", 7.8, 9.5, 1.6, -15.9, -15.5, "metal_dark", cap_lo="dial_cap")
    return m


def build_grip_wood():
    """호두나무 핸드 그립 (아래 판 + 오른쪽 그립을 감싸는 나무)."""
    m = Model("grip_wood")
    m.box([0.8, 3.35, 6.3], [16.2, 4.0, 9.7], "metal_dark")
    m.rbox([11.7, 3.35, 2.6], [16.5, 11.2, 6.25], 0.6, "wood", axis="y")
    m.rbox([12.0, 3.35, 2.2], [16.2, 10.9, 2.6], 0.5, "wood", axis="y", skip=("south",))
    m.box([16.2, 3.35, 6.25], [16.5, 9.0, 9.7], "wood")
    m.cyl("y", 8.0, 8.0, 0.8, 3.05, 3.35, "knurl", cap_lo="dial_cap")
    return m


MORE_LENS_FILTER = {   # 마운트 → 필터 나사산 (px), 필터 배율 (55mm 기준)
    "lens_24_70": (126 * MM, 1.49), "lens_135": (127 * MM, 1.49), "lens_tilt_shift": (101 * MM, 1.45),
    "lens_anamorphic": (88 * MM, 1.0), "lens_helios": (64 * MM, 0.89),
}


def more_parts():
    make_more_textures()
    make_monitor_textures()
    return {
        "lens_24_70": (build_lens_24_70(), "lens"),
        "lens_135": (build_lens_135(), "lens"),
        "lens_tilt_shift": (build_lens_tilt_shift(), "lens"),
        "lens_anamorphic": (build_lens_anamorphic(), "lens"),
        "lens_helios": (build_lens_helios(), "lens"),
        "flash_softbox": (build_flash_softbox(), "flash"),
        "mic_shotgun": (build_mic_shotgun(), "flash"),
        "grip_gimbal": (build_grip_gimbal(), "grip"),
        "grip_wood": (build_grip_wood(), "grip"),
        "filter_mist": (build_filter("filter_mist", "filter_mist"), "filter"),
        "filter_vnd": (build_filter("filter_vnd", "filter_vnd", cpl=True), "filter"),
        "filter_red": (build_filter("filter_red", "filter_red"), "filter"),
        "monitor_7in": (build_monitor_field("monitor_7in", 178 * MM, 118 * MM, 24 * MM, hood=6.5), "monitor"),
    }


if __name__ == "__main__" and "--more" in sys.argv:
    make_textures()
    make_extra_textures()
    parts = more_parts()
    out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
    sheet = Image.new("RGB", (5 * 200, 3 * 200), (240, 240, 240))
    for i, (name, (m, slot)) in enumerate(parts.items()):
        m.save("rig/" + name)
        gui_rot = {"lens": (25, 155, 0), "filter": (20, 160, 0), "monitor": (25, 35, 0)}.get(slot, (25, 215, 0))
        with open(os.path.join(MODEL_DIR, name + ".json"), "w") as f:
            json.dump({"parent": f"{NS}:item/rig/{name}", "display": part_display(m, gui_rot=gui_rot)}, f, indent=2)
        ang = [25, 155, 0] if slot in ("lens", "filter") else [25, 215, 0] if slot != "monitor" else [20, 30, 0]
        sheet.paste(render([(m, (0, 0, 0))], ang, size=200), ((i % 5) * 200, (i // 5) * 200))
    sheet.save(os.path.join(out, "more_parts.png"))
    body = build_body()
    rig = [(body, (0, 0, 0)), (parts["lens_24_70"][0], offset("lens", LA), SOCKETS["lens"], 0.8),
           (parts["mic_shotgun"][0], offset("flash", FA), SOCKETS["flash"], 0.7),
           (parts["grip_gimbal"][0], (0, 0, 0), (7.2, 4.0, 8.0), 0.8)]
    rig2 = [(body, (0, 0, 0)), (parts["lens_anamorphic"][0], offset("lens", LA), SOCKETS["lens"], 0.85),
            (parts["flash_softbox"][0], offset("flash", FA), SOCKETS["flash"], 0.55),
            (parts["grip_wood"][0], (0, 0, 0))]
    W = Image.new("RGB", (1024, 512))
    W.paste(render(rig, [15, 140, 0], size=512), (0, 0)); W.paste(render(rig2, [15, 140, 0], size=512), (512, 0))
    W.save(os.path.join(out, "more_rigs.png"))


# ==============================================================================================
# 1.10.0: 카메라 가방 (크로스백). 몸판 + 덮개 + 가죽 버클 + 양옆 D링, 아이템 모델엔 어깨끈 고리,
# 착용 모델(가방만)은 플레이어 엉덩이 앞에 그리고 끈은 렌더러가 몸을 따라 직접 그립니다.
def make_bag_textures():
    rng = np.random.default_rng(1010)
    yy, xx = np.mgrid[0:16, 0:16]

    def canvas(base, seed):
        a = solid(16, 16, base, noise=3.0, seed=seed)
        weave = ((xx + yy) % 2 == 0) * 6 - 3                 # 캔버스 짜임 (사선 격자)
        a[..., :3] = np.clip(a[..., :3].astype(np.int16) + weave[..., None], 0, 255)
        return a

    c = canvas((58, 61, 55), 1011)                            # 차콜 올리브 캔버스
    save_tex("bag_canvas", c)
    f = canvas((64, 67, 60), 1012)                            # 덮개: 위 절반 = 앞판, 아래 절반 = 윗면
    for y0 in (0, 8):
        f[y0, :, :3] = (102, 66, 40); f[y0 + 7, :, :3] = (102, 66, 40)
        f[y0:y0 + 8, 0, :3] = (102, 66, 40); f[y0:y0 + 8, 15, :3] = (102, 66, 40)
        for i in range(2, 14, 2):
            f[y0 + 1, i, :3] = (112, 98, 76); f[y0 + 6, i, :3] = (112, 98, 76)
        for j in (2, 4):
            f[y0 + j, 1, :3] = (112, 98, 76); f[y0 + j, 14, :3] = (112, 98, 76)
    f[5:6, 2:4, :3] = (226, 96, 36)                           # 주황 탭 라벨
    save_tex("bag_flap", f)
    l = solid(16, 16, (112, 72, 44), noise=5.0, seed=1013)   # 탄 가죽
    l[..., :3] = np.clip(l[..., :3].astype(np.int16) + (rng.random((16, 16)) < 0.08)[..., None] * -18, 0, 255)
    save_tex("bag_leather", l)
    s = solid(16, 16, (30, 31, 33), noise=1.5, seed=1014)    # 나일론 웨빙 끈: 4텍셀마다 반복
    for x in range(16):
        k = x % 4
        if k == 0:
            s[:, x, :3] = (22, 22, 24)
        elif k == 3:
            s[:, x, :3] = (48, 49, 52)
    s[::2, 1::4, :3] = (40, 41, 44)
    s[::3, 0::4, :3] = (110, 112, 116)                        # 가장자리 스티치
    save_tex("bag_strap", s)


def build_camera_bag(worn=False):
    m = Model("camera_bag_worn" if worn else "camera_bag")
    # 몸판 (앞 = 북쪽 -z), 모서리 둥글게
    m.rbox([2.0, 1.4, 5.6], [14.0, 10.0, 10.4], 0.8, "bag_canvas", axis="z")
    # 아래 가죽 테두리
    m.rbox([1.9, 0.8, 5.5], [14.1, 1.8, 10.5], 0.7, "bag_leather", axis="z")
    # 덮개: 윗면 + 앞으로 접힌 판
    m.box([1.8, 10.0, 5.3], [14.2, 10.35, 10.6], "bag_canvas", over={"up": ("bag_flap", [0, 8, 16, 16])})
    m.box([1.8, 4.2, 5.05], [14.2, 10.35, 5.35], "bag_canvas", over={"north": ("bag_flap", [0, 0, 16, 8])})
    # 가죽 버클 끈 + 금속 버클
    m.box([7.2, 2.4, 4.8], [8.8, 6.0, 5.1], "bag_leather")
    m.box([6.8, 3.7, 4.6], [9.2, 4.9, 4.85], "metal_silver")
    m.box([7.3, 4.0, 4.5], [8.7, 4.6, 4.62], "bag_leather")
    # 앞 지퍼 포켓 줄 + 옆 D링 + 주황 탭
    m.box([3.0, 2.6, 5.5], [6.4, 2.85, 5.6], "metal_silver")
    for x0 in (1.55, 14.05):
        m.box([x0, 8.7, 7.5], [x0 + 0.4, 10.2, 8.5], "metal_silver")
    m.box([14.0, 5.0, 7.6], [14.3, 7.0, 8.4], "accent_orange")
    if not worn:
        # 어깨끈 고리: D링에서 위로 모이는 두 줄 + 윗부분 (아이콘용)
        L = 9.6
        for cx, ang in ((4.9, -45), (11.1, 45)):
            cy = 9.6 + (L / 2) * math.cos(math.radians(45)) - 0.6
            m.box([cx - 0.6, cy - L / 2, 7.75], [cx + 0.6, cy + L / 2, 8.25], "bag_strap",
                  rot={"origin": [cx, cy, 8.0], "axis": "z", "angle": ang},
                  over={f: ("bag_strap", [0, 0, 4, 16]) for f in ("north", "south", "east", "west")})
        m.box([6.6, 14.6, 7.75], [9.4, 15.8, 8.25], "bag_strap")
    return m


def save_bag_assets():
    make_textures()
    make_bag_textures()
    item = build_camera_bag(False)
    d = part_display(item, gui_rot=(18, 160, 0), size=15.0)
    d["thirdperson_righthand"] = disp([0, 180, 0], 0.42, (8, 8, 8), (0, -1.5, 1.5))
    d["thirdperson_lefthand"] = disp([0, 180, 0], 0.42, (8, 8, 8), (0, -1.5, 1.5))
    item.save("camera_bag", display=d)
    worn = build_camera_bag(True)
    worn.save("rig/camera_bag_worn")
    out = os.path.join(ROOT, "build/preview"); os.makedirs(out, exist_ok=True)
    a = render([(item, (0, 0, 0))], [18, 160, 0], size=360)
    b = render([(item, (0, 0, 0))], [10, 210, 0], size=360)
    im = Image.new("RGBA", (720, 360)); im.paste(a, (0, 0)); im.paste(b, (360, 0))
    im.save(os.path.join(out, "camera_bag.png"))


if __name__ == "__main__" and "--bag" in sys.argv:
    save_bag_assets()
