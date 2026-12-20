"""La topetta - the small topa, here the cheap, tired family one: the hull of the lagoon kids' outboard skiff (long,
narrow, a hard chine, a sharp raked bow, low freeboard) but built in wood the topetta way (about 5.6 m x 1.55 m):
a flat bottom, two wide painted side planks a side over a chine log, a varnished-gone-grey gunwale, a painted
transom for the outboard. Old and economical: faded pale-blue paint worn through to the wood along the edges,
a patched plank, a white plastic garden chair at the tiller, a jerrycan, a bucket, rope fenders, a coil of line.
Modelled from scratch: the hull is plank on a hard chine - each side plank is a twisted ruled strip of its own with
its own thickness, the chine log and the bottom planks laid athwartships underneath.
  python3 topetta.py OUTDIR"""
import math, os, sys, random
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import studio as S
from mathutils import Vector

OUT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith('-') else 'out')
os.makedirs(OUT, exist_ok=True)
L = 5.6
XT, XS = -2.70, 2.90
rnd = random.Random(7)

def ss(a, b, x):
    t = min(1.0, max(0.0, (x - a) / (b - a))); return t * t * (3 - 2 * t)
def lp(a, b, t): return a + (b - a) * t

# the two lines that make the hull, each parametrised by u (0 transom .. 1 bow): the chine runs to the foot of the stem,
# the sheer to its head - every station is the straight line between them, so the bow is the raked stem itself
CH_END = (XS - 0.34, 0.36)          # foot of the stem (x, z)
SH_END = (XS + 0.10, 1.10)          # the bow sweeps up                 # head of the stem
def chine_u(u):
    x = lp(XT, CH_END[0], u)
    t = max(0.0, (u - 0.30) / 0.70)
    y = 0.62 * (1 - t ** 1.5) * (0.89 + 0.11 * ss(0.0, 0.3, u)) + 0.004       # a fine, straight-tapering entry
    z = lp(-0.08, CH_END[1], ss(0.55, 1.0, u) ** 1.5)
    return x, y, z
def sheer_u(u):
    x = lp(XT, SH_END[0], u)
    t = max(0.0, (u - 0.32) / 0.68)
    y = 0.775 * (1 - t ** 1.6) * (0.92 + 0.08 * ss(0.0, 0.3, u)) + 0.006
    z = 0.50 + 0.03 * (1 - ss(0.0, 0.3, u)) + (SH_END[1] - 0.50) * max(0.0, (u - 0.35) / 0.65) ** 2.2
    return x, y, z
def _u_of(x, fn):
    lo, hi = 0.0, 1.0
    for _ in range(30):
        m = (lo + hi) / 2
        if fn(m)[0] < x: lo = m
        else: hi = m
    return lo
def sheer(x): p = sheer_u(_u_of(x, sheer_u)); return p[1], p[2]
def chine(x): p = chine_u(_u_of(x, chine_u)); return p[1], p[2]
def stem_x(z):                       # the raked straight stem through both line ends
    return CH_END[0] + (z - CH_END[1]) * (SH_END[0] - CH_END[0]) / (SH_END[1] - CH_END[1])

S.reset()
M = S.mat
M('paint', (0.66, 0.80, 0.84), rough=0.55, coat=0.1)            # faded pale blue
M('paint2', (0.58, 0.72, 0.77), rough=0.6)                      # more faded patches
M('bottom', (0.30, 0.12, 0.08), rough=0.8)                      # old red-brown antifouling
M('wood', (0.55, 0.42, 0.28), rough=0.75, grain=((0.42, 0.31, 0.19), (0.64, 0.51, 0.35), (0.3, 40, 40)))
M('wood_grey', (0.55, 0.52, 0.47), rough=0.85, grain=((0.44, 0.42, 0.38), (0.64, 0.61, 0.56), (0.3, 40, 40)))
M('wood_dark', (0.30, 0.22, 0.14), rough=0.8)
M('inside', (0.74, 0.76, 0.72), rough=0.8)
M('rust', (0.40, 0.22, 0.12), rough=0.7, metal=0.3)
M('galv', (0.62, 0.63, 0.62), rough=0.5, metal=0.7)
M('chair', (0.95, 0.95, 0.93), rough=0.45)
M('jerry', (0.80, 0.10, 0.07), rough=0.45)
M('bucket', (0.15, 0.35, 0.70), rough=0.5)
M('rope', (0.78, 0.72, 0.56), rough=0.95, gloss=0.03)
M('fender', (0.12, 0.13, 0.14), rough=0.7)
M('lamp_w', (1, 0.97, 0.9), rough=0.05, emit=1.0)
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
UU = [0.5 - 0.5 * math.cos(math.pi * j / NX) for j in range(NX + 1)]
XX = [chine_u(u)[0] for u in UU]

