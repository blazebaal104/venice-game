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
            if VMAP.solid(x, y) < 0.3:   # timber fender dolphin outboard: reads from boat level + aerial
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
        self.concrete(); self.box(p[0], p[1], (ztop + zb) / 2, 2.2, half_w, (ztop - zb) / 2, rot)
        self.col(0.085, 0.11, 0.085, 0.1)
        self.box(p[0], p[1], 0.05, 2.32, half_w + 0.12, 0.45, rot)   # waterline algae band
        self.col(0.40, 0.40, 0.38, 0.05)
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
CAR_COLOURS = ([(0.40,0.40,0.39)] * 4 + [(0.27,0.28,0.29)] * 4 + [(0.16,0.17,0.18)] * 3 +
               [(0.030,0.032,0.038)] * 3 + [(0.085,0.09,0.10)] * 2 +
               [(0.105,0.038,0.035), (0.038,0.055,0.090), (0.042,0.072,0.082), (0.105,0.068,0.038),
                (0.050,0.078,0.052), (0.068,0.052,0.075), (0.135,0.102,0.045), (0.058,0.085,0.115)])
def car(w, x, y, rot, z=G, colour=None, van=False):
    c = colour or w.rng.choice(CAR_COLOURS)
    L, Wd = (5.0, 2.0) if van else (4.3, 1.82)
    if not w.lod:
        w.col(0.018, 0.018, 0.018, 0.0); w.box(x, y, z + 0.05, L / 2 + 0.06, Wd / 2 + 0.05, 0.05, rot)  # contact shadow
    w.col(*c, gloss=0.55)
    w.box(x, y, z + 0.48, L / 2, Wd / 2, 0.30, rot)                       # body
    if van:
        w.box(x - math.cos(rot) * 0.5, y - math.sin(rot) * 0.5, z + 1.05, L * 0.36, Wd * 0.49, 0.55, rot)
        w.glass(); w.box(x + math.cos(rot) * L * 0.34, y + math.sin(rot) * L * 0.34, z + 1.02, 0.35, Wd * 0.44, 0.34, rot)
    else:
        w.glass(); w.box(x - math.cos(rot) * 0.18, y - math.sin(rot) * 0.18, z + 0.98, L * 0.27, Wd * 0.44, 0.26, rot)  # glasshouse
        if not w.lod:   # roof panel; in Semplice the dark glasshouse top itself reads as the cabin
            w.col(*c, gloss=0.55); w.box(x - math.cos(rot) * 0.22, y - math.sin(rot) * 0.22, z + 1.26, L * 0.24, Wd * 0.42, 0.045, rot)
    if not w.lod:
        w.col(0.015, 0.015, 0.017, 0.1)
        for sy in (-1, 1):  # wheel/trim strips (one box a side: denser rows, same vertex budget)
            wx = x - math.sin(rot) * sy * Wd * 0.50; wy = y + math.cos(rot) * sy * Wd * 0.50
            w.box(wx, wy, z + 0.28, L * 0.38, 0.07, 0.28, rot)

def coach(w, x, y, rot, z=G, colour=None):
    c = colour or w.rng.choice([(0.040,0.065,0.115),(0.40,0.40,0.39),(0.035,0.085,0.072),(0.115,0.045,0.040),(0.055,0.058,0.068),(0.14,0.095,0.045),(0.42,0.42,0.41)])  # QA4 muted coach liveries
    L, Wd, H = 12.0, 2.55, 3.1
    w.col(*c, gloss=0.6); w.box(x, y, z + H / 2 + 0.25, L / 2, Wd / 2, H / 2, rot)
    w.glass()
    for sy in (-1, 1):
        gx = x - math.sin(rot) * sy * (Wd / 2 + 0.02); gy = y + math.cos(rot) * sy * (Wd / 2 + 0.02)
        w.box(gx, gy, z + 2.35, L * 0.44, 0.03, 0.55, rot)
    w.box(x + math.cos(rot) * (L / 2 + 0.02), y + math.sin(rot) * (L / 2 + 0.02), z + 2.15, 0.03, Wd * 0.44, 0.75, rot)
    w.col(0.42, 0.42, 0.40, 0.3); w.box(x, y, z + H + 0.30, L * 0.46, Wd * 0.46, 0.07, rot)  # roof / AC pod, weathered not white
    w.col(0.030, 0.030, 0.032, 0.2); w.box(x, y, z + 0.42, L * 0.49, Wd * 0.51, 0.30, rot)      # dark skirt / wheel-arch band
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

