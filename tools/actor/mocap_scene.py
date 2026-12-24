"""The people of the events (core/SceneEvent), afraid, hurt, on the ground, on the phone: Mixamo clips -> assets/jobs/scene.bin (layout: mocap_export.py; origin: between the two feet as they first stand).
The clips themselves are not in the repository. Usage: python3 mocap_scene.py FOLDER OUT.bin"""
import bpy, struct, sys, os
from mathutils import Vector
SRC, OUT = sys.argv[-2:]
# name in the game, file, first, last frame (0: to the end), loop, every how many frames
CLIPS = [('s_fear', 'Terrified', 1, 600, 1, 2), ('s_sad', 'Sad Idle', 1, 0, 1, 2), ('s_down', 'Laying Moaning', 1, 0, 1, 2), ('s_still', 'Receiving Cpr', 1, 0, 1, 3), ('s_cpr', 'Administering Cpr', 1, 0, 1, 2), ('s_hurt', 'Injured Wave Idle', 1, 0, 0, 2), ('s_phone', 'Talking On A Cell Phone', 60, 660, 1, 3), ('s_look', 'Look Around', 1, 0, 1, 2), ('s_over', 'Look Over Shoulder', 1, 0, 0, 2), ('s_salute', 'Salute', 1, 0, 0, 2), ('s_drunk', 'Drunk Idle', 1, 0, 1, 2), ('s_run', 'Running', 1, 0, 1, 1), ('s_type', 'Typing', 1, 480, 1, 3), ('s_point', 'Sitting And Pointing', 1, 0, 0, 2), ('s_up', 'Getting Up', 74, 200, 0, 2)]
P = 'mixamorig:'
B = ['Hips', 'Spine2', 'Neck', 'Head'] + [s + b for b in ('Shoulder', 'Arm', 'ForeArm', 'Hand', 'UpLeg', 'Leg', 'Foot', 'ToeBase') for s in ('Left', 'Right')]
DIR = [('Arm', 'ForeArm'), ('ForeArm', 'Hand'), ('UpLeg', 'Leg'), ('Leg', 'Foot')]
o = bytearray(b'MOC1') + struct.pack('<i', len(CLIPS))
for name, file, a0, a1, loop, step in CLIPS:
    bpy.ops.wm.read_factory_settings(use_empty=True); bpy.ops.import_scene.fbx(filepath=os.path.join(SRC, file + '.fbx'))
    arm = [x for x in bpy.data.objects if x.type == 'ARMATURE'][0]; W = arm.matrix_world; R = W.to_quaternion(); rest = arm.data.bones; pb = arm.pose.bones; sc = bpy.context.scene
    if not a1: a1 = int(round(arm.animation_data.action.frame_range[1]))
    n = (a1 - a0) // step + 1; r0 = {b: R @ rest[P + b].matrix_local.to_quaternion() for b in B}; at = lambda b: W @ rest[P + b].head_local
    leg = (at('LeftUpLeg') - at('LeftLeg')).length + (at('LeftLeg') - at('LeftFoot')).length; footz = at('LeftFoot').z; org = None
    if name == 's_down': sc.frame_set(a0); footz = min((W @ pb[P + b].head).z for b in ('LeftUpLeg', 'RightUpLeg')) - 0.13 * leg      # (this file's skeleton lies a leg's length over its own floor)
    log0 = None; log = []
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
