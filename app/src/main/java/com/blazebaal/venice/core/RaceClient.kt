// The phone's side of a race: what the room's referee says (tools/play/race.js has the words), who is where, and the money, which is moved once and only once
// whatever happens to the link or to the phone. Pure: jobs/RaceRun ties it to the game, the tests to a made-up room. [SoloReferee] says the same things for one
// boat alone, on the phone itself: trying a course out needs no server (and pays nothing).
package com.blazebaal.venice.core

import kotlin.math.*

/** one in a race, as the referee knows him */
class Racer(val seat: Int, val name: String, val boat: String, val top: Int, val ready: Boolean, val slot: Int, var done: Int, /** ms after the start at his last gate */ var ms: Int, var pen: Int, /** why he is out, "" he isn't */ var out: String, /** his time, penalties and all; 0 not there yet */ val end: Int, val place: Int, val tag: String) {
    /** metres to his next gate */ var left = 0; /** how nearly the police have him */ var held = 0f; /** full throttle, before the start */ var gas = false; val racing get() = out.isEmpty() && end == 0
}
class RaceInfo(val id: String, val routeId: String, val fee: Long, val private: Boolean, val state: Int, /** the room's clock */ val startAt: Double, val n: Int, val waitUntil: Double, val next: String, val host: Int, val men: List<Racer>) {
    /** the line-up's film begins; full throttle by then (room's clock; 0 not said yet) */ var showAt = 0.0; var gasBy = 0.0
    val route get() = RaceRoute.of(routeId); val lobby get() = state == LOBBY; val counting get() = state == COUNT; val running get() = state == RACE; val over get() = state == DONE
    /** on the water, or about to be */ val live get() = state == COUNT || state == RACE
    fun prize(place: Int): Long { val r = route ?: return 0L; return r.prize(fee, place, max(1, if (lobby) men.size else n)) }
    companion object { const val LOBBY = 0; const val COUNT = 1; const val RACE = 2; const val DONE = 3
        fun read(f: List<String>): RaceInfo? = try { RaceInfo(f[1], f[2], f[3].toLong(), f[4] == "1", f[5].toInt(), f[6].toDouble(), f[7].toInt(), f[8].toDouble(), f[9], f[10].toInt(), f.drop(11).map { l -> val q = l.split('|'); Racer(q[0].toInt(), q[1], q[2], q[3].toInt(), q[4] == "1", q[5].toInt(), q[6].toInt(), q[7].toInt(), q[8].toInt(), if (q[9] == "-") "" else q[9], q[10].toInt(), q[11].toInt(), q[12]) }) } catch (e: Exception) { null } }
}

/** fees paid and prizes had. A race is paid for once and settled once: its number is remembered, whatever comes twice */
class RaceLedger(saved: String?, private val wallet: Wallet, private val keep: (String) -> Unit) {
    interface Wallet { fun cents(): Long; fun take(c: Long): Boolean; fun give(c: Long); /** as much of it as there is */ fun fine(c: Long) }
    class Open(val id: String, val fee: Long, val room: String)
    private val open = LinkedHashMap<String, Open>(); private val closed = LinkedHashSet<String>()
    init { saved?.split('#')?.let { q -> q.getOrNull(0)?.split(';')?.forEach { l -> val p = l.split(','); if (p.size == 3) open[p[0]] = Open(p[0], p[1].toLongOrNull() ?: 0L, p[2]) }; q.getOrNull(1)?.split(',')?.filter { it.isNotEmpty() }?.let { closed.addAll(it) } } }
    private fun save() = keep(open.values.joinToString(";") { "${it.id},${it.fee},${it.room}" } + "#" + closed.joinToString(","))
    val pending: List<Open> get() = open.values.toList(); fun has(id: String) = id in open; fun settled(id: String) = id in closed
    /** the race is on: its fee. False: there isn't enough (nothing taken) */
    fun enter(id: String, fee: Long, room: String): Boolean { if (id in open || id in closed) return true; if (fee > 0 && !wallet.take(fee)) return false; open[id] = Open(id, max(0L, fee), room); save(); return true }
    /** what it came to. Returns the change in cents, null when it was settled before (or never entered: nothing comes from nowhere, but for the police's share) */
    fun settle(id: String, prize: Long, fine: Long, void: Boolean, share: Boolean = false): Long? {
        if (id in closed) return null; val o = open.remove(id); if (o == null && !share) return null
        closed.add(id); while (closed.size > 80) closed.remove(closed.first()); save()
        if (void) { val f = o?.fee ?: 0L; if (f > 0) wallet.give(f); return f }
        if (prize > 0) wallet.give(prize); if (fine > 0) wallet.fine(fine); return prize - fine
    }
}

