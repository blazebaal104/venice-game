"""Rewrites assets/boats/catalog.txt for the boats of fleet.py: motors, plates, names, fenders and lines where the new hulls have them, more colours, the
new models at the end (numbers never change: berths and traffic remember them).  python3 tools/boats/catalog.py"""
import os, random, sys, math
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import kit, fleet, signs; from kit import *; from make import Lay, OUT, MOVING
CAT = os.path.join(OUT, '../catalog.txt')
def has(n): return os.path.exists('%s/%s.mesh' % (OUT, n))
def info(name, c={}):
    if name not in c: kit.LOD = 1; c[name] = fleet.BOATS[name](Made(), Lay()); kit.LOD = 0
    return c[name]
REG = [l.split()[0] for l in open(os.path.join(HERE, 'cells.txt')) if l.startswith('reg_')]
HPS = dict(dinghy=[2.5, 4, 6], sandolo=[], sciopon=[], passera=[4, 6, 9.9, 15], barchino=[9.9, 15, 20, 25, 40], barchino_vtr=[9.9, 15, 20], barchino_alu=[9.9, 15, 20], cofano=[15, 25, 40, 40], patanella=[9.9, 15, 20], topetta=[20, 25, 40], vallesana=[25, 40], sanpierota=[4, 6, 9.9], pescatore_laguna=[40, 60], gommone_45=[15, 25, 40], rib=[40, 60, 90], rib_80=[150, 200], open_55=[40, 60, 90], open_70=[115, 150], lancia=[60, 90, 115], fisherman_62=[90, 115], bowrider_60=[90, 115], cuddy_65=[90, 115, 150], cruiser=[115, 150, 200], walkaround_75=[150, 200], cabinato_85=[200], pilotina_65=[90, 115])
G = lambda r, g, b, l=.6: (-1 - l, r, g, b)
HULLS = [G(.85, .86, .85), G(.85, .86, .85), G(.78, .74, .62), G(.03, .08, .22), G(.05, .20, .38), G(.38, .58, .66), G(.03, .22, .13), G(.45, .05, .04), G(.04, .04, .05), G(.62, .64, .62), G(.72, .50, .10), G(.32, .46, .36)]
TRIM = [G(.03, .08, .25), G(.45, .04, .03), G(.03, .22, .12), G(.04, .04, .045), G(.70, .52, .12), G(.40, .60, .68), G(.80, .80, .78)]
INSIDE = [G(.80, .80, .77, .25), G(.74, .72, .66, .25), G(.58, .62, .62, .25), G(.50, .60, .64, .25)]; WOODIN = [G(.60, .44, .27, .2), G(.52, .60, .58, .2), G(.70, .67, .58, .2), G(.36, .48, .50, .2)]
BOTTOM = [G(.32, .05, .04, .2), G(.03, .06, .18, .2), G(.03, .03, .03, .2), G(.05, .16, .10, .2)]; CLOTH = [G(.03, .08, .24, .1), G(.04, .16, .10, .1), G(.40, .42, .43, .1), G(.72, .70, .62, .1), G(.36, .05, .05, .1), G(.55, .36, .18, .1)]; SEAT = [G(.75, .72, .64, .2), G(.04, .10, .26, .2), G(.35, .04, .05, .2), G(.70, .70, .70, .2), G(.36, .22, .12, .2)]
WOODH = [(26., .42, .19, .08), (26., .52, .26, .11), (26., .34, .13, .05), (26., .60, .36, .17)]; TUBE = [G(.32, .34, .36, .2), G(.05, .05, .055, .2), G(.72, .72, .70, .2), G(.70, .22, .04, .2), G(.04, .10, .28, .2)]
def paints(name, r):
    a = r.choice(HULLS); wood_ = name in ('sandolo', 'caorlina', 'puparin', 'batela', 'mascareta', 'topa', 'topetta', 'vallesana', 'patanella', 'topo', 'gozzo_60', 'gozzo_cabinato_75', 'sanpierota', 'barca_remi', 'bragozzo', 'pescatore_laguna', 'passera')
    b = r.choice([t for t in TRIM if t[1:] != a[1:]]); c = r.choice(WOODIN if wood_ else INSIDE); return [a, b, c, r.choice(BOTTOM), r.choice(TUBE if name in ('rib', 'rib_80', 'gommone_45') else CLOTH), r.choice(SEAT)]
