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
CELLS = {}          # decal atlas cells (boats.decals), set before the models are built
GOLD = col(0.83, 0.62, 0.2, 0.95)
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
            # an open surface ends at u = 1; only a closed one wraps its last column back to u = 0 (an open one used
            # to, which drew long slivers from one end of every band, windscreen and canopy to the other)
            ue = (u1 % 1.0 if u1 < 1 else 0.0) if closed_u else u1
            ps = [P(u0 % 1.0 if closed_u else u0, v0), P(ue, v0), P(ue, v1), P(u0 % 1.0 if closed_u else u0, v1)]
            ns = [N(u0 % 1.0 if closed_u else u0, v0), N(ue, v0), N(ue, v1), N(u0 % 1.0 if closed_u else u0, v1)]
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
          roof_over=0.0, segs=40, n=5.0, pillars=(), lod=False, yoff=0.0, even=False, glass=None):
    """a cabin / wheelhouse: walls from z0 to z1 in bands [(z_top, attr)], the front raked back by `rake` per metre of
    height, the walls leaning in (`tumble`), a crowned roof (attr roof) overhanging by roof_over. pillars: u values
    where the glass bands are interrupted by a wall-coloured post."""
    segs = 12 if lod else segs
    H = z1 - z0
    # even=True: the segments are spread evenly by length round the outline (the superellipse's own parameter bunches
    # them at the corners and leaves the long sides one or two huge cells, too coarse for windows)
    warp = lambda u: u
    if even:
        import bisect
        a_, b_, c_, d_ = x0 + aft_rake * H * 0.5, x1 - rake * H * 0.5, hw0 * (1 - tumble * 0.5), hw1 * (1 - tumble * 0.5)
        K = 4000; acc = [0.0]; prev = outline(0.0, a_, b_, c_, d_, n)
        for i in range(1, K + 1):
            q = outline(i / K, a_, b_, c_, d_, n); acc.append(acc[-1] + math.dist(q, prev)); prev = q
        tot = acc[-1]
        def warp(u):
            t = (u % 1.0) * tot; i = min(max(bisect.bisect_left(acc, t), 1), K)
            return ((i - 1) + (t - acc[i - 1]) / max(acc[i] - acc[i - 1], 1e-9)) / K
    def ring(z, over=0.0):
        t = (z - z0) / H
        return (x0 + aft_rake * t * H - over, x1 - rake * t * H + over, hw0 * (1 - tumble * t) + over, hw1 * (1 - tumble * t) + over)
    zb = [z0] + [b[0] for b in bands]
    for k, (zt, at) in enumerate(bands):
        za = zb[k]
        def P(u, v, za=za, zt=zt):
            z = lerp(za, zt, v); a, b, c, d = ring(z)
            x, y = outline(warp(u), a, b, c, d, n); return (x, y + yoff, z)
        if glass is not None and at in (GLASS, DARKGLASS):
            # glass where glass(x, y) says so (at the cell's middle), the wall colour elsewhere
            def A(i, j, at=at, P=P):
                x, y, _ = P((i + 0.5) / segs, 0.5); return at if glass(x, y - yoff) else SA(0.7)
            surface(m, P, segs, 1, A)
        elif pillars and at in (GLASS, DARKGLASS):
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
            x, y = outline(warp(u), a, b, c, d, n); return (x, y + yoff, z1 + v * 0.05)
        surface(m, L, segs, 1, ra)
    zt = z1 + (0.05 if roof_over > 0 else 0.0)
    def R(u, v):
        x, y = outline(warp(u), a, b, c, d, n)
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

def hull_band(m, h, f0, f1, t0, t1, at, slant=0.0, nf=16, off=0.012):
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
            if n[1] < 0: n = mul(n, -1)                          # always outward (the bow and the bottom fooled it)
            return (x + n[0] * off, side * (y + n[1] * off + 0.004) + h.yoff(f), z + n[2] * off)
        # enough rows to follow the hull's curve across the girth (two rows' straight chords cut inside a round hull)
        surface(m, P, nf, max(2, int(abs(t1 - t0) * 16)), at, closed_u=False, flip=side < 0)

def lightbar(m, x, z, w, at=BLUE_LAMP, base=DARK):
    """a roof light bar: a black base and a long blue lens, a dome at each end"""
    m.box((x, 0, z + 0.05), (0.14, w / 2, 0.05), base)
    m.box((x, 0, z + 0.15), (0.11, w / 2 - 0.04, 0.06), at)
    for s in (-1, 1):
        dome(m, (x, s * (w / 2 - 0.1), z + 0.2), 0.1, 0.12, at)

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
        lv = liveries
        if lv is globals().get('WHITE_L'):                     # the white leisure boats: each model leads with a different livery
            k = sum(ord(c) for c in name) % len(lv); lv = lv[k:] + lv[:k]
        d = dict(name=name, family=family, fn=fn, material=material, prop=prop, hps=hps, liveries=lv, count=count, cover=cover)
        for i, o in enumerate(MODELS):
            if o['name'] == name: MODELS[i] = d; break          # a later version of the same model replaces it
        else: MODELS.append(d)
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
WHITE_L = [L((0.93, 0.93, 0.91), (0.1, 0.2, 0.45)), L((0.93, 0.93, 0.91), (0.6, 0.08, 0.06), F=(0.12, 0.2, 0.4)), L((0.12, 0.2, 0.38), (0.9, 0.9, 0.88)),
           L((0.93, 0.93, 0.91), (0.55, 0.57, 0.6), F=(0.5, 0.1, 0.08)), L((0.85, 0.82, 0.72), (0.15, 0.3, 0.25), F=(0.15, 0.3, 0.25)),
           L((0.62, 0.78, 0.86), (0.93, 0.93, 0.91)), L((0.1, 0.28, 0.2), (0.85, 0.82, 0.72), F=(0.85, 0.82, 0.72)), L((0.93, 0.93, 0.91), (0.05, 0.05, 0.05), F=(0.1, 0.1, 0.1)),
           L((0.88, 0.85, 0.78), (0.6, 0.08, 0.06), F=(0.6, 0.08, 0.06))]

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

# ====================================================================== round 2 (the critic's notes)
# the lettering on the service boats' sides: key, text, background (the livery there), text colour
LETTERING = [
    ('ambulanza', 'AMBULANZA', (0.72, 0.07, 0.03), (0.97, 0.97, 0.95)),
    ('polizia', 'POLIZIA', (0.92, 0.93, 0.94), (0.06, 0.16, 0.38)),
    ('polizia_locale', 'POLIZIA LOCALE', (0.1, 0.38, 0.25), (0.97, 0.97, 0.95)),
    ('carabinieri', 'CARABINIERI', (0.04, 0.07, 0.16), (0.97, 0.97, 0.95)),
    ('finanza', 'GUARDIA DI FINANZA', (0.48, 0.5, 0.52), (0.04, 0.12, 0.3)),
    ('pompieri', 'VIGILI DEL FUOCO', (0.72, 0.05, 0.04), (0.97, 0.97, 0.95)),
    ('costiera', 'GUARDIA COSTIERA', (0.94, 0.94, 0.93), (0.05, 0.15, 0.4)),
    ('poste', 'POSTE ITALIANE', (0.98, 0.82, 0.05), (0.05, 0.2, 0.55)),
    ('veritas', 'VERITAS', (0.92, 0.92, 0.9), (0.05, 0.5, 0.25)),
    ('taxi', 'TAXI', (0.98, 0.82, 0.08), (0.05, 0.05, 0.05)),
    ('hotel', 'HOTEL DANIELI', (0.9, 0.88, 0.82), (0.12, 0.2, 0.42)),
    ('frigo', 'TRASPORTI REFRIGERATI', (0.95, 0.95, 0.94), (0.1, 0.35, 0.6)),
    # the water ambulance's emergency number on its orange band, and the blue Star of Life on white (drawn as an emblem)
    ('118', '118', (0.95, 0.68, 0.02), (0.72, 0.07, 0.03)),
    ('suem', '#SUEM', (0.95, 0.68, 0.02), (0.02, 0.02, 0.02)),         # red/yellow chequers and SUEM (drawn specially)
    ('chk', '#', (0.72, 0.07, 0.03), (0.97, 0.97, 0.95)),              # red/white chequer strip (drawn specially)
]

def hull_text(m, h, key, fc, t0, t1, length):
    """lettering on both sides of the hull, centred on station fc, between girth t0..t1, `length` metres long; it follows
    the hull's curve and reads from the outside on both sides"""
    cell = CELLS.get(('txt', key))
    if not cell: return
    u0, v0, u1, v1 = cell
    df = length / (h.L / 2) / 2
    nf = 10
    for side in (1, -1):
        def P(u, v):
            f = fc - df + 2 * df * u; t = lerp(t0, t1, v)
            x, y, z = h.section(f, t); e = 1e-3
            a = h.section(min(f + e, 1), t); b = h.section(max(f - e, -1), t); c = h.section(f, min(t + e, 1)); d = h.section(f, max(t - e, 0))
            n = norm(cross(sub(c, d), sub(a, b)))
            if n[1] < 0: n = mul(n, -1)
            return (x + n[0] * 0.018, side * (y + n[1] * 0.018 + 0.004) + h.yoff(f), z + n[2] * 0.018), (n[0], side * n[1], n[2])
        for i in range(nf):
            for j in range(1):
                ua, ub = i / nf, (i + 1) / nf
                pts = [P(ua, 0), P(ub, 0), P(ub, 1), P(ua, 1)]
                # the text runs bow -> stern on the port side (+y), stern -> bow on starboard, seen from outside
                tu = (lambda u: u1 - (u1 - u0) * u) if side > 0 else (lambda u: u0 + (u1 - u0) * u)
                uvs = [(tu(ua), v1), (tu(ub), v1), (tu(ub), v0), (tu(ua), v0)]
                order = (0, 1, 2, 0, 2, 3) if side < 0 else (0, 2, 1, 0, 3, 2)
                for k in order: m.vert(pts[k][0], pts[k][1], uvs[k], (300.0, 1.0, 1.0, 1.0))

def cabin_text(m, key, x0, x1, y, z0, z1):
    """lettering on a flat cabin side at |y| (both sides)"""
    cell = CELLS.get(('txt', key))
    if not cell: return
    u0, v0, u1, v1 = cell
    for s in (1, -1):
        yy = s * (y + 0.006)
        pts = [(x0, yy, z0), (x1, yy, z0), (x1, yy, z1), (x0, yy, z1)]
        tu = (lambda u: u1 - (u1 - u0) * u) if s > 0 else (lambda u: u0 + (u1 - u0) * u)
        uvs = [(tu(0), v1), (tu(1), v1), (tu(1), v0), (tu(0), v0)]
        order = (0, 2, 1, 0, 3, 2) if s > 0 else (0, 1, 2, 0, 2, 3)
        for k in order: m.vert(pts[k], (0, s, 0), uvs[k], (300.0, 1.0, 1.0, 1.0))

def forcola(m, x, y, z, side, h_=0.42, at=wood(0.42, 0.3, 0.17)):
    """a forcola: the carved walnut oarlock, an S-shaped plank standing on the gunwale (side +1/-1: which side)"""
    pr = [(-0.07, 0.0), (0.07, 0.0), (0.06, 0.12), (0.1, 0.22), (0.06, 0.3), (0.09, h_ - 0.04), (0.04, h_), (-0.02, h_ - 0.02),
          (0.0, 0.34), (-0.06, 0.26), (-0.02, 0.18), (-0.08, 0.08)]
    poly = [(x + px, z + pz) for px, pz in pr]
    m.plate(poly, -0.025, 0.025, at, y=y)

def drum_on_frame(m, x, z, tilt=0.26, at=col(0.9, 0.5, 0.05, 0.4)):
    """a concrete mixer: the drum tilted up at the front on a cradle, the chute, the water tank"""
    ct, st = math.cos(tilt), math.sin(tilt)
    def P(u, v):
        th = 2 * math.pi * u; ax = lerp(-1.7, 1.7, v)
        r = 0.18 + 0.85 * math.sin(math.pi * (0.12 + 0.78 * v)) ** 0.8
        lx, ly, lz = ax, r * math.cos(th), r * math.sin(th)
        return (x + lx * ct - lz * st, ly, z + 1.2 + lx * st + lz * ct)
    surface(m, P, 20, 10, at)
    for k in range(7):                              # the spiral weld lines
        pass
    for xx in (-1.2, 0.0, 1.2):
        m.box((x + xx, 0, z + 0.25 + 0.3 * (xx + 1.2) / 2.4 * st * 2), (0.08, 0.8, 0.28 + 0.3 * (xx + 1.2) / 2.4 * st * 2), DARK)
    m.box((x, 0, z + 0.05), (1.6, 0.85, 0.05), DARK)
    m.cyl((x - 1.9, 0, z + 0.85), (x - 2.7, 0, z + 0.3), 0.14, col(0.6, 0.6, 0.6, 0.5), segs=8)       # chute
    m.cyl((x + 1.2, 0.9, z + 0.6), (x + 1.2, 0.9, z + 1.6), 0.35, col(0.85, 0.85, 0.82, 0.4), segs=12)  # water tank

def wheelhouse(m, x, y, w, l, z, h_, at, roof=None, lod=False, n=8.0):
    house(m, x - l / 2, x + l / 2, w / 2, w / 2, z, z + h_, [(z + h_ * 0.5, at), (z + h_ * 0.88, GLASS), (z + h_, at)], rake=0.05, tumble=0.0,
          n=n, roof=roof or SC(0.4), roof_over=0.06, pillars=(0.0, 0.25, 0.5, 0.75), lod=lod, yoff=y)

# ---------------------------------------------------------------- service boats, each its own
YELLOW_AMB = (0.95, 0.68, 0.02); RED_AMB = (0.72, 0.07, 0.03)
class RakedHull(Hull):
    """a fast launch's hull: the keel sweeps up over the forward third into a straight, raked stem (the standard hull
    turns up late, in a short hook)"""
    def zk(self, f):
        z = -self.T * (1 - 0.15 * abs(f) ** 2)
        if f > 0: z = lerp(z, self.zs(f) * 0.62, sstep(0.25, 1.0, f) ** 1.1)
        return z
    def section(self, f, t):
        """forward, the bottom of the V narrows into a knife-edge stem while the topsides flare out to a full,
        rounded deck line (scaling the whole section evenly made the bow a cone, like a sharpened pencil)"""
        x, y, z = Hull.section(self, f, t)
        if f > 0.3:
            kf = lerp(1.0, 0.5, sstep(0.3, 1.0, f))                    # how much narrower the bottom gets
            y *= lerp(kf, 1.0, sstep(0.0, 1.0, t))
        return (x, y, z)
@model('idroambulanza', 'taxi', 'plastic', 'inboard', [], [L(YELLOW_AMB, RED_AMB, C=(0.9, 0.9, 0.88), D=(0.06, 0.06, 0.07), E=(0.88, 0.87, 0.82), F=(0.15, 0.16, 0.18), gA=0.7)], count=3)
def idroambulanza(lod=False):
    """Venice's SUEM 118 water ambulance as it runs the Grand Canal: a fast deep-V hull painted yellow, a red band under
    the sheer with AMBULANZA in white and a red/white chequer strip at the bow; a white foredeck and an open pilot
    station forward under a white canvas hood with a wrap-round windscreen; aft, the boxy yellow patient cabin with
    a sliding side door, small windows, the red chequers and SUEM on its sides, a radar bar and an Italian flag."""
    h = RakedHull(9.8, 2.6, 0.72, 0.5, 'v', ('point', 'transom'), (0.13, 0.02), sw=0.8, fine=2.6)
    # slot B: the red band under the sheer - painted on the hull cells in the light model, a smooth band in the full one
    m = hull_only(h, lod, stripe=(-0.3, 0.06) if lod else None)
    L2 = h.L / 2
    foredeck(m, h, 0.46, SC(0.5), camber=0.035)
    zf = 0.42                                                      # cockpit and cabin floor
    # the pilot station: wrap-round windscreen and the white canvas hood over it, open at the back
    sx = 2.2; sz = h.zs(sx / L2) + 0.02; sh = 0.46
    shw = h.hb(sx / L2) - 0.1                                     # the windscreen stands inside the gunwale
    screen(m, sx, shw, sz, sh, rake=0.55, wrap=0.75, at=GLASS, frame=STAINLESS, segs=16)
    zb = sz + sh; hx0, hx1 = 0.35, sx - 0.55 * sh - 0.02; hw_ = shw - 0.06; hh = 0.46
    def hood(u, v):
        th = math.pi * u; y = hw_ * math.cos(th)
        z = zb + hh * math.sin(th) ** 0.55 * min(1.0, v / 0.28) ** 0.6       # the front comes down onto the windscreen
        # the front follows the windscreen's top rail back round the sides; the back edge sags a little at the sides
        x = lerp(hx1 - 0.75 * math.cos(th) ** 2, hx0, v) - 0.08 * v * v * (1 - math.sin(th))
        return (x, y, z)
    surface(m, hood, 18 if not lod else 6, 8 if not lod else 2, SE(0.1), closed_u=False)
    # the patient cabin aft: a yellow box with rounded corners, a crowned roof, glass only where the windows are
    X0, X1, Z0, Z1 = -3.95, -0.25, zf - 0.06, 1.86
    def glass(x, y):
        if x > X1 - 0.12: return 0.12 < abs(y) < 0.78                                    # two windows facing forward
        if x < X0 + 0.1: return 0.1 < abs(y) < 0.62                                      # the back doors' windows
        return -1.95 <= x <= -1.45 or -1.15 <= x <= -0.55                                # side window, door window
    house(m, X0, X1, 1.08, 1.08, Z0, Z1, [(1.3, SA(0.7)), (1.62, DARKGLASS), (Z1, SA(0.7))], rake=0.08, aft_rake=-0.06,
          tumble=0.05, crown=0.05, roof=SA(0.7), roof_over=0.03, segs=96, n=6.0, even=True, glass=glass, lod=lod)
    if lod: return m, h, {}
    def wall_y(x, z):
        t = (z - Z0) / (Z1 - Z0); a = X0 - 0.06 * t * (Z1 - Z0); b = X1 - 0.08 * t * (Z1 - Z0); c = 1.08 * (1 - 0.05 * t); d = c
        best = None
        for i in range(400):
            q = outline(i / 800, a, b, c, d, 6.0)
            if q[1] > 0 and (best is None or abs(q[0] - x) < abs(best[0] - x)): best = q
        return best[1]
    def side_box(x, z, hx, hz, at, out=0.012, th=0.008):
        for sg in (1, -1): m.box((x, sg * (wall_y(x, z) + out), z), (hx, th, hz), at)
    # the sliding side door at the front of the cabin: seams, handle, runner
    for xx in (-1.25, -0.42): side_box(xx, 1.2, 0.012, 0.6, DARK)
    side_box(-0.835, 1.8, 0.42, 0.012, DARK)
    side_box(-0.9, 1.83, 0.65, 0.012, STAINLESS, out=0.025, th=0.012)
    side_box(-0.55, 1.18, 0.05, 0.015, BLACK, out=0.03, th=0.015)
    # the red chequers with SUEM, and 118 towards the stern
    cabin_text(m, 'suem', -3.6, -2.05, wall_y(-2.8, 1.12) + 0.012, 0.92, 1.3)
    cabin_text(m, '118', -3.75, -3.47, wall_y(-3.6, 1.5) + 0.012, 1.38, 1.56)
    # the back doors: the split and handles
    m.box((X0 - 0.07, 0, 1.12), (0.01, 0.01, 0.66), DARK)
    for sg in (1, -1): m.cyl((X0 - 0.1, sg * 0.1, 1.1), (X0 - 0.1, sg * 0.1, 1.3), 0.014, STAINLESS, segs=6)
    # the stern: an aft deck behind the cabin with a low rail round it, the red band and the rubbing strake carried
    # round the transom, a moulded bathing platform below it with a ladder, exhaust outlets, cleats and the flag
    floor(m, h, zf + 0.02, -0.995, (X0 - 0.05) / L2, SC(0.3))
    tx, ty, tz_ = h.section(-1.0, 1)
    rpts = [(X0 - 0.05, ty - 0.08, tz_ + 0.04), (tx + 0.25, ty - 0.1, tz_ + 0.04), (tx + 0.06, (ty - 0.1) * 0.55, tz_ + 0.04),
            (tx + 0.06, -(ty - 0.1) * 0.55, tz_ + 0.04), (tx + 0.25, -(ty - 0.1), tz_ + 0.04), (X0 - 0.05, -(ty - 0.08), tz_ + 0.04)]
    rail(m, rpts, 0.42, r=0.015, every=0.6)
    def transom_y(z):
        """half width of the transom at height z (the hull section at the stern)"""
        best = 0.0
        for k in range(60):
            p = h.section(-1.0, k / 59)
            if p[2] <= z: best = p[1]
        return best
    zb0, zb1 = h.zs(-1.0) - 0.3, h.zs(-1.0) - 0.025
    for za, zc, at in ((zb0, zb1, SB(0.7)), (zb0 - 0.04, zb0, BLACK)):
        ya, yc = transom_y(za), transom_y(zc)
        m.quad((tx - 0.012, -ya, za), (tx - 0.012, ya, za), (tx - 0.012, yc, zc), (tx - 0.012, -yc, zc), at)
    m.tube([(tx + 0.25, ty + 0.03, tz_ - 0.04), (tx - 0.02, ty * 0.9, tz_ - 0.04), (tx - 0.04, 0, tz_ - 0.04),
            (tx - 0.02, -ty * 0.9, tz_ - 0.04), (tx + 0.25, -ty - 0.03, tz_ - 0.04)], 0.05, RUBBER, segs=6)
    pz = 0.12; pw = transom_y(pz) + 0.02                           # the bathing platform, just above the water
    def plat(u, v):
        th = math.pi * (u - 0.5); y = pw * math.sin(th); x = tx - 0.02 - 0.45 * math.cos(th) ** 0.4
        return (lerp(tx - 0.02, x, v), y, pz)
    surface(m, plat, 16, 2, SC(0.4), closed_u=False)
    def plat_edge(u, v):
        x, y, _ = plat(u, 1.0); return (x, y, pz - 0.12 * v)
    surface(m, plat_edge, 16, 1, SA(0.7), closed_u=False)
    for sg in (1, -1):
        m.cyl((tx - 0.3, sg * 0.25, pz), (tx - 0.05, sg * 0.25, tz_ + 0.02), 0.014, STAINLESS, segs=5)    # ladder rails
    for k in range(3): m.cyl((tx - 0.28 + k * 0.08, -0.25, pz + 0.12 + k * 0.17), (tx - 0.28 + k * 0.08, 0.25, pz + 0.12 + k * 0.17), 0.012, STAINLESS, segs=5)
    for sg in (1, -1):
        m.cyl((tx + 0.03, sg * 0.55, 0.36), (tx - 0.03, sg * 0.55, 0.36), 0.07, BLACK, segs=10)         # exhausts
        m.box((tx + 0.35, sg * (ty - 0.08), tz_ + 0.04), (0.08, 0.015, 0.02), STAINLESS)               # cleats
    fx, fy = tx + 0.15, -(ty - 0.12); fz = tz_ + 0.04
    m.cyl((fx, fy, fz), (fx, fy, fz + 1.0), 0.012, STAINLESS, segs=5)
    for k, c in enumerate(((0.05, 0.45, 0.15), (0.95, 0.95, 0.93), (0.75, 0.06, 0.05))):
        xa = fx - 0.02 - 0.14 * k
        m.quad((xa, fy, fz + 0.97), (xa - 0.14, fy, fz + 0.97), (xa - 0.14, fy, fz + 0.75), (xa, fy, fz + 0.75), col(*c, 0.05))
    # roof: blue lights front and back, the open-array radar on its post, a white dome, antennas, a grab rail
    lightbar(m, X1 - 0.35, Z1 + 0.03, 1.0)
    for sg in (1, -1): dome(m, (X0 + 0.25, sg * 0.85, Z1 + 0.04), 0.08, 0.1, BLUE_LAMP)
    m.cyl((X0 + 0.45, 0, Z1 + 0.03), (X0 + 0.45, 0, Z1 + 0.32), 0.07, col(0.92, 0.92, 0.9, 0.5), segs=10)
    m.box((X0 + 0.45, 0, Z1 + 0.37), (0.08, 0.6, 0.05), col(0.95, 0.95, 0.93, 0.5))
    m.cyl((X0 + 1.1, 0.55, Z1 + 0.03), (X0 + 1.1, 0.55, Z1 + 0.13), 0.12, col(0.95, 0.95, 0.93, 0.5), segs=10)
    dome(m, (X0 + 1.1, 0.55, Z1 + 0.13), 0.12, 0.08, col(0.95, 0.95, 0.93, 0.5), segs=10)
    for yy in (-0.6, -0.3): m.cyl((X0 + 0.9, yy, Z1 + 0.03), (X0 + 0.85, yy, Z1 + 0.9), 0.008, BLACK, segs=4)
    for sg in (1, -1): rail(m, [(x, sg * 0.85, Z1 + 0.04) for x in (-3.4, -2.2, -1.0)], 0.06, r=0.012, every=1.3)
    # the pilot station: helm, two seats, a hand rail along the back of the hood
    floor(m, h, zf, X1 / L2, (sx - 0.3) / L2, SC(0.3))
    helm(m, 1.55, zf, w=0.75, h=0.62)
    for yy in (-0.45, 0.45):
        m.box((0.95, yy, zf + 0.3), (0.25, 0.22, 0.3), SF(0.2)); m.box((0.72, yy, zf + 0.75), (0.04, 0.22, 0.22), SF(0.2))
    m.cyl((hx0, -hw_, zb - 0.05), (hx0, hw_, zb - 0.05), 0.015, STAINLESS, segs=5)
    for sg in (1, -1): m.cyl((hx0, sg * hw_, zb - 0.05), (hx0 + 0.05, sg * hw_ * 1.02, sz - 0.05), 0.015, STAINLESS, segs=5)
    # bow: a cleat, the stem plate and blue flashers in the hull sides
    bx, _, bz = h.section(0.97, 1)
    m.box((bx - 0.1, 0, bz + 0.02), (0.12, 0.04, 0.012), STAINLESS)
    m.box((bx - 0.9, 0, bz - 0.02), (0.09, 0.02, 0.025), STAINLESS)
    for sg in (1, -1):
        x, y, z = h.section(0.55, 0.97); m.box((x, sg * (y + 0.012), z), (0.08, 0.01, 0.03), BLUE_LAMP)
    # the livery: a thin black line under the red band, the white AMBULANZA, the chequers at the bow
    def tz(f, dz):
        zt = h.zs(f) + dz; lo, hi = 0.42, 1.0
        for _ in range(30):
            mid = (lo + hi) / 2
            if h.section(f, mid)[2] < zt: lo = mid
            else: hi = mid
        return (lo + hi) / 2
    hull_band(m, h, -0.995, 0.96, tz(0.0, -0.3), 0.95, SB(0.7), nf=40)
    hull_band(m, h, -0.995, 0.97, tz(0.0, -0.34), tz(0.0, -0.3), BLACK, nf=40)
    hull_text(m, h, 'ambulanza', -0.12, tz(0.0, -0.26), tz(0.0, -0.04), 2.9)
    hull_text(m, h, 'chk', 0.62, tz(0.62, -0.24), tz(0.62, -0.06), 1.3)
    rubrail(m, h, RUBBER, r=0.05, dz=-0.04)
    return m, h, {'reg': (-0.8, 0.46), 'cleats': (0.8, -0.8)}

