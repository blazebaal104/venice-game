// A robbery with real clients over a real server: three officers, the one whose phone runs it goes away in the middle. Compiled against the game core and the bakers jar (it needs the map); an argument: the port, or a whole address
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.net.*
import com.blazebaal.venice.core.hypot
import java.io.File
import kotlin.math.*

object RaidTest {
    @JvmStatic fun main(a: Array<String>) { val ok = run(a[0], a.getOrElse(1) { "app/src/main/assets" }); println(if (ok) "PASS" else "FAIL"); System.exit(if (ok) 0 else 1) }
    fun run(port: String, assets: String = "app/src/main/assets"): Boolean {
        var bad = 0; fun check(what: String, ok: Boolean) { println((if (ok) "ok    " else "FAIL  ") + what); if (!ok) bad++ }
        val url = if ("/" in port) port else "ws://127.0.0.1:$port/room/rapina/ws"; val world = WorldMap(MapData(File(assets, "venice.map").inputStream().buffered(1 shl 16)))
        val x0 = -483f; val y0 = 735f; val spot = (0 until 400).map { k -> floatArrayOf(x0 + cos(k * 2.4f) * k, y0 + sin(k * 2.4f) * k) }.first { p -> (0 until 12).all { world.solid(p[0] + cos(it * 0.52f) * 7f, p[1] + sin(it * 0.52f) * 7f) < 0.1f } }
        class One(name: String) { val post = Post(); val net = NetSession(url, name, 7, post); val cop = Raid.Cop(post.me); val raids = Raids(world, post) { net.serverNow() }; var paid = 0; val trail = ArrayDeque<FloatArray>(); var fire = 0f; val planner = RoutePlanner(world); var boss = false; init { cop.x = spot[0] + 90f; cop.y = spot[1]; net.start() } }
        val all = listOf("Anna", "Bruno", "Carla").map { One(it) }; val on = ArrayList(all); var last = System.nanoTime()
        fun step() { Thread.sleep(16); val n = System.nanoTime(); val dt = ((n - last) / 1e9f).coerceIn(0.001f, 0.1f); last = n
            for (o in on) { o.post.pump(); val c = o.raids.mine; val r = c?.raid; val t = r?.craft?.firstOrNull { q -> !q.police && !q.empty && r.men.any { it.craft == q.n && !it.out } }?.boat
                if (t != null) { if (o.trail.isEmpty() || hypot(o.trail.last()[0] - t.x, o.trail.last()[1] - t.y) > 1f) o.trail.addLast(floatArrayOf(t.x, t.y)); while (o.trail.size > 22) o.trail.removeFirst(); val a = o.trail.first(); o.cop.x += (a[0] - o.cop.x) * min(1f, dt * 2f); o.cop.y += (a[1] - o.cop.y) * min(1f, dt * 2f)
                    o.fire -= dt; if (o.fire <= 0f && r.stage >= Raid.Stage.CHASE && r.stageT > 4f) { o.fire = 0.5f; for (q in r.craft) if (!q.police && q.burst < 0f) o.raids.hitMotor(c, q.n, 0.1f) }; r.arrestable(o.cop.x, o.cop.y, 0f)?.let { if (o.fire < 0.2f) { o.fire = 1f; o.raids.cuff(c, it.n) } } }
                o.net.state(o.cop.x, o.cop.y, 0f, o.cop.h, 0f, 0f, o.cop.v, 0f, 0f, 0)
                o.raids.tick(dt, { w -> on.firstOrNull { it.post.me == w }?.cop }) { o.paid++ }; for (k in o.raids.cases) { o.boss = k.boss; k.out.clear(); if (k.boss) k.raid?.let { q -> for (b in q.craft) b.want?.let { w -> b.route(o.planner.routeFit(w[0], w[1], w[2], w[3], 2.3f, 1.9f)) }; q.noPatrol() } } } }
        fun until(s: Int, f: () -> Boolean): Boolean { val t = System.nanoTime(); while (System.nanoTime() - t < s * 1_000_000_000L) { step(); if (f()) return true }; return false }
        check("all three are in", until(20) { all.all { it.post.ready } }); all[0].raids.report((System.nanoTime() / 1000000 % 90000000).toInt(), "prova", spot[0], spot[1], 4242); check("all three are told", until(6) { all.all { it.raids.offers.isNotEmpty() } }); for (o in all) o.raids.answer(o.raids.offers[0])
        check("they go, and one phone runs it", until(25) { all.count { it.boss } == 1 && all.all { it.raids.mine?.raid?.stage?.let { s -> s >= Raid.Stage.CHASE } == true } }); var far = 0f; val t0 = System.nanoTime()
        until(5) { val r = all.firstOrNull { it.boss }?.raids?.mine?.raid; if (r != null) for (o in all) o.raids.mine?.raid?.craft?.forEach { c -> r.craft.getOrNull(c.n)?.let { far = max(far, hypot(it.boat.x - c.boat.x, it.boat.y - c.boat.y)) } }; false }; check("the same boats for all, within ${"%.1f".format(far)} m", far < 14f)
        val b = all.first { it.boss }; b.net.stop(); on.remove(b); check("the one who ran it is gone: another goes on", until(12) { on.count { it.boss } == 1 })
        check("it comes to an end, the same for both", until(150) { on.all { it.raids.cases.firstOrNull()?.raid?.stage == Raid.Stage.CLOSED } }); until(2) { false }; val e = on.map { o -> o.raids.cases.firstOrNull()?.raid?.men?.map { "${it.does}${it.by}" } }; println("      ${e[0]} in ${(System.nanoTime() - t0) / 1000000000} s"); check("the same arrests", e[0] == e[1] && e[0] != null); check("paid once each (${on.map { it.paid }})", on.all { it.paid <= 1 } && on.any { it.paid == 1 })
        for (o in on) o.net.stop(); return bad == 0
    }
}
