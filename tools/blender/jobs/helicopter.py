#!/usr/bin/env python3
"""The police helicopter: an original model with the proportions of an AW139 (rotor 13.8 m, five blades; tail rotor 2.7 m, four;
fuselage 13.5 m), white and blue, the word POLIZIA and no crest. Metres, x to the nose, y to port, z up, x 0 = the mast, z 0 = the ground.
The skin is lofted and hollowed, the windows are cut through it and the panes are the very pieces cut out. What moves is a part of
its own with its origin on its hinge: a blade, the head, the tail's, the searchlight's yoke and its lamp.
usage: python3 helicopter.py OUTDIR [render [names]] [export]      needs: pip install bpy"""
import bpy, bmesh, sys, math, random, struct, zlib, os
import numpy as np
from mathutils import Vector, Matrix, Euler
OUT = os.path.abspath(sys.argv[1]); os.makedirs(OUT, exist_ok=True)
bpy.ops.wm.read_factory_settings(use_empty=True)
S = bpy.context.scene; tau = 2 * math.pi
MATS = {}
# (code: -1.x how glossy, -0.x it glows; colour)
GLOSS = {'white': (-1.88, (.82, .84, .85)), 'blue': (-1.88, (.014, .065, .27)), 'pale': (-1.6, (.62, .65, .67)), 'dark': (-1.25, (.030, .032, .036)), 'line': (-1.1, (.10, .11, .12)), 'black': (-1.75, (.014, .015, .017)), 'rubber': (-1.12, (.022, .022, .024)),
         'steel': (-1.9, (.58, .60, .62)), 'gun': (-1.55, (.10, .105, .11)), 'hot': (-1.5, (.16, .11, .075)), 'soot': (-1.05, (.018, .016, .015)), 'orange': (-1.55, (.86, .30, .02)), 'blade': (-1.45, (.40, .42, .43)), 'glass': (-1.97, (.020, .026, .030)),
         'lens': (-1.97, (.70, .73, .76)), 'mirror': (-1.95, (.80, .82, .84)), 'navr': (-1.95, (.42, .01, .01)), 'navg': (-1.95, (.01, .32, .10)), 'cloth': (-1.05, (.030, .036, .055)), 'suit': (-1.08, (.045, .060, .095)), 'skin': (-1.15, (.52, .31, .22)), 'helmet': (-1.85, (.76, .78, .80)),
         'visor': (-1.97, (.012, .012, .016)), 'screen': (-.12, (.05, .22, .30)), 'screeng': (-.12, (.05, .30, .12)), 'word': (-1.5, (.88, .89, .90)), 'glow': (-.9, (1.0, .96, .86)), 'vest': (-1.05, (.62, .60, .04))}
for n, (code, rgb) in GLOSS.items():
    m = bpy.data.materials.new(n); m.use_nodes = True; b = m.node_tree.nodes['Principled BSDF']; b.inputs['Base Color'].default_value = (*rgb, 1); b.inputs['Roughness'].default_value = max(.06, .85 - .73 * min(1, -code - 1)) if code < -1 else .5
    b.inputs['Metallic'].default_value = .9 if n in ('steel', 'mirror') else 0; b.inputs['Coat Weight'].default_value = .5 if code < -1.8 else 0; MATS[n] = m
    if code > -1: b.inputs['Emission Color'].default_value = (*rgb, 1); b.inputs['Emission Strength'].default_value = -code * 3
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
def smooth(p, n):
    p = [Vector(q) for q in p]; out = []
    for i in range(len(p) - 1):
        a = p[max(0, i - 1)]; b, c = p[i], p[i + 1]; d = p[min(len(p) - 1, i + 2)]
        for k in range(n): t = k / n; out.append(.5 * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (3 * b - a - 3 * c + d) * t ** 3))
    return out + [p[-1]]
# ------------------------------------------------------------------ the lines, off the drawing: x, half width, belly, roof, how square
ST = [(4.49, .02, .82, .88, 2.0), (4.40, .24, .66, 1.05, 2.1), (4.20, .47, .55, 1.17, 2.2), (3.85, .72, .47, 1.31, 2.4), (3.45, .90, .43, 1.43, 2.7), (3.20, .97, .42, 1.55, 2.9), (2.85, 1.04, .42, 1.86, 3.1), (2.50, 1.08, .42, 2.12, 3.3), (2.20, 1.10, .42, 2.21, 3.5),
      (1.5, 1.12, .42, 2.25, 3.7), (.5, 1.13, .42, 2.27, 3.8), (-.6, 1.13, .42, 2.28, 3.8), (-1.5, 1.11, .43, 2.29, 3.6), (-2.1, 1.03, .52, 2.32, 3.3), (-2.8, .82, .74, 2.38, 2.9), (-3.4, .57, .97, 2.44, 2.5), (-3.9, .42, 1.12, 2.46, 2.3), (-5.2, .33, 1.32, 2.42, 2.2), (-6.6, .25, 1.52, 2.36, 2.2), (-7.5, .19, 1.66, 2.33, 2.2), (-8.05, .10, 1.86, 2.26, 2.1), (-8.2, .02, 2.0, 2.12, 2.0)][::-1]
def lerp(tab, x, k):
    """a monotone cubic through the table's column [k]"""
    X = [r[0] for r in tab]; V = [r[k] for r in tab]; n = len(X); x = max(X[0], min(X[-1], x)); i = max(0, min(n - 2, next((j for j in range(n - 1) if x <= X[j + 1]), n - 2))); h = X[i + 1] - X[i]; d = [(V[j + 1] - V[j]) / (X[j + 1] - X[j]) for j in range(n - 1)]
    def m(j):
        if j == 0: return d[0]
        if j == n - 1: return d[-1]
        return 0 if d[j - 1] * d[j] <= 0 else 2 * d[j - 1] * d[j] / (d[j - 1] + d[j])
    t = (x - X[i]) / h; return (2 * t ** 3 - 3 * t * t + 1) * V[i] + (t ** 3 - 2 * t * t + t) * h * m(i) + (3 * t * t - 2 * t ** 3) * V[i + 1] + (t ** 3 - t * t) * h * m(i + 1)
def sec(x, off=0.0): hw, z0, z1, e = (lerp(ST, x, k) for k in (1, 2, 3, 4)); return max(.004, hw - off), z0 + off, z1 - off, e
def yat(x, z, off=0.0):
    """how far out the skin is at (x, z)"""
    hw, z0, z1, e = sec(x, off); s = max(-1, min(1, (z - (z0 + z1) / 2) / ((z1 - z0) / 2))); return hw * max(0, 1 - abs(s) ** e) ** (1 / e)
