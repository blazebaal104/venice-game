"""The police boats of the lagoon, after photographs of the real ones (Wikimedia Commons: Polizia Locale RV07506, the Polizia's
'volanti lagunari', the Carabinieri's N 107, the Guardia di Finanza's launches and patrol vessels at the Giudecca, the Squalo of the
squadra nautica, police RIBs and jet skis): nine kinds, from the inflatable tender to the patrol vessel. No crests: only the words.

The four that were there before (polizia_locale, polizia, carabinieri, guardia_finanza) keep their lengths and beams, so whatever holds
them is as it was. The new ones have the family 'police' in the catalogue, which nothing picks by lot; core/PoliceFleet says where they are.
Run: python3 police.py [boats assets dir] [name,name...]     writes its meshes, and its own lines of catalog.txt
"""
import math, os, sys
if __name__ == '__main__': _ARGS = sys.argv[1:]; sys.argv = sys.argv[:1]
import boats as B, fleet50 as F, classic as C
from boats import (Mesh, SA, SB, SC, SD, SE, SF, STEEL, BLACK, RUBBER, GLASS, ROPE, TEAK, WHITE, col, wood, sub, add, mul, cross, dot, norm, lerp, sstep, stations)
from classic import Fair, shell, inside, planks, rail, cap, soft, cushion, bench, deck, cleat, coil, pulpit, light_hull, wheel, stern_flag, width, normal, INOX, DARK, GREYP, LAMP, RED, GREEN
import numpy as np, mapbox_earcut as earcut
from fontTools.ttLib import TTFont
from fontTools.pens.recordingPen import DecomposingRecordingPen

BLUE = F.BLUE_LAMP; DGLASS = col(0.03, 0.045, 0.055, 0.97)
GEL = col(0.90, 0.91, 0.91, 0.75); NAVY = col(0.010, 0.016, 0.042, 0.75); ROYAL = col(0.010, 0.038, 0.26, 0.75); SKY = col(0.022, 0.095, 0.33, 0.72); GDF = col(0.38, 0.40, 0.41, 0.5)          # (as light: the game's paints are linear, so they look darker in Blender's preview)
REDP = col(0.62, 0.035, 0.03, 0.7); ORANGE = col(0.92, 0.22, 0.03, 0.35); TUBE = col(0.045, 0.047, 0.052, 0.22); LETTER = col(0.93, 0.93, 0.92, 0.45); ANTIF = col(0.05, 0.06, 0.09, 0.2)

# ------------------------------------------------------------------ words, cut out of the paint: triangles, so they are sharp from any distance
_FONT = TTFont('/usr/share/fonts/truetype/google-fonts/Poppins-Bold.ttf'); _GS = _FONT.getGlyphSet(); _CMAP = _FONT.getBestCmap(); _CAP = 700.0
def glyph(ch):
    pen = DecomposingRecordingPen(_GS); _GS[_CMAP[ord(ch)]].draw(pen); rings = []; cur = []
    for op, a in pen.value:
        if op == 'moveTo': cur = [a[0]]
        elif op == 'lineTo': cur.append(a[0])
        elif op in ('qCurveTo', 'curveTo'):
            p0 = cur[-1]; q = [p0] + list(a)
            if op == 'qCurveTo':
                for i in range(1, len(q) - 1):
                    s = cur[-1]; e = q[i + 1] if i == len(q) - 2 else ((q[i][0] + q[i + 1][0]) / 2, (q[i][1] + q[i + 1][1]) / 2)
                    for t in (0.5, 1.0): cur.append(tuple((1 - t) ** 2 * s[k] + 2 * t * (1 - t) * q[i][k] + t * t * e[k] for k in (0, 1)))
            else:
                for t in (0.34, 0.67, 1.0): cur.append(tuple((1 - t) ** 3 * q[0][k] + 3 * t * (1 - t) ** 2 * q[1][k] + 3 * t * t * (1 - t) * q[2][k] + t ** 3 * q[3][k] for k in (0, 1)))
        elif op in ('closePath', 'endPath'):
            if len(cur) > 2: rings.append([p for i, p in enumerate(cur) if math.dist(p, cur[i - 1]) > 1.0])
            cur = []
    area = lambda r: sum(a[0] * b[1] - b[0] * a[1] for a, b in zip(r, r[1:] + r[:1])) / 2
    outer = max(rings, key=lambda r: abs(area(r))); sg = area(outer) > 0; groups = [[r] for r in rings if (area(r) > 0) == sg]
    for r in rings:
        if (area(r) > 0) != sg:
            g = min(groups, key=lambda g: math.dist(np.mean(g[0], 0), np.mean(r, 0))); g.append(r)
    out = []
    for g in groups:
        v = np.array([p for r in g for p in r], np.float64); ends = np.cumsum([len(r) for r in g]).astype(np.uint32); out += [tuple(map(float, v[i])) for i in earcut.triangulate_float64(v, ends)]
    return out, _GS[_CMAP[ord(ch)]].width
_G = {}
def words(text, height, slant=0.0, track=0.04):
    """triangles (u, v) in metres, u from 0 to the width, v from 0 to [height]"""
    k = height / _CAP; x = 0.0; pts = []
    for ch in text:
        if ch == ' ': x += 0.30 * height; continue
        if ch not in _G: _G[ch] = glyph(ch)
        t, w = _G[ch]; pts += [(x + p[0] * k + slant * p[1] * k, p[1] * k) for p in t]; x += w * k + track * height
    return pts, x - track * height
def cut(t, most):
    """halves the triangles' longest sides until none is longer than [most]"""
    out = []; st = [t[i:i + 3] for i in range(0, len(t), 3)]
    while st:
        a, b, c = st.pop(); d = (math.dist(a, b), math.dist(b, c), math.dist(c, a)); k = d.index(max(d))
        if d[k] <= most: out += [a, b, c]; continue
        a, b, c = ((a, b, c), (b, c, a), (c, a, b))[k]; q = ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2); st += [[a, q, c], [q, b, c]]
    return out
def lay(m, text, height, at, place, slant=0.0, track=0.04, most=9.0):
    """[place](u, v, side) gives the point and the normal; u runs as one reads from outside, 0 in the middle"""
    t, w = words(text, height, slant, track); t = cut(t, most)
    for side in (1, -1):
        q = [place(u - w / 2, v, side) for u, v in t]
        for i in range(0, len(q), 3):
            a, b, c = q[i:i + 3]; fn = cross(sub(b[0], a[0]), sub(c[0], a[0]))
            for p in ((a, b, c) if dot(fn, a[1]) >= 0 else (a, c, b)): m.vert(p[0], p[1], (0, 0), at)
    return w
def on_hull(h, x, z, off=0.010):
    def at(u, v, side):
        xx = x - side * u; f = max(-1.0, min(1.0, xx / (h.L / 2))); zz = z + v; t = h.t_at(f, zz); p = h.section(f, t); n = normal(h, f, t, side, True)
        return (xx + n[0] * off, side * p[1] + h.yoff(f) + n[1] * off, zz + n[2] * off), n
    return at
def on_wall(x, z, y, off=0.008): return lambda u, v, side: ((x - side * u, side * (y(x - side * u, z + v) + off), z + v), (0.0, float(side), 0.0))

# ------------------------------------------------------------------ a moulded cabin: sides that lean in, a raked and curved screen, a crowned roof, panes with rounded corners
class Cabin:
    """x0/x0t: the after end at the foot and at the roof; x1/x1t: the screen's foot and head; hw(x): half the width at the foot"""
    def __init__(self, x0, x1, z0, z1, hw, x0t=None, x1t=None, zs=None, tumble=0.14, bulge=0.22, crown=0.07, roof=GEL, wall=GEL, arc=0.0):
        self.x0, self.x1, self.z0, self.z1 = x0, x1, z0, z1; self.hw = hw; self.x0t = x0 if x0t is None else x0t; self.x1t = x1t if x1t is not None else x1 - 0.8; self.zs = zs or z0; self.tumble, self.bulge, self.crown, self.roof, self.wall, self.arc = tumble, bulge, crown, roof, wall, arc; self.kv = 1 / 3 if self.zs > self.z0 else 0.0
    def top(self, x):                     # the roof's edge: level, or an arch (a coupe)
        if not self.arc: return self.z1
        a, b = self.x0t, self.x1t; u = max(0.0, min(1.0, (x - a) / (b - a))); return self.z1 - self.arc * (1 - math.sin(math.pi * (0.18 + 0.64 * u)) / 1.0) * 1.0
    def ends(self, z):
        k = max(0.0, (z - self.z0) / (self.z1 - self.z0)); ks = max(0.0, (z - self.zs) / (self.z1 - self.zs)); return lerp(self.x0, self.x0t, k), lerp(self.x1, self.x1t, ks)
    def y(self, x, z): return self.hw(x) * (1 - self.tumble * max(0.0, z - self.z0) / (self.z1 - self.z0))
    def side(self, u, v):
        a0, b0 = self.ends(self.z0); xg = lerp(a0, b0, u); a, b = self.ends(self.z1); xt = lerp(a, b, u); zt = self.top(xt); kv = self.kv; z = lerp(self.z0, self.zs, v / kv) if v < kv else lerp(self.zs, zt, (v - kv) / (1 - kv)); e = self.ends(z); x = lerp(e[0], e[1], u); return (x, self.y(x, z), z)
    def screen(self, s, v):
        z = lerp(self.zs, self.top(self.x1t), v); x = self.ends(z)[1]; w = self.y(x, z); return (x + self.bulge * (1 - s * s), s * w, z + v * self.crown * 0.45 * (1 - s * s))
    def _grid(self, m, P, nu, nv, at, out):
        e = 1e-3
        def N(u, v):
            a, b = P(min(u + e, 1), v), P(max(u - e, 0), v); c, d = P(u, min(v + e, 1)), P(u, max(v - e, 0)); n = cross(sub(a, b), sub(c, d)); n = norm(n) if dot(n, n) > 1e-18 else (0, 0, 1); return n if dot(n, out(P(u, v))) > 0 else mul(n, -1)
        for i in range(nu):
            for j in range(nv):
                q = [(i / nu, j / nv), ((i + 1) / nu, j / nv), ((i + 1) / nu, (j + 1) / nv), (i / nu, (j + 1) / nv)]; m.squad([P(*k) for k in q], [N(*k) for k in q], at)
    def build(self, m, lod=False, aft=True, nu=14):
        nu = 4 if lod else nu; nv = 3; self.kv = (0.5 if lod else 1 / 3) if self.zs > self.z0 else 0.0; nv = (2 if self.kv else 1) if lod else 3
        for s in (1, -1): self._grid(m, lambda u, v, s=s: (lambda p: (p[0], s * p[1], p[2]))(self.side(u, v)), nu, nv, self.wall, lambda p, s=s: (0, s, 0.1))
        S = lambda u, v: self.screen(2 * u - 1, v); self._grid(m, S, 4 if lod else 10, 1 if lod else 3, self.wall, lambda p: (1, 0, 0.6))
        if self.zs > self.z0:             # the piece under the screen, down to the deck
            self._grid(m, lambda u, v: (lambda p, z: (p[0], (2 * u - 1) * self.y(self.x1, z), z))(self.screen(2 * u - 1, 0.0), lerp(self.z0, self.zs, v)), 6, 1, self.wall, lambda p: (1, 0, 0))
        def R(u, v):
            s = 2 * v - 1; e = self.side(u, 1.0); return (e[0] + self.bulge * (1 - s * s) * u, s * e[1], e[2] + self.crown * (1 - s * s) * min(1.0, 0.45 + 4 * u * (1 - u)))
        self._grid(m, R, nu, 2 if lod else 6, self.roof, lambda p: (0, 0, 1))
        if not lod:                       # the roof's rounded edge
            e = [R(k / 14, 1.0) for k in range(15)]; m.tube([add(p, (0, -0.004, -0.004)) for p in e], 0.022, self.roof, segs=6); m.tube([(p[0], -p[1] + 0.004, p[2] - 0.004) for p in e], 0.022, self.roof, segs=6); m.tube([add(R(1.0, k / 10), (0, 0, -0.004)) for k in range(11)], 0.022, self.roof, segs=6); m.tube([add(R(0.0, k / 10), (0, 0, -0.004)) for k in range(11)], 0.022, self.roof, segs=6)
        if aft:
            n = 5
            for k in range(n):
                a, b = 2 * k / n - 1, 2 * (k + 1) / n - 1; wa = self.y(self.x0, self.z0); wt = self.y(self.x0t, self.z1); m.quad((self.x0, a * wa, self.z0), (self.x0, b * wa, self.z0), (self.side(0, 1)[0], b * wt, self.top(self.x0t)), (self.side(0, 1)[0], a * wt, self.top(self.x0t)), self.wall)
    def pane(self, m, pts, at=DGLASS, frame=DARK, r=0.06, lod=False, off=0.007, fw=0.011):
        """a side window: its corners (x, z), rounded"""
        q = rounded(pts, 0.0 if lod else r); off = 0.045 if lod else off
        for s in (1, -1):
            v = [((x, s * (self.y(x, z) + off), z), (0.0, float(s), 0.1)) for x, z in q]; c = tuple(sum(p[0][k] for p in v) / len(v) for k in range(3))
            # (many fans over a curved wall would sink into it: strips instead)
            for part in slices([(p[0][0], p[0][2]) for p in v], 9.0 if lod else 0.22): fillp(m, part, lambda x, z: (x, s * (self.y(x, z) + off), z), (0.0, s, 0.12), at)
            if frame and not lod: ring = [p[0] for p in v]; m.tube(ring + [ring[0]], fw, frame, segs=4, caps=False)
    def glass(self, m, panes=((-0.94, -0.03), (0.03, 0.94)), v0=0.08, v1=0.9, lod=False, at=DGLASS, off=0.009):
        for a, b in panes:
            n = 2 if lod else 6; P = lambda s, v: add(self.screen(s, v), mul(norm((1.0, 0.45 * s, 0.75)), off)); q = [(lerp(a, b, k / n)) for k in range(n + 1)]
            for s0, s1 in zip(q[:-1], q[1:]): m.squad([P(s0, v0), P(s1, v0), P(s1, v1), P(s0, v1)], [norm((1.0, 0.45 * k, 0.75)) for k in (s0, s1, s1, s0)], at)
            if not lod:
                e = [P(k, v0) for k in q] + [P(k, v1) for k in reversed(q)]; m.tube(e + [e[0]], 0.011, DARK, segs=4, caps=False); c = lerp(a, b, 0.5); w0, w1 = P(c, v0 - 0.02), P(lerp(a, b, 0.72), lerp(v0, v1, 0.72)); m.tube([add(w0, (0.012, 0, 0.012)), add(w1, (0.012, 0, 0.012))], 0.007, BLACK, segs=4)

