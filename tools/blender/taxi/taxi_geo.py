"""Venetian water taxi ("motoscafo"): pure-python geometry, shared by the Blender build (build_taxi.py) and
quick local previews. Everything is returned as Parts (verts, faces, per-face material names).
Coordinates: +X bow, +Y port, +Z up, waterline z = 0, transom at x = -5, stem head at x = +5. Metres.
LOD: 'hi' (realistic graphics) or 'lo' (simple graphics / distance)."""
import math

L = 10.0; XT = -5.0; HB = 1.30
XA, XF = -3.55, 0.62          # cabin aft / front faces
XW = 1.95                     # cockpit front (dash / windscreen)
FLOOR = 0.60                  # cockpit floor


class Part:
    def __init__(self, name, smooth=True, sharp=35.0, solidify=0.0, kind='solid'):
        self.name = name; self.v = []; self.f = []; self.m = []
        self.smooth = smooth; self.sharp = sharp; self.solidify = solidify; self.kind = kind; self.bevel = 0.0

    def add_v(self, p):
        self.v.append((float(p[0]), float(p[1]), float(p[2]))); return len(self.v) - 1

    def face(self, idx, mat):
        self.f.append(tuple(idx)); self.m.append(mat)

    def grid(self, rows, mat_of, flip=False, closed_u=False):
        """rows: list of rows, each a list of points (same length). Quads between consecutive rows.
        mat_of(r, i) -> material name for the quad between row r..r+1 and column i..i+1"""
        base = len(self.v)
        n = len(rows[0])
        for row in rows:
            assert len(row) == n
            for p in row: self.add_v(p)
        cols = n if closed_u else n - 1
        for r in range(len(rows) - 1):
            for i in range(cols):
                i2 = (i + 1) % n
                q = (base + r * n + i, base + r * n + i2, base + (r + 1) * n + i2, base + (r + 1) * n + i)
                if flip: q = q[::-1]
                self.face(q, mat_of(r, i))
        return base

    def poly(self, pts, mat, flip=False):
        idx = [self.add_v(p) for p in pts]
        self.face(idx[::-1] if flip else idx, mat)

    def mirror_y(self):
        """append a mirrored copy (y -> -y) with reversed winding"""
        n = len(self.v)
        for p in self.v[:n]: self.v.append((p[0], -p[1], p[2]))
        for k in range(len(self.f)):
            self.f.append(tuple(i + n for i in self.f[k][::-1])); self.m.append(self.m[k])
        return self

    def merge(self, other):
        n = len(self.v); self.v += other.v
        self.f += [tuple(i + n for i in f) for f in other.f]; self.m += other.m
        return self


def lerp(a, b, t): return a + (b - a) * t
def clamp(x, a, b): return max(a, min(b, x))
def smoothstep(a, b, x):
    t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3 - 2 * t)


# ---------------------------------------------------------------- hull lines
def zsheer(x):
    t = (x - XT) / L
    return 0.86 + 0.24 * clamp(t, 0, 1) ** 2.2

ZTOP = zsheer(5.0)            # 1.10 at the stem head
ZFORE = -0.46                 # forefoot depth, where the stem meets the keel

def x_stem(z):
    """the raked, rounded stem: x where the hull ends at height z"""
    t = clamp((z - ZFORE) / (ZTOP - ZFORE), 0.0, 1.0)
    return 2.55 + 2.45 * t ** 0.32

def plan(u):
    """half-breadth factor along a waterline, u = 0 transom .. 1 stem. Fine entry with a finite angle."""
    if u <= 0.40:
        return 0.93 + 0.07 * math.sin(0.5 * math.pi * u / 0.40)
    s = (u - 0.40) / 0.60
    return (1 - s ** 1.75) * (1 + 0.35 * s * (1 - s))

def flare(z):                  # topsides flare out a little towards the sheer
    return 0.93 + 0.07 * clamp((z - 0.05) / 0.85, 0, 1)

def ys(x):                     # half breadth at the sheer (deck edge)
    return HB * plan(clamp((x - XT) / L, 0, 1))

ZCHINE = 0.05
def zkeel(u): return -0.40 - 0.06 * u

STRIPES = [(0.30, 'wood'), (0.27, 'green'), (0.25, 'white'), (0.22, 'green')]   # band tops, going down

def band_mat(z_mid, livery):
    if z_mid > 0.30: return 'hull_wood' if livery == 'wood' else 'hull_white'
    if z_mid > 0.27: return 'green'
    if z_mid > 0.25: return 'hull_white' if livery == 'wood' else 'pinstripe'
    if z_mid > 0.22: return 'green'
    return 'bottom'

def hull_rows(lod):
    """rows of the port half: list of (kind, value) from the sheer down to the keel"""
    if lod == 'hi':
        tops = [0.80, 0.66, 0.53, 0.42, 0.34, 0.30, 0.27, 0.25, 0.22, 0.16, 0.10, ZCHINE]
        bots = [0.10, 0.22, 0.36, 0.50, 0.64, 0.77, 0.88, 0.96, 1.0]
        nu = 150
    else:
        tops = [0.55, 0.30, 0.27, 0.25, 0.22, ZCHINE]
        bots = [0.40, 0.75, 1.0]
        nu = 34
    return [('sheer', None)] + [('z', z) for z in tops] + [('t', t) for t in bots], nu

