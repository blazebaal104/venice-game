"""The fifteen classic boats of boats.py, made again to a much higher standard: fair hulls with a proper stem, paint
bands that follow the sheer without steps, an inside (skin, ribs, sole, seats, decks, fittings) and distance versions
that are not empty shells; and the parts they share (outboards, wheel console, engine box, covers).

Lengths, beams, sheers and every attach point stay those of boats.py, so the catalogue's variants, the moorings, the
traffic and the collisions are the same boats as before. Only the plates, fenders and lines are set again on the new sides.
Run: python3 classic.py [boats assets dir] [name,name...]      (writes only its own meshes and catalog.txt's part places)
"""
import math, os, random, sys
if __name__ == '__main__': _ARGS = sys.argv[1:]; sys.argv = sys.argv[:1]
import boats as B
from boats import (Hull, Mesh, SA, SB, SC, SD, SE, SF, STEEL, CHROME, BLACK, RUBBER, GLASS, BRASS, ROPE, TEAK, WHITE, col, wood,
                   sub, add, mul, cross, dot, norm, lerp, sstep, stations)
import fleet50 as F

OAK = wood(0.50, 0.36, 0.21); LARCH = wood(0.66, 0.50, 0.31); WALNUT = wood(0.24, 0.14, 0.08); MAHOG = wood(0.40, 0.17, 0.08)
SPRUCE = wood(0.74, 0.59, 0.39); DECKGREY = col(0.33, 0.32, 0.30, 0.08); DARK = col(0.05, 0.05, 0.055, 0.3); INOX = col(0.72, 0.74, 0.76, 0.92)
GREYP = col(0.45, 0.46, 0.47, 0.25); LAMP = col(0.95, 0.94, 0.88, 0.9); RED = col(0.75, 0.05, 0.04, 0.8); GREEN = col(0.04, 0.55, 0.14, 0.8)

class Fair(Hull):
    """kind 'flat' | 'round' | 'v'. pe: how pointed the plan is at the bow (0.5 = round, 0.9 = fine); fore/aft: where the
    keel starts to climb and how sharply (the stem's curve)"""
    def __init__(self, L, B_, D, T, kind, ends=('point', 'transom'), rise=(0.25, 0.08), sw=0.8, fine=2.0, pe=0.72, fore=(0.62, 2.6),
                 aft=(0.62, 2.2), flare=0.15, curve=0.0, fine_s=None, pe_s=None):
        Hull.__init__(self, L, B_, D, T, kind, ends, rise, sw, fine, 0.18, curve, flare)
        self.pe, self.fore, self.aft = pe, fore, aft; self.fine_s = fine_s or fine; self.pe_s = pe_s or pe
        self.tc = {'flat': 0.34, 'v': 0.34, 'round': None}[kind]
    def hb(self, f):
        a = min(abs(f), 1.0)
        if f >= 0: return self.B / 2 * max(0.0, 1 - a ** self.fine) ** self.pe
        if self.ends[1] == 'point': return self.B / 2 * max(0.0, 1 - a ** self.fine_s) ** self.pe_s
        return self.B / 2 * (1 - (1 - self.sw) * a ** 2.5)
    def zk(self, f):
        z = -self.T
        def climb(e, a):               # a slope, and as much of a quarter circle (upright at the very end) as e[2] says
            u = min(1.0, (a - e[0]) / (1 - e[0])); k = e[2] if len(e) > 2 else 0.0; return lerp(u ** e[1], 1 - math.sqrt(max(0.0, 1 - u ** 3)), k)
        if f > self.fore[0]: z = lerp(z, self.zs(f), climb(self.fore, f))
        elif self.ends[1] == 'point' and -f > self.aft[0]: z = lerp(z, self.zs(f), climb(self.aft, -f))
        elif self.ends[1] != 'point' and f < 0: z = -self.T * (1 - 0.3 * f * f)
        return z
    def section(self, f, t):
        hb, zs, zk = self.hb(f), self.zs(f), self.zk(f); a = max(f, 0.0)
        if self.sec == 'round':
            y = hb * math.sin(t * math.pi / 2) ** 0.8; z = zk + (zs - zk) * (1 - math.cos(t * math.pi / 2) ** 1.3)
            y *= lerp(1 - 0.35 * a ** 2, 1.0, t)
        elif self.sec == 'flat':
            tc = self.tc; yb = hb * (1 - self.flare) * (1 - 0.3 * abs(f) ** 3)
            if t < tc: y = yb * t / tc; z = zk
            else: u = (t - tc) / (1 - tc); y = lerp(yb, hb, u ** 0.85); z = lerp(zk, zs, u)
        else:
            tc = self.tc; zc = zk + (zs - zk) * lerp(0.28, 0.42, a ** 2); yc = hb * lerp(0.9, 0.55, a ** 1.6)
            if t < tc: y = yc * t / tc; z = lerp(zk, zc, (t / tc) ** 1.05)
            else: u = (t - tc) / (1 - tc); y = lerp(yc, hb, u ** lerp(0.8, 1.25, a)); z = lerp(zc, zs, u)
        return (self.L / 2 * f, y, z)
    def t_at(self, f, z):
        """the girth where the side reaches height z (0 when the keel is already above it)"""
        lo, hi = 0.0, 1.0
        if self.sec == 'flat' and self.zk(f) < z: lo = self.tc
        if self.section(f, lo)[2] >= z: return 0.0
        for _ in range(22):
            m = (lo + hi) / 2
            if self.section(f, m)[2] < z: lo = m
            else: hi = m
        return hi
    def y_at(self, f, z): return self.section(f, self.t_at(f, z))[1]
    def pt(self, f, t, side, dy=0.0, dz=0.0):
        x, y, z = self.section(f, t); return (x, side * max(y + dy, 0.0) + self.yoff(f), z + dz)

def normal(h, f, t, side, up):
    e = 2e-3; f = max(-0.995, min(0.995, f))
    t0, t1 = (t, min(t + e, 1)) if up else (max(t - e, 0), t)
    if t1 - t0 < e * 0.5: t0, t1 = max(t1 - e, 0), min(t0 + e, 1)
    n = cross(sub(h.section(f, t1), h.section(f, t0)), sub(h.section(f + e, t), h.section(f - e, t)))
    n = norm(n) if dot(n, n) > 1e-16 else (0.0, 1.0, 0.0)
    if n[1] < 0: n = mul(n, -1)
    return (n[0], side * n[1], n[2])

def cut(poly, g):
    """a polygon of (p, n, zr) split where g crosses zero: (below, above)"""
    lo, hi = [], []; k = len(poly)
    for i in range(k):
        a, b = poly[i], poly[(i + 1) % k]; ga, gb = g(a), g(b)
        (lo if ga < 0 else hi).append(a)
        if (ga < 0) != (gb < 0):
            u = ga / (ga - gb); q = tuple(tuple(lerp(x, y, u) for x, y in zip(a[j], b[j])) for j in (0, 1)) + (lerp(a[2], b[2], u),)
            lo.append(q); hi.append(q)
    return lo, hi

def fan(m, poly, at):
    for i in range(1, len(poly) - 1):
        a, b, c = poly[0], poly[i], poly[i + 1]
        fn = cross(sub(b[0], a[0]), sub(c[0], a[0]))
        if dot(fn, fn) < 1e-13: continue
        if dot(fn, a[1]) < 0: b, c = c, b
        for v in (a, b, c): m.vert(v[0], norm(v[1]), (0, 0), at)

def shell(m, h, ns=34, nt=7, stripe=(-0.14, -0.05), top=None, water=0.035, transom=None, bottom=None):
    """the outside: bottom up to the water line, topsides, a band along the sheer (stripe, metres below it) and, above
    the band, `top`; the bands are cut exactly, so they never step"""
    fs = stations(ns); tc = h.tc
    ts = [i / (nt + 1) for i in range(nt + 2)] if tc is None else [0.0, tc] + [tc + (1 - tc) * (i + 1) / nt for i in range(nt)]
    def paint(poly):
        lo, hi = cut(poly, lambda v: v[0][2] - water)
        if len(lo) > 2: fan(m, lo, bottom or SD())
        if len(hi) < 3: return
        if not stripe: fan(m, hi, SA(0.7)); return
        lo, hi = cut(hi, lambda v: v[2] - stripe[0])
        if len(lo) > 2: fan(m, lo, SA(0.7))
        if len(hi) < 3: return
        lo, hi = cut(hi, lambda v: v[2] - stripe[1])
        if len(lo) > 2: fan(m, lo, SB(0.7))
        if len(hi) > 2: fan(m, hi, top or SA(0.7))
    for side in (1, -1):
        for i in range(ns - 1):
            for j in range(len(ts) - 1):
                q = []
                for f, t, up in ((fs[i], ts[j], True), (fs[i + 1], ts[j], True), (fs[i + 1], ts[j + 1], False), (fs[i], ts[j + 1], False)):
                    p = h.pt(f, t, side); q.append((p, normal(h, f, t, side, up), p[2] - h.zs(f)))
                paint(q)
    if h.ends[1] == 'transom':
        n = (-1.0, 0.0, 0.0); ring = [h.pt(-1, t, 1) for t in ts] + [h.pt(-1, t, -1) for t in reversed(ts)]
        c = (ring[0][0], h.yoff(-1), 0.3 * h.zs(-1))
        for a, b in zip(ring[:-1], ring[1:]):
            p = [(c, n, c[2] - h.zs(-1)), (a, n, a[2] - h.zs(-1)), (b, n, b[2] - h.zs(-1))]
            if transom:
                lo, hi = cut(p, lambda v: v[0][2] - water)
                if len(lo) > 2: fan(m, lo, bottom or SD())
                if len(hi) > 2: fan(m, hi, transom)
            else: paint(p)

def inside(m, h, sole, at, th=0.035, ns=30, nt=4, f0=-1.0, f1=1.0, transom=True):
    """the inner skin from the sole up to the sheer"""
    fs = [max(f0, min(f1, f)) for f in stations(ns)]
    def Q(f, k, side):
        t0 = h.t_at(f, sole - 0.03); t = lerp(t0, 1.0, k / nt); return h.pt(f, t, side, -th, 0.03 * (1 - k / nt) if t0 < 0.5 else 0.0), mul(normal(h, f, t, side, k < nt), -1)
    for side in (1, -1):
        for a, b in zip(fs[:-1], fs[1:]):
            if b - a < 1e-6: continue
            for k in range(nt):
                q = [Q(a, k, side), Q(b, k, side), Q(b, k + 1, side), Q(a, k + 1, side)]
                m.squad([v[0] for v in q], [v[1] for v in q], at)
    if transom and h.ends[1] == 'transom' and f0 <= -1:
        ring = [add(Q(-1, k, 1)[0], (th, 0, 0)) for k in range(nt + 1)] + [add(Q(-1, k, -1)[0], (th, 0, 0)) for k in reversed(range(nt + 1))]
        c = (ring[0][0], h.yoff(-1), (sole + h.zs(-1)) / 2)
        for a, b in zip(ring[:-1], ring[1:]): m.tri(c, a, b, at)
        m.tri(c, ring[-1], ring[0], at)

def width(h, f, z, inset): return max(h.y_at(f, z) - inset, 0.0) if h.zk(f) < z else 0.0

def planks(m, h, z, f0, f1, at, inset=0.03, n=20, seams=0, seam=DARK):
    """the sole: flat, meeting the skin; seams: dark joints between the boards"""
    fs = [lerp(f0, f1, i / n) for i in range(n + 1)]
    for a, b in zip(fs[:-1], fs[1:]):
        wa, wb = width(h, a, z, inset), width(h, b, z, inset)
        if wa + wb <= 0: continue
        xa, xb = h.L / 2 * a, h.L / 2 * b
        m.quad((xa, -wa + h.yoff(a), z), (xb, -wb + h.yoff(b), z), (xb, wb + h.yoff(b), z), (xa, wa + h.yoff(a), z), at)
    if seams:
        wm = max(width(h, f, z, inset) for f in fs)
        for k in range(-seams, seams + 1):
            y = wm * k / (seams + 0.6); ok = [f for f in fs if width(h, f, z, inset) > abs(y) + 0.03]
            if len(ok) < 2: continue
            a, b = ok[0], ok[-1]; mid = (a + b) / 2
            for p, q in ((a, mid), (mid, b)):
                m.quad((h.L / 2 * p, y - 0.006 + h.yoff(p), z + 0.004), (h.L / 2 * q, y - 0.006 + h.yoff(q), z + 0.004),
                       (h.L / 2 * q, y + 0.006 + h.yoff(q), z + 0.004), (h.L / 2 * p, y + 0.006 + h.yoff(p), z + 0.004), seam)

def rail(m, h, prof, at, f0=-1.0, f1=1.0, n=30, t=1.0, z=None, sides=(1, -1)):
    """a wooden or rubber strip along the hull at girth t (or at height z): prof = its section, (out, up) points in order"""
    fs = [lerp(f0, f1, (1 - math.cos(math.pi * i / n)) / 2) for i in range(n + 1)]
    for s in sides:
        rows = []
        for f in fs:
            tt = t if z is None else h.t_at(f, z)
            rows.append([h.pt(f, tt, s, o, u) for o, u in prof])
        for a, b in zip(rows[:-1], rows[1:]):
            for k in range(len(prof)):
                k2 = (k + 1) % len(prof); m.quad(a[k], b[k], b[k2], a[k2], at)
        for r in (rows[0], rows[-1]):
            for k in range(1, len(prof) - 1): m.tri(r[0], r[k], r[k + 1], at)

def cap(m, h, at, w=0.07, out=0.018, thick=0.03, **k): rail(m, h, [(out, -0.004), (out - 0.008, thick), (-w + 0.008, thick), (-w, -0.004)], at, **k)

def ribs(m, h, sole, at, every=0.42, f0=-0.86, f1=0.8, w=0.036, d=0.03, th=0.035, seg=4):
    n = max(2, int((f1 - f0) * h.L / 2 / every))
    for i in range(n + 1):
        f = lerp(f0, f1, i / n); t0 = h.t_at(f, sole - 0.02); df = w / h.L
        for s in (1, -1):
            r = []
            for k in range(seg + 1):
                t = lerp(t0, 0.985, k / seg); r.append((h.pt(f - df, t, s, -th), h.pt(f - df, t, s, -th - d), h.pt(f + df, t, s, -th - d), h.pt(f + df, t, s, -th)))
            for a, b in zip(r[:-1], r[1:]):
                for j in range(3): m.quad(a[j], a[j + 1], b[j + 1], b[j], at)

