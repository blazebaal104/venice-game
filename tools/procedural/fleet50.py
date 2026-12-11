"""Fifty boat models of the lagoon, built from code on top of boats.py (hull loft, paint slots, parts kit).
Each model is a family the game already knows how to drive (taxi, lancia, barchino, mototopo, barge, topa, sandolo,
gondola, sciopon) plus its own hull and superstructure: service boats in their real liveries (idroambulanza, polizia,
carabinieri, finanza, vigili del fuoco, guardia costiera, Veritas, Poste), work boats (corriere, bevande, frigo, gru,
sabbia, betoniera, rimorchiatore, peata), the lagoon's leisure boats (open, bowrider, cuddy, cabinato, walkaround,
pilotina, gozzo, fisherman, gommoni) and the rowing boats (gondolino, mascareta, batela, sandolo da regata...).
Catalogue lines use the base "family/model"; the hull is parts/hull_<model>.mesh (+ _lod, cover_, deck_).
"""
import math, random
from boats import (Mesh, Hull, loft, floor, foredeck, rubrail, thwart, col, wood, SA, SB, SC, SD, SE, SF,
                   STEEL, CHROME, BLACK, RUBBER, GLASS, BRASS, ROPE, TEAK, WHITE, PLANKS, sub, add, mul, cross, dot,
                   norm, lerp, sstep, stations)

DARKGLASS = col(0.03, 0.045, 0.055, 0.97)
BLUE_LAMP = col(0.1, 0.35, 1.0, 0.95)
ORANGE_LAMP = col(1.0, 0.55, 0.05, 0.95)
RED = col(0.75, 0.06, 0.05, 0.6)
GREEN = col(0.05, 0.6, 0.15, 0.6)
GREY = col(0.42, 0.44, 0.46, 0.4)
DARK = col(0.07, 0.075, 0.08, 0.3)
YELLOWP = col(0.95, 0.75, 0.08, 0.5)
STAINLESS = col(0.75, 0.77, 0.8, 0.9)

# ====================================================================== shape language
def surface(m, P, nu, nv, at, closed_u=True, flip=False):
    """a smooth surface P(u, v) (u around, v up), numeric normals; at(i, j) or a fixed attribute"""
    us = [i / nu for i in range(nu + (0 if closed_u else 1))]
    vs = [j / nv for j in range(nv + 1)]
    def N(u, v):
        e = 1e-3
        du = sub(P((u + e) % 1.0 if closed_u else min(u + e, 1), v), P((u - e) % 1.0 if closed_u else max(u - e, 0), v))
        dv = sub(P(u, min(v + e, 1)), P(u, max(v - e, 0)))
        n = cross(du, dv)
        if dot(n, n) < 1e-16: return (0.0, 0.0, 1.0)
        n = norm(n); return mul(n, -1) if flip else n
    cols = len(us) if closed_u else len(us) - 1
    for i in range(cols):
        u0 = us[i]; u1 = us[(i + 1) % len(us)] if closed_u else us[i + 1]
        if closed_u and i == cols - 1: u1 = 1.0
        for j in range(nv):
            v0, v1 = vs[j], vs[j + 1]
            a = at(i, j) if callable(at) else at
            ps = [P(u0 % 1.0, v0), P(u1 % 1.0 if u1 < 1 else 0.0, v0), P(u1 % 1.0 if u1 < 1 else 0.0, v1), P(u0 % 1.0, v1)]
            ns = [N(u0 % 1.0, v0), N(u1 % 1.0 if u1 < 1 else 0.0, v0), N(u1 % 1.0 if u1 < 1 else 0.0, v1), N(u0 % 1.0, v1)]
            m.squad(ps, ns, a)

def outline(u, x0, x1, hw0, hw1, n=5.0):
    """rounded-rectangle plan (superellipse): u 0..1 around; aft half width hw0, forward hw1"""
    th = 2 * math.pi * u
    c, s = math.cos(th), math.sin(th)
    ex = math.copysign(abs(c) ** (2 / n), c); ey = math.copysign(abs(s) ** (2 / n), s)
    x = (x0 + x1) / 2 + ex * (x1 - x0) / 2
    k = (x - x0) / max(x1 - x0, 1e-6)
    return x, ey * lerp(hw0, hw1, k)

def house(m, x0, x1, hw0, hw1, z0, z1, bands, rake=0.35, aft_rake=0.0, tumble=0.08, crown=0.06, roof=None,
          roof_over=0.0, segs=40, n=5.0, pillars=(), lod=False, yoff=0.0):
    """a cabin / wheelhouse: walls from z0 to z1 in bands [(z_top, attr)], the front raked back by `rake` per metre of
    height, the walls leaning in (`tumble`), a crowned roof (attr roof) overhanging by roof_over. pillars: u values
    where the glass bands are interrupted by a wall-coloured post."""
    segs = 12 if lod else segs
    H = z1 - z0
    def ring(z, over=0.0):
        t = (z - z0) / H
        return (x0 + aft_rake * t * H - over, x1 - rake * t * H + over, hw0 * (1 - tumble * t) + over, hw1 * (1 - tumble * t) + over)
    zb = [z0] + [b[0] for b in bands]
    for k, (zt, at) in enumerate(bands):
        za = zb[k]
        def P(u, v, za=za, zt=zt):
            z = lerp(za, zt, v); a, b, c, d = ring(z)
            x, y = outline(u, a, b, c, d, n); return (x, y + yoff, z)
        if pillars and at in (GLASS, DARKGLASS):
            def A(i, j, at=at):
                u = (i + 0.5) / segs
                return SA(0.7) if any(abs(((u - p + 0.5) % 1.0) - 0.5) < 0.6 / segs for p in pillars) else at
            surface(m, P, segs, 1, A)
        else:
            surface(m, P, segs, 1 if lod else 2, at)
    # roof: an overhanging lip then a crowned top
    a, b, c, d = ring(z1, roof_over)
    ra = roof or SC(0.5)
    if roof_over > 0:
        def L(u, v):
            x, y = outline(u, a, b, c, d, n); return (x, y + yoff, z1 + v * 0.05)
        surface(m, L, segs, 1, ra)
    zt = z1 + (0.05 if roof_over > 0 else 0.0)
    def R(u, v):
        x, y = outline(u, a, b, c, d, n)
        cx = (a + b) / 2
        r = 1 - v
        return (cx + (x - cx) * r, y * r + yoff, zt + crown * (1 - r * r))
    surface(m, R, segs, 3 if not lod else 1, ra, flip=False)

def screen(m, x, hw, z0, h, rake=0.5, wrap=0.25, at=GLASS, frame=STAINLESS, segs=10):
    """a curved, raked windscreen across the boat at x, wrapping round the sides by `wrap` metres"""
    def P(u, v):
        s = u * 2 - 1
        xx = x - wrap * (s * s) - rake * h * v
        return (xx, s * hw * (1 - 0.08 * v), z0 + h * v)
    surface(m, P, segs, 1, at, closed_u=False)
    m.tube([P(i / segs, 1.0) for i in range(segs + 1)], 0.016, frame, segs=5)

def rail(m, pts, h, at=STAINLESS, r=0.016, every=0.9):
    """stanchions along a polyline of deck points (x, y, z) and a top rail h above them"""
    top = [(p[0], p[1], p[2] + h) for p in pts]
    m.tube(top, r, at, segs=5)
    acc = 0.0
    for i, p in enumerate(pts):
        if i > 0: acc += math.dist(p, pts[i - 1])
        if i == 0 or i == len(pts) - 1 or acc >= every:
            m.cyl(p, (p[0], p[1], p[2] + h), r * 0.9, at, segs=5); acc = 0.0

def sheer_pts(h, f0, f1, side, n=10, inset=0.05, dz=0.0):
    out = []
    for i in range(n + 1):
        f = f0 + (f1 - f0) * i / n
        x, y, z = h.section(f, 1)
        out.append((x, side * max(y - inset, 0) + h.yoff(f), z + dz))
    return out

def hull_band(m, h, f0, f1, t0, t1, at, slant=0.0, nf=16, off=0.006):
    """a painted band on both sides of the hull between stations f0..f1 and girth t0..t1 (sheer = 1), shifted up the
    girth by `slant` per unit of station (the Guardia Costiera's diagonal)"""
    for side in (1, -1):
        def P(u, v):
            t = lerp(t0, t1, v); f = max(-1.0, min(1.0, lerp(f0, f1, u) + slant * (t - 0.5)))
            x, y, z = h.section(f, t)
            e = 1e-3
            a = h.section(min(f + e, 1), t); b = h.section(max(f - e, -1), t)
            c = h.section(f, min(t + e, 1)); d = h.section(f, max(t - e, 0))
            n = norm(cross(sub(c, d), sub(a, b)))
            return (x + n[0] * off, side * (y + n[1] * off) + h.yoff(f), z + n[2] * off)
        surface(m, P, nf, 2, at, closed_u=False, flip=side < 0)

def lightbar(m, x, z, w, at=BLUE_LAMP, base=DARK):
    m.box((x, 0, z + 0.04), (0.09, w / 2, 0.04), base)
    for s in (-1, 1):
        dome(m, (x, s * (w / 2 - 0.1), z + 0.08), 0.07, 0.09, at)

def dome(m, c, r, h, at, segs=10):
    def P(u, v):
        th = 2 * math.pi * u; rr = r * math.cos(v * math.pi / 2)
        return (c[0] + rr * math.cos(th), c[1] + rr * math.sin(th), c[2] + h * math.sin(v * math.pi / 2))
    surface(m, P, segs, 3, at)

def mast(m, x, z, hgt, radar=True, lights=True, at=STAINLESS):
    m.cyl((x, 0, z), (x, 0, z + hgt), 0.035, at, segs=8)
    if radar:
        m.cyl((x, 0, z + hgt * 0.62), (x, 0, z + hgt * 0.62 + 0.05), 0.24, col(0.92, 0.92, 0.9, 0.5), segs=14)
        dome(m, (x, 0, z + hgt * 0.62 + 0.05), 0.24, 0.12, col(0.92, 0.92, 0.9, 0.5), segs=14)
    if lights:
        m.cyl((x, 0, z + hgt), (x, 0, z + hgt + 0.08), 0.045, col(0.95, 0.95, 0.9, 0.9), segs=8)
        m.box((x, 0, z + hgt * 0.8), (0.03, 0.22, 0.02), at)

def searchlight(m, x, y, z):
    m.cyl((x, y, z), (x, y, z + 0.12), 0.03, DARK, segs=6)
    m.cyl((x - 0.08, y, z + 0.2), (x + 0.1, y, z + 0.2), 0.08, STAINLESS, segs=10)
    m.cyl((x + 0.1, y, z + 0.2), (x + 0.105, y, z + 0.2), 0.07, col(0.95, 0.95, 0.85, 0.95), segs=10)

def tyres(m, h, side_fs, zdrop=0.18, r=0.2):
    """old car tyres hung along the sides (every work boat in Venice has them)"""
    for f in side_fs:
        for s in (1, -1):
            x, y, z = h.section(f, 1)
            c = (x, s * (y + 0.12), z - zdrop)
            pts = [(c[0] + r * math.cos(a), c[1], c[2] + r * math.sin(a)) for a in [2 * math.pi * k / 10 for k in range(11)]]
            m.tube(pts, 0.075, RUBBER, segs=6, caps=False)
            m.cyl((x, s * y, z + 0.02), (x, s * (y + 0.1), z - zdrop + r), 0.01, ROPE, segs=3)

def bins(m, x0, n, z, at, lid=col(0.12, 0.12, 0.13, 0.3)):
    for i in range(n):
        for s in (-1, 1):
            c = (x0 + i * 0.85, s * 0.48, z)
            m.box((c[0], c[1], z + 0.55), (0.38, 0.36, 0.55), at)
            m.box((c[0] - 0.02, c[1], z + 1.12), (0.42, 0.38, 0.03), lid)
            m.cyl((c[0] - 0.42, c[1] - 0.25, z + 0.08), (c[0] - 0.42, c[1] + 0.25, z + 0.08), 0.06, BLACK, segs=6)