@model('polizia_locale', 'lancia', 'plastic', 'inboard', [], [L((0.92, 0.93, 0.94), (0.1, 0.38, 0.25), D=(0.05, 0.08, 0.15))], count=3)
def polizia_locale(lod=False):
    """Polizia Locale (vigili urbani): a smaller, open launch with a short console cabin forward, a wide green band"""
    h = std_v(8.4, 2.55, 0.9, 0.42)
    m = hull_only(h, lod); foredeck(m, h, 0.5, SA(0.7))
    house(m, 0.0, 1.9, 0.95, 0.82, 0.85, 2.0, [(1.25, SA(0.7)), (1.8, DARKGLASS), (2.0, SA(0.7))], rake=0.7, tumble=0.1, roof=col(0.1, 0.38, 0.25, 0.6), roof_over=0.04, pillars=(0.0, 0.3, 0.5, 0.7), lod=lod)
    if lod: return m, h, {}
    lightbar(m, 0.6, 2.1, 1.4)
    hull_band(m, h, -0.97, 0.85, 0.5, 0.8, col(0.1, 0.38, 0.25, 0.6))
    hull_band(m, h, -0.97, 0.85, 0.8, 0.86, col(0.95, 0.78, 0.1, 0.6))
    hull_text(m, h, 'polizia_locale', -0.35, 0.53, 0.77, 3.2)
    floor(m, h, 0.3, -0.95, 0.0, SC(0.15))
    m.box((-2.0, 0, 0.6), (0.3, 0.95, 0.15), SF()); m.box((-1.0, 0, 0.6), (0.3, 0.95, 0.15), SF())
    for s in (1, -1): rail(m, sheer_pts(h, -0.95, -0.05, s, 6, dz=0.03), 0.4)
    rubrail(m, h, RUBBER, r=0.05, dz=-0.05)
    return m, h, {'reg': (0.7, 0.55), 'cleats': (0.8, -0.85)}

@model('polizia', 'taxi', 'plastic', 'inboard', [], [L((0.06, 0.16, 0.38), (0.92, 0.93, 0.94), D=(0.04, 0.05, 0.08), gA=0.75)], count=3)
def polizia(lod=False):
    """Polizia di Stato: dark blue hull, a white band with POLIZIA, a raised pilot house with a radar arch"""
    h = std_v(10.2, 2.7, 1.0, 0.5, rise=(0.32, 0.04))
    m = hull_only(h, lod); foredeck(m, h, 0.35, SA(0.75))
    house(m, -1.4, 2.0, 1.05, 0.85, 0.95, 2.25, [(1.35, col(0.92, 0.93, 0.94, 0.6)), (2.05, DARKGLASS), (2.25, col(0.92, 0.93, 0.94, 0.6))], rake=0.6, roof=col(0.92, 0.93, 0.94, 0.5), roof_over=0.06, pillars=(0.0, 0.25, 0.5, 0.75), lod=lod)
    if lod: return m, h, {}
    lightbar(m, 0.7, 2.35, 1.7)
    for s in (1, -1): m.cyl((-1.2, s * 1.0, 1.0), (-1.35, s * 0.95, 2.75), 0.04, STAINLESS, segs=6)
    m.cyl((-1.35, -0.95, 2.75), (-1.35, 0.95, 2.75), 0.04, STAINLESS, segs=6)
    dome(m, (-1.35, 0, 2.78), 0.25, 0.12, col(0.92, 0.92, 0.9, 0.5), segs=14)
    hull_band(m, h, -0.97, 0.88, 0.58, 0.8, col(0.92, 0.93, 0.94, 0.6))
    hull_text(m, h, 'polizia', -0.15, 0.6, 0.78, 2.6)
    floor(m, h, 0.5, -0.95, -0.28, SC(0.2)); rubrail(m, h, RUBBER, r=0.06, dz=-0.06)
    for s in (1, -1): rail(m, sheer_pts(h, 0.4, 0.95, s, 6, dz=0.04), 0.45)
    return m, h, {'reg': (0.7, 0.6), 'cleats': (0.8, -0.85)}

@model('carabinieri', 'taxi', 'plastic', 'inboard', [], [L((0.04, 0.07, 0.16), (0.65, 0.05, 0.05), D=(0.03, 0.03, 0.05), gA=0.75)], count=3)
def carabinieri(lod=False):
    """Carabinieri: very dark blue, the red stripe, CARABINIERI, a long low cabin and an aft deck with a searchlight"""
    h = std_v(11.2, 2.8, 1.05, 0.5, rise=(0.33, 0.05))
    m = hull_only(h, lod); foredeck(m, h, 0.3, SA(0.75))
    house(m, -2.6, 2.6, 1.15, 0.9, 1.0, 2.15, [(1.45, SA(0.75)), (1.95, DARKGLASS), (2.15, SA(0.75))], rake=0.8, tumble=0.12, roof=SA(0.75), roof_over=0.05, pillars=(0.0, 0.17, 0.33, 0.5, 0.67, 0.83), lod=lod)
    if lod: return m, h, {}
    lightbar(m, 1.6, 2.25, 1.6); searchlight(m, -3.8, 0.0, 1.05)
    mast(m, -1.8, 2.2, 1.1)
    hull_band(m, h, -0.97, 0.9, 0.72, 0.79, col(0.65, 0.05, 0.05, 0.6))
    hull_text(m, h, 'carabinieri', -0.1, 0.5, 0.69, 3.3)
    floor(m, h, 0.5, -0.95, -0.46, SC(0.2)); rubrail(m, h, RUBBER, r=0.06, dz=-0.06)
    return m, h, {'reg': (0.75, 0.6), 'cleats': (0.8, -0.85)}

@model('guardia_finanza', 'taxi', 'plastic', 'inboard', [], [L((0.48, 0.5, 0.52), (0.95, 0.75, 0.05), D=(0.08, 0.08, 0.1), gA=0.5)], count=3)
def guardia_finanza(lod=False):
    """Guardia di Finanza: grey, the yellow and green diagonal at the bow, a tall pilot house aft of a long foredeck"""
    h = std_v(12.0, 2.9, 1.15, 0.55, rise=(0.4, 0.05), fine=2.6)
    m = hull_only(h, lod); foredeck(m, h, 0.1, SA(0.5))
    house(m, -2.6, 0.6, 1.15, 1.0, 1.1, 2.7, [(1.7, SA(0.5)), (2.45, DARKGLASS), (2.7, SA(0.5))], rake=0.35, tumble=0.06, roof=SA(0.5), roof_over=0.08, pillars=(0.0, 0.2, 0.3, 0.5, 0.7, 0.8), lod=lod)
    if lod: return m, h, {}
    lightbar(m, -0.3, 2.82, 1.8); mast(m, -1.8, 2.8, 1.3)
    hull_band(m, h, 0.35, 0.47, 0.25, 0.98, col(0.95, 0.75, 0.05, 0.6), slant=-0.4, nf=6)
    hull_band(m, h, 0.5, 0.58, 0.25, 0.98, col(0.1, 0.45, 0.2, 0.6), slant=-0.4, nf=4)
    hull_text(m, h, 'finanza', -0.3, 0.62, 0.8, 4.0)
    floor(m, h, 0.55, -0.95, -0.45, SC(0.2)); rubrail(m, h, RUBBER, r=0.06, dz=-0.06)
    for s in (1, -1): rail(m, sheer_pts(h, 0.15, 0.95, s, 8, dz=0.04), 0.5)
    return m, h, {'reg': (0.82, 0.7), 'cleats': (0.8, -0.85)}

@model('vigili_fuoco', 'taxi', 'plastic', 'inboard', [], [L((0.72, 0.05, 0.04), (0.92, 0.92, 0.9), D=(0.05, 0.05, 0.05), gA=0.7)], count=3)
def vigili_fuoco(lod=False):
    """Vigili del Fuoco: red, the cabin aft, an open foredeck with a big water monitor on a raised platform, hose reels"""
    h = std_v(12.5, 3.0, 1.1, 0.55, rise=(0.35, 0.05))
    m = hull_only(h, lod); foredeck(m, h, 0.75, SA(0.7))
    house(m, -4.6, -0.6, 1.2, 1.15, 1.0, 2.45, [(1.6, SA(0.7)), (2.25, DARKGLASS), (2.45, SA(0.7))], rake=0.4, roof=col(0.92, 0.92, 0.9, 0.5), roof_over=0.06, pillars=(0.0, 0.17, 0.33, 0.5, 0.67, 0.83), lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.75, -0.12, 0.75, col(0.3, 0.3, 0.32, 0.2))
    # the monitor: a platform, a column, the swivelling barrel with its brass nozzle
    m.cyl((2.2, 0, 0.75), (2.2, 0, 1.35), 0.35, col(0.85, 0.85, 0.85, 0.6), segs=12)
    m.box((2.2, 0, 1.4), (0.45, 0.45, 0.05), DARK)
    m.cyl((2.2, 0, 1.45), (2.2, 0, 1.95), 0.11, RED, segs=10)
    m.cyl((2.2, 0, 1.95), (3.2, 0, 2.3), 0.09, RED, segs=10)
    m.cyl((3.2, 0, 2.3), (3.55, 0, 2.42), 0.12, BRASS, segs=10)
    for s in (1, -1):
        m.cyl((0.6, s * 0.75, 1.15), (0.6, s * 0.45, 1.15), 0.38, RED, segs=14)        # hose reels
        m.cyl((0.6, s * 0.78, 1.15), (0.6, s * 0.42, 1.15), 0.12, col(0.85, 0.85, 0.85, 0.6), segs=10)
    lightbar(m, -1.1, 2.55, 1.9); lightbar(m, -4.1, 2.55, 1.5)
    hull_band(m, h, -0.97, 0.88, 0.78, 0.86, col(0.92, 0.92, 0.9, 0.6))
    hull_text(m, h, 'pompieri', -0.3, 0.55, 0.74, 4.2)
    rubrail(m, h, RUBBER, r=0.06, dz=-0.06)
    for s in (1, -1): rail(m, sheer_pts(h, -0.05, 0.95, s, 8, dz=0.04), 0.5)
    return m, h, {'reg': (0.8, 0.7), 'cleats': (0.8, -0.85)}

@model('guardia_costiera', 'taxi', 'plastic', 'inboard', [], [L((0.94, 0.94, 0.93), (0.85, 0.12, 0.05), D=(0.06, 0.06, 0.08))], count=3)
def guardia_costiera(lod=False):
    """Guardia Costiera: white, the broad red diagonal band with the tricolour at the bow, GUARDIA COSTIERA, an
    orange-roofed pilot house and a radar arch"""
    h = std_v(10.8, 2.85, 1.05, 0.5)
    m = hull_only(h, lod); foredeck(m, h, 0.3, SA(0.7))
    house(m, -1.9, 1.6, 1.15, 0.95, 1.0, 2.3, [(1.45, SA(0.7)), (2.1, DARKGLASS), (2.3, SA(0.7))], rake=0.55, roof=col(0.95, 0.45, 0.08, 0.5), roof_over=0.06, pillars=(0.0, 0.25, 0.5, 0.75), lod=lod)
    if lod: return m, h, {}
    lightbar(m, 0.9, 2.4, 1.6)
    for s in (1, -1): m.cyl((-1.6, s * 1.05, 1.05), (-1.8, s * 1.0, 2.9), 0.045, STAINLESS, segs=6)
    m.cyl((-1.8, -1.0, 2.9), (-1.8, 1.0, 2.9), 0.045, STAINLESS, segs=6)
    m.box((-1.8, 0, 2.97), (0.08, 0.6, 0.04), col(0.92, 0.92, 0.9, 0.5))
    hull_band(m, h, 0.3, 0.52, 0.12, 0.98, col(0.85, 0.12, 0.05, 0.6), slant=-0.35, nf=8)
    for k, c in enumerate([(0.1, 0.5, 0.2), (0.95, 0.95, 0.93), (0.8, 0.08, 0.06)]):
        f0 = 0.55 + k * 0.035
        hull_band(m, h, f0, f0 + 0.03, 0.12, 0.98, col(*c, 0.6), slant=-0.35, nf=2)
    hull_text(m, h, 'costiera', -0.3, 0.58, 0.78, 3.8)
    floor(m, h, 0.5, -0.95, -0.36, SC(0.2)); rubrail(m, h, RUBBER, r=0.06, dz=-0.06)
    return m, h, {'reg': (0.85, 0.65), 'cleats': (0.8, -0.85)}

@model('funebre', 'taxi', 'wood', 'inboard', [], [L((0.03, 0.03, 0.035), (0.83, 0.62, 0.2), D=(0.02, 0.02, 0.02), gA=0.9, gB=0.9)], count=2)
def funebre(lod=False):
    """the funeral launch: black, an enclosed cabin with gilded carving at the corners, gold fringe and a gold cross on
    the roof; the bier aft under a black canopy with gold fringe"""
    h = std_v(10.0, 2.5, 0.95, 0.45, rise=(0.32, 0.06))
    m = hull_only(h, lod); foredeck(m, h, 0.4, SA(0.9))
    house(m, -0.2, 2.6, 0.95, 0.85, 0.9, 1.95, [(1.2, SA(0.9)), (1.26, GOLD), (1.75, DARKGLASS), (1.81, GOLD), (1.95, SA(0.9))], rake=0.35, roof=SA(0.9), roof_over=0.05, pillars=(0.0, 0.25, 0.5, 0.75), lod=lod)
    if lod: return m, h, {}
    m.box((1.2, 0, 2.15), (0.03, 0.03, 0.18), GOLD); m.box((1.2, 0, 2.22), (0.03, 0.12, 0.03), GOLD)          # the cross
    for x in (-0.2, 2.45):
        for s in (1, -1): dome(m, (x, s * 0.9, 1.95), 0.08, 0.2, GOLD, segs=8)                                  # gilded finials
    # the bier aft: a draped platform under a black canopy fringed in gold
    m.box((-2.6, 0, 1.0), (1.1, 0.6, 0.12), SA(0.9)); m.box((-2.6, 0, 1.14), (1.12, 0.62, 0.025), GOLD)
    canopy(m, -3.9, -1.2, 0.95, 0.95, 1.1, SA(0.6), GOLD)
    m.box((-2.55, 0.0, 2.04), (1.35, 0.96, 0.04), GOLD)
    for s in (1, -1): rail(m, sheer_pts(h, -0.95, 0.9, s, 12, dz=0.02), 0.18, GOLD, r=0.012)
    hull_band(m, h, -0.97, 0.9, 0.86, 0.9, GOLD)
    return m, h, {'reg': (0.7, 0.7), 'cleats': (0.8, -0.85)}

