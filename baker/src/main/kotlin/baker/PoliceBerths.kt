// The police boats' berths: the finder that proposes them and the test that holds the ones in core/PoliceFleet to it.
package baker

import com.blazebaal.venice.core.*
import java.io.DataInputStream
import java.io.File
import java.util.Random
import kotlin.math.*
import kotlin.math.hypot

/** [bare]: as if nobody were tied up (whoever lies there makes room, core/Moorings) */
class PoliceBerths(private val assets: File, bare: Boolean = false) {
    val cat = BoatCatalog(File(assets, "boats/catalog.txt").readLines())
    private val w = run { val o1 = Obstacles.stops; val o2 = Obstacles.bridges; val o3 = Obstacles.landmarkBridges; val o4 = Obstacles.headroom; val o5 = Obstacles.reserved; try { Waters(assets, bare) } finally { Obstacles.stops = o1; Obstacles.bridges = o2; Obstacles.landmarkBridges = o3; Obstacles.headroom = o4; Obstacles.reserved = o5 } }
    private val traffic = DataInputStream(File(assets, Traffic.ASSET).inputStream().buffered(1 shl 16)).use { Traffic.read(it)!! }
    private val outs = traffic.loops.flatMap { l -> val v = cat.variants[l.variant]; l.trips.map { k -> TrafficBake.Hour(l.id, k, l.period, l.phase, k.waits[0], v.len / 2, v.beam / 2) } }
    private val keepOff = ArrayList<FloatArray>().apply { for (p in CallPoint.parse(File(assets, "taxi_points.txt").readLines())) add(floatArrayOf(p.x, p.y, 9f)); for (s in w.stops.stops) add(floatArrayOf(s.x, s.y, 34f)); for (s in Workshop.SITES) add(floatArrayOf(s.x, s.y, 45f)); for (s in Station.sites) add(floatArrayOf(s.x, s.y, 16f)); for (s in Fuel.stations) add(floatArrayOf(s.x, s.y, 40f)) }