def pallets(m, x0, n, z, seed, tall=0.9):
    r = random.Random(seed)
    cols = [col(0.82, 0.78, 0.68, 0.1), col(0.55, 0.42, 0.28, 0.1), col(0.85, 0.85, 0.82, 0.2), col(0.15, 0.35, 0.65, 0.3), col(0.7, 0.18, 0.12, 0.3)]
    for i in range(n):
        x = x0 + i * 1.25
        for s in (-1, 1):
            m.box((x, s * 0.62, z + 0.07), (0.6, 0.5, 0.07), wood(0.62, 0.5, 0.32))
            hh = tall * r.uniform(0.55, 1.0)
            m.box((x, s * 0.62, z + 0.14 + hh / 2), (0.56, 0.46, hh / 2), r.choice(cols))
            m.box((x, s * 0.62, z + 0.15 + hh), (0.57, 0.47, 0.01), col(0.9, 0.92, 0.95, 0.7))   # shrink wrap top

def crates_stack(m, x0, nx, ny, nz, z, seed, cols=None):
    r = random.Random(seed)
    cols = cols or [col(0.75, 0.18, 0.12, 0.3), col(0.15, 0.4, 0.2, 0.3), col(0.9, 0.75, 0.2, 0.3), col(0.85, 0.85, 0.82, 0.2)]
    for i in range(nx):
        for j in range(ny):
            c = r.choice(cols)
            for k in range(r.randint(1, nz)):
                m.box((x0 + i * 0.44, (j - (ny - 1) / 2) * 0.36, z + 0.13 + k * 0.26), (0.2, 0.16, 0.12), c, yaw=r.uniform(-0.05, 0.05))

def bench(m, x, z, hw, at=SF(), back=True):
    m.box((x, 0, z), (0.22, hw, 0.06), at)
    m.box((x - 0.05, 0, z - 0.2), (0.16, hw - 0.04, 0.2), SC(0.3))
    if back: m.box((x - 0.24, 0, z + 0.25), (0.04, hw, 0.22), at)

def helm(m, x, z, w=0.6, h=0.95, rake=0.4):
    """a dash with a wheel and a small screen, raked"""
    m.box((x, 0, z + h / 2), (0.25, w / 2, h / 2), SA(0.7))
    m.box((x + 0.05, 0, z + h + 0.01), (0.26, w / 2 - 0.02, 0.02), DARK)
    m.box((x - 0.05, -w * 0.15, z + h + 0.12), (0.01, 0.12, 0.08), col(0.05, 0.08, 0.1, 0.95), pitch=-0.3)
    wx = x - 0.28; wz = z + h + 0.05
    m.tube([(wx - 0.06 * math.sin(a) * 0.4, 0.16 * math.cos(a), wz + 0.16 * math.sin(a)) for a in [2 * math.pi * k / 14 for k in range(15)]], 0.012, BLACK, segs=4, caps=False)
    m.cyl((x - 0.2, 0, wz - 0.05), (wx, 0, wz), 0.015, STAINLESS, segs=5)

def cleats_line(m, h, f, side=1):
    x, y, z = h.section(f, 1)
    m.box((x, side * (y - 0.06), z + 0.03), (0.08, 0.015, 0.02), STAINLESS)

def fishing(m, h, n=4):
    """rod holders along the gunwale aft and two outriggers folded up"""
    for k in range(n):
        f = -0.75 + k * 0.12
        for s in (-1, 1):
            x, y, z = h.section(f, 1)
            m.cyl((x, s * (y - 0.08), z - 0.1), (x - 0.1, s * (y - 0.02), z + 0.15), 0.018, STAINLESS, segs=5)
    for s in (-1, 1):
        x, y, z = h.section(-0.1, 1)
        m.cyl((x, s * (y - 0.1), z), (x - 1.2, s * (y + 0.25), z + 3.8), 0.022, STAINLESS, segs=5)

def nets(m, x, z, w=1.0, at=col(0.18, 0.35, 0.2, 0.05)):
    for k in range(5):
        m.box((x + k * 0.07, 0, z + 0.06 + k * 0.035), (0.35 - k * 0.04, w / 2 - k * 0.06, 0.04), at, yaw=0.08 * k)
    for k in range(6):
        m.cyl((x - 0.4 + k * 0.15, -w / 2, z + 0.25), (x - 0.4 + k * 0.15, -w / 2 + 0.02, z + 0.25), 0.05, col(0.95, 0.5, 0.05, 0.4), segs=6)

def canopy(m, x0, x1, hw, z, h, at=SE(0.1), posts=STAINLESS):
    """a fixed canvas roof on four posts (tendalino)"""
    def P(u, v):
        x, y = outline(u, x0, x1, hw, hw * 0.92, 6.0); r = 1 - v
        return ((x0 + x1) / 2 + (x - (x0 + x1) / 2) * r, y * r, z + h + 0.08 * (1 - r * r))
    surface(m, P, 24, 2, at)
    for x in (x0 + 0.15, x1 - 0.15):
        for s in (-1, 1):
            m.cyl((x, s * (hw - 0.08), z), (x, s * (hw - 0.08), z + h), 0.02, posts, segs=5)

def crane(m, x, y, z, reach, height=1.8, at=col(0.95, 0.72, 0.1, 0.5)):
    m.cyl((x, y, z), (x, y, z + 0.35), 0.22, at, segs=12)
    m.box((x, y, z + 0.6), (0.18, 0.15, 0.25), at)
    p1 = (x + 0.2, y, z + height); p2 = (x + reach, y * 0.3, z + height * 0.8)
    m.cyl((x, y, z + 0.6), p1, 0.11, at, segs=8)
    m.cyl(p1, p2, 0.08, at, segs=8)
    m.cyl((x + 0.05, y, z + 0.5), (x + 0.15, y, z + height * 0.85), 0.04, CHROME, segs=6)
    m.cyl(p2, (p2[0], p2[1], p2[2] - 1.0), 0.008, BLACK, segs=3)
    m.box((p2[0], p2[1], p2[2] - 1.05), (0.04, 0.04, 0.06), DARK)

def engine_hatch(m, x, z, w, l=1.2):
    m.box((x, 0, z + 0.06), (l / 2, w / 2, 0.06), SC(0.5))
    for k in range(5):
        m.box((x - l / 2 + 0.15 + k * 0.2, w / 2 - 0.08, z + 0.13), (0.06, 0.04, 0.01), DARK)
        m.box((x - l / 2 + 0.15 + k * 0.2, -w / 2 + 0.08, z + 0.13), (0.06, 0.04, 0.01), DARK)

def oarlocks(m, h, fs, at=wood(0.45, 0.32, 0.18)):
    for f in fs:
        x, y, z = h.section(f, 1)
        s = 1 if f > -0.3 else -1
        m.box((x, s * (y + 0.05), z + 0.22), (0.05, 0.05, 0.22), at)
        m.box((x - 0.04, s * (y + 0.05), z + 0.4), (0.02, 0.06, 0.08), at)

def oar(m, x0, x1, y, z, at=wood(0.72, 0.58, 0.38)):
    m.cyl((x0, y, z), (x1, y, z + 0.4), 0.025, at, segs=6)
    m.box((x1 + 0.2, y, z + 0.47), (0.3, 0.008, 0.07), at, pitch=-0.25)

def lug_sail(m, x, z, mast_h=5.0, at=col(0.78, 0.35, 0.1, 0.05)):
    """a furled lug sail on a short mast (the sanpierota's 'vela al terzo')"""
    m.cyl((x, 0, z), (x, 0, z + mast_h), 0.05, wood(0.6, 0.45, 0.28), segs=8)
    m.cyl((x - 0.6, 0, z + mast_h * 0.88), (x + 1.6, 0, z + mast_h * 0.97), 0.035, wood(0.6, 0.45, 0.28), segs=6)
    m.tube([(x - 0.5 + 2.0 * k / 8, 0.0, z + mast_h * 0.85 - 0.12 * math.sin(math.pi * k / 8)) for k in range(9)], [0.09 + 0.05 * math.sin(math.pi * k / 8) for k in range(9)], at, segs=7)

# ====================================================================== the models
MODELS = []
def model(name, family, material, prop, hps, liveries, count=3, cover=False):
    def deco(fn):
        MODELS.append(dict(name=name, family=family, fn=fn, material=material, prop=prop, hps=hps, liveries=liveries, count=count, cover=cover))
        return fn
    return deco

def L(A, B=(0.85, 0.85, 0.82), C=(0.82, 0.82, 0.78), D=(0.45, 0.1, 0.08), E=(0.12, 0.2, 0.4), F=(0.8, 0.78, 0.72), gA=0.6, gB=0.6):
    """a livery: topsides A, stripe/accent B, deck C, bottom D, canvas E, cushions F (gloss on A, B); a colour of
    None in A means varnished wood"""
    return dict(A=A, B=B, C=C, D=D, E=E, F=F, gA=gA, gB=gB)

def std_v(L_, B_, D_, T_, rise=(0.3, 0.05), sw=0.86, fine=2.3):
    return Hull(L_, B_, D_, T_, 'v', ('point', 'transom'), rise, sw=sw, fine=fine)

def hull_only(h, lod, stripe=(-0.16, -0.05), interior=None, inner=True):
    m = Mesh()
    loft(m, h, 30 if not lod else 10, 9 if not lod else 4, inner=inner and not lod, stripe=stripe, lod=lod, interior=interior)
    return m

# ---------------------------------------------------------------- service boats (inboard, in their liveries)
def service_cabin(h, lod, cab=(-1.6, 1.9), wheel=True, bar=BLUE_LAMP, mastx=None, aftdeck=True, roof=None, bands=None, rails=True, extra=None):
    m = hull_only(h, lod)
    foredeck(m, h, 0.35, SA(0.7))
    L2 = h.L / 2; hw = h.B / 2 * 0.78
    D = h.D
    bands = bands or [(D + 0.45, SA(0.7)), (D + 1.15, DARKGLASS), (D + 1.3, SA(0.7))]
    house(m, cab[0], cab[1], hw, hw * 0.82, D - 0.05, bands[-1][0], bands, rake=0.55, roof=roof or col(0.92, 0.92, 0.9, 0.5), roof_over=0.06, pillars=(0.0, 0.25, 0.5, 0.75), lod=lod)
    if lod: return m, {}
    zr = bands[-1][0] + 0.1
    if bar: lightbar(m, cab[0] + 0.6, zr, hw * 1.4, bar)
    mast(m, mastx if mastx is not None else cab[0] + 0.25, zr, 1.4)
    searchlight(m, cab[1] - 0.4, 0.0, zr)
    if aftdeck: floor(m, h, D - 0.35, -0.95, (cab[0] / L2) + 0.02, TEAK)
    rubrail(m, h, RUBBER, r=0.06, dz=-0.06)
    if rails:
        for s in (1, -1): rail(m, sheer_pts(h, 0.4, 0.95, s, 6, dz=0.04), 0.45)
    cleats_line(m, h, 0.85); cleats_line(m, h, 0.85, -1); cleats_line(m, h, -0.85); cleats_line(m, h, -0.85, -1)
    if extra: extra(m)
    return m, {'reg': (0.6, D - 0.2), 'cleats': (0.8, -0.85)}

@model('idroambulanza', 'taxi', 'plastic', 'inboard', [], [L((0.93, 0.93, 0.91), (0.95, 0.4, 0.05), D=(0.08, 0.1, 0.18))], count=3)
def idroambulanza(lod=False):
    h = std_v(11.0, 2.75, 1.0, 0.5, rise=(0.35, 0.05))
    m, ex = service_cabin(h, lod, cab=(-2.4, 2.2), bands=[(1.5, SA(0.7)), (2.15, DARKGLASS), (2.35, SA(0.7))], mastx=-2.0)
    if not lod:
        hull_band(m, h, -0.95, 0.75, 0.62, 0.78, col(0.95, 0.4, 0.05, 0.6))
        hull_band(m, h, -0.95, 0.75, 0.8, 0.84, col(0.05, 0.25, 0.65, 0.6))
        m.box((-2.45, 0, 1.6), (0.02, 0.55, 0.5), col(0.95, 0.4, 0.05, 0.6))       # the wide rear door (stretcher)
    return m, h, ex

