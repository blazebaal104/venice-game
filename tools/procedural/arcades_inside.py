"""Bare faces of three older models given what belongs there. What one sees through the arches of the Libreria and of the Prigioni on the Molo: walls of stone and plaster with pilasters, doors and shop windows, ribs under the ceiling, lanterns -
in place of the bare grey boxes of the two models. Changes assets/landmarks/{piazza,ducale}*.mesh in place, once (a mesh already done is left alone). Usage: python3 arcades_inside.py ASSETS"""
import sys, os, math, struct, zlib, numpy as np
A = os.path.join(sys.argv[1], 'landmarks'); MARK = .7331      # in the uv of what is added here
def read(p): b = zlib.decompress(open(p, 'rb').read()); n = struct.unpack('>i', b[:4])[0]; return np.frombuffer(b[4:4 + n * 48], '>f4').reshape(n // 3, 3, 12).astype(np.float32)
def write(p, a): open(p, 'wb').write(zlib.compress(struct.pack('>i', a.size // 12) + a.reshape(-1, 12).astype('>f4').tobytes(), 9))
STONE, PLASTER, WOOD = 15., 2., 28.
def box(o, u, v, u0, u1, v0, v1, z0, z1, m, col, out):
    """u along the wall, v into the arcade from it"""
    P = lambda a, b, z: np.array([o[0] + u[0] * a + v[0] * b, o[1] + u[1] * a + v[1] * b, z]); c = [P(a, b, z) for z in (z0, z1) for a, b in ((u0, v0), (u1, v0), (u1, v1), (u0, v1))]; mid = np.mean(c, 0)
    for f in ((0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7), (4, 5, 6, 7), (0, 3, 2, 1)):
        q = [c[i] for i in f]; n = np.cross(q[1] - q[0], q[2] - q[0]); n /= np.linalg.norm(n)
        if n @ (np.mean(q, 0) - mid) < 0: q = q[::-1]; n = -n
        for t in ((0, 1, 2), (0, 2, 3)): out.append([[*q[i], *n, MARK, 0., m, *col] for i in t])
def paint(a, q, m, col): a[q, :, 8] = m; a[q, :, 9:12] = col
done = lambda a: bool((abs(a[:, 0, 6] - MARK) < 1e-4).any() or (a[:, 0, 8] == 277.).any())
G = 1.10
# ---- the Libreria: the wall at w, its normal n into the passage, t along it towards the Molo
w = np.array([27.34, -52.89]); n = np.array([.9292, .3697]); n /= np.linalg.norm(n); t = np.array([n[1], -n[0]])
for name in ('piazza.mesh', 'piazza_lod.mesh'):
    p = os.path.join(A, name); a = read(p).copy()
    if done(a): print(name, 'already done'); continue
    P = a[:, :, :3]; d = (P[:, :, :2] - w) @ n; l = (P[:, :, :2] - w) @ t; z = P[:, :, 2]; N = a[:, 0, 3:6]; kit = (a[:, 0, 8] >= 200) & (a[:, 0, 8] < 260); inside = (l.max(1) > -62) & (l.min(1) < 29) & (z.max(1) < 6.75) & kit
    wall = inside & (abs(d).max(1) < .12) & (N[:, :2] @ n > .99); top = inside & (N[:, 2] < -.95) & (z.min(1) > 6.2) & (d.min(1) > -.3) & (d.max(1) < 6.2); rest = inside & ~wall & ~top & (d.min(1) > .1) & (d.max(1) < 5.35) & (N[:, 2] < .5)
    L0, L1 = float(l[wall].min()), float(l[wall].max()); print(name, wall.sum(), top.sum(), rest.sum(), 'along', round(L0, 1), round(L1, 1))
    paint(a, wall, PLASTER, (.44, .36, .27)); paint(a, top, PLASTER, (.36, .31, .25)); paint(a, rest, 277., (1.25, 1.12, .95)); out = []; B = 3.91; k = 0; x = 26.6
    while x > max(L0, -62) + .5:
        if name == 'piazza.mesh':
            box(w, t, n, x - .30, x + .30, 0, .20, G - .1, 5.45, STONE, (.64, .60, .53), out); box(w, t, n, x - .38, x + .38, 0, .28, 5.45, 5.72, STONE, (.85, .80, .70), out); box(w, t, n, x - .38, x + .38, 0, .26, G - .1, G + .35, STONE, (.70, .66, .58), out)
        box(w, t, n, x - .26, x + .26, 0, 4.5, 5.85, 6.5, STONE, (.60, .56, .49), out)          # the rib across
        m = x - B / 2
        if name == 'piazza.mesh' and m > L0 + 2:
            s = .33 if k % 3 == 1 else .22; box(w, t, n, m - 1.32, m + 1.32, 0, .10, G - .1, G + 3.45, STONE, (.68, .64, .56), out); box(w, t, n, m - 1.12, m + 1.12, .02, .13, G, G + 3.25, WOOD, (s * 1.3, s * .85, s * .6), out)      # frame, shop front
            for q in (-1, 1): box(w, t, n, m + q * .55 - .46, m + q * .55 + .46, .03, .15, G + .62, G + 2.45, -2.2, (.055, .05, .045), out)
            box(w, t, n, m - 1.0, m + 1.0, .03, .15, G + 2.58, G + 3.12, -2.2, (.055, .05, .045), out)
            if k % 2 == 0: box(w, t, n, m - .015, m + .015, 2.2, 2.23, 5.0, 6.5, -1.2, (.03, .03, .03), out); box(w, t, n, m - .15, m + .15, 2.07, 2.37, 4.5, 4.98, -2.2, (.55, .48, .36), out)
        x -= B; k += 1
    a = np.concatenate([a, np.array(out, np.float32)]); write(p, a); print(name, len(out), 'more triangles')
# ---- the Prigioni: seven arches, a wall 4.5 m behind them
g = math.radians(-3.35); u = np.array([math.cos(g), math.sin(g)]); v = np.array([-math.sin(g), math.cos(g)]); o = np.array([84.5, -.9]) + v * 4.5
for name in ('ducale.mesh', 'ducale_lod.mesh', 'ducale_lod2.mesh', 'ducale_lod3.mesh'):
    p = os.path.join(A, name); a = read(p).copy()
    if done(a): print(name, 'already done'); continue
    P = a[:, :, :3]; d = (P[:, :, :2] - o) @ v; l = (P[:, :, :2] - o) @ u; q = (abs(d).max(1) < .25) & (a[:, 0, 3:5] @ v < -.98) & (l.min(1) > -.6) & (l.max(1) < 36) & (P[:, :, 2].max(1) < 6.9); print(name, q.sum())
    paint(a, q, PLASTER, (.36, .29, .22)); out = []
    for k in range(7):
        c = 2.5 + 5 * k; full = name == 'ducale.mesh'; door = k % 2 == 0; z0, z1, hw = (G - .1, G + 2.75, .78) if door else (G + 1.15, G + 2.75, .62)
        box(o, u, -v, c - hw - .20, c + hw + .20, 0, .12, z0 - (0 if door else .2), z1 + .22, STONE, (.64, .60, .53), out); box(o, u, -v, c - hw, c + hw, .02, .16, z0, z1, WOOD if door else -1.3, (.26, .17, .11) if door else (.03, .032, .035), out)
        if full:
            if not door: [box(o, u, -v, c - hw + (j + .5) * hw / 3 - .02, c - hw + (j + .5) * hw / 3 + .02, .16, .20, z0, z1, -1.3, (.05, .045, .04), out) for j in range(6)]; [box(o, u, -v, c - hw, c + hw, .16, .21, z0 + j * .42, z0 + j * .42 + .04, -1.3, (.05, .045, .04), out) for j in (1, 2, 3)]
            box(o, u, -v, c + 2.5 - .3, c + 2.5 + .3, 0, .16, G - .1, 5.9, STONE, (.56, .52, .45), out)
    a = np.concatenate([a, np.array(out, np.float32)]); write(p, a); print(name, len(out), 'more triangles')
# ---- the back and the end of the Lido's fuel station, which were bare: metal panels, a door, windows with bars, a cooler, a lamp, notices
GREY, DARK, GLASS, FRAME = (-1.35, (.55, .56, .56)), (-1.2, (.10, .11, .12)), (-1.9, (.035, .045, .05)), (-1.4, (.13, .20, .26))
for name in ('fuel_lido.mesh', 'fuel_lido_lod.mesh', 'fuel_lido_lod2.mesh'):
    p = os.path.join(A, name); a = read(p).copy()
    if done(a): print(name, 'already done'); continue
    out = []; full = name == 'fuel_lido.mesh'; Z0, Z1 = .6, 3.6
    for o, u, v, L, doors, wins in ((np.array([-13., 7.6]), np.array([0., -1.]), np.array([-1., 0.]), 4.4, (.75,), (2.85,)), (np.array([6.8, 7.6]), np.array([-1., 0.]), np.array([0., 1.]), 19.8, (5.0, 14.6), (2.2, 7.9, 11.2, 17.6))):
        B = lambda u0, u1, d, z0, z1, m: box(o, u, v, u0, u1, 0, d, z0, z1, m[0], m[1], out)
        B(0, L, .02, Z0, Z0 + .30, (-1.2, (.20, .20, .19))); B(0, L, .03, Z1 - .34, Z1 - .26, FRAME)
        if full: [B(x - .012, x + .012, .012, Z0 + .3, Z1 - .34, (-1.2, (.34, .35, .35))) for x in np.arange(1.1, L - .3, 1.1)]
        for x in doors: B(x - .52, x + .52, .05, Z0, Z0 + 2.12, FRAME); B(x - .44, x + .44, .065, Z0 + .04, Z0 + 2.04, (-1.3, (.22, .33, .40))); full and (B(x + .30, x + .38, .11, Z0 + 1.0, Z0 + 1.04, GREY), B(x - .25, x + .25, .072, Z0 + 1.35, Z0 + 1.85, GLASS), B(x - .14, x + .14, .17, Z0 + 2.28, Z0 + 2.40, (-1.2, (.9, .85, .6))))
        for x in wins:
            B(x - .80, x + .80, .05, Z0 + 1.05, Z0 + 2.10, FRAME); B(x - .73, x + .73, .06, Z0 + 1.12, Z0 + 2.03, GLASS)
            if full: [B(x + q - .010, x + q + .010, .10, Z0 + 1.08, Z0 + 2.07, DARK) for q in np.arange(-.65, .7, .13)]; B(x - .84, x + .84, .13, Z0 + .98, Z0 + 1.05, GREY)
        x = wins[0] + 1.25 if L > 5 else 4.05; full and (B(x - .02, x + .02, .06, Z0 + .3, Z1 - .3, GREY), B(x - .34, x + .30, .32, Z0 + 1.95, Z0 + 2.42, GREY) if L > 5 else B(x - .20, x + .20, .16, Z0 + 1.1, Z0 + 1.65, GREY))
        full and [B(q - .15, q + .15, .008, Z0 + 1.25, Z0 + 1.68, (-1.1, c)) for q, c in ((1.62, (.72, .69, .60)), (1.62 + (3.4 if L > 5 else 9), (.55, .14, .10))) if q < L]
    a = np.concatenate([a, np.array(out, np.float32)]); write(p, a); print(name, len(out), 'more triangles')
