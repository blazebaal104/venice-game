"""One person of the quays made from a MetaHuman of the game: brought on to the crowd's skeleton, dressed for December in clothes modelled here on the body itself (a jacket or a coat, trousers, shoes: thick shells with
quilting, lapels, pockets and folds, baked on to a light mesh), the hair as a solid head of hair with its strands baked on. Three levels.
Usage: python3 folk.py ASSETS NAME OUT.npz [look]     (one body at a time: tools/town/crowd.py puts them together)"""
from scipy.ndimage import grey_closing
import bpy, bmesh, sys, os, math, zlib, numpy as np
from mathutils import Vector, Matrix
from mathutils.bvhtree import BVHTree
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import moves as M, chr_read
from PIL import Image, ImageFilter
SKIN, TOP, BOTTOM, SHOES, HAIR, COAT, TRIM = range(7); S = 512; SW = 1024
# where each thing is on the sheet: u0, v0 (from the top), w, h in pixels
T = dict(face=(0, 0, 208, 208), hair=(208, 0, 176, 208), eye=(384, 0, 32, 32), hand=(384, 32, 128, 64), shoe=(416, 0, 96, 32), legs=(384, 96, 128, 176), jacket=(0, 208, 384, 304), coat=(512, 0, 384, 304), summer=(512, 304, 320, 208), skin=(384, 272, 128, 48))
MAP = {'pelvis': 'Pelvis', 'spine_01': 'Pelvis', 'spine_02': 'Spine', 'spine_03': 'Spine1', 'spine_04': 'Spine2', 'spine_05': 'Spine2', 'neck_01': 'Neck', 'neck_02': 'Neck', 'head': 'Head', 'root': 'Pelvis'}
for a, b in (('l', 'L '), ('r', 'R ')): MAP.update({'clavicle_' + a: b + 'Clavicle', 'upperarm_' + a: b + 'UpperArm', 'lowerarm_' + a: b + 'Forearm', 'hand_' + a: b + 'Hand', 'thigh_' + a: b + 'Thigh', 'calf_' + a: b + 'Calf', 'foot_' + a: b + 'Foot', 'ball_' + a: b + 'Toe0'}); [MAP.__setitem__(f'{f}_0{k}_{a}', b + 'Hand') for f in ('thumb', 'index', 'middle', 'ring', 'pinky') for k in (1, 2, 3)]
AT = {'Pelvis': 'pelvis', 'Spine': 'spine_02', 'Spine1': 'spine_03', 'Spine2': 'spine_05', 'Neck': 'neck_01', 'Head': 'head'}
for a, b in (('l', 'L '), ('r', 'R ')): AT.update({b + 'Clavicle': 'clavicle_' + a, b + 'UpperArm': 'upperarm_' + a, b + 'Forearm': 'lowerarm_' + a, b + 'Hand': 'hand_' + a, b + 'Thigh': 'thigh_' + a, b + 'Calf': 'calf_' + a, b + 'Foot': 'foot_' + a, b + 'Toe0': 'ball_' + a})
nm = lambda v: v / np.maximum(1e-9, np.linalg.norm(v, axis=-1, keepdims=True))
def rotm(a, b):
    q = M.between(a, b); return np.stack([M.qr(q, e) for e in np.eye(3)], 1)
def bring(name, assets, rest):
    """the MetaHuman's parts, standing as the crowd's skeleton stands at rest: [(kind, place, weights on the 22 bones, uv, triangles, picture)]"""
    bb, J, P, C = chr_read.load(f'{assets}/characters/mhp_{name}.chr'); jn = [j[0] for j in J]; R = np.array([j[2] for j in J]); src = np.array([R[jn.index(AT[n])][:3, 3] for n in M.J]); par = [j[1] for j in J]; to = np.array([M.J.index(MAP[n]) for n in jn])
    # the fingers bent a little, about their own knuckles, each with its own bone's sideways axis
    curl = [np.eye(4) for _ in J]
    for i, n in enumerate(jn):
        if n[:5] in ('thumb', 'index', 'middl', 'ring_', 'pinky'):
            a = n[-1]; up = curl[par[i]] if '_01_' not in n else np.eye(4); o = R[i][:3, 3]; h = R[jn.index('hand_' + a)][:3, 3]; k = R[jn.index('middle_01_' + a)][:3, 3]; f = nm(k - h); ac = nm(R[jn.index('pinky_01_' + a)][:3, 3] - R[jn.index('index_01_' + a)][:3, 3]); palm = np.cross(f, ac) * (1 if a == 'l' else -1); inward = np.array([-1.0 if a == 'l' else 1.0, 0, 0]); palm = palm if np.dot(palm, inward) > 0 else -palm
            an = math.radians(10 if 'thumb' in n else 22); ax = nm(np.cross(f, palm)); q = M.axis(ax, an); m = np.eye(4); m[:3, :3] = np.stack([M.qr(q, e) for e in np.eye(3)], 1); m[:3, 3] = o - m[:3, :3] @ o; curl[i] = up @ m
    curl = np.array(curl); mv = []
    CH = {7: 8, 8: 9, 15: 16, 16: 17, 10: 11, 11: 12, 18: 19, 19: 20, 0: None}
    rots = {}
    for j in range(M.N):
        if j in (7, 8, 15, 16, 10, 11, 18, 19): c = CH[j]; rots[j] = rotm(src[c] - src[j], rest[c] - rest[j])
        elif j in (9, 17): rots[j] = rots[j - 1]
        else: rots[j] = np.eye(3)
    out = []
    for p in P:
        v = p['v']; w = v['w'].astype(float) / 255; w /= w.sum(1, keepdims=True); hp = np.concatenate([v['p'].astype(float), np.ones((len(v), 1))], 1); pos = np.einsum('nk,nkab,nb->na', w, curl[v['j']], hp)[:, :3]; wj = np.zeros((len(v), M.N)); np.add.at(wj, (np.arange(len(v))[:, None], to[v['j']]), w); q = np.zeros_like(pos)
        for j in range(M.N):
            k = wj[:, j:j + 1]
            if not (k > 0).any(): continue
            d = pos - src[j]
            if j in CH and CH.get(j) and j not in (0,):       # as long as the skeleton's bone
                c = CH[j]; b = nm(src[c] - src[j]); ln = np.linalg.norm(rest[c] - rest[j]) / np.linalg.norm(src[c] - src[j]); t = (d @ b)[:, None]; d = d + b * t * (ln - 1)
            q += k * (d @ rots[j].T + rest[j])
        out.append((p['kind'], q, wj, v['uv'].astype(float) - np.floor(v['uv'][:1].astype(float)), p['i'].reshape(-1, 3), p['tex'][0]))
    return out
