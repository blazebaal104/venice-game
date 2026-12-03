"""Venetian water taxi ("motoscafo taxi"), modelled on reference pictures of the classic varnished-mahogany type:
  - ~10 m long, 2.6 m beam, deep-V hull; varnished mahogany topsides (or white, the other common livery) over a
    white bottom with a double green boot stripe; chrome rub rail along the sheer
  - planked foredeck with light caulking, chrome searchlight on the stem, little Venezia flag on a chrome holder
  - open helm forward: chrome-framed windscreen, helm seat, wheel and dash, white canvas bimini on chrome bows
  - long low mahogany cabin with a crowned roof, long dark windows with rounded ends, yellow TAXI plate and a chrome
    badge on the side; glass sunroof and rear screen over the cream leather U-seating aft
  - planked aft deck with two chrome vents, Italian flag on the stern staff; shaft, three-blade prop and rudder
+x = bow, +y = port, z = metres above the waterline (z=0), origin amidships.
Run: python3 tools/procedural/taxi.py
  -> app/src/main/assets/live/taxi*.mesh (game: mahogany + white liveries, + low-detail *_lod)
  -> tools/procedural/out/taxi*.glb  (open in Blender: File > Import > glTF 2.0; one material per part)"""
import math, os, sys, struct, json
sys.path.insert(0, os.path.dirname(__file__))
from meshlib import *

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'assets', 'live')
OUT = os.path.join(HERE, 'out')

L = 10.0; B = 2.62
MAHOG = (0.40, 0.14, 0.065); MAHOG_DECK = (0.47, 0.19, 0.085); CAULK = (0.86, 0.74, 0.48)
WHITE = (0.92, 0.92, 0.90); GREEN = (0.05, 0.42, 0.16); CHROME = (0.80, 0.82, 0.85)
GLASS = (0.05, 0.065, 0.075); CANVAS = (0.90, 0.87, 0.78); CREAM = (0.84, 0.80, 0.70); YELLOW = (0.96, 0.80, 0.16)
BLACK = (0.04, 0.04, 0.045); RED = (0.75, 0.08, 0.08); FLAGGREEN = (0.0, 0.50, 0.22); BRONZE = (0.62, 0.45, 0.20)
NONSLIP = (0.78, 0.79, 0.78); DASH = (0.12, 0.12, 0.13)
LOD = False

# ---------------------------------------------------------------- hull lines
def sheer(x):          # deck edge height: rises towards the bow
    t = (x + L / 2) / L
    return 0.82 + 0.22 * t ** 2.2
def keel(x):           # keel depth: deepest aft of amidships, sweeping up into a raked stem
    if x > 2.2: return -0.50 + 0.62 * ((x - 2.2) / (L / 2 - 2.2)) ** 1.6
    return -0.50 + 0.06 * max(0.0, (-x - 3.5) / 1.5)
def hb(x):             # half breadth at the sheer: a fine, slightly hollow entry to a sharp stem
    hmax = B / 2
    if x > 0.2:
        u = min(1.0, (x - 0.2) / (L / 2 - 0.2))
        return hmax * max(0.0, 1 - u ** 1.7) ** 0.62
    if x < -4.2: return hmax * (0.94 + 0.06 * (x + 5) / 0.8)
    return hmax

def section(x):
    """points (y, z) of one side from the sheer down to the keel, and the colour band of each segment below them"""
    h = hb(x); s = sheer(x); k = keel(x)
    bow = max(0.0, (x - 1.5) / (L / 2 - 1.5))           # sections get finer (more V) forward
    chz = min(-0.12 + 0.25 * bow, s - 0.05)
    flare = 1.0 - 0.06 * (1 - bow)                       # slight tumblehome-free flare
    pts = []
    RAKE = 0.75                                          # the stem rakes forward: lower waterlines end further aft
    for z in (s, 0.31, 0.29, 0.25, 0.22, 0.18, 0.0):
        if z > s: continue
        f = (z - chz) / max(s - chz, 1e-3)               # topsides: straight-ish, a touch narrower low down
        hz = hb(x + RAKE * (s - z)) if x > 0 else h
        pts.append((hz * (flare + (1 - flare) * f) * (0.93 + 0.07 * f), z))
    hz = hb(x + RAKE * (s - chz)) if x > 0 else h
    pts.append((hz * 0.86 * (1 - 0.35 * bow), chz))      # chine
    pts.append((0.0, k))                                  # keel
    return pts

