"""Microsoft Rocketbox avatar (FBX, MIT licence) + one Rocketbox idle (FBX) -> .chr + textures.
usage: python3 -I rb_bake.py OUT_DIR ID AVATAR_DIR IDLE_FBX      (runs Blender as the bpy module)"""
import sys, os, glob, numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
from mathutils import Matrix
from chr_writer import write, F_ATEST, F_BLEND, F_2SIDED
from PIL import Image, ImageFilter
from hairmask import hair_mask

FPS = 20.0
BULK = {'Pelvis': 1, 'Spine': 1, 'Spine1': 1, 'Spine2': 1, 'L Clavicle': .8, 'R Clavicle': .8, 'L UpperArm': 1, 'R UpperArm': 1,
        'L Forearm': .55, 'R Forearm': .55, 'L Thigh': 1, 'R Thigh': 1, 'L Calf': .6, 'R Calf': .6, 'Neck': .3}

def skin_mask(body, head):
    """where the body picture is skin: close in colour (mostly hue and chroma) to the face's own skin"""
    def lab(a):
        a = a.astype(np.float32) / 255.0; a = np.where(a > 0.04045, ((a + 0.055) / 1.055) ** 2.4, a / 12.92)
        M = np.array([[0.4124, 0.3576, 0.1805], [0.2126, 0.7152, 0.0722], [0.0193, 0.1192, 0.9505]])
        xyz = a @ M.T / np.array([0.9505, 1.0, 1.089])
        f = np.where(xyz > 0.008856, np.cbrt(xyz), 7.787 * xyz + 16 / 116)
        return np.stack([116 * f[..., 1] - 16, 500 * (f[..., 0] - f[..., 1]), 200 * (f[..., 1] - f[..., 2])], -1)
    h = np.asarray(head.convert('RGB').resize((256, 256)))
    hc = h[64:192, 64:192].reshape(-1, 3); Lh = lab(hc)
    keep = (Lh[:, 0] > np.percentile(Lh[:, 0], 30)) & (Lh[:, 0] < np.percentile(Lh[:, 0], 90))
    ref = np.median(Lh[keep], 0)
    b = np.asarray(body.convert('RGB').resize((512, 512))); L = lab(b)
    dab = np.hypot(L[..., 1] - ref[1], L[..., 2] - ref[2]); dl = np.abs(L[..., 0] - ref[0])
    hue_b = np.arctan2(L[..., 2], L[..., 1]); hue_r = np.arctan2(ref[2], ref[1])
    dh = np.abs(np.angle(np.exp(1j * (hue_b - hue_r))))
    m = (dab < 11) & (dl < 30) & (dh < 0.35) & (np.hypot(L[..., 1], L[..., 2]) > 8)
    im = Image.fromarray((m * 255).astype(np.uint8)).filter(ImageFilter.MedianFilter(5)).filter(ImageFilter.MaxFilter(3)).filter(ImageFilter.GaussianBlur(1.5))
    return im, ref

