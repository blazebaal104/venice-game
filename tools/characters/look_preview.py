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
TOP, BOTTOM, SHOES, OUTFIT, SKIN_BODY, SKIN_FACE, HAIR = 7, 8, 9, 10, 2, 1, 6


def _hair_role(tex):
    if '_beard_' in tex or '_goatee_' in tex:
        return 'beard'
    if '_mustache_' in tex:
        return 'mustache'
    return 'hair'


def swap_hair(c, preset, donor_id, tex, role=None):
    """Mirror ChrData.loadLook's hair/beard/moustache swap: drop the wearer's part
    in that role, transplant the donor part scaled per axis by the face bbox and
    anchored bbox-centre to bbox-centre (r12). tex=None removes the role
    (pass role='beard'/'mustache'/'hair' to say which)."""
    role = role or (_hair_role(tex) if tex else 'hair')
    if donor_id == preset:
        return c  # already wearing it (Kotlin early-return)
    c['parts'] = [p for p in c['parts']
                  if not (p['kind'] == HAIR and _hair_role(p['tex']) == role)]
    if not tex:
        return c
    d = read(os.path.join(ROOT, donor_id + '.chr'))
    part = next((p for p in d['parts'] if p['tex'] == tex), None)
    if part is None:
        raise ValueError('donor %s has no part %s' % (donor_id, tex))
    head, dhead = rest(c, 'head'), rest(d, 'head')

    def face_w(ch):
        f = next((p for p in ch['parts'] if p['kind'] == SKIN_FACE), None)
        if f is None:
            return 0.0
        x = f['v']['p'][:, 0]
        return float(x.max() - x.min())

    # per-axis face-bbox scale: heads differ mostly in width/depth, barely in
    # height (Asha->Bruce 1.44 x 1.31 x 1.02). The old uniform face-width ratio
    # clamped to 1.12 left most styles INSIDE a broad preset's scalp — bald
    # patches, "only 3 hairs apply" (Bhoom, build 176). Clamp is now just a
    # sanity rail, wide enough for the real preset range (0.71..1.51).
    def face_box(ch):
        f = next((q for q in ch['parts'] if q['kind'] == SKIN_FACE), None)
        if f is None:
            return None
        pos = f['v']['p']
        return pos.max(0) - pos.min(0)

    fb, dfb = face_box(c), face_box(d)
    if fb is not None and dfb is not None and (dfb > 0).all():
        k = np.clip(fb / dfb, 0.65, 1.60)
    else:
        k = np.ones(3)

    def face_centre(ch):
        f = next((q for q in ch['parts'] if q['kind'] == SKIN_FACE), None)
        if f is None:
            return None
        pos = f['v']['p']
        return (pos.max(0) + pos.min(0)) / 2.0

    # anchor on the face bbox centre, not the head joint: the joint sits at a
    # different height inside each head (Bruce faceTop-head 0.193 m vs donor
    # hair tops ~0.18 m over their joint), so joint-anchored hair sank into
    # tall scalps even at the right width. Bbox-to-bbox maps scalp to scalp.
    fc, dfc = face_centre(c), face_centre(d)
    anchor = fc if fc is not None else head
    danchor = dfc if dfc is not None else dhead
    p = copy.deepcopy(part)
    p['v']['p'] = (anchor + (p['v']['p'].astype(np.float64) - danchor) * k).astype(np.float32)
    if role in ('beard', 'mustache'):
        # facial-hair cards hug the DONOR's chin/cheeks; bbox scaling alone left
        # them inside a broader/flatter wearer's face (Lorenzo soulpatch strip
        # invisible on Bruce/Jorge/Aoi, Isaiah beard cheekless on Jorge — r13).
        # Push every card vertex out along the nearest face normal until it
        # clears the skin by 4 mm (cap 20 mm), like garment conform clearance.
        from scipy.spatial import cKDTree
        face = next((q for q in c['parts'] if q['kind'] == SKIN_FACE), None)
        if face is not None:
            fp = face['v']['p'].astype(np.float64)
            fn = face['v']['n'][:, :3].astype(np.float64) / 127.0
            fn /= np.maximum(1e-6, np.linalg.norm(fn, axis=1, keepdims=True))
            pos = p['v']['p'].astype(np.float64)
            _, idx = cKDTree(fp).query(pos)
            signed = np.einsum('ij,ij->i', pos - fp[idx], fn[idx])
            amt = np.clip(0.004 - signed, 0.0, 0.020)
            p['v']['p'] = (pos + fn[idx] * amt[:, None]).astype(np.float32)
    c['parts'].append(p)
    return c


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


def _centre_rings(pos, idxs, s, ua, la, ha, cap_f, f):
    """Centre sleeve rings on the arm axis, shift interpolated along arc
    length (round 12): per-3cm-bin step shifts tore panel shells apart at
    bin boundaries — the dark elbow slit sat exactly on a bin edge."""
    los = np.arange(0.0, 0.75, 0.03)
    shifts = np.zeros((len(los), 3)); have = np.zeros(len(los), bool)
    for i, lo in enumerate(los):
        ring = (s >= lo) & (s < lo + 0.03)
        if ring.sum() < 6: continue
        cent = pos[idxs[ring]].mean(axis=0)
        target_c, tang = arm_point(lo + 0.015, ua, la, ha)
        shift = (target_c - cent) * (cap_f if lo < 0.09 else f)
        shifts[i] = shift - tang * (shift @ tang); have[i] = True
    if not have.any(): return
    # fill empty bins from nearest filled, then interpolate per vertex
    for i in range(len(los)):
        if not have[i]:
            j = np.argmin(np.abs(np.where(have)[0] - i)); shifts[i] = shifts[np.where(have)[0][j]]
    for k in range(3):
        pos[idxs, k] += np.interp(s, los + 0.015, shifts[:, k])


_REGION_CACHE = {}


def region_of(jname):
    # called per-vertex (~90k/assembly); joint names repeat, cache the answer
    r = _REGION_CACHE.get(jname)
    if r is not None:
        return r
    r = _region_of(jname)
    _REGION_CACHE[jname] = r
    return r


def _adjacency(n, src, dst):
    """Sparse neighbour-sum matrix (duplicates count, like the old np.add.at
    loops but ~50x faster: add.at was 2.0s of a 6.6s profile). Returns
    (matrix, row_counts)."""
    from scipy.sparse import csr_matrix
    A = csr_matrix((np.ones(len(src)), (src, dst)), shape=(n, n))
    return A, np.asarray(A.sum(axis=1)).ravel()


def _smooth(field, A, cnt, iters, halve_isolated=False):
    """field = 0.5*field + 0.5*neighbour_mean, iters times. Same maths as the
    add.at loops it replaces, including their isolated-vert behaviour:
    triangle smoothing halved verts in no triangle, spatial smoothing left
    verts with no neighbour untouched."""
    near = cnt > 0
    inv = np.zeros(len(field))
    inv[near] = 1.0 / cnt[near]
    for _ in range(iters):
        avg = (A @ field) * inv[:, None]
        mixed = field * 0.5 + avg * 0.5
        field = mixed if halve_isolated else np.where(near[:, None], mixed, field)
    return field


