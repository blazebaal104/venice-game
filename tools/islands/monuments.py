"""Original lagoon monuments, metres, z up. Run with tools/procedural on PYTHONPATH."""
from west_hero import W
from math import *
from pathlib import Path
folder=Path('app/src/main/assets/landmarks')
file=folder/'landmarks.txt'
rows=[l for l in file.read_text().splitlines() if not l.startswith('nord_')]
stone=(.62,.52,.396)
tile=(.39,.109,.043)
dark=(.038,.029,.019)
copper=(.077,.205,.168)
gold=(.94,.39,.052,1.63)
def build(id,x,y,deg,fn,hx=0,hy=0):
 global g,near,B,C
 name='nord_'+id
 rows.append(f'{name} {x} {y} {deg}'+(f' {hx} {hy}' if hx else ''))
 for near in (True,False):
  g=W(name,(0,0));B=g.box;C=g.col
  if near or not distant(id):fn()
  g.m.write(str(folder/(name+('' if near else '_lod')+'.mesh')))
def distant(id):
 # Reduce at source, keeping the roof outline, cross and lantern.
 if id=='attila':
  C(*stone);B(0,0,1.4,.72,.56,.33);B(0,.44,2.1,.72,.15,.69)
 elif id=='battistero':
  g.brick();g.cyl(0,0,1.06,1.72,4.55,8);cone(0,0,1.72,4.55,.01,8)
 elif id=='scala':
  C(*stone);B(0,.32,.49,1.15,.36,.52);B(0,1,.21,1.15,.35,.24)
 elif id=='bucato':
  C(*dark)
  for x in (-2.44,2.44):B(x,0,2.74,.043,.043,1.67)
  for j in range(9):
   C(*(stone if j%2 else (.17,.23,.31)))
   x=-2.43+j*.54;z=3.98+.064*x*x
   g.quad((x,0,z-.6),(x+.44,0,z-.6),(x+.44,0,z),(x,0,z))
 elif id=='fosca':
  g.brick()
  for a in (0,pi/2):B(0,0,4.4,11.1,5,4.4,a)
  rotunda(0,8,7.9,5.9,8,False)
  C(*tile);cone(0,0,5.1,14.4,3.8,8,pi/8)
  C(*stone)
  for i in range(24):g.cyl(13*cos(i*pi/12),13*sin(i*pi/12),1,5.2,.23,4)
 elif id=='merletti':
  for y in (-7,0,7):
   C(*stone);B(0,y,3.68,1.31,2.37,.08);B(.3,y,1.55,.7,2,.48)
   C(*dark)
   for j in (-1,1):
    for k in (-1,1):B(j,y+2*k,2.35,.052,.052,1.29)
 elif id=='vetrai':
  g.brick();B(-.32,0,2.88,2.01,2.64,1.8)
  for y in (1.28,):
   g.brick();g.cyl(-1,y,4.8,7,.46,6)
   C(*gold);B(1.71,y,2.36,.025,.66,.42)
  C(*tile);B(0,0,4.76,2.06,2.7,.16)
  C(.063,.21,.25);B(1.71,-1.28,2.8,.025,1.06,1.1)
 else:return False
 return True
def cone(x,y,z,r,h,n=12,rot=0):
 for j in range(n):
  def p(i):return x+r*cos(rot+2*pi*i/n),y+r*sin(rot+2*pi*i/n),z
  g.tri(p(j),p(j+1),(x,y,z+h))
def arch(x,y,z,angle,r,h,band=.19):
 def p(d,t,k=0):return x+d*cos(angle)+k*sin(angle),y+d*sin(angle)-k*cos(angle),z+t
 C(*dark);g.quad(p(-r,0),p(r,0),p(r,h),p(-r,h))
 n=10 if near else 4
 for j in range(n):
  def q(i,s):return p(s*cos(pi*i/n),h+s*sin(pi*i/n))
  g.tri(p(0,h),q(j,r),q(j+1,r))
  if near:
   C(*(stone if j%3 else (.48,.325,.207)))
   g.quad(q(j,r),q(j,r+band),q(j+1,r+band),q(j+1,r));C(*dark)
 if near:
  for s in (-1,1):
   C(*stone);B(*p(s*(r+band/2),h/2),band/2,.095,h/2,angle)
   B(*p(s*(r+band/2),h),band,.16,.09,angle)
  C(.155,.082,.043);B(*p(0,h*.53,.04),.048,.04,h*.53,angle)
