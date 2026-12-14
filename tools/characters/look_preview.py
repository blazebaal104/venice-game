"""Assemble a preset + wardrobe garments exactly like ChrData.loadLook does (same scaling),
then render a shaded, textured, z-buffered front view. This is the fit-check tool: if skin
phases through a garment here, it does on the phone too.

usage: python3 -I look_preview.py OUT.png preset=mhp_bruce top=fab_hoodie bottom=fab_jeans shoes=fab_boots [build=0.5] [yaw=0.6] [size=700]
Garment ids are wardrobe .chr stems. top/bottom may also be an outfit garment.
"""
import sys, os, copy
import numpy as np
from PIL import Image
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from chr_preview import read, posed

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..',
                    'app', 'src', 'main', 'assets', 'characters')
TOP, BOTTOM, SHOES, OUTFIT, SKIN_BODY = 7, 8, 9, 10, 2


def rest(c, name):
    for nm, par, m in c['joints']:
        if nm == name:
            return m[:3, 3]
    return None


def assemble(preset, top=None, bottom=None, shoes=None):
    c = read(os.path.join(ROOT, preset + '.chr'))
    c = copy.deepcopy(c)
    head = rest(c, 'head')
    outfit = False
    donors = []
    for gid, slot_joint in ((top, 'upperarm_l'), (bottom, 'thigh_l'), (shoes, 'upperarm_l')):
        if not gid:
            continue
        d = read(os.path.join(ROOT, 'wardrobe', gid + '.chr'))
        kinds = {p['kind'] for p in d['parts']}
        if OUTFIT in kinds:
            outfit = True
        donors.append((gid, d, slot_joint))
    if top or outfit:
        c['parts'] = [p for p in c['parts'] if p['kind'] != TOP]
    if bottom or outfit:
        c['parts'] = [p for p in c['parts'] if p['kind'] != BOTTOM]
    for gid, d, slot_joint in donors:
        a, b = rest(c, slot_joint), rest(d, slot_joint)
        sx = float(np.clip(abs(a[0]) / abs(b[0]), 0.8, 1.25)) if a is not None and b is not None and abs(b[0]) > 0.03 else 1.0
        dh = rest(d, 'head')
        sz = float(np.clip(head[2] / dh[2], 0.8, 1.25)) if dh is not None and dh[2] > 0.5 else 1.0
        for p in d['parts']:
            if p['kind'] not in (TOP, BOTTOM, SHOES, OUTFIT):
                continue
            p = copy.deepcopy(p)
            p['v']['p'] = p['v']['p'] * np.array([sx, sx, sz], np.float32)
            p['garment'] = gid
            c['parts'].append(p)
    return c


def region_of(jname):
    if jname.endswith('_l') and any(k in jname for k in ('arm','clavicle','hand')): return 'arm_l'
    if jname.endswith('_r') and any(k in jname for k in ('arm','clavicle','hand')): return 'arm_r'
    if jname.endswith('_l') and any(k in jname for k in ('thigh','calf','foot','ball')): return 'leg_l'
    if jname.endswith('_r') and any(k in jname for k in ('thigh','calf','foot','ball')): return 'leg_r'
    return 'torso'