def rounded(pts, r):
    if r <= 0: return list(pts)
    out = []; n = len(pts)
    for i in range(n):
        a, b, c = pts[i - 1], pts[i], pts[(i + 1) % n]; da, dc = math.dist(a, b), math.dist(c, b); k = min(r, da * 0.45, dc * 0.45); p = tuple(b[j] + (a[j] - b[j]) * k / da for j in (0, 1)); q = tuple(b[j] + (c[j] - b[j]) * k / dc for j in (0, 1))
        for t in (0.0, 0.5, 1.0): out.append(tuple((1 - t) ** 2 * p[j] + 2 * t * (1 - t) * b[j] + t * t * q[j] for j in (0, 1)))
    return out
def slices(poly, step):
    x0, x1 = min(p[0] for p in poly), max(p[0] for p in poly); n = max(1, math.ceil((x1 - x0) / step)); out = []
    def half(q, x, sg):
        r = []
        for a, b in zip(q, q[1:] + q[:1]):
            ia, ib = sg * (a[0] - x) >= -1e-9, sg * (b[0] - x) >= -1e-9
            if ia: r.append(a)
            if ia != ib: t = (x - a[0]) / (b[0] - a[0]); r.append((x, a[1] + (b[1] - a[1]) * t))
        return r
    for k in range(n):
        q = half(half(list(poly), lerp(x0, x1, k / n), 1), lerp(x0, x1, (k + 1) / n), -1)
        if len(q) > 2: out.append(q)
    return out
def fillp(m, poly, P, n, at):
    v = np.array(poly, np.float64); t = [poly[i] for i in earcut.triangulate_float64(v, np.array([len(poly)], np.uint32))]
    for i in range(0, len(t), 3):
        q = [P(*k) for k in t[i:i + 3]]; fn = cross(sub(q[1], q[0]), sub(q[2], q[0]))
        for p in (q if dot(fn, n) >= 0 else (q[0], q[2], q[1])): m.vert(p, norm(n), (0, 0), at)

# ------------------------------------------------------------------ what they carry
def beacon(m, x, y, z, r=0.065, hgt=0.15, at=BLUE):
    m.cyl((x, y, z), (x, y, z + 0.03), r * 1.15, BLACK, segs=10); m.tube([(x, y, z + 0.03), (x, y, z + hgt * 0.8), (x, y, z + hgt)], [r, r * 0.92, r * 0.45], at, segs=10)
def bar(m, x, z, w):
    for s in (1, -1): m.cyl((x, s * w * 0.32, z - 0.05), (x, s * w * 0.32, z + 0.03), 0.018, BLACK, segs=5)
    soft(m, (x, 0, z + 0.045), (0.13, w / 2, 0.022), BLACK, r=0.015, bottom=True); soft(m, (x, 0, z + 0.105), (0.115, w / 2 - 0.02, 0.045), BLUE, r=0.03); soft(m, (x, 0, z + 0.108), (0.118, 0.09, 0.044), col(0.8, 0.82, 0.84, 0.8), r=0.02)
def radar(m, x, y, z, r=0.24, h_=0.16): m.tube([(x, y, z), (x, y, z + 0.02), (x, y, z + h_ * 0.75), (x, y, z + h_)], [r * 0.82, r, r * 0.98, r * 0.62], GEL, segs=16)
def scanner(m, x, z, w=0.6): m.cyl((x, 0, z), (x, 0, z + 0.14), 0.09, GEL, segs=10); soft(m, (x, 0, z + 0.19), (0.055, w, 0.045), GEL, r=0.03, bottom=True, yaw=0.35)
def whip(m, x, y, z, hgt=1.6, lean=-0.2): m.tube([(x, y, z), (x, y, z + 0.09)], 0.016, GEL, segs=5); m.tube([(x, y, z + 0.08), (x + lean * hgt, y, z + hgt)], [0.0075, 0.003], GEL, segs=4)
def lamp(m, x, y, z, r=0.07): m.cyl((x, y, z), (x, y, z + 0.07), 0.018, INOX, segs=5); m.tube([(x - 0.09, y, z + 0.13), (x - 0.03, y, z + 0.13), (x + 0.06, y, z + 0.13)], [r * 0.5, r, r], INOX, segs=10); m.cyl((x + 0.06, y, z + 0.13), (x + 0.066, y, z + 0.13), r * 0.88, LAMP, segs=10)
def buoy(m, c, n=(0, 0, 1), r=0.27, th=0.058):
    """the orange ring with its four white bands"""
    n = norm(n); a = norm(cross(n, (1, 0, 0) if abs(n[0]) < 0.8 else (0, 1, 0))); b = cross(n, a); P = lambda t: add(c, add(mul(a, r * math.cos(t)), mul(b, r * math.sin(t)))); q = 2 * math.pi / 4
    for k in range(4): m.tube([P(q * k + q * 0.85 * i / 4) for i in range(5)], th, ORANGE, segs=7, caps=False); m.tube([P(q * k + q * (0.85 + 0.15 * i)) for i in range(2)], th * 1.05, LETTER, segs=7, caps=False)
def fender(m, x, y, z, s, l=0.42, r=0.085, at=LETTER): m.tube([(x, y, z), (x, y, z - 0.05), (x, y, z - l + 0.05), (x, y, z - l)], [r * 0.45, r, r, r * 0.45], at, segs=9); m.cyl((x, y, z - 0.055), (x, y, z), r * 0.6, NAVY, segs=8); m.tube([(x, y, z), (x, y - s * 0.10, z + 0.16)], 0.008, ROPE, segs=4)
def grab(m, a, b, up=0.09, at=INOX): m.tube([a, add(a, (0.02, 0, up)), add(b, (-0.02, 0, up)), b], 0.012, at, segs=5)
def nav(m, x, y, z):
    for s in (1, -1): soft(m, (x, s * y, z), (0.05, 0.02, 0.03), BLACK, r=0.01, bottom=True); m.box((x + 0.012, s * (y + 0.02), z), (0.036, 0.006, 0.02), GREEN if s < 0 else RED)
def edge(m, h, at=RUBBER, r=0.034, z=-0.03, f1=1.0, trim=INOX):
    rail(m, h, [(0.0, z - r), (r, z - r * 0.7), (r * 1.25, z), (r, z + r * 0.7), (0.0, z + r)], at, n=30, f1=f1)
    if trim: rail(m, h, [(r * 1.2, z - 0.006), (r * 1.2 + 0.008, z), (r * 1.2, z + 0.006)], trim, n=30, f1=f1)
def shoulder(m, h, at, f0, f1, w=0.3, n=26):
    rail(m, h, [(0.008, -0.012), (0.0, 0.026), (-0.03, 0.044), (-0.07, 0.05), (-0.08, 0.02)], at, f0=f1 - 0.02, f1=0.99, n=n)          # on to the bow, over the deck's edge
    rail(m, h, [(0.008, -0.004), (0.0, 0.026), (-0.05, 0.036), (-w, 0.042), (-w - 0.004, -0.02)], at, f0=f0, f1=f1, n=n)
