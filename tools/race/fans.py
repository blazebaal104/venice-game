"""How the public of the great races moves: Mixamo clips (the owner's, in the private repository gtactv-animations; never here) laid on the two skeletons of the town's
crowd by tools/town/moves.py. Writes assets/race/fans.bin, with the same table of bones as assets/town/people.bin (read by render/RaceFans.kt).
Usage: python3 fans.py CLIPS_FOLDER ASSETS [TMP.npz]
fans.bin (deflated, little endian): 'FAN1', i32 joints, frames per skeleton, clips; per clip 12s name, i32 first, frames, loop, f32 seconds; then per skeleton, frame, joint f16 x 8."""
import sys, os, struct, zlib, subprocess, numpy as np
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(HERE, '..', 'town')); sys.path.insert(0, os.path.join(HERE, '..', 'textures'))
import moves as M
# name -> clip, first and last frame (None: all of it), again and again or once, frames over which the end is led into the beginning, how fast
CLIPS = dict(cheer=('Cheering', 0, None, 1, 14, 1.0), clap=('Clapping', 0, None, 1, 12, 1.0), victory=('Victory Idle', 0, None, 1, 14, 1.0), excited=('Excited', 0, None, 1, 14, 1.0),
             happy=('Happy', 0, None, 1, 14, 1.0), waveb=('Waving', 0, None, 1, 12, 1.0),
             point=('Pointing Gesture', 0, None, 1, 14, 1.0), sad=('Disappointed', 0, None, 1, 14, 1.0), dance=('Hip Hop Dancing', 0, 300, 1, 16, 1.0), dance2=('Silly Dancing', 0, 260, 1, 16, 1.0), react=('Reacting', 0, None, 1, 14, 1.0), idle=('Idle', 0, 240, 1, 14, 1.0), look=('Look Around', 0, None, 1, 14, 1.0))
def read(folder, out):
    import bpy; P = 'mixamorig:'; B = M.MIX; o = {'bones': np.array(B)}
    for name in sorted({c[0] for c in CLIPS.values()}):
        bpy.ops.wm.read_factory_settings(use_empty=True); bpy.ops.import_scene.fbx(filepath=os.path.join(folder, name + '.fbx')); arm = [x for x in bpy.data.objects if x.type == 'ARMATURE'][0]; W = arm.matrix_world; rest = arm.data.bones; pb = arm.pose.bones; sc = bpy.context.scene
        a, b = [int(round(v)) for v in arm.animation_data.action.frame_range]; r0 = [(W @ rest[P + n].matrix_local).to_quaternion() for n in B]; q = np.zeros((b - a + 1, len(B), 4), np.float32); p = np.zeros((b - a + 1, len(B), 3), np.float32)
        for f in range(a, b + 1):
            sc.frame_set(f)
            for k, n in enumerate(B): m = W @ pb[P + n].matrix; d = (m.to_quaternion() @ r0[k].inverted()).normalized(); q[f - a, k] = d[:] if f == a or np.dot(d[:], q[f - a - 1, k]) >= 0 else [-c for c in d]; p[f - a, k] = m.translation
        key = name.replace(' ', '_'); o[key + '.q'] = q; o[key + '.p'] = p; o[key + '.rest'] = np.array([(W @ rest[P + n].head_local)[:] for n in B], np.float32); d = p[-1, 0] - p[0, 0]; print('##', name, b - a + 1, 'frames, travel', np.round(d, 2), 'hips', p[:, 0, 2].min().round(2), p[:, 0, 2].max().round(2), 'wander', np.ptp(p[:, 0, :2], axis=0).round(2), flush=True)
    np.savez_compressed(out, **o)
def rests(assets):
    import chr_read; r = {}
    for g, n in (('f', 'rb_f01'), ('m', 'rb_m01')): bb, J, P, C = chr_read.load(f'{assets}/characters/{n}.chr'); jn = [j[0].replace('Bip01 ', '') for j in J]; R = np.array([np.asarray(j[2])[:3, 3] for j in J]); r[g] = np.array([R[jn.index(b)] for b in M.J], float)
    return r
def lay(z, body, c):
    src, a, b, loop, m, slow = c; k = M.Clip(z, src, a, b, body); k.fps *= slow
    # they stand where they stand: what drift the clip has is taken out evenly, the hips' own sway stays
    if loop: d = (k.root[-1, :2] - k.root[0, :2]) * np.linspace(0, 1, k.n)[:, None]; k.root[:, :2] -= d; k.foot[..., :2] -= d[:, None]
    k.root[:, :2] -= k.root[:, :2].mean(0); k.close(m) if loop else None; k = k.resample(); P = k.fk(); low = np.minimum(np.minimum(P[:, 12, 2], P[:, 20, 2]) - body.ankle, np.minimum(P[:, 13, 2], P[:, 21, 2]) - body.rest[13][2])
    # the ground is the lowest the feet go in a while, so that whoever jumps does jump
    n = k.n; w = 12; base = np.array([low[max(0, i - w):i + w + 1].min() for i in range(n)]); s = np.array([base[max(0, i - 6):i + 7].mean() for i in range(n)]); k.root[:, 2] -= np.minimum(s, low); return k
if __name__ == '__main__':
    SRC, ASSETS = sys.argv[1:3]; TMP = sys.argv[3] if len(sys.argv) > 3 else '/tmp/fans.npz'
    if not os.path.exists(TMP): read(SRC, TMP)
    z = np.load(TMP); R = rests(ASSETS); head = b''; rows = [[], []]; at = 0
    for n, c in CLIPS.items():
        for g, s in enumerate('fm'):
            k = lay(z, M.Body(R[s]), c); p = k.fk(); t = p - M.qr(k.q, np.broadcast_to(k.B.rest, p.shape)); rows[g].append(np.concatenate([k.q, t, np.zeros(t.shape[:2] + (1,))], -1).astype('<f2'))
        head += struct.pack('<12s3if', n.encode(), at, k.n, c[3], (k.n - 1) / k.fps); at += k.n; print('##', n, k.n, 'frames', round((k.n - 1) / k.fps, 1), 's')
    d = zlib.compress(b'FAN1' + struct.pack('<3i', M.N, at, len(CLIPS)) + head + b''.join(np.concatenate(r).tobytes() for r in rows), 9); open(f'{ASSETS}/race/fans.bin', 'wb').write(d); print('##', at, 'frames,', len(d), 'bytes')
