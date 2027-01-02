import xml.etree.ElementTree as ET,math,sys,collections as C
from pathlib import Path
import numpy as np
from shapely.geometry import Polygon,LineString,Point
def parse(fs,root):
 d={}
 for f in fs:
  for e in ET.parse(str(root)+"/"+f+'.osm').getroot():
   if 'id' in e.attrib:d[e.tag,int(e.get('id'))]=e
 tags=lambda e:{t.get("k"):t.get("v") for t in e.findall("tag")}
 P=lambda e:((float(e.get('lon'))-12.33901)*78249.338217,(float(e.get('lat'))-45.43397)*111140.25963)
 n={k:P(e) for (ty,k),e in d.items() if ty=='node'}
 w={k:([n[int(j.get('ref'))] for j in e.findall('nd')],tags(e)) for (ty,k),e in d.items() if ty=='way'}
 return d,n,w,tags

import struct,zlib,random
import shapely as sh
from shapely.ops import polygonize,unary_union
from shapely.geometry import box
from shapely.geometry.polygon import orient
import mapbox_earcut as ear
assets=Path('app/src/main/assets')
def parts(g,kind='Polygon'):
 if not g.is_empty:
  if g.geom_type==kind: yield g
  elif hasattr(g,'geoms'):
   for x in g.geoms:yield from parts(x,kind)

def terraces(a,k,t):
 # A single OSM outline often covers a whole terrace. Cut perpendicular
 # to its frontage, preserving the union and the actual street boundary.
 if not (5750<a.centroid.x<6500 and 5390<a.centroid.y<6020 and a.area>115 and
         'name' not in t and t['building'] in ('yes','residential','terrace','house')):
  yield a,k
  return
 from shapely.affinity import rotate
 q=np.array(a.minimum_rotated_rectangle.exterior.coords)
 u=max(np.diff(q,axis=0),key=np.linalg.norm)
 angle=math.degrees(math.atan2(u[1],u[0]))
 origin=a.centroid
 b=rotate(a,-angle,origin)
 x,y,X,Y=b.bounds
 count=max(1,round((X-x)/7.65))
 cuts=np.linspace(x-1e-4,X+1e-4,count+1)
 pieces=[v for lo,hi in zip(cuts,cuts[1:]) for v in parts(b.intersection(box(lo,y-1,hi,Y+1)))]
 large=[v for v in pieces if v.area>=28]
 for v in sorted((v for v in pieces if v.area<28),key=lambda p:-p.area):
  if not large:large.append(v);continue
  j=max(range(len(large)),key=lambda i:v.intersection(large[i]).length)
  a1=v.union(large[j])
  if a1.geom_type=='Polygon':large[j]=a1
  else:large.append(v)
 for i,v in enumerate(large):
  if v.area>4:yield orient(rotate(v,angle,origin).simplify(.045)),k+i*1000000007

