package com.blazebaal.venice.core

import java.nio.ByteBuffer
import kotlin.math.*

/** Lower-resolution continuation of the free wake. The stern depression, short crests and
 * aerated prop wash still live only in the fine field. Two-metre cells carry the larger
 * swells outside it without increasing the cost of the high-resolution simulation. */
internal object FarWake {
    const val N = 112
    const val CELL = 2f
    const val SIZE = N*CELL
    const val BLEND_IN = 39f
    const val BLEND_OUT = 54f
    private val height = FloatArray(N*N)
    private val speed = FloatArray(N*N)
    private val land = ByteArray(N*N)
    private val decay = FloatArray(N*N) {
        val x = it%N; val y = it/N
        val edge = min(min(x,N-1-x),min(y,N-1-y))
        val t = max(0f,1f-edge/12f)
        0.993f-0.36f*t*t
    }
    var ox = Float.NaN; private set
    var oy = Float.NaN; private set
    val ready get() = ox.isFinite()

    fun clear() {
        height.fill(0f); speed.fill(0f); land.fill(0)
        ox = Float.NaN; oy = Float.NaN
    }

    private fun shift(a: FloatArray, dx: Int, dy: Int) {
        val left = max(0,-dx); val right = min(N,N-dx)
        for (row in 0 until N) {
            val y = if (dy<0) N-1-row else row
            val i = y*N
            if (y+dy !in 0 until N) a.fill(0f,i,i+N)
            else {
                val src = i+dy*N+dx
                a.copyInto(a,i+left,src+left,src+right)
                a.fill(0f,i,i+left); a.fill(0f,i+right,i+N)
            }
        }
    }

    fun begin(cx: Float, cy: Float, world: WorldMap?) {
        val nx = cx-SIZE*0.5f
        val ny = cy-SIZE*0.5f
        if (!ready || abs(nx-ox)>=SIZE || abs(ny-oy)>=SIZE) {
            clear()
            world?.sampleLand(land,N,nx,ny,CELL,0,N,0,N)
        } else if (nx!=ox || ny!=oy) {
            val dx = ((nx-ox)/CELL).toInt(); val dy = ((ny-oy)/CELL).toInt()
            shift(height,dx,dy); shift(speed,dx,dy)
            world?.moveLand(land,N,nx,ny,CELL,dx,dy)
        }
        ox=nx; oy=ny
    }

    fun contains(x: Float,y: Float) = ready && x>=ox && y>=oy && x<ox+SIZE && y<oy+SIZE

    fun emit(px: Float,py: Float,energy: Float,power: Float,hx: Float,hy: Float) {
        if (!ready || energy < 0.001f) return
        val x = (px-ox)/CELL-0.5f; val y = (py-oy)/CELL-0.5f
        val radius = 3.25f+0.38f*power
        val inv = 1f/(radius*radius)
        val impulse = energy*0.0375f
        for (j in max(1,y.toInt()-4)..min(N-2,y.toInt()+4)) {
            for (i in max(1,x.toInt()-4)..min(N-2,x.toInt()+4)) {
                val k=j*N+i
                if (land[k].toInt()!=0) continue
                val dx=x-i; val dy=y-j
                val q=(dx*dx+dy*dy)*inv
                if (q>=1f) continue
                val side=dx*hy-dy*hx
                val soft=1f-q
                // The broad footprint represents the longest waves only.
                val ring=4f*q-1f
                val shoulder=7f*side*side*inv*(2.5f*q-1f)
                speed[k] += impulse*soft*soft*(0.29f*ring+0.71f*shoulder)
            }
        }
    }

    fun step() {
        if (!ready) return
        for (i in N until height.size-N) {
            if (i%N==0 || i%N==N-1 || land[i].toInt()!=0) {
                speed[i]=0f; height[i]=0f; continue
            }
            val lap = height[i-1]+height[i+1]+height[i-N]+height[i+N]-4f*height[i]
            // 8.7 m/s: same characteristic speed as the outer fine crests.
            speed[i] = (speed[i]+0.021025f*lap)*decay[i]
        }
        for (i in N until height.size-N) {
            val z = (height[i]+speed[i])*decay[i]
            val excess = max(0f,abs(z)-(if (z<0f) 0.145f else 0.19f))
            if (excess>0f) {
                val loss = excess*(excess*3f).coerceAtMost(0.90f)
                height[i] = (z - (if (z<0f) -loss else loss)).coerceIn(-0.47f,0.47f)
                speed[i] *= 1f-(excess*0.85f).coerceAtMost(0.38f)
            } else height[i]=z
        }
    }

    /** The broad swells get the same positive-only shaping as the fine outer waves. */
    private fun crest(i: Int): Float {
        val z = height[i]
        return min(0.65f,z + 0.69f*max(0f,z-0.026f))
    }

    private fun edge(x: Float,y: Float): Float {
        val t=((SIZE*0.5f-max(abs(x-ox-SIZE*0.5f),abs(y-oy-SIZE*0.5f)))/15f).coerceIn(0f,1f)
        return t*t*(3f-2f*t)
    }

    fun sample(px: Float,py: Float): Float {
        val x=(px-ox)/CELL-0.5f; val y=(py-oy)/CELL-0.5f
        if (!(x>=0f && y>=0f && x<N-1 && y<N-1)) return 0f
        val i=y.toInt()*N+x.toInt()
        val a=x-x.toInt(); val b=y-y.toInt()
        return edge(px,py)*((crest(i)*(1f-a)+crest(i+1)*a)*(1f-b)+(crest(i+N)*(1f-a)+crest(i+N+1)*a)*b)
    }

    fun pack(out: ByteBuffer) {
        out.clear()
        for (i in height.indices) out.put((128.5f+crest(i).coerceIn(-0.65f,0.65f)*192f).toInt().toByte())
        out.flip()
    }
}
