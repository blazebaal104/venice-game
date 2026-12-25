"""The boat maker's toolbox: shapes with thickness and rounded edges, hulls from a few lines, cabins with real windows,
everything baked with its own shade. Frame: +x bow, +y port, +z up, water at z = 0, metres. See README.md."""
import ctypes, math, os, struct, zlib
import numpy as np
import mapbox_earcut
HERE = os.path.dirname(os.path.abspath(__file__)); PI = math.pi
def _so(n, extra=''):
    o = '/tmp/boats_%s.so' % n; s = '%s/%s.c' % (HERE, n)
    if not os.path.exists(o) or os.path.getmtime(o) < os.path.getmtime(s): assert os.system('gcc -O3 -march=native -ffast-math %s -shared -fPIC %s -o %s -lm' % (extra, s, o)) == 0
    return ctypes.CDLL(o)
AO = _so('ao', '-fopenmp'); FP = ctypes.POINTER(ctypes.c_float); IP = ctypes.POINTER(ctypes.c_int)
AO.ao.argtypes = [FP, FP, ctypes.c_int, ctypes.c_int, ctypes.c_float, FP]; AO.cast.argtypes = [FP, FP, ctypes.c_int, ctypes.c_float, FP, IP]; AO.setup.argtypes = [FP, ctypes.c_int]
def fp(a): return a.ctypes.data_as(FP)

# ---- materials: (code, r, g, b); code -1-gloss a plain colour, >= 0 a texture layer. A..F are the paints of the catalogue
def col(r, g, b, gl=0.3): return (-1.0 - gl, r, g, b)
def wood(r, g, b): return (26.0, r, g, b)
A, B, C, D, E, F = col(1, 0, 1, .6), col(0, 1, 1, .6), col(1, 1, 0, .25), col(0, 0, 1, .25), col(1, 0, 0, .1), col(0, 1, 0, .2)
STEEL = col(.60, .62, .64, .85); CHROME = col(.78, .80, .83, .93); BLACK = col(.025, .025, .028, .45); RUBBER = col(.035, .035, .035, .12); GREY = col(.30, .31, .32, .3)
WHITE = col(.84, .85, .84, .62); CREAM = col(.78, .74, .64, .4); ROPE = col(.62, .56, .42, .05); ROPEW = col(.80, .79, .74, .05); BRASS = col(.62, .44, .15, .85)
TEAK = wood(.60, .42, .26); OAK = wood(.66, .50, .32); LARCH = wood(.74, .58, .40); DARKW = wood(.30, .18, .10); MAHO = wood(.42, .17, .07); PLY = col(.55, .40, .25, .1)
ORANGE = col(.85, .22, .03, .3); RED = col(.55, .03, .03, .4); GREEN = col(.03, .30, .10, .4); BLUE = col(.03, .10, .38, .4); YELLOW = col(.80, .52, .03, .4); GLASSD = col(.02, .03, .035, .95); GLASS = col(.55, .70, .72, 2.0)
LRED = (-2.6, .9, .04, .03); LGREEN = (-2.6, .03, .8, .25); LWHITE = (-2.6, .95, .92, .8); SLIME = col(.07, .09, .04, .15); ZINC = col(.42, .44, .45, .5); LEAD = col(.2, .2, .21, .3)

def v(*a): return np.array(a, float)
def nrm(a): return a / (np.linalg.norm(a) + 1e-12)
def lerp(a, b, t): return a + (b - a) * t
def ss(a, b, x): t = min(1., max(0., (x - a) / (b - a))) if a != b else float(x >= b); return t * t * (3 - 2 * t)
def rot(yaw=0., pitch=0., roll=0.):
    cy, sy, cp, sp, cr, sr = math.cos(yaw), math.sin(yaw), math.cos(pitch), math.sin(pitch), math.cos(roll), math.sin(roll)
    return np.array([[cy, -sy, 0], [sy, cy, 0], [0, 0, 1]]) @ np.array([[cp, 0, -sp], [0, 1, 0], [sp, 0, cp]]) @ np.array([[1, 0, 0], [0, cr, -sr], [0, sr, cr]])
LOD = 0            # 1 while the light version is made
def seg(hi, lo): return hi if not LOD else lo if LOD == 1 else max(1, round(lo * .55)) if lo > 1 else 1      # 2: from far away, the big shapes only

