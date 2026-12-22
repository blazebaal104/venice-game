#!/usr/bin/env python3
"""A gondola ferry's landing stage as they stand along the Canal Grande (Santa Sofia: docs/jobs-sources.md): a wooden jetty on
piles, broad steps down its side to a landing at the height of the gondola's side, green railings with crossed braces, the
green sign over the way in, a small roofed shelter with a bench, a lantern, rough chestnut poles roped together.
The frame and every number are core/FerryStops': x = u, out from the bank; y = w, to the left of it; z up from the water.
Parts: stage_0..3 and pole_0..1 are one mesh a level; the signs' faces are laid on by the game (render/FerryScene), a stop each.
usage: python3 ferry_stage.py OUTDIR WOOD.jpg [render] [export]"""
import sys, os; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ferry_common as F; from ferry_common import *
OUT = sys.argv[1]; os.makedirs(OUT, exist_ok=True); F.start(sys.argv[2])
DZ, HW, END = 1.28, 1.25, 9.4; U0, U1 = 5.0, 8.4; LZ, L0, L1 = .44, 2.05, 2.65
POLES = [(4.75, 1.62, 2.9), (4.75, 2.5, 2.35), (8.7, 1.62, 3.05), (8.7, 2.5, 2.5), (9.75, .9, 3.3), (9.75, -.9, 3.0), (3.2, 5.0, 2.7), (7.1, 5.02, 2.9), (11.2, 5.05, 3.4), (4.2, -1.7, 2.6)]
GR = 8
def post(o, x, y, z0, z1, w, row, lod): board(o, (x, y, z0), (x, y, z1), w, w, row, (1, 0, 0), .008, lod)
def rail(o, a, b, lod, x_=True):
    """a bay of the railing from post to post: top rail, bottom rail, a cross between them"""
    a, b = Vector(a), Vector(b); H = 1.0; board(o, a + Vector((0, 0, H)), b + Vector((0, 0, H)), .085, .045, GR, lod=lod)
    if lod > 2: return
    board(o, a + Vector((0, 0, .16)), b + Vector((0, 0, .16)), .055, .05, GR + 1, lod=lod); board(o, a + Vector((0, 0, .90)), b + Vector((0, 0, .90)), .045, .05, GR, lod=lod)
    d = (b - a).normalized(); n = Vector((-d.y, d.x, 0))
    if x_ and lod < 3: board(o, a + d * .05 + Vector((0, 0, .19)) + n * .010, b - d * .05 + Vector((0, 0, .87)) + n * .010, .055, .028, GR + 1, n, .004, lod); board(o, a + d * .05 + Vector((0, 0, .87)) - n * .018, b - d * .05 + Vector((0, 0, .19)) - n * .018, .055, .028, GR, n, .004, lod)
