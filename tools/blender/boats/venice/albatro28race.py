"""Albatro 28 Race - the Italian offshore-style racing runabout (about 8.5 m x 2.3 m, twin outboards on a bracket).
The top of the range. Modelled from scratch as a racer is shaped: one continuous skin per station that runs from the
keel up the stepped deep-V bottom, over the chine flat, up the low flared topsides, round a fat rounded gunwale and
over a domed deck to the centre line - so deck and hull are one smooth shell, like the real one-piece look; a step
across the bottom aft; the small cockpit cut into the dome amidships with a padded coaming, two racing bucket seats
with headrests, a low smoked screen, the wheel and throttles; the long engine deck with low stainless rails on posts;
the transom with the twin-engine jack plate (the engines are a separate system).
  python3 albatro28race.py OUTDIR"""
import math, os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import studio as S
from mathutils import Vector

OUT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith('-') else 'out')
os.makedirs(OUT, exist_ok=True)
L = 8.50
XT, XB = -3.90, 4.60           # transom, bow tip (it overhangs a long way past the forefoot)
XSTEP = -1.35                  # the bottom step

def ss(a, b, x):
    t = min(1.0, max(0.0, (x - a) / (b - a))); return t * t * (3 - 2 * t)
def lp(a, b, t): return a + (b - a) * t

# ---------------------------------------------------------------- lines
def half_beam(x):                     # deck edge half breadth: full aft, a long fine entry to a sharp point
    t = ss(-0.8, XB, x)
    return 1.12 * (1 - t ** 1.6) ** 0.75 + 0.008
def gunwale_z(x):                     # the deck edge: nearly level, lifting a little to the bow tip
    return 0.78 + 0.22 * ss(0.5, XB, x) ** 1.6
def keel(x):                          # deep keel, then the raked straight stem up to the tip
    t = max(0.0, (x - 0.6) / (XB - 0.6))
    return -0.42 + (gunwale_z(XB) - 0.03 + 0.42) * t ** 1.25
def chine_z(x):                       # high chine: the dark V bottom is most of the side, a green band on top
    return gunwale_z(x) - 0.30 + 0.20 * ss(1.5, XB, x)
def deadrise(x): return math.radians(24 + 30 * ss(0.0, XB, x) ** 1.6)
def crown(x):
    return 0.09 * (1 - ss(2.5, XB, x))

NB, NSIDE, NRND, NDECK = 14, 6, 6, 10
def section(x, lift=0.0):
    """keel -> deck centre (y >= 0); lift raises the bottom behind the step"""
    b = half_beam(x); k = keel(x) + lift; gz = gunwale_z(x); cr = crown(x)
    zc = max(k + 0.02, min(chine_z(x), gz - 0.06))
    yc = 0.93 * b
    pts = []
    for i in range(NB + 1):
        t = i / NB
        z = k + (zc - k) * t * (1 - 0.10 * (1 - t))           # a slightly convex deep V
        for st in (0.38, 0.72):
            z -= 0.016 * math.exp(-((t - st) / 0.03) ** 2) * (1 - ss(2.5, XB, x))
        pts.append((yc * t, z))
    pts.append((yc + 0.035, zc - 0.006)); pts.append((yc + 0.04, zc + 0.010))      # chine flat / spray lip
    for i in range(1, NSIDE + 1):                                 # short, slightly flared topsides (the green band)
        t = i / NSIDE
        pts.append((lp(yc + 0.04, b, t), lp(zc + 0.010, gz, t)))
    rr = min(0.025, 0.4 * b)
    for i in range(1, NRND + 1):                                  # a crisp, lightly radiused deck edge
        a = i / NRND * math.pi / 2
        pts.append((b - rr + rr * math.cos(a), gz + rr * math.sin(a)))
    yd, zd = pts[-1]
    for i in range(1, NDECK + 1):
        t = i / NDECK
        y = yd * (1 - t)
        pts.append((y, zd + cr * (1 - (max(0.0, y) / max(yd, 1e-3)) ** 2.0)))
    return pts

