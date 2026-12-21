package com.blazebaal.venice.core

import kotlin.math.*

/** World-space AABB in local coordinates. Include the actual vertices, not only the owner tile. */
class CityBounds(val v: FloatArray) {
    constructor(x0:Float,y0:Float,z0:Float,x1:Float,y1:Float,z1:Float):this(floatArrayOf(x0,y0,z0,x1,y1,z1))
    fun include(x:Float,y:Float,z:Float) {
        v[0]=min(v[0],x); v[1]=min(v[1],y); v[2]=min(v[2],z)
        v[3]=max(v[3],x); v[4]=max(v[4],y); v[5]=max(v[5],z)
    }
    fun include(b:FloatArray,i:Int=0) { include(b[i],b[i+1],b[i+2]); include(b[i+3],b[i+4],b[i+5]) }
    fun distance2(x:Float,y:Float):Float {
        val dx=max(0f,max(v[0]-x,x-v[3])); val dy=max(0f,max(v[1]-y,y-v[4]))
        return dx*dx+dy*dy
    }
    fun copy()=CityBounds(v.copyOf())
}

/** Conservative clip-space frustum (column-major GL). No allocations per test.
 * Scaling clip W widens the side planes without shifting the real camera/projection.
 * Keep the far plane out: fog/distance policy is independent of CPU frustum culling. */
class CityFrustum {
    private val planes = FloatArray(20)
    fun set(vp:FloatArray, padding:Float=1f) {
        for (k in 0..4) {
            val r=k/2; val sign=if (k%2==0) 1f else -1f
            val w=if(k<4) max(1f,padding) else 1f
            val a=w*vp[3]+sign*vp[r]; val b=w*vp[7]+sign*vp[4+r]
            val c=w*vp[11]+sign*vp[8+r]; val d=w*vp[15]+sign*vp[12+r]
            val inv=1f/max(sqrt(a*a+b*b+c*c),1e-6f)
            val i=k*4
            planes[i]=a*inv; planes[i+1]=b*inv; planes[i+2]=c*inv; planes[i+3]=d*inv
        }
    }
    fun box(x0:Float,y0:Float,z0:Float,x1:Float,y1:Float,z1:Float,margin:Float=0.5f):Boolean {
        var i=0
        while(i<planes.size) {
            val a=planes[i]; val b=planes[i+1]; val c=planes[i+2]
            if(a*(if(a>=0f)x1 else x0)+b*(if(b>=0f)y1 else y0)+c*(if(c>=0f)z1 else z0)+planes[i+3] < -margin) return false
            i+=4
        }
        return true
    }
    fun box(bounds:CityBounds,ox:Float,oy:Float,margin:Float=0.5f):Boolean {
        val v=bounds.v
        return box(ox+v[0],oy+v[1],v[2],ox+v[3],oy+v[4],v[5],margin)
    }
    fun sphere(x:Float,y:Float,z:Float,r:Float):Boolean {
        var i=0
        while(i<planes.size) {
            if(planes[i]*x+planes[i+1]*y+planes[i+2]*z+planes[i+3] < -r-0.5f) return false
            i+=4
        }
        return true
    }
    companion object {
        /** Predict about 100 ms of rotation, with a fixed modest guard band at rest. */
        fun padding(turnRadians:Float,seconds:Float):Float =
            1.05f+(abs(turnRadians)/max(seconds,0.008f)*0.10f).coerceIn(0f,0.25f)
    }
}
