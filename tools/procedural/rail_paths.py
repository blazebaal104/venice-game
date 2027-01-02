"""Generate distance-parameterized paths from west_hero geometry."""
from pathlib import Path
import math
import struct


def export(assets, road, rail, join, approach, grade, rail_z, road_z, platform):
    from west_hero import offset, subline, plen, at_s
    out=Path(assets)/'rail'
    out.mkdir(exist_ok=True)
    with (out/'paths.bin').open('wb') as f:
        def path(parts):
            pts=[]
            for line,height in parts:
                s=0
                for i,(x,y) in enumerate(line):
                    if i: s+=math.dist(line[i-1],line[i])
                    if not pts or math.dist(pts[-1][:2],(x,y))>.2:
                        pts.append((x,y,height(s)))
            f.write(struct.pack('>i',len(pts)))
            for p in pts: f.write(struct.pack('>fff',*p))
        route=subline(rail,join,plen(road))
        for off in (-22.1,3.3,20,37.7,-55.1,-80):
            d=2.7 if off>0 else -2.7
            a=offset(approach,d)
            path([(platform(off)[::-1],lambda u:2.25),
                  (a[::-1],lambda u:grade(plen(approach)*(1-u/plen(a)))+.21),
                  (offset(route,-d),lambda u:rail_z(join+u)+.21)])
        # Sample the arched road ramp, including every corner of the guide.
        stations=set(range(0,math.ceil(plen(road)),4))
        stations.update(plen(road[:i]) for i in range(2,len(road)+1))
        path([([at_s(road,u)[0] for u in sorted(stations)],road_z)])
    lanes(out,road,road_z)


def lanes(out,road,road_z):
    # Offset once in the deck frame. Recompute lengths separately so an
    # articulated tram uses the distance along its guide even at the split.
    from west_hero import plen, offset, resample
    base=resample(road,12)
    with (out/'lanes.bin').open('wb') as f:
        for lane in (6.8,2.6,-6.8,-2.6):
            controls=offset(base,lane)
            samples=[]
            for j,(a,b) in enumerate(zip(controls,controls[1:])):
                for k in range(4):
                    # Quadratic interpolation about the control point, C1 at midpoints.
                    t=k/4
                    prev=controls[max(0,j-1)]
                    q=tuple(.5*((1-t)**2*prev[i]+(1+2*t-2*t*t)*a[i]+t*t*b[i]) for i in range(2))
                    samples.append((*q,road_z(max(0,(j+t-.5)*12))))
            samples.append((*controls[-1],road_z(plen(road))))
            f.write(struct.pack('>i',len(samples)))
            for p in samples: f.write(struct.pack('>fff',*p))
