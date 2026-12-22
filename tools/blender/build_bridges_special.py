# exec()d by build_bridges.py: the three special bridges, modelled from photographs / published dimensions

def spire(cx, cy, z0, h=2.7, w=0.30):
    """Ponte delle Guglie obelisk: moulded pedestal, stepped neck, tall square pyramid, ball finial"""
    bx(cx - w * 1.35, cx + w * 1.35, cy - w * 1.35, cy + w * 1.35, z0, z0 + 0.35, "stone")
    bx(cx - w * 1.05, cx + w * 1.05, cy - w * 1.05, cy + w * 1.05, z0 + 0.35, z0 + 1.05, "ashlar")
    bx(cx - w * 1.2, cx + w * 1.2, cy - w * 1.2, cy + w * 1.2, z0 + 1.05, z0 + 1.20, "stone")
    pyramid(cx, cy, z0 + 1.20, w * 0.95, w * 0.95, h - 1.35, "stone")
    blob(V(cx, cy, z0 + h - 0.05), 0.09, 0.09, 0.09, "stone", 6, 4)

def mascaron(x, y, z, sg, s=1.0):
    """carved head on the keystone: block with brow, nose and chin"""
    bx(x - 0.22 * s, x + 0.22 * s, y if sg > 0 else y - 0.16 * s, y + 0.16 * s if sg > 0 else y, z - 0.30 * s, z + 0.30 * s, "slab")
    bx(x - 0.05 * s, x + 0.05 * s, y + (0.16 * s if sg > 0 else -0.24 * s), y + (0.24 * s if sg > 0 else -0.16 * s), z - 0.10 * s, z + 0.12 * s, "slab")

def build_guglie():
    A = Arch(22.0, 6.2, 2.95, abut=1.9, t=0.72, springz=0.45, plateau=0.18, tread=0.38, riser=0.16)
    new_part()
    for sg in (-1, 1):
        A.spandrel(sg, "ashlar", 0.0)
        A.ring(sg, "ring", w=0.46, proud=0.06)
        mascaron(0.0, sg * (A.W / 2 + 0.06), A.intr(0) + 0.34, sg, 1.1)
        for x in (-A.S * 0.5, A.S * 0.5): mascaron(x, sg * (A.W / 2 + 0.02), A.intr(x) + 0.30, sg, 0.55)      # smaller gargoyle masks
        xs = xs_dense(-A.hl, A.hl, 0.4)                                                                           # cornice under the balustrade
        for a, b in zip(xs[:-1], xs[1:]):
            tbox(a, b, sg * A.W / 2 - (0 if sg < 0 else 0.12), sg * A.W / 2 + (0.12 if sg > 0 else 0), A.raw(a) - 0.24, A.raw(b) - 0.24, A.raw(a) + 0.02, A.raw(b) + 0.02, "stone")
    A.intrados("brick2"); A.ends("ashlar")
    A.deck("tread", "nosing")
    balustrade(A, ph=1.0, pillar_every=2.8)
    for sg in (-1, 1):                         # the four guglie, on the end pillars of the parapets
        for sx in (-1, 1): spire(sx * (A.hl - 0.45), sg * (A.W / 2 - 0.16), A.raw(sx * A.hl) + 0.0, h=3.4, w=0.34)
    # metal handrails along the steps (1987 restoration)
    for y in (-1.0, 1.0):
        xs = xs_dense(-A.hl + 0.6, A.hl - 0.6, 0.4)
        for a, b in zip(xs[:-1], xs[1:]):
            tbox(a, b, y - 0.025, y + 0.025, A.raw(a) + 0.9, A.raw(b) + 0.9, A.raw(a) + 0.95, A.raw(b) + 0.95, "iron")
        for x in xs_dense(-A.hl + 0.6, A.hl - 0.6, 1.6): bx(x - 0.025, x + 0.025, y - 0.025, y + 0.025, A.raw(x), A.raw(x) + 0.95, "iron")
    return end_part("b_guglie", 1.3), dict(L=22.0, W=6.2, long=False, height=6.2, low=True, look_z=1.5)

