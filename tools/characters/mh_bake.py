"""MetaHuman (glb from the-hosts-selection pipeline) -> .chr + textures.
usage: python3 -I mh_bake.py OUT_DIR id1=host_01.glb id2=host_02.glb ...   (all MetaHumans together: face blends)"""
import sys, os, io, json, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from glb import GLB
from chr_writer import write, F_ATEST, F_BLEND, F_2SIDED
from PIL import Image
from scipy.spatial import cKDTree

C = np.array([[1, 0, 0, 0], [0, 0, -1, 0], [0, 1, 0, 0], [0, 0, 0, 1]], np.float64)   # glTF Y-up -> game Z-up
CI = np.linalg.inv(C)
FPS = 20.0
BULK = dict(pelvis=1, spine_01=1, spine_02=1, spine_03=1, spine_04=1, spine_05=1, clavicle_l=.8, clavicle_r=.8,
            upperarm_l=1, upperarm_r=1, lowerarm_l=.55, lowerarm_r=.55, thigh_l=1, thigh_r=1, calf_l=.6, calf_r=.6, neck_01=.35, neck_02=.15)

def quat_mat(q):
    x, y, z, w = q
    return np.array([[1-2*(y*y+z*z), 2*(x*y-z*w), 2*(x*z+y*w)], [2*(x*y+z*w), 1-2*(x*x+z*z), 2*(y*z-x*w)], [2*(x*z-y*w), 2*(y*z+x*w), 1-2*(x*x+y*y)]])

def trs(t, r, sc):
    m = np.eye(4); m[:3, :3] = quat_mat(r) * np.asarray(sc)[None, :]; m[:3, 3] = t; return m

def slerp(a, b, f):
    d = np.dot(a, b)
    if d < 0: b = -b; d = -d
    if d > 0.9995: q = a + f * (b - a); return q / np.linalg.norm(q)
    th = np.arccos(d); return (np.sin((1-f)*th) * a + np.sin(f*th) * b) / np.sin(th)

class Rig:
    def __init__(s, g):
        s.g = g; j = g.j; s.nodes = j['nodes']
        s.parent = {}
        for i, n in enumerate(s.nodes):
            for c in n.get('children', []): s.parent[c] = i
        sk = j['skins'][0]; s.joints = sk['joints']; s.ibm = g.acc(sk['inverseBindMatrices']).reshape(-1, 4, 4).transpose(0, 2, 1)
        s.base = [(np.array(n.get('translation', [0, 0, 0]), float), np.array(n.get('rotation', [0, 0, 0, 1]), float), np.array(n.get('scale', [1, 1, 1]), float)) for n in s.nodes]
    def globals(s, local):
        G = {}
        def gm(i):
            if i in G: return G[i]
            m = trs(*local[i]); p = s.parent.get(i)
            G[i] = m if p is None else gm(p) @ m; return G[i]
        return [gm(i) for i in s.joints]
    def sample(s, anim, t):
        local = list(s.base)
        for ch in anim['channels']:
            sm = anim['samplers'][ch['sampler']]; tg = ch['target']; ni = tg['node']
            ti = s.g.acc(sm['input'])[:, 0]; vo = s.g.acc(sm['output'])
            k = int(np.searchsorted(ti, t, side='right') - 1)
            if k < 0: v = vo[0]
            elif k >= len(ti) - 1: v = vo[len(ti) - 1]
            else:
                f = (t - ti[k]) / max(1e-9, ti[k+1] - ti[k])
                if sm.get('interpolation', 'LINEAR') == 'STEP': v = vo[k]
                elif tg['path'] == 'rotation': v = slerp(vo[k].astype(float), vo[k+1].astype(float), f)
                else: v = vo[k] * (1 - f) + vo[k+1] * f
            T, R, S = local[ni]
            local[ni] = (v, R, S) if tg['path'] == 'translation' else (T, v / np.linalg.norm(v), S) if tg['path'] == 'rotation' else (T, R, v)
        return local
    def skin_mats(s, local):
        out = []
        for gmat, ib in zip(s.globals(local), s.ibm):
            m = C @ gmat @ ib @ CI; out.append(m[:3, :4])
        return np.array(out, np.float32)

