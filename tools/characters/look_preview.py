"""Assemble a preset + wardrobe garments exactly like ChrData.loadLook does (same scaling),
then render a shaded, textured, z-buffered front view. This is the fit-check tool: if skin
phases through a garment here, it does on the phone too.

usage: python3 -I look_preview.py OUT.png preset=mhp_bruce top=fab_hoodie bottom=fab_jeans shoes=fab_boots [build=0.5] [yaw=0.6] [size=700]
Garment ids are wardrobe .chr stems. top/bottom may also be an outfit garment.
"""
import sys, os, copy
import numpy as np
from PIL import Image
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from chr_preview import read, posed

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..',
                    'app', 'src', 'main', 'assets', 'characters')
TOP, BOTTOM, SHOES, OUTFIT, SKIN_BODY = 7, 8, 9, 10, 2


def rest(c, name):
    for nm, par, m in c['joints']:
        if nm == name:
            return m[:3, 3]
    return None


def assemble(preset, top=None, bottom=None, shoes=None):
    c = read(os.path.join(ROOT, preset + '.chr'))
    c = copy.deepcopy(c)
    head = rest(c, 'head')
    outfit = False
    donors = []
    for gid, slot_joint in ((top, 'upperarm_l'), (bottom, 'thigh_l'), (shoes, 'upperarm_l')):
        if not gid:
            continue
        d = read(os.path.join(ROOT, 'wardrobe', gid + '.chr'))
        kinds = {p['kind'] for p in d['parts']}
        if OUTFIT in kinds:
            outfit = True
        donors.append((gid, d, slot_joint))
    if top or outfit:
        c['parts'] = [p for p in c['parts'] if p['kind'] != TOP]
    if bottom or outfit:
        c['parts'] = [p for p in c['parts'] if p['kind'] != BOTTOM]
    for gid, d, slot_joint in donors:
        a, b = rest(c, slot_joint), rest(d, slot_joint)
        sx = float(np.clip(abs(a[0]) / abs(b[0]), 0.8, 1.25)) if a is not None and b is not None and abs(b[0]) > 0.03 else 1.0
        dh = rest(d, 'head')
        sz = float(np.clip(head[2] / dh[2], 0.8, 1.25)) if dh is not None and dh[2] > 0.5 else 1.0
        for p in d['parts']:
            if p['kind'] not in (TOP, BOTTOM, SHOES, OUTFIT):
                continue
            p = copy.deepcopy(p)
            p['v']['p'] = p['v']['p'] * np.array([sx, sx, sz], np.float32)
            p['garment'] = gid
            c['parts'].append(p)
    return c


def arm_s(pos, ua, la, ha):
    """Arc-length parameter along the PIECEWISE arm axis ua->la->ha (round 8).

    The rest arm is bent: the elbow sits ~8 cm off the ua->ha chord (Walter:
    la deviates +0.08 in y from the chord). Every sleeve operation that used
    the chord — ring centring, cuff extension, axis weights, skin hiding —
    dragged cuffs medially/forward off the forearm, so in pose the forearm
    skin emerged BESIDE the cuff and hands read as detached (Bhoom, r7 zoom).
    Returns (s, closest_point_on_axis, tangent) per vertex."""
    pos = np.atleast_2d(np.asarray(pos, np.float64))
    ua, la, ha = (np.asarray(v, np.float64) for v in (ua, la, ha))
    d1, d2 = la - ua, ha - la
    l1, l2 = np.linalg.norm(d1), np.linalg.norm(d2)
    t1 = np.clip((pos - ua) @ d1 / (l1 * l1), 0, 1)
    t2 = np.clip((pos - la) @ d2 / (l2 * l2), 0, 1)
    c1, c2 = ua + np.outer(t1, d1), la + np.outer(t2, d2)
    use2 = np.linalg.norm(pos - c2, axis=1) < np.linalg.norm(pos - c1, axis=1)
    s = np.where(use2, l1 + t2 * l2, t1 * l1)
    closest = np.where(use2[:, None], c2, c1)
    tangent = np.where(use2[:, None], d2 / l2, d1 / l1)
    return s, closest, tangent


def arm_point(s, ua, la, ha):
    """Point + tangent on the piecewise arm axis at arc length s."""
    ua, la, ha = (np.asarray(v, np.float64) for v in (ua, la, ha))
    d1, d2 = la - ua, ha - la
    l1, l2 = np.linalg.norm(d1), np.linalg.norm(d2)
    if s <= l1:
        return ua + d1 * (s / l1), d1 / l1
    return la + d2 * ((s - l1) / l2), d2 / l2


def region_of(jname):
    # fingers included (round 6): without them finger verts fell into 'torso' and
    # waistband/chest conform pulled toward the hands
    if jname.endswith('_l') and any(k in jname for k in ('arm','clavicle','hand','thumb','index','middle','ring','pinky')): return 'arm_l'
    if jname.endswith('_r') and any(k in jname for k in ('arm','clavicle','hand','thumb','index','middle','ring','pinky')): return 'arm_r'
    if jname.endswith('_l') and any(k in jname for k in ('thigh','calf','foot','ball')): return 'leg_l'
    if jname.endswith('_r') and any(k in jname for k in ('thigh','calf','foot','ball')): return 'leg_r'
    return 'torso'