def tower(r,h,kind):
 clock=kind=='clock'
 g.brick();B(0,0,h/2,r,r,h/2)
 C(*stone)
 for z in [1.52,h-.44,h+.1,h+5.25]:B(0,0,z,r+.29,r+.29,.16)
 for i in range(4):
  a=i*pi/2
  def at(u,v):return u*cos(a)+v*sin(a),u*sin(a)-v*cos(a)
  if near:
   g.brick()
   for s in (-1,1):B(*at(s*(r-.22),r),h/2,.213,.141,h/2,a)
   for j in range(6):B(*at((j-2.5)*r/3,r+.16),h-.82,.13,.18,.33,a)
   for z in range(6,int(h)-5,6):
    C(*dark);B(*at(.46,r+.02),z,.13,.035,.43,a)
  if clock:
   C(*stone)
   for j in range(20):
    def dial(k):return *at(1.03*cos(k*pi/10),r+.04),h-4+1.03*sin(k*pi/10)
    g.tri((*at(0,r+.04),h-4),dial(j),dial(j+1))
   C(*dark)
   for s,t in ((.61,.3),(-.39,.75)):g.beam((*at(0,r+.08),h-4),(*at(s,r+.08),h-4+t),.09,.09)
  for j in (-1,1):arch(*at(j*r*.42,r+.03),h+.32,a,r*.33,3.18)
 g.brick();B(0,0,h+2.7,r,r,2.52)
 if clock:
  for i in range(4 if near else 0):
   for j in range(4):B((i-1.5)*r*.58,(j-1.5)*r*.58,h+5.8,.26,.26,.57)
  B(0,0,h+6.6,1.24,1.18,1.1);arch(0,-1.2,h+5.7,0,.61,1)
  top=h+7.8
 else:
  C(*(copper if kind=='lean' else tile));cone(0,0,h+5.37,r*1.52,r*(3.25 if kind=='lean' else .94),4,pi/4)
  top=h+5.37+r*(3.25 if kind=='lean' else .94)
 C(*dark);B(0,0,top+.73,.063,.063,.85);B(0,0,top+1.1,.42,.063,.066)
 if kind=='lean':
  g.m.v[:]=[(x+.031*z,y-.014*z,z,*v) for x,y,z,*v in g.m.v]
def rotunda(x,r,z,h,n,arc=True):
 g.brick();g.cyl(x,0,z,z+h,r,n)
 C(*tile);cone(x,0,z+h,r+.48,r*.46,n)
 for j in range(n):
  a=(j+.5)*2*pi/n;u=cos(a);v=sin(a);d=r*cos(pi/n)+.042
  if arc:
   for b in ([2,h*.54] if h>10 else [1.35]):
    arch(x+d*u,d*v,z+b,a+pi/2,r*sin(pi/n)*.68,h*.19)
  if near:
   C(*stone)
   for t in (z+.94,z+h-.3,z+h*.51):B(x+d*u,d*v,t,r*sin(pi/n)+.05,.14,.12,a+pi/2)
   g.cyl(x+r*cos(2*pi*j/n),r*sin(2*pi*j/n),z+1,z+h,.19,7)
def church(l,r,h,apse):
 for j in (0,-1,1):
  y=j*r*.77;b=r*(.54 if j==0 else .23);z=h*(1 if j==0 else .61)
  g.brick();B(0,y,z/2,l,b,z/2)
  C(*tile)
  for s in (-1,1):
   a=(0,y,z+b*.46);e=(0,y+s*(b+.3),z)
   def ends(p):return [(-l-.34,*p[1:]),(l+.34,*p[1:])]
   p,q=ends(a);u,v=ends(e)
   g.quad(*([p,u,v,q] if s<0 else [p,q,v,u]))
  for s in (-1,1):
   g.brick();g.tri((s*l,y-s*(b+.3),z),(s*l,y+s*(b+.3),z),(s*l,y,z+b*.46))
   C(*stone);B(s*l,y,z,.22,b+.24,.17)
   arch(s*(l+.04),y,1.1,s*pi/2,1.06 if j else 1.65,3.12)
  if j:
   a=pi if j>0 else 0
   for i in range(9):
    x=l*(i-4)/4.52
    arch(x,j*(r+.035),3,a,.73,z*.36)
    if near:
     g.brick();B(x-l/9,j*r,z/2,.29,.41,z/2)
    if near or i%2==0:arch(x,j*(r*.54+.025),h*.73,a,.6,1.56)
   C(*stone);B(0,j*r,z-.32,l+.14,.21,.17)
 if apse:rotunda(l-.8,r*.52,0,h*.82,12)
 if near:
  for j in range(7):arch(-l-.04,(j-3)*1.62,h*.66,-pi/2,.54,1.51)
