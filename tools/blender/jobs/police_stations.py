#!/usr/bin/env python3
"""The two police stations of the game, modelled from street-level views of the real buildings (docs/police-sources.md):
  police_hq       the Polizia locale's headquarters on the Isola Nova del Tronchetto: a long two-storey block of light red
                  brick, five tall glazed bays on its north-west end with the blue letters over them, the raised entrance
  police_sl       the Commissariato San Marco on the Fondamenta San Lorenzo: a white palazzo with the brick showing
                  through, a rusticated Istrian base, the arched portal, the trifora with its balcony and flags
  police_hq_dock, police_sl_dock   their pontoons: the launch's berth, the berth of the seized boats, poles, lamps, signs
A plain shield stands where the real buildings carry arms. z = 0 is the water, the pavement is at 1.1.
HQ: the origin is the middle of the footprint, x along the long side to the south-east, y to the lagoon (landmark angle -31).
SL: the origin is the middle of the front on the pavement, x out over the canal (east), y north (angle 0).
Docks: x along the quay, y out to the water, the origin on the quay's edge in the middle of the pontoon.
usage: python3 police_stations.py OUTDIR [hq] [sl] [dock] [render]"""
import sys, os, math, random; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
bpy.ops.wm.read_factory_settings(use_empty=True)
from station_lib import *
OUT = os.path.abspath(sys.argv[1]); os.makedirs(OUT, exist_ok=True); ARG = sys.argv[2:] or ['hq', 'sl', 'dock', 'render']; R = random.Random(11); G = 1.1

# ------------------------------------------------------------------ flat materials (code, linear colour). -2.0..-2.5 a window that lights up
# after dark, below -2.5 a sign or lamp that glows in its own colour then, the stronger the lower
for n, c in (('gl0', (.035, .085, .115)), ('gl1', (.050, .115, .150)), ('gl2', (.075, .160, .195)), ('gl3', (.020, .045, .060))): flat(n, -1.93, c)
for n, c in (('win0', (.040, .095, .125)), ('win1', (.060, .130, .165))): flat(n, -2.2, c)
flat('frame', -1.35, (.42, .45, .47)); flat('alu', -1.55, (.50, .53, .55)); flat('steel', -1.7, (.42, .44, .46)); flat('dark', -1.2, (.030, .032, .036)); flat('black', -1.45, (.015, .016, .018)); flat('white', -1.35, (.80, .81, .80))
flat('letters', -2.8, (.010, .055, .36)); flat('lettersd', -1.4, (.008, .030, .17)); flat('board', -2.53, (.86, .88, .88)); flat('ink', -1.2, (.012, .013, .018)); flat('blue', -1.6, (.015, .16, .55)); flat('gold', -1.6, (.62, .42, .10)); flat('lamp', -2.9, (1.0, .80, .52)); flat('cool', -2.75, (.82, .92, 1.0))
flat('red', -1.5, (.50, .025, .020)); flat('green', -1.1, (.0, .22, .07)); flat('eu', -1.1, (.008, .035, .30)); flat('yellow', -1.3, (.72, .42, .02)); flat('line', -1.05, (.62, .62, .60)); flat('rubber', -1.1, (.018, .018, .020)); flat('leaf', -1.1, (.045, .13, .035)); flat('rope', -1.05, (.45, .38, .26))
flat('carw', -1.88, (.74, .76, .77)); flat('carg', -1.88, (.16, .17, .19)); flat('carr', -1.88, (.28, .02, .02)); flat('carb', -1.88, (.02, .035, .09)); flat('tail', -1.8, (.40, .01, .01)); flat('head', -1.95, (.70, .74, .76)); flat('blueglass', -1.95, (.01, .06, .45))
flat('iron', -1.25, (.022, .026, .026)); flat('shutter', -1.18, (.010, .040, .028)); flat('woodf', -1.3, (.13, .055, .022)); flat('sigb', -2.6, (.012, .12, .60)); flat('sigw', -2.62, (.82, .86, .90)); flat('copper', -1.25, (.12, .065, .045)); flat('curtain', -1.1, (.16, .20, .27)); flat('orange', -1.3, (.80, .18, .02))
# the docks wear the city's own layers
flat('planks', 27, (.95, .92, .88)); flat('pile', 28, (1.0, .95, .90)); flat('pilewet', 28, (.40, .44, .36)); flat('conc', 5, (.42, .42, .40)); flat('stone', 16, (.86, .85, .82)); flat('polew', -1.3, (.74, .75, .74)); flat('poleb', -1.3, (.012, .085, .36))

def brick(nt, co):
    c = mix(nt, (.80, .575, .475), (.88, .66, .555), noise(nt, co, .35, 5)); c = mix(nt, c, (.68, .44, .35), step(nt, noise(nt, co, 3.0, 4, (.5, .5, 2.2)), .55, .75, 0, .45)); c = mix(nt, c, (.56, .34, .26), step(nt, noise(nt, co, 1.0, 2, (.35, .35, 7.5)), .46, .60, 0, .34)); return shaded(nt, worn(nt, co, c, (.50, .37, .31), .30), 1.6, .55)
baked('brick', 14, brick)
baked('concrete', 5, lambda nt, co: shaded(nt, worn(nt, co, mix(nt, (.66, .65, .62), (.74, .73, .70), noise(nt, co, 1.2, 6)), (.34, .33, .30), .45, None), 1.0, .5))
baked('stepst', 5, lambda nt, co: shaded(nt, mix(nt, (.60, .58, .55), (.71, .69, .66), noise(nt, co, 2.0, 6)), .5, .6))
def corr(nt, co):
    s = nd(nt, 'SeparateXYZ'); nt.links.new(co, s.inputs[0]); w = math2(nt, 'SINE', math2(nt, 'MULTIPLY', s.outputs[1], tau / .16), 0); c = mix(nt, (.52, .56, .58), (.76, .79, .80), step(nt, w, -.9, .9)); return shaded(nt, worn(nt, co, c, (.36, .37, .36), .25, None), .8, .5)
baked('corr', 32, corr)
baked('roof', 5, lambda nt, co: shaded(nt, mix(nt, mix(nt, (.50, .50, .49), (.62, .61, .59), noise(nt, co, .25, 6)), (.30, .30, .29), step(nt, noise(nt, co, .12, 5), .55, .75, 0, .6)), 2.0, .5))
baked('grey', 32, lambda nt, co: shaded(nt, worn(nt, co, (.70, .72, .73), (.40, .39, .36), .3, None), .8, .5))
def plaster(nt, co):
    """old white plaster, run through by the rain, and the brick where it has come off (the lower storey)"""
    c = mix(nt, (.855, .845, .82), (.775, .765, .745), noise(nt, co, .8, 7)); c = worn(nt, co, c, (.50, .49, .47), .55, None)
    s = nd(nt, 'SeparateXYZ'); nt.links.new(co, s.inputs[0]); q = nd(nt, 'CombineXYZ'); nt.links.new(math2(nt, 'ADD', s.outputs[1], s.outputs[0]), q.inputs[0]); nt.links.new(s.outputs[2], q.inputs[1])
    b = nd(nt, 'TexBrick'); nt.links.new(q.outputs[0], b.inputs['Vector']); b.inputs['Scale'].default_value = 1; b.inputs['Brick Width'].default_value = .27; b.inputs['Row Height'].default_value = .075; b.inputs['Mortar Size'].default_value = .009; b.inputs['Color1'].default_value = (.66, .30, .19, 1); b.inputs['Color2'].default_value = (.50, .21, .14, 1); b.inputs['Mortar'].default_value = (.62, .55, .47, 1)
    bc = mix(nt, b.outputs[0], (.42, .20, .15), step(nt, noise(nt, co, 2.2, 5), .5, .7, 0, .5))
    z = s.outputs[2]; low = math2(nt, 'MULTIPLY', step(nt, z, 2.7, 3.1), step(nt, z, 5.4, 3.9)); n = noise(nt, co, .75, 7, (1, 1, .8), .62); d = step(nt, math2(nt, 'ADD', n, math2(nt, 'MULTIPLY', low, .16)), .655, .672); d = math2(nt, 'MULTIPLY', d, step(nt, z, 9.0, 7.5))
    e = step(nt, math2(nt, 'ADD', n, math2(nt, 'MULTIPLY', low, .16)), .635, .655); c = mix(nt, c, (.63, .58, .50), math2(nt, 'MULTIPLY', e, step(nt, z, 9.0, 7.5)))
    return shaded(nt, mix(nt, c, bc, d), .9, .6)
baked('plaster', 1, plaster)
baked('istria', 16, lambda nt, co: shaded(nt, worn(nt, co, mix(nt, (.86, .845, .80), (.76, .745, .70), noise(nt, co, 2.4, 6)), (.42, .40, .36), .5, (1.1, 1.9)), .5, .7))
def rust(nt, co):
    c = mix(nt, (.80, .775, .72), (.56, .53, .48), step(nt, noise(nt, co, 9, 5), .42, .62)); return shaded(nt, worn(nt, co, c, (.36, .34, .30), .5, (1.1, 2.0)), .4, .7)
baked('rustic', 16, rust)
baked('rustfar', 16, lambda nt, co: worn(nt, co, mix(nt, (.60, .575, .53), (.44, .415, .38), step(nt, noise(nt, co, 5, 5), .42, .62)), (.30, .28, .25), .5, (1.1, 2.0)))
baked('tiles', 18, lambda nt, co: shaded(nt, mix(nt, mix(nt, (.62, .37, .26), (.74, .49, .36), noise(nt, co, 1.5, 5)), (.36, .30, .24), step(nt, noise(nt, co, .45, 6), .5, .72, 0, .7)), 1.5, .5))
baked('pave', 25, lambda nt, co: shaded(nt, mix(nt, (.50, .49, .47), (.60, .59, .57), noise(nt, co, 1.0, 5)), 1.0, .5))

