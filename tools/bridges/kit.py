"""The bridges of Venice as parts: stone and brick arches with their steps, steel arches, wooden bridges on piles, built to the
measures of the real one. No size is ever stretched to fit: place.py asks for a bridge by its span, its two flights, width and rise.

Frame: x along the walkway (0 = the middle of the canal), y across, z up; mean water z = 0, quays G = 1.1.
A vertex is the game's twelve numbers: position, normal, sheet u v, 262 + layer (its own sheet times its own shade), shade r g b.
det 0 is the bridge as one sees it from a boat; 1 from about 60 m; 2 from about 250 m."""
import math, json, os
import numpy as np
G = 1.1
SHEET = json.load(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'sheet.json'))) if os.path.exists(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'sheet.json')) else None

class Out:
    def __init__(s): s.v = []; s.shade = 1.0; s.move = None
    def quad(s, p, mat, uv, n, sh=None):
        """four corners, going round; uv in metres on the material; n roughly where it faces; sh: a shade each or one for all"""
        S = SHEET['s'][mat]; W, H = SHEET['size']; mw, mh = S['w'], S['h']
        p = [np.array(q, float) for q in p]; nn = np.cross(p[1] - p[0], p[2] - p[0]) + np.cross(p[2] - p[0], p[3] - p[0]); l = np.linalg.norm(nn)
        if l < 1e-7: return
        nn /= l
        if nn @ np.array(n, float) < 0: p = p[::-1]; uv = uv[::-1]; nn = -nn; sh = sh[::-1] if isinstance(sh, (list, tuple)) and len(sh) == 4 else sh
        u0 = min(a[0] for a in uv); du = max(a[0] for a in uv) - u0
        if du >= mw: k = (mw - 0.02) / du; uv = [((a[0] - u0) * k + u0, a[1]) for a in uv]; du = mw - 0.02
        off = u0 - (u0 % max(1e-3, mw - du)); v_ = min(a[1] for a in uv)
        if mh < 5 and max(a[1] for a in uv) > S['v0'] + mh: dv = max(a[1] for a in uv) - v_; q = max(0, S['v0'] + (v_ * .37) % max(.01, mh - dv)) if dv < mh else S['v0']; uv = [(a[0], q + (a[1] - v_) * min(1, mh / max(dv, 1e-6))) for a in uv]
        t = [((S['x'] + 0.7 + (a[0] - off) / mw * (S['pw'] - 1.4)) / W, (S['y'] + 0.7 + (1 - min(1, max(0, (a[1] - S['v0']) / mh))) * (S['ph'] - 1.4)) / H) for a in uv]
        sh = sh if isinstance(sh, (list, tuple)) else [1.0 if sh is None else sh] * 4
        for i in (0, 1, 2, 0, 2, 3): c = sh[i] * s.shade; s.v.append((*p[i], *nn, *t[i], 262.0 + S['layer'], c, c, c))
    def box(s, x0, x1, y0, y1, z0, z1, mat, bottom=False, top=True, sh=1.0, skip=''):
        f = s.quad
        if top: f([(x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)], mat, [(x0, y0), (x1, y0), (x1, y1), (x0, y1)], (0, 0, 1), sh)
        if bottom: f([(x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0)], mat, [(x0, y0), (x1, y0), (x1, y1), (x0, y1)], (0, 0, -1), sh * .55)
        for y, k in ((y0, -1), (y1, 1)): f([(x0, y, z0), (x1, y, z0), (x1, y, z1), (x0, y, z1)], mat, [(x0, z0), (x1, z0), (x1, z1), (x0, z1)], (0, k, 0), sh)
        for x, k in ((x0, -1), (x1, 1)):
            if ('a' if k < 0 else 'b') not in skip: f([(x, y0, z0), (x, y1, z0), (x, y1, z1), (x, y0, z1)], mat, [(y0, z0), (y1, z0), (y1, z1), (y0, z1)], (k, 0, 0), sh)
    def beam(s, a, b, w, h, mat, sh=1.0, caps=False):
        """a straight member from a to b, w across (level), h deep"""
        a = np.array(a, float); b = np.array(b, float); d = b - a; L = np.linalg.norm(d)
        if L < 1e-4: return
        d /= L; r = np.cross(d, (0, 0, 1)); r = np.array((1., 0, 0)) if np.linalg.norm(r) < 1e-3 else r / np.linalg.norm(r); u = np.cross(r, d); r *= w / 2; u *= h / 2
        for q, n in (((-r - u, r - u), -u), ((-r + u, r + u), u), ((-r - u, -r + u), -r), ((r - u, r + u), r)):
            wd = np.linalg.norm(q[1] - q[0]); s.quad([a + q[0], b + q[0], b + q[1], a + q[1]], mat, [(0, 0), (L, 0), (L, wd), (0, wd)], n, sh * (.62 if n is u and False else 1))
        if caps:
            for e, n in ((a, -d), (b, d)): s.quad([e - r - u, e + r - u, e + r + u, e - r + u], mat, [(0, 0), (w, 0), (w, h), (0, h)], n, sh)
    def pile(s, x, y, z0, z1, r, mat, n=6, sh=1.0, lean=(0, 0), cap=True):
        for i in range(n):
            a, b = 2 * math.pi * i / n, 2 * math.pi * (i + 1) / n; ca, sa, cb, sb = math.cos(a) * r, math.sin(a) * r, math.cos(b) * r, math.sin(b) * r
            s.quad([(x + ca + lean[0], y + sa + lean[1], z0), (x + cb + lean[0], y + sb + lean[1], z0), (x + cb * .92, y + sb * .92, z1), (x + ca * .92, y + sa * .92, z1)], mat, [(z0, a * r), (z0, b * r), (z1, b * r), (z1, a * r)], (math.cos((a + b) / 2), math.sin((a + b) / 2), 0), [sh * .75, sh * .75, sh, sh])
        if cap: s.quad([(x - r * .8, y - r * .8, z1), (x + r * .8, y - r * .8, z1), (x + r * .8, y + r * .8, z1), (x - r * .8, y + r * .8, z1)], mat, [(0, 0), (r, 0), (r, r), (0, r)], (0, 0, 1), sh)
    def array(s): return np.array(s.v, np.float32)

FACES = {'istria': ('ashlar', 'stone'), 'brick': ('brick', 'stone'), 'worn': ('brickworn', 'stone'), 'ochre': ('ochre', 'stone'), 'pink': ('pink', 'stone')}
LADDER = 0.155

