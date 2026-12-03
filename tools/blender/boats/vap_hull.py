"""Hull, decks and bulwarks of the ACTV boats (lofted, see vap_geo.py)."""
import math
from taxi_geo import Part, tube, box, cyl, _cone, revolve, rounded_rect, lerp, clamp, smoothstep


class Text:
    def __init__(self, body, pos, side, size, mat, axis='y', align='CENTER', extrude=0.004):
        self.body = body; self.pos = pos; self.side = side; self.size = size; self.mat = mat
        self.axis = axis; self.align = align; self.extrude = extrude; self.yaw = 0.0

def hull_text(h, body, x, z_off, side, size, mat, spec=None):
    """lettering lying on the hull side: on the surface and turned to follow it in plan"""
    spec = spec or ('d', z_off)
    w = h.w_at(spec, x); slope = (h.w_at(spec, x + 0.4) - h.w_at(spec, x - 0.4)) / 0.8
    t = Text(body, (x, side * (w + 0.006), h.zdeck(x) + z_off), side, size, mat, extrude=0.002)
    t.yaw = side * math.atan(slope)
    return t


# ---------------------------------------------------------------- hull
class Hull:
    def __init__(s, L, B, d0, rise, bul, opens=(), bow_bul=0.25, keel=-0.6, us=0.11, ub=0.62, r0=0.64,
                 fore=1.7, stem_p=0.40, flare=0.035, fender=0.10):
        s.L = L; s.XT = -L / 2; s.XB = L / 2; s.hb = B / 2 - fender
        s.d0 = d0; s.rise = rise; s.bul = bul; s.opens = opens; s.bow_bul = bow_bul; s.keel = keel
        s.us = us; s.ub = ub; s.r0 = r0; s.fore = fore; s.stem_p = stem_p; s.flare = flare; s.bilge = 0.55

    def u_of(s, x): return clamp((x - s.XT) / s.L, 0, 1)

    def zdeck(s, x):
        u = s.u_of(x)
        return s.d0 + s.rise * max(0.0, (u - 0.5) / 0.5) ** 2

    def bul_h(s, x):
        u = s.u_of(x)
        h = s.bul + s.bow_bul * smoothstep(0.80, 0.97, u)
        for (x0, x1, hh) in s.opens:
            f = smoothstep(x0 - 0.10, x0, x) * (1 - smoothstep(x1, x1 + 0.10, x))
            h = lerp(h, hh, f)
        return h

    def zgun(s, x): return s.zdeck(x) + s.bul_h(x)

    def plan(s, u):
        if u < s.us:
            d = (s.us - u) / s.us
            return s.r0 + (1 - s.r0) * math.sqrt(max(0.0, 1 - d * d))
        if u > s.ub:
            t = (u - s.ub) / (1 - s.ub)
            return (1 - t ** 1.7) * (1 + 0.3 * t * (1 - t))
        return 1.0

    def x_stem(s, z):
        ztop = s.zgun(s.XB); t = clamp((z - s.keel) / (ztop - s.keel), 0, 1)
        return s.XB - s.fore + s.fore * t ** s.stem_p

    def zrow(s, spec, x):
        k = spec[0]
        if k == 'g': return s.zgun(x)
        if k == 'd': return s.zdeck(x) + spec[1]
        if k == 'z': return spec[1]
        return None

    def x_end(s, spec):
        if spec[0] == 't':
            return s.x_stem(lerp(s.zch, s.keel, math.sin(spec[1] * math.pi / 2)))
        return s.x_stem(s.zrow(spec, s.XB - 0.2))

    def wfac(s, z):
        return 1 - s.flare * clamp(1 - z / max(s.d0, 0.1), 0, 1)

    def point(s, spec, u):
        xe = s.x_end(spec); x = lerp(s.XT, xe, u)
        if spec[0] == 't':
            a = spec[1] * math.pi / 2
            z = lerp(s.zch, s.keel, math.sin(a)) * (1 - 0.3 * (1 - u) ** 6 * 0)
            # the bottom rises a little towards the stern (run)
            z = s.zch + (s.keel + 0.12 * max(0.0, (0.25 - u) / 0.25) - s.zch) * math.sin(a)
            w = s.hb * s.plan(u) * s.wfac(s.zch) * math.cos(a) ** s.bilge
            return (x, w, z)
        z = s.zrow(spec, x)
        return (x, s.hb * s.plan(u) * s.wfac(z), z)

    def w_at(s, spec, x):
        xe = s.x_end(spec)
        if x >= xe: return 0.0
        return s.point(spec, (x - s.XT) / (xe - s.XT))[1]


