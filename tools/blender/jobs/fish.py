#!/usr/bin/env python3
"""The catch: thirteen animals of the Venetian lagoon, modelled from their real proportions (body outline, head, eye, gill
cover, every fin where it really sits) and painted per pixel (scales, lateral line, marks of the species). Everything is
made here from numbers, no photo, no outside model. Length 1 along +x (snout forward), z up (the back), y to its left.
Each: <id>_0..3.mesh (12 floats a vertex: pos, normal, uv, 200, silver, scales along the body, how much light goes
through) and <id>.webp (colour; alpha = how solid: fins let the light and the world through).
usage: python3 fish.py OUTDIR [id,id...]     preview: python3 fish.py OUTDIR id render"""
import sys, os, math, struct, zlib
import numpy as np
from PIL import Image, ImageFilter
OUT = os.path.abspath(sys.argv[1]); os.makedirs(OUT, exist_ok=True)
TW, TH = 1024, 512; BODY = 300           # the texture: the flank in the upper 300 rows (back at the top), the fins under it
rng = np.random.default_rng(5)

def spline(pts, x):
    """a smooth curve through (x, value) points (monotone cubic, no overshoot)"""
    p = np.array(pts, float); X, Y = p[:, 0], p[:, 1]; h = np.diff(X); d = np.diff(Y) / h; m = np.zeros(len(X)); m[0], m[-1] = d[0], d[-1]
    for i in range(1, len(X) - 1): m[i] = 0 if d[i - 1] * d[i] <= 0 else 2 * d[i - 1] * d[i] / (d[i - 1] + d[i])
    x = np.clip(x, X[0], X[-1]); i = np.clip(np.searchsorted(X, x) - 1, 0, len(h) - 1); t = (x - X[i]) / h[i]
    return (2 * t**3 - 3 * t**2 + 1) * Y[i] + (t**3 - 2 * t**2 + t) * h[i] * m[i] + (-2 * t**3 + 3 * t**2) * Y[i + 1] + (t**3 - t**2) * h[i] * m[i + 1]
