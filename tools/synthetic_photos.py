#!/usr/bin/env python3
"""Generate 6 synthetic test photos (portrait/food/night/landscape/indoor/bright)
as PNGs plus a metrics.json (mean luminance, clipped white/black ratios,
highlight/shadow ratios, mean RGB).

Pure stdlib (zlib/struct PNG writer) - no Pillow needed.
Scenes mirror app/src/test/java/com/lo/flashlab/SyntheticPhotos.kt so the
Kotlin tests and these files exercise the same images.

Usage: python3 tools/synthetic_photos.py [output_dir]   (default tools/synthetic)
"""
import json
import math
import os
import struct
import sys
import zlib

W, H = 192, 144  # 2x the Kotlin test size for eyeballing


def noise(x, y, amp):
    h = (x * 374761393 + y * 668265263) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((h ^ (h >> 16)) % (2 * amp + 1)) - amp


def ellipse(nx, ny, cx, cy, rx, ry):
    return ((nx - cx) / rx) ** 2 + ((ny - cy) / ry) ** 2 <= 1.0


def clamp(v):
    return max(0, min(255, int(round(v))))


def portrait(nx, ny, x, y):
    n = noise(x, y, 4)
    if ellipse(nx, ny, .5, .42, .16, .24):
        return 216 + n, 164 + n, 128 + n          # skin face
    if ellipse(nx, ny, .5, .24, .19, .16):
        return 52 + n, 38 + n, 30 + n             # hair
    if ny > .72 and ellipse(nx, ny, .5, .95, .34, .32):
        return 70 + n, 80 + n, 110 + n            # shirt
    v = 58 - ny * 22
    return v + n, v + 4 + n, v + 12 + n           # dim room


def food(nx, ny, x, y):
    n = noise(x, y, 5)
    if ellipse(nx, ny, .42, .48, .20, .26):
        return 228 + n, 120 + n, 42 + n
    if ellipse(nx, ny, .60, .40, .14, .18):
        return 196 + n, 52 + n, 38 + n
    if ellipse(nx, ny, .52, .62, .13, .15):
        return 214 + n, 168 + n, 60 + n
    if ellipse(nx, ny, .5, .5, .38, .44):
        return 238 + n, 232 + n, 220 + n          # plate
    return 112 + n, 76 + n, 50 + n                # warm table


def night(nx, ny, x, y):
    n = noise(x, y, 3)
    building = (.05 <= nx <= .30 and ny > .45) or (.62 <= nx <= .92 and ny > .38)
    if building and (x % 18 in range(4, 9)) and (y % 22 in range(6, 11)):
        return 240, 200, 120                      # lit window
    if ellipse(nx, ny, .82, .16, .05, .07):
        return 235, 238, 245                      # moon
    if building:
        return 18 + n, 20 + n, 30 + n
    if ny > .85:
        return 14 + n, 14 + n, 20 + n
    v = 16 + ny * 14
    return v + n, v + 4 + n, v + 16 + n           # dark sky


def landscape(nx, ny, x, y):
    n = noise(x, y, 4)
    if ellipse(nx, ny, .78, .18, .07, .10):
        return 252, 240, 190                      # sun
    if ny < .52:
        t = ny / .52
        return 90 + t * 90 + n, 150 + t * 60 + n, 225 + n   # sky
    if ny < .68:
        return 70 + n, 130 + n, 74 + n            # hills
    return 52 + n, 112 + n, 48 + n                # meadow


def indoor(nx, ny, x, y):
    n = noise(x, y, 4)
    if .68 <= nx <= .92 and .12 <= ny <= .55:
        return 225 + n, 232 + n, 238 + n          # window
    if ny > .78:
        return 96 + n, 74 + n, 56 + n             # floor
    if .10 <= nx <= .45 and .55 <= ny <= .80:
        return 120 + n, 96 + n, 84 + n            # sofa
    v = 150 - ny * 30
    return v + n, v - 8 + n, v - 22 + n           # warm wall


def bright(nx, ny, x, y):
    n = noise(x, y, 3)
    if ellipse(nx, ny, .5, .5, .22, .30):
        return 242 + n, 226 + n, 210 + n
    if ny > .8:
        return 228 + n, 224 + n, 216 + n
    v = 238 - ny * 12
    return v + n, v - 2 + n, v - 8 + n


SCENES = {
    "portrait": portrait, "food": food, "night": night,
    "landscape": landscape, "indoor": indoor, "bright": bright,
}


def render(fn):
    rows = []
    for y in range(H):
        row = bytearray()
        for x in range(W):
            r, g, b = fn(x / (W - 1), y / (H - 1), x, y)
            row += bytes((clamp(r), clamp(g), clamp(b)))
        rows.append(bytes(row))
    return rows


def write_png(path, rows):
    def chunk(tag, data):
        c = struct.pack(">I", len(data)) + tag + data
        return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
    raw = b"".join(b"\x00" + row for row in rows)
    png = (b"\x89PNG\r\n\x1a\n"
           + chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 2, 0, 0, 0))
           + chunk(b"IDAT", zlib.compress(raw, 9))
           + chunk(b"IEND", b""))
    with open(path, "wb") as f:
        f.write(png)


def metrics(rows):
    n = W * H
    sum_l = sum_r = sum_g = sum_b = 0.0
    clipped_white = clipped_black = highlights = shadows = 0
    for row in rows:
        for i in range(0, len(row), 3):
            r, g, b = row[i], row[i + 1], row[i + 2]
            lum = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0
            sum_l += lum; sum_r += r; sum_g += g; sum_b += b
            if r == g == b == 255:
                clipped_white += 1
            if r == g == b == 0:
                clipped_black += 1
            if lum > 0.85:
                highlights += 1
            if lum < 0.15:
                shadows += 1
    return {
        "width": W, "height": H,
        "meanLuminance": round(sum_l / n, 4),
        "highlightRatio": round(highlights / n, 4),
        "shadowRatio": round(shadows / n, 4),
        "clippedWhiteRatio": round(clipped_white / n, 4),
        "clippedBlackRatio": round(clipped_black / n, 4),
        "meanRGB": [round(sum_r / n, 1), round(sum_g / n, 1), round(sum_b / n, 1)],
    }


def main():
    out_dir = sys.argv[1] if len(sys.argv) > 1 else os.path.join(
        os.path.dirname(os.path.abspath(__file__)), "synthetic")
    os.makedirs(out_dir, exist_ok=True)
    all_metrics = {}
    for name, fn in SCENES.items():
        rows = render(fn)
        write_png(os.path.join(out_dir, name + ".png"), rows)
        all_metrics[name] = metrics(rows)
        print(name, all_metrics[name])
    with open(os.path.join(out_dir, "metrics.json"), "w") as f:
        json.dump(all_metrics, f, indent=2)
    print("wrote", len(SCENES), "PNGs + metrics.json to", out_dir)


if __name__ == "__main__":
    main()