def soft(m, c, hh, at, r=0.03, yaw=0.0, pitch=0.0, bottom=False):
    """a box with rounded edges (cushions, seats, lockers): c centre, hh half sizes"""
    r = min(r, min(hh) * 0.95); cy, sy, cp, sp = math.cos(yaw), math.sin(yaw), math.cos(pitch), math.sin(pitch)
    def R(p):
        x, y, z = p; x, z = x * cp + z * sp, -x * sp + z * cp; return (x * cy - y * sy, x * sy + y * cy, z)
    # every corner has three points, one on each face
    def V(sx, sy_, sz, ax):
        q = [sx * (hh[0] - r), sy_ * (hh[1] - r), sz * (hh[2] - r)]; q[ax] = (sx, sy_, sz)[ax] * hh[ax]
        n = [0.0, 0.0, 0.0]; n[ax] = float((sx, sy_, sz)[ax]); return add(c, R(q)), R(n)
    S = (1, -1)
    def Q(*vs): m.squad([v[0] for v in vs], [v[1] for v in vs], at)
    for s in S:
        Q(V(s, 1, 1, 0), V(s, 1, -1, 0), V(s, -1, -1, 0), V(s, -1, 1, 0)); Q(V(1, s, 1, 1), V(1, s, -1, 1), V(-1, s, -1, 1), V(-1, s, 1, 1))
        if s > 0 or bottom: Q(V(1, 1, s, 2), V(1, -1, s, 2), V(-1, -1, s, 2), V(-1, 1, s, 2))
        for q in S:
            Q(V(s, q, 1, 0), V(s, q, -1, 0), V(s, q, -1, 1), V(s, q, 1, 1))
            if q > 0 or bottom: Q(V(s, 1, q, 0), V(s, -1, q, 0), V(s, -1, q, 2), V(s, 1, q, 2)); Q(V(1, s, q, 1), V(-1, s, q, 1), V(-1, s, q, 2), V(1, s, q, 2))
            for u in S:
                if u < 0 and not bottom: continue
                a = [V(s, q, u, k) for k in range(3)]; fan(m, [(v[0], v[1], 0.0) for v in a], at)

def cushion(m, c, hh, at=None, tufts=0):
    soft(m, c, hh, at or SF(), r=min(0.045, hh[2] * 0.9))

def cushion_y(m, c, hh, yaw): soft(m, c, hh, SF(), r=0.036, yaw=yaw)

def seat(m, h, f, z, at, w=0.24, t=0.035, knees=None):
    """a thwart: a board with rounded edges whose ends rest on the skin, on a riser, with its knees"""
    x = h.L / 2 * f; hw = max(h.y_at(f, z) - 0.03, 0.1); y0 = h.yoff(f)
    soft(m, (x, y0, z - t / 2), (w / 2, hw, t / 2), at, r=0.012, bottom=True)
    if h.zk(f) < z - t - 0.26: m.box((x, y0, z - t - 0.12), (0.018, 0.03, 0.12), at)
    if knees:
        for s in (1, -1): m.tri((x - 0.02, y0 + s * (hw - 0.16), z), (x - 0.02, y0 + s * (hw + 0.005), z), (x - 0.02, y0 + s * (hw + 0.01), z + 0.13), knees); \
            m.tri((x + 0.02, y0 + s * (hw - 0.16), z), (x + 0.02, y0 + s * (hw + 0.005), z), (x + 0.02, y0 + s * (hw + 0.01), z + 0.13), knees); \
            m.quad((x - 0.02, y0 + s * (hw - 0.16), z), (x + 0.02, y0 + s * (hw - 0.16), z), (x + 0.02, y0 + s * (hw + 0.01), z + 0.13), (x - 0.02, y0 + s * (hw + 0.01), z + 0.13), knees)

def deck(m, h, f0, f1, at, camber=0.045, lift=0.03, nf=9, ny=3, inset=0.0, rim=None, z_drop=0.0, plank=None, breast=None):
    """a cambered deck between two stations; rim: the beam closing its open end; plank: the king plank along the middle"""
    fs = [lerp(f0, f1, i / nf) for i in range(nf + 1)]
    def P(f, v):
        x, y, z = h.section(f, 1); y = max(y - inset, 0.0); k = y / (h.B / 2)
        return (x, v * y + h.yoff(f), z + lift - z_drop + camber * k * (1 - v * v))
    def N(f, v):
        k = h.hb(f) / (h.B / 2); return norm((-(h.zs(min(f + .01, 1)) - h.zs(max(f - .01, -1))) / (0.01 * h.L), 2 * camber * k * v / (h.B / 2), 1.0))
    vs = [-1 + j / ny for j in range(2 * ny + 1)]
    for a, b in zip(fs[:-1], fs[1:]):
        for v0, v1 in zip(vs[:-1], vs[1:]): m.squad([P(a, v0), P(b, v0), P(b, v1), P(a, v1)], [N(a, v0), N(b, v0), N(b, v1), N(a, v1)], at)
        if plank:
            wa, wb = [min(0.05 / max(h.hb(f), 1e-3), 0.9) for f in (a, b)]; u = (0, 0, 0.007)
            m.quad(add(P(a, -wa), u), add(P(b, -wb), u), add(P(b, wb), u), add(P(a, wa), u), plank)
    if rim:                      # the beam at the open end: a face down under the deck and its rounded nosing
        for f in rim if isinstance(rim, tuple) and isinstance(rim[0], float) and len(rim) < 3 else (fs[0] if f0 < f1 and f1 > 0 else fs[-1],):
            for v0, v1 in zip(vs[:-1], vs[1:]):
                a, b = P(f, v0), P(f, v1); d = (0, 0, -0.09); m.quad(a, b, add(b, d), add(a, d), breast or at)
            m.tube([add(P(f, v), (0, 0, 0.004)) for v in vs], 0.018, breast or at, segs=5)

def stem(m, h, at, r=0.03, bow=True, over=0.05, f0=None):
    """the stem post: follows the keel up to the sheer and stands a little proud of it"""
    s = 1 if bow else -1; a = f0 if f0 is not None else (h.fore if bow else h.aft)[0] + 0.12
    ps = [(h.L / 2 * s * f, h.yoff(f), h.zk(s * f)) for f in [lerp(a, 1.0, (k / 9) ** 0.6) for k in range(10)]]
    ps.append((ps[-1][0] + s * 0.012, ps[-1][1], ps[-1][2] + over)); m.tube(ps, r, at, segs=6)

def cleat(m, x, y, z, at=INOX, yaw=0.0, s=1.0):
    c, q = math.cos(yaw), math.sin(yaw)
    for k in (-0.035, 0.035): m.cyl((x + k * s * c, y + k * s * q, z), (x + k * s * c, y + k * s * q, z + 0.035 * s), 0.01 * s, at, segs=5, caps=False)
    m.tube([(x - 0.09 * s * c, y - 0.09 * s * q, z + 0.045 * s), (x - 0.03 * s * c, y - 0.03 * s * q, z + 0.037 * s), (x + 0.03 * s * c, y + 0.03 * s * q, z + 0.037 * s), (x + 0.09 * s * c, y + 0.09 * s * q, z + 0.045 * s)], 0.011 * s, at, segs=5)

def bitt(m, x, y, z, at=OAK, hgt=0.2, r=0.045):
    m.cyl((x, y, z), (x, y, z + hgt), r, at, segs=8); m.cyl((x, y - 0.1, z + hgt * 0.62), (x, y + 0.1, z + hgt * 0.62), 0.014, INOX, segs=5)

def coil(m, x, y, z, r=0.13, turns=3, at=ROPE):
    n = 11
    for k in range(turns):
        rr = r - 0.03 * k
        m.tube([(x + rr * math.cos(2 * math.pi * i / n), y + rr * math.sin(2 * math.pi * i / n), z + 0.013 + 0.008 * k) for i in range(n + 1)], 0.014, at, segs=4, caps=False)

def forcola(m, x, y, z, side, hgt=0.38, at=WALNUT):
    """the oarlock: a carved S of walnut with its two crutches, thick in the middle and thin at the edges"""
    k = hgt / 0.42
    o = [(-0.045, 0.0), (0.05, 0.0), (0.062, 0.09), (0.12, 0.15), (0.125, 0.205), (0.075, 0.2), (0.05, 0.25), (0.06, 0.31), (0.115, 0.36), (0.1, 0.42), (0.055, 0.395), (0.0, 0.40),
         (-0.02, 0.34), (-0.035, 0.27), (-0.012, 0.2), (-0.03, 0.12), (-0.055, 0.06)]
    c = (0.02, 0.2); th = 0.028
    for s in (1, -1):
        for a, b in zip(o, o[1:] + o[:1]):
            g = lambda p, u, w: (x + lerp(c[0] + (p[0] - c[0]) * 0.0 + (p[0] - 0.02) * 0.0, p[0], u) * k, y + s * w, z + lerp(p[1] * 0.8 + 0.04, p[1], u) * k)
            n = lambda p: norm((p[0] - 0.02, s * 0.05, 0.0))
            m.squad([g(a, 1, 0.006), g(b, 1, 0.006), g(b, 0.35, th), g(a, 0.35, th)], [n(a), n(b), (0, s, 0), (0, s, 0)], at)
            m.squad([g(a, 0.35, th), g(b, 0.35, th), g(b, 0, th), g(a, 0, th)], [(0, s, 0)] * 4, at)
    for a, b in zip(o, o[1:] + o[:1]): m.quad((x + a[0] * k, y - 0.006, z + a[1] * k), (x + b[0] * k, y - 0.006, z + b[1] * k), (x + b[0] * k, y + 0.006, z + b[1] * k), (x + a[0] * k, y + 0.006, z + a[1] * k), at)

def oar(m, a, b, at=SPRUCE):
    """an oar from its handle a to the tip of its blade b"""
    d = sub(b, a); L = math.sqrt(dot(d, d)); p = lambda u: add(a, mul(d, u)); k = 1 - 1.15 / L
    m.tube([a, p(0.04), p(0.5), p(k)], [0.018, 0.024, 0.027, 0.022], at, segs=6)
    t = norm(d); w = norm(cross((0, 0, 1), t)); n = cross(t, w)
    for sg in (1, -1):
        o = mul(n, 0.01 * sg); q = [(k, 0.02), (k + 0.35 / L, 0.055), (0.985, 0.075), (1.0, 0.05)]
        for (u0, w0), (u1, w1) in zip(q[:-1], q[1:]): m.quad(add(add(p(u0), mul(w, -w0)), o), add(add(p(u1), mul(w, -w1)), o), add(add(p(u1), mul(w, w1)), o), add(add(p(u0), mul(w, w0)), o), at)

def bucket(m, x, y, z, at=col(0.12, 0.3, 0.6, 0.35), r=0.12, hh=0.22):
    m.tube([(x, y, z), (x, y, z + hh)], [r * 0.8, r], at, segs=9, caps=False); m.cyl((x, y, z + hh * 0.4), (x, y, z + hh * 0.41), r * 0.85, DARK, segs=9)
    m.tube([(x + r * math.cos(a), y + r * math.sin(a), z + hh) for a in [2 * math.pi * k / 9 for k in range(10)]], 0.009, at, segs=4, caps=False)

def rowlock(m, h, f, side):
    x, y, z = h.pt(f, 1, side, -0.03, 0.03); m.box((x, y, z + 0.012), (0.07, 0.028, 0.012), OAK); m.cyl((x, y, z), (x, y, z + 0.07), 0.01, INOX, segs=5, caps=False)
    for s in (1, -1): m.tube([(x, y, z + 0.06), (x + s * 0.035, y, z + 0.085), (x + s * 0.04, y, z + 0.13)], 0.009, INOX, segs=4)

def knees(m, h, at, sole=None):
    """the corners between the transom and the sides"""
    for s in (1, -1):
        a = h.pt(-1, 1, s, -0.03, 0.012); b = (a[0] + 0.3, h.pt(-1 + 0.6 / h.L, 1, s, -0.03)[1], a[2]); c = (a[0] + 0.02, a[1] - s * 0.24, a[2])
        m.tri(a, b, c, at); d = (0, 0, -0.03); m.quad(b, c, add(c, d), add(b, d), at)

def light_hull(h, stripe, ins, sole, topc=None, seats=(), seat_at=None, deck_f=None, deck_at=None, aft_f=None, bottom=None, transom=None, ns=13, nt=2):
    """the distance version: the same bands and outline with an inside, a sole and its seats in a few hundred triangles"""
    m = Mesh(); shell(m, h, ns, nt, stripe, topc, bottom=bottom, transom=transom); inside(m, h, sole, ins, ns=9, nt=1)
    planks(m, h, sole, -0.95 if h.ends[1] == 'transom' else -h.aft[0], h.fore[0], seat_at or ins, n=5)
    for f, z in seats:
        x = h.L / 2 * f; w = max(h.y_at(f, z) - 0.03, 0.1); y = h.yoff(f)
        m.quad((x - 0.13, y - w, z), (x + 0.13, y - w, z), (x + 0.13, y + w, z), (x - 0.13, y + w, z), seat_at or TEAK)
    if deck_f is not None: deck(m, h, deck_f, 1.0, deck_at or SA(0.5), nf=4, ny=1)
    if aft_f is not None: deck(m, h, -1.0, aft_f, deck_at or SA(0.5), nf=3, ny=1)
    return m

# ====================================================================== the rowing family
def rowing(h, lod, sole, seats, fdeck, adeck, stripe, forcole=(), wales=True, oars_=2, decks=None, cap_at=None, rib=OAK, ribs_every=0.42, floor_at=LARCH, seat_at=None, floor_f=(-0.9, 0.9)):
    decks = decks or SA(0.45); seat_at = seat_at or SC(0.35); ins = SC(0.22)
    if lod: return light_hull(h, stripe, ins, sole, seats=seats, seat_at=seat_at, deck_f=fdeck, deck_at=decks, aft_f=adeck)
    m = Mesh(); shell(m, h, 36, 6, stripe); inside(m, h, sole, ins)
    planks(m, h, sole, floor_f[0], floor_f[1], floor_at, seams=2)
    ribs(m, h, sole, rib, ribs_every, (adeck if adeck is not None else -0.86) + 0.03, fdeck - 0.03)
    cap(m, h, cap_at or SB(0.6)); rail(m, h, [(0.02, -0.055), (0.022, -0.028), (0.0, -0.02), (0.0, -0.06)], cap_at or SB(0.6), f0=-0.985, f1=0.985)
    if wales: rail(m, h, [(-0.066, 0.0), (-0.086, 0.0), (-0.086, 0.045), (-0.066, 0.045)], rib, f0=adeck or -0.9, f1=fdeck, z=None, t=0.86)
    deck(m, h, fdeck, 1.0, decks, plank=OAK, rim=True, breast=OAK)
    if adeck is not None: deck(m, h, -1.0, adeck, decks, nf=6, plank=OAK, rim=True, breast=OAK)
    stem(m, h, cap_at or SB(0.6), 0.024)
    if h.ends[1] == 'point': stem(m, h, cap_at or SB(0.6), 0.024, bow=False)
    for f, z in seats: seat(m, h, f, z, seat_at, knees=OAK)
    for f, s in forcole:
        x, y, z = h.pt(f, 1, s, -0.03, 0.02); m.box((x, y - s * 0.02, z + 0.005), (0.16, 0.05, 0.03), OAK); forcola(m, x, y - s * 0.01, z + 0.02, s)
    top = max([z for _, z in seats] + [sole + 0.05]) + 0.035
    for k in range(oars_):
        y = (0.24 + 0.09 * k) * (1 if k % 2 else -1); oar(m, (-h.L * 0.33, y, top), (h.L * 0.30, y * 0.7, top + 0.02))
    x = h.L / 2 * (fdeck + 0.02); bitt(m, x + 0.12, h.yoff(fdeck), h.zs(fdeck) + 0.05); coil(m, x - 0.35, 0.1 + h.yoff(fdeck), sole + 0.005)
    bucket(m, h.L / 2 * -0.52, 0.2 + h.yoff(-0.52), sole)
    return m