def kind_of(mat):
    n = mat.lower()
    if 'hair' in n: return 'hair'
    if n.endswith('_skin'): return 'skin_face'
    if n.endswith('_body'): return 'skin_body'
    if 'teeth' in n: return 'teeth'
    if 'eyel' in n or 'eyer' in n: return 'eye'
    if 'lash' in n: return 'lash'
    if any(k in n for k in ('shoe', 'boot', 'sneaker', 'sandal', 'trainer', 'heel', 'footwear')): return 'shoes'
    if any(k in n for k in ('dress', 'gown', 'outfit', 'overall', 'jumpsuit', 'romper', 'suit')): return 'outfit'
    if any(k in n for k in ('skirt', 'pant', 'trouser', 'short', 'jean', 'legging', 'bottom', 'bermuda')): return 'bottom'
    if any(k in n for k in ('shirt', 'top', 'jacket', 'hoodie', 'coat', 'sweater', 'vest', 'blouse',
                            'cardigan', 'sweatshirt', 'tshirt', 't-shirt', 'tank', 'blazer')): return 'top'
    return 'outfit'

def img(g, mat, key):
    p = mat.get('pbrMetallicRoughness', {})
    if key not in p: return None
    b, _ = g.image(g.j['textures'][p[key]['index']]['source']); return Image.open(io.BytesIO(b))

def save(im, path, size, alpha=False):
    im = im.convert('RGBA' if alpha else 'RGB')
    if im.width > size: im = im.resize((size, size), Image.LANCZOS)
    if alpha: im.save(path, optimize=False)
    else: im.save(path, quality=88)

def load(pid, path):
    g = GLB(path); rig = Rig(g); j = g.j
    names = [j['nodes'][i]['name'] for i in rig.joints]
    parts = []
    for n in j['nodes']:
        if 'mesh' not in n: continue
        for pr in j['meshes'][n['mesh']]['primitives']:
            a = pr['attributes']; mat = j['materials'][pr['material']]
            P = g.acc(a['POSITION']).astype(np.float64); N = g.acc(a['NORMAL']).astype(np.float64)
            parts.append(dict(kind=kind_of(mat['name']), mat=mat, matname=mat['name'],
                pos=(P @ C[:3, :3].T), nrm=(N @ C[:3, :3].T), uv=g.acc(a['TEXCOORD_0']).astype(np.float32),
                joints=g.acc(a['JOINTS_0']).astype(np.uint8), weights=g.acc(a['WEIGHTS_0']).astype(np.float64),
                idx=g.acc(pr['indices'])[:, 0].astype(np.uint32), gpos=P))
    for p in parts:
        b = np.array([BULK.get(nm, 0.0) for nm in names])
        p['bulk'] = (p['weights'] / np.maximum(1e-8, p['weights'].sum(1, keepdims=True)) * b[p['joints']]).sum(1)
        if p['kind'] in ('hair', 'teeth', 'eye', 'lash'): p['bulk'][:] = 0
    head = np.linalg.inv(rig.ibm[names.index('head')])[:3, 3]
    return dict(id=pid, g=g, rig=rig, names=names, parts=parts, head=head)

