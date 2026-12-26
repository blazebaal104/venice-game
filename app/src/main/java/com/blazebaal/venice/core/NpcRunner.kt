// The traffic: boats that live round the players, as many as the hour has, also far out in the lagoon. They come from out of sight, go
// from one place to the next (core/NpcHelm steers them) and are gone only when they are out of everybody's sight again.
//
// Online every boat is run by one phone, the nearest player's: it tells the room ten times a second where the boat is, the others draw it from that.
// When another player is nearer the boat is handed to him; when its player leaves or falls silent the room says so and the nearest one goes on with it, from
// where everybody saw it. So nobody has the traffic for all, and it doesn't end with anybody. The room (tools/play/room.js) lets only
// one phone have a boat; the police may take one that another phone runs. Who a boat is follows from its number (core/NpcLook).
// Its own thread, 30 times a second; the render thread says where the player is and reads the two latest steps.
package com.blazebaal.venice.core

import java.util.Random
import java.util.concurrent.Executors
import kotlin.math.*

class NpcRunner(private val world: WorldMap, private val catalog: BoatCatalog, private val places: List<Destinations.Place> = emptyList(), seed: Long = System.nanoTime()) {
    companion object { const val HZ = 30; const val STEP_NS = 1_000_000_000L / HZ; const val SEE = 520f; const val HALF = 3.24f; const val BEAM = 1.32f; /** boats one phone runs at most */ const val MOST = 26; private const val GONE = -90000f }

    // ---- in
    /** the room's clock (ms), or offline the phone's own put right by the game's servers */ @Volatile var clock: () -> Double = { System.currentTimeMillis().toDouble() }
    /** this player in the room, -1 offline */ @Volatile var myId = -1
    /** to the room (null offline) */ @Volatile var tell: ((List<TrafficNote>) -> Unit)? = null
    /** false: no boat of ours on the water (inside a building): nobody minds it */ @Volatile var here = true
    /** how far the traffic is shown, m */ @Volatile var see = SEE
    /** boats to be seen round the player at the busiest hour */ @Volatile var want = 14
    /** the hour of the day the traffic goes by; below 0: Venice's */ @Volatile var hour = -1f
    @Volatile var paused = false
    /** places that are looked at though nobody is there (the city's cameras): x, y, which way */ @Volatile var eyes: List<FloatArray> = emptyList()
    @Volatile var sirenX = Float.NaN; @Volatile var sirenY = Float.NaN
    /** the police are on patrol: most keep to the limits, a good quarter doesn't */ @Volatile var law = false
    /** which way the camera looks (rad), NaN: as the boat */ @Volatile var look = Float.NaN
    @Volatile private var px = 0f; @Volatile private var py = 0f; @Volatile private var ph = 0f; @Volatile private var pv = 0f
    /** the other players on the water: x, y, heading, vx, vy */ @Volatile private var others: List<FloatArray> = emptyList()
    @Volatile private var lastInput = 0L
    private val heard = java.util.concurrent.ConcurrentLinkedQueue<TrafficNote>(); private val asks = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>()

    /** the render thread, every frame: where the player is */
    fun input(x: Float, y: Float, heading: Float, speed: Float, others: List<FloatArray> = emptyList()) { px = x; py = y; ph = heading; pv = speed; this.others = others; lastInput = System.nanoTime() }
    /** the player hit the boat nearest to (x, y), at [speed] m/s */ fun rammed(x: Float, y: Float, speed: Float = 3f) { asks.add { ram(x, y, speed) } }
    /** what the room says */ fun hear(n: List<TrafficNote>) { heard.addAll(n) }
    /** a new link: what others have is told again by the room, what we have we tell */ fun relink() { asks.add { far.clear(); for (n in mine.values) n.told = 0.0 } }
    /** the police stop boat [id]: it is theirs from now on, and goes where they say (place), until give */
    fun take(id: Int) { asks.add { val now = clock(); mine[id] ?: far.remove(id)?.let { f -> f.at(now, pose); val n = NpcBoat(looks(id), pose[0], pose[1], pose[2], pose[3]); mine[id] = n }; mine[id]?.let { it.taken = true; it.told = 0.0 } } }
    fun place(id: Int, x: Float, y: Float, h: Float, v: Float) { asks.add { mine[id]?.takeIf { it.taken }?.let { it.x = x; it.y = y; it.h = h; it.v = v } } }
    /** they let it go, here: it sails on */
    fun give(id: Int, x: Float, y: Float, h: Float, v: Float) { asks.add { mine[id]?.let { it.taken = false; it.x = x; it.y = y; it.h = h; it.v = v; it.yaw = 0f; it.route = null; it.next = null; it.told = 0.0; it.fails = 0 } } }
    /** it is seized, or gone some other way */ fun drop(id: Int) { asks.add { mine[id]?.let { vanish(it) } } }
    /** a boat we wanted for the police that another patrol already has: its number, -1 none (read and put back by the caller) */ @Volatile var refused = -1

