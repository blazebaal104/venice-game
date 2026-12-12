"""Checks the moored boats' placement (core/BoatCatalog.kt, object Moorings) on the real map without running the game.

It reads assets/venice.map, runs a Python port of Moorings.place() on every tile and reports how many boats the
quays take, how many have their hull buried in a quay and how many overlap another boat. The first line is the first
version (15601 boats on the 122-variant catalogue, 342 hulls in the quay, 701 overlapping pairs); the second is what the
game does now (clear_new: whole hull outline checked, no overlaps, KEEP of the berths filled).
Run: python3 moor_check.py   (needs nothing but the standard library)
"""
import math, os, struct, sys, zlib
HERE = os.path.dirname(os.path.abspath(__file__)); ASSETS = os.path.join(HERE, '../../app/src/main/assets')
P = os.path.join(ASSETS, 'venice.map'); CAT = os.path.join(ASSETS, 'boats/catalog.txt'); LM = os.path.join(ASSETS, 'landmarks/landmarks.txt')

class R:
    def __init__(s,b): s.b=b; s.i=0
    def u(s,f,n):
        v=struct.unpack_from('>'+f,s.b,s.i); s.i+=n; return v if len(v)>1 else v[0]
    def i4(s): return s.u('i',4)
    def f4(s): return s.u('f',4)
    def i2(s): return s.u('h',2)
    def i1(s): return s.u('b',1)
    def utf(s):
        n=s.u('H',2); t=s.b[s.i:s.i+n].decode('utf8','replace'); s.i+=n; return t
    def arr(s,n):
        v=struct.unpack_from('>%df'%n,s.b,s.i); s.i+=4*n; return list(v)
def load():
    a=open(P,'rb').read(); r=R(a)
    assert r.i4()==0x564D4150; assert r.i4()==1
    lat0,lon0=r.u('dd',16); minx,miny=r.f4(),r.f4(); tx,ty=r.i4(),r.i4(); r.i4(); n=r.i4()
    d={}
    for _ in range(n):
        x,y,off,ln=r.i4(),r.i4(),r.i4(),r.i4(); d[(x,y)]=(off,ln)
    hl=4*2+8*2+4*2+4*3+4+n*16; blob=a[hl:]
    tiles={}
    for (x,y),(off,ln) in d.items():
        b=zlib.decompress(blob[off:off+ln]); r=R(b)
        mn=r.i4(); hard=marsh=None
        if mn>0:
            hard=b[r.i:r.i+mn*mn]; r.i+=mn*mn; marsh=b[r.i:r.i+mn*mn]; r.i+=mn*mn; r.i+=mn*mn
        walls=[]
        for _ in range(r.i4()):
            k=r.i4(); walls.append(r.arr(k*2))
        nb=r.i4()
        for _ in range(nb):
            r.i1(); r.f4(); r.i4(); nr=r.i2(); sz=[r.i2() for _ in range(nr)]; r.arr(sum(sz)*2); nt=r.i4(); r.i+=2*nt
        pts=[]
        for _ in range(r.i4()):
            pts.append((r.i1(),r.f4(),r.f4(),r.f4(),r.utf()))
        br=[]
        for _ in range(r.i4()):
            w=r.f4(); st=r.i1()==1; k=r.i2(); br.append((w,st,r.arr(k*2)))
        pi=[]
        for _ in range(r.i4()):
            w=r.f4(); k=r.i2(); pi.append((w,r.arr(k*2)))
        pp=[]
        for _ in range(r.i4()):
            k=r.i2(); xy=r.arr(k*2); nt=r.i4(); r.i+=2*nt; pp.append(xy)
        tiles[(x,y)]=dict(ox=minx+x*256,oy=miny+y*256,hard=hard,marsh=marsh,walls=walls,pts=pts,br=br,pi=pi,pp=pp,mn=mn)
    return tiles

T = None; by = None
M=258
def i32(v):
    v&=0xffffffff
    return v-(1<<32) if v&0x80000000 else v
def rnd(seed,k):
    h=i32(seed*374761393+k*668265263)
    h=i32((h^((h&0xffffffff)>>13))*1274126177)
    return (((h^((h&0xffffffff)>>16))&0xffffff))/16777215.0
def load_cat(path=CAT):
    by={}; vs=[]
    for l in open(path):
        if l.startswith('#') or not l.strip(): continue
        h=l.split('|')[0].split()
        v=dict(id=int(h[0]),base=h[1],len=float(h[2]),beam=float(h[3]))
        vs.append(v); by.setdefault(v['base'],[]).append(v)
    return vs,by
