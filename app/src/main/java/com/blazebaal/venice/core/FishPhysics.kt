// The physics under the fisherman's rod, all pure and driven by the tests: where a cast flies (Cast), how the float
// rides the real waves and is pulled under (FloatRide), how the rod bends under the line's pull (RodBend), the hooked
// fish against the line (FishFight: it runs, dives, jumps, thrashes, gets tired) and the shoals that move on once they
// have been fished (FishZones). No allocation in the per-frame calls.
package com.blazebaal.venice.core

import kotlin.math.*

/** the bait in the air: from the rod's tip to where it was aimed, slowed by the air, falling as things fall */
class Cast {
    var t = 0f; private set
    var time = 1f; private set
    private var x0 = 0f; private var y0 = 0f; private var z0 = 0f; private var x1 = 0f; private var y1 = 0f; private var vz = 0f
    val p = FloatArray(3)
    fun start(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float) {
        this.x0 = x0; this.y0 = y0; this.z0 = z0; this.x1 = x1; this.y1 = y1
        val d = sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0))
        time = (0.62f + d * 0.042f).coerceIn(0.7f, 2.6f); t = 0f
        vz = (G * time * time / 2f - z0) / time
        at(0f)
    }
    private fun at(s: Float) {
        // the air: fast off the tip, slower at the end
        val u = (1f - exp(-DRAG * s / time)) / (1f - exp(-DRAG))
        p[0] = x0 + (x1 - x0) * u; p[1] = y0 + (y1 - y0) * u; p[2] = max(0f, z0 + vz * s - G * s * s / 2f)
    }
    /** true when it has hit the water */
    fun update(dt: Float): Boolean { t = min(time, t + dt); at(t); return t >= time }
    private companion object { const val G = 9.81f; const val DRAG = 1.1f }
}

/** the float: it sits on the very surface the water shader draws (core/Waves) and only a fish takes it below */
class FloatRide {
    /** metres against the surface (0 floating, negative pulled down) and how fast */
    var off = 0f; private set
    private var v = 0f
    /** its middle's height, and the way it leans (the surface's slope, plus the pull of a fish) */
    var z = 0f; private set
    var leanX = 0f; private set; var leanY = 0f; private set
    fun reset() { off = 0.10f; v = -1.2f }
    /** a nibble's peck, a jerk: down [d] m/s */
    fun peck(d: Float) { v -= d }
    /** [pull]: how far down a fish holds it (m) */
    fun update(dt: Float, x: Float, y: Float, time: Float, amp: Float, pull: Float) {
        var left = dt
        while (left > 0f) {
            val h = min(left, 0.01f); left -= h
            v += ((-pull - off) * 95f - v * 9f) * h; off += v * h
            if (off > 0.07f) { off = 0.07f; v = min(v, 0f) }
        }
        val s = Waves.height(x, y, time, amp)
        z = s + off
        val sx = (Waves.height(x + 0.25f, y, time, amp) - s) * 4f; val sy = (Waves.height(x, y + 0.25f, time, amp) - s) * 4f
        val k = min(1f, dt * 8f)
        leanX += (-sx - leanX) * k; leanY += (-sy - leanY) * k
    }
}

/** a tapered blank bent by a pull at its tip: the curve in the plane of the rod and the pull, by the moment along it */
class RodBend {
    companion object {
        const val N = 20                    // pieces between the hand and the tip
        const val LEN = 2.58f
        const val STEP = LEN / N
        /** how readily each piece bends: the blank thins towards its tip */
        private val SOFT = FloatArray(N) { val t = (it + 0.5f) / N; 0.26f / ((1f - t).pow(1.3f) * 0.95f + 0.05f) }
    }
    /** along the straight rod and across it (towards the pull), and the angle turned, at each joint from the hand on */
    val x = FloatArray(N + 1); val w = FloatArray(N + 1); val a = FloatArray(N + 1)
    init { solve(0f, 0f, 1f) }
    /** [load] 0 none .. 1 the line's limit; ([dx], [dw]) the pull's direction (unit) along and across the rod */
    fun solve(load: Float, dx: Float, dw: Float) {
        for (i in 0..N) { x[i] = i * STEP; w[i] = 0f; a[i] = 0f }
        if (load < 1e-4f) return
        // a rod that bends turns towards the pull and is spared by it: a few rounds settle it
        for (round in 0 until 16) {
            val tx = x[N]; val tw = w[N]
            var ang = 0f; var px = 0f; var pw = 0f
            for (i in 0 until N) {
                val m = (tx - x[i]) * dw - (tw - w[i]) * dx
                val want = (load * m * SOFT[i] * STEP).coerceIn(-0.3f, 0.3f)
                val old = a[i + 1] - a[i]
                ang += old + (want - old) * 0.35f
                px += cos(ang) * STEP; pw += sin(ang) * STEP
                na[i + 1] = ang; nx[i + 1] = px; nw[i + 1] = pw
            }
            for (i in 1..N) { a[i] = na[i]; x[i] = nx[i]; w[i] = nw[i] }
        }
    }
    private val na = FloatArray(N + 1); private val nx = FloatArray(N + 1); private val nw = FloatArray(N + 1)
    val tipAngle get() = a[N]
}