class RaceResult(val race: String, val place: Int, val prize: Long, val fine: Long, val ms: Int, val void: Boolean)
class RaceInvite(val race: String, val routeId: String, val from: String, val fee: Long, /** in another lagoon: which, "" here */ val room: String)

class RaceClient(/** 16 hex figures, this phone's own for ever */ val key: String, private val ledger: RaceLedger, /** to the referee */ val say: (String) -> Unit) {
    val races = LinkedHashMap<String, RaceInfo>(); private val tag = key.take(6)
    /** the referee is there (an older server has none) */ var ready = false; private set; /** there is one, but it has other rules: the server is still to be updated */ var old = false; private set
    /** a new lobby was asked for while others still race: it comes when they are home */ var waiting = false; private set
    /** which room this link is to, for the fees */ var room = ""
    /** the race I am in, "" none */ var mine = ""; private set
    val race: RaceInfo? get() = races[mine]; val me: Racer? get() = race?.let { me(it) }; fun me(r: RaceInfo) = r.men.firstOrNull { it.tag == tag }
    // ---- what the game is told, once each (it takes them out)
    val results = ArrayDeque<RaceResult>(); var invite: RaceInvite? = null; var refused = ""; var placeAt: FloatArray? = null; /** a gate of mine: its number, ms */ val passed = ArrayDeque<IntArray>(); var missed = 0; val news = ArrayDeque<Pair<Int, String>>()
    val best = HashMap<String, List<Triple<String, String, Int>>>()
    /** when everybody was at each gate, ms: slot -> gate number -> ms */ private val at = HashMap<Int, IntArray>(); private var atRace = ""

    /** a new link: who I am */
    fun hello(room: String, code: String, name: String, boat: String, air: Float, topKmh: Int) { this.room = room; ready = false; waiting = false; races.clear(); mine = ""; say("me\t$key\t$code\t${clean(name)}\t$boat\t${"%.2f".format(java.util.Locale.US, air)}\t$topKmh\t2") }
    fun lost() { ready = false }
    private fun clean(s: String) = s.replace(Regex("[\\t\\n\\r|:]"), " ").take(24)
    fun create(route: String, paid: Boolean, private: Boolean) = say("new\t$route\t${if (paid) 1 else 0}\t${if (private) 1 else 0}")
    fun join(id: String) = say("join\t$id"); fun ready(on: Boolean) = say("ready\t${if (on) 1 else 0}"); fun again() { race?.let { say("again\t${it.id}") } }
    fun watch() = say("watch"); fun gas() = say("gas"); fun route(id: String, paid: Boolean) = say("route\t$id\t${if (paid) 1 else 0}")
    fun leave() { waiting = false; if (mine.isEmpty()) return; say("leave"); mine = "" }

