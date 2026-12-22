#!/usr/bin/env python3
"""The fisherman's gear, modelled by hand from the proportions of real tackle (docs/jobs-sources.md): a 3 m boat rod with a
size 4000 spinning reel, a bait box with live bait, an ice box, a bucket, a landing net, a coil of line, the float.
Metres, z up. The rod lies along +x with its origin at the reel seat; the reel hangs under it (-z) with its own moving
parts at their own origins: the rotor turns about x, the handle about y, the bail about y on the rotor, the spool slides in x.
Colours, wear and the soft shadow in the corners are baked from procedural materials into one atlas (gear.png).
usage: python3 fishing_gear.py OUTDIR [render]      needs: pip install bpy"""
import bpy, bmesh, sys, math, random, struct, zlib, os
import numpy as np
from mathutils import Vector, Matrix
OUT = os.path.abspath(sys.argv[1]); os.makedirs(OUT, exist_ok=True)
RENDER = 'render' in sys.argv
bpy.ops.wm.read_factory_settings(use_empty=True)
S = bpy.context.scene; R = random.Random(4)
tau = 2 * math.pi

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
mat('carbon', (.035, .04, .05), .22, grain=.35, gscale=240, coat=.8, stretch=(.15, 1, 1)); mat('thread', (.42, .03, .03), .35, grain=.3, gscale=400, coat=.7); mat('gold', (.78, .56, .20), .25, 1, grain=.1)
mat('cork', (.62, .43, .25), .85, grain=.38, gscale=120, spots=((.25, .14, .07), .75)); mat('eva', (.045, .045, .05), .9, grain=.25, gscale=300); mat('steel', (.62, .64, .66), .22, 1, grain=.08)
mat('guide', (.10, .11, .12), .25, .6, grain=.1); mat('ceramic', (.16, .19, .24), .12, coat=.5); mat('body', (.05, .065, .09), .32, .5, wear=(.55, .56, .58), grain=.12, coat=.4); mat('spool', (.70, .56, .28), .24, 1, wear=(.85, .8, .65), grain=.06)
mat('line', (.80, .84, .72), .35, grain=.10, gscale=500); mat('knob', (.06, .06, .065), .6, grain=.2); mat('rubber', (.05, .05, .055), .8, grain=.25)
mat('icew', (.86, .87, .85), .42, grain=.05, wear=(.70, .69, .64), spots=((.60, .55, .44), .35)); mat('iceb', (.07, .24, .46), .40, grain=.10, wear=(.45, .55, .66), spots=((.16, .22, .28), .4)); mat('icein', (.90, .92, .93), .5, grain=.04)
mat('bucket', (.10, .30, .24), .5, grain=.12, wear=(.42, .55, .48), spots=((.26, .25, .18), .5)); mat('galv', (.52, .54, .55), .38, .9, grain=.25, gscale=30, spots=((.36, .24, .14), .5))
mat('bait', (.78, .80, .78), .45, grain=.05, wear=(.6, .6, .56), spots=((.35, .25, .15), .5)); mat('soil', (.055, .035, .022), .95, grain=.6, gscale=160); mat('worm', (.55, .16, .12), .28, grain=.3, gscale=180, coat=.6); mat('shrimp', (.66, .50, .40), .3, grain=.3, gscale=120, coat=.5)
mat('alu', (.60, .62, .64), .32, 1, grain=.10, wear=(.8, .8, .8)); mat('net', (.10, .24, .16), .7, grain=.3); mat('foam', (.05, .05, .05), .95, grain=.3, gscale=200)
mat('fl_red', (.86, .10, .05), .25, grain=.05, coat=.7); mat('fl_white', (.92, .92, .88), .25, grain=.04, coat=.7); mat('fl_yel', (.95, .85, .10), .3, coat=.6); mat('cord', (.75, .62, .38), .8, grain=.35, gscale=260); mat('lead', (.23, .24, .26), .55, .6, grain=.2)
mat('eye', (.01, .01, .012), .1)

mat('ice', (.72, .82, .88), .12, grain=.12, gscale=40, coat=.8); mat('eps', (.90, .91, .90), .75, grain=.05, gscale=260, spots=((.70, .72, .70), .3)); mat('inox', (.58, .60, .62), .30, .8, grain=.12, gscale=30); mat('plank', (.40, .27, .15), .7, grain=.45, gscale=30, stretch=(.06, 1, 1), spots=((.18, .12, .07), .5), wear=(.60, .46, .30))
mat('buoy', (.80, .74, .10), .45, grain=.10, wear=(.9, .88, .6), spots=((.28, .30, .16), .7)); mat('weed', (.10, .13, .05), .9, grain=.6, gscale=90); mat('lens', (.75, .90, .95), .08, coat=1); mat('case', (.055, .060, .068), .5, grain=.15, wear=(.3, .3, .32)); mat('screen', (.02, .05, .08), .1, coat=1)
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