VARNISHED = ('motoscafo', 'taxi_limousine', 'lancia_granturismo', 'navetta_hotel', 'motoscafo_epoca', 'runabout_mogano')
NOPLATE = ('gondola', 'gondolino', 'pupparino_regata', 'sandolo_regata', 'caorlina_regata', 'mascareta', 'kayak', 'vela_laguna', 'dinghy')
OFFICIAL = ('vigili_fuoco', 'guardia_costiera', 'veritas', 'poste', 'frigo', 'funebre')
def parts(name, L, Bm, hp, covered, r, prop):
    d = info(name); h = d['hull']; o = []; add = lambda n, x, y, z, a=0., e=0.: o.append('%s@%.3f,%.3f,%.3f,%.4f,%.3f' % (n, x, y, z, a, e)); rib = name in ('rib', 'rib_80', 'gommone_45'); B2 = Bm / 2; zt = lambda s: d['sheer'] if rib else h.top(s)
    for k in MOVING:
        if has('%s_%s' % (k, name)): add('%s_%s' % (k, name), 0, 0, 0)
    if d.get('motor') and hp:
        x, y, z = d['motor']; e = 1.15 if r.random() < .5 else 0.; c = r.choice(('black', 'black', 'grey', 'white')); add('ob_%g_%s' % (hp, c), x, y, z, 0, e); add('prop_ob_%g' % hp, x, y, z, 0, e)
    if covered: add('cover_' + name, 0, 0, 0)
    if name not in NOPLATE and not rib:
        s = .80; z = h.top(s) - (.30 if h.top(s) > .75 else .22); q = REG[r.randrange(len(REG))]
        for sd in (1, -1):
            x = h.at(s, z)[0]; a = h.at(h.s_of(x + .2, z), z, 0, 1); b = h.at(h.s_of(x - .2, z), z, 0, 1); m_ = (a + b) / 2; y = max(m_[1], h.at(h.s_of(x, z), z)[1]) + .012; run = math.atan2(a[1] - b[1], a[0] - b[0]); add(q, x, sd * y, z, run if sd > 0 else math.pi - run)
        if name not in OFFICIAL and h.top(.12) > .5 and r.random() < .55:
            k = 'name_%d' % r.randrange(len(signs.NAMES)); s = .14; z = h.top(s) - .20
            for sd in (1, -1): x = h.at(s, z)[0]; a = h.at(h.s_of(x + .25, z), z); b = h.at(h.s_of(x - .25, z), z); y = max((a[1] + b[1]) / 2, h.at(h.s_of(x, z), z)[1]) + .012; run = math.atan2(a[1] - b[1], a[0] - b[0]); add(k, x, sd * y, z, run if sd > 0 else math.pi - run)
    if name != 'gondola' and r.random() < .7 and L > 3.4 and not name.endswith('regata') and name not in ('gondolino', 'kayak'):
        c = r.choice(('fender_w', 'fender_b')); 
        for x in ((-.22, .14) if L < 6.5 else (-.27, 0., .20)): s = h.s_of(x * L); add(c, x * L, (B2 + .06 if rib else h.half(s) + .13), zt(s) - .02)
    for s in (.05, .90):
        y = (B2 * .7 if rib else h.half(s) * .86); z = zt(s) + .02; ln = min((.8, 1.2, 1.6), key=lambda q: abs(q - (B2 + .35 - y + .45))); rs = min((.3, .55, .8, 1.05), key=lambda q: abs(q - (1.15 - z))); add('line_%g_%g' % (ln, rs), h.x(s, 1.), y, z)
    return o