    fun hear(text: String) {
        val f = text.split('\t')
        try { when (f[0]) {
            "hi" -> { old = (f.getOrNull(1)?.toIntOrNull() ?: 1) < 2; ready = !old; for (o in ledger.pending) if (o.room == room) say("ask\t${o.id}") }
            "race" -> { val r = RaceInfo.read(f) ?: return; val old = races[r.id]; races[r.id] = r; if (old != null && old.live) { r.showAt = old.showAt; r.gasBy = old.gasBy }; val m = me(r)
                if (old != null) for (q in r.men) old.men.firstOrNull { it.tag == q.tag }?.let { q.left = it.left; q.held = it.held; q.gas = it.gas && r.live }
                if (m != null && (m.seat != 0 || r.over)) { if (mine != r.id && !(r.over && mine.isNotEmpty())) mine = r.id } else if (mine == r.id) mine = ""
                if (mine == r.id && atRace != r.id) { waiting = false; atRace = r.id; at.clear() }
                // the countdown runs: now it costs what it costs
                if (m != null && r.live && m.racing && !ledger.has(r.id) && !ledger.settled(r.id) && !r.id.startsWith("solo") && !ledger.enter(r.id, r.fee, room)) { refused = "soldi"; leave() } }
            "gone" -> { races.remove(f[1]); if (mine == f[1]) mine = "" }
            "show" -> races[f[1]]?.let { it.showAt = f[2].toDouble(); it.gasBy = f[3].toDouble() }
            "gas" -> races[f[1]]?.men?.firstOrNull { it.slot == f[2].toInt() }?.gas = true
            "wait" -> waiting = true
            "pass" -> { val r = races[f[1]] ?: return; val s = f[2].toInt(); val k = f[3].toInt(); val ms = f[4].toInt(); r.men.firstOrNull { it.slot == s }?.let { it.done = k; it.ms = ms }
                if (r.id == mine) { at.getOrPut(s) { IntArray((r.route?.total ?: 0) + 2) }.let { if (k < it.size) it[k] = max(1, ms) }; if (me(r)?.slot == s) passed.addLast(intArrayOf(k, ms)) } }
            "pos" -> { val r = races[f[1]] ?: return; for (l in f.drop(2)) { val q = l.split(':'); val s = q[0].toInt(); r.men.firstOrNull { it.slot == s }?.let { it.done = max(it.done, q[1].toInt()); it.left = q[2].toInt() } } }
            "pen" -> { val r = races[f[1]] ?: return; val s = f[2].toInt(); r.men.firstOrNull { it.slot == s }?.let { it.pen = f[3].toInt() }; if (r.id == mine) news.addLast(s to "ripresa") }
            "miss" -> missed = f[1].toInt()
            "place" -> placeAt = floatArrayOf(f[1].toFloat(), f[2].toFloat(), f[3].toFloat())
            "out" -> { val r = races[f[1]] ?: return; val s = f[2].toInt(); r.men.firstOrNull { it.slot == s }?.let { it.out = f[3] }; if (r.id == mine) news.addLast(s to f[3]) }
            "catch" -> races[f[1]]?.men?.firstOrNull { it.slot == f[2].toInt() }?.let { it.held = f[3].toFloat() }
            "result" -> { val q = RaceResult(f[1], f[2].toInt(), f[3].toLong(), f[4].toLong(), f[5].toInt(), f[6] == "1"); if (q.race.startsWith("solo")) { results.addLast(q); return }; val d = ledger.settle(q.race, q.prize, q.fine, q.void, share = '-' in q.race); if (!q.void || ledger.settled(q.race)) say("got\t${q.race}"); if (d != null && (!q.void || d > 0)) results.addLast(q) }
            "invited" -> invite = RaceInvite(f[1], f[2], f[3], f[4].toLong(), f.getOrElse(5) { "" })
            "rec" -> best[f[1]] = f.drop(2).map { val q = it.split('|'); Triple(q[0], q[1], q[2].toInt()) }
            "no" -> refused = f[1]
        } } catch (e: IndexOutOfBoundsException) { } catch (e: NumberFormatException) { }          // (a newer server's words: not for this version)
    }

    /** the order on the water: who is home by his time, then by gates passed and how near the next one is; out at the end */
    fun order(r: RaceInfo): List<Racer> = r.men.filter { it.slot >= 0 || r.lobby }.sortedWith(compareBy<Racer> { if (it.end > 0) 0 else if (it.out.isEmpty()) 1 else 2 }.thenBy { if (it.end > 0) it.end else 0 }.thenByDescending { it.done }.thenBy { it.left })
    fun placeOf(r: RaceInfo, m: Racer) = order(r).indexOf(m) + 1
    /** seconds [b] was behind [a] at the last gate both have passed; NaN: none yet */
    fun gap(a: Racer, b: Racer): Float { val x = at[a.slot] ?: return Float.NaN; val y = at[b.slot] ?: return Float.NaN; for (k in min(a.done, b.done) downTo 1) if (k < x.size && k < y.size && x[k] > 0 && y[k] > 0) return (y[k] + b.pen - x[k] - a.pen) / 1000f; return Float.NaN }
}

object RaceGate {
    /** what is seen counts: with half the boat inside the light it is through (tools/play/race.js GATE_MORE) */ const val MORE = 1f
    /** the share of the way (ax, ay) -> (bx, by) at which it goes forwards through [g]; -1: it doesn't */
    fun through(g: FloatArray, ax: Float, ay: Float, bx: Float, by: Float, more: Float): Float {
        val c = cos(g[2]); val s = sin(g[2]); val a = (ax - g[0]) * c + (ay - g[1]) * s; val b = (bx - g[0]) * c + (by - g[1]) * s; if (!(a < 0f && b >= 0f)) return -1f
        val f = a / (a - b); val x = ax + (bx - ax) * f - g[0]; val y = ay + (by - ay) * f - g[1]; return if (abs(-x * s + y * c) <= g[3] + more) f else -1f
    }
}

