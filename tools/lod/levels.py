"""More distance levels for every hand-built model: <name>_lod.mesh (where there is none), _lod2, _lod3, _lod4, and <name>.lods,
which says from how many metres each is drawn (render/LodChain.kt reads it).

A level is made for a distance, not for a ratio: parts smaller than a pixel there go, then the rest is collapsed as far as it can be
while its surface stays within one pixel (at 1080 lines) of the full model, measured both ways on thousands of points. A level that would
not save at least a third against the one before is not written.
  python3 tools/lod/levels.py ASSETS [name...]      e.g. landmarks/rialto bridges/bridge_scalzi (default: all)"""
import os, sys, glob, struct, zlib, math
import numpy as np, bpy
from mathutils.bvhtree import BVHTree
A = sys.argv[1]; PX = 1015.0                      # pixels a metre covers at one metre: 1080 lines, 56 degrees
STEPS = ((110, '_lod'), (330, '_lod2'), (600, '_lod3'), (1000, '_lod4'))
# rooms and gates only ever seen from close by, the station (its own script makes its levels)
SKIP = ('ferrovia', 'ws_', 'police_')

def read(p):
    b = zlib.decompress(open(p, 'rb').read()); n = struct.unpack('>i', b[:4])[0]; return np.frombuffer(b[4:4 + n * 48], '>f4').reshape(n // 3, 3, 12).astype(np.float32)
def write(p, a): a = a.reshape(-1, 12); open(p, 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9))

def points(P, n, rng):
    e = np.cross(P[:, 1] - P[:, 0], P[:, 2] - P[:, 0]); w = np.linalg.norm(e, axis=1); w = w / w.sum(); t = rng.choice(len(P), n, p=w); u = rng.random((n, 2)); f = u.sum(1) > 1; u[f] = 1 - u[f]
    return P[t, 0] + (P[t, 1] - P[t, 0]) * u[:, :1] + (P[t, 2] - P[t, 0]) * u[:, 1:]
def tree(P): return BVHTree.FromPolygons(P.reshape(-1, 3).tolist(), np.arange(len(P) * 3).reshape(-1, 3).tolist())
def off(pts, tr): return np.array([tr.find_nearest(p)[3] or 0.0 for p in pts.tolist()])

def parts(a):
    """which connected part each triangle belongs to"""
    q = np.round(a[:, :, :3].reshape(-1, 3) / 0.004).astype(np.int64); _, inv = np.unique(q, axis=0, return_inverse=True); inv = inv.reshape(-1, 3); up = np.arange(inv.max() + 1)
    while True:
        lo = up[inv].min(1); new = up.copy()
        for k in range(3): np.minimum.at(new, inv[:, k], lo)
        new = new[new]
        if (new == up).all(): return up[inv[:, 0]], inv
        up = new

class Model:
    def __init__(s, a):
        bpy.ops.wm.read_factory_settings(use_empty=True); keys = {}; _, inv = parts(a); pos = np.zeros((inv.max() + 1, 3), np.float32); pos[inv.ravel()] = a[:, :, :3].reshape(-1, 3)
        ok = (inv[:, 0] != inv[:, 1]) & (inv[:, 1] != inv[:, 2]) & (inv[:, 0] != inv[:, 2]); a = a[ok]; inv = inv[ok]; _, i = np.unique(np.sort(inv, 1), axis=0, return_index=True); a = a[i]; inv = inv[i]
        me = bpy.data.meshes.new('m'); me.from_pydata(pos.tolist(), [], inv.tolist()); at = [tuple(np.round(x, 3)) for x in a[:, 0, 8:12].tolist()]
        for k in at: keys.setdefault(k, len(keys))
        for k in range(len(keys)): me.materials.append(bpy.data.materials.new('m%d' % k))
        me.polygons.foreach_set('material_index', [keys[k] for k in at]); uv = me.uv_layers.new(name='u'); t = a[:, :, 6:8].copy()
        # from_pydata keeps the corners' order
        uv.data.foreach_set('uv', t.reshape(-1)); s.ob = bpy.data.objects.new('m', me); bpy.context.scene.collection.objects.link(s.ob); s.mod = s.ob.modifiers.new('d', 'DECIMATE'); s.mod.use_collapse_triangulate = True; s.keys = [None] * len(keys)
        for k, v in keys.items(): s.keys[v] = k
    def at(s, ratio):
        s.mod.ratio = ratio; dg = bpy.context.evaluated_depsgraph_get(); dg.update(); me = s.ob.evaluated_get(dg).to_mesh(); me.calc_loop_triangles(); n = len(me.loop_triangles); o = np.zeros((n, 3, 12), np.float32)
        if n:
            v = np.zeros(len(me.vertices) * 3, np.float32); me.vertices.foreach_get('co', v); v = v.reshape(-1, 3); vi = np.zeros(n * 3, np.int32); me.loop_triangles.foreach_get('vertices', vi); li = np.zeros(n * 3, np.int32); me.loop_triangles.foreach_get('loops', li)
            uv = np.zeros(len(me.loops) * 2, np.float32); me.uv_layers[0].data.foreach_get('uv', uv); m = np.zeros(n, np.int32); me.loop_triangles.foreach_get('material_index', m)
            o[:, :, :3] = v[vi].reshape(n, 3, 3); o[:, :, 6:8] = uv.reshape(-1, 2)[li].reshape(n, 3, 2); o[:, :, 8:12] = np.array(s.keys, np.float32)[m][:, None]
            e = np.cross(o[:, 1, :3] - o[:, 0, :3], o[:, 2, :3] - o[:, 0, :3]); l = np.linalg.norm(e, axis=1); o[:, :, 3:6] = (e / np.maximum(l, 1e-12)[:, None])[:, None]; o = o[l > 1e-8]
        s.ob.evaluated_get(dg).to_mesh_clear(); return o

