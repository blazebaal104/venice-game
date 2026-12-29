"""Santa Lucia in ferrovia's local metres. Never write the front or its atlas."""
from pathlib import Path
import struct
from math import sin, cos, pi
from PIL import Image, ImageFont, ImageDraw
from west_hero import W, ASSETS, car, coach, tram
from meshlib import ISTRIAN_WORN, PLANKS

OUT = Path(ASSETS)/'rail'
OUT.mkdir(exist_ok=True)
floor = 3.34
ink = (.018,.034,.057)
warm = (.85,.65,.32)
brass = (.37,.23,.09)
stone = (.53,.50,.42)
rust = (.42,.05,.024)
teal = (.025,.19,.19)
light = (.88,.85,.73)


def save(w):
    print(w.name, len(w.m.v)//3)
    w.m.write(str(OUT/(w.name+'.mesh')))


def sign(w, text, x, y, z, width, height, side=-1, colour=light):
    """Ink runs on an opaque enamel panel. Side points towards the reader."""
    font = ImageFont.load_default(size=13)
    a,b,c,d = font.getbbox(text)
    im = Image.new('L',(c-a,d-b))
    ImageDraw.Draw(im).text((-a,-b),text,255,font=font)
    scale = min(height/im.height,width/im.width)
    def pt(i,j):
        return x-side*(i-im.width*.5)*scale, y, z+(.5*im.height-j)*scale
    w.col(*colour,1.56)
    for j in range(im.height):
        start = None
        for i in range(im.width+1):
            if i<im.width and im.getpixel((i,j))>96:
                if start is None: start=i
            elif start is not None:
                w.quad(pt(start,j+1),pt(i,j+1),pt(i,j),pt(start,j))
                start=None


def hall(fine):
    w=W('hall_detail' if fine else 'hall',(0,0))
    solids=[]
    def box(col,x,y,h,sx,sy,sz):
        if not fine and h-sz/2<2.1 and h+sz/2>.12:
            solids.append((x,y,sx/2,sy/2,h+sz/2))
        w.col(*col)
        w.box(x,y,floor+h,sx/2,sy/2,sz/2)
    if not fine:
        w.mat(ISTRIAN_WORN,.62,.62,.60)
        w.box(36,25.4,3.22,56.9,19.4,.12)
        # ramp meets the staggered buffer concourse
        w.quad((-20.9,44.8,3.34),(92.9,44.8,3.34),(92.9,54,2.92),(-20.9,49,2.92))
        w.col(.38,.37,.31)
        w.quad((-21,6,9.35),(-21,44.8,9.35),(93,44.8,9.35),(93,6,9.35))
        for x in range(-20,94,2): box(stone,x,25.4,5.91,.145,38.8,.2)
        for y in range(6,45,2): box(stone,36,y,5.91,114,.145,.2)
        for x in range(-14,93,10):
            w.col(*brass)
            solids.append((x,42.7,.52,.52,6))
            w.cyl(x,42.7,floor,9.35,.49,16)
            for h in (.2,1.05,1.16,5.7):
                w.steel_dark()
                w.cyl(x,42.7,floor+h,floor+h+.07,.525,16)
        for x in (4,46,87):
            box(ink,x,35,3.85,7,.21,1)
            sign(w,'BINARI  >',x,34.887,7.19,6,.47,colour=warm)
            sign(w,'USCITA',x,35.113,7.19,6,.47,1)
            for u in (-2,2): box(ink,x+u,35,5.1,.04,.04,1.56)
        for x in (-20.7,92.65): box(stone,x,25.5,3,.24,39,6)
    else:
        # Recessed display cabinets facing the central aisle. Fixtures sit inside the walls.
        for x,side in ((40,1),(53,-1)):
            for y in (18,21,27,30):
                box(ink,x,y,2.04,.09,2.58,3.76)
                box(teal,x+side*.05,y,2.18,.025,2.36,3.17)
                box((.84,.64,.34,1.54),x+side*.07,y,3.65,.025,2.26,.056)
                for k in range(3):
                    box(stone,x+side*.07,y,1.02+k*.87,.028,2.32,.052)
                    for j in range(4):
                        box((rust,brass,warm,ink)[(j+k+y)%4],x+side*.08,y+(j-1.5)*.51,
                            1.24+k*.87,.032,.31,.39)
        for i in range(9):
            for y in (10,38):
                box((.9,.85,.6,.6),5+9.4*i,y,5.78,4,.45,.08)
        for y in range(7,45,2): box((.15,.14,.12),36,y,.003,113,.025,.005)
        for x in range(-20,93,2): box((.16,.15,.13),x,25,.004,.025,38,.006)
        for x in range(-14,93,10):
            for k in range(24):
                a=k*pi/12
                box((.24,.135,.062),x+.49*cos(a),42.7+.49*sin(a),2.95,.056,.056,5.75)
        # Backlit fictional posters in the high frieze above the shops.
        for x,brand,col in ((18,'RIVA  /  1932',rust),(60,'LAGUNA  /  VETRO',teal),(75,'EDIZIONI  ISOLE',ink)):
            box(col,x,32.14,5.08,7.4,.08,1.08)
            sign(w,brand,x,32.2,floor+5.08,6.6,.46,1)
    # Two double-sided islands and the ticket office. Preserve the central sightline.
    for x,span,name,colour in [(-10,16,'BIGLIETTI',rust),(18,15,'CAFFE RIVA',teal),
                               (33,14,'VETRO',ink),(60,14,'LAGUNA',rust),
                               (75,15,'LIBRI',teal),(89,6,'WC',ink)]:
        if not fine:
            box(stone,x,24,2.92,span,1,5.84)
            for side in (-1,1):
                y=24+side*8
                box(colour,x,y,3.94,span,.22,1.02)
                sign(w,name,x,y+side*.12,floor+3.94,span*.82,.54,side)
                box((.17,.23,.24),x,y,5.08,span,.16,1.25)
                for k in range(5): box(ink,x+span*(k/4-.5),y,4.63,.085,.24,2.32)
                for k in (-1,1):
                    box(stone,x+k*(span/2-.11),24+side*4,2.9,.2,8,5.8)
                    box((.08,.14,.16),x+k*span*.32,y,1.75,span*.34,.13,3.5)
                if name!='WC':
                    box(colour,x,24+side*4,.51,span*.68,.95,1.02)
                    box(stone,x,24+side*4,1.08,span*.70,1.06,.12)
        else:
            for side in (-1,1):
                for h in (.5,1.1,1.7,2.3):
                    box(brass,x,24+side*.96,h,span*.8,.58,.07)
                    for k in range(11):
                        box((rust,teal,warm,stone)[(k+int(10*h))%4],x+(k-5)*span*.068,24+side*.98,h+.23,.42,.3,.38)
                for k in (-1,1):
                    box(ink,x+k*1.35,24+side*4,1.41,.61,.15,.5)
                    box(light,x+k*1.35,24+side*4.09,1.4,.52,.025,.36)
    if not fine:
        box(ink,46,24,4.14,8,.28,3.55)
        for x in (43,49): box(brass,x,24,5.94,.09,.09,.24)
        sign(w,'PARTENZE                        BIN.',46,23.84,8.85,7.3,.34,colour=warm)
        for k,(dest,number) in enumerate(zip(('VERONA','MILANO','TREVISO','ROMA','PADOVA','UDINE'),(13,10,16,8,20,6))):
            h=8.39-k*.43
            sign(w,dest,46.6,23.84,h,3.5,.265)
            sign(w,str(number),49.32,23.84,h,.7,.265,colour=warm)
        for x in (-16,-14,-12,-10,-8,-6):
            box(rust,x,13,.96,1.04,.74,1.92)
            box(ink,x,12.61,1.23,.84,.09,.74)
            box((.2,.43,.57),x,12.55,1.28,.65,.05,.42)
            box(ink,x,12.52,.62,.53,.2,.17)
            box(light,x,12.59,1.77,.68,.05,.09)
        for x in [9,20,31,61,72,83]:
            for y in (9,36):
                for u in (-1.25,1.25): box(ink,x+u,y,.22,.11,.52,.44)
                for k in range(5):
                    box(brass,x+(k-2)*.62,y,.46,.59,.56,.09)
                    box(brass,x+(k-2)*.62,y+.27,.78,.59,.09,.59)
                w.steel()
                solids.append((x+2.25,y,.32,.32,.92))
                w.cyl(x+2.25,y,floor,floor+.92,.32)
                w.glass()
                w.cyl(x+2.25,y,floor+.92,floor+.94,.23)
        for k in range(12): box(stone,-19,16+k*.34,.08*(k+1),2,.34,.16*(k+1))
        box(stone,-19,23,2,2.9,3.5,4)
        for u in (-.52,.52): box((.25,.27,.29),-19+u,21.2,1.3,1,.1,2.6)
        for x in range(8,90,8):
            box(ink,x,41,.55,.13,.15,1.1)
            box((.2,.42,.1),x,41,1.22,.34,.28,.5)
            box(ink,x,40.849,1.27,.23,.04,.13)
        for x in (4,46,87):
            w.col(*ink)
            w.m.tube([(x,35.1,8.35),(x,34.9,8.35)],.59,24)
            w.white()
            w.m.tube([(x,34.89,8.35),(x,34.88,8.35)],.53,24)
            w.steel_dark()
            for a in range(12):
                box(ink,x+.44*sin(a*pi/6),34.865,5.01+.44*cos(a*pi/6),.04,.02,.07)
            w.beam((x,34.85,8.35),(x+.28,34.85,8.54),.04,.04)
            box(ink,x,34.85,5.21,.04,.03,.4)
        with (OUT/'hall.bin').open('wb') as f:
            f.write(struct.pack('>i',len(solids)))
            for solid in solids:
                f.write(struct.pack('>5f',*solid))
    save(w)


def rolling(kind,low):
    w=W(kind+('_far' if low else ''),(0,0),low)
    body = (.35,.013,.012) if kind=="fast" else (.62,.63,.61)
    band = (.35,.013,.012) if kind=='fast' else (.03,.19,.34)
    # Half length 11.9 m. Leave true openings at both vestibules.
    w.steel_dark()
    w.box(0,0,.62,11.86,1.39,.12)
    w.col(*body)
    w.box(0,0,3.72,11.8,1.41,.14)
    for side in (-1,1):
        for x,dx in [(-10.31,1.5),(0,7.2),(10.31,1.5)]:
            w.col(*band)
            w.box(x,side*1.39,1.23,dx,.05,.51)
            w.col(*body)
            w.box(x,side*1.39,3.26,dx,.05,.33)
            if kind=='fast':
                w.col(.52,.54,.56,.47)
                w.box(x,side*1.445,1.32,dx,.012,.073)
            if low or x:
                w.col(.018,.031,.051,1.1)
                w.box(x,side*1.39,2.335,dx,.05,.595)
            else:
                w.col(.59,.51,.35,1.56)
                w.box(0,side*.95,3.54,7,.082,.043)
                for k in range(-4,5):
                    w.col(*ink)
                    w.box(1.78*k,side*1.39,2.335,.094,.05,.595)
                for k in range(-5,6):
                    w.col(*band)
                    w.box(k*1.24,side*.88,.99,.33,.41,.22)
                    w.box(k*1.24+.32,side*.88,1.37,.07,.41,.41)
        if low:
            w.col(*band)
            w.box(8*side,0,2.17,.81,1.41,1.43)
        w.col(*band)
        w.box(side*11.83,0,2.15,.08,1.38,1.48)
        w.glass()
        w.box(side*11.93,0,2.56,.025,1.19,.55)
        w.col(*ink)
        w.box(side*8.15,0,.425,1.98,1.1,.225)
        if not low:
            for u in (-1.24,1.24):
                w.steel()
                xx=side*8.15+u
                w.m.tube([(xx,-1.16,.42),(xx,1.16,.42)],.42,12)
            for u in (-.93,.93):
                w.col(.9,.85,.6,.6)
                w.box(side*11.94,u,1.45,.03,.19,.1)
            w.steel_dark()
            w.box(side*6,0,4,.96,.8,.14)
    save(w)


def nose(kind):
    # One end module, rotated at the opposite end of the formation.
    w=W(kind+'_cab',(0,0))
    express=kind=='fast'
    band=(.35,.013,.012) if express else (.03,.19,.34)
    length=5.1 if express else 1.15
    # z, extension beyond the gangway, half width
    layers=[(.49,.74,.96),(.86,1,1.17),(1.4,.94,1.26),(1.65,.91,1.28),
            (1.84,.85,1.28),(2.15,.74,1.25),(3.25,.25,1.12),(3.54,.12,1.02),(3.85,0,.91)]
    if express:
        # Rounded point, dipping belt and swept visor on the fast set.
        layers=[(.49,.81,.82),(.78,.97,1.05),(1.05,1,1.12),(1.21,.98,1.17),
                (1.36,.93,1.22),(1.82,.64,1.28),(3.18,.19,1.16),(3.44,.105,1.09),(3.85,0,.91)]
    def ring(layer):
        z,f,r=layer
        return [(11.77,-1.408,z)]+[(11.99+length*f*cos(a*pi/12),r*sin(a*pi/12),z) for a in range(-6,7)]+[(11.77,1.408,z)]
    for k,(bottom,top) in enumerate(zip(layers,layers[1:])):
        p,q=ring(bottom),ring(top)
        for j in range(len(p)-1):
            if k==5 and 1<=j<=12:
                w.glass()
            elif k==2 and j in (3,4,9,10):
                w.col(.9,.85,.6,.6)
            elif k==0:
                w.steel_dark()
            elif k==3 or (k==6 and not express):
                w.col(.59,.61,.6)
            else:
                w.col(*band)
            w.quad(p[j],p[j+1],q[j+1],q[j])
    w.steel_dark()
    if not express: w.box(12.04+length,0,.82,.16,.34,.15)
    save(w)


def vehicles():
    for k in ('fast','regional'):
        nose(k)
        for low in (False,True): rolling(k,low)
    for fn in (tram,coach,car):
        w=W(fn.__name__,(0,0))
        fn(w,0,0,0,0)
        save(w)
    w=W('collector',(0,0))
    w.steel_dark()
    for side in (-.39,.39):
        w.beam((-1,side,3.86),(.51,side,4.58),.08,.08)
        w.beam((.51,side,4.58),(-.54,side,5.37),.064,.064)
    w.beam((-.54,-1,5.4),(-.54,1,5.4),.065,.055)
    save(w)
    for signum in (-1,1):
        w=W('door'+str(signum),(0,0))
        for x in (-8,8):
            for y in (1.45,):
                w.col(.69,.32,.045)
                w.box(x+signum*.4,y,2.16,.4,.035,1.42)
                w.glass()
                w.box(x+signum*.4,y*1.03,2.47,.31,.02,.52)
        save(w)


def platforms():
    from west_hero import ST_PLATFORMS, station_frame, track, wire
    w=W('platforms',(0,0))
    # The west face of 14 fits between the rail and the Sala Blu wall.
    def point(u,d):
        p,t,n=station_frame(u)
        return p[0]+d*n[0]+1450,p[1]+d*n[1]-800
    walkway=[point(u,-28.97) for u in range(288,462,10)]
    w.deck(walkway,2.88,2.92,.94,top_mat=lambda:w.col(.335,.32,.295))
    w.col(.88,.63,.03)
    w.strip(walkway,1.02,.16,2.934)
    for u in range(300,457,14):
        px,py=point(u,-29.85)
        w.steel_dark()
        w.cyl(px,py,2.92,7.36,.1,8)
    w.deck(walkway,3.55,7.6,.24)
    # 1 Nord is a shorter track on the far side of the eastern platform.
    branch=[]
    for u in range(276,405,4):
        t=min(1.,(u-276)/48)
        branch.append(point(u,72.7+7.86*t*t*(3-2*t)))
    track(w,branch,2.1,flat_sleepers=True)
    wire(w,branch,lambda u:7.55)
    x,y=branch[-1]
    _,t,_=station_frame(404)
    from math import atan2
    w.col(*rust)
    w.box(x,y,2.83,.56,1.37,.64,atan2(t[1],t[0]))
    labels=['23' ,'21   20','19   18','17   16','15','13   12','11   10','9   8','7   6','5   4','3   2','1','14','1 NORD']
    for (off,width,start,end,covered),label in zip(ST_PLATFORMS+[(-28.97,2.88,288,457,True),(76.6,4.4,290,404,True)],labels):
        if covered:
            # Warm strips on both edges under the canopy, aligned with its supports.
            for u in range(start+4,end-10,14):
                for edge in (-1,1):
                    d=off+edge*(width*.5-.55)
                    a,b=point(u,d),point(u+6,d)
                    w.steel_dark()
                    w.beam((*a,7.53),(*b,7.53),.31,.14)
                    w.col(.9,.85,.6,.6)
                    w.beam((*a,7.42),(*b,7.42),.235,.095)
        p,t,n=station_frame(end-7)
        first=len(w.m.v)
        w.steel_dark()
        if covered:
            for u in (-.98,.98): w.cyl(u,0,6.32,8.48,.036,6)
        else:
            w.cyl(0,0,2.92,6.35,.067,8)
        w.col(.012,.036,.14)
        w.box(0,0,5.91,1.36,.083,.46)
        sign(w,label,0,-.091,5.91,2.36,.56)
        sign(w,label if label=='1 NORD' else '   '.join(label.split()[::-1]),0,.091,5.91,2.36,.56,1)
        # baggage trolley, nested tray and push bar
        w.steel()
        w.box(.5,3,3.16,.33,.51,.035)
        for a in (.21,.79):
            w.beam((a,3.41,3.14),(a,3.68,4.01),.04,.04)
            for b in (2.65,3.36):
                w.m.tube([(a-.03,b,3.03),(a+.03,b,3.03)],.103,7)
        w.col(*rust)
        w.box(.5,3.68,4.01,.31,.033,.035)
        # Small birds at the trolley, with a darker head and iridescent bib.
        for dx,dy in ((-.86,4.2),(-.38,4.68)):
            for h,r,col in ((.13,.098,(.21,.23,.26)),(.218,.061,(.025,.112,.12)),(.281,.053,ink)):
                w.col(*col)
                w.m.tube([(dx,dy,h+2.86),(dx,dy+.09,h+2.98)],r,6)
            w.col(*warm)
            w.box(dx,dy+.16,3.215,.024,.038,.015)
        for j in range(first,len(w.m.v)):
            x,y,z,a,b,c,*rest=w.m.v[j]
            w.m.v[j]=(p[0]+n[0]*(off+x)-t[0]*y+1450,p[1]+n[1]*(off+x)-t[1]*y-800,z,
                      n[0]*a-t[0]*b,n[1]*a-t[1]*b,c,*rest)
    save(w)


def winter():
    w=W('winter',(0,0))
    w.col(*brass)
    w.cyl(36,12,floor,4.1,.24)
    for k in range(5):
        h=4+k*.54
        r=1.36-.21*k
        for j in range(16):
            a=j*pi/8
            b=a+pi/8
            w.col(.016,.095+.014*(j%3),.04)
            w.tri((36+r*cos(a),12+r*sin(a),h),(36+r*cos(b),12+r*sin(b),h),(36,12,h+1.3))
            w.col(*(warm if j%2 else rust))
            w.box(36+r*cos(a),12+r*sin(a),h,.07,.07,.07)
    save(w)


if __name__=='__main__':
    winter()
    platforms()
    hall(False)
    hall(True)
    vehicles()