# ------------------------------------------------------------------ parts
def glaze(g, P, a0, a1, z0, z1, cols, rows, d=-.28, tilt=(), lit=.45, fr=.07, base='gl', gutter=False):
    """a metal curtain of cols x rows panes; [tilt]: panes (col, row from the top) swung open; [lit]: how many have a light behind them after dark"""
    w, h = (a1 - a0) / cols, (z1 - z0) / rows; day = R.random() < .5
    for j in range(rows):
        for i in range(cols):
            m = ('win%d' % R.randrange(2)) if R.random() < lit else base + str(R.choice((0, 1, 1, 2)) if j < rows * .75 else R.choice((0, 0, 1)))
            x0, x1, y1 = a0 + i * w, a0 + (i + 1) * w, z1 - j * h; y0 = y1 - h
            if (i, j) in tilt:
                k = .75; g.face((P(x0, y0 + .12, d + k), P(x1, y0 + .12, d + k), P(x1, y1, d), P(x0, y1, d)), 'gl2', 1); g.face((P(x0, y0 + .10, d + k + .01), P(x1, y0 + .10, d + k + .01), P(x1, y0 + .18, d + k), P(x0, y0 + .18, d + k)), 'alu', 1); quad(g, P, x0, x1, y0, y1, d - .15, 'dark', 1); quad(g, P, x0, x1, y0, y1, d, 'gl3', 2)
            else: quad(g, P, x0, x1, y0, y1, d, m, 0)
    for i in range(cols + 1): x = a0 + i * w; e = fr * (1.4 if i in (0, cols) else 1) / 2; c = min(a1 - e, max(a0 + e, x)); slab(g, P, c - e, c + e, z0, z1, d, d + .09, 'frame', 1); quad(g, P, c - e, c + e, z0, z1, d + .06, 'frame', 2)
    for j in range(rows + 1): z = z0 + j * h; e = fr / 2; c = min(z1 - e, max(z0 + e, z)); slab(g, P, a0, a1, c - e, c + e, d, d + .075, 'frame', 1); quad(g, P, a0, a1, c - e, c + e, d + .05, 'frame', 2)
def door(g, P, a0, a1, z0, z1, d, leaves=2, fr='white'):
    w = (a1 - a0) / leaves; quad(g, P, a0, a1, z0, z1, d - .02, 'win0')
    for i in range(leaves):
        x0, x1 = a0 + i * w, a0 + (i + 1) * w
        for q in ((x0, x0 + .09, z0, z1), (x1 - .09, x1, z0, z1), (x0, x1, z0, z0 + .22), (x0, x1, z1 - .10, z1), (x0, x1, z0 + 1.0, z0 + 1.06)): slab(g, P, *q, d - .02, d + .035, fr, 1)
        h = x1 - .17 if i % 2 == 0 else x0 + .17; slab(g, P, h - .02, h + .02, z0 + .85, z0 + 1.35, d + .03, d + .09, 'steel', 1)
def louvre(g, P, a0, a1, z0, z1, d, m='alu', n=7):
    quad(g, P, a0, a1, z0, z1, d, 'dark', 1); h = (z1 - z0) / n
    for k in range(n): z = z0 + k * h; g.face((P(a0, z, d + .06), P(a1, z, d + .06), P(a1, z + h * .8, d + .01), P(a0, z + h * .8, d + .01)), m, 1)
    quad(g, P, a0, a1, z0, z1, d + .02, m, 2)
def cloth(g, p, u, w, h, cols, sag=.10, lod=0):
    """a flag hanging from [p] along [u]: vertical bands of [cols], a little wave in it"""
    n = 9; u = Vector(u).normalized(); s = u.cross(Vector((0, 0, 1))); f = lambda i, z: tuple(Vector(p) + u * (w * i / n) + s * (sag * math.sin(i * 1.5 + z * 1.2) * (i / n) ** .5) + Vector((0, 0, -z - .10 * w * (i / n) ** 1.6)))
    for i in range(n):
        for k in range(3): g.face((f(i, h * (k + 1) / 3), f(i + 1, h * (k + 1) / 3), f(i + 1, h * k / 3), f(i, h * k / 3)), cols[int(i / n * len(cols))], lod)
    if cols == ('eu',): stars(g, lambda a, b: f(a * n, b * h), w / h, s)
def stars(g, F, asp, s):
    for k in range(12):
        a = tau * k / 12; u, v = .5 + .33 / asp * math.cos(a), .5 + .33 * math.sin(a); e = .045
        for o in (.02, -.02): g.face([tuple(Vector(F(u + du * e / asp, v + dv * e)) + s * o) for du, dv in ((0, -1.2), (1, 0), (0, 1.2), (-1, 0))], 'gold', 1)
def car(g, x, y, a, body='carw', kind='car', police=False):
    """a parked car: a body in six stations, glass, wheels; [kind] car, suv, van"""
    L, W, H, sill = {'car': (4.25, 1.78, 1.46, .55), 'suv': (4.3, 1.86, 1.66, .62), 'van': (5.1, 1.96, 1.98, .60)}[kind]; q = Geo(); h = W / 2
    prof = {'car': [(-.5, .52, .50), (-.485, .86, .60), (-.36, .93, .62), (-.24, 1.40, .55), (.06, 1.46, .55), (.24, .98, .62), (.45, .80, .60), (.5, .58, .50)],
            'suv': [(-.5, .60, .50), (-.49, 1.05, .60), (-.44, 1.58, .55), (-.30, 1.66, .56), (.10, 1.62, .56), (.24, 1.08, .62), (.46, .95, .60), (.5, .62, .50)],
            'van': [(-.5, .62, .50), (-.495, 1.20, .60), (-.475, 1.90, .57), (-.42, 1.98, .57), (.22, 1.95, .57), (.36, 1.18, .62), (.47, .98, .60), (.5, .62, .52)]}[kind]
    belt = {'car': .93, 'suv': 1.04, 'van': 1.14}[kind]; bz = .24
    def ring(px, top, hw): t = min(top, belt); hh = h * min(1, hw / .60); return [(px * L, -hh * .96, bz), (px * L, -hh, sill), (px * L, -hh * .97, t), (px * L, -hh * (.80 if top > belt + .05 else .93), top), (px * L, hh * (.80 if top > belt + .05 else .93), top), (px * L, hh * .97, t), (px * L, hh, sill), (px * L, hh * .96, bz)]
    rs = [ring(*p) for p in prof]
    for i in range(len(rs) - 1):
        for k in range(7):
            up = prof[i][1] > belt + .2 and prof[i + 1][1] > belt + .2; glass = k in (2, 4) and up
            q.face((rs[i][k], rs[i + 1][k], rs[i + 1][k + 1], rs[i][k + 1]), 'black' if glass else body)
        steep = abs(prof[i][1] - prof[i + 1][1]) > .3 and max(prof[i][1], prof[i + 1][1]) > belt + .3
        if steep:
            A, B, C, D = [Vector(v) for v in (rs[i][3], rs[i + 1][3], rs[i + 1][4], rs[i][4])]; m = (A + B + C + D) / 4; o = Vector((0, 0, .012)) + Vector(((-.012 if prof[i][1] < prof[i + 1][1] else .012), 0, 0)); q.face([tuple(m + (v - m) * .90 + o) for v in (A, B, C, D)], 'black')
    q.face(rs[0][::-1], body); q.face(rs[-1], body)
    for sx in (-.31, .31):
        for sy in (-1, 1): tube(q, [(sx * L, sy * (h - .22), .33), (sx * L, sy * (h + .005), .33)], .33, 'rubber', 12, 1); tube(q, [(sx * L, sy * (h - .02), .33), (sx * L, sy * (h + .012), .33)], .20, 'alu', 8, 1)
    for sy in (-1, 1): obox(q, (.488 * L, sy * h * .72, .74), (.03, .17, .07), 0, 'head', 1); obox(q, (-.492 * L, sy * h * .78, .88), (.03, .10, .13), 0, 'tail', 1); obox(q, (.13 * L, sy * (h + .08), belt + .08), (.06, .10, .07), 0, body, 1)
    obox(q, (.502 * L, 0, .45), (.01, .26, .055), 0, 'white', 1); obox(q, (-.502 * L, 0, .60), (.01, .26, .055), 0, 'white', 1)
    if police:
        for sy in (-1, 1): obox(q, (0, sy * (h + .003), .74), (.40 * L, .006, .055), 0, 'carb', 1); obox(q, (0, sy * (h + .003), .655), (.40 * L, .006, .022), 0, 'green', 1)
        top = max(p[1] for p in prof); obox(q, (-.02 * L, 0, top + .06), (.12, .55, .055), 0, 'blueglass', 1)
    g.extend(q, turn(a, (x, y, G)))
def crest(g, P, a, z, k, d=.0):
    poly(g, P, [(a + x, z + y) for x, y in shield(k)], d, d + .10, 'gold', 0, 'gold'); poly(g, P, [(a + x, z + y) for x, y in shield(k * .88)], d + .10, d + .13, 'blue', 0, 'blue')
    # a wave and a star: nobody's arms
    s = k * .16; poly(g, P, [(a + math.cos(math.pi / 2 + tau * i / 10) * s * (1 if i % 2 == 0 else .42), z + .10 * k + math.sin(math.pi / 2 + tau * i / 10) * s * (1 if i % 2 == 0 else .42)) for i in range(10)], d + .13, d + .15, 'gold', 1)
    for j in range(3): zz = z - k * (.18 + .09 * j); w = k * (.33 - .07 * j); poly(g, P, [(a - w, zz), (a + w, zz), (a + w, zz + .035 * k), (a - w, zz + .035 * k)], d + .13, d + .145, 'white', 1)