def hull_point(kind, val, u):
    if kind == 'sheer':
        x = lerp(XT, 5.0, u); z = zsheer(x); w = HB * plan(u)
        return (x, w, z)
    if kind == 'z':
        x = lerp(XT, x_stem(val), u); w = HB * plan(u) * flare(val)
        return (x, w, val)
    t = val
    zt = lerp(ZCHINE, ZFORE, t)
    x = lerp(XT, x_stem(zt), u)
    w = HB * plan(u) * flare(ZCHINE) * (1 - t) ** 0.92
    z = lerp(ZCHINE, zkeel(u), t)
    # round the turn of the bilge a little: bottom slightly convex
    z -= 0.035 * math.sin(math.pi * t) * (1 - u) ** 0.5
    return (x, w, z)

def u_dist(nu):
    return [0.55 * (i / nu) + 0.45 * (0.5 - 0.5 * math.cos(math.pi * i / nu)) for i in range(nu + 1)]

def build_hull(lod, livery):
    rows, nu = hull_rows(lod)
    us = u_dist(nu)
    pts = [[hull_point(k, v, u) for u in us] for (k, v) in rows]
    def zm(r, i):
        return (pts[r][i][2] + pts[r][i + 1][2] + pts[r + 1][i][2] + pts[r + 1][i + 1][2]) / 4
    h = Part('hull', sharp=40.0)
    h.grid(pts, lambda r, i: band_mat(zm(r, i), livery))
    h.mirror_y()
    # transom: strips between the rows, so the stripes wrap round it
    t = Part('transom', smooth=False)
    for r in range(len(pts) - 1):
        a, b = pts[r][0], pts[r + 1][0]
        z_mid = (a[2] + b[2]) / 2
        mat = 'transom_wood' if z_mid > 0.30 else band_mat(z_mid, livery)
        t.poly([(a[0], -a[1], a[2]), (a[0], a[1], a[2]), (b[0], b[1], b[2]), (b[0], -b[1], b[2])], mat)
    return [h, t], pts


# ---------------------------------------------------------------- generic shapes
def tube(name, pts, r, mat, segs=10, caps=True, closed=False, part=None):
    p = part or Part(name, sharp=80.0)
    n = len(pts)
    def sub(a, b): return (a[0] - b[0], a[1] - b[1], a[2] - b[2])
    def norm(a):
        l = math.sqrt(a[0] ** 2 + a[1] ** 2 + a[2] ** 2) or 1.0; return (a[0] / l, a[1] / l, a[2] / l)
    def cross(a, b): return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
    def dot(a, b): return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    tans = []
    for i in range(n):
        if closed: a, b = pts[(i - 1) % n], pts[(i + 1) % n]
        else: a, b = pts[max(i - 1, 0)], pts[min(i + 1, n - 1)]
        tans.append(norm(sub(b, a)))
    ref = (0, 0, 1) if abs(tans[0][2]) < 0.9 else (1, 0, 0)
    nrm = norm(cross(cross(tans[0], ref), tans[0]))
    rows = []
    for i in range(n):
        t = tans[i]
        nrm = norm(sub(nrm, tuple(t[k] * dot(nrm, t) for k in range(3))))
        bi = cross(t, nrm)
        rows.append([tuple(pts[i][k] + r * (math.cos(2 * math.pi * j / segs) * nrm[k] + math.sin(2 * math.pi * j / segs) * bi[k]) for k in range(3))
                     for j in range(segs)])
    if closed: rows.append(rows[0])
    base = p.grid(rows, lambda a, b: mat, closed_u=True)
    if caps and not closed:
        p.face([base + j for j in range(segs)][::-1], mat)
        p.face([base + (n - 1) * segs + j for j in range(segs)], mat)
    return p

def box(name, c, h, mat, bevel=0.0, part=None, sharp=30.0):
    """axis box centre c, half sizes h. Bevel is done in Blender (Part.bevel)."""
    p = part or Part(name, smooth=False, sharp=sharp)
    x, y, z = c; a, b, d = h
    V = [(x - a, y - b, z - d), (x + a, y - b, z - d), (x + a, y + b, z - d), (x - a, y + b, z - d),
         (x - a, y - b, z + d), (x + a, y - b, z + d), (x + a, y + b, z + d), (x - a, y + b, z + d)]
    o = len(p.v)
    for q in V: p.add_v(q)
    for f in ((0, 3, 2, 1), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)):
        p.face([o + i for i in f], mat)
    if bevel: p.bevel = bevel
    return p

def cyl(name, p0, p1, r0, mat, segs=16, r1=None, part=None, caps=True):
    return tube(name, [p0, p1], r0 if r1 is None else r0, mat, segs, caps, part=part) if r1 is None else \
        _cone(name, p0, p1, r0, r1, mat, segs, part, caps)

def _cone(name, p0, p1, r0, r1, mat, segs, part, caps):
    p = part or Part(name, sharp=60.0)
    d = [p1[k] - p0[k] for k in range(3)]; l = math.sqrt(sum(c * c for c in d)); t = [c / l for c in d]
    ref = (0, 0, 1) if abs(t[2]) < 0.9 else (1, 0, 0)
    n = [ref[1] * t[2] - ref[2] * t[1], ref[2] * t[0] - ref[0] * t[2], ref[0] * t[1] - ref[1] * t[0]]
    nl = math.sqrt(sum(c * c for c in n)); n = [c / nl for c in n]
    b = [t[1] * n[2] - t[2] * n[1], t[2] * n[0] - t[0] * n[2], t[0] * n[1] - t[1] * n[0]]
    rows = []
    for c, r in ((p0, r0), (p1, r1)):
        rows.append([tuple(c[k] + r * (math.cos(2 * math.pi * j / segs) * n[k] + math.sin(2 * math.pi * j / segs) * b[k]) for k in range(3)) for j in range(segs)])
    base = p.grid(rows, lambda a, b_: mat, closed_u=True)
    if caps:
        p.face([base + j for j in range(segs)][::-1], mat)
        p.face([base + segs + j for j in range(segs)], mat)
    return p