/** how a species fights (assets/jobs/fishing.txt, "fight|"): the weight of each thing it may do, how long it lasts */
class FightStyle(val run: Float, val out: Float, val dive: Float, val jump: Float, val thrash: Float, val back: Float, /** seconds of a fair fight at full size */ val lasts: Float)

class FishFight(private val rnd: java.util.Random) {
    enum class Move { REST, LEFT, RIGHT, OUT, DIVE, JUMP, THRASH, BACK }
    enum class Hint(val text: String) {
        NONE(""), REEL("Recupera!"), GIVE("Molla!"), ROD_LEFT("Canna a sinistra!"), ROD_RIGHT("Canna a destra!"), JUMP("Salta: molla!"), FOLLOW("Viene verso di te: recupera!"), EASY("È stanco: recupera!")
    }
    var move = Move.REST; private set
    private var left = 0f; private var ramp = 0f
    /** metres of line out, the way it lies against the cast's direction (rad, + to the left), metres down (negative: in the air) */
    var dist = 0f; private set
    var ang = 0f; private set
    var depth = 0.6f; private set
    var stamina = 1f; private set
    /** the pull on the line: 1 breaks a stock line ([limit] is this line's) */
    var tension = 0f; private set
    var limit = 1f; private set
    var slackT = 0f; private set; private var overT = 0f
    /** the fish is taking line off the drag (it clicks) */
    var drag = false; private set
    /** broke the surface this frame, with this much force (0 no) */
    var splash = 0f; private set
    /** metres of line wound in since the start: the handle turns with it */
    var wound = 0f; private set
    enum class End { NONE, LANDED, SNAPPED, UNHOOKED }
    var end = End.NONE; private set
    private var strength = 0.5f; private var style = FightStyle(1f, 1f, 1f, 0f, 1f, 1f, 15f)
    private var deep = 3f; private var out = 40f; private var hold = 1f; private var t = 0f; private var beat = 0f; private var jumpT = 0f; private var learn = false
    private var thrashT = 0f
    val gauge get() = tension / limit

