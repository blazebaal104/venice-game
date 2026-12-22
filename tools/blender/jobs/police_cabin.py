# The police launch's wheel cabin from the inside: the helm at the windscreen, the big radar, the sat-nav's dash face, the
# overhead console, the weapons' rack and tray, the equipment on the walls; the cockpit's lockers and bags; and the marine
# speed scanner that folds down from the ceiling. Run by police_boat.py in its own namespace (Obj, rbox, tube, lathe, ...).
# Anchors shared with core/Helms.PILOTINA, core/Dashes "polizia_pilotina" and core/TelelaserRig.
FLOOR = .345; CEIL = EAVE - .012
SEAT = (.55, -.42, .86); WHEEL = (1.07, -.42, 1.16); WR = .19
UPV = Vector((.503, 0, .864)); TOW = Vector((-.864, 0, .503))
FACE_C = Vector((1.74 - .5 * .078 + .866 * .02 - .41, -.42, 1.14 + .866 * .078 + .5 * .02 - .10)); FACE_N = Vector((-.50, 0, .866)).normalized(); FACE_U = Vector((.866, 0, .5)).normalized()
RADAR = Vector((1.49, .235, 1.355)); RA = math.radians(24)                 # the radar's screen: turned to the helmsman, leaning back
RN = Vector((-math.cos(RA) * .966, -math.sin(RA) * .966, .26)).normalized(); RR = Vector((math.sin(RA), -math.cos(RA), 0)); RUP = RN.cross(RR).normalized()
if RUP.z < 0: RUP = -RUP
LEVER = (1.02, -.80, 1.075)
TL = Vector((1.25, -.17, 1.800)); TL_YAW = math.radians(28)                # the scanner's hinge, deployed
BTN = Vector((.92, -.30, CEIL - .052))
def rr3(w, h, r, n=5): return rr2(0, 0, w, h, r, n)
class Face:
    """a flat place to put things on: [c] its middle, [r] right, [u] up, [n] out of it"""
    def __init__(s, c, r, u): s.c = Vector(c); s.r = Vector(r).normalized(); s.u = Vector(u).normalized(); s.n = s.r.cross(s.u).normalized()
    def at(s, x, y, z=0.0): return s.c + s.r * x + s.u * y + s.n * z
    def box(s, o, x, y, w, h, d, m, r=.003, z=0.0, seg=3, taper=1.0):
        q = rr3(w, h, min(r, w * .45, h * .45), seg); k = len(q)
        o.add([s.at(x + a * taper, y + b * taper, z + d) for a, b in q] + [s.at(x + a, y + b, z) for a, b in q], [tuple(range(k)), tuple(range(k, 2 * k))[::-1]] + [(i, (i + 1) % k, k + (i + 1) % k, k + i) for i in range(k)], m)
    def flat(s, o, x, y, w, h, m, z=.001, r=.002): q = rr3(w, h, min(r, w * .45, h * .45), 2); o.add([s.at(x + a, y + b, z) for a, b in q], [tuple(range(len(q)))], m)
    def screw(s, o, x, y, r=.0032, m='steel', z=0.0):
        lathe(o, [(0, r), (.0012, r), (.0018, r * .7), (.0018, 0)], m, s.at(x, y, z), s.n, 10); a = (x * 97 + y * 51) % 3
        for k in range(2): t = a + k * math.pi / 2; d = (s.r * math.cos(t) + s.u * math.sin(t)); e = (s.r * -math.sin(t) + s.u * math.cos(t)) * r * .13; p = s.at(x, y, z + .0020); o.add([p - d * r * .62 - e, p + d * r * .62 - e, p + d * r * .62 + e, p - d * r * .62 + e], [(0, 1, 2, 3)], 'mark')
    def knob(s, o, x, y, r, h, m='black', z=0.0): lathe(o, [(0, r * 1.05), (h * .2, r * 1.05), (h * .25, r * .9), (h, r * .82), (h, 0)], m, s.at(x, y, z), s.n, 16); s.flat(o, x, y + r * .45, r * .12, r * .6, 'piping', z + h + .0006, .0004)
    def toggle(s, o, x, y, up=True, z=0.0): lathe(o, [(0, .0060), (.003, .0060), (.004, .0045), (.004, 0)], 'steel', s.at(x, y, z), s.n, 10); a = s.at(x, y, z + .003); tube(o, [a, a + s.n * .013 + s.u * (.006 if up else -.006)], lambda t: .0016 + .0010 * t, 'steel', 7)
    def lamp(s, o, x, y, m, r=.0035, z=0.0): lathe(o, [(0, r * 1.35), (.002, r * 1.35), (.002, r)], 'steel', s.at(x, y, z), s.n, 10); lathe(o, [(.0015, r), (.0035, r * .7), (.0040, 0)], m, s.at(x, y, z), s.n, 10)
    def words(s, o, t, size, x, y, m, z=.0012, align='CENTER'): lettering(o, t, size, lambda a, b: s.at(x + a, y + b, z), m, align)
def lettering(o, t, size, place, m, align='CENTER'):
    c = bpy.data.curves.new('t', 'FONT'); c.body = t; c.size = size; c.align_x = align; c.align_y = 'CENTER'; c.space_character = 1.08; c.offset = size * .010; c.resolution_u = 3 if size > .018 else 2; q = bpy.data.objects.new('t', c); S.collection.objects.link(q); bpy.context.view_layer.update()
    me = bpy.data.meshes.new_from_object(q.evaluated_get(bpy.context.evaluated_depsgraph_get())); bm = bmesh.new(); bm.from_mesh(me); bmesh.ops.triangulate(bm, faces=bm.faces); bm.verts.index_update()
    o.add([place(p.co.x, p.co.y) for p in bm.verts], [tuple(w.index for w in f.verts) for f in bm.faces], m); bm.free(); bpy.data.objects.remove(q)
def curly(o, a, b, sag, r=.0022, turns=16, big=.008, m='black'):
    a, b = Vector(a), Vector(b); d = (b - a).normalized(); u, w = frame(d); n = turns * 8
    tube(o, [a + (b - a) * (k / n) + Vector((0, 0, -sag * math.sin(math.pi * k / n))) + (u * math.cos(tau * k / 8) + w * math.sin(tau * k / 8)) * big * min(1, k / 8, (n - k) / 8) for k in range(n + 1)], r, m, 4)
def cable(o, pts, r=.004, m='black'): tube(o, smooth([Vector(p) for p in pts], 5), r, m, 6)
def strap(o, pts, w, m='black', side=(0, 1, 0)):
    sd = Vector(side) * w / 2; p = [Vector(q) for q in pts]; o.add([q - sd for q in p] + [q + sd for q in p], [(k, k + 1, len(p) + k + 1, len(p) + k) for k in range(len(p) - 1)], m)
    e = Vector((0, 0, .0016)); o.add([q - sd + e for q in p] + [q + sd + e for q in p], [(k, k + 1, len(p) + k + 1, len(p) + k) for k in range(len(p) - 1)], m)
