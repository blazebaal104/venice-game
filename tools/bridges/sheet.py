"""The bridges' own sheet: every material as a flat strip, painted with the same procedural materials as the older bridges
(tools/blender/lmcommon.py) by Blender, seams closed. Writes bridge_k_atlas.jpg and sheet.json. No photograph is used.
  python3 sheet.py OUT_DIR"""
import bpy, os, sys, math, json
import numpy as np
from PIL import Image
OUTD = sys.argv[1]; HERE = HERE0 = os.path.dirname(os.path.abspath(__file__)); os.environ.setdefault('AO_SAMPLES', '1')
sys.argv = ['x', '--', '/tmp/x.blend', '/tmp/x.png']; src = open(HERE + '/../blender/build_bridges.py').read(); src = src[:src.index('# ---------------------------------------------------------------- geometry helpers')]
__file__ = HERE + '/../blender/build_bridges.py'; exec(src)
def lining(nt, c):                                      # the vault from below: brick on edge, damp and salt
    base = N(nt, "ShaderNodeTexNoise", i_Scale=1.3, i_Detail=5.0); L(nt, c, base.inputs["Vector"]); k = mix(nt, (0.50, 0.30, 0.24, 1), (0.64, 0.42, 0.33, 1), base.outputs["Fac"])
    sz = sep_z(nt, c); cv = N(nt, "ShaderNodeCombineXYZ"); L(nt, sz.outputs["X"], cv.inputs["X"]); L(nt, sz.outputs["Z"], cv.inputs["Y"]); k = joints(nt, k, cv.outputs[0], .26, .075, .5, mortar=.012, jcol=(.55, .52, .46), var=.2)
    e = N(nt, "ShaderNodeTexNoise", i_Scale=1.8, i_Detail=5.0); L(nt, c, e.inputs["Vector"]); return mix(nt, k, (.80, .78, .72, 1), mathn(nt, "MULTIPLY", ramp_val(nt, e.outputs["Fac"], .56, .74), .6))
def tread(nt, c):                                       # grey trachyte with the white Istrian nosing
    b = N(nt, "ShaderNodeTexNoise", i_Scale=7.0, i_Detail=6.0); L(nt, c, b.inputs["Vector"]); k = mix(nt, (.40, .39, .37, 1), (.55, .53, .50, 1), b.outputs["Fac"]); sz = sep_z(nt, c); w = ramp_val(nt, sz.outputs["Z"], .105, .095)
    s = mix(nt, (.78, .76, .71, 1), (.88, .86, .81, 1), b.outputs["Fac"]); k = mix(nt, k, s, w); j = N(nt, "ShaderNodeCombineXYZ"); j.inputs["Y"].default_value = 2.5; L(nt, sz.outputs["X"], j.inputs["X"]); return joints(nt, k, j.outputs[0], 1.15, 5.0, .5, mortar=.008, jcol=(.4, .39, .37), var=.08)
def paving(nt, c):
    b = N(nt, "ShaderNodeTexNoise", i_Scale=6.0, i_Detail=6.0); L(nt, c, b.inputs["Vector"]); k = mix(nt, (.40, .39, .37, 1), (.56, .54, .51, 1), b.outputs["Fac"]); return joints(nt, k, uv_face(nt, c), .85, .4, .5, mortar=.012, jcol=(.45, .44, .41), var=.18)
def planksz(col0, col1):
    def f(nt, c):
        b = N(nt, "ShaderNodeTexNoise", i_Scale=5.0, i_Detail=5.0); L(nt, c, b.inputs["Vector"]); k = mix(nt, col0, col1, b.outputs["Fac"]); sz = sep_z(nt, c); cv = N(nt, "ShaderNodeCombineXYZ"); L(nt, sz.outputs["Z"], cv.inputs["X"]); L(nt, sz.outputs["X"], cv.inputs["Y"]); return joints(nt, k, cv.outputs[0], 9.0, .15, 0.0, mortar=.010, jcol=(.16, .13, .10), var=.28)
    return f
def grain(a, b, slime=False):
    def f(nt, c):
        mp = N(nt, "ShaderNodeMapping"); L(nt, c, mp.inputs[0]); mp.inputs["Scale"].default_value = (1.2, 14, 14); g = N(nt, "ShaderNodeTexNoise", i_Scale=3.0, i_Detail=6.0); L(nt, mp.outputs[0], g.inputs["Vector"]); k = mix(nt, a, b, g.outputs["Fac"])
        if slime: sz = sep_z(nt, c); k = mix(nt, k, (.09, .12, .07, 1), mathn(nt, "MULTIPLY", ramp_val(nt, sz.outputs["X"], 1.0, .15), .9)); k = mix(nt, k, (.55, .53, .47, 1), mathn(nt, "MULTIPLY", ramp_val(nt, g.outputs["Fac"], .6, .8), .3))
        return k
    return f
