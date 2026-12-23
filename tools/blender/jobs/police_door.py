"""The launch's cabin door as a thing of its own: cut out of launch_0..2 and glass (police_boat.py builds it into the after bulkhead), the wall behind it opened,
the rail it hangs from lifted clear of a head.  -> door_0, door_1, doorglass; rewrites the others in place. Run once after police_boat.py export.
Usage: python3 police_door.py [assets/boats/police]"""
import sys, zlib, struct, numpy as np
D = sys.argv[1] if len(sys.argv) > 1 else 'app/src/main/assets/boats/police'
Y0, Y1, Z0, Z1, X = .115, .685, .352, 1.925, -.76
def rd(n): d = zlib.decompress(open(f'{D}/{n}.mesh', 'rb').read()); return np.frombuffer(d[4:], '>f4').reshape(-1, 3, 12).astype('f4').copy()
def wr(n, a): a = np.asarray(a, 'f4').reshape(-1, 12); open(f'{D}/{n}.mesh', 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9)); print(n, len(a) // 3)
def outside(tri):
    """what is left of a triangle once the doorway is taken out of it"""
    out = []; keep = [v for v in tri]
    def clip(poly, ax, at, sg):
        a, b = [], []
        for i in range(len(poly)):
            p, q = poly[i], poly[(i + 1) % len(poly)]; dp = (p[ax] - at) * sg; dq = (q[ax] - at) * sg
            (a if dp >= 0 else b).append(p)
            if dp * dq < 0: m = p + (q - p) * (dp / (dp - dq)); a.append(m); b.append(m)
        return a, b          # (a: on the far side, b: still over the doorway)
    for ax, at, sg in ((1, Y1, 1), (1, Y0, -1), (2, Z1, 1), (2, Z0, -1)):
        a, keep = clip(keep, ax, at, sg)
        if len(a) > 2: out += [(a[0], a[i], a[i + 1]) for i in range(1, len(a) - 1)]
        if len(keep) < 3: break
    return out
def cut(n):
    a = rd(n); p = a[:, :, :3]; lo, hi = p.min(1), p.max(1); wall = (lo[:, 0] > -.90) & (hi[:, 0] < -.70)
    leaf = wall & (lo[:, 1] > .098) & (hi[:, 1] < .702) & (lo[:, 2] > .33)
    knob = wall & (lo[:, 1] > .08) & (hi[:, 1] < .12) & (lo[:, 2] > .90) & (hi[:, 2] < 1.14) & (hi[:, 0] < -.795)
    rail = wall & ~leaf & (lo[:, 1] > -.36) & (hi[:, 1] < .80) & (lo[:, 2] > 1.725) & (hi[:, 2] < 1.765) & (hi[:, 0] < -.79)
    a[rail, :, 2] += .15; k = a[knob].copy(); k[:, :, 1] += .055
    # the same handle inside, at the other edge: pulled across, it never meets the wall the leaf slides behind
    inner = k.copy(); inner[:, :, 0] = 2 * (X - .0175) - inner[:, :, 0]; inner[:, :, 3] *= -1; inner[:, :, 1] += .49; inner = inner[:, ::-1]; print(n, 'leaf', leaf.sum(), 'knob', knob.sum(), 'rail', rail.sum())
    door = np.concatenate([a[leaf], k, inner]); rest = a[~leaf & ~knob]; p = rest[:, :, :3]; lo, hi = p.min(1), p.max(1)
    thru = (lo[:, 0] > -.90) & (hi[:, 0] < -.70) & (hi[:, 1] > Y0 + .01) & (lo[:, 1] < Y1 - .01) & (hi[:, 2] > Z0 + .01) & (lo[:, 2] < Z1 - .01) & (hi[:, 2] - lo[:, 2] > .045)
    new = [t for tri in rest[thru] for t in outside(tri)]; print('   cut', thru.sum(), '->', len(new))
    return door, np.concatenate([rest[~thru], np.array(new, 'f4').reshape(-1, 3, 12)])
if __name__ == '__main__':
    for l in (0, 1, 2):
        d, r = cut(f'launch_{l}'); wr(f'launch_{l}', r)
        if l < 2: wr(f'door_{l}', d)
    g = rd('glass'); p = g[:, :, :3]; m = (p[:, :, 0].min(1) > -.90) & (p[:, :, 0].max(1) < -.70) & (p[:, :, 1].min(1) > .098) & (p[:, :, 1].max(1) < .702); wr('doorglass', g[m]); wr('glass', g[~m])
