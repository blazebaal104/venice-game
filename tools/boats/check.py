"""Looks every boat over: back faces seen from outside (holes, turned faces), triangles, seats on their cushions with room for the legs and the head, everybody inside the hull.
  python3 tools/boats/check.py [model ...]"""
import sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import numpy as np, sheet as S, kit
from kit import AO, fp, IP
import ctypes
FIELDS = ('max', 'helm', 'board', 'prop')
def cast(o, d, far=60.):
    o = np.ascontiguousarray(o, 'f4'); d = np.ascontiguousarray(d, 'f4'); t = np.zeros(len(o), 'f4'); w = np.zeros(len(o), 'i4'); AO.cast(fp(o), fp(d), len(o), far, fp(t), w.ctypes.data_as(IP)); return t, w
def look(name, lod=False, n=9000):
    h = S.mesh('hull_' + name + ('_lod' if lod else ''))
    if not lod:
        for k in ('rudder', 'tiller', 'prop'):
            q = S.mesh(k + '_' + name); h = h if q is None else np.concatenate([h, q])
    T = h[:, :3].reshape(-1, 9).copy(order='C'); AO.setup(fp(T), len(T)); r = np.random.default_rng(1); lo, hi = h[:, :3].min(0), h[:, :3].max(0); at = r.uniform(lo, hi, (n, 3)); d = r.normal(size=(n, 3)); d[:, 2] = -np.abs(d[:, 2]) * np.where(r.random(n) < .75, 1, -1); d /= np.linalg.norm(d, axis=1)[:, None]; t, w = cast(at - d * 30, d); hit = w != 0; back = w < 0; idx = np.abs(w[back]) - 1
    return T, hit.sum(), back.sum(), T[idx].reshape(-1, 3, 3).mean(1) if back.any() else np.zeros((0, 3)), h[idx * 3, 8:12] if back.any() else None
def layout(name):
    o = {}
    for w in open('%s/layout/%s.txt' % (kit.HERE, name)).read().split()[1:]: k, a = w.split('='); o.setdefault(k, []).append(a.split(','))
    return o
def people(name, T, lay):
    bad = []; f = lambda a: [float(q) for q in a]
    P = [('sit', *f(a[:4]), 0) for a in ()]
    for a in lay.get('seat', []): P.append(('sit', *f(a[:3]), float(a[4]), None if a[5] in ('tube', 'floor') else float(a[3])))
    for a in lay.get('stand', []): P.append(('stand', *f(a[:3]), float(a[3]), float(a[2])))
    for a in lay['helm']: P.append((a[0], *f(a[1:4]), float(a[4]), None))
    down = np.array([[0, 0, -1.]]); up = -down
    for i, (k, x, y, z, yaw, zf) in enumerate(P):
        t, w = cast(np.array([[x + a, y + b_, z + .35] for a, b_ in ((0, 0), (0, .06), (0, -.06), (.05, 0))]), np.repeat(down, 4, 0)); s = z + .35 - t.min()
        if abs(s - z) > .07: bad.append('%s %d at %.2f %.2f %.2f: what carries them is at %.2f' % (k, i, x, y, z, s))
        H = .92 if k == 'sit' else 1.72; t, _ = cast(np.array([[x, y, z + .20]]), up)
        if t[0] < H - .20: bad.append('%s %d: head room %.2f' % (k, i, t[0] + .2))
        if k == 'sit' and zf is not None:
            c, n_ = np.cos(yaw), np.sin(yaw); t, _ = cast(np.array([[x + c * .48, y + n_ * .48, z + .12]]), down); g = z + .12 - t[0]
            if g - zf > .16: bad.append('sit %d at %.2f %.2f: something %.2f high where the feet go (floor %.2f)' % (i, x, y, g, zf))
    for i in range(len(P)):
        for j in range(i): 
            if np.hypot(P[i][1] - P[j][1], P[i][2] - P[j][2]) < .505 and abs(P[i][3] - P[j][3]) < 1: bad.append('two in one place: %d %d' % (i, j))
    return bad, len(P)
if __name__ == '__main__':
    import fleet; tot = 0
    for n in sys.argv[1:] or fleet.BOATS:
        L = layout(n); T2, h2, b2, c2, m2 = look(n, True); T, h, b, c, m = look(n); bad, k = people(n, T, L); miss = [f for f in FIELDS if f not in L and not (f == 'prop' and ('oar' in L or 'motor' in L or 'tiller' in L))]
        if not ('wheel' in L and 'lever' in L or 'tiller' in L or 'oar' in L or 'motor' in L): miss.append('wheel|tiller|oar')
        s = '%-20s %6d/%5d tri, back %.2f%% low %.2f%% %s' % (n, len(T), len(T2), 100 * b / h, 100 * b2 / h2, 'MISSING ' + str(miss) if miss else ''); tot += len(bad)
        if 100 * b / h > .15: q = np.round(c[:200], 1); u, k_ = np.unique(q, axis=0, return_counts=True); s += ' | ' + ' '.join('%s x%d' % (list(map(float, u[i])), k_[i]) for i in np.argsort(-k_)[:4])
        print(s); [print('      ', q) for q in bad]
    print('people wrong:', tot)
