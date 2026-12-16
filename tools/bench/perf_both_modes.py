#!/usr/bin/env python3
"""Micro-benchmark for the perf/both-modes pass (no JVM on the dev box: this models the
changed pure logic in Python; the *counts* -- exp/trig calls, allocations, vertices,
particles -- are exact for the Kotlin code, the timings only show the shape).

Run: python3 tools/bench/perf_both_modes.py
"""
import math, time

def _batch(fn, reps):
    t0 = time.perf_counter()
    for _ in range(reps):
        fn()
    return (time.perf_counter() - t0) / reps * 1e6

def bench(name, fn, reps=200):
    r = fn()  # warm
    dt = min(_batch(fn, reps) for _ in range(5))  # best of 5: shared box is noisy
    print(f"{name:58s} {dt:9.1f} us/call   -> {r}")
    return dt

print("== LiveBoats.smoke update, 260 particles (MAX_SMOKE), dt=1/60 ==")
P = [0.0] * (260 * 9)
for i in range(260):
    P[i * 9 + 5] = 0.5; P[i * 9 + 6] = 3.0
def smoke_before():
    dt = 1 / 60; n = 260; exps = 0
    for i in range(n):
        o = i * 9
        drag = math.exp(-dt * 0.6); exps += 1          # was: inside the particle loop
        P[o + 3] = P[o + 3] * drag + 0.5 * (1 - drag)
        P[o + 4] = P[o + 4] * drag + 0.3 * (1 - drag)
        P[o] += P[o + 3] * dt; P[o + 1] += P[o + 4] * dt
        P[o + 2] += (0.55 / (1 + P[o + 5])) * dt
    return f"exp x{exps}"
def smoke_after():
    dt = 1 / 60; n = 260
    drag = math.exp(-dt * 0.6); wx = 0.5 * (1 - drag); wy = 0.3 * (1 - drag)
    for i in range(n):
        o = i * 9
        P[o + 3] = P[o + 3] * drag + wx
        P[o + 4] = P[o + 4] * drag + wy
        P[o] += P[o + 3] * dt; P[o + 1] += P[o + 4] * dt
        P[o + 2] += (0.55 / (1 + P[o + 5])) * dt
    return "exp x1"
bench("smoke before (exp per particle)", smoke_before, 2000)
bench("smoke after  (exp hoisted)", smoke_after, 2000)
print("smoke in Semplice: was simulated full, never drawn -> now skipped entirely (0 particles)")

print("\n== NpcBoats.drive pointAhead: route of 120 points, aim+far (+open-water probe) ==")
route = []
for i in range(120):
    route += [i * 8.0, math.sin(i * 0.2) * 20]
def point_ahead(seg, x, y, ahead):
    i = seg; left = ahead; n = len(route) // 2
    sax, say, sbx, sby = route[i*2], route[i*2+1], route[i*2+2], route[i*2+3]
    l2 = (sbx-sax)**2 + (sby-say)**2
    k = min(1, max(0, ((x-sax)*(sbx-sax) + (y-say)*(sby-say)) / l2)) if l2 >= 1e-3 else 0
    cx, cy = sax + (sbx-sax)*k, say + (sby-say)*k
    while i < n - 1:
        bx, by = route[i*2+2], route[i*2+3]
        d = math.hypot(bx-cx, by-cy)
        if d >= left and d > 1e-4:
            return [cx + (bx-cx)/d*left, cy + (by-cy)/d*left]   # allocation per call
        left -= d; cx, cy = bx, by; i += 1
    return [route[-2], route[-1]]
def npc_before():
    # open-water probe (2 Hz) called pointAhead 3x with identical args; aim+far every step
    a1 = point_ahead(10, 80, 5, 55); a2 = point_ahead(10, 80, 5, 60); a3 = point_ahead(10, 80, 5, 60)
    ta = math.atan2(a2[1] - a1[1], a3[0] - a1[0])   # a2/a3: same call made twice
    aim = point_ahead(10, 80, 5, 40); far = point_ahead(10, 80, 5, 80)
    ta2 = math.atan2(far[1] - aim[1], far[0] - aim[0])          # recomputed later in drive()
    return f"5 allocs, ta={ta:.3f}/{ta2:.3f}"
scratch = [[0.0, 0.0] for _ in range(3)]
def point_ahead_into(out, seg, x, y, ahead):
    p = point_ahead(seg, x, y, ahead); out[0], out[1] = p[0], p[1]
