// The traffic round the player, on its own thread, 30 times a second. Where the boats are comes from core/Traffic and the
// server's clock, the same on every phone. This is what happens when one of them has to mind somebody: a player in its way, a
// vaporetto, a siren, the police, a boat that is itself late. The phone of the player concerned takes the boat (the room
// lets only one have it: tools/play/room.js), decides how much it slows down and how far it moves over, and tells the others;
// when the way is free again it lets go, and from there on every phone works out by itself how the boat makes up for the time it lost.
// Alone (offline) it is the same, with nobody to ask or to tell.
package com.blazebaal.venice.core

import kotlin.math.*

/** A boat off its timetable, as it was at [stamp]; where it is at any moment after that follows. */
class Astray(val id: Int, val mine: Boolean, val held: Boolean, val free: Boolean, val stamp: Double, val a: Float, val b: Float, val c: Float, val d: Float,
             /** what is still seen of an older guess (seconds, metres, or x y h of a free one), fading */ val e0: Float = 0f, val e1: Float = 0f, val e2: Float = 0f) {
    companion object {
        const val SETTLE = 4f; const val FADE = 0.3f
        /** seconds a boat [tau] late, going at [r] of its pace, needs to be back in its timetable */
        fun spell(tau: Float, r: Float) = SETTLE + max(6f, 5f * abs(tau + (1f - r) * SETTLE / 2f))
        private fun ease(x: Float) = x * x * (3f - 2f * x)
    }
    private fun age(now: Double) = ((now - stamp) / 1000.0).coerceAtLeast(0.0)
    fun late(now: Double): Double { val t = age(now); val old = e0 * exp(-t / FADE)
        if (held) return a + (1.0 - b) * (if (mine) t else min(t, 4.0)) + old
        val r = b.toDouble(); if (t < SETTLE) return a + (1.0 - r) * (t - t * t / (2 * SETTLE)) + old
        val t1 = a + (1.0 - r) * SETTLE / 2; val x = ((t - SETTLE) / (spell(a, b) - SETTLE)).coerceIn(0.0, 1.0); return t1 * (1.0 - x * x * (3.0 - 2.0 * x)) + old }
    fun pace(now: Double): Float { val t = age(now).toFloat(); if (held) return b; if (t < SETTLE) return b + (1f - b) * t / SETTLE; val T = spell(a, b) - SETTLE; val x = ((t - SETTLE) / T).coerceIn(0f, 1f); return 1f + (a + (1f - b) * SETTLE / 2f) * 6f * x * (1f - x) / T }
    fun side(now: Double): Float { val t = age(now).toFloat(); val old = e1 * exp(-t / FADE); return if (held) c + d * min(t, 0.4f) + old else c * (1f - ease((t / 7f).coerceIn(0f, 1f))) + old }
    fun drift(now: Double): Float { val t = age(now).toFloat(); return if (held) d else if (t < 7f) -c * 6f * (t / 7f) * (1f - t / 7f) / 7f else 0f }
    fun over(now: Double) = !held && age(now) > spell(a, b)
    fun fx(now: Double): Float { val t = min(age(now), 1.0).toFloat(); return a + cos(c) * d * t + e0 * exp(-t / FADE) }
    fun fy(now: Double): Float { val t = min(age(now), 1.0).toFloat(); return b + sin(c) * d * t + e1 * exp(-t / FADE) }
    fun fh(now: Double): Float = Traffic.wrap(c + e2 * exp(-age(now).toFloat() / FADE))
}

class NpcRunner(val traffic: Traffic, private val catalog: BoatCatalog) {
    companion object { const val HZ = 30; const val STEP_NS = 1_000_000_000L / HZ; const val SEE = 520f; const val MIND = 170f; const val LOOK = 9f; const val HALF = 3.24f; const val BEAM = 1.32f; private const val DT = 0.6f }

