// The people of the traffic's boats close by (jobs/NpcPeople): real bodies where the simple figures were, already there before anybody is
// stopped, so that nobody turns into somebody else. The police's scene takes them over with the boat (take) and gives them back.
package com.blazebaal.venice.render

import android.content.Context
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.jobs.NpcPeople
import kotlin.math.*

class NearFolk(private val ctx: Context) {
    private inner class Crew(val id: Int) { val bodies = ArrayList<Actor>(); val acts = ArrayList<Act>(); val m = FloatArray(16); var d = 0f; var seen = 0L; var t = (id and 31) * 0.37f }
    private val crews = LinkedHashMap<Int, Crew>(); private var frame = 0L
    /** the boats whose people are drawn here: the simple figures stay away */ val shown = HashSet<Int>()
    fun release() { crews.values.forEach { c -> c.bodies.forEach { it.release() } }; crews.clear(); shown.clear() }
    fun lost() { crews.values.forEach { c -> c.bodies.forEach { it.dropContext() } }; crews.clear(); shown.clear() }
    fun take(id: Int): List<Actor>? { shown.remove(id); return crews.remove(id)?.bodies }
    fun give(id: Int, l: List<Actor>) { if (id < 0 || crews.containsKey(id)) { l.forEach { it.release() }; return }; crews[id] = Crew(id).also { it.bodies.addAll(l); repeat(l.size) { _ -> it.acts.add(Act()) }; it.seen = frame + 60 } }
    /** [look]: a boat looked at from afar through a glass; [most]: how many people at once */
    fun update(dt: Float, ids: List<Int>, poses: List<FloatArray>, mb: MooredBoats, time: Float, amp: Float, camX: Float, camY: Float, look: Int, most: Int) {
        frame++; var room = most; val near = ArrayList<Pair<Float, Int>>(6)
        for (i in ids.indices) { val q = poses[i]; if (ids[i] >= 990000 || q.size < 6 + NpcBoats.RIDER_F || q[5] < 1f) continue; val d = hypot(q[0] - camX, q[1] - camY); if (d < (if (crews.containsKey(ids[i])) 40f else 30f) || ids[i] == look && d < 170f) near.add((if (ids[i] == look) 0f else d) to i) }
        near.sortBy { it.first }
        for ((d, i) in near) { val q = poses[i]; val v = mb.catalog.variants.getOrNull(q[3].toInt()) ?: continue; val n = min(min(3, q[5].toInt()), (q.size - 6) / NpcBoats.RIDER_F); if (n > room) break; room -= n; val id = ids[i]; val c = crews.getOrPut(id) { Crew(id) }; c.seen = max(c.seen, frame); c.d = d; c.t += dt; val who = NpcPeople.of(id, v.hp.toInt(), v.len)
            while (c.bodies.size < n) { c.bodies.add(Actor(ctx)); c.acts.add(Act()) }; mb.frameOf(q, v, time, amp, c.m); val fast = abs(q[4]) > 1.5f
            for (k in 0 until n) { val o = 6 + k * NpcBoats.RIDER_F; val a = c.acts[k]; val stand = q[o] > 0.5f; a.body = if (stand) Act.Body.STAND else Act.Body.SIT; a.x = q[o + 1]; a.y = q[o + 2]; a.z = q[o + 3]; a.yaw = q[o + 4]; a.seat = 0.46f; a.stance = 0.34f; a.bend = 0.04f; a.left = null; a.right = null
                val drives = k == 0 && fast; a.clip = Mocap.clip(if (drives) "f_drive" else if (stand) "idle" else "f_sit"); a.clipT = c.t + k * 1.7f; a.clipLegs = if (stand && !drives) 1f else 0f; a.clipBack = if (drives) 0.85f else 0.8f; a.clipHead = 0.3f; a.lookYaw = 0.5f * sin(c.t * 0.35f + k * 2.1f) * (if (drives) 0.5f else 1f)
                c.bodies[k].want(NpcPeople.look(id, who, k, PoliceFleet.isPolice(v.model))); c.bodies[k].update(c.m, a, dt) }
            if (c.bodies.size >= n && (0 until n).all { c.bodies[it].ready }) shown.add(id) else shown.remove(id) }
        val e = crews.entries.iterator(); while (e.hasNext()) { val c = e.next().value; if (c.seen < frame) { c.bodies.forEach { it.release() }; shown.remove(c.id); e.remove() } }
    }
    fun draw(vp: FloatArray, sunDir: FloatArray, sun: FloatArray, sky: FloatArray, cam: FloatArray, visible: (Float, Float, Float) -> Boolean) { for (c in crews.values) if (c.id in shown && c.seen == frame && visible(c.m[12], c.m[13], 5f)) for (b in c.bodies) if (b.ready) b.draw(vp, false, sunDir, sun, sky, cam, 1f) }
}
