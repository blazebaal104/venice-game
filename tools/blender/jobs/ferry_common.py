"""What the ferry's two models share: a mesh builder whose boards, poles and turned parts are laid along the strips of
ferry_wood.py's sheet, smooth normals by angle, the game's .mesh export and a small render studio."""
import bpy, math, random, struct, zlib, os, numpy as np
from mathutils import Vector, Matrix
tau = 2 * math.pi; R = random.Random(5); S = None; WOOD = None
ROWS = 16; LEN = 4.0          # strips in the sheet, metres of wood in its width
def start(woodpng):
    global S, WOOD
    bpy.ops.wm.read_factory_settings(use_empty=True); S = bpy.context.scene; WOOD = bpy.data.images.load(os.path.abspath(woodpng))
# colours the game paints at run time (render/Shaders uPaint marker colours): name -> marker rgb, how it looks in the renders
SLOTS = {'lacquer': ((1, 0, 1), -1.9, (.012, .012, .014)), 'bottom': ((0, 1, 1), -1.45, (.05, .05, .055)), 'ferro': ((1, 1, 0), -1.7, (.42, .43, .45))}
FLAT = {'brass': (-1.88, (.78, .55, .20)), 'iron': (-1.45, (.10, .095, .09)), 'steel': (-1.85, (.62, .64, .66)), 'velvet': (-1.05, (.33, .02, .035)), 'gold': (-1.9, (.86, .60, .18)), 'rope': (-1.05, (.42, .34, .22)), 'ropew': (-1.05, (.60, .56, .47)),
        'black': (-1.88, (.013, .013, .015)), 'blackm': (-1.25, (.02, .02, .021)), 'glass': (-1.6, (.9, .85, .6)), 'red': (-1.6, (.55, .03, .03)), 'white': (-1.5, (.82, .80, .74)), 'leaf': (-1.05, (.05, .16, .04)), 'green': (-1.5, (.018, .085, .05))}
class Obj:
    def __init__(s, name): s.name = name; s.v = []; s.f = []; s.uv = []; s.m = []
    def face(s, pts, uvs, m): o = len(s.v); s.v += [tuple(p) for p in pts]; s.f.append(tuple(range(o, o + len(pts)))); s.uv.append(uvs or [(0, 0)] * len(pts)); s.m.append(m)
    def grid(s, rows, m, uv=None, closed=False):
        """rows of points -> quads. uv(i, j) in metres along / across for wood; m a material or m(i, j)"""
        o = len(s.v); n = len(rows[0])
        for r in rows: s.v += [tuple(p) for p in r]
        for i in range(len(rows) - 1):
            for j in range(n if closed else n - 1):
                k = (j + 1) % n; s.f.append((o + i * n + j, o + i * n + k, o + (i + 1) * n + k, o + (i + 1) * n + j)); mm = m(i, j) if callable(m) else m; s.m.append(mm)
                s.uv.append([uv(i, j), uv(i, j + 1), uv(i + 1, j + 1), uv(i + 1, j)] if uv else [(0, 0)] * 4)
def wuv(row, u, v): return (min(.9995, max(.0005, u)), 1 - (row + min(.97, max(.03, v))) / ROWS)
def frame(d, up=(0, 0, 1)):
    d = Vector(d).normalized(); u = Vector(up); u = u - d * u.dot(d)
    if u.length < 1e-4: u = Vector((1, 0, 0)) - d * d.x
    u.normalize(); return d, u, d.cross(u)
def board(o, a, b, w, t, row, up=(0, 0, 1), ch=.006, lod=0, m=None, vr=(0, 1)):
    """a plank from a to b: [w] wide, [t] thick with its top face towards [up]; its long edges chamfered"""
    a = Vector(a); b = Vector(b); L = (b - a).length; d, u, s = frame(b - a, up); hw, ht = w / 2, t / 2; u0 = R.random() * max(0, 1 - L / LEN)
    if lod == 0 and ch: sec = [(-hw, -ht + ch), (-hw, ht - ch), (-hw + ch, ht), (hw - ch, ht), (hw, ht - ch), (hw, -ht + ch), (hw - ch, -ht), (-hw + ch, -ht)]
    else: sec = [(-hw, -ht), (-hw, ht), (hw, ht), (hw, -ht)]
    n = len(sec); ps = [[p + s * x + u * z for x, z in sec] for p in (a, b)]; row = row if m is None else 0
    va = [vr[0] + (vr[1] - vr[0]) * (x + hw) / w for x, z in sec]
    for j in range(n):
        k = (j + 1) % n; va0, va1 = va[j], va[k]
        if abs(va0 - va1) < 1e-6: va1 = va0 + min(.3, t / w) * (1 if va0 < .5 else -1)
        o.face([ps[0][j], ps[1][j], ps[1][k], ps[0][k]], [wuv(row, u0, va0), wuv(row, u0 + L / LEN, va0), wuv(row, u0 + L / LEN, va1), wuv(row, u0, va1)], m or ('w', row))
    for e, p in ((0, ps[0]), (1, ps[1])):
        q = [wuv(row, u0 + z * .5 / LEN + (L / LEN if e else 0), va[j]) for j, (x, z) in enumerate(sec)]; o.face(p[::-1] if e else p, q[::-1] if e else q, m or ('w', row))