# ---------------------------------------------------------------- work boats that failed
@model('frigo', 'mototopo', 'wood', 'inboard', [], [L((0.9, 0.9, 0.88), (0.1, 0.35, 0.6))], count=2)
def frigo(lod=False):
    def cargo(m, h):
        x0, x1, w = -2.3, 2.9, 1.15
        m.box(((x0 + x1) / 2, 0, 1.45), ((x1 - x0) / 2, w, 1.0), col(0.95, 0.95, 0.94, 0.5))
        for k in range(14):                                                    # the ribbed panels
            x = x0 + 0.2 + k * (x1 - x0 - 0.4) / 13
            for s in (1, -1): m.box((x, s * (w + 0.01), 1.45), (0.02, 0.01, 0.95), col(0.85, 0.86, 0.86, 0.5))
        m.box((x1 + 0.12, 0, 2.05), (0.12, 0.8, 0.35), col(0.88, 0.88, 0.86, 0.5))      # the fridge unit, its grille
        for k in range(6): m.box((x1 + 0.25, 0, 1.8 + k * 0.09), (0.005, 0.7, 0.02), DARK)
        cabin_text(m, 'frigo', x0 + 0.3, x1 - 0.3, w + 0.012, 1.55, 2.1)
        m.box((x0 - 0.01, 0, 1.4), (0.01, 1.0, 0.85), STAINLESS); m.box((x0 - 0.02, 0, 1.4), (0.01, 0.01, 0.85), DARK)
    m, h = topo_hull(12.0, 3.1, lod, cargo=cargo)
    return m, h, {'reg': (0.6, 0.6), 'cleats': (0.85, -0.9)}

@model('poste', 'mototopo', 'wood', 'inboard', [], [L((0.98, 0.82, 0.05), (0.05, 0.2, 0.55), D=(0.08, 0.08, 0.1))], count=2)
def poste(lod=False):
    def cargo(m, h):
        m.box((0.2, 0, 1.35), (2.4, 1.1, 0.9), YELLOWP)
        m.box((0.2, 0, 2.27), (2.45, 1.15, 0.03), col(0.92, 0.92, 0.9, 0.4))
        m.box((-2.21, 0, 1.25), (0.01, 0.9, 0.7), col(0.05, 0.2, 0.55, 0.6))
        cabin_text(m, 'poste', -1.8, 2.2, 1.112, 1.3, 1.9)
    m, h = topo_hull(11.5, 3.0, lod, cargo=cargo)
    return m, h, {'reg': (0.6, 0.6), 'cleats': (0.85, -0.9)}

@model('veritas', 'mototopo', 'steel', 'inboard', [], [L((0.92, 0.92, 0.9), (0.05, 0.5, 0.25), D=(0.08, 0.08, 0.1))], count=3)
def veritas(lod=False):
    def cargo(m, h):
        bins(m, -3.2, 6, 0.45, col(0.1, 0.45, 0.2, 0.3))
        crane(m, -4.3, -0.9, 0.85, 2.5)
        m.box((-4.3 + 2.5, -0.27, 0.95), (0.22, 0.22, 0.18), DARK)            # the grab bucket
    m, h = topo_hull(13.0, 3.3, lod, cargo=cargo, wheel_x=-5.2)
    if not lod:
        hull_band(m, h, -0.95, 0.8, 0.72, 0.82, col(0.05, 0.5, 0.25, 0.6))
        hull_text(m, h, 'veritas', 0.25, 0.55, 0.7, 2.2)
    return m, h, {'reg': (0.75, 0.6), 'cleats': (0.85, -0.9)}

@model('betoniera', 'barge', 'steel', 'inboard', [], [L((0.22, 0.3, 0.42), (0.9, 0.5, 0.05), D=(0.3, 0.1, 0.07), gA=0.2)], count=2)
def betoniera(lod=False):
    """a cement mixer barge: blue-grey, the mixer forward on its cradle, the wheelhouse to one side aft"""
    h = Hull(13.0, 4.0, 1.0, 0.6, 'flat', ('transom', 'transom'), (0.25, 0.05), sw=0.95, flare=0.05)
    m = hull_only(h, lod)
    wheelhouse(m, -5.4, 1.1, 1.4, 1.4, 1.0, 2.0, SA(0.4), lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.85, -0.9, 0.95, col(0.35, 0.33, 0.3, 0.1))
    drum_on_frame(m, 1.0, 0.9)
    tyres(m, h, [0.6, 0.1, -0.4], zdrop=0.1, r=0.25)
    for k in range(4): m.box((-2.5 - k * 0.7, -1.2, 1.05), (0.3, 0.35, 0.2), col(0.75, 0.73, 0.68, 0.1))     # cement sacks
    return m, h, {'reg': (0.75, 0.7), 'cleats': (0.85, -0.85)}

@model('cantiere', 'barge', 'steel', 'inboard', [], [L((0.85, 0.62, 0.1), (0.15, 0.15, 0.15), D=(0.35, 0.12, 0.08), gA=0.2)], count=2)
def cantiere(lod=False):
    """a builder's pontoon: yellow, a big knuckle crane on a pedestal, rubble and timber, a small cabin forward"""
    h = Hull(14.0, 4.2, 1.0, 0.6, 'flat', ('transom', 'transom'), (0.2, 0.05), sw=0.95, flare=0.05)
    m = hull_only(h, lod, stripe=(-0.12, -0.04))
    wheelhouse(m, 5.6, 0.0, 1.9, 1.3, 1.0, 1.9, col(0.92, 0.92, 0.9, 0.4), roof=col(0.85, 0.62, 0.1, 0.4), lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.85, -0.95, 0.7, col(0.35, 0.33, 0.3, 0.1))
    m.cyl((-3.5, 0, 1.0), (-3.5, 0, 1.5), 0.45, DARK, segs=14)
    crane(m, -3.5, 0.0, 1.5, 6.0, height=3.5)
    m.box((-3.5 + 6.0, 0, 0.9), (0.18, 0.18, 0.2), col(0.95, 0.72, 0.1, 0.5))
    def P(u, v):
        x, y = outline(u, -1.6, 2.8, 1.4, 1.3, 4.0); r = 1 - v
        return (0.6 + (x - 0.6) * r, y * r, 0.9 + 0.75 * math.sin(v * math.pi / 2) ** 0.7)
    surface(m, P, 18, 3, col(0.6, 0.55, 0.47, 0.05))                                   # rubble heap
    for k in range(6): m.box((-1.5 - k * 0.0, -1.55, 1.0 + k * 0.08), (2.0, 0.25, 0.04), wood(0.62, 0.5, 0.32))   # planks
    tyres(m, h, [0.7, 0.2, -0.3], zdrop=0.1, r=0.25)
    return m, h, {'reg': (0.7, 0.7), 'cleats': (0.85, -0.85)}

@model('sabbia', 'barge', 'steel', 'inboard', [], [L((0.35, 0.12, 0.08), (0.08, 0.08, 0.08), D=(0.1, 0.1, 0.1), gA=0.2)], count=2)
def sabbia(lod=False):
    """the sand barge: rust red, the hold heaped high with sand, a tall full-width wheelhouse right aft"""
    h = Hull(16.0, 4.4, 1.15, 0.7, 'flat', ('point', 'transom'), (0.35, 0.05), sw=0.95, fine=1.4, flare=0.04)
    m = hull_only(h, lod)
    house(m, -7.8, -6.2, 1.9, 1.9, 1.15, 3.6, [(2.4, SA(0.4)), (3.3, GLASS), (3.6, SA(0.4))], rake=0.1, tumble=0.0, n=8.0, roof=col(0.9, 0.9, 0.88, 0.4), roof_over=0.08, pillars=(0.0, 0.125, 0.25, 0.375, 0.5, 0.625, 0.75, 0.875), lod=lod)
    if lod: return m, h, {}
    def P(u, v):
        x, y = outline(u, -5.6, 5.8, 1.85, 1.6, 4.0); r = 1 - v
        return (0.1 + (x - 0.1) * r, y * r, 1.0 + 1.25 * math.sin(v * math.pi / 2) ** 0.6)
    surface(m, P, 24, 4, col(0.78, 0.66, 0.46, 0.05))
    tyres(m, h, [0.7, 0.3, -0.1, -0.5], zdrop=0.1, r=0.28)
    mast(m, -7.0, 3.6, 1.2, radar=False)
    return m, h, {'reg': (0.75, 0.7), 'cleats': (0.85, -0.85)}

@model('peata', 'barge', 'wood', 'inboard', [], [L((0.05, 0.045, 0.04), (0.55, 0.42, 0.25), C=(0.45, 0.36, 0.26), D=(0.04, 0.035, 0.03), gA=0.25)], count=2)
def peata(lod=False):
    """the peata: Venice's big old cargo barge, tarred black, the ends raised high, a small shelter (casotto) aft"""
    h = Hull(15.0, 3.8, 1.0, 0.6, 'flat', ('point', 'point'), (0.95, 0.75), sw=0.85, fine=1.5, flare=0.15)
    m = hull_only(h, lod, stripe=(-0.1, -0.03), interior=wood(0.4, 0.32, 0.22))
    if lod: return m, h, {}
    floor(m, h, 0.3, -0.85, 0.85, wood(0.45, 0.36, 0.25))
    house(m, -6.1, -4.6, 1.1, 1.1, 0.35, 1.9, [(1.9, wood(0.4, 0.3, 0.2))], rake=0.0, tumble=0.05, n=6.0, roof=col(0.12, 0.12, 0.12, 0.2), roof_over=0.12, crown=0.25)
    for k in range(5):                                       # barrels and sacks
        m.cyl((-2.0 + k * 1.1, 0.6, 0.32), (-2.0 + k * 1.1, 0.6, 1.1), 0.32, wood(0.55, 0.4, 0.24), segs=10)
        m.box((-2.0 + k * 1.1, -0.7, 0.55), (0.45, 0.35, 0.25), col(0.75, 0.68, 0.52, 0.05))
    m.cyl((-7.0, 0, 0.9), (-7.4, 0, 0.6), 0.04, wood(0.5, 0.36, 0.2), segs=5)
    m.box((-7.6, 0, 0.3), (0.35, 0.03, 0.5), wood(0.35, 0.25, 0.15))                        # the rudder
    tyres(m, h, [0.4, -0.1, -0.5], zdrop=0.15)
    return m, h, {'reg': (0.7, 0.75), 'cleats': (0.8, -0.8)}

@model('lancione_scuola', 'mototopo', 'plastic', 'inboard', [], [L((0.12, 0.3, 0.55), (0.92, 0.92, 0.9), C=(0.88, 0.88, 0.85), D=(0.08, 0.08, 0.1)), L((0.55, 0.12, 0.08), (0.92, 0.92, 0.9), C=(0.88, 0.88, 0.85), D=(0.08, 0.08, 0.1))], count=2)
def lancione_scuola(lod=False):
    """a passenger launch (school runs, island shuttles): a coloured hull, a low glazed saloon with a row of windows"""
    h = Hull(13.0, 3.4, 1.0, 0.6, 'round', ('point', 'transom'), (0.4, 0.06), sw=0.85, fine=2.0)
    m = hull_only(h, lod, stripe=(-0.22, -0.08))
    foredeck(m, h, 0.5, SC(0.5))
    house(m, -4.6, 2.8, 1.35, 1.2, 0.95, 2.25, [(1.3, col(0.92, 0.92, 0.9, 0.6)), (2.05, GLASS), (2.25, col(0.92, 0.92, 0.9, 0.6))], rake=0.45, tumble=0.06, roof=col(0.92, 0.92, 0.9, 0.5), roof_over=0.05, crown=0.08, pillars=tuple(k / 24 for k in range(24)), n=7.0, lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.55, -0.95, -0.72, SC(0.2))
    rubrail(m, h, RUBBER, r=0.08, dz=-0.06)
    mast(m, 2.3, 2.35, 0.9)
    for s in (1, -1): rail(m, sheer_pts(h, 0.48, 0.96, s, 5, dz=0.03), 0.6)
    return m, h, {'reg': (0.7, 0.75), 'cleats': (0.85, -0.85)}

# ---------------------------------------------------------------- pairs made distinct
@model('fisherman_62', 'lancia', 'plastic', 'outboard', [90, 115, 150], [L((0.6, 0.75, 0.82), (0.92, 0.92, 0.9)), L((0.85, 0.8, 0.62), (0.3, 0.12, 0.08)), L((0.35, 0.45, 0.4), (0.92, 0.92, 0.9))], count=3)
def fisherman_62(lod=False):
    """a sport-fishing open: no T-top, a high bow, rods in the gunwale holders, a bait well and a leaning post"""
    h = std_v(6.2, 2.4, 0.78, 0.35, rise=(0.38, 0.04))
    m = hull_only(h, lod); foredeck(m, h, 0.62, SA(0.6))
    if lod: return m, h, {}
    dz = 0.2; floor(m, h, dz, -0.92, 0.62, SC(0.15))
    m.box((0.1, 0, dz + 0.45), (0.3, 0.32, 0.45), SA(0.7)); helm(m, 0.0, dz, 0.5, 0.85); screen(m, 0.4, 0.34, dz + 0.9, 0.22, 0.5, 0.05)
    m.box((-0.7, 0, dz + 0.5), (0.18, 0.4, 0.04), SF())
    for s in (1, -1): m.cyl((-0.6, s * 0.35, dz), (-0.6, s * 0.35, dz + 0.5), 0.02, STAINLESS, segs=5)
    m.box((-2.6, 0, dz + 0.3), (0.25, 0.4, 0.3), col(0.9, 0.9, 0.88, 0.6))               # bait well
    for k in range(4):
        for s in (1, -1):
            x, y, z = h.section(-0.8 + k * 0.13, 1)
            m.cyl((x, s * (y - 0.08), z - 0.15), (x - 0.25, s * (y - 0.02), z + 0.4), 0.018, STAINLESS, segs=5)
            m.cyl((x - 0.25, s * (y - 0.02), z + 0.4), (x - 1.4, s * (y + 0.35), z + 2.6), 0.008, BLACK, segs=3)
    rubrail(m, h, SB(0.5), r=0.03)
    return m, h, ob_ex(h)

@model('daycruiser_95', 'taxi', 'plastic', 'inboard', [], [L((0.08, 0.12, 0.25), (0.75, 0.77, 0.8), C=(0.85, 0.85, 0.82), gA=0.85), L((0.35, 0.37, 0.4), (0.92, 0.92, 0.9), C=(0.85, 0.85, 0.82), gA=0.85)], count=3)
def daycruiser_95(lod=False):
    """a sporty day cruiser: dark hull, a long low wraparound windscreen, a hardtop on a radar arch, a teak platform"""
    h = std_v(9.5, 3.0, 1.1, 0.55, fine=2.7)
    m = hull_only(h, lod, stripe=None); foredeck(m, h, -0.2, col(0.92, 0.92, 0.9, 0.7), camber=0.08)
    if lod: return m, h, {}
    floor(m, h, 0.5, -0.95, -0.25, TEAK)
    screen(m, -0.7, 1.35, 1.6, 0.4, 0.8, 0.6, at=DARKGLASS)
    helm(m, -1.3, 0.5, 0.5, 1.0)
    for s in (1, -1): m.cyl((-1.6, s * 1.25, 1.1), (-2.3, s * 1.15, 2.4), 0.07, col(0.92, 0.92, 0.9, 0.7), segs=8)
    m.box((-1.5, 0, 2.42), (1.1, 1.25, 0.05), col(0.92, 0.92, 0.9, 0.7))
    m.box((-1.2, 0, 2.38), (0.8, 1.0, 0.01), DARKGLASS)
    m.box((-3.3, 0, 0.8), (0.4, 1.25, 0.3), SF()); m.box((-1.9, 0, 0.75), (0.2, 1.2, 0.25), SF())
    m.box((-4.85, 0, 0.18), (0.25, 1.35, 0.04), TEAK)
    for k in range(3): m.box((1.0 + k * 0.8, 0, 1.2 + 0.07 * (1 - k * 0.2)), (0.25, 0.3, 0.01), DARKGLASS)
    for s in (1, -1): hull_band(m, h, -0.2, 0.3, 0.72, 0.8, DARKGLASS, nf=4)                 # hull windows
    return m, h, {'reg': (0.55, 0.8), 'cleats': (0.8, -0.85)}

@model('runabout_mogano', 'lancia', 'wood', 'inboard', [], [L((0.92, 0.92, 0.9), (0.95, 0.93, 0.88), C=(0.86, 0.78, 0.62), D=(0.6, 0.08, 0.06), F=(0.85, 0.15, 0.1), gA=0.9)], count=2)
def runabout_mogano(lod=False):
    """a sixties runabout: white topsides, a varnished mahogany deck with cream caulking, red leather, chrome trim"""
    h = std_v(6.4, 2.0, 0.72, 0.35, rise=(0.15, 0.02), sw=0.9, fine=2.6)
    m = hull_only(h, lod, stripe=None)
    foredeck(m, h, -0.2, wood(0.42, 0.18, 0.08), camber=0.07)
    if lod: return m, h, {}
    def P(u, v):
        xx, y = outline(u, -1.5, 0.4, 0.78, 0.75, 6.0); return (xx, y, 0.78 - 0.5 * v)
    surface(m, P, 20, 1, SC(0.3), flip=True)
    bench(m, -0.2, 0.5, 0.72, SF(0.3)); bench(m, -1.2, 0.5, 0.72, SF(0.3))
    screen(m, 0.55, 0.8, 0.8, 0.28, 0.6, 0.15)
    for k in range(7): m.box((-3.0 + k * 0.95, 0, 0.8 + 0.06), (0.004, 0.8 * h.hb((-3.0 + k * 0.95) / 3.2), 0.003), col(0.92, 0.88, 0.75, 0.6))
    rubrail(m, h, CHROME, r=0.018, dz=-0.01)
    m.cyl((-3.15, 0, 0.8), (-3.15, 0, 1.4), 0.015, CHROME, segs=5)
    return m, h, {'reg': (0.55, 0.5), 'cleats': (0.82, -0.85)}

@model('motoscafo_epoca', 'lancia', 'wood', 'inboard', [], [L(None, (0.95, 0.93, 0.88), C=(0.86, 0.78, 0.62), D=(0.85, 0.85, 0.82), F=(0.9, 0.88, 0.8), gA=0.95)], count=3)
def motoscafo_epoca(lod=False):
    """a classic varnished mahogany motoscafo: two cockpits, a chrome-framed windscreen, a split engine hatch with
    cream caulking, a flagstaff"""
    h = std_v(7.6, 2.2, 0.8, 0.4, rise=(0.18, 0.03), sw=0.9, fine=2.6)
    m = hull_only(h, lod, stripe=None)
    foredeck(m, h, -0.1, SA(0.95), camber=0.08)
    if lod: return m, h, {}
    for x in (0.4, -2.1):
        def P(u, v, x=x):
            xx, y = outline(u, x - 0.55, x + 0.55, 0.85, 0.82, 6.0); return (xx, y, 0.9 - 0.55 * v)
        surface(m, P, 20, 1, wood(0.5, 0.25, 0.1), flip=True)
        bench(m, x - 0.25, 0.55, 0.78, SF(0.3))
    screen(m, 1.15, 0.9, 0.92, 0.32, 0.5, 0.2, at=col(0.6, 0.7, 0.72, 0.97), frame=CHROME)
    for s in (1, -1): m.cyl((1.15, s * 0.9, 0.92), (0.98, s * 0.84, 1.24), 0.015, CHROME, segs=5)
    m.box((-0.85, 0, 0.92), (0.5, 0.75, 0.01), wood(0.45, 0.2, 0.08)); m.box((-0.85, 0, 0.93), (0.5, 0.008, 0.005), col(0.92, 0.88, 0.75, 0.6))   # split hatch
    for k in range(11):
        x = -3.6 + k * 0.7
        m.box((x, 0, 0.865 + 0.07 * max(0, 1 - (x / 3.8) ** 2)), (0.004, 0.95 * h.hb(x / 3.8), 0.003), col(0.92, 0.88, 0.75, 0.7))
    rubrail(m, h, CHROME, r=0.018, dz=-0.01)
    m.cyl((-3.75, 0, 0.9), (-3.75, 0, 1.75), 0.015, CHROME, segs=5)
    m.box((-3.75, -0.2, 1.65), (0.005, 0.2, 0.12), col(0.1, 0.5, 0.2, 0.2))
    return m, h, {'reg': (0.55, 0.55), 'cleats': (0.82, -0.85)}

@model('taxi_limousine', 'taxi', 'wood', 'inboard', [], [L(None, (0.92, 0.9, 0.82), C=(0.92, 0.9, 0.84), D=(0.05, 0.06, 0.12), gA=0.92)], count=3)
def taxi_limousine(lod=False):
    h = std_v(11.2, 2.65, 1.0, 0.48, rise=(0.34, 0.06))
    m = hull_only(h, lod); foredeck(m, h, 0.42, SA(0.92))
    house(m, -2.2, 2.6, 1.0, 0.92, 0.95, 1.95, [(1.3, SA(0.92)), (1.8, DARKGLASS), (1.95, SA(0.92))], rake=0.5, roof=col(0.9, 0.88, 0.8, 0.7), roof_over=0.05, pillars=(0.0, 0.15, 0.35, 0.5, 0.65, 0.85), lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.6, -0.95, -0.45, TEAK)
    bench(m, -4.3, 0.95, 0.95, SF(0.3))
    for s in (1, -1): rail(m, sheer_pts(h, -0.95, -0.45, s, 4, dz=0.03), 0.28, STAINLESS)
    m.box((1.4, 0, 2.17), (0.05, 0.3, 0.12), col(0.98, 0.82, 0.08, 0.6))                 # the TAXI sign
    for s in (1, -1):
        cell = CELLS.get(('txt', 'taxi'))
        if cell:
            u0, v0, u1, v1 = cell; yy = s * 0.306
            pts = [(1.65, yy, 2.07), (1.15, yy, 2.07), (1.15, yy, 2.27), (1.65, yy, 2.27)] if s > 0 else [(1.15, yy, 2.07), (1.65, yy, 2.07), (1.65, yy, 2.27), (1.15, yy, 2.27)]
            uvs = [(u0, v1), (u1, v1), (u1, v0), (u0, v0)]
            for k in ((0, 2, 1, 0, 3, 2) if s > 0 else (0, 1, 2, 0, 2, 3)): m.vert(pts[k], (0, s, 0), uvs[k], (300.0, 1.0, 1.0, 1.0))
    return m, h, {'reg': (0.6, 0.7), 'cleats': (0.82, -0.85)}

