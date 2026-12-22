"""Mixamo clips -> assets/jobs/police/mocap.bin, the officer's own (see mocap_export.py for the layout and why the clips themselves aren't here).
These are "in place": the hips stay over the root at standing height and core/Swim moves the root; how the hips went in the recording is printed, for its key times.
Usage: python3 mocap_police.py FOLDER_WITH_FBX OUT.bin"""
import bpy, struct, sys, os
from mathutils import Vector
SRC, OUT = sys.argv[-2], sys.argv[-1]
CLIPS = [('w_fall', 'Falling Into Pool', 17, 76, 0), ('w_tread', 'Treading Water', 1, 91, 1), ('w_swim', 'Swimming', 1, 63, 1), ('w_edge', 'Swimming To Edge', 56, 140, 0), ('w_climb', 'Braced Hang To Crouch', 8, 35, 0)]
P = 'mixamorig:'
B = ['Hips', 'Spine2', 'Neck', 'Head'] + [s + b for b in ('Shoulder', 'Arm', 'ForeArm', 'Hand', 'UpLeg', 'Leg', 'Foot', 'ToeBase') for s in ('Left', 'Right')]
DIR = [('Arm', 'ForeArm'), ('ForeArm', 'Hand'), ('UpLeg', 'Leg'), ('Leg', 'Foot')]
o = bytearray(b'MOC1'); o += struct.pack('<i', len(CLIPS))
for name, file, a0, a1, loop in CLIPS:
    bpy.ops.wm.read_factory_settings(use_empty=True); bpy.ops.import_scene.fbx(filepath=os.path.join(SRC, file + '.fbx'))
    arm = [x for x in bpy.data.objects if x.type == 'ARMATURE'][0]; W = arm.matrix_world; R = W.to_quaternion(); rest = arm.data.bones; pb = arm.pose.bones; sc = bpy.context.scene
    r0 = {b: R @ rest[P + b].matrix_local.to_quaternion() for b in B}; at = lambda b: W @ rest[P + b].head_local
    leg = ((at('LeftUpLeg') - at('LeftLeg')).length + (at('LeftLeg') - at('LeftFoot')).length)
    o += struct.pack('<12s4i', name.encode(), 30, a1 - a0 + 1, loop, len(B))
    for a, b in DIR:
        for s in ('Left', 'Right'): d = (at(s + b) - at(s + a)).normalized(); o += struct.pack('<3f', *d)
    log = []
    for f in range(a0, a1 + 1):
        sc.frame_set(f); p = lambda b: W @ pb[P + b].head; mid = (p('LeftUpLeg') + p('RightUpLeg')) / 2; log.append((round(-mid.y, 2), round(mid.z, 2)))
        def n(v): v = v - mid; return (v.x / leg, v.y / leg, v.z / leg + 1.0)
        o += struct.pack('<9f', 0, 0, 1.0, *n(p('LeftFoot')), *n(p('RightFoot')))
        for b in B:
            q = (W @ pb[P + b].matrix).to_quaternion() @ r0[b].inverted(); q.normalize()
            if q.w < 0: q.negate()
            o += struct.pack('<4h', *[int(round(c * 32767)) for c in (q.w, q.x, q.y, q.z)])
    print('##', name, 'leg %.3f' % leg, 'hips forward, up:', log[::3])
os.makedirs(os.path.dirname(OUT), exist_ok=True); open(OUT, 'wb').write(o); print('##', len(o))