    /** [strength] of the species at its size, [hold]: how well the hook sits (0.6 poor .. 1.3 perfect strike), [learn]:
     *  the very first fish forgives more */
    fun start(dist: Float, ang: Float, strength: Float, style: FightStyle, limit: Float, deep: Float, hold: Float, learn: Boolean) {
        this.dist = dist; this.ang = ang; this.strength = strength; this.style = style; this.limit = limit; this.deep = max(0.8f, deep); this.hold = hold; this.learn = learn
        out = dist + 25f; stamina = 1f; tension = 0.45f * limit; slackT = 0f; overT = 0f; wound = 0f; end = End.NONE; depth = 0.6f; t = 0f; jumpT = 0f; drag = false; splash = 0f
        go(Move.OUT); left = 1.2f
    }
    /** out of the net's reach once more: [d] m of line, [breath] of its strength back */
    fun again(d: Float, breath: Float) { dist = d; stamina = max(stamina, breath); end = End.NONE; tension = 0.4f * limit; slackT = 0f; overT = 0f; depth = 0.5f; go(Move.OUT); left = 0.8f; splash = 0.7f }
    private fun go(m: Move) {
        move = m; ramp = 0f
        left = when (m) { Move.REST -> 1.6f + rnd.nextFloat() * 1.8f; Move.JUMP -> 0.95f; Move.BACK -> 1.2f + rnd.nextFloat(); Move.THRASH -> 1.2f + rnd.nextFloat(); else -> 1.5f + rnd.nextFloat() * 1.6f } * (if (learn && m == Move.REST) 1.4f else 1f)
        if (m == Move.JUMP) { jumpT = 0f; splash = 0.8f }
    }
    private fun next(): Move {
        if (move != Move.REST) return Move.REST
        if (stamina < 0.1f) return Move.REST
        val s = style; val side = s.run
        var r = rnd.nextFloat() * (side + s.out + s.dive + s.jump + s.thrash + s.back)
        r -= side; if (r < 0f) return if (ang > 0.45f) Move.RIGHT else if (ang < -0.45f) Move.LEFT else if (rnd.nextBoolean()) Move.LEFT else Move.RIGHT
        r -= s.out; if (r < 0f) return Move.OUT
        r -= s.dive; if (r < 0f) return Move.DIVE
        r -= s.jump; if (r < 0f) return Move.JUMP
        r -= s.thrash; if (r < 0f) return Move.THRASH
        return Move.BACK
    }
    /** [reel]: winding in, at [speed] m/s; [rod]: the rod held to the left (+1) .. right (-1) */
    fun update(dt: Float, reel: Boolean, speed: Float, rod: Float) {
        splash = 0f
        if (end != End.NONE || dt <= 0f) return
        t += dt; left -= dt; ramp = min(1f, ramp + dt / (if (learn) 0.9f else 0.55f))
        if (left <= 0f) go(next())
        val vig = 0.30f + 0.70f * stamina
        val s = strength * vig
        var pull = 0.16f * s; var run = 0f; var side = 0f; var wantDeep = 0.45f + 0.35f * min(deep, 4f) * stamina
        when (move) {
            Move.REST -> {}
            Move.LEFT -> { pull = 0.10f + 0.78f * s; side = 1f; run = 0.5f * s }
            Move.RIGHT -> { pull = 0.10f + 0.78f * s; side = -1f; run = 0.5f * s }
            Move.OUT -> { pull = 0.14f + 1.0f * s; run = 2.1f * s }
            Move.DIVE -> { pull = 0.12f + 0.92f * s; run = 0.7f * s; wantDeep = deep }
            Move.JUMP -> { pull = 0.1f; jumpT += dt; run = 0.6f }
            Move.THRASH -> { beat += dt * 21f; pull = 0.12f + s * (0.55f + 0.35f * sin(beat)); wantDeep = 0.05f }
            Move.BACK -> { pull = 0f; run = -1.5f * (0.5f + s) }
        }
        pull *= ramp; run *= ramp
        // the rod held against a sideways run turns the fish and spares the line; held with it, it does the opposite
        val against = -side * rod.coerceIn(-1f, 1f)
        if (side != 0f) pull *= 1f - 0.30f * against
        var want: Float
        if (reel) {
            want = pull + 0.36f + (if (move == Move.JUMP) 0.75f * ramp * (0.5f + strength) else 0f)
            // a stronger rod and reel load the line no more than a small one: the limit grows, the work doesn't
            val give = speed * (1f - 1.05f * pull / max(0.6f, limit)).coerceIn(-0.1f, 1f) - run * 0.35f
            dist -= give * dt; wound += max(0f, give) * dt; drag = false
        } else {
            // the drag slips: the fish takes line and the pull stays what the drag lets through
            want = min(pull * 0.62f, 0.62f * limit)
            dist += run * dt * (if (run < 0f) 1f else 0.9f); drag = run > 0.25f && pull > 0.2f
        }
        // a fish swimming at the boat leaves the line hanging unless it is wound in
        if (move == Move.BACK && !reel) want = 0f
        if (move == Move.BACK && reel) want = 0.24f
        tension += (want - tension) * (1f - exp(-dt * 6.5f))
        // sideways: the run against the rod's side pull
        ang = (ang + (side * 0.30f * s * (1f - 0.7f * max(0f, against)) * ramp + rod * 0.10f * min(1f, tension)) * dt).coerceIn(-0.95f, 0.95f)
        depth += ((if (dist < 5f) min(wantDeep, 0.3f) else wantDeep) - depth) * min(1f, dt * 1.6f)
        if (move == Move.JUMP) { val h = 0.95f; depth = -(0.25f + 0.75f * strength) * 4f * (jumpT / h) * (1f - jumpT / h); if (jumpT < h && jumpT + dt >= h) splash = 1f }
        if (move == Move.THRASH) { thrashT -= dt; if (thrashT <= 0f) { thrashT = 0.28f; splash = 0.45f } }
        // tired by pulling: the harder the line works, and the better the rod is held, the sooner
        val g = tension / limit
        stamina = max(0f, stamina - dt / style.lasts * (0.35f + 1.35f * g.coerceIn(0f, 1f) + 0.8f * max(0f, against)))
        dist = dist.coerceIn(0f, out)
        if (dist >= out && !reel) tension = max(tension, pull)
        // the two ways to lose it, each with a moment to put it right
        if (g > 1f) { overT += dt; if (overT > (if (learn) 1.4f else 0.40f)) end = End.SNAPPED } else overT = max(0f, overT - dt * 2f)
        if (g < 0.075f) { slackT += dt; if (slackT > (if (learn) 6f else 2.6f * hold)) end = End.UNHOOKED } else slackT = max(0f, slackT - dt * 1.5f)
        if (end == End.NONE && dist <= LAND) end = End.LANDED
    }
    /** what to do this very moment, in plain words */
    fun hint(reeling: Boolean, rod: Float): Hint = when {
        move == Move.JUMP -> Hint.JUMP
        gauge > 0.78f -> Hint.GIVE
        move == Move.BACK -> Hint.FOLLOW
        slackT > 0.35f -> Hint.REEL
        move == Move.LEFT && rod > -0.4f -> Hint.ROD_RIGHT
        move == Move.RIGHT && rod < 0.4f -> Hint.ROD_LEFT
        (move == Move.OUT || move == Move.DIVE) && strength * (0.3f + 0.7f * stamina) > 0.45f * limit -> Hint.GIVE
        stamina < 0.12f -> Hint.EASY
        else -> Hint.REEL
    }
    companion object { const val LAND = 1.9f }
}

