"""Clothing-pack garment (.glb, skinned to a MetaHuman skeleton) -> one wardrobe part file (.chr).

A garment is baked ONCE, not once per character: the game combines the part with any MetaHuman at load
time (core/Look.kt Wardrobe, render/Characters.kt ChrData.loadLook), fitting it by shoulder/hip width
and height. So a pack of fifty garments is fifty small files, however many characters wear them.

usage (Windows, plain python3; paths may contain spaces/backslashes if quoted):
  py -3 wardrobe_bake.py OUT id=garment.glb [id2=other.glb ...]
  py -3 wardrobe_bake.py OUT --batch "W:\\GTACTV_Characters\\packs\\some pack" --source "Pack name / URL" --licence "CC0"
  py -3 wardrobe_bake.py OUT jacket.glb --id pack_jacket --label "Giacca · Pack" --slot top --source "..." --licence "..."
  py -3 wardrobe_bake.py --self-test

OUT is the game's characters asset folder (app/src/main/assets/characters): parts land in OUT/wardrobe/,
textures in OUT/tex/, plus OUT/wardrobe/manifest.json and OUT/wardrobe/catalogue.kt.txt (paste-ready
Garment(...) lines for core/Look.kt). Record every pack in OUT/wardrobe/LICENSES.txt.

The .glb must be skinned (JOINTS_0/WEIGHTS_0) to the MetaHuman skeleton with the usual joint names
(pelvis, spine_01..., upperarm_l, foot_l, head...): export the garment worn by a MetaHuman from Unreal,
or bind it to a MetaHuman armature in Blender, then export glTF Binary with skins + textures embedded.
Material names decide the slot (see kind_of): name them e.g. Jacket_Top, Jeans_Bottom, Sneaker_Shoes,
or pass --slot. Body/skin/hair/eye materials in the file are skipped, so exporting the whole dressed
MetaHuman and letting this pick the clothes out is fine.
Needs: numpy + Pillow  (py -3 -m pip install numpy pillow)
"""
import sys, os, io, json, re, argparse
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from glb import GLB
from chr_writer import write, F_ATEST, F_BLEND, F_2SIDED
from PIL import Image

C = np.array([[1, 0, 0, 0], [0, 0, -1, 0], [0, 1, 0, 0], [0, 0, 0, 1]], np.float64)   # glTF Y-up -> game Z-up
CI = np.linalg.inv(C)
BULK = dict(pelvis=1, spine_01=1, spine_02=1, spine_03=1, spine_04=1, spine_05=1, clavicle_l=.8, clavicle_r=.8,
            upperarm_l=1, upperarm_r=1, lowerarm_l=.55, lowerarm_r=.55, thigh_l=1, thigh_r=1, calf_l=.6, calf_r=.6,
            neck_01=.35, neck_02=.15)
SLOTS = ("top", "bottom", "shoes", "outfit")

def kind_of(mat):
    """Material name -> part kind. Extended from mh_bake.kind_of with the clothing-pack vocabulary."""
    n = mat.lower()
    if 'hair' in n or 'beard' in n or 'mustache' in n or 'moustache' in n: return 'hair'
    if n.endswith('_skin') or 'skin' in n: return 'skin_face'
    if n.endswith('_body') or 'body' in n: return 'skin_body'
    if 'teeth' in n: return 'teeth'
    if 'eyel' in n or 'eyer' in n or 'eye' in n: return 'eye'
    if 'lash' in n: return 'lash'
    if any(k in n for k in ('shoe', 'boot', 'sneaker', 'sandal', 'trainer', 'heel', 'footwear')): return 'shoes'
    if any(k in n for k in ('dress', 'gown', 'outfit', 'overall', 'jumpsuit', 'romper', 'suit')): return 'outfit'
    if any(k in n for k in ('skirt', 'pant', 'trouser', 'short', 'jean', 'legging', 'bottom', 'bermuda')): return 'bottom'
    if any(k in n for k in ('shirt', 'top', 'jacket', 'hoodie', 'coat', 'sweater', 'vest', 'blouse',
                            'cardigan', 'sweatshirt', 'tshirt', 't-shirt', 'tank', 'blazer')): return 'top'
    return 'outfit'