def build_scalzi():
    L, W, R = 40.0, 9.0, 5.65
    A = Arch(L, W, R, abut=2.6, t=1.05, springz=0.50, plateau=0.22, tread=0.46, riser=0.15)
    new_part()
    for sg in (-1, 1):
        A.spandrel(sg, "ashlar", 0.0)
        A.ring(sg, "ring", w=0.62, proud=0.07)
        xs = xs_dense(-A.hl, A.hl, 0.5)
        for a, b in zip(xs[:-1], xs[1:]):                  # heavy string course / cornice
            tbox(a, b, sg * W / 2 - (0 if sg < 0 else 0.2), sg * W / 2 + (0.2 if sg > 0 else 0), A.raw(a) - 0.24, A.raw(b) - 0.24, A.raw(a) + 0.02, A.raw(b) + 0.02, "stone")
        for sx in (-1, 1):                                  # rusticated abutment pilasters flanking the arch
            px = sx * (A.S + 0.1)
            bx(px - 0.6, px + 0.6, sg * W / 2 - (0.0 if sg < 0 else 0.0) - (0.14 if sg < 0 else 0), sg * W / 2 + (0.14 if sg > 0 else 0), -0.6, A.raw(px) - 0.4, "ashlar")
    A.intrados("vault"); A.ends("ashlar")
    A.deck("tread", "nosing")
    balustrade(A, ph=1.15, pillar_every=4.0)
    # large end blocks with a pyramidal cap on each parapet end (stone, like the real bridge ends)
    for sg in (-1, 1):
        for sx in (-1, 1):
            x = sx * (A.hl - 0.55); y = sg * (W / 2 - 0.25); z = A.raw(sx * A.hl)
            bx(x - 0.45, x + 0.45, y - 0.32, y + 0.32, z, z + 1.0, "ashlar")
            bx(x - 0.5, x + 0.5, y - 0.37, y + 0.37, z + 1.0, z + 1.12, "stone")
            pyramid(x, y, z + 1.12, 0.40, 0.30, 0.38, "stone")
    # central iron handrails on the long flights
    for y in (-2.25, 2.25):
        xs = xs_dense(-A.hl + 0.8, A.hl - 0.8, 0.5)
        for a, b in zip(xs[:-1], xs[1:]):
            tbox(a, b, y - 0.025, y + 0.025, A.raw(a) + 0.88, A.raw(b) + 0.88, A.raw(a) + 0.93, A.raw(b) + 0.93, "iron")
        for x in xs_dense(-A.hl + 0.8, A.hl - 0.8, 2.0): bx(x - 0.025, x + 0.025, y - 0.025, y + 0.025, A.raw(x), A.raw(x) + 0.93, "iron")
    return end_part("b_scalzi", 1.8), dict(L=L, W=W, long=False, height=8.0, lens=38, low=True, look_z=3.0)

