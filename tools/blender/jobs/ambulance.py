#!/usr/bin/env python3
"""The player's water ambulance, modelled from the proportions of the boats that run on the Venetian canals
(docs/jobs-sources.md): 9.8 m x 2.6 m deep-V hull, an open helm forward behind a raked windscreen under a white hood, the
sanitary cabin aft with half-frosted windows, stern doors, side gates in the bulwark and a platform to pass the stretcher.
The livery is its own: yellow, an orange band, a dark line, the word AMBULANZA; no body's insignia.
Metres, x to the bow, y to port, z up, 0 = waterline. The numbers in CAPS are core/AmbulanceScene.AmbBoat: keep them alike.
Out: amb_<part>_<lod>.mesh for the hull, the stern door leaves, the wheel, the stretcher, the lamps, the glass, the chair and
the parts each upgrade adds. Painted surfaces are glossy flat colours with the soft shadow in the vertex colours; the woven,
moulded and worn ones read one baked atlas (amb.png).
usage: python3 ambulance.py OUTDIR [render] [card] [export]      needs: pip install bpy numpy pillow"""
import bpy, bmesh, sys, math, random, struct, zlib, os
import numpy as np
from mathutils import Vector, Matrix
OUT = os.path.abspath(sys.argv[1]); os.makedirs(OUT, exist_ok=True)
bpy.ops.wm.read_factory_settings(use_empty=True)
S = bpy.context.scene; R = random.Random(11); tau = 2 * math.pi; rad = math.radians
SOLE = .36; AFT = -2.90; FWD = .10; HALF_CABIN = 1.08; DOOR = .56; RAIL_Y = .20; LOCK_X = -1.35; LOCK_Z = SOLE + .60
GATE_X = -4.25; GATE_HALF = .62; STEP_Y = 1.02; STEP_Z = .74; HB = 1.30; HL = 4.90
ROOF = 2.24                                       # the cabin's roof; its ceiling 5 cm lower

# ------------------------------------------------------------------ materials
MATS = {}; FLAT = {}          # FLAT: name -> (code, rgb) drawn as a flat colour; the others go into the atlas
def flat(name, rgb, code, metal=0.0, glow=0):
    m = bpy.data.materials.new(name); m.use_nodes = True; b = m.node_tree.nodes['Principled BSDF']; b.inputs['Base Color'].default_value = (*rgb, 1)
    b.inputs['Roughness'].default_value = min(.85, max(.08, .85 - .73 * (-code - 1))) if code <= -1 else .4; b.inputs['Metallic'].default_value = metal
    if code <= -1.6 and not metal: b.inputs['Coat Weight'].default_value = .5
    if glow: b.inputs['Emission Color'].default_value = (*rgb, 1); b.inputs['Emission Strength'].default_value = glow
    MATS[name] = m; FLAT[name] = (code, rgb); return m
def tex(name, rgb, rough, grain=.1, gscale=60, wear=None, spots=None, stretch=None, weave=0):
    """procedural colour for the atlas: tone, stains, bared edges, a woven pattern"""
    m = bpy.data.materials.new(name); m.use_nodes = True; nt = m.node_tree; b = nt.nodes['Principled BSDF']; N = nt.nodes.new; L = nt.links.new
    b.inputs['Roughness'].default_value = rough; tc = N('ShaderNodeTexCoord'); mp = N('ShaderNodeMapping'); L(tc.outputs['Object'], mp.inputs[0])
    if stretch: mp.inputs['Scale'].default_value = stretch
    n = N('ShaderNodeTexNoise'); n.inputs['Scale'].default_value = gscale; n.inputs['Detail'].default_value = 6; L(mp.outputs[0], n.inputs['Vector']); f = n.outputs['Fac']
    if weave:
        v = N('ShaderNodeTexVoronoi'); v.inputs['Scale'].default_value = weave; L(mp.outputs[0], v.inputs['Vector']); k = N('ShaderNodeMath'); k.operation = 'MULTIPLY'; L(f, k.inputs[0]); L(v.outputs['Distance'], k.inputs[1]); q = N('ShaderNodeMath'); q.operation = 'MULTIPLY'; L(k.outputs[0], q.inputs[0]); q.inputs[1].default_value = 2.6; f = q.outputs[0]
    c = N('ShaderNodeMix'); c.data_type = 'RGBA'; c.inputs[6].default_value = (*[max(0, x * (1 - grain)) for x in rgb], 1); c.inputs[7].default_value = (*[min(1, x * (1 + grain * .7)) for x in rgb], 1); L(f, c.inputs[0]); o = c.outputs[2]
    if spots:
        q = N('ShaderNodeTexNoise'); q.inputs['Scale'].default_value = 5; q.inputs['Detail'].default_value = 8; L(tc.outputs['Object'], q.inputs['Vector']); r = N('ShaderNodeMapRange'); r.inputs[1].default_value = .56; r.inputs[2].default_value = .74; r.inputs[4].default_value = spots[1]; L(q.outputs['Fac'], r.inputs[0])
        x = N('ShaderNodeMix'); x.data_type = 'RGBA'; L(r.outputs[0], x.inputs[0]); L(o, x.inputs[6]); x.inputs[7].default_value = (*spots[0], 1); o = x.outputs[2]
    if wear:
        g = N('ShaderNodeNewGeometry'); r = N('ShaderNodeMapRange'); r.inputs[1].default_value = .53; r.inputs[2].default_value = .62; L(g.outputs['Pointiness'], r.inputs[0])
        x = N('ShaderNodeMix'); x.data_type = 'RGBA'; L(r.outputs[0], x.inputs[0]); L(o, x.inputs[6]); x.inputs[7].default_value = (*wear, 1); o = x.outputs[2]
    L(o, b.inputs['Base Color']); bp = N('ShaderNodeBump'); bp.inputs['Strength'].default_value = .15; bp.inputs['Distance'].default_value = .003; L(f, bp.inputs['Height']); L(bp.outputs[0], b.inputs['Normal'])
    MATS[name] = m; return m
flat('yellow', (.88, .60, .015), -1.72); flat('orange', (.80, .12, .015), -1.72); flat('dark', (.03, .035, .05), -1.6); flat('white', (.84, .85, .84), -1.66); flat('bottom', (.045, .07, .14), -1.3)
flat('gel', (.80, .81, .80), -1.42); flat('rubber', (.025, .025, .028), -1.18); flat('steel', (.60, .62, .64), -1.90, 1); flat('alu', (.52, .54, .56), -1.72, 1); flat('black', (.02, .02, .022), -1.45)
flat('lens', (.02, .10, .42), -1.93); flat('lamp', (.12, .42, 1.0), -.5, glow=9); flat('lamp_w', (1, .97, .9), -.6, glow=6); flat('screen', (.03, .16, .13), -.75, glow=.4); flat('trace', (.15, .95, .45), -.9, glow=3); flat('trace2', (.95, .78, .15), -.9, glow=3); flat('trace3', (.25, .65, 1), -.9, glow=3)
flat('red', (.62, .03, .03), -1.6); flat('o2', (.78, .79, .78), -1.7); flat('green', (.05, .32, .15), -1.55); flat('blue', (.04, .13, .36), -1.4); flat('navr', (.8, .03, .03), -.5, glow=2); flat('navg', (.03, .7, .2), -.5, glow=2)
g_ = flat('glass', (.55, .66, .70), -1.97); g_.node_tree.nodes['Principled BSDF'].inputs['Alpha'].default_value = .22; f_ = flat('frost', (.86, .89, .90), -1.3); f_.node_tree.nodes['Principled BSDF'].inputs['Alpha'].default_value = .82
tex('deck', (.46, .47, .47), .8, .22, 160, spots=((.30, .30, .29), .5), weave=70); tex('sole', (.40, .43, .46), .7, .16, 120, spots=((.28, .29, .30), .5)); tex('hood', (.78, .78, .75), .85, .08, 240, spots=((.58, .57, .52), .4)); tex('panel', (.80, .82, .82), .55, .05, 40, spots=((.70, .71, .70), .3))
tex('vinyl', (.07, .10, .17), .5, .22, 200, wear=(.18, .22, .30)); tex('matt', (.80, .38, .03), .5, .10, 180, wear=(.92, .55, .15), spots=((.55, .25, .03), .3)); tex('strap', (.05, .05, .06), .9, .35, 300); tex('sheet', (.80, .83, .84), .9, .07, 60); tex('bag', (.66, .05, .03), .8, .2, 260, wear=(.80, .22, .16)); tex('foam', (.10, .10, .11), .9, .2, 200)
tex('wood', (.42, .24, .10), .5, .4, 24, stretch=(1, 7, 1)); tex('straw', (.70, .52, .26), .9, .3, 200)

# ------------------------------------------------------------------ geometry
class Obj:
    def __init__(s, name): s.name = name; s.v = []; s.f = []; s.m = []
    def add(s, v, f, m):
        o = len(s.v); s.v += [tuple(p) for p in v]
        for i, q in enumerate(f): s.f.append([k + o for k in q]); s.m.append(m if isinstance(m, str) else m[i])
    def build(s, bevel=0.0, auto=38, recalc=False):
        me = bpy.data.meshes.new(s.name); me.from_pydata(s.v, [], s.f); names = sorted(set(s.m))
        for n in names: me.materials.append(MATS[n])
        for p, n in zip(me.polygons, s.m): p.material_index = names.index(n); p.use_smooth = True
        o = bpy.data.objects.new(s.name, me); S.collection.objects.link(o); bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-5); bmesh.ops.dissolve_degenerate(bm, edges=bm.edges, dist=1e-6); bmesh.ops.recalc_face_normals(bm, faces=bm.faces); bm.to_mesh(me); bm.free()
        if bevel:
            b = o.modifiers.new('b', 'BEVEL'); b.width = bevel; b.segments = 2; b.limit_method = 'ANGLE'; b.angle_limit = rad(40); bpy.context.view_layer.objects.active = o; o.select_set(True); bpy.ops.object.modifier_apply(modifier='b'); o.select_set(False)
        o.data.set_sharp_from_angle(angle=rad(auto)); return o
def frame(d):
    d = Vector(d).normalized(); u = Vector((0, 0, 1)) if abs(d.z) < .9 else Vector((1, 0, 0)); a = d.cross(u).normalized(); return a, d.cross(a).normalized()
def lathe(o, prof, m, at=(0, 0, 0), axis=(0, 0, 1), seg=20):
    a, b = frame(axis); d = Vector(axis).normalized(); at = Vector(at)
    for i in range(len(prof) - 1):
        p, q = prof[i], prof[i + 1]; mm = q[2] if len(q) > 2 else m; v = [at + d * r[0] + (a * math.cos(tau * k / seg) + b * math.sin(tau * k / seg)) * max(r[1], 1e-5) for r in (p, q) for k in range(seg)]
        o.add(v, [(k, (k + 1) % seg, seg + (k + 1) % seg, seg + k) for k in range(seg)], mm)
def tube(o, pts, r, m, seg=8, closed=False, caps=True):
    pts = [Vector(p) for p in pts]; n = len(pts); v = []; f = []; a = None
    for i, p in enumerate(pts):
        d = ((pts[(i + 1) % n] - pts[i - 1]) if closed or 0 < i < n - 1 else (pts[1] - pts[0] if i == 0 else pts[-1] - pts[-2])).normalized()
        if a is None: a, b = frame(d)
        a = (a - d * a.dot(d)).normalized(); b = d.cross(a); rr = r(i / max(1, n - 1)) if callable(r) else r
        for k in range(seg): t = tau * k / seg; v.append(p + (a * math.cos(t) + b * math.sin(t)) * rr)
    for i in range(n if closed else n - 1):
        j = (i + 1) % n; f += [(i * seg + k, i * seg + (k + 1) % seg, j * seg + (k + 1) % seg, j * seg + k) for k in range(seg)]
    if caps and not closed: f += [tuple(range(seg))[::-1], tuple((n - 1) * seg + k for k in range(seg))]
    o.add(v, f, m)
def bend(pts, r=.06, n=5):
    """a pipe's way with its corners rounded"""
    pts = [Vector(p) for p in pts]; out = [pts[0]]
    for i in range(1, len(pts) - 1):
        a, b, c = pts[i - 1], pts[i], pts[i + 1]; k = min(r, (a - b).length * .45, (c - b).length * .45); p = b + (a - b).normalized() * k; q = b + (c - b).normalized() * k
        out += [p.lerp(b, t).lerp(b.lerp(q, t), t) for t in [j / n for j in range(n + 1)]]
    return out + [pts[-1]]
