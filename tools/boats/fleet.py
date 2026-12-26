"""Every boat of the traffic and of the moorings, one function each: what it is, from the keel up. Sizes from the real ones (README.md)."""
from kit import *
import kit
from fit import *

BOATS = {}
def boat(name):
    def d(f): BOATS[name] = f; return f
    return d

# ---------------------------------------------------------------- the wooden boats of the lagoon with a motor
def topa_(m, lay, L, B, sheer, cabin=False, motor='out', stripe=True, posts=True, kind=0):
    """topa: flat bottom, high rounded bow with its post, decked fore and aft, a wide open well"""
    h = Hull(L, B, sheer, draft=.24, stern=.72, mid=.46, full=2.3, blunt=.80, aft=1.8, chine=.74, flare=.05, rocker=(.10, .30), rake=(.10, .42), th=.035, chine_up=(.05, .45)); zf = .10
    h.skin(m, A, strake=B_ if stripe else None, strakek=.84, line=.06); sa, sb = .15, .72
    h.inside(m, zf, C, sa, sb, floor=C, ribs=C, rib=.40)
    h.deck(m, sb, 1., OAK, camber=.05, ends='0'); h.wall(m, sb, zf, h.top(sb) + .02, OAK, face=-1)
    h.deck(m, 0, sa, OAK, camber=.02, ends='1'); h.wall(m, sa, zf, h.top(sa) + .005, OAK, face=1)
    w = lambda s: max(0., h.half(s) - .24); h.deck(m, sa, sb, OAK, inner=w, n=seg(16, 5), nc=1, lip=.035)
    h.rail(m, OAK, w=.07, up=.03, down=.05, out=.03); h.strip(m, DARKW, z=.17, w=.05, t=.028, n=seg(22, 7)); m.cut(-9, C, C)
    # coaming round the well
    n = seg(14, 5)
    for sd in (1, -1): S = h.st(sa, sb, n); m.sweep([v(h.x(s, 1.), sd * w(s), h.top(s) - .01) for s in S], [(.012, 0), (.012, .07), (-.012, .07), (-.012, -.03)], OAK, [v(0, sd, 0)] * (n + 1), flip=sd > 0)
    x0 = h.x(sa, 1.); x1 = h.x(sb, 1.); floorboards(m, h, x0 + .1, x1 - .1, zf, h.at(.5, zf, .05)[1] * .78, 6)
    # the post at the bow, bitts aft
    p = h.pt(1., 1.); m.box((p[0] - .07, 0, p[2] + .05), (.13, .09, .46), DARKW, .018); 
    if not kit.LOD: m.cyl((p[0] - .07, -.11, p[2] + .18), (p[0] - .07, .11, p[2] + .18), .016, ZINC, 6)
    for sd in (1, -1): q = h.pt(.05, 1., ins=.12, side=sd); bollard(m, (q[0], q[1], q[2] - .01), .17)
    for k in ((.06, .30) if False else ()): pass
    coil(m, (h.x(.86, 1.), .05, h.zd(.86, 0) + .0), .13); return h, zf, sa, sb, w
B_ = B
@boat('topa')
def topa(m, lay):
    h, zf, sa, sb, w = topa_(m, lay, 7.6, 2.35, (.72, .60, 1.08)); xb = h.x(sa, 1.); xf = h.x(sb, 1.)
    for x in (-.30, .92): thwart(m, h, x, .47, .27, ins=.035); lay.seat(x, .45, .47, zf, 0., 'bench'); lay.seat(x, -.45, .47, zf, 0., 'bench')
    bench(m, (xb + .24, 0, .48), (.46, 1.30), zf, cushion=F, base=C, t=.07)
    enginebox(m, (-1.35, 0, zf), (.95, .72, .42), C, top=OAK, exhaust=False)
    lay.helm('sit', (xb + .26, .30, .48)); lay.seat(xb + .26, -.36, .48, zf, 0., 'bench'); a = h.pt(0, 1.)
    # the tiller comes over the transom to the helmsman
    g = (xb + .42, .04, .74); r = (a[0] - .06, 0, a[2] + .07)
    with m.into('tiller'): m.tube([r, lerp(np.array(r), np.array(g), .5) + v(0, 0, .03), g], [.030, .025, .019], OAK, 7)
    with m.into('rudder'): m.box((a[0] - .10, 0, a[2] - .28), (.06, .07, .74), DARKW, .012); m.box((a[0] - .27, 0, -.22), (.42, .035, .62), D, .014)
    hub = inboard(m, h, a[0] + .30, .17, rudder=False); lay.tiller(g, r); lay.lever((-1.97, -.08, .62)); lever(m, (-1.97, -.08, .62)); lay.horn((-1.86, .22, .58)); lay.prop(hub)
    if not kit.LOD: horn(m, (h.x(.90, 1.), -.16, h.zd(.90, .16)), 0., 1); bucket(m, (.6, .55, zf + .02)); tank(m, (.62, -.5, zf + .02)); bicolour(m, (h.x(.955, 1.), 0, h.zd(.955, 0) + .02)); rope(m, (xf + .3, .3, h.zd(.78, .3) + .02), (xf - .5, .75, .30), .02); ring(m, h.pt(1., .78) + v(.02, 0, 0), .04, 'y')
    for sd in (1, -1): lay.board(.2, sd * h.half(.5), h.top(.5))
    return dict(hull=h, lid=(h, sa, sb), cover=lambda q: cover(q, h, .04, .80, .20), grime=.35)

# ---------------------------------------------------------------- rowing boats of the lagoon
def rower(m, lay, L, B, sheer, stern, zf=.06, bow=.80, aft=.12, forc=((-.35, 1), (.45, -1)), rake=(.18, .55), rocker=(.12, .26), draft=.10, mid=.47, full=2.0, blunt=1., aftp=1.7, seats=((.05, .20),), chine=.70, wood_=C, trim=OAK, ferro=False, regatta=False, oars=2, flare=.03, rk=2.2, sternpost=False, cv=True, rdx=.22, rdy=.55):
    h = Hull(L, B, sheer, draft=draft, stern=stern, mid=mid, full=full, blunt=blunt, aft=aftp, chine=chine, flare=flare, rocker=rocker, rake=rake, th=.022, chine_up=(.12, .35), rk=rk)
    h.skin(m, A, strake=B_, strakek=.88, line=.03, ns=seg(24, 11 if L > 8 else 9)); h.inside(m, zf, wood_, aft, bow, floor=wood_, ribs=wood_, rib=.34); 
    h.deck(m, bow, 1., A if regatta else trim, camber=.04, ends='0', n=seg(9, 3)); h.wall(m, bow, zf, h.top(bow) - .01, trim, face=-1); h.deck(m, 0, aft, A if regatta else trim, camber=.03, ends='1', n=seg(6, 2)); h.wall(m, aft, zf, h.top(aft) - .01, trim, face=1)
    h.rail(m, trim, w=.045, up=.014, down=.035, out=.018); h.strip(m, trim, z=.085, w=.022, t=.014, n=seg(18, 6))
    x0 = h.x(aft, 1.); x1 = h.x(bow, 1.); floorboards(m, h, x0 + .25, x1 - .2, zf, h.at(.5, zf, .02)[1] * .72, 4, t=.014)
    for x, z in seats: thwart(m, h, x, zf + z, .19, .024, trim); lay.seat(x, .0, zf + z, zf, 0.)
    forc = [(x, -sd) for x, sd in forc]          # (whoever rows astern has his forcola to starboard)
    for x, sd in forc: q = h.pt(h.s_of(x), 1., side=sd); forcola(m, (q[0], q[1] - sd * .035, q[2] + .10), .0, .95)
    q = h.pt(h.s_of(forc[0][0]), 1., side=-1); lay.row((q[0], q[1] + .035, q[2] + .10), .95, zf + .015, rdy, rdx)
    if oars:
        for i in range(oars): y = (.47 - .09 * i) * B / 1.4; oar(m, (x0 + .5, y, zf + .06 + .22), (min(x1 + .9, x0 + 4.2), y * .8, h.top(.8) * .9 + .04), .7)
    p = h.pt(1., 1.); 
    if not kit.LOD: ring(m, h.pt(1., .75) + v(.015, 0, 0), .03, 'y'); coil(m, (h.x(min(.9, bow + .08), 1.), 0, h.zd(.9, 0) + 0), .10)
    xh = forc[0][0] - .15; lay.helm('stand', (xh, -.12 * forc[0][1], zf + .015)); lay.oar()
    for x, sd in forc[1:]: lay.stand(x - .15, -.10 * sd, zf + .015)
    for sd in (1, -1): lay.board(0, sd * h.half(.5), h.top(.5))
    return h, dict(lid=(h, aft, bow), grime=.12 if regatta else .3, hull=h, cover=(lambda q: cover(q, h, .05, .9, .12)) if cv else None)
@boat('sandolo')
def sandolo(m, lay): return rower(m, lay, 6.9, 1.32, (.42, .30, .56), .30, seats=((1.15, .19), (-1.25, .19)), oars=1)[1]
@boat('sciopon')
def sciopon(m, lay): return rower(m, lay, 5.4, 1.20, (.36, .27, .46), .22, bow=.70, aft=.14, forc=((-.35, 1),), rake=(.12, .45), oars=1, seats=((-1.1, .17),))[1]
@boat('mascareta')
def mascareta(m, lay): return rower(m, lay, 7.0, 1.50 * .82, (.38, .29, .55), .16, regatta=True, forc=((-1.15, 1), (.85, -1)), rake=(.18, .60), seats=(), full=1.8)[1]
@boat('puparin')
def puparin(m, lay): return rower(m, lay, 8.4, 1.40, (.62, .31, .62), .10, rake=(.75, .62), rocker=(.26, .28), forc=((-2.4, 1), (.9, -1)), aft=.10, seats=((-.2, .22), (1.6, .22)), aftp=2.1)[1]
@boat('pupparino_regata')
def puparin_r(m, lay): return rower(m, lay, 8.5, 1.24, (.66, .30, .64), .07, rake=(.85, .66), rocker=(.28, .30), regatta=True, forc=((-2.5, 1), (.9, -1)), aft=.10, seats=(), aftp=2.1, oars=0)[1]
@boat('gondolino')
def gondolino(m, lay): return rower(m, lay, 10.5, 1.12, (.72, .28, .80), .0, rake=(1.15, 1.1), rocker=(.30, .32), regatta=True, forc=((-3.0, 1), (1.3, -1)), aft=.12, bow=.84, seats=(), aftp=1.9, mid=.5, oars=0, rdy=.38)[1]
@boat('sandolo_regata')
def sandolo_r(m, lay): return rower(m, lay, 8.6, 1.34, (.42, .30, .58), .26, regatta=True, forc=((-2.4, 1), (-.7, -1), (.6, 1), (1.9, -1)), seats=(), oars=0)[1]
@boat('batela')
def batela(m, lay): return rower(m, lay, 7.4, 1.60, (.66, .38, .74), .22, rake=(.35, .55), rocker=(.20, .28), forc=((-1.7, 1), (.5, -1)), seats=((-.4, .22), (1.3, .22)), draft=.13, oars=0)[1]
@boat('caorlina')
def caorlina(m, lay): return rower(m, lay, 9.8, 2.02, (.92, .46, .92), .0, zf=.08, rake=(.62, .62), rocker=(.34, .34), forc=((-2.9, 1), (-1.5, -1), (-.2, 1), (1.1, -1), (2.3, 1)), mid=.5, aftp=2.0, full=2.0, seats=((-1.0, .26), (1.55, .26)), aft=.14, bow=.86, draft=.15, oars=3)[1]
@boat('caorlina_regata')
def caorlina_r(m, lay): return rower(m, lay, 10.2, 1.78, (.94, .44, .94), .0, zf=.08, rake=(.66, .66), rocker=(.34, .34), forc=((-3.3, 1), (-2.1, -1), (-.9, 1), (.3, -1), (1.5, 1), (2.7, -1)), mid=.5, aftp=2.0, seats=(), aft=.12, bow=.88, draft=.14, regatta=True, oars=0, rdx=.02)[1]
@boat('gondola')
def gondola(m, lay):
    """black, crescent shaped, leaning to starboard; the ferro at the bow, the chair and the little seats amidships"""
    h = Hull(10.85, 1.42, (1.02, .42, 1.12), draft=.10, stern=.0, mid=.5, full=1.75, blunt=1., aft=1.75, chine=.66, flare=.05, rocker=(.62, .60), rake=(1.75, 1.75), th=.026, chine_up=(.2, .3), rk=2.7); zf = .06; aft, bow = .28, .76
    h.top = lambda s, t=h.top: t(s) if s > .45 else .42 + (1.02 - .42) * ((.45 - s) / .45) ** 2.6
    h.skin(m, A, strake=None, line=-9, ns=seg(34, 12)); h.inside(m, zf, C, aft, bow, floor=C, ribs=A, rib=.40); h.deck(m, bow, 1., A, camber=.07, ends='0', n=seg(12, 4)); h.wall(m, bow, zf, h.top(bow) - .01, A, face=-1); h.deck(m, 0, aft, A, camber=.05, ends='1', n=seg(12, 4)); h.wall(m, aft, zf, h.top(aft) - .01, A, face=1)
    h.rail(m, A, w=.045, up=.016, down=.04, out=.018, n=seg(34, 11)); h.strip(m, A, z=.09, w=.022, t=.014, n=seg(28, 9)); x0 = h.x(aft, 1.); x1 = h.x(bow, 1.); floorboards(m, h, x0 + .1, x1 - .1, zf, .36, 5, t=.014, mat=DARKW)
    # ferro: the comb with its six teeth and one looking back
    p = h.pt(1., 1.); z0 = h.top(.95)
    P = [(-.34, -.44), (-.18, -.30), (-.05, -.05), (.0, .22), (-.02, .40), (-.09, .50), (-.20, .52), (-.27, .45), (-.24, .37), (-.15, .35), (-.12, .20), (-.14, -.02), (-.24, -.24), (-.36, -.36)]
    q = [(p[0] + x + .10, p[2] + z) for x, z in P]; t = .011
    m.poly([(x, -t, z) for x, z in q], STEEL); m.poly([(x, t, z) for x, z in q], STEEL, flip=True); m.grid([[(x, t, z), (x, -t, z)] for x, z in q], STEEL, closed=True)
    if not kit.LOD:
        for i in range(6): z = p[2] + .12 - .066 * i; m.box((p[0] + .155 - .030 * max(0, i - 1.5), 0, z), (.11, .018, .036), STEEL, .004)
        m.box((p[0] - .09, 0, p[2] + .12), (.10, .018, .036), STEEL, .004); a = h.pt(0., 1.); m.tube([a + v(.10, 0, 0), a + v(.02, 0, .16), a + v(-.06, 0, .20)], [.02, .016, .010], STEEL, 7)
        for sd in (1, -1): m.tube([(.9, sd * .60, h.top(.58) + .02), (.98, sd * .60, h.top(.58) + .16), (1.06, sd * .60, h.top(.58) + .22)], [.03, .022, .008], BRASS, 7); m.pad((.9, sd * .60, h.top(.58) + .05), (.12, .05, .08), BRASS, .02)
    # the couch, the two little armchairs, a stool, the carpet
    m.box((.05, 0, zf + .17), (.62, 1.02, .30), A, .03); [m.pad((.04, y, zf + .37), (.60, .48, .13), F, .05) for y in (-.25, .25)]; m.pad((-.30, 0, zf + .60), (.13, 1.10, .52), F, .05, pitch=-.22); 
    if not kit.LOD: m.tube([(-.36, -.58, zf + .52), (-.42, -.42, zf + .90), (-.44, 0, zf + 1.0), (-.42, .42, zf + .90), (-.36, .58, zf + .52)], .026, BRASS, 8)
    for sd in (1, -1): m.box((1.25, sd * .33, zf + .16), (.38, .36, .28), A, .02); m.pad((1.25, sd * .33, zf + .34), (.38, .36, .10), F, .04); m.pad((1.25, sd * .53, zf + .50), (.36, .07, .30), F, .03) if not kit.LOD else None
    if not kit.LOD: m.box((.80, 0, zf + .022), (.85, .72, .012), F, .003); m.pad((1.95, 0, zf + .14), (.32, .40, .20), F, .05)
    for y in (.27, -.27): lay.seat(.04, y, zf + .43, zf, 0.)
    for y in (.33, -.33): lay.seat(1.25, y, zf + .39, zf, 0., 'chair')
    q = h.pt(h.s_of(-2.75), 1., side=-1); forcola(m, (q[0], q[1] + .05, q[2] + .12), 0., 1.15, MAHO); oar(m, (-2.35, .47, zf + .05), (1.75, .40, zf + .05), .9); xs = -3.05; zs = h.zd(h.s_of(xs), 0); lay.row((q[0], q[1] + .05, q[2] + .12), 1.15, zs + .03)
    if not kit.LOD: m.box((xs, 0, zs + .02), (.5, .5, .02), C, .004)
    lay.helm('stand', (xs, .02, zs + .03)); lay.oar(); lay.board(.8, h.half(.56), h.top(.56)); lay.board(.8, -h.half(.56), h.top(.56)); return dict(lid=(h, aft, bow), grime=.10, hull=h, cover=lambda q: cover(q, h, .22, .80, .10))
