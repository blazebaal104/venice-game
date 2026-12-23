"""How everybody stands, bends, crouches and holds something: Mixamo clips -> assets/jobs/people.bin (layout: mocap_export.py; origin: between the two feet as they first stand).
The clips themselves are not in the repository. Usage: python3 mocap_people.py FOLDER OUT.bin"""
import bpy, struct, sys, os
from mathutils import Vector
SRC, OUT = sys.argv[-2:]
# name in the game, file, first, last frame (0: to the end), loop, every how many frames
CLIPS = [('stand', 'Idle', 1, 0, 1, 2), ('bend', 'Picking Up', 1, 75, 0, 1), ('text', 'Texting While Standing', 90, 590, 1, 2), ('kneeling', 'Kneeling Down', 1, 0, 0, 1), ('rising', 'Standing', 1, 0, 0, 1)]
P = 'mixamorig:'
B = ['Hips', 'Spine2', 'Neck', 'Head'] + [s + b for b in ('Shoulder', 'Arm', 'ForeArm', 'Hand', 'UpLeg', 'Leg', 'Foot', 'ToeBase') for s in ('Left', 'Right')]
DIR = [('Arm', 'ForeArm'), ('ForeArm', 'Hand'), ('UpLeg', 'Leg'), ('Leg', 'Foot')]
o = bytearray(b'MOC1') + struct.pack('<i', len(CLIPS))
for name, file, a0, a1, loop, step in CLIPS:
    bpy.ops.wm.read_factory_settings(use_empty=True); bpy.ops.import_scene.fbx(filepath=os.path.join(SRC, file + '.fbx'))
    arm = [x for x in bpy.data.objects if x.type == 'ARMATURE'][0]; W = arm.matrix_world; R = W.to_quaternion(); rest = arm.data.bones; pb = arm.pose.bones; sc = bpy.context.scene
    if not a1: a1 = int(round(arm.animation_data.action.frame_range[1]))
    n = (a1 - a0) // step + 1; r0 = {b: R @ rest[P + b].matrix_local.to_quaternion() for b in B}; at = lambda b: W @ rest[P + b].head_local
    leg = (at('LeftUpLeg') - at('LeftLeg')).length + (at('LeftLeg') - at('LeftFoot')).length; footz = at('LeftFoot').z; org = None; log = []
    o += struct.pack('<12s4i', name.encode(), 30 // step, n, loop, len(B))
    for a, b in DIR:
        for s in ('Left', 'Right'): d = (at(s + b) - at(s + a)).normalized(); o += struct.pack('<3f', *d)
    for i in range(n):
        sc.frame_set(a0 + i * step); p = lambda b: W @ pb[P + b].head; mid = (p('LeftUpLeg') + p('RightUpLeg')) / 2
        if org is None: m = (p('LeftFoot') + p('RightFoot')) / 2; org = Vector((m.x, m.y, 0))
        def nn(v): v = v - org; return (v.x / leg, v.y / leg, (v.z - footz) / leg)
        o += struct.pack('<9f', *nn(mid), *nn(p('LeftFoot')), *nn(p('RightFoot')))
        log.append((round(nn(mid)[2], 2), [round(c, 2) for c in nn(p('LeftHand'))], [round(c, 2) for c in nn(p('RightHand'))]))
        for b in B:
            q = ((W @ pb[P + b].matrix).to_quaternion() @ r0[b].inverted()).normalized()
            if q.w < 0: q.negate()
            o += struct.pack('<4h', *[int(round(c * 32767)) for c in (q.w, q.x, q.y, q.z)])
    print('##', name, n, 'leg %.3f' % leg, *log[::max(1, n // 12)], sep='\n   ')
open(OUT, 'wb').write(o); print('##', len(o))
