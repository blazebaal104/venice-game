// The ferry's passengers: everybody comes on foot from somewhere no one on the water can see (FerryStops.find), queues on
// the jetty, goes down the steps one at a time, takes the ferryman's hand over the side, stands in a spot of their own for
// the crossing, pays as they step off and walks away until they are out of sight again. Nobody is ever put in or taken away
// in view: a person who is not wanted waits, unseen, at the far end of the way. One set of people serves both banks.
//
// Everybody's place is in the frame of the berth (FerryStops.bx, by: the boat's frame as she lies there), ashore as aboard;
// aboard it moves with the boat.
package com.blazebaal.venice.core

import kotlin.math.*

class FerryPeople(val cap: Int, private val rnd: java.util.Random) {
    enum class Doing { /** out of sight, free */ AWAY, COMING, QUEUE, BOARDING, ABOARD, LEAVING }
    class Person(val id: Int) {
        var doing = Doing.AWAY; internal set
        /** whose berth's frame x, y, z are in while ashore */
        var stop: FerryStops.Stop? = null; internal set
        var aboard = false; internal set
        val act = Act()
        /** their character is loaded: until then they stay out of sight (set by the renderer) */
        @Volatile var ready = false
        internal val way = ArrayList<FloatArray>(); internal var wi = 0
        internal var place = 0; internal var spot = 0; internal var wait = 0f; internal var pace = 1.2f; internal var paid = false
        internal val look = FloatArray(3)
        /** what their own feet find: the stage's boards and steps; ashore the pavement they walk on, never the steps down to the landing beside it */
        internal val under: (Float, Float) -> Float = { x, y -> if (x >= FerryStops.bx(-0.5f)) max(act.z, Z.GROUND).coerceAtMost(Z.GROUND + 0.1f) else underfoot(x, y) }
        internal val grip = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, -1f, 0f), 0.022f)
        internal val coin = Grip(FloatArray(3), floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 0f, 1f), 0.008f, Grip.Kind.PINCH)
        val shown get() = doing != Doing.AWAY && ready
    }
    val people = Array(cap) { Person(it) }
    /** somebody stepped onto or off the boat this step: which way she dips */
    var dip = 0f
    /** coins handed over this step */
    var coins = 0
    /** the hand the ferryman should hold out, in the boat's frame; null: nobody is at the side */
    var hand: FloatArray? = null; private set
    private val handP = FloatArray(3)
    private var time = 0f

    companion object {
        /** where they step over the side, and the way down the middle of the boat */
        val SIDE_X = FerryStops.bx(FerryStops.STEP_MID); const val AISLE = 0.11f; const val FILE = 0.36f
        /** the standing places: eight rows of two, the last of one, inside the open part */
        fun spot(i: Int, o: FloatArray) { val k = i / 2; o[0] = 2.42f - k * 0.61f; o[1] = AISLE + (if (i % 2 == 0) FILE else -FILE) * (if (k == 0 || k == 7) 0.86f else 1f); o[2] = FerryRower.SOLE }
        /** what a foot finds at (x, y) of the berth: the pavement, the deck, the way down the treads (a foot is smoother on their slope than on their edges), the landing, the boat's boards */
        fun underfoot(x: Float, y: Float): Float { val u = FerryStops.BERTH_U - x; val w = FerryStops.BERTH_W - y
        return if (w < FerryStops.DECK_HW) (if (u > -0.5f) FerryStops.DECK_Z else Z.GROUND)
        else if (w < FerryStops.LAND_W0) FerryStops.DECK_Z + (FerryStops.LAND_Z - FerryStops.DECK_Z) * (w - FerryStops.DECK_HW + 0.08f) / (FerryStops.LAND_W0 - FerryStops.DECK_HW + 0.08f)
        else FerryStops.LAND_Z + (FerryRower.SOLE - FerryStops.LAND_Z) * ((w - FerryStops.LAND_W1) / 0.35f).coerceIn(0f, 1f) }
        const val SPOTS = 15
        /** the places [n] people take: towards the bow first, then behind the ferryman, those he stands among last of all; who goes furthest gets in first */
        fun plan(n: Int): IntArray { val o = FloatArray(3)
            val near = (0 until SPOTS).sortedBy { spot(it, o); abs(o[0] - 0.9f) + (if (abs(o[0] - FerryRower.HELP_X) < 0.5f) 9f else 0f) }.take(n); return near.sortedByDescending { spot(it, o); abs(o[0] - SIDE_X) }.toIntArray() }
    }

    fun count(d: Doing, s: FerryStops.Stop? = null): Int { var n = 0; for (p in people) if (p.doing == d && (s == null || p.stop === s)) n++; return n }
    val aboard get() = count(Doing.ABOARD)
    val free: Int get() = count(Doing.AWAY)
    /** at the stop or on the way to it */
    fun expected(s: FerryStops.Stop) = count(Doing.COMING, s) + count(Doing.QUEUE, s)

    /** sends [n] people to queue at [s]. [now]: already standing there (only while nobody sees: the picture is black) */
    fun gather(s: FerryStops.Stop, n: Int, now: Boolean) {
        var k = expected(s); var late = 0f; val start = rnd.nextInt(cap)
        for (i in 0 until cap) { if (k >= n) return
            val p = people[(start + i) % cap]; if (p.doing != Doing.AWAY) continue
            p.stop = s; p.aboard = false; p.place = k; p.paid = false; p.pace = 1.05f + rnd.nextFloat() * 0.35f; for (j in 0..2) p.look[j] = rnd.nextFloat()
            come(p, s); p.wait = late; late += 0.7f + rnd.nextFloat() * 2.6f
            if (now) { place(p); p.doing = Doing.QUEUE } else p.doing = Doing.COMING
            k++ }
    }
    private val q2 = FloatArray(2); private val q3 = FloatArray(3)
    private fun add(p: Person, u: Float, w: Float, z: Float) { p.way.add(floatArrayOf(FerryStops.bx(u), FerryStops.by(w), z)) }
    private fun come(p: Person, s: FerryStops.Stop) {
        p.way.clear(); p.wi = 0; val w = s.way; val n = w.size / 2; val o = 0.22f + 0.16f * p.look[0]
        for (i in n - 1 downTo 0) add(p, w[i * 2], w[i * 2 + 1] + (if (i == n - 1) 0f else o), s.high[i])
        val a = p.way[0]; p.act.x = a[0]; p.act.y = a[1]; p.act.z = a[2]
        if (p.way.size > 1) p.act.yaw = atan2(p.way[1][1] - a[1], p.way[1][0] - a[0])
    }
    private fun place(p: Person) { FerryStops.queue(p.place, q2); p.act.x = FerryStops.bx(q2[0]); p.act.y = FerryStops.by(q2[1]); p.act.z = floor(q2[0]); p.act.yaw = queueYaw(p); p.way.clear(); p.wi = 0 }
    private fun floor(u: Float) = if (u > -0.5f) FerryStops.DECK_Z else Z.GROUND
    /** along the jetty towards the water, each a little their own way */
    private fun queueYaw(p: Person) = PI.toFloat() + (p.look[1] - 0.5f) * 0.9f

    /** those whose character isn't there yet when the picture comes back start again from out of sight */
    fun curtain() { for (p in people) if (p.doing == Doing.QUEUE && !p.ready) { p.stop?.let { come(p, it); p.doing = Doing.COMING; p.wait = 0f } } }

    // ---- the boat at the stop
    private var boarding: IntArray = IntArray(0); private var gone = 0
    /** begins boarding everybody who is queuing at [s] (at most [most]) */
    fun openBoarding(s: FerryStops.Stop, most: Int) { val l = people.filter { it.doing == Doing.QUEUE && it.stop === s }.sortedBy { it.place }.take(most); val pl = plan(l.size); for ((i, p) in l.withIndex()) p.spot = pl[i]; boarding = IntArray(l.size) { l[it].id }; gone = 0 }
    val toBoard get() = boarding.size
    /** nobody else is coming down the steps and everybody stands in their place */
    fun allAboard() = gone >= boarding.size && count(Doing.BOARDING) == 0
    private var leaving: IntArray = IntArray(0); private var left = 0
    fun openLeaving(s: FerryStops.Stop) { val o = FloatArray(3); val l = people.filter { it.doing == Doing.ABOARD }.sortedBy { spot(it.spot, o); abs(o[0] - SIDE_X) }; leaving = IntArray(l.size) { l[it].id }; left = 0; for (p in l) p.stop = s }
    fun allOff() = left >= leaving.size && people.none { it.doing == Doing.LEAVING && it.aboard }
    /** nobody at the side: the ferryman can go */
    private fun sideBusy(): Boolean { for (p in people) { if (p.doing == Doing.BOARDING && p.wi < 4) return true; if (p.doing == Doing.LEAVING && (p.aboard || p.wi < 5)) return true }; return false }

    /** [helper]: the ferryman stands ready to help; [rough]: how unsteady the boat is (Rowing.rough), [turn] her turning */
    fun update(dt: Float, helper: Boolean, rough: Float, sway: Float) {
        time += dt; hand = null
        // who goes next: down the steps when the one before is on the landing, so that they come one after the other and not in a heap
        if (helper && gone < boarding.size && !sideBusy()) { val p = people[boarding[gone++]]; p.doing = Doing.BOARDING; p.way.clear(); p.wi = 0; val S = FerryStops
            add(p, S.STEP_MID, 0.86f, S.DECK_Z); for (k in 0 until 3) add(p, S.STEP_MID, S.DECK_HW + 0.06f + 0.2f * (k + 0.5f), S.DECK_Z - 0.21f * (k + 1)); add(p, S.STEP_MID, S.LAND_W0 + 0.36f, S.LAND_Z)
            p.way.add(floatArrayOf(SIDE_X, 0.42f, FerryRower.SOLE)); spot(p.spot, q3); if (abs(q3[0] - SIDE_X) > 0.5f) { val by = if (q3[0] < FerryRower.HELP_X) -0.36f else AISLE; p.way.add(floatArrayOf(SIDE_X + sign(q3[0] - SIDE_X) * 0.3f, by, FerryRower.SOLE)); p.way.add(floatArrayOf(q3[0], by, FerryRower.SOLE)) }; p.way.add(q3.copyOf())
            // the queue closes up
            for (o in people) if (o.doing == Doing.QUEUE && o.stop === p.stop) o.place = max(0, o.place - 1) }
        if (helper && left < leaving.size && people.none { it.doing == Doing.LEAVING && it.aboard }) { val p = people[leaving[left++]]; p.doing = Doing.LEAVING; p.paid = false; p.way.clear(); p.wi = 0; val S = FerryStops; val s = p.stop!!
            p.way.add(floatArrayOf(SIDE_X, 0.40f, FerryRower.SOLE)); add(p, S.STEP_MID, S.LAND_W0 + 0.36f, S.LAND_Z); for (k in 2 downTo 0) add(p, S.STEP_MID, S.DECK_HW + 0.06f + 0.2f * (k + 0.5f), S.DECK_Z - 0.21f * (k + 1)); add(p, S.STEP_MID, 0.55f, S.DECK_Z)
            add(p, 4.7f, S.LEAVE_W, S.DECK_Z); add(p, 0f, S.LEAVE_W, S.DECK_Z); val w = s.way; for (i in 0 until w.size / 2) add(p, w[i * 2], w[i * 2 + 1] - (if (i == w.size / 2 - 1) 0f else 0.25f), s.high[i]) }
        for (p in people) step(p, dt, rough, sway)
    }

    private fun turn(a: Act, to: Float, dt: Float, w: Float = 3f) { var d = to - a.yaw; while (d > PI) d -= 2f * PI.toFloat(); while (d < -PI) d += 2f * PI.toFloat(); a.yaw += d.coerceIn(-w * dt, w * dt) }
    /** walks on along the way; true at its end */
    private fun walk(p: Person, dt: Float, v: Float): Boolean {
        if (p.wi >= p.way.size) return true
        val a = p.act; val w = p.way[p.wi]; val dx = w[0] - a.x; val dy = w[1] - a.y; val d = hypot(dx, dy); val m = v * dt
        if (d > 0.04f) turn(a, atan2(dy, dx), dt, 4f)
        if (d <= m) { a.x = w[0]; a.y = w[1]; a.z = w[2]; p.wi++; return p.wi >= p.way.size }
        // steps are taken near them, not all along the way there
        a.x += dx / d * m; a.y += dy / d * m; if (d < 0.45f || abs(w[2] - a.z) < 0.02f) a.z += (w[2] - a.z) * min(1f, m / max(0.05f, d) * 1.3f); return false
    }
    /** somebody close in front on the same ground: wait for them */
    private fun blocked(p: Person): Boolean { val a = p.act; val c = cos(a.yaw); val s = sin(a.yaw)
        for (o in people) if (o !== p && o.stop === p.stop && o.doing == p.doing && o.aboard == p.aboard) { val dx = o.act.x - a.x; val dy = o.act.y - a.y; val f = dx * c + dy * s; if (f > 0.05f && f < 0.75f && abs(dy * c - dx * s) < 0.35f) return true }
        return false }

    private fun step(p: Person, dt: Float, rough: Float, sway: Float) {
        val a = p.act; if (p.doing == Doing.AWAY) return
        a.ground = if (p.doing == Doing.BOARDING || p.doing == Doing.LEAVING || p.doing == Doing.QUEUE) p.under else null
        a.left = null; a.right = null; a.lean = 0f; a.bend = 0f; a.side = 0f; a.twist = 0f; a.stance = 0.24f; a.stride = 0f; a.lookPitch = 0f
        val t = time * (0.22f + 0.16f * p.look[2]) + p.look[0] * 40f; val glance = 0.55f * sin(t) * (0.6f + 0.4f * sin(t * 0.37f + 1f))
        when (p.doing) {
            Doing.COMING -> {
                a.lookYaw = glance * 0.4f
                if (!p.ready) return
                if (p.wait > 0f) { p.wait -= dt; return }
                if (p.wi < p.way.size) { if (!blocked(p)) walk(p, dt, p.pace) }
                else { FerryStops.queue(p.place, q2); if (goTo(p, FerryStops.bx(q2[0]), FerryStops.by(q2[1]), floor(q2[0]), dt, p.pace)) p.doing = Doing.QUEUE }
            }
            Doing.QUEUE -> { FerryStops.queue(p.place, q2); val there = goTo(p, FerryStops.bx(q2[0]), FerryStops.by(q2[1]), floor(q2[0]), dt, 0.8f); if (there) turn(a, queueYaw(p), dt, 1.6f); a.lookYaw = glance; a.stride = if (there) 0.06f * (if (p.look[1] > 0.5f) 1f else -1f) else 0f }
            Doing.BOARDING -> {
                val k = p.wi; val down = k in 1..4; val over = k == 5
                a.lookPitch = if (k in 1..5) 0.42f else 0.1f
                if (k in 4..5 && a.y < FerryStops.by(FerryStops.DECK_HW + 0.45f)) { // the ferryman's hand, from the landing until both feet are on the boards
                    handP[0] = SIDE_X - 0.36f; handP[1] = 0.62f + 0.35f * (a.y - 0.4f).coerceIn(0f, 0.7f); handP[2] = 1.22f + 0.25f * (a.z - FerryRower.SOLE); hand = handP
                    for (i in 0..2) p.grip.p[i] = handP[i]; p.grip.p[2] += 0.02f; a.right = p.grip }
                if (over && !p.aboard && a.y < 0.80f) { p.aboard = true; dip = 0.045f }
                if (over) { a.stance = 0.34f; a.side = sway }
                if (walk(p, dt, if (down) 0.95f else if (over) 0.75f else if (p.aboard) 0.8f else 1.25f)) { p.doing = Doing.ABOARD; p.aboard = true }
            }
            Doing.ABOARD -> {
                // feet apart on the boards, giving with the boat; most look where they are going, some back at the bank they left
                spot(p.spot, q3); goTo(p, q3[0], q3[1], q3[2], dt, 0.5f); turn(a, (p.look[1] - 0.5f) * 1.5f + (if (p.look[2] > 0.8f) 2.6f else 0f), dt, 1.4f)
                val r = rough.coerceIn(0f, 1f); a.stance = 0.30f + 0.12f * r; a.bend = 0.10f * r; a.side = sway * (0.9f + 0.6f * p.look[0]); a.lookYaw = glance; a.lookPitch = 0.22f * r
            }
            Doing.LEAVING -> {
                val k = p.wi
                if (k == 1 && !p.paid) {
                    // at the side: the coins into the ferryman's hand
                    turn(a, 2.2f, dt); p.wait += dt; handP[0] = SIDE_X - 0.36f; handP[1] = 0.52f; handP[2] = 1.18f; hand = handP
                    for (i in 0..2) p.coin.p[i] = handP[i]; p.coin.p[2] += 0.05f; a.right = p.coin; a.lookPitch = 0.3f
                    if (p.wait > 0.75f) { p.paid = true; coins++; p.wait = 0f }
                    return
                }
                if (k in 1..2) { handP[0] = SIDE_X - 0.36f; handP[1] = 0.70f; handP[2] = 1.25f; hand = handP; for (i in 0..2) p.grip.p[i] = handP[i]; if (k == 1) a.left = p.grip }
                if (k == 1 && p.aboard && a.y > 0.80f) { p.aboard = false; dip = -0.04f }
                if (k > 1) p.aboard = false
                a.lookPitch = if (k in 1..5) 0.35f else 0f; a.lookYaw = if (k > 6) glance * 0.5f else 0f
                if (k > 6 && blocked(p)) return
                if (walk(p, dt, if (k == 0) 0.85f else if (k <= 5) 0.85f else p.pace)) { p.doing = Doing.AWAY; p.stop = null }
            }
            Doing.AWAY -> {}
        }
    }
    private fun goTo(p: Person, x: Float, y: Float, z: Float, dt: Float, v: Float): Boolean {
        val a = p.act; val dx = x - a.x; val dy = y - a.y; val d = hypot(dx, dy); if (d < 0.03f) { a.z = z; return true }
        if (d > 0.3f) turn(a, atan2(dy, dx), dt, 4f); val m = min(d, v * dt); a.x += dx / d * m; a.y += dy / d * m; if (d < 0.5f) a.z = z; return false }

    /** ends it all (the picture is black, or the shift is over) */
    fun clear() { for (p in people) { p.doing = Doing.AWAY; p.stop = null; p.aboard = false }; boarding = IntArray(0); leaving = IntArray(0); gone = 0; left = 0 }

    /** the people's looks: mostly the light characters (they are many), [fine] of them the detailed ones; never the player's own */
    object Looks { fun of(n: Int, fine: Int, avoid: String, r: java.util.Random): List<String> {
        val light = Presets.all.filter { !it.metahuman }.toMutableList(); val rich = Presets.all.filter { it.metahuman && it.id != avoid }.toMutableList(); java.util.Collections.shuffle(light, r); java.util.Collections.shuffle(rich, r)
        return List(n) { i -> val h = 0.95f + (r.nextInt(100)) / 1000f; val b = (r.nextInt(100) - 45) / 100f
            // the detailed ones spread among the others, so that every group has some
            if (fine > 0 && i % max(1, n / fine) == 0 && i / max(1, n / fine) < fine) Look(rich[i / max(1, n / fine) % rich.size].id, top = r.nextInt(14), bottom = intArrayOf(0, 2, 3, 4, 11, 12)[r.nextInt(6)], height = h, build = b,
                topStyle = intArrayOf(0, 2, 3, 5)[r.nextInt(4)], bottomStyle = intArrayOf(1, 2, 2)[r.nextInt(3)], topPattern = if (r.nextInt(4) == 0) 1 else 0, shoeStyle = r.nextInt(2)).encode()
            else Look(light[i % light.size].id, hair = if (i < light.size) -1 else r.nextInt(12), height = h, build = b).encode() } } }
}
