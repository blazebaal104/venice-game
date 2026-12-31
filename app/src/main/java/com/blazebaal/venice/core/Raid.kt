// A robbery the police go after together: the boats, the people in them, what each of them is like, the shots, giving up, the arrest and
// the boats that help. ONE phone runs it (update); everybody else follows what it says (write, follow), and can go on from there when
// that phone is gone. It knows nothing of the network (jobs/RaidRun) or of how it looks (render/RaidScene). The render thread's.
package com.blazebaal.venice.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Random
import kotlin.math.*

class Raid(val world: WorldMap, val id: Int, val seed: Int, /** the quay they rob */ val x0: Float, val y0: Float) {
    /** their bow: along the quay, towards the open side */ val h0 = bow(world, x0, y0)
    /** what they are like; it is in everything they do */
    enum class Nature { SURRENDER, PANIC, FIGHT, FLEE, BLUFF, DUMP, SPLIT, CHANGE, HIDE }
    /** what somebody is doing: the scene plays the recording that goes with it, from its beginning when it changes */
    enum class Does { WHEEL, WAIT, AIM, COVER, RELOAD, HURT, THROW, HANDS, CUFFED, DOWN, GONE, /** an officer has him: core/Arrest, from the gun on him to the bench */ TAKEN, /** over to another boat: core/Hop */ HOP }
    enum class Stage { LOADING, CHASE, SHOOTOUT, STOPPED, CUSTODY, TOW, CLOSED }

    class Man(val n: Int, val seed: Int, var craft: Int, var wheel: Boolean, val nature: Nature) {
        var does = if (wheel) Does.WHEEL else Does.WAIT; internal set; /** seconds he has been at it */ var t = 0f; internal set
        var health = 1f; internal set; /** whose he is, once cuffed */ var by = 0; internal set
        /** where he aims (world), and how long since his last shot */ var yaw = 0f; internal set; var shot = 9f; internal set
        /** TAKEN, HOP: +1 the other boat is on their left; her bow points against theirs; how he goes over (Hop); a colleague of [by] does it, not himself; his place on the bench */ var side = 1f; internal set; var against = false; internal set; var how = 0; internal set; var mate = false; internal set; var bench = 0; internal set; /** HOP: which boat to */ var to = 0; internal set; internal var apart = 0f; internal var again = 0f
        /** how long what is happening to him takes */ val course get() = if (does == Does.HOP) Hop(how).length else Arrest(seed).length
        /** the players' bench is full: a patrol with room is to come alongside and take him, at once (s since it was asked for, -1: no) */ var passT = -1f; internal set
        /** where he was last hit: 0 the chest, 1 the head, 2 the left arm, 3 the right, 4 a leg; from which side (+1 his left); and how long ago */ var wound = 0; internal set; var from = 0f; internal set; var hitT = 9f; internal set
        /** whose face and clothes (core/Look); "": somebody's, from [seed] */ var look = ""; internal set
        internal var next = 2f; internal var left = 0; internal var rounds = 12; internal var nerve = 1f; internal var bluffed = false; internal var dumped = 0
        val out get() = does == Does.CUFFED || does == Does.DOWN || does == Does.GONE
        /** can still do harm or run */ val free get() = !out && does != Does.HANDS && does != Does.TAKEN
        internal fun go(d: Does) { if (does != d) { does = d; t = 0f } }
    }
    class Craft(val n: Int, val model: String, val police: Boolean, x: Float, y: Float, h: Float, world: WorldMap) {
        val boat = Boat(x, y, h); val pilot = Pilot(world)
        var motor = 1f; internal set; var dark = false; internal set; /** cases still aboard */ var loot = 0; internal set
        /** seconds since its engine went, -1: it runs */ var burst = -1f; internal set; /** left alone, nobody aboard */ var empty = false; internal set
        /** a way it wants found (from x, y to x, y), off the thread; [route] brings it */ @Volatile var want: FloatArray? = null; internal var planT = 0f
        /** its paint and what is bolted on (BoatMods.encode); "": as built */ var fit = ""; internal set
        /** where a patrol lies in the ring */ internal var slot: FloatArray? = null; var set = false; internal set; internal var shotT = 2f; var aim = 0f; internal set; var shot = 9f; internal set
        /** it closes the canal here, lying across it (x, y, heading), until they are stopped */ internal var block: FloatArray? = null
        /** the water ambulance, for one of them who was shot: it is no patrol, though it is driven like one. [burst]: how long it has been alongside him, -1 not yet */ var medic = false; internal set; internal var leaves = -1f; internal var toHosp = false
        /** a patrol that has no room to get out of a player's way */ var jammed = false; internal set
        /** nobody's yet: a second boat they left ready, tied up where the flight goes */ var spare = false; internal set
        internal var lost = 0f; internal var stillT = 0f; internal var hideT = 0f; internal var goal = 24f
        /** what the last word from the boss said: x, y, heading, surge, turn; and how old it is */ internal val told = FloatArray(6); internal var age = -1f
        val spec = BoatModels.ALL.firstOrNull { it.id == model } ?: BoatModels.STARTER
        /** their gunwale over the water, from the hull once it is there */ @Volatile var rail = 0.66f
        internal var tie: FloatArray? = null; internal var hopT = 0f
        val len get() = if (medic) 9.8f else if (police) 8.2f else spec.lengthM; val beam get() = if (medic) 2.6f else if (police) 2.5f else spec.beamM
        fun route(r: FloatArray?) { want = null; if (r != null && r.size >= 4) pilot.follow(r) }
        val stopped get() = abs(boat.surge) < 0.9f
        /** still drifting, but slowly enough for a launch to lie against it and drift with it */ val slow get() = abs(boat.surge) < 2.8f
        /** the seat at the wheel in its own frame (forward, left, up), from the hull once it is there */ var seat = floatArrayOf(-0.4f, 0.25f, 0.82f)
    }
    class Case(val n: Int, var x: Float, var y: Float) { var t = 0f; internal set; var got = false; internal set }
    /** an officer as the game sees him now; filled by the caller every frame */
    class Cop(val who: Int) { var x = 0f; var y = 0f; var h = 0f; var v = 0f; var health = 1f; var lights = false }
    sealed class Ev {
        /** [man] fired at officer [at] from craft [craft]; [hit]: it strikes his boat at (a, b, c) of its own frame, else it goes by to there in the world */
        class Shot(val man: Int, val craft: Int, val at: Int, val hit: Boolean, val a: Float, val b: Float, val c: Float) : Ev()
        class Burst(val craft: Int) : Ev(); class Out(val man: Int, val does: Does) : Ev(); class Loot(val x: Float, val y: Float) : Ev(); class Go(val stage: Stage) : Ev(); class Say(val key: String) : Ev(); class Patrol(val craft: Int) : Ev()
    }

    val r = Random(seed * 31L + 7L); val men = ArrayList<Man>(); val craft = ArrayList<Craft>(); val cases = ArrayList<Case>()
    var stage = Stage.LOADING; private set; var stageT = 0f; private set; var clock = 0f; private set
    /** a patrol is wanted near (x, y); the caller finds the water and calls [patrol] */ var help = 0; private set; private var helped = 0
    var loot = 0; private set; var saved = 0; private set
    private val said = HashSet<String>(); private var swapped = false; private var moved = false; private var heatT = 0f; private var top = 1

    // ---------------------------------------------------------------- who and how many
    private fun crewFor(n: Int) = when { n <= 1 -> 1 to 1; n == 2 -> 2 to 3; n == 3 -> 2 to 4; else -> 3 to 6 }
    /** at the quay, before anybody sees them: as many as the officers coming ask for */
    fun prepare(officers: Int) {
        if (stage != Stage.LOADING) return; top = max(top, officers); val (b, m) = crewFor(top)
        while (craft.size < b) { val i = craft.size; val q = BOATS[Random(seed + i * 37L).nextInt(BOATS.size)]; val sd = if (i % 2 == 0) 1f else -1f; val off = if (i == 0) 0f else 8.5f * ((i + 1) / 2) * sd; val c = Craft(i, q, false, x0 + cos(h0) * off, y0 + sin(h0) * off, h0, world); tune(c); c.loot = 3; loot += 3; craft.add(c) }
        while (men.size < m) { val i = men.size; val k = Random((seed + i * 101L) * -7046029254386353131L); repeat(2) { k.nextInt() }; val at = i % b; men.add(Man(i, seed xor (i * 7919 + 13), at, men.none { it.craft == at && it.wheel }, pick(k, i))) }
    }
    private fun pick(k: Random, i: Int): Nature { val l = if (i == 0 && top == 1) SOLO else ALL; return l[k.nextInt(l.size)] }
    fun tune(c: Craft) { val p = BoatModels.physicsOf(c.spec); c.boat.topK = (if (c.police) 1.12f else min(p.topK, 0.92f)) * (0.35f + 0.65f * c.motor); c.boat.thrustK = (if (c.police) 1.25f else p.thrustK) * (0.3f + 0.7f * c.motor); c.boat.turnK = if (c.police) 1.1f else p.turnK }
    fun of(c: Craft) = men.filter { it.craft == c.n && it.does != Does.GONE }
    private fun go(s: Stage, ev: MutableList<Ev>) { if (s.ordinal <= stage.ordinal) return; stage = s; stageT = 0f; ev.add(Ev.Go(s)) }
    private fun say(k: String, ev: MutableList<Ev>) { if (said.add(k)) ev.add(Ev.Say(k)) }

