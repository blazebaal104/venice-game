package com.blazebaal.venice.core

import kotlin.math.*

/** Astra's world-space wave solver, with separately travelling wavelength bands.
 * Hulls and shaders read the same heights. Neither foam nor spray affects buoyancy.
 * The alternate Kelvin track renderer is retained for comparison and can be selected before reset. */
object WakeWaves {
    const val N = 224
    const val CELL = 0.5f
    const val STEP = 1f / 30f
    // taxi_geo.py: hub_x = XT - .06 - .52, scaled in boats.py
    const val TAXI = (5f + 0.06f + 0.52f) * 0.95f
    const val RUNABOUT = Boat.HALF_LEN + 0.35f * Boat.SCALE
    private val h = FloatArray(N*N)
    private val pressure = FloatArray(N*N)
    private val launchMask = FloatArray(N*N)
    private val velocity = FloatArray(N*N)
    private val midH = FloatArray(N*N)
    private val midV = FloatArray(N*N)
    private val longH = FloatArray(N*N)
    private val longV = FloatArray(N*N)
    /** Select on the simulation thread. Switching invalidates the previous style's fields. */
    var kelvinTrack = false
        set(value) {
            if (value != field) { field = value; clear() }
        }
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
    // Simulation time advances even in still water. Only upload changed fields.
    var textureRevision = 0; private set
    private var remaining = 0
    var revision = 0; private set
    @Volatile var enabled = true
    private class Source(var x: Float, var y: Float, var tick: Int) {
        var nextProbe = 0
        var openness = 0f
        var wakePhase = 0f
        // track: one sample every TRAIL_DS metres sailed: x, y, heading x, heading y, speed, tick, amplitude
        val trail by lazy(LazyThreadSafetyMode.NONE) { FloatArray(TRAIL_MAX*7) }; var head = 0; var count = 0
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
        return f*f*(3f-2f*f)
    }
    private val sources = HashMap<Int, Source>()
    fun clear() {
        h.fill(0f); pressure.fill(0f); launchMask.fill(0f); velocity.fill(0f); midH.fill(0f); midV.fill(0f); longH.fill(0f); longV.fill(0f); wash.fill(0f); kel.fill(0f); land.fill(0)
        remaining = 0; textureRevision++
        FarWake.clear()
        sources.clear(); ox = Float.NaN; oy = Float.NaN; revision++
    }

