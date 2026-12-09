#!/usr/bin/env python3
# Shelldon SSH
# Copyright 2026 the Shelldon SSH contributors
# SPDX-License-Identifier: Apache-2.0
"""Regenerate the icon of the internal build from the release icon.

The internal build (application id ...shelldon.internal) shows the same turtle with the greens shifted
to orange-red, so the two apps on the phone are told apart at a glance. Only hues in the green band
move; the tan belly, the cream # and the dark eyes keep their colour. Everything under
app/src/internal/res/ that is a picture is generated here, so when the release icon changes, run

    python3 branding/make_internal_icon.py

from the repository root and commit the result. Needs Pillow and NumPy (a developer tool only, nothing
the app depends on).
"""
import os
import re
import sys

import numpy as np
from PIL import Image

SRC = "app/src/main/res"
DST = "app/src/internal/res"

# Hue in degrees, input -> output. Identity up to 55 (tan and cream); greens go to orange-red.
XP = [0, 55, 75, 100, 150, 175, 200, 360]
FP = [0, 55, 17, 12, 5, 5, 200, 360]

BACKGROUND_XML = """<?xml version="1.0" encoding="utf-8"?>
<!--
  ~ Shelldon SSH
  ~ Copyright 2026 the Shelldon SSH contributors
  ~ SPDX-License-Identifier: Apache-2.0
  -->
<!-- The internal build's icon: the same turtle with the greens shifted to orange-red, so the two apps
     on the phone are told apart at a glance. This is the release background (#0C1916) shifted the same way. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
  <path
      android:pathData="M0,0H108V108H0Z"
      android:fillColor="{color}"/>
</vector>
"""


def rgb_to_hsv(rgb):
    r, g, b = rgb[..., 0], rgb[..., 1], rgb[..., 2]
    mx = rgb.max(-1)
    d = mx - rgb.min(-1)
    h = np.zeros_like(mx)
    nz = d > 1e-9
    rc = nz & (mx == r)
    gc = nz & (mx == g) & ~rc
    bc = nz & ~rc & ~gc
    h[rc] = ((g - b)[rc] / d[rc]) % 6
    h[gc] = ((b - r)[gc] / d[gc]) + 2
    h[bc] = ((r - g)[bc] / d[bc]) + 4
    s = np.where(mx > 1e-9, d / np.maximum(mx, 1e-9), 0.0)
    return h * 60.0, s, mx


def hsv_to_rgb(h, s, v):
    h = (h % 360.0) / 60.0
    c = v * s
    x = c * (1 - np.abs(h % 2 - 1))
    m = v - c
    z = np.zeros_like(h)
    sector = np.floor(h).astype(int) % 6
    r = np.choose(sector, [c, x, z, z, x, c])
    g = np.choose(sector, [x, c, c, x, z, z])
    b = np.choose(sector, [z, z, x, c, c, x])
    return np.stack([r + m, g + m, b + m], -1)


def recolor_rgb(rgb):
    h, s, v = rgb_to_hsv(rgb)
    mapped = np.interp(h, XP, FP)
    # Fade the shift in with saturation, so grey-ish pixels stay as they are.
    w = np.clip((s - 0.12) / 0.20, 0.0, 1.0)
    # Orange-red reads duller than lime at the same saturation, so lift it a little where it moved.
    moved = np.clip(np.abs(mapped - h) / 40.0, 0.0, 1.0) * w
    s2 = s + (1.0 - s) * 0.22 * moved
    return hsv_to_rgb(h + w * (mapped - h), s2, v)


def recolor(img):
    a = np.asarray(img.convert("RGBA")).astype(np.float64) / 255.0
    out = a.copy()
    out[..., :3] = np.clip(recolor_rgb(a[..., :3]), 0, 1)
    return Image.fromarray((out * 255.0 + 0.5).astype(np.uint8), "RGBA")


def recolor_hex(color):
    rgb = np.array([[[int(color[i : i + 2], 16) / 255.0 for i in (1, 3, 5)]]])
    out = recolor_rgb(rgb)[0, 0]
    return "#" + "".join("%02X" % int(round(c * 255)) for c in out)


def main():
    if not os.path.isdir(SRC):
        sys.exit("Run this from the repository root.")
    files = ["drawable-nodpi/ic_launcher_foreground.png"]
    for density in ["mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"]:
        for name in ["icon.png", "icon_round.png"]:
            files.append(f"mipmap-{density}/{name}")
    for f in files:
        out = os.path.join(DST, f)
        os.makedirs(os.path.dirname(out), exist_ok=True)
        recolor(Image.open(os.path.join(SRC, f))).save(out, optimize=True)
        print("wrote", out)

    background = open(os.path.join(SRC, "drawable/ic_launcher_background.xml")).read()
    match = re.search(r'android:fillColor="(#[0-9A-Fa-f]{6})"', background)
    if not match:
        sys.exit("Could not find the background colour in ic_launcher_background.xml")
    out = os.path.join(DST, "drawable/ic_launcher_background.xml")
    os.makedirs(os.path.dirname(out), exist_ok=True)
    with open(out, "w") as fh:
        fh.write(BACKGROUND_XML.format(color=recolor_hex(match.group(1))))
    print("wrote", out)


if __name__ == "__main__":
    main()
