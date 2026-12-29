"""From the survey (survey.py) to the game: a card for every bridge, the models they need (kit.py), bridges.txt.
Bridges alike to within a few per cent share a model; a model is never stretched by more than that. The lines of bridges.txt keep
their numbers (the map editor's changes are kept by line, hb:<line>): a line that goes is left as a comment.
  python3 place.py SURVEY.json OLD_bridges.txt ASSETS/bridges"""
import sys, json, math, os, zlib, struct, hashlib, collections
import numpy as np
import kit
from cards import EXACT, GONE, NEW, NOWALL
svy, old, out = sys.argv[1:4]; S = json.load(open(svy)); lines = open(old).read().split('\n'); G = kit.G
rnd = lambda li, k: int(hashlib.md5(('%d %s' % (li, k)).encode()).hexdigest()[:8], 16) / 2 ** 32
# a race goes under these with this much air (assets/race/routes.txt, and the referee's copy on the server): a little higher than measured
# 783, 26: the only ways in for the police launch (2.45 m of air) to two places it is called to
RACES = {793: 3.4, 820: 3.4, 430: 2.45, 842: 2.45, 783: 2.6, 26: 2.7}
def card(r):
    """what the real bridge is, on the game's canal: S, a, b, W, H ... and where its middle and its skew are"""
    li = r['line']; w0, w1 = r['water']; W = r['W']; wd = r['wd'] or {}
    if wd.get('w') and .6 < wd['w'] / W < 1.7: W = wd['w'] if not r['osm'] else (W + wd['w']) / 2
    if wd.get('w') and wd['w'] > 9 and W < 9: W = min(14, wd['w'])
    W = max(1.3, W); k0, k1 = r['banks']; k = (k0 + k1) / 2 if abs(k0 - k1) < .9 else 0; k = max(-.55, min(.55, k)); k = 0 if abs(k) < .04 else k
    if r['odd'] or abs(k) > .42: k = max(-.2, min(.2, k))
    slack = max(abs(k0 - k), abs(k1 - k)) * W / 2; slack = min(slack, 1.6); mid = (w0 + w1) / 2; span = w1 - w0
    a = max(mid - r['real'][0], span / 2 + .45 + slack); b = max(r['real'][1] - mid, span / 2 + .45 + slack)
    a = min(a, span / 2 + 8.5); b = min(b, span / 2 + 8.5)
    # a house is in the way of the last steps: the flight is shorter there
    ha, hb = r['house']; 
    if ha and ha + mid > span / 2 + .3: a = min(a, max(ha + mid, span / 2 + .45 + slack))
    if hb and hb - mid > span / 2 + .3: b = min(b, max(hb - mid, span / 2 + .45 + slack))
    m = wd.get('m') or []; q = rnd(li, 'face'); p = rnd(li, 'para'); H = wd.get('h')
    if not H or not 1.6 < H < 5: H = min(3.5, max(2.6, 1.95 + .095 * span))      # nobody measured it: as high as the police launch needs (2.45 m)
    H = max(1.75, min(H, span * .5 + 1.35, 1.1 + min(a, b) * .52))          # room for the steps
    H = max(H, RACES.get(li, 0))
    # both flights alike where they nearly are, sizes in steps of a hand's breadth: neighbours in size can share a model
    if abs(a - b) < 1.3 and not (ha or hb): a = b = max(a, b)
    c = dict(kind='arch', S=span + .1, a=a, b=b, W=W, H=H)
    wood = any(x in ('legno', 'legname') for x in m) or 'wood' in (r['surface'] or []); ferro = 'ferro' in m or 'acciaio' in m; stone = "pietra d'Istria" in m or 'pietra' in m; brick = 'mattone' in m
    if r['road']:                                  # the Lido's streets: no steps, a gentle hump
        W = max(W, 5.0); H = max(1.75, min(2.2, 1.6 + .04 * span), RACES.get(li, 0)); run = 4.0 if H < 2.4 else 7.0; return dict(kind='arch', S=span + .1, a=max(a, span / 2 + run), b=max(b, span / 2 + run), W=W, H=H, ramp=1, zs=min(H - .35, 1.0), face='brick' if q < .5 else 'istria', para='bars' if p < .6 else 'wall'), mid, k
    if wood and span > 7 and W > 1.8: c = dict(kind='woodarch', S=span + .1, a=max(a, span / 2 + 1.2), b=max(b, span / 2 + 1.2), W=W, H=H, top=H + .55)
    elif span > 17 and not stone and not brick: c.update(kind='steelarch', top=H + .7, face='brick', para='bars', a=max(a, span / 2 + 1), b=max(b, span / 2 + 1))
    elif (ferro and not brick and not stone and W < 3.2 and span < 13 and p < .6) or (wood) or (W < 1.75 and span < 9 and not brick and not stone): c = dict(kind='girder', S=span + .1, a=max(a, span / 2 + .9), b=max(b, span / 2 + .9), W=W, top=H + .3, para='cross' if p < .3 else 'bars', face='brick' if q < .6 else 'istria')
    else:
        face = 'brick' if brick else 'istria' if stone else None
        if not face: face = 'istria' if (W > 5 or q < .24) else 'brick' if q < .52 else 'worn' if q < .72 else 'ochre' if q < .87 else 'pink'
        if ferro: para = 'bars' if p < .5 else 'scroll' if p < .75 else 'cross'
        elif face == 'istria': para = 'balusters' if (span > 6 and W > 3 and p < .62) else 'wall' if p < .3 else 'bars' if p < .62 else 'scroll' if p < .84 else 'cross'
        elif face in ('ochre', 'pink'): para = 'wall' if p < .7 else 'bars'
        else: para = 'wall' if p < .38 else 'bars' if p < .68 else 'scroll' if p < .86 else 'cross'
        if r['name'] in NOWALL: para = 'none'
        c.update(face=face, para=para)
        # what nobody wrote down (the wall's material, the railing) is free: any of the usual pairs, so that a bridge of the same size can serve
        F = [face] if (brick or stone or W > 5) else ['istria', 'brick', 'worn', 'ochre', 'pink']; I = ['bars', 'scroll', 'cross']; r['_free'] = {f: (['none'] if para == 'none' else I if ferro else (['balusters'] if span > 6 and W > 3 else []) + ['wall'] + I) for f in F}
    return c, mid, k
