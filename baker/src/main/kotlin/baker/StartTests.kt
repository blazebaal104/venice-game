package baker

import com.blazebaal.venice.core.*
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.*

/** how a job starts (core/StartLoad, core/BerthBake): no black screen, no second start, and little to wait for */
fun startTests(assets: File, world: WorldMap, test: (String, () -> String) -> Unit) {
    fun parts() = listOf(StartLoad.Part("posti", "a", 1f), StartLoad.Part("città", "b", 6f), StartLoad.Part("vista", "c", 3f))
    class Clock { var t = 1_000_000_000L; fun go(s: Float) { t += (s * 1e9f).toLong() } }
    test("starts: ten taps begin a job once, and giving up or ending leaves nothing behind") {
        val k = Clock(); val l = StartLoad { k.t }; check(l.begin("merci", "Merci", "", true, parts())); val turn = l.turn
        repeat(10) { k.go(0.2f); l.tick(); check(!l.begin("merci", "Merci", "", true, parts())) { "tap $it began another" }; check(!l.begin("taxi", "Taxi", "", true, parts())) }
        check(l.turn == turn && l.key == "merci"); l.askCancel(); check(l.takeCancel() && !l.takeCancel()) { "cancel is taken once" }; l.stop(); check(!l.busy && !l.takeCancel())
        check(l.begin("taxi", "Taxi", "", true, parts())) { "after giving up nothing begins" }; check(l.parts.all { it.done == 0f } && !l.takeCancel()) { "something of the first one is left" }
        for (p in l.parts) l.set(p.id, 1f); check(l.ready); var n = 0; while (!l.settled()) { check(l.busy); n++ }; check(n == StartLoad.SETTLE) { "$n pictures behind the screen" }
        l.open(); check(!l.busy); k.go(0.5f); l.tick(); k.go(0.6f); l.tick(); check(l.phase == StartLoad.Phase.IDLE); l.noReturn(); l.story()
    }
    test("starts: the bar goes after what is there, always on, never back, and is alive while nothing comes") {
        val k = Clock(); val l = StartLoad { k.t }; l.begin("polizia", "P", "", true, parts()); var was = l.bar(); val rnd = java.util.Random(4); var still = 0f
        for (i in 0 until 900) { k.go(0.016f); l.tick(); if (i == 60) l.set("posti", 1f); if (i in 100..500 && i % 25 == 0) l.set("città", (i - 100) / 400f * (0.8f + rnd.nextFloat() * 0.2f)); if (i == 510) l.set("città", 1f)
            val b = l.bar(); check(b >= was) { "back from $was to $b" }; check(b <= l.real() + StartLoad.CREEP + 0.001f || b == was) { "$b shown, ${l.real()} there" }; still = if (b - was < 1e-6f) still + 0.016f else 0f; check(still < 0.6f) { "stood still at $b" }; was = b }
        l.set("città", 0.2f); check(l.part("città")!!.done == 1f) { "a part went back" }; l.set("vista", Float.NaN); check(l.part("vista")!!.done == 0f); "to %.2f with ${"%.2f".format(l.real())} there".format(was)
    }
    test("starts: one that hangs says so and can be tried again; the phone put away is no waiting") {
        val k = Clock(); val l = StartLoad { k.t }; l.begin("pesca", "P", "", true, parts()); l.set("posti", 1f); var up = 0f; while (!l.tick()) { k.go(0.1f); up += 0.1f; check(up < 20f) { "it never gives up" } }
        check(l.phase == StartLoad.Phase.FAILED && l.busy) { "a tap could begin another under it" }; check(!l.begin("taxi", "T", "", true, parts())); l.askRetry(); check(l.takeRetry() && l.phase == StartLoad.Phase.LOADING && l.part("posti")!!.done == 1f) { "what was there is lost" }
        k.go(600f); check(!l.tick()) { "ten minutes in the background count as waiting" }; check(l.age() < 3f) { "${l.age()}" }
        // something comes all the time, but it never ends
        val m = StartLoad { k.t }; m.begin("taxi", "T", "", true, parts()); var s = 0f; while (!m.tick()) { k.go(0.5f); s += 0.5f; m.set("città", s / 200f); check(s < 90f) }; "gives up after %.0f s of nothing, %.0f in all".format(up, s)
    }
    test("starts: every berth is ready in the APK, the same the game would work out, and reading them is nothing") {
        val edits = MapEdits.parse(File(assets, "map_edits.txt").takeIf { it.isFile }?.readText() ?: ""); val stops = StopLayout.build(edits.stopLines(File(assets, "landmarks/actv.txt").readLines()), world).stops
        val h = BerthBake.heights(File(assets, "landmarks/landmarks.txt").readLines(), edits) { n -> File(assets, "landmarks/$n.mesh").takeIf { it.isFile }?.inputStream()?.use { FleetBake.readMesh(it) } }
        val a = BerthBake.all(File(assets, "taxi_points.txt").readLines(), stops, world, h); val f = ByteArrayOutputStream(); BerthBake.write(a, f); BerthBake.read(f.toByteArray().inputStream()); val t = System.nanoTime(); val b = BerthBake.read(f.toByteArray().inputStream()); val ms = (System.nanoTime() - t) / 1e6
        fun v(p: CallPoint) = listOf(p.x, p.y, p.nx, p.ny, p.half, p.exitX, p.exitY, p.midX, p.midY).map { it.toRawBits() } + p.kind + p.name.hashCode()
        check(a.size == b.size && a.indices.all { v(a[it]) == v(b[it]) }) { "changed on the way" }; check(a.size > 300) { "${a.size} berths" }; check(ms < 60) { "%.0f ms".format(ms) }
        JobRules.parse(File(assets, "jobs/jobs.txt").readText()); for (j in JobRules.boats.keys) check(JobRules.bases.none { it.job == j } || JobRules.start(j, b, 0f, 0f) != null) { "$j has nowhere to begin" }
        "${a.size} berths of ${File(assets, "taxi_points.txt").readLines().size}, ${f.size() / 1024} KB, %.1f ms".format(ms)
    }
    test("limits: what a job's first view has to read from the APK") {
        JobRules.parse(File(assets, "jobs/jobs.txt").readText()); val pts = CallPoint.onStops(CallPoint.parse(File(assets, "taxi_points.txt").readLines()), StopLayout.build(File(assets, "landmarks/actv.txt").readLines(), world).stops, world); val out = ArrayList<String>()
        for (j in JobRules.boats.keys) { val st = JobRules.start(j, pts, 0f, 0f) ?: continue; var n = 0; val (hx, hy) = world.tileCoords(st.x, st.y)
            for (y in hy - 3..hy + 3) for (x in hx - 3..hx + 3) if (world.map.hasTile(x, y)) { val (ox, oy) = world.map.tileOrigin(x, y); if (kotlin.math.hypot(ox + TILE_SIZE / 2f - st.x, oy + TILE_SIZE / 2f - st.y) < 200f + TILE_SIZE * 0.57f) n++ }
            check(n <= 24) { "$j: $n pieces of city before it can start" }; out.add("$j $n") }
        check(out.size >= 5); out.joinToString()
    }
}