    // ---- out
    /** one published step */
    private class Frame(val ns: Long, val ids: IntArray, val looks: Array<NpcLook>, val at: FloatArray)
    @Volatile private var prev: Frame? = null; @Volatile private var cur: Frame? = null; @Volatile private var walls: List<FloatArray> = emptyList()
    /** how many boats this phone runs; how many it knows of; what a step of the worker takes (ms) */ @Volatile var minding = 0; private set; @Volatile var known = 0; private set; @Volatile var costMs = 0f; private set

    @Volatile private var running = false; private var thread: Thread? = null
    fun start() { if (running) return; running = true; thread = Thread({ loop() }, "npc-runner").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1; start() } }
    fun stop() { running = false; thread?.interrupt(); thread = null; exec.shutdownNow() }
    private fun loop() {
        while (running) {
            val now = System.nanoTime()
            // nobody looks (a page over the game, the app in the background): whoever is near goes on with ours
            if (now - lastInput > 500_000_000L) { try { if (tell != null && now - lastInput > 2_000_000_000L && mine.isNotEmpty()) { val t = clock(); for (n in mine.values.toList()) if (!n.taken) handOver(n, t); flush() } } catch (e: Throwable) { }; try { Thread.sleep(200) } catch (_: InterruptedException) { if (!running) return }; continue }
            try { if (!paused) { step(clock()); costMs += ((System.nanoTime() - now) / 1e6f - costMs) * .05f } } catch (e: Throwable) { /* never take the game down: skip this step */ }
            val sleep = STEP_NS - (System.nanoTime() - now)
            if (sleep > 0) try { Thread.sleep(sleep / 1_000_000L, (sleep % 1_000_000L).toInt()) } catch (_: InterruptedException) { if (!running) return }
        }
    }

    // ---------------------------------------------------------------- the worker's own
    /** a boat another phone runs, as it was last told, and where it is by now: on along its curve, what was off before fading */
    private class Far(val look: NpcLook) {
        var x = 0f; var y = 0f; var h = 0f; var v = 0f; var w = 0f; var stamp = 0.0; var owner = 0; var free = false; /** nobody's since */ var lost = 0.0; var ex = 0f; var ey = 0f; var eh = 0f; var since = 0.0; var kept = 0.0; /** how quickly what was off goes: slowly when it was much, so that it looks like sailing */ var soft = .3
        fun at(now: Double, o: FloatArray) { val t = ((now - stamp) / 1000.0).coerceIn(0.0, 6.0).toFloat(); val k = min(t, 1.2f); val v1 = if (t > 1.5f) v * exp(-(t - 1.5f) * .5f) else v; val go = if (t > 1.5f) v * 1.5f + v * 2f * (1f - exp(-(t - 1.5f) * .5f)) else v * t; val mid = h + w * k * .5f
            val f = exp(-((now - since) / 1000.0).coerceAtLeast(0.0) / soft).toFloat(); o[0] = x + cos(mid) * go + ex * f; o[1] = y + sin(mid) * go + ey * f; o[2] = Traffic.wrap(h + w * k + eh * f); o[3] = v1 }
    }
    private val mine = LinkedHashMap<Int, NpcBoat>(); private val far = HashMap<Int, Far>(); private val helm = NpcHelm(world); private val pose = FloatArray(4); private val rnd = Random(seed)
    private val lookOf = object : LinkedHashMap<Int, NpcLook>(64, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, NpcLook>?) = size > 220 }
    private fun looks(id: Int) = lookOf.getOrPut(id) { NpcLook.make(catalog, id) }
    private val out = ArrayList<TrafficNote>(); private var last = 0.0; private var popT = 0f; private var solidT = 0f; private var warm = 0f; private var wx = Float.NaN; private var wy = 0f; private var born = 0
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "npc-ways").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }; private val planner = RoutePlanner(world); private val pending = java.util.concurrent.atomic.AtomicInteger()
    /** the ways are looked for at once, not on their own thread (the tests, which have a clock of their own) */ var atOnce = false

    private fun flush() { if (out.isEmpty()) return; val l = ArrayList(out); out.clear(); tell?.invoke(l) }
    private fun note(n: NpcBoat, now: Double) { n.told = now; out.add(TrafficNote(n.id, if (n.taken) TrafficNote.FREE else TrafficNote.HOLD, now, n.x, n.y, n.h, n.v)) }
    private fun bye(id: Int, now: Double) { out.add(TrafficNote(id, TrafficNote.BACK, now, 0f, 1f, 0f, 0f)) }
    /** it goes on with whoever is nearest */
    private fun handOver(n: NpcBoat, now: Double) { if (tell != null) { note(n, now); bye(n.id, now) }; mine.remove(n.id); far[n.id] = Far(n.look).also { it.x = n.x; it.y = n.y; it.h = n.h; it.v = n.v; it.w = n.yaw; it.stamp = now; it.since = now; it.lost = now; it.kept = now + 45_000 } }
    /** it isn't there any more, for nobody */
    private fun vanish(n: NpcBoat) { val now = clock(); if (tell != null) { out.add(TrafficNote(n.id, TrafficNote.HOLD, now, GONE, GONE, 0f, 0f)); bye(n.id, now) }; mine.remove(n.id) }

    private fun ram(x: Float, y: Float, speed: Float) {
        val now = clock(); var best = -1; var bd = 6f; for (n in mine.values) { val d = hypot(n.x - x, n.y - y) - n.look.halfLen; if (!n.taken && d < bd) { bd = d; best = n.id } }; for ((id, f) in far) { f.at(now, pose); val d = hypot(pose[0] - x, pose[1] - y) - f.look.halfLen; if (d < bd) { bd = d; best = id } }
        if (best < 0) return; val n = mine[best]; if (n != null) struck(n) else out.add(TrafficNote(best, TrafficNote.HIT, now, 0f, 0f, speed, 0f))
    }
    private fun struck(n: NpcBoat) { if (n.taken) return; n.angry = 5f; n.v *= .3f }

    /** one step of the worker (public for the tests) */
    fun step(now: Double) {
        while (true) (asks.poll() ?: break)()
        while (true) hearOne(heard.poll() ?: break, now)
        val gap = now - last; val dt = (gap / 1000.0).coerceIn(0.0, .1).toFloat(); last = now
        val x = px; val y = py; val all = others
        // somewhere else all of a sudden (a new start, a trip in the dark): the water there fills up at once
        if (wx.isNaN() || hypot(x - wx, y - wy) > 250f) warm = 7f; wx = x; wy = y; warm = max(0f, warm - dt)
        solidT -= dt; if (solidT <= 0f || warm > 6.9f) { solidT = .6f; solids(x, y) }
        // everything that moves, for whoever has to mind it
        val things = ArrayList<NpcOther>(mine.size + far.size + 16); if (here) things.add(NpcOther(x, y, ph, pv, HALF, BEAM, -1)); for (o in all) things.add(NpcOther(o[0], o[1], o[2], o[3] * cos(o[2]) + o[4] * sin(o[2]), HALF, BEAM, -2))
        for (b in Obstacles.boats) if (abs(b[0] - x) < 900f && abs(b[1] - y) < 900f) things.add(NpcOther(b[0], b[1], b[2], if (b.size > 5) b[5] else 0f, b[3], b[4], -3))
        for ((id, f) in far) { f.at(now, pose); things.add(NpcOther(pose[0], pose[1], pose[2], pose[3], f.look.halfLen, f.look.halfBeam, id)) }
        for (n in mine.values) things.add(NpcOther(n.x, n.y, n.h, n.v, n.look.halfLen, n.look.halfBeam, n.id))
        helm.law = law; helm.sirenX = sirenX; helm.sirenY = sirenY; val near = ArrayList<NpcOther>()
        for (n in mine.values) { if (n.taken) continue; near.clear(); for (o in things) if (abs(o.x - n.x) < 130f && abs(o.y - n.y) < 130f) near.add(o); helm.step(n, dt, near); for (o in near) if (o.who == n.id) { o.x = n.x; o.y = n.y; o.h = n.h; o.v = n.v } }
        popT -= dt; if (popT <= 0f) { popT = if (warm > 0f) .1f else .25f; people(now, x, y, all) }
        if (tell != null) for (n in mine.values) { val every = if (n.taken) 110.0 else { val d = all.minOfOrNull { hypot(it[0] - n.x, it[1] - n.y) } ?: 1e9f; if (d < 330f) 95.0 else if (d < 900f) 190.0 else 700.0 }; if (now - n.told >= every) note(n, now) }
        flush(); publish(now, x, y); minding = mine.size; known = mine.size + far.size
    }

    private fun hearOne(n: TrafficNote, now: Double) {
        val m = mine[n.id]
        if (n.op == TrafficNote.HIT) { m?.let { struck(it) }; return }
        if (n.owner == myId && myId >= 0) return
        if (n.owner == 0) { far[n.id]?.let { if (it.lost == 0.0) { it.lost = now; it.owner = 0; it.free = false } }; return }          // nobody's now: people() sees to it
        if (n.a < GONE + 1000f) { far.remove(n.id); mine.remove(n.id); return }
        // somebody else has it (the room says who)
        if (m != null) { if (m.taken) { if (n.op == TrafficNote.FREE) refused = n.id else return }; mine.remove(n.id) }
        var f = far[n.id]; if (f != null && n.stamp <= f.stamp && f.owner == n.owner) return
        // from where it is seen now into where it is, without a jump: what it is off by goes little by little, quickly when it is little
        val seen = m != null || f != null; if (m != null) { pose[0] = m.x; pose[1] = m.y; pose[2] = m.h } else f?.at(now, pose); val sx = pose[0]; val sy = pose[1]; val sh = pose[2]; val h0 = f?.h ?: m?.h ?: n.c; val t0 = f?.stamp ?: now
        if (f == null) { f = Far(looks(n.id)); far[n.id] = f }; val dt = ((n.stamp - t0) / 1000.0).toFloat(); f.w = if (dt in .04f..1.2f) (Traffic.wrap(n.c - h0) / dt).coerceIn(-.6f, .6f) else 0f
        f.x = n.a; f.y = n.b; f.h = n.c; f.v = n.d; f.stamp = n.stamp; f.owner = n.owner; f.free = n.op == TrafficNote.FREE; f.lost = 0.0; f.ex = 0f; f.ey = 0f; f.eh = 0f; f.since = now
        if (seen) { f.at(now, pose); val ex = sx - pose[0]; val ey = sy - pose[1]; val e = hypot(ex, ey); if (e < 45f) { f.ex = ex; f.ey = ey; f.eh = Traffic.wrap(sh - pose[2]); f.soft = (.3 + e * .2).coerceAtMost(4.0) } }
    }

    /** who is there, who comes, who goes, who runs whom */
    private fun people(now: Double, x: Float, y: Float, all: List<FloatArray>) {
        val s = see
        // ---- ours that somebody else is much nearer to go to him; far from everybody they go for good
        for (n in mine.values.toList()) { if (n.taken) continue; val d = hypot(n.x - x, n.y - y); val o = all.minOfOrNull { hypot(it[0] - n.x, it[1] - n.y) } ?: 1e9f; val e = eyes.minOfOrNull { hypot(it[0] - n.x, it[1] - n.y) } ?: 1e9f
            if (tell != null && now > n.mine && o < d * .6f && d > 130f && e > 300f) { handOver(n, now); continue }
            val unseen = d > s + 60f && o > SEE + 60f && e > 320f
            if (unseen && (d > s + 330f && o > SEE + 330f || n.jams > 1 || n.fails > 3 || d > s + 170f && o > SEE + 170f && away(n, x, y) || n.route == null && !n.planning && n.age > 4f)) { vanish(n); continue }
            if (!n.planning && (n.route == null || n.ends && n.next == null || n.jams > 2) && now > n.askT) onward(n, now, x, y) }
        races(x, y, all)
        // ---- nobody's: the nearest player goes on with it, or after a moment whoever sees it
        for ((id, f) in far.entries.toList()) { f.at(now, pose); val d = hypot(pose[0] - x, pose[1] - y)
            if (f.lost > 0.0) { val first = all.none { hypot(it[0] - pose[0], it[1] - pose[1]) < d }; val since = now - f.lost
                if ((if (first) since > 60 && now > f.kept - 44_000 else since > 1600 + 400 * (id % 4)) && d < s + 330f && mine.size < MOST + 8) { far.remove(id); val n = NpcBoat(f.look, pose[0], pose[1], pose[2], pose[3]); n.yaw = f.w; n.mine = now + (if (f.kept > now) 30_000 else 4000); mine[id] = n; if (tell != null) note(n, now) }
                else if (since > 9000) far.remove(id) }
            else if (now - f.stamp > 9000) far.remove(id) }
        // ---- new ones
        if (mine.size >= MOST || pending.get() >= (if (warm > 0f) 3 else 2)) return
        val hr = if (hour >= 0f) hour else Traffic.hourOf(now.toLong()); val goal = want * Traffic.busy(hr)
        var have = 0f; fun count(bx: Float, by: Float, bh: Float) { val dx = x - bx; val dy = y - by; val d = hypot(dx, dy); if (d > s + 260f) return; val to = cos(atan2(dy, dx) - bh) > .35f; have += if (d < 300f) 1f else if (to) (if (d < s) 1f else .7f) else if (d < s) .45f else 0f }
        for (n in mine.values) count(n.x, n.y, n.h); for (f in far.values) { f.at(now, pose); count(pose[0], pose[1], pose[2]) }
        // (several players together: not all of them at once)
        val share = 1 + all.count { hypot(it[0] - x, it[1] - y) < 350f }
        if (have < goal && (share == 1 || rnd.nextInt(share) == 0)) { spawn(now, x, y, all, hr, null); return }
        if (eyes.isNotEmpty()) { val e = eyes.minByOrNull { q -> mine.values.count { hypot(it.x - q[0], it.y - q[1]) < 300f } + far.values.count { hypot(it.x - q[0], it.y - q[1]) < 300f } }!!; if (mine.values.count { hypot(it.x - e[0], it.y - e[1]) < 300f } + far.values.count { hypot(it.x - e[0], it.y - e[1]) < 300f } < 3) spawn(now, x, y, all, hr, e) }
    }
    private var racing: List<RaceRoute> = emptyList()
    /** a race takes its water: whoever is on the course, or would come over it, goes another way; where nobody sees it, it is simply gone, before the start as after it */
    private fun races(x: Float, y: Float, all: List<FloatArray>) {
        val l = RaceWater.courses; val fresh = l !== racing; racing = l; if (l.isEmpty()) return
        for (n in mine.values.toList()) { if (n.taken) continue; val on = RaceWater.onCourse(n.x, n.y, 15f); if (!on && !fresh) continue; val r = n.route; val cross = r != null && !RaceWater.allows(floatArrayOf(n.x, n.y) + r.copyOfRange(min(r.size - 2, n.seg * 2 + 2), r.size)); if (!on && !cross) continue
            if (hidden(n.x, n.y, x, y, see) && all.none { !hidden(n.x, n.y, it[0], it[1], SEE) } && eyes.none { hypot(it[0] - n.x, it[1] - n.y) < 320f }) { vanish(n); continue }
            if (cross) { n.route = null; n.next = null; n.fails = 0; n.askT = 0.0 } }
    }
    private fun away(n: NpcBoat, x: Float, y: Float) = cos(atan2(y - n.y, x - n.x) - n.h) < .2f

    /** is (bx, by) out of sight of somebody at (x, y): too far, or with a good piece of the city between */
    private fun hidden(bx: Float, by: Float, x: Float, y: Float, s: Float): Boolean {
        val d = hypot(bx - x, by - y); if (d > s + 45f) return true; if (d < 130f) return false
        var land = 0f; val n = (d / 5f).toInt(); for (i in 1 until n) { val k = i.toFloat() / n; if (world.solid(x + (bx - x) * k, y + (by - y) * k) > .6f) land += 5f }; return land > 32f
    }
    private fun spawn(now: Double, x: Float, y: Float, all: List<FloatArray>, hr: Float, eye: FloatArray?) {
        val s = see; val cx = eye?.get(0) ?: x; val cy = eye?.get(1) ?: y; val soon = warm > 0f && eye == null; val eyeH = if (look.isNaN()) ph else look
        for (go in 0 until 40) {
            // faster ahead of whoever goes fast, or he would outrun them all
            val a = if (eye == null && abs(pv) > 4f && rnd.nextInt(4) != 0) ph + (rnd.nextFloat() - .5f) * 2.4f else rnd.nextFloat() * 6.2832f
            val d = if (eye != null) 40f + rnd.nextFloat() * 260f else if (soon) 70f + rnd.nextFloat() * (s * .8f) else 140f + rnd.nextFloat() * (s + 20f); val bx = cx + cos(a) * d; val by = cy + sin(a) * d
            if (soon) { val q = abs(Traffic.wrap(atan2(by - y, bx - x) - eyeH)); if (hypot(bx - x, by - y) < (if (q < 1f && warm < 5f) 200f else 60f)) continue } else if (!hidden(bx, by, x, y, s)) continue
            if (all.any { !hidden(bx, by, it[0], it[1], SEE) }) continue; if (eye != null && d < 210f && cos(atan2(by - cy, bx - cx) - eye[2]) > .5f) continue
            if (!helm.roomy(bx, by, 6f) || helm.near(bx, by, 6f) || RaceWater.onCourse(bx, by, 18f)) continue
            if (mine.values.any { hypot(it.x - bx, it.y - by) < 28f } || far.values.any { hypot(it.x - bx, it.y - by) < 28f }) continue
            // to somewhere beyond the player: it comes by, now nearer now further
            val by0 = atan2(cy - by, cx - bx); var q: FloatArray? = null; for (k in 0 until 14) { val o = (rnd.nextFloat() - .5f) * 2f * min(1f, 190f / max(d, 60f)); val l = d * .6f + 160f + rnd.nextFloat() * 520f; val tx = bx + cos(by0 + o) * l; val ty = by + sin(by0 + o) * l; if (helm.roomy(tx, ty, 5f)) { q = floatArrayOf(tx, ty); break } }
            val to = q ?: continue; val wide = helm.roomy(bx, by, 45f); val lk = pickLook(hr.toInt(), wide, helm.roomy(bx, by, 11f), d) ?: continue
            val n = NpcBoat(lk, bx, by, 0f, 0f); pending.incrementAndGet(); val still = { warm > 0f && eye == null || hidden(bx, by, px, py, see) && others.none { !hidden(bx, by, it[0], it[1], SEE) } }
            val job = Runnable { try { val r = way(lk, bx, by, to[0], to[1]); if (r != null && still()) asks.add { val h = atan2(r[3] - r[1], r[2] - r[0]); if (mine.size < MOST && mine.values.none { hypot(it.x - bx, it.y - by) < 16f }) { n.route = r; n.h = h; n.v = lk.speed(if (wide) 120f else 40f) * .7f; n.px = bx; n.py = by; mine[n.id] = n; born++ } } } catch (e: Throwable) { } finally { pending.decrementAndGet() } }
            if (atOnce) job.run() else exec.execute(job); return
        }
    }
    /** somebody of this hour, on a boat for this water, rather not one more of what is there already */
    private fun pickLook(hr: Int, wide: Boolean, middling: Boolean, d: Float): NpcLook? {
        val kinds = HashMap<String, Int>(); for (n in mine.values) kinds.merge(n.look.variant.base, 1, Int::plus); for (f in far.values) kinds.merge(f.look.variant.base, 1, Int::plus)
        val l = ArrayList<Pair<NpcLook, Float>>(); for (k in 0 until 10) { val id = 24 * (1 + rnd.nextInt(NpcLook.MOST / 24 - 1)) + Math.floorMod(hr, 24); if (id in mine || id in far) continue; val q = looks(id); val len = q.variant.len; if (!wide && !middling && len > 8f) continue; if (wide && (q.variant.base == "gondola" || q.rowing)) continue
            l.add(q to .45f.pow(kinds[q.variant.base] ?: 0) * (if (wide && warm <= 0f) .3f + q.speed(200f) / 9f else 1f) * (if (PoliceFleet.isPolice(q.variant.model) && mine.values.any { PoliceFleet.isPolice(it.look.variant.model) }) 0f else 1f)) }
        var r = rnd.nextFloat() * l.sumOf { it.second.toDouble() }.toFloat(); for ((q, w) in l) { r -= w; if (r <= 0f && w > 0f) return q }; return l.firstOrNull { it.second > 0f }?.first
    }
    private fun way(k: NpcLook, sx: Float, sy: Float, tx: Float, ty: Float): FloatArray? = planner.routeFit(sx, sy, tx, ty, k.variant.beam + .7f, 2.1f)?.takeIf { it.size >= 4 && RoutePlanner.length(it) < 3.2f * hypot(tx - sx, ty - sy) + 400f }?.let { NpcHelm.smooth(it) }?.takeIf { RaceWater.allows(it) }

    /** the next place, from where its way ends (or from here): on ahead, not back where it came from */
    private fun onward(n: NpcBoat, now: Double, x: Float, y: Float) {
        n.askT = now + 700; val r = n.route; val from = if (r != null && n.ends) floatArrayOf(r[r.size - 2], r[r.size - 1], atan2(r[r.size - 1] - r[r.size - 3], r[r.size - 2] - r[r.size - 4])) else floatArrayOf(n.x, n.y, n.h); val again = r == null || n.jams > 2; if (n.jams > 2) n.jams = 0
        if (again) { from[0] = n.x; from[1] = n.y; from[2] = n.h }
        val cone = if (n.fails < 2) 1.1f else if (n.fails < 4) 1.9f else 3.1f; var to: FloatArray? = null
        // a real place now and then: a stop, a landmark, an island
        if (n.fails == 0 && rnd.nextInt(3) == 0) places.filter { val d = hypot(it.x - from[0], it.y - from[1]); d in 250f..1300f && abs(Traffic.wrap(atan2(it.y - from[1], it.x - from[0]) - from[2])) < 1f }.let { if (it.isNotEmpty()) { val q = it[rnd.nextInt(it.size)]; to = floatArrayOf(q.x, q.y) } }
        if (to == null) for (k in 0 until 24) { val a = from[2] + (rnd.nextFloat() - .5f) * 2f * cone; val l = 220f + rnd.nextFloat() * 620f; val tx = from[0] + cos(a) * l; val ty = from[1] + sin(a) * l; if (helm.roomy(tx, ty, 5f)) { to = floatArrayOf(tx, ty); break } }
        val t = to; if (t == null) { n.fails++; return }; n.planning = true; val lk = n.look; pending.incrementAndGet()
        val job = Runnable { var w: FloatArray? = null; try { w = way(lk, from[0], from[1], t[0], t[1]) } catch (e: Throwable) { } finally { pending.decrementAndGet() }
            val q = w; asks.add { n.planning = false; val turn = if (q == null) 9f else { val b = FloatArray(2); NpcHelm.point(q, 0, q[0], q[1], 22f, b); abs(Traffic.wrap(atan2(b[1] - q[1], b[0] - q[0]) - from[2])) }
                if (q == null || turn > 1.5f && n.fails < 4) n.fails++ else { n.fails = 0; if (again) { n.route = q; n.seg = 0; n.next = null; n.px = n.x; n.py = n.y; n.stuck = 0f } else n.next = q } } }
        if (atOnce) job.run() else exec.execute(job)
    }
    private fun solids(x: Float, y: Float) {
        val l = ArrayList<FloatArray>(); val p = ArrayList<FloatArray>(); val r = see + 380f; fun add(q: List<FloatArray>) { for (o in q) if (abs(o[0] - x) < r && abs(o[1] - y) < r || eyes.any { e -> abs(o[0] - e[0]) < 350f && abs(o[1] - e[1]) < 350f }) l.add(o) }
        val spots = listOf(floatArrayOf(x, y)) + eyes; val done = HashSet<Long>(); for (e in spots) { val (tx, ty) = world.tileCoords(e[0], e[1]); for (j in ty - 2..ty + 2) for (i in tx - 2..tx + 2) if (done.add(i.toLong() * 100000 + j)) world.tilePiers(i, j)?.let { (b, q) -> l.addAll(b); p.addAll(q) } }
        add(Obstacles.stops); add(RaceWater.solid); add(Obstacles.moored); add(Obstacles.reserved); add(Obstacles.bridges); add(Obstacles.landmarkBridges); helm.solids = l; helm.piers = p
    }

    // ---------------------------------------------------------------- for the picture
    private fun publish(now: Double, x: Float, y: Float) {
        val ids = ArrayList<Int>(); val lk = ArrayList<NpcLook>(); val at = ArrayList<Float>(); val w = ArrayList<FloatArray>(); val was = cur; val s = see
        fun put(id: Int, l: NpcLook, bx: Float, by: Float, h: Float, v: Float) { val d = hypot(bx - x, by - y); if (d > s && !(d < s + 40f && was != null && id in was.ids) && eyes.none { hypot(it[0] - bx, it[1] - by) < 300f }) return
            ids.add(id); lk.add(l); at.add(bx); at.add(by); at.add(h); at.add(v); if (d < 150f) w.add(floatArrayOf(bx, by, h, l.halfLen * .94f, l.halfBeam, l.variant.hitKind.toFloat())) }
        for (n in mine.values) if (!n.taken) put(n.id, n.look, n.x, n.y, n.h, n.v); for ((id, f) in far) { f.at(now, pose); put(id, f.look, pose[0], pose[1], pose[2], pose[3]) }
        prev = was; cur = Frame(System.nanoTime(), ids.toIntArray(), lk.toTypedArray(), at.toFloatArray()); walls = w
    }
    private val posePool = ArrayList<FloatArray>(); private val sizePool = ArrayList<FloatArray>()
    /** The boats as they are now, between the two latest steps. out: poses to draw (NpcBoats' layout), ids and half length / beam in the same order. The arrays are used again next frame */
    fun sample(out: ArrayList<FloatArray>, ids: ArrayList<Int>, sizes: ArrayList<FloatArray>, ns: Long = System.nanoTime()): Int {
        out.clear(); ids.clear(); sizes.clear(); val b = cur ?: return 0; val a = prev; val t = if (a == null || b.ns <= a.ns) 1f else ((ns - b.ns).toFloat() / (b.ns - a.ns)).coerceIn(0f, 1f)
        for (i in b.ids.indices) { val k = b.looks[i]; val id = b.ids[i]; while (posePool.size <= i) { posePool.add(FloatArray(0)); sizePool.add(FloatArray(2)) }; var p = posePool[i]; if (p.size != k.pose.size) { p = FloatArray(k.pose.size); posePool[i] = p }; k.pose.copyInto(p); val o = i * 4
            p[0] = b.at[o]; p[1] = b.at[o + 1]; p[2] = b.at[o + 2]; p[4] = b.at[o + 3]
            val j = if (a == null) -1 else if (i < a.ids.size && a.ids[i] == id) i else a.ids.indexOf(id)
            if (j >= 0) { val q = a!!.at; val e = j * 4; p[0] = q[e] + (p[0] - q[e]) * t; p[1] = q[e + 1] + (p[1] - q[e + 1]) * t; p[2] = q[e + 2] + Traffic.wrap(p[2] - q[e + 2]) * t; p[4] = q[e + 3] + (p[4] - q[e + 3]) * t }
            val z = sizePool[i]; z[0] = k.halfLen; z[1] = k.variant.beam; out.add(p); ids.add(id); sizes.add(z) }
        return out.size
    }
    /** where a boat near (x, y) that is under way will be in [s] seconds, if it goes straight on: x, y, heading (for the self-test) */
    fun ahead(x: Float, y: Float, s: Float): FloatArray? { val f = cur ?: return null; var b: FloatArray? = null; var bd = 400f; for (i in f.ids.indices) { val q = f.at; val o = i * 4; val d = hypot(q[o] - x, q[o + 1] - y); if (q[o + 3] > 1.2f && d < bd) { bd = d; b = floatArrayOf(q[o] + cos(q[o + 2]) * q[o + 3] * s, q[o + 1] + sin(q[o + 2]) * q[o + 3] * s, q[o + 2]) } }; return b }
    /** the nearest police boat of the traffic: x, y, heading, speed (for the self-test) */
    fun patrol(): FloatArray? { val f = cur ?: return null; for (i in f.ids.indices) if (PoliceFleet.isPolice(f.looks[i].variant.model) && f.at[i * 4 + 3] > 1f) return f.at.copyOfRange(i * 4, i * 4 + 4); return null }
    /** the player's collision boxes from the latest step */ fun boxes(): List<FloatArray> = walls
    /** what this phone runs, for the tests: id, x, y, heading, speed */ fun ours(): List<NpcBoat> = mine.values.toList()
}