def duffel(o, c, L, r, m, axis=(1, 0, 0), word=None):
    """a kit bag: a stuffed roll, two webbing straps, a zip, handles"""
    c = Vector(c); d = Vector(axis).normalized(); w = Vector((-d.y, d.x, 0)); up = Vector((0, 0, 1)); seg = 20; rows = []
    for i in range(15):
        t = i / 14 * 2 - 1; k = (1 - abs(t) ** 7) ** .5 if abs(t) < 1 else 0; k = max(.03, .80 + .20 * k if abs(t) < .93 else .80 * (1 - ((abs(t) - .93) / .07) ** 2) ** .5 + .03)
        rows.append([c + d * (t * L / 2) + w * (r * 1.06 * k * math.cos(a) * (1 + .03 * math.sin(3 * a + t * 5))) + up * (r * .86 * k * math.sin(a) * (1 + .035 * math.sin(2 * a + t * 9))) for a in [tau * q / seg for q in range(seg)]])
    loft(o, rows, m, closed=True); o.add(rows[0], [tuple(range(seg))[::-1]], m); o.add(rows[-1], [tuple(range(seg))], m)
    for t in (-.45, .45):
        a = [c + d * (t * L / 2) + (w * 1.06 * math.cos(q) + up * .86 * math.sin(q)) * (r * 1.02) for q in [math.radians(-60 + 300 * k / 22) for k in range(23)]]; b = d * .016
        o.add([p - b for p in a] + [p + b for p in a], [(k, k + 1, 23 + k + 1, 23 + k) for k in range(22)], 'black')
        rbox(o, c + d * (t * L / 2) + w * r * 1.0 + up * r * .35, (.030, .030, .022), 'black', .004, seg=2)
    tube(o, [c + d * (L * .40 * (k / 10 * 2 - 1)) + up * (r * .885) for k in range(11)], .0035, 'black', 5)
    for s in (1, -1): tube(o, smooth([c + d * (-.22 * L) + w * s * r * .45 + up * r * .80, c + d * (-.10 * L) + w * s * r * .22 + up * (r * .98 + .035), c + d * (.10 * L) + w * s * r * .22 + up * (r * .98 + .035), c + d * (.22 * L) + w * s * r * .45 + up * r * .80], 4), .007, 'black', 7)
    if word: lettering(o, word, r * .42, lambda a, b: c + d * a + w * (r * 1.075 * math.cos(b / r)) + up * (r * .87 * math.sin(b / r)) if d.x * w.y >= 0 else c, 'piping')
def pistol(o, F, x, y, s=1.0):
    """in its cut-out of the foam, lying on its side"""
    F.box(o, x, y, .185 * s, .030 * s, .022, 'gun', .003); F.box(o, x - .062 * s, y - .058 * s, .044 * s, .095 * s, .024, 'black', .008, taper=.96); F.box(o, x + .004 * s, y - .026 * s, .080 * s, .022 * s, .016, 'gun', .004)
    q = [(x - .022 * s + .020 * s * math.cos(t), y - .043 * s + .016 * s * math.sin(t)) for t in [math.pi + math.pi * k / 8 for k in range(9)]]; tube(o, [F.at(a, b, .010) for a, b in q], .0024 * s, 'gun', 6)
    for k in range(6): F.box(o, x - .080 * s + .006 * s * k, y, .0022 * s, .026 * s, .0008, 'mark', .0004, .0222, 1)
    F.box(o, x + .020 * s, y + .004 * s, .034 * s, .012 * s, .0008, 'steel', .002, .0222, 2)
def longgun(o, x, y, z0, m='gun'):
    """a short service carbine standing in the rack, butt down, the muzzle up; it faces the cabin"""
    F = Face((x, y, z0), (0, -1, 0), (0, 0, 1))
    F.box(o, 0, .30, .046, .23, .040, m, .008); F.box(o, 0, .085, .040, .19, .030, 'black', .010, .005); F.box(o, 0, .015, .056, .040, .036, 'black', .010, .002)      # receiver, stock, butt plate
    tube(o, [F.at(0, .40, .020), F.at(0, .66, .020)], .0095, m, 12); tube(o, [F.at(0, .62, .020), F.at(0, .69, .020)], .0145, m, 12); F.box(o, 0, .475, .042, .13, .038, 'black', .012, .002)      # barrel, brake, fore-end
    for k in range(6): F.box(o, 0, .425 + .020 * k, .044, .006, .002, 'mark', .001, .0395, 1)
    F.box(o, .055, .275, .070, .030, .026, 'black', .006, .007); F.box(o, .060, .205, .085, .034, .026, 'black', .010, .007)        # magazine and grip, to the side
    F.box(o, -.006, .33, .020, .10, .016, 'black', .004, .040); lathe(o, [(0, .012), (.05, .012), (.052, .009), (.052, 0)], 'black', F.at(-.006, .30, .064), F.u, 12); F.flat(o, 0, .27, .010, .016, 'glow_r', .0406)
