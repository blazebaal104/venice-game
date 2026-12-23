// What the cargo job carries, where it is loaded, and the orders chalked on a depot's board (assets/jobs/cargo.txt):
// goods with their real size and weight, a drop the boat fits to - with the load standing in the hold - the pay, the
// time. Pure logic; [orders] plans routes, so it runs on a worker.
package com.blazebaal.venice.core

import kotlin.math.*

object Cargo {
    class Kind(val id: String, val one: String, val many: String, val l: Float, val w: Float, val h: Float, val kg: Float, val fragile: Float, val crane: Boolean, val stack: Int)
    class Lot(val kind: Kind, val min: Int, val max: Int)
    class Load(val id: String, val title: String, val who: String, val lots: List<Lot>, val pay: Float)
    class Depot(val name: String, val x: Float, val y: Float)
    val kinds = ArrayList<Kind>(); val loads = ArrayList<Load>(); val depots = ArrayList<Depot>()
    fun kind(id: String) = kinds.first { it.id == id }

    fun parse(text: String) {
        kinds.clear(); loads.clear(); depots.clear()
        for (raw in text.lineSequence()) {
            val ln = raw.trim(); if (ln.isEmpty() || ln.startsWith("#")) continue
            val p = ln.split("|")
            when (p[0]) {
                "kind" -> kinds.add(Kind(p[1], p[2], p[3], p[4].toFloat(), p[5].toFloat(), p[6].toFloat(), p[7].toFloat(), p[8].toFloat(), p[9] == "1", p[10].toInt()))
                "load" -> loads.add(Load(p[1], p[2], p[3], p[4].split(",").map { q -> val (k, n) = q.split(":"); val (a, b) = n.split("-"); Lot(kind(k), a.toInt(), b.toInt()) }, p[5].toFloat()))
                "depot" -> depots.add(Depot(p[1], p[2].toFloat(), p[3].toFloat()))
            }
        }
    }

    // ---- the load ladder: what the boat may carry (kg), how fast the crane works, how well the goods hold and are cushioned
    private val CAP = floatArrayOf(2000f, 2300f, 2700f, 3300f, 3900f, 4600f)
    fun capacity(level: Int) = CAP[level.coerceIn(0, 5)]
    fun craneSpeed(level: Int) = if (level >= 3) 1.35f + 0.1f * (level - 3) else 1f
    /** friction the straps, the stakes and the rubber floor add */
    fun grip(level: Int) = 0.10f * level
    /** the share of every blow that reaches the goods */
    fun care(level: Int) = 1f - 0.12f * level

    /** an order on the board; the goods are named one by one in [items], the way they are stowed */
    class Order(val load: Load, val items: List<Kind>, val to: CallPoint, val run: Float, val toA: Float, val special: Boolean, val pay: Float, val allowed: Float) {
        val kg = items.sumOf { it.kg.toDouble() }.toFloat()
        /** how high the load stands over the water in the empty boat's trim */
        val top = CargoHold.FLOOR + CargoHold.stackTop(items)
        val fragile = items.maxOf { it.fragile } >= 0.6f
        val tall = top > TALL
        fun goods() = items.groupBy { it }.map { (k, n) -> Italian.count(n.size, k.one, k.many) }.joinToString(", ")
    }
    /** over the shelter's roof: only then the load decides which bridges are too low */
    const val TALL = 2.5f
    fun air(boat: Float, top: Float) = max(boat, top + 0.2f)

    /** the seconds of work at one quay, as paid (not as long as it takes to watch) */
    fun handling(items: List<Kind>) = (12f + items.sumOf { if (it.crane) 9.0 else 3.5 }.toFloat()).coerceAtMost(60f)

    /** the depot nearest to (x, y) by water that isn't [not]: its berth, the metres there */
    class Stop(val name: String, val p: CallPoint, val way: Float)
    fun depot(points: List<CallPoint>, room: (CallPoint) -> Boolean, x: Float, y: Float, planner: RoutePlanner, not: CallPoint?): Stop? {
        val r = JobRules.boats.getValue("merci")
        for (d in depots.sortedBy { hypot(it.x - x, it.y - y) }) {
            val p = berth(d, points, room) ?: continue
            if (not != null && p === not) continue
            if (hypot(p.cx - x, p.cy - y) < 25f) return Stop(d.name, p, 0f)
            val way = planner.routeFit(x, y, p.cx, p.cy, r.beam, r.air)?.let { RoutePlanner.length(it) } ?: continue
            return Stop(d.name, p, way)
        }
        return null
    }
    /** the depot's berth: on a fondamenta (never an ACTV landing stage), with room behind it for the stacks */
    fun berth(d: Depot, points: List<CallPoint>, room: (CallPoint) -> Boolean): CallPoint? =
        points.filter { it.kind == 0 && hypot(it.x - d.x, it.y - d.y) < 420f }.sortedBy { hypot(it.x - d.x, it.y - d.y) }.firstOrNull(room)

