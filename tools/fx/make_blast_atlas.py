#!/usr/bin/env python3
"""Bake the explosion particle atlas (app/src/main/assets/fx/blast_atlas.png).

Procedural, no external assets: 4x4 cells of 256 px.
  rows 0-1: smoke puffs (8 variants)   row 2: fire puffs (4)   row 3: flame licks (4)
Channels: R = density, G = erosion detail, B = baked top-light shading, A = shape alpha.
The blast shader colours from density/heat and erodes alpha with age, so one puff
rolls from white-hot core to soot to thin smoke. Deterministic (fixed seeds).
"""
import numpy as np
from PIL import Image
import os

CELL, N = 128, 4

def value_noise(rng, size, cells):
    g = rng.random((cells + 1, cells + 1)).astype(np.float32)
    g[-1, :] = g[0, :]; g[:, -1] = g[:, 0]
    xs = np.linspace(0, cells, size, endpoint=False)
    i = np.floor(xs).astype(int); f = xs - i; f = f * f * (3 - 2 * f)
    top = g[np.ix_(i, i)] * (1 - f)[None, :] + g[np.ix_(i, i + 1)] * f[None, :]
    bot = g[np.ix_(i + 1, i)] * (1 - f)[None, :] + g[np.ix_(i + 1, i + 1)] * f[None, :]
    return top * (1 - f)[:, None] + bot * f[:, None]

def fbm(rng, size, base=3, octaves=5):
    out = np.zeros((size, size), np.float32); amp, tot = 0.5, 0.0
    for o in range(octaves):
        out += amp * value_noise(rng, size, base * (2 ** o)); tot += amp; amp *= 0.55
    return out / tot

def smooth(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t)

def puff(seed, kind):
    rng = np.random.default_rng(seed)
    yy, xx = np.mgrid[0:CELL, 0:CELL].astype(np.float32)
    x = (xx / CELL) * 2 - 1; y = (yy / CELL) * 2 - 1
    if kind == 2:  # flame lick: teardrop, wide base low, tip up (v grows downward in image)
        y = y * 0.78 + 0.28
        x = x / np.clip(1.15 - (0.5 - y * 0.5) * 0.75, 0.35, 1.2)
    # domain warp so the silhouette billows instead of reading as a disc
    wx = fbm(rng, CELL, 2, 4) - 0.5; wy = fbm(rng, CELL, 2, 4) - 0.5
    warp = 0.8 if kind == 0 else 0.62
    px, py = x + wx * warp, y + wy * warp
    r = np.sqrt(px * px + py * py)
    # lobes: a cluster of overlapping billows, denser in the middle
    lobes = np.zeros_like(r)
    for _ in range(14 if kind == 0 else 10):
        a, d = rng.random() * 6.283, rng.random() ** 1.6 * 0.55
        cx, cy, s = np.cos(a) * d, np.sin(a) * d, rng.uniform(0.28, 0.62)
        lobes = np.maximum(lobes, np.exp(-((px - cx) ** 2 + (py - cy) ** 2) / (s * s)))
    detail = fbm(rng, CELL, 4, 5)
    detail2 = fbm(rng, CELL, 9, 4)
    body = lobes * (0.35 + 1.05 * detail) * (0.7 + 0.6 * detail2)
    fall = smooth(1.05, 0.25, r)
    density = np.clip(body * fall * 1.5, 0, 1)
    if kind == 1:  # fire: hotter, tighter core
        density = np.clip(density * 1.25, 0, 1)
    alpha = smooth(0.16, 0.62, density * (0.55 + 0.8 * detail)) * smooth(1.12, 0.7, r)
    # baked lighting: top lit, underside in shadow, detail breaks it up
    light = np.clip(0.62 - y * 0.42 + (detail - 0.5) * 0.55 + (detail2 - 0.5) * 0.25, 0, 1)
    erosion = np.clip(detail * 0.65 + detail2 * 0.35, 0, 1)
    img = np.dstack([density, erosion, light, alpha])
    return (np.clip(img, 0, 1) * 255).astype(np.uint8)

def main():
    atlas = np.zeros((CELL * N, CELL * N, 4), np.uint8)
    kinds = [0] * 8 + [1] * 4 + [2] * 4
    for i, kind in enumerate(kinds):
        cell = puff(1000 + i * 37, kind)
        atlas[(i // N) * CELL:(i // N + 1) * CELL, (i % N) * CELL:(i % N + 1) * CELL] = cell
    root = os.path.join(os.path.dirname(__file__), "..", "..")
    out = os.path.normpath(os.path.join(root, "app/src/main/assets/fx/blast_atlas.png"))
    os.makedirs(os.path.dirname(out), exist_ok=True)
    Image.fromarray(atlas, "RGBA").save(out, optimize=True)
    print(out, os.path.getsize(out), "bytes")

if __name__ == "__main__":
    main()
