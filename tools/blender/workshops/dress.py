"""Dressing a workshop: props stood along the walls wherever the floor is free (ray casts against the artist's geometry
plus an occupancy grid of what has been placed), things hung on the walls, stains, puddles and scuffs on the free floor,
cables, lights from the roof. Everything goes through the lib accumulators."""
import math, random
from mathutils import Vector
import bpy
from lib import *
import props as P

CELL = 0.1
class Grid:
    def __init__(self): self.occ = set()
    def cells(self, cx, cy, rz, w, d, margin=0.06):
        c, s = math.cos(rz), math.sin(rz); out = []
        nx = int((w + 2 * margin) / CELL) + 1; ny = int((d + 2 * margin) / CELL) + 1
        for i in range(nx + 1):
            for j in range(ny + 1):
                lx = -w / 2 - margin + i * (w + 2 * margin) / nx; ly = -margin + j * (d + 2 * margin) / ny
                out.append((int(math.floor((cx + lx * c - ly * s) / CELL)), int(math.floor((cy + lx * s + ly * c) / CELL))))
        return out
    def free(self, cells): return not any(k in self.occ for k in cells)
    def mark(self, cells): self.occ.update(cells)
    def mark_rect(self, x0, y0, x1, y1):
        for i in range(int(math.floor(min(x0, x1) / CELL)), int(math.floor(max(x0, x1) / CELL)) + 1):
            for j in range(int(math.floor(min(y0, y1) / CELL)), int(math.floor(max(y0, y1) / CELL)) + 1): self.occ.add((i, j))

