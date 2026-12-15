"""Objective zero-clipping audit (round 5).

Renders each visible garment x preset with covered-region skin painted solid
magenta and legitimately exposed skin cyan, garments green, from front/back/
both 3/4 views. A magenta pixel is a defect. Also renders the same scene with
skin removed: magenta-over-garment = skin in front of cloth (phase-through);
magenta-over-background = skin showing in a gap the garment should cover.
Both count; the split is reported.

Legit (cyan): head, neck_01/02, hands/fingers, arm skin beyond the sleeve hem
(measured per garment along the arm axis, 7 cm tolerance under the cuff for
vertex-colour interpolation fringe), collar skin (z>neck-0.05), ankle band
(calf z<0.30 / foot z>0.035, depth-hidden under pant hems), feet in open shoes.
Magenta: face-part chest, arm skin under the sleeve, thigh, calf above the
ankle band, toes/feet in closed shoes. Defect = pixel within 40/255 of solid
magenta (interpolation fringe at legit boundaries does not count).

usage: xvfb-run -a ~/workspace/tools/render-venv/bin/python -I clip_audit.py [preset ...]
       [--tops|--bottoms|--shoes] [--save DIR]
Exit code 1 if any defect pixel in the visible set.
"""
import sys, os, json, gc
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from look_preview import assemble_fixed
from solid_render import render_solid

PRESETS = ['mhp_bruce', 'mhp_celeste', 'mhp_walter', 'mhp_aoi', 'mhp_jorge', 'mhp_grace']
TOPS = ['fab_crewneck', 'fab_shirt_02', 'fab_hoodie',
        'fab_tshirt_3q', 'fab_tshirt_lngcuf', 'fab_street12']  # round 10: outfit shoulders too
BOTTOMS = ['fab_cargo', 'fab_jeans', 'fab_jeans_slim', 'fab_yoga_full',
           'fab_street12']  # outfit shorts piece, mixed with every top
SHOES = ['fab_boots', 'fab_flats', 'fab_flipflops', 'fab_hightop', 'fab_loafers',
         'fab_oxfords', 'fab_running', 'fab_sneakers_custom', 'fab_street12_shoes',
         'fab_techwear_shoes']
OPEN_SHOES = {'fab_flipflops', 'fab_flats'}
VIEWS = [('front', 0.0), ('back', np.pi), ('q3r', 0.7), ('q3l', -0.7)]
SIZE = 640
MAGENTA = np.array([255, 0, 255]); GREEN = np.array([0, 200, 0])


def sleeve_end(c, side):
    """Arm-axis parameter of the sleeve hem: skin beyond it is legitimately bare."""
    from look_preview import rest, arm_s
    jn = [n for n, _, _ in c['joints']]
    ua, la, ha = rest(c, 'upperarm' + side), rest(c, 'lowerarm' + side), rest(c, 'hand' + side)
    ends = []
    for p in c['parts']:
        if p['kind'] not in (7, 10):
            continue
        dom = p['v']['j'][np.arange(len(p['v'])), np.argmax(p['v']['w'], axis=1)]
        gj = np.array([jn[i] for i in dom])
        sel = np.isin(gj, ['upperarm' + side, 'lowerarm' + side])
        if sel.sum() > 10:
            s = arm_s(p['v']['p'][sel].astype(np.float64), ua, la, ha)[0]
            ends.append(np.percentile(s, 98))
    return (max(ends) if ends else 0.0), ua, la, ha