def _tri_adjacency(n, tri):
    src = np.concatenate([tri[:, k] for k in range(3) for m in range(3) if m != k])
    dst = np.concatenate([tri[:, m] for k in range(3) for m in range(3) if m != k])
    return _adjacency(n, src, dst)


def _pair_adjacency(n, pairs):
    return _adjacency(n, np.concatenate([pairs[:, 0], pairs[:, 1]]),
                      np.concatenate([pairs[:, 1], pairs[:, 0]]))


def _boundary_edges(tri):
    """Edges used by exactly one triangle (was a Python dict loop over tris)."""
    e = np.concatenate([tri[:, [0, 1]], tri[:, [1, 2]], tri[:, [2, 0]]])
    e = np.sort(e, axis=1)
    uniq, counts = np.unique(e, axis=0, return_counts=True)
    return uniq[counts == 1]


def _weld_groups(raw_pos):
    """Groups of vertices at EXACTLY the same donor position: UV-seam splits.
    Every fitting stage moves verts by joint/normal/region, so seam twins
    drift apart — measured up to 57 mm at hems, 35 mm at cuffs on Celeste
    lngcuf (round 11). That separation IS the black inner-elbow triangles,
    the seam lines and the pointed side-hem flaps: holes between shells
    that were coincident in the donor. Welding the groups back together
    after every stage closes them at the root."""
    seen = {}
    for i, row in enumerate(raw_pos):
        seen.setdefault(row.tobytes(), []).append(i)
    return [np.array(g) for g in seen.values() if len(g) > 1]


def _weld(field, groups):
    """Average each coincident group (positions, or weight rows) in place."""
    for g in groups:
        field[g] = field[g].mean(axis=0)
    return field


def _region_of(jname):
    # fingers included (round 6): without them finger verts fell into 'torso' and
    # waistband/chest conform pulled toward the hands
    if jname.endswith('_l') and any(k in jname for k in ('arm','clavicle','hand','thumb','index','middle','ring','pinky')): return 'arm_l'
    if jname.endswith('_r') and any(k in jname for k in ('arm','clavicle','hand','thumb','index','middle','ring','pinky')): return 'arm_r'
    if jname.endswith('_l') and any(k in jname for k in ('thigh','calf','foot','ball')): return 'leg_l'
    if jname.endswith('_r') and any(k in jname for k in ('thigh','calf','foot','ball')): return 'leg_r'
    return 'torso'