def interior():
    o = Obj('interior'); W = lambda x, z: cab_y(x, z) - .036
    # ---- the sole, the walls down to it, the fire wall under the dash
    n = 30; xs2 = [CX1 + .03 + (1.66 - CX1 - .03) * k / n for k in range(n + 1)]; wy = lambda x: min(W(x, .87), side(x, .42)[0] - .06)
    for s in (1, -1): loft(o, [[(x, s * wy(x), FLOOR), (x, s * wy(x), .60), (x, s * W(x, .87), .87)] for x in xs2], 'cabinin', s > 0)
    o.add([(x, wy(x), FLOOR) for x in xs2] + [(x, -wy(x), FLOOR) for x in xs2[::-1]], [tuple(range(2 * (n + 1)))], 'nonskid')
    for x0, y0, x1, y1 in ((-.10, .36, .75, .62), (.40, -.42, .62, .62)): rbox(o, ((-.10 + .3), .16 if x0 < 0 else -.42, FLOOR + .004), (1.0 if x0 < 0 else .72, .52 if x0 < 0 else .56, .008), 'rubber', .03)
    for k in range(9): rbox(o, (-.15 + .11 * k, .16, FLOOR + .0095), (.012, .46, .004), 'mark', .004, seg=2)
    x = 1.60; o.add([(x, -wy(x) - .02, FLOOR), (x, wy(x) + .02, FLOOR), (x, W(x, 1.1), 1.19), (x, -W(x, 1.1), 1.19)], [(0, 1, 2, 3)], 'cabinin')
    # ---- the dash: one moulding from side to side; its laid-back top holds the live instruments (render/DashRender), a shelf runs to the glass
    prof = [(1.36, .62), (1.12, .80), (1.090, .955), (1.098, .992), (1.142, 1.024), (1.470, 1.2125), (1.492, 1.2180), (1.62, 1.205), (1.86, 1.165)]
    def ends(x): return min(W(min(x, 1.6), 1.17) + .004, cab_y(x, 1.17) - .03)
    rows = [[(x, y, z) for x, z in prof for y in [t * ends(x)]] for t in [-1 + 2 * k / 26 for k in range(27)]]; loft(o, rows, 'dash', True)
    o.add([(1.62, -.8, .62), (1.62, .8, .62), (1.12, .8, .62), (1.12, -.8, .62)], [(0, 1, 2, 3)], 'dash')
    tube(o, [(1.096, t * .93, .974) for t in [-1 + k / 10 for k in range(21)]], .016, 'vinyl', 10)                                       # the padded edge
    for y in (-.86, -.10, .10, .50): tube(o, [(1.0955, y, .958), (1.0955, y, .990)], .0168, 'piping', 8)
    # the wheel's column and shroud
    tube(o, [Vector(WHEEL) - TOW * .018, Vector(WHEEL) - TOW * .16], lambda t: .034 + .018 * t, 'black', 20); rbox(o, Vector(WHEEL) - TOW * .13 + Vector((0, 0, -.02)), (.09, .13, .07), 'dash', .02)
    tube(o, [Vector(WHEEL) - TOW * .06, Vector(WHEEL) - TOW * .06 + Vector((-.01, -.095, .012))], .005, 'steel', 8); lathe(o, [(0, .010), (.025, .010), (.028, 0)], 'black', Vector(WHEEL) - TOW * .06 + Vector((-.01, -.09, .012)), (0, -1, .1), 12)
    # ---- the lever's binnacle to starboard with its trim switch, the two trim tabs' rockers, the engine cut-out's red lanyard
    B = Face((LEVER[0], LEVER[1], LEVER[2] - .012), (0, -1, 0), (1, 0, 0)); rbox(o, (LEVER[0] + .01, LEVER[1], LEVER[2] - .085), (.23, .125, .145), 'dash', .025); rbox(o, (LEVER[0], LEVER[1], LEVER[2] - .006), (.17, .085, .020), 'black', .02)
    for k in range(9): a = math.radians(-46 + 11.5 * k); p = Vector((LEVER[0] + .062 * math.sin(a), LEVER[1] + .030, LEVER[2] + .006)); o.add([p + Vector((-.0008, 0, 0)), p + Vector((.0008, 0, 0)), p + Vector((.0008, .010 if k % 4 == 0 else .006, 0)), p + Vector((-.0008, .010 if k % 4 == 0 else .006, 0))], [(0, 1, 2, 3)], 'piping')
    for i, t in enumerate(('AV', 'N', 'IND')): lettering(o, t, .010, lambda a, b, i=i: Vector((LEVER[0] + .060 - .060 * i + b, LEVER[1] - .032 - a, LEVER[2] + .0050)), 'piping')
    curly(o, (1.19, -.72, 1.00), (1.08, -.60, .93), .06, .0018, 12, .006, 'red')
    # ---- the big radar beside the instruments, in its hooded case on a swivel
    M = Face(RADAR, RR, RUP); M.box(o, 0, 0, .385, .285, .062, 'black', .018, -.062); M.box(o, 0, 0, .392, .292, .010, 'dash', .020, -.010)
    M.flat(o, -.030, .006, .300, .232, 'screen', .0004, .006)
    for r_ in (.0365, .073, .1095): tube(o, [M.at(-.030 + r_ * math.sin(t), .006 + r_ * math.cos(t), .0010) for t in [tau * k / 48 for k in range(48)]], .0006, 'glow_g', 4, True)
    for t in range(0, 360, 30): a = math.radians(t); tube(o, [M.at(-.030 + .104 * math.sin(a), .006 + .104 * math.cos(a), .0010), M.at(-.030 + .1095 * math.sin(a), .006 + .1095 * math.cos(a), .0010)], .0007, 'glow_g', 4)
    tube(o, [M.at(-.030, .006, .0010), M.at(-.030, .1155, .0010)], .0005, 'glow_g', 4)
    for i, t in enumerate(('RADAR X-BAND', '0.5 NM  H-UP', 'GAIN AUTO')): M.words(o, t, .0095, -.174, .112 - .013 * i, 'glow_g', .0010, 'LEFT')
    for i, t in enumerate(('SEA 34', 'RAIN 12', 'TRAILS ON')): M.words(o, t, .0085, .114, -.080 - .012 * i, 'glow_g', .0010, 'RIGHT')
    for i in range(6): M.box(o, .152, .098 - .030 * i, .034, .020, .005, 'dash', .004); M.flat(o, .152, .098 - .030 * i, .016, .0022, 'piping', .0054, .0005)
    M.knob(o, .152, -.098, .017, .016); M.words(o, 'POLIZIA LOCALE', .0085, -.030, -.130, 'piping', .0105); [M.screw(o, sx * .182, sy * .132, .0035, 'steel', .010) for sx in (1, -1) for sy in (1, -1)]
    hood = [M.at(x, .146, 0) for x in (-.196, .196)] + [M.at(x, .150, .075) for x in (.185, -.185)]; o.add(hood + [p + RUP * .004 for p in hood], [(0, 1, 2, 3), (7, 6, 5, 4), (0, 4, 5, 1), (2, 6, 7, 3), (3, 7, 4, 0), (1, 5, 6, 2)], 'black')
    for s in (1, -1): q = [M.at(s * .196, -.05, 0), M.at(s * .196, .146, 0), M.at(s * .185, .150, .075)]; o.add(q + [p + RR * (.003 * s) for p in q], [(0, 1, 2), (5, 4, 3), (0, 3, 4, 1), (1, 4, 5, 2), (2, 5, 3, 0)], 'black')
    p = RADAR - RN * .055; tube(o, [p + Vector((0, 0, -.05)), Vector((p.x + .02, p.y, 1.20))], .026, 'alu', 16); lathe(o, [(0, .062), (.010, .062), (.016, .040), (.030, .034)], 'black', (p.x + .02, p.y, 1.203), (0, 0, 1), 24); cable(o, [p + Vector((.02, 0, -.02)), (p.x + .08, p.y + .03, 1.24), (p.x + .15, p.y + .05, 1.20)], .006)
    # ---- low to the left of the wheel: the electrics' switches, three levers over three keys (core/Scope.SWITCHES: the hand works them)
    Z = Face(FACE_C + FACE_U * -.03 + Vector((0, .53, 0)), (0, -1, 0), FACE_U); Z.box(o, 0, 0, .165, .150, .006, 'black', .008); Z.words(o, 'QUADRO', .0095, 0, .062, 'piping', .0072)
    for i in range(3): Z.toggle(o, -.045 + .045 * i, .030, True, .006); Z.lamp(o, -.045 + .045 * i, .049, 'glow_g', .0026, .006); Z.box(o, -.045 + .045 * i, -.032, .032, .026, .006, 'rubber', .005, .006); Z.flat(o, -.045 + .045 * i, -.032, .016, .0022, 'glow_b', .0124, .0005); Z.words(o, ('SCAFO', 'RADAR', 'AVV.')[i], .0062, -.045 + .045 * i, .010, 'piping', .0072); Z.words(o, ('LUCI', 'POMPE', 'MOTORE')[i], .0062, -.045 + .045 * i, -.054, 'piping', .0072)
    [Z.screw(o, sx * .074, sy * .066, .003, 'steel', .006) for sx in (1, -1) for sy in (1, -1)]
    # ---- the forward shelf: the compass in its bowl, a ticket pad, gloves, a torch, a handheld VHF on its charger, sunglasses, the camera on the glass
    c = Vector((1.66, -.42, 1.205)); lathe(o, [(0, .058), (.018, .056), (.030, .046)], 'black', c, (0, 0, 1), 26); lathe(o, [(.030 + .040 * math.sin(t), .042 * math.cos(t)) for t in [math.pi / 2 * k / 8 for k in range(9)]], 'lampglass', c, (0, 0, 1), 26); lathe(o, [(.031, .036), (.040, .034), (.040, 0)], 'dial', c, (0, 0, 1), 26)
    for k in range(24): t = tau * k / 24; q = c + Vector((.030 * math.cos(t), .030 * math.sin(t), .0408)); d = Vector((math.cos(t), math.sin(t), 0)) * (.005 if k % 6 == 0 else .003); w = Vector((-math.sin(t), math.cos(t), 0)) * .0007; o.add([q - d - w, q + d - w, q + d + w, q - d + w], [(0, 1, 2, 3)], 'mark')
    rbox(o, (1.60, -.70, 1.214), (.10, .155, .014), 'dial', .004); rbox(o, (1.60, -.70, 1.2225), (.098, .152, .004), 'blue', .004); lettering(o, 'VERBALI', .020, lambda a, b: Vector((1.60 + b, -.70 - a, 1.2250)), 'white'); tube(o, [(1.575, -.76, 1.229), (1.64, -.655, 1.229)], .0042, 'red', 8)
    rbox(o, (1.62, -.10, 1.235), (.075, .066, .060), 'black', .012); rbox(o, (1.622, -.10, 1.300), (.040, .058, .120), 'dash', .010); tube(o, [(1.622, -.082, 1.35), (1.625, -.082, 1.47)], lambda t: .0065 - .002 * t, 'rubber', 8); rbox(o, (1.6015, -.10, 1.325), (.002, .040, .024), 'glow_g', .002, seg=1)
    for k in range(5): rbox(o, (1.6012, -.10, 1.262 + .008 * k), (.002, .038, .003), 'black', .001, seg=1)
    tube(o, [(1.66, .60, 1.222), (1.56, .72, 1.222)], .017, 'black', 14); lathe(o, [(0, .017), (.022, .025), (.040, .025), (.041, .021), (.036, 0)], 'black', (1.56, .72, 1.222), (-.10, .12, 0), 18)
    for s in (1, -1): cushion(o, (1.66, .46 + .038 * s, 1.222), (.17, .070, .028)); 
    for k in range(4): tube(o, [(1.745, .43 + .021 * k, 1.222), (1.80 - .01 * abs(k - 1.5), .425 + .024 * k, 1.216)], .0095, 'vinyl', 8)
    for y in (.62, -.62): tube(o, [(1.78, y * .9, 1.18), (1.80, y * .9, 1.20)], .012, 'black', 10)                                             # demister grilles
    for s in (1, -1):
        for k in range(16): x = 1.80 - .11 * (k / 15) ** 2; rbox(o, (x, s * (.10 + .034 * k), 1.176 + .010 * (k / 15)), (.026, .012, .006), 'black', .003, seg=2)
    # ---- the port side: the mate's seat, the patrol's laptop on its arm, the printer under it
    for y in (SEAT[1], .47): suspension(o, .55 if y < 0 else .42, y)
    L = Face((1.05, .47, 1.055), Vector((.10, -1, 0)), Vector((.86, .086, .50))); L.box(o, 0, 0, .330, .230, .022, 'black', .012, -.022); [L.box(o, -.132 + .0265 * i, .052 - .024 * j, .022, .019, .003, 'dash', .003) for i in range(11) for j in range(4)]; L.box(o, 0, -.068, .10, .050, .001, 'dash', .004); L.box(o, 0, -.044, .13, .016, .003, 'dash', .003)
    U = Face(L.at(0, .115, .010) + Vector((.045, .004, .110)), Vector((.10, -1, 0)), Vector((.26, .026, .966))); U.box(o, 0, 0, .335, .235, .018, 'black', .012, -.018); U.flat(o, 0, .006, .298, .188, 'screen', .0006, .004)
    U.words(o, 'POLIZIA LOCALE VENEZIA', .012, 0, .080, 'glow_b'); [U.flat(o, -.10 + .012 * (k % 2), .054 - .0135 * k, .075 + .010 * (k * 7 % 5), .0036, 'glow_b' if k % 4 else 'glow_w', .0012, .0005) for k in range(9)]; [U.box(o, .075, .040 - .032 * k, .10, .024, .0006, 'blue', .002, .0008, 1) for k in range(4)]
    tube(o, [L.at(0, 0, -.022), L.at(0, 0, -.09)], .020, 'alu', 12); tube(o, [L.at(0, 0, -.09), (1.10, .47, .80)], .016, 'alu', 10); rbox(o, (1.20, .47, .74), (.20, .30, .10), 'black', .015); rbox(o, (1.10, .47, .775), (.012, .22, .006), 'dial', .001, seg=1); o.add([(1.098, .37, .775), (1.098, .57, .775), (1.075, .57, .69), (1.075, .37, .69)], [(0, 1, 2, 3)], 'dial')
    # ---- a switchboard with breakers and two fire extinguishers' pulls on the port side of the dash
    P = Face((1.300, .72, 1.1165), (0, -1, 0), FACE_U); P.box(o, 0, 0, .24, .26, .004, 'black', .008)
    for j in range(4):
        for i in range(5): P.toggle(o, -.090 + .045 * i, .085 - .055 * j, (i * 3 + j) % 4 != 0, .004); P.lamp(o, -.090 + .045 * i, .106 - .055 * j, 'glow_g' if (i * 3 + j) % 4 else 'dash', .0022, .004); P.flat(o, -.090 + .045 * i, .067 - .055 * j, .026, .0040, 'piping', .0046, .0005)
    [P.screw(o, sx * .112, sy * .122, .003, 'steel', .004) for sx in (1, -1) for sy in (1, -1)]
    # ---- overhead: a console along the ceiling with radios, dimmers, guarded switches, the grab rail, sun visors, reading lamps
    C = Face((.88, -.42, CEIL - .044), (0, -1, 0), Vector((-1, 0, 0))); rbox(o, (.88, -.42, CEIL - .020), (.36, .46, .048), 'dash', .03, taper=.94)
    for j in range(2): C.box(o, -.115, .070 - .066 * j, .180, .054, .006, 'black', .004); C.flat(o, -.140, .076 - .066 * j, .090, .024, 'glow_g' if j == 0 else 'glow_b', .0068, .002); [C.box(o, -.078 + .018 * k, .055 - .066 * j, .013, .008, .003, 'dash', .002, .006, 2) for k in range(4)]; C.knob(o, -.044, .080 - .066 * j, .0095, .012, 'black', .006)
    for t, j in (('VHF  CH 16', 0), ('TETRA  PL07', 1)): C.words(o, t, .0135, -.140, .076 - .066 * j, 'mark', .0072)
    for i in range(6): C.toggle(o, .035 + .032 * i, .085, i % 3 != 1, .001); C.flat(o, .035 + .032 * i, .066, .022, .0035, 'piping', .0014, .0005); C.lamp(o, .035 + .032 * i, .108, ('glow_g', 'dash', 'glow_g', 'glow_r', 'dash', 'glow_g')[i], .0024)
    for i in range(3): C.box(o, .045 + .055 * i, -.112, .040, .046, .012, 'red', .005); C.words(o, ('MAYDAY', 'EPIRB', 'POMPE')[i], .0085, .045 + .055 * i, -.080, 'piping', .0014)
    B2 = Face(BTN + Vector((0, 0, .008)), (0, -1, 0), (-1, 0, 0)); B2.box(o, 0, 0, .086, .060, .004, 'black', .006); B2.words(o, 'TELELASER', .0105, 0, .021, 'glow_w', .0046); [B2.screw(o, sx * .037, sy * .024, .0024, 'steel', .004) for sx in (1, -1) for sy in (1, -1)]
    for s in (1, -1): tube(o, [(-.45, s * .66, CEIL + .004), (-.43, s * .66, CEIL - .055), (.55, s * .66, CEIL - .055), (.57, s * .66, CEIL + .004)], .012, 'steel', 10); [lathe(o, [(0, .024), (.004, .024), (.006, .012)], 'steel', (x, s * .66, CEIL), (0, 0, -1), 16) for x in (-.45, .57)]
    for y in (-.42, .47): rbox(o, (1.30, y + (.10 if y > 0 else -.16), CEIL - .030), (.020, .34, .11), 'vinyl', .008); tube(o, [(1.30, y - .20, CEIL + .020 - .010), (1.30, y + .20, CEIL + .010)], .006, 'steel', 8)
    for x, y in ((-.10, 0), (.30, .45)): lathe(o, [(0, .060), (.010, .058), (.016, .046), (.012, .044), (.010, 0)], 'white', (x, y, CEIL), (0, 0, -1), 24); lathe(o, [(.0105, .043), (.0108, 0)], 'glow_w', (x, y, CEIL), (0, 0, -1), 20)
    for k in range(9): rbox(o, (-.55 + .13 * k, .0, CEIL - .001), (.004, 1.2 - .02 * k, .003), 'mark', .001, seg=1)
    # the microphone of the loudhailer on its curly cord
    rbox(o, (.80, -.125, CEIL - .105), (.034, .052, .082), 'black', .012); [rbox(o, (.782, -.125, CEIL - .085 - .007 * k), (.002, .034, .003), 'mark', .001, seg=1) for k in range(5)]; rbox(o, (.80, -.125, CEIL - .058), (.012, .016, .020), 'steel', .003); curly(o, (.80, -.125, CEIL - .145), (.86, -.17, CEIL - .045), .09)
    # ---- the scanner's housing: a shallow aluminium tray let into the ceiling, its two rails and motor
    c = Vector((TL.x - .10, TL.y - .02, CEIL - .006)); rbox(o, c, (.34, .44, .012), 'alu', .014); rbox(o, c + Vector((-.012, 0, -.004)), (.285, .395, .012), 'mark', .010); [rbox(o, (TL.x + .045, TL.y + s * .16, CEIL - .020), (.040, .030, .034), 'black', .005) for s in (1, -1)]
    lathe(o, [(0, .017), (.09, .017), (.092, .010), (.10, .010)], 'alu', (TL.x + .052, TL.y - .05, CEIL - .024), (0, 1, 0), 16); [Face(c + Vector((0, 0, -.006)), (0, -1, 0), (-1, 0, 0)).screw(o, sx * .21, sy * .158, .004) for sx in (1, -1) for sy in (1, -1)]; cable(o, [(TL.x + .06, TL.y + .06, CEIL - .02), (TL.x + .12, TL.y + .12, CEIL - .03), (TL.x + .17, TL.y + .16, CEIL + .002)], .005)
    # ================================================= aft, to starboard: the armoury
    X = CX1 + .02 + .004; A = Face((X, -.455, 1.18), (0, 1, 0), (0, 0, 1)); 
    A.box(o, 0, .06, .86, .94, .030, 'alu', .012); A.box(o, 0, .06, .80, .88, .003, 'cabinin', .008, .030)
    for i, y in enumerate((-.29, 0.0, .29)): longgun(o, X + .040, -.455 + y, .80 - .02 + .06, 'gun')
    for z in (1.02, 1.37):
        rbox(o, (X + .075, -.455, z), (.016, .84, .026), 'steel', .005)
        for y in (-.29, 0, .29): rbox(o, (X + .088, -.455 + y, z), (.024, .070, .040), 'black', .008); rbox(o, (X + .102, -.455 + y, z), (.004, .012, .014), 'glow_r' if z < 1.2 else 'steel', .002, seg=2)
    rbox(o, (X + .078, -.455 + .405, 1.20), (.050, .055, .090), 'black', .008); K = Face((X + .104, -.05, 1.20), (0, 1, 0), (0, 0, 1)); [K.box(o, -.013 + .013 * i, .020 - .014 * j, .010, .010, .002, 'dash', .002) for i in range(3) for j in range(4)]; K.flat(o, 0, .036, .034, .008, 'glow_g', .0010)
    A.words(o, 'ARMERIA  -  SOLO PERSONALE AUTORIZZATO', .024, 0, .475, 'blue', .034)
    # the locker with its foam tray pulled out: two pistols, magazines, a taser, cuffs, a torch, spray
    rbox(o, (-.33, -.655, (FLOOR + .76) / 2), (.80, .46, .76 - FLOOR), 'cabinin', .012); rbox(o, (-.33, -.655, .768), (.83, .49, .020), 'dash', .015)
    for k in range(3): rbox(o, (-.33, -.420, .435 + .115 * k), (.76, .012, .100), 'white', .006); tube(o, [(-.40, -.412, .435 + .115 * k), (-.40, -.392, .435 + .115 * k), (-.26, -.392, .435 + .115 * k), (-.26, -.412, .435 + .115 * k)], .005, 'steel', 8); rbox(o, (-.05, -.412, .435 + .115 * k), (.05, .003, .022), 'blue', .002, seg=1)
    shell(o, (-.33, -.640, .805), (.76, .44, .055), 'black', 'foam', .015, .012, floor=.026); T1 = Face((-.33, -.640, .8055), (1, 0, 0), (0, 1, 0))
    pistol(o, T1, -.235, .115); pistol(o, T1, -.235, -.055)
    for k in range(4): T1.box(o, -.075 + .034 * k, .110, .024, .105, .020, 'gun', .003); T1.box(o, -.075 + .034 * k, .168, .018, .012, .018, 'brass', .004)
    T1.box(o, .015, -.060, .120, .034, .030, 'yellow', .008); T1.box(o, -.022, -.098, .036, .060, .028, 'black', .008); T1.box(o, .080, -.060, .018, .040, .028, 'black', .003)                   # the taser
    for s in (1, -1): tube(o, circle(T1.at(.150 + .034 * s, .105, .010), .030, 26), .0045, 'steel', 7, True)
    tube(o, [T1.at(.150, .105, .008), T1.at(.150, .140, .008)], .004, 'steel', 6); lathe(o, [(0, .016), (.13, .016), (.14, .022), (.165, .022), (.166, 0)], 'black', T1.at(.150, -.025, .014), (1, 0, 0), 14); lathe(o, [(0, .017), (.10, .017), (.105, .010), (.125, .010), (.126, 0)], 'orange', T1.at(.150, -.110, .014), (1, 0, 0), 14)
    T1.box(o, .300, .100, .070, .110, .024, 'black', .008); T1.flat(o, .300, .112, .050, .030, 'screen', .0246)                                                                                # a body camera
    # the vests and helmets on their hooks, a rolled chart, the first aid, the extinguisher, the ring's line: to port
    for i, y in enumerate((.80,)): vestm(o, Vector((-.695, y, 1.28)))
    for i in range(2): helmet(o, Vector((-.52 + .30 * i, .775, 1.085)))
    rbox(o, (-.37, .805, .985), (.62, .17, .016), 'alu', .01); [rbox(o, (-.64 + .54 * k, .845, .950), (.012, .06, .07), 'alu', .003) for k in range(2)]
    rbox(o, (-.42, .80, .80), (.34, .13, .24), 'white', .02); Q = Face((-.42, .7345, .80), (1, 0, 0), (0, 0, 1)); Q.box(o, 0, 0, .10, .034, .002, 'glow_g', .002); Q.box(o, 0, 0, .034, .10, .002, 'glow_g', .002); [rbox(o, (-.42 + .10 * s, .732, .905), (.030, .010, .022), 'steel', .003) for s in (1, -1)]
    c = Vector((-.10, .80, .42)); lathe(o, [(0, .054), (.02, .062), (.26, .062), (.31, .045), (.33, .020), (.36, .020)], 'red', c, (0, 0, 1), 24); rbox(o, c + Vector((0, -.02, .375)), (.03, .10, .022), 'black', .006); tube(o, smooth([c + Vector((.02, -.02, .35)), c + Vector((.09, -.02, .33)), c + Vector((.085, -.02, .18)), c + Vector((.07, -.03, .08))], 5), .009, 'black', 8); rbox(o, c + Vector((0, -.0625, .15)), (.07, .004, .09), 'dial', .004)
    [tube(o, circle(c + Vector((0, 0, z)), .0645, 24), .004, 'steel', 6, True) for z in (.09, .24)]
    B3 = Face((.18, .835, 1.02), (1, 0, 0), (0, 0, 1)); B3.box(o, 0, 0, .40, .20, .006, 'teak', .01); [B3.box(o, -.14 + .10 * k, .005 * (k % 2), .080, .11 + .02 * (k % 2), .0012, 'dial', .002, .006, 1) for k in range(4)]; [[B3.flat(o, -.14 + .10 * k, .040 - .016 * j, .056, .0028, 'mark', .0078, .0003) for j in range(5)] for k in range(4)]; [lathe(o, [(0, .004), (.005, .003), (.005, 0)], 'red', B3.at(-.14 + .10 * k, .056, .007), B3.n, 8) for k in range(4)]
    for k in range(3): tube(o, [(-.60 + .05 * k, .84, .36), (-.58 + .05 * k, .85, .70)], .020, 'dial' if k % 2 else 'blue', 12)
    duffel(o, (.10, .78, FLOOR + .10), .46, .092, 'navy', (1, 0, 0), 'POLIZIA')
    # the pedal rest, the cabin heater's grille, the hatch in the sole with its ring
    rbox(o, (1.24, -.42, FLOOR + .055), (.20, .46, .012), 'alu', .02); [rbox(o, (1.17 + .034 * k, -.42, FLOOR + .064), (.010, .42, .006), 'black', .003, seg=2) for k in range(5)]; [rbox(o, (1.594, .05 + .05 * k, .50), (.006, .036, .12), 'black', .006, seg=2) for k in range(5)]
    return o.build(.0)