def band_colour(z_top, z_bot, livery):
    zm = (z_top + z_bot) / 2
    if zm > 0.31: return (MAHOG if livery == 'mahogany' else WHITE), 0.85
    if 0.29 < zm <= 0.31: return WHITE, 0.7             # a white pinstripe under the varnish
    if 0.25 < zm <= 0.29: return GREEN, 0.6
    if 0.22 < zm <= 0.25: return WHITE, 0.6
    if 0.18 < zm <= 0.22: return GREEN, 0.6
    return WHITE, 0.35

def hull(m, livery):
    N = 16 if LOD else 60
    xs = [-L / 2 + L * i / N for i in range(N + 1)]
    secs = [section(x) for x in xs]
    for i in range(N):
        a, b = secs[i], secs[i + 1]; xa, xb = xs[i], xs[i + 1]
        n = min(len(a), len(b))
        # sections near the bow lose upper points (z > sheer); align from the keel up
        a2, b2 = a[-n:], b[-n:]
        for j in range(n - 1):
            col, g = band_colour(max(a2[j][1], b2[j][1]), min(a2[j + 1][1], b2[j + 1][1]), livery)
            m.color(*col, gloss=g)
            for sg in (1, -1):
                p = [(xa, sg * a2[j][0], a2[j][1]), (xb, sg * b2[j][0], b2[j][1]), (xb, sg * b2[j + 1][0], b2[j + 1][1]), (xa, sg * a2[j + 1][0], a2[j + 1][1])]
                if sg < 0: p = p[::-1]
                m.quad(*p)
    # transom: varnished above the boot stripe
    s0 = secs[0]
    for j in range(len(s0) - 1):
        col, g = band_colour(s0[j][1], s0[j + 1][1], 'mahogany')
        m.color(*col, gloss=g)
        m.quad((xs[0], -s0[j][0], s0[j][1]), (xs[0], s0[j][0], s0[j][1]), (xs[0], s0[j + 1][0], s0[j + 1][1]), (xs[0], -s0[j + 1][0], s0[j + 1][1]))
    # chrome rub rail along the sheer, and round the transom
    m.color(*CHROME, gloss=0.95)
    rail = [(x, hb(x) + 0.015, sheer(x) - 0.02) for x in xs] + [(x, -hb(x) - 0.015, sheer(x) - 0.02) for x in reversed(xs)]
    m.tube(rail + [rail[0]], 0.022, 5 if LOD else 8, caps=False)
    # chrome strip along the boot stripe
    if not LOD:
        for sg in (1, -1):
            m.tube([(x, sg * (section(x)[1][0] + 0.004), 0.315) for x in xs[2:-8]], 0.008, 4, caps=False)
    return xs