def cockpit(m, h, sole, f0, f1, w, at=GEL, floor=GREYP):
    inside(m, h, sole, at, th=w, ns=22, nt=2, f0=f0, f1=f1); planks(m, h, sole, max(f0, -0.99), f1, at, inset=w - 0.01, n=10); k = min(width(h, max(f0, -0.99), sole, w), width(h, f1, sole, w)) - 0.07
    if k > 0.1: m.quad((h.L / 2 * f0 + 0.1, -k, sole + 0.005), (h.L / 2 * f1 - 0.05, -k, sole + 0.005), (h.L / 2 * f1 - 0.05, k, sole + 0.005), (h.L / 2 * f0 + 0.1, k, sole + 0.005), floor)
def door(m, x, y, z0, z1, w=0.3, at=GEL): m.quad((x - 0.012, y - w, z0), (x - 0.012, y + w, z0), (x - 0.012, y + w, z1), (x - 0.012, y - w, z1), at); m.tube([(x - 0.014, y - w, z0), (x - 0.014, y - w, z1), (x - 0.014, y + w, z1), (x - 0.014, y + w, z0)], 0.010, DARK, segs=4); q = z0 + (z1 - z0) * 0.55; m.quad((x - 0.018, y - w * 0.72, q), (x - 0.018, y + w * 0.72, q), (x - 0.018, y + w * 0.72, z1 - 0.1), (x - 0.018, y - w * 0.72, z1 - 0.1), DGLASS); m.cyl((x - 0.03, y + w * 0.78, q - 0.1), (x - 0.03, y + w * 0.78, q + 0.02), 0.011, INOX, segs=5)
def seat(m, x, y, z, at=NAVY): m.cyl((x, y, z), (x, y, z + 0.5), 0.05, INOX, segs=7); soft(m, (x, y, z + 0.56), (0.21, 0.22, 0.07), at, r=0.045, bottom=True); soft(m, (x - 0.2, y, z + 0.86), (0.055, 0.22, 0.26), at, r=0.045, pitch=-0.12, bottom=True)
def band(m, h, zlo, zhi, at, f0=-0.995, f1=0.97, n=26, off=0.006):
    """a stripe between two heights (functions of the station, or numbers)"""
    lo = zlo if callable(zlo) else (lambda f: zlo); hi = zhi if callable(zhi) else (lambda f: zhi)
    for side in (1, -1):
        def P(f, z): t = h.t_at(f, z); p = h.section(f, t); q = normal(h, f, t, side, True); return (p[0] + q[0] * off, side * p[1] + q[1] * off, z + q[2] * off), q
        for i in range(n):
            a, b = lerp(f0, f1, i / n), lerp(f0, f1, (i + 1) / n)
            for j in range(2): q = [P(a, lerp(lo(a), hi(a), j / 2)), P(b, lerp(lo(b), hi(b), j / 2)), P(b, lerp(lo(b), hi(b), (j + 1) / 2)), P(a, lerp(lo(a), hi(a), (j + 1) / 2))]; m.squad([v[0] for v in q], [v[1] for v in q], at)
def far(h, stripe, deck_f, top, bottom=ANTIF, at=GEL): m = Mesh(); shell(m, h, 13, 2, stripe, top=top, bottom=bottom); deck(m, h, -0.99, 0.985, at, camber=0.05, lift=0.0, nf=8, ny=1); return m

# ------------------------------------------------------------------ inflatables
def tubes(h, r, up, n, tip=0.1, fat=1.0):
    pts = []; rr = []
    for i in range(n + 1):
        t = 2 * i / n - 1; f = max(-1.05, min(0.985, 1 - 2.06 * abs(t) ** 1.12)); s = 1 if t < 0 else -1; x, y, z = h.section(max(f, -1), 1); pts.append((h.L / 2 * f + (tip if abs(t) < 0.02 else 0), s * (y + 0.05) if abs(t) > 0.02 else 0.0, z + up + 0.1 * max(0, f) ** 2 * fat)); rr.append(r)
    rr[0] = rr[-1] = r * 0.5; rr[1] = rr[-2] = r * 0.92; return pts, rr
def on_tube(pts, r, x, v0):
    """round the outside of a tube: v metres up its skin, 0 at the widest"""
    def at(u, v, side):
        xx = x - side * u; q = [p for p in pts if p[1] * side > 0]; q.sort(); a = max((p for p in q if p[0] <= xx), key=lambda p: p[0], default=q[0]); b = min((p for p in q if p[0] > xx), key=lambda p: p[0], default=q[-1]); k = (xx - a[0]) / (b[0] - a[0]) if b[0] > a[0] else 0.0
        c = [lerp(a[i], b[i], k) for i in range(3)]; an = (v + v0) / r; d = norm((-(b[1] - a[1]) * side, side * (b[0] - a[0]) * 1.0, 0.0)) if b[0] > a[0] else (0, side, 0); d = d if d[1] * side > 0 else mul(d, -1); n = (d[0] * math.cos(an), d[1] * math.cos(an), math.sin(an)); return add(c, mul(n, r + 0.009)), n
    return at
def inflatable(h, r, up, sole, lod, text, tx, th, hullc=GREYP):
    n = 40 if not lod else 16; pts, rr = tubes(h, r, up, n); m = Mesh(); m.tube(pts, rr, TUBE, segs=14 if not lod else 6)
    if lod: shell(m, h, 10, 2, None, bottom=ANTIF); planks(m, h, sole, -0.98, 0.55, GREYP, n=5); return m, pts
    shell(m, h, 28, 5, None, bottom=ANTIF); inside(m, h, sole, hullc, ns=22, nt=2); planks(m, h, sole, -0.99, 0.85, hullc, n=14)
    k = min(width(h, -0.9, sole, 0.03), width(h, 0.4, sole, 0.03)) - 0.08; m.quad((-h.L / 2 * 0.9, -k, sole + 0.005), (h.L / 2 * 0.4, -k, sole + 0.005), (h.L / 2 * 0.4, k, sole + 0.005), (-h.L / 2 * 0.9, k, sole + 0.005), DARK)
    sg = lambda p: 1 if p[1] >= 0 else -1; out = lambda i, o, u: add(pts[i], (o if abs(i - n / 2) <= 2 else 0, 0 if abs(i - n / 2) <= 2 else sg(pts[i]) * o, u)); m.tube([out(i, r * 0.84, -r * 0.52) for i in range(1, n)], r * 0.13, RUBBER, segs=6)
    for s in (1, -1):
        ii = [i for i in range(2, n - 1) if (i < n / 2 - 1 if s > 0 else i > n / 2 + 1)][::3]; e = lambda v: add(v, (0, s * r * 0.55, r * 0.84))
        for a, b in zip(ii[:-1], ii[1:]): p, q = pts[a], pts[b]; m.tube([e(p), add(mul(add(e(p), e(q)), 0.5), (0, s * 0.05, -0.03)), e(q)], 0.009, LETTER, segs=4, caps=False); m.box(e(p), (0.05, 0.035, 0.008), RUBBER)
    for i in (int(n * 0.12), int(n * 0.26), int(n * 0.38), n - int(n * 0.12), n - int(n * 0.26), n - int(n * 0.38)): a, b = pts[i], pts[i + 1]; m.tube([lerpv(a, b, 0.2), lerpv(a, b, 0.36)], rr[i] * 1.012, RUBBER, segs=14, caps=False)    # the seams
    lay(m, text, th, LETTER, on_tube(pts, r, tx, -th * 0.36), most=th * 0.45); return m, pts
def lerpv(a, b, t): return tuple(lerp(a[k], b[k], t) for k in range(len(a)))

def tender(lod=False):
    """the small inflatable one rows up a rio with, or carries on a bigger boat: black tubes, a wooden thwart, an engine with a tiller"""
    h = Fair(3.9, 1.34, 0.30, 0.16, 'v', ('point', 'transom'), (0.14, 0.0), sw=0.92, fine=2.4, pe=0.55, fore=(0.45, 1.8)); m, pts = inflatable(h, 0.21, 0.10, 0.08, lod, 'POLIZIA', -0.15, 0.17); m.box((-0.55, 0, 0.36), (0.13, 0.66, 0.018), GREYP)
    if lod: return m, h
    soft(m, (0.55, 0, 0.36), (0.13, 0.6, 0.02), GREYP, r=0.012, bottom=True); a = h.pt(-1, 1, 1); soft(m, (a[0] + 0.03, 0, 0.27), (0.03, a[1] - 0.04, 0.17), DARK, r=0.015); soft(m, (-1.55, 0.3, 0.17), (0.15, 0.2, 0.1), col(0.62, 0.06, 0.04, 0.4), r=0.03); m.cyl((-1.55, 0.3, 0.27), (-1.55, 0.3, 0.30), 0.03, BLACK, segs=7)
    m.tube([(-1.55, 0.3, 0.29), (-1.7, 0.2, 0.32), (-1.9, 0.08, 0.36)], 0.009, BLACK, segs=4); coil(m, 1.15, 0.12, 0.09, 0.11); buoy(m, (0.98, -0.05, 0.40), (0.2, 0, 1), 0.22, 0.045)
    for s in (1, -1): C.oar(m, (-0.7, s * 0.52, 0.50), (1.0, s * 0.60, 0.52), col(0.75, 0.76, 0.76, 0.5))
    m.cyl((-1.75, 0.55, 0.42), (-1.75, 0.55, 1.15), 0.013, INOX, segs=5); beacon(m, -1.75, 0.55, 1.15, 0.05, 0.12); return m, h