def box(o, c, s, m, r=.012, seg=3, rot=None):
    """a box, all its edges rounded"""
    hx, hy, hz = [q / 2 for q in s]; r = min(r, hx * .98, hy * .98, hz * .98); M = rot or Matrix.Identity(3); c = Vector(c); lv = []
    def ring(e, z): return [(sx * (hx - r) + (r - e) * math.cos(rad(a0 + 90 * k / seg)), sy * (hy - r) + (r - e) * math.sin(rad(a0 + 90 * k / seg)), z) for sx, sy, a0 in ((1, 1, 0), (-1, 1, 90), (-1, -1, 180), (1, -1, 270)) for k in range(seg + 1)]
    for k in range(seg + 1): t = rad(90 * k / seg); lv.append(ring(r * (1 - math.sin(t)), -hz + r * (1 - math.cos(t))))
    lv += [[(x, y, -z) for x, y, z in q] for q in lv[::-1]]; n = len(lv[0]); v = [c + M @ Vector(p) for q in lv for p in q]; f = [tuple(range(n))[::-1], tuple(range((len(lv) - 1) * n, len(lv) * n))]
    for i in range(len(lv) - 1): f += [(i * n + k, i * n + (k + 1) % n, (i + 1) * n + (k + 1) % n, (i + 1) * n + k) for k in range(n)]
    o.add(v, f, m)
def loft(o, rows, m, close=False):
    """a sheet through rows of points; [m] a name or m(i, j)"""
    n = len(rows[0]); v = [p for r in rows for p in r]; f = []; mm = []
    for i in range(len(rows) - 1):
        for j in range(n if close else n - 1): f.append((i * n + j, i * n + (j + 1) % n, (i + 1) * n + (j + 1) % n, (i + 1) * n + j)); mm.append(m if isinstance(m, str) else m(i, j))
    o.add(v, f, mm)
def text(o, s, at, x, y, h, m, sx=1.0, shear=0.0, bold=.012, wrap=None):
    """letters as thin plates: [at] their middle, [x] the way they read, [y] up; [wrap](p): laid on a curved side"""
    cu = bpy.data.curves.new('t', 'FONT'); cu.body = s; cu.size = 1; cu.align_x = 'CENTER'; cu.align_y = 'CENTER'; cu.offset = bold; cu.shear = shear; cu.resolution_u = 3; t = bpy.data.objects.new('t', cu); S.collection.objects.link(t)
    me = bpy.data.meshes.new_from_object(t.evaluated_get(bpy.context.evaluated_depsgraph_get())); zs = [v.co.y for v in me.vertices]; k = h / (max(zs) - min(zs)); mid = (max(zs) + min(zs)) / 2; x = Vector(x).normalized(); y = Vector(y).normalized(); at = Vector(at)
    if wrap:       # cut across, so that long letters follow the curve
        bm = bmesh.new(); bm.from_mesh(me); w = max(abs(v.co.x) for v in bm.verts)
        for i in range(-24, 25): bmesh.ops.bisect_plane(bm, geom=bm.verts[:] + bm.edges[:] + bm.faces[:], plane_co=(w * i / 24, 0, 0), plane_no=(1, 0, 0))
        bm.to_mesh(me); bm.free()
    v = [at + x * (q.co.x * k * sx) + y * ((q.co.y - mid) * k) for q in me.vertices]; o.add([wrap(p) for p in v] if wrap else v, [tuple(p.vertices) for p in me.polygons], m); bpy.data.objects.remove(t)
def lerp(a, b, t): return a + (b - a) * t
def sm(t): t = min(1, max(0, t)); return t * t * (3 - 2 * t)

# ------------------------------------------------------------------ the hull's shape
def beam(x):          # half the width at the sheer
    u = (x + HL) / (2 * HL); return HB * (.90 + .10 * sm(u / .35)) if u < .5 else HB * max(0, 1 - max(0, (u - .5) / .5) ** 2.35) ** .82
def sheer(x): u = (x + HL) / (2 * HL); return .86 + .06 * u + .30 * max(0, (u - .42) / .58) ** 1.8
def keel(x): u = (x + HL) / (2 * HL); return -.50 + .05 * u + (.95 * max(0, (u - .62) / .38) ** 2.6)
def chine(x):         # half width and height of the hard chine
    u = (x + HL) / (2 * HL); return beam(x) * lerp(.90, .52, sm((u - .45) / .55)), lerp(-.10, .02, u) + .62 * max(0, (u - .55) / .45) ** 1.9
STEM = .34            # how far the stem rakes forward from the forefoot to the sheer
def side(x, t):
    """the topside at station [x]: t 0 chine .. 1 sheer (port)"""
    b = beam(x); s = sheer(x); cy, cz = chine(x); fl = .10 * max(0, (x - .5) / 4.4); y = lerp(cy, b, t) - fl * math.sin(math.pi * t); z = lerp(cz, s, t); return Vector((x + rake(x, z), max(0, y), z))
def rake(x, z): u = max(0, (x - 2.6) / 2.3); return STEM * u * u * (z - .2) - .02
def on_side(p, sg, out=.004):
    """a point (x, _, z) laid on the topside"""
    lo, hi = 0, 1
    for _ in range(24):
        m = (lo + hi) / 2
        if side(p.x, m).z < p.z: lo = m
        else: hi = m
    q = side(p.x, lo); return Vector((p.x, sg * (q.y + out), p.z))
def inner(x, z, t=.06): return min(side(x, 1).y - .165, side(x, z_at(x, z)).y - t)
XS = [-HL + 2 * HL * k / 72 for k in range(73)]
def z_at(x, z):       # t of the height z on the topside
    cz = chine(x)[1]; return min(1, max(0, (z - cz) / (sheer(x) - cz)))
GX0, GX1 = GATE_X - GATE_HALF, GATE_X + GATE_HALF
def hull(o):
    # bottom, spray chine, then the topside in its bands: yellow, a dark line, the orange band, white under the rail
    bands = [('bottom', lambda x: .09), ('yellow', lambda x: lerp(.09, sheer(x) - .40, .34)), ('yellow', lambda x: lerp(.09, sheer(x) - .40, .67)), ('yellow', lambda x: sheer(x) - .40), ('dark', lambda x: sheer(x) - .365), ('orange', lambda x: sheer(x) - .13), ('yellow', lambda x: sheer(x) - .02)]
    xs = sorted(set([round(x, 4) for x in XS] + [GX0, GX1]))
    for sg in (1, -1):
        rows = []
        for x in xs:
            cy, cz = chine(x); k = keel(x); r = [Vector((x + rake(x, min(k, cz)), 0, min(k, cz)))]
            for q in (.33, .66, 1): r.append(Vector((x + rake(x, lerp(k, cz, q)), sg * cy * q, min(cz, lerp(k, cz, q ** 1.1)))))
            r.append(Vector((x + rake(x, cz), sg * (cy + .035 * min(1, cy * 3)), cz + .012)))            # the spray rail
            r.append(Vector((x + rake(x, cz), sg * (cy + .002), cz + .040)))
            t0 = 0
            for _, f in bands: t = max(t0 + .01, z_at(x, f(x))); t = min(1, t); q = side(x, t); r.append(Vector((q.x, sg * q.y, q.z))); t0 = t
            q = side(x, 1); r.append(Vector((q.x, sg * q.y, q.z))); rows.append(r)
        mm = ['bottom'] * 5 + [b[0] for b in bands] + ['white']
        for i in range(len(xs) - 1):
            a, b = rows[i], rows[i + 1]; gate = xs[i] >= GX0 - 1e-4 and xs[i + 1] <= GX1 + 1e-4
            for j in range(len(a) - 1):
                lo, hi = [a[j], b[j]], [a[j + 1], b[j + 1]]
                if gate:            # the gate: the bulwark cut down to the step
                    if min(p.z for p in lo) >= .56: continue
                    hi = [p if p.z <= .56 else l.lerp(p, (.56 - l.z) / (p.z - l.z)) for l, p in zip(lo, hi)]
                o.add([lo[0], lo[1], hi[1], hi[0]], [(0, 1, 2, 3)], mm[j])
        # the transom, half
        a = rows[0]; o.add([Vector((-HL, 0, p.z)) for p in a[1:]] + [p for p in a[1:]], [(j, j + 1, len(a) - 1 + j + 1, len(a) - 1 + j) for j in range(len(a) - 2)], [('bottom' if j < 4 else mm[j + 1]) for j in range(len(a) - 2)])
def trim(o):
    # the rubbing strake: a black rubber D all round, a steel strip on its face; cut at the gates
    for sg in (1, -1):
        for x0, x1 in ((GX1 + .03, 4.55),):
            n = max(3, int((x1 - x0) / .14)); pts = []
            for k in range(n + 1): x = lerp(x0, x1, k / n); q = side(x, z_at(x, sheer(x) - .055)); pts.append((q.x, sg * (q.y + .012), q.z))
            tube(o, pts, .036, 'rubber', 10); tube(o, [(x, y + sg * .030, z) for x, y, z in pts], .010, 'steel', 6)
        # the gunwale's cap
        xs = [x for x in XS if x < GX0] + [GX0], [GX1] + [x for x in XS if GX1 < x < 4.80]
        for q in xs:
            rows = []
            for x in q: s = side(x, 1); w = min(.17, s.y); rows.append([Vector((s.x, sg * s.y, s.z)), Vector((s.x, sg * (s.y + .006), s.z + .016)), Vector((s.x, sg * (s.y - .010), s.z + .032)), Vector((s.x, sg * (s.y - w), s.z + .034)), Vector((s.x, sg * (s.y - w), s.z - .06))])
            loft(o, rows, 'gel')
        # the gate: its sill with a tread, the two rounded posts, a folding rail stowed beside it
        q = side(GATE_X, z_at(GATE_X, .56)); box(o, (GATE_X, sg * (q.y - .075), .565), (2 * GATE_HALF, .19, .03), 'gel', .012); box(o, (GATE_X, sg * (q.y - .075), .584), (2 * GATE_HALF - .1, .13, .012), 'deck', .004)
        for x in (GX0, GX1): s = side(x, 1); box(o, (x + (.02 if x == GX1 else -.02), sg * (s.y - .080), (s.z + .56) / 2 + .01), (.05, .165, s.z - .54), 'gel', .018)
        # the inner bulwark
        for x0, x1 in ((GX1, AFT + .02),):
            r0 = [Vector((x, sg * (side(x, 1).y - .165), SOLE)) for x in (x0, (x0 + x1) / 2, x1)]; r1 = [Vector((p.x, p.y, sheer(p.x) + .02)) for p in r0]; loft(o, [r0, r1], 'gel')
        r0 = [Vector((x, sg * (side(x, 1).y - .165), SOLE)) for x in (GX0, GX1)]; loft(o, [r0, [Vector((p.x, p.y, .56)) for p in r0]], 'gel')
        # the boarding step inside, a hollow tread on two brackets
        box(o, (GATE_X, sg * (STEP_Y - .06), STEP_Z - .025), (.84, .26, .05), 'gel', .016); box(o, (GATE_X, sg * (STEP_Y - .06), STEP_Z + .003), (.78, .20, .012), 'deck', .004); box(o, (GATE_X, sg * (STEP_Y + .055), STEP_Z - .012), (.80, .02, .034), 'yellow', .006)
        for x in (-.34, .34): box(o, (GATE_X + x, sg * (STEP_Y - .04), (SOLE + STEP_Z) / 2 - .02), (.03, .20, STEP_Z - SOLE - .04), 'gel', .008)
        # grab posts either side of the gate, cleats
        for x in (GX1 + .10,): s = side(x, 1); y = sg * (s.y - .085); tube(o, bend([(x, y, s.z + .02), (x, y, s.z + .52), (x + (.24 if x < GATE_X else -.0) - (.24 if x < GATE_X else 0), y, s.z + .54)], .04), .014, 'steel', 9); lathe(o, [(0, .030), (.008, .030), (.012, .018)], 'steel', (x, y, s.z + .034), seg=14); lathe(o, [(0, .014), (.012, .018), (.022, .010), (.026, 0)], 'steel', (x, y, s.z + .535), seg=12)
        for x in (-3.35, 1.9, 3.55):
            s = side(x, 1); y = sg * (s.y - .080); z = s.z + .036
            for e in (-.035, .035): lathe(o, [(0, .013), (.030, .010)], 'steel', (x + e, y, z), seg=10)
            tube(o, [(x - .11, y, z + .040), (x - .05, y, z + .034), (x + .05, y, z + .034), (x + .11, y, z + .040)], lambda t: .012 - .005 * abs(2 * t - 1), 'steel', 9)
