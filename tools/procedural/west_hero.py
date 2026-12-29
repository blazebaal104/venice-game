"""Hand-placed hero structures for west Venice (Tronchetto / P.le Roma / Santa Croce), phases D+E.

Why this exists: tools/place_bridges.py only sees highway bridge ways, so the railway was missing,
the Santa Croce interchange component (branching, order() -> None) collapsed to its diameter chord
(a straight ribbon slab across the lagoon), and road bridges got the masonry footbridge kit.
This script replaces those slabs in the west zone with structures placed by hand following the
satellite/street references (reference board 2026-12-17):

  * Ponte della Liberta: separate parallel road and rail decks on piers, brick arch rail viaduct
    at the Venice end, guardrails, lane markings, catenary portals, median lighting, cycleway.
  * Tronchetto bridge + People Mover elevated guideway (Tronchetto - Marittima - P.le Roma)
    with pylons, station canopies and a vehicle.
  * P.le Roma: curved elevated ramps, bus/coach apron with shelters and coach rows.
  * Santa Lucia station + rail throat: 25 buffer-end tracks fanning to the causeway pair,
    open west platforms and sawtooth canopies over the centre/east islands, trains at the
    platforms (blue regional / silver / red-white high-speed), buffer stops, catenary
    portals and platform cantilevers, the Sala Blu station wing, concourse, rusty ballast.
  * Tronchetto parking: open-deck garage with cylindrical helical ramp, solar roof strips,
    instanced-style parked car rows (merged, varied colours) on decks and surface lots.
  * Cruise/port aprons: car rows, containers, portal cranes, lighting masts, fences, shelters.

Output: chunked landmark meshes (assets/landmarks/west_*.mesh + _lod.mesh for Semplice/far),
west_blocks.txt (boat collision boxes for piers/abutments/pylons in the water) and
west_decks.txt (camera deck segments: x y rotDeg halfLen halfWidth undersideZ topZ).
Chunks are ~450 m so landmark culling/LOD in GameRenderer stays cheap; one draw per chunk.
All geometry is procedural (meshlib), materials are the shared triplanar layers + plain colours.

Run: python3 tools/procedural/west_hero.py
"""
import math, os, random, struct, sys, zlib
sys.path.insert(0, os.path.dirname(__file__))
from meshlib import Mesh, PLASTER0, BRICK0, ISTRIAN, ISTRIAN_WORN, ASHLAR, MASEGNI, TRACHYTE_DARK, PLANKS, LEAD, RUST, FINE_GRAIN

ROOT = os.path.join(os.path.dirname(__file__), '..', '..')
ASSETS = os.path.join(ROOT, 'app/src/main/assets')
LM = os.path.join(ASSETS, 'landmarks')
G = 1.1  # quay level

# ---------------------------------------------------------------- map check (solid land / building footprints)
class VMap:
    """Minimal venice.map reader: hard-land mask + building outer rings, for placement validation."""
    def __init__(self, path):
        d = open(path, 'rb').read(); o = [0]
        def i32():
            v = struct.unpack_from('>i', d, o[0])[0]; o[0] += 4; return v
        def f32():
            v = struct.unpack_from('>f', d, o[0])[0]; o[0] += 4; return v
        def f64():
            v = struct.unpack_from('>d', d, o[0])[0]; o[0] += 8; return v
        assert i32() == 0x564D4150; i32(); f64(); f64()
        self.minX, self.minY = f32(), f32(); self.tilesX = i32(); i32(); i32(); n = i32()
        self.dir = {}
        for _ in range(n):
            tx, ty, off, ln = i32(), i32(), i32(), i32(); self.dir[(tx, ty)] = (off, ln)
        self.blob = d[o[0]:]; self.cache = {}
    def tile(self, tx, ty):
        if (tx, ty) in self.cache: return self.cache[(tx, ty)]
        if (tx, ty) not in self.dir: return None
        off, ln = self.dir[(tx, ty)]; raw = zlib.decompress(self.blob[off:off + ln]); o = [0]
        def i32():
            v = struct.unpack_from('>i', raw, o[0])[0]; o[0] += 4; return v
        def i16():
            v = struct.unpack_from('>h', raw, o[0])[0]; o[0] += 2; return v
        def i8():
            v = struct.unpack_from('>b', raw, o[0])[0]; o[0] += 1; return v
        def f32():
            v = struct.unpack_from('>f', raw, o[0])[0]; o[0] += 4; return v
        mn = i32(); hard = None
        if mn > 0:
            hard = raw[o[0]:o[0] + mn * mn]; o[0] += 3 * mn * mn
        for _ in range(i32()):
            n = i32(); o[0] += n * 8
        buildings = []
        for _ in range(i32()):
            i8(); f32(); i32(); nr = i16(); sizes = [i16() for _ in range(nr)]
            xy = [f32() for _ in range(sum(sizes) * 2)]; nt = i32(); o[0] += nt * 2
            buildings.append((sizes, xy))
        t = dict(ox=self.minX + tx * 256, oy=self.minY + ty * 256, mn=mn, hard=hard, buildings=buildings)
        self.cache[(tx, ty)] = t; return t
    def _tile_at(self, x, y):
        return self.tile(int(math.floor((x - self.minX) / 256)), int(math.floor((y - self.minY) / 256)))
    def solid(self, x, y):
        t = self._tile_at(x, y)
        if not t or not t['hard']: return 0.0
        i, j = int(x - t['ox'] + 0.5), int(y - t['oy'] + 0.5)
        if i < 0 or j < 0 or i >= t['mn'] or j >= t['mn']: return 0.0
        return t['hard'][j * t['mn'] + i] / 255.0
    def in_building(self, x, y, pad=0.0):
        for tx in (-1, 0, 1):
            for ty in (-1, 0, 1):
                t = self.tile(int(math.floor((x - self.minX) / 256)) + tx, int(math.floor((y - self.minY) / 256)) + ty)
                if not t: continue
                lx, ly = x - t['ox'], y - t['oy']
                for sizes, xy in t['buildings']:
                    n = sizes[0]; inside = False; j = n - 1
                    for i in range(n):
                        xi, yi, xj, yj = xy[i * 2], xy[i * 2 + 1], xy[j * 2], xy[j * 2 + 1]
                        if (yi > ly) != (yj > ly) and lx < (xj - xi) * (ly - yi) / (yj - yi + 1e-9) + xi: inside = not inside
                        j = i
                    if inside: return True
        return False

VMAP = VMap(os.path.join(ASSETS, 'venice.map'))

# ---------------------------------------------------------------- polyline helpers
def plen(pts): return sum(math.dist(a, b) for a, b in zip(pts, pts[1:]))
def resample(pts, step):
    out = [pts[0]]; acc = 0.0
    for a, b in zip(pts, pts[1:]):
        L = math.dist(a, b); d = step - acc
        while d < L:
            t = d / L; out.append((a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)); d += step
        acc = (acc + L) % step
    if math.dist(out[-1], pts[-1]) > 1.0: out.append(pts[-1])
    return out
def frames(pts):
    """(point, tangent, left normal) per vertex, smoothed"""
    out = []
    for i, p in enumerate(pts):
        a, b = pts[max(0, i - 1)], pts[min(len(pts) - 1, i + 1)]
        dx, dy = b[0] - a[0], b[1] - a[1]; L = math.hypot(dx, dy) or 1
        out.append((p, (dx / L, dy / L), (-dy / L, dx / L)))
    return out
def offset(pts, d):
    return [(p[0] + n[0] * d, p[1] + n[1] * d) for p, t, n in frames(pts)]
def subline(pts, s0, s1):
    """portion of polyline between arc lengths s0..s1"""
    out = []; acc = 0.0
    for a, b in zip(pts, pts[1:]):
        L = math.dist(a, b)
        for s in (s0, s1):
            if acc <= s <= acc + L:
                t = (s - acc) / L if L else 0; out.append((s, (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)))
        if acc + L > s0 and acc < s1:
            if acc >= s0: out.append((acc, a))
            if acc + L <= s1: out.append((acc + L, b))
        acc += L
    out.sort()
    pts2 = []
    for s, p in out:
        if not pts2 or math.dist(pts2[-1], p) > 0.5: pts2.append(p)
    return pts2
def at_s(pts, s):
    acc = 0.0
    for a, b in zip(pts, pts[1:]):
        L = math.dist(a, b)
        if acc + L >= s:
            t = (s - acc) / L if L else 0
            p = (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)
            dx, dy = (b[0] - a[0]) / (L or 1), (b[1] - a[1]) / (L or 1)
            return p, (dx, dy), (-dy, dx)
        acc += L
    a, b = pts[-2], pts[-1]; L = math.dist(a, b) or 1
    return b, ((b[0] - a[0]) / L, (b[1] - a[1]) / L), (-(b[1] - a[1]) / L, (b[0] - a[0]) / L)

# ---------------------------------------------------------------- mesh builder in world coords
BLOCKS = []   # x y rotDeg halfLen halfWidth clearance
DECKS = []    # x y rotDeg halfLen halfWidth underside top
STATS = {}

class W:
    def __init__(self, name, origin, lod=False):
        self.name, self.ox, self.oy, self.lod = name, origin[0], origin[1], lod
        self.m = Mesh(); self.rng = random.Random(sum((i + 1) * ord(c) for i, c in enumerate(name)) * 7919 + (13 if lod else 0))
    # materials. Plain colours are LINEAR (generic shader): authored dark/muted, or they read
    # toy-saturated in Realistica and blow out to white in Semplice (QA round 1).
    def col(self, r, g, b, gloss=0.0): self.m.color(r, g, b, gloss)
    def mat(self, layer, r=1, g=1, b=1): self.m.mat(layer, r, g, b)
    def asphalt(self): self.mat(FINE_GRAIN, 0.112, 0.115, 0.123)  # linear tint on fine grain; trachyte read as checker slabs (shader remaps old meshes)
    def concrete(self): self.col(0.30, 0.30, 0.29, 0.05)        # plain: ASHLAR blocks read overscaled on piers/girders
    def concrete_dark(self): self.col(0.16, 0.16, 0.155, 0.05)
    def brick(self): self.mat(BRICK0, 0.80, 0.74, 0.69)
    def steel(self): self.col(0.20, 0.22, 0.24, 0.55)
    def steel_dark(self): self.col(0.07, 0.08, 0.09, 0.5)
    def white(self): self.col(0.62, 0.62, 0.60, 0.1)
    def glass(self): self.col(0.006, 0.014, 0.026, 0.85)   # near-black blue: cabin reads against every body colour
    def P(self, x, y, z): return (x - self.ox, y - self.oy, z)
    def quad(self, a, b, c, d): self.m.quad(self.P(*a), self.P(*b), self.P(*c), self.P(*d))
    def tri(self, a, b, c): self.m.tri(self.P(*a), self.P(*b), self.P(*c))
    def box(self, cx, cy, cz, hx, hy, hz, rot=0.0):
        c, s = math.cos(rot), math.sin(rot)
        def p(sx, sy, sz): return (cx + sx * hx * c - sy * hy * s, cy + sx * hx * s + sy * hy * c, cz + sz * hz)
        p000, p100, p110, p010 = p(-1,-1,-1), p(1,-1,-1), p(1,1,-1), p(-1,1,-1)
        p001, p101, p111, p011 = p(-1,-1,1), p(1,-1,1), p(1,1,1), p(-1,1,1)
        self.quad(p001, p101, p111, p011)
        self.quad(p100, p110, p111, p101); self.quad(p010, p000, p001, p011)
        self.quad(p110, p010, p011, p111); self.quad(p000, p100, p101, p001)
    def cyl(self, cx, cy, z0, z1, r, segs=10):
        if self.lod: segs = min(segs, 6)
        pts = [(cx - self.ox, cy - self.oy, z0), (cx - self.ox, cy - self.oy, z1)]
        self.m.tube(pts, r, segs, caps=False)   # ends are buried/hidden; caps cost half the verts
    def beam(self, a, b, w, h):
        """box beam from a to b (3d points), width w across, height h"""
        dx, dy = b[0] - a[0], b[1] - a[1]; L = math.hypot(dx, dy) or 1
        nx, ny = -dy / L * w / 2, dx / L * w / 2
        a0 = (a[0] + nx, a[1] + ny, a[2] - h / 2); a1 = (a[0] - nx, a[1] - ny, a[2] - h / 2)
        b0 = (b[0] + nx, b[1] + ny, b[2] - h / 2); b1 = (b[0] - nx, b[1] - ny, b[2] - h / 2)
        a0t = (a0[0], a0[1], a0[2] + h); a1t = (a1[0], a1[1], a1[2] + h)
        b0t = (b0[0], b0[1], b0[2] + h); b1t = (b1[0], b1[1], b1[2] + h)
        self.quad(a1t, b1t, b0t, a0t); self.quad(a0, b0, b1, a1)
        self.quad(a0, a0t, b0t, b0); self.quad(b1, b1t, a1t, a1)
        self.quad(a1, a1t, a0t, a0); self.quad(b0, b0t, b1t, b1)
    def deck(self, pts, width, ztop, thick, top_mat=None, side_mat=None, zfn=None, step=14.0):
        """elevated deck slab following polyline; ztop scalar or zfn(s)->z"""
        pts = resample(pts, step if not self.lod else step * 2.2)
        fr = frames(pts); s_acc = [0.0]
        for a, b in zip(pts, pts[1:]): s_acc.append(s_acc[-1] + math.dist(a, b))
        def Z(i): return zfn(s_acc[i]) if zfn else ztop
        hw = width / 2
        for i in range(len(pts) - 1):
            (p0, t0, n0), (p1, t1, n1) = fr[i], fr[i + 1]; z0, z1 = Z(i), Z(i + 1)
            L0 = (p0[0] + n0[0] * hw, p0[1] + n0[1] * hw, z0); R0 = (p0[0] - n0[0] * hw, p0[1] - n0[1] * hw, z0)
            L1 = (p1[0] + n1[0] * hw, p1[1] + n1[1] * hw, z1); R1 = (p1[0] - n1[0] * hw, p1[1] - n1[1] * hw, z1)
            (top_mat or self.asphalt)(); self.quad(R0, R1, L1, L0)
            (side_mat or self.concrete)()
            self.quad(L0, L1, (L1[0], L1[1], z1 - thick), (L0[0], L0[1], z0 - thick))
            self.quad(R1, R0, (R0[0], R0[1], z0 - thick), (R1[0], R1[1], z1 - thick))
            self.concrete_dark(); self.quad((R0[0], R0[1], z0 - thick), (R1[0], R1[1], z1 - thick), (L1[0], L1[1], z1 - thick), (L0[0], L0[1], z0 - thick))
        # end caps: an uncapped deck end reads as a hollow black slab from a boat
        # (Bhoom 2026-12-17, P.le Roma ramps). Pale concrete, both ends.
        for i in (0, len(pts) - 1):
            (p, t, n) = fr[i]; z = Z(i)
            L = (p[0] + n[0] * hw, p[1] + n[1] * hw, z); R = (p[0] - n[0] * hw, p[1] - n[1] * hw, z)
            self.col(0.33, 0.33, 0.32, 0.05)
            if i == 0: self.quad(R, L, (L[0], L[1], z - thick), (R[0], R[1], z - thick))
            else: self.quad(L, R, (R[0], R[1], z - thick), (L[0], L[1], z - thick))
        return pts
    def deck_taper(self, pts, w0, w1, zfn, thick, top_mat=None, side_mat=None, step=10.0):
        """deck whose width tapers w0->w1 along its length (throat merge, causeway landfall)"""
        pts = resample(pts, step if not self.lod else step * 1.8); fr = frames(pts)
        s_acc = [0.0]
        for a, b in zip(pts, pts[1:]): s_acc.append(s_acc[-1] + math.dist(a, b))
        L = s_acc[-1] or 1.0
        for i in range(len(pts) - 1):
            (p0, t0, n0), (p1, t1, n1) = fr[i], fr[i + 1]
            hw0 = (w0 + (w1 - w0) * s_acc[i] / L) / 2; hw1 = (w0 + (w1 - w0) * s_acc[i + 1] / L) / 2
            z0, z1 = zfn(s_acc[i]), zfn(s_acc[i + 1])
            L0 = (p0[0] + n0[0] * hw0, p0[1] + n0[1] * hw0, z0); R0 = (p0[0] - n0[0] * hw0, p0[1] - n0[1] * hw0, z0)
            L1 = (p1[0] + n1[0] * hw1, p1[1] + n1[1] * hw1, z1); R1 = (p1[0] - n1[0] * hw1, p1[1] - n1[1] * hw1, z1)
            (top_mat or self.asphalt)(); self.quad(R0, R1, L1, L0)
            (side_mat or self.concrete)()
            self.quad(L0, L1, (L1[0], L1[1], z1 - thick), (L0[0], L0[1], z0 - thick))
            self.quad(R1, R0, (R0[0], R0[1], z0 - thick), (R1[0], R1[1], z1 - thick))
            self.concrete_dark(); self.quad((R0[0], R0[1], z0 - thick), (R1[0], R1[1], z1 - thick), (L1[0], L1[1], z1 - thick), (L0[0], L0[1], z0 - thick))
        for i, hw in ((0, w0 / 2), (len(pts) - 1, w1 / 2)):
            (p, t, n) = fr[i]; z = zfn(s_acc[i])
            L = (p[0] + n[0] * hw, p[1] + n[1] * hw, z); R = (p[0] - n[0] * hw, p[1] - n[1] * hw, z)
            self.col(0.33, 0.33, 0.32, 0.05)
            if i == 0: self.quad(R, L, (L[0], L[1], z - thick), (R[0], R[1], z - thick))
            else: self.quad(L, R, (R[0], R[1], z - thick), (L[0], L[1], z - thick))
        return pts
    def strip(self, pts, off, width, z, zfn=None, step=14.0):
        """flat ribbon at lateral offset (markings, rails, wires)"""
        pts = resample(offset(pts, off), step if not self.lod else step * 2.2)
        fr = frames(pts); s_acc = [0.0]
        for a, b in zip(pts, pts[1:]): s_acc.append(s_acc[-1] + math.dist(a, b))
        hw = width / 2
        for i in range(len(pts) - 1):
            (p0, t0, n0), (p1, t1, n1) = fr[i], fr[i + 1]
            z0 = zfn(s_acc[i]) if zfn else z; z1 = zfn(s_acc[i + 1]) if zfn else z
            self.quad((p0[0] - n0[0] * hw, p0[1] - n0[1] * hw, z0), (p1[0] - n1[0] * hw, p1[1] - n1[1] * hw, z1),
                      (p1[0] + n1[0] * hw, p1[1] + n1[1] * hw, z1), (p0[0] + n0[0] * hw, p0[1] + n0[1] * hw, z0))
    def dashes(self, pts, off, z, zfn=None, dash=3.0, gap=6.0, width=0.16):
        L = plen(pts); s = 0.0
        while s < L:
            seg = subline(pts, s, min(L, s + dash))
            if len(seg) > 1:
                base = s
                self.strip(seg, off, width, z, (lambda ss, b=base: zfn(b + ss)) if zfn else None, step=3.0)
            s += dash + gap
    def guardrail(self, pts, off, z, zfn=None, posts=True):
        self.steel()
        self.strip(pts, off, 0.08, z + 0.62, (lambda s: zfn(s) + 0.62) if zfn else None, step=12.0)
        # vertical face of the rail band
        pp = resample(offset(pts, off), 12.0 if not self.lod else 26.0); fr = frames(pp)
        s_acc = [0.0]
        for a, b in zip(pp, pp[1:]): s_acc.append(s_acc[-1] + math.dist(a, b))
        for i in range(len(pp) - 1):
            z0 = (zfn(s_acc[i]) if zfn else z); z1 = (zfn(s_acc[i + 1]) if zfn else z)
            a, b = pp[i], pp[i + 1]
            self.quad((a[0], a[1], z0 + 0.30), (b[0], b[1], z1 + 0.30), (b[0], b[1], z1 + 0.72), (a[0], a[1], z0 + 0.72))
            self.quad((b[0], b[1], z1 + 0.30), (a[0], a[1], z0 + 0.30), (a[0], a[1], z0 + 0.72), (b[0], b[1], z1 + 0.72))
        if posts and not self.lod:
            L = plen(pts); s = 0.0
            self.steel_dark()
            while s < L:
                p, t, n = at_s(pts, s); zz = zfn(s) if zfn else z
                self.box(p[0] + n[0] * off, p[1] + n[1] * off, zz + 0.33, 0.05, 0.05, 0.33, math.atan2(t[1], t[0]))
                s += 12.0
    def pier_pair(self, p, t, n, spread, ztop, r=1.05, block=True, clearance=None):
        r += 0.90   # QA4: piers were invisible from the air -- fatter, paler, caps clear of deck shadow
        for side in (-1, 1):
            x, y = p[0] + n[0] * spread * side, p[1] + n[1] * spread * side
            self.col(0.43, 0.43, 0.41, 0.05); self.cyl(x, y, -2.4, ztop - 0.9, r, 10)
            self.col(0.10, 0.13, 0.10, 0.1); self.cyl(x, y, -0.40, 0.60, r + 0.05, 10)  # algae waterline band
            # footing block sunk well below the waterline: the old pile cap (bottom -0.34)
            # read as a floating slab in every wave trough at boat level (Bhoom 2026-12-17)
            self.col(0.30, 0.30, 0.29, 0.05)
            self.box(x, y, -0.35, r + 1.25, r + 1.25, 1.35, math.atan2(t[1], t[0]))  # footing, bottom -1.7
            self.col(0.085, 0.11, 0.085, 0.1)
            self.box(x, y, 0.05, r + 1.33, r + 1.33, 0.45, math.atan2(t[1], t[0]))   # algae band on the footing
            self.col(0.40, 0.40, 0.38, 0.05)
            self.box(x, y, 1.02, r + 1.45, r + 1.45, 0.16, math.atan2(t[1], t[0]))   # cap lip above the water
            if False:   # timber fender dolphin outboard (removed 2026-12-18: no collision): reads from boat level + aerial
                fx, fy = p[0] + n[0] * (spread + r + 1.9) * side, p[1] + n[1] * (spread + r + 1.9) * side
                self.col(0.075, 0.058, 0.042, 0.1); self.cyl(fx, fy, -2.2, 2.1, 0.52, 7)
                self.col(0.16, 0.13, 0.10, 0.1); self.box(fx, fy, 2.18, 0.62, 0.62, 0.10, math.atan2(t[1], t[0]))
        # crossbeam under deck, protruding past both faces so the pier rhythm reads from above
        self.col(0.40, 0.40, 0.38, 0.05)
        a = (p[0] - n[0] * (spread + 2.3), p[1] - n[1] * (spread + 2.3), ztop - 0.80)
        b = (p[0] + n[0] * (spread + 2.3), p[1] + n[1] * (spread + 2.3), ztop - 0.80)
        self.beam(a, b, 3.1, 2.1)
        if block and VMAP.solid(p[0], p[1]) < 0.3:
            BLOCKS.append((p[0], p[1], math.degrees(math.atan2(t[1], t[0])), 1.6, spread + r + 0.4, clearance if clearance is not None else ztop - 1.5))
    def abutment(self, p, t, n, half_w, ztop, zb=-1.2):
        """solid abutment wall under a deck end, sunk below ground/water (grounding audit:
        Tronchetto / Marittima bridge ends and the Liberta road start floated)"""
        rot = math.atan2(t[1], t[0])
        self.col(0.20, 0.20, 0.19, 0.05); self.box(p[0], p[1], (ztop + zb) / 2, 2.2, half_w, (ztop - zb) / 2, rot)
        self.col(0.085, 0.11, 0.085, 0.1)
        self.box(p[0], p[1], 0.05, 2.32, half_w + 0.12, 0.45, rot)   # waterline algae band
        self.col(0.28, 0.28, 0.27, 0.05)
        self.box(p[0], p[1], ztop - 0.18, 2.45, half_w + 0.25, 0.20, rot)  # bearing shelf under the deck
    def write(self):
        path = os.path.join(LM, self.name + ('_lod' if self.lod else '') + '.mesh')
        n = self.m.write(path)
        STATS[path] = n
        return n

def deck_segments(pts, width, ztop, thick, step=46.0, zfn=None):
    """camera deck boxes along a polyline (only where it crosses water / is elevated)"""
    L = plen(pts); s = 0.0
    while s < L:
        seg = subline(pts, s, min(L, s + step))
        if len(seg) > 1:
            a, b = seg[0], seg[-1]; mid = ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
            z = zfn(s + step / 2) if zfn else ztop
            if z - thick > 2.2:
                DECKS.append((mid[0], mid[1], math.degrees(math.atan2(b[1] - a[1], b[0] - a[0])),
                              math.dist(a, b) / 2 + 1.0, width / 2, z - thick, z + 1.1))
        s += step

# ---------------------------------------------------------------- props
# linear colours, weighted like a real car park: mostly white/silver/grey/black, muted colour cars
# QA4: desaturated + darker -- saturated primaries and near-white roofs read as toy cars,
# especially in roof rows seen from above. Colour cars are greyed ~45% toward their luminance.
# lifted palette (Bhoom 2026-12-17): near-black weighting read as dark slabs at night
# QA-246: still dark slabs up close at night -- lift the whole palette again,
# near-black weighting removed, colour cars up ~1.7x
CAR_COLOURS = ([(0.52,0.52,0.51)] * 4 + [(0.40,0.41,0.42)] * 4 + [(0.29,0.30,0.31)] * 3 +
               [(0.15,0.16,0.19)] * 2 + [(0.21,0.22,0.23)] * 2 +
               [(0.32,0.12,0.11), (0.13,0.18,0.28), (0.14,0.22,0.25), (0.32,0.20,0.12),
                (0.16,0.24,0.16), (0.20,0.16,0.24), (0.38,0.29,0.14), (0.18,0.25,0.33)])
def car(w, x, y, rot, z=G, colour=None, van=False, simple=False):
    # simple=True: inner parking rows / garage roof -- wheels, lamps, crease and
    # shadow are hidden by neighbours/upstand from a boat (round5 vert trim)
    c = colour or w.rng.choice(CAR_COLOURS)
    L, Wd = (5.0, 2.0) if van else (4.3, 1.82)
    cr, sr = math.cos(rot), math.sin(rot)
    def LP(lx, ly, lz): return (x + lx * cr - ly * sr, y + lx * sr + ly * cr, z + lz)
    if not w.lod and not simple:
        w.col(0.018, 0.018, 0.018, 0.0)   # contact shadow, flat quad (was a box)
        w.quad(LP(-L/2-0.06, -Wd/2-0.05, 0.03), LP(L/2+0.06, -Wd/2-0.05, 0.03),
               LP(L/2+0.06, Wd/2+0.05, 0.03), LP(-L/2-0.06, Wd/2+0.05, 0.03))
    # tapered body prism (round 4, QA3 slab): narrower beltline than sills,
    # sloped nose and tail faces, no flat slab flanks
    hb2, ht2 = Wd / 2, Wd * 0.455
    fb, rb, ft, rt = L / 2, -L / 2, L / 2 - 0.42, -L / 2 + 0.22
    w.col(*c, gloss=0.55)
    w.quad(LP(rt, -ht2, 0.74), LP(ft, -ht2, 0.74), LP(ft, ht2, 0.74), LP(rt, ht2, 0.74))      # top deck
    w.quad(LP(fb, -hb2, 0.16), LP(fb, hb2, 0.16), LP(ft, ht2, 0.74), LP(ft, -ht2, 0.74))      # nose slope
    w.quad(LP(rb, hb2, 0.16), LP(rb, -hb2, 0.16), LP(rt, -ht2, 0.74), LP(rt, ht2, 0.74))      # tail slope
    for sy in (-1, 1):
        if sy > 0:
            w.quad(LP(fb, hb2, 0.16), LP(rb, hb2, 0.16), LP(rt, ht2, 0.74), LP(ft, ht2, 0.74))
        else:
            w.quad(LP(rb, -hb2, 0.16), LP(fb, -hb2, 0.16), LP(ft, -ht2, 0.74), LP(rt, -ht2, 0.74))
        if not w.lod and not simple:
            # flank crease + pale sill: breaks the slab side at night
            w.col(c[0]*0.5, c[1]*0.5, c[2]*0.5, 0.4)
            ly = sy * (Wd * 0.492)
            pts = [LP(-L*0.40, ly, 0.50), LP(L*0.40, ly, 0.50), LP(L*0.40, ly, 0.57), LP(-L*0.40, ly, 0.57)]
            if sy > 0: w.quad(pts[1], pts[0], pts[3], pts[2])
            else: w.quad(pts[0], pts[1], pts[2], pts[3])
    if van:
        w.box(x - cr * 0.5, y - sr * 0.5, z + 1.05, L * 0.36, Wd * 0.49, 0.55, rot)
        w.glass(); w.box(x + cr * L * 0.34, y + sr * L * 0.34, z + 1.02, 0.35, Wd * 0.44, 0.34, rot)
    else:
        # tapered cabin (round 3, QA2 boxy slabs): glasshouse prism with sloped
        # windscreen + rear glass, roof narrower than the glass base. Profile
        # points (lx, lz): beltline front/rear, roof front/rear.
        prof = [(0.95, 0.74), (0.42, 1.30), (-0.78, 1.30), (-1.28, 0.74)]
        hb, ht = Wd * 0.46, Wd * 0.37   # half-width at beltline / roof
        w.col(0.13, 0.20, 0.27, 0.85)   # glass band pale blue-grey, reads at night
        for sy in (-1, 1):
            pts = [LP(lx, sy * (hb if lz < 1.0 else ht), lz) for lx, lz in prof]
            if sy > 0: w.quad(pts[0], pts[1], pts[2], pts[3])
            else: w.quad(pts[3], pts[2], pts[1], pts[0])
        # windscreen + rear glass (sloped faces across the width)
        w.quad(LP(prof[0][0], -hb, prof[0][1]), LP(prof[0][0], hb, prof[0][1]),
               LP(prof[1][0], ht, prof[1][1]), LP(prof[1][0], -ht, prof[1][1]))
        w.quad(LP(prof[3][0], hb, prof[3][1]), LP(prof[3][0], -hb, prof[3][1]),
               LP(prof[2][0], -ht, prof[2][1]), LP(prof[2][0], ht, prof[2][1]))
        if not w.lod:   # roof panel in body colour; LOD keeps glass top as cabin
            w.col(*c, gloss=0.55)
            w.quad(LP(-0.80, -ht - 0.03, 1.34), LP(0.44, -ht - 0.03, 1.34),
                   LP(0.44, ht + 0.03, 1.34), LP(-0.80, ht + 0.03, 1.34))
    # round wheels (round 4, QA3 square wheels/hubs; round5 vert trim: the
    # 7-seg tyre TUBE cost 42 verts/wheel and read identical to a flat dark
    # disc + pale hub fan on the outer face from any boat/parking distance)
    wsegs = 6 if w.lod else 7
    for lx in (L * 0.34, -L * 0.34):
        for sy in (-1, 1):
            if not w.lod and not simple:   # dark wheel-arch panel behind the tyre
                w.col(0.025, 0.025, 0.028, 0.1)
                ay = sy * (Wd / 2 + 0.02)
                pts = [LP(lx - 0.40, ay, 0.02), LP(lx + 0.40, ay, 0.02), LP(lx + 0.40, ay, 0.72), LP(lx - 0.40, ay, 0.72)]
                if sy > 0: w.quad(pts[1], pts[0], pts[3], pts[2])
                else: w.quad(pts[0], pts[1], pts[2], pts[3])
            if w.lod:
                w.col(0.68, 0.69, 0.68, 0.45)
                hy = sy * (Wd / 2 + 0.075)
                pts = [LP(lx - 0.13, hy, 0.205), LP(lx + 0.13, hy, 0.205), LP(lx + 0.13, hy, 0.465), LP(lx - 0.13, hy, 0.465)]
                if sy > 0: w.quad(pts[1], pts[0], pts[3], pts[2])
                else: w.quad(pts[0], pts[1], pts[2], pts[3])
                discs = ((0.335, (0.025, 0.025, 0.028), 0.055),)
            elif simple:
                discs = ((0.335, (0.025, 0.025, 0.028), 0.055),)
            else:
                discs = ((0.335, (0.025, 0.025, 0.028), 0.055), (0.175, (0.68, 0.69, 0.68), 0.075))
            for rad, colr, off in discs:
                w.col(*colr, gloss=0.45)
                cen = LP(lx, sy * (Wd / 2 + off), 0.335)
                ring = [LP(lx + rad * math.cos(2*math.pi*k/wsegs + 0.39), sy * (Wd / 2 + off),
                           0.335 + rad * math.sin(2*math.pi*k/wsegs + 0.39)) for k in range(wsegs)]
                for k in range(wsegs):
                    if sy > 0: w.tri(cen, ring[(k+1) % wsegs], ring[k])
                    else: w.tri(cen, ring[k], ring[(k+1) % wsegs])
    # lamp clusters, not a full-width bar (round 4, QA3 oversized tail bar):
    # two small lamps each end sitting on the sloped nose/tail faces + plate
    for sgn, colr in (() if simple else ((1, (0.82, 0.75, 0.57)), (-1, (0.50, 0.055, 0.05)))):
        w.col(*colr, gloss=0.5)
        for sy in (-1, 1):
            cy2 = sy * Wd * 0.32
            lx_lo, lx_hi = (L/2 - 0.17, L/2 - 0.29) if sgn > 0 else (-(L/2 + 0.02), -(L/2 - 0.10))
            lo = LP(lx_lo, cy2 - 0.15, 0.52); lo2 = LP(lx_lo, cy2 + 0.15, 0.52)
            hi = LP(lx_hi, cy2 - 0.15, 0.64); hi2 = LP(lx_hi, cy2 + 0.15, 0.64)
            if sgn > 0: w.quad(lo, lo2, hi2, hi)
            else: w.quad(lo2, lo, hi, hi2)
    if not w.lod and not simple:
        w.col(0.62, 0.62, 0.58, 0.3)   # number plate, tail only
        w.quad(LP(-(L/2 + 0.01), 0.24, 0.42), LP(-(L/2 + 0.01), -0.24, 0.42),
               LP(-(L/2 - 0.07), -0.24, 0.56), LP(-(L/2 - 0.07), 0.24, 0.56))

def coach(w, x, y, rot, z=G, colour=None):
    c = colour or w.rng.choice([(0.040,0.065,0.115),(0.40,0.40,0.39),(0.035,0.085,0.072),(0.115,0.045,0.040),(0.055,0.058,0.068),(0.14,0.095,0.045),(0.42,0.42,0.41)])  # QA4 muted coach liveries
    L, Wd, H = 12.0, 2.55, 3.1
    # contact shadow plinth: without it the dark skirt/wheels merged with the
    # night apron and the coach read as hovering (Bhoom 2026-12-17)
    w.col(0.018, 0.018, 0.018, 0.0); w.box(x, y, z + 0.045, L / 2 + 0.10, Wd / 2 + 0.10, 0.045, rot)
    w.col(*c, gloss=0.6); w.box(x, y, z + H / 2 + 0.25, L / 2, Wd / 2, H / 2, rot)
    # lit window band (warm interior), not near-black glass: parked coaches at
    # the P.le Roma apron keep their saloon lights on after dark
    w.col(0.38, 0.29, 0.17, 0.35)
    for sy in (-1, 1):
        gx = x - math.sin(rot) * sy * (Wd / 2 + 0.02); gy = y + math.cos(rot) * sy * (Wd / 2 + 0.02)
        w.box(gx, gy, z + 2.35, L * 0.44, 0.03, 0.55, rot)
    w.col(0.20, 0.26, 0.32, 0.7)   # windscreen, pale blue-grey
    w.box(x + math.cos(rot) * (L / 2 + 0.02), y + math.sin(rot) * (L / 2 + 0.02), z + 2.15, 0.03, Wd * 0.44, 0.75, rot)
    w.col(0.42, 0.42, 0.40, 0.3); w.box(x, y, z + H + 0.30, L * 0.46, Wd * 0.46, 0.07, rot)  # roof / AC pod, weathered not white
    w.col(0.10, 0.10, 0.105, 0.2); w.box(x, y, z + 0.42, L * 0.49, Wd * 0.51, 0.30, rot)      # skirt, lifted off black
    w.col(0.55, 0.54, 0.50, 0.3)   # pale side stripe + wheel-arch trim: the body's lower edge reads at night
    for sy in (-1, 1):
        gx = x - math.sin(rot) * sy * (Wd / 2 + 0.015); gy = y + math.cos(rot) * sy * (Wd / 2 + 0.015)
        w.box(gx, gy, z + 0.78, L * 0.47, 0.02, 0.07, rot)
    # window pillars + destination box: the glass band reads as windows, not a slab stripe
    w.col(*c, gloss=0.6)
    for dx in ((-4.8, -1.6, 1.6, 4.8) if w.lod else (-4.8, -3.2, -1.6, 0.0, 1.6, 3.2, 4.8)):
        for sy in (-1, 1):
            gx = x + math.cos(rot) * dx - math.sin(rot) * sy * (Wd / 2 + 0.045)
            gy = y + math.sin(rot) * dx + math.cos(rot) * sy * (Wd / 2 + 0.045)
            w.box(gx, gy, z + 2.35, 0.11, 0.035, 0.57, rot)
    w.col(0.40, 0.26, 0.03, 0.4)
    w.box(x + math.cos(rot) * (L / 2 + 0.05), y + math.sin(rot) * (L / 2 + 0.05), z + 3.02, 0.04, Wd * 0.34, 0.17, rot)
    w.col(0.012, 0.012, 0.014, 0.1)
    for sx in (-0.36, 0.36):
        for sy in (-1, 1):
            wx = x + math.cos(rot) * sx * L - math.sin(rot) * sy * Wd * 0.51
            wy = y + math.sin(rot) * sx * L + math.cos(rot) * sy * Wd * 0.51
            w.box(wx, wy, z + 0.50, 0.52, 0.16, 0.50, rot)   # wheels, both modes