def assemble_fixed(preset, top=None, bottom=None, shoes=None, hair=None):
    """Anchored fit + conform-to-body clearance + covered-skin hiding (mirrors the Kotlin fix).
    hair=(donor_preset, tex) borrows that hair/beard/moustache part, like loadLook;
    a list of such tuples (tex None + role as third item removes that role) applies
    several swaps, like loadLook's hair+beard+moustache sequence."""
    from scipy.spatial import cKDTree
    c = read(os.path.join(ROOT, preset + '.chr')); c = copy.deepcopy(c)
    if hair:
        for h in (hair if isinstance(hair, list) else [hair]):
            swap_hair(c, preset, h[0], h[1], h[2] if len(h) > 2 else None)
    pelvis = rest(c, 'pelvis'); neck = rest(c, 'neck_01')
    # wearer neck radius by angle (round 12): collar opening must sit on THIS
    # neck; a fixed cap left a black annulus at the sides/back on broad
    # presets and folded the ribbing on narrow ones
    neck_prof = np.full(24, 0.06)
    for sp in c['parts']:
        if sp['kind'] not in (1, SKIN_BODY): continue
        pp = sp['v']['p'].astype(np.float64)
        rel = pp[:, :2] - np.array([0.0, neck[1]])
        rad = np.hypot(rel[:, 0], rel[:, 1])
        m = (pp[:, 2] > neck[2] - 0.02) & (pp[:, 2] < neck[2] + 0.10) & (rad > 0.02) & (rad < 0.11)
        if m.any():
            ab = ((np.arctan2(rel[m, 1], rel[m, 0]) + np.pi) / (2 * np.pi) * 24).astype(int) % 24
            np.maximum.at(neck_prof, ab, rad[m])
    neck_prof = np.maximum(neck_prof, np.maximum(np.roll(neck_prof, 1), np.roll(neck_prof, -1)) * 0.92)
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
        be = _boundary_edges(tri)
        if len(be):
            A, cnt = _adjacency(len(pos), np.concatenate([be[:, 0], be[:, 1]]),
                                 np.concatenate([be[:, 1], be[:, 0]]))
            near = cnt > 0
            for _ in range(3):
                pos[near] += ((A @ pos)[near] / cnt[near, None] - pos[near]) * 0.25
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
    # round 12: hand/finger skin in the arm shell made cuffs conform to the
    # HAND surface (flared street12/lngcuf cuffs); sleeves answer to the arm
    _keep = np.array([not any(t in j for t in ('hand', 'thumb', 'index', 'middle', 'ring', 'pinky')) for j in sjnt])
    spos, snrm = spos[_keep], snrm[_keep]; sjnt = [j for j, k in zip(sjnt, _keep) if k]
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
            weld = _weld_groups(p['v']['p'])
            p['_weld'] = weld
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
                        # r12: ramp over the whole lower top stretched the hem
                        # band away from the body panel edge (wide light hoodie
                        # band, pointed panel flap). Translate the lower top
                        # uniformly; ramp only across the mid-torso.
                        f = np.clip((pelvis[2] + 0.30 - pos[:, 2]) / 0.20, 0, 1)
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
                    pos[band, 2] = hem_z + (pos[band, 2] - hem_z) * 0.35  # r12: max(...,0) flattened below-hem verts onto the line = pointed hoodie flap
                    # hem verts weighted to the thighs get dragged down in pose into a
                    # centre flap; pin the hem band to the pelvis joint
                    pelvis_idx = [i for i, (nm, _, _) in enumerate(d['joints']) if nm == 'pelvis']
                    if pelvis_idx:
                        pin = hem_band & (pos[:, 2] < pelvis[2] + 0.06)
                        p['v']['j'][pin] = pelvis_idx[0]
                        p['v']['w'][pin] = 0
                        p['v']['w'][pin, 0] = 255
            _weld(pos, weld)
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
            _weld(pos, weld)
            if p['kind'] == BOTTOM:
                # Waistband height cap (round 7): donor waistbands reach pelvis+0.15
                # and the old upward front-panel stretch pushed the fly panel in
                # FRONT of the top's recessed waist — the green centre spike through
                # every hem. Soft-compress above pelvis+0.03 so the band tops out
                # near pelvis+0.065, under the draped hem; layering pass below then
                # guarantees the top sits outside it.
                over = pos[:, 2] > pelvis[2] + 0.03
                pos[over, 2] = pelvis[2] + 0.03 + (pos[over, 2] - pelvis[2] - 0.03) * 0.30
            _weld(pos, weld)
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
                    # round 12: extending EVERY long cuff 4 cm stretched the
                    # cuff ribbing into a wide band (street12 black cuffs on
                    # every preset) and pushed lngcuf past the wrist. Only a
                    # cuff ending well short of the wrist gets a small reach;
                    # skin hiding already covers the skin boundary edge.
                    s_wrist = float(np.linalg.norm(la - ua) + np.linalg.norm(ha - la))
                    if send < float(np.linalg.norm(la - ua)) + 0.02: continue
                    if send > s_wrist - 0.07: continue
                    idxs = np.where(sel)[0]
                    ext = np.clip((s - (send - 0.08)) / 0.08, 0, 1) * 0.015
                    pos[idxs] += tang * ext[:, None]
            _weld(pos, weld)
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
                    # shoulder cap gentler: cap drapes over deltoid, not snapped
                    # to axis; r12 factors lower (full centring ballooned tube)
                    _centre_rings(pos, idxs, s, ua, la, ha, 0.25, 0.55)
            _weld(pos, weld)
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
                    tgt[armv] = np.maximum(tgt[armv], 0.011)  # r12: 24 mm over skin made a 95 mm-radius tube that folded at the elbow
                    # sleeves keep donor looseness (round 11): full pull-in
                    # shrank the sleeve panel edge away from the torso panel,
                    # opening a black slit at the inner elbow in arms-down pose
                    pull_frac[armv] = np.minimum(pull_frac[armv], 0.35)
                    # shoulder cap (round 10, Bhoom: "clipping in the shoulders"):
                    # torso-panel verts over the deltoid conformed to the torso
                    # shell (no deltoid surface) and pull-in shrank the cap onto
                    # the shoulder point; sleeve cap then intersected the panel
                    # in pose, opening black seam holes. Cap gets real clearance
                    # and is never pulled in.
                    shoulder = (pos[sel, 2] > neck[2] - 0.20) & (np.abs(pos[sel, 0]) > 0.10)
                    tgt[shoulder] = np.maximum(tgt[shoulder], 0.018)  # r12: cap ballooned/bunched on broad presets
                    pull_frac[shoulder] = 0.0
                amt = np.clip(tgt - clear, 0, 0.055)
                excess = clear - (tgt + 0.010)  # deadband: natural folds stay
                pull = np.where((excess > 0) & ((excess < 0.05) | (pull_frac >= 1.0)),
                                -np.minimum(excess * pull_frac, 0.07), 0.0)
                amt = np.where(amt > 0, amt, pull)
                if gid in ('fab_crewneck', 'fab_tshirt_3q', 'fab_tshirt_lngcuf'):
                    # round 12: collar ribbing must keep its donor shape.
                    # Conform pushed the flat crew band outward along its
                    # up-facing normal (z zeroed) and the annulus lift stood
                    # it up into a wavy mock-neck ring, even on donor-sized
                    # presets. No conform at the collar ring itself.
                    # r13: the exemption was a hard box (|x|<0.14, z>neck-0.10)
                    # re-zeroed after push smoothing, so the push field had a
                    # step at the box edge — Jorge/Bruce wore the band as a
                    # folded flap standing off the chest, sides raised like
                    # wings, with a dark slit under it. Feather by distance
                    # from the ring (below it / outside the neck profile)
                    # instead, and re-apply the same feather after smoothing.
                    rel = pos[sel, :2] - np.array([0.0, neck[1]])
                    rad = np.hypot(rel[:, 0], rel[:, 1])
                    ab = ((np.arctan2(rel[:, 1], rel[:, 0]) + np.pi) / (2 * np.pi) * 24).astype(int) % 24
                    feather = np.clip(np.maximum((neck[2] - 0.04 - pos[sel, 2]) / 0.10,
                                                 (rad - (neck_prof[ab] + 0.015)) / 0.06), 0, 1)
                    feather[greg[sel] != 'torso'] = 1.0
                    # pull-in feathered harder than push-out: Jorge's chest
                    # pull-in below the exempt band made the shelf/fold line
                    amt = amt * np.where(amt < 0, feather * feather, feather)
                ok = (dist < 0.22) & (clear > -0.06) & (amt != 0) & \
                     np.where(amt > 0, align > 0.0, align > 0.4)
                pv = gnrm[sel[ok]] * amt[ok, None]
                if p['kind'] != SHOES: pv[:, 2] = 0  # horizontal only: z push sawtoothed hems
                # collar: barely move near the neck, else the collar sinks/spreads
                collar = (greg[sel[ok]] == 'torso') & (pos[sel[ok], 2] > neck[2] - 0.15) & (np.abs(pos[sel[ok], 0]) < 0.12)
                pv[collar] *= 0.25
                pushv[sel[ok]] = pv
            tri = p['idx'].reshape(-1, 3)
            A, cnt = _tri_adjacency(len(pos), tri)
            pushv = _smooth(pushv, A, cnt, 4, halve_isolated=True)
            # spatial smoothing across shells: pocket flaps / cuff rolls are separate
            # shells whose verts got different pushes and tore away from the leg/sleeve
            # ("strappi"). Blend push of verts within 2 cm regardless of connectivity.
            from scipy.spatial import cKDTree as _ST
            pairs = _ST(pos).query_pairs(0.05, output_type='ndarray')
            if len(pairs):
                A, cnt = _pair_adjacency(len(pos), pairs)
                pushv = _smooth(pushv, A, cnt, 4)
            if gid in ('fab_crewneck', 'fab_tshirt_3q', 'fab_tshirt_lngcuf'):
                # smoothing leaks chest/shoulder push into the collar band;
                # re-apply the r13 feather (not a hard zero: that step was
                # the folded-flap fold line on Jorge/Bruce)
                rel = pos[:, :2] - np.array([0.0, neck[1]])
                rad = np.hypot(rel[:, 0], rel[:, 1])
                ab = ((np.arctan2(rel[:, 1], rel[:, 0]) + np.pi) / (2 * np.pi) * 24).astype(int) % 24
                feather = np.clip(np.maximum((neck[2] - 0.04 - pos[:, 2]) / 0.10,
                                             (rad - (neck_prof[ab] + 0.015)) / 0.06), 0, 1)
                feather[greg != 'torso'] = 1.0
                pushv = pushv * feather[:, None]
            pos = _weld(pos + pushv, weld)
            # Level hem/cuff edges: decimation + conform left boundary verts sawtoothed
            # in z ("ripped" edges, round-3 audit). Smooth ONLY boundary z toward the
            # neighbour average — full Laplacian shrank the garment onto the skin.
            if p['kind'] != SHOES:
                # round 7: 6 passes x 0.35 shrank boundary loops into scallops
                # (collar teeth, sleeve-hem notches in r6 zoom). Gentler, and the
                # collar barely moves.
                be = _boundary_edges(tri)
                if len(be):
                    A, cnt = _pair_adjacency(len(pos), be)
                    bf = np.full(len(pos), 0.22)
                    bf[pos[:, 2] > neck[2] - 0.12] = 0.08  # collar
                    # sleeve panel edges barely move either: boundary smoothing
                    # shrank the underarm panel edge inward and opened the
                    # black inner-elbow hole in pose (round 11)
                    bf[greg != 'torso'] = 0.08
                    near = cnt > 0
                    for _ in range(4):
                        pos[near] += ((A @ pos)[near] / cnt[near, None] - pos[near]) * bf[near, None]
            _weld(pos, weld)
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
                    _centre_rings(pos, idxs, s, ua, la, ha, 0.2, 0.35)
                    # wearer arm radius per bin from the body shell
                    arm_shell = spos[np.isin(np.array(sjnt), ['upperarm' + side, 'lowerarm' + side])]  # r12: hand/finger shell verts flared every cuff
                    if len(arm_shell) < 10: continue
                    ss, sclose, _ = arm_s(arm_shell, ua, la, ha)
                    srad = np.linalg.norm(arm_shell - sclose, axis=1)
                    s, close, tang = arm_s(pos[idxs], ua, la, ha)
                    radial = pos[idxs] - close
                    radial -= tang * np.einsum('ij,ij->i', radial, tang)[:, None]
                    dist = np.linalg.norm(radial, axis=1)
                    los = np.arange(0.0, 0.75, 0.03)
                    wants = np.zeros(len(los)); have_w = np.zeros(len(los), bool)
                    for i, lo in enumerate(los):
                        shell_ring = (ss >= lo - 0.015) & (ss < lo + 0.045)
                        if shell_ring.sum() < 4: continue
                        # cap bins get extra room so the sleeve cap clears the
                        # deltoid + torso panel seam in pose (round 10); elbow
                        # bins too — the inner-elbow panel overlap opens into a
                        # black hole when the arm hangs (round 11)
                        s_elbow = float(np.linalg.norm(la - ua))
                        # r12: p92 skin radius + 24 mm of bonuses in EVERY
                        # direction is what folded into dark elbow triangles;
                        # skin under the sleeve is hidden, 7 mm is enough
                        elbow_bonus = 0.004 * np.exp(-((lo + 0.015 - s_elbow) / 0.07) ** 2)
                        # r14: crewneck cap bins +12 mm — deltoid skin slit
                        # through the cap seam on every preset (detector
                        # 9-46 px, Bruce shoulder slits); long sleeves clean
                        _capb = 0.012 if gid == 'fab_crewneck' else 0.006
                        wants[i] = np.percentile(srad[shell_ring], 92) + 0.007 + \
                            (_capb if lo < 0.12 else 0.0) + elbow_bonus
                        have_w[i] = True
                    if have_w.any():
                        for i in range(len(los)):
                            if not have_w[i]:
                                j = np.where(have_w)[0][np.argmin(np.abs(np.where(have_w)[0] - i))]
                                wants[i] = wants[j]
                        want_v = np.interp(s, los + 0.015, wants)  # r12: no bin-edge step
                        grow = (dist < want_v) & (dist > 1e-4)
                        if grow.any():
                            push_amt = np.minimum(want_v[grow] - dist[grow], 0.035) * 0.9
                            pos[idxs[grow]] += radial[grow] / dist[grow, None] * push_amt[:, None]
                    # Medial sleeve expansion (round 11): unconditional push of
                    # medial sleeve verts toward the torso, profiled along the
                    # arm, closes the inner-elbow slit between sleeve panel
                    # edge and torso panel in arms-down pose. Radius-guarantee
                    # alone did not reach it (sleeve already wider than want).
                    s, close, tang = arm_s(pos[idxs], ua, la, ha)
                    radial = pos[idxs] - close
                    radial -= tang * np.einsum('ij,ij->i', radial, tang)[:, None]
                    dist = np.linalg.norm(radial, axis=1)
                    medial = (radial[:, 0] < -0.01) if ua[0] > 0 else (radial[:, 0] > 0.01)
                    prof = np.sin(np.clip((s - 0.06) / 0.42, 0, 1) * np.pi)
                    move = medial & (dist > 1e-4) & (prof > 0)
                    if move.any():
                        pos[idxs[move]] += radial[move] / dist[move, None] * \
                            (0.006 * prof[move])[:, None]  # r12: 18 mm medial push kinked the tube
            _weld(pos, weld)
            if p['kind'] == BOTTOM:
                # Leg radius guarantee (r13, same idea as the sleeve finish):
                # skin-tight donor bottoms (yoga on every preset, cargo on
                # Bruce) fitted INSIDE the calf skin — median tube radius
                # 0.029 vs skin 0.041 on Grace — because conform push-out
                # measures clearance to the nearest shell vert, which at the
                # shin is often the proxy bottom itself. Skin hiding masked
                # it except at the hem, where kept ankle skin patched beside
                # the tube and the hem read as a point (Grace yoga). Grow
                # the leg tube to skin radius + 6 mm per arc-length bin.
                gj3 = np.array(gjnt)
                for side in ('_l', '_r'):
                    th, ca, ft = rest(c, 'thigh' + side), rest(c, 'calf' + side), rest(c, 'foot' + side)
                    sel = np.isin(gj3, ['thigh' + side, 'calf' + side])
                    if sel.sum() < 10: continue
                    idxs = np.where(sel)[0]
                    leg_shell = spos[np.isin(np.array(sjnt), ['thigh' + side, 'calf' + side])]
                    if len(leg_shell) < 10: continue
                    ss, sclose, _ = arm_s(leg_shell, th, ca, ft)
                    srad = np.linalg.norm(leg_shell - sclose, axis=1)
                    s, close, tang = arm_s(pos[idxs], th, ca, ft)
                    radial = pos[idxs] - close
                    radial -= tang * np.einsum('ij,ij->i', radial, tang)[:, None]
                    dist = np.linalg.norm(radial, axis=1)
                    los = np.arange(0.0, 0.90, 0.03)
                    wants = np.zeros(len(los)); have_w = np.zeros(len(los), bool)
                    for i, lo in enumerate(los):
                        shell_ring = (ss >= lo - 0.015) & (ss < lo + 0.045)
                        if shell_ring.sum() < 4: continue
                        wants[i] = np.percentile(srad[shell_ring], 92) + 0.006
                        have_w[i] = True
                    if not have_w.any(): continue
                    for i in range(len(los)):
                        if not have_w[i]:
                            j = np.where(have_w)[0][np.argmin(np.abs(np.where(have_w)[0] - i))]
                            wants[i] = wants[j]
                    want_v = np.interp(s, los + 0.015, wants)
                    grow = (dist < want_v) & (dist > 1e-4)
                    if grow.any():
                        push_amt = np.minimum(want_v[grow] - dist[grow], 0.035) * 0.9
                        pos[idxs[grow]] += radial[grow] / dist[grow, None] * push_amt[:, None]
                _weld(pos, weld)
            if gid in ('fab_crewneck', 'fab_tshirt_3q', 'fab_tshirt_lngcuf'):
                # Collar annulus (round 11): the fitted collar opening is ~3 cm
                # wider than the wearer's neck; the annulus showed garment
                # interior as a black crescent front and back, and revealing
                # the neck skin under it poked skin patches through the chest
                # on broad presets. Pull the collar boundary ring in toward
                # the neck axis so the ribbing sits on the neck, fading out
                # below the collar line so the chest panel is untouched.
                sel = np.where((pos[:, 2] > neck[2] - 0.10) & (np.abs(pos[:, 0]) < 0.16) &
                               (greg == 'torso'))[0]
                if len(sel):
                    rel = pos[sel, :2] - np.array([0.0, neck[1]])
                    fade = np.clip((pos[sel, 2] - (neck[2] - 0.07)) / 0.05, 0, 1)
                    # r13: ELLIPTICAL cap. The r12 radial cap (neck profile
                    # + 8 mm in every direction) pulled the band's side
                    # points ~3 cm inward on broad presets — the opening's
                    # side point sits on the trapezius slope at |x| ~0.13,
                    # not on the neck cylinder — folding the band into a
                    # flap standing off the chest with dark slits where it
                    # tore away from the panel (Jorge). Cap x wide (side
                    # profile + 28 mm), y tight front/back, loosening
                    # below the ribbing so the chest is untouched.
                    ax = max(neck_prof[0], neck_prof[12]) + 0.028 + 0.020 * (1 - fade)
                    ay = np.where(rel[:, 1] < 0, neck_prof[6] - 0.012,
                                  neck_prof[18] + 0.002) + 0.020 * (1 - fade)
                    e = np.sqrt((rel[:, 0] / ax) ** 2 + (rel[:, 1] / ay) ** 2)
                    shrink = np.where(e > 1, 1.0 / np.maximum(e, 1e-6), 1.0)
                    scale = 1.0 + (shrink - 1.0) * fade
                    pos[sel, 0] = rel[:, 0] * scale
                    pos[sel, 1] = neck[1] + rel[:, 1] * scale
                    _weld(pos, weld)
                # Round 12: level the collar boundary ring along its own loop.
                # The annulus lift/shrink is per-vertex by z, so ring verts at
                # slightly different z moved by different amounts and the back
                # collar read as a wavy folded edge (Bruce/Jorge/Aoi zoom).
                be = _boundary_edges(tri)
                if len(be):
                    collar_v = (pos[:, 2] > neck[2] - 0.06) & (np.abs(pos[:, 0]) < 0.16)
                    pairs = be[collar_v[be].all(axis=1)]
                    if len(pairs):
                        A, cnt = _pair_adjacency(len(pos), pairs)
                        near = cnt > 0
                        # r13: xyz along the loop, gentle — z-only left xy
                        # teeth on the band edge (Jorge wings, Grace back);
                        # strong xy Laplacian shrank the ring into a fold
                        for _ in range(6):
                            pos[near] += ((A @ pos)[near] / cnt[near, None] - pos[near]) * 0.20
                        _weld(pos, weld)
                # r14: shoulder-slope z conform. Conform push is horizontal
                # only, so the tee's collar/shoulder slope kept the DONOR's
                # neck-to-shoulder drop: on Aoi/Walter the slope sat 1-3 cm
                # below the wearer's trapezius and skin trapezoids showed
                # above the panel (wide scoop, detector magenta); on Jorge
                # the band side points stood above his slope as wings.
                # Move up-facing collar/slope verts in z toward the wearer's
                # own-top shell surface at the same xy (+12 mm), capped both
                # ways, feathered out down the chest / past the shoulder.
                _pct, _clear, _cap, _drop = 92, 0.012, 0.045, 0.016
                _sh = spos[(sreg == 'torso') & (spos[:, 2] > neck[2] - 0.20) &
                           (spos[:, 2] < neck[2] + 0.07) & (np.abs(spos[:, 0]) < 0.24)]
                if len(_sh) > 20:
                    from scipy.spatial import cKDTree as _ZT
                    _tree = _ZT(_sh[:, :2])
                    _bnd = np.zeros(len(pos), bool)
                    _bnd[np.unique(_boundary_edges(tri))] = True
                    _rel = pos[:, :2] - np.array([0.0, neck[1]])
                    _rad = np.hypot(_rel[:, 0], _rel[:, 1])
                    # torso panel only: lifting arm-region cap verts too
                    # opened a skin slot at the panel/cap seam on Grace
                    _sel = np.where((greg == 'torso') & (pos[:, 2] > neck[2] - 0.17) &
                                    (pos[:, 2] < neck[2] + 0.03) & (_rad < 0.21) &
                                    ((gnrm[:, 2] > 0.20) | _bnd))[0]
                    if len(_sel):
                        _d, _i = _tree.query(pos[_sel, :2], k=16)
                        _dz = np.zeros(len(pos))
                        for _n, _v in enumerate(_sel):
                            _ok = _d[_n] < 0.045
                            if _ok.sum() < 4: continue
                            _top = np.percentile(_sh[_i[_n][_ok], 2], _pct)
                            _feather = np.clip((0.21 - _rad[_v]) / 0.06, 0, 1) * \
                                np.clip((pos[_v, 2] - (neck[2] - 0.17)) / 0.07, 0, 1)
                            _dz[_v] = np.clip(_top + _clear - pos[_v, 2], -_drop, _cap) * _feather
                        A, cnt = _tri_adjacency(len(pos), tri)
                        _raw = _dz.copy()
                        _dz = _smooth(_dz[:, None], A, cnt, 2, halve_isolated=True)[:, 0]
                        # smoothing dilutes the lift below the trapezius
                        # (skin slot at the slope seam); restore most of it
                        _dz[_sel] = np.maximum(_dz[_sel], _raw[_sel] * 0.85)
                        pos[:, 2] += _dz
                        _weld(pos, weld)
                        # lift peaks at the ring side points (shell there is
                        # neck skin): level the collar loop z along itself
                        _be = _boundary_edges(tri)
                        _cv = (pos[:, 2] > neck[2] - 0.08) & (np.abs(pos[:, 0]) < 0.17)
                        _pairs = _be[_cv[_be].all(axis=1)]
                        if len(_pairs):
                            A, cnt = _pair_adjacency(len(pos), _pairs)
                            _near = cnt > 0
                            for _ in range(4):
                                pos[_near, 2] += ((A @ pos)[_near, 2] / cnt[_near] -
                                                  pos[_near, 2]) * 0.25
                            _weld(pos, weld)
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
                    w_la = np.clip((s - (s_el - 0.09)) / 0.18, 0, 1)  # r12: 12 cm ramp creased the tube into a dark fold triangle; donor blends over ~24 cm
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
            if p['kind'] == BOTTOM and 'pelvis' in jidx:
                # Round 12: pelvis->thigh blend by height. Crotch/waist panel
                # was pelvis/spine-weighted, leg panels thigh-weighted; in pose
                # the seam stretched into Grace's pointy shorts flap and pushed
                # Bruce's cargo front through the tee hem. Redistribute the
                # pelvis+thigh mass on a z ramp (calf mass untouched).
                for side in ('_l', '_r'):
                    if 'thigh' + side not in jidx: continue
                    sel = ((pos[:, 0] < 0) == (side == '_r')) & (np.abs(pos[:, 0]) > 0.03) & \
                        (pos[:, 2] < pelvis[2] + 0.04)
                    if not sel.any(): continue
                    mass = W[sel, jidx['pelvis']] + W[sel, jidx['thigh' + side]]
                    w_th = np.clip((pelvis[2] + 0.02 - pos[sel, 2]) / 0.18, 0, 1)
                    W[sel, jidx['pelvis']] = mass * (1 - w_th)
                    W[sel, jidx['thigh' + side]] = mass * w_th
            if p['kind'] in (TOP, OUTFIT) and 'pelvis' in jidx and 'spine_02' in jidx:
                # Round 12: hem band was pinned 100% pelvis, body above spine;
                # pose bent the seam into Jorge's pointed hoodie back flap.
                sel = (np.abs(pos[:, 0]) < 0.30) & (pos[:, 2] > pelvis[2] - 0.10) & \
                    (pos[:, 2] < pelvis[2] + 0.16)
                if sel.any():
                    mass = W[sel, jidx['pelvis']] + W[sel, jidx['spine_02']]
                    w_sp = np.clip((pos[sel, 2] - (pelvis[2] - 0.06)) / 0.18, 0, 1)
                    W[sel, jidx['pelvis']] = mass * (1 - w_sp)
                    W[sel, jidx['spine_02']] = mass * w_sp
            _weld(W, weld)  # seam twins must skin identically or they tear in pose
            from scipy.spatial import cKDTree as _WT
            wpairs = _WT(pos).query_pairs(0.06, output_type='ndarray')  # r12: panel shells gap at the elbow in pose; bind wider
            if len(wpairs):
                A, cnt = _pair_adjacency(len(pos), wpairs)
                W = _weld(_smooth(W, A, cnt, 3), weld)  # r12, see above
                # Round 12: spatial weight smoothing blends across the crotch
                # (and armpit): inner-shorts verts carried opposite-thigh
                # weight and posed into a pointy flap. Move cross-side limb
                # mass back to this side's joint.
                for base in ('thigh', 'calf', 'foot', 'upperarm', 'lowerarm', 'hand', 'clavicle'):
                    li, ri = jidx.get(base + '_l'), jidx.get(base + '_r')
                    if li is None or ri is None: continue
                    left = pos[:, 0] > 0.005; right = pos[:, 0] < -0.005
                    W[left, li] += W[left, ri]; W[left, ri] = 0
                    W[right, ri] += W[right, li]; W[right, li] = 0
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
                A, cnt = _tri_adjacency(len(pos), tri)
                push = _smooth(push, A, cnt, 3, halve_isolated=True)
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
                q['v']['p'] = _weld(pos, q.get('_weld', [])).astype(np.float32)
    # Tee hem edge levelling (round 7): boundary verts still waved +-1 cm after
    # conform/smoothing, reading as teeth over the waistband at zoom. Pull the
    # boundary loop itself to the hem line; interior drape untouched.
    for q in _tops if _bots else []:
        if q.get('garment') not in ('fab_crewneck', 'fab_tshirt_3q', 'fab_tshirt_lngcuf',
                                    'fab_hoodie', 'fab_shirt_02', 'fab_street12'):
            continue
        pos = q['v']['p'].astype(np.float64)
        tri = q['idx'].reshape(-1, 3)
        boundary = np.zeros(len(pos), bool)
        boundary[np.unique(_boundary_edges(tri))] = True
        hem_edge = boundary & (pos[:, 2] < pelvis[2] - 0.01) & (np.abs(pos[:, 0]) < 0.36)
        if not hem_edge.any(): continue
        # tees level to the hem line; hoodie/shirt/jacket (r12) level to their
        # own median hem height — the wide light hoodie band + pointed flap
        # was boundary verts waving +-2 cm around the band
        target_z = pelvis[2] - 0.045 if q.get('garment') in \
            ('fab_crewneck', 'fab_tshirt_3q', 'fab_tshirt_lngcuf') else \
            float(np.median(pos[hem_edge, 2]))
        pos[hem_edge, 2] += (target_z - pos[hem_edge, 2]) * 0.8
        q['v']['p'] = _weld(pos, q.get('_weld', [])).astype(np.float32)
    # Boots tuck (round 12): jeans/cargo leg surface sat OUTSIDE the boot
    # shaft at the sides/back — the teal specks on boots were jeans poking
    # through (boot texture has no teal). Tuck the pant leg inside any tall
    # shoe, fading out above the shaft top.
    _shoes = [q for q in cover_parts if q['kind'] == SHOES]
    if _shoes and _bots:
        shoe_top = max(float(q['v']['p'][:, 2].max()) for q in _shoes)
        if shoe_top > 0.14:
            shoe_pos = np.concatenate([q['v']['p'].astype(np.float64) for q in _shoes])
            for q in _bots:
                pos = q['v']['p'].astype(np.float64)
                for side in ('_l', '_r'):
                    calf = rest(c, 'calf' + side)
                    sel = ((pos[:, 0] < 0) == (calf[0] < 0)) & (pos[:, 2] < shoe_top + 0.10)
                    if not sel.any(): continue
                    fade = np.clip((shoe_top + 0.10 - pos[sel, 2]) / 0.08, 0, 1)  # full tuck at shaft top, out by +10 cm
                    k = 1.0 - 0.40 * fade  # r12: 20% left jeans on the shaft wall
                    pos[sel, 0] = calf[0] + (pos[sel, 0] - calf[0]) * k
                    pos[sel, 1] = calf[1] + (pos[sel, 1] - calf[1]) * k
                    # r13: scaling about the calf axis barely moves the
                    # MEDIAL jeans wall (it sits ~2 cm from the axis), so on
                    # Celeste/Grace it stayed coincident with the boot's
                    # medial shaft wall and showed as a teal drip down the
                    # inner boot. Cap the pant-leg radius at the shoe's own
                    # shaft radius profile (per angle, from the shoe verts
                    # above the foot) minus 7 mm, fading out above the shaft.
                    sp = shoe_pos[((shoe_pos[:, 0] < 0) == (calf[0] < 0)) &
                                  (shoe_pos[:, 2] > 0.09) & (shoe_pos[:, 2] < shoe_top + 0.01)]
                    if len(sp) < 24: continue
                    srel = sp[:, :2] - calf[:2]
                    srad = np.hypot(srel[:, 0], srel[:, 1])
                    sab = ((np.arctan2(srel[:, 1], srel[:, 0]) + np.pi) / (2 * np.pi) * 24).astype(int) % 24
                    prof = np.full(24, np.nan)
                    for i in range(24):
                        if (sab == i).sum() >= 3:
                            prof[i] = np.percentile(srad[sab == i], 20)
                    if np.isnan(prof).all(): continue
                    known = np.where(~np.isnan(prof))[0]
                    for i in range(24):  # fill empty bins from nearest known
                        if np.isnan(prof[i]):
                            j = known[np.argmin(np.minimum(np.abs(known - i),
                                                            24 - np.abs(known - i)))]
                            prof[i] = prof[j]
                    idxs = np.where(sel)[0]
                    rel = pos[idxs, :2] - calf[:2]
                    rad = np.hypot(rel[:, 0], rel[:, 1])
                    ab = ((np.arctan2(rel[:, 1], rel[:, 0]) + np.pi) / (2 * np.pi) * 24).astype(int) % 24
                    cap = prof[ab] - 0.018  # r14: 7mm left a teal triangle on Celeste inner boot q3
                    cap_fade = np.clip((shoe_top + 0.06 - pos[idxs, 2]) / 0.06, 0, 1)
                    over = (rad > cap) & (rad > 1e-6)
                    if over.any():
                        new_rad = rad.copy()
                        new_rad[over] = rad[over] + (cap[over] - rad[over]) * cap_fade[over]
                        pos[idxs, 0] = calf[0] + rel[:, 0] / np.maximum(rad, 1e-6) * new_rad
                        pos[idxs, 1] = calf[1] + rel[:, 1] / np.maximum(rad, 1e-6) * new_rad
                q['v']['p'] = _weld(pos, q.get('_weld', [])).astype(np.float32)
    # Bottom hem loop levelling (round 12): shorts hem boundary waved into a
    # pointy inner flap on Grace; smooth boundary z along its own loop.
    for q in _bots:
        pos = q['v']['p'].astype(np.float64)
        tri = q['idx'].reshape(-1, 3)
        be = _boundary_edges(tri)
        if not len(be): continue
        low = pos[:, 2] < pelvis[2] - 0.15
        pairs = be[low[be].all(axis=1)]
        if not len(pairs): continue
        A, cnt = _pair_adjacency(len(pos), pairs)
        near = cnt > 0
        for _ in range(6):
            pos[near, 2] += ((A @ pos)[near, 2] / cnt[near] - pos[near, 2]) * 0.30
        # r13: ankle hem boundary still waved into pointy teeth over the
        # ankle (Grace/Celeste yoga point down the shin). Level the low
        # boundary loop to its own per-side median z, like the tee hem;
        # only verts already near that median move, so inseam boundary
        # verts running up the leg are untouched.
        bnd = np.unique(be)
        low_bnd = bnd[pos[bnd, 2] < 0.22]
        for sgn in (1, -1):
            side_v = low_bnd[(pos[low_bnd, 0] * sgn) > 0]
            if len(side_v) < 6: continue
            # percentile, not median: inseam boundary verts run up the leg
            # and dragged the median above the hem, so nothing levelled
            med = float(np.percentile(pos[side_v, 2], 20))
            mv = side_v[np.abs(pos[side_v, 2] - med) < 0.04]
            pos[mv, 2] += (med - pos[mv, 2]) * 0.8
        q['v']['p'] = _weld(pos, q.get('_weld', [])).astype(np.float32)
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
        # triangle edges once, not per candidate ray (covered() was half the
        # assembly profile; the dead centroid call below was half of that)
        gt0 = gtris[:, 0]
        ge1 = gtris[:, 1] - gt0; ge2 = gtris[:, 2] - gt0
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
            e1 = ge1[ti]; e2 = ge2[ti]
            d = nrms[pi]
            pv = np.cross(d, e2)
            det = np.einsum('ij,ij->i', e1, pv)
            ok = np.abs(det) > 1e-9
            pi, ti, e1, e2, d, pv, det = pi[ok], ti[ok], e1[ok], e2[ok], d[ok], pv[ok], det[ok]
            inv = 1.0 / det
            tv = pts[pi] - gt0[ti]
            u = np.einsum('ij,ij->i', tv, pv) * inv
            qv = np.cross(tv, e1)
            v_ = np.einsum('ij,ij->i', d, qv) * inv
            t_ = np.einsum('ij,ij->i', e2, qv) * inv
            hit = (u >= -0.02) & (v_ >= -0.02) & (u + v_ <= 1.02) & (t_ > t_min) & (t_ < 0.06)
            out[pi[hit]] = True
            return out

        # sleeve hem arc-length per side, once (was recomputed for every skin
        # part, twice each: hide pass + unhide pass)
        _top_parts = [q for q in cover_parts if q['kind'] in (TOP, OUTFIT)]
        sleeve_send = {}
        for side in ('_l', '_r'):
            ua, la, ha = rest(c, 'upperarm' + side), rest(c, 'lowerarm' + side), rest(c, 'hand' + side)
            send = 0.0
            for q in _top_parts:
                qj = [c['joints'][i][0] for i in q['v']['j'][np.arange(len(q['v'])), np.argmax(q['v']['w'], axis=1)]]
                sel = np.isin(qj, ['upperarm' + side, 'lowerarm' + side])
                if sel.sum() > 10:
                    send = max(send, np.percentile(arm_s(q['v']['p'][sel].astype(np.float64), ua, la, ha)[0], 98))
            sleeve_send[side] = send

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
                    send = sleeve_send[side]
                    sel = np.isin(jnames, ['upperarm' + side, 'lowerarm' + side])
                    if sel.any() and send > 0:
                        s, _, _ = arm_s(spos2[sel], ua, la, ha)
                        idxs = np.where(sel)[0]
                        bridge = 0.06 if send > 0.30 else 0.012  # r14: 25mm bridge kept deltoid triangles slitting the crewneck cap seam
                        hidden[idxs[s < send - bridge]] = True
                # both skin parts: body skin also carries clavicle/spine_04
                # shoulder verts that specked through the cap seam (round 10)
                hidden |= np.isin(jnames, ['spine_04', 'clavicle_l', 'clavicle_r'])
            bot_hem_z = 0.15
            if bot_parts:
                bot_hem_z = min(np.percentile(q['v']['p'][:, 2], 2) for q in bot_parts)
                leg = np.array([any(t in j for t in ('thigh', 'calf')) for j in jnames])
                hidden |= leg & (spos2[:, 2] > max(bot_hem_z + 0.02, min(0.15, bot_hem_z + 0.06)))  # ankle skin continues into pant leg
            hidden &= ~extremity
            # ankle/cuff skin must survive ray hiding too, else sawtooth teeth at hems
            # r13: the unhide stopped at z=0.15 whatever the hem height, so
            # cargo (hem ~0.16) over hightops (top ~0.125) left a black
            # band of dropped skin between cuff and shoe. Bare leg below
            # the hem edge is legitimately visible down to the shoe:
            # unhide up to the hem (capped, so shorts don't unhide thigh).
            leg2 = np.array([any(t in j for t in ('thigh', 'calf')) for j in jnames])
            # r13b: unhide only just above the hem — fixed z<0.15 kept calf
            # skin above a low yoga hem (0.095) where it sits outside the
            # tube, reading as skin patches + a pointy hem (Grace)
            hidden[leg2 & (spos2[:, 2] < min(max(bot_hem_z + 0.02, 0.12), 0.30))] = False
            # r13: front-ankle/instep skin (foot joint, z>0.09) was ray-hidden
            # by flipflop straps / flats uppers and its triangles dropped —
            # the black star at the ankle. Never ray-hide it where it is
            # actually bare: open shoe, or above the shoe's top edge. (Inside
            # a boot shaft the medial ankle skin is WIDER than the shaft
            # wall — unhiding there put a skin patch through Grace's boot.)
            _open_shoe = any(q['kind'] == SHOES and q.get('garment') in
                             ('fab_flipflops', 'fab_flats') for q in cover_parts)
            _shoe_top = max([float(q['v']['p'][:, 2].max()) for q in cover_parts
                             if q['kind'] == SHOES] or [0.0])
            hidden[foot & (spos2[:, 2] > 0.09) &
                   (_open_shoe | (spos2[:, 2] > _shoe_top - 0.01))] = False
            # round 12: triangles crossing the unhide boundary were dropped
            # (1-hidden rule), leaving black star holes at the ankle with
            # flats/flipflops where nothing covers the edge. Protect the ring.
            # r13: ring covers foot verts too and applies under any shoe
            # below the hem, not only open shoes (cargo+hightop gap). Bounds
            # stay TIGHT: skin triangles are big, and a loose ring kept
            # calf/toe triangles that patched through yoga legs and shoes.
            ankle_protect = (leg2 | (foot & (spos2[:, 2] > 0.07) &
                                     (_open_shoe | (spos2[:, 2] > _shoe_top - 0.01)))) & \
                (spos2[:, 2] < min(0.17, bot_hem_z + 0.04)) & \
                (_open_shoe | (spos2[:, 2] < bot_hem_z + 0.03))
            ankle_ok = (spos2[:, 2] > (0.04 if _open_shoe else _shoe_top - 0.03)) & \
                (spos2[:, 2] < min(0.20 if _open_shoe else 0.24, bot_hem_z + 0.08))
            arm_protect = np.zeros(len(spos2), bool)
            arm_ok = np.ones(len(spos2), bool)
            if top_parts:
                for side in ('_l', '_r'):
                    ua, la, ha = rest(c, 'upperarm' + side), rest(c, 'lowerarm' + side), rest(c, 'hand' + side)
                    send = sleeve_send[side]
                    sel = np.isin(jnames, ['upperarm' + side, 'lowerarm' + side])
                    if sel.any() and send > 0:
                        sv, _, _ = arm_s(spos2[sel], ua, la, ha)
                        idxs = np.where(sel)[0]
                        bridge = 0.06 if send > 0.30 else 0.012
                        hidden[idxs[sv > send - bridge]] = False
                        arm_protect[idxs[sv > send - bridge]] = True
                        arm_ok[idxs[sv <= send - bridge - (0.10 if send > 0.30 else 0.07)]] = False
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
            # Collar skin (round 11): the unconditional spine_04/clavicle hiding
            # + ray hiding also removed the neck skin INSIDE the collar opening,
            # leaving a black crescent between neck and collar, front and back
            # (a hole to the garment interior). Neck skin above the collar line,
            # near the axis, is legitimately visible — protect it and the ring
            # of triangles below it, like the hand rule.
            # tee tops only: hoodie/shirt/jacket collars cover the neck
            # themselves, and protecting there poked skin specks through
            # them (clip_audit magenta, round 11 detector run)
            # r13 root cause of the remaining crescent: the back/side neck
            # skin is spine_04/clavicle-weighted, not neck_01, so the r12
            # neck_01-only protect never kept it — kept skin started
            # ~3 cm above the collar back edge (Bruce/Jorge/Grace/Aoi).
            # Protect by POSITION instead: skin inside the collar opening
            # (radius within the wearer's neck profile + 10 mm, above
            # neck-1.2 cm), whatever joint it carries. Bounds stay tight:
            # trapezius/chest skin sits ABOVE the fitted panel surface, so
            # a loose ring kept whole shoulder triangles that patched
            # through the shirt (first r13 attempt, every preset).
            tee_top = top in ('fab_crewneck', 'fab_tshirt_3q', 'fab_tshirt_lngcuf')
            _rel = spos2[:, :2] - np.array([0.0, neck[1]])
            _rad = np.hypot(_rel[:, 0], _rel[:, 1])
            _ab = ((np.arctan2(_rel[:, 1], _rel[:, 0]) + np.pi) / (2 * np.pi) * 24).astype(int) % 24
            # elliptical bounds matching the collar cap ellipse: the band's
            # side points sit on the trapezius at |x| ~0.13, and the skin
            # between neck and band point must survive or the wing floats
            # over a see-through gap (Jorge). Skin kept outside the ellipse
            # patches over the panel slope (Bruce/Aoi, first r13 attempt).
            _ax = max(neck_prof[0], neck_prof[12]) + 0.028
            _ay = np.where(_rel[:, 1] < 0, neck_prof[6] - 0.012, neck_prof[18] + 0.002)
            _e = np.sqrt((_rel[:, 0] / _ax) ** 2 + (_rel[:, 1] / _ay) ** 2)
            # front sector tighter: chest skin sits above the panel slope
            # and patches through it (Aoi); side/back trapezius skin is
            # legitimately inside the opening
            # r14: front-SIDE sector counts as front — the loose side bounds
            # kept trapezius triangles that slotted through the slope seam
            _front = (_rel[:, 1] < -0.03) | ((_rel[:, 1] < 0.01) & (np.abs(spos2[:, 0]) > 0.05))
            # r14: tighter ellipse — slope now z-conforms to the trapezius,
            # so kept skin only needs to fill the neck opening itself; the
            # r13 bounds kept slope triangles that slotted through the
            # panel/cap seam (Aoi/Walter) and dripped below the back band
            protect = tee_top & (np.abs(spos2[:, 0]) < 0.10) & \
                np.where(_front, (spos2[:, 2] > neck[2] - 0.01) & (_e < 0.78),
                         (spos2[:, 2] > neck[2] - 0.02) & (_e < 0.82))
            # r14: clavicle slope triangles outside the opening slot
            # through the panel/cap seam even after z-conform (Aoi/Walter);
            # drop them — the panel behind covers the hole on clean presets
            _slot = tee_top & (np.abs(spos2[:, 0]) > 0.075) & \
                (spos2[:, 2] < neck[2] + 0.005) & (spos2[:, 2] > neck[2] - 0.12)  # any y: back slope too; z bound or it eats leg skin
            protect &= ~_slot
            hidden[protect] = False
            hidden[_slot] = True
            ring_ok = (np.abs(spos2[:, 0]) < 0.12) & \
                np.where(_front, (spos2[:, 2] > neck[2] - 0.018) & (_e < 0.88),
                         (spos2[:, 2] > neck[2] - 0.035) & (_e < 0.94)) & ~_slot
            tri = skin_part['idx'].reshape(-1, 3)
            # No erosion (round 5): eroding left the specks clip_audit counts. The
            # region-full hidden set ends under garment hems/cuffs, which cover the edge.
            # (Round 11: the old centroid ray-cast result was never used — dead
            # work, half of covered()'s cost. Removed; output unchanged.)
            n_hidden = hidden[tri].sum(axis=1)
            keep = ~(n_hidden >= 1)  # round 6: 1-hidden tris left shoulder specks
            keep |= extremity[tri].any(axis=1)  # never sever the hand from the wrist
            keep |= protect[tri].any(axis=1) & ring_ok[tri].all(axis=1)  # neck ring in collar
            keep |= ankle_protect[tri].any(axis=1) & ankle_ok[tri].all(axis=1)  # ankle ring (r12)
            keep |= arm_protect[tri].any(axis=1) & arm_ok[tri].all(axis=1)  # cuff ring (r12)
            skin_part['idx'] = tri[keep].reshape(-1)
            # r13: skin two-sided. The black star at the ankle (flats/
            # flipflops) and the wrist speck were not dropped triangles:
            # ankle/wrist crease triangles fold back-facing in pose and
            # single-sided skin culled them into a star hole. Garments
            # already render two-sided for the same reason.
            skin_part['flags'] |= 8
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
