#!/usr/bin/env python3
"""What the cargo job's Blender scripts share: procedural materials that wear, turned / swept / moulded shapes, the bake of
one atlas and the game's .mesh files (LOD0-3). The shapes and materials are fishing_gear.py's, for bigger things."""
import bpy, bmesh, sys, math, random, struct, zlib, os
import numpy as np
from mathutils import Vector, Matrix
bpy.ops.wm.read_factory_settings(use_empty=True)
S = bpy.context.scene; R = random.Random(4)
tau = 2 * math.pi

# ------------------------------------------------------------------ materials: base colour, roughness, how it wears
MATS = {}
def mat(name, rgb, rough, metal=0.0, wear=None, grain=0.0, gscale=60, spots=None, coat=0.0, alpha=1.0, stretch=None, sscale=14, wscale=45, bump=.12, streak=None):
    """[wear]: the colour bared on the edges; [grain]: how much the tone varies; [spots]: (colour, amount) stains"""
    m = bpy.data.materials.new(name); m.use_nodes = True; nt = m.node_tree; b = nt.nodes['Principled BSDF']; N = nt.nodes.new; L = nt.links.new
    b.inputs['Roughness'].default_value = rough; b.inputs['Metallic'].default_value = metal; b.inputs['Coat Weight'].default_value = coat
    tc = N('ShaderNodeTexCoord'); mp = N('ShaderNodeMapping'); L(tc.outputs['Object'], mp.inputs[0])
    if stretch: mp.inputs['Scale'].default_value = stretch
    n = N('ShaderNodeTexNoise'); n.inputs['Scale'].default_value = gscale; n.inputs['Detail'].default_value = 6; L(mp.outputs[0], n.inputs['Vector'])
    col = N('ShaderNodeMix'); col.data_type = 'RGBA'; lo = [max(0, c * (1 - grain)) for c in rgb]; hi = [min(1, c * (1 + grain * .7)) for c in rgb]
    col.inputs[6].default_value = (*lo, 1); col.inputs[7].default_value = (*hi, 1); L(n.outputs['Fac'], col.inputs[0]); out = col.outputs[2]
    if spots:
        q = N('ShaderNodeTexNoise'); q.inputs['Scale'].default_value = sscale; q.inputs['Detail'].default_value = 8; L(tc.outputs['Object'], q.inputs['Vector'])
        r = N('ShaderNodeMapRange'); r.inputs[1].default_value = .56; r.inputs[2].default_value = .72; r.inputs[4].default_value = spots[1]; L(q.outputs['Fac'], r.inputs[0])
        x = N('ShaderNodeMix'); x.data_type = 'RGBA'; L(r.outputs[0], x.inputs[0]); L(out, x.inputs[6]); x.inputs[7].default_value = (*spots[0], 1); out = x.outputs[2]
    if streak:      # rust and dirt that ran down
        mq = N('ShaderNodeMapping'); mq.inputs['Scale'].default_value = (1, 1, .10); L(tc.outputs['Object'], mq.inputs[0]); q = N('ShaderNodeTexNoise'); q.inputs['Scale'].default_value = 9; q.inputs['Detail'].default_value = 5; L(mq.outputs[0], q.inputs['Vector'])
        r = N('ShaderNodeMapRange'); r.inputs[1].default_value = .58; r.inputs[2].default_value = .76; r.inputs[4].default_value = streak[1]; L(q.outputs['Fac'], r.inputs[0])
        x = N('ShaderNodeMix'); x.data_type = 'RGBA'; L(r.outputs[0], x.inputs[0]); L(out, x.inputs[6]); x.inputs[7].default_value = (*streak[0], 1); out = x.outputs[2]
    if wear:
        g = N('ShaderNodeNewGeometry'); r = N('ShaderNodeMapRange'); r.inputs[1].default_value = .555; r.inputs[2].default_value = .66; L(g.outputs['Pointiness'], r.inputs[0])
        q = N('ShaderNodeTexNoise'); q.inputs['Scale'].default_value = wscale; q.inputs['Detail'].default_value = 5; L(tc.outputs['Object'], q.inputs['Vector'])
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
    def build(s, bevel=0.0, auto=40, seg=2):
        me = bpy.data.meshes.new(s.name); me.from_pydata(s.v, [], s.f); names = sorted(set(s.m))
        for n in names: me.materials.append(MATS[n])
        for p, n in zip(me.polygons, s.m): p.material_index = names.index(n); p.use_smooth = True
        o = bpy.data.objects.new(s.name, me); S.collection.objects.link(o)
        bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-6); bmesh.ops.recalc_face_normals(bm, faces=bm.faces); bm.to_mesh(me); bm.free()
        if bevel:
            b = o.modifiers.new('b', 'BEVEL'); b.width = bevel; b.segments = seg; b.limit_method = 'ANGLE'; b.angle_limit = math.radians(38); b.harden_normals = False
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

