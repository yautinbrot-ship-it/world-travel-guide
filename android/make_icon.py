#!/usr/bin/env python3
"""Generate the World Travel Guide launcher icon (flat globe) + repo icon-512.png.
Usage: python3 make_icon.py [repo_root]"""
import os, sys, math
from PIL import Image, ImageDraw

root = sys.argv[1] if len(sys.argv) > 1 else '.'
S = 960
img = Image.new('RGB', (S, S))
px = img.load()
for y in range(S):
    for x in range(S):
        t = (x + y) / (2 * S)
        px[x, y] = (int(3 + 55 * t), int(130 - 35 * t), int(200 + 25 * t))
d = ImageDraw.Draw(img, 'RGBA')
cx = cy = S // 2
R = int(S * 0.335)
d.ellipse([cx - R, cy - R, cx + R, cy + R], fill=(56, 170, 240))
green = (52, 199, 123)
blobs = [(0.36, 0.30, 0.16, 0.10), (0.55, 0.24, 0.10, 0.07), (0.62, 0.42, 0.13, 0.16),
         (0.44, 0.52, 0.09, 0.08), (0.68, 0.62, 0.08, 0.055), (0.30, 0.55, 0.07, 0.09),
         (0.52, 0.68, 0.06, 0.045)]
for (fx, fy, rx, ry) in blobs:
    d.ellipse([cx - R * rx + (fx - 0.5) * 2 * R * 0.82, cy - R * ry + (fy - 0.5) * 2 * R * 0.82,
               cx + R * rx + (fx - 0.5) * 2 * R * 0.82, cy + R * ry + (fy - 0.5) * 2 * R * 0.82], fill=green)
for k in (-0.55, 0, 0.55):
    w = int(R * 2 * math.sqrt(max(0.05, 1 - k * k)))
    d.ellipse([cx - w // 2, cy - R, cx + w // 2, cy + R], outline=(255, 255, 255, 200), width=int(S * 0.008))
d.line([cx - R, cy, cx + R, cy], fill=(255, 255, 255, 200), width=int(S * 0.008))
d.ellipse([cx - R, cy - R, cx + R, cy + R], outline=(255, 255, 255, 235), width=int(S * 0.011))

resdir = os.path.join(root, 'android', 'res')
for name, size in [('mdpi', 48), ('hdpi', 72), ('xhdpi', 96), ('xxhdpi', 144), ('xxxhdpi', 192)]:
    out = os.path.join(resdir, f'mipmap-{name}')
    os.makedirs(out, exist_ok=True)
    img.resize((size, size), Image.LANCZOS).save(os.path.join(out, 'ic_launcher.png'))
    img.resize((size, size), Image.LANCZOS).save(os.path.join(out, 'ic_launcher_round.png'))
img.resize((512, 512), Image.LANCZOS).save(os.path.join(root, 'icon-512.png'))
print('icon ok')