def rib(lod=False):
    """the fast one: eight metres of black RIB, a console under a hard top, jockey seats, a frame aft with its lights, two big outboards"""
    h = Fair(7.9, 2.30, 0.62, 0.42, 'v', ('point', 'transom'), (0.32, 0.0), sw=0.92, fine=2.5, pe=0.6, fore=(0.48, 1.9)); m, pts = inflatable(h, 0.27, 0.12, 0.26, lod, 'POLIZIA', 0.75, 0.27); s0 = 0.26
    if lod: soft(m, (0.25, 0, 0.75), (0.45, 0.42, 0.5), GEL, r=0.05); m.box((0.1, 0, 2.18), (0.8, 0.75, 0.04), BLACK); m.box((-1.4, 0, 0.6), (0.9, 0.35, 0.3), DARK); m.box((-3.2, 0, 1.96), (0.06, 0.8, 0.05), BLUE); [m.box((x, s * y, z), (0.03, 0.03, 0.75), BLACK) for x, y, z in ((0.55, 0.55, 1.4), (-0.5, 0.55, 1.4), (-3.25, 0.82, 1.2)) for s in (1, -1)]; return m, h
    # the console, its dash and screen
    soft(m, (0.30, 0, 0.66), (0.46, 0.46, 0.42), GEL, r=0.07); soft(m, (0.98, 0, 0.55), (0.24, 0.40, 0.29), GEL, r=0.06); cushion(m, (0.98, 0, 0.87), (0.23, 0.38, 0.045), NAVY); m.quad((-0.17, -0.40, 0.98), (-0.17, 0.40, 0.98), (0.06, 0.40, 1.20), (0.06, -0.40, 1.20), DARK); m.quad((0.06, -0.40, 1.20), (0.06, 0.40, 1.20), (0.55, 0.40, 1.09), (0.55, -0.40, 1.09), GEL)
    for q in (1, -1): m.tri((-0.17, q * 0.40, 0.98), (0.55, q * 0.40, 1.09), (0.06, q * 0.40, 1.20), GEL)
    m.quad((-0.09, -0.32, 1.063), (-0.09, 0.02, 1.063), (0.03, 0.02, 1.178), (0.03, -0.32, 1.178), col(0.02, 0.10, 0.16, 0.95)); wheel(m, (-0.24, 0.20, 1.04), 0.18, 0.4); m.cyl((-0.16, 0.20, 1.02), (-0.24, 0.20, 1.04), 0.025, BLACK, segs=6); soft(m, (-0.14, -0.28, 1.08), (0.04, 0.05, 0.05), BLACK, r=0.015); m.cyl((-0.14, -0.28, 1.1), (-0.10, -0.28, 1.22), 0.012, INOX, segs=5)
    F.screen(m, 0.42, 0.42, 1.12, 0.62, rake=0.5, wrap=0.16, at=col(0.06, 0.09, 0.1, 0.97), frame=BLACK, segs=8)
    for s in (1, -1): m.tube([(0.62, s * 0.50, s0), (0.60, s * 0.52, 1.1), (0.42, s * 0.60, 2.1)], 0.026, BLACK, segs=6); m.tube([(-0.42, s * 0.50, s0), (-0.44, s * 0.52, 1.1), (-0.55, s * 0.60, 2.1)], 0.026, BLACK, segs=6); m.tube([(-0.43, s * 0.51, 0.95), (0.61, s * 0.51, 0.95)], 0.018, BLACK, segs=5)
    soft(m, (-0.05, 0, 2.15), (0.85, 0.80, 0.045), GEL, r=0.04, bottom=True); bar(m, 0.2, 2.24, 1.1); radar(m, -0.42, 0, 2.20, 0.22); whip(m, -0.75, 0.6, 2.19, 1.5); whip(m, -0.75, -0.6, 2.19, 1.1); lamp(m, 0.62, 0.45, 2.19); lamp(m, 0.62, -0.45, 2.19); lay(m, 'POLIZIA', 0.055, NAVY, on_wall(0.0, 2.125, lambda x, z: 0.80))
    for x in (-0.75, -1.55, -2.35):       # jockey seats, two abreast
        for s in (1, -1): soft(m, (x, s * 0.36, s0 + 0.27), (0.28, 0.13, 0.27), GEL, r=0.05); cushion(m, (x + 0.02, s * 0.36, s0 + 0.60), (0.27, 0.15, 0.07), NAVY); soft(m, (x - 0.26, s * 0.36, s0 + 0.86), (0.05, 0.16, 0.22), NAVY, r=0.04, pitch=-0.12, bottom=True); m.tube([(x + 0.25, s * 0.24, s0 + 0.62), (x + 0.29, s * 0.24, s0 + 0.86), (x + 0.29, s * 0.48, s0 + 0.86), (x + 0.25, s * 0.48, s0 + 0.62)], 0.014, INOX, segs=5)
    for s in (1, -1): m.tube([(-3.35, s * 0.92, 0.7), (-3.30, s * 0.90, 1.5), (-3.18, s * 0.80, 1.95), (-3.16, 0, 2.0)], 0.032, BLACK, segs=7); m.tube([(-3.05, s * 0.92, 0.72), (-3.18, s * 0.80, 1.93)], 0.02, BLACK, segs=5); beacon(m, -3.17, s * 0.55, 1.99); lamp(m, -3.18, s * 0.25, 1.99, 0.05)
    m.tube([(-3.31, -0.9, 1.35), (-3.31, 0.9, 1.35)], 0.02, BLACK, segs=5); buoy(m, (-3.26, 0.45, 1.65), (1, 0, 0), 0.24); whip(m, -3.16, 0.0, 2.0, 1.7, -0.1); a = h.pt(-1, 1, 1); soft(m, (a[0] + 0.05, 0, a[2] - 0.05), (0.06, a[1] - 0.05, 0.12), GEL, r=0.03); soft(m, (2.0, 0, 0.42), (0.42, 0.42, 0.16), GEL, r=0.05); cushion(m, (2.0, 0, 0.61), (0.42, 0.42, 0.045), NAVY)
    m.cyl((2.95, 0, 0.75), (2.95, 0, 1.0), 0.035, INOX, segs=7); coil(m, 2.62, 0.05, 0.3, 0.15); return m, h

def jet(lod=False):
    """the water police's jet ski"""
    h = Fair(3.35, 1.18, 0.34, 0.18, 'v', ('point', 'transom'), (0.24, 0.02), sw=0.80, fine=2.2, pe=0.75, fore=(0.5, 1.8)); m = Mesh()
    if lod: shell(m, h, 10, 2, None, bottom=ANTIF); deck(m, h, -0.98, 0.98, GEL, camber=0.18, nf=6, ny=2); soft(m, (-0.55, 0, 0.70), (0.7, 0.18, 0.14), NAVY, r=0.04); m.box((0.25, 0, 0.99), (0.08, 0.36, 0.04), DARK); m.tube([(1.3, 0, 0.5), (0.8, 0, 0.72), (0.36, 0, 0.84)], [0.05, 0.22, 0.18], GEL, segs=5); return m, h
    shell(m, h, 26, 5, (-0.13, -0.06), top=GEL, bottom=ANTIF); deck(m, h, -0.99, 0.985, GEL, camber=0.20, nf=16, ny=5); edge(m, h, RUBBER, 0.03, -0.02, trim=None)
    e = h.pt(-0.985, 1, 1); ys = [e[1] * (2 * k / 10 - 1) for k in range(11)]; up = lambda y: e[2] + 0.02 + 0.185 * max(0.0, 1 - (y / e[1]) ** 2)          # the stern under the deck's curve
    for a, b in zip(ys[:-1], ys[1:]): m.quad((e[0], a, e[2] - 0.12), (e[0], b, e[2] - 0.12), (e[0], b, up(b)), (e[0], a, up(a)), DARK)
    k = len(m.v)
    m.tube([(1.42, 0, 0.60), (1.05, 0, 0.72), (0.6, 0, 0.86), (0.36, 0, 0.92)], [0.05, 0.20, 0.25, 0.20], GEL, segs=12); m.tube([(0.36, 0, 0.90), (0.0, 0, 0.80), (-0.5, 0, 0.76), (-1.1, 0, 0.78), (-1.3, 0, 0.74)], [0.17, 0.18, 0.19, 0.20, 0.14], NAVY, segs=12); m.tube([(-0.62, 0, 0.90), (-0.66, 0, 1.02)], [0.16, 0.08], NAVY, segs=10)
    m.tube([(0.30, 0, 0.98), (0.20, 0, 1.12)], 0.07, BLACK, segs=8); m.tube([(0.08, 0.40, 1.10), (0.19, 0.24, 1.14), (0.22, 0, 1.15), (0.19, -0.24, 1.14), (0.08, -0.40, 1.10)], 0.018, BLACK, segs=6); F.screen(m, 0.62, 0.20, 0.98, 0.20, rake=0.7, wrap=0.10, at=DGLASS, frame=BLACK, segs=6)
    for s in (1, -1): m.tube([(0.42, s * 0.24, 1.02), (0.40, s * 0.36, 1.06)], 0.012, BLACK, segs=4); soft(m, (0.39, s * 0.41, 1.07), (0.025, 0.06, 0.035), BLACK, r=0.015, bottom=True)
    m.cyl((-1.38, 0, 0.6), (-1.38, 0, 1.25), 0.014, INOX, segs=5); beacon(m, -1.38, 0, 1.25, 0.05, 0.12); m.cyl((-1.74, 0, 0.12), (-1.62, 0, 0.12), 0.08, STEEL, segs=9); m.v[k:] = [(v[0], v[1], v[2] - 0.09) + v[3:] if v[0] > -1.6 else v for v in m.v[k:]]; lay(m, 'POLIZIA', 0.12, NAVY, on_hull(h, -0.2, 0.075)); return m, h

# ------------------------------------------------------------------ the launches of the canals
def hw_of(w0, w1, x0, x1, p=2.2): return lambda x: lerp(w0, w1, max(0.0, min(1.0, (x - x0) / (x1 - x0))) ** p)

def polizia_locale(lod=False):
    """Polizia Locale, as RV07506: royal blue below, white above, a low white cabin well forward, the wheel in the open behind it, the words on a white panel"""
    h = Fair(8.4, 2.55, 0.92, 0.42, 'v', ('point', 'transom'), (0.24, 0.02), sw=0.86, fine=2.4, pe=0.68, fore=(0.52, 1.9)); st = (-0.20, -0.17); sole = 0.34; D = h.D
    cab = Cabin(-0.75, 1.85, D + 0.0, 1.88, hw_of(0.97, 0.66, -0.75, 1.85), x0t=-0.70, x1t=0.92, zs=1.20, bulge=0.30, crown=0.06)
    side = [[(-0.60, 1.33), (0.15, 1.33), (0.15, 1.72), (-0.57, 1.72)], [(0.24, 1.33), (1.34, 1.33), (0.92, 1.72), (0.24, 1.72)]]
    if lod:
        m = far(h, st, 0.2, GEL); m.v = [v if v[8:12] != SA(0.7) else v[:8] + ROYAL for v in m.v]; cab.build(m, True); [cab.pane(m, p, lod=True, frame=None) for p in side]; cab.glass(m, lod=True); m.box((0.0, 0, 1.98), (0.12, 0.5, 0.05), BLUE); m.box((-3.0, 0, 1.0), (0.5, 0.8, 0.06), NAVY); lay(m, 'POLIZIA LOCALE', 0.135, ROYAL, on_hull(h, -1.05, 0.455, 0.05)); panel(m, h, -1.05, 0.40, 0.65, 1.95, LETTER, 2, 0.03); return m, h
    m = Mesh(); shell(m, h, 36, 7, st, top=GEL, bottom=ANTIF); deck(m, h, -0.17, 0.985, GEL, camber=0.075, lift=0.036, nf=18); shoulder(m, h, GEL, -1.0, -0.15, 0.24); cockpit(m, h, sole, -1.0, -0.17, 0.24); edge(m, h, col(0.75, 0.76, 0.77, 0.7), 0.026, -0.185)
    cab.build(m); [cab.pane(m, p) for p in side]; cab.glass(m, ((-0.92, -0.33), (-0.29, 0.29), (0.33, 0.92)))
    x = cab.x0; m.quad((x - 0.004, -0.93, sole), (x - 0.004, 0.93, sole), (x - 0.004, 0.93, D + 0.02), (x - 0.004, -0.93, D + 0.02), GEL); door(m, x, 0.42, sole + 0.05, 1.70, 0.27); soft(m, (x - 0.16, -0.42, 1.12), (0.18, 0.44, 0.17), GEL, r=0.05); m.quad((x - 0.345, -0.80, 1.10), (x - 0.345, -0.06, 1.10), (x - 0.22, -0.06, 1.292), (x - 0.22, -0.80, 1.292), DARK); wheel(m, (x - 0.42, -0.42, 1.12), 0.19, 0.4); m.cyl((x - 0.3, -0.42, 1.1), (x - 0.42, -0.42, 1.12), 0.025, BLACK, segs=6)
    seat(m, -1.75, -0.42, sole); seat(m, -1.75, 0.42, sole)
    soft(m, (-3.35, 0, 0.62), (0.62, 0.86, 0.28), GEL, r=0.05); cushion(m, (-3.35, 0, 0.93), (0.60, 0.84, 0.04), NAVY); a = h.pt(-1, 1, 1); m.box((a[0] + 0.08, 0, a[2] + 0.02), (0.10, a[1] - 0.02, 0.022), GEL); buoy(m, (-3.15, 0.42, 1.03), (0, 0, 1), 0.25)
    bar(m, 0.05, 1.99, 1.0); lamp(m, 0.62, 0, 1.94); whip(m, -0.55, 0.55, 1.93, 1.3); m.box((-0.35, -0.35, 1.97), (0.16, 0.16, 0.012), DARK)
    lay(m, 'POLIZIA LOCALE', 0.135, ROYAL, on_hull(h, -1.05, 0.455, 0.016)); panel(m, h, -1.05, 0.40, 0.65, 1.95, LETTER); lay(m, 'RV 07506', 0.075, LETTER, on_hull(h, 2.62, 0.62)); nav(m, 1.95, 0.70, 1.13)
    for s in (1, -1): grab(m, (-0.55, s * 0.72, 1.90), (0.65, s * 0.66, 1.90), 0.05); cleat(m, *h.pt(-0.88, 1, s, -0.1, 0.04)); cleat(m, *h.pt(0.6, 1, s, -0.1, 0.05)); q = h.pt(-1, 0.6, s, -0.2); m.cyl((q[0] - 0.03, q[1], 0.12), (q[0] + 0.02, q[1], 0.12), 0.04, INOX, segs=8)
    pulpit(m, h, 0.55, 0.22, posts=(3, 6)); cleat(m, h.L / 2 * 0.88, 0, h.zs(0.88) + 0.07); stern_flag(m, -h.L / 2 + 0.15, 0.98, 0.8); return m, h
