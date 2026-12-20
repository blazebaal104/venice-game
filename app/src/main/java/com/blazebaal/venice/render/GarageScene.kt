package com.blazebaal.venice.render

import com.blazebaal.venice.core.GarageSequence
import com.blazebaal.venice.core.GarageSites
import android.opengl.GLES30.GL_TRIANGLES
import kotlin.math.*

/** Only shops near the camera acquire GL meshes. Motion uses rigid transforms; the
 * lightweight sling rig is updated in its one small vertex buffer while lifting. */
class GarageScene {
    private class Kit(val building:Mesh,val shutter:Mesh,val gantry:Mesh,val workers:Array<Mesh>)
    private val kits=arrayOfNulls<Kit>(3)
    private var shader:Program?=null
    private var straps:DynMesh?=null
    private var oldZ=Float.NaN
    private var oldRig=Float.NaN
    private var oldHalf=Float.NaN
    private var oldBeam=Float.NaN

    fun dropContext() { kits.fill(null); shader=null; straps=null; oldZ=Float.NaN }
    private fun mesh(a:FloatArray) = Mesh(a,10,intArrayOf(3,3,4))
    private fun kit(n:Int):Kit= kits[n] ?: Kit(mesh(GarageMeshes.building(n)),
        mesh(GarageMeshes.shutter(n)),mesh(GarageMeshes.carriage(n)),
        Array(4) { mesh(GarageMeshes.worker(n,sin(it*(PI/2)).toFloat()*.13f)) }).also { kits[n]=it }

    fun draw(vp:FloatArray,mirror:FloatArray,reflection:Boolean,camX:Float,camY:Float,camZ:Float,time:Float,
             sun:FloatArray,sky:FloatArray,dir:FloatArray,fog:FloatArray,tone:Float,fogStart:Float,fogEnd:Float,
             frame:GarageSequence.Frame?) {
        for(o in GarageSites.workshops) {
            val site=o.entry
            if (abs(camX-site.doorX)>165f || abs(camY-site.doorY)>165f) continue
            val k=kit(o.shell)
            val p=shader ?: Program(VS,FS,"garage-preview").also{shader=it}
            val active=frame?.takeIf{it.site?.id==site.id}
            val light=active?.insideLighting?:0f
            p.use(); p.mat4("vp",vp);p.mat4("mir",mirror);p.vec3("dir",dir)
            p.vec3("cam",camX,camY,camZ)
            p.vec3("sun",sun[0]*tone,sun[1]*tone,sun[2]*tone)
            p.vec3("sky",sky[0]*tone,sky[1]*tone,sky[2]*tone)
            p.vec3("fog",fog[0]*tone,fog[1]*tone,fog[2]*tone)
            p.vec2("range",fogStart,fogEnd);p.f("scale",tone)
            p.f("inLight",light);p.f("mirrorPass",if(reflection)1f else 0f)
            fun place(d:Float=0f,a:Float=0f,z:Float=0f,h:Float=site.insideHeading,zScale:Float=1f) {
                p.vec3("origin",o.x(d,a),o.y(d,a),z);p.vec2("basis",cos(h),sin(h));p.f("zScale",zScale)
            }
            place();k.building.draw()
            val door=active?.shutter?:0f
            if(door<.995f) {
                place(z=GarageMeshes.MOUTH_TOP*door,zScale=1f-door)
                k.shutter.draw()
            }
            if(reflection || abs(camX-site.doorX)>60f || abs(camY-site.doorY)>60f)continue
            val pose=active?.pose
            val berth=site.berthDepth
            val d=if((active?.sling?:0f)>.001f && pose!=null)site.depth(pose.x,pose.y) else berth
            place(d);k.gantry.draw()
            if(active!=null && pose!=null && active.sling>.001f) {
                val m=straps ?: DynMesh(10,intArrayOf(3,3,4),7200).also{straps=it}
                if(oldZ!=active.liftMeters || oldRig!=active.sling || oldHalf!=pose.halfLength || oldBeam!=pose.halfBeam){
                    val v=GarageMeshes.sling(pose.halfLength,pose.halfBeam,active.liftMeters,active.sling)
                    m.upload(v,v.size); oldZ=active.liftMeters;oldRig=active.sling;oldHalf=pose.halfLength;oldBeam=pose.halfBeam
                }
                place(d,site.lateral(pose.x,pose.y));m.draw(GL_TRIANGLES)
            }
            // Ground crew walk only on the two dry decks and pause behind the stripe to watch the lift.
            for(i in 0..1) {
                val t=time*(if(i==0).52f else .45f)+o.shell*1.40f+i*2.35f
                val watching=active?.insideLighting?.let{it>.95f}==true
                val longitudinal=if(watching) 9.0f+5.6f*i else 10.1f+sin(t)*5.5f
                val side=if(i==0)-4.96f else 5.03f
                val h=site.insideHeading+(if(watching){if(i==0)1.571f else -1.571f} else if(cos(t)>0f)0f else 3.142f)
                place(longitudinal,side,1.14f,h)
                k.workers[if(watching)0 else (time*7f+i*2).toInt() and 3].draw()
            }
        }
    }

    private companion object {
        const val VS="""#version 300 es
layout(location=0) in vec3 pos; layout(location=1) in vec3 norm; layout(location=2) in vec4 color;
uniform mat4 vp,mir; uniform vec3 origin; uniform vec2 basis; uniform float zScale;
out vec3 w,n,local; out vec4 paint;
vec2 rotate(vec2 p){return vec2(basis.x*p.x-basis.y*p.y,basis.y*p.x+basis.x*p.y);}
void main(){local=pos; w=origin+vec3(rotate(pos.xy),pos.z*zScale); n=vec3(rotate(norm.xy),norm.z);paint=color;gl_Position=vp*mir*vec4(w,1.);}
"""
        const val FS="""#version 300 es
precision highp float;
in vec3 w,n,local; in vec4 paint;
uniform vec3 cam,dir,sun,sky,fog; uniform vec2 range; uniform float scale,inLight,mirrorPass;
out vec4 outColor;
void main(){
 if(mirrorPass>.5 && w.z<-.03) discard;
 vec3 normal=normalize(gl_FrontFacing?n:-n);
 float nd=clamp(dot(normal,dir),0.,1.);
 vec3 daylight=sky*(.78+.22*max(0.,normal.z))+sun*nd*.76;
 vec3 d=vec3(11.9,0.,6.15)-local;
 vec3 inside=vec3(.39,.42,.46)+vec3(1.,.88,.70)*max(.21,dot(normal,normalize(d)))*9.0/(4.0+dot(d,d));
 float grain=fract(sin(dot(floor(local*11.),vec3(12.23,63.31,26.61)))*4375.1);
 float lit=clamp(inLight*smoothstep(.15,4.,local.x),0.,1.);
 vec3 c=paint.rgb*(.95+.10*grain)*mix(daylight,inside*scale,lit)+paint.rgb*paint.a*scale;
 float haze=smoothstep(range.x,max(range.x+8.,range.y),length(cam-w));
 outColor=vec4(mix(c,fog,haze),1.);
}
"""
    }
}