CONT_COLOURS = [(0.30,0.11,0.07),(0.07,0.14,0.26),(0.08,0.22,0.14),(0.34,0.20,0.08),(0.34,0.35,0.36),(0.16,0.20,0.24),(0.26,0.26,0.25),(0.10,0.24,0.26)]  # round 3: lifted ~3x, QA2 stacks vanished as dark specks
def tram(w, x, y, rot, z=G):
    """ACTV tram on the P.le Roma diagonal: two articulated sections, white/red,
    lit saloon band -- the empty asphalt expanse in Bhoom's photo 3 gets its tram"""
    c, s_ = math.cos(rot), math.sin(rot)
    w.col(0.018, 0.018, 0.018, 0.0); w.box(x, y, z + 0.10, 12.5, 1.45, 0.10, rot)   # bogie shadow
    for k, dx in enumerate((-6.4, 6.4)):
        cx, cy = x + dx * c, y + dx * s_
        w.white(); w.box(cx, cy, z + 1.95, 6.1, 1.28, 1.55, rot)
        w.col(0.46, 0.060, 0.052, 0.45); w.box(cx, cy, z + 0.85, 6.1, 1.30, 0.55, rot)   # red skirt
        w.col(0.62, 0.46, 0.26, 0.35); w.box(cx, cy, z + 2.45, 5.7, 1.31, 0.55, rot)    # lit windows
        w.col(0.30, 0.32, 0.34, 0.4); w.box(cx, cy, z + 3.62, 5.9, 1.20, 0.12, rot)     # roof
        w.col(0.46, 0.060, 0.052, 0.4); w.box(cx, cy, z + 3.30, 6.1, 1.30, 0.16, rot)   # red cantrail
    w.col(0.05, 0.05, 0.055, 0.2); w.box(x, y, z + 1.95, 0.45, 1.15, 1.45, rot)          # gangway bellows
    # pantograph + head/tail lights
    w.steel_dark()
    w.beam((x - 3.2 * c, y - 3.2 * s_, z + 3.74), (x - 1.6 * c, y - 1.6 * s_, z + 5.15), 0.07, 0.07)
    w.beam((x + 0.0 * c, y + 0.0 * s_, z + 3.74), (x - 1.6 * c, y - 1.6 * s_, z + 5.15), 0.07, 0.07)
    w.box(x - 1.6 * c, y - 1.6 * s_, z + 5.22, 0.10, 0.85, 0.05, rot)
    for dx, col in ((12.55, (0.85, 0.78, 0.55)), (-12.55, (0.60, 0.06, 0.05))):
        for sy in (-0.8, 0.8):
            w.col(*col, gloss=0.4)
            w.box(x + dx * c - sy * s_, y + dx * s_ + sy * c, z + 1.15, 0.06, 0.16, 0.16, rot)

def container(w, x, y, rot, z=G, colour=None, levels=1):
    c = colour or w.rng.choice(CONT_COLOURS)
    # contact shadow / grime plinth: the stack sits on the apron instead of floating over it
    w.col(0.035, 0.035, 0.035, 0.0); w.box(x, y, z + 0.035, 6.35, 1.48, 0.035, rot)
    for lv in range(levels):
        cc = c if lv == 0 else w.rng.choice(CONT_COLOURS)
        cz = z + 1.3 + lv * 2.6
        w.col(*cc, gloss=0.12); w.box(x, y, cz, 6.05, 1.22, 1.3, rot)
        if not w.lod:
            # rib trim + end frames as flat panels (round 4 vertex budget:
            # boxes here cost ~300 verts/level and the quay is now continuous)
            w.col(cc[0] * 0.6, cc[1] * 0.6, cc[2] * 0.6, 0.1)
            cr2, sr2 = math.cos(rot), math.sin(rot)
            def CP(lx, ly, lz): return (x + lx * cr2 - ly * sr2, y + lx * sr2 + ly * cr2, lz)
            for k in range(-5, 6, 3):
                for sy in (-1, 1):
                    a, b = CP(k * 1.05 - 0.09, sy * 1.24, cz - 1.22), CP(k * 1.05 + 0.09, sy * 1.24, cz - 1.22)
                    c2, d2 = CP(k * 1.05 + 0.09, sy * 1.24, cz + 1.22), CP(k * 1.05 - 0.09, sy * 1.24, cz + 1.22)
                    if sy > 0: w.quad(b, a, d2, c2)
                    else: w.quad(a, b, c2, d2)
            w.quad(CP(-6.0, -1.18, cz + 1.31), CP(6.0, -1.18, cz + 1.31),
                   CP(6.0, 1.18, cz + 1.31), CP(-6.0, 1.18, cz + 1.31))  # roof skin, flat quad
            for sx in (-1, 1):                                       # end door panel + corner posts
                a, b = CP(sx * 6.06, -1.16, cz - 1.24), CP(sx * 6.06, 1.16, cz - 1.24)
                c2, d2 = CP(sx * 6.06, 1.16, cz + 1.24), CP(sx * 6.06, -1.16, cz + 1.24)
                if sx > 0: w.quad(a, b, c2, d2)
                else: w.quad(b, a, d2, c2)
                # corner posts dropped (round5): 4 boxes = 120 verts/level, invisible from a boat

def crane(w, x, y, rot, z=G, colour=(0.19, 0.10, 0.055)):  # round5: darker/thinner, QA4 legs were fat brown poles
    """portal harbour crane: 4 legs, top beam, boom over the water, cab, spreader"""
    c, s = math.cos(rot), math.sin(rot)
    def L2W(lx, ly): return (x + lx * c - ly * s, y + lx * s + ly * c)
    w.col(*colour, gloss=0.35)
    for sx in (-9, 9):
        for sy in (-7, 7):
            px, py = L2W(sx, sy); w.box(px, py, z + 11, 0.38, 0.38, 11, rot)
    for sy in (-7, 7):
        a = L2W(-9, sy); b = L2W(9, sy); w.beam((a[0], a[1], z + 22), (b[0], b[1], z + 22), 1.1, 1.6)
        a = L2W(-9, sy); b = L2W(9, sy); w.beam((a[0], a[1], z + 6), (b[0], b[1], z + 18), 0.35, 0.35)
    a = L2W(0, -7); b = L2W(0, 7); w.beam((a[0], a[1], z + 23), (b[0], b[1], z + 23), 1.4, 1.8)
    # boom reaching out (+local y) and backreach
    a = L2W(0, -12); b = L2W(0, 30); w.beam((a[0], a[1], z + 25.5), (b[0], b[1], z + 27.5), 1.0, 1.3)
    a = L2W(0, 0); b = L2W(0, 30); w.beam((a[0], a[1], z + 31), (b[0], b[1], z + 27.8), 0.22, 0.22)
    px, py = L2W(0, 0); w.box(px, py, z + 27.5, 0.5, 0.5, 3.5, rot)          # A-frame tower
    # cab removed round5: detached glass box read as floating black square
    # round5: spreader/load REMOVED -- it hung as a floating black slab with
    # no visible cables (QA4 B1). Parked boom + cab read fine without it.

def mast(w, x, y, z=G, h=18.0, arms=4):
    w.steel_dark(); w.cyl(x, y, z, z + h, 0.16, 8)
    w.box(x, y, z + h, 1.6, 0.18, 0.18, 0.4)
    w.col(0.9, 0.85, 0.6, 0.6)   # bulb glass: glows at night (exact shader encoding)
    for k in range(arms):
        dx = -1.35 + k * (2.7 / max(1, arms - 1))
        w.box(x + dx * math.cos(0.4), y + dx * math.sin(0.4), z + h - 0.22, 0.34, 0.22, 0.10, 0.4)

def lamp_post(w, x, y, rot, z=G, h=7.5):
    w.steel_dark(); w.cyl(x, y, z, z + h, 0.09, 6)
    ax, ay = x + math.cos(rot) * 1.6, y + math.sin(rot) * 1.6
    w.beam((x, y, z + h), (ax, ay, z + h + 0.25), 0.09, 0.09)
    w.col(0.9, 0.85, 0.6, 0.6); w.box(ax, ay, z + h + 0.18, 0.42, 0.16, 0.08, rot)   # bulb glass

def fence(w, pts, z=G, h=2.2):
    """port fence; segments over water / inside buildings are dropped (QA: fence crossing the basin)"""
    pts = resample(pts, 9.0)
    kept = []
    for a, b in zip(pts, pts[1:]):
        mid = ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
        if VMAP.solid(*a) < 0.55 or VMAP.solid(*b) < 0.55 or VMAP.solid(*mid) < 0.55: continue
        if VMAP.in_building(*mid): continue
        kept.append((a, b))
        # open mesh fence: rails only (a solid panel read as a wall across P.le Roma, QA2)
        w.steel_dark(); w.beam((a[0], a[1], z + h), (b[0], b[1], z + h), 0.09, 0.09)
        for fh in (0.78, 0.55, 0.33):
            w.beam((a[0], a[1], z + h * fh), (b[0], b[1], z + h * fh), 0.045, 0.045)
        w.beam((a[0], a[1], z + 0.28), (b[0], b[1], z + 0.28), 0.06, 0.06)
        # diagonal mesh hint dropped (round5 vert trim, invisible from a boat)
    w.steel_dark()
    for a, b in kept: w.cyl(a[0], a[1], z - 0.85, z + h + 0.15, 0.05, 5)  # posts sunk to ground


def shelter(w, x, y, rot, z=G, length=9.0):
    # Bhoom 2026-12-17 night: the old back glass was ONE near-black solid panel
    # (9.4 x 2.1 m of glass()) hanging under a thin canopy on skinny posts --
    # a detached black billboard over the quay. Now: framed segmented glazing
    # in pale blue-grey, mullions + bottom rail down to a plinth, posts ON the
    # panel line, a lit ad panel at one end and a warm light strip under the
    # canopy, so it reads as a bus shelter from a boat after dark.
    c, s = math.cos(rot), math.sin(rot)
    # 2026-12-18 (Bhoom, twice: 'the bus stop is floating'): shelters were placed by their centre
    # only and hung off the quay edge over the water. Whole footprint on land or no shelter.
    if z <= G + 0.5:
        for fx in (-length / 2 - 0.3, 0.0, length / 2 + 0.3):
            for fy in (-1.15, 1.15):
                qx, qy = x + fx * c - fy * s, y + fx * s + fy * c
                if VMAP.solid(qx, qy) < 0.6: return
    bx, by = x + s * 0.8, y - c * 0.8          # back panel line
    # plinth the whole shelter stands on (grounded, not floating over the quay)
    # 2026-12-18 (Bhoom: 'bus station floating'): plinth sunk 0.9 m so it meets the pavement
    # wherever it really is, and the glazing runs down to it (no see-through gap under the panels)
    w.concrete(); w.box(x, y, z - 0.38, length / 2 + 0.25, 1.05, 0.52, rot)
    w.col(0.42, 0.42, 0.40, 0.05); w.box(x, y, z + 0.15, length / 2 + 0.25, 1.05, 0.015, rot)
    # posts: back line + front canopy posts, chunky pale steel
    w.col(0.30, 0.32, 0.34, 0.5)
    for sx in (-length / 2 + 0.3, -length / 6, length / 6, length / 2 - 0.3):
        w.cyl(bx + sx * c, by + sx * s, z + 0.1, z + 2.62, 0.075, 7)
    for sx in (-length / 2 + 0.3, length / 2 - 0.3):
        px, py = x + sx * c - s * 0.75, y + sx * s + c * 0.75
        w.cyl(px, py, z + 0.1, z + 2.62, 0.075, 7)
    # segmented glazing: pale panels between mullions, bottom + top rails
    seg = max(3, int(length / 1.9))
    for k in range(seg):
        sx = -length / 2 + (k + 0.5) * length / seg
        w.col(0.13, 0.19, 0.24, 0.75)
        w.box(bx + sx * c, by + sx * s, z + 1.22, length / seg / 2 - 0.07, 0.025, 1.04, rot)
    w.col(0.30, 0.32, 0.34, 0.5)
    w.box(bx, by, z + 0.24, length / 2 - 0.1, 0.05, 0.12, rot)    # bottom rail
    w.box(bx, by, z + 2.30, length / 2 - 0.1, 0.05, 0.08, rot)    # top rail
    for k in range(seg + 1):                                        # mullions
        sx = -length / 2 + k * length / seg
        w.box(bx + sx * c, by + sx * s, z + 1.32, 0.045, 0.045, 1.02, rot)
    # canopy: thicker slab, pale underside, warm light strip, red fascia edge
    w.col(0.36, 0.38, 0.40, 0.45); w.box(x, y, z + 2.70, length / 2 + 0.2, 1.05, 0.09, rot)
    w.col(0.55, 0.53, 0.48, 0.2); w.box(x, y, z + 2.60, length / 2 + 0.2, 1.05, 0.015, rot)
    w.col(0.80, 0.62, 0.34, 0.3); w.box(x - s * 0.55, y + c * 0.55, z + 2.57, length / 2 - 0.4, 0.09, 0.02, rot)
    w.col(0.34, 0.045, 0.040, 0.35)
    w.box(x - s * 1.06, y + c * 1.06, z + 2.70, length / 2 + 0.2, 0.03, 0.09, rot)
    # bench + lit ad panel at the east end
    w.mat(PLANKS, 0.55, 0.50, 0.45); w.box(x + s * 0.35, y - c * 0.35, z + 0.58, length / 2 - 1.1, 0.26, 0.05, rot)
    w.steel_dark()
    for sx in (-length / 2 + 1.0, 0, length / 2 - 1.6):
        w.box(x + sx * c + s * 0.35, y + sx * s - c * 0.35, z + 0.32, 0.06, 0.24, 0.24, rot)
    ax, ay = x + (length / 2 - 0.85) * c + s * 0.8, y + (length / 2 - 0.85) * s - c * 0.8
    w.col(0.72, 0.66, 0.52, 0.25); w.box(ax, ay, z + 1.30, 0.62, 0.06, 0.95, rot)   # backlit poster
    w.col(0.34, 0.045, 0.040, 0.3); w.box(ax - s * 0.075, ay + c * 0.075, z + 1.95, 0.62, 0.02, 0.22, rot)
    w.col(0.30, 0.32, 0.34, 0.5); w.box(ax, ay, z + 2.30, 0.68, 0.09, 0.06, rot)
    w.col(0.55, 0.38, 0.035, 0.3)  # ACTV yellow sign
    sx = length / 2 + 0.7; w.box(x + sx * c, y + sx * s, z + 2.3, 0.35, 0.04, 0.30, rot)
    w.steel_dark(); w.cyl(x + sx * c, y + sx * s, z, z + 2.3, 0.045, 6)

def train(w, pts, s0, cars=4, z=7.0):
    """stationary regional train along a polyline: silver body, red doors, dark glass band, pantograph"""
    for k in range(cars):
        s = s0 + k * 26.5
        p, t, n = at_s(pts, s + 13)
        rot = math.atan2(t[1], t[0])
        w.col(0.48, 0.50, 0.52, 0.55); w.box(p[0], p[1], z + 1.95, 13.0, 1.45, 1.55, rot)
        w.col(0.26, 0.28, 0.30, 0.4); w.box(p[0], p[1], z + 3.62, 12.6, 1.30, 0.16, rot)
        w.glass()
        for sy in (-1, 1):
            gx, gy = p[0] + n[0] * sy * 1.47, p[1] + n[1] * sy * 1.47
            w.box(gx, gy, z + 2.55, 12.2, 0.03, 0.55, rot)
        w.col(0.34, 0.045, 0.040, 0.4)
        for dx in (-9, -3, 3, 9):
            for sy in (-1, 1):
                gx = p[0] + t[0] * dx + n[0] * sy * 1.47; gy = p[1] + t[1] * dx + n[1] * sy * 1.47
                w.box(gx, gy, z + 1.75, 0.75, 0.03, 1.05, rot)
        w.col(0.12, 0.12, 0.13, 0.2)
        for dx in (-9.5, 9.5):
            gx, gy = p[0] + t[0] * dx, p[1] + t[1] * dx
            w.box(gx, gy, z + 0.35, 1.6, 1.25, 0.35, rot)   # bogies
        if k == 1 and not w.lod:
            w.steel_dark()
            a = (p[0] - t[0] * 2, p[1] - t[1] * 2, z + 3.8); b = (p[0] + t[0] * 2, p[1] + t[1] * 2, z + 3.8)
            top = (p[0], p[1], z + 5.6)
            w.beam(a, top, 0.07, 0.07); w.beam(b, top, 0.07, 0.07)
            w.box(p[0], p[1], z + 5.68, 0.06, 0.95, 0.05, rot)

def panel(w, cx, cy, cz, hx, hz, rot, side=1):
    """one flat vertical panel facing +/- the left normal of rot (doors, window bands, signs):
    6 verts instead of a thin box's 30, for dense station detail"""
    c, s = math.cos(rot), math.sin(rot)
    def P(lx, lz): return (cx + lx * c, cy + lx * s, cz + lz)
    if side > 0: w.quad(P(-hx, -hz), P(hx, -hz), P(hx, hz), P(-hx, hz))
    else: w.quad(P(hx, -hz), P(-hx, -hz), P(-hx, hz), P(hx, hz))

# Santa Lucia liveries (linear, muted): blue Trenitalia Regionale, silver Frecciargento/regional,
# red-white Frecciarossa. body, stripe, door, roof, nose
LIVERIES = {
    'blue':   ((0.020, 0.085, 0.230), (0.55, 0.56, 0.55), (0.05, 0.16, 0.34), (0.30, 0.31, 0.32), (0.020, 0.085, 0.230)),
    'silver': ((0.42, 0.44, 0.46), (0.30, 0.04, 0.035), (0.34, 0.36, 0.38), (0.28, 0.29, 0.30), (0.36, 0.38, 0.40)),
    'hs':     ((0.55, 0.54, 0.52), (0.36, 0.030, 0.028), (0.48, 0.47, 0.45), (0.34, 0.34, 0.35), (0.36, 0.030, 0.028)),
}
def train2(w, pts, s0, cars, livery, z=2.24, cab_end=1):
    """station train at a platform: cab car with tapered nose at the cab_end (+1 = buffer end),
    roof AC pods, window band with pillars, doors, stripe, bogies, pantographs"""
    body, stripe, door, roof, nose = LIVERIES[livery]
    for k in range(cars):
        s = s0 + k * 26.5
        p, t, n = at_s(pts, s + 13)
        rot = math.atan2(t[1], t[0])
        is_cab = (k == cars - 1 if cab_end > 0 else k == 0)
        # body shell (cab car shortened for the nose prism), skirt, roof
        bl = 11.2 if is_cab else 12.85
        bcx, bcy = p[0] - t[0] * cab_end * (12.85 - bl) * (1 if is_cab else 0), p[1] - t[1] * cab_end * (12.85 - bl) * (1 if is_cab else 0)
        w.col(*body, gloss=0.55); w.box(bcx, bcy, z + 2.02, bl, 1.45, 1.52, rot)
        w.col(0.055, 0.055, 0.06, 0.2); w.box(p[0], p[1], z + 0.48, 12.6, 1.38, 0.48, rot)   # skirt / underframe
        w.col(*roof, gloss=0.4); w.box(bcx, bcy, z + 3.66, bl - 0.3, 1.28, 0.15, rot)
        if not w.lod:
            w.col(roof[0] * 0.65, roof[1] * 0.65, roof[2] * 0.65, 0.3)
            for dx in (-6.5, 0.0, 6.5):
                w.box(p[0] + t[0] * dx, p[1] + t[1] * dx, z + 3.88, 1.8, 0.75, 0.08, rot)  # AC pods
        for sy in (-1, 1):
            gx, gy = bcx + n[0] * sy * 1.46, bcy + n[1] * sy * 1.46
            w.glass(); panel(w, gx, gy, z + 2.62, bl - 0.7, 0.52, rot, sy)                    # window band
            w.col(*stripe, gloss=0.5); panel(w, gx, gy, z + 1.28, bl - 0.4, 0.30, rot, sy)    # livery stripe
            if not w.lod:
                w.col(*body, gloss=0.55)
                for dx in (-9.6, -6.4, -3.2, 0.0, 3.2, 6.4, 9.6):                             # window pillars
                    panel(w, gx + t[0] * dx, gy + t[1] * dx, z + 2.62, 0.14, 0.54, rot, sy)
                w.col(*door, gloss=0.5)
                for dx in (-10.8, 10.8):                                                      # plug doors
                    if abs(dx) < bl - 0.6:
                        panel(w, gx + t[0] * dx, gy + t[1] * dx, z + 1.85, 0.72, 1.05, rot, sy)
                        w.glass(); panel(w, gx + t[0] * dx, gy + t[1] * dx, z + 2.45, 0.55, 0.42, rot, sy)
        w.col(0.03, 0.03, 0.035, 0.2)
        for dx in (-9.5, 9.5):
            w.box(p[0] + t[0] * dx, p[1] + t[1] * dx, z + 0.32, 1.7, 1.22, 0.32, rot)        # bogies
        if k in (1, cars - 2) and cars > 3:
            w.steel_dark()
            a = (p[0] - t[0] * 2.2, p[1] - t[1] * 2.2, z + 3.85); b = (p[0] + t[0] * 2.2, p[1] + t[1] * 2.2, z + 3.85)
            top = (p[0], p[1], z + 5.28)
            w.beam(a, top, 0.07, 0.07); w.beam(b, top, 0.07, 0.07)
            w.box(p[0], p[1], z + 5.34, 0.06, 0.95, 0.05, rot)                               # pantograph head at wire
        if is_cab:
            # tapered nose prism from the body end to a lower, narrower cab front
            ex, ey = p[0] + t[0] * cab_end * 9.55, p[1] + t[1] * cab_end * 9.55
            fx, fy = p[0] + t[0] * cab_end * 13.1, p[1] + t[1] * cab_end * 13.1
            def Q(along, across, zz):
                bx, by = (ex, ey) if along == 0 else (fx, fy)
                return (bx + n[0] * across, by + n[1] * across, zz)
            w.col(*nose, gloss=0.6)
            for sy in (-1, 1):
                w.quad(Q(0, sy * 1.45, z + 0.55), Q(1, sy * 1.18, z + 0.55), Q(1, sy * 1.18, z + 2.5), Q(0, sy * 1.45, z + 3.5)) \
                    if sy * cab_end > 0 else w.quad(Q(1, sy * 1.18, z + 0.55), Q(0, sy * 1.45, z + 0.55), Q(0, sy * 1.45, z + 3.5), Q(1, sy * 1.18, z + 2.5))
            w.quad(Q(0, -1.45, z + 3.5), Q(0, 1.45, z + 3.5), Q(1, 1.18, z + 2.5), Q(1, -1.18, z + 2.5)) \
                if cab_end > 0 else w.quad(Q(0, 1.45, z + 3.5), Q(0, -1.45, z + 3.5), Q(1, -1.18, z + 2.5), Q(1, 1.18, z + 2.5))
            w.glass()                                                                          # windshield
            w.quad(Q(1, -1.05, z + 1.95), Q(1, 1.05, z + 1.95), Q(1, 1.05, z + 2.48), Q(1, -1.05, z + 2.48)) \
                if cab_end > 0 else w.quad(Q(1, 1.05, z + 1.95), Q(1, -1.05, z + 1.95), Q(1, -1.05, z + 2.48), Q(1, 1.05, z + 2.48))
            w.col(0.62, 0.60, 0.50, 0.7)                                                      # headlights
            for sy in (-1, 1):
                hx, hy = fx + n[0] * sy * 0.85, fy + n[1] * sy * 0.85
                w.box(hx, hy, z + 1.15, 0.10, 0.22, 0.16, rot)

def quay_detail(w, pts, water_side=1):
    """QA4 boat-level quay furniture along a quay polyline: bollards, fender piles on the
    water face, a pale edge line, ladders and lamps. Each item is land/water validated."""
    L = plen(pts); s = 6.0
    while s < L:
        p, t, n = at_s(pts, s); rot = math.atan2(t[1], t[0])
        if VMAP.solid(p[0], p[1]) > 0.55 and not VMAP.in_building(p[0], p[1]):
            w.col(0.16, 0.17, 0.18, 0.4); w.cyl(p[0], p[1], G, G + 0.72, 0.19, 6)     # bollard
            w.col(0.62, 0.62, 0.58, 0.3); w.box(p[0], p[1], G + 0.78, 0.32, 0.19, 0.10, rot)  # pale cap, reads at night
        fx, fy = p[0] + n[0] * 1.15 * water_side, p[1] + n[1] * 1.15 * water_side
        if False:   # 2026-12-18 (Bhoom): posts in the water with no collision, some mid-canal - removed
            w.col(0.30, 0.24, 0.17, 0.1); w.cyl(fx, fy, -1.9, 1.95, 0.24, 6)          # fender pile, sunk, paler+thicker
            w.col(0.16, 0.22, 0.15, 0.1); w.cyl(fx, fy, -0.30, 0.45, 0.26, 6)         # algae band
            w.col(0.88, 0.86, 0.78, 0.35); w.cyl(fx, fy, 1.35, 1.72, 0.26, 6)         # reflective band (invisible at night before)
        s += 13.0
    w.col(0.44, 0.43, 0.40, 0.1)   # pale coping/edge line, land-validated segments only
    pp = resample(pts, 9.0)
    for a, b in zip(pp, pp[1:]):
        if VMAP.solid(*a) < 0.5 or VMAP.solid(*b) < 0.5: continue
        w.beam((a[0], a[1], G + 0.045), (b[0], b[1], G + 0.045), 0.55, 0.05)
    s = 40.0
    while s < L:
        p, t, n = at_s(pts, s)
        lx, ly = p[0] - n[0] * 2.2 * water_side, p[1] - n[1] * 2.2 * water_side
        if VMAP.solid(lx, ly) > 0.55 and not VMAP.in_building(lx, ly):
            lamp_post(w, lx, ly, math.atan2(n[1] * water_side, n[0] * water_side))
        s += 38.0

def apron_dressing(w, pts, water_side=1, kinds=('container', 'crates', 'truck', 'barriers'), base=0.0, spacing=18.5, cranes=False):
    """Continuous edge dressing for a long quay (round 4, QA3 B1: clusters every
    34 m left huge bare gaps and the foreground apron empty from a boat).
    Stations every `spacing` m, each filled edge-to-edge: a tall main element
    (2-3-high container / truck / crate wall) at the real water edge plus a
    crate/barrier secondary filling the rest of the station, a second row
    behind on alternate stations, moored workboats in the foreground water.
    Every footprint land/building-validated; if the main element does not fit
    (warehouse close to the edge) smaller fallbacks are tried at shifted
    offsets so no station stays bare. Collision boxes for the big masses."""
    L = plen(pts); s = spacing * 0.5; k = 0
    while s < L - 6:
        p, t, n = at_s(pts, s); rot = math.atan2(t[1], t[0])
        ix, iy = -water_side * n[0], -water_side * n[1]   # inland direction
        # find the real edge: first inland offset that is land with water behind it
        edge = None
        off = -16.0
        while off < 72.0:
            if (VMAP.solid(p[0] + ix * off, p[1] + iy * off) > 0.6
                    and VMAP.solid(p[0] + ix * (off - 7), p[1] + iy * (off - 7)) < 0.3):
                edge = off; break
            off += 2.0
        e0 = edge if edge is not None else base
        kind = kinds[k % len(kinds)]; k += 1
        def place(off, hl, hw, along=0.0):
            x = p[0] + ix * off + t[0] * along; y = p[1] + iy * off + t[1] * along
            for dx, dy in ((-hl, -hw), (hl, -hw), (hl, hw), (-hl, hw), (0, 0)):
                px = x + dx * math.cos(rot) - dy * math.sin(rot)
                py = y + dx * math.sin(rot) + dy * math.cos(rot)
                if VMAP.solid(px, py) < 0.6 or VMAP.in_building(px, py): return None
            return x, y
        def place_any(hl, hw, along, offs=(4.2, 3.4, 5.4, 6.8, 2.6)):
            for o in offs:
                q = place(e0 + o, hl, hw, along)
                if q: return q
            for da in (-3.0, 3.0):
                for o in offs:
                    q = place(e0 + o, hl, hw, along + da)
                    if q: return q
            return None
        def crate_stack(cx, cy, wide=2, deep=2, high=3):
            for a in range(wide):
                for b in range(deep):
                    along = (a - (wide - 1) / 2) * 2.35; across = (b - (deep - 1) / 2) * 2.35
                    qx = cx + t[0] * along + ix * across; qy = cy + t[1] * along + iy * across
                    if VMAP.solid(qx, qy) < 0.6 or VMAP.in_building(qx, qy): continue
                    w.mat(PLANKS, 0.62, 0.53, 0.44)
                    w.box(qx, qy, G + 0.95, 1.10, 1.10, 0.95, rot + w.rng.uniform(-0.06, 0.06))
                    if high >= 2: w.box(qx, qy, G + 2.65, 0.98, 0.98, 0.75, rot + 0.18)
                    if high >= 3: w.box(qx, qy, G + 4.05, 0.82, 0.82, 0.65, rot - 0.14)  # round5: full 3rd layer, taller wall
        def barrier_run(cx, cy, count=3):
            for j in range(count):
                along = (j - (count - 1) / 2) * 3.1
                bx, by = cx + t[0] * along, cy + t[1] * along
                if VMAP.solid(bx, by) < 0.6 or VMAP.in_building(bx, by): continue
                w.col(0.52, 0.20, 0.035, 0.3); w.box(bx, by, G + 0.62, 1.42, 0.32, 0.62, rot)
                w.white(); w.box(bx, by, G + 1.05, 1.44, 0.34, 0.15, rot)
        # ---- main element, centre along=-3 (spans most of the station)
        placed_main = False
        if kind == 'container':
            q = place_any(6.2, 1.5, -3.0)
            if q:
                container(w, q[0], q[1], rot, levels=3); placed_main = True  # round5: always 3-high (boat stand-off read)
                if not w.lod: BLOCKS.append((q[0], q[1], math.degrees(rot), 6.3, 1.6, 0.4))
        elif kind == 'truck':
            q = place_any(7.8, 1.5, -1.5)
            if q:
                truck(w, q[0], q[1], rot + (math.pi if k % 2 else 0)); placed_main = True
                if not w.lod: BLOCKS.append((q[0], q[1], math.degrees(rot), 7.8, 1.6, 0.4))
            else:
                q = place_any(6.2, 1.5, -3.0)
                if q:
                    coach(w, q[0], q[1], rot + (0 if k % 2 else math.pi)); placed_main = True
        elif kind == 'crates':
            q = place_any(5.6, 2.6, -3.0, offs=(4.6, 3.8, 5.8, 7.0))
            if q:
                crate_stack(q[0], q[1], wide=5, deep=2, high=3); placed_main = True
                if not w.lod: BLOCKS.append((q[0], q[1], math.degrees(rot), 5.8, 2.8, 0.4))
        elif kind == 'barriers':
            q = place_any(6.2, 1.5, -3.0)
            if q:
                container(w, q[0], q[1], rot, levels=3); placed_main = True
                if not w.lod: BLOCKS.append((q[0], q[1], math.degrees(rot), 6.3, 1.6, 0.4))
            q2 = place(e0 + 2.4, 4.6, 0.5, -3.0)
            if q2: barrier_run(q2[0], q2[1], count=3)
        if not placed_main:
            # fallback: smaller masses that fit between edge and warehouse
            q = place_any(2.6, 2.6, -5.0, offs=(3.6, 4.6, 5.8, 2.8))
            if q: crate_stack(q[0], q[1], wide=2, deep=2, high=3)
            q = place_any(2.6, 1.2, 0.5, offs=(3.2, 4.4, 5.6))
            if q: barrier_run(q[0], q[1], count=2)
        # ---- secondary filling the rest of the station (along ~+6.4)
        if kind == 'truck':
            q = place_any(2.2, 2.4, 7.2, offs=(4.4, 3.6, 5.6, 6.8))
            if q: crate_stack(q[0], q[1], wide=2, deep=2, high=3)
        elif k % 2:
            q = place_any(2.4, 2.4, 6.4, offs=(4.4, 3.6, 5.6, 6.8))
            if q: crate_stack(q[0], q[1], wide=2, deep=2, high=3)
        else:
            q = place(e0 + 2.6, 2.6, 0.5, 6.4) or place(e0 + 4.2, 2.6, 0.5, 6.4)
            if q: barrier_run(q[0], q[1], count=2)
            q = place_any(2.2, 1.4, 6.4, offs=(6.2, 7.4, 5.2))
            if q: crate_stack(q[0], q[1], wide=2, deep=1, high=2)
        # ---- second row behind (round5 vert trim + taller: every 4th station
        # but 3-4 high, so the skyline steps up behind the edge row instead of
        # a continuous low second row eating verts)
        if k % 4 == 0:
            q = None
            for o in (9.2, 8.0, 10.6, 12.0):
                q = place(e0 + o, 6.2, 1.5, -1.0)
                if q: break
            if q:
                if k % 8 == 4:
                    truck(w, q[0], q[1], rot + (math.pi if k % 16 else 0))
                else:
                    container(w, q[0], q[1], rot, levels=3 if w.lod else (4 if k % 8 == 0 else 3))
                if not w.lod: BLOCKS.append((q[0], q[1], math.degrees(rot), 6.3, 1.6, 0.4))
        # moored workboat in the foreground water at the edge (only where the
        # edge scan found real water): fills the vast empty foreground
        if edge is not None and k % 4 == 1 and not w.lod:
            bx, by = p[0] + ix * (e0 - 4.0), p[1] + iy * (e0 - 4.0)   # tight to the bank, not mid-channel
            if VMAP.solid(bx, by) < 0.3 and not VMAP.in_building(bx, by):
                moored_boat(w, bx, by, rot + (math.pi if k % 8 == 1 else 0),
                            w.rng.choice([(0.16,0.17,0.18),(0.13,0.16,0.20),(0.22,0.12,0.07),(0.10,0.15,0.12)]),
                            scale=w.rng.choice([1.05, 1.2, 1.35]))
        # portal crane straddling the dressing (cruise quay only; Tronchetto has
        # none in reality) + tall lighting mast: vertical read at 80-150 m
        if cranes and edge is not None and k % 5 == 2:
            cx0, cy0 = p[0] + ix * (e0 + 9.5), p[1] + iy * (e0 + 9.5)
            crot = math.atan2(ix, -iy)   # boom (+local y) over the water
            legs_ok = True
            for sx in (-9, 9):
                for sy in (-7, 7):
                    lx = cx0 + sx * math.cos(crot) - sy * math.sin(crot)
                    ly = cy0 + sx * math.sin(crot) + sy * math.cos(crot)
                    if VMAP.solid(lx, ly) < 0.55 or VMAP.in_building(lx, ly): legs_ok = False
            if legs_ok: crane(w, cx0, cy0, crot)
        if edge is not None and k % 4 == 3:
            mx, my = p[0] + ix * (e0 + 13.0), p[1] + iy * (e0 + 13.0)
            if VMAP.solid(mx, my) > 0.6 and not VMAP.in_building(mx, my):
                mast(w, mx, my, h=19.0, arms=3)
        s += spacing