BANDX = [(-8.2, 1.90, 2.02), (-6.0, 1.72, 2.02), (-4.2, 1.40, 1.92), (-2.6, .98, 1.46), (-1.0, .74, 1.06), (.8, .66, .84), (2.4, .66, .74), (3.4, .70, .72), (4.49, .80, .802)]
def bands(x):
    _, z0, z1, _ = sec(x); a, b = lerp(BANDX, x, 1), lerp(BANDX, x, 2); m = (z1 - z0); a = min(z1 - .10 * m, max(z0 + .10 * m, a)); return a, min(z1 - .07 * m, max(a + .012 * m, b))
def ring(x, off, n=(9, 5, 14), striped=True):
    """round a section from the keel up the port side to the roof and down again: points, and the colour of each strip"""
    hw, z0, z1, e = sec(x, off); zc, hz = (z0 + z1) / 2, (z1 - z0) / 2; a, b = bands(x); sa, sb = (a - zc) / hz, (b - zc) / hz; sa = max(-.97, min(.9, sa)); sb = max(sa + .004, min(.96, sb))
    th = lambda s: math.asin(max(-1, min(1, math.copysign(abs(s) ** (e / 2), s)))); A = [th(-1), th(sa), th(sb), th(1)]; P = []; C = []
    for k in range(3):
        for i in range(n[k]): P.append(A[k] + (A[k + 1] - A[k]) * i / n[k]); C.append(('white', 'blue', 'white')[k] if striped else 'dark')
    P.append(A[3]); pts = []
    for t in P: c, s = math.cos(t), math.sin(t); pts.append((hw * max(0, c) ** (2 / e), zc + hz * math.copysign(abs(s) ** (2 / e), s)))
    return [(x, y, z) for y, z in pts] + [(x, -y, z) for y, z in pts[-2:0:-1]], C + C[::-1]
def tubeloft(o, rows, cols, caps=True):
    n = len(rows[0]); base = len(o.v); o.v += [tuple(p) for r in rows for p in r]
    for i in range(len(rows) - 1):
        for k in range(n): o.f.append([base + i * n + k, base + i * n + (k + 1) % n, base + (i + 1) * n + (k + 1) % n, base + (i + 1) * n + k]); o.m.append(cols[k])
    if caps:
        for i, r in ((0, 0), (len(rows) - 1, 1)): q = [base + i * n + k for k in range(n)]; o.f.append(q if r else q[::-1]); o.m.append(cols[-1])
