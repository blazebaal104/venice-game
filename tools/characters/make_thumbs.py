"""Wardrobe thumbnails for the character creator picture grid.

Renders every selectable item with look_preview's fitted assembly (the same fit
the game now uses) as SOLID shaded triangles (solid_render, offscreen GL), cropped
to the slot, as 320px webp in assets/characters/thumbs/. The old point-splat
thumbnails looked like models made of dots. Filenames match ui/CharacterPage.kt's
mapping. Preset portraits already exist (they are not regenerated here).

usage: xvfb-run -a ~/workspace/tools/render-venv/bin/python -I make_thumbs.py [subset ...]
subsets: garments (all 48), visible (only garments the picker offers), hair,
beard (beard+moustache), styles. No subset = everything. Regenerate after any
fitting change, or the tiles stop matching what tapping applies; LogicTests
checks every tile has a picture and no grid repeats one.
(see solid_render.py for the venv setup)
"""
import sys, os, re, math
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from look_preview import assemble_fixed, ROOT
from solid_render import render_solid as render
from PIL import Image

OUT = os.path.join(ROOT, 'thumbs')
FEMALE = ('crop', 'yoga', 'flats', 'casual_f')
FOCUS = {  # x0, z0, x1, z1 in metres
    'top': (-0.42, 0.72, 0.42, 1.62),
    'bottom': (-0.34, -0.02, 0.34, 1.12),
    'shoes': (-0.30, -0.04, 0.30, 0.42),
    'outfit': (-0.45, -0.02, 0.45, 1.72),
    'head': (-0.30, 1.28, 0.30, 1.88),
}


def save(name, c, focus):
    tmp = os.path.join(OUT, name + '.png')
    render(c, tmp, size=840, focus=FOCUS[focus] if isinstance(focus, str) else focus)
    im = Image.open(tmp).convert('RGB')
    im.thumbnail((320, 320), Image.LANCZOS)
    im.save(os.path.join(OUT, name + '.webp'), quality=82)
    os.remove(tmp)
    print(name, flush=True)


def shot(name, preset, focus, **kw):
    save(name, assemble_fixed(preset, **kw), focus)


def face_z(donor):
    from chr_preview import read
    base = read(os.path.join(ROOT, donor + '.chr'))
    face = next(p for p in base['parts'] if p['kind'] == 1)['v']['p'].astype(float)
    return face[:, 2].min(), face[:, 2].max()


def garments(look, visible_only):
    # hidden garments keep their (stale) thumbs: they have no tile, and if one is
    # re-enabled its thumb must be regenerated then ('garments' subset does all)
    for gid, slot, hidden in re.findall(
            r'Garment\("([^"]+)", "[^"]+", "([^"]+)", "[^"]+"(, hidden = true)?\)', look):
        if visible_only and hidden:
            continue
        preset = 'mhp_celeste' if any(k in gid for k in FEMALE) else 'mhp_walter'
        if slot == 'top':
            kw = dict(top=gid, bottom='fab_jeans')
        elif slot == 'bottom':
            kw = dict(top='fab_crewneck', bottom=gid)
        elif slot == 'shoes':
            kw = dict(top='fab_crewneck', bottom='fab_jeans', shoes=gid)
        else:
            kw = dict(top=gid, bottom=gid)  # the whole outfit, both pieces
        shot(gid, preset, slot, **kw)


def hair(look):
    # tight head crop from the donor's face bbox: the old fixed crop included the
    # whole torso, so the hairstyle itself was small in its own tile
    for donor, tex in re.findall(r'HairPart\("([^"]+)", "([^"]+)"', look):
        if '_hair_' in tex:
            zlo, zhi = face_z(donor)
            shot('hair_%s' % tex[:-4], donor, (-0.185, zlo - 0.03, 0.185, zhi + 0.13))


def beard(look):
    # beard / moustache (r13): tight lower-face crop on the donor with the OTHER
    # facial role removed — the old whole-torso head crop made the style itself
    # a few pixels in its own tile, and the donor's own moustache/beard showed
    # in the beard/moustache tile, so tiles didn't match what tapping applies
    for kind, other in (('beard', 'mustache'), ('mustache', 'beard')):
        for donor, tex in re.findall(r'HairPart\("([^"]+)", "([^"]+)"', look):
            if ('_%s_' % kind) in tex or (kind == 'beard' and '_goatee_' in tex):
                zlo, zhi = face_z(donor)
                focus = (-0.19, zlo - 0.06, 0.19, zlo + (zhi - zlo) * 0.72)
                shot('%s_%s' % (kind, tex[:-4]), donor, focus,
                     hair=[(None, None, other)])