def quat_mat(q):
    x, y, z, w = q
    return np.array([[1-2*(y*y+z*z), 2*(x*y-z*w), 2*(x*z+y*w)], [2*(x*y+z*w), 1-2*(x*x+z*z), 2*(y*z-x*w)],
                     [2*(x*z-y*w), 2*(y*z+x*w), 1-2*(x*x+y*y)]])

def trs(t, r, sc):
    m = np.eye(4); m[:3, :3] = quat_mat(r) * np.asarray(sc)[None, :]; m[:3, 3] = t; return m

def joint_globals(g):
    """(joint names, parent indices within the joint list, rest model matrices in game space)"""
    j = g.j; nodes = j['nodes']
    parent = {}
    for i, n in enumerate(nodes):
        for c in n.get('children', []): parent[c] = i
    sk = j['skins'][0]; joints = sk['joints']
    base = [(np.array(n.get('translation', [0, 0, 0]), float), np.array(n.get('rotation', [0, 0, 0, 1]), float),
             np.array(n.get('scale', [1, 1, 1]), float)) for n in nodes]
    cache = {}
    def gm(i):
        if i not in cache:
            m = trs(*base[i]); p = parent.get(i)
            cache[i] = m if p is None else gm(p) @ m
        return cache[i]
    names = [nodes[i].get('name', 'joint%d' % i) for i in joints]
    out = []
    for i, nm in enumerate(names):
        p = parent.get(joints[i])
        out.append(dict(name=nm, parent=joints.index(p) if p in joints else -1, rest=C @ gm(joints[i]) @ CI))
    return names, out

def img(g, mat, key):
    p = mat.get('pbrMetallicRoughness', {})
    if key not in p: return None
    b, _ = g.image(g.j['textures'][p[key]['index']]['source'])
    return Image.open(io.BytesIO(b))

def save(im, path, size, alpha=False):
    im = im.convert('RGBA' if alpha else 'RGB')
    if max(im.size) > size:
        k = size / max(im.size)
        im = im.resize((max(1, round(im.width * k)), max(1, round(im.height * k))), Image.LANCZOS)
    if alpha: im.save(path, optimize=False)
    else: im.save(path, quality=88)