def decks(o):
    # cabin, cockpit and aft deck: one level, non-slip; the aft deck's hatch over the engine
    rows = []
    for k in range(24): x = lerp(-HL + .05, 2.35, k / 23); w = min(inner(x, SOLE), 1.12); rows.append([Vector((x, y * w, SOLE)) for y in (-1, -.5, 0, .5, 1)])
    loft(o, rows, lambda i, j: 'sole' if rows[i][0].x > AFT - .02 and rows[i][0].x < FWD else 'deck')
    box(o, (-3.95, 0, SOLE + .008), (1.05, .98, .022), 'deck', .008)
    for y in (-.30, .30): lathe(o, [(0, .030), (.004, .030), (.004, .018), (.0015, .016), (.0015, 0)], 'steel', (-4.36, y, SOLE + .019), seg=14)
    # the foredeck: crowned, a seam, a hatch, the anchor roller
    rows = []
    for k in range(29):
        x = lerp(2.30, 4.86, k / 28); s = side(x, 1); r = []
        for j in range(13): y = lerp(-1, 1, j / 12); w = max(.004, s.y - .15); r.append(Vector((s.x - .02 * (k == 28), y * w, s.z + .030 + .075 * (1 - y * y) * min(1, w * 1.6))))
        rows.append(r)
    loft(o, rows, lambda i, j: 'deck' if 3 < i < 21 and 1 < j < 10 else 'white')
    zf = sheer(3.4) + .125; box(o, (3.30, 0, zf), (.56, .56, .05), 'gel', .03, 5); box(o, (3.30, 0, zf + .026), (.44, .44, .018), 'dark', .02, 5)
    for y in (-.17, .17): box(o, (3.03, y, zf + .028), (.05, .06, .022), 'steel', .006)
    z = sheer(4.7) + .06; box(o, (4.78, 0, z + .01), (.42, .11, .02), 'steel', .006); lathe(o, [(-.045, .018), (-.030, .034), (0, .026), (.030, .034), (.045, .018)], 'rubber', (5.03, 0, z + .025), (0, 1, 0), 16)
    for y in (-.052, .052): box(o, (5.02, y, z + .03), (.10, .008, .07), 'steel', .003)
    lathe(o, [(0, .06), (.05, .06), (.06, .045), (.09, .045), (.10, .055), (.115, .055), (.12, .02)], 'steel', (4.38, 0, sheer(4.38) + .085), seg=18)
    # a low bow rail
    for sg in (1, -1):
        pts = []
        for k in range(15): x = lerp(2.55, 4.68, k / 14); s = side(x, 1); pts.append((s.x - .03, sg * max(.05, s.y - .10), s.z + .05 + .30 * sm(k / 3)))
        tube(o, pts, .013, 'steel', 9)
        for k in (4, 7, 10, 13): p = pts[k]; tube(o, [(p[0], p[1], sheer(p[0]) + .03), p], .011, 'steel', 8); lathe(o, [(0, .026), (.007, .026), (.010, .014)], 'steel', (p[0], p[1], sheer(p[0]) + .034), seg=12)
    # the bulkhead between the foredeck and the cockpit
    w = side(2.32, 1).y - .15; loft(o, [[Vector((2.32, y * inner(2.32, z), z)) for y in (-1, -.5, 0, .5, 1)] for z in (SOLE, .55, .75, .9)] + [[Vector((2.30, y * w, sheer(2.3) + .03 + .075 * (1 - y * y))) for y in (-1, -.5, 0, .5, 1)]], 'gel')
    for sg in (1, -1): loft(o, [[Vector((x, sg * inner(x, z), z)) for x in (FWD, .8, 1.6, 2.0, 2.32)] for z in (SOLE, .55, .75)] + [[Vector((x, sg * (side(x, 1).y - .165), sheer(x) + .02)) for x in (FWD, .8, 1.6, 2.0, 2.32)]], 'gel')
def stern(o):
    # the swim platform with its tread and ladder, the exhausts, the sterndrive's bracket, the closed stern rail
    n = 13; rim = [Vector((-HL - .50 * math.cos(rad(-90 + 180 * k / (n - 1))) ** .45, 1.10 * math.sin(rad(-90 + 180 * k / (n - 1))), .15)) for k in range(n)]
    for z0, z1, e, m in ((.15, .15, .94, 'deck'), (.15, .135, 1, 'gel'), (.135, .06, 1, 'orange'), (.06, .045, .96, 'gel')):
        if m == 'deck': o.add([Vector((lerp(-HL, p.x, .93), p.y * .95, .153)) for p in rim], [tuple(range(n))], 'deck')
        a = [Vector((lerp(-HL, p.x, .95 if m == 'gel' and z0 == .15 else 1), p.y * (.965 if m == 'gel' and z0 == .15 else 1), z0)) for p in rim]; b = [Vector((lerp(-HL, p.x, e), p.y * e, z1)) for p in rim]
        if m != 'deck': loft(o, [a, b], m)
    o.add([Vector((lerp(-HL, p.x, .96), p.y * .96, .045)) for p in rim], [tuple(range(n))], 'gel'); tube(o, [(p.x - .004, p.y, .095) for p in rim], .024, 'rubber', 8)
    for y in (-.20, .20): tube(o, bend([(-HL - .40, y, -.42), (-HL - .40, y, .16), (-HL - .05, y, .22), (-HL - .05, y, .80)], .05), .013, 'steel', 8)
    for z in (-.36, -.14, .08): tube(o, [(-HL - .40, -.20, z), (-HL - .40, .20, z)], .012, 'steel', 8)
    for z in (.36, .56): tube(o, [(-HL - .05, -.20, z), (-HL - .05, .20, z)], .012, 'steel', 8)
    for sg in (1, -1): lathe(o, [(0, .060, 'steel'), (.05, .058, 'steel'), (.05, .046, 'steel'), (.005, .044, 'black'), (.005, 0, 'black')], 'steel', (-HL + .004, sg * .78, .33), (-1, 0, 0), 20)
    # the bulwark across the stern, capped, a rail over it with a life ring
    loft(o, [[Vector((-HL + .13, y, SOLE)) for y in (-1.0, 0, 1.0)], [Vector((-HL + .13, y, .87)) for y in (-1.0, 0, 1.0)]], 'gel'); box(o, (-HL + .065, 0, .885), (.16, 2.30, .034), 'gel', .014)
    tube(o, bend([(-HL + .07, 1.02, .90), (-HL + .07, 1.02, 1.20), (-HL + .07, -1.02, 1.20), (-HL + .07, -1.02, .90)], .09), .015, 'steel', 9)
    for y in (-.36, .36): tube(o, [(-HL + .07, y, .90), (-HL + .07, y, 1.20)], .013, 'steel', 8)
    c = Vector((-HL + .045, .69, 1.06)); q = [c + Vector((0, .13 * math.cos(tau * k / 32), .13 * math.sin(tau * k / 32))) for k in range(32)]
    for k in range(4): tube(o, [q[(8 * k + j) % 32] for j in range(9)], .038, 'orange' if k % 2 else 'white', 10, caps=False)
    s = Vector((-HL + .02, -.72, .90)); tube(o, [s, s + Vector((-.10, 0, .85))], .010, 'steel', 7)            # the flag staff, the flag furled out
    for k, m in enumerate(('green', 'white', 'red')):
        rows = [[s + Vector((-.045 - .055 * v - (.02 + .11 * k + .11 * u), .02 * math.sin(3 * (k + u) + v * 2), .52 + .26 * v)) for v in (0, .5, 1)] for u in (0, .33, .66, 1)]; loft(o, rows, m)
def drive(o, y, m='black'):
    """one sterndrive leg, down in the water"""
    x = -HL - .02; box(o, (x - .02, y, .02), (.10, .34, .40), m, .04, 4); box(o, (x - .20, y, -.02), (.36, .19, .26), m, .07, 5); box(o, (x - .28, y, -.34), (.24, .085, .50), m, .035, 4); box(o, (x - .30, y, -.20), (.46, .24, .022), m, .010)
    lathe(o, [(-.24, .010), (-.18, .052), (-.02, .066), (.14, .060), (.20, .045)], m, (x - .30, y, -.60), (-1, 0, 0), 18); box(o, (x - .28, y, -.76), (.14, .014, .22), m, .006)
    for b in range(3):
        a = tau * b / 3; c = Vector((x - .53, y, -.60)); rows = []
        for i in range(6): r = lerp(.045, .19, i / 5); w = .085 * math.sin(math.pi * lerp(.25, .92, i / 5)); rows.append([c + Vector((-.045 * (j - 1) * w / .06, math.cos(a + (j - 1) * w / r) * r, math.sin(a + (j - 1) * w / r) * r)) for j in range(3)])
        loft(o, rows, 'steel')
    for z in (.10, -.05): tube(o, bend([(-HL + .01, y + .10, z), (x - .13, y + .12, z + .03), (x - .26, y + .07, z - .02)], .05), .016, 'rubber', 7)