def assemble_fixed(preset, top=None, bottom=None, shoes=None):
    """Anchored fit + conform-to-body clearance + covered-skin hiding (mirrors the Kotlin fix)."""
    from scipy.spatial import cKDTree
    c = read(os.path.join(ROOT, preset + '.chr')); c = copy.deepcopy(c)
    pelvis = rest(c, 'pelvis'); neck = rest(c, 'neck_01')
    outfit = False; donors = []
    for gid in (top, bottom, shoes):
        if not gid: continue
        d = read(os.path.join(ROOT, 'wardrobe', gid + '.chr'))
        if OUTFIT in {p['kind'] for p in d['parts']}: outfit = True
        donors.append((gid, d))
    if top or outfit: c['parts'] = [p for p in c['parts'] if p['kind'] != TOP]
    if bottom or outfit: c['parts'] = [p for p in c['parts'] if p['kind'] != BOTTOM]
    skin = [p for p in c['parts'] if p['kind'] == SKIN_BODY][0]
    spos = skin['v']['p'].astype(np.float64)
    snrm = skin['v']['n'][:, :3].astype(np.float64) / 127.0
    sjnt = [c['joints'][i][0] for i in skin['v']['j'][np.arange(len(spos)), np.argmax(skin['v']['w'], axis=1)]]
    sreg = np.array([region_of(j) for j in sjnt])
    trees = {r: (np.where(sreg == r)[0], cKDTree(spos[sreg == r])) for r in set(sreg)}
    cover_parts = []
    for gid, d in donors:
        dpelvis, dneck = rest(d, 'pelvis'), rest(d, 'neck_01')
        for p in d['parts']:
            if p['kind'] not in (TOP, BOTTOM, SHOES, OUTFIT): continue
            p = copy.deepcopy(p)
            pos = p['v']['p'].astype(np.float64)
            # girth-aware xy scale: joint ratio, floored so broad presets get room
            joint = 'thigh_l' if p['kind'] == BOTTOM else 'upperarm_l'
            a, b = rest(c, joint), rest(d, joint)
            sx = float(np.clip(abs(a[0]) / abs(b[0]), 0.85, 1.3)) if b is not None and abs(b[0]) > 0.03 else 1.0
            pos[:, 0] *= sx; pos[:, 1] *= sx
            # anchored z: tops hang from the neck, bottoms from the pelvis, shoes stay on the ground
            if p['kind'] == TOP or (p['kind'] == OUTFIT):
                sz = float(np.clip((neck[2] - pelvis[2]) / max(0.1, dneck[2] - dpelvis[2]), 0.85, 1.2))
                pos[:, 2] = neck[2] + (pos[:, 2] - dneck[2]) * sz
            elif p['kind'] == BOTTOM:
                sz = float(np.clip(pelvis[2] / max(0.1, dpelvis[2]), 0.85, 1.2))
                pos[:, 2] = pelvis[2] + (pos[:, 2] - dpelvis[2]) * sz
            # conform: push verts out to a clearance shell around the wearer's body
            gnrm = p['v']['n'][:, :3].astype(np.float64) / 127.0
            gjnt = [d['joints'][i][0] for i in p['v']['j'][np.arange(len(pos)), np.argmax(p['v']['w'], axis=1)]]
            greg = np.array([region_of(j) for j in gjnt])
            target = 0.009 if p['kind'] == SHOES else 0.016
            pushv = np.zeros_like(pos)
            for r, (idx_all, tree) in trees.items():
                sel = np.where(greg == r)[0]
                if len(sel) == 0: continue
                dist, idx = tree.query(pos[sel])
                bp = spos[idx_all[idx]]; bn = snrm[idx_all[idx]]
                clear = np.einsum('ij,ij->i', pos[sel] - bp, bn)
                align = np.einsum('ij,ij->i', gnrm[sel], bn)
                push = np.clip(target - clear, 0, 0.045)
                ok = (dist < 0.10) & (align > 0.0) & (push > 0) & (clear > -0.06)
                pushv[sel[ok]] = gnrm[sel[ok]] * push[ok, None]
            tri = p['idx'].reshape(-1, 3)
            for _ in range(2):
                acc = np.zeros_like(pushv); cnt = np.zeros(len(pos))
                for k in range(3):
                    for m in range(3):
                        if m != k:
                            np.add.at(acc, tri[:, k], pushv[tri[:, m]]); np.add.at(cnt, tri[:, k], 1)
                pushv = pushv * 0.5 + (acc / np.maximum(cnt, 1)[:, None]) * 0.5
            pos = pos + pushv
            p['v']['p'] = pos.astype(np.float32)
            p['garment'] = gid
            c['parts'].append(p)
            cover_parts.append(p)
    # hide covered skin: a skin vertex behind a garment surface (proximity, not z-bands:
    # z-bands hid forearms below short sleeves and left floating hands)
    if cover_parts:
        from scipy.spatial import cKDTree
        gp = np.concatenate([q['v']['p'].astype(np.float64) for q in cover_parts])
        gn = np.concatenate([q['v']['n'][:, :3].astype(np.float64) / 127.0 for q in cover_parts])
        gk = np.concatenate([np.full(len(q['v']), q['kind']) for q in cover_parts])
        tree = cKDTree(gp)
        v = skin['v']; spos2 = v['p'].astype(np.float64)
        dist, idx = tree.query(spos2)
        behind = np.einsum('ij,ij->i', spos2 - gp[idx], gn[idx])
        dom = v['j'][np.arange(len(v)), np.argmax(v['w'], axis=1)]
        jnames = np.array([c['joints'][i][0] for i in dom])
        extremity = np.array([any(t in j for t in ('hand', 'finger', 'thumb', 'index', 'middle', 'ring', 'pinky')) for j in jnames])
        foot = np.array([any(t in j for t in ('foot', 'ball')) for j in jnames])
        hidden = (dist < 0.07) & (behind < 0.025) & ~extremity & ~(foot & (gk[idx] != SHOES))
        tri = skin['idx'].reshape(-1, 3)
        keep = ~hidden[tri].all(axis=1)
        skin['idx'] = tri[keep].reshape(-1)
    return c


