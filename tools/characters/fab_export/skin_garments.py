"""Fab-exported garments (export_fab.py output) -> wardrobe .chr parts.

The pack garment meshes are unskinned static meshes in body space, so skinning
is transferred from the matching body mesh: each garment vertex takes the
inverse-distance-weighted skin weights of its nearest body vertices, with
corrective/facial joints folded into their nearest preset joint. Textures are
composed from the material's AO + mask + colour parameters (or its real
diffuse/base-colour texture when it has one).

usage: python3 skin_garments.py EXPORT_DIR CHARACTERS_ASSET_DIR
"""
import sys, os, json, re
import numpy as np
from PIL import Image
from scipy.spatial import cKDTree
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..'))
from glb import GLB
from chr_writer import write, F_2SIDED
from wardrobe_bake import joint_globals, BULK, C

# the 56 joints the baked MetaHuman presets carry (order = preset order)
PRESET_JOINTS = ['root', 'pelvis', 'spine_01', 'spine_02', 'spine_03', 'spine_04', 'spine_05',
                 'neck_01', 'neck_02', 'head', 'clavicle_l', 'upperarm_l', 'lowerarm_l', 'hand_l',
                 'clavicle_r', 'upperarm_r', 'lowerarm_r', 'hand_r', 'thigh_l', 'calf_l', 'foot_l',
                 'ball_l', 'thigh_r', 'calf_r', 'foot_r', 'ball_r'] + \
                ['%s_%02d_%s' % (f, i, s) for s in 'lr' for f in
                 ('thumb', 'index', 'middle', 'ring', 'pinky') for i in (1, 2, 3)]
# NOTE finger order in presets is thumb,index,middle,ring,pinky per hand; fixed below
PRESET_JOINTS = PRESET_JOINTS[:26] + ['%s_%02d_%s' % (f, i, s) for s in 'lr'
                                      for f in ('thumb', 'index', 'middle', 'ring', 'pinky') for i in (1, 2, 3)]