    // ---------------------------------------------------------------- the phone that runs it
    fun update(dt: Float, cops: List<Cop>, ev: MutableList<Ev>) {
        if (dt <= 0f || stage == Stage.CLOSED) return
        clock += dt; stageT += dt; for (m in men) { m.t += dt; m.shot += dt; m.hitT += dt }; for (c in cases) c.t += dt; for (c in craft) c.shot += dt
        val up = cops.filter { it.health > 0f }; val near = cops.minOfOrNull { c -> craft.filter { !it.police && !it.spare }.minOfOrNull { hypot(it.boat.x - c.x, it.boat.y - c.y) } ?: 999f } ?: 999f
        when (stage) {
            Stage.LOADING -> if (cops.isNotEmpty()) prepare(cops.size).also { if (near < 150f && stageT > 3f || stageT > 90f) { go(Stage.CHASE, ev); say("flee", ev) } }
            Stage.CHASE, Stage.SHOOTOUT -> { heatT += if (near < 90f) dt else 0f
                if (stage == Stage.CHASE && men.any { it.shot < 1f }) go(Stage.SHOOTOUT, ev)
                if (craft.none { !it.police && free(it) && it.burst < 0f && !it.empty }) go(Stage.STOPPED, ev) }
            Stage.STOPPED -> { if (men.all { it.out }) go(Stage.CUSTODY, ev) else if (stageT > 330f) for (m in men) if (!m.out) cuff(m, NPC, ev) }
            // a patrol has to be here to tow anything: one that is called for comes first
            Stage.CUSTODY -> { gather(dt); if (stageT > 3.5f && (treated || stageT > 130f) && (cases.all { it.got } || stageT > 9f) && (tug != null && craft.none { it.police && !it.medic && it.tie != null } || stageT > 60f)) { for (c in cases) c.got = true; go(Stage.TOW, ev) } }
            // everything lies still while the journeys are worked out (core/net/Tows); then it is theirs to show
            Stage.TOW -> if (sent && stageT > 2f || stageT > 25f) go(Stage.CLOSED, ev)
            Stage.CLOSED -> { }
        }
        if (stage.ordinal in Stage.CHASE.ordinal..Stage.STOPPED.ordinal && men.isNotEmpty() && men.all { it.out }) { if (stage != Stage.STOPPED) go(Stage.STOPPED, ev); go(Stage.CUSTODY, ev) }
        for (m in men) man(m, dt, up, ev)
        call(dt); for (c in craft.toList()) if (c.medic) medic(c, dt, cops, ev) else if (c.police) patrol(c, dt, cops, ev) else sail(c, dt, cops, ev)
        makeWay(cops)
        // help: when they shoot, and at once when an engine is gone
        val need = if (stage >= Stage.STOPPED && stage < Stage.TOW || craft.any { it.burst >= 0f }) 2 else if (stage == Stage.SHOOTOUT && stageT > 7f || stage == Stage.CHASE && stageT > 40f) 1 else 0
        if (helped + help < need) help = need - helped
    }
    /** somebody aboard who hasn't given up */
    private fun free(c: Craft) = men.any { it.craft == c.n && it.free }

    private fun man(m: Man, dt: Float, cops: List<Cop>, ev: MutableList<Ev>) {
        if (m.out || stage == Stage.LOADING) return; if (m.does == Does.TAKEN) { taken(m, dt, cops, ev); return }; if (m.does == Does.HOP) return; m.again -= dt; val c = craft[m.craft]; val b = c.boat
        val foe = cops.minByOrNull { hypot(it.x - b.x, it.y - b.y) }; val d = foe?.let { hypot(it.x - b.x, it.y - b.y) } ?: 999f; val sees = foe != null && d < 120f && Pilot.sees(world, b.x, b.y, foe.x, foe.y)
        if (foe != null) { val to = atan2(foe.y - b.y, foe.x - b.x); m.yaw = Pilot.wrap(m.yaw + Pilot.wrap(to - m.yaw) * min(1f, dt * 5f)) }
        // the nerve goes with every boat round them, with being hit, with an engine that is gone
        val round = cops.count { hypot(it.x - b.x, it.y - b.y) < 60f } + craft.count { it.police && !it.medic && hypot(it.boat.x - b.x, it.boat.y - b.y) < 60f }
        m.nerve -= dt * (0.004f + 0.007f * round) * (when (m.nature) { Nature.SURRENDER -> 3.5f; Nature.PANIC -> 2.2f; Nature.FIGHT -> 0.6f; else -> 1f }) * (if (c.burst >= 0f) 5f else if (c.stopped && stageT > 6f) 2.5f else 1f)
        // one of them has his hands up and the engine is gone: the others don't hold out for minutes
        if (m.free && m.does != Does.HANDS && !m.bluffed && c.burst >= 0f && men.any { it !== m && it.craft == m.craft && (it.does == Does.HANDS || it.out) }) m.nerve -= dt * 0.12f
        if (m.does == Does.HANDS) {
            val busy = men.any { it.does == Does.TAKEN }; if (busy) m.t = min(m.t, 6f)       // his turn comes: he waits with his hands up as long as the officers are at it
            if (m.nature == Nature.BLUFF && !busy && !m.bluffed && m.t > 5f && d < 60f) { m.bluffed = true; m.nerve = 0.5f; m.go(Does.AIM); m.next = 0.25f; ev.add(Ev.Say("bluff")) }
            // nobody of the players sees to him: the patrol that is here comes alongside, one of them boards; without a patrol, or if it can't get there, after a long while he is simply taken
            else if (stage == Stage.STOPPED && craft[m.craft].let { it.stopped } && men.none { it.craft == m.craft && (it.does == Does.TAKEN || it.free) } && m === men.first { it.craft == m.craft && it.does == Does.HANDS }) {
                if (m.passT >= 0f) m.passT += dt; val sent = m.passT >= 0f; val has = { q: Craft -> men.count { o -> o.by == patrolId(q.n) && (o.does == Does.CUFFED || o.does == Does.TAKEN) } < BENCH }
                if (sent && craft.none { it.police && !it.medic && has(it) } && help == 0) help = 1
                val idle = cops.none { hypot(it.x - b.x, it.y - b.y) < ARREST_M + 4f }; val p = craft.firstOrNull { it.police && !it.medic && it.tie != null && it.tie!![4].toInt() == c.n } ?: if (sent || m.t > (if (idle) 8f else 26f)) craft.filter { it.police && !it.medic && (it.set || sent && hypot(it.boat.x - b.x, it.boat.y - b.y) < 40f) && it.tie == null && it.block == null && has(it) }.minByOrNull { hypot(it.boat.x - b.x, it.boat.y - b.y) } else null
                if (p != null) { if (p.tie == null && abs(c.boat.surge) > 0.08f) return; if (p.tie == null) p.tie = beside(c, spot(m)[0], 4.1f, 1.25f, 0.24f, -1.95f, p.boat.x, p.boat.y, p.boat.heading, p.n, cops.map { o -> floatArrayOf(o.x, o.y, o.h) })?.let { floatArrayOf(it[0], it[1], it[2], it[3], c.n.toFloat(), it[4], 0f) } ?: run { if (!sent || m.passT > 25f) cuff(m, patrolId(p.n), ev); null }; val t = p.tie; if (t != null) { t[6] += dt; if (t[6] > 22f) cuff(m, patrolId(p.n), ev) else if (hypot(p.boat.x - t[0], p.boat.y - t[1]) < 0.35f && abs(Pilot.wrap(p.boat.heading - t[2])) < 0.08f && m.t > 6f) take(m, patrolId(p.n), false, t[3], t[5] > 0f, ev) } }
                else if (m.t > (if (sent) 160f else 100f)) cuff(m, NPC, ev) }
            return
        }
        // lone at the wheel he drives; with the engine gone, or cornered, he turns round
        if (men.any { it.craft == c.n && it.does == Does.HOP }) return
        if (m.wheel && m.does == Does.WHEEL && c.burst >= 1.2f) { m.wheel = false; m.go(Does.COVER); m.next = 1.5f + r.nextFloat() }
        val lead = men.none { it !== m && it.craft == c.n && it.free && it.does == Does.WHEEL } && c.burst < 0f
        if (lead && m.does != Does.WHEEL && m.does != Does.HURT && m.does != Does.AIM && m.does != Does.THROW && m.t > (if (m.wheel) 0.4f else 1.6f)) { m.wheel = true; m.go(Does.WHEEL); m.next = 8f + 6f * r.nextFloat(); return }
        // alone: now and then he lets the wheel go, turns round and shoots, the boat running on by itself
        if (m.wheel && m.does == Does.WHEEL && men.none { it !== m && it.craft == c.n && it.free } && m.nature != Nature.SURRENDER && m.nature != Nature.PANIC && sees && d < 75f && heatT > 6f) { m.next -= dt; if (m.next <= 0f && c.pilot.ahead > 30f) { m.go(Does.AIM); m.left = 2 + r.nextInt(3); m.next = 0.8f }; return }
        if (m.nerve <= 0f && (c.stopped || c.burst >= 0f) && m.does != Does.HURT) { if (d < 130f || m.nerve < -0.6f) { m.go(Does.HANDS); ev.add(Ev.Out(m.n, Does.HANDS)); say("yield", ev) }; return }
        when (m.does) {
            Does.HURT -> if (m.t > 1.7f) m.go(if (m.wheel) Does.WHEEL else Does.COVER)
            Does.RELOAD -> if (m.t > 4.4f) { m.rounds = 12; m.go(Does.COVER); m.next = 0.6f }
            Does.THROW -> { if (m.t > 1.05f && m.dumped == 1) { m.dumped = 2; toss(c, ev) }; if (m.t > 2.2f) { m.dumped = 0; m.go(Does.COVER); m.next = 2f } }
            Does.WHEEL -> { }
            Does.WAIT, Does.COVER, Does.AIM -> {
                m.next -= dt; val fights = m.nature != Nature.SURRENDER && (m.nature != Nature.PANIC || c.burst < 0f)
                if (m.nature == Nature.DUMP && c.loot > 0 && d < 90f && m.does != Does.AIM && m.t > 5f && m.dumped == 0 && c.burst < 0f) { m.dumped = 1; m.go(Does.THROW); return }
                if (m.does != Does.AIM) { if (fights && sees && heatT > 6f && m.next <= 0f) { m.go(Does.AIM); m.left = 2 + r.nextInt(3); m.next = 0.75f } else if (m.does == Does.WAIT && heatT > 3f) m.go(Does.COVER) }
                else if (!sees && m.t > 1.5f) { m.go(Does.COVER); m.next = 1.2f }
                else if (m.next <= 0f && foe != null) {
                    if (m.left-- > 0) { fire(m, c, foe, d, ev); m.next = 0.42f + 0.25f * r.nextFloat(); m.rounds-- } else { m.next = 1.6f + 2.6f * r.nextFloat() + (if (foe.lights) 0.6f else 0f); m.go(if (m.rounds <= 0) Does.RELOAD else Does.COVER) }
                }
            }
            else -> { }
        }
    }
    private fun fire(m: Man, c: Craft, foe: Cop, d: Float, ev: MutableList<Ev>) {
        m.shot = 0f; say("shots", ev); val p = (0.32f - d * 0.0022f - abs(foe.v) * 0.004f - abs(c.boat.surge) * 0.004f - (if (foe.lights) 0.05f else 0f) - (if (m.nature == Nature.PANIC) 0.1f else 0f)).coerceIn(0.04f, 0.3f)
        if (r.nextFloat() < p) ev.add(Ev.Shot(m.n, c.n, foe.who, true, -2.6f + 5.2f * r.nextFloat(), (r.nextFloat() - 0.5f) * 2f, 0.4f + 1.5f * r.nextFloat()))
        else { val a = r.nextFloat() * 6.283f; val e = 2f + 5f * r.nextFloat(); ev.add(Ev.Shot(m.n, c.n, foe.who, false, foe.x + cos(a) * e, foe.y + sin(a) * e, if (r.nextFloat() < 0.6f) 0f else 1.5f + 1.8f * r.nextFloat())) }
    }
    private fun toss(c: Craft, ev: MutableList<Ev>) { if (c.loot <= 0) return; c.loot--; val b = c.boat; val x = b.x - cos(b.heading) * c.len * 0.5f; val y = b.y - sin(b.heading) * c.len * 0.5f; cases.add(Case(cases.size, x, y)); ev.add(Ev.Loot(x, y)) }