def truck(w, x, y, rot, z=G):
    """articulated lorry: cab + box trailer, muted fleet colours (port aprons)"""
    c = w.rng.choice([(0.40,0.40,0.39),(0.27,0.28,0.29),(0.10,0.13,0.20),(0.12,0.05,0.04),(0.05,0.10,0.08)])
    w.col(0.018, 0.018, 0.018, 0.0); w.box(x, y, z + 0.05, 7.6, 1.32, 0.05, rot)
    w.col(0.44, 0.44, 0.42, 0.25); w.box(x - math.cos(rot) * 1.6, y - math.sin(rot) * 1.6, z + 1.85, 5.6, 1.28, 1.45, rot)  # trailer
    w.col(*c, gloss=0.5); w.box(x + math.cos(rot) * 5.4, y + math.sin(rot) * 5.4, z + 1.35, 1.55, 1.22, 1.15, rot)          # cab
    w.glass(); w.box(x + math.cos(rot) * 6.55, y + math.sin(rot) * 6.55, z + 1.95, 0.45, 1.10, 0.55, rot)
    w.col(0.015, 0.015, 0.017, 0.1)
    for dx in (-5.6, -3.4, 4.6, 6.2):
        for sy in (-1, 1):
            w.box(x + math.cos(rot) * dx - math.sin(rot) * sy * 1.24, y + math.sin(rot) * dx + math.cos(rot) * sy * 1.24,
                  z + 0.50, 0.52, 0.16, 0.50, rot)

def container_stack(w, cx, cy, rot, cols, rows, z=G, fill=0.96, avoid=()):
    """a port container yard: aligned stacks in a grid, only where the whole box is on land
    and outside buildings (QA/Bhoom: stacks in the port yard, never a line crossing parking)"""
    c, s = math.cos(rot), math.sin(rot); placed = 0
    for r in range(rows):
        for k in range(cols):
            if w.rng.random() > fill: continue
            ox, oy = (k - (cols - 1) / 2) * 13.0, (r - (rows - 1) / 2) * 3.1
            x = cx + ox * c - oy * s; y = cy + ox * s + oy * c
            ok = True
            for dx, dy in ((-5.5, -1.1), (5.5, -1.1), (-5.5, 1.1), (5.5, 1.1), (0, 0)):
                px, py = x + dx * c - dy * s, y + dx * s + dy * c
                if VMAP.solid(px, py) < 0.6 or VMAP.in_building(px, py): ok = False; break
                for (ax, ay, arot, ahl, ahw) in avoid:   # never in a parking lot or on a road fork
                    ac, asn = math.cos(arot), math.sin(arot)
                    if abs((px - ax) * ac + (py - ay) * asn) <= ahl and abs(-(px - ax) * asn + (py - ay) * ac) <= ahw: ok = False; break
                if not ok: break
            if not ok: continue
            container(w, x, y, rot, z, levels=2 + (w.rng.random() < 0.75) + (w.rng.random() < 0.40)); placed += 1  # QA4 denser yard, 2-4 high
    return placed

def moored_boat(w, x, y, rot, colour=(0.16, 0.17, 0.18), cabin=True, scale=1.0, mast_h=4.6):
    """small workboat / motoscafo moored along a quay (round5: tapered hull
    sections + gunwale + small cabin -- the old stern box + white cabin box
    read as a floating grey slab, QA4 A1/B1)"""
    # 2026-12-18 (Bhoom): baked boats had no collision and littered the west quays - removed.
    # The game's own moored-boat system (render/MooredBoats, with collisions) fills the quays.
    return
    c, s_ = math.cos(rot), math.sin(rot)
    def P(lx, ly, lz): return (x + (lx * c - ly * s_) * scale, y + (lx * s_ + ly * c) * scale,
                               lz * (0.75 + 0.25 * scale) - 0.30)  # hull sunk into the water
    secs = [(-4.2, 0.80), (-2.0, 1.12), (2.2, 1.12), (4.6, 0.08)]   # stern -> bow point
    w.col(*colour, gloss=0.45)
    for sy in (-1, 1):
        for (lx0, hw0), (lx1, hw1) in zip(secs, secs[1:]):
            a, b = P(lx0, sy * hw0, 0.02), P(lx1, sy * hw1, 0.02)
            a2, b2 = P(lx0, sy * hw0, 1.02), P(lx1, sy * hw1, 1.06)
            if sy > 0: w.quad(b, a, a2, b2)
            else: w.quad(a, b, b2, a2)
    w.quad(P(-4.2, 0.80, 0.02), P(-4.2, -0.80, 0.02), P(-4.2, -0.80, 1.02), P(-4.2, 0.80, 1.02))  # transom
    w.col(0.10, 0.075, 0.05, 0.15)   # dark timber deck + gunwale cap
    for (lx0, hw0), (lx1, hw1) in zip(secs, secs[1:]):
        w.quad(P(lx0, -hw0 * 0.94, 1.00), P(lx1, -hw1 * 0.94, 1.04),
               P(lx1, hw1 * 0.94, 1.04), P(lx0, hw0 * 0.94, 1.00))
    for sy in (-1, 1):
        for (lx0, hw0), (lx1, hw1) in zip(secs, secs[1:]):
            a, b = P(lx0, sy * (hw0 + 0.05), 1.02), P(lx1, sy * (hw1 + 0.05), 1.06)
            a2, b2 = P(lx0, sy * (hw0 + 0.05), 1.16), P(lx1, sy * (hw1 + 0.05), 1.20)
            if sy > 0: w.quad(b, a, a2, b2)
            else: w.quad(a, b, b2, a2)
    if cabin:
        cx, cy = P(-0.6, 0, 0)[:2]
        w.col(0.34, 0.34, 0.33, 0.35)
        w.box(cx, cy, 1.52 * (0.75 + 0.25 * scale) - 0.30, 1.25 * scale, 0.72 * scale, 0.46 * scale, rot)
        w.glass()
        for sy in (-1, 1):   # window band as flat panels, not a second box
            gx, gy = P(-0.6, sy * 0.74, 0)[:2]
            panel(w, gx, gy, 1.72 * (0.75 + 0.25 * scale) - 0.30, 1.12 * scale, 0.22 * scale, rot, sy)
        w.col(0.16, 0.16, 0.16, 0.3)
        w.box(cx, cy, 2.02 * (0.75 + 0.25 * scale) - 0.30, 1.42 * scale, 0.84 * scale, 0.06, rot)  # roof
    if not w.lod:
        w.steel_dark(); w.cyl(*P(1.7, 0, 0)[:2], 0.70, mast_h - 0.30, 0.045, 5)

def car_rows(w, cx, cy, rot, rows, per_row, z=G, row_gap=6.2, car_gap=2.65, fill=0.94, validate=True, vans=0.06):
    """parked rows: cars nose-in perpendicular to the row axis; skipped where not on land / inside a building.
    Semplice (LOD chunks) caps the fill so denser rows stay inside the vertex budget."""
    if w.lod: fill = min(fill, 0.87)   # Semplice: rows must still read full (QA3)
    c, s = math.cos(rot), math.sin(rot); placed = 0
    for r in range(rows):
        oy = (r - (rows - 1) / 2) * row_gap
        for k in range(per_row):
            ox = (k - (per_row - 1) / 2) * car_gap
            if w.rng.random() > fill: continue
            x = cx + ox * c - oy * s; y = cy + ox * s + oy * c
            if validate == 'land':
                if VMAP.solid(x, y) < 0.55: continue
            elif validate and (VMAP.solid(x, y) < 0.55 or VMAP.in_building(x, y)): continue
            facing = rot + math.pi / 2 + (math.pi if (r % 2 and w.rng.random() < 0.7) else 0) + w.rng.uniform(-0.03, 0.03)
            car(w, x, y, facing, z, van=w.rng.random() < vans, simple=(0 < r < rows - 1)); placed += 1
    return placed

def parking_bays(w, cx, cy, rot, rows, per_row, z=G + 0.02, row_gap=6.2, car_gap=2.65):
    """painted bay lines under car rows"""
    c, s = math.cos(rot), math.sin(rot); w.white()
    for r in range(rows):
        oy = (r - (rows - 1) / 2) * row_gap
        for k in range(per_row + 1):
            ox = (k - per_row / 2) * car_gap
            x = cx + ox * c - oy * s; y = cy + ox * s + oy * c
            if VMAP.solid(x, y) < 0.55: continue
            def BP(dx, dy): return (x + dx * c - dy * s, y + dx * s + dy * c, z)
            w.quad(BP(-0.06, -2.4), BP(0.06, -2.4), BP(0.06, 2.4), BP(-0.06, 2.4))  # flat, was a 30-vert box

# ---------------------------------------------------------------- Ponte della Liberta
# Road centreline hand-traced from the map's carriageway bridge lines (w=7 ways) + satellite:
# Venice-end curve at Santa Croce, then the long straight NW to the mainland.
ROAD = [(-1852, 862), (-1854, 920), (-1858, 990), (-1866, 1050), (-1882, 1105), (-1912, 1168),
        (-1948, 1212), (-2015, 1268), (-2153, 1382), (-2289, 1511), (-2554, 1724), (-2774, 1899),
        (-3247, 2277), (-3800, 2720), (-4294, 3113), (-4597, 3356)]
ROAD_L = plen(ROAD)
def road_z(s):
    # deck height: ramps up from the interchange, then ~6.6 m over the lagoon
    return 3.2 + 3.4 * min(1.0, max(0.0, s / 260.0))
def bridge_z(s):
    # Cannaregio crossing: QA-246 round2 FAIL -- even crown 7.8 m over a 36 m
    # opening read as a long low flat-topped embankment at boat distance.
    # Round 4 (QA3 deck hump exaggerated): broader, lower hump -- deck crown
    # ~8.8 m, arch crown ~7.2 m over the 30 m opening, parapet near-flat like
    # the reference; z at s=0 / s>=110 stays within ~0.25 m of round 3.
    # round5: flatter still (QA4 rollercoaster hump vs ref near-flat deck):
    # crown deck ~7.5 m, broader sigma so approaches stay put
    return road_z(s) + 3.6 * math.exp(-((s - 53.0) / 44.0) ** 2)
def rail_line():
    # rail deck NE of the road (n is the left/SW normal heading to the mainland, so NE is -n),
    # converging at the Venice end into the Santa Lucia throat without crossing the road deck
    pts = []
    s = 0.0
    while s <= ROAD_L:
        p, t, n = at_s(ROAD, s)
        off = -(21.0 + 12.0 * min(1.0, s / 700.0))
        pts.append((p[0] + n[0] * off, p[1] + n[1] * off)); s += 60.0
    return pts
RAIL = rail_line()
def rail_z(s): return road_z(s) + 0.55

def catenary_portal(w, p, t, n, half_w, z):
    w.steel_dark()
    for side in (-1, 1):
        x, y = p[0] + n[0] * half_w * side, p[1] + n[1] * half_w * side
        w.cyl(x, y, z, z + 6.4, 0.23, 7)
    a = (p[0] - n[0] * half_w, p[1] - n[1] * half_w, z + 6.4)
    b = (p[0] + n[0] * half_w, p[1] + n[1] * half_w, z + 6.4)
    w.beam(a, b, 0.46, 0.62)
    if not w.lod:
        for off in (-2.6, 2.6):
            x, y = p[0] + n[0] * off, p[1] + n[1] * off
            w.cyl(x,y,z+5.75,z+6.4,.046,5)
            w.col(.19,.28,.24,.25)
            w.cyl(x,y,z+5.97,z+6.24,.115,7)

def wire(w, path, height, start=0):
    # Load-bearing cable is a parabola per bay. Keep the contact wire level.
    length = plen(path)
    w.steel_dark()
    w.strip(path,0,.053,0,zfn=height,step=12)
    if w.lod: return
    base = -start % 46 - 46
    while base < length:
        a,b = max(0,base), min(length,base+46)
        def point(u):
            x,y = at_s(path,u)[0]
            t = (u-base)/46
            return x,y,height(u)+1.04-2.52*t*(1-t)
        prev = point(a)
        for k in range(1,7):
            u = a+(b-a)*k/6
            q = point(u)
            if b>a:
                begin=len(w.m.v)
                w.quad(prev,q,(*q[:2],q[2]+.046),(*prev[:2],prev[2]+.046))
                if k%2:
                    x,y,z=q
                    w.quad((x-.02,y,height(u)),(x+.02,y,height(u)),(x+.02,y,z),(x-.02,y,z))
                for i in range(begin,len(w.m.v)):
                    v=w.m.v[i]
                    t=((u if abs(v[2]-q[2]) < .06 else u-(b-a)/6)-base)/46
                    weight=4*t*(1-t) if v[2]>height(u)+.20 else 0
                    w.m.v[i]=v[:6]+(weight,-987.)+v[8:]
            prev=q
        base += 46


def track(w, pts, z, zfn=None, sleepers=True, bed=True, rusty=False, flat_sleepers=False):
    """ballast bed + twin rails (+ sleeper bands) along a line; z = rail-top base height fn"""
    # QA4: ballast is pale crushed stone, sleepers dark against it, rail heads bright --
    # the old near-black bed swallowed sleepers/rails and the whole throat read as a slab.
    # Santa Lucia station tracks sit on rusty-orange ballast (Bhoom satellite 2026-12-17).
    if bed:
        if rusty: w.col(0.115, 0.062, 0.038, 0.0)
        else: w.col(0.088, 0.082, 0.074, 0.0)
        w.strip(pts, 0, 5.4 if w.lod else 4.9, z, zfn, step=16.0)
    if sleepers:
        w.col(0.038, 0.030, 0.024, 0.0) if rusty else w.col(0.038, 0.032, 0.027, 0.0)
        L = plen(pts); s = 0.0
        while s < L:
            p, t, n = at_s(pts, s); zz = zfn(s) if zfn else z
            if flat_sleepers:
                # top face only (6 verts): 25 station tracks cannot afford sleeper boxes
                rot = math.atan2(t[1], t[0]); c, sn = math.cos(rot), math.sin(rot)
                def SP(lx, ly): return (p[0] + lx * c - ly * sn, p[1] + lx * sn + ly * c, zz + 0.055)
                w.quad(SP(-0.30, -1.58), SP(0.30, -1.58), SP(0.30, 1.58), SP(-0.30, 1.58))
                s += 6.8 if w.lod else 1.25
            else:
                w.box(p[0], p[1], zz + 0.03, 0.30, 1.58, 0.05, math.atan2(t[1], t[0])); s += 7.2 if w.lod else 2.4
    w.col(0.55, 0.57, 0.59, 0.85)  # shiny rail heads, wide enough to survive at aerial range
    for off in (-0.72, 0.72):
        if not w.lod:
            w.col(.17,.115,.084,.35)
            w.deck(offset(pts,off),.086,z+.135,.09,zfn=(lambda u: zfn(u)+.135) if zfn else None,
                   top_mat=w.steel,side_mat=lambda: w.col(.17,.115,.084),step=24)
            w.col(.55,.57,.59,.85)
        w.strip(pts, off, 0.20 if w.lod else 0.14, z + 0.15, (lambda s: zfn(s) + 0.15) if zfn else None, step=16.0)

def brick_viaduct(w, lod, start, end):
    """Ponte della Liberta rail viaduct, Venice end (s 105..437): real 3D brick arch walls.

    Replaces the zero-thickness spandrel bands whose bottom edge hung as pointed teeth
    0.8-2.9 m above the water, unaligned with the piers (Bhoom boat-level screenshots
    2026-12-17). Each span is a pair of 1.6 m thick brick walls (outer face flush with
    the deck edge) whose bottom edge is the arch intrados, joined by a brick barrel
    vault across the full width, so the opening reads as a tunnel from a boat. Piers
    are transverse brick walls across the whole deck, sunk to z=-2.3, with stone
    plinths at the waterline and cutwater noses pointing out into the lagoon."""
    # Historical 222 spans. Use the surveyed Venice end and distribute the
    # remainder along the mapped line. Own a span by its starting chainage.
    chain = [105.0] + [114.0 + 19.0*k for k in range(18)]
    # Preserve the three navigation lanes used by Periplo and Trifoglio.
    # Wider bays at the crossings and the old 38 m pile spacing at the bend.
    for stop,count in [(871,28),(899,1),(1515,39),(1548,1),(1976,28),(2280,8),(ROAD_L,99)]:
        last=chain[-1]
        chain.extend(last+(stop-last)*i/count for i in range(1,count+1))
        chain[-1]=stop
    assert len(chain)==223
    # Mototopo needs a wider turning envelope at the throat bend and
    # three oblique approaches. Spring a double-length arch from the
    # two neighbouring abutments instead of a pier in the fairway.
    for crossing in (266,654,1120,2993):
        pier=min(chain,key=lambda u:abs(u-crossing))
        assert abs(pier-crossing)<1
        chain.remove(pier)
    pier_s = [u for u in chain if start <= u < end or u == end == ROAD_L]
    def top_z(s): return rail_z(s) - 1.50                      # wall top, tucked into the deck slab
    def arch_z(sa, sb, u):
        s = sa + (sb - sa) * u
        crown = top_z(s) - 0.85; spring = 0.85
        return spring + (crown - spring) * math.sin(math.pi * u) ** 1.25
    def pt(s, off, z):
        p, t, n = at_s(RAIL, s)
        return (p[0] + n[0] * off, p[1] + n[1] * off, z)
    # ---- piers: transverse walls into the water, plinth + string course + cutwaters
    for s in pier_s:
        p, t, n = at_s(RAIL, s); rot = math.atan2(t[1], t[0]); zt = top_z(s) + 0.05; zb = -2.3
        tx,ty=p[0]-11.5*n[0],p[1]-11.5*n[1]
        w.concrete()
        # A continuous crosshead carries the second deck from the masonry
        # pier. No overlapping rows of footings in the turning channel.
        w.box(tx,ty,zt-.35,1.6,6.1,.55,rot)
        w.beam(pt(s,-4.7,zt-2.95),pt(s,-14.5,zt-.31),2.6,.88)
        if 1976<=s<=2280:
            w.pier_pair(p,t,n,3.6,rail_z(s)-1.7,r=1.0,block=not lod,clearance=rail_z(s)-1.7)
            continue
        w.brick(); w.box(p[0], p[1], (zt + zb) / 2, 1.8, 6.3, (zt - zb) / 2, rot)
        w.mat(ISTRIAN_WORN, 0.42, 0.44, 0.40)
        w.box(p[0], p[1], -0.05, 2.05, 6.55, 0.75, rot)         # stone plinth, bottom -0.8
        w.col(0.085, 0.11, 0.085, 0.1)
        w.box(p[0], p[1], 0.05, 2.12, 6.62, 0.42, rot)          # algae band at the waterline
        w.mat(ISTRIAN, 0.80, 0.76, 0.68)
        w.box(p[0], p[1], 0.88, 1.95, 6.45, 0.18, rot)          # string course above the plinth
        for side in (-1, 1):                                    # cutwater nose, sloped top
            def C(along, across, z, side=side):
                return (p[0] + t[0] * along + n[0] * across * side,
                        p[1] + t[1] * along + n[1] * across * side, z)
            w.brick()
            for sgn in (-1, 1):  # two cheeks: base corner -> tip, bottom -> sloped top
                w.quad(C(1.8 * sgn, 6.3, zb), C(0, 8.15, zb), C(0, 8.15, 0.85), C(1.8 * sgn, 6.3, 1.95))
                w.quad(C(0, 8.15, zb), C(1.8 * sgn, 6.3, zb), C(1.8 * sgn, 6.3, 1.95), C(0, 8.15, 0.85))
                w.tri(C(1.8 * sgn, 6.3, 1.95), C(0, 8.15, 0.85), C(0, 6.3, 1.95))
                w.tri(C(0, 8.15, 0.85), C(1.8 * sgn, 6.3, 1.95), C(0, 6.3, 1.95))
            w.mat(ISTRIAN_WORN, 0.42, 0.44, 0.40)                # plinth carried round the nose
            for sgn in (-1, 1):
                w.quad(C(2.05 * sgn, 6.45, -0.8), C(0, 8.3, -0.8), C(0, 8.3, 0.7), C(2.05 * sgn, 6.45, 0.7))
                w.quad(C(0, 8.3, -0.8), C(2.05 * sgn, 6.45, -0.8), C(2.05 * sgn, 6.45, 0.7), C(0, 8.3, 0.7))
        if not lod and VMAP.solid(p[0], p[1]) < 0.3:
            BLOCKS.append((p[0], p[1], math.degrees(rot), 2.1, 8.2, rail_z(s) - 2.35))
    # ---- arch spans: thick walls both faces + barrel vault + stone arch ring / cornice
    nseg = 4 if lod else 9
    if end < ROAD_L: pier_s.append(next(u for u in chain if u >= end))
    for sa, sb in zip(pier_s, pier_s[1:]):
        if 1976<=sa<2280: continue
        for k in range(nseg):
            u0, u1 = k / nseg, (k + 1) / nseg
            s_a, s_b = sa + (sb - sa) * u0, sa + (sb - sa) * u1
            za, zb2 = arch_z(sa, sb, u0), arch_z(sa, sb, u1)
            ta, tb = top_z(s_a), top_z(s_b)
            for side in (-1, 1):
                oo, oi = 5.78 * side, 4.18 * side               # outer / inner face offsets (1.6 m wall)
                ob0, ob1 = pt(s_a, oo, za), pt(s_b, oo, zb2)    # outer bottom (intrados)
                ot0, ot1 = pt(s_a, oo, ta), pt(s_b, oo, tb)
                ib0, ib1 = pt(s_a, oi, za), pt(s_b, oi, zb2)
                it0, it1 = pt(s_a, oi, ta), pt(s_b, oi, tb)
                w.brick()
                if side > 0:
                    w.quad(ob1, ob0, ot0, ot1)                  # outer face, normal +n
                    w.quad(ib0, ib1, it1, it0)                  # inner face, normal -n
                else:
                    w.quad(ob0, ob1, ot1, ot0)
                    w.quad(ib1, ib0, it0, it1)
                w.mat(BRICK0, 0.52, 0.47, 0.43)                 # arch ring underside (wall thickness)
                if side > 0: w.quad(ob0, ob1, ib1, ib0)
                else: w.quad(ob1, ob0, ib0, ib1)
                w.brick()
                if side > 0: w.quad(ot1, ot0, it0, it1)         # wall top (buried in deck, closes the solid)
                else: w.quad(ot0, ot1, it1, it0)
                # stone arch ring (archivolt) proud of the outer face + cornice band at the top
                ro = 5.92 * side
                rb0, rb1 = pt(s_a, ro, za), pt(s_b, ro, zb2)
                rt0, rt1 = pt(s_a, ro, za + 0.55), pt(s_b, ro, zb2 + 0.55)
                w.mat(ISTRIAN, 0.82, 0.78, 0.70)
                if side > 0:
                    w.quad(rb1, rb0, rt0, rt1); w.quad(rb0, rb1, ob1, ob0)
                else:
                    w.quad(rb0, rb1, rt1, rt0); w.quad(rb1, rb0, ob0, ob1)
                cb0, cb1 = pt(s_a, ro, ta - 0.38), pt(s_b, ro, tb - 0.38)
                ct0, ct1 = pt(s_a, ro, ta + 0.04), pt(s_b, ro, tb + 0.04)
                if side > 0: w.quad(cb1, cb0, ct0, ct1)
                else: w.quad(cb0, cb1, ct1, ct0)
            # barrel vault across the width between the inner faces (dark brick soffit)
            w.mat(BRICK0, 0.46, 0.42, 0.39)
            across = 1
            for j in range(across):
                o0 = -4.18 + 8.36 * j / across; o1 = -4.18 + 8.36 * (j + 1) / across
                a0, a1 = pt(s_a, o0, za), pt(s_a, o1, za)
                b0, b1 = pt(s_b, o0, zb2), pt(s_b, o1, zb2)
                w.quad(b0, a0, a1, b1)                          # normal down into the opening

def cannaregio_bridges(w, lod):
    """Canale di Cannaregio crossing, Venice end of the Ponte della Liberta.

    Bhoom's Street View (2026-12-17): the road crosses the canal on a single
    red-brick arch (brick parapet, mesh/glass fence, tram track on the east
    side, green lamps), and just before it (east/south-east along the canal)
    a separate dark wooden pedestrian arch with steel railing and steps.
    In game the road was a flat deck on two pier pairs at z~3.5 -- a dark
    slab blocking the canal from a boat. The arch walls below replace those
    piers (suppressed in liberta_chunk for s<110); the deck humps via
    bridge_z so the crown clears boats. Canal centre at the road is
    s~53, world (-1854, 915); wooden bridge centre (-1792, 872)."""
    sa, sb = 20.0, 86.0   # round 3: spandrel run cut to 66 m so the opening dominates the face
    BRICK_FACE = (0.82, 0.46, 0.36)   # build273: lifted again -- in rain/fog at 200 m+ the face vanished   # deep red-brown, lifted so texture survives at 100 m
    def arch_z(s):
        # arch opening proper is s 38..68 (30 m, crown ~7.6 m); outside it the
        # spandrel wall runs solid to the waterline as embankment. Exponent < 1
        # steepens the springings so the curve reads from a boat, not a segment.
        u = (s - 38.0) / 30.0
        if u <= 0.0 or u >= 1.0: return 0.20
        crown = bridge_z(53.0) - 0.95   # arch crown ~6.5 m: boat clearance kept as deck flattened
        return 0.20 + (crown - 0.20) * math.sin(math.pi * u) ** 0.62
    def pt(s, off, z):
        p, t, n = at_s(ROAD, s)
        return (p[0] + n[0] * off, p[1] + n[1] * off, z)
    nseg = 22 if lod else 44
    for k in range(nseg):
        s_a = sa + (sb - sa) * k / nseg; s_b = sa + (sb - sa) * (k + 1) / nseg
        za, zb = arch_z(s_a), arch_z(s_b)
        ta, tb = bridge_z(s_a) + 0.85, bridge_z(s_b) + 0.85   # parapet top, raised for silhouette
        for side in (-1, 1):
            oo, oi = 10.05 * side, 8.45 * side
            ob0, ob1 = pt(s_a, oo, za), pt(s_b, oo, zb)
            ot0, ot1 = pt(s_a, oo, ta), pt(s_b, oo, tb)
            ib0, ib1 = pt(s_a, oi, za), pt(s_b, oi, zb)
            it0, it1 = pt(s_a, oi, ta), pt(s_b, oi, tb)
            w.mat(BRICK0, *BRICK_FACE)
            if side > 0:
                w.quad(ob1, ob0, ot0, ot1); w.quad(ib0, ib1, it1, it0)
            else:
                w.quad(ob0, ob1, ot1, ot0); w.quad(ib1, ib0, it0, it1)
            w.mat(BRICK0, 0.42, 0.28, 0.23)                  # arch ring underside, dark brick
            if side > 0: w.quad(ob0, ob1, ib1, ib0)
            else: w.quad(ob1, ob0, ib0, ib1)
            w.mat(ISTRIAN, 0.80, 0.76, 0.68)                 # stone coping on parapet
            if side > 0: w.quad(ot1, ot0, it0, it1)
            else: w.quad(ot0, ot1, it1, it0)
            # archivolt ring proud of the outer face, wide + pale against the dark
            # face so the arch curve survives at boat distance + white string course
            ro = 10.30 * side
            rb0, rb1 = pt(s_a, ro, za), pt(s_b, ro, zb)
            rt0, rt1 = pt(s_a, ro, za + 1.15), pt(s_b, ro, zb + 1.15)
            # voussoir ring (round 4, QA3 tan checker): subtle alternating
            # brick tones only, narrow wedges -- radial joints, not checkerboard
            if k % 2 == 0: w.mat(BRICK0, 0.88, 0.52, 0.40)
            else: w.mat(BRICK0, 0.72, 0.40, 0.31)
            if side > 0:
                w.quad(rb1, rb0, rt0, rt1); w.quad(rb0, rb1, ob1, ob0)
            else:
                w.quad(rb0, rb1, rt1, rt0); w.quad(rb1, rb0, ob0, ob1)
            # thin pale stone line crowning the ring: the arch curve keeps
            # contrast at boat distance on both faces (QA3 west face flat)
            lt0, lt1 = pt(s_a, ro, za + 1.34), pt(s_b, ro, zb + 1.34)
            w.mat(ISTRIAN, 0.92, 0.88, 0.78)   # build273: pale stone crown line restored -- arch curve must read in rain at 250 m
            if side > 0: w.quad(rt1, rt0, lt0, lt1)
            else: w.quad(rt0, rt1, lt1, lt0)
            # dark mortar bands across the spandrel (clipped above the arch
            # curve): horizontal rhythm so the face is not flat maroon
            for bz in (2.6, 4.6):
                if bz > za + 1.45 and bz > zb + 1.45 and bz < bridge_z(s_a) - 1.35:
                    mb0, mb1 = pt(s_a, ro, bz), pt(s_b, ro, bz)
                    mt0, mt1 = pt(s_a, ro, bz + 0.16), pt(s_b, ro, bz + 0.16)
                    w.mat(BRICK0, 0.50, 0.28, 0.22)
                    if side > 0: w.quad(mb1, mb0, mt0, mt1)
                    else: w.quad(mb0, mb1, mt1, mt0)
            ca, cb = bridge_z(s_a) + 0.38, bridge_z(s_b) + 0.38   # in parapet band, continuous over arch like ref
            cb0, cb1 = pt(s_a, ro, ca), pt(s_b, ro, cb)
            ct0, ct1 = pt(s_a, ro, ca + 0.30), pt(s_b, ro, cb + 0.30)
            w.mat(ISTRIAN, 0.95, 0.91, 0.82)   # the ONE string course, like the ref; build273 brighter for rain/fog
            if side > 0: w.quad(cb1, cb0, ct0, ct1)
            else: w.quad(cb0, cb1, ct1, ct0)
            # round5: second springing string course REMOVED (ref has one)
            # mesh fence above the parapet: dark segmented panels with gaps,
            # posts every bay + two rails (pale solid band before, QA-246)
            fa, fb = ta + 0.06, tb + 0.06
            f0, f1 = pt(s_a, 9.25 * side, fa), pt(s_b, 9.25 * side, fb)
            g0, g1 = pt(s_a, 9.25 * side, fa + 1.40), pt(s_b, 9.25 * side, fb + 1.40)
            def LERP(a, b, u): return (a[0] + (b[0] - a[0]) * u, a[1] + (b[1] - a[1]) * u, a[2] + (b[2] - a[2]) * u)
            pf0, pf1 = LERP(f0, f1, 0.10), LERP(f0, f1, 0.90)
            pg0, pg1 = LERP(g0, g1, 0.10), LERP(g0, g1, 0.90)
            w.col(0.045, 0.065, 0.075, 0.6)
            w.quad(pf0, pf1, pg1, pg0); w.quad(pf1, pf0, pg0, pg1)
            w.col(0.50, 0.52, 0.54, 0.5)
            w.beam(g0, g1, 0.11, 0.11)
            w.beam(LERP(f0, g0, 0.52), LERP(f1, g1, 0.52), 0.07, 0.07)
            w.steel_dark(); w.cyl(f0[0], f0[1], fa, fa + 1.50, 0.09, 6)
        # barrel vault soffit across the full width (dark brick tunnel roof)
        w.mat(BRICK0, 0.44, 0.40, 0.37)
        across = 3 if lod else 5
        for j in range(across):
            o0 = -8.45 + 16.9 * j / across; o1 = -8.45 + 16.9 * (j + 1) / across
            a0, a1 = pt(s_a, o0, za), pt(s_a, o1, za)
            b0, b1 = pt(s_b, o0, zb), pt(s_b, o1, zb)
            w.quad(b0, a0, a1, b1)
    # cycleway (west side, off +13.2) carried on its own brick arch wall --
    # its pier pairs are suppressed with the road piers, so without this it floats
    for k in range(nseg):
        s_a = sa + (sb - sa) * k / nseg; s_b = sa + (sb - sa) * (k + 1) / nseg
        za, zb = arch_z(s_a), arch_z(s_b)
        ta, tb = bridge_z(s_a) + 0.30, bridge_z(s_b) + 0.30
        oo, oi = 14.85, 13.25
        ob0, ob1 = pt(s_a, oo, za), pt(s_b, oo, zb)
        ot0, ot1 = pt(s_a, oo, ta), pt(s_b, oo, tb)
        ib0, ib1 = pt(s_a, oi, za), pt(s_b, oi, zb)
        it0, it1 = pt(s_a, oi, ta), pt(s_b, oi, tb)
        w.mat(BRICK0, *BRICK_FACE); w.quad(ob1, ob0, ot0, ot1); w.quad(ib0, ib1, it1, it0)
        w.mat(BRICK0, 0.42, 0.28, 0.23); w.quad(ob0, ob1, ib1, ib0)
        # pale archivolt line on the cycleway (west) face too: this wall is
        # what a boat sees from the west, and it was a flat maroon band (QA3)
        w.mat(ISTRIAN, 0.92, 0.88, 0.78)   # build273: pale crown line, cycleway face too
        w.quad(pt(s_b, 15.02, zb + 1.02), pt(s_a, 15.02, za + 1.02),
               pt(s_a, 15.02, za + 1.26), pt(s_b, 15.02, zb + 1.26))
        w.mat(BRICK0, 0.66, 0.38, 0.30) if k % 2 == 0 else w.mat(BRICK0, 0.56, 0.31, 0.25)
        w.quad(pt(s_b, 15.02, zb), pt(s_a, 15.02, za), pt(s_a, 15.02, za + 1.02), pt(s_b, 15.02, zb + 1.02))
        w.mat(ISTRIAN, 0.80, 0.76, 0.68); w.quad(ot1, ot0, it0, it1)
        # slab tying cycleway wall back to the road wall, at deck level only
        # (round 4: the old diagonal slab hung into the arch opening as a
        # grey block, QA3 brick-under)
        w.mat(BRICK0, *BRICK_FACE)
        w.quad(pt(s_b, 10.05, bridge_z(s_b) - 1.15), pt(s_a, 10.05, bridge_z(s_a) - 1.15),
               pt(s_a, 13.25, bridge_z(s_a) - 1.15), pt(s_b, 13.25, bridge_z(s_b) - 1.15))
        w.steel(); w.beam(pt(s_a, 14.6, ta + 0.95), pt(s_b, 14.6, tb + 0.95), 0.06, 0.06)
        w.beam(pt(s_a, 14.6, ta + 0.5), pt(s_b, 14.6, tb + 0.5), 0.05, 0.05)
    # abutments grounded into both banks + wing walls, stone plinth at waterline
    for s in (4.0, 102.0):
        p, t, n = at_s(ROAD, s); rot = math.atan2(t[1], t[0]); zt = bridge_z(s) - 1.2
        w.mat(BRICK0, *BRICK_FACE); w.box(p[0], p[1], (zt - 2.2) / 2, 3.4, 10.4, (zt + 2.2) / 2, rot)
        w.mat(ISTRIAN_WORN, 0.42, 0.44, 0.40)
        w.box(p[0], p[1], -0.05, 3.65, 10.65, 0.75, rot)
        w.col(0.085, 0.11, 0.085, 0.1)
        w.box(p[0], p[1], 0.05, 3.72, 10.72, 0.42, rot)
        if not lod:
            BLOCKS.append((p[0], p[1], math.degrees(rot), 3.6, 10.8, 0.4))
    # Abutment piers + pilasters (round 4, QA3 blank pilaster towers / grey
    # block in the opening): piers shrunk and moved clear of the 38..68
    # opening, pilasters narrowed, both given recessed panels with pale
    # frames so the faces have bay rhythm instead of blank brick towers.
    def recessed_panel(s_c, off, hx, z0, z1):
        p, t, n = at_s(ROAD, s_c); rot = math.atan2(t[1], t[0])
        cx, cy = p[0] + n[0] * off, p[1] + n[1] * off
        w.mat(BRICK0, 0.55, 0.32, 0.25)                       # darker brick recess
        w.box(cx, cy, (z0 + z1) / 2, hx, 0.05, (z1 - z0) / 2, rot)
        w.mat(BRICK0, 0.71, 0.39, 0.30)                       # subtle brick-tone frame (was white picture frame, QA4)
        for zz in (z0, z1):
            w.box(cx, cy, zz, hx + 0.10, 0.07, 0.09, rot)
        for ds in (-hx, hx):
            px, py = cx + t[0] * ds, cy + t[1] * ds
            w.box(px, py, (z0 + z1) / 2, 0.09, 0.07, (z1 - z0) / 2, rot)
    for s in (24.5, 30.5, 75.5, 81.5):
        p, t, n = at_s(ROAD, s); rot = math.atan2(t[1], t[0])
        zt = bridge_z(s) + 0.85
        for side in (-1, 1):
            cx, cy = p[0] + n[0] * 10.30 * side, p[1] + n[1] * 10.30 * side
            w.mat(BRICK0, 0.52, 0.29, 0.23)
            w.box(cx, cy, (zt - 0.6) / 2, 0.62, 0.34, (zt + 0.6) / 2, rot)
            w.mat(ISTRIAN, 0.74, 0.70, 0.62)
            w.box(cx, cy, zt + 0.06, 0.82, 0.48, 0.16, rot)   # pilaster cap
            recessed_panel(s, 10.68 * side, 0.34, 1.7, zt - 1.15)
    # recessed spandrel panels between the pilasters, both faces
    for s in (27.5, 78.5):
        for side in (-1, 1):
            recessed_panel(s, 10.42 * side, 1.55, 2.1, bridge_z(s) - 1.75)
        recessed_panel(s, 15.04, 1.55, 2.1, bridge_z(s) - 1.55)   # cycleway/west face
    # round5: piers moved clear of the opening + shrunk/flush (QA4 grey pier
    # intruding at the springing); caps/plinth toned brick/stone, not pale grey
    for s, half_along, proud in ((28.5, 1.1, 9.6), (77.5, 1.1, 9.6),
                                 (21.5, 1.0, 9.8), (84.5, 1.0, 9.8)):
        p, t, n = at_s(ROAD, s); rot = math.atan2(t[1], t[0])
        zt = bridge_z(s) - 1.0; cx, cy = p[0] + n[0] * 0.9, p[1] + n[1] * 0.9
        w.mat(BRICK0, 0.54, 0.31, 0.25)
        w.box(cx, cy, (zt - 2.3) / 2, half_along, proud, (zt + 2.3) / 2, rot)
        w.mat(BRICK0, 0.60, 0.35, 0.28)
        w.box(cx, cy, zt + 0.08, half_along + 0.14, proud + 0.14, 0.16, rot)   # brick cap
        w.mat(BRICK0, 0.48, 0.30, 0.24)
        w.box(cx, cy, -0.05, half_along + 0.10, proud + 0.10, 0.80, rot)       # plinth, brick-toned (was grey slab in opening)
        w.col(0.085, 0.11, 0.085, 0.1)
        w.box(cx, cy, 0.05, half_along + 0.14, proud + 0.14, 0.45, rot)        # algae band
        # recessed panel on each exposed pier face (east face / cycleway face)
        recessed_panel(s, 0.9 - proud - 0.10, half_along * 0.52, 1.8, zt - 0.75)
        recessed_panel(s, 0.9 + proud + 0.10, half_along * 0.52, 1.8, zt - 0.75)
        if not lod:
            BLOCKS.append((cx, cy, math.degrees(rot), half_along + 0.35, proud + 0.35, 0.4))
    # warm lamp glow strip under the arch soffit edges (night/distance read;
    # bulb encoding col(0.9,0.85,0.6,gloss=0.6) glows via uLamp in the shader)
    for side in (-1, 1):   # build273: both LODs (was detailed-only; Semplice/rain had no arch light)
        for k in range(14):
            s_a = 40.0 + 26.0 * k / 14; s_b = 40.0 + 26.0 * (k + 1) / 14
            w.col(0.9, 0.85, 0.6, 0.6)  # exact bulb encoding (shader test is exact)
            w.beam(pt(s_a, 8.30 * side, arch_z(s_a) - 0.12),
                   pt(s_b, 8.30 * side, arch_z(s_b) - 0.12), 0.16, 0.16)
    # arch crown glow line on both spandrel faces (night: brick arch reads
    # above/behind the wooden bridge from the east approach; bulb encoding)
    for side in (-1, 1):
        ro = (8.30 + 0.55) * side
        for k in range(14):
            s_a = 40.0 + 26.0 * k / 14; s_b = 40.0 + 26.0 * (k + 1) / 14
            w.col(0.9, 0.85, 0.6, 0.6)
            w.beam(pt(s_a, ro, arch_z(s_a) + 1.48), pt(s_b, ro, arch_z(s_b) + 1.48), 0.14, 0.14)
    # tram track on the east side (-n) over the arch and on north, reserved
    # concrete slab, twin rails, catenary poles + wire (Street View 42afa6cf)
    tram_pts = subline(ROAD, 0, 150)
    w.col(0.20, 0.19, 0.18, 0.0)
    w.strip(tram_pts, -6.9, 3.1, 0, zfn=lambda s: bridge_z(s) + 0.045, step=10.0)
    w.col(0.55, 0.57, 0.59, 0.85)
    for off in (-7.62, -6.18):
        w.strip(tram_pts, off, 0.14, 0, zfn=lambda s: bridge_z(s) + 0.10, step=10.0)
    s = 14.0
    while s < 145:
        p, t, n = at_s(ROAD, s); z = bridge_z(s)
        px, py = p[0] + n[0] * -8.9, p[1] + n[1] * -8.9
        w.col(0.05, 0.14, 0.09, 0.3); w.cyl(px, py, z, z + 6.2, 0.11, 7)   # green pole
        w.steel_dark()
        w.beam((px, py, z + 6.0), (p[0] + n[0] * -6.9, p[1] + n[1] * -6.9, z + 5.8), 0.07, 0.07)
        s += 33.0
    w.steel_dark()
    w.strip(tram_pts, -6.9, 0.05, 0, zfn=lambda s: bridge_z(s) + 5.8, step=16.0)
    # green swan-neck lamps on both parapets (b90446e2)
    for s in (18.0, 53.0, 88.0):
        for side in (-1, 1):
            p, t, n = at_s(ROAD, s); z = bridge_z(s) + 0.55
            lx, ly = p[0] + n[0] * 9.25 * side, p[1] + n[1] * 9.25 * side
            w.col(0.05, 0.14, 0.09, 0.3); w.cyl(lx, ly, z, z + 4.6, 0.09, 7)
            tip = (lx - n[0] * 1.5 * side, ly - n[1] * 1.5 * side, z + 4.85)
            w.beam((lx, ly, z + 4.6), tip, 0.07, 0.07)
            w.col(0.9, 0.85, 0.6, 0.6); w.box(tip[0], tip[1], tip[2] - 0.12, 0.42, 0.24, 0.14,   # bulb glass, enlarged
                                               math.atan2(t[1], t[0]))

