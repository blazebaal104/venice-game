#!/usr/bin/env python3
"""The Polizia locale's launch for the player, modelled from scratch: a Venetian "motoscafo" pilotina of 8.9 m x 2.6 m, white
with a blue and a green band, wheel cabin forward, open cockpit aft with the second helm in it (docs/jobs-sources.md).
Metres, x to the bow, y to port, z up, 0 = the waterline, x 0 a little abaft the middle.
Hull from a table of offsets, as a boat builder draws one. What moves has its own part with its origin on its axis: the
wheel, the lever, the searchlight, the radar's bar, the lamps' lenses; what the upgrades add is a part each.
Glossy gelcoat, glass and metal keep flat colours (the game's shader shines them) with the soft shadow and the grime baked
into the corners' colours; the matt things - decks, rubber, cloth, dials, rope - go into one baked atlas.
usage: python3 police_boat.py OUTDIR [render [names]] [export]      needs: pip install bpy"""
import bpy, bmesh, sys, math, random, struct, zlib, os
import numpy as np
from mathutils import Vector, Matrix
OUT = os.path.abspath(sys.argv[1]); os.makedirs(OUT, exist_ok=True)
bpy.ops.wm.read_factory_settings(use_empty=True)
S = bpy.context.scene; R = random.Random(7); tau = 2 * math.pi

# ------------------------------------------------------------------ materials: base colour, roughness, how it wears
MATS = {}
def mat(name, rgb, rough, metal=0.0, wear=None, grain=0.0, gscale=60, spots=None, coat=0.0, alpha=1.0, stretch=None):
    """[wear]: the colour bared on the edges; [grain]: how much the tone varies; [spots]: (colour, amount) stains"""
    m = bpy.data.materials.new(name); m.use_nodes = True; nt = m.node_tree; b = nt.nodes['Principled BSDF']; N = nt.nodes.new; L = nt.links.new
    b.inputs['Roughness'].default_value = rough; b.inputs['Metallic'].default_value = metal; b.inputs['Coat Weight'].default_value = coat
    tc = N('ShaderNodeTexCoord'); mp = N('ShaderNodeMapping'); L(tc.outputs['Object'], mp.inputs[0])
    if stretch: mp.inputs['Scale'].default_value = stretch
    n = N('ShaderNodeTexNoise'); n.inputs['Scale'].default_value = gscale; n.inputs['Detail'].default_value = 6; L(mp.outputs[0], n.inputs['Vector'])
    col = N('ShaderNodeMix'); col.data_type = 'RGBA'; lo = [max(0, c * (1 - grain)) for c in rgb]; hi = [min(1, c * (1 + grain * .7)) for c in rgb]
    col.inputs[6].default_value = (*lo, 1); col.inputs[7].default_value = (*hi, 1); L(n.outputs['Fac'], col.inputs[0]); out = col.outputs[2]
    if spots:
        q = N('ShaderNodeTexNoise'); q.inputs['Scale'].default_value = 14; q.inputs['Detail'].default_value = 8; L(tc.outputs['Object'], q.inputs['Vector'])
        r = N('ShaderNodeMapRange'); r.inputs[1].default_value = .56; r.inputs[2].default_value = .72; r.inputs[4].default_value = spots[1]; L(q.outputs['Fac'], r.inputs[0])
        x = N('ShaderNodeMix'); x.data_type = 'RGBA'; L(r.outputs[0], x.inputs[0]); L(out, x.inputs[6]); x.inputs[7].default_value = (*spots[0], 1); out = x.outputs[2]
    if wear:
        g = N('ShaderNodeNewGeometry'); r = N('ShaderNodeMapRange'); r.inputs[1].default_value = .53; r.inputs[2].default_value = .62; L(g.outputs['Pointiness'], r.inputs[0])
        q = N('ShaderNodeTexNoise'); q.inputs['Scale'].default_value = 45; q.inputs['Detail'].default_value = 5; L(tc.outputs['Object'], q.inputs['Vector'])
        k = N('ShaderNodeMath'); k.operation = 'MULTIPLY'; L(r.outputs[0], k.inputs[0]); s2 = N('ShaderNodeMapRange'); s2.inputs[1].default_value = .42; s2.inputs[2].default_value = .6; L(q.outputs['Fac'], s2.inputs[0]); L(s2.outputs[0], k.inputs[1])
        x = N('ShaderNodeMix'); x.data_type = 'RGBA'; L(k.outputs[0], x.inputs[0]); L(out, x.inputs[6]); x.inputs[7].default_value = (*wear, 1); out = x.outputs[2]
    L(out, b.inputs['Base Color']); bp = N('ShaderNodeBump'); bp.inputs['Strength'].default_value = .12 if grain else 0; bp.inputs['Distance'].default_value = .002; L(n.outputs['Fac'], bp.inputs['Height']); L(bp.outputs[0], b.inputs['Normal'])
    MATS[name] = m; return m

# ------------------------------------------------------------------ geometry
class Obj:
    def __init__(s, name): s.name = name; s.v = []; s.f = []; s.m = []; s.flat = set()
    def add(s, v, f, m, flat=False):
        o = len(s.v); s.v += [tuple(p) for p in v]
        for q in f:
            if flat: s.flat.add(len(s.f))
            s.f.append([i + o for i in q]); s.m.append(m)
    def build(s, bevel=0.0, auto=40):
        me = bpy.data.meshes.new(s.name); me.from_pydata(s.v, [], s.f); names = sorted(set(s.m))
        for n in names: me.materials.append(MATS[n])
        for p, n in zip(me.polygons, s.m): p.material_index = names.index(n); p.use_smooth = True
        o = bpy.data.objects.new(s.name, me); S.collection.objects.link(o)
        bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-6); bmesh.ops.recalc_face_normals(bm, faces=bm.faces); bm.to_mesh(me); bm.free()
        if bevel:
            b = o.modifiers.new('b', 'BEVEL'); b.width = bevel; b.segments = 3; b.limit_method = 'ANGLE'; b.angle_limit = math.radians(38); b.harden_normals = False
        bpy.context.view_layer.objects.active = o; o.select_set(True)
        if bevel: bpy.ops.object.modifier_apply(modifier='b')
        o.data.set_sharp_from_angle(angle=math.radians(auto)); o.select_set(False); return o
def frame(d):
    d = Vector(d).normalized(); u = Vector((0, 0, 1)) if abs(d.z) < .9 else Vector((1, 0, 0)); a = d.cross(u).normalized(); return a, d.cross(a).normalized()
def lathe(o, prof, m, at=(0, 0, 0), axis=(1, 0, 0), seg=28, closed=False):
    """[prof]: (along the axis, radius[, material])"""
    a, b = frame(axis); d = Vector(axis).normalized(); at = Vector(at)
    for i in range(len(prof) - (0 if closed else 1)):
        p = prof[i]; q = prof[(i + 1) % len(prof)]; mm = q[2] if len(q) > 2 else m; v = []; f = []
        for r in (p, q):
            for k in range(seg): t = tau * k / seg; v.append(at + d * r[0] + (a * math.cos(t) + b * math.sin(t)) * max(r[1], 1e-5))
        for k in range(seg): f.append((k, (k + 1) % seg, seg + (k + 1) % seg, seg + k))
        o.add(v, f, mm)
def tube(o, pts, r, m, seg=8, closed=False, caps=True):
    pts = [Vector(p) for p in pts]; n = len(pts); rr = r if callable(r) else (lambda t: r); v = []; f = []; a = None
    for i, p in enumerate(pts):
        d = (pts[(i + 1) % n] - pts[i - 1]) if closed or 0 < i < n - 1 else (pts[1] - pts[0] if i == 0 else pts[-1] - pts[-2])
        d.normalize()
        if a is None: a, b = frame(d)
        a = (a - d * a.dot(d)).normalized(); b = d.cross(a)
        for k in range(seg): t = tau * k / seg; v.append(p + (a * math.cos(t) + b * math.sin(t)) * rr(i / max(1, n - 1)))
    for i in range(n if closed else n - 1):
        j = (i + 1) % n
        for k in range(seg): f.append((i * seg + k, i * seg + (k + 1) % seg, j * seg + (k + 1) % seg, j * seg + k))
    if caps and not closed: f += [tuple(range(seg))[::-1], tuple((n - 1) * seg + k for k in range(seg))]
    o.add(v, f, m)
def rbox(o, c, s, m, r=.0, taper=1.0, seg=5, open_top=False, r_in=None):
    """a box with rounded upright corners; [taper] the bottom's size against the top's"""
    c = Vector(c); hx, hy, hz = [q / 2 for q in s]; ring = []
    for qx, qy, a0 in ((1, 1, 0), (-1, 1, 90), (-1, -1, 180), (1, -1, 270)):
        for k in range(seg + 1): t = math.radians(a0 + 90 * k / seg); ring.append((qx * (hx - r) + r * math.cos(t), qy * (hy - r) + r * math.sin(t)))
    n = len(ring); v = [c + Vector((x * taper, y * taper, -hz)) for x, y in ring] + [c + Vector((x, y, hz)) for x, y in ring]
    f = [(k, (k + 1) % n, n + (k + 1) % n, n + k) for k in range(n)] + [tuple(range(n))[::-1]]
    if not open_top: f.append(tuple(range(n, 2 * n)))
    o.add(v, f, m)
def shell(o, c, s, m, mi, r, t, taper=1.0, lip=0.0, floor=.0):
    """an open box with walls [t] thick: outside, rim, inside"""
    c = Vector(c); hx, hy, hz = [q / 2 for q in s]
    def ring(e, z, k): 
        out = []; rr = max(.002, r - e)
        for qx, qy, a0 in ((1, 1, 0), (-1, 1, 90), (-1, -1, 180), (1, -1, 270)):
            for q in range(7): a = math.radians(a0 + 90 * q / 6); out.append(c + Vector(((qx * (hx - e - rr) + rr * math.cos(a)) * k, (qy * (hy - e - rr) + rr * math.sin(a)) * k, z)))
        return out
    levels = [(0, -hz, taper, m), (0, hz - lip * 2.2, 1 - (1 - taper) * .1, m)] + ([(-lip, hz - lip * 2.2, 1, m), (-lip, hz, 1, m)] if lip else [(0, hz, 1, m)]) + [(t, hz, 1, m), (t, -hz + t + floor, taper + (1 - taper) * .1, mi)]
    rs = [ring(e, z, k) for e, z, k, _ in levels]; n = len(rs[0])
    for i in range(len(rs) - 1): o.add(rs[i] + rs[i + 1], [(k, (k + 1) % n, n + (k + 1) % n, n + k) for k in range(n)], levels[i + 1][3])
    o.add(rs[0], [tuple(range(n))[::-1]], m); o.add(rs[-1], [tuple(range(n))], mi)
def circle(c, r, n, axis=(0, 0, 1), a0=0, a1=360):
    a, b = frame(axis); full = a1 - a0 >= 360
    return [Vector(c) + (a * math.cos(t) + b * math.sin(t)) * r for t in [math.radians(a0 + (a1 - a0) * k / (n if full else n - 1)) for k in range(n)]]


# ------------------------------------------------------------------ what it is made of. GLOSS: flat colours in the game (code, colour)
GLOSS = {'white': (-1.86, (.84, .86, .86)), 'blue': (-1.88, (.012, .050, .20)), 'green': (-1.86, (.0, .20, .12)), 'boot': (-1.7, (.012, .013, .016)), 'bottom': (-1.45, (.045, .055, .085)),
         'steel': (-1.90, (.62, .64, .66)), 'alu': (-1.72, (.50, .52, .54)), 'black': (-1.80, (.018, .019, .022)), 'lens': (-1.95, (.01, .035, .30)), 'lampglass': (-1.97, (.72, .74, .74)),
         'red': (-1.85, (.45, .012, .012)), 'screen': (-1.96, (.006, .012, .018)), 'glow_b': (-.5, (.10, .32, 1.0)), 'glow_g': (-.4, (.08, .75, .32)), 'glow_r': (-.4, (1.0, .06, .03)), 'glow_w': (-.5, (1.0, .95, .82)),
         'navr': (-1.95, (.40, .01, .01)), 'navg': (-1.95, (.01, .30, .09)), 'kevlar': (-1.62, (.055, .06, .068)), 'bronze': (-1.85, (.50, .30, .11))}