def ob(name, V, F, uv=None):
    me = bpy.data.meshes.new(name); me.from_pydata(np.asarray(V, float).tolist(), [], [[int(i) for i in f] for f in F]); me.validate(); o = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(o)
    if uv is not None and len(me.polygons) == len(F): l = me.uv_layers.new(name='uv'); l.data.foreach_set('uv', np.asarray(uv)[np.asarray(F)].reshape(-1))
    me.polygons.foreach_set('use_smooth', [True] * len(me.polygons)); return o
def outward(o): b = bmesh.new(); b.from_mesh(o.data); bmesh.ops.recalc_face_normals(b, faces=b.faces[:]); b.to_mesh(o.data); b.free(); return o
def mod(o, kind, **k):
    m = o.modifiers.new(kind, kind); [setattr(m, a, b) for a, b in k.items()]; bpy.context.view_layer.objects.active = o; bpy.ops.object.modifier_apply(modifier=m.name)
def arr(o):
    me = o.data; v = np.zeros(len(me.vertices) * 3); me.vertices.foreach_get('co', v); n = np.zeros(len(me.vertices) * 3); me.vertices.foreach_get('normal', n); return v.reshape(-1, 3), n.reshape(-1, 3)
def put(o, v): o.data.vertices.foreach_set('co', np.asarray(v).ravel()); o.data.update()
def tris(o): o.data.calc_loop_triangles(); t = np.zeros(len(o.data.loop_triangles) * 3, int); o.data.loop_triangles.foreach_get('vertices', t); return t.reshape(-1, 3)
def cut(o, at, n, keep_boundary=True):
    """what lies on the side [n] points to goes"""
    b = bmesh.new(); b.from_mesh(o.data); bmesh.ops.bisect_plane(b, geom=b.verts[:] + b.edges[:] + b.faces[:], plane_co=Vector(at), plane_no=Vector(n), clear_outer=True); b.to_mesh(o.data); b.free()
def sm(a, b, x): t = np.clip((x - a) / (b - a), 0, 1); return t * t * (3 - 2 * t)
def join(l):
    for o in bpy.context.selected_objects: o.select_set(False)
    [o.select_set(True) for o in l]; bpy.context.view_layer.objects.active = l[0]; bpy.ops.object.join(); return l[0]
class Dress:
    """clothes from the body: a shell round the parts asked for, thick, closed, relaxed"""
    def __init__(s, V, W, F, rest, female): s.V, s.W, s.F, s.rest, s.female = V, W, F, rest, female; me = ob('b', V, F); s.N = arr(me)[1]; s.tree = BVHTree.FromPolygons(V.tolist(), F.tolist()); s.body = me
    def shell(s, sel, thick, vox=0.014, extra=(), soft=10):
        f = s.F[sel[s.F].all(1)]; u, inv = np.unique(f, return_inverse=True); P = s.V[u] + s.N[u] * thick[u][:, None]; o = ob('g', P, inv.reshape(-1, 3)); mod(o, 'SOLIDIFY', thickness=0.02, offset=-1.0); l = [o] + [ob('x', *e) for e in extra]; o = join(l) if len(l) > 1 else l[0]
        mod(o, 'REMESH', mode='VOXEL', voxel_size=vox, use_smooth_shade=True); mod(o, 'SMOOTH', factor=0.6, iterations=soft); b = bmesh.new(); b.from_mesh(o.data); seen = set(); best = []
        for v in b.verts:           # only the outer skin: the biggest piece
            if v in seen: continue
            st = [v]; seen.add(v); c = [v]
            while st:
                a = st.pop()
                for e in a.link_edges:
                    w = e.other_vert(a)
                    if w not in seen: seen.add(w); st.append(w); c.append(w)
            if len(c) > len(best): best = c
        k = set(best); bmesh.ops.delete(b, geom=[v for v in b.verts if v not in k], context='VERTS'); b.to_mesh(o.data); b.free(); return o
    def skin(s, o):
        """the lining goes: what looks at the body, and what the shell hides"""
        b = bmesh.new(); b.from_mesh(o.data); b.normal_update(); t = BVHTree.FromBMesh(b); dead = []
        for f in b.faces:
            c = f.calc_center_median(); q, m, _, d = s.tree.find_nearest(c); lining = m is not None and d < .09 and f.normal.dot(c - q) < 0 and f.normal.dot(m) < .1
            hits = 0
            if not lining:
                h = t.ray_cast(c + f.normal * .0015, f.normal, .05); hits = h[0] is not None and h[3] < .03 and b.faces[h[2]].normal.dot(f.normal) < -.6 if b.faces.ensure_lookup_table() is None else False
            if lining or hits: dead.append(f)
        bmesh.ops.delete(b, geom=dead, context='FACES'); lone = [v for v in b.verts if not v.link_faces]; bmesh.ops.delete(b, geom=lone, context='VERTS')
        # crumbs
        seen = set(); piece = []
        for v in b.verts:
            if v in seen: continue
            st = [v]; seen.add(v); c = [v]
            while st:
                a = st.pop()
                for e in a.link_edges:
                    w = e.other_vert(a)
                    if w not in seen: seen.add(w); st.append(w); c.append(w)
            piece.append(c)
        big = max(map(len, piece)); bmesh.ops.delete(b, geom=[v for c in piece if len(c) < big * .12 for v in c], context='VERTS'); b.to_mesh(o.data); b.free()
    def out(s, o, gap):
        """nowhere nearer to the body than [gap]"""
        v, n = arr(o)
        for i, p in enumerate(v):
            q, m, _, d = s.tree.find_nearest(Vector(p))
            if q is None: continue
            t = (Vector(p) - q).dot(m)
            if t < gap: v[i] = np.array(q + m * gap)
        put(o, v)