@boat('kayak')
def kayak(m, lay):
    h = Hull(4.6, .70, (.30, .22, .34), draft=.10, kind='round', stern=0., mid=.5, full=1.9, blunt=1., aft=1.8, rocker=(.10, .12), rake=(.22, .28), th=.012); h.skin(m, A, line=-9); hs = [(-.62, .30), (.72, .30)]
    w = lambda s: max(0., max(.23 * max(0, 1 - ((h.x(s, 1.) - x) / .44) ** 2) ** .5 for x in (-.72, .72))); h.deck(m, 0, 1., A, inner=w, camber=.07, n=seg(48, 10), nc=2, lip=.03, dz=-.004, ins=.0); h.strip(m, B_, z=.0, w=.035, t=.012, n=seg(20, 6))
    h.inside(m, -.03, C, .2, .8, floor=C, ztop=lambda s: h.top(s) - .02)
    for x in (-.80, .64): m.pad((x, 0, .04), (.34, .34, .08), F, .035); m.pad((x - .22, 0, .20), (.06, .32, .24), F, .025, pitch=-.2); 
    for x in (-.72, .72):
        E_ = [(x + .44 * math.cos(2 * PI * i / 24), .235 * math.sin(2 * PI * i / 24)) for i in range(24)]; m.tube([(a, b, h.zd(h.s_of(a), b) + .008) for a, b in E_], .014, BLACK, 6, closed=True)
    lay.helm('sit', (-.80, 0, .08)); lay.seat(.64, 0, .08, -.03, 0., 'floor'); lay.oar(); lay.board(-.7, .33, .22)
    if not kit.LOD:
        for x in (-1.6, 1.7): hatch(m, (x, 0, h.zd(h.s_of(x), 0) - .005), (.30, .22), BLACK, BLACK)
        for x in (1.35, 1.5): rope(m, (x, .2, h.zd(h.s_of(x), .2) + .01), (x, -.2, h.zd(h.s_of(x), .2) + .01), -.02, .005, BLACK, 4)
        oar(m, (-1.3, .27, .30), (1.0, .27, .31), .42, WHITE)
    return dict(hull=h, grime=.05, lid=(h, .3, .7))
@boat('barca_remi')
def barca_remi(m, lay): return pram(m, lay, 4.2, 1.45, (.50, .40, .66), motor=False, wood_=True)
@boat('dinghy')
def dinghy(m, lay): return pram(m, lay, 3.3, 1.38, (.46, .40, .58), motor=True)
def pram(m, lay, L, B, sheer, motor=True, wood_=False, stern=.76, mast=False):
    """a little round boat with thwarts, oars or a small motor"""
    h = Hull(L, B, sheer, draft=.14, kind='round', stern=stern, mid=.45, full=2.5, blunt=.72, aft=1.8, rocker=(.05, .16), rake=(.03, .30), th=.022); zf = .02; a, b = .0, 1.; tr = OAK if wood_ else B_
    h.skin(m, A, strake=B_ if not wood_ else None, strakek=.86, line=.03, ns=seg(20, 8)); h.inside(m, zf, C, .02, .93, floor=C, ribs=C if wood_ else None, rib=.30); h.wall(m, .02, zf, h.top(.02), C, face=1); h.wall(m, .93, zf, h.top(.93), C, face=-1); h.rail(m, tr, w=.05, up=.016, down=.045, out=.024, n=seg(22, 8))
    # breasthook, knees, skeg
    q = h.pt(.90, 1.); e = h.pt(1., 1.); m.slab([(e[0] - .02, -.01), (e[0] - .02, .01), (q[0], q[1] - .01), (q[0], -q[1] + .01)], q[2] - .03, q[2] + .004, tr, bev=.004)
    xs = (-L * .30, .0, L * .26); 
    for i, x in enumerate(xs): thwart(m, h, x, .24 + .02 * (i == 2), .24, .028, tr); lay.helm('sit', (x, .0, .24)) if i == 0 else (L > 3.6 or i == 1) and lay.seat(x, .0, .24 + .02 * (i == 2), zf, 0.)
    if not kit.LOD:
        for sd in (1, -1): y = .46 * sd; oar(m, (-L * .28, y, .33), (L * .36, y * .9, .36), .55); p = h.pt(h.s_of(.3), 1., side=sd); m.cyl(p + v(0, -sd * .01, 0), p + v(0, -sd * .01, .07), .010, ZINC, 6); m.torus(p + v(0, -sd * .01, .10), .035, .008, ZINC, 'x', 12, 5)
        floorboards(m, h, -L * .40, L * .24, zf, B * .30, 4, t=.012); bucket(m, (-L * .16, .26, zf + .015), CREAM, .10); coil(m, (L * .12, -.10, zf + .015), .09, 2); ring(m, h.pt(1., .7) + v(.01, 0, 0), .028, 'y')
    lay.board(0, h.half(.5), h.top(.5)); lay.board(0, -h.half(.5), h.top(.5))
    if not motor: lay.oar(); q = h.pt(h.s_of(-.52), 1., side=-1); forcola(m, (q[0], q[1] + .035, q[2] + .10), 0., .95); lay.row((q[0], q[1] + .035, q[2] + .10), .95, zf + .015)
    d = dict(hull=h, lid=(h, .03, .97), grime=.25, cover=lambda q: cover(q, h, .01, .985, .10, over=.035))
    if motor: d['motor'] = (h.x(0, 1.) - .02, 0, sheer[0] + .02); lay.motor(d['motor'])
    return d

# ---------------------------------------------------------------- small open boats with an outboard
def skiff(m, lay, L, B, sheer, stern=.86, blunt=.62, full=2.8, kind='flat', bow=.80, style='grp', seats=2, trim=B_, notch=None, rake=.34, rk=2.4, aftbox=True, chine=.80, hull_mat=A, console_=False, strake=True, foredeck=True, gear=True, zf=.06, spray=0):
    h = Hull(L, B, sheer, draft=.17, kind=kind, stern=stern, mid=.42, full=full, blunt=blunt, aft=2., chine=chine, flare=.03, dead=.14, rocker=(.02, .26), rake=(.03, rake), th=.030, chine_up=(0., .55), rk=rk); zn = notch or min(sheer[0] - .06, .44); h.notch = (min(.24, B * .13), zn); alu = style == 'alu'; w = lambda s: max(0., h.half(s) - (.085 if not alu else .05)); sa = .07
    h.skin(m, hull_mat, strake=B_ if strake else None, strakek=.86, line=.05)
    h.deck(m, 0, sa, C, inner=lambda s: h.notch[0], camber=.0, n=2, lip=.0, ends='1'); m.box((h.x(sa * .5, 1.), 0, zn - .02), (L * sa, h.notch[0] * 2, .03), C, .004); 
    for sd in (1, -1): m.grid([[v(h.x(s, 1.), sd * h.notch[0], zn - .01), v(h.x(s, 1.), sd * h.notch[0], h.top(s) - .010)] for s in (0, sa)], C, flip=sd < 0)
    m.box((h.x(sa, 1.) - .018, 0, (zn + h.top(sa)) / 2 - .01), (.034, h.notch[0] * 2 + .02, h.top(sa) - zn - .004), C, .004)
    if foredeck: h.deck(m, bow, 1., C, camber=.04, ends='0', n=seg(9, 3))
    else: bow = .955; h.deck(m, bow, 1., C, camber=.0, ends='0', n=3)
    h.deck(m, sa, bow, C, inner=w, camber=0, n=seg(16, 5), nc=1, lip=.03); h.well(m, sa, bow, w, zf, C, lip=.03); 
    if not alu: h.rail(m, trim, w=.03, up=.014, down=.045, out=.028, n=seg(24, 8))
    else:
        h.rail(m, ZINC, w=.04, up=.012, down=.03, out=.022, n=seg(24, 8)); [h.strip(m, ZINC, k=k, w=.02, t=.012, n=seg(16, 5)) for k in (.55, .72)]
    x0, x1 = h.x(sa, 1.), h.x(bow, 1.); xs = [x0 + .30] + [lerp(x0 + 1.45, x1 - .92, i / max(1, seats - 1)) for i in range(seats)] if seats else [x0 + .30]; zt = zf + .36
    for i, x in enumerate(xs):
        ww = min(w(h.s_of(x)), h.yx(x, zf + .03, .05)) - .02; bench(m, (x, 0, zt), (.42 if i == 0 else .30, 2 * ww - .02), zf, F if i == 0 or style != 'alu' else C, C if not alu else ZINC, t=.05)
        for y in ((.30, -.30) if B > 1.6 else (.0,)):
            if i == 0 and y > 0 or i == 0 and B <= 1.6: lay.helm('sit', (x, y, zt)) if not console_ else lay.seat(x, y, zt, zf, 0.)
            else: lay.seat(x, y, zt, zf, 0.)
    if not kit.LOD:
        for sd in (1, -1):
            for s in (.10, .90 if foredeck else .93): q = h.pt(s, 1., ins=.06, side=sd); cleat(m, (q[0], q[1], q[2] - .008), .1 * -sd, .13)
        bicolour(m, (h.x(.965, 1.), 0, h.zd(.965, 0) + .02)); q = h.pt(1., .8); ring(m, q + v(.012, 0, 0), .03, 'y')
        if gear: tank(m, (x0 + 1.0, w(.2) * .62, zf), 1.5, RED, .80); coil(m, (x1 - .28, .15, zf), .12, 2); extinguisher(m, (x0 + .08, w(.1) - .12, zf + .05)) if B > 1.7 else None
        for i in range(3): m.tube([(x1 - .6 - .012 * 0, -w(.6) + .05 + .03 * i, zf + .3)] * 1 + [(x0 + 1.2, -w(.4) + .05 + .03 * i, zf + .3)], .008, BLACK, 5) if False else None
    lay.board(0, h.half(.5), h.top(.5)); lay.board(0, -h.half(.5), h.top(.5)); lay.motor((h.at(0, zn)[0], 0, zn))
    return h, x0, x1, zf, dict(hull=h, lid=(h, sa, bow), motor=(h.at(0, zn)[0], 0, zn), grime=.25, cover=lambda q: cover(q, h, .03, .97, .14, over=.04))
@boat('barchino')
def barchino(m, lay): return skiff(m, lay, 5.3, 1.95, (.60, .54, .80), blunt=.60)[4]
@boat('barchino_vtr')
def barchino_vtr(m, lay): return skiff(m, lay, 4.6, 1.75, (.52, .48, .70), blunt=.62, seats=1)[4]
@boat('barchino_alu')
def barchino_alu(m, lay): return skiff(m, lay, 4.4, 1.70, (.56, .52, .70), blunt=.50, style='alu', foredeck=False, strake=False, seats=2, rake=.25)[4]
@boat('passera')
def passera(m, lay): return skiff(m, lay, 4.4, 1.62, (.56, .50, .78), kind='round', blunt=.70, stern=.74, full=2.3, seats=2, trim=OAK, rake=.24)[4]
@boat('cofano')
def cofano(m, lay):
    """what the young Venetians go round in: a low sharp boat, decked for nearly half its length ("cofano": the bonnet), a small cockpit aft"""
    h, x0, x1, zf, d = skiff(m, lay, 5.5, 1.85, (.50, .52, .68), kind='vee', stern=.86, blunt=.86, full=2.1, bow=.54, rake=.62, rk=1.5, chine=.80, seats=0, gear=True); m.pad((x1 - .34, 0, zf + .10), (.56, 1.10, .16), F, .05); lay.seat(x1 - .36, .30, zf + .18, zf, PI, 'floor'); lay.seat(x1 - .36, -.30, zf + .18, zf, PI, 'floor')
    m.pad((x1 - .055, 0, zf + .30), (.07, 1.10, .20), F, .03)                      # a cushion to lean on, under the deck's edge
    if not kit.LOD:
        for sd in (1, -1): cleat(m, (h.x(.60, 1.), sd * (h.half(.60) - .07), h.zd(.60, h.half(.60) - .07)), .1 * -sd, .13)
        hatch(m, (h.x(.72, 1.), 0, h.zd(.72, 0) + .012), (.40, .46), C, B_); q = (h.x(.60, 1.), -.36, h.zd(.60, -.36) + .135); m.box(q, (.24, .42, .28), BLACK, .03); m.cyl((q[0] - .122, q[1], q[2]), (q[0] - .130, q[1], q[2]), .10, GREY, 14)        # the loudspeaker, on the deck
    return d
@boat('patanella')
def patanella(m, lay): return skiff(m, lay, 4.9, 1.70, (.44, .40, .64), stern=.80, blunt=.80, full=2.2, bow=.76, trim=OAK, seats=1, rake=.36, chine=.76)[4]
@boat('topetta')
def topetta(m, lay): return skiff(m, lay, 6.2, 2.0, (.58, .50, .90), stern=.74, blunt=.82, full=2.2, bow=.74, trim=OAK, seats=2, rake=.36, chine=.74, notch=.46)[4]
@boat('vallesana')
def vallesana(m, lay): return skiff(m, lay, 7.0, 1.85, (.50, .44, .72), stern=.60, blunt=.90, full=2.0, bow=.76, trim=OAK, seats=2, rake=.45, chine=.74, notch=.44)[4]

# ---------------------------------------------------------------- moulded boats with a console, a cuddy or a cabin
def open_(m, lay, L, B, sheer, bow=.80, wd=.17, zf=.12, stern=.90, blunt=.66, full=2.8, dead=.24, strake=True, sa=.09, trim=BLACK, rail=True, rk=2.2, rake=.62, aftbench=True, seam=True, splash=True, hullmat=A, deckmat=C, mid=.40, notchz=None, floor=None, draft=.30, bowstep=True, chine=.80):
    """the shell of a planing boat: vee bottom, decks with thickness, a deep moulded cockpit, a splash well for the motor"""
    h = Hull(L, B, sheer, draft=draft, kind='vee', stern=stern, mid=mid, full=full, blunt=blunt, aft=2., chine=chine, flare=.04, dead=dead, rocker=(.0, .34), rake=(-.05, rake), th=.035, chine_up=(0., .62), rk=rk); w = lambda s: max(0., h.half(s) - wd - .02)
    if splash: h.notch = (min(.34, B * .15), notchz or .50)
    h.skin(m, hullmat, strake=B_ if strake else None, strakek=.82, line=.06)
    if splash:
        nw, zn = h.notch; h.deck(m, 0, sa, deckmat, inner=lambda s: nw, camber=.0, n=2, lip=0, ends='1'); x0 = h.at(0, zn)[0]; x1 = h.x(sa, 1.); m.box(((x0 + x1) / 2, 0, zn - .02), (x1 - x0, nw * 2, .03), deckmat, .004)
        for sd in (1, -1): m.grid([[v(h.at(s, zn)[0], sd * nw, zn - .01), v(h.x(s, 1.), sd * nw, h.top(s) - .012)] for s in (0, sa)], deckmat, flip=sd < 0)
        m.box((x1 - .02, 0, (zn + h.top(sa)) / 2 - .01), (.04, nw * 2 + .02, h.top(sa) - zn), deckmat, .006)
    else: h.deck(m, 0, sa, deckmat, camber=.01, n=2, ends='1')
    h.deck(m, bow, 1., deckmat, camber=.06, ends='0', n=seg(10, 4)); h.deck(m, sa, bow, deckmat, inner=w, camber=.0, n=seg(18, 6), nc=seg(2, 1), lip=.04); h.well(m, sa, bow, w, zf, C, floor=floor, lip=.04)
    h.rail(m, trim, w=.02, up=.004, down=.055, out=.032, n=seg(26, 9))
    if not kit.LOD:       # spray rails, cleats, lights, filler
        S = h.st(.10, .84, 12); 
        for sd in (1, -1): m.sweep([h.pt(s, .27, side=sd) for s in S], [(-.01, -.02), (.028, -.012), (.028, 0), (-.01, .006)], hullmat, [v(0, sd, 0)] * 13)
        for sd in (1, -1):
            for s in (.045, .47, .93): q = h.pt(s, 1., ins=min(.09, h.half(s) * .5), side=sd); cleat(m, (q[0], q[1], h.zd(s, q[1]) if s > bow else q[2] - .012), .05 * -sd, .17)
        sidelights(m, (h.x(.90, 1.), 0, h.zd(.90, h.half(.90) - .05) + .02), h.half(.90) - .07); ring(m, h.pt(1., .62) + v(.02, 0, 0), .035, 'y')
        q = h.pt(.30, 1., ins=.08, side=-1); m.cyl((q[0], q[1], q[2] - .012), (q[0], q[1], q[2] + .002), .035, CHROME, 12)
        p = h.pt(1., 1.); m.box((p[0] - .10, 0, h.zd(.985, 0) + .03), (.26, .10, .04), CHROME, .008); m.cyl((p[0] + .02, -.045, p[2] + .05), (p[0] + .02, .045, p[2] + .05), .028, BLACK, 10); anchor(m, (h.x(.92, 1.), 0, h.zd(.93, 0) + .02), 0., .8); hatch(m, (h.x(min(.97, bow + (1 - bow) * .30), 1.), 0, h.zd(bow + (1 - bow) * .3, 0) - .004), (.36, .42), deckmat, WHITE)
    if rail: bowrail(m, h, max(.56, bow - .18), .985, .30, .08, 4)
    for sd in (1, -1): lay.board(-L * .15, sd * h.half(.35), h.top(.35)); 
    if splash: lay.motor((h.at(0, zn)[0], 0, zn))
    xa, xb = h.x(sa, 1.), h.x(bow, 1.)
    if aftbench:
        W = 2 * w(sa + .03) - .06; bench(m, (xa + .27, 0, zf + .42), (.50, W), zf, F, C, back=.34 if aftbench == 2 else None, t=.09)
        for y in ((-W * .34, 0, W * .34) if W > 1.62 else (-W * .27, W * .27)): lay.seat(xa + .29, y, zf + .42, zf, 0.)
    d = dict(hull=h, lid=(h, sa, bow), grime=.16, cover=lambda q: cover(q, h, .05, .93, .16, hump=lambda s: .25 * ss(.12, .35, s) * (1 - ss(.5, .85, s))))
    if splash: d['motor'] = (h.at(0, zn)[0], 0, zn)
    return h, xa, xb, w, zf, d
def bowseats(m, lay, h, xb, w, zf, l=1.0):
    """a vee of cushions in the bow"""
    s0 = h.s_of(xb - l); s1 = h.s_of(xb); zt = zf + .36; w0 = w; w = lambda s: min(w0(s), h.yx(h.x(s, 1.), max(zf, h.kx(h.x(s, 1.)) + .06) + .02, .05)); zf0 = zf; zf = max(zf, h.kx(xb) + .08)
    for sd in (1, -1): q = [(h.x(s0, 1.), sd * (w(s0) - .02)), (h.x(s0, 1.), sd * max(.05, w(s0) - .46)), (h.x(s1, 1.), sd * .01), (h.x(s1, 1.), sd * max(.02, w(s1) - .02))]; q = q if sd < 0 else q; a = sum(q[i][0] * q[(i + 1) % 4][1] - q[(i + 1) % 4][0] * q[i][1] for i in range(4)); q = q if a > 0 else q[::-1]; m.slab(q, zf, zt - .07, C); m.slab(q, zt - .07, zt, F, bev=.02); lay.seat(xb - l * .80, sd * max(.26, w(h.s_of(xb - l * .8)) - .32), zt, zf0, PI)