    /** up to three different orders from [a]; [levels] all the job's upgrades together */
    fun orders(a: CallPoint, toA: Float, points: List<CallPoint>, room: (CallPoint) -> Boolean, planner: RoutePlanner, rnd: java.util.Random, loadLevel: Int, levels: Int): List<Order> {
        val rule = JobRules.boats.getValue("merci"); val rg = JobRules.ranges.getValue("merci"); val cap = capacity(loadLevel)
        val out = ArrayList<Order>(); val taken = HashSet<CallPoint>()
        val quays = points.filter { it.kind == 0 && it.name != a.name && hypot(it.cx - a.cx, it.cy - a.cy) in rg.min * 0.6f..rg.specialMax }.toMutableList()
        for (ld in loads.toMutableList().also { java.util.Collections.shuffle(it, rnd) }) {
            if (out.size == 3 || Thread.currentThread().isInterrupted) break
            val items = pack(ld, cap, rnd) ?: continue
            val special = rnd.nextFloat() < rg.special; val most = if (special) rg.specialMax else rg.max
            val air = air(rule.air, CargoHold.FLOOR + CargoHold.stackTop(items))
            java.util.Collections.shuffle(quays, rnd)
            var tried = 0
            for (b in quays) {
                if (b in taken || hypot(b.cx - a.cx, b.cy - a.cy) > most || !room(b)) continue
                if (++tried > 8) break
                val run = planner.routeFit(a.cx, a.cy, b.cx, b.cy, rule.beam, air)?.let { RoutePlanner.length(it) } ?: continue
                if (run < rg.min || run > most) continue
                val far = special && run > rg.max
                val pay = JobRules.pay("merci", toA + run, 2f * (handling(items) + 18f), 1f) * ld.pay * (1f + 0.03f * levels) * (if (far) rg.specialPay else 1f)
                out.add(Order(ld, items, b, run, toA, far, pay, 25f + JobRules.parSeconds("merci", run, 0f) * 1.35f)); taken.add(b); break
            }
        }
        return out
    }
    /** what of a load the boat can take today: as many as the dice say, fewer until it fits the scales and the hold */
    fun pack(ld: Load, cap: Float, rnd: java.util.Random): List<Kind>? {
        val n = ld.lots.map { it.min + rnd.nextInt(it.max - it.min + 1) }.toIntArray()
        while (true) {
            val items = ld.lots.flatMapIndexed { i, l -> List(n[i]) { l.kind } }
            if (items.isEmpty()) return null
            if (items.sumOf { it.kg.toDouble() } <= cap && CargoHold.fits(items)) return items
            // the heaviest that can still give one up
            val i = n.indices.filter { n[it] > (if (ld.lots[it].kind.crane) 1 else 2) }.maxByOrNull { ld.lots[it].kind.kg } ?: return null
            n[i]--
        }
    }
    /** paid: the order's price times how it went. In time and whole it is worth a fifth more, late and broken a fifth less */
    fun skill(onTime: Boolean, whole: Float) = ((if (onTime) 1f else 0.85f) * (0.55f + 0.45f * whole) + (if (onTime && whole > 0.97f) 0.2f else 0f)).coerceIn(0.3f, 1.2f)
    fun stars(onTime: Boolean, whole: Float) = (1f + (if (onTime) 1.2f else 0f) + 2.85f * ((whole - 0.4f) / 0.6f).coerceIn(0f, 1f)).roundToInt().coerceIn(1, 5)
}

/** Whether there is room to work on the quay behind a berth: solid ground, no house, no lamp or tree in the way */
class CargoRoom(private val world: WorldMap, private val built: (Float, Float) -> Boolean = { _, _ -> false }) {
    private val known = java.util.concurrent.ConcurrentHashMap<CallPoint, Float>()
    fun ok(p: CallPoint) = depth(p) >= 2.4f
    /** metres of clear quay inland of the edge along the whole hold, up to 5 */
    fun depth(p: CallPoint): Float = known.getOrPut(p) {
        if (hypot(p.nx, p.ny) < 0.5f) return@getOrPut 0f
        var d = 1f
        while (d <= 5f) {
            for (k in -5..5) if (!clear(p.x - p.ny * k * 0.8f - p.nx * d, p.y + p.nx * k * 0.8f - p.ny * d)) return@getOrPut if (d < 1.1f) 0f else d - 0.5f
            d += 0.5f
        }
        5f
    }
    fun clear(x: Float, y: Float): Boolean {
        if (world.solid(x, y) < 0.6f || built(x, y)) return false
        val (ti, tj) = world.tileCoords(x, y); val t = world.tile(ti, tj) ?: return false
        val lx = x - t.ox; val ly = y - t.oy
        for (p in t.points) if (p.type != Feature.STOP && hypot(p.x - lx, p.y - ly) < 0.6f) return false
        for (b in t.buildings) {
            val n = b.ringSizes.firstOrNull() ?: continue; var inn = false; var j = n - 1
            for (i in 0 until n) {
                val xi = b.xy[i * 2]; val yi = b.xy[i * 2 + 1]; val xj = b.xy[j * 2]; val yj = b.xy[j * 2 + 1]
                if ((yi > ly) != (yj > ly) && lx < (xj - xi) * (ly - yi) / (yj - yi) + xi) inn = !inn
                // and a hand's breadth off the wall
                val ex = xj - xi; val ey = yj - yi; val u = (((lx - xi) * ex + (ly - yi) * ey) / (ex * ex + ey * ey).coerceAtLeast(1e-6f)).coerceIn(0f, 1f)
                if (hypot(xi + ex * u - lx, yi + ey * u - ly) < 0.3f) return false
                j = i
            }
            if (inn) return false
        }
        return true
    }
}