# ---- the rod: butt, grip, reel seat, blank, five guides and the tip top. Rows of rings close enough to bend
ROD_BACK, ROD_TIP = -.42, 2.58
def blank(x): t = max(0, (x - .20) / (ROD_TIP - .20)); return .0066 * (1 - t) ** .85 + .0009
def rod():
    o = Obj('rod')
    lathe(o, [(-.42, 0), (-.42, .0125), (-.414, .0148), (-.395, .0150), (-.388, .0138)], 'rubber', seg=24)
    lathe(o, [(-.388, .0128), (-.384, .0142), (-.30, .0132), (-.20, .0126), (-.105, .0138), (-.098, .0128)], 'cork', seg=24)
    lathe(o, [(-.098, .0142, 'gold'), (-.092, .0142, 'gold'), (-.092, .0126, 'gold')], 'gold', seg=24)
    lathe(o, [(-.092, .0118), (-.070, .0118), (-.066, .0136), (-.050, .0138), (-.046, .0118), (.060, .0112), (.064, .0140), (.080, .0142), (.086, .0120)], 'eva', seg=24)
    # the seat's thread and its locking nut
    for i in range(9): lathe(o, [(.0 + .002 * i - .040, .0122), (.0 + .002 * i - .039, .0130), (.0 + .002 * i - .038, .0122)], 'guide', seg=20)
    lathe(o, [(.086, .0128), (.090, .0140), (.16, .0118), (.196, .0092), (.200, .0080)], 'cork', seg=24)
    lathe(o, [(.200, .0088, 'gold'), (.206, .0086, 'gold'), (.2061, .0070, 'gold')], 'gold', seg=20)
    xs = [.206 + (ROD_TIP - .206) * k / 46 for k in range(47)]
    lathe(o, [(x, blank(x)) for x in xs], 'carbon', seg=12)
    lathe(o, [(.215, blank(.215) + .0004), (.24, blank(.24) + .0006), (.262, blank(.262) + .0003)], 'thread', seg=14)
    lathe(o, [(1.09, blank(1.09) + .0002), (1.095, blank(1.095) + .0014), (1.14, blank(1.14) + .0012), (1.145, blank(1.145) + .0001)], 'thread', seg=14)
    for x, r, leg in ((.80, .0165, .032), (1.32, .0115, .022), (1.72, .0085, .016), (2.05, .0065, .012), (2.33, .0052, .009), (2.575, .0042, .0045)):
        z = -(blank(x) + leg)
        tube(o, circle((x, 0, z), r, 22, (1, 0, .12)), max(.0008, r * .085), 'guide', 8, True)
        tube(o, circle((x, 0, z), r * .86, 22, (1, 0, .12)), max(.0008, r * .085), 'ceramic', 8, True)
        if x < 2.5:
            for sy in (-1, 1): tube(o, [(x + .034 * r / .0165 + .006, 0, -blank(x) - .0004), (x + .010, sy * r * .30, -blank(x) - leg * .28), (x + .001, sy * r * .92, z + r * .40)], max(.0006, r * .07), 'guide', 7)
            tube(o, [(x - .030 * r / .0165 - .006, 0, -blank(x) - .0004), (x - .006, 0, -blank(x) - leg * .15), (x, 0, z + r)], max(.0006, r * .07), 'guide', 7)
            for e in (-1, 1): q = x + e * (.026 * r / .0165 + .008); w = .010 + .5 * r; lathe(o, [(q - w, blank(q - w) + .0002), (q - w * .8, blank(q) + .0011), (q + w * .8, blank(q) + .0011), (q + w, blank(q + w) + .0002)], 'thread', seg=12)
        else: tube(o, [(x - .030, 0, -blank(x) * .2), (x - .004, 0, -.001), (x, 0, z + r)], .0012, 'guide', 7)
    return o.build()
# ---- the reel. Its foot meets the seat at the origin; the spool's axis lies along x, RZ under the rod
RZ = -.076
def reel_body():
    o = Obj('reel_body')
    # the foot in the seat and the curved stem
    n = 14
    for i in range(n - 1):
        def sec(t):
            z = -.0128 + (RZ + .020 + .0128) * t; hx = (.034 * (1 - t) ** 3 + .0105 + .006 * t ** 2); hy = .0085 - .0035 * math.sin(math.pi * min(1, t * 1.1)); x0 = -.012 * t
            return [(x0 + hx * math.copysign(abs(math.cos(a)) ** .7, math.cos(a)), hy * math.copysign(abs(math.sin(a)) ** .8, math.sin(a)), z) for a in [tau * k / 20 for k in range(20)]]
        a, b = sec(i / (n - 1)), sec((i + 1) / (n - 1)); o.add(a + b, [(k, (k + 1) % 20, 20 + (k + 1) % 20, 20 + k) for k in range(20)] + ([tuple(range(20))[::-1]] if i == 0 else []), 'body')
    # the gear case: a flattened egg with a cover plate and its three screws on each side
    v = []; f = []; nu, nv = 28, 16
    for j in range(nv + 1):
        ph = math.pi * j / nv
        for k in range(nu): t = tau * k / nu; sq = lambda q, e: math.copysign(abs(q) ** e, q); v.append((-.020 + .036 * math.sin(ph) * sq(math.cos(t), .85), .0165 * sq(math.cos(ph), .55), RZ + .0275 * math.sin(ph) * sq(math.sin(t), .85)))
    for j in range(nv):
        for k in range(nu): f.append((j * nu + k, j * nu + (k + 1) % nu, (j + 1) * nu + (k + 1) % nu, (j + 1) * nu + k))
    o.add(v, f, 'body')
    for sy in (-1, 1):
        lathe(o, [(.0145, .0150), (.0185, .0150), (.0196, .0138), (.0196, .0075), (.0240, .0068), (.0240, .0040)], 'body', (-.020, 0, RZ), (0, sy, 0), 28)
        lathe(o, [(.0190, .0148, 'gold'), (.0193, .0142, 'gold')], 'gold', (-.020, 0, RZ), (0, sy, 0), 28)
        for q in range(3): t = tau * q / 3 + .5; lathe(o, [(.0194, .0016), (.0204, .0016), (.0206, .0010), (.0206, 0)], 'steel', (-.020 + .0112 * math.cos(t), 0, RZ + .0112 * math.sin(t)), (0, sy, 0), 10)
    lathe(o, [(.008, .0185), (.016, .0190), (.018, .0180), (.018, .006)], 'body', (0, 0, RZ), (1, 0, 0), 30)
    # the anti-reverse switch at the back
    rbox(o, (-.056, 0, RZ - .006), (.010, .006, .004), 'knob', .0015); return o.build()