@model('lancia_granturismo', 'taxi', 'wood', 'inboard', [], [L(None, (0.9, 0.88, 0.8), C=(0.88, 0.86, 0.8), D=(0.06, 0.08, 0.16), gA=0.9)], count=3)
def lancia_granturismo(lod=False):
    """the big gran turismo launch: 13.5 m, a long saloon with many windows and a green roof, an open bow seat, flags"""
    h = std_v(13.5, 3.1, 1.05, 0.55, rise=(0.38, 0.06))
    m = hull_only(h, lod); foredeck(m, h, 0.45, SA(0.9))
    house(m, -4.8, 2.6, 1.2, 1.05, 0.95, 2.1, [(1.3, SA(0.9)), (1.92, GLASS), (2.1, SA(0.9))], rake=0.6, roof=col(0.15, 0.32, 0.22, 0.4), roof_over=0.07, pillars=tuple(k / 16 for k in range(16)), lod=lod)
    if lod: return m, h, {}
    for s in (1, -1): rail(m, sheer_pts(h, 0.4, 0.95, s, 6, dz=0.03), 0.4, STAINLESS)
    m.box((4.3, 0, 1.15), (0.45, 0.6, 0.12), SF(0.3))
    floor(m, h, 0.65, -0.95, -0.72, TEAK)
    for x, c in ((-6.6, (0.1, 0.5, 0.2)), (6.6, (0.8, 0.08, 0.06))):
        m.cyl((x, 0, 1.0 if x < 0 else 1.3), (x, 0, 2.0 if x < 0 else 2.0), 0.015, BRASS, segs=5)
        m.box((x - 0.18, 0, 1.85), (0.17, 0.005, 0.11), col(*c, 0.2))
    return m, h, {'reg': (0.6, 0.75), 'cleats': (0.82, -0.85)}

@model('navetta_hotel', 'taxi', 'wood', 'inboard', [], [L(None, (0.9, 0.88, 0.8), C=(0.9, 0.88, 0.82), E=(0.9, 0.88, 0.82), D=(0.06, 0.08, 0.16), gA=0.9)], count=3)
def navetta_hotel(lod=False):
    h = std_v(10.5, 2.6, 0.95, 0.45, rise=(0.32, 0.06))
    m = hull_only(h, lod); foredeck(m, h, 0.3, SA(0.9))
    if lod:
        m.box((-1.0, 0, 1.9), (2.6, 1.05, 0.06), SE()); return m, h, {}
    floor(m, h, 0.5, -0.95, 0.3, TEAK)
    for k in range(3): bench(m, -2.6 + k * 1.3, 0.85, 0.9, SF())
    canopy(m, -3.7, 1.6, 1.1, 0.95, 0.95, SE(0.1), STAINLESS)
    cabin_text(m, 'hotel', -3.2, 1.1, 1.06, 1.9, 2.05)
    screen(m, 2.0, 0.95, 0.95, 0.35, 0.5, 0.2)
    helm(m, 1.5, 0.5, 0.45, 0.6)
    return m, h, {'reg': (0.6, 0.65), 'cleats': (0.82, -0.85)}

@model('sanpierota', 'topa', 'wood', 'outboard', [6, 9.9, 15], [L((0.06, 0.06, 0.07), (0.85, 0.65, 0.15), C=(0.62, 0.48, 0.3), gA=0.4), L((0.55, 0.12, 0.06), (0.9, 0.85, 0.7), C=(0.62, 0.48, 0.3), gA=0.4), L((0.15, 0.3, 0.45), (0.9, 0.85, 0.7), C=(0.62, 0.48, 0.3), gA=0.4)], count=3)
def sanpierota(lod=False):
    """the sanpierota: a flat-bottomed lagoon boat with its lug sail ('vela al terzo') set, ochre with a painted emblem,
    a big rudder and a small outboard"""
    h = Hull(7.2, 1.9, 0.55, 0.22, 'flat', ('point', 'transom'), (0.45, 0.08), sw=0.6, fine=1.7, flare=0.2)
    m = hull_only(h, lod, stripe=(-0.08, -0.03), interior=wood(0.6, 0.47, 0.3))
    foredeck(m, h, 0.72, wood(0.55, 0.42, 0.26))
    if lod: return m, h, {}
    floor(m, h, 0.0, -0.9, 0.72, wood(0.55, 0.44, 0.3))
    thwart(m, h, 0.3, 0.3, TEAK); thwart(m, h, -0.45, 0.3, TEAK)
    mx = 1.3
    m.cyl((mx, 0, 0.05), (mx, 0, 5.2), 0.05, wood(0.6, 0.45, 0.28), segs=8)
    # the lug sail set: a quadrilateral from the yard down to the boom, ochre with a red sun
    sail = col(0.85, 0.52, 0.12, 0.05)
    a = (mx - 0.9, 0.02, 4.4); b = (mx + 1.9, 0.02, 5.4); c = (mx + 2.2, 0.02, 0.9); d = (mx - 0.6, 0.02, 0.85)
    m.quad(a, b, c, d, sail); m.quad(d, c, b, a, sail)
    m.cyl((mx - 1.0, 0.04, 4.35), (mx + 2.0, 0.04, 5.45), 0.03, wood(0.6, 0.45, 0.28), segs=5)
    m.cyl((mx - 0.65, 0.04, 0.85), (mx + 2.25, 0.04, 0.9), 0.03, wood(0.6, 0.45, 0.28), segs=5)
    for s in (1, -1): dome(m, (mx + 0.8, s * 0.035, 3.0), 0.45, 0.001, col(0.7, 0.12, 0.08, 0.05), segs=14)
    m.box((-3.75, 0, 0.3), (0.35, 0.025, 0.5), wood(0.4, 0.28, 0.16))                       # the big rudder
    m.cyl((-3.6, 0, 0.75), (-2.9, 0, 0.85), 0.02, wood(0.6, 0.45, 0.28), segs=5)
    rubrail(m, h, wood(0.5, 0.33, 0.18), r=0.025)
    ex = ob_ex(h); ex['motor'] = (-h.L / 2, 0.55); return m, h, ex

@model('vela_laguna', 'sandolo', 'plastic', 'row', [], [L((0.92, 0.92, 0.9), (0.15, 0.3, 0.55), C=(0.85, 0.85, 0.82)), L((0.85, 0.15, 0.1), (0.92, 0.92, 0.9), C=(0.85, 0.85, 0.82))], count=3)
def vela_laguna(lod=False):
    """a sailing dinghy of the lagoon's sailing clubs: a white triangular mainsail and jib, a boom, a centreboard boat"""
    h = std_v(4.7, 1.75, 0.55, 0.18, rise=(0.12, 0.02), sw=0.85, fine=2.2)
    m = hull_only(h, lod, stripe=(-0.08, -0.03))
    foredeck(m, h, 0.3, SA(0.7))
    if lod: return m, h, {}
    floor(m, h, 0.05, -0.92, 0.3, SC(0.2))
    mx = 0.9
    m.cyl((mx, 0, 0.1), (mx, 0, 6.2), 0.035, STAINLESS, segs=8)
    m.cyl((mx, 0, 0.95), (mx - 2.3, 0, 1.0), 0.03, STAINLESS, segs=6)
    sail = col(0.95, 0.95, 0.92, 0.1)
    for flip_ in (False, True):
        tri = [(mx - 0.05, 0.0, 1.0), (mx - 0.05, 0.0, 6.1), (mx - 2.25, 0.0, 1.02)]
        m.tri(*(tri[::-1] if flip_ else tri), sail)
        jib = [(mx + 0.05, 0.0, 4.8), (2.2, 0.0, 0.62), (mx + 0.1, 0.0, 0.9)]
        m.tri(*(jib[::-1] if flip_ else jib), sail)
    m.cyl((mx, 0, 6.1), (2.25, 0, 0.62), 0.004, STAINLESS, segs=3)
    m.box((-2.3, 0, 0.0), (0.04, 0.02, 0.45), SA(0.6))
    m.cyl((-2.3, 0, 0.5), (-1.4, 0, 0.6), 0.018, wood(0.6, 0.45, 0.28), segs=5)
    return m, h, {'reg': (0.55, 0.35), 'cleats': (0.8, -0.8)}

@model('barchino_alu', 'barchino', 'steel', 'outboard', [9.9, 15, 20], [L((0.72, 0.74, 0.76), (0.72, 0.74, 0.76), C=(0.65, 0.67, 0.7), D=(0.72, 0.74, 0.76), gA=0.7), L((0.2, 0.3, 0.22), (0.72, 0.74, 0.76), C=(0.65, 0.67, 0.7), D=(0.2, 0.3, 0.22), gA=0.3)], count=3)
def barchino_alu(lod=False):
    h = Hull(4.2, 1.65, 0.55, 0.18, 'flat', ('transom', 'transom'), (0.12, 0.03), sw=0.9, flare=0.18)
    m = hull_only(h, lod, stripe=None)
    if lod: return m, h, {}
    floor(m, h, 0.03, -0.92, 0.9, SC(0.15))
    thwart(m, h, 0.55, 0.3, SC(0.4), w=0.3); thwart(m, h, -0.1, 0.3, SC(0.4), w=0.3); thwart(m, h, -0.75, 0.3, SC(0.4), w=0.3)
    hull_band(m, h, -0.97, 0.97, 0.6, 0.61, col(0.55, 0.57, 0.6, 0.5), nf=4)                  # one pressed strake
    for k in range(9):                                                                           # rivet lines
        f = -0.85 + k * 0.21
        for t in (0.35, 0.7):
            for s in (1, -1):
                x, y, z = h.section(f, t); m.box((x, s * (y + 0.004), z), (0.006, 0.004, 0.006), col(0.5, 0.52, 0.55, 0.6))
    return m, h, ob_ex(h)

@model('kayak', 'sciopon', 'plastic', 'row', [], [L((0.95, 0.45, 0.05), (0.1, 0.1, 0.1)), L((0.9, 0.8, 0.1), (0.1, 0.1, 0.1)), L((0.15, 0.55, 0.75), (0.1, 0.1, 0.1)), L((0.85, 0.15, 0.1), (0.1, 0.1, 0.1))], count=4)
def kayak(lod=False):
    """a touring double kayak: two open cockpits with rims and seats, deck lines, the paddles across the cockpits"""
    h = Hull(4.6, 0.7, 0.3, 0.12, 'round', ('point', 'point'), (0.12, 0.1), sw=0.6, fine=1.7)
    m = hull_only(h, lod, stripe=None, inner=False)
    foredeck(m, h, -1.0, SA(0.7), camber=0.1, n=20, lift=0.0)
    if lod: return m, h, {}
    for xc in (0.5, -0.6):
        def R(u, v, xc=xc):
            x, y = outline(u, xc - 0.42, xc + 0.42, 0.25, 0.22, 3.0); k = 1.0 - 0.12 * v
            return (xc + (x - xc) * k, y * k, 0.41 - 0.02 * v)
        surface(m, R, 16, 1, BLACK)                                          # the rim
        def I(u, v, xc=xc):
            x, y = outline(u, xc - 0.37, xc + 0.37, 0.22, 0.19, 3.0)
            return (x, y, 0.4 - 0.22 * v)
        surface(m, I, 16, 1, DARK, flip=True)                                # the cockpit well
        m.box((xc - 0.1, 0, 0.2), (0.2, 0.16, 0.02), BLACK); m.box((xc - 0.3, 0, 0.3), (0.02, 0.16, 0.1), BLACK)
        # the paddle laid across the cockpit
        m.cyl((xc, -0.9, 0.46), (xc, 0.9, 0.46), 0.016, BLACK, segs=5)
        for s in (1, -1): m.box((xc, s * 1.0, 0.46), (0.08, 0.2, 0.006), col(0.95, 0.95, 0.9, 0.5))
    for s in (1, -1): m.tube([(1.0, s * 0.2, 0.36), (1.8, s * 0.12, 0.34), (2.1, 0, 0.33)], 0.006, BLACK, segs=3)
    return m, h, {'reg': (0.6, 0.25), 'cleats': (0.8, -0.8)}

# ---------------------------------------------------------------- the rowing boats, each its own shape and colours
LANE = [(0.95, 0.8, 0.05), (0.85, 0.1, 0.08), (0.1, 0.5, 0.2), (0.1, 0.3, 0.7), (0.95, 0.95, 0.93), (0.95, 0.45, 0.6), (0.55, 0.3, 0.12), (0.6, 0.2, 0.55), (0.35, 0.75, 0.85)]
def lane_liveries(rim=(0.9, 0.88, 0.8)):
    return [L(c, rim, C=(0.7, 0.55, 0.36), D=c, gA=0.6) for c in LANE]

def row2(L_, B_, D_, rise, lod, ends=('point', 'point'), sw=0.6, curve=0.0, fine=1.6, flare=0.22, stripe=(-0.06, -0.02),
         forc=(), seats=(), deck_f=0.8, aft_deck=None, floor_at=None):
    h = Hull(L_, B_, D_, 0.15, 'flat', ends, rise, sw=sw, fine=fine, flare=flare, curve=curve)
    m = hull_only(h, lod, stripe=stripe, interior=wood(0.68, 0.53, 0.33))
    if lod: return m, h
    floor(m, h, 0.02, -0.82, deck_f, floor_at or wood(0.62, 0.48, 0.3))
    foredeck(m, h, deck_f, wood(0.62, 0.48, 0.3))
    if aft_deck is not None:                                                   # a raised deck aft (the poppiere stands on it)
        fs = [-1 + k * (1 + aft_deck) / 8 for k in range(9)]
        for a, b in zip(fs[:-1], fs[1:]):
            pa = h.section(a, 1); pb = h.section(b, 1)
            m.quad((pa[0], -pa[1] + h.yoff(a), pa[2] + 0.02), (pb[0], -pb[1] + h.yoff(b), pb[2] + 0.02), (pb[0], pb[1] + h.yoff(b), pb[2] + 0.02), (pa[0], pa[1] + h.yoff(a), pa[2] + 0.02), wood(0.62, 0.48, 0.3))
    for f in seats: thwart(m, h, f, D_ * 0.55, TEAK, w=0.22)
    for i, f in enumerate(forc):
        x, y, z = h.section(f, 1); s = 1 if i % 2 == 0 else -1
        forcola(m, x, s * (y - 0.03) + h.yoff(f), z - 0.02, s)
    rubrail(m, h, SB(0.6), r=0.018, dz=-0.015)
    return m, h

@model('gondolino', 'sciopon', 'wood', 'row', [], [L((0.02, 0.02, 0.025), (0.83, 0.62, 0.2), C=(0.62, 0.48, 0.3), D=(0.02, 0.02, 0.025), gA=0.85)] + lane_liveries((0.02, 0.02, 0.025))[:5], count=6)
def gondolino(lod=False):
    """the racing gondolino: a slim, asymmetric gondola (curved, the stern higher), a small iron ferro, two forcole"""
    m, h = row2(10.5, 1.05, 0.36, (0.7, 0.85), lod, curve=0.07, fine=1.5, forc=(0.4, -0.62), deck_f=0.72, aft_deck=-0.8)
    if not lod:
        x, y, z = h.section(1.0, 1)
        m.plate([(x - 0.05, z - 0.25), (x + 0.12, z - 0.25), (x + 0.16, z + 0.1), (x + 0.1, z + 0.35), (x + 0.02, z + 0.38), (x - 0.02, z + 0.1)], -0.015, 0.015, STEEL, y=h.yoff(1.0))
        for k in range(4): m.box((x + 0.1, h.yoff(1.0), z - 0.15 + k * 0.08), (0.06, 0.016, 0.012), STEEL)
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('mascareta', 'sciopon', 'wood', 'row', [], [L((0.25, 0.5, 0.75), (0.95, 0.95, 0.93), C=(0.7, 0.55, 0.36), D=(0.2, 0.4, 0.6)), L((0.2, 0.5, 0.3), (0.95, 0.95, 0.93), C=(0.7, 0.55, 0.36), D=(0.15, 0.4, 0.25)), L((0.95, 0.95, 0.93), (0.1, 0.3, 0.6), C=(0.7, 0.55, 0.36), D=(0.85, 0.85, 0.82))], count=3)
def mascareta(lod=False):
    """the mascareta: a light, low, open boat, painted (blue, green or white), the bow low, rowed by two"""
    m, h = row2(7.0, 1.25, 0.33, (0.22, 0.3), lod, ends=('point', 'transom'), sw=0.35, fine=1.8, forc=(0.3, -0.6), seats=(-0.05,), deck_f=0.85)
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('pupparino_regata', 'sciopon', 'wood', 'row', [], lane_liveries()[3:9], count=6)
def pupparino_regata(lod=False):
    """the pupparino: long and slim, the stern raised high with a deck the poppiere stands on, the bow low and fine"""
    m, h = row2(8.5, 1.2, 0.38, (0.3, 0.95), lod, curve=0.04, fine=1.4, forc=(0.35, -0.7), deck_f=0.85, aft_deck=-0.72)
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('sandolo_regata', 'sandolo', 'wood', 'row', [], [L(None, (0.85, 0.1, 0.08), C=(0.7, 0.55, 0.36), D=(0.5, 0.3, 0.15), gA=0.8), L(None, (0.1, 0.3, 0.7), C=(0.7, 0.55, 0.36), D=(0.5, 0.3, 0.15), gA=0.8), L(None, (0.1, 0.5, 0.2), C=(0.7, 0.55, 0.36), D=(0.5, 0.3, 0.15), gA=0.8)], count=3)
def sandolo_regata(lod=False):
    """the racing sandolo: varnished wood, very flat and low, both ends low and pointed, a coloured gunwale"""
    m, h = row2(8.6, 1.15, 0.3, (0.14, 0.12), lod, fine=1.8, flare=0.28, forc=(0.4, -0.6), seats=(-0.1,), deck_f=0.88)
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('batela', 'sandolo', 'wood', 'row', [], [L((0.95, 0.85, 0.3), (0.1, 0.35, 0.55), C=(0.7, 0.55, 0.36), D=(0.4, 0.3, 0.15)), L((0.85, 0.85, 0.8), (0.75, 0.12, 0.08), C=(0.7, 0.55, 0.36), D=(0.4, 0.3, 0.15)), L((0.3, 0.55, 0.55), (0.95, 0.85, 0.3), C=(0.7, 0.55, 0.36), D=(0.4, 0.3, 0.15))], count=3)
def batela(lod=False):
    """the batela a coa de gambero: a beamy boat whose wide stern sweeps up and flares out like a shrimp's tail"""
    m, h = row2(7.4, 1.7, 0.48, (0.4, 0.7), lod, ends=('point', 'transom'), sw=0.9, fine=1.7, flare=0.3, forc=(0.3, -0.55), seats=(0.1, -0.3), deck_f=0.82, aft_deck=-0.85)
    if not lod:
        x, y, z = h.section(-1.0, 1)
        m.box((x - 0.02, 0, z - 0.15), (0.03, y * 1.05, 0.12), SB(0.6))          # the painted tail board
    return m, h, {'reg': (0.5, 0.35), 'cleats': (0.8, -0.8)}

@model('caorlina_regata', 'sciopon', 'wood', 'row', [], lane_liveries()[:6], count=6)
def caorlina_regata(lod=False):
    """the regatta caorlina: long, symmetric, both ends raised the same, in its lane colour, six forcole"""
    m, h = row2(10.2, 1.85, 0.5, (0.6, 0.6), lod, fine=1.6, forc=(0.6, 0.38, 0.12, -0.12, -0.38, -0.62), seats=(0.5, 0.25, 0.0, -0.25, -0.5), deck_f=0.78, aft_deck=-0.78)
    return m, h, {'reg': (0.5, 0.35), 'cleats': (0.8, -0.8)}

