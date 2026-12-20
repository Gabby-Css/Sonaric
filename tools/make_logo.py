#!/usr/bin/env python3
"""Generates the Sonaric logo: Android adaptive-icon vectors + docs/logo.svg. Run from repo root."""
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app/src/main/res")
DOCS = os.path.join(ROOT, "docs")

CYAN, VIOLET, CORAL = "3DE0FF", "8B6BFF", "FF4D6D"
BAR_W, GAP = 6.0, 4.2
HEIGHTS = [20, 34, 50, 64, 44, 28, 16]
CENTER = 54.0


def bars(scale=1.0, ox=0.0, oy=0.0):
    total = len(HEIGHTS) * BAR_W + (len(HEIGHTS) - 1) * GAP
    x0 = CENTER - total / 2
    parts = []
    for i, h in enumerate(HEIGHTS):
        x = x0 + i * (BAR_W + GAP)
        y = CENTER - h / 2
        r = BAR_W / 2

        def f(v):
            return ("%.2f" % v).rstrip("0").rstrip(".")

        X, Y, W, H, R = [(v * scale) for v in (x, y, BAR_W, h, r)]
        X += ox
        Y += oy
        parts.append(
            f"M{f(X + R)},{f(Y)}A{f(R)},{f(R)} 0 0 1 {f(X + W)},{f(Y + R)}V{f(Y + H - R)}"
            f"A{f(R)},{f(R)} 0 0 1 {f(X + R)},{f(Y + H)}A{f(R)},{f(R)} 0 0 1 {f(X)},{f(Y + H - R)}"
            f"V{f(Y + R)}A{f(R)},{f(R)} 0 0 1 {f(X + R)},{f(Y)}Z"
        )
    return "".join(parts)


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        fh.write(text)


VEC_HEAD = ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    xmlns:aapt="http://schemas.android.com/aapt"\n'
            '    android:width="108dp"\n    android:height="108dp"\n'
            '    android:viewportWidth="108"\n    android:viewportHeight="108">\n')

# --- foreground: gradient waveform
fg = VEC_HEAD + f'''    <path android:pathData="{bars()}">
        <aapt:attr name="android:fillColor">
            <gradient
                android:type="linear"
                android:startX="54"
                android:startY="20"
                android:endX="54"
                android:endY="88">
                <item android:offset="0" android:color="#FF{CYAN}" />
                <item android:offset="0.5" android:color="#FF{VIOLET}" />
                <item android:offset="1" android:color="#FF{CORAL}" />
            </gradient>
        </aapt:attr>
    </path>
</vector>
'''
write(os.path.join(RES, "drawable/ic_launcher_foreground.xml"), fg)

# --- monochrome (themed icons, Android 13+)
mono = VEC_HEAD + f'''    <path
        android:fillColor="#FF000000"
        android:pathData="{bars()}" />
</vector>
'''
write(os.path.join(RES, "drawable/ic_launcher_monochrome.xml"), mono)

# --- background: ink gradient + soft violet glow
bg = VEC_HEAD + '''    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:type="linear"
                android:startX="0"
                android:startY="0"
                android:endX="108"
                android:endY="108">
                <item android:offset="0" android:color="#FF1C1650" />
                <item android:offset="1" android:color="#FF090A14" />
            </gradient>
        </aapt:attr>
    </path>
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:type="radial"
                android:centerX="54"
                android:centerY="54"
                android:gradientRadius="46">
                <item android:offset="0" android:color="#478B6BFF" />
                <item android:offset="1" android:color="#008B6BFF" />
            </gradient>
        </aapt:attr>
    </path>
</vector>
'''
write(os.path.join(RES, "drawable/ic_launcher_background.xml"), bg)

adaptive = '''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
</adaptive-icon>
'''
write(os.path.join(RES, "mipmap-anydpi-v26/ic_launcher.xml"), adaptive)
write(os.path.join(RES, "mipmap-anydpi-v26/ic_launcher_round.xml"), adaptive)

# --- docs/logo.svg (512 squircle)
S = 512 / 108.0
svg = f'''<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="0 0 512 512">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="#1C1650"/><stop offset="1" stop-color="#090A14"/>
    </linearGradient>
    <radialGradient id="glow" cx="256" cy="256" r="218" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#8B6BFF" stop-opacity="0.28"/><stop offset="1" stop-color="#8B6BFF" stop-opacity="0"/>
    </radialGradient>
    <linearGradient id="wave" x1="0" y1="{20*S:.1f}" x2="0" y2="{88*S:.1f}" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#{CYAN}"/><stop offset="0.5" stop-color="#{VIOLET}"/><stop offset="1" stop-color="#{CORAL}"/>
    </linearGradient>
  </defs>
  <rect width="512" height="512" rx="118" fill="url(#bg)"/>
  <rect width="512" height="512" rx="118" fill="url(#glow)"/>
  <path d="{bars(scale=S)}" fill="url(#wave)"/>
</svg>
'''
write(os.path.join(DOCS, "logo.svg"), svg)
print("logo written")
