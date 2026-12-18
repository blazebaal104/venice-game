package com.blazebaal.venice.core

import kotlin.math.*

/** Local damped wave equation, in world metres. Updated on the game thread, never by a draw pass.
 * Each propeller deposits a moving pressure pulse. Fronts keep travelling after the source stops.
 * No GL readback: buoyancy and both water shaders sample this same grid. */
object WakeWaves {
    const val N = 224
    const val CELL = 0.5f
    const val STEP = 1f / 30f
    // taxi_geo.py: hub_x = XT - .06 - .52, scaled in boats.py
    const val TAXI = (5f + 0.06f + 0.52f) * 0.95f
    const val RUNABOUT = Boat.HALF_LEN + 0.35f * Boat.SCALE
    private val h = FloatArray(N*N)
    private val pressure = FloatArray(N*N)
    private val velocity = FloatArray(N*N)
    private val wash = FloatArray(N*N)
    private val land = ByteArray(N*N)
    private val decay = FloatArray(N*N) {
        val x = it % N; val y = it / N
        val edge = min(min(x, N-1-x), min(y, N-1-y))
        val t = max(0f, 1f - edge/16f)
        0.991f - 0.44f*t*t
    }
    var ox = Float.NaN; private set
    var oy = Float.NaN; private set
    var revision = 0; private set
    @Volatile var enabled = true
    private class Source(var x: Float, var y: Float, var tick: Int) {
        var nextProbe = 0
        var openness = 0f
    }
    // Count unobstructed rays at canal and lagoon scales. Cache per source, not per viewer.
    private val rayX = FloatArray(16) { cos(it*PI/8).toFloat() }
    private val rayY = FloatArray(16) { sin(it*PI/8).toFloat() }
    private fun exposure(world: WorldMap, x: Float, y: Float): Float {
        var open = 0
        for (i in rayX.indices) {
            if (world.solid(x+rayX[i]*40f,y+rayY[i]*40f)>0.5f) continue
            if (world.solid(x+rayX[i]*80f,y+rayY[i]*80f)>0.5f) continue
            open++
        }
        val f = ((open-8)/6f).coerceIn(0f,1f)
        return 0.045f + 0.955f*f*f*(3f-2f*f)
    }
    private val sources = HashMap<Int, Source>()
    fun clear() {
        h.fill(0f); pressure.fill(0f); velocity.fill(0f); wash.fill(0f); land.fill(0)
        sources.clear(); ox = Float.NaN; oy = Float.NaN; revision++
    }

    private fun shift(a: FloatArray, dx: Int, dy: Int) {
        val left = max(0, -dx); val right = min(N, N-dx)
        for (row in 0 until N) {
            val y = if (dy < 0) N-1-row else row
            val i = y*N
            if (y+dy !in 0 until N) a.fill(0f, i, i+N)
            else {
                val src = i + dy*N + dx
                a.copyInto(a, i+left, src+left, src+right)
                a.fill(0f, i, i+left); a.fill(0f, i+right, i+N)
            }
        }
    }

    fun begin(x: Float, y: Float, world: WorldMap? = null) {
        val nx = floor(x/4f)*4f - N*CELL/2
        val ny = floor(y/4f)*4f - N*CELL/2
        if (!ox.isFinite() || abs(nx-ox) >= N*CELL || abs(ny-oy) >= N*CELL) {
            clear()
            world?.sampleLand(land, N, nx, ny, CELL, 0, N, 0, N)
        } else if (nx != ox || ny != oy) {
            val dx = ((nx-ox)/CELL).toInt(); val dy = ((ny-oy)/CELL).toInt()
            shift(pressure, dx, dy); shift(h, dx, dy); shift(velocity, dx, dy); shift(wash, dx, dy)
            world?.moveLand(land, N, nx, ny, CELL, dx, dy)
        }
        ox = nx; oy = ny
        if (revision % 90 == 0) sources.values.removeAll { revision - it.tick > 90 }
    }

    // Sample the actual swept distance, so stationary boats, snapped positions and stale network
    // speeds cannot pump water. A missing tick starts a fresh track.
    fun emit(id: Int, x: Float, y: Float, speed: Float, world: WorldMap? = null, gain: Float = 1f) {
        if (!enabled || !x.isFinite() || !y.isFinite() || !speed.isFinite() ||
            x < ox || y < oy || x >= ox+N*CELL || y >= oy+N*CELL) return
        val src = sources.getOrPut(id) { Source(x,y,revision) }
        val dx = x-src.x; val dy = y-src.y
        val continuous = src.tick == revision-1
        src.x = x; src.y = y; src.tick = revision
        val d = sqrt(dx*dx+dy*dy)
        val v = abs(speed)
        if (!continuous || v < 0.65f || d < 0.002f || d > 0.65f + v*STEP*2.5f) return
        val power = ((v-0.65f)/23f).coerceIn(0f,1.35f)
        val steps = ceil(d/0.32f).toInt()
        if (revision >= src.nextProbe) {
            src.openness = if (world == null) 1f else exposure(world,x,y)
            src.nextProbe = revision + 10
        }
        // Local forced surface under the propeller. Its displaced volume rises on both
        // shoulders. The separate wave equation carries the free waves after passage.
        val moving = min(1f,d/(v*STEP))
        val strength = src.openness * gain * moving
        stern((x-ox)/CELL-0.5f,(y-oy)/CELL-0.5f,dx/d,dy/d,power,strength)
        // Vary the strength of the travelling packets, not the height of the stern dip.
        // Overlapping groups propagate away instead of feeding a uniform pair of crests.
        val phase = revision*0.24f + id%37
        val beat = 1f + 0.33f*sin(phase) + 0.13f*sin(phase*1.73f + 1.4f)
        val energy = beat * 1.33f * power * src.openness * gain * min(d, v*STEP*1.5f) / steps
        for (j in 0 until steps) {
            val f = (j+0.5f)/steps
            pulse((x-f*dx-ox)/CELL-0.5f, (y-f*dy-oy)/CELL-0.5f, energy, power, dx/d, dy/d)
        }
    }