# ================================================================== the headquarters
def hq():
    g = Geo(); T = G + 12.4; F = G + 1.35; Lx, Ly = 70.0, 26.5
    front = plane((-Lx, Ly, 0), (0, -1, 0), (-1, 0, 0)); road = plane((-Lx, -Ly, 0), (1, 0, 0), (0, -1, 0)); lag = plane((Lx, Ly, 0), (-1, 0, 0), (0, 1, 0)); back = plane((Lx, -Ly, 0), (0, 1, 0), (1, 0, 0)); P = front
    bays = [(6.4 + 9.3 * i, 13.8 + 9.3 * i) for i in range(5)]; zt = T - 2.75
    wall(g, P, 0, 53, G, T, [(a, b, F if i < 4 else G + .1, zt) for i, (a, b) in enumerate(bays)], 'brick', .42, w=2.6, cell=4)
    # ---- bay 1: three rows of glass, corrugated metal below with the board
    a, b = bays[0]; glaze(g, P, a, b, zt - 2.55, zt, 3, 3, lit=.7); quad(g, P, a, b, F, zt - 2.55, -.24, 'corr', w=2); slab(g, P, a, b, zt - 2.68, zt - 2.52, -.24, -.10, 'frame')
    slab(g, P, a + 1.0, b - .55, F + 1.75, F + 4.75, -.24, -.06, 'board'); crest(g, P, a + 2.0, F + 3.15, 1.25, -.06)
    for k, t in enumerate(('SMART', 'CONTROL', 'ROOM')): words(g, P, t, a + 2.85, F + 4.05 - k * .80, .68, 'ink', .03, -.06, 1, .02, 'LEFT', res=2)
    slab(g, P, a + .1, a + 1.9, F + .02, F + 1.45, -.24, -.17, 'grey', w=2); louvre(g, P, a + 2.1, b - .1, F + .05, F + 1.35, -.22, n=9)
    # ---- bay 2: the entrance
    a, b = bays[1]; glaze(g, P, a, b, zt - 2.35, zt, 4, 3, lit=.8); quad(g, P, a, b, F, zt - 2.35, -.40, 'corr', w=2); slab(g, P, a, b, zt - 2.48, zt - 2.32, -.40, -.10, 'frame')
    cz = F + 3.35
    # the canopy: a thin metal wing with a rounded lip, held by five black struts
    pr = [(-.4, cz), (2.3, cz + .05), (2.62, cz + .12), (2.70, cz + .24), (2.60, cz + .34), (2.3, cz + .36), (-.4, cz + .30)]; x0, x1 = a - .55, b + 1.5
    for i in range(len(pr) - 1): p, q = pr[i], pr[i + 1]; g.face((P(x0, p[1], p[0]), P(x0, q[1], q[0]), P(x1, q[1], q[0]), P(x1, p[1], p[0])), 'grey', w=2)
    g.face([P(x0, q[1], q[0]) for q in pr], 'alu'); g.face([P(x1, q[1], q[0]) for q in pr[::-1]], 'alu')
    for k in range(5): s = a + .45 + k * 1.62; tube(g, [P(s, cz + 1.75, -.35), P(s + .25, cz + .36, 1.15)], .055, 'black', 6, 1); slab(g, P, s - .12, s + .12, cz + 1.62, cz + 1.92, -.40, -.28, 'black', 1)
    slab(g, P, a + 2.4, a + 5.2, F, F + 3.05, -.40, -.22, 'white'); door(g, P, a + 2.55, a + 5.05, F + .02, F + 2.35, -.20, 2, 'dark'); quad(g, P, a + 2.55, a + 5.05, F + 2.45, F + 2.95, -.20, 'win1')
    slab(g, P, a + 5.2, b - .1, F, F + 3.05, -.40, -.22, 'white'); door(g, P, a + 5.35, b - .22, F + .02, F + 2.25, -.20, 2, 'dark'); louvre(g, P, a + .15, a + 1.75, F + 1.95, F + 2.75, -.36); louvre(g, P, a + .15, a + 1.75, F + .15, F + .95, -.36)
    for k in range(4): slab(g, P, a + 1.0 + 1.9 * k, a + 1.25 + 1.9 * k, cz - .03, cz + .02, .9, 1.15, 'lamp', 1)
    slab(g, P, b + .35, b + 1.25, F + 1.35, F + 1.75, 0, .03, 'white', 1); words(g, P, 'INGRESSO', b + .80, F + 1.62, .12, 'ink', .006, .03, 1, .01); words(g, P, 'CENTRALE OPERATIVA', b + .80, F + 1.47, .075, 'ink', .006, .03, 1, .01)
    # ---- bays 3-5: glass from top to bottom, a few lights swung open at the top
    glaze(g, P, *bays[2], F, zt, 4, 9, tilt={(3, 0)}, lit=.30); glaze(g, P, *bays[3], F, zt, 4, 9, tilt={(0, 1), (1, 1), (2, 1), (3, 1)}, lit=.30); a, b = bays[4]; glaze(g, P, a, b, G + 3.4, zt, 4, 7, tilt={(0, 1), (1, 1), (2, 1)}, lit=.30)
    glaze(g, P, a, a + 2.4, G + .1, G + 3.4, 2, 2, lit=.5); glaze(g, P, b - 2.2, b, G + .1, G + 3.4, 2, 2, lit=.5); slab(g, P, a + 2.4, b - 2.2, G + .1, G + 3.4, -.30, -.22, 'frame'); door(g, P, a + 2.5, b - 2.3, G + .12, G + 2.5, -.18, 2, 'frame'); quad(g, P, a + 2.5, b - 2.3, G + 2.6, G + 3.3, -.20, 'win0')
    slab(g, P, a - 1.4, b + 1.0, G + 3.62, G + 3.95, -.3, 2.9, 'grey', w=2); [slab(g, P, a + 1 + k * 1.8, a + 1.25 + k * 1.8, G + 3.59, G + 3.63, 1.2, 1.45, 'lamp', 1) for k in range(4)]
    # ---- letters, arms, floodlights, cameras
    words(g, P, 'POLIZIA  LOCALE  VENEZIA', 24.0, T - 1.42, 1.28, 'letters', .16, .06, 0, .012, width=32.5, side='lettersd', space=1.35, res=2); crest(g, P, 3.45, T - 2.95, 2.55, .04)
    for k in range(6): s = (4.0, 15.6, 24.9, 34.2, 43.5, 52)[k]; z = (T - 5.3) if k == 0 else zt + .25; tube(g, [P(s, z, 0), P(s, z + .06, .42)], .025, 'dark', 5, 1); slab(g, P, s - .17, s + .17, z - .02, z + .16, .36, .52, 'dark', 1); quad(g, P, s - .14, s + .14, z + .0, z + .14, .525, 'lamp', 1)
    for s in (.35, 52.6): slab(g, P, s - .08, s + .08, F + 4.6, F + 4.75, 0, .45, 'white', 1); slab(g, P, s - .10, s + .10, F + 4.42, F + 4.62, .20, .62, 'white', 1)
    # ---- the raised forecourt: retaining walls of brick with a stone cap, nine wide steps
    D = 4.4; A0, A1, S0, S1 = -.6, 44.2, 15.0, 25.6; W = F + 1.0
    def flr(a0, a1, d0, d1): g.face((P(a0, F, d1), P(a1, F, d1), P(a1, F, d0), P(a0, F, d0)), 'pave', w=.8)
    flr(A0, S0, 0, D); flr(S0, S1, 0, D); flr(S1, A1, 0, D)
    def para(a0, a1, d0, d1, top=W, n='brick'):
        slab(g, P, a0, a1, G - .05, top, d0, d1, n, w=2, back=True); slab(g, P, a0 - .05, a1 + .05, top, top + .09, d0 - .05, d1 + .05, 'concrete', back=True)
    para(A0, S0 - .02, D, D + .35); para(A0, A0 + .35, 0, D); para(S1 + .02, A1, D, D + .35); para(A1 - .35, A1, 0, D); para(S0 - .37, S0 - .02, D + .35, D + 3.2, F + .95); para(S1 + .02, S1 + .37, D + .35, D + 3.2, F + .55)
    n = 9; h = (F - G) / n
    for k in range(n): z = F - k * h; d = D + k * .33; g.face((P(S0, z - h, d + .0), P(S1, z - h, d), P(S1, z, d), P(S0, z, d)), 'stepst', w=2); g.face((P(S0, z - h, d + .33), P(S1, z - h, d + .33), P(S1, z - h, d), P(S0, z - h, d)), 'stepst', w=2)
    for s in (S0 + .10, (S0 + S1) / 2, S1 - .10): tube(g, [P(s, F + .02, D - .5), P(s, F + .95, D - .5), P(s, F + .95, D), P(s, G + 1.0, D + n * .33), P(s, G + .02, D + n * .33)], .024, 'steel', 6, 1)
    for s in (28.5, 31.2, 38.0): slab(g, P, s, s + 2.0, F, F + .55, D - 1.0, D - .1, 'concrete', 1, back=True); [obox(g, P(s + .2 + .27 * k, F + .75 + .1 * R.random(), D - .55 + .1 * R.random()), (.17, .17, .20), R.random() * 3, 'leaf', 1, tilt=R.random()) for k in range(7)]
    louvre(g, P, 11.2, 12.4, G + .2, G + 1.1, D + .37); slab(g, P, 12.7, 13.2, G + .9, G + 1.7, D + .35, D + .55, 'grey', 1)
    # ---- the long sides: strips of windows at two heights; towards the road a canopy with the old loading doors
    def strips(Q, L, w0=5.4, lower=lambda k: True, n=12):
        hs = []
        for k in range(n):
            a = w0 + 11.2 * k; hs.append((a, a + 8, T - 4.9, T - 2.8))
            if lower(k): hs.append((a, a + 8, G + 2.3, G + 4.2))
        return hs
    H = strips(road, 140, lower=lambda k: k in (0, 1, 11)); DR = [(5.4 + 11.2 * k + 1.6, 5.4 + 11.2 * k + 6.4, G + 1.0, G + 4.7) for k in range(2, 11)]
    wall(g, road, 0, 140, G, T, H + DR, 'brick', .30, w=1.0, cell=5)
    for h_ in H: glaze(g, road, *h_, 4, 2, -.22, lit=.35)
    for i, (a, b, z0, z1) in enumerate(DR):
        g.face([road(*q, -.28) for q in ((a, z0), (b, z0), (b, z1), (a, z1))], 'grey', w=.8)
        for k in range(1, 12): z = z0 + (z1 - z0) * k / 12; slab(g, road, a, b, z - .02, z + .02, -.28, -.24, 'steel', 1)
        words(g, road, str(i + 1), (a + b) / 2, z1 + .30, .5, 'white', .012, .0, 1, .02)
        for s in (a - .15, b + .15): slab(g, road, s - .10, s + .10, G, G + 1.9, .02, .22, 'yellow', 1)
    c0, c1 = 26.0, 128.6; slab(g, road, c0, c1, G + 5.15, G + 5.62, 0, 4.2, 'grey', w=.6); slab(g, road, c0, c1, G, G + 1.0, 0, 2.6, 'concrete', w=.6); slab(g, road, c0, c1, G + .80, G + .98, 2.6, 2.68, 'yellow')
    for k in range(10): s = c0 + .4 + k * (c1 - c0 - .8) / 9; p = road(s, 0, 3.9); cyl(g, p[0], p[1], G, G + 5.15, .11, 'steel', 8); slab(g, road, s + 5.4, s + 5.9, G + 5.11, G + 5.16, 1.8, 2.1, 'cool', 1) if k < 9 else None
    H = strips(lag, 140, w0=5.4); wall(g, lag, 0, 140, G - .4, T, H, 'brick', .30, w=1.0, cell=5); [glaze(g, lag, *h_, 4, 2, -.22, lit=.45) for h_ in H]
    H = [(5.0 + 11.6 * k, 13.0 + 11.6 * k, z0, z1) for k in range(4) for z0, z1 in ((T - 4.9, T - 2.8), (G + 2.3, G + 4.2))]; wall(g, back, 0, 53, G, T, H, 'brick', .30, w=1.0, cell=5); [glaze(g, back, *h_, 4, 2, -.22, lit=.35) for h_ in H]
    words(g, lag, 'POLIZIA LOCALE', 124.5, T - 1.4, 1.2, 'letters', .14, .05, 0, .012, width=18, side='lettersd', space=1.3, res=2)      # what one reads from the lagoon
    for Q, L in ((road, 140), (lag, 140), (back, 53)):
        for k in range(int(L / 22.4) + 1): s = min(L - .5, 3.8 + 22.4 * k); tube(g, [Q(s, G, .10), Q(s, T - .5, .10)], .06, 'copper', 6, 1); slab(g, Q, s - .16, s + .16, T - .75, T - .45, 0, .22, 'copper', 1)
    # ---- the roof behind its parapet
    rz = T - .75; g.face(((-Lx + .4, -Ly + .4, rz), (Lx - .4, -Ly + .4, rz), (Lx - .4, Ly - .4, rz), (-Lx + .4, Ly - .4, rz)), 'roof', w=.10)
    for q in ((-Lx - .06, Lx + .06, -Ly - .06, -Ly + .42), (-Lx - .06, Lx + .06, Ly - .42, Ly + .06), (-Lx - .06, -Lx + .42, -Ly + .42, Ly - .42), (Lx - .42, Lx + .06, -Ly + .42, Ly - .42)): box(g, *q, T - .02, T + .09, 'grey', w=.5); 
    for q in ((-Lx + .4, Lx - .4, -Ly + .4, -Ly + .4), (-Lx + .4, Lx - .4, Ly - .4, Ly - .4)): g.face(((q[0], q[2], rz), (q[1], q[2], rz), (q[1], q[2], T), (q[0], q[2], T)), 'grey', w=.2)
    for x in (-Lx + .4, Lx - .4): g.face(((x, -Ly + .4, rz), (x, Ly - .4, rz), (x, Ly - .4, T), (x, -Ly + .4, T)), 'grey', w=.2)
    for k in range(9): x = -48 + 12 * k; box(g, x, x + 6, -3, 3, rz, rz + .55, 'grey', w=.3, skip='zZ'); g.face(((x, -3, rz + .55), (x + 6, -3, rz + .55), (x + 6, 0, rz + 1.5), (x, 0, rz + 1.5)), 'gl2'); g.face(((x + 6, 3, rz + .55), (x, 3, rz + .55), (x, 0, rz + 1.5), (x + 6, 0, rz + 1.5)), 'gl1'); g.face(((x, 3, rz + .55), (x, -3, rz + .55), (x, 0, rz + 1.5)), 'alu'); g.face(((x + 6, -3, rz + .55), (x + 6, 3, rz + .55), (x + 6, 0, rz + 1.5)), 'alu')
    for x, y in ((-52, 14), (-44, 14), (-20, -15), (6, 15), (30, -14), (52, 13)):
        box(g, x, x + 4.4, y, y + 2.2, rz + .25, rz + 2.0, 'grey', w=.6)
        for s in (1.1, 3.3): lathe(g, (x + s, y + 1.1, rz + 2.0), [(.78, 0), (.78, .22), (.70, .22), (.05, .12)], 'dark', 14, 1)
        for s in (.2, 4.2): box(g, x + s - .1, x + s + .1, y, y + 2.2, rz, rz + .25, 'dark', 1)
        louvre(g, plane((x, y, 0), (1, 0, 0), (0, -1, 0)), .3, 4.1, rz + .5, rz + 1.8, .01, n=8)
    box(g, -62, -57, -6, 1, rz, rz + 2.9, 'brick', w=.8); obox(g, (-59.5, -2.5, rz + 2.98), (2.8, 3.8, .08), 0, 'grey', w=.5)      # the stairs' head
    # the control room's mast
    mx, my = -60, 12; m0, m1 = rz, rz + 9.5
    for sx, sy in ((-1, -1), (1, -1), (1, 1), (-1, 1)): tube(g, [(mx + sx * .45, my + sy * .45, m0), (mx + sx * .16, my + sy * .16, m1)], .035, 'steel', 5)
    for k in range(9):
        z = m0 + k * 1.05; e = .45 - .29 * (z - m0) / 9.5; f = .45 - .29 * (z + 1.05 - m0) / 9.5
        for (ax, ay), (bx, by) in (((-1, -1), (1, -1)), ((1, -1), (1, 1)), ((1, 1), (-1, 1)), ((-1, 1), (-1, -1))): tube(g, [(mx + ax * e, my + ay * e, z), (mx + bx * f, my + by * f, z + 1.05)], .016, 'steel', 4, 1, False)
    for z, an in ((m0 + 5.5, 2.4), (m0 + 7.2, -.6)): c = Vector((mx + .5 * math.cos(an), my + .5 * math.sin(an), z)); tube(g, [c, c + Vector((math.cos(an) * .22, math.sin(an) * .22, 0))], [.12, .42], 'white', 12, 1)
    for k in range(3): an = k * 2.1; tube(g, [(mx + .3 * math.cos(an), my + .3 * math.sin(an), m1 - .3), (mx + .3 * math.cos(an), my + .3 * math.sin(an), m1 + 1.9)], .018, 'white', 5, 1)
    lathe(g, (mx, my, m1 + .1), [(.08, 0), (.08, .22), (.001, .28)], 'red', 8, 1)
    # ---- in front: flags, bays with cars, a van, the gatehouse towards the road
    fx = -Lx - 9.4
    for k, c in enumerate((('green', 'white', 'red'), ('eu',), ('red', 'gold'))):
        y = -2.6 - 2.3 * k; cyl(g, fx, y, G, G + 8.4, .055, 'white', 8, r2=.035); lathe(g, (fx, y, G + 8.4), [(.03, 0), (.08, .06), (.05, .14), (.001, .17)], 'gold', 8, 1); lathe(g, (fx, y, G), [(.28, 0), (.28, .22), (.10, .30), (.06, .30)], 'concrete', 10, 1); cloth(g, (fx, y - .04, G + 8.25), (-.35, -.94, 0), 1.75, 1.15, c, .13)
    def bayrow(x0, y0, n, dy, ln): 
        for k in range(n + 1): box(g, x0 - ln, x0, y0 - k * dy - .06, y0 - k * dy + .06, G + .012, G + .03, 'line', 1, skip='zxXyY')
        box(g, x0 - .06, x0 + .06, y0 - n * dy, y0, G + .012, G + .032, 'line', 1, skip='zxXyY')
    bayrow(-Lx - 5.3, 25.8, 5, 2.55, 5.2); bayrow(-Lx - 6.4, -9.5, 6, 2.6, 5.2)
    for k, c, t, pol in ((0, 'carw', 'suv', True), (1, 'carw', 'van', True), (3, 'carw', 'car', True), (4, 'carw', 'suv', True)): car(g, -Lx - 7.9 - (.3 if t == 'van' else 0), 25.8 - 2.55 * (k + .5), math.pi if k % 2 else 0, c, t, pol)
    for k, c, t in ((0, 'carg', 'car'), (1, 'carb', 'suv'), (3, 'carr', 'car'), (5, 'carw', 'car')): car(g, -Lx - 9.0, -9.5 - 2.6 * (k + .5), 0 if k % 2 else math.pi, c, t)
    q = Geo(); K = [plane((-4, -2.4, 0), (1, 0, 0), (0, -1, 0)), plane((4, -2.4, 0), (0, 1, 0), (1, 0, 0)), plane((4, 2.4, 0), (-1, 0, 0), (0, 1, 0)), plane((-4, 2.4, 0), (0, -1, 0), (-1, 0, 0))]
    for i, k in enumerate(K): L = 8 if i % 2 == 0 else 4.8; h_ = [(.7, 3.4, G + 1.0, G + 2.5), (4.6, 7.3, G + 1.0, G + 2.5)] if i % 2 == 0 else [(.9, 3.9, G + 1.0, G + 2.5)]; wall(q, k, 0, L, G, G + 3.0, h_, 'grey', .12); [glaze(q, k, *w_, 3, 2, -.1, lit=.8) for w_ in h_]
    box(q, -5.4, 5.4, -3.8, 3.8, G + 3.0, G + 3.38, 'grey', w=.6); g.extend(q, turn(0, (-54, -38, 0)))
    for k in range(7): cyl(g, -61.5, -31 - 1.6 * k, G, G + .95, .06, 'yellow', 8, 1)
    tube(g, [(-48.6, -35.4, G + 1.0), (-48.6, -30.6, G + 1.0)], .06, 'red', 6, 1); box(g, -48.9, -48.3, -36.0, -35.4, G, G + 1.15, 'yellow', 1)       # the barrier
    return g

