"""A MetaHuman Creator preset, built in Unreal with the OPTIMIZED pipeline and exported as FBX (ue_presets.py),
-> .chr + textures + a portrait for the creator.

usage: python3 -I mhp_bake.py OUT_DIR ID EXPORT_DIR TEX_DIR ANIM_GLB [key=value ...]
   keys: hair=r,g,b (sRGB 0..1, the groom colour), female=1

- face / body / outfit FBX share Unreal's skeleton names: every joint folds into its nearest "core" joint
  (twist and corrective helpers into their limb, the face rig into `head`), at most 4 influences
- groom cards (static meshes) ride on `head`; their colour is the groom colour times the atlas' strand coverage
- the idle comes from a MetaHuman glb (the-hosts-selection's Mixamo idles): each joint's turn away from its rest,
  in world space, is applied to this preset's own rest, so different proportions keep their own bone lengths
"""
import sys, os, glob, math, json
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
from mathutils import Matrix, Quaternion, Vector
from chr_writer import write, F_ATEST, F_BLEND, F_2SIDED
from glb import GLB
from PIL import Image, ImageFilter

FPS = 20.0
CORE = ["root", "pelvis", "spine_01", "spine_02", "spine_03", "spine_04", "spine_05", "neck_01", "neck_02", "head",
        "clavicle_l", "upperarm_l", "lowerarm_l", "hand_l", "clavicle_r", "upperarm_r", "lowerarm_r", "hand_r",
        "thigh_l", "calf_l", "foot_l", "ball_l", "thigh_r", "calf_r", "foot_r", "ball_r"]
for s in ("l", "r"):
    for f in ("thumb", "index", "middle", "ring", "pinky"):
        for i in (1, 2, 3): CORE.append(f"{f}_0{i}_{s}")
CORESET = set(CORE)
BULK = dict(pelvis=1, spine_01=1, spine_02=1, spine_03=1, spine_04=1, spine_05=1, clavicle_l=.8, clavicle_r=.8,
            upperarm_l=1, upperarm_r=1, lowerarm_l=.55, lowerarm_r=.55, thigh_l=1, thigh_r=1, calf_l=.6, calf_r=.6, neck_01=.35, neck_02=.15)
C = np.array([[1, 0, 0, 0], [0, 0, -1, 0], [0, 1, 0, 0], [0, 0, 0, 1]], np.float64)     # glTF Y-up -> Z-up


def core_target(bone):
    n = bone.name
    side = n[-2:] if n[-2:] in ("_l", "_r") else ""
    for pre in ("upperarm", "lowerarm", "thigh", "calf", "clavicle", "hand", "foot"):
        if n.startswith(pre + "_") and side and (pre + side) in CORESET: return pre + side
    b = bone
    while b is not None:
        if b.name in CORESET: return b.name
        b = b.parent
    return "root"


def imp(path):
    before = set(bpy.data.objects)
    bpy.ops.import_scene.fbx(filepath=path, use_anim=False)
    return [o for o in bpy.data.objects if o not in before]


def mesh_data(o, arm):
    """rest positions (world), loop normals, per-corner UVs, the 4 strongest core joints per vertex"""
    dg = bpy.context.evaluated_depsgraph_get()
    ev = o.evaluated_get(dg); me = ev.to_mesh()
    me.calc_loop_triangles()
    mw = o.matrix_world
    V = np.array([(mw @ v.co)[:] for v in me.vertices])
    N3 = np.array(mw.to_3x3().inverted().transposed())
    Nl = np.array([l.normal[:] for l in me.loops]) @ N3.T
    uvl = me.uv_layers[0].data if me.uv_layers else None
    # weights from the original (un-evaluated) mesh's groups
    src = o.data
    tgt = {}
    for vg in o.vertex_groups:
        b = arm.data.bones.get(vg.name) if arm else None
        tgt[vg.index] = core_target(b) if b else ("head" if arm else "head")
    J = np.zeros((len(src.vertices), 4), np.int32); W = np.zeros((len(src.vertices), 4))
    for v in src.vertices:
        acc = {}
        for g in v.groups:
            t = tgt.get(g.group, "head"); acc[t] = acc.get(t, 0) + g.weight
        if not acc: acc = {"head": 1.0}
        items = sorted(acc.items(), key=lambda x: -x[1])[:4]
        tot = sum(w for _, w in items) or 1
        for k, (n, w) in enumerate(items): J[v.index, k] = CORE.index(n); W[v.index, k] = w / tot
    tris = [(t.material_index, t.loops[:], t.vertices[:]) for t in me.loop_triangles]
    uv = np.array([d.uv[:] for d in uvl]) if uvl else np.zeros((len(me.loops), 2))
    ev.to_mesh_clear()
    return V, Nl, uv, J, W, tris


