"""Offline geometry regression checks. Run from the repository root with numpy."""
from pathlib import Path
import struct
import zlib
import numpy as np

assets=Path('app/src/main/assets/rail')


def paths(name,count):
    with (assets/name).open('rb') as f:
        for i in range(count):
            n,=struct.unpack('>i',f.read(4))
            assert 2<=n<=4096
            pts=np.fromfile(f,'>f',3*n).reshape(n,3)
            assert np.isfinite(pts).all() and pts[:,2].min()>2 and pts[:,2].max()<9
            s=np.r_[0,np.cumsum(np.linalg.norm(np.diff(pts[:,:2],axis=0),axis=1))]
            assert np.diff(s).min()>.05 and 3700<s[-1]<4500
            yield pts,s
        assert not f.read(1)


def clearance(pts,s,length,width,pitch,half):
    # Separating-axis test on neighbouring bodies in RailScene.pose's frame.
    def point(u):
        return np.array([np.interp(u,s,col) for col in pts[:,:2].T]).T
    def pose(u):
        l=point(u-half)
        r=point(u+half)
        d=(r-l)/np.linalg.norm(r-l,axis=1)[:,None]
        return (r+l)/2,d,d[:,::-1]*[1,-1]
    u=np.arange(half+1,s[-1]-pitch-half,.25)
    x,a,c=pose(u)
    y,d,e=pose(u+pitch)
    def dot(v,w):
        return abs((v*w).sum(axis=1))
    gap=np.maximum.reduce([dot(y-x,n)-length*(dot(a,n)+dot(d,n))-width*(dot(c,n)+dot(e,n))
                           for n in (a,d,c,e)])
    assert gap.min()>.05, (u[gap.argmin()],gap.min())
    return float(gap.min())


if __name__=='__main__':
    rock=(10.45,1.46,21.8,8)
    pop=(10.15,1.54,21.18,8)
    express=(12.05,1.54,25.15,8)
    rail=list(paths('paths.bin',7))
    for i,body in enumerate((rock,express,express,pop,pop,rock)):
        print('rail',i,round(clearance(*rail[i],*body),3))
    for i,lane in enumerate(paths('lanes.bin',4)):
        if not i%2:
            print('tram',i,round(clearance(*lane,3.15,1.14,6.54,1.92),3))
    ranges=np.fromfile(assets/'traffic.bin','>i').reshape(15,8,2)
    for name,start,end,parts in [('traffic_far',0,15,[0]),('trains',0,6,range(1,8)),('traffic',6,15,range(1,8))]:
        data=zlib.decompress((assets/(name+'.mesh')).read_bytes())
        count,=struct.unpack_from('>i',data)
        assert len(data)==4+48*count and np.isfinite(np.frombuffer(data,'>f',offset=4)).all()
        cursor=0
        for i in range(start,end):
            for j in parts:
                first,n=ranges[i,j]
                assert first==cursor and n%3==0 and n>=0
                if j in (0,1,2,5): assert n>0
                cursor+=n
        assert cursor==count
        print(name,count//3,'triangles')
