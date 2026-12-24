// Who is in a police station and what they do there: officers at their desks who type, telephone, write, drink their coffee, get up and go about; people who
// wait, are called to the desk, say what they came for and leave. Each is a list of steps made up as it goes; they walk the plan's own ways (core/StationRoom),
// open the doors they go through and stop for you. The bodies are core/BodyPose's: recorded sitting, waiting and talking, the hands put on what they use.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

class StationCrew(val plan: StationPlan, seed: Long, /** who is in the cells: the people you brought in (core/CaseBook) */ guests: List<Guest> = emptyList()) {
    class Guest(val id: Int, val name: String, val woman: Boolean, val look: String)
    enum class Role { /** behind the counter, always */ DESK, /** at the second desk, up and about now and then */ CLERK, /** walks round the house */ ROUND, /** came in from the street */ PUBLIC, DISPATCH, HELD, CHIEF, KEEPER }
    enum class Hold { NONE, PHONE, CUP, PEN, PAPER }
    enum class Do { TYPE, READ, PHONE, WRITE, SIP, IDLE, TALK, LISTEN, WAIT, BOARD, POUR, RUB }
    class Person(val role: Role, val n: Int, val woman: Boolean, val age: Int, val seed: Long) {
        /** the ones you know by name */ var name = ""; /** how they looked out there, "": as the seed says */ var look = ""; /** the case they are here for */ var case = 0
        val act = Act(); val walk = floatArrayOf(0f, 0f, 0f); /** in the building at all */ @Volatile var here = true
        /** what is in the right hand */ @Volatile var hold = Hold.NONE; val r = hand(); val l = hand(); /** round a receiver, a cup, a pen, a sheet */ val rh = around(0.020f); val rc = around(0.036f); val rp = pinch(0.006f); val rs = pinch(0.003f); val ls = pinch(0.003f); /** over the keys */ val kr = keys(); val kl = keys(); internal val rnd = Random(seed)
        internal var way: List<FloatArray>? = null; internal var wi = 0; internal var speed = 0f; internal var steps = ArrayDeque<Step>(); internal var t = 0f; internal var clock = rnd.nextFloat() * 20f; internal var blocked = 0f
        /** the seat under them, and how far into it: 0 standing .. */ internal var seat: StationPlan.Spot? = null; /** the place that is theirs */ internal var home: StationPlan.Spot? = null; /** the desk they started at */ var home0: StationPlan.Spot? = null; internal var up = false; internal var k = 0f
        var doing = Do.IDLE; internal var face = Float.NaN; internal var clipK = 0f; internal var clip: Mocap.Clip? = null; internal var clipT = 0f
        /** what they say now, and since when */ @Volatile var says = ""; @Volatile var saidT = 0f; var told = 0
        val sitting get() = seat != null && !up && k > 0.5f; val moving get() = speed > 0.15f; var round = false
        val x get() = walk[0]; val y get() = walk[1]
    }
    internal class Step(val kind: Int, val spot: StationPlan.Spot?, val secs: Float, val what: Do = Do.IDLE, val say: String = "")
    /** what the renderer needs to know that isn't a body: a door, a footfall, somebody speaking */
    class Ev(val kind: String, val x: Float, val y: Float, val who: Person?, val text: String = "")
    val people = ArrayList<Person>(); private val rnd = Random(seed); private var t = 0f; private var nextIn = 6f
    /** whose turn it is at the counter */ var calling = 47; private set
    /** you: they look at you, and don't walk into you */ var px = 0f; var py = 0f; var pin = false
    /** the other players in here (core/StationMates): x, y, r: nobody walks into them, doors open for them, seats they have are theirs */ var others: List<FloatArray> = emptyList(); var theirs: Set<StationPlan.Spot> = emptySet()
    /** 0 night .. 1 day: how many come */ var busy = 1f

