"""What the police stations' scripts share (police_stations.py, police_interior.py): surfaces with holes, small solids,
words, weathered materials baked into one atlas, the export to the game's .mesh format and the preview renders.
Geometry is collected as flat faces with a material name; a material is either FLAT (code, colour: the game's shader
shines it) or BAKED (drawn by nodes, baked into the atlas, with one of the city's texture layers for the close grain).
Every face says in which level of detail it lives: 0 both, 1 only the near model, 2 only the far one."""
import bpy, bmesh, math, os, struct, zlib, random
import numpy as np
from mathutils import Vector
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.join(HERE, '..', '..', '..'); TEX = os.path.join(ROOT, 'app/src/main/assets/tex')
tau = 2 * math.pi
FLAT = {}; BAKED = {}

def flat(name, code, rgb): FLAT[name] = (code, rgb)

# ------------------------------------------------------------------ geometry
class Geo:
    def __init__(s): s.f = []            # (points, material, lod, atlas weight)
    def face(s, pts, m, lod=0, w=1.0): s.f.append(([tuple(p) for p in pts], m, lod, w))
    def extend(s, o, fn=None):
        for p, m, l, w in o.f: s.f.append(([tuple(fn(q)) for q in p] if fn else p, m, l, w))

def turn(a, at=(0, 0, 0)):
    c, s = math.cos(a), math.sin(a); return lambda p: (p[0] * c - p[1] * s + at[0], p[0] * s + p[1] * c + at[1], p[2] + at[2])

def box(g, x0, x1, y0, y1, z0, z1, m, lod=0, w=1.0, skip='', top=None):
    """[skip]: sides left out: x X y Y z Z (low / high)"""
    a, b, c, d = (x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0); e, f, h, i = (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)
    for k, q in (('z', (a, d, c, b)), ('Z', (e, f, h, i)), ('y', (a, b, f, e)), ('Y', (c, d, i, h)), ('x', (d, a, e, i)), ('X', (b, c, h, f))):
        if k not in skip: g.face(q, top if k == 'Z' and top else m, lod, w)

def obox(g, c, half, a, m, lod=0, w=1.0, skip='', tilt=0.0):
    """a box about [c], turned by [a] about z after leaning by [tilt] about its own y"""
    q = Geo(); box(q, -half[0], half[0], -half[1], half[1], -half[2], half[2], m, lod, w, skip); ct, st = math.cos(tilt), math.sin(tilt); t = turn(a, c)
    g.extend(q, lambda p: t((p[0] * ct + p[2] * st, p[1], -p[0] * st + p[2] * ct)))

def frame(d):
    d = Vector(d).normalized(); u = Vector((0, 0, 1)) if abs(d.z) < .9 else Vector((1, 0, 0)); a = d.cross(u).normalized(); return a, d.cross(a).normalized()
def tube(g, pts, r, m, seg=6, lod=0, caps=True, w=1.0):
    pts = [Vector(p) for p in pts]; rows = []; a = None; n = len(pts)
    for i, p in enumerate(pts):
        d = ((pts[min(i + 1, n - 1)] - pts[max(i - 1, 0)])).normalized()
        if a is None: a, b = frame(d)
        a = (a - d * a.dot(d)).normalized(); b = d.cross(a); rr = r[i] if isinstance(r, (list, tuple)) else r
        rows.append([p + (a * math.cos(tau * k / seg) + b * math.sin(tau * k / seg)) * rr for k in range(seg)])
    for i in range(n - 1):
        for k in range(seg): q = (k + 1) % seg; g.face((rows[i][k], rows[i][q], rows[i + 1][q], rows[i + 1][k]), m, lod, w)
    if caps: g.face(rows[0][::-1], m, lod, w); g.face(rows[-1], m, lod, w)