def fosca():
 for a in (0,pi/2):
  g.brick();B(0,0,4.4,11.1,5,4.4,a)
  C(*tile);B(0,0,8.84,11.56,5.23,.19,a)
 rotunda(0,8,7.9,5.9,8)
 for i in range(8):
  a=i*pi/4
  def p(x,y,z):return x*cos(a)-y*sin(a),x*sin(a)+y*cos(a),z
  C(*tile);g.quad(p(9.8,-4.06,6.6),p(13.45,-5.58,4.85),p(13.45,5.58,4.85),p(9.8,4.06,6.6))
  C(*stone)
  for j in range(-2,2):
   g.cyl(*p(12.81,j*2.65,1),5,.18,8)
   B(*p(12.81,j*2.65,4.62),.38,.38,.22,a)
  B(*p(12.81,0,4.87),.31,5.37,.19,a)
def faro():
 for j,(z,t,r) in enumerate([(0,3,3.8),(3,21,3.18),(21,24,3),(24,28,3),(28,31,3),(31,33,3),(33,33.6,3.63),(33.6,34.4,2.2),(34.4,36,1.67)]):
  C(*(dark if j in (2,4,7) else gold if j==8 else (.78,.73,.61)))
  g.cyl(0,0,z,t,r,24 if near else 10);cone(0,0,t,r,.025,24 if near else 10)
 C(*dark);cone(0,0,36,2,1.6,16)
 if near:
  for i in range(24):
   def at(j,r,z):return r*cos(j*pi/12),r*sin(j*pi/12),z
   g.beam(at(i,3.52,33.5),at(i,3.52,34.66),.058,.058)
   for z in (34,34.66):g.beam(at(i,3.52,z),at(i+1,3.52,z),.072,.072)
   if i%3==0:g.beam(at(i,1.7,34),at(i,1.7,36),.13,.13)
  for z in range(5,20,4):arch(0,-3.19,z,0,.33,.92)
def comet():
 C(*stone);g.cyl(0,0,1,1.65,1.61,12)
 for i in range(177 if near else 35):
  a=i*2.4;r=g.rng.uniform(.9,2.9);z=g.rng.uniform(2,5.9)
  C(.006,g.rng.uniform(.042,.32),g.rng.uniform(.55,.99),.86)
  t=(r*cos(a),r*sin(a),z);b=(0,0,1.6)
  g.tri(b,(.33*cos(a+1.57),.33*sin(a+1.57),2.56),t)
  g.tri(b,t,(.29*cos(a-1.57),.29*sin(a-1.57),2.51))
