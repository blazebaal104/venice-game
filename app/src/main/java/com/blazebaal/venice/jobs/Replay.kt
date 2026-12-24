// The last chase, kept while it happens (five times a second: you, whoever fled, the others of the police near you) and shown again from the city's cameras it
// went past, or from behind when none saw it. Watched in the control room, on the day's report. GL thread's, but for [on] and [want].
package com.blazebaal.venice.jobs

import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.render.CityCams
import kotlin.math.*

object Replay {
    /** x, y, heading, speed */ internal class At(val t: Float, val me: FloatArray, val him: FloatArray, val others: List<FloatArray>)
    class Take(val title: String, val place: String, val end: String) { internal val l = ArrayList<At>(); internal var hull = ""; val secs get() = l.lastOrNull()?.t ?: 0f }
    @Volatile var last: Take? = null; private set; private var now: Take? = null; private var of: Any? = null; private var t = 0f; private var next = 0f
    @Volatile var on = false; private set; @Volatile var want = 0; @Volatile var at = 0f; private set; private var shot = -1; private var held = 0f
    /** the boats of the picture, for the renderer: x, y, heading, speed, 0 the police 1 whoever flees */ @Volatile var boats: List<FloatArray> = emptyList(); private set

    fun tick(dt: Float, boat: Boat) {
        val r0 = PoliceRun.run?.takeIf { it.phase >= Pursuit.Phase.FLEE }; val g = if (r0 == null) RaidRun.raid?.takeIf { it.stage != Raid.Stage.CLOSED } else null; val r: Any? = r0 ?: g; val prey = r0?.boat ?: g?.crafts?.firstOrNull { !it.police }?.boat; val runs = r0?.phase == Pursuit.Phase.FLEE || g?.stage == Raid.Stage.CHASE || g?.stage == Raid.Stage.SHOOTOUT
        if (r != null && prey != null && r !== of) { of = r; now = Take(if (g != null) "Rapina" else r0!!.call.title.ifEmpty { "Inseguimento" }, "", ""); t = 0f; next = 0f }
        val k = now; if (k != null && r === of && prey != null) { t += dt; if (t >= next && k.l.size < 1500 && runs) { next = t + 0.2f
            k.l.add(At(t, floatArrayOf(boat.x, boat.y, boat.heading, boat.surge), floatArrayOf(prey.x, prey.y, prey.heading, prey.surge), StationWatch.sailing.filter { hypot(it[1] - boat.x, it[2] - boat.y) < 260f }.map { floatArrayOf(it[1], it[2], it[3], it[4]) })) } }
        if (k != null && r !== of) { if (k.l.size > 40) last = k; now = null; of = null }
        // ---- shown again
        val w = want; want = 0; if (w == 1 && last != null) { on = true; at = 0f; shot = -1; held = 9f }; if (w == 2 || !StationVisit.inside) on = false
        if (!on) { if (boats.isNotEmpty()) { boats = emptyList(); CityCams.fly = null; if (CityCams.pick == 6) CityCams.pick = -1 }; return }
        val l = last ?: return; at += dt; if (at >= l.secs) { on = false; return }; var i = l.l.binarySearchBy(at) { it.t }; if (i < 0) i = -i - 2; i = i.coerceIn(0, l.l.size - 2); val a = l.l[i]; val b = l.l[i + 1]; val f = ((at - a.t) / max(0.01f, b.t - a.t)).coerceIn(0f, 1f)
        fun mix(p: FloatArray, q: FloatArray, kind: Float): FloatArray { var d = q[2] - p[2]; while (d > PI) d -= 2f * PI.toFloat(); while (d < -PI) d += 2f * PI.toFloat(); return floatArrayOf(p[0] + (q[0] - p[0]) * f, p[1] + (q[1] - p[1]) * f, p[2] + d * f, p[3] + (q[3] - p[3]) * f, kind) }
        val him = mix(a.him, b.him, 1f); val me = mix(a.me, b.me, 0f); boats = listOf(him, me) + a.others.mapIndexed { n, p -> if (n < b.others.size) mix(p, b.others[n], 0f) else p + 0f }
        // the nearest camera that can have seen it, kept for a while; else an officer's own
        held += dt; if (held > 3f) { val c = CityCams.ALL.withIndex().filter { (_, q) -> val d = hypot(him[0] - q.x, him[1] - q.y); d in 18f..170f }.minByOrNull { (_, q) -> hypot(him[0] - q.x, him[1] - q.y) }?.index ?: -1; if (c != shot) { shot = c; held = 0f } }
        if (shot >= 0) { val q = CityCams.ALL[shot]; val d = hypot(him[0] - q.x, him[1] - q.y); CityCams.fly = floatArrayOf(q.x, q.y, q.z, atan2(him[1] - q.y, him[0] - q.x), atan2(0.8f - q.z, d), (3200f / max(40f, d)).coerceIn(18f, 58f)); CityCams.flyName = "CAM ${shot + 1}  ·  ${q.name}" }
        else { val g = atan2(him[1] - me[1], him[0] - me[0]); CityCams.fly = floatArrayOf(me[0] - cos(me[2]) * 1.4f, me[1] - sin(me[2]) * 1.4f, 2.5f, g, -0.04f, 60f); CityCams.flyName = "BODYCAM  ·  pattuglia uno" }
    }
}