def noise(p, f, seed=0):
    r = np.random.default_rng(seed); out = np.zeros(len(p))
    for k in range(5): d = nm(r.normal(size=3)); out += np.sin(p @ d * f * (0.7 + 0.25 * k) + r.random() * 6.28)
    return out / 5
def upper(D, long, style):
    """the jacket or the coat, much finer than what is drawn: its folds and seams are baked"""
    r = D.rest; V, W = D.V, D.W; arm = W[:, [7, 8, 15, 16]].sum(1); hand = W[:, [9, 17]].sum(1); trunk = W[:, [0, 1, 2, 3, 6, 14]].sum(1); puffy = style == 'puffer'
    hem = (0.58 if long and not puffy else 0.68) if long else r[0][2] - (0.10 if puffy else 0.17); neck = r[4][2] + 0.035; sel = (trunk + arm + W[:, 4] * 0.9 + W[:, [10, 18]].sum(1) > 0.5) & (hand < 0.6) & (V[:, 2] < neck + 0.05) & (V[:, 2] > hem - 0.02 if not long else V[:, 2] > r[0][2] - 0.25)
    t = np.full(len(V), 0.011 if puffy else 0.007); t += 0.007 * (trunk > 0.5) * sm(r[2][2], r[0][2], V[:, 2]) + (0.012 if puffy else 0.004) * (arm > 0.5)
    extra = []
    if long or not puffy:        # the skirt: rings from the waist down, round both legs, wider to the hem
        z1 = r[1][2] + 0.04; rows = []; n = 40
        for z in np.linspace(z1, hem - 0.03, 16):
            m = (np.abs(V[:, 2] - max(z, r[0][2] - 0.12)) < 0.03) & (hand < 0.1) & (arm < 0.1); c = V[m]; k = (z1 - z); rx = np.abs(c[:, 0]).max() + 0.028 + 0.035 * k; y0, y1 = c[:, 1].min(), c[:, 1].max(); rows.append((rx, (y0 + y1) / 2, (y1 - y0) / 2 + 0.030 + 0.055 * k, z))
        rows = [(max(q[0] for q in rows[max(0, i - 2):i + 1]), *q[1:]) for i, q in enumerate(rows)]; P = [((abs(math.sin(a)) ** 0.9) * math.copysign(1, math.sin(a)) * a0, y + b0 * math.cos(a), z) for a0, y, b0, z in rows for a in np.linspace(0, 2 * math.pi, n, endpoint=False)]; f = [(i * n + j, i * n + (j + 1) % n, (i + 1) * n + (j + 1) % n, (i + 1) * n + j) for i in range(len(rows) - 1) for j in range(n)]; f += [tuple(range(n))[::-1], tuple((len(rows) - 1) * n + j for j in range(n))]; extra.append((P, f))
    o = D.shell(sel, t, extra=extra, soft=16 if puffy else 26); cut(o, (0, 0, hem), (0, 0, -1)); cut(o, (0, 0, neck + (0.0 if puffy else -0.01)), (0, 0, 1))
    for a, h in ((8, 9), (16, 17)): d = nm(r[h] - r[a]); cut(o, r[h] + d * 0.012, d)
    D.skin(o)
    mod(o, 'SUBSURF', levels=1, render_levels=1); D.out(o, 0.012); v, n = arr(o); v0 = v.copy()
    # how far along what: the trunk by height, the sleeves along the arm
    side = np.where(v[:, 0] > 0, 0, 1); al = np.zeros(len(v)); isarm = np.zeros(len(v))
    from scipy.spatial import cKDTree
    kd = cKDTree(V); _, i = kd.query(v, k=6); aw = arm[i].mean(1); isarm = sm(0.45, 0.75, aw); L = {}
    for q, (a, f, h) in enumerate(((7, 8, 9), (15, 16, 17))):
        A, B, C = r[a], r[f], r[h]; t1 = np.clip(((v - A) @ nm(B - A)), -0.1, np.linalg.norm(B - A)); t2 = np.clip(((v - B) @ nm(C - B)), 0, 1); al = np.where(side == q, t1 + t2, al)
    x = np.where(isarm > 0.5, al, r[4][2] - v[:, 2]); el = np.exp(-((al - 0.29) / 0.09) ** 2) * isarm; cr = np.exp(-(np.abs(al - 0.02) / 0.05) ** 2) * isarm
    if puffy: b = 0.062; w = np.abs(np.sin(np.pi * (x + 0.004 * noise(v, 60, 2)) / b)); d = 0.013 * w ** 0.55 - 0.008 + 0.0022 * noise(v, 210, 5) * (1.2 - w); v = v + n * d[:, None]
    else:
        fold = 0.005 * noise(v * [1, 1, 0.35], 42, 3) * (0.5 + 0.5 * sm(r[2][2] + .1, hem, v[:, 2])); wr = 0.0032 * np.sin(al * 150 + 2.5 * noise(v, 30, 7)) * el + 0.002 * np.sin(al * 120 + v[:, 1] * 40) * cr
        if long: a = np.arctan2(v[:, 0], v[:, 1]); fold += 0.010 * np.sin(a * 9 + 1.3 * noise(v * [1, 1, .1], 9, 4)) * sm(r[1][2] - .05, hem, v[:, 2]) * (1 - isarm)
        v = v + n * (fold + wr)[:, None]
    put(o, v); parts = [o]; tree = BVHTree.FromPolygons(v.tolist(), [p.vertices[:] for p in o.data.polygons])
    def on(x, z, lift=0.004, back=False):       # the place on the front at (x, z)
        h, m, _, _ = tree.ray_cast(Vector((x, 0.6 if back else -0.6, z)), Vector((0, -1 if back else 1, 0)))
        if h is None and not back:          # above the edge of the neck: back towards it, not out in the air
            for k in range(1, 14):
                h, m, _, _ = tree.ray_cast(Vector((x * (1 - .03 * k), -0.6, z - .012 * k)), Vector((0, 1, 0)))
                if h: h = Vector((x, h[1] + .012 * k * .75, z)); break
        return (np.array(h) + np.array(m) * lift, np.array(m)) if h else (np.array([x, r[3][1] - .12, z]), np.array([0, -1.0, 0]))
    def strip(pts, wd, th):           # a raised band along points on the front: zips, seams, flaps
        P = []; F = []
        for k, (x, z) in enumerate(pts):
            x1, z1 = pts[min(k + 1, len(pts) - 1)]; x0, z0 = pts[max(k - 1, 0)]; dx, dz = x1 - x0, z1 - z0; l = math.hypot(dx, dz); ux, uz = -dz / l, dx / l
            for e, li in ((-1, -.004), (-1, th), (1, th), (1, -.004)): P.append(on(x + ux * wd / 2 * e, z + uz * wd / 2 * e, li)[0])
        for k in range(len(pts) - 1): F += [(k * 4 + q, k * 4 + (q + 1) % 4, k * 4 + 4 + (q + 1) % 4, k * 4 + 4 + q) for q in range(4)]
        F += [(3, 2, 1, 0), tuple(len(P) - 4 + q for q in range(4))]; parts.append(outward(ob('s', P, F)))
    top = neck - 0.02; zz = np.linspace(top - (0 if puffy else .20), hem + 0.004, 26)
    def patch(poly, th):               # a flat piece lying on the front: a lapel, a pocket's flap
        n0 = len(poly); P = [on(x, z, th)[0] for x, z in poly] + [on(x, z, -.004)[0] for x, z in poly]; c = np.mean(poly, 0); P.append(on(c[0], c[1], th * 1.15)[0]); F = [(i, (i + 1) % n0, 2 * n0) for i in range(n0)] + [((i + 1) % n0, i, n0 + i, n0 + (i + 1) % n0) for i in range(n0)]; parts.append(outward(ob('p', P, F)))
    def collar(r0, h, lean, th, open_=0.0):  # stands round the neck, open in front
        P = []; F = []; n = 28; c = r[4]
        for lv in range(5):
            u = lv / 4
            for j in range(n + 1):
                a = -math.pi + open_ + (2 * math.pi - 2 * open_) * j / n; rr = r0 + lean * u + th * math.sin(math.pi * u) * 1.0; front = 0.5 + 0.5 * math.cos(a); P.append((math.sin(a) * rr * 1.02, c[1] + .012 - math.cos(a + math.pi) * rr * 1.10 * (1 if True else 0) , neck - 0.03 + h * u - 0.018 * (1 - front)))
        for lv in range(4): F += [(lv * (n + 1) + j, lv * (n + 1) + j + 1, (lv + 1) * (n + 1) + j + 1, (lv + 1) * (n + 1) + j) for j in range(n)]
        q = outward(ob('c', P, F)); mod(q, 'SOLIDIFY', thickness=th, offset=1.0); mod(q, 'SUBSURF', levels=1, render_levels=1); parts.append(q)
    if puffy:
        strip([(0, z) for z in zz], 0.020, 0.011); collar(0.078, 0.075, 0.012, 0.020, 0.10); [strip([(s * (0.055 + .10 * u), r[1][2] + .11 - .13 * u) for u in np.linspace(0, 1, 6)], 0.012, 0.004) for s in (-1, 1)]
        # a hood lying on the back
        P = []; F = []; n = 18
        for lv, (rr, zz_, yy) in enumerate(((.105, neck - .045, .045), (.128, neck - .02, .075), (.125, neck + .025, .085), (.100, neck + .045, .070), (.075, neck + .02, .045))):
            for j in range(n + 1): a = -1.9 + 3.8 * j / n; P.append((math.sin(a) * rr, r[4][1] - .02 + math.cos(a) * rr * .9 + yy * .55, zz_ - .035 * (1 - math.cos(a)) * .5))
        for lv in range(4): F += [(lv * (n + 1) + j, (lv + 1) * (n + 1) + j, (lv + 1) * (n + 1) + j + 1, lv * (n + 1) + j + 1) for j in range(n)]
        h = outward(ob('h', P, F)); mod(h, 'SOLIDIFY', thickness=0.022, offset=0.0); mod(h, 'SUBSURF', levels=1, render_levels=1); parts.append(h)
    else:
        strip([(0.018, z) for z in zz], 0.010, 0.0035); w = .105 if long else .095
        for s in (-1, 1): patch([(s * .035, top + .005), (s * w, top - .055), (s * (w + .012), top - .075), (s * (w - .02), top - .10), (s * w * .72, top - .17), (s * .012, top - .235), (s * .008, top - .20)], .008); patch([(s * .085, r[1][2] + .01), (s * .175, r[1][2] + .03), (s * .178, r[1][2] - .02), (s * .088, r[1][2] - .04)], .005)
        collar(0.074, 0.052, 0.022, 0.009, 0.42)
        for k in range(3 if not long else 4):
            for s in ((1,) if style != 'double' else (-1, 1)): p, m = on(s * (.045 if style == 'double' else .002), top - .27 - .105 * k, .004); bpy.ops.mesh.primitive_cylinder_add(vertices=12, radius=.012, depth=.007, location=p, rotation=Vector(m).to_track_quat('Z', 'Y').to_euler()); q = bpy.context.object; q.name = 'button'; parts.append(q)
    cuffs = []
    for a, h in ((8, 9), (16, 17)):
        d = nm(r[h] - r[a]); c = r[h] + d * -.004; near = v0[np.linalg.norm(v0 - c, axis=1) < .09]; e = near - c; e = e - (e @ d)[:, None] * d; R0 = np.median(np.linalg.norm(e, axis=1)) if len(e) else .045; q = Vector(d).to_track_quat('Z', 'Y'); bpy.ops.mesh.primitive_torus_add(major_radius=float(np.clip(R0, .036, .058)), minor_radius=.007 if not puffy else .011, major_segments=24, minor_segments=8, location=c, rotation=q.to_euler()); parts.append(bpy.context.object)
    return parts, hem, neck