    /** where somebody is in his boat: forward, left, the floor under him. Clear of the console, the seat and each other */
    fun spot(m: Man): FloatArray {
        val c = craft[m.craft]; val s = c.seat; val fl = max(0.18f, s[2] - 0.46f); if (m.does == Does.WHEEL) return floatArrayOf(s[0], s[1], s[2]); val low = -c.len * 0.33f; var k = 0; for (o in men) { if (o === m) break; if (o.craft == m.craft && o.does != Does.WHEEL && o.does != Does.GONE) k++ }
        val sd = if (k % 2 == 0) 1f else -1f; return floatArrayOf(max(low, s[0] - 1.25f - 0.62f * k), sd * min(0.36f, c.beam * 0.17f), fl)
    }
    fun world(c: Craft, x: Float, y: Float, z: Float): FloatArray { val b = c.boat; val q = cos(b.heading); val s = sin(b.heading); return floatArrayOf(b.x + q * x - s * y, b.y + s * x + q * y, b.z + z) }
    fun motorAt(c: Craft) = world(c, -c.len * 0.46f, 0f, 0.62f)

    // ---- a round through the air, the same sums for whoever shoots
    /** what it meets first: [what] 0 nothing, 1 water, 2 a wall, 3 a hull, 4 an engine, 5 a man, 6 another boat; [n] which craft or man */
    class Mark(val what: Int, val n: Int, val t: Float, val x: Float, val y: Float, val z: Float, val nx: Float, val ny: Float, val nz: Float)
    fun ray(o: FloatArray, d: FloatArray, others: List<FloatArray>, far: Float = 260f): Mark {
        var best = far; var what = 0; var n = 0; val nor = floatArrayOf(-d[0], -d[1], -d[2])
        var t = 1.2f; while (t < far) { val x = o[0] + d[0] * t; val y = o[1] + d[1] * t; val z = o[2] + d[2] * t; if (z <= 0f) { best = if (d[2] < -1e-3f) o[2] / -d[2] else t; what = 1; nor[0] = 0f; nor[1] = 0f; nor[2] = 1f; break }; if (z < 9f && world.solid(x, y) > 0.5f) { best = t; what = 2; break }; t += 0.5f }
        val q = FloatArray(3)
        for (c in craft) { if (c.empty) continue; val b = c.boat; val h = box(o, d, b.x, b.y, b.heading, c.len * 0.49f, c.beam * 0.48f, b.z - 0.3f, b.z + (if (c.police) 1.5f else 1.0f), q); if (!h.isNaN() && h < best && h > 0.4f) { best = h; what = if (c.police) 6 else 3; n = if (c.police) -1 else c.n; q.copyInto(nor) }
            if (c.police) continue; val m = motorAt(c); val e = box(o, d, m[0], m[1], b.heading, 0.42f, 0.34f, b.z + 0.05f, b.z + 1.30f, q); if (!e.isNaN() && e < best + 0.3f) { best = e; what = 4; n = c.n; q.copyInto(nor) } }
        for (m in men) { if (m.out) continue; val c = craft[m.craft]; val s = spot(m); val sit = m.does == Does.WHEEL; val lo = if (sit) s[2] - 0.05f else s[2] + 0.35f; val p = world(c, s[0], s[1], lo); val h = box(o, d, p[0], p[1], m.yaw, 0.24f, 0.27f, p[2], p[2] + (if (sit) 0.95f else 0.95f), q); if (!h.isNaN() && h < best + 0.05f) { best = h; what = 5; n = m.n; q.copyInto(nor) } }
        for ((i, b) in others.withIndex()) { val h = box(o, d, b[0], b[1], b[2], b[3], b[4], -0.2f, 1.4f, q); if (!h.isNaN() && h < best && h > 0.4f && craft.none { hypot(it.boat.x - b[0], it.boat.y - b[1]) < 3f }) { best = h; what = 6; n = i; q.copyInto(nor) } }
        return Mark(what, n, best, o[0] + d[0] * best, o[1] + d[1] * best, o[2] + d[2] * best, nor[0], nor[1], nor[2])
    }
    /** the nearest pole in the water (x, y) a round meets before [far]: how far, NaN: none */
    fun pole(o: FloatArray, d: FloatArray, posts: List<FloatArray>, far: Float): Float { var best = Float.NaN; val l = max(1e-4f, d[0] * d[0] + d[1] * d[1]); for (p in posts) { val dx = p[0] - o[0]; val dy = p[1] - o[1]; val t = (dx * d[0] + dy * d[1]) / l; if (t < 0.8f || t > far || !best.isNaN() && t > best) continue; val z = o[2] + d[2] * t; if (z < 0f || z > 2.8f) continue; if (hypot(dx - d[0] * t, dy - d[1] * t) < 0.16f) best = t - 0.12f }; return best }
    private fun box(o: FloatArray, d: FloatArray, x: Float, y: Float, h: Float, hl: Float, hb: Float, z0: Float, z1: Float, n: FloatArray): Float {
        val c = cos(h); val s = sin(h); val px = o[0] - x; val py = o[1] - y; var t0 = 0f; var t1 = 1e9f; var ax = 0; var g = 0f
        for (i in 0..2) { val a = if (i == 0) px * c + py * s else if (i == 1) -px * s + py * c else o[2]; val v = if (i == 0) d[0] * c + d[1] * s else if (i == 1) -d[0] * s + d[1] * c else d[2]; val lo = if (i == 0) -hl else if (i == 1) -hb else z0; val hi = if (i == 0) hl else if (i == 1) hb else z1
            if (abs(v) < 1e-6f) { if (a < lo || a > hi) return Float.NaN; continue }; var q = (lo - a) / v; var w = (hi - a) / v; if (q > w) { val k = q; q = w; w = k }; if (q > t0) { t0 = q; ax = i; g = -sign(v) }; t1 = min(t1, w); if (t0 > t1) return Float.NaN }
        n[0] = if (ax == 0) g * c else if (ax == 1) -g * s else 0f; n[1] = if (ax == 0) g * s else if (ax == 1) g * c else 0f; n[2] = if (ax == 2) g else 0f; return t0
    }