# stations, with the step: two stations at XSTEP (no lift ahead of it, lift aft of it)
NX = 170
xs = [XT + (XB - XT) * (0.5 - 0.5 * math.cos(math.pi * j / NX)) for j in range(NX + 1)]
xs = [x for x in xs if abs(x - XSTEP) > 0.02]
stations = []
for x in xs:
    if x < XSTEP: stations.append((x, 0.035))
    else: stations.append((x, 0.0))
stations.append((XSTEP - 0.001, 0.035)); stations.append((XSTEP + 0.001, 0.0))
stations.sort()

S.reset()
M = S.mat
M('green', (0.30, 0.80, 0.33), rough=0.12, coat=1.0, gloss=0.9)
M('green_dk', (0.12, 0.40, 0.15), rough=0.3, coat=0.6)
M('charcoal', (0.08, 0.085, 0.09), rough=0.35, coat=0.4)
M('steel', (0.88, 0.89, 0.91), rough=0.07, metal=1.0, gloss=0.95)
M('alu', (0.70, 0.72, 0.74), rough=0.25, metal=1.0, gloss=0.7)
M('black', (0.03, 0.03, 0.03), rough=0.45)
M('seat', (0.32, 0.82, 0.36), rough=0.45, coat=0.25)
M('seat_dk', (0.05, 0.06, 0.06), rough=0.5)
M('smoke', (0.08, 0.09, 0.10), rough=0.02, alpha=0.5, gloss=0.95, glass=True)
M('pad', (0.06, 0.06, 0.065), rough=0.6)
M('gauge', (0.92, 0.92, 0.88), rough=0.2, coat=0.9)
M('lamp_r', (0.95, 0.08, 0.06), rough=0.1, emit=1.2); M('lamp_g', (0.08, 0.85, 0.25), rough=0.1, emit=1.2); M('lamp_w', (1, 0.97, 0.9), rough=0.05, emit=1.2)
M('decal', (0.97, 0.97, 0.95), rough=0.3, coat=0.6)
C = S.collection('albatro28race')

def quads(v, f, rows, flip=False, closed=False):
    base = len(v); n = len(rows[0])
    for r in rows: v.extend(r)
    for r in range(len(rows) - 1):
        for i in range(n if closed else n - 1):
            i2 = (i + 1) % n
            q = (base + r * n + i, base + r * n + i2, base + (r + 1) * n + i2, base + (r + 1) * n + i)
            f.append(q[::-1] if flip else q)

# ---------------------------------------------------------------- the one-piece shell, with the cockpit cut into it
CK_X0, CK_X1, CK_HW = -0.75, 1.10, 0.70      # cockpit opening: an ellipse-ish slot amidships
def in_cockpit(x, y):
    u = (x - (CK_X0 + CK_X1) / 2) / ((CK_X1 - CK_X0) / 2)
    return (abs(u) ** 2.6 + abs(y / CK_HW) ** 2.6) < 1.0
rows = []
for (x, lift) in stations:
    sec = section(x, lift)
    rows.append([(x, y, z) for (y, z) in reversed(sec)] + [(x, -y, z) for (y, z) in sec[1:]])
nsec = len(section(0.0)); ncol = len(rows[0]); half = nsec - 1
iChine = NB + 2; iDeck0 = NB + 2 + NSIDE + NRND
V, F, FM = [], [], []
quads(V, F, rows, flip=True)
keepF, keepM = [], []
q = 0
for r in range(len(rows) - 1):
    for i in range(ncol - 1):
        k = (half - 1 - i) if i < half else (i - half)
        p = rows[r][i]; pp = rows[r + 1][i + 1]
        cx_, cy_ = (p[0] + pp[0]) / 2, (p[1] + pp[1]) / 2
        if k >= iDeck0 and in_cockpit(cx_, cy_): q += 1; continue
        keepF.append(F[q]); q += 1
        keepM.append('charcoal' if k < iChine else 'green')
# transom: a flat green face
tr = rows[0]; ci = len(V); V.append((XT, 0.0, sum(p[2] for p in tr) / len(tr)))
for i in range(ncol - 1): keepF.append((ci, i, i + 1)); keepM.append('charcoal' if tr[i][2] < 0.0 else 'green')
keepF.append((ci, ncol - 1, 0)); keepM.append('green')
S.obj('shell', V, keepF, keepM, C, sharp=28.0, subdiv=1)