def cyl(g, x, y, z0, z1, r, m, seg=10, lod=0, r2=None, w=1.0): tube(g, [(x, y, z0), (x, y, z1)], [r, r if r2 is None else r2], m, seg, lod, w=w)
def lathe(g, at, prof, m, seg=10, lod=0, w=1.0):
    """[prof]: (radius, height[, material]) from the bottom up"""
    for i in range(len(prof) - 1):
        (r0, z0), (r1, z1) = prof[i][:2], prof[i + 1][:2]; mm = prof[i + 1][2] if len(prof[i + 1]) > 2 else m
        for k in range(seg):
            a, b = tau * k / seg, tau * (k + 1) / seg; P = lambda r, t, z: (at[0] + r * math.cos(t), at[1] + r * math.sin(t), at[2] + z)
            q = [P(r0, a, z0), P(r0, b, z0), P(r1, b, z1), P(r1, a, z1)]
            if r0 < 1e-4: q = [q[0], q[2], q[3]]
            elif r1 < 1e-4: q = q[:3]
            g.face(q, mm, lod, w)

def plane(o, u, n):
    """a frame on a wall: point (along u, up z, out n) -> xyz"""
    o = Vector(o); u = Vector(u).normalized(); n = Vector(n).normalized(); return lambda a, z, d=0.0: tuple(o + u * a + Vector((0, 0, z)) + n * d)
def wall(g, P, a0, a1, z0, z1, holes, m, reveal=.25, mr=None, lod=0, w=1.0, cell=None):
    """a wall from a0 to a1, z0 to z1 with rectangular [holes] (a0, a1, z0, z1): one grid, so no cracks; the reveals go in by [reveal]"""
    xs = {a0, a1}; zs = {z0, z1}
    for h in holes: xs |= {h[0], h[1]}; zs |= {max(z0, h[2]), min(z1, h[3])}
    if cell:
        for s, lo, hi in ((xs, a0, a1), (zs, z0, z1)):
            n = max(1, round((hi - lo) / cell))
            for k in range(1, n):
                v = lo + (hi - lo) * k / n
                if min(abs(v - q) for q in s) > cell * .3: s.add(v)
    xs = sorted(xs); zs = sorted(zs)
    for i in range(len(xs) - 1):
        for j in range(len(zs) - 1):
            cx, cz = (xs[i] + xs[i + 1]) / 2, (zs[j] + zs[j + 1]) / 2
            if any(h[0] < cx < h[1] and h[2] < cz < h[3] for h in holes): continue
            g.face((P(xs[i], zs[j]), P(xs[i + 1], zs[j]), P(xs[i + 1], zs[j + 1]), P(xs[i], zs[j + 1])), m, lod, w)
    if reveal:
        for h in holes:
            r = -reveal; a, b, c, d = h[0], h[1], max(z0, h[2]), min(z1, h[3]); q = mr or m
            for s in [((a, c), (a, d)), ((b, d), (b, c))] + ([((a, d), (b, d))] if h[3] <= z1 else []) + ([((b, c), (a, c))] if h[2] >= z0 else []): g.face((P(*s[0]), P(*s[1]), P(*s[1], r), P(*s[0], r)), q, lod, w)
def slab(g, P, a0, a1, z0, z1, d0, d1, m, lod=0, w=1.0, back=False):
    """a box standing on a wall's frame, from d0 to d1 out of it"""
    v = lambda a, z, d: P(a, z, d); F = g.face
    F((v(a0, z0, d1), v(a1, z0, d1), v(a1, z1, d1), v(a0, z1, d1)), m, lod, w)
    F((v(a0, z0, d0), v(a0, z0, d1), v(a0, z1, d1), v(a0, z1, d0)), m, lod, w); F((v(a1, z0, d1), v(a1, z0, d0), v(a1, z1, d0), v(a1, z1, d1)), m, lod, w)
    F((v(a0, z1, d1), v(a1, z1, d1), v(a1, z1, d0), v(a0, z1, d0)), m, lod, w); F((v(a0, z0, d0), v(a1, z0, d0), v(a1, z0, d1), v(a0, z0, d1)), m, lod, w)
    if back: F((v(a1, z0, d0), v(a0, z0, d0), v(a0, z1, d0), v(a1, z1, d0)), m, lod, w)