for n, (code, rgb) in GLOSS.items(): mat(n, rgb, max(.06, .85 - .73 * min(1, -code - 1)) if code < -1 else .4, 1.0 if n in ('steel', 'alu', 'bronze') else 0, coat=.6 if code < -1.8 else 0)
mat('nonskid', (.46, .49, .50), .92, grain=.16, gscale=420, spots=((.30, .31, .30), .35)); mat('teak', (.40, .24, .12), .75, grain=.42, gscale=26, stretch=(.6, 9, 9), spots=((.24, .15, .08), .5))
mat('caulk', (.02, .02, .022), .9); mat('rubber', (.022, .022, .024), .82, grain=.3, gscale=90, wear=(.10, .10, .10)); mat('fender', (.05, .075, .17), .6, grain=.12, wear=(.16, .18, .26), spots=((.12, .12, .12), .4))
mat('vinyl', (.035, .045, .075), .62, grain=.14, gscale=300, wear=(.10, .11, .14)); mat('piping', (.55, .57, .58), .6); mat('dash', (.030, .032, .036), .7, grain=.15, gscale=260); mat('dial', (.80, .80, .76), .5); mat('mark', (.02, .02, .02), .6)
mat('needle', (.80, .10, .03), .5); mat('rope', (.62, .58, .48), .9, grain=.4, gscale=240); mat('vest', (.75, .72, .03), .8, grain=.1); mat('orange', (.80, .20, .02), .7, grain=.1, wear=(.6, .45, .3)); mat('cabinin', (.50, .52, .53), .8, grain=.05)
mat('wood', (.46, .31, .17), .85, grain=.4, gscale=22, stretch=(.5, 8, 8), wear=(.60, .47, .30), spots=((.20, .13, .07), .6)); mat('tarp', (.06, .10, .075), .85, grain=.25, gscale=160); mat('flagg', (.0, .27, .09), .8); mat('flagw', (.80, .80, .78), .8); mat('flagr', (.60, .02, .03), .8)

# ------------------------------------------------------------------ the lines. Stations from the transom to the stem head
X0, X1 = -3.95, 4.50
SX = [-3.95, -3.0, -2.05, -1.0, .05, 1.1, 2.15, 3.2, 4.05, 4.50]
GY = [1.17, 1.24, 1.28, 1.30, 1.30, 1.255, 1.12, .82, .42, .035]; GZ = [.76, .765, .78, .80, .83, .87, .925, .99, 1.055, 1.10]      # gunwale
CY = [1.07, 1.115, 1.13, 1.12, 1.07, .965, .765, .47, .185, .012]; CZ = [.02, .02, .03, .05, .09, .155, .255, .41, .61, .80]              # chine
KZ = [-.40, -.42, -.43, -.43, -.42, -.40, -.35, -.20, .13, .60]                                                                               # keel
def spl(v, x):
    i = max(0, min(len(SX) - 2, next((k for k in range(len(SX) - 1) if x <= SX[k + 1]), len(SX) - 2))); t = (x - SX[i]) / (SX[i + 1] - SX[i]); p1, p2 = v[i], v[i + 1]
    d1 = (v[i + 1] - v[i - 1]) / (SX[i + 1] - SX[i - 1]) if i > 0 else (p2 - p1) / (SX[i + 1] - SX[i]); d2 = (v[i + 2] - v[i]) / (SX[i + 2] - SX[i]) if i < len(SX) - 2 else (p2 - p1) / (SX[i + 1] - SX[i])
    h = SX[i + 1] - SX[i]; t2 = t * t; t3 = t2 * t; return (2 * t3 - 3 * t2 + 1) * p1 + (t3 - 2 * t2 + t) * h * d1 + (-2 * t3 + 3 * t2) * p2 + (t3 - t2) * h * d2
gy = lambda x: max(.012, spl(GY, x)); gz = lambda x: spl(GZ, x)
def side(x, u):
    """a point of the topsides: u 0 at the chine's lip .. 1 at the gunwale; a little flare forward, a little tumblehome aft"""
    cy, cz = max(.006, spl(CY, x)), spl(CZ, x) + .035; y1, z1 = gy(x), gz(x); f = (x - X0) / (X1 - X0); bulge = .035 * (1 - f) - .055 * f * (1 - f) * 2.2
    y = cy + .03 * min(1, cy * 8) + (y1 - cy - .03 * min(1, cy * 8)) * u + bulge * math.sin(math.pi * u) * min(1, y1 * 3); return max(.004, y), cz + (z1 - cz) * u
def loft(o, rows, m, flip=False, closed=False):
    """[m]: a name, or one for each strip across"""
    n = len(rows[0]); w = n if closed else n - 1
    for i in range(w):
        v = []; f = []
        for r in rows: v += [r[i], r[(i + 1) % n]]
        for k in range(len(rows) - 1): q = (2 * k, 2 * k + 1, 2 * k + 3, 2 * k + 2); f.append(q[::-1] if flip else q)
        o.add(v, f, m if isinstance(m, str) else m[i])
BAND = [(0, 'boot'), (.045, 'white'), (.40, 'blue'), (.74, 'white'), (.775, 'green'), (.83, 'white'), (1.0, None)]
def xs(n, a=X0, b=X1): return [a + (b - a) * (.5 - .5 * math.cos(math.pi * (.10 + .90 * k / (n - 1)))) / 1.0 if False else a + (b - a) * (1 - (1 - k / (n - 1)) ** 1.35) for k in range(n)]
def hull(name='hull', nx=64, step=.09, rails=True):
    """[nx] frames along it; [step] how finely a band is cut across: the lighter copies far away keep the bands' edges"""
    o = Obj(name); U = []; M = []
    for (u, m), (u2, _) in zip(BAND, BAND[1:]):
        n = max(1, round((u2 - u) / step))
        for k in range(n): U.append(u + (u2 - u) * k / n); M.append(m)
    U.append(1.0); X = xs(nx)
    for s in (1, -1):
        loft(o, [[(x + .10 * (z - .8) * max(0, (x - 3.6) / .9) , s * y, z) for y, z in (side(x, u) for u in U)] for x in X], M, s < 0)
        bot = []
        for x in X:
            cy, cz, kz = max(.004, spl(CY, x)), spl(CZ, x), spl(KZ, x); r = []
            zt = lambda t: kz + (cz - kz) * (t - .10 * math.sin(math.pi * t) * min(1, cy))
            tw = 1.0 if zt(1) <= .085 else next((q / 200 for q in range(201) if zt(q / 200) >= .085), 1.0)      # the bottom paint ends level, a hand above the water
            for t in [tw * k / 6 for k in range(7)] + [tw + (1 - tw) * k / 4 for k in range(1, 5)]: r.append((x, s * cy * t, zt(t)))
            y, z = side(x, 0); r += [(x, s * y, cz - .004), (x, s * y, z)]; bot.append(r)
        loft(o, bot, ['bottom'] * 6 + ['white'] * 4 + ['boot'] * 2, s < 0)
        # spray rails under the bottom
        for f in (.42, .72) if rails else ():
            def pt(x, e, d): cy, cz, kz = spl(CY, x), spl(CZ, x), spl(KZ, x); t = f + e / max(.2, cy); return (x, s * cy * t, kz + (cz - kz) * (t - .10 * math.sin(math.pi * t)) - d)
            loft(o, [[pt(x, -.025, 0), pt(x, .012, .024 * min(1, (3.2 - x) * 2)), pt(x, .020, 0)] for x in [X0 + .05 + (3.1 - X0) * k / 26 for k in range(27)]], 'bottom', s < 0)
    # the transom, leaning a little, its edges rounded over
    b = []; x = X0
    for u in U: y, z = side(x, u); b.append((y, z))
    kz = spl(KZ, x); cy, cz = spl(CY, x), spl(CZ, x); ring = [(0, kz), (cy * .5, (kz + cz) / 2 - .02), (cy, cz)] + b
    for (y, z), (y2, z2) in zip(ring, ring[1:]): m = 'bottom' if z2 < .06 else 'white'; o.add([(x, y, z), (x, -y, z), (x, -y2, z2), (x, y2, z2)], [(0, 1, 2, 3)], m)
    return o.build(auto=32)

# ------------------------------------------------------------------ decks and cockpit
CX0, CX1, SOLE, WALL = -3.20, -.78, .34, .235      # the cockpit: its ends, its sole, the width of the side decks
def crown(x, y): g = gy(x); return gz(x) + .012 + .045 * (1 - (y / max(.05, g)) ** 2) * min(1, g)
def deck():
    o = Obj('deck'); N = 12
    def strip(x0, x1, ya, yb, m, n=24, lift=0.0, k=N):
        for s in (1, -1): loft(o, [[(x, s * (ya(x) + (yb(x) - ya(x)) * j / k), crown(x, ya(x) + (yb(x) - ya(x)) * j / k) + lift) for j in range(k + 1)] for x in [x0 + (x1 - x0) * q / n for q in range(n + 1)]], m, s > 0)
    zero = lambda x: 0.0; edge = lambda x: gy(x) - .002; inn = lambda x: gy(x) - WALL
    strip(CX1, X1 - .02, zero, edge, 'white', 40); strip(CX0, CX1, inn, edge, 'white', 20, k=4); strip(X0, CX0, zero, edge, 'white', 8)
    # the toe rail: a low rounded moulding along the edge
    for s in (1, -1):
        rr = []
        for x in xs(56, X0, X1 - .03): y = gy(x); z = gz(x); rr.append([(x, s * max(.003, y - .055), z + .020), (x, s * max(.003, y - .046), z + .048), (x, s * max(.003, y - .022), z + .054), (x, s * max(.003, y - .004), z + .036), (x, s * y, z)])
        loft(o, rr, 'white', s < 0)
    # non-skid panels with rounded ends, a hair proud
    strip(2.52, 3.92, lambda x: .035, lambda x: max(.05, gy(x) - .13), 'nonskid', 18, .004, 6); strip(-.70, 2.30, lambda x: 1.005 if x < 1.3 else 1.005 - .50 * ((x - 1.3) / 1.0) ** 2, lambda x: gy(x) - .085, 'nonskid', 24, .004, 2)
    # the cockpit: the coaming's rounded lip, its walls, the sole
    def ring(e, z, n=7):
        r = []; ra = .10
        for cx, qx, a0 in ((CX1, 1, 0), (CX0, -1, 90)):
            for k in range(n): t = math.radians(a0 + 90 * k / (n - 1)); yy = gy(cx) - WALL - e; r.append((cx - qx * (ra + (e if qx < 0 else 0)) + ra * math.cos(t), yy - ra + ra * math.sin(t), z))
        # the long side follows the gunwale
        a, b = r[:n], r[n:]; mid = [(x, gy(x) - WALL - e, z) for x in [CX1 - .12 - (CX1 - CX0 - .24) * k / 13 for k in range(1, 13)]]; h = a + mid + b; return h + [(x, -y, z) for x, y, z in h[::-1]]
    top = [(x, y, crown(x, abs(y)) + .0) for x, y, _ in ring(-.004, 0)]; lip = [(x, y, z + .022) for x, y, z in top]; l2 = [(x, y * .992, z) for x, y, z in lip]
    loft(o, [top, lip], 'white', closed=True); loft(o, [lip, l2, [(x, y * .985, z - .02) for x, y, z in l2], ring(.02, .60), ring(.03, SOLE + .04), ring(.05, SOLE + .008)], 'white', closed=True)
    q = ring(.05, SOLE + .008); o.add(q, [tuple(range(len(q)))], 'nonskid')
    # teak laid along the boat, a narrow black seam between the planks
    w = .062; k0 = int((gy(-2) - WALL) / w) + 1
    for k in range(-k0, k0 + 1):
        y = k * w
        def lim(x): return gy(x) - WALL - .075
        a = max(CX0 + .08, X0); xa = [x for x in [CX0 + .09 + (CX1 - CX0 - .13) * j / 40 for j in range(41)] if abs(y) + w / 2 < lim(x) - .02]
        if len(xa) < 4: continue
        rbox(o, ((xa[0] + xa[-1]) / 2, y, SOLE + .012), (xa[-1] - xa[0], w - .006, .010), 'teak', .002, seg=1)
    # the after deck joined to the transom's top
    yy = [gy(X0) * (k / 12 * 2 - 1) for k in range(13)]; loft(o, [[(X0, y, crown(X0, abs(y))) for y in yy], [(X0 - .012, y, crown(X0, abs(y)) - .012) for y in yy], [(X0 - .001, y, gz(X0) - .03) for y in yy]], 'white')
    # drains, the hatch to the engine on the after deck with its hinges and ring pulls
    rbox(o, (-3.55, 0, .812), (.58, 1.30, .030), 'white', .05); rbox(o, (-3.55, 0, .829), (.50, 1.20, .006), 'nonskid', .04)
    for s in (1, -1):
        rbox(o, (-3.83, s * .42, .834), (.07, .10, .012), 'steel', .008); lathe(o, [(0, .034), (.007, .034), (.009, .026), (.004, .024), (.004, 0)], 'steel', (-3.36, s * .40, .829), (0, 0, 1), 22)
        for j in range(5): rbox(o, (-3.55 + .035 * (j - 2), s * .92, .826), (.018, .20, .012), 'black', .006, seg=2)       # the engine's air
    return o.build(.0)