def deck_z_at(x, y):
    sec = section(x, 0.0); yd, zd = sec[iDeck0]; cr = crown(x)
    return zd + cr * (1 - (min(abs(y), yd) / max(yd, 1e-3)) ** 2.2)

def rod(pts, r, mt, segs=10, closed=False, name='rod'):
    vs = [Vector(p) for p in pts]; nP = len(vs); prev = None; rings = []
    for i in range(nP):
        a = vs[(i - 1) % nP] if closed else vs[max(i - 1, 0)]; b = vs[(i + 1) % nP] if closed else vs[min(i + 1, nP - 1)]
        t = (b - a).normalized()
        if prev is None:
            ref = Vector((0, 0, 1)) if abs(t.z) < 0.9 else Vector((1, 0, 0)); prev = t.cross(ref).cross(t).normalized()
        nrm = (prev - t * prev.dot(t)).normalized(); prev = nrm; bi = t.cross(nrm)
        rings.append([tuple(vs[i] + r * (math.cos(2 * math.pi * k / segs) * nrm + math.sin(2 * math.pi * k / segs) * bi)) for k in range(segs)])
    if closed: rings.append(rings[0])
    v, f = [], []
    quads(v, f, rings, closed=True)
    if not closed:
        c0 = len(v); v.append(tuple(pts[0])); c1 = len(v); v.append(tuple(pts[-1])); last = (len(rings) - 1) * segs
        for k in range(segs): f.append((c0, (k + 1) % segs, k)); f.append((c1, last + k, last + (k + 1) % segs))
    return S.obj(name, v, f, mt, C, sharp=70.0)

def block(name, c, h, mt, bev=0.02):
    x, y, z = c; a, b, d = h
    v = [(x - a, y - b, z - d), (x + a, y - b, z - d), (x + a, y + b, z - d), (x - a, y + b, z - d),
         (x - a, y - b, z + d), (x + a, y - b, z + d), (x + a, y + b, z + d), (x - a, y + b, z + d)]
    return S.obj(name, v, [(0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)], mt, C, sharp=80, bevel=bev)

# cockpit: a tub dropped into the slot, with the padded coaming round its rim
FLOOR = 0.28
rim = []
for k in range(96):
    a = 2 * math.pi * k / 96
    ca, sa = math.cos(a), math.sin(a)
    u = math.copysign(abs(ca) ** (2 / 2.6), ca); w = math.copysign(abs(sa) ** (2 / 2.6), sa)
    x = (CK_X0 + CK_X1) / 2 + u * (CK_X1 - CK_X0) / 2 * 1.005; y = w * CK_HW * 1.005
    rim.append((x, y, deck_z_at(x, y)))
tv, tf = [], []
inner = [(p[0] - 0.0, p[1] * 0.97, FLOOR + 0.05) for p in rim]
quads(tv, tf, [rim + [rim[0]], inner + [inner[0]]])
c0 = len(tv); tv.append(((CK_X0 + CK_X1) / 2, 0, FLOOR))
for k in range(96): tf.append((c0, 96 + 1 + k, 96 + 1 + (k + 1) % 96) if False else (c0, (97 + (k + 1) % 96), 97 + k))
S.obj('tub', tv, tf, 'charcoal', C, sharp=50.0)
rod(rim, 0.035, 'pad', 10, True, 'coaming')

# two racing buckets with headrests, side by side
def bucket(cx, cy, name):
    v, f = [], []
    prof = []       # the bucket's U section swept from the seat front up the back
    path = []
    for k in range(13):
        a = k / 12 * math.pi * 0.55
        # seat pan from the front lip back, then up the back, leaning back
        if k <= 4:
            t = k / 4; path.append((cx + 0.22 - 0.42 * t, FLOOR + 0.30 + 0.03 * math.sin(math.pi * t)))
        else:
            t = (k - 4) / 8; path.append((cx - 0.20 - 0.22 * t, FLOOR + 0.33 + 0.72 * t))
    rows_ = []
    for (px, pz) in path:
        hw = 0.25 if pz < FLOOR + 0.9 else 0.20
        bol = 0.10 if pz < FLOOR + 0.85 else 0.04
        row = []
        for j in range(9):
            u = -1 + 2 * j / 8
            yy = cy + hw * u
            zz = pz + bol * abs(u) ** 3        # the side bolsters rise at the edges
            xx = px + 0.05 * abs(u) ** 3 * (1 if pz > FLOOR + 0.4 else 0)
            row.append((xx, yy, zz))
        rows_.append(row)
    quads(v, f, rows_)
    S.obj(name, v, f, 'seat', C, solidify=0.06, subdiv=1)
    # the headrest wing on top, a dark seat base
    block(name + '_head', (cx - 0.44, cy, FLOOR + 1.12), (0.05, 0.13, 0.08), 'seat', 0.04)
    block(name + '_base', (cx, cy, FLOOR + 0.13), (0.20, 0.18, 0.13), 'seat_dk', 0.02)
    block(name + '_logo', (cx - 0.39, cy, FLOOR + 0.95), (0.012, 0.06, 0.04), 'green_dk', 0.01)
