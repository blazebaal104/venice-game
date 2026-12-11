"""Pre-baked water assets: the wake behind a boat and the water thrown up by it, drawn as cheap textured meshes
(render/WakeDecals, Shaders.DECAL_*) instead of simulated. Run: python3 wake_sprites.py [out_dir]

kelvin.png  512 x 1024 (u across the wake -1..1 -> 0..1, v from the stern 0 to the end of the strip 1)
  r  white water of a fast boat: the churned wash behind the stern, torn into streaks downstream, and the
     broken crests of the bow waves near the boat
  g  the Kelvin wave field (any speed): divergent waves inside the 19.47 deg cusp lines and the transverse waves
     between them, from the stationary-phase crest lines x = n L cos(p)(1 + sin^2 p), y = n L cos^2(p) sin(p)
  b  the slick: the smoothed, darker water a wake leaves along its track
  a  how far a slow boat's wake reaches (its short, calm V): the shader keeps a slow wake inside it
spray.png   2048 x 512: 8 animation frames (a loop) of 256 x 256, row 0 the rooster tail (the column of water a
            planing boat's propeller throws up and back), row 1 the bow spray sheet. White water with alpha,
            droplets on ballistic paths with motion streaks and the mist they leave."""
import sys, os, math
import numpy as np
from PIL import Image
from scipy.ndimage import gaussian_filter, map_coordinates

OUT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), '../../app/src/main/assets/water')

def noise(h, w, scale, seed, octaves=5):
    r = np.random.default_rng(seed); out = np.zeros((h, w)); amp = 1.0; tot = 0.0
    for o in range(octaves):
        g = r.standard_normal((max(2, int(h / scale * 2 ** o)) + 1, max(2, int(w / scale * 2 ** o)) + 1))
        yy = np.linspace(0, g.shape[0] - 1, h); xx = np.linspace(0, g.shape[1] - 1, w)
        Y, X = np.meshgrid(yy, xx, indexing='ij')
        out += amp * map_coordinates(g, [Y, X], order=3, mode='wrap'); tot += amp; amp *= 0.5
    out /= tot
    return (out - out.min()) / (out.max() - out.min())

# ---------------------------------------------------------------- the wake
H, W = 1024, 512
v = (np.arange(H) + 0.5)[:, None] / H              # along: 0 stern .. 1 end
u = ((np.arange(W) + 0.5)[None, :] / W) * 2 - 1    # across: -1 .. 1
TAN = math.tan(math.radians(19.47))
# the strip is as wide as the cusp lines at each distance (WakeDecals): |u| = 1 at the cusps, plus the beam at the
# stern (b0 of the width at v = 0). In metres-like units: along = v, across = u * (b0 + (1 - b0) v) * TAN
b0 = 0.06
X = np.broadcast_to(v, (H, W)); Yw = u * (b0 + (1 - b0) * v) * TAN
# crest lines: n = 1..N wavelengths along the strip
N = 10; Lw = 1.0 / N
crest = np.zeros((H, W))
psi = np.linspace(-math.pi / 2 * 0.999, math.pi / 2 * 0.999, 4000)
for n in range(1, N + 2):
    cx = n * Lw * np.cos(psi) * (1 + np.sin(psi) ** 2)            # the n-th transverse crest at n * Lw
    cy = n * Lw * np.cos(psi) ** 2 * np.sin(psi)
    # splat the crest line into the image (nearest pixel, thick by distance below)
    iv = (cx * H).astype(int); iu = ((cy / ((b0 + (1 - b0) * np.clip(cx, 0, 1)) * TAN) + 1) / 2 * W).astype(int)
    ok = (iv >= 0) & (iv < H) & (iu >= 0) & (iu < W)
    img = np.zeros((H, W)); np.add.at(img, (iv[ok], iu[ok]), 1.0)
    crest += img
