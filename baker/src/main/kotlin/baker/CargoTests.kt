// The cargo job's tests (core/Cargo*): called by LogicTests.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private class Wrong(m: String) : Exception(m)
private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Wrong(m()) }

fun cargoTests(assets: File, world: WorldMap): List<Pair<String, () -> String>> {
    val tests = ArrayList<Pair<String, () -> String>>()
    fun test(n: String, b: () -> String) { tests.add(n to b) }
    fun setup() { JobRules.parse(File(assets, "jobs/jobs.txt").readText()); Cargo.parse(File(assets, "jobs/cargo.txt").readText()) }
    val points by lazy { CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world).filter { it.kind == 1 || CallPoint.usable(it, world) } }
    test("cargo quays: depots and drops with room to work, a way between them for the boat") {
        setup(); val room = CargoRoom(world); val ok = points.filter { it.kind == 0 && room.ok(it) }; need(ok.size > 120) { "only ${ok.size} quays" }
        for (d in Cargo.depots) { val b = Cargo.berth(d, points) { room.ok(it) } ?: throw Wrong(d.name + ": no berth"); need(hypot(b.x - d.x, b.y - d.y) < 5f) { d.name + " is at ${b.x},${b.y}" } }
        val pl = RoutePlanner(world); val rnd = java.util.Random(3); val r = JobRules.boats.getValue("merci"); var n = 0; var tall = 0; var sum = 0f; var secs = 0f; val seen = HashSet<String>()
        for (d in Cargo.depots) for (lv in listOf(0, 5)) {
            val b = Cargo.berth(d, points) { room.ok(it) }!!; val o = Cargo.orders(b, 700f, points, { room.ok(it) }, pl, rnd, lv, 0)
            need(o.size >= 2) { "${d.name}: only ${o.size} orders" }
            for (q in o) {
                n++; seen.add(q.load.id); need(q.kg <= Cargo.capacity(lv) && q.run in 300f..3501f) { "${q.load.id} ${q.kg} kg ${q.run} m" }
                if (q.tall) tall++; val w = pl.routeFit(b.cx, b.cy, q.to.cx, q.to.cy, r.beam, Cargo.air(r.air, q.top))!!
                need(RouteFit.problem(w, world, r.beam, Cargo.air(r.air, q.top), Obstacles.headroom) == null) { "${q.load.id} does not fit to ${q.to.name}" }
                sum += q.pay; secs += JobRules.parSeconds("merci", q.toA + q.run, 2f * (Cargo.handling(q.items) + 18f))
            }
        }
        val h = sum / secs * 3600f; need(abs(h / JobRules.eurHour - 1f) < 0.15f) { "$h euro an hour against ${JobRules.eurHour}" }
        "${ok.size} quays, $n orders ($tall tall, ${seen.size} kinds of load), € ${(sum / n).toInt()} each, € ${h.toInt()} an hour"
    }
    fun overlaps(h: CargoHold): String? { for (i in h.pieces.indices) for (j in i + 1 until h.pieces.size) { val a = h.pieces[i]; val b = h.pieces[j]; val ox = a.hl + b.hl - abs(a.x - b.x); val oy = a.hw + b.hw - abs(a.y - b.y); val oz = min(a.z + a.kind.h, b.z + b.kind.h) - max(a.z, b.z); if (ox > 0.02f && oy > 0.02f && oz > 0.02f) return "${a.kind.id} in ${b.kind.id}" }; return null }
    test("cargo hold: every load fits, balanced; it sinks, trims and slows the boat; hard turns and knocks shift and break it, straps help") {
        setup(); val rnd = java.util.Random(9); val out = ArrayList<String>()
        for (ld in Cargo.loads) for (lv in listOf(0, 5)) repeat(4) {
            val items = Cargo.pack(ld, Cargo.capacity(lv), rnd) ?: throw Wrong(ld.id + ": cannot be packed"); val h = CargoHold(); h.set(items); need(h.pieces.size == items.size) { "${ld.id} lost pieces" }
            overlaps(h)?.let { throw Wrong("${ld.id}: $it") }
            for (p in h.pieces) { need(abs(p.y) + p.hw <= CargoHold.half(p.x + p.hl) + 0.001f && p.x + p.hl <= CargoHold.FORE && p.x - p.hl >= CargoHold.STOW_AFT - 0.01f) { "${ld.id}: ${p.kind.id} out of the hold at ${p.x} ${p.y}" }; p.aboard = true }
            h.weigh(); need(abs(h.list) < 0.075f && abs(h.trim) < 0.03f && h.sink < 0.2f) { "${ld.id}: list ${h.list} trim ${h.trim} sink ${h.sink}" }
        }
        fun ride(id: String, lat: Float, knock: Boolean, lv: Int): CargoHold {
            val h = CargoHold(); h.set(Cargo.pack(Cargo.loads.first { it.id == id }, Cargo.capacity(0), java.util.Random(2))!!); for (p in h.pieces) p.aboard = true
            for (k in 0 until 1200) { val t = k / 60f; val on = t % 5f < 2f; h.step(1f / 60, if (knock && k == 200) 180f else 0f, if (on) lat * (if (t % 10f < 5f) 1f else -1f) else 0f, 0f, 0f, if (knock && k == 200) 3f else 0f, Cargo.grip(lv), Cargo.care(lv))
                for (p in h.pieces) need(p.x.isFinite() && p.y.isFinite() && p.z >= CargoHold.FLOOR - 0.01f && abs(p.y) <= 1.3f && p.x in -2.6f..3.1f) { "$id: ${p.kind.id} at ${p.x} ${p.y} ${p.z}" } }
            return h
        }
        for (id in listOf("mercato", "osteria", "supermercato", "museo", "trasloco")) {
            val calm = ride(id, 3f, false, 0); need(calm.whole() > 0.995f) { "$id: a gentle turn broke it: ${calm.whole()}" }
            val wild = ride(id, 7f, false, 0); val strapped = ride(id, 7f, false, 5); val hit = ride(id, 0f, true, 0)
            need(wild.whole() < 0.97f) { "$id: wild turns did nothing: ${wild.whole()}" }; need(strapped.whole() > wild.whole() + 0.01f) { "$id: straps did nothing" }; need(hit.whole() < 0.99f) { "$id: a knock did nothing" }
            out.add("$id wild ${(wild.whole() * 100).toInt()}% strapped ${(strapped.whole() * 100).toInt()}% knock ${(hit.whole() * 100).toInt()}%")
        }
        // the boat itself: heavier it lies deeper, takes longer to speed up and to stop, and answers the wheel later
        val far = floatArrayOf(-3700f, -2600f)
        fun run(kg: Float): FloatArray { val b = Boat(far[0], far[1], 0f); b.topK = 0.4f; b.thrustK = 0.55f; b.turnK = 0.6f; b.hullL = 4.7f; b.hullB = 1.4f; b.load(kg / CargoHold.LIGHT + 1f, kg / 24000f, 0f, 0f)
            repeat(600) { b.update(1f / 60, 0f, 0f, world) }; val z = b.z; repeat(300) { b.update(1f / 60, 1f, 0f, world) }; val v = b.surge; repeat(30) { b.update(1f / 60, 1f, 1f, world) }; val y = b.yawRate; repeat(120) { b.update(1f / 60, 0f, 0f, world) }; return floatArrayOf(z, v, y, b.surge / v) }
        val e = run(0f); val f = run(4000f); need(f[0] < e[0] - 0.12f && f[1] < e[1] * 0.92f && f[2] < e[2] * 0.95f && f[3] > e[3]) { "empty ${e.toList()} laden ${f.toList()}" }
        out.add("4 t: %.0f cm deeper, %.0f km/h after 5 s against %.0f".format((e[0] - f[0]) * 100, f[1] * 3.6f, e[1] * 3.6f)); out.joinToString("; ")
    }
    test("cargo crane: reaches the hold and the quay, its joints never jump, it folds back over the bow") {
        val c = CargoCrane(); val m = FloatArray(16); var worst = 0f
        for (side in listOf(1f, -1f)) for (g in listOf(floatArrayOf(2.8f, 0.6f, 3.4f), floatArrayOf(-1.2f, -0.7f, 3.2f), floatArrayOf(3.4f, 2.6f * side, 4.6f), floatArrayOf(-0.8f, 3.6f * side, 3.3f), floatArrayOf(1.0f, 0f, 4.9f))) {
            need(c.aim(g[0], g[1], g[2])) { "cannot reach ${g.toList()}" }; var n = 0; val was = c.tip.copyOf()
            while (!c.there && n++ < 1500) { c.step(1f / 60, 1f); val d = hypot(c.tip[0] - was[0], hypot(c.tip[1] - was[1], c.tip[2] - was[2])); worst = max(worst, d); c.tip.copyInto(was); need(c.tip[2] > 1.2f) { "the arm in the deck at ${c.tip.toList()}" } }
            need(n < 1400 && hypot(c.tip[0] - g[0], c.tip[1] - g[1]) < 0.12f && abs(c.tip[2] - g[2]) < 0.12f) { "went to ${c.tip.toList()} for ${g.toList()}" }
        }
        c.foldUp(); var n = 0; while (!c.folded && n++ < 3000) c.step(1f / 60, 1f); need(c.folded) { "never folds: ${c.slew} ${c.boom} ${c.jib} ${c.ext}" }
        c.jibM(m); need(worst < 0.16f) { "jumps $worst m a frame" }; "fastest ${"%.1f".format(worst * 60)} m/s, folds in ${n / 60} s"
    }
    test("cargo work: every load goes aboard and ashore in people's arms and on the hook; nobody jumps, both ways round") {
        setup(); val rnd = java.util.Random(4); val out = ArrayList<String>(); val m = FloatArray(16)
        for (ld in Cargo.loads) for (hd in listOf(0f, PI.toFloat())) for (drop in listOf(false, true)) {
            val h = CargoHold(); h.set(Cargo.pack(ld, Cargo.capacity(if (hd == 0f) 0 else 5), rnd)!!); val w = CargoWork(0f, 0f, 0f, -1f, 1.1f, 3.5f, drop); w.moored(hd); val who = "${ld.id} ${if (drop) "ashore" else "aboard"} side ${w.side}"
            if (drop) { for (p in h.pieces) p.aboard = true; h.weigh(); w.unload(h, 1f) } else w.load(h, 1f)
            val px = FloatArray(8) { Float.NaN }; val pp = HashMap<CargoHold.Piece, FloatArray>(); var t = 0f; val dt = 1f / 60
            while (w.working && t < 400f) {
                w.step(dt); t += dt
                for ((i, p) in w.people.withIndex()) {
                    val a = p.act; if (!px[i * 2].isNaN()) need(hypot(a.x - px[i * 2], a.y - px[i * 2 + 1]) < 0.05f) { "$who: person $i jumps at $t" }; px[i * 2] = a.x; px[i * 2 + 1] = a.y
                    // hands within an arm of the shoulders (docs/actor.md)
                    for (g in listOfNotNull(a.left, a.right)) { val f = 0.42f * a.bend; val r = sqrt((g.p[0] - a.x - cos(a.yaw) * f).let { it * it } + (g.p[1] - a.y - sin(a.yaw) * f).let { it * it } + (g.p[2] - a.z - (1.42f - 0.75f * a.bend)).let { it * it }); need(r < 1.0f) { "$who: person $i reaches %.2f at %.1f carry ${p.carry?.kind?.id} bend ${a.bend} levers ${p.levers} steady ${p.steady?.kind?.id}".format(r, t) } }
                }
                for (p in h.pieces) { w.matrix(p, m); val o = pp[p]; if (o != null) need(hypot(m[12] - o[0], hypot(m[13] - o[1], m[14] - o[2])) < 0.14f) { "$who: ${p.kind.id} jumps %.2f m at %.1f, now ${w.where[p]}: ${o.toList()} -> ${m[12]} ${m[13]} ${m[14]}".format(hypot(m[12] - o[0], hypot(m[13] - o[1], m[14] - o[2])), t) }; pp[p] = floatArrayOf(m[12], m[13], m[14]) }
            }
            need(!w.working && w.done == h.pieces.size) { "$who: ${w.done} of ${h.pieces.size} after $t s: " + w.people.joinToString { "${it.x} ${it.q} ${it.plan.map { s -> s.kind }} ${it.carry?.kind?.id}" } }
            for (p in h.pieces) need(if (drop) !p.aboard && w.where[p] == 0 else p.aboard && w.where[p] == 1) { "$who: ${p.kind.id} left behind" }
            if (hd == 0f) out.add("${ld.id} %.0f s".format(t))
        }
        out.joinToString(", ")
    }
    test("cargo crane by hand: the levers bring the goods aboard and ashore, both ways round, and nothing moves with the hands off") {
        setup(); val out = ArrayList<String>()
        for (hd in listOf(0f, PI.toFloat())) for (drop in listOf(false, true)) {
            val h = CargoHold(); h.set(Cargo.pack(Cargo.loads.first { it.id == "cantiere" }, 3000f, java.util.Random(2))!!); val w = CargoWork(0f, 0f, 0f, -1f, 1.1f, 3.5f, drop); w.moored(hd); w.manual = true
            if (drop) { for (p in h.pieces) p.aboard = true; h.weigh(); w.unload(h, 1f) } else w.load(h, 1f)
            var t = 0f; val dt = 1f / 60; var pulled = 0f; var still = 0f
            while (w.working && t < 500f) {
                w.inSlew = 0f; w.inReach = 0f; w.inRope = 0f
                if (w.craneOn) {
                    if (still < 3f) { still += dt } else when (w.stage) {
                        1, 5 -> { val c = w.crane; val dx = c.tip[0] - CargoCrane.X; val a = atan2(c.tip[1], dx); val ga = atan2(w.aimAt[1], w.aimAt[0] - CargoCrane.X); w.inSlew = (CargoWork.wrap(ga - a) * 3f).coerceIn(-1f, 1f); w.inReach = ((hypot(w.aimAt[0] - CargoCrane.X, w.aimAt[1]) - hypot(dx, c.tip[1])) * 1.5f).coerceIn(-1f, 1f) }
                        2, 6 -> w.inRope = -1f
                        4 -> w.inRope = 1f
                    }
                    if (still < 3f) need(w.stage == 1 && w.done == 0) { "it works with the hands off" }
                }
                w.step(dt); t += dt; pulled = max(pulled, w.crane.levers.maxOf { abs(it) })
            }
            need(!w.working && !w.meAway) { "stuck: ${w.done} of ${h.pieces.size}, stage ${w.stage}, off ${w.aimOff}, you at ${w.me.x} ${w.me.q}" }; need(pulled > 0.5f) { "the levers never move" }; out.add("%.0f s".format(t))
        }
        out.joinToString(", ")
    }
    test("cargo job: a whole delivery, careful or rough; care and time are worth it") {
        setup(); val room = CargoRoom(world); val pl = RoutePlanner(world); val quays = points
        fun job(rough: Boolean): CargoJob.Result {
            val j = CargoJob(world); val st = JobRules.start("merci", points, -2300f, 900f)!!; val d = Cargo.depot(quays, { room.ok(it) }, st.x, st.y, pl, null) ?: throw Wrong("no depot"); need(d.way == 0f) { "the shift starts ${d.way} m from its depot ${d.name} ${d.p.x} ${d.p.y}: ${st.x} ${st.y}" }
            j.go(d, room)
            fun at(p: CallPoint) { val h = atan2(p.nx, -p.ny); j.update(0.05f, p.cx, p.cy, h, 0.5f, 0f, 0f, 0f, 0f, 0f, null); need(j.canMoor && j.moor(p.cx, p.cy, h)) { "no mooring: ${j.hint}" } }
            fun wait(ph: CargoJob.Phase, most: Float) { var t = 0f; while (j.phase != ph && t < most) { val a = j.auto; j.update(0.05f, a?.x ?: 0f, a?.y ?: 0f, a?.h ?: 0f, 0f, 0f, 0f, 0f, 0f, 0f, null); t += 0.05f }; need(j.phase == ph) { "stuck in ${j.phase} waiting for $ph" } }
            at(d.p); wait(CargoJob.Phase.ORDERS, 10f); j.orders = Cargo.orders(d.p, 0f, quays, { room.ok(it) }, pl, java.util.Random(5), 0, 0); need(j.choose(0, room)) { "cannot choose" }; j.hurry = true; wait(CargoJob.Phase.RUN, 120f)
            val o = j.order!!; need(j.hold.kg > 1f && j.hold.sink > 0f) { "no weight" }
            var t = 0f; while (t < o.allowed * (if (rough) 1.2f else 0.7f)) { val turn = if (rough && (t % 6f) < 2f) 0.55f else 0.05f; j.update(0.05f, 0f, 0f, 0f, 13f, 0f, turn, 0f, 0f, if (rough && abs(t % 20f) < 0.03f) 5f else 0f, null); t += 0.05f }
            at(o.to); j.hurry = false; wait(CargoJob.Phase.UNLOAD, 10f); j.hurry = true; wait(CargoJob.Phase.RESULT, 200f); val r = j.result!!; wait(CargoJob.Phase.IDLE, 12f); return r
        }
        val a = job(false); val b = job(true); need(a.stars == 5 && b.stars <= 3 && a.eur > b.eur * 1.15f) { "careful ${a.stars} € ${a.eur}, rough ${b.stars} € ${b.eur} whole ${b.whole}" }
        "careful ${a.stars} stars € ${a.eur.toInt()}, rough ${b.stars} stars € ${b.eur.toInt()} (${(b.whole * 100).toInt()}% whole)"
    }
    return tests
}
