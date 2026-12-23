// The police stations where they stand: in the water what floats, on land what doesn't, a way there, room to pass.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }

fun stationTests(assets: File, world: WorldMap, test: (String, () -> String) -> Unit) {
    test("police stations: berths in the water and free, doors on land, a boat gets there and past") {
        val lm = File(assets, "landmarks/landmarks.txt").readLines().map { it.split(Regex("\\s+")) }; val out = StringBuilder()
        val plan = RoutePlanner(world)
        for (s in Station.sites) {
            val d = lm.first { it[0] == s.id + "_dock" }; need(abs(d[1].toFloat() - s.x) < 0.01f && abs(d[2].toFloat() - s.y) < 0.01f && abs(Math.toRadians(d[3].toDouble()) - s.rot) < 1e-4) { "${s.id}: the pontoon isn't where core/Station says" }
            need(world.solid(s.door[0], s.door[1]) > 0.6f) { "${s.id}: the door is in the water" }; need(world.solid(s.wx(0f, -1f), s.wy(0f, -1f)) > 0.5f && world.solid(s.wx(0f, 1f), s.wy(0f, 1f)) < 0.5f) { "${s.id}: the quay's edge isn't there" }
            fun boat(b: FloatArray, half: Float, w: Float, name: String) {
                val q = s.world(b); val c = cos(q[2]); val n = sin(q[2])
                for (i in -4..4) for (j in -1..1) { val x = q[0] + c * half * i / 4 - n * w * j; val y = q[1] + n * half * i / 4 + c * w * j; need(world.solid(x, y) < 0.5f) { "$name of ${s.id} is on land at $i $j" }
                    for (o in s.blocks()) { val dx = x - o[0]; val dy = y - o[1]; val u = dx * cos(o[2]) + dy * sin(o[2]); val v = -dx * sin(o[2]) + dy * cos(o[2]); need(abs(u) > o[3] || abs(v) > o[4]) { "$name of ${s.id} lies in the pontoon at $i $j" } } }
            }
            boat(s.launch, 4.3f, 1.25f, "the launch"); s.seized.forEachIndexed { i, b -> boat(b, 3.0f, 1.0f, "seized boat $i") }
            // past the launch and whoever lies there: how much water is left
            var y = 0.8f; while (y < 60f && world.solid(s.wx(s.launch[0], y), s.wy(s.launch[0], y)) < 0.5f) y += 0.1f; val room = y - (s.launch[1] + 1.35f); need(room > 5.5f) { "${s.id}: only $room m left to pass" }
            val r = plan.routeFit(-330f, 380f, s.wx(s.launch[0], s.launch[1] + 3f), s.wy(s.launch[0], s.launch[1] + 3f), 2.6f, 2.4f); need(r != null && r.size >= 4) { "no way to ${s.name}" }
            out.append("${s.where}: ${"%.1f".format(room)} m to pass; ")
        }
        val cat = BoatCatalog(File(assets, "boats/catalog.txt").readLines()); val g = Station.moored(cat, false); need(g.size == Station.guests.size && Station.moored(cat, true).size == g.size - 2) { "${g.size} boats at the stations" }
        for (b in g) { val v = cat.variants[b[3].toInt()]; need(v.id == b[3].toInt()) { "variant ${b[3]} is ${v.id}" }; for (i in -4..4) for (j in -1..1) need(world.solid(b[0] + cos(b[2]) * v.len * 0.47f * i / 4 - sin(b[2]) * v.beam * 0.45f * j, b[1] + sin(b[2]) * v.len * 0.47f * i / 4 + cos(b[2]) * v.beam * 0.45f * j) < 0.5f) { "${v.model} is on land" } }
        // nothing of the garage is left inside the headquarters
        val v = FleetBake.readMesh(File(assets, "landmarks/west_tronchetto.mesh").inputStream()); val c = cos(Math.toRadians(-31.0)); val n = sin(Math.toRadians(-31.0)); var bad = 0
        for (t in 0 until v.size / 36) { val x = (v[t * 36] + v[t * 36 + 12] + v[t * 36 + 24]) / 3 - 81f; val y = (v[t * 36 + 1] + v[t * 36 + 13] + v[t * 36 + 25]) / 3 - 52f; val z = (v[t * 36 + 2] + v[t * 36 + 14] + v[t * 36 + 26]) / 3; if (abs(x * c + y * n) < 69 && abs(-x * n + y * c) < 26 && z > 1.3f) bad++ }
        need(bad == 0) { "$bad faces of the old garage inside the headquarters: run tools/blender/jobs/station_place.py" }
        out.toString()
    }
}
