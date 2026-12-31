// The officers who ride in somebody else's launch (jobs/CrewRun): astern on their feet with a gun, or seated by the radar; you among them,
// seen through your own eyes. Recorded movements (core/Fighter), the hands led to what they hold.
package com.blazebaal.venice.render

import android.content.Context
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.core.net.Crew
import com.blazebaal.venice.core.net.MateBody
import com.blazebaal.venice.core.net.Wire
import com.blazebaal.venice.jobs.CrewRun
import com.blazebaal.venice.jobs.RaidRun
import kotlin.math.*

class CrewScene(private val ctx: Context) {
    private inner class One(val who: Int) { val body = Actor(ctx); val way = Fighter(who); val m = FloatArray(16); var seen = 0L; var side = 1f; val gun = GunHand(); var lean = 0f; val laser = LaserHand(); val radio = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), 0.02f, Grip.Kind.FLAT, slips = false); var fx = Float.NaN; var fy = 0f; var fz = 0f; var fyaw = 0f; var look = 0f; var pitch = 0f; var aimP = 0f; /** since he was hit, and where (core/Fighter.flinch) */ var hurtT = 9f; var wound = 0; var was = false }
    /** the speed gun in somebody's hand, raised [k] (0..1): his hands to it before he is posed, and then the thing in them as they came out (as a pistol: core/GunHold) */
    private class LaserHand { val hold = GunHold(); var k = 0f; val at = FloatArray(16); private val e = FloatArray(3); private val z = FloatArray(3); private val y = FloatArray(3); private val w = FloatArray(16); var on = false
        fun before(b: Actor, a: Act, m: FloatArray, yaw: Float, pitch: Float, up: Float, low: Boolean, dt: Float) { on = false; val q = b.eye; if (up <= 0.02f || !b.ready || q[0].isNaN()) return; k = up; val dx = q[0] - m[12]; val dy = q[1] - m[13]; val dz = q[2] - m[14]; for (i in 0..2) e[i] = m[i * 4] * dx + m[i * 4 + 1] * dy + m[i * 4 + 2] * dz; e[2] -= 0.075f; hold.aim(e, yaw, -pitch, up, 0f, -1f, 1f, Arm.PISTOL, true, low, dt); hold.into(a); on = true }
        fun after(b: Actor, m: FloatArray, dt: Float) { if (!on) return; val n = b.bodyNow ?: return; n.handTurn(1, z, y); hold.hang(b.handR, z, y, dt); val g = hold.gun; for (i in 0..2) { w[i] = g[i]; w[4 + i] = g[4 + i]; w[8 + i] = g[8 + i]; w[12 + i] = b.handR[i] }; w[3] = 0f; w[7] = 0f; w[11] = 0f; w[15] = 1f; Mat4.mul(m, w, at) } }
    /** where the speed guns are that somebody holds, for render/PoliceScene */ fun lasers(inside: Boolean): List<FloatArray> { val l = ArrayList<FloatArray>(); for (o in all.values) if (o.laser.on && o.body.ready && o.who != walker) l.add(o.laser.at); self?.let { if (it.laser.on && it.body.ready) l.add(it.laser.at) }; return l }
    private val all = LinkedHashMap<Int, One>(); private var frame = 0L; private val xf = Mat4.HullTransform(); private val shots = HashMap<Int, Float>()
    /** you, while you are carried */ private var self: One? = null; private var kneel = 0f
    val eye: FloatArray? get() { val o = self ?: return null; val b = o.body.takeIf { it.ready && !it.eye[0].isNaN() }?.eye ?: return null; if (deckEye.k <= 0f || deckEye.at[0].isNaN()) return b; val e = deckEye.at; val m = o.m; for (i in 0..2) eyeW[i] = m[i] * e[0] + m[4 + i] * e[1] + m[8 + i] * e[2] + m[12 + i]; return eyeW }
    /** your eyes under the cabin's roof (core/DeckEye) */ private val deckEye = DeckEye(); private val eyeW = FloatArray(3); private val eyeB = FloatArray(3)
    val nape get() = self?.body?.takeIf { it.ready }?.nape()
    val neck get() = self?.body?.takeIf { it.ready }?.neck()
    /** what your hands hold, from ArmedScene, in the boat's frame */
    /** how you hold yourself, for the others */ var mine0: MateBody? = null
    val hold = GunHold(); var holds = false; val knee get() = kneel > 0.5f; private val hz = FloatArray(3); private val hy = FloatArray(3)
    fun release() { all.values.forEach { it.body.release() }; all.clear(); self?.body?.release(); self = null }
    fun lost() { all.values.forEach { it.body.dropContext() }; all.clear(); self?.body?.dropContext(); self = null }
    /** who is on his feet on another boat (render/PoliceScene.walker): not drawn here. -1 nobody */ var walker = -1
    fun fired(who: Int) { shots[who] = 0f }
    // ---- where everybody is aboard, in the boat's frame: about her deck on his feet, or in the place he took
    /** opens the cabin's sliding door as somebody goes through it */ var door: ((Float) -> Unit)? = null
    private var floor: Decks? = null; private var asked = false; private var aim: Spot? = null
    private fun load() { if (floor != null || asked) return; asked = true; Thread { try { val a = readMeshFloats(ctx, "boats/police/launch_1.mesh"); val b = readMeshFloats(ctx, "boats/police/interior_0.mesh"); if (a != null) floor = Decks(if (b == null) a else a + b, STRIDE, Aboard::head) } catch (e: Throwable) { android.util.Log.e("Venice", "deck", e) } }.start() }
    /** somebody stands in the doorway, or close to it: it stays open */ private fun atDoor(x: Float, y: Float) = abs(x - Aboard.DOOR_X) < 0.85f && abs(y - Aboard.DOOR_Y) < 0.75f
    /** that place is somebody's: a colleague's, or of one in handcuffs */
    private fun taken(s: Spot): Boolean { if (s == Spot.FEET) return false; for (q in all.values) if (q.who != Wire.me && q.seen >= frame - 1 && CrewRun.body(q.who)?.spot == s && mineToo(q)) return true; if (s.seat < 0) return false; if (com.blazebaal.venice.jobs.StationRun.seen.any { it.seat == s.seat }) return true
        val c = RaidRun.case ?: return false; val rd = c.raid ?: return false; val w = RaidRun.aboardWith(Wire.me); return rd.men.any { (it.does == Raid.Does.CUFFED || it.does == Raid.Does.TAKEN) && it.by in w && RaidRun.benchOf(rd.id, it) == s.seat } }
    private var hull: FloatArray? = null; private var doorT = 0f
    private fun mineToo(q: One): Boolean { val m = hull ?: return false; return hypot(q.m[12] - m[12], q.m[13] - m[13]) < 0.5f }
    /** your own way about her: the stick, the places, the door */
    private fun walks(o: One, dt: Float, yaw: Float, square: Boolean) {
        val c = CrewRun; load(); val f = floor
        fun up(): DeckWalk? { val s = c.spot; c.spot = Spot.FEET; if (c.deck == null && f != null) c.deck = DeckWalk(f, s.x, if (s == Spot.FEET) s.y * o.side else s.y).takeIf { it.on }; return c.deck }
        fun to(s: Spot) { val w = up() ?: return; w.over(s.x, s.y); aim = s }
        if (!c.mayWalk) { c.tapFeet = false; c.tapSide = false; c.tapCabin = false; aim = null; c.near = null; if (RaidRun.down) c.deck?.stay() else { val w = up(); if (w != null && !w.going) w.home(Spot.FEET.x, Spot.FEET.y * (if (c.rail != 0f) c.rail else o.side)) } }
        else { if (c.spot != Spot.FEET && c.spot.seat >= 0 && taken(c.spot)) up(); if (c.spot == Spot.FEET && c.deck == null) up()
            // nobody shoots over his own shoulder from the bench: with a gun up he is on his feet in front of it
            if (square && c.spot.seat >= 0) up()
            if (c.tapFeet) { c.tapFeet = false; if (c.spot != Spot.FEET) up() else c.near?.let { to(it) } }
            if (c.tapSide) { c.tapSide = false; val s = c.spot; val t = when (s) { Spot.LEAN_L -> Spot.LEAN_R; Spot.LEAN_R -> Spot.LEAN_L; Spot.BENCH_L -> Spot.BENCH_R; Spot.BENCH_R -> Spot.BENCH_L; else -> null }
                if (t != null && !taken(t)) to(t) else if (!c.indoors) { val w = up(); if (w != null && !w.going) { aim = null; w.over(w.x.coerceIn(-2.4f, -1.3f), if (w.y > 0f) -SY else SY) } } }
            // in, or out: asked for while he is still on his way somewhere, or gets up, it is done as soon as he can
            if (c.tapCabin) { doorT += dt; val w = up(); if (w != null && !w.going) { w.over(if (c.indoors) -1.55f else Spot.CABIN.x, if (c.indoors) 0.33f else Spot.CABIN.y); aim = null; if (w.going) c.tapCabin = false }; if (doorT > 4f) c.tapCabin = false } else doorT = 0f }
        val w = c.deck ?: return; val others = ArrayList<FloatArray>(); others.add(floatArrayOf(HelmWalk.SEAT[0], HelmWalk.SEAT[1])); for (q in all.values) if (mineToo(q)) others.add(floatArrayOf(q.way.act.x, q.way.act.y))
        if (abs(c.stickX) + abs(c.stickY) > 0.2f && c.mayWalk && w.going) { w.stay(); aim = null }
        w.step(dt, c.stickY, c.stickX, yaw, others, square); if (!w.on) { c.deck = null; return }
        val a = aim; if (a != null && !w.going) { aim = null; if (!taken(a) && hypot(w.x - a.x, w.y - a.y) < 0.35f) { c.spot = a; c.deck = null; c.near = null; return } }
        c.near = if (w.going || !c.mayWalk) null else Spot.values().filter { it != Spot.FEET && (it == Spot.CABIN) == Aboard.inCabin(w.x, w.y) && !taken(it) }.minByOrNull { hypot(it.x - w.x, it.y - w.y) }?.takeIf { hypot(it.x - w.x, it.y - w.y) < (if (it == Spot.CABIN) 1.1f else 0.62f) }
    }
    /** one of them as he is: the same for you and for whoever is seen from outside, so that both see the same */
    private fun hold(o: One, s: Spot, x: Float, y: Float, z: Float, yaw: Float, look: Float, pitch: Float, kneels: Boolean, down: Boolean, holds: Boolean, talks: Boolean, dt: Float) {
        val a = o.way; o.side += ((if (s.leans) s.side else if (abs(y) > 0.12f) sign(y) else o.side) - o.side) * min(1f, dt * 6f)
        val ahead = if (s.leans && !kneels) ((cos(look) - 0.25f) / 0.5f).coerceIn(0f, 1f) else 0f; o.lean += (ahead - o.lean) * min(1f, dt * 3f)
        when { s.leans -> a.deck(dt, SX, (SY + 0.16f * o.lean) * s.side, SOLE, look, kneels, down, Fighter.LEAN * o.lean * s.side, holds).also { if (!holds) a.act.lookPitch = pitch.coerceIn(-0.6f, 0.7f) }
            s.sits && !down -> { val b = s.seat; a.sits(dt, if (b < 0) 0.55f else -2.95f, if (b < 0) 0.44f else com.blazebaal.venice.jobs.StationRun.SEAT_Y[b], 0.86f, SOLE, look, pitch); if (holds) { val w = Pilot.wrap(look); val q = w.coerceIn(-Fighter.SEATED, Fighter.SEATED); a.act.yaw = w - q; a.act.twist = q * 0.5f; a.act.lookYaw = q - a.act.twist } }
            down || kneels && !Aboard.inCabin(x, y) -> a.deck(dt, x, y, z, look, kneels, down, 0f, holds); else -> a.roam(dt, x, y, z, yaw, look, pitch, holds) }
        // he has been hit: thrown back by it, wherever he stands
        if (o.hurtT < 1.6f && !down) { o.hurtT += dt; a.wound = o.wound; a.from = if (o.wound % 2 == 0) 1f else -1f; if (!s.sits) a.flinch(o.hurtT, z); if (holds) { a.act.left = null; a.act.right = null } }
        // a hand to the radio on the shoulder while he speaks
        if (talks && !holds && !down) { val q = a.act; val g = o.radio; val c = cos(q.yaw + q.twist); val n = sin(q.yaw + q.twist); val up = if (q.body == Act.Body.SIT) 0.47f else 1.30f - 0.5f * q.bend; g.p[0] = q.x + c * 0.17f - n * 0.10f; g.p[1] = q.y + n * 0.17f + c * 0.10f; g.p[2] = q.z + up; g.axis[0] = -n * -0.55f; g.axis[1] = c * -0.55f; g.axis[2] = 0.83f; g.back[0] = c; g.back[1] = n; g.back[2] = 0f; q.left = g; q.reach = 0.30f; q.lookPitch = max(q.lookPitch, 0.14f) }
    }
    /** [mine]: your launch's frame, [boats]: everybody's, [look]: somebody's clothes by his seat in the room (-1 you); [yaw]: where you look, against the bow; [low]: metres free over the water here */
    fun update(dt: Float, mine: FloatArray?, boats: List<Pair<Int, FloatArray>>, look: (Int) -> String, yaw: Float, /** down + */ pitch: Float, low: Float, camX: Float, camY: Float, guns: ArmedScene?) {
        hull = mine; frame++; for (k in shots.keys.toList()) shots[k] = shots[k]!! + dt; val q = CrewRun.crews ?: return; val my = if (CrewRun.riding) q.id else q.own
        for (c in Wire.others()) { if (c.crew.isEmpty()) continue; val cr = q.crew(c.crew) ?: continue; val seat = q.seats(c.crew).entries.firstOrNull { it.value == c.who }?.key ?: continue
            val o0 = all[c.who]; val m: FloatArray
            if (c.crew == my || cr.driver == Wire.me) { m = mine ?: continue } else { val s = boats.firstOrNull { it.first == (Wire.of(cr.driver)?.seat ?: -1) }?.second ?: continue; if (hypot(s[0] - camX, s[1] - camY) > 90f) continue; m = xf.set(s[0], s[1], s[2], s[3], -s[4], s[5], 1f, 0f, o0?.m ?: FloatArray(16)) }
            val o = all.getOrPut(c.who) { One(c.who) }; o.seen = frame; o.gun.who = c.who; m.copyInto(o.m); o.body.want(look(c.seat)); val hot = (shots[c.who] ?: 99f) < 4f; val rd = RaidRun.raids?.cases?.firstOrNull { c.who in it.officers }?.raid; val t = rd?.craft?.firstOrNull { !it.police && !it.empty }?.boat; val to = if (t == null) 0f else atan2(m[4] * (t.x - m[12]) + m[5] * (t.y - m[13]), m[0] * (t.x - m[12]) + m[1] * (t.y - m[13]))
            if (c.who == walker) continue      // (he is over on the other boat: render/PoliceScene has him)
            val h = RaidRun.gunOf(c.who); val b = CrewRun.body(c.who); val at = if (h != null && h.up > 0.05f) h.yaw else b?.look ?: to; val lies = c.health <= 0f || b?.has(MateBody.DOWN) == true; val has = h != null && h.up > 0.05f && !lies
            val sp = b?.spot ?: Spot.FEET; val tx = b?.x ?: SX; val ty = b?.y ?: (if (seat == Crew.Seat.RADAR) -SY else SY); val tz = b?.z ?: SOLE; val tw = b?.yaw ?: at; if (o.fx.isNaN()) { o.fx = tx; o.fy = ty; o.fz = tz; o.fyaw = tw; o.look = at; o.pitch = b?.pitch ?: 0f }
            val e = 1f - exp(-dt * 9f); o.fx += (tx - o.fx) * e; o.fy += (ty - o.fy) * e; o.fz += (tz - o.fz) * e; o.fyaw += Pilot.wrap(tw - o.fyaw) * e; o.look = Pilot.wrap(o.look + Pilot.wrap(at - o.look) * (1f - exp(-dt * 11f))); o.pitch += ((b?.pitch ?: 0f) - o.pitch) * (1f - exp(-dt * 11f))
            val hurt = b?.has(MateBody.HURT) == true; if (hurt && !o.was) { o.hurtT = 0f; o.wound = (o.wound + 1) % 4; bleed(o, guns) }; o.was = hurt
            if (mineToo(o) && atDoor(o.fx, o.fy)) door?.invoke(dt); hold(o, sp, o.fx, o.fy, o.fz, o.fyaw, o.look, o.pitch, b?.has(MateBody.KNEEL) == true, lies, has || b?.has(MateBody.LASER) == true, b?.has(MateBody.TALK) == true, dt)
            val las = b?.has(MateBody.LASER) == true && !has; o.laser.k = (o.laser.k + (if (las) dt else -dt) / 0.45f).coerceIn(0f, 1f); o.laser.before(o.body, o.way.act, o.m, o.look, o.pitch, o.laser.k, b?.has(MateBody.KNEEL) == true, dt)
            if (has) o.aimP += ((h?.pitch ?: 0f) - o.aimP) * (1f - exp(-dt * 11f)) else o.aimP = 0f
            if (has) o.gun.before(o.body, o.way.act, o.m, o.look, o.aimP, h?.up ?: (if (hot) 1f else 0f), h?.arm ?: Arm.PISTOL, hot && h == null, dt, h?.reload ?: -1f, h?.kick ?: 0f, h?.fit ?: emptyList()); o.body.update(o.m, o.way.act, dt); o.laser.after(o.body, o.m, dt); if (has) o.gun.after(o.body, o.m, dt, guns) }
        val i = all.entries.iterator(); while (i.hasNext()) { val o = i.next().value; if (o.seen != frame) { o.body.release(); i.remove() } }
        // you
        if (!CrewRun.riding || mine == null) { self?.let { it.body.release(); self = null }; deckEye.reset(); CrewRun.deck = null; mine0 = null; aim = null; return }
        val o = self ?: One(Wire.me).also { self = it }; mine.copyInto(o.m); o.body.want(look(-1)); kneel += ((if (low < 2.45f && !CrewRun.indoors && !CrewRun.sitting || RaidRun.down) 1f else 0f) - kneel) * min(1f, dt * 4f)
        if (RaidRun.hurtT < 0.05f && !o.was) { o.was = true; o.hurtT = 0f; o.wound = (o.wound + 1) % 4 } else if (RaidRun.hurtT > 0.2f) o.was = false
        val armed = holds || (RaidRun.gun?.up ?: 0f) > 0.04f || HandLaser.up > 0.04f; walks(o, dt, yaw, armed); val w = CrewRun.deck; val a = o.way
        if (w != null) { o.fx = w.x; o.fy = w.y; o.fz = w.z; o.fyaw = w.yaw; if (atDoor(w.x, w.y)) door?.invoke(dt) } else { val s = CrewRun.spot; o.fx = s.x; o.fy = if (s == Spot.FEET) s.y * (if (o.side < 0f) -1f else 1f) else s.y; o.fz = SOLE; o.fyaw = if (s.sits) 0f else yaw }
        hold(o, CrewRun.spot, o.fx, o.fy, o.fz, o.fyaw, if (w != null && w.going && !armed) w.yaw + Pilot.wrap(yaw - w.yaw).coerceIn(-1.2f, 1.2f) else yaw, pitch, kneel > 0.5f, RaidRun.down, armed, CrewRun.talkT > 0f, dt)
        mine0 = MateBody(CrewRun.spot, o.fx, o.fy, o.fz, o.fyaw, yaw, pitch, CrewRun.wears or (if (kneel > 0.5f) MateBody.KNEEL else 0) or (if (RaidRun.down) MateBody.DOWN else 0))
        o.laser.before(o.body, a.act, o.m, yaw, pitch, if (holds) 0f else HandLaser.up, kneel > 0.5f, dt); a.act.x += deckEye.shiftX; a.act.y += deckEye.shiftY; if (holds) hold.into(a.act); o.body.update(o.m, a.act, dt)
        if (o.body.ready && !o.body.eye[0].isNaN()) { val e = o.body.eye; for (i in 0..2) eyeB[i] = o.m[i * 4] * (e[0] - o.m[12]) + o.m[i * 4 + 1] * (e[1] - o.m[13]) + o.m[i * 4 + 2] * (e[2] - o.m[14]); deckEye.update(dt, eyeB, o.fx, o.fy, o.fz, yaw, w != null && !RaidRun.down) }
        o.laser.after(o.body, o.m, dt)
        if (holds && o.body.ready) o.body.bodyNow?.let { n -> n.handTurn(1, hz, hy); hold.hang(o.body.handR, hz, hy, dt); guns?.put(o.m, hold) }
    }
    private fun bleed(o: One, g: ArmedScene?) { val m = o.m; val x = o.fx; val y = o.fy; val z = o.fz + 1.15f; val a = o.look + 2.6f; g?.gore?.hit(m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14], floatArrayOf(m[0] * cos(a) + m[4] * sin(a), m[1] * cos(a) + m[5] * sin(a), 0.1f), ArmedScene.GameSpeed.v, 1.3f) }
    /** for render/PoliceScene.kit: who is to be dressed, and whose cap is seen (not your own from inside your head) */
    fun dressed(inside: Boolean): List<Triple<Actor, Boolean, Int>> { val l = ArrayList<Triple<Actor, Boolean, Int>>(); for (o in all.values) if (o.body.ready) l.add(Triple(o.body, o.who != walker && !RaidRun.away(o.who) && !com.blazebaal.venice.jobs.SceneRun.afoot(o.who), CrewRun.body(o.who)?.flags ?: 0)); self?.let { if (it.body.ready) l.add(Triple(it.body, !inside && walker != Wire.me && CrewRun.walk == null && !RaidRun.taking, com.blazebaal.venice.jobs.Armory.gear)) }; return l }
    fun draw(vp: FloatArray, inside: Boolean, sunDir: FloatArray, sun: FloatArray, sky: FloatArray, cam: FloatArray, visible: (Float, Float, Float) -> Boolean) {
        for (o in all.values) if (o.body.ready && o.who != walker && !RaidRun.away(o.who) && !com.blazebaal.venice.jobs.SceneRun.afoot(o.who) && visible(o.m[12], o.m[13], 5f)) o.body.draw(vp, false, sunDir, sun, sky, cam, 1f); self?.let { if (it.body.ready && walker != Wire.me && CrewRun.walk == null && !RaidRun.taking && !(inside && RaidRun.sight > 0.5f && com.blazebaal.venice.jobs.Armory.scoped)) it.body.draw(vp, inside, sunDir, sun, sky, cam, 1f) }
    }
    companion object { const val SX = -1.95f; const val SY = 0.58f; const val SOLE = 0.36f }
}