/** the shoals: a few at a time on the lagoon's grounds, each worth so many fish; fished out, it is gone and another
 *  comes up somewhere else */
class FishZones(private val rnd: java.util.Random) {
    class Shoal(val ground: FishData.Zone, val r: Float, var stock: Int, val full: Int) {
        val x get() = ground.x; val y get() = ground.y
        /** 0 not there .. 1 there: it fades in and out on the map and in the water */
        var show = 0f; var leaving = false
        fun inside(px: Float, py: Float): Boolean = !leaving && (px - x) * (px - x) + (py - y) * (py - y) < r * r
    }
    /** replaced as a whole when it changes: the HUD's thread reads it while the game's writes */
    @Volatile var list: List<Shoal> = emptyList(); private set
    private val recent = ArrayDeque<String>()

    fun open(x: Float, y: Float) { list = emptyList(); recent.clear(); repeat(COUNT) { add(x, y) }; for (s in list) s.show = 1f }
    fun close() { list = emptyList() }
    private fun add(x: Float, y: Float) {
        val busy = list.map { it.ground.id }
        val free = FishData.zones.filter { it.id !in busy && it.id !in recent }.ifEmpty { FishData.zones.filter { it.id !in busy } }
        if (free.isEmpty()) return
        // there is always one a short way off; the others anywhere
        val near = list.none { !it.leaving && d(it.ground, x, y) < NEAR }
        val pool = if (near) FishData.zones.filter { it.id !in busy && it.id != recent.lastOrNull() && d(it, x, y) < NEAR }.ifEmpty { free } else free
        var w = 0f; for (g in pool) w += g.often
        var q = rnd.nextFloat() * w; var g = pool.last(); for (k in pool) { q -= k.often; if (q <= 0f) { g = k; break } }
        val n = 5 + rnd.nextInt(5)
        list = list + Shoal(g, g.rMin + (g.rMax - g.rMin) * rnd.nextFloat(), n, n)
    }
    private fun d(g: FishData.Zone, x: Float, y: Float) = sqrt((g.x - x) * (g.x - x) + (g.y - y) * (g.y - y))
    fun at(x: Float, y: Float): Shoal? { for (s in list) if (s.inside(x, y)) return s; return null }
    fun nearest(x: Float, y: Float): Shoal? = list.filter { !it.leaving }.minByOrNull { d(it.ground, x, y) }
    /** a fish less; true when that was the last one */
    fun take(s: Shoal): Boolean { s.stock--; if (s.stock <= 0 && !s.leaving) { s.leaving = true; return true }; return false }
    /** true when a new one has come up */
    fun update(dt: Float, x: Float, y: Float): Boolean {
        var gone = false
        for (s in list) { s.show = if (s.leaving) s.show - dt / 5f else min(1f, s.show + dt / 3f); if (s.show <= 0f && s.leaving) gone = true }
        if (!gone) return false
        for (s in list) if (s.leaving && s.show <= 0f) { recent.addLast(s.ground.id); while (recent.size > 3) recent.removeFirst() }
        list = list.filter { !(it.leaving && it.show <= 0f) }
        while (list.size < COUNT) { val n = list.size; add(x, y); if (list.size == n) break }
        return true
    }
    companion object { const val COUNT = 4; const val NEAR = 2300f }
}