def liberta_chunk(name, origin, s0, s1):
    for lod in (False, True):
        w = W(name, origin, lod)
        rs0 = max(s0, 105)   # rail deck starts at the throat landfall, not over P.le Roma
        road = subline(ROAD, s0, s1); rail = subline(RAIL, rs0, s1)
        rz = lambda s: bridge_z(s0 + s); lz = lambda s: rail_z(rs0 + s)
        # road deck: two carriageways + median, 20 m overall
        w.deck(road, 20.0, 0, 1.5, zfn=rz, step=16.0)
        # cycleway on the SW side, slightly lower, pale surface (the old ribbon slab, done right)
        cyc = offset(road, 13.2)   # SW side (+n)
        w.deck(cyc, 3.4, 0, 0.9, top_mat=lambda: w.col(0.20, 0.145, 0.125, 0.05), zfn=lambda s: rz(s) - 0.25, step=16.0)
        # rail deck: ballasted slab 11.5 m, two tracks
        w.deck(rail, 11.5, 0, 1.7, top_mat=lambda: w.col(0.125, 0.118, 0.108, 0.0), side_mat=lambda: w.col(0.38, 0.37, 0.35, 0.05), zfn=lz, step=16.0)  # QA4 pale ballast deck, not road asphalt
        for off in (-2.7, 2.7):
            track(w, offset(rail, off), 0, zfn=lambda s: lz(s) + 0.06, sleepers=True)
        w.col(0.30, 0.29, 0.27, 0.05)   # pale cess walkways along both rail-deck edges
        for off in (-5.0, 5.0): w.strip(rail, off, 0.85, 0, zfn=lambda s: lz(s) + 0.04, step=16.0)
        # Translohr single guide rails in the outer lanes.
        for side in (-1,1):
            w.steel()
            w.strip(road,6.8*side,.13,0,zfn=lambda s: rz(s)+.05,step=12)
        # markings + guardrails
        w.white()
        for off in (-9.2, 9.2): w.strip(road, off, 0.18, 0, zfn=lambda s: rz(s) + 0.03, step=16.0)
        for off in (-4.6, 4.6): w.dashes(road, off, 0, zfn=lambda s: rz(s) + 0.03)
        w.col(0.42, 0.34, 0.06, 0.1)
        for off in (-0.9, 0.9): w.strip(road, off, 0.14, 0, zfn=lambda s: rz(s) + 0.03, step=16.0)
        w.deck(road, 1.5, 0, 0.85, top_mat=lambda: w.concrete(), zfn=lambda s: rz(s) + 0.85, step=16.0)  # solid median barrier
        if s0 == 0:
            gr = subline(ROAD, 110, s1)
            for off in (-9.8, 9.8): w.guardrail(gr, off, 0, zfn=lambda s: bridge_z(110 + s))
            w.guardrail(subline(offset(ROAD, 13.2), 110, s1), 1.6, 0,
                        zfn=lambda s: bridge_z(110 + s) - 0.25)
        else:
            for off in (-9.8, 9.8): w.guardrail(road, off, 0, zfn=rz)
            w.guardrail(cyc, 1.6, 0, zfn=lambda s: rz(s) - 0.25)
        # rail parapet: solid concrete upstand + steel rail (a flat strip floated, QA round 1)
        for off in (-5.6, 5.6):
            w.deck(offset(rail, off), 0.38, 0, 0.55, top_mat=lambda: w.concrete(), zfn=lambda s: lz(s) + 0.55, step=16.0)
            w.guardrail(rail, off, 0, zfn=lambda s: lz(s) + 0.55, posts=False)
        # piers / brick viaduct. Road piers from s=38: the Venice-end deck crossed water
        # at s=38/76 with no piers at all (grounding audit), and the cycleway strip
        # alongside had no supports anywhere along the causeway.
        if s0 == 0:
            p, t, n = at_s(ROAD, 2.0)
            w.abutment(p, t, n, 10.2, bridge_z(2.0) - 1.35)
            # rail arches are built across all seven sections
            cannaregio_bridges(w, lod)
        s = math.ceil(s0 / 38.0) * 38.0
        while s < s1:
            p, t, n = at_s(ROAD, s); z = bridge_z(s)
            if s >= 110:   # s<110 is the Cannaregio brick arch: no piers in the opening
                w.pier_pair(p, t, n, 6.8, z - 1.5, r=1.15, block=not lod, clearance=z - 1.5)
                # cycleway support: column + sunk footing under the strip, bracket to the road pier
                cx, cy = p[0] + n[0] * 13.2, p[1] + n[1] * 13.2
                w.col(0.43, 0.43, 0.41, 0.05); w.cyl(cx, cy, -2.4, z - 1.15, 0.85, 10)
                w.concrete(); w.box(cx, cy, -0.35, 2.0, 2.0, 1.35, math.atan2(t[1], t[0]))
                w.col(0.085, 0.11, 0.085, 0.1); w.box(cx, cy, 0.05, 2.08, 2.08, 0.45, math.atan2(t[1], t[0]))
                w.col(0.40, 0.40, 0.38, 0.05)
                w.beam((p[0] + n[0] * 6.8, p[1] + n[1] * 6.8, z - 1.35),
                       (p[0] + n[0] * 14.6, p[1] + n[1] * 14.6, z - 1.35), 2.2, 0.9)
                if not lod and VMAP.solid(cx, cy) < 0.3:
                    BLOCKS.append((cx, cy, math.degrees(math.atan2(t[1], t[0])), 1.6, 1.6, z - 1.2))
            s += 38.0
        brick_viaduct(w, lod, s0, s1)
        # Second, more recent twin track deck alongside the brick bridge.
        # Extend the transverse supports, keeping navigable arches open.
        twin = offset(rail,-11.5)
        w.deck(twin,11.5,0,1.7,top_mat=lambda: w.col(.13,.12,.11),zfn=lz)
        for q in (-2.7,2.7):
            track(w,offset(twin,q),0,zfn=lambda u: lz(u)+.06,flat_sleepers=True)
        w.guardrail(twin,-5.55,0,zfn=lz)
        # catenary portals + wires, median lighting
        s = max(math.ceil(s0 / 46.0) * 46.0, 110.0)
        while s < s1:
            rp, rt, rn = at_s(RAIL, s)
            catenary_portal(w, rp, rt, rn, 5.4, rail_z(s))
            catenary_portal(w,(rp[0]-rn[0]*11.5,rp[1]-rn[1]*11.5),rt,rn,5.4,rail_z(s))
            s += 46.0
        w.steel_dark()
        for off in (-2.7, 2.7, -14.2, -8.8):
            wire(w, offset(rail,off), lambda u: lz(u)+5.75, rs0)
        s = math.ceil(s0 / 62.0) * 62.0
        while s < s1:
            p, t, n = at_s(ROAD, s); z = bridge_z(s)
            w.steel_dark(); w.cyl(p[0], p[1], z + 0.4, z + 9.2, 0.13, 7)
            for side in (-1, 1):
                a = (p[0], p[1], z + 9.2); b = (p[0] + n[0] * 4.6 * side, p[1] + n[1] * 4.6 * side, z + 9.55)
                w.beam(a, b, 0.10, 0.10)
                w.col(0.62, 0.60, 0.50, 0.5); w.box(b[0], b[1], b[2] - 0.08, 0.55, 0.20, 0.09, math.atan2(t[1], t[0]))
                w.steel_dark()
            s += 62.0
        # Road and rail vehicles are sampled from the same centre lines by RailScene.
        w.steel()
        for lane in (-6.8, 6.8):
            w.strip(road, lane, .095, 0, zfn=lambda u: rz(u)+.045)
            w.strip(road, lane, .048, 0, zfn=lambda u: rz(u)+5.48)
        if s1 >= ROAD_L - 1.0:
            # mainland landfall (QA3): the decks used to end mid-water. Both decks taper and
            # descend onto a low causeway that runs on past the modelled end, on a terminal
            # pier cluster + abutment, so nothing floats and nothing is cut off square.
            for line, width, zend, is_rail in ((ROAD, 20.0, road_z(ROAD_L), False), (RAIL, 11.5, rail_z(ROAD_L), True)):
                p, t, n = at_s(line, plen(line))
                ext = [(p[0] + t[0] * d, p[1] + t[1] * d) for d in (0, 90, 190, 320)]
                ez = lambda ss, zend=zend: zend + (1.7 - zend) * min(1.0, ss / 320.0) ** 1.3
                w.deck_taper(ext, width, width * 0.62, ez, 1.5,
                             top_mat=(lambda: w.col(0.055, 0.050, 0.045, 0.0)) if is_rail else None, step=18.0)
                for off in (-width * 0.46, width * 0.46):
                    w.guardrail(ext, off * 0.85, 0, zfn=ez, posts=False)
                if is_rail:
                    for off in (-2.7, 2.7):
                        track(w, offset(ext, off), 0, zfn=lambda ss: ez(ss) + 0.06, sleepers=True)
                else:
                    w.white()
                    for off in (-4.6, 4.6): w.dashes(ext, off, 0, zfn=lambda ss: ez(ss) + 0.03)
                for d in (6, 70, 150, 240):
                    pp = (p[0] + t[0] * d, p[1] + t[1] * d)
                    w.pier_pair(pp, t, n, width * 0.32, ez(d) - 1.5, r=1.3, block=not lod, clearance=ez(d) - 1.5)
                # abutment block under the joint
                w.concrete(); w.box(p[0] + t[0] * 4, p[1] + t[1] * 4, (zend - 1.5 - 1.8) / 2,
                                    3.2, width / 2, (zend - 1.5 + 1.8) / 2, math.atan2(t[1], t[0]))
        w.write()
    deck_segments(subline(ROAD, s0, s1), 20.0, 0, 1.5, zfn=lambda s: bridge_z(s0 + s))
    deck_segments(offset(subline(RAIL,max(s0,105),s1),-11.5),11.5,0,1.7,zfn=lambda s: rail_z(max(s0,105)+s))
    deck_segments(subline(RAIL, max(s0, 105), s1), 11.5, 0, 1.7, zfn=lambda s: rail_z(max(s0, 105) + s))

# ---------------------------------------------------------------- People Mover guideway
# Centreline from OpenStreetMap (railway=monorail, the real People Mover) and checked against
# Bhoom's Apple Maps aerials 2026-12-18: Tronchetto terminus -> long lagoon crossing beside the
# road bridge -> Marittima station over the roundabout -> straight over the canal at P.le Roma
# (the double-deck span: guideway + suspended walkway) -> terminus by the Garage Comunale.
# (Muse's hand trace ran up to 80 m north of this and stopped short of the canal.)
MOVER = [(-2400, 897), (-2337, 860), (-2306, 846), (-2176, 792), (-2168, 788), (-2161, 782), (-2074, 698),
         (-2058, 678), (-2040, 661), (-2016, 643), (-2000, 629), (-1987, 620), (-1976, 614), (-1898, 587),
         (-1885, 580), (-1715, 446)]
def mover_z(s): return 9.0   # 2026-12-18 raised from 7.6 (Bhoom: the line sat too low vs the real one)
def _water_spans(line, step=1.0, max_len=45.0):
    """(s_in, s_out) stretches of open water along a line no longer than max_len (canals, not lagoon)"""
    L = plen(line); out = []; s = 0.0; start = None
    while s <= L:
        p, t, n = at_s(line, s)
        wet = VMAP.solid(p[0], p[1]) < 0.3
        if wet and start is None: start = s
        if not wet and start is not None:
            if s - start <= max_len: out.append((start, s))
            start = None
        s += step
    return out
MOVER_CANALS = None

def _dq(w, a, b, c, d):
    """double-sided quad (glass and thin shells are seen from both sides)"""
    w.quad(a, b, c, d); w.quad(d, c, b, a)

def mover_station_hall(w, p, t, n, label):
    """The real People Mover stations (Bhoom's photos + aerials 2026-12-18), around the platforms:
    Tronchetto: a barrel-vaulted glass tube with white arched ribs over the track, joined to a big
    leaning glass 'sail' hall of three stepped wings; Marittima: a flat white-roofed box straddling
    the guideway over the roundabout; P.le Roma: a glazed pitched shed by the Garage Comunale."""
    rot = math.atan2(t[1], t[0])
    def P(d, off, z): return (p[0] + t[0] * d + n[0] * off, p[1] + t[1] * d + n[1] * off, z)
    GL = (0.50, 0.66, 0.68, 0.85)          # pale green-cyan glazing
    ST = (0.86, 0.88, 0.88, 0.45)          # white-painted steel
    zc = mover_z(0) - 1.2                  # vault springing line
    if label == 'Tronchetto':
        R, half = 7.4, 26.0
        nseg = 8 if w.lod else 14
        # glass skin of the tube + vertical glass sides down to the quay
        for k in range(nseg):
            a0 = math.pi * k / nseg; a1 = math.pi * (k + 1) / nseg
            o0, z0 = -math.cos(a0) * R, zc + math.sin(a0) * R
            o1, z1 = -math.cos(a1) * R, zc + math.sin(a1) * R
            w.col(*GL); _dq(w, P(-half, o0, z0), P(half, o0, z0), P(half, o1, z1), P(-half, o1, z1))
        for side in (-1, 1):
            w.col(*GL); _dq(w, P(-half, R * side, G), P(half, R * side, G), P(half, R * side, zc), P(-half, R * side, zc))
        # white arched ribs every 3 m, standing proud of the glass, plus longitudinal purlins
        d = -half
        while d <= half + 0.01:
            for k in range(nseg):
                a0 = math.pi * k / nseg; a1 = math.pi * (k + 1) / nseg
                w.col(*ST); w.beam(P(d, -math.cos(a0) * (R + 0.15), zc + math.sin(a0) * (R + 0.15)),
                                   P(d, -math.cos(a1) * (R + 0.15), zc + math.sin(a1) * (R + 0.15)), 0.22, 0.22)
            for side in (-1, 1):
                w.col(*ST); w.beam(P(d, (R + 0.15) * side, G), P(d, (R + 0.15) * side, zc), 0.22, 0.22)
            d += 3.0 if not w.lod else 6.0
        for k in range(0, nseg + 1, 2):
            a = math.pi * k / nseg
            w.col(*ST); w.beam(P(-half, -math.cos(a) * (R + 0.2), zc + math.sin(a) * (R + 0.2)),
                               P(half, -math.cos(a) * (R + 0.2), zc + math.sin(a) * (R + 0.2)), 0.12, 0.12)
        # the sail hall beyond the tube's end (terminus side): three wings stepping up away from
        # the tube, the water-facing glass facades leaning out over the quay, roofs falling back
        wings = ((-half - 13.0, -half + 1.0, 15.0), (-half - 27.0, -half - 13.0, 18.5), (-half - 42.0, -half - 27.0, 22.0))
        ob, ot, oback = -(R + 1.0), -(R + 7.5), 20.0      # water side base, leaning top, land side
        for d0, d1, h in wings:
            hb = h - 6.0
            w.col(*GL)
            _dq(w, P(d0, ob, G), P(d1, ob, G), P(d1, ot, h + 1.2), P(d0, ot, h))          # leaning facade
            _dq(w, P(d0, ot, h), P(d1, ot, h + 1.2), P(d1, oback, hb + 1.2), P(d0, oback, hb))   # roof
            _dq(w, P(d0, oback, G), P(d1, oback, G), P(d1, oback, hb + 1.2), P(d0, oback, hb))   # back wall
            for dd, hh in ((d0, 0.0), (d1, 1.2)):                                          # sail end walls
                _dq(w, P(dd, ob, G), P(dd, oback, G), P(dd, oback, hb + hh), P(dd, ot, h + hh))
            m = d0
            while m <= d1 + 0.01:
                f = (m - d0) / (d1 - d0)
                w.col(*ST); w.beam(P(m, ob - 0.1, G), P(m, ot - 0.1, h + 1.2 * f), 0.16, 0.16)
                m += 2.8 if not w.lod else 5.6
            for k in range(1, 6):
                f = k / 6.0
                w.col(*ST); w.beam(P(d0, ob + (ot - ob) * f - 0.1, G + (h - G) * f),
                                   P(d1, ob + (ot - ob) * f - 0.1, G + (h + 1.2 - G) * f), 0.10, 0.10)
            w.col(*ST); w.beam(P(d0, ot - 0.1, h), P(d1, ot - 0.1, h + 1.2), 0.3, 0.3)     # sharp top edge
            if not w.lod:   # white X-props under the leaning face
                for m in (d0 + 3.0, d1 - 3.0):
                    w.col(*ST); w.beam(P(m, ob + 3.0, G), P(m, ob - 3.2, G + (h - G) * 0.55), 0.25, 0.25)
                    w.col(*ST); w.beam(P(m, ob - 3.2, G), P(m, ob + 1.0, G + (h - G) * 0.45), 0.2, 0.2)
        # collision: the hall is a building
        if not w.lod:
            for d0, d1, h in wings:   # one solid block per wing (test: solid blocks stay <= 8 m half-length)
                q = P((d0 + d1) / 2, (ot + oback) / 2, 0)
                BLOCKS.append((q[0], q[1], math.degrees(rot), (d1 - d0) / 2, (oback - ot) / 2, 0.0))
    elif label == 'Marittima':
        hl, hw, z0, z1 = 22.0, 11.0, mover_z(0) - 1.0, mover_z(0) + 4.6
        w.col(0.88, 0.89, 0.88, 0.3); w.box(*P(0, 0, 0)[:2], z1 + 0.25, hl + 1.0, hw + 1.0, 0.25, rot)   # white roof slab
        w.col(0.70, 0.72, 0.72, 0.3); w.box(*P(0, 0, 0)[:2], z1 - 0.45, hl + 1.0, hw + 1.0, 0.45, rot)   # fascia
        for side in (-1, 1):   # glazed long sides with white mullions
            w.col(*GL); _dq(w, P(-hl, hw * side, z0), P(hl, hw * side, z0), P(hl, hw * side, z1 - 0.9), P(-hl, hw * side, z1 - 0.9))
            m = -hl
            while m <= hl + 0.01:
                w.col(*ST); w.beam(P(m, (hw + 0.08) * side, z0), P(m, (hw + 0.08) * side, z1 - 0.9), 0.14, 0.14)
                m += 2.75 if not w.lod else 5.5
            w.col(0.62, 0.63, 0.62, 0.2); w.box(*P(0, hw * side, 0)[:2], z0 - 0.4, hl, 0.4, 0.4, rot)   # floor edge
        for dx in (-hl, -hl / 3, hl / 3, hl):   # columns down to the roundabout
            for side in (-1, 1):
                q = P(dx, (hw - 0.6) * side, 0)
                w.col(0.80, 0.81, 0.80, 0.3); w.cyl(q[0], q[1], G, z0, 0.45, 10)
    elif label == 'P.le Roma':
        hl, hw, z0, ze, zr = 24.0, 9.5, mover_z(0) - 1.0, mover_z(0) + 4.0, mover_z(0) + 7.0
        w.col(*GL)
        for side in (-1, 1):
            _dq(w, P(-hl, hw * side, z0), P(hl, hw * side, z0), P(hl, hw * side, ze), P(-hl, hw * side, ze))
            _dq(w, P(-hl, hw * side, ze), P(hl, hw * side, ze), P(hl, 0, zr), P(-hl, 0, zr))          # glazed pitched roof
        for dd in (-hl, hl):
            w.col(*GL); _dq(w, P(dd, -hw, ze), P(dd, hw, ze), P(dd, 0, zr), P(dd, 0, zr))
        m = -hl
        while m <= hl + 0.01:
            for side in (-1, 1):
                w.col(*ST); w.beam(P(m, (hw + 0.08) * side, z0), P(m, (hw + 0.08) * side, ze), 0.18, 0.18)
                w.col(*ST); w.beam(P(m, (hw + 0.08) * side, ze), P(m, 0, zr + 0.1), 0.18, 0.18)
            m += 3.0 if not w.lod else 6.0
        w.col(*ST); w.beam(P(-hl, 0, zr + 0.1), P(hl, 0, zr + 0.1), 0.3, 0.3)
        for dx in (-hl, 0.0, hl):
            for side in (-1, 1):
                q = P(dx, (hw - 0.5) * side, 0)
                w.col(0.62, 0.63, 0.62, 0.2); w.cyl(q[0], q[1], G, z0, 0.5, 10)

def people_mover(w, s0, s1, stations=(), vehicle_s=None):
    """Guideway from s0 to s1; canal crossings (MOVER_CANALS) get the real double-deck bridge instead."""
    global MOVER_CANALS
    if MOVER_CANALS is None: MOVER_CANALS = _water_spans(MOVER)
    zones = [(a - 7.0, b + 7.0, a, b) for a, b in MOVER_CANALS if b + 7.0 > s0 and a - 7.0 < s1]
    cur = s0
    parts = []
    for za, zb, a, b in zones:
        if za > cur: parts.append((cur, za))
        canal_truss(w, max(s0, za), min(s1, zb), a, b)
        cur = zb
    if cur < s1: parts.append((cur, s1))
    for p0, p1 in parts:
        _mover_core(w, p0, p1, [st for st in stations if p0 <= st[0] <= p1],
                    vehicle_s if vehicle_s is not None and p0 + 15 <= vehicle_s <= p1 - 15 else None)

TRUSS_WHITE = (0.84, 0.83, 0.78, 0.35)

def truss_span(w, s0, s1):
    """The People Mover's real structure, whole line (Bhoom's photos 2026-12-18): guideway deck with a
    plain white railing on a white tubular space truss - two top chords under the deck edges, one
    big bottom tube, zigzag diagonals and transverse struts (inverted triangle section)."""
    seg = subline(MOVER, s0, s1)
    if len(seg) < 2: return
    zt = mover_z(0); zd = zt - 0.45; zbt = zd - 2.25
    def P(s, off, z):
        p, t, n = at_s(MOVER, s); return (p[0] + n[0] * off, p[1] + n[1] * off, z)
    w.deck(seg, 5.0, zt, 0.45, top_mat=lambda: w.concrete_dark(), side_mat=lambda: w.col(*TRUSS_WHITE), step=6.0)
    w.steel_dark()
    for off in (-1.05, 1.05): w.strip(seg, off, 0.34, zt + 0.07, step=6.0)
    rstep = 6.0 if not w.lod else 12.0
    k = s0
    while k < s1 - 0.01:
        k2 = min(s1, k + rstep)
        for off in (-2.3, 2.3):                                  # chords follow the curve piecewise
            w.col(*TRUSS_WHITE)
            w.beam(P(k, off, zd), P(k2, off, zd), 0.26, 0.26)
            w.beam(P(k, off * 1.065, zt + 1.1), P(k2, off * 1.065, zt + 1.1), 0.09, 0.09)    # handrail
            if not w.lod: w.beam(P(k, off * 1.065, zt + 0.55), P(k2, off * 1.065, zt + 0.55), 0.05, 0.05)
        w.col(*TRUSS_WHITE); w.beam(P(k, 0, zbt), P(k2, 0, zbt), 0.62, 0.62)                # bottom tube
        k = k2
    if not w.lod:
        k = s0
        while k <= s1 + 0.01:
            for off in (-2.45, 2.45):
                q = P(k, off, zt); w.col(*TRUSS_WHITE); w.cyl(q[0], q[1], zt, zt + 1.1, 0.045, 5)
            k += 2.4
    bay = 3.0 if not w.lod else 6.0
    L = s1 - s0
    nb = max(1, int(round(L / bay))); bay = L / nb
    for k in range(nb + 1):
        sk = s0 + k * bay
        w.col(*TRUSS_WHITE)
        w.beam(P(sk, -2.3, zd), P(sk, 2.3, zd), 0.16, 0.16)
        if k < nb:
            sm = sk + bay / 2
            for off in (-2.3, 2.3):
                w.beam(P(sk, 0, zbt), P(sm, off, zd), 0.17, 0.17)
                w.beam(P(sm, off, zd), P(sk + bay, 0, zbt), 0.17, 0.17)
        if not w.lod:
            for off in (-2.3, 2.3): w.beam(P(sk, off, zd), P(sk, 0, zbt), 0.12, 0.12)

def canal_truss(w, s0, s1, wa, wb):
    """People Mover over the canal at P.le Roma, after Bhoom's street-level photos (2026-12-18):
    a white tubular space truss - inverted triangle: two top chords under the deck edges, one big
    bottom tube, zigzag diagonals and transverse struts - carrying the guideway with a plain white
    railing, resting on square Istrian-stone piers at the banks through splayed tube struts. Below
    it, on its own lower stone piers, a separate grey steel footbridge with X-lattice truss sides,
    checker-plate deck and stairs with gates down to the quays at both ends."""
    L = s1 - s0
    zt = mover_z(0)                    # rail level on top of the deck
    zd = zt - 0.45                     # underside of the deck slab = top chords
    zbt = zd - 2.25                    # bottom chord
    WHITE = (0.84, 0.83, 0.78, 0.35); GREY = (0.50, 0.53, 0.55, 0.45)
    def P(s, off, z):
        p, t, n = at_s(MOVER, s); return (p[0] + n[0] * off, p[1] + n[1] * off, z)
    truss_span(w, s0, s1)
    # a pair of square Istrian-stone piers on each bank, either side of the footbridge stairs,
    # splayed white struts up to the truss chords (as in the photos)
    for sp in (wa - 3.0, wb + 3.0):
        p, t, n = at_s(MOVER, sp); rot = math.atan2(t[1], t[0])
        top = zbt - 0.6
        for side in (-1, 1):
            q = P(sp, 3.3 * side, 0)
            w.mat(ISTRIAN, 0.86, 0.84, 0.78)
            w.box(q[0], q[1], (top - 0.3) / 2, 1.25, 1.25, (top + 0.3) / 2, rot)
            w.mat(ISTRIAN_WORN, 0.62, 0.62, 0.58)
            for jz in range(1, int(top / 0.9)):
                w.box(q[0], q[1], jz * 0.9, 1.27, 1.27, 0.025, rot)
            w.col(0.86, 0.85, 0.80, 0.2); w.box(q[0], q[1], top + 0.08, 1.35, 1.35, 0.08, rot)   # cap
            w.col(*WHITE)
            for dd in (-1.4, 1.4):
                w.beam(P(sp, 3.3 * side, top + 0.16), P(sp + dd, 2.3 * side, zd), 0.22, 0.22)
            w.beam(P(sp, 3.3 * side, top + 0.16), P(sp, 0, zbt), 0.24, 0.24)
            if not w.lod:
                BLOCKS.append((q[0], q[1], math.degrees(rot), 1.3, 1.3, 0.0))
    # lower footbridge: grey steel X-lattice truss on its own lower stone piers
    fz = 3.6                                    # deck top
    fa, fb = wa - 1.5, wb + 1.5
    fseg = subline(MOVER, fa, fb)
    w.deck(fseg, 3.2, fz, 0.35, top_mat=lambda: w.col(0.56, 0.57, 0.56, 0.2), side_mat=lambda: w.col(*GREY), step=4.0)
    for off in (-1.6, 1.6):
        w.col(*GREY)
        w.beam(P(fa, off, fz + 1.25), P(fb, off, fz + 1.25), 0.22, 0.14)                 # top rail
        w.beam(P(fa, off, fz + 0.05), P(fb, off, fz + 0.05), 0.2, 0.25)                  # bottom chord
        k = fa; step = 1.5 if not w.lod else 3.0
        while k < fb - 0.01:
            k2 = min(fb, k + step)
            w.beam(P(k, off, fz + 0.1), P(k2, off, fz + 1.2), 0.07, 0.07)                 # X lattice
            w.beam(P(k, off, fz + 1.2), P(k2, off, fz + 0.1), 0.07, 0.07)
            w.beam(P(k, off, fz + 0.1), P(k, off, fz + 1.25), 0.09, 0.09)                 # verticals
            k = k2
    if not w.lod:   # cross girders under the footbridge deck
        k = fa
        while k <= fb:
            w.col(0.36, 0.38, 0.40, 0.4); w.beam(P(k, -1.6, fz - 0.45), P(k, 1.6, fz - 0.45), 0.25, 0.35); k += 3.0
    for sp, sgn in ((wa - 1.0, -1), (wb + 1.0, 1)):
        p, t, n = at_s(MOVER, sp); rot = math.atan2(t[1], t[0])
        q = P(sp, 0, 0)
        w.mat(ISTRIAN, 0.84, 0.82, 0.76)
        w.box(q[0] + n[0] * 2.4, q[1] + n[1] * 2.4, (fz - 0.35) / 2, 1.1, 0.7, (fz - 0.35) / 2 + 0.05, rot)   # stone abutment cheeks
        w.box(q[0] - n[0] * 2.4, q[1] - n[1] * 2.4, (fz - 0.35) / 2, 1.1, 0.7, (fz - 0.35) / 2 + 0.05, rot)
        # stairs down to the quay along the line, between the two stone piers, gate at the top
        n_st = int((fz - G) / 0.17)
        for side in (-1, 1):   # stair stringers / side walls in stone
            a0 = P(sp + sgn * 1.4, 1.65 * side, fz); a1 = P(sp + sgn * (1.6 + n_st * 0.30), 1.65 * side, G + 0.5)
            w.mat(ISTRIAN, 0.80, 0.78, 0.72); w.beam(a0, a1, 0.3, 0.9)
            w.col(0.30, 0.32, 0.34, 0.5); w.beam((a0[0], a0[1], fz + 1.0), (a1[0], a1[1], G + 1.4), 0.06, 0.06)   # handrail
        for j in range(n_st):
            d = sgn * (1.6 + j * 0.30)
            zz = fz - (j + 1) * 0.17
            c = P(sp + d, 0, 0)
            w.mat(ISTRIAN, 0.80, 0.78, 0.72); w.box(c[0], c[1], (zz + G) / 2, 0.16, 1.5, (zz - G) / 2 + 0.09, rot)
        w.col(0.30, 0.32, 0.34, 0.5)
        for side in (-1, 1):
            g0 = P(sp + sgn * 1.2, 1.5 * side, fz)
            w.cyl(g0[0], g0[1], fz, fz + 1.9, 0.06, 5)
        if not w.lod:
            k = -1.4
            while k <= 1.41:
                g1 = P(sp + sgn * 1.2, k, fz); w.cyl(g1[0], g1[1], fz, fz + 1.75, 0.025, 4); k += 0.2
    if not w.lod:
        p, t, n = at_s(MOVER, (s0 + s1) / 2)
        DECKS.append((p[0], p[1], math.degrees(math.atan2(t[1], t[0])), (fb - fa) / 2, 1.8, fz - 0.8, fz + 1.3))
        DECKS.append((p[0], p[1], math.degrees(math.atan2(t[1], t[0])), L / 2, 2.6, zbt - 0.35, zt + 1.1))