# ================================================================== the Commissariato San Marco
def sl():
    g = Geo(); E = G + 15.3; Y0 = -16.0; P = plane((0, Y0, 0), (0, 1, 0), (1, 0, 0)); C = 23.0; W = 31.8
    ca = [C - 7.3, C - 4.35, C - 2.25, C + 2.25, C + 4.35, C + 7.3]; la = [1.7, 4.4, 7.1, 9.8, 12.3]
    holes = []; wins = []                       # (a0, a1, z0, z1, kind)
    def win(c, w, z0, z1, kind): h = (c - w / 2, c + w / 2, G + z0, G + z1); holes.append(h); wins.append((*h, kind))
    # ground floor: the grille windows and the side door
    win(ca[1], 1.2, 2.05, 3.05, 'grille'); win(ca[4], 1.15, .15, 2.95, 'side'); win(ca[0], 1.1, 2.05, 3.05, 'grille'); win(ca[5], 1.1, 2.05, 3.05, 'grille'); [win(a, .95, 2.05, 3.0, 'grille') for a in la]
    # mezzanine, main floor with its overlights, attic
    for i, a in enumerate(ca): win(a, 1.25, 4.3, 6.45, 'leaded' if i in (2, 3) else ('shut' if i in (0, 1) else 'open'))
    for i, a in enumerate(ca): win(a, 1.3, 7.45 if i in (2, 3) else 8.1, 11.0, 'french' if i in (2, 3) else ('shut' if i in (1, 5) else 'open')); win(a, 1.2, 11.55, 12.25, 'small')
    for i, a in enumerate(ca): win(a, 1.15, 13.0, 14.35, 'open' if i in (0, 4, 5) else 'plain')
    win(C, 1.15, 13.0, 14.35, 'plain')
    for i, a in enumerate(la):
        win(a, 1.0, 4.4, 6.2, 'open' if i % 2 else 'shut'); win(a, 1.05, 8.0, 10.3, 'open' if i % 3 else 'shut'); win(a, 1.0, 12.6, 14.1, 'open' if i in (1, 4) else 'plain')
    BW, BR, BT = 1.02, 1.02, 3.95; win(C, 2 * BW, .15, BT, 'portal')
    base = G + 1.85
    wall(g, P, 0, W, base, E, [h for h in holes if h[3] > base] + [(C - 1.02, C + 1.02, G + BT + .33, G + BT + .33 + 1.02 + .02), (C - .9, C + .9, G + 7.45, G + 12.2)], 'plaster', .30, 'istria', w=4.0, cell=3)
    wall(g, P, 0, W, G - .02, base, [h for h in holes if h[2] < base], 'rustfar', .30, 'istria', w=2.0, cell=3)
    # the rusticated base: blocks with their joints, and its cap
    x = 0.0; blocks = []
    for r in range(3):
        z0 = G + .02 + r * .60; x = 0 if r % 2 == 0 else -.8
        while x < W:
            n = x + R.uniform(1.35, 2.0); a, b = max(0, x) + .02, min(W, n) - .02; x = n
            for h in holes:
                if h[2] < base - .05 and a < h[1] + .42 and b > h[0] - .42: 
                    if a < h[0] - .42: b = h[0] - .44
                    else: a = h[1] + .44
            if b - a > .25: slab(g, P, a, b, z0, z0 + .565, 0, .055 + .02 * R.random(), 'rustic', 1, 1.4)
    for a, b in ((0, C - 1.62), (C + 1.62, ca[4] - .95), (ca[4] + .95, W)): slab(g, P, a, b, base - .02, base + .16, 0, .12, 'istria', w=1.6)
    # ---- windows: stone frame, what is in it
    for a, b, z0, z1, k in wins:
        if k == 'portal': continue
        f = .16; m = 'istria'
        for q in ((a - f, a, z0 - f, z1 + f), (b, b + f, z0 - f, z1 + f), (a, b, z1, z1 + f)): slab(g, P, *q, 0, .055, m, w=1.4)
        slab(g, P, a - f - .05, b + f + .05, z0 - f, z0, 0, .13 if k not in ('small', 'grille') else .07, m, w=1.4)
        w = b - a; lit = R.random() < .5; pane = 'win1' if lit else R.choice(('gl0', 'gl3', 'curtain')); d = -.22
        if k == 'grille': quad(g, P, a, b, z0, z1, d, 'gl3'); [tube(g, [P(a + w * i / 7, z0, -.06), P(a + w * i / 7, z1, -.06)], .011, 'iron', 4, 1, False) for i in range(1, 7)]; [slab(g, P, a, b, z0 + (z1 - z0) * i / 6 - .012, z0 + (z1 - z0) * i / 6 + .012, -.07, -.05, 'iron', 1) for i in range(1, 6)]
        elif k == 'side': quad(g, P, a, b, z0, z1, d, 'shutter'); [slab(g, P, a + .08 + w * i / 2, a - .08 + w * (i + 1) / 2, z0 + .2 + j * 1.35, z0 + 1.35 + j * 1.35, d, d + .03, 'shutter', 1) for i in range(2) for j in range(2)]; slab(g, P, a, b, z0 - .15, z0, -.2, .25, 'istria')
        elif k == 'shut':
            for i in range(2):
                x0 = a + i * w / 2 + .01; x1 = x0 + w / 2 - .02; slab(g, P, x0, x1, z0, z1, -.03, .015, 'shutter')
                for j in range(int((z1 - z0) / .11)): z = z0 + .08 + j * .11; g.face((P(x0 + .06, z, .035), P(x1 - .06, z, .035), P(x1 - .06, z + .07, .017), P(x0 + .06, z + .07, .017)), 'shutter', 1)
        else:
            quad(g, P, a, b, z0, z1, d, pane); n = 2 if k != 'small' else 2; e = .045
            for i in range(n + 1): c = min(b - e, max(a + e, a + w * i / n)); slab(g, P, c - e, c + e, z0, z1, d, d + .05, 'woodf', 0 if i in (0, n) else 1)
            for z in ([z0 + e, z1 - e] + ([z0 + (z1 - z0) * .62] if k in ('leaded', 'french') else [z0 + (z1 - z0) * .5] if k != 'small' else [])): slab(g, P, a, b, z - e * .8, z + e * .8, d, d + .045, 'woodf', 1)
            if k == 'leaded':
                for i in range(1, 8): t = w * i / 8; tube(g, [P(a + t, z0, d + .012), P(a + t, z1, d + .012)], .006, 'iron', 3, 1, False)
            if k == 'open':
                for s in (-1, 1):
                    x = a - f if s < 0 else b + f; hw = w / 2; an = R.uniform(.05, .30); c, si = math.cos(an), math.sin(an); q0, q1 = (x, .07), (x + s * hw * c, .07 + hw * si); th = .035; F = lambda t, z, o: P(q0[0] + (q1[0] - q0[0]) * t, z, q0[1] + (q1[1] - q0[1]) * t + o)
                    r = [(0, z0), (1, z0), (1, z1), (0, z1)]; r = r if s > 0 else r[::-1]
                    g.face([F(t, z, th) for t, z in r], 'shutter'); g.face([F(t, z, 0) for t, z in r[::-1]], 'shutter')
                    for t0, z_0, t1, z_1 in ((0, z0, 1, z0), (1, z0, 1, z1), (1, z1, 0, z1)): g.face((F(t0, z_0, 0), F(t1, z_1, 0), F(t1, z_1, th), F(t0, z_0, th)), 'shutter')
                    for j in range(int((z1 - z0 - .2) / .11)): z = z0 + .1 + j * .11; g.face([F(t, zz, o) for t, zz, o in ((.12, z, th + .022), (.88, z, th + .022), (.88, z + .07, th + .003), (.12, z + .07, th + .003))], 'shutter', 1)
    # ---- the portal: jambs with a twisted moulding, lintel, the arch with its key and the iron fanlight, the lit sign
    zs = G + BT + .33; J = .58
    for s in (-1, 1):
        a0, a1 = sorted((C + s * BW, C + s * (BW + J))); slab(g, P, a0, a1, G, G + 1.15, -.35, .17, 'istria', w=3); slab(g, P, a0 + (.05 if s > 0 else .0), a1 - (.0 if s > 0 else .05), G + 1.15, G + BT, -.35, .11, 'istria', w=3)
        x = C + s * (BW + .09); tube(g, [P(x + .006 * math.cos(k * 1.1), G + 1.2 + k * .085, .12 + .006 * math.sin(k * 1.1)) for k in range(33)], .042, 'istria', 5, 1)
        slab(g, P, a0 - .04, a1 + .04, G + BT, zs, -.35, .20, 'istria', w=3)
        # the frame that runs up round the arch
        a2 = C + s * (BW + J); slab(g, P, min(a2, a2 - s * .16), max(a2, a2 - s * .16), zs, G + 7.05, 0, .09, 'istria', w=2)
        for k in range(26): z = zs + .06 + k * .105; slab(g, P, a2 - s * .05 - .035, a2 - s * .05 + .035, z, z + .06, .09, .12, 'istria', 1)
    slab(g, P, C - BW - .1, C + BW + .1, G + BT, zs, -.35, .16, 'istria', w=3); slab(g, P, C - BW - J, C + BW + J, G + 6.90, G + 7.06, 0, .09, 'istria', w=2)
    n = 18; arc = lambda r, t: (C + r * math.cos(t), zs + r * math.sin(t))
    for k in range(n):
        t0, t1 = math.pi * k / n, math.pi * (k + 1) / n; r0, r1 = 1.0, 1.42; q = [arc(r0, t0), arc(r1, t0), arc(r1, t1), arc(r0, t1)]
        g.face([P(*p, .10) for p in q], 'istria', 0, 3); g.face((P(*q[1], 0), P(*q[2], 0), P(*q[2], .10), P(*q[1], .10)), 'istria', 0, 2); g.face((P(*q[3], -.30), P(*q[0], -.30), P(*q[0], .10), P(*q[3], .10)), 'istria', 0, 2)
        # the corners left between the round arch and its square hole
        m = lambda p: P(p[0], p[1], .002); c1 = (C + 1.04 * (1 if math.cos((t0 + t1) / 2) > 0 else -1), zs + 1.04); g.face((m(arc(1.0, t0)), m(c1), m(arc(1.0, t1))), 'istria', 0, 1)
        g.face((P(C, zs, -.26), P(*arc(1.0, t0), -.26), P(*arc(1.0, t1), -.26)), 'win0' if k % 6 else 'gl3')
    slab(g, P, C - .17, C + .17, zs + .93, zs + 1.68, 0, .19, 'istria', w=3)
    for k in range(1, 12): t = math.pi * k / 12; tube(g, [P(*arc(.42, t), -.10), P(*arc(1.0, t), -.10)], .013, 'iron', 4, 1, False)
    for r in (.42, .72, .98): tube(g, [P(*arc(r, math.pi * k / 16), -.10) for k in range(17)], .015, 'iron', 4, 1, False)
    for k in range(6): t = math.pi * (k + .5) / 6; c = arc(.72, t); tube(g, [P(c[0] + .13 * math.cos(q / 8 * tau) * (1 - q / 14), c[1] + .13 * math.sin(q / 8 * tau) * (1 - q / 14), -.09) for q in range(11)], .010, 'iron', 4, 1, False)
    oval = lambda r: [(C + .80 * r * math.cos(tau * k / 24), zs + .46 + r * math.sin(tau * k / 24)) for k in range(24)]; poly(g, P, oval(.40), -.10, -.05, 'sigw', 0, 'white'); poly(g, P, oval(.24), -.05, -.044, 'gl2', 1)
    poly(g, P, [(C + x, zs + .47 + z) for x, z in shield(.30)], -.044, -.03, 'gold', 1); poly(g, P, [(C + x, zs + .47 + z) for x, z in shield(.25)], -.03, -.022, 'blue', 1)
    slab(g, P, C - BW + .02, C + BW - .02, G + BT - .66, G + BT - .04, -.10, .06, 'sigb'); slab(g, P, C - BW + .05, C + BW - .05, G + BT - .37, G + BT - .33, .06, .064, 'sigw', 1); words(g, P, 'POLIZIA', C, G + BT - .35, .50, 'sigw', .012, .064, 0, .035, width=1.62, space=1.1, shear=.22)
    slab(g, P, C - BW + .02, C + BW - .02, G + BT - .69, G + BT - .66, -.10, .08, 'alu', 1); slab(g, P, C - BW + .02, C + BW - .02, G + BT - .04, G + BT, -.10, .08, 'alu', 1)
    # the entrance behind: lit walls, a glass door, two steps, the green leaves folded back
    for s in (-1, 1): x = C + s * BW; g.face([P(x, z, d) for z, d in (((G, -1.6), (G, -.3), (G + BT, -.3), (G + BT, -1.6)) if s < 0 else ((G, -.3), (G, -1.6), (G + BT, -1.6), (G + BT, -.3)))], 'plaster', 0, .8); slab(g, P, min(x, x - s * .06), max(x, x - s * .06), G + .16, G + 3.2, -1.15, -.32, 'shutter')
    g.face((P(C - BW, G + .30, -.9), P(C + BW, G + .30, -.9), P(C + BW, G + .30, -1.6), P(C - BW, G + .30, -1.6)), 'istria'); slab(g, P, C - BW, C + BW, G, G + .16, -.9, -.05, 'istria', w=1.5); slab(g, P, C - BW, C + BW, G + .16, G + .30, -1.6, -.9, 'istria', w=1.5)
    slab(g, P, C - BW, C + BW, G + .1, G + BT, -1.62, -1.60, 'win0'); door(g, P, C - .86, C + .86, G + .30, G + 2.75, -1.56, 2, 'black'); slab(g, P, C - .10, C + .10, G + 3.35, G + 3.42, -1.1, -.6, 'lamp', 1)
    # ---- courses, plaque, intercom, cameras, lantern, pipes
    for z in (4.05, 7.10): 
        for a, b in ((14.2, C - 1.62), (C + 1.62, W)) if z < 5 else ((14.2, W),): slab(g, P, a, b, G + z - .09, G + z + .09, 0, .085, 'istria', w=1.5)
    slab(g, P, C - 2.95, C - 1.95, G + 2.35, G + 2.95, 0, .05, 'istria', 1, 3); words(g, P, 'COMMISSARIATO DI P.S.', C - 2.45, G + 2.72, .085, 'ink', .004, .05, 1, .008); words(g, P, 'S. MARCO', C - 2.45, G + 2.55, .085, 'ink', .004, .05, 1, .008); slab(g, P, C - 1.80, C - 1.66, G + 2.0, G + 2.25, 0, .04, 'alu', 1)
    for a in (C - 3.4, C + 3.35): slab(g, P, a - .04, a + .04, G + 3.6, G + 3.68, 0, .35, 'white', 1); slab(g, P, a - .07, a + .07, G + 3.46, G + 3.60, .15, .50, 'white', 1)
    for a in (8.4, C + 5.9): tube(g, [P(a, G + 3.9, 0), P(a, G + 4.1, .35), P(a, G + 3.95, .62)], .02, 'iron', 5, 1); q = P(a, G + 3.55, .62); lathe(g, q, [(.06, 0), (.13, .08), (.15, .30, 'lamp'), (.17, .33, 'iron'), (.02, .46, 'iron')], 'iron', 6, 1)
    for a in (13.9, C + 3.32, 31.4): tube(g, [P(a, G + (.1 if a != C + 3.32 else 3.2), .10), P(a, E - .55, .10), P(a, E - .2, .42)], .055, 'copper', 7)
    # ---- the balcony under the three middle windows, its balusters, the flags
    b0, b1 = C - 3.25, C + 3.25; slab(g, P, b0, b1, G + 7.18, G + 7.38, 0, .62, 'istria', w=2); slab(g, P, b0 - .05, b1 + .05, G + 8.22, G + 8.36, .40, .66, 'istria', w=2, back=True)
    for a in (b0 + .15, C - 2.9 + 1.55, C + 2.9 - 1.55, b1 - .15): slab(g, P, a - .13, a + .13, G + 7.38, G + 8.22, .43, .63, 'istria', w=1.5, back=True)
    for a in [b0 + .45 + k * .235 for k in range(int((6.5 - .8) / .235))]:
        if min(abs(a - q) for q in (C - 1.35, C + 1.35)) < .2: continue
        lathe(g, P(a, G + 7.38, .53), [(.07, 0), (.05, .07), (.085, .24), (.035, .52), (.045, .62), (.07, .78), (.07, .84)], 'istria', 7, 1, .8)
    quad(g, P, b0, b1, G + 7.38, G + 8.22, .53, 'istria', 2, .5) if False else None
    for a in (b0 + .5, C - 1.15, C + 1.15, b1 - .5): poly(g, P, [(a - .10, G + 6.82), (a + .10, G + 6.82), (a + .10, G + 7.18), (a - .10, G + 7.18)], 0, .45, 'istria', 1)
    # the round-headed middle window
    z0, zz = G + 7.45, G + 11.0; r = .9
    quad(g, P, C - r, C + r, z0, zz, -.22, 'win1'); 
    for k in range(12):
        t0, t1 = math.pi * k / 12, math.pi * (k + 1) / 12; q = lambda r_, t: (C + r_ * math.cos(t), zz + r_ * math.sin(t)); g.face((P(C, zz, -.22), P(*q(r, t0), -.22), P(*q(r, t1), -.22)), 'win1'); g.face([P(*p, .06) for p in (q(r, t0), q(r + .2, t0), q(r + .2, t1), q(r, t1))], 'istria', 0, 2); g.face((P(*q(r, t1), -.22), P(*q(r, t0), -.22), P(*q(r, t0), .06), P(*q(r, t1), .06)), 'istria'); g.face((P(*q(r + .2, t0), 0), P(*q(r + .2, t1), 0), P(*q(r + .2, t1), .06), P(*q(r + .2, t0), .06)), 'istria', 1)
        s = 1 if math.cos((t0 + t1) / 2) > 0 else -1; g.face((P(*q(r, t0), .003), P(C + s * r, zz + 1.2, .003), P(*q(r, t1), .003)), 'plaster', 0, 1); 
        if k in (5, 6): g.face((P(*q(r, t0), .003), P(C + r, zz + 1.2, .003), P(C - r, zz + 1.2, .003), P(*q(r, t1), .003)) if k == 5 else (P(*q(r, t0), .003), P(C - r, zz + 1.2, .003), P(*q(r, t1), .003)), 'plaster', 0, 1)
    for s in (-1, 1): slab(g, P, min(C + s * r, C + s * (r + .2)), max(C + s * r, C + s * (r + .2)), z0, zz, 0, .06, 'istria', w=2)
    for x in (-r + .05, -.0, r - .05): slab(g, P, C + x - .05, C + x + .05, z0, zz + (.85 if x == 0 else .2), -.22, -.16, 'woodf', 1)
    for z in (z0 + .9, z0 + 1.9, zz): slab(g, P, C - r, C + r, z - .035, z + .035, -.22, -.17, 'woodf', 1)
    for s, c in ((-1, ('green', 'white', 'red')), (1, ('eu',))): a = C + s * .55; p0, p1 = P(a, G + 7.9, .55), P(a + s * .25, G + 10.3, 1.65); tube(g, [p0, p1], .024, 'white', 6); q = P(a + s * .24, G + 10.2, 1.6); cloth(g, q, (-.55 if s < 0 else -.40, s * .30, -1.6), 1.5, .95, c, .12) if False else drape(g, P, a + s * .24, G + 10.2, 1.6, a, G + 8.9, 1.0, c)
    # ---- cornice, the attic's panels
    slab(g, P, 0, W, E - .30, E - .12, 0, .16, 'istria', w=1.2); slab(g, P, 0, W, E - .12, E + .06, 0, .46, 'istria', w=1.2); [slab(g, P, a, a + .16, E - .30, E - .12, .16, .38, 'istria', 1, .6) for a in [.25 + .52 * k for k in range(61)]]
    for a in (ca[2], C, ca[3]): slab(g, P, a - .75, a + .75, G + 12.30, G + 12.42, 0, .14, 'istria', w=1.2); [lathe(g, P(a - .52 + .21 * k, G + 12.42, .07), [(.05, 0), (.065, .14), (.03, .33), (.05, .42)], 'istria', 6, 1, .6) for k in range(6)]
    # ---- the rest of the block on its real outline (metres from the origin: the map's building), courtyard and all
    ring = [(393.39, 336.99), (390.28, 337.02), (390.35, 334.71), (387.31, 334.54), (387.45, 329.79), (382.48, 329.9), (382.44, 330.41), (380.78, 330.29), (380.8, 329.89), (379.9, 329.83), (380.55, 312.58), (372.67, 312.51), (372.88, 307.28), (379.11, 307.72), (379.21, 301.61), (385.56, 301.52), (385.75, 295.09), (408.77, 295.02)]
    ring2 = [(407.87, 326.81), (391.5, 326.94), (391.41, 329.85), (392.21, 329.85), (392.2, 332.92), (393.53, 332.94), (393.46, 335.15), (393.39, 336.99)]; court = [(398.84, 309.6), (398.91, 301.77), (391.75, 302.16), (387.99, 302.13), (387.94, 307.17), (394.61, 307.17), (394.42, 309.68)]
    O = lambda p: (p[0] - SLX, p[1] - SLY); E2 = G + 13.2
    def side(p, q, z1, wn=True):
        p, q = O(p), O(q); L = math.hypot(q[0] - p[0], q[1] - p[1])
        if L < .05: return
        u = ((q[0] - p[0]) / L, (q[1] - p[1]) / L, 0); Q = plane((*p, 0), u, (u[1], -u[0], 0)); wall(g, Q, 0, L, G - .02, z1, [], 'plaster', 0, w=.22)
        if wn and L > 3:
            n = int(L / 3.1)
            for k in range(n):
                a = L * (k + .5) / n
                for z in (4.6, 8.2, 11.4): 
                    if R.random() < .85: quad(g, Q, a - .5, a + .5, G + z, G + z + 1.55, .035, R.choice(('win0', 'gl3', 'curtain', 'shutter'))); [slab(g, Q, *r, 0, .05, 'istria', 1, .3) for r in ((a - .62, a - .5, G + z - .1, G + z + 1.67), (a + .5, a + .62, G + z - .1, G + z + 1.67), (a - .5, a + .5, G + z + 1.55, G + z + 1.67), (a - .7, a + .7, G + z - .16, G + z))]
    r = ring; pts = r + [(408.0, 309.32)] + ring2
    # counter-clockwise from above: the outline as given runs so
    for i in range(len(r) - 1): side(r[i], r[i + 1], E2 if r[i][0] < 397 and r[i + 1][0] < 397 else E)
    for i in range(len(ring2) - 1): side(ring2[i], ring2[i + 1], E if i == 0 else E2, i > 1)
    for i in range(len(court)): side(court[i], court[(i + 1) % len(court)], E2)
    # the front's bend against the map's outline: the wall runs straight, a hand's breadth inside it. The front wing stands higher than the rest
    x0, x1 = 398.9 - SLX, .0; y0, y1 = 295.05 - SLY, 326.85 - SLY; Q = plane((x0, y1, 0), (0, -1, 0), (-1, 0, 0)); wall(g, Q, 0, y1 - y0, E2 - .2, E, [], 'plaster', 0, w=.3)
    def pitched(x0, x1, y0, y1, e, along, k=.36, o=.0, m='tiles', hip=False, eaves=.0):
        x0 -= eaves; x1 += eaves; half = ((x1 - x0) if along == 'y' else (y1 - y0)) / 2; h = half * k; i = half if hip else 0
        if along == 'y': c = (x0 + x1) / 2; A, B = (c, y0 + i, e + h), (c, y1 - i, e + h); g.face(((x1, y0, e), (x1, y1, e), B, A), m, 0, .55); g.face(((x0, y1, e), (x0, y0, e), A, B), m, 0, .55); en = (((x0, y0, e), (x1, y0, e), A), ((x1, y1, e), (x0, y1, e), B))
        else: c = (y0 + y1) / 2; A, B = (x0 + i, c, e + h), (x1 - i, c, e + h); g.face(((x0, y0, e), (x1, y0, e), B, A), m, 0, .55); g.face(((x1, y1, e), (x0, y1, e), A, B), m, 0, .55); en = (((x0, y1, e), (x0, y0, e), A), ((x1, y0, e), (x1, y1, e), B))
        for q in en: g.face(q, m if hip else 'plaster', 0, .3)
        tube(g, [A, B], .11, 'tiles', 6, 1, w=.4)
    X = lambda v: v - SLX; Y = lambda v: v - SLY
    pitched(x0, .42, y0, y1, E + .04, 'y'); pitched(X(380.4), x0 + .05, Y(309.6), Y(326.9), E2, 'x', .30, hip=True); pitched(X(385.6), x0 + .05, Y(295.05), Y(301.85), E2, 'x'); pitched(X(379.15), X(388.0), Y(301.6), Y(309.7), E2, 'y', .30); pitched(X(372.7), X(380.5), Y(307.3), Y(312.5), E2, 'x', .30, hip=True); pitched(X(387.35), X(393.5), Y(326.9), Y(336.9), E2, 'y', .32); pitched(X(379.9), X(387.4), Y(326.8), Y(330.1), E2, 'x', .3)
    pitched(X(388.0), X(394.6), Y(307.1), Y(309.75), E2, 'x', .3)
    for x, y, z in ((-5.5, -9, E + 1.2), (-3.0, 4.5, E + .8), (-7.0, 12.5, E + .7), (-18, 9, E2 + 1.5), (-16, -12.5, E2 + .8)):
        box(g, x - .35, x + .35, y - .45, y + .45, z - 1.0, z + 1.5, 'plaster', w=.8); lathe(g, (x, y, z + 1.5), [(.36, 0), (.72, .75), (.72, .85), (.50, .95), (.02, 1.05)], 'plaster', 8, 1, .8); lathe(g, (x, y, z + 1.5), [(.36, 0), (.72, .75), (.02, 1.05)], 'tiles', 6, 2, .1) if False else None
    for x, y in ((-5, 8), (-5.5, -3)): z = E + 1.4; cyl(g, x, y, z, z + 2.6, .02, 'steel', 5, 1); [tube(g, [(x - .5 + .08 * k, y, z + 1.9 + .16 * k), (x + .5 - .08 * k, y, z + 1.9 + .16 * k)], .008, 'steel', 3, 1, False) for k in range(4)]
    return g