def panel(m, h, x, z0, z1, w, at, n=8, off=0.009): f0, f1 = (x - w / 2) / (h.L / 2), (x + w / 2) / (h.L / 2); band(m, h, z0, z1, at, f0, f1, n, off)

def polizia(lod=False):
    """the State Police's 'volante lagunare': white over lagoon blue with its white line, a long low saloon, the helm in the open, the stern sloping down to the water"""
    h = Fair(10.2, 2.7, 1.0, 0.48, 'v', ('point', 'transom'), (0.26, -0.04), sw=0.84, fine=2.5, pe=0.72, fore=(0.55, 2.0)); st = (-0.30, -0.24); sole = 0.42; D = h.D
    cab = Cabin(-1.05, 2.55, D - 0.01, 1.90, hw_of(1.05, 0.62, -1.05, 2.55, 2.4), x0t=-0.95, x1t=1.35, zs=1.24, bulge=0.32, crown=0.07, tumble=0.17)
    side = [[(-0.82, 1.35), (0.20, 1.35), (0.20, 1.73), (-0.76, 1.73)], [(0.27, 1.35), (1.05, 1.35), (1.05, 1.73), (0.27, 1.73)], [(1.12, 1.35), (2.05, 1.35), (1.36, 1.73), (1.12, 1.73)]]
    if lod:
        m = far(h, st, 0.2, GEL); m.v = [v if v[8:12] != SA(0.7) else v[:8] + SKY for v in m.v]; m.v = [v if v[8:12] != SB(0.7) else v[:8] + SKY for v in m.v]; cab.build(m, True); [cab.pane(m, p, lod=True, frame=None) for p in side]; cab.glass(m, lod=True); m.box((0.3, 0, 2.02), (0.12, 0.55, 0.05), BLUE); m.box((-2.4, 0, 1.05), (0.9, 0.75, 0.05), NAVY); lay(m, 'POLIZIA', 0.29, LETTER, on_hull(h, 0.15, 0.34, 0.04), 0.12, 0.07); return m, h
    m = Mesh(); shell(m, h, 40, 8, (-0.32, -0.30), top=GEL, bottom=ANTIF); m.v = [v if v[8:12] not in (SA(0.7), SB(0.7)) else v[:8] + SKY for v in m.v]; band(m, h, 0.23, 0.29, LETTER, -0.99, 0.55, 30)
    deck(m, h, -0.19, 0.985, GEL, camber=0.09, lift=0.036, nf=20); shoulder(m, h, GEL, -1.0, -0.17, 0.25); cockpit(m, h, sole, -0.80, -0.19, 0.25); edge(m, h, NAVY, 0.03, -0.315)
    cab.build(m, nu=18); [cab.pane(m, p) for p in side]; cab.glass(m, ((-0.93, -0.03), (0.03, 0.93)))
    x = cab.x0; m.quad((x - 0.004, -1.0, sole), (x - 0.004, 1.0, sole), (x - 0.004, 1.0, D + 0.02), (x - 0.004, -1.0, D + 0.02), GEL); door(m, x + 0.03, 0.45, sole + 0.05, 1.72, 0.28); soft(m, (x - 0.2, -0.45, 1.16), (0.22, 0.46, 0.18), GEL, r=0.06); m.quad((x - 0.425, -0.86, 1.14), (x - 0.425, -0.06, 1.14), (x - 0.28, -0.06, 1.345), (x - 0.28, -0.86, 1.345), DARK); m.quad((x - 0.40, -0.80, 1.185), (x - 0.40, -0.55, 1.185), (x - 0.31, -0.55, 1.31), (x - 0.31, -0.80, 1.31), col(0.02, 0.1, 0.16, 0.95)); wheel(m, (x - 0.52, -0.36, 1.18), 0.19, 0.4)
    seat(m, -2.05, -0.42, sole); seat(m, -2.05, 0.42, sole)
    for s in (1, -1): a, b = h.pt(-0.78, 1, s, -0.44), h.pt(-0.50, 1, s, -0.44); soft(m, ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, 0.62), ((b[0] - a[0]) / 2, 0.19, 0.2), GEL, r=0.04); cushion(m, ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, 0.86), ((b[0] - a[0]) / 2 - 0.02, 0.18, 0.05), NAVY)
    # the after deck slopes to the platform
    y0, y1 = h.pt(-0.80, 1, 1)[1] - 0.24, h.pt(-1, 1, 1)[1] - 0.24; a = h.pt(-1, 1, 1); q = lambda u: (lerp(-0.80, -0.985, u) * h.L / 2, lerp(y0, y1, u), lerp(1.0, 0.72, sstep(0, 1, u)))
    for i in range(6): p, r = q(i / 6), q((i + 1) / 6); m.quad((p[0], -p[1], p[2]), (p[0], p[1], p[2]), (r[0], r[1], r[2]), (r[0], -r[1], r[2]), GEL)
    p = q(0); m.quad((p[0], -p[1], sole), (p[0], p[1], sole), (p[0], p[1], p[2]), (p[0], -p[1], p[2]), GEL); soft(m, (-h.L / 2 - 0.10, 0, 0.30), (0.24, 0.95, 0.03), TEAK, r=0.02, bottom=True); buoy(m, add(q(0.45), (0, -q(0.45)[1], 0.07)), (-0.35, 0, 1), 0.27); stern_flag(m, -h.L / 2 + 0.35, 0.86, 0.85)
    bar(m, 0.35, 2.02, 1.05); radar(m, -0.45, 0, 1.96, 0.2, 0.14); lamp(m, 1.0, 0, 1.95); whip(m, -0.75, 0.6, 1.95, 1.5); whip(m, -0.75, -0.6, 1.95, 1.0); nav(m, 2.62, 0.66, 1.16)
    lay(m, 'POLIZIA', 0.29, LETTER, on_hull(h, 0.15, 0.34, 0.016), 0.12, 0.07, 0.3); slits(m, h, 0.15, 0.34, 0.29); lay(m, '113', 0.17, LETTER, on_hull(h, -4.05, 0.40), 0.12); lay(m, 'PS 1043', 0.085, NAVY, on_hull(h, 3.15, 0.99, 0.014))
    for s in (1, -1): grab(m, (-0.55, s * 0.76, 1.92), (1.0, s * 0.68, 1.92), 0.05); cleat(m, *h.pt(-0.86, 1, s, -0.1, 0.04)); cleat(m, *h.pt(0.62, 1, s, -0.1, 0.05)); k = h.pt(-1, 0.6, s, -0.25); m.cyl((k[0] - 0.05, k[1], 0.12), (k[0] + 0.02, k[1], 0.12), 0.045, INOX, segs=8)
    pulpit(m, h, 0.6, 0.18, posts=(3, 6)); cleat(m, h.L / 2 * 0.88, 0, h.zs(0.88) + 0.08); return m, h
def slits(m, h, x, z, hgt, w=2.2):
    """the lines through the State Police's letters"""
    for k in range(3): zz = z + hgt * (0.28 + 0.2 * k); band(m, h, zz, zz + 0.016, SKY, (x - w / 2) / (h.L / 2), (x + w / 2) / (h.L / 2), 8, 0.019)