def _mover_core(w, s0, s1, stations=(), vehicle_s=None):
    seg = subline(MOVER, s0, s1)
    if len(seg) < 2: return
    # 2026-12-18: the whole line is the white tubular truss of the real People Mover (Bhoom: the
    # canal span looked right, the concrete box + red band + hung walkway elsewhere did not)
    truss_span(w, s0, s1)
    zbt = mover_z(0) - 2.7
    global MOVER_CANALS
    if MOVER_CANALS is None: MOVER_CANALS = _water_spans(MOVER)
    piers = []
    s = math.ceil(s0 / 30.0) * 30.0
    stops = []
    while s < s1:
        stops.append(s); s += 30.0
    stops = [x for x in stops if not any(a - 6.0 < x < b + 6.0 for a, b in MOVER_CANALS)]
    stops += [x for x in piers if s0 <= x <= s1]
    for s in sorted(stops):
        p, t, n = at_s(MOVER, s)
        in_water = VMAP.solid(p[0], p[1]) < 0.3
        # supports as on the real line: on land a white tube column opening into a Y under the
        # truss; in the lagoon a square stone pier on a sunk footing with the same white Y on top
        rot = math.atan2(t[1], t[0])
        yz = zbt - 1.6
        if in_water:
            w.concrete(); w.box(p[0], p[1], -0.55, 2.0, 2.0, 1.15, rot)
            w.col(0.10, 0.13, 0.10, 0.1); w.box(p[0], p[1], 0.05, 1.55, 1.55, 0.45, rot)
            w.mat(ISTRIAN, 0.86, 0.84, 0.78); w.box(p[0], p[1], (yz - 0.2) / 2, 1.45, 1.45, (yz + 0.2) / 2, rot)
            w.mat(ISTRIAN_WORN, 0.62, 0.62, 0.58)
            for jz in range(1, int(yz / 0.9)):
                w.box(p[0], p[1], jz * 0.9, 1.47, 1.47, 0.025, rot)
        else:
            w.concrete(); w.box(p[0], p[1], G + 0.2, 0.9, 0.9, 0.2, rot)
            w.col(*TRUSS_WHITE); w.cyl(p[0], p[1], G + 0.4, yz, 0.48, 10)
        w.col(*TRUSS_WHITE)
        for side in (-1, 1):
            for dd in (-1.2, 1.2):
                w.beam((p[0], p[1], yz), (p[0] + n[0] * 2.3 * side + t[0] * dd, p[1] + n[1] * 2.3 * side + t[1] * dd, mover_z(0) - 0.45), 0.24, 0.24)
        w.beam((p[0], p[1], yz), (p[0], p[1], zbt), 0.5, 0.5)
        if not w.lod and in_water:
            BLOCKS.append((p[0], p[1], math.degrees(math.atan2(t[1], t[0])), 1.5, 1.5, mover_z(0) - 0.95))
    for ss, label in stations:
        p, t, n = at_s(MOVER, ss); rot = math.atan2(t[1], t[0])
        # station: platform slabs on columns, glass screen, canopy on paired columns with a
        # red fascia band (not a floating white/red bar), yellow platform edge, end sign panels
        for side in (-1, 1):
            cx, cy = p[0] + n[0] * 4.6 * side, p[1] + n[1] * 4.6 * side
            w.concrete_dark(); w.box(cx, cy, mover_z(0) - 0.55, 19, 2.3, 0.35, rot)
            w.concrete(); w.box(cx, cy, mover_z(0) - 0.18, 19, 2.3, 0.06, rot)
            ex, ey = cx - n[0] * 2.05 * side, cy - n[1] * 2.05 * side
            w.col(0.42, 0.34, 0.06, 0.2); w.box(ex, ey, mover_z(0) - 0.10, 18.5, 0.22, 0.04, rot)  # yellow edge
            w.col(0.85, 0.64, 0.34, 0.3); w.box(ex, ey, mover_z(0) - 0.62, 18.5, 0.10, 0.05, rot)  # platform edge light
            # segmented pale glazing with mullions (was one near-black glass slab)
            gx, gy = cx + n[0] * 2.15 * side, cy + n[1] * 2.15 * side
            for k in range(10):
                dx = -16.2 + k * 3.6
                w.col(0.16, 0.23, 0.30, 0.75)
                w.box(gx + t[0] * dx, gy + t[1] * dx, mover_z(0) + 0.85, 1.68, 0.04, 1.0, rot)
            w.col(0.36, 0.38, 0.40, 0.5)
            for k in range(11):
                dx = -18.0 + k * 3.6
                w.box(gx + t[0] * dx, gy + t[1] * dx, mover_z(0) + 0.85, 0.07, 0.07, 1.05, rot)
            w.box(gx, gy, mover_z(0) + 1.92, 18.2, 0.07, 0.08, rot)
            w.box(gx, gy, mover_z(0) - 0.22, 18.2, 0.07, 0.10, rot)
            for k in range(6):
                dx = -16.5 + k * 6.6
                for off in (-1.7, 1.7):
                    px, py = cx + t[0] * dx + n[0] * off * side, cy + t[1] * dx + n[1] * off * side
                    w.col(0.40, 0.42, 0.44, 0.5); w.cyl(px, py, mover_z(0) - 0.2, mover_z(0) + 3.05, 0.17, 7)
            w.col(0.38, 0.40, 0.42, 0.45); w.box(cx, cy, mover_z(0) + 3.22, 19.5, 2.9, 0.16, rot)   # canopy roof
            w.col(0.58, 0.55, 0.48, 0.2); w.box(cx, cy, mover_z(0) + 3.04, 19.5, 2.9, 0.02, rot)    # pale underside
            w.col(0.85, 0.64, 0.34, 0.3); w.box(cx - n[0] * 1.2 * side, cy - n[1] * 1.2 * side, mover_z(0) + 3.01, 18.5, 0.12, 0.02, rot)
            fx, fy = cx - n[0] * 2.92 * side, cy - n[1] * 2.92 * side
            w.white(); w.box(fx, fy, mover_z(0) + 3.10, 19.5, 0.07, 0.42, rot)                      # white fascia
            w.col(0.46, 0.060, 0.052, 0.35); w.box(fx - n[0] * 0.03 * side, fy - n[1] * 0.03 * side, mover_z(0) + 3.10, 19.5, 0.03, 0.20, rot)  # red stripe
            # QA4 station supports: platform columns to ground/water + a stair/lift tower at
            # the east end, so the station is a structure, not a floating slab
            for dx in (-16.5, -5.5, 5.5, 16.5):
                px, py = cx + t[0] * dx, cy + t[1] * dx
                w.concrete(); w.cyl(px, py, -1.4 if VMAP.solid(px, py) < 0.3 else G, mover_z(0) - 0.85, 0.55, 9)
                w.concrete_dark(); w.box(px, py, mover_z(0) - 1.05, 0.65, 2.15, 0.30, rot)
            tx, ty = cx + t[0] * 21.5, cy + t[1] * 21.5
            w.col(0.34, 0.35, 0.36, 0.3); w.box(tx, ty, (mover_z(0) + G) / 2, 1.7, 1.7, (mover_z(0) - G) / 2 + 0.4, rot)
            w.col(0.16, 0.23, 0.30, 0.75); w.box(tx, ty, (mover_z(0) + G) / 2 + 0.6, 1.74, 0.85, (mover_z(0) - G) / 2 - 0.4, rot)
            w.col(0.30, 0.32, 0.34, 0.45); w.box(tx, ty, mover_z(0) + 0.55, 2.0, 2.0, 0.16, rot)
            for dx in (-19.2, 19.2):  # end sign panels
                px, py = cx + t[0] * dx, cy + t[1] * dx
                w.white(); w.box(px, py, mover_z(0) + 1.6, 0.10, 2.2, 1.15, rot)
                w.col(0.34, 0.045, 0.040, 0.35); w.box(px + t[0] * (0.12 if dx > 0 else -0.12), py + t[1] * (0.12 if dx > 0 else -0.12),
                                                       mover_z(0) + 2.25, 0.05, 2.2, 0.35, rot)
    for ss, label in stations:
        p, t, n = at_s(MOVER, ss)
        mover_station_hall(w, p, t, n, label)
    if vehicle_s is not None:
        # four-car cable-hauled convoy, red/white (the real vehicles are red): segmented cars
        # with dark gangway gaps, glass band and red skirt, readable from the water
        for k in range(4):
            p, t, n = at_s(MOVER, vehicle_s + (k - 1.5) * 7.4); rot = math.atan2(t[1], t[0])
            w.col(0.46, 0.060, 0.052, 0.45); w.box(p[0], p[1], mover_z(0) + 1.55, 3.45, 1.65, 1.35, rot)
            w.white(); w.box(p[0], p[1], mover_z(0) + 2.62, 3.45, 1.66, 0.30, rot)  # white upper band
            w.col(0.62, 0.46, 0.26, 0.35); w.box(p[0], p[1], mover_z(0) + 2.05, 3.15, 1.68, 0.62, rot)  # lit saloon
            w.col(0.46, 0.060, 0.052, 0.4); w.box(p[0], p[1], mover_z(0) + 0.72, 3.50, 1.67, 0.42, rot)
            w.box(p[0], p[1], mover_z(0) + 2.78, 3.50, 1.67, 0.16, rot)   # red roof band
            w.col(0.26, 0.28, 0.30, 0.4); w.box(p[0], p[1], mover_z(0) + 3.02, 3.0, 1.45, 0.14, rot)
            if k < 3:   # gangway bellows between cars
                q, qt, qn = at_s(MOVER, vehicle_s + (k - 1.0) * 7.4)
                w.col(0.05, 0.05, 0.055, 0.2)
                w.box(q[0], q[1], mover_z(0) + 1.55, 0.42, 1.45, 1.20, math.atan2(qt[1], qt[0]))

# ---------------------------------------------------------------- Tronchetto
TRON_BRIDGE = [(-2272, 892), (-2180, 823), (-2096, 758)]
def tronchetto():
    name, origin = 'west_tronchetto', (-2320, 900)
    for lod in (False, True):
        w = W(name, origin, lod)
        # --- road bridge over the basin east mouth, gentle camber
        L = plen(TRON_BRIDGE)
        zfn = lambda s: 4.6 + 1.5 * math.sin(math.pi * min(1.0, s / L))
        w.deck(TRON_BRIDGE, 16.5, 0, 1.6, zfn=zfn, step=13.0)
        w.white()
        for off in (-7.6, 7.6): w.strip(TRON_BRIDGE, off, 0.18, 0, zfn=lambda s: zfn(s) + 0.03, step=13.0)
        for off in (-3.8, 3.8): w.dashes(TRON_BRIDGE, off, 0, zfn=lambda s: zfn(s) + 0.03)
        w.deck(TRON_BRIDGE, 1.2, 0, 0.8, top_mat=lambda: w.concrete(), zfn=lambda s: zfn(s) + 0.8, step=13.0)
        for off in (-8.1, 8.1): w.guardrail(TRON_BRIDGE, off, 0, zfn=zfn)
        for s in (42, 92, 142, 188):
            p, t, n = at_s(TRON_BRIDGE, s)
            w.pier_pair(p, t, n, 5.6, zfn(s) - 1.6, r=1.25, block=not lod, clearance=zfn(s) - 1.6)
        for s in (3, L - 3):
            p, t, n = at_s(TRON_BRIDGE, s)
            w.abutment(p, t, n, 8.55, zfn(s) - 1.45)
        if not lod:
            rng = random.Random(7)
            for s in (25, 60, 105, 150):
                for lane, direc in ((-5.6, 1), (5.6, -1)):
                    if rng.random() < 0.75:
                        p, t, n = at_s(TRON_BRIDGE, s + rng.uniform(-6, 6))
                        car(w, p[0] + n[0] * lane, p[1] + n[1] * lane, math.atan2(t[1] * direc, t[0] * direc), zfn(s) + 0.02)
        # --- people mover north half + Tronchetto station
        people_mover(w, 0, 300, stations=[(28, 'Tronchetto')], vehicle_s=205)
        # --- parking garage: open decks replacing the generic shed (exclusion zone in landmarks.txt)
        gx, gy, grot = -2239, 952, math.radians(-31)  # map footprint: 140x53 m, corners (-2165,938)..(-2313,966)
        gc, gs = math.cos(grot), math.sin(grot)
        def GP(lx, ly): return (gx + lx * gc - ly * gs, gy + lx * gs + ly * gc)
        levels, lh = 4, 3.1
        topz = G + levels * lh
        # dark interior core: open decks read as shadowed levels, not a white slab (QA round 1)
        w.col(0.030, 0.032, 0.036, 0.05); w.box(gx, gy, G + levels * lh / 2, 67, 23.5, levels * lh / 2, grot)
        for lv in range(levels + 1):
            z = G + lv * lh
            w.concrete_dark(); w.box(gx, gy, z, 70, 26.5, 0.28, grot)          # slab edge
            w.col(0.085, 0.088, 0.095, 0.05); w.box(gx, gy, z + 0.30, 69, 25.5, 0.05, grot)  # asphalt deck skin
            for sy in (-1, 1):
                ex, ey = GP(0, sy * 26.5)
                w.concrete(); w.box(ex, ey, z + 0.85, 70, 0.22, 0.55, grot)    # edge upstand
                w.col(0.020, 0.075, 0.24, 0.3); w.box(ex, ey, z + 1.24, 70, 0.24, 0.13, grot)  # muted blue band
            for sx in (-1, 1):
                ex, ey = GP(sx * 70, 0)
                w.concrete(); w.box(ex, ey, z + 0.85, 0.22, 26.5, 0.55, grot)
        w.concrete()
        for lx in range(-64, 65, 16):
            for ly in (-24.5, 24.5):
                px, py = GP(lx, ly); w.box(px, py, G + levels * lh / 2, 0.45, 0.45, levels * lh / 2, grot)
        # blue P signs on both long facades
        for sy in (-1, 1):
            px, py = GP(0, sy * 27.0)
            w.col(0.020, 0.10, 0.42, 0.3); w.box(px, py, topz - 1.4, 2.4, 0.16, 2.4, grot)
            w.white()
            sx_, sy_ = GP(-0.55, sy * 27.22); w.box(sx_, sy_, topz - 1.4, 0.34, 0.08, 1.55, grot)
            sx_, sy_ = GP(0.25, sy * 27.22); w.box(sx_, sy_, topz - 0.75, 0.85, 0.08, 0.62, grot)
        # solar canopy over the top deck: narrow tilted strips BETWEEN full car rows across the
        # whole roof (N/middle/S thirds all parked), desaturated grey-blue with frame rails --
        # not solid blue slabs covering the cars (QA2)
        for ly in (-21, -9, 3, 15):
            for lx in range(-63, 64, 14):
                px, py = GP(lx, ly)
                for dx, dy in ((-6.4, -1.9), (6.4, -1.9), (-6.4, 1.9), (6.4, 1.9)):
                    qx, qy = GP(lx + dx, ly + dy)
                    w.steel_dark(); w.cyl(qx, qy, topz + 0.35, topz + (2.15 if dy < 0 else 2.75), 0.08, 5)
                def SP(dx, dy, dz, lx=lx, ly=ly):
                    qx, qy = GP(lx + dx, ly + dy); return (qx, qy, topz + dz)
                w.col(0.040, 0.050, 0.060, 0.35)   # QA4 solar: grey-blue, desaturated (navy lanes read painted-on)
                w.quad(SP(-6.8, -2.25, 2.10), SP(6.8, -2.25, 2.10), SP(6.8, 2.25, 2.95), SP(-6.8, 2.25, 2.95))
                w.quad(SP(6.8, -2.25, 2.10), SP(-6.8, -2.25, 2.10), SP(-6.8, 2.25, 2.95), SP(6.8, 2.25, 2.95))
                w.col(0.20, 0.21, 0.22, 0.4)       # frame rails along both long edges + centre seam
                for dy, dz in ((-2.25, 2.08), (-0.75, 2.36), (0.75, 2.65), (2.25, 2.97)):
                    a = SP(-6.8, dy, dz); b = SP(6.8, dy, dz); w.beam(a, b, 0.13, 0.10)
        # rooftop cars: full rows in every third of the deck, between the canopy strips
        for ly in (-24.5, -15, -3, 9, 21, 24.5):
            lx = -66.0
            while lx <= 66.0:
                if w.rng.random() <= (0.80 if lod else 0.96):
                    px, py = GP(lx + w.rng.uniform(-0.25, 0.25), ly)
                    car(w, px, py, grot + math.pi / 2 + (math.pi if ly > 0 else 0), topz + 0.36, simple=True)
                lx += 2.7
        # interior car silhouettes on every open deck level, noses to both facades (QA2 P2):
        # muted dark bodies with a glass band, seen through the open sides over the upstand
        for lv in range(levels):
            z = G + lv * lh + 0.36
            for ly in (-22.5, 22.5):
                lx = -64.0
                while lx <= 64.0:
                    if w.rng.random() <= (0.50 if lod else 0.82):
                        px, py = GP(lx, ly)
                        c = w.rng.choice([(0.30,0.30,0.30),(0.19,0.19,0.20),(0.38,0.38,0.37),(0.14,0.14,0.15),(0.17,0.12,0.10)])
                        w.col(*c, gloss=0.3); w.box(px, py, z + 0.48, 2.15, 0.91, 0.30, grot + math.pi / 2)
                        w.glass(); w.box(px, py, z + 0.98, 1.16, 0.80, 0.26, grot + math.pi / 2)
                    lx += 8.1 if lod else 5.4   # round5: interior silhouettes sparser behind upstand
        # cylindrical helical ramp at the west end
        rx, ry = GP(-86, 0); R = 15.0
        w.concrete_dark(); w.cyl(rx, ry, G, topz + 1.2, 3.2, 14)
        turns, segs = 3.0, 72 if not lod else 36
        for i in range(segs):
            a0 = i / segs * turns * 2 * math.pi; a1 = (i + 1) / segs * turns * 2 * math.pi
            z0 = G + 0.4 + (topz - G) * i / segs; z1 = G + 0.4 + (topz - G) * (i + 1) / segs
            p0 = (rx + math.cos(a0) * R, ry + math.sin(a0) * R); p1 = (rx + math.cos(a1) * R, ry + math.sin(a1) * R)
            i0 = (rx + math.cos(a0) * (R - 5.2), ry + math.sin(a0) * (R - 5.2))
            i1 = (rx + math.cos(a1) * (R - 5.2), ry + math.sin(a1) * (R - 5.2))
            w.asphalt(); w.quad((i0[0], i0[1], z0), (i1[0], i1[1], z1), (p1[0], p1[1], z1), (p0[0], p0[1], z0))
            w.concrete()
            w.quad((p0[0], p0[1], z0 - 0.5), (p1[0], p1[1], z1 - 0.5), (p1[0], p1[1], z1 + 0.85), (p0[0], p0[1], z0 + 0.85))
            w.quad((i1[0], i1[1], z1 - 0.5), (i0[0], i0[1], z0 - 0.5), (i0[0], i0[1], z0 + 0.85), (i1[0], i1[1], z1 + 0.85))
        for k in range(10):
            a = k / 10 * 2 * math.pi
            w.concrete(); w.cyl(rx + math.cos(a) * R, ry + math.sin(a) * R, G, topz + 0.6, 0.45, 7)
        for k in range(8):   # inner-edge columns: the ramp's inner edge hung clear of the core
            a = k / 8 * 2 * math.pi + 0.2
            w.concrete(); w.cyl(rx + math.cos(a) * (R - 5.2), ry + math.sin(a) * (R - 5.2), G, topz + 0.4, 0.40, 7)
        w.col(0.020, 0.10, 0.42, 0.3)  # blue P sign on the ramp
        w.box(rx + R + 0.4, ry, G + 7.5, 0.25, 3.2, 2.2, 0)
        w.white(); w.box(rx + R + 0.68, ry - 0.55, G + 7.5, 0.06, 0.42, 1.55, 0)
        w.box(rx + R + 0.68, ry + 0.30, G + 8.15, 0.06, 1.05, 0.65, 0)
        # --- surface parking at satellite density, rows on land (the old south rows sat
        # over the marina basin and validated half away: half-empty, Bhoom zoom)
        if not lod:
            parking_bays(w, -2355, 892, math.radians(-10), 4, 44)
            parking_bays(w, -2595, 795, math.radians(12), 4, 30)
            parking_bays(w, -2165, 888, math.radians(-30), 4, 24)
        car_rows(w, -2355, 892, math.radians(-10), 4, 44, fill=0.95)
        car_rows(w, -2595, 795, math.radians(12), 4, 30, fill=0.95)
        car_rows(w, -2165, 888, math.radians(-30), 4, 24, fill=0.94)
        car_rows(w, -2610, 935, math.radians(55), 4, 26, fill=0.94, validate='land')
        # west lot south half (QA2: it stood empty): two more row blocks down the lot axis,
        # clear of the container yard at its south-west corner
        if not lod:
            parking_bays(w, -2662, 862, math.radians(55), 4, 24)
            parking_bays(w, -2628, 898, math.radians(55), 4, 24)
        car_rows(w, -2662, 862, math.radians(55), 4, 24, fill=0.94, validate='land')
        car_rows(w, -2628, 898, math.radians(55), 4, 24, fill=0.94, validate='land')
        car_rows(w, -2572, 975, math.radians(55), 4, 24, fill=0.93, validate='land')
        # QA3 fill the empty west/south apron of the west lot (rows validated to land/buildings)
        if not lod:
            parking_bays(w, -2680, 880, math.radians(55), 4, 26)
            parking_bays(w, -2672, 828, math.radians(55), 4, 24)
            parking_bays(w, -2645, 990, math.radians(55), 3, 22)
        car_rows(w, -2680, 880, math.radians(55), 4, 26, fill=0.95)
        car_rows(w, -2672, 828, math.radians(55), 4, 24, fill=0.95)
        car_rows(w, -2645, 990, math.radians(55), 3, 22, fill=0.94)
        car_rows(w, -2725, 862, math.radians(55), 3, 20, fill=0.94)
        car_rows(w, -2520, 1010, math.radians(-25), 3, 24, fill=0.93)
        car_rows(w, -2695, 845, math.radians(55), 4, 22, fill=0.94, validate='land')
        car_rows(w, -2640, 828, math.radians(55), 4, 22, fill=0.94, validate='land')
        # QA4 south lot stood half-empty: fill its SW arm down to the tip (centres land-probed)
        if not lod:
            parking_bays(w, -2720, 800, math.radians(55), 4, 22)
            parking_bays(w, -2700, 760, math.radians(55), 4, 20)
        car_rows(w, -2720, 800, math.radians(55), 4, 22, fill=0.96)
        car_rows(w, -2700, 760, math.radians(55), 4, 20, fill=0.96)
        car_rows(w, -2680, 730, math.radians(55), 3, 18, fill=0.96)
        car_rows(w, -2660, 710, math.radians(55), 4, 22, fill=0.96)
        car_rows(w, -2700, 700, math.radians(55), 3, 18, fill=0.96)
        car_rows(w, -2455, 1030, math.radians(-25), 3, 28, fill=0.92)
        for (mx, my) in [(-2450, 895), (-2320, 885), (-2200, 870), (-2560, 990), (-2420, 1020), (-2620, 820)]:
            if VMAP.solid(mx, my) > 0.55 and not VMAP.in_building(mx, my): mast(w, mx, my, h=16)
        fence(w, [(-2620, 880), (-2500, 876), (-2380, 873), (-2260, 876)])
        # container stack yard on the west quay (no portal crane at Tronchetto, QA round 1):
        # aligned stacks on the apron edge, kept fully out of the west/south parking lots
        lot_avoid = [(-2610, 935, math.radians(55), 42, 18), (-2662, 862, math.radians(55), 40, 18),
                     (-2628, 898, math.radians(55), 40, 18), (-2355, 892, math.radians(-10), 66, 18),
                     (-2595, 795, math.radians(12), 46, 18)]
        # (no container yard at Tronchetto: the stacks read isolated on the marina quay, QA2)
        # marina NW of Tronchetto: the map's pier outline (x -2660..-2440, y 1100..1258) stood
        # floating and empty (QA2). Finger docks from the east shore, boats moored both sides,
        # pile rows at the finger ends, and a gangway connecting the outline to the quay.
        def dock(x0, y0, x1, y1, width=2.2):
            L = math.hypot(x1 - x0, y1 - y0); rot = math.atan2(y1 - y0, x1 - x0)
            mx, my = (x0 + x1) / 2, (y0 + y1) / 2
            w.mat(PLANKS, 0.62, 0.56, 0.48); w.box(mx, my, 0.72, L / 2, width / 2, 0.16, rot)
            w.col(0.10, 0.085, 0.07, 0.1)
            n = max(2, int(L / 9))
            for k in range(n + 1):
                fx, fy = x0 + (x1 - x0) * k / n, y0 + (y1 - y0) * k / n
                for sy in (-1, 1):
                    px = fx - math.sin(rot) * sy * (width / 2 + 0.25); py = fy + math.cos(rot) * sy * (width / 2 + 0.25)
                    w.cyl(px, py, -1.7, 1.55, 0.13, 7)
        dock(-2442, 1112, -2438, 1168, 2.6)          # gangway: outline east side to the shore quay
        dock(-2452, 1096, -2452, 1246, 3.0)          # main walkway along the east shore, fingers off it
        # QA3: five finger piers, dense scaled boats both sides in BOTH modes (the map's
        # rectangular pier outline is suppressed in CityMesher -- no floating frame)
        for fy, fx0 in ((1118, -2635), (1148, -2645), (1178, -2645), (1208, -2630), (1236, -2605)):
            dock(-2452, fy, fx0, fy + 8)
            bx = -2468.0
            while bx > fx0 + 12:
                # QA4 break the uniform grid: whole berth clusters left empty, mixed boat
                # sizes/headings (some stern-to), muted hull colours, varied mast heights
                cluster_gap = w.rng.random() < 0.16
                for sy in (-1, 1):
                    if cluster_gap and sy > 0: continue
                    if w.rng.random() <= (0.74 if lod else 0.88):
                        by = fy + 8.0 * (bx + 2452) / (fx0 + 2452) + sy * w.rng.uniform(5.6, 7.2)
                        if VMAP.solid(bx, by) < 0.3:
                            moored_boat(w, bx + w.rng.uniform(-1.6, 1.6), by,
                                        math.pi / 2 + w.rng.uniform(-0.11, 0.11) + (math.pi if w.rng.random() < 0.28 else 0),
                                        w.rng.choice([(0.42,0.42,0.40),(0.30,0.32,0.34),(0.16,0.11,0.09),(0.36,0.34,0.30),
                                                      (0.09,0.13,0.19),(0.20,0.20,0.21),(0.11,0.16,0.13)]),
                                        cabin=w.rng.random() < 0.82,
                                        scale=w.rng.choice([0.95, 1.1, 1.25, 1.4, 1.55, 1.7]),
                                        mast_h=w.rng.uniform(3.4, 7.2))
                bx -= w.rng.choice([11.0, 12.5, 12.5, 14.5])
        # (open-water moored boats south of the garage removed 2026-12-17 per Bhoom:
        # wrong/random duplicate boats in the middle of nowhere; generic moored
        # boats already exist)
        quay_detail(w, [(-2620, 712), (-2480, 742), (-2350, 792), (-2240, 828)], water_side=-1)
        # dress the long empty south/east quays (Bhoom): crates/barriers/trucks set back from
        # the edge (containers would land in the surface lots here), all footprint-validated
        apron_dressing(w, [(-2620, 712), (-2480, 742), (-2350, 792), (-2240, 828)], water_side=-1,
                       kinds=('container', 'truck', 'crates', 'barriers'), base=1.0)
        quay_detail(w, [(-2135, 690), (-2115, 765), (-2100, 830)], water_side=-1)
        apron_dressing(w, [(-2135, 690), (-2115, 765), (-2100, 830)], water_side=-1,
                       kinds=('container', 'barriers', 'crates', 'truck'))
        # south-west tip apron stood empty: validated car rows + bays down to the tip
        if not lod: parking_bays(w, -2695, 675, math.radians(55), 3, 20)
        car_rows(w, -2695, 675, math.radians(55), 3, 20, fill=0.94)
        if not lod:   # apron props: crate stacks + barriers by the garage ramps
            for k in range(10):
                x, y = -2320 + w.rng.uniform(-26, 26), 905 + w.rng.uniform(-18, 18)
                if VMAP.solid(x, y) < 0.55 or VMAP.in_building(x, y): continue
                w.mat(PLANKS, 0.50, 0.44, 0.37); w.box(x, y, G + 0.55, 0.7, 0.7, 0.55, w.rng.uniform(0, 3))
        w.write()
    deck_segments(TRON_BRIDGE, 16.5, 0, 1.6, zfn=lambda s: 4.6 + 1.5 * math.sin(math.pi * min(1.0, s / plen(TRON_BRIDGE))))
    deck_segments(subline(MOVER, 0, 300), 4.9, mover_z(0), 2.93)  # underside = suspended walkway

# ---------------------------------------------------------------- P.le Roma
RAMP_W = [(-1854, 905), (-1848, 835), (-1838, 762), (-1824, 700), (-1808, 648), (-1792, 612), (-1800, 584)]
# RAMP_E used to end at (-1718, 632) SQUARE OVER THE CANAL with no piers under its
# last 60 m: Bhoom's "two black slabs jutting into the canal" (2026-12-17). The tail
# now curves west and lands on solid ground at the P.le Roma surface, like the real
# one-way ramp system round the Autorimessa.
# Round 3 (QA2 blocker): RAMP_E used to start at (-1828,912) -- over open water
# (VMAP solid 0.0) 12 m east of the brick arch's east face at z 5.8 on piers,
# hiding the reference viewpoint behind a grey deck. No such ramp exists there
# in Bhoom's Street View: east of the arch is fondamenta + buildings. The ramp
# now starts south of the canal on solid land, lower and narrower, as a P.le
# Roma internal ramp; RAMP_W remains the road's exit connection.
RAMP_E = [(-1831, 848), (-1826, 798), (-1802, 742), (-1768, 696), (-1754, 656), (-1760, 622), (-1784, 598)]