zones=[]
for l in open(LM):
    p=l.split()
    if len(p)>=6 and not l.startswith('#'):
        try: zones.append((float(p[1]),float(p[2]),math.radians(float(p[3])),float(p[4]),float(p[5])))
        except: pass
def in_zone(x,y):
    for zx,zy,r,hl,hw in zones:
        dx,dy=x-zx,y-zy; c,s=math.cos(r),math.sin(r)
        if abs(dx*c+dy*s)<hl and abs(-dx*s+dy*c)<hw: return True
    return False
def solid(t,lx,ly):
    h=t['hard']
    if h is None: return 0.0
    fx=lx+0.5; fy=ly+0.5
    i=min(max(int(fx),0),M-2); j=min(max(int(fy),0),M-2)
    ax=min(max(fx-i,0),1); ay=min(max(fy-j,0),1)
    s=lambda a,b: h[b*M+a]/255.0
    a=s(i,j)*(1-ax)+s(i+1,j)*ax; b=s(i,j+1)*(1-ax)+s(i+1,j+1)*ax
    return a*(1-ay)+b*ay
GZ=[0,0,700,-240,454,350]
def canal_width(t,x,y,nx,ny):
    d=0.5
    while d<40:
        px=x+nx*d; py=y+ny*d
        if px<0 or py<0 or px>256 or py>256: return d+10
        if solid(t,px,py)>0.5: return d
        d+=1
    return 40
def seg_near(xy,cx,cy):
    n=len(xy)//2
    for j in range(n-1):
        ax,ay=xy[j*2],xy[j*2+1]; ex,ey=xy[j*2+2]-ax,xy[j*2+3]-ay
        l2=ex*ex+ey*ey
        if l2<1e-4: continue
        k=min(max(((cx-ax)*ex+(cy-ay)*ey)/l2,0),1)
        yield math.hypot(ax+ex*k-cx,ay+ey*k-cy)
def clear_old(t,cx,cy,nx,ny,tx,ty,L,B,width):
    for k in range(-2,3):
        for o in (-B/2+0.55,0.0,B/2+0.3):
            x=cx+tx*k*L*0.24+nx*o; y=cy+ty*k*L*0.24+ny*o
            if x<1 or y<1 or x>256-1 or y>256-1: return False
            if solid(t,x,y)>0.3: return False
    return clear_rest(t,cx,cy,L,B,width)