def rounded(c): return {k: (round(v, 2) if isinstance(v, float) else v) for k, v in c.items()}
SIZES = ('S', 'a', 'b', 'W', 'H', 'top')
def fits(m, c, free=None):
    """is model card m good for card c: sx, sy, mirrored, or None. The clear span never narrower, the feet always on the banks"""
    if any(m.get(k) != c.get(k) for k in set(m) | set(c) if k not in SIZES + (('face', 'para') if free else ())): return None
    if free and m['para'] not in free.get(m['face'], ()): return None
    for mir in (0, 1):
        ma, mb = (m['b'], m['a']) if mir else (m['a'], m['b'])
        t = 1.2 + .08 * (c['a'] + c['b']); lo = max(.91, (c['S'] / 2 + .3) / min(ma, mb), (c['S'] - .17 * c['S'] ** .8) / m['S']); hi = min(1.09, (c['S'] + .17 * c['S'] ** .8) / m['S'], (c['a'] + t) / ma, (c['b'] + t) / mb)
        if lo > hi: continue
        s = min(max((c['a'] + c['b']) / (ma + mb), lo), hi); sy = c['W'] / m['W']
        if not .87 < sy < 1.15: continue
        if ma * s < c['a'] - 1.6 or mb * s < c['b'] - 1.6: continue
        h = c.get('H', c.get('top')); g = m.get('H', m.get('top'))
        if abs(h - g) > .3: continue
        return s, sy, mir
    return None
models = []; where = {}; res = {}; report = []
def add(c, li, exact=None, free=None, at=None):
    c = rounded(c)
    if not exact:
        best = None
        for i, (m, n, own) in enumerate(models):
            if own: continue
            if li in RACES and m.get('H', m.get('top')) < c.get('H', c.get('top')) - .02: continue
            f = fits(m, c, free)
            if not f: continue
            d = min([math.hypot(at[0] - q[0], at[1] - q[1]) for q in where.get(i, ())] or [900]); g = abs(math.log(f[0])) * 6 + abs(math.log(f[1])) * 3 + len(n) * .02 + (1.5 if d < 90 else 0)      # not twice the same side by side
            if best is None or g < best[0]: best = (g, i, f)
        if best: _, i, f = best; models[i][1].append(li); where.setdefault(i, []).append(at); return i, f
        where.setdefault(len(models), []).append(at)
    models.append([c, [li], exact]); return len(models) - 1, (1.0, 1.0, 0)
rows = {r['line']: r for r in S['rows']}; dead = {}
for li, r in rows.items():
    if li in GONE: dead[li] = GONE[li]
    elif not r['water'] and li not in EXACT: dead[li] = 'no water here'
seen = []
order = sorted((r for li, r in rows.items() if li not in dead and li not in EXACT), key=lambda r: -(r['water'][1] - r['water'][0]))
for r in order:                       # two old models on one real bridge
    t = next((q for q in seen if math.hypot(q['x'] - r['x'], q['y'] - r['y']) < 2.2), None)
    if t: dead[r['line']] = 'the same bridge as line %d' % t['line']; continue
    seen.append(r)
def put(li, i, f, x, y, rot, skew=0.0, lift=0.0):
    s, sy, mir = f; rot = rot + (180 if mir else 0); rot = (rot + 180) % 360 - 180
    res[li] = 'bridge_k_%03d %.2f %.2f %.2f %.4f %.4f 1.0000' % (i, x, y, rot, s, sy) + (' %.2f %.3f' % (lift, skew) if skew or lift else '')
