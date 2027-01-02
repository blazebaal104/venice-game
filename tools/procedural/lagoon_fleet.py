"""Santa Lucia and SR11. Local +X is the cab, +Y the driver's left.
Run santa_lucia.vehicles(). The range table indexes unwelded corners.
Keep each transparent surface separate from the opaque cabin behind it.
"""
import math
import struct
from west_hero import W

ink=(.013,.018,.024,.4)
tyre=(.018,.017,.016)
steel=(.23,.25,.27,.68)
silver=(.51,.55,.57,.53)
blue=(.014,.075,.29,.45)
yellow=(.94,.52,.014,.35)
red=(.61,.012,.022,.47)
white=(.75,.76,.72,.28)
glaze=(.045,.14,.19,.91)
amber=(.92,.31,.012,1.61)
head=(.89,.94,1,1.72)
tail=(.86,.006,.003,1.71)
dust=(.085,.057,.043)
sides=(-1,1)


def box(w,c,x,y,z,l,b,h):
    w.col(*c)
    w.box(x,y,z,l/2,b/2,h/2)


def strip(w,c,y,x0,x1,z0,z1):
    w.col(*c)
    a,b=(x0,x1) if y<0 else (x1,x0)
    w.quad((a,y,z0),(b,y,z0),(b,y,z1),(a,y,z1))


def loft(w,rings,colours):
    # A ring is built from bottom to top on the right, then mirrored.
    last=None
    for ring in rings:
        pts=[(x,-y,z) for x,y,z in ring]+list(reversed(ring))
        if last:
            n=len(ring)
            for i in range(2*n):
                w.col(*colours[min(i,2*n-2-i) if i<2*n-1 else -1])
                w.quad(last[i-1],pts[i-1],pts[i],last[i])
        last=pts
    for r,sign in ((rings[0],-1),(rings[-1],1)):
        for (x,y,z),(u,v,h) in zip(r,r[1:]):
            w.col(*colours[min(len(colours)-1,r.index((x,y,z))+1)])
            w.quad((x,-sign*y,z),(x,sign*y,z),(u,sign*v,h),(u,-sign*v,h))


def occupant(w,x,y,floor,i,standing=False):
    coat=(blue,(.22,.088,.05),(.14,.155,.16),(.024,.135,.11),ink)[i%5]
    z=floor+(.95 if standing else .50)
    if not standing:
        box(w,(.025,.053,.092),x-.22,y,z+.23,.105,.48,.74)
        box(w,ink,x,y,z-.11,.47,.47,.13)
    box(w,ink,x+(.0 if standing else .19),y,(floor+z)/2,.18,.29,z-floor)
    w.col(*coat)
    w.m.tube([(x,y,z-.025),(x-.039,y,z+.38),(x-.035,y,z+.54)],.187,7,caps=True)
    skin=(.58,.315,.18) if i%3 else (.28,.126,.069)
    for sign in sides:
        w.beam((x-.03,y+sign*.17,z+.45),(x+.07,y+sign*.19,z+.16),.117,.115)
        w.beam((x+.07,y+sign*.19,z+.16),(x+.26,y+sign*.113,z+.23),.095,.097)
    w.col(*skin)
    w.cyl(x,y,z+.51,z+.76,.109,8)
    box(w,skin,x+.105,y,z+.646,.039,.049,.043)
    w.col(*((.035,.023,.019) if i%2 else dust))
    w.m.tube([(x-.015,y,z+.708),(x-.023,y,z+.782)],.117,8,caps=True)


def axle(w,r,b,rail):
    # Rim, tyre, brake rotor and asymmetric highlights rotate as a rigid unit.
    for sign in sides:
        for i in range(12):
            def p(j,scale,off=0):
                a=j*math.pi/6
                return r*scale*math.cos(a),sign*(b+off),r*scale*math.sin(a)
            def band(a,u,c,v,colour):
                w.col(*colour)
                j,k=(i,i+1) if sign>0 else (i+1,i)
                w.quad(p(j,a,u),p(k,a,u),p(k,c,v),p(j,c,v))
            band(1,-.20,1,0,steel if rail else tyre)
            band(.68,0,1,0,dust if rail else tyre)
            band(.53,.012,.68,0,silver)
            band(.01,.015,.53,.012,steel if i%2 else ink)


