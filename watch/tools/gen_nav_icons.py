#!/usr/bin/env python3
"""Generate white navigation maneuver icons (96x96, transparent)."""
import math
import os
from PIL import Image, ImageDraw

OUT = os.path.join(os.path.dirname(os.path.dirname(__file__)), "src/common/images")
SIZE = 96
SS = 4
S = SIZE * SS
W = 9 * SS          # stroke width
WHITE = (255, 255, 255, 255)


def line(d, p0, p1):
    d.line([p0, p1], fill=WHITE, width=W)
    for p in (p0, p1):
        d.ellipse([p[0] - W / 2, p[1] - W / 2, p[0] + W / 2, p[1] + W / 2], fill=WHITE)


def head(d, tip, direction, size=26):
    """Arrow head with tip at `tip`, pointing along `direction` (radians)."""
    dx, dy = math.cos(direction), math.sin(direction)
    px, py = -dy, dx
    s = size * SS
    base = (tip[0] - dx * s, tip[1] - dy * s)
    left = (base[0] + px * s * 0.62, base[1] + py * s * 0.62)
    right = (base[0] - px * s * 0.62, base[1] - py * s * 0.62)
    d.polygon([tip, left, right], fill=WHITE)


def arrow(d, p0, p1, size=26):
    line(d, p0, p1)
    head(d, p1, math.atan2(p1[1] - p0[1], p1[0] - p0[0]), size)


def canvas():
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    return img, ImageDraw.Draw(img)


def save(img, name):
    img = img.resize((SIZE, SIZE), Image.LANCZOS)
    img.save(os.path.join(OUT, name))


def straight():
    img, d = canvas()
    arrow(d, (48 * SS, 86 * SS), (48 * SS, 18 * SS))
    save(img, "nav-straight.png")


def left():
    img, d = canvas()
    line(d, (54 * SS, 86 * SS), (54 * SS, 56 * SS))
    line(d, (54 * SS, 56 * SS), (30 * SS, 56 * SS))
    head(d, (12 * SS, 56 * SS), math.pi)
    save(img, "nav-left.png")


def right():
    img, d = canvas()
    line(d, (42 * SS, 86 * SS), (42 * SS, 56 * SS))
    line(d, (42 * SS, 56 * SS), (66 * SS, 56 * SS))
    head(d, (84 * SS, 56 * SS), 0)
    save(img, "nav-right.png")


def slight_left():
    img, d = canvas()
    arrow(d, (58 * SS, 86 * SS), (30 * SS, 20 * SS))
    save(img, "nav-slight-left.png")


def slight_right():
    img, d = canvas()
    arrow(d, (38 * SS, 86 * SS), (66 * SS, 20 * SS))
    save(img, "nav-slight-right.png")


def uturn():
    img, d = canvas()
    line(d, (32 * SS, 86 * SS), (32 * SS, 48 * SS))
    # half circle from (32,48) to (64,48)
    pts = []
    for i in range(13):
        a = math.pi + math.pi * i / 12
        pts.append((48 * SS + 16 * SS * math.cos(a), 48 * SS + 16 * SS * math.sin(a)))
    for i in range(len(pts) - 1):
        line(d, pts[i], pts[i + 1])
    line(d, (64 * SS, 48 * SS), (64 * SS, 70 * SS))
    head(d, (64 * SS, 86 * SS), math.pi / 2)
    save(img, "nav-uturn.png")


def arrive():
    img, d = canvas()
    line(d, (40 * SS, 86 * SS), (40 * SS, 20 * SS))
    d.polygon([(40 * SS, 22 * SS), (78 * SS, 34 * SS), (40 * SS, 48 * SS)], fill=WHITE)
    save(img, "nav-arrive.png")


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    straight()
    left()
    right()
    slight_left()
    slight_right()
    uturn()
    arrive()
    print("nav icons done")