CONT_COLOURS = [(0.075,0.052,0.042),(0.040,0.055,0.075),(0.045,0.070,0.055),(0.085,0.070,0.052),(0.095,0.10,0.105),(0.070,0.062,0.055),(0.055,0.060,0.068)]  # QA3 neutral weathered freight
def container(w, x, y, rot, z=G, colour=None, levels=1):
    c = colour or w.rng.choice(CONT_COLOURS)
    # contact shadow / grime plinth: the stack sits on the apron instead of floating over it
    w.col(0.035, 0.035, 0.035, 0.0); w.box(x, y, z + 0.035, 6.35, 1.48, 0.035, rot)
    for lv in range(levels):
        cc = c if lv == 0 else w.rng.choice(CONT_COLOURS)
        cz = z + 1.3 + lv * 2.6
        w.col(*cc, gloss=0.12); w.box(x, y, cz, 6.05, 1.22, 1.3, rot)
        if not w.lod:
            w.col(cc[0] * 0.6, cc[1] * 0.6, cc[2] * 0.6, 0.1)
            for k in range(-5, 6, 3):  # QA5 rib trim: denser yards inside vertex budget
                for sy in (-1, 1):
                    rx = x + math.cos(rot) * k * 1.05 - math.sin(rot) * sy * 1.24
                    ry = y + math.sin(rot) * k * 1.05 + math.cos(rot) * sy * 1.24
                    w.box(rx, ry, cz, 0.09, 0.03, 1.22, rot)
            w.box(x, y, cz + 1.31, 6.0, 1.18, 0.035, rot)          # darker roof skin
            for sx in (-1, 1):                                       # end door frame + corner posts
                ex = x + math.cos(rot) * sx * 6.06; ey = y + math.sin(rot) * sx * 6.06
                w.box(ex, ey, cz, 0.04, 1.16, 1.24, rot)
                for sy in (-1, 1):
                    rx = x + math.cos(rot) * sx * 6.02 - math.sin(rot) * sy * 1.20
                    ry = y + math.sin(rot) * sx * 6.02 + math.cos(rot) * sy * 1.20
                    w.box(rx, ry, cz, 0.07, 0.07, 1.3, rot)

def crane(w, x, y, rot, z=G, colour=(0.125, 0.078, 0.042)):  # QA5 muted rust, not orange
    """portal harbour crane: 4 legs, top beam, boom over the water, cab, spreader"""
    c, s = math.cos(rot), math.sin(rot)
    def L2W(lx, ly): return (x + lx * c - ly * s, y + lx * s + ly * c)
    w.col(*colour, gloss=0.35)
    for sx in (-9, 9):
        for sy in (-7, 7):
            px, py = L2W(sx, sy); w.box(px, py, z + 11, 0.55, 0.55, 11, rot)
    for sy in (-7, 7):
        a = L2W(-9, sy); b = L2W(9, sy); w.beam((a[0], a[1], z + 22), (b[0], b[1], z + 22), 1.1, 1.6)
        a = L2W(-9, sy); b = L2W(9, sy); w.beam((a[0], a[1], z + 6), (b[0], b[1], z + 18), 0.35, 0.35)
    a = L2W(0, -7); b = L2W(0, 7); w.beam((a[0], a[1], z + 23), (b[0], b[1], z + 23), 1.4, 1.8)
    # boom reaching out (+local y) and backreach
    a = L2W(0, -12); b = L2W(0, 30); w.beam((a[0], a[1], z + 25.5), (b[0], b[1], z + 27.5), 1.0, 1.3)
    a = L2W(0, 0); b = L2W(0, 30); w.beam((a[0], a[1], z + 31), (b[0], b[1], z + 27.8), 0.22, 0.22)
    px, py = L2W(0, 0); w.box(px, py, z + 27.5, 0.5, 0.5, 3.5, rot)          # A-frame tower
    px, py = L2W(2.5, 10); w.glass(); w.box(px, py, z + 21.5, 1.1, 1.1, 1.1, rot)  # cab
    if not w.lod:
        px, py = L2W(0, 22); w.steel_dark(); w.box(px, py, z + 14, 3.0, 1.3, 0.5, rot)  # spreader
        w.beam((px, py, z + 14.5), (L2W(0, 22)[0], L2W(0, 22)[1], z + 27), 0.08, 0.08)

def mast(w, x, y, z=G, h=18.0, arms=4):
    w.steel_dark(); w.cyl(x, y, z, z + h, 0.16, 8)
    w.box(x, y, z + h, 1.6, 0.18, 0.18, 0.4)
    w.col(0.62, 0.60, 0.50, 0.5)
    for k in range(arms):
        dx = -1.35 + k * (2.7 / max(1, arms - 1))
        w.box(x + dx * math.cos(0.4), y + dx * math.sin(0.4), z + h - 0.22, 0.34, 0.22, 0.10, 0.4)

def lamp_post(w, x, y, rot, z=G, h=7.5):
    w.steel_dark(); w.cyl(x, y, z, z + h, 0.09, 6)
    ax, ay = x + math.cos(rot) * 1.6, y + math.sin(rot) * 1.6
    w.beam((x, y, z + h), (ax, ay, z + h + 0.25), 0.09, 0.09)
    w.col(0.62, 0.60, 0.50, 0.5); w.box(ax, ay, z + h + 0.18, 0.42, 0.16, 0.08, rot)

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
        if not w.lod:  # diagonal mesh hint between posts
            w.beam((a[0], a[1], z + 0.3), (b[0], b[1], z + h - 0.1), 0.03, 0.03)
    w.steel_dark()
    for a, b in kept: w.cyl(a[0], a[1], z - 0.85, z + h + 0.15, 0.05, 5)  # posts sunk to ground