# ---------------------------------------------------------------- decks
def planked(m, x0, x1, z_of, w_of, crown=0.035, n=24):
    """varnished planked deck between x0 and x1 following the sheer, with light caulking seams"""
    steps = 6 if LOD else n
    xs = [x0 + (x1 - x0) * i / steps for i in range(steps + 1)]
    cols = 6
    for i in range(steps):
        a, b = xs[i], xs[i + 1]
        for k in range(cols):
            f0 = -1 + 2 * k / cols; f1 = -1 + 2 * (k + 1) / cols
            def P(x, f): return (x, f * w_of(x), z_of(x) + crown * (1 - f * f))
            m.color(*MAHOG_DECK, gloss=0.85)
            m.quad(P(a, f0), P(b, f0), P(b, f1), P(a, f1))
    if LOD: return
    # caulking seams: thin light lines along the planks, the classic "Riva" look
    m.color(*CAULK, gloss=0.5)
    for f in [-1 + 2 * k / 9 for k in range(1, 9)]:
        for i in range(steps):
            a, b = xs[i], xs[i + 1]
            if w_of(a) < 0.05: continue
            za = z_of(a) + crown * (1 - f * f) + 0.002; zb = z_of(b) + crown * (1 - f * f) + 0.002
            m.quad((a, f * w_of(a) - 0.008, za), (b, f * w_of(b) - 0.008, zb), (b, f * w_of(b) + 0.008, zb), (a, f * w_of(a) + 0.008, za))
    # margin board along the edge
    m.color(*MAHOG, gloss=0.9)
    for sg in (1, -1):
        for i in range(steps):
            a, b = xs[i], xs[i + 1]
            m.quad((a, sg * w_of(a), z_of(a) + 0.003), (b, sg * w_of(b), z_of(b) + 0.003),
                   (b, sg * w_of(b) * 0.93, z_of(b) + crown * 0.13 + 0.003), (a, sg * w_of(a) * 0.93, z_of(a) + crown * 0.13 + 0.003))

def cleat(m, x, y, z):
    if LOD: return
    m.color(*CHROME, gloss=0.95)
    m.box(x, y, z + 0.025, 0.02, 0.02, 0.025); m.box(x, y, z + 0.055, 0.09, 0.018, 0.012)

# ---------------------------------------------------------------- the boat
CAB_F, CAB_A = 0.55, -3.45         # cabin front / aft ends
HELM_F = 1.85                      # windscreen
def roof_z(x):                     # cabin roof line (sweeps down a little aft)
    return 1.62 - 0.05 * max(0.0, (-x - 1.5) / 2.0)