# ---------------------------------------------------------------- side planks: two per side, lower and upper, with a lap
TH = 0.020
def wear(x):
    # smooth pseudo-noise along the boat: worn patches come in runs, not speckles
    return 0.5 + 0.25 * math.sin(x * 2.3 + 1.1) + 0.15 * math.sin(x * 5.7 + 0.3) + 0.10 * math.sin(x * 11.0 + 2.0)
def side3(u, f):
    c = chine_u(u); s_ = sheer_u(u)
    return tuple(lp(c[k], s_[k], f) for k in range(3))
def side_pt(x, f):
    u = _u_of(x, chine_u); p = side3(u, f); return p[1], p[2]
for side in (1, -1):
    for (f0, f1, lap) in ((0.0, 0.52, 0.0), (0.48, 1.0, 0.012)):
        v, f = [], []
        out, inn = [], []
        for u in UU:
            ro, ri = [], []
            for q in range(5):
                fr = lp(f0, f1, q / 4)
                x, y, z = side3(u, fr)
                ext = lap * (1 - q / 4) * min(1.0, y / 0.05)
                ro.append((x, side * (y + ext), z)); ri.append((x, side * max(0.0, y - TH), z))
            out.append(ro); inn.append(ri)
        quads(v, f, out, flip=(side > 0)); quads(v, f, inn, flip=(side < 0))
        quads(v, f, [[r[0] for r in out], [r[0] for r in inn]], flip=(side < 0))
        quads(v, f, [[r[-1] for r in out], [r[-1] for r in inn]], flip=(side > 0))
        mats = []
        for half_ in range(2):
            for r in range(len(UU) - 1):
                for q in range(4):
                    z = out[r][q][2]; xx = out[r][q][0]
                    if half_ == 0 and z < 0.02: mats.append('bottom')
                    elif half_ == 0 and f1 == 1.0 and q == 3 and wear(xx) > 0.55: mats.append('wood')
                    elif half_ == 0 and wear(xx * 1.7 + 3.1 * q) > 0.62: mats.append('paint2')
                    else: mats.append('paint' if half_ == 0 else 'inside')
        mats += ['wood_dark'] * (2 * (len(UU) - 1))
        S.obj('side_plank', v, f, mats, C, sharp=45.0)
# a patch nailed over a knock, port side aft
px = -1.3
y, z = side_pt(px, 0.40)
S.obj('patch', [(px - 0.18, y + 0.016, z - 0.07), (px + 0.18, y + 0.016, z - 0.07), (px + 0.18, y + 0.018, z + 0.07), (px - 0.18, y + 0.018, z + 0.07)],
      [(0, 1, 2, 3)], 'paint2', C, smooth=False, solidify=0.006)
# the floor inside: a painted sole of boards above the water, between the side planks
SOLE = 0.07
sv, sf = [], []
rr = []
for x in XX[:-12]:
    cy, cz = chine(x); sy, sz = sheer(x)
    f = max(0.0, (SOLE - cz) / max(sz - cz, 0.01))
    hw = lp(cy, sy, f) - TH - 0.005
    rr.append([(x, hw * (1 - 2 * k / 10), max(SOLE, cz + 0.06)) for k in range(11)])
quads(sv, sf, rr, flip=True)
S.obj('sole', sv, sf, 'inside', C, smooth=False)
# the bottom: one flat skin between the chines, the seams of the athwartship planks showing underneath
bv, bf = [], []
rows = []
for u in UU:
    x, cy, cz = chine_u(u)
    rows.append([(x, cy * (1 - 2 * k / 8), cz) for k in range(9)])
quads(bv, bf, rows, flip=False)
S.obj('bottom', bv, bf, 'bottom', C, smooth=False)
for k in range(30):
    x = lp(XT + 0.1, XS - 0.6, k / 29)
    cy, cz = chine(x)
    S.obj('seam', [(x - 0.004, -cy, cz - 0.002), (x + 0.004, -cy, cz - 0.002), (x + 0.004, cy, cz - 0.002), (x - 0.004, cy, cz - 0.002)], [(0, 3, 2, 1)], 'wood_dark', C, smooth=False)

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