    /** what is wrong with [v] lying there, or null */
    fun wrong(v: BoatCatalog.Variant, x: Float, y: Float, h: Float, own: Boolean): String? {
        val hl = v.len / 2; val hb = v.beam / 2; val c = cos(h); val s = sin(h)
        for (k in keepOff) if (hypot(k[0] - x, k[1] - y) < k[2] + hl) return "within %.0f m of a stop, a call point or a workshop".format(hypot(k[0] - x, k[1] - y))
        if (!own) { val r = w.hull(x, y, h, hl, hb); if (r < 0f) return "$r m of water beside it" }
        for (i in -6..6) for (j in -1..1) { val px = x + c * hl * i / 6 - s * hb * j * 0.9f; val py = y + s * hl * i / 6 + c * hb * j * 0.9f; if (w.world.solid(px, py) > 0.4f || w.world.marsh(px, py) > 0.4f) return "on land" }
        for (o in outs) { if (x < o.minX - hl || x > o.maxX + hl || y < o.minY - hl || y > o.maxY + hl) continue; for (i in 0 until o.n step 2) if (Traffic.gap(o.x[i], o.y[i], o.h[i], o.hl, o.hb, x, y, h, hl, hb) < 1f) return "boat ${o.boat} of the timetable passes there" }
        return null
    }
    val why = HashMap<String, Int>()
    fun find(model: String, ax: Float, ay: Float, r: Float, open: Float, taken: List<FloatArray>): FloatArray? {
        val v = cat.variants.first { it.model == model }; val hl = v.len / 2; val hb = v.beam / 2; why.clear(); val rnd = Random(model.hashCode() * 31L + ax.toLong()); var best: FloatArray? = null; var bd = 1e9f
        for (k in 0 until 150000) { val a = rnd.nextFloat() * 6.2832f; val d = r * sqrt(rnd.nextFloat()); var x = ax + cos(a) * d; var y = ay + sin(a) * d; if (d > bd) continue; val m0 = w.room(x, y); if (m0 < hb + 0.8f || m0 > 26f) continue
            val gx = w.room(x + 2f, y) - w.room(x - 2f, y); val gy = w.room(x, y + 2f) - w.room(x, y - 2f); val g = hypot(gx, gy); if (g < 1.5f) continue; val nx = -gx / g; val ny = -gy / g
            // along the quay: as far from the stone at the bow as at the stern
            var hh = atan2(nx, -ny); var ux = nx; var uy = ny; fun off(q: Float): Float { var e = 0f; while (e < 30f && w.world.solid(x + cos(hh) * hl * q + ux * e, y + sin(hh) * hl * q + uy * e) < 0.5f) e += 0.05f; return e }
            var skew = 9f; for (z in 0 until 5) { val f = off(0.8f); val b = off(-0.8f); skew = f - b; if (max(f, b) > 29f) break; hh = Traffic.wrap(hh + atan2(skew, 1.6f * hl)); ux = -sin(hh); uy = cos(hh); val m = off(0f) - hb - 0.4f; x += ux * m; y += uy * m }
            fun no(q: String) { why.merge(q, 1, Int::plus) }
            if (abs(skew) > 0.015f * v.len || abs(off(0.4f) - off(-0.4f)) > 0.4f) { no("crooked quay"); continue }; if (w.hull(x, y, hh, hl, hb) < 0.0f) { no("something in the water"); continue }
            // land all along its side, near enough to step ashore, and room outside
            if ((-3..3).any { q -> w.world.solid(x + cos(hh) * hl * 0.8f * q / 3 + ux * (hb + 1.4f), y + sin(hh) * hl * 0.8f * q / 3 + uy * (hb + 1.4f)) < 0.5f }) { no("no land beside it"); continue }
            if (w.ray(x, y, -ux, -uy, open + 5f) < open + hb) { no("narrow"); continue }; if (taken.any { hypot(it[0] - x, it[1] - y) < it[2] + hl + 1.5f }) continue
            wrong(v, x, y, hh, false)?.let { no(it.replace(Regex("[0-9.]+"), "")); return@let 1 } ?: run { bd = hypot(x - ax, y - ay); best = floatArrayOf(x, y, hh) } }
        return best
    }
    /** at anchor: a little way off the shore, along it, with open water on the other side */
    fun anchor(model: String, ax: Float, ay: Float, r: Float): FloatArray? {
        val v = cat.variants.first { it.model == model }; val hl = v.len / 2; val rnd = Random(5); var best: FloatArray? = null; var bd = 1e9f; why.clear()
        for (k in 0 until 60000) { val a = rnd.nextFloat() * 6.2832f; val d = r * sqrt(rnd.nextFloat()); if (d > bd) continue; val x = ax + cos(a) * d; val y = ay + sin(a) * d; val m = w.room(x, y); if (m < 13f || m > 20f) continue
            val gx = w.room(x + 4f, y) - w.room(x - 4f, y); val gy = w.room(x, y + 4f) - w.room(x, y - 4f); val g = hypot(gx, gy); if (g < 5f) continue; val nx = -gx / g; val ny = -gy / g; val h = atan2(nx, -ny)
            if (w.room(x + cos(h) * hl, y + sin(h) * hl) < 11f || w.room(x - cos(h) * hl, y - sin(h) * hl) < 11f || w.ray(x, y, -nx, -ny, 90f) < 85f) { why.merge("no room", 1, Int::plus); continue }
            wrong(v, x, y, h, false)?.let { q -> why.merge(q.replace(Regex("[0-9.]+"), ""), 1, Int::plus) } ?: run { bd = d; best = floatArrayOf(x, y, h) } }
        return best
    }
    companion object {
        /** model, round where, how far, how much open water outside, the place's name */
        private val ASK = listOf(
            listOf("guardia_pattugliatore", 400f, -520f, 900f, 50f, "San Giorgio"), listOf("polizia_squalo", -1900f, 100f, 1300f, 40f, "Santa Marta"), listOf("polizia_squalo", 900f, 0f, 700f, 25f, "Arsenale"), listOf("carabinieri", 480f, 20f, 450f, 14f, "Riva degli Schiavoni"), listOf("polizia", -1500f, 620f, 400f, 9f, "Piazzale Roma"),
            listOf("polizia", 60f, -30f, 400f, 14f, "San Marco"), listOf("guardia_finanza", -1095f, -865f, 500f, 40f, "Giudecca"), listOf("polizia_rib", -2215f, 971f, 260f, 9f, "Tronchetto"), listOf("polizia_moto", -2215f, 971f, 260f, 6f, "Tronchetto"), listOf("polizia_tender", -2215f, 971f, 260f, 6f, "Tronchetto"),
            listOf("polizia_moto", -2215f, 971f, 300f, 6f, "Tronchetto"), listOf("polizia_tender", 412f, 311f, 260f, 5f, "San Lorenzo"), listOf("polizia_locale", -240f, 454f, 350f, 9f, "Rialto"), listOf("polizia_locale", 1300f, 2300f, 700f, 9f, "Murano"), listOf("polizia_rib", 400f, 60f, 600f, 12f, "San Zaccaria"), listOf("guardia_costiera", -1300f, -300f, 700f, 14f, "Zattere"), listOf("carabinieri", 2300f, -1200f, 900f, 12f, "Lido"))
        @JvmStatic fun main(a: Array<String>) { val few = PoliceBerths(File(a[0])); val none = PoliceBerths(File(a[0]), true); val taken = ArrayList<FloatArray>()
            for (q in ASK) { val m = q[0] as String; val p = if (m == "guardia_pattugliatore" || m == "polizia_squalo") none else few; val f = if (m == "guardia_pattugliatore") few.anchor(m, q[1] as Float, q[2] as Float, q[3] as Float) else p.find(m, q[1] as Float, q[2] as Float, q[3] as Float, q[4] as Float, taken); if (f == null) { println("// nowhere for $m at ${q[5]}: ${p.why}"); continue }; taken.add(floatArrayOf(f[0], f[1], p.cat.variants.first { it.model == m }.len / 2)); println("        Berth(\"$m\", %.2ff, %.2ff, %.4ff, \"${q[5]}\"),".format(java.util.Locale.US, f[0], f[1], f[2])) } }
    }
}
fun policeFleetTests(assets: File, test: (String, () -> String) -> Unit) {
    test("police boats: every kind there is, berths in free water out of everybody's way, patrols no bigger than what sailed there") {
        val p = PoliceBerths(assets); val c = p.cat; fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }
        for (v in c.variants.filter { PoliceFleet.isPolice(it.model) && it.model != "polizia_pilotina" }) { need(c.variants[v.id] === v) { "${v.model}: number ${v.id} isn't its place" }; for (k in listOf("", "_lod")) need(File(assets, "boats/parts/hull_${v.model}$k.mesh").isFile) { "no hull_${v.model}$k" } }
        for (b in PoliceFleet.berths) { val v = c.variants.firstOrNull { it.model == b.model }; need(v != null) { "no ${b.model}" }; val bad = p.wrong(v!!, b.x, b.y, b.h, true); need(bad == null) { "${b.model} at ${b.where}: $bad" } }
        for ((i, b) in PoliceFleet.berths.withIndex()) for (o in PoliceFleet.berths.drop(i + 1)) need(hypot(b.x - o.x, b.y - o.y) > (c.variants.first { it.model == b.model }.len + c.variants.first { it.model == o.model }.len) / 2 + 0.5f) { "${b.model} and ${o.model} at ${b.where} lie in each other" }
        val t = DataInputStream(File(assets, Traffic.ASSET).inputStream().buffered(1 shl 16)).use { Traffic.read(it)!! }
        for ((id, m) in PoliceFleet.patrols) { val l = t.loops.getOrNull(id); need(l != null && PoliceFleet.sails(c, id, c.variants[l.variant])?.model == m) { "$m doesn't fit the way of boat $id: choose another (core/PoliceFleet)" }; need(!l!!.speeder) { "boat $id speeds" } }
        need(PoliceFleet.berths.map { it.model }.toSet().size >= 5) { "fewer than five kinds tied up" }
        "${PoliceFleet.berths.size} berths, ${PoliceFleet.patrols.size} patrols of ${t.loops.size} boats, ${(PoliceFleet.berths.map { it.model } + PoliceFleet.patrols.values).toSet().size} kinds"
    }
}