/** the referee on the phone itself, for whoever races without a room: alone against the clock, or with [rivals] (core/RaceRivals). The same words and rules as the room's; no fees */
class SoloReferee(val route: RaceRoute, private val key: String, private val name: String, private val boat: String, private val top: Int, val rivals: List<RaceRival>, private val now: () -> Double, private val tell: (String) -> Unit) {
    private class Man(val seat: Int, val name: String, val boat: String, val top: Int, val slot: Int, val tag: String) { var k = 0; var ms = 0; var pen = 0; var out = ""; var end = 0; var place = 0; var left = 0 }
    val id = "solo${(System.nanoTime() and 0xffffff).toString(36)}"; private var state = RaceInfo.COUNT; var startAt = 0.0; private set; private var showAt = 0.0; private var gasBy = 0.0; private var gassed = false
    private val me = Man(1, name, boat, top, rivals.size.let { n -> if (n == 0) 0 else (name.hashCode() and 0xff) % min(3, n + 1) }, key.take(6)); private val men = listOf(me) + rivals.mapIndexed { i, r -> Man(RaceRival.SEAT + i, r.name, r.boat, r.top, i + (if (i >= me.slot) 1 else 0), "npc${100 + i}") }
    private var px = Float.NaN; private var py = 0f; private var pt = 0.0; private var posAt = 0.0; private var backAt = 0.0; private var missAt = 0.0; private var firstAt = 0.0
    val over get() = state == RaceInfo.DONE; val slot get() = me.slot
    init { rivals.forEachIndexed { i, r -> r.stand(men[i + 1].slot) }; line() }
    private fun line() = tell("race\t$id\t${route.id}\t0\t0\t$state\t${startAt.toLong()}\t${men.size}\t0\t\t1\t" + men.joinToString("\t") { "${it.seat}|${it.name}|${it.boat}|${it.top}|1|${it.slot}|${it.k}|${it.ms}|${it.pen}|${it.out.ifEmpty { "-" }}|${it.end}|${it.place}|${it.tag}" })
    /** everybody is where he belongs and the water is loaded: the film can begin */
    fun begin() { if (showAt != 0.0) return; showAt = now() + 200.0; gasBy = showAt + SHOW_MS + GAS_MS; tell("show\t$id\t${showAt.toLong()}\t${gasBy.toLong()}") }
    /** the film was skipped: nobody else is waiting for it */ fun skip() { if (showAt != 0.0 && now() < showAt + SHOW_MS - 1700) { showAt = now() - SHOW_MS + 1700; gasBy = showAt + SHOW_MS + GAS_MS; tell("show\t$id\t${showAt.toLong()}\t${gasBy.toLong()}") } }
    fun hear(t: String) { when (t.substringBefore('\t')) { "leave" -> { if (!over) { me.out = "ritirato"; state = RaceInfo.DONE }; tell("gone\t$id") }; "back" -> back(); "gas" -> if (!gassed && showAt != 0.0) { gassed = true; tell("gas\t$id\t${me.slot}") } } }
    private fun back() { val t = now(); if (over || me.end > 0) return; if (state == RaceInfo.COUNT) { val g = route.grid[me.slot]; px = Float.NaN; tell("place\t${g[0]}\t${g[1]}\t${g[2]}\t${me.pen}"); return }; if (t < backAt + 2500) return; backAt = t; me.pen += 5000; px = Float.NaN
        val g = if (me.k == 0) route.grid[me.slot] else route.gates[me.k % route.gates.size]; val on = if (me.k > 0) 3f else 0f; tell("place\t${g[0] + cos(g[2]) * on}\t${g[1] + sin(g[2]) * on}\t${g[2]}\t${me.pen}"); tell("pen\t$id\t${me.slot}\t${me.pen}\tripresa dalla porta") }
    private fun pass(m: Man, at: Double) { m.k++; m.ms = (at - startAt).toInt(); tell("pass\t$id\t${m.slot}\t${m.k}\t${m.ms}"); if (m.k >= route.total) { m.end = m.ms + m.pen; if (firstAt == 0.0) firstAt = at; line() } }
    fun step(x: Float, y: Float, v: Float) {
        val t = now(); if (over || showAt == 0.0) return
        if (state == RaceInfo.COUNT) { if (startAt == 0.0) { if (t > showAt + SHOW_MS) { for ((i, r) in rivals.withIndex()) if (!men[i + 1].let { q -> r.gas.also { g -> if (!g && t > showAt + SHOW_MS + r.late) { r.gas = true; tell("gas\t$id\t${q.slot}") } } }) Unit; if (t >= gasBy || gassed && rivals.all { it.gas }) { startAt = t + THREE_MS; line() } } }
            px = x; py = y; pt = t; if (startAt == 0.0 || t < startAt) return; state = RaceInfo.RACE; line() }
        val dt = ((t - pt) / 1000.0).toFloat()
        if (me.end == 0 && me.out.isEmpty()) {
            if (!px.isNaN() && hypot(x - px, y - py) < 75f * dt + 9f) { for (q in 0 until 3) { if (me.k >= route.total) break; val f = RaceGate.through(route.gate(me.k), px, py, x, y, RaceGate.MORE); if (f < 0f) break; pass(me, pt + (t - pt) * f) }
                if (me.end == 0 && t > missAt + 4000) for (j in 1..2) if (me.k + j < route.total && RaceGate.through(route.gate(me.k + j), px, py, x, y, RaceGate.MORE) >= 0f) { missAt = t; tell("miss\t${me.k + 1}"); break } }
            if (me.end == 0) { val g = route.gate(me.k); me.left = hypot(g[0] - x, g[1] - y).toInt() } }
        // the others: at a phone's stutter in small steps, like everything that moves
        val mine = route.gateS(me.k) - me.left; var left = dt.coerceAtMost(2f); while (left > 0f && rivals.isNotEmpty()) { val d = min(0.05f, left); left -= d
            for ((i, r) in rivals.withIndex()) { val m = men[i + 1]; r.step(d, if (me.end > 0) Float.NaN else mine, x, y, v, rivals); if (m.end == 0) { while (m.k < route.total && r.s >= route.gateS(m.k)) pass(m, t - left * 1000.0); if (m.end == 0) m.left = (route.gateS(m.k) - r.s).toInt() } } }
        px = x; py = y; pt = t
        if (firstAt > 0.0 && t - firstAt > max(45_000.0, (firstAt - startAt) * 0.4)) for (m in men) if (m.end == 0 && m.out.isEmpty()) { m.out = "fuori tempo"; tell("out\t$id\t${m.slot}\t${m.out}") }
        // over when I am home (the others' times are what they would be: nobody has to wait for them)
        if (me.end > 0 || me.out.isNotEmpty()) { for ((i, r) in rivals.withIndex()) { val m = men[i + 1]; if (m.end == 0 && m.out.isEmpty()) { m.ms = (t - startAt).toInt() + (r.rest() * 1000f).toInt(); m.end = m.ms; m.k = route.total } }
            men.filter { it.end > 0 }.sortedBy { it.end }.forEachIndexed { i, m -> m.place = i + 1 }; state = RaceInfo.DONE; line(); tell("result\t$id\t${me.place}\t${if (rivals.isEmpty() || me.place == 0) 0 else route.prize(0, me.place, men.size) / 1000L * 500L}\t0\t${me.end}\t0"); return }
        if (t > posAt + 250) { posAt = t; tell("pos\t$id\t" + men.joinToString("\t") { "${it.slot}:${it.k}:${it.left}" }) }
    }
    companion object { const val SHOW_MS = 9000.0; const val GAS_MS = 10_000.0; const val THREE_MS = 3400.0 }
}