def block(name, c, h, mt, bev=0.006, yaw=0.0, pitch=0.0):
    x, y, z = c; a, b, d = h; ca, sa = math.cos(yaw), math.sin(yaw); cp, sp = math.cos(pitch), math.sin(pitch)
    def P(dx, dy, dz):
        dx, dz = dx * cp - dz * sp, dx * sp + dz * cp
        return (x + dx * ca - dy * sa, y + dx * sa + dy * ca, z + dz)
    v = [P(-a, -b, -d), P(a, -b, -d), P(a, b, -d), P(-a, b, -d), P(-a, -b, d), P(a, -b, d), P(a, b, d), P(-a, b, d)]
    return S.obj(name, v, [(0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)], mt, C, sharp=80, bevel=bev)

# stem: a squared post along the raked stem line from the forefoot to above the sheer, a rusty band on it
zs = [CH_END[1] - 0.02 + (SH_END[1] + 0.005 - CH_END[1] + 0.02) * k / 10 for k in range(11)]
rod([(stem_x(z) + 0.004, 0, z) for z in zs], 0.022, 'wood_grey', 4, name='stem', flat=0.7)
rod([(stem_x(z) + 0.024, 0, z) for z in zs[:-1]], 0.007, 'rust', 6, name='stem_band')
# the forefoot: the chine line runs into the stem foot, a small skeg under the bottom aft of it
# gunwale: a wide grey-weathered rail; old fenders hung over on rope
for side in (1, -1):
    rr = []
    for x in XX[1:]:
        y, z = sheer(x)
        rr.append([(x, side * (y + 0.025), z - 0.02), (x, side * (y + 0.025), z + 0.025), (x, side * (y - 0.05), z + 0.025), (x, side * (y - 0.05), z - 0.02)])
    v, f = [], []; quads(v, f, rr, flip=(side < 0), closed=True)
    S.obj('gunwale', v, f, 'wood_grey', C, sharp=60.0)
    for x in (-1.6, 0.2, 1.5):
        y, z = sheer(x)
        rod([(x, side * (y + 0.03), z + 0.02), (x, side * (y + 0.06), z - 0.05), (x, side * (y + 0.07), z - 0.20)], 0.006, 'rope', 6, name='fender_line')
        rod([(x, side * (y + 0.09), z - 0.22), (x, side * (y + 0.09), z - 0.48)], 0.055, 'fender', 14, name='fender')
# frames inside, the floor grating, two thwarts on knees and the stern seat
for k in range(12):
    x = lp(XT + 0.35, XS - 0.9, k / 11)
    for side in (1, -1):
        pts = [(x, side * (side_pt(x, q / 6)[0] - TH - 0.015), side_pt(x, q / 6)[1] + 0.01) for q in range(7)]
        rod(pts, 0.018, 'inside', 4, name='frame', flat=0.6)
for j in range(6):
    yy = -0.40 + j * 0.16
    block('grating', (-0.35, yy, SOLE + 0.012), (1.55, 0.06, 0.012), 'wood_grey')
for (x, wdt) in ((0.95, 0.20), (-0.55, 0.22)):
    y, z = sheer(x)
    block('thwart', (x, 0, z - 0.16), (wdt / 2, y - 0.03, 0.02), 'wood_grey')
    for side in (1, -1): block('knee', (x, side * (y - 0.08), z - 0.22), (0.02, 0.05, 0.06), 'wood_grey')
y, z = sheer(XT + 0.35)
block('stern_seat', (XT + 0.33, 0, z - 0.14), (0.22, y - 0.03, 0.02), 'wood_grey')
# the transom: painted, a wooden motor pad, a galvanised eye, rusty cleats
tv, tf = [], []
x0 = XX[0]
ring = []
for side in (1, -1):
    pts = [side_pt(x0, q / 8) for q in range(9)]
    ring += [(x0 - 0.01, side * p[0], p[1]) for p in (pts if side > 0 else pts[::-1])]