def paint(c, shoes):
    """Flat ID colours on a copy of the assembled character."""
    import copy
    from look_preview import rest
    c = copy.deepcopy(c)
    jnames = [n for n, _, _ in c['joints']]
    neck_z = rest(c, 'neck_01')[2]
    sleeves = {side: sleeve_end(c, side) for side in ('_l', '_r')}
    for p in c['parts']:
        n = len(p['v'])
        if p['kind'] in (7, 8, 9, 10):
            p['col'] = np.tile(np.array([0, 200, 0], np.float32) / 255, (n, 1))
        elif p['kind'] in (1, 2):
            dom = p['v']['j'][np.arange(n), np.argmax(p['v']['w'], axis=1)]
            jn = np.array([jnames[i] for i in dom])
            z = p['v']['p'][:, 2]
            legit = np.isin(jn, ['head', 'neck_01', 'neck_02']) \
                | np.array([any(t in j for t in ('hand', 'thumb', 'index', 'middle', 'ring', 'pinky')) for j in jn]) \
                | ((np.array([j.startswith('calf') for j in jn])) & (z < 0.30)) \
                | (np.isin(jn, ['spine_04', 'clavicle_l', 'clavicle_r']) & (z > neck_z - 0.02) & (np.abs(p['v']['p'][:, 0]) < 0.09))  # collar only: wider legit masked shoulder clipping (round 10)
            # arm skin beyond the sleeve hem is bare arm, not clipping
            for side, (send, ua, la, ha) in sleeves.items():
                sel = np.isin(jn, ['upperarm' + side, 'lowerarm' + side])
                if sel.any():
                    from look_preview import arm_s
                    s = arm_s(p['v']['p'][sel].astype(np.float64), ua, la, ha)[0]
                    idx = np.where(sel)[0]
                    bridge = 0.07 if send > 0.30 else 0.03
                    legit[idx[s > send - bridge]] = True  # skin inside cuff opening / wrist bridge; short-sleeve deltoid skin is NOT legit
            # leg skin below the bottom garment's hem is bare leg (shorts piece);
            # long pants hem near the ankle, so this changes nothing for them
            hems = [q['v']['p'][:, 2].min() for q in c['parts'] if q['kind'] == 8]
            if hems:
                # +5 cm: skin bridge inside the hem opening, like the cuff bridge
                legit |= np.array([any(t in j for t in ('thigh', 'calf')) for j in jn]) & (z < min(hems) + 0.05)
            # ankle/instep above a shoe opening is bare skin; toes (ball, low foot) are not
            legit |= np.array([j.startswith('foot') for j in jn]) & (z > 0.035)
            if shoes in OPEN_SHOES:
                legit |= np.array([any(t in j for t in ('foot', 'ball')) for j in jn])
            col = np.tile(np.array([255, 0, 255], np.float32) / 255, (n, 1))
            col[legit] = np.array([0, 255, 255], np.float32) / 255
            p['col'] = col
        else:  # teeth/eyes/hair: dark blue, never counted
            p['col'] = np.tile(np.array([0, 0, 160], np.float32) / 255, (n, 1))
    # drop hair so it cannot mask chest/shoulder clipping
    c['parts'] = [p for p in c['parts'] if p['kind'] != 6]
    return c


def audit_combo(preset, top, bottom, shoes, save=None):
    c = assemble_fixed(preset, top, bottom, shoes)
    full = paint(c, shoes)
    noskin = paint(c, shoes)
    noskin['parts'] = [p for p in noskin['parts'] if p['kind'] not in (1, 2)]
    out = {}
    for vname, yaw in VIEWS:
        a = np.asarray(render_solid(full, size=SIZE, yaw=yaw, flat=True)).astype(int)
        b = np.asarray(render_solid(noskin, size=SIZE, yaw=yaw, flat=True)).astype(int)
        mag = np.abs(a - MAGENTA).max(axis=2) < 40
        over_garment = mag & (np.abs(b - GREEN).max(axis=2) < 40)
        out[vname] = (int(mag.sum()), int(over_garment.sum()))
        if save and mag.sum():
            from PIL import Image
            os.makedirs(save, exist_ok=True)
            Image.fromarray(a.astype(np.uint8)).save(
                os.path.join(save, f'{preset}_{top}_{bottom}_{shoes}_{vname}.png'))
    return out


def combos(which):
    cs = []
    if which in ('all', 'tops', 'bottoms'):
        for t in TOPS:
            for b in BOTTOMS:
                cs.append((t, b, 'fab_boots'))
    if which in ('all', 'shoes'):
        for s in SHOES:
            if s != 'fab_boots':
                cs.append(('fab_crewneck', 'fab_jeans', s))
    return cs


if __name__ == '__main__':
    args = []
    skip = False
    for a in sys.argv[1:]:
        if skip:
            skip = False; continue
        if a == '--save':
            skip = True; continue
        if not a.startswith('--'):
            args.append(a)
    which = 'all'
    for f in ('tops', 'bottoms', 'shoes'):
        if '--' + f in sys.argv:
            which = f
    save = None
    if '--save' in sys.argv:
        save = sys.argv[sys.argv.index('--save') + 1]
    presets = args or PRESETS
    grand = {}
    worst = []
    for preset in presets:
        for top, bottom, shoes in combos(which):
            r = audit_combo(preset, top, bottom, shoes, save)
            tot = sum(v[0] for v in r.values())
            over = sum(v[1] for v in r.values())
            for g in (top, bottom, shoes):
                a = grand.setdefault(g, [0, 0]); a[0] += tot; a[1] += over
            flag = '  <-- DEFECT' if tot else ''
            print(f'{preset} {top} {bottom} {shoes}: magenta={tot} over_garment={over} '
                  + ' '.join(f'{k}={v[0]}' for k, v in r.items()) + flag, flush=True)
            if tot:
                worst.append((tot, preset, top, bottom, shoes))
            gc.collect()
    print('\n=== per-garment totals (magenta px, over-garment px) ===')
    for g, (tot, over) in sorted(grand.items(), key=lambda kv: -kv[1][0]):
        print(f'{g}: {tot} ({over})')
    print('TOTAL DEFECT PIXELS:', sum(v[0] for v in grand.values()) // 1)
    sys.exit(1 if worst else 0)