def assemble_fixed(preset, top=None, bottom=None, shoes=None):
    """Anchored fit + conform-to-body clearance + covered-skin hiding (mirrors the Kotlin fix)."""
    from scipy.spatial import cKDTree
    c = read(os.path.join(ROOT, preset + '.chr')); c = copy.deepcopy(c)
    pelvis = rest(c, 'pelvis'); neck = rest(c, 'neck_01')
    donors = []
    # piece by piece: each slot takes only its own kind from the donor, so an
    # outfit garment (separate TOP+BOTTOM parts) mixes freely with other slots
    for gid, only in ((top, TOP), (bottom, BOTTOM), (shoes, SHOES)):
        if not gid: continue
        d = read(os.path.join(ROOT, 'wardrobe', gid + '.chr'))
        donors.append((gid, d, only))
    # Body shell (round 6): skin has NO torso/hip surface (no chest/abdomen/pelvis
    # verts under the default clothes), so chest/waist conform had nothing to fit
    # to. The preset's OWN top/bottom parts are fitted to this body — use them as
    # the torso/hip proxy shell (they sit ~1 cm over skin, hence small clearances).
    shell_parts = [p for p in c['parts'] if p['kind'] in (SKIN_BODY, TOP, BOTTOM)]
    if top: c['parts'] = [p for p in c['parts'] if p['kind'] != TOP]
    if bottom: c['parts'] = [p for p in c['parts'] if p['kind'] != BOTTOM]
    skin = [p for p in c['parts'] if p['kind'] == SKIN_BODY][0]
    # smooth skin mesh boundary loops (forearm top edge was jagged teeth where
    # the default sleeve used to cover it, Walter round 6)
    for sp in c['parts']:
        if sp['kind'] not in (1, SKIN_BODY): continue
        tri = sp['idx'].reshape(-1, 3); pos = sp['v']['p'].astype(np.float64)
        edges = {}
        for t_ in tri:
            for k in range(3):
                e = tuple(sorted((int(t_[k]), int(t_[(k + 1) % 3]))))
                edges[e] = edges.get(e, 0) + 1
        be = np.array([e for e, n in edges.items() if n == 1])
        if len(be):
            for _ in range(3):
                acc = np.zeros_like(pos); cnt = np.zeros(len(pos))
                np.add.at(acc, be[:, 0], pos[be[:, 1]]); np.add.at(cnt, be[:, 0], 1)
                np.add.at(acc, be[:, 1], pos[be[:, 0]]); np.add.at(cnt, be[:, 1], 1)
                near = cnt > 0
                pos[near] += (acc[near] / cnt[near, None] - pos[near]) * 0.25
            sp['v']['p'] = pos.astype(np.float32)
    _pos, _nrm, _jnt = [], [], []
    for sp in shell_parts:
        sj = [c['joints'][i][0] for i in sp['v']['j'][np.arange(len(sp['v'])), np.argmax(sp['v']['w'], axis=1)]]
        # proxy top only for torso: its short sleeves dragged long cuffs off the arm
        keep = np.ones(len(sp['v']), bool)
        if sp['kind'] == TOP:
            keep = np.array([region_of(j) == 'torso' for j in sj])
        _pos.append(sp['v']['p'].astype(np.float64)[keep])
        _nrm.append((sp['v']['n'][:, :3].astype(np.float64) / 127.0)[keep])
        _jnt += [j for j, k in zip(sj, keep) if k]
    spos = np.concatenate(_pos); snrm = np.concatenate(_nrm); sjnt = _jnt
    sreg = np.array([region_of(j) for j in sjnt])
    trees = {r: (np.where(sreg == r)[0], cKDTree(spos[sreg == r])) for r in set(sreg)}
    # wearer foot extents per side, for scaling shoes to the foot that is actually in them
    # (donor shoes were short on Celeste/Walter: toes poked through almost every closed shoe)
    foot_ext = {}
    for side in ('_l', '_r'):
        sel = np.array([('foot' in j or 'ball' in j) and j.endswith(side) for j in sjnt])
        if sel.any():
            fp = spos[sel]
            foot_ext[side] = (fp[:, 0].min(), fp[:, 0].max(), fp[:, 1].min(), fp[:, 1].max())
    cover_parts = []
    for gid, d, only in donors:
        dpelvis, dneck = rest(d, 'pelvis'), rest(d, 'neck_01')
        for p in d['parts']:
            if p['kind'] not in (TOP, BOTTOM, SHOES, OUTFIT): continue
            if p['kind'] != only and p['kind'] != OUTFIT: continue
            p = copy.deepcopy(p)
            pos = p['v']['p'].astype(np.float64)
            # girth-aware xy scale: joint ratio, floored so broad presets get room
            joint = 'thigh_l' if p['kind'] == BOTTOM else 'upperarm_l'
            a, b = rest(c, joint), rest(d, joint)
            # round 6: floors were 0.85/0.9, so Celeste wore near-donor-size pants
            # ("enormi, sembra che gli stiano cadendo"); two-way conform does the rest
            sx = float(np.clip(abs(a[0]) / abs(b[0]), 0.80 if p['kind'] in (TOP, OUTFIT) else 0.78, 1.3)) if b is not None and abs(b[0]) > 0.03 else 1.0
            if p['kind'] == SHOES and foot_ext:
                # scale each shoe to the wearer's foot: width about the foot centre,
                # length about the heel, with a little toe room
                for side, (fx0, fx1, fy0, fy1) in foot_ext.items():
                    sel = (pos[:, 0] < 0) if (fx0 + fx1) < 0 else (pos[:, 0] >= 0)
                    if not sel.any(): continue
                    sp = pos[sel]
                    sw = max(0.01, sp[:, 0].max() - sp[:, 0].min())
                    sl = max(0.01, sp[:, 1].max() - sp[:, 1].min())
                    kx = float(np.clip((fx1 - fx0 + 0.024) / sw, 0.85, 1.35))
                    ky = float(np.clip((fy1 - fy0 + 0.03) / sl, 0.85, 1.4))
                    pos[sel, 0] = (fx0 + fx1) / 2 + (sp[:, 0] - (sp[:, 0].min() + sp[:, 0].max()) / 2) * kx
                    pos[sel, 1] = fy1 + 0.008 + (sp[:, 1] - sp[:, 1].max()) * ky
            else:
                pos[:, 0] *= sx; pos[:, 1] *= sx
            # anchored z: tops hang from the neck, bottoms from the pelvis, shoes stay on the ground
            if p['kind'] == TOP or (p['kind'] == OUTFIT):
                sz = float(np.clip((neck[2] - pelvis[2]) / max(0.1, dneck[2] - dpelvis[2]), 0.85, 1.2))
                pos[:, 2] = neck[2] + (pos[:, 2] - dneck[2]) * sz
            elif p['kind'] == BOTTOM:
                sz = float(np.clip(pelvis[2] / max(0.1, dpelvis[2]), 0.85, 1.2))
                pos[:, 2] = pelvis[2] + (pos[:, 2] - dpelvis[2]) * sz
            if p['kind'] == TOP:
                # long-torso presets left the hem above the waistband, showing grey/white
                # waistband bands and a pointed hem flap: stretch the lower top so its hem
                # always reaches below the pelvis, ramping from mid-torso
                gj0 = [d['joints'][i][0] for i in p['v']['j'][np.arange(len(pos)), np.argmax(p['v']['w'], axis=1)]]
                torso = np.array([region_of(j) == 'torso' for j in gj0])
                if torso.any():
                    hem = np.percentile(pos[torso, 2], 4)
                    target_hem = pelvis[2] - 0.06
                    if hem > target_hem:
                        ext = min(0.13, hem - target_hem)
                        ramp0 = pelvis[2] + 0.18
                        f = np.clip((ramp0 - pos[:, 2]) / max(0.05, ramp0 - hem), 0, 1)
                        pos[:, 2] -= ext * f
                    # Level the hem (round 7): round 6 flattened EVERY torso vert
                    # below pelvis+0.02 onto one z plane; the collapsed band then
                    # boundary-smoothed into a V-notch at front centre and the jeans
                    # fly showed through it as a spike in every sheet tile. Soft-
                    # compress the band toward the hem line instead (ordering kept,
                    # centre point clamped to the line, no degenerate ring).
                    hem_band = np.abs(pos[:, 0]) < 0.26
                    hem_z = pelvis[2] - 0.045
                    band = torso & (pos[:, 2] < pelvis[2] + 0.03)
                    pos[band, 2] = hem_z + np.maximum(pos[band, 2] - hem_z, 0.0) * 0.35
                    # hem verts weighted to the thighs get dragged down in pose into a
                    # centre flap; pin the hem band to the pelvis joint
                    pelvis_idx = [i for i, (nm, _, _) in enumerate(d['joints']) if nm == 'pelvis']
                    if pelvis_idx:
                        pin = hem_band & (pos[:, 2] < pelvis[2] + 0.06)
                        p['v']['j'][pin] = pelvis_idx[0]
                        p['v']['w'][pin] = 0
                        p['v']['w'][pin, 0] = 255
            if gid == 'fab_tshirt_lngcuf':
                # long-cuff tee: donor sleeves end mid-forearm on longer-armed presets
                # (magenta band in clip_audit); stretch sleeve past the elbow to the wrist
                gj1 = [d['joints'][i][0] for i in p['v']['j'][np.arange(len(pos)), np.argmax(p['v']['w'], axis=1)]]
                for side in ('_l', '_r'):
                    ua, la, ha = rest(c, 'upperarm' + side), rest(c, 'lowerarm' + side), rest(c, 'hand' + side)
                    s_elbow = float(np.linalg.norm(la - ua))
                    s_wrist = s_elbow + float(np.linalg.norm(ha - la))
                    sel = np.isin(gj1, ['upperarm' + side, 'lowerarm' + side])
                    if sel.sum() < 10: continue
                    s, _, tang = arm_s(pos[sel], ua, la, ha)
                    s_end = np.percentile(s, 98)
                    if s_end > s_elbow + 0.03 and s_end < s_wrist - 0.02:
                        k = (s_wrist - 0.02 - s_elbow) / (s_end - s_elbow)
                        idxs = np.where(sel)[0]
                        stretch = s > s_elbow
                        pos[idxs[stretch]] += tang[stretch] * ((s[stretch] - s_elbow) * (k - 1))[:, None]
            if p['kind'] == BOTTOM:
                # Waistband height cap (round 7): donor waistbands reach pelvis+0.15
                # and the old upward front-panel stretch pushed the fly panel in
                # FRONT of the top's recessed waist — the green centre spike through
                # every hem. Soft-compress above pelvis+0.03 so the band tops out
                # near pelvis+0.065, under the draped hem; layering pass below then
                # guarantees the top sits outside it.
                over = pos[:, 2] > pelvis[2] + 0.03
                pos[over, 2] = pelvis[2] + 0.03 + (pos[over, 2] - pelvis[2] - 0.03) * 0.30
            if p['kind'] in (TOP, OUTFIT):
                # extend cuffs 4 cm so they cover the skin mesh boundary edge
                # (jagged forearm top edge below the cuff, Walter round 6)
                gj0 = np.array([d['joints'][i][0] for i in p['v']['j'][np.arange(len(pos)), np.argmax(p['v']['w'], axis=1)]])
                for side in ('_l', '_r'):
                    ua, la, ha = rest(c, 'upperarm' + side), rest(c, 'lowerarm' + side), rest(c, 'hand' + side)
                    sel = np.isin(gj0, ['upperarm' + side, 'lowerarm' + side])
                    if sel.sum() < 10: continue
                    s, _, tang = arm_s(pos[sel], ua, la, ha)
                    send = np.percentile(s, 98)
                    if send < float(np.linalg.norm(la - ua)) + 0.02: continue
                    idxs = np.where(sel)[0]
                    ext = np.clip((s - (send - 0.08)) / 0.08, 0, 1) * 0.04
                    pos[idxs] += tang * ext[:, None]
            if p['kind'] in (TOP, OUTFIT):
                # centre sleeve rings on the PIECEWISE arm axis (round 8: centring
                # on the ua->ha chord pulled cuffs ~6 cm medial/forward of the
                # forearm — elbow is 8 cm off-chord — so forearm skin emerged
                # beside the cuff and hands looked detached in the r7 zoom)
                gj0 = np.array([d['joints'][i][0] for i in p['v']['j'][np.arange(len(pos)), np.argmax(p['v']['w'], axis=1)]])
                for side in ('_l', '_r'):
                    ua, la, ha = rest(c, 'upperarm' + side), rest(c, 'lowerarm' + side), rest(c, 'hand' + side)
                    sel = np.isin(gj0, ['upperarm' + side, 'lowerarm' + side])
                    if sel.sum() < 10: continue
                    idxs = np.where(sel)[0]
                    s, _, _ = arm_s(pos[idxs], ua, la, ha)
                    for lo in np.arange(0.0, 0.75, 0.03):
                        ring = (s >= lo) & (s < lo + 0.03)
                        if ring.sum() < 6: continue
                        cent = pos[idxs[ring]].mean(axis=0)
                        target_c, tang = arm_point(lo + 0.015, ua, la, ha)
                        # shoulder cap (round 10): gentler centring, cap must stay
                        # draped over the deltoid, not snapped onto the axis
                        shift = (target_c - cent) * (0.45 if lo < 0.09 else 0.9)
                        shift -= tang * (shift @ tang)
                        pos[idxs[ring]] += shift
            # conform TWO-WAY (round 6): push out to a clearance shell AND pull in
            # toward it. Push-only left Celeste in enormous pants that looked like
            # falling down; pull-in is partial (folds survive) except the waistband,
            # which must sit tight on the wearer's waist.
            gnrm = p['v']['n'][:, :3].astype(np.float64) / 127.0
            gjnt = [d['joints'][i][0] for i in p['v']['j'][np.arange(len(pos)), np.argmax(p['v']['w'], axis=1)]]
            greg = np.array([region_of(j) for j in gjnt])
            # slot layering: tops sit OUTSIDE bottoms at the waist
            target = {SHOES: 0.012, BOTTOM: 0.010, TOP: 0.014}.get(p['kind'], 0.012)
            target = {'fab_cargo': 0.022, 'fab_jeans': 0.008, 'fab_jeans_slim': 0.006,
                      'fab_shirt_02': 0.018, 'fab_shirt_03': 0.018, 'fab_shirt_05': 0.018,
                      'fab_crewneck': 0.014, 'fab_tshirt_3q': 0.014,
                      'fab_tshirt_lngcuf': 0.014}.get(gid, target)
            pushv = np.zeros_like(pos)
            for r, (idx_all, tree) in trees.items():
                sel = np.where(greg == r)[0]
                if len(sel) == 0: continue
                dist, idx = tree.query(pos[sel])
                bp = spos[idx_all[idx]]; bn = snrm[idx_all[idx]]
                clear = np.einsum('ij,ij->i', pos[sel] - bp, bn)
                align = np.einsum('ij,ij->i', gnrm[sel], bn)
                tgt = np.full(len(sel), target)
                pull_frac = np.full(len(sel), 0.65)
                if p['kind'] == BOTTOM:
                    waist = pos[sel, 2] > pelvis[2] - 0.02
                    tgt[waist] = 0.006; pull_frac[waist] = 1.0
                if p['kind'] == TOP:
                    # hem must hang OUTSIDE the waistband, else it tucks behind it
                    # and a blue gap shows at the pocket scoop (round 6)
                    hem = pos[sel, 2] < pelvis[2] + 0.10
                    tgt[hem] = 0.030; pull_frac[hem] = 0.65  # untucked: hem drapes OVER waistband, hiding its torn shells
                if p['kind'] in (TOP, OUTFIT):
                    armv = greg[sel] != 'torso'
                    tgt[armv] = np.maximum(tgt[armv], 0.024)
                    # shoulder cap (round 10, Bhoom: "clipping in the shoulders"):
                    # torso-panel verts over the deltoid conformed to the torso
                    # shell (no deltoid surface) and pull-in shrank the cap onto
                    # the shoulder point; sleeve cap then intersected the panel
                    # in pose, opening black seam holes. Cap gets real clearance
                    # and is never pulled in.
                    shoulder = (pos[sel, 2] > neck[2] - 0.20) & (np.abs(pos[sel, 0]) > 0.10)
                    tgt[shoulder] = np.maximum(tgt[shoulder], 0.026)
                    pull_frac[shoulder] = 0.0
                amt = np.clip(tgt - clear, 0, 0.055)
                excess = clear - (tgt + 0.010)  # deadband: natural folds stay
                pull = np.where((excess > 0) & ((excess < 0.05) | (pull_frac >= 1.0)),
                                -np.minimum(excess * pull_frac, 0.07), 0.0)
                amt = np.where(amt > 0, amt, pull)
                ok = (dist < 0.22) & (clear > -0.06) & (amt != 0) & \
                     np.where(amt > 0, align > 0.0, align > 0.4)
                pv = gnrm[sel[ok]] * amt[ok, None]
                if p['kind'] != SHOES: pv[:, 2] = 0  # horizontal only: z push sawtoothed hems
                # collar: barely move near the neck, else the collar sinks/spreads
                collar = (greg[sel[ok]] == 'torso') & (pos[sel[ok], 2] > neck[2] - 0.15) & (np.abs(pos[sel[ok], 0]) < 0.12)
                pv[collar] *= 0.25
                pushv[sel[ok]] = pv
            tri = p['idx'].reshape(-1, 3)
            for _ in range(4):
                acc = np.zeros_like(pushv); cnt = np.zeros(len(pos))
                for k in range(3):
                    for m in range(3):
                        if m != k:
                            np.add.at(acc, tri[:, k], pushv[tri[:, m]]); np.add.at(cnt, tri[:, k], 1)
                pushv = pushv * 0.5 + (acc / np.maximum(cnt, 1)[:, None]) * 0.5
            # spatial smoothing across shells: pocket flaps / cuff rolls are separate
            # shells whose verts got different pushes and tore away from the leg/sleeve
            # ("strappi"). Blend push of verts within 2 cm regardless of connectivity.
            from scipy.spatial import cKDTree as _ST
            pairs = _ST(pos).query_pairs(0.05, output_type='ndarray')
            if len(pairs):
                acc = np.zeros_like(pushv); cnt = np.zeros(len(pos))
                np.add.at(acc, pairs[:, 0], pushv[pairs[:, 1]]); np.add.at(cnt, pairs[:, 0], 1)
                np.add.at(acc, pairs[:, 1], pushv[pairs[:, 0]]); np.add.at(cnt, pairs[:, 1], 1)
                near = cnt > 0
                for _ in range(4):
                    acc = np.zeros_like(pushv); cnt = np.zeros(len(pos))
                    np.add.at(acc, pairs[:, 0], pushv[pairs[:, 1]]); np.add.at(cnt, pairs[:, 0], 1)
                    np.add.at(acc, pairs[:, 1], pushv[pairs[:, 0]]); np.add.at(cnt, pairs[:, 1], 1)
                    near = cnt > 0
                    pushv[near] = pushv[near] * 0.5 + (acc[near] / cnt[near, None]) * 0.5
            pos = pos + pushv
            # Level hem/cuff edges: decimation + conform left boundary verts sawtoothed
            # in z ("ripped" edges, round-3 audit). Smooth ONLY boundary z toward the
            # neighbour average — full Laplacian shrank the garment onto the skin.
            if p['kind'] != SHOES:
                edges = {}
                for t_ in tri:
                    for k in range(3):
                        e = tuple(sorted((int(t_[k]), int(t_[(k + 1) % 3]))))
                        edges[e] = edges.get(e, 0) + 1
                boundary = np.zeros(len(pos), bool)
                for (u_, v_), n_ in edges.items():
                    if n_ == 1:
                        boundary[u_] = boundary[v_] = True
                # round 7: 6 passes x 0.35 shrank boundary loops into scallops
                # (collar teeth, sleeve-hem notches in r6 zoom). Gentler, and the
                # collar barely moves.
                bedges = [(u_, v_) for (u_, v_), n_ in edges.items() if n_ == 1]
                if bedges:
                    be = np.array(bedges)
                    bf = np.full(len(pos), 0.22)
                    bf[pos[:, 2] > neck[2] - 0.12] = 0.08  # collar
                    for _ in range(4):
                        acc = np.zeros_like(pos); cnt = np.zeros(len(pos))
                        np.add.at(acc, be[:, 0], pos[be[:, 1]]); np.add.at(cnt, be[:, 0], 1)
                        np.add.at(acc, be[:, 1], pos[be[:, 0]]); np.add.at(cnt, be[:, 1], 1)
                        near = cnt > 0
                        pos[near] += (acc[near] / cnt[near, None] - pos[near]) * bf[near, None]
            if p['kind'] in (TOP, OUTFIT):
                # Round 8 sleeve finish: conform/boundary smoothing can still leave
                # the sleeve tube off-axis or skin-tight at the hem (crewneck skin
                # slits at the short-sleeve edge). Re-centre rings on the piecewise
                # axis, then guarantee sleeve radius >= wearer arm radius + 1.2 cm
                # per arc-length bin, so forearm skin exits through the cuff centre.
                gj3 = np.array(gjnt)
                for side in ('_l', '_r'):
                    ua, la, ha = rest(c, 'upperarm' + side), rest(c, 'lowerarm' + side), rest(c, 'hand' + side)
                    sel = np.isin(gj3, ['upperarm' + side, 'lowerarm' + side])
                    if sel.sum() < 10: continue
                    idxs = np.where(sel)[0]
                    s, _, _ = arm_s(pos[idxs], ua, la, ha)
                    for lo in np.arange(0.0, 0.75, 0.03):
                        ring = (s >= lo) & (s < lo + 0.03)
                        if ring.sum() < 6: continue
                        cent = pos[idxs[ring]].mean(axis=0)
                        target_c, tang = arm_point(lo + 0.015, ua, la, ha)
                        shift = (target_c - cent) * (0.35 if lo < 0.09 else 0.6)
                        shift -= tang * (shift @ tang)
                        pos[idxs[ring]] += shift
                    # wearer arm radius per bin from the body shell
                    arm_shell = spos[sreg == ('arm' + side)]
                    if len(arm_shell) < 10: continue
                    ss, sclose, _ = arm_s(arm_shell, ua, la, ha)
                    srad = np.linalg.norm(arm_shell - sclose, axis=1)
                    s, close, tang = arm_s(pos[idxs], ua, la, ha)
                    radial = pos[idxs] - close
                    radial -= tang * np.einsum('ij,ij->i', radial, tang)[:, None]
                    dist = np.linalg.norm(radial, axis=1)
                    for lo in np.arange(0.0, 0.75, 0.03):
                        ring = (s >= lo) & (s < lo + 0.03)
                        shell_ring = (ss >= lo - 0.015) & (ss < lo + 0.045)
                        if ring.sum() < 4 or shell_ring.sum() < 4: continue
                        # cap bins get extra room so the sleeve cap clears the
                        # deltoid + torso panel seam in pose (round 10)
                        want = np.percentile(srad[shell_ring], 92) + 0.012 + (0.012 if lo < 0.12 else 0.0)
                        grow = ring & (dist < want) & (dist > 1e-4)
                        if grow.any():
                            push_amt = np.minimum(want - dist[grow], 0.035) * 0.9
                            pos[idxs[grow]] += radial[grow] / dist[grow, None] * push_amt[:, None]
            # pose tears (round 6 "strappi"): shells weighted to different joints
            # (waistband=spine vs pants=pelvis, cuff roll=lowerarm vs sleeve=
            # upperarm) separate in animation. Pin the waist to the pelvis and
            # smooth skin weights spatially so neighbouring shells move together.
            if p['kind'] == BOTTOM:
                pelvis_idx = [i for i, (nm, _, _) in enumerate(d['joints']) if nm == 'pelvis']
                if pelvis_idx:
                    pin = pos[:, 2] > pelvis[2] - 0.02
                    p['v']['j'][pin] = pelvis_idx[0]
                    p['v']['w'][pin] = 0; p['v']['w'][pin, 0] = 255
            # limb weights from axis position (round 6): baked weights jump between
            # shells at elbow/knee and tear in pose; a smooth axis blend cannot
            jidx = {nm: i for i, (nm, _, _) in enumerate(d['joints'])}
            gj2 = np.array(gjnt)
            for side in ('_l', '_r'):
                ua, la, ha = rest(c, 'upperarm' + side), rest(c, 'lowerarm' + side), rest(c, 'hand' + side)
                s_el = float(np.linalg.norm(la - ua))
                s_wr = s_el + float(np.linalg.norm(ha - la))
                sel = np.isin(gj2, ['upperarm' + side, 'lowerarm' + side, 'hand' + side])
                if sel.sum() > 10 and 'upperarm' + side in jidx:
                    s, _, _ = arm_s(pos[sel], ua, la, ha)
                    w_la = np.clip((s - (s_el - 0.06)) / 0.12, 0, 1)
                    w_ha = np.clip((s - (s_wr - 0.02)) / 0.04, 0, 1)
                    idxs = np.where(sel)[0]
                    p['v']['j'][idxs] = jidx['upperarm' + side]
                    p['v']['w'][idxs] = 0
                    p['v']['j'][idxs, 0] = jidx['upperarm' + side]
                    p['v']['j'][idxs, 1] = jidx['lowerarm' + side]
                    p['v']['j'][idxs, 2] = jidx['hand' + side]
                    p['v']['w'][idxs, 0] = np.round((1 - w_la) * 255)
                    p['v']['w'][idxs, 1] = np.round(w_la * (1 - w_ha) * 255)
                    p['v']['w'][idxs, 2] = np.round(w_la * w_ha * 255)
                th, ca, ft = rest(c, 'thigh' + side), rest(c, 'calf' + side), rest(c, 'foot' + side)
                if th is not None and ca is not None and 'thigh' + side in jidx:
                    sel = np.isin(gj2, ['thigh' + side, 'calf' + side])
                    if sel.sum() > 10:
                        w_ca = np.clip(((ca[2] + 0.07) - pos[sel, 2]) / 0.14, 0, 1)
                        idxs = np.where(sel)[0]
                        p['v']['j'][idxs] = jidx['thigh' + side]
                        p['v']['w'][idxs] = 0
                        p['v']['j'][idxs, 0] = jidx['thigh' + side]
                        p['v']['j'][idxs, 1] = jidx['calf' + side]
                        p['v']['w'][idxs, 0] = np.round((1 - w_ca) * 255)
                        p['v']['w'][idxs, 1] = np.round(w_ca * 255)
            nj = len(d['joints'])
            W = np.zeros((len(pos), nj))
            for k in range(4):
                np.add.at(W, (np.arange(len(pos)), p['v']['j'][:, k]), p['v']['w'][:, k] / 255.0)
            if p['kind'] in (TOP, OUTFIT):
                # shoulder seam blend (round 10): sleeve cap was 100% upperarm,
                # torso panel spine/clavicle — in idle pose the upperarm rotates
                # away from the panel and the seam opens into black holes / skin
                # specks at the deltoid (Jorge crewneck zoom). Blend cap verts
                # toward the clavicle by arc length so cap and panel move
                # together; fully upperarm again by s=0.18.
                for side in ('_l', '_r'):
                    if 'clavicle' + side not in jidx: continue
                    ua, la, ha = rest(c, 'upperarm' + side), rest(c, 'lowerarm' + side), rest(c, 'hand' + side)
                    sel = np.isin(gj2, ['upperarm' + side, 'clavicle' + side, 'spine_04']) & \
                        (np.abs(pos[:, 0]) > 0.08) & (pos[:, 2] > neck[2] - 0.25) & \
                        ((pos[:, 0] < 0) == (ua[0] < 0))
                    if sel.sum() < 5: continue
                    sv, _, _ = arm_s(pos[sel], ua, la, ha)
                    wc = 0.55 * np.clip((0.18 - sv) / 0.18, 0, 1)
                    idxs = np.where(sel)[0]
                    W[idxs] *= (1 - wc)[:, None]
                    W[idxs, jidx['clavicle' + side]] += wc
            from scipy.spatial import cKDTree as _WT
            wpairs = _WT(pos).query_pairs(0.04, output_type='ndarray')
            if len(wpairs):
                for _ in range(2):
                    acc = np.zeros_like(W); cnt = np.zeros(len(pos))
                    np.add.at(acc, wpairs[:, 0], W[wpairs[:, 1]]); np.add.at(cnt, wpairs[:, 0], 1)
                    np.add.at(acc, wpairs[:, 1], W[wpairs[:, 0]]); np.add.at(cnt, wpairs[:, 1], 1)
                    near = cnt > 0
                    W[near] = W[near] * 0.5 + (acc[near] / cnt[near, None]) * 0.5
                W /= np.maximum(1e-6, W.sum(axis=1, keepdims=True))
                top4 = np.argsort(-W, axis=1)[:, :4]
                w4 = np.take_along_axis(W, top4, axis=1)
                w4 = w4 / np.maximum(1e-6, w4.sum(axis=1, keepdims=True))
                p['v']['j'][:] = top4.astype(p['v']['j'].dtype)
                p['v']['w'][:] = np.round(w4 * 255).astype(p['v']['w'].dtype)
            if p['kind'] == BOTTOM:
                # waistband shells (belt loops, band panels) tear apart under
                # conform and spike above the hem (round 6 zoom): drop triangles
                # entirely above the capped waistband top (round 7: the old
                # pelvis+0.005 cut sawtoothed the cargo top edge under the hem)
                tri = p['idx'].reshape(-1, 3)
                keep = ~(pos[tri, 2] > pelvis[2] + 0.07).all(axis=1)
                p['idx'] = tri[keep].reshape(-1).astype(p['idx'].dtype)
            p['v']['p'] = pos.astype(np.float32)
            p['flags'] |= 8  # two-sided: sleeve/hem interiors were black holes
            p['garment'] = gid
            c['parts'].append(p)
            cover_parts.append(p)
    # Waist layering (round 7): conform alone left the top's waist recessed
    # INSIDE the bottom's fly/waistband at front centre (jeans front y -0.156 vs
    # crewneck -0.138 on Celeste), so the fly poked through the hem as a spike.
    # Guarantee radial order in the overlap band: every top torso vert must sit
    # >= 1 cm outside the bottom surface at the same angle/z bin. Push is
    # neighbour-smoothed so the drape stays cloth-like, no triangle dropping.
    _tops = [q for q in cover_parts if q['kind'] == TOP]
    _bots = [q for q in cover_parts if q['kind'] == BOTTOM]
    if _tops and _bots:
        yc = float(pelvis[1])
        NB, ZB = 48, 0.02
        z0 = pelvis[2] - 0.08
        bpos = np.concatenate([q['v']['p'].astype(np.float64) for q in _bots])
        bang = np.arctan2(bpos[:, 1] - yc, bpos[:, 0])
        brad = np.hypot(bpos[:, 0], bpos[:, 1] - yc)
        bbin = ((bang + np.pi) / (2 * np.pi) * NB).astype(int) % NB
        bz = np.clip(((bpos[:, 2] - z0) / ZB).astype(int), 0, 11)
        surf = np.zeros((12, NB))
        np.maximum.at(surf, (bz, bbin), brad)
        # fill empty angle bins from same-z neighbours only: propagating upward
        # pushed the top out above the waistband and creased a shelf across it
        for _ in range(3):
            surf = np.maximum(surf, np.maximum(np.roll(surf, 1, 1), np.roll(surf, -1, 1)) * 0.995)
        # bottom surface within +-4 cm in z counts: hip/pocket corners below the
        # hem line still poked out at the sides of the drape
        surf = np.maximum.reduce([np.roll(surf, dz, 0) for dz in (-2, -1, 0, 1, 2)])
        surf[:2] = surf[2]; surf[-2:] = surf[-3]
        for q in _tops:
            pos = q['v']['p'].astype(np.float64)
            qj = [c['joints'][i][0] for i in q['v']['j'][np.arange(len(pos)), np.argmax(q['v']['w'], axis=1)]]
            torso = np.array([region_of(j) == 'torso' for j in qj])
            # side hem verts can carry arm weights; include the waist band by position
            sel = (torso | ((np.abs(pos[:, 0]) < 0.34) & (pos[:, 2] < pelvis[2] + 0.02))) & \
                  (pos[:, 2] > z0) & (pos[:, 2] < pelvis[2] + 0.09)
            if not sel.any():
                continue
            ang = np.arctan2(pos[sel, 1] - yc, pos[sel, 0])
            rad = np.hypot(pos[sel, 0], pos[sel, 1] - yc)
            abin = ((ang + np.pi) / (2 * np.pi) * NB).astype(int) % NB
            zbin = np.clip(((pos[sel, 2] - z0) / ZB).astype(int), 0, 11)
            # fade the guarantee out above the waistband so the chest is untouched
            fade = np.clip((pelvis[2] + 0.09 - pos[sel, 2]) / 0.04, 0, 1)
            need = (surf[zbin, abin] + 0.016 - rad) * fade
            push = np.zeros_like(pos)
            idxs = np.where(sel)[0]
            ok = need > 0
            if ok.any():
                dirv = np.c_[pos[idxs[ok], 0], pos[idxs[ok], 1] - yc]
                dirv /= np.maximum(1e-6, np.linalg.norm(dirv, axis=1, keepdims=True))
                push[idxs[ok], 0] = dirv[:, 0] * need[ok]
                push[idxs[ok], 1] = dirv[:, 1] * need[ok]
                tri = q['idx'].reshape(-1, 3)
                for _ in range(3):
                    acc = np.zeros_like(push); cnt = np.zeros(len(pos))
                    for k in range(3):
                        for m in range(3):
                            if m != k:
                                np.add.at(acc, tri[:, k], push[tri[:, m]]); np.add.at(cnt, tri[:, k], 1)
                    push = push * 0.5 + (acc / np.maximum(cnt, 1)[:, None]) * 0.5
                # smoothing dilutes the push; restore the guarantee at full strength
                pos = pos + push
                rad2 = np.hypot(pos[idxs[ok], 0], pos[idxs[ok], 1] - yc)
                need2 = (surf[zbin[ok], abin[ok]] + 0.016 - rad2) * fade[ok]
                fix = need2 > 0
                if fix.any():
                    ii = idxs[ok][fix]
                    dirv = np.c_[pos[ii, 0], pos[ii, 1] - yc]
                    dirv /= np.maximum(1e-6, np.linalg.norm(dirv, axis=1, keepdims=True))
                    pos[ii, 0] += dirv[:, 0] * need2[fix]
                    pos[ii, 1] += dirv[:, 1] * need2[fix]
                q['v']['p'] = pos.astype(np.float32)
    # Tee hem edge levelling (round 7): boundary verts still waved +-1 cm after
    # conform/smoothing, reading as teeth over the waistband at zoom. Pull the
    # boundary loop itself to the hem line; interior drape untouched.
    for q in _tops if _bots else []:
        if q.get('garment') not in ('fab_crewneck', 'fab_tshirt_3q', 'fab_tshirt_lngcuf'):
            continue
        pos = q['v']['p'].astype(np.float64)
        tri = q['idx'].reshape(-1, 3)
        edges = {}
        for t_ in tri:
            for k in range(3):
                e = tuple(sorted((int(t_[k]), int(t_[(k + 1) % 3]))))
                edges[e] = edges.get(e, 0) + 1
        boundary = np.zeros(len(pos), bool)
        for (u_, v_), n_ in edges.items():
            if n_ == 1:
                boundary[u_] = boundary[v_] = True
        hem_edge = boundary & (pos[:, 2] < pelvis[2] - 0.01) & (np.abs(pos[:, 0]) < 0.36)
        pos[hem_edge, 2] += (pelvis[2] - 0.045 - pos[hem_edge, 2]) * 0.8
        q['v']['p'] = pos.astype(np.float32)
    # hide covered skin: a skin vertex behind a garment surface (proximity, not z-bands:
    # z-bands hid forearms below short sleeves and left floating hands). BOTH skin parts:
    # the face part (kind 1) extends down over the neck/upper chest/shoulders, and leaving
    # it unhidden put a skin trapezoid through every top's chest (solid renders, build 164+).
    # Face verts above the neck joint are never hidden.
    if cover_parts:
        # A skin vertex is covered iff a ray along its outward normal hits a garment
        # triangle within 6 cm. Proximity-to-garment-vertex hiding (the first attempt)
        # jagged at every hem/cuff and still left chest/elbow/knee patches.
        from scipy.spatial import cKDTree
        gtris, gkind = [], []
        for q in cover_parts:
            t = q['idx'].reshape(-1, 3)
            gtris.append(q['v']['p'].astype(np.float64)[t])
            gkind.append(np.full(len(t), q['kind']))
        gtris = np.concatenate(gtris); gkind = np.concatenate(gkind)
        gcent = gtris.mean(axis=1)
        tree = cKDTree(gcent)

        def covered(pts, nrms, is_foot, t_min=-0.02):
            out = np.zeros(len(pts), bool)
            cand = tree.query_ball_point(pts, 0.10)
            counts = np.array([len(js) for js in cand])
            if counts.sum() == 0:
                return out
            pi = np.repeat(np.arange(len(pts)), counts)
            ti = np.concatenate([np.array(js, dtype=int) for js in cand if js])
            along = np.einsum('ij,ij->i', gcent[ti] - pts[pi], nrms[pi])
            ok = (~is_foot[pi] | (gkind[ti] == SHOES)) & (along > t_min - 0.03) & (along < 0.09)
            pi, ti = pi[ok], ti[ok]
            tri = gtris[ti]
            e1 = tri[:, 1] - tri[:, 0]; e2 = tri[:, 2] - tri[:, 0]
            d = nrms[pi]
            pv = np.cross(d, e2)
            det = np.einsum('ij,ij->i', e1, pv)
            ok = np.abs(det) > 1e-9
            pi, tri, e1, e2, d, pv, det = pi[ok], tri[ok], e1[ok], e2[ok], d[ok], pv[ok], det[ok]
            inv = 1.0 / det
            tv = pts[pi] - tri[:, 0]
            u = np.einsum('ij,ij->i', tv, pv) * inv
            qv = np.cross(tv, e1)
            v_ = np.einsum('ij,ij->i', d, qv) * inv
            t_ = np.einsum('ij,ij->i', e2, qv) * inv
            hit = (u >= -0.02) & (v_ >= -0.02) & (u + v_ <= 1.02) & (t_ > t_min) & (t_ < 0.06)
            out[pi[hit]] = True
            return out

        for skin_part in [p for p in c['parts'] if p['kind'] in (1, SKIN_BODY)]:
            v = skin_part['v']; spos2 = v['p'].astype(np.float64)
            snrm2 = v['n'][:, :3].astype(np.float64) / 127.0
            snrm2 /= np.maximum(1e-6, np.linalg.norm(snrm2, axis=1, keepdims=True))
            dom = v['j'][np.arange(len(v)), np.argmax(v['w'], axis=1)]
            jnames = np.array([c['joints'][i][0] for i in dom])
            extremity = np.array([any(t in j for t in ('hand', 'finger', 'thumb', 'index', 'middle', 'ring', 'pinky')) for j in jnames])
            foot = np.array([any(t in j for t in ('foot', 'ball')) for j in jnames])
            hidden = covered(spos2, snrm2, foot, -0.05 if skin_part['kind'] == 1 else -0.02) & ~extremity
            # Region-full hiding (round 5, clip_audit zero-defect): ray coverage + erosion
            # still left specks/lines (calf through jeans inner shin, elbow patches).
            # Skin that a worn garment's extent covers is hidden unconditionally:
            # arm skin under the sleeve hem, leg skin above the pant hem, face chest.
            top_parts = [q for q in cover_parts if q['kind'] in (TOP, OUTFIT)]
            bot_parts = [q for q in cover_parts if q['kind'] in (BOTTOM, OUTFIT)]
            if top_parts:
                for side in ('_l', '_r'):
                    ua, la, ha = rest(c, 'upperarm' + side), rest(c, 'lowerarm' + side), rest(c, 'hand' + side)
                    send = 0.0
                    for q in top_parts:
                        qj = [c['joints'][i][0] for i in q['v']['j'][np.arange(len(q['v'])), np.argmax(q['v']['w'], axis=1)]]
                        sel = np.isin(qj, ['upperarm' + side, 'lowerarm' + side])
                        if sel.sum() > 10:
                            send = max(send, np.percentile(arm_s(q['v']['p'][sel].astype(np.float64), ua, la, ha)[0], 98))
                    sel = np.isin(jnames, ['upperarm' + side, 'lowerarm' + side])
                    if sel.any() and send > 0:
                        s, _, _ = arm_s(spos2[sel], ua, la, ha)
                        idxs = np.where(sel)[0]
                        bridge = 0.06 if send > 0.30 else 0.025  # short sleeve: 6cm bridge left deltoid skin in the cap seam
                        hidden[idxs[s < send - bridge]] = True
                # both skin parts: body skin also carries clavicle/spine_04
                # shoulder verts that specked through the cap seam (round 10)
                hidden |= np.isin(jnames, ['spine_04', 'clavicle_l', 'clavicle_r'])
            if bot_parts:
                hem_z = min(np.percentile(q['v']['p'][:, 2], 2) for q in bot_parts)
                leg = np.array([any(t in j for t in ('thigh', 'calf')) for j in jnames])
                hidden |= leg & (spos2[:, 2] > max(hem_z + 0.02, min(0.15, hem_z + 0.06)))  # ankle skin continues into pant leg
            hidden &= ~extremity
            # ankle/cuff skin must survive ray hiding too, else sawtooth teeth at hems
            leg2 = np.array([any(t in j for t in ('thigh', 'calf')) for j in jnames])
            hidden[leg2 & (spos2[:, 2] < 0.15)] = False
            if top_parts:
                for side in ('_l', '_r'):
                    ua, la, ha = rest(c, 'upperarm' + side), rest(c, 'lowerarm' + side), rest(c, 'hand' + side)
                    send = 0.0
                    for q in top_parts:
                        qj = [c['joints'][i][0] for i in q['v']['j'][np.arange(len(q['v'])), np.argmax(q['v']['w'], axis=1)]]
                        sel = np.isin(qj, ['upperarm' + side, 'lowerarm' + side])
                        if sel.sum() > 10:
                            send = max(send, np.percentile(arm_s(q['v']['p'][sel].astype(np.float64), ua, la, ha)[0], 98))
                    sel = np.isin(jnames, ['upperarm' + side, 'lowerarm' + side])
                    if sel.any() and send > 0:
                        sv, _, _ = arm_s(spos2[sel], ua, la, ha)
                        idxs = np.where(sel)[0]
                        bridge = 0.06 if send > 0.30 else 0.025
                        hidden[idxs[sv > send - bridge]] = False
            # closed shoes: hide the whole foot, else toes poke through the toe box on
            # longer-footed presets no matter the clearance. Open shoes keep their toes.
            closed_shoe = any(q['kind'] == SHOES and q.get('garment') not in
                              ('fab_flipflops', 'fab_flats') for q in cover_parts)
            if closed_shoe:
                # toes only: hiding ankle verts (z>0.045) sawtoothed above low shoes
                hidden |= foot & (spos2[:, 2] <= 0.045)
            if skin_part['kind'] == 1:
                # face part also carries chest/shoulders (spine_04/clavicle verts):
                # those must hide under tops; only head/neck_02 verts are protected
                hidden &= ~np.isin(jnames, ['head', 'neck_02'])
            tri = skin_part['idx'].reshape(-1, 3)
            # No erosion (round 5): eroding left the specks clip_audit counts. The
            # region-full hidden set ends under garment hems/cuffs, which cover the edge.
            for _ in range(0):
                hn = hidden[tri].sum(axis=1)
                frac = np.zeros(len(hidden)); cnt = np.zeros(len(hidden))
                for k in range(3):
                    np.add.at(frac, tri[:, k], hn - hidden[tri[:, k]])
                    np.add.at(cnt, tri[:, k], 2)
                hidden = hidden & (frac / np.maximum(cnt, 1) > 0.5)
            cent = spos2[tri].mean(axis=1)
            cnrm = snrm2[tri].mean(axis=1)
            cnrm /= np.maximum(1e-6, np.linalg.norm(cnrm, axis=1, keepdims=True))
            cent_covered = covered(cent, cnrm, foot[tri].any(axis=1), -0.05 if skin_part['kind'] == 1 else -0.02)
            if skin_part['kind'] == 1:
                cent_covered &= cent[:, 2] < neck[2] + 0.06
            n_hidden = hidden[tri].sum(axis=1)
            keep = ~(n_hidden >= 1)  # round 6: 1-hidden tris left shoulder specks
            keep |= extremity[tri].any(axis=1)  # never sever the hand from the wrist
            skin_part['idx'] = tri[keep].reshape(-1)
    return c


