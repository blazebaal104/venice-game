"""Mixamo clips -> assets/jobs/police/fight.bin: everything a body does in a shootout on the water (core/Fighter), same layout as mocap_export.py,
which also says why the clips themselves aren't here (private repository gtactv-animations, INDEX.md). Usage: python3 mocap_fight.py FOLDER_WITH_FBX OUT.bin"""
import bpy, struct, sys, os
from mathutils import Vector
SRC, OUT = sys.argv[-2], sys.argv[-1]
# name, file, first, last frame (0: the end), every n-th frame, loop, keep the root in place (a walk's travel taken out); + 2: the floor is where the lowest foot of the whole clip is (it goes down from where it starts); + 4: what it climbs is taken out too, evenly
C = [('f_pstand', 'Pistol Idle', 1, 0, 3, 1, 0), ('f_pdown', 'Pistol Stand To Kneel', 1, 0, 1, 0, 0), ('f_pkneel', 'Pistol Kneeling Idle', 1, 0, 3, 1, 0), ('f_pup', 'Pistol Kneel To Stand', 1, 0, 1, 0, 0),
     ('f_psit', 'Aim Pistol', 60, 0, 2, 0, 0), ('f_pshoot', 'Shooting Pistol', 1, 0, 2, 0, 0), ('f_pone', 'Shooting Gun', 1, 0, 2, 0, 0),
     ('f_draw', 'Drawing Gun', 1, 0, 2, 0, 0), ('f_holster', 'Pistol Aim', 60, 0, 2, 0, 0), ('f_preload', 'Gun Reload While Walking', 1, 0, 2, 0, 1),
     ('f_raim', 'Rifle Aiming Idle', 1, 0, 3, 1, 0), ('f_rfire', 'Firing Rifle', 1, 0, 1, 1, 0), ('f_rreload', 'Reloading', 1, 0, 2, 0, 0), ('f_rlow', 'Rifle Aim To Down', 1, 0, 2, 0, 0), ('f_rup', 'Rifle Down To Aim', 1, 0, 1, 0, 0),
     ('f_rkneel', 'Idle Crouching Aiming', 1, 0, 3, 1, 0), ('f_rkload', 'Reload', 1, 0, 2, 0, 0),
     ('f_hit', 'Hit Reaction', 1, 0, 2, 0, 0), ('f_hit2', 'Reaction', 1, 0, 2, 0, 0), ('f_dieback', 'Dying Backwards', 1, 0, 2, 0, 0), ('f_die', 'Dying', 1, 0, 2, 0, 0), ('f_blown', 'Falling Back Death', 1, 0, 2, 0, 0),
     ('f_overbrd', 'Falling Into Pool', 1, 0, 2, 0, 2), ('f_moan', 'Laying Moaning', 1, 0, 3, 1, 0), ('f_getup', 'Getting Up', 60, 200, 2, 0, 0), ('f_cpr', 'Administering Cpr', 1, 0, 3, 1, 0), ('f_help', 'Kneeling Inspecting', 1, 0, 3, 1, 0),
     ('f_kneel', 'Kneeling Down', 1, 0, 2, 0, 0), ('f_rise', 'Standing', 1, 0, 2, 0, 0),
     ('f_drive', 'Driving', 1, 0, 3, 1, 0), ('f_sit', 'Sitting Idle', 1, 0, 3, 1, 0), ('f_sitdown', 'Stand To Sit', 1, 0, 2, 0, 0), ('f_situp', 'Sit To Stand', 1, 0, 2, 0, 0), ('f_point', 'Sitting And Pointing', 1, 0, 2, 0, 0),
     ('f_cover', 'Cover Idle', 1, 0, 3, 1, 0), ('f_peek', 'Gunplay', 1, 0, 2, 0, 0), ('f_hands', 'Blocking Attack', 1, 0, 1, 0, 0), ('f_drop', 'Disarmed', 1, 0, 2, 0, 0),
     ('f_terror', 'Terrified', 30, 330, 3, 1, 0), ('f_scared', 'Scared', 1, 150, 2, 0, 0), ('f_throw', 'Throw', 1, 0, 2, 0, 0), ('f_radio', 'Talking On A Cell Phone', 90, 480, 4, 1, 0), ('f_wave', 'Injured Wave Idle', 1, 0, 2, 0, 0),
     ('f_walk', 'Standard Walk', 1, 0, 1, 1, 1), ('f_back', 'Walking Backwards', 1, 0, 1, 1, 1), ('f_run', 'Running', 1, 0, 1, 1, 1), ('f_limp', 'Injured Walk', 1, 0, 1, 1, 1),
     # from boat to boat, out of the water, and up again
     ('f_leap', 'Standing Jump Running', 1, 0, 1, 0, 1), ('f_climb', 'Braced Hang To Crouch', 1, 0, 1, 0, 5), ('f_up', 'Ascending Stairs', 1, 0, 1, 0, 5), ('f_down', 'Descending Stairs', 1, 0, 1, 0, 3), ('f_cstand', 'Crouch To Stand', 1, 0, 2, 0, 0), ('f_tread', 'Treading Water', 1, 0, 2, 1, 0)]