def build_costituzione():
    """Calatrava bridge: 80 m steel arch, deck flares from 9.4 m (crown) to 17.7 m (abutments), low wide steps alternating
    Istrian stone and lit glass treads, glass parapets with a bronze handrail, abutments clad in Istrian stone"""
    L = 80.0; hl = L / 2; WMAX, WMIN = 17.7, 9.4
    A = Arch(L, WMAX, 6.4, abut=4.2, t=1.35, springz=0.6, plateau=0.20, tread=0.55, riser=0.12)
    wf = lambda x: WMIN + (WMAX - WMIN) * (abs(x) / hl) ** 2.4
    new_part()
    n = int(math.ceil(L / A.tread)); xs = [-hl + L * i / n for i in range(n + 1)]
    zs = [A.zq((a + b) / 2) for a, b in zip(xs[:-1], xs[1:])]
    for k, (a, b) in enumerate(zip(xs[:-1], xs[1:])):
        wa, wb = wf(a), wf(b); z = zs[k]
        m = "glass" if k % 2 else "tread"
        qd(V(a, -wa / 2, z), V(b, -wb / 2, z), V(b, wb / 2, z), V(a, wa / 2, z), m, (0, 0, 1))
        if k + 1 < len(zs) and abs(zs[k + 1] - z) > 0.01:
            lo, hi = sorted((z, zs[k + 1])); sgn = 1 if z > zs[k + 1] else -1
            qd(V(b, -wb / 2, lo), V(b, wb / 2, lo), V(b, wb / 2, hi), V(b, -wb / 2, hi), "steel_brown", (sgn, 0, 0))
        # soffit plate + fascia
        qd(V(a, -wa / 2, A.raw(a) - 0.55), V(b, -wb / 2, A.raw(b) - 0.55), V(b, wb / 2, A.raw(b) - 0.55), V(a, wa / 2, A.raw(a) - 0.55), "steel_brown", (0, 0, -1))
        for sg in (-1, 1):
            qd(V(a, sg * wa / 2, A.raw(a) - 0.55), V(b, sg * wb / 2, A.raw(b) - 0.55), V(b, sg * wb / 2, A.raw(b) + 0.03), V(a, sg * wa / 2, A.raw(a) + 0.03), "steel_brown", (0, sg, 0))
    # abutments: Istrian stone blocks under the first / last 4.2 m
    for sx in (-1, 1):
        for sg in (-1, 1):
            xa = [sx * hl, sx * (hl - A.hl + A.S)] if False else None
        x0, x1 = (hl - 4.2, hl) if sx > 0 else (-hl, -hl + 4.2)
        xs2 = xs_dense(x0, x1, 0.7)
        for sg in (-1, 1):
            for a, b in zip(xs2[:-1], xs2[1:]):
                qd(V(a, sg * wf(a) / 2, -1.0), V(b, sg * wf(b) / 2, -1.0), V(b, sg * wf(b) / 2, A.raw(b) - 0.55), V(a, sg * wf(a) / 2, A.raw(a) - 0.55), "ashlar", (0, sg, 0))
        qd(V(sx * hl, -WMAX / 2, -1.0), V(sx * hl, WMAX / 2, -1.0), V(sx * hl, WMAX / 2, G), V(sx * hl, -WMAX / 2, G), "ashlar", (sx, 0, 0))
        sxi = sx * (hl - 4.2)
        qd(V(sxi, -wf(sxi) / 2, -1.0), V(sxi, wf(sxi) / 2, -1.0), V(sxi, wf(sxi) / 2, A.springz), V(sxi, -wf(sxi) / 2, A.springz), "ashlar", (-sx, 0, 0))
    # steel arch ribs (box girders) below the deck: five ribs following the flare, crown below the deck by 1.1 m
    S = hl - 4.2
    h = (A.raw(0) - 1.2) - A.springz; r = (S * S + h * h) / (2 * h); cz = (A.raw(0) - 1.2) - r
    rib = lambda x: cz + math.sqrt(max(r * r - x * x, 0))
    xr = xs_dense(-S, S, 1.0)
    for f in (-0.46, -0.23, 0.0, 0.23, 0.46):
        for a, b in zip(xr[:-1], xr[1:]):
            ya, yb = f * wf(a), f * wf(b)
            tbox(a, b, min(ya, yb) - 0.30, max(ya, yb) + 0.30, rib(a) - 0.32, rib(b) - 0.32, rib(a) + 0.32, rib(b) + 0.32, "steel_brown")
    # edge arches: heavy tubular steel rib running along each deck edge, bundled with a second thinner tube
    for sg in (-1, 1):
        for off, t_ in ((0.0, 0.38), (0.55, 0.22)):
            for a, b in zip(xr[:-1], xr[1:]):
                ya, yb = sg * (wf(a) / 2 - off), sg * (wf(b) / 2 - off)
                za, zb = A.raw(a) - 0.95 - off * 0.3, A.raw(b) - 0.95 - off * 0.3
                tbox(a, b, min(ya, yb) - t_ / 2, max(ya, yb) + t_ / 2, za - t_ / 2, zb - t_ / 2, za + t_ / 2, zb + t_ / 2, "steel_brown")
    # solid steel fascia box along each deck edge: the bold dark "bow" seen from the water, widening towards the abutments
    for sg in (-1, 1):
        for a, b in zip(xr[:-1], xr[1:]):
            ya, yb = sg * wf(a) / 2, sg * wf(b) / 2
            za0 = max(rib(a) - 0.1, A.springz) if False else rib(a) + 0.05; zb0 = rib(b) + 0.05
            qd(V(a, ya, min(za0, A.raw(a) - 0.6)), V(b, yb, min(zb0, A.raw(b) - 0.6)), V(b, yb, A.raw(b) + 0.03), V(a, ya, A.raw(a) + 0.03), "steel_brown", (0, sg, 0))
            qd(V(a, ya, min(za0, A.raw(a) - 0.6)), V(b, yb, min(zb0, A.raw(b) - 0.6)), V(b, yb, A.raw(b) + 0.03), V(a, ya, A.raw(a) + 0.03), "steel_brown", (0, -sg, 0))
    # cross girders + hangers from the ribs to the deck
    for x in xs_dense(-S, S, 2.75):
        for f in (-0.46, -0.23, 0.0, 0.23, 0.46):
            y = f * wf(x)
            if A.raw(x) - 0.55 > rib(x) + 0.35: bx(x - 0.07, x + 0.07, y - 0.07, y + 0.07, rib(x) + 0.30, A.raw(x) - 0.55, "steel_brown")
    # glass parapets: bays between bronze posts, bronze handrail following the deck edge
    px = xs_dense(-hl + 0.4, hl - 0.4, 2.75)
    for sg in (-1, 1):
        for a, b in zip(px[:-1], px[1:]):
            ya, yb = sg * (wf(a) / 2 - 0.10), sg * (wf(b) / 2 - 0.10)
            qd(V(a + 0.07, ya, A.raw(a) + 0.12), V(b - 0.07, yb, A.raw(b) + 0.12), V(b - 0.07, yb, A.raw(b) + 1.0), V(a + 0.07, ya, A.raw(a) + 1.0), "glass", (0, sg, 0))
            qd(V(a + 0.07, ya, A.raw(a) + 0.12), V(b - 0.07, yb, A.raw(b) + 0.12), V(b - 0.07, yb, A.raw(b) + 1.0), V(a + 0.07, ya, A.raw(a) + 1.0), "glass", (0, -sg, 0))
        for x in px:
            y = sg * (wf(x) / 2 - 0.10); bx(x - 0.035, x + 0.035, y - 0.035, y + 0.035, A.raw(x) + 0.03, A.raw(x) + 1.08, "bronze")
        xh = xs_dense(-hl + 0.4, hl - 0.4, 1.0)
        for a, b in zip(xh[:-1], xh[1:]):
            ya, yb = sg * (wf(a) / 2 - 0.10), sg * (wf(b) / 2 - 0.10)
            tbox(a, b, min(ya, yb) - 0.05, max(ya, yb) + 0.05, A.raw(a) + 1.0, A.raw(b) + 1.0, A.raw(a) + 1.1, A.raw(b) + 1.1, "bronze")
    return end_part("b_costituzione", 2.2), dict(L=L, W=WMAX, long=False, height=10.5, lens=34, hero_h=0.30, look_z=3.5, low=True)

