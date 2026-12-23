// The police helicopter flown over the real city after a boat that takes real canals (core/Heli, core/Skyline).
package baker

import com.blazebaal.venice.core.*
import kotlin.math.*
import kotlin.math.hypot

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }

fun heliTests(world: WorldMap, test: (String, () -> String) -> Unit) {
    val sky = Skyline(world); val plan = RoutePlanner(world)
    fun at(lat: Double, lon: Double) = Places.project(lat, lon, world.map.lat0, world.map.lon0).let { Pair(it[0], it[1]) }
    fun water(x: Float, y: Float): FloatArray { for (r in 0..400 step 2) for (k in 0 until 24) { val a = k * PI.toFloat() / 12; val px = x + cos(a) * r; val py = y + sin(a) * r; if ((0 until 8).all { val b = it * PI.toFloat() / 4; world.solid(px + cos(b) * 5f, py + sin(b) * 5f) < 0.05f } && world.solid(px, py) < 0.05f) return floatArrayOf(px, py) }; throw Exception("no water") }
    test("open water ahead") {
        val o = StringBuilder(); for ((n, la, lo) in listOf(Triple("giudecca", 45.4280, 12.3250), Triple("bacino", 45.4315, 12.3400), Triple("cg1", 45.4360, 12.3270), Triple("cg2", 45.4400, 12.3320), Triple("cg3", 45.4325, 12.3300), Triple("cg4", 45.4412, 12.3265), Triple("cannaregio", 45.4440, 12.3240), Triple("nove", 45.4435, 12.3420))) {
            val a = at(la, lo); val w = water(a.first, a.second); var best = 0f; var bh = 0f; for (k in 0 until 72) { val h = k * PI.toFloat() / 36f; var d = 0f; while (d < 400f && world.solid(w[0] + cos(h) * d, w[1] + sin(h) * d) < 0.1f && world.solid(w[0] + cos(h) * d - sin(h) * 3f, w[1] + sin(h) * d + cos(h) * 3f) < 0.1f) d += 2f; if (d > best) { best = d; bh = h } }; o.append("\n   $n %.0f %.0f heading %.2f free %.0f m, roofs %.0f".format(w[0], w[1], bh, best, sky.around(w[0], w[1], 60f))) }
        o.toString()
    }
    test("helicopter body frame") {
        val h = Heli(sky, 1L, 0f, 0f, 100f, 0f); h.yaw = 0f; h.pitch = 0f; h.roll = 0.3f; val o = FloatArray(3); h.body(0f, 1f, 0f, o); need(o[2] > 0.2f) { "rolled right, the left side must come up: ${o.toList()}" }
        h.roll = 0f; h.pitch = 0.3f; h.body(1f, 0f, 0f, o); need(o[2] > 0.2f) { "nose up: ${o.toList()}" }; "ok"
    }
    test("helicopter chase over the city") {
        val runs = listOf(listOf(45.4310, 12.3420, 45.4405, 12.3230), listOf(45.4400, 12.3330, 45.4335, 12.3500), listOf(45.4300, 12.3300, 45.4440, 12.3600)); val out = StringBuilder()
        for ((n, q) in runs.withIndex()) {
            val a = at(q[0], q[1]); val b = at(q[2], q[3]); val w0 = water(a.first, a.second); val w1 = water(b.first, b.second)
            val r = plan.routeFit(w0[0], w0[1], w1[0], w1[1], 2.3f, 1.9f) ?: throw Exception("no way $n: ${w0.toList()} ${w1.toList()}")
            val h = Heli(sky, 5L + n, w0[0] - 700f, w0[1] + 500f, w0[0], w0[1]); h.windX = 3f; h.windY = -4f
            var seg = 0; var s = 0f; var t = 0f; val say = ArrayList<Heli.Say>(); var low = 99f; var on = 0; var fr = 0; var maxP = 0f; var maxR = 0f; var maxA = 0f; var off = 0f; var close = 9e9f; var jerk = 0f; var lp = 0f; var lq = 0f; val dt = 1f / 30f; var arrive = 0f; var hidden = 0; var stop = 0f; var top = 0f; val heights = ArrayList<Float>()
            while (t < 260f && h.phase != Heli.Phase.GONE) {
                t += dt; var bx = r[seg * 2]; var by = r[seg * 2 + 1]; var vx = 0f; var vy = 0f
                val dx = r[seg * 2 + 2] - bx; val dy = r[seg * 2 + 3] - by; val l = max(0.01f, hypot(dx, dy)); val sp = 12f
                if (seg < r.size / 2 - 2) { s += sp * dt; vx = dx / l * sp; vy = dy / l * sp } else { stop += dt }
                bx += dx / l * s; by += dy / l * s; if (s >= l && seg < r.size / 2 - 2) { s -= l; seg++ }
                if (stop > 45f) h.leave()
                val ox = h.vx; val oy = h.vy; h.update(dt, bx, by, vx, vy, stop > 1f, true, say)
                maxA = max(maxA, hypot(h.vx - ox, h.vy - oy) / dt); maxP = max(maxP, abs(h.pitch)); maxR = max(maxR, abs(h.roll)); val rp = (h.pitch - lp) / dt; jerk = max(jerk, abs(rp - lq)); lq = rp; lp = h.pitch; top = max(top, h.speed); heights.add(h.z)
                low = min(low, h.z - sky.top(h.x, h.y, true))
                if (h.phase == Heli.Phase.ON) { if (arrive == 0f) arrive = t; fr++; if (h.locked) on++; if (sky.covered(bx, by)) hidden++; val g = -h.lampAt[2] / min(-0.05f, h.lampDir[2]); val e = hypot(h.lampAt[0] + h.lampDir[0] * g - bx, h.lampAt[1] + h.lampDir[1] * g - by); off += e; close = min(close, hypot(h.x - bx, h.y - by)) }
            }
            out.append("\n   $n: way ${r.size / 2} pts, there after %.0f s, lit %.0f%% (bridges %.0f%%), beam off %.1f m, clear of roofs %.0f m, height %.0f-%.0f, pitch %.0f roll %.0f deg, accel %.1f, tilt jerk %.2f, top %.0f m/s, nearest %.0f m, gone %s, says %s".format(arrive, 100f * on / max(1, fr), 100f * hidden / max(1, fr), off / max(1, fr), low, heights.min(), heights.max(), maxP * 57.3f, maxR * 57.3f, maxA, jerk, top, close, h.phase, say))
            need(low > 9f) { "too near the roofs: $out" }; need(on > fr * 0.55f) { "hardly ever lit: $out" }; need(maxP < 0.5f && maxR < 0.6f) { "thrown about: $out" }; need(arrive in 8f..60f) { "$out" }
        }
        out.toString()
    }
}