@boat('lancia')
def lancia(m, lay):
    h, xa, xb, w, zf, d = open_(m, lay, 6.6, 2.10, (.66, .62, .92), bow=.79, notchz=.48, aftbench=2); console(m, (-.55, -.32), zf, .62, .88, .50, C, lay=lay); helmseat(m, (-1.22, -.32, zf + .58), zf); lay.helm('sit', (-1.20, -.32, zf + .58)); bowseats(m, lay, h, xb, w, zf, .95); return d
@boat('open_55')
def open55(m, lay):
    h, xa, xb, w, zf, d = open_(m, lay, 5.5, 2.15, (.62, .58, .84), bow=.80, notchz=.46, blunt=.60, zf=.10); console(m, (-.45, 0), zf, .66, .88, .48, C, lay=lay, seatfront=True); leaning(m, (-1.10, 0, zf + .80), zf, .72); lay.helm('stand', (-.76, .0, zf)); lay.seat(.22, 0, zf + .47, zf, 0.); return d
@boat('open_70')
def open70(m, lay):
    h, xa, xb, w, zf, d = open_(m, lay, 7.0, 2.50, (.74, .68, 1.00), bow=.80, notchz=.52, aftbench=2, zf=.14); console(m, (-.6, 0), zf, .80, .98, .60, C, lay=lay, seatfront=True); leaning(m, (-1.32, 0, zf + .84), zf, .95); lay.helm('stand', (-.95, .20, zf)); lay.stand(-.95, -.33, zf); bowseats(m, lay, h, xb, w, zf, 1.0)
    z = zf + 2.02; roof(m, [(.35, .62, z), (-1.35, .66, z)], C, .06, .05, .05); 
    for sx, sd in ((.18, 1), (.18, -1), (-1.15, 1), (-1.15, -1)): m.tube([(sx - .10, sd * .42, zf), (sx, sd * .50, zf + 1.1), (sx, sd * .60, z)], .022, CHROME, 7)
    if not kit.LOD: antenna(m, (-1.2, .4, z + .08), 1.5); mastlight(m, (-1.1, 0, z + .10), .22); [m.cyl((-1.40, y, z - .02), (-1.46, y, z + .20), .022, BLACK, 7) for y in (-.45, -.15, .15, .45)]
    return d
@boat('fisherman_62')
def fisherman(m, lay):
    h, xa, xb, w, zf, d = open_(m, lay, 6.2, 2.36, (.72, .68, .98), bow=.84, notchz=.50, zf=.13, blunt=.60); console(m, (-.35, 0), zf, .72, .95, .55, C, lay=lay, seatfront=True); leaning(m, (-1.08, 0, zf + .82), zf, .85); lay.helm('stand', (-.70, .0, zf)); lay.seat(.40, 0, zf + .47, zf, 0.); lay.stand(1.3, .3, zf); 
    if not kit.LOD:
        for y in (-.36, -.12, .12, .36): m.cyl((-1.28, y, zf + .70), (-1.36, y, zf + 1.0), .024, WHITE, 8, caps=False); m.tube([(-1.33, y, zf + .8), (-1.58, y * 1.2, zf + 1.8), (-1.91, y * 1.5, zf + 2.9)], [.012, .008, .004], BLACK, 5); m.cyl((-1.42, y - .03, zf + 1.02), (-1.42, y + .03, zf + 1.02), .035, CHROME, 8)
        m.box((.75, .66, zf + .18), (.55, .36, .34), WHITE, .03); bucket(m, (1.0, -.62, zf), WHITE)
    return d
@boat('bowrider_60')
def bowrider(m, lay):
    h, xa, xb, w, zf, d = open_(m, lay, 6.0, 2.30, (.70, .70, .92), bow=.88, notchz=.50, zf=.10, blunt=.58, aftbench=2, rail=False); x = .15; zt = h.top(h.s_of(x)) 
    for sd in (1, -1):
        yo = w(h.s_of(x)) - .01; m.box((x + .12, sd * (yo + .30) / 2, (zf + zt) / 2 + .02), (.46, yo - .30, zt - zf + .02), C, .03, skip='b'); m.box((x - .08, sd * (yo + .30) / 2, zt - .08), (.08, yo - .36, .20), BLACK, .02, pitch=-.35)
        a = [(x + .30, sd * .28, zt + .02), (x + .30, sd * .62, zt + .02), (x - .02, sd * (yo + .08), zt + .0), (x - .70, sd * (yo + .13), zt)]; pane(m, a, [(p[0] - .20, p[1] * .97, zt + [.40, .40, .34, .10][i]) for i, p in enumerate(a)], CHROME)
        helmseat(m, (-.72, sd * .58, zf + .40), zf, arms=False)
    wheel(m, (-.12, -.58, zt - .02), .17, .40); dials(m, (-.128, -.58, zt + .02 - .10), .35, 2, .3, .034); q = (-.16, -.90 + .02, zt + .06); lever(m, q); lay.helm('sit', (-.70, -.58, zf + .40)); lay.seat(-.70, .58, zf + .40, zf, 0., 'chair'); lay.wheel((-.12, -.58, zt - .02), .17, .40); lay.lever(q); lay.horn((-.13, -.36, zt)); bowseats(m, lay, h, xb, w, zf, 1.35); return d
def cuddy_(m, lay, L, B, sheer, x0, x1, hc=.34, zf=.10, notchz=.52, hard=False, **k):
    """a low cabin forward melting into the foredeck, a wrap-round windscreen, the cockpit behind"""
    k.setdefault('bow', .60); h, xa, xb, w, zf, d = open_(m, lay, L, B, sheer, notchz=notchz, zf=zf, rail=True, **k); s0 = h.s_of(x0); zd = lambda x, y: h.zd(h.s_of(x), y) - .02
    W = lambda x: max(.05, h.half(h.s_of(x)) - .30); P = [(x1, .10), (lerp(x0, x1, .72), W(lerp(x0, x1, .72)) * .72), (lerp(x0, x1, .35), W(lerp(x0, x1, .35)) * .98), (x0, W(x0))]
    lo = [(x, y, zd(x, y) if x > xb else h.top(h.s_of(x)) - .02) for x, y in P]; zt = h.top(s0) + hc; top = [(x1 - .55, .08, zt - hc * .55), (lerp(x0, x1, .72) - .30, P[1][1] * .84, zt - hc * .16), (P[2][0] - .10, P[2][1] * .86, zt - .02), (x0, P[3][1] * .88, zt)]
    house(m, lo, top, C, {1: [(.12, .25, .92, .80, .06)], 2: [(.10, .25, .88, .82, .06)]}, C, .025, frame=BLACK, back=False); T = [(p[0], p[1], p[2]) for p in top]; n = seg(8, 2)
    G = []
    for (x, y, z) in [lerp(np.array(T[i]), np.array(T[i + 1]), t) for i in range(3) for t in ((0, .5) if not kit.LOD else (0,))] + [np.array(T[-1])]: G.append([(x, lerp(-y, y, j / n), z + .05 * (1 - (2 * j / n - 1) ** 2) * min(1, y * 2)) for j in range(n + 1)])
    m.grid(G[::-1], C, cr=60); yb = P[3][1]; m.tube([(x0 - .005, -yb * .90, zt), (x0 - .005, -yb * .45, zt + .036), (x0 - .005, 0, zt + .046), (x0 - .005, yb * .45, zt + .036), (x0 - .005, yb * .90, zt)], .024, C, 7)
    # the bulkhead with its door, and the dash
    m.panel((x0 - .012, yb + .012, zf), (x0 - .012, -yb - .012, zf), (x0 - .012, -yb * .88 - .012, zt), (x0 - .012, yb * .88 + .012, zt), C, [(.38, .02, .62, .80, .04, 'door')], .025, C)
    if not kit.LOD: m.box((x0 + .02, 0, zf + .42), (.02, .50, .78), DARKW, .006); m.box((x0 + .005, .16, zf + .45), (.03, .03, .10), CHROME, .006)
    hatch(m, (lerp(x0, x1, .42), 0, zt + .015), (.46, .46), C, CHROME, True)
    ys = -yb * .52; m.box((x0 - .14, ys, zt - .14), (.30, .62, .26), C, .05); m.box((x0 - .285, ys, zt - .11), (.02, .54, .16), BLACK, .006, pitch=-.2); q = (x0 - .36, ys, zt - .20); wheel(m, q, .17, .38); dials(m, (x0 - .294, ys, zt - .10), .2, 3, .42, .034); l = (x0 - .16, ys - .27 if yb * .5 > .3 else ys + .27, zt + .05); lever(m, l); lay.wheel(q, .17, .38); lay.lever(l); lay.horn((x0 - .28, ys + .22, zt - .06))
    # windscreen
    a = [(x0 + .55, .22, zt + .03), (x0 + .42, yb * .62, zt + .01), (x0 + .02, yb * .90, zt - .02), (x0 - .75, yb * .98, h.top(h.s_of(x0 - .75)) + .02)]; H = [.44, .44, .42, .20]
    a = [(p[0], -p[1], p[2]) for p in a[::-1]] + a; H = H[::-1] + H; t = [(p[0] - .30, p[1] * .93, p[2] + g) for p, g in zip(a, H)]; pane(m, a, t, CHROME)
    helmseat(m, (x0 - .92, ys, zf + .60), zf); lay.helm('sit', (x0 - .90, ys, zf + .60)); helmseat(m, (x0 - .92, -ys, zf + .60), zf); lay.seat(x0 - .90, -ys, zf + .60, zf, 0., 'chair')
    d['lid'] = (h, .09, h.s_of(x0)); d['cover'] = lambda q: cover(q, h, .05, h.s_of(x0) + .03, .30, hump=lambda s: .30 * ss(.1, .4, s)); return h, xa, xb, w, zf, zt, yb, d
@boat('cuddy_65')
def cuddy(m, lay): return cuddy_(m, lay, 6.5, 2.40, (.76, .74, 1.0), .25, 2.45)[-1]
@boat('cruiser')
def cruiser(m, lay):
    h, xa, xb, w, zf, zt, yb, d = cuddy_(m, lay, 7.4, 2.50, (.84, .80, 1.12), .15, 2.85, .42, .14, aftbench=2); bimini(m, -2.4, .1, 1.95, zf + 2.05, h.top(.25) - .05); return d
@boat('cabinato_85')
def cabinato(m, lay):
    h, xa, xb, w, zf, zt, yb, d = cuddy_(m, lay, 8.5, 2.86, (.94, .90, 1.24), .35, 3.45, .50, .20, .60, aftbench=2); z = zf + 2.10; roof(m, [(.35, .85, z), (-2.05, 1.0, z)], C, .08, .06, .06)
    for sd in (1, -1): m.tube([(-.55, sd * (yb + .10), h.top(.42)), (-1.0, sd * 1.0, z - .5), (-1.75, sd * 1.0, z)], .03, C, 8); m.tube([(-1.9, sd * (yb + .10), h.top(.3)), (-1.9, sd * 1.0, z)], .03, C, 8)
    if not kit.LOD: radar(m, (-1.0, 0, z + .11), .24); antenna(m, (-1.7, .7, z + .08), 1.8); mastlight(m, (-1.4, 0, z + .11), .35); horn(m, (.2, .4, z + .09)); lifering(m, (-2.05, -1.06, z - .75), 'y', .26)
    return d
def pilot_(m, lay, L, B, sheer, x0, x1, H=2.05, zf=.14, notchz=.52, walk=.30, motor=True, col_=C, fin=True, big=False, **k):
    """a wheelhouse with real windows amidships, side decks, the cockpit behind"""
    k.setdefault('bow', .62); h, xa, xb, w, zf, d = open_(m, lay, L, B, sheer, notchz=notchz, zf=zf, splash=motor, **k); y = min(h.half(h.s_of(x0)), h.half(h.s_of(x1))) - walk; y0 = h.half(h.s_of(x0)) - walk
    z = zf; xm = lerp(x0, x1, .72); zt = zf + H; lo = [(x1, y * .55, h.zd(h.s_of(x1), 0) - .06 if x1 > xb else zf), (xm, y, zf), (x0, y0, zf)]; top = [(x1 - .62, y * .52, zt), (xm - .22, y * .93, zt), (x0 + .02, y0 * .93, zt)]
    zb = lambda i: (h.top(.5) + .10 - lo[i][2]) / (zt - lo[i][2]); f = lambda i, a, b: (a, max(.44, zb(i)), b, .90, .07)
    house(m, lo, top, col_, {'front': [(.06, .50, .48, .90, .07), (.52, .50, .94, .90, .07)], 0: [f(0, .10, .92)], 1: [f(1, .05, .47), f(1, .53, .95)], 'back': [(.36, .012, .64, .88, .04, 'door'), (.06, .50, .31, .88, .06), (.69, .50, .94, .88, .06)]}, C, .035); roof(m, top, C, .09, .055, .06, front=.16)
    # inside: floor, dash, seats
    xd = x1 - .62; m.slab([(x0 + .04, -y0 + .04), (xm, -y + .04), (x1 - .1, -y * .5), (x1 - .1, y * .5), (xm, y - .04), (x0 + .04, y0 - .04)], z - .02, z + .012, C, top=PLY); ys = -y * .48; zd = zf + .86
    m.box((xd + .03, 0, zd - .10), (.40, y * 1.55, .34), C, .03); m.box((xd + .14, 0, zf + .30), (.2, y * 1.4, .60), C, .02, skip='b'); m.box((xd - .175, ys, zd - .02), (.02, .56, .16), BLACK, .005, pitch=-.25); q = (xd - .30, ys, zd - .10); wheel(m, q, .18, .35); dials(m, (xd - .185, ys, zd - .01), .25, 3, .42, .034); l = (xd - .20, ys - .25, zd + .10); lever(m, l); lay.wheel(q, .18, .35); lay.lever(l); lay.horn((xd - .17, ys + .24, zd + .02))
    helmseat(m, (xd - .84, ys, zf + .50), zf); lay.helm('sit', (xd - .80, ys, zf + .50)); bench(m, ((xd - .75 + x0) / 2, y * .60, zf + .46), (max(.6, xd - .75 - x0 - .1), .46), zf); L > 7 and lay.seat((xd - .75 + x0) / 2 + .08, y * .50, zf + .46, zf, -PI / 2)
    if not kit.LOD:
        r = zt + .11; mastlight(m, (x0 + .35, 0, r), .55); antenna(m, (x0 + .3, .5, r - .04), 1.8); horn(m, (x1 - .62, 0, r - .02)); [handrail(m, (x0 + .2, sd * (y0 * .93 + .02), zt + .06), (xm - .25, sd * (y * .93 + .02), zt + .06)) for sd in (1, -1)]
        for sd in (1, -1): m.tube([(x1 - .60 + .01, sd * y * .26, zt - .10), (x1 - .30, sd * y * .20, zt - .75)], .007, BLACK, 4)                       # wipers
        if fin: lifering(m, (x0 - .05, y0 * .70, zf + 1.35), 'x', .25)
    d['cover'] = None; d['lid'] = (h, .09, h.s_of(x1)); return h, xa, xb, w, zf, zt, y0, d
@boat('pilotina_65')
def pilotina(m, lay): return pilot_(m, lay, 6.5, 2.40, (.74, .72, 1.05), -.55, 1.35, 1.98)[-1]
@boat('walkaround_75')
def walkaround(m, lay): return pilot_(m, lay, 7.5, 2.60, (.82, .80, 1.14), -.60, 1.75, 2.02, aftbench=2, notchz=.56)[-1]
@boat('daycruiser_95')
def daycruiser(m, lay):
    h, xa, xb, w, zf, zt, yb, d = cuddy_(m, lay, 9.5, 2.96, (.96, .94, 1.30), .55, 4.0, .46, .22, splash=False, aftbench=2, sa=.12, wd=.20); x = h.x(0, 1.); m.box((x - .32, 0, .32), (.66, 2.3, .07), C, .02, top=TEAK); ladder(m, x - .62, .7, .36); z = zf + 2.08; hub = inboard(m, h, x + .55, .20)
    lay.prop(hub); m.tube([(-1.75, -1.24, h.top(.32) - .02), (-2.1, -1.15, z - .3), (-2.05, -.95, z), (-2.05, .95, z), (-2.1, 1.15, z - .3), (-1.75, 1.24, h.top(.32) - .02)], .055, C, 10); bimini(m, -2.0, .35, 2.1, z + .02, z - .9, bows=3, y0=1.05)
    if not kit.LOD: radar(m, (-2.05, 0, z + .05), .26); antenna(m, (-2.05, .7, z + .05), 1.8); flag(m, (x + .1, .9, h.top(0)), .8)
    return d
