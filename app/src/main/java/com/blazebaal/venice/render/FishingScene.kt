// The fisherman's work as it is seen: the gear lying in your own boat, you on your feet (render/Actor), the rod bending
// under the fish with its reel turning, the line, the float on the real waves, the splashes, the net, the fish in the
// water, in your hands and on the ice, and the camera. core/FishStage says where everything is, this only draws it.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.jobs.FishingRun
import com.blazebaal.venice.jobs.JobBook
import com.blazebaal.venice.ui.Settings
import kotlin.math.*

class FishingScene(private val ctx: Context) {
    private val f get() = JobBook.fishing
    val on get() = FishingRun.on

    // ---------------------------------------------------------------- the models: read on a worker, one put on the GPU a frame
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "fishing-models").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val made = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>()
    @Volatile private var gen = 0
    private var asked = false; private var atlas = 0
    private val parts = arrayOfNulls<Mesh>(NAMES.size * 3)
    /** the rod in pieces, the butt first, then one for each piece of core/RodBend, each from its own joint */
    private val bits = arrayOfNulls<Mesh>(RodBend.N + 1)
    private var thread: Mesh? = null; private var hookM: Mesh? = null; private var worm: Mesh? = null; private var quad: Mesh? = null
    private var fishP: Program? = null; private var ringP: Program? = null
    private class FishRes(val id: String) { var used = 0; val lod = arrayOfNulls<Mesh>(4); var tex = 0; fun free() { for (i in 0..3) { lod[i]?.release(); lod[i] = null }; if (tex != 0) glDeleteTextures(1, intArrayOf(tex), 0); tex = 0 } }
    private val fishes = HashMap<String, FishRes>()

    private fun load() {
        if (asked) return
        asked = true; val g = gen; val fine = !Settings.simple
        worker.execute {
            picture("jobs/gear/gear.webp", g) { atlas = it }
            val t = tube(floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f), 6, -1.5f, 0.80f, 0.86f, 0.88f) { 1f }
            val h = tube(HOOK, 6, -1.88f, 0.55f, 0.56f, 0.58f) { u -> if (u > 0.93f) 0.0003f else 0.0009f }
            val w = tube(WORM, 8, -1.8f, 0.45f, 0.17f, 0.13f) { u -> 0.0024f * (1f - 0.75f * abs(2f * u - 1f).pow(3)) }
            made.add { if (g == gen) { thread = Mesh(t); hookM = Mesh(h); worm = Mesh(w) } }
            for (l in 2 downTo (if (fine) 0 else 1)) for (i in NAMES.indices) {
                if (g != gen) return@execute
                if (l == 0 && i in PLAIN) continue
                val d = readMeshFloats(ctx, "jobs/gear/${NAMES[i]}_$l.mesh") ?: continue
                if (i == ROD) for (v in 0 until d.size / 12) if (d[v * 12] < 0f) d[v * 12] *= BUTT      // a short butt: it stays clear of the legs
                if (i == ROD && l == (if (fine) 0 else 1)) for ((k, q) in split(d).withIndex()) if (q.isNotEmpty()) { MeshIndex.prepare(q); made.add { if (g == gen) bits[k] = Mesh(q) } }
                MeshIndex.prepare(d); made.add { if (g == gen) { parts[i * 3 + l]?.release(); parts[i * 3 + l] = Mesh(d) } }
            }
        }
    }
    /** a picture's own colours, not dimmed by its alpha (the fins are thin there, not dark) */
    private fun picture(path: String, g: Int, put: (Int) -> Unit) {
        try {
            val o = android.graphics.BitmapFactory.Options().apply { inPremultiplied = false }
            val b = ctx.assets.open(path).use { android.graphics.BitmapFactory.decodeStream(it, null, o) } ?: return
            made.add {
                if (g == gen) {
                    val t = IntArray(1); glGenTextures(1, t, 0); glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, t[0]); android.opengl.GLUtils.texImage2D(GL_TEXTURE_2D, 0, b, 0); glGenerateMipmap(GL_TEXTURE_2D)
                    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
                    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE); put(t[0])
                }
                b.recycle()
            }
        } catch (e: Throwable) { android.util.Log.e("Venice", "picture $path", e) }
    }
    private var frameN = 0
    private var top = 0f; private var topV = 0f; private var topX = 1f; private var topY = 0f; private var bub = 0f
    // the landing net: its hoop and handle, and the bag, whose corners are written anew each frame while it is out (core/NetWeave)
    private var hoopM: Mesh? = null; private var gripM: Mesh? = null; private var innerM: Mesh? = null; private var bagM: Mesh? = null; private var weave: FloatArray? = null; private var weaveB: java.nio.FloatBuffer? = null; private var bagStill = false
    private val kept = NetSim(); private var keptFor = ""
    private fun netMeshes() { if (hoopM != null) return; hoopM = Mesh(GearMesh.hoop(0.035f)); gripM = Mesh(GearMesh.netHandle()); innerM = Mesh(GearMesh.netInner())
        bagM = Mesh(null, NetWeave.index.size, indexed = true, verts = NetWeave.VERTS).also { it.fillIndex(NetWeave.index, 0, NetWeave.index.size) }; weave = FloatArray(NetWeave.FLOATS); weaveB = java.nio.ByteBuffer.allocateDirect(NetWeave.FLOATS * 4).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer(); bagStill = false }
    private fun netGone(free: Boolean) { if (free) for (m in arrayOf(hoopM, gripM, innerM, bagM)) m?.release(); hoopM = null; gripM = null; innerM = null; bagM = null; weave = null; weaveB = null; bagStill = false }
    private var trapM: Mesh? = null; private var corkM: Mesh? = null; private var flagM: Mesh? = null; private var webM: Mesh? = null; private var heapM: Mesh? = null; private var ropeM: Mesh? = null
    private fun gearMeshes() { if (trapM != null) return; trapM = Mesh(GearMesh.trap()); corkM = Mesh(GearMesh.cork()); flagM = Mesh(GearMesh.flag()); webM = Mesh(GearMesh.web()); heapM = Mesh(GearMesh.heap()); ropeM = Mesh(tube(floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f), 6, -1.1f, 0.62f, 0.50f, 0.26f) { 1f }) }
    private fun gearGone(free: Boolean) { if (free) for (m in arrayOf(trapM, corkM, flagM, webM, heapM, ropeM)) m?.release(); trapM = null; corkM = null; flagM = null; webM = null; heapM = null; ropeM = null }
    internal fun fish(id: String) { val r = fishes[id] ?: bring(id); r.used = frameN }
    private fun bring(id: String): FishRes {
        // room for it: the one nobody has asked for the longest goes
        if (fishes.size >= 7) { var old: FishRes? = null; for (r in fishes.values) if (r.used < frameN - 1 && (old == null || r.used < old.used)) old = r; old?.let { it.free(); fishes.remove(it.id) } }
        val r = FishRes(id); r.used = frameN; fishes[id] = r; val g = gen
        worker.execute {
            picture("jobs/fish/$id.webp", g) { if (fishes[id] === r) r.tex = it else glDeleteTextures(1, intArrayOf(it), 0) }
            for (l in 3 downTo 0) { if (g != gen) return@execute; val d = readMeshFloats(ctx, "jobs/fish/${id}_$l.mesh") ?: continue; MeshIndex.prepare(d); made.add { if (g == gen && fishes[id] === r) r.lod[l] = Mesh(d) } }
        }
        return r
    }
    /** the shift is over: all of it given back (GL thread) */
    fun release() {
        if (!asked && actor == null) return
        gen++; made.clear()
        for (i in parts.indices) { parts[i]?.release(); parts[i] = null }; for (i in bits.indices) { bits[i]?.release(); bits[i] = null }
        thread?.release(); thread = null; hookM?.release(); hookM = null; worm?.release(); worm = null; quad?.release(); quad = null
        for (r in fishes.values) r.free(); fishes.clear()
        if (atlas != 0) glDeleteTextures(1, intArrayOf(atlas), 0)
        netGone(true); gearGone(true); market.release(); finder.release(); actor?.release(); forget()
    }
    /** the GL context is gone, and everything in it */
    fun lost() { gen++; netGone(false); gearGone(false); made.clear(); parts.fill(null); bits.fill(null); thread = null; hookM = null; worm = null; quad = null; fishes.clear(); actor?.dropContext(); fishP = null; ringP = null; pictP = null; market.lost(); finder.lost(); forget() }
    private fun forget() { atlas = 0; asked = false; actor = null; FishingRun.cardDrawn = false; have = false; feet = false; seen = false; blend = 0f; ringT.fill(9f); lastFish = Float.NaN }

    // ---------------------------------------------------------------- the shoals round about, the market, the fish finder
    val shoals = ShoalArt(this); val market = MarketScene(ctx, this)
    private val finder = PaintedFace(288, 196); private val finderInk = com.blazebaal.venice.ui.FinderPaint(); private var pictP: Program? = null
    /** one of the gear's models for whoever needs it, at a level of detail (0 the finest) */
    internal fun piece(p: Program, m: FloatArray, i: Int, l: Int) { val was = lod; lod = l; show(p, m, i); lod = was }
    /** a fish through the air (world); one lying on its side in the frame [m] */
    internal fun fly(q: Program, sp: FishData.Species, x: Float, y: Float, z: Float, dx: Float, dy: Float, dz: Float, roll: Float, l: Float) { pose(x, y, z, dx, dy, dz, 0.4f * sin(roll), l); one(q, sp, loc, 1f) }
    internal fun lay(q: Program, sp: FishData.Species, m: FloatArray, x: Float, y: Float, z: Float, a: Float, l: Float) { pose(x, y, z, cos(a), sin(a), 0f, 1.45f, l); Mat4.mul(m, loc, tmp); one(q, sp, tmp, 0f) }

    // ---------------------------------------------------------------- the frame
    val stage = FishStage()
    private var deckFor = ""
    private var actor: Actor? = null; private var apart = false
    private val me = FloatArray(16); private var have = false
    private val loc = FloatArray(16); private val tmp = FloatArray(16); private val rodM = FloatArray(16); private val sub = FloatArray(16)
    /** you are up from the wheel and there to be seen: the driver isn't drawn */
    var feet = false; private set
    private val bend = RodBend(); private var load = 0f; private val lat = FloatArray(3); private val bw = floatArrayOf(0f, 0f, 1f)
    private val tip = FloatArray(3); private val slack = FloatArray(3)
    private val fl3 = floatArrayOf(0f, 6f, 0f)
    private var time = 0f; private var waveT = 0f; private var amp = 0f
    // the fish on the line: its mouth in the world, the way it swims
    private val mouth = FloatArray(3); private var swim = 0f; private var tilt = 0f; private var lastFish = Float.NaN; private var lastFishY = 0f; private var lastDepth = 0f; private var vx = 0f; private var vy = 0f; private var vz = 0f
    private var tail = 0f; private var drip = 0f; private var wake = 0f; private var lastT = 0f

    private fun world(m: FloatArray, x: Float, y: Float, z: Float, o: FloatArray) { for (i in 0..2) o[i] = m[i] * x + m[4 + i] * y + m[8 + i] * z + m[12 + i] }
    private fun local(x: Float, y: Float, z: Float, o: FloatArray) { val a = x - me[12]; val b = y - me[13]; val c = z - me[14]; for (i in 0..2) o[i] = me[i * 4] * a + me[i * 4 + 1] * b + me[i * 4 + 2] * c }
    private fun wave(x: Float, y: Float) = Waves.height(x, y, waveT, amp)

    /** once a frame after FishingRun.tick, before anything is drawn. [frame]: the boat's (metres, x to the bow); [boat]: its id;
     *  [seat]: the helm's; [look]: you in the job's clothes; [t], [a]: the water's time and height; [fx]: the spray */
    fun update(dt: Float, frame: FloatArray, boat: String, seat: FloatArray?, look: String, t: Float, a: Float, fx: Effects) {
        if (!on) { if (asked || actor != null) release(); return }
        load(); made.poll()?.invoke()
        frame.copyInto(me); have = true; time += dt; waveT = t; amp = a; frameN++
        val vis = FishingRun.visit; stage.visit = if (vis.busy) vis else null; val gr = f.gear; stage.haul = if (gr.busy) gr else null; stage.deckId = boat
        if (FishingRun.splashAt) { FishingRun.splashAt = false; world(me, stage.deck.sx, FishDeck.side(boat)[0] + 0.45f, 0f, pa); splash(fx, pa[0], pa[1], 0.5f) }
        if (gr.busy) { var n = 0; for (i in gr.items.indices) if (n < 6 && !gr.items[i].c.sp.junk) { fish(gr.items[i].c.sp.id); n++ } }
        // whoever passes goes round somebody who fishes, never alongside
        if (f.away != apart) { apart = f.away; Obstacles.reserved = if (apart) listOf(Pescheria.berth(), floatArrayOf(me[12], me[13], atan2(me[1], me[0]), 15f, 11f, 0f, 1f)) else listOf(Pescheria.berth()) }
        shoals.update(dt, me[12], me[13], t, a, f.away, fx); market.update(dt, me[12], me[13], look)
        if (deckFor != boat) { deckFor = boat; stage.deck = FishDeck.of(boat); bagStill = false }; f.deckId = boat
        if (seat != null) seat.copyInto(stage.seat, 0, 0, 3)
        val s = f; val ph = s.phase
        // ---- where the float or the fish is
        when {
            ph == Fishing.Phase.FLIGHT && s.t >= s.whipS -> local(s.cast.p[0], s.cast.p[1], max(s.cast.p[2], 0f), fl3)
            ph == Fishing.Phase.WAIT || ph == Fishing.Phase.BITE -> local(s.floatX, s.floatY, s.float.z, fl3)
            ph == Fishing.Phase.FIGHT -> { swimming(dt); local(mouth[0], mouth[1], wave(mouth[0], mouth[1]) + max(0f, -s.fight.depth) * 0.6f, fl3) }
        }
        if (ph != Fishing.Phase.FIGHT) lastFish = Float.NaN
        stage.update(dt, s, fl3)
        rod(dt, ph)
        world(me, tip[0], tip[1], tip[2], pa); s.tipX = pa[0]; s.tipY = pa[1]; s.tipZ = pa[2]
        // ---- you: loaded when you come into a shoal, so that nobody waits at the wheel
        if (s.away || s.zone != null || vis.busy || gr.busy || FishingRun.nearGear != null) {
            val o = actor ?: Actor(ctx).also { actor = it }; if (o.belly > 0f) stage.room = max(0f, o.belly - FishStage.SLIM)
            o.want(look); o.update(me, stage.act, dt); feet = stage.up && o.ready || market.feet
        } else { feet = false; actor?.release(); actor = null }
        s.hooked?.let { fish(it.id) }; s.current?.let { fish(it.sp.id) }
        for (i in max(0, s.hold.size - ON_ICE) until s.hold.size) if (s.away) fish(s.hold[i].sp.id)
        tail += dt * (5f + 9f * min(1.5f, stage.fishWag))
        water(dt, ph, fx)
    }
    /** how the hooked fish lies in the water: along its way when it runs, towards the rod when it is drawn in */
    private fun swimming(dt: Float) {
        val s = f; val g = s.fight
        mouth[0] = s.floatX; mouth[1] = s.floatY; mouth[2] = wave(s.floatX, s.floatY) - g.depth
        val home = atan2(s.tipY - s.floatY, s.tipX - s.floatX)
        if (lastFish.isNaN()) { swim = home; vx = 0f; vy = 0f; vz = 0f } else if (dt > 1e-4f) {
            val k = min(1f, dt * 5f); vx += ((s.floatX - lastFish) / dt - vx) * k; vy += ((s.floatY - lastFishY) / dt - vy) * k; vz += ((lastDepth - g.depth) / dt - vz) * min(1f, dt * 12f)
        }
        lastFish = s.floatX; lastFishY = s.floatY; lastDepth = g.depth
        val runs = g.move != FishFight.Move.REST && g.move != FishFight.Move.BACK && vx * vx + vy * vy > 0.12f
        swim += LiveBoats.wrap((if (runs) atan2(vy, vx) else home) - swim) * min(1f, dt * 4f)
        tilt += (atan2(vz, 1.6f).coerceIn(-1.1f, 1.1f) - tilt) * min(1f, dt * 9f)
    }
    private val flex = FloatArray(3); private val flexV = FloatArray(3); private val nowTip = FloatArray(3); private val oldTip = FloatArray(3); private val wasTip = FloatArray(3); private var thrown = false; private var bent = 0f
    /** the rod bent by what pulls at its tip */
    private fun rod(dt: Float, ph: Fishing.Phase) {
        val p = stage.rodP; val d = stage.rodD; val u = stage.rodU; val s = f
        lat[0] = u[1] * d[2] - u[2] * d[1]; lat[1] = u[2] * d[0] - u[0] * d[2]; lat[2] = u[0] * d[1] - u[1] * d[0]
        var gx = 0f; var gy = 0f; var gz = -1f; var pull = 0f
        val landing = ph == Fishing.Phase.LAND && s.landing.sim.hooked
        if (ph == Fishing.Phase.FIGHT || landing || ph == Fishing.Phase.BITE || ph == Fishing.Phase.WAIT) {
            val e = if (landing) stage.hook else fl3
            gx = e[0] - p[0] - d[0] * RodBend.LEN; gy = e[1] - p[1] - d[1] * RodBend.LEN; gz = e[2] - p[2] - d[2] * RodBend.LEN
            pull = when (ph) { Fishing.Phase.FIGHT -> 0.06f + 0.94f * s.fight.gauge.coerceIn(0f, 1.05f); Fishing.Phase.LAND -> 0.16f + 0.05f * s.landing.sim.push; Fishing.Phase.BITE -> 0.10f + 0.24f * s.biteStyle.pull(s.t); else -> 0.02f }
        }
        val l = sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(1e-3f); gx /= l; gy /= l; gz /= l
        load += (pull - load) * min(1f, dt * 13f)
        // how the straight rod's tip is thrown about, and how the blank answers: it lags, comes round, and shivers out
        val held = ph == Fishing.Phase.STANCE || ph == Fishing.Phase.CHARGE || ph == Fishing.Phase.FLIGHT || ph == Fishing.Phase.WAIT || ph == Fishing.Phase.BITE || ph == Fishing.Phase.FIGHT
        for (i in 0..2) nowTip[i] = p[i] + d[i] * RodBend.LEN
        if (!held || !thrown || dt <= 0f) { flex.fill(0f); flexV.fill(0f); wasTip.fill(0f); nowTip.copyInto(oldTip) } else {
            val step = dt / 4f; for (i in 0..2) { val v = (nowTip[i] - oldTip[i]) / dt; val acc = ((v - wasTip[i]) / dt).coerceIn(-420f, 420f); wasTip[i] = v; for (n in 0..3) { flexV[i] += (-FLEX * flex[i] - 7.5f * flexV[i] - acc * 0.42f) * step; flex[i] += flexV[i] * step } } }
        nowTip.copyInto(oldTip); thrown = held
        gx = gx * load + flex[0] / 0.95f; gy = gy * load + flex[1] / 0.95f; gz = gz * load + flex[2] / 0.95f; val all = sqrt(gx * gx + gy * gy + gz * gz); val much = min(1.05f, all); if (all > 1e-4f) { gx /= all; gy /= all; gz /= all }
        val dx = gx * d[0] + gy * d[1] + gz * d[2]; bent = much
        var wx = gx - d[0] * dx; var wy = gy - d[1] * dx; var wz = gz - d[2] * dx; val wl = sqrt(wx * wx + wy * wy + wz * wz)
        if (wl > 1e-2f && much > 0.003f) { wx /= wl; wy /= wl; wz /= wl; bw[0] = wx; bw[1] = wy; bw[2] = wz; bend.solve(much, dx, wl) } else bend.solve(0f, 0f, 1f)
        along(2.575f, -0.0054f, tip)
        for (i in 0..2) slack[i] = tip[i] - p[i] - d[i] * RodBend.LEN
    }
    /** a point of the bent rod in the boat's frame, [x] m from the reel seat, [off] m towards the reel's other side */
    private fun along(x: Float, off: Float, o: FloatArray) {
        val q = (x / RodBend.STEP).coerceIn(0f, RodBend.N - 0.001f); val i = q.toInt(); val k = q - i
        val bx = bend.x[i] + (bend.x[i + 1] - bend.x[i]) * k; val b = bend.w[i] + (bend.w[i + 1] - bend.w[i]) * k; val a = atan2(bend.w[i + 1] - bend.w[i], bend.x[i + 1] - bend.x[i])
        turned(stage.rodU, a, v3); for (n in 0..2) o[n] = stage.rodP[n] + stage.rodD[n] * bx + bw[n] * b + v3[n] * off
    }
    private val v3 = FloatArray(3); private val v4 = FloatArray(3); private val v5 = FloatArray(3)
    /** [v] turned with the rod by [a] from straight towards the pull */
    private fun turned(v: FloatArray, a: Float, o: FloatArray) {
        val d = stage.rodD; val p = v[0] * d[0] + v[1] * d[1] + v[2] * d[2]; val q = v[0] * bw[0] + v[1] * bw[1] + v[2] * bw[2]; val c = cos(a) - 1f; val s = sin(a)
        val kd = p * c - q * s; val kw = p * s + q * c
        for (i in 0..2) o[i] = v[i] + d[i] * kd + bw[i] * kw
    }

    // ---------------------------------------------------------------- the water answers
    private val ringX = FloatArray(RINGS); private val ringY = FloatArray(RINGS); private val ringT = FloatArray(RINGS) { 9f }; private val ringK = FloatArray(RINGS); private var ringN = 0
    private fun ring(x: Float, y: Float, k: Float) { ringX[ringN] = x; ringY[ringN] = y; ringT[ringN] = 0f; ringK[ringN] = k; ringN = (ringN + 1) % RINGS }
    private fun splash(fx: Effects, x: Float, y: Float, k: Float) { ring(x, y, 0.5f + k); fx.drops(x, y, wave(x, y) + 0.03f, (8 + 34 * k).toInt(), 0.5f + 1.3f * k, 1.1f + 2.2f * k, 0.010f + 0.014f * k) }
    private fun cue(c: Int, w: Fishing.What) = c and (1 shl w.ordinal) != 0
    private fun water(dt: Float, ph: Fishing.Phase, fx: Effects) {
        for (i in 0 until RINGS) ringT[i] += dt
        val s = f; val c = FishingRun.takeCues()
        // it smacks down on its side, rolls upright and settles
        topV += (-46f * top - 3.4f * topV) * dt; top += topV * dt
        if (cue(c, Fishing.What.PLOP)) { splash(fx, s.floatX, s.floatY, 0.30f); ring(s.floatX, s.floatY, 0.30f); top = 1.25f; topV = 0f; val a = atan2(s.floatY - s.tipY, s.floatX - s.tipX); topX = cos(a); topY = sin(a) }
        if (cue(c, Fishing.What.NIBBLE)) { ring(s.floatX, s.floatY, 0.35f); topV += 1.6f }
        if (cue(c, Fishing.What.BITE)) { splash(fx, s.floatX, s.floatY, if (s.biteStyle == BiteStyle.YANK) 0.50f else 0.18f); topV += 3f }
        // under it goes: rings where it was, bubbles coming up, the more the harder it is pulled
        if (ph == Fishing.Phase.BITE) { bub -= dt * (0.4f + s.biteStyle.pull(s.t)); if (bub <= 0f) { bub = 0.075f; val a = time * 37f; val r = 0.05f + 0.08f * abs(sin(time * 23f)); val x = s.floatX + cos(a) * r; val y = s.floatY + sin(a) * r; fx.drops(x, y, wave(x, y) + 0.01f, 2, 0.10f, 0.35f, 0.012f); if (sin(a) > 0.4f) ring(x, y, 0.14f) } }
        val size = (s.hookedCm / 70f).coerceIn(0.08f, 1f)
        if (cue(c, Fishing.What.SPLASH)) { if (ph == Fishing.Phase.LAND) { val q = s.landing.splashAt; world(me, q[0], q[1] * s.side, 0f, pb); splash(fx, pb[0], pb[1], (0.12f + 0.75f * size) * s.splashK) } else splash(fx, s.floatX, s.floatY, (0.20f + 0.80f * size) * s.splashK) }
        if (cue(c, Fishing.What.SNAP)) splash(fx, s.floatX, s.floatY, 0.5f)
        wake -= dt
        if (ph == Fishing.Phase.FIGHT && wake <= 0f) {
            // the line cuts the water where it goes in
            val v = sqrt(vx * vx + vy * vy); wake = 0.16f
            if (v > 0.5f && s.fight.depth > 0f) { val b = min(1.2f, s.fight.depth * 0.7f); val x = mouth[0] + cos(atan2(s.tipY - mouth[1], s.tipX - mouth[0])) * b; val y = mouth[1] + sin(atan2(s.tipY - mouth[1], s.tipX - mouth[0])) * b; ring(x, y, 0.22f); fx.drops(x, y, wave(x, y) + 0.02f, 2, 0.35f, 0.7f, 0.008f) }
        }
        drip -= dt
        if (stage.fishShown && drip <= 0f) {
            world(me, stage.fishP[0], stage.fishP[1], stage.fishP[2], pb)
            if (ph == Fishing.Phase.LAND) { val l = s.landing
                if (!l.sim.inside && l.sim.fish) { drip = 0.30f; if (l.sim.wild > 0.3f) splash(fx, pb[0], pb[1], 0.06f + 0.30f * size) else ring(pb[0], pb[1], 0.16f + 0.2f * size) }
                else if (l.step == Landing.Step.RAISE || l.step == Landing.Step.TAKE) { drip = 0.04f + (if (l.step == Landing.Step.TAKE) 0.10f * l.t else 0f); val a = drip * 977f + time * 31f; world(me, stage.hoopC[0] + 0.12f * cos(a), stage.hoopC[1] + 0.12f * sin(a), stage.hoopC[2] - l.sim.deep, pb); fx.drops(pb[0], pb[1], pb[2], 3, 0.10f, 0f, 0.008f) } }
        }
        // let go: it falls back in, once
        if (ph == Fishing.Phase.STOW && !s.kept && s.t >= 1.62f && lastT < 1.62f) { world(me, stage.fishP[0], stage.fishP[1], 0f, pb); splash(fx, pb[0], pb[1], 0.6f) }
        lastT = s.t
    }

    // ---------------------------------------------------------------- what is solid, in the world's own shader
    private fun put(m: FloatArray, x: Float, y: Float, z: Float, xx: Float, xy: Float, xz: Float, yx: Float, yy: Float, yz: Float, zx: Float, zy: Float, zz: Float, o: FloatArray = tmp): FloatArray {
        loc[0] = xx; loc[1] = xy; loc[2] = xz; loc[3] = 0f; loc[4] = yx; loc[5] = yy; loc[6] = yz; loc[7] = 0f; loc[8] = zx; loc[9] = zy; loc[10] = zz; loc[11] = 0f; loc[12] = x; loc[13] = y; loc[14] = z; loc[15] = 1f
        return Mat4.mul(m, loc, o)
    }
    private fun level(x: Float, y: Float, z: Float, a: Float, o: FloatArray = tmp): FloatArray { val c = cos(a); val s = sin(a); return put(me, x, y, z, c, s, 0f, -s, c, 0f, 0f, 0f, 1f, o) }
    private var lod = 1
    private fun part(i: Int): Mesh? { val b = i * 3; return parts[b + lod] ?: parts[b + 1] ?: parts[b + 2] ?: parts[b] }
    private fun show(p: Program, m: FloatArray, i: Int) { val q = part(i) ?: return; p.mat4("uModel", m); q.draw() }

    /** the gear, the rod, the line and the float with the generic program */
    fun draw(p: Program, reflection: Boolean, camX: Float, camY: Float, camZ: Float) {
        if (!have || atlas == 0) return
        glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, atlas); p.i("uAtlas", 6)
        glUniform4f(p.loc("uTilt"), 0f, 0f, 0f, 0f); p.f("uPaintOn", 0f); glUniform1f(p.loc("uDither"), 0f)
        cam[0] = camX; cam[1] = camY; cam[2] = camZ
        val away = sqrt((camX - me[12]).pow(2) + (camY - me[13]).pow(2) + (camZ - me[14]).pow(2))
        lod = if (reflection || away > 15f) 2 else if (stage.up) 0 else 1
        if (reflection) { gears(p); if (stage.up) { rodAndReel(p); floating(p) }; return }
        shoals.buoys(p, camX, camY); market.draw(p, camX, camY) { glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, atlas); p.i("uAtlas", 6) }; market.aboard(p, me, stage)
        if (f.finderLv > 0) { val d = FishDeck.dash(deckFor); show(p, level(d[0], d[1], d[2], 0f), FINDER) }
        gears(p); boxes(p, true); net(p); rodAndReel(p); line(p); floating(p); bait(p)
        p.mat4("uModel", me)
    }
    /** what stands on the floor, into the boat's shadow map */
    fun shadow(p: Program) { if (!have) return; lod = 2; boxes(p, false) }
    private fun boxes(p: Program, all: Boolean) {
        val d = stage.deck; val i = d.ice; val b = d.bait
        show(p, level(i[0], i[1], i[2], i[3], sub), ICEBOX)
        val a = -1.75f * stage.iceLid; show(p, put(sub, 0f, 0.16f, 0.305f, 1f, 0f, 0f, 0f, cos(a), sin(a), 0f, -sin(a), cos(a)), ICELID)
        if (all && stage.iceLid > 0.02f) show(p, sub, ICECHIPS)
        show(p, level(d.bucket[0], d.bucket[1], d.bucket[2], d.bucket[3]), BUCKET); show(p, level(d.coil[0], d.coil[1], d.coil[2], d.coil[3]), COIL)
    }
    private val nx = FloatArray(3); private val ny = FloatArray(3); private val ne = FloatArray(3)
    private fun net(p: Program) {
        netMeshes(); val l = f.landing; val out = l.holding; val c = stage.hoopC; val n = stage.hoopN; val d = stage.netD
        if (!out && keptFor != deckFor) { // as it lies when nobody uses it: let it settle once
            keptFor = deckFor; kept.size(35f, 0f, 0f); kept.floor = stage.deck.floor; kept.laid = true; kept.reset(); ne[0] = c[0]; ne[1] = c[1] * f.side; ne[2] = c[2]; nx[0] = n[0]; nx[1] = n[1] * f.side; nx[2] = n[2]; for (i in 0 until 50) kept.update(1f / 60f, ne, nx, -9f); bagStill = false }
        val r = if (out) l.sim.r else kept.r
        // the hoop turns on its socket: across the handle as far as it goes
        val t = d[0] * n[0] + d[1] * n[1] + d[2] * n[2]; for (i in 0..2) nx[i] = d[i] - n[i] * t; val k = sqrt(nx[0] * nx[0] + nx[1] * nx[1] + nx[2] * nx[2]); if (k < 1e-3f) { nx[0] = 1f; nx[1] = 0f; nx[2] = 0f } else for (i in 0..2) nx[i] /= k
        ny[0] = n[1] * nx[2] - n[2] * nx[1]; ny[1] = n[2] * nx[0] - n[0] * nx[2]; ny[2] = n[0] * nx[1] - n[1] * nx[0]
        p.mat4("uModel", put(me, c[0], c[1], c[2], nx[0] * r, nx[1] * r, nx[2] * r, ny[0] * r, ny[1] * r, ny[2] * r, n[0] * r, n[1] * r, n[2] * r)); hoopM?.draw()
        // the handle: its outer tube from the hand, the inner one from the socket back into it
        val o = stage.netP; for (i in 0..2) ne[i] = c[i] - nx[i] * r * 1.12f - o[i]; val il = sqrt(ne[0] * ne[0] + ne[1] * ne[1] + ne[2] * ne[2]).coerceAtLeast(1e-3f); for (i in 0..2) ne[i] /= il
        var lx = -ne[1]; var ly = ne[0]; val h = sqrt(lx * lx + ly * ly); if (h < 1e-3f) { lx = 0f; ly = 1f } else { lx /= h; ly /= h }; val ux = -ne[2] * ly; val uy = ne[2] * lx; val uz = ne[0] * ly - ne[1] * lx
        p.mat4("uModel", put(me, o[0], o[1], o[2], ne[0], ne[1], ne[2], lx, ly, 0f, ux, uy, uz)); gripM?.draw()
        val cut = min(1f, max(0.05f, il - 0.06f) / GearMesh.INNER); p.mat4("uModel", put(me, c[0] - nx[0] * r * 1.12f, c[1] - nx[1] * r * 1.12f, c[2] - nx[2] * r * 1.12f, ne[0] * cut, ne[1] * cut, ne[2] * cut, lx, ly, 0f, ux, uy, uz)); innerM?.draw()
        // the bag
        val w = weave ?: return; val b = weaveB ?: return; val m = bagM ?: return
        if (out || !bagStill) { val away = sqrt((cam[0] - me[12]).pow(2) + (cam[1] - me[13]).pow(2)); NetWeave.fill(if (out) l.sim.p else kept.p, f.side, max(0.0011f, 0.00038f * away), w); b.clear(); b.put(w); b.flip(); m.fill(b, 0, w.size); bagStill = !out }
        p.mat4("uModel", me); m.draw()
    }
    private fun rodAndReel(p: Program) {
        val o = stage.rodP; val d = stage.rodD; val u = stage.rodU
        put(me, o[0], o[1], o[2], d[0], d[1], d[2], lat[0], lat[1], lat[2], u[0], u[1], u[2], rodM)
        if (bent < 0.004f || bits[RodBend.N] == null) show(p, rodM, ROD) else {
            p.mat4("uModel", rodM); bits[0]?.draw()
            for (i in 0 until RodBend.N) {
                val m = bits[i + 1] ?: continue; val x = bend.x[i]; val w = bend.w[i]; val a = atan2(bend.w[i + 1] - w, bend.x[i + 1] - x)
                turned(d, a, v3); turned(lat, a, v4); turned(u, a, v5)
                p.mat4("uModel", put(me, o[0] + d[0] * x + bw[0] * w, o[1] + d[1] * x + bw[1] * w, o[2] + d[2] * x + bw[2] * w, v3[0], v3[1], v3[2], v4[0], v4[1], v4[2], v5[0], v5[1], v5[2])); m.draw()
            }
        }
        show(p, rodM, REEL)
        val c = cos(stage.rotor); val s = sin(stage.rotor)
        show(p, put(rodM, 0.018f, 0f, FishStage.REEL_Z, 1f, 0f, 0f, 0f, c, s, 0f, -s, c, sub), ROTOR)
        val b = -2.0f * stage.bail; show(p, put(sub, 0.046f, 0f, 0f, cos(b), sin(b), 0f, -sin(b), cos(b), 0f, 0f, 0f, 1f), BAIL)
        show(p, put(rodM, 0.018f + stage.spool, 0f, FishStage.REEL_Z, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), SPOOL)
        val k = cos(stage.crank); val q = sin(stage.crank)
        show(p, put(rodM, FishStage.CRANK_X, 0.024f, FishStage.REEL_Z, k, 0f, -q, 0f, 1f, 0f, q, 0f, k), HANDLE)
    }

    // ---- the nets and the traps
    private val gq = FloatArray(3)
    /** something afloat at (x, y), turned by [a], leaning with the wave */
    private fun afloat(p: Program, m: Mesh?, x: Float, y: Float, a: Float, up: Float, lean: Float) {
        val z = wave(x, y); val ax = ((wave(x + 0.4f, y) - z) * lean).coerceIn(-0.4f, 0.4f); val ay = ((wave(x, y + 0.4f) - z) * lean).coerceIn(-0.4f, 0.4f); val c = cos(a); val s = sin(a); val o = tmp
        o[0] = c; o[1] = s; o[2] = c * ax + s * ay; o[3] = 0f; o[4] = -s; o[5] = c; o[6] = -s * ax + c * ay; o[7] = 0f; val u = 1f / sqrt(1f + ax * ax + ay * ay); o[8] = -ax * u; o[9] = -ay * u; o[10] = u; o[11] = 0f; o[12] = x; o[13] = y; o[14] = z + up; o[15] = 1f; p.mat4("uModel", o); m?.draw()
    }
    private fun rope(p: Program, a: FloatArray, b: FloatArray, r: Float) {
        world(me, a[0], a[1], a[2], pa); world(me, b[0], b[1], b[2], pb); val dx = pb[0] - pa[0]; val dy = pb[1] - pa[1]; val dz = pb[2] - pa[2]; val l = sqrt(dx * dx + dy * dy + dz * dz); if (l < 1e-3f) return
        var ex = -dy / l; var ey = dx / l; val e = sqrt(ex * ex + ey * ey); if (e < 1e-3f) { ex = 1f; ey = 0f } else { ex /= e; ey /= e }; val ux = dx / l; val uy = dy / l; val uz = dz / l; val o = tmp
        o[0] = dx; o[1] = dy; o[2] = dz; o[3] = 0f; o[4] = ex * r; o[5] = ey * r; o[6] = 0f; o[7] = 0f; o[8] = -uz * ey * r; o[9] = uz * ex * r; o[10] = (ux * ey - uy * ex) * r; o[11] = 0f; o[12] = pa[0]; o[13] = pa[1]; o[14] = pa[2]; o[15] = 1f; p.mat4("uModel", o); ropeM?.draw()
    }
    /** the net between two points of the boat, [w] wide along it */
    private fun web(p: Program, a: FloatArray, b: FloatArray, w: Float) { val c = cos(stage.act.yaw); val s = sin(stage.act.yaw); p.mat4("uModel", put(me, a[0] + s * w / 2f, a[1] - c * w / 2f, a[2], -s * w, c * w, 0f, -c, -s, 0f, a[0] - b[0], a[1] - b[1], a[2] - b[2])); webM?.draw() }
    private fun gears(p: Program) {
        val g = f.gear; if (g.set.isEmpty() && !g.busy && !g.laying) return; gearMeshes()
        val wind = 0.6f + 0.2f * sin(time * 0.7f)
        for (i in g.set.indices) {
            val q = g.set.getOrNull(i) ?: continue; if (q.far(cam[0], cam[1]) > 450f) continue; val mine = q === g.piece && g.step >= SetGear.Step.HAUL; val left = if (mine) g.done * q.length else 0f; val rev = mine && g.reversed
            if (!mine || rev) afloat(p, flagM, q.x, q.y, wind, 0f, 0.8f); if (q.kind == SetGear.Kind.NET && (!mine || !rev)) afloat(p, flagM, q.ex, q.ey, wind + 0.2f, 0f, 0.8f)
            if (q.kind == SetGear.Kind.NET) corks(p, q.xy, q.n, left, rev)
        }
        if (g.laying) { val l = g.line; val n = l.size / 2; if (n > 1) { if (lay.size < l.size) lay = FloatArray(l.size + 64); for (i in 0 until n * 2) lay[i] = l[i]; afloat(p, flagM, lay[0], lay[1], wind, 0f, 0.8f); corks(p, lay, n, 0f, false) } }
        if (!g.busy) return
        if (stage.trapShown) { val t = stage.trapP; val c = cos(stage.trapYaw); val s = sin(stage.trapYaw); val k = cos(stage.trapTip); val q = sin(stage.trapTip); p.mat4("uModel", put(me, t[0], t[1], t[2], -s, c, 0f, -c * k, -s * k, q, c * q, s * q, k)); trapM?.draw() }
        val net = g.working == SetGear.Kind.NET && (g.step == SetGear.Step.HAUL || g.step == SetGear.Step.SORT)
        if (stage.roped) { val r = stage.rope; for (i in 0..3) rope(p, r[i], r[i + 1], if (net) 0.009f else 0.007f); if (net) { web(p, r[1], r[0], 1.0f); web(p, r[2], r[1], 0.8f); web(p, r[3], r[4], 0.5f) } }
        if (net) { val c = cos(stage.act.yaw); val s = sin(stage.act.yaw); val d = stage.deck; val k = 0.45f + 0.35f * g.done; p.mat4("uModel", put(me, d.sx + c * 0.24f - s * 0.30f, d.sy + s * 0.24f + c * 0.30f, d.floor, k, 0f, 0f, 0f, k, 0f, 0f, 0f, 0.06f + 0.30f * g.done)); heapM?.draw() }
    }
    private var lay = FloatArray(128)
    /** the corks of a net, from [from] metres on (or up to there from the end, [rev]) */
    private fun corks(p: Program, xy: FloatArray, n: Int, from: Float, rev: Boolean) {
        var len = 0f; for (i in 1 until n) len += hypot(xy[i * 2] - xy[i * 2 - 2], xy[i * 2 + 1] - xy[i * 2 - 1]); var m = 0f; var next = 0.8f
        for (i in 1 until n) { val ax = xy[i * 2 - 2]; val ay = xy[i * 2 - 1]; val dx = xy[i * 2] - ax; val dy = xy[i * 2 + 1] - ay; val l = hypot(dx, dy); if (l < 0.01f) continue
            while (next <= m + l) { val k = (next - m) / l; if (if (rev) next < len - from else next > from) { val x = ax + dx * k; val y = ay + dy * k; val d = hypot(x - cam[0], y - cam[1]); if (d < 130f && (d < 45f || (next / 1.4f).toInt() % 2 == 0)) afloat(p, corkM, x, y, atan2(dy, dx), 0.006f, 1f) }; next += 1.4f }; m += l }
    }
    /** what hangs in the net as it comes over the rail, and what lies on the heap */
    private fun hauled(q: Program) {
        val g = f.gear; if (!g.busy || g.items.isEmpty()) return; val y = stage.act.yaw; val c = cos(y); val s = sin(y); val d = stage.deck; var n = 0
        if (g.working == SetGear.Kind.NET) for (i in g.items.indices) { val e = g.items.getOrNull(i) ?: continue; val l = min(0.55f, e.c.cm / 100f)
            if (!e.aboard) { val k = (e.at - g.done) * g.need / 1.6f; if (k > 1f || !stage.roped) continue; val a = stage.rope[2]; val b = stage.rope[1]; val w = 0.30f * sin(i * 2.4f)
                pose(a[0] + (b[0] - a[0]) * k - s * w + c * 0.04f, a[1] + (b[1] - a[1]) * k + c * w + s * 0.04f, a[2] + (b[2] - a[2]) * k - 0.08f, -s * 0.5f, c * 0.5f, -0.8f, 0.6f, l); Mat4.mul(me, loc, tmp); one(q, e.c.sp, tmp, 1f) }
            else if (n < 9) { val a = i * 2.4f; val r = 0.09f + 0.05f * (n % 4); pose(d.sx + c * 0.24f - s * 0.30f + cos(a) * r, d.sy + s * 0.24f + c * 0.30f + sin(a) * r, d.floor + 0.05f + 0.28f * g.done, cos(a * 1.7f), sin(a * 1.7f), 0f, 1.45f, l); Mat4.mul(me, loc, tmp); one(q, e.c.sp, tmp, if (i % 3 == 0) 0.8f else 0.1f); n++ } }
        else if (stage.trapShown && g.step >= SetGear.Step.ABOARD) for (i in g.items.indices) { if (i > 4) break; val e = g.items.getOrNull(i) ?: continue; val l = min(0.30f, e.c.cm / 100f); val t = stage.trapP; val o = 0.13f * (i - 2)
            pose(t[0] - s * o, t[1] + c * o, t[2] - 0.13f + 0.02f * i, -s, c, 0f, 1.3f, l); Mat4.mul(me, loc, tmp); one(q, e.c.sp, tmp, 0.7f) }
    }

    // ---- the line
    private val cam = FloatArray(3); private val pa = FloatArray(3); private val pb = FloatArray(3); private val end = FloatArray(3); private val flo = FloatArray(3)
    /** the hook hangs from the tip on its bit of line */
    private fun hangs(): Boolean { val s = f; return when (s.phase) { Fishing.Phase.STANCE, Fishing.Phase.CHARGE -> true; Fishing.Phase.FLIGHT -> s.t < s.whipS; Fishing.Phase.PREPARE -> s.t > 4.8f; Fishing.Phase.REBAIT -> !s.rodDown || s.t > FishStage.PICK_S; Fishing.Phase.PACK -> s.t < 0.8f; else -> false } }
    private fun out(): Boolean { val s = f; return s.phase == Fishing.Phase.FLIGHT && s.t >= s.whipS || s.phase == Fishing.Phase.WAIT || s.phase == Fishing.Phase.BITE || s.phase == Fishing.Phase.FIGHT }
    /** a piece of line, never thinner than a pixel */
    private fun seg(p: Program, a: FloatArray, b: FloatArray) {
        var dx = b[0] - a[0]; var dy = b[1] - a[1]; var dz = b[2] - a[2]; val l = sqrt(dx * dx + dy * dy + dz * dz); if (l < 1e-4f) return
        dx /= l; dy /= l; dz /= l
        var ex = -dy; var ey = dx; val el = sqrt(ex * ex + ey * ey); if (el < 1e-3f) { ex = 1f; ey = 0f } else { ex /= el; ey /= el }
        val r = max(0.00025f, 0.00042f * sqrt((a[0] - cam[0]).pow(2) + (a[1] - cam[1]).pow(2) + (a[2] - cam[2]).pow(2)))
        tmp[0] = dx * l; tmp[1] = dy * l; tmp[2] = dz * l; tmp[3] = 0f; tmp[4] = ex * r; tmp[5] = ey * r; tmp[6] = 0f; tmp[7] = 0f
        tmp[8] = -dz * ey * r; tmp[9] = dz * ex * r; tmp[10] = (dx * ey - dy * ex) * r; tmp[11] = 0f; tmp[12] = a[0]; tmp[13] = a[1]; tmp[14] = a[2]; tmp[15] = 1f
        p.mat4("uModel", tmp); thread?.draw()
    }
    private fun line(p: Program) {
        if (thread == null) return
        // off the spool and through the rings
        for (i in 0..2) v4[i] = stage.rodP[i] + stage.rodD[i] * 0.062f + stage.rodU[i] * (FishStage.REEL_Z + 0.019f)
        world(me, v4[0], v4[1], v4[2], pa)
        for (g in 0 until GUIDES.size step 2) { along(GUIDES[g], GUIDES[g + 1], v4); world(me, v4[0], v4[1], v4[2], pb); seg(p, pa, pb); pb.copyInto(pa) }
        val s = f
        if (hangs()) { hook(end); hung(flo); seg(p, pa, flo); flo[2] -= 0.10f; seg(p, flo, end); return }
        if (s.phase == Fishing.Phase.LAND && s.landing.sim.hooked) { world(me, stage.hook[0], stage.hook[1], stage.hook[2], end); seg(p, pa, end); return }
        if (!out()) return
        when (s.phase) { Fishing.Phase.FIGHT -> mouth.copyInto(end); Fishing.Phase.FLIGHT -> s.cast.p.copyInto(end); else -> { end[0] = s.floatX; end[1] = s.floatY; end[2] = s.float.z - 0.02f } }
        val tx = pa[0]; val ty = pa[1]; val tz = pa[2]; val d = sqrt((end[0] - tx).pow(2) + (end[1] - ty).pow(2) + (end[2] - tz).pow(2))
        val sag = when (s.phase) { Fishing.Phase.FLIGHT -> -0.045f * d; Fishing.Phase.WAIT -> min(0.075f * d, 1.3f); Fishing.Phase.BITE -> 0.02f * d; else -> 0.06f * d * (1f - s.fight.gauge / 0.35f).coerceIn(0f, 1f) }
        for (i in 1..LINE) {
            val u = i.toFloat() / LINE; pb[0] = tx + (end[0] - tx) * u; pb[1] = ty + (end[1] - ty) * u; pb[2] = tz + (end[2] - tz) * u - sag * 4f * u * (1f - u)
            // slack line lies on the water, it doesn't hang through it
            if (sag > 0f && i < LINE && pb[2] < 0.3f) pb[2] = max(pb[2], wave(pb[0], pb[1]) + 0.004f)
            seg(p, pa, pb); pb.copyInto(pa)
        }
    }
    /** the hook, world; a whipped rod takes it along */
    private fun hook(o: FloatArray) { val h = stage.hook; val k = if (f.phase == Fishing.Phase.PREPARE || f.phase == Fishing.Phase.REBAIT) 0f else 1f; world(me, h[0] + slack[0] * k, h[1] + slack[1] * k, h[2] + slack[2] * k, o) }
    /** the float on the hanging line, world */
    private fun hung(o: FloatArray) { hook(v5); world(me, tip[0], tip[1], tip[2], v4); val l = sqrt((v4[0] - v5[0]).pow(2) + (v4[1] - v5[1]).pow(2) + (v4[2] - v5[2]).pow(2)).coerceAtLeast(0.01f); val k = min(0.55f, 0.34f / l); for (i in 0..2) o[i] = v5[i] + (v4[i] - v5[i]) * k }
    /** where the work light hangs while you fish (world): over your shoulder, towards the side you fish from; false: none */
    fun workLight(o: FloatArray): Boolean { if (!have || !stage.up || !f.away) return false; world(me, stage.act.x - 0.35f, stage.act.y + f.side * 0.55f, stage.act.z + 2.35f, o); return true }
    private fun floating(p: Program) {
        val s = f; var lx = 0f; var ly = 0f
        if (hangs()) hung(flo) else if (!out()) return else when (s.phase) {
            Fishing.Phase.FLIGHT -> s.cast.p.copyInto(flo)
            Fishing.Phase.FIGHT -> {
                // it runs up the line, an arm's length before the fish
                val d = sqrt((s.tipX - mouth[0]).pow(2) + (s.tipY - mouth[1]).pow(2) + (s.tipZ - mouth[2]).pow(2)).coerceAtLeast(0.1f); val k = min(0.5f, 0.85f / d)
                flo[0] = mouth[0] + (s.tipX - mouth[0]) * k; flo[1] = mouth[1] + (s.tipY - mouth[1]) * k; flo[2] = min(mouth[2] + (s.tipZ - mouth[2]) * k, wave(flo[0], flo[1]) + 0.05f + max(0f, -s.fight.depth) * (1f - k)); lx = (s.tipX - mouth[0]) / d; ly = (s.tipY - mouth[1]) / d
            }
            else -> { flo[0] = s.floatX; flo[1] = s.floatY; flo[2] = s.float.z; lx = s.float.leanX + topX * tan(top.coerceIn(-1.35f, 1.35f)); ly = s.float.leanY + topY * tan(top.coerceIn(-1.35f, 1.35f)) }
        }
        // far away it is drawn larger, or nobody would see it dip
        // (the same size in the picture near and far; it goes under as much deeper as it is larger, so that a bite reads at any distance)
        val k = if (hangs()) 1f else (sqrt((flo[0] - cam[0]).pow(2) + (flo[1] - cam[1]).pow(2)) * tan(fov * 0.00872665f) * 0.8f).coerceIn(1f, 5f)
        if (s.phase == Fishing.Phase.WAIT || s.phase == Fishing.Phase.BITE) { val w = wave(flo[0], flo[1]); if (flo[2] < w) flo[2] = w + (flo[2] - w) * k }
        val l = sqrt(lx * lx + ly * ly + 1f); val zx = lx / l; val zy = ly / l; val zz = 1f / l; val xl = sqrt(zz * zz + zx * zx); val ax = zz / xl; val az = -zx / xl
        val m = tmp; m[0] = ax * k; m[1] = 0f; m[2] = az * k; m[3] = 0f; m[4] = zy * az * k; m[5] = (zz * ax - zx * az) * k; m[6] = -zy * ax * k; m[7] = 0f; m[8] = zx * k; m[9] = zy * k; m[10] = zz * k; m[11] = 0f; m[12] = flo[0]; m[13] = flo[1]; m[14] = flo[2]; m[15] = 1f
        show(p, m, FLOAT)
    }
    private fun at(p: Program, o: FloatArray, m: Mesh?) { if (m == null) return; val t = tmp; t.fill(0f); val c = cos(me4()); val s = sin(me4()); t[0] = c; t[1] = s; t[4] = -s; t[5] = c; t[10] = 1f; t[12] = o[0]; t[13] = o[1]; t[14] = o[2]; t[15] = 1f; p.mat4("uModel", t); m.draw() }
    private fun me4() = atan2(me[1], me[0]) + stage.act.yaw
    private fun bait(p: Program) {
        if (hangs()) { hook(end); if (sqrt((end[0] - cam[0]).pow(2) + (end[1] - cam[1]).pow(2)) < 7f) { at(p, end, hookM); if (stage.baited) { end[2] -= 0.018f; at(p, end, worm) } } }
        else if (f.phase == Fishing.Phase.FLIGHT) { f.cast.p.copyInto(end); end[2] -= 0.30f; at(p, end, worm) }
        if (stage.pinched) { world(me, stage.pinch[0], stage.pinch[1], stage.pinch[2], end); at(p, end, worm) }
    }

    // ---------------------------------------------------------------- you and the fish
    fun people(vp: FloatArray, sun: FloatArray, sunCol: FloatArray, sky: FloatArray, eye: FloatArray) {
        if (!have) return
        if (feet && !market.feet) actor?.draw(vp, mine && blend > 0.6f, sun, sunCol, sky, eye, 1f)
        market.people(vp, sun, sunCol, sky, eye)
    }
    /** after [people], with GL as the world's passes leave it */
    fun fishes(vp: FloatArray, sun: FloatArray, sunCol: FloatArray, sky: FloatArray, eye: FloatArray) {
        if (!have) return
        val s = f; val ph = s.phase; val fight = ph == Fishing.Phase.FIGHT && s.fight.depth < 0.7f; val mine = stage.up && (fight || stage.fishShown || stage.iceLid >= 0.02f)
        if (!mine && !f.gear.busy && !shoals.jumping && !(market.near && FishingRun.visit.busy)) return
        val q = fishP ?: Program(FISH_VS, FISH_FS, "fish").also { fishP = it }
        q.use(); q.f("uOut", 0f); q.mat4("uVP", vp); q.vec3("uCam", eye[0], eye[1], eye[2]); q.vec3("uSunDir", sun); q.vec3("uSunCol", sunCol[0], sunCol[1], sunCol[2]); q.vec3("uSkyAmb", sky[0], sky[1], sky[2]); q.i("uTex", 6)
        cam[0] = eye[0]; cam[1] = eye[1]; cam[2] = eye[2]
        shoals.jumpers(q); if (FishingRun.visit.busy) market.fishes(q, me, stage)
        hauled(q); if (!mine || f.gear.busy) return
        if (stage.iceLid >= 0.02f) for (n in max(0, s.hold.size - ON_ICE) until s.hold.size) {
            // the last ones on the ice, side by side; the one in your hands isn't there yet
            val c = s.hold[n]; if (c === s.current && stage.fishShown) continue
            val i = stage.deck.ice; val k = n % ON_ICE; val a = i[3] + 0.16f * (k - 1.5f); val off = 0.055f * (k - 1.5f); val l = min(0.46f, c.cm / 100f)
            pose(i[0] - sin(i[3]) * off, i[1] + cos(i[3]) * off, i[2] + 0.180f + 0.008f * k, cos(a), sin(a), 0f, 1.45f, l); Mat4.mul(me, loc, tmp); one(q, c.sp, tmp, 0f)
        }
        val sp = s.current?.sp ?: s.hooked ?: return; val len = (s.current?.cm ?: s.hookedCm) / 100f
        if (fight) {
            val g = s.fight; val wild = if (g.move == FishFight.Move.THRASH || g.move == FishFight.Move.JUMP) 1f else 0f
            val a = swim + wild * 0.45f * sin(time * 19f); val c = cos(tilt); val dx = cos(a) * c; val dy = sin(a) * c; val dz = sin(tilt)
            pose(mouth[0] - dx * len * 0.47f, mouth[1] - dy * len * 0.47f, mouth[2] - dz * len * 0.47f, dx, dy, dz, wild * 0.8f * sin(time * 13f), len); one(q, sp, loc, 0.5f + wild)
        } else if (stage.fishShown) {
            val p = stage.fishP; val d = stage.fishD; pose(p[0], p[1], p[2], d[0], d[1], d[2], stage.fishRoll, len); Mat4.mul(me, loc, tmp)
            // in the water it lies on the real wave, in your hands with the boat
            val w = when (ph) { Fishing.Phase.STOW -> if (s.kept) 0f else ((s.t - 1.3f) / 0.35f).coerceIn(0f, 1f); else -> 0f }
            if (w > 0f) tmp[14] += (wave(tmp[12], tmp[13]) + p[2] - tmp[14]) * w
            bendY = stage.fishBend[0]; bendZ = stage.fishBend[1]; one(q, sp, tmp, stage.fishWag); bendY = 0f; bendZ = 0f
        }
    }
    /** into [loc]: length [l], its head along d (unit), turned by [roll] about that */
    private fun pose(x: Float, y: Float, z: Float, dx: Float, dy: Float, dz: Float, roll: Float, l: Float) {
        val h = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-3f); val lx = -dy / h; val ly = dx / h
        val ux = -dz * ly; val uy = dz * lx; val uz = dx * ly - dy * lx; val c = cos(roll) * l; val s = sin(roll) * l
        loc[0] = dx * l; loc[1] = dy * l; loc[2] = dz * l; loc[3] = 0f; loc[4] = lx * c + ux * s; loc[5] = ly * c + uy * s; loc[6] = uz * s; loc[7] = 0f
        loc[8] = ux * c - lx * s; loc[9] = uy * c - ly * s; loc[10] = uz * c; loc[11] = 0f; loc[12] = x; loc[13] = y; loc[14] = z; loc[15] = 1f
    }
    private var bendY = 0f; private var bendZ = 0f
    private fun one(q: Program, sp: FishData.Species, m: FloatArray, wag: Float) {
        val r = fishes[sp.id] ?: return; if (r.tex == 0) return
        val d = sqrt((m[12] - cam[0]).pow(2) + (m[13] - cam[1]).pow(2) + (m[14] - cam[2]).pow(2)); val l = if (d < 3.5f) 0 else if (d < 9f) 1 else if (d < 24f) 2 else 3
        val g = r.lod[l] ?: r.lod[min(3, l + 1)] ?: r.lod[3] ?: r.lod[2] ?: r.lod[1] ?: r.lod[0] ?: return
        glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, r.tex)
        q.mat4("uModel", m); q.f("uWag", if (sp.id == "moeca" || sp.id == "sepa" || sp.id == "canocia") wag * 0.012f else wag * 0.085f); q.f("uBeat", tail % 6.2831855f)
        glUniform2f(q.loc("uBend"), bendY, bendZ)
        // what is solid first, then the fins with the light through them
        q.f("uFins", 0f); g.draw()
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        q.f("uFins", 1f); g.draw()
        glDepthMask(true); glDisable(GL_BLEND)
    }
    /** the rings on the water, once the water is drawn; [light]: the sky's */
    fun rings(vp: FloatArray, light: FloatArray) {
        if (!have) return
        val l = shoals.life; var any = l.near != null; for (i in 0 until RINGS) if (ringT[i] < RING_S) any = true
        val aim = f.phase == Fishing.Phase.LAND && f.landing.step == Landing.Step.AIM; any = any || aim
        if (!any) return
        val q = ringP ?: Program(RING_VS, RING_FS, "rings").also { ringP = it }
        val m = square()
        glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE); glDepthMask(false)
        q.use(); q.mat4("uVP", vp); q.vec3("uCol", light[0], light[1], light[2])
        for (i in 0 until RINGS) { val t = ringT[i]; if (t >= RING_S) continue
            q.vec3("uAt", ringX[i], ringY[i], wave(ringX[i], ringY[i]) + 0.035f); q.f("uR", ringK[i] * (0.12f + 0.85f * t)); q.f("uK", 0.55f * (1f - t / RING_S) * min(1f, ringK[i] * 1.6f)); m.draw() }
        // where the net's hoop is under the water: the drag moves it
        if (aim) { world(me, stage.hoopC[0], stage.hoopC[1], 0f, end); q.vec3("uAt", end[0], end[1], wave(end[0], end[1]) + 0.04f); q.f("uR", f.landing.sim.r * 1.25f); q.f("uK", 1.1f + 0.3f * sin(time * 5f)); m.draw() }
        for (i in 0 until ShoalLife.RINGS) { val t = l.ringT[i]; if (t >= ShoalLife.RING_S) continue; val x = l.ringX[i]; val y = l.ringY[i]
            q.vec3("uAt", x, y, wave(x, y) + 0.035f); q.f("uR", l.ringK[i] * (0.15f + 1.1f * t)); q.f("uK", 0.42f * (1f - t / ShoalLife.RING_S)); m.draw() }
        glDepthMask(true); glDisable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
    }

    /** what is written on things: the market's board and scale, the fish finder's screen ([glow]: how bright a lit screen is here) */
    fun faces(vp: FloatArray, eye: FloatArray, sky: FloatArray, night: Float, glow: Float) {
        if (!have) return
        val dash = f.finderLv > 0 && sqrt((eye[0] - me[12]).pow(2) + (eye[1] - me[13]).pow(2)) < 6f
        if (!dash && !market.near) return
        val q = pictP ?: Program(PaintedFace.VS, PaintedFace.FS, "faces").also { pictP = it }; val m = square()
        q.use(); q.mat4("uVP", vp); glDisable(GL_CULL_FACE)
        if (dash) {
            finder.paint(FishingRun.sounder.head) { c -> finderInk.draw(c, 0f, 0f, 288f, 196f, FishingRun.sounder, f.finderLv) }
            val d = FishDeck.dash(deckFor); put(me, d[0] - 0.0245f, d[1] + 0.012f, d[2] + 0.112f, 0f, -0.070f, 0f, 0f, 0f, 0.047f, -1f, 0f, 0f, sub); finder.draw(q, sub, m, glow, glow, glow)
        }
        market.faces(q, m, sky, night, glow)
    }
    private fun square() = quad ?: Mesh(floatArrayOf(-1f, -1f, 0f, 0f, 0f, 1f, -1f, 0f, 1f, 0f, 1f, 1f, 0f, 1f, 1f, -1f, -1f, 0f, 0f, 0f, 1f, 1f, 0f, 1f, 1f, -1f, 1f, 0f, 0f, 1f), 5, intArrayOf(3, 2)).also { quad = it }

    // ---------------------------------------------------------------- the catch card's window
    /** the fish itself, turned by the player's finger, over the finished picture ([w] x [h] px, the screen's own buffer) */
    fun card(w: Int, h: Int) {
        val r = FishingRun.cardPic; val c = f.current
        if (!on || r == null || c == null || f.phase != Fishing.Phase.CARD) { FishingRun.cardDrawn = false; return }
        val o = fishes[c.sp.id]; if (o == null || o.tex == 0 || o.lod.all { it == null }) { FishingRun.cardDrawn = false; return }
        val x = (r[0] * w).toInt(); val y = ((1f - r[3]) * h).toInt(); val pw = ((r[2] - r[0]) * w).toInt(); val ph = ((r[3] - r[1]) * h).toInt(); if (pw < 8 || ph < 8) return
        glViewport(x, y, pw, ph); glScissor(x, y, pw, ph); glEnable(GL_SCISSOR_TEST); glClearColor(0.05f, 0.15f, 0.24f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT); glDisable(GL_SCISSOR_TEST); glColorMask(true, true, true, false)
        val q = fishP ?: Program(FISH_VS, FISH_FS, "fish").also { fishP = it }
        // as near as the whole fish fits, long or tall
        val a = pw.toFloat() / ph; val k = tan(0.25f); val d = max(0.56f / (k * a), 0.34f / k) / FishingRun.cardZoom + 0.12f
        q.use(); q.mat4("uVP", Mat4.mul(Mat4.perspective(0.5f, a, 0.05f, 12f), Mat4.lookAt(0f, -d, 0f, 0f, 0f, 0f, 0f, 0f, 1f))); q.vec3("uCam", 0f, -d, 0f)
        q.vec3("uSunDir", -0.40f, -0.66f, 0.636f); q.vec3("uSunCol", 1.5f, 1.44f, 1.32f); q.vec3("uSkyAmb", 0.50f, 0.56f, 0.64f); q.i("uTex", 6); q.f("uOut", 1f)
        cam[0] = 0f; cam[1] = -d; cam[2] = 0f
        val cy = cos(FishingRun.cardYaw); val sy = sin(FishingRun.cardYaw); val cp = cos(FishingRun.cardPitch); val sp = sin(FishingRun.cardPitch); val m = tmp; m.fill(0f)
        m[0] = cy; m[1] = sy * cp; m[2] = sy * sp; m[4] = -sy; m[5] = cy * cp; m[6] = cy * sp; m[9] = -sp; m[10] = cp; m[15] = 1f
        one(q, c.sp, m, 0.25f); q.f("uOut", 0f)
        glColorMask(true, true, true, true); glViewport(0, 0, w, h); FishingRun.cardDrawn = true
    }

    // ---------------------------------------------------------------- the camera
    private val se = FloatArray(3); private val sl = FloatArray(3); private val ce = FloatArray(3); private val cl = FloatArray(3); private var cf = 50f; private var lastCut = 0; private var seen = false; private var blend = 0f
    /** where the picture is taken from, what it looks at (world), its field of view (deg): valid when [film] says so */
    val eye = FloatArray(3); val look = FloatArray(3); var fov = 50f; private set; private var mine = false; private var lens = 68f
    /** [view]: the game's own camera at (x, y, z), [own] its field of view: the film grows out of it and goes back into it.
     *  A new shot (FishStage.cut) is there at once, within a shot the camera glides */
    fun film(dt: Float, view: FloatArray, x: Float, y: Float, z: Float, own: Float): Boolean {
        val vis = FishingRun.visit; val shore = vis.ashore
        val up = have && on && (stage.up || shore)
        // through your own eyes, if that is the view you chose: the head goes where the work is
        val was = mine; mine = up && !shore && com.blazebaal.venice.ui.Controls.cameraMode == 2 && feet && actor?.ready == true
        if (mine != was) seen = false
        if (mine) { val a = actor!!; local(a.eye[0], a.eye[1], a.eye[2], pb); val s = f; val ph = s.phase; val c = cos(stage.act.yaw); val n = sin(stage.act.yaw)
            // (a little before the eyes, or the brow is in the picture)
            pb[0] += c * 0.07f; pb[1] += n * 0.07f; val out = ph == Fishing.Phase.WAIT || ph == Fishing.Phase.BITE || ph == Fishing.Phase.FIGHT || ph == Fishing.Phase.FLIGHT && s.t > s.whipS
            // (the head a little to the right of the rod, or it stands before the float)
            if (out) { pb[0] += n * 0.12f; pb[1] -= c * 0.12f }
            // (watching the float the eye narrows on it, the farther the more)
            lens = if (out) { val d = sqrt((fl3[0] - pb[0]).pow(2) + (fl3[1] - pb[1]).pow(2)); 68f - 30f * ((d - 4f) / 16f).coerceIn(0f, 1f) } else 68f
            when { ph == Fishing.Phase.LAND && s.landing.step <= Landing.Step.RAISE -> for (i in 0..2) pa[i] = stage.hoopC[i] * 0.6f + (if (stage.fishShown) stage.fishP[i] else stage.hoopC[i]) * 0.4f
                stage.fishShown -> stage.fishP.copyInto(pa)
                out -> { val d = sqrt((fl3[0] - pb[0]).pow(2) + (fl3[1] - pb[1]).pow(2)).coerceAtLeast(0.5f); val u = min(1f, 4f / d); pa[0] = pb[0] + (fl3[0] - pb[0]) * u; pa[1] = pb[1] + (fl3[1] - pb[1]) * u; pa[2] = pb[2] + (fl3[2] - pb[2]) * u - 0.10f }
                ph == Fishing.Phase.STANCE || ph == Fishing.Phase.CHARGE || ph == Fishing.Phase.FLIGHT -> { pa[0] = pb[0] + c * 4f; pa[1] = pb[1] + n * 4f; pa[2] = pb[2] - 0.75f }
                else -> { pa[0] = pb[0] + c * 0.9f; pa[1] = pb[1] + n * 0.9f; pa[2] = pb[2] - 0.55f - 0.5f * stage.act.bend } } }
        blend = (blend + (if (up) dt else -dt) / 1.1f).coerceIn(0f, 1f)
        if (blend <= 0f || !have) { seen = false; blend = 0f; return false }
        if (up) {
            // ashore the market says where from; both in the boat's frame, so that one glides into the other
            if (mine) { pb.copyInto(se); pa.copyInto(sl) } else if (shore) { market.world(vis.eye, pa); local(pa[0], pa[1], pa[2], se); market.world(vis.look, pa); local(pa[0], pa[1], pa[2], sl) } else { stage.eye.copyInto(se); stage.look.copyInto(sl) }
            val sf = if (mine) lens else if (shore) vis.fov else stage.fov; val cutN = if (mine) 777777 else if (shore) 100000 + vis.cut else stage.cut
            if (!seen || cutN != lastCut) { se.copyInto(ce); sl.copyInto(cl); cf = sf; if (seen) blend = 1f; seen = true; lastCut = cutN }
            else { val k = 1f - exp(-dt * (if (mine) 5f else if (shore) vis.follow else stage.follow)); val ek = if (mine) 1f - exp(-dt * 26f) else k; for (i in 0..2) { ce[i] += (se[i] - ce[i]) * ek; cl[i] += (sl[i] - cl[i]) * k }; cf += (sf - cf) * k }
        }
        // the player looks about: round the person, the way the finger went
        if (!FishingRun.peeking) { val r = exp(-dt * 1.6f); FishingRun.peekYaw *= r; FishingRun.peekPitch *= r }
        val py = FishingRun.peekYaw; val pp = FishingRun.peekPitch; se[0] = ce[0]; se[1] = ce[1]; se[2] = ce[2]; sl[0] = cl[0]; sl[1] = cl[1]; sl[2] = cl[2]
        if (mine && (abs(py) > 0.003f || abs(pp) > 0.003f)) { val dx = sl[0] - se[0]; val dy = sl[1] - se[1]; val c = cos(py); val s = sin(py); sl[0] = se[0] + dx * c - dy * s; sl[1] = se[1] + dx * s + dy * c; sl[2] -= pp * sqrt(dx * dx + dy * dy) }
        else if (!shore && (abs(py) > 0.003f || abs(pp) > 0.003f)) { val ox = stage.act.x; val oy = stage.act.y; val c = cos(py); val s = sin(py); for (o in arrayOf(se, sl)) { val dx = o[0] - ox; val dy = o[1] - oy; o[0] = ox + dx * c - dy * s; o[1] = oy + dx * s + dy * c }; se[2] += pp * 1.6f; sl[2] -= pp * 1.2f }
        FishingRun.view = atan2(sl[1] - se[1], sl[0] - se[0])
        world(me, se[0], se[1], se[2], eye); world(me, sl[0], sl[1], sl[2], look); eye[2] = max(eye[2], wave(eye[0], eye[1]) + 0.35f)
        val k = blend * blend * (3f - 2f * blend); fov = own + (cf - own) * k
        if (k < 1f) {
            val far = sqrt((look[0] - eye[0]).pow(2) + (look[1] - eye[1]).pow(2) + (look[2] - eye[2]).pow(2)).coerceAtLeast(1f)
            pa[0] = x; pa[1] = y; pa[2] = z
            for (i in 0..2) { look[i] = pa[i] - view[2 + 4 * i] * far + (look[i] - pa[i] + view[2 + 4 * i] * far) * k; eye[i] = pa[i] + (eye[i] - pa[i]) * k }
        }
        return true
    }

    companion object {
        /** how much of the grip behind the reel is kept */ private const val BUTT = 0.56f; /** how stiff the blank is (1/s2): about two and a half swings a second */ private const val FLEX = 250f
        private const val ROD = 0; private const val REEL = 1; private const val ROTOR = 2; private const val BAIL = 3; private const val SPOOL = 4; private const val HANDLE = 5; private const val FLOAT = 6; private const val ICEBOX = 7
        private const val ICELID = 8; private const val ICECHIPS = 9; private const val BUCKET = 10; private const val BAITBOX = 11; private const val BAITLID = 12; private const val COIL = 13; private const val LANDNET = 14
        internal const val BUOY = 15; internal const val CRATE = 16; internal const val TABLE = 17; internal const val SCALE = 18; private const val FINDER = 19
        private val NAMES = arrayOf("rod", "reel_body", "reel_rotor", "reel_bail", "reel_spool", "reel_handle", "float", "icebox", "icelid", "icechips", "bucket", "baitbox", "baitlid", "coil", "landnet", "buoy", "crate", "table", "scale", "finder")
        /** never seen close up: no finest model */
        private val PLAIN = intArrayOf(BUCKET, COIL)
        private const val ON_ICE = 4; private const val RINGS = 20; private const val RING_S = 2.2f; private const val LINE = 14
        /** the rings on the rod: how far from the reel seat, how far under the blank (tools/blender/jobs/fishing_gear.py) */
        private val GUIDES = floatArrayOf(0.80f, -0.0373f, 1.32f, -0.0264f, 1.72f, -0.0198f, 2.05f, -0.0150f, 2.33f, -0.0111f, 2.575f, -0.0054f)
        /** the hook hanging by its eye, a worm hanging in a curl */
        private val HOOK = floatArrayOf(0f, 0f, 0f, 0f, 0f, -0.008f, 0f, 0f, -0.017f, 0.0015f, 0f, -0.0215f, 0.0050f, 0f, -0.0235f, 0.0085f, 0f, -0.0215f, 0.0098f, 0f, -0.0175f, 0.0090f, 0f, -0.0135f)
        private val WORM = floatArrayOf(-0.004f, 0f, 0.012f, 0.001f, 0.003f, 0.006f, 0.004f, 0f, 0f, 0.001f, -0.003f, -0.007f, -0.004f, 0f, -0.014f, 0.001f, 0.004f, -0.021f, 0.005f, 0.001f, -0.028f, 0.002f, -0.003f, -0.034f)

        /** a round thread along [pts] (x, y, z ...), [r](0..1) thick, in the .mesh layout */
        private fun tube(pts: FloatArray, sides: Int, code: Float, cr: Float, cg: Float, cb: Float, r: (Float) -> Float): FloatArray {
            val n = pts.size / 3; val o = FloatArray((n - 1) * sides * 6 * 12); var k = 0
            val fr = Array(n) { i ->
                val a = max(0, i - 1) * 3; val b = min(n - 1, i + 1) * 3; var x = pts[b] - pts[a]; var y = pts[b + 1] - pts[a + 1]; var z = pts[b + 2] - pts[a + 2]; val l = sqrt(x * x + y * y + z * z); x /= l; y /= l; z /= l
                // across: y as far as it goes, then the third
                val d = y; var ax = -x * d; var ay = 1f - y * d; var az = -z * d; val m = sqrt(ax * ax + ay * ay + az * az).coerceAtLeast(1e-4f); ax /= m; ay /= m; az /= m
                floatArrayOf(ax, ay, az, y * az - z * ay, z * ax - x * az, x * ay - y * ax)
            }
            fun v(i: Int, j: Int) {
                val t = j * 2f * PI.toFloat() / sides; val c = cos(t); val s = sin(t); val q = fr[i]; val nx = q[0] * c + q[3] * s; val ny = q[1] * c + q[4] * s; val nz = q[2] * c + q[5] * s; val w = r(i / (n - 1f))
                o[k++] = pts[i * 3] + nx * w; o[k++] = pts[i * 3 + 1] + ny * w; o[k++] = pts[i * 3 + 2] + nz * w; o[k++] = nx; o[k++] = ny; o[k++] = nz; o[k++] = 0f; o[k++] = 0f; o[k++] = code; o[k++] = cr; o[k++] = cg; o[k++] = cb
            }
            for (i in 0 until n - 1) for (j in 0 until sides) { v(i, j); v(i + 1, j); v(i + 1, j + 1); v(i, j); v(i + 1, j + 1); v(i, j + 1) }
            return o
        }
        /** the rod's triangles by the piece of core/RodBend they belong to */
        private fun split(d: FloatArray): Array<FloatArray> {
            val n = d.size / 36; val of = IntArray(n) { t -> val x = (d[t * 36] + d[t * 36 + 12] + d[t * 36 + 24]) / 3f; if (x < 0f) 0 else 1 + min(RodBend.N - 1, (x / RodBend.STEP).toInt()) }
            val many = IntArray(RodBend.N + 1); for (k in of) many[k]++
            val o = Array(RodBend.N + 1) { FloatArray(many[it] * 36) }; many.fill(0)
            for (t in 0 until n) { val k = of[t]; val a = o[k]; val b = many[k]++ * 36; System.arraycopy(d, t * 36, a, b, 36); if (k > 0) for (v in 0..2) a[b + v * 12] -= (k - 1) * RodBend.STEP }
            return o
        }
        private const val FISH_VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aN; layout(location=2) in vec2 aUv; layout(location=3) in vec4 aA;
uniform mat4 uVP; uniform mat4 uModel; uniform float uWag; uniform float uBeat; uniform vec2 uBend;
out highp vec3 vW; out vec3 vN; out highp vec2 vUv; out vec3 vA;
void main() {
    // the body bends more and more towards the tail
    float s = clamp(0.5 - aP.x, 0.0, 1.0); vec3 p = aP; p.y += uWag * s * s * 1.6 * sin(uBeat - s * 2.6); p.yz += uBend * s * s;
    float g = uWag * 3.2 * s * sin(uBeat - s * 2.6);
    vec4 w = uModel * vec4(p, 1.0); vW = w.xyz; vN = mat3(uModel) * vec3(aN.x + g * aN.y, aN.y, aN.z); vUv = aUv; vA = aA.yzw; gl_Position = uVP * w;
}
"""
        private const val FISH_FS = """#version 300 es
precision mediump float;
in highp vec3 vW; in vec3 vN; in highp vec2 vUv; in vec3 vA;
uniform sampler2D uTex; uniform highp vec3 uCam; uniform vec3 uSunDir; uniform vec3 uSunCol; uniform vec3 uSkyAmb; uniform float uFins; uniform float uOut;
out vec4 o;
void main() {
    vec4 t = texture(uTex, vUv);
    if (uFins < 0.5 ? t.a < 0.82 : (t.a >= 0.82 || t.a < 0.04)) discard;
    vec3 c = pow(t.rgb, vec3(2.2)); highp vec3 v = normalize(uCam - vW); vec3 n = normalize(vN); if (dot(n, v) < 0.0) n = -n;
    // wet: a tight glint of the sun, the sky in the skin at a slant, the scales' broad silver
    float nl = max(dot(n, uSunDir), 0.0); vec3 h = normalize(v + uSunDir); float nh = max(dot(n, h), 0.0);
    float fr = 0.035 + 0.6 * pow(1.0 - max(dot(n, v), 0.0), 5.0); vec3 r = reflect(-v, n);
    vec3 l = c * (uSunCol * nl + uSkyAmb * (0.62 + 0.38 * n.z)) + c * uSunCol * max(dot(-n, uSunDir), 0.0) * vA.z * 0.55;
    l += uSunCol * (pow(nh, 220.0) * 1.7 + pow(nh, 22.0) * vA.x * 0.28 * (0.4 + c)) * step(0.001, nl) + uSkyAmb * (fr + 0.22 * vA.x) * (0.45 + 0.55 * r.z);
    // on the catch card it goes straight to the screen
    if (uOut > 0.5) l = pow(1.45 * max(l, vec3(0.0)) / (max(l, vec3(0.0)) + 0.55), vec3(0.4545));
    o = vec4(max(l, vec3(0.0)), uFins < 0.5 ? 1.0 : t.a);
}
"""
        private const val RING_VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec2 aUv;
uniform mat4 uVP; uniform vec3 uAt; uniform float uR; out vec2 vP;
void main() { vP = aP.xy; gl_Position = uVP * vec4(uAt + vec3(aP.xy * uR, 0.0), 1.0); }
"""
        private const val RING_FS = """#version 300 es
precision mediump float;
in vec2 vP; uniform vec3 uCol; uniform float uK; out vec4 o;
void main() {
    float r = length(vP); if (r > 1.0) discard;
    float w = max(0.0, sin(r * 23.0 - 1.4)); o = vec4(uCol * w * w * smoothstep(1.0, 0.86, r) * smoothstep(0.12, 0.62, r) * uK, 0.0);
}
"""
    }
}