def cabin(m, livery):
    w = lambda x: hb(x) - 0.17                      # narrow side decks with the step pads
    zb = lambda x: sheer(x)
    n = 4 if LOD else 16
    xs = [CAB_A + (CAB_F - CAB_A) * i / n for i in range(n + 1)]
    for i in range(n):
        a, b = xs[i], xs[i + 1]
        for sg in (1, -1):
            # side: varnished below and above the window band, dark glass in between (rounded ends via insets)
            win_lo, win_hi = 1.06, 1.44
            def side(z0, z1, col, g, inset=0.0):
                m.color(*col, gloss=g)
                p = [(a, sg * (w(a) - inset * (z0 - 0.9)), z0), (b, sg * (w(b) - inset * (z0 - 0.9)), z0),
                     (b, sg * (w(b) - inset * (z1 - 0.9)), z1), (a, sg * (w(a) - inset * (z1 - 0.9)), z1)]
                if sg < 0: p = p[::-1]
                m.quad(*p)
            side(zb(a) - 0.02, win_lo, MAHOG, 0.9, 0.06)
            inwin = CAB_A + 0.35 < a and b < CAB_F - 0.25
            side(win_lo, win_hi, GLASS if inwin else MAHOG, 0.95 if inwin else 0.9, 0.06)
            side(win_hi, roof_z(a) - 0.05, MAHOG, 0.9, 0.06)
        # crowned roof: varnished, the aft third is a glass sunroof
        cr = 5 if not LOD else 2
        for k in range(cr):
            f0 = -1 + 2 * k / cr; f1 = -1 + 2 * (k + 1) / cr
            def R(x, f): return (x, f * (w(x) - 0.06 * (roof_z(x) - 0.9)), roof_z(x) + 0.07 * (1 - f * f))
            sun = a < CAB_A + 1.25 and abs(f0 + f1) < 1.3
            m.color(*(GLASS if sun else MAHOG), gloss=0.95 if sun else 0.9)
            m.quad(R(a, f0), R(b, f0), R(b, f1), R(a, f1))
    # ends: front face (to the helm, with a door and two small windows) and the raked rear screen
    for xe, rear in ((CAB_F, False), (CAB_A, True)):
        we = w(xe) - 0.06 * 0.7
        m.color(*MAHOG, gloss=0.9)
        m.quad((xe, -we, sheer(xe)), (xe, we, sheer(xe)), (xe, we, roof_z(xe)), (xe, -we, roof_z(xe)))
        m.color(*GLASS, gloss=0.95)
        d = -0.01 if rear else 0.01
        if rear:
            m.quad((xe + d, -we * 0.82, 1.12), (xe + d, we * 0.82, 1.12), (xe + d, we * 0.8, roof_z(xe) - 0.06), (xe + d, -we * 0.8, roof_z(xe) - 0.06))
        else:
            for yc in (-we * 0.55, we * 0.55):
                m.quad((xe + d, yc - 0.25, 1.10), (xe + d, yc + 0.25, 1.10), (xe + d, yc + 0.25, 1.45), (xe + d, yc - 0.25, 1.45))
            m.color(*MAHOG, gloss=0.75)              # the companion door
            m.quad((xe + 0.012, -0.28, sheer(xe) + 0.05), (xe + 0.012, 0.28, sheer(xe) + 0.05), (xe + 0.012, 0.28, 1.5), (xe + 0.012, -0.28, 1.5))
    if LOD: return
    # chrome grab rails on the roof edges, the side badge and the yellow licence plate
    m.color(*CHROME, gloss=0.95)
    for sg in (1, -1):
        m.tube([(x, sg * (w(x) - 0.05), roof_z(x) + 0.03) for x in xs[2:-1]], 0.012, 5)
        m.tube([(xs[1], sg * (w(xs[1]) + 0.002), 1.47), (CAB_F - 0.1, sg * (w(CAB_F - 0.1) + 0.002), 1.47)], 0.008, 4)   # window trim
        m.tube([(xs[1], sg * (w(xs[1]) + 0.002), 1.04), (CAB_F - 0.1, sg * (w(CAB_F - 0.1) + 0.002), 1.04)], 0.008, 4)
        xb = CAB_F - 0.45
        m.tube([(xb, sg * (w(xb) - 0.045), 1.25), (xb, sg * (w(xb) - 0.035), 1.25)], 0.06, 12)            # anchor badge
        m.color(*YELLOW, gloss=0.6)
        xp0, xp1 = CAB_F - 1.25, CAB_F - 0.75
        p = [(xp0, sg * (w(xp0) - 0.006), 1.085), (xp1, sg * (w(xp1) - 0.006), 1.085), (xp1, sg * (w(xp1) - 0.006), 1.175), (xp0, sg * (w(xp0) - 0.006), 1.175)]
        m.quad(*(p if sg > 0 else p[::-1]))
        m.color(*BLACK, gloss=0.3)                    # "TAXI 135" as dark bars on the plate
        for k in range(7):
            xx = xp0 + 0.05 + k * 0.058
            p = [(xx, sg * (w(xx) - 0.009), 1.105), (xx + 0.03, sg * (w(xx) - 0.009), 1.105), (xx + 0.03, sg * (w(xx) - 0.009), 1.155), (xx, sg * (w(xx) - 0.009), 1.155)]
            m.quad(*(p if sg > 0 else p[::-1]))
        m.color(*CHROME, gloss=0.95)
        m.color(*CHROME, gloss=0.95); m.box(CAB_A + 0.4, sg * (w(CAB_A + 0.4) - 0.07), 1.2, 0.05, 0.05, 0.12)   # louvred vent
        m.color(*NONSLIP, gloss=0.2)                  # step pad on the side deck
        m.box(CAB_F + 0.15, sg * (hb(CAB_F + 0.15) - 0.1), sheer(CAB_F + 0.15) + 0.02, 0.22, 0.08, 0.02)
    # interior seen through the sunroof: cream leather U-seating, dark floor
    m.color(*DASH, gloss=0.2); m.box(CAB_A + 1.3, 0, 0.55, 1.2, w(CAB_A + 1.3) - 0.05, 0.02)
    m.color(*CREAM, gloss=0.35)
    for sg in (1, -1): m.box(CAB_A + 1.4, sg * (w(CAB_A + 1.4) - 0.3), 0.8, 1.1, 0.24, 0.2)
    m.box(CAB_A + 0.35, 0, 0.8, 0.22, w(CAB_A + 0.35) - 0.1, 0.2)