# ------------------------------------------------------------------ the cabin
WIN = [(-2.60, -2.02), (-1.86, -1.20), (-1.04, -.38)]       # side windows (x), between these heights
WZ0, WZ1 = 1.30, 1.92; FR = WZ0 + .75 * (WZ1 - WZ0)        # frosted three quarters up
def wall(z): return HALF_CABIN - .055 * max(0, z - 1.0) / 1.24
def cabin(o):
    top = ROOF - .10
    def band(z): return 'yellow' if z > 1.30 else 'yellow'
    # side walls: outer skin, inner lining, the reveals of the windows
    for sg in (1, -1):
        xs = sorted({AFT, FWD} | {x for w in WIN for x in w} | {-2.8, -.2}); zs = [SOLE, .90, WZ0, WZ1, 2.02, top]
        for i in range(len(xs) - 1):
            for j in range(len(zs) - 1):
                hole = zs[j] == WZ0 and any(a <= xs[i] and xs[i + 1] <= b for a, b in WIN)
                if hole: continue
                for off, m in ((0, 'yellow'), (-.045, 'panel')): o.add([(xs[i], sg * (wall(zs[j]) + off), zs[j]), (xs[i + 1], sg * (wall(zs[j]) + off), zs[j]), (xs[i + 1], sg * (wall(zs[j + 1]) + off), zs[j + 1]), (xs[i], sg * (wall(zs[j + 1]) + off), zs[j + 1])], [(0, 1, 2, 3)], m)
        for a, b in WIN:
            r = .07; ring = [(cx + r * math.cos(rad(a0 + 90 * k / 5)), cz + r * math.sin(rad(a0 + 90 * k / 5))) for cx, cz, a0 in ((b - r, WZ1 - r, 0), (a + r, WZ1 - r, 90), (a + r, WZ0 + r, 180), (b - r, WZ0 + r, 270)) for k in range(6)]; n = len(ring)
            # the corners between the square hole and the rounded frame, then a rubber gasket and an aluminium frame
            for off, m in ((0, 'yellow'), (-.045, 'panel')):
                for ci, (cx, cz) in enumerate(((b, WZ1), (a, WZ1), (a, WZ0), (b, WZ0))):
                    q = ring[ci * 6:ci * 6 + 6]; o.add([(cx, sg * (wall(cz) + off), cz)] + [(x, sg * (wall(z) + off), z) for x, z in q], [(0, k, k + 1) for k in range(1, 6)], m)
            tube(o, [(x, sg * (wall(z) + .004), z) for x, z in ring], .013, 'black', 7, True); loft(o, [[Vector((x, sg * (wall(z) + e), z)) for x, z in ring + ring[:1]] for e in (0, -.045)], 'alu')
            xm = (a + b) / 2; tube(o, [(xm, sg * (wall(WZ0) - .012), WZ0 + .01), (xm, sg * (wall(WZ1) - .012), WZ1 - .01)], .010, 'alu', 6)       # the sliding panes' meeting
        # the orange chequer strip under the windows, two rows of its own offset lozenges
        for k in range(11):
            for r in range(2):
                x = AFT + .22 + .24 * k + .12 * r; z0 = 1.10 + .075 * r; q = [(x, z0), (x + .12, z0), (x + .16, z0 + .075), (x + .04, z0 + .075)]; o.add([(a, sg * (wall(b) + .004), b) for a, b in q], [(0, 1, 2, 3)], 'orange')
        # the hand rail on the roof's edge, the gutter, the hinges' side lamps
        tube(o, bend([(-2.62, sg * .90, ROOF - .02), (-2.62, sg * .93, ROOF + .055), (-.3, sg * .93, ROOF + .055), (-.3, sg * .90, ROOF - .02)], .05), .014, 'steel', 9)
        for x in (-1.85, -1.08): tube(o, [(x, sg * .92, ROOF - .01), (x, sg * .93, ROOF + .055)], .011, 'steel', 8)
        text(o, '118', (-2.31, sg * (wall(2.02) + .005), 2.02), (sg * -1, 0, 0), (0, 0, 1), .11, 'dark')
        text(o, 'EMERGENZA', (-1.10, sg * (wall(2.02) + .005), 2.02), (sg * -1, 0, 0), (0, 0, 1), .085, 'orange', 1.15)
    # the roof: rounded over the sides, its ceiling, two hatches, a wiring duct
    def rf(x, k, n, dz=0):
        t = math.pi * k / n; w = wall(top); e = max(0, 1 - ((x - (AFT + FWD) / 2) / ((FWD - AFT) / 2 + .05)) ** 18); return Vector((x, w * (abs(math.cos(t)) ** .30) * (1 if t < math.pi / 2 else -1), top + (ROOF - top + dz) * (math.sin(t) ** .42) * (.55 + .45 * e)))
    X = [lerp(AFT - .05, FWD + .05, (1 - math.cos(math.pi * k / 18)) / 2) for k in range(19)]; loft(o, [[rf(x, k, 24) for k in range(25)] for x in X], 'yellow')
    for x in (X[0], X[-1]): q = [rf(x, k, 24) for k in range(25)]; o.add([Vector((x, 0, top - .012))] + [Vector((x, p.y, top - .012)) for p in q] + q, [(1 + k, 2 + k, 27 + k, 26 + k) for k in range(24)], 'yellow')
    for x0, x1 in ((X[0], AFT), (FWD, X[-1])): o.add([(x0, -wall(top), top - .012), (x1, -wall(top), top - .012), (x1, wall(top), top - .012), (x0, wall(top), top - .012)], [(0, 1, 2, 3)], 'alu')
    for sg in (1, -1): tube(o, [(X[0], sg * (wall(top) + .006), top - .008), (X[-1], sg * (wall(top) + .006), top - .008)], .012, 'alu', 7)
    o.add([(AFT, -1.0, top - .02), (FWD, -1.0, top - .02), (FWD, 1.0, top - .02), (AFT, 1.0, top - .02)], [(0, 1, 2, 3)], 'panel')
    box(o, (-1.50, 0, ROOF + .01), (.52, .52, .055), 'gel', .025, 4); box(o, (-1.50, 0, ROOF + .040), (.42, .42, .014), 'dark', .02, 4); box(o, (-1.42, -.10, top - .045), (2.6, .16, .05), 'panel', .018)
    for x in (-2.35, -1.42, -.5): box(o, (x, -.10, top - .073), (.42, .09, .012), 'lamp_w', .005)
    # the end walls with their doorways: the stern doors' and the way forward to the helm
    def end(x, y0, y1, zt, out, inn, dirx, z_win=None):
        for off, m in ((0, out), (-.045 * dirx, inn)):
            for a, b, c, d in ((-wall(1.2), y0, SOLE, top), (y1, wall(1.2), SOLE, top), (y0, y1, zt, top)): o.add([(x + off, a, c), (x + off, b, c), (x + off, min(b, wall(d)), d), (x + off, max(a, -wall(d)), d)], [(0, 1, 2, 3)], m)
        tube(o, bend([(x - .022 * dirx, y0, SOLE), (x - .022 * dirx, y0, zt), (x - .022 * dirx, y1, zt), (x - .022 * dirx, y1, SOLE)], .04), .026, 'alu', 8)
    end(AFT, -DOOR, DOOR, 2.10, 'yellow', 'panel', -1); end(FWD, -.72, -.14, 2.06, 'yellow', 'panel', 1)
    # the crew's window over the helm, port side
    box(o, (FWD + .010, .42, 1.62), (.024, .62, .44), 'black', .010); 
    box(o, (AFT - .06, 0, 2.125), (.05, 1.2, .03), 'alu', .008); lathe(o, [(0, .05), (.02, .05), (.03, .03), (.03, 0)], 'lamp_w', (AFT - .02, .86, 1.98), (-1, 0, 0), 16)
def door_leaf(o):
    """the port leaf, its hinge on the origin (z up), closed towards -y; a window of its own (the glass is separate)"""
    w = DOOR - .012; z0, z1 = SOLE + .015, 2.085; t = .036; a, b, c, d = -w + .10, -.10, 1.28, 1.88
    for x, m in ((-t / 2, 'yellow'), (t / 2, 'panel')):
        for q in ((-w, a, z0, z1), (b, 0, z0, z1), (a, b, z0, c), (a, b, d, z1)): o.add([(x, q[0], q[2]), (x, q[1], q[2]), (x, q[1], q[3]), (x, q[0], q[3])], [(0, 1, 2, 3)], m)
    for y in (-w, 0): o.add([(-t / 2, y, z0), (t / 2, y, z0), (t / 2, y, z1), (-t / 2, y, z1)], [(0, 1, 2, 3)], 'alu')
    for z in (z0, z1): o.add([(-t / 2, -w, z), (t / 2, -w, z), (t / 2, 0, z), (-t / 2, 0, z)], [(0, 1, 2, 3)], 'alu')
    tube(o, bend([(-t / 2 - .003, a, c), (-t / 2 - .003, a, d), (-t / 2 - .003, b, d), (-t / 2 - .003, b, c), (-t / 2 - .003, a, c + .02)], .05), .012, 'black', 7)
    loft(o, [[Vector((x, y, z)) for y, z in ((a, c), (b, c), (b, d), (a, d), (a, c))] for x in (-t / 2, t / 2)], 'alu')
    for z in (.62, 1.95): box(o, (-t / 2 - .010, -.035, z), (.022, .09, .055), 'steel', .006); lathe(o, [(-.045, .012), (.045, .012)], 'steel', (-t / 2 - .012, .004, z), seg=10)
    tube(o, bend([(-t / 2, -w + .05, 1.00), (-t / 2 - .055, -w + .05, 1.00), (-t / 2 - .055, -w + .05, 1.22), (-t / 2, -w + .05, 1.22)], .025), .009, 'steel', 8); box(o, (t / 2 + .012, -w + .06, 1.10), (.022, .05, .13), 'black', .006)
    for k in range(3): z = .55 + .13 * k; y = -w / 2; o.add([(-t / 2 - .003, y - .20, z), (-t / 2 - .003, y - .20, z + .05), (-t / 2 - .003, y, z + .11), (-t / 2 - .003, y + .20, z + .05), (-t / 2 - .003, y + .20, z), (-t / 2 - .003, y, z + .06)], [(0, 1, 2, 5), (5, 2, 3, 4)], 'orange')
def inside(o):
    # the plinth with the two rails, the fixing clamps
    box(o, (LOCK_X, RAIL_Y, SOLE + .20), (1.86, .46, .40), 'panel', .025, 4)
    for x in (-1.95, -1.35, -.75): box(o, (x, RAIL_Y - .232, SOLE + .20), (.54, .012, .30), 'gel', .010); tube(o, bend([(x - .08, RAIL_Y - .236, SOLE + .29), (x - .08, RAIL_Y - .262, SOLE + .29), (x + .08, RAIL_Y - .262, SOLE + .29), (x + .08, RAIL_Y - .236, SOLE + .29)], .012), .006, 'steel', 7)
    for y in (-.185, .185):
        for x in (-2.08, -1.35, -.63): box(o, (x, RAIL_Y + y, SOLE + .425), (.05, .05, .06), 'steel', .008)
        box(o, (LOCK_X - .02, RAIL_Y + y, SOLE + .462), (1.98, .050, .020), 'alu', .006); box(o, (LOCK_X - .02, RAIL_Y + y + (.022 if y > 0 else -.022), SOLE + .482), (1.98, .007, .030), 'alu', .003)
    for x in (LOCK_X - .80, LOCK_X + .82): box(o, (x, RAIL_Y, SOLE + .45), (.10, .16, .07), 'red', .014); lathe(o, [(0, .010), (.05, .010), (.055, .016), (.075, .016), (.08, 0)], 'black', (x, RAIL_Y - .06, SOLE + .47), (0, -1, .5), 10)
    # port wall: long cabinet over the stretcher with doors and drawers, the shelf of the instruments, the oxygen
    x0, x1 = -2.75, -.10; box(o, (-1.27, .86, 1.00), (2.26, .32, .44), 'panel', .022, 4)
    for k in range(5): x = -2.17 + .450 * k; box(o, (x, .695, 1.00), (.425, .014, .38), 'gel', .012); box(o, (x + .17, .682, 1.00), (.022, .020, .10), 'steel', .006)
    box(o, (-1.27, .85, 1.235), (2.28, .36, .025), 'panel', .010); tube(o, bend([(-2.36, .68, 1.245), (-2.36, .68, 1.30), (-.14, .68, 1.30), (-.14, .68, 1.245)], .03), .007, 'steel', 7)
    # oxygen: two cylinders in their cradle by the stern doors, gauges, the outlet on the wall with its flowmeter
    for i, y in enumerate((.70, .90)):
        lathe(o, [(0, 0), (0, .070), (.02, .078), (.70, .078), (.76, .070), (.81, .040), (.83, .024), (.86, .024)], 'o2', (-2.66, y, SOLE + .03), seg=22); lathe(o, [(.70, .0785), (.765, .0705), (.81, .041)], 'white', (-2.66, y, SOLE + .031), seg=22)
        lathe(o, [(.86, .018), (.90, .018), (.90, .030), (.925, .030), (.93, 0)], 'steel', (-2.66, y, SOLE + .03), seg=14); lathe(o, [(0, .030), (.018, .030), (.020, .026, 'white'), (.020, 0, 'white')], 'steel', (-2.69, y - .02, SOLE + .885), (-1, -.4, .3), 16)
    for z in (.30, .62): box(o, (-2.66, .80, SOLE + z), (.19, .42, .025), 'strap', .006)
    box(o, (-2.46, .985, 1.45), (.12, .05, .09), 'gel', .012); lathe(o, [(0, .016), (.05, .016), (.055, .010), (.13, .012), (.14, .006)], 'green', (-2.46, .94, 1.44), (0, 0, 1), 14); tube(o, [(-2.46, .94, 1.44), (-2.42, .88, 1.36), (-2.34, .72, 1.30), (-2.26, .55, 1.18), (-2.16, .42, 1.10)], .006, 'green', 7)
    # the roof rail with the drip, the grab bar over the stretcher
    zc = ROOF - .12; tube(o, bend([(-2.55, .02, zc), (-2.55, .02, zc - .09), (-.35, .02, zc - .09), (-.35, .02, zc)], .04), .013, 'steel', 8)
    tube(o, bend([(-1.98, .34, zc), (-1.98, .34, zc - .13), (-1.95, .36, zc - .15)], .02), .004, 'steel', 6); loft(o, [[Vector((-1.98 + a * w, .36 + .018 * math.cos(a * 1.5) * f, z)) for a in (-1, -.5, 0, .5, 1)] for z, w, f in ((zc - .15, .03, .3), (zc - .18, .055, 1), (zc - .29, .058, 1.6), (zc - .32, .03, 1))], 'frost'); tube(o, [(-1.98, .36, zc - .32), (-1.98, .35, zc - .50), (-1.92, .30, zc - .72), (-1.88, .22, 1.10)], .0035, 'frost', 5)
    # starboard: two folding seats with backs and belts, a cupboard between, the emergency bag, extinguisher, gloves
    for x in (-1.95, -.62):
        box(o, (x, -.80, SOLE + .425), (.44, .40, .075), 'vinyl', .030, 5); box(o, (x, -1.0, SOLE + .80), (.42, .065, .54), 'vinyl', .030, 5); box(o, (x, -.955, SOLE + 1.17), (.26, .07, .16), 'vinyl', .030, 4)
        for e in (-.17, .17): box(o, (x + e, -.88, SOLE + .34), (.03, .26, .10), 'alu', .008); tube(o, [(x + e * 1.1, -.96, SOLE + 1.05), (x + e * .95, -.965, SOLE + .75), (x + e * 1.2, -.86, SOLE + .475), (x + e * .3, -.72, SOLE + .470)], .012, 'strap', 5)
        box(o, (x, -.72, SOLE + .470), (.05, .06, .02), 'red', .006)
    box(o, (-1.29, -.91, SOLE + .42), (.72, .24, .84), 'panel', .022, 4)
    for k in range(3): box(o, (-1.29, -.784, SOLE + .16 + .26 * k), (.66, .014, .235), 'gel', .012); box(o, (-1.29, -.772, SOLE + .24 + .26 * k), (.14, .016, .018), 'steel', .005)
    box(o, (-1.42, -.90, SOLE + .845 + .13), (.44, .20, .26), 'bag', .055, 5); tube(o, bend([(-1.54, -.86, SOLE + 1.09), (-1.54, -.86, SOLE + 1.16), (-1.30, -.86, SOLE + 1.16), (-1.30, -.86, SOLE + 1.09)], .04), .012, 'strap', 7); box(o, (-1.42, -.798, SOLE + .95), (.30, .02, .13), 'bag', .018); tube(o, [(-1.62, -.797, SOLE + 1.03), (-1.22, -.797, SOLE + 1.03)], .004, 'steel', 5)
    for k, m in enumerate(('blue', 'green', 'blue')): box(o, (-1.62 + .24 * k, -.950, 1.99), (.22, .07, .12), m, .008); box(o, (-1.62 + .24 * k, -.912, 1.99), (.10, .008, .035), 'white', .003)
    lathe(o, [(0, .055), (.01, .060), (.30, .060), (.34, .035), (.36, .016), (.38, .016)], 'red', (-2.70, -.88, SOLE + .22), seg=20); box(o, (-2.70, -.88, SOLE + .615), (.10, .03, .03), 'black', .008); tube(o, [(-2.70, -.86, SOLE + .60), (-2.68, -.80, SOLE + .50), (-2.68, -.80, SOLE + .33)], .009, 'rubber', 6); box(o, (-2.70, -.955, SOLE + .42), (.13, .02, .06), 'steel', .005)
