// What goes on outside a police station: the officer who walks up and down the pontoon, the two who talk by the door, and what they do
// when you bring somebody in - down to the launch, a hand under the prisoner's arm over the rail, up the gangway and through the door.
// Everything is in the site's frame (core/Station: x along the quay, y out to the water, z up); the player's launch lies still in its berth
// meanwhile. Pure logic: jobs/StationRun decides when, render/StationScene draws it.
package com.blazebaal.venice.core

import kotlin.math.*

class StationLife(val site: Station.Site, seed: Long) {
    enum class Step { /** nobody to hand over */ NONE, /** they come down to the launch */ COME, /** up from the bench */ RISE, /** over the rail */ OVER, /** to the door, held by the arm */ WALK, /** inside */ GONE }
    sealed class Ev { class Say(val who: String, val text: String, val x: Float, val y: Float) : Ev(); /** off your boat: you can go */ object Ashore : Ev(); object Handed : Ev(); class Door(val open: Boolean) : Ev() }
    private val plan = plans(site)
    /** the door's leaf: x, y of its hinge, the sill's height, width, height (site frame, shut along +x) */
    val leaf get() = plan.leaf
    /** others who come in from the water (core/Convoy), for the door */ @Volatile var guests: List<Boarding> = emptyList()
    /** 0 shut .. 1 open */
    var door = 0f; private set

    /** somebody on duty here. [n] 0 walks the pontoon, 1 and 2 talk by the door */
    inner class Officer(val n: Int) {
        val walk = Boarding(); val act = Act(); var shown = true; internal set
        internal var at = 0; internal var t = 0f; internal var wait = 4f + 5f * r.nextFloat(); internal var clip = "idle"; internal var clipT = 0f; internal var clock = 0f; internal var k = 0f; internal var hold = 0f; internal var inside = 0f; internal var home = true
        internal val left = grip(); internal val right = grip(); internal var near = 0f; internal var salute = 0f; internal var saluted = false; internal var saidIt = false
    }
    private val r = java.util.Random(seed)
    val officers = List(3) { Officer(it) }
    init { for (o in officers) { if (o.n == 0) { val p = plan.beat[0]; o.walk.reset(p[0], p[1], p[2], PI.toFloat() / 2f) } else { val p = plan.pair[o.n - 1]; o.walk.reset(p[0], p[1], p[2], p[3]) } } }