def revolve(name, profile, axis_p, mat, segs=24, axis='x', part=None):
    """profile: list of (s, r) along the axis; closed ends where r == 0"""
    p = part or Part(name, sharp=50.0)
    rows = []
    for s, r in profile:
        row = []
        for j in range(segs):
            a = 2 * math.pi * j / segs
            if axis == 'x': row.append((axis_p[0] + s, axis_p[1] + r * math.cos(a), axis_p[2] + r * math.sin(a)))
            else: row.append((axis_p[0] + r * math.cos(a), axis_p[1] + r * math.sin(a), axis_p[2] + s))
        rows.append(row)
    p.grid(rows, lambda a, b: mat, closed_u=True, flip=profile[-1][0] < profile[0][0])
    return p


def rounded_rect(cx, cz, hw, hh, rc, seg=6):
    """outline (in a 2D plane: u along length, v up) of a rounded rectangle, counter-clockwise"""
    pts = []
    for (ux, vz, a0) in ((cx + hw - rc, cz + hh - rc, 0), (cx - hw + rc, cz + hh - rc, 90), (cx - hw + rc, cz - hh + rc, 180), (cx + hw - rc, cz - hh + rc, 270)):
        for k in range(seg + 1):
            a = math.radians(a0 + 90 * k / seg)
            pts.append((ux + rc * math.cos(a), vz + rc * math.sin(a)))
    return pts


# ---------------------------------------------------------------- cabin
CAB_R = 0.17                  # roof edge radius
TUMBLE = 0.06

def cab_H(x):
    """roof height at the edge of the crown; the aft end rounds down"""
    h = 1.66 - 0.05 * clamp((XF - x) / (XF - XA), 0, 1)
    d = clamp((XA + 0.55 - x) / 0.55, 0, 1)
    return h - 0.10 * (1 - math.sqrt(max(0.0, 1 - d * d)))

def cab_w(x):
    """cabin half width with rounded corners in plan"""
    w = ys(x) - 0.20
    for xe, rx, ry, sgn in ((XA, 0.40, 0.36, 1), (XF, 0.14, 0.12, -1)):
        d = (xe + sgn * rx - x) * sgn / rx       # 1 at the face, 0 where the corner starts
        if d > 0:
            d = min(d, 1.0)
            w -= ry * (1 - math.sqrt(max(0.0, 1 - d * d)))
    return w

def cab_z0(x): return zsheer(x) - 0.03

def cab_side_y(x, z):
    w = cab_w(x); z0 = cab_z0(x); zt = cab_H(x) - CAB_R
    f = clamp((z - z0) / (zt - z0), 0, 1)
    return w - TUMBLE * f ** 1.5

def cab_roof_z(x, y):
    yc = cab_w(x) - TUMBLE - CAB_R
    if abs(y) <= yc: return cab_H(x) + 0.055 * (1 - (y / yc) ** 2)
    a = math.acos(clamp((abs(y) - yc) / CAB_R, -1, 1))
    return cab_H(x) - CAB_R + CAB_R * math.sin(a)

def cab_section(x, lod):
    w = cab_w(x); z0 = cab_z0(x); H = cab_H(x); zt = H - CAB_R
    ns, na, nc = (6, 8, 8) if lod == 'hi' else (2, 3, 3)
    half = []
    for k in range(ns + 1):
        f = k / ns; half.append((w - TUMBLE * f ** 1.5, z0 + (zt - z0) * f))
    cy = w - TUMBLE - CAB_R
    for k in range(1, na + 1):
        a = 0.5 * math.pi * k / na; half.append((cy + CAB_R * math.cos(a), zt + CAB_R * math.sin(a)))
    for k in range(1, nc + 1):
        y = cy * (1 - k / nc); half.append((y, H + 0.055 * (1 - (y / cy) ** 2)))
    ring = half + [(-y, z) for (y, z) in reversed(half[:-1])]
    return [(x, y, z) for (y, z) in ring]

def build_cabin(lod):
    n = 64 if lod == 'hi' else 14
    xs = [XA + (XF - XA) * (0.5 - 0.5 * math.cos(math.pi * i / n)) * 0.5 + (XF - XA) * 0.5 * i / n for i in range(n + 1)]
    secs = [cab_section(x, lod) for x in xs]
    c = Part('cabin', sharp=50.0)
    m = len(secs[0])
    def mat(r, i): return 'cabin_wood'
    # rows = sections along x; the ring is closed through the bottom edge
    base = c.grid(secs, mat, closed_u=True)
    # caps: aft (faces -x) and front (faces +x)
    c.face([base + j for j in range(m)][::-1], 'cabin_wood')
    c.face([base + n * m + j for j in range(m)], 'cabin_wood')
    return c

def cabin_windows():
    """window outlines on the cabin: [(side, x0, x1, z0, z1, rc)] side windows, plus front/aft windows"""
    side = [(-3.10, -2.05), (-1.95, -0.85), (-0.75, 0.04)]
    return side, 1.11, 1.41, 0.07

def side_glass(lod, inset=0.018):
    """glass panes following the tumblehome of the cabin side, both sides"""
    side, z0, z1, rc = cabin_windows()
    g = Part('cabin_glass', sharp=60.0)
    nx = 18 if lod == 'hi' else 4
    for (x0, x1) in side:
        hh = (z1 - z0) / 2; zc = (z0 + z1) / 2
        rows = []
        xs = [x0 + (x1 - x0) * (0.5 - 0.5 * math.cos(math.pi * i / nx)) for i in range(nx + 1)]
        for zf in (-1.0, -0.5, 0.0, 0.5, 1.0):
            row = []
            for x in xs:
                d = max(0.0, max(x0 + rc - x, x - (x1 - rc)) / rc)
                hz = hh - rc * (1 - math.sqrt(max(0.0, 1 - min(d, 1) ** 2)))
                z = zc + zf * hz
                row.append((x, cab_side_y(x, z) - inset, z))
            rows.append(row)
        g.grid(rows, lambda r, i: 'tint_glass', flip=True)
    return g.mirror_y()