def cab_y(x, z):
    """half the cabin's width at x, z"""
    best = 0; pr = None
    for k in range(121):
        cx, cy = cab(k / 120, z)
        if pr and pr[0] <= x <= cx + 1e-9: f = (x - pr[0]) / max(1e-6, cx - pr[0]); return pr[1] + (cy - pr[1]) * f
        pr = (cx, cy)
    return 0.0 if x > pr[0] else cab(0, z)[1]
def suspension(o, x, y):
    """a shock-absorbing helm seat: a pillar on a slide, bellows, a deep bucket with bolsters, a headrest, armrests"""
    z = .86 - .055
    rbox(o, (x - .06, y, FLOOR + .014), (.40, .36, .026), 'alu', .03); [Face((x - .06, y, FLOOR + .028), (0, -1, 0), (1, 0, 0)).screw(o, sx * .14, sy * .16, .008) for sx in (1, -1) for sy in (1, -1)]
    lathe(o, [(0, .095), (.02, .095)] + [q for k in range(6) for q in ((.03 + .036 * k, .100), (.048 + .036 * k, .078))] + [(.25, .095), (.27, .095)], 'rubber', (x - .06, y, FLOOR + .028), (0, 0, 1), 24)
    for s in (1, -1): tube(o, [(x - .19, y + s * .09, FLOOR + .03), (x - .20, y + s * .09, z - .06)], .016, 'steel', 10)
    rbox(o, (x - .04, y, z - .072), (.46, .44, .030), 'black', .04); cushion(o, (x, y, z), (.47, .47, .115)); [cushion(o, (x + .01, y + s * .215, z + .040), (.42, .070, .095)) for s in (1, -1)]
    cushion(o, (x - .245, y, z + .275), (.105, .45, .47), -.045); [cushion(o, (x - .215, y + s * .205, z + .26), (.105, .075, .36), -.045) for s in (1, -1)]; cushion(o, (x - .285, y, z + .585), (.080, .27, .15), -.02)
    for s in (1, -1): tube(o, [(x - .275, y + s * .07, z + .50), (x - .285, y + s * .07, z + .56)], .008, 'steel', 8); cushion(o, (x - .02, y + s * .285, z + .185), (.30, .060, .045)); tube(o, [(x - .20, y + s * .27, z + .10), (x - .16, y + s * .285, z + .165), (x + .06, y + s * .285, z + .165)], .012, 'black', 8)
    lettering(o, 'POLIZIA', .045, lambda a, b: Vector((x - .345, y - a, z + .50 + b)) + Vector((0, 0, -.12)), 'piping'); tube(o, [(x + .16, y - .26, z - .06), (x + .24, y - .28, z - .05)], .008, 'steel', 8)
    lathe(o, [(0, .012), (.03, .012), (.034, 0)], 'black', (x + .22, y - .277, z - .052), (1, -.2, .1), 10)
    strap(o, [(x - .23, y + .20, z + .47), (x - .185, y + .10, z + .30), (x - .180, y - .06, z + .12), (x - .14, y - .20, z + .055)], .045, 'black', (.0, .55, .5))