def lower(D, female, slim):
    r = D.rest; V, W = D.V, D.W; leg = W[:, [10, 11, 18, 19, 0]].sum(1); an = r[12][2]; sel = (leg > 0.5) & (V[:, 2] > an - .055) & (V[:, 2] < r[1][2] + .06); wide = .007 + (.012 if slim else .016) * sm(r[11][2] + .05, an, V[:, 2]) + .006 * sm(r[10][2], r[11][2], V[:, 2])
    o = D.shell(sel, wide, vox=.013, soft=6); cut(o, (0, 0, an - .035), (0, 0, -1)); cut(o, (0, 0, r[1][2] + .05), (0, 0, 1)); D.skin(o); mod(o, 'SUBSURF', levels=1, render_levels=1); v, n = arr(o); kn = np.exp(-((v[:, 2] - r[11][2]) / .10) ** 2); st = sm(an + .16, an + .02, v[:, 2])
    v = v + n * (.0034 * noise(v * [.8, .8, 1.5] + v[:, [2, 0, 1]] * [.5, .5, .4], 34, 3) * (.25 + kn * .7 + st) + .0026 * noise(v * [1, 1, .3], 40, 9))[:, None]; put(o, v); return o
def shoes(D, female):
    r = D.rest; V, W = D.V, D.W; out = []
    for f, t in ((12, 13), (20, 21)):
        sel = (W[:, [f - 1, f, t]].sum(1) > .5) & (V[:, 2] < r[f][2] + .125); th = np.full(len(V), .010); o = D.shell(sel, th, vox=.007, soft=12); v, _ = arr(o); lo = v[:, 2].min(); x0, x1 = v[:, 0].min(), v[:, 0].max(); y0, y1 = v[:, 1].min(), v[:, 1].max(); v[:, 2] = np.maximum(v[:, 2], .012); put(o, v); cut(o, (0, 0, r[f][2] + .045), (0, 0, 1)); D.skin(o); v, _ = arr(o)
        # the sole: the foot's outline, 22 mm
        q = v[v[:, 2] < .05]; from_ = []; c = q.mean(0); n = 26
        for j in range(n): a = 2 * math.pi * j / n; d = np.array([math.cos(a), math.sin(a)]); from_.append(c[:2] + d * ((q[:, :2] - c[:2]) @ d).max() * .945)
        # (support points of a convex outline)
        P = [(p[0], p[1], .001) for p in from_] + [(p[0] * 1.0, p[1], .024) for p in from_]; F = [tuple(range(n))[::-1], tuple(range(n, 2 * n))] + [(j, (j + 1) % n, n + (j + 1) % n, n + j) for j in range(n)]; s = outward(ob('sole', P, F)); out.append(join([o, s]))
    return out