@model('barca_remi', 'sandolo', 'wood', 'row', [], [L(None, (0.85, 0.85, 0.8), C=(0.62, 0.48, 0.3), D=(0.45, 0.1, 0.08), gA=0.6), L((0.55, 0.6, 0.6), (0.92, 0.92, 0.9), C=(0.62, 0.48, 0.3), D=(0.45, 0.1, 0.08)), L((0.3, 0.45, 0.32), (0.92, 0.92, 0.9), C=(0.62, 0.48, 0.3), D=(0.45, 0.1, 0.08))], count=3)
def barca_remi(lod=False):
    """a plain rowing dinghy: a square transom, three thwarts, two pairs of metal rowlocks, the oars shipped inside"""
    h = Hull(4.2, 1.45, 0.5, 0.18, 'round', ('point', 'transom'), (0.18, 0.06), sw=0.72, fine=1.8)
    m = hull_only(h, lod, stripe=(-0.1, -0.03), interior=wood(0.62, 0.48, 0.3))
    if lod: return m, h, {}
    floor(m, h, 0.02, -0.85, 0.65, wood(0.58, 0.45, 0.3))
    for f in (0.4, 0.02, -0.72): thwart(m, h, f, 0.3, TEAK, w=0.25)
    for f in (-0.12, 0.25):
        for s in (1, -1):
            x, y, z = h.section(f, 1)
            m.cyl((x, s * (y - 0.02), z - 0.05), (x, s * (y - 0.02), z + 0.06), 0.012, BRASS, segs=5)
            m.tube([(x - 0.05, s * (y - 0.02), z + 0.06), (x, s * (y - 0.02), z + 0.1), (x + 0.05, s * (y - 0.02), z + 0.06)], 0.008, BRASS, segs=4, caps=False)
    for s in (1, -1):
        m.cyl((-1.3, s * 0.3, 0.32), (1.4, s * 0.25, 0.34), 0.02, wood(0.75, 0.6, 0.4), segs=6)
        m.box((1.55, s * 0.25, 0.34), (0.25, 0.06, 0.008), wood(0.75, 0.6, 0.4))
    rubrail(m, h, SB(0.5), r=0.025)
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('topetta', 'topa', 'wood', 'outboard', [15, 20, 25], [L((0.12, 0.22, 0.3), (0.85, 0.85, 0.82), C=(0.62, 0.48, 0.3)), L((0.85, 0.82, 0.72), (0.5, 0.12, 0.08), C=(0.62, 0.48, 0.3)), L((0.3, 0.4, 0.3), (0.85, 0.75, 0.3), C=(0.62, 0.48, 0.3))], count=3)
def topetta(lod=False):
    h = Hull(6.2, 2.0, 0.6, 0.3, 'round', ('point', 'transom'), (0.4, 0.0), sw=0.72, fine=1.8)
    m = hull_only(h, lod, interior=wood(0.6, 0.47, 0.3))
    foredeck(m, h, 0.7, wood(0.6, 0.45, 0.28))
    if lod: return m, h, {}
    floor(m, h, 0.03, -0.9, 0.7, wood(0.58, 0.46, 0.3))
    thwart(m, h, 0.35, 0.38, TEAK); thwart(m, h, -0.4, 0.38, TEAK)
    x, y, z = h.section(-1.0, 1)
    m.box((x + 0.06, 0, z - 0.12), (0.06, 0.32, 0.12), wood(0.5, 0.36, 0.2))        # the motor board on the transom
    rubrail(m, h, wood(0.5, 0.33, 0.18), r=0.03)
    ex = ob_ex(h); ex['motor'] = (-h.L / 2, z - 0.02); return m, h, ex

@model('gozzo_60', 'topa', 'wood', 'inboard', [], [L((0.92, 0.92, 0.9), (0.15, 0.3, 0.55), C=(0.62, 0.48, 0.3)), L((0.25, 0.45, 0.6), (0.92, 0.92, 0.9), C=(0.62, 0.48, 0.3)), L((0.9, 0.88, 0.8), (0.6, 0.1, 0.06), C=(0.62, 0.48, 0.3))], count=3)
def gozzo_60(lod=False):
    h = Hull(6.0, 2.2, 0.75, 0.42, 'round', ('point', 'point'), (0.38, 0.3), sw=0.8, fine=1.8)
    m = hull_only(h, lod, interior=wood(0.6, 0.47, 0.3))
    foredeck(m, h, 0.62, wood(0.62, 0.48, 0.3))
    if lod: return m, h, {}
    floor(m, h, 0.15, -0.8, 0.62, TEAK)
    engine_hatch(m, -0.6, 0.15, 0.9, 1.0)
    thwart(m, h, 0.3, 0.48, TEAK); thwart(m, h, -0.7, 0.5, TEAK, w=0.5)
    x, y, z = h.section(1.0, 1)
    m.cyl((x - 0.05, 0, z - 0.1), (x + 0.05, 0, z + 0.45), 0.05, wood(0.55, 0.4, 0.22), segs=6)     # the stem post
    rubrail(m, h, wood(0.5, 0.33, 0.18), r=0.035)
    canopy(m, -2.2, -1.1, 0.85, 0.75, 1.1, SE(0.1), wood(0.6, 0.45, 0.28))
    return m, h, {'reg': (0.55, 0.55), 'cleats': (0.8, -0.8)}


# ====================================================================== round 3 (the critic's second notes)
def frames(m, h, every=0.45, t0=0.12, t1=0.97, at=wood(0.32, 0.22, 0.13), inset=0.035):
    """the ribs inside an open wooden hull, every `every` metres: they show it is a hollow boat, not a solid one"""
    n = int(h.L * 0.8 / every)
    for i in range(n):
        f = -0.8 + 1.6 * (i + 0.5) / n
        for s in (1, -1):
            pts = []
            for k in range(7):
                t = t0 + (t1 - t0) * k / 6
                x, y, z = h.section(f, t)
                pts.append((x, s * max(y - inset, 0.01) + h.yoff(f), z + inset * 0.5))
            m.tube(pts, 0.018, at, segs=4, caps=False)

def gunwale_cap(m, h, at, w=0.06):
    """a thick wooden gunwale all round (the inner rail), so the side reads as having thickness"""
    for s in (1, -1):
        pts = []
        for i in range(31):
            f = -0.97 + 1.94 * i / 30
            x, y, z = h.section(f, 1)
            pts.append((x, s * max(y - w * 0.5, 0) + h.yoff(f), z + 0.012))
        m.tube(pts, w * 0.5, at, segs=5)

def forcola2(m, x, y, z, side, h_=0.55, at=wood(0.18, 0.11, 0.06)):
    """a forcola, bigger: the carved walnut oarlock, its S-curve and the notch the oar rests in"""
    pr = [(-0.09, 0.0), (0.09, 0.0), (0.075, 0.14), (0.13, 0.27), (0.07, 0.37), (0.12, h_ - 0.05), (0.05, h_), (-0.03, h_ - 0.03),
          (0.0, 0.42), (-0.08, 0.32), (-0.03, 0.22), (-0.1, 0.1)]
    m.plate([(x + px, z + pz) for px, pz in pr], -0.035, 0.035, at, y=y)

def row3(L_, B_, D_, rise, lod, ends=('point', 'point'), sw=0.6, curve=0.0, fine=1.6, flare=0.18, forc=(), seats=(), deck_f=0.85, aft_deck=None, deck_z=0.05):
    h = Hull(L_, B_, D_, 0.15, 'flat', ends, rise, sw=sw, fine=fine, flare=flare, curve=curve)
    m = hull_only(h, lod, stripe=(-0.05, -0.015), interior=col(0.36, 0.25, 0.15, 0.25))
    if lod: return m, h
    floor(m, h, deck_z, -0.8, deck_f - 0.04, wood(0.66, 0.5, 0.3), inset=0.1)
    frames(m, h)
    gunwale_cap(m, h, SB(0.6))
    foredeck(m, h, deck_f, wood(0.55, 0.4, 0.24))
    if aft_deck is not None:
        fs = [-1 + k * (1 + aft_deck) / 6 for k in range(7)]
        for a, b in zip(fs[:-1], fs[1:]):
            pa = h.section(a, 1); pb = h.section(b, 1)
            m.quad((pa[0], -pa[1] + h.yoff(a), pa[2] + 0.025), (pb[0], -pb[1] + h.yoff(b), pb[2] + 0.025), (pb[0], pb[1] + h.yoff(b), pb[2] + 0.025), (pa[0], pa[1] + h.yoff(a), pa[2] + 0.025), wood(0.55, 0.4, 0.24))
    for f in seats: thwart(m, h, f, D_ * 0.6, TEAK, w=0.22)
    for i, f in enumerate(forc):
        x, y, z = h.section(f, 1); s = 1 if i % 2 == 0 else -1
        forcola2(m, x, s * (y - 0.02) + h.yoff(f), z + 0.02, s)
    return m, h

BLACK_RACE = [L((0.025, 0.025, 0.03), c, C=(0.55, 0.4, 0.24), D=(0.025, 0.025, 0.03), gA=0.8, gB=0.6) for c in LANE[:6]]

@model('gondolino', 'sciopon', 'wood', 'row', [], BLACK_RACE, count=6)
def gondolino(lod=False):
    """the racing gondolino: black, slim, asymmetric and curved like a gondola, the bow curling up with a small ferro,
    the stern higher still, the lane colour on its rail"""
    m, h = row3(10.5, 1.15, 0.42, (1.0, 1.15), lod, curve=0.08, fine=1.5, forc=(0.4, -0.62), deck_f=0.72, aft_deck=-0.82)
    if not lod:
        x, y, z = h.section(1.0, 1)
        m.plate([(x - 0.06, z - 0.3), (x + 0.12, z - 0.3), (x + 0.18, z + 0.1), (x + 0.12, z + 0.42), (x + 0.02, z + 0.45), (x - 0.03, z + 0.1)], -0.018, 0.018, STEEL, y=h.yoff(1.0))
        for k in range(4): m.box((x + 0.12, h.yoff(1.0), z - 0.18 + k * 0.1), (0.07, 0.02, 0.014), STEEL)
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('pupparino_regata', 'sciopon', 'wood', 'row', [], lane_liveries()[3:9], count=6)
def pupparino_regata(lod=False):
    """the pupparino: the stern rises tall, the poppiere's deck up on it; a low fine bow"""
    m, h = row3(8.5, 1.25, 0.45, (0.3, 1.3), lod, curve=0.04, fine=1.4, forc=(0.35, -0.68), deck_f=0.86, aft_deck=-0.7)
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('mascareta', 'sciopon', 'wood', 'row', [], [L((0.25, 0.5, 0.75), (0.95, 0.95, 0.93), C=(0.7, 0.55, 0.36), D=(0.2, 0.4, 0.6)), L((0.2, 0.5, 0.3), (0.95, 0.95, 0.93), C=(0.7, 0.55, 0.36), D=(0.15, 0.4, 0.25)), L((0.95, 0.95, 0.93), (0.1, 0.3, 0.6), C=(0.7, 0.55, 0.36), D=(0.85, 0.85, 0.82))], count=3)
def mascareta(lod=False):
    """the mascareta: light and beamy for its length, both ends low, painted, a bench amidships"""
    m, h = row3(7.0, 1.5, 0.45, (0.15, 0.2), lod, sw=0.5, fine=1.9, flare=0.15, forc=(0.3, -0.6), seats=(-0.05,), deck_f=0.88)
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('sandolo_regata', 'sandolo', 'wood', 'row', [], [L(None, (0.85, 0.1, 0.08), C=(0.7, 0.55, 0.36), D=(0.5, 0.3, 0.15), gA=0.8), L(None, (0.1, 0.3, 0.7), C=(0.7, 0.55, 0.36), D=(0.5, 0.3, 0.15), gA=0.8), L(None, (0.1, 0.5, 0.2), C=(0.7, 0.55, 0.36), D=(0.5, 0.3, 0.15), gA=0.8)], count=3)
def sandolo_regata(lod=False):
    """the sandolo: flat-bottomed and wide, low at the bow, the sides flared, varnished"""
    m, h = row3(8.6, 1.45, 0.4, (0.1, 0.3), lod, ends=('point', 'transom'), sw=0.3, fine=2.0, flare=0.3, forc=(0.4, -0.6), seats=(-0.1,), deck_f=0.88)
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('caorlina_regata', 'sciopon', 'wood', 'row', [], lane_liveries()[:6], count=6)
def caorlina_regata(lod=False):
    """the regatta caorlina: long, symmetric, both ends raised high the same, in its lane colour, six forcole"""
    m, h = row3(10.2, 1.85, 0.55, (0.95, 0.95), lod, fine=1.6, forc=(0.6, 0.38, 0.12, -0.12, -0.38, -0.62), seats=(0.5, 0.25, 0.0, -0.25, -0.5), deck_f=0.8, aft_deck=-0.8)
    return m, h, {'reg': (0.5, 0.35), 'cleats': (0.8, -0.8)}

@model('batela', 'sandolo', 'wood', 'row', [], [L((0.04, 0.035, 0.03), (0.95, 0.85, 0.3), C=(0.55, 0.4, 0.24), D=(0.04, 0.035, 0.03), gA=0.4), L((0.04, 0.035, 0.03), (0.75, 0.12, 0.08), C=(0.55, 0.4, 0.24), D=(0.04, 0.035, 0.03), gA=0.4), L((0.04, 0.035, 0.03), (0.1, 0.4, 0.6), C=(0.55, 0.4, 0.24), D=(0.04, 0.035, 0.03), gA=0.4)], count=3)
def batela(lod=False):
    """the batela a coa de gambero: tarred black, a low bow, and the stern sweeping up and flaring out, narrowing to a
    small high transom like a shrimp's tail; a coloured rail"""
    m, h = row3(7.4, 1.65, 0.5, (0.3, 0.95), lod, ends=('point', 'transom'), sw=0.55, fine=1.8, flare=0.32, forc=(0.3, -0.55), seats=(0.1, -0.3), deck_f=0.85, aft_deck=-0.84)
    if not lod:
        x, y, z = h.section(-1.0, 1)
        m.box((x - 0.02, 0, z - 0.12), (0.03, y * 1.0, 0.1), SB(0.6))
    return m, h, {'reg': (0.5, 0.35), 'cleats': (0.8, -0.8)}

@model('sanpierota', 'topa', 'wood', 'outboard', [6, 9.9, 15], [L((0.06, 0.06, 0.07), (0.85, 0.65, 0.15), C=(0.62, 0.48, 0.3), gA=0.4), L((0.55, 0.12, 0.06), (0.9, 0.85, 0.7), C=(0.62, 0.48, 0.3), gA=0.4), L((0.15, 0.3, 0.45), (0.9, 0.85, 0.7), C=(0.62, 0.48, 0.3), gA=0.4)], count=3)
def sanpierota(lod=False):
    """the sanpierota with its lug sail set: an ochre 'vela al terzo' on a yard, a red emblem, a big rudder"""
    h = Hull(7.2, 1.9, 0.6, 0.22, 'flat', ('point', 'transom'), (0.45, 0.08), sw=0.6, fine=1.7, flare=0.2)
    m = hull_only(h, lod, stripe=(-0.08, -0.03), interior=col(0.36, 0.25, 0.15, 0.25))
    foredeck(m, h, 0.72, wood(0.55, 0.42, 0.26))
    if lod: return m, h, {}
    floor(m, h, 0.06, -0.9, 0.7, wood(0.6, 0.47, 0.3), inset=0.1)
    frames(m, h); gunwale_cap(m, h, SB(0.6))
    thwart(m, h, 0.3, 0.34, TEAK); thwart(m, h, -0.45, 0.34, TEAK)
    mx = 1.3
    m.cyl((mx, 0, 0.06), (mx, 0, 4.4), 0.05, wood(0.6, 0.45, 0.28), segs=8)
    sail = col(0.86, 0.5, 0.1, 0.05)
    a = (mx - 0.7, 0, 3.7); b = (mx + 1.5, 0, 4.4); c = (mx + 1.8, 0, 0.95); d = (mx - 0.5, 0, 0.9)
    for s, q in ((0.012, (a, b, c, d)), (-0.012, (d, c, b, a))):
        m.quad(*[(p[0], s, p[2]) for p in q], sail)
    m.cyl((mx - 0.8, 0.03, 3.65), (mx + 1.6, 0.03, 4.45), 0.03, wood(0.6, 0.45, 0.28), segs=5)
    m.cyl((mx - 0.55, 0.03, 0.9), (mx + 1.85, 0.03, 0.95), 0.03, wood(0.6, 0.45, 0.28), segs=5)
    for s in (1, -1):
        def P(u, v, s=s):
            a_ = 2 * math.pi * u; r = 0.38 * v
            return (mx + 0.6 + r * math.cos(a_), s * 0.02, 2.55 + r * math.sin(a_))
        surface(m, P, 16, 1, col(0.72, 0.1, 0.06, 0.05), flip=s < 0)
    m.box((-3.75, 0, 0.3), (0.35, 0.025, 0.5), wood(0.4, 0.28, 0.16))
    m.cyl((-3.6, 0, 0.75), (-2.9, 0, 0.85), 0.02, wood(0.6, 0.45, 0.28), segs=5)
    ex = ob_ex(h); ex['motor'] = (-h.L / 2, 0.6); return m, h, ex

@model('vela_laguna', 'sandolo', 'plastic', 'row', [], [L((0.92, 0.92, 0.9), (0.15, 0.3, 0.55), C=(0.85, 0.85, 0.82)), L((0.85, 0.15, 0.1), (0.92, 0.92, 0.9), C=(0.85, 0.85, 0.82))], count=3)
def vela_laguna(lod=False):
    """a sailing-club dinghy: a round shallow hull, centreboard case, rudder and tiller, a boom, mainsail and jib"""
    h = Hull(4.6, 1.7, 0.42, 0.15, 'round', ('point', 'transom'), (0.12, 0.02), sw=0.85, fine=2.1)
    m = hull_only(h, lod, stripe=(-0.06, -0.02))
    foredeck(m, h, 0.35, SA(0.7))
    if lod: return m, h, {}
    floor(m, h, 0.04, -0.92, 0.33, SC(0.2))
    m.box((0.5, 0, 0.18), (0.45, 0.04, 0.16), SC(0.4))                                 # centreboard case
    m.box((0.5, 0, -0.45), (0.3, 0.012, 0.35), col(0.85, 0.85, 0.82, 0.4))              # the board, down
    mx = 0.95
    m.cyl((mx, 0, 0.1), (mx, 0, 6.0), 0.035, STAINLESS, segs=8)
    m.cyl((mx, 0, 0.85), (mx - 2.4, 0, 0.9), 0.035, STAINLESS, segs=6)                  # boom
    sail = col(0.95, 0.95, 0.92, 0.1)
    for s in (0.01, -0.01):
        tri = [(mx - 0.06, s, 0.9), (mx - 0.06, s, 5.9), (mx - 2.35, s, 0.93)]
        jib = [(mx + 0.06, s, 4.6), (2.2, s, 0.5), (mx + 0.12, s, 0.85)]
        m.tri(*(tri if s > 0 else tri[::-1]), sail); m.tri(*(jib if s > 0 else jib[::-1]), sail)
    m.cyl((mx, 0, 5.95), (2.25, 0, 0.5), 0.004, STAINLESS, segs=3)
    m.box((-2.38, 0, -0.1), (0.12, 0.015, 0.45), SA(0.6))                               # rudder blade
    m.cyl((-2.35, 0, 0.42), (-1.35, 0, 0.5), 0.018, wood(0.6, 0.45, 0.28), segs=5)      # tiller
    return m, h, {'reg': (0.55, 0.3), 'cleats': (0.8, -0.8)}

@model('barchino_alu', 'barchino', 'steel', 'outboard', [9.9, 15, 20], [L((0.72, 0.74, 0.76), (0.72, 0.74, 0.76), C=(0.65, 0.67, 0.7), D=(0.72, 0.74, 0.76), gA=0.7), L((0.2, 0.3, 0.22), (0.72, 0.74, 0.76), C=(0.65, 0.67, 0.7), D=(0.2, 0.3, 0.22), gA=0.3)], count=3)
def barchino_alu(lod=False):
    """an aluminium fishing skiff: a blunt, upswept bow, pressed strakes, rivet lines, three bench seats"""
    h = Hull(4.2, 1.65, 0.55, 0.18, 'flat', ('point', 'transom'), (0.3, 0.03), sw=0.92, fine=4.0, flare=0.18)
    m = hull_only(h, lod, stripe=None)
    if lod: return m, h, {}
    floor(m, h, 0.03, -0.92, 0.85, SC(0.15))
    thwart(m, h, 0.5, 0.3, SC(0.4), w=0.3); thwart(m, h, -0.1, 0.3, SC(0.4), w=0.3); thwart(m, h, -0.75, 0.3, SC(0.4), w=0.3)
    for t in (0.55, 0.72): hull_band(m, h, -0.97, 0.9, t, t + 0.015, col(0.55, 0.57, 0.6, 0.5), nf=6)
    for k in range(9):
        f = -0.85 + k * 0.2
        for t in (0.35, 0.86):
            for s in (1, -1):
                x, y, z = h.section(f, t); m.box((x, s * (y + 0.004), z), (0.006, 0.004, 0.006), col(0.5, 0.52, 0.55, 0.6))
    gunwale_cap(m, h, col(0.6, 0.62, 0.65, 0.6), w=0.04)
    return m, h, ob_ex(h)

@model('fisherman_62', 'lancia', 'plastic', 'outboard', [90, 115, 150], [L((0.6, 0.75, 0.82), (0.92, 0.92, 0.9)), L((0.85, 0.8, 0.62), (0.3, 0.12, 0.08)), L((0.35, 0.45, 0.4), (0.92, 0.92, 0.9))], count=3)
def fisherman_62(lod=False):
    h = std_v(6.2, 2.4, 0.78, 0.35, rise=(0.38, 0.04))
    m = hull_only(h, lod); foredeck(m, h, 0.62, WHITE)
    if lod: return m, h, {}
    dz = 0.2; floor(m, h, dz, -0.92, 0.62, SC(0.15))
    m.box((0.1, 0, dz + 0.45), (0.3, 0.32, 0.45), WHITE); helm(m, 0.0, dz, 0.5, 0.85); screen(m, 0.42, 0.36, dz + 0.9, 0.3, 0.5, 0.05)
    m.box((-0.7, 0, dz + 0.5), (0.18, 0.4, 0.04), SF())
    for s in (1, -1): m.cyl((-0.6, s * 0.35, dz), (-0.6, s * 0.35, dz + 0.5), 0.02, STAINLESS, segs=5)
    m.box((-2.6, 0, dz + 0.3), (0.25, 0.4, 0.3), WHITE)
    for k in range(4):
        for s in (1, -1):
            x, y, z = h.section(-0.8 + k * 0.13, 1)
            m.cyl((x, s * (y - 0.08), z - 0.15), (x - 0.25, s * (y - 0.02), z + 0.4), 0.018, STAINLESS, segs=5)
            m.cyl((x - 0.25, s * (y - 0.02), z + 0.4), (x - 1.4, s * (y + 0.35), z + 2.6), 0.008, BLACK, segs=3)
    rubrail(m, h, SB(0.5), r=0.03)
    return m, h, ob_ex(h)

