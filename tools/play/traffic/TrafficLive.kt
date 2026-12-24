// The traffic with real clients (NetSession, NpcRunner on its own thread) through a real room: a Node one (tools/play/test/server.mjs) or the game's own server.
// args: port or wss address. Three players near each other, one far; they look at the same boats at the same moments; one hangs up in the middle.
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.net.*
import java.io.File
import kotlin.math.*
import kotlin.math.hypot

object TrafficLive {
    @JvmStatic fun main(a: Array<String>) {
        val url = if (a[0].startsWith("ws")) a[0] else "ws://127.0.0.1:${a[0]}/room/traffico/ws"; val assets = File("app/src/main/assets"); val w = baker.Waters(assets); var bad = 0; fun check(n: String, ok: Boolean) { println((if (ok) "ok    " else "FAIL  ") + n); if (!ok) bad++ }
        class One(name: String, val x: Float, val y: Float) { val net = NetSession(url, name, Traffic.VERSION); val run = NpcRunner(w.world, w.catalog); var on = true; val o = ArrayList<FloatArray>(); val i = ArrayList<Int>(); val s = ArrayList<FloatArray>(); val was = HashMap<Int, FloatArray>()
            init { run.hour = 10f; run.clock = { net.serverNow() }; net.onTraffic = run::hear; net.onLink = run::relink; run.tell = net::tellTraffic; net.start() }
            fun see(): Map<Int, FloatArray> { run.sample(o, i, s); return i.indices.associate { i[it] to o[it].copyOf() } } }
        val all = listOf(One("uno", 400f, -300f), One("due", 560f, -340f), One("tre", 250f, -260f), One("quattro", 2200f, 3400f)); val t0 = System.nanoTime(); while (all.any { !it.net.online } && System.nanoTime() - t0 < 15e9) Thread.sleep(50); check("all four are in the room", all.all { it.net.online }); for (p in all) p.run.start()
        var n = 0; var sum = 0.0; var worst = 0f; var miss = 0; var jump = 0f; var cut = false; val T = 75; val at = System.nanoTime(); var seen = 0; var looks = 0; val handed = HashSet<Int>(); val by = HashMap<Int, Int>()
        while (true) { val t = (System.nanoTime() - at) / 1e9; if (t > T) break; if (!cut && t > 45) { cut = true; all[1].on = false; all[1].net.stop(); all[1].run.stop() }
            val live = all.filter { it.on }; for (p in live) { p.run.myId = p.net.myId; p.net.state(p.x, p.y, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0); p.run.input(p.x, p.y, 0f, 0f, live.filter { it !== p }.map { floatArrayOf(it.x, it.y, 0f, 0f, 0f) }) }; Thread.sleep(33)
            if (t < 15 || t in 45.0..52.0) { for (p in live) p.was.clear(); continue }; val m = live.map { it.see() }; seen += m[0].size; looks++
            for ((p, l) in live.zip(m)) for ((id, b) in l) { p.was[id]?.let { z -> jump = max(jump, hypot(b[0] - z[0], b[1] - z[1])) }; p.was[id] = b }; for ((k, p) in live.withIndex()) for (id in try { p.run.ours().map { it.id } } catch (e: Exception) { emptyList() }) { if (by.put(id, k).let { it != null && it != k }) handed.add(id) }
            for (k in 1 until m.size - 1) for ((id, b) in m[0]) if (hypot(b[0] - all[0].x, b[1] - all[0].y) < 330f) { val z = m[k][id]; if (z == null) miss++ else { val d = hypot(z[0] - b[0], z[1] - b[1]); n++; sum += d; worst = max(worst, d) } } }
        check("the same boats on all phones: $n places compared, %.2f m apart on average, %.1f at most, $miss missing".format(sum / n, worst), n > 3000 && sum / n < .8 && miss * 50 < n); check("nothing jumps: at most %.1f m between two looks".format(jump), jump < 3.5f)
        check("%.1f boats in sight on average, before and after one hung up; ${handed.size} went from one phone to another".format(seen / looks.toFloat()), seen > looks * 7); check("the one far away has his own: ${all[3].see().size}", all[3].see().size >= 6); println("a step of the worker takes %.2f ms".format(all[0].run.costMs))
        for (p in all) { p.net.stop(); p.run.stop() }; println(if (bad == 0) "PASS" else "$bad FAILED"); System.exit(if (bad == 0) 0 else 1)
    }
}