def m_timber_dark(nt, coord):
    """the Accademia's timber: almost black-brown, silvered where the rain hits it"""
    mp = N(nt, "ShaderNodeMapping"); L(nt, coord, mp.inputs[0]); mp.inputs["Scale"].default_value = (1.6, 12.0, 12.0)
    gr = N(nt, "ShaderNodeTexNoise", i_Scale=3.0, i_Detail=6.0); L(nt, mp.outputs[0], gr.inputs["Vector"])
    c = mix(nt, (0.165, 0.112, 0.080, 1), (0.360, 0.262, 0.190, 1), gr.outputs["Fac"])
    g = N(nt, "ShaderNodeTexNoise", i_Scale=0.7, i_Detail=4.0); L(nt, coord, g.inputs["Vector"])
    c = mix(nt, c, (0.47, 0.42, 0.36, 1), mathn(nt, "MULTIPLY", ramp_val(nt, g.outputs["Fac"], 0.52, 0.78), 0.55))
    return weather(nt, coord, c, streak=0.0, tide=False, ao_min=0.45, grime=0.1)

def m_deck_worn(nt, coord):
    """the treads: planks along the step, worn grey-brown by the crowds"""
    base = N(nt, "ShaderNodeTexNoise", i_Scale=5.0, i_Detail=5.0); L(nt, coord, base.inputs["Vector"])
    c = mix(nt, (0.37, 0.31, 0.25, 1), (0.56, 0.49, 0.41, 1), base.outputs["Fac"])
    sz = sep_z(nt, coord); cv = N(nt, "ShaderNodeCombineXYZ"); L(nt, sz.outputs["Y"], cv.inputs["X"]); L(nt, sz.outputs["X"], cv.inputs["Y"])
    c = joints(nt, c, cv.outputs[0], 2.6, 0.15, 0.37, mortar=0.010, jcol=(0.10, 0.08, 0.06), var=0.25)
    return weather(nt, coord, c, streak=0.0, tide=False, ao_min=0.55, grime=0.1)

if want("accademia"):
    node_mat("timber", m_timber_dark, 11)
    node_mat("timber_deck", m_deck_worn, 25)
    node_mat("render_red", m_stucco((0.56, 0.25, 0.17), patch=0.5), 18)
    node_mat("steel_deep", m_steel((0.13, 0.20, 0.18), 0.3), 33)
    MAT_ORDER[:] = list(MATS.keys())

def strut(p, q, w, h, mat, side=(0, 1, 0), caps=False):
    """a straight member from p to q: w wide along `side`, h thick across it"""
    p, q = Vector(p), Vector(q); d = (q - p).normalized(); s = Vector(side); s = (s - d * s.dot(d)).normalized(); n = d.cross(s)
    a, b = s * w / 2, n * h / 2
    for o, u in ((b, a), (-b, a), (a, b), (-a, b)):
        qd(p + o - u, q + o - u, q + o + u, p + o + u, mat, o)
    if caps:
        for e, sg in ((p, -1), (q, 1)): qd(e - a - b, e + a - b, e + a + b, e - a + b, mat, d * sg)

