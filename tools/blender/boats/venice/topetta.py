"""La topetta - the small, narrow Venetian topa (about 6.1 m x 1.50 m, built in larch and oak, painted in polyurethane):
light, easy to steer, slim enough for the narrowest rii. This one is the smart modern kind: deep navy glossy hull,
cream boot stripe, varnished mahogany capping and foredeck, a little steering console to starboard, a varnished
bench aft and an outboard on the transom.
Built from scratch with its own method: the hull comes from Bezier curves - a cubic sheer, a cubic keel/rocker line,
a cubic plan - and every section is a quadratic Bezier from the keel through a chine control point to the sheer, which
gives the topetta's flat-floored, flaring sections and its sharp, rising, slightly hollow bow.
  python3 topetta.py OUTDIR"""
import math, os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import studio as S
from mathutils import Vector

OUT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith('-') else 'out')
os.makedirs(OUT, exist_ok=True)
L = 6.1
XT, XS = -2.95, 3.15

def bez3(p0, p1, p2, p3, t):
    a = (1 - t) ** 3; b = 3 * (1 - t) ** 2 * t; c = 3 * (1 - t) * t * t; d = t ** 3
    return tuple(a * p0[i] + b * p1[i] + c * p2[i] + d * p3[i] for i in range(len(p0)))
def curve_at_x(ctrl, x, n=200):
    """y of a cubic Bezier (x, y) curve at a given x (sampled and interpolated)"""
    pts = [bez3(*ctrl, t=k / n) for k in range(n + 1)]
    for a, b in zip(pts[:-1], pts[1:]):
        if (a[0] - x) * (b[0] - x) <= 0:
            t = (x - a[0]) / (b[0] - a[0]) if b[0] != a[0] else 0
            return a[1] + (b[1] - a[1]) * t
    return pts[0][1] if x < pts[0][0] else pts[-1][1]

SHEER = ((XT, 0.56), (-0.5, 0.52), (2.0, 0.62), (XS, 1.02))            # (x, z) - low aft, sweeping up to the bow
KEEL = ((XT, -0.10), (0.4, -0.13), (2.4, -0.10), (XS - 0.10, 0.50))     # rocker, the forefoot rounding up
PLAN = ((XT, 0.56), (-0.6, 0.80), (1.6, 0.74), (XS, 0.012))            # half breadth at the sheer
FLOOR = ((XT, 0.44), (-0.4, 0.52), (1.8, 0.34), (XS, 0.0))             # half width of the flat floor

def lines(x):
    return curve_at_x(SHEER, x), curve_at_x(KEEL, x), curve_at_x(PLAN, x), curve_at_x(FLOOR, x)

