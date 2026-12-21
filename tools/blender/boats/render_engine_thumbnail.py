import bpy,sys,struct,zlib,pathlib
from mathutils import Vector
src,out=sys.argv[sys.argv.index('--')+1:]
bpy.ops.object.select_all(action='SELECT');bpy.ops.object.delete(use_global=False)
vs=list(struct.iter_unpack('>12f',zlib.decompress(pathlib.Path(src).read_bytes())[4:]))
me=bpy.data.meshes.new('Engine');me.from_pydata([v[:3] for v in vs],[],[tuple(range(i,i+3)) for i in range(0,len(vs),3)]);me.update()
ob=bpy.data.objects.new('Engine',me);bpy.context.collection.objects.link(ob)
mats={};cowl=[]
for i,p in enumerate(me.polygons):
    k=tuple(round(x,3) for x in vs[i*3][8:])
    if k not in mats:
        m=bpy.data.materials.new(str(k));m.use_nodes=True; bs=m.node_tree.nodes.get('Principled BSDF');bs.inputs['Base Color'].default_value=(*k[1:],1);bs.inputs['Roughness'].default_value=.28;bs.inputs['Metallic'].default_value=.35
        me.materials.append(m);mats[k]=len(me.materials)-1
        if k in [(-1.75,.44,.455,.48),(-1.5,.4,.41,.43),(-1.7,.95,.95,.94)]:cowl.append(m)
    p.material_index=mats[k];p.use_smooth=True
def aim(o,target):o.rotation_euler=(Vector(target)-o.location).to_track_quat('-Z','Y').to_euler()
bpy.ops.object.camera_add(location=(-3.3,-2.8,1.3));cam=bpy.context.object;aim(cam,(-.35,0,0));cam.data.type='ORTHO';cam.data.ortho_scale=2.1
sc=bpy.context.scene;sc.camera=cam;sc.render.engine='CYCLES';sc.cycles.samples=128;sc.cycles.use_denoising=False;sc.render.resolution_x=144;sc.render.resolution_y=144;sc.render.resolution_percentage=100;sc.render.film_transparent=True;sc.render.image_settings.file_format='PNG';sc.render.image_settings.color_mode='RGBA'
for loc,power,size in [((-3,-3,4),450,4),((1,-1,3),300,3),((-1,3,1),250,2)]:
 bpy.ops.object.light_add(type='AREA',location=loc);l=bpy.context.object;l.data.energy=power;l.data.shape='DISK';l.data.size=size;aim(l,(-.35,0,0))
families = [('diesel',1,1)] if 'diesel' in src else [('compact',.90,.88),('mid',1,1),('large',1.10,1.13)]
for family,sx,sy in families:
 ob.scale=(sx,sy,1)
 palette = [('diesel',(.09,.24,.34))] if family=='diesel' else [('silver',(.52,.56,.61)),('black',(.045,.047,.052)),('white',(.88,.9,.93))]
 for name,color in palette:
  for m in cowl:m.node_tree.nodes.get('Principled BSDF').inputs['Base Color'].default_value=(*color,1)
  suffix=name if family=='diesel' else family+'_'+name
  sc.render.filepath=str(pathlib.Path(out)/(f'engine_thumb_{suffix}.png'));bpy.ops.render.render(write_still=True)
