"""Wardrobe preview sheets + zoom crops for Bhoom's approval (solid renders).

Every visible garment full-body on one preset, labelled in Italian, plus zoom
crops of the areas previous rounds got wrong (waist/hem, collar, cuffs, cargo).
Inspect every tile before sending — Bhoom explicitly demanded self-checking.

usage: xvfb-run -a ~/workspace/tools/render-venv/bin/python -I make_sheets.py r7 [preset ...]
"""
import sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from look_preview import assemble_fixed
from solid_render import render_solid
from PIL import Image, ImageDraw

OUT = os.path.expanduser('~/workspace/your_files/wardrobe-fix')
# (garment, label, slot) — visible set, keep in sync with core/Look.kt hidden flags
VISIBLE = [
    ('fab_crewneck', 'Maglietta girocollo', 'top'),
    ('fab_shirt_02', 'Camicia 02', 'top'),
    ('fab_tshirt_3q', 'Maglietta 3/4', 'top'),
    ('fab_tshirt_lngcuf', 'Maglietta maniche lunghe', 'top'),
    ('fab_hoodie', 'Felpa con cappuccio', 'top'),
    ('fab_street12', 'Streetwear 12', 'outfit'),
    ('fab_yoga_full', 'Leggings yoga', 'bottom'),
    ('fab_cargo', 'Pantaloni cargo', 'bottom'),
    ('fab_jeans', 'Jeans', 'bottom'),
    ('fab_jeans_slim', 'Jeans slim', 'bottom'),
    ('fab_boots', 'Stivali', 'shoes'),
    ('fab_flats', 'Ballerine', 'shoes'),
    ('fab_flipflops', 'Infradito', 'shoes'),
    ('fab_hightop', 'Sneakers alte', 'shoes'),
    ('fab_loafers', 'Mocassini', 'shoes'),
    ('fab_oxfords', 'Scarpe Oxford', 'shoes'),
    ('fab_running', 'Scarpe da corsa', 'shoes'),
    ('fab_sneakers_custom', 'Sneakers custom', 'shoes'),
    ('fab_street12_shoes', 'Scarpe streetwear', 'shoes'),
    ('fab_techwear_shoes', 'Scarpe techwear', 'shoes'),
]


def combo(gid, slot):
    if slot == 'outfit':
        return dict(top=gid, shoes='fab_boots')
    if slot == 'top':
        return dict(top=gid, bottom='fab_jeans', shoes='fab_boots')
    if slot == 'bottom':
        return dict(top='fab_crewneck', bottom=gid, shoes='fab_boots')
    return dict(top='fab_crewneck', bottom='fab_jeans', shoes=gid)


def sheet(preset, tag):
    cols, tile, lab = 5, 420, 22
    rows = (len(VISIBLE) + cols - 1) // cols
    img = Image.new('RGB', (cols * tile, rows * (tile + lab)), (18, 20, 24))
    d = ImageDraw.Draw(img)
    for i, (gid, label, slot) in enumerate(VISIBLE):
        c = assemble_fixed(preset, **combo(gid, slot))
        tmp = '/tmp/sheet_tile.png'
        render_solid(c, tmp, size=tile)
        x, y = (i % cols) * tile, (i // cols) * (tile + lab)
        d.text((x + 6, y + 5), '%s [%s]' % (label, slot), fill=(255, 210, 60))
        img.paste(Image.open(tmp).convert('RGB'), (x, y + lab))
        print(preset, gid)
    name = 'sheet-%s-%s.png' % (preset.replace('mhp_', ''), tag)
    img.save(os.path.join(OUT, name))
    print(name)


def zoom(tag):
    # (label, preset, combo, focus x0,z0,x1,z1)
    shots = [
        ('Celeste crewneck+jeans waist', 'mhp_celeste', dict(top='fab_crewneck', bottom='fab_jeans', shoes='fab_boots'), (-0.30, 0.78, 0.30, 1.18)),
        ('Celeste crewneck+cargo waist', 'mhp_celeste', dict(top='fab_crewneck', bottom='fab_cargo', shoes='fab_boots'), (-0.30, 0.78, 0.30, 1.18)),
        ('Walter crewneck+jeans waist', 'mhp_walter', dict(top='fab_crewneck', bottom='fab_jeans', shoes='fab_boots'), (-0.30, 0.76, 0.30, 1.16)),
        ('Bruce shirt02 waist', 'mhp_bruce', dict(top='fab_shirt_02', bottom='fab_jeans', shoes='fab_boots'), (-0.34, 0.82, 0.34, 1.26)),
        ('Celeste crewneck collar/sleeve', 'mhp_celeste', dict(top='fab_crewneck', bottom='fab_jeans', shoes='fab_boots'), (-0.34, 1.18, 0.34, 1.66)),
        ('Walter lngcuf cuff/waist', 'mhp_walter', dict(top='fab_tshirt_lngcuf', bottom='fab_jeans', shoes='fab_boots'), (-0.34, 0.72, 0.34, 1.20)),
        ('Celeste cargo legs/pocket', 'mhp_celeste', dict(top='fab_crewneck', bottom='fab_cargo', shoes='fab_boots'), (-0.30, 0.42, 0.30, 0.98)),
        ('Jorge crewneck+jeans waist', 'mhp_jorge', dict(top='fab_crewneck', bottom='fab_jeans', shoes='fab_boots'), (-0.34, 0.80, 0.34, 1.24)),
    ]
    cols, tile, lab = 4, 520, 22
    rows = (len(shots) + cols - 1) // cols
    img = Image.new('RGB', (cols * tile, rows * (tile + lab)), (18, 20, 24))
    d = ImageDraw.Draw(img)
    for i, (label, preset, kw, focus) in enumerate(shots):
        c = assemble_fixed(preset, **kw)
        tmp = '/tmp/zoom_tile.png'
        render_solid(c, tmp, size=tile, focus=focus)
        x, y = (i % cols) * tile, (i // cols) * (tile + lab)
        d.text((x + 6, y + 5), label, fill=(255, 210, 60))
        img.paste(Image.open(tmp).convert('RGB'), (x, y + lab))
        print(label)
    name = 'zoom-%s.png' % tag
    img.save(os.path.join(OUT, name))
    print(name)


if __name__ == '__main__':
    tag = sys.argv[1] if len(sys.argv) > 1 else 'r7'
    presets = sys.argv[2:] or ['mhp_celeste', 'mhp_walter', 'mhp_bruce',
                                'mhp_aoi', 'mhp_jorge', 'mhp_grace']
    os.makedirs(OUT, exist_ok=True)
    for p in presets:
        sheet(p, tag)
    zoom(tag)
