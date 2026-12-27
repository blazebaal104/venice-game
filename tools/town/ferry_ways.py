"""The way on foot between each gondola ferry's stage and where nobody on the water sees (core/FerryStops.find gives its two ends), over the real floor with its steps and round what stands on it.
Usage: python3 ferry_ways.py FLOOR_DIR X0 Y0 NX NY ENDS.txt THINGS.bin OUT.txt
OUT: a line per stop: name|u,w,z u,w,z ... from the head of the stage inland."""
import sys, struct, zlib, heapq, numpy as np, cv2
D, X0, Y0, NX, NY, ENDS, TH, OUT = sys.argv[1:]; X0, Y0, NX, NY = float(X0), float(Y0), int(NX), int(NY); C = .25
z = np.fromfile(D + '/floor.f32', np.float32).reshape(NY, NX); room = np.fromfile(D + '/room.u8', np.uint8).reshape(NY, NX); no = np.zeros((NY, NX), np.uint8)
q = open(TH, 'rb').read(); ns, = struct.unpack('<i', q[4:8]); at = 8 + ns * 28; VT = np.dtype([('p', '<i2', 3), ('x', 'u1', 14)]); cnt = 0
for k in range(ns):
    sx, sy, nv, a, ni, size = struct.unpack('<6i', q[8 + k * 28:32 + k * 28]); d = zlib.decompress(q[at:at + size]); at += size; v = np.frombuffer(d, VT, nv)['p'] / 256.; t = np.frombuffer(d, '<u2', ni, nv * 20).reshape(-1, 3).astype(int); T = v[t]; T[..., 0] += sx * 64.; T[..., 1] += sy * 64.
    for tri in T:
        i, j = int((tri[0, 0] - X0) / C), int((tri[0, 1] - Y0) / C)
        if not (0 <= i < NX and 0 <= j < NY) or not np.isfinite(z[j, i]) and not np.isfinite(z[max(0, j - 2):j + 3, max(0, i - 2):i + 3]).any(): continue
        g = z[j, i] if np.isfinite(z[j, i]) else np.nanmin(z[max(0, j - 2):j + 3, max(0, i - 2):i + 3])
        if tri[:, 2].max() < g + .12 or tri[:, 2].min() > g + 1.95: continue
        cv2.fillConvexPoly(no, np.round((tri[:, :2] - [X0, Y0]) / C - .5).astype(np.int32), 1); cnt += 1
print(cnt, 'triangles in the way'); fin = np.isfinite(z).astype(np.uint8); gap = (cv2.morphologyEx(fin, cv2.MORPH_CLOSE, np.ones((5, 5), np.uint8)) > 0) & (fin == 0); clear = cv2.distanceTransform(1 - no, cv2.DIST_L2, 5)
out = []
for l in open(ENDS, encoding='utf8', errors='replace'):
    f = l.split(' ')
    if len(f) < 8 or f[1] != 'true': continue
    x, y, nx, ny = map(float, f[2:6]); W = [tuple(map(float, p.split(','))) for p in f[6:]]; I = lambda p: (int((p[0] - X0) / C), int((p[1] - Y0) / C))
    # what the old way went over
    bad = tot = 0; hs = []
    for a, b in zip(W[1:], W[2:]):
        for t in np.arange(0, 1, .25 / max(.3, np.hypot(b[0] - a[0], b[1] - a[1]))): i, j = I((a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)); tot += 1; bad += (not np.isfinite(z[j, i])) or no[j, i] > 0; hs.append(z[j, i])
    lim = 1.3 if f[0] not in ('San_Toma', "Ca'_Garzoni") else 0.5
    if lim < 1: z = np.where(gap, np.float32(1.1), z)       # (a corner where two houses all but touch: a cell or two of ground are missing)
    ok = lambda i, j: np.isfinite(z[j, i]) and room[j, i] >= (1 if lim > 1 else 0) and clear[j, i] > lim
    def near(p, r=60):
        i, j = I(p); c = [(di * di + dj * dj, i + di, j + dj) for di in range(-r, r + 1) for dj in range(-r, r + 1) if ok(i + di, j + dj)]; return min(c)[1:] if c else None
    s, e = near(W[0]), near(W[-1]); best = {s: 0.}; frm = {}; h = [(0., s)]; done = set()
    while h:
        _, n = heapq.heappop(h)
        if n in done: continue
        done.add(n)
        if n == e: break
        for di in (-1, 0, 1):
            for dj in (-1, 0, 1):
                m = (n[0] + di, n[1] + dj)
                if m == n or m in done or not ok(*m): continue
                dz = abs(z[m[1], m[0]] - z[n[1], n[0]])
                if dz > .24: continue
                g = best[n] + np.hypot(di, dj) * (1 + 1.6 / min(6, 1 + min(room[m[1], m[0]], clear[m[1], m[0]]))) + dz * 3
                if g < best.get(m, 1e9): best[m] = g; frm[m] = n; heapq.heappush(h, (g + np.hypot(m[0] - e[0], m[1] - e[1]), m))
    name = f[0]
    if e not in done and done:          # (as near as one can get to it, if that is a step or two)
        k = min(done, key=lambda n: np.hypot(n[0] - e[0], n[1] - e[1])); e = k if np.hypot(k[0] - e[0], k[1] - e[1]) < 16 else e
    if e not in done: print('!!', name, 'no way', s, e, len(done)); continue
    P = [e]
    while P[-1] in frm: P.append(frm[P[-1]])
    P.reverse()
    def straight(a, b):          # over floor all the way, even or on one slope
        n = max(1, int(np.hypot(b[0] - a[0], b[1] - a[1]) * 2)); za, zb = z[a[1], a[0]], z[b[1], b[0]]
        for k in range(n + 1): t = k / n; i, j = int(round(a[0] + (b[0] - a[0]) * t)), int(round(a[1] + (b[1] - a[1]) * t)); 
        return all(ok(int(round(a[0] + (b[0] - a[0]) * k / n)), int(round(a[1] + (b[1] - a[1]) * k / n))) and abs(z[int(round(a[1] + (b[1] - a[1]) * k / n)), int(round(a[0] + (b[0] - a[0]) * k / n))] - za - (zb - za) * k / n) < .09 for k in range(n + 1))
    K = [P[0]]; c = 0
    while c < len(P) - 1:
        n = c + 1
        for m in range(min(len(P) - 1, c + 160), c, -1):
            if straight(P[c], P[m]): n = m; break
        c = n; K.append(P[c])
    pts = []
    for i, j in K: px, py = X0 + (i + .5) * C, Y0 + (j + .5) * C; pts.append(((px - x) * nx + (py - y) * ny, -(px - x) * ny + (py - y) * nx, z[j, i]))
    print(name, 'before: %d%% through things or off the ground, floor %.2f..%.2f; now %d corners, %.0f m, floor %.2f..%.2f, starts %.1f,%.1f, ends %.1f m from the old end' % (100 * bad / max(1, tot), np.nanmin(hs), np.nanmax(hs), len(pts), sum(np.hypot(a[0] - b[0], a[1] - b[1]) for a, b in zip(pts, pts[1:])), min(p[2] for p in pts), max(p[2] for p in pts), pts[0][0], pts[0][1], np.hypot(e[0] - I(W[-1])[0], e[1] - I(W[-1])[1]) * C))
    out.append(name + '|' + ' '.join('%.2f,%.2f,%.2f' % p for p in pts))
open(OUT, 'w').write('\n'.join(out) + '\n')
