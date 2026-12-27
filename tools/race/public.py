"""Where the public of the great races stands: on ground a person can reach on foot (tools/town/ground.c: floors and the room round them, 25 cm), along the banks and on the bridges, facing
the course. Writes assets/race/public.bin: 'PUB1', i32 events; per event 16s id, i32 people, then f32 x y z yaw each. Usage: python3 public.py ROUTES.txt OUT.bin WINDOW_DIR:x0:y0:x1:y1:id[,id] ..."""
import sys, struct, numpy as np, cv2
C = 0.25; rnd = np.random.default_rng(27)
def routes(fn):
    r = {}; cur = None
    for l in open(fn, encoding='utf8'):
        k, _, v = l.strip().partition(' ')
        if k == 'route': cur = v.split('|')[0]; r[cur] = {}
        elif k in ('path', 'gates', 'canals'): r[cur][k] = np.array([[float(c) for c in q.split(',')] for q in v.split()])
    return r
R = routes(sys.argv[1]); out = b''; n = 0
for w in sys.argv[3:]:
    d, x0, y0, x1, y1, ids = w.split(':'); x0, y0, x1, y1 = map(float, (x0, y0, x1, y1)); nx, ny = int((x1 - x0) / C), int((y1 - y0) / C)
    z = np.fromfile(d + '/floor.f32', np.float32).reshape(ny, nx); room = np.fromfile(d + '/room.u8', np.uint8).reshape(ny, nx); land = np.fromfile(d + '/land.bin', np.uint8).reshape(ny, nx)
    shore = cv2.distanceTransform(land, cv2.DIST_L2, 5) * C; ok = np.isfinite(z) & (room >= 2) & ((land > 0) & (shore < 4.5) | (z > 1.9) & (shore < 1.0) & (z < 9)); J, I = np.nonzero(ok); P = np.stack([x0 + (I + .5) * C, y0 + (J + .5) * C], 1); Z = z[J, I]; S = shore[J, I]
    for id in ids.split(','):
        path = R[id]['path']; seg = np.hypot(*np.diff(path, axis=0).T); s = np.r_[0, np.cumsum(seg)]; q = np.arange(0, s[-1], 6.0); line = np.stack([np.interp(q, s, path[:, k]) for k in (0, 1)], 1)
        # how far from the course, and where on it
        best = np.full(len(P), 1e9); at = np.zeros(len(P)); 
        for k in range(len(line)): dd = np.hypot(P[:, 0] - line[k, 0], P[:, 1] - line[k, 1]); m = dd < best; best[m] = dd[m]; at[m] = q[k]
        near = best < 95; p, zz, ss, b, a = P[near], Z[near], S[near], best[near], at[near]; G = R[id]['gates']; ga = np.array([q[np.argmin(np.hypot(line[:, 0] - g[0], line[:, 1] - g[1]))] for g in G]); got = []
        def crowd(c, reach, many):          # round a point of the course: the nearest banks first, elbow to elbow
            t = np.abs(a - c); m = np.nonzero(t < reach)[0]
            if not len(m): return 0
            cost = b[m] * 0.5 + ss[m] * 5 + t[m] * 0.35 + rnd.random(len(m)) * 9; k = 0
            for i in m[np.argsort(cost)]:
                if k >= many: break
                if all((g[0] - p[i, 0]) ** 2 + (g[1] - p[i, 1]) ** 2 > 0.62 for g in got): 
                    f = line[min(len(line) - 1, int(a[i] / 6))]; got.append((p[i, 0], p[i, 1], zz[i], np.arctan2(f[1] - p[i, 1], f[0] - p[i, 0]) + rnd.normal(0, .22))); k += 1
            return k
        crowd(0, 45, 60); crowd(s[-1], 45, 60)
        for c in np.arange(60, s[-1] - 40, 62.0): crowd(c + rnd.uniform(-15, 15), 16, int(rnd.integers(9, 19)))
        got.sort(key=lambda g: q[np.argmin(np.hypot(line[:, 0] - g[0], line[:, 1] - g[1]))]); g = np.array(got, np.float32); out += struct.pack('<16si', id.encode(), len(g)) + g.tobytes(); n += 1
        dist = np.array([np.hypot(line[:, 0] - v[0], line[:, 1] - v[1]).min() for v in g]); print(id, len(g), 'people, from the course %.0f / %.0f / %.0f m, heights %.2f..%.2f, on bridges %d' % (dist.min(), np.median(dist), dist.max(), g[:, 2].min(), g[:, 2].max(), (g[:, 2] > 1.9).sum()))
open(sys.argv[2], 'wb').write(b'PUB1' + struct.pack('<i', n) + out)
