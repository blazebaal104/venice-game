"""Il barchino - the Venetian fibreglass outboard skiff the lagoon kids fly around in (about 5.1 m x 1.75 m).
From the photos of "La laguna e i barchini fuoribordo": a long narrow hard-chine skiff, straight raked stem, a high
almost straight sheer, pastel sea-green topsides with a dark rubbing strake and a near-black bottom; open inside, a
small foredeck, a thwart and the stern bench, the driver sitting aft at the tiller of the outboard.
Built from scratch the way such a skiff is built: developable panels - every surface is ruled between two lines
(keel and chine make the bottom, chine and sheer make the sides), so it has the plywood-mould flatness of the real ones.
  python3 barchino.py OUTDIR"""
import math, os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import studio as S
from mathutils import Vector

OUT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith('-') else 'out')
os.makedirs(OUT, exist_ok=True)
L = 5.10
XT, XS = -2.45, 2.65               # transom, stem head

def ss(a, b, x):
    t = min(1.0, max(0.0, (x - a) / (b - a))); return t * t * (3 - 2 * t)
def lp(a, b, t): return a + (b - a) * t

# ---------------------------------------------------------------- the three lines, as (x, y, z) along u = 0 (transom) .. 1 (stem)
def sheer(u):
    x = lp(XT, XS, u)
    y = 0.875 * (1 - u ** 2.4) ** 0.62 * (0.92 + 0.08 * math.sin(math.pi * min(1, u * 1.6))) + 0.01
    z = 0.54 + 0.24 * u ** 2.2
    return (x + 0.10 * ss(0.85, 1.0, u), y, z)          # the stem rakes forward at the top
def chine(u):
    x = lp(XT, XS - 0.25, u)
    y = 0.74 * (1 - u ** 1.7) ** 0.75 + 0.005
    z = -0.02 + 0.42 * ss(0.45, 1.0, u) ** 1.6
    return (x, y, z)
def keel(u):
    x = lp(XT, XS - 0.30, u)
    z = -0.16 + 0.54 * ss(0.40, 1.0, u) ** 1.8
    return (x, 0.0, z)

S.reset()
M = S.mat
M('seagreen', (0.52, 0.80, 0.74), rough=0.18, coat=0.8)
M('bottom', (0.06, 0.07, 0.08), rough=0.55)
M('strake', (0.08, 0.10, 0.12), rough=0.5)
M('inside', (0.80, 0.86, 0.84), rough=0.55)
M('floor', (0.72, 0.76, 0.75), rough=0.85)
M('wood', (0.58, 0.36, 0.16), rough=0.4, coat=0.6, grain=((0.45, 0.26, 0.11), (0.70, 0.48, 0.25), (0.3, 40, 40)))
M('cushion', (0.10, 0.22, 0.45), rough=0.5, coat=0.15)
M('steel', (0.88, 0.89, 0.91), rough=0.08, metal=1.0, gloss=0.95)
M('tank', (0.80, 0.10, 0.08), rough=0.4, coat=0.3)
M('black', (0.03, 0.03, 0.03), rough=0.5)
M('rope', (0.92, 0.88, 0.75), rough=0.9, gloss=0.05)
M('reg', (0.05, 0.08, 0.12), rough=0.4)
M('lamp_r', (0.95, 0.08, 0.06), rough=0.1, emit=1.2); M('lamp_g', (0.08, 0.85, 0.25), rough=0.1, emit=1.2); M('lamp_w', (1, 0.97, 0.9), rough=0.05, emit=1.2)
C = S.collection('barchino')

def quads(v, f, rows, flip=False, closed=False):
    base = len(v); n = len(rows[0])
    for r in rows: v.extend(r)
    for r in range(len(rows) - 1):
        for i in range(n if closed else n - 1):
            i2 = (i + 1) % n
            q = (base + r * n + i, base + r * n + i2, base + (r + 1) * n + i2, base + (r + 1) * n + i)
            f.append(q[::-1] if flip else q)

NU = 200
U = [0.5 - 0.5 * math.cos(math.pi * j / NU) for j in range(NU + 1)]
NB, NSD = 14, 22

# ---------------------------------------------------------------- outer skin: ruled panels, a small chine flat between them
V, F, FM = [], [], []
rows = []
for u in U:
    k = Vector(keel(u)); c = Vector(chine(u)); s = Vector(sheer(u))
    cf = c + Vector((0, 0.025, -0.004))            # the chine flat (spray lip)
    row = []
    for i in range(NB + 1): row.append(tuple(k.lerp(c, i / NB)))
    row.append(tuple(cf))
    for i in range(1, NSD + 1): row.append(tuple(cf.lerp(s, i / NSD)))
    rows.append(row)