LABELS = {
    'boots': 'Stivali · Fab', 'cargo': 'Pantaloni cargo · Fab', 'sneakers_casual': 'Sneakers casual · Fab',
    'flats': 'Ballerine · Fab', 'flipflops': 'Infradito · Fab', 'hightop': 'Sneakers alte · Fab',
    'hoodie': 'Felpa con cappuccio · Fab', 'jeans': 'Jeans · Fab', 'jeans_akn': 'Jeans AKN · Fab',
    'jeans_mcf': 'Jeans MCF · Fab', 'jeans_slim': 'Jeans slim · Fab', 'loafers': 'Mocassini · Fab',
    'crewneck': 'Maglietta girocollo · Fab', 'crewneck_tk': 'Maglietta girocollo spessa · Fab',
    'crop_3q': 'Crop 3/4 · Fab', 'crop_lngcuf': 'Crop maniche lunghe · Fab',
    'crop_lng': 'Crop lungo · Fab', 'crop_pushcuf': 'Crop manica arricciata · Fab',
    'tshirt_3q': 'Maglietta 3/4 · Fab', 'tshirt_lngcuf': 'Maglietta maniche lunghe · Fab',
    'tshirt_lng': 'Maglietta lunga · Fab', 'tshirt_pushcuf': 'Maglietta manica arricciata · Fab',
    'tshirt_tk_3q': 'Maglietta spessa 3/4 · Fab', 'tshirt_tk_lngcuf': 'Maglietta spessa lunga · Fab',
    'tshirt_tk_lng': 'Maglietta spessa manica lunga · Fab', 'tshirt_tk_pushcuf': 'Maglietta spessa arricciata · Fab',
    'oxfords': 'Scarpe Oxford · Fab', 'running': 'Scarpe da corsa · Fab', 'shorts': 'Pantaloncini · Fab',
    'sweater': 'Maglione · Fab', 'yoga_akn': 'Leggings yoga AKN · Fab', 'yoga_full': 'Leggings yoga · Fab',
    'arcj_shorts': 'Shorts ARCJ · Fab', 'crew_tee': 'T-shirt girocollo · Fab',
    'sneakers_custom': 'Sneakers custom · Fab', 'casual_f': 'Outfit casual donna · Fab',
    'casual_m': 'Outfit casual uomo · Fab', 'half_outfit': 'Maglietta e jeans · Fab',
    'khaos_mdf255': 'Outfit Khaos · Fab', 'tank_khaos': 'Canotta Khaos · Fab',
    'shirt_02': 'Camicia 02 · Fab', 'shirt_03': 'Camicia 03 · Fab', 'shirt_05': 'Camicia 05 · Fab',
    'street01': 'Streetwear 01 · Fab', 'street12': 'Streetwear 12 · Fab',
    'street12_shoes': 'Scarpe streetwear · Fab', 'techwear': 'Techwear · Fab',
    'techwear_shoes': 'Scarpe techwear · Fab',
}
BODY_OF = {  # which exported body mesh each garment was modelled on
    'flats': 'body_f_med_nrw', 'crop_3q': 'body_f_med_nrw', 'crop_lngcuf': 'body_f_med_nrw',
    'crop_lng': 'body_f_med_nrw', 'crop_pushcuf': 'body_f_med_nrw', 'yoga_akn': 'body_f_med_nrw',
    'yoga_full': 'body_f_med_nrw', 'casual_f': 'body_f_med_nrw', 'casual_m': 'body_tall_m',
    'shirt_02': 'body_tall_mid_m', 'shirt_03': 'body_tall_mid_m', 'shirt_05': 'body_tall_mid_m',
    'half_outfit': 'body_bof2', 'street01': 'body_bof2', 'street12': 'body_bof2',
    'street12_shoes': 'body_bof2', 'techwear': 'body_g', 'techwear_shoes': 'body_g',
    'tank_khaos': 'body_khaos2', 'khaos_mdf255': 'body_khaos6',
}
# per-mesh part kind overrides for multi-mesh outfits (mesh index -> kind)
KIND_OF = {
    'casual_f': {0: 'top', 1: 'bottom'}, 'casual_m': {0: 'top', 1: 'bottom'},
    'half_outfit': {0: 'top', 1: 'bottom'}, 'street12': {0: 'top', 1: 'bottom'},
}
SOURCE = 'Fab free MetaHuman clothing packs (MyProject 5.9 Content/Fab/MetaHuman)'
LICENCE = 'unknown per-pack licence (Fab free packs; verify before publishing)'


def srgb(c):
    return np.clip(np.asarray(c[:3], float), 0, 1) ** (1 / 2.2)


def load_tex(export_dir, name, size=1024):
    im = Image.open(os.path.join(export_dir, 'tex', name)).convert('RGB')
    if max(im.size) > size:
        im.thumbnail((size, size), Image.LANCZOS)
    return np.asarray(im, np.float32) / 255.0