    // ---- in
    /** the room's clock (ms), or offline the phone's own put right by the game's servers */ @Volatile var clock: () -> Double = { System.currentTimeMillis().toDouble() }
    /** this player in the room, -1 offline */ @Volatile var myId = -1
    /** to the room (null offline) */ @Volatile var tell: ((List<TrafficNote>) -> Unit)? = null
    /** false: no boat of ours on the water (inside a building): nobody minds it */ @Volatile var here = true
    /** how far the traffic is shown, m */ @Volatile var see = SEE
    @Volatile var paused = false
    /** places that are looked at though nobody is there (the city's cameras): x, y, which way */ @Volatile var eyes: List<FloatArray> = emptyList()
    @Volatile var sirenX = Float.NaN; @Volatile var sirenY = Float.NaN
    /** the police are on patrol: who goes too fast eases off when he sees them, but for one in four */ @Volatile var law = false
    @Volatile private var px = 0f; @Volatile private var py = 0f; @Volatile private var ph = 0f; @Volatile private var pv = 0f
    /** the other players on the water: x, y, heading, vx, vy */ @Volatile private var others: List<FloatArray> = emptyList()
    @Volatile private var lastInput = 0L
    private val heard = java.util.concurrent.ConcurrentLinkedQueue<TrafficNote>(); private val asks = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>()

    /** the render thread, every frame: where the player is */
    fun input(x: Float, y: Float, heading: Float, speed: Float, others: List<FloatArray> = emptyList()) { px = x; py = y; ph = heading; pv = speed; this.others = others; lastInput = System.nanoTime() }
    /** the player hit the boat nearest to (x, y), at [speed] m/s */
    fun rammed(x: Float, y: Float, speed: Float = 3f) { asks.add { ram(x, y, speed) } }
    /** what the room says */ fun hear(n: List<TrafficNote>) { heard.addAll(n) }
    /** a new link: whatever others had is told again by the room */ fun relink() { asks.add { astray.values.removeAll { !it.mine }; for (m in held.values) m.told = 0.0 } }
    /** the police stop boat [id]: it is theirs from now on, and goes where they say (place), until give */
    fun take(id: Int) { asks.add { val now = clock(); val l = traffic.loops.getOrNull(id); if (l != null) { val p = Traffic.Pose(); poseOf(l, now, p); hold(id, now).also { it.free = floatArrayOf(p.x, p.y, p.h, p.v) }; note(id, now) } } }
    fun place(id: Int, x: Float, y: Float, h: Float, v: Float) { asks.add { held[id]?.free?.let { it[0] = x; it[1] = y; it[2] = h; it[3] = v } } }
    /** they let it go, here */
    fun give(id: Int, x: Float, y: Float, h: Float, v: Float) { asks.add { giveBack(id, x, y, h, v) } }
    /** it is seized, or gone some other way: nobody sees it until it can turn up on its way again with no player about */
    fun drop(id: Int) { asks.add { held[id]?.let { it.gone = true; it.left = false; it.free = floatArrayOf(-90000f, -90000f, 0f, 0f); note(id, clock()) } } }
    /** a boat we wanted for the police that another patrol already has: its number, -1 none (read and put back by the caller) */ @Volatile var refused = -1

    // ---- out
    private class Seen(val l: Traffic.Loop, val crew: TrafficFolk.Crew, val off: Astray?, val bare: FloatArray)
    @Volatile private var shown: Array<Seen> = emptyArray(); @Volatile private var walls: List<FloatArray> = emptyList()
    /** how many boats this phone has now; what a step of the worker takes (ms), for the tests */ @Volatile var minding = 0; private set
    @Volatile var costMs = 0f; private set