def pantograph(w,roof,contact):
    for y in (-.31,.31):
        box(w,dust,0,y,roof+.076,.18,.18,.19)
        w.col(*red)
        w.beam((0,y,roof+.13),(1.05,y,(contact+roof)/2),.067,.081)
        w.beam((1.05,y,(contact+roof)/2),(-.12,y,contact-.07),.05,.05)
    box(w,ink,-.12,0,contact-.033,.16,1.78,.066)
    for s in sides:
        w.col(*steel)
        w.beam((-.12,.87*s,contact-.04),(-.12,1.11*s,contact-.22),.055,.046)


def train(w,g,k,cab,fine):
    rock=k==0
    fast=k==2
    b=(1.4,1.475,1.462)[k]
    h=(4.26,3.98,3.82)[k]
    L=(10.45,10.15,12.05)[k]
    end=L-((2.55,2.38,6.1)[k] if cab else 0)
    paint=(ink,blue,red)[k]
    belt=(yellow,(.95,.19,.01),silver)[k]
    door= (6.34,6.3,5.04 if cab else 8.92)[k]
    floor=.68 if not fast else 1.12
    bands=[(.96,1.88),(2.86,3.74)] if rock else [(1.64,2.76)]
    mid=(end-L)/2
    box(w,ink,mid,0,floor-.13,L+end,2*b-.1,.26)
    box(w,paint,mid,0,h-.23,L+end,2*b,.22)
    box(w,silver,mid,0,h-.075,L+end,2*b-.31,.15)
    for x in (-L+.06,end-.06):
        box(w,steel,x,0,(h+floor)/2,.12,2*b-.08,h-floor-.35)
        box(w,ink,x,0,1.91,.2,1.04,2.27)
    for side in sides:
        y=side*b
        for a,t in ((-L,-door-.74),(-door+.74,door-.74),(door+.74,end)):
            strip(w,silver,y,a,t,floor-.27,bands[0][0]-.13)
            strip(w,belt,y,a,t,bands[0][0]-.13,bands[0][0])
            for j,(lo,hi) in enumerate(bands):
                ceiling=bands[j+1][0] if j+1<len(bands) else h-.34
                strip(w,paint,y,a,t,hi,ceiling)
                n=max(1,round((t-a)/1.62))
                for i in range(n):
                    u=a+i*(t-a)/n
                    v=u+(t-a)/n
                    strip(w,ink,y,u,u+.11,lo,hi)
                    strip(g if fine else w,glaze,y,u+.11,v,lo,hi)
                    if fine:
                        strip(w,ink,y+side*.005,u,v,lo,lo+.056)
                        if v-u>1 and (i+j+side)%3:
                            occupant(w,(u+v)/2,side*(b-.43),(.46+1.93*j if rock else 1.08),i+j+side)
            if fine:
                for i in range(5):
                    u=a+.14+(t-a-.28)*w.rng.random()
                    strip(w,(.245,.19,.15),y*1.004,u,u+.019,floor-.18,floor+.15*w.rng.random())
        for x in (-door,door):
            strip(w,paint,y,x-.74,x+.74,floor+2.01,h-.34)
            if not fine: strip(w,red if fast else yellow,y,x-.74,x+.74,floor,floor+2.01)
            if fine:
                box(w,steel,x,y*.95,floor-.035,1.48,.21,.07)
                box(w,amber,x,y*1.005,floor+2.1,.16,.03,.052)
        if fine and not fast and side==(-1 if cab else 1):
            # Layered hand-drawn zigzag on the metal below the windows.
            for c,th in ((ink,.125),((.09,.53,.46),.065)):
                w.col(*c)
                points=[(-3,.5),(-2.2,.77),(-2.6,.48),(-1.85,.61),(-1.47,.78),(-1.6,.48),(-.94,.69),(-1.17,.49),(-.3,.55)]
                for (u,z),(v,t) in zip(points,points[1:]):
                    w.beam((u,y+side*(.04-th*.16),z),(v,y+side*(.04-th*.16),t),.017,th)
    for side in sides:
        y=side*(b+.011)
        if not fast:
            # Wrap the cab stripe under the side glass and lift on the shoulders.
            x=end if cab else end-.1
            if rock:
                strip(w,blue,y,-L,end,2.035,2.17)
                strip(w,yellow,y,-L,end,3.789,3.85)
            if cab:
                for c,z,th in ((blue,.07,.155),(yellow,.19,.075)):
                    w.col(*c)
                    w.beam((x-1.11,y,.82+z),(x,y,1.48+z),.034,th)
        else:
            strip(w,ink,y,-L,end,2.78,2.87)
        if fine:
            for at in (-door,door):
                for sign in sides:
                    box(w,ink,at+sign*.762,y,floor+.96,.038,.03,1.99)
            for x in (-5.35,-4.32,-3.29,-2.26,1.77,2.8,3.83):
                box(w,dust,x,side*(b-.24),.426,.97,.18,.218)
                box(w,ink,x,side*(b-.24),.422,.88,.198,.107)
    if rock: box(w,steel,0,0,2.29,11.1,2.7,.115)
    if fine:
        for x in (-3.55,2.25):
            occupant(w,x,.24,2.35 if rock else 1.05,int(x*4),True)
            box(w,steel,x+.28,.08,(h+floor)/2,.04,.04,h-floor-.43)
            box(w,steel,x,0,h+.115,2.1,1.74,.23)
            for i in range(9): box(w,ink,x-.83+i*.2,0,h+.24,.072,1.33,.025)
        for side in sides:
            for x in (-8,8):
                box(w,ink,x,0,.53,3.18,1.53,.39)
                box(w,dust,x,side*.92,.525,2.94,.14,.17)
                for j in (-1,1):
                    box(w,steel,x+j*.66,side*.96,.67,.34,.19,.22)
    else:
        for x in (-8,8): box(w,ink,x,0,.32,3.6,1.97,.64)
    if cab:
        # Long tapered ETR1000 snout, bluff chamfered Rock, or rounded Pop.
        rings=[]
        for t,width,top in ([(0,1,1),(.26,.99,.96),(.5,.91,.72),(.79,.73,.55),(.96,.45,.43),(1,.19,.37)] if fast else
                            [(0,1,1),(.42,.983,.98),(.77,.94,.87),(.98,.79,.53),(1,.62,.49)] if rock else
                            [(0,1,1),(.32,.998,.98),(.7,.967,.82),(.92,.9,.57),(1,.74,.535)]):
            x=end+(L-end)*t
            z=h*top
            r=b*width
            rings.append([(x,r*.75,.42),(x,r,.72),(x,r,1.08),(x,r*.99,1.20),
                          (x,r*.93,1.20+(z-1.20)*.4),(x,r*.75,z-.07),(x,r*.54,z)])
        # Layered nose shell. Windshield spans the sloping crown only.
        for j,(ra,rb) in enumerate(zip(rings,rings[1:])):
            window=j in ((1,2) if fast else (2,))
            for side in sides:
                def pt(r,i):
                    x,y,z=r[i]
                    return x,y*side,z
                shades=[ink,silver if not rock else blue,belt,red if fast else ink,
                        ink if window else paint,ink if window else paint]
                for i,col in enumerate(shades):
                    w.col(*col)
                    q=[pt(ra,i),pt(rb,i),pt(rb,i+1),pt(ra,i+1)]
                    w.quad(*(q if side<0 else q[::-1]))
                if not fast and j in (0,1):
                    w.col(*(yellow if rock else blue))
                    w.beam(pt(ra,5 if j==0 else 4),pt(rb,4 if j==0 else 2),.067,.109)
                if fine and window:
                    w.col(*silver)
                    w.beam(pt(ra,6),pt(rb,6),.033,.036)
            def crown(r,side):
                x,y,z=r[-1]
                return x,y*side,z
            w.col(*((.009,.028,.052,.96) if window else (red if fast or j==3 else paint)))
            w.quad(crown(ra,-1),crown(rb,-1),crown(rb,1),crown(ra,1))
            if window and fine:
                x,y,z=ra[-1]
                u,v,h=rb[-1]
                w.col(*ink)
                w.beam((x,0,z+.02),(u,0,h+.02),.048,.04)
                w.beam((u,-.85*v,h+.04),(u*.78+x*.22,.26*v,h*.78+z*.22+.04),.037,.039)
        face=rings[-1]
        for j,((x,y,z),(u,v,t)) in enumerate(zip(face,face[1:])):
            w.col(*[ink,silver,belt,red if fast else ink,red,paint][j])
            w.quad((x,-y,z),(x,y,z),(u,v,t),(u,-v,t))
        lamps(w,k,ink if fine else head,True)
        if not fast:
            box(w,ink,L,0,.84,.18,.78,.45)
            box(w,red,L+.12,0,.81,.21,.49,.236)
        if fine:
            for side in sides:
                for j in range(7):
                    box(w,ink,end-.83+.09*j,side*(b+.021),h-.37,.044,.035,.28)


