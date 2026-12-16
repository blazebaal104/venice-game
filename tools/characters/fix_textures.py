"""Repair mask-composition colour failures in baked Fab garment textures.

Several packs composed diffuse from AO+mask+colour parameters and some mask
regions fell back to defaults: black pockets/side panels (shirt_03/05, cargo),
bright blue uppers (flats, running), pure-black shoes (loafers, oxfords),
two-tone grey/blue tees. Recolour those regions in the baked jpgs, preserving
luminance shading. Run ONCE on the original baked textures (not idempotent):

    python3 fix_textures.py
"""
import os
import numpy as np
from PIL import Image

TEX = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..',
                   'app', 'src', 'main', 'assets', 'characters', 'tex')


def load(name):
    return np.asarray(Image.open(os.path.join(TEX, name)).convert('RGB'), np.float64) / 255


def save(name, a):
    Image.fromarray((np.clip(a, 0, 1) * 255).astype(np.uint8)).save(
        os.path.join(TEX, name), quality=90)
    print(name)


def lum(a):
    return a @ np.array([0.299, 0.587, 0.114])


def sat(a):
    return a.max(2) - a.min(2)


# tees: unify torso/sleeves to one slate-blue, shading from luminance
for name in ('fab_crewneck_top.jpg', 'fab_tshirt_3q_top.jpg', 'fab_tshirt_lng_top.jpg',
             'fab_tshirt_lngcuf_top.jpg', 'fab_tshirt_pushcuf_top.jpg'):
    a = load(name)
    base = np.array([0.40, 0.48, 0.58])
    save(name, base * (0.38 + 1.55 * lum(a))[..., None])

# shirts: neutral-dark mask fallback (side panel + pocket blob) -> garment colour
for name, base in (('fab_shirt_03_top.jpg', np.array([0.60, 0.43, 0.26])),
                   ('fab_shirt_05_top.jpg', np.array([0.44, 0.54, 0.34]))):
    a = load(name)
    l, s = lum(a), sat(a)
    dark_neutral = (s < 0.16) & (l < 0.42)
    a[dark_neutral] = base * (0.42 + 1.5 * l[dark_neutral])[:, None]
    if '03' in name:  # stark white undershirt -> soft grey tee
        white = l > 0.78
        a[white] *= 0.76
    save(name, a)

# flats: bright cyan upper -> warm beige; dark blue sole -> brown
a = load('fab_flats_shoes.jpg')
l = lum(a)
blue = a[..., 2] > a[..., 0] + 0.12
a[blue] = np.array([0.72, 0.62, 0.52]) * (0.35 + 0.85 * l[blue])[:, None]
save('fab_flats_shoes.jpg', a)

# running: blue body -> slate, bright cyan accents -> warm red
a = load('fab_running_shoes.jpg')
l = lum(a)
bright = a[..., 2] > 0.65
blue = (a[..., 2] > a[..., 0] + 0.08) & ~bright
a[blue] = np.array([0.55, 0.58, 0.62]) * (0.35 + 1.1 * l[blue])[:, None]
a[bright] = np.array([0.82, 0.36, 0.22]) * (0.45 + 0.7 * l[bright])[:, None]
save('fab_running_shoes.jpg', a)

# pure-black shoes: flat leather brown (normal shading still gives form)
for name, base in (('fab_loafers_shoes.jpg', (0.40, 0.27, 0.17)),
                   ('fab_oxfords_shoes.jpg', (0.32, 0.22, 0.14))):
    a = load(name)
    a[:] = np.array(base) * (0.85 + 0.3 * lum(a))[..., None]
    save(name, a)

# near-black grey shoes: lift so detail reads instead of a black blob
for name in ('fab_sneakers_custom_shoes.jpg', 'fab_street12_shoes_shoes.jpg'):
    a = load(name)
    save(name, 0.10 + 0.78 * np.power(a, 0.62))
for name in ('fab_hightop_shoes.jpg', 'fab_techwear_shoes_shoes.jpg'):
    a = load(name)
    save(name, 0.05 + 0.88 * np.power(a, 0.8))

# cargo: black pocket patches -> dark grey
a = load('fab_cargo_bottom.jpg')
l = lum(a)
black = l < 0.13
a[black] = 0.30 + 0.5 * l[black][:, None]
save('fab_cargo_bottom.jpg', a)

# round 7: cargo pocket patches still read as dark blobs on light-grey legs;
# lift everything well below the flat 0.49 base grey toward it
a = load('fab_cargo_bottom.jpg')
l = lum(a)
dark = l < 0.38
a[dark] = (0.40 + 0.25 * l[dark])[:, None]
save('fab_cargo_bottom.jpg', a)

# r13: the three s_curly moustaches (Isaiah/Kelvin/Omari) are near-invisible
# even on their donors — strand alpha tops out ~0.64 with only ~8% of texels
# over the blend cut, vs ~35% for the m_curly styles. Boost alpha so the
# style reads when selected; RGB untouched. (Applied r13; not idempotent.)
for name in ('mhp_isaiah_mustache_s_curly.png', 'mhp_kelvin_mustache_s_curly.png',
             'mhp_omari_mustache_s_curly.png'):
    im = np.asarray(Image.open(os.path.join(TEX, name)).convert('RGBA'), np.float64)
    im[:, :, 3] = np.clip(im[:, :, 3] * 2.4, 0, 255)
    Image.fromarray(im.astype(np.uint8)).save(os.path.join(TEX, name))
    print(name)
