#!/usr/bin/env python3
"""Generate HUD-style face assets + a 3-page preview."""
import math
import os
from PIL import Image, ImageDraw, ImageFont, ImageFilter

ROOT = os.path.dirname(os.path.dirname(__file__))
IMG = os.path.join(ROOT, "src/common/images")
DESIGN = os.path.join(os.path.dirname(ROOT), "dashboard-design")

SIZE = 466
S = SIZE * 2
C = S / 2.0

CYAN = (34, 211, 238)
GREEN = (0, 230, 118)
YELLOW = (255, 196, 0)
RED = (255, 59, 48)
BLUE = (91, 140, 255)

F_BOLD = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
F_REG = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
F_CN = "/usr/share/fonts/truetype/droid/DroidSansFallbackFull.ttf"


def fnt(path, px, scale=2):
    return ImageFont.truetype(path, int(px * scale))


def pt(r, a, s=2):
    rad = math.radians(a)
    return (C + r * s * math.cos(rad), C + r * s * math.sin(rad))


def frame(d, alpha=1.0):
    # polar grid
    for r in (60, 110, 160, 198):
        d.ellipse([C - r * 2, C - r * 2, C + r * 2, C + r * 2],
                  outline=(CYAN[0], CYAN[1], CYAN[2], int(7 * alpha)), width=2)
    for a in range(0, 360, 30):
        d.line([pt(24, a), pt(224, a)], fill=(CYAN[0], CYAN[1], CYAN[2], int(5 * alpha)), width=2)

    # ticks
    for a in range(0, 360, 4):
        major = (a % 20 == 0)
        r0 = 208 if major else 213
        r1 = 221
        col = (CYAN[0], CYAN[1], CYAN[2], int((62 if major else 26) * alpha))
        d.line([pt(r0, a), pt(r1, a)], fill=col, width=3 if major else 1)

    # crosshair
    d.line([(28 * 2, C), (438 * 2, C)], fill=(CYAN[0], CYAN[1], CYAN[2], int(9 * alpha)), width=2)
    d.line([(C, 28 * 2), (C, 438 * 2)], fill=(CYAN[0], CYAN[1], CYAN[2], int(9 * alpha)), width=2)

    # corner brackets
    inset = 24 * 2
    arm = 44 * 2
    col = (CYAN[0], CYAN[1], CYAN[2], int(70 * alpha))
    corners = [(inset, inset, 1, 1), (S - inset, inset, -1, 1),
               (inset, S - inset, 1, -1), (S - inset, S - inset, -1, -1)]
    for x, y, dx, dy in corners:
        d.line([(x, y), (x + dx * arm, y)], fill=col, width=4)
        d.line([(x, y), (x, y + dy * arm)], fill=col, width=4)

    # scanlines
    for y in range(0, S, 12):
        d.line([(0, y), (S, y)], fill=(CYAN[0], CYAN[1], CYAN[2], 3), width=2)


def zone_arc(d):
    segs = [(0, 70, GREEN), (70, 120, YELLOW), (120, 200, RED)]
    for v0, v1, c in segs:
        a0 = 135 + 270 * v0 / 200.0
        a1 = 135 + 270 * v1 / 200.0
        r = 226 * 2
        d.arc([C - r, C - r, C + r, C + r], a0, a1,
              fill=(c[0], c[1], c[2], 120), width=6)


def spaced(d, text, y, px, color, gap, scale=2):
    f = fnt(F_REG, px, scale)
    widths = [d.textlength(ch, font=f) for ch in text]
    total = sum(widths) + gap * (len(text) - 1) * scale
    x = C - total / 2
    for ch, w in zip(text, widths):
        d.text((x, y * scale), ch, font=f, fill=color, anchor="lm")
        x += w + gap * scale


def is_cjk(ch):
    o = ord(ch)
    return (0x4E00 <= o <= 0x9FFF) or (0x3000 <= o <= 0x303F) or (0xFF00 <= o <= 0xFFEF)


def mixed(d, text, y, cjk_px, latin_px, color, scale=2, centered=True, x_left=None):
    widths = []
    for ch in text:
        f = fnt(F_CN, cjk_px, scale) if is_cjk(ch) else fnt(F_REG, latin_px, scale)
        widths.append(d.textlength(ch, font=f))
    total = sum(widths)
    x = (C - total / 2) if centered else x_left * scale
    for ch, w in zip(text, widths):
        f = fnt(F_CN, cjk_px, scale) if is_cjk(ch) else fnt(F_REG, latin_px, scale)
        d.text((x, y * scale), ch, font=f, fill=color, anchor="lm")
        x += w