def tube(o, pts, r, mat, seg=12, row=None, up=(0, 0, 1), caps=True, flat=None):
    """a pole or a rod along [pts]; r a number or r(t); [flat](t) squashes it across. Wood runs along it"""
    pts = [Vector(p) for p in pts]; n = len(pts); rr = r if callable(r) else (lambda t: r); L = [0]
    for i in range(1, n): L.append(L[-1] + (pts[i] - pts[i - 1]).length)
    rows = []; a = None; u0 = R.random() * max(0, 1 - L[-1] / LEN); v0 = R.random()
    for i, p in enumerate(pts):
        d = (pts[min(n - 1, i + 1)] - pts[max(0, i - 1)]).normalized()
        if a is None: _, a, _ = frame(d, up)
        a = (a - d * a.dot(d)).normalized(); b = d.cross(a); t = L[i] / max(1e-6, L[-1]); q = rr(t); fx = flat(t) if flat else (1, 1)
        rows.append([p + a * (math.cos(tau * k / seg) * q * fx[0]) + b * (math.sin(tau * k / seg) * q * fx[1]) for k in range(seg)])
    def uv(i, j): v = abs(((j / seg * 2 + v0) % 2) - 1); return wuv(row, u0 + L[i] / LEN, v)
    o.grid(rows, ('w', row) if row is not None else mat, uv if row is not None else None, True)
    if caps:
        for q, rev in ((0, False), (n - 1, True)):
            c = [wuv(row, u0 + .02 + .012 * math.cos(tau * k / seg), .5 + .4 * math.sin(tau * k / seg)) for k in range(seg)] if row is not None else None
            r0 = rows[q]; o.face(r0[::-1] if rev else r0, c[::-1] if (rev and c) else c, ('w', row) if row is not None else mat)
def lathe(o, prof, mat, at, axis=(0, 0, 1), seg=16):
    d, a, b = frame(axis, (1, 0, 0) if abs(axis[2]) > .9 else (0, 0, 1)); at = Vector(at); o.grid([[at + d * h + (a * math.cos(tau * k / seg) + b * math.sin(tau * k / seg)) * max(r, 1e-5) for k in range(seg)] for h, r in prof], mat, None, True)
def plate(o, outline, y0, y1, mat, at=(0, 0, 0), wood=None):
    """an outline in the x-z plane given thickness from y0 to y1"""
    A = Vector(at); f = [A + Vector((x, y1, z)) for x, z in outline]; b = [A + Vector((x, y0, z)) for x, z in outline]; n = len(f)
    q = (lambda x, z: wuv(wood, (z * 1.0 + .3) / LEN + .2, .5 + x * 1.6)) if wood is not None else (lambda x, z: (0, 0)); uv = [q(x, z) for x, z in outline]
    o.face(b, uv, mat); o.face(f[::-1], uv[::-1], mat)
    for i in range(n): k = (i + 1) % n; o.face([f[i], f[k], b[k], b[i]], [uv[i], uv[k], uv[k], uv[i]], mat)
def lashing(o, c, r, axis, turns, th=.011, mat=('c', 'rope'), seg=14, lod=0):
    if lod > 1: return
    d, a, b = frame(axis, (1, 0, 0)); c = Vector(c); n = int(turns * (seg if lod == 0 else 8)); tube(o, [c + d * (th * 1.9 * (k / n * turns - turns / 2)) + (a * math.cos(tau * turns * k / n) + b * math.sin(tau * turns * k / n)) * (r + th * .7) for k in range(n + 1)], th, mat, 6 if lod == 0 else 4)

MATS = {}
def material(m):
    if m in MATS: return MATS[m]
    x = bpy.data.materials.new(str(m)); x.use_nodes = True; b = x.node_tree.nodes['Principled BSDF']; k, v = m
    if k == 'w':
        t = x.node_tree.nodes.new('ShaderNodeTexImage'); t.image = WOOD; x.node_tree.links.new(t.outputs[0], b.inputs['Base Color']); b.inputs['Roughness'].default_value = .38 if v in (10, 11, 15) else .72
    else:
        code, rgb = (SLOTS[v][1], SLOTS[v][2]) if k == 's' else FLAT[v]; b.inputs['Base Color'].default_value = (*rgb, 1); g = min(1, -code - 1); b.inputs['Roughness'].default_value = .85 - .73 * g
        if v in ('brass', 'steel', 'gold', 'ferro', 'iron'): b.inputs['Metallic'].default_value = .85
    MATS[m] = x; return x