def paint(col, rust=.25):
    def f(nt, c):
        n = N(nt, "ShaderNodeTexNoise", i_Scale=4.0, i_Detail=6.0); L(nt, c, n.inputs["Vector"]); k = mix(nt, (col[0] * .8, col[1] * .8, col[2] * .8, 1), (*[v * 1.2 for v in col], 1), n.outputs["Fac"]); r = N(nt, "ShaderNodeTexNoise", i_Scale=2.2, i_Detail=7.0); L(nt, c, r.inputs["Vector"]); return mix(nt, k, (.30, .17, .10, 1), mathn(nt, "MULTIPLY", ramp_val(nt, r.outputs["Fac"], .62, .74), rust))
    return f
def voussoirs(nt, c):
    k = stone_base(nt, c, 1.04); sz = sep_z(nt, c); cv = N(nt, "ShaderNodeCombineXYZ"); L(nt, sz.outputs["X"], cv.inputs["X"]); cv.inputs["Y"].default_value = 2.5; k = joints(nt, k, cv.outputs[0], .62, 5.0, 0.0, mortar=.010, jcol=(.42, .40, .37), var=.14); return weather(nt, c, k, streak=.35, tide=False, grime=.18)
# the damp foot of the walls is painted here once, by its height over the water
def wall_(m): return lambda nt, c: m(nt, c)
ashlar = lambda nt, c: weather(nt, c, joints(nt, stone_base(nt, c, 1.03), uv_face(nt, c), 1.1, .42, .5, mortar=.010, jcol=(.48, .46, .42)), streak=.45, grime=.22)
def worn(nt, c):                                        # brick with scraps of old plaster on it
    k = m_brick((.95, .92, .9))(nt, c); n = N(nt, "ShaderNodeTexNoise", i_Scale=1.1, i_Detail=7.0, i_Roughness=.68); L(nt, c, n.inputs["Vector"]); return mix(nt, k, (.72, .62, .50, 1), mathn(nt, "MULTIPLY", ramp_val(nt, n.outputs["Fac"], .54, .58), .8))
#         name        material              metres w  v0    h    detail layer (render: the array's own light and dark)
STRIPS = [('ashlar', ashlar, 10.7, -.6, 5.6, 17), ('brick', m_brick(), 10.7, -.6, 5.6, 18), ('brickworn', worn, 10.7, -.6, 5.6, 18), ('ochre', m_stucco((.82, .66, .45)), 10.7, -.6, 5.6, 18), ('pink', m_stucco((.80, .56, .46)), 10.7, -.6, 5.6, 18),
          ('vault', lining, 10.7, 0, 4.4, 18), ('vaultstone', lambda nt, c: joints(nt, stone_base(nt, c, .86), uv_face(nt, c), 1.2, .5, .5, mortar=.012, var=.2), 10.7, 0, 4.4, 17), ('paving', paving, 10.7, 0, 2.4, 25),
          ('stone', lambda nt, c: weather(nt, c, stone_base(nt, c, 1.08), streak=.3, tide=False, grime=.16), 10.7, 0, 1.2, 15), ('planks', planksz((.34, .27, .20, 1), (.52, .43, .33, 1)), 10.7, -1.7, 3.4, 11), ('balfar', None, 10.7, 0, .7, 15),
          ('ring', voussoirs, 10.7, 0, .45, 15), ('tread', tread, 10.7, 0, .46, 25), ('riser', lambda nt, c: stone_base(nt, c, .95), 10.7, 0, .2, 15),
          ('woodred', grain((.30, .16, .09, 1), (.50, .29, .17, 1)), 10.7, 0, .5, 11), ('wood', grain((.22, .17, .12, 1), (.42, .35, .27, 1)), 10.7, 0, .5, 11), ('pile', grain((.20, .16, .12, 1), (.42, .36, .29, 1), True), 10.7, 0, .9, 11),
          ('iron', paint((.07, .08, .075)), 10.7, 0, .35, 33), ('irondark', paint((.13, .13, .13)), 10.7, 0, .35, 33), ('irongreen', paint((.12, .20, .18), .2), 10.7, 0, .45, 33)]