def carabinieri(lod=False):
    """the Carabinieri's, as N 107: black below, white above with the red line between, the roof one long arch from the foredeck to the cockpit"""
    h = Fair(11.2, 2.8, 1.05, 0.5, 'v', ('point', 'transom'), (0.28, -0.03), sw=0.84, fine=2.5, pe=0.70, fore=(0.52, 2.0)); st = (-0.30, -0.255); sole = 0.45; D = h.D
    cab = Cabin(-2.25, 2.75, D - 0.01, 2.08, hw_of(1.10, 0.60, -2.25, 2.75, 2.3), x0t=-1.75, x1t=1.15, zs=1.22, bulge=0.34, crown=0.08, tumble=0.22, arc=0.42)
    side = [[(-1.62, 1.36), (0.05, 1.36), (0.05, 1.90), (-0.62, 1.88), (-1.25, 1.72)], [(0.14, 1.36), (2.02, 1.36), (1.30, 1.72), (0.60, 1.89), (0.14, 1.90)]]
    if lod:
        m = far(h, st, 0.2, GEL); m.v = [v if v[8:12] != SA(0.7) else v[:8] + NAVY for v in m.v]; m.v = [v if v[8:12] != SB(0.7) else v[:8] + REDP for v in m.v]; cab.build(m, True); [cab.pane(m, p, lod=True, frame=None) for p in side]; cab.glass(m, lod=True); [m.box((-0.3, s * 0.45, 2.2), (0.06, 0.06, 0.08), BLUE) for s in (1, -1)]; lay(m, 'CARABINIERI', 0.24, LETTER, on_hull(h, 0.0, 0.42, 0.04), 0.18, 0.06); return m, h
    m = Mesh(); shell(m, h, 40, 8, st, top=GEL, bottom=ANTIF); m.v = [v if v[8:12] != SA(0.7) else v[:8] + NAVY for v in m.v]; m.v = [v if v[8:12] != SB(0.7) else v[:8] + REDP for v in m.v]
    deck(m, h, -0.39, 0.985, GEL, camber=0.10, lift=0.036, nf=22); shoulder(m, h, GEL, -1.0, -0.37, 0.27); cockpit(m, h, sole, -0.80, -0.39, 0.27); edge(m, h, REDP, 0.024, -0.278, trim=None)
    cab.build(m, nu=22, aft=False); [cab.pane(m, p, r=0.12) for p in side]; cab.glass(m, ((-0.93, 0.93),))
    x = cab.x0; xt, wt, zt = cab.side(0, 1); w = cab.y(x, D); m.quad((x, -w, sole), (x, w, sole), (x, w, D), (x, -w, D), GEL)
    for a, b, c in ((-1, -0.42, GEL), (-0.42, 0.42, DGLASS), (0.42, 1, GEL)): m.quad((x, a * w, D), (x, b * w, D), (xt, b * wt, zt - 0.02), (xt, a * wt, zt - 0.02), c)
    seat(m, -2.95, -0.45, sole); seat(m, -2.95, 0.45, sole)
    for s in (1, -1): a, b = h.pt(-0.78, 1, s, -0.46), h.pt(-0.58, 1, s, -0.46); soft(m, ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, 0.64), ((b[0] - a[0]) / 2, 0.19, 0.2), GEL, r=0.04); cushion(m, ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, 0.88), ((b[0] - a[0]) / 2 - 0.02, 0.18, 0.05), REDP)
    y0, y1 = h.pt(-0.80, 1, 1)[1] - 0.26, h.pt(-1, 1, 1)[1] - 0.26; q = lambda u: (lerp(-0.80, -0.985, u) * h.L / 2, lerp(y0, y1, u), lerp(1.06, 0.70, sstep(0, 1, u)))
    for i in range(6): p, r = q(i / 6), q((i + 1) / 6); m.quad((p[0], -p[1], p[2]), (p[0], p[1], p[2]), (r[0], r[1], r[2]), (r[0], -r[1], r[2]), GEL)
    p = q(0); m.quad((p[0], -p[1], sole), (p[0], p[1], sole), (p[0], p[1], p[2]), (p[0], -p[1], p[2]), GEL); soft(m, (-h.L / 2 - 0.10, 0, 0.32), (0.24, 1.0, 0.03), GEL, r=0.02, bottom=True); stern_flag(m, -h.L / 2 + 0.35, 0.86, 0.9)
    top = lambda x: cab.top(x) + 0.06
    for s in (1, -1): beacon(m, -0.15, s * 0.52, top(-0.15) - 0.03, 0.07, 0.19); whip(m, -1.35, s * 0.5, top(-1.35) - 0.03, 1.4)
    radar(m, -0.55, 0, top(-0.55) + 0.03, 0.27, 0.19); lamp(m, 0.55, 0, top(0.55)); nav(m, 2.7, 0.66, 1.17)
    lay(m, 'CARABINIERI', 0.24, LETTER, on_hull(h, 0.0, 0.42, 0.013), 0.18, 0.06, 0.3); lay(m, '112', 0.22, LETTER, on_hull(h, -4.25, 0.36), 0.18); lay(m, 'N 107', 0.13, LETTER, on_hull(h, 3.75, 0.56, 0.014), 0.18, 0.04, 0.1)
    band(m, h, lambda f: 0.30 + 0.04 * f, lambda f: 0.33 + 0.045 * f, REDP, -0.66, 0.42, 14); buoy(m, add(q(0.42), (0, -q(0.42)[1], 0.07)), (-0.4, 0, 1), 0.27)
    for s in (1, -1): cleat(m, *h.pt(-0.86, 1, s, -0.1, 0.04)); cleat(m, *h.pt(0.6, 1, s, -0.1, 0.05)); fender(m, -2.0, s * (h.y_at(-0.357, 0.95) + 0.10), 1.02, s); fender(m, 2.0, s * (h.y_at(0.357, 0.95) + 0.10), 1.06, s)
    pulpit(m, h, 0.6, 0.2, posts=(3, 6)); cleat(m, h.L / 2 * 0.88, 0, h.zs(0.88) + 0.09); m.box((h.L / 2 * 0.985, 0, h.zs(0.985) + 0.05), (0.12, 0.04, 0.014), INOX); return m, h

def guardia_finanza(lod=False):
    """the Guardia di Finanza's lagoon launch, as those moored at the Giudecca: light grey, a glazed saloon fore and aft and the wheelhouse standing between them"""
    h = Fair(12.0, 2.9, 1.05, 0.55, 'v', ('point', 'transom'), (0.30, 0.02), sw=0.88, fine=2.9, pe=0.66, fore=(0.55, 2.0)); st = (-0.14, -0.10); D = h.D
    al = GDF; wl = col(0.60, 0.62, 0.63, 0.5); fw = Cabin(0.2, 3.65, D, 1.68, hw_of(1.14, 0.70, 0.2, 3.65, 2.2), x1t=2.85, zs=1.20, bulge=0.24, crown=0.05, roof=wl, wall=wl); wh = Cabin(-1.75, 0.75, D, 2.42, hw_of(1.10, 1.02, -1.75, 0.75), x0t=-1.65, x1t=0.05, zs=1.62, bulge=0.22, crown=0.06, roof=wl, wall=wl); af = Cabin(-4.55, -1.7, D, 1.66, hw_of(1.12, 1.16, -4.55, -1.7), x0t=-4.35, x1t=-1.7, bulge=0.0, crown=0.05, roof=wl, wall=wl)
    W = lambda a, b, z0, z1, n, g=0.05: [[(lerp(a, b, k / n) + g / 2, z0), (lerp(a, b, (k + 1) / n) - g / 2, z0), (lerp(a, b, (k + 1) / n) - g / 2, z1), (lerp(a, b, k / n) + g / 2, z1)] for k in range(n)]
    pf = W(0.85, 2.75, 1.24, 1.56, 3); pw = [[(-1.45, 1.70), (-0.55, 1.70), (-0.55, 2.26), (-1.42, 2.26)], [(-0.45, 1.70), (0.48, 1.70), (0.10, 2.26), (-0.45, 2.26)]]; pa = W(-4.25, -1.85, 1.22, 1.54, 4)
    if lod:
        m = far(h, st, 0.2, None, at=wl); m.v = [v if v[8:12] != SA(0.7) else v[:8] + al for v in m.v]; m.v = [v if v[8:12] != SB(0.7) else v[:8] + NAVY for v in m.v]
        for c, ps in ((fw, pf), (wh, pw), (af, pa)): c.build(m, True); [c.pane(m, p, lod=True, frame=None) for p in ps]
        fw.glass(m, lod=True); wh.glass(m, lod=True); m.box((-0.6, 0, 2.55), (0.12, 0.6, 0.05), BLUE); [panel(m, h, 3.55 - 0.16 * k, 0.32, 0.88, 0.14, c, 1, 0.03) for k, c in enumerate((col(0.86, 0.62, 0.03, 0.6), col(0.03, 0.30, 0.10, 0.6)))]; lay(m, 'GUARDIA DI FINANZA', 0.21, NAVY, on_hull(h, -0.5, 0.47, 0.04), 0.0, 0.10); return m, h
    m = Mesh(); shell(m, h, 40, 8, st, bottom=ANTIF); m.v = [v if v[8:12] != SA(0.7) else v[:8] + al for v in m.v]; m.v = [v if v[8:12] != SB(0.7) else v[:8] + NAVY for v in m.v]; deck(m, h, -0.99, 0.985, wl, camber=0.06, lift=0.034, nf=26); edge(m, h, RUBBER, 0.038, -0.04)
    for c, ps in ((fw, pf), (wh, pw), (af, pa)): c.build(m); [c.pane(m, p, r=0.05) for p in ps]
    fw.glass(m, ((-0.92, -0.32), (-0.28, 0.28), (0.32, 0.92))); wh.glass(m, ((-0.92, -0.32), (-0.28, 0.28), (0.32, 0.92)), 0.1, 0.92); door(m, -4.5, 0, D + 0.05, 1.60, 0.3, wl); door(m, -1.72, 0.55, 1.70, 2.34, 0.26, wl)
    bar(m, -0.35, 2.54, 1.3); F.mast(m, -1.35, 2.46, 0.42, radar=False); radar(m, -1.0, 0, 2.52, 0.26, 0.18); whip(m, -1.5, 0.8, 2.44, 1.7); whip(m, -1.5, -0.8, 2.44, 1.3); lamp(m, 0.0, 0.5, 2.45); buoy(m, (-3.0, 0.55, 1.78), (0, 0, 1)); buoy(m, (-3.0, -0.55, 1.78), (0, 0, 1)); nav(m, 0.2, 1.04, 1.9)
    lay(m, 'GUARDIA DI FINANZA', 0.21, NAVY, on_hull(h, -0.5, 0.47, 0.012), 0.0, 0.10, 0.3); lay(m, 'VAI 402', 0.10, NAVY, on_hull(h, 4.55, 0.92)); band(m, h, 0.27, 0.31, NAVY, -0.99, 0.5, 20)
    for k, c in enumerate((col(0.86, 0.62, 0.03, 0.6), col(0.03, 0.30, 0.10, 0.6))): panel(m, h, 3.55 - 0.16 * k, 0.32, 0.88, 0.14, c)
    for s in (1, -1): F.rail(m, F.sheer_pts(h, 0.42, 0.97, s, 7, inset=0.08, dz=0.04), 0.42, INOX, 0.013); grab(m, (-4.0, s * 0.92, 1.70), (-1.95, s * 0.95, 1.70), 0.06); grab(m, (0.9, s * 0.90, 1.72), (2.5, s * 0.80, 1.72), 0.06); cleat(m, *h.pt(-0.9, 1, s, -0.12, 0.05)); cleat(m, *h.pt(0.62, 1, s, -0.12, 0.05)); [fender(m, x, s * (h.y_at(x / 6, 0.95) + 0.12), 1.0, s, at=col(0.08, 0.12, 0.3, 0.4)) for x in (-3.4, 2.2)]
    stern_flag(m, -h.L / 2 + 0.2, 1.1, 0.95); soft(m, (4.45, 0, h.zs(0.74) + 0.10), (0.24, 0.24, 0.03), wl, r=0.02); return m, h