def sandolo(lod=False):
    h = Fair(6.9, 1.32, 0.34, 0.1, 'flat', ('point', 'point'), (0.34, 0.24), fine=1.75, pe=0.78, fore=(0.55, 1.7), aft=(0.6, 1.7), flare=0.22)
    return rowing(h, lod, -0.01, [(0.33, 0.25), (-0.05, 0.25), (-0.78, 0.23)], 0.6, -0.86, (-0.075, -0.02), [(-0.5, -1), (0.12, 1)]), h

def sciopon(lod=False):
    h = Fair(5.4, 1.2, 0.26, 0.08, 'flat', ('point', 'point'), (0.17, 0.11), fine=1.7, pe=0.75, fore=(0.55, 1.6), aft=(0.6, 1.6), flare=0.18)
    return rowing(h, lod, 0.0, [(0.3, 0.2), (-0.72, 0.21)], 0.45, -0.84, (-0.06, -0.018), [(-0.45, -1)], oars_=1, ribs_every=0.36), h

def puparin(lod=False):
    h = Fair(8.4, 1.45, 0.34, 0.1, 'flat', ('point', 'point'), (0.44, 0.34), fine=1.6, pe=0.8, fore=(0.5, 1.6), aft=(0.55, 1.7), flare=0.22, curve=0.04)
    return rowing(h, lod, -0.01, [(0.36, 0.25), (-0.05, 0.25), (-0.8, 0.24)], 0.62, -0.86, (-0.07, -0.02), [(-0.56, -1), (0.2, 1)]), h

def caorlina(lod=False):
    h = Fair(9.8, 2.05, 0.5, 0.15, 'flat', ('point', 'point'), (0.52, 0.4), fine=1.9, pe=0.72, fore=(0.62, 1.8), aft=(0.66, 1.8), flare=0.2)
    m = rowing(h, lod, 0.02, [(0.35, 0.33), (-0.05, 0.33), (-0.45, 0.33), (-0.83, 0.3)], 0.68, -0.89, (-0.1, -0.025),
               [(-0.6, -1), (-0.28, 1), (0.05, -1), (0.4, 1)], oars_=2)
    if not lod:                    # crates for the market, a tarpaulin folded on the bow
        soft(m, (h.L / 2 * 0.56, 0.0, 0.1), (0.3, 0.42, 0.07), SE(), r=0.05)
    return m, h

# ====================================================================== the gondola
def ferro(h):
    """the bow iron's outline: its tail lies along the stem, then the blade stands up into the doge's cap; and where its
    front edge is at a height"""
    def stem_x(z):
        lo, hi = 0.5, 1.0
        for _ in range(30):
            k = (lo + hi) / 2
            if h.zk(k) < z: lo = k
            else: hi = k
        return h.L / 2 * lo
    zt = h.zs(1) - 0.02; zz = [0.15, 0.32, 0.5, 0.7, 0.9, zt]; w = [0.012, 0.035, 0.065, 0.085, 0.085, 0.08]; x1 = h.L / 2
    head = [(0.09, 0.07), (0.165, 0.12), (0.205, 0.22), (0.19, 0.34), (0.11, 0.43), (0.01, 0.45), (-0.07, 0.40), (0.02, 0.34), (0.04, 0.24), (-0.01, 0.14)]
    front = lambda z: stem_x(z) + 0.07
    return [(stem_x(z) + a, z) for z, a in zip(zz, w)] + [(x1 + a, zt + b) for a, b in head] + [(stem_x(z) - 0.03, z + 0.01) for z in reversed(zz)], front

def flat(m, poly, x, y, z, thick, at):
    """a cut plate standing along the boat (any outline: strips between its two sides)"""
    n = len(poly); half = n // 2; ys = (y - thick / 2, y + thick / 2)
    P = lambda p, yy: (x + p[0], yy, z + p[1])
    for k in range(n): a, b = poly[k], poly[(k + 1) % n]; m.quad(P(a, ys[0]), P(b, ys[0]), P(b, ys[1]), P(a, ys[1]), at)
    i, j = 0, n - 1
    while j - i > 1:
        for yy in ys:
            m.tri(P(poly[i], yy), P(poly[i + 1], yy), P(poly[j], yy), at)
            if j - 1 > i + 1: m.tri(P(poly[i + 1], yy), P(poly[j - 1], yy), P(poly[j], yy), at)
        i += 1; j -= 1

def gondola(lod=False):
    h = Fair(10.85, 1.42, 0.38, 0.12, 'flat', ('point', 'point'), (0.74, 0.86), fine=1.75, pe=0.86, fore=(0.42, 1.5, 0.72), aft=(0.42, 1.5, 0.35), flare=0.26, curve=0.06, fine_s=1.7, pe_s=0.8)
    INK = SA(0.88); blk = SC(0.5)
    if lod:
        m = light_hull(h, None, SC(0.3), 0.0, deck_f=0.5, deck_at=INK, aft_f=-0.44, seat_at=SC(0.3), ns=15)
        m.box((-0.95, h.yoff(-.17), 0.3), (0.32, 0.45, 0.14), SF()); m.box((0.45, h.yoff(.1), 0.2), (0.4, 0.4, 0.06), SF())
        flat(m, ferro(h)[0][::2], 0, h.yoff(1), 0, 0.02, CHROME)
        return m, h
    m = Mesh(); shell(m, h, 40, 6, None, bottom=INK, water=-0.02); inside(m, h, 0.0, SC(0.35)); planks(m, h, 0.0, -0.5, 0.55, WALNUT, seams=2)
    ribs(m, h, 0.0, blk, 0.4, -0.42, 0.48, d=0.025)
    cap(m, h, blk, w=0.06, out=0.014, n=36); rail(m, h, [(0.02, -0.075), (0.022, -0.05), (0.0, -0.04), (0.0, -0.085)], blk, f0=-0.96, f1=0.96, n=36)
    deck(m, h, 0.5, 1.0, INK, camber=0.07, nf=12, plank=BRASS and col(0.02, 0.02, 0.022, 0.6), rim=True, breast=BRASS)
    deck(m, h, -1.0, -0.44, INK, camber=0.05, nf=10, rim=True, breast=blk)
    # the ferro: the doge's cap, six teeth for the sestieri and the one that looks back, the Giudecca
    iron, front = ferro(h); y = h.yoff(1); flat(m, iron, 0, y, 0, 0.014, CHROME)
    for k in range(6): z = 0.62 + 0.082 * k; m.box((front(z) + 0.06, y, z), (0.095, 0.006, 0.023), CHROME)
    m.box((h.L / 2 - 0.13, y, h.zs(1) + 0.05), (0.09, 0.006, 0.019), CHROME)
    m.tube([(h.L / 2 * f, h.yoff(f), h.zk(f) - 0.004) for f in (0.6, 0.68, 0.76, 0.84, 0.9, 0.94)], 0.012, CHROME, segs=5)
    # the stern's curl
    xs, ys, zs = -h.L / 2, h.yoff(-1), h.zs(-1)
    m.tube([(xs + 0.35, ys, zs - 0.18), (xs + 0.05, ys, zs + 0.0), (xs - 0.08, ys, zs + 0.13), (xs - 0.05, ys, zs + 0.24), (xs + 0.04, ys, zs + 0.23), (xs + 0.03, ys, zs + 0.16)], [0.02, 0.025, 0.022, 0.018, 0.014, 0.01], CHROME, segs=6)
    # carpet, the sofa with its carved back, the two chairs and the stools
    yo = h.yoff(-0.1); gold = BRASS
    m.box((-0.05, yo, 0.012), (1.35, 0.33, 0.006), SF())
    soft(m, (-0.93, yo, 0.13), (0.27, 0.46, 0.13), blk, r=0.02); cushion(m, (-0.9, yo, 0.29), (0.28, 0.45, 0.055))
    soft(m, (-1.2, yo, 0.5), (0.045, 0.44, 0.23), SF(), r=0.04, pitch=-0.16)
    back = [(-0.48, 0.3), (-0.49, 0.62), (-0.36, 0.74), (-0.2, 0.76), (-0.1, 0.86), (0.0, 0.9), (0.1, 0.86), (0.2, 0.76), (0.36, 0.74), (0.49, 0.62), (0.48, 0.3)]
    m.tube([(-1.27 - 0.1 * (b - 0.3), yo + a, b) for a, b in back], 0.026, blk, segs=6); m.tube([(-1.245 - 0.1 * (b - 0.3), yo + a * 0.93, b - 0.02) for a, b in back], 0.01, gold, segs=4)
    for a, b in zip(back[2:-3], back[3:-2]): m.quad((-1.3, yo + a[0], 0.6), (-1.3, yo + b[0], 0.6), (-1.32, yo + b[0], b[1]), (-1.32, yo + a[0], a[1]), blk)
    for s in (1, -1):              # the arms
        m.tube([(-1.24, yo + s * 0.48, 0.55), (-0.95, yo + s * 0.5, 0.47), (-0.72, yo + s * 0.49, 0.44), (-0.68, yo + s * 0.48, 0.32), (-0.7, yo + s * 0.47, 0.12)], [0.025, 0.028, 0.03, 0.022, 0.02], blk, segs=6)
        cx = 0.28; cy = yo + s * 0.26
        cushion(m, (cx, cy, 0.25), (0.19, 0.17, 0.045))
        for a in (-0.15, 0.15):
            for b in (-0.13, 0.13): m.cyl((cx + a, cy + b, 0.0), (cx + a, cy + b, 0.22), 0.016, blk, segs=5, caps=False)
        m.tube([(cx + 0.17, cy - 0.15, 0.25), (cx + 0.22, cy - 0.14, 0.52), (cx + 0.23, cy, 0.6), (cx + 0.22, cy + 0.14, 0.52), (cx + 0.17, cy + 0.15, 0.25)], 0.017, blk, segs=5); soft(m, (cx + 0.2, cy, 0.43), (0.022, 0.12, 0.09), SF(), r=0.02, pitch=0.16)
        # the brass sea horses on the gunwale and their silk cord
        hx = -0.55; g = h.pt(hx / (h.L / 2), 1, s, -0.03, 0.03)
        m.tube([(g[0] - 0.12, g[1], g[2]), (g[0] - 0.08, g[1], g[2] + 0.12), (g[0] - 0.01, g[1], g[2] + 0.17), (g[0] + 0.05, g[1], g[2] + 0.27), (g[0] + 0.12, g[1], g[2] + 0.25)], [0.018, 0.03, 0.034, 0.024, 0.012], gold, segs=6)
        m.tube([(g[0] - 0.06, g[1], g[2] + 0.13), (g[0] - 0.13, g[1], g[2] + 0.17), (g[0] - 0.17, g[1], g[2] + 0.08)], [0.014, 0.011, 0.006], gold, segs=5); m.box((g[0] - 0.02, g[1], g[2] + 0.008), (0.14, 0.025, 0.01), gold)
        m.tube([(g[0], g[1], g[2] + 0.15), (-0.8, g[1] - s * 0.04, g[2] + 0.06), (-1.1, yo + s * 0.52, 0.6)], 0.012, SF(), segs=5)
        for f in (0.35, -0.38): cleat(m, *h.pt(f, 1, s, -0.03, 0.03), at=gold, s=0.8)
    for f in (0.24,): soft(m, (h.L / 2 * f, h.yoff(f), 0.1), (0.15, 0.3, 0.1), SF(), r=0.035)
    # the forcola on the starboard side by the gondolier, the oar in it, his foot rest, the lamp and the flowers
    p = h.pt(-0.5, 1, -1, -0.02, 0.03); m.box((p[0], p[1] + 0.03, p[2]), (0.19, 0.07, 0.03), blk); forcola(m, p[0], p[1] + 0.02, p[2] + 0.02, -1, 0.46)
    oar(m, (p[0] - 0.9, p[1] + 0.32, p[2] + 0.55), (p[0] + 2.75, p[1] - 0.6, -0.12))
    f = -0.6; m.box((h.L / 2 * f, h.yoff(f) + 0.05, h.zs(f) + 0.1), (0.16, 0.13, 0.02), WALNUT, pitch=0.12)
    f = -0.47; q = h.pt(f, 1, 1, -0.05, 0.05); m.cyl(q, add(q, (0, 0, 0.1)), 0.012, gold, segs=5); m.tube([add(q, (0, 0, 0.1)), add(q, (0, 0, 0.14)), add(q, (0, 0, 0.26)), add(q, (0, 0, 0.31))], [0.03, 0.05, 0.06, 0.012], gold, segs=6); m.tube([add(q, (0, 0, 0.15)), add(q, (0, 0, 0.25))], 0.056, LAMP, segs=6, caps=False)
    f = 0.53; v = (h.L / 2 * f, h.yoff(f), h.zs(f) + 0.1); m.tube([v, add(v, (0, 0, 0.05)), add(v, (0, 0, 0.1))], [0.022, 0.032, 0.018], gold, segs=6)
    for k in range(5): a = 1.26 * k; soft(m, add(v, (0.04 * math.cos(a), 0.04 * math.sin(a), 0.12 + 0.012 * (k % 2))), (0.022, 0.022, 0.02), col(0.8, 0.08, 0.1, 0.1), r=0.015)
    return m, h

# ====================================================================== the small tenders
def tender(h, lod, sole, seats, stripe, knee=True, rowl=0.05, L_oar=2.2):
    ins = SC(0.25)
    if lod: return light_hull(h, stripe, ins, sole, seats=seats, seat_at=TEAK)
    m = Mesh(); shell(m, h, 28, 7, stripe); inside(m, h, sole, ins, ns=26); planks(m, h, sole, -0.98, 0.7, LARCH, seams=2, n=14)
    ribs(m, h, sole, OAK, 0.3, -0.86, 0.74, w=0.03, d=0.022)
    cap(m, h, OAK, w=0.06, n=24); rail(m, h, [(0.028, -0.06), (0.034, -0.035), (0.028, -0.008), (0.0, -0.005), (0.0, -0.065)], OAK, n=24)
    rail(m, h, [(-0.034, 0), (-0.06, 0), (-0.06, 0.04), (-0.034, 0.04)], OAK, f0=-0.93, f1=0.6, t=0.62, n=18)
    a = h.pt(-1, 1, 1, 0.0); m.box((a[0] + 0.012, 0, a[2] + 0.012), (0.03, a[1], 0.018), OAK)
    stem(m, h, OAK, 0.022); knees(m, h, OAK)
    b = h.pt(0.86, 1, 1)[1]; m.tri((h.L / 2 * 0.86, -b, h.zs(0.86) + 0.02), (h.L / 2 * 0.86, b, h.zs(0.86) + 0.02), (h.L / 2 * 0.99, 0, h.zs(1) + 0.02), OAK)
    for f, z in seats: seat(m, h, f, z, TEAK, knees=OAK)
    for s in (1, -1): rowlock(m, h, rowl, s); oar(m, (-L_oar * 0.45, s * 0.26, seats[0][1] + 0.03), (L_oar * 0.55, s * 0.2, seats[0][1] + 0.04))
    m.cyl((h.L / 2 - 0.12, 0, h.zs(1) - 0.02), (h.L / 2 - 0.05, 0, h.zs(1) - 0.06), 0.03, INOX, segs=6)
    coil(m, h.L / 2 * 0.72, 0, max(sole, h.zk(0.72)) + 0.03, r=0.1); bucket(m, -h.L / 2 + 0.3, 0.32, sole, col(0.7, 0.12, 0.08, 0.35), 0.1, 0.18)
    return m

