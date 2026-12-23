#!/usr/bin/env python3
"""What the lagoon also gives: a rubber boot, a bottle, an old grapnel. Same files as fish.py (<id>_0..3.mesh, <id>.webp, <id>_card.webp),
made from numbers only. usage: python3 fish_junk.py OUTDIR [sheet.png]"""
import sys, os, struct, zlib, math
import numpy as np
from PIL import Image, ImageFilter
OUT = os.path.abspath(sys.argv[1]); TW, TH = 512, 256
def noise(w, h, cell, seed):
    r = np.random.default_rng(seed); g = r.random((h // cell + 3, w // cell + 3)).astype('f4'); return np.asarray(Image.fromarray((g * 255).astype('u1')).resize(((w // cell + 3) * cell, (h // cell + 3) * cell), Image.BICUBIC), 'f4')[:h, :w] / 255
def fbm(w, h, cell, seed): return sum(noise(w, h, max(2, cell >> i), seed + i) * .5 ** (i + 1) for i in range(4)) / (1 - .5 ** 4)
def sm(a, b, x): t = np.clip((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t)
def loft(path, ry, rz, seg, uv, up=(0, 0, 1), n=60, sharp=None):
    """rings of half widths ry (across) and rz (the other way) along the points of path; uv: the piece of the picture (u0, v0, u1, v1)"""
    P = np.array(path, float); s = np.r_[0, np.cumsum(np.linalg.norm(np.diff(P, axis=0), axis=1))]; s /= s[-1]; t = np.linspace(0, 1, n)
    c = np.stack([np.interp(t, s, P[:, i]) for i in range(3)], 1); k = np.ones(5) / 5
    if len(P) > 2 and n > 6:
        for _ in range(2): c[2:-2] = np.stack([np.convolve(c[:, i], k, 'valid') for i in range(3)], 1)
    a = np.interp(t, np.linspace(0, 1, len(ry)), ry); b = np.interp(t, np.linspace(0, 1, len(rz)), rz); d = np.gradient(c, axis=0); d /= np.linalg.norm(d, axis=1)[:, None]
    x = np.cross(np.tile(up, (n, 1)), d); l = np.linalg.norm(x, axis=1); x[l < 1e-3] = (0, 1, 0); x /= np.linalg.norm(x, axis=1)[:, None]; y = np.cross(d, x); q = np.linspace(0, 2 * math.pi, seg + 1)
    V = c[:, None] + x[:, None] * (a[:, None] * np.cos(q))[..., None] + y[:, None] * (b[:, None] * np.sin(q))[..., None]
    U = np.stack(np.broadcast_arrays((uv[0] + (uv[2] - uv[0]) * t)[:, None], (uv[1] + (uv[3] - uv[1]) * q / (2 * math.pi))[None]), 2); return V, U
def tris(V, U):
    n, m = V.shape[:2]; N = np.cross(np.gradient(V, axis=1), np.gradient(V, axis=0)); N[:, 0] = N[:, -1] = np.cross(V[:, 1] - V[:, -2], np.gradient(V, axis=0)[:, 0]); l = np.linalg.norm(N, axis=2); l[l == 0] = 1; N /= l[..., None]
    c = V.mean(1, keepdims=True); s = np.sign((N * (V - c)).sum()); N *= s; o = []
    for i in range(n - 1):
        for j in range(m - 1):
            q = [(i, j), (i, j + 1), (i + 1, j + 1), (i, j), (i + 1, j + 1), (i + 1, j)]
            p = [V[a] for a in q]; f = np.cross(p[1] - p[0], p[2] - p[0]); f2 = np.cross(p[4] - p[3], p[5] - p[3])
            for k, g in ((0, f), (3, f2)):
                r = q[k:k + 3]; r = r if (g * N[r[0]]).sum() >= 0 else r[::-1]
                for a in r: o.append(np.r_[V[a], N[a], U[a]])
    return np.array(o)
def save(path, a, silver):
    a = a.copy(); f = np.zeros((len(a), 12)); f[:, :8] = a; f[:, 8] = 200; f[:, 9] = silver; open(path, 'wb').write(zlib.compress(struct.pack('>i', len(f)) + f.astype('>f4').tobytes(), 9)); return len(f) // 3
def boot(q):
    n, s = [(70, 28), (40, 18), (22, 12), (12, 8)][q]; p = [(-.30, 0, .60), (-.30, 0, .30), (-.29, 0, .06), (-.24, 0, -.13), (-.02, 0, -.19), (.20, 0, -.225), (.47, 0, -.235)]
    a = tris(*loft(p, [.150, .150, .140, .125, .118, .125, .118, .125, .135, .120, .05], [.165, .160, .150, .150, .165, .165, .125, .105, .095, .080, .035], s, (0, 0, .7, 1), (1, 0, 0), n))
    b = tris(*loft([(-.30, 0, .60), (-.30, 0, .45), (-.30, 0, .30)], [.150, .135, .02], [.165, .148, .02], s, (.72, 0, .99, 1), (1, 0, 0), max(4, n // 6))); b[:, 3:6] *= -1; b = b.reshape(-1, 3, 8)[:, ::-1].reshape(-1, 8)
    return np.r_[a, b]
def bottle(q):
    n, s = [(80, 30), (44, 20), (24, 13), (14, 8)][q]; r = [.004, .105, .128, .130, .130, .130, .130, .130, .128, .100, .060, .044, .040, .040, .050, .050, .030]
    return tris(*loft([(-.5, 0, 0), (.5, 0, 0)], r, r, s, (0, 0, 1, 1), (0, 0, 1), n))
def anchor(q):
    n, s = [(26, 14), (16, 10), (10, 7), (6, 5)][q]; o = [tris(*loft([(-.36, 0, 0), (.42, 0, 0)], [.028, .024, .022], [.028, .024, .022], s, (0, 0, .5, 1), (0, 0, 1), n))]
    for k in range(4):
        a = k * math.pi / 2 + .5; c, d = math.cos(a), math.sin(a); o.append(tris(*loft([(-.36, 0, 0), (-.44, .06 * c, .06 * d), (-.44, .17 * c, .17 * d), (-.34, .26 * c, .26 * d), (-.18, .31 * c, .31 * d)], [.022, .024, .030, .042, .004], [.020, .018, .014, .010, .003], s, (.5, 0, 1, 1), (c * .1 + .02, -d, c), n)))
    t = np.linspace(0, 2 * math.pi, 13); o.append(tris(*loft([(.46 + .045 * math.cos(x), .045 * math.sin(x), 0) for x in t], [.011] * 3, [.011] * 3, max(5, s // 2), (.5, 0, .7, 1), (0, 0, 1), max(12, n)))); return np.concatenate(o)
def pic(kind):
    X, Y = np.meshgrid(np.arange(TW) / TW, np.arange(TH) / TH); a = fbm(TW, TH, 64, 3); b = fbm(TW, TH, 16, 9); c = np.zeros((TH, TW, 3)); 
    if kind == 'stivale':
        c[:] = (62, 78, 52); c *= (.80 + .4 * a)[..., None]; low = sm(.55, .70, a + .25 * b) ; c = c * (1 - low[..., None] * .75) + np.array((112, 98, 74)) * low[..., None] * .75
        # the sole: the underside of the foot, black; a pale rim round the opening
        foot = (X > .43) & (X < .70); under = np.abs(Y - .75) < .115; c[foot & under] = (26, 25, 24); c[(X < .02)] = (150, 146, 120); w = (b > .62) & (a > .5); c[w] = (58, 86, 34); c[X > .71] = (30, 30, 26)
    elif kind == 'bottiglia':
        c[:] = (44, 92, 58); c *= (.85 + .3 * a)[..., None]; lab = (X > .30) & (X < .56) & (Y > .12) & (Y < .62) & (a + .4 * b < .82); c[lab] = np.array((206, 196, 168)) * (.75 + .4 * b[lab][:, None]); c[(X > .885)] = (150, 40, 34); m = sm(.60, .72, b * .6 + a * .5)[..., None]; c = c * (1 - m * .8) + np.array((104, 98, 70)) * m * .8
    else:
        c[:] = (112, 62, 36); c *= (.55 + .9 * b)[..., None]; m = sm(.55, .65, a)[..., None]; c = c * (1 - m * .7) + np.array((158, 92, 50)) * m * .7; g = (b > .66); c[g] = (70, 84, 52); w = fbm(TW, TH, 8, 40) > .68; c[w] = (206, 200, 186)
    c = np.clip(c, 0, 255); return Image.fromarray(np.dstack([c, np.full((TH, TW), 255)]).astype('u1'), 'RGBA')
def card(a, im, size=(320, 160)):
    S = 3; w, h = size[0] * S, size[1] * S; t = np.asarray(im.convert('RGB'), 'f4'); z = np.full((h, w), -9.); o = np.zeros((h, w, 4), 'f4'); th, ph = .55, .38
    R = np.array([[math.cos(th), -math.sin(th), 0], [math.sin(th), math.cos(th), 0], [0, 0, 1]]); Q = np.array([[1, 0, 0], [0, math.cos(ph), -math.sin(ph)], [0, math.sin(ph), math.cos(ph)]]); P = a[:, :3] @ R.T @ Q.T; N = a[:, 3:6] @ R.T @ Q.T; e = P[:, [0, 2]]; lo, hi = e.min(0), e.max(0); k = min(w * .9 / (hi - lo)[0], h * .9 / (hi - lo)[1]); e = (e - (lo + hi) / 2) * k + (w / 2, 0); e[:, 1] = h / 2 - e[:, 1]
    L = np.array((-.4, -.6, .7)); L /= np.linalg.norm(L)
    for i in range(0, len(a), 3):
        p = e[i:i + 3]; x0, y0 = np.maximum(p.min(0).astype(int), 0); x1, y1 = np.minimum(p.max(0).astype(int) + 1, (w - 1, h - 1)); 
        if x1 < x0 or y1 < y0: continue
        X, Y = np.meshgrid(np.arange(x0, x1 + 1) + .5, np.arange(y0, y1 + 1) + .5); d = (p[1, 1] - p[2, 1]) * (p[0, 0] - p[2, 0]) + (p[2, 0] - p[1, 0]) * (p[0, 1] - p[2, 1])
        if abs(d) < 1e-9: continue
        u = ((p[1, 1] - p[2, 1]) * (X - p[2, 0]) + (p[2, 0] - p[1, 0]) * (Y - p[2, 1])) / d; v = ((p[2, 1] - p[0, 1]) * (X - p[2, 0]) + (p[0, 0] - p[2, 0]) * (Y - p[2, 1])) / d; g = 1 - u - v; m = (u >= -1e-6) & (v >= -1e-6) & (g >= -1e-6); D = -(u * P[i, 1] + v * P[i + 1, 1] + g * P[i + 2, 1]); m &= D > z[y0:y1 + 1, x0:x1 + 1]
        if not m.any(): continue
        z[y0:y1 + 1, x0:x1 + 1][m] = D[m]; T = u[..., None] * a[i, 6:8] + v[..., None] * a[i + 1, 6:8] + g[..., None] * a[i + 2, 6:8]; n = u[..., None] * N[i] + v[..., None] * N[i + 1] + g[..., None] * N[i + 2]; n /= np.linalg.norm(n, axis=2, keepdims=True) + 1e-9; li = .45 + .75 * np.clip(n @ L, 0, 1); co = t[np.clip((T[..., 1] * TH).astype(int), 0, TH - 1), np.clip((T[..., 0] * TW).astype(int), 0, TW - 1)] * li[..., None]; o[y0:y1 + 1, x0:x1 + 1][m] = np.dstack([co, np.full(li.shape, 255)])[m]
    return Image.fromarray(np.clip(o, 0, 255).astype('u1'), 'RGBA').resize(size, Image.LANCZOS)
cs = []
for name, f, silver in (('stivale', boot, .08), ('bottiglia', bottle, .55), ('ancora', anchor, .12)):
    im = pic(name); im.save(f'{OUT}/{name}.webp', quality=82, method=6); c = card(f(1), im); c.save(f'{OUT}/{name}_card.webp', quality=88, method=6); cs.append(c); print(name, [save(f'{OUT}/{name}_{q}.mesh', f(q), silver) for q in range(4)])
if len(sys.argv) > 2:
    s = Image.new('RGB', (960, 160), (120, 150, 165)); [s.paste(c, (320 * i, 0), c) for i, c in enumerate(cs)]; s.save(sys.argv[2])