def bake_one(out, gid, path, label, slot, source, licence):
    g = GLB(path); j = g.j
    if not j.get('skins'):
        raise SystemExit('%s: no skin in the .glb - the garment must be skinned to a MetaHuman skeleton '
                         '(export it worn by a MetaHuman, with skins embedded)' % path)
    names, joints = joint_globals(g)
    parts, skipped = [], []
    for n in j['nodes']:
        if 'mesh' not in n: continue
        for pr in j['meshes'][n['mesh']]['primitives']:
            a = pr['attributes']; mat = j['materials'][pr['material']]
            kd = kind_of(mat.get('name', ''))
            if kd not in ('top', 'bottom', 'shoes', 'outfit'):
                skipped.append(mat.get('name', '?')); continue
            if 'JOINTS_0' not in a or 'WEIGHTS_0' not in a:
                raise SystemExit('%s: material %s is not skinned (no JOINTS_0/WEIGHTS_0)' % (path, mat.get('name')))
            if slot and kd != slot and not (slot == 'outfit' and kd in ('top', 'bottom')):
                kd = slot
            P = g.acc(a['POSITION']).astype(np.float64); N = g.acc(a['NORMAL']).astype(np.float64)
            uv = g.acc(a['TEXCOORD_0']).astype(np.float32) if 'TEXCOORD_0' in a else np.zeros((len(P), 2), np.float32)
            parts.append(dict(kind=kd, mat=mat, matname=mat.get('name', ''),
                              pos=P @ C[:3, :3].T, nrm=N @ C[:3, :3].T, uv=uv,
                              joints=g.acc(a['JOINTS_0']).astype(np.uint8),
                              weights=g.acc(a['WEIGHTS_0']).astype(np.float64),
                              idx=g.acc(pr['indices'])[:, 0].astype(np.uint32)))
    if not parts:
        raise SystemExit('%s: no garment materials found (skipped %s) - name materials e.g. Jacket_Top, '
                         'Jeans_Bottom, Sneaker_Shoes, or pass --slot' % (path, ', '.join(skipped) or 'nothing'))
    kinds = sorted(set(p['kind'] for p in parts))
    real_slot = slot or ('outfit' if 'outfit' in kinds or ('top' in kinds and 'bottom' in kinds)
                         else next(k for k in SLOTS if k in kinds))   # one slot per garment file is cleanest
    os.makedirs(os.path.join(out, 'wardrobe'), exist_ok=True)
    os.makedirs(os.path.join(out, 'tex'), exist_ok=True)
    out_parts = []
    for k, p in enumerate(parts):
        b = np.array([BULK.get(nm, 0.0) for nm in names])
        w = p['weights'] / np.maximum(1e-8, p['weights'].sum(1, keepdims=True))
        bulk = (w * b[p['joints']]).sum(1)
        mat = p['mat']; kd = p['kind']
        base = img(g, mat, 'baseColorTexture'); mr = img(g, mat, 'metallicRoughnessTexture')
        alpha = mat.get('alphaMode') in ('MASK', 'BLEND')
        tag = kd if len(parts) == 1 else '%s%d' % (kd, k)
        tex = '%s_%s.%s' % (gid, tag, 'png' if alpha else 'jpg'); tex2 = ''
        if base is None:   # a flat-coloured material: bake its colour as a tiny texture
            rgba = mat.get('pbrMetallicRoughness', {}).get('baseColorFactor', [0.7, 0.7, 0.7, 1])
            base = Image.new('RGBA', (64, 64), tuple(round(x * 255) for x in rgba))
        save(base, os.path.join(out, 'tex', tex), 512 if kd == 'shoes' else 1024, alpha)
        if mr is not None:
            tex2 = '%s_%s_orm.jpg' % (gid, tag); save(mr, os.path.join(out, 'tex', tex2), 512)
        a = np.asarray(base.convert('RGBA').resize((128, 128)), np.float32) / 255.0
        L = a[..., :3] @ [0.3, 0.59, 0.11]
        params = (*a[..., :3].reshape(-1, 3).mean(0), float(L.mean()))
        flags = (F_2SIDED if mat.get('doubleSided') else 0) | (F_ATEST if mat.get('alphaMode') == 'MASK' else
                                                               F_BLEND if mat.get('alphaMode') == 'BLEND' else 0)
        out_parts.append(dict(kind=kd, flags=flags, tex=tex, tex2=tex2, params=params, pos=p['pos'], nrm=p['nrm'],
                              uv=p['uv'], joints=p['joints'], weights=p['weights'], bulk=bulk, idx=p['idx']))
    asset = 'wardrobe/%s.chr' % gid
    write(os.path.join(out, 'wardrobe', gid + '.chr'), joints, out_parts, [], [])
    entry = dict(id=gid, label=label or gid.replace('_', ' ').title(), slot=real_slot, asset=asset,
                 source=source or '', licence=licence or '',
                 materials=[p['matname'] for p in parts], skipped=skipped,
                 verts=int(sum(len(p['pos']) for p in parts)),
                 bytes=os.path.getsize(os.path.join(out, 'wardrobe', gid + '.chr')))
    print(json.dumps(entry))
    return entry

def slug(name):
    return re.sub(r'[^a-z0-9]+', '_', name.lower()).strip('_') or 'garment'