def wooden_arch(w, lod, cx, cy, ang, half, width=5.6, foot=2.55, crown=11.8, rib0=1.05, rib1=3.05, noses=False, step0=1.62, feet=True):
    """Dark timber pedestrian arch with steel rails (was hard-wired into the Cannaregio crossing)."""
    # ---- dark wooden pedestrian arch, east of the road bridge along the canal
    # Round 4 radical shortening (QA3 P1: total span ~10x crown, long shallow
    # fascia, brick causeway platforms widening it, near-black at night).
    # The game canal is ~80 m wide along this axis (SW bank d~-32, NE bank
    # d~+48), so the TIMBER structure is cut to 64 m total (half=32) with an
    # 11.8 m crown -- span:crown 5.4:1 -- and the NE foot lands on a low
    # stone fondamenta nose extended from the NE bank (quay level, wide along
    # the canal, bollards/lamps/crates/moored boats), not a tall brick
    # causeway platform. SW foot lands on a small matching nose at its bank.
    ux, uy = math.cos(ang), math.sin(ang)          # along bridge
    vx, vy = -uy, ux                               # across
    def deck_z(d):
        u = max(-1.0, min(1.0, d / half))
        return foot + (crown - foot) * math.cos(u * math.pi / 2) ** 1.35
    def rib_depth(d):
        u = d / half
        return rib0 + rib1 * max(0.0, 1.0 - u * u)
    def WP(d, off, z):
        return (cx + ux * d + vx * off, cy + uy * d + vy * off, z)
    nseg = 24 if lod else 44
    for k in range(nseg):
        d0 = -half + 2 * half * k / nseg; d1 = -half + 2 * half * (k + 1) / nseg
        z0, z1 = deck_z(d0), deck_z(d1)
        # stepped timber deck: tread boxes + pale nosing on each step edge
        if not lod:
            w.mat(PLANKS, 0.34, 0.26, 0.19)  # build273: lifted treads -- near-black in rain (round5 too dark)
            mid = (d0 + d1) / 2
            w.box(cx + ux * mid, cy + uy * mid, max(z0, z1) - 0.10,
                  (d1 - d0) / 2 + 0.06, width / 2, 0.10, ang)
            ne = d0 if abs(d0) > abs(d1) else d1     # downhill edge of the tread
            w.col(0.12, 0.09, 0.07, 0.1)   # nosing toned dark, not white stripe
            w.box(cx + ux * ne, cy + uy * ne, deck_z(ne) + 0.04, 0.18, width / 2 + 0.14, 0.08, ang)
            w.col(0.035, 0.026, 0.019, 0.0)          # riser shadow under nosing
            w.box(cx + ux * ne, cy + uy * ne, deck_z(ne) - 0.18, 0.11, width / 2 + 0.06, 0.14, ang)
        else:
            w.mat(PLANKS, 0.34, 0.26, 0.19)  # build273: lifted treads -- near-black in rain (round5 too dark)
            w.quad(WP(d0, -width / 2, z0), WP(d1, -width / 2, z1),
                   WP(d1, width / 2, z1), WP(d0, width / 2, z0))
        for side in (-1, 1):
            # deep dark timber arch rib (the solid curved fascia in the photo),
            # lifted off near-black so it reads brown at night
            oo, oi = (width / 2 + 0.22) * side, (width / 2 - 0.55) * side
            ob0, ob1 = WP(d0, oo, z0 - rib_depth(d0)), WP(d1, oo, z1 - rib_depth(d1))
            ot0, ot1 = WP(d0, oo, z0 + 0.05), WP(d1, oo, z1 + 0.05)
            ib0, ib1 = WP(d0, oi, z0 - rib_depth(d0)), WP(d1, oi, z1 - rib_depth(d1))
            it0, it1 = WP(d0, oi, z0 + 0.05), WP(d1, oi, z1 + 0.05)
            w.col(0.13, 0.09, 0.06, 0.05)   # build273: dark timber rib lifted 3x -- round5 near-black vanished in rain/fog
            if side > 0:
                w.quad(ob1, ob0, ot0, ot1); w.quad(ib0, ib1, it1, it0)
            else:
                w.quad(ob0, ob1, ot1, ot0); w.quad(ib1, ib0, it0, it1)
            w.col(0.15, 0.11, 0.075, 0.0)          # rib underside / soffit edge
            if side > 0: w.quad(ob0, ob1, ib1, ib0)
            else: w.quad(ob1, ob0, ib0, ib1)
            if not lod:
                # plank lines following the arch, breaking the fascia band
                for fr in (0.34, 0.66):
                    w.col(0.022, 0.015, 0.010, 0.0)   # plank lines darker than rib
                    w.beam(WP(d0, oo + 0.03 * side, z0 - rib_depth(d0) * fr),
                           WP(d1, oo + 0.03 * side, z1 - rib_depth(d1) * fr), 0.09, 0.09)
                # round5: rib glow dashes REMOVED (white-hot runway dashes day
                # and night, QA4 P1). Dark silhouette + pale rails + three
                # small warm points under the crown only.
                # step teeth: dark timber tread ends on the rib face
                w.col(0.038, 0.026, 0.018, 0.1)
                tp = WP((d0 + d1) / 2, oo + 0.07 * side, max(z0, z1) - 0.02)
                w.box(tp[0], tp[1], tp[2], (d1 - d0) / 2, 0.10, 0.18, ang)
                # pale bolt heads in two rows on the rib face (d5d38ade)
                if k % 2 == 0:
                    w.col(0.18, 0.17, 0.15, 0.4)   # bolts subtle pale, not white polka dots
                    for fr in (0.22, 0.50):
                        bp = WP(d0, oo + 0.04 * side, z0 - rib_depth(d0) * fr)
                        w.box(bp[0], bp[1], bp[2], 0.09, 0.05, 0.09, ang)
            # steel railing: three pale rails following the arch + posts
            for h, th in ((1.22, 0.15), (0.80, 0.10), (0.40, 0.09)):
                w.col(0.72, 0.74, 0.76, 0.55)   # pale steel rails carry the night/rain silhouette (build273 brighter)
                w.beam(WP(d0, oo, z0 + h), WP(d1, oo, z1 + h), th, th)
            pp = WP(d0, oo, z0)
            w.col(0.30, 0.32, 0.34, 0.5); w.cyl(pp[0], pp[1], z0, z0 + 1.26, 0.09, 6)
        # soffit between the ribs + warm glow strip under the crown
        w.col(0.15, 0.11, 0.075, 0.0)
        w.quad(WP(d1, -width / 2 + 0.55, z1 - rib_depth(d1)), WP(d0, -width / 2 + 0.55, z0 - rib_depth(d0)),
               WP(d0, width / 2 - 0.55, z0 - rib_depth(d0)), WP(d1, width / 2 - 0.55, z1 - rib_depth(d1)))
    # warm glow line along both rib lower edges (night silhouette of the arch
    # curve at approach distance; bulb encoding, both LODs)
    for side in (-1, 1):
        oo = width / 2 + 0.16
        for k in range(16):
            d0 = -half + 2 * half * k / 16; d1 = -half + 2 * half * (k + 1) / 16
            w.col(0.9, 0.85, 0.6, 0.6)
            w.beam(WP(d0, oo * side, deck_z(d0) - rib_depth(d0) + 0.10),
                   WP(d1, oo * side, deck_z(d1) - rib_depth(d1) + 0.10), 0.13, 0.13)
    # round5: rail lamp globes REMOVED (white squares, QA4). Three small warm
    # lamp points tucked UNDER the crown soffit only: hidden by day from a
    # boat, warm points at night. Dark end caps close the rib feet.
    for d in (-0.44 * half, -0.22 * half, 0.0, 0.22 * half, 0.44 * half):   # five warm points under the soffit
            lp = WP(d, 0, deck_z(d) - rib_depth(d) - 0.10)
            w.col(0.05, 0.05, 0.05, 0.3); w.box(lp[0], lp[1], lp[2] + 0.10, 0.22, 0.22, 0.08, ang)
            w.col(0.9, 0.85, 0.6, 0.6)  # exact bulb encoding (shader test is exact); w.box(lp[0], lp[1], lp[2], 0.22, 0.22, 0.10, ang)
    for sgn in (-1, 1):
        d = sgn * half
        w.col(0.034, 0.023, 0.016, 0.05)
        w.quad(WP(d, -width / 2 - 0.22, deck_z(d) - rib_depth(d)), WP(d, width / 2 + 0.22, deck_z(d) - rib_depth(d)),
               WP(d, width / 2 + 0.22, deck_z(d) + 0.05), WP(d, -width / 2 - 0.22, deck_z(d) + 0.05))
    # ---- stone fondamenta noses: low quay-level promontories from both banks
    # narrowing the canal locally; the timber feet land on them. Wide along
    # the canal, stone paving + coping, waterline band, bollards, lamps,
    # crates and moored boats so they read as fondamenta, not bridge platforms.
    for sgn, d_in, d_out, hw_in, hw_out in (((1, 29.0, 51.0, 15.0, 19.0),
                                             (-1, 29.0, 39.0, 14.0, 16.5)) if noses else ((1, 0, 0, 0, 0), (-1, 0, 0, 0, 0))):
        for da, db, hw in (((d_in, (d_in + d_out) / 2, hw_in), ((d_in + d_out) / 2, d_out, hw_out)) if noses else ()):
            dm = sgn * (da + db) / 2
            px, py = cx + ux * dm, cy + uy * dm
            w.mat(ASHLAR, 0.52, 0.50, 0.46)           # stone quay wall
            w.box(px, py, -0.35, (db - da) / 2 + 0.10, hw, 1.90, ang)      # top z=1.55
            w.mat(MASEGNI, 0.58, 0.56, 0.52)          # stone paving cap
            w.box(px, py, 1.58, (db - da) / 2 + 0.22, hw + 0.22, 0.09, ang)
            w.col(0.085, 0.11, 0.085, 0.1)            # algae/waterline band
            w.box(px, py, 0.02, (db - da) / 2 + 0.16, hw + 0.16, 0.42, ang)
            if not lod:
                BLOCKS.append((px, py, math.degrees(ang), (db - da) / 2 + 0.25, hw + 0.25, 0.4))
        if noses:   # build273: both LODs -- bare LOD nose read as an empty slab
            # bollards + lamps along the nose edges, crates by the bridge foot
            for off in (-hw_in + 1.2, hw_in - 1.2):
                for dd in (d_in + 2.5, (d_in + d_out) / 2, d_out - 3.0):
                    bp = WP(sgn * dd, off, 1.62)
                    w.col(0.16, 0.17, 0.18, 0.4); w.cyl(bp[0], bp[1], 1.62, 2.34, 0.19, 8)
                    w.col(0.66, 0.66, 0.62, 0.3); w.box(bp[0], bp[1], 2.38, 0.22, 0.22, 0.08, ang)
            for off in (-hw_in + 2.0, hw_in - 2.0):
                lp = WP(sgn * (d_in + 4.0), off, 1.62)
                lamp_post(w, lp[0], lp[1], math.atan2(-vx * (1 if off > 0 else -1),
                                                     -vy * (1 if off > 0 else -1)), z=1.62, h=5.2)
            for j, off in enumerate((-7.5, 7.5)):
                cp = WP(sgn * (d_in + 5.5), off, 1.62)
                w.mat(PLANKS, 0.60, 0.51, 0.42)
                w.box(cp[0], cp[1], 2.45, 1.05, 1.05, 0.82, ang + 0.15 * j)
                w.box(cp[0], cp[1], 3.85, 0.88, 0.88, 0.62, ang - 0.2)
            # bricole guarding the nose front corners, pale bands (PASS item)
            for off in (-hw_in - 1.8, hw_in + 1.8):
                bx, by = WP(sgn * (d_in - 2.0), off, 0)[:2]
                if False:   # bricole without collision (removed 2026-12-18)
                    w.col(0.075, 0.058, 0.042, 0.1); w.cyl(bx, by, -2.2, 2.3, 0.40, 7)
                    w.col(0.88, 0.86, 0.78, 0.35); w.cyl(bx, by, 1.45, 1.85, 0.42, 7)
                    w.col(0.16, 0.13, 0.10, 0.1); w.box(bx, by, 2.38, 0.50, 0.50, 0.10, ang)
            # moored workboat along the canal-facing side of the nose
            for off in (-hw_in - 2.4, hw_in + 2.4):   # tight against the bank (was mid-channel slab)
                bx, by = WP(sgn * ((d_in + d_out) / 2), off, 0)[:2]
                if VMAP.solid(bx, by) < 0.3:
                    moored_boat(w, bx, by, ang + (0 if off > 0 else math.pi),
                                (0.15, 0.10, 0.07), scale=1.05)
                    break
        if not feet: continue      # caller builds the ends (landings matched to the site)
        # stone abutment foot where the timber lands + steps to the fondamenta
        ex, ey = WP(sgn * (half + 0.6), 0, 0)[:2]
        w.mat(ISTRIAN_WORN, 0.50, 0.52, 0.48)
        w.box(ex, ey, (foot - 0.15 - 0.7) / 2, 1.7, width / 2 + 0.75, (foot - 0.15 + 0.7) / 2, ang)   # top just under the deck foot
        w.mat(ISTRIAN, 0.86, 0.82, 0.73)
        w.box(ex, ey, foot - 0.09, 1.85, width / 2 + 0.90, 0.12, ang)
        if not lod:
            BLOCKS.append((ex, ey, math.degrees(ang), 1.9, width / 2 + 1.0, 0.4))
            for j in range(3):   # pale steps down beside the foot
                for side in (-1, 1):
                    sp = WP(sgn * (half + 2.6 + j * 0.85), side * (width / 2 + 1.7), 0)
                    w.mat(ISTRIAN, 0.82, 0.78, 0.70)
                    w.box(sp[0], sp[1], step0 + (2 - j) * 0.24, 0.42, 0.85, 0.12 + (2 - j) * 0.12, ang)
    if not lod:
        DECKS.append((cx, cy, math.degrees(ang), half, width / 2, deck_z(0) - rib_depth(0) - 0.3, deck_z(0) + 1.3))

# Canale Santa Chiara crossing, west entrance of P.le Roma (Bhoom 2026-12-18:
# "this is where the bridges should be and this is what i see when i go there").
# The generic OSM bridges here (bridge_liberta_a/z, bridge_irongate_l) were
# commented out of bridges.txt as "replaced by west hero structures", but the
# hero work built the Cannaregio crossing ~280 m north and the ramps/Mover
# here -- never this deck. The tram line, catenary wire and road all crossed
# open water. This is that missing replacement: the road+tram bridge over the
# Canale Santa Chiara (centre (-1737,621)) plus the slim Questura footbridge
# just NE of it (centre (-1713,640)).
SANTA_CHIARA = [(-1678, 566), (-1700, 590), (-1720, 610), (-1737, 621), (-1755, 640), (-1772, 660), (-1792, 682)]
def santa_chiara_z(s):
    L = plen(SANTA_CHIARA)
    return 1.14 + 3.26 * math.sin(math.pi * min(1.0, max(0.0, s / L))) ** 1.35
def santa_chiara_bridges(w, lod):
    line = SANTA_CHIARA; L = plen(line)
    def arch_z(s):
        u = (s - 70.0) / 30.0          # opening s 70..100 over the canal (centre s~85)
        if u <= 0.0 or u >= 1.0: return 0.15
        crown = santa_chiara_z(85.0) - 0.95
        return 0.15 + (crown - 0.15) * math.sin(math.pi * u) ** 0.62
    def pt(s, off, z):
        p, t, n = at_s(line, s)
        return (p[0] + n[0] * off, p[1] + n[1] * off, z)
    # deck slab (asphalt top, brick sides) landing on solid ground both ends
    w.deck(line, 19.0, 0, 0.9, zfn=santa_chiara_z, side_mat=w.brick, step=7.0)
    # brick spandrel + parapet walls both faces, arch opening over the water,
    # pale archivolt + string course so the arch reads from a boat in rain
    # 2026-12-18 (Bhoom: 'weird gaps, it should be all one'): the brick side walls run the whole
    # length of the bridge, down into the ground/water, so the deck never shows a gap under it;
    # only the canal opening (s 70..100) is arched
    def wall_bot(s): return arch_z(s) if 70.0 < s < 100.0 else -0.8
    nseg = 36 if lod else 72
    for k in range(nseg):
        sa, sb = L * k / nseg, L * (k + 1) / nseg
        za, zb = wall_bot(sa), wall_bot(sb)
        opening = 70.0 <= sa and sb <= 100.0
        ta, tb = santa_chiara_z(sa) + 0.85, santa_chiara_z(sb) + 0.85
        for side in (-1, 1):
            oo, oi = 9.5 * side, 9.0 * side
            ob0, ob1 = pt(sa, oo, za), pt(sb, oo, zb)
            ot0, ot1 = pt(sa, oo, ta), pt(sb, oo, tb)
            ib0, ib1 = pt(sa, oi, za), pt(sb, oi, zb)
            it0, it1 = pt(sa, oi, ta), pt(sb, oi, tb)
            w.mat(BRICK0, 0.82, 0.46, 0.36)
            if side > 0:
                w.quad(ob1, ob0, ot0, ot1); w.quad(ib0, ib1, it1, it0)
            else:
                w.quad(ob0, ob1, ot1, ot0); w.quad(ib1, ib0, it0, it1)
            w.mat(ISTRIAN, 0.85, 0.81, 0.72)               # stone coping
            if side > 0: w.quad(ot1, ot0, it0, it1)
            else: w.quad(ot0, ot1, it1, it0)
            ro = 9.78 * side                               # archivolt ring, proud of face
            if not opening:
                ca, cb = santa_chiara_z(sa) + 0.34, santa_chiara_z(sb) + 0.34
                w.mat(ISTRIAN, 0.95, 0.91, 0.82)           # string course continues along the whole bridge
                cb0, cb1 = pt(sa, ro, ca), pt(sb, ro, cb); ct0, ct1 = pt(sa, ro, ca + 0.28), pt(sb, ro, cb + 0.28)
                if side > 0: w.quad(cb1, cb0, ct0, ct1)
                else: w.quad(cb0, cb1, ct1, ct0)
                w.steel(); w.beam(pt(sa, 9.25 * side, ta + 0.42), pt(sb, 9.25 * side, tb + 0.42), 0.07, 0.07)
                continue
            rb0, rb1 = pt(sa, ro, za), pt(sb, ro, zb)
            rt0, rt1 = pt(sa, ro, za + 1.05), pt(sb, ro, zb + 1.05)
            w.mat(BRICK0, 0.88, 0.52, 0.40) if k % 2 == 0 else w.mat(BRICK0, 0.72, 0.40, 0.31)
            if side > 0:
                w.quad(rb1, rb0, rt0, rt1); w.quad(rb0, rb1, ob1, ob0)
            else:
                w.quad(rb0, rb1, rt1, rt0); w.quad(rb1, rb0, ob0, ob1)
            w.mat(ISTRIAN, 0.95, 0.91, 0.82)               # pale crown line over the ring
            lt0, lt1 = pt(sa, ro, za + 1.24), pt(sb, ro, zb + 1.24)
            if side > 0: w.quad(rt1, rt0, lt0, lt1)
            else: w.quad(rt0, rt1, lt1, lt0)
            ca, cb = santa_chiara_z(sa) + 0.34, santa_chiara_z(sb) + 0.34
            w.mat(ISTRIAN, 0.95, 0.91, 0.82)               # string course in parapet band
            cb0, cb1 = pt(sa, ro, ca), pt(sb, ro, cb)
            ct0, ct1 = pt(sa, ro, ca + 0.28), pt(sb, ro, cb + 0.28)
            if side > 0: w.quad(cb1, cb0, ct0, ct1)
            else: w.quad(cb0, cb1, ct1, ct0)
            w.steel()                                      # handrail on the parapet
            w.beam(pt(sa, 9.25 * side, ta + 0.42), pt(sb, 9.25 * side, tb + 0.42), 0.07, 0.07)
            if not lod:
                w.steel_dark()
                w.cyl(pt(sa, 9.25 * side, ta)[0], pt(sa, 9.25 * side, ta)[1], ta, ta + 0.45, 0.045, 5)
        if not opening: continue
        # barrel vault soffit across the full width
        w.mat(BRICK0, 0.44, 0.40, 0.37)
        across = 3 if lod else 5
        for j in range(across):
            o0 = -9.0 + 18.0 * j / across; o1 = -9.0 + 18.0 * (j + 1) / across
            w.quad(pt(sb, o0, zb), pt(sa, o0, za), pt(sa, o1, za), pt(sb, o1, zb))
    # abutments grounded into both banks, stone plinth at the waterline
    for s in (68.0, 102.0):
        p, t, n = at_s(line, s); rot = math.atan2(t[1], t[0]); zt = santa_chiara_z(s) - 0.6
        w.mat(BRICK0, 0.82, 0.46, 0.36)
        w.box(p[0], p[1], (zt - 2.2) / 2, 3.2, 8.95, (zt + 2.2) / 2, rot)   # behind spandrel face: no tan patch
        w.mat(ISTRIAN_WORN, 0.42, 0.44, 0.40)
        w.box(p[0], p[1], 0.05, 3.45, 9.25, 0.5, rot)
    # footways, tram rails (two tracks), road dashes on the deck
    for off in (-8.15, 8.15):
        w.mat(ISTRIAN, 0.62, 0.59, 0.53)
        w.strip(line, off, 1.7, 0, zfn=lambda s: santa_chiara_z(s) + 0.03, step=7.0)
    for off in (-2.42, -0.98, 0.98, 2.42):
        w.steel(); w.strip(line, off, 0.12, 0, zfn=lambda s: santa_chiara_z(s) + 0.04, step=7.0)
    for off in (-5.6, 5.6):
        w.white(); w.dashes(line, off, 0, zfn=lambda s: santa_chiara_z(s) + 0.04)
    # traffic + lamps on the bridge itself: silhouette + night readability
    if not lod:
        for s, off, flip in ((56.0, -5.6, 0), (85.0, 5.6, 1), (114.0, -5.6, 0)):
            p, t, n = at_s(line, s)
            car(w, p[0] + n[0] * off, p[1] + n[1] * off,
                math.atan2(t[1], t[0]) + (math.pi if flip else 0), z=santa_chiara_z(s) + 0.02)
    for s in (52.0, 85.0, 118.0):
        p, t, n = at_s(line, s)
        for side in (-1, 1):
            lamp_post(w, p[0] + n[0] * 8.6 * side, p[1] + n[1] * 8.6 * side,
                      math.atan2(-n[1] * side, -n[0] * side), z=santa_chiara_z(s), h=6.0)
    # catenary poles over the canal span (the wire already crosses; land poles exist)
    p, t, n = at_s(line, 85.0)
    for side in (-1, 1):
        px, py = p[0] + n[0] * 4.6 * side, p[1] + n[1] * 4.6 * side
        w.col(0.30, 0.32, 0.34, 0.5); w.cyl(px, py, santa_chiara_z(85.0), santa_chiara_z(85.0) + 5.2, 0.11, 7)
        w.beam((px, py, santa_chiara_z(85.0) + 4.95),
               (p[0] + n[0] * 1.7 * side, p[1] + n[1] * 1.7 * side, santa_chiara_z(85.0) + 4.7), 0.08, 0.08)
    # The wooden arch (Bhoom 2026-12-18 + Street View refs): it is the footbridge NE of the road
    # bridge, where the slim iron "Questura" deck was (removed). Square to the canal, steep timber
    # arch with steel tube rails; the SW foot lands on the fondamenta with stone steps, the NE foot
    # on a small timber landing on piles against the building, with a gate - as in the photos.
    # (The copy SW of the road bridge, whose foot stuck out under the brick arch, is gone.)
    ang = math.radians(132.0); ux, uy = math.cos(ang), math.sin(ang); vx, vy = -uy, ux
    c0 = (-1714.5, 640.0)
    # SW foot on the fondamenta at -14 m, NE foot on a brick landing block that stands out from the
    # building facade (facade at +12 m from c0; the deck used to run into the wall)
    half = 11.25; width = 3.6; foot = 1.6
    acx, acy = c0[0] - ux * 2.75, c0[1] - uy * 2.75
    wooden_arch(w, lod, acx, acy, ang, half, width=width, foot=foot, crown=5.4,
                rib0=0.5, rib1=0.95, feet=False)
    def AP(d, off, z=0.0): return (acx + ux * d + vx * off, acy + uy * d + vy * off, z)
    # SW end: stone foot + steps down the fondamenta
    q = AP(-half - 0.5, 0)
    w.mat(ISTRIAN_WORN, 0.50, 0.52, 0.48); w.box(q[0], q[1], (foot - 0.1 - 0.9) / 2, 1.2, width / 2 + 0.5, (foot - 0.1 + 0.9) / 2, ang)
    w.mat(ISTRIAN, 0.86, 0.82, 0.73); w.box(q[0], q[1], foot - 0.06, 1.3, width / 2 + 0.6, 0.08, ang)
    for j in range(3):
        q = AP(-half - 2.0 - j * 0.45, 0)
        w.mat(ISTRIAN, 0.82, 0.78, 0.70); w.box(q[0], q[1], (G + foot - 0.12 * (j + 1)) / 2 - 0.2, 0.23, width / 2 + 0.2, (foot - 0.12 * (j + 1) - G) / 2 + 0.2, ang)
    # NE end (Street View): a small brick landing block in front of the building, white Istrian cap,
    # steel railing round its canal sides with a gate; the arch lands on it, the door is behind it
    lz = foot - 0.02
    d0, d1 = half - 0.3, half + 3.35          # block from just under the foot to the facade (c0 +11.9)
    q = AP((d0 + d1) / 2, 0)
    bw = width / 2 + 0.9
    w.mat(BRICK0, 0.80, 0.46, 0.36); w.box(q[0], q[1], (lz - 0.12 - 1.2) / 2, (d1 - d0) / 2, bw, (lz - 0.12 + 1.2) / 2, ang)
    w.col(0.10, 0.13, 0.10, 0.1); w.box(q[0], q[1], 0.0, (d1 - d0) / 2 + 0.04, bw + 0.04, 0.4, ang)      # algae line
    w.mat(ISTRIAN, 0.92, 0.90, 0.84); w.box(q[0], q[1], lz - 0.06, (d1 - d0) / 2 + 0.12, bw + 0.12, 0.08, ang)
    for side in (-1, 1):                      # side railings along the block, gate on the downstream side
        a0 = AP(d0 + 0.6, bw * side, lz); a1 = AP(d1 - 0.1, bw * side, lz)
        w.col(0.86, 0.86, 0.84, 0.4)
        for h in (0.5, 1.05): w.beam((a0[0], a0[1], lz + h), (a1[0], a1[1], lz + h), 0.05, 0.05)
        for pp in (a0, a1): w.cyl(pp[0], pp[1], lz, lz + 1.1, 0.045, 5)
        if not lod and side > 0:
            g = AP((d0 + d1) / 2 + 0.3, bw * side, lz)
            w.col(0.26, 0.28, 0.30, 0.5); w.box(g[0], g[1], lz + 0.55, 0.7, 0.03, 0.5, ang)
    if not lod:
        BLOCKS.append((q[0], q[1], math.degrees(ang), (d1 - d0) / 2 + 0.1, bw + 0.1, 0.0))
    # bricole at both feet (three tied piles, pale bands) - with collision this time
    for d in (-half + 1.2, half - 1.0):
        for side in (-1, 1):
            bq = AP(d, (width / 2 + 1.6) * side)
            if VMAP.solid(bq[0], bq[1]) > 0.3: continue
            for k, (dx, dy) in enumerate(((0, 0), (0.32, 0.18), (-0.1, 0.36))):
                w.col(0.20, 0.15, 0.10, 0.1); w.cyl(bq[0] + dx, bq[1] + dy, -1.8, 2.9 - 0.25 * k, 0.17, 6)
            w.col(0.86, 0.84, 0.78, 0.3); w.cyl(bq[0] + 0.1, bq[1] + 0.18, 1.6, 1.9, 0.45, 7)
            if not lod: BLOCKS.append((bq[0] + 0.1, bq[1] + 0.18, 0.0, 0.5, 0.5, 0.0))

def ple_roma():
    name, origin = 'west_ple_roma', (-1820, 680)
    for lod in (False, True):
        w = W(name, origin, lod)
        for ramp, width, z0 in ((RAMP_W, 11.0, 5.4), (RAMP_E, 8.0, 4.4)):  # round 3: east ramp rerouted south, lower
            # 2026-12-18: both ramps ran on past the quay and ended as a slab sticking out over the
            # Santa Chiara canal (Bhoom: "random piece of road"): cut them where the land ends
            Lr = plen(ramp); se = Lr
            while se > 40 and VMAP.solid(*at_s(ramp, se)[0]) < 0.5: se -= 1.0
            ramp = subline(ramp, 0, max(40.0, se - 3.0))
            L = plen(ramp)
            zfn = lambda s, L=L, z0=z0: z0 + (1.35 - z0) * min(1.0, s / L) ** 1.25
            # pale side girder: the old concrete_dark sides merged with the shadowed
            # underside into one black mass at night
            w.deck(ramp, width, 0, 1.3, zfn=zfn, step=12.0,
                   side_mat=lambda: w.col(0.11, 0.11, 0.105, 0.05))  # QA-246: white ramp hid the brick east face; mid-grey, not a black slab
            w.white()
            for off in (-width / 2 + 0.7, width / 2 - 0.7):
                w.strip(ramp, off, 0.16, 0, zfn=lambda s: zfn(s) + 0.03, step=12.0)
            w.dashes(ramp, 0, 0, zfn=lambda s: zfn(s) + 0.03)
            for off in (-width / 2 + 0.25, width / 2 - 0.25): w.guardrail(ramp, off, 0, zfn=zfn)
            # paired piers + crossbeam ALL the way down to grade (the old z>2.3 gate
            # left the final ~60 m, incl. the end over water, with nothing under it)
            s = 14.0
            while s < L - 10:
                p, t, n = at_s(ramp, s)
                in_water = VMAP.solid(p[0], p[1]) < 0.3
                zb = -2.0 if in_water else G
                if zfn(s) - 1.3 > zb + 0.35:
                    for side in (-1, 1):
                        px, py = p[0] + n[0] * (width / 2 - 1.1) * side, p[1] + n[1] * (width / 2 - 1.1) * side
                        w.col(0.13, 0.13, 0.125, 0.05); w.cyl(px, py, zb, zfn(s) - 1.15, 0.85, 10)
                        if in_water:
                            w.concrete(); w.box(px, py, -0.55, 1.6, 1.6, 1.15, math.atan2(t[1], t[0]))
                            w.col(0.10, 0.13, 0.10, 0.1); w.box(px, py, 0.05, 1.68, 1.68, 0.45, math.atan2(t[1], t[0]))
                        else:
                            w.concrete(); w.box(px, py, G + 0.20, 1.25, 1.25, 0.20, math.atan2(t[1], t[0]))
                    w.col(0.13, 0.13, 0.125, 0.05)
                    w.beam((p[0] - n[0] * (width / 2 - 0.6), p[1] - n[1] * (width / 2 - 0.6), zfn(s) - 1.45),
                           (p[0] + n[0] * (width / 2 - 0.6), p[1] + n[1] * (width / 2 - 0.6), zfn(s) - 1.45), 1.1, 0.8)
                    if not lod and in_water:
                        BLOCKS.append((p[0], p[1], math.degrees(math.atan2(t[1], t[0])), 1.4, width / 2, zfn(s) - 1.3))
                s += 26.0
            # solid abutments at both ends + embankment wedge where the ramp meets
            # the P.le Roma surface, with a merge strip and chevrons: it LANDS.
            for ss in (2.0, L - 2.0):
                p, t, n = at_s(ramp, ss)
                w.abutment(p, t, n, width / 2 + 0.4, zfn(ss) - 1.15)
            p, t, n = at_s(ramp, L - 16)
            rot = math.atan2(t[1], t[0])
            ex, ey = ramp[-1][0] + t[0] * 9, ramp[-1][1] + t[1] * 9
            ex, ey = ramp[-1][0] - t[0] * 11, ramp[-1][1] - t[1] * 11              # apron under the landing, on land
            w.asphalt(); w.box(ex, ey, G + 0.06, 11, width / 2, 0.06, rot)          # merge apron at grade
            w.white()
            for sy in (-1, 1):
                w.box(ex - math.sin(rot) * sy * (width / 2 - 0.4), ey + math.cos(rot) * sy * (width / 2 - 0.4),
                      G + 0.14, 11, 0.09, 0.02, rot)
            w.col(0.42, 0.34, 0.06, 0.1)                                            # chevron block at the landing
            w.box(ramp[-1][0] + t[0] * 2.5, ramp[-1][1] + t[1] * 2.5, G + 0.55, 0.5, width / 2 - 1.2, 0.55, rot)
            w.white(); w.box(ramp[-1][0] + t[0] * 2.5, ramp[-1][1] + t[1] * 2.5, G + 0.92, 0.52, width / 2 - 1.2, 0.14, rot)
            if not lod:
                # traffic + lamps on the ramps: a lit, driven road, not a dead slab
                rng = random.Random(11 if width > 10 else 12)
                for s in (45, 110, 175, 240):
                    if s > L - 35: continue
                    p, t, n = at_s(ramp, s + rng.uniform(-8, 8))
                    lane = -width / 4 if rng.random() < 0.6 else width / 4
                    direc = 1 if lane < 0 else -1
                    car(w, p[0] + n[0] * lane, p[1] + n[1] * lane,
                        math.atan2(t[1] * direc, t[0] * direc), zfn(s) + 0.02)
                for s in (30, 95, 160, 225, 285):
                    if s > L - 20: continue
                    p, t, n = at_s(ramp, s)
                    lx, ly = p[0] + n[0] * (width / 2 - 0.55), p[1] + n[1] * (width / 2 - 0.55)
                    lamp_post(w, lx, ly, math.atan2(-n[1], -n[0]), z=zfn(s))
                deck_segments(ramp, width, 0, 1.3, zfn=zfn)
        # people mover south half + Marittima / P.le Roma stations + vehicle
        people_mover(w, 285, plen(MOVER), stations=[(425, 'Marittima'), (plen(MOVER) - 22, 'P.le Roma')],
                     vehicle_s=plen(MOVER) - 58)
        # bus/coach apron (QA3): coaches in painted bays on one aligned grid -- bay lines,
        # bay end bars and a perimeter fence, not a diagonal scatter
        placed = 0
        # QA4 coaches aligned with the apron long axis (the 80-degree grid read as a diagonal
        # scatter across it); shelters stand at the east bay heads of every row
        brot = math.radians(8); bc, bs = math.cos(brot), math.sin(brot)
        for r in range(6):
            for k in range(7):
                # grid in the bay frame: rows across, bays along
                ox, oy = (k - 3) * 15.5, (r - 2.5) * 15.5
                x = -1878 + ox * bc - oy * bs; y = 600 + ox * bs + oy * bc
                if VMAP.solid(x, y) < 0.55 or VMAP.in_building(x, y): continue
                if lod and (r * 7 + k) % 6 == 5: continue   # Semplice cap, still dense
                coach(w, x, y, brot); placed += 1
                if not lod:  # painted bay outline round each coach
                    w.white()
                    for sy in (-1, 1):
                        lx, ly = x - bs * sy * 2.1, y + bc * sy * 2.1
                        w.box(lx, ly, G + 0.03, 6.6, 0.09, 0.015, brot)
                    ex, ey = x + bc * 6.6, y + bs * 6.6
                    w.box(ex, ey, G + 0.03, 0.09, 2.1, 0.015, brot)
                    w.col(0.42, 0.34, 0.06, 0.1)  # yellow bay number block at the head
                    w.box(ex, ey, G + 0.045, 0.55, 0.55, 0.02, brot)
        for r in range(6):   # shelter at each row's east bay head, facing the coaches
            ox, oy = 3 * 15.5 + 9.5, (r - 2.5) * 15.5
            x = -1878 + ox * bc - oy * bs; y = 600 + ox * bs + oy * bc
            if VMAP.solid(x, y) > 0.55 and not VMAP.in_building(x, y):
                shelter(w, x, y, brot + math.pi / 2, length=10)
        for k in range(4):   # and a shelter row along the north edge of the apron
            x, y = -1918 + k * 26.0, 646
            if VMAP.solid(x, y) > 0.55 and not VMAP.in_building(x, y):
                shelter(w, x, y, math.radians(8), length=12)
        # perimeter fence round the bus apron (gaps at the east entry)
        fence(w, [(-1932, 668), (-1938, 600), (-1932, 532)], h=2.6)
        fence(w, [(-1932, 532), (-1860, 518), (-1796, 528)], h=2.6)
        fence(w, [(-1932, 668), (-1868, 682), (-1812, 678)], h=2.6)
        # build273 round2: dress the Questura fondamenta slab on ACTUAL free
        # land (southern apron y645-705; round1 points were water/buildings and
        # every gate failed). Gate pass counts printed + asserted: a category
        # with zero passes is a build failure, not a silent no-op.
        gate = {'planter': [0, 0], 'lamp': [0, 0], 'band': [0, 0], 'tree': [0, 0], 'bollard': [0, 0]}
        def land_ok(x, y):
            return VMAP.solid(x, y) > 0.55 and not VMAP.in_building(x, y)
        # quay edge along the real waterline (bollards/coping/fender piles, gated in quay_detail)
        quay_detail(w, [(-1662, 652), (-1674, 678), (-1678, 700), (-1696, 726), (-1710, 752), (-1726, 782)], water_side=-1)  # water east
        for (px, py, pr) in [(-1700, 670, 0.5), (-1690, 680, 0.5), (-1685, 690, 0.5),
                             (-1720, 670, 0.5), (-1695, 695, 0.5), (-1710, 685, 0.5)]:
            gate['planter'][0] += 1
            if land_ok(px, py) and land_ok(px + 3.4, py + 1.8):
                gate['planter'][1] += 1
                w.concrete(); w.box(px, py, G + 0.35, 1.7, 0.85, 0.35, pr)
                w.col(0.14, 0.26, 0.11, 0.0); w.box(px, py, G + 0.88, 1.55, 0.72, 0.32, pr)
                w.mat(PLANKS, 0.58, 0.52, 0.46); w.box(px + 3.4, py + 1.8, G + 0.55, 1.15, 0.32, 0.07, pr)
        for (lx, ly) in [(-1680, 675), (-1730, 680), (-1725, 655), (-1678, 688)]:
            gate['lamp'][0] += 1
            if land_ok(lx, ly):
                gate['lamp'][1] += 1; lamp_post(w, lx, ly, -0.6)
        for (tx, ty) in [(-1705, 678), (-1692, 688), (-1718, 660)]:
            gate['tree'][0] += 1
            if land_ok(tx, ty):
                gate['tree'][1] += 1
                w.col(0.30, 0.24, 0.18, 0.0); w.cyl(tx, ty, G, G + 3.2, 0.22, 6)
                w.col(0.16, 0.30, 0.13, 0.0); w.box(tx, ty, G + 4.6, 1.9, 1.9, 1.5, 0.4)
                w.col(0.20, 0.36, 0.16, 0.0); w.box(tx + 1.2, ty + 0.8, G + 5.4, 1.3, 1.3, 1.1, 0.9)
        w.mat(ISTRIAN, 0.86, 0.82, 0.74)
        for (ax, ay, bx, by) in [(-1728, 668, -1682, 682), (-1712, 692, -1678, 700), (-1732, 652, -1696, 664)]:
            gate['band'][0] += 1
            if land_ok(ax, ay) and land_ok(bx, by) and land_ok((ax + bx) / 2, (ay + by) / 2):
                gate['band'][1] += 1
                w.beam((ax, ay, G + 0.06), (bx, by, G + 0.06), 0.9, 0.06)
        for (bx2, by2) in [(-1676, 680), (-1682, 692), (-1706, 740)]:
            gate['bollard'][0] += 1
            if land_ok(bx2, by2):
                gate['bollard'][1] += 1
                w.col(0.16, 0.17, 0.18, 0.4); w.cyl(bx2, by2, G, G + 0.85, 0.24, 6)
                w.col(0.88, 0.86, 0.78, 0.35); w.box(bx2, by2, G + 0.92, 0.40, 0.24, 0.12, 0.5)
        print('questura apron gates lod=%s' % lod,
              {k: '%d/%d' % (v[1], v[0]) for k, v in gate.items()})
        for k, v in gate.items():
            assert v[1] > 0, 'questura apron dressing category %s placed nothing' % k
        if not lod:
            parking_bays(w, -1888, 545, math.radians(8), 4, 36)
            parking_bays(w, -1888, 700, math.radians(82), 3, 22)
        car_rows(w, -1888, 545, math.radians(8), 4, 36, fill=0.95)
        car_rows(w, -1888, 700, math.radians(82), 3, 22, fill=0.94)
        car_rows(w, -1965, 610, math.radians(80), 3, 20, fill=0.92)
        # moored boats along the Canal Grande quay (Questura / P.le Roma front, QA round 1)
        for (bx, by, br, bc) in [(-1660, 692, 1.35, (0.42, 0.42, 0.40)), (-1658, 716, 1.42, (0.16, 0.05, 0.04)),
                                 (-1648, 640, 1.25, (0.30, 0.32, 0.34)), (-1672, 668, 1.30, (0.48, 0.47, 0.45))]:
            if VMAP.solid(bx, by) < 0.35 and not VMAP.in_building(bx, by): moored_boat(w, bx, by, br, bc)
        for (mx, my) in [(-1875, 640), (-1800, 600), (-1735, 620), (-1895, 745)]:
            if VMAP.solid(mx, my) > 0.55 and not VMAP.in_building(mx, my): mast(w, mx, my, h=15)
        for (lx, ly, lr) in [(-1835, 735, 2.6), (-1812, 668, 2.2), (-1768, 668, -0.7)]:
            if VMAP.solid(lx, ly) > 0.55: lamp_post(w, lx, ly, lr)
        fence(w, [(-1915, 660), (-1905, 590), (-1885, 535)])
        if not lod:   # apron props: barriers, crate stacks, a second shelter row
            for k in range(9):
                x, y = -1932 + k * 6.5, 578 - k * 1.5
                if VMAP.solid(x, y) < 0.55 or VMAP.in_building(x, y): continue
                w.col(0.40, 0.15, 0.025, 0.3); w.box(x, y, G + 0.5, 1.1, 0.28, 0.5, math.radians(8))
                w.white(); w.box(x, y, G + 0.78, 1.12, 0.30, 0.12, math.radians(8))
            for k in range(8):
                x, y = -1855 + w.rng.uniform(-16, 16), 655 + w.rng.uniform(-12, 12)
                if VMAP.solid(x, y) < 0.55 or VMAP.in_building(x, y): continue
                w.mat(PLANKS, 0.50, 0.44, 0.37); w.box(x, y, G + 0.55, 0.7, 0.7, 0.55, w.rng.uniform(0, 3))
        # --- tram diagonal (photo 3: huge empty asphalt, tracks to nowhere):
        # a tram at the P.le Roma stop, catenary poles + wire, platform, zebra
        # crossings, stop lines and traffic on the parallel road.
        tram_line = [(-1594, 489), (-1666, 555), (-1723, 613), (-1776, 671), (-1807, 714)]
        if not lod:
            tram(w, -1683, 569, math.atan2(613 - 489, -1723 + 1594))
            tram(w, -1762, 655, math.atan2(714 - 613, -1807 + 1723))
        else:
            tram(w, -1683, 569, math.atan2(613 - 489, -1723 + 1594))
        # catenary poles along the diagonal + contact wire both tracks
        TL = plen(tram_line); s = 12.0
        while s < TL - 6:
            p, t, n = at_s(tram_line, s)
            for side in (-1, 1):
                px, py = p[0] + n[0] * 4.6 * side, p[1] + n[1] * 4.6 * side
                if VMAP.solid(px, py) > 0.4 and not VMAP.in_building(px, py):
                    w.col(0.30, 0.32, 0.34, 0.5); w.cyl(px, py, G, G + 6.4, 0.11, 7)
                    w.beam((px, py, G + 6.15), (p[0] + n[0] * 1.7 * side, p[1] + n[1] * 1.7 * side, G + 5.9), 0.08, 0.08)
                    w.concrete(); w.box(px, py, G + 0.18, 0.45, 0.45, 0.18, math.atan2(t[1], t[0]))
            s += 26.0
        for off in (-1.7, 1.7):
            w.steel_dark(); w.strip(tram_line, off, 0.05, G + 5.85, step=16.0)
        # platform + shelter beside the lower tram
        p, t, n = at_s(tram_line, 128)
        prot = math.atan2(t[1], t[0])
        px, py = p[0] + n[0] * 4.4, p[1] + n[1] * 4.4
        if VMAP.solid(px, py) > 0.4:
            w.concrete(); w.box(px, py, G + 0.16, 17, 1.7, 0.16, prot)
            w.col(0.42, 0.34, 0.06, 0.1)
            ex, ey = p[0] + n[0] * 2.85, p[1] + n[1] * 2.85
            w.box(ex, ey, G + 0.34, 17, 0.20, 0.03, prot)   # yellow platform edge
            shelter(w, px, py, prot, z=G + 0.32, length=11)
        # zebra crossings + stop lines where the road meets the diagonal
        for (zx, zy, zrot) in [(-1638, 528, 2.38), (-1706, 596, 2.38), (-1790, 692, 2.20)]:
            if VMAP.solid(zx, zy) < 0.4: continue
            w.white()
            for k in range(6):
                ox = (k - 2.5) * 1.35
                w.box(zx + ox * math.cos(zrot), zy + ox * math.sin(zrot), G + 0.045, 0.45, 2.6, 0.015, zrot)
            w.box(zx - 5.2 * math.cos(zrot), zy - 5.2 * math.sin(zrot), G + 0.045, 0.22, 3.2, 0.015, zrot)
        # traffic on the road beside the tracks + a bus at the stop
        if not lod:
            for (cx, cy, crot) in [(-1648, 545, 2.38), (-1662, 532, 2.38), (-1718, 612, -0.76),
                                   (-1752, 650, 2.20), (-1618, 512, -0.76), (-1688, 578, -0.76),
                                   (-1702, 565, 2.38), (-1740, 632, -0.76), (-1632, 522, 2.38),
                                   (-1778, 682, -0.94), (-1660, 600, 2.38)]:
                if VMAP.solid(cx, cy) > 0.5 and not VMAP.in_building(cx, cy):
                    car(w, cx, cy, crot)
            if VMAP.solid(-1736, 580) > 0.5 and not VMAP.in_building(-1736, 580):
                coach(w, -1736, 580, 2.38)
            # foreground life on the diagonal: coach + planters + benches + bollards
            if VMAP.solid(-1700, 572) > 0.5 and not VMAP.in_building(-1700, 572):
                coach(w, -1700, 572, -0.76)
            if VMAP.solid(-1682, 556) > 0.5 and not VMAP.in_building(-1682, 556):
                coach(w, -1682, 556, 2.38)
            car(w, -1668, 548, -0.76); car(w, -1696, 562, 2.38)
            for (px, py) in [(-1665, 548), (-1692, 572), (-1720, 598), (-1748, 628), (-1775, 658)]:
                if VMAP.solid(px, py) > 0.5 and not VMAP.in_building(px, py):
                    w.concrete(); w.box(px, py, G + 0.35, 1.6, 0.8, 0.35, 2.38)
                    w.col(0.16, 0.28, 0.12, 0.0); w.box(px, py, G + 0.85, 1.45, 0.65, 0.30, 2.38)
                    w.mat(PLANKS, 0.55, 0.50, 0.45); w.box(px + 3.2, py + 2.8, G + 0.55, 1.1, 0.30, 0.06, 2.38)
            for k in range(10):
                bx, by = -1652 - k * 13.5, 540 + k * 12.0
                if VMAP.solid(bx, by) > 0.5 and not VMAP.in_building(bx, by):
                    w.steel_dark(); w.cyl(bx, by, G, G + 0.85, 0.14, 7)
                    w.white(); w.cyl(bx, by, G + 0.62, G + 0.78, 0.15, 7)
        # lamp row along the bus-apron quay edge: the apron slab reads grounded
        # and lit from the water, shelters no longer hang over a black void
        for k in range(7):
            lx, ly = -1925 + k * 21.0, 524 + k * 1.6
            if VMAP.solid(lx, ly) > 0.5 and not VMAP.in_building(lx, ly):
                lamp_post(w, lx, ly, -1.57)
        quay_detail(w, [(-1935, 516), (-1860, 508), (-1798, 518)], water_side=1)
        # lamp rows: tram diagonal + bus apron interior (night readability, QA)
        for (lx, ly, lr) in [(-1640, 530, 2.4), (-1690, 575, 2.4), (-1745, 625, 2.4), (-1790, 675, 2.2),
                             (-1910, 565, 0.0), (-1870, 565, 0.0), (-1830, 565, 0.0),
                             (-1910, 635, 0.0), (-1870, 635, 0.0), (-1830, 635, 0.0)]:
            if VMAP.solid(lx, ly) > 0.5 and not VMAP.in_building(lx, ly):
                lamp_post(w, lx, ly, lr)
        santa_chiara_bridges(w, lod)
        w.write()
    deck_segments(subline(MOVER, 285, plen(MOVER)), 4.9, mover_z(0), 2.93)
    deck_segments(SANTA_CHIARA, 19.0, 0, 0.95, step=23.0, zfn=santa_chiara_z)

