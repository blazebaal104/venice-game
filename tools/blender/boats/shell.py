"""Rounded deckhouses for the boat models: a loft of sections along x with tumblehome sides, rounded roof edges and a
crowned top, corners rounded in plan, and an optional raked front (the roof sweeps down into a sloping windscreen).
Also: window panes that follow the surface, the prisms used to cut window pockets (exact boolean in Blender),
gaskets and mullions. Same conventions as taxi_geo: +X forward, +Z up, metres."""
import math
from taxi_geo import Part, tube, rounded_rect, lerp, clamp


def _f(v):
    return v if callable(v) else (lambda x, v=v: v)


class Shell:
    def __init__(s, name, x0, x1, w, z0, H, mat, R=0.12, crown=0.05, tumble=0.05, aft=(0.3, 0.3), fore=(0.3, 0.3),
                 rake=None, rake_aft=None, top_mat=None, n=(56, 12)):
        s.name = name; s.x0 = x0; s.x1 = x1; s.w = _f(w); s.z0 = _f(z0); s.H0 = _f(H); s.mat = mat
        s.R = R; s.crown = crown; s.tumble = tumble; s.aft = aft; s.fore = fore
        s.rake = rake; s.rake_aft = rake_aft; s.top_mat = top_mat or mat; s.n = n
        s.windows = []          # (kind, data) filled by the window helpers

    # ---- shape
    def wc(s, x):
        w = s.w(x)
        for xe, (rx, ry), sgn in ((s.x0, s.aft, 1), (s.x1, s.fore, -1)):
            if rx <= 0: continue
            d = (xe + sgn * rx - x) * sgn / rx
            if d > 0:
                d = min(d, 1.0); w -= ry * (1 - math.sqrt(max(0.0, 1 - d * d)))
        return max(w, 0.02)

    def H(s, x):
        h = s.H0(x)
        if s.rake:
            xs, zl = s.rake; t = clamp((x - xs) / (s.x1 - xs), 0, 1)
            h = lerp(h, zl, 1 - math.cos(t * math.pi / 2))
        if s.rake_aft:
            xs, zl = s.rake_aft; t = clamp((xs - x) / (xs - s.x0), 0, 1)
            h = lerp(h, zl, 1 - math.cos(t * math.pi / 2))
        return h

    def tb(s, x):          # tumblehome, never more than a fifth of the half width (narrow noses stay convex)
        return min(s.tumble, 0.2 * s.wc(x))

    def r(s, x):
        return max(0.01, min(s.R, 0.45 * (s.H(x) - s.z0(x)), 0.4 * (s.wc(x) - s.tb(x))))

    def yc(s, x):
        return max(0.0, s.wc(x) - s.tb(x) - s.r(x))

    def side_y(s, x, z):
        w = s.wc(x); z0 = s.z0(x); zt = s.H(x) - s.r(x)
        f = clamp((z - z0) / max(zt - z0, 1e-3), 0, 1)
        return w - s.tb(x) * f ** 1.5

    def roof_z(s, x, y):
        yc = s.yc(x); r = s.r(x); H = s.H(x)
        if abs(y) <= yc: return H + s.crown * (1 - (y / yc) ** 2)
        a = math.acos(clamp((abs(y) - yc) / r, -1, 1))
        return H - r + r * math.sin(a)

    def section(s, x, lod):
        w = s.wc(x); z0 = s.z0(x); H = s.H(x); r = s.r(x); zt = H - r; tb = s.tb(x)
        ns, na, nc = (5, 7, 7) if lod == 'hi' else (1, 2, 2)
        half = []
        for k in range(ns + 1):
            f = k / ns; half.append((w - tb * f ** 1.5, z0 + (zt - z0) * f))
        cy = max(1e-3, w - tb - r)
        for k in range(1, na + 1):
            a = 0.5 * math.pi * k / na; half.append((cy + r * math.cos(a), zt + r * math.sin(a)))
        for k in range(1, nc + 1):
            y = cy * (1 - k / nc); half.append((y, H + s.crown * (1 - (y / cy) ** 2) if cy > 1e-3 else H))
        ring = half + [(-y, z) for (y, z) in reversed(half[:-1])]
        s._ns = ns; s._na = na; s._m = len(ring)
        return [(x, y, z) for (y, z) in ring]

    def xs(s, lod):
        n = s.n[0] if lod == 'hi' else s.n[1]
        L = s.x1 - s.x0
        return [s.x0 + L * (0.55 * i / n + 0.45 * (0.5 - 0.5 * math.cos(math.pi * i / n))) for i in range(n + 1)]

    def part(s, lod):
        p = Part(s.name, sharp=55.0)
        xs = s.xs(lod)
        secs = [s.section(x, lod) for x in xs]
        m = s._m; ns = s._ns
        # ring index: 0..ns side (port), then arc, then crown ... mirrored; top faces are those above the side
        nside = ns
        def mat(r, i):
            j = min(i, m - 1 - i - 1) if i < m - 1 else 0
            return s.mat if (j < nside or i >= m - 1) else s.top_mat
        base = p.grid(secs, mat, closed_u=True)
        p.face([base + j for j in range(m)][::-1], s.mat)
        p.face([base + (len(xs) - 1) * m + j for j in range(m)], s.mat)
        p.closed = True
        return p

    # ---- windows
    def side_windows(s, ranges, zlo, zhi, rc, lod, inset=0.022, mullion=None, depth=0.05):
        """rounded windows on both sides; returns (glass part, cutter part, gasket part)"""
        g = Part(s.name + '_glass', sharp=60.0); cut = Part(s.name + '_cut', smooth=False); gk = Part(s.name + '_gasket', sharp=60.0)
        nx = 14 if lod == 'hi' else 3
        for (a, b) in ranges:
            hh = (zhi - zlo) / 2; zc = (zlo + zhi) / 2
            xs = [a + (b - a) * (0.5 - 0.5 * math.cos(math.pi * i / nx)) for i in range(nx + 1)]
            rows = []
            zfs = (-1.0, -0.5, 0.0, 0.5, 1.0) if lod == 'hi' else (-1.0, 1.0)
            for zf in zfs:
                row = []
                for x in xs:
                    d = max(0.0, max(a + rc - x, x - (b - rc)) / rc)
                    hz = hh - rc * (1 - math.sqrt(max(0.0, 1 - min(d, 1) ** 2)))
                    z = zc + zf * hz
                    row.append((x, s.side_y(x, z) - inset, z))
                rows.append(row)
            g.grid(rows, lambda r, i: 'glass', flip=True)
            if mullion is not None and lod == 'hi':
                zm = mullion
                tube('', [(x, s.side_y(x, zm) - inset + 0.012, zm) for x in xs], 0.018, 'gasket', 5, part=gk)
            out = rounded_rect((a + b) / 2, zc, (b - a) / 2, hh, rc, 5 if lod == 'hi' else 2)
            if lod == 'hi':        # rubber gasket round the opening
                tube('', [(u, s.side_y(u, v) + 0.002, v) for (u, v) in out], 0.016, 'gasket', 5, closed=True, part=gk)
            yin = min(s.side_y(x, z) for x in (a, (a + b) / 2, b) for z in (zlo, zhi)) - depth
            for sg in (1, -1):
                A = [(u, sg * yin, v) for (u, v) in out]; B = [(u, sg * (s.wc((a + b) / 2) + 0.8), v) for (u, v) in out]
                prism(cut, A, B)
        g.mirror_y(); gk.mirror_y()
        return g, cut, gk

    def end_windows(s, panes, zlo, zhi, rc, lod, front=True, depth=0.05):
        """windows in the vertical front (or aft) cap: panes = [(y0, y1)]"""
        g = Part(s.name + '_eglass', smooth=False); cut = Part(s.name + '_ecut', smooth=False)
        xe = s.x1 if front else s.x0; sx = 1 if front else -1
        for (a, b) in panes:
            out = rounded_rect((a + b) / 2, (zlo + zhi) / 2, (b - a) / 2, (zhi - zlo) / 2, rc, 5 if lod == 'hi' else 2)
            g.poly([(xe - sx * 0.022, u, v) for (u, v) in out], 'glass', flip=not front)
            A = [(xe - sx * depth, u, v) for (u, v) in out]; B = [(xe + sx * 0.8, u, v) for (u, v) in out]
            prism(cut, A, B)
        return g, cut

    def slope_windows(s, panes, xa, xb, lod, frame=True):
        """panes on the raked front (the swept-down roof): panes = [(y0, y1)] across, between xa and xb"""
        g = Part(s.name + '_sglass', sharp=60.0); fr = Part(s.name + '_sframe', sharp=70.0)
        nx, ny = (8, 6) if lod == 'hi' else (2, 2)
        for (a, b) in panes:
            rows = []
            for i in range(nx + 1):
                x = xa + (xb - xa) * i / nx
                rows.append([(x, a + (b - a) * j / ny, s.roof_z(x, a + (b - a) * j / ny) + 0.012) for j in range(ny + 1)])
            g.grid(rows, lambda r, i: 'glass', flip=True)
            if frame:
                ring = [r[0] for r in rows] + rows[-1][1:] + [r[-1] for r in reversed(rows)][1:] + rows[0][::-1][1:]
                ring = [(p[0], p[1], p[2] + 0.006) for p in ring]
                tube('', ring, 0.022, 'gasket', 5 if lod == 'hi' else 3, closed=True, part=fr)
        return g, fr


def _vol(V, faces):
    v = 0.0
    for f in faces:
        a = V[f[0]]
        for i in range(1, len(f) - 1):
            b, c = V[f[i]], V[f[i + 1]]
            v += (a[0] * (b[1] * c[2] - b[2] * c[1]) - a[1] * (b[0] * c[2] - b[2] * c[0]) + a[2] * (b[0] * c[1] - b[1] * c[0])) / 6
    return v

def prism(p, A, B):
    """closed prism between two parallel outlines, faces turned outward (exact booleans need consistent normals)"""
    ia = [p.add_v(q) for q in A]; ib = [p.add_v(q) for q in B]; n = len(A)
    faces = [ia[::-1], ib] + [(ia[k], ia[(k + 1) % n], ib[(k + 1) % n], ib[k]) for k in range(n)]
    if _vol(p.v, faces) < 0: faces = [f[::-1] for f in faces]
    for f in faces: p.face(f, 'cut')
    p.closed = True