def vestm(o, c):
    """a stab vest on its hook"""
    rows = []
    for i in range(9):
        t = i / 8; z = c.z + .16 - .42 * t; w = (.17 if t < .25 else .215 + .02 * math.sin(t * 5)) ; rows.append([(c.x + .055 * math.sin(a) ** 2 + .012 + .012 * math.sin(a * 5) * .3, c.y + w * .62 * math.cos(a), z) for a in [math.pi * k / 14 for k in range(15)]])
    loft(o, rows, 'navy', True)
    F = Face((c.x + .078, c.y, c.z - .02), (0, 1, 0), (0, 0, 1)); F.box(o, 0, .085, .185, .048, .002, 'piping', .003); F.words(o, 'POLIZIA', .034, 0, .085, 'mark', .003)
    for i in range(3): F.box(o, -.075 + .075 * i, -.075, .060, .080, .026, 'navy', .010); F.box(o, -.075 + .075 * i, -.040, .062, .022, .030, 'navy', .004)
    F.box(o, -.075, .010, .045, .070, .028, 'black', .008); tube(o, [F.at(-.062, .04, .014), F.at(-.060, .13, .014)], .004, 'black', 7); tube(o, [(c.x, c.y, c.z + .15), (c.x + .03, c.y, c.z + .19), (c.x - .01, c.y, c.z + .22)], .006, 'steel', 8)
    for s in (1, -1): strap(o, [(c.x + .05, c.y + s * .07, c.z + .15), (c.x + .035, c.y + s * .055, c.z + .19), (c.x, c.y + s * .05, c.z + .20)], .035, 'navy')
