#!/usr/bin/env python3
"""Generate image assets for the cockpit quick app."""
import math
import os
from PIL import Image, ImageDraw

OUT = os.path.join(os.path.dirname(os.path.dirname(__file__)), "src/common/images")
SIZE = 466
SS = 4
S = SIZE * SS
CX = CY = S / 2.0

GREEN = (0, 230, 118)
YELLOW = (255, 196, 0)
RED = (255, 59, 48)


def arc(d, r, a0, a1, w, color):
    box = [CX - r, CY - r, CX + r, CY + r]
    d.arc(box, a0, a1, fill=color, width=int(round(w)))


def make_ring():
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    r = 197 * SS
    w = 6 * SS
    a = 130
    # 225deg (from 12 o'clock) start, 270deg sweep
    segs = [(0, 70, GREEN), (70, 120, YELLOW), (120, 200, RED)]
    for v0, v1, c in segs:
        s = 135 + 270 * v0 / 200.0
        e = 135 + 270 * v1 / 200.0
        # draw in chunks so angles above 360 work consistently
        start = s
        while start < e - 0.01:
            stop = min(e, start + 90)
            arc(d, r, start, stop, w, (c[0], c[1], c[2], a))
            start = stop
    img = img.resize((SIZE, SIZE), Image.LANCZOS)
    img.save(os.path.join(OUT, "ring.png"))


def make_glow(name, color):
    size = 160
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    px = img.load()
    cx = cy = size / 2.0
    maxr = size / 2.0
    for y in range(size):
        for x in range(size):
            d = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            t = max(0.0, 1.0 - d / maxr)
            a = int(215 * (t ** 2.2))
            px[x, y] = (color[0], color[1], color[2], a)
    img.save(os.path.join(OUT, name))


def make_logo():
    size = 192
    ss = 4
    s = size * ss
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle([0, 0, s - 1, s - 1], radius=44 * ss, fill=(14, 15, 18, 255))
    cx = cy = s / 2.0
    r = 66 * ss
    w = 11 * ss
    segs = [(135, 229.5, GREEN), (229.5, 297, YELLOW), (297, 405, RED)]
    for a0, a1, c in segs:
        box = [cx - r, cy - r, cx + r, cy + r]
        d.arc(box, a0, a1, fill=(c[0], c[1], c[2], 255), width=w)
    # head dot at 80% of the sweep
    ang = math.radians(225 + 270 * 0.8)
    hx = cx + r * math.sin(ang)
    hy = cy - r * math.cos(ang)
    d.ellipse([hx - 9 * ss, hy - 9 * ss, hx + 9 * ss, hy + 9 * ss], fill=(255, 255, 255, 255))
    img = img.resize((size, size), Image.LANCZOS)
    img.save(os.path.join(OUT, "logo.png"))


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    make_ring()
    make_glow("glow-green.png", GREEN)
    make_glow("glow-yellow.png", YELLOW)
    make_glow("glow-red.png", RED)
    make_logo()
    print("assets:", sorted(os.listdir(OUT)))