def sm(a, b, x): t = np.clip((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t)
def noise(w, h, cell, seed=0):
    r = np.random.default_rng(seed); g = r.random((h // cell + 3, w // cell + 3)).astype('f4')
    return np.asarray(Image.fromarray((g * 255).astype('u1')).resize(((w // cell + 3) * cell, (h // cell + 3) * cell), Image.BICUBIC), 'f4')[:h, :w] / 255
def fbm(w, h, cell, seed=0, n=4):
    o = 0; a = .5
    for i in range(n): o = o + a * noise(w, h, max(2, cell >> i), seed + i); a *= .5
    return o / (1 - .5**n)

class Mesh:
    def __init__(s): s.v = []; s.n = []; s.u = []; s.a = []
    def grid(s, P, U, att, N=None, wrap=False):
        """a sheet of points P[i, j], outside where i x j points"""
        P = np.asarray(P, float)
        if N is None:
            di = np.gradient(P, axis=0); dj = np.gradient(P, axis=1)
            if wrap: dj[:, 0] = dj[:, -1] = (P[:, 1] - P[:, -2]) / 2
            N = np.cross(di, dj); N /= np.linalg.norm(N, axis=2, keepdims=True) + 1e-12
        a, b = P.shape[:2]; att = np.broadcast_to(np.asarray(att, float), (a, b, 3))
        for q in ((0, 0), (1, 0), (1, 1), (0, 0), (1, 1), (0, 1)): pass
        I = np.arange((a) * (b)).reshape(a, b); q = np.stack([I[:-1, :-1], I[1:, :-1], I[1:, 1:], I[:-1, :-1], I[1:, 1:], I[:-1, 1:]], -1).reshape(-1)
        p = P.reshape(-1, 3)[q]; t = p.reshape(-1, 3, 3); ok = np.linalg.norm(np.cross(t[:, 1] - t[:, 0], t[:, 2] - t[:, 0]), axis=1) > 1e-10; k = np.repeat(ok, 3)
        s.v.append(p[k]); s.n.append(N.reshape(-1, 3)[q][k]); s.u.append(np.asarray(U, float).reshape(-1, 2)[q][k]); s.a.append(att.reshape(-1, 3)[q][k])
    def ball(s, c, r, axis, uv, att, n=10, m=7, cap=1.0, squash=1.0):
        """a dome round [axis] (unit); uv = (cu, cv, ru, rv): the texture's disc on it"""
        ax = np.array(axis, float); ax /= np.linalg.norm(ax); e = np.cross(ax, [0, 0, 1]); e = e / np.linalg.norm(e) if np.linalg.norm(e) > .1 else np.array([1., 0, 0]); f = np.cross(ax, e)
        th = np.linspace(0, math.pi / 2 * cap, m)[:, None]; ph = np.linspace(0, 2 * math.pi, n + 1)[None]
        D = np.cos(th)[..., None] * ax * squash + (np.sin(th) * np.cos(ph))[..., None] * e + (np.sin(th) * np.sin(ph))[..., None] * f
        P = np.array(c) + D * r; N = np.cos(th)[..., None] * ax + (np.sin(th) * np.cos(ph))[..., None] * e + (np.sin(th) * np.sin(ph))[..., None] * f; N = np.broadcast_to(N, P.shape)
        rr = np.sin(th) / math.sin(math.pi / 2 * cap); U = np.stack([uv[0] + rr * np.cos(ph) * uv[2], uv[1] + rr * np.sin(ph) * uv[3]], -1); s.grid(P, U, att, N)
    def tube(s, pts, r, uv, att, seg=8, flat=1.0, up=(0, 0, 1)):
        """a limb along [pts], radius r (list), uv = (u0, u1, v0, v1)"""
        P = np.array(pts, float); n = len(P); d = np.gradient(P, axis=0); d /= np.linalg.norm(d, axis=1, keepdims=True) + 1e-9; u = np.array(up, float)
        a = np.cross(d, u); a /= np.linalg.norm(a, axis=1, keepdims=True) + 1e-9; b = np.cross(a, d); t = np.linspace(0, 2 * math.pi, seg + 1); r = np.broadcast_to(np.asarray(r, float), (n,))
        Q = P[:, None] + (a[:, None] * np.cos(t)[None, :, None] + b[:, None] * (np.sin(t) * flat)[None, :, None]) * r[:, None, None]
        N = a[:, None] * np.cos(t)[None, :, None] * flat + b[:, None] * np.sin(t)[None, :, None]; N = N / (np.linalg.norm(N, axis=2, keepdims=True) + 1e-9)
        U = np.stack(np.meshgrid(np.linspace(uv[0], uv[1], n), np.linspace(uv[2], uv[3], seg + 1), indexing='ij'), -1); s.grid(Q[:, ::-1], U[:, ::-1], att, N[:, ::-1])
    def save(s, path):
        v = np.concatenate(s.v); n = np.concatenate(s.n); u = np.concatenate(s.u); a = np.concatenate(s.a); o = np.zeros((len(v), 12), 'f4')
        n = n / (np.linalg.norm(n, axis=1, keepdims=True) + 1e-9); o[:, :3] = v; o[:, 3:6] = n; o[:, 6:8] = u; o[:, 8] = 200; o[:, 9:12] = a
        # every triangle wound the way its normals look: the shader turns the back faces' normals round
        t = o.reshape(-1, 3, 12); f = np.cross(t[:, 1, :3] - t[:, 0, :3], t[:, 2, :3] - t[:, 0, :3]); bad = (f * t[:, :, 3:6].sum(1)).sum(1) < 0; t[bad] = t[bad][:, [0, 2, 1]]
        open(path, 'wb').write(zlib.compress(struct.pack('>i', len(o)) + o.astype('>f4').tobytes(), 9)); return len(o) // 3

# ------------------------------------------------------------------ the bony fish and the eel
# top / bot: the back's and the belly's height at x (0 snout .. 1 tail tip); wide: half the breadth; fins: (kind, from, to, height, shape)
F = {
 'branzin': dict(top=[(0, .006), (.02, .024), (.07, .045), (.16, .070), (.26, .096), (.38, .106), (.52, .092), (.66, .064), (.78, .042), (.83, .040)], bot=[(0, -.014), (.02, -.030), (.07, -.050), (.18, -.082), (.30, -.104), (.42, -.108), (.55, -.094), (.68, -.060), (.78, -.040), (.83, -.040)],
   wide=[(0, .006), (.04, .026), (.12, .050), (.24, .066), (.36, .068), (.55, .050), (.72, .024), (.83, .010)], eye=(.083, .024, .0175), gill=.245, mouth=(.082, -.022), sc=70, silver=.75, base=.83,
   fins=[('d', .285, .475, .092, 'spine'), ('d', .515, .685, .080, 'soft'), ('a', .575, .690, .078, 'soft'), ('v', .285, 0, .105, ''), ('p', .262, -.030, .120, 'round')], tail=(.30, .110)),
 'orada': dict(top=[(0, -.030), (.02, .004), (.06, .056), (.12, .110), (.20, .150), (.32, .172), (.44, .162), (.58, .118), (.70, .066), (.78, .040), (.82, .040)], bot=[(0, -.044), (.03, -.066), (.10, -.098), (.20, -.134), (.33, -.158), (.46, -.148), (.60, -.104), (.71, -.056), (.78, -.038), (.82, -.038)],
   wide=[(0, .010), (.04, .032), (.12, .054), (.24, .068), (.38, .066), (.56, .046), (.72, .020), (.82, .009)], eye=(.118, .048, .0215), gill=.245, mouth=(.055, -.046), sc=74, silver=.7, base=.82,
   fins=[('d', .235, .715, .088, 'spiny'), ('a', .535, .715, .070, 'soft'), ('v', .285, 0, .125, ''), ('p', .262, -.048, .235, 'long')], tail=(.42, .135)),
 'volpina': dict(top=[(0, .000), (.02, .018), (.06, .032), (.14, .050), (.26, .074), (.40, .088), (.56, .078), (.70, .054), (.78, .042), (.81, .042)], bot=[(0, -.010), (.03, -.028), (.10, -.054), (.22, -.084), (.36, -.100), (.50, -.096), (.64, -.070), (.75, -.044), (.81, -.042)],
   wide=[(0, .016), (.02, .036), (.07, .056), (.16, .070), (.30, .078), (.46, .070), (.62, .046), (.75, .022), (.81, .012)], eye=(.070, .010, .0165), gill=.215, mouth=(.026, -.010), sc=44, silver=.62, base=.81,
   fins=[('d', .400, .475, .088, 'spine'), ('d', .615, .705, .078, 'soft'), ('a', .580, .700, .078, 'soft'), ('v', .315, 0, .095, ''), ('p', .225, .016, .125, 'round')], tail=(.40, .125)),
 'bosega': dict(top=[(0, .004), (.02, .024), (.06, .040), (.14, .064), (.26, .090), (.40, .102), (.56, .088), (.70, .060), (.78, .046), (.81, .046)], bot=[(0, -.018), (.03, -.036), (.10, -.062), (.22, -.094), (.36, -.110), (.50, -.104), (.64, -.076), (.75, -.048), (.81, -.046)],
   wide=[(0, .018), (.02, .036), (.07, .054), (.16, .070), (.30, .080), (.46, .072), (.62, .048), (.75, .023), (.81, .012)], eye=(.072, .014, .0175), gill=.215, mouth=(.028, -.012), sc=46, silver=.66, base=.81, lips=.007,
   fins=[('d', .410, .485, .086, 'spine'), ('d', .620, .710, .078, 'soft'), ('a', .585, .700, .076, 'soft'), ('v', .325, 0, .095, ''), ('p', .225, .014, .115, 'round')], tail=(.32, .125)),
 'anguela': dict(top=[(0, .008), (.02, .022), (.07, .034), (.16, .048), (.30, .058), (.45, .056), (.62, .040), (.76, .022), (.82, .021)], bot=[(0, -.004), (.03, -.020), (.10, -.040), (.24, -.060), (.38, -.064), (.54, -.052), (.68, -.030), (.78, -.020), (.82, -.020)],
   wide=[(0, .008), (.04, .022), (.12, .032), (.28, .038), (.45, .036), (.62, .024), (.76, .011), (.82, .006)], eye=(.072, .010, .0260), gill=.200, mouth=(.034, .000), sc=48, silver=.55, base=.82,
   fins=[('d', .415, .475, .055, 'spine'), ('d', .560, .665, .062, 'soft'), ('a', .530, .670, .062, 'soft'), ('v', .360, 0, .065, ''), ('p', .205, .010, .095, 'long')], tail=(.42, .080)),
 'barbon': dict(top=[(0, -.036), (.015, -.006), (.05, .042), (.10, .074), (.18, .092), (.28, .098), (.42, .090), (.58, .066), (.72, .040), (.79, .034), (.81, .034)], bot=[(0, -.052), (.03, -.064), (.10, -.078), (.22, -.090), (.36, -.092), (.52, -.074), (.66, -.048), (.78, -.034), (.81, -.034)],
   wide=[(0, .012), (.03, .034), (.10, .050), (.20, .058), (.34, .058), (.52, .042), (.70, .020), (.81, .010)], eye=(.102, .040, .0230), gill=.230, mouth=(.040, -.054), sc=36, silver=.35, base=.81, barbel=.17,
   fins=[('d', .255, .400, .098, 'spine'), ('d', .520, .640, .062, 'soft'), ('a', .555, .660, .058, 'soft'), ('v', .250, 0, .130, ''), ('p', .245, -.030, .155, 'long')], tail=(.40, .115)),
 'go': dict(top=[(0, .010), (.02, .034), (.06, .058), (.12, .072), (.20, .080), (.34, .084), (.50, .076), (.66, .060), (.78, .046), (.83, .044)], bot=[(0, -.026), (.03, -.050), (.10, -.072), (.22, -.084), (.36, -.090), (.52, -.080), (.68, -.056), (.78, -.044), (.83, -.042)],
   wide=[(0, .030), (.02, .054), (.07, .082), (.15, .096), (.24, .088), (.38, .070), (.56, .050), (.72, .030), (.83, .014)], eye=(.098, .056, .0225), gill=.235, mouth=(.085, -.012), sc=58, silver=.10, base=.83,
   fins=[('d', .290, .460, .088, 'spine'), ('d', .480, .800, .086, 'soft'), ('a', .535, .790, .066, 'soft'), ('v', .255, 0, .110, ''), ('p', .245, -.010, .155, 'fan')], tail=(-.30, .115)),
 'bisato': dict(top=[(0, .000), (.012, .010), (.035, .018), (.08, .025), (.14, .030), (.30, .032), (.55, .028), (.78, .020), (.92, .010), (.985, .003)], bot=[(0, -.006), (.012, -.014), (.04, -.022), (.10, -.029), (.20, -.032), (.36, -.034), (.58, -.028), (.80, -.019), (.93, -.010), (.985, -.003)],
   wide=[(0, .007), (.012, .013), (.04, .020), (.10, .026), (.22, .029), (.45, .027), (.70, .018), (.90, .007), (.985, .002)], eye=(.033, .008, .0062), gill=.128, mouth=(.040, -.004), sc=0, silver=.12, base=.985,
   fins=[('d', .300, .985, .026, 'ribbon'), ('a', .420, .985, .024, 'ribbon'), ('p', .135, -.002, .048, 'fan')], tail=None),
}
FINROW = {'d0': 0, 'd1': 1, 'a': 2, 'v': 3, 'p': 4, 'tail': 5}          # six pictures of fins side by side under the flank; the eye in the last one
def finbox(k): w = TW // 7; return k * w, BODY + 8, w - 6, TH - BODY - 12
def uvfin(k, s, t): x, y, w, h = finbox(k); return np.stack([(x + 2 + s * (w - 4)) / TW, (y + 2 + (1 - t) * (h - 4)) / TH], -1)

def bodyfish(id, S, lod):
    M = Mesh(); nr, ns = ((84, 36), (34, 18), (15, 10), (8, 6))[lod]; base = S['base']
    # rings closer on the head, where the detail is
    q = np.linspace(0, 1, nr); x = base * (q ** 1.45 * .55 + q * .45); x[0] = .0006
    top = spline(S['top'], x); bot = spline(S['bot'], x); wd = spline(S['wide'], x); mid = (top + bot) / 2; hz = (top - bot) / 2
    a = np.linspace(0, 2 * math.pi, ns + 1)                      # from the back over its left side, the belly, up the right
    X = x[:, None]; ca, sa = np.cos(a)[None], np.sin(a)[None]
    # the section: fuller than an ellipse at the shoulder, keeled a little to the belly; the eel is round
    e = .92 if id == 'bisato' else .86
    Z = mid[:, None] + hz[:, None] * np.sign(ca) * np.abs(ca) ** (1 / 1.04); Y = wd[:, None] * np.sign(sa) * np.abs(sa) ** e * (1 - .10 * sm(.2, 1, -ca) * (id != 'bisato'))
    flank = np.abs(sa)
    if lod < 2:
        # the gill cover: its edge a curve from the nape to the throat; behind it the body is a step lower
        zz = (Z - mid[:, None]) / (hz[:, None] + 1e-6); edge = S['gill'] - .085 * zz**2 + .016 * zz; d = X - edge; low = 1 - sm(.62, .92, zz)
        lift = .0034 * low * (sm(-.10, -.004, d) - sm(-.004, .010, d)) * flank * (1 if id != 'bisato' else .25)
        # the cheek's own plate, softer
        d2 = X - (S['gill'] * .72 - .045 * zz**2); lift = lift + .0018 * (sm(-.04, 0, d2) - sm(0, .012, d2)) * flank
        # the mouth: a cut from the snout back and down, the lips round it
        mx, mz = S['mouth']; ml = mid[0] + (mz - mid[0]) * np.clip(X / mx, 0, 1); dm = (Z - ml) / .0085; inm = 1 - sm(mx * .92, mx * 1.05, X); lift = lift - .010 * np.exp(-(dm * 1.9)**2) * inm + (.003 + S.get('lips', 0)) * np.exp(-((np.abs(dm) - 1.2) * 1.5)**2) * inm
        # the socket round the eye
        ex, ez, er = S['eye']; r = np.hypot(X - ex, Z - ez) / er; lift = lift - .0022 * np.exp(-((r - 1.12) * 4)**2) * (flank > .2) + .0012 * np.exp(-((r - 1.5) * 3)**2) * (flank > .2)
        # the nostril before it
        rn = np.hypot(X - ex * .52, Z - (ez + er * .5)) / .0045; lift = lift - .0022 * np.exp(-rn**2) * (flank > .15)
        Y = Y + np.sign(sa) * lift * np.minimum(1, wd[:, None] / .012); Z = Z + lift * .25 * np.sign(ca) * (1 - flank)
    P = np.stack([.5 - np.broadcast_to(X, Y.shape), Y, Z], -1)
    v = np.where(a <= math.pi, a / math.pi, 2 - a / math.pi)      # both flanks share the picture
    U = np.stack([np.broadcast_to(X / base, Y.shape), np.broadcast_to(.004 + v[None] * (BODY - 4) / TH, Y.shape)], -1)
    head = 1 - sm(S['gill'] - .01, S['gill'] + .02, X); sc = np.broadcast_to(S['sc'] * (1 - head), Y.shape)
    att = np.stack([np.full(Y.shape, S['silver']), sc, np.full(Y.shape, .04)], -1); M.grid(P[:, ::-1], U[:, ::-1], att[:, ::-1], wrap=True)
    # the eyes: a clear dome, the iris and the pupil painted
    ex, ez, er = S['eye']; ew = float(np.interp(ex, x, wd)); zz = (ez - np.interp(ex, x, mid)) / np.interp(ex, x, hz); yy = ew * max(.05, 1 - min(.995, abs(zz)) ** 2) ** .5
    gx, gy, gw, gh = finbox(6); R = min(gw, gh) / 2 - 4; euv = ((gx + gw / 2) / TW, (gy + R + 4) / TH, R / TW, R / TH)
    for s in (1, -1):
        tilt = zz * .55; M.ball((.5 - ex, s * (yy - er * .50), ez), er, (0.10, s * math.cos(tilt), math.sin(tilt)), euv, (.0, 0, 0), (18, 12, 8, 6)[lod], (8, 5, 3, 2)[lod], .98, .82)
    # ---- the fins: thin sheets with their rays painted, a little curved so that they never look like card
    ni, nj = ((22, 7), (10, 4), (5, 2), (3, 2))[lod]; thin = (.15, 0, .85)
    def sheet(k, A, B, bow, axis=(0, 1, 0)):
        """from the root line A(s) to the edge B(s)"""
        s = np.linspace(0, 1, ni); t = np.linspace(0, 1, nj); RA, RB = A(s), B(s); Q = RA[:, None] * (1 - t)[None, :, None] + RB[:, None] * t[None, :, None]
        Q = Q + np.array(axis)[None, None] * (bow * np.sin(t * math.pi * .8)[None, :, None] * np.sin(s * math.pi * 1.6 + .4)[:, None, None]); SS, TT = np.meshgrid(s, t, indexing='ij'); M.grid(Q, uvfin(k, SS, TT), thin)
    T = lambda q: spline(S['top'], q); Bt = lambda q: spline(S['bot'], q); dn = 0
    for kind, x0, x1, h, sh in S['fins']:
        if kind in 'da':
            up = kind == 'd'; k = ('d%d' % min(dn, 1)) if up else 'a'; dn += up; sg = 1 if up else -1
            def root(s, x0=x0, x1=x1, sg=sg): q = x0 + (x1 - x0) * s; z = (T(q) if sg > 0 else Bt(q)) - sg * .004; return np.stack([.5 - q, 0 * q, z], -1)
            def edge(s, x0=x0, x1=x1, h=h, sg=sg, sh=sh):
                q = x0 + (x1 - x0) * s
                if sh == 'spine': g = np.interp(s, [0, .06, .22, .45, 1], [.10, .62, 1, .88, .16]); lean = .30
                elif sh == 'spiny': g = np.interp(s, [0, .03, .12, .3, .55, .8, .95, 1], [.2, .55, .92, 1, .80, .74, .66, .3]); lean = .35
                elif sh == 'ribbon': g = np.interp(s, [0, .08, .4, .9, 1], [0, .55, 1, .9, .1]); lean = .5
                else: g = np.interp(s, [0, .05, .16, .45, .85, 1], [.12, .75, 1, .74, .56, .34]); lean = .55
                z = (T(q) if sg > 0 else Bt(q)); return np.stack([.5 - q - h * g * lean, 0 * q, z + sg * h * g], -1)
            sheet(FINROW[k], root, edge, .006)
        elif kind == 'v':
            for s in (1, -1):
                w0 = float(np.interp(x0, x, wd)) * .42; z0 = float(Bt(np.array(x0))) * .965
                A = lambda t: np.stack([.5 - x0 - .030 * t, s * (w0 + .0 * t), z0 + 0 * t], -1); B = lambda t: np.stack([.5 - x0 - .030 - h * (1 - .42 * t), s * (w0 + h * .22 * (1 - .5 * t)), z0 - h * (.42 - .30 * t)], -1); sheet(FINROW['v'], A, B, .004)
        elif kind == 'p':
            zc = x1; w0 = float(np.interp(x0, x, wd)) * .97; span = {'round': .036, 'long': .032, 'fan': .060}[sh] * (.42 if id == 'bisato' else 1)
            for s in (1, -1):
                A = lambda t: np.stack([.5 - x0 - .004 * t, s * (w0 - 0 * t), zc + span * (.5 - t)], -1)
                def B(t):
                    g = {'round': np.interp(t, [0, .15, .4, .8, 1], [.80, .98, 1, .70, .42]), 'long': np.interp(t, [0, .08, .3, .7, 1], [.88, 1, .82, .50, .28]), 'fan': np.interp(t, [0, .2, .5, .8, 1], [.66, .92, 1, .90, .60])}[sh]
                    f = {'round': 1.5, 'long': 1.6, 'fan': 2.0}[sh]; return np.stack([.5 - x0 - h * g * .94, s * (w0 + h * g * .26), zc + span * f * (.5 - t) - h * g * .16], -1)
                sheet(FINROW['p'], A, B, .005, (0, s, 0))
    if S['tail']:
        fork, half = S['tail']; hb = float(T(np.array(base)) - Bt(np.array(base))) / 2; zb = float(T(np.array(base)) + Bt(np.array(base))) / 2
        A = lambda t: np.stack([.5 - base + .006 + 0 * t, 0 * t, zb + hb * .96 * (1 - 2 * t)], -1)
        def B(t):
            c = np.abs(1 - 2 * t); L = 1 - base
            back = L * ((1 - fork) + fork * c**1.25) if fork > 0 else L * (1 - .35 * c**2.4)
            sp = half * np.sign(1 - 2 * t) * c ** (1.0 if fork > 0 else .72) * (1 if fork > 0 else (1 - .18 * c**4)); return np.stack([.5 - base - back, 0 * t, zb + sp], -1)
        sheet(FINROW['tail'], A, B, .008)
    if S.get('barbel') and lod < 3:
        for s in (1, -1):
            u = np.linspace(0, 1, (12, 6, 4)[lod]); L = S['barbel']; pts = np.stack([.5 - .055 - L * u, s * (.013 + .02 * u), -.066 - .030 * np.sin(u * 2.2) - .012 * u], -1); M.tube(pts, .0042 * (1 - .75 * u), (.10, .14, .30, .34), (.1, 0, .3), (8, 6, 4)[lod])
    return M

def paint(id, S):
    """the flank (u snout..tail root, v back..belly) and the fins"""
    im = np.zeros((TH, TW, 4), 'f4'); im[..., 3] = 1; U, V = np.meshgrid((np.arange(TW) + .5) / TW, (np.arange(BODY) + .5) / BODY); n1 = fbm(TW, BODY, 64, 3); n2 = fbm(TW, BODY, 14, 9); n3 = noise(TW, BODY, 3, 21)
    x = U * S['base']; col = lambda *c: np.array(c, 'f4')[None, None]
    C = dict(branzin=((.20, .24, .28), (.56, .61, .64), (.90, .91, .90)), orada=((.26, .30, .34), (.62, .66, .68), (.90, .90, .88)), volpina=((.17, .22, .26), (.55, .60, .60), (.90, .90, .86)), bosega=((.22, .26, .27), (.60, .63, .60), (.90, .89, .84)),
        anguela=((.36, .42, .34), (.68, .72, .66), (.88, .89, .86)), barbon=((.58, .19, .13), (.80, .42, .32), (.93, .80, .74)), go=((.17, .15, .09), (.34, .30, .18), (.72, .67, .50)), bisato=((.13, .14, .08), (.26, .25, .13), (.80, .74, .50)))[id]
    b, f, w = [col(*c) for c in C]; wob = .05 * (n1 - .5)
    c = b + (f - b) * sm(.10, .40, V + wob)[..., None]; c = c + (w - c) * sm(.56, .86, V + wob)[..., None]
    head = 1 - sm(S['gill'] - .012, S['gill'] + .012, x + .085 * (2 * V - 1)**2)
    # the scales: rows of overlapping arcs, a dark hem and a light middle, finer to the tail
    if S['sc']:
        rows = S['sc'] * .42; su = x * S['sc'] / S['base'] * 1.0; sv = V * rows; odd = np.floor(sv) % 2; fu = (su + .5 * odd) % 1 - .5; fv = sv % 1 - .5
        r = np.hypot(fu + .30, fv * .95); hem = sm(.60, .80, r) * (1 - sm(.80, .94, r)) + .8 * sm(.80, .98, r); lite = np.exp(-((r - .30) * 4)**2)
        cell = np.floor(su + .5 * odd) * 57.3 + np.floor(sv) * 131.7; rv = (np.sin(cell) * 43758.5453) % 1; k = (1 - head) * (.45 + .55 * (1 - sm(.55, .95, V)))
        c = c * (1 + (k * (-.30 * hem + .16 * lite + .13 * (rv - .5)))[..., None])
    # the lateral line
    if id not in ('volpina', 'bosega', 'anguela', 'go', 'bisato'):
        ll = .30 + .20 * U**.8 - (.06 if id == 'orada' else 0) * np.sin(U * 3); d = np.abs(V - ll) * BODY; c = c * (1 - .42 * np.exp(-(d / 1.7)**2)[..., None] * (1 - head)[..., None] * (.65 + .35 * np.sin(x * S['sc'] * 6.283))[..., None])
    def blot(cu, cv, ru, rv, rgb, a=1., soft=.5): d = np.hypot((x - cu) / ru, (V - cv) / rv) + .25 * (n2 - .5); return (a * (1 - sm(1 - soft, 1 + soft, d)))[..., None], col(*rgb)
    def mix(k, rgb): nonlocal c; c = c * (1 - k) + rgb * k
    if id == 'branzin': mix(*blot(.238, .34, .014, .055, (.06, .07, .09), .75)); mix((sm(.60, .78, n3) * sm(.10, .2, V) * (1 - sm(.35, .52, V)) * .35)[..., None], col(.10, .12, .14))
    if id == 'orada':
        mix(*blot(.268, .30, .030, .060, (.07, .06, .08), .88)); mix(*blot(.225, .44, .030, .09, (.72, .34, .26), .42, .7)); g = np.exp(-((x - .078 + .10 * V) / .014)**2) * (1 - sm(.20, .34, V)); mix((g * .95)[..., None], col(.92, .70, .16)); mix((np.exp(-((x - .078 + .10 * V) / .034)**2) * (1 - sm(.24, .36, V)) * .5 * (1 - g))[..., None], col(.07, .07, .09))
        c = c * (1 - .10 * (np.sin(V * 95) > .2) * (1 - head) * (1 - sm(.5, .7, V)))[..., None]
    if id in ('volpina', 'bosega'):
        n = 9 if id == 'volpina' else 8; st = .5 + .5 * np.cos((V - .05) * n / .62 * 2 * math.pi); k = sm(.52, .95, st) * (1 - head) * sm(.02, .10, V) * (1 - sm(.55, .66, V)) * (.60 if id == 'volpina' else .40); mix(k[..., None], b * .72)
        if id == 'volpina': mix(*blot(.232, .40, .016, .05, (.10, .10, .16), .8))
        else: mix(*blot(.215, .50, .05, .12, (.86, .74, .42), .28, .8))
    if id == 'anguela': g = np.exp(-((V - .44) / .055)**2) * sm(.17, .22, x); mix((g * .92)[..., None], col(.97, .98, .97)); mix((np.exp(-((V - .37) / .018)**2) * sm(.17, .22, x) * .55)[..., None], col(.14, .18, .18)); mix((sm(.62, .74, n3) * (1 - sm(.2, .36, V)) * .6)[..., None], col(.10, .12, .10))
    if id == 'barbon': mix((np.exp(-((V - .47) / .05)**2) * .55 * (1 - head))[..., None], col(.62, .10, .08)); mix((np.exp(-((V - .64) / .03)**2) * .30 * (1 - head))[..., None], col(.90, .66, .28)); mix((sm(.45, .75, n1) * .45 * (1 - sm(.6, .8, V)))[..., None], col(.86, .30, .22))
    if id == 'go':
        bars = sm(.52, .70, .5 + .5 * np.sin(x * 62 + 3.0 * n1 + 1.2 * np.sin(V * 9))) * (1 - sm(.55, .8, V)) * (1 - .4 * head); mix((bars * .58)[..., None], col(.08, .07, .04)); mix((sm(.56, .70, n2) * .5 * (1 - sm(.7, .9, V)))[..., None], col(.46, .42, .22)); mix(*blot(S['base'] - .012, .42, .016, .13, (.03, .03, .02), .8))
        mix((sm(.60, .72, noise(TW, BODY, 6, 77)) * .55 * head)[..., None], col(.62, .58, .34))
    if id == 'bisato': c = c * (.86 + .28 * n2)[..., None]; mix((sm(.40, .56, V + .06 * n1) * (1 - sm(.56, .66, V)) * .35)[..., None], col(.62, .52, .22))
    # the head: smooth, darker on the crown, the gill cover's sheen and its shadow, the mouth, the nostril
    zz = 1 - 2 * V; edge = S['gill'] - .085 * zz**2 + .016 * zz; d = x - edge; dark = .40 * np.exp(-((d - .004) / .0040)**2) + .16 * np.exp(-((d - .010) / .012)**2); d2 = x - (S['gill'] * .72 - .045 * zz**2); dark = dark + .13 * np.exp(-(d2 / .005)**2); dark = dark * sm(.18, .34, V) * (1 - sm(.93, 1, V)); mix(((.13 * np.exp(-((d + .030) / .024)**2)) * sm(.15, .3, V))[..., None], col(.93, .92, .86)); c = c * (1 - dark)[..., None]
    top = spline(S['top'], x[0]); bot = spline(S['bot'], x[0]); Z = (top + bot) / 2 + (top - bot) / 2 * np.cos(V * math.pi); mx, mz = S['mouth']; m0 = (S['top'][0][1] + S['bot'][0][1]) / 2; ml = m0 + (mz - m0) * np.clip(x / mx, 0, 1); inm = 1 - sm(mx * .94, mx * 1.04, x)
    c = c * (1 - .80 * np.exp(-((Z - ml) / .0030)**2) * inm)[..., None]; ex, ez, er = S['eye']; r = np.hypot(x - ex, Z - ez) / er; c = c * (1 - .55 * np.exp(-((r - 1.06) * 5.5)**2))[..., None]; c = c * (1 - .7 * np.exp(-(np.hypot(x - ex * .52, Z - (ez + er * .5)) / .0040)**2))[..., None]
    c = c * (.94 + .12 * n2)[..., None]; im[:BODY, :, :3] = np.clip(c, 0, 1); im[BODY:BODY + 8, :, :3] = im[BODY - 1:BODY, :, :3]
    # ---- the fins: rays that fork towards the edge, a thin skin between them, a frayed hem
    FC = dict(branzin=(.42, .45, .46), orada=(.46, .47, .46), volpina=(.40, .42, .40), bosega=(.46, .46, .42), anguela=(.66, .68, .60), barbon=(.88, .52, .36), go=(.30, .27, .16), bisato=(.30, .27, .14))[id]; NR = dict(d0=9, d1=13, a=12, v=6, p=16, tail=17); soft = {'d0': 0}
    if id == 'orada': NR['d0'] = 24
    if id == 'bisato': NR.update(d0=95, a=80)
    if id == 'go': NR.update(d0=6, d1=14)
    for nm, k in FINROW.items():
        x0, y0, W, H = finbox(k); s, t = np.meshgrid((np.arange(W) + .5) / W, 1 - (np.arange(H) + .5) / H); nr = NR[nm]; q = s * nr; spiny = nm == 'd0' and id != 'bisato'; wd = .13 if spiny else .15
        fr = np.abs(q % 1 - .5); ray = 1 - sm(wd * (1.1 - .5 * t), wd * (1.1 - .5 * t) + .10, np.abs((q % 1) - .5))
        if not spiny: spl = np.minimum(np.abs(fr - .22 * sm(.35, 1, t)), 1); ray = 1 - sm(.06, .16, spl); ray = ray * (.80 + .20 * (np.sin(t * 60) > -.6))
        N = fbm(W, H, 22, 40 + k); hem = 1 - .10 * N - .05 * np.abs(q % 1 - .5) * (2.4 if spiny else 1.2); a = (.42 + .50 * ray + .18 * (1 - t)) * (1 - sm(hem - .03, hem, t)); base = np.array(FC, 'f4')[None, None] * (.78 + .34 * ray + .12 * N)[..., None]
        if id == 'barbon' and nm in ('d0', 'd1'): st = sm(.3, .8, np.sin(t * 24)); base = base * (1 - .30 * st[..., None]) + np.array((.80, .20, .12), 'f4') * .30 * st[..., None]
        if id == 'go': st = sm(.2, .8, np.sin(t * 26 + s * 5)); base = base * (1 - .5 * st)[..., None]; base = base + (sm(.86, .96, t) * .25 * (nm in ('d0', 'd1')))[..., None] * np.array((.5, .30, .1), 'f4'); a = np.minimum(1, a + .15)
        if id == 'orada' and nm == 'd0': base = base * (1 - .35 * sm(.80, .95, t))[..., None]
        if id == 'orada' and nm == 'tail' or id == 'branzin' and nm == 'tail': base = base * (1 - .45 * sm(.72, .98, t))[..., None]
        im[y0:y0 + H, x0:x0 + W, :3] = np.clip(base, 0, 1); im[y0:y0 + H, x0:x0 + W, 3] = np.clip(a, 0, 1)
    eye(im, dict(branzin=((.80, .80, .72), 0), orada=((.86, .74, .42), 0), volpina=((.78, .74, .58), 0), bosega=((.80, .76, .60), 0), anguela=((.86, .87, .84), 0), barbon=((.86, .56, .40), 0), go=((.56, .46, .16), .1), bisato=((.70, .56, .22), 0))[id][0]); return im
def eye(im, iris, pupil=.46, slit=0):
    gx, gy, gw, gh = finbox(6); R = min(gw, gh) / 2 - 4; Y, X = np.mgrid[0:TH - gy, 0:gw + 6]; r = np.hypot((X - gw / 2) / R, (Y - R - 4) / R); an = np.arctan2(Y - R - 4, X - gw / 2)
    if slit: r2 = np.abs((Y - R - 4) / R - .16 * np.cos((X - gw / 2) / R * 7.5)) / .15 + sm(.55, .75, np.abs(X - gw / 2) / R) * 3; inp = 1 - sm(.8, 1.1, r2)
    else: inp = 1 - sm(pupil - .03, pupil + .03, r + .03 * np.cos(an))
    c = np.array(iris, 'f4')[None, None] * (.72 + .30 * sm(pupil, .85, r) + .10 * np.sin(an * 31) * .5)[..., None]; c = c * (1 - .75 * sm(.86, .99, r))[..., None]; ring = np.exp(-((r - pupil - .07) / .035)**2); c = c + (np.array((.95, .80, .40), 'f4') - c) * (.45 * ring * (slit == 0))[..., None]
    c = c * (1 - inp)[..., None] + .012 * inp[..., None]; im[gy:, gx:gx + gw + 6, :3] = np.clip(c, 0, 1)[:, :TW - gx]; im[gy:, gx:gx + gw + 6, 3] = 1

# ------------------------------------------------------------------ the flatfish: thin, both eyes on the right flank, a fringe of fin all round
FLAT = {
 'sfogio': dict(top=[(0, .010), (.01, .040), (.04, .082), (.10, .122), (.22, .154), (.40, .162), (.60, .134), (.78, .080), (.88, .036), (.90, .030)], bot=[(0, -.004), (.01, -.036), (.04, -.080), (.10, -.122), (.22, -.156), (.40, -.164), (.60, -.136), (.78, -.080), (.88, -.036), (.90, -.030)], thick=.030, eyes=((.082, .052, .0125), (.105, .012, .0125)), sc=95, base=.90, fringe=.040, d0=.03, a0=.13, tail=.10, gill=.175),
 'passera': dict(top=[(0, .006), (.02, .032), (.07, .066), (.16, .112), (.30, .160), (.44, .176), (.58, .146), (.70, .086), (.78, .046), (.83, .042)], bot=[(0, -.016), (.02, -.036), (.07, -.066), (.16, -.112), (.30, -.162), (.44, -.178), (.58, -.148), (.70, -.088), (.78, -.046), (.83, -.042)], thick=.034, eyes=((.070, .036, .0150), (.088, -.004, .0150)), sc=0, base=.83, fringe=.075, d0=.08, a0=.21, tail=.17, gill=.215),
}
def flatfish(id, S, lod):
    M = Mesh(); nr, ns = ((64, 28), (28, 14), (13, 8), (7, 6))[lod]; q = np.linspace(0, 1, nr); x = S['base'] * (q**1.35 * .6 + q * .4); x[0] = .0005; top = spline(S['top'], x); bot = spline(S['bot'], x); mid = (top + bot) / 2; hz = (top - bot) / 2
    body = sm(0, .09, x) * (1 - .82 * sm(.55, S['base'], x)); X = x[:, None]
    for s, half in ((-1, 0), (1, 1)):          # the coloured side is the right one (-y); the blind one is white
        a = np.linspace(0, math.pi, ns // 2 + 2)[None]; Z = mid[:, None] + hz[:, None] * np.cos(a); prof = np.abs(np.sin(a)) ** .62; Y = s * S['thick'] * body[:, None] * prof * (1.0 if s < 0 else .72) + s * .0015
        if lod < 2:
            zz = np.cos(a); d = X - (S['gill'] - .07 * zz**2); Y = Y + s * .0028 * (sm(-.07, -.003, d) - sm(-.003, .009, d)) * np.sin(a)
            Y = Y + s * .0020 * np.exp(-((Z - mid[:, None] - (.0 if id == 'sfogio' else .035 * np.exp(-((X - .20) / .06)**2))) / .006)**2) * sm(.2, .26, X)       # the ridge of the lateral line
        P = np.stack([.5 - np.broadcast_to(X, Y.shape), Y, Z], -1); U = np.stack([np.broadcast_to(X, Y.shape), np.broadcast_to(.004 + (a / math.pi) * (BODY / 2 - 6) / TH + half * BODY / 2 / TH, Y.shape)], -1)
        if s > 0: P = P[:, ::-1]; U = U[:, ::-1]
        M.grid(P, U, (.05, S['sc'] * .8, .10))
    gx, gy, gw, gh = finbox(6); R = min(gw, gh) / 2 - 4; euv = ((gx + gw / 2) / TW, (gy + R + 4) / TH, R / TW, R / TH)
    for ex, ez, er in S['eyes']:
        yy = float(np.interp(ex, x, body)) * S['thick']; M.ball((.5 - ex, -yy + er * .25, ez), er * 1.25, (0, -1, .1), (euv[0], euv[1], euv[2] * 1.5, euv[3] * 1.5), (0, 0, 0), (14, 10, 6, 5)[lod], (7, 4, 3, 2)[lod], .95)
    ni, nj = ((60, 5), (24, 3), (10, 2), (5, 2))[lod]; F_ = S['fringe']
    for k, (c, sg, x0) in enumerate(((S['top'], 1, S['d0']), (S['bot'], -1, S['a0']))):
        s = np.linspace(0, 1, ni); t = np.linspace(0, 1, nj); qx = x0 + (S['base'] - .02 - x0) * s; z = spline(c, qx); dz = np.gradient(z, qx); nx, nz = -dz * sg, np.ones_like(z); l = np.hypot(nx, nz); nx, nz = nx / l * sg * sg, nz / l; g = F_ * np.interp(s, [0, .1, .5, .85, 1], [.25, .62, 1, .62, .12])
        RA = np.stack([.5 - qx, 0 * qx, z - sg * .008], -1); RB = np.stack([.5 - (qx + nx * g + g * .35), .010 * np.sin(s * 40), z + sg * nz * g], -1); Q = RA[:, None] * (1 - t)[None, :, None] + RB[:, None] * t[None, :, None]; SS, TT = np.meshgrid(s, t, indexing='ij'); M.grid(Q, uvfin(k, SS, TT), (.05, 0, .8))
    s = np.linspace(0, 1, 2 * nj + 5); t = np.linspace(0, 1, nj + 1); hb = -spline(S['bot'], np.array(S['base'])); c = np.abs(1 - 2 * s); L = 1 - S['base']; RA = np.stack([.5 - S['base'] + .006 + 0 * s, 0 * s, hb * .96 * (1 - 2 * s)], -1); RB = np.stack([.5 - S['base'] - L * (1 - .28 * c**2.5), 0 * s, (hb + L * .42) * (1 - 2 * s)], -1); Q = RA[:, None] * (1 - t)[None, :, None] + RB[:, None] * t[None, :, None]; SS, TT = np.meshgrid(s, t, indexing='ij'); M.grid(Q, uvfin(5, SS, TT), (.05, 0, .8))
    # the one breast fin on the coloured side
    if lod < 3: s = np.linspace(0, 1, 6); t = np.linspace(0, 1, 3); px = S['gill'] + .012; y = -S['thick'] * 1.0; RA = np.stack([.5 - px + 0 * s, y + 0 * s, .014 * (1 - 2 * s) - .004], -1); RB = np.stack([.5 - px - .062 * (1 - .4 * np.abs(1 - 2 * s)), y - .010 + 0 * s, .028 * (1 - 2 * s) - .006], -1); Q = RA[:, None] * (1 - t)[None, :, None] + RB[:, None] * t[None, :, None]; SS, TT = np.meshgrid(s, t, indexing='ij'); M.grid(Q, uvfin(4, SS, TT), (.05, 0, .8))
    return M
def paintflat(id, S):
    im = np.zeros((TH, TW, 4), 'f4'); im[..., 3] = 1; h = BODY // 2; U, V = np.meshgrid((np.arange(TW) + .5) / TW, (np.arange(h) + .5) / h); n1 = fbm(TW, h, 60, 5); n2 = fbm(TW, h, 18, 8); n3 = noise(TW, h, 4, 30); c0 = np.array((.36, .27, .17) if id == 'sfogio' else (.30, .28, .17), 'f4')
    c = c0[None, None] * (.70 + .55 * n1 + .25 * (n2 - .5))[..., None]
    def mix(k, rgb): nonlocal c; c = c * (1 - k[..., None]) + np.array(rgb, 'f4') * k[..., None]
    if id == 'sfogio': mix(sm(.60, .72, n2) * .55, (.12, .08, .05)); mix(sm(.66, .74, fbm(TW, h, 30, 71)) * .35, (.58, .47, .32)); r = np.hypot(U - .60, V - .5); su = U * 95; sv = V * 34; fu = (su + .5 * (np.floor(sv) % 2)) % 1 - .5; fv = sv % 1 - .5; c = c * (1 - .20 * sm(.55, .85, np.hypot(fu + .3, fv)))[..., None]
    else:
        for k in range(26): a, b = rng.random(2); d = np.hypot((U - .14 - a * .62) / .016, (V - .12 - b * .76) / .048) + .5 * (n2 - .5); mix((1 - sm(.7, 1.2, d)) * .75, (.66, .38, .12) if k % 2 else (.12, .11, .07))
        mix(np.exp(-((V - .5 - .0) / .02)**2) * (n3 > .45) * .5, (.55, .50, .32)); mix(sm(.80, .86, noise(TW, h, 5, 90)) * (np.minimum(V, 1 - V) < .12) * .6, (.60, .54, .36))      # the rough bony bumps along the line and the fins' roots
    zz = 1 - 2 * V; d = U - (S['gill'] - .07 * zz**2); c = c * (1 - .5 * np.exp(-(d / .006)**2) * sm(.08, .2, V) * (1 - sm(.8, .92, V)))[..., None]; Z = (spline(S['top'], U[0]) + spline(S['bot'], U[0])) / 2 + (spline(S['top'], U[0]) - spline(S['bot'], U[0])) / 2 * np.cos(V * math.pi)
    c = c * (1 - .7 * np.exp(-((Z + .012 + .35 * U) / .004)**2) * (1 - sm(.045, .06, U)))[..., None]; c = c * (1 - .35 * np.exp(-((V - .5) / .010)**2) * sm(.2, .26, U))[..., None]
    for ex, ez, er in S['eyes']: r = np.hypot(U - ex, Z - ez) / er; c = c * (1 - .5 * np.exp(-((r - 1.25) * 4)**2))[..., None]
    im[:h, :, :3] = np.clip(c, 0, 1); w = np.array((.90, .87, .80), 'f4')[None, None] * (.90 + .14 * n1)[..., None]; w = w * (1 - .25 * np.exp(-(d / .006)**2))[..., None]; w[..., 0] += .04 * sm(.6, .75, n2); im[h:BODY, :, :3] = np.clip(w, 0, 1)
    for k, nr in ((0, 74), (1, 58), (4, 9), (5, 18)):
        x0, y0, W, H = finbox(k); s, t = np.meshgrid((np.arange(W) + .5) / W, 1 - (np.arange(H) + .5) / H); ray = 1 - sm(.10, .28, np.abs((s * nr) % 1 - .5)); N = fbm(W, H, 20, 60 + k); a = (.60 + .36 * ray + .2 * (1 - t)) * (1 - sm(.93, .99, t + .06 * N)); base = c0[None, None] * (.80 + .45 * ray + .5 * (N - .5))[..., None]
        if id == 'passera' and k < 2: base = base * (1 - .5 * sm(.3, .8, np.sin(s * 38)))[..., None]
        if id == 'sfogio' and k == 4: base = base * (1 - .85 * sm(.45, .7, t))[..., None]           # the black tip of the sole's breast fin
        im[y0:y0 + H, x0:x0 + W, :3] = np.clip(base, 0, 1); im[y0:y0 + H, x0:x0 + W, 3] = np.clip(a, 0, 1)
    eye(im, (.62, .52, .26), .42); return im

# ------------------------------------------------------------------ the cuttlefish, the mantis shrimp, the crab
def uvbox(x0, y0, x1, y1): return x0 / TW, x1 / TW, y0 / TH, y1 / TH
def sepa(lod):
    M = Mesh(); nr, ns = ((40, 32), (18, 16), (9, 10), (6, 6))[lod]; q = np.linspace(0, 1, nr); x = -.5 + .60 * q; w = .185 * np.sin(np.clip(q * 1.02 + .02, 0, 1)**.62 * math.pi * .62 + .12) ** .72; w[0] = .02; h = .072 * np.interp(q, [0, .1, .4, .8, 1], [.25, .62, 1, .92, .78]); a = np.linspace(0, 2 * math.pi, ns + 1)[None]
    Y = w[:, None] * np.sin(a); Z = h[:, None] * np.cos(a) * np.where(np.cos(a) > 0, 1.0, .72); lip = .03 * (np.cos(a) > 0) * np.cos(a) * sm(.86, 1, q)[:, None]; P = np.stack([x[:, None] + lip, Y, Z], -1); v = a / (2 * math.pi)          # back in the middle of the picture
    V = np.where(v < .5, .5 - v, 1.5 - v); V = np.abs(np.where(a <= math.pi, a / math.pi, 2 - a / math.pi)); U = np.stack([np.broadcast_to(q[:, None] * .62, Y.shape), np.broadcast_to(.004 + V * (BODY - 4) / TH, Y.shape)], -1); M.grid(P, U, (.05, 0, .12), wrap=True)
    c = np.zeros((2, ns + 1, 3)); c[0, :, 0] = x[-1] + lip[-1]; c[0, :, 1] = Y[-1]; c[0, :, 2] = Z[-1]; c[1] = (x[-1] - .02, 0, 0); M.grid(c, np.full((2, ns + 1, 2), (.60, .3)), (.0, 0, .1))
    # the skirt of fin: a wavy sheet along each side, joined behind
    ni, nj = ((70, 5), (30, 3), (12, 2), (6, 2))[lod]
    for s in (1, -1):
        u = np.linspace(0, 1, ni); t = np.linspace(0, 1, nj); W = np.interp(u, q, w); X = -.5 + .60 * u; g = .050 * np.interp(u, [0, .06, .5, .92, 1], [.8, 1, .95, .55, .05]); RA = np.stack([X, s * W * .97, 0 * u], -1); RB = np.stack([X - .03 * (1 - u)**3, s * (W + g), .016 * np.sin(u * 34 + s) * g / .05 - .004], -1); RB[0, 1] = s * .012; Q = RA[:, None] * (1 - t)[None, :, None] + RB[:, None] * t[None, :, None]; SS, TT = np.meshgrid(u, t, indexing='ij'); M.grid(Q, uvfin(0, SS, TT), (.05, 0, .7))
    # the head, its big eyes, the arms held together like a beak
    m = (18, 10, 6, 4)[lod]; t = np.linspace(0, 1, m); M.tube(np.stack([.085 + .125 * t, 0 * t, .004 - .012 * t], -1), .078 * np.interp(t, [0, .3, .7, 1], [.72, 1, .94, .62]), (.64, .78, .02, .56), (.05, 0, .1), (20, 12, 8, 6)[lod], .74)
    gx, gy, gw, gh = finbox(6); R = min(gw, gh) / 2 - 4; euv = ((gx + gw / 2) / TW, (gy + R + 4) / TH, R / TW, R / TH)
    for s in (1, -1): M.ball((.150, s * .052, .010), .030, (.15, s, .12), euv, (0, 0, 0), (16, 10, 6, 5)[lod], (7, 4, 3, 2)[lod], .95, .85)
    for k in range(8):
        s = 1 if k % 2 else -1; j = k // 2; u = np.linspace(0, 1, (14, 8, 5, 3)[lod]); an = (.35 + j * .62) ; y0 = s * .040 * math.sin(an + .2); z0 = .030 * math.cos(an) - .004; L = (.27, .29, .31, .34)[j]; pts = np.stack([.195 + L * u * .93, y0 * (1 - .15 * u + .55 * u * u) + s * .012 * np.sin(u * 5 + k), z0 * (1 - .4 * u) - .055 * u**1.6 * (1.1 - .2 * j)], -1); M.tube(pts, (.0205 if j == 3 else .0175) * (1 - u) ** .62 + .0016, (.64, .99, .02 + .06 * k, .08 + .06 * k), (.05, 0, .25), (10, 7, 5, 4)[lod], .72)
    return M
def paintsepa():
    im = np.zeros((TH, TW, 4), 'f4'); im[..., 3] = 1; U, V = np.meshgrid((np.arange(TW) + .5) / TW, (np.arange(BODY) + .5) / BODY); n1 = fbm(TW, BODY, 60, 2); n2 = fbm(TW, BODY, 16, 6); base = np.array((.42, .32, .22), 'f4')[None, None] * (.75 + .5 * n1)[..., None]; q = U / .62
    zebra = sm(.35, .75, np.sin(q * 46 + 5 * n1 + 2.2 * np.sin(V * 7))) * sm(.02, .12, V) * (1 - sm(.36, .50, V)); c = base * (1 - .62 * zebra)[..., None] + np.array((.86, .80, .68), 'f4') * (.42 * (1 - zebra) * sm(.03, .15, V) * (1 - sm(.34, .5, V)))[..., None]; w = sm(.46, .60, V); c = c * (1 - w)[..., None] + np.array((.90, .87, .82), 'f4') * (w * (.92 + .1 * n2))[..., None]; c = c * (1 - .35 * sm(.62, .74, noise(TW, BODY, 5, 14)) * (1 - w))[..., None]
    arm = U > .63; ca = np.array((.48, .38, .29), 'f4')[None, None] * (.70 + .6 * n2 + .22 * np.sin(U * 330))[..., None]; c = np.where(arm[..., None], ca, c); im[:BODY, :, :3] = np.clip(c, 0, 1); im[BODY:, :, :3] = .5
    x0, y0, W, H = finbox(0); s, t = np.meshgrid((np.arange(W) + .5) / W, 1 - (np.arange(H) + .5) / H); N = fbm(W, H, 16, 3); im[y0:y0 + H, x0:x0 + W, :3] = np.array((.74, .66, .56), 'f4') * (.75 + .4 * N)[..., None] + .30 * np.exp(-((t - .06) / .05)**2)[..., None]; im[y0:y0 + H, x0:x0 + W, 3] = np.clip(.82 - .40 * t, 0, 1); eye(im, (.50, .42, .30), .5, 1); return im
def canocia(lod):
    M = Mesh(); sg = (22, 14, 8, 6)[lod]; A = (.12, 0, .35); a = np.linspace(0, 2 * math.pi, sg + 1)[None]
    def plate(x0, x1, w0, w1, h0, h1, u0, u1, n, lap=.006):
        """a ring of the shell: broad, arched above, flat below, its hem lifted over the next one"""
        t = np.linspace(0, 1, n); x = x0 + (x1 - x0) * t; w = w0 + (w1 - w0) * t; h = h0 + (h1 - h0) * t; r = 1 + lap / .05 * sm(.72, 1, 1 - t) * .6; Y = w[:, None] * np.sin(a) * r[:, None]; Z = np.where(np.cos(a) > 0, h[:, None] * np.cos(a) * r[:, None], h[:, None] * .42 * np.cos(a)); P = np.stack([np.broadcast_to(x[:, None], Y.shape), Y, Z], -1); V = np.where(a <= math.pi, a / math.pi, 2 - a / math.pi); U = np.stack([np.broadcast_to((u0 + (u1 - u0) * t)[:, None], Y.shape), np.broadcast_to(.004 + V * (BODY - 4) / TH, Y.shape)], -1); M.grid(P, U, A, wrap=True)
    n = (6, 4, 2, 2)[lod]; x = -.350; E = [(-.350, .070, .034)]
    seg = [(.066, .072, .036)] * 1 + [(.066, .075, .037), (.066, .076, .038), (.066, .075, .038), (.062, .072, .037), (.052, .066, .036), (.040, .060, .034), (.034, .055, .033), (.030, .050, .031)]
    for i, (L, w, h) in enumerate(seg): u = (x + .5); plate(x, x + L + .008, w, w * .97, h, h * .97, u, u + L, n); x += L
    plate(x - .004, x + .130, .046, .026, .031, .020, x + .5, x + .63, n + 2, .002); hx = x + .130       # the carapace, narrower forward
    # the tail: the telson with its two dark eyespots, the fans at its sides
    m = (9, 6, 4, 3)[lod]; s, t = np.meshgrid(np.linspace(0, 1, m), np.linspace(-1, 1, m + 2), indexing='ij'); W = .066 * np.interp(s[:, 0], [0, .3, .8, 1], [.92, 1, .86, .55]); Z = .024 * (1 - t**2) * (1 - .6 * s) + .010 * np.exp(-(t / .12)**2) * (1 - s)
    P = np.stack([-.350 - .118 * s + .010 * np.abs(np.sin(t * 9)) * (s > .95), W[:, None] * t, Z], -1); x0, y0, w0, h0 = finbox(0); U = np.stack([(x0 + 2 + (t + 1) / 2 * (w0 - 4)) / TW, (y0 + 2 + s * (h0 - 4)) / TH], -1); M.grid(P, U, (.12, 0, .3)); P2 = P.copy(); P2[..., 2] = -.012 * (1 - t**2); M.grid(P2[:, ::-1], U[:, ::-1], (.12, 0, .3))
    for k in (1, -1):
        for (dx, dy, L, wd, z) in ((-.02, .062, .115, .020, .004), (-.03, .085, .092, .017, -.002)): u = np.linspace(0, 1, (8, 5, 3, 3)[lod]); M.tube(np.stack([-.335 + dx * u - L * u, k * (.050 + (dy - .050 + .022) * u), z + 0 * u], -1), wd * np.interp(u, [0, .5, 1], [.55, 1, .25]), uvbox(*(lambda b: (b[0] + 4, b[1] + 4, b[0] + b[2] - 4, b[1] + b[3] - 4))(finbox(1))), (.10, 0, .5), (8, 6, 4, 4)[lod], .28)
        # the claws: folded under the head like a mantis', a comb of six teeth
        u = np.linspace(0, 1, (8, 5, 3, 3)[lod]); lb = uvbox(*(lambda b: (b[0] + 4, b[1] + 4, b[0] + b[2] - 4, b[1] + b[3] - 4))(finbox(2))); M.tube(np.stack([.165 + .150 * u, k * (.018 + .064 * u), -.012 - .010 * u], -1), .0125 + .004 * np.sin(u * 3), lb, A, (8, 6, 4, 4)[lod], .7); M.tube(np.stack([.318 - .135 * u, k * (.084 + .008 * u), -.018 + .006 * u], -1), .0155 * np.interp(u, [0, .5, 1], [.8, 1, .5]), lb, A, (8, 6, 4, 4)[lod], .45)
        M.tube(np.stack([.190 + .128 * u, k * (.104 + .006 * np.sin(u * 3)), -.018 + 0 * u], -1), .0075 * np.interp(u, [0, .4, 1], [.35, 1, .9]), lb, A, (6, 5, 4, 4)[lod], .7)
        if lod < 2:
            for j in range(6): v = np.linspace(0, 1, 3); bx = .200 + .017 * j; M.tube(np.stack([bx - .004 * v, k * (.102 - .018 * v), -.018 + 0 * v], -1), .0026 * (1 - v) + .0004, lb, A, 5)
        # the walking legs and the swimming ones under the tail, the eyes on their stalks, the feelers
        if lod < 3:
            for j in range(3): M.tube(np.stack([.115 - .040 * j - .01 * u, k * (.045 + .070 * u), -.010 - .050 * np.sin(u * 2.2)], -1), .0052 * (1 - .5 * u), lb, A, (6, 5, 4)[lod])
            for j in range(5): M.tube(np.stack([-.035 - .064 * j - .012 * u, k * (.030 + .026 * u), -.014 - .024 * u], -1), .0130 * np.interp(u, [0, .5, 1], [.6, 1, .5]), lb, (.05, 0, .6), (6, 5, 4)[lod], .3)
            v = np.linspace(0, 1, (12, 7, 4)[lod]); M.tube(np.stack([hx - .01 + .150 * v, k * (.012 + .075 * v**1.3), .012 + .030 * np.sin(v * 2.4)], -1), .0026 * (1 - .75 * v) + .0004, lb, A, 5); M.tube(np.stack([hx - .01 + .110 * v, k * (.018 + .110 * v), .004 - .015 * v], -1), .0030 * (1 - .7 * v) + .0004, lb, A, 5)
            M.tube(np.stack([hx - .02 + .055 * v, k * (.010 + .020 * v), .004 - .004 * v], -1), .016 * np.interp(v, [0, .3, .8, 1], [.6, 1, .9, .3]), uvbox(*(lambda b: (b[0] + 4, b[1] + 4, b[0] + b[2] - 4, b[1] + b[3] - 4))(finbox(1))), (.1, 0, .5), 7, .25)
        gx, gy, gw, gh = finbox(6); R = min(gw, gh) / 2 - 4; M.tube([[hx - .012, k * .008, .014], [hx + .010, k * .013, .018], [hx + .022, k * .017, .020]], [.005, .0045, .005], lb, A, (6, 5, 4, 4)[lod]); M.ball((hx + .026, k * .019, .021), .0125, (1, k * .5, .2), ((gx + gw / 2) / TW, (gy + R + 4) / TH, R / TW, R / TH), (0, 0, 0), (10, 7, 5, 4)[lod], (6, 4, 3, 2)[lod], 1.0)
    return M
def paintcanocia():
    im = np.zeros((TH, TW, 4), 'f4'); im[..., 3] = 1; U, V = np.meshgrid((np.arange(TW) + .5) / TW, (np.arange(BODY) + .5) / BODY); n1 = fbm(TW, BODY, 50, 12); n2 = fbm(TW, BODY, 10, 16); base = np.array((.74, .62, .50), 'f4')[None, None] * (.80 + .3 * n1 + .16 * (n2 - .5))[..., None]; base = base + (np.array((.90, .84, .76), 'f4') - base) * (sm(.42, .6, V) * .8)[..., None]
    edges = [-.350, -.284, -.218, -.152, -.086, -.024, .028, .068, .102, .132]
    for e in edges: d = U - (e + .5); base = base * (1 - .42 * np.exp(-((d - .003) / .0035)**2))[..., None] + (np.array((.62, .36, .26), 'f4') * (.40 * np.exp(-((d - .010) / .005)**2) * (1 - sm(.35, .5, V)))[..., None])
    for r in (.10, .22, .34): base = base * (1 - .24 * np.exp(-((V - r) / .008)**2) * (U < .60))[..., None]           # the keels along the back
    base = base * (1 - .5 * sm(.66, .78, noise(TW, BODY, 5, 33)) * (1 - sm(.4, .5, V)) * .6)[..., None]; im[:BODY, :, :3] = np.clip(base, 0, 1); im[BODY:, :, :3] = np.array((.78, .66, .54), 'f4')
    x0, y0, W, H = finbox(0); s, t = np.meshgrid((np.arange(W) + .5) / W * 2 - 1, (np.arange(H) + .5) / H); c = np.array((.76, .62, .48), 'f4') * (.82 + .3 * fbm(W, H, 20, 5))[..., None]
    for k in (-1, 1): r = np.hypot((s - k * .40) / .20, (t - .30) / .13); c = c * (1 - (1 - sm(.85, 1.05, r)))[..., None] + np.array((.24, .07, .05), 'f4') * (1 - sm(.85, 1.05, r))[..., None]; c = c + (np.array((.96, .93, .86), 'f4') - c) * (np.exp(-((r - 1.18) / .12)**2) * .9)[..., None]
    c = c * (1 - .35 * np.exp(-(s / .05)**2))[..., None]; im[y0:y0 + H, x0:x0 + W, :3] = np.clip(c, 0, 1); x0, y0, W, H = finbox(1); s, t = np.meshgrid((np.arange(W) + .5) / W, (np.arange(H) + .5) / H); im[y0:y0 + H, x0:x0 + W, :3] = np.clip(np.array((.80, .70, .56), 'f4') * (.8 + .3 * np.sin(t * 60)[..., None] * .4) - .45 * sm(.70, .85, s)[..., None] * np.array((.2, .5, .5), 'f4'), 0, 1); im[y0:y0 + H, x0:x0 + W, 3] = .80
    eye(im, (.30, .46, .34), .30); return im
def moeca(lod):
    M = Mesh(); A = (.10, 0, .05); ns = (96, 40, 14, 8)[lod]; nr = (14, 8, 5, 3)[lod]; a = np.linspace(0, 2 * math.pi, ns + 1)
    # the shell from above: a fan, broadest a third back, five teeth each side of the brow
    def rim(a):
        f = np.cos(a); s = np.sin(a); x = np.where(f > 0, .30 * np.abs(f) ** .80, -.32 * np.abs(f) ** .95); y = .385 * np.sign(s) * np.abs(s) ** np.where(f > 0, .78, 1.05) * (1 - .30 * sm(.1, 1, -f)); th = np.abs(np.arctan2(s, f)); k = (th > .42) & (th < 1.62); r = 1 + np.where(k, .085 * (1 - ((th - .42) / .24 % 1)) - .030, 0) * (lod < 2) + np.where(th < .30, .022 * np.cos(th * 21), 0) * (lod < 2); return x * r, y * r
    rx, ry = rim(a); u = np.linspace(0, 1, nr)[:, None]; bump = 0
    for up in (1, -1):
        P = np.stack([u * rx[None] + .02 * (1 - u), u * ry[None], up * (.092 if up > 0 else .060) * (1 - u**2.3) ** .72 + 0 * rx[None]], -1)
        if up > 0 and lod < 2:
            X, Y = P[..., 0], P[..., 1]; P[..., 2] += .012 * (np.exp(-((Y / .13)**2 + ((X - .10) / .11)**2)) - .9 * np.exp(-((np.abs(Y) - .14 - .1 * X) / .022)**2) * (np.abs(X) < .2)) * (1 - u**4) - .010 * np.exp(-((X + .02 + .3 * np.abs(Y)) / .02)**2) * (np.abs(Y) < .14)
        h = 0 if up > 0 else 1; U = np.stack([(.25 + P[..., 0] * .60), .004 + (.5 + P[..., 1] * 1.15) * (BODY - 8) / TH], -1); U[..., 0] += h * .5; M.grid(P if up > 0 else P[:, ::-1], U if up > 0 else U[:, ::-1], A, wrap=True)
    lb = lambda k: uvbox(*(lambda b: (b[0] + 4, b[1] + 4, b[0] + b[2] - 4, b[1] + b[3] - 4))(finbox(k))); g = (9, 7, 5, 4)[lod]
    def limb(pts, r, k=1, flat=.62): # joints: each piece swells and thins again
        p = np.array(pts, float); n = (0, 1, 2, 3)[lod]
        for i in range(len(p) - 1): u = np.array(([0, .02, .05, .15, .4, .7, .95, .98, 1], [0, .05, .2, .6, .95, 1], [0, .15, .85, 1], [.05, .95])[n]); M.tube(p[i] + (p[i + 1] - p[i]) * u[:, None], np.interp(u, [0, .04, .15, .6, .96, 1], [0, .66, 1, .95, .72, 0]) * np.interp(u, [0, 1], [r[i], r[i + 1]]), lb(k), A, g, flat)
    for s in (1, -1):
        for j, (ax, dx, L) in enumerate(((.12, .30, 1.0), (.02, .10, 1.06), (-.08, -.14, 1.0), (-.17, -.34, .82))): limb([(ax, s * .27, -.01), (ax + dx * .42, s * (.27 + .20 * L), .075), (ax + dx * .85, s * (.27 + .33 * L), .010), (ax + dx * 1.22, s * (.27 + .40 * L), -.105)], (.034, .032, .024, .006))
        # the claws, the left a little stouter
        q = 1.12 if s > 0 else 1.0; limb([(.17, s * .24, -.02), (.25, s * .37, .015), (.36, s * .40, .0)], (.040, .052, .050), 2, .8); u = np.linspace(0, 1, (10, 6, 4, 3)[lod]); M.tube(np.stack([.36 + .150 * u, s * (.40 - .115 * u), 0 * u], -1), .066 * q * np.interp(u, [0, .02, .2, .6, .97, 1], [0, .55, 1, .95, .66, 0]), lb(2), A, (12, 8, 6, 5)[lod], .66)
        for d, r in ((.026, .030), (-.024, .026)): M.tube(np.stack([.50 + .120 * u, s * (.292 - .105 * u - d * np.cos(u * 1.35) * (1 + .3 * np.sin(u * 3))), 0 * u], -1), r * q * (1 - .80 * u), lb(3), A, (8, 6, 5, 4)[lod], .8)
        gx, gy, gw, gh = finbox(6); R = min(gw, gh) / 2 - 4; M.tube([[.27, s * .095, .030], [.30, s * .100, .048]], [.014, .013], lb(2), A, (8, 6, 4, 4)[lod]); M.ball((.305, s * .101, .052), .0185, (.6, s * .2, .7), ((gx + gw / 2) / TW, (gy + R + 4) / TH, R / TW, R / TH), (0, 0, 0), (10, 7, 5, 4)[lod], (6, 4, 3, 2)[lod], 1.0)
    # its breadth is what is measured: length 1 is the legs' span fore and aft here, so scale to the shell
    return M
def paintmoeca():
    im = np.zeros((TH, TW, 4), 'f4'); im[..., 3] = 1; U, V = np.meshgrid((np.arange(TW) + .5) / TW, (np.arange(BODY) + .5) / BODY); n1 = fbm(TW, BODY, 44, 4); n2 = fbm(TW, BODY, 9, 7); c = np.array((.24, .29, .16), 'f4')[None, None] * (.55 + .9 * n1)[..., None]; k = sm(.60, .72, n2)[..., None]; c = c * (1 - .55 * k) + np.array((.58, .54, .32), 'f4') * .55 * k; k = sm(.70, .80, noise(TW, BODY, 4, 55))[..., None]; c = c * (1 - .6 * k) + np.array((.09, .10, .06), 'f4') * .6 * k
    X = (U - .25) / .6; Y = (V - .5) / 1.15; g = np.exp(-((np.abs(Y) - .13 - .1 * X) / .016)**2) * (np.abs(X) < .2) + np.exp(-((X + .02 + .3 * np.abs(Y)) / .013)**2) * (np.abs(Y) < .14); c = c * (1 - .45 * g)[..., None]; b = np.array((.80, .76, .58), 'f4')[None, None] * (.85 + .3 * n1)[..., None]; c = np.where((U > .5)[..., None], b, c); im[:BODY, :, :3] = np.clip(c, 0, 1); im[BODY:, :, :3] = .3
    for k, rgb in ((1, (.36, .38, .20)), (2, (.34, .38, .20)), (3, (.52, .46, .28))): x0, y0, W, H = finbox(k); s, t = np.meshgrid((np.arange(W) + .5) / W, (np.arange(H) + .5) / H); N = fbm(W, H, 14, k * 7); q = np.array(rgb, 'f4') * (.62 + .75 * N)[..., None]; q = q * (1 - .5 * sm(.62, .74, noise(W, H, 5, k)))[..., None]; q = q + (np.array((.74, .50, .26), 'f4') - q) * (sm(.80, 1, s) * .45 + .3 * (1 - sm(0, .10, s)))[..., None]; im[y0:y0 + H, x0:x0 + W, :3] = np.clip(q, 0, 1)
    eye(im, (.10, .10, .08), .5); return im

ALL = list(F) + list(FLAT) + ['sepa', 'canocia', 'moeca']
def make(id, lod): return bodyfish(id, F[id], lod) if id in F else flatfish(id, FLAT[id], lod) if id in FLAT else dict(sepa=sepa, canocia=canocia, moeca=moeca)[id](lod)
if __name__ == '__main__':
    ids = sys.argv[2].split(',') if len(sys.argv) > 2 and sys.argv[2] != 'all' else ALL
    for id in ids:
        im = paint(id, F[id]) if id in F else paintflat(id, FLAT[id]) if id in FLAT else dict(sepa=paintsepa, canocia=paintcanocia, moeca=paintmoeca)[id]()
        q = (np.clip(im, 0, 1) * 255 + .5).astype('u1'); Image.fromarray(q, 'RGBA').save(f'{OUT}/{id}.webp', quality=88, method=6, exact=True); print(id, [make(id, l).save(f'{OUT}/{id}_{l}.mesh') for l in range(4)], os.path.getsize(f'{OUT}/{id}.webp'))