def forge():
 # A shallow storefront recessed between the church and the houses.
 # Both apertures fit the measured 5.4 m gap on Rio dei Vetrai.
 g.brick();B(-1.83,0,2.88,.16,2.64,1.8)
 for y in (-2.56,0,2.56):B(0,y,2.88,1.87,.095,1.8)
 C(*tile);B(0,0,4.76,2.06,2.7,.16)
 C(*dark);B(.15,-1.28,1.53,1.46,1.15,.45)
 for i in range(3):
  C(.32,.147,.072);B(.26,-1.28,2+i*.64,1.31,1.15,.043)
  for j in range(7):
   C(*[(.02,.37,.45,.82),(.61,.14,.029,.71),(.045,.15,.61,.8),(.42,.088,.32,.71)][(i+j)%4])
   y=-2.21+j*.31;z=2.04+i*.64;r=.11-.02*(j%3)
   g.cyl(1.38,y,z,z+.23,r,8);cone(1.38,y,z+.23,r,.09,8);g.cyl(1.38,y,z+.31,z+.4,r*.39,7)
 for i in range(14):
  C(*(stone if i%2 else (.105,.25,.24)))
  y=-2.52+.36*i;g.quad((1.71,y,4.56),(2.63,y,4.06),(2.63,y+.36,4.06),(1.71,y+.36,4.56))
  B(2.63,y+.18,3.98,.027,.18,.083)
 for y in (-1.28,1.28):
  C(*gold);g.cyl(1.25,y,4.14,4.37,.115,8)
 g.brick();B(-.81,1.28,2.16,.83,1.05,1.06);g.cyl(-.8,1.28,3.2,6.45,.42)
 C(*dark);B(.06,1.28,2.36,.1,.79,.51)
 C(*gold);B(.18,1.28,2.36,.025,.66,.42)
 for j in range(9):
  C(.98,.16+.05*j,.012,1.82);cone(.24,.74+j*.13,2.03,.095,.24+.17*sin(j*4),5)
 for j,y in enumerate((.65,1.88)):
  x=1.36+.14*j
  for side in (-1,1):
   C(.038,.061,.099);g.beam((x,y+.14*side,1.11),(x,y+.1*side,1.98),.17,.16)
   C(.22,.136,.069);g.beam((x,y+.22*side,2.54),(.99,y+.13*side,2.31),.126,.14)
  B(x,y,2.21,.19,.228,.366);C(.51,.28,.132);g.cyl(x-.1,y,2.57,2.86,.143)
  C(*dark);g.cyl(x-.1,y,2.8,2.92,.16);g.beam((.35,y,2.35),(1.45,y,2.31),.047,.047)
  C(*gold);g.cyl(.35,y,2.26,2.42,.09)
def lace():
 for y in (-7,0,7):
  C(*dark)
  for j in (-1,1):
   for k in (-1,1):B(1*j,y+2*k,2.35,.04,.04,1.29)
  for i in range(12):
   C(*(stone if i%2 else (.105,.25,.24)));B(0,y-2.2+.4*i,3.68,1.31,.2,.08)
  C(.32,.147,.076);B(.3,y,1.93,.7,2,.09)
  C(.88,.82,.71);B(.3,y,2.04,.71,2,.035)
  for j in range(8):
   B(1.02,y-1.7+j*.49,1.79,.02,.2,.24)
   if near:
    for s in range(5):B(.96,y-1.82+j*.49+s*.061,2.92,.013,.018,.49)
def throne():
 C(*stone);B(0,0,1.4,.72,.56,.33);B(0,.44,1.95,.72,.15,.61)
 for s in (-1,1):B(s*.56,0,1.81,.16,.51,.21)
 for j in range(11):
  x=(j-5)*.12;B(x,.44,2.5,.065,.15,.1+.24*sqrt(1-(x/.62)**2))
def fen():
 for j in range(48 if near else 11):
  x=g.rng.uniform(-4,4);y=g.rng.uniform(-3,3)
  for i in range(5):
   C(.116+.022*i,.154+.031*i,.043)
   g.tri((x-.06,y,1.03),(x+.06,y,1.03),(x+g.rng.uniform(-.35,.35),y+.17,1.5+g.rng.random()))
