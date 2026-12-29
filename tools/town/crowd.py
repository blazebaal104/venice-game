"""The people of the quays: ten Rocketbox bodies (MIT, assets/characters/rb_*.chr) made light, in summer clothes, a short winter jacket or a long coat, in three levels of detail, and the
movements of moves.py as one table of bones both skeletons read from. Writes assets/town/people.bin and people.etc. Usage: python3 crowd.py CLIPS.npz ASSETS FOLK (what tools/town/folk.py made of each)
people.bin (deflated, little endian): 'TWN1', i32 joints, frames per skeleton, clips; per clip: 12s name, i32 first, frames, loop, f32 seconds, metres[2 skeletons], then for the clips that travel or turn that way per frame (i32 how many, f32...);
the bones: per skeleton, frame, joint: f16 x 8 (turn wxyz, place xyz, 0) as the vertex shader wants them: p' = turn * p + place. Then i32 bodies; per body 8s name, i32 skeleton, f32 head's top; per body, outfit (3), level (2): i32 vertices, indices, the
vertices (20 bytes: i16 x3 place / 8192 m, i16 kind of surface, i8 x3 normal, u8 even shade, u16 x2 uv, u8 x2 joints, u8 weight of the first, u8 0), u16 indices; then the same for the far figure: per skeleton, outfit. Then i32 things carried or worn; per thing 16s name, i32 bone (-1: with the feet), i32 1: hangs straight down from that bone, f32[3] of each skeleton: from where; then for each skeleton i32 vertices, indices, vertices (16 bytes: i16 x4 place / 8192, i8 x4 normal, u8 x4 colour, the last 0: grey, takes the wearer's), indices."""
import bpy, sys, os, struct, zlib, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'textures'))
import moves as M, chr_read
from PIL import Image, ImageDraw, ImageFilter
CLIPS, ASSETS = (sys.argv + ["", ""])[1:3] if os.path.basename(sys.argv[0]) == "crowd.py" else ("", sys.argv[1]); W = 512
SKIN, TOP, BOTTOM, SHOES, HAIR, COAT, TRIM = range(7)
BODIES = ['f01', 'f04', 'f08', 'f12', 'f17', 'm01', 'm04', 'm06', 'm12', 'm16']; LEVELS = (3400, 900)
UVB = (0, 0, 1, 0.625); UVH = (0, 0.625, 0.375, 0.375); UVR = (0.375, 0.625, 0.3125, 0.375); UVC = (0.6875, 0.625, 0.3125, 0.375)
def norm(v): return v / np.maximum(1e-9, np.linalg.norm(v, axis=-1, keepdims=True))
def body(name):
    bb, J, P, C = chr_read.load(f'{ASSETS}/characters/rb_{name}.chr'); jn = [j[0].replace('Bip01 ', '') for j in J]; R = np.array([j[2] for j in J]); par = [j[1] for j in J]
    def main(i):
        while jn[i] not in M.J: i = par[i]
        return M.J.index(jn[i])
    to = np.array([main(i) for i in range(len(J))])
    # the fingers a little bent, once for all: turned about their own knuckles
    curl = [np.eye(4) for _ in J]
    for i, n in enumerate(jn):
        if 'Finger' in n:
            up = curl[par[i]] if 'Finger' in jn[par[i]] else np.eye(4); side = 1 if n[0] == 'L' else -1; thumb = 'Finger0' in n; o = R[i][:3, 3]; h = R[jn.index(n[0] + ' Hand')][:3, 3]; k = R[jn.index(n[0] + ' Finger2')][:3, 3]; f = norm(k - h); ac = norm(R[jn.index(n[0] + ' Finger4')][:3, 3] - R[jn.index(n[0] + ' Finger1')][:3, 3])
            ax = ac; a = np.radians(12 if thumb else 24); q = M.axis(ax * (1 if np.dot(np.cross(ax, f), np.cross(f, ac) * 0 + np.array([0, 0, -1.0])) > 0 or True else -1), a); T = np.eye(4); T[:3, :3] = np.stack([M.qr(q, e) for e in np.eye(3)], 1); T[:3, 3] = o - T[:3, :3] @ o; curl[i] = up @ T
    curl = np.array(curl); V = []; F = []; base = 0
    for p in P:
        v = p['v']; w = v['w'].astype(float) / 255; pos = v['p'].astype(float); hp = np.concatenate([pos, np.ones((len(pos), 1))], 1); pp = np.einsum('nk,nkab,nb->na', w, curl[v['j']], hp)[:, :3]
        wj = np.zeros((len(v), M.N)); np.add.at(wj, (np.arange(len(v))[:, None], to[v['j']]), w); uv = v['uv'].astype(float).copy(); r = {11: UVB, 12: UVH, 13: UVR}[p['kind']]; uv = np.clip(uv, 0, 1) * [r[2], r[3]] + [r[0], r[1]]
        V.append((pp, wj, uv, np.full(len(v), p['kind']))); F.append(p['i'].reshape(-1, 3) + base); base += len(v)
    d = {n: R[jn.index(n)][:3, 3] for n in M.J}
    return [np.concatenate([a[k] for a in V]) for k in range(4)], np.concatenate(F), np.array([d[n] for n in M.J]), P