    init {
        fun add(role: Role, woman: Boolean, age: Int) = Person(role, people.size, woman, age, seed * 31 + people.size * 977L).also { people.add(it) }
        plan.spot("desk")?.let { s -> add(Role.DESK, plan.id == "hq", if (plan.id == "hq") 34 else 57).place(s) }
        plan.spot("desk2")?.let { s -> add(Role.CLERK, false, 41).place(s) }
        add(Role.ROUND, plan.id != "hq", 30).let { p -> val h = plan.rooms.firstOrNull { it.name == "hall" } ?: plan.rooms[0]; p.walk[0] = h.x0 + 1.5f; p.walk[1] = h.y0 + 1.3f }
        plan.spots.filter { it.kind == "held" }.sortedBy { it.kv["n"] ?: 0f }.zip(guests).forEach { (s, g) -> add(Role.HELD, g.woman, 25 + (g.id * 7) % 35).also { it.name = g.name; it.look = g.look; it.case = g.id }.place(s) }
        plan.spots.filter { it.kind == "work" }.forEachIndexed { i, s -> add(Role.CLERK, i == 0, if (i == 0) 29 else 46).also { it.home = s }.place(s) }
        plan.spot("chief")?.let { s -> add(Role.CHIEF, plan.id == "hq", if (plan.id == "hq") 54 else 61).also { it.name = if (plan.id == "hq") "la comandante Zorzi" else "il commissario Dolfin" }.place(s) }
        plan.spot("keeper")?.let { s -> add(Role.KEEPER, plan.id != "hq", 48).also { it.name = if (plan.id == "hq") "Bruno" else "Teresa"; it.walk[0] = s.x; it.walk[1] = s.y; it.walk[2] = s.a; pose(it, 0f); it.act.stand = null } }
        plan.spots.filter { it.kind == "disp" }.sortedBy { it.kv["n"] ?: 0f }.forEachIndexed { i, s -> val q = (if (plan.id == "hq") ROOM_HQ else ROOM_SL)[i % 4]; add(Role.DISPATCH, q.second, q.third).also { it.name = q.first }.place(s) }
        plan.spots.filter { it.kind == "seat" && open(it) }.let { l -> if (l.isNotEmpty()) for (i in 0 until (if (plan.id == "hq") 2 else 1)) { val s = l[(1 + i * 4 + rnd.nextInt(2)) % l.size]; if (people.none { it.seat === s }) add(Role.PUBLIC, rnd.nextBoolean(), 24 + rnd.nextInt(50)).place(s) } }
    }
    /** where they belong behind bars or a counter, null: anywhere */ fun behind(p: Person): StationPlan.Spot? = when (p.role) { Role.KEEPER -> plan.spot("keeper"); Role.HELD -> p.seat; else -> null }?.let { plan.window(it) }
    private fun Person.place(s: StationPlan.Spot) { if (home0 == null) home0 = s; seat = s; k = 1f; walk[0] = s.x; walk[1] = s.y; walk[2] = s.a; pose(this, 0f); act.stand = null }
    /** where the public may go: the hall by the street, no further */ private fun open(s: StationPlan.Spot) = plan.roomAt(s.x, s.y, 0.5f)?.name == "lobby"
    private fun free(kind: String, me: Person) = plan.spots.filter { s -> s.kind == kind && (me.role != Role.PUBLIC || open(s)) && s !in theirs && people.none { it !== me && it.here && (it.seat === s || it.steps.any { q -> q.spot === s }) } }
    /** beside or in front of a seat: where one stands before sitting down */
    private fun by(s: StationPlan.Spot): FloatArray {
        val c = cos(s.a); val n = sin(s.a); val o = if (s.kind == "seat") listOf(floatArrayOf(0.46f, 0f)) else listOf(floatArrayOf(-0.06f, 0.56f), floatArrayOf(-0.06f, -0.56f), floatArrayOf(-0.62f, 0f))
        for (q in o) { val x = s.x + c * q[0] - n * q[1]; val y = s.y + n * q[0] + c * q[1]; if (plan.clear(x, y, x, y, 0.2f)) return floatArrayOf(x, y) }; return floatArrayOf(s.x + c * 0.46f, s.y + n * 0.46f)
    }
    private fun of(vararg s: String) = s[rnd.nextInt(s.size)]