def helm(m):
    zf = 0.62                                       # cockpit floor
    m.color(*DASH, gloss=0.2)
    m.box((HELM_F + CAB_F) / 2, 0, zf, (HELM_F - CAB_F) / 2, hb(1.2) - 0.12, 0.02)
    m.color(*MAHOG, gloss=0.9)                       # cockpit coamings (inner sides)
    for sg in (1, -1):
        p = [(CAB_F, sg * (hb(CAB_F) - 0.1), zf), (HELM_F, sg * (hb(HELM_F) - 0.1), zf), (HELM_F, sg * (hb(HELM_F) - 0.1), sheer(HELM_F)), (CAB_F, sg * (hb(CAB_F) - 0.1), sheer(CAB_F))]
        m.quad(*(p[::-1] if sg > 0 else p))
    # dashboard under the windscreen with gauges, the wheel and the helm seat (starboard side, as on the taxis)
    yh = -0.45
    m.color(*MAHOG, gloss=0.9); m.box(HELM_F - 0.12, 0, sheer(HELM_F) - 0.12, 0.12, hb(HELM_F) - 0.12, 0.18)
    if not LOD:
        m.color(*BLACK, gloss=0.6)
        for k in range(4): m.tube([(HELM_F - 0.245, yh - 0.18 + 0.12 * k, 1.07), (HELM_F - 0.25, yh - 0.18 + 0.12 * k, 1.07)], 0.04, 10)
        m.color(*CHROME, gloss=0.95)
        m.tube([(HELM_F - 0.3, yh, 1.0), (HELM_F - 0.45, yh, 0.95)], 0.02, 6)
        ring = [(HELM_F - 0.47, yh + 0.2 * math.cos(2 * math.pi * k / 16), 0.95 + 0.2 * math.sin(2 * math.pi * k / 16)) for k in range(17)]
        m.color(*BLACK, gloss=0.5); m.tube(ring, 0.016, 6, caps=False)
        m.color(*CREAM, gloss=0.35)
        m.box(HELM_F - 1.0, yh, 0.95, 0.24, 0.24, 0.07); m.box(HELM_F - 1.22, yh, 1.2, 0.05, 0.23, 0.22)
        m.color(*CHROME, gloss=0.9); m.tube([(HELM_F - 1.0, yh, zf), (HELM_F - 1.0, yh, 0.88)], 0.04, 8)
    # windscreen: raked glass in a chrome frame, wrapping a little round the sides
    zt, zw = sheer(HELM_F), sheer(HELM_F) + 0.42
    wi = hb(HELM_F) - 0.12
    rake = 0.22
    m.color(*GLASS, gloss=0.98)
    m.quad((HELM_F, -wi, zt), (HELM_F, wi, zt), (HELM_F - rake, wi * 0.97, zw), (HELM_F - rake, -wi * 0.97, zw))
    for sg in (1, -1):
        p = [(HELM_F, sg * wi, zt), (HELM_F - 0.5, sg * (hb(HELM_F - 0.5) - 0.12), sheer(HELM_F - 0.5)), (HELM_F - 0.5, sg * (hb(HELM_F - 0.5) - 0.13), zw - 0.06), (HELM_F - rake, sg * wi * 0.97, zw)]
        m.quad(*(p if sg > 0 else p[::-1]))
    m.color(*CHROME, gloss=0.95)
    frame = [(HELM_F - 0.5, -(hb(HELM_F - 0.5) - 0.13), zw - 0.06), (HELM_F - rake, -wi * 0.97, zw), (HELM_F - rake, wi * 0.97, zw), (HELM_F - 0.5, hb(HELM_F - 0.5) - 0.13, zw - 0.06)]
    m.tube(frame, 0.014, 6)
    for sg in (1, -1): m.tube([(HELM_F, sg * wi, zt), (HELM_F - rake, sg * wi * 0.97, zw)], 0.014, 6)
    m.tube([(HELM_F - rake / 2, 0, zt), (HELM_F - rake, 0, zw)], 0.01, 5)
    # bimini: white canvas on chrome bows, from the windscreen back over the helm
    zt2 = 1.78
    if not LOD:
        for xb in (HELM_F - 0.25, (HELM_F + CAB_F) / 2, CAB_F + 0.08):
            wb = hb(xb) - 0.16
            bow_ = [(xb, -wb, sheer(xb)), (xb, -wb, zt2 - 0.12), (xb, -wb * 0.7, zt2 - 0.02), (xb, wb * 0.7, zt2 - 0.02), (xb, wb, zt2 - 0.12), (xb, wb, sheer(xb))]
            m.color(*CHROME, gloss=0.95); m.tube(bow_, 0.013, 6)
    m.color(*CANVAS, gloss=0.15)
    xs = [CAB_F + 0.02 + (HELM_F - 0.25 - CAB_F - 0.02) * i / 6 for i in range(7)]
    for i in range(6):
        a, b = xs[i], xs[i + 1]
        for k in range(4):
            f0 = -1 + k / 2; f1 = -1 + (k + 1) / 2
            def C(x, f):
                wb = hb(x) - 0.14
                return (x, f * wb, zt2 + 0.05 * (1 - f * f) - 0.1 * max(0.0, abs(f) - 0.7) / 0.3)
            m.quad(C(a, f0), C(b, f0), C(b, f1), C(a, f1))
            m.quad(C(a, f1), C(b, f1), C(b, f0), C(a, f0))      # underside
    # the canvas drops a short valance at the front
    a = xs[-1]
    m.quad((a, -(hb(a) - 0.14), zt2 - 0.12), (a, hb(a) - 0.14, zt2 - 0.12), (a, hb(a) - 0.14, zt2 + 0.0), (a, -(hb(a) - 0.14), zt2 + 0.0))