# the new models: family (who drives it, where it is moored), sizes, material, propulsion, how many
NEW = [('cofano', 'barchino', 5.2, 1.95, 'plastic', 'outboard', 8), ('patanella', 'barchino', 4.9, 1.70, 'wood', 'outboard', 6), ('vallesana', 'topa', 7.0, 1.85, 'wood', 'outboard', 4), ('topo', 'topa', 9.2, 2.60, 'wood', 'inboard', 5), ('sloop_85', 'bragozzo', 8.5, 2.70, 'plastic', 'inboard', 6), ('yacht_12', 'cruiser', 12.2, 3.75, 'plastic', 'inboard', 3), ('houseboat_10', 'barge', 10.4, 3.50, 'plastic', 'inboard', 3)]
MORE = {m: 2 for m in ('open_55', 'open_70', 'bowrider_60', 'cuddy_65', 'fisherman_62', 'walkaround_75', 'cabinato_85', 'pilotina_65', 'gozzo_60', 'gozzo_cabinato_75', 'topetta', 'sanpierota', 'barchino_vtr', 'barchino_alu', 'gommone_45', 'rib_80', 'pescatore_laguna', 'barca_remi', 'vela_laguna', 'corriere', 'kayak')}
fm = lambda p: ' '.join('%g,%g,%g,%g' % tuple(round(q, 4) for q in x) for x in p)
if __name__ == '__main__':
    old = [l.rstrip('\n') for l in open(CAT)]; head = old[0]; out = []; n = 0; last = {}; seen = {}
    newer = {m[0] for m in NEW}; rows = [l for l in old[1:] if l.strip()]
    base = [l for l in rows if not l.split('|')[-1].strip().endswith('#+')]            # what this tool added before is made again
    for l in base:
        s = l.split('|'); w = s[0].split(); m = w[1].split('/')[-1]; r = random.Random('%s %s' % (m, w[0]))
        if m in fleet.BOATS and m not in newer:
            hp = float(w[6]); hs = HPS.get(m); hp = r.choice(hs) if hs else (0 if hs is not None or w[5] == 'row' else hp); cov = 'cover_' in s[2] and has('cover_' + m) and (info(m).get('cover') is not None); p = [tuple(float(q) for q in x.split(',')) for x in s[1].split()]
            if m in HPS and hp and w[5] == 'row' and m != 'dinghy': hp = 0
            k = seen.get(m, 0); seen[m] = k + 1
            if m not in OFFICIAL and m != 'gondola' and k % 3: p = paints(m, r)
            if m in ('mascareta', 'gondolino', 'pupparino_regata', 'sandolo_regata', 'caorlina_regata'): p[0] = [G(.45, .62, .70), G(.75, .55, .10), G(.05, .28, .15), G(.70, .30, .35), G(.80, .80, .78), G(.05, .10, .35), G(.42, .10, .06), G(.32, .18, .34), G(.60, .28, .08)][int(w[0]) % 9]; p[2] = WOODIN[0]
            w[5] = 'outboard' if hp and m in HPS else w[5]; w[6] = '%g' % hp; l = '%s | %s | %s' % (' '.join(w), fm(p), ' '.join(parts(m, float(w[2]), float(w[3]), hp, cov, r, w[5]))); last[m] = (w, p)
        else:
            q = []
            for x in s[2].split():
                k, t = x.split('@') if '@' in x else (x, '')
                if k.startswith('reg_') and k not in REG: k = REG[sum(map(ord, k)) % len(REG)]
                q.append(k + ('@' + t if t else ''))
                if k.startswith('ob_'): q.append('prop_' + '_'.join(k.split('_')[:2]) + '@' + t)
            q = [x for i, x in enumerate(q) if not (x.startswith('prop_ob') and x in q[:i])]; l = '%s|%s| %s' % (s[0], s[1], ' '.join(q))
        assert int(w[0]) == n or w[0] == '907', (w[0], n); out.append(l); n += 1
    def add(m, fam, L, B_, mat, prop, hp, r):
        global n
        cov = info(m).get('cover') is not None and r.random() < .3; p = paints(m, r)
        if m in ('corriere',): p[0] = r.choice(HULLS[:6])
        out.append('%d %s %.2f %.2f %s %s %g | %s | %s #+' % (n, fam if fam == m else fam + '/' + m, L, B_, mat, prop, hp, fm(p), ' '.join(parts(m, L, B_, hp if m in HPS else 0, cov, r, prop)))); n += 1
    for m, k in MORE.items():
        w, p = last[m]
        for i in range(k): r = random.Random('%s more %d' % (m, i)); add(m, w[1].split('/')[0], float(w[2]), float(w[3]), w[4], w[5], r.choice(HPS[m]) if HPS.get(m) else float(w[6]), r)
    for m, fam, L, B_, mat, prop, k in NEW:
        for i in range(k): r = random.Random('%s new %d' % (m, i)); add(m, fam, L, B_, mat, prop, r.choice(HPS[m]) if HPS.get(m) else {'topo': 60, 'sloop_85': 20, 'yacht_12': 370, 'houseboat_10': 50}[m], r)
    open(CAT, 'w').write('\n'.join([head] + out) + '\n'); print(n, 'boats of', len({l.split()[1] for l in out}), 'models')
