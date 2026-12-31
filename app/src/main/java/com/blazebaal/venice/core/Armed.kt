// A chase after people who shoot. It rides on core/Pursuit (the boat, its pilot, the flight) and adds the rest: the step it is at, their
// shots and yours, the motor that takes several hits before it goes, the boats that come to help and close the ring, the surrender, and
// failing. The gun is allowed only once they have shown theirs. Pure logic; the render thread's.
package com.blazebaal.venice.core

import java.util.Random
import kotlin.math.*

class Armed(private val world: WorldMap, val p: Pursuit, seed: Long) {
    enum class Step { FLIGHT, FIGHT, BURST, STOPPED, SURRENDER, OVER, FAILED }
    enum class On { WATER, WALL, HULL, GLASS, MOTOR, MINE, OTHER, /** a pole, a wooden boat */ WOOD, /** somebody */ BODY }
    sealed class Ev {
        /** a line of core/ChaseLines */ class Say(val step: ChaseLines.Step, val who: String) : Ev()
        /** a round struck something at (x, y, z), the surface facing (nx, ny, nz); [by] true: yours; [from]: where it was fired, when it may leave a mark on a boat (where exactly is for the eye: render/ArmedScene) */ class Hit(val on: On, val x: Float, val y: Float, val z: Float, val nx: Float, val ny: Float, val nz: Float, val by: Boolean, val from: FloatArray? = null) : Ev()
        /** they fired, from there, towards there */ class Theirs(val x: Float, val y: Float, val z: Float, val tx: Float, val ty: Float, val tz: Float, val near: Float, /** a colleague's: his number, 0 one of theirs */ val who: Int = 0) : Ev()
        object Burst : Ev(); object Surrounded : Ev(); object Weapon : Ev(); object Danger : Ev(); object Fade : Ev(); class Failed(val why: String) : Ev()
    }
    /** a patrol that comes to help. [slot]: where it lies in the ring, against the stopped boat */
    class Mate(val n: Int, val name: String, x: Float, y: Float, h: Float, world: WorldMap) {
        val boat = Boat(x, y, h).also { it.topK = 1.12f; it.thrustK = 1.25f }; val pilot = Pilot(world); @Volatile var want: FloatArray? = null; internal var planT = 0f; var slot: FloatArray? = null; var set = false; internal var near = false
        fun route(r: FloatArray?) { want = null; if (r != null && r.size >= 4) pilot.follow(r) }
    }
    val r = Random(seed); var step = Step.FLIGHT; private set; var stepT = 0f; private set; var clock = 0f; private set
    /** what is in your hand: the pistol, or the long gun you carry (jobs/ArmedRun changes it) */ var gun = Sidearm(seed xor 77L); val mates = ArrayList<Mate>()
    /** 1 sound .. 0 gone; yours: what your boat can still take */
    var motor = 1f; private set; var mine = 1f; private set
    /** how long the engine has been gone (s) */ var goneT = 0f; private set
    /** you may shoot: they started it */
    val free get() = step == Step.FIGHT
    /** where the shooter is in their boat (forward, left, up) and how far the arm is up; how long since the last shot */
    val shooter = floatArrayOf(-0.6f, 0.35f, 1.25f); var raise = 0f; private set; var theirShot = 9f; private set
    /** the surrender of each of the two (s since it began for them, -1: not yet) */
    fun yielding(i: Int) = if (step < Step.SURRENDER) -1f else (if (step == Step.SURRENDER) stepT else 99f) - (if (i == 0) 0f else 1.15f)
    private var next = 3.4f; private var burst = 0; private var talk = 5f; private var hits = 0; private var backT = 13f; private var warnT = 0f; private var asked = 0; private var said = HashSet<String>(); private var civil = 0; var penalty = 0f; private set
    /** exact surfaces, if the renderer has them: ray (origin, direction) in the world against their boat (false) or yours (true) -> distance, normal */
    var surface: ((FloatArray, FloatArray, Boolean) -> FloatArray?)? = null
    private val dir = FloatArray(3); private val L get() = p.call.model.lengthM; private val B get() = p.call.model.beamM

    private fun go(s: Step) { step = s; stepT = 0f }
    private fun say(s: ChaseLines.Step, who: String, ev: MutableList<Ev>, once: Boolean = false) { if (once && !said.add("$s$who")) return; ev.add(Ev.Say(s, who)) }