def shelter(w, x, y, rot, z=G, length=9.0):
    c, s = math.cos(rot), math.sin(rot)
    w.steel_dark()
    for sx in (-length / 2 + 0.4, 0, length / 2 - 0.4):
        px, py = x + sx * c, y + sx * s; w.cyl(px, py, z, z + 2.55, 0.06, 6)
    w.col(0.34, 0.36, 0.38, 0.5); w.box(x, y, z + 2.62, length / 2, 0.95, 0.07, rot)   # canopy
    w.glass(); w.box(x - (-s) * 0.8, y - c * 0.8, z + 1.25, length / 2 - 0.3, 0.03, 1.05, rot)  # back glass
    w.mat(PLANKS, 0.55, 0.50, 0.45); w.box(x, y, z + 0.55, length / 2 - 0.6, 0.28, 0.05, rot)     # bench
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
            w.steel_dark(); w.cyl(p[0], p[1], G, G + 0.72, 0.17, 8)                    # bollard
            w.box(p[0], p[1], G + 0.78, 0.30, 0.17, 0.10, rot)                        # bollard cap
        fx, fy = p[0] + n[0] * 1.15 * water_side, p[1] + n[1] * 1.15 * water_side
        if VMAP.solid(fx, fy) < 0.3:
            w.col(0.070, 0.055, 0.040, 0.1); w.cyl(fx, fy, -1.9, 1.75, 0.20, 7)       # fender pile, sunk
            w.col(0.10, 0.13, 0.10, 0.1); w.cyl(fx, fy, -0.30, 0.45, 0.22, 7)         # algae band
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
        s += 52.0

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

def moored_boat(w, x, y, rot, colour=(0.42, 0.42, 0.40), cabin=True, scale=1.0, mast_h=4.6):
    """small workboat / motoscafo moored along a quay: tapered hull, gunwale, cabin, mast"""
    c, s = math.cos(rot), math.sin(rot)
    def P(lx, ly, lz): return (x + (lx * c - ly * s) * scale, y + (lx * s + ly * c) * scale, lz * (0.75 + 0.25 * scale) - 0.28)  # hull sunk: was exactly on z=0
    w.col(*colour, gloss=0.45)
    # hull: stern box + tapered bow prism
    w.box(*P(-1.2, 0, 0.55)[:2], 0.55 * scale - 0.28, 3.4 * scale, 1.15 * scale, 0.55 * scale, rot)
    w.quad(P(2.2, -1.15, 0.05), P(2.2, 1.15, 0.05), P(4.6, 0, 0.35), P(4.6, 0, 0.35))
    w.quad(P(2.2, -1.15, 1.10), P(4.6, 0, 1.05), P(2.2, 1.15, 1.10), P(2.2, 0, 1.10))
    w.quad(P(2.2, -1.15, 0.05), P(4.6, 0, 0.35), P(4.6, 0, 1.05), P(2.2, -1.15, 1.10))
    w.quad(P(4.6, 0, 0.35), P(2.2, 1.15, 0.05), P(2.2, 1.15, 1.10), P(4.6, 0, 1.05))
    w.col(0.16, 0.12, 0.08, 0.2); w.box(*P(-0.6, 0, 1.12)[:2], 1.12 * scale - 0.28, 3.6 * scale, 1.02 * scale, 0.06, rot)  # deck
    if cabin:
        w.white(); w.box(*P(-0.4, 0, 1.75)[:2], 1.75 * scale - 0.28, 1.7 * scale, 0.92 * scale, 0.62 * scale, rot)
        w.glass(); w.box(*P(-0.4, 0, 1.95)[:2], 1.95 * scale - 0.28, 1.72 * scale, 0.94 * scale, 0.30 * scale, rot)
        w.col(0.30, 0.30, 0.29, 0.3); w.box(*P(-0.4, 0, 2.42)[:2], 2.42 * scale - 0.28, 1.85 * scale, 1.0 * scale, 0.07, rot)
    if not w.lod:
        w.steel_dark(); w.cyl(*P(1.6, 0, 0)[:2], 0.72, mast_h - 0.28, 0.05, 6)
        for lx in (-3.6, 1.8):
            for sy in (-1, 1):
                px, py = P(lx, sy * 1.45, 0)[:2]; w.col(0.10, 0.085, 0.07, 0.1); w.cyl(px, py, -1.4, 1.9, 0.11, 7)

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
            car(w, x, y, facing, z, van=w.rng.random() < vans); placed += 1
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
            w.box(x, y, z, 0.06, 2.4, 0.012, rot)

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
            w.beam((x, y, z + 6.4), (x, y, z + 5.75), 0.05, 0.05)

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
                s += 6.8 if w.lod else 3.4
            else:
                w.box(p[0], p[1], zz + 0.03, 0.30, 1.58, 0.05, math.atan2(t[1], t[0])); s += 7.2 if w.lod else 4.6
    w.col(0.55, 0.57, 0.59, 0.85)  # shiny rail heads, wide enough to survive at aerial range
    for off in (-0.72, 0.72):
        w.strip(pts, off, 0.20 if w.lod else 0.14, z + 0.15, (lambda s: zfn(s) + 0.15) if zfn else None, step=16.0)

