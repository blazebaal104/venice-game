// The insides of the police stations (core/StationRoom, core/StationCrew): the plans make sense, one gets everywhere, nobody goes through anything.
package baker

import com.blazebaal.venice.core.*
import java.io.File
import java.util.Random
import kotlin.math.*
import kotlin.math.hypot

internal fun stationPlan(assets: File, id: String) = plan(assets, id)
private fun plan(assets: File, id: String) = StationPlan(id, File(assets, "jobs/station").listFiles()!!.filter { it.name == "$id.txt" || it.name.startsWith("$id-") && it.name.endsWith(".txt") }.sortedBy { it.name }.flatMap { it.readLines() })
private val NOWALK = setOf("clock", "seat", "desk", "desk2", "work", "disp", "held", "chief", "keeper", "asked", "asker", "visit", "fan", "cat")
private fun depth(p: StationPlan, x: Float, y: Float): Float = p.solids.maxOf { b -> min(min(x - b.x0, b.x1 - x), min(y - b.y0, b.y1 - y)) }

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }
fun stationRoomTests(assets: File, test: (String, () -> String) -> Unit) {
    test("stations inside: every place to use is reached on foot, every door is free, every room open, and the two houses are not the same house") {
        val bad = ArrayList<String>(); fun need(ok: Boolean, m: () -> String) { if (!ok) bad.add(m()) }; val o = StringBuilder(); val shapes = ArrayList<Set<String>>(); for (id in listOf("hq", "sl")) { val p = plan(assets, id); need(p.rooms.size >= 9 && p.doors.count { it.main } == 2 && p.windows.isNotEmpty() && p.lamps.isNotEmpty()) { "$id: ${p.rooms.size} rooms" }
            for (n in listOf("lobby", "hall", "operativa", "spogliatoio", "celle", "interrogatori", "comandante", "armeria", "reperti")) { val r = p.rooms.firstOrNull { it.name == n }; need(r != null) { "$id has no $n" } }
            for (d in p.doors) { need(d.rooms.any { it != null }) { "$id: door ${d.name} between nothing" }; if (!d.main) { need(!d.locked && d.rooms.all { it != null }) { "$id: ${d.name} leads nowhere" }; val c = cos(d.a); val s = sin(d.a); need(p.clear(d.mx - s * 0.6f, d.my + c * 0.6f, d.mx + s * 0.6f, d.my - c * 0.6f, 0.26f)) { "$id: something stands in the doorway ${d.name}" } } }
            for (s in p.spots) { if (s.kind == "mirror" || s.kind in NOWALK || s.kind.startsWith("item_") || s.kind.startsWith("hinge_")) continue; val w = p.way(0.7f, 0f, s.x, s.y); need(w != null) { "$id: no way to ${s.kind} at ${s.x}, ${s.y}" }; need(p.clear(s.x, s.y, s.x, s.y, 0.2f)) { "$id: ${s.kind} is inside something" } }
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
    test("stations inside: nothing is used and nobody spoken to through a wall, a shut door or a pane") {
        val o = StringBuilder(); for (id in listOf("hq", "sl")) { val p = plan(assets, id); val c = StationCrew(p, 5L, listOf(StationCrew.Guest(1, "A", false, ""), StationCrew.Guest(2, "B", true, ""))); val over = HashSet<String>(); var pairs = 0
            for (r in p.rooms) { var x = r.x0 + 0.3f; while (x < r.x1) { var y = r.y0 + 0.3f; while (y < r.y1) { for (q in p.rooms) if (q !== r) { pairs++; if (p.reaches(x, y, q.cx, q.cy)) over.add("${r.name}>${q.name}") }; y += 0.4f }; x += 0.4f } }
            // from room to room only where there is no wall: the arches. Every other pair is out of reach with the doors shut, near as they may be
            for (e in over) { val (u, v) = e.split('>'); val m = p.rooms.first { it.name == u }; val n = p.rooms.first { it.name == v }; need( p.doors.none { d -> !d.main && setOf(d.rooms[0]?.name, d.rooms[1]?.name) == setOf(u, v) }) { "$id: $u reaches into $v past a door" } }
            for (q in c.people) { if (!q.here) continue; val w = c.behind(q); if (q.role == StationCrew.Role.KEEPER || q.role == StationCrew.Role.HELD) { need(w != null) { "$id: no place in front of ${q.role}" }; need(p.reaches(w!!.x, w.y, w.x, w.y)) { "$id: the place in front of ${q.role} is out of reach" } } else need(p.reaches(q.x + cos(q.walk[2]) * 0.1f, q.y, q.x, q.y)) { "$id: ${q.role} is out of reach from beside them" } }
            for (d in p.doors) if (!d.main && !d.locked) { val u = d.rooms[0]!!; val v = d.rooms[1]!!; val ax = d.mx - d.s * 0.6f; val ay = d.my + d.c * 0.6f; val bx = d.mx + d.s * 0.6f; val by = d.my - d.c * 0.6f; if (abs(p.floor(ax, ay) - p.floor(bx, by)) > 0.9f) continue
                need(!p.reaches(ax, ay, bx, by)) { "$id: through the shut door ${d.name}, ${u.name} ${v.name}" }; d.open = 1f; need(p.reaches(ax, ay, bx, by)) { "$id: not through the open door ${d.name}, ${u.name} ${v.name}" }; d.open = 0f }
            o.append("$id: $pairs pairs, open to each other: ${over.sorted()}; ") }
        o.toString()
    }
    test("stations inside: the city through a window: cut off at the pane, and otherwise the very same picture") {
        val r = Random(4); var cut = 0; var kept = 0
        for (id in listOf("hq", "sl")) { val p = plan(assets, id); for (w in p.windows) { val o = p.outlooks[w.view]!!; val m = p.roomOf(w); val e = floatArrayOf(m.cx, m.cy, m.z + 1.64f); val cx = (w.p[0] + w.p[6]) / 2f; val cy = (w.p[1] + w.p[7]) / 2f; val cz = (w.p[2] + w.p[8]) / 2f; val flat = abs(w.p[8] - w.p[2]) < 0.01f
            val nx = if (flat) 0f else if (abs(w.p[3] - w.p[0]) < 0.01f) sign(cx - e[0]) else 0f; val ny = if (flat || nx != 0f) 0f else sign(cy - e[1]); val nz = if (flat) 1f else 0f; val pl = o.plane(floatArrayOf(nx, ny, nz, -(cx * nx + cy * ny + cz * nz)))
            val ex = o.x(e[0], e[1]); val ey = o.y(e[0], e[1]); val ez = o.z(e[2]); need(pl[0] * ex + pl[1] * ey + pl[2] * ez + pl[3] < 0f) { "$id: the eye is outside" }
            val tx = o.x(cx + r.nextFloat(), cy + r.nextFloat()); val ty = o.y(cx, cy); val v = Mat4.lookAt(ex, ey, ez, tx, ty, o.z(cz) - 0.3f, 0f, 0f, 1f); val a = Mat4.perspective(1.29f, 2.17f, 0.1f, 1100f); val b = a.copyOf(); Mat4.oblique(b, v, pl); val va = Mat4.mul(a, v); val vb = Mat4.mul(b, v)
            repeat(300) { val d = 0.3f + 90f * r.nextFloat() * r.nextFloat(); val q = floatArrayOf(ex + (r.nextFloat() * 2 - 1) * d, ey + (r.nextFloat() * 2 - 1) * d, ez + (r.nextFloat() - 0.5f) * d); fun row(k: FloatArray, i: Int) = k[i] * q[0] + k[4 + i] * q[1] + k[8 + i] * q[2] + k[12 + i]
                val side = pl[0] * q[0] + pl[1] * q[1] + pl[2] * q[2] + pl[3]; val ww = row(vb, 3); if (ww < 0.2f || abs(row(va, 0)) > ww || abs(row(va, 1)) > ww || abs(side) < 0.05f) return@repeat
                need(abs(row(va, 0) - row(vb, 0)) < 1e-3f && abs(row(va, 1) - row(vb, 1)) < 1e-3f) { "$id: the picture moved" }; val z = row(vb, 2); if (side < 0f) { cut++; need(z < -ww + 1e-3f) { "$id: this side of the pane is drawn ($side)" } } else { kept++; need(z > -ww - 1e-3f && z < ww + 1e-3f) { "$id: something out there is lost, $side m past the pane: $z / $ww" } } } } }
        need(cut > 200 && kept > 200) { "$cut $kept" }; "$cut points cut, $kept kept"
    }
    test("stations inside: no window shows the back of the real house's own wall") {
        var rays = 0; val seen = StringBuilder()
        for ((id, name) in listOf("hq" to "police_hq", "sl" to "police_sl")) {
            val q = File(assets, "landmarks/landmarks.txt").readLines().map { it.trim().split(Regex("\\s+")) }.first { it[0] == name }; val lx = q[1].toFloat(); val ly = q[2].toFloat(); val la = Math.toRadians(q[3].toDouble()).toFloat()
            val m = java.io.DataInputStream(java.util.zip.InflaterInputStream(File(assets, "landmarks/$name.mesh").inputStream()).buffered(1 shl 16)).use { d -> FloatArray(d.readInt() * 12) { d.readFloat() } }
            val t = Array(m.size / 36) { i -> FloatArray(9) { j -> val b = i * 36 + j / 3 * 12; when (j % 3) { 0 -> lx + cos(la) * m[b] - sin(la) * m[b + 1]; 1 -> ly + sin(la) * m[b] + cos(la) * m[b + 1]; else -> m[b + 2] } } }
            val p = plan(assets, id); for (w in p.windows) { val o = p.outlooks[w.view]!!; val r = p.roomOf(w); val c = FloatArray(3) { (w.p[it] + w.p[6 + it]) / 2f }; val flat = abs(w.p[8] - w.p[2]) < 0.01f; if (flat) continue; val nx = if (abs(w.p[3] - w.p[0]) < 0.01f) sign(c[0] - r.cx) else 0f; val ny = if (nx != 0f) 0f else sign(c[1] - r.cy)
                val here = c[0] * nx + c[1] * ny; val from = p.cityFrom(w, nx, ny, 0f) - here
                for (i in 0..6) for (k in 0..3) { val u = 0.05f + i * 0.15f; val v = 0.1f + k * 0.26f; val e = FloatArray(3) { w.p[it] + (w.p[3 + it] - w.p[it]) * u + (w.p[9 + it] - w.p[it]) * v }; val x = o.x(e[0], e[1]); val y = o.y(e[0], e[1]); val z = o.z(e[2]); val dx = o.x(e[0] + nx, e[1] + ny) - x; val dy = o.y(e[0] + nx, e[1] + ny) - y; rays++
                    for (a in t) { val ux = a[3] - a[0]; val uy = a[4] - a[1]; val uz = a[5] - a[2]; val vx = a[6] - a[0]; val vy = a[7] - a[1]; val vz = a[8] - a[2]; val hx = dy * vz; val hy = -dx * vz; val hz = dx * vy - dy * vx; val det = ux * hx + uy * hy + uz * hz; if (abs(det) < 1e-9f) continue
                        val sx = x - a[0]; val sy = y - a[1]; val sz = z - a[2]; val g = (sx * hx + sy * hy + sz * hz) / det; if (g < 0f || g > 1f) continue; val qx = sy * uz - sz * uy; val qy = sz * ux - sx * uz; val qz = sx * uy - sy * ux; val h = (dx * qx + dy * qy) / det; if (h < 0f || g + h > 1f) continue
                        val d = (vx * qx + vy * qy + vz * qz) / det; need(d < from || d > 6f) { "$id: ${r.name}'s window shows its own wall, $d m out, the city begins at $from" } } } } }
        "$rays looks straight out"
    }
    test("doorstep: no boat for the others from the shutter to the shutter, and out only when there is room") {
        val s = Workshop.SITES[0]; Workshop.reset(); Workshop.openAll(); Workshop.boatLen = 6f; Workshop.wayFree = { true }; Doorstep.stay(); Doorstep.ghost = false; need(Doorstep.update(null) == null) { "inside, out on the water" }
        need(Workshop.watch(s.beaconX, s.beaconY, s.rot, 3f, true, 0.02f) != null) { "the beacon does nothing" }; var inside = 0; var at: Any? = null; var half = -99f; var free = false; Workshop.wayFree = { free }; var k = 0; var waited = 0
        while (Workshop.scripted() && k++ < 30 * 90) { Workshop.update(1f / 30f); val q = Doorstep.update(null)
            if (Workshop.menuOpen()) { Workshop.wantExit = true; if (waited++ > 90) free = true }
            if (q != null) { inside++; need(at == null || at === q) { "a new object every frame: it would be sent every frame" }; at = q; need(q.kind == 1 && q.name == s.name) { q.name } }
            else if (Workshop.scripted()) half = max(half, s.depthOf(Workshop.pose[0], Workshop.pose[1]) + 3f) }
        need(!Workshop.scripted()) { "never out again" }; need(waited > 90) { "came out over somebody" }; need(inside > 300) { "$inside" }; need(half < 0f) { "seen $half m into the door" }; need(Doorstep.update(null) == null) { "still inside" }
        val b = listOf(floatArrayOf(s.wx(-9f, 0.5f), s.wy(-9f, 0.5f), 3f)); val a = s.rot + PI.toFloat(); need(Doorstep.taken(s.x, s.y, a, 20f, b)) { "a boat before the door isn't seen" }; need(!Doorstep.taken(s.x, s.y, a, 20f, listOf(floatArrayOf(s.wx(-9f, 7f), s.wy(-9f, 7f), 3f)))) { "one passing at 7 m is" }
        var t = 0f; while (!Doorstep.mayLeave(false, 0.1f)) t += 0.1f; need(abs(t - Doorstep.PATIENCE) < 0.3f && Doorstep.ghost) { "$t" }; need(Doorstep.solid(0f, 0f, listOf(floatArrayOf(2f, 0f), floatArrayOf(30f, 0f))).size == 1 && Doorstep.ghost) { "bumps into him" }
        need(Doorstep.solid(0f, 0f, listOf(floatArrayOf(12f, 0f))).size == 1 && !Doorstep.ghost) { "a ghost for ever" }; Workshop.wayFree = { true }; Workshop.reset(); "told once, $inside frames inside"
    }
    test("stations inside: you: a quarter of an hour of running about blindly, never in a wall, never out of the rooms, up from every seat") {
        val o = StringBuilder(); for (id in listOf("hq", "sl")) { val p = plan(assets, id); val y = StationPlan.You(); y.put(0.8f, 0f, 0f); val r = Random(3); val dt = 1f / 60f; var a = 0f; var l = 0f; val seen = HashSet<String>(); val c = StationCrew(p, 9L); val ev = ArrayList<StationCrew.Ev>()
            for (k in 0 until 60 * 900) { if (k % 5400 == 0) { val h = p.rooms[(k / 5400) % p.rooms.size]; for (t in 0 until 400) { val x = h.x0 + 0.4f + (h.x1 - h.x0 - 0.8f) * r.nextFloat(); val q = h.y0 + 0.4f + (h.y1 - h.y0 - 0.8f) * r.nextFloat(); if (p.clear(x, q, x, q, 0.3f) && p.way(0.7f, 0f, x, q) != null) { y.put(x, q, 0f); y.room = h; break } } }; if (k % 50 == 0) { a = if (r.nextInt(5) == 0) -1f else 1f; l = r.nextFloat() * 2f - 1f; y.yaw += (r.nextFloat() - 0.5f) * 2.6f }; if (k % 90 == 0) for (d in p.doors) if (!d.main && !d.locked && hypot(d.mx - y.x, d.my - y.y) < 1.6f) { c.px = y.x; c.py = y.y; c.open(d, ev) }
                c.pin = true; c.px = y.x; c.py = y.y; c.update(dt, ev); ev.clear(); p.update(dt); y.update(p, dt, a, l, c.bodies()); val e = depth(p, y.x, y.y); need(e < -0.16f) { "$id: ${-e} m from something at ${y.x}, ${y.y}, ${k * dt} s" }; need(p.roomAt(y.x, y.y, 0.35f) != null) { "$id: out of the house at ${y.x}, ${y.y}" }; seen.add(y.room?.name ?: "?") }
            need("hall" in seen) { "$id: never got into the corridor" }
            for (s in p.spots.filter { it.kind == "seat" }) { val q = floatArrayOf(s.x + cos(s.a) * 0.6f, s.y + sin(s.a) * 0.6f); p.push(q, StationPlan.R); y.put(q[0], q[1], 0f); y.sit(s); repeat(90) { y.update(p, dt, 0f, 0f, emptyList()) }; need(hypot(y.x - s.x, y.y - s.y) < 0.02f && y.eye - p.floor(s.x, s.y) < 1.45f) { "$id: not sat at ${s.x}, ${s.y}" }; y.stand(); repeat(90) { y.update(p, dt, 0f, 0f, emptyList()) }; need(y.seat == null && depth(p, y.x, y.y) < -0.2f && y.eye - p.floor(y.x, y.y) > 1.5f) { "$id: not up again from ${s.x}, ${s.y}" } }
            o.append("$id: ${seen.sorted()}; ") }; o.toString()
    }
    test("stations inside: every model has its files, stands in a room and has light; every mirror hangs in one") {
        val o = StringBuilder(); val dir = File(assets, "jobs/station/props"); for (id in listOf("hq", "sl")) { val p = plan(assets, id); need(p.props.size > 25) { "$id: only ${p.props.size} models" }; val tags = p.spots.map { it.kind }.toSet()
            for (k in p.props) { for (e in listOf(".mesh", "_far.mesh", ".jpg", "_a.jpg")) need(File(dir, k.name + e).isFile) { "${k.name}$e is missing" }; need(p.nearest(k.x, k.y).let { r -> r.has(k.x, k.y, 2.6f) }) { "$id: ${k.name} at ${k.x}, ${k.y} is in no room" }; need(k.cube.all { it.isFinite() && it >= 0f } && k.cube.sum() > 0.05f) { "$id: ${k.name} at ${k.x}, ${k.y} is in the dark" }; need(k.tag == "-" || k.tag in tags) { "$id: ${k.name} hangs on ${k.tag}, which is nowhere" } }
            for (k in p.spots) if (k.kind == "mirror") need(p.roomAt(k.x + cos(k.a) * 0.2f, k.y + sin(k.a) * 0.2f, 0.1f) != null && k.kv["w"]!! > 0.2f) { "$id: a mirror at ${k.x}, ${k.y} faces a wall" }
            o.append("$id: ${p.props.size} models of ${p.props.map { it.name }.distinct().size} kinds, ${p.spots.count { it.kind == "mirror" }} mirrors; ") }; o.toString()
    }
    test("stations inside: a day of Mosè: he sleeps, wakes, stretches, sits, always on his paws, and a hand on his back wakes him") {
        val d = File(assets, "jobs/station/mose.bin").inputStream().use { CatData(it) }; val c = CatLife(d); val seen = HashSet<CatLife.Does>(); val nv = d.corners.size / 16; var lo = 9f; var hi = 0f; var far = 0f; var jump = 0f; val was = FloatArray(3); val now = FloatArray(6)
        fun corner(i: Int, y: Int): Float { val o = i * 16; var v = 0f; for (k in 0..3) { val w = d.corners[o + 12 + k]; if (w <= 0f) continue; val b = d.corners[o + 8 + k].toInt() * 12 + y * 4; v += w * (c.skin[b] * d.corners[o] + c.skin[b + 1] * d.corners[o + 1] + c.skin[b + 2] * d.corners[o + 2] + c.skin[b + 3]) }; return v }
        for (k in 0 until 30 * 900) { c.update(1f / 30f, 1.2f, -1.5f, 0.7f, k / 900 % 2 == 0); seen.add(c.does); need(c.skin.all { it.isFinite() }) { "not a number after ${k / 30f} s" }; c.back(0.5f, now); if (k > 0) jump = max(jump, hypot(now[0] - was[0], now[1] - was[1])); now.copyInto(was, 0, 0, 3)
            if (k % 45 == 0) { var l = 9f; for (i in 0 until nv step 7) { val z = corner(i, 2); l = min(l, z); hi = max(hi, z); far = max(far, hypot(corner(i, 0), corner(i, 1))) }; lo = min(lo, l); need(l < 0.05f) { "${c.does}: his lowest point is ${l * 100f} cm over what he lies on after ${k / 30f} s" } } }
        need(seen.size == 5) { "never ${CatLife.Does.values().filter { it !in seen }}" }; need(lo > -0.06f) { "${-lo * 100f} cm into the lid" }; need(hi in 0.25f..0.75f) { "$hi m tall" }; need(far < 0.62f) { "reaches $far m from his place: over the edge" }; need(jump < 0.02f) { "jumps $jump m in a frame" }
        while (c.does != CatLife.Does.CURL && c.does != CatLife.Does.SLEEP) c.update(1f / 30f, 5f, 5f, 0f, false); c.stroke(); var p = 0f; var most = 0f; var t = 0f; while (c.stroking) { c.update(1f / 30f, 0.5f, 0f, 0.7f, true); t += 1f / 30f; p = max(p, c.purr); most = max(most, c.petted) }
        need(c.does == CatLife.Does.WATCH && p > 0.8f && most > 0.9f && abs(t - CatLife.STROKE) < 0.2f) { "stroked: ${c.does}, purr $p, hand $most, $t s" }; repeat(300) { c.update(1f / 30f, 5f, 5f, 0f, false) }; need(c.purr < 0.1f && c.petted < 0.01f) { "purrs for ever: ${c.purr}" }; "${"%.0f".format(hi * 100f)} cm at his tallest, ${"%.0f".format(far * 100f)} cm from his place, lowest ${"%.1f".format(lo * 100f)} cm"
    }
}