crest = gaussian_filter(np.clip(crest, 0, 1), sigma=(9.0, 6.0)) + gaussian_filter(np.clip(crest, 0, 1), sigma=(3.0, 2.0)) * 0.5
crest /= crest.max() + 1e-9
# the cusps are the brightest (the divergent and transverse waves meet there), the wave field dies off downstream
cusp = np.exp(-((np.abs(u) - 0.97) / 0.05) ** 2)
g = np.clip(crest * 1.3 + cusp * crest * 0.8, 0, 1) * (1 - v) ** 0.7
# white water: the wash behind the stern (narrow, churned, streaks pulled downstream), broken bow-wave crests
streak = noise(H, W, 48, 3) ** 1.5
streak = gaussian_filter(streak, sigma=(18, 1.2))                 # stretched along the track
streak = (streak - streak.min()) / (streak.max() - streak.min())
fine = noise(H, W, 10, 4)
wash_w = 0.07 + 0.16 * v ** 0.7
wash = np.exp(-(u / wash_w) ** 2) * np.exp(-v * 2.4)
wash *= np.clip(streak * 1.8 - 0.35 + (1 - v) * 0.7, 0, 1) * (0.55 + 0.45 * fine)
bow = np.exp(-((np.abs(u) - 0.96) / 0.03) ** 2) * np.exp(-v * 7) * np.clip(fine * 2 - 0.6, 0, 1)
r = np.clip(wash * 2.2 + bow * 1.4, 0, 1)
r *= np.clip(v * 60, 0, 1)
# slick
b = np.exp(-(u / (0.14 + 0.22 * v)) ** 2) * (1 - v) ** 0.9 * 0.85 * (0.85 + 0.15 * streak)
# slow wake reach: the first quarter of the strip, fading
a = 0.03 + 0.97 * np.clip(1 - v / 0.3, 0, 1) ** 1.5    # never 0: some decoders drop the colour under a zero alpha
edge = np.clip((1 - np.abs(u)) * 14, 0, 1) * np.clip((1 - v) * 10, 0, 1)
img = np.stack([r * edge, g * edge, b * edge, np.maximum(a * edge, 0.03)], -1)
Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8), 'RGBA').save(os.path.join(OUT, 'kelvin.png'))

# ---------------------------------------------------------------- spray: droplets on ballistic paths, looping
FW = 256; NF = 8
def spray_frames(kind, seed):
    rng = np.random.default_rng(seed)
    n = 2600 if kind == 0 else 1800
    life = rng.uniform(0.55, 1.0, n)
    phase = rng.random(n)
    if kind == 0:
        # rooster tail: from the propeller (bottom, a little left of centre) up and back (to the right), a fan
        ang = np.radians(rng.normal(62, 9, n)); spd = rng.normal(1.0, 0.13, n)
        vx = np.cos(ang) * spd * 0.55; vy = np.sin(ang) * spd * 1.9
        x0, y0 = 0.32, 0.0; gR = 3.2
    else:
        # bow spray: a thin sheet thrown out sideways and up from the bow (bottom left), falling back
        ang = np.radians(rng.normal(38, 10, n)); spd = rng.normal(1.0, 0.15, n)
        vx = np.cos(ang) * spd * 1.15; vy = np.sin(ang) * spd * 1.0
        x0, y0 = 0.05, 0.0; gR = 2.6
    size = rng.gamma(2.0, 0.6, n)
    frames = []
    for f in range(NF):
        dens = np.zeros((FW, FW)); streaks = np.zeros((FW, FW))
        t = ((phase + f / NF) % 1.0) * life
        for k in range(4):                                         # motion streaks: a few sub-steps per droplet
            tt = t - k * 0.012
            px = x0 + vx * tt; py = y0 + vy * tt - 0.5 * gR * tt * tt
            ix = (px * FW).astype(int); iy = (FW - 1 - py * FW * 0.98).astype(int)
            ok = (ix >= 0) & (ix < FW) & (iy >= 0) & (iy < FW) & (tt > 0) & (py >= -0.01)
            w = (1 - t / life)[ok] ** 0.6 * size[ok]
            np.add.at(streaks if k else dens, (iy[ok], ix[ok]), w * (0.35 if k else 1.0))
        drops = gaussian_filter(dens, 0.9) * 2.2 + gaussian_filter(streaks, 0.7) * 1.4
        mist = gaussian_filter(dens + streaks, 7) * 9 + gaussian_filter(dens, 18) * 14
        # thick water near the source (the solid part of the column)
        yy, xx = np.mgrid[0:FW, 0:FW]
        core = np.exp(-(((xx / FW - x0 - 0.04) / 0.07) ** 2 + ((FW - yy) / FW / 0.22) ** 2)) * (0.9 if kind == 0 else 0.5)
        alpha = 1 - np.exp(-(drops * 1.6 + mist * 0.55 + core))
        lum = np.clip(0.86 + 0.14 * np.tanh(drops) - 0.08 * np.tanh(mist * 0.3) * (1 - np.tanh(drops)), 0, 1)
        frames.append(np.stack([lum, lum, np.clip(lum * 1.02, 0, 1), np.clip(alpha, 0, 1)], -1))
    return frames
sheet = np.zeros((512, FW * NF, 4))
for row, kind in ((0, 0), (1, 1)):
    for f, fr in enumerate(spray_frames(kind, 10 + kind)):
        sheet[row * 256:(row + 1) * 256, f * FW:(f + 1) * FW] = fr
Image.fromarray((np.clip(sheet, 0, 1) * 255).astype(np.uint8), 'RGBA').save(os.path.join(OUT, 'spray.png'))
print('kelvin.png, spray.png written')
