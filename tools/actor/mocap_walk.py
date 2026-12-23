"""Mixamo's walk -> assets/jobs/walk.bin: how the arms go with the legs, for everybody on their feet (core/BodyPose lays it over its own steps; layout: mocap_export.py).
The clip is the 'walk' of Xbot.glb, the Mixamo sample character of three.js; like the others only converted data is in the repository. It starts where the left foot
leaves the ground, so that BodyPose can keep it in step.  Usage: python3 mocap_walk.py Xbot.glb OUT.bin"""
import bpy, struct, sys
from mathutils import Matrix, Vector
SRC, OUT = sys.argv[-2:]
P = 'mixamorig:'
B = ['Hips', 'Spine2', 'Neck', 'Head'] + [s + b for b in ('Shoulder', 'Arm', 'ForeArm', 'Hand', 'UpLeg', 'Leg', 'Foot', 'ToeBase') for s in ('Left', 'Right')]
DIR = [('Arm', 'ForeArm'), ('ForeArm', 'Hand'), ('UpLeg', 'Leg'), ('Leg', 'Foot')]
bpy.ops.wm.read_factory_settings(use_empty=True); bpy.context.scene.render.fps = 30; bpy.ops.import_scene.gltf(filepath=SRC)
arm = [x for x in bpy.data.objects if x.type == 'ARMATURE'][0]; sc = bpy.context.scene
act = [a for a in bpy.data.actions if a.name.lower().startswith('walk')][0]; ad = arm.animation_data or arm.animation_data_create()
for t in list(ad.nla_tracks): ad.nla_tracks.remove(t)
ad.action = act
if hasattr(ad, 'action_slot') and not ad.action_slot: ad.action_slot = act.slots[0]
n0, n1 = [int(round(v)) for v in act.frame_range]; n = n1 - n0; print('##', act.name, n0, n1)
W = arm.matrix_world.copy(); rest = arm.data.bones; pb = arm.pose.bones; at = lambda b: W @ rest[P + b].head_local
toe = at('LeftToeBase') - at('LeftFoot'); left = at('LeftUpLeg') - at('RightUpLeg'); print('## toes point', [round(c, 2) for c in toe], 'left is', [round(c, 2) for c in left])
assert toe.y < 0 and left.x > 0
R = W.to_quaternion(); r0 = {b: R @ rest[P + b].matrix_local.to_quaternion() for b in B}
leg = (at('LeftUpLeg') - at('LeftLeg')).length + (at('LeftLeg') - at('LeftFoot')).length; footz = at('LeftFoot').z
def look(f): sc.frame_set(n0 + f % n); return {b: (W @ pb[P + b].head).copy() for b in B}, {b: ((W @ pb[P + b].matrix).to_quaternion() @ r0[b].inverted()).normalized() for b in B}
F = [look(f) for f in range(n)]
# the left foot leaves where it is furthest behind the hips
back = [(p['LeftFoot'].y - p['Hips'].y) for p, _ in F]; s = max(range(n), key=lambda i: back[i]); lands = min(range(n), key=lambda i: back[i])
print('## left leaves', s, 'lands', (lands - s) % n, 'of', n, 'right leaves', (max(range(n), key=lambda i: F[i][0]['RightFoot'].y - F[i][0]['Hips'].y) - s) % n)
o = bytearray(b'MOC1') + struct.pack('<i', 1) + struct.pack('<12s4i', b'walk', 30, n + 1, 1, len(B))
for a, b in DIR:
    for q in ('Left', 'Right'): d = (at(q + b) - at(q + a)).normalized(); o += struct.pack('<3f', *d)
for f in range(n + 1):
    p, q = F[(s + f) % n]; mid = (p['LeftUpLeg'] + p['RightUpLeg']) / 2
    def nn(v): return ((v.x - mid.x) / leg, (v.y - mid.y) / leg, (v.z - footz) / leg)
    o += struct.pack('<9f', *nn(mid), *nn(p['LeftFoot']), *nn(p['RightFoot']))
    for b in B:
        w = q[b].copy()
        if w.w < 0: w.negate()
        o += struct.pack('<4h', *[int(round(c * 32767)) for c in (w.w, w.x, w.y, w.z)])
open(OUT, 'wb').write(o); print('##', len(o))
