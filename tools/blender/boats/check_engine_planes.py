"""Regression check for the exposed workshop modules' axis-aligned coplanar faces.

Run with Python 3 (no dependencies): python check_engine_planes.py <mesh-dir>.
Different material triangles with positive overlapping area on the same plane
can alternate in the depth buffer as the engine moves. Touching edges are fine.
The stock and upgraded modules are mutually exclusive, so test each combination.
"""
import collections
import itertools
import math
import pathlib
import struct
import sys
import zlib

def cross(a, b):
    return a[0]*b[1] - a[1]*b[0]

def sub(a, b):
    return (a[0]-b[0], a[1]-b[1])

def area(p):
    return abs(sum(cross(a,b) for a,b in zip(p,p[1:]+p[:1]))) * .5

def overlap(p,q):
    if cross(sub(q[1],q[0]),sub(q[2],q[0])) < 0:
        q=q[::-1]
    result=list(p)
    for a,b in zip(q,q[1:]+q[:1]):
        if not result: return 0.
        nxt=[]
        for s,e in zip(result,result[1:]+result[:1]):
            x=cross(sub(b,a),sub(s,a))
            y=cross(sub(b,a),sub(e,a))
            if (x>=0)!=(y>=0):
                k=x/(x-y)
                nxt.append(tuple(s[i]+(e[i]-s[i])*k for i in range(2)))
            if y>=0: nxt.append(e)
        result=nxt
    return area(result)

def planes(path):
    data=zlib.decompress(path.read_bytes())
    count=struct.unpack_from('>i',data)[0]
    assert count>0 and count%3==0 and len(data)==4+48*count, path
    verts=list(struct.iter_unpack('>12f',data[4:]))
    assert all(math.isfinite(x) for v in verts for x in v),path
    group=collections.defaultdict(list)
    for i in range(0,count,3):
        t=verts[i:i+3]
        spans=[max(v[k] for v in t)-min(v[k] for v in t) for k in range(3)]
        axis=min(range(3),key=spans.__getitem__)
        if spans[axis]>2e-6: continue
        p=[tuple(v[k] for k in range(3) if k!=axis) for v in t]
        if area(p)<1e-10: continue
        lo=tuple(min(v[k] for v in p) for k in range(2))
        hi=tuple(max(v[k] for v in p) for k in range(2))
        material=tuple(round(x,3) for x in t[0][8:])
        group[(axis,round(t[0][axis],5))].append((path.stem,material,p,lo,hi))
    return group

def check(groups):
    combined=collections.defaultdict(list)
    for g in groups:
        for key,items in g.items():combined[key].extend(items)
    for plane,items in combined.items():
        for (name,m,p,lo,hi),(name2,m2,q,lo2,hi2) in itertools.combinations(items,2):
            if m==m2 or any(min(hi[k],hi2[k])-max(lo[k],lo2[k])<1e-6 for k in range(2)):
                continue
            if overlap(p,q)>1e-8:
                raise AssertionError(f'Coplanar material overlap: {name}, {name2}, plane={plane}')

if __name__=='__main__':
    root=pathlib.Path(sys.argv[1])
    common=[planes(root/(n+'.mesh')) for n in ('engine_base','engine_powerhead','engine_jack')]
    ecu=[planes(root/('engine_ecu_'+n+'.mesh')) for n in ('stock','sport')]
    exhaust=[planes(root/('engine_exhaust_'+n+'.mesh')) for n in ('stock','sport')]
    for e,x in itertools.product(ecu,exhaust):
        check(common+[e,x])
    print('All four workshop component combinations: no overlapping axis-aligned different-material faces.')