class Dresser:
    def __init__(self, floor_z, seed=1):
        self.g = Grid(); self.fz = floor_z; self.R = random.Random(seed)
        self.dg = bpy.context.evaluated_depsgraph_get(); self.sc = bpy.context.scene
    def reserve(self, x0, y0, x1, y1): self.g.mark_rect(x0, y0, x1, y1)
    def ray_floor_ok(self, x, y, clear=2.3):
        hit, loc, nrm, *_ = self.sc.ray_cast(self.dg, Vector((x, y, self.fz + clear)), Vector((0, 0, -1)), distance=clear + 0.6)
        return hit and abs(loc.z - self.fz) < 0.08 and nrm.z > 0.85
    def footprint_ok(self, cx, cy, rz, w, d, clear=2.3):
        c, s = math.cos(rz), math.sin(rz)
        n_ = max(2, int(w / 0.3)); m_ = max(2, int(d / 0.3))
        for i in range(n_ + 1):
            for j in range(m_ + 1):
                lx = -w / 2 + w * i / n_; ly = 0.12 + (d - 0.12) * j / m_
                if not self.ray_floor_ok(cx + lx * c - ly * s, cy + lx * s + ly * c, clear): return False
        return True
    def wall_ok(self, x, y, nx, ny, z, depth=0.35):
        """something to hang on: a wall right behind (x, y) at height z, nothing in front of it"""
        o = Vector((x + nx * depth, y + ny * depth, z)); d = Vector((-nx, -ny, 0))
        hit, loc, nrm, *_ = self.sc.ray_cast(self.dg, o, d, distance=depth + 0.2)
        return hit and (loc - o).length > depth - 0.06 and (loc - o).length < depth + 0.08
    def run(self, p0, p1, n, names, gap=0.25, clear=2.3, step=0.15, start=0.2, jitter=0.0):
        """stands props [names] along the wall from p0 to p1 (the line of the wall's face), n the room side"""
        p0 = Vector((p0[0], p0[1])); p1 = Vector((p1[0], p1[1])); L = (p1 - p0).length; t = (p1 - p0) / L
        nx, ny = n; rz = math.atan2(ny, nx) - math.pi / 2
        pos = start; placed = []
        for nm in names:
            w, d, h, fn = P.PROPS[nm]
            clr = h + 0.1
            pos0 = pos
            while pos + w <= L:
                c = p0 + t * (pos + w / 2)
                cells = self.g.cells(c.x + nx * 0.02, c.y + ny * 0.02, rz, w, d)
                if self.g.free(cells) and self.footprint_ok(c.x + nx * 0.02, c.y + ny * 0.02, rz, w, d, clr):
                    TIER[0] = 'core' if w * h > 2.5 else 'detail'
                    with place(c.x + nx * 0.02, c.y + ny * 0.02, self.fz, rz): fn()
                    TIER[0] = 'core'
                    self.g.mark(cells); placed.append((nm, c.x, c.y)); pos += w + gap + self.R.random() * jitter
                    break
                pos += step
            else:
                pos = pos0
        print('  run', [p[0] for p in placed], 'of', names, flush=True)
        return placed
    def hang(self, p0, p1, n, items, z, every=2.6, start=0.6):
        """wall items (functions building at z=0) hung at height z along the wall where there is wall"""
        p0 = Vector((p0[0], p0[1])); p1 = Vector((p1[0], p1[1])); L = (p1 - p0).length; t = (p1 - p0) / L
        nx, ny = n; rz = math.atan2(ny, nx) - math.pi / 2
        pos = start; k = 0
        while pos < L - 0.3 and k < len(items):
            c = p0 + t * pos
            if self.wall_ok(c.x, c.y, nx, ny, self.fz + z):
                TIER[0] = 'detail'
                with place(c.x + nx * 0.01, c.y + ny * 0.01, self.fz + z, rz): items[k]()
                TIER[0] = 'core'
                k += 1; pos += every
            else: pos += 0.3
    def floor_marks(self, x0, y0, x1, y1, n=12, puddles=2, seed=5):
        """oil stains, scuffs, a few puddles on the free floor"""
        rnd = random.Random(seed); k = 0; tries = 0; TIER[0] = 'detail'
        while k < n and tries < n * 20:
            tries += 1
            x = rnd.uniform(x0, x1); y = rnd.uniform(y0, y1)
            if not self.ray_floor_ok(x, y, 0.5): continue
            r = rnd.uniform(0.12, 0.45)
            if not all(self.ray_floor_ok(x + dx, y + dy, 0.5) for dx, dy in ((r, 0), (-r, 0), (0, r), (0, -r))): continue
            if k < puddles: decal('puddle', (x, y), r * 1.4, self.fz + 0.005, 18, seed=k, squash=rnd.uniform(0.4, 0.9), rot=rnd.uniform(0, 3))
            elif k % 3 == 0: decal('concrete_oily', (x, y), r * 1.8, self.fz + 0.004, 18, seed=k, squash=rnd.uniform(0.3, 0.6), rot=rnd.uniform(0, 3))
            else: decal('stain', (x, y), r, self.fz + 0.0045, 16, seed=k, squash=rnd.uniform(0.4, 1.0), rot=rnd.uniform(0, 3))
            k += 1
        TIER[0] = 'core'
    def edge_line(self, x0, x1, y, w=0.08):
        """the yellow safety line along the basin edge"""
        n = max(1, int(abs(x1 - x0) / 0.5))
        quad_grid('hazard', (x0, y - w / 2, self.fz + 0.004), (x1 - x0, 0, 0), (0, w, 0), n, 1)

    def island(self, x0, y0, x1, y1, names, step=0.25, rots=(0.0, math.pi)):
        """free-standing props on the open floor of the rectangle, wherever they fit"""
        got = []
        for nm in names:
            w, dd, h, fn = P.ISLANDS[nm]
            done = False
            ys = [y0 + dd / 2 + k * step for k in range(int((y1 - y0 - dd) / step) + 1)]
            xs = [x0 + w / 2 + k * step for k in range(int((x1 - x0 - w) / step) + 1)]
            self.R.shuffle(xs)
            for x in xs:
                for y in ys:
                    for rz in rots:
                        # footprint centred on (x, y): the frame's origin at the back edge
                        ox = x + math.sin(rz) * dd / 2; oy = y - math.cos(rz) * dd / 2
                        cells = self.g.cells(ox, oy, rz, w, dd, margin=0.25)
                        if self.g.free(cells) and self.footprint_ok(ox, oy, rz, w, dd, h + 0.1):
                            TIER[0] = 'core' if w * h > 2.5 else 'detail'
                            with place(ox, oy, self.fz, rz): fn()
                            TIER[0] = 'core'
                            self.g.mark(cells); got.append(nm); done = True; break
                    if done: break
                if done: break
        print('  island', got, 'of', names, flush=True)
        return got

SHAFTS = []
def shaft(apex, base, r, k=1.0):
    SHAFTS.append((apex, base, r, k))
def write_shafts(path):
    import numpy as np, struct, zlib
    sh = []
    for (apex, base, r, k) in SHAFTS:
        apex = Vector(apex); base = Vector(base); d = (base - apex).normalized()
        ref = Vector((0, 0, 1)) if abs(d.z) < 0.9 else Vector((1, 0, 0)); nn = d.cross(ref).normalized(); bb = d.cross(nn)
        for i in range(12):
            a0 = 2 * math.pi * i / 12; a1 = 2 * math.pi * (i + 1) / 12
            q0 = base + r * (math.cos(a0) * nn + math.sin(a0) * bb); q1 = base + r * (math.cos(a1) * nn + math.sin(a1) * bb)
            for (p, t_) in ((apex, 1.0), (q0, 0.0), (q1, 0.0)):
                sh.append([p.x, p.y, p.z, 0, 0, 1, 0, t_ * k, 100.0, 1.0, 0.9, 0.7])
    a = np.array(sh, np.float32).reshape(-1, 12)
    open(path, 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9))
    SHAFTS.clear()
