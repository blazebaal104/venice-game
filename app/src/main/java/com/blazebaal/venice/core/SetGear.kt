// What fishes while you are somewhere else: the net you pay out from the moving boat and the traps you lower on the edge of a
// channel. Set it, leave it under its flag, come back, and haul it in hand over hand; then sort what is in it. Pure logic:
// jobs/FishingRun drives it, core/FishStage has the body and the camera, render/FishingScene draws it.
//
//   OUT     nothing in hand.          LAY    the net runs out over the stern while you drive.
//   WALK    up from the wheel.        DROP   a trap over the side.      HAUL   the rope or the net, one pull after the other.
//   ABOARD  the trap over the rail.   SORT   what is in it, yours to choose.      BACK   to the wheel.
package com.blazebaal.venice.core

import kotlin.math.*

class SetGear(seed: Long = System.nanoTime()) {
    enum class Kind { NET, TRAP }
    enum class Step { OUT, LAY, WALK, DROP, HAUL, ABOARD, SORT, BACK }
    /** one of them in the water: x, y pairs along the net (a trap: one), when, and how whole the net is 0..1 */
    class Piece(val kind: Kind, val xy: FloatArray, val at: Long, var whole: Float = 1f) {
        val n get() = xy.size / 2; val x get() = xy[0]; val y get() = xy[1]; val ex get() = xy[xy.size - 2]; val ey get() = xy[xy.size - 1]
        val length: Float by lazy { var l = 0f; for (i in 1 until n) l += hypot(xy[i * 2] - xy[i * 2 - 2], xy[i * 2 + 1] - xy[i * 2 - 1]); l }
        fun far(px: Float, py: Float) = min(hypot(px - x, py - y), hypot(px - ex, py - ey))
        /** 0 just set .. 1 as full as it gets */
        fun soaked(now: Long) = 1f - exp(-max(0L, now - at) / 1000f / (if (kind == Kind.NET) NET_S else TRAP_S))
        /** a point [m] metres along it, into [o]: x, y, the way it runs */
        fun along(m: Float, o: FloatArray, back: Boolean) {
            var d = (if (back) length - m else m).coerceIn(0f, length); for (i in 1 until n) { val ax = xy[i * 2 - 2]; val ay = xy[i * 2 - 1]; val bx = xy[i * 2]; val by = xy[i * 2 + 1]; val l = hypot(bx - ax, by - ay); if (d <= l || i == n - 1) { val k = (d / max(0.01f, l)).coerceIn(0f, 1f); o[0] = ax + (bx - ax) * k; o[1] = ay + (by - ay) * k; o[2] = atan2(by - ay, bx - ax) + (if (back) PI.toFloat() else 0f); return }; d -= l }
            o[0] = x; o[1] = y; o[2] = 0f
        }
    }
    /** something in it: [at] how far along (0..1) */
    class Item(val c: Fishing.Catch, val at: Float) { var aboard = false }
    sealed class Ev { class Info(val t: String, val good: Boolean = true) : Ev(); class Out(val i: Item) : Ev(); object Pull : Ev(); object Splash : Ev(); object Grip : Ev(); class Kept(val n: Int, val kg: Float, val freed: Int) : Ev(); object Torn : Ev() }

    private val rnd = java.util.Random(seed)
    val set = ArrayList<Piece>()
    @Volatile var step = Step.OUT; private set
    var t = 0f; private set
    val busy get() = step > Step.LAY
    val laying get() = step == Step.LAY
    /** what is being worked at, what came up, weed in it (kg) */
    var piece: Piece? = null; private set; val items = ArrayList<Item>(); var weed = 0f; private set
    private var kind = Kind.TRAP
    val working get() = piece?.kind ?: kind
    // ---- how many you own, how long the net is
    var nets = 1; var traps = 2; var metres = 36f
    fun left(k: Kind) = (if (k == Kind.NET) nets else traps) - set.count { it.kind == k } - (if (step == Step.LAY && k == Kind.NET || step == Step.DROP && k == Kind.TRAP) 1 else 0)