    /** tests only: an empty field at step 0 (the emitters' beat follows the step count, so two runs compare only
     *  from the same start) */
    fun restartForTest() { clear(); revision = 0 }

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
            shift(pressure, dx, dy); shift(launchMask, dx, dy); shift(h, dx, dy); shift(velocity, dx, dy); shift(wash, dx, dy); shift(kel, dx, dy); shift(midH, dx, dy); shift(midV, dx, dy); shift(longH, dx, dy); shift(longV, dx, dy)
            world?.moveLand(land, N, nx, ny, CELL, dx, dy)
        }
        ox = nx; oy = ny
        if (!kelvinTrack && !FarWake.ready) textureRevision++
        if (!kelvinTrack) FarWake.begin(nx+N*CELL/2,ny+N*CELL/2,world)
        if (revision % 90 == 0) sources.values.removeAll { revision - it.tick > (KELVIN_AGE/STEP).toInt() + 30 }
    }

    // Sample the actual swept distance, so stationary boats, snapped positions and stale network
    // speeds cannot pump water. A missing tick starts a fresh track.
    fun emit(id: Int, x: Float, y: Float, speed: Float, world: WorldMap? = null, gain: Float = 1f) {
        if (!enabled || !x.isFinite() || !y.isFinite() || !speed.isFinite() || !ox.isFinite()) return
        val fine = x>=ox && y>=oy && x<ox+N*CELL && y<oy+N*CELL
        if (!fine && (kelvinTrack || !FarWake.contains(x,y))) return
        val src = sources.getOrPut(id) { Source(x,y,revision) }
        val dx = x-src.x; val dy = y-src.y
        val continuous = src.tick == revision-1
        src.x = x; src.y = y; src.tick = revision
        val d = sqrt(dx*dx+dy*dy)
        val v = abs(speed)
        if (!continuous || v < 0.18f || d < 0.002f || d > 0.65f + v*STEP*2.5f) return
        // Keep propagating after the last source. 30 seconds exceeds the Kelvin
        // history and lets the slowest damped field fall below RG8 precision.
        remaining = 900
        val speedPower = ((v-0.65f)/23f).coerceIn(0f,1.35f)
        val underway = ease(0.18f,2.4f,v)
        val power = if (kelvinTrack) speedPower else max(speedPower,0.19f*underway)
        val steps = ceil(d/0.32f).toInt()
        if (revision >= src.nextProbe) {
            src.openness = if (world == null) 1f else exposure(world,x,y)
            src.nextProbe = revision + 10
        }
        // Local forced surface under the propeller. Its displaced volume rises on both
        // shoulders. The separate wave equation carries the free waves after passage.
        val moving = min(1f,d/(v*STEP))
        // Shelter still limits height, but the banks themselves contain the
        // close waves. Only the long-range continuation should nearly disappear.
        val nearExposure = 0.63f + 0.37f*src.openness
        val farExposure = 0.045f + 0.955f*src.openness
        val strength = nearExposure * gain * moving
        if (fine) {
            // At canal speeds the wash still pulls the water down just aft of
            // the lower unit. Blend this out before the planing-speed dip takes over.
            val lowSpeedDip = if (kelvinTrack) 0f else 0.215f*underway*(1f-ease(4f,11f,v))
            stern((x-ox)/CELL-0.5f,(y-oy)/CELL-0.5f,dx/d,dy/d,power,strength,lowSpeedDip)
        }
        // Kelvin track: a sample every half metre sailed, carrying speed and strength at that moment
        val hx = dx/d; val hy = dy/d
        if (kelvinTrack) {
            val amp = 0.32f*((v-1f)/20f).coerceIn(0f,1f).pow(1.3f)*strength
            var along = TRAIL_DS - src.carry
            while (along <= d) {
                val f = along/d
                src.push(x-dx+dx*f, y-dy+dy*f, hx, hy, v, revision, amp)
                along += TRAIL_DS
            }
            src.carry = d - (along - TRAIL_DS)
        }
        val p = revision*0.33f + (id%37)
        val beat = if (kelvinTrack) 1f + 0.18f*sin(revision*0.39f + id%37) + 0.09f*sin(revision*0.71f)
            else {
                // A slow group envelope changes crest heights without changing
                // the propagation speed or the spacing of the individual fronts.
                val group = 1f + 0.09f*sin(revision*0.109f + (id%23)*0.43f)
                (0.975f + 0.24f*sin(p) + 0.12f*sin(p*1.57f+0.9f))*group
            }
        val travel = gain * min(d, v*STEP*1.5f) / steps
        val energy = beat * 1.33f * power * nearExposure * travel
        // Propeller aeration follows distance sailed, not exposure to open water.
        // Keep a narrow, decaying trail visible even below planing speed.
        val washEnergy = if (kelvinTrack) energy else max(energy,0.66f*underway*travel)
        var inner = 1f; var middle = 1f; var outer = 1f
        if (!kelvinTrack) {
            // The stern drives groups along its *sailed distance*. Stagger the
            // wavelength bands so adjacent crests don't all swell or fade together.
            val turns = src.wakePhase + d/(6.1f+0.086f*v)
            src.wakePhase = turns-floor(turns)
            val phase = src.wakePhase*(2f*PI.toFloat())+(id and 15)*0.43f
            val l = 0.5f+0.5f*cos(phase)
            val m = 0.5f+0.5f*cos(phase+2.10f)
            val sh = 0.5f+0.5f*cos(phase+4.18f)
            inner = 0.60f + 1.08f*sh*sh
            middle = 0.52f + 1.26f*m*m
            outer = 0.59f + 1.16f*l*l
            FarWake.emit(x-0.5f*dx,y-0.5f*dy,beat*1.33f*speedPower*farExposure*travel*steps*(0.78f+0.22f*outer),speedPower,hx,hy)
        }
        if (fine) for (j in 0 until steps) {
            val f = (j+0.5f)/steps
            pulse((x-f*dx-ox)/CELL-0.5f, (y-f*dy-oy)/CELL-0.5f, energy, washEnergy, power, hx, hy, inner, middle, outer)
        }
    }

    private fun ease(from: Float,to: Float,x: Float): Float {
        val t = ((x-from)/(to-from)).coerceIn(0f,1f)
        return t*t*(3f-2f*t)
    }

    private fun stern(x: Float,y: Float,c: Float,s: Float,power: Float,strength: Float,lowSpeedDip: Float) {
        val depth = (if (kelvinTrack) min(0.40f,0.35f*power) else min(0.30f,0.28f*power))*strength
        val length = if (kelvinTrack) 1.4f+power*1.25f else 1.13f+power*0.39f
        val launchLength = 4.65f+power*0.4f
        val launchHeight = (0.068f+0.17f*power)*strength
        for (j in max(1,y.toInt()-12)..min(N-2,y.toInt()+12)) {
            for (i in max(1,x.toInt()-12)..min(N-2,x.toInt()+12)) {
                val k=j*N+i
                if (land[k].toInt()!=0) continue
                val aft=((x-i)*c+(y-j)*s)*CELL
                val side=abs((x-i)*s-(y-j)*c)*CELL
                var forced = 0f
                val a=(aft-0.85f)/length
                if (abs(a)<1f) {
                    val width = if (kelvinTrack) 0.86f+0.20f*power+0.18f*max(0f,aft)
                        else 0.92f+0.19f*power+0.11f*max(0f,aft)
                    val r=side/width
                    if (r<2.6f) {
                        val core=max(0f,1f-r*r)
                        val u=(r-1.42f)*1.13f
                        val lip=max(0f,1f-u*u)
                        val taper=1f-a*a
                        val shoulder = if (kelvinTrack) 0.56f else 0.12f
                        val dip = if (kelvinTrack) 1f else 0.84f
                        forced = (if (kelvinTrack) 3.1f else 2.9f)*taper*taper*(depth*shoulder*lip*lip-(depth+lowSpeedDip*strength)*dip*core*core)
                    }
                }
                if (!kelvinTrack && aft> -0.35f && aft<launchLength && side<4.2f) {
                    // The two roots leave the wash next to the lower unit,
                    // gaining height and separating as they move aft.
                    val run=max(0f,aft)
                    val root=0.52f+0.245f*run+0.034f*power
                    val halfWidth=0.52f+run*0.072f
                    val u=(side-root)/halfWidth
                    val rise=ease(-0.25f,0.92f,aft)
                    val tail=1f-ease(1.75f,launchLength,aft)
                    if (abs(u)<1f) {
                        val arch=1f-u*u
                        forced += 3.46f*launchHeight*rise*tail*arch*arch
                    }
                    // Delay the free outer fronts only while the local roots
                    // form, then leave the existing travelling bands alone.
                    val away=ease(root+0.28f,root+0.92f,side)
                    val margin=1f-ease(3.1f,4.2f,side)
                    val forming=1f-ease(0.45f,4.10f,aft)
                    val envelope=max(forming,tail*away)
                    launchMask[k]=max(launchMask[k],rise*envelope*margin*strength.coerceIn(0f,1f))
                }
                pressure[k]+=forced
            }
        }
    }

    private fun pulse(x: Float, y: Float, energy: Float, washEnergy: Float, power: Float, hx: Float, hy: Float,
                      inner: Float, middle: Float, outer: Float) {
        // Narrower pressure footprints yield shorter, tighter crests. An
        // intermediate band rolls through the gap between the two larger wakes.
        val innerR = 2.85f + power*0.95f
        val midR = 2.85f + power*0.66f
        val outerR = 3.85f + power*0.77f
        val innerR2 = 1f/(innerR*innerR)
        val midR2 = 1f/(midR*midR)
        val outerR2 = 1f/(outerR*outerR)
        val middleBeat = 0.9f+0.12f*sin(revision*0.56f + 0.8f)
        val washR = if (kelvinTrack) 3.6f+power*1.5f else 1.85f+0.48f*power
        val washR2 = 1f/(washR*washR)
        val lateral = ((power-0.18f)/1.07f).coerceIn(0f,1f)
        for (j in max(1,y.toInt()-6)..min(N-2,y.toInt()+6)) {
            for (i in max(1,x.toInt()-6)..min(N-2,x.toInt()+6)) {
                val k = j*N+i
                if (land[k].toInt()!=0) continue
                val dx = x-i; val dy = y-j
                val d2 = dx*dx+dy*dy
                val qw = d2*washR2
                if (qw < 1f) {
                    val t = 1f-qw
                    wash[k] = min(1f,wash[k]+washEnergy*t*t*(if (kelvinTrack) 0.32f*t*t else 0.46f))
                }
                val side = dx*hy-dy*hx
                if (kelvinTrack || d2*outerR2 >= 1f) continue
                val qi = d2*innerR2
                if (qi < 1f) {
                    val t = 1f-qi
                    velocity[k] += energy*inner*0.102f*t*t*(4f*qi-1f)
                }
                val qm = d2*midR2
                if (qm < 1f) {
                    val t = 1f-qm
                    val ring = 4f*qm-1f
                    val shoulders = 8.6f*side*side*midR2*(2.5f*qm-1f)
                    midV[k] += energy*middle*0.161f*middleBeat*t*t*(ring + (0.25f+0.70f*lateral)*(shoulders-ring))
                }
                val q = d2*outerR2
                val t = 1f-q
                val ring = 4f*q-1f
                // The longer band favours water displaced to either side of the hull.
                // Its zero-mean kernel doesn't keep pulling the centre down on plane.
                val shoulders = 7.6f*side*side*outerR2*(2.5f*q-1f)
                longV[k] += energy*outer*0.158f*t*t*(ring + lateral*(shoulders-ring))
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
        if (remaining == 0) { revision++; return }
        textureRevision++
        remaining--
        if (remaining == 0) { clear(); return }
        if (kelvinTrack) kelvin()
        else {
            FarWake.step()
            // Different effective group speeds approximate dispersive separation:
            // 4.8, 6.7 and 8.7 m/s. All stay below the 2-D stability limit at 30 Hz.
            for (i in N until N*N-N) {
                if (land[i].toInt()!=0 || i%N==0 || i%N==N-1) {
                    velocity[i] = 0f; h[i] = 0f; midV[i] = 0f; midH[i] = 0f; longV[i] = 0f; longH[i] = 0f; wash[i] = 0f
                    continue
                }
                val lap = h[i-1]+h[i+1]+h[i-N]+h[i+N]-4f*h[i]
                val midLap = midH[i-1]+midH[i+1]+midH[i-N]+midH[i+N]-4f*midH[i]
                val longLap = longH[i-1]+longH[i+1]+longH[i-N]+longH[i+N]-4f*longH[i]
                val damping = decay[i]
                velocity[i] = (velocity[i]+0.1024f*lap)*damping
                midV[i] = (midV[i]+0.1995f*midLap)*damping*0.998f
                longV[i] = (longV[i]+0.3364f*longLap)*damping
            }
        }
        val aerationDecay = if (kelvinTrack) 0.92f else 0.984f
        for (i in h.indices) {
            if (!kelvinTrack) {
                h[i] = breaking((h[i]+velocity[i])*decay[i],0.15f,0.14f)
                midH[i] = breaking((midH[i]+midV[i])*decay[i],0.14f,0.125f)
                longH[i] = breaking((longH[i]+longV[i])*decay[i],0.215f,0.20f)
                // Aerated water in the middle refills deep holes and dissipates the
                // rebound before it turns into a raised stripe. Leave the outer crests alone.
                val centre = h[i]+midH[i]+longH[i]
                val excess = centre-centre.coerceIn(-0.165f,0.21f)
                if (excess!=0f && wash[i]>0.1f) {
                    val settle = excess*wash[i]*(if (excess<0f) 0.39f else 0.24f)
                    h[i] -= settle*0.38f
                    midH[i] -= settle*0.22f
                    longH[i] -= settle*0.40f
                    val churn = 1f-0.28f*wash[i]
                    if (velocity[i]*excess>0f) velocity[i] *= churn
                    if (midV[i]*excess>0f) midV[i] *= churn
                    if (longV[i]*excess>0f) longV[i] *= churn
                }
            }
            pressure[i] *= 0.26f
            launchMask[i] *= 0.78f
            wash[i] *= aerationDecay*decay[i]
        }
        revision++
    }

    private fun breaking(height: Float, crest: Float, trough: Float): Float {
        // Keep a rounded trough while allowing the displaced water to stand up in a crest.
        val excess = max(0f,abs(height)-(if (height<0f) trough else crest))
        val lost = excess*(excess*2.35f).coerceAtMost(0.86f)
        return (height - (if (height<0f) -lost else lost)).coerceIn(-0.54f,0.54f)
    }

    private fun surface(i: Int): Float {
        if (kelvinTrack) return (pressure[i]+kel[i]).coerceIn(-0.65f,0.65f)
        val wave = h[i]+midH[i]+longH[i]
        val outsideWash = (1f-wash[i]*2.05f).coerceIn(0f,1f)
        // Let the clean-water crests outside the aerated centre stand higher.
        // This is surface height, shared by collision, buoyancy and the mesh.
        // Small ripples, troughs and the separate propeller dip stay unchanged.
        val link = launchMask[i]
        val linkedWave = wave - 0.88f*link*max(0f,wave) + 0.13f*link*max(0f,-wave-0.08f)
        val crest = max(0f,linkedWave-0.045f)
        val lift = 0.72f*outsideWash*outsideWash*crest*(1f-0.55f*link)
        // Show the troughs that separate exposed crests without deepening the prop wash.
        val hollow = 0.26f*outsideWash*outsideWash*max(0f,-wave-0.008f)
        return (pressure[i]+linkedWave+lift-hollow).coerceIn(-0.65f,0.65f)
    }

    // ---- published snapshots: when the solver runs on its own thread (WakeWorker), readers on other threads (hull
    // buoyancy, the water mesh's LOD) must not see a grid half way through a step or a 4 m recentring shift. Each
    // pack() then also writes the finished surface, its LOD bins and its origin into one of three snapshots and
    // publishes it at once. A reader holds one only for a single sample (microseconds); with three in rotation and a
    // publish at most every 33 ms, the one it holds is never rewritten under it.
    class Snapshot {
        val surf = FloatArray(N * N); val dist = BooleanArray(BINS * BINS)
        var ox = Float.NaN; var oy = Float.NaN
    }
    private val snaps = Array(3) { Snapshot() }
    private var nextSnap = 0
    @Volatile private var front: Snapshot? = null
    /** true while a WakeWorker owns the solver: sample() and disturbedAt() read the published snapshot */
    @Volatile var snapshotReads = false
        set(v) { field = v; if (!v) front = null }

    fun sample(px: Float, py: Float): Float {
        if (snapshotReads) return sampleSnapshot(px, py)
        if (!enabled || !ox.isFinite()) return 0f
        val dist = max(abs(px-ox-N*CELL*0.5f),abs(py-oy-N*CELL*0.5f))
        val t0 = if (kelvinTrack) 0f else ((dist-FarWake.BLEND_IN)/(FarWake.BLEND_OUT-FarWake.BLEND_IN)).coerceIn(0f,1f)
        if (t0 >= 1f) return FarWake.sample(px,py)
        val x = (px-ox)/CELL-0.5f; val y = (py-oy)/CELL-0.5f
        if (!(x>=0f && y>=0f && x<N-1 && y<N-1)) return 0f
        val i = y.toInt()*N+x.toInt()
        val a = x-x.toInt(); val b = y-y.toInt()
        val fine = (surface(i)*(1f-a)+surface(i+1)*a)*(1f-b)+(surface(i+N)*(1f-a)+surface(i+N+1)*a)*b
        if (t0 <= 0f) return fine
        val t = t0*t0*(3f-2f*t0)
        return fine*(1f-t)+FarWake.sample(px,py)*t
    }

    private fun sampleSnapshot(px: Float, py: Float): Float {
        val s = front
        if (!enabled || s == null || !s.ox.isFinite()) return if (enabled && !kelvinTrack) FarWake.sample(px, py) else 0f
        val sx = s.ox; val sy = s.oy
        val dist = max(abs(px-sx-N*CELL*0.5f),abs(py-sy-N*CELL*0.5f))
        val t0 = if (kelvinTrack) 0f else ((dist-FarWake.BLEND_IN)/(FarWake.BLEND_OUT-FarWake.BLEND_IN)).coerceIn(0f,1f)
        if (t0 >= 1f) return FarWake.sample(px,py)
        val x = (px-sx)/CELL-0.5f; val y = (py-sy)/CELL-0.5f
        if (!(x>=0f && y>=0f && x<N-1 && y<N-1)) return 0f
        val i = y.toInt()*N+x.toInt()
        val a = x-x.toInt(); val b = y-y.toInt()
        val f = s.surf
        val fine = (f[i]*(1f-a)+f[i+1]*a)*(1f-b)+(f[i+N]*(1f-a)+f[i+N+1]*a)*b
        if (t0 <= 0f) return fine
        val t = t0*t0*(3f-2f*t0)
        return fine*(1f-t)+FarWake.sample(px,py)*t
    }

    // Eight-cell bins, populated while packing the existing texture. No additional solver pass.
    private const val BINS = N / 8
    private val disturbed = BooleanArray(BINS * BINS)
    fun disturbedAt(x: Float, y: Float, hx: Float, hy: Float): Boolean {
        val s = if (snapshotReads) (front ?: return false) else null
        val bx = s?.ox ?: ox; val by = s?.oy ?: oy; val bins = s?.dist ?: disturbed
        if (!enabled || !bx.isFinite()) return false
        val bin = CELL * 8
        val i0 = max(0, floor((x-hx-bx)/bin).toInt())
        val i1 = min(BINS-1, floor((x+hx-bx)/bin).toInt())
        val j0 = max(0, floor((y-hy-by)/bin).toInt())
        val j1 = min(BINS-1, floor((y+hy-by)/bin).toInt())
        for (j in j0..j1) for (i in i0..i1) if (bins[j*BINS+i]) return true
        return false
    }

    fun pack(out: java.nio.ByteBuffer) {
        out.clear()
        val snap = if (snapshotReads) snaps[nextSnap] else null
        val bins = snap?.dist ?: disturbed
        bins.fill(false)
        val surf = snap?.surf
        for (i in h.indices) {
            val height = surface(i)
            surf?.set(i, height)
            if (abs(height) > 0.008f || wash[i] > 0.05f) bins[i/(N*8)*BINS + i%N/8] = true
            out.put((128.5f + height*192f).toInt().toByte())
            out.put((wash[i]*255f).toInt().toByte())
        }
        out.flip()
        if (snap != null) { snap.ox = ox; snap.oy = oy; nextSnap = (nextSnap + 1) % snaps.size; front = snap }
    }
    /** a cleared field published as such (no stale snapshot keeps a wake that is gone) */
    fun publishEmpty() { if (snapshotReads) { val s = snaps[nextSnap]; s.surf.fill(0f); s.dist.fill(false); s.ox = Float.NaN; s.oy = Float.NaN; nextSnap = (nextSnap + 1) % snaps.size; front = s } }
}