    private fun stern(x: Float,y: Float,c: Float,s: Float,power: Float,strength: Float) {
        // This is the short, forced dip at the prop only. The wave solver below
        // carries the rest of the wake; don't extend the forced dip into a trench.
        val depth = min(0.17f,0.15f*power)*strength
        val length = 1.05f+power*0.30f
        for (j in max(1,y.toInt()-11)..min(N-2,y.toInt()+11))
            for (i in max(1,x.toInt()-11)..min(N-2,x.toInt()+11)) {
                val k=j*N+i
                if (land[k].toInt()!=0) continue
                val aft=((x-i)*c+(y-j)*s)*CELL
                val a=(aft-0.9f)/length
                if (abs(a)>=1f) continue
                val side=abs((x-i)*s-(y-j)*c)*CELL
                val r=side/(1.05f+0.17f*power+0.09f*max(0f,aft))
                if (r>=2.6f) continue
                val core=max(0f,1f-r*r)
                val u=(r-1.42f)*1.13f
                val lip=max(0f,1f-u*u)
                val taper=1f-a*a
                pressure[k]+=2.8f*depth*taper*taper*(0.31f*lip*lip-core*core)
            }
    }

    private fun pulse(x: Float, y: Float, energy: Float, power: Float, c: Float, s: Float) {
        // Compact zero-integral pressure impulse: a depression surrounded by displaced water.
        val radius = 3.6f + power*1.5f
        val invR2 = 1f/(radius*radius)
        val planing = ((power-0.75f)/0.59f).coerceIn(0f,1f)
        val impulse = energy*(0.24f-0.085f*power)
        for (j in max(1,y.toInt()-6)..min(N-2,y.toInt()+6)) {
            for (i in max(1,x.toInt()-6)..min(N-2,x.toInt()+6)) {
                val k = j*N+i
                val dx = x-i; val dy = y-j
                val q = (dx*dx+dy*dy)*invR2
                if (q >= 1f || land[k].toInt()!=0) continue
                val t = 1f-q
                // On the plane the free waves come mainly off the sides of
                // the narrow churn. A radial depression at every sample digs
                // a continuous ditch at speed. Both kernels integrate to zero.
                val side = dx*s-dy*c
                val radial = 4f*q-1f
                val shoulders = 7.5f*side*side*invR2*(2.5f*q-1f)
                velocity[k] += impulse*t*t*(radial + planing*(shoulders-radial))
                wash[k] = min(1f, wash[k]+0.32f*energy*t*t*t*t)
            }
        }
    }

    fun step() {
        // c = 5.4 m/s, Courant number 0.36 (< 1/sqrt(2)). Sponge at the grid edge.
        for (i in N until N*N-N) {
            if (land[i].toInt()!=0 || i%N==0 || i%N==N-1) {
                velocity[i] = 0f; h[i] = 0f; wash[i] = 0f
                continue
            }
            val lap = h[i-1]+h[i+1]+h[i-N]+h[i+N]-4f*h[i]
            velocity[i] = (velocity[i]+0.1296f*lap)*decay[i]
        }
        for (i in h.indices) {
            val next = (h[i]+velocity[i])*decay[i]
            val excess = max(0f,abs(next)-0.13f)
            if (excess > 0f) {
                // Steep wakes break and lose energy. Soft dissipation prevents
                // repeated forcing from carving a flat, clipped channel.
                val spill = (excess*3.1f).coerceAtMost(0.82f)
                h[i] = (next-sign(next)*excess*spill).coerceIn(-0.65f,0.65f)
                velocity[i] *= 1f-0.30f*spill
            } else h[i] = next
            pressure[i] *= 0.26f
            wash[i] *= 0.92f*decay[i]
        }
        revision++
    }

    private fun surface(i: Int) = (h[i]+pressure[i]).coerceIn(-0.65f,0.65f)

    fun sample(px: Float, py: Float): Float {
        val x = (px-ox)/CELL-0.5f; val y = (py-oy)/CELL-0.5f
        if (!enabled || !(x>=0f && y>=0f && x<N-1 && y<N-1)) return 0f
        val i = y.toInt()*N+x.toInt()
        val a = x-x.toInt(); val b = y-y.toInt()
        return (surface(i)*(1f-a)+surface(i+1)*a)*(1f-b)+(surface(i+N)*(1f-a)+surface(i+N+1)*a)*b
    }

    fun pack(out: java.nio.ByteBuffer) {
        out.clear()
        for (i in h.indices) {
            out.put((128.5f + surface(i)*192f).toInt().toByte())
            out.put((wash[i]*255f).toInt().toByte())
        }
        out.flip()
    }
}