def mixed_at(d, text, cx, y, cjk_px, latin_px, color, scale=1):
    widths = []
    for ch in text:
        f = fnt(F_CN, cjk_px, scale) if is_cjk(ch) else fnt(F_REG, latin_px, scale)
        widths.append(d.textlength(ch, font=f))
    total = sum(widths)
    x = cx - total / 2
    for ch, w in zip(text, widths):
        f = fnt(F_CN, cjk_px, scale) if is_cjk(ch) else fnt(F_REG, latin_px, scale)
        d.text((x, y), ch, font=f, fill=color, anchor="lm")
        x += w


def build_assets():
    base = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(base)
    frame(d)
    base.resize((SIZE, SIZE), Image.LANCZOS).save(os.path.join(IMG, "hud-frame.png"))

    speed = base.copy()
    ds = ImageDraw.Draw(speed)
    zone_arc(ds)
    speed.resize((SIZE, SIZE), Image.LANCZOS).save(os.path.join(IMG, "hud-speed.png"))
    print("assets saved")


def load_bg(name):
    im = Image.open(os.path.join(IMG, name)).convert("RGBA")
    return im.resize((S, S), Image.LANCZOS)


def draw_progress(base, speed, color, alpha_flow=True):
    d = ImageDraw.Draw(base)
    a_end = 135 + 270 * speed / 200.0
    r = 204 * 2
    d.arc([C - r, C - r, C + r, C + r], 135, a_end, fill=(color[0], color[1], color[2], 255), width=12 * 2)

    glow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    hx, hy = pt(204, a_end)
    ImageDraw.Draw(glow).ellipse([hx - 22 * 2, hy - 22 * 2, hx + 22 * 2, hy + 22 * 2],
                                 fill=(color[0], color[1], color[2], 210))
    glow = glow.filter(ImageFilter.GaussianBlur(10 * 2))
    base.alpha_composite(glow)

    d = ImageDraw.Draw(base)
    d.ellipse([hx - 7 * 2, hy - 7 * 2, hx + 7 * 2, hy + 7 * 2], fill=(color[0], color[1], color[2], 255))
    d.ellipse([hx - 3 * 2, hy - 3 * 2, hx + 3 * 2, hy + 3 * 2], fill=(255, 255, 255, 255))

    # flow dots behind head
    if alpha_flow:
        for k in range(9):
            a = a_end - (k + 1) * 4.5
            if a < 135:
                break
            x, y = pt(204, a)
            rr = 2.4 * 2
            d.ellipse([x - rr, y - rr, x + rr, y + rr],
                      fill=(255, 255, 255, int(150 * (1 - k / 9.0))))


def text_c(d, txt, y, px, color, font=F_REG):
    d.text((C, y * 2), txt, font=fnt(font, px), fill=color, anchor="mm")


def text_l(d, txt, x, y, px, color, font=F_REG):
    d.text((x * 2, y * 2), txt, font=fnt(font, px), fill=color, anchor="lm")


def speed_page(speed=95):
    color = GREEN if speed < 70 else (YELLOW if speed <= 120 else RED)
    base = load_bg("hud-speed.png")
    draw_progress(base, speed, color)
    d = ImageDraw.Draw(base)
    spaced(d, "SPEED", 104, 13, (CYAN[0], CYAN[1], CYAN[2], 210), 6)
    text_c(d, str(speed), 232, 176, (255, 255, 255, 255), F_BOLD)
    spaced(d, "km/h", 300, 12, (130, 200, 210, 220), 4)
    text_l(d, "TRIP", 158, 352, 16, (CYAN[0], CYAN[1], CYAN[2], 200))
    text_l(d, "12.4 km", 206, 352, 30, (255, 255, 255, 255), F_BOLD)
    mixed(d, "SAT 14/9", 404, 13, 13, (CYAN[0], CYAN[1], CYAN[2], 190))
    return base