def compose_texture(export_dir, mat, size):
    """material params + exported textures -> diffuse RGB array (sRGB, 0..1)"""
    tex, vec = mat.get('tex', {}), mat.get('vec', {})
    ao = None
    if 'AO' in tex and os.path.exists(os.path.join(export_dir, 'tex', tex['AO'])):
        a = load_tex(export_dir, tex['AO'], size)
        ao = a[..., 1] if 0.05 < a[..., 1].mean() < 0.98 else (a.mean(2) if a.mean() > 0.05 else None)
    mask_name = tex.get('Masks') or tex.get('Mask')
    mask = load_tex(export_dir, mask_name, size) if mask_name else None
    diffuse_name = next((tex[k] for k in ('Diffuse', 'BaseColor', 'Base Color', 'BaseClolor',
                        'BaseTexture', 'Albedo Texture', 'Param') if k in tex and
                        os.path.exists(os.path.join(export_dir, 'tex', tex[k]))), None)
    base = None
    if diffuse_name:
        d = load_tex(export_dir, diffuse_name, size)
        sat = (d.max(2) - d.min(2)).mean()
        if sat > 0.03 or 'diffuse_color_1' not in vec:
            base = d
    if base is None and 'Albedo RGB_Mask' in tex:
        m = load_tex(export_dir, tex['Albedo RGB_Mask'], size)
        base = np.zeros_like(m)
        cols = [vec.get('Color_Base', [0, 0, 0]), vec.get('Color_01', [0, 0, 0]),
                vec.get('Color_02', [0, 0, 0]), vec.get('Color_03', [0, 0, 0])]
        w = np.stack([np.clip(1 - m.sum(2), 0, 1), m[..., 0], m[..., 1], m[..., 2]], 2)
        for i in range(4):
            base += w[..., i:i + 1] * srgb(cols[i])
        if diffuse_name:  # albedo carries the shading/detail luminance
            lum = load_tex(export_dir, diffuse_name, size).mean(2, keepdims=True)
            base = base * (0.35 + 0.9 * lum)
    if base is None:
        c1 = srgb(vec.get('diffuse_color_1', [0.5, 0.5, 0.5]))
        base = np.ones((size, size, 3), np.float32) * c1
        if mask is not None:
            # MetaHuman fabric shader mask: R/G/B select fabric A (diffuse_color_1),
            # B (B_diffuse_color_1) and C (C_color). Blend normalised; AO adds detail.
            cols = [srgb(vec.get('diffuse_color_1', [0.5, 0.5, 0.5])),
                    srgb(vec.get('B_diffuse_color_1', vec.get('diffuse_color_1', [0.5, 0.5, 0.5]))),
                    srgb(vec.get('C_color', vec.get('diffuse_color_1', [0.5, 0.5, 0.5])))]
            w = mask / np.maximum(mask.sum(2, keepdims=True), 1e-6)
            base = sum(w[..., i:i + 1] * cols[i] for i in range(3)).astype(np.float32)
    if ao is not None:
        if ao.shape != base.shape[:2]:
            ao = np.asarray(Image.fromarray((ao * 255).astype(np.uint8)).resize(
                (base.shape[1], base.shape[0]), Image.LANCZOS), np.float32) / 255.0
        base = base * (0.55 + 0.45 * ao[..., None] ** 0.7)
    return np.clip(base, 0, 1)


def decimate(pos, nrm, uv, idx, target=9000):
    """Vertex-clustering simplification for the few very dense pack meshes (70k verts)."""
    if len(pos) <= target:
        return pos, nrm, uv, idx
    cell = 0.004
    while True:
        keys = np.floor(pos / cell).astype(np.int64)
        _, inv, counts = np.unique(keys, axis=0, return_inverse=True, return_counts=True)
        if len(counts) <= target or cell > 0.05:
            break
        cell *= 1.35
    n = len(counts)
    def avg(a):
        out = np.zeros((n, a.shape[1]))
        np.add.at(out, inv, a)
        return out / counts[:, None]
    pos, nrm, uv = avg(pos), avg(nrm), avg(uv)
    idx = inv[idx.reshape(-1, 3)]
    idx = idx[(idx[:, 0] != idx[:, 1]) & (idx[:, 1] != idx[:, 2]) & (idx[:, 0] != idx[:, 2])]
    return pos, nrm, uv, idx.reshape(-1).astype(np.uint32)