def brick_viaduct(w, lod):
    """Ponte della Liberta rail viaduct, Venice end (s 105..437): real 3D brick arch walls.

    Replaces the zero-thickness spandrel bands whose bottom edge hung as pointed teeth
    0.8-2.9 m above the water, unaligned with the piers (Bhoom boat-level screenshots
    2026-12-17). Each span is a pair of 1.6 m thick brick walls (outer face flush with
    the deck edge) whose bottom edge is the arch intrados, joined by a brick barrel
    vault across the full width, so the opening reads as a tunnel from a boat. Piers
    are transverse brick walls across the whole deck, sunk to z=-2.3, with stone
    plinths at the waterline and cutwater noses pointing out into the lagoon."""
    pier_s = [105.0] + [114.0 + 19.0 * k for k in range(18)]   # 105, 114, 133 ... 437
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
    nseg = 8 if lod else 12
    for sa, sb in zip(pier_s, pier_s[1:]):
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
            across = 3 if lod else 4
            for j in range(across):
                o0 = -4.18 + 8.36 * j / across; o1 = -4.18 + 8.36 * (j + 1) / across
                a0, a1 = pt(s_a, o0, za), pt(s_a, o1, za)
                b0, b1 = pt(s_b, o0, zb2), pt(s_b, o1, zb2)
                w.quad(b0, a0, a1, b1)                          # normal down into the opening

def liberta_chunk(name, origin, s0, s1):
    for lod in (False, True):
        w = W(name, origin, lod)
        rs0 = max(s0, 105)   # rail deck starts at the throat landfall, not over P.le Roma
        road = subline(ROAD, s0, s1); rail = subline(RAIL, rs0, s1)
        rz = lambda s: road_z(s0 + s); lz = lambda s: rail_z(rs0 + s)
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
        # markings + guardrails
        w.white()
        for off in (-9.2, 9.2): w.strip(road, off, 0.18, 0, zfn=lambda s: rz(s) + 0.03, step=16.0)
        for off in (-4.6, 4.6): w.dashes(road, off, 0, zfn=lambda s: rz(s) + 0.03)
        w.col(0.42, 0.34, 0.06, 0.1)
        for off in (-0.9, 0.9): w.strip(road, off, 0.14, 0, zfn=lambda s: rz(s) + 0.03, step=16.0)
        w.deck(road, 1.5, 0, 0.85, top_mat=lambda: w.concrete(), zfn=lambda s: rz(s) + 0.85, step=16.0)  # solid median barrier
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
            w.abutment(p, t, n, 10.2, road_z(2.0) - 1.35)
            brick_viaduct(w, lod)
        s = math.ceil(s0 / 38.0) * 38.0
        while s < s1:
            p, t, n = at_s(ROAD, s); z = road_z(s)
            if s >= 38:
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
            rp, rt, rn = at_s(RAIL, s); lzz = rail_z(s)
            if s >= 456:   # Venice end is the brick arch viaduct (brick_viaduct above)
                w.pier_pair(rp, rt, rn, 3.6, lzz - 1.7, r=1.0, block=not lod, clearance=lzz - 1.7)
            s += 38.0
        # catenary portals + wires, median lighting
        s = max(math.ceil(s0 / 46.0) * 46.0, 110.0)
        while s < s1:
            rp, rt, rn = at_s(RAIL, s)
            catenary_portal(w, rp, rt, rn, 5.4, rail_z(s))
            s += 46.0
        w.steel_dark()
        for off in (-2.7, 2.7):
            w.strip(offset(rail, off), 0, 0.05, 0, zfn=lambda s: lz(s) + 5.75, step=24.0)
        s = math.ceil(s0 / 62.0) * 62.0
        while s < s1:
            p, t, n = at_s(ROAD, s); z = road_z(s)
            w.steel_dark(); w.cyl(p[0], p[1], z + 0.4, z + 9.2, 0.13, 7)
            for side in (-1, 1):
                a = (p[0], p[1], z + 9.2); b = (p[0] + n[0] * 4.6 * side, p[1] + n[1] * 4.6 * side, z + 9.55)
                w.beam(a, b, 0.10, 0.10)
                w.col(0.62, 0.60, 0.50, 0.5); w.box(b[0], b[1], b[2] - 0.08, 0.55, 0.20, 0.09, math.atan2(t[1], t[0]))
                w.steel_dark()
            s += 62.0
        if s0 == 470:
            train(w, offset(rail, -2.7), 110, cars=4, z=rail_z(700) + 0.2)
        if s0 == 1450:   # QA4 second causeway train, other road, both modes
            train(w, offset(rail, 2.7), 180, cars=4, z=rail_z(1800) + 0.2)
        # sparse traffic frozen on the carriageways (satellite density, both directions)
        if not lod:
            rng = random.Random(int(s0))
            s = s0 + 30
            while s < s1 - 20:
                for lane, direc in ((-6.8, 1), (-2.4, 1), (2.4, -1), (6.8, -1)):
                    if rng.random() < 0.30:
                        p, t, n = at_s(ROAD, s + rng.uniform(-8, 8))
                        rot = math.atan2(t[1] * direc, t[0] * direc)
                        car(w, p[0] + n[0] * lane, p[1] + n[1] * lane, rot, road_z(s) + 0.02, van=rng.random() < 0.08)
                s += rng.uniform(55, 110)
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
    deck_segments(subline(ROAD, s0, s1), 20.0, 0, 1.5, zfn=lambda s: road_z(s0 + s))
    deck_segments(subline(RAIL, max(s0, 105), s1), 11.5, 0, 1.7, zfn=lambda s: rail_z(max(s0, 105) + s))

