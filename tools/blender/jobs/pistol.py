#!/usr/bin/env python3
"""The service pistol: an original nine-millimetre of the usual kind, no maker's lines or marks. Metres, x along the barrel, y to the
left, z up, the origin where the hand closes on the grip. The slide, the magazine and an empty case are parts of their own.
usage: python3 pistol.py OUTDIR [render] [export]"""
import os, sys
_s = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'helicopter.py')).read()
exec(_s[:_s.index('# ------------------------------------------------------------------ the lines, off')])
_e = _s[_s.index("if 'export' in sys.argv:"):]
MATS_ = {'poly': (-1.18, (.035, .036, .040)), 'nitr': (-1.62, (.050, .052, .058)), 'bore': (-1.05, (.006, .006, .006)), 'brass': (-1.92, (.80, .56, .20)), 'dot': (-1.3, (.85, .86, .84)), 'shine': (-1.93, (.50, .51, .53))}
for n, (code, rgb) in MATS_.items():
    m = bpy.data.materials.new(n); m.use_nodes = True; b = m.node_tree.nodes['Principled BSDF']; b.inputs['Base Color'].default_value = (*rgb, 1); b.inputs['Roughness'].default_value = max(.06, .85 - .73 * min(1, -code - 1)); b.inputs['Metallic'].default_value = .85 if n in ('nitr', 'brass', 'shine') else 0; MATS[n] = m; GLOSS[n] = (code, rgb)
def plate(o, pts, y, m, y0=None):
    """an outline in the side's plane, [y] thick (half), from the left side to the right"""
    n = len(pts); a = y if y0 is None else y0; v = [(x, y, z) for x, z in pts] + [(x, -a if y0 is None else y0, z) for x, z in pts]; o.add(v, [tuple(range(n)), tuple(range(n, 2 * n))[::-1]] + [(k, k + n, (k + 1) % n + n, (k + 1) % n) for k in range(n)], m)
def frame_():
    o = Obj('pistol'); q = Obj('grip')
    # the grip, raked, swelling at the palm, a flared foot; the frame over it with its dust cover
    plate(q, [(-.030, .034), (-.040, .022), (-.034, .004), (-.041, -.018), (-.050, -.048), (-.055, -.064), (-.008, -.072), (-.004, -.058), (.003, -.036), (.009, -.012), (.016, .010), (.024, .018), (.030, .034)], .0145, 'poly')
    plate(q, [(-.046, .040), (-.046, .030), (-.030, .028), (.030, .026), (.052, .026), (.058, .028), (.122, .029), (.124, .034), (.124, .041), (-.046, .041)], .0125, 'poly')
    a = q.build(.0042, 50); o_ = Obj('bits')
    tube(o_, smooth([(.022, 0, .014), (.030, 0, -.003), (.046, 0, -.006), (.062, 0, .000), (.066, 0, .014), (.060, 0, .027)], 6), .0036, 'poly', 8)       # the guard
    tube(o_, smooth([(.036, 0, .028), (.038, 0, .016), (.034, 0, .006), (.030, 0, .002)], 5), .0030, 'nitr', 8)                                              # the trigger
    for s in (1, -1):
        for k in range(7):
            for j in range(3): z = -.052 + k * .0095; x = -.0265 + z * .28 + j * .0085; rbox(o_, (x, s * .0143, z), (.0062, .0010, .0062), 'poly', .001)       # the chequering
        rbox(o_, (.012, s * .0132, .034), (.030, .0022, .0050), 'nitr', .001)
        lathe(o_, [(0, .0030), (.0014, .0028), (.0016, 0)], 'nitr', (.044, s * .0124, .034), (0, s, 0), 12)
    for k in range(3): rbox(o_, (.088 + k * .010, 0, .0278), (.005, .020, .003), 'poly', .0008)
    rbox(o_, (.004, .0150, .012), (.007, .003, .007), 'nitr', .002)                                                                                             # the catch of the magazine
    lathe(o_, [(-.03, .0058, 'shine'), (.137, .0058, 'shine'), (.1375, .0044, 'shine'), (.128, .0042, 'bore'), (.127, 0, 'bore')], 'shine', (0, 0, .0545), (1, 0, 0), 20)          # the barrel
    b = o_.build(); return joined('pistol', a, b)