def build_hull(h, rows, mats, lod, name='hull'):
    """rows: row specs top-down, mats: material for each band between consecutive rows"""
    h.zch = 0.02
    nu = 170 if lod == 'hi' else 36
    us = [0.6 * i / nu + 0.4 * (0.5 - 0.5 * math.cos(math.pi * i / nu)) for i in range(nu + 1)]
    pts = [[h.point(r, u) for u in us] for r in rows]
    p = Part(name, sharp=42.0)
    p.grid(pts, lambda r, i: mats[r])
    p.mirror_y()
    t = Part(name + '_transom', smooth=False)
    for r in range(len(pts) - 1):
        a, b = pts[r][0], pts[r + 1][0]
        t.poly([(a[0], -a[1], a[2]), (a[0], a[1], a[2]), (b[0], b[1], b[2]), (b[0], -b[1], b[2])], mats[r])
    return [p, t]

def build_deck(h, lod, deck_mat, bul_in_mat, cap_mat, th=0.07):
    """deck inside the bulwarks, the inner face of the bulwarks and their capping"""
    n = 150 if lod == 'hi' else 34
    xe = h.x_end(('d', 0.0)) - 0.12
    xs = [h.XT + 0.001 + (xe - h.XT - 0.001) * i / n for i in range(n + 1)]
    dk = Part('deck', smooth=False)
    rows = [[(x, -(h.w_at(('d', 0.0), x) - th), h.zdeck(x)) for x in xs], [(x, h.w_at(('d', 0.0), x) - th, h.zdeck(x)) for x in xs]]
    dk.grid(rows, lambda r, i: deck_mat)
    bi = Part('bulwark', sharp=40.0)
    xg = [h.XT + 0.001 + (h.x_end(('g',)) - 0.02 - h.XT) * i / n for i in range(n + 1)]
    for sg in (1, -1):
        top_out = [(x, sg * h.w_at(('g',), x), h.zgun(x)) for x in xg]
        top_in = [(x, sg * max(0.0, h.w_at(('g',), x) - th), h.zgun(x)) for x in xg]
        bot_in = [(x, sg * max(0.0, h.w_at(('d', 0.0), x) - th), h.zdeck(x)) for x in xg]
        bi.grid([top_out, top_in], lambda r, i: cap_mat, flip=(sg < 0))
        bi.grid([top_in, bot_in], lambda r, i: bul_in_mat, flip=(sg < 0))
    # across the transom
    x = h.XT + th; wg = h.w_at(('g',), h.XT + 0.001) - th; wd = h.w_at(('d', 0.0), h.XT + 0.001) - th
    bi.poly([(x, -wd, h.zdeck(x)), (x, wd, h.zdeck(x)), (x, wg, h.zgun(x)), (x, -wg, h.zgun(x))], bul_in_mat)
    bi.poly([(h.XT, -wg - th, h.zgun(h.XT)), (h.XT, wg + th, h.zgun(h.XT)), (x, wg, h.zgun(x)), (x, -wg, h.zgun(x))], cap_mat, flip=True)
    return [dk, bi]

def rub_strake(h, z_off, r, mat, lod, x_fwd=None, part=None):
    p = part or Part('strake', sharp=70.0)
    spec = ('d', z_off)
    xe = (x_fwd if x_fwd is not None else h.x_end(spec) - 0.35)
    n = 90 if lod == 'hi' else 24
    xs = [h.XT + 0.02 + (xe - h.XT - 0.02) * i / n for i in range(n + 1)]
    port = [(x, h.w_at(spec, x) + r * 0.6, h.zrow(spec, x)) for x in xs]
    stb = [(x, -y, z) for (x, y, z) in port]
    w0 = port[0][1]; z0 = port[0][2]
    stern = [(h.XT - r * 0.6, w0 * (1 - 2 * k / 6), z0) for k in range(1, 6)]
    tube('', port[::-1] + stern + stb, r, mat, 10 if lod == 'hi' else 5, part=p)
    return p

def bump_stops(h, xs, mat, lod, z0=-0.35, z1=0.22, part=None):
    p = part or Part('bumpstops', smooth=False)
    for x in xs:
        w = h.w_at(('d', 0.0), x)
        for sg in (1, -1):
            box('', (x, sg * (w + 0.07), h.zdeck(x) + (z0 + z1) / 2), (0.07, 0.07, (z1 - z0) / 2), mat, part=p)
    p.bevel = 0.025
    return p


