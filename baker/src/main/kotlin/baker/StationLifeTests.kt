// The people at the police stations, and somebody handed over to them: nobody jumps, nobody walks on the water, it ends.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }

fun stationLifeTests(assets: File, world: WorldMap, test: (String, () -> String) -> Unit) {
    test("fuel boats: afloat, clear of the pontoons and of each other, rocked without being bent") {
        val l = FuelBoats.place(Fuel.stations); need(l.size == FuelBoats.ALL.size) { "${l.size} boats, ${Fuel.stations.size} stations" }; var most = 0f
        for (b in l) {
            val st = Fuel.stations.first { it.id == b.g.station }; val c = cos(b.yaw); val s = sin(b.yaw)
            for (i in -4..4) for (j in -1..1) { val x = b.x + c * b.g.half * i / 4 - s * b.g.beam * j * (if (i > 2) 0.4f else 1f); val y = b.y + s * b.g.half * i / 4 + c * b.g.beam * j * (if (i > 2) 0.4f else 1f); need(world.solid(x, y) < 0.5f) { "${b.g.station} ${b.g.model} is on land at $i $j" }
                need(st.extras.any { abs(st.lx(x, y) - it[0]) <= it[2] + 0.02f && abs(st.ly(x, y) - it[1]) <= it[3] + 0.02f }) { "${b.g.station} ${b.g.model} sticks out of its box at $i $j: ${st.lx(x, y)} ${st.ly(x, y)}" }
                for (o in st.blocks()) if (st.extras.none { hypot(st.wx(it[0], it[1]) - o[0], st.wy(it[0], it[1]) - o[1]) < 0.01f }) { val dx = x - o[0]; val dy = y - o[1]; val u = dx * cos(o[2]) + dy * sin(o[2]); val v = -dx * sin(o[2]) + dy * cos(o[2]); need(abs(u) > o[3] || abs(v) > o[4]) { "${b.g.station} ${b.g.model} lies in the pontoon at $i $j" } } }
            for (o in l) if (o !== b) need(hypot(o.x - b.x, o.y - b.y) > o.g.half + b.g.half + 1.3f || o.g.station != b.g.station) { "two boats in one another (an engine tilted up reaches a metre past the stern)" }
            for (k in 0 until 400) { FuelBoats.rock(b, k * 0.11f, 0.25f); val m = b.m; for (q in 0..2) { val n = m[q * 4] * m[q * 4] + m[q * 4 + 1] * m[q * 4 + 1] + m[q * 4 + 2] * m[q * 4 + 2]; need(abs(n - 1f) < 0.004f) { "axis $q is $n long" } }; need(m[10] > 0.9f) { "it lies on its side" }; most = max(most, abs(m[14])) }
        }
        "${l.size} boats, up and down at most %.2f m".format(most)
    }
    test("station: somebody brought in is taken to the door, and the officers are back at their posts") {
        try { File(assets, "jobs/police_mocap.bin").inputStream().use { Mocap.load(it) } } catch (e: Exception) { }
        val out = StringBuilder()
        for (s in Station.sites) for (turned in listOf(false, true)) {
            val l = StationLife(s, 5L); val ev = ArrayList<StationLife.Ev>(); val dt = 1f / 60f; var t = 0f; val at = HashMap<StationLife.Step, Float>(); var fast = 0f; var worst = ""; val who = l.officers.map { it.walk } + l.him; val was = who.map { floatArrayOf(it.x, it.y, it.z) }; val seen = BooleanArray(4); var doors = 0; var gap = 0f; var closest = 9f; var handed = false; var ashore = false
            fun run(sec: Float) { var u = 0f; while (u < sec) { u += dt; t += dt; ev.clear(); l.update(dt, s.launch[0], s.launch[1], true, 0f, ev)
                for (e in ev) { if (e is StationLife.Ev.Door) doors++; if (e is StationLife.Ev.Handed) handed = true; if (e is StationLife.Ev.Ashore) ashore = true }
                if (l.step !in at) at[l.step] = t
                for ((i, w) in who.withIndex()) { val sh = if (i < 3) l.officers[i].shown else l.hisShown; val v = hypot(w.x - was[i][0], w.y - was[i][1]) / dt; if (sh && seen[i] && v > fast) { fast = v; worst = "person $i in ${l.step} at %.1f, %.1f".format(w.x, w.y) }; seen[i] = sh; was[i][0] = w.x; was[i][1] = w.y
                    if (sh && !w.hopping && (i < 3 || l.step == StationLife.Step.WALK)) { val on = w.z; need(on > 0.4f && on < 1.6f) { "person $i is at $on m" }; val land = world.solid(s.wx(w.x, w.y), s.wy(w.x, w.y)) > 0.5f; val deck = if (s.id == "police_hq") w.y in 1.1f..4.5f && w.x in -13.6f..14.1f || w.x in 0.2f..1.8f && w.y in -0.8f..2.4f else w.y in 0.45f..2.45f && w.x in -11.1f..1.1f || w.x in -0.2f..0.8f && w.y in -0.8f..1.6f; need(land || deck) { "person $i walks on the water at ${w.x}, ${w.y} (${s.id}, ${l.step})" } } }
                if (l.step == StationLife.Step.WALK && l.hisShown) { val d = hypot(l.officers[0].walk.x - l.him.x, l.officers[0].walk.y - l.him.y); if (l.t > 2.5f) { gap = max(gap, d); closest = min(closest, d) } } } }
            run(40f); need(l.officers.all { it.home && it.shown }) { "somebody has left" }; need(l.bring(turned, true)) { "they don't come" }; run(75f)
            need(ashore && handed) { "never handed over: ${l.step} after ${l.t} s, him ${l.him.x} ${l.him.y}" }; need(l.step == StationLife.Step.GONE) { "stays in ${l.step} ${l.t} ${s.id} him ${l.him.x} ${l.him.y} ${l.hisShown}, ${l.officers.map { "${it.n} ${it.shown} ${it.home} ${it.walk.x} ${it.walk.y}" }}, $at" }; run(40f)
            need(l.officers.all { it.home && it.shown && !it.walk.walking || it.n == 0 }) { "not back: ${l.officers.map { "${it.n} ${it.home} ${it.shown} ${it.walk.x} ${it.walk.y}" }}" }; need(fast < 2.1f) { "$worst goes $fast m/s" }; need(gap < 1.1f && closest > 0.35f) { "the escort is ${closest}..$gap m from them" }; need(doors >= 2) { "the door never opens" }
            out.append("\n   ${s.id} ${if (turned) "stern first" else "bow first"}: ${at.entries.sortedBy { it.value }.joinToString { "${it.key} %.0f".format(it.value) }} s; at most %.2f m/s, the escort %.2f to %.2f m off, door moved $doors times".format(fast, closest, gap))
        }
        out.toString()
    }
}