def dinghy(lod=False):
    h = Fair(3.3, 1.38, 0.42, 0.14, 'round', ('point', 'transom'), (0.22, 0.03), sw=0.8, fine=2.4, pe=0.66, fore=(0.7, 2.4))
    return tender(h, lod, -0.02, [(-0.03, 0.24), (-0.55, 0.24), (0.45, 0.26)], (-0.11, -0.055), rowl=-0.14, L_oar=2.0), h

def passera(lod=False):
    h = Fair(4.4, 1.62, 0.5, 0.17, 'round', ('point', 'transom'), (0.22, 0.04), sw=0.78, fine=2.2, pe=0.66, fore=(0.68, 2.3))
    return tender(h, lod, 0.0, [(-0.05, 0.31), (-0.66, 0.25), (0.35, 0.32)], (-0.13, -0.06), rowl=-0.14, L_oar=2.6), h

# ====================================================================== the plastic open boats
def moulded(m, h, sole, fdeck, shelf=0.16, coam=0.05, aft=0.0):
    """a fibreglass boat's inside: a flat side deck all round, the liner going down from it, a non-slip sole"""
    ins = SC(0.35)
    rail(m, h, [(0.012, 0.0), (0.004, 0.028), (-shelf, 0.036), (-shelf - 0.02, 0.0)], SA(0.75), n=30, f1=0.96)
    class In:                     # the liner: the hull's inside a shelf's width in
        pass
    inside(m, h, sole, ins, th=shelf, f1=0.9, ns=30, nt=3); planks(m, h, sole, -0.99, 0.86, ins, inset=shelf - 0.01, n=18)
    w = max(width(h, f, sole, shelf) for f in (-0.5, -0.2, 0.0)) - 0.08
    for a, b in ((-0.8, -0.44), (-0.4, -0.02), (0.02, fdeck - 0.06)):          # the grey non-slip panels
        k = min(width(h, a, sole, shelf), width(h, b, sole, shelf)) - 0.06
        if k > 0.1: m.quad((h.L / 2 * a, -k, sole + 0.004), (h.L / 2 * b, -k, sole + 0.004), (h.L / 2 * b, k, sole + 0.004), (h.L / 2 * a, k, sole + 0.004), GREYP)
    rail(m, h, [(0.0, -0.07), (0.03, -0.06), (0.036, -0.035), (0.03, -0.012), (0.0, -0.002)], RUBBER, n=30); rail(m, h, [(0.033, -0.042), (0.04, -0.035), (0.033, -0.028)], INOX, n=30)
    a = h.pt(-1, 1, 1); m.box((a[0] + 0.05, 0, a[2] + 0.016), (0.07, a[1] - 0.02, 0.02), SA(0.75))

def pulpit(m, h, f0, hgt=0.24, n=9, inset=0.07, posts=(0, 3, 6)):
    """the bow rail: a tube round the bow on its stanchions"""
    side = [(h.section(lerp(f0, 0.97, k / n), 1), lerp(f0, 0.97, k / n)) for k in range(n + 1)]
    up = lambda k: hgt * min(1.0, (k + 0.0) / 1.6)
    L_ = [(p[0], max(p[1] - inset, 0.02), p[2] + 0.04 + up(k)) for k, (p, _) in enumerate(side)]; R_ = [(x, -y, z) for x, y, z in reversed(L_)]
    m.tube(L_ + [(L_[-1][0] + 0.05, 0, L_[-1][2])] + R_, 0.0125, INOX, segs=6)
    for k in posts:
        if k == 0: continue
        for s in (1, -1): p = L_[k]; m.cyl((p[0], s * p[1], p[2] - up(k) - 0.01), (p[0], s * p[1], p[2]), 0.011, INOX, segs=5, caps=False)

def bench(m, x, z, hw, sole, d=0.24, back=False, at=None):
    """a moulded seat locker with its cushion, the hatch joint and, if asked, a backrest"""
    soft(m, (x, 0, (sole + z - 0.06) / 2), (d, hw, (z - 0.06 - sole) / 2), at or SA(0.7), r=0.03); cushion(m, (x, 0, z - 0.03), (d - 0.01, hw - 0.02, 0.045))
    for y in (-hw / 3, hw / 3): m.box((x, y, z + 0.012), (d - 0.02, 0.004, 0.004), DARK)
    if back: soft(m, (x - d + 0.02, 0, z + 0.17), (0.04, hw - 0.02, 0.16), SF(), r=0.035, pitch=-0.18)

def open_plastic(h, lod, sole, fdeck, bench_x, side_seats=False, rails=True, shelf=0.16, stripe=(-0.18, -0.1)):
    ins = SC(0.35)
    if lod:
        m = light_hull(h, stripe, ins, sole, deck_f=fdeck, deck_at=SA(0.6), seats=()); m.box((bench_x, 0, 0.4), (0.24, h.B * 0.32, 0.1), SF()); return m
    m = Mesh(); shell(m, h, 34, 7, stripe); moulded(m, h, sole, fdeck, shelf)
    deck(m, h, fdeck, 0.985, SA(0.75), camber=0.07, lift=0.034, nf=9, rim=True, breast=SA(0.75))
    x = h.L / 2 * (fdeck + 0.17); z = h.zs(fdeck + 0.17) + 0.105; k = h.hb(fdeck + 0.17) / (h.B / 2)
    soft(m, (x, 0, z - 0.02 * (1 - k)), (0.2, 0.2, 0.022), SA(0.8), r=0.018); m.box((x - 0.16, 0, z + 0.022), (0.02, 0.05, 0.006), INOX)       # the anchor locker
    p = (h.L / 2 * 0.86, 0, h.zs(0.86) + 0.06); cleat(m, *p); m.box((h.L / 2 * 0.985, 0, h.zs(0.985) + 0.045), (0.09, 0.035, 0.012), INOX); m.cyl((h.L / 2 - 0.02, -0.03, h.zs(1) + 0.055), (h.L / 2 - 0.02, 0.03, h.zs(1) + 0.055), 0.03, BLACK, segs=8)
    bench(m, bench_x, 0.5, h.y_at(2 * bench_x / h.L, 0.4) - shelf - 0.01, sole, back=True)
    if side_seats:
        zz = 0.46; f0, f1 = 0.26, fdeck - 0.02
        for s in (1, -1):
            a, b = h.pt(f0, 1, s, -shelf), h.pt(f1, 1, s, -shelf)
            yw = math.atan2(b[1] - a[1], b[0] - a[0]); c = ((a[0] + b[0]) / 2, min(abs(h.pt(f, 1, 1, -shelf)[1] - 0.17) for f in (f0, (f0 + f1) / 2)) * s * 0.5 + ((a[1] + b[1]) / 2 - s * 0.17) * 0.5)
            soft(m, (c[0], c[1], 0.34), ((b[0] - a[0]) / 2, 0.15, zz - 0.34), SA(0.7), r=0.03, yaw=yw); cushion_y(m, (c[0], c[1], zz + 0.03), ((b[0] - a[0]) / 2 - 0.02, 0.15, 0.04), yw)
            m.box((c[0], c[1] - s * 0.05, (sole + 0.24) / 2 + 0.06), ((b[0] - a[0]) / 2 - 0.12, 0.05, (0.3 - sole) / 2), SA(0.6), yaw=yw)
    if rails: pulpit(m, h, fdeck + 0.08, 0.2)
    for s in (1, -1):
        q = h.pt(-0.86, 1, s, -0.08, 0.036); cleat(m, *q)
        a, b = h.pt(-0.5, 1, s, -0.09, 0.036), h.pt(-0.28, 1, s, -0.09, 0.036); m.tube([a, add(a, (0.03, 0, 0.05)), add(b, (-0.03, 0, 0.05)), b], 0.011, INOX, segs=5)
        q = h.pt(-1, 0.75, s, -0.22); m.cyl((q[0] - 0.012, q[1], 0.16), (q[0], q[1], 0.16), 0.025, INOX, segs=7)
    if bench_x + h.L / 2 < 0.7: return m                              # (no room for the petrol tank behind the bench: it is in the locker)
    soft(m, (-h.L / 2 + 0.24, 0.42, sole + 0.12), (0.13, 0.19, 0.11), col(0.72, 0.1, 0.06, 0.4), r=0.03); m.cyl((-h.L / 2 + 0.24, 0.42, sole + 0.23), (-h.L / 2 + 0.24, 0.42, sole + 0.26), 0.03, BLACK, segs=7)     # the petrol tank
    m.tube([(-h.L / 2 + 0.24, 0.42, sole + 0.25), (-h.L / 2 + 0.2, 0.25, sole + 0.2), (-h.L / 2 + 0.06, 0.1, h.D - 0.03)], 0.01, BLACK, segs=4)
    return m

def barchino(lod=False):
    h = Fair(5.3, 1.95, 0.62, 0.22, 'v', ('point', 'transom'), (0.24, 0.04), sw=0.86, fine=2.4, pe=0.68, fore=(0.55, 2.0))
    return open_plastic(h, lod, 0.12, 0.5, -2.14), h

def lancia(lod=False):
    h = Fair(6.6, 2.1, 0.5, 0.26, 'v', ('point', 'transom'), (0.24, 0.03), sw=0.86, fine=2.4, pe=0.68, fore=(0.56, 2.0))
    return open_plastic(h, lod, 0.12, 0.6, -2.35, side_seats=True, stripe=(-0.19, -0.1)), h

def rib(lod=False):
    h = Fair(5.8, 2.0, 0.42, 0.25, 'v', ('point', 'transom'), (0.2, 0.0), sw=0.88, fine=2.5, pe=0.62, fore=(0.5, 1.8))
    n = 34 if not lod else 16; pts = []; rr = []
    for i in range(n + 1):
        t = 2 * i / n - 1; f = max(-1.05, min(0.985, 1 - 2.06 * abs(t) ** 1.12)); s = 1 if t < 0 else -1
        x, y, z = h.section(max(f, -1), 1); x = h.L / 2 * f
        pts.append((x + (0.1 if abs(t) < 0.02 else 0), s * (y + 0.05) if abs(t) > 0.02 else 0.0, z + 0.12 + 0.1 * max(0, f) ** 2)); rr.append(0.225)
    rr[0] = rr[-1] = 0.12; rr[1] = rr[-2] = 0.21
    m = Mesh(); m.tube(pts, rr, SE(0.28), segs=14 if not lod else 7)
    if lod: shell(m, h, 11, 2, None); planks(m, h, 0.12, -0.98, 0.55, SC(0.2), n=5); m.box((h.L / 2 - 1.2, 0, 0.36), (0.42, 0.4, 0.1), SF()); m.box((-1.75, 0, 0.42), (0.22, 0.6, 0.12), SF()); return m, h
    shell(m, h, 30, 6, None); inside(m, h, 0.12, SC(0.3), ns=24, nt=2); planks(m, h, 0.12, -0.99, 0.85, SC(0.25), n=16)
    for a, b in ((-0.86, -0.3), (-0.24, 0.05), (0.1, 0.45)): k = min(width(h, a, 0.12, 0.03), width(h, b, 0.12, 0.03)) - 0.08; m.quad((h.L / 2 * a, -k, 0.125), (h.L / 2 * b, -k, 0.125), (h.L / 2 * b, k, 0.125), (h.L / 2 * a, k, 0.125), GREYP)
    out = lambda i, up, o: add(pts[i], (0.0, (1 if pts[i][1] >= 0 else -1) * o, up)) if 0.02 < i / n < 0.98 and abs(i - n / 2) > 2 else add(pts[i], (o * (1 if abs(i - n / 2) <= 2 else 0), (0 if abs(i - n / 2) <= 2 else (1 if pts[i][1] >= 0 else -1) * o), up))
    m.tube([out(i, -0.02, 0.215) for i in range(1, n)], 0.032, RUBBER, segs=6)                                  # the rubbing strake
    for s in (1, -1):             # the life line in its patches, the handles, the tubes' cones
        ii = [i for i in range(2, n - 1) if (i < n / 2 - 1 if s > 0 else i > n / 2 + 1)][::2]
        for a, b in zip(ii[:-1], ii[1:]):
            p, q = pts[a], pts[b]; e = lambda v: add(v, (0, s * 0.13, 0.19)); m.tube([e(p), add(mul(add(e(p), e(q)), 0.5), (0, s * 0.045, -0.035)), e(q)], 0.009, col(0.9, 0.88, 0.8, 0.1), segs=4, caps=False); m.box(add(p, (0, s * 0.125, 0.18)), (0.06, 0.045, 0.02), DARK)
        for f in (-0.35, 0.25): x, y, z = h.section(f, 1); m.tube([(x - 0.1, s * (y - 0.02), z + 0.33), (x - 0.07, s * (y - 0.02), z + 0.39), (x + 0.07, s * (y - 0.02), z + 0.39), (x + 0.1, s * (y - 0.02), z + 0.33)], 0.014, BLACK, segs=5)
    soft(m, (h.L / 2 - 1.2, 0, 0.27), (0.42, 0.4, 0.13), SC(0.4), r=0.04); cushion(m, (h.L / 2 - 1.2, 0, 0.42), (0.42, 0.42, 0.045))
    bench(m, -1.78, 0.5, 0.62, 0.12, d=0.22, back=True)
    a = h.pt(-1, 1, 1); m.box((a[0] + 0.03, 0, a[2] + 0.012), (0.05, a[1] - 0.1, 0.02), SC(0.4))
    for s in (1, -1):             # the arch with the lights
        m.tube([(-2.5, s * 0.72, 0.3), (-2.42, s * 0.7, 1.2), (-2.4, s * 0.55, 1.42), (-2.4, 0, 1.46)], 0.024, INOX, segs=7); m.cyl((-2.44, s * 0.7, 0.95), (-2.05, s * 0.7, 0.4), 0.016, INOX, segs=5)
    m.cyl((h.L / 2 - 0.35, 0, h.zs(0.88) + 0.0), (h.L / 2 - 0.35, 0, h.zs(0.88) + 0.12), 0.03, INOX, segs=7); coil(m, h.L / 2 - 1.75, 0.2, 0.13, 0.12)
    return m, h