@model('polizia_locale', 'taxi', 'plastic', 'inboard', [], [L((0.92, 0.93, 0.94), (0.1, 0.35, 0.25), D=(0.05, 0.08, 0.15))], count=3)
def polizia_locale(lod=False):
    h = std_v(9.2, 2.6, 0.95, 0.45)
    m, ex = service_cabin(h, lod, cab=(-1.2, 1.8))
    if not lod:
        hull_band(m, h, -0.95, 0.8, 0.58, 0.72, col(0.1, 0.35, 0.25, 0.6))
        hull_band(m, h, -0.95, 0.8, 0.74, 0.78, col(0.9, 0.75, 0.1, 0.6))
    return m, h, ex

@model('polizia', 'taxi', 'plastic', 'inboard', [], [L((0.06, 0.16, 0.38), (0.92, 0.93, 0.94), D=(0.04, 0.05, 0.08), gA=0.75)], count=3)
def polizia(lod=False):
    h = std_v(10.2, 2.7, 1.0, 0.5, rise=(0.32, 0.04))
    m, ex = service_cabin(h, lod, cab=(-1.6, 2.0), roof=col(0.92, 0.93, 0.94, 0.5))
    if not lod: hull_band(m, h, -0.95, 0.85, 0.66, 0.78, col(0.92, 0.93, 0.94, 0.6))
    return m, h, ex

@model('carabinieri', 'taxi', 'plastic', 'inboard', [], [L((0.04, 0.07, 0.16), (0.65, 0.05, 0.05), D=(0.03, 0.03, 0.05), gA=0.75)], count=3)
def carabinieri(lod=False):
    h = std_v(11.2, 2.8, 1.05, 0.5, rise=(0.33, 0.05))
    m, ex = service_cabin(h, lod, cab=(-2.0, 2.2), roof=col(0.04, 0.07, 0.16, 0.6))
    if not lod:
        hull_band(m, h, -0.95, 0.85, 0.7, 0.76, col(0.65, 0.05, 0.05, 0.6))
        hull_band(m, h, -0.95, 0.85, 0.78, 0.8, col(0.92, 0.92, 0.9, 0.6))
    return m, h, ex

@model('guardia_finanza', 'taxi', 'plastic', 'inboard', [], [L((0.48, 0.5, 0.52), (0.95, 0.75, 0.05), D=(0.08, 0.08, 0.1), gA=0.5)], count=3)
def guardia_finanza(lod=False):
    h = std_v(12.0, 2.9, 1.1, 0.55, rise=(0.36, 0.05))
    m, ex = service_cabin(h, lod, cab=(-2.2, 2.4), roof=col(0.48, 0.5, 0.52, 0.5), bands=[(1.6, SA(0.5)), (2.25, DARKGLASS), (2.45, SA(0.5))])
    if not lod: hull_band(m, h, -0.95, 0.8, 0.7, 0.8, col(0.95, 0.75, 0.05, 0.6))
    return m, h, ex

@model('vigili_fuoco', 'taxi', 'plastic', 'inboard', [], [L((0.72, 0.05, 0.04), (0.92, 0.92, 0.9), D=(0.05, 0.05, 0.05), gA=0.7)], count=3)
def vigili_fuoco(lod=False):
    h = std_v(12.5, 3.0, 1.1, 0.55, rise=(0.35, 0.05))
    def extra(m):
        # the water monitor on the foredeck and hose reels
        m.cyl((3.6, 0, 1.15), (3.6, 0, 1.6), 0.09, STAINLESS, segs=8)
        m.cyl((3.6, 0, 1.6), (4.3, 0, 1.85), 0.07, STAINLESS, segs=8)
        m.cyl((4.3, 0, 1.85), (4.45, 0, 1.9), 0.1, BRASS, segs=8)
        for s in (-1, 1): m.cyl((-4.2, s * 0.9, 0.9), (-4.2, s * 0.6, 0.9), 0.28, RED, segs=12)
    m, ex = service_cabin(h, lod, cab=(-2.4, 2.0), roof=col(0.92, 0.92, 0.9, 0.5), bands=[(1.6, SA(0.7)), (2.25, DARKGLASS), (2.45, SA(0.7))], extra=extra)
    if not lod: hull_band(m, h, -0.95, 0.85, 0.75, 0.82, col(0.92, 0.92, 0.9, 0.6))
    return m, h, ex

@model('guardia_costiera', 'taxi', 'plastic', 'inboard', [], [L((0.94, 0.94, 0.93), (0.85, 0.12, 0.05), D=(0.06, 0.06, 0.08))], count=3)
def guardia_costiera(lod=False):
    h = std_v(10.8, 2.8, 1.05, 0.5)
    m, ex = service_cabin(h, lod, cab=(-1.8, 2.1))
    if not lod:
        hull_band(m, h, 0.3, 0.42, 0.2, 0.97, col(0.85, 0.12, 0.05, 0.6), slant=-0.35, nf=6)
        hull_band(m, h, 0.45, 0.5, 0.2, 0.97, col(0.05, 0.25, 0.6, 0.6), slant=-0.35, nf=3)
    return m, h, ex

@model('funebre', 'taxi', 'wood', 'inboard', [], [L((0.03, 0.03, 0.035), (0.7, 0.55, 0.2), D=(0.02, 0.02, 0.02), gA=0.9, gB=0.9)], count=2)
def funebre(lod=False):
    h = std_v(10.0, 2.5, 0.95, 0.45, rise=(0.32, 0.06))
    m = hull_only(h, lod); foredeck(m, h, 0.4, SA(0.9))
    house(m, -1.5, 2.2, 0.98, 0.85, 0.9, 1.9, [(1.25, SA(0.9)), (1.75, DARKGLASS), (1.9, SA(0.9))], rake=0.4, roof=SA(0.9), roof_over=0.05, pillars=(0.0, 0.2, 0.3, 0.5, 0.7, 0.8), lod=lod)
    if lod: return m, h, {}
    for s in (1, -1): rail(m, sheer_pts(h, -0.9, 0.9, s, 12, dz=0.02), 0.18, BRASS, r=0.012)
    m.box((-2.5, 0, 1.0), (0.25, 0.4, 0.2), col(0.7, 0.55, 0.2, 0.9))
    return m, h, {'reg': (0.6, 0.7), 'cleats': (0.8, -0.85)}

# ---------------------------------------------------------------- work boats (mototopo family)
def topo_hull(L_, B_, lod, D_=0.85, deckz=0.45, wheel_x=None, cargo=None, house_=False, stripe=(-0.2, -0.06)):
    h = Hull(L_, B_, D_, 0.45, 'round', ('point', 'transom'), (0.45, 0.08), sw=0.8, fine=2.0)
    m = hull_only(h, lod, stripe=stripe)
    foredeck(m, h, 0.7, SA(0.5))
    L2 = L_ / 2
    wx = wheel_x if wheel_x is not None else -L2 + 1.3
    if house_:
        house(m, wx - 0.7, wx + 0.8, 0.75, 0.7, deckz + 0.4, deckz + 2.3, [(deckz + 1.3, SA(0.6)), (deckz + 2.1, GLASS), (deckz + 2.3, SA(0.6))], rake=0.1, tumble=0.02, roof=SC(0.5), roof_over=0.05, lod=lod, pillars=(0.0, 0.25, 0.5, 0.75))
    else:
        m.box((wx - 0.3, 0, deckz + 0.35), (0.8, B_ / 2 * 0.7, 0.2), SC(0.4))
    if lod: return m, h
    floor(m, h, deckz, -0.86, 0.7, wood(0.45, 0.35, 0.23))
    if not house_:
        helm(m, wx + 0.3, deckz + 0.55, 0.5, 0.75)
        canopy(m, wx - 0.9, wx + 0.9, 0.85, deckz + 0.55, 1.6, SE(0.1))
    rubrail(m, h, RUBBER, r=0.07, dz=-0.05)
    tyres(m, h, [0.55, 0.2, -0.2, -0.6])
    mast(m, wx - 0.6, deckz + (2.3 if house_ else 2.25), 0.9, radar=False)
    if cargo: cargo(m, h)
    return m, h

@model('corriere', 'mototopo', 'wood', 'inboard', [], [L((0.92, 0.92, 0.9), (0.15, 0.3, 0.6), D=(0.45, 0.1, 0.08)), L((0.85, 0.75, 0.1), (0.1, 0.1, 0.1))], count=3)
def corriere(lod=False):
    m, h = topo_hull(12.0, 3.1, lod, cargo=lambda m, h: pallets(m, -3.0, 5, 0.45, 11))
    return m, h, {'reg': (0.6, 0.6), 'cleats': (0.85, -0.9)}

@model('poste', 'mototopo', 'wood', 'inboard', [], [L((0.98, 0.82, 0.05), (0.05, 0.2, 0.55), D=(0.08, 0.08, 0.1))], count=2)
def poste(lod=False):
    def cargo(m, h):
        m.box((0.2, 0, 1.35), (2.4, 1.1, 0.9), YELLOWP)             # the closed mail box body
        m.box((0.2, 0, 2.27), (2.45, 1.15, 0.03), col(0.92, 0.92, 0.9, 0.4))
        m.box((-2.21, 0, 1.25), (0.01, 0.9, 0.7), col(0.05, 0.2, 0.55, 0.6))
    m, h = topo_hull(11.5, 3.0, lod, cargo=cargo)
    return m, h, {'reg': (0.6, 0.6), 'cleats': (0.85, -0.9)}

@model('veritas', 'mototopo', 'steel', 'inboard', [], [L((0.92, 0.92, 0.9), (0.05, 0.5, 0.25), D=(0.08, 0.08, 0.1))], count=3)
def veritas(lod=False):
    def cargo(m, h):
        bins(m, -3.2, 6, 0.45, col(0.1, 0.45, 0.2, 0.3))
        crane(m, -4.3, -0.9, 0.85, 2.5)
    m, h = topo_hull(13.0, 3.3, lod, cargo=cargo, wheel_x=-5.2)
    if not lod: hull_band(m, h, -0.95, 0.8, 0.72, 0.82, col(0.05, 0.5, 0.25, 0.6))
    return m, h, {'reg': (0.6, 0.6), 'cleats': (0.85, -0.9)}

@model('bevande', 'mototopo', 'wood', 'inboard', [], [L((0.15, 0.3, 0.22), (0.85, 0.65, 0.15)), L((0.35, 0.12, 0.08), (0.85, 0.85, 0.82))], count=3)
def bevande(lod=False):
    m, h = topo_hull(12.5, 3.2, lod, cargo=lambda m, h: crates_stack(m, -3.3, 13, 4, 4, 0.45, 21))
    return m, h, {'reg': (0.6, 0.6), 'cleats': (0.85, -0.9)}

@model('frigo', 'mototopo', 'wood', 'inboard', [], [L((0.9, 0.9, 0.88), (0.1, 0.35, 0.6))], count=2)
def frigo(lod=False):
    def cargo(m, h):
        m.box((0.3, 0, 1.45), (2.6, 1.15, 1.0), col(0.95, 0.95, 0.94, 0.5))
        m.box((2.95, 0, 2.2), (0.06, 0.6, 0.22), DARK)          # the fridge unit on the front of the box
        m.box((-2.32, 0, 1.4), (0.01, 1.0, 0.85), STAINLESS)
    m, h = topo_hull(12.0, 3.1, lod, cargo=cargo)
    return m, h, {'reg': (0.6, 0.6), 'cleats': (0.85, -0.9)}

@model('trasporti', 'mototopo', 'wood', 'inboard', [], [L((0.2, 0.25, 0.3), (0.9, 0.9, 0.88)), L((0.45, 0.15, 0.1), (0.9, 0.85, 0.7)), L((0.12, 0.28, 0.2), (0.85, 0.7, 0.2))], count=3)
def trasporti(lod=False):
    def cargo(m, h):
        pallets(m, -2.6, 4, 0.45, 31, tall=1.2)
        crane(m, -3.6, 0.95, 0.85, 3.0)
    m, h = topo_hull(13.5, 3.3, lod, cargo=cargo, wheel_x=-5.5, house_=True)
    return m, h, {'reg': (0.6, 0.6), 'cleats': (0.85, -0.9)}

