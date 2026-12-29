"""The Mixamo clips the people of the quays move with, read once: FOLDER of .fbx -> OUT.npz (not in the repository, the clips are the owner's; only what tools/town/crowd.py makes of them is).
Per clip: q (frames, bones, 4: wxyz, how far each bone is turned from the rest pose, in the person's space: x to their left, y backwards, z up), hip and feet (metres), rest directions of the limbs.
Usage: python3 clips.py FOLDER OUT.npz"""
import bpy, sys, os, numpy as np
SRC, OUT = sys.argv[-2:]
CLIPS = ['Standard Walk', 'Holding Walk', 'Running', 'Ascending Stairs', 'Descending Stairs', 'Start Walking', 'Female Start Walking', 'Female Stop Walking', 'Left Turn', 'Right Turn', 'Idle', 'Bored', 'Look Around', 'Talking', 'Standing Arguing', 'Talking On A Cell Phone',
         'Texting While Standing', 'Waving Gesture', 'Thinking', 'Shrugging', 'Acknowledging', 'Head Gesture', 'Thankful', 'Holding Idle', 'Picking Up', 'Putting Down', 'Stand To Sit', 'Sit To Stand', 'Sitting Idle', 'Sitting', 'Sitting And Pointing', 'Look Over Shoulder', 'Kneeling Inspecting', 'Dismissing Gesture', 'Carrying', 'Digging', 'Drinking', 'Female Walk', 'Old Man Walk', 'Pushing', 'Sitting Drinking', 'Clapping', 'Pointing Gesture', 'Leaning']
P = 'mixamorig:'
B = ['Hips', 'Spine', 'Spine1', 'Spine2', 'Neck', 'Head'] + [s + b for s in ('Left', 'Right') for b in ('Shoulder', 'Arm', 'ForeArm', 'Hand', 'UpLeg', 'Leg', 'Foot', 'ToeBase')]
out = {'bones': np.array(B)}
for name in CLIPS:
    bpy.ops.wm.read_factory_settings(use_empty=True); bpy.ops.import_scene.fbx(filepath=os.path.join(SRC, name + '.fbx'))
    arm = [x for x in bpy.data.objects if x.type == 'ARMATURE'][0]; W = arm.matrix_world; rest = arm.data.bones; pb = arm.pose.bones; sc = bpy.context.scene
    a, b = [int(round(v)) for v in arm.animation_data.action.frame_range]; r0 = [(W @ rest[P + n].matrix_local).to_quaternion() for n in B]
    q = np.zeros((b - a + 1, len(B), 4), np.float32); p = np.zeros((b - a + 1, len(B), 3), np.float32)
    for f in range(a, b + 1):
        sc.frame_set(f)
        for k, n in enumerate(B):
            m = W @ pb[P + n].matrix; d = (m.to_quaternion() @ r0[k].inverted()).normalized(); q[f - a, k] = d[:] if f == a or np.dot(d[:], q[f - a - 1, k]) >= 0 else [-c for c in d]; p[f - a, k] = m.translation
    key = name.replace(' ', '_'); out[key + '.q'] = q; out[key + '.p'] = p; out[key + '.rest'] = np.array([(W @ rest[P + n].head_local)[:] for n in B], np.float32)
    d = p[-1, 0] - p[0, 0]; print('##', name, b - a + 1, 'frames, hips travel', np.round(d, 2), 'hip z', p[:, 0, 2].min().round(2), p[:, 0, 2].max().round(2), 'rest', out[key + '.rest'][0].round(2), flush=True)
np.savez_compressed(OUT, **out)