def build(o, auto=38):
    import bmesh
    me = bpy.data.meshes.new(o.name); names = []; idx = {}
    for m in o.m:
        if m not in idx: idx[m] = len(names); names.append(m)
    me.from_pydata(o.v, [], o.f); lay = me.uv_layers.new(name='uv')
    for p, uv, m in zip(me.polygons, o.uv, o.m):
        p.material_index = idx[m]; p.use_smooth = True
        for li, q in zip(p.loop_indices, uv): lay.data[li].uv = q
    for m in names: me.materials.append(material(m))
    bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=2e-5); bmesh.ops.dissolve_degenerate(bm, dist=1e-6, edges=bm.edges); bmesh.ops.recalc_face_normals(bm, faces=bm.faces); bm.to_mesh(me); bm.free()
    q = bpy.data.objects.new(o.name, me); q['names'] = [f'{a}|{b}' for a, b in names]; S.collection.objects.link(q); me.set_sharp_from_angle(angle=math.radians(auto)); return q
def export(q, path):
    me = q.data; me.calc_loop_triangles(); n = len(me.loop_triangles); li = np.zeros(n * 3, 'i4'); me.loop_triangles.foreach_get('loops', li); vi = np.zeros(len(me.loops), 'i4'); me.loops.foreach_get('vertex_index', vi)
    co = np.zeros(len(me.vertices) * 3, 'f4'); me.vertices.foreach_get('co', co); co = co.reshape(-1, 3); no = np.array([x.vector for x in me.corner_normals], 'f4'); uv = np.zeros(len(me.loops) * 2, 'f4'); me.uv_layers['uv'].data.foreach_get('uv', uv); uv = uv.reshape(-1, 2)
    mi = np.zeros(n, 'i4'); me.loop_triangles.foreach_get('material_index', mi); out = np.zeros((n * 3, 12), 'f4'); out[:, :3] = co[vi[li]]; out[:, 3:6] = no[li]
    for i, nm in enumerate(q['names']):
        k = np.repeat(mi == i, 3); a, b = nm.split('|')
        if a == 'w': out[k, 6] = uv[li][k, 0]; out[k, 7] = 1 - uv[li][k, 1]; out[k, 8] = 200; out[k, 9:12] = 1
        elif a == 's': out[k, 8] = SLOTS[b][1]; out[k, 9:12] = SLOTS[b][0]
        else: out[k, 8] = FLAT[b][0]; out[k, 9:12] = FLAT[b][1]
    out[:, :6] = np.round(out[:, :6], 4); open(path, 'wb').write(zlib.compress(struct.pack('>i', len(out)) + out.astype('>f4').tobytes(), 9)); print(os.path.basename(path), n, 'triangles', os.path.getsize(path) // 1024, 'KB'); return n
def studio(water=True, res=(1100, 720), samples=36):
    w = bpy.data.worlds.new('w'); S.world = w; w.use_nodes = True; bg = w.node_tree.nodes['Background']; bg.inputs[0].default_value = (.60, .72, .88, 1); bg.inputs[1].default_value = .85
    l = bpy.data.lights.new('s', 'SUN'); l.energy = 3.6; l.color = (1, .93, .82); l.angle = .02; q = bpy.data.objects.new('s', l); q.rotation_euler = (.75, .25, .7); S.collection.objects.link(q)
    g = bpy.data.meshes.new('g'); g.from_pydata([(-40, -40, 0), (40, -40, 0), (40, 40, 0), (-40, 40, 0)], [], [(0, 1, 2, 3)]); go = bpy.data.objects.new('water', g); S.collection.objects.link(go); gm = bpy.data.materials.new('g'); gm.use_nodes = True; b = gm.node_tree.nodes['Principled BSDF']; b.inputs['Base Color'].default_value = (.05, .13, .12, 1); b.inputs['Roughness'].default_value = .12
    n = gm.node_tree.nodes.new('ShaderNodeTexNoise'); n.inputs['Scale'].default_value = 5; bp = gm.node_tree.nodes.new('ShaderNodeBump'); bp.inputs['Strength'].default_value = .25; gm.node_tree.links.new(n.outputs[0], bp.inputs['Height']); gm.node_tree.links.new(bp.outputs[0], b.inputs['Normal']); g.materials.append(gm); go.hide_render = not water
    cam = bpy.data.cameras.new('c'); cam.clip_start = .02; co = bpy.data.objects.new('c', cam); S.collection.objects.link(co); S.camera = co; S.render.engine = 'CYCLES'; S.cycles.samples = samples; S.cycles.use_denoising = True; S.view_settings.view_transform = 'AgX'; S.render.resolution_x, S.render.resolution_y = res
def shot(path, loc, at, lens=40):
    c = S.camera; c.location = loc; c.rotation_euler = (Vector(loc) - Vector(at)).to_track_quat('Z', 'Y').to_euler(); c.data.lens = lens; S.render.filepath = os.path.abspath(path); bpy.ops.render.render(write_still=True)
