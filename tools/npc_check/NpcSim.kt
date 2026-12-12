import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*
import kotlin.math.hypot

fun main(args: Array<String>) {
    val root = "app/src/main/assets"
    val map = MapData(File("$root/venice.map").inputStream())
    val world = WorldMap(map)
    val cat = BoatCatalog(File("$root/boats/catalog.txt").readLines())
    val places = Destinations.build(Places.named(map.lat0, map.lon0), File("$root/landmarks/actv.txt").readLines())
    println("NPC types ${NpcCatalog.types.size} (roles ${NpcCatalog.roles.size}), boat variants ${cat.variants.size}, total ${NpcCatalog.types.size + cat.variants.size}")
    println("places ${places.size}: " + places.groupBy { it.kind }.mapValues { it.value.size })
    // the player: in the Canal Grande near Rialto, then driving along it
    var px = args.getOrNull(2)?.toFloat() ?: -240f; var py = args.getOrNull(3)?.toFloat() ?: 454f
    // find open water near
    loop@ for (r in 0..200 step 3) for (k in 0 until 16) { val a = k * PI / 8; val x = px + (cos(a) * r).toFloat(); val y = py + (sin(a) * r).toFloat(); if (world.solid(x, y) < 0.05f && world.solid(x + 8, y) < 0.05f && world.solid(x - 8, y) < 0.05f && world.solid(x, y + 8) < 0.05f && world.solid(x, y - 8) < 0.05f) { px = x; py = y; break@loop } }
    println("player at %.0f %.0f".format(px, py))
    val npc = NpcBoats(world, cat, places)
    npc.target = 14
    val dt = 1f / 30f
    var t = 0f
    var minGap = Float.MAX_VALUE; var contacts = 0; var npcContacts = 0; var maxActive = 0; var yieldFrames = 0; var stuck = 0
    val stoppedT = HashMap<Int, Float>()
    var updNs = 0L; var updN = 0
    val zoneV = HashMap<String, FloatArray>()
    val lastSign = HashMap<Int, Int>(); var flips = 0; var npcSec = 0f; var speedSum = 0f
    // the player steers toward the nearest NPC (to provoke them), at 6 m/s, along open water
    var ph = 0f
    val steps = (args.getOrNull(0)?.toInt() ?: 240) * 30
    val mode = args.getOrNull(1)?.toInt() ?: 0
    val planner = RoutePlanner(world)
    var proute: FloatArray? = null; var pseg = 0
    val x0 = px; val y0 = py
    for (i in 0 until steps) {
        val tgt = if (mode == 0) npc.npcs.filter { it.state == NpcBoats.CRUISING }.minByOrNull { hypot(it.x - px, it.y - py) } else null
        var pv = 0f
        if (mode == 1) {
            if (proute == null || pseg >= proute!!.size / 2 - 1) {
                val d = places.filter { hypot(it.x - px, it.y - py) in 500f..1500f }.let { it[(i / 7) % it.size] }
                proute = planner.plan(px, py, d.x, d.y); pseg = 0
            }
            val r = proute!!
            val bx = r[pseg * 2 + 2]; val by = r[pseg * 2 + 3]
            if (hypot(bx - px, by - py) < 8f) pseg++
            val want = atan2(by - py, bx - px)
            var d = want - ph; while (d > PI) d -= (2 * PI).toFloat(); while (d < -PI) d += (2 * PI).toFloat()
            ph += d.coerceIn(-0.8f * dt, 0.8f * dt); pv = 8f
            px += cos(ph) * pv * dt; py += sin(ph) * pv * dt
        } else if (tgt != null && hypot(tgt.x - px, tgt.y - py) < 200f) {
            val want = atan2(tgt.y - py, tgt.x - px)
            var d = want - ph; while (d > PI) d -= (2 * PI).toFloat(); while (d < -PI) d += (2 * PI).toFloat()
            ph += d.coerceIn(-0.6f * dt, 0.6f * dt); pv = 6f
            val nx = px + cos(ph) * pv * dt; val ny = py + sin(ph) * pv * dt
            if (world.solid(nx + cos(ph) * 3f, ny + sin(ph) * 3f) < 0.4f) { px = nx; py = ny } else pv = 0f
        }
        val t0 = System.nanoTime(); npc.update(dt, px, py, ph, pv, 12, emptyList()); if (i > 300) { updNs += System.nanoTime() - t0; updN++ }
        t += dt
        if (i % 30 == 0) Thread.sleep(15)
        val act = npc.npcs.filter { it.state != NpcBoats.PLANNING }
        maxActive = max(maxActive, act.size)
        for (n in act) {
            val g = obbGap(n.x, n.y, n.heading, n.halfLen, n.halfBeam, px, py, ph, 3.24f, 1.32f)
            minGap = min(minGap, g)
            if (g < 0f) contacts++
            if (n.yielding > 0.3f) yieldFrames++
            if (n.speed < 0.2f && n.state == NpcBoats.CRUISING) { stoppedT[n.id] = (stoppedT[n.id] ?: 0f) + dt } else stoppedT[n.id] = 0f
            for (o in act) if (o.id > n.id && obbGap(n.x, n.y, n.heading, n.halfLen, n.halfBeam, o.x, o.y, o.heading, o.halfLen, o.halfBeam) < 0f) npcContacts++
            if (world.solid(n.x, n.y) > 0.5f) stuck++
            if (n.state == NpcBoats.CRUISING) { val zk = n.variant.base + (if (n.width < 14f) " rio" else if (n.width < 100f) " canale" else " laguna"); val zv = zoneV.getOrPut(zk) { FloatArray(3) }; zv[0] += n.speed * dt; zv[1] += dt; zv[2] = max(zv[2], n.speed)
                npcSec += dt; speedSum += n.speed * dt
                val sg = if (n.yawRate > 0.04f) 1 else if (n.yawRate < -0.04f) -1 else 0
                if (sg != 0) { val l = lastSign[n.id] ?: 0; if (l != 0 && l != sg) flips++; lastSign[n.id] = sg } }
        }
    }
    val longStops = stoppedT.values.count { it > 20f }
    println("update cost: %.3f ms per frame on average (12-14 boats, PC JVM)".format(updNs / 1e6 / max(updN, 1)))
    for ((k, v) in zoneV.toSortedMap()) if (v[1] > 5f) println("  %-22s mean %5.1f km/h, top %5.1f km/h (%.0f s)".format(k, v[0] / v[1] * 3.6f, v[2] * 3.6f, v[1]))
    println("zig-zag: %.1f steering reversals per boat-minute, mean speed %.1f m/s".format(flips / max(npcSec / 60f, 1e-3f), speedSum / max(npcSec, 1e-3f)))
    println("simulated %.0f s: max boats on the water %d, closest gap to the player %.1f m, frames touching the player %d, NPC-NPC overlaps %d, frames giving way %d, boats on land %d, stopped >20 s %d"
        .format(t, maxActive, minGap, contacts, npcContacts, yieldFrames, stuck, longStops))
    val bases = npc.npcs.groupBy { it.variant.base }.mapValues { it.value.size }
    println("boats now: $bases")
    for (n in npc.npcs.take(8)) println("  ${n.type.label} on a ${n.variant.base} (${n.variant.id}) -> ${n.dest?.name}  state ${n.state} speed %.1f".format(n.speed))

    // ---------------- the taxi
    val taxi = TaxiPassengers(world, places, 3L)
    var tx = px; var ty = py
    var done = 0; var gave = 0; var money = 0f
    val roles = HashMap<String, Int>()
    for (i in 0 until 30 * 1800) {
        val moving = taxi.onboard != null || taxi.waiting.isNotEmpty()
        val near = taxi.onboard?.let { hypot(it.dest.x - tx, it.dest.y - ty) } ?: taxi.waiting.firstOrNull()?.let { hypot(it.pickX - tx, it.pickY - ty) } ?: 0f
        val evs = taxi.update(1f / 30f, tx, ty, if (moving && near > 3f) 9f else 0f, 0f, 0f, 9 + (i / (30 * 300)) % 14)
        for (e in evs) when (e) {
            is TaxiPassengers.Event.GaveUp -> gave++
            is TaxiPassengers.Event.Arrived -> { done++; money += e.fare + e.tip; if (done <= 6) println("  ride: ${e.p.type.label} -> ${e.p.dest.name} %.0f m, fare %.2f, tip %.2f, %d stars, \"%s\"".format(e.p.distance, e.fare, e.tip, e.stars, e.line)) }
            is TaxiPassengers.Event.Boarded -> roles.merge(e.p.type.role.label, 1, Int::plus)
            else -> {}
        }
        // a perfect driver: go to the first one waiting, then to the destination (teleport-ish at 9 m/s)
        val on = taxi.onboard
        val (gx, gy) = if (on != null) on.dest.x to on.dest.y else taxi.waiting.firstOrNull()?.let { it.pickX to it.pickY } ?: (tx to ty)
        val d = hypot(gx - tx, gy - ty)
        if (d > 1f) { val s = min(d, 9f / 30f); tx += (gx - tx) / d * s; ty += (gy - ty) / d * s }
    }
    println("taxi, 30 min of play: rides %d, gave up %d, earned %.0f EUR; passengers by role %s".format(done, gave, money, roles))
    System.exit(0)
}