bucket(-0.15, 0.32, 'bucket_port'); bucket(-0.15, -0.32, 'bucket_stbd')
# dash, screen, wheel and twin throttles
DX = CK_X1 - 0.18
dz = deck_z_at(DX, 0)
block('dash', (DX, 0, dz - 0.05), (0.10, CK_HW - 0.06, 0.07), 'black', 0.02)
for k, yy in enumerate((-0.48, -0.36, -0.12, 0.02)):
    rod([(DX - 0.11, yy, dz - 0.02), (DX - 0.12, yy, dz - 0.02)], 0.04, 'gauge', 14, name='gauge')
ws = []
for qq in range(2):
    ws.append([(CK_X1 + 0.10 - 0.18 * (abs(1 - 2 * k / 16) ** 2) - qq * 0.14, (CK_HW + 0.05) * (1 - 2 * k / 16), deck_z_at(CK_X1, (CK_HW + 0.05) * (1 - 2 * k / 16)) + 0.02 + qq * 0.22) for k in range(17)])
gv, gf = [], []; quads(gv, gf, ws); S.obj('screen', gv, gf, 'smoke', C, solidify=0.008)
wc = (DX - 0.30, -0.30, FLOOR + 0.78)
rod([(wc[0] - 0.17 * math.sin(a) * 0.45, wc[1] + 0.17 * math.cos(a), wc[2] + 0.17 * math.sin(a) * 0.9) for a in [2 * math.pi * i / 36 for i in range(36)]], 0.016, 'black', 10, True, 'wheel')
for a in (0.0, math.pi, -math.pi / 2):
    rod([wc, (wc[0] - 0.16 * math.sin(a) * 0.45, wc[1] + 0.16 * math.cos(a), wc[2] + 0.16 * math.sin(a) * 0.9)], 0.009, 'alu', 8, name='spoke')
rod([wc, (DX - 0.1, -0.30, FLOOR + 0.70)], 0.024, 'alu', 12, name='column')
for yy in (0.08, 0.15):
    rod([(DX - 0.12, yy, dz - 0.05), (DX - 0.30, yy, dz + 0.10)], 0.012, 'alu', 8, name='throttle')
    block('t_knob', (DX - 0.31, yy, dz + 0.11), (0.03, 0.025, 0.025), 'black', 0.012)

# grab handles beside the cockpit, the long low rails on the engine deck
for s in (1, -1):
    rod([(CK_X0 + 0.15, s * (CK_HW + 0.12), deck_z_at(CK_X0 + 0.15, CK_HW + 0.12)), (CK_X0 + 0.20, s * (CK_HW + 0.12), deck_z_at(CK_X0 + 0.2, CK_HW + 0.12) + 0.10),
         (CK_X0 + 0.55, s * (CK_HW + 0.12), deck_z_at(CK_X0 + 0.55, CK_HW + 0.12) + 0.10), (CK_X0 + 0.60, s * (CK_HW + 0.12), deck_z_at(CK_X0 + 0.6, CK_HW + 0.12))], 0.012, 'steel', 8, name='grab')
    rail = []
    posts = []
    for k in range(25):
        x = lp(XT + 0.25, CK_X0 - 0.10, k / 24)
        y = s * (half_beam(x) - 0.20)
        z = deck_z_at(x, y)
        rail.append((x, y, z + 0.13))
        if k % 6 == 0: posts.append(((x, y, z), (x, y, z + 0.13)))
    rod(rail, 0.012, 'steel', 8, name='rail')
    for a, b in posts:
        rod([a, b], 0.010, 'steel', 8, name='post')
        rod([a, (a[0], a[1], a[2] + 0.012)], 0.025, 'steel', 10, name='post_foot')