def helmet(o, c):
    rows = [[(c.x + .125 * math.sin(p) * math.cos(a), c.y + .105 * math.sin(p) * math.sin(a), c.z + .115 * math.cos(p)) for a in [tau * k / 26 for k in range(26)]] for p in [.02 + 1.75 * i / 11 for i in range(12)]]
    loft(o, rows, 'white', closed=True); tube(o, [(c.x + .124 * math.cos(a), c.y + .104 * math.sin(a), c.z - .020) for a in [tau * k / 30 for k in range(30)]], .006, 'black', 7, True)
    v = [[(c.x + (.135) * math.sin(p) * math.cos(a), c.y + .115 * math.sin(p) * math.sin(a), c.z + .118 * math.cos(p)) for a in [math.radians(-62 + 124 * k / 12) - math.pi / 2 for k in range(13)]] for p in [1.0 + .85 * i / 6 for i in range(7)]]; loft(o, v, 'screen'); lathe(o, [(0, .014), (.006, .012), (.007, 0)], 'black', (c.x + .118, c.y - .02, c.z + .03), (1, 0, 0), 12)
    lettering(o, 'PL', .045, lambda a, b: Vector((c.x + a, c.y - .062 - .040 * (1 - abs(b) * 4), c.z + .085 + b * .55)), 'blue')