def xs(a, b, n): return [a + (b - a) * k / (n - 1) for k in range(n)]
def solid(name, off, striped=True, x0=-8.19, x1=4.485, nx=110, n=(9, 5, 14)):
    X = xs(x0 + off, 3.0, nx * 2 // 3) + [3.0 + (x1 - off * 1.2 - 3.0) * math.sin(math.pi / 2 * k / (nx // 3)) for k in range(1, nx // 3 + 1)]; o = Obj(name); R = [ring(x, off, n, striped) for x in X]; tubeloft(o, [r[0] for r in R], R[0][1]); return o.build(auto=50)
# the engines' deck over the cabin: its own loft, blue on top round the mast
CW = [(2.45, .30, 2.14, 2.20, 2.2), (2.1, .60, 2.12, 2.36, 2.4), (1.5, .80, 2.10, 2.60, 2.6), (.9, .90, 2.10, 2.84, 2.7), (.3, .95, 2.10, 2.99, 2.7), (-.5, .97, 2.10, 3.02, 2.8), (-1.3, .96, 2.10, 2.95, 2.8), (-2.2, .90, 2.10, 2.82, 2.7), (-2.9, .74, 2.12, 2.70, 2.6), (-3.5, .50, 2.14, 2.60, 2.4), (-4.2, .26, 2.18, 2.51, 2.2), (-4.8, .10, 2.24, 2.44, 2.1)][::-1]
def cowl(x, t, off=0.0): hw, z0, z1, e = (lerp(CW, x, k) for k in (1, 2, 3, 4)); c, s = math.cos(t), math.sin(t); return (x, (hw - off) * math.copysign(abs(c) ** (2 / e), c), z0 + (z1 - off - z0) * abs(s) ** (2 / e))
def cowling():
    o = Obj('cowl'); T = [math.pi * k / 40 for k in range(41)]; X = xs(-4.78, 2.44, 74)
    # the blue saddle over the top has its own rows, so that its edge is a clean line
    def row(x): w = math.radians(max(1.0, 40 * max(0, 1 - ((x + .4) / 2.35) ** 2) ** .5)); a, b = math.pi / 2 - w, math.pi / 2 + w; return [a * k / 14 for k in range(14)] + [a + (b - a) * k / 12 for k in range(12)] + [b + (math.pi - b) * k / 14 for k in range(15)]
    for x0, x1 in zip(X, X[1:]):
        a, b = row(x0), row(x1); full = abs((x0 + x1) / 2 + .4) < 2.33
        for k in range(40): o.add([cowl(x0, a[k]), cowl(x0, a[k + 1]), cowl(x1, b[k + 1]), cowl(x1, b[k])], [(0, 1, 2, 3)], 'blue' if 14 <= k < 26 and full else 'white')
    return o.build(auto=55)
# ------------------------------------------------------------------ windows: outlines in the side's plane, cut through both sides; the windscreen from ahead
def rr(cx, cz, w, h, r, lean=0.0, n=6):
    p = []
    for qx, qz, a0 in ((1, 1, 0), (-1, 1, 90), (-1, -1, 180), (1, -1, 270)):
        for k in range(n + 1): a = math.radians(a0 + 90 * k / n); x = qx * (w / 2 - r) + r * math.cos(a); z = qz * (h / 2 - r) + r * math.sin(a); p.append((cx + x - lean * z, cz + z))
    return p
def poly(p, r=.07, n=5):
    """a polygon with its corners rounded"""
    out = []; m = len(p)
    for i in range(m):
        a, b, c = Vector(p[i - 1]), Vector(p[i]), Vector(p[(i + 1) % m]); u, w = (a - b), (c - b); q = min(r, u.length * .45, w.length * .45); s, e = b + u.normalized() * q, b + w.normalized() * q
        for k in range(n + 1): t = k / n; out.append(tuple((1 - t) ** 2 * s + 2 * t * (1 - t) * b + t * t * e))
    return out
SIDE = {'door1': poly([(2.00, 1.20), (1.99, 2.00), (2.24, 2.00), (2.55, 1.66), (2.56, 1.20)], .10), 'w1': rr(1.62, 1.60, .42, .74, .13), 'w2': rr(.72, 1.60, .62, .76, .15), 'w3': rr(-.04, 1.60, .62, .76, .15), 'baggage': None}
SCREEN = [poly([(.035, 1.43), (.035, 2.10), (.70, 2.06), (.93, 1.70), (.92, 1.40)], .06), poly([(.42, .66), (.40, .94), (.78, 1.02), (.92, .90), (.92, .66)], .10)]      # the windscreen's halves; the chin windows
ROOFW = rr(1.98, .55, .42, .50, .10)
def prism(name, pts, axis, a, b):
    o = Obj(name); n = len(pts); P = (lambda p, t: (p[0], t, p[1])) if axis == 'y' else (lambda p, t: (t, p[0], p[1])) if axis == 'x' else (lambda p, t: (p[0], p[1], t))
    o.add([P(p, a) for p in pts] + [P(p, b) for p in pts], [tuple(range(n)), tuple(range(n, 2 * n))[::-1]] + [(k, n + k, n + (k + 1) % n, (k + 1) % n) for k in range(n)], 'line'); return o.build(auto=30)
def cutters():
    c = []
    for n, p in SIDE.items():
        if p: c += [prism(f'{n}l', p, 'y', .5, 1.6), prism(f'{n}r', p, 'y', -.5, -1.6)]
    for i, p in enumerate(SCREEN):
        for s in (1, -1): c.append(prism(f's{i}{s}', [(y * s, z) for y, z in p], 'x', 2.28 if i == 0 else 2.95, 5.2))
    for s in (1, -1): c.append(prism(f'r{s}', [(x, y * s) for x, y in ROOFW], 'z', 1.95, 2.6))
    return c
def boolean(o, q, op):
    m = o.modifiers.new('b', 'BOOLEAN'); m.operation = op; m.solver = 'EXACT'; m.object = q; bpy.context.view_layer.objects.active = o; bpy.ops.object.modifier_apply(modifier='b')
def join(objs, name):
    bpy.ops.object.select_all(action='DESELECT')
    for o in objs: o.select_set(True)
    bpy.context.view_layer.objects.active = objs[0]; bpy.ops.object.join(); o = objs[0]; o.name = name; return o
def copy(o, name): c = o.copy(); c.data = o.data.copy(); c.name = name; S.collection.objects.link(c); return c
def skin():
    outer = solid('hull', 0); inner = solid('in', .045, False, -3.2, 4.2, 70, (7, 3, 10)); pane_in = solid('pin', .022, False, -3.4, 4.4, 80, (9, 5, 14)); C = cutters()
    glass = []
    for k, c in enumerate(C):
        g = copy(outer, f'g{k}'); g.data.materials.clear(); g.data.materials.append(MATS['glass'])
        for p in g.data.polygons: p.material_index = 0
        boolean(g, c, 'INTERSECT'); boolean(g, pane_in, 'DIFFERENCE'); glass.append(g)
    boolean(outer, inner, 'DIFFERENCE')
    for c in C: boolean(outer, c, 'DIFFERENCE')
    for o in C + [inner, pane_in]: bpy.data.objects.remove(o)
    g = join(glass, 'glass'); g.data.set_sharp_from_angle(angle=math.radians(50)); outer.data.set_sharp_from_angle(angle=math.radians(38)); return outer, g
# ------------------------------------------------------------------ what is bolted on
def on(x, z, s=1, out=.0): return Vector((x, s * (yat(x, z) + out), z))
def seam(o, pts, s, r=.0045, m='line'): tube(o, [on(x, z, s, .0005) for x, z in pts], r, m, 5, True)
def fine(p, step=.06):
    out = []
    for a, b in zip(p, p[1:] + p[:1]): n = max(1, int((Vector(b) - Vector(a)).length / step)); out += [tuple(Vector(a).lerp(Vector(b), k / n)) for k in range(n)]
    return out
def fittings():
    o = Obj('fittings')
    for s in (1, -1):
        seam(o, fine(poly([(1.90, .60), (1.88, 2.09), (2.30, 2.09), (2.68, 1.70), (2.70, .60)], .12)), s); seam(o, fine(rr(.36, 1.32, 1.72, 1.56, .14)), s); seam(o, fine(rr(-1.9, 1.62, .80, .62, .06)), s)      # the crew's door, the sliding door, the hold's
        for n, p in SIDE.items():
            if p: tube(o, [on(x, z, s, .003) for x, z in fine(p, .05)], .011, 'rubber', 6, True)
        tube(o, [on(x, 2.04, s, .012) for x in xs(-1.40, -.56, 12)], .014, 'gun', 8); tube(o, [on(x, .70, s, .010) for x in xs(-1.40, -.56, 12)], .011, 'gun', 8)        # the sliding door's rails
        for x, z in ((2.02, 1.02), (1.12, 1.10), (-1.62, 1.62)): p = on(x, z, s, .012); rbox(o, p, (.15, .020, .034), 'gun', .008)
        for x in (1.95, 2.55): p = on(x, .60, s, .02); tube(o, [p + Vector((0, 0, .0)), p + Vector((0, s * .05, -.12)), p + Vector((.22, s * .05, -.12)), p + Vector((.22, 0, 0))], .011, 'gun', 8)     # steps
        # the sponson with its wheel: a flattened pod with a rounded nose, the leg out of its tail
        rows = []
        for k in range(23):
            t = k / 22; x = -.30 - 1.75 * t; f = math.sin(math.pi * min(1, t * 2.4) / 2) ** .6 * (1 if t < .75 else 1 - ((t - .75) / .25) ** 2 * .75); yi, yo = s * .96, s * (1.10 + .56 * f); h = .15 * f + .015; zc = .60 + .03 * t
            rows.append([(x, yi, zc + h * .9), (x, yi + (yo - yi) * .6, zc + h), (x, yi + (yo - yi) * .92, zc + h * .72), (x, yo, zc + h * .1), (x, yo - s * .02, zc - h * .45), (x, yi + (yo - yi) * .72, zc - h), (x, yi, zc - h * 1.05)])
        for i in range(22):
            for k in range(6): q = [rows[i][k], rows[i][k + 1], rows[i + 1][k + 1], rows[i + 1][k]]; o.add(q if s > 0 else q[::-1], [(0, 1, 2, 3)], 'white')
        for r in (rows[0], rows[-1]): o.add(r, [tuple(range(7))], 'white')
        tube(o, [(-1.30, s * 1.40, .60), (-1.36, s * 1.44, .22)], .042, 'steel', 14); tube(o, [(-1.02, s * 1.40, .56), (-1.34, s * 1.44, .24)], .026, 'gun', 10); wheel(o, (-1.38, s * 1.52, .215), .215, .15)
        # exhausts, their scorched lips; the intakes' screens; a row of louvres
        p = Vector((-2.72, s * .60, 2.60)); d = Vector((-1, s * .42, .10)); lathe(o, [(-.35, .15), (.0, .175), (.26, .185), (.275, .178), (.265, .165), (-.05, .15), (-.10, 0)], 'hot', p, d, 30); lathe(o, [(.0, .164), (-.049, .149), (-.09, 0)], 'soot', p, d, 24)
        A = [.98, 1.08, 1.18, 1.28, 1.38, 1.47]; X = xs(.50, 1.22, 9)      # the intake, let into the cowling's shoulder
        for x0, x1 in zip(X, X[1:]):
            for a, b in zip(A, A[1:]): q = [cowl(x0, math.pi / 2 - s * a, -.006), cowl(x0, math.pi / 2 - s * b, -.006), cowl(x1, math.pi / 2 - s * b, -.006), cowl(x1, math.pi / 2 - s * a, -.006)]; o.add(q if s < 0 else q[::-1], [(0, 1, 2, 3)], 'soot')
        rim = [(x, A[0]) for x in X] + [(X[-1], a) for a in A[1:]] + [(x, A[-1]) for x in X[-2::-1]] + [(X[0], a) for a in A[-2:0:-1]]; tube(o, [cowl(x, math.pi / 2 - s * a, -.010) for x, a in rim], .014, 'pale', 6, True)
        for k in range(12): x = .545 + .057 * k; tube(o, [cowl(x, math.pi / 2 - s * a, -.012) for a in xs(.98, 1.47, 7)], .007, 'gun', 5)
        for k in range(6): x = -1.55 - .085 * k; tube(o, [cowl(x, math.pi / 2 - s * a, -.003) for a in (.95, 1.10, 1.25)], .010, 'line', 5)
        tube(o, [cowl(x, math.pi / 2 - s * 1.30, -.003) for x in xs(-2.4, 1.9, 30)], .005, 'line', 5)
        for x0 in (-1.15, .25): tube(o, [cowl(x0, math.pi / 2 - s * a, -.002) for a in xs(.05, 1.42, 16)], .005, 'line', 5)
        # pitot on the nose, wiper, stabiliser with its upturned tip and its lamp, ventral strake, boarding light
        a = on(3.55, .98, s, 0); tube(o, [a, a + Vector((.02, s * .11, -.02)), a + Vector((.26, s * .13, -.02))], .012, 'steel', 8)
        tube(o, [(3.36, s * .18, 1.48), (2.98, s * .30, 1.80), (2.72, s * .34, 1.99)], .009, 'black', 7); tube(o, [(3.18, s * .20, 1.655), (2.62, s * .42, 2.075)], .008, 'black', 6)
        P = []
        for u in xs(0, 1, 13): y = .12 + 1.99 * u; z = 1.93 + .012 * u + (.17 * ((u - .86) / .14) ** 1.4 if u > .86 else 0); c = .74 - .20 * u; xl = -7.05 - .20 * u; P.append([(xl - c * t, s * y, z + w * c * .055 * (2.6 * math.sqrt(max(0, t)) * (1 - t) + .06 * (1 - t))) for t, w in ((1, 0), (.75, 1), (.5, 1), (.28, 1), (.10, 1), (.02, 1), (0, 0), (.02, -1), (.10, -1), (.28, -1), (.5, -1), (.75, -1))])
        for i in range(12):
            for k in range(12): q = [P[i][k], P[i][(k + 1) % 12], P[i + 1][(k + 1) % 12], P[i + 1][k]]; o.add(q if s < 0 else q[::-1], [(0, 1, 2, 3)], 'white' if i < 10 else 'blue')
        o.add(P[-1], [tuple(range(12))], 'blue'); lathe(o, [(-.05, 0), (-.04, .020), (.0, .026), (.035, .018), (.045, 0)], 'navr' if s > 0 else 'navg', (-7.20, s * 2.13, 2.12), (1, 0, 0), 12)
    # the nose wheels on their leg, the doors of their well
    tube(o, [(3.04, 0, .50), (3.02, 0, .19)], .040, 'steel', 14); tube(o, [(2.72, 0, .46), (3.00, 0, .24)], .022, 'gun', 10); tube(o, [(3.02, -.13, .18), (3.02, .13, .18)], .026, 'steel', 10)
    for s in (1, -1): wheel(o, (3.02, s * .155, .18), .18, .095); rbox(o, (3.10, s * .20, .37), (.62, .014, .16), 'white', .02)
    # the fin: a swept blade standing on the boom's end, its bullet at the top for the tail rotor's gearbox
    F = []
    for u in xs(0, 1, 15): z = 2.05 + 1.50 * u; xl = -6.62 - 1.52 * u ** 1.05; c = 1.42 - .74 * u ** .8; th = .105 - .030 * u; F.append([(xl - c * t, w * th * (2.4 * math.sqrt(max(0, t)) * (1 - t) + .10 * (1 - t)), z) for t, w in ((1, 0), (.8, 1), (.55, 1), (.32, 1), (.14, 1), (.04, 1), (0, 0), (.04, -1), (.14, -1), (.32, -1), (.55, -1), (.8, -1))])
    for i in range(14):
        for k in range(12): o.add([F[i][k], F[i][(k + 1) % 12], F[i + 1][(k + 1) % 12], F[i + 1][k]], [(0, 1, 2, 3)], 'white' if i < 6 else 'blue')
    lathe(o, [(-.62, 0), (-.60, .06), (-.42, .14), (-.10, .185), (.20, .17), (.42, .10), (.50, 0)], 'blue', (-8.42, 0, 3.52), (1, 0, 0), 26); tube(o, [(-8.43, -.10, 3.50), (-8.43, -.40, 3.52)], .075, 'gun', 16)
    lathe(o, [(0, .05), (.03, .052), (.09, .040), (.12, 0)], 'navr', (-8.35, 0, 3.69), (0, 0, 1), 16); lathe(o, [(0, .05), (.03, .052), (.09, .040), (.12, 0)], 'navr', (-.4, 0, .43), (0, 0, -1), 16); lathe(o, [(0, .03), (.05, .024), (.06, 0)], 'lens', (-9.03, 0, 3.52), (-1, 0, 0), 12)
    # the drive shaft's cover along the boom, tail skid, aerials, a dome for the satellites, the hoist over the right door
    tube(o, [(x, 0, lerp(ST, x, 3) + .02) for x in xs(-7.0, -3.9, 20)], .085, 'white', 12); tube(o, [(-7.2, 0, 1.64), (-7.75, 0, 1.36), (-7.95, 0, 1.36)], .024, 'gun', 10)
    for x, z, h, r in ((-4.9, 2.52, .30, .010), (-5.9, 2.48, .24, .009)): o.add([(x + .10, -.008, z), (x - .10, -.008, z), (x - .16, -.004, z + h), (x - .06, -.004, z + h), (x + .10, .008, z), (x - .10, .008, z), (x - .16, .004, z + h), (x - .06, .004, z + h)], [(0, 1, 2, 3), (7, 6, 5, 4), (0, 3, 7, 4), (1, 5, 6, 2), (3, 2, 6, 7)], 'white')
    for x in (1.0, -.8, -2.2): z = lerp(ST, x, 2); o.add([(x + .07, -.008, z + .02), (x - .09, -.008, z + .02), (x - .13, -.004, z - .20), (x - .05, -.004, z - .20), (x + .07, .008, z + .02), (x - .09, .008, z + .02), (x - .13, .004, z - .20), (x - .05, .004, z - .20)], [(3, 2, 1, 0), (4, 5, 6, 7), (4, 7, 3, 0), (2, 6, 5, 1), (7, 6, 2, 3)], 'pale')
    lathe(o, [(0, .17), (.03, .175), (.09, .15), (.13, .08), (.14, 0)], 'white', (-3.55, 0, 2.58), (0, 0, 1), 26)
    lathe(o, [(-.34, 0), (-.33, .07), (-.27, .125), (.20, .135), (.30, .09), (.33, 0)], 'white', (1.05, -1.02, 2.66), (1, 0, 0), 24); tube(o, [(1.0, -.75, 2.62), (1.0, -1.0, 2.66)], .05, 'white', 12); tube(o, [(.80, -.72, 2.50), (.80, -1.0, 2.62)], .03, 'gun', 10); tube(o, [(.78, -1.06, 2.54), (.78, -1.06, 2.30)], .008, 'steel', 6); lathe(o, [(0, .0), (.01, .03), (.06, .035), (.09, .01)], 'orange', (.78, -1.06, 2.22), (0, 0, 1), 12)
    # wire cutters over and under the nose, landing lamps under it, the camera's ball on its other side
    for z0, z1, x0, x1 in ((2.18, 2.44, 2.36, 2.30),): o.add([(x0 + .22, -.01, z0), (x0 - .10, -.01, z0 + .02), (x1 - .06, -.01, z1), (x1 + .02, -.01, z1), (x0 + .22, .01, z0), (x0 - .10, .01, z0 + .02), (x1 - .06, .01, z1), (x1 + .02, .01, z1)], [(0, 1, 2, 3), (7, 6, 5, 4), (0, 3, 7, 4), (3, 2, 6, 7), (1, 5, 6, 2)], 'gun')
    for s in (1, -1): lathe(o, [(0, .085), (.03, .088), (.034, .078)], 'gun', (3.62, s * .34, .50), (.55, 0, -.83), 22); lathe(o, [(.030, .078), (.045, .05), (.050, 0)], 'lens', (3.62, s * .34, .50), (.55, 0, -.83), 22)
    q = Vector((3.98, .30, .40)); lathe(o, [(0, .07), (.10, .07)], 'gun', q, (0, 0, 1), 16); lathe(o, [(math.sin(math.radians(a)) * .165, math.cos(math.radians(a)) * .165) for a in range(-90, 91, 12)], 'black', q + Vector((0, 0, -.10)), (0, 0, 1), 26)
    for dy, r in ((-.05, .055), (.07, .035)): c = q + Vector((.0, dy, -.11)); lathe(o, [(.13, r), (.170, r), (.172, r * .8)], 'gun', c, (1, 0, 0), 18); lathe(o, [(.160, r * .85), (.163, 0)], 'visor', c, (1, 0, 0), 18)
    lathe(o, [(0, .16), (.10, .16), (.12, .12)], 'gun', SPOT + Vector((0, 0, .15)), (0, 0, 1), 22); return o.build()
def wheel(o, c, r, w):
    lathe(o, [(-w / 2, r * .55), (-w / 2, r * .86), (-w * .36, r * .97), (-w * .12, r), (w * .12, r), (w * .36, r * .97), (w / 2, r * .86), (w / 2, r * .55)], 'rubber', c, (0, 1, 0), 30)
    for s in (1, -1): lathe(o, [(s * w * .42, r * .56), (s * w * .34, r * .5), (s * w * .30, r * .2), (s * w * .44, r * .17), (s * w * .44, 0)], 'steel', c, (0, 1, 0), 24)
def words():
    o = []
    for s in (1, -1):
        for body, x, z, size, sh in (('POLIZIA', -3.02, 1.31, .46, .18), ('PS·112', -5.25, 1.62, .24, .18)):
            c = bpy.data.curves.new('t', 'FONT'); c.body = body; c.size = size; c.align_x = 'CENTER'; c.align_y = 'CENTER'; c.shear = sh; c.space_character = 1.06; c.offset = size * .018; c.resolution_u = 4; t = bpy.data.objects.new('t', c); S.collection.objects.link(t); bpy.context.view_layer.update(); me = bpy.data.meshes.new_from_object(t.evaluated_get(bpy.context.evaluated_depsgraph_get())); bpy.data.objects.remove(t)
            bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.subdivide_edges(bm, edges=[e for e in bm.edges if e.calc_length() > .07], cuts=3); tilt = math.atan2((bands(x + .5)[0] + bands(x + .5)[1]) / 2 - (bands(x - .5)[0] + bands(x - .5)[1]) / 2, 1.0); zc = sum(bands(x)) / 2
            for v in bm.verts:
                a, b = v.co.x, v.co.y; a *= -s; X = x + a * math.cos(tilt) - b * math.sin(tilt) * 1; Z = zc + a * math.sin(tilt) + b * math.cos(tilt); v.co = on(X, Z, s, .004)
            bm.to_mesh(me); bm.free(); me.materials.clear(); me.materials.append(MATS['word']); q = bpy.data.objects.new('w', me); S.collection.objects.link(q)
            for p in me.polygons: p.material_index = 0
            me.update(); flip = sum((p.normal.y * s) * p.area for p in me.polygons) < 0
            if flip: me.flip_normals()
            o.append(q)
    return join(o, 'words')
# ------------------------------------------------------------------ the cabin and its crew
def interior():
    o = Obj('interior'); rbox(o, (.6, 0, .68), (4.6, 1.72, .04), 'dark', .1); rbox(o, (-1.80, 0, 1.40), (.05, 1.98, 1.6), 'dark', .1)
    # the panel with its four screens, the glareshield, the console between the seats, sticks
    rbox(o, (2.92, 0, 1.20), (.20, 1.58, .46), 'dark', .05); rbox(o, (2.98, 0, 1.45), (.46, 1.70, .05), 'dark', .08); rbox(o, (2.35, 0, .82), (.98, .40, .42), 'dark', .04)
    for y, m in ((-.58, 'screen'), (-.33, 'screeng'), (0, 'screen'), (.33, 'screeng'), (.58, 'screen')): rbox(o, (2.813, y, 1.23), (.012, .21, .27), m, .01)
    for y in (-.12, 0, .12): rbox(o, (2.40, y, 1.035), (.50, .09, .012), 'gun', .01)
    for s in (1, -1):
        seat(o, 1.98, s * .50); pilot(o, 1.98, s * .50, s); tube(o, [(2.42, s * .50, .62), (2.40, s * .50, .86), (2.34, s * .50, .98)], .018, 'black', 8); tube(o, [(2.02, s * .50 + .27, .80), (2.28, s * .50 + .27, .92)], .018, 'black', 8)
        seat(o, -1.35, s * .42)
    seat(o, .35, .55, True); man(o, .35, .55)
    return o.build()
def seat(o, x, y, back=False):
    d = -1 if back else 1; rbox(o, (x, y, .92), (.46, .46, .12), 'cloth', .06); rbox(o, (x - d * .24, y, 1.28), (.11, .46, .74), 'cloth', .05); rbox(o, (x - d * .26, y, 1.72), (.09, .26, .18), 'cloth', .04); rbox(o, (x, y, .74), (.36, .34, .26), 'gun', .03)
def limb(o, a, b, r0, r1, m): tube(o, [Vector(a).lerp(Vector(b), k / 5) for k in range(6)], lambda t: r0 + (r1 - r0) * t, m, 10)
def torso(o, x, y, d, m='suit'):
    rows = []
    for z, w, h in ((.98, .17, .12), (1.10, .175, .12), (1.24, .19, .125), (1.38, .205, .125), (1.48, .19, .11), (1.55, .10, .08), (1.60, .062, .062)): rows.append([(x - d * (.10 - .0 * z) + h * math.cos(a), y + w * math.sin(a), z) for a in [tau * k / 16 for k in range(16)]])
    tubeloft(o, rows, [m] * 16)
def pilot(o, x, y, s):
    torso(o, x, y, 1); rbox(o, (x - .02, y, 1.27), (.27, .33, .30), 'vest', .08)
    c = Vector((x - .07, y, 1.745)); lathe(o, [(-.145, .055), (-.12, .095), (-.06, .130), (.0, .142), (.07, .128), (.115, .085), (.137, 0)], 'helmet', c, (0, 0, 1), 24); lathe(o, [(math.sin(math.radians(a)) * .149, math.cos(math.radians(a)) * .149) for a in range(-28, 24, 10)], 'helmet', c, (0, 0, 1), 24)
    o.add([c + Vector((math.cos(a) * r, math.sin(a) * r, z)) for z, r in ((-.055, .148), (.0, .156), (.055, .146)) for a in xs(-1.15, 1.15, 12)], [(k + 12 * j, k + 1 + 12 * j, k + 13 + 12 * j, k + 12 + 12 * j) for j in range(2) for k in range(11)], 'visor'); lathe(o, [(-.02, .06), (.03, .055), (.05, 0)], 'skin', c + Vector((.10, 0, -.105)), (1, 0, 0), 12)
    tube(o, [c + Vector((.02, s * .14, -.06)), c + Vector((.14, s * .10, -.12)), c + Vector((.165, .02 * s, -.115))], .008, 'black', 6)
    for q in (1, -1):
        sh = (x - .09, y + q * .21, 1.46); el = (x + .10, y + q * .27, 1.18); ha = (2.34, y, 1.0) if q == -1 else (2.26, y + .27, .94); limb(o, sh, el, .058, .046, 'suit'); limb(o, el, ha, .046, .032, 'suit'); lathe(o, [(-.04, 0), (-.03, .035), (.02, .038), (.045, 0)], 'black', ha, (1, 0, 0), 10)
        limb(o, (x + .02, y + q * .10, 1.02), (x + .47, y + q * .13, 1.05), .082, .062, 'suit'); limb(o, (x + .47, y + q * .13, 1.05), (x + .66, y + q * .13, .68), .058, .046, 'suit'); rbox(o, (x + .72, y + q * .13, .655), (.27, .10, .09), 'black', .03)
def man(o, x, y):
    torso(o, x, y, -1); c = Vector((x + .07, y, 1.745)); lathe(o, [(-.145, .055), (-.12, .095), (-.06, .130), (.0, .142), (.07, .128), (.115, .085), (.137, 0)], 'helmet', c, (0, 0, 1), 20)
    for q in (1, -1): limb(o, (x + .09, y + q * .21, 1.46), (x - .06, y + q * .25, 1.18), .058, .046, 'suit'); limb(o, (x - .06, y + q * .25, 1.18), (x - .28, y + q * .10, 1.08), .046, .034, 'suit'); limb(o, (x, y + q * .10, 1.02), (x - .45, y + q * .12, 1.05), .082, .06, 'suit'); limb(o, (x - .45, y + q * .12, 1.05), (x - .55, y + q * .12, .66), .058, .046, 'suit')
# ------------------------------------------------------------------ what turns
HEAD = Vector((0, 0, 3.50)); HINGE = .42; TAIL = Vector((-8.43, -.42, 3.52)); SPOT = Vector((3.72, -.26, .30))
def mast(): o = Obj('mast'); lathe(o, [(-.62, .33), (-.55, .33), (-.42, .20), (-.30, .16), (-.02, .13)], 'gun', HEAD, (0, 0, 1), 26); lathe(o, [(-.36, .30), (-.33, .33), (-.30, .33), (-.27, .29)], 'steel', HEAD, (0, 0, 1), 30); return o.build()
def head():
    """turns with the blades; origin on the mast"""
    o = Obj('head'); lathe(o, [(-.13, .15), (-.10, .26), (.0, .28), (.05, .27), (.10, .20)], 'gun', (0, 0, 0), (0, 0, 1), 30); lathe(o, [(.09, .34), (.105, .355), (.14, .34), (.19, .24), (.215, .10), (.22, 0)], 'white', (0, 0, 0), (0, 0, 1), 34); lathe(o, [(.088, 0), (.090, .34)], 'pale', (0, 0, 0), (0, 0, 1), 34)
    for k in range(5):
        a = tau * k / 5; u = Vector((math.cos(a), math.sin(a), 0)); w = Vector((-u.y, u.x, 0)); z = Vector((0, 0, 1))
        for q in (.075, -.075): tube(o, [u * .20 + z * q, u * .46 + z * q * .8], .030, 'steel', 8)
        tube(o, [u * .30 + w * .16 - z * .03, u * .74 + w * .19 - z * .02], .034, 'gun', 12); tube(o, [u * .52 + w * .175 - z * .025, u * .74 + w * .19 - z * .02], .020, 'steel', 10)        # the lag damper
        b = tau * (k + .32) / 5; v = Vector((math.cos(b), math.sin(b), 0)); tube(o, [v * .30 - z * .31, u * .50 + w * .17 - z * .06], .014, 'steel', 8); lathe(o, [(-.02, 0), (-.02, .026), (.02, .026), (.02, 0)], 'gun', v * .30 - z * .31, (0, 0, 1), 10)      # the pitch link
    return o.build(.004)
def foil(c, th=.115, n=9):
    P = []
    for i in range(n): t = 1 - math.cos(math.pi / 2 * i / (n - 1)); P.append((t, th * 5 * (.2969 * math.sqrt(t) - .1260 * t - .3516 * t * t + .2843 * t ** 3 - .1036 * t ** 4)))
    up = [((.25 - t) * c, y * c + .015 * c * math.sin(math.pi * t)) for t, y in P[::-1]]; lo = [((.25 - t) * c, -y * c * .75 + .010 * c * math.sin(math.pi * t)) for t, y in P[1:-1]]; return up + lo
def blade():
    """origin on its hinge, lying along +x, the leading edge to +y (it turns anticlockwise seen from above)"""
    o = Obj('blade'); L = 6.90 - HINGE; rows = []; col = []
    X = [0, .10, .30, .45, .62, .85] + xs(1.2, L * .90, 16) + [L * (.92 + .08 * math.sin(math.pi / 2 * k / 7)) for k in range(8)]
    for x in X:
        k = min(1, max(0, (x - .30) / .55)); c = .20 + (.53 - .20) * k * k * (3 - 2 * k); f = max(0, (x / L - .92) / .08); sweep = -.30 * f ** 1.8; c *= 1 - .52 * f ** 2.2; tw = math.radians(8 - 13 * x / L); th = .30 - .19 * k if k < 1 else .11 - .03 * f; rows.append([(x, y * math.cos(tw) - z * math.sin(tw) + sweep, y * math.sin(tw) + z * math.cos(tw)) for y, z in foil(c, th)])
    n = len(rows[0])
    for i in range(len(rows) - 1):
        for k in range(n):
            xm = X[i] / L; m = 'gun' if X[i] < .45 else 'orange' if xm > .905 else 'steel' if 5 < k < 11 and False else 'blade'; o.add([rows[i][k], rows[i][(k + 1) % n], rows[i + 1][(k + 1) % n], rows[i + 1][k]], [(3, 2, 1, 0)], m)
    o.add(rows[0], [tuple(range(n))], 'gun'); o.add(rows[-1], [tuple(range(n))[::-1]], 'orange'); rbox(o, (.20, 0, 0), (.36, .19, .13), 'gun', .03); 
    for q in (-.06, .06): lathe(o, [(-.085, 0), (-.085, .022), (.085, .022), (.085, 0)], 'steel', (.32, q, 0), (0, 0, 1), 10)
    return o.build(auto=35)
def tailhead(): o = Obj('tailhead'); lathe(o, [(-.10, .09), (.0, .11), (.05, .10), (.09, .05), (.10, 0)], 'gun', (0, 0, 0), (0, -1, 0), 20); return o.build(.004)
def tailblade():
    """origin on the tail rotor's axle, along +x"""
    o = Obj('tailblade'); rows = []; X = [.10, .20, .30, .42] + xs(.55, 1.30, 7) + [1.34, 1.35]
    for x in X: k = min(1, max(0, (x - .15) / .27)); c = .10 + .13 * k; c *= .55 if x > 1.345 else 1; tw = math.radians(12 - 9 * x); rows.append([(x, z * math.cos(tw) - y * math.sin(tw), y * math.cos(tw) + z * math.sin(tw)) for y, z in foil(c, .13, 6)])
    n = len(rows[0])
    for i in range(len(rows) - 1):
        for k in range(n): o.add([rows[i][k], rows[i][(k + 1) % n], rows[i + 1][(k + 1) % n], rows[i + 1][k]], [(0, 1, 2, 3)], 'gun' if X[i] < .3 else 'orange' if X[i] > 1.14 else 'white' if X[i] > .92 else 'blade')
    o.add(rows[-1], [tuple(range(n))], 'orange'); o.add(rows[0], [tuple(range(n))[::-1]], 'gun'); return o.build(auto=35)
def yoke():
    """the searchlight's fork: turns round z; origin where both of its axes cross"""
    o = Obj('yoke'); lathe(o, [(.15, .11), (.19, .13), (.23, .13)], 'gun', (0, 0, 0), (0, 0, 1), 22); tube(o, [(0, -.225, -.02), (0, -.232, .10), (0, -.19, .17), (0, 0, .175), (0, .19, .17), (0, .232, .10), (0, .225, -.02)], .026, 'gun', 10)
    for s in (1, -1): lathe(o, [(-.02, 0), (-.02, .045), (.03, .045), (.03, 0)], 'steel', (0, s * .222, 0), (0, 1, 0), 16)
    return o.build(.002)
def spot():
    """the lamp: a drum with fins and a deep mirror, looking along +x"""
    o = Obj('spot'); lathe(o, [(-.27, 0), (-.265, .09), (-.24, .13), (-.10, .165), (.15, .185), (.20, .195), (.215, .195), (.215, .178), (.19, .175)], 'black', (0, 0, 0), (1, 0, 0), 34); lathe(o, [(.19, .175), (.10, .155), (.0, .115), (-.08, .05), (-.09, 0)], 'mirror', (0, 0, 0), (1, 0, 0), 30); lathe(o, [(-.09, .018), (.02, .018), (.03, 0)], 'lens', (0, 0, 0), (1, 0, 0), 12)
    for x in (-.20, -.165, -.13): lathe(o, [(x, .10), (x, .175), (x + .012, .175), (x + .012, .10)], 'gun', (0, 0, 0), (1, 0, 0), 26)
    for a in (0, 90): u = Vector((0, math.cos(math.radians(a)), math.sin(math.radians(a)))); tube(o, [Vector((.212, 0, 0)) + u * .18, Vector((.212, 0, 0)) - u * .18], .005, 'black', 5)
    return o.build(.001)
def spoton(): o = Obj('spoton'); lathe(o, [(.196, .172), (.200, 0)], 'glow', (0, 0, 0), (1, 0, 0), 30); return o.build()

hull, glass = skin(); ALL = [hull, cowling(), fittings(), words(), interior(), glass, mast(), head(), blade(), tailhead(), tailblade(), yoke(), spot(), spoton()]; D = {o.name: o for o in ALL}
for o in ALL: print(o.name, sum(len(p.vertices) - 2 for p in o.data.polygons), 'triangles', [round(v, 2) for v in o.dimensions])
BODY = ['hull', 'cowl', 'fittings', 'words', 'mast']
if 'render' in sys.argv:
    names = [a for a in sys.argv[2:] if a not in ('render', 'export')]
    w = bpy.data.worlds.new('w'); S.world = w; w.use_nodes = True; bg = w.node_tree.nodes['Background']; bg.inputs[0].default_value = (.60, .72, .90, 1); bg.inputs[1].default_value = .8
    for rot, e, c, an in (((.75, .15, .6), 3.6, (1, .94, .85), .03), ((1.1, 0, -2.2), .9, (.8, .9, 1), .4)): l = bpy.data.lights.new('s', 'SUN'); l.energy = e; l.color = c; l.angle = an; q = bpy.data.objects.new('s', l); q.rotation_euler = rot; S.collection.objects.link(q)
    MATS['glass'].node_tree.nodes['Principled BSDF'].inputs['Alpha'].default_value = .42
    def inst(n, m): q = bpy.data.objects.new(n + '_i', D[n].data); q.matrix_world = m; S.collection.objects.link(q)
    TILT = Matrix.Rotation(math.radians(5), 4, 'Y'); H = Matrix.Translation(HEAD) @ TILT; D['head'].matrix_world = H
    for k in range(5): inst('blade', H @ Matrix.Rotation(tau * k / 5, 4, 'Z') @ Matrix.Translation((HINGE, 0, 0)) @ Matrix.Rotation(math.radians(-3), 4, 'Y'))
    D['tailhead'].location = TAIL
    for k in range(4): inst('tailblade', Matrix.Translation(TAIL) @ Matrix.Rotation(tau * k / 4 + .3, 4, 'Y'))
    for n in ('blade', 'tailblade'): D[n].hide_render = True
    D['yoke'].location = SPOT; D['yoke'].rotation_euler = (0, 0, -.25)
    for n in ('spot', 'spoton'): D[n].matrix_world = Matrix.Translation(SPOT) @ Matrix.Rotation(-.25, 4, 'Z') @ Matrix.Rotation(.35, 4, 'Y')
    cam = bpy.data.cameras.new('c'); cam.clip_start = .02; co = bpy.data.objects.new('c', cam); S.collection.objects.link(co); S.camera = co
    S.render.engine = 'CYCLES'; S.cycles.samples = int(os.environ.get('SPP', 24)); S.cycles.use_denoising = True; S.view_settings.view_transform = 'AgX'; S.view_settings.look = 'AgX - Medium High Contrast'; S.render.resolution_x = 1100; S.render.resolution_y = 620
    def shot(name, loc, at, lens=50):
        if names and name not in names: return
        co.location = loc; co.rotation_euler = (Vector(loc) - Vector(at)).to_track_quat('Z', 'Y').to_euler(); cam.lens = lens; S.render.filepath = f'{OUT}/{name}.png'; bpy.ops.render.render(write_still=True)
    shot('side', (-2.1, 40, 2.2), (-2.1, 0, 2.2), 82); shot('front34', (13, 9, 4.2), (-.8, 0, 1.9), 52); shot('below', (11, -8, -3.5), (.5, 0, 1.8), 50); shot('rear34', (-17, -8, 5), (-3, 0, 2.2), 55); shot('nose', (7.4, -2.6, 1.3), (3.0, -.1, 1.1), 48); shot('headclose', (3.2, 3.4, 5.0), (0, 0, 3.4), 60); shot('cockpit', (4.9, 1.9, 2.5), (2.1, .1, 1.5), 45); shot('top', (-2, .01, 34), (-2, 0, 0), 72)

if 'export' in sys.argv:
    for o in ALL: o.location = (0, 0, 0); o.rotation_euler = (0, 0, 0); o.matrix_world = Matrix.Identity(4)
    S.render.engine = 'CYCLES'; w = S.world or bpy.data.worlds.new('w'); S.world = w; w.light_settings.distance = .9; S.render.bake.target = 'VERTEX_COLORS'; S.cycles.samples = 24
    for o in ALL: a = o.data.color_attributes.new('ao', 'FLOAT_COLOR', 'CORNER'); o.data.color_attributes.active_color = a
    for o in ALL:
        for q in bpy.data.objects:
            if q.type == 'MESH': q.hide_render = not (q is o or o.name in BODY and q.name in BODY or o.name == 'interior' and q.name == 'hull')
        bpy.ops.object.select_all(action='DESELECT'); o.select_set(True); bpy.context.view_layer.objects.active = o; bpy.ops.object.bake(type='AO')
    def mesh(o, ratio):
        c = o.copy(); c.data = o.data.copy(); S.collection.objects.link(c)
        if ratio < 1: d = c.modifiers.new('d', 'DECIMATE'); d.ratio = ratio; d.use_collapse_triangulate = True; d.delimit = {'MATERIAL'}
        me = bpy.data.meshes.new_from_object(c.evaluated_get(bpy.context.evaluated_depsgraph_get())); me.calc_loop_triangles(); n = len(me.loop_triangles); out = np.zeros((n * 3, 12), 'f4')
        def get(coll, attr, k, t='f4'): a = np.zeros(len(coll) * k, t); coll.foreach_get(attr, a); return a.reshape(-1, k) if k > 1 else a
        li = get(me.loop_triangles, 'loops', 3, 'i4').ravel(); vi = get(me.loops, 'vertex_index', 1, 'i4'); co = get(me.vertices, 'co', 3); mi = get(me.loop_triangles, 'material_index', 1, 'i4'); a = get(me.color_attributes['ao'].data, 'color', 4)[:, 0]
        no = np.array([x.vector for x in me.corner_normals], 'f4'); out[:, :3] = co[vi[li]]; out[:, 3:6] = no[li]
        s = np.zeros(len(me.vertices)); w = np.zeros(len(me.vertices)); np.add.at(s, vi, a); np.add.at(w, vi, 1); sh = (s / np.maximum(w, 1))[vi[li]]
        for i, m in enumerate(me.materials):
            k = np.repeat(mi == i, 3); code, rgb = GLOSS[m.name]; out[k, 8] = code; g = .42 + .58 * np.clip(sh[k], 0, 1) ** .8 if code < -1 else np.ones(k.sum())
            x, z = out[k, 0], out[k, 2]; soot = np.clip((-2.6 - x) / 1.2, 0, 1) * np.clip((-5.6 - x) / -1.8, 0, 1) * np.clip((z - 2.1) / .5, 0, 1) * .16 if m.name == 'white' and o.name in ('hull', 'cowl') else 0      # what the exhausts leave on the boom
            for ch in range(3): out[k, 9 + ch] = rgb[ch] * g * (1 - soot * (1, 1.05, 1.15)[ch])
        bpy.data.objects.remove(c); return out
    def save(name, a): open(f'{OUT}/{name}.mesh', 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9)); print(name, len(a) // 3, 'triangles', os.path.getsize(f'{OUT}/{name}.mesh') // 1024, 'KB')
    tri = {o.name: sum(len(p.vertices) - 2 for p in o.data.polygons) for o in ALL}
    save('heli_0', np.concatenate([mesh(D[n], 1) for n in BODY])); save('heli_1', np.concatenate([mesh(D[n], .28 if n != 'words' else .8) for n in BODY] + [mesh(D['glass'], .25)])); save('heli_2', np.concatenate([mesh(D[n], .07) for n in BODY if n != 'words'] + [mesh(D['glass'], .06)]))
    save('heli_in', mesh(D['interior'], .8)); save('heli_glass', mesh(D['glass'], .8)); save('heli_head_0', mesh(D['head'], .8)); save('heli_head_1', mesh(D['head'], .1))
    save('heli_blade_0', mesh(D['blade'], 1)); save('heli_blade_1', mesh(D['blade'], .16)); save('heli_tail_0', mesh(D['tailblade'], 1)); save('heli_tail_1', mesh(D['tailblade'], .25)); save('heli_tailhead', mesh(D['tailhead'], .7)); save('heli_yoke', mesh(D['yoke'], .7)); save('heli_spot', mesh(D['spot'], .5)); save('heli_spoton', mesh(D['spoton'], 1))
    print('HEAD', tuple(HEAD), 'HINGE', HINGE, 'TAIL', tuple(TAIL), 'SPOT', tuple(SPOT))
