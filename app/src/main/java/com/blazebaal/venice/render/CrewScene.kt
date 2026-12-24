// The officers who ride in somebody else's launch (jobs/CrewRun): astern on their feet with a gun, or seated by the radar; you among them,
// seen through your own eyes. Recorded movements (core/Fighter), the hands led to what they hold.
package com.blazebaal.venice.render

import android.content.Context
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.core.net.Crew
import com.blazebaal.venice.core.net.Wire
import com.blazebaal.venice.jobs.CrewRun
import com.blazebaal.venice.jobs.RaidRun
import kotlin.math.*

class CrewScene(private val ctx: Context) {
    private inner class One(val who: Int) { val body = Actor(ctx); val way = Fighter(who); val m = FloatArray(16); var seen = 0L; var side = 1f }
    private val all = LinkedHashMap<Int, One>(); private var frame = 0L; private val xf = Mat4.HullTransform(); private val shots = HashMap<Int, Float>()
    /** you, while you are carried */ private var self: One? = null; private var kneel = 0f; private var lean = 0f; private var side = 1f
    val eye get() = self?.body?.takeIf { it.ready && !it.eye[0].isNaN() }?.eye
    /** what your hands hold, from ArmedScene, in the boat's frame */
    val right = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, -1f, 0f), 0.017f, Grip.Kind.WRAP, slips = false); val left = Grip(FloatArray(3), floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), 0.021f, Grip.Kind.WRAP, slips = false); var holds = false
    fun release() { all.values.forEach { it.body.release() }; all.clear(); self?.body?.release(); self = null }
    fun lost() { all.values.forEach { it.body.dropContext() }; all.clear(); self?.body?.dropContext(); self = null }
    fun fired(who: Int) { shots[who] = 0f }
    /** [mine]: your launch's frame, [boats]: everybody's, [look]: somebody's clothes by his seat in the room (-1 you); [yaw]: where you look, against the bow; [low]: metres free over the water here */
    fun update(dt: Float, mine: FloatArray?, boats: List<Pair<Int, FloatArray>>, look: (Int) -> String, yaw: Float, low: Float, camX: Float, camY: Float, guns: ArmedScene?) {
        frame++; for (k in shots.keys.toList()) shots[k] = shots[k]!! + dt; val q = CrewRun.crews ?: return; val my = if (CrewRun.riding) q.id else q.own
        for (c in Wire.others()) { if (c.crew.isEmpty()) continue; val cr = q.crew(c.crew) ?: continue; val seat = q.seats(c.crew).entries.firstOrNull { it.value == c.who }?.key ?: continue
            val o0 = all[c.who]; val m: FloatArray
            if (c.crew == my || cr.driver == Wire.me) { m = mine ?: continue } else { val s = boats.firstOrNull { it.first == (Wire.of(cr.driver)?.seat ?: -1) }?.second ?: continue; if (hypot(s[0] - camX, s[1] - camY) > 90f) continue; m = xf.set(s[0], s[1], s[2], s[3], -s[4], s[5], 1f, 0f, o0?.m ?: FloatArray(16)) }
            val o = all.getOrPut(c.who) { One(c.who) }; o.seen = frame; m.copyInto(o.m); o.body.want(look(c.seat)); val hot = (shots[c.who] ?: 99f) < 4f; val rd = RaidRun.raids?.cases?.firstOrNull { c.who in it.officers }?.raid; val t = rd?.craft?.firstOrNull { !it.police && !it.empty }?.boat; val to = if (t == null) 0f else atan2(m[4] * (t.x - m[12]) + m[5] * (t.y - m[13]), m[0] * (t.x - m[12]) + m[1] * (t.y - m[13]))
            place(o, seat, to, hot || c.health <= 0f, dt, c.health <= 0f); o.body.update(o.m, o.way.act, dt); if (o.body.ready && seat == Crew.Seat.GUNNER && c.health > 0f) hold(o, hot, guns) }
        val i = all.entries.iterator(); while (i.hasNext()) { val o = i.next().value; if (o.seen != frame) { o.body.release(); i.remove() } }
        // you
        if (!CrewRun.riding || mine == null) { self?.let { it.body.release(); self = null }; return }
        val o = self ?: One(Wire.me).also { self = it }; mine.copyInto(o.m); o.body.want(look(-1)); kneel += ((if (low < 2.45f || RaidRun.down) 1f else 0f) - kneel) * min(1f, dt * 4f); if (abs(sin(yaw)) > 0.35f) side = sign(sin(yaw)); o.side += (side - o.side) * min(1f, dt * 2.2f)
        val a = o.way; if (CrewRun.seat == Crew.Seat.GUNNER) { val ahead = ((cos(yaw) - 0.25f) / 0.5f).coerceIn(0f, 1f) * (1f - kneel); lean += (ahead - lean) * min(1f, dt * 3f); a.deck(dt, SX, (SY + 0.16f * lean) * o.side, SOLE, yaw, kneel > 0.5f, RaidRun.down, Fighter.LEAN * lean * o.side) } else a.sits(dt, 0.55f, 0.44f, 0.86f, SOLE, yaw)
        if (holds) { a.act.right = right; a.act.left = left; a.act.reach = 0.08f; if (RaidRun.gun?.arm == Arm.RIFLE && !RaidRun.down) a.blade() }; o.body.update(o.m, a.act, dt)
        if (holds && o.body.ready) { val h = o.body.handR; val x = h[0] - right.p[0]; val y = h[1] - right.p[1]; val z = h[2] - right.p[2]; val f = o.m; guns?.settle(f[0] * x + f[4] * y + f[8] * z, f[1] * x + f[5] * y + f[9] * z, f[2] * x + f[6] * y + f[10] * z) }
    }
    private fun place(o: One, s: Crew.Seat, to: Float, hot: Boolean, dt: Float, down: Boolean) { if (abs(sin(to)) > 0.4f) o.side += (sign(sin(to)) - o.side) * min(1f, dt * 1.5f); if (s == Crew.Seat.GUNNER) o.way.deck(dt, SX, SY * o.side, SOLE, to, hot, down) else o.way.sits(dt, 0.55f, 0.44f, 0.86f, SOLE, 0f) }
    private val at = FloatArray(3); private val dir = FloatArray(3)
    private fun hold(o: One, aims: Boolean, guns: ArmedScene?) { val g = guns ?: return; val h = o.body.handR; val f = o.m; for (i in 0..2) at[i] = f[i] * h[0] + f[4 + i] * h[1] + f[8 + i] * h[2] + f[12 + i]; val y = o.way.act.yaw; val t = if (aims) 0f else -0.5f; val c = cos(y) * cos(t); val n = sin(y) * cos(t); val z = sin(t); for (i in 0..2) dir[i] = f[i] * c + f[4 + i] * n + f[8 + i] * z; g.held(at, dir) }
    fun draw(vp: FloatArray, inside: Boolean, sunDir: FloatArray, sun: FloatArray, sky: FloatArray, cam: FloatArray, visible: (Float, Float, Float) -> Boolean) {
        for (o in all.values) if (o.body.ready && visible(o.m[12], o.m[13], 5f)) o.body.draw(vp, false, sunDir, sun, sky, cam, 1f); self?.let { if (it.body.ready && CrewRun.walk == null && !(inside && RaidRun.sight > 0.5f && RaidRun.gun?.arm == Arm.RIFLE && RaidRun.fitted(RaidRun.Part.SCOPE))) it.body.draw(vp, inside, sunDir, sun, sky, cam, 1f) }
    }
    companion object { const val SX = -1.95f; const val SY = 0.58f; const val SOLE = 0.36f }
}