    // ---- their boats
    private fun sail(c: Craft, dt: Float, cops: List<Cop>, ev: MutableList<Ev>) {
        val b = c.boat; if (c.burst >= 0f) c.burst += dt; val at = men.firstOrNull { it.craft == c.n && it.wheel && it.does == Does.WHEEL }; if (hopping(c, dt, ev)) return; val d = cops.minOfOrNull { hypot(it.x - b.x, it.y - b.y) } ?: 999f
        if (stage == Stage.TOW) { still(c, dt); return }
        if (stage == Stage.LOADING || c.empty || c.spare) { still(c, dt); return }
        val sp = craft.firstOrNull { it.spare }
        // everybody on it has given up and it has all but stopped: it lies there, so that somebody can come alongside and stay
        if (stage >= Stage.SHOOTOUT && c.slow && men.none { it.craft == c.n && it.free } && men.any { it.craft == c.n }) { b.x += cos(b.heading) * b.surge * dt; b.y += sin(b.heading) * b.surge * dt; b.sway = 0f; b.yawRate = 0f; still(c, dt); return }
        // nobody left who wants to get away: she loses her way quickly
        if (men.any { it.craft == c.n } && men.none { it.craft == c.n && it.free }) b.surge *= exp(-dt * 0.8f)
        if (c.burst >= 0f || at == null || at.nerve <= 0f || stage >= Stage.STOPPED) { b.update(dt / 2f, 0f, 0f, world); b.update(dt / 2f, if (b.surge > 1.5f && c.burst < 0f) -0.35f else 0f, 0f, world); calm(b); return }
        val nat = at.nature; c.planT -= dt; c.hideT -= dt
        // gone: nobody has been near for a long while
        c.lost = if (d > 480f) c.lost + dt else max(0f, c.lost - dt * 3f); if (c.lost > 45f) { for (m in men) if (m.craft == c.n && !m.out) { m.go(Does.GONE); ev.add(Ev.Out(m.n, Does.GONE)) }; c.empty = true; say("escaped", ev); return }
        // lights off, engine off, in the dark of a side canal, until somebody comes close
        if (nat == Nature.HIDE && c.lost > 5f && c.hideT <= 0f && !c.dark) { c.dark = true; c.hideT = 70f }
        if (c.dark && (d < 38f || c.hideT <= 0f)) { c.dark = false; c.hideT = 60f }
        if (c.dark && d > 60f) { b.update(dt, 0f, 0f, world); calm(b); return }
        // on the way to the boat that waits: right up to it, unless the police are already there
        val go = sp?.takeIf { !moved && nat == Nature.CHANGE && cops.none { o -> hypot(o.x - it.boat.x, o.y - it.boat.y) < 60f } }
        if ((c.pilot.left(b.x, b.y) < (if (go != null) 6f else 90f) || c.pilot.stuckT > 1f && c.planT < -3f) && c.want == null && c.planT <= 0f) { c.planT = 2.5f; if (go != null && c.pilot.stuckT <= 1f) c.want = floatArrayOf(b.x, b.y, go.boat.x, go.boat.y) else flight(c, cops) }
        c.pilot.nerveK = if (nat == Nature.PANIC) 1.7f else 1.05f; c.pilot.extra = boxes(c, cops)
        val v = if (nat == Nature.PANIC) 25f else 22f; c.goal = if (d > 260f) 13f else if (d > 130f) 18f else v
        if (nat == Nature.PANIC) c.pilot.offset = 2.5f * sin(clock * 0.9f) else if (d < 45f) c.pilot.offset = 1.8f * sin(clock * 0.5f + c.n)
        c.pilot.drive(dt, b, c.goal); for (k in 0 until 2) b.update(dt / 2f, c.pilot.throttle, c.pilot.steer, world); calm(b)
        // a boat that has stood against a wall this long won't get away any more
        c.stillT = if (abs(b.surge) < 1.2f) c.stillT + dt else 0f; if (c.stillT > 9f && d < 60f) at.nerve -= dt * 0.25f
    }
    /** a bow lifts, it doesn't rear */
    private fun calm(b: Boat) { b.pitch = b.pitch.coerceIn(-0.10f, 0.13f); b.roll = b.roll.coerceIn(-0.35f, 0.35f) }
    private fun still(c: Craft, dt: Float) { val b = c.boat; b.surge *= 1f - min(1f, dt * 2f); b.time += dt; b.roll = 0.025f * sin(clock * 1.1f + c.n * 2f); b.pitch = 0.012f * sin(clock * 0.8f + c.n); b.z *= 1f - min(1f, dt * 2f) }
    private fun boxes(c: Craft, cops: List<Cop>): List<FloatArray> { val l = ArrayList<FloatArray>(cops.size + craft.size); for (o in cops) l.add(floatArrayOf(o.x, o.y, o.h, 4.1f, 1.25f, 5f, cos(o.h) * o.v, sin(o.h) * o.v)); for (o in craft) if (o !== c) { val q = o.boat; l.add(floatArrayOf(q.x, q.y, q.heading, o.len / 2f, o.beam / 2f, 5f, cos(q.heading) * q.surge, sin(q.heading) * q.surge)) }; return l }
    /** the boats as things to run into, for whoever moves here */
    fun solids(): List<FloatArray> = craft.filter { !it.police || it.jammed }.map { val q = it.boat; val v = if (it.police) 0f else q.surge; floatArrayOf(q.x, q.y, q.heading, it.len * 0.48f, it.beam * 0.46f, 5f, cos(q.heading) * v, sin(q.heading) * v) }
    /** and all of them, for whoever only looks where there is room */ fun hulls(): List<FloatArray> = craft.map { val q = it.boat; floatArrayOf(q.x, q.y, q.heading, it.len * 0.48f, it.beam * 0.46f, 5f, 0f, 0f) }
    /** the patrols get out of the players' way (core/GiveWay), on every phone. One that can't - against a quay - lies there like any boat */
    fun makeWay(cops: List<Cop>) { if (cops.isEmpty()) return; val l = cops.map { floatArrayOf(it.x, it.y, it.h, 4.0f, 1.25f) }; for (c in craft) { if (!c.police || c.empty) continue; if (c.medic && c.burst >= 0f && c.leaves < 0f) { c.jammed = false; continue }; c.jammed = !GiveWay.step(c.boat, c.len * 0.48f, c.beam * 0.46f, l, world) } }
    /** away from everybody, each boat its own way */
    private fun flight(c: Craft, cops: List<Cop>) {
        val b = c.boat; val split = men.any { it.craft == c.n && it.nature == Nature.SPLIT }; var best: FloatArray? = null; var top = -1e9f
        for (k in 0 until 26) { val a = r.nextFloat() * 6.283f; val l = 420f + 520f * r.nextFloat(); val x = b.x + cos(a) * l; val y = b.y + sin(a) * l; if (!roomy(x, y)) continue
            val away = cops.minOfOrNull { hypot(it.x - x, it.y - y) } ?: 500f; val turn = abs(Pilot.wrap(a - b.heading)); var s = away - turn * 130f
            for (o in craft) if (o !== c && !o.police) { val g = hypot(o.pilot.endX() - x, o.pilot.endY() - y); if (!g.isNaN()) s += min(500f, g) * (if (split) 1f else 0.2f) }
            if (s > top) { top = s; best = floatArrayOf(b.x, b.y, x, y) } }
        c.want = best; val at = men.firstOrNull { it.craft == c.n && it.wheel }
        if (best != null && at?.nature == Nature.CHANGE && !swapped && craft.count { !it.police } < 4 && cops.none { hypot(it.x - best!![2], it.y - best!![3]) < 250f }) { swapped = true; val m = BOATS[(BOATS.indexOf(c.model) + 1 + r.nextInt(BOATS.size - 1)) % BOATS.size]; val q = Craft(craft.size, m, false, best!![2], best!![3], bow(world, best!![2], best!![3]), world); q.spare = true; tune(q); craft.add(q) }
    }
    private fun roomy(x: Float, y: Float): Boolean { for (k in 0 until 8) if (world.solid(x + cos(k * 0.785f) * 5f, y + sin(k * 0.785f) * 5f) > 0.1f) return false; return world.marsh(x, y) < 0.1f }