def render(c, path, size=700, yaw=0.0, build=0.0, frame=30, focus=None):
    parts = posed(c, frame, build=build * 0.028 if build >= 0 else build * 0.014)
    allq = np.concatenate([q for _, q, _ in parts])
    lo, hi = allq.min(0), allq.max(0)
    if focus is not None:
        lo = np.array([focus[0], lo[1], focus[1]]); hi = np.array([focus[2], hi[1], focus[3]])
    cy, sy = np.cos(yaw), np.sin(yaw)
    img = np.zeros((size, size, 3), np.float32) + np.array([0.10, 0.11, 0.13], np.float32)
    zb = np.full((size, size), 1e9, np.float32)
    span = max(hi[2] - lo[2], hi[0] - lo[0]) * 1.06
    cx, cz = (lo[0] + hi[0]) / 2, (lo[2] + hi[2]) / 2
    texdir = os.path.join(ROOT, 'tex')
    texc = {}
    L = np.array([-0.45, -0.75, 0.62]); L /= np.linalg.norm(L)  # front-left key, person faces -Y
    for p, Q, N in parts:
        tri = p['idx'].reshape(-1, 3)
        # camera space: x right, z up, depth = y (smaller = nearer, facing -Y)
        X = np.c_[(Q[:, 0] - cx) * cy - Q[:, 1] * sy, Q[:, 2] - cz,
                  (Q[:, 0] - cx) * sy + Q[:, 1] * cy]
        NN = np.c_[N[:, 0] * cy - N[:, 1] * sy, N[:, 2], N[:, 0] * sy + N[:, 1] * cy]
        NN /= np.maximum(1e-6, np.linalg.norm(NN, axis=1, keepdims=True))
        px = (X[:, 0] / span + 0.5) * size
        py = (0.5 - X[:, 1] / span) * size
        # per-vertex colour
        col = np.ones((len(Q), 3), np.float32) * 0.7
        alpha = np.ones(len(Q), np.float32)
        if p['tex']:
            if p['tex'] not in texc:
                texc[p['tex']] = np.asarray(Image.open(os.path.join(texdir, p['tex'])).convert('RGBA'), np.float32) / 255
            T = texc[p['tex']]; h, w = T.shape[:2]
            tx = (np.mod(p['v']['uv'][:, 0], 1) * (w - 1)).astype(int)
            ty = (np.mod(p['v']['uv'][:, 1], 1) * (h - 1)).astype(int)
            col = T[ty, tx, :3]; alpha = T[ty, tx, 3]
        sh = 0.55 + 0.85 * np.clip(NN @ L * 0.85 + 0.25, 0, 1)
        col = col * sh[:, None]
        # rasterize: barycentric grid per triangle, density by screen size
        a, b, cc = tri[:, 0], tri[:, 1], tri[:, 2]
        area = np.abs((px[b] - px[a]) * (py[cc] - py[a]) - (px[cc] - px[a]) * (py[b] - py[a])) / 2
        k = np.clip(np.sqrt(area) / 1.05, 2, 26).astype(int)
        # group triangles by k to vectorize
        for kk in np.unique(k):
            sel = np.where(k == kk)[0]
            if len(sel) == 0:
                continue
            bw = np.array([(i / kk, j / kk, 1 - i / kk - j / kk)
                           for i in range(kk + 1) for j in range(kk + 1 - i)], np.float32)
            t = tri[sel]
            def interp(arr):
                return np.einsum('bk,tkd->tbd', bw, arr[t]).reshape(-1, arr.shape[1])
            P = interp(np.c_[px, py, X[:, 2]])
            C = interp(col); A = interp(alpha[:, None])[:, 0]
            ix = P[:, 0].astype(int); iy = P[:, 1].astype(int)
            ok = (ix >= 0) & (ix < size) & (iy >= 0) & (iy < size) & (A > 0.45)
            ix, iy, dep, C = ix[ok], iy[ok], P[ok, 2], C[ok]
            lin = iy * size + ix
            order = np.argsort(-dep)  # far first
            lin, dep, C = lin[order], dep[order], C[order]
            zf = zb.reshape(-1); imf = img.reshape(-1, 3)
            take = dep < zf[lin]
            # painter within part + z test across parts: process far->near, keep if nearer than stored
            zf[lin[take]] = dep[take]
            imf[lin[take]] = C[take]
    Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8)).save(path)
    return path


if __name__ == '__main__':
    out = sys.argv[1]
    kw = dict(a.split('=', 1) for a in sys.argv[2:])
    fn = assemble_fixed if kw.get('fix') else assemble
    c = fn(kw.get('preset', 'mhp_ada'), kw.get('top'), kw.get('bottom'), kw.get('shoes'))
    render(c, out, size=int(kw.get('size', 700)), yaw=float(kw.get('yaw', 0)),
           build=float(kw.get('build', 0)), frame=int(kw.get('frame', 30)))
    print(out)