def npc_after():
    point_ahead_into(scratch[0], 10, 80, 5, 55); point_ahead_into(scratch[1], 10, 80, 5, 60)
    ta = math.atan2(scratch[1][1] - scratch[0][1], scratch[1][0] - scratch[0][0])
    point_ahead_into(scratch[1], 10, 80, 5, 40); point_ahead_into(scratch[2], 10, 80, 5, 80)
    ta2 = math.atan2(scratch[2][1] - scratch[1][1], scratch[2][0] - scratch[1][0])
    return f"0 allocs (4 walks), ta={ta:.3f} ta2={ta2:.3f}"
bench("npc before (probe x3 + aim + far, all allocating)", npc_before, 2000)
bench("npc after  (ahead+probe+aim+far into scratch)", npc_after, 2000)

print("\n== WakeDecals.boat strip vertices per boat ==")
for length in (30, 110):
    rows_full = math.ceil(length / 3.0); rows_simple = math.ceil(length / 4.5)
    print(f"wake len {length:3d} m: Realistica {rows_full} rows x 6 cols x 6 = {rows_full*36:4d} verts | "
          f"Semplice {rows_simple} rows x 4 cols x 6 = {rows_simple*24:4d} verts "
          f"({100 - rows_simple*24*100//(rows_full*36)}% fewer)")

print("\n== WakeDecals.nearField boil strip, bl=6 m, cell 1.1 (Realistica) ==")
def near_before():
    pts = [[0.0, 0.0]]
    for k in range(1, 9):
        pts.append([float(-k), 0.1 * k])                        # floatArrayOf per point
    total = sum(math.hypot(pts[k][0]-pts[k-1][0], pts[k][1]-pts[k-1][1]) for k in range(1, len(pts)))
    verts = 0; allocs = len(pts) + 1
    def side(k):
        a0 = pts[max(0, k-1)]; a1 = pts[min(len(pts)-1, k+1)]
        dx, dy = a0[0]-a1[0], a0[1]-a1[1]; l = max(math.hypot(dx, dy), 1e-4)
        return [-dy/l, dx/l]                                    # allocation per point
    prev = side(0); allocs += 1
    for k in range(1, len(pts)):
        seg = math.hypot(pts[k][0]-pts[k-1][0], pts[k][1]-pts[k-1][1])
        sub = max(1, math.ceil(seg / 1.1)); sk = side(k); allocs += 1
        for q in range(sub):
            for j in range(3):
                for _ in range(4):
                    allocs += 1                                 # at() floatArrayOf x4 per cell
                verts += 6
        prev = sk
    return f"{verts} verts, ~{allocs} allocs"
nf_x = [0.0]*48; nf_y = [0.0]*48
def near_after(cell=1.1, across=3):
    n = 0
    nf_x[n], nf_y[n] = 0.0, 0.0; n += 1
    for k in range(1, 9):
        nf_x[n], nf_y[n] = float(-k), 0.1*k; n += 1
    verts = 0
    for k in range(1, n):
        seg = math.hypot(nf_x[k]-nf_x[k-1], nf_y[k]-nf_y[k-1])
        sub = max(1, math.ceil(seg / cell))
        verts += sub * across * 6
    return f"{verts} verts, 0 allocs"
bench("nearField before (list + per-point/per-cell arrays)", near_before, 2000)
bench("nearField after  (scratch arrays) Realistica", lambda: near_after(1.1, 3), 2000)
bench("nearField after  Semplice (cell x1.6, 2 across)", lambda: near_after(1.76, 2), 2000)

print("\n== Effects spray/rooster/mist emission at speed, per second ==")
for name, rate in (("bow spray (cap)", 350), ("rooster (fast)", 630 * 1.25), ("mist", 55)):
    print(f"{name:18s} Realistica {rate:6.0f}/s | Semplice x0.45 = {rate*0.45:6.0f}/s (droplets ~1.3x bigger)")
print("burst(1.0): 120 droplets + 12 mist -> Semplice 54 + 5; cos/sin per droplet 4 -> 2 (hoisted ca/sa)")

print("\n== NpcRunner.sample, 12 NPCs, per render frame ==")
print("before: 12 pose copyOf + 12 size floatArrayOf + indexOf scan | after: pooled arrays, 0 allocs")
print("Gulls perched scare check: hypot per boat (~30) per perched bird (~40) = ~1200 hypot/frame")
print("  after: |dx|,|dy| reject first + break on first scare; Semplice caps perched 40->18, flying want x0.5")
