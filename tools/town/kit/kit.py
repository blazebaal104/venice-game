"""The things that stand on the quays, modelled: shop fronts, awnings, chairs, tables, stalls, crates of fruit and fish, news-stands... each in three levels: [0] near, [1] from a dozen metres, [2] far (that one goes into the squares of place.py).
Local frame: x along the wall, -y out to the street, z up from the ground. Usage: kit.py HEAPS MODELS OUT.npz [names]   Written: per model and level the vertices as the game reads them (see DT) and triangles."""
import bpy, bmesh, sys, os, math, numpy as np
from mathutils import Vector, Matrix
from mathutils.bvhtree import BVHTree
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import sheet as SH
HEAPS, MODELS, OUT = (sys.argv + ['', '', ''])[1:4]; L = SH.LAYER
MATTE, SATIN, METAL, CLOTH, LIGHT, ROOM, GLOSS = range(7); ALWAYS, DRY, OPEN, CLOSED = range(4)
DT = np.dtype([('p', '<f4', 3), ('n', '<f4', 3), ('uv', '<f4', 2), ('c', '<f4', 3), ('layer', 'u1'), ('kind', 'u1'), ('show', 'u1'), ('par', 'u1'), ('flag', 'u1')])        # flag 1: takes the thing's colour, 2: its picture (uv within the cell), 3: its second colour
WHITE = (1, 1, 1)
def thin(P, eps):
    """a line of points with those left out that hardly change it"""
    P = np.array(P, float)
    if len(P) < 3: return list(range(len(P)))
    d = P[-1] - P[0]; l = np.linalg.norm(d); e = np.linalg.norm(P - P[0], axis=1) if l < 1e-6 else np.linalg.norm((P - P[0]) - np.outer((P - P[0]) @ d / l / l, d), axis=1); i = int(e.argmax()); return [0, len(P) - 1] if e[i] < eps else thin(P[:i + 1], eps)[:-1] + [i + j for j in thin(P[i:], eps)]