full = [[(p[0], -p[1], p[2]) for p in reversed(r)] + r[1:] for r in rows]
quads(V, F, full, flip=False)
n = len(full[0]); half = len(rows[0]) - 1
for r in range(len(full) - 1):
    for i in range(n - 1):
        k = (half - 1 - i) if i < half else (i - half)
        FM.append('bottom' if k < NB + 1 else 'seagreen')
# flat transom with a slight rake: fan from its centre
ci = len(V); V.append((XT - 0.02, 0, 0.25))
for i in range(n - 1): F.append((ci, i + 1, i)); FM.append('bottom' if full[0][i][2] < 0.0 else 'seagreen')
F.append((ci, 0, n - 1)); FM.append('seagreen')
S.obj('hull', V, F, FM, C, sharp=25.0)

# ---------------------------------------------------------------- inner liner: offset panels down to the floor
T = 0.035; FLOOR = 0.06
IV, IF, IM = [], [], []
irows = []
for u in U[2:-6]:
    k = Vector(keel(u)); c = Vector(chine(u)); s = Vector(sheer(u))
    fl = max(FLOOR, k.z + 0.10)
    # inner side from the sheer down to the floor, then the floor to the centre line
    sy = s.y - T; cy = c.y - T
    row = [(s.x, sy, s.z)]
    for i in range(1, 8):
        t = i / 7; z = lp(s.z, fl, t); y = lp(sy, cy + (sy - cy) * max(0.0, (fl - c.z) / max(s.z - c.z, 0.01)), t)
        row.append((lp(s.x, c.x, t * 0.3), y, z))
    yf = row[-1][1]
    for i in range(1, 6):
        row.append((row[-1][0], yf * (1 - i / 5), fl))
    irows.append(row)
ifull = [[(p[0], -p[1], p[2]) for p in r] + list(reversed(r))[1:] for r in irows]
quads(IV, IF, ifull, flip=True)
ni = len(ifull[0]); hi = len(irows[0]) - 1
for r in range(len(ifull) - 1):
    for i in range(ni - 1):
        k = i if i < hi else (2 * hi - 1 - i)          # faces counted from the sheer
        IM.append('floor' if k >= 7 else 'inside')
S.obj('liner', IV, IF, IM, C, sharp=30.0, subdiv=1)
# gunwale cap joining skin and liner
gv, gf = [], []
for side in (1, -1):
    rr = []
    for u in U[2:-6]:
        s = sheer(u)
        rr.append([(s[0], side * s[1], s[2]), (s[0], side * (s[1] - T), s[2])])
    quads(gv, gf, rr, flip=(side < 0))
S.obj('gunwale', gv, gf, 'seagreen', C, smooth=False)

def rod(pts, r, mt, segs=10, closed=False, name='rod', sq=False):
    vs = [Vector(p) for p in pts]; nP = len(vs); prev = None; rings = []
    for i in range(nP):
        a = vs[(i - 1) % nP] if closed else vs[max(i - 1, 0)]; b = vs[(i + 1) % nP] if closed else vs[min(i + 1, nP - 1)]
        t = (b - a).normalized()
        if prev is None:
            ref = Vector((0, 0, 1)) if abs(t.z) < 0.9 else Vector((1, 0, 0)); prev = t.cross(ref).cross(t).normalized()
        nrm = (prev - t * prev.dot(t)).normalized(); prev = nrm; bi = t.cross(nrm)
        rings.append([tuple(vs[i] + r * (math.cos(2 * math.pi * k / segs) * nrm + math.sin(2 * math.pi * k / segs) * bi * (0.55 if sq else 1))) for k in range(segs)])
    if closed: rings.append(rings[0])
    v, f = [], []
    quads(v, f, rings, closed=True)
    if not closed:
        c0 = len(v); v.append(tuple(pts[0])); c1 = len(v); v.append(tuple(pts[-1])); last = (len(rings) - 1) * segs
        for k in range(segs): f.append((c0, (k + 1) % segs, k)); f.append((c1, last + k, last + (k + 1) % segs))
    return S.obj(name, v, f, mt, C, sharp=70.0)

