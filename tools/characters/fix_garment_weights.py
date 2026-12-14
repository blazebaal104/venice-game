"""Repair cross-region skin weights in baked wardrobe .chr files.

The Fab bake's region transfer put leg weights on top garments: hems below the
pelvis and long cuffs near the thighs took thigh weights, so in pose the hem
followed the legs (torso/legs separation) and cuffs stretched into wings.
A top must never be weighted to a leg: sleeve verts (|x| > 0.24) go to that
side's lowerarm, hem verts to the pelvis.

usage: python3 -I fix_garment_weights.py [wardrobe_dir]
"""
import sys, os, glob
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from chr_preview import read
from chr_writer import write, KIND

REV = {v: k for k, v in KIND.items()}
LEG = ('thigh', 'calf', 'foot', 'ball')


def fix(path):
    d = read(path)
    names = [j[0] for j in d['joints']]
    changed = 0
    parts = []
    for p in d['parts']:
        v = p['v']
        jnt = v['j'].astype(int).copy()
        wgt = v['w'].astype(np.float64) / 255.0
        if p['kind'] == KIND['top']:
            for k in range(4):
                for vi in range(len(v)):
                    jn = names[jnt[vi, k]]
                    if any(t in jn for t in LEG) and wgt[vi, k] > 0:
                        side = 'l' if v['p'][vi, 0] >= 0 else 'r'
                        jnt[vi, k] = names.index('lowerarm_' + side) if abs(v['p'][vi, 0]) > 0.24 \
                            else names.index('pelvis')
                        changed += 1
            # merge duplicate joints per vertex, keep top 4
            dense = np.zeros((len(v), len(names)))
            for k in range(4):
                np.add.at(dense, (np.arange(len(v)), jnt[:, k]), wgt[:, k])
            top = np.argsort(-dense, axis=1)[:, :4]
            tw = np.take_along_axis(dense, top, 1)
            tw /= np.maximum(tw.sum(1, keepdims=True), 1e-8)
            jnt, wgt = top, tw
        parts.append(dict(kind=REV[p['kind']], flags=p['flags'], tex=p['tex'], tex2=p['tex2'],
                          params=p['params'], pos=v['p'].astype(np.float64),
                          nrm=v['n'][:, :3].astype(np.float64) / 127.0,
                          bulk=v['n'][:, 3].astype(np.float64) / 127.0,
                          uv=v['uv'], joints=jnt, weights=wgt, idx=p['idx']))
    if changed:
        joints = [dict(name=n, parent=par, rest=m) for n, par, m in d['joints']]
        write(path, joints, parts, [], [])
    return changed


if __name__ == '__main__':
    wdir = sys.argv[1] if len(sys.argv) > 1 else os.path.join(
        os.path.dirname(os.path.abspath(__file__)), '..', '..',
        'app', 'src', 'main', 'assets', 'characters', 'wardrobe')
    total = 0
    for f in sorted(glob.glob(os.path.join(wdir, '*.chr'))):
        n = fix(f)
        if n:
            print(os.path.basename(f), n, 'weights remapped')
            total += n
    print(total, 'total')