def strake():
    """the rubber rubbing strake round the gunwale, with its steel cap forward; the swimming platform; cleats, bollard, anchor roller, bow rail"""
    o = Obj('fittings')
    for s in (1, -1):
        rr = []
        for x in xs(60, X0 - .005, X1 - .012): y, z = side(x, .93); rr.append([(x, s * (y - .002), z + .055), (x, s * (y + .030), z + .046), (x, s * (y + .044), z + .018), (x, s * (y + .044), z - .018), (x, s * (y + .030), z - .046), (x, s * (y - .002), z - .055)])
        loft(o, rr, 'rubber', s < 0); loft(o, [[tuple(Vector(p) + Vector((0, s * .0015, 0))) for p in r[2:4]] for r in rr], 'steel', s < 0) if False else None
        tube(o, [(x, s * (side(x, .93)[0] + .045), side(x, .93)[1]) for x in xs(48, X0 + .03, X1 - .05)], .0065, 'steel', 6)
        o.add(rr[0], [tuple(range(6))], 'rubber')
        for x in (3.28, .62, -3.42): cleat(o, x, s * (gy(x) - .085), crown(x, gy(x) - .085) + .008)
        # chocks at the bow and the quarters
        for x in (3.72, -3.80): y = gy(x) - .03; tube(o, [(x - .07, s * y, gz(x) + .045), (x - .03, s * (y + .004), gz(x) + .085), (x + .03, s * (y + .004), gz(x) + .085), (x + .07, s * y, gz(x) + .045)], .011, 'steel', 10)
    y, z = side(X0, .93); tube(o, [(X0 - .006, yy, z) for yy in [-y + 2 * y * k / 12 for k in range(13)]], .046, 'rubber', 10)
    # the platform on its brackets, teak slats, the ladder folded on it
    rbox(o, (X0 - .235, 0, .245), (.47, 1.86, .050), 'white', .09); rbox(o, (X0 - .475, 0, .245), (.030, 1.66, .060), 'rubber', .012)
    for k in range(6): rbox(o, (X0 - .062 - .066 * k, 0, .274), (.058, 1.64, .012), 'teak', .003, seg=1)
    for s in (1, -1):
        rbox(o, (X0 - .16, s * .66, .150), (.32, .030, .14), 'alu', .006, taper=.55); tube(o, [(X0 - .06, s * .80, .27), (X0 - .06, s * .80, .52), (X0 - .02, s * .80, .60), (X0 + .06, s * .80, .845)], .0125, 'steel', 12)
        tube(o, [(X0 - .40, s * .18, .29), (X0 - .10, s * .18, .29)], .011, 'steel', 10)
    for k in range(3): tube(o, [(X0 - .34 + .10 * k, -.18, .292), (X0 - .34 + .10 * k, .18, .292)], .010, 'steel', 10)
    # bow: the bollard, the roller, the anchor in it, the hatch
    for s in (1, -1): lathe(o, [(0, .030), (.004, .046), (.010, .046), (.014, .024), (.115, .024), (.120, .034), (.140, .034), (.146, .022), (.146, 0)], 'steel', (3.62, s * .075, crown(3.62, .07)), (0, 0, 1), 22)
    tube(o, [(3.62, -.13, crown(3.6, 0) + .075), (3.62, .13, crown(3.6, 0) + .075)], .013, 'steel', 12)
    for s in (1, -1): rbox(o, (4.42, s * .052, 1.155), (.30, .008, .085), 'steel', .003)
    lathe(o, [(-.044, .012), (-.044, .034), (-.022, .022), (.022, .022), (.044, .034), (.044, .012)], 'rubber', (4.53, 0, 1.150), (0, 1, 0), 22)
    tube(o, [(4.02, 0, 1.175), (4.52, 0, 1.180), (4.63, 0, 1.12), (4.66, 0, 1.03)], .014, 'alu', 10); rbox(o, (4.60, 0, .985), (.17, .26, .020), 'alu', .04, taper=.6)
    rbox(o, (2.98, 0, crown(2.98, 0) + .020), (.50, .50, .034), 'white', .07); rbox(o, (2.98, 0, crown(2.98, 0) + .039), (.41, .41, .008), 'black', .05)
    for s in (1, -1): rbox(o, (3.20, s * .17, crown(3.2, .17) + .040), (.045, .055, .014), 'steel', .006)
    # the bow rail: three stanchions a side and the pulpit round the stem
    rail = [(x, gy(x) - .075, gz(x) + h) for x, h in ((1.72, .05), (1.80, .18), (2.02, .255), (2.55, .27), (3.2, .28), (3.75, .285), (4.15, .29))]
    f = [(4.44, .10, 1.375), (4.50, 0, 1.38)]; pts = rail + f + [(x, -y, z) for x, y, z in (rail + f[:1])[::-1]]; tube(o, smooth(pts, 5), .0135, 'steel', 12)
    for s in (1, -1):
        for x in (2.55, 3.35, 4.05): y = gy(x) - .075; tube(o, [(x, s * y, gz(x) + .02), (x, s * y, gz(x) + .275)], .0115, 'steel', 10); lathe(o, [(0, .030), (.006, .030), (.012, .017)], 'steel', (x, s * y, crown(x, y) + .002), (0, 0, 1), 16)
        # the side lights let into the topsides' edge
        x = 3.05; y = gy(x) - .04; rbox(o, (x, s * y, gz(x) + .075), (.115, .045, .050), 'black', .012); rbox(o, (x + .010, s * (y + .020), gz(x) + .075), (.080, .016, .036), 'navr' if s > 0 else 'navg', .010)
    return o.build()
def smooth(p, n):
    p = [Vector(q) for q in p]; out = []
    for i in range(len(p) - 1):
        a = p[max(0, i - 1)]; b, c = p[i], p[i + 1]; d = p[min(len(p) - 1, i + 2)]
        for k in range(n): t = k / n; out.append(.5 * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (3 * b - a - 3 * c + d) * t ** 3))
    return out + [p[-1]]
def cleat(o, x, y, z):
    rbox(o, (x, y, z + .004), (.13, .046, .008), 'steel', .02)
    for e in (-.032, .032): lathe(o, [(0, .017), (.012, .011), (.034, .011)], 'steel', (x + e, y, z + .006), (0, 0, 1), 14)
    tube(o, [(x - .108, y, z + .054), (x - .075, y, z + .047), (x, y, z + .044), (x + .075, y, z + .047), (x + .108, y, z + .054)], lambda t: .0125 - .006 * abs(2 * t - 1) ** 2, 'steel', 12)

# ------------------------------------------------------------------ the wheel cabin: a plan outline lofted up, windows let into it
CZ0, SILL, HEAD, EAVE = .80, 1.150, 1.640, 1.790
def cab(t, z, off=0.0):
    """the outline: t 0 the after corner .. 1 the middle of the front; it leans in as it goes up"""
    h = (z - CZ0) / (EAVE - CZ0); w = .985 - .085 * h + off; xf = 2.33 - .80 * h + off; xs_ = 1.12 - .22 * h; xa = CX1 + .02 - off * .3
    if t < .6: return (xa + (xs_ - xa) * t / .6, w)
    a = math.pi / 2 * (t - .6) / .4; return (xs_ + (xf - xs_) * math.sin(a) ** .92, w * max(0, math.cos(a)) ** .72)
PANES = [(.045, .285), (.325, .555), (.640, .800), (.835, 1.0)]     # in t; the last runs across the middle
def T(n=90): return sorted(set([k / n for k in range(n + 1)] + [q for p in PANES for q in p]))
def full(z, off=0.0, ts=None):
    ts = ts or T(); h = [(*cab(t, z, off), z) for t in ts]; return h + [(x, -y, z) for x, y, z in h[:-1][::-1]]
def cabin():
    o = Obj('cabin'); ts = T(); inpane = lambda a, b: any(p0 - 1e-6 <= a and b <= p1 + 1e-6 for p0, p1 in PANES)
    seg = [inpane(a, b) for a, b in zip(ts, ts[1:])]; seg = seg + seg[::-1]
    def band(z0, z1, n=1, hole=False, off0=0.0, off1=0.0, m='white'):
        for k in range(n):
            a = full(z0 + (z1 - z0) * k / n, off0 + (off1 - off0) * k / n); b = full(z0 + (z1 - z0) * (k + 1) / n, off0 + (off1 - off0) * (k + 1) / n)
            for i in range(len(a) - 1):
                if hole and seg[i]: continue
                o.add([a[i], a[i + 1], b[i + 1], b[i]], [(0, 1, 2, 3)], m)
    band(CZ0, 1.015, 3); band(1.015, 1.060, 1, m='blue'); band(1.060, SILL, 1); band(SILL, HEAD, 4, True); band(HEAD, EAVE, 2)
    # a foot moulding on the deck, the brow over the windows
    a, b, c = full(.835, .022), full(.905, .018), full(.925, .0); loft(o, [a, b, c], 'white')
    # the inner lining and the reveals of the windows
    li = lambda z: full(z, -.035)
    for z0, z1, hole in ((.86, SILL, False), (SILL, HEAD, True), (HEAD, EAVE, False)):
        a, b = li(z0), li(z1)
        for i in range(len(a) - 1):
            if not (hole and seg[i]): o.add([a[i], a[i + 1], b[i + 1], b[i]], [(3, 2, 1, 0)], 'cabinin')
    for p0, p1 in PANES:
        for s in (1, -1):
            loop = [(p0, SILL), (p0, HEAD)] + [(t, HEAD) for t in ts if p0 < t < p1] + [(p1, HEAD), (p1, SILL)] + [(t, SILL) for t in ts[::-1] if p0 < t < p1]
            P = lambda t, z, off: (cab(t, z, off)[0], s * cab(t, z, off)[1], z); mid = p1 == 1.0
            q = [P(t, z, 0) for t, z in loop]; r = [P(t, z, -.035) for t, z in loop]; n = len(q); f = [(i, (i + 1) % n, n + (i + 1) % n, n + i) for i in range(n) if not (mid and loop[i][0] == 1.0 and loop[(i + 1) % n][0] == 1.0)]
            o.add(q + r, f, 'black')
            # the black gasket round the pane (the middle one is one pane: no upright on the centre line)
            g = [P(t, z, .002) for t, z in loop]
            if mid: k = next(i for i in range(n) if loop[i] == (1.0, HEAD)); g = g[k + 1:] + g[:k + 1]
            tube(o, g, .0105, 'rubber', 7, closed=not mid)
    # the roof: a flat dome with a rounded brow that throws the rain clear, a groove round it, a hatch
    def shut(z, off): f = full(z, off); a, b = f[0], f[-1]; return f + [(a[0], b[1] + (a[1] - b[1]) * k / 12, z) for k in range(1, 12)]
    rr = [shut(EAVE - .010, .012), shut(EAVE - .014, .050), shut(EAVE + .004, .066), shut(EAVE + .028, .066), shut(EAVE + .046, .052)]
    x0 = .62
    for k in range(1, 9): q = 1 - (k / 8) ** 1.0; e = shut(EAVE + .046, .052); rr.append([(x0 + (x - x0) * q, y * q, EAVE + .046 + .052 * (1 - q * q)) for x, y, z in e])
    loft(o, rr, 'white', closed=True)
    u = li(EAVE - .012); o.add(u, [tuple(range(len(u)))], 'cabinin'); u = li(.865); o.add(u, [tuple(range(len(u)))[::-1]], 'nonskid')
    for s in (1, -1): tube(o, [(x, s * .73, roofz(x, .73) + h) for x, h in ((-.45, -.01), (-.42, .055), (.0, .06), (.55, .06), (1.0, .055), (1.03, -.01))], .0125, 'steel', 12)
    # ---- the after bulkhead, with the sliding door to port and its window
    x = CX1 + .02; t = .035
    def panel(y0, y1, z0, z1, m='white', d=t, xx=x): rbox(o, (xx - d / 2 + .0, (y0 + y1) / 2, (z0 + z1) / 2), (d, y1 - y0, z1 - z0), m, .002, seg=1)
    for y0, y1, z0, z1 in ((-.985, .115, SOLE, EAVE + .02), (.685, .975, SOLE, EAVE + .02), (.115, .685, SOLE, 1.10), (.115, .685, 1.62, EAVE + .02)): panel(y0, y1, z0, z1)
    # the door slides on two rails; a groove shows its edge
    for y in (.052, .748): rbox(o, (x - t - .002, y, 1.06), (.008, .012, 1.34), 'black', .002, seg=1)
    rbox(o, (x - t - .010, .22, 1.745), (.022, 1.10, .024), 'steel', .004)
    lp = [(x - t - .002, y, z) for y, z in rr2(.40, 1.36, .57, .52, .05)]; tube(o, lp, .009, 'rubber', 7, True)
    rbox(o, (x - .036, .40, .39), (.030, .72, .018), 'steel', .003); rbox(o, (x - .044, .10, 1.02), (.020, .024, .16), 'steel', .008)
    # ---- inside, seen through the glass: the forward helm's dash, two seats, the chart table
    rbox(o, (1.42, 0, 1.055), (.42, 1.36, .19), 'dash', .06, taper=.92); rbox(o, (1.28, -.36, 1.17), (.10, .40, .12), 'dash', .03); rbox(o, (1.225, -.42, 1.175), (.012, .15, .085), 'screen', .004); rbox(o, (1.225, -.25, 1.175), (.012, .11, .085), 'screen', .004)
    tube(o, [(1.12 + .05 * math.cos(q), -.40 + .16 * math.sin(q), 1.14 + .15 * math.cos(q)) for q in [tau * k / 28 for k in range(28)]], .011, 'black', 8, True); tube(o, [(1.12, -.40, 1.14), (1.32, -.40, 1.07)], .014, 'steel', 10)
    for y in (-.40, .40): seat(o, .58, y, .865, .42)
    rbox(o, (-.28, -.62, 1.02), (.62, .50, .030), 'teak', .02); rbox(o, (-.28, -.62, .94), (.54, .42, .15), 'cabinin', .02); rbox(o, (-.30, .60, 1.00), (.66, .46, .14), 'vinyl', .05); rbox(o, (-.30, .60, .90), (.62, .42, .10), 'cabinin', .02)
    return o.build(.0)