@model('cantiere', 'barge', 'steel', 'inboard', [], [L((0.25, 0.27, 0.3), (0.95, 0.72, 0.1), D=(0.35, 0.12, 0.08), gA=0.2)], count=2)
def cantiere(lod=False):
    h = Hull(14.0, 4.2, 1.0, 0.6, 'flat', ('transom', 'transom'), (0.2, 0.05), sw=0.95, flare=0.05)
    m = hull_only(h, lod, stripe=(-0.12, -0.04))
    house(m, -6.4, -5.0, 1.0, 1.0, 1.0, 3.2, [(2.0, SA(0.4)), (2.9, GLASS), (3.2, SA(0.4))], rake=0.05, tumble=0.0, n=8.0, roof=SC(0.4), lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.85, -0.7, 0.95, col(0.35, 0.33, 0.3, 0.1))
    crane(m, -3.5, 0.0, 1.0, 6.0, height=3.5)
    m.box((2.5, 0.5, 1.35), (1.5, 1.2, 0.5), col(0.65, 0.6, 0.5, 0.1))      # sand / rubble
    for k in range(3): m.box((4.8 - k * 0.6, -1.3, 1.0), (0.25, 0.25, 0.12), wood(0.5, 0.4, 0.28))
    tyres(m, h, [0.7, 0.2, -0.3], zdrop=0.1, r=0.25)
    return m, h, {'reg': (0.7, 0.7), 'cleats': (0.85, -0.85)}

@model('sabbia', 'barge', 'steel', 'inboard', [], [L((0.18, 0.2, 0.22), (0.7, 0.1, 0.06), D=(0.3, 0.1, 0.07), gA=0.2)], count=2)
def sabbia(lod=False):
    h = Hull(16.0, 4.4, 1.1, 0.7, 'flat', ('transom', 'transom'), (0.15, 0.05), sw=0.95, flare=0.04)
    m = hull_only(h, lod)
    house(m, -7.6, -6.2, 1.1, 1.0, 1.1, 3.4, [(2.3, SA(0.4)), (3.1, GLASS), (3.4, SA(0.4))], rake=0.1, tumble=0.0, n=8.0, roof=SC(0.4), lod=lod)
    if lod: return m, h, {}
    # the hold heaped with sand
    def P(u, v):
        x, y = outline(u, -5.5, 6.8, 1.8, 1.7, 8.0); r = 1 - v
        return (0.65 + (x - 0.65) * r, y * r, 1.0 + 0.6 * math.sin(v * math.pi / 2))
    surface(m, P, 24, 3, col(0.72, 0.62, 0.45, 0.05))
    tyres(m, h, [0.7, 0.3, -0.1, -0.5], zdrop=0.1, r=0.28)
    mast(m, -6.9, 3.4, 1.2, radar=False)
    return m, h, {'reg': (0.75, 0.7), 'cleats': (0.85, -0.85)}

@model('betoniera', 'barge', 'steel', 'inboard', [], [L((0.28, 0.3, 0.32), (0.9, 0.5, 0.05), D=(0.3, 0.1, 0.07), gA=0.2)], count=2)
def betoniera(lod=False):
    h = Hull(13.0, 4.0, 1.0, 0.6, 'flat', ('transom', 'transom'), (0.15, 0.05), sw=0.95, flare=0.05)
    m = hull_only(h, lod)
    house(m, -6.0, -4.8, 0.9, 0.9, 1.0, 3.0, [(1.9, SA(0.4)), (2.7, GLASS), (3.0, SA(0.4))], rake=0.05, tumble=0.0, n=8.0, roof=SC(0.4), lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.85, -0.7, 0.95, col(0.35, 0.33, 0.3, 0.1))
    # the mixer drum, tilted, on its frame
    def P(u, v):
        th = 2 * math.pi * u; x = lerp(-1.0, 2.4, v); r = 0.95 * math.sin(math.pi * (0.15 + 0.7 * v)) + 0.2
        return (x, r * math.cos(th), 2.2 + r * math.sin(th) + 0.25 * v)
    surface(m, P, 18, 8, col(0.9, 0.5, 0.05, 0.4))
    m.box((0.6, 0, 1.2), (1.8, 0.7, 0.3), DARK)
    for k in range(5): m.cyl((-0.8 + k * 0.7, -0.95, 2.4 + 0.05 * k), (-0.6 + k * 0.7, 0.95, 2.3 + 0.05 * k), 0.025, DARK, segs=4)
    tyres(m, h, [0.6, 0.1, -0.4], zdrop=0.1, r=0.25)
    return m, h, {'reg': (0.75, 0.7), 'cleats': (0.85, -0.85)}

@model('rimorchiatore', 'barge', 'steel', 'inboard', [], [L((0.12, 0.14, 0.18), (0.85, 0.15, 0.08), C=(0.85, 0.85, 0.82), D=(0.45, 0.1, 0.08), gA=0.4)], count=2)
def rimorchiatore(lod=False):
    h = Hull(12.0, 4.0, 1.3, 0.9, 'round', ('point', 'transom'), (0.4, 0.15), sw=0.85, fine=1.7)
    m = hull_only(h, lod, stripe=(-0.25, -0.1))
    house(m, -1.5, 1.6, 1.3, 1.2, 1.3, 2.6, [(2.6, SC(0.5))], rake=0.1, tumble=0.05, n=6.0, roof=SA(0.4), lod=lod)
    house(m, -0.6, 1.2, 1.1, 1.0, 2.65, 3.9, [(3.1, SC(0.5)), (3.75, GLASS), (3.9, SC(0.5))], rake=0.25, tumble=0.04, roof=SA(0.4), roof_over=0.1, pillars=(0.0, 0.125, 0.25, 0.375, 0.5, 0.625, 0.75, 0.875), lod=lod)
    if lod: return m, h, {}
    m.cyl((-0.9, 0, 2.6), (-1.1, 0, 4.4), 0.32, col(0.85, 0.15, 0.08, 0.5), segs=12)       # funnel
    m.cyl((-1.1, 0, 4.4), (-1.12, 0, 4.6), 0.34, DARK, segs=12)
    # the bow fender: a fat rubber pudding all round the stem
    pts = [h.section(f, 0.85) for f in (0.7, 0.85, 0.95, 1.0)]
    m.tube([(p[0] + 0.15, 0.0 if p[1] < 0.05 else p[1] + 0.15, p[2]) for p in pts], 0.25, RUBBER, segs=8)
    m.tube([(p[0] + 0.15, -(p[1] + 0.15) if p[1] >= 0.05 else 0.0, p[2]) for p in pts], 0.25, RUBBER, segs=8)
    tyres(m, h, [0.4, 0.0, -0.4, -0.75], zdrop=0.25, r=0.3)
    m.cyl((-4.5, 0, 1.2), (-4.5, 0, 1.8), 0.15, DARK, segs=10)                               # towing bitt
    mast(m, 0.3, 3.9, 1.5)
    return m, h, {'reg': (0.65, 0.9), 'cleats': (0.85, -0.85)}

@model('peata', 'barge', 'wood', 'inboard', [], [L((0.25, 0.2, 0.15), (0.6, 0.45, 0.25), C=(0.55, 0.45, 0.32), D=(0.1, 0.08, 0.06), gA=0.1)], count=2)
def peata(lod=False):
    h = Hull(15.0, 3.8, 1.0, 0.6, 'flat', ('point', 'transom'), (0.5, 0.2), sw=0.85, fine=1.6, flare=0.15)
    m = hull_only(h, lod, stripe=None, interior=wood(0.5, 0.4, 0.28))
    if lod: return m, h, {}
    floor(m, h, 0.3, -0.9, 0.8, wood(0.48, 0.38, 0.25))
    crates_stack(m, -3.5, 14, 5, 3, 0.3, 41, cols=[wood(0.62, 0.48, 0.3), wood(0.55, 0.42, 0.26), col(0.45, 0.42, 0.38, 0.05)])
    m.box((-6.4, 0, 0.9), (0.6, 1.1, 0.6), wood(0.45, 0.35, 0.22))
    helm(m, -5.6, 1.5, 0.5, 0.7)
    tyres(m, h, [0.4, -0.1, -0.6], zdrop=0.15)
    return m, h, {'reg': (0.7, 0.55), 'cleats': (0.85, -0.85)}

# ---------------------------------------------------------------- passenger / launches (taxi family)
@model('lancia_granturismo', 'taxi', 'wood', 'inboard', [], [L(None, (0.9, 0.88, 0.8), C=(0.88, 0.86, 0.8), D=(0.06, 0.08, 0.16), gA=0.9)], count=3)
def lancia_granturismo(lod=False):
    h = std_v(13.5, 3.1, 1.05, 0.55, rise=(0.38, 0.06))
    m = hull_only(h, lod); foredeck(m, h, 0.4, SA(0.9))
    house(m, -3.6, 2.4, 1.2, 1.05, 0.95, 2.15, [(1.35, SA(0.9)), (1.95, GLASS), (2.15, SA(0.9))], rake=0.6, roof=SB(0.6), roof_over=0.06, pillars=tuple(k / 12 for k in range(12)), lod=lod)
    if lod: return m, h, {}
    for s in (1, -1): rail(m, sheer_pts(h, 0.35, 0.95, s, 6, dz=0.03), 0.4, STAINLESS)
    helm(m, 2.0, 0.95, 0.5, 0.7); mast(m, -2.5, 2.25, 0.8, radar=False)
    floor(m, h, 0.65, -0.95, -0.55, TEAK)
    return m, h, {'reg': (0.6, 0.75), 'cleats': (0.82, -0.85)}

@model('navetta_hotel', 'taxi', 'wood', 'inboard', [], [L(None, (0.9, 0.88, 0.8), C=(0.9, 0.88, 0.82), E=(0.9, 0.88, 0.82), D=(0.06, 0.08, 0.16), gA=0.9), L(None, (0.9, 0.88, 0.8), E=(0.12, 0.2, 0.42), D=(0.06, 0.08, 0.16), gA=0.9)], count=3)
def navetta_hotel(lod=False):
    h = std_v(10.5, 2.6, 0.95, 0.45, rise=(0.32, 0.06))
    m = hull_only(h, lod); foredeck(m, h, 0.3, SA(0.9))
    if lod:
        m.box((-1.0, 0, 1.9), (2.6, 1.05, 0.06), SE()); return m, h, {}
    floor(m, h, 0.5, -0.95, 0.3, TEAK)
    for k in range(3): bench(m, -2.6 + k * 1.3, 0.85, 0.9, SF())
    canopy(m, -3.7, 1.6, 1.1, 0.95, 0.95, SE(0.1), STAINLESS)
    screen(m, 2.0, 0.95, 0.95, 0.35, 0.5, 0.2)
    helm(m, 1.5, 0.5, 0.45, 0.6)
    return m, h, {'reg': (0.6, 0.65), 'cleats': (0.82, -0.85)}

@model('taxi_limousine', 'taxi', 'wood', 'inboard', [], [L(None, (0.92, 0.9, 0.82), C=(0.92, 0.9, 0.84), D=(0.05, 0.06, 0.12), gA=0.92)], count=3)
def taxi_limousine(lod=False):
    h = std_v(11.2, 2.65, 1.0, 0.48, rise=(0.34, 0.06))
    m = hull_only(h, lod); foredeck(m, h, 0.42, SA(0.92))
    house(m, -2.2, 2.6, 1.0, 0.92, 0.95, 1.95, [(1.3, SA(0.92)), (1.8, DARKGLASS), (1.95, SA(0.92))], rake=0.5, roof=SB(0.7), roof_over=0.05, pillars=(0.0, 0.15, 0.35, 0.5, 0.65, 0.85), lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.6, -0.95, -0.45, TEAK)
    bench(m, -4.3, 0.95, 0.95, SF(0.3))
    for s in (1, -1): rail(m, sheer_pts(h, -0.95, -0.45, s, 4, dz=0.03), 0.28, STAINLESS)
    return m, h, {'reg': (0.6, 0.7), 'cleats': (0.82, -0.85)}