def quad(g, P, a0, a1, z0, z1, d, m, lod=0, w=1.0): g.face((P(a0, z0, d), P(a1, z0, d), P(a1, z1, d), P(a0, z1, d)), m, lod, w)
def poly(g, P, pts, d0, d1, m, lod=0, side=None, w=1.0):
    """an outline (a, z) counter-clockwise, d1 its face"""
    g.face([P(a, z, d1) for a, z in pts], m, lod, w); n = len(pts)
    for k in range(n): a, b = pts[k], pts[(k + 1) % n]; g.face((P(*a, d0), P(*b, d0), P(*b, d1), P(*a, d1)), side or m, lod, w)

def words(g, P, text, a, z, size, m, depth=.05, d=0.0, lod=0, bold=.012, align='CENTER', width=None, side=None, space=1.0, res=3, shear=0.0):
    c = bpy.data.curves.new('t', 'FONT'); c.body = text; c.size = size; c.offset = bold * size; c.align_x = align; c.align_y = 'CENTER'; c.space_character = space; c.resolution_u = res; c.shear = shear; c.fill_mode = 'FRONT'
    o = bpy.data.objects.new('t', c); bpy.context.scene.collection.objects.link(o); dg = bpy.context.evaluated_depsgraph_get(); me = bpy.data.meshes.new_from_object(o.evaluated_get(dg), depsgraph=dg)
    vs = [v.co.copy() for v in me.vertices]; k = 1.0
    if width: k = width / max(1e-6, max(v.x for v in vs) - min(v.x for v in vs))
    bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-5)
    for f in bm.faces: g.face([P(a + v.co.x * k, z + v.co.y, d + depth) for v in (f.verts if f.normal.z > 0 else reversed(f.verts))], m, lod)
    if depth > .012:
        for e in bm.edges:
            if e.is_boundary: p, q = [v.co for v in e.verts]; g.face((P(a + p.x * k, z + p.y, d), P(a + q.x * k, z + q.y, d), P(a + q.x * k, z + q.y, d + depth), P(a + p.x * k, z + p.y, d + depth)), side or m, lod)
    bm.free(); bpy.data.objects.remove(o)

def shield(k=1.0, n=9):
    """a plain shield's outline, 1 wide and about 1.25 high round (0, 0): no arms on it"""
    r = [(.5, .45), (.5, .05)]
    for i in range(1, n): t = i / n; r.append((.5 * math.cos(t * math.pi / 2) ** .8, .05 - .72 * math.sin(t * math.pi / 2) ** 1.25))
    r += [(0, -.70)]; l = [(-x, z) for x, z in r[::-1][1:]]; top = [(-.25, .52), (0, .48), (.25, .52)]
    return [(x * k, z * k) for x, z in (l + top + r)[::-1]][::-1]

# ------------------------------------------------------------------ baked materials
def baked(name, layer, build):
    """[build](nt, coordinates) gives the colour (sRGB-like values); [layer]: the city's texture whose grain shows close up"""
    m = bpy.data.materials.new('b_' + name); m.use_nodes = True; nt = m.node_tree; nt.nodes.clear(); tc = nt.nodes.new('ShaderNodeTexCoord')
    c = build(nt, tc.outputs['Object']); ga = nt.nodes.new('ShaderNodeGamma'); ga.inputs[1].default_value = 2.2; nt.links.new(c, ga.inputs[0])
    e = nt.nodes.new('ShaderNodeEmission'); o = nt.nodes.new('ShaderNodeOutputMaterial'); nt.links.new(ga.outputs[0], e.inputs[0]); nt.links.new(e.outputs[0], o.inputs[0]); BAKED[name] = (layer, m)
def nd(nt, kind, **kw):
    n = nt.nodes.new('ShaderNode' + kind)
    for k, v in kw.items(): setattr(n, k, v)
    return n
def rgb(nt, c): n = nd(nt, 'RGB'); n.outputs[0].default_value = (*c, 1); return n.outputs[0]
def noise(nt, co, scale, detail=4, stretch=None, rough=.55):
    if stretch: mp = nd(nt, 'Mapping'); mp.inputs['Scale'].default_value = stretch; nt.links.new(co, mp.inputs[0]); co = mp.outputs[0]
    n = nd(nt, 'TexNoise'); n.inputs['Scale'].default_value = scale; n.inputs['Detail'].default_value = detail; n.inputs['Roughness'].default_value = rough; nt.links.new(co, n.inputs['Vector']); return n.outputs['Fac']