ACC_G = 24.7          # half the clear span between the abutments (49.35 m measured in the 2017-18 restoration)
ACC_LAND = 3.55       # the landing on the Accademia side, over the brick rooms

def acc_deck(x):
    """height of the walkway: 7.60 m over the water at the crown"""
    def arch(u): return 7.60 - 3.45 * (abs(u) / 25.0) ** 1.8
    if x < -25.0: return max(ACC_LAND, arch(-25.0) + (x + 25.0) * 0.2)
    if x > 25.0: return max(G, arch(25.0) - (x - 25.0) * 0.193)
    return arch(x)

def acc_rail(x0, z0, x1, z1, y, post0=True, post1=False):
    """one bay of the timber railing, from post to post"""
    for h, hh in ((0.24, 0.10), (0.52, 0.10), (0.80, 0.10)): strut((x0, y, z0 + h), (x1, y, z1 + h), 0.05, hh, "timber")
    strut((x0, y, z0 + 1.10), (x1, y, z1 + 1.10), 0.19, 0.08, "timber")
    yi = y - math.copysign(0.12, y)
    strut((x0, yi, z0 + 0.94), (x1, yi, z1 + 0.94), 0.035, 0.035, "steel_grey")       # the steel handrail on the inside
    for on, x, z in ((post0, x0, z0), (post1, x1, z1)):
        if on: bx(x - 0.08, x + 0.08, y - 0.08, y + 0.08, z - 0.30, z + 1.07, "timber")

def acc_steps(x0, x1, f, y0, y1, riser):
    """timber steps following f(x): one tread for every `riser` metres of height"""
    n = 1200; cuts = [x0]; lvl = [round(f(x0) / riser) * riser]
    for i in range(1, n + 1):
        x = x0 + (x1 - x0) * i / n; z = round(f(x) / riser) * riser
        if abs(z - lvl[-1]) > 1e-4: cuts.append(x); lvl.append(z)
    cuts.append(x1)
    for k in range(len(lvl)):
        a, b, z = cuts[k], cuts[k + 1], lvl[k]
        qd(V(a, y0, z), V(b, y0, z), V(b, y1, z), V(a, y1, z), "timber_deck", (0, 0, 1))
        if k + 1 < len(lvl):
            zz = lvl[k + 1]; qd(V(b, y0, min(z, zz)), V(b, y1, min(z, zz)), V(b, y1, max(z, zz)), V(b, y0, max(z, zz)), "timber", (1 if z > zz else -1, 0, 0))

def acc_lamp(x, y, z):
    s = -math.copysign(1, y)                       # the arm reaches in over the walkway
    bx(x - 0.09, x + 0.09, y - 0.09, y + 0.09, z - 0.4, z + 4.5, "timber", bottom=True)
    pts = [(0.05, 3.55), (0.35, 4.05), (0.75, 4.35), (1.15, 4.35), (1.35, 4.12)]
    for a, b in zip(pts[:-1], pts[1:]): strut((x, y + s * a[0], z + a[1]), (x, y + s * b[0], z + b[1]), 0.045, 0.045, "iron", side=(1, 0, 0))
    strut((x, y + s * 0.05, z + 4.25), (x, y + s * 0.75, z + 4.35), 0.035, 0.035, "iron", side=(1, 0, 0))
    cx, cy = x, y + s * 1.35; zt = z + 4.05
    lo = [V(cx + i * 0.10, cy + j * 0.10, zt - 0.55) for i, j in ((-1, -1), (1, -1), (1, 1), (-1, 1))]
    hi = [V(cx + i * 0.19, cy + j * 0.19, zt - 0.10) for i, j in ((-1, -1), (1, -1), (1, 1), (-1, 1))]
    for i in range(4):
        j = (i + 1) % 4; qd(lo[i], lo[j], hi[j], hi[i], "glass", (lo[i] + lo[j]) / 2 - V(cx, cy, zt - 0.55))
    qd(*lo, "iron", (0, 0, -1))
    pyramid(cx, cy, zt - 0.10, 0.23, 0.23, 0.24, "iron")