# ====================================================================== the wooden topa
def topa(lod=False):
    h = Fair(7.6, 2.35, 0.7, 0.35, 'round', ('point', 'transom'), (0.4, 0.1), sw=0.72, fine=2.0, pe=0.68, fore=(0.62, 2.2))
    st = (-0.17, -0.075); sole = 0.05; ins = SC(0.25)
    if lod: m = light_hull(h, st, ins, sole, deck_f=0.52, deck_at=LARCH, seats=[(-0.8, 0.4), (0.3, 0.42)], seat_at=OAK); return m, h
    m = Mesh(); shell(m, h, 34, 8, st); inside(m, h, sole, ins); planks(m, h, sole, -0.98, 0.75, LARCH, seams=3)
    ribs(m, h, sole, OAK, 0.4, -0.94, 0.5, w=0.045, d=0.035)
    cap(m, h, OAK, w=0.11, thick=0.035); rail(m, h, [(0.0, -0.075), (0.036, -0.066), (0.044, -0.04), (0.036, -0.012), (0.0, -0.004)], OAK); rail(m, h, [(-0.036, 0), (-0.07, 0), (-0.07, 0.07), (-0.036, 0.07)], OAK, f0=-0.96, f1=0.52, t=0.72)
    a = h.pt(-1, 1, 1); m.box((a[0] + 0.02, 0, a[2] + 0.018), (0.05, a[1], 0.022), OAK); knees(m, h, OAK); stem(m, h, OAK, 0.035, over=0.09)
    deck(m, h, 0.52, 0.99, LARCH, camber=0.09, nf=9, plank=OAK, rim=True, breast=OAK)
    for k in (-2, -1, 1, 2):        # the deck's planking
        for f0, f1 in ((0.53, 0.7), (0.7, 0.86)):
            y = 0.17 * k
            if h.hb(f1) > abs(y) + 0.05: z = lambda f: h.zs(f) + 0.034 + 0.09 * h.hb(f) / (h.B / 2) * (1 - (y / h.hb(f)) ** 2); m.quad((h.L / 2 * f0, y - 0.005, z(f0)), (h.L / 2 * f1, y - 0.005, z(f1)), (h.L / 2 * f1, y + 0.005, z(f1)), (h.L / 2 * f0, y + 0.005, z(f0)), DARK)
    x = h.L / 2 * 0.8; bitt(m, x, 0, h.zs(0.8) + 0.08, hgt=0.24); coil(m, x - 0.35, 0.18, h.zs(0.7) + 0.09, 0.14)
    seat(m, h, 0.3, 0.42, OAK, w=0.28, knees=OAK); seat(m, h, -0.88, 0.42, OAK, w=0.34)
    for s in (1, -1):              # the side benches aft, the bollards, rope on the forward bulkhead
        a, b = h.pt(-0.55, 1, s, -0.32), h.pt(-0.14, 1, s, -0.32); soft(m, ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, 0.42), ((b[0] - a[0]) / 2, 0.15, 0.018), OAK, r=0.01, bottom=True)
        for f in (-0.5, -0.2): q = h.pt(f, 1, s); m.box((q[0], s * (h.y_at(f, 0.08) - 0.13), 0.25), (0.02, 0.03, 0.16), OAK)
        cleat(m, *h.pt(-0.86, 1, s, -0.05, 0.035)); q = h.pt(0.42, 1, s, -0.05, 0.03); m.cyl(q, add(q, (0, 0, 0.12)), 0.028, OAK, segs=7)
    bucket(m, 1.35, -0.55, sole); soft(m, (1.45, 0.45, sole + 0.09), (0.3, 0.22, 0.08), SE(), r=0.06)
    oar(m, (-2.6, 0.86, 0.5), (1.5, 0.92, 0.52))
    return m, h

# ====================================================================== the cabin boats
def ports(m, x0, x1, n, y, z0, z1, frame=INOX, side=(1, -1), slope=0.0):
    w = (x1 - x0) / n
    for s in side:
        for k in range(n):
            a, b = x0 + w * k + 0.04, x0 + w * (k + 1) - 0.04
            m.quad((a, s * (y + 0.006), z0), (b, s * (y + 0.006), z0), (b, s * (y + 0.006 - slope), z1), (a, s * (y + 0.006 - slope), z1), GLASS)
            m.tube([(a, s * (y + 0.008), z0), (b, s * (y + 0.008), z0), (b, s * (y + 0.008 - slope), z1), (a, s * (y + 0.008 - slope), z1), (a, s * (y + 0.008), z0)], 0.012, frame, segs=4, caps=False)

def stern_flag(m, x, z, hgt=0.95):
    """the Italian colours on a slanted staff"""
    m.cyl((x, 0, z), (x - 0.25, 0, z + hgt), 0.014, OAK, segs=5); a, b = 0.55, 0.92; q = lambda u, d: (x - 0.25 * u - d, 0.03 * math.sin(d * 9), z + hgt * u - d * 0.25)
    for k, c in enumerate((col(0.02, 0.35, 0.12, 0.1), col(0.85, 0.85, 0.83, 0.1), col(0.65, 0.04, 0.05, 0.1))): d0, d1 = 0.17 * k, 0.17 * (k + 1); m.quad(q(a, d0), q(a, d1), q(b, d1), q(b, d0), c)

def motoscafo(lod=False):
    """the varnished launch: a cabin with framed windows, a cream roof with its rails, the open cockpit with its sofas"""
    h = Fair(9.4, 2.45, 0.95, 0.5, 'v', ('point', 'transom'), (0.34, 0.05), sw=0.84, fine=2.4, pe=0.7, fore=(0.55, 2.0))
    st = (-0.2, -0.1); x0, x1, hw, z0, z1 = -1.62, 1.75, 0.98, 0.93, 1.9; sole = 0.45
    w1 = lambda x, y: abs(((x - x0) / ((x1 - x0) / 5)) % 1 - 0.5) < 0.42 or abs(y) < hw * 0.8
    walls = [(1.3, MAHOG), (1.74, GLASS), (1.9, MAHOG)]
    if lod:
        m = light_hull(h, st, SC(0.3), sole, deck_f=0.3, deck_at=MAHOG)
        F.house(m, x0, x1, hw, hw * 0.92, z0 - 0.1, z1, walls, rake=0.35, roof=SC(0.6), roof_over=0.07, lod=True); m.box((-3.4, 0, 0.75), (0.5, 0.9, 0.1), SF()); return m, h
    m = Mesh(); shell(m, h, 36, 7, st); inside(m, h, sole, MAHOG, ns=26, f1=0.4); planks(m, h, sole, -0.99, -0.3, TEAK, seams=4, n=10)
    rail(m, h, [(0.0, -0.09), (0.03, -0.08), (0.036, -0.05), (0.03, -0.02), (0.0, -0.01)], SB(0.7)); rail(m, h, [(0.034, -0.056), (0.043, -0.05), (0.034, -0.044)], INOX)
    cap(m, h, MAHOG, w=0.2, thick=0.03, f1=0.4); cap(m, h, MAHOG, w=0.03, thick=0.034, f0=0.38); deck(m, h, 0.28, 0.99, MAHOG, camber=0.1, nf=12, plank=wood(0.72, 0.55, 0.32))
    for f in (0.42, 0.58, 0.74):                                                                               # light seams in the varnish
        for s in (1, -1):
            r = [(h.L / 2 * g, s * h.hb(g) * 0.5, h.zs(g) + 0.036 + 0.1 * h.hb(g) / (h.B / 2) * 0.75) for g in (f, f + 0.08, f + 0.15)]
            for a, b in zip(r[:-1], r[1:]): m.quad(add(a, (0, -0.006, 0)), add(b, (0, -0.006, 0)), add(b, (0, 0.006, 0)), add(a, (0, 0.006, 0)), wood(0.72, 0.55, 0.32))
    F.house(m, x0, x1, hw, hw * 0.92, z0 - 0.1, z1, [(1.3, MAHOG), (1.74, GLASS), (1.9, MAHOG)], rake=0.35, roof=SC(0.7), roof_over=0.07, segs=44, even=True,
            glass=lambda x, y: (abs(((x - x0 - 0.1) / 0.62) % 1 - 0.5) < 0.40) if abs(y) > hw * 0.72 else abs(abs(y) - 0.36) > 0.05 and x > 0)
    for z in (1.3, 1.74): m.tube([(x, y, z) for x, y in [F.outline(k / 40, x0, x1 - 0.35 * (z - z0 + 0.1), hw * (1 - 0.08 * (z - 0.83) / 1.07) + 0.004, hw * 0.92 * (1 - 0.08 * (z - 0.83) / 1.07) + 0.004) for k in range(41)]], 0.012, INOX, segs=4, caps=False)
    R_ = lambda x, z, s: (x, s * (lerp(hw, hw * 0.92, (x - x0) / (x1 - x0)) * (1 - 0.08 * (z - 0.83) / 1.07) + 0.002), z)
    for s in (1, -1):
        for k in range(1, 5): x = x0 + 0.02 + 0.6 * k; m.tube([R_(x, 1.29, s), R_(x, 1.75, s)], 0.034, MAHOG, segs=6)
        m.tube([(x1 - 0.35 * 0.47 + 0.005, s * 0.33, 1.29), (x1 - 0.35 * 0.91 + 0.005, s * 0.32, 1.75)], 0.028, MAHOG, segs=6)
    m.quad((x0 - 0.012, -0.3, sole), (x0 - 0.012, 0.3, sole), (x0 - 0.012, 0.3, 1.8), (x0 - 0.012, -0.3, 1.8), WALNUT); m.box((x0 - 0.02, 0.22, 1.2), (0.012, 0.012, 0.05), BRASS); m.quad((x0 - 0.016, -0.2, 1.3), (x0 - 0.016, 0.2, 1.3), (x0 - 0.016, 0.2, 1.72), (x0 - 0.016, -0.2, 1.72), GLASS)
    for s in (1, -1):
        m.tube([(x0 + 0.1, s * 0.8, 1.99)] + [(lerp(x0 + 0.15, x1 - 0.55, k / 3), s * 0.8, 2.05) for k in range(4)] + [(x1 - 0.5, s * 0.8, 1.99)], 0.013, INOX, segs=5)
        a, b = h.pt(-0.92, 1, s, -0.42), h.pt(-0.6, 1, s, -0.42); soft(m, ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, 0.58), ((b[0] - a[0]) / 2, 0.22, 0.13), MAHOG, r=0.02); cushion(m, ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, 0.75), ((b[0] - a[0]) / 2, 0.21, 0.055))
        cleat(m, *h.pt(-0.93, 1, s, -0.09, 0.03)); cleat(m, *h.pt(0.52, 1, s, -0.14, 0.05)); q = h.pt(-1, 0.6, s, -0.25); m.cyl((q[0] - 0.05, q[1], 0.14), (q[0] + 0.02, q[1], 0.14), 0.045, INOX, segs=8)
    soft(m, (-4.2, 0, 0.6), (0.24, 0.78, 0.15), MAHOG, r=0.02); cushion(m, (-4.2, 0, 0.78), (0.24, 0.77, 0.055)); soft(m, (-4.45, 0, 1.0), (0.05, 0.78, 0.17), SF(), r=0.04, pitch=-0.15)
    a = h.pt(-1, 1, 1); m.box((a[0] + 0.06, 0, a[2] + 0.016), (0.08, a[1], 0.018), MAHOG); stern_flag(m, -h.L / 2 + 0.1, 1.0); pulpit(m, h, 0.66, 0.12, posts=(3, 7), inset=0.09)
    p = (h.L / 2 * 0.62, 0, h.zs(0.62) + 0.09); m.cyl(p, add(p, (0, 0, 0.06)), 0.07, INOX, segs=10); m.tube([(x1 - 0.75, 0, 2.0), (x1 - 0.72, 0, 2.1), (x1 - 0.55, 0, 2.12)], [0.03, 0.05, 0.075], INOX, segs=8)
    stem(m, h, INOX, 0.016, over=0.01)
    return m, h