class Deck:
    """the walkway: from the left foot at -a over the steps to the level top and down to b; landings: extra level stretches in each flight"""
    def __init__(s, a, b, top, flat=None, landings=0, ramp=False, high=''):
        s.a, s.b, s.top, s.ramp = a, b, top, ramp; rise = top - G; n = max(1, round(rise / LADDER)) if not ramp else max(4, round(rise / 0.1)); s.n = n; s.r = rise / n; s.k = []          # the nosing line's corners, for walls and rails
        flat = flat if flat is not None else max(1.3, (a + b) * 0.16)
        s.f0 = s.f1 = flat / 2
        side = []
        for q in (a, b):
            run = q - flat / 2; tr = run / n; f = flat / 2; land = landings
            if tr > 0.40 and not landings and not ramp: land = 1 if tr < 0.62 else 2
            if tr > 0.40 and not ramp:
                rest = run - 0.36 * n
                if land: lw = min(1.6, rest / land * 0.75); f = q - 0.36 * n - lw * land
                else: lw = 0; f = q - 0.36 * n
                side.append((f, 0.36, land, lw))
            else: side.append((f, tr, 0, 0))
        s.side = side; s.treads = []         # x0, x1, z
        for e, (f, tr, land, lw) in zip((-1, 1), side):
            if high == ('a' if e < 0 else 'b'): s.k.append([(e * (a if e < 0 else b), top)]); (setattr(s, 'xl', -a) if e < 0 else setattr(s, 'xr', b)); continue
            q = a if e < 0 else b; x = q; z = G; groups = [n // (land + 1) + (1 if i < n % (land + 1) else 0) for i in range(land + 1)]; line = [(q, G)]
            for gi, m in enumerate(groups):
                for i in range(m): z += s.r; x1 = max(x - tr, 0.05); s.treads.append((e * x, e * x1, z, True)); x = x1
                line.append((x, z))
                if gi < land: x1 = x - lw; s.treads.append((e * x, e * x1, z, False)); x = x1; line.append((x, z))
            s.k.append([(e * p, h) for p, h in line]); (setattr(s, 'xl', -x) if e < 0 else setattr(s, 'xr', x))
        s.pts = s.k[0] + s.k[1][::-1]
    def z(s, x):
        p = s.pts
        if x <= p[0][0]: return p[0][1]
        for (x0, z0), (x1, z1) in zip(p, p[1:]):
            if x <= x1: return z0 + (z1 - z0) * (x - x0) / max(1e-6, x1 - x0)
        return p[-1][1]

def cuts(a, b, step, extra=()):
    n = max(1, math.ceil((b - a) / step)); x = sorted(set([round(a + (b - a) * i / n, 4) for i in range(n + 1)] + [round(e, 4) for e in extra if a < e < b])); return [k for i, k in enumerate(x) if i == 0 or k - x[i - 1] > 0.02 or k == x[-1]]

def steps(o, D, W, det, tread='tread', flat='paving', inner=0.0):
    w = W / 2 - inner
    def lvl(x0, x1, z, mat):
        x0, x1 = min(x0, x1), max(x0, x1); m = cuts(-w, w, 6.0)
        for y0, y1 in zip(m, m[1:]): o.quad([(x0, y0, z), (x1, y0, z), (x1, y1, z), (x0, y1, z)], mat, [(y0, x0), (y0, x1), (y1, x1), (y1, x0)], (0, 0, 1), .96)
    if det == 2:
        for (x0, z0), (x1, z1) in zip(D.pts, D.pts[1:]): o.quad([(x0, -w, z0), (x1, -w, z1), (x1, w, z1), (x0, w, z0)], 'paving', [(-w * .3, 0), (-w * .3, 1.2), (w * .3, 1.2), (w * .3, 0)], (0, 0, 1))
        return
    if D.ramp:
        for (x0, z0), (x1, z1) in zip(D.pts, D.pts[1:]):
            m = cuts(x0, x1, 1.0 if det == 0 else 4)
            for a, b in zip(m, m[1:]): za = z0 + (z1 - z0) * (a - x0) / (x1 - x0); zb = z0 + (z1 - z0) * (b - x0) / (x1 - x0); o.quad([(a, -w, za), (b, -w, zb), (b, w, zb), (a, w, za)], flat, [(-w, a), (-w, b), (w, b), (w, a)], (0, 0, 1))
        return
    for x0, x1, z, step in D.treads:
        e = 1 if x0 > 0 else -1; m = cuts(-w, w, 6.0)
        if step:
            for y0, y1 in zip(m, m[1:]):
                d = abs(x1 - x0); o.quad([(x0, y0, z), (x1, y0, z), (x1, y1, z), (x0, y1, z)], tread, [(y0, 0), (y0, d), (y1, d), (y1, 0)], (0, 0, 1))
                o.quad([(x0, y0, z - D.r), (x0, y1, z - D.r), (x0, y1, z), (x0, y0, z)], 'riser', [(y0, 0), (y1, 0), (y1, D.r), (y0, D.r)], (e, 0, 0), .86)
        else: lvl(x0, x1, z, flat)
    lvl(D.xl, D.xr, D.top, flat)

def masonry(o, S, D, W, H, face, det, ring=0.32, zs=None, cornice=True, ry=None, pointed=False, ringmat='ring'):
    """walls, arch ring and vault: S clear span, H the arch's crown over the water"""
    wall, trim = FACES[face]; a = S / 2; zs = max(0.15, H - a) if zs is None else zs; h = H - zs; R = (a * a + h * h) / (2 * h); cz = H - R
    def under(x): return cz + math.sqrt(max(R * R - x * x, 0)) if abs(x) < a else zs
    n = (18 if S > 9 else 14) if det == 0 else 9 if det == 1 else 6
    ang = math.asin(min(1, a / R)); 
    if h > R: ang = math.pi - ang
    arc = [R * math.sin(-ang + 2 * ang * i / n) for i in range(n + 1)] if h <= R else [-a + 2 * a * i / n for i in range(n + 1)]; arc[0] = -a; arc[-1] = a
    ys = W / 2
    # the two faces
    inn = cuts(-D.a, D.b, 1.6 if det == 0 else 6, [x for x, _ in D.pts] + arc + [-a - .5, a + .5, -a, a])
    for e in (-1, 1):
        for x0, x1 in zip(inn, inn[1:]):
            m = (x0 + x1) / 2; in_ = abs(m) < a; b0, b1 = (under(x0), under(x1)) if in_ else ((-0.55,) * 2 if abs(m) < a + .55 else (0.95,) * 2); t0, t1 = D.z(x0), D.z(x1)
            if t0 - b0 < .01 and t1 - b1 < .01: continue
            zc = 0.55                                       # a course where the damp ends, so that the shade can change there
            if b0 < zc < min(t0, t1) and det == 0 and abs(b0 - b1) < .01:
                o.quad([(x0, e * ys, b0), (x1, e * ys, b1), (x1, e * ys, zc), (x0, e * ys, zc)], wall, [(x0, b0), (x1, b1), (x1, zc), (x0, zc)], (0, e, 0), [.62, .62, .9, .9]); b0 = b1 = zc
            o.quad([(x0, e * ys, b0), (x1, e * ys, b1), (x1, e * ys, t1), (x0, e * ys, t0)], wall, [(x0, b0), (x1, b1), (x1, t1), (x0, t0)], (0, e, 0), [.92, .92, 1, 1])
        if det < 2:
            pr = 0.05; y = e * (ys + pr)
            up = lambda x: (x * (1 + ring / R), cz + (under(x) - cz) * (1 + ring / R))
            for i, (x0, x1) in enumerate(zip(arc, arc[1:])):
                (u0, w0), (u1, w1) = up(x0), up(x1); s0 = R * math.asin(max(-1, min(1, x0 / R))); s1 = R * math.asin(max(-1, min(1, x1 / R)))
                o.quad([(x0, y, under(x0)), (x1, y, under(x1)), (u1, y, w1), (u0, y, w0)], ringmat, [(s0, 0), (s1, 0), (s1, ring), (s0, ring)], (0, e, 0), [min(1, .62 + under(x0) * .3), min(1, .62 + under(x1) * .3)] * 2)
                if det == 0:
                    o.quad([(u0, y, w0), (u1, y, w1), (u1, e * ys, w1), (u0, e * ys, w0)], ringmat, [(s0, 0), (s1, 0), (s1, .05), (s0, .05)], (x0 + x1, 0, 1), 1)
                    o.quad([(x0, y, under(x0)), (x1, y, under(x1)), (x1, e * ys, under(x1)), (x0, e * ys, under(x0))], ringmat, [(s0, 0), (s1, 0), (s1, .05), (s0, .05)], (0, 0, -1), .6)
        if cornice and det < 2:
            xs = cuts(-D.a, D.b, 9, [x for x, _ in D.pts]); y = e * (ys + .045)
            for x0, x1 in zip(xs, xs[1:]):
                t0, t1 = D.z(x0) + .06, D.z(x1) + .06
                o.quad([(x0, y, t0 - .16), (x1, y, t1 - .16), (x1, y, t1), (x0, y, t0)], trim, [(x0, 0), (x1, 0), (x1, .16), (x0, .16)], (0, e, 0))
                if det == 0: o.quad([(x0, y, t0 - .16), (x1, y, t1 - .16), (x1, e * ys, t1 - .16), (x0, e * ys, t0 - .16)], trim, [(x0, 0), (x1, 0), (x1, .05), (x0, .05)], (0, 0, -1), .55)
                o.quad([(x0, y, t0), (x1, y, t1), (x1, e * (ys - .3), t1), (x0, e * (ys - .3), t0)], trim, [(x0, 0), (x1, 0), (x1, .3), (x0, .3)], (0, 0, 1))
    # the vault: darker towards the middle, light comes in from the sides
    vm = 'vaultstone' if face == 'istria' else 'vault'; cols = [-ys, -ys + min(1.0, W * .3), ys - min(1.0, W * .3), ys] if det == 0 else [-ys, ys]; dk = lambda y: .82 if abs(y) > ys - .01 else .56
    prof = [(-a, -0.55)] + [(x, under(x)) for x in arc] + [(a, -0.55)]; q = 0.0
    for (x0, z0), (x1, z1) in zip(prof, prof[1:]):
        l = math.hypot(x1 - x0, z1 - z0); wet = lambda z: .7 if z < .2 else 1
        for y0, y1 in zip(cols, cols[1:]): o.quad([(x0, y0, z0), (x1, y0, z1), (x1, y1, z1), (x0, y1, z0)], vm, [(y0, q % 2.2), (y0, q % 2.2 + l), (y1, q % 2.2 + l), (y1, q % 2.2)], (-(x0 + x1) * .5, 0, -1), [dk(y0) * wet(z0), dk(y0) * wet(z1), dk(y1) * wet(z1), dk(y1) * wet(z0)] if det == 0 else .6)
        q += l

def line(D, over=0.0): return [(-D.a - over, G)] * (over > 0 and D.pts[0][1] < G + .1) + D.pts + [(D.b + over, G)] * (over > 0)
def spans(D, every, over=0.0):
    """the parapet's bays: a pillar at every corner of the walkway's line, and between them when it is far"""
    p = line(D, over); out = []
    for (x0, z0), (x1, z1) in zip(p, p[1:]):
        if x1 - x0 < .05: continue
        k = max(1, round((x1 - x0) / every))
        for i in range(k): f0, f1 = i / k, (i + 1) / k; out.append((x0 + (x1 - x0) * f0, z0 + (z1 - z0) * f0, x0 + (x1 - x0) * f1, z0 + (z1 - z0) * f1))
    return out
def slab(o, x0, z0, x1, z1, y0, y1, lo, hi, mat, sh=1.0, bottom=False, us=0.0):
    """a piece of wall or rail that follows the slope"""
    q = o.quad
    for y, e in ((y0, -1), (y1, 1)): q([(x0, y, z0 + lo), (x1, y, z1 + lo), (x1, y, z1 + hi), (x0, y, z0 + hi)], mat, [(x0 + us, lo), (x1 + us, lo), (x1 + us, hi), (x0 + us, hi)], (0, e, 0), sh)
    q([(x0, y0, z0 + hi), (x1, y0, z1 + hi), (x1, y1, z1 + hi), (x0, y1, z0 + hi)], mat, [(x0, 0), (x1, 0), (x1, y1 - y0), (x0, y1 - y0)], (0, 0, 1), sh)
    if bottom: q([(x0, y0, z0 + lo), (x1, y0, z1 + lo), (x1, y1, z1 + lo), (x0, y1, z0 + lo)], mat, [(x0, 0), (x1, 0), (x1, y1 - y0), (x0, y1 - y0)], (0, 0, -1), sh * .6)

def balusters(o, D, W, det, h=0.98, every=2.6, gap=0.235, gothic=False, pil=.17, over=.25, tall=()):
    """a stone balustrade; gothic: the slender little columns of the Paglia"""
    B = spans(D, every, over)
    for e in (-1, 1):
        y = e * (W / 2 - .13)
        for x0, z0, x1, z1 in B:
            slab(o, x0, z0, x1, z1, y - .13, y + .13, .04, .17, 'stone'); slab(o, x0, z0, x1, z1, y - .15, y + .15, h - .15, h, 'stone', bottom=det == 0)
            if det == 2: slab(o, x0, z0, x1, z1, y - .05, y + .05, .17, h - .15, 'stone', .62); continue
            if det == 1:
                for g in (-1, 1): o.quad([(x0, y + g * .04, z0 + .17), (x1, y + g * .04, z1 + .17), (x1, y + g * .04, z1 + h - .15), (x0, y + g * .04, z0 + h - .15)], 'balfar', [(x0, 0), (x1, 0), (x1, .66), (x0, .66)], (0, g, 0))
                continue
            n = max(1, round((x1 - x0 - 2 * pil) / gap)); 
            for i in range(n):
                x = x0 + pil + (x1 - x0 - 2 * pil) * (i + .5) / n; z = z0 + (z1 - z0) * (x - x0) / (x1 - x0); lo = z + .17; hi = z + h - .15; m = lo + (hi - lo) * (.34 if not gothic else .82)
                rr = ((.045, lo), (.078, m), (.036, hi)) if not gothic else ((.05, lo), (.042, m), (.075, hi))
                for (r0, q0), (r1, q1) in zip(rr, rr[1:]):
                    for g, k in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                        A = lambda r, t: (x + (g * r if g else t * r), y + (k * r if k else t * r))
                        o.quad([(*A(r0, -1), q0), (*A(r0, 1), q0), (*A(r1, 1), q1), (*A(r1, -1), q1)], 'stone', [(i * .3, q0 - lo), (i * .3 + .12, q0 - lo), (i * .3 + .12, q1 - lo), (i * .3, q1 - lo)], (g, k, 0), .97)
        xs = [(b[0], b[1]) for b in B] + [(B[-1][2], B[-1][3])]
        for i, (x, z) in enumerate(xs):
            end = i in (0, len(xs) - 1); r = pil + (.05 if end else 0); 
            if det == 2 and not end: continue
            o.box(x - r, x + r, y - r, y + r, z - .1, z + h + .03, 'stone'); 
            if det == 0: o.box(x - r - .03, x + r + .03, y - r - .03, y + r + .03, z + h + .03, z + h + .10, 'stone', bottom=True)
    return B

def wall(o, D, W, det, face, h=0.86, t=.26, over=.3, panels=False):
    """a solid parapet with its coping; panels: the framed fields of the Veneta Marina"""
    mat = FACES[face][0]; B = spans(D, 2.3 if panels else 3.4, over)
    for e in (-1, 1):
        yo = e * W / 2; yi = e * (W / 2 - t); a, b = min(yo, yi), max(yo, yi)
        for x0, z0, x1, z1 in B:
            for y, k in ((yo, e), (yi, -e)): o.quad([(x0, y, z0), (x1, y, z1), (x1, y, z1 + h), (x0, y, z0 + h)], mat if not panels else 'stone', [(x0, z0 + .5), (x1, z1 + .5), (x1, z1 + h + .5), (x0, z0 + h + .5)] if not panels else [(x0, 0), (x1, 0), (x1, h), (x0, h)], (0, k, 0), [.9, .9, 1, 1])
            slab(o, x0, z0, x1, z1, a - .05, b + .05, h, h + .11, 'stone', bottom=det == 0)
            if panels and det == 0:
                y = yo + e * .035; p = .16
                for (p0, p1, q0, q1) in ((0, x1 - x0, .06, .06 + p), (0, x1 - x0, h - p, h), (0, p, .06 + p, h - p), (x1 - x0 - p, x1 - x0, .06 + p, h - p)):
                    zz = lambda f: z0 + (z1 - z0) * f / (x1 - x0)
                    o.quad([(x0 + p0, y, zz(p0) + q0), (x0 + p1, y, zz(p1) + q0), (x0 + p1, y, zz(p1) + q1), (x0 + p0, y, zz(p0) + q1)], 'stone', [(p0, 0), (p1, 0), (p1, q1 - q0), (p0, q1 - q0)], (0, e, 0), 1.0)
                    o.quad([(x0 + p0, y, zz(p0) + q0), (x0 + p1, y, zz(p1) + q0), (x0 + p1, yo, zz(p1) + q0), (x0 + p0, yo, zz(p0) + q0)], 'stone', [(p0, 0), (p1, 0), (p1, .04), (p0, .04)], (0, 0, -1), .5)
        for x, z, k in ((B[0][0], B[0][1], -1), (B[-1][2], B[-1][3], 1)): o.box(x - .2, x + .2, (a + b) / 2 - .2, (a + b) / 2 + .2, z - .1, z + h + .2, 'stone')

def scroll(o, x, y, z, r, mat, turn=1.0, k=9, wd=.022, start=0.0):
    p = []
    for i in range(k + 1): f = i / k; a = start + turn * 2 * math.pi * f; q = r * (1 - .62 * f); p.append((x + math.cos(a) * q, z + math.sin(a) * q))
    for (x0, z0), (x1, z1) in zip(p, p[1:]):
        dx, dz = x1 - x0, z1 - z0; l = math.hypot(dx, dz); nx, nz = -dz / l * wd / 2, dx / l * wd / 2
        o.quad([(x0 - nx, y, z0 - nz), (x1 - nx, y, z1 - nz), (x1 + nx, y, z1 + nz), (x0 + nx, y, z0 + nz)], mat, [(0, 0), (l, 0), (l, wd), (0, wd)], (0, 1, 0))

def iron(o, D, W, det, h=1.0, kind='bars', mat='iron', kerb=True, every=1.7, inset=.13, over=.15, posts=None):
    """an iron railing: upright bars, crosses or scrolls; posts 'stone': little pillars at the corners as at Ca' di Dio"""
    B = spans(D, every if posts is None else 2.6, over)
    for e in (-1, 1):
        y = e * (W / 2 - inset); lo = .02
        if kerb:
            for x0, z0, x1, z1 in B: slab(o, x0, z0, x1, z1, y - .13, y + .13, .02, .17, 'stone')
            lo = .17
        for x0, z0, x1, z1 in B:
            Z = lambda x: z0 + (z1 - z0) * (x - x0) / (x1 - x0)
            if det == 2: o.quad([(x0, y, z0 + h - .12), (x1, y, z1 + h - .12), (x1, y, z1 + h), (x0, y, z0 + h)], mat, [(x0, 0), (x1, 0), (x1, .07), (x0, .07)], (0, e, 0)); continue
            # (thicker further off: a member thinner than a pixel comes and goes as one moves)
            o.beam((x0, y, z0 + h - .02), (x1, y, z1 + h - .02), .055, .045 if det == 0 else .08, mat)
            o.beam((x0, y, z0 + lo + .07), (x1, y, z1 + lo + .07), .03, .03 if det == 0 else .06, mat)
            if kind == 'scroll' or kind == 'cross': o.beam((x0, y, z0 + h - .16), (x1, y, z1 + h - .16), .025, .028 if det == 0 else .05, mat)
            if det == 1:
                o.beam((x0, y, z0 + (h + lo) / 2), (x1, y, z1 + (h + lo) / 2), .03, .06, mat)
                continue
            L = x1 - x0
            if kind == 'bars':
                n = max(2, round(L / .135))
                for i in range(1, n): x = x0 + L * i / n; o.quad([(x - .013, y, Z(x) + lo + .07), (x + .013, y, Z(x) + lo + .07), (x + .013, y, Z(x) + h - .03), (x - .013, y, Z(x) + h - .03)], mat, [(0, 0), (.02, 0), (.02, .8), (0, .8)], (0, e, 0)); 
            elif kind == 'cross':
                n = max(1, round(L / .85))
                for i in range(n):
                    a, b = x0 + L * i / n, x0 + L * (i + 1) / n; o.beam((a, y, Z(a) + lo + .07), (b, y, Z(b) + h - .16), .024, .024, mat); o.beam((a, y, Z(a) + h - .16), (b, y, Z(b) + lo + .07), .024, .024, mat)
                    if i: o.beam((a, y, Z(a) + lo), (a, y, Z(a) + h), .02, .02, mat)
            elif kind == 'scroll':
                n = max(1, round(L / .42)); w = L / n; m = (h - .16 + lo + .07) / 2; r = min(w * .48, (h - .23 - lo) / 4 * 1.05)
                for i in range(n):
                    x = x0 + w * (i + .5); f = 1 if i % 2 else -1; scroll(o, x, y, Z(x) + m + r, r, mat, f * 1.4, start=0 if f > 0 else math.pi); scroll(o, x, y, Z(x) + m - r, r, mat, f * 1.4, start=math.pi if f > 0 else 0)
                    q = x0 + w * (i + .5); o.quad([(q + (-w / 4), y, Z(q) + h - .16), (q + w / 4, y, Z(q) + h - .16), (q + w / 4, y, Z(q) + h - .14), (q - w / 4, y, Z(q) + h - .14)], mat, [(0, 0), (w / 2, 0), (w / 2, .02), (0, .02)], (0, e, 0))
            elif kind == 'rect':
                for f in (.18, .42, .58, .82): x = x0 + L * f; o.beam((x, y, Z(x) + lo), (x, y, Z(x) + h - .03), .026, .026, mat)
                m = x0 + L / 2; zc = Z(m) + (h + lo) / 2; 
                for g in (-1, 1): o.beam((m - .22, y, zc - g * .2), (m + .22, y, zc + g * .2), .015, .015, mat); o.beam((x0, y, z0 + lo + (h - lo) * (.24 if g < 0 else .78)), (x1, y, z1 + lo + (h - lo) * (.24 if g < 0 else .78)), .026, .026, mat)
        xs = [(b[0], b[1]) for b in B] + [(B[-1][2], B[-1][3])]
        if det < 2:
            for i, (x, z) in enumerate(xs):
                if posts == 'stone': o.box(x - .13, x + .13, y - .13, y + .13, z - .05, z + h + .05, 'stone', top=False); o.quad([(x - .13, y - .13, z + h + .05), (x + .13, y - .13, z + h + .05), (x + .02, y, z + h + .16), (x - .02, y, z + h + .16)], 'stone', [(0, 0), (.26, 0), (.15, .15), (.1, .15)], (0, -1, 1)); o.quad([(x - .13, y + .13, z + h + .05), (x + .13, y + .13, z + h + .05), (x + .02, y, z + h + .16), (x - .02, y, z + h + .16)], 'stone', [(0, 0), (.26, 0), (.15, .15), (.1, .15)], (0, 1, 1)); 
                else: o.beam((x, y, z), (x, y, z + h + .02), *((.045, .045) if det == 0 else (.075, .075)), mat)

def rail_wood(o, D, W, det, mat='woodred', h=1.08, every=2.1, y_=None, kind='cross'):
    B = spans(D, every)
    for e in (-1, 1):
        y = e * (W / 2 - .06)
        for x0, z0, x1, z1 in B:
            o.beam((x0, y, z0 + h), (x1, y, z1 + h), .15, .07, mat)
            if det == 2: continue
            o.beam((x0, y, z0 + .16), (x1, y, z1 + .16), .07, .08, mat); o.beam((x0, y, z0 + h - .24), (x1, y, z1 + h - .24), .06, .07, mat)
            if det == 1: o.beam((x0, y, z0 + .5), (x1, y, z1 + .5), .05, .06, mat); continue
            m = (x0 + x1) / 2; zm = (z0 + z1) / 2; a, b = .2, h - .28
            for q0, w0, q1, w1 in ((x0, z0, m, zm), (m, zm, x1, z1)): o.beam((q0, y, w0 + a), (q1, y, w1 + b), .045, .05, mat); o.beam((q0, y, w0 + b), (q1, y, w1 + a), .045, .05, mat)
            o.beam((m, y, zm + .1), (m, y, zm + h - .04), .06, .06, mat)
        if det < 2:
            for x, z in [(b[0], b[1]) for b in B] + [(B[-1][2], B[-1][3])]: o.box(x - .07, x + .07, y - .07, y + .07, z - .28, z + h + .05, mat)

def planks(o, D, W, det, mat='planks', edge='woodred', th=.07):
    for (x0, z0), (x1, z1) in zip(D.pts, D.pts[1:]):
        m = cuts(x0, x1, 2.4 if det == 0 else 12)
        for a, b in zip(m, m[1:]):
            za, zb = z0 + (z1 - z0) * (a - x0) / (x1 - x0), z0 + (z1 - z0) * (b - x0) / (x1 - x0)
            o.quad([(a, -W / 2, za), (b, -W / 2, zb), (b, W / 2, zb), (a, W / 2, za)], mat, [(a, -W / 2), (b, -W / 2), (b, W / 2), (a, W / 2)] if W < 3.4 else [(a, -1.6), (b, -1.6), (b, 1.6), (a, 1.6)], (0, 0, 1))
            o.quad([(a, -W / 2, za - th), (b, -W / 2, zb - th), (b, W / 2, zb - th), (a, W / 2, za - th)], mat, [(a, -1.2), (b, -1.2), (b, 1.2), (a, 1.2)], (0, 0, -1), .45)

def hump(L, top, n=10, a=None, end=G):
    """a walkway without steps, gently curved"""
    class H: pass
    d = H(); d.a = d.b = L / 2; d.top = top; d.ramp = True; d.r = .1; d.pts = [(-L / 2 + L * i / n, end + (top - end) * (1 - abs(2 * i / n - 1) ** 1.9)) for i in range(n + 1)]; d.xl = d.xr = 0; d.treads = []; d.z = lambda x: Deck.z(d, x); return d

def wooden(o, L, W, top, spans_, det, mat='woodred', bents=True, beams=.34):
    """a wooden bridge on piles: Quintavalle, the lagoon's walkways"""
    D = hump(L, top); planks(o, D, W, det); rail_wood(o, D, W, det, mat)
    ys = [-W / 2 + .16, 0, W / 2 - .16] if det == 0 else [-W / 2 + .16, W / 2 - .16]
    for (x0, z0), (x1, z1) in zip(D.pts, D.pts[1:]):
        for y in ys: o.beam((x0, y, z0 - .07 - beams / 2), (x1, y, z1 - .07 - beams / 2), .2, beams, mat, .85)
    xs = [-L / 2 + sum(spans_[:i + 1]) for i in range(len(spans_) - 1)]
    for x in xs:
        z = D.z(x) - .07 - beams; o.box(x - .14, x + .14, -W / 2 - .15, W / 2 + .15, z - .28, z, 'wood', bottom=det == 0, sh=.85)
        for y in ((-W / 2 + .1, 0, W / 2 - .1) if W > 2.4 and det < 2 else (-W / 2 + .1, W / 2 - .1)):
            o.pile(x, y, -1.2, z - .28, .17, 'pile', 7 if det == 0 else 4, cap=False)
            if det == 0:
                for g in (-1, 1): o.pile(x + g * .42, y * 1.12, -1.2, 1.5, .14, 'pile', 6, .9, (g * .16, 0))
        if det < 2:
            for g in (-1, 1):
                for y in (-W / 2 + .16, W / 2 - .16): o.beam((x, y, 1.0), (x + g * 1.7, y, D.z(x + g * 1.7) - .42), .16, .18, mat, .8)
    for g in (-1, 1): o.box(g * L / 2 - .35, g * L / 2 + .35, -W / 2 - .1, W / 2 + .1, -.6, G + .02, 'stone')
    return D

def steelarch(o, S, L, W, H, top, det, mat='irongreen', a=None, b=None, abut='brick', flat=None, rail='bars', deckmat='planks', zs=.85, lattice=True):
    """two or three curved steel ribs with the deck on uprights, between masonry ends with steps: Ponte Longo at the Giudecca, the Longo of Murano"""
    a = a or L / 2; b = b or L / 2; r = S / 2; h = H - zs; R = (r * r + h * h) / (2 * h); cz = H - R; under = lambda x: cz + math.sqrt(max(R * R - x * x, 0))
    dz = lambda x: top - (top - D0) * (abs(x) / r) ** 2; D0 = min(top - .15, max(G + .9, top - S * .022)) if flat is None else flat; n = 16 if det == 0 else 8 if det == 1 else 6; P = [-r + 2 * r * i / n for i in range(n + 1)]
    ribs = [-W / 2 + .2, 0, W / 2 - .2] if det == 0 and W > 2.5 else [-W / 2 + .2, W / 2 - .2]
    for x0, x1 in zip(P, P[1:]):
        z0, z1 = dz(x0), dz(x1); o.quad([(x0, -W / 2, z0), (x1, -W / 2, z1), (x1, W / 2, z1), (x0, W / 2, z0)], deckmat, [(x0, -1.6), (x1, -1.6), (x1, 1.6), (x0, 1.6)] if deckmat == 'planks' else [(-W / 2, x0), (-W / 2, x1), (W / 2, x1), (W / 2, x0)], (0, 0, 1)); o.quad([(x0, -W / 2, z0 - .12), (x1, -W / 2, z1 - .12), (x1, W / 2, z1 - .12), (x0, W / 2, z0 - .12)], mat, [(x0, 0), (x1, 0), (x1, .3), (x0, .3)], (0, 0, -1), .45)
        for y in ribs:
            edge = abs(y) > .1; o.beam((x0, y, under(x0) + .2), (x1, y, under(x1) + .2), .22, .42, mat, 1 if edge else .6)
            if edge: g = 1 if y > 0 else -1; o.quad([(x0, g * W / 2, z0 - .26), (x1, g * W / 2, z1 - .26), (x1, g * W / 2, z1 + .03), (x0, g * W / 2, z0 + .03)], mat, [(x0, 0), (x1, 0), (x1, .28), (x0, .28)], (0, g, 0))
            if lattice and edge and det < 2 and z0 - .26 - under(x0) - .4 > .12: 
                o.beam((x0, y, under(x0) + .4), (x0, y, z0 - .2), .1, .1, mat)
                if det == 0 and z1 - .26 - under(x1) - .4 > .1: (lambda p, q: o.beam(p, q, .06, .06, mat))(*(((x0, y, z0 - .25), (x1, y, under(x1) + .42)) if x0 < 0 else ((x0, y, under(x0) + .42), (x1, y, z1 - .25))))
    if det == 0:
        for x in P[2:-1:2]: o.beam((x, -W / 2 + .2, under(x) + .15), (x, W / 2 - .2, under(x) + .15), .1, .14, mat, .55)
    class M: pass
    m = M(); m.a = m.b = r; m.pts = [(x, dz(x)) for x in P[::2 if det else 2]]; m.z = dz; m.top = top; iron(o, m, W, det, 1.05, rail, mat if mat != 'irongreen' else 'iron', kerb=False, inset=.05, over=0)
    # the ends
    for g, q in ((-1, a), (1, b)):
        q_ = q - r
        if q_ < .3: o.box(*sorted((g * r, g * (r + .6))), -W / 2 - .1, W / 2 + .1, -.6, D0 - .05, FACES[abut][0]); continue
        k = max(1, round((D0 - G) / LADDER)); fl = max(.5, q_ - k * .34); tr = (q_ - fl) / k; rs = (D0 - G) / k; f = FACES[abut][0]; X = lambda t: g * (r + t)
        pts = [(0, D0), (fl, D0), (q_, G)]
        for e in (-1, 1):
            for (t0, z0), (t1, z1) in zip(pts, pts[1:]): lo = -.6 if t0 == 0 else .9; o.quad([(X(t0), e * W / 2, lo), (X(t1), e * W / 2, lo), (X(t1), e * W / 2, z1), (X(t0), e * W / 2, z0)], f, [(X(t0), lo), (X(t1), lo), (X(t1), z1), (X(t0), z0)], (0, e, 0), .97)
            for (t0, z0), (t1, z1) in zip(pts, pts[1:]):
                y = e * (W / 2 - .1); xa, xb = sorted((X(t0), X(t1))); za, zb = (z0, z1) if g > 0 else (z1, z0); slab(o, xa, za, xb, zb, y - .14, y + .14, -.06, .16, 'stone')
                if det < 2: o.beam((xa, y, za + 1.05), (xb, y, zb + 1.05), .05, .035, 'iron'); [o.beam((xa + (xb - xa) * i / 6, y, za + (zb - za) * i / 6 + .1), (xa + (xb - xa) * i / 6, y, za + (zb - za) * i / 6 + 1.05), .02, .02, 'iron') for i in range(7)]
        o.quad([(X(0), -W / 2, -.6), (X(0), W / 2, -.6), (X(0), W / 2, D0), (X(0), -W / 2, D0)], 'ashlar', [(-W / 2, -.6), (W / 2, -.6), (W / 2, D0), (-W / 2, D0)], (-g, 0, 0), .85)
        for e in (-1, 1): o.box(*sorted((X(-.04), X(.5))), *sorted((e * (W / 2 - .35), e * (W / 2 + .08))), -.6, D0 + .2, 'stone')
        o.quad([(X(0), -W / 2, D0), (X(fl), -W / 2, D0), (X(fl), W / 2, D0), (X(0), W / 2, D0)], 'paving', [(-W / 2, 0), (-W / 2, fl), (W / 2, fl), (W / 2, 0)], (0, 0, 1))
        for i in range(k):
            t0 = fl + i * tr; z = D0 - (i + 1) * rs; o.quad([(X(t0), -W / 2, z), (X(t0 + tr), -W / 2, z), (X(t0 + tr), W / 2, z), (X(t0), W / 2, z)], 'tread', [(-W / 2, tr), (-W / 2, 0), (W / 2, 0), (W / 2, tr)], (0, 0, 1)); o.quad([(X(t0), -W / 2, z), (X(t0), W / 2, z), (X(t0), W / 2, z + rs), (X(t0), -W / 2, z + rs)], 'riser', [(-W / 2, 0), (W / 2, 0), (W / 2, rs), (-W / 2, rs)], (g, 0, 0), .86)

def truss(o, L, W, top, n, det, mat='irondark', rail='bars', arched=True, rise=1.0, end=G + .15, pilew=.18, piles=True, railmat=None):
    """a long iron bridge on piles, arches of lattice from bent to bent: San Pietro di Castello"""
    D = hump(L, top, 4 * n, end=end); planks(o, D, W, det, 'planks'); iron(o, D, W, det, 1.05, rail, railmat or mat, kerb=False, inset=.06, over=0); s = L / n
    for (x0, z0), (x1, z1) in zip(D.pts, D.pts[1:]):
        for y in (-W / 2 + .06, W / 2 - .06): o.beam((x0, y, z0 - .17), (x1, y, z1 - .17), .12, .26, mat)
    for i in range(n):
        x0 = -L / 2 + i * s; k = 8 if det == 0 else 4; p = []
        for j in range(k + 1): x = x0 + s * j / k; f = abs(2 * j / k - 1); d = D.z(x) - .3; p.append((x, d - .12 - (rise * f ** 2 if arched else 0)))
        for (a, za), (b, zb) in zip(p, p[1:]):
            for y in (-W / 2 + .1, W / 2 - .1): o.beam((a, y, za), (b, y, zb), .1, .16, mat, .95)
        if det < 2:
            for j, (a, za) in enumerate(p):
                if D.z(a) - .3 - za > .2 and 0 < j < k:
                    for y in (-W / 2 + .1, W / 2 - .1): o.beam((a, y, za), (a, y, D.z(a) - .2), .06, .06, mat); (det == 0) and o.beam((a, y, za), (p[j - 1 if a < x0 + s / 2 else j + 1][0], y, D.z(p[j - 1 if a < x0 + s / 2 else j + 1][0]) - .25), .05, .05, mat)
        if i and piles:
            z = D.z(x0) - .4 - (rise if arched else 0); o.box(x0 - .16, x0 + .16, -W / 2 - .1, W / 2 + .1, z - .2, z + .05, mat, bottom=det == 0)
            for y in (-W / 2 + .12, W / 2 - .12): o.beam((x0, y, z), (x0, y, D.z(x0) - .2), .16, .16, mat); o.pile(x0, y, -1.2, z - .2, pilew, 'pile', 7 if det == 0 else 4, cap=False)
    if piles: [o.box(*sorted((g * (L / 2 - .4), g * (L / 2 + .4))), -W / 2 - .1, W / 2 + .1, -.6, end - .02, 'stone') for g in (-1, 1)]
    return D

def girder(o, S, a, b, W, top, det, rail='bars', mat='irondark', face='brick'):
    """a small flat iron bridge between two flights of steps (many of the private ones)"""
    D = Deck(a, b, top, flat=S + .5); steps(o, D, W, det, 'tread', 'planks' if W < 3.2 else 'paving'); r = S / 2; f = FACES[face][0]
    for e in (-1, 1):
        y = e * W / 2; o.quad([(-r - .3, y, top - .34), (r + .3, y, top - .34), (r + .3, y, top + .04), (-r - .3, y, top + .04)], mat, [(-r, 0), (r, 0), (r, .3), (-r, .3)], (0, e, 0))
        for g, q in ((-1, a), (1, b)):
            xs = [r] + [abs(x) for x, _ in (D.k[0] if g < 0 else D.k[1])][::-1]; xs = [r] + [k for k in xs if k > r + .05]
            for t0, t1 in zip(xs, xs[1:]): lo = -.55 if t0 < r + .5 else .95; o.quad([(g * t0, y, lo), (g * t1, y, lo), (g * t1, y, D.z(g * t1)), (g * t0, y, min(D.z(g * t0), top - (.0)))], f, [(g * t0, lo), (g * t1, lo), (g * t1, D.z(g * t1)), (g * t0, D.z(g * t0))], (0, e, 0))
    for g in (-1, 1): o.quad([(g * r, -W / 2, -.55), (g * r, W / 2, -.55), (g * r, W / 2, top - .2), (g * r, -W / 2, top - .2)], f, [(-W / 2, -.55), (W / 2, -.55), (W / 2, top - .2), (-W / 2, top - .2)], (-g, 0, 0), .75)
    o.quad([(-r, -W / 2, top - .1), (r, -W / 2, top - .1), (r, W / 2, top - .1), (-r, W / 2, top - .1)], mat, [(-r, 0), (r, 0), (r, .3), (-r, .3)], (0, 0, -1), .45)
    if det == 0:
        for y in (-W / 4, W / 4): o.beam((-r, y, top - .22), (r, y, top - .22), .1, .24, mat, .5)
    iron(o, D, W, det, 1.0, rail, 'iron', kerb=False, inset=.08); return D

def arch(o, sp, det):
    """a masonry bridge from its card: S a b W H face para [ring flat landings top zs]"""
    S, W, H = sp['S'], sp['W'], sp['H']; ring = sp.get('ring', .26 if S < 5 else .32 if S < 10 else .4); top = sp.get('top') or H + (.34 if S < 5 else .42 if S < 10 else .52)
    D = Deck(sp['a'], sp['b'], top, sp.get('flat') or (.8 if sp.get('high') else None), sp.get('landings', 0), ramp=bool(sp.get('ramp')), high=sp.get('high', '')); pr = sp['para']; inner = .26 if pr in ('wall', 'panel') else .24 if pr in ('balusters', 'gothic') else 0
    masonry(o, S, D, W, H, sp['face'], det, ring, sp.get('zs')); steps(o, D, W, det, inner=inner * (det < 2))
    if pr == 'balusters': balusters(o, D, W, det)
    elif pr == 'gothic': balusters(o, D, W, det, 1.04, 2.9, .2, True, .16)
    elif pr == 'wall': wall(o, D, W, det, sp['face'])
    elif pr == 'panel': wall(o, D, W, det, 'istria', .95, .3, panels=True)
    elif pr in ('bars', 'cross', 'scroll'): iron(o, D, W, det, 1.0, pr, posts=sp.get('posts'))
    if sp.get('needles') and det < 2:
        for x in (D.xl, D.xr):
            for e in (-1, 1):
                y = e * (W / 2 - .13); z = D.z(x) + 1.0; o.box(x - .22, x + .22, y - .22, y + .22, z - 1.1, z + .25, 'stone'); r0, r1, h = .2, .07, 2.3
                for g, k in ((-1, 0), (1, 0), (0, -1), (0, 1)): A = lambda r, t: (x + (g * r if g else t * r), y + (k * r if k else t * r)); o.quad([(*A(r0, -1), z + .25), (*A(r0, 1), z + .25), (*A(r1, 1), z + h), (*A(r1, -1), z + h)], 'stone', [(0, 0), (.4, 0), (.27, 2), (.13, 2)], (g, k, .1))
                o.box(x - r1, x + r1, y - r1, y + r1, z + h - .01, z + h + .02, 'stone')
    if sp.get('arms') and det == 0:                 # a shield on each haunch
        for e in (-1, 1):
            for g in (-1, 1): x = g * (S / 2 + .15); y = e * (W / 2 + .06); z = sp['arms']; o.box(x - .34, x + .34, *sorted((e * W / 2, y)), z - .42, z + .42, 'stone')
    if sp.get('relief') and det == 0:               # the lion on the Veneta Marina's crown and the beasts at its feet, as low blocks
        for e in (-1, 1): o.box(-.95, .95, *sorted((e * W / 2, e * (W / 2 + .1))), top + .12, top + .85, 'stone')
        for e in (-1, 1):
            for g in (-1, 1): x = g * (S / 2 + .55); o.box(x - .45, x + .45, *sorted((e * W / 2, e * (W / 2 + .28))), .3, .95, 'stone'); o.box(x - .2 - g * .12, x + .2 - g * .12, *sorted((e * W / 2, e * (W / 2 + .18))), .95, 1.65, 'stone')
    return D

SOLID = ('wall', 'balusters', 'gothic', 'panel')
def far(c, a):
    """from 420 m on: the bridge as one bent bar with an arch cut under it, no more than the eye can tell there"""
    n = next(k for k in (8, 5, 3, 2) if k * 8 < len(a) // 3) if len(a) > 51 else 1
    P = a[:, :3].reshape(-1, 3, 3).astype(float); x0, x1 = P[..., 0].min(), P[..., 0].max(); W = c['W'] / 2; xs = np.linspace(x0, x1, n + 1); t = np.linspace(0, 1, 40); q = []
    for i, j in ((0, 1), (1, 2), (2, 0)): q.append((P[:, i, None] * (1 - t[None, :, None]) + P[:, j, None] * t[None, :, None]).reshape(-1, 3))
    q = np.concatenate(q); o = Out(); m = FACES[c['face']][0] if c['kind'] == 'arch' else c.get('mat', 'woodred' if c['kind'] in ('wooden', 'woodarch') else 'irondark'); d = (x1 - x0) / n; top = []; low = []
    for x in xs:
        k = np.abs(q[:, 0] - x) < max(.25, d * .12); z = q[k, 2]; hi = z.max() if len(z) else G + .3; solid = c['kind'] == 'arch' and c.get('para') in SOLID; hi = max(G + .1, hi - (0 if solid else .95)); top.append(hi)
        low.append(max(-.4, min(z.min(), hi - .3)) if c['kind'] == 'arch' and len(z) else hi - .75)
    for i in range(n):
        x, y = xs[i], xs[i + 1]; za, zb, la, lb = top[i], top[i + 1], low[i], low[i + 1]
        for e in (-1, 1): o.quad([(x, e * W, la), (y, e * W, lb), (y, e * W, zb), (x, e * W, za)], m, [(x, max(0.9, la)), (y, max(0.9, lb)), (y, max(1.2, zb)), (x, max(1.2, za))], (0, e, 0))
        o.quad([(x, -W, za), (y, -W, zb), (y, W, zb), (x, W, za)], 'paving' if c['kind'] == 'arch' else 'planks', [(x, .2), (y, .2), (y, 1.6), (x, 1.6)], (0, 0, 1)); o.quad([(x, -W, la), (y, -W, lb), (y, W, lb), (x, W, la)], m, [(x, 1.0), (y, 1.0), (y, 2.2), (x, 2.2)], (0, 0, -1), .5)
    return o.array()

def build(sp, det=0):
    if det == 3: return far(sp, build(sp, 2))
    o = Out(); k = sp['kind']
    if k == 'arch': arch(o, sp, det)
    elif k == 'girder': girder(o, sp['S'], sp['a'], sp['b'], sp['W'], sp['top'], det, sp.get('para', 'bars'), face=sp.get('face', 'brick'))
    elif k == 'steelarch': steelarch(o, sp['S'], sp['a'] + sp['b'], sp['W'], sp['H'], sp['top'], det, sp.get('mat', 'irongreen'), sp['a'], sp['b'], sp.get('face', 'brick'), rail=sp.get('para', 'bars'), deckmat=sp.get('deck', 'planks'), zs=sp.get('zs', .85), flat=sp.get('ends'))
    elif k == 'wooden': wooden(o, sp['a'] * 2, sp['W'], sp['top'], sp['spans'], det, sp.get('mat', 'woodred'))
    elif k == 'truss': truss(o, sp['a'] * 2, sp['W'], sp['top'], sp['n'], det, sp.get('mat', 'irondark'), piles=sp.get('piles', True), railmat=sp.get('railmat'), rail=sp.get('para', 'bars'), arched=sp.get('arched', True), rise=sp.get('rise', 1.0), end=sp.get('end', G + .15))
    elif k == 'woodarch': woodarch(o, sp, det)
    elif k == 'pier':
        f = FACES[sp['face']]; W = sp['W'] / 2; A = sp['a']; o.box(-A, A, -W, W, -.6, sp['top'] - .001, f[0], top=False)
        if det < 2: o.box(-A - .05, A + .05, -W - .05, W + .05, sp['top'] - .16, sp['top'], 'stone', top=False, bottom=det == 0)
        o.quad([(-A, -W, sp['top'] - .012), (A, -W, sp['top'] - .012), (A, W, sp['top'] - .012), (-A, W, sp['top'] - .012)], 'paving', [(-A, -W), (A, -W), (A, W), (-A, W)], (0, 0, 1))
    elif k == 'stair': stair(o, sp, det)
    return o.array()

def woodarch(o, sp, det):
    """a stepped wooden arch between stone feet: the wooden half of the Tre Ponti"""
    S, a, b, W, H = sp['S'], sp['a'], sp['b'], sp['W'], sp['H']; m = 'woodred'; zs = .9; r = S / 2; h = H - zs; R = (r * r + h * h) / (2 * h); cz = H - R; u = lambda x: cz + math.sqrt(max(R * R - x * x, 0)) if abs(x) < r else zs; D = Deck(a, b, sp['top'], sp.get('flat'), high=sp.get('high', '')); n = 12 if det == 0 else 6
    P = [-r + S * i / n for i in range(n + 1)]
    for x0, x1 in zip(P, P[1:]):
        for y in ((-W / 2 + .12, -W / 6, W / 6, W / 2 - .12) if det == 0 else (-W / 2 + .12, W / 2 - .12)): o.beam((x0, y, u(x0) + .22), (x1, y, u(x1) + .22), .22, .44, m, 1 if abs(y) > W / 4 else .55)
        for e in (-1, 1): y = e * (W / 2 - .02); z0, z1 = D.z(x0), D.z(x1); o.quad([(x0, y, max(u(x0) + .4, z0 - .5)), (x1, y, max(u(x1) + .4, z1 - .5)), (x1, y, z1 + .02), (x0, y, z0 + .02)], m, [(x0, 0), (x1, 0), (x1, .45), (x0, .45)], (0, e, 0), .8)
    steps(o, D, W, det, 'planks', 'planks'); rail_wood(o, D, W, det, m)
    for g, q in ((-1, a), (1, b)):
        p = [(g * r, D.z(g * r))] + sorted([k_ for k_ in D.pts if k_[0] * g > r + .05], key=lambda k_: k_[0] * g)
        for e in (-1, 1):
            for (x0, z0), (x1, z1) in zip(p, p[1:]): lo = -.6 if abs(x0) < r + .1 else .95; o.quad([(x0, e * W / 2, lo), (x1, e * W / 2, lo), (x1, e * W / 2, z1), (x0, e * W / 2, z0)], 'ashlar', [(x0, lo), (x1, lo), (x1, z1), (x0, z0)], (0, e, 0), .95)
        o.quad([(g * r, -W / 2, -.6), (g * r, W / 2, -.6), (g * r, W / 2, D.z(g * r) - .2), (g * r, -W / 2, D.z(g * r) - .2)], 'ashlar', [(-W / 2, -.6), (W / 2, -.6), (W / 2, 1.6), (-W / 2, 1.6)], (-g, 0, 0), .8)

def stair(o, sp, det):
    """a flight down from a pier to the paving, solid"""
    D = Deck(.01, sp['b'], sp['top'], 1.6, high='a'); W = sp['W']; f = FACES[sp['face']][0]; steps(o, D, W, det); p = D.pts
    for e in (-1, 1):
        for (x0, z0), (x1, z1) in zip(p, p[1:]): o.quad([(x0, e * W / 2, -.5), (x1, e * W / 2, -.5), (x1, e * W / 2, z1), (x0, e * W / 2, z0)], f, [(x0, -.5), (x1, -.5), (x1, z1), (x0, z0)], (0, e, 0))
    iron(o, D, W, det, 1.0, sp['para'], posts=sp.get('posts'))