def beam(o, a, b, w, h, m, up=(0, 0, 1)):
    """a squared bar from [a] to [b], [w] across and [h] along up"""
    a = Vector(a); b = Vector(b); d = (b - a).normalized(); s = d.cross(Vector(up)); s = (s if s.length > 1e-4 else Vector((0, 1, 0))).normalized(); u = s.cross(d)
    v = [p + s * (x * w / 2) + u * (y * h / 2) for p in (a, b) for x, y in ((-1, -1), (1, -1), (1, 1), (-1, 1))]
    o.add(v, [(0, 1, 2, 3)[::-1], (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)], m)
def sweep(o, pts, w, h, m, up=(0, 0, 1)):
    """one squared bar bent along [pts]"""
    pts = [Vector(p) for p in pts]; rows = []
    for i, p in enumerate(pts):
        d = (pts[min(i + 1, len(pts) - 1)] - pts[max(i - 1, 0)]).normalized(); s = d.cross(Vector(up)).normalized(); u = s.cross(d); rows.append([p + s * (x * w / 2) + u * (y * h / 2) for x, y in ((-1, -1), (1, -1), (1, 1), (-1, 1))])
    loft(o, rows, m, closed=True); o.add(rows[0], [(3, 2, 1, 0)], m); o.add(rows[-1], [(0, 1, 2, 3)], m)
def plate(o, pts, t, m, axis=(0, 1, 0)):
    """a flat outline [pts] (in space) given a thickness [t] along [axis]"""
    n = len(pts); k = Vector(axis) * t / 2; v = [Vector(p) - k for p in pts] + [Vector(p) + k for p in pts]
    o.add(v, [tuple(range(n))[::-1], tuple(range(n, 2 * n))] + [(i, (i + 1) % n, n + (i + 1) % n, n + i) for i in range(n)], m)
def loft(o, rows, m, closed=False):
    """rows of points joined into a skin; [m] a material or a function (row, column) -> material"""
    n = len(rows[0])
    for i in range(len(rows) - 1):
        for k in range(n if closed else n - 1):
            j = (k + 1) % n; o.add([rows[i][k], rows[i][j], rows[i + 1][j], rows[i + 1][k]], [(0, 1, 2, 3)], m(i, k) if callable(m) else m)
def words(o, text, size, m, at, x=(1, 0, 0), up=(0, 0, 1), depth=.002):
    """letters as thin solids; [x] the way they read, [up] their top"""
    c = bpy.data.curves.new('t', 'FONT'); c.body = text; c.size = size; c.extrude = depth; c.align_x = 'CENTER'; c.align_y = 'CENTER'; c.resolution_u = 2
    q = bpy.data.objects.new('t', c); S.collection.objects.link(q); me = bpy.data.meshes.new_from_object(q.evaluated_get(bpy.context.evaluated_depsgraph_get()))
    X = Vector(x).normalized(); U = Vector(up).normalized(); Z = X.cross(U); at = Vector(at)
    o.add([at + X * p.co.x + U * p.co.y + Z * p.co.z for p in me.vertices], [tuple(p.vertices) for p in me.polygons], m); bpy.data.objects.remove(q)

# ------------------------------------------------------------------ pictures to check the models by
def studio(res=(1100, 700), samples=32):
    w = bpy.data.worlds.new('w'); S.world = w; w.use_nodes = True; bg = w.node_tree.nodes['Background']; bg.inputs[0].default_value = (.62, .72, .86, 1); bg.inputs[1].default_value = .75
    for rot, e, c, an in (((.8, .15, .7), 3.2, (1, .94, .85), .05), ((1.1, 0, -2.2), .9, (.8, .9, 1), .4)):
        l = bpy.data.lights.new('s', 'SUN'); l.energy = e; l.color = c; l.angle = an; q = bpy.data.objects.new('s', l); q.rotation_euler = rot; S.collection.objects.link(q)
    S.render.engine = 'CYCLES'; S.cycles.samples = samples; S.cycles.use_denoising = True; S.view_settings.view_transform = 'AgX'; S.render.resolution_x, S.render.resolution_y = res
    cam = bpy.data.cameras.new('c'); cam.clip_start = .01; co = bpy.data.objects.new('c', cam); S.collection.objects.link(co); S.camera = co
def plane(z, rgb, rough, size=40):
    g = bpy.data.meshes.new('g'); k = size; g.from_pydata([(-k, -k, z), (k, -k, z), (k, k, z), (-k, k, z)], [], [(0, 1, 2, 3)]); q = bpy.data.objects.new('g', g); S.collection.objects.link(q)
    m = bpy.data.materials.new('g'); m.use_nodes = True; b = m.node_tree.nodes['Principled BSDF']; b.inputs['Base Color'].default_value = (*rgb, 1); b.inputs['Roughness'].default_value = rough; g.materials.append(m); return q
def shot(path, loc, at, lens=50):
    co = S.camera; co.location = loc; co.rotation_euler = (Vector(loc) - Vector(at)).to_track_quat('Z', 'Y').to_euler(); co.data.lens = lens; S.render.filepath = path; bpy.ops.render.render(write_still=True)