    // ---- the patrols that come to help
    /** a roadblock asked for, waiting for a boat: x, y */ var barrier: FloatArray? = null; private set; private var barriers = 0
    /** true: a boat is coming to close the canal at (x, y) */
    fun block(x: Float, y: Float): Boolean { if (barriers >= 2 || barrier != null || stage !in Stage.LOADING..Stage.SHOOTOUT || !roomy(x, y)) return false; barriers++; barrier = floatArrayOf(x, y); return true }
    fun close(x: Float, y: Float, h: Float, ev: MutableList<Ev>) { val b = barrier ?: return; barrier = null; val c = Craft(craft.size, "polizia", true, x, y, h, world); tune(c); c.block = floatArrayOf(b[0], b[1], Pilot.wrap(bow(world, b[0], b[1]) + PI.toFloat() / 2f)); craft.add(c); ev.add(Ev.Patrol(c.n)); ev.add(Ev.Say("block")) }
    fun noBarrier() { barrier = null; barriers-- }
    fun patrol(x: Float, y: Float, h: Float, ev: MutableList<Ev>) { if (stage >= Stage.CUSTODY) { help = 0; return } /* it is over: whoever was still on his way goes on with his own round */; help = max(0, help - 1); helped++; val c = Craft(craft.size, "polizia", true, x, y, h, world); tune(c); craft.add(c); ev.add(Ev.Patrol(c.n)); say("patrol", ev) }
    /** nowhere to put one: ask again later, don't wait for it */ fun noPatrol() { help = max(0, help - 1) }
    private fun patrol(c: Craft, dt: Float, cops: List<Cop>, ev: MutableList<Ev>) {
        val b = c.boat; val prey = craft.filter { !it.police && !it.empty && !it.spare }.minByOrNull { (if (free(it)) 0f else 400f) + hypot(it.boat.x - b.x, it.boat.y - b.y) + (if (craft.any { o -> o.police && o !== c && o.n < c.n && hypot(o.boat.x - it.boat.x, o.boat.y - it.boat.y) < 40f }) 60f else 0f) } ?: return still(c, dt)
        if (stage == Stage.TOW) { still(c, dt); return }
        val t = prey.boat; val d = hypot(t.x - b.x, t.y - b.y); c.planT -= dt; val halt = prey.burst >= 0f && abs(t.surge) < 2.5f || stage >= Stage.STOPPED
        c.tie?.let { q -> if (men.none { it.craft == q[4].toInt() && (it.does == Does.HANDS || it.does == Does.TAKEN) }) c.tie = null else { glide(b, q, dt); c.aim = b.heading; c.set = true; return } }
        if (halt && c.slot == null) c.slot = ring(c, prey, cops); if (!halt) { c.slot = null; c.set = false }
        if (halt) c.block = null; val s = c.block ?: c.slot; c.aim = atan2(t.y - b.y, t.x - b.x)
        if (s != null && hypot(b.x - s[0], b.y - s[1]) < 30f && Pilot.sees(world, b.x, b.y, s[0], s[1])) {
            val e = hypot(s[0] - b.x, s[1] - b.y); val v = min(7f, 0.35f + e * 0.45f).coerceAtMost(abs(b.surge) + dt * 3f + 0.2f); val a = atan2(s[1] - b.y, s[0] - b.x); val face = if (e > 5f) a else s[2]
            b.heading = Pilot.wrap(b.heading + Pilot.wrap(face - b.heading) * min(1f, dt * (if (e > 5f) 1.4f else 0.8f))); if (e > 0.05f) { val g = min(e, v * dt); val nx = b.x + cos(a) * g; val ny = b.y + sin(a) * g; if (GiveWay.wet(world, nx, ny, b.heading, 3.9f, 1.15f) || !GiveWay.wet(world, b.x, b.y, b.heading, 3.9f, 1.15f)) { b.x = nx; b.y = ny } else { c.slot = null; c.planT = 0f } }; b.surge = if (e > 0.6f) v else b.surge * (1f - min(1f, dt * 2f)); b.pitch *= 1f - min(1f, dt); b.roll = 0.02f * sin(clock * 1.2f + c.n * 2f); b.z *= 1f - min(1f, dt * 2f); b.time += dt; c.set = e < 2.5f
        } else {
            if (c.planT <= 0f && c.want == null) { c.planT = if (d > 200f) 4f else 2f; val g = s ?: floatArrayOf(t.x - cos(t.heading) * 14f, t.y - sin(t.heading) * 14f); c.want = if (world.solid(g[0], g[1]) < 0.3f) floatArrayOf(b.x, b.y, g[0], g[1]) else floatArrayOf(b.x, b.y, t.x, t.y) }
            c.pilot.extra = boxes(c, cops); c.pilot.drive(dt, b, if (c.block != null) min(24f, 3f + hypot(c.block!![0] - b.x, c.block!![1] - b.y) * 0.35f) else if (halt) min(20f, 3f + d * 0.3f) else if (d < 30f) abs(t.surge) else 27f); for (k in 0 until 2) b.update(dt / 2f, c.pilot.throttle, c.pilot.steer, world); calm(b)
        }
        // they shoot back at those who shoot, at the engine
        c.shotT -= dt; if (c.shotT <= 0f && stage == Stage.SHOOTOUT && d < 70f && prey.burst < 0f && men.any { it.craft == prey.n && it.shot < 6f } && Pilot.sees(world, b.x, b.y, t.x, t.y)) { c.shotT = 1.2f + 2.4f * r.nextFloat(); c.shot = 0f; if (r.nextFloat() < 0.3f) hurt(prey, 0.10f, ev) }
    }
    private fun ring(c: Craft, prey: Craft, cops: List<Cop>): FloatArray? {
        val b = prey.boat; val taken = ArrayList<Float>(); for (o in cops) if (hypot(o.x - b.x, o.y - b.y) < 40f) taken.add(atan2(o.y - b.y, o.x - b.x)); for (o in craft) if (o.police && o !== c) o.slot?.let { taken.add(atan2(it[1] - b.y, it[0] - b.x)) }; var best: FloatArray? = null; var top = -9f
        for (k in 0 until 24) for (rad in RADII) { val a = k * PI.toFloat() / 12f; val x = b.x + cos(a) * rad; val y = b.y + sin(a) * rad; if ((-1..1).any { world.solid(x + cos(a) * it * 4f, y + sin(a) * it * 4f) > 0.2f } || !Pilot.sees(world, x, y, b.x, b.y) || craft.any { it !== c && it !== prey && hypot(it.boat.x - x, it.boat.y - y) < 7f }) continue
            val s = (taken.minOfOrNull { abs(Pilot.wrap(a - it)) } ?: 1.5f) - abs(rad - 11f) * 0.04f; if (s > top) { top = s; best = floatArrayOf(x, y, Pilot.wrap(a + PI.toFloat())) } }
        return best
    }
    // ---- afterwards: the cases in the water picked up, theirs towed away
    private fun gather(dt: Float) { for (c in cases) if (!c.got && stageT > 1f + c.n * 0.6f) { c.got = true; saved++ } }
    /** which patrol tows which boat, once it is on its way (core/net/Tows) */ var pair: IntArray? = null
    val tug get() = pair?.let { craft.getOrNull(it[0]) } ?: craft.firstOrNull { it.police && !it.medic }; /** the one that is towed away */ val prize get() = pair?.let { craft.getOrNull(it[1]) } ?: craft.firstOrNull { !it.police && !it.empty && !it.spare }
    /** the journeys to the station are on everybody's phone */ var sent = false
    /** this is a robbery that is over and on its way to the station: nobody runs it, core/net/Tows moves its boats */
    fun towed() { stage = Stage.TOW; stageT = 0f; for (c in craft) { c.age = -1f } }
    fun since(dt: Float) { stageT += dt; clock += dt; for (m in men) { m.t += dt; m.shot += dt }; for (c in craft) { c.shot += dt; if (c.burst >= 0f) c.burst += dt } }
    // where the last picture is taken from: over the water, with nothing between it and the two boats
    private var eyeA = 9f; private var eyeD = 0f
    private fun clear(x: Float, y: Float, b: Boat): Boolean { val d = hypot(b.x - x, b.y - y); if (d < 6.5f) return false; var l = 0f; while (l < d) { if (world.solid(x + (b.x - x) / d * l, y + (b.y - y) / d * l) > 0.15f) return false; l += 1f }; return true }
    /** the last picture, [k] 0..1 through it: eye, what it looks at; false: nothing to show. ([mx0], [my0]): whoever looks lies there, the eye keeps off his boat and looks past it */
    fun picture(k: Float, o: FloatArray, mx0: Float = 1e6f, my0: Float = 1e6f): Boolean {
        val p = prize?.boat ?: return false; val t = tug?.boat ?: return false; if (hypot(p.x - t.x, p.y - t.y) > 30f) return false; val h = atan2(t.y - p.y, t.x - p.x); val mx = (p.x + t.x) / 2f; val my = (p.y + t.y) / 2f
        fun mine(b: Boat, sx: Float, sy: Float): Boolean { val x = b.x + sx - o[0]; val y = b.y + sy - o[1]; val l = max(0.01f, x * x + y * y); val q = (((mx0 - o[0]) * x + (my0 - o[1]) * y) / l).coerceIn(0f, 1f); return hypot(o[0] + x * q - mx0, o[1] + y * q - my0) < 2.2f }
        fun at(a: Float, d: Float, on: Float = 0f): Boolean { val w = h + a - (if (abs(a) < 2.9f) sign(a) * 0.5f * k else 0f); o[0] = mx + cos(w) * d + cos(h) * on; o[1] = my + sin(w) * d + sin(h) * on; if (hypot(o[0] - mx0, o[1] - my0) < 8.5f || mine(p, cos(h) * on, sin(h) * on) || mine(t, cos(h) * on, sin(h) * on)) return false; if (on > 0f) return world.solid(o[0], o[1]) < 0.1f; for (i in 0 until 6) if (world.solid(o[0] + cos(i * 1.047f) * 0.9f, o[1] + sin(i * 1.047f) * 0.9f) > 0.1f) return false; return clear(o[0], o[1], p) && clear(o[0], o[1], t) }
        if (eyeA > 8f || !at(eyeA, eyeD)) { var ok = false; loop@ for (all in 0..1) for (d in EYE_D) for (a in EYE_A) for (s in SIDES) if ((all == 1 || (1..3).all { at(a * s, d, it * 12f * (1f - k)) }) && at(a * s, d)) { eyeA = a * s; eyeD = d; ok = true; break@loop }; if (!ok) { eyeA = 9f; o[0] = mx - cos(h) * 3f; o[1] = my - sin(h) * 3f; o[2] = 11f; o[3] = mx + cos(h) * 2f; o[4] = my + sin(h) * 2f; o[5] = 0.5f; return true } }
        o[2] = 1.9f + 0.9f * k; o[3] = mx + cos(h) * 1.5f; o[4] = my + sin(h) * 1.5f; o[5] = 0.9f; return true
    }
    // ---------------------------------------------------------------- what the officers do to them (the phone that runs it)
    /** a round in the engine; [k]: how much of it */
    fun hurt(c: Craft, k: Float, ev: MutableList<Ev>) { if (c.police || c.burst >= 0f || c.empty || stage == Stage.LOADING) return; c.motor = max(0f, c.motor - k); tune(c); heatT = max(heatT, 5f); if (c.motor <= 0.01f) { c.motor = 0f; c.burst = 0f; for (m in men) if (m.craft == c.n) m.nerve = min(m.nerve, if (m.nature == Nature.FIGHT) 0.75f else 0.4f); ev.add(Ev.Burst(c.n)); say("burst", ev) } }
    /** [at]: where (Man.wound), [from]: which side it came from */
    fun hurt(m: Man, k0: Float, ev: MutableList<Ev>, at: Int = 0, from: Float = 1f) { val k = k0 * (if (at == 1) 2.2f else if (at in 2..4) 0.55f else 1f)
        if (m.out || stage == Stage.LOADING) return; if (m.does == Does.HANDS) { ev.add(Ev.Say("stop")); return }     // whoever has given up isn't shot any more: it is said on the radio, and counts against you
        m.wound = at; m.from = from; m.hitT = 0f; m.health -= k; m.nerve -= 0.35f; heatT = max(heatT, 5f); if (m.health <= 0f) { m.health = 0f; m.go(Does.DOWN); ev.add(Ev.Out(m.n, Does.DOWN)); say("down", ev) } else if (m.nature == Nature.PANIC) { m.nerve = 0f; hit(m) } else hit(m)
    }
    private fun hit(m: Man) { m.does = Does.HURT; m.t = 0f }
    /** which part of him a round at [z] (the world) met, coming along [d]: Man.wound, and the side */
    fun part(m: Man, x: Float, y: Float, z: Float, d: FloatArray): Pair<Int, Float> { val c = craft[m.craft]; val s = spot(m); val p = world(c, s[0], s[1], s[2]); val side = -(x - p[0]) * sin(m.yaw) + (y - p[1]) * cos(m.yaw); val low = if (m.does == Does.WHEEL) -0.46f else 0f; val h = z - p[2] - low; val g = if (d[0] * -sin(m.yaw) + d[1] * cos(m.yaw) < 0f) 1f else -1f; return (if (h > 1.04f) 1 else if (h < 0.55f) 4 else if (abs(side) > 0.17f) (if (side > 0f) 2 else 3) else 0) to g }