def make(root):
 d,n,w,tags=parse('btm',root)
 def area(k):return Polygon(w[k][0]).buffer(0)
 def relation(k):
  return unary_union(list(polygonize(LineString(w[int(m.get('ref'))][0]) for m in d['relation',k].findall('member') if m.get('role')=='outer')))
 base=unary_union([relation(19474065),relation(19474680),area(57402446),area(57403010)])
 water=unary_union([area(k) for k,(p,t) in w.items() if p[0]==p[-1] and t.get('natural')=='water' and k!=1563057420])
 # Keep the mouths continuous even where the OSM water polygons stop at a bridge.
 lines=[LineString(p) for k,(p,t) in w.items() if t.get('waterway')=='canal' and not t.get('tunnel') and not t.get('intermittent')=='yes']
 # The mapped Torcello field drains and the narrow tidal bend east of the island.
 drains=[LineString(w[k][0]).buffer(2.4) for k in (491756963,491756964)]
 bend=LineString([(6701,6942),(6722,6955)]).buffer(3.35)
 land=base.difference(unary_union(drains+[bend])).difference(water).difference(unary_union([l.buffer(2.85) for l in lines]))
 land=unary_union([a for a in parts(land.buffer(-.85).buffer(.85)) if a.area>65]).simplify(.32)
 sh.prepare(land)
 green=unary_union([area(k) for k,(p,t) in w.items() if p[0]==p[-1] and (t.get('natural') in ('wetland','wood','scrub') or t.get('landuse') in ('meadow','farmland','vineyard','grass') or t.get('leisure') in ('garden','park'))])
 sh.prepare(green)
 homes=[]
 for k,(p,t) in sorted(w.items()):
  if not t.get('building') or t['building'] in ('roof','ruins') or p[0]!=p[-1]:continue
  if k in (176657474,176657615,132937433,175718783,176657543,176654997,176655086,1563057420):continue
  for a in parts(area(k).simplify(.18)):
   if a.area<7 or not land.contains(a.representative_point()):continue
   if not land.contains(a):
    a=max(parts(a.intersection(land)),key=lambda g:g.area)
   if a.area<7:continue
   a=orient(a)
   floors=int(t.get('building:levels','0').split(';')[0]) if t.get('building:levels','').isdigit() else 0
   h=3.25 if a.area<30 or t['building'] in ('hut','shed') else 3.04*(floors or (3 if k%4==0 else 2))+.28+(k%17)*.041
   for unit,uid in terraces(a,k,t):
    homes.append((unit,h if uid==k else 6.35+(uid%9)*.081+(2.67 if uid%5==0 else 0),uid))
 return land,green,homes,w,lines