# ------------------------------------------------------------------ into the game
def unwrap(objs, metal, margin=.0012):
    bpy.ops.object.select_all(action='DESELECT')
    for o in objs: o.hide_set(False); o.select_set(True); o.data.uv_layers.new(name='uv')
    bpy.context.view_layer.objects.active = objs[0]; bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.mesh.select_all(action='DESELECT'); bpy.ops.object.mode_set(mode='OBJECT')
    for o in objs:
        flat = {i for i, m in enumerate(o.data.materials) if m.name in metal}
        for p in o.data.polygons: p.select = p.material_index not in flat
    bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.uv.smart_project(angle_limit=math.radians(60), island_margin=margin, area_weight=.3); bpy.ops.uv.select_all(action='SELECT')
    bpy.ops.uv.average_islands_scale(); bpy.ops.uv.pack_islands(margin=margin, rotate=True); bpy.ops.object.mode_set(mode='OBJECT')
def bake(objs, kind, px, samples=16, together=()):
    """[together]: groups of names that shade each other (the hull and what is fixed to it)"""
    im = bpy.data.images.new(kind, px, px, alpha=False); im.colorspace_settings.name = 'sRGB' if kind == 'EMIT' else 'Non-Color'
    for m in MATS.values():
        nt = m.node_tree; t = nt.nodes.get('bk') or nt.nodes.new('ShaderNodeTexImage'); t.name = 'bk'; t.image = im; nt.nodes.active = t
    S.render.engine = 'CYCLES'; S.cycles.samples = 1 if kind == 'EMIT' else samples; S.render.bake.margin = 6; S.cycles.use_denoising = False; first = True
    for o in objs:
        grp = next((g for g in together if o.name in g), (o.name,))
        bpy.ops.object.select_all(action='DESELECT'); o.select_set(True); bpy.context.view_layer.objects.active = o; S.render.bake.use_clear = first; first = False
        for q in bpy.data.objects:
            if q.type == 'MESH': q.hide_render = q.name not in grp
        bpy.ops.object.bake(type=kind)
    im.filepath_raw = f'/tmp/_cargo_{kind}.png'; im.file_format = 'PNG'; im.save()
    from PIL import Image
    return np.asarray(Image.open(im.filepath_raw).convert('RGB'), 'f4') / 255
def emissive():
    for m in MATS.values():
        nt = m.node_tree; b = nt.nodes['Principled BSDF']; e = nt.nodes.new('ShaderNodeEmission'); l = b.inputs['Base Color'].links; nt.links.new(l[0].from_socket, e.inputs[0]); nt.links.new(e.outputs[0], [n for n in nt.nodes if n.type == 'OUTPUT_MATERIAL'][0].inputs[0])
def atlas(path, col, ao, px):
    from PIL import Image
    q = col * (.42 + .58 * ao[..., :1] ** .8); Image.fromarray((np.clip(q, 0, 1) * 255 + .5).astype('u1')).resize((px, px), Image.LANCZOS).save(path, quality=88)
def export(o, out, metal, ratios=(1, .4, .14, .045), goal=None):
    """[metal]: material -> (code, r, g, b): bare metal and rubber shine or not by their code; the rest reads the atlas"""
    n0 = sum(len(p.vertices) - 2 for p in o.data.polygons); k0 = min(1, (goal or n0) / n0); said = []
    for lod, k in enumerate(ratios):
        c = o.copy(); c.data = o.data.copy(); S.collection.objects.link(c)
        if k * k0 < 1: d = c.modifiers.new('d', 'DECIMATE'); d.ratio = k * k0; d.use_collapse_triangulate = True
        me = bpy.data.meshes.new_from_object(c.evaluated_get(bpy.context.evaluated_depsgraph_get())); me.calc_loop_triangles(); n = len(me.loop_triangles); a = np.zeros((n * 3, 12), 'f4')
        li = np.zeros(n * 3, 'i4'); me.loop_triangles.foreach_get('loops', li); vi = np.zeros(len(me.loops), 'i4'); me.loops.foreach_get('vertex_index', vi); co = np.zeros(len(me.vertices) * 3, 'f4'); me.vertices.foreach_get('co', co); co = co.reshape(-1, 3)
        no = np.array([x.vector for x in me.corner_normals], 'f4'); uv = np.zeros(len(me.loops) * 2, 'f4'); me.uv_layers['uv'].data.foreach_get('uv', uv); uv = uv.reshape(-1, 2); mi = np.zeros(n, 'i4'); me.loop_triangles.foreach_get('material_index', mi)
        a[:, :3] = co[vi[li]]; a[:, 3:6] = no[li]; a[:, 6] = uv[li, 0]; a[:, 7] = 1 - uv[li, 1]
        for i, m in enumerate(me.materials):
            q = np.repeat(mi == i, 3)
            if m.name in metal: a[q, 8:12] = metal[m.name]; a[q, 6:8] = 0
            else: a[q, 8] = 200; a[q, 9:12] = 1
        bpy.data.objects.remove(c); open(f'{out}/{o.name}_{lod}.mesh', 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9)); said.append(n)
    print(o.name, said, 'triangles', [round(v, 3) for v in o.dimensions], flush=True); return said