class Body:
    def __init__(self, path):
        g = GLB(path)
        names, joints = joint_globals(g)
        self.joints = []
        by_name = {j['name']: j for j in joints}
        for nm in PRESET_JOINTS:
            j = by_name[nm]
            parent = PRESET_JOINTS.index(joints[j['parent']]['name']) if j['parent'] >= 0 and \
                joints[j['parent']]['name'] in PRESET_JOINTS else -1
            # walk up until a preset joint is the parent
            p = j['parent']
            while p >= 0 and joints[p]['name'] not in PRESET_JOINTS:
                p = joints[p]['parent']
            parent = PRESET_JOINTS.index(joints[p]['name']) if p >= 0 else -1
            self.joints.append(dict(name=nm, parent=parent, rest=j['rest']))
        # fold every body joint into a preset joint (itself or nearest preset ancestor)
        self.fold = []
        for j in joints:
            cur = j
            while cur['name'] not in PRESET_JOINTS and cur['parent'] >= 0:
                cur = joints[cur['parent']]
            self.fold.append(PRESET_JOINTS.index(cur['name']) if cur['name'] in PRESET_JOINTS else 0)
        prim = g.j['meshes'][0]['primitives'][0]
        a = prim['attributes']
        self.pos = g.acc(a['POSITION']).astype(np.float64)
        self.jnt = g.acc(a['JOINTS_0']).astype(int)
        self.wgt = g.acc(a['WEIGHTS_0']).astype(np.float64)
        self.tree = cKDTree(self.pos)
        # region trees: a sleeve vertex must take arm weights even if the torso is nearer,
        # a trouser leg must take that leg's weights, etc. (body verts grouped by dominant joint)
        dom = np.array([PRESET_JOINTS[i] for i in np.argmax(
            np.zeros((1, len(PRESET_JOINTS))), axis=1)]) if False else None
        self.groups = {}
        # dense remapped weights per body vertex (56 joints)
        dense = np.zeros((len(self.pos), len(PRESET_JOINTS)))
        for k in range(4):
            np.add.at(dense, (np.arange(len(self.pos)), np.array(self.fold)[self.jnt[:, k]]), self.wgt[:, k])
        self.dense = dense
        dom = dense.argmax(1)
        def grp(names):
            idx = np.where(np.isin(dom, [PRESET_JOINTS.index(n) for n in names]))[0]
            return idx, cKDTree(self.pos[idx])
        self.groups = {
            'arm_l': grp(['clavicle_l', 'upperarm_l', 'lowerarm_l', 'hand_l']),
            'arm_r': grp(['clavicle_r', 'upperarm_r', 'lowerarm_r', 'hand_r']),
            'leg_l': grp(['thigh_l', 'calf_l', 'foot_l', 'ball_l']),
            'leg_r': grp(['thigh_r', 'calf_r', 'foot_r', 'ball_r']),
            'torso': grp(['root', 'pelvis', 'spine_01', 'spine_02', 'spine_03', 'spine_04',
                          'spine_05', 'neck_01', 'neck_02', 'head', 'clavicle_l', 'clavicle_r',
                          'thigh_l', 'thigh_r']),
        }

    def transfer(self, pos):
        # glTF space: y up. Arms out to the sides above the waist, legs below the pelvis.
        x, y = pos[:, 0], pos[:, 1]
        region = np.full(len(pos), 'torso', dtype=object)
        arm = (np.abs(x) > 0.24) & (y > 0.78)
        region[arm & (x > 0)] = 'arm_l'; region[arm & (x < 0)] = 'arm_r'
        leg = (y < 0.92) & (np.abs(x) > 0.04) & (np.abs(x) < 0.24)  # cuffs out at |x|>0.24 are arms, not legs
        region[leg & (x > 0)] = 'leg_l'; region[leg & (x < 0)] = 'leg_r'
        dense = np.zeros((len(pos), len(PRESET_JOINTS)))
        for name, (idx_all, tree) in self.groups.items():
            sel = region == name
            if not sel.any():
                continue
            d, idx = tree.query(pos[sel], k=8)
            w = 1.0 / np.maximum(d, 1e-4) ** 2
            w /= w.sum(1, keepdims=True)
            dense[sel] = np.einsum('nk,nkj->nj', w, self.dense[idx_all[idx]])
        top = np.argsort(-dense, axis=1)[:, :4]
        tw = np.take_along_axis(dense, top, 1)
        tw /= np.maximum(tw.sum(1, keepdims=True), 1e-8)
        return top.astype(np.uint8), tw