@model('motoscafo_epoca', 'lancia', 'wood', 'inboard', [], [L(None, (0.95, 0.93, 0.88), C=(0.86, 0.78, 0.62), D=(0.85, 0.85, 0.82), F=(0.9, 0.88, 0.8), gA=0.95)], count=3)
def motoscafo_epoca(lod=False):
    h = std_v(7.6, 2.2, 0.8, 0.4, rise=(0.18, 0.03), sw=0.9, fine=2.6)
    m = hull_only(h, lod, stripe=None)
    foredeck(m, h, -0.1, SA(0.95), camber=0.08)
    if lod: return m, h, {}
    # two cockpits cut into the varnished deck, each with its bench; the windscreen on a chrome frame
    for x in (0.2, -1.8):
        def P(u, v, x=x):
            xx, y = outline(u, x - 0.6, x + 0.6, 0.85, 0.82, 6.0); return (xx, y, 0.88 - 0.55 * v)
        surface(m, P, 20, 1, SC(0.3), flip=True)
        bench(m, x - 0.25, 0.55, 0.78, SF(0.3))
    screen(m, 1.1, 0.88, 0.9, 0.3, 0.6, 0.18)
    for k in range(9):
        x = -3.4 + k * 0.85
        m.box((x, 0, 0.865 + 0.07 * (1 - (x / 3.8) ** 2)), (0.005, 0.95 * h.hb(x / 3.8), 0.003), col(0.9, 0.88, 0.8, 0.7))   # the deck seams
    m.cyl((-3.75, 0, 0.9), (-3.75, 0, 1.55), 0.015, CHROME, segs=5)
    return m, h, {'reg': (0.55, 0.55), 'cleats': (0.82, -0.85)}

@model('runabout_mogano', 'lancia', 'wood', 'inboard', [], [L(None, (0.95, 0.93, 0.88), C=(0.86, 0.78, 0.62), D=(0.85, 0.85, 0.82), F=(0.85, 0.15, 0.1), gA=0.95)], count=2)
def runabout_mogano(lod=False):
    h = std_v(6.4, 2.0, 0.72, 0.35, rise=(0.15, 0.02), sw=0.9, fine=2.6)
    m = hull_only(h, lod, stripe=None)
    foredeck(m, h, -0.2, SA(0.95), camber=0.07)
    if lod: return m, h, {}
    def P(u, v):
        xx, y = outline(u, -1.5, 0.4, 0.78, 0.75, 6.0); return (xx, y, 0.78 - 0.5 * v)
    surface(m, P, 20, 1, SC(0.3), flip=True)
    bench(m, -0.2, 0.5, 0.72, SF(0.3)); bench(m, -1.2, 0.5, 0.72, SF(0.3))
    screen(m, 0.55, 0.8, 0.8, 0.28, 0.6, 0.15)
    m.cyl((-3.15, 0, 0.8), (-3.15, 0, 1.4), 0.015, CHROME, segs=5)
    return m, h, {'reg': (0.55, 0.5), 'cleats': (0.82, -0.85)}

# ---------------------------------------------------------------- leisure, outboard (lancia / barchino families)
WHITE_L = [L((0.93, 0.93, 0.91), (0.1, 0.2, 0.45)), L((0.93, 0.93, 0.91), (0.6, 0.08, 0.06)), L((0.12, 0.2, 0.38), (0.9, 0.9, 0.88)),
           L((0.93, 0.93, 0.91), (0.55, 0.57, 0.6)), L((0.85, 0.82, 0.72), (0.15, 0.3, 0.25))]

def open_boat(h, lod, console_f=0.05, bow_seat=True, rails=True, tower=False, bimini_=False, fish=False, deck_z=None):
    m = hull_only(h, lod)
    foredeck(m, h, 0.62, SA(0.6))
    if lod: return m
    L2 = h.L / 2; dz = deck_z if deck_z is not None else h.D * 0.25
    floor(m, h, dz, -0.92, 0.62, SC(0.15))
    cx = console_f * L2
    m.box((cx, 0, dz + 0.45), (0.32, 0.33, 0.45), SA(0.7))
    screen(m, cx + 0.32, 0.36, dz + 0.9, 0.32, 0.5, 0.06)
    helm(m, cx - 0.05, dz + 0.0, 0.5, 0.85)
    m.box((cx - 0.75, 0, dz + 0.45), (0.25, 0.35, 0.08), SF())
    m.box((cx - 0.75, 0, dz + 0.2), (0.2, 0.3, 0.2), SA(0.6))
    if bow_seat: m.box((0.72 * L2, 0, dz + 0.22), (0.35, 0.5 * h.hb(0.72), 0.08), SF())
    m.box((-L2 + 0.35, 0, dz + 0.25), (0.25, h.B * 0.38, 0.12), SF())
    if rails:
        for s in (1, -1): rail(m, sheer_pts(h, 0.45, 0.96, s, 5, dz=0.03), 0.38)
    if tower:
        for s in (1, -1):
            m.cyl((cx - 0.3, s * 0.35, dz + 0.9), (cx - 0.55, s * 0.4, dz + 2.15), 0.025, STAINLESS, segs=5)
            m.cyl((cx + 0.3, s * 0.35, dz + 0.9), (cx + 0.1, s * 0.4, dz + 2.15), 0.025, STAINLESS, segs=5)
        m.box((cx - 0.22, 0, dz + 2.18), (0.45, 0.48, 0.03), SE(0.1))
    if bimini_: canopy(m, cx - 1.1, cx + 0.35, 0.9 * h.B / 2, h.D, 1.0)
    if fish: fishing(m, h)
    rubrail(m, h, SB(0.5), r=0.03)
    cleats_line(m, h, 0.85); cleats_line(m, h, 0.85, -1); cleats_line(m, h, -0.88); cleats_line(m, h, -0.88, -1)
    return m

def ob_ex(h, zfrac=1.0):
    return {'motor': (-h.L / 2, h.D * zfrac), 'reg': (0.55, h.D * 0.65), 'nav': (-0.85, h.D), 'bow': (0.97, h.D + 0.12), 'cleats': (0.8, -0.85)}

@model('open_55', 'lancia', 'plastic', 'outboard', [60, 90, 115], WHITE_L, count=4)
def open_55(lod=False):
    h = std_v(5.5, 2.2, 0.62, 0.3); return open_boat(h, lod), h, ob_ex(h)

@model('open_70', 'lancia', 'plastic', 'outboard', [115, 150, 200], WHITE_L, count=4)
def open_70(lod=False):
    h = std_v(7.0, 2.55, 0.75, 0.38); return open_boat(h, lod, tower=True), h, ob_ex(h)

@model('fisherman_62', 'lancia', 'plastic', 'outboard', [90, 115, 150], WHITE_L, count=3)
def fisherman_62(lod=False):
    h = std_v(6.2, 2.4, 0.72, 0.35); return open_boat(h, lod, bimini_=True, fish=True, bow_seat=False), h, ob_ex(h)

@model('bowrider_60', 'lancia', 'plastic', 'outboard', [115, 150], WHITE_L, count=3)
def bowrider_60(lod=False):
    h = std_v(6.0, 2.35, 0.75, 0.35, rise=(0.18, 0.03))
    m = hull_only(h, lod); foredeck(m, h, 0.85, SA(0.7))
    if lod: return m, h, {}
    dz = 0.2; floor(m, h, dz, -0.92, 0.85, SC(0.15))
    # the U-shaped bow lounge, the split windscreen and twin consoles
    for s in (-1, 1):
        for k in range(4):
            f = 0.45 + k * 0.1; x = f * h.L / 2; w = h.hb(f) * 0.72
            m.box((x, s * (w - 0.16), dz + 0.24), (0.15, 0.15, 0.2), SF())
        m.box((0.3, s * 0.62, dz + 0.45), (0.3, 0.3, 0.45), SA(0.7))
    screen(m, 0.75, 1.0, dz + 0.9, 0.3, 0.5, 0.35)
    helm(m, 0.3, dz, 0.45, 0.8)
    m.box((-1.9, 0, dz + 0.25), (0.35, 0.95, 0.15), SF()); m.box((-2.15, 0, dz + 0.55), (0.08, 0.95, 0.22), SF())
    rubrail(m, h, SB(0.5), r=0.03)
    return m, h, ob_ex(h)

@model('cuddy_65', 'lancia', 'plastic', 'outboard', [115, 150], WHITE_L, count=3)
def cuddy_65(lod=False):
    h = std_v(6.5, 2.45, 0.8, 0.38)
    m = hull_only(h, lod); foredeck(m, h, 0.2, SA(0.7), camber=0.07)
    house(m, 0.4, 2.3, 0.85, 0.55, 0.78, 1.1, [(0.98, SA(0.7)), (1.1, DARKGLASS)], rake=1.2, tumble=0.15, crown=0.04, roof=SA(0.7), n=4.0, lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.22, -0.92, 0.12, SC(0.15))
    screen(m, 0.35, 1.0, 1.05, 0.35, 0.6, 0.25)
    helm(m, -0.1, 0.22, 0.45, 0.85)
    m.box((-1.7, 0, 0.47), (0.3, 1.0, 0.15), SF())
    for s in (1, -1): rail(m, sheer_pts(h, 0.4, 0.96, s, 5, dz=0.03), 0.35)
    rubrail(m, h, SB(0.5), r=0.03)
    return m, h, ob_ex(h)

@model('walkaround_75', 'lancia', 'plastic', 'outboard', [150, 200], WHITE_L, count=3)
def walkaround_75(lod=False):
    h = std_v(7.5, 2.6, 0.9, 0.42)
    m = hull_only(h, lod); foredeck(m, h, 0.25, SA(0.7), camber=0.06)
    house(m, -0.4, 2.0, 0.85, 0.65, 0.88, 1.9, [(1.3, SA(0.7)), (1.75, GLASS), (1.9, SA(0.7))], rake=0.7, tumble=0.12, roof=SA(0.7), roof_over=0.04, pillars=(0.0, 0.3, 0.5, 0.7), lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.3, -0.92, 0.2, SC(0.15))
    helm(m, -0.55, 0.3, 0.45, 0.8)
    m.box((-2.2, 0, 0.55), (0.3, 1.05, 0.15), SF())
    for s in (1, -1): rail(m, sheer_pts(h, 0.15, 0.96, s, 8, dz=0.03), 0.45)
    mast(m, -0.1, 1.95, 0.6, radar=False)
    rubrail(m, h, SB(0.5), r=0.035)
    return m, h, ob_ex(h)

@model('cabinato_85', 'lancia', 'plastic', 'outboard', [200], WHITE_L, count=3)
def cabinato_85(lod=False):
    h = std_v(8.5, 2.9, 1.05, 0.5)
    m = hull_only(h, lod); foredeck(m, h, -0.1, SA(0.7), camber=0.07)
    house(m, -0.6, 2.8, 1.15, 0.7, 1.05, 1.65, [(1.45, SA(0.7)), (1.65, DARKGLASS)], rake=1.4, tumble=0.2, crown=0.06, roof=SA(0.7), n=4.0, lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.45, -0.92, -0.15, SC(0.15))
    screen(m, -0.5, 1.25, 1.55, 0.45, 0.5, 0.3)
    helm(m, -1.0, 0.45, 0.5, 0.95)
    canopy(m, -3.4, -0.6, 1.25, 1.05, 1.1)
    for s in (1, -1): rail(m, sheer_pts(h, -0.1, 0.96, s, 10, dz=0.03), 0.5)
    for k in range(3): m.box((0.6 + k * 0.65, 0, 1.75), (0.2, 0.25, 0.01), DARKGLASS)          # hatches
    rubrail(m, h, SB(0.5), r=0.04)
    return m, h, ob_ex(h)