    // ---- the ambulance for whoever was shot
    /** one is wanted near (x, y); the caller finds the water and calls [medics], or [noMedics] */ var wanted: FloatArray? = null; private set; private var wantT = 0f; private var tried = 0; /** the hospital's landing stage */ var hospital: FloatArray? = null
    private fun hurtOnes() = men.filter { it.does == Does.DOWN && it.by == 0 }
    /** nobody lies there any more, and the ambulance is out of sight */ val treated: Boolean get() = hurtOnes().isEmpty() && craft.none { it.medic && !it.empty }
    private fun call(dt: Float) { if (stage == Stage.LOADING || stage >= Stage.TOW) return; val l = hurtOnes(); if (l.isEmpty()) { wanted = null; return }; wantT -= dt; if (wanted != null || wantT > 0f || craft.any { it.medic && !it.empty && !it.toHosp }) return
        if (tried >= 4) { for (m in l) m.by = NPC; return }; val m = l.firstOrNull { craft[it.craft].slow } ?: return; val b = craft[m.craft].boat; wantT = 4f; tried++; wanted = floatArrayOf(b.x, b.y) }
    fun medics(x: Float, y: Float, h: Float, ev: MutableList<Ev>) { if (wanted == null) return; wanted = null; val c = Craft(craft.size, "ambulanza", true, x, y, h, world); c.medic = true; tune(c); craft.add(c); ev.add(Ev.Say("medics")) }
    fun noMedics() { wanted = null }
    private fun medic(c: Craft, dt: Float, cops: List<Cop>, ev: MutableList<Ev>) {
        if (c.empty) return; val b = c.boat; c.planT -= dt
        if (c.toHosp) { c.leaves += dt; val d = cops.minOfOrNull { hypot(it.x - b.x, it.y - b.y) } ?: 999f; if (c.leaves > 70f || c.leaves > 6f && (d > 330f || d > 130f && cops.none { Pilot.sees(world, it.x, it.y, b.x, b.y) })) { c.empty = true; return }
            if (c.planT <= 0f && c.want == null && c.pilot.left(b.x, b.y) < 60f) { c.planT = 4f; val h = hospital; val far = if (h != null) floatArrayOf(b.x, b.y, h[0], h[1]) else { var q: FloatArray? = null; for (k in 0 until 20) { val a = r.nextFloat() * 6.283f; val x = b.x + cos(a) * 520f; val y = b.y + sin(a) * 520f; if (roomy(x, y)) { q = floatArrayOf(b.x, b.y, x, y); break } }; q }; c.want = far }
            c.pilot.extra = boxes(c, cops); if (c.leaves < 2.2f) { val o = c.slot; if (o != null) { b.x += o[0] * dt * 0.8f; b.y += o[1] * dt * 0.8f }; b.surge = min(2.4f, b.surge + dt); b.x += cos(b.heading) * b.surge * dt * 0.5f; b.y += sin(b.heading) * b.surge * dt * 0.5f; b.time += dt } else { c.pilot.drive(dt, b, 19f); for (k in 0 until 2) b.update(dt / 2f, c.pilot.throttle, c.pilot.steer, world); calm(b) }; return }
        val m = c.tie?.let { q -> hurtOnes().firstOrNull { it.craft == q[4].toInt() } } ?: hurtOnes().minByOrNull { val k = craft[it.craft].boat; hypot(k.x - b.x, k.y - b.y) } ?: run { c.toHosp = true; c.leaves = 0f; c.burst = -1f; c.tie = null; c.planT = 0f; return }
        val p = craft[m.craft]; val t = p.boat; val d = hypot(t.x - b.x, t.y - b.y)
        val q = c.tie; if (q != null) { q[6] += dt; if (c.burst < 0f) { glide(b, q, dt); val e = hypot(q[0] - b.x, q[1] - b.y); if (e < 0.12f && abs(Pilot.wrap(b.heading - q[2])) < 0.05f || q[6] > 24f) c.burst = 0f } else { c.burst += dt; val s = sin(clock * 1.1f); b.roll = 0.012f * s; b.pitch = 0f; b.surge = 0f; b.time += dt
                if (c.burst >= Medevac.DONE) { m.by = patrolId(c.n); if (hurtOnes().any { it.craft == p.n }) { c.burst = -1f; c.tie = null } else { val o = q[3] * (if (q[5] > 0f) -1f else 1f); c.slot = floatArrayOf(-sin(t.heading) * q[3], cos(t.heading) * q[3]); if (o == 0f) c.slot = null; c.toHosp = true; c.leaves = 0f; c.burst = -1f; c.tie = null; c.planT = 0f; ev.add(Ev.Say("taken")) } } }; return }
        // stuck somewhere on the way: another one sets out from elsewhere
        c.hideT += dt; if (c.hideT > 40f && d > 60f && cops.none { hypot(it.x - b.x, it.y - b.y) < 90f }) { c.empty = true; wantT = 0f; return }
        // near him, as soon as nobody shoots there any more and there is room beside his boat
        val calm0 = stage >= Stage.STOPPED && men.none { it.craft == p.n && (it.free || it.does == Does.TAKEN) }; if (d < 34f && calm0 && p.stopped && craft.none { it !== c && it.tie != null && it.tie!![4].toInt() == p.n }) { beside(p, spot(m)[0], 4.9f, 1.3f, 0.22f, AmbBoat.GATE_X, b.x, b.y, b.heading, c.n, cops.map { floatArrayOf(it.x, it.y, it.h) })?.let { c.tie = floatArrayOf(it[0], it[1], it[2], it[3], p.n.toFloat(), it[4], 0f); return } }
        if (d < 24f && !(calm0 && p.stopped) || d < 16f) { still(c, dt); return }
        if (c.planT <= 0f && c.want == null) { c.planT = if (d > 200f) 4f else 2.5f; c.want = floatArrayOf(b.x, b.y, t.x - cos(t.heading) * 12f, t.y - sin(t.heading) * 12f).takeIf { world.solid(it[2], it[3]) < 0.3f } ?: floatArrayOf(b.x, b.y, t.x, t.y) }
        c.pilot.extra = boxes(c, cops); c.pilot.drive(dt, b, min(24f, 2.5f + d * 0.28f)); for (k in 0 until 2) b.update(dt / 2f, c.pilot.throttle, c.pilot.steer, world); calm(b)
    }
    /** the first that gets to him has him; never twice */
    fun cuff(m: Man, who: Int, ev: MutableList<Ev>): Boolean { if (m.out) return false; m.go(Does.CUFFED); m.by = who; ev.add(Ev.Out(m.n, Does.CUFFED)); return true }
    /** no room on the players' launch: a patrol with places free comes for him */
    fun pass(m: Man) { if (m.does == Does.HANDS && m.passT < 0f) m.passT = 0f }
    fun take(k: Case): Boolean { if (k.got) return false; k.got = true; saved++; return true }
    /** an officer (or [mate], the colleague on his launch) takes this one: false when somebody has him, or the boat is still moving, or another is being taken on it */
    fun take(m: Man, who: Int, mate: Boolean, side: Float, against: Boolean, ev: MutableList<Ev>, /** whoever is on the same launch as [who]: they share her bench */ with: Set<Int> = setOf(who)): Boolean {
        if (m.does != Does.HANDS || !craft[m.craft].slow || men.any { it.does == Does.TAKEN && (it.craft == m.craft || it.by == who) }) return false
        m.by = who; m.mate = mate; m.side = side; m.against = against; m.apart = 0f; m.bench = (0..3).firstOrNull { b -> men.none { it !== m && (it.does == Does.CUFFED || it.does == Does.TAKEN) && it.by in with && it.bench == b } } ?: 3; m.go(Does.TAKEN); ev.add(Ev.Out(m.n, Does.TAKEN)); return true
    }
    /** while it goes on: to the end, unless whoever does it is gone or the boats have come apart - then he stands there with his hands up again, or, once in handcuffs, a patrol has him */
    private fun taken(m: Man, dt: Float, cops: List<Cop>, ev: MutableList<Ev>) {
        val a = Arrest(m.seed); a.at(m.t); val c = craft[m.craft]; val p = patrolOf(m.by); val at = p?.boat?.let { floatArrayOf(it.x, it.y) } ?: cops.firstOrNull { it.who == m.by }?.let { floatArrayOf(it.x, it.y) }; val far = at == null || hypot(at[0] - c.boat.x, at[1] - c.boat.y) > c.len / 2f + 5.5f
        m.apart = if (far) m.apart + dt else 0f; if (m.apart > (if (at == null) 2.5f else 1.2f)) { if (a.step >= Arrest.Step.CUFF && a.closed > 0) cuff(m, NPC, ev) else { m.by = 0; m.again = 4f; m.nerve = 0f; m.go(Does.HANDS); ev.add(Ev.Say("apart")) }; return }
        if (m.t >= a.length) { cuff(m, m.by, ev); craft.firstOrNull { it.police && it.n == p?.n }?.tie = null }
    }
    /** straight to its end */ fun finish(m: Man) { if (m.does == Does.TAKEN) m.t = max(m.t, m.course - 0.05f) }
    /** a patrol as whoever arrests: its number instead of a player's */ fun patrolId(n: Int) = -10 - n; fun patrolOf(who: Int): Craft? = if (who <= -10) craft.getOrNull(-10 - who) else null
    /** where a boat ([hl], [hb] half its length and beam) lies alongside [c] so that its deck at [at] is by [sx] of theirs: x, y, heading, side (+1 on their left), 1 when the bows point different ways; the side with the water, nearest to where it is now. null: nowhere */
    fun beside(c: Craft, sx: Float, hl: Float, hb: Float, gap: Float, at: Float, x: Float, y: Float, h: Float, self: Int = -1, /** other launches that lie there: x, y, heading */ keep: List<FloatArray> = emptyList()): FloatArray? {
        val b = c.boat; var best: FloatArray? = null; var top = 1e9f
        for (sd in floatArrayOf(1f, -1f)) for (ag in 0..1) { val hd = Pilot.wrap(b.heading + ag * PI.toFloat()); val along = sx - (if (ag == 0) at else -at); val q = sd * (c.beam / 2f + hb + gap); val px = b.x + cos(b.heading) * along - sin(b.heading) * q; val py = b.y + sin(b.heading) * along + cos(b.heading) * q
            var bad = 0; for (i in -4..4) for (j in -1..1) if (world.solid(px + cos(hd) * i * hl / 4f - sin(hd) * j * hb, py + sin(hd) * i * hl / 4f + cos(hd) * j * hb) > 0.3f) bad++; if (bad > 2) continue
            if (craft.any { it !== c && it.n != self && !it.empty && abs((it.boat.x - px) * cos(hd) + (it.boat.y - py) * sin(hd)) < hl + it.len * 0.4f && abs(-(it.boat.x - px) * sin(hd) + (it.boat.y - py) * cos(hd)) < hb + it.beam * 0.45f && abs(Pilot.wrap(it.boat.heading - hd)).let { w -> min(w, PI.toFloat() - w) } < 0.5f }) continue
            if (keep.any { abs((it[0] - px) * cos(hd) + (it[1] - py) * sin(hd)) < hl + 3.8f && abs(-(it[0] - px) * sin(hd) + (it[1] - py) * cos(hd)) < hb + 1.15f }) continue
            val s = hypot(px - x, py - y) + 3f * abs(Pilot.wrap(hd - h)) + bad * 2f; if (s < top) { top = s; best = floatArrayOf(px, py, hd, sd, ag.toFloat()) } }
        return best
    }
    // ---- over to the boat that waits: alongside her first, slowly; then one after the other
    private fun hopping(c: Craft, dt: Float, ev: MutableList<Ev>): Boolean {
        val sp = craft.firstOrNull { it.spare } ?: return false; if (moved || c.burst >= 0f) return men.any { it.craft == c.n && it.does == Does.HOP }.also { if (it) still(c, dt) }
        val on = men.filter { it.craft == c.n && !it.out && it.does != Does.HANDS }; val lead = on.firstOrNull { it.nature == Nature.CHANGE && (it.wheel || it.does == Does.HOP) }; if (lead == null || on.isEmpty()) return false
        val b = c.boat; val g = hypot(sp.boat.x - b.x, sp.boat.y - b.y); if (c.tie == null) { if (g > 26f || !Pilot.sees(world, b.x, b.y, sp.boat.x, sp.boat.y)) return false
            val k = Math.floorMod(seed * 31 + 5, 12); val how = if (sp.rail - c.rail > 0.32f) Hop.HIGH else if (k == 0) Hop.MISS else if (k <= 6) Hop.LEAP else Hop.STEP; val q = beside(sp, sp.seat[0] - 0.9f, c.len / 2f, c.beam / 2f, Hop.gap(how), spot(lead)[0].coerceAtLeast(-c.len * 0.3f), b.x, b.y, b.heading, c.n) ?: return false; c.tie = floatArrayOf(q[0], q[1], q[2], q[3], how.toFloat(), q[4], 0f) }
        val t = c.tie!!; t[6] += dt; val e = hypot(t[0] - b.x, t[1] - b.y); still(sp, dt); glide(b, t, dt); if (t[6] > 25f && on.none { it.does == Does.HOP }) { c.tie = null; moved = true; return false }
        // near enough, still enough
        if (e < 0.12f && abs(b.surge) < 0.6f && abs(Pilot.wrap(b.heading - t[2])) < 0.06f) { c.hopT -= dt; val n = on.filter { it.does != Does.HOP && it.does != Does.HURT }.let { l -> l.firstOrNull { it === lead } ?: l.firstOrNull() }; if (n != null && c.hopT <= 0f && on.none { it.does == Does.HOP && it.t < 3.2f }) { c.hopT = 0.7f; val ag = t[5] > 0f; n.side = if (ag) t[3] else -t[3]; n.against = ag; n.how = t[4].toInt().let { h -> if (n !== lead && h == Hop.MISS) Hop.LEAP else h }; n.to = sp.n; n.go(Does.HOP) } }
        for (m in on) if (m.does == Does.HOP && m.t >= m.course) { m.craft = sp.n; m.nerve = min(1f, m.nerve + 0.25f); if (m === lead) { m.wheel = true; m.go(Does.WHEEL) } else { m.wheel = false; m.go(Does.COVER) }; m.next = 6f }
        if (men.none { it.craft == c.n && !it.out && it.does != Does.HANDS }) { sp.spare = false; sp.loot += c.loot; c.loot = 0; c.tie = null; c.spare = true; moved = true; sp.planT = 0f; say("change", ev) }
        return true
    }
    /** the last metres alongside something, slowly and exactly */
    private fun glide(b: Boat, t: FloatArray, dt: Float) { val e = hypot(t[0] - b.x, t[1] - b.y); val v = min(6f, 0.25f + e * 0.55f).coerceAtMost(abs(b.surge) + dt * 3f + 0.25f); if (e > 1e-3f) { val g = min(e, v * dt); b.x += (t[0] - b.x) / e * g; b.y += (t[1] - b.y) / e * g }; b.heading = Pilot.wrap(b.heading + Pilot.wrap(t[2] - b.heading).coerceIn(-0.9f * dt, 0.9f * dt)); b.surge = if (e > 0.3f) v else b.surge * (1f - min(1f, dt * 3f)); b.sway = 0f; b.yawRate = 0f; b.roll = 0.02f * sin(clock * 1.2f + b.heading); b.pitch *= 1f - min(1f, dt); b.z *= 1f - min(1f, dt * 2f); b.time += dt }
    /** the one an officer at (x, y) may arrest now: nobody has him, and nobody else is being taken on that boat */
    fun arrestable(x: Float, y: Float, v: Float): Man? = if (abs(v) > 5f) null else men.filter { it.does == Does.HANDS && it.t >= YIELD_S && it.again <= 0f && craft[it.craft].slow && men.none { o -> o.craft == it.craft && (o.does == Does.TAKEN || o.free) } }.minByOrNull { val b = craft[it.craft].boat; hypot(b.x - x, b.y - y) }?.takeIf { val b = craft[it.craft].boat; hypot(b.x - x, b.y - y) < ARREST_M }
    /** everybody given up on: closes at once */
    fun cancel(ev: MutableList<Ev>) { go(Stage.CLOSED, ev) }