fun voiceTests(assets: java.io.File, test: (String, () -> String) -> Unit) {
    test("police voices: sentences are put together from the longest pieces") {
        val b = VoiceBook(sequenceOf("d0|barca rubata vista passare|0|10", "d0|a rialto|10|5", "d0|chi e in zona|15|4", "d0|chi|19|2"))
        val f = b.find("d0", "Barca rubata, vista passare a Rialto. Chi è in zona?"); need(f.pieces.size == 3 && f.share == 1f) { "${f.pieces.size} ${f.share}" }; need(f.pieces[1].rest > 0.2f) { "no breath after the full stop" }
        need(b.find("d0", "Rossi è scappato").share == 0f) { "made up" }
        val i = java.io.File(assets, "jobs/voices.txt"); if (!i.exists()) return@test "no recordings yet"
        val v = VoiceBook(i.readLines().asSequence()); val size = java.io.File(assets, "jobs/voices.ogg").length(); val o = StringBuilder(); val low = ArrayList<String>()
        for ((k, d) in PoliceDesk.ALL.withIndex()) for (t in listOf(d.first, d.afterGood, d.afterBad, d.end) + d.again + d.good + d.bad + d.quiet) if (v.find("d$k", t).share < 0.99f) low.add("${d.name}: $t")
        for ((_, m) in ChaseLines.ALL) for ((w, l) in m) for (t in l) for (g in when (w) { "room" -> listOf("d0", "d1", "d2", "d3"); "patrol" -> listOf("p0", "p1", "p2", "p3"); "air" -> listOf("yr"); "loud" -> listOf("yh"); "mate" -> listOf("mate", "mz"); "falco" -> listOf("hr"); "sky" -> listOf("hh"); else -> listOf("mx") }.let { q -> if (w == "mate") listOf(q.maxByOrNull { v.find(it, t).share }!!) else q }) if (v.find(g, t).share < 0.99f) low.add("$g: $t")
        for (l in i.readLines()) { val f2 = l.split('|'); need(f2[2].toLong() + f2[3].toLong() <= size) { "outside the file: $l" } }
        need(low.size < 12) { "${low.size} without a voice: ${low.take(12)}" }; "${i.readLines().size} pieces, ${size / 1000000} MB, missing: $low"
    }
}

fun towerTests(world: WorldMap, test: (String, () -> String) -> Unit) {
    test("helicopter goes round the bell towers") {
        val sky = Skyline(world); val out = StringBuilder(); val q = sky.towers.first { it[3] > 90f }
        for (k in 0 until 6) { val a = k * 1.047f; val h = Heli(sky, 3L + k, q[0] - cos(a) * 260f, q[1] - sin(a) * 260f, q[0] + cos(a) * 200f, q[1] + sin(a) * 200f); var near = 999f; var top = 0f; val say = ArrayList<Heli.Say>(); var t = 0f
            // a boat that passes right under it, as if the piazza were water
            while (t < 60f) { t += 1f / 30f; val s = -120f + t * 9f; h.update(1f / 30f, q[0] + cos(a) * s + 6f, q[1] + sin(a) * s, cos(a) * 9f, sin(a) * 9f, false, true, say); if (h.z < q[3] + 8f) near = min(near, hypot(h.x - q[0], h.y - q[1]) - q[2]); top = max(top, h.z) }
            out.append(" %.0f m".format(near)); need(near > 9f) { "rotor into the tower: $near m, $out" } }
        "nearest $out"
    }
}