def main():
    out = sys.argv[1]; os.makedirs(os.path.join(out, 'tex'), exist_ok=True)
    chars = [load(*a.split('=', 1)) for a in sys.argv[2:]]
    index = []
    for ch in chars:
        g, rig, pid, parts = ch['g'], ch['rig'], ch['id'], ch['parts']
        joints = []
        rest = rig.globals(rig.base)
        for i, nm in enumerate(ch['names']):
            p = rig.parent.get(rig.joints[i]); pj = rig.joints.index(p) if p in rig.joints else -1
            joints.append(dict(name=nm, parent=pj, rest=C @ rest[i] @ CI))
        # textures + per-part parameters
        info = dict(id=pid, type='metahuman', parts=[])
        out_parts = []
        for k, p in enumerate(parts):
            mat = p['mat']; kd = p['kind']; base = img(g, mat, 'baseColorTexture'); mr = img(g, mat, 'metallicRoughnessTexture')
            tag = {'skin_face': 'face', 'skin_body': 'body', 'teeth': 'teeth', 'lash': 'lash', 'hair': 'hair', 'top': 'top', 'bottom': 'bottom'}.get(kd, kd + str(k))
            if kd == 'eye': tag = 'eye'                                   # both eyes share one picture
            alpha = kd in ('hair', 'lash')
            size = {'skin_face': 1024, 'skin_body': 1024, 'top': 1024, 'bottom': 1024, 'hair': 1024, 'teeth': 256, 'eye': 512, 'lash': 256}.get(kd, 512)
            tex = f'{pid}_{tag}.' + ('png' if alpha else 'jpg'); tex2 = ''
            save(base, os.path.join(out, 'tex', tex), size, alpha)
            if mr is not None and kd in ('skin_face', 'skin_body', 'top', 'bottom'):
                tex2 = f'{pid}_{tag}_orm.jpg'; save(mr, os.path.join(out, 'tex', tex2), 512)
            a = np.asarray(base.convert('RGBA').resize((256, 256)), np.float32) / 255.0
            params = (0, 0, 0, 0)
            if kd in ('skin_face', 'skin_body'):
                rgb = a[..., :3].reshape(-1, 3); L = rgb @ [0.3, 0.59, 0.11]
                lo, hi = np.percentile(L, [35, 85]); sel = rgb[(L > lo) & (L < hi)]
                params = (*np.median(sel, 0), 0.0)
            elif kd == 'hair':
                m = a[..., 3] > 0.6; params = (*a[..., :3][m].mean(0), 0.0)
            elif kd in ('top', 'bottom', 'outfit'):
                L = a[..., :3] @ [0.3, 0.59, 0.11]; params = (*a[..., :3].reshape(-1, 3).mean(0), float(L.mean()))
            elif kd == 'eye':
                yy, xx = np.mgrid[0:256, 0:256] / 255.0; d = np.hypot(xx - 0.5, yy - 0.5)
                ring = (d > 0.075) & (d < 0.115); params = (*a[..., :3][ring].mean(0), 0.13)
            flags = (F_ATEST | F_BLEND | F_2SIDED) if kd == 'hair' else (F_BLEND | F_2SIDED) if kd == 'lash' else 0
            op = dict(kind=kd, flags=flags, tex=tex, tex2=tex2, params=params, pos=p['pos'], nrm=p['nrm'], uv=p['uv'],
                      joints=p['joints'], weights=p['weights'], bulk=p['bulk'], idx=p['idx'])
            out_parts.append(op); info['parts'].append(dict(kind=kd, verts=len(p['pos']), tris=len(p['idx']) // 3, base=[round(float(x), 4) for x in params]))
        # face blends: every MetaHuman face, carried onto this one's vertices (matched through the shared UV layout)
        morphs = []
        face = next(i for i, p in enumerate(parts) if p['kind'] == 'skin_face')
        fp = parts[face]; zmin = fp['pos'][:, 2].min()
        fall = np.clip((fp['pos'][:, 2] - (zmin + 0.015)) / 0.085, 0, 1); fall = fall * fall * (3 - 2 * fall)
        tree_uv = None
        for src in chars:
            sf = next(p for p in src['parts'] if p['kind'] == 'skin_face')
            d, m = cKDTree(sf['uv']).query(fp['uv'])
            assert d.max() < 1e-4, (src['id'], d.max())
            off = (src['head'] - ch['head']) @ C[:3, :3].T
            dpos = (sf['pos'][m] - off - fp['pos']) * fall[:, None]
            dn = (sf['nrm'][m] - fp['nrm']) * fall[:, None]
            morphs.append(dict(name='face:' + src['id'], part=face, dpos=dpos, dnrm=dn))
            # rigid little parts (teeth, eyes, lashes) share the vertex order between MetaHumans
            for i, p in enumerate(parts):
                if p['kind'] in ('teeth', 'eye', 'lash'):
                    q = next(x for x in src['parts'] if x['matname'].split('_', 1)[1] == p['matname'].split('_', 1)[1])
                    assert len(q['pos']) == len(p['pos'])
                    morphs.append(dict(name='face:' + src['id'], part=i, dpos=q['pos'] - off - p['pos'], dnrm=q['nrm'] - p['nrm']))
            # the hair follows the scalp: each card point takes the change of the nearest skin points
            t = cKDTree(fp['pos'])
            for i, p in enumerate(parts):
                if p['kind'] != 'hair': continue
                dd, nn = t.query(p['pos'], k=6); w = 1.0 / np.maximum(dd, 0.004); w /= w.sum(1, keepdims=True)
                morphs.append(dict(name='face:' + src['id'], part=i, dpos=(dpos[nn] * w[..., None]).sum(1), dnrm=np.zeros_like(p['pos'])))
        # the idle, sampled at FPS (skin matrices)
        clips = []
        an = {a['name']: a for a in g.j.get('animations', [])}
        pick = 'Idle' if 'Idle' in an else next(iter(an))
        a = an[pick]; dur = max(g.acc(s['input'])[:, 0].max() for s in a['samplers'])
        nf = int(round(dur * FPS))
        mats = [rig.skin_mats(rig.sample(a, f / FPS)) for f in range(nf)]
        clips.append(dict(name='idle', fps=FPS, mats=mats))
        raw = write(os.path.join(out, pid + '.chr'), joints, out_parts, clips, morphs)
        info.update(file=pid + '.chr', bytes=os.path.getsize(os.path.join(out, pid + '.chr')), raw=raw, clip=pick, frames=nf, joints=len(joints))
        index.append(info); print(json.dumps(info))
    json.dump(index, open(os.path.join(out, 'mh_bake_report.json'), 'w'), indent=1)

if __name__ == '__main__': main()