def mane(parts, face):
    """the hair's cards as one solid head of hair"""
    P = np.concatenate([p[1] for p in parts]); F = []; b = 0
    for p in parts: F.append(p[4] + b); b += len(p[1])
    o = ob('h', P, np.concatenate(F)); mod(o, 'SOLIDIFY', thickness=.007, offset=0.0); mod(o, 'REMESH', mode='VOXEL', voxel_size=.0065, use_smooth_shade=True); mod(o, 'SMOOTH', factor=.6, iterations=5); return o
def light(o, n):
    """thinned to n triangles"""
    k = len(tris(o)); q = o.copy(); q.data = o.data.copy(); bpy.context.scene.collection.objects.link(q); mod(q, 'TRIANGULATE')
    if k > n: mod(q, 'DECIMATE', ratio=n / k, use_collapse_triangulate=True)
    return q
def unwrap(o, margin=.012):
    for a in bpy.context.selected_objects: a.select_set(False)
    o.select_set(True); bpy.context.view_layer.objects.active = o
    while o.data.uv_layers: o.data.uv_layers.remove(o.data.uv_layers[0])
    o.data.uv_layers.new(name='uv'); bpy.ops.object.mode_set(mode='EDIT'); bpy.ops.mesh.select_all(action='SELECT'); bpy.ops.uv.smart_project(angle_limit=math.radians(80), island_margin=margin, area_weight=.2); bpy.ops.object.mode_set(mode='OBJECT')
def baked(high, low, w, h, colour=None, ext=.03):
    """what the fine one looks like in an even light, and its own shades, on the light one: grey (or colour) picture"""
    s = bpy.context.scene; s.render.engine = 'CYCLES'; s.cycles.samples = 24; s.cycles.use_denoising = False; s.render.bake.use_selected_to_active = True; s.render.bake.cage_extrusion = ext; s.render.bake.max_ray_distance = ext * 2.2; s.render.bake.margin = 6
    im = bpy.data.images.new('b', w, h, float_buffer=False); im.colorspace_settings.name = 'Non-Color'; m = bpy.data.materials.new('l'); m.use_nodes = True; t = m.node_tree.nodes.new('ShaderNodeTexImage'); t.image = im; m.node_tree.nodes.active = t; low.data.materials.clear(); low.data.materials.append(m); got = {}
    hide = [o for o in bpy.data.objects if o not in high and o is not low]; [setattr(o, 'hide_render', True) for o in hide]
    for o in high: o.hide_render = False
    low.hide_render = False
    for kind in (['AO'] if colour is None else ['EMIT']):
        for a in bpy.context.selected_objects: a.select_set(False)
        [o.select_set(True) for o in high]; low.select_set(True); bpy.context.view_layer.objects.active = low; bpy.ops.object.bake(type=kind); a = np.array(im.pixels[:]).reshape(h, w, 4)[::-1, :, :3].copy(); got[kind] = a
    if colour is None:          # the light from above on its small shapes: from the fine one's normals
        s.render.bake.normal_space = 'OBJECT'; [o.select_set(True) for o in high]; low.select_set(True); bpy.context.view_layer.objects.active = low; bpy.ops.object.bake(type='NORMAL'); nf = np.array(im.pixels[:]).reshape(h, w, 4)[::-1, :, :3] * 2 - 1; s.render.bake.use_selected_to_active = False
        for o in high: o.select_set(False)
        bpy.ops.object.bake(type='NORMAL'); nl = np.array(im.pixels[:]).reshape(h, w, 4)[::-1, :, :3] * 2 - 1; rel = (nf - nl); up = rel[..., 2] * .55 - rel[..., 1] * .25; ao = got['AO'].mean(-1); g = np.clip(.18 + .82 * ao, 0, 1) * np.clip(1 + up, .35, 1.7); return g
    return got['EMIT']
