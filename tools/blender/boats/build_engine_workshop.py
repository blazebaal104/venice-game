"""Generate workshop-only engine meshes. Input: repository high-detail outboard mesh;
output: split cowl/lower unit and modeled powerhead, propellers. Blender 4.x."""
import bpy, math, struct, zlib, sys, pathlib
from mathutils import Vector
src, out = sys.argv[sys.argv.index('--')+1:]
out=pathlib.Path(out); out.mkdir(parents=True,exist_ok=True)
def write(name, verts):
    data=struct.pack('>i',len(verts))+b''.join(struct.pack('>12f',*v) for v in verts)
    (out/(name+'.mesh')).write_bytes(zlib.compress(data,9))
data=zlib.decompress(pathlib.Path(src).read_bytes()); vs=list(struct.iter_unpack('>12f',data[4:]))
cowl=[]; base=[]
for i in range(0,len(vs),3):
    tri=vs[i:i+3]; m=tuple(round(x,3) for x in tri[0][8:])
    # All outer upper housing, seam and badge lift together; existing stainless prop is replaced.
    if m==(-1.85,.62,.63,.65) or (m==(-1.85,.88,.89,.91) and max(v[2] for v in tri)<-.6): continue
    (cowl if m in [(-1.75,.44,.455,.48),(-1.2,.05,.05,.055),(-1.7,.95,.95,.94)] and min(v[2] for v in tri)>.38 else base).extend(tri)
write('engine_cowl',cowl); write('engine_base',base)
bpy.ops.object.select_all(action='SELECT'); bpy.ops.object.delete(use_global=False)
def mat(name,c,gloss):
    m=bpy.data.materials.new(name); m.diffuse_color=(*c,1); m['gloss']=gloss; return m
alloy=mat('Cast aluminium',(.52,.54,.56),.48); dark=mat('Graphite casting',(.19,.21,.23),.24)
rubber=mat('Hose rubber',(.035,.039,.043),.13); steel=mat('Machined steel',(.72,.74,.77),.8)
brass=mat('Brass fittings',(.60,.43,.21),.55); copper=mat('Copper winding',(.55,.29,.12),.65)
plastic=mat('Harness connector',(.08,.09,.11),.3); red=mat('Red insulated wire',(.48,.045,.035),.28)
def finish(o,n,m,bevel=0):
    o.name=n; o.data.materials.append(m)
    if bevel:
        b=o.modifiers.new('Machined edges','BEVEL'); b.width=bevel; b.segments=2
        o.modifiers.new('Weighted normals','WEIGHTED_NORMAL')
    return o
def box(n,loc,dim,m,b=.008):
    bpy.ops.mesh.primitive_cube_add(size=1,location=loc); o=bpy.context.object; o.dimensions=dim
    bpy.ops.object.transform_apply(location=False,rotation=False,scale=True); return finish(o,n,m,b)
def cyl(n,loc,r,h,m,axis=(0,0,1),verts=24):
    bpy.ops.mesh.primitive_cylinder_add(vertices=verts,radius=r,depth=h,location=loc)
    o=bpy.context.object; o.rotation_euler=Vector(axis).to_track_quat('Z','Y').to_euler()
    for p in o.data.polygons:p.use_smooth=len(p.vertices)==4
    return finish(o,n,m)
def hose(n,pts,r,m):
    cu=bpy.data.curves.new(n,'CURVE'); cu.dimensions='3D'; cu.resolution_u=10; cu.bevel_depth=r; cu.bevel_resolution=3
    sp=cu.splines.new('BEZIER'); sp.bezier_points.add(len(pts)-1)
    for p,co in zip(sp.bezier_points,pts):p.co=co;p.handle_left_type=p.handle_right_type='AUTO'
    o=bpy.data.objects.new(n,cu); bpy.context.collection.objects.link(o);o.data.materials.append(m)
def export(name):
    dg=bpy.context.evaluated_depsgraph_get(); verts=[]
    for o in bpy.context.scene.objects:
        if o.type not in ('MESH','CURVE'):continue
        ev=o.evaluated_get(dg); me=ev.to_mesh(); me.transform(o.matrix_world);me.calc_loop_triangles()
        for t in me.loop_triangles:
            m=me.materials[t.material_index]; c=m.diffuse_color[:3]; gloss=m['gloss']
            for li in t.loops:
                p=me.vertices[me.loops[li].vertex_index].co; n=me.corner_normals[li].vector
                verts.append((*p,*n,0,0,-1-gloss,*c))
        ev.to_mesh_clear()
    write(name,verts)