@model('funebre', 'taxi', 'wood', 'inboard', [], [L((0.03, 0.03, 0.035), (0.83, 0.62, 0.2), D=(0.02, 0.02, 0.02), gA=0.9, gB=0.9)], count=2)
def funebre(lod=False):
    """the funeral launch: black, a small black cabin forward, and the open catafalque deck aft: a draped platform,
    a gilt cross, four lanterns at its corners and gilt angels at the head"""
    h = std_v(10.0, 2.5, 0.95, 0.45, rise=(0.32, 0.06))
    m = hull_only(h, lod); foredeck(m, h, 0.45, SA(0.9))
    house(m, 0.6, 2.7, 0.9, 0.8, 0.9, 1.85, [(1.25, SA(0.9)), (1.7, DARKGLASS), (1.85, SA(0.9))], rake=0.35, roof=SA(0.9), roof_over=0.04, pillars=(0.0, 0.25, 0.5, 0.75), lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.55, -0.95, 0.1, SA(0.9))
    # the catafalque: a stepped platform draped in black with a thin gilt edge, the coffin on it
    m.box((-2.0, 0, 0.8), (1.5, 0.8, 0.22), col(0.04, 0.04, 0.045, 0.3)); m.box((-2.0, 0, 1.03), (1.52, 0.82, 0.012), GOLD)
    m.box((-2.0, 0, 1.15), (1.15, 0.38, 0.12), col(0.25, 0.14, 0.07, 0.8))
    m.box((-0.75, 0, 1.4), (0.03, 0.03, 0.35), GOLD); m.box((-0.75, 0, 1.55), (0.03, 0.15, 0.03), GOLD)
    for x in (-3.45, -0.55):
        for s in (1, -1):
            m.cyl((x, s * 0.78, 0.95), (x, s * 0.78, 1.75), 0.025, GOLD, segs=6)
            m.box((x, s * 0.78, 1.82), (0.07, 0.07, 0.09), col(0.95, 0.85, 0.55, 0.9))
    for s in (1, -1): dome(m, (-0.5, s * 0.45, 1.05), 0.1, 0.35, GOLD, segs=8)
    for s in (1, -1): rail(m, sheer_pts(h, -0.95, 0.9, s, 10, dz=0.02), 0.15, SA(0.9), r=0.012)
    return m, h, {'reg': (0.7, 0.7), 'cleats': (0.8, -0.85)}

@model('runabout_mogano', 'lancia', 'wood', 'inboard', [], [L((0.06, 0.1, 0.22), (0.95, 0.93, 0.88), C=(0.86, 0.78, 0.62), D=(0.85, 0.85, 0.82), F=(0.85, 0.15, 0.1), gA=0.9)], count=2)
def runabout_mogano(lod=False):
    """a sixties runabout: a navy hull, a varnished mahogany deck with cream caulking, red leather, chrome"""
    return runabout_mogano_v1(lod)

def runabout_mogano_v1(lod=False):
    h = std_v(6.4, 2.0, 0.72, 0.35, rise=(0.15, 0.02), sw=0.9, fine=2.6)
    m = hull_only(h, lod, stripe=None)
    foredeck(m, h, -0.2, wood(0.42, 0.18, 0.08), camber=0.07)
    if lod: return m, h, {}
    def P(u, v):
        xx, y = outline(u, -1.5, 0.4, 0.78, 0.75, 6.0); return (xx, y, 0.78 - 0.5 * v)
    surface(m, P, 20, 1, wood(0.4, 0.17, 0.07), flip=True)
    bench(m, -0.2, 0.5, 0.72, SF(0.3)); bench(m, -1.2, 0.5, 0.72, SF(0.3))
    screen(m, 0.55, 0.8, 0.8, 0.28, 0.6, 0.15, frame=CHROME)
    for k in range(7): m.box((-3.0 + k * 0.95, 0, 0.86), (0.004, 0.8 * h.hb((-3.0 + k * 0.95) / 3.2), 0.003), col(0.92, 0.88, 0.75, 0.6))
    rubrail(m, h, CHROME, r=0.018, dz=-0.01)
    m.cyl((-3.15, 0, 0.8), (-3.15, 0, 1.4), 0.015, CHROME, segs=5)
    return m, h, {'reg': (0.55, 0.5), 'cleats': (0.82, -0.85)}

@model('kayak', 'sciopon', 'plastic', 'row', [], [L((0.95, 0.45, 0.05), (0.1, 0.1, 0.1)), L((0.9, 0.8, 0.1), (0.1, 0.1, 0.1)), L((0.15, 0.55, 0.75), (0.1, 0.1, 0.1)), L((0.85, 0.15, 0.1), (0.1, 0.1, 0.1))], count=4)
def kayak(lod=False):
    """a touring double kayak: smooth hull, two cockpits with rims and seats, deck lines, two round hatches, the
    paddles laid along the deck"""
    h = Hull(4.6, 0.7, 0.3, 0.12, 'round', ('point', 'point'), (0.12, 0.1), sw=0.6, fine=1.7)
    m = Mesh(); loft(m, h, 48 if not lod else 12, 14 if not lod else 4, inner=False, stripe=None, lod=lod)
    foredeck(m, h, -1.0, SA(0.7), camber=0.1, n=30, lift=0.0)
    if lod: return m, h, {}
    for xc in (0.5, -0.6):
        def R(u, v, xc=xc):
            x, y = outline(u, xc - 0.42, xc + 0.42, 0.25, 0.22, 3.0); k = 1.0 - 0.12 * v
            return (xc + (x - xc) * k, y * k, 0.41 - 0.02 * v)
        surface(m, R, 20, 1, BLACK)
        def I(u, v, xc=xc):
            x, y = outline(u, xc - 0.37, xc + 0.37, 0.22, 0.19, 3.0)
            return (x, y, 0.4 - 0.22 * v)
        surface(m, I, 20, 1, DARK, flip=True)
        m.box((xc - 0.1, 0, 0.2), (0.2, 0.16, 0.02), BLACK); m.box((xc - 0.3, 0, 0.3), (0.02, 0.16, 0.1), BLACK)
    for xc in (1.45, -1.55):
        m.cyl((xc, 0, 0.37), (xc, 0, 0.395), 0.13, BLACK, segs=14)
    for s in (1, -1):
        m.tube([(0.95, s * 0.2, 0.37), (1.4, s * 0.15, 0.365), (1.9, s * 0.08, 0.35)], 0.006, BLACK, segs=3)
        m.tube([(-1.05, s * 0.2, 0.37), (-1.5, s * 0.15, 0.365), (-2.0, s * 0.08, 0.35)], 0.006, BLACK, segs=3)
    m.cyl((-1.3, 0.12, 0.42), (1.2, 0.12, 0.42), 0.016, BLACK, segs=5)                       # a paddle on deck
    for x in (-1.45, 1.35): m.box((x, 0.12, 0.425), (0.22, 0.08, 0.006), col(0.95, 0.95, 0.9, 0.5))
    return m, h, {'reg': (0.6, 0.25), 'cleats': (0.8, -0.8)}

@model('motobarca_cassoni', 'mototopo', 'steel', 'inboard', [], [L((0.3, 0.32, 0.35), (0.85, 0.5, 0.05), C=(0.35, 0.33, 0.3), D=(0.3, 0.1, 0.07), gA=0.25)], count=2)
def motobarca_cassoni(lod=False):
    def cargo(m, h):
        for k, c in enumerate([(0.85, 0.5, 0.05), (0.15, 0.35, 0.6)]):
            x = -1.2 + k * 3.0
            def P(u, v, x=x):
                xx, y = outline(u, x - 1.3, x + 1.3, 0.95, 0.95, 8.0); return (xx, y, 0.45 + 1.0 * v)
            surface(m, P, 20, 1, col(*c, 0.2))
            for j in range(7):                                                   # the skip's vertical ribs
                for s in (1, -1): m.box((x - 1.1 + j * 0.37, s * 0.97, 0.95), (0.03, 0.03, 0.48), col(*[q * 0.8 for q in c], 0.2))
            m.box((x - 1.32, 0, 0.95), (0.02, 0.6, 0.4), col(*[q * 0.75 for q in c], 0.2))   # the end door
            m.box((x, 0, 1.45), (1.28, 0.93, 0.01), col(0.5, 0.45, 0.38, 0.05))
            for j in range(3): m.box((x - 0.6 + j * 0.6, 0.2 * j - 0.2, 1.5), (0.2, 0.15, 0.06), col(0.55, 0.5, 0.42, 0.05), yaw=j)
    m, h = topo_hull(12.5, 3.3, lod, cargo=cargo, wheel_x=-5.0, house_=True)
    return m, h, {'reg': (0.6, 0.6), 'cleats': (0.85, -0.85)}

@model('peata', 'barge', 'wood', 'inboard', [], [L((0.05, 0.045, 0.04), (0.55, 0.42, 0.25), C=(0.45, 0.36, 0.26), D=(0.04, 0.035, 0.03), gA=0.25)], count=2)
def peata(lod=False):
    """the peata: a big tarred cargo barge, deep, the ends raised high; forcole for the long sweeps, a stern rudder, a
    small planked shelter (casotto) with a door aft"""
    h = Hull(15.0, 3.8, 1.3, 0.6, 'flat', ('point', 'point'), (0.95, 0.75), sw=0.85, fine=1.5, flare=0.15)
    m = hull_only(h, lod, stripe=(-0.1, -0.03), interior=col(0.32, 0.24, 0.16, 0.2))
    if lod: return m, h, {}
    floor(m, h, 0.3, -0.85, 0.85, wood(0.45, 0.36, 0.25), inset=0.12)
    frames(m, h, every=0.9)
    gunwale_cap(m, h, wood(0.35, 0.26, 0.17), w=0.1)
    house(m, -6.1, -4.6, 1.1, 1.1, 0.35, 2.0, [(2.0, wood(0.42, 0.32, 0.21))], rake=0.0, tumble=0.04, n=8.0, roof=col(0.15, 0.14, 0.13, 0.2), roof_over=0.1, crown=0.12)
    m.box((-4.58, 0.0, 1.0), (0.02, 0.35, 0.6), col(0.12, 0.08, 0.05, 0.2))                  # the casotto's door
    for k in range(5):
        m.cyl((-2.0 + k * 1.1, 0.6, 0.32), (-2.0 + k * 1.1, 0.6, 1.1), 0.32, wood(0.55, 0.4, 0.24), segs=10)
        m.box((-2.0 + k * 1.1, -0.7, 0.55), (0.45, 0.35, 0.25), col(0.75, 0.68, 0.52, 0.05))
    for i, f in enumerate((0.55, -0.4)):
        x, y, z = h.section(f, 1); forcola2(m, x, (y - 0.03) * (1 if i == 0 else -1), z + 0.03, 1, h_=0.7)
    x, y, z = h.section(-1.0, 1)
    m.box((x - 0.35, 0, z - 0.8), (0.4, 0.04, 0.75), wood(0.35, 0.25, 0.15))                   # the rudder
    m.cyl((x - 0.1, 0, z + 0.1), (x + 1.3, 0, z + 0.3), 0.04, wood(0.5, 0.36, 0.2), segs=5)
    tyres(m, h, [0.4, -0.1, -0.5], zdrop=0.15)
    return m, h, {'reg': (0.7, 0.85), 'cleats': (0.8, -0.8)}

def drum2(m, x, z, tilt=0.28, at=col(0.9, 0.5, 0.05, 0.4)):
    """a concrete mixer drum: two cones meeting at a belly, tilted up at the rear, a hopper and chute, the cradle"""
    ct, st = math.cos(tilt), math.sin(tilt)
    def P(u, v):
        th = 2 * math.pi * u; ax = lerp(-1.9, 1.7, v)
        r = 0.35 + 0.75 * (1 - abs(v - 0.45) / 0.55) if v < 1 else 0.35
        r = max(r, 0.3)
        lx, ly, lz = ax, r * math.cos(th), r * math.sin(th)
        return (x + lx * ct - lz * st, ly, z + 1.35 + lx * st + lz * ct)
    surface(m, P, 20, 6, at)
    for k in range(4):                                                    # the spiral flight seen as rings
        v = 0.2 + 0.15 * k; ax = lerp(-1.9, 1.7, v); r = 0.35 + 0.75 * (1 - abs(v - 0.45) / 0.55) + 0.02
        cx_ = x + ax * ct; cz_ = z + 1.35 + ax * st
        m.tube([(cx_ - r * math.sin(a) * st, r * math.cos(a), cz_ + r * math.sin(a) * ct) for a in [2 * math.pi * j / 16 for j in range(17)]], 0.025, col(0.75, 0.4, 0.04, 0.4), segs=4, caps=False)
    hx = x + 1.9 * ct; hz = z + 1.35 + 1.9 * st
    m.box((hx + 0.2, 0, hz + 0.15), (0.25, 0.3, 0.25), DARK)                                # hopper
    m.cyl((hx + 0.1, 0, hz - 0.3), (hx + 1.0, 0.0, hz - 0.85), 0.16, col(0.6, 0.6, 0.6, 0.5), segs=8)   # chute
    for xx in (-1.2, 0.0, 1.2):
        m.box((x + xx, 0, z + 0.3 + 0.18 * (xx + 1.2)), (0.08, 0.85, 0.3 + 0.18 * (xx + 1.2)), DARK)
    m.box((x, 0, z + 0.05), (1.7, 0.9, 0.05), DARK)
    m.cyl((x - 1.6, 1.0, z + 0.1), (x - 1.6, 1.0, z + 1.4), 0.35, col(0.85, 0.85, 0.82, 0.4), segs=12)  # water tank

@model('betoniera', 'barge', 'steel', 'inboard', [], [L((0.22, 0.3, 0.42), (0.9, 0.5, 0.05), D=(0.3, 0.1, 0.07), gA=0.2)], count=2)
def betoniera(lod=False):
    h = Hull(13.0, 4.0, 1.0, 0.6, 'flat', ('point', 'transom'), (0.4, 0.08), sw=0.95, fine=1.25, flare=0.05)
    m = hull_only(h, lod)
    wheelhouse(m, -5.4, 1.1, 1.4, 1.4, 1.0, 2.0, SA(0.4), lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.85, -0.9, 0.85, col(0.35, 0.33, 0.3, 0.1))
    drum2(m, 0.8, 0.9)
    tyres(m, h, [0.6, 0.1, -0.4], zdrop=0.1, r=0.25)
    for k in range(4): m.box((-2.5 - k * 0.7, -1.2, 1.05), (0.3, 0.35, 0.2), col(0.75, 0.73, 0.68, 0.1))
    return m, h, {'reg': (0.75, 0.7), 'cleats': (0.85, -0.85)}

@model('cantiere', 'barge', 'steel', 'inboard', [], [L((0.85, 0.62, 0.1), (0.15, 0.15, 0.15), D=(0.35, 0.12, 0.08), gA=0.2)], count=2)
def cantiere(lod=False):
    """a builder's pontoon: yellow, a raked bow, a big crane on its slewing ring with a hook block, rubble and timber"""
    h = Hull(14.0, 4.2, 1.0, 0.6, 'flat', ('point', 'transom'), (0.4, 0.08), sw=0.95, fine=1.25, flare=0.05)
    m = hull_only(h, lod, stripe=(-0.12, -0.04))
    wheelhouse(m, -6.0, 0.0, 1.9, 1.3, 1.0, 1.9, col(0.92, 0.92, 0.9, 0.4), roof=col(0.85, 0.62, 0.1, 0.4), lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.85, -0.95, 0.8, col(0.35, 0.33, 0.3, 0.1))
    m.cyl((-3.5, 0, 0.9), (-3.5, 0, 1.3), 0.6, DARK, segs=16)
    m.cyl((-3.5, 0, 1.3), (-3.5, 0, 1.42), 0.5, col(0.6, 0.6, 0.6, 0.6), segs=16)
    crane(m, -3.5, 0.0, 1.42, 6.0, height=3.5)
    p = (-3.5 + 6.0, 0.0, 1.42 + 3.5 * 0.8 - 1.0)
    m.box((p[0], 0, p[2] - 0.1), (0.12, 0.08, 0.15), col(0.95, 0.72, 0.1, 0.5))
    m.tube([(p[0], 0, p[2] - 0.3), (p[0] + 0.08, 0, p[2] - 0.42), (p[0], 0, p[2] - 0.5), (p[0] - 0.06, 0, p[2] - 0.42)], 0.02, STEEL, segs=4, caps=False)
    def P(u, v):
        x, y = outline(u, -1.6, 2.8, 1.4, 1.3, 4.0); r = 1 - v
        return (0.6 + (x - 0.6) * r, y * r, 0.9 + 0.75 * math.sin(v * math.pi / 2) ** 0.7)
    surface(m, P, 18, 3, col(0.6, 0.55, 0.47, 0.05))
    for k in range(6): m.box((-1.5, -1.55, 1.0 + k * 0.08), (2.0, 0.25, 0.04), wood(0.62, 0.5, 0.32))
    tyres(m, h, [0.7, 0.2, -0.3], zdrop=0.1, r=0.25)
    return m, h, {'reg': (0.7, 0.7), 'cleats': (0.85, -0.85)}

@model('guardia_costiera', 'taxi', 'plastic', 'inboard', [], [L((0.94, 0.94, 0.93), (0.85, 0.12, 0.05), D=(0.06, 0.06, 0.08))], count=3)
def guardia_costiera(lod=False):
    h = std_v(10.8, 2.85, 1.05, 0.5)
    m = hull_only(h, lod); foredeck(m, h, 0.3, SA(0.7))
    house(m, -1.9, 1.6, 1.15, 0.95, 1.0, 2.3, [(1.45, SA(0.7)), (2.1, DARKGLASS), (2.3, SA(0.7))], rake=0.55, roof=col(0.95, 0.95, 0.94, 0.5), roof_over=0.06, pillars=(0.0, 0.25, 0.5, 0.75), lod=lod)
    if lod: return m, h, {}
    lightbar(m, 0.9, 2.4, 1.6)
    for s in (1, -1): m.cyl((-1.6, s * 1.05, 1.05), (-1.8, s * 1.0, 2.9), 0.045, STAINLESS, segs=6)
    m.cyl((-1.8, -1.0, 2.9), (-1.8, 1.0, 2.9), 0.045, STAINLESS, segs=6)
    m.box((-1.8, 0, 2.97), (0.08, 0.6, 0.04), col(0.92, 0.92, 0.9, 0.5))
    hull_band(m, h, 0.22, 0.5, 0.1, 0.98, col(0.85, 0.12, 0.05, 0.6), slant=-0.35, nf=10)
    for k, c in enumerate([(0.1, 0.5, 0.2), (0.95, 0.95, 0.93), (0.8, 0.08, 0.06)]):
        f0 = 0.53 + k * 0.04
        hull_band(m, h, f0, f0 + 0.035, 0.1, 0.98, col(*c, 0.6), slant=-0.35, nf=2)
    hull_text(m, h, 'costiera', -0.35, 0.58, 0.78, 3.8)
    floor(m, h, 0.5, -0.95, -0.36, SC(0.2)); rubrail(m, h, RUBBER, r=0.06, dz=-0.06)
    return m, h, {'reg': (0.85, 0.65), 'cleats': (0.8, -0.85)}

# ====================================================================== round 4 (the critic's third notes)
TINT = col(0.32, 0.4, 0.44, 0.97)

@model('barchino_alu', 'barchino', 'steel', 'outboard', [15, 20, 25, 40], [L((0.78, 0.8, 0.82), (0.78, 0.8, 0.82), C=(0.7, 0.72, 0.74), D=(0.78, 0.8, 0.82), gA=0.92, gB=0.92), L((0.2, 0.3, 0.22), (0.78, 0.8, 0.82), C=(0.7, 0.72, 0.74), D=(0.2, 0.3, 0.22), gA=0.3, gB=0.92)], count=3)
def barchino_alu(lod=False):
    """an aluminium skiff: bare metal, hard-chine flat panels, a blunt upswept bow, pressed strakes and rivet lines"""
    h = Hull(4.4, 1.7, 0.58, 0.18, 'v', ('point', 'transom'), (0.3, 0.03), sw=0.92, fine=4.0, deadrise=0.1)
    m = hull_only(h, lod, stripe=None)
    if lod: return m, h, {}
    floor(m, h, 0.05, -0.92, 0.85, SC(0.15))
    for f in (0.5, -0.1, -0.75): thwart(m, h, f, 0.32, SC(0.4), w=0.3)
    for t in (0.55, 0.72, 0.88): hull_band(m, h, -0.97, 0.9, t, t + 0.012, col(0.6, 0.62, 0.65, 0.9), nf=6)
    for k in range(10):
        f = -0.88 + k * 0.19
        for t in (0.35, 0.95):
            for s in (1, -1):
                x, y, z = h.section(f, t); m.box((x, s * (y + 0.006), z), (0.007, 0.004, 0.007), col(0.5, 0.52, 0.55, 0.6))
    gunwale_cap(m, h, col(0.7, 0.72, 0.75, 0.9), w=0.045)
    return m, h, ob_ex(h)