def reel_rotor():
    """origin on the spool's axis at x .018 from the foot; turns about x"""
    o = Obj('reel_rotor'); lathe(o, [(.0, .008), (.0, .0225), (.004, .0245), (.015, .0245), (.019, .0232), (.019, .012)], 'body', seg=36)
    for s in (1, -1):       # the two arms reaching forward round the spool
        for i in range(9):
            def sec(t): x = .002 + .046 * t; z = s * (.0250 + .0062 * math.sin(math.pi * min(1, t * .75))); wy = .0095 * (1 - .45 * t); return [(x, -wy, z), (x, -wy * .8, z + s * .0042), (x, 0, z + s * .0058), (x, wy * .8, z + s * .0042), (x, wy, z), (x, 0, z - s * .0010)]
            a, b = sec(i / 9), sec((i + 1) / 9); o.add(a + b, [(k, (k + 1) % 6, 6 + (k + 1) % 6, 6 + k) for k in range(6)] + ([(0, 1, 2, 3, 4, 5)] if i == 8 else []), 'body')
        lathe(o, [(.0275, .0056), (.0355, .0056), (.0366, .0044), (.0366, 0)], 'steel', (.046, 0, 0), (0, 0, s), 16)
    return o.build()
def reel_bail():
    """origin on the rotor's axis at the arms' ends (rotor x .046); flips open about z ... the wire and the line roller"""
    o = Obj('reel_bail'); pts = []
    for k in range(25): t = math.pi * k / 24; pts.append((.004 + .034 * math.sin(t) ** .8, .0045 * math.sin(2 * t), .0345 * math.cos(t)))
    tube(o, pts, .00115, 'steel', 9); lathe(o, [(-.004, .0022), (-.003, .0036), (0, .0028), (.003, .0036), (.004, .0022)], 'gold', (.006, 0, .0335), (.6, 0, -.8), 18)
    for s in (1, -1): rbox(o, (.002, 0, s * .0355), (.013, .0062, .0030), 'body', .002)
    return o.build()
def reel_spool():
    """origin on the axis; slides along x; the drag knob at its front"""
    o = Obj('reel_spool'); lathe(o, [(.020, .0100), (.020, .0208), (.0215, .0218), (.0275, .0218), (.0285, .0205), (.0290, .0172)], 'spool', seg=40)
    ln = [(.0290, .0172)] + [(.0292 + .0165 * k / 22, .0196 + .00035 * (1 if k % 2 else -1)) for k in range(23)] + [(.0460, .0172)]; lathe(o, ln, 'line', seg=40)
    lathe(o, [(.0460, .0172), (.0462, .0214), (.0478, .0226), (.0496, .0224), (.0508, .0205), (.0512, .0125)], 'spool', seg=40)
    lathe(o, [(.0512, .0124), (.0518, .0136), (.0560, .0134), (.0566, .0100), (.0590, .0098), (.0596, .0085), (.0596, 0)], 'body', seg=30)
    for k in range(18): t = tau * k / 18; c = (.0539, .0136 * math.cos(t), .0136 * math.sin(t)); rbox(o, c, (.0040, .0014, .0014), 'gold', .0003, seg=2)
    return o.build()
def reel_handle():
    """origin on the gear's axis (rotor axis height, x -.020, y .024 to port); turns about y"""
    o = Obj('reel_handle'); lathe(o, [(0, .0050), (.008, .0050), (.010, .0066), (.0135, .0066), (.0145, .0050), (.0145, 0)], 'body', axis=(0, 1, 0), seg=22)
    tube(o, [(0, .0105, 0), (.004, .0112, -.012), (.006, .0150, -.030), (.004, .0190, -.050), (0, .0200, -.060)], lambda t: .0040 - .0010 * t, 'alu', 12)
    lathe(o, [(-.004, .0044), (.004, .0044), (.005, .003)], 'steel', (0, .020, -.060), (0, 1, 0), 16)
    lathe(o, [(.0055, .0030), (.0070, .0062), (.0130, .0098), (.0230, .0112), (.0320, .0098), (.0370, .0064), (.0384, 0)], 'knob', (0, .020, -.060), (0, 1, 0), 24); return o.build()
def flt():
    o = Obj('float'); lathe(o, [(-.115, .0009), (-.040, .0010)], 'guide', axis=(0, 0, 1), seg=10); lathe(o, [(-.120, 0), (-.118, .0019), (-.110, .0019), (-.108, .0009)], 'lead', axis=(0, 0, 1), seg=14)
    pr = [(-.040, .0012)] + [(-.040 + .075 * k / 16, .0012 + .0118 * math.sin(math.pi * (k / 16) ** .72) ** .9) for k in range(1, 16)] + [(.035, .0022)]
    k0 = 9; lathe(o, pr[:k0], 'fl_white', axis=(0, 0, 1), seg=26); lathe(o, pr[k0 - 1:], 'fl_red', axis=(0, 0, 1), seg=26); lathe(o, [(.035, .0020), (.075, .0018), (.0755, .0022), (.0850, .0022), (.0856, 0)], 'fl_yel', axis=(0, 0, 1), seg=14)
    tube(o, circle((0, 0, -.1225), .0022, 12, (0, 1, 0)), .0004, 'steel', 6, True); return o.build()