    // ---------------------------------------------------------------- the same on every phone
    fun write(): ByteArray { val o = ByteArrayOutputStream(160); DataOutputStream(o).run {
        writeByte(4); writeByte(stage.ordinal); writeFloat(stageT); writeFloat(clock); writeFloat(heatT); writeByte(top); writeByte(help); writeByte(helped); writeByte(loot); writeByte(saved)
        writeByte(craft.size); for (c in craft) { val b = c.boat; writeByte((if (c.police) 1 else 0) or (if (c.dark) 2 else 0) or (if (c.empty) 4 else 0) or (if (c.set) 8 else 0) or (if (c.spare) 16 else 0) or (if (c.medic) 32 else 0)); writeUTF(c.model); writeFloat(b.x); writeFloat(b.y); writeShort((b.heading * 5000f).toInt()); writeShort((b.surge * 200f).toInt()); writeShort((b.yawRate * 2000f).toInt()); writeShort((b.sway * 200f).toInt()); writeByte((c.motor * 100f).toInt()); writeByte(c.loot); writeFloat(c.burst); writeByte((c.pilot.steer * 100f).toInt()); writeShort((c.aim * 5000f).toInt()); writeFloat(c.shot); writeUTF(c.fit) }
        writeByte(men.size); for (m in men) { writeInt(m.seed); writeByte(m.craft); writeByte(m.nature.ordinal or (if (m.wheel) 64 else 0)); writeByte(m.does.ordinal); writeFloat(m.t); writeByte((m.health * 100f).toInt()); writeInt(m.by); writeShort((m.yaw * 5000f).toInt()); writeFloat(m.shot); writeFloat(m.nerve); writeByte(m.rounds); writeBoolean(m.bluffed); writeByte((if (m.side > 0f) 1 else 0) or (if (m.against) 2 else 0) or (if (m.mate) 4 else 0) or (m.how shl 3) or (m.bench.coerceAtMost(3) shl 5)); writeByte(m.to); writeByte(m.wound or (if (m.from > 0f) 8 else 0)); writeFloat(m.hitT); writeUTF(m.look) }
        writeByte(cases.size); for (c in cases) { writeFloat(c.x); writeFloat(c.y); writeFloat(c.t); writeBoolean(c.got) } }
        return o.toByteArray() }
    /** steering as the last word had it, for the engines and the hands at the wheel */ private val steers = HashMap<Int, Float>()
    fun steer(c: Craft) = steers[c.n] ?: c.pilot.steer
    /** what the phone that runs it says; false: not understood */
    fun hear(data: ByteArray, first: Boolean = false): Boolean = try { DataInputStream(ByteArrayInputStream(data)).run {
        if (readByte().toInt() != 4) false else { val st = Stage.values()[readUnsignedByte()]; stageT = readFloat(); stage = st; clock = readFloat(); heatT = readFloat(); top = readUnsignedByte(); help = readUnsignedByte(); helped = readUnsignedByte(); loot = readUnsignedByte(); saved = readUnsignedByte()
            repeat(readUnsignedByte()) { i -> val f = readUnsignedByte(); val model = readUTF(); val x = readFloat(); val y = readFloat(); val h = readShort() / 5000f; val v = readShort() / 200f; val w = readShort() / 2000f; val sw = readShort() / 200f
                val c = craft.getOrNull(i) ?: Craft(i, model, f and 1 != 0, x, y, h, world).also { craft.add(it) }; c.dark = f and 2 != 0; c.empty = f and 4 != 0; c.set = f and 8 != 0; c.spare = f and 16 != 0; c.medic = f and 32 != 0; c.motor = readUnsignedByte() / 100f; c.loot = readUnsignedByte(); c.burst = readFloat(); steers[i] = readByte() / 100f; c.aim = readShort() / 5000f; c.shot = readFloat(); c.fit = readUTF()
                c.told[0] = x; c.told[1] = y; c.told[2] = h; c.told[3] = v; c.told[4] = w; c.told[5] = sw; if (c.age < 0f || first || hypot(c.boat.x - x, c.boat.y - y) > 30f) { val b = c.boat; b.x = x; b.y = y; b.heading = h; b.surge = v }; c.age = 0f; tune(c) }
            repeat(readUnsignedByte()) { i -> val sd = readInt(); val at = readUnsignedByte(); val q = readUnsignedByte(); val d = Does.values()[readUnsignedByte()]; val m = men.getOrNull(i) ?: Man(i, sd, at, q and 64 != 0, Nature.values()[q and 63]).also { men.add(it) }
                m.craft = at; m.wheel = q and 64 != 0; m.does = d; m.t = readFloat(); m.health = readUnsignedByte() / 100f; m.by = readInt(); m.yaw = readShort() / 5000f; m.shot = readFloat(); m.nerve = readFloat(); m.rounds = readByte().toInt(); m.bluffed = readBoolean(); val z = readUnsignedByte(); m.side = if (z and 1 != 0) 1f else -1f; m.against = z and 2 != 0; m.mate = z and 4 != 0; m.how = (z shr 3) and 3; m.bench = (z shr 5) and 3; m.to = readUnsignedByte(); val wd = readUnsignedByte(); m.wound = wd and 7; m.from = if (wd and 8 != 0) 1f else -1f; m.hitT = readFloat(); m.look = readUTF() }
            repeat(readUnsignedByte()) { i -> val x = readFloat(); val y = readFloat(); val t = readFloat(); val g = readBoolean(); val c = cases.getOrNull(i) ?: Case(i, x, y).also { cases.add(it) }; c.t = t; c.got = g }; true } } } catch (e: Exception) { false }
    /** between two words of the phone that runs it: everything goes on as it was going, and eases to where it was told to be */
    fun follow(dt: Float) {
        clock += dt; stageT += dt; for (m in men) { m.t += dt; m.shot += dt; m.hitT += dt }; for (c in cases) c.t += dt
        for (c in craft) { val b = c.boat; val q = c.told; c.shot += dt; if (c.burst >= 0f) c.burst += dt; if (c.age < 0f) continue; c.age += dt; val live = c.age < 1.2f
            if (live) { q[2] = Pilot.wrap(q[2] + q[4] * dt); q[0] += (cos(q[2]) * q[3] - sin(q[2]) * q[5]) * dt; q[1] += (sin(q[2]) * q[3] + cos(q[2]) * q[5]) * dt }
            val k = 1f - exp(-dt * 7f); val vx = if (live) (cos(q[2]) * q[3] - sin(q[2]) * q[5]) * dt else 0f; val vy = if (live) (sin(q[2]) * q[3] + cos(q[2]) * q[5]) * dt else 0f
            b.x += vx + (q[0] - b.x - vx) * k; b.y += vy + (q[1] - b.y - vy) * k; b.heading = Pilot.wrap(b.heading + Pilot.wrap(q[2] - b.heading) * k); val was = b.surge; b.surge += ((if (live) q[3] else 0f) - b.surge) * k; b.sway = q[5]; b.yawRate = q[4]; b.time += dt
            // how it lies in the water from how it goes: up by the bow as it gains speed, over in a bend
            val up = (abs(b.surge) / 24f).coerceIn(0f, 1f); b.pitch += ((0.045f * up + ((b.surge - was) / max(1e-3f, dt) * 0.006f).coerceIn(-0.05f, 0.05f) + 0.012f * sin(clock * 0.9f + c.n)) - b.pitch) * min(1f, dt * 4f); b.roll += ((-q[4] * b.surge * 0.016f).coerceIn(-0.3f, 0.3f) + 0.02f * sin(clock * 1.1f + c.n * 2f) - b.roll) * min(1f, dt * 4f); b.z += (0.10f * up - b.z) * min(1f, dt * 3f) }
    }
    /** from now on this phone runs it: from where everything is */
    fun takeOver() { for (c in craft) { c.age = -1f; c.planT = 0f; c.want = null; c.slot = null; c.tie = null; c.pilot.follow(null); if (c.medic) { c.toHosp = men.any { it.does == Does.DOWN && it.by == patrolId(c.n) } && hurtOnes().isEmpty(); c.burst = -1f } }; swapped = craft.any { it.spare }; moved = men.any { m -> m.nature == Nature.CHANGE && craft.any { it.spare && it.n < m.craft } } }

