#!/usr/bin/env python3
"""Render the Afinador logo (tuning fork + sound waves on amber gradient).

Generates:
  - assets/logo.png / assets/logo.svg source for the README
  - legacy mipmap ic_launcher.webp / ic_launcher_round.webp at all densities
"""
import math
import os
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "src", "main", "res")

C_TOP = (255, 201, 77)     # FFC94D
C_MID = (255, 179, 0)      # FFB300
C_BOT = (230, 81, 0)       # E65100
WHITE = (255, 255, 255)


def gradient(size):
    """Diagonal linear gradient matching the adaptive-icon background."""
    img = Image.new("RGB", (size, size))
    px = img.load()
    for y in range(size):
        for x in range(size):
            t = (x + y) / (2 * (size - 1))
            if t < 0.45:
                u = t / 0.45
                c = tuple(int(C_TOP[i] + (C_MID[i] - C_TOP[i]) * u) for i in range(3))
            else:
                u = (t - 0.45) / 0.55
                c = tuple(int(C_MID[i] + (C_BOT[i] - C_MID[i]) * u) for i in range(3))
            px[x, y] = c
    return img


def bezier(p0, p1, p2, n=40):
    pts = []
    for i in range(n + 1):
        t = i / n
        x = (1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t * t * p2[0]
        y = (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t * t * p2[1]
        pts.append((x, y))
    return pts


def draw_fork(d, s, alpha=255):
    """Draw fork + waves in 108-unit design space scaled to size s."""
    k = s / 108.0

    def P(x, y):
        return (x * k, y * k)

    def line(p0, p1, w, a=alpha):
        col = WHITE + (a,)
        d.line([P(*p0), P(*p1)], fill=col, width=int(round(w * k)))
        r = w * k / 2
        for p in (p0, p1):
            x, y = P(*p)
            d.ellipse([x - r, y - r, x + r, y + r], fill=col)

    def curve(pts, w, a=alpha):
        col = WHITE + (a,)
        scaled = [P(*p) for p in pts]
        d.line(scaled, fill=col, width=int(round(w * k)), joint="curve")
        r = w * k / 2
        for p in (scaled[0], scaled[-1]):
            d.ellipse([p[0] - r, p[1] - r, p[0] + r, p[1] + r], fill=col)

    w = 5.5
    # Prongs
    line((46, 30), (46, 51), w)
    line((62, 30), (62, 51), w)
    # U bend: bottom half of circle centered (54,51) r=8
    bend = [(54 + 8 * math.cos(math.radians(a)), 51 + 8 * math.sin(math.radians(a)))
            for a in range(0, 181, 4)]
    curve(bend, w)
    # Stem
    line((54, 59), (54, 77), w)
    # Waves
    curve(bezier((36, 38), (30, 47), (36, 56)), 3.5, int(alpha * 0.9))
    curve(bezier((29, 33), (20, 47), (29, 61)), 3.5, int(alpha * 0.55))
    curve(bezier((72, 38), (78, 47), (72, 56)), 3.5, int(alpha * 0.9))
    curve(bezier((79, 33), (88, 47), (79, 61)), 3.5, int(alpha * 0.55))


def render(size, shape="rounded"):
    base = gradient(size).convert("RGBA")
    overlay = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw_fork(ImageDraw.Draw(overlay), size)
    base = Image.alpha_composite(base, overlay)

    mask = Image.new("L", (size, size), 0)
    md = ImageDraw.Draw(mask)
    if shape == "circle":
        md.ellipse([0, 0, size - 1, size - 1], fill=255)
    else:
        md.rounded_rectangle([0, 0, size - 1, size - 1], radius=int(size * 0.18), fill=255)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(base, (0, 0), mask)
    return out


def main():
    os.makedirs(os.path.join(ROOT, "assets"), exist_ok=True)
    logo = render(1024)
    logo.resize((512, 512), Image.LANCZOS).save(os.path.join(ROOT, "assets", "logo.png"))

    densities = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for name, px in densities.items():
        d = os.path.join(RES, f"mipmap-{name}")
        os.makedirs(d, exist_ok=True)
        big = render(px * 4)
        big.resize((px, px), Image.LANCZOS).save(os.path.join(d, "ic_launcher.webp"), "WEBP", quality=95)
        bigc = render(px * 4, shape="circle")
        bigc.resize((px, px), Image.LANCZOS).save(os.path.join(d, "ic_launcher_round.webp"), "WEBP", quality=95)
    print("logo + mipmaps generated")


if __name__ == "__main__":
    main()