# ---------------------------------------------------------------- Santa Lucia station + rail throat
# Layout from OSM rail centrelines (WestData) + Bhoom satellite screenshots 2026-12-17:
# 25 buffer-end tracks, offsets in metres from the station axis (negative = SW/west side
# towards the Canal Grande, positive = NE/east side towards Cannaregio). West group of 8
# tracks in 4 pairs with OPEN platforms on rusty ballast; then the station wing (Sala Blu)
# in the gap; centre/east 17 tracks in pairs/triples under sawtooth canopies. Buffer ends
# stagger s=452 (west) to s=465 (east) along the axis, concourse behind them.
ST_TRACKS = [-92.7, -88.6, -80.0, -76.1, -67.8, -63.8, -55.1, -51.2,      # west, open
             -25.6, -22.1, -11.5, -8.3, 3.3, 6.3, 9.3, 20.0, 23.5, 26.9,  # centre, canopies
             37.7, 41.2, 44.8, 55.1, 58.5, 69.1, 72.7]                    # east, canopies
# island/side platforms: centre offset, width, s_start, s_end, sawtooth canopy?
ST_PLATFORMS = [
    (-96.8, 4.2, 300, 452, False), (-84.3, 5.6, 285, 452, False),
    (-71.9, 5.6, 285, 452, False), (-59.5, 5.6, 285, 452, False),
    (-47.2, 3.6, 320, 452, False),
    (-16.8, 6.2, 275, 456, True), (-2.5, 6.4, 275, 456, True),
    (14.7, 6.4, 275, 457, True), (32.3, 6.4, 275, 458, True),
    (50.0, 6.2, 275, 459, True), (63.8, 6.2, 275, 460, True),
    (76.6, 4.4, 290, 460, True),
]
ST_AXIS = [(-1836,1049),(-1746,1009),(-1666,949),(-1576,879),(-1486,819),(-1436,791)]


def station_frame(s):
    # Interpolate the normal to avoid a lateral jump at a bend on outer tracks.
    p = at_s(ST_AXIS,s)[0]
    a = at_s(ST_AXIS,max(0,s-40))[0]
    b = at_s(ST_AXIS,s+40)[0]
    length = math.dist(a,b)
    x,y = (b[0]-a[0])/length,(b[1]-a[1])/length
    return p,(x,y),(-y,x)