def helm(o):
    # the console: starboard, a raked dash with gauges and two screens, throttles, the wheel's hub (the wheel is separate)
    n = Vector((-.50, 0, .866)); up = Vector((.866, 0, .50)); M = Matrix((up, (0, 1, 0), n)).transposed(); c = Vector((1.74, -.42, 1.14))
    box(o, (1.92, -.42, SOLE + .37), (.42, .86, .74), 'gel', .05, 5); box(o, c, (.44, .92, .09), 'dark', .03, 4, M); box(o, (2.02, -.42, 1.25), (.24, .94, .06), 'dark', .025, 4)
    for y in (-.62, -.24):
        q = c + n * .048 + up * .10; box(o, (q.x, y, q.z), (.18, .30, .014), 'black', .012, 3, M); box(o, (q.x + n.x * .008, y, q.z + n.z * .008), (.15, .26, .004), 'screen', .004, 2, M)
    q = c + n * .062 + up * .10       # a chart and a radar sweep on the screens
    for k in range(4): a = rad(90 * k); tube(o, [q + up * (.028 * (k % 3 + .6) * math.cos(tau * j / 20)) + Vector((0, .18 + .028 * (k % 3 + .6) * math.sin(tau * j / 20), 0)) for j in range(20)], .0009, 'trace', 4, True)
    tube(o, [q + Vector((0, -.32, 0)) + up * -.05, q + Vector((0, -.24, 0)) + up * -.01, q + Vector((0, -.20, 0)) + up * .03, q + Vector((0, -.10, 0)) + up * .055], .0012, 'trace3', 4)
    for k, y in enumerate((-.76, -.65, -.54, -.30, -.19, -.08)):
        q = c + n * .047 - up * .11; p = Vector((q.x, y, q.z)); lathe(o, [(0, .040, 'steel'), (.010, .040, 'steel'), (.012, .034, 'steel'), (.006, .033, 'black'), (.006, 0, 'black')], 'steel', p, n, 22); a = rad(210 - 40 * k); d = up * math.sin(a) + Vector((0, -math.cos(a), 0)); tube(o, [p + n * .009, p + n * .009 + d * .026], .0014, 'white', 5)
    p = c + n * .05 + up * -.02; lathe(o, [(0, .05), (.05, .035), (.10, .022), (.16, .020)], 'black', Vector((1.62, -.42, 1.18)), Vector((-.86, 0, .50)), 18)
    box(o, (1.74, -.92, 1.21), (.16, .11, .07), 'black', .025, 4)
    for y in (-.945, -.895): tube(o, [(1.74, y, 1.23), (1.70, y, 1.34)], .009, 'steel', 8); lathe(o, [(-.02, .010), (-.012, .017), (.012, .017), (.02, .010)], 'black', (1.695, y, 1.35), (0, 1, 0), 14)
    for k in range(6): box(o, (1.83 + .0 * k, -.70 + .06 * k - .0, 1.262), (.03, .034, .02), 'red' if k == 0 else 'black', .005)
    tube(o, [(1.98, -.80, 1.28), (1.98, -.80, 1.33)], .012, 'steel', 8); box(o, (1.97, -.80, 1.36), (.05, .16, .06), 'black', .012)
    # the two helm seats on their pedestals, a chart locker to port, the inside of the windscreen's coaming
    for y in (-.42, .44):
        lathe(o, [(0, .15), (.02, .15), (.03, .055), (.40, .055), (.42, .13), (.44, .13)], 'alu', (.96, y, SOLE), seg=22); box(o, (.98, y, SOLE + .535), (.46, .48, .12), 'vinyl', .050, 5); box(o, (.72, y, SOLE + .86), (.11, .46, .58), 'vinyl', .050, 5, Matrix.Rotation(rad(-8), 3, 'Y')); box(o, (.665, y, SOLE + 1.24), (.10, .28, .18), 'vinyl', .045, 4)
        for e in (-.245, .245): tube(o, bend([(.76, y + e, SOLE + .60), (.76, y + e, SOLE + .80), (1.10, y + e, SOLE + .80)], .05), .018, 'black', 8)
        for e in (-.10, 0, .10): box(o, (.785, y + e, SOLE + .86), (.012, .004, .44), 'orange', .001, 1, Matrix.Rotation(rad(-8), 3, 'Y'))
    box(o, (1.94, .55, SOLE + .33), (.52, .66, .66), 'gel', .04, 4); box(o, (1.94, .55, SOLE + .675), (.54, .68, .03), 'deck', .012); box(o, (1.672, .55, SOLE + .36), (.012, .50, .44), 'panel', .012); box(o, (1.660, .74, SOLE + .44), (.02, .03, .09), 'steel', .005); box(o, (1.55, -.42, SOLE + .10), (.30, .60, .05), 'deck', .014, 3, Matrix.Rotation(rad(-22), 3, 'Y'))
def screen_pts(k, n, h):
    """the wrap-round windscreen: along it k 0..n from port aft, round the front, to starboard aft; h 0 foot .. 1 head"""
    t = -1 + 2 * k / n; a = abs(t); w = side(1.6, 1).y - .13; y = w * math.copysign(min(1, a / .62) ** .92 if a < .62 else 1, t) * (1 - .07 * h); x = 2.42 - .36 * min(1, a / .62) ** 3 - (max(0, a - .62) / .38) * 1.15; r = .62 * h * (1 if a < .62 else lerp(1, .35, (a - .62) / .38)); return Vector((x - r, -y, lerp(sheer(max(.9, x)) + .075, 1.86, h)))
def windscreen(o, g):
    n = 36; posts = (0, 6, 13, 23, 30, 36)
    tube(o, [screen_pts(k, n, 0) for k in range(n + 1)], .020, 'black', 8); tube(o, [screen_pts(k, n, 1) for k in range(n + 1)], .017, 'steel', 9)
    for k in posts: tube(o, [screen_pts(k, n, h) for h in (0, .5, 1)], .014, 'steel', 8)
    loft(g, [[screen_pts(k, n, h) for k in range(n + 1)] for h in (0, .5, 1)], 'glass')
    for k in (15, 21): a = screen_pts(k, n, .03); b = screen_pts(k + 3, n, .78); d = Vector((.018, 0, .012)); tube(o, [a + d, b + d], .005, 'black', 5); tube(o, [a.lerp(b, .35) + d * .8, b.lerp(screen_pts(k + 3, n, 1), .4) + d * .8], .008, 'rubber', 5); lathe(o, [(0, .020), (.03, .016), (.035, 0)], 'black', a, (.7, 0, .7), 10)
    # the coaming the screen stands on
    rows = [[screen_pts(k, n, 0) + Vector((.05 * math.cos(0) if 8 < k < 28 else 0, 0, -.10)), screen_pts(k, n, 0) + Vector((0, 0, -.005))] for k in range(n + 1)]; loft(o, rows, 'white')
def hood(o):
    # the white hood over the helm: stretched on three bows from the windscreen's head to the cabin, open at the sides
    n = 20; X = [(FWD + .02, 2.20, 1.03), (.55, 2.235, 1.05), (1.05, 2.21, 1.05), (1.45, 2.10, 1.03), (1.72, 1.965, 1.00), (1.83, 1.875, .97)]
    def arc(x, z, w, k, dz=0): t = math.pi * k / n; c = math.cos(t); return Vector((x - .30 * (abs(c) ** 5) * (x > 1.4) * (x - 1.4) / .43, w * math.copysign(abs(c) ** .42, c), lerp(1.80, z, math.sin(t) ** .40) + dz))
    rows = []
    for i in range(len(X) - 1):
        for j in range(3): u = j / 3; q = [lerp(X[i][m], X[i + 1][m], u) for m in range(3)]; rows.append([arc(q[0], q[1] - .012 * math.sin(math.pi * u), q[2], k) for k in range(n + 1)])
    rows.append([arc(*X[-1], k) for k in range(n + 1)]); loft(o, rows, 'hood'); loft(o, [[p + Vector((0, 0, -.012)) for p in r] for r in rows], 'hood')
    for e in (0, -1): tube(o, rows[e], .010, 'hood', 6)
    for i in (1, 2, 3): pts = [arc(X[i][0], X[i][1], X[i][2] - .030, k, -.026) for k in range(n + 1)]; tube(o, [Vector((pts[0].x + .05, pts[0].y, sheer(pts[0].x) + .04))] + pts + [Vector((pts[-1].x + .05, pts[-1].y, sheer(pts[-1].x) + .04))], .013, 'steel', 8)
    for sg in (1, -1): text(o, 'AMBULANZA', (.62, sg * .32, 2.242 - .01), (0, -sg, 0) if 0 else (0, 1, 0), (-1, 0, 0), .001, 'orange') if False else None
    for y in (-.42, .42): box(o, (1.1, y, 2.120), (.20, .10, .025), 'lamp_w', .008)
def roof_gear(o):
    # light bar over the front, the radar on its post, aerials, horn, search light, the siren's loudspeaker
    z = ROOF + .06; box(o, (-.30, 0, z + .03), (.20, 1.24, .035), 'black', .015, 3); box(o, (-.30, 0, z + .085), (.12, .30, .08), 'white', .02, 3)
    for y in (-.45, .45): tube(o, [(-.30, y, ROOF - .02), (-.30, y, z + .03)], .018, 'black', 8)
    for sg in (1, -1): lathe(o, [(0, .070), (.012, .072), (.02, .060)], 'black', (-2.66, sg * .72, ROOF - .025), seg=18)
    lathe(o, [(0, .10), (.02, .10), (.04, .055), (.20, .050), (.22, .085), (.25, .085)], 'white', (-2.22, 0, ROOF - .01), seg=22); lathe(o, [(0, 0), (0, .20), (.02, .235), (.10, .235), (.14, .20), (.155, .10), (.158, 0)], 'white', (-2.22, 0, ROOF + .24), seg=30); lathe(o, [(.052, .2365), (.064, .2365)], 'orange', (-2.22, 0, ROOF + .24), seg=30)
    for x, y, l in ((-2.55, -.35, .30), (-2.55, .35, .24)): lathe(o, [(0, .024), (.05, .018), (.07, .008)], 'black', (x, y, ROOF - .01), seg=12); tube(o, [(x, y, ROOF), (x - .02, y, ROOF + l)], .005, 'white', 6)
    lathe(o, [(0, .02), (.05, .02)], 'steel', (-.02, -.72, ROOF - .02), seg=12); lathe(o, [(-.10, 0), (-.09, .05), (0, .075), (.05, .078), (.05, .070, 'steel'), (.01, .05, 'steel'), (0, 0, 'lamp_w')], 'black', (0, -.72, ROOF + .10), (1, 0, -.05), 22)
    for sg in (1, -1): lathe(o, [(-.12, .02), (-.05, .026), (.02, .036), (.08, .066), (.082, .060, 'black'), (.02, .02, 'black'), (.02, 0, 'black')], 'white', (-.60, sg * .30, ROOF + .055), (1, 0, 0), 18)
    # side lights on the hood's bows, a stern light
    for sg, m in ((1, 'navr'), (-1, 'navg')): box(o, (FWD + .03, sg * 1.085, 1.96), (.09, .03, .06), 'black', .010); box(o, (FWD + .045, sg * 1.103, 1.96), (.06, .012, .04), m, .005)