    companion object {
        /** a chase one patrol has ended by itself (core/Armed) goes on as any robbery from the moment they give up: the arrests, the tow, for everybody to see. [looks]: who they are; ([px], [py]): the officer; [mates]: the patrols that came (x, y, heading) */
        fun caught(world: WorldMap, id: Int, seed: Int, model: String, fit: String, x: Float, y: Float, h: Float, looks: List<String>, px: Float, py: Float, mates: List<FloatArray>): Raid {
            val rd = Raid(world, id, seed, x, y); val c = Craft(0, model, false, x, y, h, world); c.fit = fit; c.motor = 0f; c.burst = 20f; rd.tune(c); rd.craft.add(c)
            for ((i, l) in looks.withIndex()) { val m = Man(i, seed xor (i * 7919 + 13), 0, false, Nature.SURRENDER); m.look = l; m.does = Does.HANDS; m.t = 5f - i; m.nerve = -1f; m.yaw = atan2(py - y, px - x); rd.men.add(m) }
            for (q in mates) { val p = Craft(rd.craft.size, "polizia", true, q[0], q[1], q[2], world); rd.tune(p); p.slot = floatArrayOf(q[0], q[1], q[2]); p.set = true; rd.craft.add(p); rd.helped++ }
            rd.stage = Stage.STOPPED; rd.top = 1; rd.said.addAll(listOf("flee", "shots", "burst", "yield")); return rd
        }
        val BOATS = listOf("montauk", "selemar", "barchino", "adriatic", "shadow", "asmarine"); const val NPC = -1; /** so many sit on a patrol's bench */ const val BENCH = 3; const val ARREST_M = 13f; /** the gun is down and the hands are up (core/Surrender) */ const val YIELD_S = 2.6f; private val EYE_D = floatArrayOf(13.5f, 11f, 16f, 9f); private val EYE_A = floatArrayOf(2.2f, 1.7f, 2.7f, 1.2f, 0.7f, 3.14f, 0.1f); private val SIDES = floatArrayOf(1f, -1f)
        /** which way there is most water from (x, y): the same on every phone, from the map alone */
        fun bow(world: WorldMap, x: Float, y: Float): Float { var best = 0f; var top = -1f; for (k in 0 until 36) { val a = k * 0.17453f; var l = 3f; while (l < 140f && world.solid(x + cos(a) * l, y + sin(a) * l) < 0.15f && world.solid(x + cos(a) * l - sin(a) * 2.5f, y + sin(a) * l + cos(a) * 2.5f) < 0.2f && world.solid(x + cos(a) * l + sin(a) * 2.5f, y + sin(a) * l - cos(a) * 2.5f) < 0.2f) l += 3f; if (l > top) { top = l; best = a } }; return best }
        private val RADII = floatArrayOf(11f, 14f, 9f, 18f); private val ALL = Nature.values(); private val SOLO = arrayOf(Nature.FLEE, Nature.CHANGE, Nature.PANIC, Nature.HIDE, Nature.BLUFF, Nature.FIGHT, Nature.SURRENDER)
    }
}