# Fixed splined shaft stays attached when the propeller and its locking nut are removed.
cyl('Prop shaft bearing',(-.50,0,-.655),.04,.055,alloy,(1,0,0))
cyl('Prop shaft',(-.605,0,-.655),.022,.222,steel,(1,0,0),32)
for i in range(12):
    a=math.tau*i/12
    box('Shaft spline',(-.621,.022*math.cos(a),-.655+.022*math.sin(a)),(.165,.004,.004),steel,.0006)
for i in range(7):
    cyl('Thread crest',(-.70+i*.004,0,-.655),.024,.0025,steel,(1,0,0),24)
export('_shaft')
shaft=struct.iter_unpack('>12f',zlib.decompress((out/'_shaft.mesh').read_bytes())[4:])
base.extend(shaft);write('engine_base',base);(out/'_shaft.mesh').unlink()
bpy.ops.object.select_all(action='SELECT');bpy.ops.object.delete(use_global=False)
# Vertical-crankshaft marine four-stroke silhouette, within original cowl envelope.
# Separate the top of the crankcase from the cylinder block's z=.670 deck.
box('Crankcase',(-.40,0,.49),(.35,.25,.39),alloy,.025)
box('Cylinder block',(-.56,0,.51),(.22,.30,.32),dark,.018)
box('Cylinder head',(-.68,0,.51),(.12,.29,.31),alloy,.013)
box('Cam cover',(-.758,0,.51),(.048,.23,.27),dark,.012)
for z in [.41,.48,.55,.62]:
    box('Cast cooling rib port',(-.55,-.155,z),(.21,.025,.014),alloy,.003)
    box('Cast cooling rib starboard',(-.55,.155,z),(.21,.025,.014),alloy,.003)
    for y in [-.12,.12]:cyl('Head bolt',(-.787,y,z),.012,.012,steel,(1,0,0),6)
    cyl('Spark plug boot',(-.66,.15,z),.019,.06,rubber,(0,1,0))
    hose('Ignition lead',[(-.66,.18,z),(-.58,.20,z+.02),(-.45,.17,.64)],.006,red)
# Additional casting ribs, sealed coil terminals, clamps and a ribbed ventilation cover.
for z in (.425,.465,.505,.545,.585,.625):
    box('Cam cover cast stiffener',(-.786,0,z),(.009,.17,.009),dark,.002)
for y in (-.086,.086):
    for z in (.397,.638):
        cyl('Cam cover fastener',(-.795,y,z),.009,.008,steel,(1,0,0),8)
for z in (.44,.51,.58,.65):
    box('Coil connector',(-.63,.163,z),(.055,.027,.028),plastic,.004)
    cyl('Hose clip screw',(-.575,.20,z-.007),.004,.012,steel,(0,1,0),10)
for x in (-.62,-.52,-.42):
    box('Crankcase casting rib',(x,.13,.43),(.015,.022,.09),alloy,.003)
cyl('Flywheel',(-.39,0,.72),.135,.045,steel)
cyl('Flywheel hub',(-.39,0,.754),.043,.035,dark)
for i in range(12):
    a=math.tau*i/12;cyl('Flywheel fastener',(-.39+.10*math.cos(a),.10*math.sin(a),.75),.009,.012,steel,verts=6)
cyl('Starter motor',(-.22,.13,.54),.047,.18,dark)
cyl('Starter solenoid',(-.19,.13,.66),.027,.058,steel)
box('Injector rail',(-.56,-.1585,.53),(.025,.025,.27),steel)
for z in [.43,.50,.57,.64]:cyl('Fuel injector',(-.56,-.17,z),.012,.07,brass,(0,1,0),12)
box('Intake plenum',(-.49,-.18,.49),(.14,.055,.25),plastic,.014)
for z in [.42,.49,.56,.63]:
    hose('Intake runner',[(-.46,-.18,z),(-.38,-.16,z),(-.35,-.10,z)],.025,plastic)
