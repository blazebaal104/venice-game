// The people of an event on the quay (core/SceneEvent, jobs/SceneRun), what lies about, the boat it is about and its smoke. The same characters as everybody else
// (render/Actor), moving as recorded people do (core/Mocap); only near, only what can be seen, fewer on a small phone.
package com.blazebaal.venice.render

import android.content.Context
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.jobs.SceneRun
import com.blazebaal.venice.ui.Settings
import kotlin.math.*

class SceneArt(private val ctx: Context) {
    private class Who(val a: Actor) { val act = Act(); var clip = ""; var t = 0f; var len = 9f; var k = 0f; val l = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.03f, Grip.Kind.WRAP, slips = false); val r = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.03f, Grip.Kind.WRAP, slips = false); var x = 0f; var y = 0f; var yaw = 0f; var out = false
        /** off home, or running: the way (world), and whether its end is out of sight; tied: which frame the body is in, true the launch's */ var walk: Boarding? = null; var way: List<FloatArray>? = null; var hidden = false; var at = 0; var seen = true; var tied = false; var goT = 0f; var job: java.util.concurrent.Future<Pair<List<FloatArray>, Boolean>?>? = null }
    private var of: SceneRun.Entry? = null; private val who = HashMap<Int, Who>(); private val one = FloatArray(16).also { for (i in 0..3) it[i * 5] = 1f }; private val m = FloatArray(16); private val props = HashMap<String, Mesh>(); private var nextT = 0f; private var clock = 0f; private var offT = 0f
    val on get() = of != null
    private fun drop(gl: Boolean) { of?.clear = true; for (w in who.values) if (gl) w.a.release() else w.a.dropContext(); who.clear(); of = null; SceneRun.heads = emptyList() }
    fun release() { drop(true); mates.values.forEach { it.a.release() }; mates.clear(); props.values.forEach { it.release() }; props.clear(); cuffsM?.release(); cuffsM = null }
    fun lost() { drop(false); mates.values.forEach { it.a.dropContext() }; mates.clear(); props.clear(); cuffsM = null }

    /** [frame]: the launch's as you stand to it (render/PoliceScene.landM); [bench]: they are seen on her bench already */
    fun update(dt: Float, camX: Float, camY: Float, month: Int, frame: FloatArray, bench: Boolean, dress: (Int) -> String?, held: (BodyPose?) -> Unit) {
        mates(dt, dress)
        eyeX = camX; eyeY = camY; held(SceneRun.lead?.let { who[it.p.n]?.a?.bodyNow })
        val near = SceneRun.all.filter { hypot(it.e.at.x - camX, it.e.at.y - camY) < 150f }.minByOrNull { hypot(it.e.at.x - camX, it.e.at.y - camY) }
        val was = of; if (near !== was) { offT += dt; if (was == null || near == null && offT > 4f || near != null && offT > 1.2f || SceneRun.all.none { it === was }) { drop(true); of = near; offT = 0f } } else offT = 0f; if (of == null) return; if (of!!.e.arrived) there += dt; SceneRun.paving(of!!.e.at); if (of!!.e.ended) endT += dt else endT = 0f; val q = of!!;  val e = q.e; clock += dt; nextT -= dt; val most = if (Settings.simple) 4 else 6
        for (p in e.people.take(most)) {
            val w = who[p.n] ?: run { if (nextT > 0f) null else { nextT = 0.15f; Who(Actor(ctx)).also { n -> val r = java.util.Random(p.seed); val d = if (p.anziano) Casting.Dress.RETIRED else if (e.kind == SceneKind.TOURIST && p.role == SceneEvent.Role.VICTIM) Casting.Dress.TOURIST else if (p.ragazzo) Casting.Dress.STUDENT else if (r.nextBoolean()) Casting.Dress.CASUAL else Casting.Dress.WORKER
                n.a.want(Casting.look(r, p.woman, p.age, d, month, Settings.simple).encode()); SceneRun.looks[p.seed] = n.a.wears.encode(); n.x = p.x; n.y = p.y; n.yaw = p.yaw; who[p.n] = n } } } ?: continue
            val c = if (SceneRun.mine === q || w.tied) SceneRun.cuffs[p.n] else null; if (c != null) { cuffed(c, p, w, dt, frame, bench); continue }
            if (w.tied) { w.tied = false; w.a.reframe(frame, one); if (e.did("aboard:${p.n}")) w.out = true }
            if (e.did("aboard:${p.n}") || e.did("pickup:${p.n}") && SceneRun.fetchId(e, p) in SceneRun.fetched) { w.out = true; continue }; pose(q, p, w, dt); if (!w.out) w.a.update(one, w.act, dt) }
        q.clear = e.people.none { p -> who[p.n]?.let { !it.out && it.a.ready } == true }
    }
    // ---- colleagues who are ashore (jobs/SceneRun.feet)
    private class Mate(val a: Actor) { val act = Act(); var x = Float.NaN; var y = 0f; var z = 0f; var yaw = 0f; var seen = true }
    private val mates = HashMap<Int, Mate>(); private var clockM = 0f; val any get() = of != null || mates.isNotEmpty()
    private fun mates(dt: Float, dress: (Int) -> String?) {
        clockM += dt; for ((id, f) in SceneRun.feet) { if (!f.fresh || hypot(f.v[0] - eyeX, f.v[1] - eyeY) > 110f) continue; val look = dress(id) ?: continue; val m = mates.getOrPut(id) { Mate(Actor(ctx)) }; m.a.want(look); if (m.x.isNaN()) { m.x = f.v[0]; m.y = f.v[1]; m.z = f.v[2]; m.yaw = f.v[3] }
            val k = 1f - exp(-dt * 7f); m.x += (f.v[0] - m.x) * k; m.y += (f.v[1] - m.y) * k; m.z += (f.v[2] - m.z) * k; m.yaw = turn(m.yaw, f.v[3], dt * 5f); val a = m.act; a.x = m.x; a.y = m.y; a.z = m.z; a.yaw = m.yaw; a.clip = Mocap.clip("idle"); a.clipT = clockM; a.clipBack = 0.6f; a.clipLegs = 0f; a.left = null; a.right = null
            if (f.lead >= 0) of?.takeIf { it.e.id.hashCode() == f.event }?.let { who[f.lead]?.a?.bodyNow }?.let { arm.lead(it, a) }; m.a.update(one, a, dt) }
        val i = mates.entries.iterator(); while (i.hasNext()) { val (id, m) = i.next(); if (SceneRun.feet[id]?.fresh != true) { m.a.release(); i.remove() } }
    }
    private val arm = Arrest(1, 0)
    private var eyeX = 0f; private var eyeY = 0f; private var endT = 0f
    /** in your handcuffs (core/Custody): in the launch's frame, from the quay to her bench */
    private fun cuffed(c: SceneRun.Cuffed, p: SceneEvent.Person, w: Who, dt: Float, frame: FloatArray, bench: Boolean) {
        if (w.out) return; if (c.look.isEmpty()) c.look = w.a.wears.encode(); if (!w.tied) { w.tied = true; w.a.reframe(one, frame) }; val a = w.act; a.clip = null; a.clipLegs = 0f; a.clipBack = 0f; a.ground = null; a.hold = -1; a.soft = false; a.lean = 0f; a.side = 0f; a.twist = 0f
        c.c.pose(a, w.a.bodyNow); w.a.update(frame, a, dt); val m = frame; w.x = m[0] * a.x + m[4] * a.y + m[12]; w.y = m[1] * a.x + m[5] * a.y + m[13]; w.yaw = a.yaw + atan2(m[1], m[0]); if (c.c.step == Custody.Step.DONE && bench) w.out = true
    }
    private fun pose(q: SceneRun.Entry, p: SceneEvent.Person, w: Who, dt: Float) {
        val e = q.e; val a = w.act; val mood = e.mood(p); val talk = SceneRun.line?.let { it.n == p.n } == true && SceneRun.mine === q; val ran = q.ran[p.n]
        if (mood == SceneEvent.Mood.HELD) SceneRun.cuffYaw[p.seed]?.let { w.yaw = turn(w.yaw, it, dt * 3f) }
        val home = e.did("left:${p.n}") || e.ended && !e.waits(p) && !e.away(p) && endT > 1.5f + p.n * 1.4f && mood != SceneEvent.Mood.DOWN
        if (ran != null || home) { // away along the quay, round the first corner: nobody goes up in the air
            if (w.way == null) { val eyes = listOf(floatArrayOf(e.at.cx, e.at.cy), floatArrayOf(e.at.x, e.at.y)); val o = e.people.filter { it !== p && who[it.n]?.out == false && !e.gone(it) }.map { floatArrayOf(it.x, it.y) }; val fx = w.x; val fy = w.y; val f = w.job ?: SceneRun.paving(e.at)?.let { pv -> SceneRun.later { pv.leave(fx, fy, eyes, o, if (ran != null) 9f else 5f) } }?.also { w.job = it }
                if (f != null && f.isDone) { val l = try { f.get() } catch (x: Exception) { null }; w.way = l?.first ?: emptyList(); w.hidden = l?.second ?: false; w.at = 0; w.walk = Boarding().also { it.reset(w.x, w.y, p.z, w.yaw); if (ran == null) it.walk(Boarding.Place.MIDDLE, w.way!!) } } else { a.x = w.x; a.y = w.y; a.z = p.z; a.yaw = w.yaw; return } }
            val way = w.way!!; val far = hypot(w.x - eyeX, w.y - eyeY); var there = false
            if (ran != null) { var left = RUN * min(1f, w.goT * 1.2f) * dt; w.goT += dt; while (left > 0f && w.at < way.size) { val g = way[w.at]; val d = hypot(g[0] - w.x, g[1] - w.y); if (d <= left) { w.x = g[0]; w.y = g[1]; left -= d; w.at++ } else { w.yaw = turn(w.yaw, atan2(g[1] - w.y, g[0] - w.x), dt * 6f); w.x += (g[0] - w.x) / d * left; w.y += (g[1] - w.y) / d * left; left = 0f } }; there = w.at >= way.size
                if (there) { a.clip = null; a.clipLegs = 0f; a.clipBack = 0f } else play(w, "s_run", dt, true, true); a.x = w.x; a.y = w.y; a.z = Ground.at(w.x, w.y, p.z); a.yaw = w.yaw }
            else { val b = w.walk!!; b.update(dt, Float.NaN, 0f); b.pose(a, null, w.r); a.right = null; w.x = b.x; w.y = b.y; w.yaw = b.yaw; w.k = max(0f, w.k - dt * 2f); a.clip = if (b.walking) null else Mocap.clip("idle"); a.clipT = clock; a.clipLegs = 0f; a.clipBack = if (b.walking) 0f else 1f; there = !b.walking }
            // only once nobody can see them: behind the corner, or as far off as one can get and out of the picture
            if (there && (w.hidden && far > 6f || !w.seen || far > 85f)) w.out = true; return }
        // led away by a colleague, as his phone says
        SceneRun.feet.values.firstOrNull { it.fresh && it.lead == p.n && it.event == e.id.hashCode() }?.let { f -> val k = 1f - exp(-dt * 7f); w.x += (f.v[4] - w.x) * k; w.y += (f.v[5] - w.y) * k; val z = if (a.z == 0f) p.z else a.z; a.x = w.x; a.y = w.y; a.z = z + (f.v[6] - z) * k; w.yaw = turn(w.yaw, f.v[7], dt * 5f); a.yaw = w.yaw; a.clip = null; a.clipLegs = 0f; a.clipBack = 0f; Custody.behind(a, w.l, w.r, true, w.a.bodyNow); a.reach = 0.7f; return }
        val down = mood == SceneEvent.Mood.DOWN; val aim = if (SceneRun.open && SceneRun.mine === q && (SceneRun.pick == p.n || talk)) SceneRun.land?.you()?.let { atan2(it[1] - w.y, it[0] - w.x) } ?: p.yaw else p.yaw; if (mood != SceneEvent.Mood.HELD) w.yaw = turn(w.yaw, aim, dt * 2.2f)
        a.x = w.x; a.y = w.y; a.z = p.z; a.yaw = w.yaw; a.lookYaw = 0f; a.lookPitch = 0f; a.bend = 0f; a.left = null; a.right = null
        val clip = when { down -> "s_down"; talk && mood != SceneEvent.Mood.HELD -> if (mood == SceneEvent.Mood.ANGRY) "argue" else "ask"; else -> when (mood) { SceneEvent.Mood.ANGRY -> TURN[(p.n + (clock / 7f).toInt()) % 3]; SceneEvent.Mood.AFRAID -> "s_fear"; SceneEvent.Mood.SAD, SceneEvent.Mood.HELD -> "s_sad"; SceneEvent.Mood.NERVOUS -> if ((clock / 6f).toInt() % 2 == 0) "bored" else "s_over"; SceneEvent.Mood.HURT -> "s_hurt"; SceneEvent.Mood.DRUNK -> "s_drunk"; SceneEvent.Mood.PHONE -> "s_phone"; SceneEvent.Mood.THANKFUL -> if ((clock / 8f).toInt() % 2 == 0) "thanks" else "idle"; SceneEvent.Mood.LOOKING -> if ((p.n + (clock / 9f).toInt()) % 2 == 0) "s_look" else "nod"; else -> "idle" } }
        // helped up: from where he lay to his feet, once, in one recording
        if (!down && (w.clip == "s_down" && w.k > 0.5f || w.clip == "s_up" && w.t < 4.1f)) { play(w, "s_up", dt, true, true); w.k = 1f; return }
        play(w, clip, dt, down || clip == "s_sad" || clip == "s_drunk", false); if (mood == SceneEvent.Mood.HELD) { Custody.behind(a, w.l, w.r, true, null); a.reach = 0.7f }
    }
    private val TURN = listOf("angry", "argue2", "argue")
    private fun turn(a: Float, b: Float, k: Float): Float { var d = b - a; while (d > PI) d -= 2f * PI.toFloat(); while (d < -PI) d += 2f * PI.toFloat(); return a + d.coerceIn(-k, k) }
    /** a recording over the pose; [legs]: with its own legs, else the feet stay where they are */
    private fun play(w: Who, n: String, dt: Float, legs: Boolean, now: Boolean) {
        val a = w.act; val c = Mocap.clip(n) ?: Mocap.clip("idle"); if (c == null) { a.clip = null; return }
        if (w.clip != n) { if (now || w.k <= 0.02f) { w.clip = n; w.t = 0f } else { w.k = max(0f, w.k - dt / 0.35f); w.t += dt } } else { w.t += dt; w.k = min(1f, w.k + dt / 0.5f); if (!c.loop && w.t > c.seconds) { w.t = 0f; w.k = 0.02f } }
        val g = Mocap.clip(w.clip) ?: c; val k = w.k * w.k * (3f - 2f * w.k); a.clip = g; a.clipT = w.t; a.clipBack = if (now) 1f else k; a.clipLegs = if (now) 1f else if (legs || w.clip == "s_down" || w.clip == "s_up" || w.clip == "s_sad" || w.clip == "s_drunk") k else 0f; a.clipHead = 0.6f; a.stand = if (w.clip == "s_down" || w.clip == "s_up" || w.clip == "s_run") null else Mocap.clip("idle"); a.standT = clock + w.x
    }

    private val dir = FloatArray(3); private val sun = FloatArray(3); private val sky = FloatArray(3)
    fun draw(vp: FloatArray, sunDir0: FloatArray, sun0: FloatArray, sky0: FloatArray, cam: FloatArray, night: Float, k0: Float, seen: (Float, Float, Float) -> Boolean) {
        for (m in mates.values) if (m.a.ready && seen(m.x, m.y, 2f)) m.a.draw(vp, false, sunDir0, sun0, sky0, cam, 1f)
        val q = of ?: return; val e = q.e; val n = night.coerceIn(0f, 1f); dir[0] = sunDir0[0] * (1f - n) + e.at.nx * 0.5f * n; dir[1] = sunDir0[1] * (1f - n) + e.at.ny * 0.5f * n; dir[2] = sunDir0[2] * (1f - n) + 0.8f * n; val l = sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2]).coerceAtLeast(1e-4f)
        // by night the lamps of the quay, and your boat's own when you stand before them
        val lamp = if (SceneRun.open && SceneRun.mine === q) 1.25f else 0.8f; for (i in 0..2) { dir[i] /= l; sun[i] = sun0[i] * (1f - 0.7f * n) + LAMP[i] * lamp * n * k0; sky[i] = sky0[i] + LAMP[i] * 0.24f * n * k0 }
        val h = ArrayList<FloatArray>(); val mine = SceneRun.mine === q
        for (p in e.people) { val w = who[p.n] ?: continue; w.seen = seen(w.x, w.y, 2f); if (w.out || !w.a.ready || !w.seen) continue; w.a.draw(vp, false, dir, sun, sky, cam, 1f)
            if (mine) { val z = w.act.z + (if (e.mood(p) == SceneEvent.Mood.DOWN) 0.7f else 1.98f); val cw = vp[3] * w.x + vp[7] * w.y + vp[11] * z + vp[15]; if (cw > 0.5f) h.add(floatArrayOf((vp[0] * w.x + vp[4] * w.y + vp[8] * z + vp[12]) / cw * 0.5f + 0.5f, 0.5f - (vp[1] * w.x + vp[5] * w.y + vp[9] * z + vp[13]) / cw * 0.5f, p.n.toFloat())) } }
        if (mine) SceneRun.heads = h
    }
    /** where it smokes: the boat that burns, until it has been seen to */
    fun smoke(): FloatArray? { val e = of?.e ?: return null; val b = e.boat ?: return null; if (q0 !== of) { q0 = of; there = 0f }; return if (e.kind.fire && !e.ended && there < 55f) floatArrayOf(b[0], b[1]) else null }
    private var q0: SceneRun.Entry? = null; private var there = 0f
    private val LAMP = floatArrayOf(0.62f, 0.50f, 0.33f)
    /** the handcuffs, between the wrists of whoever wears them */
    private fun cuffs(p: Program, frame: FloatArray) { val e = of?.e ?: return; for (q in e.people) { if (!e.did("arrest:${q.n}")) continue; val w = who[q.n] ?: continue; if (w.out || !w.a.ready || !w.seen || (SceneRun.cuffs[q.n]?.c?.closed ?: 2) == 0) continue; val f = if (w.tied) frame else one; val a = w.a.handL; val b = w.a.handR; var dx = a[0] - b[0]; var dy = a[1] - b[1]; val n = hypot(dx, dy); if (n < 0.02f || n > 0.45f) continue; dx /= n; dy /= n
        val g = cuffsM ?: PoliceKit.cuffs().let { MeshIndex.prepare(it); Mesh(it) }.also { cuffsM = it }; for (i in 0..2) { m[i] = f[i] * dy - f[4 + i] * dx; m[4 + i] = f[i] * dx + f[4 + i] * dy; m[8 + i] = f[8 + i]; m[12 + i] = f[i] * (a[0] + b[0]) / 2f + f[4 + i] * (a[1] + b[1]) / 2f + f[8 + i] * ((a[2] + b[2]) / 2f + 0.075f) + f[12 + i] }; m[3] = 0f; m[7] = 0f; m[11] = 0f; m[15] = 1f; p.mat4("uModel", m); g.draw() } }
    private var cuffsM: Mesh? = null
    /** what lies on the ground, with the generic program */
    fun things(p: Program, frame: FloatArray, seen: (Float, Float, Float) -> Boolean) {
        cuffs(p, frame)
        val e = of?.e ?: return; if (!seen(e.at.x, e.at.y, 9f)) return; p.f("uPaintOn", 0f)
        for (t in e.things) { if (e.how == "done" || t.name == "bag" && e.people.any { it.guilty && e.hand(it) != null }) continue; val g = props.getOrPut(t.name) { val d = model(t.name); MeshIndex.prepare(d); Mesh(d) }; val c = cos(t.a); val s = sin(t.a); m.fill(0f); m[0] = c; m[1] = s; m[4] = -s; m[5] = c; m[10] = 1f; m[12] = t.x; m[13] = t.y; m[14] = t.z; m[15] = 1f; p.mat4("uModel", m); g.draw() }
    }
    private fun model(n: String): FloatArray { val b = MeshBuilder(2000)
        when (n) {
            "bag", "bags" -> for (i in 0 until if (n == "bags") 5 else 1) { val x = (i % 3 - 1) * 0.36f * (if (n == "bags") 1f else 0f); val y = i / 3 * 0.3f; b.color(if (i % 2 == 0) 0.32f else 0.10f, if (i % 2 == 0) 0.12f else 0.10f, 0.08f, 0.35f); b.bar(x, y, 0.12f, 0.15f, 0.06f, 0.12f); b.bar(x - 0.08f, y, 0.29f, 0.008f, 0.008f, 0.06f); b.bar(x + 0.08f, y, 0.29f, 0.008f, 0.008f, 0.06f); b.bar(x, y, 0.35f, 0.088f, 0.008f, 0.008f) }
            "backpack" -> { b.color(0.60f, 0.06f, 0.05f, 0.2f); b.bar(0f, 0f, 0.20f, 0.14f, 0.08f, 0.20f); b.bar(0f, 0.09f, 0.13f, 0.10f, 0.03f, 0.09f); b.color(0.08f, 0.08f, 0.09f); b.bar(-0.07f, -0.09f, 0.22f, 0.02f, 0.012f, 0.16f); b.bar(0.07f, -0.09f, 0.22f, 0.02f, 0.012f, 0.16f) }
            "suitcase" -> { b.color(0.09f, 0.20f, 0.30f, 0.4f); b.bar(0f, 0f, 0.34f, 0.21f, 0.12f, 0.29f); b.color(0.55f, 0.56f, 0.58f, 0.8f); b.bar(-0.09f, 0f, 0.78f, 0.008f, 0.008f, 0.16f); b.bar(0.09f, 0f, 0.78f, 0.008f, 0.008f, 0.16f); b.color(0.05f, 0.05f, 0.05f); b.bar(0f, 0f, 0.95f, 0.11f, 0.016f, 0.016f); for (x in floatArrayOf(-0.17f, 0.17f)) b.bar(x, 0f, 0.025f, 0.02f, 0.10f, 0.025f) }
            "crate" -> { b.color(0.42f, 0.30f, 0.17f); for (i in 0..3) { b.bar(0f, -0.20f, 0.05f + i * 0.09f, 0.30f, 0.010f, 0.035f); b.bar(0f, 0.20f, 0.05f + i * 0.09f, 0.30f, 0.010f, 0.035f); b.bar(-0.30f, 0f, 0.05f + i * 0.09f, 0.010f, 0.20f, 0.035f); b.bar(0.30f, 0f, 0.05f + i * 0.09f, 0.010f, 0.20f, 0.035f) }; b.color(0.20f, 0.19f, 0.17f); b.bar(0f, 0f, 0.27f, 0.285f, 0.185f, 0.03f) }
            "bottle" -> { b.color(0.05f, 0.20f, 0.09f, 0.9f); b.bar(0f, 0f, 0.035f, 0.11f, 0.034f, 0.034f); b.bar(0.15f, 0f, 0.035f, 0.05f, 0.014f, 0.014f); for (i in 0..5) b.bar(0.25f + 0.07f * (i % 3), 0.06f * (i - 2), 0.006f, 0.022f, 0.014f, 0.004f, i * 1.1f) }
            "rope" -> { b.color(0.58f, 0.50f, 0.36f); for (i in 0..15) { val a = i * 0.3927f; b.bar(cos(a) * 0.19f, sin(a) * 0.19f, 0.02f + i % 2 * 0.012f, 0.045f, 0.015f, 0.015f, a + 1.571f) }; for (i in 0..11) { val a = i * 0.5236f; b.bar(cos(a) * 0.13f, sin(a) * 0.13f, 0.05f, 0.040f, 0.015f, 0.015f, a + 1.571f) } }
            "motor" -> { b.color(0.08f, 0.09f, 0.10f, 0.6f); b.bar(0f, 0f, 0.17f, 0.24f, 0.15f, 0.16f); b.color(0.62f, 0.64f, 0.66f, 0.7f); b.bar(0.45f, 0f, 0.13f, 0.24f, 0.05f, 0.05f); b.bar(0.72f, 0f, 0.13f, 0.06f, 0.09f, 0.10f); b.color(0.62f, 0.10f, 0.08f, 0.5f); b.bar(0f, 0f, 0.335f, 0.18f, 0.11f, 0.012f) }
            "crowbar" -> { b.color(0.10f, 0.14f, 0.32f, 0.6f); b.bar(0f, 0f, 0.015f, 0.32f, 0.012f, 0.012f); b.bar(0.33f, 0.03f, 0.015f, 0.012f, 0.045f, 0.012f) }
            "tools" -> { b.color(0.60f, 0.10f, 0.07f, 0.5f); b.bar(0f, 0f, 0.10f, 0.23f, 0.11f, 0.10f); b.color(0.08f, 0.08f, 0.08f); b.bar(0f, 0f, 0.25f, 0.10f, 0.012f, 0.012f); b.bar(-0.09f, 0f, 0.225f, 0.012f, 0.012f, 0.03f); b.bar(0.09f, 0f, 0.225f, 0.012f, 0.012f, 0.03f) }
            "can" -> { b.color(0.66f, 0.08f, 0.05f, 0.4f); b.bar(0f, 0f, 0.17f, 0.12f, 0.08f, 0.17f); b.bar(0f, 0f, 0.37f, 0.07f, 0.014f, 0.014f); b.color(0.08f, 0.08f, 0.08f); b.bar(0.09f, 0f, 0.37f, 0.025f, 0.025f, 0.03f) }
            "cans" -> for (i in 0..3) { b.color(if (i == 0) 0.7f else 0.1f, if (i == 1) 0.6f else 0.12f, if (i == 2) 0.7f else 0.1f, 0.6f); b.bar(i * 0.10f - 0.15f, (i % 2) * 0.07f, 0.095f, 0.032f, 0.032f, 0.095f); b.color(0.85f, 0.85f, 0.85f); b.bar(i * 0.10f - 0.15f, (i % 2) * 0.07f, 0.20f, 0.014f, 0.014f, 0.012f) }
            "ring" -> { for (i in 0..11) { val a = i * 0.5236f; if (i % 3 == 0) b.color(0.9f, 0.9f, 0.88f) else b.color(0.85f, 0.20f, 0.06f); b.bar(cos(a) * 0.29f, sin(a) * 0.29f, 0.05f, 0.080f, 0.05f, 0.05f, a + 1.571f) } }
            "scale" -> { b.color(0.70f, 0.72f, 0.74f, 0.7f); b.bar(0f, 0f, 0.04f, 0.17f, 0.15f, 0.04f); b.bar(0f, 0f, 0.10f, 0.15f, 0.12f, 0.008f); b.color(0.05f, 0.20f, 0.10f, 0.5f); b.bar(0f, 0.152f, 0.045f, 0.07f, 0.004f, 0.02f) }
            "oar" -> { b.color(0.50f, 0.34f, 0.18f, 0.4f); b.bar(0f, 0f, 0.03f, 1.6f, 0.022f, 0.022f); b.bar(1.85f, 0f, 0.03f, 0.42f, 0.07f, 0.012f) }
            "table" -> { b.color(0.36f, 0.25f, 0.15f); b.bar(0f, 0f, 0.74f, 0.42f, 0.28f, 0.015f); for (x in floatArrayOf(-0.36f, 0.36f)) for (y in floatArrayOf(-0.22f, 0.22f)) b.bar(x, y, 0.36f, 0.016f, 0.016f, 0.36f); b.color(0.05f, 0.24f, 0.10f); b.bar(0f, 0f, 0.758f, 0.38f, 0.24f, 0.004f); b.color(0.93f, 0.93f, 0.90f); for (i in -1..1) b.bar(i * 0.14f, 0f, 0.765f, 0.032f, 0.044f, 0.002f) }
            "sacks" -> { for (i in 0..4) { b.color(0.60f + 0.03f * i, 0.58f, 0.52f); b.bar((i % 3 - 1) * 0.42f + (if (i > 2) 0.2f else 0f), 0f, 0.10f + (i / 3) * 0.19f, 0.20f, 0.28f, 0.095f, i * 0.35f) } }
            "speaker" -> { b.color(0.05f, 0.05f, 0.06f, 0.4f); b.bar(0f, 0f, 0.34f, 0.20f, 0.17f, 0.34f); b.color(0.20f, 0.21f, 0.23f, 0.3f); b.bar(0f, 0.172f, 0.24f, 0.14f, 0.006f, 0.14f); b.bar(0f, 0.172f, 0.52f, 0.07f, 0.006f, 0.07f) }
            "towel" -> { b.color(0.10f, 0.45f, 0.62f); b.bar(0f, 0f, 0.012f, 0.42f, 0.75f, 0.010f); b.color(0.9f, 0.9f, 0.86f); b.bar(0f, 0.3f, 0.024f, 0.42f, 0.07f, 0.003f); b.bar(0f, -0.3f, 0.024f, 0.42f, 0.07f, 0.003f) }
            "tape" -> { b.color(0.85f, 0.65f, 0.08f); for (i in -4..4) b.bar(i * 0.34f, 0.05f * sin(i * 2f), 0.012f, 0.16f, 0.035f, 0.004f, 0.2f * sin(i * 3f)) }
            else -> { b.color(0.05f, 0.05f, 0.06f, 0.8f); b.bar(0f, 0f, 0.006f, 0.038f, 0.075f, 0.005f) } }
        return b.floats() }
    private val RUN = 3.5f
}
