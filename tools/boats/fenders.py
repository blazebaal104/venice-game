"""The fenders, tied on: a rope that comes up over the rail and ends on a cleat (it used to stand 30 cm up in the air, held by nothing), and the taxi's
fenders and mooring lines on the hull it has now (they were still where an older, wider one had its sides).
Rewrites parts/fender_{w,b}.mesh and the taxi's lines of catalog.txt.  python3 tools/boats/fenders.py"""
import os, re, struct, zlib, math
import numpy as np
B = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../app/src/main/assets/boats')
ROPE = (-1.05, .80, .79, .74); STEEL = (-1.75, .55, .56, .58)
# (0, 0, 0) is just under the rail's top and a fender's thickness outside it; -y is inboard
PATH = [(0, 0, -.08), (0, 0, -.02), (0, -.02, .012), (0, -.06, .030), (0, -.12, .034), (0, -.185, .030)]; R = .008
# x, the rail's edge and its top there, read off hull_taxi: the fender's place is worked out from them
TAXI = [(-2.55, 1.25, .83, 0.), (0., 1.27, .88, 0.), (1.6, 1.05, .91, -.18)]
LINES = ['line_1.6_0.3@3.830,0.300,1.005,0,0', 'line_1.2_0.55@-4.590,1.020,0.825,0,0']

def load(p):
    d = zlib.decompress(open(p, 'rb').read()); n = struct.unpack('>i', d[:4])[0]; return np.frombuffer(d[4:], '>f4', n * 12).reshape(n, 12).astype(float)
def tube(path, r, mat, k=6):
    P = np.array(path, float); rings = []
    for i, p in enumerate(P):
        t = P[min(i + 1, len(P) - 1)] - P[max(i - 1, 0)]; t /= np.linalg.norm(t); u = np.array([1., 0, 0]); v = np.cross(t, u)
        rings.append([(p + (u * math.cos(a) + v * math.sin(a)) * r, u * math.cos(a) + v * math.sin(a)) for a in np.arange(k) * 2 * math.pi / k])
    o = []
    for a, b in zip(rings, rings[1:]):
        for j in range(k):
            q = [a[j], a[(j + 1) % k], b[(j + 1) % k], b[j]]
            for i in (0, 1, 2, 0, 2, 3): o.append((*q[i][0], *q[i][1], -7., .8, *mat[:1], *mat[1:]))
    return o
def box(c, h, mat):
    o = []
    for ax in range(3):
        for s in (1, -1):
            n = np.zeros(3); n[ax] = s; u = np.roll(np.eye(3)[ax], 1); v = np.cross(n, u); q = [np.array(c) + (n + a * u + b * v) * h for a, b in ((-1, -1), (1, -1), (1, 1), (-1, 1))]
            for i in (0, 1, 2, 0, 2, 3): o.append((*q[i], *n, -7., .8, *mat))
    return o
if __name__ == '__main__':
    for c in 'wb':
        p = '%s/parts/fender_%s.mesh' % (B, c); a = load(p); t = a.reshape(-1, 3, 12)
        t = t[(abs(t[:, :, 8] + 1.05) > .01).all(1) & (t[:, :, 2].max(1) < .02)]                   # everything but the old rope and what hung above it
        o = np.array(tube(PATH, R, ROPE) + box((0, -.185, .012), np.array([.016, .012, .012]), STEEL) + box((0, -.185, .030), np.array([.060, .010, .008]), STEEL))
        q = o.reshape(-1, 3, 12); back = (np.cross(q[:, 1, :3] - q[:, 0, :3], q[:, 2, :3] - q[:, 0, :3]) * q[:, :, 3:6].mean(1)).sum(1) < 0; q[back] = q[back][:, ::-1]; o = q.reshape(-1, 12)
        a = np.concatenate([t.reshape(-1, 12), o]); open(p, 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9)); print(c, len(a), a[:, :3].min(0).round(3), a[:, :3].max(0).round(3))
    f = '%s/catalog.txt' % B; L = open(f).read().split('\n'); n = 0
    for i, l in enumerate(L):
        if not re.match(r'\d+ taxi ', l): continue
        h, w = l.rsplit('| ', 1); w = w.split(); m = re.search(r'fender_[wb]', l); keep = [re.sub(r'^(reg_\w+@2\.000),(-?)0\.\d+', r'\1,\g<2>0.870', q) for q in w if not q.startswith(('fender_', 'line_'))]
        if m: keep += ['%s@%.3f,%.3f,%.3f,%g,0' % (m[0], x, y + .115, z - .015, a) for x, y, z, a in TAXI]
        L[i] = h + '| ' + ' '.join(keep + LINES); n += 1
    open(f, 'w').write('\n'.join(L)); print(n, 'taxis')
