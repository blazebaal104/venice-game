// The insides of the police stations (core/StationRoom, core/StationCrew): the plans make sense, one gets everywhere, nobody goes through anything.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import java.util.Random
import kotlin.math.*
import kotlin.math.hypot

private fun plan(assets: File, id: String) = StationPlan(id, File(assets, "jobs/station").listFiles()!!.filter { it.name == "$id.txt" || it.name.startsWith("$id-") && it.name.endsWith(".txt") }.sortedBy { it.name }.flatMap { it.readLines() })
private val NOWALK = setOf("clock", "seat", "desk", "desk2", "work", "disp", "held", "chief", "keeper", "asked", "asker", "visit", "fan", "cat")
private fun depth(p: StationPlan, x: Float, y: Float): Float = p.solids.maxOf { b -> min(min(x - b.x0, b.x1 - x), min(y - b.y0, b.y1 - y)) }

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }
fun stationRoomTests(assets: File, test: (String, () -> String) -> Unit) {
    test("stations inside: every place to use is reached on foot, every door is free, every room open, and the two houses are not the same house") {
        val bad = ArrayList<String>(); fun need(ok: Boolean, m: () -> String) { if (!ok) bad.add(m()) }; val o = StringBuilder(); val shapes = ArrayList<Set<String>>(); for (id in listOf("hq", "sl")) { val p = plan(assets, id); need(p.rooms.size >= 9 && p.doors.count { it.main } == 2 && p.windows.isNotEmpty() && p.lamps.isNotEmpty()) { "$id: ${p.rooms.size} rooms" }
            for (n in listOf("lobby", "hall", "operativa", "spogliatoio", "celle", "interrogatori", "comandante", "armeria", "reperti")) { val r = p.rooms.firstOrNull { it.name == n }; need(r != null) { "$id has no $n" } }
            for (d in p.doors) { need(d.rooms.any { it != null }) { "$id: door ${d.name} between nothing" }; if (!d.main) { need(!d.locked && d.rooms.all { it != null }) { "$id: ${d.name} leads nowhere" }; val c = cos(d.a); val s = sin(d.a); need(p.clear(d.mx - s * 0.6f, d.my + c * 0.6f, d.mx + s * 0.6f, d.my - c * 0.6f, 0.26f)) { "$id: something stands in the doorway ${d.name}" } } }
            for (s in p.spots) { if (s.kind in NOWALK || s.kind.startsWith("item_") || s.kind.startsWith("hinge_")) continue; val w = p.way(0.7f, 0f, s.x, s.y); need(w != null) { "$id: no way to ${s.kind} at ${s.x}, ${s.y}" }; need(p.clear(s.x, s.y, s.x, s.y, 0.2f)) { "$id: ${s.kind} is inside something" } }
            for (w in p.windows) need(p.outlooks[w.view] != null) { "$id: a window looks out on nothing" }
            shapes.add(p.rooms.map { "%.0f x %.0f".format(it.x1 - it.x0, it.y1 - it.y0) }.toSet()); o.append("$id ${p.rooms.size} rooms, ${p.doors.size} doors, ${p.spots.size} places; ") }
        val a = plan(assets, "hq"); val b = plan(assets, "sl"); need(a.floor(18f, 3f) > 1f) { "the bridge is not raised: ${a.floor(18f, 3f)}" }; need(b.floor(16f, 2f) > 1.5f && b.floor(12f, -7f) < -0.8f) { "the stair and the cellar: ${b.floor(16f, 2f)}, ${b.floor(12f, -7f)}" }; if (bad.isNotEmpty()) throw Exception(bad.joinToString(" | ")); o.toString()
    }
    test("stations inside: the case book, the honours, the talk across the table") {
        val b = CaseBook(); val t0 = 1_800_000_000_000L; for (i in 0 until 70) b.add(t0 + i * 1000L, "Rossi\t$i", listOf("ENGINES", "SMUGGLE", "POACH", "SPEED")[i % 4], "Prova", i % 2 == 0, false, i % 2, "")
        need(b.cases.size == CaseBook.KEEP) { "${b.cases.size}" }; val c = CaseBook(); c.load(b.save()); need(c.save() == b.save() && c.cases.last().name == "Rossi 69") { "not the same after saving" }; c.load("rubbish\n1\t2"); need(c.cases.isEmpty()) { "read rubbish" }
        need(b.held(0, t0 + 3600_000L, 2).size == 2 && b.held(0, t0 + 30 * 3600_000L, 2).isEmpty()) { "the cells" }; val g = b.shelf(0); need(g.isNotEmpty()) { "nothing on the shelves" }; g.values.forEach { it.back = true }; need(b.shelf(0).keys.none { it in g.keys && b.cases.last { q -> q.site == 0 && q.goods == it }.back }) { "given back and still there" }
        var all = 0; for (x in b.cases) for (w in Interview.Way.values()) { val i = Interview(x); while (!i.over) need(i.ask(w).isNotEmpty()) { "silence" }; if (i.result == 2) all++; need(i.round == 3) { "${i.round}" } }; need(all >= b.cases.size) { "only $all confessions with one way each" }
        need(Honours.ALL.none { it.has(Honours.Rec(0, 0, 0f, 4f, 0, 0)) } && Honours.ALL.all { it.has(Honours.Rec(50, 200, 9000f, 4.8f, 20, 9)) }) { "honours" }; "ok"
    }
    test("stations inside: half an hour of the people there: no furniture, no shut door, no jump, everybody gets their turn") {
        File(assets, "jobs/walk.bin").inputStream().use { Mocap.load(it) }; File(assets, "jobs/police_mocap.bin").inputStream().use { Mocap.load(it) }; val o = StringBuilder()
        for (id in listOf("hq", "sl")) for (seed in 1L..3L) { val p = plan(assets, id); val c = StationCrew(p, seed); val ev = ArrayList<StationCrew.Ev>(); val dt = 1f / 30f; val was = HashMap<StationCrew.Person, FloatArray>(); var said = 0; var walked = 0f; var sits = 0; var deep = 0f; val stuck = HashMap<StationCrew.Person, Float>()
            for (k in 0 until 30 * 600) { c.update(dt, ev); p.update(dt); said += ev.count { it.kind == "say" }; ev.clear()
                for (q in c.people) { if (!q.here) { was.remove(q); continue }; val w = was[q]
                    if (w != null) { val v = hypot(q.x - w[0], q.y - w[1]) / dt; need(v < 2.2f) { "$id/$seed: ${q.role} jumps, $v m/s at ${k * dt} (${q.x}, ${q.y})" }; walked += v * dt; if (q.sitting && w[2] == 0f) sits++
                        for (d in p.doors) if (!d.main && d.out(w[0], w[1]) * d.out(q.x, q.y) < 0f && abs(d.along(q.x, q.y)) < d.w / 2f) need(d.open > 0.55f) { "$id/$seed: ${q.role} goes through the door ${d.name}, open ${d.open}" }
                        if (q.moving || q.sitting) stuck[q] = 0f else { val s = (stuck[q] ?: 0f) + dt; stuck[q] = s; need(s < 45f || q.role == StationCrew.Role.DESK || q.role == StationCrew.Role.KEEPER || q.role == StationCrew.Role.HELD) { "$id/$seed: ${q.role} stands about for $s s at ${q.x}, ${q.y} doing ${q.doing}" } } }
                    if (q.moving) { val e = depth(p, q.x, q.y); deep = max(deep, e); need(e < -0.10f) { "$id/$seed: ${q.role} walks through something at ${q.x}, ${q.y} ($e)" } }
                    was[q] = floatArrayOf(q.x, q.y, if (q.sitting) 1f else 0f) } }
            need(said >= 8) { "$id/$seed: only $said lines in ten minutes" }; need(walked > 60f) { "$id/$seed: nobody walks ($walked m)" }; if (seed == 1L) o.append("$id: $said lines, ${walked.toInt()} m walked, sat down $sits times, ${"%.0f".format(-deep * 100)} cm from things; ") }; o.toString()
    }
    test("stations inside: you: a quarter of an hour of running about blindly, never in a wall, never out of the rooms, up from every seat") {
        val o = StringBuilder(); for (id in listOf("hq", "sl")) { val p = plan(assets, id); val y = StationPlan.You(); y.put(0.8f, 0f, 0f); val r = Random(3); val dt = 1f / 60f; var a = 0f; var l = 0f; val seen = HashSet<String>(); val c = StationCrew(p, 9L); val ev = ArrayList<StationCrew.Ev>()
            for (k in 0 until 60 * 900) { if (k % 5400 == 0) { val h = p.rooms[(k / 5400) % p.rooms.size]; for (t in 0 until 400) { val x = h.x0 + 0.4f + (h.x1 - h.x0 - 0.8f) * r.nextFloat(); val q = h.y0 + 0.4f + (h.y1 - h.y0 - 0.8f) * r.nextFloat(); if (p.clear(x, q, x, q, 0.3f) && p.way(0.7f, 0f, x, q) != null) { y.put(x, q, 0f); y.room = h; break } } }; if (k % 50 == 0) { a = if (r.nextInt(5) == 0) -1f else 1f; l = r.nextFloat() * 2f - 1f; y.yaw += (r.nextFloat() - 0.5f) * 2.6f }; if (k % 90 == 0) for (d in p.doors) if (!d.main && !d.locked && hypot(d.mx - y.x, d.my - y.y) < 1.6f) { c.px = y.x; c.py = y.y; c.open(d, ev) }
                c.pin = true; c.px = y.x; c.py = y.y; c.update(dt, ev); ev.clear(); p.update(dt); y.update(p, dt, a, l, c.bodies()); val e = depth(p, y.x, y.y); need(e < -0.16f) { "$id: ${-e} m from something at ${y.x}, ${y.y}, ${k * dt} s" }; need(p.roomAt(y.x, y.y, 0.35f) != null) { "$id: out of the house at ${y.x}, ${y.y}" }; seen.add(y.room?.name ?: "?") }
            need("hall" in seen) { "$id: never got into the corridor" }
            for (s in p.spots.filter { it.kind == "seat" }) { val q = floatArrayOf(s.x + cos(s.a) * 0.6f, s.y + sin(s.a) * 0.6f); p.push(q, StationPlan.R); y.put(q[0], q[1], 0f); y.sit(s); repeat(90) { y.update(p, dt, 0f, 0f, emptyList()) }; need(hypot(y.x - s.x, y.y - s.y) < 0.02f && y.eye - p.floor(s.x, s.y) < 1.45f) { "$id: not sat at ${s.x}, ${s.y}" }; y.stand(); repeat(90) { y.update(p, dt, 0f, 0f, emptyList()) }; need(y.seat == null && depth(p, y.x, y.y) < -0.2f && y.eye - p.floor(y.x, y.y) > 1.5f) { "$id: not up again from ${s.x}, ${s.y}" } }
            o.append("$id: ${seen.sorted()}; ") }; o.toString()
    }
}
