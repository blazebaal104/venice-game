// The people of core/StationCrew in the picture: the game's own characters (render/Actor), the officers in the shift's uniform, lit by the lamps and windows
// near them, with what they hold in their hand. Nobody is drawn who can't be seen; on a small phone fewer are there.
package com.blazebaal.venice.render

import android.content.Context
import com.blazebaal.venice.core.*
import kotlin.math.*

class StationPeople(private val ctx: Context) {
    private val bodies = HashMap<StationCrew.Person, Actor>(); private val world = FloatArray(16).also { for (i in 0..3) it[i * 5] = 1f }; private var of: StationCrew? = null
    var month = 12
    /** the light blue is the officers' */
    private fun dress(l: Look) = if (l.top == 5) l.copy(top = 4) else l
    private fun wear(p: StationCrew.Person): String {
        if (p.look.isNotEmpty()) return p.look
        val r = java.util.Random(p.seed); val out = p.role == StationCrew.Role.PUBLIC || p.role == StationCrew.Role.HELD
        val l0 = Casting.look(r, p.woman, p.age, if (!out) Casting.Dress.OFFICE else if (p.age > 66) Casting.Dress.RETIRED else if (r.nextBoolean()) Casting.Dress.CASUAL else Casting.Dress.WORKER, if (out) month else 5, !out)
        val l1 = if (out) (if (l0.shoeGarment == 0) dress(l0).copy(shoeGarment = Wardrobe.shoes.indexOfFirst { it.id == "fab_sneakers_custom" } + 1) else dress(l0)) else if (l0.hair >= 12) l0.copy(hair = 2) else l0; val l = if (l1.hair in 5..6) l1.copy(hair = 4) else l1; if (out) return l.encode()      // (a copper head glows like a signal under the lamps)
        // some in the shirt, some in the jersey over it; the commanders in the shirt
        val u = JobRules.uniforms["polizia"]?.on(l) ?: l; if (!Presets.byId(l.preset).canClothes) return u.encode()
        return u.copy(topPattern = if (p.role != StationCrew.Role.CHIEF && p.n % 2 == 1) ClothStyles.POLICE_KNIT else ClothStyles.POLICE_SHIRT, bottomPattern = ClothStyles.POLICE_SHIRT).encode()
    }
    /** the cat of the house, if it has one; and how the player looks, for the hand that strokes him */ val cat = Mose(ctx); var myLook = ""
    fun update(c: StationCrew, dt: Float) {
        if (of !== c) { release(); of = c }
        // only whoever could be seen from here, or soon will be, has a body; they are read one after the other, the nearest first
        nextT -= dt; val near = c.people.filter { it.here && (hypot(it.act.x - c.px, it.act.y - c.py) < 9f || seen(c, it)) }.sortedBy { hypot(it.act.x - c.px, it.act.y - c.py) }
        last = near
        for (p in c.people) if (!p.here || p !in near && hypot(p.act.x - c.px, p.act.y - c.py) > 16f) bodies.remove(p)?.release()
        for (p in near) { val a = bodies[p] ?: run { if (nextT > 0f) null else { nextT = 0.12f; Actor(ctx).also { it.want(wear(p)); bodies[p] = it } } } ?: continue; a.update(world, p.act, dt) }
    }
    // ---- the other players in here (core/StationMates): each as he looks, in uniform while he is on duty
    private val friends = HashMap<Int, Actor>(); private val worn = HashMap<Int, String>()
    fun mates(l: List<StationMates.Mate>, dt: Float, look: (Int) -> String) {
        for (id in friends.keys.toList()) if (l.none { it.who == id }) friends.remove(id)?.release()
        for (m in l) { val a = friends.getOrPut(m.who) { Actor(ctx) }; val w = look(m.who); if (worn[m.who] != w) { worn[m.who] = w; a.want(w) }; a.update(world, m.act, dt) }
    }
    private var nextT = 0f; private var last: List<StationCrew.Person> = emptyList()
    private fun seen(c: StationCrew, p: StationCrew.Person): Boolean { val me = c.plan.roomAt(c.px, c.py, 0.5f); val it_ = c.plan.roomAt(p.act.x, p.act.y, 0.6f); return me == null || it_ == null || c.plan.sees(me, it_) }
    fun ready(c: StationCrew) = of === c && last.isNotEmpty() && last.all { bodies[it]?.ready == true }
    fun shadows(c: StationCrew): List<FloatArray> = c.people.filter { it.here && bodies[it]?.ready == true }.map { floatArrayOf(it.act.x, it.act.y, if (it.seat != null) 0.44f else 0.36f, c.plan.floor(it.act.x, it.act.y)) } + (cat.at(c.plan)?.takeIf { cat.life != null }?.let { listOf(floatArrayOf(it[0], it[1], 0.27f, it[2] - 0.147f)) } ?: emptyList())
    private val dir = FloatArray(3); private val sun = FloatArray(3); private val amb = FloatArray(3)
    /** the light where somebody is: the lamps and windows by their distance; where most of it comes from, that part as a sun, the rest all round */
    fun probe(pl: StationPlan, f: StationRoomScene.Frame, x: Float, y: Float, z: Float) {
        var tot = 0f; dir.fill(0f); var lr = 0f; var lg = 0f; var lb = 0f; val rm = pl.roomAt(x, y, 0.4f)
        for (l in pl.lamps) { if (rm != null && !rm.has(l[0], l[1], 0.1f)) continue; val dx = l[0] - x; val dy = l[1] - y; val dz = l[2] - z; val d = sqrt(dx * dx + dy * dy + dz * dz); val e = l[4] * f.lamp / (d * d + 0.8f) * 0.075f; tot += e; lr += e; lg += e * 0.94f; lb += e * 0.85f; dir[0] += dx / d * e; dir[1] += dy / d * e; dir[2] += dz / d * e }
        for (w in pl.windows) { val q = w.p; val dx = (q[0] + q[6]) / 2f - x; val dy = (q[1] + q[7]) / 2f - y; val dz = (q[2] + q[8]) / 2f + 0.4f - z; if (rm != null && !rm.has((q[0] + q[6]) / 2f, (q[1] + q[7]) / 2f, 0.6f)) continue; val area = hypot(q[3] - q[0], q[4] - q[1]) * abs(q[8] - q[2]); val d = sqrt(dx * dx + dy * dy + dz * dz); val e = area * 1.5f / (d * d + 2f); val g = e * f.day[1]; tot += g; lr += e * f.day[0]; lg += g; lb += e * f.day[2]; dir[0] += dx / d * g; dir[1] += dy / d * g; dir[2] += dz / d * g }
        val n = sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2]); if (n > 1e-4f) for (i in 0..2) dir[i] /= n else dir[2] = 1f; if (dir[2] < 0.25f) dir[2] = 0.25f
        val one = if (tot > 0f) n / tot else 0f; val k = 0.75f * one; sun[0] = lr * k; sun[1] = lg * k; sun[2] = lb * k; val b = 0.62f * (1f - 0.4f * one); amb[0] = lr * b + 0.02f; amb[1] = lg * b + 0.02f; amb[2] = lb * b + 0.02f
    }
    private val m = FloatArray(16)
    fun draw(c: StationCrew, vp: FloatArray, eye: FloatArray, f: StationRoomScene.Frame, outK: Float, mirror: Boolean, scene: StationRoomScene) {
        val from = c.plan.roomAt(f.eye[0], f.eye[1], 0.3f)
        cat.at(c.plan)?.let { q -> if (cat.life != null && c.plan.sees(from, c.plan.roomAt(q[0], q[1], 0.4f) ?: return@let)) { probe(c.plan, f, q[0], q[1], q[2]); cat.draw(vp, eye, dir, sun, amb, outK, mirror) } }
        for (p in c.people) { val a = bodies[p] ?: continue; if (!p.here || !a.ready || !seen(vp, p.act.x, p.act.y)) continue; val rm = c.plan.roomAt(p.act.x, p.act.y, 0.3f); if (rm != null && !c.plan.sees(from, rm)) continue
            if (mirror && hypot(eye[0] - p.act.x, eye[1] - p.act.y) > 7f) continue
            probe(c.plan, f, p.act.x, p.act.y, 1.3f); a.draw(vp, false, dir, sun, amb, eye, outK)
            held(p, a, m)?.let { scene.prop(it, vp, eye, outK, m, floatArrayOf(amb[0] + sun[0] * 0.5f, amb[1] + sun[1] * 0.5f, amb[2] + sun[2] * 0.5f)) } }
    }
    /** the players, and where their heads land on the screen for the names */
    fun drawMates(l: List<StationMates.Mate>, plan: StationPlan, vp: FloatArray, eye: FloatArray, f: StationRoomScene.Frame, outK: Float, mirror: Boolean) {
        val from = plan.roomAt(f.eye[0], f.eye[1], 0.3f); val h = if (mirror) null else ArrayList<com.blazebaal.venice.jobs.StationVisit.Head>()
        for (m in l) { val a = friends[m.who] ?: continue; if (!a.ready || !seen(vp, m.act.x, m.act.y)) continue; val rm = plan.roomAt(m.act.x, m.act.y, 0.3f); if (rm != null && !plan.sees(from, rm)) continue; if (mirror && hypot(eye[0] - m.act.x, eye[1] - m.act.y) > 7f) continue
            probe(plan, f, m.act.x, m.act.y, 1.3f); a.draw(vp, false, dir, sun, amb, eye, outK)
            if (h != null) { val z = (if (m.act.body == Act.Body.SIT) m.act.z + 0.95f else m.act.z + 2.0f); val w = vp[3] * m.act.x + vp[7] * m.act.y + vp[11] * z + vp[15]; if (w > 0.3f) h.add(com.blazebaal.venice.jobs.StationVisit.Head((vp[0] * m.act.x + vp[4] * m.act.y + vp[8] * z + vp[12]) / w * 0.5f + 0.5f, 0.5f - (vp[1] * m.act.x + vp[5] * m.act.y + vp[9] * z + vp[13]) / w * 0.5f, m.name, m.word)) } }
        if (h != null) com.blazebaal.venice.jobs.StationVisit.heads = h
    }
    /** what is in the right hand, and where it is in the hand that has closed round it; null: nothing (yet) */
    fun held(p: StationCrew.Person, a: Actor, m: FloatArray): String? {
        val g = p.act.right ?: return null; val n = when (p.hold) { StationCrew.Hold.CUP -> "cup"; StationCrew.Hold.PHONE -> "phone"; StationCrew.Hold.PEN -> "pen"; StationCrew.Hold.PAPER -> "paper"; else -> return null }; if (n == "paper" && g !== p.rs || n == "cup" && g !== p.rc || n == "phone" && g !== p.rh || n == "pen" && g !== p.rp) return null
        val h = a.handR; val c = cos(p.act.yaw); val s = sin(p.act.yaw); var z = FloatArray(3); val y = FloatArray(3); var o = 0f
        if (!a.along(1, g, z, y)) return null
        when (n) {
            "cup" -> o = -0.036f; "phone" -> o = -0.015f
            // the pen's tip on the paper, its end over the thumb's root; the sheet's face to whoever reads it
            "pen" -> { z = floatArrayOf(-c * 0.42f + s * 0.38f, -s * 0.42f - c * 0.38f, 0.82f); y[0] = c; y[1] = s; y[2] = 0f }
            else -> { z = floatArrayOf(c * 0.55f, s * 0.55f, 0.835f); y[0] = c * 0.835f; y[1] = s * 0.835f; y[2] = -0.55f }
        }
        // square: z along the thing, y out of the palm
        val d = y[0] * z[0] + y[1] * z[1] + y[2] * z[2]; for (i in 0..2) y[i] -= d * z[i]; val l = 1f / max(1e-4f, sqrt(y[0] * y[0] + y[1] * y[1] + y[2] * y[2])); for (i in 0..2) y[i] *= l
        m.fill(0f); m[0] = y[1] * z[2] - y[2] * z[1]; m[1] = y[2] * z[0] - y[0] * z[2]; m[2] = y[0] * z[1] - y[1] * z[0]; for (i in 0..2) { m[4 + i] = y[i]; m[8 + i] = z[i]; m[12 + i] = h[i] + y[i] * o }; m[15] = 1f; return "prop_$n"
    }
    private fun seen(v: FloatArray, x: Float, y: Float): Boolean { val w = v[3] * x + v[7] * y + v[11] * 1f + v[15]; if (w < -0.8f) return false; val q = v[0] * x + v[4] * y + v[8] * 1f + v[12]; return abs(q) < abs(w) + 1.6f }
    /** the cat's day, and your hand on him */ fun pet(p: StationPlan, y: StationPlan.You, dt: Float) { val s = p.spot("cat") ?: return; if (hypot(s.x - y.x, s.y - y.y) < 14f) cat.update(p, dt, myLook, y.x, y.y, y.yaw, y.eye, y.eye - StationPlan.EYE) }
    fun release() { friends.values.forEach { it.release() }; friends.clear(); worn.clear(); cat.release(); bodies.values.forEach { it.release() }; bodies.clear(); of = null }
    fun lost() { friends.values.forEach { it.dropContext() }; friends.clear(); worn.clear(); cat.lost(); bodies.values.forEach { it.dropContext() }; bodies.clear(); of = null }
}