def livery(o):
    for sg in (1, -1):
        wrap = lambda p, sg=sg: on_side(p, sg, .006); z = sheer(-1.0) - .245
        text(o, 'AMBULANZA', (-.75, 0, z), (-sg, 0, 0), (0, 0, 1), .165, 'white', 1.75, wrap=wrap, bold=.02)
        for k in range(9):      # leaning bars towards the bow
            x = 1.85 + .17 * k; q = [(x, .10), (x + .085, .10), (x + .115, .19), (x + .03, .19)]; o.add([wrap(Vector((a, 0, sheer(a) - .345 + b))) for a, b in q], [(0, 1, 2, 3)], 'white')
        text(o, 'VE 0118', (2.55, 0, sheer(2.55) - .56), (-sg, 0, 0), (0, 0, 1), .095, 'dark', 1.1, wrap=wrap)
        # blue flashers let into the bow
        q = on_side(Vector((3.75, 0, sheer(3.75) - .235)), sg, .0); d = Vector((.35, sg, 0)).normalized(); lathe(o, [(0, .050, 'steel'), (.014, .048, 'steel'), (.018, .038, 'steel')], 'steel', q, d, 18)
def flashers(o, on):
    """the blue lamps in two groups that take turns: [on] 0 or 1; the same shapes serve dark (lens) and lit"""
    m = 'lamp' if on is not None else 'lens'; z = ROOF + .06
    for i, y in enumerate((-.50, -.26, .26, .50)):
        if on is None or i % 2 == on:
            box(o, (-.30, y, z + .090), (.150, .215, .088), m, .035, 4)
    for i, sg in enumerate((1, -1)):
        if on is None or i == on: lathe(o, [(.012, .062), (.07, .060), (.10, .046), (.115, .022), (.118, 0)], m, (-2.66, sg * .72, ROOF - .025), seg=18)
        if on is None or i != on: q = on_side(Vector((3.75, 0, sheer(3.75) - .235)), sg, .0); d = Vector((.35, sg, 0)).normalized(); lathe(o, [(.014, .038), (.030, .030), (.036, 0)], m, q, d, 16)
def panes(g):
    for sg in (1, -1):
        for a, b in WIN:
            for z0, z1, m in ((WZ0 + .01, FR, 'frost'), (FR, WZ1 - .01, 'glass')): g.add([(x, sg * (wall(z) - .020), z) for x, z in ((a + .01, z0), (b - .01, z0), (b - .01, z1), (a + .01, z1))], [(0, 1, 2, 3)], m)
def door_glass(g):
    w = DOOR - .012; a, b, c, d = -w + .10, -.10, 1.28, 1.88; f = lerp(c, d, .75)
    for z0, z1, m in ((c, f, 'frost'), (f, d, 'glass')): g.add([(0, a, z0), (0, b, z0), (0, b, z1), (0, a, z1)], [(0, 1, 2, 3)], m)
def wheel(o):
    """the steering wheel about the origin, its axis +x (towards the driver it is -x)"""
    tube(o, [(0, .19 * math.cos(tau * k / 40), .19 * math.sin(tau * k / 40)) for k in range(40)], .0145, 'black', 10, True); lathe(o, [(-.030, 0), (-.028, .040), (-.010, .050), (.03, .042), (.05, .022)], 'black', (0, 0, 0), (1, 0, 0), 22); lathe(o, [(.028, .022), (.031, .018), (.031, 0)], 'orange', (0, 0, 0), (-1, 0, 0), 18)
    for k in range(3): a = rad(90 + 120 * k); d = Vector((0, math.cos(a), math.sin(a))); t = Vector((0, -d.z, d.y)); loft(o, [[d * r + t * w * s + Vector((x, 0, 0)) for s in (-1, 1)] for r, w, x in ((.040, .020, .004), (.10, .014, .010), (.185, .012, 0))], 'steel'); loft(o, [[d * r + t * w * s + Vector((x + .005, 0, 0)) for s in (-1, 1)] for r, w, x in ((.040, .020, .004), (.10, .014, .010), (.185, .012, 0))], 'steel')
# ------------------------------------------------------------------ the stretcher: its middle at the handles' height, the feet towards +x
def stretcher(o):
    G = .24; L = .97
    for y in (-G, G):
        tube(o, [(-1.02, y, 0), (1.02, y, 0)], .016, 'alu', 12)
        for e in (-1, 1): lathe(o, [(.98, .017), (.985, .0205), (1.21, .0195), (1.225, .015), (1.225, 0)], 'rubber', (0, y, 0), (e, 0, 0), 16); [lathe(o, [(1.02 + .03 * k, .0203), (1.028 + .03 * k, .0225), (1.036 + .03 * k, .0203)], 'rubber', (0, y, 0), (e, 0, 0), 14) for k in range(6)]
        # the folding side rails
        tube(o, bend([(-.42, y * 1.10, .01), (-.42, y * 1.10, .24), (.42, y * 1.10, .24), (.42, y * 1.10, .01)], .06), .010, 'alu', 8)
        for x in (-.21, 0, .21): tube(o, [(x, y * 1.10, .02), (x, y * 1.10, .24)], .007, 'alu', 7)
    for x in (-.93, -.45, .05, .5, .93): tube(o, [(x, -G, -.004), (x, G, -.004)], .011, 'alu', 8)
    for x in (-.80, .80):       # the feet and their little wheels
        for y in (-.20, .20): tube(o, [(x, y * 1.15, -.01), (x + .02, y, -.13)], .011, 'alu', 8); lathe(o, [(-.012, 0), (-.012, .034), (-.008, .038), (.008, .038), (.012, .034), (.012, 0)], 'rubber', (x + .02, y, -.158), (0, 1, 0), 18); lathe(o, [(-.0125, 0), (-.0125, .016), (.0125, .016), (.0125, 0)], 'alu', (x + .02, y, -.158), (0, 1, 0), 12)
        tube(o, [(x + .01, -.215, -.07), (x + .01, .215, -.07)], .007, 'alu', 7)
    # the mattress in three pads, the head end raised a hand's breadth, a folded blanket at the feet
    H = Matrix.Rotation(rad(9), 3, 'Y'); box(o, (-.68, 0, .088), (.60, .47, .065), 'matt', .028, 5, H); box(o, (-.12, 0, .052), (.52, .47, .065), 'matt', .028, 5); box(o, (.55, 0, .052), (.80, .47, .065), 'matt', .028, 5); box(o, (-.84, 0, .150), (.24, .38, .055), 'sheet', .026, 5, H)
def straps(o):          # over the empty mattress; with a patient they go over him
    for x in (-.40, .10, .62):
        loft(o, [[Vector((x + e, y, z)) for e in (-.024, .024)] for y, z in ((-.255, -.005), (-.250, .070), (-.225, .092), (0, .096), (.225, .092), (.250, .070), (.255, -.005))], 'strap'); box(o, (x, .05, .100), (.060, .055, .014), 'red', .005)
def straps_on(o):
    for x, h in ((-.38, .23), (.10, .22), (.60, .20)):
        q = [(-.255, -.005), (-.262, .10)] + [(-.235 * math.cos(math.pi * k / 10), .10 + h * math.sin(math.pi * k / 10) ** .7) for k in range(1, 10)] + [(.262, .10), (.255, -.005)]; loft(o, [[Vector((x + e, y, z)) for e in (-.024, .024)] for y, z in q], 'strap'); box(o, (x, .04, .10 + h + .004), (.060, .055, .014), 'red', .005)
    # the blanket over the legs, with its folds
    rows = []
    for i in range(15):
        x = lerp(.02, .93, i / 14); r = []
        for k in range(17): a = math.pi * k / 16; h = lerp(.20, .14, i / 14) + .035 * math.exp(-((x - .88) / .06) ** 2); r.append(Vector((x + .008 * math.sin(k * 1.7), -.268 * math.cos(a), .085 + (h + .012 * math.sin(3 * a + i * .8) + .010 * math.sin(i * 1.3 + k)) * math.sin(a) ** .62)))
        rows.append(r)
    loft(o, rows, 'sheet')
def chair(o):
    """a bar's straw-seated chair, where a patient waits: the seat .45 over the ground, looking to +x"""
    for y in (-.18, .18): tube(o, [(.18, y, 0), (.18, y * .98, .45)], .017, 'wood', 10); tube(o, [(-.21, y, 0), (-.18, y * .95, .45), (-.23, y * .92, .86)], .017, 'wood', 10); [tube(o, [(.18, y, z), (-.195, y * .97, z)], .010, 'wood', 8) for z in (.16, .27)]
    for z in (.20, .32): tube(o, [(.18, -.18, z), (.18, .18, z)], .010, 'wood', 8)
    box(o, (0, 0, .437), (.40, .39, .030), 'straw', .014, 3)
    for z in (.60, .72, .82): loft(o, [[Vector((-.190 - .115 * (z - .45) - .025 * math.cos(y / .18 * 1.4) + e, y, z + d)) for y in (-.17, -.08, 0, .08, .17)] for e, d in ((0, -.028), (0, .028), (-.012, .028), (-.012, -.028), (0, -.028))], 'wood')
# ------------------------------------------------------------------ what the upgrades add
def eng(k):
    o = Obj('amb_engine%d' % k)
    twin = k >= 3; m = {0: 'black', 1: 'black', 2: 'white', 3: 'black', 4: 'white', 5: 'orange'}[k]
    for y in ((-.36, .36) if twin else (0,)): drive(o, y, m)
    if k in (1, 2, 4, 5):        # trim tabs, then bigger exhausts and a louvred air intake on the hatch
        for sg in (1, -1): box(o, (-HL - .13, sg * .86, -.10), (.26, .30, .012), 'steel', .005, 2, Matrix.Rotation(rad(-5), 3, 'Y')); tube(o, [(-HL, sg * .86, .10), (-HL - .16, sg * .86, -.09)], .014, 'black', 8)
    if k >= 2:
        for sg in (1, -1): lathe(o, [(0, .078), (.09, .076), (.09, .062), (.01, .060, 'black'), (.01, 0, 'black')], 'steel', (-HL - .002, sg * .78, .33), (-1, 0, 0), 22)
    if k >= 3:
        box(o, (-3.95, 0, SOLE + .030), (.60, .34, .034), 'black', .012); [box(o, (-4.17 + .088 * j, 0, SOLE + .052), (.05, .30, .010), 'alu', .003, 2, Matrix.Rotation(rad(25), 3, 'Y')) for j in range(6)]
    if k == 5:
        for y in (-.36, .36): lathe(o, [(0, .10), (.03, .10), (.03, 0)], 'orange', (-HL - .055, y, .14), (-1, 0, 0), 20)
    return o
