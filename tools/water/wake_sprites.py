"""Pre-baked water assets: the wake behind a boat and the water thrown up by it, drawn as cheap textured quads
(render: GameRenderer.drawWakeDecals) instead of simulated.

kelvin.png  (256 x 512, u across the wake -1..1 -> 0..1, v from the stern 0 to the end of the wake 1)
            r: white water (the churned wash behind the stern, the lacy crests of the two arms)
            g: the wave crests of the Kelvin pattern (19.5 deg arms and the transverse waves between them): shading
            b: the slick (smoothed, darker water left behind)
spray.png   (1024 x 512, 4 x 2 frames of 256 x 256): a water column thrown up behind the stern / at the bow, white with
            alpha; frames 0-3 the rooster tail (low -> tall), 4-7 the bow spray sheet (small -> big)
Run: python3 wake_sprites.py [out_dir]"""
import sys, os, math
import numpy as np
from PIL import Image

OUT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), '../../app/src/main/assets/water')
rng = np.random.default_rng(1977)

def fbm(h, w, oct=5, seed=0):
    r = np.random.default_rng(seed); out = np.zeros((h, w)); a = 1.0; tot = 0
    for o in range(oct):
        s = 2 ** (o + 2)
        g = r.random((s + 1, s + 1))
        ys = np.linspace(0, s, h, endpoint=False); xs = np.linspace(0, s, w, endpoint=False)
        y0 = ys.astype(int); x0 = xs.astype(int); fy = (ys - y0)[:, None]; fx = (xs - x0)[None, :]
        fy = fy * fy * (3 - 2 * fy); fx = fx * fx * (3 - 2 * fx)
        a00 = g[y0][:, x0]; a01 = g[y0][:, x0 + 1]; a10 = g[y0 + 1][:, x0]; a11 = g[y0 + 1][:, x0 + 1]
        out += a * ((a00 * (1 - fx) + a01 * fx) * (1 - fy) + (a10 * (1 - fx) + a11 * fx) * fy); tot += a; a *= 0.5
    return out / tot

# ---------------------------------------------------------------- the Kelvin wake
H, W = 512, 256
v = (np.arange(H) + 0.5)[:, None] / H              # 0 stern .. 1 far end
u = ((np.arange(W) + 0.5)[None, :] / W) * 2 - 1    # -1 .. 1 across (the quad is as wide as the wedge at its end)
L = 1.0; arm = np.tan(math.radians(19.47))
# the quad's width at the end is 2 * len * tan(19.5) + beam: in quad units the arms sit at |u| = v * k + b0
b0 = 0.06; k = 1 - b0
au = np.abs(u)
armPos = b0 + v * k
d_arm = (au - armPos) / (0.018 + 0.05 * v)
n1 = fbm(H, W, 5, 1); n2 = fbm(H, W, 6, 2)
crestArm = np.exp(-d_arm ** 2) * (au < armPos + 0.1)
# divergent waves just inside the arms, slanted; transverse waves across the wedge
inside = np.clip((armPos - au) / armPos, 0, 1)
div = 0.5 + 0.5 * np.cos((au - armPos) * 90 + v * 30)
trans = 0.5 + 0.5 * np.cos(v * 2 * math.pi * 9 + au * au * 6)
g = np.clip(crestArm * 0.9 + div * np.exp(-((armPos - au) / 0.12) ** 2) * 0.5 * (au < armPos) + trans * inside * 0.35 * (1 - v), 0, 1)
g *= (1 - v) ** 0.6
# white water: the churned wash just behind the stern (narrow, torn into streaks) and lace on the arm crests
wash_w = 0.05 + 0.1 * v
wash = np.exp(-(u / wash_w) ** 2) * np.exp(-v * 2.2)
streak = fbm(H, W // 8, 4, 3); streak = np.repeat(streak, 8, axis=1)
wash *= np.clip(streak * 1.6 - 0.2 + (1 - v) * 0.5, 0, 1)
lace = crestArm * np.clip(n2 * 1.8 - 0.55, 0, 1) * (1 - v) ** 1.2
r = np.clip(wash * 2.6 + lace * 1.6, 0, 1) * np.clip(n1 * 1.3, 0.3, 1)
r *= np.clip(np.minimum(v * 30, 1), 0, 1)
# slick: smooth darker band along the track, lingering
b = np.exp(-(u / (0.12 + 0.2 * v)) ** 2) * (1 - v) ** 0.8 * 0.8
# soft edges
edge = np.clip((1 - au) * 8, 0, 1) * np.clip((1 - v) * 6, 0, 1)
img = np.stack([r * edge, g * edge, b * edge, edge], -1)
Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8), 'RGBA').save(os.path.join(OUT, 'kelvin.png'))

# ---------------------------------------------------------------- spray frames
FW = 256
sheet = np.zeros((512, 1024, 4))
def column(kind, size, seed):
    r_ = np.random.default_rng(seed)
    a = np.zeros((FW, FW))
    yy, xx = np.mgrid[0:FW, 0:FW]
    n = 260
    for i in range(n):
        t = r_.random()
        if kind == 0:   # rooster tail: a plume rising from the bottom centre, curving back (to the right), droplets at the top
            px = 0.5 + (t ** 1.6) * 0.35 * size + r_.normal(0, 0.04 + 0.05 * t)
            py = 1.0 - (math.sin(t * math.pi * 0.85)) * 0.88 * size - 0.04
            rad = (0.05 - 0.03 * t) * (0.6 + 0.6 * size) * (0.6 + r_.random())
        else:           # bow spray: a sheet fanning out sideways and up from the bottom left
            px = 0.15 + t * 0.7 * (0.5 + 0.5 * size) + r_.normal(0, 0.02)
            py = 1.0 - math.sin(t * math.pi) * 0.5 * size - 0.05 + r_.normal(0, 0.02 + 0.03 * t)
            rad = (0.035 - 0.02 * t) * (0.6 + 0.6 * size) * (0.6 + r_.random())
        cx, cy, rr = px * FW, py * FW, max(rad * FW, 1.2)
        blob = np.exp(-(((xx - cx) ** 2 + (yy - cy) ** 2) / (rr * rr)))
        a = np.maximum(a, blob * (0.55 + 0.45 * r_.random()) * (1 - 0.5 * t))
    noise = fbm(FW, FW, 5, seed + 9)
    a *= np.clip(noise * 1.6 - 0.1, 0, 1)
    a = np.clip(a * 1.3, 0, 1)
    lum = 0.85 + 0.15 * noise
    return np.stack([lum, lum, lum, a], -1)
for i in range(4):
    sheet[0:256, i * 256:(i + 1) * 256] = column(0, 0.4 + 0.2 * i, 10 + i)
    sheet[256:512, i * 256:(i + 1) * 256] = column(1, 0.4 + 0.2 * i, 20 + i)
Image.fromarray((np.clip(sheet, 0, 1) * 255).astype(np.uint8), 'RGBA').save(os.path.join(OUT, 'spray.png'))
print('kelvin.png, spray.png written')
