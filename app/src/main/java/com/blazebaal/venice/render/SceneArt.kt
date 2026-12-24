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
    private class Who(val a: Actor) { val act = Act(); var clip = ""; var t = 0f; var len = 9f; var k = 0f; val l = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.03f, Grip.Kind.WRAP, slips = false); val r = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f), 0.03f, Grip.Kind.WRAP, slips = false); var x = 0f; var y = 0f; var yaw = 0f; var out = false }
    private var of: SceneRun.Entry? = null; private val who = HashMap<Int, Who>(); private val one = FloatArray(16).also { for (i in 0..3) it[i * 5] = 1f }; private val m = FloatArray(16); private val props = HashMap<String, Mesh>(); private var nextT = 0f; private var clock = 0f; private var offT = 0f
    val on get() = of != null
    private fun drop(gl: Boolean) { for (w in who.values) if (gl) w.a.release() else w.a.dropContext(); who.clear(); of = null; SceneRun.heads = emptyList() }
    fun release() { drop(true); props.values.forEach { it.release() }; props.clear() }
    fun lost() { drop(false); props.clear() }

    fun update(dt: Float, camX: Float, camY: Float, month: Int) {
        val near = SceneRun.all.filter { hypot(it.e.at.x - camX, it.e.at.y - camY) < 150f }.minByOrNull { hypot(it.e.at.x - camX, it.e.at.y - camY) }
        val was = of; if (near !== was) { offT += dt; if (was == null || near == null && offT > 4f || near != null && offT > 1.2f || SceneRun.all.none { it === was }) { drop(true); of = near; offT = 0f } } else offT = 0f; if (of == null) return; if (of!!.e.arrived) there += dt; val q = of!!;  val e = q.e; clock += dt; nextT -= dt; val most = if (Settings.simple) 4 else 6
        for (p in e.people.take(most)) {
            val w = who[p.n] ?: run { if (nextT > 0f) null else { nextT = 0.15f; Who(Actor(ctx)).also { n -> val r = java.util.Random(p.seed); val d = if (p.anziano) Casting.Dress.RETIRED else if (e.kind == SceneKind.TOURIST && p.role == SceneEvent.Role.VICTIM) Casting.Dress.TOURIST else if (p.ragazzo) Casting.Dress.STUDENT else if (r.nextBoolean()) Casting.Dress.CASUAL else Casting.Dress.WORKER
                n.a.want(Casting.look(r, p.woman, p.age, d, month, Settings.simple).encode()); n.x = p.x; n.y = p.y; n.yaw = p.yaw; who[p.n] = n } } } ?: continue
            pose(q, p, w, dt); if (!w.out) w.a.update(one, w.act, dt) }
    }
    private fun pose(q: SceneRun.Entry, p: SceneEvent.Person, w: Who, dt: Float) {
        val e = q.e; val a = w.act; val mood = e.mood(p); val talk = SceneRun.line?.let { it.n == p.n } == true && SceneRun.mine === q; val ran = q.ran[p.n]
        if (ran != null) { // away along the quay for as long as there is ground under their feet
            val s = if ((p.x - e.at.x) * -e.at.ny + (p.y - e.at.y) * e.at.nx >= 0f) 1f else -1f; w.yaw = atan2(e.at.nx * s, -e.at.ny * s); val nx = w.x + cos(w.yaw) * RUN * dt; val ny = w.y + sin(w.yaw) * RUN * dt; if (ran > 6f || Ground.at(nx, ny, Float.NaN).isNaN()) w.out = true else { w.x = nx; w.y = ny }
            play(w, "s_run", dt, true, true); a.x = w.x; a.y = w.y; a.z = Ground.at(w.x, w.y, p.z); a.yaw = w.yaw; return }
        if (e.did("left:${p.n}")) { // home, over the quay
            val yaw = atan2(-e.at.ny, -e.at.nx); val d = hypot(w.x - p.x, w.y - p.y); val nx = w.x + cos(yaw) * 1.2f * dt; val ny = w.y + sin(yaw) * 1.2f * dt; w.k = max(0f, w.k - dt * 2f); w.yaw = turn(w.yaw, yaw, dt * 3.5f); if (d > 3.2f || Ground.at(nx, ny, Float.NaN).isNaN()) { w.out = true; return }; w.x = nx; w.y = ny
            a.x = w.x; a.y = w.y; a.z = Ground.at(w.x, w.y, p.z); a.yaw = w.yaw; a.clip = null; a.clipLegs = 0f; a.clipBack = 0f; a.left = null; a.right = null; return }
        val down = mood == SceneEvent.Mood.DOWN; val aim = if (SceneRun.open && SceneRun.mine === q && (SceneRun.pick == p.n || talk)) atan2(e.at.ny, e.at.nx) else p.yaw; w.yaw = turn(w.yaw, aim, dt * 2.2f)
        a.x = w.x; a.y = w.y; a.z = p.z; a.yaw = w.yaw; a.lookYaw = 0f; a.lookPitch = 0f; a.bend = 0f; a.left = null; a.right = null
        val clip = when { down -> "s_down"; talk && mood != SceneEvent.Mood.HELD -> if (mood == SceneEvent.Mood.ANGRY) "argue" else "ask"; else -> when (mood) { SceneEvent.Mood.ANGRY -> TURN[(p.n + (clock / 7f).toInt()) % 3]; SceneEvent.Mood.AFRAID -> "s_fear"; SceneEvent.Mood.SAD, SceneEvent.Mood.HELD -> "s_sad"; SceneEvent.Mood.NERVOUS -> if ((clock / 6f).toInt() % 2 == 0) "bored" else "s_over"; SceneEvent.Mood.HURT -> "s_hurt"; SceneEvent.Mood.DRUNK -> "s_drunk"; SceneEvent.Mood.PHONE -> "s_phone"; SceneEvent.Mood.THANKFUL -> if ((clock / 8f).toInt() % 2 == 0) "thanks" else "idle"; SceneEvent.Mood.LOOKING -> if ((p.n + (clock / 9f).toInt()) % 2 == 0) "s_look" else "nod"; else -> "idle" } }
        play(w, clip, dt, down || clip == "s_sad" || clip == "s_drunk", false); if (mood == SceneEvent.Mood.HELD) { Custody.behind(a, w.l, w.r, true, null); a.reach = 0.7f }
    }
    private val TURN = listOf("angry", "argue2", "argue")
    private fun turn(a: Float, b: Float, k: Float): Float { var d = b - a; while (d > PI) d -= 2f * PI.toFloat(); while (d < -PI) d += 2f * PI.toFloat(); return a + d.coerceIn(-k, k) }
    /** a recording over the pose; [legs]: with its own legs, else the feet stay where they are */
    private fun play(w: Who, n: String, dt: Float, legs: Boolean, now: Boolean) {
        val a = w.act; val c = Mocap.clip(n) ?: Mocap.clip("idle"); if (c == null) { a.clip = null; return }
        if (w.clip != n) { if (now || w.k <= 0.02f) { w.clip = n; w.t = 0f } else { w.k = max(0f, w.k - dt / 0.35f); w.t += dt } } else { w.t += dt; w.k = min(1f, w.k + dt / 0.5f); if (!c.loop && w.t > c.seconds) { w.t = 0f; w.k = 0.02f } }
        val g = Mocap.clip(w.clip) ?: c; val k = w.k * w.k * (3f - 2f * w.k); a.clip = g; a.clipT = w.t; a.clipBack = if (now) 1f else k; a.clipLegs = if (now) 1f else if (legs || w.clip == "s_down" || w.clip == "s_sad" || w.clip == "s_drunk") k else 0f; a.clipHead = 0.6f; a.stand = Mocap.clip("idle"); a.standT = clock + w.x
    }

    private val dir = FloatArray(3); private val sun = FloatArray(3); private val sky = FloatArray(3)
    fun draw(vp: FloatArray, sunDir0: FloatArray, sun0: FloatArray, sky0: FloatArray, cam: FloatArray, night: Float, k0: Float, seen: (Float, Float, Float) -> Boolean) {
        val q = of ?: return; val e = q.e; val n = night.coerceIn(0f, 1f); dir[0] = sunDir0[0] * (1f - n) + e.at.nx * 0.5f * n; dir[1] = sunDir0[1] * (1f - n) + e.at.ny * 0.5f * n; dir[2] = sunDir0[2] * (1f - n) + 0.8f * n; val l = sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2]).coerceAtLeast(1e-4f)
        // by night the lamps of the quay, and your boat's own when you stand before them
        val lamp = if (SceneRun.open && SceneRun.mine === q) 1.25f else 0.8f; for (i in 0..2) { dir[i] /= l; sun[i] = sun0[i] * (1f - 0.7f * n) + LAMP[i] * lamp * n * k0; sky[i] = sky0[i] + LAMP[i] * 0.24f * n * k0 }
        val h = ArrayList<FloatArray>(); val mine = SceneRun.mine === q
        for (p in e.people) { val w = who[p.n] ?: continue; if (w.out || !w.a.ready || !seen(w.x, w.y, 2f)) continue; w.a.draw(vp, false, dir, sun, sky, cam, 1f)
            if (mine) { val z = w.act.z + (if (e.mood(p) == SceneEvent.Mood.DOWN) 0.7f else 1.98f); val cw = vp[3] * w.x + vp[7] * w.y + vp[11] * z + vp[15]; if (cw > 0.5f) h.add(floatArrayOf((vp[0] * w.x + vp[4] * w.y + vp[8] * z + vp[12]) / cw * 0.5f + 0.5f, 0.5f - (vp[1] * w.x + vp[5] * w.y + vp[9] * z + vp[13]) / cw * 0.5f, p.n.toFloat())) } }
        if (mine) SceneRun.heads = h
    }
    /** where it smokes: the boat that burns, until it has been seen to */
    fun smoke(): FloatArray? { val e = of?.e ?: return null; val b = e.boat ?: return null; if (q0 !== of) { q0 = of; there = 0f }; return if (e.kind.fire && !e.ended && there < 55f) floatArrayOf(b[0], b[1]) else null }
    private var q0: SceneRun.Entry? = null; private var there = 0f
    private val LAMP = floatArrayOf(0.62f, 0.50f, 0.33f)
    /** what lies on the ground, with the generic program */
    fun things(p: Program, seen: (Float, Float, Float) -> Boolean) {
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