def roofz(x, y):
    """the roof's height at (x, y)"""
    best = 0
    lo, hi = 0.0, 1.0
    for t in [k / 40 for k in range(41)]:
        cx, cy = cab(t, EAVE + .046, .052); dx, dy = cx - .62, cy
        a = math.atan2(abs(y), x - .62); b = math.atan2(dy, dx)
        if t == 0 or b >= a: q = math.hypot(x - .62, y) / max(.05, math.hypot(dx, dy)); best = EAVE + .046 + .052 * (1 - min(1, q) ** 2)
    return best
def rr2(cy, cz, w, h, r, n=6):
    out = []
    for qy, qz, a0 in ((1, 1, 0), (-1, 1, 90), (-1, -1, 180), (1, -1, 270)):
        for k in range(n + 1): a = math.radians(a0 + 90 * k / n); out.append((cy + qy * (w / 2 - r) + r * math.cos(a), cz + qz * (h / 2 - r) + r * math.sin(a)))
    return out
def seat(o, x, y, z, h):
    lathe(o, [(0, .15), (.012, .15), (.020, .06), (h - .06, .055), (h - .05, .11), (h - .03, .11)], 'alu', (x, y, z), (0, 0, 1), 26)
    cushion(o, (x, y, z + h + .02), (.44, .47, .10)); cushion(o, (x - .20, y, z + h + .32), (.10, .46, .50), .05)
    for s in (1, -1): tube(o, [(x - .20, y + s * .245, z + h + .06), (x - .20, y + s * .255, z + h + .24), (x - .02, y + s * .255, z + h + .25), (x + .10, y + s * .255, z + h + .245)], .016, 'black', 10)
def cushion(o, c, s, lean=0.0):
    """an upholstered block: bulging faces, a piped seam round it"""
    c = Vector(c); n = 10; v = []; f = []; hx, hy, hz = [q / 2 for q in s]
    def P(a, b, d):
        # a point of the unit cube, rounded and puffed
        p = Vector((a, b, d)); m = max(abs(a), abs(b), abs(d)); q = Vector((a, b, d)); l = q.length; k = .80 + .20 * m / l * 1.0; q = q * (k if l > 0 else 1) * 1.05
        return c + Vector((q.x * hx + lean * q.z, q.y * hy, q.z * hz))
    for ax in range(3):
        for sg in (1, -1):
            o0 = len(v)
            for i in range(n + 1):
                for j in range(n + 1): e = [0, 0, 0]; e[ax] = sg; e[(ax + 1) % 3] = -1 + 2 * i / n; e[(ax + 2) % 3] = -1 + 2 * j / n; v.append(P(*e))
            for i in range(n):
                for j in range(n): a = o0 + i * (n + 1) + j; q = (a, a + n + 1, a + n + 2, a + 1); f.append(q if sg > 0 else q[::-1])
    o.add(v, f, 'vinyl')
    thin = min(range(3), key=lambda i: s[i]); a1, a2 = [i for i in range(3) if i != thin]; lp = []
    for k in range(40): t = tau * k / 40; e = [0, 0, 0]; cc, ss = math.cos(t), math.sin(t); m = max(abs(cc), abs(ss)); e[a1] = cc / m; e[a2] = ss / m; e[thin] = .72; lp.append(P(*e))
    tube(o, lp, .0045, 'piping', 6, True)
def glass():
    """the panes, drawn see-through"""
    o = Obj('glass'); ts = T()
    for p0, p1 in PANES:
        q = [t for t in ts if p0 <= t <= p1]
        for s in (1, -1): loft(o, [[(cab(t, z, -.010)[0], s * cab(t, z, -.010)[1], z) for t in q] for z in (SILL, (SILL + HEAD) / 2, HEAD)], 'lampglass', s > 0)
    o.add([(CX1 + .004, y, z) for y, z in rr2(.40, 1.36, .57, .52, .05)], [tuple(range(28))], 'lampglass')
    # the spray screen over the outside helm
    n = 16; a = [(HX - .02 + .10 * math.cos(q), -.56 + .44 * math.sin(q), HTOP - .005) for q in [math.radians(-86 + 172 * k / n) for k in range(n + 1)]]
    b = [(x - .055, -.56 + (y + .56) * .93, z + .15) for x, y, z in a]; loft(o, [a, b], 'lampglass')
    return o.build()