def stage(lod):
    o = Obj(f'stage_{lod}')
    # ---- the deck: boards across, none quite like the next; under them two beams and cross-heads on the piles
    if lod < 2:
        w = .158 if lod == 0 else .32; u = -.55; i = 0
        while u < END - .02:
            g = .010 if lod == 0 else 0; dz = R.uniform(-.004, .004) if lod == 0 else 0; e = R.uniform(-.018, .018) if lod == 0 else 0
            if not (.0 > u and False): board(o, (u + w / 2, -HW - .03 + e, DZ - .024 + dz), (u + w / 2, HW + .03 + e, DZ - .024 + dz), w - g, .048, (0, 1, 2, 3, 1, 0, 2)[(i * 5 + i // 3) % 7], ch=.005, lod=lod)
            u += w; i += 1
    else:
        for k in range(8): y = -HW + (k + .5) * HW / 4; board(o, (-.55, y, DZ - .024), (END / 2, y, DZ - .024), HW / 4, .048, k % 4, lod=2, ch=0); board(o, (END / 2, y, DZ - .024), (END, y, DZ - .024), HW / 4, .048, (k + 1) % 4, lod=2, ch=0)
    for y in (-HW + .10, 0, HW - .10):
        if lod < 3 and (y or lod == 0): board(o, (-.4, y, DZ - .13), (END / 2, y, DZ - .13), .12, .16, 4, lod=lod); board(o, (END / 2, y, DZ - .13), (END - .05, y, DZ - .13), .12, .16, 4, lod=lod)
    for y in (-1, 1): board(o, (-.5, y * (HW + .045), DZ - .10), (3.4, y * (HW + .045), DZ - .10), .20, .035, GR + 1, (0, y, 0), lod=lod); board(o, (3.4, y * (HW + .045), DZ - .10), (END, y * (HW + .045), DZ - .10), .20, .035, GR + 1, (0, y, 0), lod=lod)
    board(o, (END + .02, -HW - .06, DZ - .10), (END + .02, HW + .06, DZ - .10), .20, .035, GR + 1, (1, 0, 0), lod=lod)
    for u in (.9, 3.0, 5.2, 7.2, 9.1):
        for y in (-HW + .10, HW - .10): tube(o, [(u, y, -1.8), (u, y, .55)], .115, None, (12, 8, 6, 4)[lod], 7, (1, 0, 0), False); tube(o, [(u, y, .55), (u, y, DZ - .22)], .112, None, (12, 8, 6, 4)[lod], 6, (1, 0, 0), False)
        if lod < 2: board(o, (u, -HW - .05, DZ - .27), (u, HW + .05, DZ - .27), .15, .13, 5, lod=lod)
        if lod == 0 and u < 8: s = Vector((0, 0, 0)); board(o, (u + .10, -HW + .1, .25), (u + .10, HW - .1, .92), .11, .045, 5, (1, 0, 0), lod=0)
    # ---- the steps: four broad treads between strings, then the landing on its own short piles, wet and green at the foot
    n = 4
    for k in range(n):
        z = DZ - (DZ - LZ) * (k + 1) / (n + .0); y = HW + .06 + (L0 - HW) * (k + .5) / n
        if k == n - 1: break
        ro = (0, 2, 3)[k]; board(o, (U0, y, z - .026), (U1, y, z - .026), .245, .052, ro, lod=lod)
        if lod < 2: board(o, (U0 + .04, y - .118, z - .125), (U1 - .04, y - .118, z - .125), .17, .024, 5, (0, 1, 0), lod=lod)
    for q in range(3 if lod < 2 else 1): w = (L1 - L0 + .10) / (3 if lod < 2 else 1); board(o, (U0, L0 - .10 + w * (q + .5), LZ - .026), (U1, L0 - .10 + w * (q + .5), LZ - .026), w - .008, .052, (3, 1, 3)[q], lod=lod)
    for u in (U0 + .02, U1 - .02) + (((U0 + U1) / 2,) if lod < 2 else ()): board(o, (u, HW - .02, DZ - .16), (u, L0 + .02, LZ - .08), .24, .06, 5, (0, .6, 1), lod=lod)
    if lod < 3:
        for u in (U0 + .25, (U0 + U1) / 2, U1 - .25): tube(o, [(u, L1 - .14, -1.8), (u, L1 - .14, LZ - .05)], .085, None, 10 if lod == 0 else 6, 7, (1, 0, 0), False)
        board(o, (U0, L1 + .005, LZ - .09), (U1, L1 + .005, LZ - .09), .16, .05, 5, (0, 1, 0), lod=lod)
    if lod == 0:                 # old tyres would be a work boat's: here rope pads where the gondola lies
        for u in (U0 + .5, U1 - .5): lashing(o, (u, L1 + .055, LZ - .09), .045, (1, 0, 0), 9, .013)
    # ---- the railing: all along the far side and the end; on the side of the steps up to them
    P = [-.35, 1.15, 2.65, 4.15, 5.65, 7.15, 8.45, END - .08]
    for x in P: post(o, x, -HW + .02, DZ - .30 if lod < 2 else DZ, DZ + 1.03, .085, GR, lod)
    for a, b in zip(P, P[1:]): rail(o, (a, -HW + .02, DZ), (b, -HW + .02, DZ), lod)
    Q = [-.35, 1.15, 2.65, 4.15, U0 - .08]
    for x in Q + [U1 + .10, END - .08]: post(o, x, HW - .02, DZ - .30 if lod < 2 else DZ, DZ + 1.03, .085, GR, lod)
    for a, b in list(zip(Q, Q[1:])) + [(U1 + .10, END - .08)]: rail(o, (a, HW - .02, DZ), (b, HW - .02, DZ), lod, b - a > 1.1)
    post(o, END - .08, 0, DZ, DZ + 1.03, .085, GR, lod); rail(o, (END - .08, -HW + .02, DZ), (END - .08, 0, DZ), lod); rail(o, (END - .08, 0, DZ), (END - .08, HW - .02, DZ), lod)
    # handrails down the steps
    for u in (U0 - .02, U1 + .02):
        post(o, u, L0 - .02, LZ - .3 if lod < 2 else LZ, LZ + .98, .07, GR, lod); board(o, (u, HW - .02, DZ + .98), (u, L0 - .02, LZ + .97), .07, .045, GR, lod=lod)
        if lod < 2: board(o, (u, HW - .02, DZ + .50), (u, L0 - .02, LZ + .50), .05, .035, GR + 1, lod=lod)
    # ---- the sign over the steps' outer end, to be read from the water: two green posts, a board, turned finials
    SX = U1 + .62
    for y in (-.95, .95): post(o, SX, y, DZ - .05, DZ + 2.62, .10, GR, lod)
    if lod < 2:
        for y in (-.95, .95): lathe(o, [(0, .062), (.02, .066), (.035, .040), (.055, .034), (.10, .052), (.135, .030), (.165, .008), (.19, 0)], ('c', 'green'), (SX, y, DZ + 2.62), (0, 0, 1), 12)
    board(o, (SX, -1.0, DZ + 2.27), (SX, 1.0, DZ + 2.27), .56, .04, GR, (1, 0, 0), lod=lod)
    board(o, (SX, -1.05, DZ + 2.575), (SX, 1.05, DZ + 2.575), .12, .045, GR + 1, lod=lod)
    # ---- the shelter over the queue, and its bench
    X0, X1 = .55, 3.75; ZE = DZ + 2.18
    for x in (X0, X1):
        for y in (-HW + .10, HW - .10): post(o, x, y, DZ, ZE, .095, GR, lod)
        board(o, (x, -HW - .12, ZE + .045), (x, HW + .12, ZE + .045), .09, .11, GR, lod=lod)
        if lod < 2:
            for s in (-1, 1): board(o, (x, s * (HW - .14), ZE - .42), (x, s * (HW - .52), ZE - .01), .06, .05, GR + 1, (1, 0, 0), lod=lod); board(o, (x, s * (HW + .10), ZE + .10), (x, 0, ZE + .56), .07, .05, GR + 1, (1, 0, 0), lod=lod)
            post(o, x, 0, ZE + .09, ZE + .55, .06, GR + 1, lod)
    for y in (-HW + .10, HW - .10): board(o, (X0 - .2, y, ZE + .13), (X1 + .2, y, ZE + .13), .08, .09, GR, lod=lod)
    board(o, (X0 - .25, 0, ZE + .60), (X1 + .25, 0, ZE + .60), .07, .10, GR + 1, lod=lod)
    for s in (-1, 1):            # the roof: courses of larch shingles, each lapping the one below
        m = (7, 4, 1, 1)[lod]; e = Vector((0, s * (HW + .34), ZE + .06)); r = Vector((0, 0, ZE + .68)); dn = (r - e).normalized(); nn = Vector((0, -s * dn.z * -1 if False else s * dn.z, abs(dn.y)))
        for k in range(m):
            a = e + (r - e) * (k / m); b = e + (r - e) * min(1, (k + (1.22 if m > 1 else 1)) / m); lift = nn * (.018 if lod < 2 else 0); u0 = R.random() * .1; q = [[Vector((x, p.y, p.z)) + (lift if i == 0 else Vector((0, 0, 0))) for x in (X0 - .35, X1 + .35)] for i, p in enumerate((a, b))]
            uv = [wuv(14, u0, .97), wuv(14, u0 + .97 * (X1 - X0 + .7) / LEN, .97), wuv(14, u0 + .97 * (X1 - X0 + .7) / LEN, .04), wuv(14, u0, .04)]; f = [q[0][0], q[0][1], q[1][1], q[1][0]]; o.face(f if s > 0 else f[::-1], uv if s > 0 else uv[::-1], ('w', 14))
            if lod < 2: g = [p - nn * .02 for p in (q[0][0], q[0][1])]; o.face([q[0][0], q[0][1], g[1], g[0]], [wuv(5, .1, .2), wuv(5, .9, .2), wuv(5, .9, .5), wuv(5, .1, .5)], ('w', 5))
        o.face([Vector((X0 - .35, e.y, e.z - .015)), Vector((X1 + .35, e.y, e.z - .015)), Vector((X1 + .35, 0, r.z - .015)), Vector((X0 - .35, 0, r.z - .015))], [wuv(4, .02, .1), wuv(4, .98, .1), wuv(4, .98, .9), wuv(4, .02, .9)], ('w', 4))
    if lod < 3:
        for x in (.95, 2.15, 3.35): board(o, (x, -HW + .10, DZ + .21), (x, -HW + .46, DZ + .21), .06, .42, 5, lod=lod)
        for q in range(3 if lod < 2 else 1): w = .115 if lod < 2 else .36; board(o, (.75, -HW + .14 + w * (q + .5), DZ + .44), (3.55, -HW + .14 + w * (q + .5), DZ + .44), w - .010, .035, (2, 0, 2)[q], lod=lod)
    # ---- the fare board on its own post by the way in, the lantern, a life ring on the railing
    post(o, .25, HW - .06, DZ, DZ + 1.98, .075, GR, lod); board(o, (.19, HW - .06 - .36, DZ + 1.62), (.19, HW - .06 + .36, DZ + 1.62), .40, .035, GR, (-1, 0, 0), lod=lod)
    if lod < 3:
        x, y = END - .08, -HW + .02; tube(o, [(x, y, DZ + 1.0), (x, y, DZ + 2.45)], .035, ('c', 'black'), 8)
        tube(o, [(x, y, DZ + 2.25), (x + .10, y, DZ + 2.42), (x + .28, y, DZ + 2.46), (x + .36, y, DZ + 2.38)], .014, ('c', 'black'), 6); c = (x + .36, y, DZ + 1.92)
        s4 = lambda pr, m: lathe(o, pr, m, c, (0, 0, 1), 6 if lod else 6)
        s4([(.02, .055), (.06, .075), (.34, .115)], ('c', 'glass')); s4([(0, .02), (.0, .062), (.025, .062)], ('c', 'black')); s4([(.335, .125), (.35, .13), (.42, .06), (.45, .045), (.47, .018), (.50, .010)], ('c', 'black'))
        if lod < 2:
            for k in range(6): t = tau * k / 6; tube(o, [(c[0] + .060 * math.cos(t), c[1] + .060 * math.sin(t), c[2] + .02), (c[0] + .121 * math.cos(t), c[1] + .121 * math.sin(t), c[2] + .345)], .006, ('c', 'black'), 4)
            rc = Vector((6.4, -HW + .075, DZ + .55)); m = 28 if lod == 0 else 14
            for q in range(4): tube(o, [rc + Vector((.26 * math.cos(t), 0, .26 * math.sin(t))) for t in [tau * (q + j / (m // 4)) / 4 for j in range(m // 4 + 1)]], .052, ('c', 'red' if q % 2 else 'white'), 10 if lod == 0 else 6, up=(0, 1, 0))
    # ---- the poles: chestnut trunks, none straight, green at the tide; pairs lashed together
    rr = random.Random(8)
    for k, (u, y, h) in enumerate(POLES):
        lx, ly = rr.uniform(-.05, .05), rr.uniform(-.05, .05); bx, by = rr.uniform(-.03, .03), rr.uniform(-.03, .03); f = lambda z: Vector((u + lx * (z - .4) / 2.4 + bx * math.sin(z * 1.4), y + ly * (z - .4) / 2.4 + by * math.sin(z * 1.1), z)); sg = (12, 8, 6, 4)[lod]
        tube(o, [f(-1.8), f(-.3), f(.62)] if lod else [f(-1.8), f(-.6), f(0), f(.35), f(.62)], .128, None, sg, 7, (1, 0, 0), False); zs = [.62 + (h - .62) * j / (5 if lod == 0 else 2) for j in range(6 if lod == 0 else 3)]; tube(o, [f(z) for z in zs], lambda t: .124 - .022 * t, None, sg, 6, (1, 0, 0))
        if lod == 0 and k in (0, 2, 4, 7): lashing(o, f(1.75), .118, (0, 0, 1), 5, .012); lashing(o, f(.95), .124, (0, 0, 1), 4, .012)
    if lod < 2: tube(o, [(8.7, 1.62, 1.85), (8.95, 1.45, 1.62), (9.35, 1.1, 1.62), (9.75, .9, 1.80)], .012, ('c', 'rope'), 5)
    return o
D = {}
for l in range(4): q = build(stage(l), 40); D[q.name] = q; q.data.calc_loop_triangles(); print(q.name, len(q.data.loop_triangles), 'triangles', [round(v, 2) for v in q.dimensions])
if 'export' in sys.argv:
    for n, q in D.items(): export(q, f'{OUT}/{n}.mesh')
if 'render' in sys.argv:
    studio()
    sg = bpy.data.images.load(os.path.abspath(sys.argv[2].replace('wood', 'signs'))); m = bpy.data.materials.new('sign'); m.use_nodes = True; t = m.node_tree.nodes.new('ShaderNodeTexImage'); t.image = sg; m.node_tree.links.new(t.outputs[0], m.node_tree.nodes['Principled BSDF'].inputs['Base Color'])
    def sign(p, r, d, w, h, uv):
        me = bpy.data.meshes.new('s'); p = Vector(p); r = Vector(r) * w / 2; u = Vector((0, 0, h / 2)); me.from_pydata([p - r - u, p + r - u, p + r + u, p - r + u], [], [(0, 1, 2, 3)]); l = me.uv_layers.new()
        for i, q in enumerate(((uv[0], uv[3]), (uv[2], uv[3]), (uv[2], uv[1]), (uv[0], uv[1]))): l.data[i].uv = (q[0], 1 - q[1])
        me.materials.append(m); o = bpy.data.objects.new('s', me); F.S.collection.objects.link(o)
    sign((9.045, 0, 3.55), (0, 1, 0), 1, 1.84, .54, (0, 0, .5, 150 / 1024)); sign((.169, 1.19, 2.90), (0, -1, 0), 1, .70, .375, (0, 750 / 1024, .5, 1))
    g = bpy.data.meshes.new('q'); g.from_pydata([(-6, -8, 1.1), (0, -8, 1.1), (0, 8, 1.1), (-6, 8, 1.1), (0, -8, -1), (0, 8, -1)], [], [(0, 1, 2, 3), (1, 4, 5, 2)]); bpy.data.objects.new('q', g); F.S.collection.objects.link(bpy.data.objects['q'])
    for n, q in D.items(): q.hide_render = n != 'stage_0'
    shot(f'{OUT}/v_s1.png', (17, 10.5, 4.6), (4.6, .8, 1.5), 40); shot(f'{OUT}/v_s2.png', (6.6, 11.5, 3.2), (6.2, 1, 1.4), 38); shot(f'{OUT}/v_s3.png', (-4.6, 2.6, 3.0), (4, 0, 1.7), 30); shot(f'{OUT}/v_s4.png', (10.8, 5.2, 2.2), (7.2, 1.5, 1.0), 40)
    D['stage_0'].hide_render = True; D['stage_1'].hide_render = False; shot(f'{OUT}/v_s5.png', (17, 10.5, 4.6), (4.6, .8, 1.5), 40); D['stage_1'].hide_render = True; D['stage_2'].hide_render = False; shot(f'{OUT}/v_s6.png', (17, 10.5, 4.6), (4.6, .8, 1.5), 40)