# ---------------------------------------------------------------- People Mover guideway
MOVER = [(-2168, 928), (-2135, 878), (-2112, 838), (-2092, 782), (-2035, 722), (-1962, 662),
         (-1898, 608), (-1856, 566), (-1842, 538)]
def mover_z(s): return 7.6
def people_mover(w, s0, s1, stations=(), vehicle_s=None):
    seg = subline(MOVER, s0, s1)
    if len(seg) < 2: return
    # guideway: plain-concrete beam (not overscaled ashlar), running rails, solid parapets
    w.deck(seg, 4.9, mover_z(0), 1.35, top_mat=lambda: w.concrete_dark(), side_mat=lambda: w.col(0.36, 0.36, 0.34, 0.05), step=13.0)  # QA4 deep edge girders, not a slab
    # ACTV red band along both guideway faces: Bhoom 2026-12-17 could see NO difference
    # from his boat -- grey slab + hairline walkway read as the old road ribbon. The red
    # stripe + chunky pale walkway below are what make the double bridge read at distance.
    for off in (-2.47, 2.47):
        w.deck(offset(seg, off), 0.10, mover_z(0) - 0.15, 0.55, top_mat=lambda: w.col(0.34, 0.045, 0.040, 0.35),
               side_mat=lambda: w.col(0.34, 0.045, 0.040, 0.35), step=13.0)
    w.steel_dark()
    for off in (-1.05, 1.05): w.strip(seg, off, 0.34, mover_z(0) + 0.07, step=13.0)
    for off in (-2.32, 2.32):
        w.deck(offset(seg, off), 0.30, mover_z(0) + 0.85, 0.85, top_mat=lambda: w.concrete(), step=13.0)
    # Lower suspended pedestrian / emergency walkway (the real structure carries a bolted-on
    # evacuation passerella under the guideway; from a boat this is a DOUBLE bridge, not a road
    # ribbon on the pavement): steel grating deck hung from the guideway edge girders on
    # diagonal hangers, open railings both sides, cross beams underneath.
    walk_z = mover_z(0) - 2.75   # deck top 4.85, underside 4.67: clear of a boat's cabin
    # QA: 3.3 m wide with chunky pale edge beams -- at 2.7 m dark steel the lower deck
    # vanished against the guideway shadow in boat-level renders (single-deck read).
    w.deck(seg, 4.4, walk_z, 0.38, top_mat=lambda: w.col(0.16, 0.17, 0.18, 0.35),
           side_mat=lambda: w.col(0.42, 0.44, 0.45, 0.4), step=13.0)
    for off in (-2.12, 2.12):   # deep pale edge girders: the lower deck's silhouette from a boat
        w.deck(offset(seg, off), 0.30, walk_z + 0.10, 0.80, top_mat=lambda: w.col(0.50, 0.52, 0.53, 0.4),
               side_mat=lambda: w.col(0.50, 0.52, 0.53, 0.4), step=13.0)
    for off in (-2.16, 2.16):   # solid mesh railing band (hairline rails vanished on phone)
        w.deck(offset(seg, off), 0.08, walk_z + 1.15, 1.05, top_mat=lambda: w.col(0.28, 0.30, 0.32, 0.5),
               side_mat=lambda: w.col(0.28, 0.30, 0.32, 0.5), step=13.0)
    w.col(0.55, 0.56, 0.57, 0.5)
    for off in (-2.16, 2.16):   # pale handrail cap on top of the band
        w.strip(seg, off, 0.16, walk_z + 1.18, step=13.0)
    s = math.ceil(s0 / 12.0) * 12.0
    while s < s1:
        p, t, n = at_s(MOVER, s); rot = math.atan2(t[1], t[0])
        # cross beam under the walkway, protruding past both edges
        w.steel_dark()
        w.beam((p[0] - n[0] * 2.45, p[1] - n[1] * 2.45, walk_z - 0.42),
               (p[0] + n[0] * 2.45, p[1] + n[1] * 2.45, walk_z - 0.42), 0.34, 0.40)
        for side in (-1, 1):
            # diagonal hanger: guideway edge girder -> walkway edge
            w.steel()
            w.col(0.42, 0.44, 0.45, 0.5)
            w.beam((p[0] + n[0] * 2.30 * side, p[1] + n[1] * 2.30 * side, mover_z(0) - 1.15),
                   (p[0] + n[0] * 2.12 * side, p[1] + n[1] * 2.12 * side, walk_z + 0.05), 0.26, 0.26)
            if not w.lod:   # railing posts
                px, py = p[0] + n[0] * 2.16 * side, p[1] + n[1] * 2.16 * side
                w.steel_dark(); w.box(px, py, walk_z + 0.54, 0.09, 0.09, 0.54, rot)
        s += 12.0 if not w.lod else 24.0
    s = math.ceil(s0 / 36.0) * 36.0
    while s < s1:
        p, t, n = at_s(MOVER, s)
        in_water = VMAP.solid(p[0], p[1]) < 0.3
        w.concrete(); w.cyl(p[0], p[1], -1.6 if in_water else G, mover_z(0) - 0.9, 1.0, 10)
        if in_water:
            w.concrete_dark(); w.box(p[0], p[1], -0.15, 1.7, 1.7, 0.45, math.atan2(t[1], t[0]))
            w.col(0.10, 0.13, 0.10, 0.1); w.cyl(p[0], p[1], -0.35, 0.55, 1.04, 10)
        w.concrete()
        a = (p[0] - n[0] * 2.5, p[1] - n[1] * 2.5, mover_z(0) - 1.05); b = (p[0] + n[0] * 2.5, p[1] + n[1] * 2.5, mover_z(0) - 1.05)
        w.beam(a, b, 1.25, 1.0)
        if not w.lod and in_water:
            BLOCKS.append((p[0], p[1], math.degrees(math.atan2(t[1], t[0])), 1.5, 1.5, mover_z(0) - 0.95))
        s += 36.0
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
            w.glass(); w.box(cx + n[0] * 2.15 * side, cy + n[1] * 2.15 * side, mover_z(0) + 0.85, 18, 0.05, 1.0, rot)
            for k in range(6):
                dx = -16.5 + k * 6.6
                for off in (-1.7, 1.7):
                    px, py = cx + t[0] * dx + n[0] * off * side, cy + t[1] * dx + n[1] * off * side
                    w.steel(); w.cyl(px, py, mover_z(0) - 0.2, mover_z(0) + 3.05, 0.14, 7)
            w.col(0.30, 0.32, 0.34, 0.45); w.box(cx, cy, mover_z(0) + 3.22, 19.5, 2.9, 0.16, rot)   # canopy roof
            fx, fy = cx - n[0] * 2.92 * side, cy - n[1] * 2.92 * side
            w.col(0.34, 0.045, 0.040, 0.35); w.box(fx, fy, mover_z(0) + 3.02, 19.5, 0.07, 0.34, rot)  # red fascia
            # QA4 station supports: platform columns to ground/water + a stair/lift tower at
            # the east end, so the station is a structure, not a floating slab
            for dx in (-16.5, -5.5, 5.5, 16.5):
                px, py = cx + t[0] * dx, cy + t[1] * dx
                w.concrete(); w.cyl(px, py, -1.4 if VMAP.solid(px, py) < 0.3 else G, mover_z(0) - 0.85, 0.55, 9)
                w.concrete_dark(); w.box(px, py, mover_z(0) - 1.05, 0.65, 2.15, 0.30, rot)
            tx, ty = cx + t[0] * 21.5, cy + t[1] * 21.5
            w.col(0.34, 0.35, 0.36, 0.3); w.box(tx, ty, (mover_z(0) + G) / 2, 1.7, 1.7, (mover_z(0) - G) / 2 + 0.4, rot)
            w.glass(); w.box(tx, ty, (mover_z(0) + G) / 2 + 0.6, 1.74, 0.85, (mover_z(0) - G) / 2 - 0.4, rot)
            w.col(0.30, 0.32, 0.34, 0.45); w.box(tx, ty, mover_z(0) + 0.55, 2.0, 2.0, 0.16, rot)
            for dx in (-19.2, 19.2):  # end sign panels
                px, py = cx + t[0] * dx, cy + t[1] * dx
                w.white(); w.box(px, py, mover_z(0) + 1.6, 0.10, 2.2, 1.15, rot)
                w.col(0.34, 0.045, 0.040, 0.35); w.box(px + t[0] * (0.12 if dx > 0 else -0.12), py + t[1] * (0.12 if dx > 0 else -0.12),
                                                       mover_z(0) + 2.25, 0.05, 2.2, 0.35, rot)
    if vehicle_s is not None:
        # four-car cable-hauled convoy, red/white (the real vehicles are red): segmented cars
        # with dark gangway gaps, glass band and red skirt, readable from the water
        for k in range(4):
            p, t, n = at_s(MOVER, vehicle_s + (k - 1.5) * 7.4); rot = math.atan2(t[1], t[0])
            w.col(0.34, 0.045, 0.040, 0.45); w.box(p[0], p[1], mover_z(0) + 1.55, 3.45, 1.65, 1.35, rot)
            w.white(); w.box(p[0], p[1], mover_z(0) + 2.62, 3.45, 1.66, 0.30, rot)  # white upper band
            w.glass(); w.box(p[0], p[1], mover_z(0) + 2.05, 3.15, 1.68, 0.62, rot)
            w.col(0.34, 0.045, 0.040, 0.4); w.box(p[0], p[1], mover_z(0) + 0.72, 3.50, 1.67, 0.42, rot)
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
        people_mover(w, 0, 300, stations=[(26, 'Tronchetto')], vehicle_s=205)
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
                    car(w, px, py, grot + math.pi / 2 + (math.pi if ly > 0 else 0), topz + 0.36)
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
                        c = w.rng.choice([(0.20,0.20,0.20),(0.10,0.10,0.11),(0.28,0.28,0.27),(0.05,0.05,0.06),(0.09,0.06,0.05)])
                        w.col(*c, gloss=0.3); w.box(px, py, z + 0.48, 2.15, 0.91, 0.30, grot + math.pi / 2)
                        w.glass(); w.box(px, py, z + 0.98, 1.16, 0.80, 0.26, grot + math.pi / 2)
                    lx += 8.1 if lod else 4.05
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
        # moored boats in the marina basin south of the garage
        for (bx, by, br) in [(-2450, 845, -0.18), (-2380, 838, -0.12), (-2420, 828, -0.15),
                             (-2310, 832, -0.10), (-2520, 852, -0.20)]:
            if VMAP.solid(bx, by) < 0.3: moored_boat(w, bx, by, br)
        quay_detail(w, [(-2620, 712), (-2480, 742), (-2350, 792), (-2240, 828)], water_side=-1)
        if not lod:   # apron props: crate stacks + barriers by the garage ramps
            for k in range(10):
                x, y = -2320 + w.rng.uniform(-26, 26), 905 + w.rng.uniform(-18, 18)
                if VMAP.solid(x, y) < 0.55 or VMAP.in_building(x, y): continue
                w.mat(PLANKS, 0.50, 0.44, 0.37); w.box(x, y, G + 0.55, 0.7, 0.7, 0.55, w.rng.uniform(0, 3))
        w.write()
    deck_segments(TRON_BRIDGE, 16.5, 0, 1.6, zfn=lambda s: 4.6 + 1.5 * math.sin(math.pi * min(1.0, s / plen(TRON_BRIDGE))))
    deck_segments(subline(MOVER, 0, 300), 4.9, mover_z(0), 2.93)  # underside = suspended walkway