def section(x, n=20):
    """quadratic Bezier per section: keel centre -> (chine control) -> sheer, the floor flat first"""
    zs, zk, b, fw = lines(x)
    fw = min(fw, b * 0.92)
    p0 = (0.0, zk); p1 = (fw * 1.08, zk + 0.02 + 0.05 * (1 - fw / max(b, 1e-3))); p2 = (b, zs)
    pts = []
    for k in range(n + 1):
        t = k / n
        y = (1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t * t * p2[0]
        z = (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t * t * p2[1]
        pts.append((y, z))
    return pts

S.reset()
M = S.mat
M('navy', (0.04, 0.08, 0.20), rough=0.10, coat=1.0, gloss=0.92)
M('cream', (0.93, 0.89, 0.78), rough=0.25, coat=0.7)
M('antifoul', (0.10, 0.10, 0.12), rough=0.6)
M('mahogany', (0.45, 0.17, 0.06), rough=0.15, coat=1.0, gloss=0.9, grain=((0.32, 0.11, 0.03), (0.62, 0.27, 0.09), (0.25, 35, 35)))
M('inside', (0.90, 0.88, 0.82), rough=0.5, coat=0.2)
M('larch', (0.66, 0.46, 0.25), rough=0.55, grain=((0.54, 0.36, 0.18), (0.76, 0.58, 0.34), (0.3, 45, 45)))
M('chrome', (0.92, 0.93, 0.95), rough=0.06, metal=1.0, gloss=0.95)
M('black', (0.03, 0.03, 0.03), rough=0.4)
M('cushion', (0.93, 0.90, 0.82), rough=0.5, coat=0.15)
M('gauge', (0.92, 0.90, 0.84), rough=0.2, coat=0.9)
M('rope', (0.90, 0.85, 0.70), rough=0.9, gloss=0.05)
M('lamp_r', (0.95, 0.08, 0.06), rough=0.1, emit=1.2); M('lamp_g', (0.08, 0.85, 0.25), rough=0.1, emit=1.2); M('lamp_w', (1, 0.97, 0.9), rough=0.05, emit=1.2)
C = S.collection('topetta')

def quads(v, f, rows, flip=False, closed=False):
    base = len(v); n = len(rows[0])
    for r in rows: v.extend(r)
    for r in range(len(rows) - 1):
        for i in range(n if closed else n - 1):
            i2 = (i + 1) % n
            q = (base + r * n + i, base + r * n + i2, base + (r + 1) * n + i2, base + (r + 1) * n + i)
            f.append(q[::-1] if flip else q)

NX = 160
XS_ = [XT + (XS - XT) * (0.5 - 0.5 * math.cos(math.pi * j / NX)) for j in range(NX + 1)]
NSEC = 24
rows = []
for x in XS_:
    sec = section(x, NSEC)
    rows.append([(x, -y, z) for (y, z) in reversed(sec)] + [(x, y, z) for (y, z) in sec[1:]])
V, F, FM = [], [], []
quads(V, F, rows)
for r in range(len(rows) - 1):
    for i in range(len(rows[0]) - 1):
        z = (rows[r][i][2] + rows[r + 1][i + 1][2] + rows[r][i + 1][2] + rows[r + 1][i][2]) / 4
        FM.append('antifoul' if z < 0.0 else 'navy')
n = len(rows[0]); ci = len(V); V.append((XT, 0, sum(p[2] for p in rows[0]) / n))
for i in range(n - 1): F.append((ci, i + 1, i)); FM.append('antifoul' if rows[0][i][2] < 0 else 'navy')
F.append((ci, 0, n - 1)); FM.append('navy')
S.obj('hull', V, F, FM, C, sharp=40.0, subdiv=1)

# the cream boot stripe: a thin band standing proud of the paint just above the waterline
for side in (1, -1):
    bv, bf = [], []
    rr = []
    for x in XS_[1:-10]:
        sec = section(x, 80)
        band = [p for p in sec if 0.03 <= p[1] <= 0.085]
        if len(band) < 2: band = [min(sec, key=lambda p: abs(p[1] - 0.03)), min(sec, key=lambda p: abs(p[1] - 0.085))]
        lo, hi = band[0], band[-1]
        rr.append([(x, side * (lo[0] + 0.003), lo[1]), (x, side * (hi[0] + 0.003), hi[1])])
    quads(bv, bf, rr, flip=(side < 0)); S.obj('boot', bv, bf, 'cream', C)

# inner skin and the cockpit sole
T = 0.02; SOLE = 0.06
iv, if_, im = [], [], []
irows = []
for x in XS_[2:-14]:
    sec = section(x, NSEC)
    ins = []
    for k, (y, z) in enumerate(sec):
        a = sec[max(k - 1, 0)]; b = sec[min(k + 1, NSEC)]
        dy, dz = b[0] - a[0], b[1] - a[1]; l = math.hypot(dy, dz) or 1
        ny, nz = -dz / l, dy / l
        yy, zz = max(0.0, y + ny * T), z + nz * T
        if zz < SOLE: zz = SOLE
        ins.append((yy, zz))
    irows.append([(x, -y, z) for (y, z) in reversed(ins)] + [(x, y, z) for (y, z) in ins[1:]])
quads(iv, if_, irows, flip=True)
for r in range(len(irows) - 1):
    for i in range(len(irows[0]) - 1):
        z = max(irows[r][i][2], irows[r + 1][i + 1][2])
        im.append('larch' if z <= SOLE + 1e-4 else 'inside')
S.obj('liner', iv, if_, im, C, sharp=40.0)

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

def block(name, c, h, mt, bev=0.012):
    x, y, z = c; a, b, d = h
    v = [(x - a, y - b, z - d), (x + a, y - b, z - d), (x + a, y + b, z - d), (x - a, y + b, z - d),
         (x - a, y - b, z + d), (x + a, y - b, z + d), (x + a, y + b, z + d), (x - a, y + b, z + d)]
    return S.obj(name, v, [(0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)], mt, C, sharp=80, bevel=bev)

def sheer_pt(x, side=1, dy=0.0, dz=0.0):
    zs, zk, b, fw = lines(x); return (x, side * (b + dy), zs + dz)
def inner_w(x, z):
    sec = section(x, 60)
    best = 0.0
    for (y, zz) in sec:
        if zz <= z: best = max(best, y)
    return best - T - 0.01

# varnished mahogany capping: wide, rounded, following the sheer; a rubbing half-round under it
for side in (1, -1):
    rv, rf = [], []
    rr = []
    for x in XS_[1:-6]:
        p = sheer_pt(x, side)
        rr.append([(x, side * (abs(p[1]) + 0.025), p[2]), (x, side * (abs(p[1]) + 0.022), p[2] + 0.028), (x, side * (abs(p[1]) - 0.06), p[2] + 0.028), (x, side * (abs(p[1]) - 0.065), p[2])])
    quads(rv, rf, rr, flip=(side > 0))
    S.obj('capping', rv, rf, 'mahogany', C, sharp=60.0, subdiv=1)
    rod([sheer_pt(x, side, 0.022, -0.055) for x in XS_[2:-6:3]], 0.014, 'mahogany', 8, name='rubbing', flat=0.6)
# mahogany foredeck with a king plank, the coaming, the bow fitting and a stem band
FD = 1.75
fd = []
for x in XS_:
    if x < FD: continue
    zs, zk, b, fw = lines(x)
    fd.append([(x, b * (1 - 2 * j / 14), zs + 0.03 + 0.035 * (1 - (1 - 2 * j / 14) ** 2)) for j in range(15)])
fv, ff = [], []; quads(fv, ff, fd, flip=True); S.obj('foredeck', fv, ff, 'mahogany', C, smooth=True)
for j in range(1, 14):
    yy = -0.74 + j * 0.105
    pts = [(x, yy * (lines(x)[2] / 0.74), lines(x)[0] + 0.03 + 0.035 * (1 - (yy / 0.74) ** 2) + 0.002) for x in [FD + (XS - 0.1 - FD) * k / 20 for k in range(21)]]
    rod(pts, 0.0025, 'cream' if j != 7 else 'black', 4, name='seam')
zsF, zkF, bF, fwF = lines(FD)
coam = [(FD, bF * (1 - 2 * j / 16) * 0.96, zsF + 0.03 + 0.035 * (1 - (1 - 2 * j / 16) ** 2)) for j in range(17)]
rod([(p[0], p[1], p[2] + 0.04) for p in coam], 0.022, 'mahogany', 8, name='coaming', flat=1.6)
stem = [bez3((XS, 1.02, 0), (XS + 0.02, 0.85, 0), (XS - 0.05, 0.62, 0), (XS - 0.10, 0.50, 0), t=k / 12) for k in range(13)]
rod([(p[0] + 0.012, 0, p[1]) for p in stem], 0.012, 'chrome', 8, name='stem_band')
block('bow_fair', (XS - 0.12, 0, 1.05), (0.12, 0.035, 0.015), 'chrome', 0.01)
block('bow_light', (2.55, 0, lines(2.55)[0] + 0.10), (0.05, 0.04, 0.025), 'chrome', 0.015)
block('bow_r', (2.58, 0.03, lines(2.55)[0] + 0.10), (0.035, 0.012, 0.015), 'lamp_r', 0.004)
block('bow_g', (2.58, -0.03, lines(2.55)[0] + 0.10), (0.035, 0.012, 0.015), 'lamp_g', 0.004)
for side in (1, -1):
    block('cleat', (2.35, side * 0.30, lines(2.35)[0] + 0.09), (0.06, 0.012, 0.01), 'chrome', 0.006)
    block('cleat', (XT + 0.15, side * 0.42, lines(XT + 0.15)[0] + 0.035), (0.06, 0.012, 0.01), 'chrome', 0.006)

# the little console to starboard: a varnished box with a curved front, a chrome-ringed gauge, the wheel, a screen
CX = 0.45; CY = -0.20
zc = SOLE
cv, cf = [], []
prof = [(-0.22, 0.0), (-0.22, 0.70), (-0.10, 0.82), (0.16, 0.74), (0.22, 0.45), (0.24, 0.0)]
rr = []
for k in range(7):
    y = CY + 0.17 * (1 - 2 * k / 6)
    rr.append([(CX + px, y, zc + pz) for (px, pz) in prof])
quads(cv, cf, rr)
for end, fl in ((rr[0], False), (rr[-1], True)):
    c0 = len(cv); cv.append((CX, end[0][1], zc + 0.4))
    idx = [cv.index(p) for p in end]
    for a, b in zip(idx[:-1], idx[1:]): cf.append((c0, b, a) if not fl else (c0, a, b))
S.obj('console', cv, cf, 'mahogany', C, sharp=35.0)
rod([(CX - 0.03, CY + 0.08, zc + 0.80), (CX - 0.04, CY + 0.08, zc + 0.80)], 0.045, 'chrome', 16, name='gauge_ring')
rod([(CX - 0.035, CY + 0.08, zc + 0.80), (CX - 0.045, CY + 0.08, zc + 0.80)], 0.038, 'gauge', 16, name='gauge')
wc = (CX - 0.32, CY - 0.05, zc + 0.80)
rod([(wc[0] - 0.16 * math.sin(a) * 0.45, wc[1] + 0.16 * math.cos(a), wc[2] + 0.16 * math.sin(a) * 0.9) for a in [2 * math.pi * i / 36 for i in range(36)]], 0.014, 'mahogany', 10, True, 'wheel')
for a in (0.3, 0.3 + 2.09, 0.3 + 4.19):
    rod([wc, (wc[0] - 0.15 * math.sin(a) * 0.45, wc[1] + 0.15 * math.cos(a), wc[2] + 0.15 * math.sin(a) * 0.9)], 0.007, 'chrome', 8, name='spoke')
rod([wc, (CX - 0.21, CY - 0.05, zc + 0.74)], 0.02, 'chrome', 10, name='column')
rod([(CX - 0.10, CY + 0.14, zc + 0.80), (CX - 0.22, CY + 0.14, zc + 0.92)], 0.009, 'chrome', 8, name='throttle')
block('knob', (CX - 0.23, CY + 0.14, zc + 0.93), (0.02, 0.02, 0.02), 'black', 0.012)
# a low curved screen on the console
ws = []
for q in range(2):
    ws.append([(CX + 0.02 - 0.08 * (1 - (1 - 2 * k / 8) ** 2) * 0 - q * 0.08, CY + 0.20 * (1 - 2 * k / 8), zc + 0.83 + q * 0.18 - 0.02 * abs(1 - 2 * k / 8)) for k in range(9)])
gv, gf = [], []; quads(gv, gf, ws); M('screen_g', (0.55, 0.62, 0.65), rough=0.02, alpha=0.3, gloss=0.95, glass=True)
S.obj('screen', gv, gf, 'screen_g', C, solidify=0.006)
rod(ws[1], 0.008, 'chrome', 8, name='screen_top')
# seats: the helm seat behind the console, the stern bench with cushions, a thwart forward with a cushion
block('helm_seat', (CX - 0.75, CY, SOLE + 0.24), (0.18, 0.18, 0.24), 'mahogany', 0.015)
block('helm_cush', (CX - 0.75, CY, SOLE + 0.52), (0.19, 0.19, 0.045), 'cushion', 0.035)
xb = XT + 0.45
block('stern_bench', (xb, 0, SOLE + 0.21), (0.30, inner_w(xb, SOLE + 0.05) - 0.03, 0.21), 'mahogany', 0.015)
block('stern_cush', (xb, 0, SOLE + 0.47), (0.30, inner_w(xb, 0.45) - 0.05, 0.05), 'cushion', 0.04)
block('stern_back', (XT + 0.12, 0, SOLE + 0.66), (0.04, inner_w(XT + 0.12, 0.5) - 0.06, 0.14), 'cushion', 0.03)
xt = 1.20
block('thwart', (xt, 0, 0.42), (0.13, inner_w(xt, 0.42) - 0.005, 0.02), 'mahogany', 0.008)
block('thwart_cush', (xt, 0, 0.47), (0.13, inner_w(xt, 0.42) - 0.12, 0.03), 'cushion', 0.025)
# floor gratings (larch slats), a coiled line, the fenders hung inboard
for j in range(7):
    yy = -0.27 + j * 0.09
    block('slat', (-0.85, yy, SOLE + 0.012), (1.05, 0.035, 0.01), 'larch', 0.003)
for q in range(5):
    r = 0.10 - q * 0.013
    rod([(0.95 + r * math.cos(a), 0.14 + r * math.sin(a), SOLE + 0.03 + q * 0.006) for a in [2 * math.pi * k / 16 for k in range(16)]], 0.008, 'rope', 6, True, 'coil')
# transom: varnished transom cap, the outboard pad, a chrome stern light pole, the name on the transom
zsT = lines(XT)[0]
block('transom_cap', (XT + 0.02, 0, zsT + 0.02), (0.05, lines(XT)[2] - 0.02, 0.016), 'mahogany', 0.008)
block('ob_pad', (XT - 0.03, 0, zsT - 0.12), (0.025, 0.18, 0.12), 'mahogany', 0.006)
rod([(XT + 0.12, 0.40, zsT + 0.04), (XT + 0.12, 0.40, zsT + 0.85)], 0.009, 'chrome', 8, name='stern_pole')
block('stern_lamp', (XT + 0.12, 0.40, zsT + 0.88), (0.022, 0.022, 0.032), 'lamp_w', 0.014)
import bpy
from mathutils import Matrix
cu = bpy.data.curves.new('name', 'FONT'); cu.body = 'Serenissima'; cu.size = 0.12; cu.extrude = 0.002; cu.align_x = 'CENTER'; cu.align_y = 'CENTER'
cu.materials.append(S.MATS['cream']['mat'])
nm = bpy.data.objects.new('name', cu); C.objects.link(nm)
nm.matrix_world = Matrix.Translation((XT - 0.006, 0.0, zsT - 0.16)) @ Matrix(((0, 0, -1), (-1, 0, 0), (0, 1, 0))).to_4x4()

S.export(C, os.path.join(OUT, 'topetta'))
if '--norender' not in sys.argv:
    S.photos(OUT, 'topetta', L)
