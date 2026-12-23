"""The owner's two Mixamo clips, casting and waiting -> assets/jobs/fishing_mocap.bin (the body, layout: mocap_export.py) and assets/jobs/fishing_rod.bin: the rod as those hands hold it.
Both hands keep one and the same turn against each other from the first frame to the end of the follow-through, so the rod's direction is fixed in them: taken from the clip that waits, it is right
in every frame of the cast. While the right hand winds, the left one alone carries it, and the winding hand's circle gives the handle's turn. The clips themselves are not in the repository.
Usage: python3 mocap_fishing.py CAST.fbx IDLE.fbx OUT_BODY.bin OUT_ROD.bin"""
import bpy, struct, sys, numpy as np
CAST, IDLE, OUT, OUTROD = sys.argv[-4:]
P = 'mixamorig:'
B = ['Hips', 'Spine2', 'Neck', 'Head'] + [s + b for b in ('Shoulder', 'Arm', 'ForeArm', 'Hand', 'UpLeg', 'Leg', 'Foot', 'ToeBase') for s in ('Left', 'Right')]
DIR = [('Arm', 'ForeArm'), ('ForeArm', 'Hand'), ('UpLeg', 'Leg'), ('Leg', 'Foot')]
unit = lambda v: v / np.linalg.norm(v)
FWD = np.array([0., -1, 0]); LEFT = np.array([1., 0, 0]); UP = np.array([0., 0, 1])
def read(file):
    bpy.ops.wm.read_factory_settings(use_empty=True); bpy.ops.import_scene.fbx(filepath=file)
    arm = [x for x in bpy.data.objects if x.type == 'ARMATURE'][0]; W = arm.matrix_world; R = W.to_quaternion(); rest = arm.data.bones; pb = arm.pose.bones; sc = bpy.context.scene
    n = int(round(arm.animation_data.action.frame_range[1])); r0 = {b: R @ rest[P + b].matrix_local.to_quaternion() for b in B}; at = lambda b: W @ rest[P + b].head_local
    leg = (at('LeftUpLeg') - at('LeftLeg')).length + (at('LeftLeg') - at('LeftFoot')).length; footz = at('LeftFoot').z
    dirs = [(at(s + b) - at(s + a)).normalized() for a, b in DIR for s in ('Left', 'Right')]; F = []
    for f in range(1, n + 1):
        sc.frame_set(f); p = lambda b: np.array(W @ pb[P + b].head); g = {}
        for s in ('Left', 'Right'): g[s] = ((p(s + 'HandMiddle1') + p(s + 'HandMiddle2')) / 2, np.array((W @ pb[P + s + 'Hand'].matrix).to_quaternion().to_matrix()))
        F.append(dict(mid=(p('LeftUpLeg') + p('RightUpLeg')) / 2, lf=p('LeftFoot'), rf=p('RightFoot'), q=[((W @ pb[P + b].matrix).to_quaternion() @ r0[b].inverted()).normalized() for b in B], g=g))
    return dict(F=F, leg=leg, footz=footz, dirs=dirs, n=n)
I, C = read(IDLE), read(CAST); leg = I['leg']
# between the two feet as they stand: the same place in both clips
org = np.mean([(f['lf'] + f['rf']) / 2 for f in I['F']], 0); org[2] = 0; print('## root', org.round(3), 'leg %.3f' % leg)
o = bytearray(b'MOC1') + struct.pack('<i', 2)
for name, c, loop in (('f_cast', C, 0), ('f_idle', I, 1)):
    o += struct.pack('<12s4i', name.encode(), 60, c['n'], loop, len(B))
    for d in c['dirs']: o += struct.pack('<3f', *d)
    for f in c['F']:
        nn = lambda v: ((v[0] - org[0]) / leg, (v[1] - org[1]) / leg, (v[2] - c['footz']) / leg)
        o += struct.pack('<9f', *nn(f['mid']), *nn(f['lf']), *nn(f['rf']))
        for q in f['q']:
            q = q.copy()
            if q.w < 0: q.negate()
            o += struct.pack('<4h', *[int(round(v * 32767)) for v in (q.w, q.x, q.y, q.z)])