# ------------------------------------------------------------------ the outside helm in the cockpit (core/Helms.PILOTINA has the same numbers)
HX, HTOP, STEP = -.86, 1.545, .74
SEAT = (-1.70, -.56, 1.285); WHEEL = (-1.265, -.56, 1.585); WR = .172
UPV = Vector((.5 / .995, 0, .86 / .995)); TOW = Vector((-.86 / .995, 0, .5 / .995))
def helm():
    o = Obj('helm')
    # the console: a moulded box against the bulkhead, its face laid back
    prof = [(CX1, SOLE), (-1.09, SOLE), (-1.09, .72), (-1.13, 1.30), (-1.155, 1.36), (-1.135, 1.41), (-.985, HTOP - .012), (-.95, HTOP), (CX1, HTOP)]; y0, y1 = -1.02, -.11
    v = [(x, y, z) for y in (y0, y1) for x, z in prof]; n = len(prof); o.add(v, [(k, k + 1, n + k + 1, n + k) for k in range(n - 1)] + [tuple(range(n)), tuple(range(n, 2 * n))[::-1]], 'white')
    # the instrument panel let into the laid-back face
    A = Vector((-1.135, 0, 1.41)); B = Vector((-.985, 0, HTOP - .012)); up = (B - A).normalized(); nrm = Vector((-up.z, 0, up.x)); L = (B - A).length
    def P(u, y, off=0.0): return A + up * (L * u) + nrm * off + Vector((0, y, 0))
    def plate(u, y, du, w, m, off, th=.004, r=.006):
        c = P(u, y, off); q = [c + up * a + Vector((0, b, 0)) for b, a in rr2(0, 0, w, du * L, min(r, w * .45, du * L * .45), 3)]; k = len(q); o.add(q + [p - nrm * th for p in q], [tuple(range(k)), *[(i, (i + 1) % k, k + (i + 1) % k, k + i) for i in range(k)]], m)
    plate(.5, -.565, .90, .86, 'dash', .004)
    # three dials: a white face, a chrome bezel, ticks and a needle
    for y, rot in ((-.93, .5), (-.82, -.6), (-.71, 1.2)):
        c = P(.50, y, .006); rr = .042; fr = lambda a, r, h=0.0: c + up * (math.cos(a) * r) + Vector((0, math.sin(a) * r, 0)) + nrm * h
        o.add([fr(tau * k / 26, rr) for k in range(26)], [tuple(range(26))], 'dial'); tube(o, [fr(tau * k / 26, rr, .003) for k in range(26)], .0045, 'steel', 8, True)
        for k in range(11): a = -2.2 + 4.4 * k / 10; w = .0012 if k % 5 else .0022; d = Vector((0, 1, 0)) * math.cos(a) * w - up * math.sin(a) * w; o.add([fr(a, .029, .0012) - d, fr(a, .037, .0012) - d, fr(a, .037, .0012) + d, fr(a, .029, .0012) + d], [(0, 1, 2, 3)], 'mark')
        d = Vector((0, 1, 0)) * math.cos(rot) * .0018 - up * math.sin(rot) * .0018; o.add([fr(rot + math.pi, .008, .002) - d, fr(rot, .033, .002), fr(rot + math.pi, .008, .002) + d], [(0, 1, 2)], 'needle'); lathe(o, [(0, .0055), (.004, .005), (.005, 0)], 'black', c, nrm, 12)
    # the radar and chart screen on its bracket, the switch panel, the siren's box with its buttons, the key
    c = Vector(RADAR); q = rr2(0, 0, .285, .205, .014, 4); fr = lambda y, z, d: c + RUP * z + Vector((0, y, 0)) + RN * d; k = len(q)
    o.add([fr(y, z, .0) for y, z in q] + [fr(y * .97, z * .97, -.050) for y, z in q], [tuple(range(k)), tuple(range(k, 2 * k))[::-1]] + [(i, (i + 1) % k, k + (i + 1) % k, k + i) for i in range(k)], 'black')
    o.add([fr(y, z, .0015) for y, z in rr2(.018, 0, .220, .172, .006, 3)], [tuple(range(16))], 'screen')
    for i in range(5): lathe(o, [(0, .0065), (.003, .0060), (.003, 0)], 'dash' if i else 'red', fr(-.116, .066 - .033 * i, .001), RN, 12)
    rbox(o, (c.x + .055, c.y, c.z - .115), (.035, .10, .06), 'alu', .008)
    for r_ in (.028, .056, .080): tube(o, [fr(.018 + r_ * math.sin(t), r_ * math.cos(t), .0022) for t in [tau * k / 36 for k in range(36)]], .0007, 'glow_g', 4, True)
    for i in range(8): y = -.565 + .026 * i; plate(.24, y, .11, .015, 'black', .010, .006, .002); plate(.36, y, .025, .006, 'glow_g' if i in (0, 3) else 'glow_r' if i == 5 else 'dash', .0065, .002, .001)
    plate(.62, -.475, .42, .20, 'black', .007, .004)
    for i in range(3):
        for j in range(2): plate(.72 - .19 * j, -.535 + .06 * i, .13, .042, ('red', 'glow_b', 'dash')[i] if j == 0 else 'dash', .012, .006, .003)
    # the radio with its handset on the curly cord
    rbox(o, (-1.02, -.245, HTOP + .030), (.12, .17, .058), 'black', .008); o.add([(-1.0805, -.245 + a, HTOP + .036 + b) for a, b in rr2(-.03, 0, .070, .026, .003, 2)], [tuple(range(12))], 'glow_g')
    for i in range(2): lathe(o, [(0, .011), (.014, .010), (.015, 0)], 'dash', (-1.080, -.290 + .115 * i, HTOP + .020), (-1, 0, 0), 14)
    rbox(o, (-1.085, -.145, HTOP - .005), (.030, .050, .085), 'black', .010); cd = [(-1.075 + .009 * math.cos(t * 9), -.160 - .012 * math.sin(math.pi * t / 20) * 6 + .009 * math.sin(t * 9), HTOP - .05 - .06 * math.sin(math.pi * t / 20) + .002 * t) for t in [k / 6 for k in range(121)]]; tube(o, cd, .0022, 'black', 5)
    lathe(o, [(0, .016), (.006, .016), (.008, .012), (.008, 0)], 'steel', P(.16, -.36, .005), nrm, 18)
    # the lever's binnacle; the wheel's boss
    rbox(o, (-1.03, LEVER[1], HTOP + .005), (.15, .075, .060), 'black', .02); tube(o, [Vector(WHEEL) - TOW * .015, Vector(WHEEL) - TOW * .20], .030, 'black', 16)
    # the wind screen's steel edge
    n = 16; e = [(HX - .02 + .10 * math.cos(q) - .055, -.56 + .44 * math.sin(q) * .93, HTOP + .145) for q in [math.radians(-86 + 172 * k / n) for k in range(n + 1)]]; tube(o, [(e[0][0] + .055, e[0][1] / 1 - .03, HTOP - .005)] + e + [(e[-1][0] + .055, e[-1][1] + .03, HTOP - .005)], .008, 'steel', 8)
    # the helmsman's step with its locker door, his seat on its pillar, the hand rail along the bulkhead
    rbox(o, (-1.60, -.585, (SOLE + STEP) / 2 + .01), (1.00, .90, STEP - SOLE - .02), 'white', .05); rbox(o, (-1.60, -.585, STEP + .004), (.92, .82, .010), 'nonskid', .04); rbox(o, (-1.60, -.128, .54), (.62, .016, .26), 'white', .004); lathe(o, [(0, .02), (.006, .02), (.007, .012), (.003, 0)], 'steel', (-1.38, -.121, .56), (0, 1, 0), 18)
    lathe(o, [(0, .16), (.012, .16), (.022, .055), (.40, .050), (.41, .12), (.435, .12)], 'steel', (SEAT[0], SEAT[1], STEP), (0, 0, 1), 28)
    cushion(o, (SEAT[0], SEAT[1], SEAT[2] - .050), (.42, .48, .11)); cushion(o, (SEAT[0] - .245, SEAT[1], SEAT[2] + .20), (.09, .46, .36), -.03)
    for s in (1, -1): tube(o, [(SEAT[0] - .14, SEAT[1] + s * .20, SEAT[2] - .09), (SEAT[0] - .29, SEAT[1] + s * .20, SEAT[2] - .06), (SEAT[0] - .295, SEAT[1] + s * .20, SEAT[2] + .14)], .014, 'steel', 10)
    # the bench across the stern of the cockpit, the locker with the crew's things, a lifebuoy, the coiled line, the boathook
    rbox(o, (-2.99, 0, .56), (.36, 1.72, .40), 'white', .03)
    for y in (-.57, 0, .57): cushion(o, (-2.99, y, .80), (.38, .555, .10)); cushion(o, (-3.155, y, .985), (.085, .55, .26), -.02)
    c = Vector((-.812, .88, 1.36))      # (the buoy hangs on the bulkhead, to port)
    buoy(o, Vector((-1.02, 1.008, .60)))
    n = 260; tube(o, [(-2.45 + (.14 + .008 * math.sin(t * .7)) * math.cos(t), .72 + (.14 + .008 * math.sin(t * .7)) * math.sin(t), SOLE + .028 + .012 * (t / tau % 5)) for t in [k / n * tau * 5 for k in range(n + 1)]], .0105, 'rope', 7)
    tube(o, [(-2.90, 1.10, .985 - .13), (-.95, 1.13, .985 - .13)], .013, 'teak', 10); tube(o, [(-.95, 1.13, .855), (-.86, 1.13, .855), (-.82, 1.12, .885), (-.84, 1.11, .91)], .008, 'steel', 8)
    return o.build(.0)
def buoy(o, c):
    pts = lambda r, k, n: [c + Vector((r * math.cos(t), 0, r * math.sin(t))) for t in [k + tau / 8 * .92 * j / (n - 1) for j in range(n)]]
    for k in range(8): tube(o, pts(.165, tau * k / 8 + .02, 8), .042, 'orange' if k % 2 == 0 else 'piping', 12)
RADAR = (-1.02, -.565, 1.695); RUP = Vector((.26, 0, .966)).normalized(); RN = Vector((-.966, 0, .26)).normalized()
LEVER = (-1.03, -.945, HTOP + .035)
def wheel():
    """origin on its axis, that lies along x (turned into place by the game); three steel spokes, a stitched grip"""
    o = Obj('wheel'); tube(o, circle((0, 0, 0), WR, 48, (1, 0, 0)), .0145, 'black', 12, True)
    for k in range(3): t = math.radians(90 + 120 * k); d = Vector((0, math.cos(t), math.sin(t))); tube(o, [d * .03 + Vector((-.012, 0, 0)), d * .09 + Vector((-.008, 0, 0)), d * (WR - .004)], lambda u: .011 - .004 * u, 'steel', 10)
    lathe(o, [(-.030, .040), (.004, .040), (.012, .032), (.014, 0)], 'black', axis=(1, 0, 0), seg=26); lathe(o, [(.0141, .018), (.0146, .017), (.0146, 0)], 'blue', axis=(1, 0, 0), seg=22); return o.build()
def lever():
    """origin on its axis (across the boat); up is neutral"""
    o = Obj('lever'); lathe(o, [(-.040, .024), (.040, .024)], 'steel', axis=(0, 1, 0), seg=20); tube(o, [(0, .03, 0), (-.005, .032, .05), (-.012, .02, .10), (-.014, 0, .118)], .0085, 'steel', 10); lathe(o, [(-.034, 0), (-.034, .012), (-.02, .017), (.02, .017), (.034, .012), (.034, 0)], 'black', (-.014, 0, .122), (0, 1, 0), 18); return o.build()
def sweep():
    """the radar's turning ray, origin in the middle of the screen, in the y-z plane"""
    o = Obj('sweep'); n = 10; o.add([(0, 0, 0)] + [(0, .080 * math.sin(a), .080 * math.cos(a)) for a in [math.radians(-28 * k / n) for k in range(n + 1)]], [(0, k + 1, k + 2) for k in range(n)], 'glow_g'); return o.build()
def blip():
    o = Obj('blip'); lathe(o, [(0, .0042), (.0008, .0036), (.0008, 0)], 'glow_r', axis=(-1, 0, 0), seg=12); return o.build()

# ------------------------------------------------------------------ on the roof
BAR = (.92, 0, EAVE + .112)
def roofkit():
    o = Obj('roofkit'); x, _, z = BAR
    # the light bar on its two feet: a clear middle, blue ends
    for s in (1, -1): rbox(o, (x, s * .40, z - .028), (.13, .05, .040), 'black', .010); rbox(o, (x, s * .395, z + .040), (.235, .36, .082), 'lens', .040)
    rbox(o, (x, 0, z + .005), (.26, 1.18, .026), 'black', .05); rbox(o, (x, 0, z + .040), (.225, .40, .078), 'white', .035); rbox(o, (x, 0, z + .084), (.225, 1.12, .010), 'black', .04)
    for s in (1, -1):
        for k in range(3): rbox(o, (x, s * (.28 + .115 * k), z + .042), (.242, .008, .070), 'black', .03)
    # the siren's two trumpets ahead of it
    for s in (1, -1): zz = roofz(1.22, .30) + .055; lathe(o, [(-.14, .022), (-.05, .026), (.02, .038), (.07, .062), (.085, .070), (.082, .062), (.03, .034), (.0, .015)], 'steel', (1.18, s * .30, zz), (1, 0, 0), 24); rbox(o, (1.13, s * .30, zz - .040), (.06, .03, .05), 'alu', .006)
    # the mast to port at the after edge: a goalpost leg, the radome on its shelf, the white light, the flag
    zr = roofz(-.42, .52); mast = smooth([(-.30, .52, zr - .01), (-.36, .52, zr + .16), (-.42, .52, zr + .24), (-.50, .50, zr + .26)], 6); tube(o, mast, .024, 'white', 14); lathe(o, [(0, .055), (.008, .055), (.014, .030)], 'white', (-.30, .52, zr - .004), (0, 0, 1), 20)
    rbox(o, (-.46, .50, zr + .272), (.26, .26, .012), 'white', .03); lathe(o, [(0, .10), (.01, .155), (.05, .165), (.085, .155), (.110, .115), (.120, .05), (.122, 0)], 'white', (-.46, .50, zr + .278), (0, 0, 1), 36); lathe(o, [(.045, .1662), (.053, .1662)], 'blue', (-.46, .50, zr + .278), (0, 0, 1), 36)
    lathe(o, [(0, .012), (.05, .010), (.052, .020), (.095, .020), (.100, .013), (.100, 0)], 'lampglass', (-.60, .50, zr + .27), (0, 0, 1), 18)
    # two whip aerials, laid back for the bridges
    for y, l in ((.80, 1.05), (-.78, .85)):
        zz = roofz(-.35, .78); lathe(o, [(0, .020), (.05, .016), (.09, .010)], 'black', (-.35, y, zz - .01), (-.70, 0, .72), 14); d = Vector((-.92, 0, .39)); tube(o, [Vector((-.41, y, zz + .055)) + d * l * k / 6 for k in range(7)], lambda t: .0045 - .003 * t, 'white', 7)
    # the searchlight's foot (its head turns: a part of its own)
    lathe(o, [(0, .060), (.012, .060), (.020, .035), (.050, .032), (.055, .040), (.062, .040)], 'white', (LAMP[0], LAMP[1], roofz(LAMP[0], LAMP[1]) - .006), (0, 0, 1), 24)
    # the flag aft
    tube(o, [(X0 + .10, -.98, .80), (X0 - .08, -.98, 1.42)], .010, 'teak', 10); fl = []
    for i in range(13): u = i / 12; fl.append([(X0 - .06 - .40 * u, -.98 + .035 * math.sin(u * 7) * u, 1.38 - .06 * u - .24 * j / 5 + .010 * math.sin(u * 9 + j)) for j in range(6)])
    for a, b, m in ((0, 4, 'flagg'), (4, 8, 'flagw'), (8, 12, 'flagr')): loft(o, fl[a:b + 1], m)
    return o.build()
LAMP = (1.36, 0, 0)
def lamp():
    """the searchlight's head, origin on its pivot, shining along +x"""
    o = Obj('lamp'); lathe(o, [(-.115, 0), (-.112, .035), (-.085, .062), (-.02, .074), (.055, .078), (.060, .074), (.056, .070)], 'white', (0, 0, .085), (1, 0, 0), 30); lathe(o, [(.050, .070), (.052, 0)], 'lampglass', (0, 0, .085), (1, 0, 0), 30)
    for s in (1, -1): tube(o, [(0, s * .015, .002), (0, s * .060, .010), (0, s * .087, .040), (0, s * .087, .088)], .009, 'steel', 9); lathe(o, [(0, .014), (.012, .012), (.012, 0)], 'black', (0, s * .078, .085), (0, s, 0), 14)
    return o.build()