for li, e in EXACT.items():
    i, f = add(e['card'], li, e['name']); put(li, i, f, e['x'], e['y'], e['rot'], e.get('skew', 0), e.get('lift', 0))
for r in seen:
    c, mid, k = card(r); i, f = add(c, r['line'], None, r.get('_free'), (r['x'], r['y'])); t = math.radians(r['rot']); put(r['line'], i, f, r['x'] + mid * math.cos(t), r['y'] + mid * math.sin(t), r['rot'], k); report.append((r['line'], r['name'], c, k))
new = []
for e in NEW:
    if 'card' in e: i, f = add(e['card'], -1, e['name']); res[-len(new) - 1] = None; put(-len(new) - 1, i, f, e['x'], e['y'], e['rot'], e.get('skew', 0)); new.append(res.pop(-len(new) - 1))
print(len(res) + len(new), 'bridges on', len(models), 'models')
if 'count' in sys.argv: sys.exit()
txt = []
for li, l in enumerate(lines):
    k = l.split()
    if li == 0: txt.append('# mesh  x  y  rotDeg  sx  sy  sz  [lift  skew]   (tools/bridges/place.py; the line numbers are the map editor\'s names: never delete a line)')
    elif li in res: txt.append(res[li])
    elif li in dead or (k and k[0].startswith('bridge_timber')): txt.append('# %s' % dead.get(li, GONE.get(li, 'gone')))
    else: txt.append(l)
while txt and not txt[-1]: txt.pop()
open(os.path.join(out, 'bridges.txt'), 'w').write('\n'.join(txt + new) + '\n')
def write(p, a): open(p, 'wb').write(zlib.compress(struct.pack('>i', len(a)) + a.astype('>f4').tobytes(), 9))
for f in os.listdir(out):
    if f.startswith('bridge_k_') and 'atlas' not in f: os.remove(os.path.join(out, f))
def hull(a, n=48):
    """all the game reads when it starts: the underside and the top of the bridge at 48 places along it (core/BridgeBlocks, the camera, the rain)"""
    P = a[:, :3].reshape(-1, 3, 3).astype(float); x0, x1 = P[..., 0].min(), P[..., 0].max(); hw = np.abs(P[..., 1]).max(); lo = np.full(n, 9e9); hi = -lo; t = np.linspace(0, 1, 60)
    for i, j in ((0, 1), (1, 2), (2, 0)):
        q = P[:, i, None] * (1 - t[None, :, None]) + P[:, j, None] * t[None, :, None]; k = np.rint((q[..., 0] - x0) / (x1 - x0) * (n - 1)).astype(int); np.minimum.at(lo, k, q[..., 2]); np.maximum.at(hi, k, q[..., 2])
    v = []
    for k in range(n):
        if hi[k] < lo[k]: lo[k], hi[k] = lo[k - 1], hi[k - 1]
        x = x0 + (x1 - x0) * k / (n - 1); v += [(x, y, z, 0, 0, 1, 0, 0, 277, 1, 1, 1) for y, z in ((-hw, lo[k]), (hw, lo[k]), (0, hi[k]))]
    return np.array(v, np.float32)
tot = [0, 0, 0, 0]; cards_ = []
for i, (c, l, own) in enumerate(models):
    n = os.path.join(out, 'bridge_k_%03d' % i)
    was = 1 << 30
    for d, suf in enumerate(('', '_lod', '_lod2', '_lod3')):
        a = kit.build(c, d); tot[d] += len(a) // 3; write(n + suf + '.mesh', a)
        if len(a) >= was: sys.exit('model %d (%s): level %d is not lighter than the one before' % (i, c['kind'], d))
        was = len(a)
    write(n + '_hull.mesh', hull(kit.build(c, 1))); open(n + '.lods', 'w').write('levels 60 160 420\n'); cards_.append(dict(model=i, name=own, used=len(l), card=c))
json.dump(cards_, open(os.path.join(os.path.dirname(svy), 'cards.json'), 'w'))
# the types file: length and width of every model, for tools
T = [l for l in open(os.path.join(out, 'bridge_types.txt')) if not l.startswith('k_') and not l.startswith('timber')]; T += ['k_%03d %.2f %.2f\n' % (i, m[0]['a'] + m[0].get('b', m[0]['a']), m[0]['W']) for i, m in enumerate(models)]; open(os.path.join(out, 'bridge_types.txt'), 'w').writelines(T)
print(len(res) + len(new), 'bridges on', len(models), 'models;', len(dead), 'lines gone; triangles at each level', tot); print(collections.Counter(m[0]['kind'] + ' ' + str(m[0].get('face', '')) + ' ' + str(m[0].get('para', '')) for m in models for _ in m[1]).most_common(40)); print('skewed', sum(abs(k) > .04 for *_, k in report))
for li, w in sorted(dead.items()): print('gone', li, lines[li].split()[0:3], w)