class Made:
    """triangles by part ('hull', 'glass', 'wheel', ...)"""
    def __init__(self): self.t = {}; self.part = 'hull'; self.stack = [(np.eye(3), np.zeros(3))]; self.crease = 38.; self.noshade = False
    # ---- frames and parts
    def at(self, p=(0, 0, 0), yaw=0., pitch=0., roll=0., R=None): return _At(self, np.array(p, float), rot(yaw, pitch, roll) if R is None else R)
    def into(self, part): return _Into(self, part)
    def solid(self): return _Solid(self)
    def tri(self, a, b, c, m, uv=None, cr=None):
        R, o = self.stack[-1]; p = np.array([a, b, c], float) @ R.T + o
        if np.linalg.norm(np.cross(p[1] - p[0], p[2] - p[0])) < 1e-9: return
        self.t.setdefault(self.part, []).append((p, m, uv, cr if cr is not None else self.crease))
    def quad(self, a, b, c, d, m, uv=None, cr=None):
        self.tri(a, b, c, m, None if uv is None else (uv[0], uv[1], uv[2]), cr); self.tri(a, c, d, m, None if uv is None else (uv[0], uv[2], uv[3]), cr)
    def grid(self, P, m, flip=False, closed=False, cr=None):
        """P[i][j]: seen from outside i goes right, j goes up (else flip). m: a material or f(i, j)"""
        n = len(P); k = len(P[0])
        for i in range(n if closed else n - 1):
            for j in range(k - 1):
                q = (P[i][j], P[(i + 1) % n][j], P[(i + 1) % n][j + 1], P[i][j + 1]); self.quad(*(q[::-1] if flip else q), m(i, j) if callable(m) else m, cr=cr)
    def poly(self, pts, m, holes=(), flip=False, cr=None, uv=None):
        """a flat (or nearly flat) face, counter clockwise from outside, holes anywhere in it"""
        P = [np.array(p, float) for p in pts]; allp = P + [np.array(p, float) for h in holes for p in h]
        n = sum((np.cross(P[i], P[(i + 1) % len(P)]) for i in range(len(P))), np.zeros(3)); n = nrm(n); u = nrm(np.cross(n, v(0, 0, 1) if abs(n[2]) < .9 else v(1, 0, 0))); w = np.cross(n, u)
        q = np.array([[p @ u, p @ w] for p in allp], 'f4'); e = [len(P)]
        for h in holes: e.append(e[-1] + len(h))
        ix = mapbox_earcut.triangulate_float32(q, np.array(e, 'u4'))
        for i in range(0, len(ix), 3):
            a, b, c = (allp[k] for k in ix[i:i + 3])
            if np.cross(b - a, c - a) @ n < 0: b, c = c, b
            self.tri(a, *((c, b) if flip else (b, c)), m, cr=cr)
    # ---- solids
    def box(self, c, s, m, bev=0.012, yaw=0., pitch=0., roll=0., top=None, skip=''):
        """middle c, whole sizes s, edges bevelled; top: another material for the upper face; skip: faces nobody sees ('b' bottom)"""
        with self.at(c, yaw, pitch, roll):
            if LOD == 2 and sorted(s)[1] < .22: return
            h = v(*s) / 2; b = 0 if LOD else min(bev, .45 * min(s)); T = top or m
            if b <= 0:
                X, Y, Z = h
                for q, k, mm in (((( X, -Y, -Z), (X, Y, -Z), (X, Y, Z), (X, -Y, Z)), 'x', m), (((-X, Y, -Z), (-X, -Y, -Z), (-X, -Y, Z), (-X, Y, Z)), 'X', m), (((X, Y, -Z), (-X, Y, -Z), (-X, Y, Z), (X, Y, Z)), 'y', m), (((-X, -Y, -Z), (X, -Y, -Z), (X, -Y, Z), (-X, -Y, Z)), 'Y', m), (((-X, -Y, Z), (X, -Y, Z), (X, Y, Z), (-X, Y, Z)), 't', T), (((-X, Y, -Z), (X, Y, -Z), (X, -Y, -Z), (-X, -Y, -Z)), 'b', m)):
                    if k not in skip and not (LOD and k == 'b'): self.quad(*q, mm, cr=20)
                return
            def ring(x, y, r, z): return [(x, -y + r, z), (x, y - r, z), (x - r, y, z), (-x + r, y, z), (-x, y - r, z), (-x, -y + r, z), (-x + r, -y, z), (x - r, -y, z)]
            X, Y, Z = h; R = [ring(X - b, Y - b, b, -Z), ring(X, Y, b, -Z + b), ring(X, Y, b, Z - b), ring(X - b, Y - b, b, Z)]
            P = [[R[j][i] for j in range(4)] for i in range(8)]
            if 'b' in skip: P = [q[1:] for q in P]
            self.grid(P, lambda i, j: T if top and j == (1 if 'b' in skip else 2) else m, closed=True, cr=50)
            self.poly(R[3], T, cr=50)
            if 'b' not in skip: self.poly(R[0], m, flip=True, cr=50)
    def pad(self, c, s, m, r=0.05, yaw=0., pitch=0., roll=0.):
        """a cushion: a box with fat round edges, a little domed"""
        if LOD: return self.box(c, s, m, 0, yaw, pitch, roll)
        with self.at(c, yaw, pitch, roll):
            X, Y, Z = v(*s) / 2; r = min(r, X * .9, Y * .9, Z * .95); K = [(0, -Z), (r * .3, -Z), (r * .0, -Z + r * .9)]
            def loop(ins, z, n=3):
                o = []
                for sx, sy, a0 in ((1, -1, -PI / 2), (1, 1, 0), (-1, 1, PI / 2), (-1, -1, PI)):
                    for k in range(n):
                        a = a0 + PI / 2 * k / (n - 1); rr = max(r - ins, .001); o.append((sx * (X - r) + rr * math.cos(a), sy * (Y - r) + rr * math.sin(a), z))
                return o
            R = [loop(r * .5, -Z), loop(0, -Z + r * .6), loop(0, Z - r), loop(r * .3, Z - r * .28), loop(r * .95, Z)]
            self.grid([[q[i] for q in R] for i in range(len(R[0]))], m, closed=True, cr=70); self.poly(R[-1], m, cr=70); self.poly(R[0], m, flip=True, cr=70)
    def rev(self, prof, m, n=16, p=(0, 0, 0), axis='z', cr=None, half=None):
        """a turned shape: prof = [(r, h), ...] from the bottom up (outside on the right of the way), round 'axis'"""
        if LOD == 2 and max(r for r, _ in prof) < .16 and axis != 'x': return
        n = (max(5, n // 2) if LOD == 1 else 5) if LOD else n; ax = {'z': np.eye(3), 'x': np.array([[0, 0, 1.], [1, 0, 0], [0, 1, 0]]), 'y': np.array([[0, 1., 0], [0, 0, 1], [1, 0, 0]])}[axis]
        a1 = 2 * PI if half is None else half
        with self.at(p, R=ax):
            P = [[(max(r, 1e-6) * math.cos(a1 * i / n), max(r, 1e-6) * math.sin(a1 * i / n), h) for r, h in prof] for i in range(n + (half is not None))]
            self.grid(P, m if not callable(m) else (lambda i, j: m(j)), closed=half is None, cr=cr)
    def cyl(self, a, b, r, m, n=10, r2=None, caps=True, bev=0.0, cr=None):
        a, b = np.array(a, float), np.array(b, float); l = np.linalg.norm(b - a); r2 = r if r2 is None else r2; w = (b - a) / l; u = nrm(np.cross(v(0, 0, 1) if abs(w[2]) < .9 else v(1, 0, 0), w)); q = np.cross(w, u)
        e = min(bev, r * .5, l * .4) if not LOD else 0; pr = ([(0, 0)] if caps else []) + ([(r - e, 0), (r, e), (r2, l - e), (r2 - e, l)] if e > 0 else [(r, 0), (r2, l)]) + ([(0, l)] if caps else [])
        with self.at(a, R=np.array([u, q, w]).T): self.rev(pr, m, n, cr=cr)
    def tube(self, pts, r, m, n=6, closed=False, caps=True, up=None):
        """a pipe or a rope along the points"""
        if LOD:
            r = max(r) if hasattr(r, '__len__') else r
            if r < (.009 if LOD == 1 else .025): return
            n = 3; q = 4 if LOD == 1 else 2; pts = pts if len(pts) < q + 1 else [pts[i] for i in sorted({round(k * (len(pts) - 1) / q) for k in range(q + 1)})]
        P = [np.array(p, float) for p in pts]; k = len(P); rings = []; u = None
        for i in range(k):
            t = nrm(P[(i + 1) % k] - P[i - 1]) if closed else nrm(P[min(i + 1, k - 1)] - P[max(i - 1, 0)])
            u = nrm(np.cross(t, v(0, 0, 1) if abs(t[2]) < .95 else v(1, 0, 0))) if u is None else nrm(u - t * (u @ t)); w = np.cross(t, u); rr = r[i] if hasattr(r, '__len__') else r
            rings.append([P[i] + rr * (math.cos(2 * PI * j / n) * u + math.sin(2 * PI * j / n) * w) for j in range(n)])
        G = [[rings[i % k][j] for i in range(k + closed)] for j in range(n)]; self.grid(G, m, closed=True, cr=75)
        if caps and not closed: self.poly(rings[0], m, flip=True, cr=40); self.poly(rings[-1], m, cr=40)
    def torus(self, p, R, r, m, axis='z', n=18, k=7):
        n = seg(n, 8); k = seg(k, 4); self.rev([(R + r * math.cos(2 * PI * j / k), r * math.sin(2 * PI * j / k)) for j in range(k + 1)], m, n if not LOD else 16, p, axis, cr=75)
    def slab(self, pts, z0, z1, m, top=None, bev=0.0, holes=(), side=None):
        """a flat plate: outline [(x, y)] counter clockwise from above, between z0 and z1"""
        n = len(pts); cen = np.mean(np.array(pts, float), 0)
        def ins(p, d):
            q = []
            for i in range(n):
                a, b, c = (np.array(p[(i + k) % n], float) for k in (-1, 0, 1)); e = nrm(b - a); f = nrm(c - b); nn = nrm(np.array([-e[1] - f[1], e[0] + f[0]])); q.append(tuple(b + nn * d))
            return q
        b = 0 if LOD else bev; rows = [(pts, z0), (pts, z1 - b)] + ([(ins(pts, b), z1)] if b else []); self.grid([[(q[i][0], q[i][1], z) for q, z in rows] for i in range(n)], side or m, closed=True, cr=35)
        self.poly([(x, y, z1) for x, y in rows[-1][0]], top or m, holes=[[(x, y, z1) for x, y in h] for h in holes], cr=35)
        if not LOD: self.poly([(x, y, z0) for x, y in pts], m, flip=True, holes=[[(x, y, z0) for x, y in h] for h in holes], cr=35)
        for h in holes: self.grid([[(x, y, z0), (x, y, z1)] for x, y in h], side or m, flip=True, closed=True, cr=35)
    def sweep(self, path, prof, m, out, closed=False, caps=True, flip=False, cr=45):
        """a section [(o, u), ...] (outwards, up) carried along the path; out[i] = the horizontal way out there"""
        P = [[np.array(p, float) + np.array(o, float) * a + v(0, 0, 1) * b for p, o in zip(path, out)] for a, b in prof]; P.append(P[0]); mm = m if not callable(m) else m(0)
        with self.solid(): self.grid(P, m if not callable(m) else (lambda i, j: m(i)), cr=cr); caps and (self.end([q[0] for q in P[:-1]], [q[1] for q in P[:-1]], mm), self.end([q[-1] for q in P[:-1]], [q[-2] for q in P[:-1]], mm))
    def end(self, loop, nxt, m):
        """the cap of a swept shape, wound like the grid beside it"""
        c = np.mean(loop, 0); k = len(loop); 
        L = [np.array(p) for p in loop]; n = sum((np.cross(L[i] - c, L[(i + 1) % k] - c) for i in range(k)), np.zeros(3))
        self.poly(L, m, flip=False) if True else None
    def panel(self, a, b, c, d, m, windows=(), t=0.03, inner=None, frame=None, glass=GLASS, ins=(0, 0, 0)):
        """a wall seen from outside: a, b along the bottom (left to right), c, d along the top (right to left), t thick, with real openings.
        windows: (u0, w0, u1, w1[, r]) as shares of its width and height, r a corner cut in metres"""
        a, b, c, d = (np.array(p, float) for p in (a, b, c, d)); n = nrm(np.cross(b - a, d - a)); f = lambda u, w: lerp(lerp(a, b, u), lerp(d, c, u), w); L = np.linalg.norm(b - a); H = np.linalg.norm(d - a); hs = []
        for w in windows:
            u0, w0, u1, w1 = w[:4]; r = w[4] if len(w) > 4 else .05; ru = r / L; rw = r / H
            hs.append([f(u0 + ru, w0), f(u1 - ru, w0), f(u1, w0 + rw), f(u1, w1 - rw), f(u1 - ru, w1), f(u0 + ru, w1), f(u0, w1 - rw), f(u0, w0 + rw)] if r > 0 else [f(u0, w0), f(u1, w0), f(u1, w1), f(u0, w1)])
        if LOD:
            self.quad(a, b, c, d, m, cr=20)
            for h in hs: self.poly([p + n * .006 for p in h], GLASSD)
            return
        self.flat(lambda: self.poly([a, b, c, d], m, holes=hs, cr=20)); I = [p - n * t for p in (a, b, c, d)]; hi = [[p - n * t for p in h] for h in hs]; self.flat(lambda: self.poly(I, inner or m, holes=hi, flip=True, cr=20))
        for h, g in zip(hs, hi):
            self.grid([[q, p] for p, q in zip(h, g)], frame or BLACK, flip=True, closed=True, cr=30)
            if frame is not None or True:      # a rubber or metal rim standing a little proud
                k = len(h); w = windows[[id(q) for q in hs].index(id(h))]
                if len(w) > 5: continue
                o = [np.array(p) + nrm(np.array(p) - np.mean(h, 0)) * .016 + n * .007 for p in h]; i2 = [np.array(p) + n * .007 for p in h]; self.grid([[o[q], i2[q]] for q in range(k)], frame or BLACK, closed=True, cr=30); self.grid([[o[q] - n * .008, o[q]] for q in range(k)], frame or BLACK, closed=True, cr=30)
            with self.into('glass'): self.poly([p - n * t * .5 for p in h], glass)
    def flat(self, f):
        """a wall cut up by its windows: one shade over the whole of it, darker only towards the bottom (long thin triangles would show)"""
        l = self.t.setdefault(self.part, []); n = len(l); f(); self.walls = getattr(self, 'walls', []); self.walls.append((self.part, {id(t) for t in l[n:]}))
    def sheet(self, G, m, t=0.006, cr=60):
        """cloth: a grid of points with two sides"""
        t = max(t, .03) if LOD else t; n = len(G); k = len(G[0]); G = [[np.array(p, float) for p in r] for r in G]; N = [[None] * k for _ in range(n)]
        for i in range(n):
            for j in range(k): N[i][j] = nrm(np.cross(G[min(i + 1, n - 1)][j] - G[max(i - 1, 0)][j], G[i][min(j + 1, k - 1)] - G[i][max(j - 1, 0)]))
        U = [[G[i][j] + N[i][j] * t / 2 for j in range(k)] for i in range(n)]; L = [[G[i][j] - N[i][j] * t / 2 for j in range(k)] for i in range(n)]
        self.grid(U, m, cr=cr); self.grid(L, m, flip=True, cr=cr)
        if not LOD:
            e = [(i, 0) for i in range(n)] + [(n - 1, j) for j in range(1, k)] + [(i, k - 1) for i in range(n - 2, -1, -1)] + [(0, j) for j in range(k - 2, 0, -1)]
            self.grid([[L[i][j], U[i][j]] for i, j in e], m, closed=True, cr=cr)
    # ---- the finished thing
    def cut(self, z, below, only, part='hull'):
        """whatever has the material 'only' turns into 'below' under the height z, along a clean line"""
        out = []
        for p, m, uv, cr in self.t.get(part, []):
            if m != only: out.append((p, m, uv, cr)); continue
            h = p[:, 2] - z
            if (h >= -1e-6).all(): out.append((p, m, uv, cr)); continue
            if (h <= 1e-6).all(): out.append((p, below, uv, cr)); continue
            for sgn, mm in ((1, m), (-1, below)):
                q = []
                for i in range(3):
                    a, b, ha, hb = p[i], p[(i + 1) % 3], h[i] * sgn, h[(i + 1) % 3] * sgn
                    if ha >= 0: q.append(a)
                    if ha * hb < 0: q.append(a + (b - a) * (ha / (ha - hb)))
                for i in range(1, len(q) - 1):
                    t = np.array([q[0], q[i], q[i + 1]])
                    if np.linalg.norm(np.cross(t[1] - t[0], t[2] - t[0])) > 1e-9: out.append((t, mm, None, cr))
        self.t[part] = out
    def verts(self, part, shade=None, rays=40, far=1.1, grime=0.):
        """n x 12 floats: position, normal, (-7, shade) or uv, material"""
        T = self.t.get(part, [])
        if not T: return np.zeros((0, 12), 'f4')
        P = np.array([t[0] for t in T]); n = len(T); fn = np.cross(P[:, 1] - P[:, 0], P[:, 2] - P[:, 0]); ln = np.linalg.norm(fn, axis=1, keepdims=True); un = fn / (ln + 1e-15); cosc = np.cos(np.radians([t[3] for t in T]))
        key = np.round(P.reshape(-1, 3) * 5000).astype('i8'); _, inv = np.unique(key, axis=0, return_inverse=True); inv = inv.reshape(-1); order = np.argsort(inv, kind='stable'); start = np.searchsorted(inv[order], np.arange(inv.max() + 2)); Nn = np.zeros((n * 3, 3))
        ang = np.zeros((n, 3))
        for i in range(3):
            a = P[:, (i + 1) % 3] - P[:, i]; b = P[:, (i + 2) % 3] - P[:, i]; ang[:, i] = np.arccos(np.clip((a * b).sum(1) / (np.linalg.norm(a, axis=1) * np.linalg.norm(b, axis=1) + 1e-15), -1, 1))
        for g in range(len(start) - 1):
            c = order[start[g]:start[g + 1]]; f = c // 3; N = un[f]; w = ang[f, c % 3][:, None] * (ln[f] ** .5); near = N @ N.T >= np.minimum(cosc[f][:, None], cosc[f][None, :]) - 1e-6; s = near @ (N * w); Nn[c] = s / (np.linalg.norm(s, axis=1, keepdims=True) + 1e-15)
        bad = (Nn.reshape(n, 3, 3) * un[:, None]).sum(2) < .05; Nn = Nn.reshape(n, 3, 3); Nn[bad] = np.repeat(un[:, None], 3, 1)[bad]
        o = np.zeros((n, 3, 12), 'f4'); o[:, :, :3] = P; o[:, :, 3:6] = Nn
        for i, t in enumerate(T): o[i, :, 8:12] = t[1]
        src = shade if shade is not None else P; q = np.ascontiguousarray(src.reshape(-1, 9), 'f4'); AO.setup(fp(q), len(q))
        cen = P.mean(1, keepdims=True); pt = np.ascontiguousarray((P + (cen - P) * np.minimum(.06, .02 / (np.linalg.norm(cen - P, axis=2, keepdims=True) + 1e-9)) + un[:, None] * .004).reshape(-1, 3), 'f4'); nn = np.ascontiguousarray(Nn.reshape(-1, 3), 'f4'); a = np.zeros(n * 3, 'f4'); AO.ao(fp(pt), fp(nn), n * 3, rays, far, fp(a))
        s = np.clip(.26 + .80 * a.astype(float) ** 1.15, 0, 1)
        if grime:       # rain streaks, scum at the water, dust where nobody cleans
            x, y, z = P.reshape(-1, 3).T; h = np.sin(x * 7.3 + np.sin(x * 3.1 + y) * 2) * .5 + np.sin(x * 17.7 + z * 2.1 + y * 5) * .5; low = np.exp(-np.maximum(z, 0) / .10); s *= 1 - grime * (.10 + .10 * h * (np.abs(nn[:, 2]) < .5) + .45 * low * (z > -.3))
        s = s.reshape(n, 3)
        for part_, ids in getattr(self, 'walls', []):
            if part_ != part: continue
            q = [i for i, t in enumerate(T) if id(t) in ids]
            if q: z = P[q][:, :, 2]; lo, hi_ = z.min(), z.max(); k = np.clip((z - lo) / max(1e-6, hi_ - lo), 0, 1); s[q] = min(1., np.percentile(s[q], 70)) * (.80 + .20 * np.minimum(1, k * 2.5))
        # the same place, the same way: the same shade (so that corners weld again)
        k2 = np.round(np.concatenate([P.reshape(-1, 3) * 2000, Nn.reshape(-1, 3) * 40], 1)).astype('i8'); _, iv = np.unique(k2, axis=0, return_inverse=True); iv = iv.reshape(-1); mean = np.bincount(iv, s.reshape(-1)) / np.bincount(iv); s = mean[iv].reshape(n, 3)
        o[:, :, 6] = -7; o[:, :, 7] = np.round(np.clip(s, .08, 1) * 64) / 64
        for i, t in enumerate(T):
            if t[2] is not None: o[i, :, 6:8] = t[2]
        o = o.reshape(-1, 12); o[:, :3] = np.round(o[:, :3] * 2048) / 2048; o[:, 3:6] = np.round(o[:, 3:6] * 128) / 128; return o
    def soup(self, parts=None): 
        q = [t[0] for k, l in self.t.items() if parts is None or k in parts for t in l]; return np.array(q) if q else np.zeros((0, 3, 3))
class _At:
    def __init__(s, m, p, R): s.m, s.p, s.R = m, p, R
    def __enter__(s): R, o = s.m.stack[-1]; s.m.stack.append((R @ s.R, R @ s.p + o)); return s.m
    def __exit__(s, *a): s.m.stack.pop()
class _Solid:
    """everything made inside is one closed shape: turned the right way out by its volume"""
    def __init__(s, m): s.m = m
    def __enter__(s): s.l = s.m.t.setdefault(s.m.part, []); s.n = len(s.l); return s.m
    def __exit__(s, *a):
        q = s.l[s.n:]
        if not q: return
        P = np.array([t[0] for t in q]); c = P.reshape(-1, 3).mean(0); P = P - c
        if np.einsum('ij,ij->', P[:, 0], np.cross(P[:, 1], P[:, 2])) < 0: s.l[s.n:] = [(t[0][::-1], t[1], None if t[2] is None else t[2][::-1], t[3]) for t in q]
class _Into:
    def __init__(s, m, p): s.m, s.p = m, p
    def __enter__(s): s.old = s.m.part; s.m.part = s.p; return s.m
    def __exit__(s, *a): s.m.part = s.old
def save(path, o):
    d = struct.pack('>i', len(o)) + o.astype('>f4').tobytes(); open(path, 'wb').write(zlib.compress(d, 9)); return len(o) // 3

# ---------------------------------------------------------------- hulls
class Hull:
    """A hull from a few lines. s: 0 stern .. 1 bow. sheer = heights (stern, middle, bow). kind: 'flat' (flat bottom, hard chine: the lagoon's boats),
    'vee' (planing), 'round'. stern: width there as a share of the beam (0: pointed)"""
    def __init__(h, L, B, sheer, draft=.2, kind='flat', stern=.7, mid=.45, full=2.4, blunt=.9, aft=1.6, chine=.78, chinez=None, rise=0., rocker=(.1, .3), rake=(.05, .6), th=.03, flare=.0, dead=.18, z0=None, rk=2.0, chine_up=(0., .35)):
        h.__dict__.update({k: x for k, x in locals().items() if k != 'h'}); h.keel0 = -draft
    def half(h, s):
        m = h.mid
        if s <= m: u = s / m; return h.B / 2 * (h.stern + (1 - h.stern) * (1 - (1 - u) ** h.aft))
        w = (s - m) / (1 - m); return h.B / 2 * max(0., 1 - w ** h.full) ** h.blunt
    def top(h, s):
        a, m, b = h.sheer; c = h.mid * .9
        return m + (a - m) * ((c - s) / c) ** 2 if s < c else m + (b - m) * ((s - c) / (1 - c)) ** h.rk
    def keel(h, s): return -h.draft + h.rocker[0] * max(0., (h.mid - s) / h.mid) ** 2.2 + h.rocker[1] * max(0., (s - .5) / .5) ** 2.4
    def fz(h, zf, gap=.045): gap += .03 * LOD; return lambda s: max(zf, h.keel(s) + gap)
    def sec(h, s, n=22):
        """the section there from the keel up: [(y, z)]"""
        b, zt, zk = h.half(s), h.top(s), h.keel(s); 
        if h.kind == 'round':
            o = []
            for i in range(n + 1):
                t = i / n; a = t * PI / 2 if False else t; y = b * (1 - (1 - a) ** (2.6 - .9 * ss(.6, 1, s))) ** (.62 + .5 * ss(.55, 1, s)); o.append((y, zk + (zt - zk) * a ** 1.25))
            return o
        yc = b * lerp(h.chine, h.chine * .80, ss(.6, 1, s)); up = h.chine_up[0] * ss(h.mid, 0, s) + h.chine_up[1] * ss(.55, 1, s) ** 1.5
        zc = zk + (h.dead if h.kind == 'vee' else .025) * (yc / (h.B / 2 * h.chine + 1e-9)) + up * (zt - zk) * (.55 if h.kind == 'vee' else .35); zc = min(zc, zt - .04); o = []
        nb = 6; 
        for i in range(nb): t = i / nb; o.append((yc * t, zk + (zc - zk) * (t if h.kind == 'vee' else t ** 2.5)))
        for i in range(n - nb + 1): t = i / (n - nb); o.append((lerp(yc, b, t) + h.flare * math.sin(PI * t) * b * .5 * (1 - .0 * s) , lerp(zc, zt, t)))
        return o
    def x(h, s, k):
        """how far forward, at the share k (0 keel .. 1 sheer) of the height there"""
        return -h.L / 2 + h.L * s - h.rake[1] * (1 - k) ** 1.5 * ss(.62, 1., s) ** 1.3 + h.rake[0] * (1 - k) * (1 - ss(0., .3, s))
    def pt(h, s, i, n=22, ins=0., side=1):
        """point i / n of the section, ins metres further in"""
        S = h._sec(s); j = i * (len(S) - 1); a = int(min(len(S) - 2, j)); f = j - a; y = lerp(S[a][0], S[a + 1][0], f); z = lerp(S[a][1], S[a + 1][1], f); k = (z - S[0][1]) / max(1e-6, S[-1][1] - S[0][1]); return v(h.x(s, k), side * max(0., y - ins), z)
    def _sec(h, s):
        c = h.__dict__.setdefault('_c', {}); k = round(s, 6)
        if k not in c: c[k] = h.sec(s)
        return c[k]
    def yx(h, x, z, ins=0.):
        """half the breadth at the place x and the height z (the hull rakes: a station isn't upright)"""
        s = h.s_of(x, z); return max(0., h.y(s, z) - ins) if abs(h.at(s, z)[0] - x) < .05 else 0.
    def kx(h, x): return h.keel(h.s_of(x, -9.))
    def y(h, s, z):
        S = h._sec(s)
        if z <= S[0][1]: return 0.
        for a, b in zip(S, S[1:]):
            if b[1] >= z: return lerp(a[0], b[0], (z - a[1]) / max(1e-9, b[1] - a[1]))
        return S[-1][0]
    def at(h, s, z, ins=0., side=1):
        """on the skin at the height z"""
        S = h._sec(s); k = min(1., max(0., (z - S[0][1]) / max(1e-6, S[-1][1] - S[0][1]))); return v(h.x(s, k), side * max(0., h.y(s, z) - ins), z)
    def s_of(h, x, z=None):
        """the station whose skin is at x (at the sheer, or at the height z)"""
        lo, hi = 0., 1.
        for _ in range(40):
            m = (lo + hi) / 2; q = (h.x(m, 1.) if z is None else h.at(m, z)[0]); lo, hi = (m, hi) if q < x else (lo, m)
        return (lo + hi) / 2
    def st(h, a, b, n): return [a + (b - a) * i / n for i in range(n + 1)]
    def ends(h, n):
        """stations closer together towards the ends"""
        return [(.5 - .5 * math.cos(PI * i / n)) * .5 + .5 * i / n for i in range(n + 1)]
    # ---- pieces
    def skin(h, m, mat=A, strake=None, strakek=.86, bottom=D, line=.05, ns=None, spray=False):
        ns = ns or seg(26, 9); S = h.ends(ns); nt = 22
        ks = [0, 3, 6, 9, 13, 18, 22] if not LOD else [0, 6, 22]
        if h.kind == 'round': ks = [0, 2, 4, 7, 10, 14, 18, 22] if not LOD else [0, 4, 10, 22]
        if strake: ks = sorted(set(ks) | {round(22 * strakek)})
        for sd in (1, -1):
            P = [[h.pt(s, k / nt, side=sd) for k in ks] for s in S]; f = (lambda i, j: strake if strake and ks[j] >= round(22 * strakek) else mat); m.grid(P, f, flip=sd > 0, cr=32 if h.kind != 'round' else 60)
        if h.stern > 0.02 or h.half(0) > .03:
            if getattr(h, 'notch', None):
                w, zn = h.notch; T = h.pt(0, 1.); L = [h.pt(0, k / nt, side=-1) for k in ks][::-1] + [h.pt(0, k / nt, side=1) for k in ks][1:]; xz = lambda z: h.at(0, z)[0]
                m.poly(L + [v(T[0], w, T[2]), v(xz(zn), w, zn), v(xz(zn), -w, zn), v(T[0], -w, T[2])], mat, flip=False, cr=20)
                # seen from astern it has to look aft
                q = m.t[m.part]; i = len(q) - 1
                while i >= 0 and abs(q[i][0][:, 0] - T[0]).max() < .4 and abs(np.cross(q[i][0][1] - q[i][0][0], q[i][0][2] - q[i][0][0])[0]) > 1e-9 and i > len(q) - 40:
                    if np.cross(q[i][0][1] - q[i][0][0], q[i][0][2] - q[i][0][0])[0] > 0: q[i] = (q[i][0][::-1],) + q[i][1:]
                    i -= 1
            else: P = [[h.pt(0, k / nt, side=1) for k in ks], [h.pt(0, k / nt, side=-1) for k in ks]]; m.grid(P, f, cr=20)
        m.cut(line, bottom, mat)
        if strake: m.cut(line, bottom, strake)
    def edge(h, n, side, s0=0., s1=1., dz=0.):
        """the sheer line: points and the way out"""
        S = [s0 + (s1 - s0) * t for t in h.ends(n)]; P = [h.pt(s, 1., side=side) + v(0, 0, dz) for s in S]; O = []
        for i, s in enumerate(S):
            a = P[max(0, i - 1)]; b = P[min(len(P) - 1, i + 1)]; t = nrm(v(b[0] - a[0], b[1] - a[1], 0)); o = v(-t[1], t[0], 0) * side
            if P[i][1] * side < .004 and h.half(s) < .004: o = v(1. if s > .5 else -1., 0, 0) * min(2.2, 1 / max(.3, abs(o[1]) + .15) + .6)
            O.append(o)
        return P, O
    def rail(h, m, mat, w=None, up=.02, down=.05, out=.02, s0=0., s1=1., n=None, stern=True, dz=0., cr=45):
        """the gunwale: a solid capping over the skin's edge"""
        n = n or seg(24, 9); w = w or h.th + .03; sx = 0.
        for sd in (1, -1):
            P, O = h.edge(n, sd, s0, s1, dz); b = .008 if not LOD else 0
            pr = [(out, -down), (out, up - b), (out - b, up), (-w + b, up), (-w, up - b), (-w, -down * .7)] if not LOD else [(out, -down), (out, up), (-w, up), (-w, -down * .7)]
            Q = [[np.array(p) + o * a + v(0, 0, u) for p, o in zip(P, O)] for a, u in pr]
            for r in Q:
                for q in r: q[1] = max(0., q[1] * sd) * sd
            Q.append(Q[0])
            with m.solid():
                m.grid(Q, mat, cr=cr); m.poly([q[0] for q in Q[:-1]], mat)
                if s1 < 1: m.poly([q[-1] for q in Q[:-1]], mat, flip=True)
        if stern and s0 == 0 and h.half(0) > .05:
            a = h.pt(0, 1.); hw = a[1] + out; nw = h.notch[0] if getattr(h, 'notch', None) else 0
            for y0, y1 in (((-hw + .002, hw - .002),) if not nw else ((-hw + .002, -nw), (nw, hw - .002))): m.box((a[0] - out + (w + out) / 2 - .004, (y0 + y1) / 2, a[2] + (up - down) / 2 + dz), (w + out + .008, y1 - y0, up + down + .002), mat, .008)
    def strip(h, m, mat, k=None, z=None, w=.03, t=.02, s0=0., s1=1., n=None, sides=(1, -1)):
        """a rubbing strake along the skin at the share k of its height (or at the height z below the sheer)"""
        if LOD == 2: return
        n = n or seg(22, 7)
        for sd in sides:
            S = [s0 + (s1 - s0) * q for q in h.ends(n)]; P = [h.at(s, h.top(s) - z, side=sd) if z is not None else h.pt(s, k, side=sd) for s in S]; O = []
            for i in range(len(P)):
                a = P[max(0, i - 1)]; b = P[min(len(P) - 1, i + 1)]; q = nrm(v(b[0] - a[0], b[1] - a[1], 0)); o = v(-q[1], q[0], 0) * sd; O.append(v(1, 0, 0) * t * 0 + (v(1., 0, 0) if h.half(S[i]) < .004 and S[i] > .5 else v(-1., 0, 0) if h.half(S[i]) < .004 else o))
            pr = [(-.01, -w / 2), (t * .75, -w / 2), (t, -w * .2), (t, w * .2), (t * .75, w / 2), (-.01, w / 2)] if not LOD else [(-.01, -w / 2), (t, 0), (-.01, w / 2)]
            m.sweep(P, pr, mat, O, flip=sd > 0, cr=60)
    def inside(h, m, zf, mat, s0, s1, floor=None, ins=None, ribs=None, rib=.42, nf=None, ztop=None, fz=None):
        """the inner skin from the floor up to the gunwale between two stations, the floor, ribs"""
        ins = (h.th if ins is None else ins) + .025 * LOD; n = seg(18, 11 if h.L > 8 else 8); S = h.st(s0, s1, n); fz = fz or h.fz(zf); K = [0, .5, 1] if not LOD else [0, 1]
        for sd in (1, -1):
            P = []
            for s in S:
                z1 = h.top(s) if ztop is None else ztop(s); z0 = min(fz(s), z1 - .01); P.append([h.at(s, lerp(z0, z1, k), ins, sd) for k in K])
            m.grid(P, mat, flip=sd < 0, cr=40)
        if floor:
            nc = nf or seg(6, 1); P = [[lerp(h.at(s, fz(s), ins, -1), h.at(s, fz(s), ins, 1), j / nc) for j in range(nc + 1)] for s in S]; m.grid(P, floor)
        if ribs and not LOD:
            x0 = h.at(s0, zf)[0]; x1 = h.at(s1, zf)[0]; k = max(1, int((x1 - x0) / rib))
            for i in range(1, k):
                s = h.s_of(x0 + (x1 - x0) * i / k, zf + .1)
                for sd in (1, -1):
                    P = [h.at(s, lerp(fz(s), h.top(s) - .03, q), ins, sd) for q in (0, .35, .7, 1)]
                    if P[0][1] * sd < .08: continue
                    G = []
                    for a, dx in ((0, -.014), (.028, -.014), (.028, .014), (0, .014)): G.append([p + v(dx, -sd * a, 0) for p in P])
                    m.grid(G, ribs, flip=sd < 0, cr=30)
    def wall(h, m, s, z0, z1, mat, ins=None, face=1, hole=None, t=.02, top=True):
        """a bulkhead across the boat at a station, facing the bow (1) or the stern (-1)"""
        ins = h.th if ins is None else ins; z0 = max(z0, h.keel(s) + .045); zs = [lerp(z0, z1, i / 4) for i in range(5)] if not LOD else [z0, z1]; x = h.at(s, (z0 + z1) / 2)[0]
        pt = [h.at(s, z, ins) for z in zs] ; o = [v(p[0], -p[1], p[2]) for p in pt]; loop = o + pt[::-1]          # seen from the bow: starboard is on the left
        m.poly(loop, mat, flip=face > 0, holes=[hole] if hole else (), cr=20)
        return x
    def deck(h, m, s0, s1, mat, inner=None, dz=-.012, camber=.04, ins=None, n=None, nc=None, lip=.05, lipmat=None, ends=''):
        """the deck between two stations; inner(s): half width of the opening in it (0: none). A lip goes down round the opening"""
        ins = h.th * .5 if ins is None else ins; n = n or seg(14, 4); S = h.st(s0, s1, n); nc = nc or seg(4, 1)
        zd = lambda s, y: h.top(s) + dz + camber * (1 - min(1., abs(y) / max(.05, h.half(s))) ** 2) * min(1., h.half(s) / (h.B / 2) * 1.4)
        def P(s, y): return v(h.x(s, 1.), y, zd(s, y))
        for sd in (1, -1):
            G = []
            for s in S: e = max(0., h.half(s) - ins); i = min(e, inner(s) if inner else 0.); G.append([P(s, sd * lerp(i, e, j / nc)) for j in range(nc + 1)])
            m.grid(G, mat, flip=sd < 0, cr=40)
            if inner and lip: m.grid([[P(s, sd * min(inner(s), max(0., h.half(s) - ins))) - v(0, 0, lip), P(s, sd * min(inner(s), max(0., h.half(s) - ins)))] for s in S], lipmat or mat, flip=sd < 0, cr=40)
        for q, face in ((s0, -1), (s1, 1)):       # the edge of the deck where it stops over the open boat
            if ('0' if face < 0 else '1') not in ends: continue
            w = max(0., h.half(q) - ins); y = [lerp(-w, w, j / (nc * 2)) for j in range(nc * 2 + 1)]; m.grid([[P(q, a) - v(0, 0, lip + .02), P(q, a)] for a in y], lipmat or mat, flip=face < 0, cr=40)
        h.zd = zd; return zd

    def well(h, m, sa, sb, w, zf, mat, floor=None, n=None, zt=None, lip=.03, nf=None):
        """a moulded cockpit: upright sides from the deck's opening (half width w(s)) to the floor, closed at both ends"""
        n = n or seg(16, 5); S = h.st(sa, sb, n); zt = zt or (lambda s: h.top(s) - lip); nf = nf or seg(6, 1); f = lambda s: max(zf, h.kx(h.x(s, 1.)) + .06); K = (0, .5, 1)
        def y(s, z, k): return max(0., min(w(s) - .03 * (1 - min(1, k * 2)), h.yx(h.x(s, 1.), z, .035)))
        def R(s, sd): return [v(h.x(s, 1.), sd * y(s, lerp(f(s), zt(s), k), k), lerp(f(s), zt(s), k)) for k in K]
        for sd in (1, -1): m.grid([R(s, sd) for s in S], mat, flip=sd < 0, cr=40)
        m.grid([[lerp(R(s, -1)[0], R(s, 1)[0], j / nf) for j in range(nf + 1)] for s in S], floor or mat)
        for s, fc in ((sa, 1), (sb, -1)): a = R(s, -1); b = R(s, 1); m.poly([a[0], b[0], b[1], b[2], a[2], a[1]], mat, flip=fc < 0, cr=20)
def house(m, lo, top, mat, wins={}, inner=None, t=.03, back=True, front=True, frame=None, inside=True, thick=None):
    """a cabin: lo and top = its corners on the port side from the front to the back (starboard is the mirror image). wins: 0, 1, .. the side panels, 'front', 'back'"""
    mi = lambda p: (p[0], -p[1], p[2]); n = len(lo); fl = lambda L: [(1 - w[2], w[1], 1 - w[0], w[3]) + tuple(w[4:]) for w in L]
    for i in range(n - 1):
        W = wins.get(i, []); m.panel(lo[i], lo[i + 1], top[i + 1], top[i], mat, W, t, inner, frame); m.panel(mi(lo[i + 1]), mi(lo[i]), mi(top[i]), mi(top[i + 1]), mat, fl(W), t, inner, frame)
    if front and lo[0][1] > .01: m.panel(mi(lo[0]), lo[0], top[0], mi(top[0]), mat, wins.get('front', []), t, inner, frame)
    for i in range(n):        # the posts at the corners
        if i == 0 and lo[0][1] < .02 or LOD: continue
        for q in (lambda p: np.array(p, float), lambda p: np.array(mi(p), float)): a, b = q(lo[i]), q(top[i]); d = nrm(v(np.mean([p[0] for p in lo]) - a[0], -a[1], 0)) * t * .55; m.tube([a + d, b + d], t * .62, mat, 6, caps=False)
    if not back and not LOD:        # the edge of the walls where they stop
        a, d = (np.array(p, float) for p in (lo[-1], top[-1])); i = v(0, t, 0); m.quad(a, a - i, d - i, d, mat, cr=20); a, d = (np.array(mi(p), float) for p in (lo[-1], top[-1])); m.quad(a + i, a, d, d + i, mat, cr=20)
    if back: m.panel(lo[-1], mi(lo[-1]), mi(top[-1]), top[-1], mat, wins.get('back', []), t, inner, frame)
def roof(m, top, mat, over=.05, thick=.05, camber=.06, under=None, front=None, back=None):
    """a roof over a house: rounded edges, higher in the middle. front, back: how far it reaches beyond the walls there"""
    P = [np.array(p, float) for p in top]; L = P + [v(p[0], -p[1], p[2]) for p in P[::-1] if p[1] > .01]; c = np.mean([p[:2] for p in L], 0); xs = [p[0] for p in L]; a, b = min(xs), max(xs); front = over if front is None else front; back = over if back is None else back
    def ring(k, dz, ins=0.):
        o = []
        for p in L:
            x = p[0] + (front * ss(.0, .5, (p[0] - c[0]) / (b - c[0] + 1e-6)) if p[0] > c[0] else -back * ss(0, .5, (c[0] - p[0]) / (c[0] - a + 1e-6))); y = p[1] + math.copysign(over, p[1]) * min(1, abs(p[1]) * 8); d = np.array([x, y]) - c; l = np.linalg.norm(d); d = d * max(0, (l - ins) / (l + 1e-9)) * k; o.append((c[0] + d[0], c[1] + d[1], p[2] + dz))
        return o
    e = .018 if not LOD else 0; R = [ring(1, 0), ring(1, thick - e), ring(1, thick, e), ring(.90, thick + camber * .35), ring(.55, thick + camber * .85), ring(.12, thick + camber)] if not LOD else [ring(1, 0), ring(1, thick), ring(.5, thick + camber)]
    k = len(R[0]); q = 1 if sum(R[0][i][0] * R[0][(i + 1) % k][1] - R[0][(i + 1) % k][0] * R[0][i][1] for i in range(k)) > 0 else -1; R = [r[::q] for r in R]
    m.grid([[r[i] for r in R] for i in range(k)], mat, closed=True, cr=50); m.poly(R[-1], mat, cr=50); m.poly(R[0], under or mat, flip=True, cr=30)