    // ---- the net going out
    private val run = ArrayList<Float>(); var out = 0f; private set
    /** metres of net run out so far, for the screen; the line itself */
    val line: List<Float> get() = run
    // ---- the hauling: pulls done and to do, the one under way 0..1, which hand, the ones asked for, how fast you are
    var pulls = 0; private set; var need = 1; private set; var pull = 1f; private set; var hand = 0; private set; private var asked = 0; private var pace = 0.8f; private var beat = 0f
    val done get() = ((pulls - 1 + pull) / need).coerceIn(0f, 1f)
    /** 0 light .. 1 it hardly comes */
    var load = 0f; private set
    /** hauled from its far end */ val reversed get() = back
    private var back = false; private val q = FloatArray(3); private var sx = 0f; private var sy = 0f; private var sh = 0f
    /** where the boat lies while you work */
    var bx = 0f; private set; var by = 0f; private set; var bh = 0f; private set
    /** where on the boat the net comes up (its frame): along it, and out from the middle */
    var railX = 0f; var railY = 1.2f; private var depth = 3f

    private fun go(s: Step) { step = s; t = 0f }
    private fun hypot(a: Float, b: Float) = sqrt(a * a + b * b)
    private fun sm(u: Float): Float { val c = u.coerceIn(0f, 1f); return c * c * (3f - 2f * c) }
    private fun wrap(a: Float): Float { var x = a; val p = PI.toFloat(); while (x > p) x -= 2 * p; while (x < -p) x += 2 * p; return x }

    /** the nearest one within reach of the boat */
    fun near(x: Float, y: Float) = set.filter { it.far(x, y) < REACH }.minByOrNull { it.far(x, y) }

    // ---- what the player does
    fun lay(x: Float, y: Float, ev: MutableList<Ev>): Boolean { if (step != Step.OUT || left(Kind.NET) <= 0) return false; run.clear(); run.add(x); run.add(y); out = 0f; go(Step.LAY); ev.add(Ev.Splash); return true }
    /** enough: the other end over the side */
    fun endNet(now: Long, ev: MutableList<Ev>) { if (step != Step.LAY) return; go(Step.OUT); if (out < 12f) { run.clear(); ev.add(Ev.Info("Troppo corta: la rete torna a bordo", false)); return }; set.add(Piece(Kind.NET, run.toFloatArray(), now)); run.clear(); ev.add(Ev.Splash); ev.add(Ev.Info("Rete calata: ${out.toInt()} metri. Torna tra qualche minuto")) }
    fun drop(x: Float, y: Float, h: Float, d: Float): Boolean { if (step != Step.OUT || left(Kind.TRAP) <= 0) return false; piece = null; kind = Kind.TRAP; depth = d; hold(x, y, h); go(Step.WALK); return true }
    fun haul(x: Float, y: Float, h: Float, d: Float, now: Long, hour: Int, month: Int, zone: FishData.Zone?): Boolean {
        if (step != Step.OUT) return false; val p = near(x, y) ?: return false
        piece = p; kind = p.kind; depth = d; hold(x, y, h); back = p.kind == Kind.NET && hypot(x - p.ex, y - p.ey) < hypot(x - p.x, y - p.y); fill(p, now, hour, month, zone)
        need = max(3, if (p.kind == Kind.NET) (p.length / STEP).roundToInt() else (d / 0.75f).roundToInt()); pulls = 0; pull = 1f; hand = 0; asked = 0; load = 0.2f; go(Step.WALK); return true
    }
    private fun hold(x: Float, y: Float, h: Float) { sx = x; sy = y; sh = h; bx = x; by = y; bh = h }
    /** TIRA: one more pull; on the beat, as the hand comes back, they come easier */
    fun tug() { if (step == Step.HAUL && asked < 2) { asked++; if (pull > 0.72f) beat = min(1f, beat + 0.25f) else beat = max(0f, beat - 0.10f) } }
    /** all that may be kept goes on ice ([all]: the rest too); returns what is to go in the box */
    fun sort(all: Boolean, room: Float, ev: MutableList<Ev>): List<Fishing.Catch> {
        if (step != Step.SORT) return emptyList(); var kg = 0f; var freed = 0; val o = ArrayList<Fishing.Catch>()
        for (i in items.sortedByDescending { it.c.sp.eurKg * it.c.kg }) { val c = i.c; if (c.sp.junk) continue; if (c.banned && !all || kg + c.kg > room) { freed++; continue }; o.add(c); kg += c.kg }
        ev.add(Ev.Kept(o.size, kg, freed)); piece = null; items.clear(); go(Step.BACK); return o
    }
    /** rubbish that came up with it */
    fun rubbish() = items.count { it.c.sp.junk }
    fun abort() { if (step == Step.LAY) run.clear(); if (busy) items.clear(); piece = null; go(Step.OUT) }