@model('daycruiser_95', 'taxi', 'plastic', 'inboard', [], WHITE_L, count=3)
def daycruiser_95(lod=False):
    h = std_v(9.5, 3.0, 1.1, 0.55)
    m = hull_only(h, lod); foredeck(m, h, -0.2, SA(0.7), camber=0.08)
    house(m, -1.2, 3.0, 1.2, 0.75, 1.1, 1.75, [(1.5, SA(0.7)), (1.75, DARKGLASS)], rake=1.3, tumble=0.2, crown=0.08, roof=SA(0.7), n=4.0, lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.5, -0.95, -0.25, TEAK)
    screen(m, -1.0, 1.3, 1.65, 0.5, 0.5, 0.35)
    helm(m, -1.6, 0.5, 0.5, 1.0)
    m.box((-3.3, 0, 0.8), (0.4, 1.25, 0.3), SF())
    m.box((-4.85, 0, 0.18), (0.25, 1.35, 0.04), TEAK)          # swim platform
    for s in (1, -1): rail(m, sheer_pts(h, -0.2, 0.96, s, 10, dz=0.03), 0.5)
    mast(m, -2.6, 1.9, 0.5, radar=False)
    rubrail(m, h, SB(0.5), r=0.04)
    return m, h, {'reg': (0.55, 0.8), 'cleats': (0.8, -0.85)}

@model('pilotina_65', 'lancia', 'plastic', 'outboard', [40, 60, 90], [L((0.93, 0.93, 0.91), (0.1, 0.2, 0.45)), L((0.2, 0.32, 0.5), (0.9, 0.9, 0.88)), L((0.85, 0.82, 0.72), (0.3, 0.12, 0.08))], count=3)
def pilotina_65(lod=False):
    h = Hull(6.5, 2.4, 0.85, 0.42, 'round', ('point', 'transom'), (0.32, 0.06), sw=0.8, fine=2.0)
    m = hull_only(h, lod)
    foredeck(m, h, 0.5, SA(0.6))
    house(m, 0.0, 1.5, 0.85, 0.78, 0.85, 2.15, [(1.45, SA(0.6)), (1.95, GLASS), (2.15, SA(0.6))], rake=0.0, aft_rake=0.25, tumble=0.04, roof=SA(0.6), roof_over=0.06, pillars=(0.0, 0.25, 0.5, 0.75), n=6.0, lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.3, -0.92, 0.5, TEAK)
    m.box((-1.9, 0, 0.55), (0.3, 0.95, 0.12), SF())
    for s in (1, -1): rail(m, sheer_pts(h, 0.5, 0.96, s, 4, dz=0.03), 0.4)
    mast(m, 0.7, 2.2, 0.7, radar=False)
    rubrail(m, h, wood(0.5, 0.33, 0.18), r=0.04)
    return m, h, ob_ex(h)

@model('gozzo_60', 'topa', 'wood', 'inboard', [], [L((0.92, 0.92, 0.9), (0.15, 0.3, 0.55), C=(0.62, 0.48, 0.3)), L((0.25, 0.45, 0.6), (0.92, 0.92, 0.9), C=(0.62, 0.48, 0.3)), L((0.9, 0.88, 0.8), (0.6, 0.1, 0.06), C=(0.62, 0.48, 0.3))], count=3)
def gozzo_60(lod=False):
    h = Hull(6.0, 2.2, 0.75, 0.42, 'round', ('point', 'point'), (0.38, 0.3), sw=0.8, fine=1.8)
    m = hull_only(h, lod, interior=wood(0.6, 0.47, 0.3))
    foredeck(m, h, 0.62, wood(0.62, 0.48, 0.3))
    if lod: return m, h, {}
    floor(m, h, 0.15, -0.8, 0.62, TEAK)
    engine_hatch(m, -0.6, 0.15, 0.9, 1.0)
    thwart(m, h, 0.3, 0.48, TEAK); thwart(m, h, -0.7, 0.5, TEAK, w=0.5)
    m.cyl((3.0, 0, 0.9), (3.35, 0, 1.5), 0.05, wood(0.55, 0.4, 0.22), segs=6)     # the stem post (the "capodibanda")
    rubrail(m, h, wood(0.5, 0.33, 0.18), r=0.035)
    canopy(m, -2.2, -1.1, 0.85, 0.75, 1.1, SE(0.1), wood(0.6, 0.45, 0.28))
    return m, h, {'reg': (0.55, 0.55), 'cleats': (0.8, -0.8)}

@model('gozzo_cabinato_75', 'topa', 'wood', 'inboard', [], [L((0.92, 0.92, 0.9), (0.15, 0.3, 0.55), C=(0.62, 0.48, 0.3)), L((0.9, 0.88, 0.8), (0.12, 0.35, 0.3), C=(0.62, 0.48, 0.3))], count=2)
def gozzo_cabinato_75(lod=False):
    h = Hull(7.5, 2.6, 0.85, 0.48, 'round', ('point', 'point'), (0.4, 0.3), sw=0.8, fine=1.8)
    m = hull_only(h, lod, interior=wood(0.6, 0.47, 0.3))
    foredeck(m, h, 0.3, wood(0.62, 0.48, 0.3))
    house(m, 0.2, 2.3, 0.95, 0.6, 0.85, 1.45, [(1.25, SA(0.6)), (1.45, DARKGLASS)], rake=1.0, tumble=0.18, roof=wood(0.6, 0.45, 0.28), n=4.0, lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.2, -0.8, 0.1, TEAK)
    engine_hatch(m, -0.9, 0.2, 1.0, 1.1)
    helm(m, -0.1, 0.2, 0.45, 0.8)
    screen(m, 0.2, 1.0, 1.4, 0.35, 0.4, 0.2)
    rubrail(m, h, wood(0.5, 0.33, 0.18), r=0.04)
    return m, h, {'reg': (0.55, 0.6), 'cleats': (0.8, -0.8)}

@model('topetta', 'topa', 'wood', 'outboard', [15, 20, 25], [L((0.12, 0.22, 0.3), (0.85, 0.85, 0.82), C=(0.62, 0.48, 0.3)), L((0.85, 0.82, 0.72), (0.5, 0.12, 0.08), C=(0.62, 0.48, 0.3)), L((0.3, 0.4, 0.3), (0.85, 0.75, 0.3), C=(0.62, 0.48, 0.3))], count=3)
def topetta(lod=False):
    h = Hull(6.2, 2.0, 0.6, 0.3, 'round', ('point', 'transom'), (0.4, 0.06), sw=0.68, fine=1.8)
    m = hull_only(h, lod, interior=wood(0.6, 0.47, 0.3))
    foredeck(m, h, 0.7, wood(0.6, 0.45, 0.28))
    if lod: return m, h, {}
    floor(m, h, 0.03, -0.9, 0.7, wood(0.58, 0.46, 0.3))
    thwart(m, h, 0.35, 0.38, TEAK); thwart(m, h, -0.4, 0.38, TEAK)
    m.box((2.6, 0, 0.75), (0.15, 0.04, 0.12), wood(0.45, 0.32, 0.18))   # the forcola-like bow fitting
    rubrail(m, h, wood(0.5, 0.33, 0.18), r=0.03)
    return m, h, ob_ex(h, 1.0)

@model('sanpierota', 'topa', 'wood', 'outboard', [6, 9.9, 15], [L((0.06, 0.06, 0.07), (0.85, 0.65, 0.15), C=(0.62, 0.48, 0.3), gA=0.4), L((0.55, 0.12, 0.06), (0.9, 0.85, 0.7), C=(0.62, 0.48, 0.3), gA=0.4), L((0.15, 0.3, 0.45), (0.9, 0.85, 0.7), C=(0.62, 0.48, 0.3), gA=0.4)], count=3)
def sanpierota(lod=False):
    h = Hull(7.2, 1.9, 0.55, 0.22, 'flat', ('point', 'transom'), (0.45, 0.08), sw=0.6, fine=1.7, flare=0.2)
    m = hull_only(h, lod, stripe=(-0.08, -0.03), interior=wood(0.6, 0.47, 0.3))
    foredeck(m, h, 0.72, wood(0.55, 0.42, 0.26))
    if lod: return m, h, {}
    floor(m, h, 0.0, -0.9, 0.72, wood(0.55, 0.44, 0.3))
    thwart(m, h, 0.3, 0.3, TEAK); thwart(m, h, -0.45, 0.3, TEAK)
    lug_sail(m, 1.6, 0.05)
    m.box((-3.2, 0, 0.7), (0.05, 0.02, 0.55), wood(0.45, 0.32, 0.18), pitch=0.2)    # the rudder blade
    rubrail(m, h, wood(0.5, 0.33, 0.18), r=0.025)
    return m, h, ob_ex(h)

@model('barchino_vtr', 'barchino', 'plastic', 'outboard', [9.9, 15, 20, 25, 40], [L((0.92, 0.92, 0.9), (0.1, 0.2, 0.45)), L((0.92, 0.92, 0.9), (0.6, 0.08, 0.06)), L((0.25, 0.45, 0.65), (0.9, 0.9, 0.88)), L((0.85, 0.85, 0.8), (0.15, 0.35, 0.25))], count=4)
def barchino_vtr(lod=False):
    h = std_v(4.6, 1.75, 0.58, 0.22, rise=(0.2, 0.03), sw=0.82)
    m = hull_only(h, lod); foredeck(m, h, 0.55, SA(0.6))
    if lod: return m, h, {}
    floor(m, h, 0.1, -0.92, 0.55, SC(0.15))
    thwart(m, h, 0.2, 0.36, SC(0.3), w=0.35); thwart(m, h, -0.6, 0.4, SC(0.3), w=0.4)
    rubrail(m, h, SB(0.5), r=0.025)
    cleats_line(m, h, 0.8); cleats_line(m, h, -0.85)
    return m, h, ob_ex(h)

@model('barchino_alu', 'barchino', 'steel', 'outboard', [9.9, 15, 20], [L((0.72, 0.74, 0.76), (0.72, 0.74, 0.76), C=(0.65, 0.67, 0.7), D=(0.72, 0.74, 0.76), gA=0.7), L((0.2, 0.3, 0.22), (0.72, 0.74, 0.76), C=(0.65, 0.67, 0.7), D=(0.2, 0.3, 0.22), gA=0.3)], count=3)
def barchino_alu(lod=False):
    h = Hull(4.2, 1.65, 0.55, 0.18, 'flat', ('transom', 'transom'), (0.12, 0.03), sw=0.9, flare=0.18)
    m = hull_only(h, lod, stripe=None)
    if lod: return m, h, {}
    floor(m, h, 0.03, -0.92, 0.9, SC(0.15))
    thwart(m, h, 0.55, 0.3, SC(0.4), w=0.3); thwart(m, h, -0.1, 0.3, SC(0.4), w=0.3); thwart(m, h, -0.75, 0.3, SC(0.4), w=0.3)
    for k in range(6): hull_band(m, h, -0.95, 0.95, 0.55 + k * 0.07, 0.565 + k * 0.07, col(0.55, 0.57, 0.6, 0.5), nf=4)    # pressed strakes
    return m, h, ob_ex(h)

