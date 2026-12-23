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