/** the water the races have for themselves: what the traffic, the vaporetti and the scene ask */
object RaceWater {
    /** the courses being raced on, or about to be */ @Volatile var courses: List<RaceRoute> = emptyList()
    /** towers, buoys' floats and the marks where one signs up, as [Obstacles]' boxes */ @Volatile var solid: List<FloatArray> = emptyList()
    fun closed(x: Float, y: Float, pad: Float): Boolean { val l = courses; for (i in l.indices) if (l[i].closed(x, y, pad)) return true; return false }
    fun onCourse(x: Float, y: Float, pad: Float): Boolean { val l = courses; for (i in l.indices) if (l[i].onCourse(x, y, pad)) return true; return false }
    /** may the traffic take the way [r]? Not over a course; whoever is on one already may go on until he is off it, and not back */
    fun allows(r: FloatArray, pad: Float = 15f): Boolean {
        if (courses.isEmpty()) return true; var out = !onCourse(r[0], r[1], pad); if (r.size < 4) return true
        for (i in 0 until r.size / 2 - 1) { val dx = r[i * 2 + 2] - r[i * 2]; val dy = r[i * 2 + 3] - r[i * 2 + 1]; val n = max(1, (hypot(dx, dy) / 7f).toInt()); for (q in 1..n) { val on = onCourse(r[i * 2] + dx * q / n, r[i * 2 + 1] + dy * q / n, pad); if (on && out) return false; if (!on) out = true } }
        return out
    }
}