def group(o, V, W, k=8):
    from scipy.spatial import cKDTree
    v, n = arr(o); d, i = cKDTree(V).query(v, k=k); q = 1 / (d + .006) ** 2; return (W[i] * q[..., None]).sum(1) / q.sum(1)[:, None]
def tile(uv, t): x, y, w, h = T[t]; return np.stack([(x + 1.5 + uv[:, 0] * (w - 3)) / SW, (y + 1.5 + (1 - uv[:, 1]) * (h - 3)) / S], 1)
def take(o, W, kind, t):
    """a mesh's corners as single vertices: place, normal, uv on the sheet, weights, kind, triangles"""
    me = o.data; me.calc_loop_triangles(); v, n = arr(o); lt = np.zeros(len(me.loop_triangles) * 3, int); me.loop_triangles.foreach_get('loops', lt); vt = np.zeros(len(lt), int); me.loop_triangles.foreach_get('vertices', vt); luv = np.zeros(len(me.loops) * 2); me.uv_layers[0].data.foreach_get('uv', luv); luv = luv.reshape(-1, 2)[lt]
    rec = np.concatenate([vt[:, None], np.round(luv * 4096).astype(int)], 1); u, fi, iv = np.unique(rec, axis=0, return_index=True, return_inverse=True); a = vt[fi]; return v[a], n[a], tile(luv[fi], t) if t else luv[fi], W[a], np.full(len(a), kind), iv.reshape(-1, 3)
def plus(l):
    o = [[], [], [], [], [], []]; b = 0
    for q in l:
        for k in range(5): o[k].append(q[k])
        o[5].append(q[5] + b); b += len(q[0])
    return [np.concatenate(k) for k in o]
