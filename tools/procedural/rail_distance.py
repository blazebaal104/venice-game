"""After levels.py, build silhouettes without rail fittings or wire geometry."""
import math
from pathlib import Path
import struct
import zlib
import numpy as np
from west_hero import (W, LM, RAIL_JOIN, CHUNKS, ROAD, RAIL, ROAD_L,
                       rail_z, bridge_z, subline, frames)


def bridge(name, origin, lo, hi):
    w=W(name+'_lod3',origin,True)
    # A single section for both track pairs, another for roadway and cycleway.
    for path,start,lateral,half,height in [(RAIL,max(RAIL_JOIN,lo),-5.75,11.5,rail_z),
                                          (ROAD,lo,2.4,12.4,bridge_z)]:
        line=subline(path,start,min(ROAD_L,hi))
        prev=None
        for i,(p,t,n) in enumerate(frames(line)):
            x,y=p[0]+lateral*n[0],p[1]+lateral*n[1]
            z=height(start)
            section=[(x+n[0]*d,y+n[1]*d,z+h) for d,h in
                     [(-half,.55),(half,.55),(half,-1.62),(-half,-1.62)]]
            if prev:
                w.concrete()
                for j in range(4):
                    w.quad(prev[j-1],section[j-1],section[j],prev[j])
            prev=section
            if p!=line[-1]:
                start+=math.dist(p,line[i+1])
    for row in (Path(LM)/'west_blocks.txt').read_text().splitlines():
        if not row or row[0]=='#': continue
        x,y,a,s,d,h=map(float,row.split())
        if d<5 or h<1.6: continue
        # The same piers as the collision file, owned by nearest chunk.
        if min(CHUNKS,key=lambda c:math.dist(c[1],(x,y)))[0]!=name: continue
        if min(math.dist(p,(x,y)) for p in ROAD+RAIL)>55: continue
        w.col(*((.29,.135,.09) if d==8.2 else (.29,.28,.25)))
        w.box(x,y,h*.5,s,d,h*.5+.7,math.radians(a))
    w.m.write(str(Path(LM)/(w.name+'.mesh')))
    print(w.name,len(w.m.v)//3)


if __name__=='__main__':
    for chunk in CHUNKS:
        bridge(*chunk)
        desc=Path(LM)/(chunk[0]+'.lods')
        old=desc.read_text().split()
        assert old[:2]==['levels','110'] and len(old)>=3
        desc.write_text(' '.join(old[:3])+' 1450\n')
    # Remove sub-pixel fittings from the yard at 700 m. Preserve the canopies.
    base=Path(LM)/'west_rail_throat_lod.mesh'
    v=np.frombuffer(zlib.decompress(base.read_bytes())[4:],'>f').reshape(-1,3,12)
    p=v[:,:,:3]
    side=np.linalg.norm(p-np.roll(p,1,1),axis=2).max(1)
    area2=np.linalg.norm(np.cross(p[:,1]-p[:,0],p[:,2]-p[:,0]),axis=1)
    out=v[area2>.53*side]
    base.with_name('west_rail_throat_lod2.mesh').write_bytes(zlib.compress(struct.pack('>i',len(out)*3)+out.tobytes(),9))
    base.with_name('west_rail_throat.lods').write_text('levels 110 700\n')