def render(c, path, size=700, yaw=0.0, build=0.0, frame=30, focus=None):
    parts = posed(c, frame, build=build * 0.028 if build >= 0 else build * 0.014)
    allq = np.concatenate([q for _, q, _ in parts])
    lo, hi = allq.min(0), allq.max(0)
    if focus is not None:
        lo = np.array([focus[0], lo[1], focus[1]]); hi = np.array([focus[2], hi[1], focus[3]])
    cy, sy = np.cos(yaw), np.sin(yaw)
    img = np.zeros((size, size, 3), np.float32) + np.array([0.10, 0.11, 0.13], np.float32)
    zb = np.full((size, size), 1e9, np.float32)
    span = max(hi[2] - lo[2], hi[0] - lo[0]) * 1.06
    cx, cz = (lo[0] + hi[0]) / 2, (lo[2] + hi[2]) / 2
    texdir = os.path.join(ROOT, 'tex')
    texc = {}
    L = np.array([-0.45, -0.75, 0.62]); L /= np.linalg.norm(L)  # front-left key, person faces -Y
    for p, Q, N in parts:
        tri = p['idx'].reshape(-1, 3)
        # camera space: x right, z up, depth = y (smaller = nearer, facing -Y)
        X = np.c_[(Q[:, 0] - cx) * cy - Q[:, 1] * sy, Q[:, 2] - cz,
                  (Q[:, 0] - cx) * sy + Q[:, 1] * cy]
        NN = np.c_[N[:, 0] * cy - N[:, 1] * sy, N[:, 2], N[:, 0] * sy + N[:, 1] * cy]
        NN /= np.maximum(1e-6, np.linalg.norm(NN, axis=1, keepdims=True))
        px = (X[:, 0] / span + 0.5) * size
        py = (0.5 - X[:, 1] / span) * size
        # per-vertex colour
        col = np.ones((len(Q), 3), np.float32) * 0.7
        alpha = np.ones(len(Q), np.float32)
        if p['tex']:
            if p['tex'] not in texc:
                texc[p['tex']] = np.asarray(Image.open(os.path.join(texdir, p['tex'])).convert('RGBA'), np.float32) / 255
            T = texc[p['tex']]; h, w = T.shape[:2]
            tx = (np.mod(p['v']['uv'][:, 0], 1) * (w - 1)).astype(int)
            ty = (np.mod(p['v']['uv'][:, 1], 1) * (h - 1)).astype(int)
            col = T[ty, tx, :3]; alpha = T[ty, tx, 3]
        sh = 0.55 + 0.85 * np.clip(NN @ L * 0.85 + 0.25, 0, 1)
        col = col * sh[:, None]
        # rasterize: barycentric grid per triangle, density by screen size
        a, b, cc = tri[:, 0], tri[:, 1], tri[:, 2]
        area = np.abs((px[b] - px[a]) * (py[cc] - py[a]) - (px[cc] - px[a]) * (py[b] - py[a])) / 2
        k = np.clip(np.sqrt(area) / 1.05, 2, 26).astype(int)
        # group triangles by k to vectorize
        for kk in np.unique(k):
            sel = np.where(k == kk)[0]
            if len(sel) == 0:
                continue
            bw = np.array([(i / kk, j / kk, 1 - i / kk - j / kk)
                           for i in range(kk + 1) for j in range(kk + 1 - i)], np.float32)
            t = tri[sel]
            def interp(arr):
                return np.einsum('bk,tkd->tbd', bw, arr[t]).reshape(-1, arr.shape[1])
            P = interp(np.c_[px, py, X[:, 2]])
            C = interp(col); A = interp(alpha[:, None])[:, 0]
            ix = P[:, 0].astype(int); iy = P[:, 1].astype(int)
            ok = (ix >= 0) & (ix < size) & (iy >= 0) & (iy < size) & (A > 0.45)
            ix, iy, dep, C = ix[ok], iy[ok], P[ok, 2], C[ok]
            lin = iy * size + ix
            order = np.argsort(-dep)  # far first
            lin, dep, C = lin[order], dep[order], C[order]
            zf = zb.reshape(-1); imf = img.reshape(-1, 3)
            take = dep < zf[lin]
            # painter within part + z test across parts: process far->near, keep if nearer than stored
            zf[lin[take]] = dep[take]
            imf[lin[take]] = C[take]
    Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8)).save(path)
    return path


if __name__ == '__main__':
    out = sys.argv[1]
    kw = dict(a.split('=', 1) for a in sys.argv[2:])
    fn = assemble_fixed if kw.get('fix') else assemble
    c = fn(kw.get('preset', 'mhp_ada'), kw.get('top'), kw.get('bottom'), kw.get('shoes'))
    render(c, out, size=int(kw.get('size', 700)), yaw=float(kw.get('yaw', 0)),
           build=float(kw.get('build', 0)), frame=int(kw.get('frame', 30)))
    print(out)
