#!/usr/bin/env python3
"""Draws the 1024 px iPhone app icon (full-bleed, no alpha: iOS rounds it). Run from repo root."""
import os
import numpy as np
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "ios/Sonaric/Assets.xcassets/AppIcon.appiconset/icon-1024.png")
N = 1024
SS = 2  # draw the bars at 2x and shrink for smooth edges

yy, xx = np.mgrid[0:N, 0:N].astype(np.float32)
t = (xx + yy) / (2 * (N - 1))
c0 = np.array([0x1C, 0x16, 0x50], np.float32)
c1 = np.array([0x09, 0x0A, 0x14], np.float32)
img = c0[None, None, :] * (1 - t[..., None]) + c1[None, None, :] * t[..., None]
d = np.sqrt((xx - N / 2) ** 2 + (yy - N / 2) ** 2) / (N * 0.43)
glow = np.clip(1 - d, 0, 1)[..., None] * 0.28
img = img * (1 - glow) + np.array([0x8B, 0x6B, 0xFF], np.float32)[None, None, :] * glow

bars = Image.new("L", (N * SS, N * SS), 0)
dr = ImageDraw.Draw(bars)
heights = [20, 34, 50, 64, 44, 28, 16]
bw, gap = 6.0, 4.2
total = len(heights) * bw + (len(heights) - 1) * gap
unit = N * SS / 108.0 * 1.0
x0 = (108 - total) / 2
for i, h in enumerate(heights):
    x = (x0 + i * (bw + gap)) * unit
    y = (54 - h / 2) * unit
    dr.rounded_rectangle([x, y, x + bw * unit, y + h * unit], radius=bw * unit / 2, fill=255)
mask = np.asarray(bars.resize((N, N), Image.LANCZOS), np.float32)[..., None] / 255.0

stops = [(0.0, (0x3D, 0xE0, 0xFF)), (0.5, (0x8B, 0x6B, 0xFF)), (1.0, (0xFF, 0x4D, 0x6D))]
ys = np.clip((yy - 20 * N / 108.0) / (68 * N / 108.0), 0, 1)
grad = np.zeros((N, N, 3), np.float32)
for (p0, a), (p1, b) in zip(stops[:-1], stops[1:]):
    sel = (ys >= p0) & (ys <= p1)
    u = ((ys - p0) / (p1 - p0))[..., None]
    seg = np.array(a, np.float32) * (1 - u) + np.array(b, np.float32) * u
    grad = np.where(sel[..., None], seg, grad)

out = img * (1 - mask) + grad * mask
Image.fromarray(np.clip(out, 0, 255).astype(np.uint8), "RGB").save(OUT)
print("wrote", OUT)
