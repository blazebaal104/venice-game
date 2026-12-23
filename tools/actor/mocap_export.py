"""Mixamo clips -> the game's own pose data (tools/actor/mocap_export.py). The clips themselves are not in the repo: Adobe
lets a game contain them, not hand them on as files. Usage: python3 mocap_export.py FOLDER_WITH_FBX OUT.bin"""
import bpy, struct, sys, os
from mathutils import Vector
SRC, OUT = sys.argv[-2], sys.argv[-1]
CLIPS = [('kneel', 'Kneeling Down', 22, 62, 0), ('rise', 'Standing', 1, 46, 0), ('cpr', 'Administering Cpr', 25, 47, 1)]
# the people the police stop, and whoever is pulled out of the water: `... police FOLDER OUT.bin`. name, file, first, last frame, loop
POLICE = [('bored', 'Bored', 1, 0, 1), ('shrug', 'Shrugging', 1, 0, 0), ('drunk', 'Drunk Idle', 1, 0, 1), ('pockets', 'Searching Pockets', 1, 77, 0),
          ('ask', 'Talking', 1, 0, 0), ('argue', 'Standing Arguing', 60, 240, 0), ('argue2', 'Standing Arguing', 400, 560, 0), ('angry', 'Angry Gesture', 1, 0, 0), ('dismiss', 'Dismissing Gesture', 1, 0, 0), ('nod', 'Acknowledging', 1, 0, 0), ('no', 'Head Gesture', 1, 0, 0), ('think', 'Thinking', 1, 0, 0),
          ('thanks', 'Thankful', 1, 0, 0), ('reject', 'Rejected', 1, 0, 0), ('wave', 'Waving Gesture', 1, 0, 0), ('idle', 'Idle', 1, 0, 1), ('sit', 'Sitting Idle', 1, 0, 1), ('sitwait', 'Sitting', 1, 0, 1), ('tread', 'Treading Water', 1, 0, 1)]
# the armed chase: how they stand with a pistol, go down on one knee, and give up
POLICE += [('a_stand', 'Pistol Idle', 1, 0, 1), ('a_down', 'Pistol Stand To Kneel', 1, 0, 0), ('a_kneel', 'Pistol Kneeling Idle', 1, 0, 1), ('a_disarm', 'Disarmed', 1, 0, 0)]
POL = 'police' in sys.argv
if POL: CLIPS = [c for c in POLICE if os.path.exists(os.path.join(SRC, c[1] + '.fbx'))]
STEP = 2 if POL else 1      # 15 poses a second are plenty for people who stand and talk
P = 'mixamorig:'
B = ['Hips', 'Spine2', 'Neck', 'Head'] + [s + b for b in ('Shoulder', 'Arm', 'ForeArm', 'Hand', 'UpLeg', 'Leg', 'Foot', 'ToeBase') for s in ('Left', 'Right')]
DIR = [('Arm', 'ForeArm'), ('ForeArm', 'Hand'), ('UpLeg', 'Leg'), ('Leg', 'Foot')]
o = bytearray(b'MOC1'); o += struct.pack('<i', len(CLIPS))
for name, file, a0, a1, loop in CLIPS:
    bpy.ops.wm.read_factory_settings(use_empty=True); bpy.ops.import_scene.fbx(filepath=os.path.join(SRC, file + '.fbx'))
    arm = [x for x in bpy.data.objects if x.type == 'ARMATURE'][0]; W = arm.matrix_world; R = W.to_quaternion(); rest = arm.data.bones; pb = arm.pose.bones; sc = bpy.context.scene
    if not a1: a1 = int(round(arm.animation_data.action.frame_range[1]))
    if STEP > 1: a1 = a0 + (a1 - a0) // STEP * STEP
    r0 = {b: R @ rest[P + b].matrix_local.to_quaternion() for b in B}; at = lambda b: W @ rest[P + b].head_local
    leg = ((at('LeftUpLeg') - at('LeftLeg')).length + (at('LeftLeg') - at('LeftFoot')).length); footz = at('LeftFoot').z
    o += struct.pack('<12s4i', name.encode(), 30 // STEP, (a1 - a0) // STEP + 1, loop, len(B))
    for a, b in DIR:
        for s in ('Left', 'Right'): d = (at(s + b) - at(s + a)).normalized(); o += struct.pack('<3f', *d)
    # (the heart massage: about its own hips)
    org = None; log = []
    for f in range(a0, a1 + 1, STEP):
        sc.frame_set(f); p = lambda b: W @ pb[P + b].head
        mid = (p('LeftUpLeg') + p('RightUpLeg')) / 2
        if org is None: org = Vector((mid.x, mid.y, 0)) if name == 'cpr' or POL else Vector(); print('##', name, 'root', [round(c, 3) for c in org])
        def n(v): v = v - org; return (v.x / leg, v.y / leg, (v.z - footz) / leg)
        hip = n(mid); o += struct.pack('<9f', *hip, *n(p('LeftFoot')), *n(p('RightFoot'))); log.append(round(hip[2] * leg + footz, 2))
        for b in B:
            q = (W @ pb[P + b].matrix).to_quaternion() @ r0[b].inverted(); q.normalize()
            if q.w < 0: q.negate()
            o += struct.pack('<4h', *[int(round(c * 32767)) for c in (q.w, q.x, q.y, q.z)])
    print('##', name, 'leg %.3f foot %.3f' % (leg, footz), log[::3])
open(OUT, 'wb').write(o); print('##', len(o))