    private fun fill(p: Piece, now: Long, hour: Int, month: Int, zone: FishData.Zone?) {
        items.clear(); val z = zone ?: FishData.zones.minByOrNull { hypot(it.x - p.x, it.y - p.y) } ?: return; val near = hypot(z.x - p.x, z.y - p.y) < z.rMax * 1.6f
        val pool = (if (p.kind == Kind.NET) z.weights.filter { FishData.sp(it.first).shape.let { s -> s == "fish" || s == "flat" || s == "cuttle" } } else z.weights.filter { it.first in TRAPPED } + listOf("go" to 1.5f, "moeca" to 1f)).ifEmpty { z.weights }
        val life = pool.sumOf { (id, w) -> (w * FishData.sp(id).activity(hour, month)).toDouble() }.toFloat() / max(0.1f, pool.sumOf { it.second.toDouble() }.toFloat())
        val full = (if (p.kind == Kind.NET) 7f * p.length / 36f else 3.4f) * (if (near) 1f else 0.35f) * (0.5f + 0.5f * life) * (0.35f + 0.65f * p.whole); val n = (full * p.soaked(now) * (0.75f + 0.5f * rnd.nextFloat())).roundToInt()
        repeat(n) {
            var r = rnd.nextFloat() * pool.sumOf { (id, w) -> (w * FishData.sp(id).activity(hour, month)).toDouble() }.toFloat(); var s = FishData.sp(pool.last().first); for ((id, w) in pool) { r -= w * FishData.sp(id).activity(hour, month); if (r <= 0f) { s = FishData.sp(id); break } }
            val u = rnd.nextFloat(); val cm = ((s.minCm + (s.maxCm - s.minCm) * (0.03f + 0.62f * u * u)) * 10f).roundToInt() / 10f
            // what hangs there for hours isn't what comes off a hook
            val old = (now - p.at) / 3_600_000f; items.add(Item(Fishing.Catch(s, cm, max(1f, s.grams(cm)).roundToInt() / 1000f, now, z.id, (3 - old.toInt()).coerceIn(1, 3)), 0.12f + 0.86f * rnd.nextFloat()))
        }
        if (FishData.junk.isNotEmpty() && p.soaked(now) > 0.2f && rnd.nextFloat() < 0.22f) { val s = FishData.junk[rnd.nextInt(FishData.junk.size)]; items.add(Item(Fishing.Catch(s, s.maxCm, s.grams(s.maxCm) / 1000f, now, z.id), 0.15f + 0.8f * rnd.nextFloat())) }
        items.sortBy { it.at }; weed = (if (p.kind == Kind.NET) 2.2f else 0.4f) * p.soaked(now) * (0.4f + rnd.nextFloat())
    }

