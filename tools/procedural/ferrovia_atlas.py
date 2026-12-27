"""The texture sheet of Santa Lucia station (assets/landmarks/ferrovia_atlas.jpg and .etc, 4096 x 2048), painted here from the
game's own CC0 layers (assets/tex) after the maintainer's video. No photograph is copied into it, no brand, no lettering.
Upper left: the whole front and the square from above, rendered from the detailed model (ferrovia.py --bake): what the far
models wear, so that they look like the near one. The rest: the close-up materials, about 190 pixels a metre.
REG: name -> x, y, w, h in pixels. uv(name, a, b): a from the left, b from the bottom, both 0..1."""
import os, math, sys
import numpy as np, cv2
HERE = os.path.dirname(os.path.abspath(__file__)); TEX = os.path.join(HERE, '../../app/src/main/assets/tex/')
W, H = 4096, 2048
REG = {'front': (0, 0, 4096, 560), 'square': (0, 560, 1344, 600), 'hall0': (0, 1164, 1344, 440), 'hall1': (0, 1608, 1344, 440)}
SLABS = 24
for i in range(SLABS): REG['slab%d' % i] = (1344 + 640 * (i % 4), 560 + 176 * (i // 4), 640, 176)
x = 1348
for n, w, h in (('pillar0', 128, 424), ('pillar1', 128, 424), ('fascia', 620, 136), ('board', 400, 170), ('clock', 200, 200), ('door', 140, 280), ('machine', 120, 260),
                ('booth', 140, 330), ('setts', 420, 420), ('kiosk', 200, 260)):
    REG[n] = (x, 1620, w, h); x += w + 6
REG['step'] = (1610, 1764, 612, 100); REG['quay'] = (1610, 1870, 612, 170); REG['blue'] = (2230, 1800, 120, 120); REG['soffit'] = (2230, 1926, 190, 116)
G, WX0, WX1, FZ1 = 1.1, -21.2, 101.0, 17.8                 # what 'front' covers: x WX0..WX1, z G..FZ1
QX0, QX1, QY0, QY1 = 8.4, 92.4, -47.2, -9.7                # what 'square' covers

GUT = 14
def uv(name, a, b, pad=1.5):
    x, y, w, h = REG[name]
    if name == 'setts': pad = GUT          # it repeats: what lies beyond its edge is its other side
    return ((x + pad + a * (w - 2 * pad)) / W, (y + pad + (1 - b) * (h - 2 * pad)) / H)

def srgb(c): c = np.clip(np.asarray(c, np.float32), 0, 1); return np.where(c < 0.0031308, c * 12.92, 1.055 * c ** (1 / 2.4) - 0.055)

class Paint:
    def __init__(s):
        s.r = np.random.default_rng(1952); s.im = np.full((H, W, 3), 0.42, np.float32); s.free = np.ones((H + 8, W + 8), bool)
        for x, y, w, h in REG.values(): s.free[y:y + h, x:x + w] = False
        s.free[H:] = False; s.free[:, W:] = False
    def tex(s, k, w, h, scale=1.0):
        """a piece of layer k as a pattern about 1"""
        a = cv2.imread(TEX + 'c_%02d.png' % k, cv2.IMREAD_UNCHANGED)[:, :, :3][:, :, ::-1].astype(np.float32); a = a / a.mean((0, 1))
        q = int(512 * scale); a = cv2.resize(a, (q, q), interpolation=cv2.INTER_AREA if scale < 1 else cv2.INTER_CUBIC)
        a = np.tile(a, (h // q + 2, w // q + 2, 1)); i, j = s.r.integers(0, q, 2); return a[j:j + h, i:i + w]
    def noise(s, w, h, cx, cy, oct=4):
        """soft noise about 0, features of cx x cy pixels"""
        o = np.zeros((h, w), np.float32); a = 1.0
        for _ in range(oct):
            g = s.r.normal(size=(max(2, int(h / cy) + 2), max(2, int(w / cx) + 2))).astype(np.float32)
            o += a * cv2.resize(g, (w, h), interpolation=cv2.INTER_CUBIC); a *= 0.5; cx = max(1.5, cx / 2); cy = max(1.5, cy / 2)
        return o / 1.4
    def put(s, name, a):
        x, y, w, h = REG[name]; a = np.asarray(a, np.float32)
        if a.shape[:2] != (h, w): a = cv2.resize(a, (w, h), interpolation=cv2.INTER_AREA)
        a = np.clip(a, 0, 1); s.im[y:y + h, x:x + w] = a; e = 3           # and a little beyond its edges, for the small mip levels
        for d in range(1, e + 1):
            for (jj, ii), src in (((slice(y, y + h), x + w - 1 + d), a[:, -1]), ((slice(y, y + h), x - d), a[:, 0]), ((y + h - 1 + d, slice(x, x + w)), a[-1]), ((y - d, slice(x, x + w)), a[0])):
                t = s.free[jj, ii]; ok = t.all() if t.ndim else t
                if ok: s.im[jj, ii] = src

    def slab(s, i, base, streak):
        _, _, w, h = REG['slab0']; c = srgb(base)[None, None] * np.ones((h, w, 1), np.float32)
        t = s.tex(16, w, h, 0.9).mean(2, keepdims=True); c *= 1 + (t - 1) * 1.1
        c *= 1 + 0.030 * s.noise(w, h, 220, 90)[..., None] + 0.018 * s.noise(w, h, 26, 9)[..., None]           # bedding of the stone
        c *= 1 + s.noise(w, h, 160, 70)[..., None] * np.array([0.004, 0.0, -0.008], np.float32)
        for _ in range(s.r.integers(0, 3)):                                                                  # a vein
            x = s.r.uniform(0, w); y = s.r.uniform(0, h); pts = [(x, y)]
            for _ in range(14): x += s.r.uniform(8, 34); y += s.r.normal(0, 7); pts.append((x, y))
            m = np.zeros((h, w), np.float32); cv2.polylines(m, [np.int32(pts)], False, 1.0, 1, cv2.LINE_AA); m = cv2.GaussianBlur(m, (0, 0), 0.9); c *= 1 - 0.13 * m[..., None]
        pits = (s.r.random((h, w)) > 0.9995).astype(np.float32); c *= 1 - 0.55 * np.clip(cv2.GaussianBlur(pits, (0, 0), 0.9) * 4, 0, 1)[..., None]
        if streak:                                                                                          # rain running down from the joint above
            k = np.clip(s.noise(w, 4, 14, 4)[1] * 0.8 + s.noise(w, 4, 90, 4)[2] * 0.7, 0, 1.6)[None] * np.linspace(1.0, 0.35, h)[:, None] ** 1.2
            c *= 1 - streak * k[..., None] * np.array([0.9, 0.97, 1.06], np.float32)
        # the joint on the left and below, the arris catching the light beside it
        e = np.ones((h, w), np.float32); e[:, :3] *= 0.62; e[-4:] *= 0.58; e[:, 3:5] *= 1.05; e[:2] *= 1.05; e[-6:-4] *= 0.93
        e *= 1 - 0.10 * np.exp(-np.arange(w) / 7.0)[None] - 0.10 * np.exp(-np.arange(h)[::-1] / 6.0)[:, None]
        return c * e[..., None]

    def all(s):
        st = np.array([0.335, 0.310, 0.277]); r = s.r
        for i in range(SLABS):
            k = (1.0, 0.97, 1.03, 0.93, 0.88, 1.0)[i % 6] * r.uniform(0.96, 1.03); warm = r.uniform(-0.006, 0.010)
            s.put('slab%d' % i, s.slab(i, st * k + np.array([warm, 0, -warm * 1.4]), 0 if i < 12 else (0.10 if i < 18 else 0.30)))
        for n in ('pillar0', 'pillar1'):                    # red porphyry: fine speckle, one joint half way
            w, h = 128 * 2, 424 * 2; c = srgb([0.165, 0.062, 0.046])[None, None] * np.ones((h, w, 1), np.float32)
            c *= 1 + 0.05 * s.noise(w, h, 90, 160)[..., None]; g = cv2.GaussianBlur(r.normal(size=(h, w)).astype(np.float32), (0, 0), 1.1); c *= 1 + 0.42 * g[..., None]
            c += 0.16 * np.clip(cv2.GaussianBlur((r.random((h, w)) > 0.996).astype(np.float32), (0, 0), 1.3) * 5, 0, 1)[..., None]
            y = h // 2 + r.integers(-30, 30); c[y:y + 4] *= 0.6; c[-40:] *= np.linspace(1, 0.72, 40)[:, None, None]; c[:, :3] *= 0.7; c[:, -3:] *= 0.8; s.put(n, c)
        w, h = 620, 136; c = np.zeros((h, w, 3), np.float32)                                                   # the canopy's front: five long courses
        for j in range(5):
            a, b = h * j // 5, h * (j + 1) // 5; k = (1.12, 1.0, 0.92, 1.04, 0.84)[j]; c[a:b] = srgb(np.array([0.285, 0.103, 0.062]) * k); c[a:a + 2] *= 1.10; c[b - 3:b] *= 0.62
        c *= 1 + 0.05 * s.noise(w, h, 240, 5)[..., None] + 0.04 * s.noise(w, h, 40, 30)[..., None]; c[:, :3] *= 0.6; c[:, 3:5] *= 1.07
        k = np.clip(s.noise(w, 4, 20, 4)[1], 0, 1.5)[None, :, None] * np.linspace(0.2, 1, h)[:, None, None]; c *= 1 - 0.11 * k; s.put('fascia', c)
        w, h = 612, 100; c = np.zeros((h, w, 3), np.float32); a = 66                                             # a step: the tread above, its dark riser below
        c[:a] = srgb([0.250, 0.243, 0.222]); c[a:] = srgb([0.092, 0.090, 0.083]); c *= 1 + (s.tex(16, w, h, 0.8).mean(2, keepdims=True) - 1) * 1.2; c *= 1 + 0.05 * s.noise(w, h, 90, 40)[..., None]
        c[a - 5:a] *= 1.13; c[a:a + 7] *= np.linspace(0.45, 1, 7)[:, None, None]; c[:4] *= 0.72
        for x in (0, 236, 430): c[:, x:x + 3] *= 0.6
        s.put('step', c)
        w, h = 612, 170; c = srgb([0.35, 0.295, 0.215])[None, None] * np.ones((h, w, 1), np.float32)                # the quay's long pale blocks
        c *= 1 + (s.tex(16, w, h, 0.7).mean(2, keepdims=True) - 1) * 1.3; c *= 1 + 0.06 * s.noise(w, h, 130, 60)[..., None]
        k = np.clip(s.noise(w, h, 30, 26) - 0.9, 0, 1); c *= 1 - 0.20 * k[..., None]
        for x in (0, 206, 430): c[:, x:x + 3] *= 0.5; c[:, x + 3:x + 5] *= 1.06
        c[-5:] *= 0.6; c[:3] *= 1.08; s.put('quay', c)
        q = 420; c = np.full((q, q, 3), 0, np.float32) + srgb([0.045, 0.034, 0.032]); n = 26                      # porphyry setts, 12 cm, in rows
        d = q / n
        for j in range(n):
            o = r.uniform(0, d)
            for i in range(-1, n + 1):
                x0, y0 = i * d + o, j * d; k = r.uniform(0.78, 1.18); t = r.uniform(-0.014, 0.014); col = srgb(np.array([0.150 + t, 0.092, 0.087 - t * 0.4]) * k)
                for sh in (-q, 0, q): cv2.rectangle(c, (int(x0 + sh + 1.6), int(y0 + 1.6)), (int(x0 + sh + d - 1.6), int(y0 + d - 1.6)), [float(v) for v in col], -1)
        c = cv2.GaussianBlur(c, (0, 0), 0.7); c *= 1 + 0.10 * cv2.GaussianBlur(r.normal(size=(q, q)).astype(np.float32), (0, 0), 1.0)[..., None]; g = GUT; i = cv2.resize(c, (q - 2 * g, q - 2 * g), interpolation=cv2.INTER_AREA); s.put('setts', np.pad(i, ((g, g), (g, g), (0, 0)), 'wrap'))
        q = 400; c = np.full((q, q, 3), 0.90, np.float32); f = cv2.FONT_HERSHEY_SIMPLEX                             # the clock: strokes, no figures
        for k in range(60):
            t = k * math.pi / 30; a = 168 if k % 5 else 146; p = [(int(200 + e * math.sin(t)), int(200 - e * math.cos(t))) for e in (a, 184)]; cv2.line(c, p[0], p[1], (0.05,) * 3, 3 if k % 5 else 11, cv2.LINE_AA)
        c *= 1 - 0.06 * np.clip((np.hypot(*np.mgrid[-200:200, -200:200]) - 150) / 50, 0, 1)[..., None]; s.put('clock', c)
        w, h = 400, 170; c = np.full((h, w, 3), 0.045, np.float32)                                                 # the departures: rows of amber bars, a blue panel
        for b in (8, 236):
            for j in range(11):
                x = b; y = 10 + j * 14
                for l in (26, 70, 22, 14):
                    if r.random() < 0.9: L = int(l * r.uniform(0.6, 1)); cv2.rectangle(c, (x, y), (x + L, y + 6), (0.95, 0.56 + r.uniform(-.05, .05), 0.10), -1)
                    x += l + 8
        cv2.rectangle(c, (172, 8), (228, 160), (0.16, 0.30, 0.74), -1); cv2.circle(c, (200, 50), 18, (0.9, 0.93, 0.97), -1, cv2.LINE_AA); cv2.rectangle(c, (182, 90), (218, 96), (0.9,) * 3, -1); cv2.rectangle(c, (182, 108), (210, 114), (0.9,) * 3, -1)
        c[:, ::3] *= 0.8; c[::3] *= 0.8; s.put('board', c)
        w, h = 140, 280; c = np.full((h, w, 3), srgb(0.045), np.float32); c[14:-10, 12:-12] = srgb([0.028, 0.034, 0.040]); c[20:150, 18:-18] = srgb([0.05, 0.065, 0.075])    # the service door
        cv2.rectangle(c, (w - 30, 150), (w - 22, 176), (0.62, 0.63, 0.64), -1); c[-34:-10, 12:-12] = srgb(0.16); c *= 1 + 0.05 * s.noise(w, h, 40, 60)[..., None]; s.put('door', c)
        w, h = 120, 260; c = np.full((h, w, 3), 0, np.float32) + srgb([0.42, 0.02, 0.018]); c[14:110, 14:-14] = 0.06; c[22:102, 20:-20] = (0.30, 0.52, 0.70)                       # a ticket machine
        for j in range(4): cv2.rectangle(c, (26, 30 + j * 18), (94, 41 + j * 18), (0.86, 0.9, 0.93), -1)
        cv2.rectangle(c, (20, 124), (60, 146), (0.08,) * 3, -1); cv2.rectangle(c, (72, 124), (100, 132), (0.12, 0.7, 0.3), -1); cv2.rectangle(c, (24, 190), (96, 214), (0.05,) * 3, -1); c[-12:] *= 0.4; s.put('machine', c)
        w, h = 140, 330; c = np.full((h, w, 3), 0, np.float32) + srgb([0.46, 0.022, 0.02]); c[30:150, 14:-14] = srgb([0.55, 0.56, 0.55]); c[36:144, 20:-20] = srgb([0.09, 0.10, 0.12]) # the photo booth
        for j in range(4): a = 40 + j * 26; c[a:a + 21, 26:62] = srgb(r.uniform(0.1, 0.5, 3)); c[a:a + 21, 72:112] = srgb(r.uniform(0.1, 0.5, 3))
        c[170:300, 20:-20] = srgb([0.012, 0.012, 0.014]); c[:, 68:71] *= 0.7; c *= 1 + 0.04 * s.noise(w, h, 50, 50)[..., None]; s.put('booth', c)
        w, h = 200, 260; c = np.zeros((h, w, 3), np.float32) + srgb([0.16, 0.105, 0.035])                                # a lit shop front seen through the glass
        for j in range(5):
            for i in range(9): cv2.rectangle(c, (8 + i * 21, 30 + j * 44), (8 + i * 21 + int(r.integers(8, 18)), 62 + j * 44), [float(v) for v in srgb(np.array([0.24, 0.16, 0.08]) * r.uniform(0.2, 1.2, 3) + 0.01)], -1)
            c[64 + j * 44:67 + j * 44] = 0.15
        c = cv2.GaussianBlur(c, (0, 0), 1.0); s.put('kiosk', c)
        c = np.zeros((120, 120, 3), np.float32) + srgb([0.015, 0.04, 0.33]); cv2.circle(c, (60, 40), 11, (0.95,) * 3, -1, cv2.LINE_AA); cv2.rectangle(c, (48, 56), (72, 100), (0.95,) * 3, -1); c[:4] = c[-4:] = 0.9; c[:, :4] = c[:, -4:] = 0.9; s.put('blue', c)
        w, h = 190, 116; c = srgb([0.150, 0.152, 0.146])[None, None] * np.ones((h, w, 1), np.float32); c *= 1 + (s.tex(5, w, h, 0.6).mean(2, keepdims=True) - 1) * 0.8; c[:, :2] *= 0.7; c[:2] *= 0.7; s.put('soffit', c)
        for i in (0, 1): s.put('hall%d' % i, s.hall(i))
        return s.im

    def hall(s, kind):
        """what is behind the panes: the deep dim hall, its rows of lights, lit shops at the back, a shining floor. 15.2 x 4.7 m"""
        r = s.r; w, h = 1344, 440; c = np.zeros((h, w, 3), np.float32); vx, vy = w * 0.5, h * 0.60
        c[:] = srgb([0.020, 0.021, 0.023]); fl = int(h * 0.735); c[fl:] = srgb([0.055, 0.054, 0.052]); ce = int(h * 0.36); c[:ce] = srgb([0.030, 0.031, 0.033])
        for k in range(-9, 10): cv2.line(c, (int(vx + k * 34), ce), (int(vx + k * 150), 0), [float(v) for v in srgb([0.052] * 3)], 4, cv2.LINE_AA)
        glow = np.zeros_like(c); x = 20
        while x < w - 60:                                                                                     # the shops at the back
            l = int(r.integers(70, 190)); col = [(1.0, 0.76, 0.42), (0.95, 0.93, 0.85), (0.80, 0.30, 0.24), (0.55, 0.66, 0.85), (1.0, 0.70, 0.34)][r.integers(0, 5)]; k = r.uniform(0.25, 0.7) * (0.95 if kind else 0.75); g = sum(col) / 3; col = [g + (v - g) * 0.6 for v in col]
            y0 = int(h * r.uniform(0.44, 0.50)); cv2.rectangle(c, (x, y0), (x + l, fl - 6), [float(v * 0.30 * k) for v in col], -1)
            for _ in range(int(l / 9)):
                a, b = x + int(r.integers(4, l - 6)), int(r.integers(y0 + 14, fl - 22)); cv2.rectangle(c, (a, b), (a + int(r.integers(4, 14)), b + int(r.integers(6, 22))), [float(np.clip(v * k * r.uniform(0.3, 1.2), 0, 1)) for v in col], -1)
            cv2.rectangle(c, (x, y0), (x + l, y0 + 10), [float(np.clip(v * k * 1.1, 0, 1)) for v in col], -1); cv2.rectangle(glow, (x, y0), (x + l, fl), [float(v * k * 0.5) for v in col], -1); x += l + int(r.integers(16, 70))
        for k in range(5):                                                                                    # rows of round lights running away
            for q in range(9):
                t = 1 / (1 + q * 0.55); a, b = int(vx + (k - 2) * 330 * t), int(vy - 250 * t); e = max(1, int(7 * t))
                if 0 <= a < w and b > 0: cv2.ellipse(c, (a, b), (e + 2, max(1, e // 2 + 1)), 0, 0, 360, (1.0, 0.93, 0.78), -1, cv2.LINE_AA); cv2.circle(glow, (a, b), e * 4, (0.5, 0.45, 0.36), -1)
        for k in (0.13, 0.36, 0.64, 0.87):                                                                    # columns
            a = int(w * k); c[ce - 40:fl + 24, a:a + 26] = srgb([0.062, 0.060, 0.056]); c[ce - 40:fl + 24, a:a + 5] *= 1.5
        c += cv2.GaussianBlur(glow, (0, 0), 24) * 0.55
        ref = c[fl - (h - fl):fl][::-1] * np.linspace(0.42, 0.10, h - fl)[:, None, None]; c[fl:] += cv2.GaussianBlur(ref, (0, 0), sigmaX=2, sigmaY=8)
        y = np.linspace(0, 1, h)[:, None]; x_ = np.linspace(0, 1, w)[None]                                      # the sky and the houses opposite, faint in the glass
        c += (0.050 * np.exp(-((y - 0.12) / 0.16) ** 2) * (0.7 + 0.3 * np.sin(x_ * 21)))[..., None] * np.array([0.8, 0.95, 1.1], np.float32)
        return cv2.GaussianBlur(np.clip(c, 0, 1), (0, 0), 0.8)

def save(im, front=None, square=None):
    out = os.path.join(HERE, '../../app/src/main/assets/landmarks/ferrovia_atlas')
    a = (np.clip(im, 0, 1) * 255 + 0.5).astype(np.uint8)
    for n, p in (('front', front), ('square', square)):
        if p is not None: x, y, w, h = REG[n]; a[y:y + h, x:x + w] = p
    cv2.imwrite(out + '.jpg', a[:, :, ::-1], [cv2.IMWRITE_JPEG_QUALITY, 92]); return out

if __name__ == '__main__':
    im = Paint().all(); print(save(im)); cv2.imwrite('/tmp/w/atlas_small.jpg', (np.clip(im[:, :, ::-1], 0, 1) * 255).astype(np.uint8)[560:, :][::1, ::1])