/** gap between two oriented rectangles (negative = overlapping), sampled on their outlines */
fun obbGap(ax: Float, ay: Float, ah: Float, al: Float, ab: Float, bx: Float, by: Float, bh: Float, bl: Float, bb: Float): Float {
    fun inside(x: Float, y: Float, cx: Float, cy: Float, h: Float, l: Float, b: Float): Float {
        val c = cos(h); val s = sin(h); val u = (x - cx) * c + (y - cy) * s; val v = -(x - cx) * s + (y - cy) * c
        return max(abs(u) - l, abs(v) - b)
    }
    var g = Float.MAX_VALUE
    for (k in 0 until 24) {
        val t = k / 24f * 4f
        val (u, v) = when { t < 1 -> (-1f + 2 * t) to -1f; t < 2 -> 1f to (-1f + 2 * (t - 1)); t < 3 -> (1f - 2 * (t - 2)) to 1f; else -> -1f to (1f - 2 * (t - 3)) }
        val c = cos(ah); val s = sin(ah)
        val x = ax + c * u * al - s * v * ab; val y = ay + s * u * al + c * v * ab
        g = min(g, inside(x, y, bx, by, bh, bl, bb))
        val c2 = cos(bh); val s2 = sin(bh)
        val x2 = bx + c2 * u * bl - s2 * v * bb; val y2 = by + s2 * u * bl + c2 * v * bb
        g = min(g, inside(x2, y2, ax, ay, ah, al, ab))
    }
    return g
}