def encode(root):
 land,green,homes,w,lines=make(root)
 path=assets/'venice.map'
 raw=path.read_bytes()
 _,_,_,_,ox,oy,nx,ny,ts,count=struct.unpack_from('>iiddffiiii',raw)
 assert nx==45 and ts==256 and ny in (50,64)
 directory=[struct.unpack_from('>4i',raw,48+16*i) for i in range(count)]
 start=48+count*16
 tiles={(x,y):raw[start+o:start+o+n] for x,y,o,n in directory if y<50}
 print('land',int(land.area),'buildings',len(homes))
 edges=unary_union([orient(a).boundary for a in parts(land)])
 points=[]
 d,n,_,tags=parse('btm',root)
 kinds={'bench':1,'water_well':2,'dolphin':3,'tree':4,'street_lamp':5,'flagpole':7,'waste_basket':8,'drinking_water':9}
 occupied=unary_union([poly for poly,h,k in homes]).buffer(.7)
 sh.prepare(occupied)
 for oid,(x,y) in sorted(n.items()):
  t=tags(d['node',oid])
  kind=next((kinds[t[key]] for key in ('amenity','natural','man_made','highway') if t.get(key) in kinds),None)
  if not kind:continue
  pt=Point(x,y)
  if kind==3:
   # Only channel-side clusters well away from stop gangways and the channel axis.
   if not 6<land.distance(pt)<22 or any(l.distance(pt)<10 for l in lines):continue
   if any(pt.distance(Point(a,b))<32 for a,b in [(6035,5947),(5519,6019),(5730,6792)]):continue
  elif not land.contains(pt.buffer(.61)) or occupied.contains(pt):continue
  points.append((kind,x,y,float(t['direction']) if t.get('direction','').isdigit() else -1))
 # Paved walk along the canal and its continuation to the cathedral.
 walks=unary_union([LineString(w[k][0]).buffer(1.82) for k in (175718787,175718785,175721710)])
 green=green.difference(walks)
 sh.prepare(green)
 for k in (175718787,175718785):
  edge=LineString(w[k][0])
  for s in np.arange(10,edge.length,34):
   a=edge.interpolate(s);b=edge.interpolate(s+1)
   pt=Point(a.x-1.6*(b.y-a.y),a.y+1.6*(b.x-a.x))
   if land.contains(pt.buffer(.62)) and not occupied.contains(pt):
    points.append((5,pt.x,pt.y,-1))
 # Farm hedgerows. Sample only mapped green land away from the canal pavement.
 for k,(p,t) in sorted(w.items()):
  if t.get('landuse') not in ('vineyard','farmland','meadow') or p[0]!=p[-1]:continue
  edge=LineString(p)
  for s in np.arange(12,edge.length,24):
   pt=edge.interpolate(s)
   if 4900<pt.x<6700 and 5250<pt.y<7520 and land.contains(pt.buffer(3)) and green.contains(pt) and not occupied.contains(pt):
    points.append((4,pt.x,pt.y,-1))
 for c in parts(edges,'LineString'):
  for u in np.arange(19,c.length,46):
   a=c.interpolate(u);b=c.interpolate(u+1)
   pt=Point(a.x-1.6*(b.y-a.y),a.y+1.6*(b.x-a.x))
   if land.contains(pt.buffer(.52)) and all(g.distance(pt)>1.24 for g,h,k in homes if abs(g.bounds[0]-pt.x)<160):
    points.append((4 if green.contains(pt) else 5,pt.x,pt.y,math.atan2(b.y-a.y,b.x-a.x)))
 for ty in range(50,64):
  for tx in range(33,nx):
   x=ox+tx*ts;y=oy+ty*ts
   sq=box(x,y,x+ts,y+ts)
   if not land.intersects(sq) and not any(x<=a<x+ts and y<=b<y+ts for _,a,b,r in points):continue
   grid=np.arange(258)-.5
   hard=np.zeros((258,258),dtype='u1')
   for dx in (-.25,.25):
    for dy in (-.25,.25):hard+=sh.contains_xy(land,x+grid+dx,y+grid[:,None]+dy)
   cls=np.where(hard,1+sh.contains_xy(green,x+grid,y+grid[:,None]),0).astype('u1')
   data=bytearray(struct.pack('>i',258)+np.rint(hard*63.75).astype('u1').tobytes()+bytes(258**2)+cls.tobytes())
   def put(fmt,*v):data.extend(struct.pack('>'+fmt,*v))
   walls=[a for a in parts(edges.intersection(sq),'LineString') if a.length>.001]
   # Keep the turning basins clear. Short lengths of quay cannot host a berth.
   from shapely.ops import substring
   reserve=unary_union([Point(*p).buffer(23) for p in [(5829,5768),(5181,6067),(5979,5722),(6332,7093),(6195,5932),(6696,6937)]])
   trimmed=[]
   for wall in walls:
    if not wall.intersects(reserve):trimmed.append(wall);continue
    trimmed.extend(parts(wall.difference(reserve),'LineString'))
    for c in parts(wall.intersection(reserve),'LineString'):
     trimmed.extend(substring(c,s,min(c.length,s+3.75)) for s in np.arange(0,c.length,3.75))
   walls=trimmed
   put('i',len(walls))
   for wall in walls:
    put('i',len(wall.coords))
    data.extend((np.array(wall.coords)-[x,y]).astype('>f').tobytes())
   inside=lambda a,b:x<=a<x+ts and y<=b<y+ts
   hs=[(a,h,k) for a,h,k in homes if inside(a.centroid.x,a.centroid.y)]
   put('i',len(hs))
   for a,h,k in hs:
    rings=[np.array(r.coords)[:-1]-[x,y] for r in [a.exterior,*a.interiors]]
    xy=np.concatenate(rings);sizes=list(map(len,rings))
    tri=ear.triangulate_float64(xy,np.cumsum(sizes,dtype='uint32'))
    assert len(tri)>0
    put('bfih',0,h,(k*2654435761)&0x7fffffff,len(sizes))
    for n in sizes:put('h',n)
    data.extend(xy.astype('>f').tobytes());put('i',len(tri));data.extend(tri.astype('>i2').tobytes())
   ps=[p for p in points if inside(*p[1:3])]
   put('i',len(ps))
   for id,u,v,r in ps:put('bfffh',id,u-x,v-y,r,0)
   put('iii',0,0,0)
   tiles[tx,ty]=zlib.compress(data,9)
 prefix=bytearray(raw[:36]+struct.pack('>iii',64,ts,len(tiles)))
 payload=bytearray()
 for (x,y),b in tiles.items():
  prefix.extend(struct.pack('>4i',x,y,len(payload),len(b)))
  payload.extend(b)
 print(len(tiles),len(payload),len(points),'quay features')
 path.write_bytes(prefix+payload)

if __name__=='__main__':encode(Path(sys.argv[1]))