def build_accademia():
    """Ponte dell'Accademia (Eugenio Miozzi 1933, rebuilt 1986, restored 2017-18), after photographs of both sides and from
    below (docs/accademia.md): two timber chords with an open lattice between them, steel arches inside, posts
    braced from grey steel brackets, a 5 m walkway of shallow planked steps, red rendered abutments; the long stair down
    to San Vidal (+x) and the landing over the brick rooms on the Accademia side (-x)."""
    W = 5.05; HY = W / 2; S = ACC_G; NBAY = 29
    new_part()
    par = lambda x: 1 - (x / S) ** 2
    zl = lambda x: 0.50 + 5.20 * par(x)                     # lower chord
    zu = lambda x: 2.40 + 4.30 * par(x)                     # upper chord
    xs = [-S + 2 * S * i / NBAY for i in range(NBAY + 1)]
    YT = 2.90                                               # the lattice's plane
    # the walkway: steps, soffit boards, stepped edge boards
    acc_steps(-34.4, 40.7, acc_deck, -HY, HY, 0.115)
    ex = [-34.4, -30.0, -28.0, -25.0] + xs[1:-1] + [25.0 + 1.96 * i for i in range(0, 9)]
    for a, b in zip(ex[:-1], ex[1:]):
        if abs(a + b) / 2 < 25.0: qd(V(a, -HY, acc_deck(a) - 0.30), V(b, -HY, acc_deck(b) - 0.30), V(b, HY, acc_deck(b) - 0.30), V(a, HY, acc_deck(a) - 0.30), "timber", (0, 0, -1))
        for sg in (-1, 1): tbox(a, b, min(sg * HY, sg * (HY + 0.10)), max(sg * HY, sg * (HY + 0.10)), acc_deck(a) - 0.34, acc_deck(b) - 0.34, acc_deck(a) + 0.05, acc_deck(b) + 0.05, "timber")
    for sg in (-1, 1):
        y = sg * YT
        for a, b in zip(xs[:-1], xs[1:]):
            strut((a, y, zl(a)), (b, y, zl(b)), 0.42, 0.24, "timber")
            strut((a, y, zu(a)), (b, y, zu(b)), 0.42, 0.24, "timber")
        for i, x in enumerate(xs):
            inner = 1 if x < 0 else -1                      # towards the crown
            z = acc_deck(x); l, u = zl(x), zu(x)
            if 0 < i < NBAY:
                for o in (-0.17, 0.17): strut((x + o, y, l + 0.10), (x + o, y, u - 0.10), 0.20, 0.13, "timber")
            j = i + inner
            if 0 <= j <= NBAY and abs(xs[j]) <= abs(x) + 1e-6:
                strut((x + inner * 0.28, y, u - 0.12), (xs[j] - inner * 0.28, y, zl(xs[j]) + 0.12), 0.16, 0.14, "timber")
            # up to the walkway: a leg and, where there is room, a brace
            gap = (z - 0.45) - (u + 0.12)
            if gap > 0.25: strut((x, y - sg * 0.05, u + 0.10), (x, y - sg * 0.05, z - 0.40), 0.20, 0.17, "timber")
            if gap > 0.55 and 0 <= j <= NBAY: strut((x, y - sg * 0.05, u + 0.18), (xs[j], y - sg * 0.05, acc_deck(xs[j]) - 0.45), 0.14, 0.15, "timber")
            # the grey steel bracket, and the raking strut from its end to the railing post
            bx(x - 0.15, x + 0.15, min(sg * 2.35, sg * 3.55), max(sg * 2.35, sg * 3.55), z - 0.52, z - 0.32, "steel_grey", bottom=True)
            if gap > 0.9: bx(x - 0.15, x + 0.15, min(sg * 2.6, sg * 3.45), max(sg * 2.6, sg * 3.45), u + 0.12, u + 0.30, "steel_grey", bottom=True)
            strut((x, sg * 3.42, z - 0.32), (x, sg * (HY + 0.16), z + 0.50), 0.13, 0.13, "timber", side=(1, 0, 0))
        # steel arch inside, a box in dark green
        ys = sorted((sg * 1.75, sg * 2.20))
        for a, b in zip(xs[:-1], xs[1:]): tbox(a, b, ys[0], ys[1], zl(a) + 0.02, zl(b) + 0.02, zl(a) + 0.80, zl(b) + 0.80, "steel_deep", bottom=True)
        # the railing, all the way from the landing to the foot of the San Vidal stair
        rx = [-34.4, -31.2, -28.0] + xs + [S + (40.7 - S) * k / 9 for k in range(1, 10)]
        for k, (a, b) in enumerate(zip(rx[:-1], rx[1:])): acc_rail(a, acc_deck(a), b, acc_deck(b), sg * (HY + 0.16), True, k == len(rx) - 2)
    # cross beams and the X bracing between the steel arches, seen from every boat that goes under
    for i in range(0, NBAY + 1):
        x = xs[i]; strut((x, -1.75, zl(x) + 0.42), (x, 1.75, zl(x) + 0.42), 0.16, 0.16, "steel_deep", side=(1, 0, 0))
        if i % 2 == 0 and i + 2 <= NBAY:
            x2 = xs[i + 2]
            for q in (-1, 1): strut((x, q * 1.72, zl(x) + 0.42), (x2, -q * 1.72, zl(x2) + 0.42), 0.13, 0.10, "steel_deep", side=(0, 1, 0))
    for x in xs[::2]: strut((x, -2.4, acc_deck(x) - 0.40), (x, 2.4, acc_deck(x) - 0.40), 0.18, 0.20, "steel_deep", side=(1, 0, 0))
    # abutments: red render with a stone foot in the water, sloping down to the quay behind
    for sx in (-1, 1):
        prism(F0, [(sx * (S - 0.35), 0.10), (sx * (S + 0.35), 2.35), (sx * (S + 2.0), 2.35), (sx * (S + 4.4), G), (sx * (S + 4.4), 0.10)], -3.30, 3.30, "render_red")
        x0, x1 = sorted((sx * (S - 0.60), sx * (S + 1.2))); bx(x0, x1, -3.45, 3.45, -1.0, 0.16, "stone")
    # the brick rooms under the landing (doors on both sides), and the solid stair towards San Vidal
    prism(F0, [(-34.3, 0.9), (-26.3, 0.9), (-26.3, acc_deck(-26.3) - 0.33), (-28.0, ACC_LAND - 0.33), (-34.3, ACC_LAND - 0.33)], -2.45, 2.45, "brick")
    for x in (-32.6, -29.6):
        for sg in (-1, 1): bx(x - 0.48, x + 0.48, min(sg * 2.44, sg * 2.50), max(sg * 2.44, sg * 2.50), 1.1, 3.05, "dark")
    nx = [26.3 + (39.0 - 26.3) * k / 6 for k in range(7)]
    prism(F0, [(26.3, 0.9), (39.0, 0.9)] + [(x, acc_deck(x) - 0.33) for x in reversed(nx)], -2.45, 2.45, "brick")
    acc_lamp(-7.7, HY + 0.40, acc_deck(7.7)); acc_lamp(7.7, -HY - 0.40, acc_deck(7.7))
    return end_part("b_accademia", 1.0), dict(L=2 * S, W=W, long=False, height=7.0, lens=44, low=True, look_z=3.4)