    /** your shift has just begun here */
    var fresh = false
    // ---- the prisoner
    var step = Step.NONE; private set
    var t = 0f; private set
    val him = Boarding(); val hisAct = Act(); var hisShown = false; private set
    private val tiedL = grip(); private val tiedR = grip(); private var flip = 1f; private var bx = 0f; private var by = 0f; private var sitY = 0.5f; private val trail = ArrayList<FloatArray>(); private var all = 0f; private var cuffed = true
    /** they have them, or have had them: nothing more to do aboard */
    val busy get() = step in Step.COME..Step.WALK; val tied get() = cuffed
    /** a place of the launch in its berth ([x], [y] its own metres) */
    private fun own(x: Float, y: Float) = f(bx + flip * x, by + flip * y)
    private val hopX get() = bx + flip * -1.95f
    /** you lie in the berth, the bow along +x or (-1) along -x, with somebody on the stern bench */
    fun bring(turned: Boolean, tied: Boolean, /** across the bench */ y: Float = 0.5f): Boolean {
        if (step != Step.NONE && step != Step.GONE) return false
        flip = if (turned) -1f else 1f; bx = site.launch[0]; by = site.launch[1]; sitY = y; cuffed = tied; step = Step.COME; t = 0f; all = 0f; trail.clear(); hisShown = false
        // the one who walks the pontoon and one of the two from the door
        val a = officers[0]; val b = officers[1]; a.home = false; b.home = false; a.clip = "idle"; b.clip = "idle"
        a.walk.walk(Boarding.Place.OWN, listOf(f(hopX + 0.75f, plan.y + 0.1f, D))); b.walk.walk(Boarding.Place.OWN, plan.door.take(plan.door.size - 1).reversed().filter { hypot(it[0] - b.walk.x, it[1] - b.walk.y) > 0.4f && it[1] > -1.4f } + listOf(f(hopX - 0.95f, plan.y - 0.05f, D)))
        val s = own(-2.95f, sitY); him.reset(s[0], s[1], DECK, if (turned) PI.toFloat() else 0f); return true
    }
    /** from over the water, across your stern, on what happens between the two: eye and look at, site frame, into [o]; false: nothing (more) to see */
    fun shot(o: FloatArray): Boolean {
        if (step == Step.NONE || step == Step.GONE || step == Step.WALK && t > SHOT_S) return false
        val a = officers[0].walk; val early = step == Step.COME || step == Step.RISE && t < 1f; val tx = if (early) (hopX + a.x.coerceIn(hopX - 5f, hopX + 5f)) / 2f else him.x; val ty = if (early) plan.y + 0.8f else him.y
        val w = if (step == Step.WALK) (t / 4f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) } else 0f; val back = -flip * 2.7f
        o[0] = hopX + back + (him.x - hopX) * 0.62f * w; o[1] = by + 3.5f - 0.5f * w; o[2] = 2.55f + 1.05f * w; o[3] = tx; o[4] = ty; o[5] = 1.35f + (if (early) 0f else 0.55f * (him.z - DECK)); return true
    }
    /** nothing came of it (you sailed off, the shift ended) */
    fun drop() { if (step == Step.NONE) return; step = Step.NONE; hisShown = false; t = 0f; for (o in officers) send(o) }
    private fun go(s: Step) { step = s; t = 0f }
    private fun say(ev: MutableList<Ev>, o: Officer, key: String) { val l = LINES.getValue(key); ev.add(Ev.Say("Agente", l[r.nextInt(l.size)], o.walk.x, o.walk.y)) }

    /** ([px], [py]): you, in the site's frame; [duty]: you are in uniform; [wash]: how fast your boat goes */
    fun update(dt: Float, px: Float, py: Float, duty: Boolean, wash: Float, ev: MutableList<Ev>) {
        if (dt <= 0f) return
        t += dt; hand(dt, ev)
        for (o in officers) live(o, dt, px, py, duty, wash)
        officers[0].let { o -> if (o.salute > 0f && !o.saidIt) { o.saidIt = true; if (step == Step.NONE || step == Step.GONE) say(ev, o, if (fresh) "start" else "salute"); fresh = false }; if (o.salute <= 0f) o.saidIt = false }
        // the door minds whoever is before it
        val near = guests + (if (hisShown) listOf(him) else emptyList()) + officers.filter { it.shown && !it.home }.map { it.walk }; val d = plan.door.last()
        val want = near.any { it.walking && abs(it.x - d[0]) < 1.1f && it.y - plan.leaf[1] in -1.2f..1.7f }; val was = door
        door = (door + dt / (if (want) 0.7f else -1.1f)).coerceIn(0f, 1f); if (was == 0f && door > 0f) ev.add(Ev.Door(true)); if (was > 0f && door == 0f) ev.add(Ev.Door(false))
    }
    private fun hand(dt: Float, ev: MutableList<Ev>) {
        val a = officers[0]; val b = officers[1]
        when (step) {
            Step.NONE, Step.GONE -> return
            Step.COME -> { if (!a.walk.walking && t > 1.2f) { say(ev, a, "hello"); go(Step.RISE) } }
            Step.RISE -> {
                hisShown = true
                // up from the bench, a step forward, to the rail
                if (t > 1.5f && !him.walking && trail.isEmpty()) { val p = own(-2.45f, sitY * 0.9f); val q = f(hopX, by - side() * 0.70f, DECK); him.walk(Boarding.Place.OWN, listOf(f(p[0], p[1], DECK), q)); trail.add(q) }
                if (t > 2.2f && trail.isNotEmpty() && !him.walking) { trail.clear(); val s = side(); him.step(hopX, f(by - s * 0.70f, DECK), f(by - s * 1.10f, RAIL), f(plan.top - 0.10f, D + 0.01f), f(plan.top - 0.58f, D)); go(Step.OVER) }
            }
            Step.OVER -> if (!him.hopping && !him.walking && t > 1f) { go(Step.WALK); ev.add(Ev.Ashore); say(ev, a, "take"); him.walk(Boarding.Place.OWN, listOf(f(hopX, plan.y, D)) + plan.door) }
            Step.WALK -> { val d = plan.leaf[1]; if (hisShown && him.y < d - 0.35f) { hisShown = false; ev.add(Ev.Handed) }; if (!hisShown && !a.shown && !b.shown || t > 90f) { go(Step.GONE); hisShown = false } }
        }
        // the hands behind the back move the shoulders: they walk slower than one would alone
        him.update(if (step == Step.WALK) dt * 0.86f else dt, Float.NaN, 0f)
        if (hisShown || step == Step.COME) {
            val h = hisAct; him.pose(h, null, tiedR); h.stance = 0.24f; h.lookPitch = 0.34f; h.lookYaw = 0.18f * sin(t * 0.7f); h.bend = max(h.bend, 0.05f); h.reach = 0.7f; h.clip = null; h.clipLegs = 0f; h.clipBack = 0f
            if (step == Step.COME || step == Step.RISE && t < 0.7f) { h.body = Act.Body.SIT; val s = own(-2.95f, sitY); h.x = s[0]; h.y = s[1]; h.z = 0.86f; h.seat = 0.48f; h.yaw = if (flip < 0f) PI.toFloat() else 0f; h.bend = 0.14f; h.hold = -1 }
            Custody.behind(h, tiedL, tiedR, cuffed, null)
            if (step == Step.WALK) trail.add(f(him.x, him.y, him.z, him.yaw))
        }
    }
    /** +1: the pontoon is on this side of the launch (it lies at a lower y) */
    private fun side() = 1f
    private fun send(o: Officer) {
        o.home = true; o.hold = 0f; o.t = 0f
        if (o.n == 0) { val l = ArrayList<FloatArray>(); if (o.walk.y < 0.4f) l.addAll(plan.door.take(plan.door.size - 1).reversed().dropWhile { it[1] < o.walk.y - 0.3f }); l.add(plan.beat[0]); o.walk.walk(Boarding.Place.OWN, l); o.at = 0; o.wait = 9f }
        else { val p = plan.pair[o.n - 1]; val l = ArrayList<FloatArray>(); if (o.walk.y > 0.4f) l.addAll(plan.door.filter { it[1] > -1.5f }) else if (o.walk.y < plan.leaf[1] + 0.6f) l.addAll(plan.door.reversed().drop(1).filter { it[1] < p[1] - 0.2f }); l.add(p); o.walk.walk(Boarding.Place.OWN, l) }
    }
    private fun live(o: Officer, dt: Float, px: Float, py: Float, duty: Boolean, wash: Float) {
        val w = o.walk; val a = o.act; o.t += dt; o.clipT += dt; o.clock += dt; val d = hypot(px - w.x, py - w.y); var fx = Float.NaN; var fy = 0f; var led = false
        if (!o.home) {
            when (step) {
                Step.COME, Step.RISE, Step.OVER -> { fx = if (step == Step.COME) bx else him.x; fy = if (step == Step.COME) by else him.y }
                Step.WALK -> if (trail.isNotEmpty()) {
                    led = true
                    if (!hisShown && (o.n == 0 || hypot(w.x - plan.door.last()[0], w.y - plan.door.last()[1]) < 3.2f)) { val e = plan.door.last(); lead(o, e[0], e[1], e[2], -PI.toFloat() / 2f, dt, 1.25f) }
                    else if (o.n == 0) {
                        // beside them where there is room, behind them where there isn't
                        val i = plan.door.take(plan.narrow + 1).any { hypot(it[0] - him.x, it[1] - him.y) < 1.5f }; o.near += ((if (i) 1f else 0f) - o.near) * min(1f, dt * 1.6f)
                        val c = cos(him.yaw); val s = sin(him.yaw); val bk = 0.10f + 0.52f * o.near; val sd = 0.50f * (1f - o.near) + 0.20f * o.near
                        lead(o, him.x - c * bk - s * sd * SIDE, him.y - s * bk + c * sd * SIDE, him.z, him.yaw, dt, 1.9f)
                    } else {      // a few steps behind, where they walked
                        var l = 0f; var j = trail.size - 1; while (j > 0 && l < 1.75f) { l += hypot(trail[j][0] - trail[j - 1][0], trail[j][1] - trail[j - 1][1]); j-- }
                        if (l >= 1.7f || t < 3f) { val q = trail[j]; if (l >= 1.7f) lead(o, q[0], q[1], q[2], q[3], dt, 1.7f) else { fx = him.x; fy = him.y; led = false } } else { val q = trail[j]; lead(o, q[0], q[1], q[2], q[3], dt, 1.7f) }
                    }
                    if (w.y < plan.leaf[1] - 0.35f) o.shown = false
                }
                Step.GONE, Step.NONE -> { o.inside += dt; if (o.inside > 9f + 5f * o.n) { o.inside = 0f; val e = plan.door.last(); if (!o.shown) w.reset(e[0], e[1], e[2], PI.toFloat() / 2f); o.shown = true; send(o) } }
            }
        } else if (o.n == 0 && !w.walking) {
            // up and down the pontoon, a while at each end
            if (d < 26f && (duty || wash > 0.5f)) { fx = px; fy = py } else { fx = w.x + 0.2f * sin(o.t * 0.11f); fy = w.y + 3f }
            if (o.t > o.wait) { o.t = 0f; o.wait = 9f + 14f * r.nextFloat(); var n = r.nextInt(plan.beat.size); if (n == o.at) n = (n + 1) % plan.beat.size; o.at = n; val p = plan.beat[n]; if (hypot(p[0] - px, p[1] - py) > 1.5f) w.walk(Boarding.Place.OWN, listOf(p)) }
        } else if (o.n > 0 && !w.walking) { val q = officers[3 - o.n]; if (q.home && q.shown && hypot(q.walk.x - w.x, q.walk.y - w.y) < 2.2f) { fx = q.walk.x; fy = q.walk.y } else { fx = w.x; fy = w.y + 3f } }
        if (!led) w.update(dt, fx, fy)
        w.pose(a, null, o.right); a.right = null; a.left = null; a.reach = 0.45f; a.bend = 0f; a.lookPitch = 0.04f
        // ---- what they do with themselves: recorded people (core/Mocap)
        val still = !w.walking && !led; o.k = (o.k + dt / (if (still) 0.6f else -0.35f)).coerceIn(0f, 1f)
        val c = Mocap.clip(o.clip) ?: Mocap.clip("idle")
        val len = if (c == null) 9f else if (c.loop) 7f + 3f * o.n else c.seconds; if (still && o.clipT > len) { o.clipT = 0f; o.clip = next(o) }
        if (c != null && o.k > 0.001f) { a.clip = c; a.clipT = if (c.loop) o.clock else o.clipT; val u = (min(o.clipT, len - o.clipT) / 0.55f).coerceIn(0f, 1f); val e = u * u * (3f - 2f * u); val k = o.k * o.k * (3f - 2f * o.k); a.clipLegs = if (c.name == "idle") k else 0f; a.clipBack = k * e; a.clipHead = 0.35f; a.stand = Mocap.clip("idle"); a.standT = o.clock } else { a.clip = null; a.clipLegs = 0f; a.clipBack = 0f }
        if (o.home && still && o.n == 0) a.lookYaw = 0.55f * sin(o.t * 0.42f) * (if (d < 26f) 0.25f else 1f)
        // ---- a hand to the cap when a colleague comes in
        if (duty && o.home && still && o.n == 0 && d < 15f && !o.saluted) { o.saluted = true; o.salute = 2.3f }; if (d > 60f) o.saluted = false
        if (o.salute > 0f) { o.salute -= dt; if (o.salute > 0.35f) { val s = sin(w.yaw); val q = cos(w.yaw); put(o.right, w.x + q * 0.16f + s * 0.13f, w.y + s * 0.16f - q * 0.13f, w.z + 1.70f, q * 0.25f + s * 0.45f, s * 0.25f - q * 0.45f, 0.86f, -s * 0.75f + q * 0.3f, q * 0.75f + s * 0.3f, 0.2f); a.right = o.right; a.reach = 0.38f; a.clipBack *= 0.35f } }
        // ---- the arm of whoever they bring in
        if (o.n == 0) { val want = !o.home && hisShown && (step == Step.OVER && t > 1.8f || step == Step.WALK); o.hold = (o.hold + dt / (if (want) 0.5f else -0.3f)).coerceIn(0f, 1f); if (o.hold > 0.02f && hypot(w.x - him.x, w.y - him.y) < 1.15f) take(o) }
    }
    /** where they are to be, at a walk that catches up without running */
    private fun lead(o: Officer, x: Float, y: Float, z: Float, yaw: Float, dt: Float, most: Float) {
        val w = o.walk; val dx = x - w.x; val dy = y - w.y; val d = hypot(dx, dy); val v = min(most, d * 5.5f); val k = if (d < 1e-3f) 0f else min(1f, v * dt / d); var e = yaw - w.yaw; val p = PI.toFloat(); while (e > p) e -= 2 * p; while (e < -p) e += 2 * p
        w.put(w.x + dx * k, w.y + dy * k, w.z + (z - w.z) * min(1f, dt * 5f), w.yaw + (e * min(1f, dt * 5f)).coerceIn(-3f * dt, 3f * dt))
    }
    private fun take(o: Officer) {
        val w = o.walk; val a = o.act; val c = cos(him.yaw); val s = sin(him.yaw); val e = if ((w.x - him.x) * -s + (w.y - him.y) * c > 0f) 1f else -1f; val tx = him.x - s * 0.215f * e; val ty = him.y + c * 0.215f * e
        val mc = cos(w.yaw); val ms = sin(w.yaw); val right = -ms * (tx - w.x) + mc * (ty - w.y) < 0f; val g = if (right) o.right else o.left; val q = if (right) -1f else 1f
        put(g, tx, ty, him.z + 1.17f, 0f, 0f, 1f, -ms * q, mc * q, 0f); if (right) a.right = g else a.left = g; a.reach = 0.45f; a.lean = 0.04f; a.lookYaw = if (right) -0.35f else 0.35f; a.clipBack = min(a.clipBack, 0.3f)
    }
    private fun next(o: Officer): String {
        if (!o.home || o.n == 0) return if (o.home && r.nextFloat() < 0.25f) "bored" else "idle"
        // one talks, the other listens
        val q = officers[3 - o.n]; val alone = !q.home || !q.shown; if (alone) return "idle"
        return if (q.clip in TALK) (if (r.nextFloat() < 0.55f) "nod" else "idle") else if (r.nextFloat() < 0.6f) TALK[r.nextInt(TALK.size)] else "idle"
    }

    companion object {
        /** the pontoons' planks, the quay, the launch's deck and its rail (m over the water) */
        const val D = 0.56f; /** seconds the picture stays on them as they walk away */ const val SHOT_S = 7.5f; const val Q = 1.11f; val DECK = Boarding.SOLE; const val RAIL = 0.80f
        /** the ways there: from the deck by the launch up to the door, x y z; where the way is too narrow for two abreast */
        private class Plan(val y: Float, val top: Float, val door: List<FloatArray>, val narrow: Int, val beat: List<FloatArray>, val pair: List<FloatArray>, val leaf: FloatArray)
        private fun plans(site: Station.Site) = if (site.id == "police_hq") Plan(3.05f, 4.4f, listOf(f(1.0f, 3.0f, D), f(1.0f, 2.15f, 0.60f), f(1.0f, -0.62f, 1.10f), f(0.35f, -1.35f, Q), f(0.2f, -2.2f, Q), f(0.2f, -3.3f, Q)), 2,
            listOf(f(5.2f, 3.1f, D), f(-2.6f, 3.0f, D), f(-10.2f, 3.0f, D), f(0.8f, 3.3f, D), f(12.0f, 3.4f, D)), listOf(f(3.4f, -1.45f, Q, 2.75f), f(2.45f, -1.05f, Q, -0.39f)), f(-0.35f, -2.46f, 1.12f, 1.10f, 2.15f))
        else Plan(1.62f, 2.35f, listOf(f(-2.5f, 1.55f, D), f(-2.0f, 1.08f, 0.59f), f(0.45f, 1.05f, 1.09f), f(0.35f, -0.35f, 1.14f), f(0.05f, -1.25f, Q), f(-6.2f, -2.1f, Q), f(-7.0f, -3.4f, Q), f(-7.0f, -4.45f, Q), f(-7.0f, -5.05f, 1.26f), f(-7.0f, -5.65f, 1.40f), f(-7.0f, -7.0f, 1.40f)), 3,
            listOf(f(-3.4f, 1.6f, D), f(-9.9f, 1.75f, D), f(-7.4f, 1.75f, D)), listOf(f(-10.3f, -2.3f, Q, -0.50f), f(-9.4f, -2.8f, Q, 2.64f)), f(-7.83f, -6.45f, 1.42f, 1.64f, 2.42f))
        /** the way in for somebody who came by boat. [y], [z]: the four places of the step ashore (where you stand aboard, the rail, the edge, where you come down), at [x]; [on]: from there to behind the door */
        class In(val x: Float, val y: FloatArray, val z: FloatArray, val on: List<FloatArray>) { val length: Float get() { var l = 0f; var a = floatArrayOf(x, y[3]); for (p in on) { l += hypot(p[0] - a[0], p[1] - a[1]); a = p }; return l } }
        /** where the door is, site frame y */ fun leafY(site: Station.Site) = plans(site).leaf[1]
        /** off a launch in the station's own berth, over the rail nearer to the pontoon */
        fun wayIn(site: Station.Site): In { val p = plans(site); val x = site.launch[0] - 1.95f; val b = site.launch[1]; return In(x, floatArrayOf(b - 0.70f, b - 1.10f, p.top - 0.10f, p.top - 0.58f), floatArrayOf(DECK, RAIL, D + 0.01f, D), listOf(f(x, p.y, D)) + p.door) }
        /** off a towed boat ([len], [beam], its floor and rail over the water) where the seized boats lie: at the headquarters its bow is at the pontoon, at San Marco it lies along the quay */
        fun wayOff(site: Station.Site, at: FloatArray, len: Float, beam: Float, floor: Float, rail: Float): In { val p = plans(site); return if (site.id == "police_hq") In(at[0], floatArrayOf(p.top + 1.35f, p.top + 0.50f, p.top - 0.10f, p.top - 0.58f), floatArrayOf(floor, rail, D + 0.01f, D), listOf(f(at[0], 3.0f, D)) + p.door)
            else In(at[0], floatArrayOf(at[1], at[1] - beam / 2f + 0.12f, -0.12f, -0.62f), floatArrayOf(floor, rail, Q + 0.01f, Q), listOf(f(at[0], -1.3f, Q)) + p.door.drop(4)) }
        /** where a towed boat of that size comes to lie in berth [n] of the seized ones: its bow, or its side, a hand from the edge (site frame) */
        fun seizedAt(site: Station.Site, n: Int, len: Float, beam: Float): FloatArray { val b = site.seized[n]; return if (site.id == "police_hq") f(b[0], plans(site).top + 0.30f + len / 2f, b[2]) else f(b[0], 0.30f + beam / 2f, b[2]) }
        /** the side the escort walks on: +1 their left */
        private const val SIDE = 1f
        private val TALK = listOf("ask", "argue", "shrug", "ask")
        val LINES = mapOf("hello" to listOf("Eccoci, da qui ci pensiamo noi.", "Bel lavoro. Fatelo scendere.", "Vi stavamo aspettando. Avanti.", "Un altro? Oggi non vi fermate più.", "Lo prendo io, voi tornate pure in acqua."),
            "take" to listOf("Piano, attento al bordo.", "Venga con me, senza storie.", "Su, da questa parte.", "Si muova con calma. Così.", "Guardi dove mette i piedi."),
            "salute" to listOf("Ciao, tutto tranquillo?", "Ehi, buon servizio.", "Occhio alla marea, oggi sale.", "Bentornati a casa.", "Il caffè è finito, vi avverto."),
            "start" to listOf("La barca è pronta, serbatoio pieno.", "Buon turno, e state attenti là fuori.", "È tutto a posto. Potete andare."))
        private fun f(vararg v: Float) = v
        private fun grip() = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.030f, Grip.Kind.WRAP, slips = false)
        private fun put(g: Grip, x: Float, y: Float, z: Float, ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float) {
            g.p[0] = x; g.p[1] = y; g.p[2] = z; val n = sqrt(ax * ax + ay * ay + az * az); g.axis[0] = ax / n; g.axis[1] = ay / n; g.axis[2] = az / n; val d = g.axis[0] * bx + g.axis[1] * by + g.axis[2] * bz
            g.back[0] = bx - g.axis[0] * d; g.back[1] = by - g.axis[1] * d; g.back[2] = bz - g.axis[2] * d; val m = sqrt(g.back[0] * g.back[0] + g.back[1] * g.back[1] + g.back[2] * g.back[2]).coerceAtLeast(1e-4f); for (i in 0..2) g.back[i] /= m
        }
    }
}