c0 = len(tv); tv.append((x0 - 0.01, 0, 0.25)); tv += ring
for i in range(len(ring) - 1): tf.append((c0, 2 + i, 1 + i))
tf.append((c0, 1, len(ring)))
S.obj('transom', tv, tf, 'paint', C, smooth=False)
block('ob_pad', (XT - 0.05, 0, sheer(XT)[1] - 0.10), (0.03, 0.18, 0.11), 'wood_dark', 0.004)
block('transom_cap', (XT + 0.0, 0, sheer(XT)[1] + 0.01), (0.04, sheer(XT)[0], 0.02), 'wood_grey', 0.004)
rod([(XT - 0.02, 0.4, 0.15), (XT - 0.06, 0.4, 0.15)], 0.015, 'galv', 8, name='eye')
for side in (1, -1):
    for x in (2.2, -2.45):
        y, z = sheer(x)
        block('cleat', (x, side * (y - 0.06), z + 0.04), (0.06, 0.012, 0.012), 'rust', 0.004)

# the cheap stuff on board: the white plastic garden chair at the tiller, a red jerrycan, a blue bucket, a coil of line
cx, cy0, cz = XT + 0.85, 0.0, SOLE
block('chair_seat', (cx, cy0, cz + 0.42), (0.21, 0.22, 0.015), 'chair', 0.01, pitch=0.05)
for k in range(5):
    block('chair_slat', (cx - 0.24, cy0 - 0.16 + k * 0.08, cz + 0.70), (0.012, 0.025, 0.24), 'chair', 0.008, pitch=-0.25)
block('chair_top', (cx - 0.30, cy0, cz + 0.93), (0.015, 0.22, 0.03), 'chair', 0.01, pitch=-0.25)
for (dx, dy) in ((0.18, 0.19), (0.18, -0.19), (-0.18, 0.19), (-0.18, -0.19)):
    rod([(cx + dx * 1.15, cy0 + dy * 1.15, cz), (cx + dx, cy0 + dy, cz + 0.41)], 0.018, 'chair', 8, name='chair_leg')
for s_ in (1, -1):
    rod([(cx + 0.18, cy0 + s_ * 0.22, cz + 0.42), (cx + 0.15, cy0 + s_ * 0.23, cz + 0.62), (cx - 0.22, cy0 + s_ * 0.23, cz + 0.64)], 0.02, 'chair', 8, name='chair_arm')
block('jerrycan', (XT + 0.45, 0.42, SOLE + 0.20), (0.17, 0.08, 0.20), 'jerry', 0.02)
rod([(XT + 0.53, 0.42, SOLE + 0.40), (XT + 0.58, 0.42, SOLE + 0.44)], 0.02, 'jerry', 8, name='jerry_spout')
bv, bf = [], []
rr = [[(0.40 + r * math.cos(a), -0.30 + r * math.sin(a), SOLE + 0.02 + h) for a in [2 * math.pi * k / 20 for k in range(20)]] for (r, h) in ((0.11, 0.0), (0.14, 0.26))]
quads(bv, bf, rr, closed=True); c0 = len(bv); bv.append((0.40, -0.30, SOLE + 0.02))
for k in range(20): bf.append((c0, (k + 1) % 20, k))
S.obj('bucket', bv, bf, 'bucket', C, smooth=True)
rod([(0.40 + 0.14 * math.cos(a), -0.30 + 0.14 * math.sin(a) * 0.2, SOLE + 0.28 + 0.10 * math.sin(a)) for a in [math.pi * k / 12 for k in range(13)]], 0.004, 'galv', 6, name='bucket_handle')
for q in range(6):
    r = 0.12 - q * 0.015
    rod([(1.55 + r * math.cos(a), 0.05 + r * math.sin(a), max(SOLE, chine(1.55)[1] + 0.06) + 0.02 + q * 0.006) for a in [2 * math.pi * k / 18 for k in range(18)]], 0.009, 'rope', 6, True, 'coil')
# a galvanised stern light pole lashed to the transom
y, z = sheer(XT + 0.1)
rod([(XT + 0.1, -0.55, z - 0.2), (XT + 0.1, -0.55, z + 0.55), (XT + 0.08, -0.56, z + 0.75)], 0.011, 'galv', 8, name='pole')
block('lamp', (XT + 0.08, -0.56, z + 0.78), (0.025, 0.025, 0.03), 'lamp_w', 0.012)
rod([(XT + 0.1, -0.60, z - 0.05), (XT + 0.1, -0.50, z - 0.05)], 0.008, 'rope', 6, name='lashing')

S.export(C, os.path.join(OUT, 'topetta'))
if '--norender' not in sys.argv:
    S.photos(OUT, 'topetta', L)