def icebox():
    o = Obj('icebox'); w, d, h = .54, .32, .29; shell(o, (0, 0, h / 2 + .012), (w, d, h), 'iceb', 'icein', .035, .032, .93, .006)
    for x in (-1, 1):
        for y in (-1, 1): lathe(o, [(0, .016), (.014, .018)], 'rubber', (x * .21, y * .11, 0), (0, 0, 1), 14)
        # the handles recessed at the ends
        tube(o, [(x * (w / 2 - .004), -.075, .205), (x * (w / 2 + .022), -.070, .200), (x * (w / 2 + .026), 0, .198), (x * (w / 2 + .022), .070, .200), (x * (w / 2 - .004), .075, .205)], .0085, 'rubber', 10)
        rbox(o, (x * .12, d / 2 + .004, .235), (.060, .014, .090), 'rubber', .004)
    for k in range(4): rbox(o, (0, -d / 2 + .0085, .07 + .045 * k), (.36, .008, .012), 'iceb', .004)       # the ribs of the moulding
    lathe(o, [(0, .010), (.012, .010), (.013, .007), (.016, .007), (.016, 0)], 'icew', (.22, -d / 2 + .012, .040), (0, -1, 0), 16); return o.build(.0025)
def icelid():
    """origin at the hinge (the box's back edge, its rim's height)"""
    o = Obj('icelid'); w, d = .56, .345; rbox(o, (0, -d / 2 + .010, .022), (w, d, .044), 'icew', .038); rbox(o, (0, -d / 2 + .010, .046), (w - .09, d - .09, .008), 'icew', .028)
    rbox(o, (0, -d / 2 + .010, -.008), (w - .11, d - .11, .018), 'icein', .02)
    for x in (-1, 1): rbox(o, (x * .15, -d + .006, .004), (.055, .016, .060), 'rubber', .005); lathe(o, [(-.035, .009), (.035, .009)], 'rubber', (x * .17, .012, 0), (1, 0, 0), 14)
    return o.build(.0035)
def bucket():
    o = Obj('bucket'); H = .285; pr = [(0, 0), (0, .098), (.004, .104), (.010, .105), (.055, .1125), (.060, .1155), (.068, .1155), (.072, .1135)] + [(.215, .1345), (.219, .1385), (.228, .1385), (.232, .1365), (H - .012, .1440), (H - .012, .1500), (H, .1510), (H + .002, .1480), (H - .004, .1400), (.060, .1085), (.012, .0985), (.012, 0)]
    lathe(o, pr, 'bucket', axis=(0, 0, 1), seg=48)
    for s in (-1, 1): lathe(o, [(0, .013), (.007, .013), (.009, .010), (.009, 0)], 'bucket', (0, s * .141, H - .030), (0, s, 0), 18)
    # the wire bail lying on the rim, its wooden grip
    hp = [(.156 * math.sin(t), -.152 * math.cos(t), H - .030 + .036 * math.sin(t)) for t in [math.pi * k / 26 for k in range(27)]]; tube(o, hp, .0024, 'galv', 8); tube(o, hp[10:17], .0092, 'cord', 14)
    for k in range(4): z = .10 + .045 * k; rbox(o, (.1175 + .0135 * k * .75 + .0015, 0, z), (.003, .026 if k % 2 else .040, .0025), 'fl_white', .0005, seg=2)   # the litres' marks
    return o.build()
def baitbox():
    o = Obj('baitbox'); W, D, H = .27, .175, .062; shell(o, (0, 0, H / 2), (W, D, H), 'bait', 'bait', .016, .0032, .95, .0025)
    for x in (-.045, .045): rbox(o, (x, 0, H / 2 - .002), (.0028, D - .010, H - .010), 'bait', .0005, seg=2)
    # soil with worms, shrimps, hooks and leads in the three bays
    def heap(cx, w, m, z0, amp):
        n = 18; v = []; f = []
        for j in range(n + 1):
            for i in range(n + 1): x = cx - w / 2 + w * i / n; y = -D / 2 + .008 + (D - .016) * j / n; v.append((x, y, z0 + amp * (math.sin(i * 1.3 + j) * math.cos(j * 1.1 - i * .4) * .5 + R.random() * .6)))
        for j in range(n):
            for i in range(n): a = j * (n + 1) + i; f.append((a, a + 1, a + n + 2, a + n + 1))
        o.add(v, f, m)
    heap(-.089, .078, 'soil', .036, .007)
    for k in range(9):
        x = -.089 + R.uniform(-.026, .026); y = R.uniform(-.060, .060); a = R.uniform(0, tau); p = []
        for q in range(16): a += R.uniform(-.75, .75); x += .0062 * math.cos(a); y += .0062 * math.sin(a); x = min(-.053, max(-.125, x)); y = min(.074, max(-.074, y)); p.append((x, y, .0445 + .0035 * math.sin(q * .9 + k)))
        tube(o, p, lambda t: .0021 * (math.sin(math.pi * min(.97, max(.05, t))) ** .35), 'worm', 9)
    for k in range(11):      # little shrimps: a curved, tapering body, whiskers, black eyes
        c = Vector((R.uniform(-.030, .030), R.uniform(-.062, .062), .012 + .0055 * (k % 5))); a = R.uniform(0, tau); M = Matrix.Translation(c) @ Matrix.Rotation(a, 4, 'Z') @ Matrix.Rotation(R.uniform(-.5, .5), 4, 'X')
        p = [M @ Vector((.020 * math.cos(t), .020 * math.sin(t) - .010, 0)) for t in [math.radians(20 + 150 * q / 12) for q in range(13)]]; tube(o, p, lambda t: .0046 * (1 - .75 * t) * min(1, .45 + t * 5), 'shrimp', 10)
        for q in (3, 5, 7, 9): e = p[q]; tube(o, [e, e + (M.to_3x3() @ Vector((-.002, -.009, .001)))], .0004, 'shrimp', 5)
        for s in (-1, 1): h = p[0]; lathe(o, [(-.0009, 0), (0, .0010), (.0009, 0)], 'eye', h + M.to_3x3() @ Vector((.0005, .001, s * .0032)), (0, 0, 1), 8); tube(o, [h, h + M.to_3x3() @ Vector((.012, -.012, s * .004)), h + M.to_3x3() @ Vector((.026, -.010, s * .007))], .00028, 'shrimp', 5)
    for k in range(7):       # leads and hooks
        c = Vector((.089 + R.uniform(-.026, .026), R.uniform(-.060, .060), .0085)); lathe(o, [(-.006, .0008), (-.004, .0036), (.002, .0046), (.006, .0028), (.007, .0006)], 'lead', c, (math.cos(k * 2.1), math.sin(k * 2.1), .1), 14)
    for k in range(6):
        c = Vector((.089 + R.uniform(-.024, .024), R.uniform(-.055, .055), .0045 + .001 * k)); a = k * 1.05; u = Vector((math.cos(a), math.sin(a), 0)); w = Vector((-math.sin(a), math.cos(a), 0))
        tube(o, [c + u * .014, c, c - u * .004 + w * .001, c - u * .006 + w * .0045, c - u * .004 + w * .008, c + w * .009, c + u * .004 + w * .0085], .0007, 'steel', 6); tube(o, circle(c + u * .0155, .0013, 10), .0004, 'steel', 5, True)
    return o.build(.0006)