hose('Fuel supply',[(-.57,-.16,.41),(-.30,-.18,.39),(-.21,-.12,.43)],.011,rubber)
hose('Coolant hose',[(-.63,.13,.37),(-.50,.19,.41),(-.34,.19,.58),(-.28,.09,.63)],.016,rubber)
hose('Main harness',[(-.24,-.12,.43),(-.16,-.11,.53),(-.22,.02,.66),(-.44,.14,.64)],.012,rubber)
for x in [-.64,-.50,-.36,-.22]:
    for y in [-.12,.12]:cyl('Mount bolt',(x,y,.36),.012,.025,steel,verts=6)
export('engine_powerhead')
# Individual modules with independent mating surfaces, no stacked coplanar faces.
def clear():
    bpy.ops.object.select_all(action='SELECT'); bpy.ops.object.delete(use_global=False)
anodized=mat('Anodized titanium blue',(.09,.24,.35),.64)
black=mat('Glass filled nylon',(.055,.067,.078),.25)
zinc=mat('Zinc plated fastener',(.62,.65,.69),.65)
for sport in (False,True):
    clear()
    case=anodized if sport else dark
    box('ECU mounting plate',(-.275,-.149,.55),(.155,.018,.193),steel,.005)
    box('Sealed ECU casting',(-.275,-.181,.55),(.136,.047,.169),case,.009)
    box('Gasket',(-.275,-.206,.55),(.126,.004,.156),rubber,.001)
    for i in range(6):
        box('Extruded heat sink fin',(-.329+i*.0215,-.218,.55),(.009,.022,.126),case if sport else alloy,.002)
    for x in (-.331,-.219):
        for z in (.477,.623):
            cyl('Captive Torx bolt',(x,-.213,z),.006,.011,zinc,(0,1,0),12)
    box('Weatherproof connector',(-.275,-.182,.452),(.096,.039,.025),black,.004)
    for i in range(10):
        box('Connector contact',(-.315+i*.0088,-.186,.4385),(.003,.01,.005),brass,.0006)
    export('engine_ecu_'+('sport' if sport else 'stock'))
    clear()
    # Water-jacket exhaust manifold: separate from cam cover, aft-starboard.
    metal=steel if sport else dark
    for z in (.43,.49,.55,.61):
        hose('Exhaust runner',[(-.67,.11,z),(-.72,.17,z),(-.72,.205,z-.025),(-.66,.22,z-.045)],.022 if sport else .018,metal)
    cyl('Water jacket collector',(-.65,.212,.49),.042,.25,metal)
    for z in (.364,.616):
        cyl('Machined flange',(-.65,.212,z),.052,.014,alloy)
        for a in range(6):
            aa=a*math.tau/6;cyl('Flange nut',(-.65+.043*math.cos(aa),.212+.043*math.sin(aa),z+.009),.006,.009,zinc,verts=6)
    hose('Outlet elbow',[(-.65,.21,.36),(-.60,.19,.32),(-.53,.14,.31)],.031,metal)
    export('engine_exhaust_'+('sport' if sport else 'stock'))
clear()
for y in (-.20,.20):
    box('Hydraulic jack plate outer rail',(-.03,y,.09),(.11,.065,.37),anodized,.008)
    box('Sliding stainless guide',(.045,y,.09),(.028,.045,.30),steel,.004)
    for z in (-.045,.22):
        cyl('Transom mounting bolt',(.07,y,z),.013,.028,zinc,(1,0,0),6)