def alt_page(alt=1286):
    base = load_bg("hud-frame.png")
    d = ImageDraw.Draw(base)
    frac = min(1.0, alt / 3000.0)
    a_end = 135 + 270 * frac
    r = 204 * 2
    d.arc([C - r, C - r, C + r, C + r], 135, a_end, fill=(BLUE[0], BLUE[1], BLUE[2], 235), width=10)
    spaced(d, "ALTITUDE", 104, 13, (CYAN[0], CYAN[1], CYAN[2], 210), 6)
    text_c(d, "1 286", 232, 128, (255, 255, 255, 255), F_BOLD)
    text_c(d, "m", 296, 22, (140, 180, 200, 220))
    mixed(d, "气压计 · 实时", 356, 17, 17, (CYAN[0], CYAN[1], CYAN[2], 200))
    mixed(d, "GPS 12 · ±5 m", 404, 13, 13, (CYAN[0], CYAN[1], CYAN[2], 190))
    return base


def temp_page(temp=26):
    base = load_bg("hud-frame.png")
    d = ImageDraw.Draw(base)
    spaced(d, "TEMPERATURE", 104, 13, (CYAN[0], CYAN[1], CYAN[2], 210), 5)
    text_c(d, "26°", 224, 150, (255, 255, 255, 255), F_BOLD)
    mixed(d, "杭州 · 多云", 296, 22, 22, (170, 200, 210, 230))
    mixed(d, "体感 28° · 湿度 62%", 334, 20, 20, (150, 180, 195, 220))
    mixed(d, "今日 18° ~ 27°", 370, 16, 16, (120, 150, 165, 210))
    return base


def dots(d, idx):
    for i in range(3):
        x = C + (i - 1) * 16 * 2
        y = 430 * 2
        col = (255, 255, 255, 255) if i == idx else (60, 80, 90, 255)
        r = 3.4 * 2
        d.ellipse([x - r, y - r, x + r, y + r], fill=col)


def build_preview():
    pages = [speed_page(95), alt_page(), temp_page()]
    W, H = 1618, 730
    sheet = Image.new("RGB", (W, H), (6, 8, 11))
    sd = ImageDraw.Draw(sheet)
    for i in range(70, 0, -1):
        r = 950 * i / 70
        k = (1 - i / 70) ** 2
        sd.ellipse([W / 2 - r, 40 - r, W / 2 + r, 40 + r],
                   fill=(int(6 + 10 * k), int(8 + 26 * k), int(11 + 30 * k)))

    f_title = ImageFont.truetype(F_CN, 24)
    f_sub = ImageFont.truetype(F_CN, 13)
    sd.text((50, 40), "小米手表 行车仪表 科技风", font=f_title, fill=(235, 240, 244), anchor="lm")
    sd.text((50, 72), "极坐标网格 / 刻度环 / 角标取景框 / 青蓝配色", font=f_sub, fill=(110, 140, 150), anchor="lm")

    xs = [50, 50 + 466 + 60, 50 + 2 * (466 + 60)]
    labels = [("主页 车速", "SPEED / TRIP / SAT", GREEN),
              ("左滑 海拔", "ALT / 气压计", BLUE),
              ("右滑 温度", "TEMP / 天气", CYAN)]
    for i, (page, x) in enumerate(zip(pages, xs)):
        d = ImageDraw.Draw(page)
        dots(d, i)
        flat = Image.new("RGBA", (S, S), (0, 0, 0, 255))
        flat.alpha_composite(page)
        mask = Image.new("L", (S, S), 0)
        ImageDraw.Draw(mask).ellipse([2, 2, S - 2, S - 2], fill=255)
        face = flat.convert("RGB").resize((466, 466), Image.LANCZOS)
        m = mask.resize((466, 466), Image.LANCZOS)
        sheet.paste(face, (x, 120), m)
        mixed_at(sd, labels[i][0], x + 233, 612, 18, 18, (238, 242, 245), 1)
        mixed_at(sd, labels[i][1], x + 233, 640, 12, 12, labels[i][2], 1)

    sd.text((W / 2, 694), "示意图 / 466×466 圆屏 / 非真机截图", font=ImageFont.truetype(F_CN, 11), fill=(80, 100, 108), anchor="mm")
    out = os.path.join(DESIGN, "hud-preview.png")
    sheet.save(out)
    print("preview:", out)


if __name__ == "__main__":
    build_assets()
    build_preview()
