"""La topa - the Venetian lagoon boat: a topo with the stern cut square (a flat transom, the "specchio", to hang an
outboard on), flat bottomed and round in the sides, today the summer boat of Venetians
with its tendalino (canopy), cushions and an outboard (about 7.0 m x 2.05 m).
Built from scratch as the wooden boat is built: plank on frame. The hull is made of separate strakes (each a curved
plank with its own thickness and a dark seam to the next), laid round a flat bottom with a soft, round turn of the bilge
and a rounded stern; the tall raked stem post (asta) and the stern post, the wide caprail, the painted sheer strake,
the floorboards, the frames inside, the U of cushions aft, the tendalino on its bent frame, forcole for rowing,
the outboard well in the stern.
  python3 topa.py OUTDIR"""
import math, os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import studio as S
from mathutils import Vector

OUT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith('-') else 'out')
os.makedirs(OUT, exist_ok=True)
L = 7.0
XA, XF = -3.40, 3.45

def ss(a, b, x):
    t = min(1.0, max(0.0, (x - a) / (b - a))); return t * t * (3 - 2 * t)
def lp(a, b, t): return a + (b - a) * t

# ---------------------------------------------------------------- the lines: plan (half beam), sheer, bottom
def beam(x):          # half breadth at the sheer: full body, a fine bow, a rounded stern that stays fairly wide
    if x >= 0:
        t = x / XF; return 1.02 * (1 - t ** 2.1) ** 0.62 + 0.01
    t = x / XA; return 1.02 * (1 - 0.26 * t ** 2.4) + 0.01
def sheer(x): return 0.66 + 0.10 * (abs(x) / 3.4) ** 2 + 0.22 * ss(1.0, XF, x) ** 2.2
def bottom(x):        # the flat bottom rises (rocker) to both ends, much more to the bow
    return -0.12 + 0.50 * ss(0.8, XF, x) ** 1.6 + 0.10 * ss(-1.8, XA, x) ** 1.4
def flat_w(x):        # half width of the flat bottom
    return 0.80 * beam(x)

NSTRAKE = 7            # planks each side, garboard to sheer strake
def section(x, v):
    """point on the section at girth parameter v (0 = centre of the bottom, 1 = sheer); the bilge a round arc"""
    b = beam(x); fb = flat_w(x); zb = bottom(x); zs = sheer(x)
    if v <= 0.25:                      # the flat bottom
        t = v / 0.25; return (fb * t, zb)
    t = (v - 0.25) / 0.75              # round bilge + flared topsides up to the sheer
    a = t * math.pi / 2 * 0.85
    y = fb + (b - fb) * (math.sin(a) / math.sin(math.pi / 2 * 0.85)) ** 0.8
    z = zb + (zs - zb) * (1 - math.cos(a)) / (1 - math.cos(math.pi / 2 * 0.85))
    return (y, z)

S.reset()
M = S.mat
M('paint_blue', (0.03, 0.20, 0.13), rough=0.08, coat=1.0, gloss=0.92)       # deep racing green, high gloss
M('paint_white', (0.48, 0.22, 0.08), rough=0.12, coat=1.0, gloss=0.9, grain=((0.34, 0.14, 0.04), (0.62, 0.30, 0.11), (0.25, 35, 35)))   # varnished sheer strake
M('sheer_red', (0.90, 0.86, 0.74), rough=0.2, coat=0.8)        # a cream band under it
M('antifoul', (0.07, 0.07, 0.08), rough=0.6)
M('seam', (0.05, 0.05, 0.05), rough=0.6)
M('varnish', (0.52, 0.27, 0.10), rough=0.2, coat=1.0, grain=((0.38, 0.18, 0.06), (0.66, 0.38, 0.16), (0.3, 40, 40)))
M('larch', (0.66, 0.46, 0.25), rough=0.55, grain=((0.54, 0.36, 0.18), (0.76, 0.58, 0.34), (0.3, 45, 45)))
M('inside', (0.86, 0.84, 0.78), rough=0.6)
M('cushion', (0.93, 0.90, 0.82), rough=0.5, coat=0.15)
M('cushion_b', (0.90, 0.87, 0.78), rough=0.5, coat=0.15)
M('piping', (0.03, 0.20, 0.13), rough=0.5)
M('chrome', (0.92, 0.93, 0.95), rough=0.06, metal=1.0, gloss=0.95)
M('dash', (0.05, 0.05, 0.055), rough=0.5)
M('glass', (0.6, 0.68, 0.7), rough=0.02, alpha=0.3, gloss=0.95, glass=True)
M('canvas', (0.90, 0.88, 0.80), rough=0.85, gloss=0.08)
M('iron', (0.20, 0.20, 0.21), rough=0.4, metal=0.8)
M('brass', (0.80, 0.62, 0.28), rough=0.2, metal=1.0)
M('rope', (0.88, 0.82, 0.66), rough=0.9, gloss=0.05)
M('lamp_r', (0.95, 0.08, 0.06), rough=0.1, emit=1.2); M('lamp_g', (0.08, 0.85, 0.25), rough=0.1, emit=1.2); M('lamp_w', (1, 0.97, 0.9), rough=0.05, emit=1.2)
C = S.collection('topa')