def lampon(): o = Obj('lampon'); lathe(o, [(.0535, .068), (.0560, .050), (.0570, 0)], 'glow_w', (0, 0, .085), (1, 0, 0), 26); return o.build()
def lens(s, name): o = Obj(name); x, _, z = BAR; rbox(o, (x, s * .395, z + .040), (.245, .345, .072), 'glow_b', .042); return o.build()

# ------------------------------------------------------------------ the words and the bands on it. No real body's badge: a plain blue shield with a wave
def words():
    o = Obj('words')
    def text(t, size, at, ydir, m, place):
        c = bpy.data.curves.new('t', 'FONT'); c.body = t; c.size = size; c.align_x = 'CENTER'; c.align_y = 'CENTER'; c.space_character = 1.12; c.offset = size * .012; c.resolution_u = 3; q = bpy.data.objects.new('t', c); S.collection.objects.link(q); bpy.context.view_layer.update()
        me = bpy.data.meshes.new_from_object(q.evaluated_get(bpy.context.evaluated_depsgraph_get())); bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.triangulate(bm, faces=bm.faces); bmesh.ops.subdivide_edges(bm, edges=[e for e in bm.edges if e.calc_length() > .09], cuts=1); bmesh.ops.triangulate(bm, faces=bm.faces)
        bm.verts.index_update(); o.add([place(p.co.x, p.co.y) for p in bm.verts], [tuple(w.index for w in f.verts) for f in bm.faces], m); bm.free(); bpy.data.objects.remove(q)
    for s in (1, -1):
        def onhull(a, b, x0=0.0, u0=.57):
            x = x0 - s * a; u = u0 + b / (gz(x) - spl(CZ, x) - .035); y, z = side(x, u); return (x, s * (y + .0035), z)
        text('POLIZIA LOCALE', .235, 0, s, 'white', lambda a, b: onhull(a, b, .75))
        text('PL 07', .115, 0, s, 'blue', lambda a, b: onhull(a, b, 3.05, .20))
        text('112', .15, 0, s, 'white', lambda a, b: onhull(a, b, -3.10))
        # the shield on the cabin's side
        def oncab(a, b, xc=.52, zc=1.0): return (xc - s * a, s * (cab(.3, zc + b)[1] + .004), zc + b)
    text('POLIZIA', .155, 0, 1, 'blue', lambda a, b: (X0 - .0035, -a, .53 + b))
    # on the roof, for whoever looks down from a bridge
    text('PL 07', .30, 0, 1, 'blue', lambda a, b: (.22 + b, -a, roofz(.22 + b, a) + .004))
    return o.build()

# ------------------------------------------------------------------ what the upgrades add
def drive(o, y, k=1.0):
    """a stern drive's leg: the upper housing, the cavitation plate, the gearcase, the skeg, two three-bladed propellers"""
    x = X0 - .02
    rbox(o, (x - .10, y, -.02), (.22, .20 * k, .30), 'black', .05); rbox(o, (x - .26, y, -.12), (.26, .13 * k, .40), 'black', .055, taper=.8); rbox(o, (x - .30, y, -.32), (.42, .20 * k, .014), 'black', .05)
    lathe(o, [(-.28, .010), (-.24, .040), (-.10, .056), (.06, .056), (.13, .044)], 'black', (x - .28, y, -.52), (1, 0, 0), 22); rbox(o, (x - .26, y, -.42), (.22, .045, .22), 'black', .02); rbox(o, (x - .27, y, -.64), (.15, .016, .17), 'black', .006, taper=.55)
    for d, w in ((0, 1), (.055, -1)):
        for q in range(3):
            v = []; f = []
            for i in range(7):
                r = .045 + .135 * k * i / 6; c = .052 * math.sin(math.pi * min(1, .28 + .62 * i / 6)) ; a0 = tau * q / 3 + d * 9 + w * .25 * i / 6; pit = .75 - .35 * i / 6
                for j in range(5): e = c * (j / 4 * 2 - 1); a = a0 + e * math.cos(pit) / r; v.append((x - .47 - d + w * e * math.sin(pit), y + r * math.cos(a), -.52 + r * math.sin(a)))
            for i in range(6):
                for j in range(4): a = i * 5 + j; f.append((a, a + 1, a + 6, a + 5))
            o.add(v, f, 'bronze')
        lathe(o, [(-.03, .044), (.03, .046)], 'bronze', (x - .47 - d, y, -.52), (1, 0, 0), 18)
def drive1(): o = Obj('eng_single'); drive(o, 0); return o.build(.002)
def drive2(): o = Obj('eng_twin'); drive(o, .36, .92); drive(o, -.36, .92); return o.build(.002)
def eng1():
    o = Obj('eng_1')
    for s in (1, -1): lathe(o, [(0, .062), (.05, .062), (.055, .056), (.02, .050), (.01, 0)], 'steel', (X0 - .002, s * .78, .20 + .30), (-1, 0, 0), 26); lathe(o, [(0, .074), (.006, .074), (.008, .062)], 'steel', (X0 - .002, s * .78, .50), (-1, 0, 0), 26)
    return o.build()
def eng2():
    o = Obj('eng_2')      # a raised cowl over the bigger engine, with its two intakes
    rbox(o, (-3.55, 0, .880), (.46, .86, .10), 'white', .09, taper=1.12)
    for s in (1, -1):
        rbox(o, (-3.34, s * .22, .885), (.05, .28, .058), 'black', .015)
        for k in range(4): rbox(o, (-3.316, s * .22, .866 + .013 * k), (.012, .26, .004), 'steel', .001, seg=1)
    return o.build(.004)
def eng4():
    o = Obj('eng_4')
    for s in (1, -1): rbox(o, (X0 - .16, s * .80, -.02), (.32, .44, .014), 'steel', .02); tube(o, [(X0 - .01, s * .80, .20), (X0 - .20, s * .80, -.01)], .014, 'steel', 10); tube(o, [(X0 - .01, s * .80, .22), (X0 - .08, s * .80, .14)], .022, 'black', 12)
    for s in (1, -1): lathe(o, [(0, .062), (.05, .062), (.055, .056), (.02, .050), (.01, 0)], 'steel', (X0 - .002, s * .62, .50), (-1, 0, 0), 26)
    return o.build(.002)
def eng5():
    o = Obj('eng_5')
    text = [(-3.55 + .16, -.30), (-3.55 + .16, .30)]
    rbox(o, (-3.55, 0, .938), (.30, .60, .012), 'red', .05); 
    for k in range(5): rbox(o, (-3.65 + .05 * k, 0, .948), (.018, .52, .014), 'kevlar', .006)
    return o.build(.002)
def gear1():
    o = Obj('gear_1'); z = roofz(1.28, .0)       # the loudhailer: a square horn on a yoke, to port
    c = Vector((1.26, .56, roofz(1.1, .56) + .085)); a = [(c.x + .13, y, zz) for y, zz in rr2(c.y, c.z, .20, .125, .02)]; b = [(c.x - .02, y, zz) for y, zz in rr2(c.y, c.z, .07, .055, .015)]; d = [(c.x - .12, y, zz) for y, zz in rr2(c.y, c.z, .085, .075, .03)]
    loft(o, [d, b, a, [(x - .006, c.y + (y - c.y) * .94, c.z + (q - c.z) * .92) for x, y, q in a], [(x + .01, y, q) for x, y, q in b]], 'black', closed=True); o.add(d, [tuple(range(len(d)))], 'black'); rbox(o, (c.x - .06, c.y, c.z - .055), (.05, .05, .06), 'alu', .008); return o.build()
def gear2():
    o = Obj('gear_2'); x = 1.50           # a row of flood lamps along the brow
    for k in range(-3, 4): y = .155 * k; xx = x - .13 * abs(y) ** 1.6; z = roofz(xx - .06, abs(y)) + .050; rbox(o, (xx, y, z), (.055, .135, .072), 'black', .012); rbox(o, (xx + .028, y, z), (.006, .118, .056), 'lampglass', .008); rbox(o, (xx - .02, y, z - .045), (.03, .03, .03), 'alu', .004)
    return o.build(.0012)
def gear3():
    o = Obj('gear_3'); zr = roofz(-.42, .52)      # the open radar's gearbox above the dome's shelf (its bar turns: radarbar)
    lathe(o, [(0, .09), (.02, .10), (.05, .095), (.075, .05), (.085, .035)], 'white', (-.46, .50, zr + .396), (0, 0, 1), 28); return o.build()
RBAR = (-.46, .50, 0)
def radarbar(): o = Obj('radarbar'); rbox(o, (0, 0, .024), (.075, .92, .046), 'white', .022); rbox(o, (.038, 0, .024), (.004, .88, .018), 'blue', .001, seg=1); lathe(o, [(-.004, .032), (.006, .032)], 'white', axis=(0, 0, 1), seg=20); return o.build(.004)
def gear4():
    o = Obj('gear_4'); x, y = 1.10, -.56; z = roofz(x, .56)       # the thermal camera: a ball in its fork
    lathe(o, [(0, .062), (.014, .062), (.02, .045), (.035, .045)], 'white', (x, y, z - .004), (0, 0, 1), 24)
    for s in (1, -1): rbox(o, (x, y + s * .064, z + .085), (.055, .016, .12), 'white', .02)
    lathe(o, [(.058 * -math.cos(t), .058 * math.sin(t)) for t in [math.pi * k / 14 for k in range(15)]], 'white', (x, y, z + .108), (1, 0, 0), 26); lathe(o, [(.052, .030), (.060, .028), (.060, .022), (.054, .020), (.054, 0)], 'screen', (x, y, z + .118), (1, 0, .05), 20); return o.build()
def gear5():
    o = Obj('gear_5'); c = Vector((.10, -.42, 0)); c.z = roofz(.10, .42) + .012      # the drone on its pad
    lathe(o, [(0, .20), (.006, .20), (.007, .185)], 'black', (c.x, c.y, c.z - .008), (0, 0, 1), 34); tube(o, circle(c + Vector((0, 0, .001)), .165, 40), .003, 'glow_b', 5, True)
    rbox(o, c + Vector((0, 0, .062)), (.15, .080, .042), 'alu', .022); rbox(o, c + Vector((.07, 0, .045)), (.035, .035, .032), 'black', .010); lathe(o, [(0, .010), (.008, .009), (.008, 0)], 'screen', c + Vector((.088, 0, .045)), (1, 0, 0), 14)
    for sx in (1, -1):
        for sy in (1, -1): p = c + Vector((sx * .115, sy * .115, .070)); tube(o, [c + Vector((sx * .05, sy * .03, .062)), p], .008, 'alu', 9); lathe(o, [(-.012, .013), (.016, .013), (.018, .006)], 'black', p, (0, 0, 1), 16); a = .6 + sx + sy * .7; d = Vector((math.cos(a), math.sin(a), 0)); w = Vector((-d.y, d.x, 0)) * .008; o.add([p + d * .072 + w * .6 + Vector((0, 0, .019)), p + d * .072 - w * .6 + Vector((0, 0, .019)), p - w + Vector((0, 0, .021)), p - d * .072 - w * .6 + Vector((0, 0, .019)), p - d * .072 + w * .6 + Vector((0, 0, .019)), p + w + Vector((0, 0, .021))], [(0, 1, 2, 5), (5, 2, 3, 4)], 'black'); tube(o, [p + Vector((0, 0, -.008)), p + Vector((sx * .012, sy * .012, -.062))], .0045, 'black', 6)
    return o.build(.0008)
def fender(o, x, s, r, l, m='fender'):
    y, z = side(x, .93); yy = s * (y + .044 + r); zt = gz(x) - .10; lathe(o, [(0, .010), (.0, .022), (.035, .028), (.055, r * .55), (.10, r * .92), (.14, r), (l - .14, r), (l - .10, r * .92), (l - .055, r * .55), (l - .035, .028), (l, .022), (l, .010)], m, (x, yy, zt - l), (0, 0, 1), 26)
    tube(o, [(x, yy, zt), (x, yy - s * .02, zt + .07), (x, s * (gy(x) - .01), gz(x) + .062), (x, s * (gy(x) - .085), gz(x) + .05)], .0065, 'rope', 7)
    for zz in (zt - .02, zt - l + .02): tube(o, circle((x, yy, zz), .020, 14, (0, 1, 0)), .006, 'rope', 6, True)