def block(name, c, h, mt, bev=0.015):
    x, y, z = c; a, b, d = h
    v = [(x - a, y - b, z - d), (x + a, y - b, z - d), (x + a, y + b, z - d), (x - a, y + b, z - d),
         (x - a, y - b, z + d), (x + a, y - b, z + d), (x + a, y + b, z + d), (x - a, y + b, z + d)]
    return S.obj(name, v, [(0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)], mt, C, sharp=80, bevel=bev)

# the dark rubbing strake: a flat D-profile along the sheer, round the stem
for side in (1, -1):
    pts = [(sheer(u)[0], side * (sheer(u)[1] + 0.012), sheer(u)[2] - 0.025) for u in U[::3] if u < 0.995]
    rod(pts, 0.022, 'strake', 8, name='rubstrake', sq=True)
# stem band and a bow eye
st = [tuple(Vector(keel(0.985)).lerp(Vector(sheer(1.0)), t)) for t in [k / 10 for k in range(11)]]
rod([(p[0] + 0.012, 0, p[2]) for p in st], 0.012, 'steel', 8, name='stem_band')
rod([(keel(0.9)[0] + 0.03, 0, keel(0.9)[2] + 0.12), (keel(0.9)[0] + 0.09, 0, keel(0.9)[2] + 0.12)], 0.016, 'steel', 8, name='bow_eye')

def inner_y(u, z):
    s = sheer(u); c = chine(u)
    f = max(0.0, min(1.0, (z - c[2]) / max(s[2] - c[2], 0.01)))
    return lp(c[1], s[1], f) - T - 0.005

# foredeck: a little moulded deck over the bow with a round hatch, a cleat and the bow light
fd = []
for u in U:
    if u < 0.80: continue
    s = sheer(u)
    fd.append([(s[0] - 0.005, s[1] * (1 - 2 * k / 10), s[2] + 0.03 * (1 - (1 - 2 * k / 10) ** 2) + 0.003) for k in range(11)])
fv, ff = [], []; quads(fv, ff, fd, flip=True); S.obj('foredeck', fv, ff, 'seagreen', C, smooth=True)
s80 = sheer(0.80)
fdb = [(s80[0], s80[1] * (1 - 2 * k / 10), s80[2] + 0.03 * (1 - (1 - 2 * k / 10) ** 2)) for k in range(11)]
bv, bf = [], []; quads(bv, bf, [fdb, [(p[0], p[1] * 0.85, FLOOR + 0.25) for p in fdb]]); S.obj('fore_bulk', bv, bf, 'inside', C, smooth=False)
hx = lp(s80[0], XS, 0.35)
rod([(hx + 0.13 * math.cos(a), 0.13 * math.sin(a), sheer(0.86)[2] + 0.03) for a in [2 * math.pi * k / 24 for k in range(24)]], 0.010, 'black', 8, True, 'hatch_ring')
block('bow_cleat', (lp(s80[0], XS, 0.75), 0, sheer(0.95)[2] + 0.02), (0.06, 0.014, 0.01), 'steel', 0.006)
block('bow_light', (lp(s80[0], XS, 0.6), 0, sheer(0.92)[2] + 0.035), (0.05, 0.05, 0.022), 'black', 0.012)
block('bow_r', (lp(s80[0], XS, 0.6) + 0.02, 0.035, sheer(0.92)[2] + 0.04), (0.03, 0.012, 0.012), 'lamp_r', 0.004)
block('bow_g', (lp(s80[0], XS, 0.6) + 0.02, -0.035, sheer(0.92)[2] + 0.04), (0.03, 0.012, 0.012), 'lamp_g', 0.004)

# the thwart amidships and the stern bench (moulded box with a varnished top), cushions
for (u, w, name) in ((0.52, 0.24, 'thwart'), (0.10, 0.42, 'stern_bench')):
    x = lp(XT, XS, u); z = 0.42
    hw = inner_y(u, z)
    block(name, (x, 0, z), (w / 2, hw, 0.022), 'wood', 0.008)
    if name == 'stern_bench':
        block('bench_box', (x, 0, (z + FLOOR) / 2), (w / 2 - 0.02, hw - 0.04, (z - FLOOR) / 2), 'inside', 0.01)
        block('bench_cush', (x + 0.02, 0, z + 0.06), (w / 2 - 0.03, hw - 0.08, 0.04), 'cushion', 0.03)
    else:
        block('thwart_leg', (x, 0, (z + FLOOR) / 2), (0.03, 0.18, (z - FLOOR) / 2), 'inside', 0.01)
        block('thwart_cush', (x, 0, z + 0.05), (w / 2 - 0.02, hw - 0.12, 0.03), 'cushion', 0.025)