def cruiser(lod=False):
    """the little cabin cruiser: a moulded deck and cuddy, a raked wrap-round windscreen, a cockpit with its helm"""
    h = Fair(7.4, 2.5, 0.95, 0.45, 'v', ('point', 'transom'), (0.34, 0.03), sw=0.88, fine=2.5, pe=0.66, fore=(0.5, 1.9))
    st = (-0.32, -0.2); sole = 0.35; TOP = SA(0.75)
    def CP(u, v):
            x, y = F.outline(u, -0.25 - 0.0 * v, 2.75 - 1.0 * v, 1.0 - 0.12 * v, 0.55 - 0.1 * v, 3.2); k = 1 - (1 - v) ** 2; return (x, y, lerp(h.zs(max(x, 0) / (h.L / 2)) + 0.05, 1.42 - 0.1 * max(x, 0) / 2, k))
    def cuddy(m, segs, lod):
        P = CP
        F.surface(m, P, segs, 4 if not lod else 2, TOP)
        def R(u, v): x, y, z = P(u, 1.0); return (1.0 + (x - 1.0) * (1 - v), y * (1 - v), z + 0.05 * (1 - (1 - v) ** 2))
        F.surface(m, R, segs, 2 if not lod else 1, TOP)
    if lod:
        m = light_hull(h, st, SC(0.35), sole, deck_f=-0.1, deck_at=TOP); cuddy(m, 10, True); F.screen(m, 0.45, 0.95, 1.36, 0.42, segs=4); m.box((-2.6, 0, 0.6), (0.3, 0.95, 0.14), SF()); return m, h
    m = Mesh(); shell(m, h, 36, 7, st); moulded(m, h, sole, -0.1, shelf=0.2); deck(m, h, -0.1, 0.985, TOP, camber=0.07, lift=0.034, nf=14); cuddy(m, 30, False)
    planks(m, h, sole + 0.006, -0.97, -0.08, TEAK, inset=0.24, seams=4, n=8)
    F.screen(m, 0.5, 0.98, 1.36, 0.46, rake=0.55, wrap=0.75, at=col(0.10, 0.13, 0.14, 0.97), frame=INOX, segs=14)
    base = lambda u, k: (0.52 - 0.75 * u * u + 0.02 * k, u * (0.985 + 0.012 * k))              # the moulding it stands on, down to the deck
    us = [-1 + i / 9 for i in range(19)]
    for a, b in zip(us[:-1], us[1:]):
        (xa, ya), (xb, yb), (xc, yc), (xd, yd) = base(a, 1), base(b, 1), base(b, 2), base(a, 2); m.quad((xa, ya, 1.372), (xb, yb, 1.372), (xc, yc, 1.0), (xd, yd, 1.0), TOP); (xe, ye), (xf, yf) = base(a, -2), base(b, -2); m.quad((xa, ya, 1.372), (xb, yb, 1.372), (xf, yf, 1.372), (xe, ye, 1.372), TOP)
    for q in (1, -1): m.quad((-0.23, q * 1.0, 1.372), (-0.29, q * 0.95, 1.372), (-0.29, q * 0.95, 0.98), (-0.23, q * 1.0, 0.98), TOP)
    for u in (-0.36, 0.36): m.tube([(0.5 - 0.75 * (u / 0.98) ** 2, u, 1.37), (0.25 - 0.75 * (u / 0.98) ** 2, u * 0.93, 1.82)], 0.012, INOX, segs=4)
    m.quad((-0.27, -0.98, sole), (-0.27, 0.98, sole), (-0.27, 0.9, 1.4), (-0.27, -0.9, 1.4), TOP); m.quad((-0.285, 0.0, sole + 0.1), (-0.285, 0.5, sole + 0.1), (-0.285, 0.5, 1.3), (-0.285, 0.0, 1.3), col(0.13, 0.1, 0.09, 0.8))
    def U(x, v):                   # the outline's parameter where the cuddy's side is at x
        lo, hi = 0.02, 0.48
        for _ in range(24):
            k = (lo + hi) / 2
            if CP(k, v)[0] > x: lo = k
            else: hi = k
        return lo
    for s in (1, -1):              # the ports, in the cuddy's own skin
        for x in (0.25, 0.8, 1.3):
            b = [(x - 0.2, 0.30), (x + 0.02, 0.30), (x + 0.2, 0.30), (x + 0.15, 0.62), (x, 0.62), (x - 0.16, 0.62)]; q = []
            for a, v in b: p = CP(U(a, v), v); q.append((p[0], s * (p[1] + 0.006), p[2] + 0.008))
            m.quad(q[0], q[1], q[4], q[5], GLASS); m.quad(q[1], q[2], q[3], q[4], GLASS); m.tube(q + [q[0]], 0.010, INOX, segs=4, caps=False)
    # helm to starboard: dash, wheel, seat; the other seat; the bench aft
    soft(m, (-0.5, -0.5, 1.02), (0.22, 0.4, 0.2), TOP, r=0.05); m.quad((-0.73, -0.8, 1.06), (-0.73, -0.2, 1.06), (-0.66, -0.2, 1.2), (-0.66, -0.8, 1.2), DARK); wheel(m, (-0.8, -0.5, 1.05), 0.17, 0.35)
    for s in (1, -1): m.cyl((-1.3, s * 0.52, sole), (-1.3, s * 0.52, 0.8), 0.04, INOX, segs=7); cushion(m, (-1.3, s * 0.52, 0.86), (0.22, 0.24, 0.07)); soft(m, (-1.5, s * 0.52, 1.12), (0.05, 0.23, 0.24), SF(), r=0.045, pitch=-0.14)
    bench(m, -2.85, 0.8, 0.86, sole, d=0.27, back=True)
    pulpit(m, h, 0.12, 0.3, n=12, posts=(2, 5, 8, 11)); soft(m, (2.0, 0, 1.43), (0.24, 0.24, 0.02), col(0.1, 0.12, 0.13, 0.95), r=0.015)
    m.box((h.L / 2 * 0.985, 0, h.zs(0.985) + 0.045), (0.12, 0.04, 0.014), INOX); cleat(m, h.L / 2 * 0.88, 0, h.zs(0.88) + 0.06)
    for s in (1, -1):
        cleat(m, *h.pt(-0.88, 1, s, -0.1, 0.036)); m.box((-h.L / 2 - 0.2, s * 0.75, 0.24), (0.22, 0.38, 0.022), TEAK)          # the bathing platforms either side of the engine
        for y in (0.5, 1.0): m.cyl((-h.L / 2, s * y, 0.1), (-h.L / 2 - 0.3, s * y, 0.22), 0.014, INOX, segs=4)
    return m, h

def wheel(m, c, r, tilt=0.4, at=BLACK, spokes=3, facing=-1):
    ca, sa = math.cos(tilt), math.sin(tilt); P = lambda a, k=1.0: (c[0] + facing * sa * r * k * math.cos(a) * -1, c[1] + r * k * math.sin(a), c[2] + ca * r * k * math.cos(a))
    n = 14; m.tube([P(2 * math.pi * k / n) for k in range(n + 1)], 0.014, at, segs=5, caps=False)
    for k in range(spokes): m.cyl(c, P(2 * math.pi * k / spokes + math.pi), 0.009, INOX, segs=4, caps=False)
    m.cyl(c, add(c, (0.16, 0, -0.07)), 0.02, at, segs=5)

# ====================================================================== the work boats
def tyre(m, x, y, z, s, r=0.27):
    n = 12; m.tube([(x + r * 0.72 * math.cos(2 * math.pi * k / n), y + s * 0.06, z + r * 0.72 * math.sin(2 * math.pi * k / n)) for k in range(n + 1)], r * 0.28, RUBBER, segs=6, caps=False)
    m.cyl((x, y - s * 0.03, z + r * 0.8), (x, y - s * 0.16, z + r + 0.22), 0.012, ROPE, segs=4, caps=False)

def barge(lod=False):
    """the city's work barge: a steel hull with a deep hold behind its coaming, bollards and tyres, the wheelhouse aft"""
    h = Fair(10.5, 3.0, 0.85, 0.5, 'flat', ('point', 'transom'), (0.34, 0.1), sw=0.92, fine=4.2, pe=0.6, fore=(0.72, 1.5), flare=0.06)
    st = (-0.18, -0.08); hold = 0.3; WALL = SC(0.45); zt = 2.3
    glass = lambda x, y: abs(abs(y) - 0.0) > 0.03 and not (abs(abs(x + 3.9) - 0.5) < 0.05) and abs(x + 3.9) > 0.03
    if lod:
        m = light_hull(h, st, SC(0.2), hold, deck_f=0.72, deck_at=DECKGREY, aft_f=-0.62, seat_at=DECKGREY)
        F.house(m, -4.6, -3.25, 0.8, 0.78, 0.86, zt, [(1.55, WALL), (2.1, GLASS), (zt, WALL)], rake=0.06, tumble=0.03, roof=SB(0.5), roof_over=0.08, lod=True); m.box((-2.9, 0, 0.6), (0.3, 1.2, 0.3), WALL); return m, h
    m = Mesh(); shell(m, h, 34, 6, st); inside(m, h, hold, SC(0.2), ns=28, th=0.05); planks(m, h, hold, -0.62, 0.72, DECKGREY, seams=4, seam=col(0.2, 0.19, 0.18, 0.1))
    ribs(m, h, hold, SC(0.25), 0.62, -0.55, 0.66, w=0.07, d=0.06, th=0.05, seg=3)
    cap(m, h, SB(0.4), w=0.16, thick=0.04, out=0.03); rail(m, h, [(0.0, -0.13), (0.055, -0.115), (0.065, -0.075), (0.055, -0.035), (0.0, -0.02)], RUBBER); rail(m, h, [(0.0, -0.46), (0.03, -0.45), (0.03, -0.41), (0.0, -0.40)], SA(0.5), f0=-0.99, f1=0.86)
    deck(m, h, 0.72, 0.995, DECKGREY, camber=0.03, nf=7, rim=True, breast=SB(0.4)); deck(m, h, -1.0, -0.62, DECKGREY, camber=0.03, nf=6, rim=True, breast=SB(0.4))
    # the wheelhouse: windows all round in their rubber, a door aft, a visor over them, the horn and the search light
    F.house(m, -4.6, -3.25, 0.8, 0.78, 0.86, zt, [(1.55, WALL), (2.1, GLASS), (zt, WALL)], rake=0.06, tumble=0.03, roof=SB(0.5), roof_over=0.08, segs=40, even=True, crown=0.03, n=9.0, glass=glass)
    for z in (1.55, 2.1): m.tube([(x, y, z) for x, y in [F.outline(k / 36, -4.61, -3.24 - 0.06 * (z - 0.86), 0.785, 0.765, 9.0) for k in range(37)]], 0.014, RUBBER, segs=4, caps=False)
    m.quad((-4.62, -0.32, 0.9), (-4.62, 0.32, 0.9), (-4.62, 0.32, 2.15), (-4.62, -0.32, 2.15), SB(0.35)); m.quad((-4.626, -0.22, 1.55), (-4.626, 0.22, 1.55), (-4.626, 0.22, 2.05), (-4.626, -0.22, 2.05), GLASS); m.box((-4.635, 0.24, 1.45), (0.012, 0.015, 0.06), INOX)
    m.cyl((-3.3, -0.4, 2.42), (-3.3, -0.4, 2.52), 0.02, INOX, segs=5); m.tube([(-3.42, -0.4, 2.58), (-3.3, -0.4, 2.58), (-3.18, -0.4, 2.58)], [0.05, 0.095, 0.1], INOX, segs=9); m.cyl((-3.178, -0.4, 2.58), (-3.17, -0.4, 2.58), 0.085, LAMP, segs=9)
    m.tube([(-3.5, 0.35, 2.42), (-3.3, 0.35, 2.43), (-3.1, 0.35, 2.43)], [0.015, 0.02, 0.05], INOX, segs=7)
    # the engine casing with its grilles, the exhaust, the gas bottle, the winch
    soft(m, (-2.85, 0, 0.72), (0.36, 1.05, 0.42), WALL, r=0.04)
    for s in (1, -1):
        for k in range(4): m.box((-2.85, s * 1.056, 0.6 + 0.08 * k), (0.24, 0.006, 0.02), DARK)
    m.quad((-3.0, -0.5, 1.145), (-2.7, -0.5, 1.145), (-2.7, 0.5, 1.145), (-3.0, 0.5, 1.145), SB(0.35))
    m.tube([(-4.75, 0.62, 0.9), (-4.75, 0.62, 2.55), (-4.84, 0.62, 2.72)], 0.055, BLACK, segs=8); m.cyl((-4.75, 0.62, 1.3), (-4.75, 0.62, 2.2), 0.08, INOX, segs=9)
    for s in (1, -1):              # bollards, tyres, ring bolts and the liferaft's belt
        for x, f in ((4.35, 0.83), (-4.95, -0.945)): z = h.zs(f) + 0.04; y = s * (h.hb(f) - 0.32); m.cyl((x, y, z), (x, y, z + 0.24), 0.06, SB(0.4), segs=8); m.cyl((x, y, z + 0.24), (x, y, z + 0.27), 0.08, SB(0.4), segs=8)
        for f in (-0.42, 0.02, 0.45): p = h.pt(f, 1, s); tyre(m, p[0], p[1] + s * 0.03, p[2] - 0.35, s)
    n = 14; m.tube([(-3.95 + 0.27 * math.cos(2 * math.pi * k / n), 0.86, 1.22 + 0.27 * math.sin(2 * math.pi * k / n)) for k in range(n + 1)], 0.05, col(0.9, 0.32, 0.04, 0.4), segs=6, caps=False)
    m.cyl((3.75, -0.45, h.zs(.72) + 0.2), (3.75, 0.45, h.zs(.72) + 0.2), 0.1, GREYP, segs=9); m.cyl((3.75, -0.28, h.zs(.72) + 0.2), (3.75, 0.28, h.zs(.72) + 0.2), 0.14, ROPE, segs=10)
    for s in (1, -1): m.box((3.75, s * 0.45, h.zs(.72) + 0.13), (0.14, 0.03, 0.16), SB(0.4))
    coil(m, -1.95, -0.95, hold + 0.01, 0.2, 4); coil(m, 4.0, 0.6, h.zs(.76) + 0.05, 0.16)
    m.quad((-0.6, -1.25, hold + 0.02), (2.9, -1.2, hold + 0.02), (2.9, -0.95, hold + 0.02), (-0.6, -1.0, hold + 0.02), OAK)        # the boards for the barrows
    return m, h

def bragozzo(lod=False):
    """the lagoon fishing boat: a full round hull, planked decks, the little deckhouse, the winch, nets and boxes"""
    h = Fair(8.6, 2.9, 0.78, 0.4, 'round', ('point', 'transom'), (0.48, 0.14), sw=0.76, fine=2.3, pe=0.6, fore=(0.7, 2.0))
    st = (-0.21, -0.1); sole = 0.3; WALL = SC(0.45); x0, x1 = -2.8, -1.0
    if lod:
        m = light_hull(h, st, SC(0.25), sole, deck_f=0.42, deck_at=LARCH, seat_at=OAK)
        F.house(m, x0, x1, 0.86, 0.8, 0.32, 1.36, [(0.98, WALL), (1.22, GLASS), (1.36, WALL)], rake=0.15, roof=SB(0.5), roof_over=0.06, lod=True); m.cyl((1.4, 0, 0.8), (1.4, 0, 4.2), 0.06, OAK, segs=5); m.box((0.3, 0, 0.36), (0.75, 0.6, 0.06), OAK); return m, h
    m = Mesh(); shell(m, h, 34, 8, st); inside(m, h, sole, SC(0.25)); planks(m, h, sole, -0.98, 0.6, LARCH, seams=4); ribs(m, h, sole, OAK, 0.45, -0.94, 0.4, w=0.05, d=0.04)
    cap(m, h, OAK, w=0.14, thick=0.045, out=0.03); rail(m, h, [(0.0, -0.085), (0.04, -0.075), (0.05, -0.045), (0.04, -0.012), (0.0, -0.004)], OAK); rail(m, h, [(0.0, -0.27), (0.028, -0.262), (0.028, -0.232), (0.0, -0.225)], OAK, f0=-0.99, f1=0.93)
    a = h.pt(-1, 1, 1); m.box((a[0] + 0.02, 0, a[2] + 0.024), (0.06, a[1], 0.028), OAK); stem(m, h, OAK, 0.045, over=0.14); knees(m, h, OAK)
    deck(m, h, 0.42, 0.99, LARCH, camber=0.08, nf=9, plank=OAK, rim=True, breast=OAK)
    F.house(m, x0, x1, 0.86, 0.8, 0.32, 1.36, [(0.98, WALL), (1.22, GLASS), (1.36, WALL)], rake=0.15, tumble=0.05, roof=SB(0.5), roof_over=0.06, segs=36, even=True, n=7.0, crown=0.05,
            glass=lambda x, y: abs(((x - x0) / 0.6) % 1 - 0.5) < 0.34 if abs(y) > 0.6 else abs(y) < 0.55 and x > -2)
    m.quad((x0 - 0.02, -0.28, sole), (x0 - 0.02, 0.28, sole), (x0 - 0.02, 0.28, 1.28), (x0 - 0.02, -0.28, 1.28), WALNUT)
    m.cyl((1.4, 0, 0.75), (1.4, 0, 4.2), 0.06, OAK, segs=9); m.cyl((1.4, 0, 4.2), (1.4, 0, 4.24), 0.075, OAK, segs=9); m.cyl((1.38, 0, 1.35), (-0.75, 0.0, 2.35), 0.04, OAK, segs=7)      # mast and derrick
    for p in ((3.9, 0, h.zs(0.9) + 0.05), h.pt(0.28, 1, 1, -0.05, 0.04), h.pt(0.28, 1, -1, -0.05, 0.04), (-0.72, 0, 2.36)): m.cyl((1.4, 0, 4.1), p, 0.007, DARK, segs=3, caps=False)
    m.cyl((-0.72, 0, 2.33), (-0.72, 0, 1.6), 0.007, DARK, segs=3); m.box((-0.72, 0, 1.55), (0.02, 0.03, 0.05), INOX)
    # the hatch over the fish hold, the net winch, boxes of ice, nets with their floats, the tiller aft
    soft(m, (0.25, 0, 0.2 + 0.05), (0.78, 0.62, 0.09), OAK, r=0.015)
    for k in (-1, 0, 1): m.box((0.25 + 0.38 * k, 0, 0.345), (0.006, 0.6, 0.004), DARK)
    m.cyl((1.05, -0.95, 0.62), (1.05, 0.95, 0.62), 0.035, INOX, segs=6); m.cyl((1.05, -0.4, 0.62), (1.05, 0.4, 0.62), 0.16, col(0.12, 0.3, 0.2, 0.05), segs=11)
    for s in (1, -1):
        m.cyl((1.05, s * 0.44, 0.62), (1.05, s * 0.47, 0.62), 0.24, GREYP, segs=12); m.box((1.05, s * 0.6, 0.46), (0.05, 0.03, 0.17), GREYP)
        cleat(m, *h.pt(-0.88, 1, s, -0.07, 0.045)); q = h.pt(0.36, 1, s, -0.07, 0.04); m.cyl(q, add(q, (0, 0, 0.14)), 0.032, OAK, segs=7); p = h.pt(-0.05, 1, s); tyre(m, p[0], p[1] + s * 0.02, p[2] - 0.33, s, 0.22)
    r = random.Random(5)
    for k in range(3): soft(m, (-0.55 + 0.02 * k, 0.98, sole + 0.09 + 0.17 * k), (0.28, 0.19, 0.08), [col(0.1, 0.35, 0.65, 0.3), col(0.85, 0.85, 0.82, 0.25), col(0.1, 0.35, 0.65, 0.3)][k], r=0.02)
    for k in range(7): soft(m, (2.35 + r.uniform(-0.3, 0.3), r.uniform(-0.4, 0.4), h.zs(0.56) + 0.16 + r.uniform(0, 0.06)), (0.24, 0.2, 0.09), col(0.10, 0.26, 0.2, 0.03), r=0.08, yaw=r.uniform(0, 3))
    for k in range(6): a = 1.05 * k; soft(m, (2.35 + 0.42 * math.cos(a), 0.45 * math.sin(a), h.zs(0.56) + 0.17), (0.055, 0.04, 0.04), col(0.9, 0.4, 0.05, 0.3), r=0.03)
    m.tube([(-h.L / 2 - 0.02, 0, 0.95), (-3.95, 0, 1.0), (-3.35, 0.05, 1.12)], [0.035, 0.032, 0.022], OAK, segs=6); m.box((-h.L / 2 - 0.12, 0, 0.35), (0.13, 0.03, 0.62), OAK)
    seat(m, h, -0.93, 0.5, OAK, w=0.3); bitt(m, h.L / 2 * 0.82, 0, h.zs(0.82) + 0.07, hgt=0.28, r=0.055); coil(m, h.L / 2 * 0.72, -0.3, h.zs(0.72) + 0.07, 0.15)
    return m, h

