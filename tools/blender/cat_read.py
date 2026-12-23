"""the cat out of its glb: rest mesh, weights, skeleton (bind and as it sits) -> cat.npz"""
import bpy,numpy as np
from mathutils import Matrix
bpy.ops.wm.read_factory_settings(use_empty=True); bpy.ops.import_scene.gltf(filepath='/tmp/md/glb/a503ae2a7bdd43ada7f3bea3ae0a523f.glb',merge_vertices=True)
arm=[o for o in bpy.data.objects if o.type=='ARMATURE'][0]; B=list(arm.data.bones); ix={b.name:i for i,b in enumerate(B)}; par=[ix[b.parent.name] if b.parent else -1 for b in B]
rest=np.array([arm.matrix_world@b.matrix_local for b in B]); sit=np.array([arm.matrix_world@arm.pose.bones[b.name].matrix for b in B]); out=dict(names=np.array([b.name for b in B]),par=np.array(par),rest=rest,sit=sit)
for nm,goal in (('Object_8',6400),('Object_7',2600),('Object_45',420),('Object_47',420)):
    o=bpy.data.objects[nm]; o.modifiers.clear(); bpy.context.view_layer.objects.active=o; bpy.ops.object.select_all(action='DESELECT'); o.select_set(True)
    o.parent=None; o.data.calc_loop_triangles(); n=len(o.data.loop_triangles)
    if n>goal: d=o.modifiers.new('d','DECIMATE'); d.ratio=goal/n; d.use_collapse_triangulate=True; bpy.ops.object.modifier_apply(modifier='d')
    bpy.ops.mesh.customdata_custom_splitnormals_clear(); bpy.ops.object.shade_smooth(); me=o.data; me.calc_loop_triangles(); V=np.array([v.co for v in me.vertices]); W=np.zeros((len(V),len(B)),np.float32); gn=[g.name for g in o.vertex_groups]
    for v in me.vertices:
        for g in v.groups: W[v.index,ix[gn[g.group]]]=g.weight
    W/=np.maximum(1e-6,W.sum(1,keepdims=True)); T=np.array([t.loops for t in me.loop_triangles]).ravel(); vi=np.array([me.loops[l].vertex_index for l in T]); uv=np.array([me.uv_layers.active.data[l].uv for l in T]); print(nm,len(T)//3,V.min(0),V.max(0))
    out[nm+'_v']=V; out[nm+'_w']=W; out[nm+'_t']=vi; out[nm+'_uv']=uv; out[nm+'_n']=np.array([v.normal for v in me.vertices])
np.savez('/tmp/md/cat.npz',**out)
