#!/usr/bin/env python3
"""The fishmonger's stall at the Pescheria di Rialto, round the bench, the scale and the crates of fishing_gear.py: the
sloping ice display with its shellfish and lemons, the red canvas awning in the arch, the enamel lamp, the board with the
hours (its face is written by the game), the tarpaulin of the closed stall, the banknotes. And the pictures of the
fisherman's four ladders of upgrades. Metres, z up, x along the bench, the customers on the -y side.
It works with fishing_gear.py's own tools (materials, lathes, bake, export), read from that file.
usage: python3 fish_stall.py OUTDIR [render] [export] [cards]      needs: pip install bpy"""
import os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); SRC = open(os.path.join(HERE, 'fishing_gear.py')).read()
HEAD, REST = SRC.split('# ---- the rod: butt'); PARTS, TAIL = ('# ---- the rod: butt' + REST).split('\nALL = [', 1)
exec(HEAD)
mat('canvas', (.42, .045, .040), .85, grain=.30, gscale=220, spots=((.24, .05, .04), .5)); mat('cream', (.80, .74, .60), .85, grain=.18, gscale=220, spots=((.55, .47, .34), .4))
mat('wood', (.20, .11, .055), .6, grain=.5, gscale=26, stretch=(1, 1, .08), wear=(.46, .32, .20), spots=((.09, .06, .04), .5)); mat('slate', (.030, .036, .038), .85, grain=.25, gscale=30)
mat('enamel', (.05, .16, .12), .22, grain=.06, coat=.8, wear=(.10, .10, .10)); mat('enwhite', (.88, .88, .83), .3, coat=.5); mat('bulb', (1, .86, .55), .2)
mat('lemon', (.88, .68, .06), .45, grain=.12, gscale=90, coat=.3); mat('leaf', (.055, .16, .040), .6, grain=.5, gscale=60); mat('mussel', (.022, .026, .045), .25, grain=.5, gscale=50, coat=.7, wear=(.30, .30, .36)); mat('clam', (.56, .47, .34), .5, grain=.45, gscale=110, stretch=(1, .2, 1))
mat('shrimp2', (.80, .34, .22), .35, grain=.35, gscale=70, coat=.6); mat('card', (.93, .91, .82), .8, grain=.05); mat('tarp', (.055, .16, .27), .6, grain=.28, gscale=16, wear=(.20, .34, .46), spots=((.10, .14, .15), .5))
mat('note', (.42, .56, .46), .8, grain=.4, gscale=170); mat('note2', (.62, .46, .30), .8, grain=.4, gscale=170); mat('black', (.03, .03, .032), .5, grain=.2)
def lump(o, c, r, m, sq=(1, 1, 1), rot=None, n=8, rough=0.0):
    c = Vector(c); M = rot or Matrix.Identity(3); v = [c + M @ Vector((0, 0, r * sq[2]))]; f = []
    for j in range(1, n // 2 + 1):
        a = math.pi * j / (n // 2 + 1)
        for k in range(n): b = tau * k / n; q = r * (1 + R.uniform(-rough, rough)); v.append(c + M @ Vector((q * math.sin(a) * math.cos(b) * sq[0], q * math.sin(a) * math.sin(b) * sq[1], q * math.cos(a) * sq[2])))
    v.append(c + M @ Vector((0, 0, -r * sq[2]))); rows = n // 2
    for k in range(n): f.append((0, 1 + k, 1 + (k + 1) % n)); f.append((len(v) - 1, 1 + (rows - 1) * n + (k + 1) % n, 1 + (rows - 1) * n + k))
    for j in range(rows - 1):
        for k in range(n): f.append((1 + j * n + k, 1 + (j + 1) * n + k, 1 + (j + 1) * n + (k + 1) % n, 1 + j * n + (k + 1) % n))
    o.add(v, f, m)
def spin(): return Matrix.Rotation(R.uniform(0, tau), 3, 'Z') @ Matrix.Rotation(R.uniform(-.7, .7), 3, 'X') @ Matrix.Rotation(R.uniform(-.5, .5), 3, 'Y')
def display():
    """the ice bed: a steel tray sloping to the customers on two trestles, crushed ice, a heap each of mussels, clams and prawns, lemons, price cards"""
    o = Obj('display'); L, D = 1.40, .72; tilt = .16; top = .80
    def at(x, y, up=0): return Vector((x, y, top + (y + D / 2) * tilt + up))
    v = [at(x, y, u) for u in (0, .012) for x, y in ((-L / 2, -D / 2), (L / 2, -D / 2), (L / 2, D / 2), (-L / 2, D / 2))]; o.add(v, [(3, 2, 1, 0), (4, 5, 6, 7), (0, 1, 5, 4), (1, 2, 6, 5), (2, 3, 7, 6), (3, 0, 4, 7)], 'inox')
    for (x0, y0), (x1, y1) in (((-L / 2, -D / 2), (L / 2, -D / 2)), ((L / 2, -D / 2), (L / 2, D / 2)), ((L / 2, D / 2), (-L / 2, D / 2)), ((-L / 2, D / 2), (-L / 2, -D / 2))): tube(o, [at(x0, y0, .045), at(x1, y1, .045)], .010, 'inox', 10); p = [at(x0, y0, 0), at(x1, y1, 0), at(x1, y1, .045), at(x0, y0, .045)]; o.add(p, [(0, 1, 2, 3)], 'inox')
    for x in (-.52, .52):
        rbox(o, (x, 0, .70), (.07, .60, .07), 'plank', .004)
        for y in (-1, 1): tube(o, [(x, y * .20, .74 + y * .02), (x, y * .30, 0)], .028, 'plank', 4)
        rbox(o, (x, 0, .26), (.03, .48, .06), 'plank', .003)
    nx, ny = 46, 24; v = []; f = []
    for j in range(ny + 1):
        for i in range(nx + 1): x = -L / 2 + .02 + (L - .04) * i / nx; y = -D / 2 + .02 + (D - .04) * j / ny; v.append(at(x, y, .046 + .012 * math.sin(x * 9) * math.cos(y * 11) + R.uniform(-.006, .006)))
    for j in range(ny):
        for i in range(nx): a = j * (nx + 1) + i; f.append((a, a + 1, a + nx + 2, a + nx + 1))
    o.add(v, f, 'ice')
    for k in range(160): c = at(R.uniform(-.67, .67), R.uniform(-.33, .33), .052); M = spin(); e = [R.uniform(.008, .020) for _ in range(3)]; o.add([c + M @ Vector((x * e[0], y * e[1], z * e[2] * .6)) for x in (-1, 1) for y in (-1, 1) for z in (-1, 1)], [(0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (0, 2, 6, 4), (1, 5, 7, 3)], 'ice', True)
    for cx, m, n, sz, sq in ((-.46, 'mussel', 95, .027, (1.35, .62, .48)), (.02, 'clam', 110, .019, (1.1, .85, .55)), (.47, 'shrimp2', 0, 0, 0)):
        for k in range(n):
            r = R.random() ** .5; a = R.uniform(0, tau); x = cx + .17 * r * math.cos(a); y = .02 + .21 * r * math.sin(a); lump(o, at(x, y, .060 + .050 * (1 - r * r) + R.uniform(0, .012)), sz * R.uniform(.85, 1.15), m, sq, spin(), 8)
        if not n:
            for k in range(46):
                r = R.random() ** .5; a = R.uniform(0, tau); x = cx + .16 * r * math.cos(a); y = .02 + .21 * r * math.sin(a); M = spin(); c = at(x, y, .064 + .036 * (1 - r * r)); s = R.uniform(.9, 1.2)
                tube(o, [c + M @ Vector((.034 * math.cos(q) * s, .034 * math.sin(q) * s, 0)) for q in [2.4 * i / 6 for i in range(7)]], lambda t, s=s: .0085 * s * (1 - .8 * t), 'shrimp2', 7)
                for u in (-1, 1): tube(o, [c + M @ Vector((.034 * s, -.004, 0)), c + M @ Vector((.040 * s, -.035, .012 * u)), c + M @ Vector((.022 * s, -.075, .02 * u))], .0006, 'shrimp2', 3)
    for x, y in ((-.24, -.25), (-.20, .20), (.24, -.24), (.27, .16), (.66, -.28), (-.66, .24)):
        lump(o, at(x, y, .072), .030, 'lemon', (1.28, 1, 1), spin(), 12)
        for k in range(12): a = R.uniform(0, tau); c = at(x, y, .060); b = c + Vector((math.cos(a) * .07, math.sin(a) * .07, R.uniform(-.005, .02))); w = Vector((-math.sin(a), math.cos(a), .3)) * .014; o.add([c, (c + b) / 2 + w, b, (c + b) / 2 - w], [(0, 1, 2, 3)], 'leaf')
    for x in (-.46, .02, .47):
        c = at(x, -.20, .10); tube(o, [c - Vector((0, 0, .06)), c + Vector((0, 0, .05))], .002, 'inox', 5); rbox(o, c + Vector((0, 0, .085)), (.11, .003, .075), 'card', .001)
        for k in range(3): rbox(o, c + Vector((-.012 * k + .006, -.0022, .100 - .022 * k)), (.072 - .012 * k, .001, .007), 'black', .001)
    return o.build(.0)
def awning():
    """red canvas in cream stripes on two iron arms: its back edge at the origin's line, 1.25 m out, the valance scalloped (origin on the ground)"""
    o = Obj('awning'); W = 4.5; n = 45; z0, z1, out = 3.12, 2.62, 1.25; rows = 8; v = []; mm = []
    for j in range(rows + 1):
        u = j / rows
        for i in range(n + 1): x = -W / 2 + W * i / n; v.append((x, -out * u, z0 + (z1 - z0) * u - .055 * math.sin(math.pi * u) - .012 * math.sin(i * tau / 9) ** 2 * u))
    for j in range(rows):
        for i in range(n): a = j * (n + 1) + i; o.add([v[a], v[a + 1], v[a + n + 2], v[a + n + 1]], [(0, 1, 2, 3)], 'canvas' if (i // 5) % 2 == 0 else 'cream')
    for i in range(n):
        def low(q): return .20 + .045 * abs(math.sin(math.pi * q / 5))
        a, b = v[rows * (n + 1) + i], v[rows * (n + 1) + i + 1]; o.add([a, b, (b[0], b[1] - .012, b[2] - low(i + 1)), (a[0], a[1] - .012, a[2] - low(i))], [(0, 1, 2, 3)], 'canvas' if (i // 5) % 2 == 0 else 'cream')
    tube(o, [(-W / 2, 0, z0), (W / 2, 0, z0)], .018, 'galv', 10); tube(o, [(-W / 2, -out, z1 - .01), (W / 2, -out, z1 - .01)], .016, 'galv', 10)
    for x in (-W / 2 + .05, W / 2 - .05): tube(o, [(x, 0, z0 - .75), (x, -out * .55, z0 - .52), (x, -out, z1 - .02)], .014, 'galv', 8); tube(o, [(x, 0, z0 - .85), (x, 0, z0 + .05)], .020, 'galv', 8)
    ob = o.build(0); s = ob.modifiers.new('s', 'SOLIDIFY'); s.thickness = .004; bpy.context.view_layer.objects.active = ob; ob.select_set(True); bpy.ops.object.modifier_apply(modifier='s'); ob.select_set(False); return ob
def lamp():
    """the market's lamp: a green enamel shade, white inside, on its cord (origin at the bulb)"""
    o = Obj('lamp'); lathe(o, [(.17, .018), (.15, .030), (.12, .045), (.085, .11), (.02, .19), (-.005, .200), (-.008, .196), (.018, .185), (.078, .105), (.10, .02), (.10, 0)], 'enamel', axis=(0, 0, 1), seg=36)
    lathe(o, [(.012, .182), (.074, .101), (.095, .02)], 'enwhite', axis=(0, 0, 1), seg=36); lathe(o, [(.09, .014), (.05, .018), (.035, .028), (.005, .036), (-.025, .028), (-.036, 0)], 'bulb', axis=(0, 0, 1), seg=18); tube(o, [(0, 0, .17), (0, 0, 1.1)], .005, 'black', 6); return o.build(.0)
def board():
    """the hours' board on its easel: slate in a wooden frame, leaning back; its face (.74 x .86, middle .74 up) is written by the game"""
    o = Obj('board'); t = math.radians(9); c, s = math.cos(t), math.sin(t)
    def p(x, z, y=0): return (x, y * c + z * s, z * c - y * s)
    def bar(x0, x1, z0, z1, d, m, y0=0): q = [p(x, z, y) for y in (y0 - d, y0) for x, z in ((x0, z0), (x1, z0), (x1, z1), (x0, z1))]; o.add(q, [(0, 1, 2, 3), (7, 6, 5, 4), (0, 4, 5, 1), (1, 5, 6, 2), (2, 6, 7, 3), (3, 7, 4, 0)], m)
    bar(-.40, .40, .28, 1.20, .010, 'slate', .012)
    for x in (-.44, .38): bar(x, x + .06, 0, 1.26, .030, 'wood', .014)
    for z in (.24, 1.18): bar(-.44, .44, z, z + .065, .026, 'wood', .012)
    for x in (-.36, .36): tube(o, [p(x, 1.15, .03), (x, .62, 0)], .016, 'wood', 6)
    tube(o, [(-.36, .52, .20), (.36, .52, .20)], .010, 'wood', 6); tube(o, [p(-.36, .3, .02), (-.36, .52, .20)], .003, 'galv', 5); return o.build(.004)
def tarp():
    """the bench when the market is shut: a tarpaulin over it, tied down"""
    o = Obj('tarp'); L, D, H = 1.62, .84, .98; nx, ny = 44, 30; v = []; f = []
    for j in range(ny + 1):
        for i in range(nx + 1):
            u = -1.55 + 3.1 * i / nx; w = -1.9 + 3.8 * j / ny; x = max(-1, min(1, u)); y = max(-1, min(1, w)); d = math.hypot(max(0, abs(u) - 1) * L / 2, max(0, abs(w) - 1) * D / 2 * 1.5)
            fold = .022 * math.sin(i * .9 + j * .2) * min(1, d * 6); z = H - d + .05 * math.exp(-((x * 3 - .9) ** 2 + (y * 2) ** 2)) + .02 * math.sin(x * 5) * math.cos(y * 3) * (1 if d == 0 else 0)
            v.append((x * L / 2 + (fold + .10 * d) * (1 if u > 0 else -1) * (abs(u) > 1), y * D / 2 + (fold + .10 * d) * (1 if w > 0 else -1) * (abs(w) > 1), z))
    for j in range(ny):
        for i in range(nx): a = j * (nx + 1) + i; f.append((a, a + 1, a + nx + 2, a + nx + 1))
    o.add(v, f, 'tarp'); hx, hy, z = L / 2 + .035, D / 2 + .035, .72; tube(o, [(-hx, -hy, z), (hx, -hy, z - .01), (hx, hy, z), (-hx, hy, z + .01)], .006, 'cord', 6, closed=True); return o.build(.0, 60)
def notes():
    """a few banknotes in a hand (origin where it holds them, they stick out along +x)"""
    o = Obj('notes')
    for k in range(4):
        a = -.22 + .15 * k; c, s = math.cos(a), math.sin(a); v = []
        for i in range(7): x = -.02 + .135 * i / 6; b = .010 * math.sin(i / 6 * 2.4) + .0015 * k; v += [(x * c - y * s, x * s + y * c, b) for y in (-.034, .034)]
        o.add(v, [(2 * i, 2 * i + 2, 2 * i + 3, 2 * i + 1) for i in range(6)], 'note' if k % 2 else 'note2')
    ob = o.build(0); s = ob.modifiers.new('s', 'SOLIDIFY'); s.thickness = .0004; bpy.context.view_layer.objects.active = ob; ob.select_set(True); bpy.ops.object.modifier_apply(modifier='s'); ob.select_set(False); return ob
def light(strength=.8):
    w = bpy.data.worlds.new('w'); S.world = w; w.use_nodes = True; bg = w.node_tree.nodes['Background']; bg.inputs[0].default_value = (.62, .72, .86, 1); bg.inputs[1].default_value = strength
    for rot, e, c, an in (((.7, .2, .6), 3.0, (1, .94, .85), .06), ((1.1, 0, -2.2), 1.0, (.8, .9, 1), .4)):
        l = bpy.data.lights.new('s', 'SUN'); l.energy = e; l.color = c; l.angle = an; q = bpy.data.objects.new('s', l); q.rotation_euler = rot; S.collection.objects.link(q)
    cam = bpy.data.cameras.new('c'); cam.clip_start = .005; co = bpy.data.objects.new('c', cam); S.collection.objects.link(co); S.camera = co
    S.render.engine = 'CYCLES'; S.cycles.samples = 40; S.cycles.use_denoising = True; S.view_settings.view_transform = 'AgX'; return cam, co
def shoot(cam, co, name, loc, at, lens, w, h, fmt='PNG'):
    co.location = loc; co.rotation_euler = (Vector(loc) - Vector(at)).to_track_quat('Z', 'Y').to_euler(); cam.lens = lens; S.render.resolution_x = w; S.render.resolution_y = h
    S.render.image_settings.file_format = fmt; S.render.image_settings.quality = 86; S.render.filepath = f'{OUT}/{name}.{"jpg" if fmt == "JPEG" else "png"}'; bpy.ops.render.render(write_still=True)
def floor(z, rgb):
    g = bpy.data.meshes.new('g'); g.from_pydata([(-30, -30, z), (30, -30, z), (30, 30, z), (-30, 30, z)], [], [(0, 1, 2, 3)]); go = bpy.data.objects.new('g', g); S.collection.objects.link(go); gm = bpy.data.materials.new('g'); gm.use_nodes = True; b = gm.node_tree.nodes['Principled BSDF']; b.inputs['Base Color'].default_value = (*rgb, 1); b.inputs['Roughness'].default_value = .5; g.materials.append(gm); return go

if 'cards' in sys.argv:
    # ---- the ladders' pictures: the job's own things, better and more of them at every step
    exec(PARTS); P = {o.name: o for o in (rod(), reel_body(), reel_rotor(), reel_bail(), reel_spool(), reel_handle(), flt(), icebox(), icelid(), bucket(), baitbox(), baitlid(), landnet(), coil(), icechips(), crate(), finder())}
    cam, co = light(.9); floor(0, (.10, .22, .30)); GONE = (0, 0, -50); extra = []
    def clear():
        for o in P.values(): o.location = GONE
        for o in extra: bpy.data.objects.remove(o)
        extra.clear()
    def put(n, p, r=(0, 0, 0), k=1.0, swap=None):
        q = P[n].copy(); q.data = P[n].data.copy(); q.location = p; q.rotation_euler = r; q.scale = (k, k, k); S.collection.objects.link(q); extra.append(q)
        for a, rgb in (swap or {}).items():
            for i, m in enumerate(q.data.materials):
                if m.name == a: c = m.copy(); nt = c.node_tree; b = nt.nodes['Principled BSDF']; s = b.inputs['Base Color']; [nt.links.remove(l) for l in list(s.links)]; s.default_value = (*rgb, 1); q.data.materials[i] = c
    TINT = [None, (.75, .76, .74), (.10, .30, .42), (.42, .30, .10), (.45, .07, .05), (.05, .05, .055)]
    clear()
    for l in range(6):
        clear()
        sw = {'bait': TINT[l]} if TINT[l] else {}
        spots = [(0, 0), (.33, .10), (-.33, .12), (.10, .34), (-.22, .36), (.42, .36)][:l + 1]
        for i, (x, y) in enumerate(spots): put('baitbox', (x, y, 0), (0, 0, .25 * math.sin(i * 2.1)), 1, sw); put('baitlid', (x + 0, y + .09, .064), (-1.9, 0, 0), 1, sw) if i == 0 else None
        if l > 2: put('float', (-.20, -.14, .02), (0, 1.5, .4)); put('coil', (.24, -.13, 0))
        shoot(cam, co, f'fish_bait_{l}', (.10 + .02 * l, -.62 - .06 * l, .50 + .05 * l), (.02, .05 + .02 * l, .03), 46 - 2 * l, 560, 420, 'JPEG')
        clear(); h = .34; body = [(.05, .065, .09), (.05, .10, .20), (.30, .30, .32), (.34, .05, .05), (.06, .20, .13), (.60, .45, .16)][l]; sp = [(.35, .36, .38), (.70, .56, .28), (.62, .64, .66), (.75, .20, .12), (.85, .84, .80), (.90, .70, .25)][l]
        for n, p in (('rod', (0, 0, h)), ('reel_body', (0, 0, h)), ('reel_rotor', (.018, 0, h + RZ)), ('reel_bail', (.064, 0, h + RZ)), ('reel_spool', (.018, 0, h + RZ)), ('reel_handle', (-.020, .024, h + RZ))): put(n, p, (0, 0, 0), 1, {'body': body, 'spool': sp, 'eva': [(.045, .045, .05), (.4, .25, .13), (.05, .05, .055), (.32, .04, .03), (.03, .12, .08), (.02, .02, .022)][l]})
        a = .75 + .10 * l; shoot(cam, co, f'fish_gear_{l}', (.52 * math.sin(a) - .04, .52 * math.cos(a), .42), (.02, 0, h - .05), 52, 560, 420, 'JPEG')
        clear(); n = (1, 1, 2, 2, 3, 3)[l]; k = (.8, 1.0, 1.0, 1.15, 1.1, 1.25)[l]; col = [(.88, .88, .86), (.07, .24, .46), (.45, .07, .05), (.10, .26, .20), (.52, .54, .56), (.10, .11, .13)][l]
        for i in range(n): x = (i - (n - 1) / 2) * .68 * k; put('icebox', (x, .06 * (i % 2), 0), (0, 0, 0), k, {'iceb': col}); put('icechips', (x, .06 * (i % 2), 0), (0, 0, 0), k); put('icelid', (x, .06 * (i % 2) + .16 * k, .305 * k), (-1.75, 0, 0), k, {'iceb': col})
        shoot(cam, co, f'fish_hold_{l}', (.30, -1.15 - .45 * n * k, .85 + .2 * n), (0, .05, .16), 44, 560, 420, 'JPEG')
        clear(); k = (1, .8, .95, 1.1, 1.25, 1.45)[l]
        if l == 0: put('coil', (.02, 0, 0)); lead = Obj('lead'); lathe(lead, [(0, 0), (.004, .012), (.05, .022), (.075, .012), (.085, .004)], 'lead', (.20, -.02, .02), (1, .2, 0), 18); extra.append(lead.build())
        else:
            put('finder', (0, 0, 0), (0, 0, 1.5708 - .35), k)
            from PIL import Image, ImageDraw; W, H = 288, 196; im = Image.new('RGB', (W, H), (3, 14, 40)); d = ImageDraw.Draw(im); rr = random.Random(l)
            for x in range(W):
                b = H * (.74 + .05 * math.sin(x * .03 + l) + .02 * math.sin(x * .11)); g = l < 2
                for y in range(int(b), H): t = min(1, (y - b) / 30); d.point((x, y), (170, 180, 175) if g and t < .5 else (90, 95, 95) if g else (int(230 - 150 * t), int(120 - 90 * t), 30))
            for q in range(2 + l * 2): x, y = rr.randint(25, W - 40), rr.randint(40, 125); w = rr.randint(9, 17); d.arc((x - w, y - 7, x + w, y + 12), 190, 350, (225, 230, 225) if l < 2 else (250, 210, 60), 4)
            d.text((10, 8), '3,2 m', fill=(255, 255, 255), font_size=34); im.save('/tmp/_e.png')
            me = bpy.data.meshes.new('e'); me.from_pydata([(-.0242, -.057, .066), (-.0242, .081, .066), (-.0242, .081, .158), (-.0242, -.057, .158)], [], [(0, 3, 2, 1)]); uv = me.uv_layers.new(); [uv.data[i].__setattr__('uv', c) for i, c in enumerate(((1, 0), (1, 1), (0, 1), (0, 0)))]
            m = bpy.data.materials.new('e'); m.use_nodes = True; nt = m.node_tree; t = nt.nodes.new('ShaderNodeTexImage'); t.image = bpy.data.images.load('/tmp/_e.png', check_existing=False); e = nt.nodes.new('ShaderNodeEmission'); nt.links.new(t.outputs[0], e.inputs[0]); nt.links.new(e.outputs[0], [q for q in nt.nodes if q.type == 'OUTPUT_MATERIAL'][0].inputs[0]); me.materials.append(m)
            q = bpy.data.objects.new('e', me); q.rotation_euler = (0, 0, 1.5708 - .35); q.scale = (k, k, k); S.collection.objects.link(q); extra.append(q)
        shoot(cam, co, f'fish_finder_{l}', (-.14, -.52, .24) if l else (.1, -.42, .30), (0, 0, .088 * k if l else .02), 44, 560, 420, 'JPEG')
    sys.exit()
ALL = [display(), awning(), lamp(), board(), tarp(), notes()]
for o in ALL: print(o.name, len(o.data.polygons), 'faces', [round(v, 3) for v in o.dimensions])
if RENDER:
    exec(PARTS); more = {o.name: o for o in (table(), scale(), crate())}; D = {o.name: o for o in ALL}; cam, co = light(); fl = floor(0, (.30, .29, .27))
    D['display'].location = (-1.6, 0, 0); more['table'].location = (.0, 0, 0); more['scale'].location = (.05, 0, .846); more['crate'].location = (-.48, 0, .846); D['awning'].location = (-.6, .2, 0); D['lamp'].location = (0, -.1, 2.0); D['board'].location = (1.4, -.9, 0); D['tarp'].location = (2.6, .3, 0); D['notes'].location = (.55, -.2, .9)
    shoot(cam, co, 's_all', (1.0, -5.2, 1.9), (.1, 0, 1.4), 30, 1100, 720); shoot(cam, co, 's_ice', (-1.5, -1.3, 1.7), (-1.6, 0, .9), 40, 1100, 720); shoot(cam, co, 's_back', (-3.5, 3.2, 2.2), (0, 0, 1.2), 32, 1000, 700); shoot(cam, co, 's_board', (1.9, -2.6, 1.3), (1.7, -.4, .7), 38, 1000, 700); shoot(cam, co, 's_lamp', (.7, -.9, 1.7), (.1, -.1, 1.6), 40, 900, 700)
    for o in more.values(): bpy.data.objects.remove(o)
    bpy.data.objects.remove(fl); [bpy.data.objects.remove(o) for o in list(bpy.data.objects) if o.type != 'MESH']
if 'export' in sys.argv:
    # the same bake and export as the gear's, for these parts
    X = TAIL[TAIL.index("if 'export' in sys.argv:"):].replace("/gear.png", "/stall.png").replace("NET = [landnet(20, 0, 3, 'landnet1'), landnet(12, 0, 3, 'landnet2'), landnet(8, 0, 3, 'landnet3')]", "NET = []").replace("METAL['alu'], .60", "-1.80, .60")
    exec(X)