build('faro',1220,2093,0,faro,4,4)
build('stefano',1101,2376,4,lambda:tower(2.33,24,'clock'),3,3)
build('cometa',1100,2361,0,comet)
build('vetrai',1075,2318.63,0,forge,2.1,2.62)
build('pietro',1062,2345,-83,lambda:church(25,13,16,False),26,14)
build('pietro_torre',1041,2362,7,lambda:tower(3,28,''),4,4)
build('donato',1422,2615,0,lambda:church(18,13,14,True),21,14)
build('donato_torre',1402,2587,0,lambda:tower(3.47,27,''),4,4)
build('martino',6245,5577,16,lambda:church(24,13.4,15,False))
build('pendente',6219,5563,16,lambda:tower(3.86,35,'lean'))
build('merletti',6248,5621,16,lace)
build('caterina',5226,5556,0,lambda:church(13,6,9,False))
build('caterina_torre',5243,5547,0,lambda:tower(2.35,16,''))
build('assunta',6285,7153,-27,lambda:church(18,13,14,True))
build('assunta_torre',6312,7129,-27,lambda:tower(4,44,''))
build('fosca',6238,7133,-30,fosca)
build('attila',6211,7159,0,throne)
def winter(cover):
 # Hauled ashore on two trestles, outside the channel and footway.
 for x in (-1.28,1.28):
  C(.136,.071,.032);B(x,0,1.23,.12,.87,.15)
 rings=[(-2.2,.53,1.99),(-1.72,.74,2.01),(-.78,.82,2.04),(.37,.81,2.06),(1.24,.63,2.11),(1.92,.34,2.21),(2.32,.035,2.38)]
 for (x,r,z),(X,R,Z) in zip(rings,rings[1:]):
  for s in (-1,1):
   C(.58,.52,.414)
   a=(x,s*r,z);b=(X,s*R,Z)
   g.quad((x,s*r*.61,1.36),(X,s*R*.61,1.36),b,a)
   C(*cover)
   g.quad(a,b,(X,0,Z+.21),(x,0,z+.21))
   if near:
    C(*dark);g.beam(a,b,.055,.05)
    C(*stone);g.beam(a,(x,0,z+.23),.022,.02);g.beam(a,(x,s*r*.61,1.37),.023,.022)
 C(*stone)
 for x,r,z in (rings[0],rings[-1]):
  g.quad((x,-r*.61,1.36),(x,r*.61,1.36),(x,r,z),(x,-r,z))
  C(*cover);g.tri((x,-r,z),(x,r,z),(x,0,z+.21))
def wash():
 g.steel_dark()
 for x in (-2.44,2.44):B(x,0,2.74,.043,.043,1.67)
 for j in range(9):
  x=-2.43+j*.54
  def rope(t):return t,0,3.98+.064*t*t
  C(*dark);g.beam(rope(x),rope(x+.54),.019,.019)
  h=.45+(j*13%7)*.069
  C(*[stone,(.17,.23,.31),(.55,.14,.12),(.75,.68,.5)][j%4])
  for i in range(5 if near else 1):
   def corner(k,low):
    p=x+.03+.46*k/(5 if near else 1)
    return p,low*(.14+.065*sin(k*2+j)),rope(p)[2]-low*h
   g.quad(corner(i,1),corner(i+1,1),corner(i+1,0),corner(i,0))
def baptistery():
 for i in range(8):
  a=i*pi/4
  C(*stone);B(4.21*cos(a),4.21*sin(a),1.32,.32,1.74,.24,a)
  g.brick();B(4.21*cos(a),4.21*sin(a),1.64,.25,1.72,.088,a)
  C(*stone);g.cyl(3.2*cos(a),3.2*sin(a),1.08,1.96,.29,8)
def steps():
 C(*stone)
 for j in range(6):
  B(0,.14+j*.24,.985-.184*j,1.15,.122,.125)
 for x in (-1.36,1.36):
  C(*dark);g.cyl(x,.38,-1,1.22,.13)
  C(*stone);g.cyl(x,.38,1.20,1.31,.14)
build('battistero',6255.5,7166.7,-27,baptistery)
build('telo',5894,5957,0,lambda:winter((.052,.124,.23)))
build('telo_verde',5861,6006,30,lambda:winter((.026,.144,.123)))
build('bucato',5963,5716,60,wash)
build('scala',5965.22,5712.50,-122.4,steps)
rows.extend(['nord_scala 5900.8 5963.66 31','nord_scala 5991.95 5740.78 57.2','nord_scala 6153.71 7096.22 -126.7'])
from west_hero import VMap
v=VMap('app/src/main/assets/venice.map')
reeds=[]
for y in range(6750,7200,10):
 for x in range(5730,6300,12):
  if v.solid(x,y) and not v.in_building(x,y,5) and any(not v.solid(x+a,y+b) for a,b in [(6,0),(-6,0),(0,6),(0,-6)]):
   if not reeds:build('barena',x,y,0,fen)
   elif len(reeds)<47:rows.append(f'nord_barena {x} {y} {(x+y)%180}')
   reeds.append((x,y))
file.write_text('\n'.join(rows)+'\n')