def fenders():
    o = Obj('fenders')
    for s in (1, -1):
        for x in (2.45, -1.05, -3.0): fender(o, x, s, .068, .50)
    return o.build()
def hull1():
    o = Obj('hull_1')
    for s in (1, -1):
        for x in (2.5, -.95, -2.15, -3.35): fender(o, x, s, .095, .62, 'rubber')
    return o.build()
def hull2():
    o = Obj('hull_2')       # a second, deeper rubber along the band's foot, held by steel plates
    for s in (1, -1):
        rr = []
        for x in xs(50, X0, 4.05): y, z = side(x, .36); rr.append([(x, s * (y - .002), z + .05), (x, s * (y + .040), z + .036), (x, s * (y + .056), z), (x, s * (y + .040), z - .036), (x, s * (y - .002), z - .05)])
        loft(o, rr, 'rubber', s < 0)
        for r in (rr[0], rr[-1]): o.add(r, [tuple(range(5))], 'rubber')
    return o.build()
def hull3():
    o = Obj('hull_3')       # the stem band and the plates on the forefoot
    X = [3.55, 3.75, 3.95, 4.12, 4.28, 4.40, 4.47]
    for s in (1, -1):
        rr = []
        for x in X: r = []; 
        g = [[(x + .004, s * (side(x, u)[0] + .006), side(x, u)[1]) for u in (0, .2, .4, .6, .8, .99)] for x in X[1:]]; loft(o, g, 'steel', s < 0)
    tube(o, [(4.515 + .012 * k / 8, 0, .80 + .30 * k / 8) for k in range(9)], .022, 'steel', 12); return o.build()
def hull4():
    o = Obj('hull_4')       # woven kevlar panels where boats meet: bow quarters and amidships
    for s in (1, -1):
        for a, b in ((1.95, 3.35), (-1.9, -.35)):
            loft(o, [[(x, s * (side(x, u)[0] + .007), side(x, u)[1]) for u in (.05, .14, .24, .33)] for x in [a + (b - a) * k / 14 for k in range(15)]], 'kevlar', s < 0)
            for x in (a + .04, (a + b) / 2, b - .04):
                for u in (.08, .30): y, z = side(x, u); lathe(o, [(0, .010), (.004, .009), (.005, 0)], 'steel', (x, s * (y + .007), z), (0, s, 0), 12)
    return o.build()
def hull5():
    o = Obj('hull_5')       # push knees on the bow: a steel frame faced with rubber
    for s in (1, -1):
        tube(o, smooth([(4.18, s * .36, 1.06), (4.52, s * .30, 1.10), (4.66, s * .24, .98), (4.60, s * .20, .72), (4.42, s * .13, .60)], 5), .024, 'steel', 12); rbox(o, (4.69, s * .235, .93), (.055, .13, .40), 'rubber', .02)
        for k in range(4): rbox(o, (4.722, s * .235, .79 + .092 * k), (.014, .12, .045), 'rubber', .006)
    for z in (.80, 1.03): tube(o, [(4.63, -.24, z), (4.665, 0, z), (4.63, .24, z)], .018, 'steel', 12)
    return o.build(.002)

# ------------------------------------------------------------------ what goes over the side of a smuggler, and the laser gun
def crate():
    """origin where it floats: a slatted wooden crate with a tarpaulin and a rope round it"""
    o = Obj('crate'); L, W, H = .62, .44, .40; z0 = -.17
    for s in (1, -1):
        for k in range(4): z = z0 + .05 + .098 * k; rbox(o, (0, s * (W / 2 - .008), z), (L, .016, .080), 'wood', .003, seg=1); rbox(o, (s * (L / 2 - .008), 0, z), (.016, W - .03, .080), 'wood', .003, seg=1)
        for q in (1, -1): rbox(o, (q * (L / 2 - .035), s * (W / 2 + .008), z0 + H / 2), (.055, .016, H), 'wood', .003, seg=1); rbox(o, (s * (L / 2 + .008), q * (W / 2 - .035), z0 + H / 2), (.016, .055, H), 'wood', .003, seg=1)
    rbox(o, (0, 0, z0 + H - .035), (L - .03, W - .03, .05), 'tarp', .03); rbox(o, (0, 0, z0 + .02), (L - .03, W - .03, .03), 'wood', .003)
    for x in (-.17, .17): tube(o, [(x + .004 * math.sin(k), y, z) for k, (y, z) in enumerate(rr2(0, z0 + H / 2, W + .045, H + .02, .03, 4))], .007, 'rope', 7, True)
    return o.build(.0016)
def laser():
    """the speed gun: origin in the palm's hold, pointing along +x"""
    o = Obj('laser'); rbox(o, (.01, 0, -.01), (.036, .030, .11), 'black', .010, taper=.95); rbox(o, (.045, 0, .085), (.20, .072, .085), 'dash', .016); rbox(o, (.045, 0, .131), (.16, .050, .010), 'black', .01)
    for y in (-.017, .017): lathe(o, [(0, .0165), (.014, .0165), (.014, .013), (.006, .012), (.006, 0)], 'black', (.144, y, .088), (1, 0, 0), 20); lathe(o, [(.007, .012), (.008, 0)], 'screen', (.144, y, .088), (1, 0, 0), 18)
    o.add([(-.0555, y, .088 + z) for y, z in rr2(0, 0, .054, .050, .005, 3)], [tuple(range(16))], 'screen'); o.add([(-.0560, y, .092 + z) for y, z in rr2(0, 0, .036, .020, .003, 2)], [tuple(range(12))], 'glow_r'); rbox(o, (.034, 0, .028), (.012, .010, .022), 'red', .003); return o.build(.0010)

def papers():
    """the boat's papers in their folder, open: origin in the thumb's hold at the lower edge, the pages facing -x"""
    o = Obj('papers')
    for s in (1, -1):
        rbox(o, (.012, s * .056, .085), (.004, .108, .155), 'blue', .002, seg=1); rbox(o, (.008, s * .055, .085), (.003, .098, .143), 'dial', .001, seg=1)
        for k in range(7): rbox(o, (.0062, s * .055 - .006 * (k % 3), .135 - .016 * k), (.0008, .076 - .012 * (k % 3), .0035), 'mark', .0002, seg=1)
    return o.build()

PARTS = [hull, deck, strake, cabin, helm, roofkit, words, fenders, glass, wheel, lever, sweep, blip, lamp, lampon, lambda: lens(1, 'lens_l'), lambda: lens(-1, 'lens_r'), drive1, drive2, eng1, eng2, eng4, eng5, gear1, gear2, gear3, radarbar, gear4, gear5, hull1, hull2, hull3, hull4, hull5, crate, laser, papers]
ALL = [p() for p in PARTS]; D = {o.name: o for o in ALL}
for o in ALL: print(o.name, sum(len(p.vertices) - 2 for p in o.data.polygons), 'triangles', [round(v, 3) for v in o.dimensions])
BODY = ['hull', 'deck', 'fittings', 'cabin', 'helm', 'roofkit', 'words']
def pose(level):
    """everything where it sits on the boat, with the parts of an upgrade [level] shown"""
    z = roofz(LAMP[0], 0) + .052; D['lamp'].location = D['lampon'].location = (LAMP[0], 0, z); D['radarbar'].location = (RBAR[0], RBAR[1], roofz(-.42, .52) + .484); D['lever'].location = LEVER; D['lever'].rotation_euler = (0, .35, 0)
    D['wheel'].location = WHEEL; D['wheel'].rotation_euler = Vector((1, 0, 0)).rotation_difference(TOW).to_euler()
    for n in ('sweep', 'blip'): D[n].location = Vector(RADAR) + RN * .003 + Vector((0, .018, 0)); D[n].rotation_euler = Vector((-1, 0, 0)).rotation_difference(RN).to_euler()
    hide = {'crate', 'laser', 'papers', 'lens_r'} | ({'eng_twin'} if level < 3 else {'eng_single'}) | {f'{t}_{k}' for t in ('eng', 'gear', 'hull') for k in range(level + 1, 6)} | ({'radarbar'} if level < 3 else set()) | ({'fenders'} if level >= 1 else set()) | ({'eng_2'} if False else set())
    for o in ALL: o.hide_render = o.name in hide

if 'render' in sys.argv:
    names = [a for a in sys.argv[2:] if a not in ('render', 'export')]
    w = bpy.data.worlds.new('w'); S.world = w; w.use_nodes = True; bg = w.node_tree.nodes['Background']; bg.inputs[0].default_value = (.58, .70, .88, 1); bg.inputs[1].default_value = .85
    for rot, e, c, an in (((.75, .15, .6), 3.6, (1, .94, .85), .03), ((1.1, 0, -2.2), .9, (.8, .9, 1), .4)): l = bpy.data.lights.new('s', 'SUN'); l.energy = e; l.color = c; l.angle = an; q = bpy.data.objects.new('s', l); q.rotation_euler = rot; S.collection.objects.link(q)
    g = bpy.data.meshes.new('g'); g.from_pydata([(-40, -40, 0), (40, -40, 0), (40, 40, 0), (-40, 40, 0)], [], [(0, 1, 2, 3)]); go = bpy.data.objects.new('g', g); S.collection.objects.link(go); gm = bpy.data.materials.new('g'); gm.use_nodes = True; b = gm.node_tree.nodes['Principled BSDF']; b.inputs['Base Color'].default_value = (.045, .10, .10, 1); b.inputs['Roughness'].default_value = .18; g.materials.append(gm)
    m = MATS['lampglass'].copy(); m.node_tree.nodes['Principled BSDF'].inputs['Alpha'].default_value = .22; D['glass'].data.materials[0] = m
    cam = bpy.data.cameras.new('c'); cam.clip_start = .02; co = bpy.data.objects.new('c', cam); S.collection.objects.link(co); S.camera = co
    S.render.engine = 'CYCLES'; S.cycles.samples = 40; S.cycles.use_denoising = True; S.view_settings.view_transform = 'AgX'; S.view_settings.look = 'AgX - Medium High Contrast'; S.render.resolution_x = 1100; S.render.resolution_y = 660
    def shot(name, loc, at, lens=50, level=0, water=True):
        if names and name not in names: return
        pose(level); go.hide_render = not water; co.location = loc; co.rotation_euler = (Vector(loc) - Vector(at)).to_track_quat('Z', 'Y').to_euler(); cam.lens = lens; S.render.filepath = f'{OUT}/{name}.png'; bpy.ops.render.render(write_still=True)
    shot('side', (0.2, 16, 1.6), (0.2, 0, .85), 60); shot('bow', (9.5, 6.5, 3.2), (.6, 0, .8), 55); shot('stern', (-9.0, -5.5, 3.2), (-.5, 0, .75), 55); shot('top', (0, .01, 17), (0, 0, 0), 60)
    shot('cockpit', (-4.6, 1.4, 3.1), (-1.6, -.3, .95), 35); shot('helm', (SEAT[0] - .02, SEAT[1], 2.12), (-.95, SEAT[1], 1.66), 22); shot('eyes', (-1.62, -.56, 2.10), (3, -.5, 1.85), 20); shot('roof', (3.6, 2.6, 3.4), (.4, 0, 1.9), 45)
    shot('full', (9.0, -6.5, 3.0), (.5, 0, .8), 55, 5); shot('fullaft', (-8.6, 6.0, 3.4), (-.5, 0, .8), 55, 5); shot('under', (-8, 4, -1.2), (-3, 0, 0), 45, 3, False)
    if not names or 'props' in names:
        for o in ALL: o.hide_render = o.name not in ('crate', 'laser')
        go.hide_render = True; D['laser'].location = (.75, 0, .05); co.location = (.9, -1.9, .9); co.rotation_euler = (Vector(co.location) - Vector((.3, 0, .05))).to_track_quat('Z', 'Y').to_euler(); cam.lens = 60; S.render.filepath = f'{OUT}/props.png'; bpy.ops.render.render(write_still=True); D['laser'].location = (0, 0, 0)