SLX, SLY = 407.98, 311.0
def drape(g, P, a, z, d, a1, z1, d1, cols):
    """a flag hanging from the slanting staff, its folds falling straight down"""
    n = 10; h = 1.75
    f = lambda i, k: P(a + (a1 - a) * i / n + .05 * math.sin(k * 1.3 + i), z + (z1 - z) * i / n - h * k / 5 * (1 - .12 * math.sin(i * 1.1)), d + (d1 - d) * i / n + .10 * math.sin(i * 1.9) * (k / 5))
    for i in range(n):
        for k in range(5): g.face((f(i, k + 1), f(i + 1, k + 1), f(i + 1, k), f(i, k)), cols[int(i / n * len(cols))])
    if cols == ('eu',): stars(g, lambda u, v: f(u * n, v * 5), 1.0, Vector((1, .35, 0)))

# ================================================================== the docks
def pole(g, x, y, top, r=.13, spiral=False, lean=(0, 0), cap='white'):
    p = lambda z: (x + lean[0] * z, y + lean[1] * z, z); tube(g, [p(-2.5), p(.55)], r, 'pilewet', 9); 
    if not spiral: tube(g, [p(.55), p(top)], [r, r * .92], 'pile', 9); return
    n = 14; seg = 12; H = top - .55
    for i in range(n):
        for k in range(seg):
            z0, z1 = .55 + H * i / n, .55 + H * (i + 1) / n; f = lambda q, z: (p(z)[0] + r * math.cos(tau * q / seg), p(z)[1] + r * math.sin(tau * q / seg), z); g.face((f(k, z0), f(k + 1, z0), f(k + 1, z1), f(k, z1)), 'poleb' if ((i * 2 + k) // 6) % 2 else 'polew')
    lathe(g, p(top), [(r * 1.15, 0), (r * 1.15, .06), (.001, .22)], 'gold', 10)
def bricola(g, x, y, top=2.6):
    for k in range(3): a = k * tau / 3 + .4; pole(g, x + .32 * math.cos(a), y + .32 * math.sin(a), top - .12 * k, .14, False, (-.05 * math.cos(a), -.05 * math.sin(a)))
    lathe(g, (x, y, top - .75), [(.36, 0), (.36, .08)], 'dark', 10, 1); lathe(g, (x, y, 1.0), [(.44, 0), (.44, .07)], 'dark', 10, 1)
def float_(g, x0, x1, y0, y1, z=.55):
    box(g, x0 + .06, x1 - .06, y0 + .06, y1 - .06, -.55, z - .14, 'conc'); box(g, x0, x1, y0, y1, z - .14, z - .01, 'dark'); n = max(1, int((x1 - x0) / .145)); w = (x1 - x0) / n
    for k in range(n): box(g, x0 + k * w + .006, x0 + (k + 1) * w - .006, y0 + .03, y1 - .03, z - .012, z + .012 + .003 * (k % 3), 'planks', 1, skip='z')
    g.face(((x0, y0, z), (x1, y0, z), (x1, y1, z), (x0, y1, z)), 'planks', 2)
    for q in ((x0, x1, y1 - .02, y1 + .07), (x0, x1, y0 - .07, y0 + .02), (x0 - .07, x0 + .02, y0, y1), (x1 - .02, x1 + .07, y0, y1)): box(g, *q, z - .16, z + .02, 'rubber')
def lamp(g, x, y, z, ax=0, ay=1, h=3.6):
    cyl(g, x, y, z, z + .5, .075, 'iron', 8, 1); cyl(g, x, y, z, z + h, .045, 'iron', 8); tube(g, [(x, y, z + h - .1), (x + ax * .3, y + ay * .3, z + h + .18), (x + ax * .75, y + ay * .75, z + h + .15)], .03, 'iron', 6, 1); obox(g, (x + ax * .85, y + ay * .85, z + h + .11), (.16 + .12 * abs(ax), .16 + .12 * abs(ay), .035), 0, 'iron'); obox(g, (x + ax * .85, y + ay * .85, z + h + .066), (.12 + .12 * abs(ax), .12 + .12 * abs(ay), .012), 0, 'lamp')
def cleat(g, x, y, z, a=0): q = Geo(); cyl(q, -.09, 0, 0, .09, .025, 'steel', 6, 1); cyl(q, .09, 0, 0, .09, .025, 'steel', 6, 1); tube(q, [(-.21, 0, .115), (-.1, 0, .10), (.1, 0, .10), (.21, 0, .115)], [.014, .028, .028, .014], 'steel', 6, 1); g.extend(q, turn(a, (x, y, z)))
def rail(g, pts, h=1.0, m='steel', step_=1.5):
    for i in range(len(pts) - 1):
        a, b = Vector(pts[i]), Vector(pts[i + 1]); n = max(1, round((b - a).length / step_))
        for k in range(n + 1): p = a.lerp(b, k / n); tube(g, [p, p + Vector((0, 0, h))], .024, m, 6, 0 if k in (0, n) else 1)
        for z in (h, h * .52): tube(g, [a + Vector((0, 0, z)), b + Vector((0, 0, z))], .022, m, 6, 0 if z == h else 1)
def sign(g, x, y, z, a, lines, w=1.5, h=.8, legs=True, face='sigb', ink='sigw', size=.17):
    q = Geo(); P = plane((0, 0, 0), (1, 0, 0), (0, -1, 0)); box(q, -w / 2, w / 2, 0, .05, 1.35, 1.35 + h, 'alu'); quad(q, P, -w / 2 + .03, w / 2 - .03, 1.38, 1.32 + h, .008, face)
    for k, t in enumerate(lines): words(q, P, t, 0, 1.35 + h * (1 - (k + .75) / (len(lines) + .5)), size if k == 0 else size * .62, ink, .004, .010, 1, .02, res=2)
    if legs: [cyl(q, s * w * .38, .03, 0, 1.4, .03, 'alu', 6) for s in (-1, 1)]
    g.extend(q, turn(a, (x, y, z)))
def ring_buoy(g, x, y, z, a):
    q = Geo(); pts = [(.0, .30 * math.cos(tau * k / 16), 1.25 + .30 * math.sin(tau * k / 16)) for k in range(17)]
    for k in range(16): tube(q, pts[k:k + 2], .055, 'white' if k % 4 == 0 else 'red', 7, 1, False)
    cyl(q, .06, 0, 0, 1.65, .035, 'iron', 6, 1); g.extend(q, turn(a, (x, y, z)))
def bollard(g, x, y, z): lathe(g, (x, y, z), [(.14, 0), (.11, .05), (.085, .12), (.085, .34), (.14, .40), (.14, .47), (.02, .52)], 'iron', 10)
def seizure(g, x, y, z, a): sign(g, x, y, z, a, ('IMBARCAZIONI', 'SOTTO SEQUESTRO', 'VIETATO AVVICINARSI'), 1.5, .85, face='sigw', ink='red', size=.17)

def hq_dock():
    """the lagoon side of the Tronchetto: 30 m of pontoon; the launch alongside at x 8.5, seized boats bow-in at x -3.6, -7.3, -11"""
    g = Geo(); Y0, Y1, Z = 1.2, 4.4, .55; float_(g, -13.5, 14.0, Y0, Y1)
    # the gangway down from the quay, its rails, the gate
    q = [(1.0, -.6, 1.13), (1.0, Y0 + .9, Z + .06)]
    for s in (-.75, .75): tube(g, [(q[0][0] + s, q[0][1], q[0][2] - .02), (q[1][0] + s, q[1][1], q[1][2] - .02)], .05, 'steel', 6); rail(g, [(q[0][0] + s, *q[0][1:]), (q[1][0] + s, *q[1][1:])])
    g.face(((1.75, -.6, 1.13), (1.75, Y0 + .9, Z + .06), (.25, Y0 + .9, Z + .06), (.25, -.6, 1.13)), 'planks'); [box(g, .28, 1.72, y - .02, y + .02, 1.13 - (y + .6) * .195, 1.16 - (y + .6) * .195, 'dark', 1) for y in (-.3, .0, .3, .6, .9, 1.2, 1.5, 1.8)]
    rail(g, [(-13.2, Y0 + .12, Z), (.1, Y0 + .12, Z)]); rail(g, [(1.9, Y0 + .12, Z), (13.7, Y0 + .12, Z)])
    for x in (-13.0, -4.6, 5.0, 13.4): pole(g, x, Y0 - .16, 2.7, .15)
    # the launch's berth: striped poles at its ends, bollards, tyres along the edge
    for x in (3.2, 13.9): pole(g, x, Y1 + (.45 if x > 10 else .22), 3.6, .13, True)
    for x in (4.6, 8.5, 12.2): bollard(g, x, Y1 - .3, Z)
    for x in (5.3, 7.0, 8.7, 10.4, 12.1): tube(g, [(x, Y1 + .02, Z - .30), (x, Y1 + .20, Z - .30)], .28, 'rubber', 12, 1); tube(g, [(x, Y1 + .19, Z - .30), (x, Y1 + .205, Z - .30)], .13, 'dark', 10, 1)
    # the seized boats' berth: bricole between the places, a chain, the notice
    for x in (-13.0, -9.15, -5.45, -1.75): bricola(g, x, Y1 + 7.4, 2.7); 
    for x in (-12.9, -9.15, -5.45, -1.75): tube(g, [(x, Y1 - .12, Z), (x, Y1 - .12, Z + .95)], .035, 'red', 6); lathe(g, (x, Y1 - .12, Z + .3), [(.037, 0), (.037, .22)], 'white', 6, 1)
    for x0, x1 in ((-12.9, -9.15), (-9.15, -5.45), (-5.45, -1.75)): tube(g, [(x0 + (x1 - x0) * k / 8, Y1 - .12, Z + .88 - .22 * math.sin(math.pi * k / 8)) for k in range(9)], .014, 'yellow', 4, 1, False)
    for x in (-3.6, -7.3, -11.0): cleat(g, x - .5, Y1 - .30, Z + .02); cleat(g, x + .5, Y1 - .30, Z + .02)
    seizure(g, -7.3, Y0 + .30, Z, math.pi); sign(g, 6.6, Y0 + .30, Z, math.pi, ('POLIZIA LOCALE', 'ORMEGGIO RISERVATO', 'SERVIZIO NAVIGAZIONE'), 1.9, .85, size=.20)
    for x in (-11.0, -1.2, 4.2, 12.9): lamp(g, x, Y0 + .30, Z)
    # a shelter to wait under, the pedestals for water and current, a buoy, the extinguisher's box, the fuel can's locker
    x0, x1, y0 = 9.0, 12.0, Y0 + .25
    for x in (x0, x1): 
        for y in (y0, y0 + 1.15): cyl(g, x, y, Z, Z + 2.35, .04, 'alu', 6)
    g.face(((x0 - .2, y0 - .15, Z + 2.32), (x1 + .2, y0 - .15, Z + 2.32), (x1 + .2, y0 + 1.5, Z + 2.50), (x0 - .2, y0 + 1.5, Z + 2.50)), 'alu'); box(g, x0 - .2, x1 + .2, y0 + 1.46, y0 + 1.52, Z + 2.40, Z + 2.56, 'poleb'); g.face(((x0, y0, Z + .3), (x1, y0, Z + .3), (x1, y0, Z + 2.2), (x0, y0, Z + 2.2)), 'gl2'); box(g, x0 + .1, x1 - .1, y0 + .12, y0 + .52, Z + .42, Z + .48, 'planks'); [box(g, x - .03, x + .03, y0 + .15, y0 + .5, Z, Z + .42, 'dark', 1) for x in (x0 + .4, x1 - .4)]
    for x in (3.0, -5.6): box(g, x - .13, x + .13, Y0 + .3, Y0 + .52, Z, Z + 1.05, 'poleb'); box(g, x - .11, x + .11, Y0 + .32, Y0 + .50, Z + 1.05, Z + 1.10, 'cool', 1); [lathe(g, (x, Y0 + .56, Z + .55), [(.10 - .0 * k, .03 * k), (.13, .03 * k + .015), (.10, .03 * k + .03)], 'eu', 9, 1) for k in range(4)]
    ring_buoy(g, 2.6, Y0 + .28, Z, 0); box(g, 13.0, 13.7, Y0 + .3, Y0 + .8, Z, Z + .75, 'grey_f'); box(g, 13.15, 13.3, Y0 + .80, Y0 + .83, Z + .15, Z + .6, 'red', 1)
    return g
flat('grey_f', -1.3, (.38, .40, .42))
def sl_dock():
    """the Rio di San Lorenzo is 16 m wide here: a narrow pontoon with the launch outside it (x -5), the seized boats in a row along the quay further south (x 9, 16.5, 24)"""
    g = Geo(); Y0, Y1, Z = .55, 2.35, .55; float_(g, -11.0, 1.0, Y0, Y1)
    q = [(-.4, -.55, 1.13), (-3.2, .0, Z + .06)]      # the gangway lies along the quay's edge
    for y in (Y0 + .08, Y0 + .92): tube(g, [(.7, y, 1.10), (-1.9, y, Z + .05)], .045, 'steel', 6)
    g.face(((.7, Y0 + .05, 1.13), (.7, Y0 + .95, 1.13), (-1.9, Y0 + .95, Z + .07), (-1.9, Y0 + .05, Z + .07)), 'planks'); box(g, -.1, .75, -.7, Y0 + .95, 1.09, 1.14, 'planks'); rail(g, [(.7, Y0 + .92, 1.13), (-1.9, Y0 + .92, Z + .07)])
    for x in (-10.7, -5.0, .8): pole(g, x, Y0 - .12, 2.5, .13)
    for x in (-10.9, 1.35): pole(g, x, Y1 + .30, 3.7, .12, True)
    for x in (-9.4, -5.0, -2.4): bollard(g, x, Y1 - .25, Z)
    for x in (-8.6, -6.8, -5.0, -3.2): tube(g, [(x, Y1 + .02, Z - .30), (x, Y1 + .19, Z - .30)], .26, 'rubber', 12, 1); tube(g, [(x, Y1 + .18, Z - .30), (x, Y1 + .195, Z - .30)], .12, 'dark', 10, 1)
    lamp(g, -10.4, Y0 + .2, Z); lamp(g, -4.6, Y0 + .2, Z); ring_buoy(g, -7.6, Y0 + .2, Z, 0); sign(g, -6.2, Y0 + .2, Z, math.pi, ('POLIZIA', 'ORMEGGIO RISERVATO'), 1.5, .62, size=.22)
    # the iron railing of the fondamenta, open at the gangway and where the seized boats are boarded
    rail(g, [(-12.5, -.25, 1.1), (-.6, -.25, 1.1)], 1.0, 'iron', 1.7); rail(g, [(1.3, -.25, 1.1), (27.6, -.25, 1.1)], 1.0, 'iron', 1.75)
    for x in (5.2, 12.75, 20.25, 27.8): pole(g, x, 2.55 if x not in (5.2, 27.8) else 1.2, 2.9, .12); pole(g, x, .22, 2.5, .10)
    for x in (9.0, 16.5, 24.0): [lathe(g, (x + s, .06, .75), [(.06, 0), (.06, .05)], 'iron', 8, 1) for s in (-2.2, 2.2)]
    seizure(g, 12.75, -.42, 1.1, math.pi); lamp(g, 6.0, -.5, 1.1, 0, 1); lamp(g, 20.6, -.5, 1.1, 0, 1)
    return g

# ================================================================== out they go
def clear(): [bpy.data.objects.remove(o) for o in list(bpy.data.objects) if o.type == 'MESH']
SHOTS = {'police_hq': [('front', (-101, 24, 3.6), (-70, 3, 7), 24), ('corner', (-104, -50, 4), (-62, -10, 7), 30), ('lagoon', (-60, 95, 9), (-15, 20, 6), 24), ('door', (-78, 9.5, 4.0), (-70, 3.5, 4.6), 30), ('air', (-130, -80, 60), (-20, 0, 4), 30), ('road', (-20, -62, 5), (-10, -26, 5), 28)],
         'police_sl': [('front', (17, 8.5, 5.6), (0, 6.0, 7.8), 22), ('portal', (6.8, 5.6, 2.8), (0, 7.0, 4.0), 24), ('along', (10, 24, 5), (0, 0, 7.5), 24), ('air', (45, 40, 42), (-12, 0, 6), 32)],
         'police_hq_dock': [('a', (15, 17, 6), (0, 3, .8), 26), ('b', (-3, 13, 2.6), (6, 2.5, 1.4), 26)], 'police_sl_dock': [('a', (-15, 11, 5.5), (0, 1, .8), 28), ('b', (-2, 9, 3), (-6, 1.0, 1.2), 26)]}
def go(name, g, size):
    clear(); near = make(g, name, 0); far = make(g, name + '_lod', 1); far.hide_render = True; im = None
    if size: im = atlas(near, size, f'{OUT}/{name}_atlas'); share_uv(near, far)
    export(near, f'{OUT}/{name}.mesh'); export(far, f'{OUT}/{name}_lod.mesh')
    if 'render' not in ARG: return
    dress(im, list(near['mats'])); gr = Geo(); s = 400
    if name == 'police_hq': gr.face(((-s, -s, 1.08), (s, -s, 1.08), (s, 29, 1.08), (-s, 29, 1.08)), 'conc'); gr.face(((-s, 29, 0), (s, 29, 0), (s, s, 0), (-s, s, 0)), 'gl0')
    elif name == 'police_sl': gr.face(((-1, -s, 1.08), (6, -s, 1.08), (6, s, 1.08), (-1, s, 1.08)), 'conc'); gr.face(((6, -s, 0), (s, -s, 0), (s, s, 0), (6, s, 0)), 'gl0')
    else: gr.face(((-s, -s, 1.1), (s, -s, 1.1), (s, 0, 1.1), (-s, 0, 1.1)), 'conc'); gr.face(((-s, 0, -1), (s, 0, -1), (s, 0, 1.1), (-s, 0, 1.1)), 'stone'); gr.face(((-s, 0, 0), (s, 0, 0), (s, s, 0), (-s, s, 0)), 'gl0')
    make(gr, 'ground', 0); light(False, {'police_hq': (.75, 0, -1.9), 'police_sl': (.8, .0, 1.0)}.get(name, (.8, 0, 2.5)))
    for n, loc, at, lens in SHOTS[name]: shot(f'{OUT}/{name}_{n}.jpg', loc, at, lens)
    far.hide_render = False; near.hide_render = True; n, loc, at, lens = SHOTS[name][0]; shot(f'{OUT}/{name}_far.jpg', loc, at, lens, (800, 480)); far.hide_render = True; near.hide_render = False
    light(True); shot(f'{OUT}/{name}_night.jpg', loc, at, lens)
if 'hq' in ARG: go('police_hq', hq(), 2048)
if 'sl' in ARG: go('police_sl', sl(), 2048)
if 'dock' in ARG: go('police_hq_dock', hq_dock(), 0); go('police_sl_dock', sl_dock(), 0)
if any(a in ARG for a in ('hq', 'sl')):
    import subprocess
    for n in ('police_hq', 'police_sl'):
        if os.path.exists(f'{OUT}/{n}_atlas.jpg'): subprocess.check_call([sys.executable, os.path.join(ROOT, 'tools/textures/etc2.py'), f'{OUT}/{n}_atlas.jpg', f'{OUT}/{n}_atlas.etc'])