# ---- rubber boats
def rib_(m, lay, L, B, tube_=.24, zf=.10, console_=True, arch=False, seats=2, notchz=.48, big=False, zt=.42):
    h = Hull(L * .97, B - tube_ * 1.9, (.44, .42, .66), draft=.30, kind='vee', stern=.92, mid=.42, full=2.6, blunt=.70, aft=2., dead=.24, rocker=(0, .36), rake=(-.02, .50), th=.03, chine_up=(0, .6)); h.notch = (.30, notchz - .06); h.skin(m, C, strake=None, line=.02); sa = .06; w = lambda s: max(0., h.half(s) + .0)
    h.well(m, .012, .93, w, zf, C, lip=.0, floor=C); n = seg(26, 9); k = seg(12, 6); P = []
    # the tube: along the port side, round the bow, back along starboard; cones at the stern
    H = Hull(L, B - tube_ * 2, (.0, .0, .22), stern=.98, mid=.45, full=3.4, blunt=.56, aft=2.)
    pts = []; rr = []; S = [i / n for i in range(n + 1)]
    f = lambda s, sd: v(-L / 2 + tube_ * .3 + (L - tube_ * 1.4) * s, sd * H.half(s), zt + .20 * ss(.55, 1, s) ** 1.4)
    pts = [f(s, 1) for s in S] + [f(s, -1) for s in S[::-1][1:]]; rr = [tube_ * (1 - .10 * ss(.6, 1, s)) for s in S]; rr = rr + rr[::-1][1:]; rr[0] = rr[-1] = tube_ * .98; pts = [pts[0] - v(.30, 0, -.02)] + pts + [pts[-1] - v(.30, 0, -.02)]; rr = [tube_ * .30] + rr + [tube_ * .30]
    if kit.LOD:
        rings = []; u = None
        for i, p in enumerate(pts): t = nrm(pts[min(i + 1, len(pts) - 1)] - pts[max(i - 1, 0)]); o = nrm(np.cross(t, v(0, 0, 1))); rings.append([p + rr[i] * (math.cos(2 * PI * j / 6) * o + math.sin(2 * PI * j / 6) * v(0, 0, 1)) for j in range(6)])
        with m.solid(): m.grid([[r[j] for r in rings] for j in range(6)], E, closed=True, cr=75); m.poly(rings[0], E, flip=True); m.poly(rings[-1], E)
    else:
        m.tube(pts, rr, E, k); L_ = [p + nrm(np.cross(pts[min(i + 1, len(pts) - 1)] - pts[max(i - 1, 0)], v(0, 0, 1)) * v(1, 1, 0)) * -rr[i] for i, p in enumerate(pts)]
        sg = 1 if L_[len(L_) // 4][1] > pts[len(L_) // 4][1] else -1; out = [p + sg * (q - p) for p, q in zip(pts, L_)]
        m.tube([q + v(0, 0, -.01) for q in out[1:-1]], .024, BLACK, 6); m.tube([p + v(0, 0, r_ * .80) + (q - p) * .58 for p, q, r_ in zip(pts, out, rr)][2:-2], .010, ROPEW, 5)
        for i in range(3, len(pts) - 3, 4): p = pts[i]; t = nrm(pts[i + 1] - pts[i - 1]); m.box(p + v(0, 0, rr[i] + .006), (.16, .10, .014), BLACK, .005, yaw=math.atan2(t[1], t[0]))
        for i in (len(pts) // 4, 3 * len(pts) // 4 + 0): p = pts[i]; t = nrm(pts[i + 1] - pts[i - 1]); m.torus(p, rr[i] + .004, .012, BLACK, 'x', 16, 5) if abs(t[1]) < .12 else None
        [cleat(m, (h.x(.965, 1.), 0, h.top(.96) + .02), 0., .15)]
    m.box((h.at(0, notchz)[0] + .05, 0, (zf + notchz) / 2 + .02), (.09, B - tube_ * 2 - .04, notchz - zf + .06), C, .02, skip='b'); xt = h.at(0, notchz)[0]
    for sd in (1, -1): lay.board(0, sd * (B / 2 - tube_), zt + tube_)
    if console_:
        xc = -.05 * L; console(m, (xc, 0), zf, .62 if not big else .82, .86 if not big else .98, .46, C, lay=lay, seatfront=not big or True); 
        for i in range(seats): x = xc - .66 - .92 * i; m.box((x - .03, 0, zf + .19), (.36, .52, .38), C, .04, skip='b'); m.pad((x, 0, zf + .42), (.46, .54, .11), F, .05); m.pad((x - .24, 0, zf + .66), (.09, .50, .36), F, .035, pitch=-.15); (lay.helm('sit', (x + .03, 0, zf + .475)) if i == 0 else lay.seat(x + .03, 0, zf + .475, zf, 0., 'chair'))
        lay.seat(xc + .62, 0, zf + .47, zf, 0.)
    else:
        for i, x in enumerate((-L * .28, .10 * L)): m.box((x, 0, zf + .30), (.26, B - tube_ * 3.6, .035), LARCH, .008); lay.helm('sit', (x, -.10, zf + .32)) if not i else (lay.seat(x, -.255, zf + .32, zf, 0.), lay.seat(x, .255, zf + .32, zf, 0.))
        tank(m, (L * .30, 0, zf + .06), 1.5)
    if arch:
        z = zf + 1.95; x = xt + .35
        for sd in (1, -1): m.tube([(x + .30, sd * (B / 2 - tube_ * 2.2), notchz + .02), (x - .1, sd * (B / 2 - tube_ * 2.3), z - .3), (x - .10, sd * (B / 2 - tube_ * 3.0), z), (x - .10, 0, z + .02)], .026, CHROME, 8); m.tube([(x - .15, sd * (B / 2 - tube_ * 2.2), notchz + .02), (x - .1, sd * (B / 2 - tube_ * 2.3), z - .5)], .020, CHROME, 7)
        if not kit.LOD: mastlight(m, (x - .1, 0, z), .30); antenna(m, (x - .1, .4, z), 1.5); horn(m, (x - .06, -.3, z + .02), 0., 1)
    if not kit.LOD: ring(m, h.pt(1., .5) + v(.02, 0, 0), .035, 'y'); bicolour(m, (h.x(.95, 1.), 0, h.top(.95) + .05)); coil(m, (h.x(.84, 1.), 0, zf + .06), .13, 2)
    lay.motor((xt, 0, notchz)); return dict(hull=h, lid=(h, .02, .92), motor=(xt, 0, notchz), grime=.12, sheer=zt + tube_ * .5, cover=lambda q: cover(q, Hull(L - .1, B - tube_ * .6, (zt + tube_, zt + tube_, zt + tube_ + .20), stern=.98, mid=.45, full=3.4, blunt=.56), .02, .985, .16 if not console_ else .20, hump=(lambda s: .45 * ss(.12, .38, s) * (1 - ss(.55, .85, s))) if console_ else None, over=-.04, drop=.22))
@boat('rib')
def rib(m, lay): return rib_(m, lay, 5.8, 2.0)
@boat('gommone_45')
def gommone(m, lay): return rib_(m, lay, 4.5, 1.90, .20, .06, False, notchz=.44, zt=.36)
@boat('rib_80')
def rib80(m, lay): return rib_(m, lay, 8.0, 2.70, .28, .16, True, True, 3, .56, True, .50)

# ---------------------------------------------------------------- varnished motor launches
def launch_(m, lay, L, B, sheer, sa=.10, sb=.66, wood_=MAHO, zf=.18, blunt=.80, full=2.3, stern=.80, dead=.22, deck_=None, rail=CHROME, wd=.20, sole=TEAK, draft=.38, rk=2.0, rake=.75, stripe=False, hullmat=A):
    h = Hull(L, B, sheer, draft=draft, kind='vee', stern=stern, mid=.42, full=full, blunt=blunt, aft=2., chine=.80, flare=.05, dead=dead, rocker=(.02, .40), rake=(-.10, rake), th=.04, chine_up=(0., .62), rk=rk); w = lambda s: max(0., h.half(s) - wd - .02); dk = deck_ or MAHO
    h.skin(m, hullmat, strake=B_ if stripe else None, strakek=.86, line=.07, ns=seg(28, 9)); h.deck(m, 0, sa, dk, camber=.03, ends='1', n=3); h.deck(m, sb, 1., dk, camber=.08, ends='0', n=seg(12, 5)); h.deck(m, sa, sb, dk, inner=w, camber=0, n=seg(18, 6), nc=1, lip=.05); h.well(m, sa, sb, w, zf, wood_, floor=sole, lip=.05); h.rail(m, wood_, w=.03, up=.012, down=.05, out=.028, n=seg(26, 9)); h.strip(m, rail, z=.09, w=.022, t=.034, n=seg(24, 8))
    if not kit.LOD:
        for sd in (1, -1):
            for s in (.04, .50, .90): q = h.pt(s, 1., ins=min(.10, h.half(s) * .5), side=sd); cleat(m, (q[0], q[1], h.zd(s, q[1]) if s > sb else q[2] - .012), .05 * -sd, .18, CHROME)
        for a in (-.14, .0, .14): P = [(h.x(s, 1.), a * min(1, h.half(s) / .7), h.zd(s, a) + .002) for s in h.st(sb + .02, .97, 10)]; m.tube(P, .004, CREAM, 4)       # the seams of the deck
        sidelights(m, (h.x(.86, 1.), 0, h.zd(.86, h.half(.86) - .06) + .025), h.half(.86) - .09); p = h.pt(1., 1.); m.box((p[0] - .10, 0, h.zd(.985, 0) + .025), (.30, .11, .035), CHROME, .008); ring(m, h.pt(1., .6) + v(.02, 0, 0), .035, 'y')
    for sd in (1, -1): lay.board(h.x(sa + .1, 1.), sd * h.half(sa + .1), h.top(sa + .1))
    hub = inboard(m, h, -L / 2 + .5, .21); lay.prop(hub); xa, xb = h.x(sa, 1.), h.x(sb, 1.); return h, xa, xb, w, zf, dict(hull=h, lid=(h, sa, sb), grime=.10)
def dash_(m, lay, x, y, z, w=.7, wooden=True, tilt=.35, body=MAHO, zf=.2, leg=True):
    """the instrument board across: x its after face"""
    m.box((x + .09, y, z), (.20, w, .30), body, .03); m.box((x - .012, y, z + .01), (.012, w * .86, .16), body if wooden else BLACK, .004); dials(m, (x - .02, y, z + .02), .0, 4 if w > .6 else 3, w * .8, .034); q = (x - .20, y, z + .02); wheel(m, q, .18, tilt, CREAM if wooden else BLACK, 3, .012, CHROME, wooden); l = (x - .10, y - min(w / 2, .30), z + .20); lever(m, l); lay.wheel(q, .18, tilt); lay.lever(l); lay.horn((x - .02, y + w * .3, z + .13))
@boat('motoscafo_epoca')
def epoca(m, lay):
    h, xa, xb, w, zf, d = launch_(m, lay, 7.6, 2.16, (.62, .62, .86), sa=.24, sb=.60, stern=.62, blunt=.86); x = xb - .10; W = w(.55); dash_(m, lay, x, -.42, h.top(.58) - .16, .7); m.box((x + .09, .42, h.top(.58) - .16), (.20, .7, .30), MAHO, .03)
    for i, xs in enumerate((x - .85, x - 2.0)):
        ww = 2 * w(h.s_of(xs)) - .08; xs += .10; bench(m, (xs, 0, zf + .40), (.48, ww), zf, F, MAHO, back=.40, t=.12)
        for y in (-.42, .42): lay.helm('sit', (xs + .03, y, zf + .40)) if (i, y) == (0, -.42) else lay.seat(xs + .03, y, zf + .40, zf, 0.)
    a = [(xb + .42, .0, h.zd(h.s_of(xb + .42), 0) + .01), (xb + .20, .62, h.zd(h.s_of(xb + .2), .62) + .01), (xb - .10, .86, h.top(.58) + .01)]; a = [(p[0], -p[1], p[2]) for p in a[:0:-1]] + a; pane(m, a, [(p[0] - .22, p[1] * .95, p[2] + g) for p, g in zip(a, (.28, .38, .40, .38, .28))], CHROME)
    s = .12; m.box((h.x(s, 1.), 0, h.zd(s, 0) + .02), (1.1, .9, .03), MAHO, .01) if not kit.LOD else None
    if not kit.LOD: flag(m, (h.x(.015, 1.), 0, h.top(0)), .75); [m.box((h.x(.12, 1.) + dx, .25 * sd, h.zd(.12, .25) + .045), (.16, .05, .03), CHROME, .01) for dx in (-.2, .2) for sd in (1, -1)]
    return d
@boat('runabout_mogano')
def runabout(m, lay):
    h, xa, xb, w, zf, d = launch_(m, lay, 6.4, 2.0, (.56, .60, .78), sa=.30, sb=.60, stern=.70, blunt=.76, full=2.6); x = xb - .08; dash_(m, lay, x, -.38, h.top(.58) - .16, .62); m.box((x + .09, .40, h.top(.58) - .16), (.20, .62, .30), MAHO, .03); xs = x - .72; bench(m, (xs, 0, zf + .38), (.50, 2 * w(.42) - .06), zf, F, MAHO, back=.40, t=.12); lay.helm('sit', (xs + .03, -.38, zf + .38)); lay.seat(xs + .03, .38, zf + .38, zf, 0.)
    a = [(xb + .38, .0, h.zd(h.s_of(xb + .38), 0) + .01), (xb + .16, .58, h.zd(h.s_of(xb + .16), .58) + .01), (xb - .12, .80, h.top(.58) + .01)]; a = [(p[0], -p[1], p[2]) for p in a[:0:-1]] + a; pane(m, a, [(p[0] - .24, p[1] * .95, p[2] + g) for p, g in zip(a, (.22, .32, .34, .32, .22))], CHROME); s = .15
    m.pad((h.x(s, 1.), 0, h.zd(s, 0) + .03), (1.3, 1.2, .07), F, .03); 
    if not kit.LOD: flag(m, (h.x(.012, 1.), 0, h.top(0)), .7)
    return d
def saloon_(m, lay, L, B, sheer, x0, x1, H=1.62, zf=.22, nwin=3, roofmat=C, roofcol=None, table=False, curtains=False, helmx=None, sa=.09, wall=None, seats=True, sb=None, **k):
    """a launch with a long glazed saloon, the pilot standing in his own cockpit before it, a cockpit behind"""
    sb = sb or .80; h, xa, xb, w, zf, d = launch_(m, lay, L, B, sheer, sa=sa, sb=sb, zf=zf, **k); W = wall or MAHO; s = h.s_of; y = lambda x: h.half(s(x)) - .26; zt = zf + H; zw = h.top(.45) + .0; X = [x1, x1 - .10] + [lerp(x1 - .10, x0, i / 3) for i in (1, 2, 3)]; lo = [(x1, y(x1) * .60, zf), (x1 - .28, y(x1 - .28), zf)] + [(x, y(x), zf) for x in (lerp(x1 - .28, x0, .5), x0)]; top = [(p[0] - (.16 if i < 2 else 0), p[1] * .90, zt) for i, p in enumerate(lo)]
    wv = (zw + .13 - zf) / H; ws = lambda n: [((i + .10) / n, wv, (i + .90) / n, .90, .07) for i in range(n)]
    house(m, lo, top, W, {'front': [(.30, .012, .70, .93, .04, 'door'), (.05, wv, .26, .90, .05), (.74, wv, .95, .90, .05)], 0: [(.12, wv, .88, .90, .05)], 1: ws(nwin), 2: ws(nwin), 'back': [(.34, .012, .66, .93, .04, 'door'), (.06, wv, .29, .90, .05), (.71, wv, .94, .90, .05)]}, CREAM, .035, frame=CHROME); roof(m, top, roofcol or roofmat, .06, .045, .09)
    if seats:
        n = max(2, int((x1 - x0) / .62)); 
        for sd in (1, -1):
            yy = min(y(x0), y(x1 - .3)) - .30; bench(m, ((x0 + x1) / 2 - .1, sd * yy, zf + .42), (x1 - x0 - .7, .44), zf, F, W, t=.10)
            m.pad(((x0 + x1) / 2 - .1, sd * (yy + .20), zf + .66), (x1 - x0 - .7, .10, .34), F, .035)
            for i in range(n - 1): lay.seat(x0 + .45 + i * (x1 - x0 - 1.35) / max(1, n - 2), sd * (yy - .02), zf + .42, zf, -sd * PI / 2)
    if not kit.LOD:
        for sd in (1, -1): handrail(m, (x0 + .3, sd * (y(x0) * .90 - .05), zt + .055), (x1 - .5, sd * (y(x0) * .90 - .05), zt + .055), .05, .011, CHROME, 4)
        hatch(m, ((x0 + x1) / 2, 0, zt + .12), (.55, .55), C, CHROME, True)
    # the pilot
    hx = helmx or x1 + 1.05; hy = -.34 if B < 2.8 else -.45; dash_(m, lay, hx, hy, zf + 1.0, .66, True, .45, W); m.box((hx + .09, hy, zf + .42), (.18, .62, .84), W, .02, skip='b'); lay.helm('stand', (hx - .60, hy, zf)); lay.stand(hx - .45, .42, zf)
    b = h.s_of(hx + .30); a = [(hx + .50, .0, h.zd(h.s_of(hx + .5), 0) + .01 if hx + .5 > xb else h.top(b) + .02), (hx + .30, y(hx) * .72, h.top(b) + .03), (hx - .15, y(hx) + .07, h.top(b) + .01), (hx - .75, y(hx - .7) + .08, h.top(.6) + .01)]; a = [(p[0], -p[1], p[2]) for p in a[:0:-1]] + a; pane(m, a, [(p[0] - g * .35, p[1] * .96, p[2] + g) for p, g in zip(a, (.34, .56, .60, .60, .60, .56, .34))], CHROME)
    bench(m, (xa + .28, 0, zf + .42), (.50, 2 * w(sa + .03) - .08), zf, F, W, back=.36, t=.10); [lay.seat(xa + .30, q, zf + .42, zf, 0.) for q in (-.5, .5)]
    if not kit.LOD: flag(m, (h.x(.012, 1.), 0, h.top(0)), .8); mastlight(m, (x1 - .5, 0, zt + .12), .30); horn(m, (x1 - .35, .4, zt + .08)); 
    d['lid'] = (h, sa, sb); return h, d, zt
@boat('motoscafo')
def motoscafo(m, lay): h, d, zt = saloon_(m, lay, 9.4, 2.45, (.78, .76, 1.05), -2.1, 1.0, 1.62, nwin=2, sb=.74); return d
@boat('taxi_limousine')
def limo(m, lay): h, d, zt = saloon_(m, lay, 11.2, 2.62, (.80, .78, 1.12), -3.2, 1.55, 1.66, nwin=2, sb=.74, roofcol=MAHO); return d
@boat('lancia_granturismo')
def granturismo(m, lay): h, d, zt = saloon_(m, lay, 13.5, 3.04, (.92, .90, 1.30), -4.4, 2.3, 1.84, zf=.28, nwin=3, sb=.76, roofcol=E); return d
@boat('lancione_scuola')
def scuola(m, lay): h, d, zt = saloon_(m, lay, 13.0, 3.30, (.95, .92, 1.25), -4.6, 2.4, 1.90, zf=.30, nwin=4, sb=.76, wall=C, roofcol=C, deck_=C, sole=C, stripe=True, blunt=.68); return d
@boat('navetta_hotel')
def navetta(m, lay):
    h, xa, xb, w, zf, d = launch_(m, lay, 10.5, 2.58, (.80, .78, 1.12), sa=.09, sb=.74); dash_(m, lay, 1.95, -.45, zf + 1.0, .66, True, .45); m.box((2.04, -.45, zf + .42), (.18, .62, .84), MAHO, .02, skip='b'); lay.helm('stand', (1.35, -.45, zf)); b = h.s_of(2.2); y = lambda x: h.half(h.s_of(x)) - .2
    a = [(2.45, 0, h.top(b) + .03), (2.25, .75, h.top(b) + .03), (1.8, y(1.8), h.top(.66) + .01), (1.1, y(1.1), h.top(.6) + .01)]; a = [(p[0], -p[1], p[2]) for p in a[:0:-1]] + a; pane(m, a, [(p[0] - g * .35, p[1] * .96, p[2] + g) for p, g in zip(a, (.34, .56, .60, .60, .60, .56, .34))], CHROME); z = zf + 2.02
    roof(m, [(1.5, .85, z), (-3.7, 1.02, z)], E, .06, .03, .10)
    for x in (1.3, -.4, -2.0, -3.5):
        for sd in (1, -1): m.tube([(x, sd * (y(x) + .05), h.top(h.s_of(x)) - .02), (x, sd * .98, z)], .020, CHROME, 7)
    for i in range(4):
        x = .55 - 1.05 * i
        for sd in (1, -1): bench(m, (x, sd * .62, zf + .42), (.44, .78), zf, F, MAHO, back=.38, t=.10); lay.seat(x + .02, sd * .62, zf + .42, zf, 0.)
    if not kit.LOD: flag(m, (h.x(.012, 1.), 0, h.top(0)), .8)
    return d
@boat('funebre')
def funebre(m, lay):
    h, xa, xb, w, zf, d = launch_(m, lay, 10.0, 2.46, (.80, .76, 1.12), sa=.10, sb=.72, wood_=DARKW, deck_=A, sole=DARKW); x0, x1 = -.3, 1.0; y = 1.0; zt = zf + 1.98; lo = [(x1, .72, zf), (x1 - .25, y, zf), (x0, y, zf)]; top = [(p[0] - .12 * (i < 2), p[1] * .92, zt) for i, p in enumerate(lo)]; wv = .50
    house(m, lo, top, DARKW, {'front': [(.08, wv, .47, .90, .05), (.53, wv, .92, .90, .05)], 1: [(.12, wv, .88, .90, .05)], 'back': [(.3, .012, .7, .92, .04, 'door')]}, DARKW, .035, frame=BRASS); roof(m, top, A, .07, .05, .10); dash_(m, lay, .72, -.42, zf + 1.0, .6, True, .4, DARKW); lay.helm('stand', (.13, -.42, zf)); lay.stand(.15, .45, zf)
    # the bier, the coffin with its flowers, the four lamps
    m.box((-2.1, 0, zf + .28), (2.5, .95, .56), DARKW, .02); m.box((-2.1, 0, zf + .585), (2.5, .99, .04), BRASS, .008); f = [(-.95, .18), (-.35, .31), (.95, .22), (.95, -.22), (-.35, -.31), (-.95, -.18)]; f = f[::-1] if sum(f[i][0] * f[(i + 1) % 6][1] - f[(i + 1) % 6][0] * f[i][1] for i in range(6)) < 0 else f; m.slab([(x - 2.1, y_) for x, y_ in f], zf + .62, zf + .96, MAHO, bev=.03); m.slab([(x * .9 - 2.1, y_ * .8) for x, y_ in f], zf + .96, zf + 1.03, MAHO, bev=.02)
    if not kit.LOD:
        import random as R; r = R.Random(4)
        for _ in range(38): m.pad((-2.1 + r.uniform(-.55, .55), r.uniform(-.2, .2), zf + 1.05 + r.uniform(0, .10)), (.12, .11, .09), (CREAM, col(.75, .55, .60, .1), GREEN)[r.randrange(3)], .035, yaw=r.uniform(0, 3))
    for x in (-.95, -3.25):
        for sd in (1, -1): m.tube([(x, sd * .85, zf), (x, sd * .85, zf + 1.15)], .02, BRASS, 7); m.box((x, sd * .85, zf + 1.27), (.15, .15, .22), BRASS, .02); m.box((x, sd * .85, zf + 1.42), (.10, .10, .07), BRASS, .02) if not kit.LOD else None
    for sd in (1, -1): handrail(m, (-3.4, sd * h.half(.2) * .92, h.top(.2)), (-.5, sd * h.half(.45) * .92, h.top(.45)), .14, .012, BRASS, 4)
    return d

# ---------------------------------------------------------------- topa's relatives with a console, a cabin, a sail
@boat('gozzo_60')
def gozzo(m, lay):
    h, zf, sa, sb, w = topa_(m, lay, 6.0, 2.16, (.72, .58, .96)); xb = h.x(sa, 1.); bench(m, (xb + .25, 0, .46), (.46, 1.2), zf, t=.07); console(m, (xb + 1.35, -.35), zf, .55, .86, .42, OAK, lay=lay, screen=False); lay.helm('stand', (xb + .92, -.35, zf + .02)); [lay.seat(xb + .27, y, .46, zf, 0.) for y in (-.35, .35)]; enginebox(m, (xb + 1.9, .15, zf), (.75, .6, .36), C, top=OAK); hub = inboard(m, h, -2.7, .17); lay.prop(hub); bimini(m, -2.3, -.2, 1.7, zf + 2.0, h.top(.3), y0=.95, bows=3); [lay.board(.2, sd * h.half(.5), h.top(.5)) for sd in (1, -1)]
    return dict(hull=h, lid=(h, sa, sb), grime=.3, cover=lambda q: cover(q, h, .04, .80, .18))
def woodcabin(m, lay, h, zf, x0, x1, H, y=None, mat=C, rf=OAK, helm_y=-.20):
    """a square little wheelhouse of painted wood"""
    s = h.s_of; y = y or min(h.half(s(x0)), h.half(s(x1))) - .30; zt = zf + H; lo = [(x1, y * .94, zf), (x0, y, zf)]; top = [(x1 - .10, y * .90, zt), (x0, y * .95, zt)]; wv = max(.46, (h.top(.5) + .12 - zf) / H); n = 2 if x1 - x0 > 1.3 else 1
    house(m, lo, top, mat, {'front': [(.07, wv, .48, .88, .03), (.52, wv, .93, .88, .03)], 0: [((i + .12) / n, wv, (i + .88) / n, .88, .03) for i in range(n)], 'back': [(.34, .012, .70, .90, .02, 'door'), (.07, wv, .29, .88, .03)]}, mat, .035, frame=OAK if mat != OAK else BLACK); roof(m, top, rf, .10, .035, .07, front=.18); dash_(m, lay, x1 - .38, helm_y, zf + 1.0, .55, True, .4, OAK if mat != OAK else DARKW); lay.helm('stand', (x1 - .88, helm_y, zf + .01)); return y, zt
@boat('gozzo_cabinato_75')
def gozzo_cab(m, lay):
    h, zf, sa, sb, w = topa_(m, lay, 7.5, 2.50, (.80, .66, 1.12)); woodcabin(m, lay, h, zf, -.75, .85, 2.02, .82); bench(m, (h.x(sa, 1.) + .26, 0, .48), (.46, 1.4), zf, t=.07); [lay.seat(h.x(sa, 1.) + .28, y, .48, zf, 0.) for y in (-.4, .4)]; hub = inboard(m, h, -3.4, .18); lay.prop(hub); [lay.board(-1.6, sd * h.half(.3), h.top(.3)) for sd in (1, -1)]
    if not kit.LOD: mastlight(m, (-.4, 0, zf + 2.02), .4); lifering(m, (.0, .86, zf + 1.1) if False else (-.80, .55, zf + 1.35), 'x', .24); enginebox(m, (-1.32, 0, zf), (.8, .7, .34), C, top=OAK)
    return dict(hull=h, lid=(h, sa, sb), grime=.3)
def mast_(m, x, z0, H, r=.05, mat=OAK, stays=(), top=True):
    m.tube([(x, 0, z0), (x, 0, z0 + H * .6), (x, 0, z0 + H)], [r, r * .9, r * .5], mat, 8)
    for p in stays: m.tube([(x, 0, z0 + H * .93), p], .006 if not kit.LOD else .010, ZINC, 4)
def lugsail(m, x, z0, H, foot, colr, set_=True, motif=None):
    """the lagoon's lug sail: set, or furled along its yards"""
    a = v(x + foot * .22, .04, z0 + .55); b = v(x - foot * .78, .04, z0 + .62); c = v(x - foot * .52, .04, z0 + H * 1.04); d = v(x + foot * .20, .04, z0 + H * .60)
    if set_:
        n = seg(10, 4); G = [[lerp(lerp(a, b, i / n), lerp(d, c, i / n), j / n) + v(0, .22 * math.sin(PI * i / n) * math.sin(PI * min(1, .15 + j / n * .85)), 0) for j in range(n + 1)] for i in range(n + 1)]; m.sheet(G, colr, .008, 80); m.tube([lerp(d, c, -.03), lerp(d, c, 1.03)], .030, OAK, 6); m.tube([lerp(a, b, -.03), lerp(a, b, 1.03)], .028, OAK, 6)
    else: m.tube([(x + foot * .24, .10, z0 + .62), (x - foot * .3, .12, z0 + .70), (x - foot * .8, .10, z0 + .66)], [.05, .12, .06], colr, 8); m.tube([(x + foot * .28, .10, z0 + .74), (x - foot * .84, .10, z0 + .78)], .028, OAK, 6)
@boat('sanpierota')
def sanpierota(m, lay):
    h, x0, x1, zf, d = skiff(m, lay, 7.2, 1.86, (.52, .46, .82), stern=.58, blunt=.92, full=2.0, bow=.70, trim=OAK, seats=1, rake=.50, chine=.74, notch=.44, rk=2.4, gear=False); mast_(m, 1.0, zf, 4.3, .05); lugsail(m, 1.0, zf + .80, 3.7, 3.2, col(.60, .20, .06, .05), True); 
    with m.into('rudder'): m.box((h.x(0, 1.) - .12, .32, -.05), (.34, .03, .9), OAK, .01)
    d['cover'] = None; return d
@boat('topo')
def topo(m, lay):
    """topo: nine metres, round bow, the small wheelhouse aft over the engine"""
    h, zf, sa, sb, w = topa_(m, lay, 9.2, 2.60, (.88, .70, 1.30)); woodcabin(m, lay, h, zf, -2.75, -1.25, 1.95, .80); hub = inboard(m, h, -4.2, .20); lay.prop(hub); [lay.board(.5, sd * h.half(.52), h.top(.52)) for sd in (1, -1)]; [lay.stand(x, y, zf + .02) for x, y in ((.6, .3), (1.6, -.3))]
    if not kit.LOD: mastlight(m, (-2.0, 0, zf + 2.06), .5); crate(m, (.4, -.5, zf + .02), .1); crate(m, (1.1, -.45, zf + .02), -.1, col(.55, .05, .04, .2)); coil(m, (1.9, .3, zf + .02), .2)
    return dict(hull=h, lid=(h, sa, sb), grime=.4)
@boat('pescatore_laguna')
def pescatore(m, lay):
    h, x0, x1, zf, d = skiff(m, lay, 7.4, 2.24, (.62, .56, .88), stern=.76, blunt=.76, full=2.3, bow=.78, trim=OAK, seats=0, rake=.40, chine=.78, notch=.48, gear=False, console_=True); net(m, (1.2, .30, zf), (1.3, .8, .40), seed=3); [pot(m, (-.2 + .42 * i, -.62, zf), .19, .55) for i in range(3)]; crate(m, (-.1, .55, zf), .05, col(.55, .05, .04, .2), fill=col(.45, .52, .55, .6)); crate(m, (-.75, .55, zf), .02); crate(m, (-.1, .55, zf + .28), -.05, col(.85, .85, .83, .2)); console(m, (-1.75, -.45), zf, .5, .86, .38, C, lay=lay, glass=False); lay.helm('stand', (-2.2, -.45, zf)); lay.stand(-1.4, .35, zf); tyres(m, h, (-1.6, .8), R=.22) if not kit.LOD else None; d['cover'] = None; d['grime'] = .5; return d
@boat('bragozzo')
def bragozzo(m, lay):
    """the painted fishing boat of Chioggia: round and full at both ends, two masts, lug sails furled or set"""
    h = Hull(8.6, 2.90, (.98, .72, 1.42), draft=.40, stern=.52, mid=.48, full=2.8, blunt=.62, aft=2.2, chine=.80, flare=.09, rocker=(.10, .36), rake=(.10, .30), th=.05, chine_up=(.1, .5)); zf = .22; sa, sb = .22, .70; h.skin(m, A, strake=B_, strakek=.80, line=.10); w = lambda s: h.half(s) - .42; h.deck(m, sb, 1., OAK, camber=.07, ends='0'); h.deck(m, 0, sa, OAK, camber=.04, ends='1'); h.deck(m, sa, sb, OAK, inner=w, n=seg(14, 5), nc=1, lip=.05); h.well(m, sa, sb, w, zf, C, floor=LARCH, lip=.05); h.rail(m, DARKW, w=.09, up=.16, down=.05, out=.03); h.strip(m, DARKW, z=.22, w=.07, t=.04)
    mast_(m, 1.55, zf, 5.6, .075, OAK, [(1.5, sd * h.half(.68), h.top(.68)) for sd in (1, -1)]); lugsail(m, 1.55, zf + .9, 4.6, 3.6, col(.62, .20, .05, .05), False); y, zt = woodcabin(m, lay, h, zf, -2.35, -.95, 2.0, .80, C, E); hub = inboard(m, h, -3.75, .24); lay.prop(hub); [lay.board(.4, sd * h.half(.5), h.top(.5) + .16) for sd in (1, -1)]; lay.stand(-.45, -.25, zf); net(m, (.3, .45, zf), (1.2, .8, .4), seed=5); crate(m, (1.0, -.6, zf), .1, fill=col(.45, .52, .55, .6)); crate(m, (.35, -.7, zf), 0)
    p = h.pt(1., 1.); m.box((p[0] - .10, 0, p[2] + .10), (.18, .13, .62), DARKW, .02); [bollard(m, (h.x(s, 1.), sd * (h.half(s) - .2), h.zd(s, h.half(s) - .2)), .24) for s in (.06, .88) for sd in (1, -1)] if not kit.LOD else None
    if not kit.LOD: [m.cyl(h.pt(.955, .74, side=sd) + v(0, -sd * .01, 0), h.pt(.955, .74, side=sd) + v(.01, sd * .016, 0), .11, WHITE, 16) for sd in (1, -1)]; [m.cyl(h.pt(.955, .74, side=sd), h.pt(.955, .74, side=sd) + v(.012, sd * .024, 0), .05, BLACK, 12) for sd in (1, -1)]; anchor(m, (h.x(.90, 1.), .2, h.zd(.9, .2) + .01), .4, 1.2)
    return dict(hull=h, lid=(h, sa, sb), grime=.45)
@boat('vela_laguna')
def vela(m, lay):
    """a sailing dinghy: bermudan sails, centreboard case, side benches"""
    h = Hull(4.6, 1.70, (.44, .42, .58), draft=.16, kind='round', stern=.72, mid=.42, full=2.3, blunt=.85, aft=2., rocker=(.04, .16), rake=(.02, .20), th=.02); zf = .06; sa, sb = .05, .66; w = lambda s: h.half(s) - .20; h.skin(m, A, strake=B_, strakek=.86, line=.02); h.deck(m, sb, 1., C, camber=.05, ends='0'); h.deck(m, 0, sa, C, camber=0, n=2, ends='1'); h.deck(m, sa, sb, C, inner=w, camber=0, nc=1); h.well(m, sa, sb, w, zf, C); h.rail(m, B_, w=.02, up=.004, down=.03, out=.02); m.box((-.10, 0, zf + .15), (1.0, .06, .30), OAK, .01); thwart(m, h, .15, zf + .30, .22, .025, OAK, ins=.2)
    x = .82; sails(m, x, h.top(.7), 5.0, 1.95, .55, h.pt(1., 1.), .035); 
    with m.into('rudder'): m.box((h.x(0, 1.) - .12, 0, .05), (.22, .025, .95), OAK, .008)
    with m.into('tiller'): m.tube([(h.x(0, 1.) - .06, 0, .50), (h.x(0, 1.) + .85, .05, .56)], .016, OAK, 6)
    lay.tiller((h.x(0, 1.) + .80, .05, .56), (h.x(0, 1.) - .06, 0, .50)); lay.helm('sit', (-1.45, h.half(.2) - .15, h.top(.2))); lay.seat(-.6, h.half(.38) - .15, h.top(.38), zf, -PI / 2); lay.board(0, h.half(.5), h.top(.5)); lay.board(0, -h.half(.5), h.top(.5)); return dict(hull=h, lid=(h, sa, sb), grime=.1)
def sails(m, x, z0, H, boom, gap, bow, r=.05, furled=False, jib=True, mat=ZINC, beam_=.7):
    """a bermudan rig: mast, boom, mainsail and jib with their belly"""
    mast_(m, x, z0 - .3, H + .3, r, mat, [(bow[0] - .05, 0, bow[2]), (x - .15, beam_, z0), (x - .15, -beam_, z0)]); zb = z0 + gap; m.tube([(x - .05, 0, zb), (x - boom, 0, zb)], r * .7, mat, 7); n = seg(9, 3); W = col(.86, .86, .83, .05)
    if furled: m.tube([(x - .1, 0, zb + .10), (x - boom * .5, 0, zb + .13), (x - boom * .95, 0, zb + .08)], [.13, .11, .06], E, 8); m.tube([(bow[0] - .10, 0, bow[2] + .25), (lerp(bow[0], x, .55), 0, lerp(bow[2], z0 + H * .9, .55)), (x + .08, 0, z0 + H * .86)], [.05, .045, .02], E, 6); return
    a, b, c = v(x - .06, 0, zb + .06), v(x - boom * .97, 0, zb + .06), v(x - .05, 0, z0 + H * .97); G = [[lerp(lerp(a, c, j / n), lerp(b, c, j / n), i / n) + v(-.14 * boom * math.sin(PI * j / n) * (i / n), .13 * boom * math.sin(PI * i / n) * (1 - j / n) ** .5, 0) for j in range(n)] + [c + v(-.02 * i / n, 0, 0)] for i in range(n + 1)]; m.sheet(G, W, .008, 80)
    if jib: a, b, c = v(bow[0] - .08, 0, bow[2] + .15), v(x - .1, .30, z0 + .25), v(x + .10, 0, z0 + H * .80); G = [[lerp(lerp(a, c, j / n), lerp(b, c, j / n), i / n) + v(0, .10 * math.sin(PI * i / n) * (1 - j / n) ** .5, 0) for j in range(n)] + [c + v(-.02 * i / n, 0, 0)] for i in range(n + 1)]; m.sheet(G, W, .008, 80)
@boat('sloop_85')
def sloop(m, lay):
    """a small cruising yacht at her mooring: cabin, cockpit with a tiller, the sails furled"""
    h = Hull(8.5, 2.70, (.92, .86, 1.08), draft=.42, kind='round', stern=.66, mid=.44, full=2.1, blunt=.90, aft=2.1, rocker=(.34, .30), rake=(.55, .70), th=.03, rk=1.8); sa, sb = .06, .36; zf = .30; w = lambda s: h.half(s) - .52; h.skin(m, A, strake=B_, strakek=.90, line=.07); h.deck(m, sb, 1., C, camber=.07, ends='0', n=seg(16, 5)); h.deck(m, 0, sa, C, camber=.02, n=2, ends='1'); h.deck(m, sa, sb, C, inner=w, camber=0, nc=seg(3, 1)); h.well(m, sa, sb, w, zf, C, floor=TEAK); h.rail(m, ZINC, w=.02, up=.03, down=.03, out=.015)
    x0, x1 = h.x(sb, 1.), 2.1; zd = lambda x, y: h.zd(h.s_of(x), y) - .03; Y = lambda x: h.half(h.s_of(x)) - .50; lo = [(x1, .35, zd(x1, .35)), (.6, Y(.6), zd(.6, Y(.6))), (x0, Y(x0), zd(x0, Y(x0)))]; zt = h.top(.5) + .42; top = [(x1 - .55, .32, zt - .06), (.5, Y(.6) * .86, zt), (x0, Y(x0) * .88, zt + .03)]
    house(m, lo, top, C, {0: [(.16, .28, .56, .76, .05)], 1: [(.08, .26, .44, .78, .06), (.54, .26, .92, .78, .06)], 'back': [(.34, .05, .66, .95, .02)]}, C, .03); roof(m, top, C, .0, .03, .07); 
    for sd in (1, -1): m.pad((lerp(h.x(sa, 1.), x0, .5), sd * (w(.2) + .16), h.top(.2) + .02), (1.9, .34, .06), F, .025) if not kit.LOD else None
    sails(m, .75, zt + .08, 8.6, 3.0, .55, h.pt(1., 1.), .055, furled=True, beam_=1.15); bowrail(m, h, .84, .99, .55, .05, 2, .012)
    for sd in (1, -1):
        P = [h.pt(s, 1., ins=.06, side=sd) for s in (.06, .26, .46, .66, .84)]; [m.tube([p, p + v(0, 0, .55)], .011, CHROME, 5) for p in P]; 
        if not kit.LOD: [m.tube([p + v(0, 0, q) for p in P], .004, ZINC, 4) for q in (.55, .28)]
    with m.into('tiller'): m.tube([(h.x(.03, 1.), 0, h.top(0) + .06), (h.x(.03, 1.) + .85, .50, h.top(0) + .20)], .02, OAK, 6)
    with m.into('rudder'): m.box((h.x(0, 1.) + .10, 0, -.05), (.34, .04, 1.2), D, .012)
    m.box((-.2, 0, -.62), (1.9, .10, .7), D, .04); lay.tiller((h.x(.03, 1.) + .81, .475, h.top(0) + .195), (h.x(.03, 1.), 0, h.top(0) + .06)); lay.k.append('helm=sit,-3.0,%.3f,%.3f,%.3f,%.3f' % (w(.15) + .10, h.top(.15) + .05, -PI / 2, zf)); [lay.seat(x, sd * (w(.2) + .16), h.top(.2) + .05, zf, -sd * PI / 2) for x, sd in ((-2.3, 1), (-2.6, -1), (-1.9, -1))]; [lay.board(-1.0, sd * h.half(.38), h.top(.38)) for sd in (1, -1)]; return dict(hull=h, lid=(h, sa, sb), grime=.12)

# ---------------------------------------------------------------- the boats that work
def work_(m, lay, L, B, sheer, sa=.24, sb=.80, zf=.20, wood_=False, helm='canopy', hw=.16, tyres_=True, bul=.0, hmat=None, floor=None, house_=None, canopyw=None, rail_=None, stripe=True, blunt=.58, full=3.2, draft=.45, stern=.80):
    """a cargo boat: long open hold, short foredeck with its bitts, the pilot aft over the engine"""
    h = Hull(L, B, sheer, draft=draft, stern=stern, mid=.45, full=full, blunt=blunt, aft=2.4, chine=.86, flare=.03, rocker=(.16, .42), rake=(.10, .55), th=.05, chine_up=(.12, .5), rk=2.4); w = lambda s: max(0., h.half(s) - hw - .03); dk = OAK if wood_ else GREY; h.skin(m, A, strake=B_ if stripe else None, strakek=.80, line=.10, ns=seg(28, 10)); fl = floor or (LARCH if wood_ else ZINC)
    h.deck(m, sb, 1., dk, camber=.05, ends='0', n=seg(10, 4)); h.deck(m, 0, sa, dk, camber=.03, ends='1', n=seg(6, 3)); h.deck(m, sa, sb, dk, inner=w, camber=0, n=seg(18, 6), nc=1, lip=.05); h.well(m, sa, sb, w, zf, hmat or C, floor=fl, lip=.05, n=seg(18, 6)); h.rail(m, rail_ or (DARKW if wood_ else B_), w=.06, up=.05, down=.07, out=.045, n=seg(28, 10)); h.strip(m, RUBBER if not wood_ else DARKW, z=.30, w=.08, t=.05, n=seg(24, 8))
    # a coaming round the hold
    S = h.st(sa, sb, seg(14, 5))
    for sd in (1, -1): m.sweep([v(h.x(s, 1.), sd * w(s), h.top(s) - .01) for s in S], [(.02, 0), (.02, .13), (-.02, .13), (-.02, -.04)], hmat or C, [v(0, sd, 0)] * len(S))
    for s, sg in ((sa, -1), (sb, 1)): m.box((h.x(s, 1.) + sg * .02, 0, h.top(s) + .06), (.04, 2 * w(s) + .04, .16), hmat or C, .01)
    p = h.pt(1., 1.); m.box((p[0] - .12, 0, p[2] + .02), (.20, .16, .50), DARKW if wood_ else A, .02)
    for s in (.045, .90):
        for sd in (1, -1): y = sd * (h.half(s) - .26); bollard(m, (h.x(s, 1.), y, h.zd(s, y) - .01), .30, DARKW if wood_ else BLACK)
    if tyres_: tyres(m, h, [L * q for q in ((-.30, 0., .30) if not kit.LOD else (-.30, .0, .30))], R=.30)
    if not kit.LOD:
        coil(m, (h.x(.86, 1.), .15, h.zd(.86, .15) + .0), .20, 3, .014); anchor(m, (h.x(.92, 1.), -.15, h.zd(.92, .15) + .01), -.3, 1.4); ring(m, h.pt(1., .7) + v(.02, 0, 0), .05, 'y'); sidelights(m, (h.x(.87, 1.), 0, h.top(.87) + .10), h.half(.87) - .02)
        for sd in (1, -1): S2 = h.st(sa, sb, 5); [m.box((h.x(q, 1.), sd * (w(q) - .035), (zf + h.top(q)) / 2), (.05, .05, h.top(q) - zf - .06), hmat or C, .006) for q in S2[1:-1]]
    xa, xb = h.x(sa, 1.), h.x(sb, 1.); zd = h.top(sa * .5) - .01; hx = -L / 2 + (L * sa) * .52; hub = inboard(m, h, -L / 2 + .75, .32, r=.03, blade=(.5, .62)); lay.prop(hub); d = dict(hull=h, lid=(h, sa, sb), grime=.55)
    for sd in (1, -1): lay.board(xa + .8, sd * h.half(h.s_of(xa + .8)), h.top(h.s_of(xa + .8)) + .05)
    if helm in ('canopy', 'stand'):
        enginebox(m, (-L / 2 + .85, -.35, zd), (.9, .8, .30), C, top=dk); console(m, (hx + .35, .45), zd, .62, .98, .42, C, lay=lay, glass=False, screen=False); lay.helm('stand', (hx - .12, .45, zd + .01)); lay.stand(hx + .1, -.75, zd + .01); r = .85
        if helm == 'canopy':
            z = zd + 2.05; W = canopyw or min(1.9, B * .62); roof(m, [(hx + 1.05, W / 2, z), (hx - .75, W / 2, z)], E, .05, .03, .09)
            for x in (hx + 1.0, hx - .70):
                for sd in (1, -1): m.tube([(x, sd * W / 2, zd - .02), (x, sd * W / 2, z)], .020, CHROME, 7)
            if not kit.LOD: mastlight(m, (hx, 0, z + .10), .45); horn(m, (hx + .9, .3, z + .06)); lifering(m, (hx - .72, 0, z - .62), 'x', .26); extinguisher(m, (hx + .5, -.05, zd)); antenna(m, (hx - .5, .6, z + .05), 1.6)
    elif helm == 'house': cab_(m, lay, h, hx - .80, hx + .72, min(h.half(h.s_of(hx + .7)), h.half(max(.02, h.s_of(hx - .8)))) - .36, zd, 2.05, house_)
    return h, xa, xb, w, zf, zd, d
def cab_(m, lay, h, x0, x1, y, z, H, mat=None, rf=None, over=.12, rake=.14, back='door', dy=0.):
    """a steel wheelhouse"""
    mat = mat or C; zt = z + H; lo = [(x1, y * .72, z), (x1 - .22, y, z), (x0, y, z)]; top = [(x1 - rake, y * .70, zt), (x1 - .22 - rake * .8, y * .95, zt), (x0, y * .95, zt)]
    house(m, lo, top, mat, {'front': [(.06, .50, .48, .88, .06), (.52, .50, .94, .88, .06)], 0: [(.12, .50, .88, .88, .05)], 1: [(.08, .50, .48, .88, .06), (.56, .012, .94, .88, .05, 'door')] if x1 - x0 > 1.3 else [(.1, .50, .9, .88, .06)], 'back': [(.10, .50, .45, .88, .06), (.55, .50, .90, .88, .06)] if x1 - x0 > 1.3 else [(.3, .012, .7, .88, .04, 'door')]}, CREAM, .04); roof(m, top, rf or B_, over, .05, .06, front=.18)
    xd = x1 - .42; m.box((xd + .02, 0, z + .78), (.40, y * 1.35, .44), CREAM, .03); m.box((xd + .02, 0, z + .28), (.36, y * 1.2, .56), CREAM, .02, skip='b'); dials(m, (xd - .19, -.05, z + .88), .15, 4, .7, .036); q = (xd - .32, .05, z + .98); wheel(m, q, .20, .30, DARKW, 6, .015, BRASS); l = (xd - .22, -.30, z + 1.10); m.box((xd - .10, -.30, z + .98), (.24, .16, .10), CREAM, .02); lever(m, l); lay.wheel(q, .20, .30); lay.lever(l); lay.horn((xd - .19, .38, z + .92)); lay.helm('stand', (xd - .74, -.02, z + .01)); 
    if not kit.LOD: mastlight(m, (x0 + .4, 0, zt + .12), .8); horn(m, (x1 - .5, .35, zt + .08), 0., 2); antenna(m, (x0 + .2, -.4, zt + .06), 1.9); radar(m, (x0 + .75, 0, zt + .12), .24); lifering(m, (x0 - .06, 0, z + 1.35) if back != 'door' else (x0 - .06, y * .0, z + 1.3), 'x', .27) if x1 - x0 > 1.3 else None; handrail(m, (x0 + .2, y * .95 + .02, z + 1.0) if False else (x0 + .15, y * .85, zt + .06), (x1 - .45, y * .80, zt + .06), .05, .012, CHROME, 3)
    return zt
def stack(m, x0, x1, y, z, seed, kind='parcel', H=1.0):
    """goods stowed from x0 to x1, y either side"""
    import random as R; r = R.Random(seed); x = x0
    while x < x1 - .35:
        l = r.uniform(.45, .75); yy = -y; n = 0
        while yy < y - .35:
            wd = r.uniform(.42, .70); hh = r.uniform(.3, .55); top = z
            for k in range(3):
                if top - z + hh > H or k and r.random() < .30: break
                if kit.LOD: r.uniform(0, 1), r.randrange(4), r.random(); hh, wd, l = (.30, .43, .63) if kind == 'crate' else (hh, wd, l); top += hh; continue
                if kind == 'parcel': parcel(m, (x + l / 2, min(yy + wd / 2, y - wd / 2 + .05), top), (l * .94, wd * .93, hh), r.uniform(-.05, .05), (PLY, col(.62, .48, .32, .1), CREAM, col(.45, .32, .20, .1))[r.randrange(4)], r.random() < .6)
                elif kind == 'crate': crate(m, (x + .32, yy + .22, top), 0., (col(.05, .22, .50, .2), col(.55, .05, .04, .2), col(.05, .32, .14, .2), col(.80, .55, .05, .2))[r.randrange(4)], (.60, .40, .30)); hh = .30; wd = .43; l = .63
                top += hh
            if kit.LOD and top > z: m.box((x + l / 2, yy + wd / 2, (z + top) / 2), (l * .94, wd * .93, top - z), PLY if kind == 'parcel' else (col(.05, .22, .50, .2), col(.55, .05, .04, .2), col(.05, .32, .14, .2), col(.80, .55, .05, .2))[int(yy * 7 + x * 3) % 4], 0)
            yy += wd + .02
        x += l + .03
def pallet(m, p, s=(1.2, .8), H=.9, mat=CREAM, wrap=True):
    x, y, z = p; [m.box((x, y + k * s[1] * .42, z + .05), (s[0], .10, .10), LARCH, .004) for k in (-1, 0, 1)]; m.box((x, y, z + .115), (s[0], s[1], .025), LARCH, .004); m.box((x, y, z + .13 + H / 2), (s[0] * .96, s[1] * .96, H), mat, .03)
@boat('corriere')
def corriere(m, lay): h, xa, xb, w, zf, zd, d = work_(m, lay, 12.0, 3.06, (.98, .80, 1.35)); stack(m, xa + .5, xb - .5, w(.5) - .35, zf, 3, 'parcel', 1.25); return d
@boat('bevande')
def bevande(m, lay): h, xa, xb, w, zf, zd, d = work_(m, lay, 12.5, 3.16, (.98, .80, 1.35), wood_=True); stack(m, xa + 1.4, xb - .8, .85, zf, 7, 'crate', 1.25); [m.rev([(0, 0), (.20, 0), (.21, .02), (.21, .56), (.20, .58), (0, .57)], ZINC, 12, (xa + .55 + .46 * i, y, zf), cr=40) for i in range(2) for y in (-.7, -.24, .24, .7)]; return d
@boat('poste')
def poste(m, lay):
    h, xa, xb, w, zf, zd, d = work_(m, lay, 11.5, 2.96, (.98, .80, 1.30), stripe=True); y = min(w(.35), w(.70)) - .12; van_(m, xa + .35, xb - .45, y, zf + .1, 2.0, A, B_); vansign(m, (xa + xb) / 2, y, zf + 1.65, 'txt_poste'); return d
def vansign(m, x, y, z, k, l=2.4):
    if not kit.LOD:
        for sd in (1, -1): sign(m, (x + sd * l / 2, sd * (y + .012), z - l / 8), (x - sd * l / 2, sd * (y + .012), z - l / 8), (x - sd * l / 2, sd * (y + .012), z + l / 8), (x + sd * l / 2, sd * (y + .012), z + l / 8), k)
def van_(m, x0, x1, y, z, H, mat, band, shut=True):
    """a closed box over the hold: ribs, a rolling shutter aft, lamps"""
    m.box(((x0 + x1) / 2, 0, z + H / 2), (x1 - x0, 2 * y, H), mat, .05); 
    for sd in (1, -1): m.box(((x0 + x1) / 2, sd * y, z + H * .56), (x1 - x0 - .3, .02, .34), band, .004)
    if not kit.LOD:
        n = int((x1 - x0) / .62)
        for i in range(n + 1):
            for sd in (1, -1): m.box((lerp(x0 + .08, x1 - .08, i / n), sd * (y + .006), z + H * .20), (.045, .03, H * .30), mat, .004)
        for i in range(13): m.box((x0 - .012, 0, z + .22 + i * H * .062), (.03, 2 * y - .4, H * .054), ZINC, .006)
        m.box((x0 - .03, 0, z + .20), (.05, .3, .04), CHROME, .008); [m.box((x0 - .02, sd * (y - .1), z + H - .14), (.03, .08, .06), RED, .006) for sd in (1, -1)]
@boat('frigo')
def frigo(m, lay):
    h, xa, xb, w, zf, zd, d = work_(m, lay, 12.0, 3.06, (.98, .80, 1.35), stripe=True); y = min(w(.35), w(.70)) - .14; van_(m, xa + .35, xb - .75, y, zf + .1, 2.05, WHITE, B_); vansign(m, (xa + xb) / 2 - .2, y, zf + 1.68, 'txt_frigo', 2.6); m.box((xb - .55, 0, zf + 1.65), (.45, 1.1, .75), WHITE, .05); [m.box((xb - .32, 0, zf + 1.42 + .1 * i), (.02, .9, .05), BLACK, .003) for i in range(5)] if not kit.LOD else None; return d
@boat('veritas')
def veritas(m, lay):
    """the rubbish boat: a covered hopper with hatches, bins, and the arm that empties the handcarts"""
    h, xa, xb, w, zf, zd, d = work_(m, lay, 13.0, 3.24, (1.0, .82, 1.35), wood_=False, sa=.25); y = min(w(.45), w(.72)) - .10; g = B_; x0, x1 = xa + 1.7, xb - .35; m.box(((x0 + x1) / 2, 0, zf + .72), (x1 - x0, 2 * y, 1.44), g, .05); n = 4
    for i in range(n):
        for sd in (1, -1): m.box((lerp(x0, x1, (i + .5) / n), sd * y * .5, zf + 1.47), ((x1 - x0) / n * .90, y * .92, .06), BLACK if i % 2 else GREY, .02, roll=sd * .06)
        if not kit.LOD: [m.box((lerp(x0, x1, i / n) + .06, sd * (y + .02), zf + .72), (.08, .06, 1.30), g, .01) for sd in (1, -1)]
    crane(m, (xa + .85, -.55), zf, 3.0, 1.75, .12, YELLOW, .25); lettering(m, h, 'txt_veritas', 1.2, .22, .52, 1.9)
    for i in range(3): bin_(m, (xa + .45 + .0 * i, .95 - .62 * i if i < 2 else .95, zf) if i < 2 else (xa + 1.12, .95, zf), GREEN)
    return d
def bin_(m, p, mat):
    x, y, z = p; m.slab([(x - .24, y - .22), (x + .24, y - .22), (x + .24, y + .22), (x - .24, y + .22)], z + .06, z + .90, mat, bev=.03); m.box((x, y, z + .94), (.54, .50, .06), mat, .025, pitch=.05)
    if not kit.LOD: [m.cyl((x - .18, y + sd * .20, z + .09), (x - .18, y + sd * .26, z + .09), .09, BLACK, 10) for sd in (1, -1)]
@boat('motobarca_cassoni')
def cassoni(m, lay):
    h, xa, xb, w, zf, zd, d = work_(m, lay, 12.5, 3.24, (1.0, .82, 1.35), helm='house', sa=.25); y = min(w(.35), w(.70)) - .22
    for i, c in enumerate((col(.10, .28, .55, .4), YELLOW)):
        x0 = xa + .45 + i * 2.95; m.box((x0 + 1.35, 0, zf + .75), (2.7, 2 * y, 1.5), c, .03); 
        if not kit.LOD: [m.box((x0 + .1 + .5 * k, sd * (y + .02), zf + .72), (.09, .06, 1.42), c, .01) for k in range(6) for sd in (1, -1)]; [m.box((x0 + .68 + 1.35 * k, sd * y * .5, zf + 1.53), (1.2, y * .85, .05), GREY, .015) for k in range(2) for sd in (1, -1)]
    return d
@boat('barge')
def barge(m, lay): h, xa, xb, w, zf, zd, d = work_(m, lay, 10.5, 2.96, (.96, .80, 1.25), helm='house', sa=.27); stack(m, xa + 2.6, xb - .7, .7, zf, 11, 'crate', .65); [m.box((xa + 1.2, y, zf + .10), (1.9, .22, .18), LARCH, .01) for y in (-.6, -.3, .0)] ; return d
@boat('cantiere')
def cantiere(m, lay):
    h, xa, xb, w, zf, zd, d = work_(m, lay, 14.0, 4.10, (1.10, .95, 1.45), helm='house', zf=.35, house_=B_); crane(m, (xb - 1.0, 0), zf, 4.6, 2.0, PI, YELLOW, .15); 
    for i in range(5): m.box((xa + 2.2, -1.05 + .20 * i, zf + .09), (3.6, .16, .16), LARCH, .008)
    for i in range(3): m.box((xa + 2.0, .75 + .22 * i, zf + .15), (2.6, .05, .30), RED, .004); heap(m, (xa + 4.7, .2, zf), (1.9, 2.2, .75), col(.42, .34, .24, .0), 5)
    for k in range(3): pallet(m, (xa + .75, -.95 + .95 * k, zf), (1.0, .8), .55, (col(.48, .20, .12, .05), CREAM, GREY)[k])
    return d
def heap(m, p, s, mat, seed):
    import random as R; r = R.Random(seed); n = seg(16, 7); k = seg(12, 5); f = [[r.uniform(.90, 1.08) for _ in range(k + 1)] for _ in range(n + 1)]
    m.grid([[(p[0] + s[0] * (i / n - .5), p[1] + s[1] * (j / k - .5), p[2] + s[2] * max(0, 1 - ((2 * i / n - 1) ** 2 * 1.0 + (2 * j / k - 1) ** 2 * .9)) ** .75 * f[i][j]) for j in range(k + 1)] for i in range(n + 1)], mat, cr=80)
@boat('sabbia')
def sabbia(m, lay):
    h, xa, xb, w, zf, zd, d = work_(m, lay, 16.0, 4.30, (1.15, 1.0, 1.50), helm='house', zf=.35, sa=.22, house_=C); heap(m, ((xa + xb) / 2 - .2, 0, zf), (xb - xa - .8, 2 * w(.5) - .15, 1.35), col(.62, .50, .32, .0), 9); return d
@boat('betoniera')
def betoniera(m, lay):
    """the concrete boat: a turning drum on its frame, the chute, a water tank"""
    h, xa, xb, w, zf, zd, d = work_(m, lay, 13.0, 3.90, (1.08, .92, 1.42), helm='house', zf=.32); x = (xa + xb) / 2 + .5; c = v(x, 0, zf + 1.45); R_ = rot(0, .20)
    with m.at(c, R=R_): m.rev([(.001, -1.75), (.55, -1.70), (1.02, -.75), (1.10, .10), (.86, 1.05), (.46, 1.75), (.40, 1.80), (.36, 1.78), (.30, 1.2), (.001, 1.1)], lambda j: B_ if j in (2,) else (WHITE if j < 6 else BLACK), 20, (0, 0, 0), 'x', cr=35); [m.torus((q, 0, 0), r_, .035, GREY, 'x', 20, 6) for q, r_ in ((-.75, 1.03), (.10, 1.11))]
    for sx in (-1.5, 1.25):
        for sd in (1, -1): m.box((x + sx, sd * .62, zf + .55), (.14, .12, 1.1), YELLOW, .01, roll=sd * .16)
        m.box((x + sx, 0, zf + 1.05), (.16, 1.1, .12), YELLOW, .01)
    for sd in (1, -1): m.box((x - .1, sd * .75, zf + .10), (3.4, .16, .18), YELLOW, .01)
    m.slab([(x + 1.95, -.16), (x + 3.1, -.13), (x + 3.1, .13), (x + 1.95, .16)], zf + 1.05, zf + 1.09, GREY); m.box((x + 1.95, 0, zf + 1.85), (.5, .6, .5), YELLOW, .05); m.cyl((xa + .8, -.95, zf), (xa + .8, -.95, zf + 1.3), .42, WHITE, 16, bev=.04); [pallet(m, (xa + .75, .7, zf), (1., .9), .6, GREY)]; return d
@boat('peata')
def peata(m, lay):
    """the great old rowed lighter, today with an awning for parties: tarred, bluff, decked at both ends"""
    h = Hull(15.0, 4.50, (1.20, .86, 1.28), draft=.40, stern=.34, mid=.48, full=2.7, blunt=.72, aft=2.4, chine=.82, flare=.05, rocker=(.40, .46), rake=(.55, .60), th=.06, chine_up=(.35, .45)); zf = .25; sa, sb = .17, .80; h.skin(m, A, strake=B_, strakek=.86, line=.08, ns=seg(30, 10)); w = lambda s: h.half(s) - .34; h.deck(m, sb, 1., OAK, camber=.05, ends='0'); h.deck(m, 0, sa, OAK, camber=.04, ends='1'); h.deck(m, sa, sb, OAK, inner=w, n=seg(16, 6), nc=1, lip=.05); h.well(m, sa, sb, w, zf, DARKW, floor=LARCH, lip=.05); h.rail(m, DARKW, w=.10, up=.07, down=.08, out=.05); h.strip(m, DARKW, z=.30, w=.09, t=.05)
    for s in (.06, .92):
        for sd in (1, -1): y = sd * (h.half(s) - .24); bollard(m, (h.x(s, 1.), y, h.zd(s, y)), .34)
    for sd in (1, -1): m.box((-.4, sd * (w(.5) - .30), zf + .22), (6.6, .46, .44), DARKW, .02); m.pad((-.4, sd * (w(.5) - .30), zf + .48), (6.6, .46, .08), F, .03); [lay.seat(x, sd * (w(.5) - .32), zf + .52, zf, -sd * PI / 2) for x in (-2.8, -1.2, .4, 2.0)]
    m.box((-.4, 0, zf + .72), (4.6, .95, .05), OAK, .012); [m.box((x, 0, zf + .35), (.10, .7, .70), OAK, .01) for x in (-2.2, 1.4)]; z = zf + 2.25; xs = (-4.0, -1.6, .8, 3.2)
    G = [[(lerp(-4.2, 3.4, i / seg(12, 4)), -1.75 + 3.5 * j / seg(10, 4), z + .42 * (1 - (2 * j / seg(10, 4) - 1) ** 2)) for j in range(seg(10, 4) + 1)] for i in range(seg(12, 4) + 1)]; m.sheet(G, E, .02)
    for x in xs:
        for sd in (1, -1): m.tube([(x, sd * (h.half(h.s_of(x)) - .16), h.top(h.s_of(x))), (x, sd * 1.74, z)], .035, OAK, 7)
        if not kit.LOD: m.tube([(x, -1.74 + 3.48 * j / 8, z - .02 + .42 * (1 - (2 * j / 8 - 1) ** 2)) for j in range(9)], .025, OAK, 6)
    q = h.pt(.12, 1., side=1); forcola(m, (q[0], q[1] - .08, q[2] + .15), 0., 1.3); enginebox(m, (h.x(.05, 1.), 0, h.zd(.05, 0)), (.8, .9, .35), DARKW, top=OAK); hub = inboard(m, h, -6.4, .30); lay.prop(hub); g = (h.x(.13, 1.) - .50, .05, h.top(.1) + .84); r = (h.x(.01, 1.), 0, h.top(0) + .15); 
    with m.into('tiller'): m.tube([r, lerp(np.array(r), np.array(g), .5) + v(0, 0, .05), g], [.045, .035, .025], OAK, 7)
    lay.tiller(g, r); lay.helm('stand', (h.x(.13, 1.) - .52, .36, h.zd(.12, .3) + .01)); [lay.board(-.5, sd * h.half(.48), h.top(.48) + .07) for sd in (1, -1)]; return dict(hull=h, lid=(h, sa, sb), grime=.4)
@boat('vaporina')
def vaporina(m, lay):
    h, xa, xb, w, zf, zd, d = work_(m, lay, 9.0, 2.56, (.94, .78, 1.22), helm='none', sa=.30, sb=.78, hw=.14); zt = cab_(m, lay, h, xa + .35, xa + 2.35, .92, zf, 2.1, C, B_); enginebox(m, (h.x(.15, 1.), 0, h.top(.15) - .02), (1.3, 1.1, .42), C, top=GREY, exhaust=True); [lay.stand(x, y, zf) for x, y in ((xa + 3.1, .35), (xa + 3.1, -.35))]; bench(m, (xb - .35, 0, zf + .44), (.44, 1.4), zf, F, C); [lay.seat(xb - .37, y, zf + .44, zf, PI) for y in (-.4, .4)]; return d
@boat('rimorchiatore')
def rimorchiatore(m, lay):
    """a harbour tug: high bow, rubber all round, the towing hook abaft the wheelhouse"""
    h = Hull(12.0, 3.90, (1.12, 1.0, 2.0), draft=.75, stern=.70, mid=.46, full=2.9, blunt=.60, aft=2.4, chine=.86, flare=.05, rocker=(.25, .45), rake=(.20, .50), th=.05, chine_up=(.2, .5), rk=2.2); h.skin(m, A, strake=B_, strakek=.84, line=.12); h.deck(m, 0, 1., ZINC, camber=.05, n=seg(24, 8)); zd = h.top(.4); cb = 0.
    for sd in (1, -1):       # bulwarks
        S = h.st(.0, 1., seg(24, 9)); m.sweep([h.pt(s, 1., side=sd) - v(0, sd * .03 * (h.half(s) > .05), 0) for s in S], [(.03, -.02), (.03, .42), (-.03, .42), (-.03, -.02)], B_, [v(0, sd, 0) if h.half(s) > .05 else v(1, 0, 0) for s in S])
    m.box((h.x(0, 1.) + .03, 0, h.top(0) + .20), (.06, h.half(0) * 2, .44), B_, .01); P = [h.pt(s, 1., side=1) + v(0, .05, -.06) for s in h.st(0, 1, seg(18, 7))] + [h.pt(s, 1., side=-1) + v(0, -.05, -.06) for s in h.st(0, 1, seg(18, 7))[::-1][1:]]; m.tube(P, .13, RUBBER, 8); p = h.pt(1., 1.); m.tube([h.pt(.93, 1., side=1) + v(.06, .05, .20), h.pt(.985, 1., side=1) + v(.14, 0, .2), p + v(.16, 0, .20), h.pt(.985, 1., side=-1) + v(.14, 0, .2), h.pt(.93, 1., side=-1) + v(.06, -.05, .20)], .24, RUBBER, 9)
    x0, x1 = -1.3, 2.9; z = zd; y = 1.18; lo = [(x1, .75, z), (x1 - .35, y, z), (x0, y, z)]; top = [(a - .05, b * .98, z + 1.15) for a, b, c in lo]; port = lambda n: [((i + .3) / n, .42, (i + .7) / n, .76, .10) for i in range(n)]; house(m, lo, top, C, {1: port(4), 'front': [], 'back': [(.35, .012, .65, .95, .05, 'door')]}, CREAM, .04); roof(m, top, B_, .04, .04, .0); zt = cab_(m, lay, h, .15, 2.35, .98, z + 1.18, 2.0, C, B_, rake=.02)
    m.cyl((-.55, 0, z + 1.15), (-.55, 0, z + 2.7), .30, B_, 16, bev=.03); m.cyl((-.55, 0, z + 2.35), (-.55, 0, z + 2.55), .31, BLACK, 16); m.cyl((-2.3, 0, h.zd(.3, 0)), (-2.3, 0, h.zd(.3, 0) + .55), .20, GREY, 12); m.torus((-2.55, 0, h.zd(.3, 0) + .45), .12, .035, ZINC, 'y', 12, 6); mast_(m, .5, zt, 2.2, .045, WHITE)
    for s in (.06, .86):
        for sd in (1, -1): b = sd * (h.half(s) - .38); bollard(m, (h.x(s, 1.), b, h.zd(s, b)), .36, BLACK)
    if not kit.LOD: [m.tube([(x0 + .1, sd * y, z + 1.18), (x0 + .1, sd * y, z + 2.0), (.1, sd * y, z + 2.0)], .018, WHITE, 6) for sd in (1, -1)]; coil(m, (-3.6, .3, h.zd(.2, .3)), .42, 4, .03, ROPE); lifering(m, (1.2, 1.24, z + .75), 'y', .28); lifering(m, (1.2, -1.24, z + .75), 'y', .28); tyres(m, h, (-3.4, -.9, 1.6), z=.62, R=.34)
    hub = inboard(m, h, -4.7, .50, r=.05, blade=(.7, .9)); lay.prop(hub); lay.stand(-3.0, .7, h.zd(.25, .7) + .01); lay.stand(-3.0, -.7, h.zd(.25, .7) + .01); [lay.board(-2.6, sd * h.half(.3), h.top(.3) + .42) for sd in (1, -1)]; return dict(hull=h, grime=.55)
def rescue_(m, lay, L, B, sheer, x0, x1, cabmat, H=2.0, zf=.30):
    """a fast launch with a wheelhouse forward of amidships and a working deck behind"""
    h = Hull(L, B, sheer, draft=.50, kind='vee', stern=.86, mid=.42, full=2.7, blunt=.66, aft=2.2, chine=.82, flare=.05, dead=.30, rocker=(.02, .46), rake=(-.08, .85), th=.045, chine_up=(0., .62), rk=2.1); sa, sb = .07, .40; w = lambda s: h.half(s) - .24; h.skin(m, A, strake=B_, strakek=.84, line=.08, ns=seg(28, 9)); h.deck(m, 0, sa, C, camber=0, n=2, ends='1'); h.deck(m, sb, 1., C, camber=.07, ends='0', n=seg(16, 5)); h.deck(m, sa, sb, C, inner=w, camber=0, nc=1); h.well(m, sa, sb, w, zf, C, floor=GREY); h.rail(m, BLACK, w=.03, up=.02, down=.10, out=.06, n=seg(26, 9)); bowrail(m, h, .50, .985, .55, .10, 6, .014, low=True)
    z = max(h.top(sb) - .04, h.zd(h.s_of(x1 - 1.35), 0) + .015); y = min(h.half(h.s_of(x0)), h.half(h.s_of(x1 - .5))) - .34; zt = z + H; m.slab([(x0 + .02, -y + .03), (x1 - .5, -y + .03), (x1 - .5, y - .03), (x0 + .02, y - .03)], h.top(sb) - .10, z, C, top=GREY); lo = [(x1, y * .62, h.zd(h.s_of(x1), .5) - .05), (x1 - .5, y, h.zd(h.s_of(x1 - .5), y) - .05), (x0, y, h.top(sb) - .05)]; top = [(x1 - .80, y * .58, zt), (x1 - 1.05, y * .92, zt), (x0 + .05, y * .92, zt)]; house(m, lo, top, cabmat, {'front': [(.05, .46, .48, .92, .07), (.52, .46, .95, .92, .07)], 0: [(.10, .46, .90, .92, .06)], 1: [(.06, .46, .46, .92, .07), (.54, .46, .94, .92, .07)], 'back': [(.34, .012, .66, .92, .05, 'door'), (.06, .46, .29, .92, .05), (.71, .46, .94, .92, .05)]}, CREAM, .04); roof(m, top, cabmat, .10, .06, .06, front=.2)
    xd = x1 - 1.35; m.box((xd + .05, 0, z + .74), (.45, y * 1.6, .36), BLACK, .04); m.box((xd + .15, 0, z + .28), (.26, y * 1.4, .56), CREAM, .02); dials(m, (xd - .185, -y * .42, z + .80), .12, 4, .55, .034, True); q = (xd - .32, -y * .42, z + .76); wheel(m, q, .18, .3); l = (xd - .26, -y * .42 - .27, z + .92); m.box((xd - .14, l[1], z + .80), (.26, .14, .10), BLACK, .02); lever(m, l); lay.wheel(q, .18, .3); lay.lever(l); lay.horn((xd - .18, -y * .42 + .28, z + .82)); helmseat(m, (xd - .90, -y * .42, z + .50), z); lay.helm('sit', (xd - .86, -y * .42, z + .50)); helmseat(m, (xd - .90, y * .42, z + .50), z); lay.seat(xd - .86, y * .42, z + .50, z, 0., 'chair')
    hub = inboard(m, h, -L / 2 + .7, .25, r=.028, blade=(.4, .5)); lay.prop(hub); lay.stand(h.x(.28, 1.), .5, zf); lay.stand(h.x(.22, 1.), -.5, zf); [lay.board(h.x(.2, 1.), sd * h.half(.2), h.top(.2)) for sd in (1, -1)]
    if not kit.LOD:
        for sd in (1, -1):
            for s in (.04, .45, .90): p = h.pt(s, 1., ins=.12, side=sd); cleat(m, (p[0], p[1], h.zd(s, p[1]) if s > sb else p[2] - .01), 0, .24)
        r = zt + .11; radar(m, (x0 + .7, 0, r + .10), .32); antenna(m, (x0 + .3, .6, r - .04), 2.2); antenna(m, (x0 + .3, -.6, r - .04), 1.8); horn(m, (x1 - 1.1, .4, r - .03)); mastlight(m, (x0 + .35, 0, r), .9); lifering(m, (x0 - .02, y * .62 * 0 + y * .80, z + 1.45) if False else (x0 - .03, y * .72, z + .45), 'x', .27); anchor(m, (h.x(.93, 1.), 0, h.zd(.93, 0) + .01), 0, 1.3); flag(m, (h.x(.01, 1.), 0, h.top(0)), .9)
    return h, zt, z, zf, w, y, dict(hull=h, lid=(h, sa, sb), grime=.15)
@boat('vigili_fuoco')
def vigili(m, lay):
    h, zt, z, zf, w, y, d = rescue_(m, lay, 12.5, 2.95, (1.05, 1.0, 1.42), -1.2, 2.6, A); [lay.k.remove(q) for q in [q for q in lay.k if q.startswith('stand')]]; lay.stand(-2.15, .45, zf); lay.stand(-2.2, -.45, zf); beaconbar(m, (.6, 0, zt + .11), 1.3); lettering(m, h, 'txt_pompieri', -1.6, .30, .72, 2.6)
    # the monitors, the pump, the hose reels
    for x, zz in ((4.0, h.zd(h.s_of(4.0), 0)), (-4.6, h.zd(.05, 0) if False else zf + .9)):
        m.cyl((x, 0, zz), (x, 0, zz + .55), .10, RED, 12); m.tube([(x, 0, zz + .55), (x + .12, 0, zz + .72), (x + .85, 0, zz + .98)], [.07, .065, .045], CHROME, 9); m.torus((x - .16, 0, zz + .60), .13, .014, BLACK, 'x', 14, 5) if not kit.LOD else None
    m.box((-4.6, 0, zf + .45), (1.0, 1.3, .9), RED, .04); m.box((-3.2, 0, zf + .40), (1.0, 1.0, .8), RED, .04)
    for sd in (1, -1): m.cyl((-3.2, sd * .52, zf + .45), (-3.2, sd * .80, zf + .45), .34, RED, 16); m.torus((-3.2, sd * .66, zf + .45), .30, .055, CREAM, 'y', 18, 6)
    return d
@boat('guardia_costiera')
def costiera(m, lay):
    h, zt, z, zf, w, y, d = rescue_(m, lay, 10.8, 2.80, (.98, .92, 1.36), -1.1, 2.4, WHITE); beaconbar(m, (.5, 0, zt + .11), 1.1); lettering(m, h, 'txt_costiera', -1.2, .28, .66, 2.4)
    for sd in (1, -1):      # the slanting stripe of the bow: two bands
        for k, (c, wd) in enumerate(((RED, .55), (GREEN, .16))):
            x = 2.55 - k * .50; S = [h.s_of(x + dx) for dx in (0, wd * .5, wd)]; m.grid([[h.pt(min(.99, s + q * .030), lerp(.36, .82, q), side=sd) + v(0, sd * .006, 0) for q in (0, .34, .67, 1)] for s in S], c, flip=sd > 0, cr=60)
    m.tube([(-4.4, -1.1, h.top(.1)), (-4.5, -1.0, zf + 2.0), (-4.5, 1.0, zf + 2.0), (-4.4, 1.1, h.top(.1))], .045, WHITE, 8); bench(m, (-4.45, 0, zf + .45), (.5, 1.7), zf); [lay.seat(-4.43, q, zf + .45, zf, 0.) for q in (-.5, .5)]; return d
@boat('yacht_12')
def yacht(m, lay):
    """a small motor yacht with a flying bridge"""
    h, zt, z, zf, w, y, d = rescue_(m, lay, 12.2, 3.75, (1.30, 1.22, 1.75), -2.0, 3.2, C, 1.95, .45); F0 = zt + .08
    # the flying bridge: a coaming, a seat, a second helm behind a little screen, the arch
    P = [(1.5, .55), (1.2, 1.15), (-1.9, 1.25)]; lo = [(x, yy, F0) for x, yy in P]; top = [(x + .05, yy * 1.02, F0 + .50) for x, yy in P]; house(m, lo, top, C, {}, C, .05, back=False); m.tube([v(*p) - v(0, .02, 0) for p in top[::-1]] + [v(p[0], -p[1] + .02, p[2]) for p in top], .045, C, 8); m.slab([(-2.6, -1.35), (1.45, -1.05), (1.45, 1.05), (-2.6, 1.35)], F0 - .06, F0 + .01, C, top=TEAK); bench(m, (-.9, 0, F0 + .42), (.5, 1.9), F0, F, C, back=.36); m.box((.75, -.4, F0 + .45), (.35, .7, .5), C, .04); wheel(m, (.48, -.4, F0 + .66), .16, .4); a = [(1.35, -.9, F0 + .5), (1.5, -.4, F0 + .5), (1.5, .4, F0 + .5), (1.35, .9, F0 + .5)]; pane(m, a, [(p[0] - .16, p[1], p[2] + .28) for p in a], CHROME)
    m.tube([(-1.9, -1.35, F0 + .1), (-2.3, -1.25, F0 + 1.15), (-2.3, 0, F0 + 1.25), (-2.3, 1.25, F0 + 1.15), (-1.9, 1.35, F0 + .1)], .07, C, 9); x = h.x(0, 1.); m.box((x - .45, 0, .38), (.95, 3.0, .09), C, .02, top=TEAK); bench(m, (h.x(.09, 1.) + .1, 0, zf + .44), (.5, 2.2), zf, F, C, back=.4); [lay.seat(h.x(.09, 1.) + .12, q, zf + .44, zf, 0.) for q in (-.7, 0., .7)]; m.pad((4.0, 0, h.zd(h.s_of(4.0), 0) + .04), (1.6, 1.4, .08), F, .03)
    for sd in (1, -1): m.tube([(-3.4, sd * 1.4, h.top(.2)), (-2.5, sd * 1.32, F0 - .04)], .035, C, 7); m.grid([[v(xx, sd * (h.y(h.s_of(xx), .95) + .008), zz) for zz in (.72, .92)] for xx in (.6, 1.6, 2.6)], GLASSD, flip=sd > 0)
    return d
@boat('houseboat_10')
def houseboat(m, lay):
    """the holiday houseboat of the lagoon: a long glazed cabin on a flat hull, the helm forward, a sun deck on the roof"""
    h = Hull(10.4, 3.50, (.95, .92, 1.10), draft=.48, kind='vee', stern=.92, mid=.45, full=3.4, blunt=.52, aft=2.6, chine=.86, dead=.16, rocker=(.02, .40), rake=(0, .45), th=.04, chine_up=(0, .5), rk=2.0); h.skin(m, A, strake=B_, strakek=.86, line=.08); h.deck(m, 0, 1., C, camber=.02, n=seg(22, 7)); h.rail(m, BLACK, w=.02, up=.01, down=.08, out=.05); z = h.top(.4) - .01; zt = z + 2.0; y = 1.40; lo = [(2.9, 1.0, z), (2.5, y, z), (-.4, y, z), (-3.4, y, z)]; top = [(2.25, .98, zt), (2.0, y * .96, zt), (-.4, y * .96, zt), (-3.4, y * .96, zt)]
    house(m, lo, top, C, {'front': [(.05, .42, .48, .92, .06), (.52, .42, .95, .92, .06)], 0: [(.12, .42, .88, .92, .05)], 1: [(.06, .42, .48, .90, .06), (.54, .42, .95, .90, .06)], 2: [(.05, .42, .30, .90, .06), (.36, .42, .61, .90, .06), (.69, .012, .94, .92, .05, 'door')], 'back': [(.12, .42, .46, .90, .06), (.54, .42, .88, .90, .06)]}, CREAM, .04); roof(m, top, C, .16, .06, .05)
    m.box((1.38, 0, z + .76), (.4, 2.3, .32), CREAM, .03); m.box((1.48, 0, z + .30), (.2, 2.2, .60), CREAM, .02, skip='b'); q = (1.04, -.55, z + .78); wheel(m, q, .19, .3, DARKW, 5, .014, BRASS); dials(m, (1.175, -.55, z + .80), .1, 3, .5, .034); l = (1.12, -.84, z + .96); lever(m, l); lay.wheel(q, .19, .3); lay.lever(l); lay.horn((1.17, -.22, z + .8)); helmseat(m, (.48, -.55, z + .50), z); lay.helm('sit', (.52, -.55, z + .50)); bench(m, (-1.3, 1.02, z + .44), (1.8, .5), z, F, OAK); [lay.seat(xx, 1.0, z + .44, z, -PI / 2) for xx in (-1.8, -.9)]; m.box((-1.3, .35, z + .72), (1.2, .6, .04), OAK, .01); m.box((-1.3, .35, z + .35), (.12, .12, .70), OAK, .01); bench(m, (-4.35, 0, z + .42), (.48, 2.0), z, F, C); [lay.seat(-4.37, yy, z + .42, z, 0.) for yy in (-.5, .5)]; hub = inboard(m, h, -4.6, .24); lay.prop(hub); [lay.board(-4.0, sd * h.half(.12), h.top(.12)) for sd in (1, -1)]; bowrail(m, h, .74, .985, .60, .08, 3, .014, low=True); zz = zt + .10; P = [(2.0, 1.3), (-3.4, 1.4)]
    for sd in (1, -1): [m.tube([(x, sd * 1.36, zz - .04), (x, sd * 1.36, zz + .55)], .013, CHROME, 5) for x in (-3.4, -1.8, -.2, 1.4)]; m.tube([(-3.4, sd * 1.36, zz + .55), (1.4, sd * 1.36, zz + .55)], .013, CHROME, 5)
    m.tube([(-3.4, -1.36, zz + .55), (-3.4, 1.36, zz + .55)], .013, CHROME, 5); m.tube([(1.4, -1.36, zz + .55), (1.4, 1.36, zz + .55)], .013, CHROME, 5)
    if not kit.LOD: [m.pad((-1.2 + 1.9 * i, .55 * (1 - 2 * i), zz + .06), (1.8, .62, .10), F, .04) for i in range(2)]; bike(m, (-2.9, -.5, zz + .02)); lifering(m, (-3.44, .0, z + 1.2), 'x', .27); mastlight(m, (1.8, 0, zz), .5)
    return dict(hull=h, grime=.2)
@hi
def bike(m, p):
    x, y, z = p; R = .33; [m.torus((x + dx, y, z + R + .02), R, .018, BLACK, 'y', 18, 5) for dx in (-.52, .52)]; a = v(x - .52, y, z + R + .02); b = v(x + .52, y, z + R + .02); c = v(x - .06, y, z + R - .03); d = v(x - .20, y, z + .82); e = v(x + .36, y, z + .84); [m.tube([p_, q], .016, RED, 5) for p_, q in ((a, c), (a, d), (c, d), (c, e), (d, e), (e, b))]; m.pad(d + v(0, 0, .10), (.24, .13, .06), BLACK, .025); m.tube([e, e + v(0, 0, .12), e + v(.02, -.25, .14)], .013, BLACK, 5); m.tube([e + v(0, 0, .12), e + v(.02, .25, .14)], .013, BLACK, 5)

# ---------------------------------------------------------------- the three that the jobs' own boats look like (the player's are in assets/jobs; these are everybody else's)
@boat('mototopo')
def mototopo(m, lay):
    """the lorry of Venice: fourteen metres of wood, the pilot aft under a little canopy, a crane at the edge of the hold"""
    h, xa, xb, w, zf, zd, d = work_(m, lay, 14.0, 3.60, (1.10, .86, 1.45), wood_=True, sa=.22, sb=.82, floor=LARCH); crane(m, (xa + .55, .75), zf, 3.4, 1.7, .25, YELLOW, .45)
    pallet(m, (xa + 2.1, -.62, zf), (1.2, .8), .95, col(.62, .72, .80, .5)); pallet(m, (xa + 3.5, -.60, zf), (1.2, .8), .80, col(.55, .40, .16, .3)); stack(m, xa + 4.6, xb - 2.0, w(.6) - .45, zf, 21, 'parcel', .8)
    if not kit.LOD:
        for i in range(4): m.rev([(0, 0), (.12, 0), (.13, .02), (.13, .50), (.08, .62), (.06, .70), (0, .70)], col(.10, .25, .60, .5), 12, (xb - 1.6 + .30 * i, -w(.7) + .42, zf), cr=40)
        m.box((xa + 2.8, .95, zf + .10), (2.4, .24, .18), LARCH, .01); m.box((xa + 2.8, .70, zf + .09), (2.4, .20, .16), LARCH, .01)
    return d
@boat('trasporti')
def trasporti(m, lay):
    """a haulier's steel barge, its wheelhouse aft, the hold full"""
    h, xa, xb, w, zf, zd, d = work_(m, lay, 13.5, 3.30, (1.02, .84, 1.42), helm='house', sa=.27, sb=.81); crane(m, (xa + .50, -.62), zf, 3.2, 1.8, .1, YELLOW, .35)
    for k, (x, y, H, c) in enumerate(((1.7, .55, 1.0, CREAM), (1.7, -.55, .7, col(.10, .26, .50, .3)), (3.0, .55, .8, col(.45, .10, .07, .3)), (3.0, -.55, 1.1, col(.52, .40, .26, .2)), (4.3, .50, .7, col(.52, .40, .26, .2)), (4.3, -.50, .9, CREAM))): pallet(m, (xa + x, y, zf), (1.15, .95), H, c)
    stack(m, xa + 5.1, xb - .7, w(.72) - .35, zf, 33, 'crate', .65); return d
@boat('idroambulanza')
def idroambulanza(m, lay):
    """the water ambulance: a planing hull, the pilot forward, the sick bay behind him with its side windows and two leaves to the stern"""
    h, zt, z, zf, w, y, d = rescue_(m, lay, 9.8, 2.60, (.84, .82, 1.20), -1.9, 2.35, A, 1.92, .26); beaconbar(m, (.75, 0, zt + .11), 1.0); lettering(m, h, 'txt_ambulanza', -.6, .26, .58, 2.3)
    if not kit.LOD:
        for sd in (1, -1):
            a = (-1.35, sd * (y * .985 + .004)); sign(m, (-.55 if sd > 0 else -1.55, sd * (y + .008), z + .34), (-1.55 if sd > 0 else -.55, sd * (y + .008), z + .34), (-1.55 if sd > 0 else -.55, sd * (y - .004), z + .60), (-.55 if sd > 0 else -1.55, sd * (y - .004), z + .60), 'txt_118')
            for q in (-1.7, .25): m.rev([(0, 0), (.055, 0), (.06, .02), (.05, .07), (0, .09)], col(.02, .10, .75, .8), 10, (q, sd * (y - .25), zt + .06), cr=45)
        # inside: the stretcher on its rails, the cupboard, the oxygen
        m.box((-.75, .22, z + .42), (1.85, .52, .08), CHROME, .02); m.pad((-.75, .22, z + .52), (1.82, .50, .10), ORANGE, .04); m.pad((-.05, .22, z + .60), (.34, .42, .10), WHITE, .04); [m.cyl((x, yy, z), (x, yy, z + .40), .018, CHROME, 6) for x in (-1.5, 0.) for yy in (.02, .42)]
        m.box((-.7, y - .30, z + 1.50), (1.6, .22, .30), WHITE, .02); m.box((-.2, -y + .22, z + .24), (.9, .36, .46), WHITE, .03); [m.cyl((-1.55 + .16 * i, -y + .16, z), (-1.55 + .16 * i, -y + .16, z + .62), .06, GREEN, 10, bev=.02) for i in range(2)]
    m.pad((-1.05, -y + .30, z + .46), (.44, .40, .07), F, .02); m.box((-1.05, -y + .14, z + .42), (.40, .06, .30), CHROME, .01); lay.seat(-1.05, -y + .34, z + .50, z, PI / 2)      # the attendant's folding seat
    return d
