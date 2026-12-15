"""Wardrobe thumbnails for the character creator picture grid.

Renders every selectable item with look_preview's fitted assembly (the same fit
the game now uses) as SOLID shaded triangles (solid_render, offscreen GL), cropped
to the slot, as 320px webp in assets/characters/thumbs/. The old point-splat
thumbnails looked like models made of dots. Filenames match ui/CharacterPage.kt's
mapping. Preset portraits already exist.

usage: xvfb-run -a ~/workspace/tools/render-venv/bin/python make_thumbs.py
(see solid_render.py for the venv setup)
"""
import sys, os, re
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


def shot(name, preset, focus, **kw):
    c = assemble_fixed(preset, **kw)
    tmp = os.path.join(OUT, name + '.png')
    render(c, tmp, size=840, focus=FOCUS[focus] if isinstance(focus, str) else focus)
    im = Image.open(tmp).convert('RGB')
    im.thumbnail((320, 320), Image.LANCZOS)
    im.save(os.path.join(OUT, name + '.webp'), quality=82)
    os.remove(tmp)
    print(name)


def main():
    os.makedirs(OUT, exist_ok=True)
    look = open(os.path.join(ROOT, '..', '..', 'java', 'com', 'blazebaal', 'venice',
                             'core', 'Look.kt')).read()
    garments = re.findall(r'Garment\("([^"]+)", "[^"]+", "([^"]+)"', look)
    for gid, slot in garments:
        preset = 'mhp_celeste' if any(k in gid for k in FEMALE) else 'mhp_walter'
        kw = {}
        if slot == 'top':
            kw = dict(top=gid, bottom='fab_jeans')
        elif slot == 'bottom':
            kw = dict(top='fab_crewneck', bottom=gid)
        elif slot == 'shoes':
            kw = dict(top='fab_crewneck', bottom='fab_jeans', shoes=gid)
        else:
            kw = dict(top=gid)
        shot(gid, preset, slot, **kw)
    # hair: the donor preset wearing its own part, head crop
    for donor, tex in re.findall(r'HairPart\("([^"]+)", "([^"]+)"', look):
        if '_hair_' in tex:
            shot('hair_%s' % tex[:-4], donor, 'head')
    # beard / moustache (r13): tight lower-face crop on the donor with the OTHER
    # facial role removed — the old whole-torso head crop made the style itself
    # a few pixels in its own tile, and the donor's own moustache/beard showed
    # in the beard/moustache tile, so tiles didn't match what tapping applies
    from chr_preview import read
    import numpy as np
    for kind, other in (('beard', 'mustache'), ('mustache', 'beard')):
        for donor, tex in re.findall(r'HairPart\("([^"]+)", "([^"]+)"', look):
            if ('_%s_' % kind) in tex or (kind == 'beard' and '_goatee_' in tex):
                base = read(os.path.join(ROOT, donor + '.chr'))
                face = next(p for p in base['parts'] if p['kind'] == 1)['v']['p'].astype(float)
                zlo, zhi = face[:, 2].min(), face[:, 2].max()
                focus = (-0.19, zlo - 0.06, 0.19, zlo + (zhi - zlo) * 0.72)
                shot('%s_%s' % (kind, tex[:-4]), donor, focus,
                     hair=[(None, None, other)])
    # procedural styles: a representative real garment of that type
    for i, gid in enumerate(['fab_crewneck', 'fab_tank_khaos', 'fab_tshirt_lngcuf',
                             'fab_tshirt_lngcuf', 'fab_shirt_02', 'fab_shirt_03']):
        shot('style_top_%d' % i, 'mhp_walter', 'top', top=gid, bottom='fab_jeans')
    for i, gid in enumerate(['fab_shorts', 'fab_arcj_shorts', 'fab_jeans',
                             'fab_yoga_full', 'fab_casual_f']):
        if i == 4:
            shot('style_bottom_4', 'mhp_celeste', 'bottom', top='fab_casual_f')
        else:
            shot('style_bottom_%d' % i, 'mhp_walter', 'bottom', top='fab_crewneck', bottom=gid)
    for i, gid in enumerate(['fab_sneakers_casual', 'fab_oxfords', 'fab_boots', 'fab_flipflops']):
        shot('style_shoes_%d' % i, 'mhp_walter', 'shoes',
             top='fab_crewneck', bottom='fab_jeans', shoes=gid)
    shot('style_shoes_4', 'mhp_walter', 'shoes', top='fab_crewneck', bottom='fab_jeans')


if __name__ == '__main__':
    main()