def fittings(m):
    if LOD: return
    # chrome searchlight on the stem, the Venezia pennant on its chrome holder
    xs_ = L / 2 - 0.28; zs = sheer(xs_) + 0.02
    m.color(*CHROME, gloss=0.97)
    m.tube([(xs_, 0, zs), (xs_, 0, zs + 0.12)], 0.035, 8)
    m.tube([(xs_ - 0.07, 0, zs + 0.2), (xs_ + 0.09, 0, zs + 0.2)], 0.065, 12)
    m.color(*(0.95, 0.95, 0.88), gloss=0.9); m.tube([(xs_ + 0.09, 0, zs + 0.2), (xs_ + 0.095, 0, zs + 0.2)], 0.058, 12)
    xf = L / 2 - 1.15; zf = sheer(xf) + 0.035
    m.color(*CHROME, gloss=0.97)
    m.tube([(xf, 0, zf), (xf, 0, zf + 0.06)], 0.05, 10); m.tube([(xf - 0.1, 0, zf + 0.09), (xf + 0.12, 0, zf + 0.1)], 0.03, 8)
    m.tube([(xf, 0, zf + 0.06), (xf, 0, zf + 0.55)], 0.008, 5)
    m.color(*WHITE, gloss=0.2)
    m.quad((xf - 0.01, 0.002, zf + 0.53), (xf - 0.32, 0.002, zf + 0.51), (xf - 0.32, 0.002, zf + 0.33), (xf - 0.01, 0.002, zf + 0.32))
    m.quad((xf - 0.32, -0.002, zf + 0.51), (xf - 0.01, -0.002, zf + 0.53), (xf - 0.01, -0.002, zf + 0.32), (xf - 0.32, -0.002, zf + 0.33))
    for x in (L / 2 - 0.65, 1.0, -1.5, -4.55):
        for sg in (1, -1): cleat(m, x, sg * (hb(x) - 0.12), sheer(x) + (0.035 if x > CAB_F else 0.0))
    # aft deck: two chrome cowl vents and the Italian flag on the stern staff
    for yv in (-0.45, 0.45):
        x = -4.15; z = sheer(x) + 0.03
        ring = [(x, yv + 0.11 * math.cos(math.pi * k / 8), z + 0.09 * math.sin(math.pi * k / 8)) for k in range(9)]
        m.tube(ring, 0.03, 8)
        m.box(x - 0.08, yv, z + 0.02, 0.1, 0.11, 0.02)
    x = -L / 2 + 0.12; z = sheer(x) + 0.03
    m.color(*BRONZE, gloss=0.7); m.tube([(x, 0, z), (x, 0, z + 0.85)], 0.014, 6)
    m.tube([(x, 0, z + 0.85), (x, 0, z + 0.89)], 0.024, 8)
    flag = [(GREEN if False else FLAGGREEN), WHITE, RED]
    for k, c in enumerate(flag):
        m.color(*c, gloss=0.15)
        xa, xb = x - 0.02 - k * 0.17, x - 0.02 - (k + 1) * 0.17
        ya, yb = 0.02 * math.sin(k * 1.3), 0.02 * math.sin((k + 1) * 1.3)
        m.quad((xa, ya, z + 0.84), (xb, yb, z + 0.82), (xb, yb, z + 0.52), (xa, ya, z + 0.54))
        m.quad((xb, yb, z + 0.82), (xa, ya, z + 0.84), (xa, ya, z + 0.54), (xb, yb, z + 0.52))
    # running gear: shaft, three-blade bronze prop, rudder
    m.color(*BRONZE, gloss=0.8)
    m.tube([(-1.5, 0, keel(-1.5) + 0.05), (-4.55, 0, -0.62)], 0.03, 6)
    for k in range(3):
        a = 2 * math.pi * k / 3
        c, s = math.cos(a), math.sin(a)
        m.quad((-4.6, 0.04 * c, -0.62 + 0.04 * s), (-4.62, 0.26 * c - 0.05 * s, -0.62 + 0.26 * s + 0.05 * c),
               (-4.68, 0.24 * c + 0.06 * s, -0.62 + 0.24 * s - 0.06 * c), (-4.66, 0.04 * c, -0.62 + 0.04 * s))
        m.quad((-4.66, 0.04 * c, -0.62 + 0.04 * s), (-4.68, 0.24 * c + 0.06 * s, -0.62 + 0.24 * s - 0.06 * c),
               (-4.62, 0.26 * c - 0.05 * s, -0.62 + 0.26 * s + 0.05 * c), (-4.6, 0.04 * c, -0.62 + 0.04 * s))
    m.color(*CHROME, gloss=0.8); m.box(-4.86, 0, -0.55, 0.12, 0.012, 0.22)

