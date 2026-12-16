"""r14 full wardrobe sheets: every visible garment x 6 presets, front/back/
three-quarter, plus zoom crops (neck/shoulders, waist/crotch, cuffs,
ankles/toes). Solid renders, labelled tiles. Inspect every tile yourself.

usage: xvfb-run -a ~/workspace/tools/render-venv/bin/python -I make_sheets_r14.py r14-after
"""
import sys, os, math
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from look_preview import assemble_fixed, rest
from solid_render import render_solid
from make_sheets import VISIBLE, combo
from PIL import Image, ImageDraw

OUT = os.path.expanduser('~/workspace/your_files/wardrobe-fix')
PRESETS = ['mhp_bruce', 'mhp_celeste', 'mhp_walter', 'mhp_jorge', 'mhp_grace', 'mhp_aoi']
VIEWS = [('front', 0.0), ('back', math.pi), ('q3r', 0.7)]


def grid(shots, name, cols=5, tile=420):
    """shots: list of (label, image)"""
    lab = 22
    rows = (len(shots) + cols - 1) // cols
    img = Image.new('RGB', (cols * tile, rows * (tile + lab)), (18, 20, 24))
    d = ImageDraw.Draw(img)
    for i, (label, im) in enumerate(shots):
        x, y = (i % cols) * tile, (i // cols) * (tile + lab)
        d.text((x + 6, y + 5), label, fill=(255, 210, 60))
        img.paste(im.resize((tile, tile)).convert('RGB'), (x, y + lab))
    img.save(os.path.join(OUT, name))
    print(name, flush=True)


def sheets(tag):
    for preset in PRESETS:
        per_view = {v: [] for v, _ in VIEWS}
        for gid, label, slot in VISIBLE:
            c = assemble_fixed(preset, **combo(gid, slot))
            for vname, yaw in VIEWS:
                im = render_solid(c, size=420, yaw=yaw)
                per_view[vname].append(('%s [%s] %s' % (label, slot, vname), im))
            print(preset, gid, flush=True)
        short = preset.replace('mhp_', '')
        for vname, _ in VIEWS:
            grid(per_view[vname], 'sheet-%s-%s-%s.png' % (short, vname, tag))


def zooms(tag):
    # neck/shoulders: every top x preset, front+back
    shots = []
    for preset in PRESETS:
        for gid in ('fab_crewneck', 'fab_tshirt_3q', 'fab_tshirt_lngcuf',
                    'fab_hoodie', 'fab_shirt_02', 'fab_street12'):
            c = assemble_fixed(preset, top=gid, bottom='fab_jeans', shoes='fab_boots')
            neck = rest(c, 'neck_01')
            focus = (-0.32, neck[2] - 0.36, 0.32, neck[2] + 0.28)
            for vname, yaw in (('front', 0.0), ('back', math.pi)):
                shots.append(('%s %s %s' % (preset, gid, vname),
                              render_solid(c, size=460, yaw=yaw, focus=focus)))
        print('neck', preset, flush=True)
    grid(shots, 'zoom-neck-shoulder-%s.png' % tag, cols=4, tile=460)
    # waist/crotch: every top x bottom mix on 3 builds + street12 shorts
    shots = []
    for preset in ('mhp_bruce', 'mhp_celeste', 'mhp_grace', 'mhp_jorge'):
        for top in ('fab_crewneck', 'fab_hoodie', 'fab_shirt_02', 'fab_street12'):
            for bottom in ('fab_jeans', 'fab_cargo', 'fab_yoga_full', 'fab_street12'):
                c = assemble_fixed(preset, top=top, bottom=bottom, shoes='fab_boots')
                pel = rest(c, 'pelvis')
                focus = (-0.32, pel[2] - 0.42, 0.32, pel[2] + 0.22)
                shots.append(('%s %s+%s' % (preset, top, bottom),
                              render_solid(c, size=460, focus=focus)))
        print('waist', preset, flush=True)
    grid(shots, 'zoom-waist-crotch-%s.png' % tag, cols=4, tile=460)
    # cuffs/wrists: long sleeves x preset front+q3
    shots = []
    for preset in PRESETS:
        for gid in ('fab_tshirt_lngcuf', 'fab_hoodie', 'fab_street12', 'fab_tshirt_3q'):
            c = assemble_fixed(preset, top=gid, bottom='fab_jeans', shoes='fab_boots')
            pel = rest(c, 'pelvis')
            focus = (-0.42, pel[2] - 0.30, 0.42, pel[2] + 0.54)
            shots.append(('%s %s' % (preset, gid),
                          render_solid(c, size=460, yaw=0.5, focus=focus)))
        print('cuff', preset, flush=True)
    grid(shots, 'zoom-elbow-cuff-%s.png' % tag, cols=4, tile=460)
    # ankles/toes: bottoms x shoes on all presets (front) + q3 for boots/flipflops
    shots = []
    combos = [('fab_jeans', 'fab_boots'), ('fab_yoga_full', 'fab_flats'),
              ('fab_cargo', 'fab_hightop'), ('fab_street12', 'fab_flipflops'),
              ('fab_jeans_slim', 'fab_running'), ('fab_yoga_full', 'fab_boots')]
    for preset in PRESETS:
        for bottom, shoes in combos:
            c = assemble_fixed(preset, top='fab_crewneck', bottom=bottom, shoes=shoes)
            focus = (-0.28, -0.02, 0.28, 0.54)
            shots.append(('%s %s+%s' % (preset, bottom, shoes),
                          render_solid(c, size=460, focus=focus)))
            if shoes in ('fab_boots', 'fab_flipflops'):
                shots.append(('%s %s+%s q3' % (preset, bottom, shoes),
                              render_solid(c, size=460, yaw=0.7, focus=focus)))
        print('ankle', preset, flush=True)
    grid(shots, 'zoom-ankle-%s.png' % tag, cols=4, tile=460)


if __name__ == '__main__':
    tag = sys.argv[1] if len(sys.argv) > 1 else 'r14-after'
    os.makedirs(OUT, exist_ok=True)
    if len(sys.argv) > 2 and sys.argv[2] == 'zooms':
        zooms(tag)
    elif len(sys.argv) > 2 and sys.argv[2] == 'sheets':
        sheets(tag)
    else:
        sheets(tag)
        zooms(tag)