def quads(v, f, rows, flip=False, closed=False):
    base = len(v); n = len(rows[0])
    for r in rows: v.extend(r)
    for r in range(len(rows) - 1):
        for i in range(n if closed else n - 1):
            i2 = (i + 1) % n
            q = (base + r * n + i, base + r * n + i2, base + (r + 1) * n + i2, base + (r + 1) * n + i)
            f.append(q[::-1] if flip else q)

NX = 150
XS = [XA + (XF - XA) * (0.5 - 0.5 * math.cos(math.pi * j / NX)) for j in range(NX + 1)]
def stern_round(x, y, z):
    """the round stern: the hull's after end curves round in plan instead of a flat transom"""
    if x > XA + 0.45: return x
    t = (XA + 0.45 - x) / 0.45
    return x + 0.0 * t

# ---------------------------------------------------------------- the strakes: each its own plank, a seam between
PLANK_T = 0.022
for side in (1, -1):
    for k in range(NSTRAKE):
        v0 = 0.25 + 0.75 * k / NSTRAKE + 0.004; v1 = 0.25 + 0.75 * (k + 1) / NSTRAKE - 0.004
        rows_o, rows_i = [], []
        for x in XS:
            row_o, row_i = [], []
            for q in range(5):
                v = lp(v0, v1, q / 4)
                y, z = section(x, v)
                y2, z2 = section(x, min(1, v + 0.01))
                ny, nz = (z2 - z), -(y2 - y); ln = math.hypot(ny, nz) or 1; ny /= ln; nz /= ln
                # each strake stands proud by a hair at its lower edge (the plank laps)
                lap = 0.004 * (1 - q / 4)
                row_o.append((x, side * (y + ny * lap), z + nz * lap))
                row_i.append((x, side * (y - ny * PLANK_T), z - nz * PLANK_T))
            rows_o.append(row_o); rows_i.append(row_i)
        v_, f_ = [], []
        quads(v_, f_, rows_o, flip=(side > 0))
        quads(v_, f_, rows_i, flip=(side < 0))
        # the plank's edges (top and bottom) close it, showing as the dark seams
        quads(v_, f_, [[r[0] for r in rows_o], [r[0] for r in rows_i]], flip=(side < 0))
        quads(v_, f_, [[r[-1] for r in rows_o], [r[-1] for r in rows_i]], flip=(side > 0))
        if k >= NSTRAKE - 2: mt = 'paint_white'
        elif k == NSTRAKE - 3: mt = 'sheer_red'
        else: mt = 'paint_blue'
        mats = []
        nq = (len(XS) - 1) * 4
        mats = [mt] * (2 * nq) + ['seam'] * (2 * (len(XS) - 1))
        if k <= 1:     # the lower strakes below the waterline take the antifouling
            mats = []
            for half in range(2):
                for r in range(len(XS) - 1):
                    for q in range(4):
                        z = rows_o[r][q][2]
                        mats.append('antifoul' if z < 0.03 else mt)
            mats += ['seam'] * (2 * (len(XS) - 1))
        S.obj('strake', v_, f_, mats, C, sharp=50.0)
# the flat bottom (planked athwartships underneath, one panel here) with its keelson
bv, bf = [], []
rr = []
for x in XS:
    y, z = section(x, 0.25)
    rr.append([(x, y * (1 - 2 * j / 10), bottom(x)) for j in range(11)])
quads(bv, bf, rr, flip=False)
S.obj('bottom', bv, bf, 'antifoul', C, smooth=True)
# the stern: the strakes close round a small rounded stern board
sv, sf = [], []
x0 = XS[0]
ring = []
for side in (1, -1):
    pts = [section(x0, 0.25 + 0.75 * q / 14) for q in range(15)]
    ring += [(x0, side * p[0], p[1]) for p in (pts if side > 0 else pts[::-1])]