def skirt_shot():
    """style_bottom_4 (Gonna): the game generates the skirt geometry
    (Characters.makeSkirt), so the tile renders that same generated skirt —
    it used to show the casual_f outfit's trousers, a picture of pants
    labelled skirt. Mirrors makeSkirt's rings/weights."""
    import numpy as np
    c = assemble_fixed('mhp_celeste', top='fab_crewneck')
    c['parts'] = [p for p in c['parts'] if p['kind'] != 8]  # own bottom off
    joints = {nm: i for i, (nm, par, m) in enumerate(c['joints'])}
    rest = {nm: m[:3, 3] for nm, par, m in c['joints']}
    pelvis, thigh_l, thigh_r = joints['pelvis'], joints['thigh_l'], joints['thigh_r']
    p = rest['pelvis']; hip_x = abs(rest['thigh_l'][0])
    height = c['bbox'][5]
    rings, seg = 5, 24
    verts, idx = [], []
    for ri in range(rings):
        v = ri / (rings - 1)
        z = p[2] + 0.07 - v * 0.4 * min(1.15, max(0.85, height / 1.75))
        rx = hip_x + 0.085 + v * 0.1; ry = 0.135 + v * 0.085
        for ai in range(seg):
            a = ai / seg * 2 * math.pi
            side = math.cos(a)
            w_thigh = round(v * v * 190)
            w_l = round(w_thigh * max(0.0, side)); w_r = round(w_thigh * max(0.0, -side))
            verts.append((math.cos(a) * rx, p[1] + math.sin(a) * ry, z,
                          math.cos(a), math.sin(a), 0.25, ai / seg, v,
                          pelvis, thigh_l, thigh_r, pelvis,
                          255 - w_l - w_r, w_l, w_r, 0))
    for ri in range(rings - 1):
        for ai in range(seg):
            a0 = ri * seg + ai; a1 = ri * seg + (ai + 1) % seg
            b0 = (ri + 1) * seg + ai; b1 = (ri + 1) * seg + (ai + 1) % seg
            idx += [a0, b0, b1, a0, b1, a1]
    v = np.zeros(len(verts), dtype=[('p', '<f4', 3), ('n', 'i1', 4),
                                    ('uv', '<f4', 2), ('j', 'u1', 4), ('w', 'u1', 4)])
    for i, (x, y, z, nx, ny, nz, u, vv, j0, j1, j2, j3, w0, w1, w2, w3) in enumerate(verts):
        l = max(1e-6, math.sqrt(nx * nx + ny * ny + nz * nz))
        v[i] = ((x, y, z), (round(nx / l * 127), round(ny / l * 127), round(nz / l * 127), 0),
                (u, vv), (j0, j1, j2, j3), (w0, w1, w2, w3))
    c['parts'].append(dict(kind=8, flags=8, tex='fabric.jpg', tex2='',
                           params=(0.55,) * 8, v=v, idx=np.array(idx, dtype=np.int64)))
    save('style_bottom_4', c, 'bottom')


def styles():
    # Procedural styles are shader cuts on the preset's own clothes, which this
    # renderer does not implement, so each tile shows a representative garment
    # of that type. Representatives are HIDDEN garments (or a different pairing)
    # wherever possible: reusing a visible garment made the STILE tile a pixel-
    # identical copy of that garment's tile in the same grid (r14 audit), and
    # Maniche lunghe/Felpa even shared one picture with each other.
    for i, (preset, gid) in enumerate([
            ('mhp_walter', 'fab_crew_tee'),       # Maglietta
            ('mhp_celeste', 'fab_tank_khaos'),    # Canotta (on Walter it read as a vest)
            ('mhp_walter', 'fab_tshirt_tk_lngcuf'),  # Maniche lunghe
            ('mhp_walter', 'fab_sweater'),        # Felpa
            ('mhp_walter', 'fab_techwear'),       # Giacca aperta (outfit top piece)
            ('mhp_walter', 'fab_shirt_03')]):     # Camicia
        shot('style_top_%d' % i, preset, 'top', top=gid, bottom='fab_jeans')
    for i, (preset, gid) in enumerate([
            ('mhp_walter', 'fab_shorts'),         # Pantaloncini
            ('mhp_walter', 'fab_arcj_shorts'),    # Bermuda
            ('mhp_walter', 'fab_jeans_mcf')]):    # Pantaloni lunghi
        shot('style_bottom_%d' % i, preset, 'bottom', top='fab_crewneck', bottom=gid)
    # Leggings: yoga_akn reads as shorts; the full leggings with a different top
    # strip, so the tile is not a copy of the yoga_full garment tile
    shot('style_bottom_3', 'mhp_celeste', 'bottom', top='fab_hoodie', bottom='fab_yoga_full')
    skirt_shot()                                  # Gonna (generated, see above)
    # shoes: different legs under the representative shoe, so the tile is not a
    # copy of that shoe's own garment tile
    shot('style_shoes_0', 'mhp_walter', 'shoes', top='fab_crewneck',
         bottom='fab_shorts', shoes='fab_sneakers_casual')   # Sneakers
    shot('style_shoes_1', 'mhp_celeste', 'shoes', top='fab_crewneck',
         bottom='fab_yoga_full', shoes='fab_flats')          # Scarpe eleganti
    shot('style_shoes_2', 'mhp_walter', 'shoes', top='fab_crewneck',
         bottom='fab_shorts', shoes='fab_boots')             # Stivali
    shot('style_shoes_3', 'mhp_walter', 'shoes', top='fab_crewneck',
         bottom='fab_shorts', shoes='fab_flipflops')         # Sandali
    shot('style_shoes_4', 'mhp_walter', 'shoes', top='fab_crewneck',
         bottom='fab_shorts')                                # Nessuna (bare feet)


def main():
    os.makedirs(OUT, exist_ok=True)
    look = open(os.path.join(ROOT, '..', '..', 'java', 'com', 'blazebaal', 'venice',
                             'core', 'Look.kt')).read()
    subsets = sys.argv[1:] or ['garments', 'hair', 'beard', 'styles']
    for s in subsets:
        if s == 'garments':
            garments(look, visible_only=False)
        elif s == 'visible':
            garments(look, visible_only=True)
        elif s == 'hair':
            hair(look)
        elif s == 'beard':
            beard(look)
        elif s == 'styles':
            styles()
        else:
            raise SystemExit('unknown subset %r (garments|visible|hair|beard|styles)' % s)


if __name__ == '__main__':
    main()