def main(argv=None):
    ap = argparse.ArgumentParser(description='Bake clothing-pack garments (.glb) into wardrobe parts (.chr).')
    ap.add_argument('out', nargs='?', help='the characters asset folder (app/src/main/assets/characters)')
    ap.add_argument('inputs', nargs='*', help='id=garment.glb, or a plain garment.glb with --id')
    ap.add_argument('--batch', metavar='DIR', help='bake every .glb under DIR (recursively); ids from file names')
    ap.add_argument('--id', help='garment id for a single plain .glb input')
    ap.add_argument('--label', help='Italian display name in the creator (single input)')
    ap.add_argument('--slot', choices=SLOTS, help='force the slot instead of reading material names')
    ap.add_argument('--source', default='', help='pack name / URL, recorded in the manifest')
    ap.add_argument('--licence', default='', help='pack licence (e.g. CC0, MIT, "free, no redistribution"), recorded in the manifest')
    ap.add_argument('--self-test', action='store_true', help='bake a synthetic garment and check the result, then exit')
    args = ap.parse_args(argv)
    if args.self_test:
        return self_test()
    if not args.out:
        ap.error('OUT is required (or --self-test)')
    jobs = []
    if args.batch:
        for root, _dirs, files in os.walk(args.batch):
            for fn in sorted(files):
                if fn.lower().endswith('.glb'):
                    jobs.append((slug(os.path.splitext(fn)[0]), os.path.join(root, fn)))
        if not jobs:
            raise SystemExit('no .glb files under %s' % args.batch)
    for a in args.inputs:
        if '=' in a and not os.path.exists(a):
            gid, path = a.split('=', 1); jobs.append((slug(gid), path))
        else:
            jobs.append((slug(args.id or os.path.splitext(os.path.basename(a))[0]), a))
    if not jobs:
        ap.error('nothing to bake: give id=garment.glb inputs or --batch DIR')
    seen = set()
    for gid, _ in jobs:
        if gid in seen:
            raise SystemExit('duplicate garment id %s (rename a file or use id=path)' % gid)
        seen.add(gid)
    entries = [bake_one(args.out, gid, path, args.label if len(jobs) == 1 else None,
                        args.slot, args.source, args.licence) for gid, path in jobs]
    # merge into the manifest (re-baking a garment replaces its entry) and refresh the catalogue snippet
    wdir = os.path.join(args.out, 'wardrobe'); os.makedirs(wdir, exist_ok=True)
    mpath = os.path.join(wdir, 'manifest.json')
    old = []
    if os.path.exists(mpath):
        try: old = json.load(open(mpath, encoding='utf-8'))
        except Exception: old = []
    by_id = {e['id']: e for e in old if isinstance(e, dict) and 'id' in e}
    for e in entries: by_id[e['id']] = e
    manifest = [by_id[k] for k in sorted(by_id)]
    json.dump(manifest, open(mpath, 'w', encoding='utf-8'), indent=1, ensure_ascii=False)
    lines = ['// paste into Wardrobe.all in core/Look.kt (append only: saved codes index into these lists)']
    for e in manifest:
        lines.append('Garment("%s", "%s", "%s", "%s"),' % (e['id'], e['label'].replace('"', "'"), e['slot'], e['asset']))
    open(os.path.join(wdir, 'catalogue.kt.txt'), 'w', encoding='utf-8').write('\n'.join(lines) + '\n')
    print('%d garment(s) baked; manifest + catalogue snippet in %s' % (len(entries), wdir))
    print('remember: add the pack source + licence to %s' % os.path.join(wdir, 'LICENSES.txt'))
    return 0