def window_cutters():
    """closed prisms (outline extruded across the cabin side) used for the boolean window pockets"""
    side, z0, z1, rc = cabin_windows()
    cut = Part('cutter', smooth=False)
    for (x0, x1) in side:
        out = rounded_rect((x0 + x1) / 2, (z0 + z1) / 2, (x1 - x0) / 2, (z1 - z0) / 2, rc)
        yin = min(cab_side_y(x, z1) for x in (x0, (x0 + x1) / 2, x1)) - 0.045
        for sg in (1, -1):
            a = [(u, sg * yin, v) for (u, v) in out]; b = [(u, sg * 1.8, v) for (u, v) in out]
            _prism(cut, a, b, sg < 0)
    # front windows either side of the door, aft windows either side of the doors
    for xe, sgx in ((XF, 1),):
        for yc in (-0.62, 0.62):
            out = rounded_rect(yc, 1.30, 0.22, 0.13, 0.05)
            a = [(xe - sgx * 0.04, u, v) for (u, v) in out]; b = [(xe + sgx * 0.5, u, v) for (u, v) in out]
            _prism(cut, a, b, sgx > 0)
    return cut

def _prism(p, a, b, flip):
    ia = [p.add_v(q) for q in a]; ib = [p.add_v(q) for q in b]; n = len(a)
    p.face(ia if flip else ia[::-1], 'cabin_wood'); p.face(ib[::-1] if flip else ib, 'cabin_wood')
    for k in range(n):
        q = (ia[k], ia[(k + 1) % n], ib[(k + 1) % n], ib[k])
        p.face(q[::-1] if flip else q, 'cabin_wood')

def end_glass():
    g = Part('end_glass', smooth=False)
    for xe, sgx in ((XF, 1),):
        for yc in (-0.62, 0.62):
            out = rounded_rect(yc, 1.30, 0.22, 0.13, 0.05)
            pts = [(xe - sgx * 0.02, u, v) for (u, v) in out]
            g.poly(pts, 'tint_glass', flip=(sgx < 0))
    return g


# ---------------------------------------------------------------- decks
def deck_z(x, y):
    w = max(ys(x), 1e-3)
    return zsheer(x) + 0.045 * (1 - min(1.0, abs(y) / w) ** 2)

def build_deck(lod):
    d = Part('deck', sharp=50.0)
    nx = 90 if lod == 'hi' else 22
    xs = [XT + L * (0.6 * i / nx + 0.4 * (0.5 - 0.5 * math.cos(math.pi * i / nx))) for i in range(nx + 1)]
    for xk in (XA, XF, XW):                      # exact stations at the cabin / cockpit edges
        if all(abs(x - xk) > 1e-4 for x in xs): xs.append(xk)
    xs = sorted(x for x in xs if x <= 4.995) + [5.0]
    ninner = 10 if lod == 'hi' else 4
    def cols(x):
        w = ys(x); side = min(0.16, w * 0.5); ins = w - side
        c = [-w, -ins] + [ins * (-1 + 2 * k / ninner) for k in range(1, ninner)] + [ins, w]
        return c
    rows = [[(x, y, deck_z(x, y)) for y in cols(x)] for x in xs]
    nc = len(rows[0])
    def mat(r, i):
        xm = (xs[r] + xs[r + 1]) / 2
        if XF < xm < XW and 1 <= i <= nc - 3: return None      # the open cockpit
        return 'deck'
    base = len(d.v)
    for row in rows:
        for p in row: d.add_v(p)
    for r in range(len(rows) - 1):
        for i in range(nc - 1):
            mm = mat(r, i)
            if mm is None: continue
            d.face((base + r * nc + i, base + (r + 1) * nc + i, base + (r + 1) * nc + i + 1, base + r * nc + i + 1), mm)
    return d

def build_deck_trim(lod):
    """caulking seams that follow the sheer (Riva-style), the king plank and the covering boards"""
    t = Part('deck_trim', sharp=60.0)
    if lod != 'hi': return t
    def ribbon(fy, x0, x1, half, mat, lift=0.0015, n=40):
        rows = [[], []]
        for k in range(n + 1):
            x = x0 + (x1 - x0) * k / n; w = ys(x)
            y = fy * w
            for j, dy in enumerate((-half, half)):
                rows[j].append((x, y + dy, deck_z(x, y + dy) + lift))
        t.grid(rows, lambda r, i: mat)
    for (x0, x1) in ((XW, 4.86), (XT + 0.03, XA)):
        for k in range(1, 8):
            for sg in (1, -1):
                ribbon(sg * k / 8.0, x0, x1, 0.006, 'caulk')
        ribbon(0.0, x0, x1, 0.045, 'deck_dark')                  # king plank
    # covering boards: darker margin along the deck edge, all round
    for sg in (1, -1):
        rows = [[], []]
        for k in range(121):
            x = XT + 0.01 + (4.97 - XT) * k / 120; w = ys(x)
            rows[0].append((x, sg * w * 0.999, deck_z(x, w) + 0.002))
            rows[1].append((x, sg * (w - 0.09), deck_z(x, w - 0.09) + 0.002))
        t.grid(rows, lambda r, i: 'deck_dark', flip=(sg > 0))
    return t