# ------------------------------------------------------------------ the big ones
def squalo(lod=False):
    """the squadra nautica's 'Squalo' class: fourteen metres, a flying bridge over the saloon, an arch full of aerials"""
    h = Fair(14.0, 4.1, 1.55, 0.75, 'v', ('point', 'transom'), (0.42, 0.0), sw=0.90, fine=2.5, pe=0.64, fore=(0.48, 2.0)); st = (-0.60, -0.30); D = h.D; sole = 0.95
    cab = Cabin(-2.6, 3.3, D - 0.02, 2.95, hw_of(1.72, 1.0, -2.6, 3.3, 2.2), x0t=-2.3, x1t=0.95, zs=1.86, bulge=0.45, crown=0.07, tumble=0.16)
    fly = Cabin(-2.55, 0.55, 2.95, 3.42, hw_of(1.35, 1.1, -2.55, 0.55), x0t=-2.7, x1t=0.25, bulge=0.30, crown=0.0, tumble=-0.05)
    side = [[(-2.05, 2.05), (-1.0, 2.05), (-1.25, 2.68), (-1.95, 2.68)], [(-0.86, 2.05), (0.45, 2.05), (0.10, 2.68), (-1.11, 2.68)], [(0.59, 2.05), (2.55, 2.05), (1.30, 2.68), (0.24, 2.68)]]
    if lod:
        m = far(h, st, 0.2, GEL); m.v = [v if v[8:12] != SA(0.7) else v[:8] + GEL for v in m.v]; m.v = [v if v[8:12] != SB(0.7) else v[:8] + NAVY for v in m.v]; cab.build(m, True); [cab.pane(m, p, lod=True, frame=None) for p in side]; cab.glass(m, lod=True); fly.build(m, True); m.box((-1.9, 0, 4.75), (0.5, 1.2, 0.05), GEL); [m.box((-2.0, s * 1.2, 4.0), (0.06, 0.04, 0.75), GEL) for s in (1, -1)]; m.box((-1.7, 0, 4.9), (0.12, 0.5, 0.06), BLUE); lay(m, 'POLIZIA', 0.22, LETTER, on_hull(h, -0.6, D - 0.56, 0.05), 0.0, 0.08); return m, h
    m = Mesh(); shell(m, h, 42, 9, st, top=GEL, bottom=ANTIF); m.v = [v if v[8:12] != SA(0.7) else v[:8] + GEL for v in m.v]; m.v = [v if v[8:12] != SB(0.7) else v[:8] + NAVY for v in m.v]
    deck(m, h, -0.36, 0.985, GEL, camber=0.10, lift=0.04, nf=24); shoulder(m, h, GEL, -1.0, -0.34, 0.42); cockpit(m, h, sole, -1.0, -0.36, 0.42, floor=TEAK); edge(m, h, GEL, 0.045, -0.06)
    cab.build(m, nu=18); [cab.pane(m, p, r=0.08) for p in side]; cab.glass(m, ((-0.93, -0.33), (-0.29, 0.29), (0.33, 0.93))); x = cab.x0; m.quad((x, -1.68, sole), (x, 1.68, sole), (x, 1.68, D + 0.02), (x, -1.68, D + 0.02), GEL); door(m, x + 0.1, 0.5, sole + 0.05, 2.75, 0.36)
    # the bridge up there: a coaming, its low screen, the console, two seats, the ladder
    fly.roof = GREYP; fly._grid(m, lambda u, v: (lerp(-2.55, 0.5, u), (2 * v - 1) * 1.28, 3.02), 4, 2, GREYP, lambda p: (0, 0, 1))
    for s in (1, -1): fly._grid(m, lambda u, v, s=s: (lambda p: (p[0], s * p[1], p[2]))(fly.side(u, v)), 10, 2, GEL, lambda p, s=s: (0, s, 0)); fly._grid(m, lambda u, v, s=s: (lambda p: (p[0], s * (p[1] - 0.09), p[2]))(fly.side(u, v)), 10, 1, GEL, lambda p, s=s: (0, -s, 0)); e = [fly.side(k / 10, 1.0) for k in range(11)]; m.tube([(p[0], s * (p[1] - 0.045), p[2]) for p in e], 0.05, GEL, segs=6)
    fly._grid(m, lambda u, v: fly.screen(2 * u - 1, v), 8, 2, GEL, lambda p: (1, 0, 0)); e = [fly.screen(k / 5 - 1, 1.0) for k in range(11)]; m.tube([add(p, (-0.045, 0, 0)) for p in e], 0.05, GEL, segs=6); F.screen(m, 0.42, 1.08, 3.44, 0.38, rake=0.6, wrap=0.42, at=F.TINT, frame=INOX, segs=10)
    soft(m, (-0.15, -0.35, 3.28), (0.26, 0.55, 0.26), GEL, r=0.06); m.quad((-0.42, -0.8, 3.42), (-0.42, 0.1, 3.42), (-0.22, 0.1, 3.56), (-0.22, -0.8, 3.56), DARK); wheel(m, (-0.5, -0.45, 3.44), 0.2, 0.4); seat(m, -1.1, -0.45, 3.0); seat(m, -1.1, 0.45, 3.0)
    for s in (1, -1): m.tube([(-3.0, s * 0.18 + 0.95, sole), (-2.55, s * 0.18 + 0.95, 3.1)], 0.018, INOX, segs=5)
    for k in range(7): u = (k + 0.5) / 7; m.cyl((lerp(-3.0, -2.55, u), 0.77, lerp(sole, 3.1, u)), (lerp(-3.0, -2.55, u), 1.13, lerp(sole, 3.1, u)), 0.016, INOX, segs=5)
    for s in (1, -1):                     # the arch
        m.tube([(-2.5, s * 1.38, 3.3), (-2.15, s * 1.30, 4.1), (-1.95, s * 1.12, 4.62), (-1.9, 0.0, 4.72)], [0.10, 0.085, 0.075, 0.075], GEL, segs=8); m.tube([(-1.45, s * 1.30, 3.4), (-1.65, s * 1.2, 4.45)], 0.025, INOX, segs=5); beacon(m, -1.92, s * 0.85, 4.72, 0.08, 0.2); whip(m, -2.0, s * 1.05, 4.66, 2.6, -0.12)
    soft(m, (-1.75, 0, 4.72), (0.55, 1.15, 0.045), GEL, r=0.04, bottom=True); scanner(m, -1.55, 4.77, 0.62); F.mast(m, -2.05, 4.75, 1.0, radar=False); lamp(m, 1.05, 0.0, 3.02, 0.11); bar(m, -1.2, 4.80, 0.9); buoy(m, (-2.62, -1.05, 3.55), (1, 0, 0.1), 0.3); nav(m, 0.2, 1.62, 2.2)
    bench(m, -5.9, 1.5, 1.35, sole, d=0.3, back=True); soft(m, (-h.L / 2 - 0.32, 0, 0.42), (0.42, 1.7, 0.045), TEAK, r=0.03, bottom=True); stern_flag(m, -h.L / 2 + 0.2, D + 0.05, 1.25)
    lay(m, 'POLIZIA', 0.22, LETTER, on_hull(h, -0.6, D - 0.56, 0.014), 0.0, 0.08); lay(m, 'POLIZIA', 0.20, NAVY, on_wall(-1.55, 1.76, cab.y), 0.12); lay(m, 'PS 708', 0.16, NAVY, on_hull(h, 4.9, 0.86))
    for s in (1, -1): F.rail(m, F.sheer_pts(h, -0.1, 0.97, s, 14, inset=0.12, dz=0.05), 0.62, INOX, 0.016, 1.0); [cleat(m, *h.pt(f, 1, s, -0.16, 0.05), s=1.6) for f in (-0.93, 0.1, 0.72)]; [fender(m, x, s * (h.y_at(x / 7, D - 0.2) + 0.15), D - 0.05, s, 0.6, 0.13) for x in (-5.2, -2.0, 1.6)]
    soft(m, (4.9, 0, h.zs(0.7) + 0.15), (0.3, 0.3, 0.03), GEL, r=0.02); m.box((h.L / 2 * 0.985, 0, h.zs(0.985) + 0.06), (0.2, 0.07, 0.02), INOX); m.tube([(5.9, 0, h.zs(0.84) + 0.1), (5.9, 0, h.zs(0.84) + 0.24)], [0.13, 0.10], INOX, segs=10); return m, h