def snapped(a, cell):
    """corners closer than [cell] made one: rails, kerbs and thin boxes become the plain strips they look like from there"""
    P = a[:, :, :3].reshape(-1, 3); _, inv = np.unique(np.floor(P / cell).astype(np.int64), axis=0, return_inverse=True); inv = inv.ravel(); s = np.zeros((inv.max() + 1, 3)); np.add.at(s, inv, P); s /= np.bincount(inv)[:, None]
    o = a.copy(); o[:, :, :3] = s[inv].reshape(-1, 3, 3); t = inv.reshape(-1, 3); ok = (t[:, 0] != t[:, 1]) & (t[:, 1] != t[:, 2]) & (t[:, 0] != t[:, 2]); return o[ok]

def level(a, D, rng):
    """the lightest version of [a] within a pixel at D metres"""
    tol = D / PX; lab, _ = parts(a); u, k = np.unique(lab, return_inverse=True); lo = np.full((len(u), 3), 1e9); hi = -lo
    for c in range(3): np.minimum.at(lo, k, a[:, c, :3]); np.maximum.at(hi, k, a[:, c, :3])
    size = np.sort(hi - lo, 1)                    # a part goes when it is under a pixel in two directions (a wire) or lies in under one
    b = a[(size[:, 1] > tol * (1.0 if D < 500 else 1.7))[k]]
    if len(b) < 24: b = a
    full = points(b[:, :, :3], 6000, rng); tf = tree(b[:, :, :3])
    def err(o): return max(np.percentile(off(full, tree(o[:, :, :3])), 98), np.percentile(off(points(o[:, :, :3], 3000, rng), tf), 98)) if len(o) > 11 else 1e9
    best = b
    for cell in (0.0, 0.8, 1.3):
        c = b if cell == 0 else snapped(b, tol * cell)
        if len(c) < 12: continue
        m = Model(c); lo_, hi_ = math.log(0.004), 0.0
        for _ in range(7):
            q = (lo_ + hi_) / 2; o = m.at(math.exp(q))
            if err(o) <= tol: hi_ = q; best = o if len(o) < len(best) else best
            else:
                lo_ = q
                if len(o) > len(best): break
    return best, err(best) if best is not b else 0.0

if __name__ == '__main__':
    names = sys.argv[2:] or [d + '/' + os.path.basename(p)[:-5] for d in ('landmarks', 'bridges', 'live') for p in sorted(glob.glob(os.path.join(A, d, '*.mesh')))]
    names = [n for n in names if not any(x in n for x in ('_lod', '_far', '_d0')) and not n.split('/')[1].startswith(SKIP) and not n.endswith(('_hi', '_lo'))]; T = np.zeros(5, int)
    for n in names:
        p = os.path.join(A, n); a = read(p + '.mesh'); rng = np.random.default_rng(7); had = os.path.exists(p + '_lod.mesh') and '--all' not in sys.argv; prev = len(read(p + '_lod.mesh')) if had else len(a); out = []; rep = ['%d' % len(a)]; src = a; c = [len(a)]
        for D, suf in STEPS:
            if suf == '_lod' and had:
                o, e = level(src, D, rng)          # an older light version that hardly saves anything is replaced
                if len(o) < prev * 0.67: write(p + '_lod.mesh', o); rep.append('(was %d)' % prev); prev = len(o)
                out.append(D); rep.append('%d' % prev); c.append(prev); continue
            if prev < 60 and out: break
            o, e = level(src, D, rng)
            if len(o) > prev * 0.67: c.append(prev); continue
            write(p + ('_lod' if not out else '_lod%d' % (len(out) + 1)) + '.mesh', o); out.append(D); prev = len(o); c.append(prev); rep.append('%d @%dm %.2fm' % (prev, D, e))
        c += [prev] * (5 - len(c)); T += np.array(c[:5])
        if out: open(p + '.lods', 'w').write('levels ' + ' '.join(map(str, out)) + '\n')
        print('%-34s %s' % (n, '  '.join(rep)), flush=True)
    print('together: ' + '  '.join('%d' % t for t in T))
