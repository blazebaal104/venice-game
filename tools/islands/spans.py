"""Island footbridges. The collision shell follows the underside of the deck."""
from north import *
from west_hero import W
land,green,homes,w,lines=make(sys.argv[1])
folder=assets/'bridges'
index=folder/'bridges.txt'
rows=[l for l in index.read_text().splitlines() if not l.startswith("bridge_k_nord")]
def span(k,m,u,width,idx):
 normal=np.array([-u[1],u[0]])
 def bank(sign):
  for d in np.arange(0,44,.2):
   if sum(land.contains(Point(m+sign*d*u+normal*s*width)) for s in (-.39,0,.39))>=2:return d+1.25
  raise ValueError(k)
 a,b=bank(-1),bank(1)
 length=a+b;mid=m+(b-a)*u/2
 print(idx,round(length,1),mid.round(1))
 name='bridge_k_nord%02d'%idx
 rows.append(f'{name} {mid[0]:.3f} {mid[1]:.3f} {math.degrees(math.atan2(u[1],u[0])):.3f} 1 1 1')
 timber=length>16 or k==585788820
 for mode in ('','_lod','_hull'):
  g=W(name,(0,0));fine=not mode
  n=2*max(6,int(length/(.65 if fine else 2)))
  r=width/2
  def h(x):
   t=2*x/length
   return 1.09+(min(3.55,length*.215) if timber else 2.45)*(1-t**(4 if timber else 2))
  for i in range(n):
   x=length*(i/n-.5);y=x+length/n
   z=h(x);v=h(y)
   def slab(a,b,c,d):
    g.quad((x,-r,a),(y,-r,b),(y,r,b),(x,r,a))
    g.quad((x,r,c),(y,r,d),(y,-r,d),(x,-r,c))
    for s in (-r,r):
     q=[(x,s,c),(y,s,d),(y,s,b),(x,s,a)]
     g.quad(*(q if s<0 else q[::-1]))
   g.col(.19,.084,.033) if timber else g.brick()
   slab(z-.09,v-.09,z-.46,v-.46)
   g.col(*((.28,.154,.064) if timber else (.57,.48,.39)))
   slab(z,v,z-.09,v-.09)
   for s in (-r+.07,r-.07):
    if k!=491783230 and mode!='_hull':
     g.col(*((.125,.066,.029) if timber else (.03,.048,.046)))
     if fine or i%2==0:g.box(x,s,z+.5,.043,.043,.52)
     for dh in ((.35,.67,1.) if fine else (1.,)):g.beam((x,s,z+dh),(y,s,v+dh),.065,.08)
    if length>19 and i in (round(.23*n),round(.77*n)):
     g.col(.12,.068,.035);g.cyl(x,s,-1,z,.16,8)
    if fine and not timber:
     g.white();g.beam((x,s,z-.43),(y,s,v-.43),.2,.09)
   if fine:
    g.col(.16,.11,.08);g.box(x,0,z+.003,.013,r,.007)
  g.m.write(str(folder/(name+mode+'.mesh')))
i=0
for k,(p,t) in sorted(w.items()):
 if t.get('man_made')!='bridge' or not (5100<p[0][0]<6700 and 5200<p[0][1]<7300):continue
 if k==585788820:
  for end in [(5969.4,5725.7),(5984.9,5728)]:
   v=np.subtract(end,(5978.5,5719));span(k,end-v*.5,v/np.linalg.norm(v),2.3,i);i+=1
 else:
  q=np.array(Polygon(p).minimum_rotated_rectangle.exterior.coords);a,b=q[1]-q[0],q[2]-q[1]
  r=max([a,b],key=np.linalg.norm)
  span(k,q[:4].mean(0),r/np.linalg.norm(r),min(map(np.linalg.norm,[a,b])),i);i+=1
index.write_text('\n'.join(rows)+'\n')