def slide():
    q = Obj('sl'); w = .0125
    pts = [(-w, .0415), (w, .0415), (w, .060), (w - .0035, .0655), (-w + .0035, .0655), (-w, .060)]; n = 6; X = (-.052, .1345); v = [(x, y, z) for x in X for y, z in pts]
    q.add(v, [tuple(range(n))[::-1], tuple(range(n, 2 * n))] + [(k, (k + 1) % n, (k + 1) % n + n, k + n) for k in range(n)], 'nitr'); a = q.build(.0012, 50); o = Obj('b')
    for s in (1, -1):
        for k in range(8): rbox(o, (-.046 + k * .0036, s * .01255, .0515), (.0014, .0010, .0170), 'bore', .0003)
        for k in range(4): rbox(o, (.104 + k * .0036, s * .01255, .0515), (.0014, .0010, .0150), 'bore', .0003)
    rbox(o, (.036, -.0095, .0595), (.034, .0070, .0110), 'bore', .001); rbox(o, (.036, -.0105, .0590), (.031, .0058, .0095), 'shine', .001)                      # where the cases come out
    rbox(o, (-.044, 0, .0685), (.010, .019, .0065), 'nitr', .0015); rbox(o, (-.0445, 0, .0700), (.012, .0036, .0050), 'bore', .0003); rbox(o, (.124, 0, .0685), (.006, .0036, .0065), 'nitr', .0008)
    for y in (-.0062, .0062): lathe(o, [(0, .0011), (.0004, 0)], 'dot', (-.0491, y, .0690), (-1, 0, 0), 10)
    lathe(o, [(0, .0013), (.0004, 0)], 'dot', (.1209, 0, .0695), (-1, 0, 0), 10); lathe(o, [(0, .0064), (.0006, .0062)], 'bore', (.1345, 0, .0545), (1, 0, 0), 18); rbox(o, (-.054, 0, .052), (.005, .006, .012), 'nitr', .0012)
    return joined('pistol_slide', a, o.build())
def mag():
    q = Obj('m'); plate(q, [(-.046, -.058), (-.051, -.074), (-.006, -.080), (-.002, -.066)], .0125, 'poly'); plate(q, [(-.045, -.060), (-.006, -.068), (.018, .030), (-.020, .034)], .0102, 'nitr'); a = q.build(.002, 50); o = Obj('b'); lathe(o, [(-.006, .0048), (.012, .0048), (.013, .0038), (.018, .0034, 'shine'), (.0215, .0016, 'shine'), (.022, 0, 'shine')], 'brass', (-.006, 0, .037), (1, 0, .12), 14)
    return joined('pistol_mag', a, o.build())
def case(): o = Obj('pistol_case'); lathe(o, [(-.0095, 0), (-.0095, .0048), (-.0085, .0048), (-.0080, .0042), (-.0072, .0049), (.0095, .0048), (.0095, .0042, 'bore'), (-.006, .0040, 'bore'), (-.006, 0, 'bore')], 'brass', (0, 0, 0), (1, 0, 0), 14); return o.build()
def joined(name, a, b):
    for o in bpy.context.selected_objects: o.select_set(False)
    a.select_set(True); b.select_set(True); bpy.context.view_layer.objects.active = a; bpy.ops.object.join(); a.name = name; a.data.name = name; a.data.set_sharp_from_angle(angle=math.radians(40)); a.select_set(False); return a
ALL = [frame_(), slide(), mag(), case()]; D = {o.name: o for o in ALL}; BODY = []
print({o.name: sum(len(p.vertices) - 2 for p in o.data.polygons) for o in ALL})
if 'render' in sys.argv:
    w = bpy.data.worlds.new('w'); S.world = w; w.use_nodes = True; bg = w.node_tree.nodes['Background']; bg.inputs[0].default_value = (.5, .58, .7, 1); bg.inputs[1].default_value = .7
    for rot, e in (((.7, .3, .5), 3.2), ((1.1, 0, -2.3), 1.0)): l = bpy.data.lights.new('s', 'SUN'); l.energy = e; l.angle = .1; q = bpy.data.objects.new('s', l); q.rotation_euler = rot; S.collection.objects.link(q)
    cam = bpy.data.cameras.new('c'); cam.clip_start = .005; co = bpy.data.objects.new('c', cam); S.collection.objects.link(co); S.camera = co; S.render.engine = 'CYCLES'; S.cycles.samples = 24; S.cycles.use_denoising = True; S.render.resolution_x = 900; S.render.resolution_y = 600; D['pistol_case'].location = (.09, 0, -.05)
    for n, loc, at, lens in (('side', (.04, .62, .02), (.035, 0, 0), 85), ('back', (-.36, .05, .16), (.06, 0, .03), 60), ('front', (.34, -.24, .12), (.03, 0, .01), 60)): co.location = loc; co.rotation_euler = (Vector(loc) - Vector(at)).to_track_quat('Z', 'Y').to_euler(); cam.lens = lens; S.render.filepath = f'{OUT}/pistol_{n}.png'; bpy.ops.render.render(write_still=True)
if 'export' in sys.argv:
    exec(_e[:_e.index("    tri = {")].replace("light_settings.distance = .9", "light_settings.distance = .03")); [save(n, mesh(D[n], 1)) for n in ('pistol', 'pistol_slide', 'pistol_mag', 'pistol_case')]