def baitlid():
    o = Obj('baitlid'); rbox(o, (0, -.0885, .004), (.276, .181, .008), 'bait', .017); rbox(o, (0, -.0885, .009), (.225, .13, .003), 'bait', .012); rbox(o, (0, -.180, .001), (.040, .008, .016), 'fl_red', .003); return o.build(.0010)
def landnet(nu=44, hang=28, seg=4, name='landnet'):
    """lies flat: the handle along -x, the hoop round +x, the bag folded under it"""
    o = Obj(name); L = .95; tube(o, [(-L, 0, .012), (0, 0, .012)], .0110, 'alu', 18); lathe(o, [(-L - .004, 0), (-L - .004, .011), (-L, .0135), (-L + .20, .0132), (-L + .21, .0112)], 'foam', (0, 0, .012), (1, 0, 0), 20)
    rbox(o, (.012, 0, .012), (.050, .034, .026), 'rubber', .006); cx = .27; hoop = [(cx + .245 * math.cos(t) * (1 + .08 * math.cos(t)), .215 * math.sin(t), .012) for t in [tau * k / 56 for k in range(56)]]; tube(o, hoop, .0052, 'alu', 10, True)
    # the bag: a mesh of cords sagging and folded on itself
    def pt(u, v): t = tau * u; r = (1 - v) ** .55; fold = .018 * math.sin(5 * t + 9 * v) * v; return (cx + .243 * math.cos(t) * r * (1 + .08 * math.cos(t)) + fold + .07 * v, .213 * math.sin(t) * r + fold * .8, .011 - .004 * math.sin(math.pi * v) + .010 * v * (1 + math.sin(7 * t + 3 * v)) * .5)
    # (further away: fewer, thicker cords, so the bag stays a net and never a sheet)
    m = 16 if nu > 30 else 8 if nu > 15 else 4
    for k in range(nu):
        for s in (1, -1): tube(o, [pt((k + s * j * .5 * 16 / m) / nu, .012 + .93 * j / m) for j in range(m + 1)], .00075 * 44 / nu, 'net', seg, caps=False)
    for k in range(hang): tube(o, [pt((k / 28), 0), pt(k / 28 + .008, .012)], .0009, 'net', seg)
    return o.build()
def coil():
    o = Obj('coil'); lathe(o, [(-.017, .012), (-.017, .036), (-.0145, .038), (-.0125, .036), (-.0125, .026)], 'fl_white', (0, 0, .018), (0, 0, 1), 32); lathe(o, [(.0125, .026), (.0125, .036), (.0145, .038), (.017, .036), (.017, .012), (-.017, .012)], 'fl_white', (0, 0, .018), (0, 0, 1), 32)
    lathe(o, [(-.0125, .026), (-.0122, .0320)] + [(-.0122 + .0244 * k / 20, .0322 + .0005 * (k % 2)) for k in range(21)] + [(.0125, .026)], 'line', (0, 0, .018), (0, 0, 1), 36)
    # a length of mooring cord coiled beside it, laid in three strands
    n = 220
    for s in range(3):
        p = []
        for k in range(n + 1): t = k / n * tau * 5; r = .072 + .006 * math.sin(t * .2 + 1) - .0009 * t; a = t * 9 + s * tau / 3; c = Vector((.13 + r * math.cos(t), r * math.sin(t), .0065 + .0098 * (t / tau) * (1 if t < tau * 2.5 else .9))); u = Vector((math.cos(t), math.sin(t), 0)); p.append(c + (u * math.cos(a) + Vector((0, 0, 1)) * math.sin(a)) * .0024)
        tube(o, p, .0029, 'cord', 6)
    return o.build()