def lamps(w,k,colour,housing=False):
    fast=k==2
    for side in sides:
        for j in (0,1):
            y=side*(1.4,1.475,1.462)[k]*((.33 if fast else .59)+j*.093)
            x=(10.45,10.15,12.05)[k]-(.34 if fast else .085)-j*.06
            z=1.365+.041*j
            if housing: box(w,ink,x,y,z,.266,.16,.177)
            if colour!=ink: box(w,colour,x+.148,y,z,.02,.104,.082)


def leaf(w,k,sign,cab):
    d=(6.34,6.3,5.04 if cab else 8.92)[k]
    b=(1.4,1.475,1.462)[k]+.032
    f=1.12 if k==2 else .68
    for x in (-d,d):
        m=x+sign*.37
        box(w,red if k==2 else yellow,m,b,f+1,.735,.048,2.0)
        box(w,ink,m,b+.028,f+1.35,.49,.015,.82)
        box(w,glaze,m,b+.039,f+1.35,.43,.01,.75)
        box(w,ink,m-sign*.342,b+.028,f+1,.031,.013,1.98)


# half length, half width, roof, wheelbase/2, tyre radius, livery
road=[
    (6,1.26,3.1,3.04,.49,white),
    (3.15,1.10,3.12,1.92,.36,red),
    (2.96,1.10,3.12,1.92,.36,red),
    (1.85,.82,1.52,1.19,.297,(.027,.24,.53,.52)),
    (2.23,.91,1.68,1.38,.35,(.42,.022,.018,.58)),
    (2.31,.91,1.51,1.39,.32,white),
    (2.95,1.015,2.52,1.87,.366,silver),
    (2.15,.887,1.43,1.3,.32,(.047,.062,.078,.68)),
    (1.85,.82,1.52,1.19,.297,(.65,.46,.17,.55)),
]