    /** [mx], [my], [mh], [mv]: your boat. [ways] plans a route for a mate off the thread (its want) */
    fun update(dt: Float, mx: Float, my: Float, mh: Float, mv: Float, ev: MutableList<Ev>) {
        if (dt <= 0f || step == Step.FAILED) return
        if (step >= Step.BURST) goneT += dt; stepT += dt; clock += dt; talk -= dt; warnT -= dt; theirShot += dt; val b = p.boat; val d = hypot(b.x - mx, b.y - my)
        when (step) {
            Step.FLIGHT -> { if (stepT > 1f) say(ChaseLines.Step.FLIGHT, "them", ev, true); if (stepT > 3.2f) say(ChaseLines.Step.FLIGHT, "air", ev, true); if (stepT > 8f) say(ChaseLines.Step.FLIGHT, "room", ev, true)
                if (stepT > 14f && d < 75f && p.seen || stepT > 30f && d < 110f) { go(Step.FIGHT); next = 1.1f; ev.add(Ev.Danger) } }
            Step.FIGHT -> fight(dt, mx, my, mh, mv, d, ev)
            Step.BURST -> { p.maim(0f); if (stepT > 1.4f) say(ChaseLines.Step.ENGINE, "mate", ev, true); if (stepT > 4.2f) say(ChaseLines.Step.ENGINE, if (r.nextBoolean()) "falco" else "them", ev, true); if (abs(b.surge) < 1.0f && stepT > 4f || stepT > 16f) { p.freeze(); go(Step.STOPPED); say(ChaseLines.Step.STOPPED, "air", ev) } }
            Step.STOPPED -> { if (stepT > 3f) say(ChaseLines.Step.STOPPED, "loud", ev, true); if (stepT > 7f) say(ChaseLines.Step.STOPPED, "sky", ev, true); val ring = mates.isNotEmpty() && mates.all { it.set }; if (ring) say(ChaseLines.Step.STOPPED, "patrol", ev, true)
                if (stepT > 3f && ring && d < 55f || stepT > 8f && d < 70f) { go(Step.SURRENDER); ev.add(Ev.Surrounded); say(ChaseLines.Step.SURRENDER, "them", ev) } }
            Step.SURRENDER -> { if (stepT > 2.4f) say(ChaseLines.Step.SURRENDER, "mate", ev, true); if (stepT > 4.6f) { go(Step.OVER); say(ChaseLines.Step.OVER, "air", ev); ev.add(Ev.Fade) } }
            Step.OVER -> { if (stepT > 4f) say(ChaseLines.Step.OVER, "patrol", ev, true); if (stepT > 8f) say(ChaseLines.Step.OVER, "room", ev, true); if (stepT > 14f) say(ChaseLines.Step.OVER, "mate", ev, true) }
            Step.FAILED -> { }
        }
        raise += ((if (step == Step.FIGHT && (next < 1.0f || burst > 0)) 1f else 0f) - raise) * min(1f, dt * 5f)
        help(dt, mx, my)
    }
    private fun fight(dt: Float, mx: Float, my: Float, mh: Float, mv: Float, d: Float, ev: MutableList<Ev>) {
        next -= dt
        if (next <= 0f && d < 105f && p.seen) {
            if (burst == 0) burst = 1 + r.nextInt(3); burst--; next = if (burst > 0) 0.28f + 0.14f * r.nextFloat() else 2.1f + 2.4f * r.nextFloat() + (if (p.skyLit) 0.9f else 0f); theirShot = 0f; theirs(mx, my, mh, mv, d, ev)
            if (!weapon) { weapon = true; ev.add(Ev.Weapon); say(ChaseLines.Step.ARMED, "mate", ev, true) }
        }
        if (stepT > 3.5f) say(ChaseLines.Step.ARMED, "air", ev, true); if (stepT > 7f) say(ChaseLines.Step.ARMED, "room", ev, true); if (stepT > 12f) say(ChaseLines.Step.ARMED, "loud", ev, true); if (stepT > 21f) say(ChaseLines.Step.BACKUP, "room", ev, true); if (stepT > 28f) say(ChaseLines.Step.BACKUP, "falco", ev, true)
        if (mates.any { hypot(it.boat.x - mx, it.boat.y - my) < 140f }) say(ChaseLines.Step.BACKUP, "patrol", ev, true)
        // hurt, it coughs
        p.maim(motor)
    }
    private var weapon = false
    /** one of theirs: aimed from a boat that jumps, at a boat that jumps. Most go by */
    private fun theirs(mx: Float, my: Float, mh: Float, mv: Float, d: Float, ev: MutableList<Ev>) {
        val f = spot(shooter); val hit = r.nextFloat() < (0.34f - d * 0.0024f - abs(mv) * 0.004f - (if (p.skyLit) 0.05f else 0f)).coerceIn(0.05f, 0.3f)
        val a = r.nextFloat() * 6.283f; val e = if (hit) 0f else 2.2f + 5f * r.nextFloat(); val c = cos(mh); val s = sin(mh); val al = if (hit) -1.2f + 4.4f * r.nextFloat() else 0f; val ac = if (hit) (r.nextFloat() - 0.5f) * 1.5f else 0f; val tx = mx + c * al - s * ac + cos(a) * e; val ty = my + s * al + c * ac + sin(a) * e; val tz = if (hit) 0.35f + 1.5f * r.nextFloat() else if (r.nextFloat() < 0.6f) 0f else 1.9f + r.nextFloat()
        ev.add(Ev.Theirs(f[0], f[1], f[2], tx, ty, tz, e))
        dir[0] = tx - f[0]; dir[1] = ty - f[1]; dir[2] = tz - f[2]; val n = sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2]); for (i in 0..2) dir[i] /= n
        if (hit) { val q = surface?.invoke(f, dir.copyOf(), true); val t = q?.get(0) ?: n; ev.add(Ev.Hit(On.MINE, f[0] + dir[0] * t, f[1] + dir[1] * t, f[2] + dir[2] * t, q?.get(1) ?: -dir[0], q?.get(2) ?: -dir[1], q?.get(3) ?: -dir[2], false, f)); mine -= 0.075f; if (mine < 0.35f) say(ChaseLines.Step.WARN, "mate", ev, true); if (mine <= 0f) fail("La barca non regge più", ev) }
        else ev.add(land(f, dir, 160f, false))
    }
    /** a point of their boat in the world */
    fun spot(q: FloatArray): FloatArray { val b = p.boat; val c = cos(b.heading); val s = sin(b.heading); return floatArrayOf(b.x + c * q[0] - s * q[1], b.y + s * q[0] + c * q[1], b.z + q[2]) }
    val motorAt get() = floatArrayOf(-L * 0.46f, 0f, 0.62f)
    private fun land(o: FloatArray, d: FloatArray, far: Float, by: Boolean): Ev.Hit {
        var t = 1.5f; while (t < far) { val x = o[0] + d[0] * t; val y = o[1] + d[1] * t; val z = o[2] + d[2] * t; if (z <= 0f) { val k = if (d[2] < -1e-3f) o[2] / -d[2] else t; return Ev.Hit(On.WATER, o[0] + d[0] * k, o[1] + d[1] * k, 0f, 0f, 0f, 1f, by) }; if (z < 9f && world.solid(x, y) > 0.5f) return Ev.Hit(On.WALL, x, y, z, -d[0], -d[1], 0f, by); t += 0.6f }
        return Ev.Hit(On.OTHER, o[0] + d[0] * far, o[1] + d[1] * far, o[2] + d[2] * far, 0f, 0f, 1f, by)
    }
    /** where a ray first meets an upright box round (x, y) turned by [h]: distance, or NaN */
    private fun box(o: FloatArray, d: FloatArray, x: Float, y: Float, h: Float, hl: Float, hb: Float, z0: Float, z1: Float, n: FloatArray? = null): Float {
        val c = cos(h); val s = sin(h); val px = o[0] - x; val py = o[1] - y; val a = floatArrayOf(px * c + py * s, -px * s + py * c, o[2]); val v = floatArrayOf(d[0] * c + d[1] * s, -d[0] * s + d[1] * c, d[2]); val lo = floatArrayOf(-hl, -hb, z0); val hi = floatArrayOf(hl, hb, z1); var t0 = 0f; var t1 = 1e9f; var ax = 0
        for (i in 0..2) { if (abs(v[i]) < 1e-6f) { if (a[i] < lo[i] || a[i] > hi[i]) return Float.NaN; continue }; var q = (lo[i] - a[i]) / v[i]; var w = (hi[i] - a[i]) / v[i]; if (q > w) { val k = q; q = w; w = k }; if (q > t0) { t0 = q; ax = i }; t1 = min(t1, w); if (t0 > t1) return Float.NaN }
        if (n != null) { val g = -sign(v[ax]); n[0] = if (ax == 0) g * c else if (ax == 1) -g * s else 0f; n[1] = if (ax == 0) g * s else if (ax == 1) g * c else 0f; n[2] = if (ax == 2) g else 0f }
        return t0
    }
    /** your round, from [o] along [d]. [others]: boats of the traffic (Obstacles' boxes) that must not be hit */
    fun shoot(o: FloatArray, d: FloatArray, others: List<FloatArray>, ev: MutableList<Ev>) {
        val b = p.boat; val g = land(o, d, 260f, true); val far = hypot(hypot(g.x - o[0], g.y - o[1]), g.z - o[2])
        val m = spot(motorAt); val n = FloatArray(3); val tm = box(o, d, m[0], m[1], b.heading, 0.42f, 0.34f, b.z + 0.05f, b.z + 1.30f, n)
        val nb = FloatArray(3); val tb = box(o, d, b.x, b.y, b.heading, L * 0.49f, B * 0.48f, b.z - 0.3f, b.z + 1.05f, nb)
        // somebody in the way, or behind and close to the line
        for (q in others) { val t = box(o, d, q[0], q[1], q[2], q[3] + 0.6f, q[4] + 0.6f, 0f, 2.6f); if (!t.isNaN() && t < min(far, if (tb.isNaN()) 1e9f else tb)) { civil++; penalty += 1f; if (warnT <= 0f) { warnT = 6f; say(ChaseLines.Step.WARN, "mate", ev); if (civil == 2) say(ChaseLines.Step.WARN, "room", ev) }; ev.add(Ev.Hit(On.OTHER, o[0] + d[0] * t, o[1] + d[1] * t, o[2] + d[2] * t, -d[0], -d[1], 0f, true)); if (civil >= 4) fail("Hai colpito delle barche innocenti", ev); return } }
        if (!tm.isNaN() && tm < far) { hits++; ev.add(Ev.Hit(On.MOTOR, o[0] + d[0] * tm, o[1] + d[1] * tm, o[2] + d[2] * tm, n[0], n[1], n[2], true, o.copyOf(3))); hurt(gun.st.power / NEED, ev); return }
        val s = surface?.invoke(o, d, false); val t = s?.get(0) ?: tb
        if (!t.isNaN() && t < far) {
            val x = o[0] + d[0] * t; val y = o[1] + d[1] * t; val z = o[2] + d[2] * t; if (s != null) { nb[0] = s[1]; nb[1] = s[2]; nb[2] = s[3] }; val f = (x - b.x) * cos(b.heading) + (y - b.y) * sin(b.heading)
            ev.add(Ev.Hit(if (s != null && s.size > 4 && s[4] > 0f) On.GLASS else On.HULL, x, y, z, nb[0], nb[1], nb[2], true, o.copyOf(3)))
            // into the stern: some of it reaches the motor
            if (f < -L * 0.32f) hurt(0.35f * gun.st.power / NEED, ev); if (z > b.z + 0.9f && abs(f) < L * 0.25f && warnT <= 0f) { warnT = 8f; ev.add(Ev.Say(ChaseLines.Step.WARN, "mate")) }
            return
        }
        ev.add(g)
    }
    private fun hurt(k: Float, ev: MutableList<Ev>) {
        if (step != Step.FIGHT) return; motor -= k; if (talk <= 0f) { talk = 4.5f; say(ChaseLines.Step.HIT, if (motor < 0.45f && r.nextBoolean()) "them" else "mate", ev) }
        if (motor <= 0.01f) { motor = 0f; go(Step.BURST); p.burst(); ev.add(Ev.Burst) }
    }
    /** the pull on your aim towards the motor: gentle, only when you are nearly on it; yaw and pitch to add this frame */
    fun assist(dt: Float, eye: FloatArray, head: Float, o: FloatArray) {
        o[0] = 0f; o[1] = 0f; if (!free || gun.up < 0.9f) return; val m = spot(motorAt); val lead = p.boat; m[0] += cos(lead.heading) * lead.surge * 0.02f; m[1] += sin(lead.heading) * lead.surge * 0.02f
        val dx = m[0] - eye[0]; val dy = m[1] - eye[1]; val dz = m[2] - eye[2]; val d = hypot(dx, dy); if (d > 95f) return; val ey = Pilot.wrap(atan2(dy, dx) - head - gun.yaw); val ep = atan2(dz, d) - gun.pitch; val off = hypot(ey, ep); val cone = 0.035f + 1.6f / max(8f, d); if (off > cone) return
        val k = min(1f, dt * 3.2f) * (1f - off / cone * 0.6f); o[0] = ey * k; o[1] = ep * k
    }
    fun fail(why: String, ev: MutableList<Ev>) { if (step >= Step.STOPPED) return; go(Step.FAILED); say(ChaseLines.Step.FAIL, "room", ev); ev.add(Ev.Failed(why)) }

    // ---------------------------------------------------------------- the others
    /** two boats asked for; the caller puts them on the water (from real patrols, or out of sight) with [join] */
    val wantsHelp get() = asked == 0 && (step == Step.FIGHT && stepT > 4f || step == Step.BURST || step == Step.STOPPED)
    fun asked() { asked = 1 }
    fun join(m: Mate) { mates.add(m) }
    private fun help(dt: Float, mx: Float, my: Float) {
        val b = p.boat; val still = step >= Step.STOPPED
        for ((i, m) in mates.withIndex()) {
            val q = m.boat; val d = hypot(q.x - b.x, q.y - b.y); m.planT -= dt
            if (still && m.slot == null) m.slot = ring(i, mx, my)
            val s = m.slot
            if (still && s != null && hypot(q.x - s[0], q.y - s[1]) < 30f && Pilot.sees(world, q.x, q.y, s[0], s[1])) {
                // the last metres: slower and slower, turning in on it, then held there
                val e = hypot(s[0] - q.x, s[1] - q.y); val v = min(6f, 0.35f + e * 0.42f).coerceAtMost(abs(q.surge) + dt * 3f + 0.2f); val a = atan2(s[1] - q.y, s[0] - q.x); val face = if (e > 5f) a else s[2]
                q.heading = Pilot.wrap(q.heading + Pilot.wrap(face - q.heading) * min(1f, dt * (if (e > 5f) 1.4f else 0.8f))); if (e > 0.05f) { val go = min(e, v * dt); q.x += cos(a) * go; q.y += sin(a) * go }; q.surge = if (e > 0.6f) v else q.surge * (1f - min(1f, dt * 2f)); q.pitch *= 1f - min(1f, dt); q.roll = 0.02f * sin(clock * 1.2f + i * 2f); q.z += (0f - q.z) * min(1f, dt * 2f); q.time += dt; m.set = e < 2.5f; continue
            }
            if (m.planT <= 0f && m.want == null) { m.planT = if (d > 200f) 5f else 2.2f; val g = s ?: floatArrayOf(b.x - cos(b.heading) * (14f + 9f * i), b.y - sin(b.heading) * (14f + 9f * i)); if (world.solid(g[0], g[1]) < 0.3f) m.want = floatArrayOf(q.x, q.y, g[0], g[1]) else m.want = floatArrayOf(q.x, q.y, b.x, b.y) }
            val goal = if (still) min(18f, 3f + d * 0.25f) else if (d < 30f) abs(b.surge) else 26f
            m.pilot.extra = listOf(floatArrayOf(b.x, b.y, b.heading, L * 0.5f, B * 0.5f, 5f, cos(b.heading) * b.surge, sin(b.heading) * b.surge), floatArrayOf(mx, my, 0f, 4.3f, 1.3f, 5f, 0f, 0f)); m.pilot.drive(dt, q, goal); for (k in 0 until 2) q.update(dt / 2f, m.pilot.throttle, m.pilot.steer, world)
        }
    }
    /** a place in the ring: on water, not where you or another already are */
    private fun ring(i: Int, mx: Float, my: Float): FloatArray? {
        val b = p.boat; val taken = ArrayList<Float>(); taken.add(atan2(my - b.y, mx - b.x)); for (m in mates) m.slot?.let { taken.add(atan2(it[1] - b.y, it[0] - b.x)) }; var best: FloatArray? = null; var top = -9f
        for (k in 0 until 24) for (rad in floatArrayOf(11f, 14f, 9f, 18f)) { val a = k * PI.toFloat() / 12f; val x = b.x + cos(a) * rad; val y = b.y + sin(a) * rad; if ((-1..1).any { world.solid(x + cos(a) * it * 4f, y + sin(a) * it * 4f) > 0.2f } || !Pilot.sees(world, x, y, b.x, b.y)) continue; val apart = taken.minOf { abs(Pilot.wrap(a - it)) }; val sc = apart - abs(rad - 11f) * 0.04f; if (sc > top) { top = sc; best = floatArrayOf(x, y, a + PI.toFloat()) } }
        return best ?: floatArrayOf(b.x - cos(b.heading) * 11f, b.y - sin(b.heading) * 11f, b.heading)
    }
    /** the test menu's: straight to a step */
    fun jump(s: Step, ev: MutableList<Ev>) { when (s) {
        Step.FLIGHT -> { }; Step.FAILED -> fail("Prova", ev)
        Step.FIGHT -> { go(s); next = 1.1f; ev.add(Ev.Danger) }
        Step.BURST -> { go(Step.FIGHT); weapon = true; motor = 0.02f; hurt(1f, ev) }
        else -> { weapon = true; motor = 0f; p.burst(); p.maim(0f); p.freeze(); go(Step.STOPPED); if (s == Step.SURRENDER) { go(s); ev.add(Ev.Surrounded); say(ChaseLines.Step.SURRENDER, "them", ev) } } } }
    companion object { /** good hits it takes */ const val NEED = 7f }
}