def step(nt, v, a, b, lo=0.0, hi=1.0):
    r = nd(nt, 'MapRange', interpolation_type='SMOOTHSTEP'); nt.links.new(v, r.inputs[0])
    for i, q in enumerate((a, b, lo, hi)): r.inputs[i + 1].default_value = q
    return r.outputs[0]
def mix(nt, a, b, f, mode='MIX'):
    m = nd(nt, 'Mix', data_type='RGBA', blend_type=mode)
    for i, v in ((0, f), (6, a), (7, b)):
        if isinstance(v, (int, float)): m.inputs[i].default_value = v
        elif isinstance(v, tuple): m.inputs[i].default_value = (*v, 1)
        else: nt.links.new(v, m.inputs[i])
    return m.outputs[2]
def math2(nt, op, a, b):
    m = nd(nt, 'Math', operation=op)
    for i, v in enumerate((a, b)):
        if isinstance(v, (int, float)): m.inputs[i].default_value = v
        else: nt.links.new(v, m.inputs[i])
    return m.outputs[0]
def height(nt, co): s = nd(nt, 'SeparateXYZ'); nt.links.new(co, s.inputs[0]); return s.outputs[2]
def ao(nt, dist=1.2, samples=12): a = nd(nt, 'AmbientOcclusion', samples=samples); a.inputs['Distance'].default_value = dist; return a.outputs['AO']
def shaded(nt, c, dist=1.2, k=.62): return mix(nt, c, mix(nt, (0, 0, 0), c, 1 - k), step(nt, ao(nt, dist), .95, .25))
def worn(nt, co, c, dirt=(.20, .18, .16), amount=.35, foot=(1.1, 2.4)):
    """rain streaks, blotches, and the dirt at the foot of the wall"""
    s = noise(nt, co, 1.0, 5, (2.2, 2.2, .16)); c = mix(nt, c, dirt, step(nt, s, .50, .78, 0, amount)); b = noise(nt, co, .55, 6); c = mix(nt, c, dirt, step(nt, b, .52, .75, 0, amount * .6))
    if foot: z = height(nt, co); c = mix(nt, c, dirt, math2(nt, 'MULTIPLY', step(nt, z, foot[1], foot[0], 0, amount * 1.3), step(nt, noise(nt, co, 2.5, 5), .3, .65)))
    return c

# ------------------------------------------------------------------ building, baking, exporting
def make(g, name, lod):
    """one object of the faces of [lod] (0 near, 1 far)"""
    vs = []; fs = []; ms = []; ws = []; names = {}
    for p, m, l, w in g.f:
        if (l == 1 and lod == 1) or (l == 2 and lod == 0): continue
        o = len(vs); vs += p; fs.append(tuple(range(o, o + len(p)))); ms.append(names.setdefault(m, len(names))); ws.append(w)
    me = bpy.data.meshes.new(name); me.from_pydata(vs, [], fs); inv = sorted(names, key=names.get)
    for n in inv: me.materials.append(BAKED[n][1] if n in BAKED else preview_flat(n))
    me.polygons.foreach_set('material_index', ms); wa = me.attributes.new('weight', 'FLOAT', 'FACE'); wa.data.foreach_set('value', ws)
    ob = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(ob); ob['mats'] = inv
    bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=2e-4); bm.to_mesh(me); bm.free(); return ob
def preview_flat(n):
    m = bpy.data.materials.get('f_' + n)
    if m: return m
    code, c = FLAT[n]; m = bpy.data.materials.new('f_' + n); m.use_nodes = True; b = m.node_tree.nodes['Principled BSDF']; b.inputs['Base Color'].default_value = (*c, 1)
    gl = min(1, max(0, -code - 1)); b.inputs['Roughness'].default_value = .85 - .73 * gl; b.inputs['Metallic'].default_value = 0
    if -1 < code < 0: b.inputs['Emission Color'].default_value = (*c, 1); b.inputs['Emission Strength'].default_value = 1.4
    if code < -2: m['night'] = code
    if code >= 0 and os.path.exists(f'{TEX}/c_{int(code):02d}.png'):
        nt = m.node_tree; tc = nt.nodes.new('ShaderNodeTexCoord'); mp = nt.nodes.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value = (.45,) * 3; t = nt.nodes.new('ShaderNodeTexImage'); t.projection = 'BOX'; t.image = bpy.data.images.load(os.path.abspath(f'{TEX}/c_{int(code):02d}.png'), check_existing=True)
        nt.links.new(tc.outputs['Object'], mp.inputs[0]); nt.links.new(mp.outputs[0], t.inputs[0]); nt.links.new(mix(nt, t.outputs[0], c, 1.0, 'MULTIPLY'), b.inputs['Base Color'])
    return m