def self_test():
    """A synthetic skinned jacket+shoes .glb through the whole pipeline, checked like the game reads it."""
    import struct, tempfile
    from chr_preview import read as read_chr
    # two quads: a top (spine_03) and shoes (foot_l), on a 3-joint skeleton with MetaHuman names
    def quad(z, y=0.0):
        pos = np.array([[-0.2, y, z], [0.2, y, z], [0.2, y, z + 0.3], [-0.2, y, z + 0.3]], np.float32)
        return pos
    prims = []
    blobs = []
    def acc(arr, typ, ct):
        b = arr.tobytes(); off = sum(len(x) for x in blobs)
        blobs.append(b + b'\0' * ((4 - len(b) % 4) % 4))
        return dict(bufferView=len(blobs) - 1, componentType=ct, count=len(arr), type=typ), off, len(b)
    accessors, views = [], []
    def add_acc(arr, typ, ct):
        a, off, ln = acc(arr, typ, ct)
        views.append(dict(buffer=0, byteOffset=off, byteLength=ln))
        a['bufferView'] = len(views) - 1; accessors.append(a); return len(accessors) - 1
    # glTF is Y-up: game (x, y, z) is written (x, z, -y); the baker converts back
    def to_gltf(p): return np.c_[p[:, 0], p[:, 2], -p[:, 1]].astype(np.float32)
    for (mat, joint, z) in [('Jacket_Top', 1, 1.1), ('Sneaker_Shoes', 2, 0.02)]:
        pos = to_gltf(quad(z)); nrm = np.tile(np.array([[0, 0, 1]], np.float32), (4, 1))
        uv = np.array([[0, 0], [1, 0], [1, 1], [0, 1]], np.float32)
        jnt = np.tile(np.array([[joint, 0, 0, 0]], np.uint8), (4, 1))
        wgt = np.tile(np.array([[1, 0, 0, 0]], np.float32), (4, 1))
        idx = np.array([0, 1, 2, 0, 2, 3], np.uint16)
        prims.append(dict(attributes=dict(POSITION=add_acc(pos, 'VEC3', 5126), NORMAL=add_acc(nrm, 'VEC3', 5126),
                                          TEXCOORD_0=add_acc(uv, 'VEC2', 5126), JOINTS_0=add_acc(jnt, 'VEC4', 5121),
                                          WEIGHTS_0=add_acc(wgt, 'VEC4', 5126)),
                          indices=add_acc(idx, 'SCALAR', 5123), material=len(prims)))
    ibm = np.tile(np.eye(4, dtype=np.float32), (3, 1, 1)).reshape(3, 16)
    ibm_acc = add_acc(ibm, 'MAT4', 5126)
    doc = dict(asset=dict(version='2.0'),
               scene=0, scenes=[dict(nodes=[0, 3])],
               nodes=[dict(name='pelvis', children=[1, 2]), dict(name='spine_03'), dict(name='foot_l'),
                      dict(name='garment', mesh=0, skin=0)],
               meshes=[dict(primitives=prims)],
               materials=[dict(name='Jacket_Top', pbrMetallicRoughness=dict(baseColorFactor=[0.8, 0.1, 0.1, 1])),
                          dict(name='Sneaker_Shoes', pbrMetallicRoughness=dict(baseColorFactor=[0.9, 0.9, 0.9, 1]))],
               skins=[dict(joints=[0, 1, 2], inverseBindMatrices=ibm_acc)],
               accessors=accessors, bufferViews=views, buffers=[dict(byteLength=sum(len(x) for x in blobs))])
    js = json.dumps(doc).encode(); js += b' ' * ((4 - len(js) % 4) % 4)
    binb = b''.join(blobs)
    glb = b'glTF' + struct.pack('<II', 2, 12 + 8 + len(js) + 8 + len(binb)) + struct.pack('<I', len(js)) + b'JSON' + js \
        + struct.pack('<I', len(binb)) + b'BIN\0' + binb
    with tempfile.TemporaryDirectory() as td:
        src = os.path.join(td, 'synthetic pack.glb')          # a space in the name, like a real pack folder
        open(src, 'wb').write(glb)
        out = os.path.join(td, 'characters')
        rc = main([out, 'test_garment=' + src, '--source', 'self-test', '--licence', 'n/a'])
        assert rc == 0
        c = read_chr(os.path.join(out, 'wardrobe', 'test_garment.chr'))
        kinds = sorted(p['kind'] for p in c['parts'])
        assert kinds == [7, 9], kinds                        # top + shoes
        assert [j[0] for j in c['joints']] == ['pelvis', 'spine_03', 'foot_l']
        manifest = json.load(open(os.path.join(out, 'wardrobe', 'manifest.json'), encoding='utf-8'))
        assert manifest[0]['slot'] == 'top' and manifest[0]['source'] == 'self-test', manifest
        assert os.path.exists(os.path.join(out, 'tex', 'test_garment_top0.jpg'))
        print('self-test ok: synthetic jacket+shoes baked, kinds', kinds, 'manifest slot', manifest[0]['slot'])
    return 0

if __name__ == '__main__':
    sys.exit(main())