def build_cockpit(lod):
    c = Part('cockpit', smooth=False)
    xs = [XF + (XW - XF) * k / 6 for k in range(7)]
    inner = lambda x: ys(x) - min(0.16, ys(x) * 0.5)
    # floor
    rows = [[(x, -inner(x), FLOOR) for x in xs], [(x, inner(x), FLOOR) for x in xs]]
    c.grid(rows, lambda r, i: 'floor')
    # inner sides (coamings)
    for sg in (1, -1):
        rows = [[(x, sg * inner(x), deck_z(x, inner(x))) for x in xs], [(x, sg * inner(x), FLOOR) for x in xs]]
        c.grid(rows, lambda r, i: 'cabin_wood', flip=(sg > 0))
    # bulkhead under the cabin front, and the front wall under the dash
    for x, fl in ((XF, False), (XW, True)):
        w = inner(x)
        c.poly([(x, -w, FLOOR), (x, w, FLOOR), (x, w, deck_z(x, w) + 0.01), (x, -w, deck_z(x, w) + 0.01)], 'cabin_wood', flip=fl)
    return c


# ---------------------------------------------------------------- windscreen + helm
def ws_base(y, wb):
    s = abs(y) / wb
    return XW + 0.17 - 0.55 * s ** 3.2

def build_windscreen(lod):
    wb = ys(XW) - 0.12
    n = 28 if lod == 'hi' else 8
    H = 0.40
    def pt(y, top):
        s = abs(y) / wb
        x = ws_base(y, wb)
        z = deck_z(x, y) + 0.01
        if not top: return (x, y, z)
        rake = 0.24 * (1 - s ** 3)               # raked at the front, upright at the wrapped ends
        return (x - rake, y * (1 - 0.03 * s), z + H - 0.06 * s * s)
    ysamp = [wb * (-1 + 2 * k / n) for k in range(n + 1)]
    g = Part('windscreen', sharp=80.0, kind='glass')
    g.grid([[pt(y, False) for y in ysamp], [pt(y, True) for y in ysamp]], lambda r, i: 'clear_glass')
    f = Part('windscreen_frame', sharp=70.0)
    seg = 8 if lod == 'hi' else 5
    tube('', [pt(y, True) for y in ysamp], 0.014, 'chrome', seg, part=f)
    tube('', [pt(y, False) for y in ysamp], 0.012, 'chrome', seg, part=f)
    for y in (-wb, wb, 0.0) if lod == 'hi' else (-wb, wb):
        tube('', [pt(y, False), pt(y, True)], 0.013, 'chrome', seg, part=f)
    return g, f, pt, wb

def build_helm(lod):
    h = Part('helm', sharp=35.0)
    w = ys(XW) - 0.17
    # dashboard: varnished console across the cockpit front, top just above the deck
    box('', ((XW - 0.16 + XW) / 2 - 0.08, 0, (FLOOR + 1.03) / 2), (0.16, w, (1.03 - FLOOR) / 2), 'cabin_wood', part=h)
    h.bevel = 0.025
    det = Part('helm_details', sharp=40.0)
    yh = -0.48
    if lod == 'hi':
        # dash panel (dark) with gauges in chrome bezels
        det.poly([(XW - 0.315, yh - 0.36, 0.85), (XW - 0.315, yh + 0.36, 0.85), (XW - 0.315, yh + 0.36, 1.0), (XW - 0.315, yh - 0.36, 1.0)], 'dash', flip=True)
        for k in range(4):
            yy = yh - 0.27 + 0.18 * k
            _cone('', (XW - 0.318, yy, 0.925), (XW - 0.34, yy, 0.925), 0.055, 0.05, 'chrome', 20, det, True)
            _cone('', (XW - 0.341, yy, 0.925), (XW - 0.343, yy, 0.925), 0.044, 0.044, 'gauge', 20, det, True)
        # wheel: chrome hub on a column, wooden rim
        cx, cy, cz = XW - 0.55, yh, 1.00
        tube('', [(XW - 0.32, yh, 0.92), (cx, cy, cz)], 0.025, 'chrome', 10, part=det)
        ring = []
        for k in range(32):
            a = 2 * math.pi * k / 32
            ring.append((cx + 0.04 * math.sin(a) * 0.5, cy + 0.20 * math.cos(a), cz + 0.20 * math.sin(a) * 0.94))
        tube('', ring, 0.016, 'wheel_wood', 8, closed=True, part=det)
        for k in range(3):
            a = 2 * math.pi * k / 3 + math.pi / 2
            tube('', [(cx, cy, cz), (cx + 0.01, cy + 0.19 * math.cos(a), cz + 0.18 * math.sin(a))], 0.008, 'chrome', 6, part=det)
        # throttle
        tube('', [(XW - 0.33, yh + 0.45, 0.95), (XW - 0.45, yh + 0.45, 1.08)], 0.01, 'chrome', 6, part=det)
        _cone('', (XW - 0.45, yh + 0.45, 1.08), (XW - 0.47, yh + 0.45, 1.10), 0.025, 0.02, 'black', 10, det, True)
    # helm seat on the starboard side, bench to port
    seat = Part('seats', sharp=30.0); seat.bevel = 0.04
    box('', (XW - 0.95, yh, 0.84), (0.24, 0.25, 0.06), 'leather', part=seat)
    box('', (XW - 1.17, yh, 1.08), (0.05, 0.24, 0.20), 'leather', part=seat)
    if lod == 'hi':
        cyl('', (XW - 0.95, yh, FLOOR), (XW - 0.95, yh, 0.78), 0.045, 'chrome', 12, part=det)
        box('', (XW - 0.95, -yh, 0.84), (0.24, 0.25, 0.06), 'leather', part=seat)
        box('', (XW - 0.95, -yh, 0.70), (0.22, 0.23, 0.10), 'cabin_wood', part=seat)
    return [h, det, seat]