    // ---------------------------------------------------------------- what comes next
    private fun go(p: Person, s: StationPlan.Spot?) { if (s != null) p.steps.add(Step(GO, s, 0f)) }
    private fun stand(p: Person, secs: Float, what: Do, at: StationPlan.Spot? = null) { p.steps.add(Step(STAND, at, secs, what)) }
    private fun plan(p: Person) {
        val r = p.rnd; val st = p.steps
        when (p.role) {
            Role.DESK, Role.DISPATCH -> st.add(Step(SIT, p.seat, 5f + 9f * r.nextFloat(), when (r.nextInt(10)) { in 0..4 -> Do.TYPE; 5 -> Do.PHONE; 6 -> Do.WRITE; 7 -> Do.SIP; else -> Do.READ }))
            Role.CLERK -> { val d = p.home ?: plan.spot("desk2")!!
                if (p.seat != null && r.nextFloat() < 0.72f) st.add(Step(SIT, p.seat, 7f + 10f * r.nextFloat(), listOf(Do.TYPE, Do.TYPE, Do.PHONE, Do.READ, Do.WRITE)[r.nextInt(5)]))
                else { free("coffee", p).firstOrNull()?.let { go(p, it); stand(p, 4.5f, Do.POUR, it); stand(p, 9f + 6f * r.nextFloat(), Do.SIP) }; if (r.nextBoolean()) free("board", p).firstOrNull()?.let { go(p, it); stand(p, 5f, Do.BOARD, it) }; st.add(Step(SIT, d, 8f, Do.TYPE)) } }
            Role.ROUND -> { val l = listOf("coffee", "board", "water").mapNotNull { free(it, p).firstOrNull() }; val h = plan.rooms.firstOrNull { it.name == "hall" }
                if (h != null && (l.isEmpty() || r.nextFloat() < 0.55f)) { var wx = h.cx; var wy = h.cy; for (q in 0 until 24) { val x = h.x0 + 0.7f + (h.x1 - h.x0 - 1.4f) * r.nextFloat(); val y = h.y0 + 0.6f + (h.y1 - h.y0 - 1.2f) * r.nextFloat(); if (plan.clear(x, y, x, y, 0.42f) && plan.way(p.x, p.y, x, y) != null) { wx = x; wy = y; break } }; val s = StationPlan.Spot("walk", wx, wy, 0f, 360f * r.nextFloat() - 180f, emptyMap()); go(p, s); stand(p, 4f + 5f * r.nextFloat(), if (r.nextBoolean()) Do.READ else Do.IDLE, s) }
                else { val s = l[r.nextInt(l.size)]; go(p, s); if (s.kind == "coffee") { stand(p, 4.5f, Do.POUR, s); stand(p, 10f, Do.SIP) } else stand(p, 5f + 4f * r.nextFloat(), if (s.kind == "board") Do.BOARD else Do.IDLE, s) } }
            Role.PUBLIC -> publicNext(p)
            Role.HELD -> st.add(Step(if (p.seat != null) SIT else STAND, p.seat, 8f, Do.WAIT)); Role.CHIEF -> st.add(Step(SIT, p.seat, 8f + 8f * r.nextFloat(), listOf(Do.READ, Do.WRITE, Do.PHONE, Do.TYPE)[r.nextInt(4)])); Role.KEEPER -> st.add(Step(STAND, plan.spot("keeper"), 7f + 6f * r.nextFloat(), if (r.nextInt(3) == 0) Do.READ else Do.IDLE))
        }
    }
    private fun publicNext(p: Person) {
        val ask = plan.spot("ask")!!; val door = plan.doors.filter { it.main }; val dx = door.map { it.mx }.average().toFloat(); val dy = door.map { it.my }.average().toFloat(); val out = StationPlan.Spot("out", dx - 0.75f, dy, 0f, 180f, emptyMap())
        if (p.told == 0) {
            val taken = people.any { it !== p && it.here && it.role == Role.PUBLIC && (it.steps.any { s -> s.spot === ask } || it.told == 2) }
            if (!taken && p.rnd.nextFloat() < 0.6f) { p.told = 2; calling = (calling + 1) % 100; go(p, ask); val c = CASES[p.rnd.nextInt(CASES.size)]; val d = people.firstOrNull { it.role == Role.DESK }
                for ((i, s) in c.withIndex()) { p.steps.add(Step(SAY, ask, 1.4f + s.length * 0.062f, if (i % 2 == 0) Do.TALK else Do.LISTEN, s)) }; if (d != null) d.steps.clear(); go(p, out); p.steps.add(Step(LEAVE, null, 0f)) }
            else if (p.seat != null) p.steps.add(Step(SIT, p.seat, 6f + 8f * p.rnd.nextFloat(), if (p.rnd.nextInt(3) == 0) Do.READ else Do.WAIT))
            else { val s = free("seat", p); if (s.isEmpty()) stand(p, 5f, Do.IDLE) else p.steps.add(Step(SIT, s[p.rnd.nextInt(s.size)], 9f + 9f * p.rnd.nextFloat(), Do.WAIT)) }
        } else { go(p, out); p.steps.add(Step(LEAVE, null, 0f)) }
    }
    private fun enter() {
        val g = people.firstOrNull { it.role == Role.PUBLIC && !it.here } ?: return; val door = plan.doors.filter { it.main }; g.here = true; g.told = 0; g.seat = null; g.k = 0f; g.steps.clear(); g.way = null; g.speed = 0f
        g.walk[0] = door.map { it.mx }.average().toFloat() - 0.7f; g.walk[1] = door.map { it.my }.average().toFloat(); g.walk[2] = 0f; plan.spot("ticket")?.let { go(g, it); stand(g, 2f, Do.BOARD, it) }
    }