c0 = len(sv); sv.append((x0 - 0.02, 0, (bottom(x0) + sheer(x0)) / 2))
sv += ring
for i in range(len(ring) - 1): sf.append((c0, 1 + i, 2 + i))
S.obj('transom', sv, sf, 'paint_blue', C, smooth=False)

def rod(pts, r, mt, segs=10, closed=False, name='rod', flat=1.0):
    vs = [Vector(p) for p in pts]; nP = len(vs); prev = None; rings = []
    for i in range(nP):
        a = vs[(i - 1) % nP] if closed else vs[max(i - 1, 0)]; b = vs[(i + 1) % nP] if closed else vs[min(i + 1, nP - 1)]
        t = (b - a).normalized()
        if prev is None:
            ref = Vector((0, 0, 1)) if abs(t.z) < 0.9 else Vector((1, 0, 0)); prev = t.cross(ref).cross(t).normalized()
        nrm = (prev - t * prev.dot(t)).normalized(); prev = nrm; bi = t.cross(nrm)
        rings.append([tuple(vs[i] + r * (math.cos(2 * math.pi * k / segs) * nrm + flat * math.sin(2 * math.pi * k / segs) * bi)) for k in range(segs)])
    if closed: rings.append(rings[0])
    v, f = [], []
    quads(v, f, rings, closed=True)
    if not closed:
        c0 = len(v); v.append(tuple(pts[0])); c1 = len(v); v.append(tuple(pts[-1])); last = (len(rings) - 1) * segs
        for k in range(segs): f.append((c0, (k + 1) % segs, k)); f.append((c1, last + k, last + (k + 1) % segs))
    return S.obj(name, v, f, mt, C, sharp=70.0)

def block(name, c, h, mt, bev=0.012, yaw=0.0):
    x, y, z = c; a, b, d = h; ca, sa = math.cos(yaw), math.sin(yaw)
    P = lambda dx, dy, dz: (x + dx * ca - dy * sa, y + dx * sa + dy * ca, z + dz)
    v = [P(-a, -b, -d), P(a, -b, -d), P(a, b, -d), P(-a, b, -d), P(-a, -b, d), P(a, -b, d), P(a, b, d), P(-a, b, d)]
    return S.obj(name, v, [(0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)], mt, C, sharp=80, bevel=bev)

# caprail: a wide varnished rail along the sheer, both sides, joining at the stem
for side in (1, -1):
    rv, rf = [], []
    rr = []
    for x in XS[2:-2]:
        y, z = section(x, 1.0)
        rr.append([(x, side * (y + 0.03), z + 0.005), (x, side * (y + 0.03), z + 0.035), (x, side * (y - 0.07), z + 0.035), (x, side * (y - 0.07), z + 0.005)])
    quads(rv, rf, rr, flip=(side < 0), closed=True)
    S.obj('caprail', rv, rf, 'varnish', C, sharp=60.0)
    # the rubbing strip along the sheer strake
    rod([(x, side * (section(x, 0.93)[0] + 0.012), section(x, 0.93)[1]) for x in XS[3:-3:3]], 0.018, 'varnish', 8, name='rubbing', flat=0.6)
# stem post (asta): tall, raked, its head curling forward; iron band; stern post
stem = []
for k in range(16):
    t = k / 15
    z = lp(bottom(XF) - 0.02, sheer(XF) + 0.42, t)
    stem.append((XF + 0.04 + 0.22 * t ** 1.6, 0.0, z))
rod(stem, 0.045, 'varnish', 10, name='stem_post', flat=0.65)
rod([(p[0] + 0.045, 0, p[2]) for p in stem[:-3]], 0.011, 'iron', 6, name='stem_iron')
block('transom_cap', (XA + 0.03, 0, sheer(XA) + 0.025), (0.05, beam(XA) - 0.01, 0.018), 'varnish', 0.008)
block('ob_pad', (XA - 0.04, 0, sheer(XA) - 0.13), (0.035, 0.20, 0.13), 'varnish', 0.006)

def inner(x, z):
    sec = [section(x, 0.25 + 0.75 * q / 30) for q in range(31)]
    for (y0, z0), (y1, z1) in zip(sec[:-1], sec[1:]):
        if z0 <= z <= z1: return y0 + (y1 - y0) * (z - z0) / max(z1 - z0, 1e-4) - PLANK_T - 0.01
    return sec[-1][0] - PLANK_T - 0.01