    @Volatile private var running = false; private var thread: Thread? = null
    fun start() { if (running) return; running = true; thread = Thread({ loop() }, "npc-runner").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1; start() } }
    fun stop() { running = false; thread?.interrupt(); thread = null }
    private fun loop() {
        while (running) {
            val now = System.nanoTime()
            // nobody looks (a page over the game, the app in the background, a hall): what we had is let go, or the others would see it stand still
            if (now - lastInput > 500_000_000L) { try { if (held.isNotEmpty()) { rest() } } catch (e: Throwable) { }; try { Thread.sleep(200) } catch (_: InterruptedException) { if (!running) return }; continue }
            try { if (!paused) { step(clock()); costMs += ((System.nanoTime() - now) / 1e6f - costMs) * .05f } } catch (e: Throwable) { /* never take the game down: skip this step */ }
            val sleep = STEP_NS - (System.nanoTime() - now)
            if (sleep > 0) try { Thread.sleep(sleep / 1_000_000L, (sleep % 1_000_000L).toInt()) } catch (_: InterruptedException) { if (!running) return }
        }
    }

    // ---------------------------------------------------------------- the worker's own
    /** a boat this phone has */
    private class Mine(val id: Int) { var tau = 0.0; var r = 1f; var c = 0f; var dv = 0f; var push = 0f; var at = 0.0; var wantR = 1f; var wantC = 0f; var angry = 0.0; var calm = 0f; var told = 0.0; var saidR = 9f; var saidC = 99f; var free: FloatArray? = null; var stuck = 0f; var blind = 0.0; var left = false; var gone = false; var waited = 0f; var back = 0.0 }
    private val held = HashMap<Int, Mine>(); private val astray = HashMap<Int, Astray>(); private val folk = TrafficFolk(catalog)
    private val near = ArrayList<Traffic.Loop>(); private var sieveT = 0.0; private var last = 0.0; private val scratch = Traffic.Pose(); private val q = Traffic.Pose(); private val out = ArrayList<TrafficNote>(); private var beat = 0
    private val around = ArrayList<Traffic.Loop>()

    private fun poseOf(l: Traffic.Loop, now: Double, p: Traffic.Pose) { val o = astray[l.id]; if (o != null && o.free) { traffic.pose(l, now, 0.0, 0f, p); p.x = o.fx(now); p.y = o.fy(now); p.h = o.fh(now); p.v = o.d; p.active = true; p.tied = false } else traffic.pose(l, now, o?.late(now) ?: 0.0, o?.side(now) ?: 0f, p) }
    private fun hull(l: Traffic.Loop) = catalog.variants[l.variant]
    private fun hold(id: Int, now: Double) = held.getOrPut(id) { Mine(id).also { m -> astray[id]?.let { m.tau = it.late(now); m.r = it.pace(now); m.c = it.side(now); m.dv = it.drift(now) }; m.at = now; m.wantR = m.r } }
    private fun snap(m: Mine): Astray { val f = m.free; return if (f != null) Astray(m.id, true, true, true, m.at, f[0], f[1], f[2], f[3]) else Astray(m.id, true, true, false, m.at, m.tau.toFloat(), m.r, m.c, m.dv + m.push) }
    private fun note(id: Int, now: Double) { val m = held[id] ?: return; val s = snap(m); astray[id] = s; m.told = now; m.saidR = m.r; m.saidC = m.c; out.add(TrafficNote(id, if (s.free) TrafficNote.FREE else TrafficNote.HOLD, m.at, s.a, s.b, s.c, s.d)) }
    private fun letGo(m: Mine, now: Double) { val s = if (m.free != null) Astray(m.id, false, false, false, now, 0f, 1f, 0f, 0f) else Astray(m.id, false, false, false, m.at, m.tau.toFloat(), m.r, m.c, 0f); held.remove(m.id); astray[m.id] = s; out.add(TrafficNote(m.id, TrafficNote.BACK, s.stamp, s.a, s.b, s.c, 0f)) }
    private fun rest() { val now = clock(); for (m in held.values.toList()) letGo(m, now); flush() }
    private fun flush() { if (out.isEmpty()) return; val l = ArrayList(out); out.clear(); if (myId >= 0) tell?.invoke(l) }

    private fun ram(x: Float, y: Float, speed: Float) {
        val now = clock(); var best: Traffic.Loop? = null; var bd = 1e9f; for (l in near) { poseOf(l, now, scratch); val d = hypot(scratch.x - x, scratch.y - y) - hull(l).len / 2; if (d < bd) { bd = d; best = l } }
        val l = best ?: return; if (bd > 6f) return; poseOf(l, now, scratch)
        // away from the one who hit it: to its right if he came from its left
        val s = sin(scratch.h) * (scratch.x - x) - cos(scratch.h) * (scratch.y - y); val k = (if (s >= 0f) 1f else -1f) * min(1.8f, .25f + speed * .16f)
        val o = astray[l.id]; if (o != null && o.held && !o.mine) { out.add(TrafficNote(l.id, TrafficNote.HIT, now, 0f, 0f, k, 0f)); return }
        struck(hold(l.id, now), k, now)
    }
    private fun struck(m: Mine, k: Float, now: Double) { if (m.free != null) return; if (now > m.angry - 5000) m.push = k; m.angry = now + 6000; m.r = min(m.r, .3f); m.calm = 0f; note(m.id, now) }

    private fun giveBack(id: Int, x: Float, y: Float, h: Float, v: Float) {
        val m = held[id] ?: return; val now = clock(); val l = traffic.loops[id]
        // where on its way is that? if it is near, and not hours ahead or behind, it simply goes on from there
        val p = Traffic.Pose(); val s = now / 1000.0 - l.phase; val c = s - floor(s / l.period) * l.period; val g = traffic.plan(l, floor(s / l.period).toLong()).lastOrNull { l.go[it][1] <= c }; val k = l.trips[if (g == null) 0 else l.go[g][0].toInt()]; val left = c - (if (g == null) 0f else l.go[g][1])
        var bt = 0f; var bd = 1e9f; for (i in k.t.indices) { val d = hypot(k.x[i] - x, k.y[i] - y); if (d < bd) { bd = d; bt = k.t[i] } }
        var u = bt; for (e in -40..40) { val w = (bt + e * .25f).coerceIn(.05f, k.t.last() - .05f); traffic.along(k, w, 0f, p); val d = hypot(p.x - x, p.y - y); if (d <= bd) { bd = d; u = w } }; traffic.along(k, u, 0f, p); val side = sin(p.h) * (x - p.x) - cos(p.h) * (y - p.y); val b = hull(l).beam / 2
        val tau = if (g == null) 1e6 else left - u
        m.at = now
        if (bd < 14f && abs(tau) < 150 && abs(Traffic.wrap(h - p.h)) < 1.2f && side > -p.left + b && side < p.right - b) { m.free = null; m.tau = tau; m.c = side; m.dv = 0f; m.r = (v / max(p.v, 1f)).coerceIn(0f, 1f); m.wantR = 1f; m.wantC = 0f; m.calm = 0f }
        else { m.free = floatArrayOf(x, y, h, 0f); m.left = true }                   // too far off: it stays where it is till nobody sees it
        note(id, now)
    }

    /** one step of the worker (public for the tests, which have a clock of their own) */
    fun step(now: Double) {
        while (true) (asks.poll() ?: break)()
        while (true) { val n = heard.poll() ?: break; take(n, now) }
        val dt = ((now - last) / 1000.0).coerceIn(0.0, 0.1).toFloat(); if (abs(now - last) > 3000 && last != 0.0) { held.clear(); astray.values.removeAll { it.mine } }; last = now; beat++
        if (now - sieveT > 250 || now < sieveT) { sieveT = now; around.clear(); traffic.around(px, py, see + 60f, around); for (e in eyes) traffic.around(e[0], e[1], 260f, around)
            val was = near.toHashSet(); near.clear(); val done = HashSet<Int>()
            for (l in around) { if (!done.add(l.id)) continue; poseOf(l, now, scratch); val d = hypot(scratch.x - px, scratch.y - py); if (d < see + (if (l in was) 40f else 0f) || eyes.any { hypot(scratch.x - it[0], scratch.y - it[1]) < 240f } || l.id in held) near.add(l) }
            for (o in astray.values) if (o.free && !done.contains(o.id) && hypot(o.a - px, o.b - py) < see) near.add(traffic.loops[o.id])
            astray.values.removeAll { it.over(now) } }
        for ((i, l) in near.withIndex()) { val m = held[l.id]; if (m != null || (beat + i) % 4 == 0) mind(l, m, now) }
        for (m in held.values.toList()) advance(m, dt, now)
        flush(); minding = held.size
        val w = ArrayList<FloatArray>(); shown = Array(near.size) { i -> val l = near[i]; val o = astray[l.id]; if (o == null) { traffic.pose(l, now, 0.0, 0f, scratch) } else poseOf(l, now, scratch); val v = hull(l)
            if (abs(scratch.x - px) < 150f && abs(scratch.y - py) < 150f && !(o != null && o.free && o.mine && held[l.id]?.left != true)) w.add(floatArrayOf(scratch.x, scratch.y, scratch.h, v.len / 2 * .94f, v.beam / 2, v.hitKind.toFloat()))
            val c = folk.of(traffic, l, scratch.round); Seen(l, c, if (o != null && o.free && o.mine && held[l.id]?.left != true) HIDDEN else o, floatArrayOf(0f, 0f, 0f, c.variant.id.toFloat(), 0f, 0f)) }
        walls = w
    }
    private val HIDDEN = Astray(-1, true, true, true, 0.0, 0f, 0f, 0f, 0f)

    private fun take(n: TrafficNote, now: Double) {
        if (n.id !in traffic.loops.indices) return; val m = held[n.id]
        if (n.op == TrafficNote.HIT) { m?.let { struck(it, n.c, now) }; return }
        if (n.owner == myId && myId >= 0) return
        if (n.owner == 0 && m != null && m.at > n.stamp) return                        // an old farewell, and we have it again
        if (m != null) { if (m.free != null && n.op == TrafficNote.FREE) refused = n.id; held.remove(n.id) }
        val old = astray[n.id]; var s = Astray(n.id, false, n.op != TrafficNote.BACK, n.op == TrafficNote.FREE, n.stamp, n.a, n.b, n.c, n.d)
        // from where it is seen now into where it is, without a jump: what it is off by fades
        val g = (exp(((now - n.stamp) / 1000.0).coerceIn(0.0, 1.0) / Astray.FADE)).toFloat()
        if (s.free) { if (old != null && old.free) { val ex = old.fx(now) - s.fx(now); val ey = old.fy(now) - s.fy(now); if (hypot(ex, ey) < 20f) s = Astray(n.id, false, true, true, n.stamp, n.a, n.b, n.c, n.d, ex * g, ey * g, Traffic.wrap(old.fh(now) - s.fh(now)) * g) } }
        else if (old == null || !old.free) { val et = (old?.late(now) ?: 0.0) - s.late(now); val es = (old?.side(now) ?: 0f) - s.side(now); if (abs(et) < 4) s = Astray(n.id, false, s.held, false, n.stamp, n.a, n.b, n.c, n.d, et.toFloat() * g, es * g) }
        astray[n.id] = s
    }

    // ---------------------------------------------------------------- minding the others
    /** something in the way: x, y, heading, half length, half beam, vx, vy; a player's index (-1 this one, 0.. the others) or a boat (100: a vaporetto, 200: one of the traffic) */
    private class Thing(val x: Float, val y: Float, val h: Float, val l: Float, val b: Float, val vx: Float, val vy: Float, val who: Int)
    private val things = ArrayList<Thing>(); private val N = (LOOK / DT).toInt() + 1
    private val paths = Array(3) { FloatArray(N * 6) }; private val RATES = floatArrayOf(1f, .5f, .2f); private val SIDES = floatArrayOf(0f, 1.2f, -1.2f, 2.4f, -2.4f, 3.6f, -3.6f, 5f, -5f, 7f, -7f, 9f, -9f)

    private fun mind(l: Traffic.Loop, m: Mine?, now: Double) {
        val o = astray[l.id]; if (o != null && (o.free || o.held && !o.mine)) return
        poseOf(l, now, scratch); val x = scratch.x; val y = scratch.y; val me = hypot(x - px, y - py); if (m == null && me > MIND && eyes.isEmpty()) return
        if (scratch.tied && m == null) return
        val v = hull(l); val hl = v.len / 2; val hb = v.beam / 2; val reach = 40f + scratch.v * LOOK; things.clear()
        if (here) things.add(Thing(px, py, ph, HALF, BEAM, cos(ph) * pv, sin(ph) * pv, -1)); var nearest = true
        for ((i, s) in others.withIndex()) { val d = hypot(s[0] - x, s[1] - y); if (d < me) nearest = false; if (d < reach + 60f) things.add(Thing(s[0], s[1], s[2], HALF, BEAM, s[3], s[4], i)) }
        if (nearest || m != null) {
            for (b in Obstacles.boats) if (abs(b[0] - x) < reach + 30f && abs(b[1] - y) < reach + 30f) { val s = if (b.size > 5) b[5] else 0f; things.add(Thing(b[0], b[1], b[2], b[3], b[4], cos(b[2]) * s, sin(b[2]) * s, 100)) }
            // (one that is late meets boats it never would have: whoever still keeps to its timetable makes way, and the late one minds the rest)
            for (a in astray.values) if (a.id != l.id) { val k = traffic.loops[a.id]; if (x < k.minX - 90f || x > k.maxX + 90f || y < k.minY - 90f || y > k.maxY + 90f) if (!a.free) continue; if (!a.held && abs(a.late(now)) < .6 && abs(a.side(now)) < .4f) continue; poseOf(k, now, q); if (abs(q.x - x) > reach + 20f || abs(q.y - y) > reach + 20f) continue; if (m != null && now < m.blind) continue; val w = hull(k); val s = if (a.free) a.d else q.v * a.pace(now); things.add(Thing(q.x, q.y, q.h, w.len / 2, w.beam / 2, cos(q.h) * s, sin(q.h) * s, 200)) }
        }
        val siren = !sirenX.isNaN() && hypot(sirenX - x, sirenY - y) < 80f; val seen = law && l.speeder && me < 55f && l.id % 4 != 0
        if (things.isEmpty() && !siren && !seen && m == null) return
        val tau = m?.tau ?: o?.late(now) ?: 0.0; val c0 = m?.c ?: o?.side(now) ?: 0f; val r0 = m?.wantR ?: 1f; val w0 = m?.wantC ?: 0f
        // where it will be, at three paces, and how far it could move over there
        var lf = 25f; var rt = 25f
        for ((k, r) in RATES.withIndex()) { val p = paths[k]; for (i in 0 until N) { val f = i * DT; traffic.pose(l, now + f * 1000.0, tau + (1f - r) * f, 0f, q); val b = i * 6; p[b] = q.x; p[b + 1] = q.y; p[b + 2] = q.h; p[b + 3] = q.v * r; if (k == 0 && i < 8) { lf = min(lf, q.left); rt = min(rt, q.right) } } }
        val most = max(0f, rt - hb - .5f); val least = -max(0f, lf - hb - .5f)
        /** the first moment (s) it comes too close to something at pace [k], moving over to [side]; LOOK+1: never */
        fun clash(k: Int, side: Float): Float { val p = paths[k]; val go = if (side > c0) 1f else -1f
            for (i in 0 until N) { val f = i * DT; val s = if (abs(side - c0) < 1.2f * f) side else c0 + go * 1.2f * f; val b = i * 6; val h = p[b + 2]; val x1 = p[b] + sin(h) * s; val y1 = p[b + 1] - cos(h) * s
                for (t in things) { val ox = t.x + t.vx * f; val oy = t.y + t.vy * f; val close = t.l + hl + 4f; val dx = ox - x1; val dy = oy - y1; if (dx * dx + dy * dy > close * close) continue; val want = (if (t.who < 100) 1.3f else .7f) + .05f * min(p[b + 3] + hypot(t.vx, t.vy), 14f); if (Traffic.gap(x1, y1, h, hl, hb, ox, oy, t.h, t.l, t.b) < want) return f } }
            return LOOK + 1f }
        var bestR = 1f; var bestC = 0f; var best = 1e9f; var first = LOOK + 1f; val turn = if (m != null && now < m.angry) 0f else 1f
        for ((k, r) in RATES.withIndex()) for (s in 0..SIDES.size) { val side = if (s < SIDES.size) SIDES[s] else c0; if (side > most + .01f || side < least - .01f) { if (s < SIDES.size) continue }; var cost = (1f - r) * 7f + abs(side) * .55f + (if (side < -.1f) .7f else 0f) + abs(side - w0) * .3f + abs(r - r0) * .8f; if (siren) cost += (if (r > .3f) 9f else 0f) + abs(side - min(2.4f, most)) * .4f; if (seen && r > .7f) cost += 6f
            if (cost >= best) continue; val t = clash(k, side); if (k == 0 && s == 0) first = t; if (t <= LOOK) cost += 5f + (LOOK - t) * 2.2f; if (cost < best) { best = cost; bestR = r; bestC = side } }
        // or it waits for whoever is there to pass
        val wait = 8.5f + abs(r0) * .8f; if (wait < best || turn == 0f) { bestR = 0f; bestC = c0 }
        if (m == null) {
            if (first > 6.5f && !siren && !seen) return; if (bestR == 1f && abs(bestC) < .1f) return
            // whose is it? of the player it has to mind; anything else, of the one who is nearest
            if (!siren && !seen && !nearest) { val all = ArrayList(things); things.clear(); if (here) all.firstOrNull { it.who == -1 }?.let { things.add(it) }; if (clash(0, 0f) > 6.5f) return }
            val n = hold(l.id, now); n.wantR = bestR; n.wantC = bestC; note(l.id, now); return
        }
        // nose to nose with somebody who doesn't move: a few metres astern, over to where there is more room, and round him
        if (now < m.back) { m.wantR = -.55f; m.wantC = (if (most >= -least) min(most, 7f) else max(least, -7f)); return }
        m.waited = if (bestR == 0f && now > m.angry && m.r < .05f && max(most, -least) > 2.5f) m.waited + 1f / HZ else 0f; if (m.waited > 2.2f) { m.waited = 0f; m.back = now + 5500; return }
        m.wantR = bestR; m.wantC = bestC
    }

    private fun advance(m: Mine, dt: Float, now: Double) {
        val l = traffic.loops[m.id]; val f = m.free
        if (f != null) { m.at = now; if (now - m.told > (if (m.gone || m.left) 900 else 120)) note(m.id, now) else astray[m.id] = snap(m)
            if (m.gone) { traffic.pose(l, now, 0.0, 0f, q); if (hypot(q.x - px, q.y - py) > 420f && others.none { hypot(q.x - it[0], q.y - it[1]) < 420f }) letGo(m, now); return }
            if (m.left && hypot(f[0] - px, f[1] - py) > 380f && others.none { hypot(f[0] - it[0], f[1] - it[1]) < 380f }) letGo(m, now); return }
        val v = hull(l); val hl = v.len / 2; val hb = v.beam / 2; traffic.pose(l, now, m.tau, m.c, scratch); val sp = max(scratch.v, .1f); val x = scratch.x; val y = scratch.y; val h = scratch.h
        val r = m.r + (m.wantR - m.r).coerceIn(-2.4f * dt / max(sp, 1.2f), .8f * dt / max(sp, 1.2f)); val most = max(0f, scratch.right - hb - .35f + max(0f, m.c)); val least = -max(0f, scratch.left - hb - .35f + max(0f, -m.c))
        val go = ((m.wantC - m.c) * 1.3f).coerceIn(-1.2f, 1.2f) * min(1f, sp * abs(r) / 1.4f); m.dv += (go - m.dv).coerceIn(-1.6f * dt, 1.6f * dt); m.push *= exp(-dt * 2.2f); if (abs(m.push) < .02f) m.push = 0f
        val c = (m.c + (m.dv + m.push) * dt).coerceIn(min(least, m.c), max(most, m.c)); val tau = m.tau + (1.0 - r) * dt
        // never a step that brings its hull onto a player's, a vaporetto's or another late boat's
        traffic.pose(l, now + dt * 1000.0, tau, c, q); var stop = false
        fun near(ox: Float, oy: Float, oh: Float, ol: Float, ob: Float, keep: Float) { if (abs(ox - x) > 40f || abs(oy - y) > 40f) return; val b = Traffic.gap(q.x, q.y, q.h, hl, hb, ox, oy, oh, ol, ob); if (b < keep && b < Traffic.gap(x, y, h, hl, hb, ox, oy, oh, ol, ob) - 1e-4f) stop = true }
        if (here) near(px, py, ph, HALF, BEAM, 1.1f); for (o in others) near(o[0], o[1], o[2], HALF, BEAM, 1.1f); for (o in Obstacles.boats) near(o[0], o[1], o[2], o[3], o[4], .7f)
        if (now > m.blind) for (a in astray.values) if (a.id != m.id && (a.held || abs(a.late(now)) > .6)) { val k = traffic.loops[a.id]; if (!a.free && (x < k.minX - 30f || x > k.maxX + 30f || y < k.minY - 30f || y > k.maxY + 30f)) continue; val b = hull(k); val s = Traffic.Pose(); poseOf(k, now, s); near(s.x, s.y, s.h, b.len / 2, b.beam / 2, .35f) }
        // (two late ones nose to nose in a rio would stand there for ever: after a while they squeeze by)
        if ((stop || m.wantR == 0f) && now > m.angry && things.none { it.who < 100 && hypot(it.x - x, it.y - y) < hl + 12f }) { m.stuck += dt; if (m.stuck > 9f) { m.stuck = 0f; m.blind = now + 12_000 } } else m.stuck = max(0f, m.stuck - dt)
        if (stop) { m.r = 0f; m.dv = 0f; m.tau += dt } else { m.r = r; m.tau = tau; m.c = c }
        m.at = now + (if (stop) 0.0 else 0.0); astray[m.id] = snap(m)
        m.calm = if (m.wantR == 1f && m.r > .97f && abs(m.wantC) < .05f && abs(m.c) < 2.5f && m.push == 0f && now > m.angry) m.calm + dt else 0f
        val far = hypot(x - px, y - py)
        if (m.calm > .8f || far > 260f && eyes.isEmpty()) { letGo(m, now); return }
        val since = now - m.told; if (since > 900 || since > 110 && (abs(m.r - m.saidR) > .03f || abs(m.c - m.saidC) > .08f)) note(m.id, now)
    }

    // ---------------------------------------------------------------- for the picture
    private val posePool = ArrayList<FloatArray>(); private val sizePool = ArrayList<FloatArray>(); private val pp = Traffic.Pose()
    /** The boats as they are now. out: poses to draw (NpcBoats' layout), ids and half length / beam in the same order. The arrays are used again next frame */
    fun sample(out: ArrayList<FloatArray>, ids: ArrayList<Int>, sizes: ArrayList<FloatArray>): Int {
        out.clear(); ids.clear(); sizes.clear(); val now = clock()
        for (s in shown) { val o = s.off; if (o === HIDDEN) continue; traffic.pose(s.l, now, o?.late(now) ?: 0.0, o?.side(now) ?: 0f, pp); var v = pp.v * (o?.pace(now) ?: 1f)
            if (o != null) { if (o.free) { pp.x = o.fx(now); pp.y = o.fy(now); pp.h = o.fh(now); v = o.d; pp.active = true } else { val sl = o.drift(now); if (abs(sl) > .01f) pp.h -= atan2(sl, max(v, 1.5f)) * .8f } }
            val src = if (pp.active) s.crew.pose else s.bare; val i = out.size; while (posePool.size <= i) { posePool.add(FloatArray(0)); sizePool.add(FloatArray(2)) }
            var p = posePool[i]; if (p.size != src.size) { p = FloatArray(src.size); posePool[i] = p }; src.copyInto(p); p[0] = pp.x; p[1] = pp.y; p[2] = pp.h; p[4] = v; val z = sizePool[i]; z[0] = s.crew.variant.len / 2; z[1] = s.crew.variant.beam; out.add(p); ids.add(s.l.id); sizes.add(z) }
        return out.size
    }
    /** where a boat near (x, y) that is under way will be in [s] seconds: x, y, heading (for the self-test) */
    fun ahead(x: Float, y: Float, s: Float): FloatArray? { val now = clock(); val p = Traffic.Pose(); var b: FloatArray? = null; var bd = 400f; for (q in shown) { traffic.pose(q.l, now + s * 1000, 0.0, 0f, p); val d = hypot(p.x - x, p.y - y); if (p.active && p.v > 1.2f && q.off == null && d < bd) { bd = d; b = floatArrayOf(p.x, p.y, p.h) } }; return b }
    /** where loop [id] is just now, or null when it lies at its berth */
    fun now(id: Int): FloatArray? { val l = traffic.loops.getOrNull(id) ?: return null; val p = Traffic.Pose(); traffic.pose(l, clock(), 0.0, 0f, p); return if (p.active && !p.tied && p.v > 1f) floatArrayOf(p.x, p.y, p.h, p.v) else null }
    /** the player's collision boxes from the latest step */ fun boxes(): List<FloatArray> = walls
}