def main():
    out, pid, adir, anim = sys.argv[1:5]
    os.makedirs(os.path.join(out, 'tex'), exist_ok=True)
    bpy.ops.wm.read_factory_settings(use_empty=True)
    fbx = glob.glob(os.path.join(adir, 'Export', '*.fbx')); fbx = [f for f in fbx if 'facial' not in f][0]
    bpy.ops.import_scene.fbx(filepath=fbx)
    arm = next(o for o in bpy.data.objects if o.type == 'ARMATURE'); mesh = next(o for o in bpy.data.objects if o.type == 'MESH')
    before = set(bpy.data.objects)
    bpy.ops.import_scene.fbx(filepath=anim)
    aarm = next(o for o in bpy.data.objects if o not in before and o.type == 'ARMATURE')
    act = aarm.animation_data.action
    for o in [o for o in bpy.data.objects if o not in before and o is not aarm]: bpy.data.objects.remove(o, do_unlink=True)
    f0, f1 = [int(round(x)) for x in act.frame_range]
    scene = bpy.context.scene; srcfps = scene.render.fps / scene.render.fps_base
    bones = list(arm.data.bones); names = [b.name for b in bones]; bi = {n: i for i, n in enumerate(names)}
    A = arm.matrix_world.copy(); Ai = A.inverted()
    # rest pose of the mesh (frame before the clip, pose cleared)
    if arm.animation_data: arm.animation_data.action = None
    for pb in arm.pose.bones: pb.matrix_basis = Matrix.Identity(4)
    bpy.context.view_layer.update()
    me = mesh.data; me.calc_loop_triangles(); Mw = mesh.matrix_world
    uvl = me.uv_layers.active.data
    gi = {g.index: bi.get(g.name, -1) for g in mesh.vertex_groups}
    V = np.array([(Mw @ v.co)[:] for v in me.vertices])
    Nl = np.array([l.normal[:] for l in me.loops]) @ np.array(Mw.to_3x3().inverted().transposed())[:3, :3].T
    W = np.zeros((len(me.vertices), 4)); J = np.zeros((len(me.vertices), 4), np.uint8)
    for v in me.vertices:
        g = sorted([(e.weight, gi[e.group]) for e in v.groups if gi.get(e.group, -1) >= 0], reverse=True)[:4]
        for k, (w, j) in enumerate(g): W[v.index, k] = w; J[v.index, k] = j
    # facing: Rocketbox faces -Y in Blender already? measure the nose (head front) against the head bone
    bulk_of = np.array([BULK.get(n.replace('Bip01 ', ''), 0.0) for n in names])
    parts = []
    texdir = os.path.join(adir, 'Textures')
    def tga(suffix):
        f = glob.glob(os.path.join(texdir, '*_' + suffix + '.tga')); return Image.open(f[0]) if f else None
    body_c, head_c, opa = tga('body_color'), tga('head_color'), tga('opacity_color')
    mask, ref = skin_mask(body_c, head_c)
    hmask, _ = skin_mask(head_c, head_c)
    hairm, hair_base = hair_mask(head_c, hmask)
    # the head's mask: R where it is skin, G where it is hair (both painted into the one picture)
    head_mask = Image.merge('RGB', (hmask.convert('L').resize((512, 512)), hairm.convert('L').resize((512, 512)), Image.new('L', (512, 512), 0)))
    for mi, mat in enumerate(me.materials):
        tris = [t for t in me.loop_triangles if t.material_index == mi]
        if not tris: continue
        nm = mat.name.lower()
        kd = 'rb_hair' if 'opacity' in nm else 'rb_head' if 'head' in nm else 'rb_body'
        if kd == 'rb_hair' and opa is None: continue
        key = {}; P = []; N = []; UV = []; JJ = []; WW = []; idx = []
        for t in tris:
            for li, vi in zip(t.loops, t.vertices):
                uv = uvl[li].uv; k = (vi, round(uv[0], 5), round(uv[1], 5), tuple(np.round(Nl[li], 3)))
                if k not in key:
                    key[k] = len(P); P.append(V[vi]); N.append(Nl[li]); UV.append((uv[0], 1.0 - uv[1])); JJ.append(J[vi]); WW.append(W[vi])
                idx.append(key[k])
        P = np.array(P); WW = np.array(WW); JJ = np.array(JJ)
        bulk = (WW / np.maximum(1e-8, WW.sum(1, keepdims=True)) * bulk_of[JJ]).sum(1) if kd == 'rb_body' else np.zeros(len(P))
        if kd == 'rb_hair':
            tex = f'{pid}_hair.png'; opa.convert('RGBA').resize((1024, 1024), Image.LANCZOS).save(os.path.join(out, 'tex', tex))
            a = np.asarray(opa.convert('RGBA').resize((256, 256)), np.float32) / 255; m = a[..., 3] > 0.6
            params = (*a[..., :3][m].mean(0), 0.0); flags = F_ATEST | F_BLEND | F_2SIDED; msk = ''
            if (np.asarray(params[:3]) @ [0.3, 0.59, 0.11]) < 0.05: params = (*hair_base, 0.0)
        else:
            src = head_c if kd == 'rb_head' else body_c; tag = 'head' if kd == 'rb_head' else 'body'
            tex = f'{pid}_{tag}.jpg'; src.convert('RGB').resize((1024, 1024), Image.LANCZOS).save(os.path.join(out, 'tex', tex), quality=88)
            msk = f'{pid}_{tag}_skin.png'
            if kd == 'rb_head': head_mask.resize((256, 256), Image.LANCZOS).save(os.path.join(out, 'tex', msk))
            else: mask.convert('RGB').resize((256, 256), Image.LANCZOS).save(os.path.join(out, 'tex', msk))
            rgb = np.asarray(head_c.convert('RGB').resize((256, 256)), np.float32)[64:192, 64:192].reshape(-1, 3) / 255
            Lm = rgb @ [0.3, 0.59, 0.11]; lo, hi = np.percentile(Lm, [35, 85])
            params = (*np.median(rgb[(Lm > lo) & (Lm < hi)], 0), 0.0, *hair_base, 0.0); flags = 0
        parts.append(dict(kind=kd, flags=flags, tex=tex, tex2='', mask=msk, params=params, pos=P, nrm=np.array(N), uv=np.array(UV, np.float32),
                          joints=JJ, weights=WW, bulk=bulk, idx=np.array(idx, np.uint32)))
    # the hair/lash card material is drawn after the skin: keep it last
    parts.sort(key=lambda p: p['kind'] == 'rb_hair')
    rest = [A @ b.matrix_local for b in bones]
    joints = [dict(name=b.name, parent=bi[b.parent.name] if b.parent else -1, rest=np.array(r)) for b, r in zip(bones, rest)]
    # the clip was made on Rocketbox's own copy of the biped, in another rest pose: its bone-local turns carry over to
    # this avatar as they are (same rig, same axes); the bone offsets stay this avatar's own (its proportions)
    abones = {b.name: b for b in aarm.data.bones}
    par = [bi[b.parent.name] if b.parent else -1 for b in bones]
    Rl = [b.matrix_local for b in bones]
    Lrest = [(Rl[par[i]].inverted() @ Rl[i]) if par[i] >= 0 else Rl[i] for i in range(len(bones))]
    aroot_rest = abones[names[0]].matrix_local.translation if names[0] in abones else None
    nf = int((f1 - f0) / srcfps * FPS); mats = []
    for k in range(nf):
        t = f0 + k / FPS * srcfps; scene.frame_set(int(t), subframe=t - int(t))
        Ma = {n: aarm.pose.bones[n].matrix.copy() for n in names if n in aarm.pose.bones}
        Mv = [None] * len(bones)
        for i, b in enumerate(bones):
            n = b.name
            if n in Ma:
                la = (Ma[b.parent.name].inverted() @ Ma[n]) if (b.parent and b.parent.name in Ma) else Ma[n]
                rot = la.to_quaternion().to_matrix().to_4x4()
            else: rot = Lrest[i].to_quaternion().to_matrix().to_4x4()
            tr = Lrest[i].translation.copy()
            if par[i] < 0 and n in Ma and aroot_rest is not None: tr = tr + (Ma[n].translation - aroot_rest)
            local = Matrix.Translation(tr) @ rot
            Mv[i] = (Mv[par[i]] @ local) if par[i] >= 0 else local
        mats.append(np.array([np.array(A @ Mv[i] @ Rl[i].inverted() @ Ai)[:3, :4] for i in range(len(bones))], np.float32))
    for o in [aarm]: bpy.data.objects.remove(o, do_unlink=True)
    # face the character along -Y (like the MetaHumans): turn everything if the nose points elsewhere
    head = names.index('Bip01 Head'); hp = np.array(rest[head])[:3, 3]
    hv = np.concatenate([p['pos'] for p in parts if p['kind'] == 'rb_head'])
    near = hv[np.linalg.norm(hv[:, [0, 2]] - hp[[0, 2]], axis=1) < 0.06]
    fwd = near.mean(0) - hp; ang = np.arctan2(fwd[0], -fwd[1])          # 0 when the face points to -Y
    q = round(ang / (np.pi / 2)) * (np.pi / 2)
    if abs(q) > 1e-3:
        c, s = np.cos(-q), np.sin(-q); R = np.array([[c, -s, 0, 0], [s, c, 0, 0], [0, 0, 1, 0], [0, 0, 0, 1]]); Ri = np.linalg.inv(R)
        for p in parts: p['pos'] = p['pos'] @ R[:3, :3].T; p['nrm'] = p['nrm'] @ R[:3, :3].T
        for j in joints: j['rest'] = R @ j['rest']
        mats = [np.array([(R @ np.vstack([m, [0, 0, 0, 1]]) @ Ri)[:3, :4] for m in fr], np.float32) for fr in mats]
    # feet on the ground
    zmin = min(p['pos'][:, 2].min() for p in parts)
    for p in parts: p['pos'][:, 2] -= zmin
    T = np.eye(4); T[2, 3] = -zmin; Ti = np.linalg.inv(T)
    mats = [np.array([(T @ np.vstack([m, [0, 0, 0, 1]]) @ Ti)[:3, :4] for m in fr], np.float32) for fr in mats]
    for j in joints: j['rest'] = T @ j['rest']
    raw = write(os.path.join(out, pid + '.chr'), joints, parts, [dict(name='idle', fps=FPS, mats=mats)], [])
    print(pid, 'parts', [(p['kind'], len(p['pos']), len(p['idx']) // 3) for p in parts], 'frames', nf, 'turn', round(float(np.degrees(q))), 'bytes', os.path.getsize(os.path.join(out, pid + '.chr')))

if __name__ == '__main__': main()