W, H, SS = 2048, 2048, 2
def render(mat, mw, x0, z0, mh, pw, ph):
    bpy.ops.object.select_all(action='SELECT'); bpy.ops.object.delete(); ex = mw + .8
    me = bpy.data.meshes.new('p'); me.from_pydata([(x0, 0, z0), (x0 + ex, 0, z0), (x0 + ex, 0, z0 + mh), (x0, 0, z0 + mh)], [], [(0, 1, 2, 3)]); ob = bpy.data.objects.new('p', me); me.materials.append(mat); sc = bpy.context.scene; sc.collection.objects.link(ob)
    cam = bpy.data.cameras.new('c'); cam.type = 'ORTHO'; c = bpy.data.objects.new('c', cam); sc.collection.objects.link(c); c.location = (x0 + ex / 2, -5, z0 + mh / 2); c.rotation_euler = (math.pi / 2, 0, 0); sc.camera = c
    rx = round(pw * ex / mw) * SS; ry = ph * SS; cam.sensor_fit = 'HORIZONTAL'; cam.ortho_scale = ex; sc.render.pixel_aspect_x = 1; sc.render.pixel_aspect_y = 1; a = (mh / ry) / (ex / rx)
    if a >= 1: sc.render.pixel_aspect_y = a
    else: sc.render.pixel_aspect_x = 1 / a
    sc.render.engine = 'CYCLES'; sc.cycles.device = 'CPU'; sc.cycles.samples = 2; sc.cycles.use_denoising = False; sc.view_settings.view_transform = 'Standard'; sc.render.resolution_x = rx; sc.render.resolution_y = ry; sc.render.resolution_percentage = 100; sc.render.filepath = '/tmp/strip.png'; sc.render.image_settings.file_format = 'PNG'; bpy.ops.render.render(write_still=True)
    im = np.asarray(Image.open('/tmp/strip.png').convert('RGB').resize((rx // SS, ph), Image.LANCZOS)).astype(float); e = im.shape[1] - pw; f = np.linspace(0, 1, e)[None, :, None]; o = im[:, :pw].copy(); o[:, :e] = im[:, :e] * f + im[:, pw:pw + e] * (1 - f); return o
# pack: two strips a row
STRIPS.sort(key=lambda s: -s[4]); STRIPS.append(STRIPS.pop([s[0] for s in STRIPS].index('balfar'))); rows = [STRIPS[i:i + 2] for i in range(0, len(STRIPS), 2)]; gut = 6; tot = sum(max(s[4] for s in r) for r in rows); k = (H - gut * (len(rows) + 1)) / tot; img = np.zeros((H, W, 3)); js = {}; y = gut // 2
for r in rows:
    h = max(s[4] for s in r); ph0 = int(h * k)
    for c, (n, m, mw, v0, mh, lay) in enumerate(r):
        ph = max(8, int(mh * k)); pw = W // 2 - 8; x = c * W // 2 + 4
        if n == 'balfar':
            st = img[js['stone']['y']:js['stone']['y'] + js['stone']['ph'], js['stone']['x']:js['stone']['x'] + js['stone']['pw']]; b = np.asarray(Image.fromarray(st.astype(np.uint8)).resize((pw, ph))).astype(float); u = (np.arange(pw) / pw * mw / .2378) % 1; q = np.linspace(1, 0, ph)[:, None]; wdt = .17 + .16 * np.exp(-((q - .34) / .2) ** 2); on = np.clip((wdt - np.abs(u[None] - .5)) * 12, 0, 1)[..., None]; t = b * on + np.array([58, 56, 52]) * (1 - on)
        else: node_mat('s_' + n, m, lay); t = render(MATS['s_' + n][0], mw, 3.0 + c * 20 if n not in ('pile',) else 0.0, v0, mh, pw, ph)
        # Venetian brick is dull, plaster is bleached, and nothing is pure black (docs/style-guide.md)
        sat = {'brick': .72, 'brickworn': .72, 'vault': .7, 'ochre': .82, 'pink': .74, 'woodred': .8}.get(n, 1); lum = t @ np.array([.3, .55, .15]); t = lum[..., None] * (1 - sat) * np.array([1.03, .99, .95]) + t * sat; t += np.clip(1 - t.max(2, keepdims=True) / 64, 0, 1) * np.array([25, 30, 20])
        img[y:y + ph, x:x + pw] = t; img[y - 2:y, x:x + pw] = t[:1]; img[y + ph:y + ph + 3, x:x + pw] = t[-1:]; img[y - 2:y + ph + 3, x - 3:x] = img[y - 2:y + ph + 3, x:x + 1]; img[y - 2:y + ph + 3, x + pw:x + pw + 3] = img[y - 2:y + ph + 3, x + pw - 1:x + pw]
        js[n] = dict(x=x, y=y, pw=pw, ph=ph, w=mw, h=mh, v0=v0, layer=lay); print(n, x, y, pw, ph, flush=True)
    y += ph0 + gut
Image.fromarray(np.clip(img, 0, 255).astype(np.uint8)).save(OUTD + '/bridge_k_atlas.jpg', quality=90); json.dump(dict(size=[W, H], s=js), open(HERE0 + "/sheet.json", 'w'), indent=0)