def monitor(o, c, w, h, big):
    """a patient monitor: screen, traces, knob, handle"""
    c = Vector(c); T = Matrix.Rotation(rad(-90), 3, 'Z') @ Matrix.Rotation(rad(-8), 3, 'Y'); f = T @ Vector((1, 0, 0)); r = T @ Vector((0, 1, 0)); u = T @ Vector((0, 0, 1)); box(o, c, (.13, w, h), 'panel', .022, 4, T); q = c + f * .067; box(o, q, (.006, w * .86, h * .72), 'black', .004, 2, T); box(o, q + f * .004, (.004, w * .80, h * .64), 'screen', .003, 2, T)
    p = q + f * .0075; rows = ('trace', 'trace2', 'trace3') if big else ('trace',)
    for j, m in enumerate(rows):
        pts = []; z = h * (.18 - .19 * j if big else 0)
        for k in range(49):
            x = k / 48; s = (x * 3) % 1; y = (.35 * math.exp(-((s - .5) / .025) ** 2) - .1 * math.exp(-((s - .56) / .02) ** 2) + .1 * math.exp(-((s - .75) / .06) ** 2)) if j == 0 else (.14 * math.exp(-((s - .45) / .13) ** 2) if j == 1 else .06 * math.sin(tau * x * 1.5)); pts.append(p + r * (w * (.36 - .56 * x)) + u * (z + y * h * .45))
        tube(o, pts, .0016, m, 4)
        text(o, ('88', '97', '16')[j] if big else '88', p + r * (-w * .30) + u * (z + .01), r, u, h * .15, m)
    tube(o, bend([c + r * w * .32 + u * h * .48, c + r * w * .32 + u * (h * .48 + .05), c - r * w * .32 + u * (h * .48 + .05), c - r * w * .32 + u * h * .48], .03), .009, 'black', 8)
def med(k):
    o = Obj('amb_med%d' % k); z = 1.25
    if k == 0: monitor(o, (-1.95, .84, z + .11), .22, .19, False)
    if k == 1:          # the defibrillator with its paddles
        c = (-1.55, .84, z + .10); box(o, c, (.30, .20, .20), 'yellow', .030, 4); box(o, (-1.55, .735, z + .12), (.15, .012, .09), 'screen', .006); [lathe(o, [(0, .016), (.012, .015), (.013, 0)], m, (-1.43, .738, z + .06 + .05 * i), (0, -1, 0), 14) for i, m in enumerate(('green', 'red'))]
        for x in (-.09, .09): box(o, (-1.55 + x, .84, z + .225), (.075, .12, .035), 'black', .012); tube(o, bend([(-1.55 + x, .80, z + .24), (-1.55 + x, .80, z + .28), (-1.55 + x, .88, z + .28), (-1.55 + x, .88, z + .24)], .015), .011, 'black', 7)
        tube(o, [(-1.68, .76, z + .12), (-1.72, .70, z + .06), (-1.66, .66, z - .02), (-1.60, .70, z + .02)], .006, 'black', 6)
    if k == 2: monitor(o, (-1.98, .84, z + .17), .36, .29, True); [tube(o, [(-1.98 + .05 * j, .76, z + .07), (-2.02 + .05 * j, .60, z - .02), (-1.92 + .05 * j, .44, z - .14), (-1.72 + .04 * j, .30, z - .17)], .0035, m, 5) for j, m in enumerate(('green', 'red', 'white'))]
    if k == 3:          # the ventilator: a box with dials, the corrugated hose
        box(o, (-1.10, .85, z + .13), (.27, .22, .26), 'gel', .028, 4); box(o, (-1.10, .735, z + .18), (.17, .012, .09), 'screen', .006); tube(o, [(-1.17 + .0045 * j, .727, z + .17 + .022 * math.sin(j * .55)) for j in range(30)], .0014, 'trace3', 4)
        for i in range(3): lathe(o, [(0, .019), (.016, .017), (.018, 0)], 'blue', (-1.17 + .07 * i, .738, z + .07), (0, -1, 0), 16)
        a = [Vector((-1.21, .74, z + .03)), Vector((-1.32, .62, z + .02)), Vector((-1.62, .52, z + .06)), Vector((-1.82, .46, z + .02)), Vector((-1.98, .40, z - .06))]; pts = []
        for i in range(4): pts += [a[i].lerp(a[i + 1], j / 22) for j in range(22)]
        for _ in range(12): pts = [pts[0]] + [(pts[i - 1] + pts[i + 1]) / 2 for i in range(1, len(pts) - 1)] + [pts[-1]]
        tube(o, pts, lambda t: .0125 + .0025 * (round(t * 87) % 2), 'frost', 9); lathe(o, [(0, .012), (.02, .016), (.03, .040), (.055, .046), (.06, .040)], 'frost', pts[-1], (-.6, -.3, -.5), 16)
    if k == 4:          # the infusion pumps on the pole, the open drug case
        tube(o, [(-.72, .66, z), (-.72, .66, 1.98)], .012, 'steel', 9)
        for i in range(3): q = 1.40 + .15 * i; box(o, (-.72, .60, q), (.20, .11, .125), 'gel', .015, 3); box(o, (-.75, .540, q + .015), (.10, .008, .04), 'screen', .003); box(o, (-.66, .540, q - .02), (.03, .008, .03), 'green', .003); tube(o, [(-.62, .56, q), (-.60, .50, q - .06), (-.9, .42, 1.22), (-1.4, .36, 1.10)], .0030, 'frost', 5)
        box(o, (-.36, .84, z + .06), (.34, .24, .12), 'orange', .02, 3); box(o, (-.36, .955, z + .21), (.34, .03, .22), 'orange', .012, 3)
        for i in range(8): lathe(o, [(0, .011), (.035, .011), (.042, .006), (.05, .007), (.052, 0)], ('white', 'blue', 'green', 'red')[i % 4], (-.49 + .037 * i, .80 + .06 * (i % 2), z + .115), seg=10)
    if k == 5:          # the chest compression machine in its cradle, the ultrasound, the big case
        c = Vector((-1.35, RAIL_Y, 1.79)); 
        for s in (-1, 1): tube(o, bend([c + Vector((0, s * .23, -.26)), c + Vector((0, s * .25, -.04)), c + Vector((0, 0, .10))], .12, 8), .024, 'black', 12)
        box(o, c + Vector((0, 0, .06)), (.20, .19, .17), 'gel', .045, 5); lathe(o, [(0, .035), (.12, .035), (.13, .055), (.15, .055), (.155, 0)], 'black', c + Vector((0, 0, -.02)), (0, 0, -1), 18); box(o, c + Vector((.102, 0, .07)), (.010, .10, .06), 'green', .004)
        for s in (-1, 1): tube(o, [c + Vector((0, s * .10, .14)), c + Vector((0, s * .10, .33))], .008, 'steel', 7)
        box(o, (-.36, -.90, 1.28), (.05, .28, .24), 'panel', .015, 3, Matrix.Rotation(rad(-90), 3, 'Z')); box(o, (-.36, -.872, 1.29), (.22, .006, .17), 'screen', .003)
    return o
def susp(k):
    o = Obj('amb_susp%d' % k)
    if k == 1:          # springs and dampers between the plinth and the rails
        for x in (-2.01, -.69):
            for y in (-.13, .13):
                c = Vector((x, RAIL_Y + y, SOLE + .395)); pts = [c + Vector((.030 * math.cos(j * .62), .030 * math.sin(j * .62), .058 * j / 48)) for j in range(49)]; tube(o, pts, .0055, 'orange', 6); lathe(o, [(0, .014), (.055, .014)], 'steel', c, seg=10)
        for sg in (-1, 1): tube(o, [(LOCK_X - .5, RAIL_Y + sg * .243, SOLE + .33), (LOCK_X - .16, RAIL_Y + sg * .243, SOLE + .455)], .016, 'orange', 10); tube(o, [(LOCK_X + .5, RAIL_Y + sg * .243, SOLE + .33), (LOCK_X + .16, RAIL_Y + sg * .243, SOLE + .455)], .016, 'orange', 10)
    if k == 2:          # fat pneumatic fenders slung along both sides
        for sg in (1, -1):
            for x in (-2.60, -1.25, .10, 1.40):
                q = side(x, z_at(x, .52)); c = Vector((x, sg * (q.y + .105), .50)); lathe(o, [(-.30, 0), (-.295, .035), (-.25, .040), (-.23, .080), (-.18, .102), (.18, .102), (.23, .080), (.25, .040), (.295, .035), (.30, 0)], 'white', c, (1, 0, .0), 22); [lathe(o, [(e - .03, .1025), (e + .03, .1025)], 'orange', c, (1, 0, 0), 22) for e in (-.11, .11)]
                for e in (-.27, .27): tube(o, [c + Vector((e, 0, .03)), Vector((x + e * .8, sg * (side(x, 1).y + .02), sheer(x) + .02)), Vector((x + e * .8, sg * (side(x, 1).y - .06), sheer(x) + .05))], .008, 'strap', 6)
    if k == 3:          # deeper spray strakes along the vee, a stainless stem band
        for sg in (1, -1):
            for f in (.45, .78):
                rows = []
                for j in range(26): x = lerp(-4.8, 3.6, j / 25); cy, cz = chine(x); kz = keel(x); y = cy * f; z = lerp(kz, cz, f ** 1.1); w = .045 * min(1, (3.75 - x) * 1.2); rows.append([Vector((x + rake(x, z), sg * (y - w), z - .012)), Vector((x + rake(x, z), sg * (y + w), z - .030)), Vector((x + rake(x, z), sg * (y + w), z + .012))])
                loft(o, rows, 'white')
            rows = [];
            for j in range(30): x = lerp(-4.85, 4.5, j / 29); a = side(x, z_at(x, .10)); b = side(x, z_at(x, .165)); rows.append([Vector((p.x, sg * (p.y + .005), p.z)) for p in (a, b)])
            loft(o, rows, 'white')
        tube(o, [(4.86 + rake(4.86, z) + .015, 0, z) for z in [lerp(keel(4.86) + .02, sheer(4.86), j / 8) for j in range(9)]], .022, 'steel', 8)
    if k == 4:          # shock-absorbing seats: bellows, side bolsters, harnesses
        for y in (-.42, .44):
            lathe(o, [(.06 + .032 * j, .125 if j % 2 else .092) for j in range(11)], 'rubber', (.96, y, SOLE), seg=22); box(o, (.96, y, SOLE + .425), (.36, .36, .05), 'orange', .014, 3)
            for e in (-.215, .215): box(o, (.775, y + e, SOLE + .92), (.16, .075, .40), 'vinyl', .034, 4, Matrix.Rotation(rad(-8), 3, 'Y')); tube(o, [(.79, y + e * .55, SOLE + 1.14), (.81, y + e * .50, SOLE + .90), (.88, y + e * .35, SOLE + .64)], .014, 'orange', 6)
        for x in (-1.95, -.62): [box(o, (x + e, -.96, SOLE + .82), (.06, .13, .42), 'vinyl', .026, 4) for e in (-.22, .22)]
    if k == 5:          # the rescue hull's collar: a fat orange tube round the bow and the sides, segmented
        for sg in (1, -1):
            for x0, x1 in ((GX1 + .06, 4.80),):
                n = max(3, int((x1 - x0) / .16)); pts = []
                for j in range(n + 1): x = lerp(x0, x1, j / n); q = side(min(x, 4.86), z_at(x, sheer(x) - .06)); pts.append(Vector((q.x + .03 * (x > 4.6), sg * (q.y + .055), q.z)))
                tube(o, pts, .098, 'orange', 14); tube(o, [p + Vector((0, sg * .088, 0)) for p in pts], .020, 'rubber', 6)
                for j in range(4, n, 6): d = (pts[min(n, j + 1)] - pts[j - 1]).normalized(); lathe(o, [(-.035, .0995), (.035, .0995)], 'dark', pts[j], d, 18)
    return o

ALL = {}
def make(name, fs, bevel=0, **k):
    o = Obj(name)
    for f in fs: f(o)
    ALL[name] = o.build(bevel, **k)
gl = Obj('amb_glass'); hl = Obj('amb_hull')
for f in (hull, trim, decks, stern, cabin, inside, helm, hood, roof_gear, livery, lambda o: flashers(o, None)): f(hl)
windscreen(hl, gl); panes(gl); ALL['amb_hull'] = hl.build(); ALL['amb_glass'] = gl.build()
make('amb_door', [door_leaf]); make('amb_doorglass', [door_glass]); make('amb_wheel', [wheel]); make('amb_stretcher', [stretcher]); make('amb_straps', [straps]); make('amb_strapson', [straps_on]); make('amb_chair', [chair])
make('amb_lampa', [lambda o: flashers(o, 0)]); make('amb_lampb', [lambda o: flashers(o, 1)])
for k in range(6): ALL['amb_engine%d' % k] = eng(k).build(); ALL['amb_med%d' % k] = med(k).build()
for k in range(1, 6): ALL['amb_susp%d' % k] = susp(k).build()
for o in ALL.values(): print(o.name, sum(len(p.vertices) - 2 for p in o.data.polygons), 'triangles', [round(v, 2) for v in o.dimensions])