@model('bowrider_60', 'lancia', 'plastic', 'outboard', [115, 150], WHITE_L, count=3)
def bowrider_60(lod=False):
    """a bowrider: the open bow with a U lounge, a split tinted windscreen with the walk-through, twin consoles"""
    h = std_v(6.0, 2.35, 0.78, 0.35, rise=(0.18, 0.03))
    m = hull_only(h, lod)
    if lod: return m, h, {}
    dz = 0.2; floor(m, h, dz, -0.92, 0.9, SC(0.15))
    for s in (-1, 1):
        for k in range(5):
            f = 0.4 + k * 0.11; x = f * h.L / 2; w = h.hb(f) * 0.75
            m.box((x, s * max(w - 0.18, 0.1), dz + 0.24), (0.17, 0.17, 0.22), SF())
            m.box((x, s * max(w - 0.04, 0.1), dz + 0.5), (0.17, 0.05, 0.1), SF())
        m.box((0.25, s * 0.62, dz + 0.45), (0.3, 0.3, 0.45), WHITE)
        def P(u, v, s=s):
            yy = s * (0.22 + 0.75 * u); xx = 0.6 - 0.25 * u * u - 0.3 * v
            return (xx, yy, dz + 0.9 + 0.32 * v)
        surface(m, P, 6, 1, TINT, closed_u=False)
        m.tube([P(i / 6, 1.0) for i in range(7)], 0.014, STAINLESS, segs=5)
    helm(m, 0.25, dz, 0.45, 0.8)
    m.box((-1.9, 0, dz + 0.25), (0.35, 0.95, 0.15), SF()); m.box((-2.15, 0, dz + 0.55), (0.08, 0.95, 0.22), SF())
    rubrail(m, h, SB(0.5), r=0.03)
    for s in (1, -1): rail(m, sheer_pts(h, 0.55, 0.96, s, 4, dz=0.03), 0.25)
    return m, h, ob_ex(h)

@model('daycruiser_95', 'taxi', 'plastic', 'inboard', [], [L((0.08, 0.12, 0.25), (0.75, 0.77, 0.8), C=(0.85, 0.85, 0.82), gA=0.85), L((0.35, 0.37, 0.4), (0.92, 0.92, 0.9), C=(0.85, 0.85, 0.82), gA=0.85)], count=3)
def daycruiser_95(lod=False):
    """a sporty day cruiser: a dark hull with long hull windows, a raised white deckhouse with dark side glazing and a
    raked windscreen, a hardtop over the helm, the aft cockpit with its U settee, a bow rail and a teak swim platform"""
    h = std_v(9.5, 3.0, 1.1, 0.55, fine=2.7)
    m = hull_only(h, lod, stripe=None); foredeck(m, h, -0.25, col(0.92, 0.92, 0.9, 0.7), camber=0.08)
    house(m, -0.5, 3.2, 1.25, 0.6, 1.05, 1.7, [(1.35, col(0.92, 0.92, 0.9, 0.7)), (1.6, DARKGLASS), (1.7, col(0.92, 0.92, 0.9, 0.7))], rake=2.0, tumble=0.25, crown=0.05, roof=col(0.92, 0.92, 0.9, 0.7), n=4.0, lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.5, -0.95, -0.15, TEAK)
    screen(m, -0.45, 1.3, 1.65, 0.45, 0.6, 0.5, at=TINT)
    helm(m, -1.0, 0.5, 0.55, 1.0)
    for s in (1, -1): m.cyl((-1.3, s * 1.25, 1.05), (-1.9, s * 1.15, 2.35), 0.06, col(0.92, 0.92, 0.9, 0.7), segs=8)
    m.box((-1.25, 0, 2.38), (0.95, 1.25, 0.05), col(0.92, 0.92, 0.9, 0.7))
    # the U settee and its table
    m.box((-3.8, 0, 0.75), (0.25, 1.2, 0.22), SF()); m.box((-4.0, 0, 1.05), (0.06, 1.2, 0.25), SF())
    for s in (1, -1): m.box((-2.9, s * 1.05, 0.75), (0.75, 0.2, 0.22), SF())
    m.cyl((-2.9, 0, 0.55), (-2.9, 0, 0.95), 0.04, STAINLESS, segs=6); m.box((-2.9, 0, 0.97), (0.45, 0.35, 0.02), TEAK)
    m.box((-4.95, 0, 0.18), (0.3, 1.35, 0.04), TEAK)
    for s in (1, -1): rail(m, sheer_pts(h, 0.15, 0.96, s, 8, dz=0.03), 0.5)
    hull_band(m, h, -0.25, 0.35, 0.74, 0.8, DARKGLASS, nf=6)
    return m, h, {'reg': (0.55, 0.8), 'cleats': (0.8, -0.85)}

@model('kayak', 'sciopon', 'plastic', 'row', [], [L((0.95, 0.45, 0.05), (0.1, 0.1, 0.1)), L((0.9, 0.8, 0.1), (0.1, 0.1, 0.1)), L((0.15, 0.55, 0.75), (0.1, 0.1, 0.1)), L((0.85, 0.15, 0.1), (0.1, 0.1, 0.1))], count=4)
def kayak(lod=False):
    """a touring double kayak: two open cockpits with a grey coaming, a seat and backrest inside each, round hatches,
    deck lines, a white paddle on deck"""
    h = Hull(4.6, 0.7, 0.3, 0.12, 'round', ('point', 'point'), (0.12, 0.1), sw=0.6, fine=1.7)
    m = Mesh(); loft(m, h, 48 if not lod else 12, 14 if not lod else 4, inner=False, stripe=None, lod=lod)
    foredeck(m, h, -1.0, SA(0.7), camber=0.1, n=30, lift=0.0)
    if lod: return m, h, {}
    for xc in (0.5, -0.6):
        def R(u, v, xc=xc):
            x, y = outline(u, xc - 0.44, xc + 0.44, 0.26, 0.23, 3.0); k = 1.0 - 0.1 * v
            return (xc + (x - xc) * k, y * k, 0.43 - 0.01 * v)
        surface(m, R, 24, 1, col(0.35, 0.36, 0.38, 0.4))
        def I(u, v, xc=xc):
            x, y = outline(u, xc - 0.39, xc + 0.39, 0.22, 0.2, 3.0)
            return (x, y, 0.42 - 0.24 * v)
        surface(m, I, 24, 1, col(0.12, 0.12, 0.13, 0.2), flip=True)
        m.box((xc - 0.08, 0, 0.2), (0.22, 0.16, 0.025), col(0.25, 0.27, 0.3, 0.3))
        m.box((xc - 0.3, 0, 0.32), (0.03, 0.17, 0.12), col(0.25, 0.27, 0.3, 0.3), pitch=0.3)
    for xc in (1.45, -1.55): m.cyl((xc, 0, 0.36), (xc, 0, 0.39), 0.13, BLACK, segs=16)
    for s in (1, -1):
        m.tube([(0.95, s * 0.2, 0.37), (1.4, s * 0.15, 0.365), (1.9, s * 0.08, 0.35)], 0.006, BLACK, segs=3)
        m.tube([(-1.05, s * 0.2, 0.37), (-1.5, s * 0.15, 0.365), (-2.0, s * 0.08, 0.35)], 0.006, BLACK, segs=3)
    m.cyl((-1.3, 0.14, 0.41), (1.2, 0.14, 0.41), 0.016, col(0.9, 0.9, 0.88, 0.4), segs=6)
    for x in (-1.45, 1.35): m.box((x, 0.14, 0.415), (0.22, 0.08, 0.006), col(0.95, 0.95, 0.92, 0.5))
    return m, h, {'reg': (0.6, 0.25), 'cleats': (0.8, -0.8)}

@model('sanpierota', 'topa', 'wood', 'outboard', [6, 9.9, 15], [L((0.06, 0.06, 0.07), (0.85, 0.65, 0.15), C=(0.62, 0.48, 0.3), gA=0.4), L((0.55, 0.12, 0.06), (0.9, 0.85, 0.7), C=(0.62, 0.48, 0.3), gA=0.4), L((0.15, 0.3, 0.45), (0.9, 0.85, 0.7), C=(0.62, 0.48, 0.3), gA=0.4)], count=3)
def sanpierota(lod=False):
    """the sanpierota: a lug sail ('vela al terzo') on a raked yard rising aft, a trapezoid ochre sail with a red emblem;
    the deep sanpierota rudder and tiller"""
    h = Hull(7.2, 1.9, 0.6, 0.22, 'flat', ('point', 'transom'), (0.45, 0.08), sw=0.6, fine=1.7, flare=0.2)
    m = hull_only(h, lod, stripe=(-0.08, -0.03), interior=col(0.36, 0.25, 0.15, 0.25))
    foredeck(m, h, 0.72, wood(0.55, 0.42, 0.26))
    if lod: return m, h, {}
    floor(m, h, 0.06, -0.9, 0.7, wood(0.6, 0.47, 0.3), inset=0.1)
    frames(m, h); gunwale_cap(m, h, SB(0.6))
    thwart(m, h, 0.3, 0.34, TEAK); thwart(m, h, -0.45, 0.34, TEAK)
    mx = 1.5            # +x is the bow: the yard's peak rises aft (toward -x)
    m.cyl((mx, 0, 0.06), (mx, 0, 4.2), 0.05, wood(0.6, 0.45, 0.28), segs=8)
    sail = col(0.86, 0.5, 0.1, 0.05)
    a = (mx + 0.55, 0, 3.4); b = (mx - 1.9, 0, 4.6); c = (mx - 2.2, 0, 0.95); d = (mx + 0.45, 0, 0.9)
    for s, q in ((0.012, (a, b, c, d)), (-0.012, (d, c, b, a))):
        m.quad(*[(p[0], s, p[2]) for p in q], sail)
    m.cyl((mx + 0.65, 0.03, 3.35), (mx - 2.0, 0.03, 4.65), 0.03, wood(0.6, 0.45, 0.28), segs=5)
    m.cyl((mx + 0.5, 0.03, 0.9), (mx - 2.25, 0.03, 0.95), 0.03, wood(0.6, 0.45, 0.28), segs=5)
    for s in (1, -1):
        def P(u, v, s=s):
            a_ = 2 * math.pi * u; r = 0.35 * v
            return (mx - 0.85 + r * math.cos(a_), s * 0.02, 2.55 + r * math.sin(a_))
        surface(m, P, 16, 1, col(0.72, 0.1, 0.06, 0.05), flip=s < 0)
    x, y, z = h.section(-1.0, 1)
    m.box((x - 0.3, 0, z - 0.55), (0.32, 0.03, 0.62), wood(0.4, 0.28, 0.16))            # the deep rudder blade
    m.cyl((x - 0.05, 0, z + 0.05), (x + 0.9, 0, z + 0.25), 0.025, wood(0.6, 0.45, 0.28), segs=5)
    ex = ob_ex(h); ex['motor'] = (-h.L / 2, 0.6); return m, h, ex

@model('caorlina_regata', 'sciopon', 'wood', 'row', [], [L(c, (0.06, 0.06, 0.07), C=(0.7, 0.55, 0.36), D=c, gA=0.6) for c in LANE[:6]], count=6)
def caorlina_regata(lod=False):
    """the regatta caorlina: long, symmetric, both ends sweeping up steeply the same, six forcole, a dark rail on the
    lane colour"""
    m, h = row3(10.2, 1.85, 0.55, (1.35, 1.35), lod, fine=1.5, forc=(0.62, 0.36, 0.1, -0.16, -0.42, -0.66), seats=(0.5, 0.25, 0.0, -0.25, -0.5), deck_f=0.8, aft_deck=-0.8)
    if not lod:
        for i, f in enumerate((0.62, 0.36, 0.1, -0.16, -0.42, -0.66)):        # the forcole on the near side too
            x, y, z = h.section(f, 1); s = -1 if i % 2 == 0 else 1
            forcola2(m, x, s * (y - 0.02), z + 0.02, s)
    return m, h, {'reg': (0.5, 0.35), 'cleats': (0.8, -0.8)}

@model('pupparino_regata', 'sciopon', 'wood', 'row', [], lane_liveries()[3:9], count=6)
def pupparino_regata(lod=False):
    """the pupparino: asymmetric, the stern rising tall and flaring with the poppiere's deck on it, a narrow low bow;
    one forcola aft, one forward of midships"""
    m, h = row3(8.5, 1.25, 0.45, (0.22, 1.7), lod, curve=0.05, fine=1.3, flare=0.26, forc=(0.18, -0.72), deck_f=0.88, aft_deck=-0.68)
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('batela', 'sandolo', 'wood', 'row', [], [L((0.04, 0.035, 0.03), (0.95, 0.85, 0.3), C=(0.55, 0.4, 0.24), D=(0.04, 0.035, 0.03), gA=0.4), L((0.04, 0.035, 0.03), (0.75, 0.12, 0.08), C=(0.55, 0.4, 0.24), D=(0.04, 0.035, 0.03), gA=0.4), L((0.04, 0.035, 0.03), (0.1, 0.4, 0.6), C=(0.55, 0.4, 0.24), D=(0.04, 0.035, 0.03), gA=0.4)], count=3)
def batela(lod=False):
    """the batela a coa de gambero: tarred black, a low bow, and the stern sweeping up and fanning out wide and flat,
    a raised flattish 'shrimp tail' with its own deck; two rowing positions"""
    m, h = row3(7.4, 1.65, 0.5, (0.3, 1.25), lod, ends=('point', 'transom'), sw=0.85, fine=1.8, flare=0.38, forc=(0.3, -0.5, 0.05), seats=(0.1, -0.3), deck_f=0.85, aft_deck=-0.78)
    if not lod:
        x, y, z = h.section(-1.0, 1)
        m.box((x - 0.02, 0, z - 0.1), (0.03, y * 1.0, 0.09), SB(0.6))
        for i, f in enumerate((0.3, -0.5)):
            xx, yy, zz = h.section(f, 1); s = -1 if i == 0 else 1
            forcola2(m, xx, s * (yy - 0.02), zz + 0.02, s)
    return m, h, {'reg': (0.5, 0.35), 'cleats': (0.8, -0.8)}

@model('peata', 'barge', 'wood', 'inboard', [], [L((0.05, 0.045, 0.04), (0.55, 0.42, 0.25), C=(0.45, 0.36, 0.26), D=(0.04, 0.035, 0.03), gA=0.25)], count=2)
def peata(lod=False):
    """the peata: a long, flat, boxy tarred barge, flat sheer amidships, the ends raked and raised; a canvas 'tiemo'
    shelter with a curved roof aft, the long sweeps' forcole, a stern rudder"""
    h = Hull(15.0, 3.9, 1.2, 0.6, 'flat', ('point', 'point'), (0.75, 0.6), sw=0.9, fine=3.2, flare=0.08)
    m = hull_only(h, lod, stripe=(-0.1, -0.03), interior=col(0.32, 0.24, 0.16, 0.2))
    if lod: return m, h, {}
    floor(m, h, 0.3, -0.85, 0.85, wood(0.45, 0.36, 0.25), inset=0.12)
    frames(m, h, every=0.9)
    gunwale_cap(m, h, wood(0.35, 0.26, 0.17), w=0.1)
    # the tiemo: canvas on hoops over the after part
    def T(u, v):
        x = lerp(-6.4, -4.2, v); a_ = math.pi * u
        return (x, 1.4 * math.cos(a_), 1.2 + 1.0 * math.sin(a_))
    surface(m, T, 12, 3, col(0.55, 0.5, 0.4, 0.05), closed_u=False)
    surface(m, T, 12, 3, col(0.55, 0.5, 0.4, 0.05), closed_u=False, flip=True)
    for k in range(4):
        x = -6.4 + k * 0.73
        m.tube([(x, 1.4 * math.cos(math.pi * j / 10), 1.2 + 1.02 * math.sin(math.pi * j / 10)) for j in range(11)], 0.02, wood(0.4, 0.3, 0.2), segs=4, caps=False)
    for k in range(5):
        m.cyl((-2.0 + k * 1.1, 0.6, 0.32), (-2.0 + k * 1.1, 0.6, 1.1), 0.32, wood(0.55, 0.4, 0.24), segs=10)
        m.box((-2.0 + k * 1.1, -0.7, 0.55), (0.45, 0.35, 0.25), col(0.75, 0.68, 0.52, 0.05))
    for i, f in enumerate((0.55, -0.4)):
        x, y, z = h.section(f, 1); forcola2(m, x, (y - 0.03) * (1 if i == 0 else -1), z + 0.03, 1, h_=0.7)
    x, y, z = h.section(-1.0, 1)
    m.box((x - 0.35, 0, z - 0.8), (0.4, 0.04, 0.75), wood(0.35, 0.25, 0.15))
    m.cyl((x - 0.1, 0, z + 0.1), (x + 1.3, 0, z + 0.3), 0.04, wood(0.5, 0.36, 0.2), segs=5)
    tyres(m, h, [0.4, -0.1, -0.5], zdrop=0.15)
    return m, h, {'reg': (0.7, 0.85), 'cleats': (0.8, -0.8)}

GOZZO_L = [L((0.92, 0.92, 0.9), (0.15, 0.3, 0.55), C=(0.62, 0.48, 0.3)), L((0.25, 0.45, 0.6), (0.92, 0.92, 0.9), C=(0.62, 0.48, 0.3)), L((0.9, 0.88, 0.8), (0.6, 0.1, 0.06), C=(0.62, 0.48, 0.3))]

@model('gozzo_60', 'topa', 'wood', 'inboard', [], GOZZO_L, count=3)
def gozzo_60(lod=False):
    """the gozzo: a fine pointed canoe stern, a strong sheer sweeping up to a tall stem post, an engine box, benches"""
    h = Hull(6.0, 2.2, 0.75, 0.42, 'round', ('point', 'point'), (0.55, 0.45), sw=0.8, fine=1.5)
    m = hull_only(h, lod, interior=wood(0.6, 0.47, 0.3))
    foredeck(m, h, 0.65, wood(0.62, 0.48, 0.3))
    if lod: return m, h, {}
    floor(m, h, 0.15, -0.78, 0.65, TEAK)
    engine_hatch(m, -0.6, 0.15, 0.9, 1.0)
    thwart(m, h, 0.3, 0.48, TEAK); thwart(m, h, -0.7, 0.5, TEAK, w=0.5)
    for f in (1.0, -1.0):
        x, y, z = h.section(f, 1); sx = 1 if f > 0 else -1
        m.cyl((x - 0.03 * sx, 0, z - 0.1), (x + 0.06 * sx, 0, z + 0.4), 0.05, wood(0.55, 0.4, 0.22), segs=6)
    rubrail(m, h, wood(0.5, 0.33, 0.18), r=0.035)
    canopy(m, -2.0, -0.9, 0.85, 0.8, 1.1, SE(0.1), wood(0.6, 0.45, 0.28))
    return m, h, {'reg': (0.55, 0.55), 'cleats': (0.8, -0.8)}

@model('gozzo_cabinato_75', 'topa', 'wood', 'inboard', [], GOZZO_L[:2], count=2)
def gozzo_cabinato_75(lod=False):
    """a cabin gozzo: the canoe stern and sheer of the gozzo, a small square cabin forward with a flat glazed front and
    side windows, the helm behind its windscreen"""
    h = Hull(7.5, 2.6, 0.85, 0.48, 'round', ('point', 'point'), (0.55, 0.42), sw=0.8, fine=1.5)
    m = hull_only(h, lod, interior=wood(0.6, 0.47, 0.3))
    foredeck(m, h, 0.45, wood(0.62, 0.48, 0.3))
    house(m, 0.0, 1.9, 0.9, 0.75, 0.82, 1.75, [(1.2, SA(0.6)), (1.6, GLASS), (1.75, SA(0.6))], rake=0.15, tumble=0.06, roof=wood(0.6, 0.45, 0.28), roof_over=0.05, n=9.0, pillars=(0.0, 0.2, 0.3, 0.5, 0.7, 0.8), lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.2, -0.78, 0.0, TEAK)
    engine_hatch(m, -1.0, 0.2, 1.0, 1.1)
    helm(m, -0.2, 0.2, 0.45, 0.8)
    for f in (1.0, -1.0):
        x, y, z = h.section(f, 1); sx = 1 if f > 0 else -1
        m.cyl((x - 0.03 * sx, 0, z - 0.1), (x + 0.06 * sx, 0, z + 0.4), 0.05, wood(0.55, 0.4, 0.22), segs=6)
    rubrail(m, h, wood(0.5, 0.33, 0.18), r=0.04)
    return m, h, {'reg': (0.55, 0.6), 'cleats': (0.8, -0.8)}