def atlas(ob, size, file, margin=3, quality=90, supersample=1):
    """unwraps the baked faces of [ob] (each at its weight), bakes them, writes FILE.jpg and FILE.etc"""
    S = bpy.context.scene; me = ob.data; mats = list(ob['mats'])
    base = me.uv_layers.new(name='uv')
    bpy.ops.object.select_all(action='DESELECT'); ob.select_set(True); bpy.context.view_layer.objects.active = ob
    me.polygons.foreach_set('select', [mats[p.material_index] in BAKED for p in me.polygons]); me.update()
    bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.mesh.select_mode(type='FACE'); bpy.ops.uv.smart_project(angle_limit=math.radians(50), island_margin=0, area_weight=0, scale_to_bounds=False)
    bpy.ops.uv.select_all(action='SELECT'); bpy.ops.uv.average_islands_scale(); bpy.ops.object.mode_set(mode='OBJECT')
    # each island at its weight, then packed as it is
    bm = bmesh.new(); bm.from_mesh(me); uv = bm.loops.layers.uv['uv']; wl = bm.faces.layers.float['weight']; seen = set(); parts = []; bm.faces.ensure_lookup_table()
    for f in bm.faces:
        if f.index in seen or not f.select: continue
        isl = [f]; seen.add(f.index); i = 0
        while i < len(isl):
            for l in isl[i].loops:
                for q in l.edge.link_loops:
                    if q.face.index in seen or not q.face.select: continue
                    a, b = l[uv].uv, l.link_loop_next[uv].uv; c, d = q[uv].uv, q.link_loop_next[uv].uv
                    if ((a - d).length < 1e-6 and (b - c).length < 1e-6) or ((a - c).length < 1e-6 and (b - d).length < 1e-6): seen.add(q.face.index); isl.append(q.face)
            i += 1
        k = max(x[wl] for x in isl) ** .5
        us = [l[uv].uv for x in isl for l in x.loops]; lo = [min(u[i] for u in us) for i in (0, 1)]; ex = [max(u[i] for u in us) * k - lo[i] * k for i in (0, 1)]; ax = 0 if ex[0] > ex[1] else 1; parts.append((isl, k, ax, lo[ax], ex[ax], ex[0] * ex[1]))
    # a wall as long as the building would set the scale of everything: long strips are cut in pieces (between two faces)
    cut = 1.15 * sum(p[5] for p in parts) ** .5 * .55
    for isl, k, ax, lo, e, _ in parts:
        n = max(1, math.ceil(e / cut))
        for x in isl:
            b = 0 if n == 1 else min(n - 1, int((sum(l[uv].uv[ax] for l in x.loops) / len(x.loops) - lo) * k / e * n)); o = Vector((0, 0)); o[1 - ax] = b * 1000.0
            for l in x.loops: l[uv].uv = l[uv].uv * k + o
    bm.to_mesh(me); bm.free()
    bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.uv.select_all(action='SELECT'); bpy.ops.uv.pack_islands(margin_method='FRACTION', margin=margin / size, rotate=True, scale=True); bpy.ops.object.mode_set(mode='OBJECT')
    n = size * supersample; im = bpy.data.images.new('bake', n, n, alpha=False)
    for m in me.materials: nt = m.node_tree; t = nt.nodes.new('ShaderNodeTexImage'); t.name = 'bk'; t.image = im; nt.nodes.active = t; t.select = True
    S.render.engine = 'CYCLES'; S.cycles.samples = 16; S.cycles.use_denoising = False; S.render.bake.margin = margin * supersample; S.render.bake.margin_type = 'EXTEND'
    S.render.bake.use_clear = True; bpy.ops.object.bake(type='EMIT')
    im.filepath_raw = '/tmp/_station.png'; im.file_format = 'PNG'; im.save(); from PIL import Image
    Image.open('/tmp/_station.png').convert('RGB').resize((size, size), Image.LANCZOS).save(file + '.jpg', quality=quality)
    a = np.zeros(len(me.loops) * 2, 'f4'); me.uv_layers['uv'].data.foreach_get('uv', a); return im
