"""The parts every boat shares: outboards with their propellers, fenders, mooring lines.  python3 tools/boats/parts.py"""
import os, struct, subprocess, sys, zlib
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import kit; from kit import *; from fit import *; from make import OUT
HP = [2.5, 4, 6, 9.9, 15, 20, 25, 40, 60, 90, 115, 150, 200]; COWL = {'black': col(.035, .035, .04, .75), 'grey': col(.36, .38, .41, .72), 'white': col(.80, .81, .81, .75)}
CELLS = os.path.join(HERE, 'cells.txt')      # where the decals hold the power of each motor (from tools/procedural/boats.py)
def cells(): return {l.split()[0]: tuple(float(x) for x in l.split()[1:]) for l in open(CELLS)}
if __name__ == '__main__':
    C_ = cells(); n = 0; kit.LOD = 0
    for hp in HP:
        for c, m_ in COWL.items():
            m = Made(); hub = outboard(m, hp, m_, label=C_['ob_%g_%s' % (hp, c)]); n += save('%s/ob_%g_%s.mesh' % (OUT, hp, c), m.verts('hull', m.soup(['hull']), rays=32))
        save('%s/prop_ob_%g.mesh' % (OUT, hp), m.verts('prop', rays=24)); print(hp, len(m.t['hull']), 'hub %.3f %.3f' % (hub[0], hub[2]))
    for k, c in (('w', WHITE), ('b', BLUE)):
        m = Made(); m.rev([(.0, -.36), (.03, -.36), (.05, -.33), (.095, -.29), (.10, -.10), (.055, -.055), (.03, -.02), (.03, .01), (0, .01)], lambda j: c if 1 < j < 5 else BLACK, 12, cr=50); m.tube([(0, 0, 0), (0, -.03, .16), (0, -.08, .30)], .006, ROPEW, 4); save('%s/fender_%s.mesh' % (OUT, k), m.verts('hull', rays=16))
    for ln in (.8, 1.2, 1.6):
        for rs in (.3, .55, .8, 1.05):
            m = Made(); P = [(.15 * math.sin(i / 10 * PI), ln * i / 10, rs * i / 10 - .22 * math.sin(i / 10 * PI)) for i in range(11)]; m.tube(P, .012, ROPE, 5); m.tube([(-.07, .0, .03), (.05, .02, .05), (.06, -.02, .03), (-.05, -.02, .05), (0, 0, .06)], .012, ROPE, 5); save('%s/line_%g_%g.mesh' % (OUT, ln, rs), m.verts('hull', rays=8))
    import signs
    for i in range(len(signs.NAMES)):
        m = Made(); m.box((0, 0, 0), (.60, .014, .15), MAHO, .004); sign(m, (.285, .009, -.065), (-.285, .009, -.065), (-.285, .009, .065), (.285, .009, .065), 'name_%d' % i); save('%s/name_%d.mesh' % (OUT, i), m.verts('hull', rays=8))