STYLE = dict(ada=('puffer', 'coat'), aera=('coat', 'puffer'), celeste=('coat', 'coat'), jelena=('puffer', 'coat'), sunita=('coat', 'puffer'), vivian=('puffer', 'coat'), grace=('coat', 'coat'), lani=('puffer', 'puffer'), bo=('puffer', 'coat'), dominic=('coat', 'double'), jorge=('puffer', 'coat'), lorenzo=('coat', 'coat'), mateo=('puffer', 'puffer'), orlando=('coat', 'double'), victor=('puffer', 'coat'), walter=('coat', 'puffer'))
WOMEN = ['ada', 'aera', 'celeste', 'jelena', 'sunita', 'vivian', 'grace', 'lani']; MEN = ['bo', 'dominic', 'jorge', 'lorenzo', 'mateo', 'orlando', 'victor', 'walter']
def make(name, assets, rest):
    female = name in WOMEN; bpy.ops.wm.read_factory_settings(use_empty=True); w = bpy.data.worlds.new('w'); bpy.context.scene.world = w; P = bring(name, assets, rest); tex = assets + '/characters/tex/'; body = [p for p in P if p[0] == 2][0]; face = [p for p in P if p[0] == 1][0]; eyes = [p for p in P if p[0] == 4]; hair = [p for p in P if p[0] == 6]
    sheet = np.full((S, SW, 3), 90.0)
    def paint(a, t): x, y, w, h = T[t]; sheet[y:y + h, x:x + w] = np.asarray(Image.fromarray(np.clip(a, 0, 255).astype(np.uint8)).resize((w, h), Image.LANCZOS)).reshape(h, w, 3)
    paint(np.asarray(Image.open(tex + face[5]).convert('RGB')), 'face'); paint(np.asarray(Image.open(tex + eyes[0][5]).convert('RGB')), 'eye')
    bt = Image.open(tex + body[5]).convert('RGB'); hw = body[2][:, [9, 17]].sum(1) > .5; hu = body[3][hw]; lo, hi = hu.min(0), hu.max(0); paint(np.asarray(bt.crop((int(lo[0] * bt.width), int(lo[1] * bt.height), max(int(lo[0] * bt.width) + 4, int(hi[0] * bt.width)), max(int(lo[1] * bt.height) + 4, int(hi[1] * bt.height))))), 'hand')
    # the dress stands on body and head's base together
    # (the MetaHuman has no trunk under its clothes: its shirt and trousers stand in for it)
    cl = [body] + [p for p in P if p[0] in (7, 8)]; off = np.cumsum([0] + [len(p[1]) for p in cl]); D = Dress(np.concatenate([p[1] for p in cl]), np.concatenate([p[2] for p in cl]), np.concatenate([p[4] + o for p, o in zip(cl, off)]), rest, female); L = [[], [], []]; J = {}
    def levels(o, W, kind, t, ns, tr=None):
        for l, n in enumerate(ns):
            if n: q = o if l == 0 and tr else light(o, n); L[l].append((q, W, kind, t))
    res = {}
    # hands and neck: the body's own skin where it shows
    def skinpart(sel, ns, t, lo, hi):
        f = body[4][sel[body[4]].all(1)]; u, inv = np.unique(f, return_inverse=True); uv = body[3][u]; uv = np.stack([(uv[:, 0] - lo[0]) / (hi[0] - lo[0]), 1 - (uv[:, 1] - lo[1]) / (hi[1] - lo[1])], 1); return [take(light(ob('k', body[1][u], inv.reshape(-1, 3), np.clip(uv, 0, 1)), n), None, SKIN, t) if n else None for n in ns]
    def weigh(m, V, W): 
        from scipy.spatial import cKDTree
        d, i = cKDTree(V).query(m[0], k=1); return [m[0], m[1], m[2], W[i], m[4], m[5]]
    def takeN(o, V, W, kind, t): v, n = arr(o); m = take(o, np.zeros((len(v), M.N)), kind, t); return weigh(m, V, W)
    handsel = body[2][:, [9, 17]].sum(1) > .30; hands = []
    for n in (640, 180, 60):
        f = body[4][handsel[body[4]].all(1)]; u, inv = np.unique(f, return_inverse=True); uv = body[3][u]; uv = np.stack([(uv[:, 0] - lo[0]) / (hi[0] - lo[0]), 1 - (uv[:, 1] - lo[1]) / (hi[1] - lo[1])], 1); hands.append(takeN(light(ob('k', body[1][u], inv.reshape(-1, 3), np.clip(uv, 0, 1)), n), body[1], body[2], SKIN, 'hand'))
    heads = []
    fv = face[3]; fuv = np.stack([fv[:, 0], 1 - fv[:, 1]], 1)
    for n in (1104, 420, 130): heads.append(takeN(light(ob('f', face[1], face[4], fuv), n), face[1], face[2], SKIN, 'face'))
    es = []
    for e in eyes: es.append(takeN(light(ob('e', e[1], e[4], np.stack([e[3][:, 0], 1 - e[3][:, 1]], 1)), 40), e[1], e[2], SKIN, 'eye'))
    # arms and what else is bare in summer
    bare = ~handsel & (body[1][:, 2] > rest[11][2]); f = body[4][bare[body[4]].any(1) & (body[1][:, 2][body[4]] > rest[11][2]).all(1)]; u, inv = np.unique(f, return_inverse=True); av = body[1][u]; arms = [takeN(light(ob('a', av, inv.reshape(-1, 3), np.stack([np.clip(av[:, 0] + .5, 0, 1), np.clip(av[:, 2] - .6, 0, 1)], 1)), n), body[1], body[2], SKIN, 'skin') for n in (500, 170, 60)] if len(f) else None
    c = np.asarray(bt).astype(float); c = c.reshape(-1, 3); c = c[c[:, 0] - c[:, 2] > 18]; skin_c = np.median(c, 0); paint(np.tile(skin_c, (48, 128, 1)), 'skin')
    # neck: from the chin into the collar
    ns = (body[2][:, [4, 5]].sum(1) > .3) & (body[1][:, 2] > rest[4][2] - .05); f = body[4][ns[body[4]].all(1)]; necks = []
    if len(f):
        u, inv = np.unique(f, return_inverse=True); chin = np.argmin(np.linalg.norm(face[1] - [0, face[1][:, 1].min() + .05, face[1][:, 2].min() + .01], axis=1)); cu = np.clip(fuv[chin], 0, 1)
        for n in (160, 60, 24): necks.append(takeN(light(ob('n', body[1][u], inv.reshape(-1, 3), np.tile(cu, (len(u), 1))), n), body[1], body[2], SKIN, 'face'))
    # hair
    hairs = None; s_hair = [40, 30, 24]
    if hair:
        o = mane(hair, face); low = [light(o, 800)]; unwrap(low[0]); low += [light(low[0], n) for n in (280, 90)]; hi_ = []
        for p in hair:
            c = ob('card', p[1], p[4], np.stack([p[3][:, 0], 1 - p[3][:, 1]], 1)); m = bpy.data.materials.new('hc'); m.use_nodes = True; nt = m.node_tree; nt.nodes.clear(); im = nt.nodes.new('ShaderNodeTexImage'); im.image = bpy.data.images.load(tex + p[5]); im.image.colorspace_settings.name = 'Non-Color'; em = nt.nodes.new('ShaderNodeEmission'); tr = nt.nodes.new('ShaderNodeBsdfTransparent'); mx = nt.nodes.new('ShaderNodeMixShader'); ou = nt.nodes.new('ShaderNodeOutputMaterial'); gt = nt.nodes.new('ShaderNodeMath'); gt.operation = 'GREATER_THAN'; gt.inputs[1].default_value = .35
            nt.links.new(im.outputs[0], em.inputs[0]); nt.links.new(im.outputs[1], gt.inputs[0]); nt.links.new(gt.outputs[0], mx.inputs[0]); nt.links.new(tr.outputs[0], mx.inputs[1]); nt.links.new(em.outputs[0], mx.inputs[2]); nt.links.new(mx.outputs[0], ou.inputs[0]); c.data.materials.clear(); c.data.materials.append(m); hi_.append(c)
        a = baked(hi_, low[0], T['hair'][2], T['hair'][3], colour=True, ext=.012) * 255; mk = a.sum(-1) > 12; mean = a[mk].mean(0) if mk.any() else np.array([50, 38, 28.0]); b = np.asarray(Image.fromarray(np.clip(a, 0, 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(3))).astype(float); l = a @ [.3, .59, .11]; ml = l[mk].mean() if mk.any() else 40; lb = np.asarray(Image.fromarray(np.clip(np.where(mk, l, ml), 0, 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(14))).astype(float); g = 122 + np.clip((np.where(mk, l, ml * .75) - lb) / max(8, ml) * 60, -60, 90) + np.clip((lb - ml) / max(8, ml) * 25, -25, 25); paint(np.repeat(g[..., None], 3, 2), 'hair'); s_hair = mean
        HV = np.concatenate([p[1] for p in hair]); hairs = []
        for q in low:
            v, _ = arr(q); wh = np.zeros((len(v), M.N)); wh[:, 5] = 1; hairs.append(take(q, wh, HAIR, 'hair'))
    # trousers and shoes
    def dressed(parts, ns, t, kind, wfun):
        big = join(parts) if len(parts) > 1 else parts[0]; lows = [light(big, ns[0])]; unwrap(lows[0]); lows += [light(lows[0], n) for n in ns[1:]]; g = baked([big], lows[0], T[t][2], T[t][3]); out = []
        for q in lows:
            out.append(take(q, wfun(arr(q)[0]), kind, t))
        return out, g
    from scipy.spatial import cKDTree
    kd = cKDTree(D.V)
    def near(v, k=10): d, i = kd.query(v, k=k); q = 1 / (d + .01) ** 2; return (D.W[i] * q[..., None]).sum(1) / q.sum(1)[:, None]
    def legw(v):
        w = near(v); b = np.clip(v[:, 0] / .05, -1, 1); up = v[:, 2] < rest[10][2] - .06
        for a, c in ((10, 18), (11, 19), (12, 20), (13, 21)): t = w[:, a] + w[:, c]; r_ = .5 + .5 * b; w[up, a] = (t * r_)[up]; w[up, c] = (t * (1 - r_))[up]
        foot = w[:, [12, 13]].sum(1); w[:, 11] += foot; w[:, [12, 13]] = 0; foot = w[:, [20, 21]].sum(1); w[:, 19] += foot; w[:, [20, 21]] = 0; return w
    tr, g = dressed([lower(D, female, female)], (900, 280, 140), 'legs', BOTTOM, legw); paint(np.repeat(np.clip(g * 170, 0, 255)[..., None], 3, 2), 'legs')
    def shw(v):
        w = np.zeros((len(v), M.N))
        for (f, t), s_ in zip(((12, 13), (20, 21)), (1, -1)): m = v[:, 0] * s_ > 0; k = sm(rest[t][1] + .03, rest[t][1] - .02, v[:, 1]); w[m, f] = (1 - k)[m]; w[m, t] = k[m]
        return w
    sh, g = dressed(shoes(D, female), (520, 150, 48), 'shoe', SHOES, shw); paint(np.repeat(np.clip(g * 62, 0, 255)[..., None], 3, 2) * [1.05, .95, .86], 'shoe')
    fits = []
    # summer: the MetaHuman's own shirt, its folds baked
    g7 = [p for p in P if p[0] == 7]; tops = [ob('t', p[1], p[4]) for p in g7]; V7 = np.concatenate([p[1] for p in g7]); W7 = np.concatenate([p[2] for p in g7]); k7 = cKDTree(V7)
    def tw(v): d, i = k7.query(v, k=4); q = 1 / (d + .003) ** 2; return (W7[i] * q[..., None]).sum(1) / q.sum(1)[:, None]
    got, g = dressed(tops, (900, 320, 170), 'summer', TOP, tw); x, y, w_, h_ = T['summer']; sheet[y:y + h_, x:x + w_] = np.clip(g * 178, 0, 255)[..., None]; fits.append([plus([heads[l], hands[l], tr[l], sh[l], got[l]] + ([arms[l]] if arms else []) + ([necks[l]] if necks else []) + ([hairs[l]] if hairs else []) + (es if l == 0 else [])) for l in range(3)])
    for fit in (0, 1):
        t_ = ('jacket', 'coat')[fit]; parts, hem, nk = upper(D, fit == 1, STYLE[name][fit])
        def cw(v):
            w = near(v, 14); a = rest[0][2] + .02 - v[:, 2]; armw = w[:, [7, 8, 9, 15, 16, 17]].sum(1) > .5; g = np.clip(a / .34, 0, 1) * .80; x = np.clip(v[:, 0] / .12, -1, 1); q = np.zeros_like(w); q[:, 0] = 1 - g; q[:, 10] = g * (.5 + .5 * x); q[:, 18] = g * (.5 - .5 * x); k = (sm(0, .08, a) * ~armw)[:, None]; w = w * (1 - k) + q * k
            for h, f in ((9, 8), (17, 16)): w[:, f] += w[:, h]; w[:, h] = 0           # the cuffs go with the forearm
            w[:, 4] += w[:, 5]; w[:, 5] = 0; t = w[:, 4] * .55; w[:, 3] += t; w[:, 4] -= t; return w
        got, g = dressed(parts, (1500, 460, 230), t_, COAT, cw); g = np.clip(g, .34, None) if STYLE[name][fit] == 'puffer' else np.maximum(g, np.minimum(grey_closing(g, 21), .62)); x, y, w_, h_ = T[t_]; sheet[y:y + h_, x:x + w_] = np.clip(g * 178, 0, 255)[..., None]; lv = []
        for l in range(3):
            legs = tr[l]
            c = legs[0][legs[5]][..., 2].max(1) < hem + (.13 if fit == 1 else .085); legs = [*legs[:5], legs[5][c]]      # (what the coat hides can't come through it)
            lv.append(plus([heads[l], hands[l], legs, sh[l], got[l]] + ([necks[l]] if necks else []) + ([hairs[l]] if hairs else []) + (es if l == 0 else [])))
        fits.append(lv)
    return fits, sheet, float(max(face[1][:, 2].max(), HV[:, 2].max() if hair else 0)), (skin_c / 255) ** 2.2, (np.asarray(s_hair) / 255) ** 2.2
def save(path, fits, sheet, top, skin, mane):
    d = {'top': top, 'sheet': np.clip(sheet, 0, 255).astype(np.uint8), 'skin': skin, 'mane': mane}
    for f in range(3):
        for l in range(3):
            for k, a in enumerate(('p', 'n', 'uv', 'w', 'k', 't')): d[f'{f}{l}{a}'] = np.asarray(fits[f][l][k], np.float32 if k < 4 else np.int32)
    np.savez_compressed(path, **d)
if __name__ == '__main__':
    import crowd; A, name, out = sys.argv[1:4]; rest = crowd.body('f01' if name in WOMEN else 'm01')[2]; q = make(name, A, rest); save(out, *q); print('##', name, [[len(q[0][f][l][5]) for l in range(3)] for f in range(3)], round(q[2], 2), q[4].round(3))