def share_uv(src, dst):
    """the far model's faces take the atlas place of the same faces of the near one (matched by their corners)"""
    def key(me, p): return tuple(sorted(tuple(round(c, 3) for c in me.vertices[v].co) for v in p.vertices))
    table = {}; a = src.data; ua = a.uv_layers['uv'].data
    for p in a.polygons: table[key(a, p)] = {tuple(round(c, 3) for c in a.vertices[a.loops[l].vertex_index].co): tuple(ua[l].uv) for l in p.loop_indices}
    b = dst.data; ub = b.uv_layers.new(name='uv').data; miss = 0
    for p in b.polygons:
        t = table.get(key(b, p))
        if t is None: miss += dst['mats'][p.material_index] in BAKED; continue
        for l in p.loop_indices: ub[l].uv = t[tuple(round(c, 3) for c in b.vertices[b.loops[l].vertex_index].co)]
    if miss: print('WARNING', miss, 'baked faces of the far model have no place in the atlas')
def export(ob, file, smooth=38):
    me = ob.data.copy(); mats = list(ob['mats']); me.polygons.foreach_set('use_smooth', [True] * len(me.polygons)); me.set_sharp_from_angle(angle=math.radians(smooth)); me.calc_loop_triangles(); n = len(me.loop_triangles)
    def get(c, a, k, t='f4'): v = np.zeros(len(c) * k, t); c.foreach_get(a, v); return v.reshape(-1, k) if k > 1 else v
    li = get(me.loop_triangles, 'loops', 3, 'i4').ravel(); vi = get(me.loops, 'vertex_index', 1, 'i4'); co = get(me.vertices, 'co', 3); mi = np.repeat(get(me.loop_triangles, 'material_index', 1, 'i4'), 3)
    out = np.zeros((n * 3, 12), 'f4'); out[:, :3] = co[vi[li]]; out[:, 3:6] = np.array([x.vector for x in me.corner_normals], 'f4')[li]
    if 'uv' in me.uv_layers: uv = get(me.uv_layers['uv'].data, 'uv', 2); out[:, 6] = uv[li, 0]; out[:, 7] = 1 - uv[li, 1]
    for i, m in enumerate(mats):
        k = mi == i
        if m in BAKED: out[k, 8] = 200 + BAKED[m][0]; out[k, 9:12] = 1
        else: out[k, 8] = FLAT[m][0]; out[k, 9:12] = FLAT[m][1]; out[k, 6:8] = 0
    # slivers out
    t = out.reshape(-1, 3, 12); ar = np.linalg.norm(np.cross(t[:, 1, :3] - t[:, 0, :3], t[:, 2, :3] - t[:, 0, :3]), axis=1); out = t[ar > 1e-7].reshape(-1, 12)
    open(file, 'wb').write(zlib.compress(struct.pack('>i', len(out)) + out.astype('>f4').tobytes(), 9)); print(os.path.basename(file), len(out) // 3, 'triangles', os.path.getsize(file) // 1024, 'KB'); return out

# ------------------------------------------------------------------ previews: the baked model under a sky, by day and by night
def dress(im, mats, night=False):
    """swaps the bake materials for what the game shows: the atlas times the grain of the city's layer"""
    for name, (layer, m) in BAKED.items():
        nt = m.node_tree
        if im is None or name not in mats: continue
        nt.nodes.clear(); L = nt.links.new; b = nt.nodes.new('ShaderNodeBsdfPrincipled'); o = nt.nodes.new('ShaderNodeOutputMaterial'); L(b.outputs[0], o.inputs[0]); b.inputs['Roughness'].default_value = .8
        t = nt.nodes.new('ShaderNodeTexImage'); t.image = im; u = nt.nodes.new('ShaderNodeUVMap'); u.uv_map = 'uv'; L(u.outputs[0], t.inputs[0]); c = t.outputs[0]; f = f'{TEX}/c_{int(min(layer, 33)):02d}.png'
        if layer > 5.5 and not 31.5 < layer < 32.5 and os.path.exists(f):
            from PIL import Image
            avg = np.asarray(Image.open(f).convert('RGB').resize((1, 1), Image.BOX), 'f4')[0, 0] / 255; avg = float((avg ** 2.2) @ np.array((.3, .55, .15)))
            sc = next(s for q, s in ((5.5, 2.6), (10.5, 2.4), (14.5, 1.5), (17.5, 1.8), (21.5, 2.2), (25.5, 2.6), (28.5, 2.0), (30.5, 3.0), (99, 1.5)) if layer < q)
            tc = nt.nodes.new('ShaderNodeTexCoord'); mp = nt.nodes.new('ShaderNodeMapping'); mp.inputs['Scale'].default_value = (1 / sc,) * 3; d = nt.nodes.new('ShaderNodeTexImage'); d.image = bpy.data.images.load(os.path.abspath(f), check_existing=True); d.projection = 'BOX'; d.projection_blend = .1
            L(tc.outputs['Object'], mp.inputs[0]); L(mp.outputs[0], d.inputs[0]); bw = nt.nodes.new('ShaderNodeRGBToBW'); L(d.outputs[0], bw.inputs[0])
            k = math2(nt, 'DIVIDE', bw.outputs[0], avg); k = math2(nt, 'ADD', math2(nt, 'MULTIPLY', k, .55), .45); k = math2(nt, 'MINIMUM', math2(nt, 'MAXIMUM', k, .6), 1.4); cc = nt.nodes.new('ShaderNodeCombineColor')
            for i in range(3): L(k, cc.inputs[i])
            c = mix(nt, c, cc.outputs[0], 1.0, 'MULTIPLY')
        L(c, b.inputs['Base Color'])
def light(night=False, sun=(.9, 0, 2.2)):
    S = bpy.context.scene; w = S.world or bpy.data.worlds.new('w'); S.world = w; w.use_nodes = True; b = w.node_tree.nodes['Background']; b.inputs[0].default_value = (.03, .045, .09, 1) if night else (.45, .62, .90, 1); b.inputs[1].default_value = .5 if night else .9
    for o in [o for o in bpy.data.objects if o.type == 'LIGHT']: bpy.data.objects.remove(o)
    l = bpy.data.lights.new('s', 'SUN'); l.energy = .12 if night else 3.6; l.color = (.6, .7, 1) if night else (1, .94, .84); l.angle = .01; o = bpy.data.objects.new('s', l); o.rotation_euler = sun; S.collection.objects.link(o)
    for m in bpy.data.materials:
        if 'night' in m: q = m.node_tree.nodes['Principled BSDF']; c = tuple(q.inputs['Base Color'].default_value) if m['night'] < -2.45 else (1, .78, .48, 1); q.inputs['Emission Color'].default_value = c; q.inputs['Emission Strength'].default_value = (1.2 if m['night'] > -2.45 else 2.2) if night else 0
def shot(file, loc, at, lens=35, size=(1100, 660), samples=24):
    S = bpy.context.scene; S.render.engine = 'CYCLES'; S.cycles.samples = samples; S.cycles.use_denoising = True; S.view_settings.view_transform = 'AgX'; S.view_settings.look = 'AgX - Medium High Contrast'
    cam = bpy.data.objects.get('cam')
    if not cam: cam = bpy.data.objects.new('cam', bpy.data.cameras.new('cam')); S.collection.objects.link(cam)
    S.camera = cam; cam.data.lens = lens; cam.data.clip_start = .05; cam.data.clip_end = 2000; cam.location = loc; cam.rotation_euler = (Vector(loc) - Vector(at)).to_track_quat('Z', 'Y').to_euler(); S.render.resolution_x, S.render.resolution_y = size
    S.render.image_settings.file_format = 'JPEG'; S.render.filepath = file; bpy.ops.render.render(write_still=True)