def build_accademia_lod():
    """what is drawn from far away: the same outline, every second bay, no small parts"""
    HY = 2.525; S = ACC_G; NBAY = 14
    new_part()
    par = lambda x: 1 - (x / S) ** 2
    zl = lambda x: 0.50 + 5.20 * par(x); zu = lambda x: 2.40 + 4.30 * par(x)
    xs = [-S + 2 * S * i / NBAY for i in range(NBAY + 1)]
    full = [-34.4, -28.0] + xs + [32.7, 40.7]
    for a, b in zip(full[:-1], full[1:]):
        za, zb = acc_deck(a), acc_deck(b)
        qd(V(a, -HY, za), V(b, -HY, zb), V(b, HY, zb), V(a, HY, za), "timber_deck", (0, 0, 1))
        qd(V(a, -HY, za - 0.3), V(b, -HY, zb - 0.3), V(b, HY, zb - 0.3), V(a, HY, za - 0.3), "timber", (0, 0, -1))
        for sg in (-1, 1):
            y = sg * (HY + 0.10)
            qd(V(a, y, za - 0.36), V(b, y, zb - 0.36), V(b, y, zb + 0.05), V(a, y, za + 0.05), "timber", (0, sg, 0))
            for lo, hi in ((1.05, 1.15), (0.48, 0.60)): qd(V(a, y, za + lo), V(b, y, zb + lo), V(b, y, zb + hi), V(a, y, za + hi), "timber", (0, sg, 0))
            qd(V(a - 0.09, y, za), V(a + 0.09, y, za), V(a + 0.09, y, za + 1.1), V(a - 0.09, y, za + 1.1), "timber", (0, sg, 0))
    for sg in (-1, 1):
        y = sg * 3.05
        for i, (a, b) in enumerate(zip(xs[:-1], xs[1:])):
            for f in (zl, zu):
                qd(V(a, y, f(a) - 0.12), V(b, y, f(b) - 0.12), V(b, y, f(b) + 0.12), V(a, y, f(a) + 0.12), "timber", (0, sg, 0))
            qd(V(a, sg * 2.0, zl(a)), V(b, sg * 2.0, zl(b)), V(b, sg * 2.0, zl(b) + 0.8), V(a, sg * 2.0, zl(a) + 0.8), "steel_deep", (0, sg, 0))
            u0, l1 = (a, b) if a + b < 0 else (b, a)
            for (px, pz), (qx, qz) in (((u0, zu(u0)), (l1, zl(l1))), ((l1, zl(l1)), (l1, zu(l1)))):
                strut_ = (Vector((qx - px, 0, qz - pz)).normalized()).cross(Vector((0, 1, 0))) * 0.11
                P_, Q_ = V(px, y, pz), V(qx, y, qz); qd(P_ - strut_, Q_ - strut_, Q_ + strut_, P_ + strut_, "timber", (0, sg, 0))
            if zu(a) + 0.4 < acc_deck(a) - 0.4: qd(V(a - 0.12, y, zu(a)), V(a + 0.12, y, zu(a)), V(a + 0.12, y, acc_deck(a) - 0.3), V(a - 0.12, y, acc_deck(a) - 0.3), "timber", (0, sg, 0))
            bx(a - 0.15, a + 0.15, min(y, y + sg * 0.5), max(y, y + sg * 0.5), acc_deck(a) - 0.52, acc_deck(a) - 0.32, "steel_grey")
    for a, b in zip(xs[:-1], xs[1:]): qd(V(a, -2.0, zl(a) + 0.4), V(b, -2.0, zl(b) + 0.4), V(b, 2.0, zl(b) + 0.4), V(a, 2.0, zl(a) + 0.4), "steel_deep", (0, 0, -1))
    for sx in (-1, 1):
        prism(F0, [(sx * (S - 0.35), -0.5), (sx * (S + 0.35), 2.35), (sx * (S + 2.0), 2.35), (sx * (S + 4.4), G), (sx * (S + 4.4), -0.5)], -3.30, 3.30, "render_red")
    prism(F0, [(-34.3, 0.9), (-26.3, 0.9), (-26.3, 3.3), (-34.3, 3.2)], -2.45, 2.45, "brick")
    prism(F0, [(26.3, 0.9), (39.0, 0.9), (26.3, 3.4)], -2.45, 2.45, "brick")
    for x, y in ((-7.7, HY + 0.4), (7.7, -HY - 0.4)): bar(x, y, acc_deck(x) - 0.3, acc_deck(x) + 4.5, 0.09, "timber")
    return end_part("b_accademia_lod", 0.25), dict(L=2 * S, W=5.05, long=False, height=7.0, lens=44, low=True, look_z=3.4)