# ---------------------------------------------------------------- P.le Roma
RAMP_W = [(-1854, 905), (-1848, 835), (-1838, 762), (-1824, 700), (-1808, 648), (-1792, 612)]
RAMP_E = [(-1828, 912), (-1832, 858), (-1822, 800), (-1796, 742), (-1762, 696), (-1732, 656), (-1718, 632)]
def ple_roma():
    name, origin = 'west_ple_roma', (-1820, 680)
    for lod in (False, True):
        w = W(name, origin, lod)
        for ramp, width, z0 in ((RAMP_W, 11.0, 6.4), (RAMP_E, 9.0, 6.2)):
            L = plen(ramp)
            zfn = lambda s, L=L, z0=z0: z0 + (1.35 - z0) * min(1.0, s / L) ** 1.25
            w.deck(ramp, width, 0, 1.3, zfn=zfn, step=12.0)
            w.white()
            for off in (-width / 2 + 0.7, width / 2 - 0.7):
                w.strip(ramp, off, 0.16, 0, zfn=lambda s: zfn(s) + 0.03, step=12.0)
            w.dashes(ramp, 0, 0, zfn=lambda s: zfn(s) + 0.03)
            for off in (-width / 2 + 0.25, width / 2 - 0.25): w.guardrail(ramp, off, 0, zfn=zfn)
            s = 8.0
            while s < L - 18:
                p, t, n = at_s(ramp, s)
                if zfn(s) > 2.3:
                    w.concrete(); w.cyl(p[0], p[1], G if VMAP.solid(p[0], p[1]) > 0.3 else -2.0, zfn(s) - 1.3, 0.95, 10)
                    if VMAP.solid(p[0], p[1]) <= 0.3:   # sunk footing + algae band in the water
                        w.concrete(); w.box(p[0], p[1], -0.35, 2.1, 2.1, 1.35, math.atan2(t[1], t[0]))
                        w.col(0.085, 0.11, 0.085, 0.1); w.box(p[0], p[1], 0.05, 2.18, 2.18, 0.45, math.atan2(t[1], t[0]))
                    if not lod and VMAP.solid(p[0], p[1]) < 0.3:
                        BLOCKS.append((p[0], p[1], math.degrees(math.atan2(t[1], t[0])), 1.4, 1.4, zfn(s) - 1.3))
                s += 34.0
            if not lod:
                deck_segments(ramp, width, 0, 1.3, zfn=zfn)
        # people mover south half + Marittima / P.le Roma stations + vehicle
        people_mover(w, 285, plen(MOVER), stations=[(360, 'Marittima'), (plen(MOVER) - 30, 'P.le Roma')],
                     vehicle_s=plen(MOVER) - 78)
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
        quay_detail(w, [(-1688, 612), (-1678, 668), (-1672, 724), (-1680, 772)], water_side=-1)  # Questura/P.le Roma front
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
        w.write()
    deck_segments(subline(MOVER, 285, plen(MOVER)), 4.9, mover_z(0), 2.93)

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
def rail_throat():
    name, origin = 'west_rail_throat', (-1680, 1000)
    # station axis: throat convergence (NW) to the concourse behind the buffer stops (SE)
    axis = [(-1836, 1049), (-1746, 1009), (-1666, 949), (-1576, 879), (-1486, 819), (-1436, 791)]
    L = plen(axis)
    def P(s, off, z):
        p, t, n = at_s(axis, s)
        return (p[0] + n[0] * off, p[1] + n[1] * off, z)
    def frame(s, off):
        p, t, n = at_s(axis, s)
        return (p[0] + n[0] * off, p[1] + n[1] * off), t, n, math.atan2(t[1], t[0])
    def end_s(off): return 452.0 + max(0.0, off + 93.0) * 0.072
    def off_at(off, s):
        """track offset at axis distance s: fan profile, east tracks spread early (near-straight
        continuation), west tracks curve late; exponent varies continuously with offset so
        neighbouring tracks never cross (checked: min gap > 0 at every s)"""
        start = max(-4.5, min(4.5, (2.7 if off > 0 else -2.7 if off < 0 else 0.0) + off * 0.03))
        u = min(1.0, max(0.0, (s - 60.0) / 290.0)); u = u * u * (3 - 2 * u)
        e = max(0.55, min(1.45, 1.12 - off * 0.007))
        return start + (off - start) * (u ** e)
    def track_line(off, s0=62.0, s1=None):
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
    bp, bt, bn = at_s(RAIL, 150)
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
    main_z = lambda ss: rail_z(150) + (2.18 - rail_z(150)) * min(1.0, ss / mainL) ** 1.15
    RAIL_Z = 2.10          # ballast top in the station; rail head +0.15, platform top 2.92
    PLAT_Z = 2.92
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
            track(w, offset(main, off), 0, zfn=lambda ss: main_z(ss) + 0.06, sleepers=True)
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
            w.steel_dark()   # contact wire (catenary read)
            w.strip(line, 0, 0.055, 7.55, step=22.0)
            if off < -30 and not lod:   # messenger wire over the open west roads
                w.strip(line, 0, 0.04, 8.55, step=22.0)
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
        # ---- platforms: slab to the ballast (not a floating strip), yellow + white edge
        # lines, end ramp, furniture. West platforms stay OPEN (shelters/lamps only).
        for (poff, pw, ps0, ps1, canopy) in ST_PLATFORMS:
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
        while s < 469:
            off = -99.0
            while off < 79:
                o1 = min(79.0, off + 9.0)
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
        # ---- trains at the platforms (nose at the buffers): blue regional west, silver
        # and red-white high-speed centre/east, as in the satellite
        for (off, livery, cars) in [(-88.6, 'blue', 6), (-63.8, 'silver', 5), (-51.2, 'blue', 4),
                                    (-11.5, 'blue', 5), (6.3, 'silver', 6), (23.5, 'hs', 8),
                                    (41.2, 'silver', 7), (58.5, 'blue', 5), (72.7, 'silver', 4)]:
            s0 = end_s(off) - cars * 26.5 - 4.5 - 62.0   # line arc starts at axis s=62
            train2(w, lines[off], s0, cars, livery, z=2.24, cab_end=1)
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
    if VMAP.solid(x, y) < 0.5 or VMAP.in_building(x, y): return
    w.col(0.09, 0.07, 0.05, 0.0); w.cyl(x, y, G, G + h * 0.55, 0.20, 7)
    w.col(0.055, 0.10, 0.040, 0.0)
    w.box(x, y, G + h, r, r * 0.85, r * 0.42, w.rng.uniform(0, 3))
    if not w.lod:
        w.col(0.070, 0.125, 0.048, 0.0)
        w.box(x + r * 0.45, y + r * 0.3, G + h - r * 0.35, r * 0.62, r * 0.55, r * 0.34, w.rng.uniform(0, 3))
        w.box(x - r * 0.45, y - r * 0.3, G + h - r * 0.2, r * 0.58, r * 0.5, r * 0.32, w.rng.uniform(0, 3))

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
    for (bx, by, br, sc) in [(-1822, 874, 0.06, 1.15), (-1788, 869, -0.05, 1.0), (-1752, 874, 0.10, 1.25),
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
        quay_detail(w, [(-2380, 190), (-2290, 330), (-2200, 470), (-2110, 610), (-2030, 720)], water_side=-1)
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
        # moored workboats along the basin quay
        for (bx, by, br) in [(-2320, 250, 0.98), (-2245, 395, 0.98), (-2385, 150, 0.98),
                             (-2175, 520, 0.98), (-2095, 645, 0.98)]:
            if VMAP.solid(bx, by) < 0.35: moored_boat(w, bx, by, br, (0.20, 0.22, 0.24))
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