def icechips():
    """the crushed ice in the box: its surface a heap of chips, origin at the box's"""
    o = Obj('icechips'); n = 16; v = []; f = []
    for j in range(n + 1):
        for i in range(n + 1): v.append((-.215 + .43 * i / n, -.110 + .22 * j / n, .150 + .012 * math.sin(i * .7) * math.cos(j * .6) + R.uniform(-.004, .004)))
    for j in range(n):
        for i in range(n): a = j * (n + 1) + i; f.append((a, a + 1, a + n + 2, a + n + 1))
    o.add(v, f, 'ice')
    for k in range(170):
        c = Vector((R.uniform(-.205, .205), R.uniform(-.100, .100), .154 + R.uniform(-.004, .010))); M = Matrix.Rotation(R.uniform(0, tau), 3, 'Z') @ Matrix.Rotation(R.uniform(-.9, .9), 3, 'X'); e = [R.uniform(.006, .015) for _ in range(3)]
        q = [c + M @ Vector((x * e[0], y * e[1], z * e[2] * .6)) * R.uniform(.75, 1.1) for x in (-1, 1) for y in (-1, 1) for z in (-1, 1)]; o.add(q, [(0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (0, 2, 6, 4), (1, 5, 7, 3)], 'ice', True)
    return o.build(auto=20)
def crate():
    """the market's fish box: expanded polystyrene, ribbed, drain slots"""
    o = Obj('crate'); w, d, h = .50, .33, .115; shell(o, (0, 0, h / 2), (w, d, h), 'eps', 'eps', .022, .020, .95, .004)
    for s in (-1, 1):
        for k in range(5): rbox(o, (-.18 + .09 * k, s * (d / 2 - .002), h * .45), (.040, .010, .060), 'eps', .004)
        rbox(o, (s * (w / 2 - .002), 0, h * .62), (.012, .12, .022), 'eps', .004)
    n = 14; v = []; f = []
    for j in range(n + 1):
        for i in range(n + 1): v.append((-.222 + .444 * i / n, -.138 + .276 * j / n, .062 + .008 * math.sin(i * .9) * math.cos(j * .8) + R.uniform(-.004, .004)))
    for j in range(n):
        for i in range(n): a = j * (n + 1) + i; f.append((a, a + 1, a + n + 2, a + n + 1))
    o.add(v, f, 'ice'); return o.build(.003)
def table():
    """the fishmonger's bench: planks on two trestles, a steel top"""
    o = Obj('table'); L, D, H = 1.50, .70, .84; rbox(o, (0, 0, H - .006), (L, D, .012), 'inox', .012)
    for s in (-1, 1): rbox(o, (0, s * (D / 2 - .003), H + .010), (L, .006, .022), 'inox', .001)
    for k in range(5): rbox(o, (0, -.27 + .135 * k, H - .030), (L - .06, .125, .034), 'plank', .003)
    for x in (-.55, .55):
        rbox(o, (x, 0, H - .085), (.075, .62, .075), 'plank', .004)
        for y in (-1, 1): tube(o, [(x, y * .22, H - .06), (x, y * .31, 0)], .030, 'plank', 4)
        rbox(o, (x, 0, .28), (.030, .52, .070), 'plank', .003)
    return o.build(.004)
def scale():
    """a bench scale: steel pan on a cast case, the figures on a post (the screen faces -y)"""
    o = Obj('scale'); rbox(o, (0, 0, .040), (.34, .30, .060), 'case', .02, .92); rbox(o, (0, 0, .083), (.36, .30, .010), 'inox', .018); shell(o, (0, 0, .100), (.37, .31, .026), 'inox', 'inox', .018, .003, .97)
    for x in (-1, 1):
        for y in (-1, 1): lathe(o, [(0, .014), (.012, .016)], 'rubber', (x * .13, y * .11, 0), (0, 0, 1), 14)
    tube(o, [(0, .165, .05), (0, .185, .12), (0, .185, .40)], .013, 'inox', 14); rbox(o, (0, .180, .450), (.260, .050, .120), 'case', .012); rbox(o, (0, .1540, .456), (.225, .004, .080), 'screen', .004)
    for k in range(5): rbox(o, (-.09 + .045 * k, .1535, .405), (.028, .004, .012), 'rubber', .002)
    return o.build(.0025)
def finder():
    """the fish finder on its bracket: origin at the bracket's foot, the screen faces -x (it is drawn live, a hand's breadth inside its frame)"""
    o = Obj('finder'); lathe(o, [(0, .034), (.006, .034), (.008, .020), (.014, .016)], 'case', axis=(0, 0, 1), seg=24); rbox(o, (.012, 0, .030), (.030, .060, .040), 'case', .004)
    for s in (-1, 1): rbox(o, (.010, s * .098, .080), (.026, .006, .110), 'case', .008); lathe(o, [(0, .017), (.012, .018), (.016, .012), (.016, 0)], 'knob', (.010, s * .101, .110), (0, s, 0), 18)
    rbox(o, (.010, 0, .034), (.026, .200, .006), 'case', .003); rbox(o, (0, 0, .110), (.044, .186, .124), 'case', .010); rbox(o, (-.0225, .012, .112), (.002, .144, .098), 'screen', .002)
    for k in range(4): rbox(o, (-.0235, -.076, .148 - .024 * k), (.005, .018, .012), 'rubber', .003)
    lathe(o, [(0, .0095), (.008, .0095), (.0095, .007), (.0095, 0)], 'knob', (-.022, -.076, .068), (-1, 0, 0), 18); return o.build(.002)
def buoy():
    """the light over a shoal: a moored marker float, its lamp in a cage (origin at the waterline)"""
    o = Obj('buoy'); lathe(o, [(-.42, 0), (-.42, .10), (-.40, .13), (-.16, .20), (-.10, .33), (.02, .36), (.13, .33), (.17, .27), (.20, .12), (.22, .055), (.62, .050), (.64, .075), (.66, .080)], 'buoy', axis=(0, 0, 1), seg=36); lathe(o, [(-.11, .334), (-.03, .3575), (.01, .3620), (.03, .361)], 'weed', axis=(0, 0, 1), seg=36)
    lathe(o, [(.655, .085), (.68, .085), (.685, .060)], 'case', axis=(0, 0, 1), seg=24); lathe(o, [(.68, .055), (.70, .062), (.78, .062), (.81, .045), (.82, 0)], 'lens', axis=(0, 0, 1), seg=24); lathe(o, [(.84, 0), (.84, .075), (.855, .080), (.865, .050), (.87, 0)], 'case', axis=(0, 0, 1), seg=24)
    for k in range(4): t = tau * k / 4 + .4; tube(o, [(.080 * math.cos(t), .080 * math.sin(t), .67), (.086 * math.cos(t), .086 * math.sin(t), .76), (.074 * math.cos(t), .074 * math.sin(t), .85)], .0045, 'galv', 8)
    for k in range(3): t = tau * k / 3; tube(o, [(.27 * math.cos(t), .27 * math.sin(t), .165), (.30 * math.cos(t + .10), .30 * math.sin(t + .10), .225), (.27 * math.cos(t + .2), .27 * math.sin(t + .2), .165)], .010, 'galv', 8)
    return o.build(.003)
ALL = [rod(), reel_body(), reel_rotor(), reel_bail(), reel_spool(), reel_handle(), flt(), icebox(), icelid(), bucket(), baitbox(), baitlid(), landnet(), coil(), icechips(), crate(), table(), scale(), finder(), buoy()]
for o in ALL: print(o.name, len(o.data.polygons), 'faces', [round(v, 3) for v in o.dimensions])
if RENDER:
    w = bpy.data.worlds.new('w'); S.world = w; w.use_nodes = True; bg = w.node_tree.nodes['Background']; bg.inputs[0].default_value = (.62, .72, .86, 1); bg.inputs[1].default_value = .8
    for rot, e, c, an in (((.7, .2, .6), 3.4, (1, .94, .85), .06), ((1.1, 0, -2.2), 1.0, (.8, .9, 1), .4)):
        l = bpy.data.lights.new('s', 'SUN'); l.energy = e; l.color = c; l.angle = an; q = bpy.data.objects.new('s', l); q.rotation_euler = rot; S.collection.objects.link(q)
    g = bpy.data.meshes.new('g'); g.from_pydata([(-9, -9, 0), (9, -9, 0), (9, 9, 0), (-9, 9, 0)], [], [(0, 1, 2, 3)]); go = bpy.data.objects.new('g', g); S.collection.objects.link(go); gm = bpy.data.materials.new('g'); gm.use_nodes = True; gm.node_tree.nodes['Principled BSDF'].inputs['Base Color'].default_value = (.33, .35, .36, 1); g.materials.append(gm)
    D = {o.name: o for o in ALL}; cam = bpy.data.cameras.new('c'); cam.clip_start = .005; co = bpy.data.objects.new('c', cam); S.collection.objects.link(co); S.camera = co
    S.render.engine = 'CYCLES'; S.cycles.samples = 40; S.cycles.use_denoising = True; S.view_settings.view_transform = 'AgX'; S.render.resolution_x = 1100; S.render.resolution_y = 720
    def place(n, p, r=(0, 0, 0)): D[n].location = p; D[n].rotation_euler = r
    def shot(name, loc, at, lens=50):
        co.location = loc; co.rotation_euler = (Vector(loc) - Vector(at)).to_track_quat('Z', 'Y').to_euler(); cam.lens = lens; S.render.filepath = f'{OUT}/{name}.png'; bpy.ops.render.render(write_still=True)
    h = .30
    place('rod', (0, 0, h)); place('reel_body', (0, 0, h)); place('reel_rotor', (.018, 0, h + RZ)); place('reel_bail', (.064, 0, h + RZ)); place('reel_spool', (.018, 0, h + RZ)); place('reel_handle', (-.020, .024, h + RZ))
    place('icebox', (-1.0, .9, 0)); place('icelid', (-1.0, 1.06, .305), (-1.75, 0, 0)); place('bucket', (-.35, .95, 0)); place('baitbox', (.15, .75, 0)); place('baitlid', (.15, .84, .064), (-1.9, 0, 0)); place('landnet', (.3, 1.35, 0)); place('coil', (.45, .72, 0)); place('float', (.62, .62, .13))
    shot('v_reel', (.30, .34, .34), (.0, 0, h - .05), 60); shot('v_set', (.35, -1.15, 1.25), (-.25, .92, .1), 34); shot('v_bait', (.25, .36, .34), (.16, .76, .02), 50); shot('v_box', (-.35, -.1, .85), (-.95, .95, .15), 45); shot('v_rod', (.5, -2.6, .7), (.9, 0, .25), 30); shot('v_float', (.75, .30, .2), (.62, .62, .11), 70)
    D['icelid'].rotation_euler = (-1.9, 0, 0); place('icechips', (-1.0, .9, 0)); place('table', (-3.2, 2.2, 0)); place('scale', (-2.9, 2.2, .846)); place('crate', (-3.5, 2.2, .846)); place('finder', (-3.2, 1.0, 0), (0, 0, 1.2)); place('buoy', (-4.6, 1.2, .43)); shot('v_market', (-3.1, -.6, 1.7), (-3.4, 1.9, .65), 36); shot('v_ice', (-.75, .2, .85), (-1, .9, .15), 45); shot('v_find', (-3.0, .55, .2), (-3.2, 1.0, .09), 60); shot('v_buoy', (-4.4, -1.3, 1.1), (-4.6, 1.2, .55), 50)

# ------------------------------------------------------------------ into the game: one atlas for the painted and natural
# materials, flat codes for the bare metal (the shader shines it), four levels of detail a part
if 'export' in sys.argv:
    from PIL import Image
    METAL = {'steel': -1.88, 'gold': -1.88, 'spool': -1.86, 'alu': -1.80, 'guide': -1.80, 'ceramic': -1.85}
    SZ = 1024; K = 2
    for o in ALL: o.location = (0, 0, 0); o.rotation_euler = (0, 0, 0)
    # the net has flat colours: its cords would fill the atlas
    NET = [landnet(20, 0, 3, 'landnet1'), landnet(12, 0, 3, 'landnet2'), landnet(8, 0, 3, 'landnet3')]; EVERY = ALL; ALL = [o for o in ALL if o.name != 'landnet']
    for o in NET + EVERY: o.data.uv_layers.new(name='uv')
    # UVs: every part unwrapped, all packed together; bare metal keeps out of the way in a corner
    bpy.ops.object.select_all(action='DESELECT')
    for o in ALL: o.select_set(True)
    bpy.context.view_layer.objects.active = ALL[0]; bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.mesh.select_all(action='DESELECT'); bpy.ops.object.mode_set(mode='OBJECT')
    for o in ALL:
        metal = {i for i, m in enumerate(o.data.materials) if m.name in METAL}
        for p in o.data.polygons: p.select = p.material_index not in metal
    bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.uv.smart_project(angle_limit=math.radians(60), island_margin=.0015, area_weight=.3); bpy.ops.uv.select_all(action='SELECT')
    bpy.ops.uv.average_islands_scale(); bpy.ops.uv.pack_islands(margin=.0015, rotate=True); bpy.ops.object.mode_set(mode='OBJECT')
    # base colour as light, so the bake reads it whatever the lamps; then the soft shadow
    def bake(kind):
        im = bpy.data.images.new(kind, SZ * K, SZ * K, alpha=False, float_buffer=False); im.colorspace_settings.name = 'sRGB' if kind == 'EMIT' else 'Non-Color'
        for m in MATS.values():
            nt = m.node_tree; t = nt.nodes.get('bk') or nt.nodes.new('ShaderNodeTexImage'); t.name = 'bk'; t.image = im; nt.nodes.active = t
        S.render.engine = 'CYCLES'; S.cycles.samples = 1 if kind == 'EMIT' else 24; S.render.bake.margin = 6 * K; S.cycles.use_denoising = False
        first = True
        for o in ALL:
            bpy.ops.object.select_all(action='DESELECT'); o.select_set(True); bpy.context.view_layer.objects.active = o; S.render.bake.use_clear = first; first = False
            hid = [q for q in bpy.data.objects if q is not o and q.type == 'MESH']
            for q in hid: q.hide_render = True
            bpy.ops.object.bake(type=kind)
            for q in hid: q.hide_render = False
        im.filepath_raw = f'/tmp/_{kind}.png'; im.file_format = 'PNG'; im.save(); return Image.open(im.filepath_raw).convert('RGB')
    ao = bake('AO')
    for m in MATS.values():
        nt = m.node_tree; b = nt.nodes['Principled BSDF']; e = nt.nodes.new('ShaderNodeEmission'); nt.links.new(b.inputs['Base Color'].links[0].from_socket, e.inputs[0]); nt.links.new(e.outputs[0], [n for n in nt.nodes if n.type == 'OUTPUT_MATERIAL'][0].inputs[0])
    col = bake('EMIT'); a = np.asarray(ao, 'f4')[..., :1] / 255; q = np.asarray(col, 'f4') / 255 * (.45 + .55 * a ** .8)
    Image.fromarray((np.clip(q, 0, 1) * 255 + .5).astype('u1')).resize((SZ, SZ), Image.LANCZOS).save(OUT + '/gear.png')
    def mesh(o, ratio):
        dg = None; c = o.copy(); c.data = o.data.copy(); S.collection.objects.link(c)
        if ratio < 1: d = c.modifiers.new('d', 'DECIMATE'); d.ratio = ratio; d.use_collapse_triangulate = True
        dg = bpy.context.evaluated_depsgraph_get(); me = bpy.data.meshes.new_from_object(c.evaluated_get(dg)); me.calc_loop_triangles(); n = len(me.loop_triangles); out = np.zeros((n * 3, 12), 'f4')
        li = np.zeros(n * 3, 'i4'); me.loop_triangles.foreach_get('loops', li); vi = np.zeros(len(me.loops), 'i4'); me.loops.foreach_get('vertex_index', vi); co = np.zeros(len(me.vertices) * 3, 'f4'); me.vertices.foreach_get('co', co); co = co.reshape(-1, 3)
        no = np.array([x.vector for x in me.corner_normals], 'f4'); uv = np.zeros(len(me.loops) * 2, 'f4'); me.uv_layers['uv'].data.foreach_get('uv', uv); uv = uv.reshape(-1, 2); mi = np.zeros(n, 'i4'); me.loop_triangles.foreach_get('material_index', mi)
        out[:, :3] = co[vi[li]]; out[:, 3:6] = no[li]; out[:, 6] = uv[li, 0]; out[:, 7] = 1 - uv[li, 1]; names = [m.name for m in me.materials]
        for i, nm in enumerate(names):
            k = np.repeat(mi == i, 3)
            if o.name.startswith('landnet'): out[k, 8:12] = FLATC[nm]; out[k, 6:8] = 0
            elif nm in METAL: rgb = [b for b in MATCOL[nm]]; out[k, 8] = METAL[nm]; out[k, 9:12] = rgb; out[k, 6:8] = 0
            else: out[k, 8] = 200; out[k, 9:12] = 1
        bpy.data.objects.remove(c); return out
    MATCOL = {'steel': (.62, .64, .66), 'gold': (.78, .56, .20), 'spool': (.70, .56, .28), 'alu': (.60, .62, .64), 'guide': (.10, .11, .12), 'ceramic': (.16, .19, .24)}
    FLATC = {'net': (-1.15, .045, .13, .075), 'foam': (-1.05, .012, .012, .012), 'rubber': (-1.15, .012, .012, .013), 'alu': (METAL['alu'], .60, .62, .64)}
    total = 0
    for o in EVERY:
        n0 = sum(len(p.vertices) - 2 for p in o.data.polygons); goal = {'baitbox': 14000}.get(o.name, n0)
        for lod, k in enumerate((1, .4, .14, .045)):
            a = mesh(o, min(1, goal / n0) * k) if o.name != 'landnet' or lod == 0 else mesh(NET[lod - 1], (1, .8, .6)[lod - 1]); d = struct.pack('>i', len(a)) + a.astype('>f4').tobytes(); open(f'{OUT}/{o.name}_{lod}.mesh', 'wb').write(zlib.compress(d, 9)); print(o.name, lod, len(a) // 3, 'triangles')