def motor(w,g,i,fine):
    l,b,h,d,r,c=road[i]
    bus=i==0
    tram=i in (1,2)
    van=i==6
    large=bus or tram
    cab=i!=2
    sill=1.03 if large else (.99 if van else h*.586)
    top=h-(.38 if large else .115)
    nose=.16 if large else (.74 if van else .93 if i in (4,5,7) else .67)
    taper=.34 if tram else .09 if bus else .48
    rear=-l+(.11 if large or van else .24 if i in (3,4,8) else .69)
    front=l-nose if cab else l-.12
    a=rear+(.05 if van or large else .32)
    e=front-taper if cab else front
    # Lower perimeter, kicked in at both bumpers.
    rings=[]
    for x,f in ((-l,.827),(-l+.078,.93),(-l+.21,1),(l-.34,1),(l-.095,.947),(l,.793)):
        if not fine and abs(f-.94)<.02: continue
        rings.append([(x,b*f*.94,.21),(x,b*f,.31),(x,b*f,sill*.73),
                      (x,b*f,sill-.067),(x,b*f*.965,sill-(.10 if x==l and not large else 0))])
    loft(w,rings,[ink,ink,blue if bus else c,c,c,c])
    tint=g if fine else w
    y0=b*.966
    y1=b*(.944 if large or van else .838)
    box(w,c,(a+e)/2,0,(top+h)/2,e-a,2*y1,h-top)
    for x,u,s in ((front,e,1),(rear,a,-1)):
        tint.col(*(c if van and s<0 else glaze))
        tint.quad((x,-s*y0,sill),(x,s*y0,sill),(u,s*y1,top),(u,-s*y1,top))
        if fine:
            for t in sides:
                w.col(*ink)
                w.beam((x,t*y0,sill),(u,t*y1,top),.093,.096)
    for s in sides:
        # Seal above the sliding panes, wheel arch lips, wipers, mouldings.
        if fine:
            w.col(*(ink if large else c))
            w.beam((a,s*y1,top),(e,s*y1,top),.085,.087)
            w.beam((rear,s*y0,sill),(front,s*y0,sill),.046,.048)
            for pos in (-d,d):
                for j in range(12):
                    def arch(k):
                        t=k*math.pi/12
                        return pos+(r+.046)*math.cos(t),s*(b+.025),r+(r+.046)*math.sin(t)
                    w.col(*ink)
                    w.beam(arch(j),arch(j+1),.072,.066)
            box(w,ink,0,s*b,.307,2*d-2*r,.075,.105)
            box(w,steel,0,s*b,.409,2*d-2*r,.021,.022)
            w.col(*ink)
            w.beam((front+.019,s*.74*y0,sill+.037),(front+.02-.15*taper,s*y0*.06,sill+(top-sill)*.15),.034,.03)
            if large:
                box(w,ink,(a+e)/2,s*y1,top+.033,e-a,.05,.077)
                box(w,red if tram else blue,0,s*(b+.006),sill-.13,2*l-.69,.028,.187)
                for j in range(5):box(w,amber,(j-2)*l*.36,s*b,.47,.085,.037,.048)
            elif i in (4,6,8):
                box(w,ink,(a+e)/2,.77*s*y1,h+.039,e-a,.057,.066)
        n=6 if bus else 3 if tram else 2
        for j in range(n):
            t=j/n
            u=(j+1)/n
            p=rear+(front-rear)*t
            q=rear+(front-rear)*u
            v=a+(e-a)*t
            m=a+(e-a)*u
            def pane(mesh,col,left,right,up,down):
                mesh.col(*col)
                pts=[(left,s*y0,sill),(right,s*y0,sill),(up,s*y1,top),(down,s*y1,top)]
                mesh.quad(*(pts if s<0 else pts[::-1]))
            pane(w,ink,p,p+.09,v+.09,v)
            pane(tint if not van or j else w,c if van and not j else glaze,p+.09,q,m,v+.09)
            if fine:
                if large and s<0 and j%2==0:
                    strip(w,ink,-b-.008,p+.14,q-.15,.32,sill)
                    strip(w,glaze,-b-.013,p+.24,q-.25,.46,sill-.06)
                    box(w,steel,(p+q)/2,-b-.016,1.48,.055,.033,2.34)
                if not large:
                    strip(w,ink,s*(b+.003),p,p+.018,.34,sill-.02)
                    box(w,steel,p+.24,s*b,sill-.118,.141,.029,.032)
        if fine:
            for j in range(2 if not large else n+1):
                x=e-.38-j*(e-a-.6)/(n if large else 1)
                if van and j or not large and j and i!=5 and s<0: continue
                occupant(w,x,s*(b-.36),(.78 if large else sill-.73),j+s,large and j==2)
            if cab:
                box(w,ink,front-.19,s*(b+.065),sill+.21,.16,.185,.275 if large else .105)
                box(w,steel,front-.278,s*(b+.065),sill+.21,.02,.15,.085)
        if not fine:
            for x in (-d,d): box(w,tyre,x,s*(b-.081),r,1.78*r,.19,1.93*r)
        if cab:
            box(w,head,l-.026,s*b*.665,sill*.68,.096,b*.31,.097)
            box(w,tail,-l+.009,s*b*.715,sill*.67,.073,.181,.18)
    if fine:
        # Reflectors and brake lamps are mounted at the ends, clear of the glass.
        for sign in sides:
            box(w,ink,l-.016,.65*sign*b,sill*.68,.103,b*.385,.164)
            box(w,head,l+.049,.65*sign*b,sill*.71,.043,b*.273,.073)
            box(w,amber,l+.045,.814*sign*b,sill*.691,.042,.058,.072)
            box(w,tail,-l-.02,.72*sign*b,sill*.73,.061,.16,.17)
        if not large:
            box(w,ink,l+.019,0,.626,.039,.68,.141)
            for z in (.587,.62,.653):box(w,steel,l+.043,0,z,.016,.65,.012)
        else:
            for j in range(10): box(w,ink,-l-.029,0,.44+.042*j,.017,1.28,.018)
    if large:
        box(w,steel,0,0,h+.1,2.56,1.37,.22)
        if cab:
            box(w,ink,e+.012,0,top+.138,.051,1.71,.258)
            for j in range(9):
                box(w,amber,e+.042,(j-4)*.125,top+.14,.023,.09,.064 if j%3 else .105)
        if tram:
            box(w,ink,-l+.021,0,1.57,.14,2.05,2.61)
            if fine:
                for j in range(4):box(w,steel,-l+.038+j*.086,0,1.54,.034,2.175,2.57)
    if i==5: box(w,amber,-.04,0,h+.093,.29,.45,.186)
    if fine:
        box(w,ink,l+.012,0,.4,.04,b*.85,.17)
        box(w,white,l+.038,0,.38,.015,.39,.091)
        for j in range(3): box(w,steel,l+.024,0,.49+j*.037,.035,b*.79,.016)