# frames inside (ribs) every 0.33 m, floorboards, the foredeck and the stern deck
FL = 0.05
for k in range(18):
    x = lp(XA + 0.55, XF - 0.8, k / 17)
    for side in (1, -1):
        pts = []
        for q in range(16):
            v = 0.25 + 0.75 * q / 15
            y, z = section(x, v)
            y2, z2 = section(x, min(1, v + 0.01))
            ny, nz = (z2 - z), -(y2 - y); ln = math.hypot(ny, nz) or 1; ny /= ln; nz /= ln
            yy, zz = y - ny * (PLANK_T + 0.03), z - nz * (PLANK_T + 0.03)
            if zz < FL + 0.02: continue
            pts.append((x, side * yy, zz))
        if len(pts) > 1: rod(pts, 0.022, 'inside', 4, name='frame', flat=0.6)
for j in range(7):
    y = -0.66 + j * 0.22
    block('floorboard', (-0.45, y, FL + 0.01), (1.85, 0.10, 0.012), 'larch', 0.004)
fd = []
for x in XS:
    if x < 2.15: continue
    y, z = section(x, 1.0)
    fd.append([(x, y * (1 - 2 * j / 12), z + 0.04 + 0.04 * (1 - (1 - 2 * j / 12) ** 2)) for j in range(13)])
fv, ff = [], []; quads(fv, ff, fd, flip=True); S.obj('foredeck', fv, ff, 'varnish', C, smooth=True)
for j in range(1, 6):
    yy = -0.5 + j * 0.17
    rod([(2.16, yy, section(2.16, 1)[1] + 0.085), (XF - 0.2, yy * 0.2, sheer(XF - 0.2) + 0.08)], 0.003, 'seam', 4, name='deck_seam')
# cushions: a U-shaped lounge in the stern, the long bow cushion; the cushion bases
ys = inner(-2.4, 0.45)
block('aft_base', (-2.75, 0, FL + 0.20), (0.32, inner(-2.75, FL) - 0.14, 0.20), 'inside', 0.02)
block('aft_cush', (-2.75, 0, FL + 0.46), (0.32, inner(-2.75, 0.45) - 0.04, 0.06), 'cushion', 0.05)
for side in (1, -1):
    block('side_base', (-1.70, side * (inner(-1.7, FL) - 0.30), FL + 0.20), (0.75, 0.18, 0.20), 'inside', 0.02)
    block('side_cush', (-1.70, side * (inner(-1.7, 0.4) - 0.24), FL + 0.46), (0.75, 0.22, 0.06), 'cushion', 0.05)
    block('back_cush', (-1.70, side * (inner(-1.7, 0.6) - 0.06), FL + 0.70), (0.72, 0.05, 0.16), 'cushion_b', 0.04)
block('aft_back', (-3.02, 0, FL + 0.70), (0.05, inner(-3.0, 0.6) - 0.08, 0.16), 'cushion_b', 0.04)
block('aft_pipe', (-2.75, 0, FL + 0.405), (0.325, inner(-2.75, 0.45) - 0.035, 0.008), 'piping', 0.006)
block('bow_cush', (1.55, 0, FL + 0.40), (0.55, inner(1.55, 0.4) - 0.06, 0.06), 'cushion', 0.05)
block('bow_base', (1.55, 0, FL + 0.17), (0.55, inner(1.55, FL) - 0.14, 0.17), 'inside', 0.02)
# the helm: a varnished console with a curved screen and a chrome-spoked wheel, to starboard amidships
CX, CY = 0.15, -0.48
block('console', (CX, CY, FL + 0.40), (0.24, 0.20, 0.40), 'varnish', 0.02)
block('console_dash', (CX - 0.05, CY, FL + 0.82), (0.19, 0.19, 0.025), 'dash', 0.015)
for yy in (CY + 0.09, CY - 0.02):
    rod([(CX - 0.12, yy, FL + 0.845), (CX - 0.12, yy, FL + 0.855)], 0.035, 'chrome', 14, name='gauge')