    /** once a frame. [x], [y], [h], [v]: the boat as it is (m/s) */
    fun update(dt: Float, x: Float, y: Float, h: Float, v: Float, now: Long, ev: MutableList<Ev>) {
        val was = t; t += dt; beat = max(0f, beat - dt * 0.12f)
        when (step) {
            Step.OUT -> for (p in set) if (p.kind == Kind.NET && v > 2.2f && p.whole > 0.2f && over(p, x, y)) { p.whole = max(0.2f, p.whole - dt * 0.8f); if (p.whole <= 0.65f && p.whole + dt * 0.8f > 0.65f) ev.add(Ev.Torn) }
            Step.LAY -> {
                val lx = run[run.size - 2]; val ly = run[run.size - 1]; val sx = x - cos(h) * 2.6f; val sy = y - sin(h) * 2.6f; val d = hypot(sx - lx, sy - ly)
                if (d > 1.5f) { if (run.size == 2) { run[0] = sx; run[1] = sy; run.add(sx); run.add(sy) } else { out += d; run.add(sx); run.add(sy) } }
                if (v > 5.2f) { ev.add(Ev.Info("Troppo veloce: la rete si aggroviglia. Vai piano", false)); go(Step.OUT); run.clear() } else if (out >= metres) endNet(now, ev)
            }
            Step.WALK -> { if (piece?.kind == Kind.NET) follow(sm(t / WALK_S)); if (t >= WALK_S) go(if (piece == null) Step.DROP else Step.HAUL) }
            Step.DROP -> { if (was < 0.9f && t >= 0.9f) ev.add(Ev.Grip); if (was < FALLS && t >= FALLS) { ev.add(Ev.Splash); val c = cos(bh); val s = sin(bh); set.add(Piece(Kind.TRAP, floatArrayOf(bx + c * railX - s * (railY + 0.5f), by + s * railX + c * (railY + 0.5f)), now)) }; if (t >= DROP_S) go(Step.BACK) }
            Step.HAUL -> {
                val hang = items.count { !it.aboard }; val w = (0.15f + 0.05f * hang + 0.10f * weed * (1f - done)).coerceIn(0f, 1f); load += (w - load) * min(1f, dt * 2f)
                pace = (1.25f + 0.9f * beat) * (1f - 0.35f * load)
                if (pull < 1f) { pull = min(1f, pull + dt * pace) } else if (asked > 0) { if (pulls >= need) { asked = 0 } else { asked--; pulls++; pull = 0f; hand = 1 - hand; ev.add(Ev.Pull) } }
                for (i in items) if (!i.aboard && done >= i.at && working == Kind.NET) { i.aboard = true; ev.add(Ev.Out(i)) }
                follow(1f); if (pulls >= need && pull >= 1f) { if (working == Kind.TRAP) go(Step.ABOARD) else over() }
            }
            Step.ABOARD -> { if (was < 0.5f && t >= 0.5f) ev.add(Ev.Splash); if (was < 1.9f && t >= 1.9f) ev.add(Ev.Grip); if (t >= ABOARD_S) { for (i in items) { i.aboard = true }; over() } }
            Step.SORT -> { }
            Step.BACK -> if (t >= WALK_S) { go(Step.OUT) }
        }
    }
    private fun over() { piece?.let { set.remove(it) }; go(Step.SORT) }
    private fun over(p: Piece, x: Float, y: Float): Boolean { for (i in 1 until p.n) { val ax = p.xy[i * 2 - 2]; val ay = p.xy[i * 2 - 1]; val dx = p.xy[i * 2] - ax; val dy = p.xy[i * 2 + 1] - ay; val l = dx * dx + dy * dy; val k = (((x - ax) * dx + (y - ay) * dy) / max(0.01f, l)).coerceIn(0f, 1f); if (hypot(ax + dx * k - x, ay + dy * k - y) < 1.4f) return true }; return false }
    /** the boat goes along the net as it comes in, the net at the rail beside you; [k] 0..1 how far it is there already */
    private fun follow(k: Float) {
        val p = piece ?: return; if (p.kind != Kind.NET) return
        p.along(done * p.length * (if (step == Step.HAUL) 1f else 0f), q, back); val c = cos(q[2]); val s = sin(q[2])
        val tx = q[0] - (c * railX - s * (railY + 0.35f)); val ty = q[1] - (s * railX + c * (railY + 0.35f)); val e = if (step == Step.HAUL) 0.08f else 1f
        if (step == Step.HAUL) { bx += (tx - bx) * e; by += (ty - by) * e; bh += wrap(q[2] - bh) * e } else { bx = sx + (tx - sx) * k; by = sy + (ty - sy) * k; bh = sh + wrap(q[2] - sh) * k }
    }

    // ---- the save
    fun saveText() = buildString { for (p in set) append("g|${p.kind.name}|${p.at}|${p.whole}|${p.xy.joinToString(",") { ((it * 10f).roundToInt() / 10f).toString() }}\n") }
    fun load(line: String) { val p = line.split("|"); if (p.size < 5 || p[0] != "g") return; try { val xy = p[4].split(",").map { it.toFloat() }.toFloatArray(); if (xy.size >= 2 && xy.size % 2 == 0) set.add(Piece(Kind.valueOf(p[1]), xy, p[2].toLong(), p[3].toFloat())) } catch (e: Exception) { } }

    companion object {
        /** seconds for two thirds of what it can hold; metres of net a pull; how near its flag you must be */
        const val NET_S = 260f; const val TRAP_S = 330f; const val STEP = 1.5f; const val REACH = 9f
        const val WALK_S = 3.0f; const val DROP_S = 5.2f; const val FALLS = 3.1f; const val ABOARD_S = 3.4f
        private val TRAPPED = setOf("go", "bisato", "moeca", "sepa", "canocia", "passera", "sfogio")
    }
}