def clear_rest(t,cx,cy,L,B,width):
    if width-B-0.35<6: return False
    for w,st,xy in t['br']:
        for d in seg_near(xy,cx,cy):
            if d<L*0.5+7+w: return False
    for w,xy in t['pi']:
        for d in seg_near(xy,cx,cy):
            if d<L*0.5+1.5: return False
    for xy in t['pp']:
        for j in range(len(xy)//2):
            if math.hypot(xy[j*2]-cx,xy[j*2+1]-cy)<L*0.5+2: return False
    for p in t['pts']:
        if p[0]==6 and math.hypot(p[1]-cx,p[2]-cy)<45: return False
    return not in_zone(t['ox']+cx,t['oy']+cy)
def pick(by,seed,wx,wy,width,weights=None):
    gz=False
    for k in range(len(GZ)//3):
        if math.hypot(wx-GZ[k*3],wy-GZ[k*3+1])<GZ[k*3+2]: gz=True
    w=[('gondola',45 if gz else 2),('sandolo',13),('sciopon',4),('dinghy',5),('barchino',22),('topa',16),
       ('motoscafo',6 if width>18 else 2),('rib',7),('cruiser',5 if width>24 else 0),('barge',6 if width>20 else 0.5),
       ('puparin',5),('caorlina',4),('bragozzo',3 if width>14 else 0.3),('lancia',6),('passera',8),('mototopo',7 if width>16 else 1)]
    tot=sum(v for _,v in w); r=rnd(seed,7)*tot; base='barchino'
    for k,v in w:
        if r<v: base=k; break
        r-=v
    lst=by.get(base)
    if not lst: return None
    return lst[min(max(int(rnd(seed,8)*len(lst)),0),len(lst)-1)]
def place(t,tx_,ty_,by,clear=clear_old,bend=0.93,keep=1.0,placed=None):
    out=[]
    for wi,p in enumerate(t['walls']):
        n=len(p)//2
        if n<2: continue
        cum=[0.0]*n
        for i in range(1,n): cum[i]=cum[i-1]+math.hypot(p[i*2]-p[i*2-2],p[i*2+1]-p[i*2-1])
        total=cum[-1]
        def at(s):
            i=0
            while i<n-2 and cum[i+1]<s: i+=1
            l=max(cum[i+1]-cum[i],1e-4); k=min(max((s-cum[i])/l,0),1)
            return (p[i*2]+(p[i*2+2]-p[i*2])*k, p[i*2+1]+(p[i*2+3]-p[i*2+1])*k)
        u=2+rnd(n+wi*7,1)*6
        while u<total-2:
            seed=i32((i32((tx_*7919+ty_*104729))*31+wi*131+int(u*10))&0x7fffffff)
            if rnd(seed,2)<0.35: u+=3+rnd(seed,3)*6; continue
            pm=at(u); wx=t['ox']+pm[0]; wy=t['oy']+pm[1]
            pa=at(max(0,u-2)); pb=at(min(total,u+2))
            tx=pb[0]-pa[0]; ty=pb[1]-pa[1]; tl=math.hypot(tx,ty)
            if tl<1: u+=2; continue
            tx/=tl; ty/=tl
            width=canal_width(t,pm[0],pm[1],ty,-tx)
            if width<9: u+=5; continue
            v=pick(by,seed,wx,wy,width)
            if v is None: u+=4; continue
            L=v['len']; B=v['beam']
            if u-L/2<0.5 or u+L/2>total-0.5: u+=2; continue
            pa=at(u-L/2); pb=at(u+L/2)
            tx=pb[0]-pa[0]; ty=pb[1]-pa[1]; tl=math.hypot(tx,ty)
            if tl<L*bend: u+=2+rnd(seed,4)*2; continue
            tx/=tl; ty/=tl
            nx=ty; ny=-tx; off=0.35+B/2
            cx=(pa[0]+pb[0])/2+nx*off; cy=(pa[1]+pb[1])/2+ny*off
            if not clear(t,cx,cy,nx,ny,tx,ty,L,B,width): u+=3+rnd(seed,4)*3; continue
            if rnd(seed,11)<keep:
                if placed is not None: placed.append((cx,cy,math.atan2(ty,tx),L,B))
                out.append(dict(x=t['ox']+cx,y=t['oy']+cy,h=math.atan2(ty,tx),v=v,tx=tx_,ty=ty_,lx=cx,ly=cy))
            u+=L+0.6+rnd(seed,5)*2.5
    return out
def hull_pts(b,pad=0.0,nf=9):
    """outline points of the hull in tile-local coords: (cx,cy,heading, L,B) ellipse-ish outline, tip included"""
    v=b['v']; L=v['len']; B=v['beam']; c,s=math.cos(b['h']),math.sin(b['h'])
    pts=[]
    for i in range(nf):
        f=-1+2*i/(nf-1)
        hw=B/2*max(0,1-abs(f)**2.2)**0.55
        for sg in (-1,1) if hw>0.02 else (0,):
            u=f*(L/2+pad); w=sg*(hw+pad if hw>0 else 0)
            pts.append((b['lx']+c*u-s*w,b['ly']+s*u+c*w))
    return pts
def evaluate(label,**kw):
    vmap_t=T
    allb=[]
    for (x,y),t in sorted(vmap_t.items()):
        allb+=place(t,x,y,by,**kw)
    # quality: hull outline inside solid ground
    bad=0
    for b in allb:
        t=vmap_t[(b['tx'],b['ty'])]
        for (px,py) in hull_pts(b):
            if px<0 or py<0 or px>256 or py>256: continue
            if solid(t,px,py)>0.5: bad+=1; break
    print(label,'boats',len(allb),'hull in solid',bad)
    return allb

def inside_boat(b,px,py,shrink=0.0):
    v=b['v']; L=v['len']/2-shrink; B=v['beam']/2-shrink
    c,s=math.cos(b['h']),math.sin(b['h']); dx=px-b['x']; dy=py-b['y']
    u=dx*c+dy*s; w=-dx*s+dy*c
    if abs(u)>=L or L<=0 or B<=0: return False
    return abs(w)<B*max(0,1-abs(u/L)**2.2)**0.55
def overlaps(allb):
    grid={}
    for i,b in enumerate(allb): grid.setdefault((int(b['x']//20),int(b['y']//20)),[]).append(i)
    n=0; pairs=set()
    for i,b in enumerate(allb):
        gx,gy=int(b['x']//20),int(b['y']//20)
        for dx in(-1,0,1):
            for dy in(-1,0,1):
                for j in grid.get((gx+dx,gy+dy),[]):
                    if j<=i: continue
                    o=allb[j]
                    if math.hypot(o['x']-b['x'],o['y']-b['y'])>(b['v']['len']+o['v']['len'])/2: continue
                    hit=False
                    for (px,py) in hull_pts(dict(b,lx=b['x'],ly=b['y'])):
                        pass
                    # world coords
                    c,s=math.cos(b['h']),math.sin(b['h']); L=b['v']['len']; B=b['v']['beam']
                    for k in range(-4,5):
                        f=k/4; hw=B/2*max(0,1-abs(f)**2.2)**0.55
                        for sg in((-1,1) if hw>0.05 else (0,)):
                            px=b['x']+c*f*L/2-s*sg*hw*0.9; py=b['y']+s*f*L/2+c*sg*hw*0.9
                            if inside_boat(o,px,py): hit=True
                    if hit: pairs.add((i,j))
    return pairs

PAD=0.15
def outline(cx,cy,tx,ty,L,B,pad=PAD):
    # tx,ty: along the boat; its +Y side (w>0) is the quay side (the left of the heading), water side w<0
    pts=[]
    for k in range(-8,9):
        f=k/8; hw=B/2*max(0,1-abs(f)**2.2)**0.55
        u=f*(L/2+pad)
        for sg in ((-1,1) if hw>0.05 else (0,)):
            w=sg*(hw+(pad if sg<0 else 0.0))
            pts.append((cx+tx*u-ty*w, cy+ty*u+tx*w))
    return pts
placed_tile=[]
def clear_new(t,cx,cy,nx,ny,tx,ty,L,B,width):
    for (px,py) in outline(cx,cy,tx,ty,L,B):
        if px<1 or py<1 or px>255 or py>255: return False
        if solid(t,px,py)>0.5: return False
    # the centre line and the water side
    for k in range(-4,5):
        x=cx+tx*k*L*0.125; y=cy+ty*k*L*0.125
        if solid(t,x,y)>0.5: return False
    for o in (c for c in placed_tile if math.hypot(c[0]-cx,c[1]-cy)<(c[3]+L)/2+1):
        # overlap with a boat of this tile (a little room between boats)
        cc=dict(x=o[0],y=o[1],h=o[2],v=dict(len=o[3]+0.5,beam=o[4]+0.5))
        for (px,py) in outline(cx,cy,tx,ty,L,B,0.0):
            if inside_boat(cc,px,py): return False
        me=dict(x=cx,y=cy,h=math.atan2(ty,tx),v=dict(len=L+0.5,beam=B+0.5))
        for (px,py) in outline(o[0],o[1],math.cos(o[2]),math.sin(o[2]),o[3],o[4],0.0):
            if inside_boat(me,px,py): return False
    return clear_rest(t,cx,cy,L,B,width)
def run(label,bend,keep,clear=clear_new):
    allb=[]
    for (x,y),t in sorted(T.items()):
        placed_tile.clear()
        # place() adds boats at the end; emulate by wrapping clear to register
        out=[]
        def cl(*a):
            ok=clear(*a)
            return ok
        res=place(t,x,y,by,clear=cl,bend=bend,keep=keep,placed=placed_tile)
        allb+=res
    return allb


if __name__ == '__main__':
    T = load(); vs, by = load_cat()
    KEEP = float(sys.argv[1]) if len(sys.argv) > 1 else 0.922
    old = []
    for (x, y), t in sorted(T.items()): old += place(t, x, y, by, clear=clear_old)
    print('old rule (this catalogue):', len(old), 'boats')
    new = []
    for (x, y), t in sorted(T.items()):
        placed_tile.clear()
        new += place(t, x, y, by, clear=clear_new, bend=0.97, keep=KEEP, placed=placed_tile)
    bad = sum(1 for b in new if any(0 <= px <= 256 and 0 <= py <= 256 and solid(T[(b['tx'], b['ty'])], px, py) > 0.5 for px, py in hull_pts(b, nf=17)))
    print('new rule:', len(new), 'boats, hull in a quay:', bad, ', overlapping pairs:', len(overlaps(new)))