box('Jack plate cross member',(-.008,0,-.055),(.11,.36,.065),anodized,.008)
cyl('Hydraulic ram body',(-.045,0,.055),.044,.18,dark)
cyl('Polished hydraulic piston',(-.045,0,.197),.022,.11,steel)
hose('Pressure line',[(-.045,.038,.03),(-.10,.12,.02),(-.09,.18,.11)],.010,rubber)
export('engine_jack')
for n in [3,4,5]:
    bpy.ops.object.select_all(action='SELECT'); bpy.ops.object.delete(use_global=False)
    cyl('Propeller hub',(-.62,0,-.655),.055,.16,steel,(1,0,0))
    cyl('Prop nut',(-.712,0,-.655),.026,.028,steel,(1,0,0),6)
    for i in range(n):
        a=math.tau*i/n; vertices=[]; faces=[]
        steps=12; chords=8
        for side in [-1,1]:
            for j in range(steps+1):
                t=j/steps; radius=.049+.137*t; width=.043*math.sin(math.pi*(.10+.86*t))
                for k in range(chords+1):
                    u=k/chords-.5; tang=.025*t*t+u*width*2
                    xx=-.62+.04*t+u*width*.85+side*.004*math.sin(math.pi*(k+.3)/(chords+.6))
                    vertices.append((xx,radius*math.cos(a)-tang*math.sin(a),-.655+radius*math.sin(a)+tang*math.cos(a)))
        stride=chords+1; layer=(steps+1)*stride
        for j in range(steps):
            for k in range(chords):
                q=j*stride+k; f=(q,q+1,q+1+stride,q+stride);faces.extend([f,tuple(v+layer for v in reversed(f))])
        for j in range(steps):
            for k in [0,chords]:
                q=j*stride+k;faces.append((q,q+stride,q+stride+layer,q+layer))
        for j in [0,steps]:
            for k in range(chords):
                q=j*stride+k;faces.append((q,q+1,q+1+layer,q+layer))
        me=bpy.data.meshes.new('Blade'); me.from_pydata(vertices,[],faces);me.update()
        ob=bpy.data.objects.new('Twisted blade',me);bpy.context.collection.objects.link(ob);me.materials.append(steel)
        for p in me.polygons:p.use_smooth=True
    export('engine_prop'+str(n))
# Compact marine diesel assembly; not an outboard with its cowl removed.
bpy.ops.object.select_all(action='SELECT'); bpy.ops.object.delete(use_global=False)
blue=mat('Marine diesel cast blue',(.09,.24,.34),.35)
box('Diesel block',(-.42,0,.24),(.64,.36,.38),blue,.025)
box('Sump',(-.42,0,.01),(.65,.39,.10),dark,.018)
box('Cylinder head',(-.42,0,.48),(.60,.33,.13),alloy,.013)
box('Rocker cover',(-.42,0,.59),(.57,.28,.10),blue,.02)
for x in [-.67,-.51,-.35,-.19]:
    for y in [-.14,.14]:
        cyl('Cylinder bolt',(x,y,.645),.013,.018,steel,verts=6)
    cyl('Injector',(x,-.15,.52),.019,.10,steel,(0,1,0))
    hose('High pressure pipe',[(x,-.18,.52),(x,-.25,.58),(x,-.24,.35)],.008,steel)
    box('Block strengthening rib',(x,.18,.23),(.024,.035,.28),blue,.005)
box('Fuel injection pump',(-.44,-.24,.29),(.34,.10,.135),alloy,.014)
cyl('Heat exchanger',(-.44,.22,.46),.065,.51,alloy,(1,0,0))
for x in [-.69,-.19]:cyl('Exchanger end cap',(x,.22,.46),.075,.035,blue,(1,0,0))
hose('Wet exhaust',[(-.67,.22,.46),(-.76,.22,.53),(-.82,.12,.43),(-.85,.1,.26)],.044,rubber)
hose('Seawater supply',[(-.20,.22,.45),(-.10,.23,.33),(-.14,.18,.12)],.018,rubber)
cyl('Alternator',(-.10,-.17,.30),.056,.13,alloy,(1,0,0))
cyl('Crank pulley',(-.07,0,.12),.075,.025,steel,(1,0,0))
cyl('Alternator pulley',(-.025,-.17,.30),.039,.02,dark,(1,0,0))
hose('Drive belt',[(-.025,0,.045),(-.025,-.205,.27),(-.025,-.17,.34),(-.025,.07,.15),(-.025,0,.045)],.008,rubber)
cyl('Bell housing',(-.80,0,.18),.17,.15,blue,(1,0,0))
box('Marine gearbox',(-.92,0,.16),(.23,.24,.20),dark,.022)
cyl('Output coupling',(-1.07,0,.16),.065,.08,steel,(1,0,0))
for y in [-.22,.22]:
    box('Mounting rail',(-.39,y,.01),(.69,.055,.05),steel,.008)
    for x in [-.68,-.10]:
        cyl('Rubber isolation mount',(x,y,-.04),.048,.09,rubber)
export('engine_diesel')