    // ---------------------------------------------------------------- every frame
    fun update(dt: Float, ev: MutableList<Ev>) {
        t += dt; nextIn -= dt; if (nextIn <= 0f) { nextIn = (14f + 30f * rnd.nextFloat()) / max(0.12f, busy); if (rnd.nextFloat() < busy + 0.1f) enter() }
        for (p in people) if (p.here) { step(p, dt, ev); pose(p, dt) }
        doors(ev)
    }
    private fun doors(ev: MutableList<Ev>) {
        for (d in plan.doors) { if (d.locked) { d.want = false; continue }
            var near = false; for (q in people) if (q.here && q.way != null) { val o = d.out(q.x, q.y); val w = d.along(q.x, q.y); if (abs(o) < 1.25f && abs(w) < d.w * 0.5f + 0.6f && through(q, d)) { near = true; if (!d.want && d.open < 0.05f) d.side = if (o > 0f) -1f else 1f } else if (d.open > 0.1f && abs(o) < 0.9f && abs(w) < d.w) near = true }
            if (pin) { val o = d.out(px, py); val w = d.along(px, py); if (d.open > 0.05f && abs(o) < 1.05f && abs(w) < d.w * 0.5f + 0.35f) near = true }
            for (m in others) { val o = d.out(m[0], m[1]); val w = d.along(m[0], m[1]); if (abs(o) < 0.95f && abs(w) < d.w * 0.5f + 0.3f) { if (!d.want && d.open < 0.05f) d.side = if (o > 0f) -1f else 1f; near = true } }
            if (d.main && d.open < 0.05f) d.side = 1f
            if (near && !d.want) ev.add(Ev("open", d.mx, d.my, null)); if (!near && d.want && d.open > 0.5f) ev.add(Ev("shut", d.mx, d.my, null)); d.want = near }
    }
    /** somebody is put on another seat, out of your sight */
    fun put(p: Person, s: StationPlan.Spot) { p.steps.clear(); p.way = null; p.up = false; p.hold = Hold.NONE; p.place(s) }
    /** whoever sits or stands there talks to you for [secs] */
    fun talk(p: Person, secs: Float) { p.steps.clear(); p.steps.add(if (p.seat != null) Step(SIT, p.seat, secs, Do.TALK) else Step(STAND, null, secs, Do.TALK)); p.t = 0f }
    /** a dispatcher turns to the microphone for [secs] */
    fun air(p: Person, secs: Float) { if (p.seat == null || p.up) return; p.steps.clear(); p.steps.add(Step(SIT, p.seat, secs, Do.TALK)); p.t = 0f }
    val room get() = people.filter { it.role == Role.DISPATCH }
    /** you put your hand to a door */
    fun open(d: StationPlan.Door, ev: MutableList<Ev>) { if (d.locked) { ev.add(Ev("locked", d.mx, d.my, null)); return }; if (!d.want) { if (d.open < 0.05f) d.side = if (d.main) 1f else if (d.out(px, py) > 0f) -1f else 1f; d.want = true; d.open = max(d.open, 0.06f); ev.add(Ev("open", d.mx, d.my, null)) } }
    /** somebody's way leads through this door */
    private fun through(q: Person, d: StationPlan.Door): Boolean { val w = q.way ?: return false; var ax = q.x; var ay = q.y; for (i in q.wi until w.size) { val b = w[i]; val u = d.out(ax, ay); val v = d.out(b[0], b[1]); if (u * v < 0f) { val k = u / (u - v); if (abs(d.along(ax + (b[0] - ax) * k, ay + (b[1] - ay) * k)) < d.w * 0.5f + 0.1f) return true }; ax = b[0]; ay = b[1] }; return false }
    private fun turn(p: Person, to: Float, dt: Float, v: Float): Boolean { val d = wrap(to - p.walk[2]); p.walk[2] = wrap(p.walk[2] + (d * (1f - exp(-dt * 6f))).coerceIn(-v * dt, v * dt)); return abs(d) < 0.12f }
    private fun step(p: Person, dt: Float, ev: MutableList<Ev>) {
        if (p.steps.isEmpty()) { plan(p); p.t = 0f; if (p.steps.isEmpty()) return }
        p.t += dt; p.clock += dt; p.saidT += dt; if (p.says.isNotEmpty() && p.saidT > 1.4f + p.says.length * 0.062f) p.says = ""
        val s = p.steps.first(); fun done() { p.steps.removeFirst(); p.t = 0f }
        // out of a seat first, whatever comes next that isn't sitting in it
        if (p.seat != null && !(s.kind == SIT && s.spot === p.seat)) { p.up = true; p.hold = Hold.NONE; p.k -= dt / RISE; val q = by(p.seat!!); val e = sm((1f - p.k - 0.22f) / 0.70f); val a = p.seat!!; p.walk[0] = a.x + (q[0] - a.x) * e; p.walk[1] = a.y + (q[1] - a.y) * e; if (p.k <= 0f) { p.seat = null; p.up = false; p.k = 0f; p.t = 0f }; return }
        when (s.kind) {
            GO -> { if (walk(p, s.spot!!.x, s.spot.y, dt, ev) && turn(p, s.spot.a, dt, 3.2f)) done() }
            SIT -> { val q = s.spot!!
                if (p.seat == null) { val b = by(q); if (!walk(p, b[0], b[1], dt, ev)) return; if (!turn(p, q.a, dt, 3.4f)) return; p.seat = q; p.k = 0f; p.t = 0f }
                if (p.k < 1f) { p.k = min(1f, p.k + dt / SITS); val b = by(q); val e = sm((p.k - 0.05f) / 0.55f); p.walk[0] = b[0] + (q.x - b[0]) * e; p.walk[1] = b[1] + (q.y - b[1]) * e; p.walk[2] = q.a; p.t = 0f; return }
                p.doing = s.what; p.hold = when (s.what) { Do.PHONE -> if (p.t in 0.5f..s.secs - 0.6f) Hold.PHONE else Hold.NONE; Do.SIP -> if (p.t > 0.5f && p.t < s.secs - 0.5f) Hold.CUP else Hold.NONE; Do.WRITE -> Hold.PEN; Do.READ -> if (p.role == Role.PUBLIC) Hold.PAPER else Hold.NONE; else -> Hold.NONE }
                if (p.t > s.secs) done() }
            STAND -> { p.speed = 0f; p.doing = s.what; s.spot?.let { turn(p, it.a, dt, 2.4f) }; p.hold = when (s.what) { Do.SIP -> Hold.CUP; Do.READ -> Hold.PAPER; Do.POUR -> if (p.t > s.secs - 0.9f) Hold.CUP else Hold.NONE; else -> Hold.NONE }; if (p.t > s.secs) { if (p.steps.size < 2 || p.steps[1].what != Do.SIP) p.hold = Hold.NONE; done() } }
            SAY -> { p.speed = 0f; p.doing = s.what; val d = people.firstOrNull { it.role == Role.DESK }; if (p.t <= dt * 1.5f) { val who = if (s.what == Do.TALK) p else d; if (who != null) { who.says = s.say; who.saidT = 0f; ev.add(Ev("say", who.x, who.y, who, s.say)) }; d?.let { it.steps.clear(); it.steps.add(Step(SIT, it.seat, s.secs + 0.6f, if (s.what == Do.TALK) Do.LISTEN else Do.TALK)); it.t = 0f } }; if (p.t > s.secs + 0.5f) done() }
            LEAVE -> { p.here = false; p.steps.clear(); p.way = null }
        }
    }
    /** along the plan's way to a place; true: there */
    private fun walk(p: Person, x: Float, y: Float, dt: Float, ev: MutableList<Ev>): Boolean {
        val d0 = hypot(x - p.x, y - p.y); if (d0 < 0.03f || p.way == null && d0 < 0.06f) { p.way = null; p.speed = 0f; return true }
        if (p.way == null) { p.way = if (x < 0f || p.x < 0f) street(p, x, y) else plan.way(p.x, p.y, x, y, people.filter { it !== p && it.here && it.seat != null }.map { floatArrayOf(it.x, it.y, 0.26f) }) ?: plan.way(p.x, p.y, x, y) ?: listOf(floatArrayOf(x, y)); p.wi = 0; p.blocked = 0f; p.round = false }
        val w = p.way!!; val b = w[p.wi]; val dx = b[0] - p.x; val dy = b[1] - p.y; val d = hypot(dx, dy); val last = p.wi == w.size - 1
        // round whoever stands in the way: slower, stop, and after a while past them
        var ahead = 9f; val c = cos(p.walk[2]); val n = sin(p.walk[2]); fun look(qx: Float, qy: Float) { val u = (qx - p.x) * c + (qy - p.y) * n; val v = abs(-(qx - p.x) * n + (qy - p.y) * c); if (u > 0f && v < 0.42f) ahead = min(ahead, u) }
        for (o in people) if (o !== p && o.here && !o.sitting) look(o.x, o.y); if (pin) look(px, py); for (o in others) look(o[0], o[1])
        for (q in plan.doors) if (!q.locked && q.open < 0.75f && through(p, q)) { val o = abs(q.out(p.x, p.y)); if (o < 1.6f && abs(q.along(p.x, p.y)) < 1f) ahead = min(ahead, o + 0.02f) }
        // somebody who stays there: another way, round them, once
        if (p.blocked > 1.1f && !p.round && x >= 0f && p.x >= 0f) { p.round = true; plan.way(p.x, p.y, x, y, people.filter { it !== p && it.here && !it.moving }.map { floatArrayOf(it.x, it.y, 0.26f) } + others.map { floatArrayOf(it[0], it[1], 0.26f) } + (if (pin) listOf(floatArrayOf(px, py, 0.26f)) else emptyList()))?.let { p.way = it; p.wi = 0; p.blocked = 0f; return false } }
        if (ahead < 0.62f) p.blocked += dt else p.blocked = max(0f, p.blocked - dt); val stop = ahead < 0.62f && p.blocked < 3.5f
        val want = if (stop) 0f else min(WALK, if (last) 0.25f + d * 1.9f else WALK) * (if (ahead < 1.1f) 0.6f else 1f); val aim = atan2(dy, dx); val off = abs(wrap(aim - p.walk[2])); turn(p, aim, dt, 3.6f)
        val go = want * (1f - sm((off - 0.35f) / 0.9f)); p.speed += (go - p.speed).coerceIn(-3.5f * dt, 2.2f * dt); val m = min(d, p.speed * dt); if (d > 1e-4f) { p.walk[0] += dx / d * m; p.walk[1] += dy / d * m }
        if (d - m < (if (last) 0.02f else 0.10f)) { if (last) { p.way = null; p.speed = 0f; return true }; p.wi++ }
        return false
    }
    /** in from the street or out to it: through the middle of the entrance */
    private fun street(p: Person, x: Float, y: Float): List<FloatArray> { val d = plan.doors.filter { it.main }; val my = d.map { it.my }.average().toFloat(); val o = ArrayList<FloatArray>(); val inn = 0.7f
        if (x < 0f) { plan.way(p.x, p.y, inn, my)?.let { o.addAll(it) }; o.add(floatArrayOf(x, y)) } else { o.add(floatArrayOf(inn, my)); plan.way(inn, my, x, y)?.let { o.addAll(it) } }; return o }