# the engine deck hatch lines and vents (moulded detail)
for s in (1, -1):
    for k in range(8):
        x = -3.2 + k * 0.10; y = s * 0.55
        rod([(x, y - 0.12, deck_z_at(x, 0.55) + 0.006), (x, y + 0.12, deck_z_at(x, 0.55) + 0.006)], 0.007, 'black', 6, name='vent')
hl = []
for k in range(41):
    a = 2 * math.pi * k / 40
    x = -2.55 + 1.05 * math.cos(a); y = 0.75 * math.sin(a) * (1 if True else 1)
    hl.append((x, y, deck_z_at(x, y) + 0.003))

# bow: a nav light pod, a flush cleat, the deck number panel
block('navpod', (3.2, 0, deck_z_at(3.2, 0) + 0.02), (0.08, 0.06, 0.025), 'black', 0.02)
block('nav_r', (3.25, 0.05, deck_z_at(3.2, 0) + 0.03), (0.035, 0.012, 0.015), 'lamp_r', 0.005)
block('nav_g', (3.25, -0.05, deck_z_at(3.2, 0) + 0.03), (0.035, 0.012, 0.015), 'lamp_g', 0.005)
block('bow_cleat', (3.75, 0, deck_z_at(3.75, 0) + 0.01), (0.07, 0.015, 0.01), 'steel', 0.008)
rod([(-3.6, -0.4, deck_z_at(-3.6, 0.4)), (-3.6, -0.4, deck_z_at(-3.6, 0.4) + 0.75)], 0.009, 'steel', 8, name='stern_pole')
block('stern_lamp', (-3.6, -0.4, deck_z_at(-3.6, 0.4) + 0.78), (0.025, 0.025, 0.035), 'lamp_w', 0.015)
# side lettering: the race number in white italic capitals on the green band, forward (like "GE 383")
import bpy
from mathutils import Matrix
for side in (1, -1):
    x = 2.05; z = (chine_z(x) + gunwale_z(x)) / 2 + 0.005
    y = half_beam(x) - 0.004
    ang = math.atan2(half_beam(x + 0.05) - half_beam(x - 0.05), 0.10)
    cu = bpy.data.curves.new('num', 'FONT'); cu.body = 'VE 383'; cu.size = 0.20; cu.extrude = 0.004; cu.shear = 0.25
    cu.align_x = 'CENTER'; cu.align_y = 'CENTER'; cu.materials.append(S.MATS['decal']['mat'])
    t_ = bpy.data.objects.new('num', cu); C.objects.link(t_)
    rot = Matrix(((-1, 0, 0), (0, 0, 1), (0, 1, 0))) if side > 0 else Matrix(((1, 0, 0), (0, 0, -1), (0, 1, 0)))
    t_.matrix_world = Matrix.Translation((x, side * y, z)) @ Matrix.Rotation(side * ang, 4, 'Z') @ rot.to_4x4()

# transom: the twin-engine jack plate (aluminium bracket, the engines are fitted later), trim tabs, drain
block('jack_plate', (XT - 0.16, 0, 0.32), (0.16, 0.62, 0.05), 'alu', 0.02)
for yy in (-0.40, 0.40):
    block('jack_mount', (XT - 0.30, yy, 0.48), (0.03, 0.20, 0.22), 'alu', 0.015)
    block('jack_side', (XT - 0.16, yy - 0.20, 0.40), (0.16, 0.01, 0.12), 'alu', 0.005)
    block('jack_side', (XT - 0.16, yy + 0.20, 0.40), (0.16, 0.01, 0.12), 'alu', 0.005)
for yy in (-0.75, 0.75):
    block('trim_tab', (XT - 0.12, yy, keel(XT) + math.tan(deadrise(XT)) * abs(yy) + 0.02), (0.12, 0.18, 0.006), 'steel', 0.004)

S.export(C, os.path.join(OUT, 'albatro28race'))
if '--norender' not in sys.argv:
    S.photos(OUT, 'albatro28race', L)
