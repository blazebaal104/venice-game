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
    private inner class One(val who: Int) { val body = Actor(ctx); val way = Fighter(who); val m = FloatArray(16); var seen = 0L; var side = 1f; val gun = GunHand(); val feet = Act(); var fx = Float.NaN; var fy = 0f; var fz = 0f; var fyaw = 0f }
    private val all = LinkedHashMap<Int, One>(); private var frame = 0L; private val xf = Mat4.HullTransform(); private val shots = HashMap<Int, Float>()
    /** you, while you are carried */ private var self: One? = null; private var kneel = 0f; private var lean = 0f; private var side = 1f
    val eye get() = self?.body?.takeIf { it.ready && !it.eye[0].isNaN() }?.eye
    /** what your hands hold, from ArmedScene, in the boat's frame */
    val hold = GunHold(); var holds = false; val knee get() = kneel > 0.5f; private val hz = FloatArray(3); private val hy = FloatArray(3)
    fun release() { all.values.forEach { it.body.release() }; all.clear(); self?.body?.release(); self = null }
    fun lost() { all.values.forEach { it.body.dropContext() }; all.clear(); self?.body?.dropContext(); self = null }
    /** who is on his feet on another boat (render/PoliceScene.walker): not drawn here. -1 nobody */ var walker = -1
    fun fired(who: Int) { shots[who] = 0f }
    // ---- on their feet, about her deck: in the boat's frame, like everything else aboard
    /** opens the cabin's sliding door as somebody goes through it */ var door: ((Float) -> Unit)? = null
    private var floor: Decks? = null; private var asked = false; private var clock = 0f
    private fun afoot(o: One, x: Float, y: Float, z: Float, yaw: Float, look: Float) { val a = o.feet; a.body = Act.Body.STAND; a.x = x; a.y = y; a.z = z; a.yaw = yaw; a.stance = 0.3f; a.clip = null; a.clipLegs = 0f; a.stand = Mocap.clip("idle"); a.standT = clock + o.who; a.left = null; a.right = null; a.lookYaw = Pilot.wrap(look - yaw).coerceIn(-1.1f, 1.1f) }
    private fun walks(o: One, dt: Float, yaw: Float): Boolean {
        val c = CrewRun; if (floor == null) { if (!asked) { asked = true; Thread { try { floor = readMeshFloats(ctx, "boats/police/launch_1.mesh")?.let { Decks(it, STRIDE) } } catch (e: Throwable) { android.util.Log.e("Venice", "deck", e) } }.start() } }
        if (c.tapFeet) { c.tapFeet = false; val w = c.deck; if (w != null) w.home() else if (c.mayWalk) floor?.let { f -> c.deck = DeckWalk(f, if (!c.seated) SX else INX, if (!c.seated) SY * o.side else INY).takeIf { it.on } } }
        // in through the cabin's door and out again: walked, then the seat beside the driver
        if (c.tapCabin) { c.tapCabin = false; if (c.through == 0 && !RaidRun.taking) floor?.let { f -> if (c.seated) { c.sit(false); c.deck = DeckWalk(f, INX, INY).takeIf { it.on }?.also { it.home(SX, SY * o.side) }; c.through = 2 } else { val w0 = c.deck ?: DeckWalk(f, SX, SY * o.side).takeIf { it.on }; w0?.home(INX, INY); c.deck = w0; if (w0 != null && w0.on) c.through = 1 else c.sit(true) } } }
        val w = c.deck ?: return false; if (!c.mayWalk && c.through == 0) w.home(); if (c.through != 0 && abs(w.x + 0.95f) < 0.75f) door?.invoke(dt); val others = ArrayList<FloatArray>(); others.add(floatArrayOf(HelmWalk.SEAT[0], HelmWalk.SEAT[1])); for (q in all.values) if (hypot(q.m[12] - o.m[12], q.m[13] - o.m[13]) < 0.5f) others.add(if (q.fx.isNaN()) floatArrayOf(q.way.act.x, q.way.act.y) else floatArrayOf(q.fx, q.fy))
        w.step(dt, c.stickY, c.stickX, yaw, others); if (!w.on) { c.deck = null; if (c.through == 1) c.sit(true); c.through = 0; return false }; afoot(o, w.x, w.y, w.z, w.yaw, if (w.going) w.yaw else yaw); return true
    }
    /** [mine]: your launch's frame, [boats]: everybody's, [look]: somebody's clothes by his seat in the room (-1 you); [yaw]: where you look, against the bow; [low]: metres free over the water here */
    fun update(dt: Float, mine: FloatArray?, boats: List<Pair<Int, FloatArray>>, look: (Int) -> String, yaw: Float, low: Float, camX: Float, camY: Float, guns: ArmedScene?) {
        clock += dt; CrewRun.tellDeck(dt); frame++; for (k in shots.keys.toList()) shots[k] = shots[k]!! + dt; val q = CrewRun.crews ?: return; val my = if (CrewRun.riding) q.id else q.own
        for (c in Wire.others()) { if (c.crew.isEmpty()) continue; val cr = q.crew(c.crew) ?: continue; val seat = q.seats(c.crew).entries.firstOrNull { it.value == c.who }?.key ?: continue
            val o0 = all[c.who]; val m: FloatArray
            if (c.crew == my || cr.driver == Wire.me) { m = mine ?: continue } else { val s = boats.firstOrNull { it.first == (Wire.of(cr.driver)?.seat ?: -1) }?.second ?: continue; if (hypot(s[0] - camX, s[1] - camY) > 90f) continue; m = xf.set(s[0], s[1], s[2], s[3], -s[4], s[5], 1f, 0f, o0?.m ?: FloatArray(16)) }
            val o = all.getOrPut(c.who) { One(c.who) }; o.seen = frame; m.copyInto(o.m); o.body.want(look(c.seat)); val hot = (shots[c.who] ?: 99f) < 4f; val rd = RaidRun.raids?.cases?.firstOrNull { c.who in it.officers }?.raid; val t = rd?.craft?.firstOrNull { !it.police && !it.empty }?.boat; val to = if (t == null) 0f else atan2(m[4] * (t.x - m[12]) + m[5] * (t.y - m[13]), m[0] * (t.x - m[12]) + m[1] * (t.y - m[13]))
            if (c.who == walker) continue      // (he is over on the other boat: render/PoliceScene has him)
            val h = RaidRun.gunOf(c.who); val at = if (h != null && h.up > 0.05f) h.yaw else to; val has = h != null && h.up > 0.05f && c.health > 0f; place(o, CrewRun.inside(c.who), at, hot && h == null, dt, c.health <= 0f, has)
            val fe = CrewRun.onDeck(c.who); if (fe != null && c.health > 0f) { if (o.fx.isNaN()) { o.fx = fe[0]; o.fy = fe[1]; o.fz = fe[2]; o.fyaw = fe[3] }; val e = 1f - exp(-dt * 8f); o.fx += (fe[0] - o.fx) * e; o.fy += (fe[1] - o.fy) * e; o.fz += (fe[2] - o.fz) * e; o.fyaw += Pilot.wrap(fe[3] - o.fyaw) * e; afoot(o, o.fx, o.fy, o.fz, o.fyaw, o.fyaw); o.body.update(o.m, o.feet, dt); continue }; o.fx = Float.NaN
            if (has) o.gun.before(o.body, o.way.act, o.m, at, h?.pitch ?: 0f, h?.up ?: (if (hot) 1f else 0f), h?.arm ?: Arm.PISTOL, hot && h == null, dt, h?.reload ?: -1f, h?.kick ?: 0f, h?.fit ?: emptyList()); o.body.update(o.m, o.way.act, dt); if (has) o.gun.after(o.body, o.m, dt, guns) }
        val i = all.entries.iterator(); while (i.hasNext()) { val o = i.next().value; if (o.seen != frame) { o.body.release(); i.remove() } }
        // you
        if (!CrewRun.riding || mine == null) { self?.let { it.body.release(); self = null }; CrewRun.deck = null; return }
        val o = self ?: One(Wire.me).also { self = it }; mine.copyInto(o.m); o.body.want(look(-1)); kneel += ((if (low < 2.45f || RaidRun.down) 1f else 0f) - kneel) * min(1f, dt * 4f); if (abs(sin(yaw)) > 0.35f) side = sign(sin(yaw)); o.side += (side - o.side) * min(1f, dt * 2.2f)
        if (walks(o, dt, yaw)) { o.body.update(o.m, o.feet, dt); return }
        val a = o.way; if (!CrewRun.seated) { val ahead = ((cos(yaw) - 0.25f) / 0.5f).coerceIn(0f, 1f) * (1f - kneel); lean += (ahead - lean) * min(1f, dt * 3f); a.deck(dt, SX, (SY + 0.16f * lean) * o.side, SOLE, yaw, kneel > 0.5f, RaidRun.down, Fighter.LEAN * lean * o.side, holds || (RaidRun.gun?.up ?: 0f) > 0.04f) } else a.sits(dt, 0.55f, 0.44f, 0.86f, SOLE, yaw)
        if (holds) { hold.into(a.act); a.act.reach = 0.08f }; o.body.update(o.m, a.act, dt)
        if (holds && o.body.ready) o.body.bodyNow?.let { n -> n.handTurn(1, hz, hy); hold.hang(o.body.handR, hz, hy, dt); guns?.put(o.m, hold) }
    }
    private fun place(o: One, inside: Boolean, to: Float, hot: Boolean, dt: Float, down: Boolean, holds: Boolean) { if (abs(sin(to)) > 0.4f) o.side += (sign(sin(to)) - o.side) * min(1f, dt * 1.5f); if (!inside) o.way.deck(dt, SX, SY * o.side, SOLE, to, hot, down, 0f, holds) else o.way.sits(dt, 0.55f, 0.44f, 0.86f, SOLE, 0f) }
    fun draw(vp: FloatArray, inside: Boolean, sunDir: FloatArray, sun: FloatArray, sky: FloatArray, cam: FloatArray, visible: (Float, Float, Float) -> Boolean) {
        for (o in all.values) if (o.body.ready && o.who != walker && !RaidRun.away(o.who) && visible(o.m[12], o.m[13], 5f)) o.body.draw(vp, false, sunDir, sun, sky, cam, 1f); self?.let { if (it.body.ready && walker != Wire.me && CrewRun.walk == null && !RaidRun.taking && !(inside && RaidRun.sight > 0.5f && com.blazebaal.venice.jobs.Armory.scoped)) it.body.draw(vp, inside, sunDir, sun, sky, cam, 1f) }
    }
    companion object { const val SX = -1.95f; const val SY = 0.58f; const val SOLE = 0.36f; /** inside the cabin, by the seat beside the driver's */ const val INX = 0.1f; const val INY = 0.1f }
}