# ------------------------------------------------------------------ pictures of it
def dup(o, M, coll=S.collection):
    q = o.copy(); coll.objects.link(q); q.matrix_world = M; return q
def assemble(eng_, med_, susp_, doors=0.0, loaded=False):
    """the boat as the game puts it together; returns what to hide again"""
    show = {'amb_hull', 'amb_glass', 'amb_engine%d' % eng_} | {'amb_med%d' % k for k in range(med_ + 1) if not (k == 0 and med_ >= 2)} | {'amb_susp%d' % k for k in range(1, susp_ + 1) if not (k == 2 and susp_ >= 5)}
    for n, o in ALL.items(): o.hide_render = n not in show; o.matrix_world = Matrix()
    x = []
    for sg in (1, -1):
        M = Matrix.Translation((AFT - .03, sg * DOOR, 0)) @ Matrix.Scale(sg, 4, (0, 1, 0)) @ Matrix.Rotation(-rad(172) * doors, 4, 'Z'); x += [dup(ALL['amb_door'], M), dup(ALL['amb_doorglass'], M)]
    x.append(dup(ALL['amb_stretcher'], Matrix.Translation((LOCK_X, RAIL_Y, LOCK_Z)))); x.append(dup(ALL['amb_strapson' if loaded else 'amb_straps'], Matrix.Translation((LOCK_X, RAIL_Y, LOCK_Z))))
    d = Vector((.86, 0, -.50)).normalized(); x.append(dup(ALL['amb_wheel'], Matrix.Translation((1.48, -.42, 1.26)) @ d.to_track_quat('X', 'Z').to_matrix().to_4x4()))
    for q in x: q.hide_render = False
    return x
def studio():
    w = bpy.data.worlds.new('w'); S.world = w; w.use_nodes = True; bg = w.node_tree.nodes['Background']; bg.inputs[0].default_value = (.62, .74, .90, 1); bg.inputs[1].default_value = .9
    for rot, e, c, an in (((.75, .15, .7), 3.2, (1, .94, .85), .05), ((1.0, 0, -2.4), 1.2, (.8, .9, 1), .4)): l = bpy.data.lights.new('s', 'SUN'); l.energy = e; l.color = c; l.angle = an; q = bpy.data.objects.new('s', l); q.rotation_euler = rot; S.collection.objects.link(q)
    g = bpy.data.meshes.new('water'); g.from_pydata([(-60, -60, -.02), (60, -60, -.02), (60, 60, -.02), (-60, 60, -.02)], [], [(0, 1, 2, 3)]); go = bpy.data.objects.new('water', g); S.collection.objects.link(go); gm = bpy.data.materials.new('w'); gm.use_nodes = True; b = gm.node_tree.nodes['Principled BSDF']; b.inputs['Base Color'].default_value = (.05, .12, .11, 1); b.inputs['Roughness'].default_value = .18; g.materials.append(gm)
    cam = bpy.data.cameras.new('c'); cam.clip_start = .03; co = bpy.data.objects.new('c', cam); S.collection.objects.link(co); S.camera = co; S.render.engine = 'CYCLES'; S.cycles.samples = 40; S.cycles.use_denoising = True; S.view_settings.view_transform = 'AgX'; S.render.resolution_x = 1100; S.render.resolution_y = 640
    def shot(name, loc, at, lens=40): co.location = loc; co.rotation_euler = (Vector(loc) - Vector(at)).to_track_quat('Z', 'Y').to_euler(); cam.lens = lens; S.render.filepath = f'{OUT}/{name}.png'; bpy.ops.render.render(write_still=True)
    return shot, go
if 'render' in sys.argv:
    shot, water = studio(); x = assemble(0, 0, 0)
    shot('v_side', (0, 17, 2.2), (0, 0, .9), 52); shot('v_bow', (9, 6.5, 3.2), (.6, 0, .8), 50); shot('v_stern', (-9.5, -5.5, 3.4), (-.8, 0, .8), 50); shot('v_top', (-3, -5, 9), (0, 0, .5), 40); shot('v_helm', (.92, -.36, 1.74), (2.2, -.40, 1.28), 17); shot('v_helmout', (4.6, -4.6, 2.6), (1.0, -.2, 1.4), 60)
    for q in x: bpy.data.objects.remove(q)
    x = assemble(5, 5, 5, 1.0); shot('v_open', (-7.2, 1.2, 2.3), (-2.2, 0, 1.1), 45); shot('v_in', (-2.80, -.45, 1.85), (-.9, .30, 1.10), 17); shot('v_in2', (-.05, .15, 1.95), (-2.6, -.25, 1.0), 17); shot('v_full', (8, -7.5, 3.0), (0, 0, .8), 48)
    for q in x: bpy.data.objects.remove(q)
    for o in ALL.values(): o.hide_render = True
    water.hide_render = False; water.location.z = -.18; ALL['amb_stretcher'].hide_render = ALL['amb_strapson'].hide_render = ALL['amb_chair'].hide_render = False; ALL['amb_chair'].location = (.2, 1.1, -.2); shot('v_stretcher', (1.9, -2.0, 1.2), (0, .1, .05), 42)

if 'card' in sys.argv:       # the Lavori page's picture, framed as tools/blender/jobs/render_cards.py does the others
    shot, water = studio(); water.hide_render = True; x = assemble(0, 0, 0); S.render.film_transparent = True; S.render.resolution_x = 900; S.render.resolution_y = 560; S.render.image_settings.color_mode = 'RGBA'; S.cycles.samples = 96
    az, el = rad(-40), rad(14); d = Vector((math.cos(az) * math.cos(el), math.sin(az) * math.cos(el), math.sin(el))); shot('card', Vector((.05, 0, .92)) + d * 19.5, (.05, 0, .92), 70)
    from PIL import Image
    im = Image.open(OUT + '/card.png'); print('card', im.getbbox()); im.save(OUT + '/ambulanza.webp', quality=90, method=6)
    for q in x: bpy.data.objects.remove(q)

# ------------------------------------------------------------------ into the game
if 'export' in sys.argv:
    from PIL import Image
    for o in ALL.values(): o.matrix_world = Matrix(); o.hide_render = False
    for q in list(bpy.data.objects):
        if q.type == 'MESH' and q.name not in ALL: bpy.data.objects.remove(q)
    if not S.world: S.world = bpy.data.worlds.new('w')
    SZ = 2048
    bpy.ops.object.select_all(action='DESELECT'); objs = [o for o in ALL.values() if any(m.name not in FLAT for m in o.data.materials)]
    for o in objs: o.select_set(True); o.data.uv_layers.new(name='uv')
    bpy.context.view_layer.objects.active = objs[0]; bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.mesh.select_all(action='DESELECT'); bpy.ops.object.mode_set(mode='OBJECT')
    for o in objs:
        t = {i for i, m in enumerate(o.data.materials) if m.name not in FLAT}
        for p in o.data.polygons: p.select = p.material_index in t
    bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.uv.smart_project(angle_limit=rad(60), island_margin=.001, area_weight=.3); bpy.ops.uv.select_all(action='SELECT'); bpy.ops.uv.average_islands_scale(); bpy.ops.uv.pack_islands(margin=.001, rotate=True); bpy.ops.object.mode_set(mode='OBJECT')
    # the soft shadow: into the corners' colours for the paint, into the atlas for the rest
    S.render.engine = 'CYCLES'; S.cycles.use_denoising = False; S.world.light_settings.distance = .7
    near = {'amb_hull': ['amb_hull']}
    for o in ALL.values():
        ca = o.data.color_attributes.new('ao', 'BYTE_COLOR', 'CORNER'); o.data.color_attributes.active_color = ca; S.cycles.samples = 48; S.render.bake.target = 'VERTEX_COLORS'
        for q in ALL.values(): q.hide_render = q is not o
        bpy.ops.object.select_all(action='DESELECT'); o.select_set(True); bpy.context.view_layer.objects.active = o; bpy.ops.object.bake(type='AO')
    S.render.bake.target = 'IMAGE_TEXTURES'
    def bake(kind):
        im = bpy.data.images.new(kind, SZ, SZ, alpha=False); im.colorspace_settings.name = 'sRGB' if kind == 'EMIT' else 'Non-Color'; dummy = bpy.data.images.new('d', 8, 8)
        for n, m in MATS.items(): nt = m.node_tree; t = nt.nodes.get('bk') or nt.nodes.new('ShaderNodeTexImage'); t.name = 'bk'; t.image = dummy if n in FLAT else im; nt.nodes.active = t
        S.cycles.samples = 1 if kind == 'EMIT' else 24; S.render.bake.margin = 6; S.render.bake.use_clear = False
        for o in objs:
            for q in ALL.values(): q.hide_render = q is not o
            bpy.ops.object.select_all(action='DESELECT'); o.select_set(True); bpy.context.view_layer.objects.active = o; bpy.ops.object.bake(type=kind)
        im.filepath_raw = f'/tmp/_{kind}.png'; im.file_format = 'PNG'; im.save(); return Image.open(im.filepath_raw).convert('RGB')
    ao = bake('AO')
    for n, m in MATS.items():
        if n in FLAT: continue
        nt = m.node_tree; b = nt.nodes['Principled BSDF']; e = nt.nodes.new('ShaderNodeEmission'); nt.links.new(b.inputs['Base Color'].links[0].from_socket, e.inputs[0]); nt.links.new(e.outputs[0], [q for q in nt.nodes if q.type == 'OUTPUT_MATERIAL'][0].inputs[0])
    col = bake('EMIT'); a = np.asarray(ao, 'f4')[..., :1] / 255; q = np.asarray(col, 'f4') / 255 * (.45 + .55 * a ** .8); Image.fromarray((np.clip(q, 0, 1) * 255 + .5).astype('u1')).save(OUT + '/amb.jpg', quality=90)
    def mesh(o, ratio):
        c = o.copy(); c.data = o.data.copy(); S.collection.objects.link(c)
        if ratio < 1: d = c.modifiers.new('d', 'DECIMATE'); d.ratio = ratio; d.use_collapse_triangulate = True
        me = bpy.data.meshes.new_from_object(c.evaluated_get(bpy.context.evaluated_depsgraph_get())); me.calc_loop_triangles(); n = len(me.loop_triangles); out = np.zeros((n * 3, 12), 'f4'); li = np.zeros(n * 3, 'i4'); me.loop_triangles.foreach_get('loops', li); vi = np.zeros(len(me.loops), 'i4'); me.loops.foreach_get('vertex_index', vi)
        co = np.zeros(len(me.vertices) * 3, 'f4'); me.vertices.foreach_get('co', co); co = co.reshape(-1, 3); no = np.array([x.vector for x in me.corner_normals], 'f4'); mi = np.zeros(n, 'i4'); me.loop_triangles.foreach_get('material_index', mi); out[:, :3] = co[vi[li]]; out[:, 3:6] = no[li]
        if 'uv' in me.uv_layers: uv = np.zeros(len(me.loops) * 2, 'f4'); me.uv_layers['uv'].data.foreach_get('uv', uv); uv = uv.reshape(-1, 2); out[:, 6] = uv[li, 0]; out[:, 7] = 1 - uv[li, 1]
        ac = np.ones(len(me.loops) * 4, 'f4'); me.color_attributes['ao'].data.foreach_get('color', ac); shade = .42 + .58 * np.clip(ac.reshape(-1, 4)[li, 0], 0, 1) ** .8
        for i, m in enumerate(me.materials):
            k = np.repeat(mi == i, 3)
            if m.name in FLAT: code, rgb = FLAT[m.name]; out[k, 8] = code; out[k, 9:12] = np.array(rgb) * (shade[k, None] if code <= -1 else 1); out[k, 6:8] = 0
            else: out[k, 8] = 200; out[k, 9:12] = 1
        bpy.data.objects.remove(c); return out
    size = 0
    for name, o in ALL.items():
        n0 = sum(len(p.vertices) - 2 for p in o.data.polygons); top = min(1, 52000 / n0) if name == 'amb_hull' else min(1, 9000 / n0)
        for lod, k in enumerate((1, .42, .15, .05) if name not in ('amb_glass', 'amb_doorglass', 'amb_lampa', 'amb_lampb') else (1,)):
            a = mesh(o, top * k); d = zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9); open(f'{OUT}/{name}_{lod}.mesh', 'wb').write(d); size += len(d); print(name, lod, len(a) // 3, 'triangles')
    print('all', size // 1024, 'KB')