def picture(name, P):
    """the body's, head's and hair's pictures and a coat's cloth on one sheet; what is not hair is bright green"""
    im = Image.new('RGB', (W, W), (90, 80, 70)); t = f'{ASSETS}/characters/tex/'
    def put(a, r): im.paste(a.resize((int(r[2] * W), int(r[3] * W)), Image.LANCZOS), (int(r[0] * W), int(r[1] * W)))
    fill = lambda a: a
    put(Image.open(t + f'rb_{name}_body.jpg').convert('RGB'), UVB); put(Image.open(t + f'rb_{name}_head.jpg').convert('RGB'), UVH)
    if any(p['kind'] == 13 for p in P):
        h = Image.open(t + f'rb_{name}_hair.png').convert('RGBA').resize((int(UVR[2] * W), int(UVR[3] * W)), Image.LANCZOS); a = np.asarray(h).astype(float); k = a[..., 3:] > 90; c = a[..., :3]; m = c[k[..., 0]].mean(0) if k.any() else np.array([60, 45, 30.0]); im.paste(Image.fromarray(np.where(k, c * 0.8 + m * 0.2, [0, 255, 0]).astype(np.uint8)), (int(UVR[0] * W), int(UVR[1] * W)))
    # cloth: left half quilted (the short jacket), right half wool with buttons and pockets (the long coat); u runs round the body, the middle of each half is the front
    w, h = int(UVC[2] * W), int(UVC[3] * W); g = np.full((h, w), 168.0); y = np.arange(h)[:, None]; x = np.arange(w)[None]; hw = w // 2; rng = np.random.default_rng(3)
    g[:, :hw] = 176 - 62 * np.exp(-(((y % 16) - 8.0) ** 2) / 5) - 10 * np.sin(x[:, :hw] * 0.9 + y * 0.35); g[:, hw:] += rng.normal(0, 7, (h, w - hw)); g[:, hw // 2 - 1:hw // 2 + 1] = 70; c = hw + hw // 2; g[:int(h * 0.9), c - 1:c + 1] -= 60
    for b in range(4): yy = int(h * (0.16 + 0.15 * b)); g[yy - 2:yy + 2, c + 5:c + 9] = 50
    for s in (-1, 1): g[int(h * .56):int(h * .575), c + s * 18 - 6:c + s * 18 + 6] = 95
    im.paste(Image.fromarray(np.clip(np.repeat(g[..., None], 3, 2), 0, 255).astype(np.uint8)), (int(UVC[0] * W), int(UVC[1] * W))); return im
def mesh(V, F, kinds, tris):
    """thinned by Blender to [tris] triangles; back as arrays"""
    pos, wj, uv = V; bpy.ops.wm.read_factory_settings(use_empty=True); me = bpy.data.meshes.new('m'); 
    key = np.round(pos * 5000).astype(int); _, first, inv = np.unique(key, axis=0, return_index=True, return_inverse=True); inv = inv.ravel(); f = inv[F]; ok = (f[:, 0] != f[:, 1]) & (f[:, 1] != f[:, 2]) & (f[:, 0] != f[:, 2]); f = f[ok]; Fo = F[ok]; kd = kinds[Fo[:, 0]]
    me.from_pydata(pos[first].tolist(), [], f.tolist()); me.uv_layers.new(name='uv'); lay = me.uv_layers[0].data; 
    fl = [p for p in me.polygons]
    luv = uv[Fo].reshape(-1, 2); lay.foreach_set('uv', luv.ravel()); mt = kd.astype(int); [bpy.data.materials.new(str(i)) and me.materials.append(bpy.data.materials[str(i)]) for i in range(7)]; me.polygons.foreach_set('material_index', mt); me.polygons.foreach_set('use_smooth', [True] * len(me.polygons))
    ob = bpy.data.objects.new('o', me); bpy.context.scene.collection.objects.link(ob); W0 = wj[first]
    for j in range(M.N):
        g = ob.vertex_groups.new(name=str(j)); nz = np.nonzero(W0[:, j] > 0.004)[0]
        for i in nz: g.add([int(i)], float(W0[i, j]), 'REPLACE')
    if len(f) > tris: m = ob.modifiers.new('d', 'DECIMATE'); m.ratio = tris / len(f); m.use_collapse_triangulate = True
    dg = bpy.context.evaluated_depsgraph_get(); e = ob.evaluated_get(dg); q = e.to_mesh(); q.calc_loop_triangles(); nv = len(q.vertices); co = np.zeros(nv * 3); q.vertices.foreach_get('co', co); co = co.reshape(-1, 3); nr = np.zeros(nv * 3); q.vertices.foreach_get('normal', nr); nr = nr.reshape(-1, 3); ww = np.zeros((nv, M.N))
    for v in q.vertices:
        for g in v.groups: ww[v.index, g.group] = g.weight
    nl = len(q.loops); luv = np.zeros(nl * 2); q.uv_layers[0].data.foreach_get('uv', luv); luv = luv.reshape(-1, 2); nt = len(q.loop_triangles); lt = np.zeros(nt * 3, int); q.loop_triangles.foreach_get('loops', lt); vt = np.zeros(nt * 3, int); q.loop_triangles.foreach_get('vertices', vt); mi = np.zeros(nt, int); q.loop_triangles.foreach_get('material_index', mi)
    rec = np.concatenate([vt[:, None], np.round(luv[lt] * 2048).astype(int), np.repeat(mi, 3)[:, None]], 1); u, fi, iv = np.unique(rec, axis=0, return_index=True, return_inverse=True); iv = iv.ravel(); o = vt[fi]
    return co[o], norm(nr[o]), luv[lt][fi], ww[o], u[:, 3], iv.reshape(-1, 3)
def coat(rest, pos, wj, F, kind, long, female):
    """a coat over the body: rings round the trunk from the neck to the hem, two sleeves, a collar; its bones those of the body below"""
    P = []; U = []; T = []; own = kind == 11; x0 = 0.5 if long else 0.0; idx = {n: i for i, n in enumerate(M.J)}; trunk = own & (wj[:, [0, 1, 2, 3, 4, 6, 14, 10, 18]].sum(1) > 0.6); hemz = 0.50 if long else rest[0][2] - 0.10; neck = rest[4] + [0, 0, 0.02]; sh = rest[7][2]
    def ring(c, rx, ry, z, k, v, n=14):
        o = len(P)
        for i in range(n + 1): a = 2 * np.pi * i / n; P.append((c[0] + rx * np.sin(a), c[1] + ry * np.cos(a), z)); U.append((x0 + 0.5 * i / n, v))      # a = 0 at the back, half way round the front (-y)
        return o
    zs = [hemz] + list(np.linspace(hemz, sh + 0.045, 12 if long else 9)[1:]); rows = []
    for z in zs:
        m = trunk & (np.abs(pos[:, 2] - z) < 0.045) & (np.abs(pos[:, 0]) < abs(rest[7][0]) + 0.015); s = pos[m]
        if len(s) > 8 and z > rest[10][2] - 0.12: c = np.array([0, (s[:, 1].min() + s[:, 1].max()) / 2]); rx = np.abs(s[:, 0]).max() + 0.035; ry = (s[:, 1].max() - s[:, 1].min()) / 2 + 0.035; last = (c, rx, ry); low = False
        else: c, rx, ry = None, None, None
        rows.append([z, c, rx, ry])
    good = [r for r in rows if r[1] is not None][0]
    for r in rows:
        if r[1] is None: g = (good[0] - r[0]); r[1] = good[1]; r[2] = max(good[2], 0.20) + g * 0.10; r[3] = good[3] + 0.015 + g * 0.09
    hip = max(r[2] for r in rows if r[0] < rest[1][2] + 0.03)
    for r in rows:
        if r[0] < rest[0][2] + 0.06: r[2] = max(r[2], hip)
        r[2] = min(r[2], abs(rest[7][0]) + 0.055)
    # the shoulders close in towards the neck
    top = rows[-1]; top[2] = abs(rest[7][0]) * 0.93; top[3] *= 0.92; rows[-2][2] = min(rows[-2][2], abs(rest[7][0]) + 0.03); rows += [[sh + 0.070, top[1] * 0.8 + np.array([0, neck[1]]) * 0.2, abs(rest[7][0]) * 0.66, top[3] * 0.80], [neck[2] - 0.005, np.array([0, neck[1]]), 0.092, 0.088], [neck[2] + 0.055, np.array([0, neck[1] - 0.012]), 0.090, 0.092], [neck[2] + 0.03, np.array([0, neck[1] - 0.012]), 0.066, 0.068]]; n = 14; prev = None; H = rows[-1][0] - rows[0][0]
    for r in rows:
        o = ring((r[1][0], r[1][1]), r[2], r[3], r[0], 0, 1 - min(1, (r[0] - rows[0][0]) / H))
        if prev is not None:
            for i in range(n): T += [(prev + i, prev + i + 1, o + i), (o + i, prev + i + 1, o + i + 1)]
        prev = o
    nt = len(P); sl = []
    for s, (a, f, h) in enumerate(((7, 8, 9), (15, 16, 17))):
        prev = None; A, B, C2 = rest[a], rest[f], rest[h]
        for k, (t, r) in enumerate(((-0.16, 0.050), (0.0, 0.074), (0.14, 0.082), (0.5, 0.072), (0.86, 0.066), (1.0, 0.066), (1.14, 0.064), (1.5, 0.058), (1.93, 0.054), (1.94, 0.040))):
            c = A + (B - A) * t if t <= 1 else B + (C2 - B) * (t - 1); d = norm((B - A) if t < 0.9 else (C2 - B) if t > 1.1 else (C2 - A)); e = norm(np.cross(d, [0, -1.0, 0])); g = np.cross(d, e); o = len(P); q = 8
            for i in range(q + 1): an = 2 * np.pi * i / q; P.append(tuple(c + (e * np.cos(an) + g * np.sin(an)) * r * (0.94 if female else 1.04))); U.append((x0 + 0.03 + 0.12 * i / q, 0.1 + 0.4 * t / 2)); sl.append((len(P) - 1, a, f, h, t))
            if prev is not None:
                for i in range(q): T += [(prev + i, o + i, prev + i + 1), (o + i, o + i + 1, prev + i + 1)]
            prev = o
    P = np.array(P, float); U = np.array(U); T = np.array(T); w = np.zeros((len(P), M.N)); S = pos[trunk]; SW = wj[trunk]
    from scipy.spatial import cKDTree
    d, i = cKDTree(S).query(P[:nt], k=12); k = 1 / (d + 0.02); w[:nt] = (SW[i] * k[..., None]).sum(1) / k.sum(1)[:, None]
    for v in range(nt):         # the skirt hangs from the hips and is pushed by the thigh on its side
        z = P[v, 2]
        if z < rest[0][2] + 0.02:
            g = np.clip((rest[0][2] + 0.02 - z) / 0.42, 0, 1) * 0.62; x = np.clip(P[v, 0] / 0.12, -1, 1); w[v] = 0; w[v, 0] = 1 - g; w[v, 10] = g * (0.5 + 0.5 * x); w[v, 18] = g * (0.5 - 0.5 * x)
    for v, a, f, h, t in sl:
        if t < 0.85: g = np.clip((0.2 - t) / 0.4, 0, 0.45); w[v, a] = 1 - g; w[v, a - 1] = g
        else: g = np.clip((t - 0.85) / 0.3, 0, 1); w[v, a] = 1 - g; w[v, f] = g
    U = U * [UVC[2], UVC[3]] + [UVC[0], UVC[1]]
    # what is under it goes: trunk, arms down to the wrist, for the long one the tops of the legs too
    zc = pos[:, 2]; arm = wj[:, [7, 8, 15, 16]].sum(1) > 0.5; wrist = np.zeros(len(pos), bool)
    for f, h in ((8, 9), (16, 17)): L = rest[h] - rest[f]; t = ((pos - rest[f]) @ L) / (L @ L); wrist |= (wj[:, [f, h]].sum(1) > 0.5) & (t > 0.86)
    under = own & ((arm & ~wrist) | (~arm & ~wrist & (wj[:, [9, 17]].sum(1) < 0.4) & (zc > hemz + 0.05) & (zc < neck[2] + 0.02))); return P, w, U, T, under
def small(rest, long, female):
    """somebody seen from a hundred metres: some 150 triangles on the same bones, coloured by their clothes alone (uv: a bit of cheek, on every sheet in the same place)"""
    P = []; K = []; Wt = []; T = []
    def tube(rows, n, kind):
        prev = None
        for c, rx, ry, w in rows:
            o = len(P)
            for i in range(n): a = 2 * np.pi * i / n; P.append((c[0] + rx * np.sin(a), c[1] + ry * np.cos(a), c[2])); K.append(kind); Wt.append(w)
            if prev is not None:
                for i in range(n): j = (i + 1) % n; T.extend([(prev + i, prev + j, o + i), (o + i, prev + j, o + j)])
            prev = o
        o = prev; [T.append((o, o + i, o + i + 1)) for i in range(1, n - 1)]
    def w(**k): v = np.zeros(M.N); [v.__setitem__(M.J.index(a.replace('_', ' ')), b) for a, b in k.items()]; return v
    r = rest; hip = r[0]; hd = r[5]; f = 0.9 if female else 1.0; g = 0.04 if long is not None else 0.0
    for t, c, a, s in ((10, 11, 12, 'L'), (18, 19, 20, 'R')): tube([(r[a] + [0, -0.05, -0.09], 0.05, 0.12, w(**{s + '_Foot': 1})), (r[a], 0.05, 0.06, w(**{s + '_Calf': 1})), (r[c], 0.06, 0.065, w(**{s + '_Calf': .5, s + '_Thigh': .5})), (r[t] + [0, 0, 0.02], 0.09, 0.10, w(**{s + '_Thigh': .6, 'Pelvis': .4}))], 5, BOTTOM)
    up = COAT if long is not None else TOP; rows = []
    if long: rows += [(np.array([0, hip[1], 0.50]), 0.23, 0.20, w(L_Thigh=.3, R_Thigh=.3, Pelvis=.4))]
    rows += [(hip + [0, 0, -0.10], 0.17 * f + g, 0.13 + g, w(Pelvis=1)), (r[2] , 0.145 * f + g, 0.115 + g, w(Spine1=1)), (r[7] * [0, 1, 1] + [0, 0, -0.04], abs(r[7][0]) + 0.03, 0.12 + g, w(Spine2=1)), (r[4] + [0, 0, 0.0], 0.075, 0.075, w(Neck=1))]; tube(rows, 7, up)
    for a, b, c, s in ((7, 8, 9, 'L'), (15, 16, 17, 'R')): e = r[c] - r[b]; tube([(r[c] + e * 0.35, 0.03, 0.03, w(**{s + '_Hand': 1})), (r[c], 0.04 + g / 2, 0.04 + g / 2, w(**{s + '_Forearm': 1})), (r[b], 0.045 + g / 2, 0.045 + g / 2, w(**{s + '_Forearm': .5, s + '_UpperArm': .5})), (r[a], 0.06 + g / 2, 0.06 + g / 2, w(**{s + '_UpperArm': 1}))], 4, up)
    tube([(hd + [0, -0.02, 0.0], 0.055, 0.065, w(Head=1)), (hd + [0, -0.03, 0.09], 0.075, 0.095, w(Head=1))], 6, SKIN); tube([(hd + [0, -0.015, 0.09], 0.08, 0.10, w(Head=1)), (hd + [0, -0.01, 0.17], 0.078, 0.098, w(Head=1)), (hd + [0, -0.01, 0.215], 0.035, 0.05, w(Head=1))], 6, HAIR)
    P = np.array(P); T = np.array(T); n = np.zeros_like(P); fn = np.cross(P[T[:, 1]] - P[T[:, 0]], P[T[:, 2]] - P[T[:, 0]]); [np.add.at(n, T[:, k], fn) for k in range(3)]; return P, norm(n), np.tile([[0.0, 0.0]], (len(P), 1)), np.array(Wt), np.array(K), T
def zones(pos, wj, uv, kind, F, name, rest, cold):
    """what each bit is made of: whole pieces of the picture (what is sewn together), and the picture's own mask for the skin"""
    from scipy.sparse import coo_matrix; from scipy.sparse.csgraph import connected_components
    n = len(pos); e = np.concatenate([F[:, [0, 1]], F[:, [1, 2]]]); _, c = connected_components(coo_matrix((np.ones(len(e)), (e[:, 0], e[:, 1])), (n, n)), directed=False); z = np.full(n, TOP); leg = wj[:, [10, 11, 18, 19]].sum(1); foot = wj[:, [12, 13, 20, 21]].sum(1); hand = wj[:, [9, 17]].sum(1)
    sk = np.zeros(n, bool)
    for k, part, r in ((11, 'body', UVB), (12, 'head', UVH)): m = np.asarray(Image.open(f'{ASSETS}/characters/tex/rb_{name}_{part}_skin.png').convert('L')); i = kind == k; q = (uv[i] - r[:2]) / r[2:]; sk[i] = m[np.clip((q[:, 1] * m.shape[0]).astype(int), 0, m.shape[0] - 1), np.clip((q[:, 0] * m.shape[1]).astype(int), 0, m.shape[1] - 1)] > 100
    for i in np.unique(c):
        m = c == i
        if kind[m][0] != 11: continue
        z[m] = SHOES if foot[m].mean() > 0.5 else BOTTOM if leg[m].mean() > 0.4 else SKIN if hand[m].mean() > 0.6 else TOP
    z[sk & (kind == 11) & (z != SHOES) & ~((leg > 0.4) & cold)] = SKIN; z[(leg > 0.4) & (z == SKIN) & cold] = BOTTOM; z[(foot > 0.5) & (z == TOP)] = SHOES; z[kind == 12] = SKIN; z[(kind == 12) & ~sk & (pos[:, 2] > rest[5][2] + 0.04) & (pos[:, 1] > rest[5][1] - 0.02)] = HAIR; z[kind == 13] = HAIR; return z
def pack(me, im, plain=False):
    co, nr, uv, ww, kd, t = me; a = np.asarray(im).astype(float) / 255; j = np.argsort(-ww, axis=1)[:, :2]; w = np.take_along_axis(ww, j, 1); w0 = np.round(255 * w[:, 0] / np.maximum(1e-6, w.sum(1))).astype(int); mean = np.zeros(7); px = (a[np.clip((uv[:, 1] * a.shape[0]).astype(int), 0, a.shape[0] - 1), np.clip((uv[:, 0] * a.shape[1]).astype(int), 0, a.shape[1] - 1)] ** 2) @ [0.3, 0.59, 0.11]
    for k in range(7): mean[k] = np.median(px[kd == k]) if (kd == k).any() else 0.3
    v = np.zeros(len(co), np.dtype([('p', '<i2', 3), ('k', '<i2'), ('n', 'i1', 3), ('s', 'u1'), ('uv', '<u2', 2), ('j', 'u1', 2), ('w', 'u1'), ('x', 'u1')])); v['p'] = np.round(np.clip(co, -3.9, 3.9) * 8192); v['k'] = kd; v['n'] = np.round(nr * 127); v['s'] = np.clip(np.round(np.sqrt(np.maximum(mean[kd], 0.004)) * 255), 8, 255); v['uv'] = np.round(np.clip(uv, 0, 1) * 65535); v['s'] = 0 if plain else v['s']; v['j'] = j; v['w'] = w0
    return struct.pack('<2i', len(v), t.size) + v.tobytes() + t.astype('<u2').tobytes() + (b'\0\0' if t.size % 2 else b'')
class Prop:
    """something carried or worn: plain coloured triangles about a bone, in the place where the body stands at rest"""
    def __init__(s): s.v = []; s.t = []; s.up = None
    def poly(s, P, c, tint=0):
        P = np.asarray(P, float); n = np.cross(P[1] - P[0], P[2] - P[0]); n /= max(1e-9, np.linalg.norm(n)); b = len(s.v); s.v += [(p, n, c, tint) for p in P]; s.t += [(b, b + i, b + i + 1) for i in range(1, len(P) - 1)]
    def ring(s, rows, c, n=8, tint=0, cap=True):
        """[(centre, rx, ry)] upwards along z"""
        g = [[(o[0] + rx * math.cos(2 * math.pi * i / n), o[1] + ry * math.sin(2 * math.pi * i / n), o[2]) for i in range(n)] for o, rx, ry in rows]
        for a, b in zip(g, g[1:]): [s.poly([a[i], a[(i + 1) % n], b[(i + 1) % n], b[i]], c, tint) for i in range(n)]
        cap and s.poly(g[-1], c, tint)
    def box(s, x0, y0, z0, x1, y1, z1, c, tint=0):
        A = [(x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)]; [s.poly([A[i] for i in f], c, tint) for f in ((0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7), (4, 5, 6, 7), (3, 2, 1, 0))]
    def rod(s, a, b, r, c, n=5):
        a, b = np.array(a, float), np.array(b, float); d = norm(b - a); u = norm(np.cross(d, [0.3, 0.9, 0.2])); w = np.cross(d, u); g = [[p + (u * math.cos(2 * math.pi * i / n) + w * math.sin(2 * math.pi * i / n)) * r for i in range(n)] for p in (a, b)]; [s.poly([g[0][i], g[0][(i + 1) % n], g[1][(i + 1) % n], g[1][i]], c) for i in range(n)]
    def bytes(s):
        v = np.zeros(len(s.v), np.dtype([('p', '<i2', 4), ('n', 'i1', 4), ('c', 'u1', 4)])); v['p'][:, :3] = np.round(np.array([a[0] for a in s.v]) * 8192); v['n'][:, :3] = np.round(np.array([a[1] for a in s.v]) * 127); v['c'][:, :3] = np.round(np.array([a[2] for a in s.v]) * 255); v['c'][:, 3] = [0 if a[3] else 255 for a in s.v]; t = np.array(s.t, '<u2').ravel(); return struct.pack('<2i', len(v), len(t)) + v.tobytes() + t.tobytes() + (b'\0\0' if len(t) % 2 else b'')
import math
def props(rest, clips):
    """name -> (bone, -1: goes with the feet, Prop)"""
    o = {}; mid = (rest[7] + rest[15]) / 2; B = {n: i for i, n in enumerate(M.J)}; IRON = (.10, .10, .11); WOOD = (.40, .27, .16)
    def hang(name, side): c = clips[name][0]; h = B[side + ' Hand']; q = c.q[len(c.q) // 2, h]; return h, (lambda v: M.qr(M.qc(q), np.asarray(v, float)) + rest[h])        # what hangs straight down from a hand at rest in that clip
    p = Prop(); h = mid + [-.17, -.27, -.13]; top = h + [.05, .05, 1.02]; p.rod(h - [0, 0, .06], top, .009, IRON); n = 8; R = .56; rim = [top + [R * math.cos(2 * math.pi * i / n), R * math.sin(2 * math.pi * i / n), -.21] for i in range(n)]; in_ = [top + [R * .55 * math.cos(2 * math.pi * i / n), R * .55 * math.sin(2 * math.pi * i / n), -.05] for i in range(n)]
    for i in range(n): j = (i + 1) % n; f = (.5, .5, .5) if i % 2 else (.46, .46, .46); p.poly([rim[i], rim[j], in_[j], in_[i]], f, 1); p.poly([in_[i], in_[j], top], f, 1)
    o['ombrello'] = (3, p)
    p = Prop(); c = rest[5]; p.ring([(c + [0, -.004, .118], .090, .108), (c + [0, -.006, .150], .092, .110), (c + [0, -.008, .185], .078, .095), (c + [0, -.004, .225], .040, .048)], (.5, .5, .5), 9, 1); p.ring([(c + [0, -.004, .222], .024, .024), (c + [0, -.004, .25], .026, .026), (c + [0, -.004, .268], .012, .012)], (.62, .62, .62), 6, 1); o['berretto'] = (5, p)
    p = Prop(); c = rest[5]; p.ring([(c + [0, -.012, .115], .150, .175), (c + [0, -.012, .125], .150, .175)], (.42, .42, .42), 12, 1); p.ring([(c + [0, -.012, .12], .088, .106), (c + [0, -.010, .215], .080, .096), (c + [0, -.008, .235], .062, .075)], (.5, .5, .5), 10, 1); o['cappello'] = (5, p)
    p = Prop(); c = rest[4]; p.ring([(c + [0, -.015, -.012], .098, .100), (c + [0, -.022, .030], .104, .108), (c + [0, -.024, .075], .088, .094)], (.5, .5, .5), 9, 1, False); p.box(.01, c[1] - .165, c[2] - .32, .075, c[1] - .138, c[2] + .0, (.46, .46, .46), 1); o['sciarpa'] = (4, p)
    p = Prop(); c = mid; y = rest[3][1] + .13; p.box(-.15, y, c[2] - .40, .15, y + .16, c[2] + .06, (.5, .5, .5), 1); p.box(-.11, y + .16, c[2] - .36, .11, y + .21, c[2] - .12, (.40, .40, .40), 1); [p.box(e - .022, c[1] - .15, c[2] - .30, e + .022, y, c[2] + .075, (.36, .36, .36), 1) for e in (-.105, .105)]; o['zaino'] = (3, p)
    j, g = hang('walk', 'L'); p = Prop(); g = lambda v: np.asarray(v, float); q = [[g((x, y, zz)) for x, y in ((-.05, -.15), (.05, -.15), (.05, .15), (-.05, .15))] for zz in (-.48, -.18)]; [p.poly([q[0][i], q[0][(i + 1) % 4], q[1][(i + 1) % 4], q[1][i]], (.5, .5, .5) if i % 2 else (.44, .44, .44), 1) for i in range(4)]; p.poly([q[1][i] for i in range(4)], (.2, .2, .2), 1); [p.rod(g((0, e, -.18)), g((0, 0, -.08)), .006, WOOD) for e in (-.09, .09)]; o['borsa'] = (j, p); p.up = rest[j]
    p = Prop(); c = mid + [.24, -.28, -.09]; p.ring([(c, .17, .17), (c + [0, 0, .015], .18, .18)], (.62, .63, .65), 12); [p.ring([(c + [a, b, .015], .028, .028), (c + [a, b, .10], .034, .034)], (.95, .94, .90) if a < 0 else (.80, .36, .12), 6) for a, b in ((-.07, .05), (.07, -.03), (.0, -.10))]; o['vassoio'] = (3, p)
    p = Prop(); y = -.52
    for e in (-.21, .21): p.rod((e, y, .20), (e, y + .06, 1.06), .015, (.72, .16, .12)); p.rod((e, y + .06, 1.06), (e, y + .15, 1.08), .015, IRON); p.rod((e * 1.2 - .022, y - .02, .12), (e * 1.2 + .022, y - .02, .12), .12, (.07, .07, .07), 10); [p.poly([(e * 1.2 + k, y - .02 + .12 * math.cos(a) * (1 if k > 0 else -1), .12 + .12 * math.sin(a)) for a in np.arange(10) * math.pi / 5], (.30, .30, .31)) for k in (-.023, .023)]
    p.box(-.24, y - .40, .20, .24, y + .02, .23, (.30, .30, .32)); [p.box(-.23, y - .39, .23 + .27 * i, .23, y - .02, .48 + .27 * i, [(.62, .48, .30), (.72, .60, .42), (.36, .50, .58)][i]) for i in range(3)]; o['carrello'] = (-1, p)
    j, g = hang('drink', 'R'); p = Prop(); q = [[g((.0 + r * math.cos(a), -.035 + r * math.sin(a), zz)) for a in np.arange(6) * math.pi / 3] for r, zz in ((.020, -.05), (.034, .05))]; [p.poly([q[0][i], q[0][(i + 1) % 6], q[1][(i + 1) % 6], q[1][i]], (.86, .40, .10)) for i in range(6)]; p.poly(q[1], (.95, .60, .25)); o['bicchiere'] = (j, p)
    j, g = hang('photo', 'R'); p = Prop(); q = [g(v) for v in ((-.0, -.05, -.02), (.15, -.05, -.02), (.15, -.05, .065), (.0, -.05, .065))]; p.poly(q, (.06, .06, .07)); p.poly(q[::-1], (.35, .42, .50)); o['telefono'] = (j, p); return o
def sheet_all(sheets):
    """sixteen people's pictures on one sheet, four by four, each 1024 x 512, with every smaller size made from each picture alone (no neighbour bleeds in)"""
    import etc2; out = b''; k = 0; w, h = 4096, 2048; n = 0
    while k < 8:
        im = np.zeros((h >> k, w >> k, 3), np.uint8); a, b = 1024 >> k, 512 >> k
        for i, q in enumerate(sheets): im[i // 4 * b:i // 4 * b + b, i % 4 * a:i % 4 * a + a] = np.asarray(Image.fromarray(q).resize((a, b), Image.BOX))
        e = etc2.encode_image(im); out += struct.pack('>i', len(e)) + e; k += 1; n += 1
    return b'ETC2' + struct.pack('>3i', w, h, n) + out
if __name__ == '__main__':
    import folk; FOLK = sys.argv[3]; z = np.load(CLIPS); names = folk.WOMEN + folk.MEN; sheets = []; bodies = b''; meshes = b''; tot = []; rests = {g: body(n)[2] for g, n in (('f', 'f01'), ('m', 'm01'))}
    for name in names:
        d = np.load(f'{FOLK}/{name}.npz'); im = Image.fromarray(d['sheet']); sheets.append(d['sheet']); fem = name in folk.WOMEN; bodies += struct.pack('<8si7f', name.encode(), 0 if fem else 1, float(d['top']), *[float(v) for v in d['skin']], *[max(.004, float(v)) for v in d['mane']])
        for fit in range(3):
            for l in range(3): q = [d[f'{fit}{l}{a}'] for a in ('p', 'n', 'uv', 'w', 'k', 't')]; meshes += pack(q, im); tot.append(len(q[5]))
    far = b''
    for g in 'fm':
        for lg in (None, False, True): me = small(rests[g], lg, g == 'f'); far += pack(me, Image.fromarray(sheets[0]), True)
    clips = [M.build(z, M.Body(rests[g])) for g in 'fm']; nm = list(clips[0]); head = b''; rows = [[], []]; at = 0
    for n in nm:
        c, l, r, d = clips[0][n]; c1 = clips[1][n]; head += struct.pack('<12s3i3f', n.encode(), at, c.n, l, (c.n - 1) / c.fps, d, c1[3]); head += struct.pack('<i', 0) if r is None else struct.pack('<i', c.n) + np.asarray(r, '<f4').tobytes() + np.asarray(c1[2], '<f4').tobytes(); at += c.n
        for g in (0, 1):
            k = clips[g][n][0]; assert k.n == c.n, n; p = k.fk(); t = p - M.qr(k.q, np.broadcast_to(k.B.rest, p.shape)); q = k.q; rows[g].append(np.concatenate([q, t, np.zeros(t.shape[:2] + (1,))], -1).astype('<f2'))
    import carry; pr = [carry.pieces(rests[g], clips[i]) for i, g in enumerate('fm')]; print('## carried', {n: len(q[1].t) // 3 for n, q in pr[0].items()}); tail = struct.pack('<i', len(pr[0])) + b''.join(struct.pack('<16s2i6f', n.encode(), pr[0][n][0], int(pr[0][n][1].up is not None), *(list(pr[0][n][1].up) + list(pr[1][n][1].up) if pr[0][n][1].up is not None else [0.] * 6)) + pr[0][n][1].bytes() + pr[1][n][1].bytes() for n in pr[0])
    out = b'TWN2' + struct.pack('<3i', M.N, at, len(nm)) + head + b''.join(np.concatenate(r).tobytes() for r in rows) + struct.pack('<i', len(names)) + bodies + meshes + far + tail
    open(f'{ASSETS}/town/people.bin', 'wb').write(zlib.compress(out, 9)); open(f'{ASSETS}/town/people.etc', 'wb').write(sheet_all(sheets)); np.savez('/tmp/town_clips.npz', **{f'{g}_{n}_{a}': getattr(clips[i][n][0], a) for i, g in enumerate('fm') for n in nm for a in ('q', 'root')})
    print('##', len(nm), 'movements', at, 'frames; triangles', np.reshape(tot, (-1, 3, 3)).mean(0).round().tolist(), os.path.getsize(f'{ASSETS}/town/people.bin') // 1024, os.path.getsize(f'{ASSETS}/town/people.etc') // 1024, 'KB')