# side seats along the hull between them (where the kids sit), the fuel can, a coiled line, oarlocks
for side in (1, -1):
    for (u0, u1) in ((0.18, 0.46), (0.58, 0.76)):
        x0 = lp(XT, XS, u0); x1 = lp(XT, XS, u1); um = (u0 + u1) / 2
        block('side_shelf', ((x0 + x1) / 2, side * (inner_y(um, 0.34) - 0.13), 0.34), ((x1 - x0) / 2 - 0.05, 0.09, 0.015), 'wood', 0.006)
    for u in (0.35, 0.66):
        s = sheer(u)
        rod([(s[0], side * (s[1] - 0.02), s[2]), (s[0], side * (s[1] - 0.02), s[2] + 0.08)], 0.012, 'steel', 8, name='oarlock')
        rod([(s[0] - 0.05, side * (s[1] - 0.02), s[2] + 0.09), (s[0], side * (s[1] - 0.02), s[2] + 0.12), (s[0] + 0.05, side * (s[1] - 0.02), s[2] + 0.09)], 0.008, 'steel', 6, name='oarlock_horn')
    # mooring cleats at the quarters, registration on the bow
    s = sheer(0.04); block('cleat', (s[0] + 0.08, side * (s[1] - 0.06), s[2] + 0.012), (0.06, 0.014, 0.01), 'steel', 0.006)
block('fuel_tank', (lp(XT, XS, 0.17), 0.40, FLOOR + 0.13), (0.18, 0.13, 0.13), 'tank', 0.03)
rod([(lp(XT, XS, 0.17) + 0.08, 0.40, FLOOR + 0.27), (lp(XT, XS, 0.17) + 0.14, 0.40, FLOOR + 0.27)], 0.025, 'black', 10, name='tank_cap')
for q in range(5):
    r = 0.12 - q * 0.015
    rod([(lp(XT, XS, 0.70) + r * math.cos(a), -0.25 + r * math.sin(a), FLOOR + 0.02 + q * 0.006) for a in [2 * math.pi * k / 18 for k in range(18)]], 0.009, 'rope', 6, True, 'coil')
# registration painted on both bows: real text
import bpy
from mathutils import Matrix
for side in (1, -1):
    u = 0.60; sp = sheer(u); z = sp[2] - 0.15
    y = inner_y(u, z) + T + 0.012
    cu = bpy.data.curves.new('reg', 'FONT'); cu.body = 'VE 32481'; cu.size = 0.10; cu.extrude = 0.002
    cu.align_x = 'CENTER'; cu.align_y = 'CENTER'; cu.materials.append(S.MATS['reg']['mat'])
    t_ = bpy.data.objects.new('reg', cu); C.objects.link(t_)
    rot = Matrix(((-1, 0, 0), (0, 0, 1), (0, 1, 0))) if side > 0 else Matrix(((1, 0, 0), (0, 0, -1), (0, 1, 0)))
    ang = math.atan2(sheer(u + 0.02)[1] - sheer(u - 0.02)[1], sheer(u + 0.02)[0] - sheer(u - 0.02)[0])
    t_.matrix_world = Matrix.Translation((sp[0], side * y, z)) @ Matrix.Rotation(side * ang if side < 0 else ang, 4, 'Z') @ rot.to_4x4()
# transom: the outboard pad with its clamp plate, the drain plug, a stern light pole aft to port
block('ob_pad', (XT - 0.035, 0, sheer(0)[2] - 0.12), (0.03, 0.20, 0.13), 'wood', 0.006)
block('ob_plate', (XT - 0.06, 0, sheer(0)[2] - 0.01), (0.01, 0.17, 0.035), 'steel', 0.004)
rod([(XT - 0.02, -0.4, 0.05), (XT - 0.05, -0.4, 0.05)], 0.02, 'black', 10, name='drain')
s = sheer(0.03)
rod([(s[0] + 0.05, 0.62, s[2]), (s[0] + 0.05, 0.62, s[2] + 0.85)], 0.01, 'steel', 8, name='stern_pole')
block('stern_lamp', (s[0] + 0.05, 0.62, s[2] + 0.88), (0.025, 0.025, 0.035), 'lamp_w', 0.015)

S.export(C, os.path.join(OUT, 'barchino'))
if '--norender' not in sys.argv:
    S.photos(OUT, 'barchino', L)