# ====================================================================== shared parts
def outboard(hp, cowl, cell, tiller):
    """an outboard as they are: a tall cowling raked aft over its dark tray, the leg, the anti-ventilation plate, the
    bullet of the gears with its skeg and a three-bladed propeller; origin at the transom clamp, size from the power"""
    m = Mesh(); s = 0.55 + 0.45 * min(1.0, math.log(hp / 2.5 + 1) / math.log(81)); shaft = 0.45 + 0.35 * s
    ch, cl, cw = 0.46 * s, 0.60 * s, 0.37 * s; cx = -0.22 * s - cl / 2 + 0.05; z0 = 0.10; grey = col(0.12, 0.12, 0.13, 0.45)
    prof = [(0.0, 0.86, 0.90), (0.07, 0.97, 0.98), (0.35, 1.0, 1.0), (0.62, 0.97, 0.98), (0.84, 0.86, 0.88), (0.95, 0.66, 0.68), (1.0, 0.36, 0.38)]
    n = 20
    def ring(u, kl, kw):
        x = cx - 0.10 * cl * u; return [(x + p[0], p[1], z0 + ch * u * (1.0 + 0.10 * (0.5 - (p[0] / cl)) * u)) for p in [(lambda q: (q[0] - 0.0, q[1]))(F.outline(k / n, -cl / 2 * kl, cl / 2 * kl, cw / 2 * kw, cw / 2 * kw * 0.86, 3.4)) for k in range(n)]]
    rows = [ring(*p) for p in prof]; cen = (cx, 0, z0 + ch * 0.4)
    def nn(j, k):
        a = rows[j][(k + 1) % n]; b = rows[j][k - 1]; c = rows[min(j + 1, len(rows) - 1)][k]; d = rows[max(j - 1, 0)][k]; v = cross(sub(a, b), sub(c, d)); v = norm(v) if dot(v, v) > 1e-16 else (0, 0, 1)
        return v if dot(v, sub(rows[j][k], cen)) > 0 else mul(v, -1)
    for j in range(len(rows) - 1):
        for k in range(n):
            k2 = (k + 1) % n; at = grey if j == 0 else cowl
            m.squad([rows[j][k], rows[j][k2], rows[j + 1][k2], rows[j + 1][k]], [nn(j, k), nn(j, k2), nn(j + 1, k2), nn(j + 1, k)], at)
    top = rows[-1]; tc = (cx - 0.1 * cl, 0, top[0][2] + 0.01)
    for k in range(n): m.vert(tc, (0, 0, 1), (0, 0), cowl); m.vert(top[k], (0, 0, 1), (0, 0), cowl); m.vert(top[(k + 1) % n], (0, 0, 1), (0, 0), cowl)
    m.box((cx - 0.10 * cl * 0.9 - cl * 0.36, 0, z0 + ch * 0.86), (0.02 * s, cw * 0.24, 0.022 * s), DARK, pitch=0.5)          # the air intake
    soft(m, (cx + 0.02, 0, z0 - 0.045 * s), (cl * 0.40, cw * 0.36, 0.06 * s), grey, r=0.03 * s, bottom=True)                     # the tray under it
    u0, v0, u1, v1 = cell; lw, lh = cl * 0.62, ch * 0.30; zc = z0 + ch * 0.42; dx = -0.10 * cl * 0.42
    for q in (1, -1):
        y0 = q * (cw / 2 * 0.955 + 0.004); P = lambda a, b: (cx + dx + a * q, y0 + q * 0.010, zc + b)
        m.quad(P(lw / 2, -lh / 2), P(-lw / 2, -lh / 2), P(-lw / 2, lh / 2), P(lw / 2, lh / 2), (300.0, 1, 1, 1), ((u0, v1), (u1, v1), (u1, v0), (u0, v0)))
    # bracket on the transom, swivel, leg (a foil), plates, gearcase, skeg
    for q in (1, -1): m.box((-0.03, q * 0.075 * s, -0.06), (0.05, 0.014, 0.12), grey); m.cyl((0.02, q * 0.075 * s, -0.1), (0.06, q * 0.075 * s, -0.1), 0.012, INOX, segs=5)
    m.cyl((-0.11, 0, -0.2 * s), (-0.09, 0, 0.09), 0.04 * s, grey, segs=8); lx = cx + 0.08
    def foil(z, c, w): return [(lx + c * a, w * b, z) for a, b in ((0.5, 0.0), (0.3, 0.8), (0.0, 1.0), (-0.5, 0.05), (0.0, -1.0), (0.3, -0.8))]
    secs = [(0.02, 0.30 * s, 0.075 * s), (-shaft * 0.45, 0.22 * s, 0.05 * s), (-shaft + 0.03, 0.20 * s, 0.035 * s), (-shaft - 0.05 * s, 0.22 * s, 0.03 * s)]
    fo = [foil(*q) for q in secs]
    for a, b in zip(fo[:-1], fo[1:]):
        for k in range(6): m.quad(a[k], a[(k + 1) % 6], b[(k + 1) % 6], b[k], cowl if a is not fo[0] else grey)
    m.box((lx - 0.06 * s, 0, -shaft + 0.03), (0.21 * s, 0.10 * s, 0.007), cowl); m.box((lx - 0.0 * s, 0, -shaft * 0.55), (0.13 * s, 0.075 * s, 0.006), cowl)
    zg = -shaft - 0.08 * s; m.tube([(lx + 0.24 * s, 0, zg), (lx + 0.19 * s, 0, zg), (lx + 0.05 * s, 0, zg), (lx - 0.16 * s, 0, zg)], [0.008, 0.035 * s, 0.056 * s, 0.05 * s], cowl, segs=9)
    m.quad((lx + 0.10 * s, 0, zg - 0.04 * s), (lx - 0.10 * s, 0, zg - 0.04 * s), (lx - 0.09 * s, 0, zg - 0.18 * s), (lx - 0.02 * s, 0, zg - 0.18 * s), cowl)
    px = lx - 0.2 * s; m.tube([(px + 0.05 * s, 0, zg), (px - 0.05 * s, 0, zg), (px - 0.08 * s, 0, zg)], [0.04 * s, 0.034 * s, 0.01 * s], STEEL, segs=8)
    for k in range(3):
        a = 2 * math.pi * k / 3 + 0.3; R = lambda r, d, x: (px + x * s, r * s * math.cos(a + d), zg + r * s * math.sin(a + d))
        m.quad(R(0.03, -0.5, 0.03), R(0.115, -0.42, 0.028), R(0.125, 0.25, -0.012), R(0.03, 0.5, -0.03), STEEL)
    if tiller:
        m.tube([(cx + cl * 0.46, 0.03, z0 + 0.02), (cx + cl / 2 + 0.28 * s, 0.05, z0 + 0.06), (cx + cl / 2 + 0.42 * s, 0.06, z0 + 0.08)], 0.02 * s + 0.004, grey, segs=6); m.tube([(cx + cl / 2 + 0.42 * s, 0.06, z0 + 0.08), (cx + cl / 2 + 0.62 * s, 0.07, z0 + 0.10)], 0.027 * s, RUBBER, segs=7)
    elif hp > 20: m.tube([(-0.02, 0.05, 0.02), (0.18, 0.12, -0.02), (0.3, 0.16, -0.16)], 0.018, BLACK, segs=5)
    return m

def console(w=0.62, h=0.95):
    """the steering console: a moulded pod, dash with dials and the plotter, the wheel, throttle, a curved screen with its
    grab rail, and the leaning post behind"""
    m = Mesh(); hw = w / 2
    pr = [(0.30, 0.0), (0.34, 0.45), (0.28, 0.86), (0.18, h), (-0.10, h - 0.02), (-0.24, h - 0.20), (-0.25, 0.62), (-0.18, 0.55), (-0.18, 0.0)]          # the pod's side
    ins = lambda z: 0.0 if z < 0.7 else 0.03 * (z - 0.7) / 0.25
    for a, b in zip(pr, pr[1:]): m.quad((a[0], -hw + ins(a[1]), a[1]), (a[0], hw - ins(a[1]), a[1]), (b[0], hw - ins(b[1]), b[1]), (b[0], -hw + ins(b[1]), b[1]), SA(0.75) if b[1] > 0.6 or a[0] > 0 else SA(0.6))
    for s in (1, -1):
        c = (0.05, s * hw, 0.45)
        for a, b in zip(pr, pr[1:] + pr[:1]): m.tri(c, (a[0], s * (hw - ins(a[1])), a[1]), (b[0], s * (hw - ins(b[1])), b[1]), SA(0.75))
    dash = lambda u, y, o=0.004: (lerp(-0.10, -0.24, u) - o, y, lerp(h - 0.02, h - 0.20, u) + o)
    m.quad(dash(0.06, -hw + 0.06), dash(0.06, hw - 0.06), dash(0.94, hw - 0.06), dash(0.94, -hw + 0.06), DARK); m.quad(dash(0.15, -0.02, 0.008), dash(0.15, 0.2, 0.008), dash(0.85, 0.2, 0.008), dash(0.85, -0.02, 0.008), col(0.05, 0.22, 0.32, 0.95))
    for y in (-0.10, -0.19): p = dash(0.35, y, 0.01); m.cyl(p, add(p, (-0.008, 0, 0.008)), 0.034, CHROME, segs=9); m.cyl(add(p, (-0.008, 0, 0.008)), add(p, (-0.010, 0, 0.010)), 0.028, WHITE, segs=9)
    wheel(m, (-0.36, -0.05, h - 0.17), 0.17, 0.5); m.tube([(-0.1, -hw + 0.05, h), (-0.13, -hw + 0.05, h + 0.1), (-0.14, -hw + 0.09, h + 0.11)], [0.014, 0.012, 0.018], BLACK, segs=5)
    scr = col(0.20, 0.26, 0.28, 0.97); P = lambda u, v: (0.27 - 0.20 * u * u - 0.17 * v, u * (hw - 0.02) * (1 - 0.06 * v), h - 0.03 + (0.40 - 0.10 * u * u) * v); us = [-1 + k / 4 for k in range(9)]
    for a, b in zip(us[:-1], us[1:]): m.quad(P(a, 0), P(b, 0), P(b, 1), P(a, 1), scr)
    m.tube([P(u, 1) for u in us], 0.009, CHROME, segs=5); m.tube([(-0.02, -hw - 0.02, h - 0.25)] + [add(P(u, 1.12), (0.02, 0.03 * u, 0)) for u in us] + [(-0.02, hw + 0.02, h - 0.25)], 0.013, INOX, segs=6)
    m.quad((0.345, -0.18, 0.12), (0.345, 0.18, 0.12), (0.335, 0.18, 0.5), (0.335, -0.18, 0.5), SB(0.6))
    for s in (1, -1):              # the leaning post
        m.tube([(-0.58, s * 0.26, 0), (-0.66, s * 0.26, 0.66)], 0.017, INOX, segs=6); m.tube([(-0.92, s * 0.26, 0), (-0.86, s * 0.26, 0.66)], 0.017, INOX, segs=6); m.cyl((-0.60, s * 0.26, 0.16), (-0.91, s * 0.26, 0.16), 0.012, INOX, segs=5)
    cushion(m, (-0.76, 0, 0.72), (0.18, 0.33, 0.06)); m.tube([(-0.92, -0.28, 0.68), (-0.99, -0.28, 0.92), (-0.99, 0.28, 0.92), (-0.92, 0.28, 0.68)], 0.014, INOX, segs=5); soft(m, (-0.985, 0, 0.89), (0.03, 0.25, 0.07), SF(), r=0.028)
    soft(m, (-0.76, 0, 0.24), (0.15, 0.22, 0.15), WHITE, r=0.025); m.box((-0.76, 0, 0.36), (0.153, 0.223, 0.006), DARK)                                            # the cool box
    return m