# ------------------------------------------------------------------ the cockpit, where the old console stood: lockers, bags, the crew's gear
def cockpitgear():
    o = Obj('helm')
    rbox(o, (-1.14, -.70, (SOLE + .78) / 2 + .01), (.62, .56, .78 - SOLE - .02), 'white', .05); rbox(o, (-1.14, -.70, .788), (.64, .58, .022), 'white', .06); rbox(o, (-1.14, -.70, .802), (.54, .48, .006), 'nonskid', .04)
    F = Face((-1.14, -.4195, .575), (1, 0, 0), (0, 0, 1)); [F.box(o, -.15 + .30 * k, 0, .27, .30, .012, 'white', .015) for k in range(2)]; [lathe(o, [(0, .020), (.006, .020), (.007, .012), (.003, 0)], 'steel', F.at(-.15 + .30 * k, .10, .012), F.n, 18) for k in range(2)]; F.words(o, 'DOTAZIONI DI BORDO', .034, 0, -.115, 'blue', .0135)
    duffel(o, (-1.14, -.80, .905), .56, .108, 'navy', (1, 0, 0)); 
    # an armoured equipment case with latches, the ram, two cones, the evidence box, a coil of orange line
    c = Vector((-1.12, -.555, .882)); rbox(o, c, (.44, .17, .145), 'black', .02); rbox(o, c + Vector((0, 0, .022)), (.452, .182, .010), 'dash', .02); [rbox(o, c + Vector((.12 * s, .090, .010)), (.045, .012, .050), 'steel', .004) for s in (1, -1)]; tube(o, [c + Vector((-.06, .086, -.02)), c + Vector((-.06, .112, -.02)), c + Vector((.06, .112, -.02)), c + Vector((.06, .086, -.02))], .008, 'black', 8); lettering(o, 'POLIZIA', .040, lambda a, b: c + Vector((-a, -b * .9 - .01, .0735)), 'piping')
    tube(o, [(-1.70, -.905, .43), (-1.70 + .52, -.93, .43)], .040, 'red', 18); [tube(o, [(-1.60 + .24 * k, -.915, .47), (-1.60 + .24 * k, -.915, .53), (-1.50 + .24 * k, -.92, .53), (-1.50 + .24 * k, -.92, .47)], .010, 'black', 8) for k in range(2)]
    for k in range(3): p = Vector((-1.86, -.80, SOLE + .02 + .045 * k)); 
    rbox(o, (-1.86, -.80, SOLE + .028), (.24, .24, .022), 'black', .03); lathe(o, [(0, .085), (.10, .062), (.10, .062, 'orange'), (.17, .046, 'piping'), (.23, .032, 'orange'), (.32, .012, 'orange'), (.32, 0)], 'orange', (-1.86, -.80, SOLE + .038), (0, 0, 1), 24); lathe(o, [(0, .087), (.10, .064), (.17, .048), (.23, .034), (.33, .014), (.33, 0)], 'orange', (-1.86, -.80, SOLE + .085), (0, 0, 1), 24)
    shell(o, (-1.52, .905, SOLE + .125), (.42, .20, .22), 'blue', 'cabinin', .02, .010, .92, .008); [rbox(o, (-1.60 + .14 * k, .905, SOLE + .20), (.10, .13, .10 + .02 * k), ('dial', 'tarp', 'dial')[k], .008) for k in range(2)]; lettering(o, 'REPERTI', .050, lambda a, b: Vector((-1.52 + a, .799, SOLE + .13 + b)), 'white')
    for i, x in enumerate((-2.05, -2.30)): vest2(o, Vector((x, -.985, .64)))
    # the bench across the stern of the cockpit, the lifebuoy, the coiled line, the boathook: as they were
    rbox(o, (-2.99, 0, .56), (.36, 1.72, .40), 'white', .03)
    for y in (-.57, 0, .57): cushion(o, (-2.99, y, .80), (.38, .555, .10)); cushion(o, (-3.155, y, .985), (.085, .55, .26), -.02)
    buoy(o, Vector((-1.02, 1.008, .60)))
    n = 260; tube(o, [(-2.45 + (.14 + .008 * math.sin(t * .7)) * math.cos(t), .72 + (.14 + .008 * math.sin(t * .7)) * math.sin(t), SOLE + .028 + .012 * (t / tau % 5)) for t in [k / n * tau * 5 for k in range(n + 1)]], .0105, 'rope', 7)
    tube(o, [(-2.90, 1.10, .985 - .13), (-.95, 1.13, .985 - .13)], .013, 'teak', 10); tube(o, [(-.95, 1.13, .855), (-.86, 1.13, .855), (-.82, 1.12, .885), (-.84, 1.11, .91)], .008, 'steel', 8)
    # the work lamp and the grab rail on the bulkhead
    x = CX1 - .02; tube(o, [(x, -.92, 1.30), (x - .055, -.92, 1.30), (x - .055, .02, 1.30), (x, .02, 1.30)], .013, 'steel', 10); rbox(o, (x - .02, -.45, 1.70), (.045, .26, .055), 'black', .012); rbox(o, (x - .044, -.45, 1.70), (.004, .235, .038), 'lampglass', .006)
    lettering(o, 'POLIZIA LOCALE', .085, lambda a, b: Vector((x - .0045, -.45 - a, 1.50 + b)), 'blue')
    return o.build(.0)