def rail_throat():
    name, origin = 'west_rail_throat', (-1680, 1000)
    # station axis: throat convergence (NW) to the concourse behind the buffer stops (SE)
    axis = ST_AXIS
    L = plen(axis)
    def P(s, off, z):
        p, t, n = station_frame(s)
        return (p[0] + n[0] * off, p[1] + n[1] * off, z)
    def frame(s, off):
        p, t, n = station_frame(s)
        return (p[0] + n[0] * off, p[1] + n[1] * off), t, n, math.atan2(t[1], t[0])
    def end_s(off): return 452.0 + max(0.0, off + 93.0) * 0.072
    def off_at(off, s):
        """track offset at axis distance s: fan profile, east tracks spread early (near-straight
        continuation), west tracks curve late; exponent varies continuously with offset so
        neighbouring tracks never cross (checked: min gap > 0 at every s)"""
        start = 2.7 if off > 0 else -2.7
        u = min(1.0, max(0.0, (s - 135.0) / 140.0)); u = u * u * (3 - 2 * u)
        e = max(0.55, min(1.45, 1.12 - off * 0.007))
        return start + (off - start) * (u ** e)
    def track_line(off, s0=135.0, s1=None):
        s1 = end_s(off) if s1 is None else s1
        pts = []; s = s0
        while s < s1:
            pts.append(P(s, off_at(off, s), 0)[:2]); s += 16.0
        pts.append(P(s1, off_at(off, s1), 0)[:2])
        return pts
    # main pair: a continuous curve off the Liberta rail deck (tangent N-S at the landfall,
    # turning east) into the middle of the fan. QA2: the old straight girder deck cut diagonally
    # across the fan tracks and the ballast fan spilled over the inlet; both are gone -- the
    # pair rides a narrow ballasted bed on piers only where it crosses water, and every other
    # fan track branches out of it (outer tracks diverge later), like a real throat.
    join = 398.0
    bp, bt, bn = at_s(RAIL, join)
    ep, et, en = at_s(axis, 135)
    c1 = (bp[0] - bt[0] * 95, bp[1] - bt[1] * 95)
    c2 = (ep[0] - et[0] * 95, ep[1] - et[1] * 95)
    main = []
    for k in range(25):
        t = k / 24
        x = (1-t)**3*bp[0] + 3*(1-t)**2*t*c1[0] + 3*(1-t)*t*t*c2[0] + t**3*ep[0]
        y = (1-t)**3*bp[1] + 3*(1-t)**2*t*c1[1] + 3*(1-t)*t*t*c2[1] + t**3*ep[1]
        main.append((x, y))
    mainL = plen(main)
    main_z = lambda ss: rail_z(join) + (2.04 - rail_z(join)) * min(1.0, max(0.0, ss / mainL)) ** 1.15
    RAIL_Z = 2.10          # ballast top in the station; rail head +0.15, platform top 2.92
    PLAT_Z = 2.92
    # Export positions from actual rendered centrelines, from the stops outwards.
    from rail_paths import export
    export(ASSETS, ROAD, RAIL, join, main, main_z, rail_z, bridge_z, track_line)
    for lod in (False, True):
        w = W(name, origin, lod)
        # ---- rusty ballast fan, clipped hard to land and out of buildings: fine strips,
        # a strip is emitted only when its whole quad is on solid ground -- no ballast slab
        # over the water in either mode (QA2 P0). Rusty-orange crushed stone with per-strip
        # shade variation (satellite: the whole field reads rust-brown, not grey).
        RUST = [(0.150, 0.082, 0.047), (0.165, 0.092, 0.052), (0.138, 0.076, 0.045),
                (0.178, 0.100, 0.056), (0.128, 0.070, 0.042), (0.158, 0.088, 0.050)]
        step = 12.0 if lod else 8.0
        s = 52.0
        while s < 466:
            lo = off_at(ST_TRACKS[0], s) - 6.5
            hi = off_at(ST_TRACKS[-1], s) + 7.0
            if 120 < s < 285:   # east yard sidings field, tapering back to the platform field
                hi = max(hi, 76 + 38 * min(1.0, (s - 120) / 60.0) * min(1.0, (285 - s) / 45.0))
            width = 10.0 if lod else 7.0
            off = lo
            while off < hi:
                o1 = min(hi, off + width)
                a, b = P(s, off, 2.02), P(s + step, off, 2.02)
                c, d = P(s + step, o1, 2.02), P(s, o1, 2.02)
                if min(VMAP.solid(a[0], a[1]), VMAP.solid(b[0], b[1]),
                       VMAP.solid(c[0], c[1]), VMAP.solid(d[0], d[1])) >= 0.5 and \
                   not any(VMAP.in_building(q[0], q[1]) for q in (a, b, c, d)):
                    sh = RUST[(int(off // width) * 7 + int(s // step) * 3) % len(RUST)]
                    w.col(*sh); w.quad(a, b, c, d)
                    # embankment skirts at the fan edges only (interior strips share edges)
                    if off <= lo + 0.1 or o1 >= hi - 0.1:
                        w.col(sh[0] * 0.7, sh[1] * 0.7, sh[2] * 0.7)
                        zb = G - 0.45
                        if off <= lo + 0.1:
                            w.quad(b, a, (a[0], a[1], zb), (b[0], b[1], zb))
                        if o1 >= hi - 0.1:
                            w.quad(c, d, (d[0], d[1], zb), (c[0], c[1], zb))
                off = o1
            s += step
        # ---- main pair on its curve (QA3): TAPERED bed 11.5 m at the Liberta rail bridge
        # narrowing to 7 m where it merges into the fan -- no slab, no square cut, no gap
        w.deck_taper(main, 11.5, 7.0, main_z, 1.35, top_mat=lambda: w.col(0.125, 0.072, 0.045, 0.0),
                     side_mat=lambda: w.col(0.085, 0.115, 0.105, 0.45), step=10.0)
        for off in (-2.7, 2.7):
            line = offset(main,off)
            track(w,line,0,zfn=lambda ss: main_z(ss)+.06,sleepers=True)
            wire(w,line,lambda u: main_z(u)+5.75)
        for u in range(28,int(mainL),46):
            catenary_portal(w,*at_s(main,u),5.2,main_z(u))
        for sgn in (-1, 1):   # parapet upstands following the taper
            pp = []
            ss2 = 0.0
            while ss2 <= mainL:
                q, qt, qn = at_s(main, ss2)
                hw = (11.5 + (7.0 - 11.5) * ss2 / mainL) / 2 - 0.2
                pp.append((q[0] + qn[0] * hw * sgn, q[1] + qn[1] * hw * sgn)); ss2 += 14.0
            w.deck(pp, 0.36, 0, 0.55, top_mat=lambda: w.concrete(),
                   zfn=lambda ss: main_z(ss * mainL / max(plen(pp), 1.0)) + 0.55, step=14.0)
        ss = 26.0
        while ss < mainL - 18:
            pp, tt, nn = at_s(main, ss)
            if VMAP.solid(pp[0], pp[1]) < 0.55:
                w.pier_pair(pp, tt, nn, 4.2, main_z(ss) - 1.35, r=0.95, block=not lod, clearance=main_z(ss) - 1.35)
            ss += 34.0
        # embankment walls under the main pair where it runs over land: piers were only
        # placed over water, so the elevated bed floated over the throat wedge
        ss = 0.0
        while ss < mainL - 10:
            ss2 = ss + 10.0
            for sgn in (-1, 1):
                def EP(sv, sgn=sgn):
                    q, qt, qn = at_s(main, sv)
                    hw = (11.5 + (7.0 - 11.5) * sv / mainL) / 2
                    return (q[0] + qn[0] * hw * sgn, q[1] + qn[1] * hw * sgn)
                ea, eb = EP(ss), EP(ss2)
                if VMAP.solid(*ea) > 0.5 and VMAP.solid(*eb) > 0.5:
                    w.col(0.085, 0.055, 0.040, 0.0)
                    za, zb2 = main_z(ss) - 1.30, main_z(ss2) - 1.30
                    if sgn > 0:
                        w.quad((eb[0], eb[1], zb2), (ea[0], ea[1], za), (ea[0], ea[1], G - 0.45), (eb[0], eb[1], G - 0.45))
                    else:
                        w.quad((ea[0], ea[1], za), (eb[0], eb[1], zb2), (eb[0], eb[1], G - 0.45), (ea[0], ea[1], G - 0.45))
            ss = ss2
        if not lod:
            deck_segments(main, 11.0, 0, 1.35, zfn=main_z)
        # ---- the 25 station tracks: rails + sleepers on the rusty fan, contact wire over
        # every road, buffer stop at the concourse end of each
        lines = {}
        for off in ST_TRACKS:
            line = track_line(off)
            lines[off] = line
            track(w, line, RAIL_Z, bed=False, rusty=True, flat_sleepers=True)
            wire(w,line,lambda u: 7.55)
            # buffer stop: concrete block, inclined steel struts, red/white beam, red lamp
            bs = end_s(off) + 0.9
            (bx, by), bt2, bn2, brot = frame(bs, off)
            w.col(0.31, 0.30, 0.28, 0.05); w.box(bx, by, 2.68, 1.05, 1.55, 0.68, brot)
            if not lod:
                w.steel_dark()
                for sy in (-1, 1):
                    a = P(bs - 3.4, off + sy * 0.72, 2.30); b = P(bs - 0.7, off + sy * 0.72, 3.45)
                    w.beam(a, b, 0.22, 0.30)
                for k in range(4):   # red/white chevron beam facing the arriving train
                    cx2, cy2 = P(bs - 0.85, off - 1.2 + k * 0.8, 0)[:2]
                    w.col(0.42, 0.05, 0.04, 0.3) if k % 2 == 0 else w.col(0.52, 0.51, 0.49, 0.3)
                    w.box(cx2, cy2, 3.32, 0.16, 0.40, 0.22, brot)
                w.col(0.50, 0.04, 0.03, 0.7); w.box(bx, by, 3.85, 0.16, 0.16, 0.16, brot)
        # ---- east yard sidings (3 roads along the Rio di San Giobbe side) + stabled set
        for soff in (92.0, 100.5, 109.0):
            pts = []
            s = 128.0
            while s <= 272:
                u = min(1.0, max(0.0, (s - 128.0) / 85.0)); u = u * u * (3 - 2 * u)
                pts.append(P(s, off_at(72.7, s) + (soff - 72.7) * u, 0)[:2]); s += 16.0
            track(w, pts, RAIL_Z, bed=False, rusty=True, flat_sleepers=True)
            w.steel_dark(); w.strip(pts, 0, 0.05, 7.55, step=22.0)
            if soff == 100.5:
                train2(w, pts, 55, 3, 'silver', z=2.24, cab_end=-1)
            if soff == 109.0:
                train2(w, pts, 62, 3, 'blue', z=2.24, cab_end=1)
            if soff == 92.0 and not lod:
                for fs in (48, 73, 98):
                    p2, t2, n2 = at_s(pts, fs)
                    rot2 = math.atan2(t2[1], t2[0])
                    w.col(0.05, 0.05, 0.055, 0.2); w.box(p2[0], p2[1], 2.75, 7.5, 1.35, 0.55, rot2)
                    container(w, p2[0], p2[1], rot2, 3.30, levels=1)
        if not lod:
            # Switch blades and frogs at the first divergence from each lead.
            for off in ST_TRACKS:
                line=lines[off]
                for side in (-1,1):
                    a,t,n = at_s(line,24)
                    b,t2,n2 = at_s(line,37)
                    w.steel()
                    w.beam((a[0]+n[0]*side*.71,a[1]+n[1]*side*.71,2.25),
                           (b[0]+n2[0]*side*.31,b[1]+n2[1]*side*.31,2.25),.075,.09)
        # ---- platforms: slab to the ballast (not a floating strip), yellow + white edge
        # lines, end ramp, furniture. West platforms stay OPEN (shelters/lamps only).
        for (poff, pw, ps0, ps1, canopy) in ST_PLATFORMS:
            ps1=max(ps1,end_s(poff)+2.5)
            seg = []
            s = float(ps0)
            while s <= ps1:
                seg.append(P(s, poff, 0)[:2]); s += 18.0
            if seg[-1] != P(ps1, poff, 0)[:2]: seg.append(P(ps1, poff, 0)[:2])
            w.deck(seg, pw, PLAT_Z, PLAT_Z - 2.02,
                   top_mat=lambda: w.col(0.335, 0.320, 0.295, 0.05),
                   side_mat=lambda: w.col(0.20, 0.19, 0.175, 0.05), step=18.0)
            for sy in (-1, 1):
                if pw < 4.0 and sy < 0 and poff < -40: continue   # wing-side platform: one edge
                w.col(0.46, 0.36, 0.05, 0.1); w.strip(seg, sy * (pw / 2 - 0.48), 0.38, PLAT_Z + 0.02, step=18.0)
                if not lod:
                    w.col(0.58, 0.57, 0.54, 0.05); w.strip(seg, sy * (pw / 2 - 1.02), 0.13, PLAT_Z + 0.02, step=18.0)
            # west-end access ramp wedge down to the ballast
            a0, a1 = P(ps0, poff - pw / 2, PLAT_Z), P(ps0, poff + pw / 2, PLAT_Z)
            b0, b1 = P(ps0 - 9, poff - pw / 2, 2.10), P(ps0 - 9, poff + pw / 2, 2.10)
            w.col(0.30, 0.29, 0.27, 0.05); w.quad(b0, b1, a1, a0)
            w.col(0.20, 0.19, 0.175, 0.05)
            w.quad(a0, b0, (b0[0], b0[1], 2.02), (a0[0], a0[1], 2.02))
            w.quad(b1, a1, (a1[0], a1[1], 2.02), (b1[0], b1[1], 2.02))
            if lod: continue
            # furniture: benches, departure totems, bins; lamps + shelters on open platforms
            s = ps0 + 26.0
            while s < ps1 - 14:
                (px, py), pt, pn, prot = frame(s, poff)
                w.mat(PLANKS, 0.42, 0.34, 0.26)
                w.box(px, py, PLAT_Z + 0.46, 1.15, 0.30, 0.06, prot)          # bench seat
                w.box(px - pn[0] * 0.28, py - pn[1] * 0.28, PLAT_Z + 0.78, 1.15, 0.05, 0.30, prot)
                w.steel_dark()
                for dx in (-0.95, 0.95):
                    w.box(px + pt[0] * dx, py + pt[1] * dx, PLAT_Z + 0.22, 0.06, 0.26, 0.22, prot)
                s += 38.0
            s = ps0 + 48.0
            while s < ps1 - 20:
                (px, py), pt, pn, prot = frame(s, poff + (pw / 2 - 1.1) * (1 if poff > -30 else -1))
                w.steel_dark(); w.cyl(px, py, PLAT_Z, PLAT_Z + 2.9, 0.07, 6)
                w.col(0.015, 0.02, 0.035, 0.6); w.box(px, py, PLAT_Z + 2.55, 0.95, 0.09, 0.42, prot)  # departure board
                w.col(0.55, 0.42, 0.08, 0.4); panel(w, px - pn[0] * 0.06, py - pn[1] * 0.06, PLAT_Z + 2.55, 0.80, 0.10, prot, -1)
                s += 76.0
            if not canopy:
                s = ps0 + 20.0
                while s < ps1 - 10:
                    (px, py), pt, pn, prot = frame(s, poff)
                    w.steel_dark(); w.cyl(px, py, PLAT_Z, PLAT_Z + 6.2, 0.11, 7)
                    for sy in (-1, 1):   # double-arm platform lamp over both tracks
                        ax, ay = px + pn[0] * sy * 2.6, py + pn[1] * sy * 2.6
                        w.beam((px, py, PLAT_Z + 6.2), (ax, ay, PLAT_Z + 6.45), 0.09, 0.09)
                        w.col(0.62, 0.60, 0.50, 0.5); w.box(ax, ay, PLAT_Z + 6.38, 0.42, 0.18, 0.08, prot)
                    s += 44.0
                for s in (ps0 + 62, ps0 + 128):
                    if s < ps1 - 24:
                        (px, py), pt, pn, prot = frame(s, poff)
                        shelter(w, px, py, prot, z=PLAT_Z, length=10)
        # ---- sawtooth canopies over the centre/east island platforms: repeated sloped
        # panels with vertical glazed drops (north-light teeth), dark blue-grey, pale
        # underside, light end bay at the concourse (satellite), columns on the platform
        for (poff, pw, ps0, ps1, canopy) in ST_PLATFORMS:
            ps1=max(ps1,end_s(poff)+2.5)
            if not canopy: continue
            cw = pw + (3.4 if pw < 5 else 5.4)          # canopy width: platform + adjacent tracks
            cs0, cs1 = ps0 - 6, ps1 - 3
            pitch = 14.0 if lod else 7.0
            strips = 3 if lod else 5
            s = float(cs0)
            tooth = 0
            while s < cs1:
                s_end = min(cs1, s + pitch)
                s_ridge = s + (s_end - s) * 0.78
                light_end = s > cs1 - 16
                for k in range(strips):
                    f0 = -0.5 + k / strips; f1 = -0.5 + (k + 1) / strips
                    def CZ(f, base): return base + 0.30 * (1 - (2 * f) ** 2)
                    # sloped panel (top) + pale underside
                    a = P(s, poff + f0 * cw, CZ(f0, 8.05)); b = P(s, poff + f1 * cw, CZ(f1, 8.05))
                    c = P(s_ridge, poff + f1 * cw, CZ(f1, 9.02)); d = P(s_ridge, poff + f0 * cw, CZ(f0, 9.02))
                    if light_end: w.col(0.44, 0.45, 0.44, 0.25)
                    elif tooth % 2: w.col(0.068, 0.088, 0.108, 0.35)
                    else: w.col(0.088, 0.108, 0.130, 0.35)
                    w.quad(a, b, c, d)
                    w.col(0.30, 0.31, 0.30, 0.05)
                    w.quad(b, a, (d[0], d[1], d[2] - 0.14), (c[0], c[1], c[2] - 0.14))
                    # vertical glazed drop + flat valley panel to the next tooth
                    w.col(0.055, 0.085, 0.115, 0.85)
                    e = P(s_ridge, poff + f0 * cw, CZ(f0, 8.05)); f = P(s_ridge, poff + f1 * cw, CZ(f1, 8.05))
                    w.quad(d, c, f, e)
                    g = P(s_end, poff + f0 * cw, CZ(f0, 8.05)); h = P(s_end, poff + f1 * cw, CZ(f1, 8.05))
                    w.col(0.075, 0.095, 0.115, 0.35); w.quad(e, f, h, g)
                s = s_end; tooth += 1
            # eaves fascia beams + end fascia (concourse end, pale)
            for sy in (-1, 1):
                pts = [P(ss, poff + sy * cw / 2, 0)[:2] for ss in range(int(cs0), int(cs1) + 1, 18)]
                w.steel_dark(); w.strip(pts, 0, 0.18, 8.02, step=18.0)
                pp = resample(pts, 18.0)
                for a, b in zip(pp, pp[1:]):
                    w.beam((a[0], a[1], 7.72), (b[0], b[1], 7.72), 0.16, 0.62)
            (ex, ey), et2, en2, erot = frame(cs1, poff)
            w.col(0.46, 0.47, 0.45, 0.2); w.box(ex, ey, 8.55, 0.22, cw / 2, 0.85, erot)
            (ex, ey), et2, en2, erot = frame(cs0, poff)
            w.steel_dark(); w.box(ex, ey, 8.45, 0.22, cw / 2, 0.75, erot)
            # columns on the platform centreline + cross beams + hanging signs
            s = cs0 + 10.0
            while s < cs1 - 6:
                (px, py), pt, pn, prot = frame(s, poff)
                w.steel(); w.cyl(px, py, PLAT_Z, 8.35, 0.24, 8)
                w.box(px, py, PLAT_Z + 0.25, 0.55, 0.55, 0.25, prot)
                a = P(s, poff - cw / 2 + 0.4, 8.18); b = P(s, poff + cw / 2 - 0.4, 8.18)
                w.steel_dark(); w.beam(a, b, 0.22, 0.34)
                if not lod:
                    for sy in (-1, 1):   # diagonal braces column -> eaves
                        w.beam((px, py, 6.4), P(s, poff + sy * (cw / 2 - 1.2), 8.05), 0.09, 0.09)
                    if int(s) % 42 < 15:   # hanging platform sign
                        sx2, sy2 = P(s, poff + pw / 2 - 0.8, 0)[:2]
                        w.col(0.015, 0.025, 0.05, 0.5); w.box(sx2, sy2, 6.55, 1.35, 0.08, 0.42, prot)
                        w.col(0.58, 0.57, 0.54, 0.3); panel(w, sx2 - pn[0] * 0.05, sy2 - pn[1] * 0.05, 6.55, 1.15, 0.13, prot, -1)
                s += 28.0 if lod else 14.0
        # ---- station wing in the gap between west and centre tracks, with Sala Blu at the
        # concourse end: cream stone walls, rusty roof with skylights/AC, window bands,
        # blue Sala Blu sign band + entrance canopy facing the open west platforms
        def wing(s0, s1, o0, o1, top_z, sala=False):
            oc = (o0 + o1) / 2; hw2 = (o1 - o0) / 2
            s = float(s0)
            while s < s1:
                sm = min(s + 26, s1); mid = (s + sm) / 2
                (px, py), pt, pn, prot = frame(mid, oc)
                w.mat(ISTRIAN_WORN, 0.88, 0.84, 0.76)
                w.box(px, py, (1.6 + top_z) / 2, (sm - s) / 2 + 0.05, hw2, (top_z - 1.6) / 2, prot)
                w.col(0.16, 0.15, 0.14, 0.05)   # plinth
                w.box(px, py, 2.25, (sm - s) / 2 + 0.08, hw2 + 0.06, 0.65, prot)
                w.col(0.145, 0.075, 0.045, 0.05)   # rusty roof slab + parapet
                w.box(px, py, top_z + 0.22, (sm - s) / 2 + 0.25, hw2 + 0.25, 0.22, prot)
                for sy in (-1, 1):
                    gx, gy = px + pn[0] * sy * (hw2 + 0.03), py + pn[1] * sy * (hw2 + 0.03)
                    w.glass(); panel(w, gx, gy, top_z - 1.55, (sm - s) / 2 - 1.2, 0.62, prot, sy)
                    if not lod:
                        w.glass(); panel(w, gx, gy, top_z - 4.1, (sm - s) / 2 - 1.2, 0.55, prot, sy)
                        w.col(0.50, 0.47, 0.41, 0.2)
                        dx = -(sm - s) / 2 + 2.0
                        while dx < (sm - s) / 2 - 1.0:   # stone piers between windows
                            panel(w, gx + pt[0] * dx, gy + pt[1] * dx, top_z - 1.55, 0.42, 0.64, prot, sy)
                            dx += 3.4
                if not lod:
                    w.col(0.14, 0.19, 0.24, 0.6)   # skylight strip
                    w.box(px, py, top_z + 0.52, (sm - s) / 2 - 3.0, 1.1, 0.10, prot)
                    w.col(0.26, 0.27, 0.26, 0.3)   # roof AC units
                    for dx in (-7.0, 5.0):
                        w.box(px + pt[0] * dx + pn[0] * 3.4, py + pt[1] * dx + pn[1] * 3.4,
                              top_z + 0.85, 1.5, 1.1, 0.45, prot)
                s = sm
            if sala:
                # Sala Blu: blue sign bands both faces, entrance canopy + glass doors west
                for sy, oo in ((-1, o0 - 0.06), (1, o1 + 0.06)):
                    (px, py), pt, pn, prot = frame(433, oo)
                    w.col(0.015, 0.075, 0.30, 0.45)
                    panel(w, px, py, top_z - 2.95, 22.0, 0.62, prot, sy)
                    w.col(0.45, 0.48, 0.52, 0.3)   # sign lettering blocks
                    dx = -19.0
                    while dx < 19.0:
                        panel(w, px + pt[0] * dx, py + pt[1] * dx, top_z - 2.95, 0.45, 0.26, prot, sy)
                        dx += 2.6 if int(dx) % 3 else 4.2
                (px, py), pt, pn, prot = frame(433, o0 - 1.9)
                w.col(0.05, 0.09, 0.16, 0.5); w.box(px, py, 6.05, 13.0, 1.95, 0.14, prot)  # entrance canopy
                w.steel()
                for dx in (-11.5, -4.0, 4.0, 11.5):
                    cx2, cy2 = px + pt[0] * dx - pn[0] * 1.55, py + pt[1] * dx - pn[1] * 1.55
                    w.cyl(cx2, cy2, PLAT_Z, 6.0, 0.09, 6)
                w.glass()
                gx, gy = frame(433, o0 - 0.05)[0]
                panel(w, gx, gy, 4.35, 11.0, 1.45, prot, -1)   # glazed entrance
        wing(310, 342, -38.5, -30.5, 7.6)          # lower annex in the throat gap
        wing(342, 458, -45.0, -30.5, 10.3, sala=True)
        # ---- concourse behind the buffers: paved slab at platform level, clipped out of
        # the station building footprint, departure board + clock + ticket gates
        s = 454.0
        while s < 478:
            off = -99.0
            while off < 79:
                o1 = min(79.0, off + 9.0)
                if s < end_s(off)-2:
                    off=o1
                    continue
                a, b = P(s, off, PLAT_Z), P(s + 5, off, PLAT_Z)
                c, d = P(s + 5, o1, PLAT_Z), P(s, o1, PLAT_Z)
                if min(VMAP.solid(a[0], a[1]), VMAP.solid(b[0], b[1]),
                       VMAP.solid(c[0], c[1]), VMAP.solid(d[0], d[1])) >= 0.5 and \
                   not any(VMAP.in_building(q[0], q[1]) for q in (a, b, c, d)):
                    w.col(0.36, 0.34, 0.30, 0.05); w.quad(a, b, c, d)
                    w.col(0.22, 0.21, 0.19, 0.05)
                    w.quad(b, a, (a[0], a[1], 2.02), (b[0], b[1], 2.02))
                off = o1
            s += 5.0
        if not lod:
            (px, py), pt, pn, prot = frame(463, 8)
            w.steel_dark()
            for dx in (-5.5, 5.5):
                w.cyl(px + pt[0] * dx, py + pt[1] * dx, PLAT_Z, PLAT_Z + 4.6, 0.14, 7)
            w.col(0.012, 0.018, 0.032, 0.6); w.box(px, py, PLAT_Z + 3.9, 6.4, 0.16, 0.95, prot)  # departures
            w.col(0.55, 0.42, 0.08, 0.4)
            for k in range(4):
                panel(w, px - pn[0] * 0.09, py - pn[1] * 0.09, PLAT_Z + 4.45 - k * 0.42, 5.6, 0.09, prot, -1)
            w.col(0.60, 0.60, 0.58, 0.3); w.cyl(px, py, PLAT_Z + 5.15, PLAT_Z + 5.45, 0.55, 12)  # clock drum
        # Passenger trains move in RailScene. Service roads retain their stock.
        # ---- catenary portals in the throat (sectional spans, legs clear of the roads)
        # + platform cantilevers on the open west islands + signal gantry
        for s in (112.0, 158.0, 204.0, 248.0):
            lo = off_at(ST_TRACKS[0], s) - 5.0; hi = off_at(ST_TRACKS[-1], s) + 5.5
            spans = [(lo, -14.0), (-14.0, 30.0), (30.0, hi)]
            for (o0, o1) in spans:
                if o1 - o0 < 12: continue
                for oo in (o0, o1):
                    (px, py), pt, pn, prot = frame(s, oo)
                    if VMAP.solid(px, py) < 0.5: continue
                    w.steel_dark(); w.cyl(px, py, 2.02, 9.15, 0.24, 7)
                a, b = P(s, o0, 9.15), P(s, o1, 9.15)
                w.steel_dark(); w.beam(a, b, 0.34, 0.42)
                if not lod:
                    a2, b2 = P(s, o0, 8.35), P(s, o1, 8.35)
                    w.beam(a2, b2, 0.16, 0.16)
                    oo = o0 + 6.0
                    while oo < o1 - 3:
                        w.beam(P(s, oo, 8.35), P(s, oo + 6.0, 9.15), 0.07, 0.07)
                        oo += 6.0
                    for off in ST_TRACKS:   # droppers to each road's contact wire
                        oo = off_at(off, s)
                        if o0 + 2 < oo < o1 - 2:
                            w.beam(P(s, oo, 8.35), P(s, oo, 7.60), 0.045, 0.045)
        if not lod:
            for (poff, pw, ps0, ps1, canopy) in ST_PLATFORMS:
                if canopy: continue
                s = ps0 + 42.0
                while s < ps1 - 12:
                    (px, py), pt, pn, prot = frame(s, poff)
                    w.steel_dark(); w.cyl(px, py, PLAT_Z, 8.9, 0.16, 7)
                    for sy in (-1, 1):
                        w.beam((px, py, 8.75), P(s, poff + sy * (pw / 2 + 2.9), 8.15), 0.09, 0.09)
                        w.beam(P(s, poff + sy * (pw / 2 + 2.9), 8.15), P(s, poff + sy * (pw / 2 + 2.9), 7.60), 0.05, 0.05)
                    s += 44.0
        # signal gantry across the centre roads + dwarf signals in the throat
        s = 232.0
        for oo in (-34.0, 38.0):
            (px, py), pt, pn, prot = frame(s, oo)
            w.steel_dark(); w.cyl(px, py, 2.02, 8.9, 0.22, 7)
        w.steel_dark(); w.beam(P(s, -34, 8.9), P(s, 38, 8.9), 0.4, 0.7)
        for off in (-22.1, -8.3, 9.3, 26.9):
            oo = off_at(off, s)
            (px, py), pt, pn, prot = frame(s, oo)
            w.col(0.03, 0.03, 0.035, 0.2); w.box(px, py, 7.9, 0.30, 0.30, 0.80, prot)
            w.col(0.05, 0.42, 0.12, 0.6); w.box(px - pt[0] * 0.32, py - pt[1] * 0.32, 8.18, 0.11, 0.11, 0.11, prot)
            w.col(0.45, 0.05, 0.04, 0.6); w.box(px - pt[0] * 0.32, py - pt[1] * 0.32, 7.68, 0.11, 0.11, 0.11, prot)
        if not lod:
            for (s, off) in [(186, -30), (214, 16), (262, -44), (262, 34), (300, -38), (330, 80)]:
                (px, py), pt, pn, prot = frame(s, off)
                if VMAP.solid(px, py) < 0.55 or VMAP.in_building(px, py): continue
                w.col(0.24, 0.26, 0.24, 0.3); w.box(px, py, 2.72, 1.5, 0.55, 0.70, prot)   # relay cabinets
            # cable troughing along both edges of the field + boundary fences
            for oo in (-100.5, 81.5):
                pts = [P(ss, oo, 0)[:2] for ss in range(270, 461, 18)]
                w.col(0.32, 0.31, 0.29, 0.05); w.strip(pts, 0, 0.55, 2.16, step=18.0)
            fence(w, [P(ss, -102, 0)[:2] for ss in range(285, 461, 22)], z=1.7, h=2.0)
            fence(w, [P(ss, 83, 0)[:2] for ss in range(300, 461, 22)], z=1.7, h=2.0)
        # catenary portals + wires over the main pair
        ss = 30.0
        while ss < mainL:
            pp, tt, nn = at_s(main, ss)
            catenary_portal(w, pp, tt, nn, 5.2, main_z(ss))
            ss += 52.0
        w.steel_dark()
        for off in (-2.7, 2.7):
            w.strip(offset(main, off), 0, 0.05, 0, zfn=lambda ss: main_z(ss) + 5.75, step=20.0)
        # Ferrovia fondamenta (station side, facing Tronchetto across the canal): the plain
        # striped slabs get a worked waterfront -- quay furniture, ACTV-style shelters and
        # lamps on the pavement in front of the station wings, all land/building validated
        quay_detail(w, [(-1482, 552), (-1452, 602), (-1428, 662), (-1408, 722), (-1392, 772)], water_side=-1)
        for (sx, sy, sr) in [(-1465, 540, 2.25), (-1405, 730, 2.25), (-1380, 770, 2.25)]:
            if VMAP.solid(sx, sy) > 0.55 and not VMAP.in_building(sx, sy):
                shelter(w, sx, sy, sr, length=11)
        for (lx, ly, lr) in [(-1478, 565, -0.9), (-1448, 622, -0.9), (-1422, 682, -0.9), (-1398, 742, -0.9)]:
            if VMAP.solid(lx, ly) > 0.55 and not VMAP.in_building(lx, ly):
                lamp_post(w, lx, ly, lr)
        ferrovia_b(w)
        w.write()

# ---------------------------------------------------------------- Ferrovia west wedge (Section B)
def _pitched(w, cx, cy, hx, hy, rot, eave_z, ridge_z, roof_col, gable_col=None):
    """pitched roof prism, ridge along local x; overhang 0.45"""
    c, s = math.cos(rot), math.sin(rot)
    def P(lx, ly, z): return (cx + lx * c - ly * s, cy + lx * s + ly * c, z)
    hx += 0.45; hy += 0.45
    w.col(*roof_col, gloss=0.18)
    w.quad(P(-hx, -hy, eave_z), P(hx, -hy, eave_z), P(hx, 0, ridge_z), P(-hx, 0, ridge_z))
    w.quad(P(hx, hy, eave_z), P(-hx, hy, eave_z), P(-hx, 0, ridge_z), P(hx, 0, ridge_z))
    w.col(*(gable_col or roof_col), gloss=0.05)
    w.tri(P(-hx, -hy, eave_z), P(-hx, 0, ridge_z), P(-hx, hy, eave_z))
    w.tri(P(hx, hy, eave_z), P(hx, 0, ridge_z), P(hx, -hy, eave_z))
    if not w.lod:  # ridge cap + tile/metal seams across the slopes
        w.col(roof_col[0] * 0.62, roof_col[1] * 0.62, roof_col[2] * 0.62, 0.2)
        w.box(cx, cy, ridge_z + 0.06, hx, 0.22, 0.07, rot)
        n = max(3, int(hx * 2 / 6))
        for k in range(n + 1):
            lx = -hx + 2 * hx * k / n
            for sy in (-1, 1):
                a = P(lx, sy * hy, eave_z + 0.03); b = P(lx, 0, ridge_z + 0.03)
                w.beam(a, b, 0.09, 0.05)

def _block(w, cx, cy, hx, hy, rot, h, wall, roof, ridge_h=2.6, windows=True):
    """red-tile DLF-style block: plaster/brick walls, pitched roof, punched windows, door"""
    c, s = math.cos(rot), math.sin(rot)
    def P(lx, ly): return (cx + lx * c - ly * s, cy + lx * s + ly * c)
    w.mat(PLASTER0, *wall); w.box(cx, cy, G + h / 2, hx, hy, h / 2, rot)
    w.col(0.14, 0.11, 0.09, 0.05); w.box(cx, cy, G + 0.35, hx + 0.12, hy + 0.12, 0.35, rot)  # plinth
    _pitched(w, cx, cy, hx, hy, rot, G + h, G + h + ridge_h, roof, wall)
    if windows and not w.lod:
        for sy in (-1, 1):
            n = max(2, int(hx * 2 / 4.2))
            for k in range(n):
                lx = -hx + (k + 0.5) * 2 * hx / n
                for fz in (G + h * 0.38, G + h * 0.74) if h > 5.2 else (G + h * 0.55,):
                    px, py = P(lx, sy * (hy + 0.04))
                    w.col(0.30, 0.28, 0.24, 0.1); w.box(px, py, fz, 0.62, 0.05, 0.85, rot)
                    w.glass(); w.box(px, py, fz, 0.50, 0.07, 0.72, rot)
                    w.col(0.10, 0.16, 0.12, 0.1)  # green shutters, DLF/railway housing read
                    for sx in (-1, 1):
                        qx, qy = P(lx + sx * 0.82, sy * (hy + 0.05))
                        w.box(qx, qy, fz, 0.26, 0.05, 0.78, rot)
        px, py = P(0, hy + 0.05)
        w.col(0.09, 0.06, 0.04, 0.1); w.box(px, py, G + 1.15, 0.65, 0.06, 1.15, rot)
        w.col(0.16, 0.05, 0.035, 0.15); w.box(px, py, G + 2.55, min(hx, 4.5), 0.55, 0.06, rot)  # bar awning

def _tree(w, x, y, r=2.6, h=5.2):
    # QA-246: lollipop blob on a thin trunk -> short thick forked trunk, wide
    # irregular olive crown of offset flattened clumps, slightly smaller overall
    if VMAP.solid(x, y) < 0.5 or VMAP.in_building(x, y): return
    h *= 0.88
    w.col(0.16, 0.12, 0.09, 0.0); w.cyl(x, y, G, G + h * 0.42, 0.30, 7)
    for dx, dy in ((0.9, 0.35), (-0.8, -0.45), (0.15, -0.95)):
        w.beam((x, y, G + h * 0.38), (x + dx * r * 0.55, y + dy * r * 0.55, G + h * 0.72), 0.20, 0.20)
    w.col(0.085, 0.135, 0.055, 0.0)
    w.box(x, y, G + h * 0.92, r * 1.08, r * 0.82, r * 0.34, w.rng.uniform(0, 3))
    w.col(0.105, 0.160, 0.068, 0.0)
    w.box(x + r * 0.72, y + r * 0.38, G + h * 0.78, r * 0.66, r * 0.52, r * 0.28, w.rng.uniform(0, 3))
    w.box(x - r * 0.70, y - r * 0.42, G + h * 0.84, r * 0.60, r * 0.50, r * 0.27, w.rng.uniform(0, 3))
    if not w.lod:
        w.col(0.075, 0.120, 0.050, 0.0)
        w.box(x + r * 0.25, y - r * 0.68, G + h * 0.74, r * 0.55, r * 0.46, r * 0.25, w.rng.uniform(0, 3))
        w.box(x - r * 0.30, y + r * 0.62, G + h * 1.0, r * 0.52, r * 0.44, r * 0.24, w.rng.uniform(0, 3))

def ferrovia_b(w):
    """Section B hand detail (Bhoom satellite 2026-12-17, cc/8d): HZ Goggles green pitched-roof
    shed, DLF red-tile courtyard complex + bocce, east-quay parking, Rio de la Torate moored
    workboats, Forte della stazione south bank, rail-throat west yard edge. Footprints are the
    OSM buildings in venice.map; generic copies are suppressed by landmarks.txt z_west_hz/dlf.
    Note: Ponte Valeria Solesin itself is the 2017 steel pedestrian arch over Rio della Crea
    EAST of Santa Lucia (San Giobbe campus link); the Google label in Bhoom's cc screenshot sits
    on the rail causeway here, so no footbridge is invented in this wedge -- the Rio crossing
    detail is the rail abutment/quay furniture + moorings below."""
    TILE = (0.128, 0.044, 0.027); TILE2 = (0.112, 0.039, 0.024)
    # ---- HZ Goggles shed: 35 x 91 m, three longitudinal olive pitched bays (satellite: green
    # multi-ridge roof, brown annex bay at the north end, big doors to the east quay road)
    sx, sy, shx, shy, wall_h = -1751.5, 945.0, 17.5, 45.0, 7.4
    w.mat(BRICK0, 0.52, 0.44, 0.38); w.box(sx, sy, G + wall_h / 2, shx, shy, wall_h / 2, 0)
    w.col(0.13, 0.11, 0.09, 0.05); w.box(sx, sy, G + 0.4, shx + 0.15, shy + 0.15, 0.4, 0)
    bay_w = shx * 2 / 3
    for b in range(3):
        bx = sx - shx + bay_w * (b + 0.5)
        olive = (0.072, 0.092, 0.042) if b % 2 == 0 else (0.060, 0.080, 0.037)
        _pitched(w, bx, sy, shy, bay_w / 2, math.pi / 2, G + wall_h, G + wall_h + 2.7, olive,
                 (0.30, 0.24, 0.19))
        if not w.lod:  # skylight strip down each bay, as the pale line in the satellite
            w.col(0.19, 0.21, 0.17, 0.55); w.box(bx - bay_w * 0.22, sy, G + wall_h + 1.55, 0.55, shy - 3, 0.05, 0)
    # brown-roof annex bay across the north end (satellite top of the shed)
    _pitched(w, sx - 4, sy + shy - 6.5, 13.5, 6.5, 0, G + wall_h + 0.15, G + wall_h + 2.5,
             (0.150, 0.068, 0.045), (0.30, 0.24, 0.19))
    if not w.lod:
        for side in (-1, 1):  # pilasters + high window band + sliding doors, both long faces
            fx = sx + side * (shx + 0.06)
            for k in range(11):
                yy = sy - shy + 4.5 + k * 8.6
                w.mat(BRICK0, 0.42, 0.35, 0.30); w.box(fx, yy, G + wall_h / 2, 0.16, 0.55, wall_h / 2, 0)
                if k < 10:
                    w.glass(); w.box(fx, yy + 4.3, G + 5.9, 0.06, 3.1, 0.75, 0)
                    w.col(0.20, 0.22, 0.20, 0.35); w.box(fx, yy + 4.3, G + 2.2, 0.07, 2.6, 2.2, 0)  # sliding door
                    w.col(0.10, 0.11, 0.10, 0.3)
                    for dz in (1.1, 2.2, 3.3): w.box(fx + side * 0.03, yy + 4.3, G + dz, 0.05, 2.6, 0.05, 0)
        for sy2 in (-1, 1):  # gable-end doors + vents
            fy = sy + sy2 * (shy + 0.06)
            for dx in (-10, 0, 10):
                w.col(0.20, 0.22, 0.20, 0.35); w.box(sx + dx, fy, G + 2.4, 3.0, 0.07, 2.4, 0)
                w.glass(); w.box(sx + dx, fy, G + 6.2, 1.6, 0.06, 0.7, 0)
    # narrow east annex (OSM -1732,950): red-tile cap so it stops reading as a slab
    _block(w, -1732, 950, 3.6, 15.5, math.pi / 2, 4.6, (0.55, 0.47, 0.38), TILE2, ridge_h=1.7)
    # ---- DLF red-tile complex west of the shed (Bar Bocciofila DLF): courtyard blocks
    _block(w, -1789, 955, 19, 10.5, math.radians(-38), 6.4, (0.58, 0.46, 0.34), TILE, ridge_h=3.0)
    _block(w, -1809, 996, 10.5, 13, math.radians(6), 5.6, (0.54, 0.43, 0.33), TILE2, ridge_h=2.6)
    _block(w, -1802, 1017, 16, 7.5, math.radians(-4), 5.2, (0.56, 0.45, 0.35), TILE, ridge_h=2.4)
    _block(w, -1781, 1037, 12, 9, math.radians(-42), 5.4, (0.52, 0.42, 0.32), TILE2, ridge_h=2.5)
    _block(w, -1830, 978, 8.5, 4.5, math.radians(-8), 4.2, (0.50, 0.41, 0.32), TILE, ridge_h=1.9)
    _block(w, -1696, 883, 7, 5, math.radians(-38), 4.4, (0.55, 0.45, 0.34), TILE2, ridge_h=2.0)  # south hut
    # courtyard: bocce court (pale gravel lane + timber edging + end boards), tables, trees
    if VMAP.solid(-1776, 928) > 0.5:
        w.col(0.34, 0.29, 0.21, 0.0); w.box(-1776, 928, G + 0.06, 2.1, 13.5, 0.06, 0)
        w.col(0.16, 0.12, 0.08, 0.1)
        for dx in (-2.25, 2.25): w.box(-1776 + dx, 928, G + 0.22, 0.14, 13.5, 0.22, 0)
        for dy in (-13.6, 13.6): w.box(-1776, 928 + dy, G + 0.35, 2.3, 0.16, 0.35, 0)
    for (tx, ty, tr) in [(-1774, 962, 3.2), (-1798, 932, 2.6), (-1722, 978, 3.4), (-1724, 918, 2.4),
                         (-1816, 1028, 2.8), (-1762, 892, 2.5), (-1708, 872, 2.7)]:
        _tree(w, tx, ty, tr)
    if not w.lod:  # bar terrace: umbrellas + tables in the courtyard
        for (ux, uy) in [(-1782, 945), (-1778, 938), (-1786, 952)]:
            if VMAP.solid(ux, uy) < 0.5: continue
            w.steel_dark(); w.cyl(ux, uy, G, G + 2.5, 0.05, 6)
            w.col(0.40, 0.38, 0.34, 0.15); w.box(ux, uy, G + 2.55, 1.7, 1.7, 0.09, 0.4)
            w.white(); w.cyl(ux, uy, G, G + 0.75, 0.45, 8)
    # ---- parking: east quay row along the shed, DLF courtyard rows, south lot (satellite density)
    if not w.lod: parking_bays(w, -1723, 945, math.pi / 2, 1, 30)
    car_rows(w, -1723, 945, math.pi / 2, 1, 30, fill=0.92, vans=0.10)
    car_rows(w, -1777, 972, math.pi / 2, 2, 9, fill=0.88)
    car_rows(w, -1800, 902, 0.0, 2, 12, fill=0.85, vans=0.12)
    car_rows(w, -1718, 896, 0.0, 1, 10, fill=0.85)
    # ---- Rio de la Torate: moored workboats/barges in the south channel + north inlet,
    # timber jetties and piles (satellite: clustered workboats along both banks)
    # round5: boats at (-1822,874)/(-1788,869) REMOVED -- they sat mid-channel
    # under/between the Cannaregio bridges as floating slabs (QA4 A1)
    for (bx, by, br, sc) in [(-1752, 874, 0.10, 1.25),
                             (-1716, 878, -0.08, 1.0), (-1686, 884, 0.35, 0.9),
                             (-1888, 1006, 1.25, 1.1), (-1898, 1046, 1.35, 1.2), (-1878, 1076, 1.15, 1.0),
                             (-1906, 976, 1.05, 0.95)]:
        if VMAP.solid(bx, by) < 0.35:
            moored_boat(w, bx, by, br, w.rng.choice([(0.20, 0.22, 0.24), (0.16, 0.10, 0.07),
                                                     (0.10, 0.16, 0.14), (0.30, 0.28, 0.25)]), scale=sc)
    for jx in (-1805, -1768, -1732, -1698):  # short timber jetties off the north bank
        if VMAP.solid(jx, 888) > 0.5 and VMAP.solid(jx, 878) < 0.4:
            w.mat(PLANKS, 0.42, 0.36, 0.29); w.box(jx, 881, 0.85, 0.9, 4.2, 0.14, 0)
            w.col(0.08, 0.065, 0.05, 0.1)
            for dy in (-3.6, 0.0, 3.6):
                for dx in (-0.8, 0.8): w.cyl(jx + dx, 881 + dy, -1.6, 1.15, 0.13, 7)
    quay_detail(w, [(-1846, 892), (-1790, 890), (-1730, 892), (-1680, 898)], water_side=1)
    # ---- Forte della stazione south bank: low brick rampart wall, grass cap, trees, lamps
    for k in range(18):
        fx = -1848 + k * 10.0; fy = 850 + 14 * math.sin(k / 17 * math.pi * 0.7)
        if VMAP.solid(fx, fy) < 0.82 or VMAP.solid(fx, fy - 7) > 0.45: continue
        w.mat(BRICK0, 0.46, 0.38, 0.32); w.box(fx, fy, G + 0.55, 5.1, 1.15, 0.85, 0.12)
        w.col(0.075, 0.125, 0.050, 0.0); w.box(fx, fy, G + 1.45, 5.1, 1.45, 0.12, 0.12)
        w.col(0.085, 0.11, 0.085, 0.1); w.box(fx, fy - 1.25, 0.05, 5.1, 0.16, 0.45, 0.12)  # algae waterline
    for (tx, ty) in [(-1836, 856), (-1796, 862), (-1756, 866), (-1716, 870), (-1682, 876)]:
        _tree(w, tx, ty, 2.9, 5.8)
    # ---- rail-throat west yard edge: fence, gravel apron, sleeper/rail stacks, cabinets, crates
    fence(w, [(-1773, 896), (-1773, 994)], z=G, h=2.1)
    fence(w, [(-1842, 930), (-1832, 1000), (-1812, 1052)], z=G, h=2.1)
    if not w.lod:
        for k in range(9):  # stacked sleepers + spare rails in the yard west of the shed
            x, y = -1780 + (k % 3) * 3.2, 1002 + (k // 3) * 4.0
            if VMAP.solid(x, y) < 0.55 or VMAP.in_building(x, y): continue
            w.col(0.10, 0.08, 0.06, 0.05)
            for lv in range(4): w.box(x, y, G + 0.18 + lv * 0.24, 1.25, 0.16, 0.11, 0.08 * lv)
        for k in range(4):
            x, y = -1768, 1006 + k * 1.1
            if VMAP.solid(x, y) > 0.55:
                w.col(0.42, 0.44, 0.46, 0.8); w.box(x, y, G + 0.22, 6.0, 0.09, 0.14, 0.05)
        for (cx2, cy2) in [(-1778, 906), (-1840, 962), (-1720, 1002)]:
            if VMAP.solid(cx2, cy2) > 0.55 and not VMAP.in_building(cx2, cy2):
                w.col(0.22, 0.24, 0.22, 0.3); w.box(cx2, cy2, G + 0.65, 1.3, 0.5, 0.65, 0.3)
        for k in range(10):
            x, y = -1726 + w.rng.uniform(-3, 3), 902 + w.rng.uniform(-4, 4)
            if VMAP.solid(x, y) < 0.55 or VMAP.in_building(x, y): continue
            w.mat(PLANKS, 0.48, 0.42, 0.35); w.box(x, y, G + 0.5, 0.65, 0.65, 0.5, w.rng.uniform(0, 3))
    for (lx, ly, lr) in [(-1720, 910, -1.57), (-1720, 950, -1.57), (-1720, 990, -1.57),
                         (-1780, 895, 3.14), (-1830, 895, 3.14)]:
        if VMAP.solid(lx, ly) > 0.55 and not VMAP.in_building(lx, ly): lamp_post(w, lx, ly, lr)

# ---------------------------------------------------------------- cruise / port aprons
def cruise():
    name, origin = 'west_cruise', (-2150, 380)
    for lod in (False, True):
        w = W(name, origin, lod)
        # Marittima road bridge (replaces the girder slabs at -1911,420)
        bridge = [(-1914, 478), (-1912, 425), (-1910, 372)]
        zfn = lambda s: 3.4 + 1.1 * math.sin(math.pi * min(1.0, s / plen(bridge)))
        w.deck(bridge, 12.5, 0, 1.4, zfn=zfn, step=12.0)
        w.white()
        for off in (-5.5, 5.5): w.strip(bridge, off, 0.16, 0, zfn=lambda s: zfn(s) + 0.03, step=12.0)
        w.dashes(bridge, 0, 0, zfn=lambda s: zfn(s) + 0.03)
        for off in (-6.0, 6.0): w.guardrail(bridge, off, 0, zfn=zfn)
        for s in (30, 62):
            p, t, n = at_s(bridge, s)
            w.pier_pair(p, t, n, 4.2, zfn(s) - 1.4, r=1.05, block=not lod, clearance=zfn(s) - 1.4)
        for s in (3, plen(bridge) - 3):
            p, t, n = at_s(bridge, s)
            w.abutment(p, t, n, 6.55, zfn(s) - 1.25)
        # cruise parking at satellite density (Terminal 117/123/Costa), aligned coaches
        if not lod:
            parking_bays(w, -2305, 380, math.radians(56), 4, 40)
            parking_bays(w, -2380, 220, math.radians(56), 4, 32)
            parking_bays(w, -2185, 605, math.radians(56), 4, 32)
        car_rows(w, -2305, 380, math.radians(56), 4, 40, fill=0.95)
        car_rows(w, -2380, 220, math.radians(56), 4, 32, fill=0.95)
        car_rows(w, -2185, 605, math.radians(56), 4, 32, fill=0.94)
        car_rows(w, -2065, 330, math.radians(56), 3, 26, fill=0.92)
        for r in range(2):
            for k in range(6):
                x, y = -2255 + k * 7.5 - r * 11.0, 462 + k * 11.0 + r * 7.5
                if VMAP.solid(x, y) > 0.55 and not VMAP.in_building(x, y):
                    if lod and (r * 6 + k) % 5 == 4: continue
                    coach(w, x, y, math.radians(146))
        for k in range(3):
            x, y = -2195 + k * 13, 575 + k * 19
            if VMAP.solid(x, y) > 0.55 and not VMAP.in_building(x, y): shelter(w, x, y, math.radians(56), length=10)
        # container stack yards on the port aprons only: no crane/fence/container line
        # crossing the cruise basin or the parking rows (QA round 1, Bhoom zoom)
        cruise_avoid = [(-2305, 380, math.radians(56), 58, 18), (-2380, 220, math.radians(56), 48, 18),
                        (-2185, 605, math.radians(56), 48, 18), (-2065, 330, math.radians(56), 40, 16),
                        (-2230, 494, math.radians(56), 42, 15)]
        container_stack(w, -2520, 120, math.radians(56), 5, 11, avoid=cruise_avoid)
        container_stack(w, -2465, 268, math.radians(56), 4, 10, avoid=cruise_avoid)
        container_stack(w, -2115, 640, math.radians(56), 4, 8, avoid=cruise_avoid)
        container_stack(w, -2500, 430, math.radians(56), 4, 9, avoid=cruise_avoid)
        container_stack(w, -2560, 200, math.radians(56), 3, 8, avoid=cruise_avoid)
        # QA4 portal cranes on the basin quay, booms over the water (legs land-validated);
        # crane() existed but was never placed, so the aprons read empty from the air
        for (cx0, cy0) in ((-2420, 400), (-2280, 600), (-2150, 700)):
            crot = math.radians(-34)
            legs_ok = True
            for sx in (-9, 9):
                for sy in (-7, 7):
                    lx = cx0 + sx * math.cos(crot) - sy * math.sin(crot)
                    ly = cy0 + sx * math.sin(crot) + sy * math.cos(crot)
                    if VMAP.solid(lx, ly) < 0.55 or VMAP.in_building(lx, ly): legs_ok = False
            if legs_ok: crane(w, cx0, cy0, crot)
        # lorry rows waiting at the terminal gates + apron fences and extra masts
        for r in range(2):
            for k in range(5):
                x, y = -2060 + k * 10.5 - r * 13.0, 545 + k * 15.5 + r * 9.0
                if VMAP.solid(x, y) > 0.55 and not VMAP.in_building(x, y):
                    if lod and (r * 5 + k) % 4 == 3: continue
                    truck(w, x, y, math.radians(56))
        fence(w, [(-2440, 330), (-2340, 480), (-2240, 625), (-2150, 740)], h=2.6)
        fence(w, [(-2560, 90), (-2470, 230), (-2380, 370)], h=2.6)
        for (mx, my) in [(-2420, 400), (-2280, 600), (-2150, 700), (-2050, 620), (-1980, 520), (-2520, 120)]:
            if VMAP.solid(mx + 14, my - 10) > 0.55 and not VMAP.in_building(mx + 14, my - 10):
                mast(w, mx + 14, my - 10, h=21)
        # round 4 (QA3 B1): the old quay polyline ran 16-28 m offshore on the
        # south half and deep inland on the north half, so dressing landed
        # set back / dropped and the boat-visible edge stayed bare. This line
        # follows the real water edge traced from the land mask (west shore of
        # the Marittima basin, turning along the north shore); water is west
        # (+n heading north), so water_side=+1 and inland is east.
        quay_line = [(-2262, 98), (-2212, 178), (-2172, 258), (-2138, 338),
                     (-2118, 398), (-2088, 448), (-2098, 492), (-2152, 538), (-2228, 568)]
        quay_detail(w, quay_line, water_side=1)
        # portal cranes straddling the edge dressing (legs inland ~2 and ~16 m,
        # boom over the water), placed wherever the legs validate, spaced out
        last_crane = -999.0; cranes = 0; cs = 40.0
        while cs < plen(quay_line) - 30 and cranes < 4:
            p, t, n = at_s(quay_line, cs)
            ix, iy = -n[0], -n[1]                      # inland (east)
            crot = math.atan2(ix, -iy)                 # local +y (boom) -> water (-inland)
            if cs - last_crane > 130:
                for coff in (7.5, 9.0, 10.5, 6.5):
                    cx0, cy0 = p[0] + ix * coff, p[1] + iy * coff
                    legs_ok = True
                    for sx in (-9, 9):
                        for sy in (-7, 7):
                            lx = cx0 + sx * math.cos(crot) - sy * math.sin(crot)
                            ly = cy0 + sx * math.sin(crot) + sy * math.cos(crot)
                            if VMAP.solid(lx, ly) < 0.55 or VMAP.in_building(lx, ly): legs_ok = False
                    if legs_ok:
                        crane(w, cx0, cy0, crot); last_crane = cs; cranes += 1; break
            cs += 12.0
        # continuous dressing along the whole boat-visible edge (round 4)
        apron_dressing(w, quay_line, water_side=1, cranes=True,
                       kinds=('container', 'crates', 'truck', 'container', 'barriers', 'truck'))
        quay_detail(w, [(-2055, 635), (-1985, 525), (-1955, 445)], water_side=1)
        apron_dressing(w, [(-2055, 635), (-1985, 525), (-1955, 445)], water_side=1, cranes=True,
                       kinds=('container', 'truck', 'crates', 'barriers', 'container'))  # round5: was spacing=34 sparse north stretch
        # QA3 fill the empty cruise aprons
        if not lod:
            parking_bays(w, -2350, 655, math.radians(56), 4, 30)
            parking_bays(w, -1995, 470, math.radians(56), 3, 22)
        car_rows(w, -2350, 655, math.radians(56), 4, 30, fill=0.94)
        car_rows(w, -1995, 470, math.radians(56), 3, 22, fill=0.93)
        car_rows(w, -2240, 285, math.radians(56), 3, 26, fill=0.95)
        car_rows(w, -2430, 520, math.radians(56), 3, 24, fill=0.94)
        # QA4 east aprons stood empty: validated row blocks (land-probed centres)
        if not lod:
            parking_bays(w, -2050, 620, math.radians(56), 4, 26)
            parking_bays(w, -1980, 520, math.radians(56), 4, 24)
        car_rows(w, -2050, 620, math.radians(56), 4, 26, fill=0.95)
        car_rows(w, -1980, 520, math.radians(56), 4, 24, fill=0.95)
        for (mx, my) in [(-2285, 360), (-2205, 520), (-2360, 235), (-2135, 635), (-2405, 145),
                         (-2335, 455), (-2160, 420), (-2420, 330), (-2260, 585)]:
            if VMAP.solid(mx, my) > 0.55 and not VMAP.in_building(mx, my): mast(w, mx, my, h=20)
        # stacked pallets / crates / barriers near the terminal doors
        if not lod:
            for k in range(14):
                x, y = -2265 + w.rng.uniform(-18, 18), 455 + w.rng.uniform(-28, 28)
                if VMAP.solid(x, y) < 0.55 or VMAP.in_building(x, y): continue
                w.mat(PLANKS, 0.55, 0.48, 0.40); w.box(x, y, G + 0.55, 0.7, 0.7, 0.55, w.rng.uniform(0, 3))
            for k in range(14):
                x, y = -2282 + k * 6.0, 404 + k * 9.0
                if VMAP.solid(x, y) < 0.55: continue
                w.col(0.42, 0.16, 0.025, 0.3); w.box(x, y, G + 0.5, 1.1, 0.28, 0.5, math.radians(56))
                w.white(); w.box(x, y, G + 0.78, 1.12, 0.30, 0.12, math.radians(56))
        w.write()
    deck_segments([(-1914, 478), (-1912, 425), (-1910, 372)], 12.5, 0, 1.4,
                  zfn=lambda s: 3.4 + 1.1 * math.sin(math.pi * min(1.0, s / 106.0)))

# ---------------------------------------------------------------- main
CHUNKS = [
    ('west_liberta_0', (-1920, 1060), 0, 470),
    ('west_liberta_1', (-2220, 1330), 470, 950),
    ('west_liberta_2', (-2580, 1630), 950, 1450),
    ('west_liberta_3', (-2980, 1960), 1450, 2000),
    ('west_liberta_4', (-3450, 2330), 2000, 2650),
    ('west_liberta_5', (-4000, 2780), 2650, 3400),
    ('west_liberta_6', (-4450, 3200), 3400, 3900),
]
def main():
    for name, origin, s0, s1 in CHUNKS:
        liberta_chunk(name, origin, s0, min(s1, ROAD_L))
        # a train on the causeway in chunk 1
    tronchetto(); ple_roma(); rail_throat(); cruise()
    # train on the causeway rail deck (baked into liberta_1 detailed+lod by re-opening is complex;
    # instead it rides in the throat chunk's sibling call below)
    with open(os.path.join(LM, 'west_blocks.txt'), 'w') as f:
        f.write('# boat collision boxes for the west hero structures (tools/procedural/west_hero.py)\n')
        f.write('# x  y  rotDeg  halfLen  halfWidth  clearanceUnderDeck\n')
        for b in BLOCKS: f.write('%.1f %.1f %.1f %.2f %.2f %.2f\n' % b)
    with open(os.path.join(LM, 'west_decks.txt'), 'w') as f:
        f.write('# camera deck segments for the west hero structures (tools/procedural/west_hero.py)\n')
        f.write('# x  y  rotDeg  halfLen  halfWidth  undersideZ  topZ\n')
        for d in DECKS: f.write('%.1f %.1f %.1f %.2f %.2f %.2f %.2f\n' % d)
    tot = 0
    for path in sorted(STATS):
        print('%-58s %7d verts  %6.0f KB' % (os.path.relpath(path, ROOT), STATS[path], os.path.getsize(path) / 1024))
        if '_lod' not in path: tot += STATS[path]
    print('detailed total %d verts in %d chunks; %d collision boxes; %d camera deck segments' % (tot, len(STATS) // 2, len(BLOCKS), len(DECKS)))

if __name__ == '__main__':
    main()
