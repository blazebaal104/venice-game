"""Stop the floors of the workshop halls flickering (assets/workshop/<id>_core.mesh + _detail.mesh). The hall's decks,
the quays' timber copings, the stone edge strips and the props' pads were exported in the same plane (z 0.95, or a few
mm apart) and the game draws them with culling off: two faces in one plane fight for every pixel and the edge of the
basin shimmered black and white as the camera moved. Every up-facing horizontal face is grouped by height (chains of faces
less than MIN_GAP apart); in each group the biggest layer stays and every face of a smaller layer that overlaps a lower one is lifted, one
layer above the other, MIN_GAP apart. Core and detail are done together (the better tiers draw both). Idempotent.
  python3 unfight_floors.py app/src/main/assets/workshop"""
import sys, os, zlib, struct
import numpy as np

NEAR = 0.008; MIN_GAP = 0.013

def rd(p):
    b = zlib.decompress(open(p, 'rb').read()); n = struct.unpack('>i', b[:4])[0]
    return np.frombuffer(b[4:], '>f4').reshape(n, -1).astype(np.float32)

def wr(p, a):
    a = a.astype('>f4'); open(p, 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.tobytes(), 9))

def fix(core, det):
    a = np.concatenate([core, det]); s = a.shape[1]
    t = a.reshape(-1, 3, s); p = t[:, :, :3]
    up = (t[:, 0, 5] > 0.9) & (p[:, :, 2].max(1) - p[:, :, 2].min(1) < 0.002)
    z = p[:, :, 2].mean(1); code = np.round(t[:, 0, 8], 2)
    lo = p[:, :, :2].min(1); hi = p[:, :, :2].max(1)
    u = p[:, 1, :2] - p[:, 0, :2]; v = p[:, 2, :2] - p[:, 0, :2]; area = 0.5 * np.abs(u[:, 0] * v[:, 1] - u[:, 1] * v[:, 0])
    idx = np.where(up)[0]; idx = idx[np.argsort(z[idx])]
    moved = 0; i = 0
    while i < len(idx):
        j = i
        # chained: faces closer than MIN_GAP to the next one down are one group (so a lifted layer never lands on another)
        while j + 1 < len(idx) and z[idx[j + 1]] - z[idx[j]] < MIN_GAP - 0.001: j += 1
        g = idx[i:j + 1]; i = j + 1
        layers = {}
        for k in g: layers.setdefault((code[k], round(float(z[k]), 3)), []).append(k)
        if len(layers) < 2: continue
        # lowest first (at one height, the biggest first): each face of a layer goes MIN_GAP above the highest face
        # already placed that it overlaps, never lower than it was
        order = sorted(layers.values(), key=lambda L: (round(float(z[L].min()), 3), -area[L].sum()))
        placed = list(order[0])
        for L in order[1:]:
            L = np.array(L); P = np.array(placed)
            ov = ((lo[L, None, 0] < hi[None, P, 0] - 0.001) & (hi[L, None, 0] > lo[None, P, 0] + 0.001) &
                  (lo[L, None, 1] < hi[None, P, 1] - 0.001) & (hi[L, None, 1] > lo[None, P, 1] + 0.001))
            zp = np.where(ov, z[P][None, :], -1e9).max(1)
            want = np.maximum(z[L], np.where(zp > -1e8, zp + MIN_GAP, z[L]))
            # a whole layer moves together (one lift for all its overlapping faces, so it stays flat)
            if (want > z[L] + 1e-4).any():
                new = float(want.max())
                for k in L: t[k, :, 2] += (new - z[k]); z[k] = new
                moved += len(L)
            placed += list(L)
    out = t.reshape(-1, s)
    return out[:len(core)], out[len(core):], moved

if __name__ == '__main__':
    d = sys.argv[-1]
    for site in ('colombuola', 'mercato', 'darsena27', 'squero', 'corse'):
        pc = os.path.join(d, f'{site}_core.mesh'); pd = os.path.join(d, f'{site}_detail.mesh')
        c0, d0 = rd(pc), rd(pd); c, de = c0, d0; total = 0
        for _ in range(8):                  # a lift can land a layer in the group above: again until nothing fights
            c, de, n = fix(c, de); total += n
            if n == 0: break
        if total: wr(pc, c); wr(pd, de)
        dz = np.concatenate([c[:, 2] - c0[:, 2], de[:, 2] - d0[:, 2]])
        print(site, 'lifted', total, 'floor faces off the plane they shared; passes left fighting:', n, '; highest lift %.3f m' % dz.max())