P = 'mixamorig:'
B = ['Hips', 'Spine2', 'Neck', 'Head'] + [s + b for b in ('Shoulder', 'Arm', 'ForeArm', 'Hand', 'UpLeg', 'Leg', 'Foot', 'ToeBase') for s in ('Left', 'Right')]
DIR = [('Arm', 'ForeArm'), ('ForeArm', 'Hand'), ('UpLeg', 'Leg'), ('Leg', 'Foot')]
o = bytearray(b'MOC1'); o += struct.pack('<i', len(C)); told = {}
for name, file, a0, a1, step, loop, still in C:
    bpy.ops.wm.read_factory_settings(use_empty=True); bpy.ops.import_scene.fbx(filepath=os.path.join(SRC, file + '.fbx'))
    arm = [x for x in bpy.data.objects if x.type == 'ARMATURE'][0]; W = arm.matrix_world; R = W.to_quaternion(); rest = arm.data.bones; pb = arm.pose.bones; sc = bpy.context.scene
    e = int(round(arm.animation_data.action.frame_range[1])); a1 = min(a1 or e, e); a1 = a0 + (a1 - a0) // step * step; fr = list(range(a0, a1 + 1, step))
    r0 = {b: R @ rest[P + b].matrix_local.to_quaternion() for b in B}; at = lambda b: W @ rest[P + b].head_local
    leg = ((at('LeftUpLeg') - at('LeftLeg')).length + (at('LeftLeg') - at('LeftFoot')).length); footz = at('LeftFoot').z
    o += struct.pack('<12s4i', name.encode(), 30 // step, len(fr), loop, len(B))
    for a, b in DIR:
        for s in ('Left', 'Right'): d = (at(s + b) - at(s + a)).normalized(); o += struct.pack('<3f', *d)
    p = lambda b: W @ pb[P + b].head
    def mid(f): sc.frame_set(f); return (p('LeftUpLeg') + p('RightUpLeg')) / 2
    m0, m1 = mid(fr[0]), mid(fr[-1]); lo = 9e9; hands = []; base = footz
    if still & 2:
        base = 9e9
        for f in fr: sc.frame_set(f); base = min(base, p('LeftFoot').z, p('RightFoot').z)
    for i, f in enumerate(fr):
        m = mid(f).copy(); u = i / max(1, len(fr) - 1); org = Vector((m0.x + (m1.x - m0.x) * u, m0.y + (m1.y - m0.y) * u, 0)) if still & 1 else Vector((m0.x, m0.y, 0))
        n = lambda v: ((v.x - org.x) / leg, (v.y - org.y) / leg, (v.z - base - ((m1.z - m0.z) * u if still & 4 else 0)) / leg)
        o += struct.pack('<9f', *n(m), *n(p('LeftFoot')), *n(p('RightFoot'))); lo = min(lo, p('LeftFoot').z, p('RightFoot').z)
        if i in (0, len(fr) // 2, len(fr) - 1): hands.append(tuple(round(c, 2) for h in ('LeftHand', 'RightHand') for c in (-(p(h).y - org.y), p(h).z)))
        for b in B:
            q = (W @ pb[P + b].matrix).to_quaternion() @ r0[b].inverted(); q.normalize()
            if q.w < 0: q.negate()
            o += struct.pack('<4h', *[int(round(c * 32767)) for c in (q.w, q.x, q.y, q.z)])
    print('##', name, '%.2fs' % ((len(fr) - 1) * step / 30), 'travel %.2f %.2f' % (-(m1.y - m0.y), m1.z - m0.z), 'lowest foot %.2f' % lo, 'hands (forward, up; left right):', hands)
os.makedirs(os.path.dirname(OUT), exist_ok=True); open(OUT, 'wb').write(o); print('##', len(o))
