// The people of the traffic's boats close by (jobs/NpcPeople): real bodies where the simple figures were, already there before anybody is
// stopped, so that nobody turns into somebody else. The police's scene takes them over with the boat (take) and gives them back. Where they sit and what the
// driver does with the wheel, the throttle, the tiller or the oar is core/AboardFolk, in the hull's own frame: what the boat does, they do.
package com.blazebaal.venice.render

import android.content.Context
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.jobs.NpcPeople
import kotlin.math.*

class NearFolk(private val ctx: Context) {
    private inner class Crew(val id: Int, val folk: AboardFolk?) { val bodies = ArrayList<Actor>(); val acts = ArrayList<Act>(); val now = AboardFolk.Now(); val m = FloatArray(16); var d = 0f; var seen = 0L; /** posed in this frame */ var at = 0L; /** just back from the police: they stay as they are, whoever else is about */ var given = false; var t = (id and 31) * 0.37f }
    private val crews = LinkedHashMap<Int, Crew>(); private var frame = 0L
    /** the boats whose people are drawn here, and how many of them: the simple figures stay away */ val shown = HashMap<Int, Int>()
    fun release() { crews.values.forEach { c -> c.bodies.forEach { it.release() } }; crews.clear(); shown.clear() }
    fun lost() { crews.values.forEach { c -> c.bodies.forEach { it.dropContext() } }; crews.clear(); shown.clear() }
    fun take(id: Int): List<Actor>? { shown.remove(id); return crews.remove(id)?.bodies }
    /** back from the police's scene, as they are */
    fun give(id: Int, l: List<Actor>, folk: AboardFolk?, m: FloatArray) { if (id < 0 || folk == null || crews.containsKey(id)) { l.forEach { it.release() }; return }; crews[id] = Crew(id, folk).also { it.bodies.addAll(l); repeat(l.size) { _ -> it.acts.add(Act()) }; m.copyInto(it.m); it.seen = frame + 3; it.at = frame + 1; it.given = true }; shown[id] = l.takeWhile { it.ready }.size }
    fun folkOf(id: Int): AboardFolk? = crews[id]?.takeIf { it.seen >= frame - 1 }?.folk
    /** [look]: a boat looked at from afar through a glass; [most]: how many people at once */
    fun update(dt: Float, ids: List<Int>, poses: List<FloatArray>, mb: MooredBoats, time: Float, amp: Float, camX: Float, camY: Float, look: Int, most: Int) {
        frame++; var room = most; val near = ArrayList<Pair<Float, Int>>(6)
        for (i in ids.indices) { val q = poses[i]; if (ids[i] >= 990000 || q.size < 6 + NpcBoats.RIDER_F || q[5] < 1f) continue; val d = hypot(q[0] - camX, q[1] - camY); if (d < (crews[ids[i]]?.let { if (it.given) 70f else 40f } ?: 30f) || ids[i] == look && d < 170f) near.add((if (ids[i] == look) 0f else d) to i) }
        near.sortBy { if (crews[ids[it.second]]?.given == true) -1f else it.first }
        for ((d, i) in near) { val back = crews[ids[i]]?.takeIf { it.given }; if (room < 1 && back == null) break; val q = poses[i]; val v = mb.catalog.variants.getOrNull(q[3].toInt()) ?: continue; val id = ids[i]; val l = BoatLayout.of(v.model) ?: continue
            val c = crews.getOrPut(id) { Crew(id, AboardFolk(v, l)) }; val f = c.folk ?: continue; val n = min(if (back != null) max(room, back.bodies.size) else room, min(f.count, min(q[5].toInt(), (q.size - 6) / NpcBoats.RIDER_F))); room = max(0, room - n); c.at = frame; c.seen = max(c.seen, frame); c.d = d; c.t += dt; val who = NpcPeople.of(id, v.hp.toInt(), v.len)
            while (c.bodies.size < n) { c.bodies.add(Actor(ctx)); c.acts.add(Act()) }; while (c.bodies.size > n) { c.bodies.removeAt(c.bodies.size - 1).release(); c.acts.removeAt(c.acts.size - 1) }
            mb.frameOf(q, v, time, amp, c.m, id); val r = mb.ride(id); if (r != null) r.into(c.now, asin(c.m[6].coerceIn(-1f, 1f)), asin(c.m[2].coerceIn(-1f, 1f)), q[4]) else c.now.speed = q[4]
            for (k in 0 until n) { val a = if (k == 0) f.driver(c.now, dt, c.t) else c.acts[k].also { f.other(k, it, c.now, dt, c.t) }
                c.bodies[k].want(NpcPeople.look(id, who, k, PoliceFleet.isPolice(v.model))); c.bodies[k].update(c.m, a, dt) }
            var up = 0; while (up < n && c.bodies[up].ready) up++; if (up > 0) shown[id] = up else shown.remove(id) }
        val e = crews.entries.iterator(); while (e.hasNext()) { val c = e.next().value; if (c.seen < frame) { c.bodies.forEach { it.release() }; shown.remove(c.id); e.remove() } }
    }
    fun draw(vp: FloatArray, sunDir: FloatArray, sun: FloatArray, sky: FloatArray, cam: FloatArray, visible: (Float, Float, Float) -> Boolean) { for (c in crews.values) if (c.at >= frame && visible(c.m[12], c.m[13], 5f)) for (k in 0 until min(shown[c.id] ?: 0, c.bodies.size)) c.bodies[k].draw(vp, false, sunDir, sun, sky, cam, 1f) }
}