    // ---------------------------------------------------------------- the bodies
    private fun pose(p: Person, dt: Float) {
        val a = p.act; val s = p.seat; a.left = null; a.right = null; a.reach = 0.42f; a.lean = 0f; a.side = 0f; a.twist = 0f; a.stride = 0f; a.stance = 0.24f; a.yaw = p.walk[2]; a.lookYaw = 0f; a.lookPitch = 0.05f; a.bend = 0.02f; a.balance = 0f; a.hold = -1; a.clipHead = 0.5f
        val sat = s != null && (if (p.up) p.k > 0.78f else p.k > 0.12f); var name = "idle"; val c = cos(p.walk[2]); val n = sin(p.walk[2]); val q = p.clock; val still = !p.moving
        if (sat) {
            a.body = Act.Body.SIT; a.x = s!!.x; a.y = s.y; a.z = s.z; a.seat = s.z - plan.floor(s.x + 0.3f * cos(s.a), s.y + 0.3f * sin(s.a)); a.yaw = s.a; name = if (p.role == Role.PUBLIC) "sitwait" else "sit"; val work = p.role != Role.PUBLIC && p.role != Role.HELD
            a.bend = if (p.up) 0.10f + 1.5f * (1f - p.k) else if (work) 0.09f else 0.05f; val e = if (p.k >= 1f && !p.up) 1f else 0f
            if (e > 0f && work) work(p, c, n, q)
            else if (e > 0f && p.doing == Do.READ) { sheet(p, c, n, 0.40f, 0.40f); a.lookPitch = 0.55f }
        } else {
            a.body = Act.Body.STAND; a.x = p.x; a.y = p.y; a.z = plan.floor(p.x, p.y); if (p.up) a.bend = 0.35f * p.k
            if (still && s == null) when (p.doing) {
                Do.SIP -> { cup(p, c, n, q); name = "idle" }
                Do.POUR -> { val k = sm(p.t / 0.6f) * (1f - sm((p.t - 3.4f) / 0.5f)); put(p.r, a, c, n, 0.50f, 0.02f, if (p.t < 2f) 1.13f else 0.62f, -c * 0.2f, -n * 0.2f, 0.97f, c, n); if (k > 0.1f) a.right = p.r; a.lookPitch = 0.35f; a.bend = if (p.t > 2f && p.t < 4f) 0.10f else 0.05f; if (p.t >= 3.5f) cup(p, c, n, 0f) }
                Do.READ -> { sheet(p, c, n, 0.36f, 1.14f); a.lookPitch = 0.50f; a.lookYaw = 0.08f * sin(q * 1.1f) }
                Do.BOARD -> { a.lookPitch = -0.02f + 0.10f * sin(q * 0.5f); a.lookYaw = 0.30f * sin(q * 0.37f); if (p.t > 1.6f && p.t < 3.4f) { put(p.r, a, c, n, 0.46f, -0.10f, 1.42f, -c, -n, 0f, 0f, 0f, 1f); a.right = p.r }; name = "idle" }
                Do.TALK -> name = if ((p.seed % 2) == 0L) "ask" else "argue"; Do.LISTEN -> name = "nod"; else -> name = if (p.role == Role.PUBLIC) "bored" else "idle" }
        }
        // eyes: on you when you come near, on the counter's other side while somebody talks there
        val f = if (p.doing == Do.LISTEN || p.doing == Do.TALK) people.firstOrNull { it.here && it !== p && (it.role == Role.PUBLIC) != (p.role == Role.PUBLIC) && it.told == 2 || p.role == Role.PUBLIC && it.role == Role.DESK } else null
        var tx = Float.NaN; var ty = 0f; if (f != null) { tx = f.x; ty = f.y } else if (pin && still && hypot(px - p.x, py - p.y) < 2.6f && p.doing != Do.TYPE && p.doing != Do.READ && p.doing != Do.WRITE && (q % 9f) < 5f) { tx = px; ty = py }
        if (!tx.isNaN()) { val v = wrap(atan2(ty - a.y, tx - a.x) - a.yaw); if (abs(v) < 1.35f) { a.lookYaw = v * 0.85f; a.lookPitch = 0.02f; a.twist += v * 0.15f } }
        // the recording under it all
        val m = if (still || sat) Mocap.clip(name) ?: Mocap.clip(if (sat) "sit" else "idle") else null
        if (m !== p.clip && m != null) { p.clip = m; p.clipT = 0f }; p.clipT += dt; p.clipK += ((if (m != null && (sat && p.k >= 1f && !p.up || !sat && s == null)) 1f else 0f) - p.clipK) * (1f - exp(-dt * 4.5f))
        val cl = p.clip; if (cl != null && p.clipK > 0.004f && (sat == (cl.name == "sit" || cl.name == "sitwait"))) { val len = cl.seconds; a.clip = cl; a.clipT = if (cl.loop) p.clock else p.clipT % len; val ends = if (cl.loop) 1f else sm(min(a.clipT, len - a.clipT) / 0.45f); a.clipBack = p.clipK * ends * (if (sat && p.role != Role.PUBLIC) 0.35f else 0.9f); a.clipLegs = if (sat) p.clipK * 0.9f else p.clipK
            a.stand = if (!sat && !cl.loop) Mocap.clip("idle") else null; a.standT = p.clock } else { a.clip = null; a.clipLegs = 0f; a.clipBack = 0f; a.stand = null }
    }
    /** at a desk: the top 0.74 high, its near edge 0.42 in front of the seat's middle */
    private fun work(p: Person, c: Float, n: Float, q: Float) {
        val a = p.act; val top = 0.74f + (a.z - a.seat) - a.z; val d = p.doing
// the fingers bent over the keys: the hand as round a ball of 6 cm lying on them
        fun type(g: Grip, s: Float, ph: Float) { val b = sin(q * 11f + ph) * sin(q * 2.3f + ph); put(g, a, c, n, 0.625f + 0.010f * sin(q * 1.7f + ph), s * 0.085f + 0.018f * sin(q * 1.3f + ph * 2f), top + 0.040f + 0.006f * max(0f, b), c * 0.10f, n * 0.10f, 0.99f, n * s + c * 0.18f, -c * s + n * 0.18f) }
        when (d) {
            Do.TYPE -> { type(p.kl, 1f, 0f); type(p.kr, -1f, 2.1f); a.left = p.kl; a.right = p.kr; a.bend = 0.12f; a.lookPitch = if (q % 7f < 1.4f) 0.45f else 0.12f }
            Do.WRITE -> { put(p.rp, a, c, n, 0.565f + 0.010f * sin(q * 7f), -0.21f + 0.03f * sin(q * 0.9f) + 0.008f * sin(q * 9f), top + 0.052f, 0.62f * n - 0.25f * c, -0.62f * c - 0.25f * n, 0.74f, c * 0.8f, n * 0.8f, -0.35f); put(p.l, a, c, n, 0.54f, 0.10f, top + 0.032f, 0f, 0f, 1f, c, n); a.right = p.rp; a.left = p.l; a.bend = 0.24f; a.lookPitch = 0.62f; a.lookYaw = -0.32f }
            Do.PHONE -> { put(p.l, a, c, n, 0.54f, 0.12f, top + 0.032f, 0f, 0f, 1f, c, n); a.left = p.l; if (p.hold == Hold.PHONE) ear(p, c, n) else { put(p.r, a, c, n, 0.60f, 0.30f, top + 0.09f, 0f, 0f, 1f, c, n); a.right = p.r }; a.lookPitch = 0.08f + 0.05f * sin(q * 0.8f); a.lookYaw = 0.22f * sin(q * 0.31f) }
            Do.SIP -> { put(p.l, a, c, n, 0.54f, 0.10f, top + 0.032f, 0f, 0f, 1f, c, n); a.left = p.l; if (p.hold == Hold.CUP) cup(p, c, n, q) else { put(p.r, a, c, n, 0.56f, -0.24f, top + 0.06f, n, -c, 0f, 0f, 0f, 1f); a.right = p.r } }
            Do.TALK, Do.LISTEN -> { put(p.l, a, c, n, 0.52f, 0.11f, top + 0.032f, 0f, 0f, 1f, c, n); a.left = p.l; val w = if (d == Do.TALK) 1f else 0f; put(p.r, a, c, n, 0.52f + 0.05f * w * sin(q * 2.1f), -0.14f, top + 0.032f + w * (0.09f + 0.05f * sin(q * 2.7f)), n * 0.5f * w, -c * 0.5f * w, 1f - 0.4f * w, c, n); a.right = p.r; a.lookPitch = -0.16f }
            else -> { put(p.l, a, c, n, 0.52f, 0.11f, top + 0.032f, 0f, 0f, 1f, c, n); put(p.r, a, c, n, 0.60f, -0.30f, top + 0.045f, 0f, 0f, 1f, c, n); a.left = p.l; a.right = p.r; a.lookPitch = 0.10f; a.lookYaw = 0.10f * sin(q * 0.6f) }
        }
    }
    /** a sheet between both hands, before the chest, its top further off than its foot: the thumbs in front of its edges, the fingers behind */
    private fun sheet(p: Person, c: Float, n: Float, f: Float, u: Float) { val a = p.act; for (k in 0..1) { val s = if (k == 0) 1f else -1f
        // out to the side and away from the reader
        put(if (k == 0) p.ls else p.rs, a, c, n, f, s * 0.104f, u, -n * s * 0.80f + c * 0.50f, c * s * 0.80f + n * 0.50f, -0.30f, c * 0.55f, n * 0.55f, 0.83f) }; a.left = p.ls; a.right = p.rs }
    /** the receiver on the right ear, wherever this person's ear is; the elbow down in front */
    private fun ear(p: Person, c: Float, n: Float) { val a = p.act; val g = p.rh; val sit = a.body == Act.Body.SIT; put(g, a, c, n, 0.30f, -0.20f, if (sit) 0.55f else 1.35f, n, -c, 0f, 0f, 0f, 1f)
        g.face = 1f; g.faceAt = Grip.Face.EAR; g.facePt[0] = -0.030f; g.facePt[1] = -0.046f; g.facePt[2] = -0.052f; g.faceAxis[0] = 0.10f; g.faceAxis[1] = 0.52f; g.faceAxis[2] = 0.85f; g.faceBack[0] = -0.94f; g.faceBack[1] = -0.30f; g.faceBack[2] = 0.05f; a.right = g; a.side = -0.02f }
    /** a cup in the right hand: at the chest, now and then to the lips */
    private fun cup(p: Person, c: Float, n: Float, q: Float) { val a = p.act; val g = p.rc; val sit = a.body == Act.Body.SIT; val u = q % 6.5f; val k = sm((u - 3.2f) / 1.0f) * (1f - sm((u - 5.2f) / 1.0f)); val tip = sm((u - 4.0f) / 0.5f) * (1f - sm((u - 5.0f) / 0.4f))
        put(g, a, c, n, if (sit) 0.44f else 0.36f, -0.16f, if (sit) 0.40f else 1.12f, n * 0.96f, -c * 0.96f, 0f, 0f, 0f, 1f)
        g.face = k; g.faceAt = Grip.Face.MOUTH; g.facePt[0] = 0f; g.facePt[1] = -0.046f - 0.012f * tip; g.facePt[2] = -0.034f + 0.022f * tip; g.faceAxis[0] = 0f; g.faceAxis[1] = 0.12f + 0.50f * tip; g.faceAxis[2] = 1f - 0.16f * tip; g.faceBack[0] = -0.86f; g.faceBack[1] = -0.50f; g.faceBack[2] = 0f; a.right = g; a.lookPitch = 0.10f - 0.16f * tip }
    private fun put(g: Grip, a: Act, c: Float, n: Float, f: Float, s: Float, u: Float, bx: Float, by: Float, bz: Float, ax: Float, ay: Float, az: Float = 0f) { g.p[0] = a.x + c * f - n * s; g.p[1] = a.y + n * f + c * s; g.p[2] = a.z + u; nrm(g.back, bx, by, bz); val d = ax * g.back[0] + ay * g.back[1] + az * g.back[2]; nrm(g.axis, ax - d * g.back[0], ay - d * g.back[1], az - d * g.back[2]) }
    private fun nrm(o: FloatArray, x: Float, y: Float, z: Float) { val l = 1f / max(1e-5f, sqrt(x * x + y * y + z * z)); o[0] = x * l; o[1] = y * l; o[2] = z * l }
    private fun sm(v: Float): Float { val k = v.coerceIn(0f, 1f); return k * k * (3f - 2f * k) }
    /** whoever stands about, for your own feet */
    fun bodies(): List<FloatArray> = people.filter { it.here && it.seat == null }.map { floatArrayOf(it.x, it.y, 0.24f) } + others
    companion object {
        private const val GO = 0; private const val SIT = 1; private const val STAND = 2; private const val SAY = 3; private const val LEAVE = 4; const val WALK = 1.15f; const val RISE = 1.5f; const val SITS = 1.5f
        private fun keys() = Grip(FloatArray(3), floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, 0f, 1f), 0.030f, Grip.Kind.WRAP, slips = false)
        private fun around(r: Float) = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), r, Grip.Kind.WRAP, slips = false)
        private fun pinch(r: Float) = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), r, Grip.Kind.PINCH, slips = false)
        private fun hand() = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), 0.012f, Grip.Kind.FLAT, slips = false)
        private fun wrap(a: Float): Float { var v = a; val p = PI.toFloat(); while (v > p) v -= 2 * p; while (v < -p) v += 2 * p; return v }
        /** what people come for: they, the desk, they ... */
        /** who answers the radio: the headquarters' four are the voices of the shifts (core/PoliceDesk, in its order) */
        val ROOM_HQ = listOf(Triple("Marta", true, 44), Triple("Giulia", true, 29), Triple("Sandro", false, 56), Triple("Nicola", false, 37)); val ROOM_SL = listOf(Triple("Elena", true, 33), Triple("Luca", false, 39), Triple("Elena", true, 33), Triple("Luca", false, 39))
        val CASES = listOf(
            listOf("Buongiorno. Mi hanno portato via la barca.", "Buongiorno. Che barca era?", "Un topetto blu, con il motore nuovo.", "Lasci la targa, avvisiamo subito le pattuglie."),
            listOf("Ho trovato un portafoglio sul vaporetto.", "Molto gentile. Lo registriamo e cerchiamo il proprietario."),
            listOf("Vorrei pagare una multa.", "Eccesso di velocità in canale?", "Eh... sette chilometri di troppo.", "Sportello due. E la prossima volta piano."),
            listOf("Il mio vicino ormeggia davanti alla mia porta d'acqua.", "Mi dica la fondamenta, mandiamo qualcuno a vedere."),
            listOf("Cercate ancora quel gatto rosso?", "Mosè? Sì. L'ha visto?", "Dormiva sulla mia barca. Come se fosse sua."),
            listOf("Devo ritirare un permesso per i lavori sul rio.", "Un documento, per favore. È già firmato."))
    }
}