def split(V, Nl, uv, J, W, tris, keep_mat=None):
    """one part per material index: unique (vertex, uv, normal) corners"""
    parts = {}
    for mi, loops, verts in tris:
        if keep_mat is not None and mi not in keep_mat: continue
        p = parts.setdefault(mi, dict(key={}, P=[], N=[], UV=[], J=[], W=[], idx=[]))
        for li, vi in zip(loops, verts):
            k = (vi, round(uv[li][0], 5), round(uv[li][1], 5), tuple(np.round(Nl[li], 2)))
            if k not in p['key']:
                p['key'][k] = len(p['P']); p['P'].append(V[vi]); p['N'].append(Nl[li]); p['UV'].append((uv[li][0], 1 - uv[li][1]))
                p['J'].append(J[vi]); p['W'].append(W[vi])
            p['idx'].append(p['key'][k])
    for p in parts.values():
        for k in ('P', 'N', 'UV', 'J', 'W'): p[k] = np.array(p[k])
        p['idx'] = np.array(p['idx'], np.uint32)
    return parts


def save_tex(im, path, size, alpha=False):
    im = im.convert('RGBA' if alpha else 'RGB')
    if max(im.size) > size: im = im.resize((size, size * im.height // im.width), Image.LANCZOS)
    if alpha: im.save(path)
    else: im.save(path, quality=88)


def orm_from_srmf(path, out, size=512):
    """Unreal's SRMF (specular, roughness, ...) -> our ORM: R = 1 (no AO), G = roughness"""
    a = np.asarray(Image.open(path).convert('RGBA').resize((size, size), Image.LANCZOS))
    o = np.zeros((size, size, 3), np.uint8); o[..., 0] = 255; o[..., 1] = a[..., 1]; o[..., 2] = 0
    Image.fromarray(o).save(out, quality=90)


def eye_texture(tex, out, size=512):
    """the sclera with the iris painted into its middle (the optimized eye has one material)"""
    s = np.asarray(Image.open(os.path.join(tex, 'T_EyeScleraL_BC.png')).convert('RGB').resize((size, size), Image.LANCZOS)).astype(np.float32)
    ir = np.asarray(Image.open(os.path.join(tex, 'T_EyeIrisL_BC.png')).convert('RGB').resize((size, size), Image.LANCZOS)).astype(np.float32)
    yy, xx = (np.mgrid[0:size, 0:size] + 0.5) / size
    d = np.hypot(xx - 0.5, yy - 0.5)
    R = 0.165; k = 0.47 / R
    ix = np.clip(((xx - 0.5) * k + 0.5) * size, 0, size - 1).astype(int); iy = np.clip(((yy - 0.5) * k + 0.5) * size, 0, size - 1).astype(int)
    m = np.clip((R - d) / 0.012, 0, 1)[..., None]
    o = s * (1 - m) + ir[iy, ix] * m
    Image.fromarray(o.astype(np.uint8)).save(out, quality=90)
    return R


def hair_texture(atlas, rgb, out, size=1024):
    """colour = groom colour, a little lighter along the strands; alpha = strand coverage (atlas R)"""
    a = np.asarray(Image.open(atlas).convert('RGBA').resize((size, size), Image.LANCZOS)).astype(np.float32) / 255
    cov = a[..., 0]
    alpha = np.clip(cov * 1.6, 0, 1)
    c = np.array(rgb, np.float32)[None, None, :] * (0.75 + 0.5 * cov[..., None])
    img = np.concatenate([np.clip(c, 0, 1), alpha[..., None]], -1)
    # bleed the colour into the transparent texels so mipmaps don't darken the edges
    Image.fromarray((img * 255).astype(np.uint8), 'RGBA').save(out)


def fabric_texture(out, size=256):
    """a neutral woven texture for garments that come without their own pictures (recoloured in the game)"""
    rng = np.random.default_rng(7)
    yy, xx = np.mgrid[0:size, 0:size]
    weave = 0.5 + 0.06 * np.sin(xx * 1.6) * np.sin(yy * 1.6) + 0.03 * rng.standard_normal((size, size))
    g = np.clip(weave * 255 * 0.55, 0, 255).astype(np.uint8)
    Image.fromarray(np.stack([g, g, g], -1)).filter(ImageFilter.GaussianBlur(0.6)).save(out, quality=90)


def anim_source(path, clip='Idle'):
    """world rest and per-frame world matrices of the core joints of a MetaHuman glb idle (in Z-up)"""
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    from mh_bake import Rig
    g = GLB(path); rig = Rig(g)
    names = [g.j['nodes'][i]['name'] for i in rig.joints]
    an = {a['name']: a for a in g.j['animations']}
    a = an.get(clip) or next(iter(an.values()))
    dur = max(g.acc(s['input'])[:, 0].max() for s in a['samplers'])
    rest = {n: C @ m for n, m in zip(names, rig.globals(rig.base))}
    frames = []
    for f in range(int(round(dur * FPS))):
        G = rig.globals(rig.sample(a, f / FPS)); frames.append({n: C @ m for n, m in zip(names, G)})
    return rest, frames


def rot(m): u, _, vt = np.linalg.svd(m[:3, :3]); r = u @ vt; return r if np.linalg.det(r) > 0 else -r


def main():
    out, pid, exp, tex, animglb = sys.argv[1:6]
    kv = dict(a.split('=', 1) for a in sys.argv[6:])
    if 'hair' in kv: hair_rgb = tuple(float(x) for x in kv['hair'].split(','))
    else:
        # the optimized head picture has the hair painted on: the top of the scalp gives the groom's colour
        h = np.asarray(Image.open(os.path.join(tex, 'T_Head_LOD5to7_BC_VT.png')).convert('RGB').resize((256, 256))).astype(np.float32) / 255
        top = h[5:26, 80:176].reshape(-1, 3); hair_rgb = tuple(np.median(top, 0) * 0.9)
        # a bald-ish scalp shows skin, not hair: then a plain dark brown (the creator recolours it anyway)
        mid = h[64:192, 64:192].reshape(-1, 3)
        if np.linalg.norm(np.array(hair_rgb) - np.median(mid, 0) * 0.9) < 0.13: hair_rgb = (0.20, 0.13, 0.08)
    os.makedirs(os.path.join(out, 'tex'), exist_ok=True); os.makedirs(os.path.join(out, 'thumbs'), exist_ok=True)
    bpy.ops.wm.read_factory_settings(use_empty=True)
    ob_body = imp(os.path.join(exp, 'body.fbx')); arm = next(o for o in ob_body if o.type == 'ARMATURE')
    body = next(o for o in ob_body if o.type == 'MESH')
    ob_face = imp(os.path.join(exp, 'face.fbx')); arm_f = next(o for o in ob_face if o.type == 'ARMATURE')
    face = next(o for o in ob_face if o.type == 'MESH')
    outfit = None; arm_o = None
    if os.path.exists(os.path.join(exp, 'outfit.fbx')):
        ob_o = imp(os.path.join(exp, 'outfit.fbx')); arm_o = next((o for o in ob_o if o.type == 'ARMATURE'), None)
        outfit = next((o for o in ob_o if o.type == 'MESH' and not o.name.startswith('UCX')), None)
    cards = []
    for f in sorted(glob.glob(os.path.join(exp, '*_CardsMesh_*.fbx'))):
        groom = os.path.basename(f).split('_CardsMesh_')[0]
        ms = [o for o in imp(f) if o.type == 'MESH' and not o.name.startswith('UCX')]
        cards += [(groom, m) for m in ms]
    A = arm.matrix_world.copy()
    bones = {b.name: b for b in arm.data.bones}
    rest = {}
    for n in CORE:
        b = bones.get(n)
        if b is None: rest[n] = np.eye(4) if n == 'root' else None; continue
        rest[n] = np.array(A @ b.matrix_local)
    for n in CORE:
        if rest[n] is None: rest[n] = rest['root']
        m = np.eye(4); m[:3, :3] = rot(rest[n]); m[:3, 3] = rest[n][:3, 3]; rest[n] = m     # no armature scale in the rest
    parent = {}
    for n in CORE:
        b = bones.get(n); p = b.parent if b else None
        while p is not None and p.name not in CORESET: p = p.parent
        parent[n] = CORE.index(p.name) if p is not None else -1

    out_parts = []
    def add(kind, pp, texname, tex2='', params=(0, 0, 0, 0), flags=0, bulk=True):
        J = pp['J']; W = pp['W']
        b = np.array([BULK.get(n, 0.0) for n in CORE])
        blk = (W * b[J]).sum(1) if bulk else np.zeros(len(pp['P']))
        out_parts.append(dict(kind=kind, flags=flags, tex=texname, tex2=tex2, params=params, pos=pp['P'], nrm=pp['N'], uv=pp['UV'].astype(np.float32),
                              joints=J.astype(np.uint8), weights=W, bulk=blk, idx=pp['idx']))
    T = lambda n: os.path.join(tex, n)
    def med_skin(path):
        a = np.asarray(Image.open(path).convert('RGB').resize((256, 256))).astype(np.float32)[64:192, 64:192].reshape(-1, 3) / 255
        L = a @ [0.3, 0.59, 0.11]; lo, hi = np.percentile(L, [35, 85]); return tuple(np.median(a[(L > lo) & (L < hi)], 0))

    # ---- body
    save_tex(Image.open(T('T_Body_BC_VT.png')), os.path.join(out, 'tex', f'{pid}_body.jpg'), 1024)
    borm = f'{pid}_body_orm.jpg' if os.path.exists(T('T_Body_SRMF_VT.png')) else ''
    if borm: orm_from_srmf(T('T_Body_SRMF_VT.png'), os.path.join(out, 'tex', borm))
    skin_base = med_skin(T('T_Head_LOD5to7_BC_VT.png'))
    d = split(*mesh_data(body, arm))
    for mi, pp in d.items(): add('skin_body', pp, f'{pid}_body.jpg', borm, (*skin_base, 0))
    # ---- face: the head (the big part), two eyes, the teeth
    save_tex(Image.open(T('T_Head_LOD5to7_BC_VT.png')), os.path.join(out, 'tex', f'{pid}_face.jpg'), 1024)
    orm_from_srmf(T('T_Head_LOD5to7_SRMF.png'), os.path.join(out, 'tex', f'{pid}_face_orm.jpg'))
    R = eye_texture(tex, os.path.join(out, 'tex', f'{pid}_eye.jpg'))
    save_tex(Image.open(T('T_Teeth_BC.png')), os.path.join(out, 'tex', f'{pid}_teeth.jpg'), 256)
    d = split(*mesh_data(face, arm_f))
    mats = face.data.materials
    big = max(d, key=lambda k: len(d[k]['P']))
    for mi, pp in d.items():
        nm = (mats[mi].name if mi < len(mats) and mats[mi] else '').lower()
        if mi == big: add('skin_face', pp, f'{pid}_face.jpg', f'{pid}_face_orm.jpg', (*skin_base, 0))
        elif 'teeth' in nm: add('teeth', pp, f'{pid}_teeth.jpg', bulk=False)
        elif len(pp['P']) < 400 and abs(pp['P'][:, 0].mean()) > 0.01:
            ir = np.asarray(Image.open(os.path.join(out, 'tex', f'{pid}_eye.jpg')).convert('RGB').resize((256, 256))).astype(np.float32) / 255
            yy, xx = np.mgrid[0:256, 0:256] / 255.0; ring = (np.hypot(xx - .5, yy - .5) > 0.08) & (np.hypot(xx - .5, yy - .5) < 0.15)
            add('eye', pp, f'{pid}_eye.jpg', params=(*ir[ring].mean(0), R), bulk=False)
    # ---- clothes: by height, the upper garment is the "top", the one at the hips the "bottom", low ones are shoes
    H = max(o_['pos'][:, 2].max() for o_ in out_parts)
    if outfit is not None:
        fabric_texture(os.path.join(out, 'tex', 'fabric.jpg'))
        d = split(*mesh_data(outfit, arm_o))
        for mi, pp in d.items():
            zc = (pp['P'][:, 2].min() + pp['P'][:, 2].max()) / 2; zmax = pp['P'][:, 2].max()
            kind = 'shoes' if zmax < 0.15 * H else ('top' if zc > 0.6 * H else 'bottom')
            add(kind, pp, 'fabric.jpg', params=(0.5 * 0.55, 0.5 * 0.55, 0.5 * 0.55, 0.275))
    # ---- grooms: rigid on the head
    head = CORE.index('head')
    for groom, m in cards:
        atlas = T(f'{groom}_CardsAtlas_Attribute.png')
        if not os.path.exists(atlas): continue
        tn = f'{pid}_{groom.lower()}.png'
        hair_texture(atlas, hair_rgb, os.path.join(out, 'tex', tn), 512 if groom.startswith('Hair') else 256)
        V, Nl, uv, J, W, tris = mesh_data(m, None)
        J[:] = 0; J[:, 0] = head; W[:] = 0; W[:, 0] = 1
        for mi, pp in split(V, Nl, uv, J, W, tris).items():
            add('hair', pp, tn, params=(*hair_rgb, 0), flags=F_ATEST | F_BLEND | F_2SIDED, bulk=False)

    # ---- facing -Y, feet on the floor
    hp = rest['head'][:3, 3]
    hv = next(p['pos'] for p in out_parts if p['kind'] == 'skin_face')
    near = hv[(hv[:, 2] > hp[2] - 0.05) & (hv[:, 2] < hp[2] + 0.08)]
    fwd = near.mean(0) - hp
    ang = math.atan2(fwd[0], -fwd[1]); q = round(ang / (math.pi / 2)) * (math.pi / 2)
    Rz = np.eye(4)
    if abs(q) > 1e-3:
        c_, s_ = math.cos(-q), math.sin(-q); Rz[:2, :2] = [[c_, -s_], [s_, c_]]
    zmin = min(p['pos'][:, 2].min() for p in out_parts)
    Tz = np.eye(4); Tz[2, 3] = -zmin
    X = Tz @ Rz
    for p in out_parts:
        p['pos'] = p['pos'] @ X[:3, :3].T + X[:3, 3]; p['nrm'] = p['nrm'] @ X[:3, :3].T
    rest = {n: X @ m for n, m in rest.items()}

    # ---- the idle, carried over joint by joint
    srest, sframes = anim_source(*animglb.split(':'))
    hip_k = rest['pelvis'][2, 3] / max(0.1, srest['pelvis'][2, 3])
    order = list(range(len(CORE)))
    mats = []
    restinv = {n: np.linalg.inv(m) for n, m in rest.items()}
    for fr in sframes:
        pose = {}
        for i in order:
            n = CORE[i]
            if n in fr and n in srest:
                dR = rot(fr[n]) @ rot(srest[n]).T                  # the source joint's turn from its rest, in the world
                Rw = dR @ rot(rest[n])
            else:
                pi = parent[n]
                Rw = (rot(pose[CORE[pi]]) @ rot(rest[CORE[pi]]).T @ rot(rest[n])) if pi >= 0 else rot(rest[n])
            pi = parent[n]
            if pi < 0:
                pos = rest[n][:3, 3].copy()
                if n in fr and n in srest: pos = pos + (fr[n][:3, 3] - srest[n][:3, 3]) * hip_k
            else:
                pn = CORE[pi]
                off = rest[n][:3, 3] - rest[pn][:3, 3]
                pos = pose[pn][:3, 3] + rot(pose[pn]) @ rot(rest[pn]).T @ off
            M = np.eye(4); M[:3, :3] = Rw; M[:3, 3] = pos; pose[n] = M
        mats.append(np.array([(pose[n] @ restinv[n])[:3, :4] for n in CORE], np.float32))
    joints = [dict(name=n, parent=parent[n], rest=rest[n]) for i, n in enumerate(CORE)]
    # opaque parts first, hair last
    out_parts.sort(key=lambda p: p['kind'] == 'hair')
    raw = write(os.path.join(out, pid + '.chr'), joints, out_parts, [dict(name='idle', fps=FPS, mats=mats)], [])
    print(pid, 'parts', [(p['kind'], len(p['pos']), len(p['idx']) // 3) for p in out_parts], 'frames', len(mats),
          'turn', round(math.degrees(q)), 'height', round(float(H), 3), 'bytes', os.path.getsize(os.path.join(out, pid + '.chr')))


if __name__ == '__main__': main()