wc = (CX - 0.36, CY - 0.04, FL + 0.86)
rod([(wc[0] - 0.17 * math.sin(a) * 0.5, wc[1] + 0.17 * math.cos(a), wc[2] + 0.17 * math.sin(a) * 0.86) for a in [2 * math.pi * i / 36 for i in range(36)]], 0.015, 'varnish', 10, True, 'wheel')
for a in (0.4, 0.4 + 2.09, 0.4 + 4.19):
    rod([wc, (wc[0] - 0.16 * math.sin(a) * 0.5, wc[1] + 0.16 * math.cos(a), wc[2] + 0.16 * math.sin(a) * 0.86)], 0.007, 'chrome', 8, name='spoke')
rod([wc, (CX - 0.24, CY - 0.04, FL + 0.80)], 0.022, 'chrome', 10, name='column')
rod([(CX - 0.18, CY + 0.17, FL + 0.78), (CX - 0.30, CY + 0.19, FL + 0.92)], 0.009, 'chrome', 8, name='throttle')
ws = [[(CX + 0.20 - q * 0.10, CY + 0.22 * (1 - 2 * k / 8), FL + 0.84 + q * 0.26) for k in range(9)] for q in range(2)]
from mathutils import Vector as _V
gv, gf = [], []
base = 0
for r in ws: gv.extend(r)
for k in range(8): gf.append((k, k + 1, 9 + k + 1, 9 + k))
S.obj('screen', gv, gf, 'glass', C, solidify=0.006)
rod(ws[1], 0.008, 'chrome', 8, name='screen_top')
block('helm_seat', (CX - 0.72, CY, FL + 0.24), (0.20, 0.20, 0.24), 'varnish', 0.015)
block('helm_cush', (CX - 0.72, CY, FL + 0.52), (0.21, 0.21, 0.045), 'cushion', 0.035)
# a sun pad over the foredeck, piped in green, with a chrome grab rail each side
for k, (x0, x1) in enumerate(((2.20, 2.70), (2.70, 3.05))):
    xm = (x0 + x1) / 2; y, z = section(xm, 1.0)
    block('bow_pad', (xm, 0, z + 0.13), ((x1 - x0) / 2 - 0.01, y - 0.18 - 0.06 * k, 0.045), 'cushion', 0.04)
for side in (1, -1):
    pts = [(x, side * (section(x, 1.0)[0] - 0.09), section(x, 1.0)[1] + 0.09) for x in [2.25 + 0.75 * k / 8 for k in range(9)]]
    rod([(pts[0][0], pts[0][1], pts[0][2] - 0.06)] + pts + [(pts[-1][0], pts[-1][1], pts[-1][2] - 0.06)], 0.010, 'chrome', 8, name='grab')
# forcole for rowing (one each side, amidships) and the iron oarlocks, bow light, cleats, mooring line
def forcola(x, side):
    y, z = section(x, 1.0)
    pts = [(x, side * (y - 0.02), z + 0.03 + 0.30 * t) for t in [q / 8 for q in range(9)]]
    rod(pts, 0.035, 'varnish', 10, name='forcola', flat=0.55)
    rod([(x + 0.03, side * (y - 0.02), z + 0.22), (x + 0.09, side * (y - 0.02), z + 0.30), (x + 0.05, side * (y - 0.02), z + 0.36)], 0.018, 'varnish', 8, name='forcola_horn')
forcola(0.35, 1); forcola(0.35, -1)
for side in (1, -1):
    for x in (2.55, -3.0):
        y, z = section(x, 1.0)
        block('cleat', (x, side * (y - 0.06), z + 0.05), (0.07, 0.016, 0.012), 'brass', 0.006)
    y, z = section(2.9, 0.9)
    block('nav', (2.9, side * (y + 0.012), z), (0.05, 0.008, 0.02), 'lamp_r' if side > 0 else 'lamp_g', 0.006)
for q in range(6):
    r = 0.13 - q * 0.016
    rod([(2.65 + r * math.cos(a), r * math.sin(a), sheer(2.65) + 0.10 + q * 0.006) for a in [2 * math.pi * k / 18 for k in range(18)]], 0.009, 'rope', 6, True, 'coil')
rod([(XA + 0.30, -0.55, sheer(XA + 0.3) + 0.03), (XA + 0.30, -0.55, sheer(XA + 0.3) + 0.85)], 0.01, 'brass', 8, name='stern_pole')
block('stern_lamp', (XA + 0.30, -0.55, sheer(XA + 0.3) + 0.88), (0.025, 0.025, 0.035), 'lamp_w', 0.015)

S.export(C, os.path.join(OUT, 'topa'))
if '--norender' not in sys.argv:
    S.photos(OUT, 'topa', L)