def enginebox():
    m = Mesh(); soft(m, (0, 0, 0.26), (0.55, 0.44, 0.26), SC(0.4), r=0.025); soft(m, (0, 0, 0.55), (0.58, 0.47, 0.03), wood(0.5, 0.35, 0.2), r=0.015, bottom=True)
    for y in (-0.16, 0.16): m.box((0, y, 0.582), (0.56, 0.005, 0.003), DARK)
    for s in (1, -1):
        for k in range(4): m.box((0.0, s * 0.442, 0.18 + 0.07 * k), (0.2, 0.006, 0.014), DARK)
        m.tube([(s * 0.3, -0.03, 0.585), (s * 0.3, -0.02, 0.62), (s * 0.3, 0.1, 0.62), (s * 0.3, 0.11, 0.585)], 0.009, INOX, segs=5)
    m.tube([(-0.5, 0.3, 0.55), (-0.52, 0.3, 0.9), (-0.60, 0.3, 0.96)], 0.022, BLACK, segs=6); return m

def crates(n, seed):
    """the boxes of a working boat: slatted fruit crates and open plastic ones, with something in them"""
    m = Mesh(); r = random.Random(seed); cols = [col(0.75, 0.18, 0.12, 0.3), col(0.15, 0.35, 0.65, 0.3), col(0.9, 0.75, 0.2, 0.3), LARCH, col(0.85, 0.85, 0.82, 0.2)]; load = [col(0.85, 0.36, 0.05, 0.3), col(0.55, 0.06, 0.05, 0.4), col(0.18, 0.4, 0.1, 0.1), col(0.8, 0.78, 0.72, 0.1)]
    for i in range(n):
        x = (i % 3) * 0.62 - 0.6 + r.uniform(-0.04, 0.04); y = (i // 3 % 2) * 0.7 - 0.35 + r.uniform(-0.04, 0.04); z = (i // 6) * 0.31; c = r.choice(cols); a = r.uniform(-0.09, 0.09); ca, sa = math.cos(a), math.sin(a)
        W = lambda q: (x + q[0] * ca - q[1] * sa, y + q[0] * sa + q[1] * ca, z + q[2]); hx, hy, hz = 0.27, 0.31, 0.30; covered = i + 6 < n
        for zz in ((0.05, 0.075), (0.15, 0.075), (0.25, 0.075)) if c is LARCH else ((0.15, 0.28),):
            z0, z1 = zz[0] - zz[1] / 2 + 0.01, zz[0] + zz[1] / 2 + 0.01
            for s in (1, -1): m.quad(W((-hx, s * hy, z0)), W((hx, s * hy, z0)), W((hx, s * hy, z1)), W((-hx, s * hy, z1)), c); m.quad(W((s * hx, -hy, z0)), W((s * hx, hy, z0)), W((s * hx, hy, z1)), W((s * hx, -hy, z1)), c)
        for sx in (1, -1):
            for sy in (1, -1): p = W((sx * (hx - 0.01), sy * (hy - 0.01), 0.0)); m.box((p[0], p[1], z + 0.15), (0.022, 0.022, 0.15), c, yaw=a)
        if covered: continue
        g = r.choice(load); m.quad(W((-hx, -hy, 0.2)), W((hx, -hy, 0.2)), W((hx, hy, 0.2)), W((-hx, hy, 0.2)), g)
        for k in range(9): p = W((-0.17 + 0.17 * (k % 3), -0.2 + 0.2 * (k // 3), 0.22 + r.uniform(0, 0.02))); soft(m, p, (0.075, 0.085, 0.05), g, r=0.045)
    return m

def cover(h, lift=0.16):
    """the canvas over an open boat: a ridge on its props with the cloth sagging between them, tied down all round"""
    m = Mesh(); fs = stations(26); vs = [-1, -0.72, -0.4, 0.0, 0.4, 0.72, 1]
    def P(f, v):
        x, y, z = h.section(f, 1); k = max(0.0, 1 - abs(f) ** 4) ; sag = 0.035 * k * math.sin(f * 9.4) ** 2; a = abs(v)
        return (x, v * (y + 0.028) + h.yoff(f), z + 0.045 + (lift * k + 0.01) * (1 - a ** 1.4) - sag * (1 - abs(a - 0.5)) if a < 1 else z - 0.055)
    def N(f, v):
        e = 0.012; a = sub(P(min(f + e, 1), v), P(max(f - e, -1), v)); b = sub(P(f, min(v + 0.05, 1)), P(f, max(v - 0.05, -1))); n = cross(a, b); n = norm(n) if dot(n, n) > 1e-14 else (0, 0, 1); return n if n[2] > 0 else mul(n, -1)
    for a, b in zip(fs[:-1], fs[1:]):
        for v0, v1 in zip(vs[:-1], vs[1:]): m.squad([P(a, v0), P(b, v0), P(b, v1), P(a, v1)], [N(a, v0), N(b, v0), N(b, v1), N(a, v1)], SE(0.12))
    for s in (1, -1):              # its hem and the ties
        m.tube([add(P(f, s), (0, s * 0.004, 0)) for f in fs], 0.011, ROPE, segs=4, caps=False)
        for k in range(9): f = -0.8 + 0.2 * k; p = P(f, s); m.cyl(add(p, (0, s * 0.005, 0.01)), (p[0] + 0.05, h.pt(f, 0.72, s)[1] + s * 0.01, h.section(f, 0.72)[2]), 0.007, ROPE, segs=3, caps=False)
    return m

def person(pose):
    """someone aboard: origin at the feet, facing +X. Paint slots: A shirt, B trousers, C skin, D hair.
    'stand' (at the helm or the oar) or 'sit' (z = 0 is the seat, legs forward)"""
    m = Mesh(); sit = pose == 'sit'; hip = 0.0 if sit else 0.9; sh = SB(0.12); shirt = SA(0.1); skin = SC(0.18); shoe = col(0.07, 0.06, 0.055, 0.35)
    def limb(ps, at, segs=8, capt=True): m.tube([p[:3] for p in ps], [p[3] for p in ps], at, segs=segs, caps=capt)
    def loft(rings, at, segs=12):
        """rings of (x, z, half depth, half width)"""
        pt = lambda r, k: (r[0] + r[2] * math.cos(2 * math.pi * k / segs), r[3] * math.sin(2 * math.pi * k / segs), r[1])
        for a, b in zip(rings[:-1], rings[1:]):
            for k in range(segs):
                q = [pt(a, k), pt(a, k + 1), pt(b, k + 1), pt(b, k)]; nn = [norm((math.cos(2 * math.pi * j / segs) / r[2], math.sin(2 * math.pi * j / segs) / r[3], (a[3] - b[3]) / max(b[1] - a[1], 0.01) / max(r[3], 0.02) * 0.5)) for r, j in ((a, k), (a, k + 1), (b, k + 1), (b, k))]; m.squad(q, nn, at)
        for r, up in ((rings[0], -1), (rings[-1], 1)):
            for k in range(segs): m.tri((r[0], 0, r[1]), pt(r, k), pt(r, k + 1), at)
    for s in (1, -1):
        if sit: limb([(-0.04, s * 0.09, 0.07, 0.085), (0.2, s * 0.105, 0.075, 0.08), (0.43, s * 0.11, 0.065, 0.06), (0.46, s * 0.11, -0.02, 0.058), (0.45, s * 0.105, -0.2, 0.056), (0.43, s * 0.1, -0.37, 0.05)], sh); fx, fz = 0.43, -0.45
        else: limb([(0.0, s * 0.085, hip + 0.02, 0.09), (0.02, s * 0.1, 0.68, 0.082), (0.03, s * 0.105, 0.48, 0.06), (0.01, s * 0.11, 0.3, 0.058), (-0.01, s * 0.11, 0.08, 0.05)], sh); fx, fz = 0.0, 0.0
        soft(m, (fx + 0.05, s * 0.11, fz + 0.045), (0.13, 0.046, 0.043), shoe, r=0.035)
    loft([(-0.01, hip - 0.04, 0.105, 0.155), (0.0, hip + 0.08, 0.108, 0.158)], sh); m.tube([(0.115 * math.cos(2 * math.pi * k / 12), 0.163 * math.sin(2 * math.pi * k / 12), hip + 0.085) for k in range(13)], 0.014, shoe, segs=4, caps=False)
    loft([(0.0, hip + 0.06, 0.115, 0.165), (0.0, hip + 0.2, 0.11, 0.155), (0.01, hip + 0.36, 0.125, 0.18), (0.0, hip + 0.48, 0.118, 0.195), (-0.01, hip + 0.55, 0.09, 0.165), (-0.01, hip + 0.59, 0.06, 0.075)], shirt)
    for s in (1, -1):
        limb([(-0.01, s * 0.185, hip + 0.505, 0.062), (0.03, s * 0.225, hip + 0.38, 0.053), (0.09, s * 0.235, hip + 0.25, 0.046)], shirt); limb([(0.09, s * 0.235, hip + 0.25, 0.042), (0.22, s * 0.21, hip + 0.24, 0.038), (0.35, s * 0.17, hip + 0.27, 0.028)], skin); soft(m, (0.395, s * 0.16, hip + 0.275), (0.05, 0.022, 0.04), skin, r=0.018, bottom=True)
    m.cyl((-0.01, 0, hip + 0.56), (0.005, 0, hip + 0.68), 0.052, skin, segs=9)
    hx, hz = 0.015, hip + 0.727
    def head(k, b0, b1, a0, a1, at, seg=12, rows=7):
        def P(a, b):
            c = math.cos(a); jaw = 1 - 0.18 * max(0.0, -math.sin(a)) ; return (hx + k * 0.104 * c * math.cos(b) * jaw + (0.012 if math.sin(a) < 0 and math.cos(b) > 0 else 0), k * 0.078 * c * math.sin(b) * jaw, hz + k * 0.122 * math.sin(a))
        for i in range(rows):
            for j in range(seg):
                a, a2 = lerp(a0, a1, i / rows), lerp(a0, a1, (i + 1) / rows); b, b2 = lerp(b0, b1, j / seg), lerp(b0, b1, (j + 1) / seg); q = [(a, b), (a, b2), (a2, b2), (a2, b)]; m.squad([P(*t) for t in q], [(math.cos(t[0]) * math.cos(t[1]), math.cos(t[0]) * math.sin(t[1]), math.sin(t[0])) for t in q], at)
    pi = math.pi; head(1.0, 0, 2 * pi, -pi / 2, pi / 2, skin); head(1.09, 0, 2 * pi, 0.62, pi / 2, SD(0.15), rows=3); head(1.08, pi * 0.52, pi * 1.48, -0.45, 0.62, SD(0.15), seg=8, rows=3)
    m.box((hx + 0.103, 0, hz - 0.014), (0.011, 0.009, 0.016), skin)
    for s in (1, -1): m.box((hx + 0.093, s * 0.032, hz + 0.018), (0.006, 0.012, 0.006), DARK); m.box((hx, s * 0.08, hz - 0.005), (0.016, 0.01, 0.026), skin)
    return m

MADE = dict(gondola=gondola, sandolo=sandolo, sciopon=sciopon, dinghy=dinghy, barchino=barchino, topa=topa, motoscafo=motoscafo, rib=rib, cruiser=cruiser,
            barge=barge, puparin=puparin, caorlina=caorlina, bragozzo=bragozzo, lancia=lancia, passera=passera)

def settle(lines, hulls):
    """the plates, fenders and mooring lines of the classic boats put back against their new sides"""
    out = []
    for l in lines:
        s = l.split(' | ') if not l.startswith('#') else [l]
        name = s[0].split()[1] if len(s) > 2 else ''
        if name not in hulls: out.append(l); continue
        h = hulls[name]; parts = []
        for q in s[2].split():
            n, t = q.split('@'); v = [float(a) for a in t.split(',')]; f = v[0] / (h.L / 2); side = 1 if v[1] >= 0 else -1
            if n.startswith('reg_'):
                z = v[2]; y = max(h.y_at(f + d / (h.L / 2), z + e) for d in (-0.2, 0, 0.2) for e in (-0.05, 0.05)) + 0.012; a, b = h.y_at(f + 0.2 / (h.L / 2), z), h.y_at(f - 0.2 / (h.L / 2), z); run = math.atan2(a - b, 0.4)
                q = '%s@%.3f,%.3f,%.3f,%.4f,0' % (n, v[0], side * y + h.yoff(f), z, run if side > 0 else math.pi - run)
            elif n.startswith('fender_'): q = '%s@%.3f,%.3f,%.3f,0,0' % (n, v[0], h.hb(f) + 0.14 + h.yoff(f), h.zs(f))
            elif n.startswith('line_'): q = '%s@%.3f,%.3f,%.3f,0,0' % (n, v[0], h.hb(f) * 0.85 + h.yoff(f), h.zs(f) + 0.03)
            elif n == 'antenna' and name == 'cruiser': q = 'antenna@-1.600,-1.120,1.010,0,0'
            elif n == 'antenna' and name == 'motoscafo': q = 'antenna@-1.350,-0.620,1.980,0,0'
            elif n == 'navlight' and name == 'cruiser': q = 'navlight_short@0.240,0,1.800,0,0'
            parts.append(q)
        s[2] = ' '.join(parts); out.append(' | '.join(s))
    return out

if __name__ == '__main__':
    OUT = _ARGS[0] if _ARGS else B.OUT; ONLY = _ARGS[1].split(',') if len(_ARGS) > 1 else None
    P = os.path.join(OUT, 'parts'); hulls = {}; n = {}
    def save(name, m): n[name] = m.write(os.path.join(P, name + '.mesh'))
    for k, fn in MADE.items():
        if ONLY and k not in ONLY: hulls[k] = fn(True)[1]; continue
        m, h = fn(); save('hull_' + k, m); save('hull_' + k + '_lod', fn(True)[0]); hulls[k] = h
        save('cover_' + k, cover(h, 0.16 if h.D < 0.45 else 0.24)); save('deck_' + k, B.deck_cap(h))
    if not ONLY or 'parts' in ONLY:
        import tempfile
        cells = B.decals(os.path.join(tempfile.mkdtemp(), 'd.png'), [])
        for hp in B.HP_LIST:
            for cname, cowl, _ in B.COWLS:
                if hp == 115 and cname == 'black': continue                  # the one modelled in Blender
                save('ob_%g_%s' % (hp, cname), outboard(hp, col(*cowl, 0.75), cells[('hp', hp, cname)], hp <= 20))
        save('console', console()); save('enginebox', enginebox()); save('person_stand', person('stand')); save('person_sit', person('sit'))
        for i in range(3): save('crates_%d' % i, crates(6 + 3 * i, 40 + i))
    c = os.path.join(OUT, 'catalog.txt'); L = open(c).read().split('\n'); open(c, 'w').write('\n'.join(settle(L, hulls)))
    print({k: v for k, v in n.items() if not k.startswith(('cover', 'deck', 'ob_'))})
    print({k: v for k, v in n.items() if k.startswith('ob_')})
