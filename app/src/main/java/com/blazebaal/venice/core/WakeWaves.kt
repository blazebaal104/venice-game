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
    /** Kelvin wake, recomputed every step from each boat's recent track (see kelvin()) */
    private val kel = FloatArray(N*N)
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
        // track: one sample every TRAIL_DS metres sailed: x, y, heading x, heading y, speed, tick, amplitude
        val trail = FloatArray(TRAIL_MAX*7); var head = 0; var count = 0
        var carry = 0f
        fun push(px: Float, py: Float, hx: Float, hy: Float, v: Float, t: Int, amp: Float) {
            val o = head*7
            trail[o]=px; trail[o+1]=py; trail[o+2]=hx; trail[o+3]=hy; trail[o+4]=v; trail[o+5]=t.toFloat(); trail[o+6]=amp
            head = (head+1)%TRAIL_MAX; if (count < TRAIL_MAX) count++
        }
    }
    private const val TRAIL_DS = 0.5f
    private const val TRAIL_MAX = 300
    private const val KELVIN_AGE = 14f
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
        h.fill(0f); pressure.fill(0f); velocity.fill(0f); wash.fill(0f); kel.fill(0f); land.fill(0)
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
            shift(pressure, dx, dy); shift(h, dx, dy); shift(velocity, dx, dy); shift(wash, dx, dy); shift(kel, dx, dy)
            world?.moveLand(land, N, nx, ny, CELL, dx, dy)
        }
        ox = nx; oy = ny
        if (revision % 90 == 0) sources.values.removeAll { revision - it.tick > (KELVIN_AGE/STEP).toInt() + 30 }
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
        // Kelvin track: a sample every half metre sailed, carrying speed and strength at that moment
        val hx = dx/d; val hy = dy/d
        val amp = 0.32f*((v-1f)/20f).coerceIn(0f,1f).pow(1.3f)*strength
        var along = TRAIL_DS - src.carry
        while (along <= d) {
            val f = along/d
            src.push(x-dx+dx*f, y-dy+dy*f, hx, hy, v, revision, amp)
            along += TRAIL_DS
        }
        src.carry = d - (along - TRAIL_DS)
        val beat = 1f + 0.18f*sin(revision*0.39f + (id%37)) + 0.09f*sin(revision*0.71f)
        val energy = beat * 1.33f * power * src.openness * gain * min(d, v*STEP*1.5f) / steps
        for (j in 0 until steps) {
            val f = (j+0.5f)/steps
            pulse((x-f*dx-ox)/CELL-0.5f, (y-f*dy-oy)/CELL-0.5f, energy, power)
        }
    }

    private fun stern(x: Float,y: Float,c: Float,s: Float,power: Float,strength: Float) {
        val depth = min(0.40f,0.35f*power)*strength
        val length = 1.4f+power*1.25f
        for (j in max(1,y.toInt()-11)..min(N-2,y.toInt()+11))
            for (i in max(1,x.toInt()-11)..min(N-2,x.toInt()+11)) {
                val k=j*N+i
                if (land[k].toInt()!=0) continue
                val aft=((x-i)*c+(y-j)*s)*CELL
                val a=(aft-0.85f)/length
                if (abs(a)>=1f) continue
                val side=abs((x-i)*s-(y-j)*c)*CELL
                val r=side/(0.86f+0.20f*power+0.18f*max(0f,aft))
                if (r>=2.6f) continue
                val core=max(0f,1f-r*r)
                val u=(r-1.42f)*1.13f
                val lip=max(0f,1f-u*u)
                val taper=1f-a*a
                pressure[k]+=3.1f*depth*taper*taper*(0.56f*lip*lip-core*core)
            }
    }

    private fun pulse(x: Float, y: Float, energy: Float, power: Float) {
        // Compact zero-integral pressure impulse: a depression surrounded by displaced water.
        val radius = 3.6f + power*1.5f
        for (j in max(1,y.toInt()-6)..min(N-2,y.toInt()+6)) {
            for (i in max(1,x.toInt()-6)..min(N-2,x.toInt()+6)) {
                val k = j*N+i
                val q = ((x-i)*(x-i)+(y-j)*(y-j))/(radius*radius)
                if (q >= 1f || land[k].toInt()!=0) continue
                val t = 1f-q
                wash[k] = min(1f, wash[k]+0.32f*energy*t*t*t*t)
            }
        }
    }

    /** Kelvin ship wake (deep-water dispersion), stamped from each source's track: for a point a metres
     *  behind where the boat was (a = speed x age, so the pattern keeps spreading after the boat
     *  stops or turns) and b metres to the side, the two stationary-phase wave systems - transverse
     *  and divergent - inside the 19.47 deg Kelvin wedge, with the cusp caustic on its edge. That is
     *  the V of oblique crests behind a real boat. The wedge narrows a little at planing speed and the
     *  wavelengths are those of a hull a few metres long, so the crests read at game scale. */
    private fun kelvin() {
        kel.fill(0f)
        var budget = 45_000                                   // cell writes per step, all boats
        for (src in sources.values) {
            if (src.count == 0) continue
            var n = 0
            while (n < src.count && budget > 0) {
                val o = ((src.head-1-n+TRAIL_MAX*2)%TRAIL_MAX)*7
                n++
                val age = (revision - src.trail[o+5])*STEP + STEP
                if (age > KELVIN_AGE) break
                val v = src.trail[o+4]; val a = v*age
                if (a < 1.2f || a > 140f) continue
                // far down the wake the crests are long: every 2nd / 3rd half-metre sample is enough
                val stride = if (a < 40f) 1 else if (a < 90f) 2 else 3
                if ((n - 1) % stride != 0) continue
                val fr = v/7f                                     // length Froude number, ~5 m hull
                val squeeze = 1f - 0.3f*((fr-1.5f)/3f).coerceIn(0f,1f)
                val tanW = 0.35355f*squeeze
                val ve = (v*0.5f).coerceIn(3f,6.5f); val k0 = 9.81f/(ve*ve)
                val ramp = min(1f,(a/7f)*(a/7f))
                val amp = src.trail[o+6]*ramp*exp(-age/9f)/sqrt(1f+a/12f)
                if (amp < 0.004f) continue
                val wT = 0.45f*(1f - 0.6f*((fr-1f)/3f).coerceIn(0f,1f))
                val hx = src.trail[o+2]; val hy = src.trail[o+3]
                val px = src.trail[o]; val py = src.trail[o+1]
                val wB = a*tanW + 1.5f
                var b = -wB
                while (b <= wB) {
                    budget--
                    val bk = abs(b)/squeeze
                    var ta = bk/a
                    var edge = 1f
                    if (ta > 0.3535f) { val e = (bk - 0.3535f*a)/1.2f; edge = exp(-e*e); ta = 0.3535f }
                    val z: Float
                    if (ta < 1e-3f) {
                        z = wT*cos(k0*a)
                    } else {
                        val q = sqrt(max(0f,1f-8f*ta*ta))
                        val t1 = (1f-q)/(4f*ta); val t2 = min(6f,(1f+q)/(4f*ta))
                        val p1 = k0*(a+bk*t1)*sqrt(1f+t1*t1)
                        val p2 = k0*(a+bk*t2)*sqrt(1f+t2*t2)
                        val lam2 = 6.2832f/(k0*(1f+t2*t2))
                        val fD = ((lam2-1.4f)/1.4f).coerceIn(0f,1f)*(0.55f + 0.45f*ta/0.3536f)*1.25f
                        val cd = (0.3536f-ta)/0.05f
                        val cusp = 1f + 1.3f*exp(-cd*cd)
                        z = (wT*cos(p1) + fD*cos(p2))*cusp
                    }
                    val zz = 0.6f*amp*edge*z
                    val wx = px - hy*b; val wy = py + hx*b
                    for (along in 0 until 2*stride) {
                        val gx = ((wx - hx*along*0.25f - ox)/CELL - 0.5f).roundToInt()
                        val gy = ((wy - hy*along*0.25f - oy)/CELL - 0.5f).roundToInt()
                        if (gx < 1 || gy < 1 || gx >= N-1 || gy >= N-1) continue
                        val k = gy*N+gx
                        if (land[k].toInt()!=0) continue
                        if (abs(zz) > abs(kel[k])) kel[k] = zz
                    }
                    b += CELL
                }
            }
        }
        for (i in kel.indices) kel[i] *= decay[i]   // the same sponge at the grid edge
    }

    fun step() {
        kelvin()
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
            h[i] = ((h[i]+velocity[i])*decay[i]).coerceIn(-0.65f,0.65f)

            pressure[i] *= 0.26f
            wash[i] *= 0.92f*decay[i]
        }
        revision++
    }

    private fun surface(i: Int) = (h[i]+pressure[i]+kel[i]).coerceIn(-0.65f,0.65f)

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