# ------------------------------------------------------------------ into the game
if 'export' in sys.argv:
    from PIL import Image
    SZ = 1024; K = 2
    for o in ALL: o.location = (0, 0, 0); o.rotation_euler = (0, 0, 0); o.hide_render = False
    MATT = [o for o in ALL if any(m.name not in GLOSS for m in o.data.materials) and o.name != 'glass']
    for o in ALL: o.data.uv_layers.new(name='uv'); a = o.data.color_attributes.new('ao', 'FLOAT_COLOR', 'CORNER'); o.data.color_attributes.active_color = a
    bpy.ops.object.select_all(action='DESELECT')
    for o in MATT:
        o.select_set(True)
        for p in o.data.polygons: p.select = o.data.materials[p.material_index].name not in GLOSS
    bpy.context.view_layer.objects.active = MATT[0]; bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.uv.smart_project(angle_limit=math.radians(62), island_margin=.001, area_weight=.2); bpy.ops.uv.select_all(action='SELECT')
    bpy.ops.uv.average_islands_scale(); bpy.ops.uv.pack_islands(margin=.0012, rotate=True); bpy.ops.object.mode_set(mode='OBJECT')
    S.render.engine = 'CYCLES'; S.cycles.use_denoising = False; w = S.world or bpy.data.worlds.new('w'); S.world = w; w.light_settings.distance = .6
    # which parts shade each other: what is bolted on the boat; the loose things shade only themselves
    LOOSE = {'crate', 'laser', 'papers', 'wheel', 'lever', 'lamp', 'lampon', 'sweep', 'blip', 'radarbar'}
    def alone(o):
        for q in bpy.data.objects:
            if q.type == 'MESH': q.hide_render = not (q is o or (o.name not in LOOSE and q.name in BODY))
    def bake(kind, target):
        im = None
        if target == 'IMAGE_TEXTURES':
            im = bpy.data.images.new(kind, SZ * K, SZ * K, alpha=False); im.colorspace_settings.name = 'sRGB' if kind == 'EMIT' else 'Non-Color'
            for m in bpy.data.materials:
                if m.use_nodes: nt = m.node_tree; t = nt.nodes.get('bk') or nt.nodes.new('ShaderNodeTexImage'); t.name = 'bk'; t.image = im; nt.nodes.active = t
        S.render.bake.target = target; S.render.bake.margin = 5 * K; S.cycles.samples = 1 if kind == 'EMIT' else 28; first = True
        for o in (MATT if im else ALL):
            bpy.ops.object.select_all(action='DESELECT'); alone(o); o.select_set(True); bpy.context.view_layer.objects.active = o; S.render.bake.use_clear = first and im is not None; first = False; bpy.ops.object.bake(type=kind)
        if im: im.filepath_raw = f'/tmp/_pol_{kind}.png'; im.file_format = 'PNG'; im.save(); return np.asarray(Image.open(im.filepath_raw).convert('RGB'), 'f4') / 255
    bake('AO', 'VERTEX_COLORS'); ao = bake('AO', 'IMAGE_TEXTURES')
    for m in MATS.values(): nt = m.node_tree; b = nt.nodes['Principled BSDF']; e = nt.nodes.new('ShaderNodeEmission'); nt.links.new(b.inputs['Base Color'].links[0].from_socket, e.inputs[0]); nt.links.new(e.outputs[0], [n for n in nt.nodes if n.type == 'OUTPUT_MATERIAL'][0].inputs[0])
    col = bake('EMIT', 'IMAGE_TEXTURES'); q = col * (.40 + .60 * ao[..., :1] ** .8)
    Image.fromarray((np.clip(q, 0, 1) * 255 + .5).astype('u1')).resize((SZ, SZ), Image.LANCZOS).save(OUT + '/launch.jpg', quality=90)
    def mesh(o, ratio):
        c = o.copy(); c.data = o.data.copy(); S.collection.objects.link(c)
        if ratio < 1: d = c.modifiers.new('d', 'DECIMATE'); d.ratio = ratio; d.use_collapse_triangulate = True
        me = bpy.data.meshes.new_from_object(c.evaluated_get(bpy.context.evaluated_depsgraph_get())); me.calc_loop_triangles(); n = len(me.loop_triangles); out = np.zeros((n * 3, 12), 'f4')
        def get(coll, attr, k, t='f4', size=None): a = np.zeros((size or len(coll)) * k, t); coll.foreach_get(attr, a); return a.reshape(-1, k) if k > 1 else a
        li = get(me.loop_triangles, 'loops', 3, 'i4').ravel(); vi = get(me.loops, 'vertex_index', 1, 'i4'); co = get(me.vertices, 'co', 3); uv = get(me.uv_layers['uv'].data, 'uv', 2); mi = get(me.loop_triangles, 'material_index', 1, 'i4'); a = get(me.color_attributes['ao'].data, 'color', 4)[:, 0]
        no = np.array([x.vector for x in me.corner_normals], 'f4'); out[:, :3] = co[vi[li]]; out[:, 3:6] = no[li]; out[:, 6] = uv[li, 0]; out[:, 7] = 1 - uv[li, 1]
        # a corner's shade is the mean round its point, so the gelcoat has no facets of light and dark
        s = np.zeros(len(me.vertices)); w = np.zeros(len(me.vertices)); np.add.at(s, vi, a); np.add.at(w, vi, 1); sh = (s / np.maximum(w, 1))[vi[li]]
        for i, m in enumerate(me.materials):
            k = np.repeat(mi == i, 3)
            if m.name in GLOSS:
                code, rgb = GLOSS[m.name]; out[k, 8] = code; g = .45 + .55 * np.clip(sh[k], 0, 1) ** .8 if code < -1 else np.ones(k.sum())
                # the weather: a yellowish tide mark above the water, streaks under the strake
                z = out[k, 2]; dirt = np.clip(1 - np.abs(z - .10) / .16, 0, 1) * .16 if m.name == 'white' and o.name == 'hull' else np.zeros(k.sum())
                for ch in range(3): out[k, 9 + ch] = rgb[ch] * g * (1 - dirt * (.7, .9, 1.5)[ch])
                out[k, 6:8] = 0
            else: out[k, 8] = 200; out[k, 9:12] = 1
        bpy.data.objects.remove(c); return out
    def save(name, a): open(f'{OUT}/{name}.mesh', 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9)); print(name, len(a) // 3, 'triangles')
    tri = {o.name: sum(len(p.vertices) - 2 for p in o.data.polygons) for o in ALL}; whole = sum(tri[n] for n in BODY)
    # the hull's bands and the words are never thinned out by the decimator (it eats their edges): far away a hull drawn with fewer frames
    far = [D['hull'], D['hull'], hull('h2', 22, 1.0, False), hull('h3', 10, 1.0, False)]
    for o in far[2:]: o.data.uv_layers.new(name='uv'); a = o.data.color_attributes.new('ao', 'FLOAT_COLOR', 'CORNER'); a.data.foreach_set('color', np.ones(len(a.data) * 4, 'f4'))
    rest = [n for n in BODY if n not in ('hull', 'words')]; wr = sum(tri[n] for n in rest)
    for lod, goal in enumerate((48000, 13000, 5000, 1500)):
        save(f'launch_{lod}', np.concatenate([mesh(far[lod], 1)] + ([mesh(D['words'], 1)] if lod < 2 else []) + [mesh(D[n], min(1, goal / wr)) for n in rest]))
    for o in ALL:
        if o.name not in BODY: save(o.name, mesh(o, min(1, 9000 / tri[o.name])))
    # the anchors the game needs, printed so core/Helms and render/PoliceLaunch can be checked against them
    print('LAMP', LAMP[0], roofz(LAMP[0], 0) + .052, 'RADARBAR', RBAR, roofz(-.42, .52) + .484, 'BAR', BAR, 'RADAR', RADAR, 'LEVER', LEVER, 'SEAT', SEAT, 'WHEEL', WHEEL)

# ------------------------------------------------------------------ the pictures of the upgrades page and the job's card
if 'pictures' in sys.argv:
    from PIL import Image
    w = bpy.data.worlds.new('w'); S.world = w; w.use_nodes = True; bg = w.node_tree.nodes['Background']; bg.inputs[0].default_value = (.60, .72, .90, 1); bg.inputs[1].default_value = .8
    for rot, e, c, an in (((.75, .15, .6), 3.4, (1, .94, .85), .03), ((1.1, 0, -2.2), 1.2, (.8, .9, 1), .4), ((.5, 0, 2.6), 1.0, (1, 1, 1), .3)): l = bpy.data.lights.new('s', 'SUN'); l.energy = e; l.color = c; l.angle = an; q = bpy.data.objects.new('s', l); q.rotation_euler = rot; S.collection.objects.link(q)
    m = MATS['lampglass'].copy(); m.node_tree.nodes['Principled BSDF'].inputs['Alpha'].default_value = .22; D['glass'].data.materials[0] = m
    cam = bpy.data.cameras.new('c'); cam.clip_start = .02; co = bpy.data.objects.new('c', cam); S.collection.objects.link(co); S.camera = co
    S.render.engine = 'CYCLES'; S.cycles.samples = 72; S.cycles.use_denoising = True; S.view_settings.view_transform = 'AgX'; S.view_settings.look = 'AgX - Medium High Contrast'
    def pic(file, loc, at, lens, show, size, card=False):
        pose(0)
        for n in show: D[n].hide_render = False
        if 'eng_twin' in show: D['eng_single'].hide_render = True
        if 'hull_1' in show: D['fenders'].hide_render = True
        S.render.film_transparent = card; S.render.image_settings.color_mode = 'RGBA' if card else 'RGB'; bg.inputs[0].default_value = (.60, .72, .90, 1) if card else (.10, .15, .22, 1); bg.inputs[1].default_value = .85 if card else 1.6
        S.render.resolution_x, S.render.resolution_y = size; co.location = loc; co.rotation_euler = (Vector(loc) - Vector(at)).to_track_quat('Z', 'Y').to_euler(); cam.lens = lens; S.render.filepath = '/tmp/pic.png'; bpy.ops.render.render(write_still=True); im = Image.open('/tmp/pic.png')
        im.save(f'{OUT}/{file}', quality=88, method=6) if card else im.convert('RGB').save(f'{OUT}/{file}', quality=86)
    P = (560, 420)
    if 'card' in sys.argv: pic('polizia.webp', (9.8, -7.7, 3.6), (.20, 0, .78), 55, [], (900, 560), True); sys.exit()
    up = lambda t, k: [f'{t}_{i}' for i in range(1, k + 1) if f'{t}_{i}' in D]
    for k in range(6):
        e = up('eng', k) + (['eng_twin'] if k >= 3 else []); low = k in (0, 3, 4)
        pic(f'pol_engine_{k}.jpg', *(((-7.2, 2.6, -.9 if k != 4 else .5), (-4.1, 0, -.1), 45) if low else ((-6.4, 1.9, 1.35), (-3.95, .15, .55), 48) if k == 1 else ((-5.2, 1.7, 2.1), (-3.5, 0, .85), 48)), e, P)
        g = up('gear', k) + (['radarbar'] if k >= 3 else [])
        pic(f'pol_gear_{k}.jpg', *(((-1.9, .3, 1.95), (-1.0, -.45, 1.58), 38), ((2.9, 1.6, 2.45), (1.2, .45, 1.95), 50), ((3.7, -1.2, 2.3), (1.35, 0, 1.9), 48), ((-2.5, 2.2, 2.8), (-.45, .5, 2.2), 50), ((2.7, -1.9, 2.4), (1.1, -.5, 1.98), 58), ((-1.4, -1.9, 2.75), (.1, -.42, 1.95), 52))[k], g, P)
        h = up('hull', k)
        pic(f'pol_hull_{k}.jpg', *(((6.2, 5.0, 1.9), (1.2, .4, .6), 45), ((1.2, 5.2, 1.6), (-1.4, 1.2, .55), 42), ((3.2, 5.6, 1.2), (.4, 1.2, .5), 45), ((7.0, 2.6, 1.3), (4.1, .1, .75), 50), ((4.8, 4.6, 1.1), (2.4, .9, .55), 48), ((7.2, 2.2, 1.7), (4.3, 0, .9), 50))[k], h, P)
    pic('polizia.webp', (9.8, -7.7, 3.6), (.20, 0, .78), 55, [], (900, 560), True)
