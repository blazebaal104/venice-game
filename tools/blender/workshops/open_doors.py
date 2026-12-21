"""Clear the water door of each exported exterior (assets/landmarks/ws_<id>.mesh): nothing may stand across the opening.
Two things did: zfight.fix_all merged the front faces of the two quays either side of the basin (x_concrete, z -0.05..0.95)
into one face across the whole door - a 1 m concrete kerb in front of the shutter - and the Mercato's brick base course
ran right across its door. Both become faces either side of the opening only. Idempotent; numpy only, no Blender:
  python3 open_doors.py app/src/main/assets/landmarks"""
import sys, os, zlib, struct
import numpy as np

DOOR_HW = {'colombuola': 3.9, 'mercato': 3.9, 'darsena27': 3.3, 'squero': 3.9, 'corse': 3.7}
D0 = -11.0

def quad(x, y0, y1, z0, z1, like):
    """two triangles facing -x (out of the door) at x, from y0 to y1 and z0 to z1, the attributes of [like]"""
    v = np.repeat(like[None, :], 6, 0).copy()
    pts = [(y0, z0), (y1, z1), (y1, z0), (y0, z0), (y0, z1), (y1, z1)]
    for i, (y, z) in enumerate(pts): v[i, 0:3] = (x, y, z)
    v[:, 3:6] = (-1.0, 0.0, 0.0)
    return v

def fix(path, hw):
    b = zlib.decompress(open(path, 'rb').read()); n = struct.unpack('>i', b[:4])[0]
    a = np.frombuffer(b[4:], '>f4').reshape(n, 12).astype(np.float32); t = a.reshape(-1, 3, 12)
    xs = t[:, :, 0]; ys = t[:, :, 1]; zs = t[:, :, 2]; code = t[:, 0, 8]
    flat = (xs.max(1) - xs.min(1) < 0.01) & (xs.mean(1) > D0 - 0.07) & (xs.mean(1) < D0 + 0.01)
    crosses = (ys.min(1) < -0.5) & (ys.max(1) > 0.5)          # a face spanning the opening's middle
    low = (zs.min(1) > -0.2) & (zs.max(1) < 1.85)
    bad = flat & crosses & low & ((np.abs(code - 10.0) < 0.01) | (np.abs(code - 11.0) < 0.01))
    if not bad.any(): print(os.path.basename(path), 'door already clear'); return
    add = []
    for c in sorted(set(np.round(code[bad], 2))):
        sel = t[bad & (np.abs(code - c) < 0.01)]
        Y = float(np.abs(sel[:, :, 1]).max()); z0 = float(sel[:, :, 2].min()); z1 = float(sel[:, :, 2].max())
        x = float(sel[:, :, 0].min()); like = sel[0, 0]
        # the quays inside start 1 m in from the door's edge; the base course runs to the door's frame
        y_in = hw - 1.0 if c == 10.0 else hw + 0.35
        for sy in (-1, 1): add.append(quad(x, sy * y_in, sy * Y, z0, z1, like) if sy > 0 else quad(x, -Y, -y_in, z0, z1, like))
    keep = t[~bad].reshape(-1, 12)
    out = np.concatenate([keep] + add).astype('>f4')
    open(path, 'wb').write(zlib.compress(struct.pack('>i', len(out)) + out.tobytes(), 9))
    print(os.path.basename(path), 'removed', int(bad.sum()), 'triangles across the door, added', sum(len(q) for q in add) // 3)

if __name__ == '__main__':
    d = sys.argv[-1]
    for nm, hw in DOOR_HW.items(): fix(os.path.join(d, f'ws_{nm}.mesh'), hw)