@model('topetta', 'topa', 'wood', 'outboard', [15, 20, 25], [L((0.12, 0.22, 0.3), (0.85, 0.85, 0.82), C=(0.62, 0.48, 0.3)), L((0.85, 0.82, 0.72), (0.5, 0.12, 0.08), C=(0.62, 0.48, 0.3)), L((0.3, 0.4, 0.3), (0.85, 0.75, 0.3), C=(0.62, 0.48, 0.3))], count=3)
def topetta(lod=False):
    """a small topa: a high, near-vertical stem, a clean square transom with a motor board, a wooden interior"""
    h = Hull(6.2, 2.0, 0.62, 0.3, 'round', ('point', 'transom'), (0.6, 0.0), sw=0.75, fine=1.6)
    m = hull_only(h, lod, interior=wood(0.6, 0.47, 0.3))
    foredeck(m, h, 0.72, wood(0.6, 0.45, 0.28))
    if lod: return m, h, {}
    floor(m, h, 0.04, -0.9, 0.72, wood(0.58, 0.46, 0.3))
    thwart(m, h, 0.35, 0.38, TEAK); thwart(m, h, -0.4, 0.38, TEAK)
    x, y, z = h.section(1.0, 1)
    m.cyl((x - 0.02, 0, z - 0.2), (x + 0.02, 0, z + 0.3), 0.045, wood(0.5, 0.36, 0.2), segs=6)
    x, y, z = h.section(-1.0, 1)
    m.box((x - 0.012, 0, z - 0.2), (0.012, y * 0.98, 0.2), SB(0.6))                     # the transom board, painted
    m.box((x + 0.06, 0, z - 0.12), (0.06, 0.32, 0.12), wood(0.5, 0.36, 0.2))
    rubrail(m, h, wood(0.5, 0.33, 0.18), r=0.03)
    ex = ob_ex(h); ex['motor'] = (-h.L / 2, z - 0.02); return m, h, ex

@model('pescatore_laguna', 'topa', 'wood', 'outboard', [25, 40, 60], [L((0.12, 0.2, 0.28), (0.85, 0.85, 0.82), C=(0.55, 0.45, 0.32), gA=0.3), L((0.6, 0.6, 0.58), (0.3, 0.1, 0.08), C=(0.55, 0.45, 0.32), gA=0.3), L((0.2, 0.32, 0.25), (0.85, 0.75, 0.3), C=(0.55, 0.45, 0.32), gA=0.3)], count=3)
def pescatore_laguna(lod=False):
    """a lagoon fishing boat: nets heaped forward, a stack of cogolli (the funnel nets on hoops), wicker baskets, a
    winch, a long pole and a rudder"""
    h = Hull(7.4, 2.3, 0.65, 0.3, 'flat', ('point', 'transom'), (0.4, 0.06), sw=0.75, fine=1.8, flare=0.18)
    m = hull_only(h, lod, interior=col(0.4, 0.3, 0.2, 0.2))
    foredeck(m, h, 0.7, wood(0.52, 0.4, 0.26))
    if lod: return m, h, {}
    floor(m, h, 0.05, -0.9, 0.7, wood(0.5, 0.4, 0.28), inset=0.1)
    frames(m, h, every=0.6)
    nets(m, 0.9, 0.05, 1.3)
    for k in range(3):                                                       # cogolli: hoop nets stacked
        for j in range(5):
            x = -0.6 - k * 0.55; r = 0.32 - j * 0.04
            m.tube([(x - j * 0.09, 0.45 + r * math.cos(a), 0.4 + r * math.sin(a)) for a in [2 * math.pi * i / 12 for i in range(13)]], 0.01, col(0.35, 0.3, 0.2, 0.1), segs=3, caps=False)
    for k in range(3): m.cyl((-1.0 - k * 0.5, -0.6, 0.06), (-1.0 - k * 0.5, -0.6, 0.4), 0.2, col(0.6, 0.48, 0.28, 0.05), segs=10)   # baskets
    m.box((-2.2, -0.45, 0.4), (0.3, 0.25, 0.3), col(0.35, 0.4, 0.45, 0.3)); m.cyl((-2.2, -0.75, 0.7), (-2.2, -0.15, 0.7), 0.1, DARK, segs=10)
    m.cyl((2.5, 0.75, 0.75), (-3.5, 0.7, 0.8), 0.03, wood(0.6, 0.48, 0.3), segs=5)                                                 # the pole
    x, y, z = h.section(-1.0, 1)
    m.box((x - 0.25, 0.5, z - 0.4), (0.25, 0.025, 0.45), wood(0.4, 0.28, 0.16))
    tyres(m, h, [0.3, -0.4], zdrop=0.15, r=0.16)
    rubrail(m, h, wood(0.45, 0.32, 0.18), r=0.035)
    return m, h, ob_ex(h)

# ====================================================================== round 5 (the critic's fourth notes)
LANE_DARK = [L(c, (0.06, 0.06, 0.07), C=(0.7, 0.55, 0.36), D=c, gA=0.6) for c in LANE]

def both_forcole(m, h, fs, h_=0.55):
    for i, f in enumerate(fs):
        x, y, z = h.section(f, 1)
        for s in (1, -1): forcola2(m, x, s * (y - 0.02) + h.yoff(f), z + 0.02, s, h_=h_)

@model('gondolino', 'sciopon', 'wood', 'row', [], LANE_DARK[:6], count=6)
def gondolino(lod=False):
    """the racing gondolino: slim, asymmetric and curved, in its lane colour; decked fore and aft, a short open well for
    the two rowers; a thin regatta ferro on the bow"""
    m, h = row3(10.5, 1.15, 0.4, (0.9, 1.05), lod, curve=0.08, fine=1.5, deck_f=0.35, aft_deck=-0.4)
    if not lod:
        both_forcole(m, h, (0.28, -0.38))
        x, y, z = h.section(1.0, 1)
        m.plate([(x - 0.04, z - 0.25), (x + 0.08, z - 0.25), (x + 0.12, z + 0.1), (x + 0.08, z + 0.38), (x + 0.02, z + 0.4), (x - 0.02, z + 0.1)], -0.008, 0.008, STEEL, y=h.yoff(1.0))
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('pupparino_regata', 'sciopon', 'wood', 'row', [], LANE_DARK[3:9], count=6)
def pupparino_regata(lod=False):
    """the pupparino: a fuller stern that sweeps up with volume to a small stern deck, a low bow, two forcole, a dark
    cap rail on the lane colour"""
    m, h = row3(8.5, 1.3, 0.45, (0.25, 1.1), lod, curve=0.05, fine=1.9, flare=0.22, deck_f=0.82, aft_deck=-0.62)
    if not lod: both_forcole(m, h, (0.2, -0.55))
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('sandolo_regata', 'sandolo', 'wood', 'row', [], [L(None, (0.85, 0.1, 0.08), C=(0.7, 0.55, 0.36), D=(0.5, 0.3, 0.15), gA=0.8), L(None, (0.1, 0.3, 0.7), C=(0.7, 0.55, 0.36), D=(0.5, 0.3, 0.15), gA=0.8), L(None, (0.1, 0.5, 0.2), C=(0.7, 0.55, 0.36), D=(0.5, 0.3, 0.15), gA=0.8)], count=3)
def sandolo_regata(lod=False):
    """the racing sandolo: flat and low, small raised points at both ends with short end decks, a coloured cap rail"""
    m, h = row3(8.6, 1.4, 0.38, (0.3, 0.35), lod, fine=1.8, flare=0.3, seats=(-0.1,), deck_f=0.78, aft_deck=-0.8)
    if not lod:
        both_forcole(m, h, (0.35, -0.55))
        hull_band(m, h, -0.95, 0.95, 0.86, 0.95, SB(0.7))
    return m, h, {'reg': (0.5, 0.3), 'cleats': (0.8, -0.8)}

@model('caorlina_regata', 'sciopon', 'wood', 'row', [], LANE_DARK[:6], count=6)
def caorlina_regata(lod=False):
    """the regatta caorlina: long and low, both ends alike, rising into pointed upswept tips, six forcole, a dark cap
    rail and band on the lane colour"""
    m, h = row3(10.2, 1.8, 0.42, (0.75, 0.75), lod, fine=1.4, seats=(0.5, 0.25, 0.0, -0.25, -0.5), deck_f=0.82)
    if not lod:
        both_forcole(m, h, (0.62, 0.36, 0.1, -0.16, -0.42, -0.66))
        hull_band(m, h, -0.95, 0.95, 0.84, 0.95, SB(0.7))
    return m, h, {'reg': (0.5, 0.35), 'cleats': (0.8, -0.8)}

@model('batela', 'sandolo', 'wood', 'row', [], [L(None, (0.75, 0.12, 0.08), C=(0.62, 0.48, 0.3), D=(0.35, 0.22, 0.12), gA=0.7), L((0.2, 0.45, 0.65), (0.95, 0.85, 0.3), C=(0.62, 0.48, 0.3), D=(0.15, 0.3, 0.45)), L((0.95, 0.85, 0.3), (0.1, 0.3, 0.55), C=(0.62, 0.48, 0.3), D=(0.6, 0.5, 0.15))], count=3)
def batela(lod=False):
    """the batela a coa de gambero: a low fine bow; the stern rising in a gentle curve to a narrow, splayed 'shrimp
    tail' with a small poop deck; varnished or brightly painted, a contrasting rail; two forcole"""
    m, h = row3(7.4, 1.6, 0.48, (0.25, 0.75), lod, fine=1.8, flare=0.3, seats=(0.1, -0.3), deck_f=0.85, aft_deck=-0.8)
    if not lod:
        both_forcole(m, h, (0.3, -0.5))
        x, y, z = h.section(-1.0, 1)
        for s in (1, -1):                                          # the splayed tail: two little fins flaring out
            m.box((x + 0.12, s * 0.12, z - 0.05), (0.14, 0.08, 0.025), SB(0.7), yaw=s * 0.6, pitch=-0.25)
    return m, h, {'reg': (0.5, 0.35), 'cleats': (0.8, -0.8)}

def barrel(m, x, y, z, r=0.3, hh=0.8):
    def P(u, v):
        a_ = 2 * math.pi * u; rr = r * (0.85 + 0.15 * math.sin(math.pi * v))
        return (x + rr * math.cos(a_), y + rr * math.sin(a_), z + hh * v)
    surface(m, P, 12, 4, wood(0.55, 0.4, 0.24))
    for k in (0.15, 0.5, 0.85):
        rr = r * (0.85 + 0.15 * math.sin(math.pi * k)) + 0.008
        m.tube([(x + rr * math.cos(2 * math.pi * j / 12), y + rr * math.sin(2 * math.pi * j / 12), z + hh * k) for j in range(13)], 0.012, DARK, segs=3, caps=False)

@model('peata', 'barge', 'wood', 'inboard', [], [L((0.05, 0.045, 0.04), (0.55, 0.42, 0.25), C=(0.45, 0.36, 0.26), D=(0.04, 0.035, 0.03), gA=0.25)], count=2)
def peata(lod=False):
    """the peata: very beamy and heavy, straight sides, a flat bottom, a high blunt bow, tarred; hooped barrels and
    sacks; a canvas felze on hoops aft; forcole for the sweeps, a stern rudder"""
    h = Hull(15.0, 4.6, 1.25, 0.6, 'flat', ('point', 'point'), (1.0, 0.6), sw=0.92, fine=5.0, flare=0.06)
    m = hull_only(h, lod, stripe=(-0.1, -0.03), interior=col(0.32, 0.24, 0.16, 0.2))
    if lod: return m, h, {}
    floor(m, h, 0.3, -0.88, 0.88, wood(0.45, 0.36, 0.25), inset=0.12)
    frames(m, h, every=0.9)
    gunwale_cap(m, h, wood(0.35, 0.26, 0.17), w=0.12)
    def T(u, v):
        x = lerp(-6.4, -4.0, v); a_ = math.pi * u
        return (x, 1.7 * math.cos(a_), 1.25 + 1.05 * math.sin(a_))
    surface(m, T, 14, 3, col(0.6, 0.55, 0.42, 0.05), closed_u=False)
    surface(m, T, 14, 3, col(0.6, 0.55, 0.42, 0.05), closed_u=False, flip=True)
    for k in range(4):
        x = -6.4 + k * 0.8
        m.tube([(x, 1.72 * math.cos(math.pi * j / 10), 1.25 + 1.07 * math.sin(math.pi * j / 10)) for j in range(11)], 0.025, wood(0.4, 0.3, 0.2), segs=4, caps=False)
    for k in range(4): barrel(m, -2.4 + k * 1.0, 0.8, 0.32)
    for k in range(4): m.box((-2.4 + k * 1.0, -0.9, 0.55), (0.42, 0.32, 0.24), col(0.75, 0.68, 0.52, 0.05), yaw=0.1 * k)
    for k in range(3): m.box((2.0 + k * 0.9, 0, 0.6), (0.4, 1.2, 0.3), wood(0.6, 0.48, 0.3))
    both_forcole(m, h, (0.5, -0.45), h_=0.7)
    x, y, z = h.section(-1.0, 1)
    m.box((x - 0.35, 0, z - 0.8), (0.4, 0.04, 0.75), wood(0.35, 0.25, 0.15))
    m.cyl((x - 0.1, 0, z + 0.1), (x + 1.3, 0, z + 0.3), 0.04, wood(0.5, 0.36, 0.2), segs=5)
    return m, h, {'reg': (0.7, 0.85), 'cleats': (0.8, -0.8)}

@model('cantiere', 'barge', 'steel', 'inboard', [], [L((0.85, 0.62, 0.1), (0.15, 0.15, 0.15), D=(0.35, 0.12, 0.08), gA=0.2)], count=2)
def cantiere(lod=False):
    """a builder's pontoon: yellow, a raked bow, a full-width wheelhouse right aft, and a big hydraulic knuckle-boom
    crane (box-section booms, rams, pedestal, hook) amidships; rubble and timber"""
    h = Hull(14.0, 4.2, 1.0, 0.6, 'flat', ('point', 'transom'), (0.4, 0.08), sw=0.95, fine=1.25, flare=0.05)
    m = hull_only(h, lod, stripe=(-0.12, -0.04))
    house(m, -6.8, -5.0, 1.8, 1.8, 1.0, 3.2, [(2.2, col(0.92, 0.92, 0.9, 0.4)), (2.95, GLASS), (3.2, col(0.92, 0.92, 0.9, 0.4))], rake=0.05, tumble=0.0, n=8.0, roof=col(0.85, 0.62, 0.1, 0.4), roof_over=0.08, pillars=(0.0, 0.125, 0.25, 0.375, 0.5, 0.625, 0.75, 0.875), lod=lod)
    if lod: return m, h, {}
    floor(m, h, 0.85, -0.7, 0.8, col(0.35, 0.33, 0.3, 0.1))
    Y = col(0.95, 0.72, 0.1, 0.5)
    m.cyl((-2.8, 0, 0.9), (-2.8, 0, 1.3), 0.6, DARK, segs=16)                         # pedestal and slewing ring
    m.cyl((-2.8, 0, 1.3), (-2.8, 0, 2.3), 0.32, Y, segs=14)
    m.box((-2.8, 0, 2.5), (0.35, 0.3, 0.3), Y)
    m.box((-1.6, 0, 3.7), (0.18, 0.16, 1.5), Y, pitch=-0.75)                          # main boom, box section
    m.box((0.6, 0, 4.0), (1.6, 0.13, 0.13), Y, pitch=0.25)                            # outer boom
    m.cyl((-2.6, 0.2, 2.3), (-1.4, 0.2, 3.6), 0.07, CHROME, segs=6); m.cyl((-2.6, -0.2, 2.3), (-1.4, -0.2, 3.6), 0.07, CHROME, segs=6)   # rams
    m.cyl((2.15, 0, 3.6), (2.15, 0, 2.0), 0.01, BLACK, segs=3)
    m.box((2.15, 0, 1.92), (0.12, 0.08, 0.12), Y)
    m.tube([(2.15, 0, 1.75), (2.23, 0, 1.65), (2.15, 0, 1.57), (2.08, 0, 1.65)], 0.02, STEEL, segs=4, caps=False)
    def P(u, v):
        x, y = outline(u, 0.6, 4.6, 1.4, 1.3, 4.0); r = 1 - v
        return (2.6 + (x - 2.6) * r, y * r, 0.9 + 0.75 * math.sin(v * math.pi / 2) ** 0.7)
    surface(m, P, 18, 3, col(0.6, 0.55, 0.47, 0.05))
    for k in range(6): m.box((-1.0, -1.55, 1.0 + k * 0.08), (1.6, 0.25, 0.04), wood(0.62, 0.5, 0.32))
    tyres(m, h, [0.7, 0.2, -0.3], zdrop=0.1, r=0.25)
    return m, h, {'reg': (0.7, 0.7), 'cleats': (0.85, -0.85)}

@model('bowrider_60', 'lancia', 'plastic', 'outboard', [115, 150], WHITE_L, count=3)
def bowrider_60(lod=False):
    """a bowrider: a continuous wraparound framed windscreen, cushioned U lounge in the bow in its own colour, twin
    consoles, a rear bench"""
    h = std_v(6.0, 2.35, 0.78, 0.35, rise=(0.18, 0.03))
    m = hull_only(h, lod)
    if lod: return m, h, {}
    dz = 0.2; floor(m, h, dz, -0.92, 0.9, SC(0.15))
    for s in (-1, 1):
        for k in range(5):
            f = 0.4 + k * 0.11; x = f * h.L / 2; w = h.hb(f) * 0.75
            m.box((x, s * max(w - 0.18, 0.1), dz + 0.22), (0.16, 0.17, 0.18), SC(0.3))
            m.box((x, s * max(w - 0.18, 0.1), dz + 0.43), (0.15, 0.16, 0.05), SF())
            m.box((x, s * max(w - 0.04, 0.1), dz + 0.55), (0.15, 0.04, 0.12), SF())
        m.box((0.25, s * 0.62, dz + 0.45), (0.3, 0.3, 0.45), WHITE)
    screen(m, 0.65, 1.05, dz + 0.9, 0.32, 0.45, 0.35, at=TINT)
    helm(m, 0.25, dz, 0.45, 0.8)
    m.box((-1.9, 0, dz + 0.25), (0.35, 0.95, 0.15), SF()); m.box((-2.15, 0, dz + 0.55), (0.08, 0.95, 0.22), SF())
    rubrail(m, h, SB(0.5), r=0.03)
    for s in (1, -1): rail(m, sheer_pts(h, 0.55, 0.96, s, 4, dz=0.03), 0.25)
    return m, h, ob_ex(h)

@model('sanpierota', 'topa', 'wood', 'outboard', [4, 6], [L((0.06, 0.06, 0.07), (0.85, 0.65, 0.15), C=(0.62, 0.48, 0.3), gA=0.4), L((0.55, 0.12, 0.06), (0.9, 0.85, 0.7), C=(0.62, 0.48, 0.3), gA=0.4), L((0.15, 0.3, 0.45), (0.9, 0.85, 0.7), C=(0.62, 0.48, 0.3), gA=0.4)], count=3)
def sanpierota(lod=False):
    """the sanpierota: the lug sail on one side of the mast, the mast a third of the way back from its luff, the yard
    raked up towards the stern, ochre with a red sun; the deep rudder; a small outboard"""
    h = Hull(7.2, 1.9, 0.6, 0.22, 'flat', ('point', 'transom'), (0.45, 0.08), sw=0.6, fine=1.7, flare=0.2)
    m = hull_only(h, lod, stripe=(-0.08, -0.03), interior=col(0.36, 0.25, 0.15, 0.25))
    foredeck(m, h, 0.72, wood(0.55, 0.42, 0.26))
    if lod: return m, h, {}
    floor(m, h, 0.06, -0.9, 0.7, wood(0.6, 0.47, 0.3), inset=0.1)
    frames(m, h); gunwale_cap(m, h, SB(0.6))
    thwart(m, h, 0.3, 0.34, TEAK); thwart(m, h, -0.45, 0.34, TEAK)
    mx = 1.4
    m.cyl((mx, 0, 0.06), (mx, 0, 4.2), 0.05, wood(0.6, 0.45, 0.28), segs=8)
    sail = col(0.86, 0.5, 0.1, 0.05); sy = 0.09                                   # hung on the starboard side of the mast
    a = (mx + 0.9, 0, 3.25); b = (mx - 1.7, 0, 4.45); c = (mx - 2.0, 0, 0.95); d = (mx + 0.8, 0, 0.9)
    for s, q in ((sy + 0.008, (a, b, c, d)), (sy - 0.008, (d, c, b, a))):
        m.quad(*[(p[0], s, p[2]) for p in q], sail)
    m.cyl((mx + 1.0, sy + 0.03, 3.2), (mx - 1.8, sy + 0.03, 4.5), 0.03, wood(0.6, 0.45, 0.28), segs=5)
    m.cyl((mx + 0.85, sy + 0.03, 0.9), (mx - 2.05, sy + 0.03, 0.95), 0.03, wood(0.6, 0.45, 0.28), segs=5)
    for s in (1, -1):
        def P(u, v, s=s):
            a_ = 2 * math.pi * u; r = 0.33 * v
            return (mx - 0.5 + r * math.cos(a_), sy + s * 0.012, 2.5 + r * math.sin(a_))
        surface(m, P, 16, 1, col(0.72, 0.1, 0.06, 0.05), flip=s < 0)
    x, y, z = h.section(-1.0, 1)
    m.box((x - 0.3, 0, z - 0.55), (0.32, 0.03, 0.62), wood(0.4, 0.28, 0.16))
    m.cyl((x - 0.05, 0, z + 0.05), (x + 0.9, 0, z + 0.25), 0.025, wood(0.6, 0.45, 0.28), segs=5)
    ex = ob_ex(h); ex['motor'] = (-h.L / 2, 0.6); return m, h, ex