@model('gommone_45', 'barchino', 'rubber', 'outboard', [15, 20, 25, 40], [L((0.9, 0.9, 0.88), E=(0.35, 0.37, 0.4)), L((0.9, 0.9, 0.88), E=(0.12, 0.12, 0.13)), L((0.9, 0.9, 0.88), E=(0.85, 0.35, 0.1))], count=3)
def gommone_45(lod=False):
    h = std_v(4.5, 1.9, 0.35, 0.22, rise=(0.15, 0.0), sw=0.85, fine=2.4)
    m = hull_only(h, lod, stripe=None)
    pts = []; rr = []
    n = 24
    for i in range(n + 1):
        t = 2 * i / n - 1; fs = max(-0.98, min(0.985, 1 - 1.98 * abs(t))); side = 1 if t < 0 else -1
        x, y, z = h.section(fs, 1)
        pts.append((x + (0.08 if abs(t) < 0.05 else 0), side * (y + 0.04) if abs(t) > 0.02 else 0.0, z + 0.1 + 0.07 * max(0, fs) ** 2)); rr.append(0.21)
    m.tube(pts, rr, SE(0.2), segs=10 if not lod else 5)
    if lod: return m, h, {}
    floor(m, h, 0.1, -0.92, 0.6, SC(0.15))
    m.box((0.0, 0, 0.35), (0.25, 0.28, 0.3), SA(0.6)); helm(m, -0.05, 0.05, 0.4, 0.6)
    m.box((-0.7, 0, 0.42), (0.22, 0.3, 0.1), SF())
    for s in (1, -1):
        for f in (-0.6, 0.0, 0.5):
            x, y, z = h.section(f, 1); m.tube([(x - 0.25, s * (y + 0.04), z + 0.32), (x, s * (y + 0.06), z + 0.34), (x + 0.25, s * (y + 0.04), z + 0.32)], 0.012, BLACK, segs=4)
    return m, h, ob_ex(h, 1.2)

@model('rib_80', 'lancia', 'rubber', 'outboard', [200], [L((0.92, 0.92, 0.9), E=(0.12, 0.12, 0.13)), L((0.92, 0.92, 0.9), E=(0.35, 0.37, 0.4)), L((0.92, 0.92, 0.9), E=(0.85, 0.35, 0.1))], count=3)
def rib_80(lod=False):
    h = std_v(8.0, 2.7, 0.5, 0.3, rise=(0.2, 0.0), sw=0.85, fine=2.4)
    m = hull_only(h, lod, stripe=None)
    pts = []
    n = 30
    for i in range(n + 1):
        t = 2 * i / n - 1; fs = max(-0.98, min(0.985, 1 - 1.98 * abs(t))); side = 1 if t < 0 else -1
        x, y, z = h.section(fs, 1)
        pts.append((x + (0.12 if abs(t) < 0.05 else 0), side * (y + 0.06) if abs(t) > 0.02 else 0.0, z + 0.14 + 0.1 * max(0, fs) ** 2))
    m.tube(pts, 0.28, SE(0.2), segs=12 if not lod else 5)
    if lod: return m, h, {}
    floor(m, h, 0.15, -0.92, 0.6, SC(0.15))
    m.box((0.2, 0, 0.6), (0.4, 0.42, 0.45), SA(0.7)); screen(m, 0.6, 0.45, 1.05, 0.3, 0.5, 0.05); helm(m, 0.15, 0.15, 0.5, 0.9)
    for k in range(2): m.box((-0.9 - k * 0.8, 0, 0.62), (0.3, 0.25, 0.3), SF())      # jockey seats
    for s in (1, -1):
        m.cyl((-1.0, s * 0.5, 1.0), (-2.6, s * 0.55, 2.2), 0.035, STAINLESS, segs=6)
        m.cyl((-3.2, s * 0.55, 0.4), (-2.6, s * 0.55, 2.2), 0.035, STAINLESS, segs=6)
    m.box((-2.6, 0, 2.2), (0.12, 0.6, 0.04), STAINLESS); dome(m, (-2.6, 0, 2.24), 0.18, 0.1, col(0.92, 0.92, 0.9, 0.5))
    return m, h, ob_ex(h, 1.3)

@model('pescatore_laguna', 'topa', 'wood', 'outboard', [25, 40, 60], [L((0.12, 0.2, 0.28), (0.85, 0.85, 0.82), C=(0.55, 0.45, 0.32), gA=0.3), L((0.6, 0.6, 0.58), (0.3, 0.1, 0.08), C=(0.55, 0.45, 0.32), gA=0.3), L((0.2, 0.32, 0.25), (0.85, 0.75, 0.3), C=(0.55, 0.45, 0.32), gA=0.3)], count=3)
def pescatore_laguna(lod=False):
    h = Hull(7.4, 2.3, 0.65, 0.3, 'flat', ('point', 'transom'), (0.4, 0.06), sw=0.75, fine=1.8, flare=0.18)
    m = hull_only(h, lod, interior=wood(0.5, 0.4, 0.28))
    foredeck(m, h, 0.7, wood(0.52, 0.4, 0.26))
    if lod: return m, h, {}
    floor(m, h, 0.05, -0.9, 0.7, wood(0.5, 0.4, 0.28))
    nets(m, 0.6, 0.05, 1.3)
    for k in range(4): m.box((-0.8 - k * 0.5, 0.55, 0.25), (0.2, 0.25, 0.2), col(0.85, 0.85, 0.82, 0.2))     # fish boxes
    m.box((-1.3, -0.45, 0.4), (0.35, 0.3, 0.35), col(0.35, 0.4, 0.45, 0.3))                                  # a winch
    m.cyl((-1.3, -0.45, 0.75), (-1.3, -0.1, 0.75), 0.12, DARK, segs=10)
    tyres(m, h, [0.3, -0.4], zdrop=0.15, r=0.16)
    rubrail(m, h, wood(0.45, 0.32, 0.18), r=0.035)
    return m, h, ob_ex(h)

# ---------------------------------------------------------------- rowing and traditional (gondola / sandolo / sciopon)
ROW_L = [L((0.06, 0.06, 0.07), (0.85, 0.65, 0.15), C=(0.62, 0.48, 0.3), D=(0.05, 0.05, 0.06), gA=0.5), L((0.85, 0.82, 0.72), (0.5, 0.12, 0.08), C=(0.62, 0.48, 0.3), D=(0.6, 0.58, 0.5), gA=0.5),
         L((0.15, 0.3, 0.5), (0.9, 0.85, 0.7), C=(0.62, 0.48, 0.3), D=(0.1, 0.2, 0.35), gA=0.5), L((0.55, 0.12, 0.06), (0.9, 0.85, 0.7), C=(0.62, 0.48, 0.3), D=(0.35, 0.08, 0.05), gA=0.5),
         L((0.2, 0.4, 0.25), (0.9, 0.85, 0.7), C=(0.62, 0.48, 0.3), D=(0.12, 0.25, 0.15), gA=0.5), L((0.9, 0.85, 0.2), (0.1, 0.1, 0.1), C=(0.62, 0.48, 0.3), D=(0.1, 0.1, 0.1), gA=0.5)]

def row_boat(L_, B_, D_, rise, lod, forcole=(0.55, -0.75), curve=0.0, stripe=(-0.06, -0.02), ends=('point', 'point'), sw=0.6, seats=(), oars=True):
    h = Hull(L_, B_, D_, 0.15, 'flat', ends, rise, sw=sw, fine=1.6, flare=0.22, curve=curve)
    m = hull_only(h, lod, stripe=stripe, interior=wood(0.6, 0.47, 0.3))
    if lod: return m, h
    floor(m, h, 0.02, -0.82, 0.82, wood(0.55, 0.44, 0.3))
    foredeck(m, h, 0.8, wood(0.5, 0.38, 0.24))
    for f in seats: thwart(m, h, f, D_ * 0.55, TEAK, w=0.25)
    # forcole (oarlocks) where the rowers stand, and a rowing oar laid along each
    for i, f in enumerate(forcole):
        x, y, z = h.section(f, 1); s = 1 if i % 2 == 0 else -1
        m.box((x, s * (y + 0.04), z + 0.25), (0.05, 0.05, 0.25), wood(0.42, 0.3, 0.17))
        m.box((x - 0.05, s * (y + 0.04), z + 0.48), (0.02, 0.05, 0.06), wood(0.42, 0.3, 0.17))
        if oars: oar(m, x - 1.8, x + 1.0, s * (y - 0.15), D_ * 0.6)
    rubrail(m, h, SB(0.6), r=0.02, dz=-0.02)
    return m, h

@model('gondolino', 'sciopon', 'wood', 'row', [], ROW_L, count=4)
def gondolino(lod=False):
    m, h = row_boat(10.5, 1.1, 0.4, (0.55, 0.45), lod, forcole=(0.45, -0.65), curve=0.06)
    if not lod: m.box((5.1, 0.06, 0.95), (0.04, 0.12, 0.25), STEEL)       # a small racing ferro
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('mascareta', 'sciopon', 'wood', 'row', [], ROW_L, count=4)
def mascareta(lod=False):
    m, h = row_boat(7.0, 1.3, 0.38, (0.35, 0.3), lod, forcole=(0.4, -0.55), seats=(-0.1,))
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('pupparino_regata', 'sciopon', 'wood', 'row', [], ROW_L, count=3)
def pupparino_regata(lod=False):
    m, h = row_boat(8.5, 1.25, 0.42, (0.5, 0.55), lod, forcole=(0.45, -0.7), curve=0.04)
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('sandolo_regata', 'sandolo', 'wood', 'row', [], ROW_L, count=3)
def sandolo_regata(lod=False):
    m, h = row_boat(8.6, 1.2, 0.36, (0.3, 0.25), lod, forcole=(0.4, -0.6), ends=('point', 'transom'), sw=0.5, seats=(-0.15,))
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('batela', 'sandolo', 'wood', 'row', [], ROW_L, count=3)
def batela(lod=False):
    # the "batela a coa de gambero": a wide flat stern that sweeps up like a shrimp's tail
    m, h = row_boat(7.4, 1.6, 0.48, (0.45, 0.55), lod, forcole=(0.35, -0.6), ends=('point', 'transom'), sw=0.85, seats=(0.1, -0.35))
    return m, h, {'reg': (0.5, 0.35), 'cleats': (0.8, -0.8)}

@model('caorlina_regata', 'sciopon', 'wood', 'row', [], ROW_L, count=3)
def caorlina_regata(lod=False):
    m, h = row_boat(10.2, 1.85, 0.52, (0.5, 0.5), lod, forcole=(0.6, 0.3, -0.05, -0.4, -0.65, 0.75), seats=(0.45, 0.15, -0.2, -0.5))
    return m, h, {'reg': (0.5, 0.35), 'cleats': (0.8, -0.8)}

@model('barca_remi', 'sandolo', 'wood', 'row', [], ROW_L, count=3)
def barca_remi(lod=False):
    m, h = row_boat(4.2, 1.45, 0.45, (0.18, 0.08), lod, forcole=(0.0, -0.05), ends=('point', 'transom'), sw=0.75, seats=(0.35, 0.0, -0.6), stripe=(-0.1, -0.03))
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('kayak', 'sciopon', 'plastic', 'row', [], [L((0.95, 0.45, 0.05), (0.1, 0.1, 0.1)), L((0.9, 0.8, 0.1), (0.1, 0.1, 0.1)), L((0.15, 0.55, 0.75), (0.1, 0.1, 0.1)), L((0.85, 0.15, 0.1), (0.1, 0.1, 0.1))], count=4)
def kayak(lod=False):
    h = Hull(4.6, 0.7, 0.3, 0.12, 'round', ('point', 'point'), (0.12, 0.1), sw=0.6, fine=1.7)
    m = hull_only(h, lod, stripe=None, inner=False)
    foredeck(m, h, -1.0, SA(0.7), camber=0.1, n=20, lift=0.0)
    if lod: return m, h, {}
    for xc in (0.5, -0.6):
        def P(u, v, xc=xc):
            x, y = outline(u, xc - 0.42, xc + 0.42, 0.25, 0.22, 3.0); return (x, y, 0.38 + 0.04 * v)
        surface(m, P, 16, 1, BLACK)
        m.box((xc, 0, 0.36), (0.38, 0.2, 0.005), DARK)
    m.cyl((-1.5, 0, 0.5), (1.5, 0, 0.62), 0.016, BLACK, segs=5)
    for s in (-1, 1): m.box((s * 1.6 - 0.05, 0, 0.6 + 0.06 * s), (0.22, 0.09, 0.008), col(0.95, 0.95, 0.9, 0.5), pitch=s * 0.1)
    return m, h, {'reg': (0.6, 0.25), 'cleats': (0.8, -0.8)}