class K:
    def __init__(s, lv): s.lv = lv; s.o = []; s.show = ALWAYS; bpy.ops.wm.read_factory_settings(use_empty=True)
    def add(s, o, layer='muro', col=WHITE, kind=MATTE, flag=0, scale=1.0, uv=None, par=0, smooth=40, upto=2, turn=False):
        """scale: metres a picture spans; uv: a function of (place, normal); upto: the last level it is in"""
        if s.lv > upto: bpy.data.objects.remove(o); return
        bpy.context.view_layer.update(); dg = bpy.context.evaluated_depsgraph_get(); e = o.evaluated_get(dg); me = e.to_mesh(); me.transform(o.matrix_world); s.take(me, layer, col, kind, flag, scale, uv, par, smooth, turn); e.to_mesh_clear(); bpy.data.objects.remove(o)
    def take(s, me, layer, col, kind, flag, scale, uv, par, smooth, turn, own=None):
        me.calc_loop_triangles(); n = len(me.loop_triangles)
        if not n: return
        V = np.zeros(len(me.vertices) * 3); me.vertices.foreach_get('co', V); V = V.reshape(-1, 3); T = np.zeros(n * 3, int); me.loop_triangles.foreach_get('vertices', T); T = T.reshape(-1, 3); LT = np.zeros(n * 3, int); me.loop_triangles.foreach_get('loops', LT); fn = np.cross(V[T[:, 1]] - V[T[:, 0]], V[T[:, 2]] - V[T[:, 0]]); ar = np.linalg.norm(fn, axis=1, keepdims=True); ok = ar[:, 0] > 1e-10; T = T[ok]; fn = fn[ok]; un = fn / ar[ok]
        # smooth where the faces meet gently
        N = np.repeat(un[:, None], 3, 1)
        if smooth:
            by = {}; key = np.round(V[T] * 2e4).astype(int)
            for i, f in enumerate(key):
                for k in range(3): by.setdefault(tuple(f[k]), []).append(i)
            c = math.cos(math.radians(smooth))
            for i, f in enumerate(key):
                for k in range(3): q = np.array(by[tuple(f[k])]); d = un[q] @ un[i]; m = fn[q[d > c - 1e-6]].sum(0); N[i, k] = m / max(1e-12, np.linalg.norm(m))
        P = V[T].reshape(-1, 3); Nn = N.reshape(-1, 3); face = np.repeat(un, 3, 0)
        if own is not None: U = own[np.repeat(ok, 3)]
        elif uv: U = np.array([uv(p, m) for p, m in zip(P, face)], float)
        else:
            a = np.abs(face); U = np.where((a[:, 2] >= a[:, 0]) & (a[:, 2] >= a[:, 1]), P[:, [0, 1]].T, np.where(a[:, 0] > a[:, 1], P[:, [1, 2]].T, P[:, [0, 2]].T)).T / scale; U = U[:, ::-1] if turn else U
            U = U - np.floor(U.min(0))
        r = np.zeros(len(P), DT); r['p'] = P; r['n'] = Nn; r['uv'] = U; r['c'] = [col(p) for p in P] if callable(col) else col; r['layer'] = L[layer] if isinstance(layer, str) else layer; r['kind'] = kind; r['show'] = s.show; r['par'] = [par(p) for p in P] if callable(par) else par; r['flag'] = flag; s.o.append(r)
    # ---- shapes
    def box(s, x0, y0, z0, x1, y1, z1, r=.006, rot=None, **k):
        c = ((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2); bpy.ops.mesh.primitive_cube_add(size=1, location=c); o = bpy.context.object; o.scale = (max(1e-4, abs(x1 - x0)), max(1e-4, abs(y1 - y0)), max(1e-4, abs(z1 - z0))); bpy.ops.object.transform_apply(location=False, rotation=False)
        if rot: o.rotation_euler = rot
        if r and s.lv == 0: m = o.modifiers.new('b', 'BEVEL'); m.width = min(r, .45 * min(abs(x1 - x0), abs(y1 - y0), abs(z1 - z0))); m.segments = 2 if r > .01 else 1
        s.add(o, **k)
    def mesh(s, V, F, **k): me = bpy.data.meshes.new('q'); me.from_pydata([tuple(map(float, v)) for v in V], [], [tuple(map(int, f)) for f in F]); o = bpy.data.objects.new('q', me); bpy.context.scene.collection.objects.link(o); s.add(o, **k)
    def turned(s, prof, c=(0, 0, 0), n=16, cap=True, sx=1., sy=1., **k):
        """a profile [(r, z)] turned about an upright axis"""
        n = max([5, 5, 4][s.lv], [n, n // 2, n // 4][s.lv]); prof = [prof[i] for i in thin(prof, [0, .007, .03][s.lv])]; V = [(c[0] + r * sx * math.cos(2 * math.pi * j / n), c[1] + r * sy * math.sin(2 * math.pi * j / n), c[2] + z) for r, z in prof for j in range(n)]; m = len(prof); F = [(i * n + j, i * n + (j + 1) % n, (i + 1) * n + (j + 1) % n, (i + 1) * n + j) for i in range(m - 1) for j in range(n)]
        if cap: F += [tuple(range(n))[::-1], tuple((m - 1) * n + j for j in range(n))]
        s.mesh(V, F, **k)
    def tube(s, pts, r, n=8, closed=False, **k):
        q = thin(pts, [0, .010, .04][s.lv]) if not closed else list(range(0, len(pts), 2 if s.lv == 2 and len(pts) > 7 else 1)); pts = [pts[i] for i in q]; r = [r[i] for i in q] if np.ndim(r) else r; P = [np.array(p, float) for p in pts]; n = max(3, [n, 4, 3][s.lv]); V = []; u = None; m = len(P)
        for i, p in enumerate(P):
            d = P[(i + 1) % m if closed else min(i + 1, m - 1)] - P[(i - 1) % m if closed else max(i - 1, 0)]; d = d / max(1e-9, np.linalg.norm(d)); u = np.cross(d, [.21, .33, .92]) if u is None else u - d * (u @ d); u = u / np.linalg.norm(u); w = np.cross(d, u); q = r[i] if np.ndim(r) else r; V += [p + (u * math.cos(2 * math.pi * j / n) + w * math.sin(2 * math.pi * j / n)) * q for j in range(n)]
        F = [(i * n + j, i * n + (j + 1) % n, ((i + 1) % m) * n + (j + 1) % n, ((i + 1) % m) * n + j) for i in range(m if closed else m - 1) for j in range(n)]
        if not closed: F += [tuple(range(n))[::-1], tuple((m - 1) * n + j for j in range(n))]
        s.mesh(V, F, **k)
    def grid(s, f, nx, ny, both=False, uv=None, **k):
        """a surface f(u, v), 0..1"""
        nx = max(1, [nx, nx // 2, nx // 4][s.lv]); ny = max(1, [ny, ny // 2, ny // 4][s.lv]); V = [f(i / nx, j / ny) for j in range(ny + 1) for i in range(nx + 1)]; F = [(j * (nx + 1) + i, j * (nx + 1) + i + 1, (j + 1) * (nx + 1) + i + 1, (j + 1) * (nx + 1) + i) for j in range(ny) for i in range(nx)]
        me = bpy.data.meshes.new('q'); me.from_pydata([tuple(map(float, v)) for v in V], [], F); me.calc_loop_triangles(); own = None
        if uv is not None: T = np.zeros(len(me.loop_triangles) * 3, int); me.loop_triangles.foreach_get('vertices', T); own = np.array([uv(t % (nx + 1) / nx, t // (nx + 1) / ny) for t in T], float)
        a = dict(layer='muro', col=WHITE, kind=MATTE, flag=0, scale=1., par=0, smooth=60, turn=False, uv=None); a.update({q: w for q, w in k.items() if q != 'upto'})
        if s.lv <= k.get('upto', 2): s.take(me, own=own, **a)
    def pic(s, P, cell=None, flag=0, **k):
        """four corners, from the bottom left round: a picture of the sheet, or (flag 2) the thing's own"""
        c = cell or (0, 0, 0, 1, 1); u = [(c[1], c[4]), (c[3], c[4]), (c[3], c[2]), (c[1], c[2])]; me = bpy.data.meshes.new('q'); me.from_pydata([tuple(map(float, p)) for p in P], [], [(0, 1, 2, 3)]); me.calc_loop_triangles(); T = np.zeros(6, int); me.loop_triangles.foreach_get('vertices', T); a = dict(col=WHITE, kind=SATIN, scale=1., par=0, smooth=0, turn=False, uv=None); a.update({q: w for q, w in k.items() if q != 'upto'})
        if s.lv <= k.get('upto', 2): s.take(me, layer=c[0], flag=flag, own=np.array([u[t] for t in T], float), **a)
    def ph(s, name, tris, layer='muro', col=WHITE, at=(0, 0, 0), scale=1., yaw=0., part=None, bake=True, kind=SATIN, tint=False, **k):
        """a Poly Haven model: its picture goes to its corners (enough for things this small)"""
        n = tris[min(s.lv, len(tris) - 1)]
        if not n: return
        bpy.ops.import_scene.gltf(filepath=f'{MODELS}/{name}.glb'); os_ = [o for o in bpy.data.objects if o.type == 'MESH']; os_ = [os_[i] for i in part] if part else os_; tot = sum(len(o.data.polygons) for o in os_); R = Matrix.Translation(Vector(at)) @ Matrix.Rotation(yaw, 4, 'Z') @ Matrix.Scale(scale, 4)
        for o in os_:
            me = o.data; im = None; fac = (1, 1, 1)
            for m in me.materials:
                if m and m.use_nodes:
                    b = [q for q in m.node_tree.nodes if q.type == 'BSDF_PRINCIPLED']
                    if b and b[0].inputs['Base Color'].links:
                        q = b[0].inputs['Base Color'].links[0].from_node
                        while q.type != 'TEX_IMAGE' and q.inputs and any(i.links for i in q.inputs): q = [i for i in q.inputs if i.links][0].links[0].from_node
                        im = q.image if q.type == 'TEX_IMAGE' else im
                    elif b: fac = tuple(b[0].inputs['Base Color'].default_value[:3])
            for q in (1,):
                if tot > n: d = o.modifiers.new('d', 'DECIMATE'); d.ratio = max(.004, n / tot)
            dg = bpy.context.evaluated_depsgraph_get(); e = o.evaluated_get(dg).to_mesh(preserve_all_data_layers=True, depsgraph=dg); e.transform(R @ o.matrix_world); e.calc_loop_triangles(); LT = np.zeros(len(e.loop_triangles) * 3, int); e.loop_triangles.foreach_get('loops', LT); c = np.ones((len(LT), 3)) * fac
            if im is not None and e.uv_layers: a = np.array(im.pixels[:]).reshape(im.size[1], im.size[0], -1)[..., :3]; q = 8; a = a[:a.shape[0] // q * q, :a.shape[1] // q * q].reshape(a.shape[0] // q, q, a.shape[1] // q, q, 3).mean((1, 3)); uv = np.zeros(len(e.loops) * 2); e.uv_layers[0].data.foreach_get('uv', uv); uv = uv.reshape(-1, 2)[LT] % 1; c = a[(uv[:, 1] * a.shape[0]).astype(int) % a.shape[0], (uv[:, 0] * a.shape[1]).astype(int) % a.shape[1]] ** 2.2 if im.colorspace_settings.name == 'Non-Color' else a[(uv[:, 1] * a.shape[0]).astype(int) % a.shape[0], (uv[:, 0] * a.shape[1]).astype(int) % a.shape[1]]
            b = len(s.o); s.take(e, layer, WHITE, kind, 1 if tint else 0, .7, None, 0, 50, False)
            if len(s.o) > b:
                r = s.o[-1]; V = np.array([v.co for v in e.vertices]); T = np.zeros(len(LT), int); e.loop_triangles.foreach_get('vertices', T); fn = np.linalg.norm(np.cross(V[T[1::3]] - V[T[0::3]], V[T[2::3]] - V[T[0::3]]), axis=1); cc = np.sqrt(np.clip(c, 0, 1))[np.repeat(fn > 1e-10, 3)]; r['c'] = cc * np.array(col)
        [bpy.data.objects.remove(o) for o in list(bpy.data.objects)]
    # ---- the whole
    def done(s, ao=True, ground=True, reach=.6):
        r = np.concatenate(s.o); 
        if ao:
            V = r['p'].astype(float); P = [tuple(v) for v in V]; F = [(i, i + 1, i + 2) for i in range(0, len(V), 3) if r['kind'][i] != ROOM and r['show'][i] in (ALWAYS, OPEN)]
            if ground: b = len(P); P += [(-9, -9, 0), (9, -9, 0), (9, 9, 0), (-9, 9, 0)]; F += [(b, b + 1, b + 2), (b, b + 2, b + 3)]
            t = BVHTree.FromPolygons(P, F); rg = np.random.default_rng(1); D = rg.normal(size=(20, 3)); D /= np.linalg.norm(D, axis=1, keepdims=True); memo = {}
            for i in range(len(V)):
                k = tuple(np.round(V[i], 3)) + tuple(np.round(r['n'][i], 1))
                if k not in memo:
                    n = r['n'][i].astype(float); h = 0.; q = 0.
                    for d in D: 
                        e = d + n * 1.02; e /= max(1e-6, np.linalg.norm(e)); hit = t.ray_cast(Vector(V[i] + n * .004), Vector(e), reach); q += 1; h += 0 if hit[0] is None else 1 - (hit[3] / reach) ** .7
                    memo[k] = 1 - .82 * h / q
                if r['kind'][i] not in (LIGHT, ROOM): r['c'][i] *= max(.22, memo[k]) ** .62
        # corners that are the same become one
        q = np.zeros(len(r), [('a', 'i4', 14)]); q['a'][:, :3] = np.round(r['p'] * 4096); q['a'][:, 3:6] = np.round(r['n'] * 60); q['a'][:, 6:8] = np.round(r['uv'] * 2048); q['a'][:, 8:11] = np.round(r['c'] * 40); q['a'][:, 11] = r['layer'].astype(int) * 256 + r['kind']; q['a'][:, 12] = r['show'].astype(int) * 256 + r['flag']; q['a'][:, 13] = r['par']; _, fi, iv = np.unique(q, return_index=True, return_inverse=True); return r[fi], iv.ravel().reshape(-1, 3)
ALL = {}
def model(*names):
    def w(f):
        for n in names or (f.__name__,): ALL[n] = (f, n)
        return f
    return w
IRON = (.30, .31, .32); BRASS = (.86, .70, .38); DARK = (.20, .20, .21); STONE = dict(layer='pietra', scale=1.3)
# ---- the fronts. w: how wide, the door in the middle when there is room, else at the right (place.py: front)
def cuts(w): h = w / 2; return ([-h, -h + (w - 1.0) / 2, -h + (w - 1.0) / 2 + 1.0, h], 1) if w > 3.2 else ([-h, h - 1.0, h], 1)
WIDE = (30, 36, 44, 52); STYLES = ('legno', 'pietra', 'ferro', 'antico')
def opening(k, w, m, lo, hi, door, a, b):
    k.mesh([(a, m, lo), (b, m, lo), (b, m, hi), (a, m, hi)], [(0, 1, 2, 3)], kind=ROOM, smooth=0, uv=lambda p, n: (p[0] - (cuts(w)[0][1] + cuts(w)[0][2]) / 2, p[2]))
def shutter(k, a, b, lo, hi, y):         # the rolling shutter, down when the shop is shut
    k.show = CLOSED; n = 24
    if k.lv == 0: k.grid(lambda u, v: (a + (b - a) * u, y - .007 * abs(math.sin(math.pi * v * n)), lo + (hi - lo) * v), 1 * 4, n * 2, layer='serranda', flag=0, col=(.62, .64, .63), kind=SATIN, scale=1.2, smooth=70)
    else: k.pic([(a, y, lo), (b, y, lo), (b, y, hi), (a, y, hi)], (L['serranda'], 0, 0, (b - a) / 1.2, (hi - lo) / 1.2), col=(.62, .64, .63))
    k.box(a, y - .025, lo, b, y - .002, lo + .05, col=(.45, .46, .46), kind=METAL, upto=1); k.box((a + b) / 2 - .04, y - .04, lo + .06, (a + b) / 2 + .04, y - .02, lo + .11, col=BRASS, kind=METAL, upto=0); k.show = ALWAYS
def rails(k, a, b, d):         # where the flood barrier slides in, and the barrier itself, up when the shop is shut
    for x in (a + .012, b - .012): k.box(x - .014, -d - .012, .06, x + .014, -d + .03, .72, col=(.70, .71, .72), kind=METAL, upto=0)
    k.show = CLOSED; k.box(a + .02, -d - .004, .06, b - .02, -d + .018, .62, r=.003, col=(.66, .68, .70), kind=METAL, layer='muro'); [k.box(a + .02, -d - .008, .06 + .14 * i, b - .02, -d + .0, .075 + .14 * i, r=0, col=(.42, .43, .44), kind=METAL, upto=0) for i in range(1, 4)]; k.show = ALWAYS
@model(*[f'fronte_{s}_{w}' for s in STYLES for w in WIDE])
def fronte(k, name):
    _, st, w = name.split('_'); w = int(w) / 10; c, dr = cuts(w); h = w / 2; d = .24
    if st in ('legno', 'antico'):
        W = dict(layer='assi' if st == 'legno' else 'noce', flag=1 if st == 'legno' else 0, kind=SATIN, scale=1.1, col=WHITE if st == 'legno' else (.80, .72, .66)); P = dict(W, layer='muro', scale=1.4) if st == 'legno' else W; top = 2.46; T = dict(W, turn=True)
        for i in range(len(c)):         # the posts: a shaft with a base, a capital and a sunk panel
            x = min(max(c[i], -h + .065), h - .065); e = i in (0, len(c) - 1); r = .065 if e else .045; k.box(x - r, -d, .0, x + r, 0, top, r=.008, **T); k.box(x - r - .012, -d - .016, 0, x + r + .012, -.01, .20, r=.008, upto=1, **P); k.box(x - r - .014, -d - .018, top - .10, x + r + .014, -.01, top - .02, r=.010, upto=1, **P)
            if e: k.box(x - r + .022, -d - .008, .30, x + r - .022, -d + .002, top - .2, r=.006, upto=0, **P)
        for i in range(len(c) - 1):
            a, b = c[i] + .06, c[i + 1] - .06; m = -d + .085
            if i == dr:         # the door: its frame, a kick panel, a brass handle
                lo = .10; k.box(a - .02, -d - .06, 0, b + .02, 0, .07, r=.012, **STONE); [k.box(x0, m - .035, .07, x1, m + .02, 2.12, r=.006, **P) for x0, x1 in ((a, a + .075), (b - .075, b))]; k.box(a, m - .035, .07, b, m + .02, .40, r=.006, **P); k.box(a + .12, m - .045, .13, b - .12, m - .03, .34, r=.012, upto=0, **P); k.box(a, m - .035, 2.06, b, m + .02, 2.16, r=.006, **P); k.tube([(b - .045, m - .04, .95), (b - .045, m - .085, .98), (b - .045, m - .085, 1.28), (b - .045, m - .04, 1.31)], .010, 8, col=BRASS, kind=METAL, upto=0); k.pic([(a + .14, m - .022, 1.32), (a + .30, m - .022, 1.32), (a + .30, m - .022, 1.52), (a + .14, m - .022, 1.52)], SH.cell('small', 15), upto=0); opening(k, w, m, .40, top, 1, a, b); shutter(k, a, b, .07, top, -d + .03); rails(k, a, b, d)
            else:               # the window: a panelled foot, a sill, a transom with small panes
                k.box(a, -d + .03, 0, b, -.02, .50, r=.0, **W); n = max(1, round((b - a) / .62)); [k.box(a + (b - a) * q / n + .055, -d + .012, .10, a + (b - a) * (q + 1) / n - .055, -d + .035, .42, r=.014, upto=1, **P) for q in range(n)]; k.box(a - .03, -d - .035, .49, b + .03, -.02, .545, r=.010, **P); opening(k, w, m, .545, top, 0, a, b); k.box(a, m - .03, 1.98, b, m + .01, 2.04, r=.006, **P); nn = max(2, round((b - a) / .34)); [k.box(a + (b - a) * q / nn - .011, m - .022, 2.04, a + (b - a) * q / nn + .011, m + .005, top, r=.004, upto=1, **P) for q in range(1, nn)]; shutter(k, a, b, .545, top, -d + .03)
        k.box(-h, -d, top, h, 0, 3.02, r=.004, **W); k.box(-h - .03, -d - .035, top - .005, h + .03, 0, top + .055, r=.012, **P)
        k.grid(lambda u, v: (-h - .07 + (w + .14) * u, -d - .02 - .115 * (1 - math.cos(math.pi / 2 * v)) - .012 * math.sin(3 * math.pi * v), 3.00 + .11 * v), 1, 10, smooth=70, **{q: v for q, v in P.items()}); k.box(-h - .075, -d - .15, 3.11, h + .075, 0, 3.15, r=.006, **P); 
        if k.lv == 0:
            n = int(w / .11); [k.box(-h + w * (q + .5) / n - .020, -d - .075, 2.965, -h + w * (q + .5) / n + .020, -d - .01, 3.005, r=.004, upto=0, **P) for q in range(n)]
        if st == 'antico': [k.turned([(.0, 0), (.045, .004), (.052, .02), (.03, .03), (.0, .034)], (0, 0, 0), 12, upto=0, col=BRASS, kind=METAL) if False else k.box(x - .045, -d - .03, 2.62, x + .045, -d - .0, 2.90, r=.016, col=BRASS, kind=METAL, upto=1) for x in (-h + .10, h - .10)]
        sw = min(w - .5, 2.7); sh = sw * 96 / 508; k.box(-sw / 2 - .035, -d - .020, 2.765 - sh / 2 - .03, sw / 2 + .035, -d + .01, 2.765 + sh / 2 + .03, r=.010, upto=1, **P); k.pic([(-sw / 2, -d - .042, 2.765 - sh / 2), (sw / 2, -d - .042, 2.765 - sh / 2), (sw / 2, -d - .042, 2.765 + sh / 2), (-sw / 2, -d - .042, 2.765 + sh / 2)], flag=2)
    else:
        top = 2.42; fr = dict(col=(.32, .33, .34), kind=METAL) if st == 'ferro' else dict(layer='rovere', col=(.62, .45, .34), kind=SATIN, scale=.8, turn=True)
        for i in range(len(c)):
            x = min(max(c[i], -h + .11), h - .11) if i in (0, len(c) - 1) else c[i]; r = .11 if i in (0, len(c) - 1) else .075
            if st == 'pietra' or i in (0, len(c) - 1): k.box(x - r, -d, 0, x + r, 0, top + .02, r=.014, **STONE); k.box(x - r - .018, -d - .022, 0, x + r + .018, -.01, .24, r=.014, upto=1, **STONE); k.box(x - r - .02, -d - .022, top - .10, x + r + .02, -.01, top + .02, r=.016, upto=1, **STONE)
            else: k.box(x - .03, -d + .05, 0, x + .03, -.02, top, r=.004, **fr)
        k.box(-h - .03, -d - .012, top, h + .03, 0, top + .30, r=.016, **STONE); k.box(-h - .06, -d - .07, top + .30, h + .06, 0, top + .37, r=.018, **STONE)
        for i in range(len(c) - 1):
            r0 = .11 if i == 0 else .075; r1 = .11 if i == len(c) - 2 else .075; a, b = (c[i] + (2 * r0 if i == 0 else r0), c[i + 1] - (2 * r1 if i == len(c) - 2 else r1)) if st == 'pietra' else (c[i] + (.22 if i == 0 else .03), c[i + 1] - (.22 if i == len(c) - 2 else .03)); m = -d + .10; lo = .09 if i == dr else .50
            if i == dr: k.box(a - .02, -d - .07, 0, b + .02, 0, .08, r=.014, **STONE); rails(k, a, b, d); k.tube([(b - .06, m - .02, .90), (b - .06, m - .07, .92), (b - .06, m - .07, 1.35), (b - .06, m - .02, 1.37)], .011, 8, col=(.75, .76, .78), kind=METAL, upto=0); k.box(a, m - .03, .08, b, m + .015, .22, r=.004, **fr)
            else:
                if st == 'ferro': k.box(a, -d + .03, 0, b, -.02, lo - .04, r=0, layer='intonaco', col=(.66, .60, .52), scale=1.6)
                else: k.box(a, -d + .02, 0, b, -.02, lo - .04, r=0, **STONE)
                k.box(a - .02, -d - .04, lo - .05, b + .02, -.02, lo, r=.012, **STONE)
            f = .035 if st == 'ferro' else .055; [k.box(x0, m - .03, lo, x1, m + .015, top, r=.004, **fr) for x0, x1 in ((a, a + f), (b - f, b))]; k.box(a, m - .03, top - f, b, m + .015, top, r=.004, **fr); k.box(a, m - .028, 2.02, b, m + .012, 2.02 + f * .8, r=.004, **fr); i != dr and b - a > 1.2 and k.box((a + b) / 2 - f / 2, m - .028, lo, (a + b) / 2 + f / 2, m + .012, 2.02, r=.004, **fr); opening(k, w, m, lo, top, i == dr, a, b); shutter(k, a, b, lo, top, -d + .045)
        sw = min(w - .3, 2.4); sh = sw * 96 / 508; z = top + .15 if sh < .26 else top + .37 + sh / 2 + .05
        if st == 'pietra': z = top + .72 + sh / 2 + .05; [k.box(x - .012, -d - .02, z - sh / 2, x + .012, .0, z + sh / 2, col=IRON, kind=METAL, upto=0) for x in (-sw * .35, sw * .35)]
        else: z = top + .72 + sh / 2 + .05; [k.box(x - .012, -d + .0, z - sh / 2, x + .012, .0, z + sh / 2, col=IRON, kind=METAL, upto=0) for x in (-sw * .35, sw * .35)]
        k.box(-sw / 2 - .012, -d - .055, z - sh / 2 - .012, sw / 2 + .012, -d - .02, z + sh / 2 + .012, r=.005, col=(.24, .24, .25), kind=METAL); k.pic([(-sw / 2, -d - .075, z - sh / 2), (sw / 2, -d - .075, z - sh / 2), (sw / 2, -d - .075, z + sh / 2), (-sw / 2, -d - .075, z + sh / 2)], flag=2)
    # two lamps on arms over the sign
    for x in (-w * .30, w * .30): zz = 3.36 if st in ('legno', 'antico') else 3.78; k.tube([(x, -d + .02, zz), (x, -d - .16, zz + .05), (x, -d - .27, zz + .01), (x, -d - .30, zz - .05)], .009, 6, col=DARK, kind=METAL, upto=1); k.turned([(.018, .05), (.035, .035), (.070, -.02), (.074, -.025)], (x, -d - .30, zz - .075), 14, cap=False, col=(.16, .24, .20), kind=SATIN); k.turned([(.0, -.055), (.024, -.045), (.032, -.02), (.02, .01)], (x, -d - .30, zz - .075), 10, col=(1., .84, .56), kind=LIGHT)
@model(*[f'tenda_{t}_{w}' for t in ('unita', 'righe') for w in WIDE])
def tenda(k, name):
    """an awning drawn out: the roll at the wall, the arms, the cloth with its scalloped edge"""
    _, t, w = name.split('_'); w = int(w) / 10 + .1; h = w / 2; out = 1.42; z1, z0 = 3.02, 2.34; d = .27; n = max(8, int(w / .20) // 2 * 2)
    f = lambda u, v: (-h + w * u, -d - (out - d) * v, z1 + (z0 - z1) * v - .045 * math.sin(math.pi * v) + .006 * math.sin(math.pi * 2 * u * w / .5) * v)
    parts = [(q / n, (q + 1) / n, q % 2) for q in range(n)] if t == 'righe' and k.lv < 2 else [(q / 8, (q + 1) / 8, q % 2) for q in range(8)] if t == 'righe' else [(0, 1, 1)]
    for a, b, on in parts:
        fl = 1 if on else 0; c = WHITE if on else (.93, .90, .82); g = lambda u, v, a=a, b=b: f(a + (b - a) * u, v); m = (16 if t == 'unita' else 2, 8)
        k.grid(g, *m, layer='tela', flag=fl, col=c, kind=CLOTH, scale=.6); k.grid(lambda u, v, a=a, b=b: (lambda p: (p[0], p[1] - .004, p[2] - .014))(f(b + (a - b) * u, v)), *m, layer='tela', flag=fl, col=tuple(q * .60 for q in c), kind=CLOTH, scale=.6)
        s = max(1, round((b - a) * w / .20)); k.grid(lambda u, v, a=a, b=b, s=s: (-h + w * (a + (b - a) * u), -out - .002, z0 - (.15 + .055 * abs(math.sin(math.pi * u * s))) * (1 - v)), 8 * s if k.lv == 0 else 2 * s, 1 * 4, layer='tela', flag=fl, col=c, kind=CLOTH, scale=.6, par=lambda p: int(90 * max(0, z0 - p[2]) / .2))
    k.box(-h, -d - .02, 2.98, h, -.02, 3.10, r=.03, col=(.80, .80, .78), kind=SATIN); k.box(-h, -out - .012, z0 - .018, h, -out + .022, z0 + .018, r=.006, col=(.78, .78, .76), kind=METAL)
    for x in (-h + .22, h - .22): e = .34 if x < 0 else -.34; k.tube([(x, -d, 2.93), (x + e, -d - (out - d) * .5, 2.62), (x, -out + .02, z0)], .016, 6, col=(.75, .75, .74), kind=METAL, upto=1)
# ---- the café
@model('sedia_bistrot')
def sedia_bistrot(k, _):       # bent beech, a woven seat; faces +x
    W = dict(layer='noce', kind=SATIN, scale=.5, flag=1, col=(1., .9, .8)); T = lambda p, r, **q: k.tube(p, r, 8, **dict(W, **q))
    k.turned([(.185, .435), (.200, .44), (.203, .455), (.198, .468), (.180, .470)], (0, 0, 0), 24, cap=False, **W); k.turned([(.183, .452), (.10, .449), (.0, .448)], (0, 0, 0), 20, cap=False, layer='vimini', scale=.16, kind=MATTE); k.turned([(.0, .438), (.19, .440)], (0, 0, 0), 12, cap=False, layer='vimini', col=(.5, .5, .5), scale=.16, upto=1)
    for y in (-1, 1): T([(.155, y * .13, .445), (.165, y * .145, .22), (.185, y * .165, .0)], (.013, .012, .010))
    T([(-.215, .205, .0), (-.185, .175, .25), (-.170, .160, .45), (-.205, .172, .66), (-.245, .150, .82), (-.262, .085, .885), (-.266, 0, .90), (-.262, -.085, .885), (-.245, -.150, .82), (-.205, -.172, .66), (-.170, -.160, .45), (-.185, -.175, .25), (-.215, -.205, .0)], .0125); T([(-.172, .105, .455), (-.205, .108, .62), (-.236, .080, .76), (-.246, 0, .80), (-.236, -.080, .76), (-.205, -.108, .62), (-.172, -.105, .455)], .0085, upto=1)
    T([(.150 * math.cos(a), .150 * math.sin(a), .215) for a in np.arange(14 if k.lv == 0 else 8) * 2 * math.pi / (14 if k.lv == 0 else 8)], .008, closed=True, upto=1)
@model('sedia_intreccio')
def sedia_intreccio(k, _):      # the woven café chair on a cane-coloured frame, with arms
    A = dict(layer='muro', col=(.70, .52, .32), kind=SATIN); E = dict(layer='vimini', scale=.13, kind=SATIN, flag=0)
    k.grid(lambda u, v: (-.21 + .43 * u, -.215 + .43 * v, .455 - .012 * math.sin(math.pi * u) * math.sin(math.pi * v)), 6, 6, **E); k.grid(lambda u, v: (.22 - .43 * u, -.215 + .43 * v, .440), 1, 1, col=(.55, .5, .45), **E); b = lambda u: (-.215 - .075 * math.sin(math.pi * u) * .9, -.225 + .45 * u)
    k.grid(lambda u, v: (b(u)[0] - .06 * v, b(u)[1], .50 + .38 * v + .035 * math.sin(math.pi * u) * v), 10, 5, **E); k.grid(lambda u, v: (b(1 - u)[0] - .06 * v - .012, b(1 - u)[1], .50 + .38 * v + .035 * math.sin(math.pi * u) * v), 10, 5, col=(.85, .85, .85), **E)
    k.tube([(*(b(u)[0] - .066, b(u)[1]), .885 + .035 * math.sin(math.pi * u)) for u in np.linspace(0, 1, 9)], .013, 8, **A); k.tube([(.215, -.215, .452), (.215, .215, .452), (-.21, .22, .452), (-.21, -.22, .452)], .012, 8, closed=True, **A)
    for y in (-1, 1): k.tube([(.21, y * .215, .0), (.205, y * .22, .45), (.17, y * .235, .665), (.05, y * .24, .685), (-.12, y * .235, .68), (-.262, y * .225, .72)], .012, 8, **A); k.tube([(-.27, y * .215, .0), (-.215, y * .22, .45), (-.285, y * .225, .885)], .012, 8, **A); k.tube([(.208, y * .216, .18), (-.245, y * .216, .18)], .008, 6, upto=1, **A)
@model('sedia_ferro')
def sedia_ferro(k, _):       # painted steel, slatted
    A = dict(layer='muro', kind=SATIN, flag=1); [k.box(-.19 + .062 * i, -.20, .448, -.19 + .062 * i + .046, .20, .458, r=.003, **A) for i in range(7)]; k.tube([(.215, -.19, .444), (.215, .19, .444), (-.195, .19, .444), (-.195, -.19, .444)], .011, 7, closed=True, **A)
    for y in (-1, 1): k.tube([(.225, y * .20, .0), (.212, y * .19, .444)], .011, 7, **A); k.tube([(-.265, y * .20, .0), (-.20, y * .19, .444), (-.225, y * .185, .66), (-.262, y * .155, .84)], .011, 7, **A)
    k.tube([(-.262, -.155, .84), (-.27, 0, .862), (-.262, .155, .84)], .011, 7, **A); [k.grid(lambda u, v, z=z: (-.222 - .19 * (z - .66 + .05 * v) - .012 * math.sin(math.pi * u), .175 - .35 * u, z + .052 * v), 6, 1 * 4, **A) for z in (.62, .70, .78)]; [k.grid(lambda u, v, z=z: (-.234 - .19 * (z - .66 + .05 * v) - .012 * math.sin(math.pi * u), -.175 + .35 * u, z + .052 * v), 6, 1 * 4, **A) for z in (.62, .70, .78)]
def ware(k, n, r, z, eat, seed=0):       # what stands on it: only in the dry, when it is open
    k.show = DRY
    for i in range(n):
        a = 2 * math.pi * i / n + (math.pi / 2 if n == 2 else .5); x, y = math.cos(a) * r, math.sin(a) * r; W = (.95, .94, .91)
        if eat: k.turned([(.055, 0), (.075, .006), (.118, .016), (.120, .019), (.078, .010), (.0, .009)], (x, y, z), 20, cap=False, col=W, kind=GLOSS); gx, gy = math.cos(a + .75) * r * 1.05, math.sin(a + .75) * r * 1.05; k.turned([(.030, 0), (.028, .004), (.004, .010), (.004, .075), (.020, .090), (.034, .115), (.034, .145), (.030, .170)], (gx, gy, z), 12, cap=False, col=(.78, .84, .84), kind=GLOSS, upto=1); c, s = math.cos(a), math.sin(a); [k.box(x - s * e - .009, y + c * e - .009, z, x - s * e + .009, y + c * e + .009, z + .003, r=0, col=(.8, .8, .82), kind=METAL, upto=0) for e in (-.15, .15)]; k.box(x - .045, y - .035, z + .018, x + .045, y + .035, z + .032, r=.012, layer='tela', scale=.2, col=(.75, .20, .18) if seed % 2 else (.92, .90, .84), upto=1)
        elif (i + seed) % 2: k.turned([(.030, 0), (.028, .004), (.004, .010), (.004, .060), (.030, .080), (.044, .110), (.042, .145)], (x, y, z), 14, cap=False, col=(.95, .46, .14), kind=GLOSS); k.turned([(.0, .128), (.041, .128)], (x, y, z), 12, cap=False, col=(.98, .55, .20), kind=GLOSS, upto=0); k.tube([(x + .015, y, z + .10), (x + .055, y + .01, z + .20)], .0025, 5, col=(.15, .12, .12), upto=0)
        else: k.turned([(.040, 0), (.060, .006), (.063, .009), (.030, .005), (.0, .005)], (x, y, z), 16, cap=False, col=W, kind=GLOSS); k.turned([(.020, .006), (.032, .018), (.037, .050), (.034, .050), (.030, .042), (.0, .042)], (x, y, z), 14, cap=False, col=lambda p: (.33, .18, .10) if p[2] < z + .043 and math.hypot(p[0] - x, p[1] - y) < .031 and p[2] > z + .04 else W, kind=GLOSS)
    k.box(-.045, -.03, z, .045, .03, z + .10, r=.006, col=(.70, .71, .72), kind=METAL, upto=1); k.box(-.040, -.022, z + .05, .040, .022, z + .125, r=.004, col=(.95, .94, .92), upto=1); k.turned([(.030, 0), (.036, .005), (.034, .028), (.028, .028), (.026, .008), (.0, .008)], (.09, .05, z), 12, cap=False, col=(.35, .20, .16), kind=GLOSS, upto=0); k.show = ALWAYS
@model('tavolo_marmo_2', 'tavolo_marmo_3')
def tavolo_marmo(k, name):
    n = int(name[-1]); k.turned([(.0, .722), (.335, .722), (.345, .728), (.347, .738), (.342, .748), (.0, .750)], (0, 0, 0), 32, cap=False, layer='pietra', col=(1.02, 1.0, .98), kind=GLOSS, scale=.8); k.turned([(.338, .716), (.350, .722), (.352, .740), (.347, .745)], (0, 0, 0), 32, cap=False, col=BRASS, kind=METAL, upto=0)
    k.turned([(.235, .0), (.240, .012), (.225, .024), (.10, .045), (.045, .065), (.030, .10), (.034, .16), (.024, .20), (.022, .56), (.032, .60), (.036, .64), (.11, .712), (.12, .722)], (0, 0, 0), 20, col=(.21, .24, .22), kind=SATIN); ware(k, n, .20, .750, False, n)
@model('tavolo_tovaglia_2', 'tavolo_tovaglia_3')
def tavolo_tovaglia(k, name):
    n = int(name[-1]); h = .37; k.box(-h, -h, .72, h, h, .745, r=.004, layer='tavola'); H = .75
    def top(u, v): return (-h - .006 + (2 * h + .012) * u, -h - .006 + (2 * h + .012) * v, H + .001 * math.sin(30 * u) * math.sin(25 * v))
    k.grid(top, 4, 4, layer='tela', flag=1, scale=.5, kind=CLOTH)
    N = 48 if k.lv == 0 else 24
    def side(u, v):
        a = u * 4; i = int(a) % 4; t = a - int(a); C = [(-1, -1), (1, -1), (1, 1), (-1, 1)]; p = np.array(C[i], float) * (1 - t) + np.array(C[(i + 1) % 4], float) * t; r = p / max(abs(p)); cr = max(0, (min(abs(p)) - .55) / .45); fold = .018 * math.sin(u * 2 * math.pi * 12) + .020 * cr; dr = (1 - v); L_ = .22 + .10 * cr; o = r * (h + .007 + fold * dr) + r / np.linalg.norm(r) * .02 * dr; return (o[0], o[1], H - L_ * dr)
    k.grid(side, N * (2 if k.lv == 1 else 1) if k.lv < 2 else 64, 4, layer='tela', flag=1, scale=.5, kind=CLOTH, smooth=50, par=lambda p: int(60 * max(0, H - p[2]) / .3)); [k.box(x - .02, y - .02, 0, x + .02, y + .02, .72, r=.004, layer='tavola', kind=SATIN) for x in (-h + .05, h - .05) for y in (-h + .05, h - .05)]; ware(k, n, .22, H + .001, True, n)
@model('ombrellone')
def ombrellone(k, _):
    r = 1.38; n = 4; z0, z1 = 2.18, 2.74; f = lambda q, u, v: (lambda a, b: (a[0] * (1 - u) + b[0] * u, a[1] * (1 - u) + b[1] * u))([(-r, -r), (r, -r), (r, r), (-r, r)][q], [(-r, -r), (r, -r), (r, r), (-r, r)][(q + 1) % 4])
    k.turned([(.032, 0), (.032, 2.70), (.02, 2.80), (.045, 2.83), (.0, 2.88)], (0, 0, 0), 10, layer='rovere', scale=.4, kind=SATIN); k.box(-.30, -.30, 0, .30, .30, .07, r=.015, layer='pietra', col=(.72, .72, .72)); k.turned([(.055, .07), (.055, .36), (.04, .38)], (0, 0, 0), 10, col=(.5, .5, .5), kind=METAL, upto=1)
    for q in range(4):
        s = lambda u, v, q=q: (lambda p: (p[0] * (1 - v), p[1] * (1 - v), z0 + (z1 - z0) * v - .05 * math.sin(math.pi * v) - .035 * math.sin(math.pi * u) * (1 - v)))(f(q, u, 0)); k.grid(s, 8, 6, layer='tela', flag=1, kind=CLOTH, scale=.8); k.grid(lambda u, v, s=s: (lambda p: (p[0], p[1], p[2] - .012))(s(1 - u, v)), 8, 6, layer='tela', flag=1, col=(.62, .62, .62), kind=CLOTH, scale=.8)
        k.grid(lambda u, v, q=q: (lambda p: (p[0] * 1.002, p[1] * 1.002, z0 - .035 * math.sin(math.pi * u) - (.17 + .02 * math.sin(math.pi * 14 * u) ** 2) * (1 - v)))(f(q, u, 0)), 28, 4, layer='tela', flag=1, kind=CLOTH, scale=.8, par=lambda p: int(110 * max(0, z0 - p[2]) / .2)); c = [(-1, -1), (1, -1), (1, 1), (-1, 1)][q]; k.tube([(c[0] * r * .98, c[1] * r * .98, z0 - .01), (c[0] * .05, c[1] * .05, z1 - .04)], .012, 5, layer='rovere', scale=.4, upto=1); k.tube([(c[0] * r * .5, c[1] * r * .5, (z0 + z1) / 2 - .06), (c[0] * .035, c[1] * .035, 2.05)], .010, 5, layer='rovere', scale=.4, upto=1)
@model('stufa')
def stufa(k, _):       # the gas heater
    S = dict(col=(.72, .73, .74), kind=METAL); k.turned([(.24, .02), (.245, .05), (.245, .10), (.215, .12), (.205, .74), (.19, .78), (.05, .80)], (0, 0, 0), 24, **S); [k.turned([(.030, -.03), (.03, .03)], (.20 * math.cos(a), .20 * math.sin(a), .03), 8, col=(.1, .1, .1), upto=0) for a in (.8, 2.9, 5.)]; k.turned([(.028, .80), (.028, 1.86), (.05, 1.88)], (0, 0, 0), 12, **S); k.turned([(.075, 1.88), (.095, 1.90), (.095, 1.94)], (0, 0, 0), 16, **S); k.turned([(.085, 1.94), (.10, 2.00), (.095, 2.09), (.08, 2.11)], (0, 0, 0), 16, cap=False, col=(1., .40, .12), kind=LIGHT); k.turned([(.075, 2.11), (.15, 2.115), (.41, 2.14), (.42, 2.145), (.40, 2.155), (.20, 2.20), (.05, 2.225), (.0, 2.23)], (0, 0, 0), 28, cap=False, **S); k.turned([(.0, 2.105), (.40, 2.138)], (0, 0, 0), 20, cap=False, col=(.55, .50, .46), kind=METAL)
def leaves(k, c, r, h, n, col, size=.05, seed=0, up=.3, flowers=None):
    """a bush of leaves: small bent quads turned outwards"""
    R = np.random.default_rng(seed); n = [n, n // 4, n // 16][k.lv]; z = size * [1, 1.85, 3.4][k.lv]; V = []; F = []; C = []
    for i in range(n):
        a = R.uniform(0, 6.28); t = R.uniform(-.9, 1); q = math.sqrt(max(0, 1 - t * t)); rr = R.uniform(.62, 1.0); d = np.array([math.cos(a) * q, math.sin(a) * q, t]); p = np.array(c) + d * [r[0], r[1], h] * rr; f = flowers and R.random() < flowers[1] and rr > .8; w = d + R.normal(0, .45, 3) + [0, 0, up]; w /= np.linalg.norm(w); s = np.cross(w, R.normal(size=3)); s /= np.linalg.norm(s); u = np.cross(w, s); g = z * R.uniform(.7, 1.25) * (.8 if f else 1); b = len(V); V += [p - u * g * .9, p + s * g * .5 + w * g * .1, p + u * g, p - s * g * .5 + w * g * .1]; F += [(b, b + 1, b + 2, b + 3)]; cc = np.array(flowers[0] if f else col) * R.uniform(.72, 1.12) * (.70 + .30 * rr) * (.80 + .20 * (t * .5 + .5)); C += [cc] * 4
    me = bpy.data.meshes.new('q'); me.from_pydata([tuple(map(float, v)) for v in V], [], F); me.calc_loop_triangles(); T = np.zeros(len(me.loop_triangles) * 3, int); me.loop_triangles.foreach_get('vertices', T); b = len(k.o); k.take(me, 'muro', WHITE, CLOTH, 0, 1., None, lambda p: int(20 + 30 * max(0, p[2] - c[2]) / max(h, .1)), 0, False)
    r_ = k.o[-1]; C = np.clip(np.array(C), 0, 1); r_['c'] = C[T]; out = nm((r_['p'] - np.array(c)) / [r[0], r[1], h]); r_['n'] = nm(r_['n'] * np.sign((r_['n'] * out).sum(1))[:, None] * .45 + out * .8)
nm = lambda v: v / np.maximum(1e-9, np.linalg.norm(v, axis=-1, keepdims=True))
@model('fioriera_ciclamini', 'fioriera_edera', 'fioriera_bosso')
def fioriera(k, name):
    W = dict(layer='grezzo', kind=MATTE, scale=.9); l = .52
    for z in range(3): [k.box(-l, y - .012, .03 + .135 * z, l, y + .012, .155 + .135 * z, r=.004, **W) for y in (-.17, .17)]; [k.box(x - .012, -.17, .03 + .135 * z, x + .012, .17, .155 + .135 * z, r=.004, turn=False, **W) for x in (-l, l)]
    [k.box(x - .03, y - .03, 0, x + .03, y + .03, .45, r=.004, upto=1, **W) for x in (-l + .02, l - .02) for y in (-.165, .165)]; k.box(-l, -.16, .38, l, .16, .40, r=0, col=(.26, .20, .15))
    if 'bosso' in name: [k.box(-.45, -.12, .40, .45, .12, .76, r=.05, col=(.13, .22, .09)), *[leaves(k, (x, 0, .60), (.20, .20), .25, 330, (.32, .47, .20), .032, 3 + i) for i, x in enumerate((-.38, -.13, .13, .38))]]
    elif 'edera' in name: leaves(k, (0, 0, .48), (.52, .20), .20, 420, (.26, .42, .20), .048, 5); [leaves(k, (x, -.19, .30), (.16, .04), .16, 90, (.28, .45, .22), .042, 7 + int(x * 9)) for x in (-.35, .05, .38)]
    else: [leaves(k, (x, 0, .47), (.17, .17), .12, 150, (.28, .44, .28), .050, 11 + i) for i, x in enumerate((-.34, 0, .34))]; [leaves(k, (x, 0, .60), (.14, .14), .10, 70, c, .036, 21 + i, 1.2) for i, (x, c) in enumerate(((-.34, (.90, .30, .52)), (0, (.96, .92, .94)), (.34, (.78, .10, .28))))]
@model('vaso_ulivo')
def vaso_ulivo(k, _): C = dict(col=(.72, .42, .30), kind=MATTE); k.turned([(.15, 0), (.16, .02), (.20, .30), (.225, .36), (.245, .37), (.245, .43), (.215, .43), (.205, .38), (.0, .37)], (0, 0, 0), 20, cap=False, **C); k.tube([(0, 0, .36), (.02, .01, .7), (-.015, .02, 1.05)], (.022, .017, .012), 7, layer='grezzo', scale=.4); leaves(k, (0, 0, 1.32), (.34, .34), .36, 520, (.44, .52, .38), .040, 9)
@model('lavagna')
def lavagna(k, _): k.show = OPEN; [k.box(-.33, s * .0 - .012, 0, .33, .012, .95, r=.004, layer='rovere', kind=SATIN) if False else k.mesh([(-.33, s * .24, .02), (.33, s * .24, .02), (.33, s * .02, .96), (-.33, s * .02, .96)], [(0, 1, 2, 3)] if s < 0 else [(3, 2, 1, 0)], layer='rovere', smooth=0) for s in (-1, 1)]; [k.pic([(-.28 * s, -.246 * s * -1 if False else s * -.232, .07), (.28 * s, s * -.232, .07), (.28 * s, s * -.030, .91), (-.28 * s, s * -.030, .91)], SH.cell('small', 0 if s > 0 else 11)) for s in (1, -1)]; [k.tube([(x, s * .245, 0), (x, s * .018, .97)], .016, 6, layer='rovere', scale=.4, kind=SATIN) for x in (-.33, .33) for s in (-1, 1)]; k.show = ALWAYS
@model('botte')
def botte(k, _):        # a barrel to stand at, as outside every bacaro
    k.ph('wine_barrel_01', (2200, 500, 90), at=(0, 0, 0), scale=1.12); k.turned([(.0, .975), (.36, .975), (.37, .985), (.37, 1.005), (.36, 1.015), (.0, 1.015)], (0, 0, 0), 28, cap=False, layer='tavola', kind=SATIN, scale=.6); ware(k, 3, .22, 1.016, False, 1)
@model('sgabello')
def sgabello(k, _): W = dict(layer='tavola', kind=SATIN, scale=.4); k.turned([(.0, .70), (.15, .70), (.165, .71), (.165, .735), (.15, .745), (.0, .745)], (0, 0, 0), 20, cap=False, **W); [k.tube([(c * .19, s * .19, 0), (c * .115, s * .115, .70)], .016, 7, **W) for c in (-1, 1) for s in (-1, 1)]; k.tube([(.165, -.165, .22), (.165, .165, .22), (-.165, .165, .22), (-.165, -.165, .22)], .011, 6, closed=True, upto=1, **W)
# ---- the market
def heapf(n):
    h = np.load(f'{HEAPS}/{n}.npy'); h = np.clip(h, 0, np.percentile(h, 99)); return h
def heap(k, x0, y0, z0, x1, y1, z1, h, m=24, flag=2, cell=None, amp=1.0):
    """a heap in its tray: the picture on a surface that rises where the goods do"""
    n = [m, 9, 1][k.lv]; amp *= (1, .8, .6)[k.lv]; q = h.shape[0] - 1; asp = min(1, (y1 - y0) / (x1 - x0)); f = lambda u, v: (x0 + (x1 - x0) * u, y0 + (y1 - y0) * v, z0 + (z1 - z0) * v + amp * float(h[int(v * asp * q + .5), int(u * q + .5)]) * (.35 + .65 * min(1, 6 * min(u, v, 1 - u, 1 - v)))); V = [f(i / n, j / n) for j in range(n + 1) for i in range(n + 1)]; F = [(j * (n + 1) + i, j * (n + 1) + i + 1, (j + 1) * (n + 1) + i + 1, (j + 1) * (n + 1) + i) for j in range(n) for i in range(n)]; me = bpy.data.meshes.new('q'); me.from_pydata(V, [], F); me.calc_loop_triangles(); T = np.zeros(len(F) * 6, int); me.loop_triangles.foreach_get('vertices', T); c = cell or (0, 0, 0, 1, 1); own = np.array([(c[1] + (c[3] - c[1]) * (t % (n + 1) / n), c[4] - (c[4] - c[2]) * (t // (n + 1) / n) * asp) for t in T]); k.take(me, c[0], WHITE, SATIN, flag, 1., None, 0, 75, False, own=own)
SLOPE = .20
@model('cassetta_tonda', 'cassetta_piccola', 'cassetta_foglie', 'cassetta_lunga')
def cassetta(k, name):       # a wooden crate of the greengrocer's, tilted towards who buys: .56 x .38
    h = heapf({'tonda': 'mele', 'piccola': 'pomodori', 'foglie': 'insalata', 'lunga': 'zucchine'}[name[9:]]); W = dict(layer='rovere', col=(1., .88, .72), kind=MATTE, scale=.45); a, b = .28, .19; k.show = OPEN; z = lambda y: SLOPE * (y + b)
    if k.lv < 2: [k.box(-a, s * b - .005, z(s * b) + .01 + .058 * i, a, s * b + .005, z(s * b) + .058 + .058 * i, r=0, **W) for s in ((-1, 1) if k.lv == 0 else (-1,)) for i in range(2)]
    else: k.mesh([(-a, -b, 0), (a, -b, 0), (a, -b, .11), (-a, -b, .11)], [(0, 1, 2, 3)], smooth=0, **W)
    for s in (-1, 1): k.mesh([(s * a, -b, 0.), (s * a, b, z(b)), (s * a, b, z(b) + .11), (s * a, -b, .11)], [(0, 1, 2, 3) if s > 0 else (3, 2, 1, 0)], smooth=0, upto=1, **W); k.mesh([(s * (a - .008), -b, 0.), (s * (a - .008), b, z(b)), (s * (a - .008), b, z(b) + .11), (s * (a - .008), -b, .11)], [(3, 2, 1, 0) if s > 0 else (0, 1, 2, 3)], smooth=0, upto=0, **W)
    heap(k, -a + .01, -b + .008, .075, a - .01, b - .008, .075 + z(b), h, amp=.55 if name[9:] in ('piccola', 'lunga') else .75); k.show = ALWAYS
@model('cassetta_pesce')
def cassetta_pesce(k, _):       # fish on ice in a white polystyrene tray
    k.show = OPEN; a, b = .28, .19; z = lambda y: SLOPE * (y + b); W = dict(col=(.94, .95, .95), kind=MATTE)
    for x0, y0, x1, y1 in ((-a, -b, a, -b + .018), (-a, b - .018, a, b), (-a, -b, -a + .018, b), (a - .018, -b, a, b)): V = [(x, y, z(y) + q) for q in (0, .085 if k.lv < 2 or y0 < 0 else .0851) for x, y in ((x0, y0), (x1, y0), (x1, y1), (x0, y1))]; (k.lv < 1 or y1 - y0 < .1) and k.mesh(V, [(0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7), (4, 5, 6, 7)] if k.lv < 1 else [(0, 1, 5, 4), (4, 5, 6, 7)], smooth=0, **W)
    heap(k, -a + .015, -b + .015, .045, a - .015, b - .015, .045 + z(b), heapf('branzini'), m=20, amp=.6); k.show = ALWAYS
@model('cartello')
def cartello(k, _): k.show = OPEN; k.tube([(0, 0, 0), (0, .01, .16)], .003, 5, col=(.6, .6, .6), kind=METAL, upto=0); k.pic([(-.07, .004, .13), (.07, .004, .13), (.07, .022, .27), (-.07, .022, .27)], flag=2); k.pic([(.07, .008, .13), (-.07, .008, .13), (-.07, .026, .27), (.07, .026, .27)], (0, 0, 0, .2, .2), col=(.85, .85, .8), upto=1); k.show = ALWAYS
@model('banco_verdura', 'banco_pesce')
def banco(k, name):
    """a stall 2.8 m wide: who buys stands at -y. Two steps of trays, green boards before it (Rialto), a canvas on a steel frame, bulbs"""
    p = 'pesce' in name; h = 1.4; W = dict(layer='assi', flag=1, scale=1.2, kind=SATIN) if not p else dict(layer='muro', col=(.78, .80, .82), kind=METAL); G = dict(layer='muro', col=(.72, .73, .72), kind=METAL)
    k.box(-h, -.60, .10, h, -.565, .70, r=.004, **W); [k.box(s * h - .018 * s - .018, -.58, .10, s * h - .018 * s + .018, .50, .70 if True else 0, r=.004, **W) for s in (-1, 1)]; [k.box(x - .02, -.612, .10, x + .02, -.56, .72, r=.004, upto=0, **W) for x in np.linspace(-h + .02, h - .02, 6)]
    for (y0, z0) in ((-.60, .70), (-.20, .90)): k.mesh([(-h, y0, z0), (h, y0, z0), (h, y0 + .40, z0 + .40 * SLOPE), (-h, y0 + .40, z0 + .40 * SLOPE)], [(0, 1, 2, 3)], smooth=0, **(dict(layer='grezzo', scale=1.1) if not p else dict(col=(.80, .84, .87), kind=METAL))); k.box(-h, y0 - .012, z0 - .06, h, y0 + .012, z0 + .035, r=.004, **W)
    k.box(-h, -.215, .74, h, -.20, .92, r=0, **W); k.box(-h, .20, .62, h, .60, .66, r=.004, layer='grezzo', scale=1.1); k.box(-h, .18, .10, h, .20, .97, r=0, upto=1, layer='grezzo', scale=1.1)
    for x in (-h + .03, 0, h - .03):
        for y, z in ((-.62, 2.12), (.66, 2.38)): x and k.tube([(x, y, 0), (x, y, z)], .020, 7, **G); x and k.turned([(.055, 0), (.055, .012), (.022, .02)], (x, y, 0), 10, upto=0, **G)
        k.tube([(x, -1.12, 2.06), (x, .70, 2.40)], .017, 6, upto=1, **G)
    for y, z in ((-1.10, 2.06), (-.62, 2.15), (.66, 2.39)): k.tube([(-h, y, z), (h, y, z)], .017, 6, upto=1, **G)
    f = lambda u, v: (-h - .10 + (2 * h + .20) * u, -1.18 + 1.95 * v, 2.09 + .34 * v - .035 * math.sin(math.pi * 2 * u) ** 2 * math.sin(math.pi * v)); k.grid(f, 16, 8, layer='tela', flag=3, kind=CLOTH, scale=.9); k.grid(lambda u, v: (lambda q: (q[0], q[1], q[2] - (.012, .02, .05)[k.lv]))(f(1 - u, v)), 16, 8, layer='tela', flag=3, col=(.62, .62, .62), kind=CLOTH, scale=.9); k.grid(lambda u, v: (f(u, 0)[0], -1.185, 2.09 - (.17 + .02 * math.sin(math.pi * 20 * u) ** 2) * (1 - v)), 40, 4, layer='tela', flag=3, kind=CLOTH, scale=.9, par=lambda q: int(100 * max(0, 2.09 - q[2]) / .2))
    for s in (-1, 1): k.grid(lambda u, v, s=s: (s * (h + .10), f(0, u if s > 0 else 1 - u)[1], f(0, u if s > 0 else 1 - u)[2] - .16 * (1 - v)), 8, 4, layer='tela', flag=3, kind=CLOTH, scale=.9, par=lambda q: 40)
    k.show = OPEN
    for x in (-.85, .0, .85): k.tube([(x, -.45, 2.17), (x, -.45, 1.86)], .004, 4, col=(.08, .08, .08), upto=1); k.turned([(.022, .05), (.05, .03), (.115, -.02), (.118, -.03)], (x, -.45, 1.84), 14, cap=False, col=(.20, .34, .28), kind=SATIN, upto=1); k.turned([(.0, -.075), (.030, -.06), (.040, -.03), (.02, .01)], (x, -.45, 1.84), 10, col=(1., .86, .58), kind=LIGHT)
    # the scale, a roll of bags
    zz = .66; k.box(.92, .28, zz, 1.24, .56, zz + .07, r=.01, col=(.88, .88, .86), kind=SATIN); k.box(.90, .26, zz + .085, 1.26, .58, zz + .10, r=.008, col=(.74, .75, .77), kind=METAL); k.tube([(1.08, .57, zz + .05), (1.08, .60, zz + .42)], .014, 6, col=(.8, .8, .8), kind=METAL, upto=1); k.box(.97, .56, zz + .40, 1.19, .61, zz + .54, r=.01, col=(.20, .21, .23), kind=SATIN); k.box(-1.25, .30, zz, -.95, .55, zz + .10, r=.008, layer='juta', scale=.4); k.box(-.85, .33, zz, -.60, .55, zz + .16, r=.03, col=(.88, .80, .64), upto=1); k.show = ALWAYS
@model('banco_marmo')
def banco_marmo(k, _):
    """the fishmonger's counter of the Pescheria: a sloping marble slab 3.4 m long on masonry, a gutter, a wooden duckboard behind"""
    h = 1.7; k.box(-h + .1, -.42, 0, h - .1, .42, .62, r=.01, layer='intonaco', col=(.80, .78, .74), scale=1.2); k.box(-h + .1, -.425, 0, h - .1, .425, .10, r=0, **dict(STONE, col=(.7, .7, .7))); t = lambda y, z: .70 + (y + .62) * SLOPE + z
    V = [(x, y, t(y, z)) for z in (0, .05) for x, y in ((-h, -.62), (h, -.62), (h, .58), (-h, .58))]; k.mesh(V, [(0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7), (4, 5, 6, 7), (3, 2, 1, 0)], smooth=0, layer='marmo', kind=GLOSS, scale=1.); k.box(-h, -.66, .66, h, -.615, .78, r=.012, layer='marmo', kind=GLOSS); k.box(-h, .95, 0, h, 1.55, .05, r=0, layer='grezzo', upto=1)
@model('cassette_vuote', 'polistirolo', 'casse_plastica', 'cartoni')
def pila(k, name):        # crates and boxes put down by a door
    R = np.random.default_rng(len(name)); z = [0, 0, 0]
    for i in range({'cassette_vuote': 8, 'polistirolo': 7, 'casse_plastica': 5, 'cartoni': 5}[name]):
        q = i % 2 if name != 'polistirolo' else i % 3 // 2; x = -.31 + .62 * q + R.normal(0, .012); y = R.normal(0, .014); a = R.normal(0, .05); r0 = len(k.o)
        if name == 'cassette_vuote' and k.lv: h = .145; k.box(-.285, -.195, .004, .285, .195, .135, r=0, layer='rovere', col=(.80, .68, .52), scale=.45)
        elif name == 'cassette_vuote': h = .145; [k.box(-.28, s * .19 - .005, .012 + .064 * j, .28, s * .19 + .005, .058 + .064 * j, r=0, layer='rovere', col=(.92, .80, .64), scale=.45) for s in (-1, 1) for j in range(2)]; [k.box(s * .28 - .006, -.19, .005, s * .28 + .006, .19, .135, r=0, layer='rovere', col=(.86, .74, .58), scale=.45) for s in (-1, 1)]; k.box(-.28, -.19, .004, .28, .19, .012, r=0, layer='rovere', col=(.70, .58, .44), scale=.45)
        elif name == 'polistirolo': h = .17; k.box(-.29, -.19, 0, .29, .19, .125, r=.012, col=(.93, .94, .94)); k.box(-.295, -.195, .127, .295, .195, .165, r=.014, col=(.96, .96, .96)); k.box(-.10, -.1965, .03, .10, -.19, .10, r=0, col=(.35, .50, .70), upto=1)
        elif name == 'casse_plastica': h = .26; c = [(.70, .14, .12), (.16, .30, .55), (.18, .42, .28)][i % 3]; k.box(-.26, -.18, 0, .26, .18, .02, r=0, col=c, kind=SATIN); [k.box(-.26, s * .18 - .008, .0, .26, s * .18 + .008, .25, r=.004, col=c, kind=SATIN) for s in (-1, 1)]; [k.box(s * .26 - .008, -.18, .0, s * .26 + .008, .18, .25, r=.004, col=c, kind=SATIN) for s in (-1, 1)]; [k.box(-.235 + .078 * j, s * .189 - .001, .05, -.185 + .078 * j, s * .189 + .001, .17, r=0, col=tuple(.35 * v for v in c), upto=0) for j in range(7) for s in (-1, 1)]; [k.turned([(.034, .02), (.036, .16), (.014, .21), (.013, .275), (.0, .278)], (-.18 + .09 * j, -.09 + .09 * m, 0), 8, col=(.16, .30, .18) if (i + j) % 3 else (.72, .82, .80), kind=GLOSS, upto=1) for j in range(5) for m in range(3)] if i > 2 else None
        else: h = [.30, .24, .34][i % 3]; w = [.24, .27, .21][i % 3]; k.box(-w, -.17, 0, w, .17, h, r=.004, col=(.76, .60, .42)); k.box(-w, -.025, h, w, .025, h + .001, r=0, col=(.84, .74, .56), upto=1)
        for r in k.o[r0:]: p = r['p'].copy(); c, s = math.cos(a), math.sin(a); r['p'][:, 0] = p[:, 0] * c - p[:, 1] * s + x; r['p'][:, 1] = p[:, 0] * s + p[:, 1] * c + y; r['p'][:, 2] = p[:, 2] + z[q]; n = r['n'].copy(); r['n'][:, 0] = n[:, 0] * c - n[:, 1] * s; r['n'][:, 1] = n[:, 0] * s + n[:, 1] * c
        z[q] += h + .002
@model('tenda_pescheria', 'pesce_tenda_alta', 'pesce_tenda_legata')
def tenda_pescheria(k, name):       # the red canvas of the fish hall's arches, sun and salt have eaten its colour: 3 m wide, hangs from z 0 down. half up, gathered high, or drawn aside and tied
    kd = name[12:] if name[:5] == 'pesce' else ''; drop = {'': 1.62, 'alta': .78, 'legata': 2.35}[kd]; rg = np.random.default_rng(len(name)); ph = rg.uniform(0, 6.28, 4)
    def f(u, v, back):          # v 1 at the rod
        d = 1 - v; w = .5 * math.sin(6.283 * 7.3 * u + ph[0] + .8 * math.sin(9 * u)) + .3 * math.sin(6.283 * 13.1 * u + ph[1]) + .2 * math.sin(6.283 * 3.1 * u + ph[2] + 2 * d); x = -1.5 + 3 * u
        if kd == 'legata': g = math.sin(min(1, d / .78) * math.pi / 2) ** 1.6; x = -1.5 + 3 * u * (1 - .84 * g) + (.10 * g if d > .78 else 0) * u; w *= 1 + .5 * g
        z = -drop * d * (1 + .05 * math.sin(6.283 * 1.5 * u + ph[3])) - (.16 * math.sin(math.pi * u) ** 2 * d if kd != 'legata' else 0)
        if kd == 'alta': z = -drop * d + .05 * math.sin(d * 19 + 3 * u); w += .8 * math.sin(d * 19 + 1)
        return (x, .055 * w * (.35 + .65 * d) + .012 * back, z)
    for back, c in ((0, (.47, .20, .17)), (1, (.36, .15, .13))): k.grid(lambda u, v: f(u if not back else 1 - u, v, back), 64, 10, layer='tela', col=c, kind=CLOTH, scale=.9, par=lambda p: int(min(60, max(0, -26 * p[2]))))
    if kd == 'legata': k.tube([(-1.50, .08, -1.83), (-1.25, -.10, -1.85), (-1.0, .06, -1.83)], .014, 5, col=(.72, .64, .50), upto=1)
    k.tube([(-1.55, .02, .03), (1.55, .02, .03)], .02, 6, col=DARK, kind=METAL); [k.turned([(.032, -.008), (.032, .008)], (-1.5 + .25 * i, .02, .03), 8, col=(.45, .42, .36), kind=METAL, upto=0) for i in range(13)]
# ---- the street
@model('panchina')
def panchina(k, _):         # slats on cast iron: looks to -y
    W = dict(layer='tavola', kind=MATTE, flag=0, scale=1.0, col=(.86, .72, .56)); [k.box(-.88, -.23 + .092 * i, .435, .88, -.23 + .092 * i + .074, .462, r=.008, **W) for i in range(5)]; [k.box(-.88, .235 + .035 * i, .55 + .105 * i, .88, .262 + .035 * i, .63 + .105 * i, r=.008, rot=(-.30, 0, 0), **W) for i in range(3)]
    for x in (-.66, .66): I = dict(col=(.18, .22, .20), kind=SATIN); k.tube([(x, -.25, 0), (x, -.20, .12), (x, -.215, .30), (x, -.22, .43)], (.024, .017, .017, .02), 7, **I); k.tube([(x, .30, 0), (x, .20, .16), (x, .20, .42), (x, .27, .62), (x, .335, .88)], (.024, .018, .018, .016, .014), 7, **I); k.tube([(x, -.22, .425), (x, .20, .425)], .016, 6, **I); k.tube([(x, -.19, .14), (x, .0, .24), (x, .21, .15)], .012, 6, upto=1, **I); k.tube([(x, -.22, .43), (x, -.25, .58), (x, -.14, .655), (x, .10, .64), (x, .25, .60)], .013, 7, upto=1, **I)
@model('cestino')
def cestino(k, _): G = dict(col=(.13, .24, .19), kind=SATIN); k.turned([(.030, 0), (.030, 1.12), (.0, 1.16)], (0, .19, 0), 10, **G); k.turned([(.165, .34), (.185, .345), (.20, .84), (.215, .86), (.215, .885), (.19, .885), (.185, .80), (.0, .78)], (0, 0, 0), 22, cap=False, **G); [k.box(.2 * math.cos(a) - .006, .2 * math.sin(a) - .006, .40, .2 * math.cos(a) + .006, .2 * math.sin(a) + .006, .80, r=0, upto=0, **G) for a in np.arange(14) * 2 * math.pi / 14]; k.turned([(.225, 1.02), (.225, 1.035), (.13, 1.10), (.0, 1.12)], (0, 0, 0), 20, cap=False, **G); [k.tube([(x, 0, .88), (x, 0, 1.03)], .008, 5, upto=1, **G) for x in (-.19, .19)]; k.grid(lambda u, v: (.19 * math.cos(6.283 * u) * (1 + .06 * v), .19 * math.sin(6.283 * u) * (1 + .06 * v), .80 + .10 * v + .008 * math.sin(40 * u)), 20, 4, col=(.55, .58, .60), kind=SATIN, upto=1)
@model('pozzo')
def pozzo(k, _):         # a well-head of Istrian stone, eight-sided on its step, the lid of iron
    k.turned([(1.02, 0), (1.02, .15), (.98, .17), (.0, .17)], (0, 0, 0), 8 if k.lv == 0 else 13, cap=False, smooth=20, **STONE); n = 8; V = []; pr = [(.60, .17), (.60, .26), (.54, .29), (.53, .34), (.545, .36), (.545, .82), (.53, .84), (.56, .88), (.63, .93), (.65, .98), (.65, 1.05), (.52, 1.05), (.52, 1.0), (.0, 1.0)]
    for r, z in pr: V += [(r * 1.04 * math.cos(math.pi / 8 + math.pi / 4 * i), r * 1.04 * math.sin(math.pi / 8 + math.pi / 4 * i), z) for i in range(n)]
    k.mesh(V, [(a * n + i, a * n + (i + 1) % n, (a + 1) * n + (i + 1) % n, (a + 1) * n + i) for a in range(len(pr) - 1) for i in range(n)], smooth=30, **STONE); k.turned([(.50, 1.0), (.50, 1.035), (.44, 1.05), (.0, 1.06)], (0, 0, 0), 20, cap=False, layer='ruggine', kind=SATIN, scale=.8)
    for i in range(8): a = math.pi / 4 * i; c, s = math.cos(a), math.sin(a); r = .545 * 1.04 * math.cos(math.pi / 8); [k.box(-.13 + e0, -.008, .42, .13 - e0, .010, .78, r=.004, upto=0, rot=(0, 0, a - math.pi / 2), **STONE) if False else None for e0 in (0,)]; q = [(-.12, .42), (.12, .42), (.12, .66), (.06, .75), (0, .78), (-.06, .75), (-.12, .66)]; P = [(r * c - s * x + c * .012, r * s + c * x + s * .012, z) for x, z in q]; B = [(r * c - s * x - c * .01, r * s + c * x - s * .01, z) for x, z in q]; m = len(q); k.mesh(P + B, [tuple(range(m))] + [(j, m + j, m + (j + 1) % m, (j + 1) % m) for j in range(m)], smooth=20, upto=1, **STONE)
@model('fontana')
def fontana(k, _):         # the green iron fountain
    G = dict(layer='ruggine', kind=SATIN, scale=.8, col=(.85, 1., .9)); k.box(-.34, -.46, 0, .34, .24, .07, r=.015, **STONE); k.turned([(.17, .07), (.17, .13), (.135, .16), (.125, .20), (.12, .86), (.14, .89), (.155, .92), (.155, .96), (.12, .99), (.10, 1.04), (.055, 1.10), (.03, 1.12), (.045, 1.15), (.03, 1.19), (.0, 1.20)], (0, 0, 0), 16, **G); [k.box(.118 * math.cos(a) - .012, .118 * math.sin(a) - .012, .24, .118 * math.cos(a) + .012, .118 * math.sin(a) + .012, .82, r=.005, upto=0, **G) for a in np.arange(8) * math.pi / 4]; k.tube([(0, -.11, .66), (0, -.20, .67), (0, -.24, .63), (0, -.24, .60)], .014, 8, col=BRASS, kind=METAL); k.tube([(0, -.24, .60), (.003, -.243, .3), (.0, -.245, .10)], (.007, .006, .008), 6, col=(.80, .88, .92), kind=GLOSS, upto=1); k.turned([(.0, .075), (.14, .075), (.16, .10), (.165, .12), (.15, .12), (.13, .09), (.0, .085)], (0, -.25, 0), 18, cap=False, **G)
@model('cassetta_lettere')
def cassetta_lettere(k, _): R_ = dict(col=(.74, .10, .09), kind=SATIN); k.box(-.23, -.24, 1.02, .23, -.02, 1.60, r=.02, **R_); k.grid(lambda u, v: (-.245 + .49 * u, -.13 - .125 * math.cos(math.pi * v), 1.60 + .055 * math.sin(math.pi * v)), 2, 10, **R_); [k.box(s * .243 - .002, -.25, 1.585, s * .243 + .002, -.01, 1.605, r=0, upto=0, **R_) for s in (-1, 1)]; k.pic([(-.205, -.256, 1.05), (.205, -.256, 1.05), (.205, -.256, 1.57), (-.205, -.256, 1.57)], SH.cell('small', 8)); k.box(-.17, -.275, 1.475, .17, -.24, 1.49, r=.004, upto=1, **R_); [k.box(-.1, -.02, z, .1, 0, z + .04, r=0, col=IRON, kind=METAL, upto=0) for z in (1.1, 1.5)]
@model('edicola')
def edicola(k, _):         # the news-stand: green iron, a coppery roof, papers all round. who buys at -y
    G = dict(layer='ruggine', kind=SATIN, scale=1.2); a, b = 1.5, .9; k.box(-a, -b, 0, a, b, .12, r=.01, **STONE); k.box(-a, -b, .12, a, b, .78, r=.008, **G); [k.box(x - .045, y - .045, .12, x + .045, y + .045, 2.42, r=.008, **G) for x in (-a + .03, -.52, .52, a - .03) for y in (-b + .02, b - .02)]; k.box(-a, b - .06, .78, a, b, 2.40, r=0, **G); [k.box(s * a - .03 * s - .03, -b, .78, s * a - .03 * s + .03, b, 2.40, r=0, **G) for s in (-1, 1)]
    for i, x in enumerate((-1.0, 1.0)):
        for r in range(3): y0 = -b - .10 + .04 * r; k.pic([(x - .43, y0, .80 + .50 * r), (x + .43, y0, .80 + .50 * r), (x + .43, y0 + .08, 1.28 + .50 * r), (x - .43, y0 + .08, 1.28 + .50 * r)], SH.cell('small', 5 + (i + r) % 2)); k.box(x - .45, y0 - .03, .775 + .50 * r, x + .45, y0 + .05, .80 + .50 * r, r=.004, upto=1, **G)
        k.box(x - .45, -b - .02, .78, x + .45, -b + .02, 2.38, r=0, **G)
    for s in (-1, 1): [k.pic([(s * (a + .012), s * -.35 + s * -.28 + .56 * s * 0, .95 + .62 * r), (s * (a + .012), s * .55, .95 + .62 * r), (s * (a + .012), s * .55, 1.50 + .62 * r), (s * (a + .012), s * -.63, 1.50 + .62 * r)], SH.cell('small', 7 if r else 6)) for r in range(2)]
    k.mesh([(-.48, -b + .04, 1.0), (.48, -b + .04, 1.0), (.48, -b + .04, 2.2), (-.48, -b + .04, 2.2)], [(0, 1, 2, 3)], kind=ROOM, smooth=0, uv=lambda p, n: (p[0] - 1.6, p[2] - .25)); k.box(-.52, -b - .22, .94, .52, -b + .03, .985, r=.008, **G); k.box(-.50, -b - .01, .78, .50, -b + .03, .95, r=0, **G); [k.box(-.44 + .22 * i, -b - .19, .985, -.26 + .22 * i, -b - .02, 1.02 + .012 * (i % 3), r=0, col=[(.92, .90, .84), (.85, .70, .30), (.88, .87, .84), (.70, .30, .28)][i], upto=1) for i in range(4)]
    k.box(-a - .30, -b - .42, 2.40, a + .30, b + .18, 2.47, r=.02, **G); n = 5; [k.grid(lambda u, v, q=q: ((lambda x, y, t: (x * (1 - .62 * t), y * (1 - .62 * t) - .12, 2.47 + .40 * math.sin(t * 1.45)))(*[(-(a + .28) + 2 * (a + .28) * u, -(b + .28)), ((a + .28), -(b + .28) + 2 * (b + .28) * u), ((a + .28) - 2 * (a + .28) * u, (b + .28)), (-(a + .28), (b + .28) - 2 * (b + .28) * u)][q], v)), 4, 6, layer='ruggine', kind=SATIN, col=(.8, 1.25, 1.1), scale=1.5) for q in range(4)]; k.box(-.72, -.58, 2.84, .72, .34, 2.92, r=.02, **G)
    k.box(-.60, -b - .30, 2.34, .60, -b - .22, 2.385, r=.004, col=(1., .90, .70), kind=LIGHT); k.show = CLOSED; k.box(-.50, -b - .03, .98, .50, -b + .0, 2.35, r=0, layer='serranda', col=(.45, .55, .50), kind=SATIN); [k.box(x - .46, -b - .13, .78, x + .46, -b - .11, 2.36, r=0, layer='serranda', col=(.45, .55, .50), kind=SATIN) for x in (-1, 1)]; k.show = ALWAYS
@model('bancarella')
def bancarella(k, _):
    """the souvenir cart of the Molo: a wooden body on wheels, shelves of small things, straw hats, striped shirts and masks under a canvas. who buys at -y"""
    W = dict(layer='assi', flag=1, kind=MATTE, scale=1.0); N = dict(layer='noce', kind=SATIN, scale=.8); h = 1.05; k.box(-h, -.50, .28, h, .50, .86, r=.01, **W); [k.box(-h + .03 + .355 * i, -.512, .33, -h + .03 + .355 * i + .31, -.498, .80, r=.008, upto=0, **W) for i in range(6)]
    for x in (-h + .28, h - .28): [k.tube([(x + .24 * math.cos(a), y, .25 + .24 * math.sin(a)) for a in np.arange(18) * 2 * math.pi / 18], .026, 6, closed=True, **N) for y in (-.53, .53)]; [k.tube([(x + .266 * math.cos(a), y, .25 + .266 * math.sin(a)) for a in np.arange(18) * 2 * math.pi / 18], .010, 4, closed=True, col=(.10, .10, .10), upto=0) for y in (-.53, .53)]; [k.turned([(.0, -.02), (.05, -.018), (.05, .018), (.0, .02)], (x, y, .25), 10, col=IRON, kind=METAL, upto=1) if False else k.box(x - .045, y - .03, .205, x + .045, y + .03, .295, r=.02, upto=1, **N) for y in (-.53, .53)]; [k.tube([(x, y, .25), (x + .23 * math.cos(a), y, .25 + .23 * math.sin(a))], .014, 5, upto=1, **N) for y in (-.53,) for a in np.arange(8) * math.pi / 4]
    [k.tube([(x, y, .86), (x, y, 2.34)], .018, 6, **N) for x in (-h + .03, h - .03) for y in (-.46, .46)]; f = lambda u, v: (-h - .22 + (2 * h + .44) * u, -1.02 + 1.62 * v, 2.22 + .20 * math.sin(math.pi * (.12 + .80 * v)))
    n = 10
    for i in range(n): a, b = i / n, (i + 1) / n; fl, c = (3, WHITE) if i % 2 else (0, (.95, .93, .88)); k.grid(lambda u, v, a=a, b=b: f(a + (b - a) * u, v), 1, 8, layer='tela', flag=fl, col=c, kind=CLOTH, scale=.6); k.grid(lambda u, v, a=a, b=b: (lambda q: (q[0], q[1], q[2] - (.012, .02, .04)[k.lv]))(f(b + (a - b) * u, v)), 1, 8, layer='tela', flag=fl, col=tuple(.6 * q for q in c), kind=CLOTH, scale=.6, upto=1); k.grid(lambda u, v, a=a, b=b: (f(a + (b - a) * u, 0)[0], -1.022, f(0, 0)[2] - (.14 + .04 * math.sin(math.pi * u)) * (1 - v)), 4, 1, layer='tela', flag=fl, col=c, kind=CLOTH, scale=.6, par=lambda q: int(80 * max(0, 2.28 - q[2]) / .2))
    k.show = OPEN; k.mesh([(-h + .04, -.62, .90), (h - .04, -.62, .90), (h - .04, -.12, 1.10), (-h + .04, -.12, 1.10)], [(0, 1, 2, 3)], smooth=0, layer='tela', col=(.26, .13, .14)); R = np.random.default_rng(5)
    if k.lv < 2:          # rows of small things on the cloth: glass, magnets, little gondolas, boxes
        for r in range(4):
            y = -.56 + .115 * r; z = .90 + (y + .62) * .40; x = -h + .09
            while x < h - .1:
                c = [(.17, .27, .46), (.56, .16, .15), (.70, .56, .24), (.20, .42, .38), (.80, .77, .70), (.38, .19, .36), (.12, .12, .14), (.62, .36, .18)][int(R.integers(0, 8))]; q = int(R.integers(0, 3)); w = R.uniform(.05, .10)
                if q == 0 and k.lv == 0: k.turned([(.0, 0), (.022, .004), (.028, .03), (.014, .055), (.020, .075), (.0, .076)], (x + .03, y, z), 8, cap=False, col=c, kind=GLOSS)
                else: k.box(x, y - .03, z, x + w, y + .03, z + R.uniform(.02, .06), r=0, col=c, kind=SATIN, upto=0 if r % 2 else 1)
                x += w + .015
        k.pic([(-h + .10, .112, 1.14), (-.10, .112, 1.14), (-.10, .112, 1.64), (-h + .10, .112, 1.64)], SH.cell('small', 7)); k.box(-h + .05, .115, 1.08, -.02, .15, 2.18, r=.004, **N); [k.box(-h + .05, .100, zq, -.02, .118, zq + .03, r=0, upto=0, **N) for zq in (1.08, 1.68, 2.15)]
    else: k.pic([(-h + .10, -.50, .97), (h - .1, -.50, .97), (h - .1, -.12, 1.12), (-h + .10, -.12, 1.12)], SH.cell('small', 7))
    for i, x in enumerate((.16, .50, .84)):          # gondoliers' jerseys on hangers: shoulders, sleeves, folds, knitted stripes
        stripe = [(.62, .11, .11), (.09, .15, .32), (.10, .10, .12)][i]; nr = [13, 7, 1][k.lv]; yaw = (-.10, .06, -.04)[i]; pale = (.86, .85, .81)
        def cloth(u, v, x=x, i=i, yaw=yaw): q = 1 - v; w = .150 + .012 * math.sin(3 * q + i) - .035 * max(0, 1 - q * 9); X = (2 * u - 1) * w; return (x + X * math.cos(yaw), -.38 + X * math.sin(yaw) - .022 * math.cos(math.pi * (u - .5)) - .014 * math.sin(9 * u + 2 * i) * q, 2.02 - .60 * q - .055 * abs(2 * u - 1) ** 1.5 * max(0, 1 - q * 1.6) - (.022 * math.exp(-((u - .5) / .13) ** 2) if q < .02 else 0))
        for r in range(nr): c = (pale if r % 2 == 0 else stripe) if k.lv < 2 else tuple((a_ + b_) / 2 for a_, b_ in zip(pale, stripe)); k.grid(lambda u, v, r=r: cloth(u, 1 - (r + 1 - v) / nr), 10 if k.lv == 0 else 5 if k.lv == 1 else 1, 1, layer='tela', kind=CLOTH, col=c, scale=.35, par=40)
        for sg in (-1, 1):
            for r in range(6 if k.lv == 0 else 3 if k.lv == 1 else 0): m = 6 if k.lv == 0 else 3; k.grid(lambda u, v, r=r: (lambda t, e: (x + sg * (.142 + .13 * t + .035 * (e - .5) * 2 * (1 - .2 * t)), -.385 - .018 * math.sin(math.pi * e), 1.965 - .27 * t + .038 * (e - .5) * 2))((r + v) / m, u if sg < 0 else u), 3, 1, both=True, layer='tela', kind=CLOTH, col=pale if r % 2 else stripe, scale=.35, par=40, upto=1)
        k.tube([(x - .13, -.37, 1.955), (x, -.37, 2.03), (x + .13, -.37, 1.955)], .006, 5, upto=0, **N); k.tube([(x, -.37, 2.03), (x + .012, -.37, 2.10), (x, -.37, 2.14)], .003, 4, col=(.6, .6, .6), kind=METAL, upto=0)
    for i, (x, y, z) in enumerate(((-.95, -.98, 2.02), (-.62, -.98, 2.00), (-.29, -.98, 2.03), (.95, -.98, 2.01))):         # gondoliers' straw hats hanging from the edge
        a = 1.25; c, s_ = math.cos(a), math.sin(a); r0 = len(k.o); k.turned([(.09, -.002), (.168, .0), (.165, .004), (.092, .008), (.092, .075), (.085, .085), (.0, .085)], (0, 0, 0), 16, cap=False, col=(.93, .82, .55), layer='vimini', scale=.2); k.turned([(.0945, .012), (.0945, .045)], (0, 0, 0), 16, cap=False, col=[(.70, .10, .10), (.10, .16, .40)][i % 2], upto=1)
        for r in k.o[r0:]:
            for f_ in ('p', 'n'): p = r[f_].copy(); r[f_][:, 1] = p[:, 1] * c - p[:, 2] * s_; r[f_][:, 2] = p[:, 1] * s_ + p[:, 2] * c
            r['p'] += (x, y, z)
    for i, (x, z, half) in enumerate(((-.88, 1.86, 0), (-.62, 1.79, 1), (-.36, 1.87, 1), (-.12, 1.80, 0), (-.75, 2.06, 1), (-.24, 2.05, 1))):          # papier-mache masks on the back board: whole faces and half ones, gilded
        c = [(.88, .84, .75), (.60, .44, .16), (.42, .08, .11), (.86, .82, .74), (.10, .20, .30), (.80, .76, .68)][i]; z0, z1 = (-.045, .075) if half else (-.115, .10)
        def face(u, v, x=x, z=z, z0=z0, z1=z1, half=half):
            zz = z0 + (z1 - z0) * v; w = (.092 + (.018 * (2 * v - 1) if half else 0)) * math.sqrt(max(.02, 1 - ((zz - .015) / (.150 if not half else .20)) ** 2)); a_ = (u - .5) * 2; X = a_ * w; nose = .030 * math.exp(-(X / .014) ** 2 - ((zz + .022) / .032) ** 2); brow = .008 * math.exp(-((zz - .032) / .014) ** 2) * abs(math.sin(a_ * 3.1)); lips = .010 * math.exp(-(X / .024) ** 2 - ((zz + .072) / .012) ** 2)
            if half: zz += (.022 * abs(a_) ** 2 * v) - (.018 * math.exp(-(X / .018) ** 2) * (1 - v) * -1)
            return (x + X, .105 - .062 * math.sqrt(max(0, 1 - .92 * a_ * a_)) - nose - brow - lips, z + zz)
        k.grid(face, 16 if k.lv == 0 else 6, 14 if k.lv == 0 else 5, col=c, kind=SATIN, upto=1)
        for e in (-1, 1): E = [(x + e * .034 + .017 * math.cos(t), .040 + .010 * abs(math.cos(t)) + .004 * (1 if e * math.cos(t) > 0 else 0), z + .016 + .0075 * math.sin(t) + .003 * e * math.cos(t)) for t in np.arange(10) * 2 * math.pi / 10]; k.mesh(E, [tuple(range(10))], smooth=0, col=(.03, .025, .025), upto=0); k.tube([(q[0], q[1] - .001, q[2]) for q in E], .0024, 4, closed=True, col=(.78, .60, .24), kind=METAL, upto=0)
        k.tube([face(u, 1) for u in np.linspace(0, 1, 13)], .005, 5, col=(.78, .60, .24), kind=METAL, upto=0)
        if i in (1, 4): [k.tube([(x + .02 * j, .06, z + z1), (x + .034 * j, .07, z + z1 + .06), (x + .058 * j, .085, z + z1 + .10 - .01 * abs(j))], (.008, .012, .003), 5, col=[(.42, .08, .11), (.12, .20, .30)][i // 4], kind=CLOTH, upto=0) for j in (-2, -1, 0, 1, 2)]
    if k.lv < 2: [k.tube([(-.98 + .055 * i, .0, 1.62), (-.98 + .055 * i + .01, -.01, 1.40), (-.98 + .055 * i, .0, 1.18 + .03 * (i % 3))], .022, 5, layer='tela', kind=CLOTH, scale=.3, col=[(.50, .10, .12), (.12, .22, .36), (.70, .56, .30), (.16, .30, .22), (.62, .58, .52)][i % 5], upto=1) for i in range(15)]      # scarves in a row
    k.show = ALWAYS
@model('nizioleto', 'manifesto', 'croce', 'insegna_t', 'listino')
def cartelli(k, name):         # on the wall, their middle at z 0
    if name == 'nizioleto': k.pic([(-.62, -.006, -.155), (.62, -.006, -.155), (.62, -.006, .155), (-.62, -.006, .155)], flag=2, kind=MATTE)
    elif name == 'manifesto': k.box(-.39, -.035, -.56, .39, 0, .56, r=.006, col=IRON, kind=METAL); k.pic([(-.35, -.054, -.52), (.35, -.054, -.52), (.35, -.054, .52), (-.35, -.054, .52)], flag=2)
    elif name == 'listino': k.box(-.21, -.05, -.27, .21, 0, .27, r=.006, layer='noce', kind=SATIN); k.pic([(-.18, -.068, -.24), (.18, -.068, -.24), (.18, -.068, .24), (-.18, -.068, .24)], flag=2)
    else:
        e = name == 'croce'; E_ = -.16 if name != 'croce' else -.37; k.tube([(0, 0, .15 if name != 'croce' else .09), (0, E_, .15 if name != 'croce' else .09)], .014, 6, col=IRON, kind=METAL); k.tube([(0, 0, -.15 if name != 'croce' else -.09), (0, E_, -.15 if name != 'croce' else -.09)], .014, 6, col=IRON, kind=METAL); c = SH.cell('small', 9 if e else 10)
        if e:
            for (y0, y1, z0, z1) in ((-.52, -.40, -.32, .32), (-.78, -.14, -.12 + .0, .12)): pass
            V = [(-.46, -.34), (-.34, -.34)]; 
            for sx in (-1, 1): P = [(sx * .055, -.46 + q[0] * sx * 1, q[1]) for q in ((-.11, -.33), (.11, -.33), (.11, -.11), (.33, -.11), (.33, .11), (.11, .11), (.11, .33), (-.11, .33), (-.11, .11), (-.33, .11), (-.33, -.11), (-.11, -.11))]; k.mesh(P, [(0, 1, 2, 11), (10, 11, 2, 3, 4, 5, 8, 9), (8, 5, 6, 7)], smooth=0, col=(.20, .95, .45), kind=LIGHT)
            o = [(-.11, -.33), (.11, -.33), (.11, -.11), (.33, -.11), (.33, .11), (.11, .11), (.11, .33), (-.11, .33), (-.11, .11), (-.33, .11), (-.33, -.11), (-.11, -.11)]; P = [(x, -.46 + q[0], q[1]) for x in (-.054, .054) for q in o]; k.mesh(P, [(j, 12 + j, 12 + (j + 1) % 12, (j + 1) % 12) for j in range(12)], smooth=0, col=(.10, .22, .14), kind=SATIN)
        else: k.box(-.05, -.62, -.24, .05, -.14, .24, r=.008, col=(.10, .16, .34), kind=SATIN); [k.pic([(s * .0515, -.38 - s * .21, -.21), (s * .0515, -.38 + s * .21, -.21), (s * .0515, -.38 + s * .21, .21), (s * .0515, -.38 - s * .21, .21)], c) for s in (1, -1)]
@model('carretto')
def carretto(k, _):       # the porter's cart left standing, empty
    RED = dict(col=(.64, .14, .11), kind=SATIN)
    for s in (-1, 1): k.tube([(s * .24, -.72, .235), (s * .24, 0, .235), (s * .235, .10, .34), (s * .22, .12, .95), (s * .215, .18, 1.05), (s * .21, .26, 1.07)], .016, 8, **RED); [k.tube([(s * x, y + r * math.cos(a), z + r * math.sin(a)) for a in np.arange(16 if k.lv == 0 else 9) * 2 * math.pi / (16 if k.lv == 0 else 9)], t, 7, closed=True, col=(.09, .09, .09)) for x, y, z, r, t in ((.295, -.26, .19, .168, .022), (.20, -.70, .075, .060, .015))]; k.turned([(.05, -.02), (.05, .02)], (0, 0, 0), 8, upto=-1, **RED); [k.tube([(s * .295, -.26, .19), (s * .295, -.26 + .16 * math.cos(a), .19 + .16 * math.sin(a))], .006, 4, col=(.6, .6, .6), kind=METAL, upto=0) for a in np.arange(5) * 1.2566]; k.tube([(s * .20, -.70, .075), (s * .22, -.66, .23)], .010, 5, upto=1, **RED)
    [k.tube([(-.24, -.70 + .135 * i, .235), (.24, -.70 + .135 * i, .235)], .011, 6, upto=1, **RED) for i in range(6)]; k.tube([(-.295, -.26, .19), (.295, -.26, .19)], .012, 6, col=IRON, kind=METAL); [k.tube([(-.23, .11, z), (.23, .11, z)], .012, 6, **RED) for z in (.55, .85)]
@model('carro_rifiuti')
def carro_rifiuti(k, _):        # the dustman's cart, heaped with bags
    M_ = dict(col=(.62, .64, .65), kind=METAL); G = dict(col=(.22, .42, .32), kind=SATIN); k.box(-.36, -.62, .30, .36, .46, .34, r=.004, **M_); [k.box(-.36, y - .012, .34, .36, y + .012, .98, r=.004, **G) for y in (-.62, .46)]; [k.box(s * .36 - .012, -.62, .34, s * .36 + .012, .46, .98, r=.004, **G) for s in (-1, 1)]; k.tube([(-.30, .47, .92), (-.30, .74, 1.02), (.30, .74, 1.02), (.30, .47, .92)], .016, 8, **M_)
    for s in (-1, 1): [k.tube([(s * .40, y + r * math.cos(a), r + .025 + r * math.sin(a)) for a in np.arange(14) * 2 * math.pi / 14], .024, 7, closed=True, col=(.09, .09, .09)) for y, r in ((-.10, .20), (-.52, .09))]; k.turned([(.06, 0), (.06, .02)], (0, 0, 0), 6, upto=-1)
    R = np.random.default_rng(4)
    for i, (x, y, z) in enumerate(((-.16, -.40, 1.0), (.18, -.32, 1.02), (-.14, .0, 1.03), (.16, .12, 1.0), (.0, -.15, 1.22), (-.05, .28, .98))): c = [(.10, .10, .11), (.80, .82, .84), (.10, .10, .11), (.45, .62, .74)][i % 4]; k.turned([(.0, -.17), (.13, -.14), (.20, -.02), (.17, .09), (.07, .15), (.03, .17), (.05, .20)], (x, y, z), 14, cap=False, col=c, kind=SATIN, sx=1 + R.normal(0, .08), sy=1 + R.normal(0, .08))
@model('lampione', 'lampione_tre')
def lampione(k, name):
    """the city's cast-iron lamps: one lantern, or the three of rose-coloured glass round San Marco"""
    G = dict(col=(.17, .23, .21), kind=SATIN); three = 'tre' in name; H_ = 3.15 if three else 3.3
    k.turned([(.27, 0), (.27, .10), (.22, .13)], (0, 0, 0), 8, smooth=20, **STONE); k.turned([(.19, .12), (.19, .20), (.155, .24), (.14, .34), (.155, .62), (.13, .70), (.095, .76), (.11, .80), (.095, .84), (.072, 1.0), (.052, H_ - .45), (.075, H_ - .42), (.055, H_ - .37), (.045, H_ - .10), (.07, H_ - .06), (.05, H_)], (0, 0, 0), 14, **G)
    [k.box(.145 * math.cos(a) - .010, .145 * math.sin(a) - .010, .36, .145 * math.cos(a) + .010, .145 * math.sin(a) + .010, .60, r=.004, upto=0, **G) for a in np.arange(8) * math.pi / 4]; [k.box(.066 * math.cos(a) - .006, .066 * math.sin(a) - .006, 1.0, .066 * math.cos(a) + .006, .066 * math.sin(a) + .006, 1.9, r=0, upto=0, **G) for a in np.arange(8) * math.pi / 4]
    def lantern(x, y, z, q=1.):
        n = 6 if three else 4; e = math.pi / n; c = (1., .66, .72) if three else (1., .90, .72); P = lambda r, zz: [(x + r * q * math.cos(2 * math.pi * j / n + e), y + r * q * math.sin(2 * math.pi * j / n + e), z + zz * q) for j in range(n)]; V = P(.105, .04) + P(.17, .40); F = [(j, (j + 1) % n, n + (j + 1) % n, n + j) for j in range(n)]; k.mesh(V, F, smooth=0, col=c, kind=LIGHT); a, b = P(.112, .03), P(.178, .41); [k.tube([a[j], b[j]], .009 * q, 4, upto=1, **G) for j in range(n)]; V = P(.120, .0) + P(.120, .04); k.mesh(V, F + [tuple(range(n))[::-1]], smooth=0, **G); V = P(.20, .40) + P(.205, .44) + P(.12, .54) + P(.05, .60) + P(.05, .65); k.mesh(V, [(i * n + j, i * n + (j + 1) % n, (i + 1) * n + (j + 1) % n, (i + 1) * n + j) for i in range(4) for j in range(n)] + [tuple(range(n))[::-1]], smooth=0, **G); k.turned([(.03 * q, .64 * q), (.045 * q, .68 * q), (.0, .76 * q)], (x, y, z), 8, upto=1, **G)
    if three:
        lantern(0, 0, H_ + .28); k.turned([(.05, H_), (.035, H_ + .28)], (0, 0, 0), 8, cap=False, **G)
        for a in (0, math.pi): c, s_ = math.cos(a), math.sin(a); k.tube([(c * .04, s_ * .04, H_ - .30), (c * .22, s_ * .22, H_ - .42), (c * .42, s_ * .42, H_ - .34), (c * .50, s_ * .50, H_ - .16), (c * .50, s_ * .50, H_ - .02)], .017, 7, **G); k.tube([(c * .05, s_ * .05, H_ - .02), (c * .20, s_ * .20, H_ - .06), (c * .28, s_ * .28, H_ - .20), (c * .20, s_ * .20, H_ - .30), (c * .14, s_ * .14, H_ - .20)], .010, 5, upto=1, **G); lantern(c * .50, s_ * .50, H_ - .02, .92)
    else: lantern(0, 0, H_, 1.15)
# washing over a narrow street: a line of so many metres between two walls, things on it. x from wall to wall, the line's ends at z 0
@model(*[f'bucato_{l}_{i}' for l in (3, 5, 7) for i in range(2)])
def bucato(k, name):
    _, l, i = name.split('_'); l = int(l); h = l / 2; g = np.random.default_rng(l * 3 + int(i)); sag = lambda x: -.06 * l * (1 - (x / h) ** 2) * .7; k.tube([(x, 0, sag(x)) for x in np.linspace(-h, h, 9)], .005, 4, col=(.8, .8, .78)); [k.box(e - .03, -.05, -.05, e + .03, .05, .05, r=0, col=IRON, kind=METAL, upto=0) for e in (-h + .03, h - .03)]; k.show = DRY; x = -h + .45
    while x < h - .7:
        w = float(g.choice([.38, .55, .55, 1.0, 1.3])); w = min(w, h - .35 - x); 
        if w < .3: break
        c = [(.95, .95, .93), (.74, .82, .90), (.88, .50, .50), (.95, .91, .78), (.55, .62, .74), (.93, .95, .96), (.66, .76, .66)][int(g.integers(0, 7))]; L_ = .62 if w < .7 else 1.05; kindo = 'maglia' if .5 < w < .6 else 'pantaloni' if w < .4 else 'telo'; ph_ = g.uniform(0, 6)
        def f(u, v, x=x, w=w, L_=L_, kindo=kindo, ph_=ph_): 
            q = u; X = x + w * q
            if kindo == 'maglia': X = x + w * (.5 + (q - .5) * (1. if v > .66 else .66))
            if kindo == 'pantaloni': X = x + w * (.5 + (q - .5) * (1. - .12 * (1 - v)) + (.05 * (1 if q > .5 else -1) * (1 - v)))
            return (X, .03 * math.sin(9 * q * w + ph_) * (1.15 - v) + .01 * math.sin(23 * q + 3 * v), sag(X) - L_ * (1 - v) + .012 * math.sin(math.pi * q * max(2, round(w / .3))) * v)
        k.grid(f, 12, 9, layer='tela', col=c, kind=CLOTH, scale=.5, par=lambda p: int(min(230, max(0, -p[2] + sag(p[0])) * 210)))
        for a in ((x + .04), (x + w - .04)): k.box(a - .006, -.01, sag(a) - .05, a + .006, .01, sag(a) + .03, r=0, col=(.80, .62, .40), upto=0)
        x += w + .07
    k.show = ALWAYS
WALL = ('nizioleto', 'manifesto', 'croce', 'insegna_t', 'listino', 'tenda_pescheria', 'pesce_tenda_alta', 'pesce_tenda_legata', 'cartello', 'bucato')
def pack(names):
    out = {}
    for n in names:
        f, a = ALL[n]
        for lv in range(3): k = K(lv); f(k, a); v, t = k.done(ground=not n.startswith(WALL)); out[f'{n}|{lv}v'] = v; out[f'{n}|{lv}t'] = t
        print('##', n, [len(out[f'{n}|{l}t']) for l in range(3)], np.round(out[f'{n}|0v']['p'].min(0), 2).tolist(), np.round(out[f'{n}|0v']['p'].max(0), 2).tolist(), flush=True)
    return out
VD = np.dtype([('p', '<i2', 3), ('par', 'u1'), ('k', 'u1'), ('n', 'i1', 3), ('f', 'u1'), ('uv', '<i2', 2), ('c', 'u1', 3), ('l', 'u1')])
def write(z, path):
    """kit.bin, deflated: KIT1, how many; each: name 20, its reach from the middle, its height, what is small (drawn only close by), three times first index and number; then the corners and the indices (u32) of all"""
    import struct, zlib; names = list(dict.fromkeys(k.split('|')[0] for k in z if '|' in k)); V = []; I = []; H = b''; nv = ni = 0
    for n in names:
        a = z[n + '|0v']['p']; h = b''
        for l in range(3):
            v, t = z[f'{n}|{l}v'], z[f'{n}|{l}t']; q = np.zeros(len(v), VD); q['p'] = np.clip(np.round(v['p'] * 4096), -32767, 32767); q['par'] = v['par']; q['k'] = v['kind'] | v['show'] << 3; q['n'] = np.round(v['n'] * 127); q['f'] = v['flag']; q['uv'] = np.clip(np.round(v['uv'] * 2048), -32767, 32767); q['c'] = np.round(np.clip(v['c'], 0, 1) * 255); q['l'] = v['layer']; assert np.abs(v['uv']).max() < 15.9, (n, np.abs(v['uv']).max()); h += struct.pack('<3i', ni, t.size, len(v)); V.append(q); I.append(t.ravel() + nv); nv += len(v); ni += t.size
        big = max(a.max(0)[2] - a.min(0)[2], *(a.max(0)[:2] - a.min(0)[:2])) > 1.9; H += struct.pack('<20s2fi', n.encode(), float(np.hypot(a[:, 0], a[:, 1]).max()), float(a[:, 2].max()), int(not big)) + h
    b = zlib.compress(b'KIT1' + struct.pack('<3i', len(names), nv, ni) + H + np.concatenate(V).tobytes() + np.concatenate(I).astype('<u4').tobytes(), 9); open(path, 'wb').write(b); print(len(names), 'models', nv, 'corners', ni // 3, 'triangles', len(b) // 1024, 'KB')
if __name__ == '__main__':
    want = sys.argv[4:]; z = pack([n for n in ALL if not want or any(n.startswith(w) for w in want)])
    if want: z = {**np.load(OUT), **z}
    np.savez_compressed(OUT, **z); write(z, os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../../app/src/main/assets/town/kit.bin'))