def build_bimini(lod, ws_pt, wb):
    """white canvas over the helm, on three chrome bows"""
    b = Part('bimini', sharp=80.0)
    x0, x1 = XF + 0.06, XW - 0.30
    zt = 1.86
    nx, ny = (16, 18) if lod == 'hi' else (4, 6)
    def C(x, f):
        w = ys(x) - 0.13
        sag = 0.0
        return (x, f * w, zt + 0.06 * (1 - f * f) - 0.12 * max(0.0, abs(f) - 0.8) / 0.2 * (abs(f) > 0.8) + sag)
    xs = [x0 + (x1 - x0) * k / nx for k in range(nx + 1)]
    fs = [-1 + 2 * k / ny for k in range(ny + 1)]
    rows = [[C(x, f) for f in fs] for x in xs]
    b.grid(rows, lambda r, i: 'canvas', flip=True)
    # valance (front + sides)
    rows = [[C(x1, f) for f in fs], [(p[0], p[1], p[2] - 0.08) for p in [C(x1, f) for f in fs]]]
    b.grid(rows, lambda r, i: 'canvas')
    fr = Part('bimini_frame', sharp=70.0)
    seg = 8 if lod == 'hi' else 5
    for x in (x0 + 0.02, (x0 + x1) / 2, x1 - 0.02):
        w = ys(x) - 0.15
        pts = [(x, -w, deck_z(x, w) + 0.02)]
        for k in range(13):
            f = -1 + 2 * k / 12
            q = C(x, f); pts.append((x, q[1] * 0.985, q[2] - 0.025))
        pts.append((x, w, deck_z(x, w) + 0.02))
        tube('', pts, 0.013, 'chrome', seg, part=fr)
    return [b, fr]


# ---------------------------------------------------------------- doors
def build_doors(lod):
    d = Part('doors', sharp=40.0)
    det = Part('door_details', sharp=60.0)
    # companion door in the cabin front, down into the cockpit
    x = XF + 0.012
    d.poly([(x, -0.30, FLOOR + 0.04), (x, 0.30, FLOOR + 0.04), (x, 0.30, 1.52), (x, -0.30, 1.52)], 'door_wood')
    d.poly([(x + 0.004, -0.16, 1.20), (x + 0.004, 0.16, 1.20), (x + 0.004, 0.16, 1.44), (x + 0.004, -0.16, 1.44)], 'tint_glass')
    seg = 6 if lod == 'hi' else 4
    tube('', [(x, -0.30, FLOOR + 0.04), (x, -0.30, 1.52), (x, 0.30, 1.52), (x, 0.30, FLOOR + 0.04)], 0.012, 'chrome', seg, part=det)
    tube('', [(x + 0.03, 0.22, 1.02), (x + 0.03, 0.22, 1.14)], 0.012, 'chrome', seg, part=det)
    for zz in (1.02, 1.14): tube('', [(x, 0.22, zz), (x + 0.03, 0.22, zz)], 0.008, 'chrome', seg, part=det)
    # aft: a pair of doors out onto the aft deck, with glass in the upper half
    x = XA - 0.012; z0 = cab_z0(XA) + 0.03
    for y0, y1 in ((-0.42, -0.01), (0.01, 0.42)):
        d.poly([(x, y1, z0), (x, y0, z0), (x, y0, 1.50), (x, y1, 1.50)], 'door_wood')
        d.poly([(x - 0.004, y1 - 0.06, 1.18), (x - 0.004, y0 + 0.06, 1.18), (x - 0.004, y0 + 0.06, 1.44), (x - 0.004, y1 - 0.06, 1.44)], 'tint_glass')
        tube('', [(x, y0, z0), (x, y0, 1.50), (x, y1, 1.50), (x, y1, z0)], 0.01, 'chrome', seg, part=det)
        yh = y1 - 0.06 if y1 > 0 else y0 + 0.06
        yh = 0.06 if y0 > 0 else -0.06
        tube('', [(x - 0.03, yh, 1.02), (x - 0.03, yh, 1.12)], 0.011, 'chrome', seg, part=det)
    # sliding hatch over the aft doors (it slides forward on the roof)
    return [d, det]


# ---------------------------------------------------------------- roof furniture
def build_roof(lod):
    r = Part('roof_bits', sharp=60.0)
    g = Part('sunroof', sharp=60.0)
    x0, x1, yw = -3.15, -1.75, 0.55
    nx, ny = (14, 10) if lod == 'hi' else (3, 3)
    rows = [[(x0 + (x1 - x0) * i / nx, yw * (-1 + 2 * j / ny), 0) for j in range(ny + 1)] for i in range(nx + 1)]
    rows = [[(x, y, cab_roof_z(x, y) + 0.014) for (x, y, _) in row] for row in rows]
    g.grid(rows, lambda a, b: 'tint_glass', flip=True)
    seg = 6 if lod == 'hi' else 4
    out = [(x0, -yw), (x1, -yw), (x1, yw), (x0, yw)]
    ring = []
    for k in range(4):
        a, b = out[k], out[(k + 1) % 4]
        for s in range(8):
            x = a[0] + (b[0] - a[0]) * s / 8; y = a[1] + (b[1] - a[1]) * s / 8
            ring.append((x, y, cab_roof_z(x, y) + 0.016))
    tube('', ring, 0.016, 'chrome', seg, closed=True, part=r)
    if lod == 'hi':
        # grab rails along the roof edges, on little stanchions
        for sg in (1, -1):
            xs = [XA + 0.55 + k * (XF - 0.4 - XA - 0.55) / 20 for k in range(21)]
            yy = lambda x: sg * (cab_w(x) - TUMBLE - CAB_R * 0.55)
            tube('', [(x, yy(x), cab_roof_z(x, yy(x)) + 0.07) for x in xs], 0.012, 'chrome', 8, part=r)
            for x in xs[::5]:
                tube('', [(x, yy(x), cab_roof_z(x, yy(x))), (x, yy(x), cab_roof_z(x, yy(x)) + 0.07)], 0.009, 'chrome', 6, part=r)
        # all-round white light and the horn on the roof front
        cyl('', (XF - 0.35, 0, cab_roof_z(XF - 0.35, 0)), (XF - 0.35, 0, cab_roof_z(XF - 0.35, 0) + 0.30), 0.012, 'chrome', 8, part=r)
        _cone('', (XF - 0.35, 0, cab_roof_z(XF - 0.35, 0) + 0.30), (XF - 0.35, 0, cab_roof_z(XF - 0.35, 0) + 0.37), 0.03, 0.025, 'lamp', 12, r, True)
    return [r, g]