open(OUT, 'wb').write(o); print('## body', len(o))
# ---- the rod
k, ku = {}, {}
for s in ('Left', 'Right'):
    k[s] = unit(np.mean([f['g'][s][1].T @ unit(f['g']['Right'][0] - f['g']['Left'][0]) for f in I['F']], 0))
def ups(d): return unit(UP - d * (UP @ d))
for s in ('Left', 'Right'): ku[s] = unit(np.mean([f['g'][s][1].T @ ups(unit(f['g']['Right'][0] - f['g']['Left'][0])) for f in I['F']], 0))
sm = lambda x: x * x * (3 - 2 * x)
def track(c):
    out = []; T = []
    for f in c['F']:
        l, r = f['g']['Left'], f['g']['Right']; dl, dr = l[1] @ k['Left'], r[1] @ k['Right']
        apart = np.degrees(np.arccos(np.clip(dl @ dr, -1, 1))); two = 1 - sm(np.clip((apart - 6) / 24, 0, 1)); T.append(two)
        out.append([l[0], dl, l[1] @ ku['Left'], r[0]])
    T = np.array(T)
    if T.min() < .5:      # one winding, from the first time the right hand lets go to when it is back
        w = np.where(T < .5)[0]; T[w[0]:w[-1] + 1] = 0; T = np.convolve(np.pad(T, 6, 'edge'), np.ones(13) / 13, 'valid')
    A = []; rel = []
    for p, d, u, r in out:
        lat = np.cross(d, u) * -1; v = r - p; rel.append((v @ d, v @ u, v @ np.cross(u, d)))
    rel = np.array(rel); crank = np.zeros(len(out)); w = np.where(T < .02)[0]
    if len(w):
        q = rel[w]; n = 19; pad = np.pad(q, ((45, 45), (0, 0)), 'reflect'); mean = np.stack([np.convolve(pad[:, i], np.ones(91) / 91, 'valid') for i in range(3)], 1); e = q - mean
        a = np.unwrap(np.arctan2(e[:, 0], e[:, 1])); print('## winds %.1f turns, circle %.3f m, right hand along %.2f under %.2f to its left %.2f' % (abs(a[-1] - a[0]) / 6.283, np.hypot(e[:, 0], e[:, 1]).mean(), *mean.mean(0)))
        a = np.maximum.accumulate(a if a[-1] > a[0] else -a); crank[w] = a - a[0]; crank[w[-1]:] = crank[w[-1]]
    return out, T, crank
ro = bytearray(b'ROD1') + struct.pack('<i', 2)
for name, c in (('f_cast', C), ('f_idle', I)):
    out, T, crank = track(c); ro += struct.pack('<12s2i', name.encode(), 60, c['n']); tips = []
    for (p, d, u, r), t, a in zip(out, T, crank):
        u = unit(u - d * (u @ d)); v = (p - org) / leg; ro += struct.pack('<11f', v @ FWD, v @ LEFT, v[2], d @ FWD, d @ LEFT, d[2], u @ FWD, u @ LEFT, u[2], t, a); tips.append(p + d * 2.58)
    if name == 'f_cast':
        tips = np.array(tips); v = np.gradient(tips, 1 / 60, axis=0) @ FWD; i = int(np.argmax(v)); print('## whip: tip fastest forward at frame %d, %.3f s, %.1f m/s, rod up %.0f deg' % (i, i / 60, v[i], np.degrees(np.arcsin(out[i][1][2])))); print('## winding from %.2f to %.2f s' % (np.where(T < .5)[0][0] / 60, np.where(T < .5)[0][-1] / 60))
        for t in (0, 1.3, 1.6, 1.8, 1.9, 1.95, 2.0, 3, 4.6, 5.5, 6.5, 7.5, 8.6): j = int(t * 60); print('   %.2f' % t, 'at', (out[j][0] - org).round(2), 'to', out[j][1].round(2), 'v %.1f' % v[j])
open(OUTROD, 'wb').write(ro); print('## rod', len(ro))