def build(out):
    far=W('traffic_far',(0,0))
    trains=W('trains',(0,0))
    street=W('traffic',(0,0))
    offsets=[]
    def record(w,start):
        offsets.append((start,len(w.m.v)-start))
    for i in range(6+len(road)):
        def vehicle(w,g,fine):
            if i<6: train(w,g,i//2,i%2,fine)
            else: motor(w,g,i-6,fine)
        w=trains if i<6 else street
        g=W('panes',(0,0))
        start=len(far.m.v)
        vehicle(far,None,False)
        record(far,start)
        start=len(w.m.v)
        vehicle(w,g,True)
        record(w,start)
        start=len(w.m.v)
        w.m.v.extend(g.m.v)
        record(w,start)
        for sign in sides:
            start=len(w.m.v)
            if i<6: leaf(w,i//2,sign,i%2)
            record(w,start)
        start=len(w.m.v)
        if i<6: axle(w,.43,.81,True)
        else: axle(w,road[i-6][4],road[i-6][1]+.035,False)
        record(w,start)
        start=len(w.m.v)
        if i<6 and i%2: lamps(w,i//2,head)
        elif i<6: pantograph(w,(4.26,3.98,3.82)[i//2],5.54)
        elif i==8: pantograph(w,3.12,5.48)
        record(w,start)
        start=len(w.m.v)
        if i<6 and i%2: lamps(w,i//2,tail)
        elif i<6:
            for j in range(5):
                w.col(.47,.78,1,1.95)
                w.beam((-.12,0,5.54),(-.21-j*.054,.31*math.sin(j*3.94),5.41+.24*math.cos(j)),.025,.035)
        record(w,start)
        print(i,[n//3 for _,n in offsets[-8:]])
    for w in (far,trains,street):
        w.m.write(str(out/(w.name+'.mesh')))
    (out/'traffic.bin').write_bytes(b''.join(struct.pack('>ii',*r) for r in offsets))