# ---------------------------------------------------------------- fittings
def cleat(p, x, y, z, ang=0.0):
    ca, sa = math.cos(ang), math.sin(ang)
    def R(dx, dy, dz): return (x + dx * ca - dy * sa, y + dx * sa + dy * ca, z + dz)
    tube('', [R(-0.03, 0, 0), R(-0.03, 0, 0.035)], 0.012, 'chrome', 8, part=p)
    tube('', [R(0.03, 0, 0), R(0.03, 0, 0.035)], 0.012, 'chrome', 8, part=p)
    tube('', [R(-0.11, 0, 0.04), R(-0.05, 0, 0.048), R(0.05, 0, 0.048), R(0.11, 0, 0.04)], 0.012, 'chrome', 8, part=p)

def flag(p, x0, z_top, length, height, colours, waves=2.0, nx=12, ny=4, side=-1):
    """flag hanging from a staff at x0, flying towards side*x"""
    n = len(colours)
    for c, col in enumerate(colours):
        rows = []
        for j in range(ny + 1):
            row = []
            for i in range(nx // n + 1):
                s = (c + i / (nx // n)) / n
                xx = x0 + side * length * s
                y = 0.05 * s * math.sin(waves * math.pi * s + 0.6 * j / ny)
                row.append((xx, y, z_top - height * j / ny - 0.04 * s * s))
            rows.append(row)
        p.grid(rows, lambda a, b: col)
        p.grid(rows, lambda a, b: col, flip=True)

def build_fittings(lod):
    f = Part('fittings', sharp=60.0)
    fl = Part('flags', sharp=80.0)
    hi = lod == 'hi'
    seg = 10 if hi else 6
    # chrome rub rail along the sheer and round the transom
    xs = [XT + L * k / (120 if hi else 30) for k in range((120 if hi else 30) + 1)]
    rail = [(x, ys(x) + 0.012, zsheer(x) - 0.025) for x in xs[:-1]] + [(5.0 + 0.02, 0, ZTOP - 0.025)] + \
           [(x, -ys(x) - 0.012, zsheer(x) - 0.025) for x in reversed(xs[:-1])]
    rail.append((XT - 0.012, -ys(XT) * 0.5, zsheer(XT) - 0.025)); rail.append((XT - 0.012, ys(XT) * 0.5, zsheer(XT) - 0.025))
    tube('', rail, 0.024, 'chrome', 8 if hi else 5, closed=True, part=f)
    # searchlight on the stem head
    xs_ = 4.72; zs = deck_z(xs_, 0)
    cyl('', (xs_, 0, zs), (xs_, 0, zs + 0.12), 0.03, 'chrome', seg, part=f)
    revolve('', [(-0.09, 0.0), (-0.09, 0.03), (-0.06, 0.065), (0.06, 0.075), (0.09, 0.075), (0.09, 0.0)], (xs_, 0, zs + 0.2), 'chrome', 18 if hi else 8, part=f)
    _cone('', (xs_ + 0.091, 0, zs + 0.2), (xs_ + 0.093, 0, zs + 0.2), 0.066, 0.066, 'lamp', 18 if hi else 8, f, True)
    # bow pennant on a chrome holder (Venice red and gold)
    xf = 4.05; zf = deck_z(xf, 0)
    cyl('', (xf, 0, zf), (xf, 0, zf + 0.05), 0.045, 'chrome', seg, part=f)
    tube('', [(xf, 0, zf + 0.05), (xf, 0, zf + 0.62)], 0.009, 'chrome', 6, part=f)
    flag(fl, xf - 0.01, zf + 0.60, 0.42, 0.26, ['flag_red', 'flag_gold'] if hi else ['flag_red'], nx=12 if hi else 4, ny=4 if hi else 1)
    # Italian flag on the stern staff
    x = XT + 0.10; z = deck_z(x, 0)
    tube('', [(x, 0, z), (x + 0.02, 0, z + 1.00)], 0.013, 'staff', 8, part=f)
    revolve('', [(0.0, 0.0), (0.0, 0.022), (0.03, 0.022), (0.04, 0.0)], (x + 0.02, 0, z + 1.0), 'brass', 10, axis='z', part=f)
    flag(fl, x - 0.02, z + 0.98, 0.60, 0.40, ['flag_green', 'flag_white', 'flag_red'], nx=18 if hi else 3, ny=5 if hi else 1)
    if hi:
        for (x, ang) in ((4.45, 0.0), (1.20, 0.0), (-4.70, 0.0)):
            for sg in (1, -1):
                cleat(f, x, sg * (ys(x) - 0.10), deck_z(x, ys(x) - 0.10), ang)
        # two chrome mushroom vents on the aft deck
        for yv in (-0.55, 0.55):
            x = -4.20; z = deck_z(x, yv)
            revolve('', [(0.0, 0.0), (0.0, 0.035), (0.06, 0.035), (0.065, 0.11), (0.09, 0.105), (0.11, 0.0)], (x, yv, z), 'chrome', 20, axis='z', part=f)
        # port / starboard side lights on the windscreen ends
        wb = ys(XW) - 0.12
        for sg, mat in ((1, 'lamp_red'), (-1, 'lamp_green')):
            xx = ws_base(wb, wb)
            box('', (xx + 0.04, sg * (wb + 0.02), deck_z(xx, wb) + 0.05), (0.05, 0.02, 0.03), mat, part=f)
        # rope fender lines? no: plain fenders are taken in when under way
    return [f, fl]


# ---------------------------------------------------------------- stern drive (the black "piede" on the transom)
def build_drive(lod):
    hi = lod == 'hi'
    d = Part('drive', sharp=35.0)
    segs = 20 if hi else 8
    # gimbal housing bolted to the transom
    box('', (XT - 0.03, 0, 0.07), (0.03, 0.15, 0.15), 'drive_black', part=d)
    d.bevel = 0.03
    up = Part('drive_upper', sharp=40.0)
    # leg: hydrofoil sections stacked from the upper gear case down to the torpedo, raked aft at the bottom
    def foil(z, chord, thick, x_le):
        pts = []
        n = 14 if hi else 6
        for k in range(n):
            a = 2 * math.pi * k / n
            s = 0.5 - 0.5 * math.cos(a)                     # 0 at the leading edge .. 1 at the trailing edge
            half = thick * (1.4 * math.sqrt(max(s, 0)) - 0.4 * s - 1.0 * s * s) * (1 if a < math.pi else -1)
            pts.append((x_le - chord * s, half, z))
        return pts
    levels = [(0.24, 0.46, 0.085, XT - 0.05), (0.17, 0.48, 0.095, XT - 0.05), (0.05, 0.45, 0.09, XT - 0.06), (-0.08, 0.40, 0.075, XT - 0.08),
              (-0.26, 0.36, 0.062, XT - 0.10), (-0.42, 0.34, 0.058, XT - 0.11)]
    rows = [foil(*lv) for lv in levels]
    up.grid(rows, lambda a, b: 'drive_black', closed_u=True, flip=True)
    # rounded cap on top
    top = rows[0]; cx = sum(p[0] for p in top) / len(top)
    capz = levels[0][0] + 0.05
    up.grid([top, [(cx + (p[0] - cx) * 0.6, p[1] * 0.6, capz) for p in top]], lambda a, b: 'drive_black', closed_u=True)
    up.poly([(cx + (p[0] - cx) * 0.6, p[1] * 0.6, capz) for p in top], 'drive_black')
    # anti-ventilation plate
    box('', (XT - 0.38, 0, -0.07), (0.30, 0.17, 0.008), 'drive_black', part=d)
    # torpedo (gear case) and skeg
    zt = -0.50; xt0 = XT - 0.06
    revolve('', [(0.0, 0.0), (-0.02, 0.05), (-0.07, 0.085), (-0.25, 0.09), (-0.42, 0.07), (-0.46, 0.04)], (xt0, 0, zt), 'drive_black', segs, part=up)
    box('', (XT - 0.33, 0, -0.66), (0.10, 0.012, 0.10), 'drive_black', part=d)
    # propeller: three twisted blades round a hub
    p = Part('prop', sharp=50.0, solidify=0.008 if hi else 0.0)
    hub_x = xt0 - 0.52
    revolve('', [(0.06, 0.0), (0.06, 0.045), (0.0, 0.05), (-0.08, 0.035), (-0.11, 0.0)], (hub_x, 0, zt), 'prop_steel', segs, part=p)
    nr, nc = (6, 5) if hi else (2, 2)
    for k in range(3):
        a0 = 2 * math.pi * k / 3
        rows = []
        for i in range(nr + 1):
            rr = 0.045 + (0.25 - 0.045) * i / nr
            ch = 0.11 * math.sin(math.pi * (0.25 + 0.7 * i / nr)) + 0.03      # blade width (angle)
            row = []
            for j in range(nc + 1):
                s = -0.5 + j / nc
                a = a0 + ch * s / rr * 1.4
                xx = hub_x - 0.01 - 0.06 * s * (1.0 - 0.3 * i / nr)              # pitch
                row.append((xx, rr * math.cos(a), zt + rr * math.sin(a)))
            rows.append(row)
        p.grid(rows, lambda a, b: 'prop_steel')
        if not hi: p.grid(rows, lambda a, b: 'prop_steel', flip=True)
    return [d, up, p]


# ---------------------------------------------------------------- whole boat
def build(lod='hi', livery='wood'):
    parts = []
    hull, _ = build_hull(lod, livery)
    parts += hull
    parts.append(build_deck(lod)); parts.append(build_deck_trim(lod))
    parts.append(build_cockpit(lod))
    parts.append(build_cabin(lod))
    parts.append(side_glass(lod)); parts.append(end_glass())
    parts += build_doors(lod)
    parts += build_roof(lod)
    ws, wsf, pt, wb = build_windscreen(lod)
    ws.solidify = 0.006 if lod == 'hi' else 0.0
    parts += [ws, wsf]
    parts += build_helm(lod)
    parts += build_bimini(lod, pt, wb)
    parts += build_fittings(lod)
    parts += build_drive(lod)
    return [p for p in parts if p.f]

PLATE = dict(x0=0.10, x1=0.44, z0=1.14, z1=1.30)      # yellow TAXI plate on the cabin side, forward of the windows
