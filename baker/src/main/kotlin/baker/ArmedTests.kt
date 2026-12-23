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
    test("suspects run: from near you, their way found late, they are off and seldom hit anything") {
        val pts = CallPoint.parse(File(assets, "taxi_points.txt").readLines()); JobRules.parse(File(assets, "jobs/jobs.txt").readText()); val out = StringBuilder(); var stops = 0; var slowest = 0f; var chases = 0; var meant = 0; var worst = 0f; var sum = 0.0; var cnt = 0
        for ((n, sp) in listOf(floatArrayOf(-483f, 735f, 5.76f), floatArrayOf(-755f, -250f, 0.6f), floatArrayOf(234f, 1059f, 1.2f), floatArrayOf(77f, -275f, 0.3f), floatArrayOf(-1096f, -664f, 2.4f), floatArrayOf(233f, -441f, 0f)).withIndex()) for (k in 0 until 6) {
            val bot = PoliceBot(world, pts); var z = 700L + k * 97 + n; var c = PoliceCalls.next(z, 20, 110f, 2026, 12, null, true, PoliceCall.Kind.SMUGGLE); while (!c.flees) c = PoliceCalls.next(++z, 20, 110f, 2026, 12, null, true, PoliceCall.Kind.SMUGGLE)
            var at: FloatArray? = null; for (d in floatArrayOf(32f, 24f, 45f, 16f)) { val q = (0 until 24).map { sp[2] + (if (it % 2 == 0) 1 else -1) * (it / 2) * 0.26f }.firstOrNull { a -> (2..(d / 2f).toInt() + 5).all { world.solid(sp[0] + cos(a) * it * 2f, sp[1] + sin(a) * it * 2f) < 0.1f } }; if (q != null) { at = floatArrayOf(sp[0] + cos(q) * d, sp[1] + sin(q) * d, q); break } }; val s0 = at ?: continue
            val p = Pursuit(world, c, pts); p.begin(s0[0], s0[1], s0[2], 32f); val ev = ArrayList<Pursuit.Ev>(); p.start(ev); val a = Armed(world, p, 3L + k); p.armed = a; val av = ArrayList<Armed.Ev>(); chases++
            val dt = 1f / 60f; var t = 0f; var off = -1f; var due = -1f; var got: FloatArray? = null; var slipAt = -9f; var fastT = -9f; var back = -1f; var struck = 0; val was = FloatArray(60)
            for (f in 0 until 2400) { t += dt; ev.clear(); av.clear(); if (p.phase != Pursuit.Phase.FLEE) break
                val w = p.want; if (w != null && due < 0f) { got = bot.fit(w[0], w[1], w[2], w[3]); due = t + 1.2f }; if (due in 0f..t) { p.route(got); due = -1f }
                p.update(dt, sp[0], sp[1], sp[2], 0f, ev); a.update(dt, sp[0], sp[1], sp[2], 0f, av); if (p.slip == 1) slipAt = t; if (p.boat.impactKind != 0) struck = p.boat.impactKind; val v = p.boat.surge; if (back >= 0f && v > 8f) { worst = max(worst, t - back); back = -1f }; if (off < 0f && v > 8f) off = t
                val old = was[f % 60]; was[f % 60] = v; if (v > 4f) { sum += v; cnt++ }; if (f > 60 && old > 12f && v < 3f && t - fastT > 3f) { fastT = t; back = t; stops++; if (t - slipAt < 3f) meant++; out.append("\n   ${n}/$k stops dead at %.1f s, %.0f %.0f heading %.2f, from %.0f m/s, struck $struck, own mistake ${t - slipAt < 3f} solid ahead %.2f".format(t, p.boat.x, p.boat.y, p.boat.heading, old, world.solid(p.boat.x + cos(p.boat.heading) * 5f, p.boat.y + sin(p.boat.heading) * 5f))) } }
            slowest = max(slowest, if (off < 0f) 99f else off); if (off < 0f || off > 6f) out.append("\n   $n/$k is off after $off s, ${p.phase}")
        }
        need(chases >= 30 && stops <= 3) { "$stops dead stops in $chases chases$out" }; need(sum / max(1, cnt) > 17.0) { "they crawl: ${sum / max(1, cnt)} m/s" }; need(slowest < 12f) { "one never gets off$out" }
        "$chases chases, $stops dead stops, ${(sum / max(1, cnt) * 10).toInt() / 10.0} m/s on average ($meant by a mistake of theirs), under way again within $worst s, the slowest off after $slowest s$out"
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