def build_accademia_stairs():
    """the two flights down from the landing on the Accademia side, across the bridge's end: +x is towards the Gallerie's
    corner, the bridge arrives on the -y side"""
    HX = 9.6; W = 3.2; TOP = 2.6
    f = lambda x: ACC_LAND if abs(x) <= TOP else max(G, ACC_LAND - (abs(x) - TOP) * (ACC_LAND - G) / (HX - TOP))
    new_part()
    acc_steps(-HX, HX, f, -W / 2, W / 2, 0.155)
    prism(F0, [(-HX + 0.2, 0.9), (HX - 0.2, 0.9), (HX - 0.2, G), (TOP, ACC_LAND - 0.12), (-TOP, ACC_LAND - 0.12), (-HX + 0.2, G)], -W / 2 + 0.05, W / 2 - 0.05, "brick")
    n = 4; xs = [-HX + (HX - TOP) * k / n for k in range(n)] + [-TOP, 0.0, TOP] + [TOP + (HX - TOP) * k / n for k in range(1, n + 1)]
    for sg in (-1, 1):
        for a, b in zip(xs[:-1], xs[1:]):
            tbox(a, b, min(sg * W / 2, sg * (W / 2 + 0.08)), max(sg * W / 2, sg * (W / 2 + 0.08)), f(a) - 0.30, f(b) - 0.30, f(a) + 0.05, f(b) + 0.05, "timber", bottom=True)
            if sg < 0 and abs((a + b) / 2) < TOP: continue                  # open towards the bridge
            acc_rail(a, f(a), b, f(b), sg * (W / 2 + 0.08), True, abs(b - HX) < 1e-6 or (sg < 0 and abs(b + TOP) < 1e-6))
    return end_part("b_accademia_stairs", 0.8), dict(L=2 * HX, W=W, long=False, height=4.0, lens=44, low=True, look_z=1.6)

for nm, fn in (("guglie", build_guglie), ("scalzi", build_scalzi), ("costituzione", build_costituzione), ("accademia", build_accademia), ("accademia_lod", build_accademia_lod), ("accademia_stairs", build_accademia_stairs)):
    if want(nm): reg(nm, *fn())