def pattugliatore(lod=False):
    """the patrol vessel: twenty-two metres of grey steel, a bridge glazed all round, a lattice mast with two radars, a tender on its cradle"""
    h = Fair(22.0, 5.4, 2.05, 1.1, 'v', ('point', 'transom'), (0.75, 0.0), sw=0.90, fine=2.6, pe=0.62, fore=(0.52, 2.0)); st = (-0.12, -0.08); D = h.D; al = col(0.27, 0.30, 0.32, 0.4); wl = col(0.36, 0.39, 0.41, 0.4); dk = col(0.10, 0.11, 0.12, 0.15)
    lo = Cabin(-4.6, 4.2, D, 4.15, hw_of(2.05, 1.35, -4.6, 4.2, 2.4), x0t=-4.5, x1t=2.9, bulge=0.5, crown=0.05, tumble=0.08, roof=wl, wall=wl); br = Cabin(-1.6, 3.1, 4.15, 6.25, hw_of(1.85, 1.45, -1.6, 3.1), x0t=-1.5, x1t=2.45, zs=5.05, bulge=0.45, crown=0.10, tumble=0.10, roof=wl, wall=wl)
    pl = [[(x, 3.05), (x + 0.62, 3.05), (x + 0.62, 3.6), (x, 3.6)] for x in (-3.6, -2.3, -1.0, 0.3, 1.6)]; pb = [[(-1.25 + k * 0.98, 5.10), (-0.38 + k * 0.98, 5.10), (-0.38 + k * 0.98 - (0.2 if k == 3 else 0), 5.95), (-1.25 + k * 0.98, 5.95)] for k in range(4)]
    if lod:
        m = far(h, st, 0.2, None, at=dk); m.v = [v if v[8:12] != SA(0.7) else v[:8] + al for v in m.v]; m.v = [v if v[8:12] != SB(0.7) else v[:8] + al for v in m.v]
        for c, ps in ((lo, pl), (br, pb)): c.build(m, True); [c.pane(m, p, lod=True, frame=None) for p in ps]
        br.glass(m, lod=True); m.cyl((-0.9, 0, 6.3), (-1.3, 0, 9.6), 0.12, wl, segs=5); m.box((-0.95, 0, 7.6), (0.2, 0.9, 0.08), GEL); m.tube([(-9.0, 0.0, 2.9), (-5.9, 0, 2.95)], 0.5, TUBE, segs=6); m.box((0.6, 0, 6.5), (0.14, 0.8, 0.07), BLUE); [panel(m, h, 5.9 - 0.42 * k, 0.55, 1.95, 0.36, c, 1, 0.05) for k, c in enumerate((col(0.86, 0.62, 0.03, 0.5), col(0.03, 0.30, 0.10, 0.5)))]; lay(m, 'GUARDIA DI FINANZA', 0.62, NAVY, on_hull(h, -0.8, 0.85, 0.06), 0.0, 0.14); return m, h
    m = Mesh(); shell(m, h, 44, 9, st, bottom=col(0.28, 0.05, 0.04, 0.2)); m.v = [v if v[8:12] != SA(0.7) else v[:8] + al for v in m.v]; m.v = [v if v[8:12] != SB(0.7) else v[:8] + al for v in m.v]; band(m, h, 0.03, 0.16, BLACK, -0.99, 0.72, 34); deck(m, h, -0.99, 0.985, dk, camber=0.09, lift=0.02, nf=34); edge(m, h, RUBBER, 0.07, -0.10, trim=None)
    lo.build(m, nu=16); [lo.pane(m, p, r=0.12, fw=0.02) for p in pl]; br.build(m, nu=16); [br.pane(m, p, r=0.07, fw=0.018) for p in pb]; br.glass(m, ((-0.95, -0.58), (-0.54, -0.20), (-0.16, 0.16), (0.20, 0.54), (0.58, 0.95)), 0.06, 0.88); door(m, -4.56, 0, D + 0.06, 3.95, 0.38, wl); door(m, -1.56, 0.7, 4.2, 6.0, 0.36, wl)
    # round the bridge: its walkway and rails
    for s in (1, -1):
        w = lambda x: lo.y(x, 4.15); pts = [(x, s * (w(x) - 0.06), 4.18) for x in (-4.4, -3.4, -2.4, -1.4, -0.4, 0.6, 1.6, 2.6)]; F.rail(m, pts, 0.95, wl, 0.02, 0.9); F.rail(m, F.sheer_pts(h, -0.97, 0.95, s, 24, inset=0.14, dz=0.03), 0.95, wl, 0.02, 1.4)
        m.tube([(p[0], p[1], p[2] + 0.48) for p in pts], 0.012, wl, segs=4); q = F.sheer_pts(h, -0.97, 0.95, s, 24, inset=0.14, dz=0.03); m.tube([(p[0], p[1], p[2] + 0.48) for p in q], 0.012, wl, segs=4); buoy(m, (-1.0, s * (br.y(-1.0, 4.7) + 0.07), 4.65), (0, 1, 0), 0.32, 0.065); buoy(m, (-4.0, s * (lo.y(-4.0, 3.2) + 0.07), 2.75), (0, 1, 0), 0.32, 0.065); nav(m, 1.8, br.y(1.8, 5.0) + 0.02, 4.75)
        [cleat(m, *h.pt(f, 1, s, -0.3, 0.05), s=2.6) for f in (-0.92, -0.35, 0.3, 0.75)]; [fender(m, x, s * (h.y_at(x / 11, D - 0.4) + 0.2), D - 0.2, s, 0.8, 0.17, col(0.08, 0.1, 0.16, 0.3)) for x in (-9.4, -7.6)]
        m.tube([(-4.5, s * 0.45 - 1.35, 2.1), (-4.95, s * 0.45 - 1.35, 2.1)], 0.02, wl, segs=4)
    # the mast: four legs, its braces, two platforms, two radars, lamps and aerials
    T = lambda z, sx, sy: (lerp(-0.9, -1.25, (z - 6.3) / 3.6) + sx * lerp(0.55, 0.14, (z - 6.3) / 3.6), sy * lerp(0.55, 0.14, (z - 6.3) / 3.6), z)
    for sx in (1, -1):
        for sy in (1, -1): m.tube([T(6.3, sx, sy), T(9.9, sx, sy)], 0.036, wl, segs=5)
    zs = [6.3 + 0.6 * k for k in range(7)]
    for a, b in zip(zs[:-1], zs[1:]):
        for c, d in (((1, 1), (1, -1)), ((1, -1), (-1, -1)), ((-1, -1), (-1, 1)), ((-1, 1), (1, 1))): m.tube([T(a, *c), T(b, *d)], 0.016, wl, segs=4, caps=False); m.tube([T(b, *c), T(b, *d)], 0.016, wl, segs=4, caps=False)
    m.box((-0.45, 0, 7.55), (0.55, 0.45, 0.03), wl); scanner(m, -0.25, 7.58, 0.95); m.box((-0.75, 0, 8.75), (0.4, 0.3, 0.025), wl); radar(m, -0.6, 0, 8.78, 0.3, 0.22); m.cyl((-1.25, -0.95, 9.3), (-1.25, 0.95, 9.3), 0.028, wl, segs=5); m.cyl((-1.25, 0, 9.9), (-1.28, 0, 11.0), 0.025, wl, segs=5)
    for y in (-0.95, -0.5, 0.5, 0.95): whip(m, -1.25, y, 9.3, 1.3, 0.0)
    for y in (-1.3, 1.3): whip(m, -1.35, y, 6.3, 3.2, -0.1); beacon(m, 0.95, y * 0.8, 6.33, 0.10, 0.26); lamp(m, 2.1, y * 0.75, 6.3, 0.13)
    bar(m, 0.55, 6.42, 1.5); m.tube([(-1.27, 0, 9.95), (-1.27, 0, 10.05)], 0.05, LAMP, segs=6)
    # the fire monitor forward, the hatch, the windlass; aft the funnel's vents and the tender on its cradle under the little crane
    m.cyl((6.2, 0, h.zs(0.56) + 0.05), (6.2, 0, h.zs(0.56) + 0.75), 0.16, wl, segs=10); soft(m, (6.2, 0, h.zs(0.56) + 0.9), (0.22, 0.2, 0.16), REDP, r=0.05, bottom=True); m.tube([(6.35, 0, h.zs(0.56) + 0.95), (7.05, 0, h.zs(0.56) + 1.15)], [0.07, 0.05], REDP, segs=8); soft(m, (7.9, 0, h.zs(0.72) + 0.12), (0.4, 0.4, 0.05), wl, r=0.03); m.cyl((9.0, -0.35, h.zs(0.82) + 0.28), (9.0, 0.35, h.zs(0.82) + 0.28), 0.16, dk, segs=10); m.box((9.0, 0, h.zs(0.82) + 0.12), (0.25, 0.25, 0.14), wl)
    for s in (1, -1): soft(m, (-3.9, s * 1.1, 4.5), (0.45, 0.35, 0.35), wl, r=0.06); [m.box((-3.9, s * 1.46, 4.33 + 0.12 * k), (0.36, 0.012, 0.03), dk) for k in range(4)]
    t, th_ = tender(); k = 1.0; ox, oz = -7.6, D + 0.42; m.v += [(v[0] * k + ox, v[1] * k, v[2] * k + oz) + v[3:] for v in t.v]
    for x in (-8.6, -6.7): m.box((x, 0, D + 0.18), (0.06, 0.75, 0.14), wl)
    m.cyl((-5.4, -1.6, D), (-5.4, -1.6, D + 1.9), 0.11, wl, segs=9); m.tube([(-5.4, -1.6, D + 1.85), (-6.6, -0.8, D + 2.35), (-7.6, -0.1, D + 2.5)], [0.09, 0.07, 0.05], wl, segs=7); m.tube([(-7.6, -0.1, D + 2.5), (-7.6, -0.1, D + 1.3)], 0.012, BLACK, segs=4); stern_flag(m, -h.L / 2 + 0.3, D + 0.05, 1.9)
    lay(m, 'GUARDIA DI FINANZA', 0.62, NAVY, on_hull(h, -0.8, 0.85), 0.0, 0.14); lay(m, 'G 214', 0.55, LETTER, on_hull(h, 7.9, 1.45))
    for q, c in enumerate((col(0.86, 0.62, 0.03, 0.5), col(0.03, 0.30, 0.10, 0.5))): panel(m, h, 5.9 - 0.42 * q, 0.55, 1.95, 0.36, c)
    return m, h

# name, model, family, material, propulsion, hp, how many in the catalogue (0: its lines are there already), parts
FLEET = [('polizia_locale', polizia_locale, 'lancia', 'plastic', 'inboard', 260), ('polizia', polizia, 'taxi', 'plastic', 'inboard', 370), ('carabinieri', carabinieri, 'taxi', 'plastic', 'inboard', 370), ('guardia_finanza', guardia_finanza, 'taxi', 'plastic', 'inboard', 370),
         ('polizia_tender', tender, 'police', 'rubber', 'outboard', 20), ('polizia_rib', rib, 'police', 'rubber', 'outboard', 400), ('polizia_moto', jet, 'police', 'plastic', 'inboard', 180), ('polizia_squalo', squalo, 'police', 'plastic', 'inboard', 900), ('guardia_pattugliatore', pattugliatore, 'police', 'steel', 'inboard', 2400)]
PAINT = {'polizia_locale': (ROYAL, LETTER), 'polizia': (SKY, GEL), 'carabinieri': (NAVY, REDP), 'guardia_finanza': (GDF, NAVY)}
MOTORS = {'polizia_tender': [('ob_20_black', -1.95, 0.0, 0.44)], 'polizia_rib': [('ob_200_black', -3.98, 0.36, 0.72), ('ob_200_black', -3.98, -0.36, 0.72)]}
SIZE = {'polizia_tender': (4.2, 1.85), 'polizia_rib': (8.4, 2.95), 'polizia_moto': (3.35, 1.2), 'polizia_squalo': (14.6, 4.25), 'guardia_pattugliatore': (22.0, 5.6)}      # over all, with the tubes and the platforms

def lines(L, hulls):
    """the catalogue: the old four keep their lines but for the paint and the plates; the new ones have one line each, at the end"""
    f = lambda a: '%g,%g,%g,%g' % a; out = []; rest = ' '.join(f(a) for a in (SC(0.2), SD(0.3), SE(0.1), SF(0.15)))
    for l in L:
        s = l.split(' | ') if not l.startswith('#') else [l]; n = s[0].split()[1].split('/')[-1] if len(s) > 2 else ''
        if n in SIZE: continue
        if n in PAINT: p = s[1].split(); a, b = PAINT[n]; p[0], p[1] = f(a), f(b); s[1] = ' '.join(p); h = hulls[n]; s[2] = ' '.join(q for q in s[2].split() if q.startswith('line_')); l = ' | '.join(s)
        if l: out.append(l)
    k = sum(1 for l in out if not l.startswith('#'))          # a boat's number is its place in the list
    for name, fn, fam, mat, prop, hp in FLEET:
        if name not in SIZE: continue
        a, b = SIZE[name]; paint = ' '.join(f(q) for q in (GEL, NAVY, (-1.2, 0.8, 0.8, 0.8), (-1.3, 0.05, 0.06, 0.09), (-1.1, 0.05, 0.05, 0.05), (-1.15, 0.05, 0.08, 0.2)))
        out.append('%d %s/%s %.2f %.2f %s %s %g | %s | %s' % (k, fam, name, a, b, mat, prop, hp, paint, ' '.join('%s@%.3f,%.3f,%.3f,0,0' % (n, x, y, z) for n, x, y, z in MOTORS.get(name, [])) or '-')); k += 1
    return out

if __name__ == '__main__':
    OUT = _ARGS[0] if _ARGS else B.OUT; ONLY = _ARGS[1].split(',') if len(_ARGS) > 1 else None; P = os.path.join(OUT, 'parts'); hulls = {}; n = {}
    for name, fn, *_ in FLEET:
        if ONLY and name not in ONLY: hulls[name] = fn(True)[1]; continue
        m, h = fn(); hulls[name] = h; q, _h = fn(True); n[name] = (m.write(os.path.join(P, 'hull_%s.mesh' % name)), q.write(os.path.join(P, 'hull_%s_lod.mesh' % name)))
        C.cover(h, 0.24).write(os.path.join(P, 'cover_%s.mesh' % name)); B.deck_cap(h).write(os.path.join(P, 'deck_%s.mesh' % name))
    c = os.path.join(OUT, 'catalog.txt'); L = open(c).read().split('\n'); open(c, 'w').write('\n'.join(lines(L, hulls)) + '\n'); print(n)