@model('vela_laguna', 'sandolo', 'wood', 'outboard', [2.5, 4], [L((0.92, 0.92, 0.9), (0.15, 0.3, 0.55), C=(0.62, 0.48, 0.3)), L((0.55, 0.12, 0.06), (0.9, 0.85, 0.7), C=(0.62, 0.48, 0.3))], count=3)
def vela_laguna(lod=False):
    h = Hull(5.6, 1.9, 0.6, 0.25, 'round', ('point', 'transom'), (0.25, 0.05), sw=0.7, fine=1.9)
    m = hull_only(h, lod, interior=wood(0.6, 0.47, 0.3))
    foredeck(m, h, 0.55, wood(0.6, 0.45, 0.28))
    if lod: return m, h, {}
    floor(m, h, 0.05, -0.9, 0.55, wood(0.58, 0.46, 0.3))
    thwart(m, h, 0.35, 0.35, TEAK)
    lug_sail(m, 1.0, 0.1, 5.5, col(0.9, 0.88, 0.8, 0.05))
    m.box((-2.85, 0, 0.45), (0.04, 0.02, 0.45), wood(0.45, 0.32, 0.18), pitch=0.15)
    m.cyl((-2.85, 0, 0.9), (-2.1, 0, 0.75), 0.018, wood(0.6, 0.45, 0.28), segs=5)     # tiller
    rubrail(m, h, wood(0.5, 0.33, 0.18), r=0.025)
    return m, h, ob_ex(h)

@model('vaporina', 'lancia', 'steel', 'inboard', [], [L((0.85, 0.82, 0.72), (0.1, 0.1, 0.1), C=(0.88, 0.86, 0.8), D=(0.06, 0.06, 0.06))], count=2)
def vaporina(lod=False):
    """a small ACTV-style service launch (crew changes, pontoon maintenance): cream and black, a small wheelhouse"""
    h = Hull(9.0, 2.6, 0.9, 0.5, 'round', ('point', 'transom'), (0.3, 0.06), sw=0.8, fine=1.9)
    m = hull_only(h, lod, stripe=(-0.2, -0.08))
    foredeck(m, h, 0.45, SA(0.5))
    house(m, -1.2, 0.6, 0.95, 0.9, 0.85, 2.25, [(1.5, SA(0.5)), (2.05, GLASS), (2.25, SA(0.5))], rake=0.1, tumble=0.03, roof=col(0.08, 0.08, 0.09, 0.4), roof_over=0.08, pillars=(0.0, 0.25, 0.5, 0.75), n=7.0, lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.35, -0.95, 0.45, wood(0.5, 0.4, 0.28))
    rubrail(m, h, RUBBER, r=0.07, dz=-0.05)
    tyres(m, h, [0.6, 0.2, -0.3, -0.7])
    mast(m, -0.3, 2.3, 0.9, radar=False)
    m.box((-3.0, 0, 0.75), (0.6, 0.9, 0.35), col(0.08, 0.08, 0.09, 0.3))
    return m, h, {'reg': (0.6, 0.6), 'cleats': (0.85, -0.85)}

@model('motobarca_cassoni', 'mototopo', 'steel', 'inboard', [], [L((0.3, 0.32, 0.35), (0.85, 0.5, 0.05), C=(0.35, 0.33, 0.3), D=(0.3, 0.1, 0.07), gA=0.25)], count=2)
def motobarca_cassoni(lod=False):
    def cargo(m, h):
        for k, c in enumerate([col(0.85, 0.5, 0.05, 0.2), col(0.15, 0.35, 0.6, 0.2)]):
            x = -1.2 + k * 3.0
            def P(u, v, x=x):
                xx, y = outline(u, x - 1.3, x + 1.3, 0.95, 0.95, 8.0); return (xx, y, 0.45 + 1.0 * v)
            surface(m, P, 20, 1, c)
            m.box((x, 0, 1.45), (1.28, 0.93, 0.01), col(0.5, 0.45, 0.38, 0.05))     # rubble inside
    m, h = topo_hull(12.5, 3.3, lod, cargo=cargo, wheel_x=-5.0, house_=True)
    return m, h, {'reg': (0.6, 0.6), 'cleats': (0.85, -0.85)}

@model('lancione_scuola', 'mototopo', 'plastic', 'inboard', [], [L((0.92, 0.92, 0.9), (0.85, 0.5, 0.05), D=(0.08, 0.08, 0.1)), L((0.92, 0.92, 0.9), (0.1, 0.3, 0.6), D=(0.08, 0.08, 0.1))], count=2)
def lancione_scuola(lod=False):
    """a small passenger launch (school runs, island shuttles): a long glazed saloon with a cream roof"""
    h = Hull(14.0, 3.5, 1.05, 0.6, 'round', ('point', 'transom'), (0.4, 0.06), sw=0.85, fine=2.0)
    m = hull_only(h, lod, stripe=(-0.22, -0.08))
    foredeck(m, h, 0.55, SA(0.6))
    house(m, -5.2, 3.6, 1.45, 1.3, 1.0, 2.6, [(1.5, SA(0.6)), (2.35, GLASS), (2.6, SA(0.6))], rake=0.4, tumble=0.04, roof=col(0.9, 0.9, 0.86, 0.5), roof_over=0.1, pillars=tuple(k / 20 for k in range(20)), n=7.0, lod=lod)
    if lod: return m, h, {}
    rubrail(m, h, RUBBER, r=0.08, dz=-0.06)
    mast(m, 2.6, 2.75, 1.0)
    for s in (1, -1): rail(m, sheer_pts(h, 0.55, 0.96, s, 5, dz=0.03), 0.6)
    return m, h, {'reg': (0.65, 0.75), 'cleats': (0.85, -0.85)}

NAMES_IT = {
    'idroambulanza': 'Idroambulanza', 'polizia_locale': 'Polizia locale', 'polizia': 'Polizia di Stato', 'carabinieri': 'Carabinieri',
    'guardia_finanza': 'Guardia di Finanza', 'vigili_fuoco': 'Vigili del Fuoco', 'guardia_costiera': 'Guardia Costiera',
    'funebre': 'Barca funebre', 'corriere': 'Mototopo corriere', 'poste': 'Mototopo delle Poste', 'veritas': 'Veritas (rifiuti)',
    'bevande': 'Mototopo bevande', 'frigo': 'Mototopo frigo', 'trasporti': 'Mototopo con gru', 'cantiere': 'Pontone da cantiere',
    'sabbia': 'Chiatta della sabbia', 'betoniera': 'Chiatta betoniera', 'rimorchiatore': 'Rimorchiatore', 'peata': 'Peata',
    'lancia_granturismo': 'Lancia gran turismo', 'navetta_hotel': "Navetta d'albergo", 'taxi_limousine': 'Taxi limousine',
    'motoscafo_epoca': "Motoscafo d'epoca", 'runabout_mogano': 'Runabout in mogano', 'open_55': 'Open 5,5', 'open_70': 'Open 7',
    'fisherman_62': 'Fisherman 6,2', 'bowrider_60': 'Bowrider 6', 'cuddy_65': 'Cuddy 6,5', 'walkaround_75': 'Walkaround 7,5',
    'cabinato_85': 'Cabinato 8,5', 'daycruiser_95': 'Day cruiser 9,5', 'pilotina_65': 'Pilotina 6,5', 'gozzo_60': 'Gozzo 6',
    'gozzo_cabinato_75': 'Gozzo cabinato 7,5', 'topetta': 'Topetta', 'sanpierota': 'Sanpierota', 'barchino_vtr': 'Barchino in vetroresina',
    'barchino_alu': 'Barchino in alluminio', 'gommone_45': 'Gommone 4,5', 'rib_80': 'RIB 8', 'pescatore_laguna': 'Barca da pesca di laguna',
    'gondolino': 'Gondolino da regata', 'mascareta': 'Mascareta', 'pupparino_regata': 'Pupparino da regata', 'sandolo_regata': 'Sandolo da regata',
    'batela': 'Batela a coa de gambero', 'caorlina_regata': 'Caorlina da regata', 'barca_remi': 'Barca a remi', 'kayak': 'Kayak',
    'vela_laguna': 'Barca a vela al terzo', 'vaporina': 'Lancia di servizio ACTV', 'motobarca_cassoni': 'Motobarca con cassoni',
    'lancione_scuola': 'Lancione passeggeri',
}

# ====================================================================== build
def build(out_parts_save, regs, start_id, cover_fn, deck_fn):
    """saves every model's meshes through out_parts_save(name, mesh) and returns the catalogue lines"""
    import boats as B
    lines = []; vid = start_id
    for md in MODELS:
        name = md['name']
        m, h, ex = md['fn']()
        out_parts_save('hull_' + name, m)
        lm, _, _ = md['fn'](lod=True); out_parts_save('hull_' + name + '_lod', lm)
        out_parts_save('cover_' + name, cover_fn(h, 0.2)); out_parts_save('deck_' + name, deck_fn(h))
        for k in range(md['count']):
            r = random.Random('%s-%d' % (name, k))
            lv = md['liveries'][k % len(md['liveries'])]
            A = (float(PLANKS), 0.42, 0.2, 0.09) if lv['A'] is None else (-1.0 - lv['gA'],) + tuple(lv['A'])
            Bp = (-1.0 - lv['gB'],) + tuple(lv['B'])
            C = (-1.2,) + tuple(lv['C']); D = (-1.3,) + tuple(lv['D']); E = (-1.1,) + tuple(lv['E']); F = (-1.15,) + tuple(lv['F'])
            parts = []; hp = 0; L2 = h.L / 2
            if md['prop'] == 'outboard' and md['hps'] and 'motor' in ex:
                hp = md['hps'][k % len(md['hps'])]
                mx, mz = ex['motor']
                cname = ('black', 'grey', 'white')[r.randint(0, 2)] if hp != 115 else 'black'
                tilt = 1.15 if r.random() < 0.3 else 0.0
                parts.append('ob_%g_%s@%.3f,%.3f,%.3f,0,%.3f' % (hp, cname, mx, 0, mz, tilt))
            elif md['prop'] == 'inboard':
                hp = {'taxi': 370, 'lancia': 260, 'mototopo': 220, 'barge': 150, 'topa': 40}.get(md['family'], 100)
            if md['family'] not in ('gondola',) and 'reg' in ex and md['prop'] != 'row':
                fr, rz = ex['reg']
                reg = 'reg_' + r.choice(regs).replace(' ', '_')
                da = h.section(fr + 0.04, 0.85); db = h.section(fr - 0.04, 0.85)
                run = math.atan2(da[1] - db[1], da[0] - db[0])
                y = max(h.section(fr + q * 0.04, t)[1] for q in (-1, 0, 1) for t in (0.75, 0.85, 0.95)) + 0.015
                for s in (1, -1): parts.append('%s@%.3f,%.3f,%.3f,%.4f,0' % (reg, fr * L2, s * y, rz, run if s > 0 else math.pi - run))
            if md['prop'] != 'row' and r.random() < 0.6:
                fc = r.choice(['fender_w', 'fender_b'])
                for fx in ((-0.4, 0.3) if h.L < 6.5 else (-0.5, 0.0, 0.45)):
                    parts.append('%s@%.3f,%.3f,%.3f,0,0' % (fc, fx * L2, h.section(fx, 1)[1] + 0.1, h.zs(fx)))
            c1, c2 = ex['cleats']
            for fx in (c1, c2):
                y0 = h.section(fx, 1)[1] * 0.85 + h.yoff(fx); z0 = h.zs(fx)
                need_l = h.B / 2 + 0.35 - y0 + 0.45; need_r = 1.15 - z0
                ln = min((0.8, 1.2, 1.6), key=lambda q: abs(q - need_l)); rs = min((0.3, 0.55, 0.8, 1.05), key=lambda q: abs(q - need_r))
                parts.append('line_%g_%g@%.3f,%.3f,%.3f,0,0' % (ln, rs, fx * L2, y0, z0))
            fmt = lambda a: '%g,%g,%g,%g' % a
            lines.append('%d %s/%s %.2f %.2f %s %s %g | %s | %s' % (vid, md['family'], name, h.L, h.B, md['material'], md['prop'], hp,
                         ' '.join(fmt(p) for p in (A, Bp, C, D, E, F)), ' '.join(parts)))
            vid += 1
    return lines
