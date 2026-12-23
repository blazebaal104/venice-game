// The chase after armed people played from the first order to the surrender by a stand-in for the player: the police boat with its own
// tuning, a Pilot at the wheel, a hand that aims with a delay and an error (core/Armed, core/Sidearm).
package baker

import com.blazebaal.venice.core.*
import java.io.File
import kotlin.math.*
import kotlin.math.hypot

private fun need(ok: Boolean, m: () -> String) { if (!ok) throw Exception(m()) }

fun armedTests(assets: File, world: WorldMap, test: (String, () -> String) -> Unit) {
    test("pistol: twelve rounds, a reload, the kick comes back down") {
        val g = Sidearm(3L); val ev = ArrayList<Sidearm.Ev>(); g.draw(ev); var t = 0f; var shots = 0; var most = 0f; var last = 0f
        while (t < 12f) { t += 1f / 60f; g.update(1f / 60f, 0.3f, ev); if (g.trigger(ev)) shots++; most = max(most, g.kick); if (g.reload >= 0f) last = g.kick }
        need(shots in 25..60) { "$shots shots" }; need(most in 0.04f..0.35f) { "kick $most" }; need(ev.count { it == Sidearm.Ev.MAG_IN } >= 2) { "$ev" }; need(abs(last) < 0.01f) { "never still: $last" }; "$shots shots in 12 s, kick up to %.0f deg".format(most * 57.3f)
    }
    test("armed chase: from the flight to the surrender on real canals") {
        val out = StringBuilder(); var won = 0; val pts = CallPoint.parse(File(assets, "taxi_points.txt").readLines()); JobRules.parse(File(assets, "jobs/jobs.txt").readText())
        for (k in 0 until 6) for (skill in listOf(1f, 0f)) {
            val bot = PoliceBot(world, pts); val rule = JobRules.boats.getValue("polizia"); val sp = listOf(-755f to -250f, 233f to -441f, -483f to 735f, 234f to 1059f, -1096f to -664f, 77f to -275f)[k]; val me = Boat(sp.first, sp.second, 0f); me.topK = rule.topK(2); me.thrustK = rule.thrustK(2); me.turnK = rule.turn
            val at = Pursuit.place(world, me.x, me.y, java.util.Random(40L + k)) { a, b, c, d -> bot.fit(a, b, c, d) } ?: continue
            var c = PoliceCalls.next(90L + k, 20, rule.topKmh(2), 2026, 12, night = true, only = PoliceCall.Kind.SMUGGLE); var z = 0L; while (!c.flees && z < 40) { z++; c = PoliceCalls.next(90L + k + z * 31, 20, rule.topKmh(2), 2026, 12, night = true, only = PoliceCall.Kind.SMUGGLE) }
            val p = Pursuit(world, c, pts); p.begin(at[0], at[1], at[2], 60f); me.x = at[0] - cos(at[2]) * 30f; me.y = at[1] - sin(at[2]) * 30f; me.heading = at[2]; if (world.solid(me.x, me.y) > 0.2f) { me.x = at[0]; me.y = at[1] }
            val a = Armed(world, p, 5L + k); p.armed = a; val pilot = Pilot(world); var plan = 0f; val ev = ArrayList<Pursuit.Ev>(); val av = ArrayList<Armed.Ev>(); val gv = ArrayList<Sidearm.Ev>(); val dt = 1f / 30f; var t = 0f; val hits = HashMap<Armed.On, Int>(); var end = 0f; val eye = FloatArray(3); val dir = FloatArray(3); val pull = FloatArray(2); val at2 = HashMap<Armed.Step, Float>(); var theirs = 0; var pop = 0f; var steps = 0; val lines = LinkedHashSet<String>()
            p.order(ev)
            while (t < 420f && a.step != Armed.Step.FAILED && !(a.step == Armed.Step.OVER && a.stepT > 3f) && p.phase != Pursuit.Phase.LOST) {
                t += dt; ev.clear(); av.clear(); gv.clear(); p.want?.let { w -> p.route(bot.fit(w[0], w[1], w[2], w[3])) }
                me.others = p.boxes(); pilot.extra = if (p.phase == Pursuit.Phase.FLEE && p.dist < 30f) emptyList() else me.others; plan -= dt; if (plan <= 0f) { plan = if (p.dist > 150f) 2.5f else 0.8f; pilot.follow(if (p.dist < 90f && Pilot.sees(world, me.x, me.y, p.boat.x, p.boat.y)) floatArrayOf(me.x, me.y, p.boat.x, p.boat.y) else bot.fit(me.x, me.y, p.boat.x, p.boat.y) ?: floatArrayOf(me.x, me.y, p.boat.x, p.boat.y)) }
                pilot.drive(dt, me, if (a.step >= Armed.Step.STOPPED) (if (p.dist < 22f) 0f else 7f) else if (p.dist < 26f) abs(p.boat.surge) + (p.dist - 18f) * 0.4f else 60f); for (q in 0 until 2) me.update(dt / 2, pilot.throttle, pilot.steer, world); me.impact = 0f
                p.update(dt, me.x, me.y, me.heading, me.surge, ev); if (p.phase == Pursuit.Phase.SPOT || p.phase == Pursuit.Phase.ORDER) { p.order(ev); if (p.phase == Pursuit.Phase.ORDER || p.phase == Pursuit.Phase.SPOT) continue }
                a.update(dt, me.x, me.y, me.heading, me.surge, av)
                if (a.wantsHelp) { a.asked(); for (i in 0..1) { val q = Pursuit.place(world, me.x, me.y, java.util.Random(7L * k + i)) { x, y, u, v -> bot.fit(x, y, u, v) } ?: continue; a.join(Armed.Mate(i + 2, "due", q[0], q[1], q[2], world)) } }
                for (m in a.mates) { m.want?.let { w -> m.route(bot.fit(w[0], w[1], w[2], w[3], 2.65f, 2.45f)) }; val x = m.boat.x; val y = m.boat.y; pop = max(pop, 0f); need(world.solid(x, y) < 0.9f) { "a patrol on land" } }
                eye[0] = me.x; eye[1] = me.y; eye[2] = 2f; if (a.free) a.gun.draw(gv); a.gun.update(dt, 0.4f, gv)
                if (a.free && skill > 0f && p.seen && p.dist < 90f) { val m = a.spot(a.motorAt); val ey = Pilot.wrap(atan2(m[1] - eye[1], m[0] - eye[0]) - me.heading - a.gun.yaw); val ep = atan2(m[2] - eye[2], hypot(m[0] - eye[0], m[1] - eye[1])) - a.gun.pitch; a.gun.drag(ey.coerceIn(-0.9f, 0.9f) * dt * 2.5f, ep * dt * 2.5f); a.assist(dt, eye, me.heading, pull); a.gun.drag(pull[0], pull[1]); if (hypot(ey, ep) < 0.03f && a.gun.sinceShot > 0.6f && a.gun.trigger(gv)) { a.gun.aim(me.heading, dir); a.shoot(eye, dir, emptyList(), av) } }
                for (e in av) when (e) { is Armed.Ev.Hit -> if (e.by) hits[e.on] = (hits[e.on] ?: 0) + 1; is Armed.Ev.Theirs -> theirs++; is Armed.Ev.Say -> lines.add("${e.step}/${e.who}"); else -> { } }
                if (a.step !in at2) at2[a.step] = t
            }
            end = t; if (skill > 0f && a.step == Armed.Step.OVER) won++
            out.append("\n   $k ${if (skill > 0f) "shooting" else "only following"}: ${a.step} ${p.phase} after %.0f s, steps ${at2.entries.joinToString { "${it.key} %.0f".format(it.value) }}, my hits $hits, theirs $theirs, my boat %.2f, ring ${a.mates.map { "%.1f m %s".format(hypot(it.boat.x - p.boat.x, it.boat.y - p.boat.y), it.set) }}, lines ${lines.size}".format(end, a.mine))
        }
        need(won >= 4) { "won only $won: $out" }; out.toString()
    }
}