def build(livery='mahogany'):
    m = Mesh()
    hull(m, livery)
    # decks: planked foredeck from the windscreen to the stem, and the aft deck
    planked(m, HELM_F, L / 2 - 0.02, lambda x: sheer(x) + 0.0, lambda x: max(hb(x) - 0.01, 0.0))
    planked(m, -L / 2 + 0.01, CAB_A, lambda x: sheer(x), lambda x: hb(x) - 0.01, n=8)
    # side decks alongside the cabin and the cockpit
    m.color(*MAHOG_DECK, gloss=0.85)
    n = 4 if LOD else 12
    xs = [CAB_A + (HELM_F - CAB_A) * i / n for i in range(n + 1)]
    for i in range(n):
        a, b = xs[i], xs[i + 1]
        for sg in (1, -1):
            inner = 0.17 if a < CAB_F else 0.1
            p = [(a, sg * hb(a), sheer(a)), (b, sg * hb(b), sheer(b)), (b, sg * (hb(b) - inner), sheer(b)), (a, sg * (hb(a) - inner), sheer(a))]
            m.quad(*(p[::-1] if sg > 0 else p))
    cabin(m, livery)
    helm(m)
    fittings(m)
    return m

# ---------------------------------------------------------------- glTF export (for Blender)
def srgb_to_lin(c): return c ** 2.2
def write_glb(m, path):
    groups = {}
    for v in m.v:
        groups.setdefault(v[8:12], []).append(v)
    bin_ = bytearray(); accessors = []; views = []; meshes_prims = []; materials = []; names = {}
    def name_for(attr):
        g = -attr[0] - 1; c = attr[1:4]
        table = [(MAHOG, 'mahogany varnish'), (MAHOG_DECK, 'deck planks'), (CAULK, 'deck caulking'), (WHITE, 'white'), (GREEN, 'boot stripe green'),
                 (CHROME, 'chrome'), (GLASS, 'tinted glass'), (CANVAS, 'canvas'), (CREAM, 'leather cream'), (YELLOW, 'taxi plate'), (BLACK, 'black'),
                 (RED, 'flag red'), (FLAGGREEN, 'flag green'), (BRONZE, 'bronze'), (NONSLIP, 'non-slip pad'), (DASH, 'dash / floor')]
        for col, nm in table:
            if all(abs(col[i] - c[i]) < 1e-4 for i in range(3)): return nm
        return 'misc'
    for attr, vs in groups.items():
        pos = b''.join(struct.pack('<3f', v[0], v[2], -v[1]) for v in vs)            # Z-up -> glTF Y-up
        nrm = b''.join(struct.pack('<3f', v[3], v[5], -v[4]) for v in vs)
        mn = [min(v[0] for v in vs), min(v[2] for v in vs), min(-v[1] for v in vs)]
        mx = [max(v[0] for v in vs), max(v[2] for v in vs), max(-v[1] for v in vs)]
        for data, typ, extra in ((pos, 'VEC3', {'min': mn, 'max': mx}), (nrm, 'VEC3', {})):
            views.append({'buffer': 0, 'byteOffset': len(bin_), 'byteLength': len(data), 'target': 34962})
            bin_ += data
            while len(bin_) % 4: bin_ += b'\0'
            accessors.append(dict({'bufferView': len(views) - 1, 'componentType': 5126, 'count': len(vs), 'type': typ}, **extra))
        gloss = max(0.0, -attr[0] - 1); col = attr[1:4]
        nm = name_for(attr); k = names.get(nm, 0); names[nm] = k + 1
        metal = 1.0 if nm in ('chrome', 'bronze') else 0.0
        materials.append({'name': nm if k == 0 else f'{nm}.{k:03d}', 'doubleSided': True,
                          'pbrMetallicRoughness': {'baseColorFactor': [srgb_to_lin(col[0]), srgb_to_lin(col[1]), srgb_to_lin(col[2]), 1.0],
                                                   'metallicFactor': metal, 'roughnessFactor': max(0.05, 1.0 - gloss * 0.92)}})
        meshes_prims.append({'attributes': {'POSITION': len(accessors) - 2, 'NORMAL': len(accessors) - 1}, 'material': len(materials) - 1})
    gl = {'asset': {'version': '2.0', 'generator': 'GTACTV tools/procedural/taxi.py'}, 'scene': 0, 'scenes': [{'nodes': [0]}],
          'nodes': [{'name': 'Venice water taxi', 'mesh': 0}], 'meshes': [{'name': 'taxi', 'primitives': meshes_prims}],
          'materials': materials, 'accessors': accessors, 'bufferViews': views, 'buffers': [{'byteLength': len(bin_)}]}
    js = json.dumps(gl).encode()
    while len(js) % 4: js += b' '
    with open(path, 'wb') as f:
        f.write(struct.pack('<III', 0x46546C67, 2, 12 + 8 + len(js) + 8 + len(bin_)))
        f.write(struct.pack('<II', len(js), 0x4E4F534A)); f.write(js)
        f.write(struct.pack('<II', len(bin_), 0x004E4942)); f.write(bin_)

if __name__ == '__main__':
    os.makedirs(OUT, exist_ok=True)
    for livery, name in (('mahogany', 'taxi'), ('white', 'taxi_white')):
        LOD = False
        m = build(livery)
        print(name, m.write(os.path.join(ASSETS, name + '.mesh')), 'verts')
        write_glb(m, os.path.join(OUT, name + '.glb'))
        LOD = True
        print(name + '_lod', build(livery).write(os.path.join(ASSETS, name + '_lod.mesh')), 'verts')