def vest2(o, c):
    cushion(o, c, (.20, .060, .34)); cushion(o, c + Vector((0, .035, .02)), (.075, .050, .26)); [rbox(o, c + Vector((0, .045, z)), (.206, .060, .020), 'piping', .006) for z in (-.07, .06)]
# ------------------------------------------------------------------ the scanner. Origins on the hinge (the game turns them: core/TelelaserRig); at rest here it hangs straight down, its glass to -x
TW, TH = .350, .226; GW, GH = .288, .180; GLY, GLZ = .018, -.108      # the case; the glass, its middle
def tl_arm():
    o = Obj('tl_arm')
    for s in (1, -1): rbox(o, (.010, s * .120, .030), (.018, .016, .080), 'alu', .004); lathe(o, [(-.012, .013), (.012, .013), (.013, .009), (.013, 0)], 'steel', (.010, s * .120, 0), (0, s, 0), 16); tube(o, [(.018, s * .135, .075), (.018, s * .135, .010)], .006, 'steel', 8); [rbox(o, (.018, s * .135, .020 + .009 * k), (.017, .017, .004), 'black', .006, seg=2) for k in range(5)]
    tube(o, [(.010, -.125, 0), (.010, .125, 0)], .0065, 'steel', 10); rbox(o, (.010, 0, .066), (.030, .285, .012), 'alu', .004); cable(o, [(.02, .05, .07), (.045, .06, .03), (.030, .05, -.03)], .004); cable(o, [(.02, .03, .07), (.040, .035, .02), (.030, .03, -.03)], .003, 'red'); return o.build(.0008)
def tl_screen():
    o = Obj('tl_screen'); F = Face((0, 0, -TH / 2 - .004), (0, -1, 0), (0, 0, 1)); g = lambda y, z: (-y, z + TH / 2 + .004)      # y, z of the hinge's frame -> the face's x, y
    F.box(o, 0, 0, TW, TH, .024, 'gun', .014, -.030);
    gx, gy = g(GLY, GLZ)
    # the bezel: a frame, open in the middle
    w = rr3(TW - .006, TH - .006, .012, 5); q = rr3(GW + .012, GH + .012, .006, 5); k = len(w); o.add([F.at(a, b, -.006) for a, b in w] + [F.at(a * .990, b * .985, 0) for a, b in w] + [F.at(gx + a, gy + b, 0) for a, b in q], [(i, (i + 1) % k, k + (i + 1) % k, k + i) for i in range(k)] + [(k + i, k + (i + 1) % k, 2 * k + (i + 1) % k, 2 * k + i) for i in range(k)], 'gun')
    q = rr3(GW + .012, GH + .012, .006, 3); p = rr3(GW, GH, .004, 3); k = len(q); o.add([F.at(gx + a, gy + b, .0004) for a, b in q] + [F.at(gx + a, gy + b, -.0050) for a, b in p], [(i, (i + 1) % k, k + (i + 1) % k, k + i) for i in range(k)], 'black'); F.flat(o, gx, gy, GW, GH, 'screen', -.0052, .004)      # the glass lies in a recess
    bx = TW / 2 - .0165
    for i in range(6): y = .066 - .027 * i; F.box(o, bx, y, .021, .018, .0046, 'rubber', .005, .0); F.flat(o, bx, y, .010, .0016, 'piping', .0050, .0004); (F.flat(o, bx, y, .0016, .008, 'piping', .0050, .0004) if i in (1, 4) else None)
    for i in range(3): lathe(o, [(0, .0034), (.0018, .0034), (.0018, .0024)], 'steel', F.at(bx - .008 + .008 * i, .092, 0), F.n, 10)
    [F.screw(o, sx * (TW / 2 - .009), sy * (TH / 2 - .009), .0036, 'steel', .0) for sx in (1, -1) for sy in (1, -1)]; [F.screw(o, x, -(TH / 2 - .0085), .0028, 'steel', .0) for x in (-.085, .085)]
    F.words(o, 'POLIZIA LOCALE  -  VENEZIA', .0085, -.012, -(TH / 2 - .0088), 'alu', .0004); F.words(o, 'TLM-3', .0060, TW / 2 - .045, -(TH / 2 - .0088), 'alu', .0004)
    # rubber corners, the finned back, the handle, the lens of its own camera on top, the hinge's lugs
    for sx in (1, -1):
        for sy in (1, -1): c = F.at(sx * (TW / 2 - .010), sy * (TH / 2 - .010), -.014); rbox(o, c, (.040, .030, .030), 'rubber', .010)
    B = Face((0.030, 0, -TH / 2 - .004), (0, 1, 0), (0, 0, 1)); [B.box(o, -.105 + .0175 * k, .010, .007, .150, .012, 'gun', .002) for k in range(13)]; B.box(o, 0, -.085, .10, .026, .010, 'black', .006); B.words(o, 'POLIZIA LOCALE', .017, 0, .098, 'piping', .0008); [B.screw(o, sx * .145, sy * .085, .004) for sx in (1, -1) for sy in (1, -1)]
    for s in (1, -1): rbox(o, (.010, s * .098, -.004), (.024, .018, .026), 'alu', .005)
    tube(o, [(.012, -TW / 2 + .004, -.055), (.012, -TW / 2 - .020, -.062), (.012, -TW / 2 - .020, -.165), (.012, -TW / 2 + .004, -.172)], .0065, 'rubber', 10); return o.build(.0)
def tl_btn():
    """the push button: origin on its face's middle when out, pressed along +z"""
    o = Obj('tl_btn'); F = Face((0, 0, 0), (0, -1, 0), (-1, 0, 0)); F.box(o, 0, 0, .034, .022, .012, 'rubber', .005, -.012); return o.build()
