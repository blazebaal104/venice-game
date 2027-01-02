"""Bake pedestrians and waterbus access on mapped public paths."""
from north import *
land,green,homes,w,lines=make(sys.argv[1])
houses=unary_union([a for a,h,k in homes])
safe=land.buffer(-1.5).difference(houses.buffer(.85))
sh.prepare(safe)
rng=random.Random(826)
paths=[]
for p,t in w.values():
 if t.get('highway') in ('footway','pedestrian','path','residential') and not t.get('bridge'):
  for l in parts(LineString(p).intersection(safe),'LineString'):
   if 16<l.length<145:paths.append(l.simplify(.15))
def hidden(p):
 return not any(land.distance(Point(p.x+math.cos(a)*d,p.y+math.sin(a)*d))>8 and not houses.intersects(LineString([p,(p.x+math.cos(a)*d,p.y+math.sin(a)*d)])) for a in np.arange(0,6.29,.157) for d in (25,45,70))
sh.prepare(houses)
ways=[];runs=[]
expanded=safe.buffer(.21)
sh.prepare(expanded)
for l in sorted(paths,key=lambda l:-l.length):
 if not expanded.contains(l) or any(l.distance(o)<.75 for o in ways):continue
 if not all(hidden(Point(c)) for c in (l.coords[0],l.coords[-1])):continue
 if not all(4740<x<6790 and 5200<y<7650 for x,y in l.coords):continue
 t=rng.randrange(60000)
 for i in range(4 if l.centroid.y<6300 else 2):
  runs.append((len(ways),0,(t+i*15000)%60000,rng.randint(148,179),rng.randrange(2),rng.randrange(256),0,0))
 ways.append(l)
print(len(ways),len(runs))
out=bytearray()
def put(fmt,*v):out.extend(struct.pack('>'+fmt,*v))
put('ifffi',0x54504c33,4740,5200,600,len(ways))
for l in ways:
 put('BB',len(l.coords),0)
 for x,y in l.coords:put('HHHb',round((x-4740)*24),round((y-5200)*24),2253,0)
put('i',len(runs))
for r in runs:put('HbHBBBBH',*r)
put('ii',0,0)
(assets/'town/plan_nord.bin').write_bytes(zlib.compress(out))
file=assets/'landmarks/actv.txt'
rows=[l for l in file.read_text().splitlines() if not l.startswith(('Burano','Mazzorbo','Torcello'))]
out=bytearray();put('i',3)
for i,(name,x,y) in enumerate([('Burano',6041,5962),('Mazzorbo',5519,6019),('Torcello',5727,6790)]):
 options=[]
 for a in np.arange(0,6.28,math.pi/24):
  n=np.array([-math.sin(a),math.cos(a)]);u=np.array([n[1],-n[0]])
  for d in range(-40,41,2):
   p=np.array([x,y])+n*d
   if land.distance(Point(p))<7 or land.intersects(LineString([p-9*u,p+9*u]).buffer(4)):continue
   gate=p+u*4.6
   if land.contains(Point(gate+8*n)) or not land.contains(Point(gate+10*n)):continue
   if safe.contains(LineString([gate+12*n,gate+24*n])):options.append((abs(d),a,p,gate,n))
 print(name,len(options))
 _,a,p,g,n=min(options,key=lambda o:o[0])
 put('iB',len(rows),2)
 for d in (12,24):put('fffb',*(g+n*d),1.1,0)
 rows.append(f'{name}\t{p[0]:.2f}\t{p[1]:.2f}\t{math.degrees(a):.2f}\t16.00\t1\t{82+i}')
file.write_text('\n'.join(rows)+'\n')
(assets/'town/stops_nord.bin').write_bytes(zlib.compress(out))