def main():
    export_dir, out = sys.argv[1], sys.argv[2]
    manifest = json.load(open(os.path.join(export_dir, 'export_manifest.json')))
    for extra in ('export2_manifest.json', 'export3_manifest.json'):
        ep = os.path.join(export_dir, extra)
        if not os.path.exists(ep):
            continue
        for key, info in json.load(open(ep)).items():
            gid, _, idx = key.rpartition('__')
            if gid in manifest and int(idx) < len(manifest[gid]['meshes']):
                mats = manifest[gid]['meshes'][0]['materials'] if gid == 'street01' else \
                    manifest[gid]['meshes'][int(idx)]['materials']
                mi = int(idx) if gid == 'street01' else 0
                if mi < len(mats):
                    mats[mi]['tex'].update(info['tex']); mats[mi]['vec'].update(info['vec'])
    if 'arcj_shorts' in manifest:
        manifest['arcj_shorts']['meshes'][0]['materials'][0]['tex']['BaseColor'] = \
            'arcj_shorts__0__BaseColor.png'
    bodies = {}
    def body(bid):
        if bid not in bodies:
            bodies[bid] = Body(os.path.join(export_dir, 'glb', bid + '.glb'))
        return bodies[bid]
    os.makedirs(os.path.join(out, 'wardrobe'), exist_ok=True)
    os.makedirs(os.path.join(out, 'tex'), exist_ok=True)
    entries = []
    for gid in sorted(manifest):
        slot = manifest[gid]['slot']
        b = body(BODY_OF.get(gid, 'body_m_med_nrw'))
        parts, skipped = [], []
        for mi, mesh in enumerate(manifest[gid]['meshes']):
            if 'glb' not in mesh:
                skipped.append(mesh['path']); continue
            g = GLB(os.path.join(export_dir, 'glb', mesh['glb']))
            for pi, prim in enumerate(g.j['meshes'][0]['primitives']):
                a = prim['attributes']
                mat = mesh['materials'][prim.get('material', 0)] if mesh['materials'] else {}
                matname = (mat.get('path') or '').lower()
                if any(k in matname for k in ('body', 'skin', 'head', 'face')) and slot != 'outfit':
                    skipped.append(matname); continue
                if 'bag' in matname:
                    skipped.append(matname); continue
                kind = KIND_OF.get(gid, {}).get(mi, slot)
                if gid == 'techwear':
                    kind = 'top' if 'jacket' in matname else 'bottom'
                if gid == 'street01':
                    kind = 'shoes' if 'shoes' in matname else 'bottom' if 'pants' in matname else 'top'
                if kind == 'outfit':
                    kind = 'outfit'
                pos = g.acc(a['POSITION']).astype(np.float64)
                nrm = g.acc(a['NORMAL']).astype(np.float64)
                uv = g.acc(a['TEXCOORD_0']).astype(np.float32) if 'TEXCOORD_0' in a \
                    else np.zeros((len(pos), 2), np.float32)
                idx = g.acc(prim['indices'])[:, 0].astype(np.uint32)
                if len(pos) > 12000:
                    pos, nrm, uv, idx = decimate(pos, nrm, uv, idx)
                if False and 'JOINTS_0' in a and g.j.get('skins'):
                    # already skinned (street12/crew/arcj): fold its joints into preset joints
                    names, _ = joint_globals(g)
                    fold = []
                    for nm in names:
                        if nm in PRESET_JOINTS:
                            fold.append(PRESET_JOINTS.index(nm))
                        else:  # corrective/facial: strip suffixes until a preset name matches
                            base = re.sub(r'(_corrective.*|_bck|_fwd|_in|_out|_twist.*|_roll.*)$', '', nm)
                            fold.append(PRESET_JOINTS.index(base) if base in PRESET_JOINTS else 0)
                    jnt = np.array(fold)[g.acc(a['JOINTS_0']).astype(int)]
                    wgt = g.acc(a['WEIGHTS_0']).astype(np.float64)
                    # merge duplicate joints per vertex, keep top 4
                    dense = np.zeros((len(pos), len(PRESET_JOINTS)))
                    for k in range(4):
                        np.add.at(dense, (np.arange(len(pos)), jnt[:, k]), wgt[:, k])
                    top = np.argsort(-dense, axis=1)[:, :4]
                    tw = np.take_along_axis(dense, top, 1)
                    tw /= np.maximum(tw.sum(1, keepdims=True), 1e-8)
                    jnt, wgt = top.astype(np.uint8), tw
                    if len(pos) > 12000:
                        dense = np.zeros((len(pos), len(PRESET_JOINTS)))
                        for k in range(4):
                            np.add.at(dense, (np.arange(len(pos)), jnt[:, k]), wgt[:, k])
                        cell = 0.004
                        while True:
                            keys = np.floor(pos / cell).astype(np.int64)
                            _, inv, counts = np.unique(keys, axis=0, return_inverse=True, return_counts=True)
                            if len(counts) <= 9000 or cell > 0.05:
                                break
                            cell *= 1.35
                        def avg(a):
                            out = np.zeros((len(counts), a.shape[1]))
                            np.add.at(out, inv, a)
                            return out / counts[:, None]
                        pos, nrm, uv, dense = avg(pos), avg(nrm), avg(uv), avg(dense)
                        idx = inv[idx.reshape(-1, 3)]
                        idx = idx[(idx[:, 0] != idx[:, 1]) & (idx[:, 1] != idx[:, 2]) & (idx[:, 0] != idx[:, 2])]
                        idx = idx.reshape(-1).astype(np.uint32)
                        top = np.argsort(-dense, axis=1)[:, :4]
                        tw = np.take_along_axis(dense, top, 1)
                        tw /= np.maximum(tw.sum(1, keepdims=True), 1e-8)
                        jnt, wgt = top.astype(np.uint8), tw
                else:
                    jnt, wgt = b.transfer(pos)
                size = 512 if kind == 'shoes' else 1024
                tex_img = compose_texture(export_dir, mat, size)
                tag = kind if len(manifest[gid]['meshes']) == 1 and pi == 0 else '%s%d' % (kind, len(parts))
                tex = 'fab_%s_%s.jpg' % (gid, tag)
                Image.fromarray((tex_img * 255).astype(np.uint8)).save(
                    os.path.join(out, 'tex', tex), quality=88)
                bulk_w = np.array([BULK.get(nm, 0.0) for nm in PRESET_JOINTS])
                bulk = (wgt * bulk_w[jnt]).sum(1)
                small = tex_img[::8, ::8].reshape(-1, 3)
                params = (*small.mean(0), float((small @ [0.3, 0.59, 0.11]).mean()))
                parts.append(dict(kind=kind, flags=F_2SIDED, tex=tex, tex2='', params=params,
                                  pos=pos @ C[:3, :3].T, nrm=nrm @ C[:3, :3].T, uv=uv,
                                  joints=jnt, weights=wgt, bulk=bulk,
                                  idx=idx))
        if not parts:
            print('SKIP', gid, 'no parts', skipped); continue
        gid_full = 'fab_' + gid
        write(os.path.join(out, 'wardrobe', gid_full + '.chr'), b.joints, parts, [], [])
        entry = dict(id=gid_full, label=LABELS.get(gid, gid), slot=slot,
                     asset='wardrobe/%s.chr' % gid_full, source=SOURCE, licence=LICENCE,
                     materials=[m.get('path') for mesh in manifest[gid]['meshes']
                                for m in mesh.get('materials', [])],
                     skipped=skipped, verts=int(sum(len(p['pos']) for p in parts)),
                     bytes=os.path.getsize(os.path.join(out, 'wardrobe', gid_full + '.chr')))
        entries.append(entry)
        print(gid_full, slot, entry['verts'], 'verts', entry['bytes'], 'bytes',
              'bbox z', round(float(max(p['pos'][:, 2].max() for p in parts)), 2))
    # manifest + catalogue snippet (merge with any existing)
    wdir = os.path.join(out, 'wardrobe')
    mpath = os.path.join(wdir, 'manifest.json')
    old = []
    if os.path.exists(mpath):
        try: old = json.load(open(mpath))
        except Exception: old = []
    by_id = {e['id']: e for e in old if isinstance(e, dict) and 'id' in e}
    for e in entries: by_id[e['id']] = e
    full = [by_id[k] for k in sorted(by_id)]
    json.dump(full, open(mpath, 'w'), indent=1, ensure_ascii=False)
    lines = ['// paste into Wardrobe.all in core/Look.kt (append only: saved codes index into these lists)']
    for e in full:
        lines.append('Garment("%s", "%s", "%s", "%s"),' % (e['id'], e['label'], e['slot'], e['asset']))
    open(os.path.join(wdir, 'catalogue.kt.txt'), 'w').write('\n'.join(lines) + '\n')
    print(len(entries), 'garments baked')


if __name__ == '__main__':
    main()
