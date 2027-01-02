// How somebody in a robbery moves (core/Raid says what he does): one recording for each thing, played from its beginning when it changes,
// the hands led only where they hold something of the boat's or are behind his back. Mixamo's recordings, tools/actor/mocap_fight.py. Pure.
package com.blazebaal.venice.core

import kotlin.math.*

class Fighter(seed: Int) {
    val act = Act(); private val l = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(-1f, 0f, 0f), 0.012f, Grip.Kind.WRAP, slips = false); private val r = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(-1f, 0f, 0f), 0.012f, Grip.Kind.WRAP, slips = false)
    private var was = Raid.Does.GONE; private var yaw = Float.NaN; private var t = (seed and 15) * 0.3f; private val alt = seed and 1; private val up = Surrender(alt)
    /** the gun is in his hand (else let go, or none) */ var armed = false; private set; /** just let go of it */ var drops = false; private set; private var let = false
    private fun clip(n: String, at: Float, legs: Float = 1f, back: Float = 1f) { act.clip = Mocap.clip(n); act.clipT = at; act.clipLegs = legs; act.clipBack = back; act.clipHead = 1f }
    private fun rest() { act.left = null; act.right = null; act.bend = 0f; act.twist = 0f; act.lean = 0f; act.side = 0f; act.lookYaw = 0f; act.lookPitch = 0f; act.stand = null; act.reach = 0.3f; act.stance = 0.34f; act.roof = null; act.clipMirror = false; act.clipLow = 0f; act.clipLean = 0f; act.clipSide = 0f }
    /** a hand behind the back, at the belt */
    private fun behind(g: Grip, sd: Float, z: Float) { val c = cos(act.yaw); val s = sin(act.yaw); val f = -0.17f; val q = sd * 0.055f; g.p[0] = act.x + c * f - s * q; g.p[1] = act.y + s * f + c * q; g.p[2] = z; g.axis[0] = 0f; g.axis[1] = 0f; g.axis[2] = -1f; g.back[0] = -c * 0.3f - s * sd * 0.95f; g.back[1] = -s * 0.3f + c * sd * 0.95f; g.back[2] = 0f }
    /** [does] since [since] s; at (x, y, z) of the boat's frame ([z] the floor; at the wheel the seat); [to] where he faces in it; [wheel] x, y, z, its radius, [turn] how far it is turned; [other] where the one beside him is */
    fun pose(dt: Float, does: Raid.Does, since: Float, x: Float, y: Float, z: Float, to: Float, wheel: FloatArray?, turn: Float, other: Float) {
        t += dt; rest(); val a = act; a.x = x; a.y = y; a.z = z; drops = false
        if (yaw.isNaN() || does == Raid.Does.WHEEL && was != does) yaw = if (does == Raid.Does.WHEEL) 0f else to
        val turning = does == Raid.Does.AIM || does == Raid.Does.COVER || does == Raid.Does.WAIT || does == Raid.Does.HANDS && since < 1.2f; if (turning) yaw = Pilot.wrap(yaw + Pilot.wrap(to - yaw).coerceIn(-3.2f * dt, 3.2f * dt)) else if (does == Raid.Does.WHEEL) yaw = Pilot.wrap(yaw + Pilot.wrap(0f - yaw).coerceIn(-4f * dt, 4f * dt)); a.yaw = yaw; a.body = Act.Body.STAND; if (was != does) { if (does == Raid.Does.HANDS) let = false; was = does }
        when (does) {
            Raid.Does.WHEEL -> { a.body = Act.Body.SIT; a.seat = 0.46f; clip("f_drive", t, 0f, 0.75f); a.clipHead = 0f; a.lookYaw = Pilot.wrap(to).coerceIn(-1.35f, 1.35f) * (if (sin(t * 0.55f) > 0.35f) 1f else 0f); a.bend = 0.06f; armed = false
                if (wheel != null) { val q = turn; for (i in 0..1) { val g = if (i == 0) l else r; val an = (if (i == 0) 2.75f else 0.4f) - q; val w = wheel[3]; g.p[0] = wheel[0] - 0.42f * sin(an) * w; g.p[1] = wheel[1] - cos(an) * w; g.p[2] = wheel[2] + 0.9f * sin(an) * w; g.axis[0] = 0f; g.axis[1] = sin(an); g.axis[2] = cos(an); val n = max(1e-3f, hypot(g.axis[1], g.axis[2])); g.axis[1] /= n; g.axis[2] /= n; g.back[0] = -0.5f; g.back[1] = 0f; g.back[2] = 0.866f }; a.left = l; a.right = r } }
            Raid.Does.WAIT, Raid.Does.COVER -> { armed = true; clip("f_cover", t); a.clipHead = 0.4f; a.lookPitch = -0.05f }
            Raid.Does.AIM -> { armed = true; clip("f_pkneel", t) }
            Raid.Does.RELOAD -> { armed = true; clip("f_rkload", min(6.8f, since * 1.55f)) }
            Raid.Does.HURT -> { armed = false; clip(if (wound == 1) "f_hit2" else if (wound == 0) "f_hit" else if (alt == 0) "f_hit2" else "f_hit", since); flinch(since, z) }
            Raid.Does.THROW -> { armed = false; clip("f_throw", since) }
            Raid.Does.HANDS -> { up.give(a, dt, since, yaw, other); armed = up.dropped <= 0f; if (up.dropped > 0f && !let) { let = true; drops = true } }
            Raid.Does.CUFFED -> { armed = false; val k = Mocap.clip("f_kneel"); clip("f_kneel", if (k == null) 0f else k.seconds); behind(l, 1f, z + 0.42f); behind(r, -1f, z + 0.42f); a.left = l; a.right = r; a.lookPitch = 0.3f; a.clipHead = 0.6f }
            Raid.Does.DOWN -> { armed = false; val k = Mocap.clip("f_dieback"); clip("f_dieback", if (k == null) 0f else min(since, k.seconds)) }
            Raid.Does.GONE, /* these two follow core/Arrest and core/Hop */ Raid.Does.TAKEN, Raid.Does.HOP -> { armed = false }
        }
    }
    /** where he was hit (Raid.Man.wound) and from which side: what he does about it */ var wound = 0; var from = 1f; private val hurtL = Grip(FloatArray(3), floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 0f), 0.05f, Grip.Kind.FLAT, slips = false)
    /** on top of the recording: the head thrown round, the shoulder driven back, the leg that gives way; and then a hand to the place */
    fun flinch(since: Float, floor: Float) {
        val a = act; val k = (since / 0.09f).coerceIn(0f, 1f) * exp(-max(0f, since - 0.09f) * 3.6f); val stay = ((since - 0.30f) / 0.35f).coerceIn(0f, 1f) * (1f - ((since - 1.35f) / 0.35f).coerceIn(0f, 1f)); val c = cos(a.yaw); val s = sin(a.yaw)
        when (wound) { 1 -> { a.clipHead = 1f - 0.6f * k; a.lookYaw = -from * 0.9f * k; a.lookPitch = -0.5f * k; a.clipSide = -from * 0.16f * k; a.clipLean = -0.14f * k }
            2, 3 -> { val e = if (wound == 2) 1f else -1f; a.twist = e * 0.55f * k; a.clipSide = -from * 0.10f * k; grasp(a, c, s, -e, 0.06f, e * 0.23f, floor + 1.18f, stay) }
            4 -> { a.clipLow = 0.20f * k + 0.09f * stay; a.clipLean = 0.22f * k + 0.12f * stay; a.clipSide = from * 0.12f * k; grasp(a, c, s, 1f, 0.17f, from * 0.11f, floor + 0.66f, stay) }
            else -> { a.clipLean = 0.20f * k + 0.10f * stay; a.twist = from * 0.22f * k; grasp(a, c, s, 1f, 0.13f, 0.02f, floor + 1.10f, stay) } }
    }
    private fun grasp(a: Act, c: Float, s: Float, hand: Float, ahead: Float, side: Float, z: Float, k: Float) { if (k < 0.05f) return; val g = hurtL; g.p[0] = a.x + c * ahead - s * side; g.p[1] = a.y + s * ahead + c * side; g.p[2] = z; g.axis[0] = -s * -hand * 0.8f; g.axis[1] = c * -hand * 0.8f; g.axis[2] = 0.6f; g.back[0] = c; g.back[1] = s; g.back[2] = 0f; a.reach = 0.22f; if (hand > 0f) a.left = g else a.right = g }
    /** sitting at the stern of the launch, the hands behind the back, on the way to the station */
    fun taken(dt: Float, x: Float, y: Float, seat: Float, floor: Float) { t += dt; rest(); val a = act; a.x = x; a.y = y; a.z = seat; a.seat = seat - floor; a.yaw = 0f; a.body = Act.Body.SIT; yaw = 0f; was = Raid.Does.CUFFED; clip("f_sit", t, 0f, 0.7f); a.clipHead = 0.5f; a.bend = 0.18f; a.lookPitch = 0.32f; behind(l, 1f, seat + 0.13f); behind(r, -1f, seat + 0.13f); a.left = l; a.right = r; armed = false }
    /** an officer of a patrol: at its wheel, or astern on one knee with the gun up while they shoot, else on his feet */
    fun officer(dt: Float, helm: Boolean, x: Float, y: Float, z: Float, floor: Float, to: Float, aims: Boolean, turn: Float) {
        t += dt; rest(); val a = act; a.x = x; a.y = y; if (yaw.isNaN()) yaw = 0f
        if (helm) { a.z = z; pose(0f, Raid.Does.WHEEL, 1f, x, y, z, to, WHEEL, turn, 0f); return }
        a.z = floor; a.body = Act.Body.STAND; yaw = Pilot.wrap(yaw + Pilot.wrap(to - yaw).coerceIn(-2.4f * dt, 2.4f * dt)); a.yaw = yaw; armed = true; clip(if (aims) "f_pkneel" else "f_pstand", t); was = Raid.Does.COVER
    }
    private var low = false; private var lowT = 9f; /** how far he stands like somebody with a gun, 0..1 */ private var ready = 1f; /** he has stood with empty hands: his feet stay as they were then, only the arms go up */ private var loose = false
    /** an officer who is carried, astern: on his feet, down on a knee to shoot or under a bridge, lying when he is hit. [to]: where he looks */
    fun deck(dt: Float, x: Float, y: Float, floor: Float, to: Float, kneels: Boolean, down: Boolean, /** leaning out past the cabin to look ahead: to the left (+), rad */ out: Float = 0f, /** something in his hands; without, they hang */ holds: Boolean = true) {
        t += dt; lowT += dt; rest(); val a = act; a.x = x; a.y = y; a.z = floor; a.body = Act.Body.STAND; if (yaw.isNaN()) yaw = to; if (kneels != low) { low = kneels; lowT = 0f }
        val off = Pilot.wrap(to - yaw); val past = off - off.coerceIn(-0.12f, 0.12f) /* he follows all the time, a little behind: waiting for it and then catching up in one picture made the elbows jump */; yaw = Pilot.wrap(yaw + (past * min(1f, dt * 14f)).coerceIn(-4.5f * dt, 4.5f * dt)); a.yaw = yaw; armed = !down
        if (down) { if (was != Raid.Does.DOWN) { was = Raid.Does.DOWN; lowT = 0f }; val k = Mocap.clip("f_dieback"); clip("f_dieback", if (k == null) 0f else min(lowT, k.seconds)); return }; was = Raid.Does.COVER
        val d = Mocap.clip("f_pdown"); val u = Mocap.clip("f_pup"); if (low) { if (d != null && lowT < d.seconds) clip("f_pdown", lowT) else clip("f_pkneel", t) } else if (u != null && lowT < u.seconds) clip("f_pup", lowT) else { ready = (ready + (if (holds) dt else -dt) / 0.35f).coerceIn(0f, 1f); val k = ready * ready * (3f - 2f * ready); if (!holds) loose = true; if (k > 0f) { clip("f_pstand", t, if (loose) 0f else 1f, k); act.clipHead = k } else { act.clip = null; act.clipLegs = 0f; act.clipBack = 0f; act.clipHead = 0f }; if (loose) { act.stand = Mocap.clip("idle"); act.standT = t } }
        armed = armed && holds
        // the lean is the boat's sideways, whichever way he faces
        a.clipSide = out * cos(yaw); a.clipLean = out * sin(yaw)
    }
    /** on his feet about the deck, going where he likes: the feet step by themselves, the arms hang or hold a gun ([holds]). [yaw]: how he stands, [look]: where he looks */
    fun roam(dt: Float, x: Float, y: Float, floor: Float, yaw0: Float, look: Float, pitch: Float, holds: Boolean) {
        t += dt; rest(); val yaw = faces(yaw0, look, ready); val a = act; a.x = x; a.y = y; a.z = floor; a.body = Act.Body.STAND; a.yaw = yaw; this.yaw = yaw; was = Raid.Does.COVER; low = false; lowT = 9f; loose = true; a.stance = 0.30f; a.stand = Mocap.clip("idle"); a.standT = t
        ready = (ready + (if (holds) dt else -dt) / 0.35f).coerceIn(0f, 1f); val k = ready * ready * (3f - 2f * ready); if (k > 0f) { clip("f_pstand", t, 0f, k); a.clipHead = k } else { a.clip = null; a.clipLegs = 0f; a.clipBack = 0f; a.clipHead = 0f }
        a.lookYaw = Pilot.wrap(look - yaw).coerceIn(-1.3f, 1.3f) * (1f - k); a.lookPitch = pitch.coerceIn(-0.6f, 0.7f) * (1f - 0.6f * k); a.twist = a.lookYaw * 0.25f; a.roof = Aboard::roof; a.bend = Aboard.stoop(x, y); if (a.bend > 0f && k < 1f) a.lookPitch -= 0.5f * a.bend * (1f - k); armed = holds
    }
    /** which way his chest is when he stands [yaw] and looks [look]: with a gun up ([k] 0..1) never more than a little off where he aims. The arms used to be sent after the gun while the body
     *  still stood the way he had walked, and ended up round the back of his head */
    fun faces(yaw: Float, look: Float, k: Float): Float { val o = Pilot.wrap(look - yaw); return Pilot.wrap(yaw + (o - o.coerceIn(-SQUARE, SQUARE)) * k.coerceIn(0f, 1f)) }
    /** how a rifle is held on foot: the left shoulder forward (or the hand doesn't get to the front of it), the eyes ahead */
    fun blade() { act.yaw -= BLADE; act.lookYaw += BLADE }
    /** seated beside the wheel */
    fun sits(dt: Float, x: Float, y: Float, seat: Float, floor: Float, to: Float, pitch: Float = 0f) { t += dt; rest(); val a = act; a.x = x; a.y = y; a.z = seat; a.seat = seat - floor; a.yaw = 0f; a.body = Act.Body.SIT; clip("f_sit", t, 0f, 0.8f); a.clipHead = 0f; a.lookYaw = Pilot.wrap(to).coerceIn(-1.4f, 1.4f); a.twist = a.lookYaw * 0.3f; a.lookPitch = pitch.coerceIn(-0.6f, 0.7f); armed = false; yaw = 0f; ready = 0f; loose = true }
    companion object { const val BLADE = 0.30f; const val SQUARE = 0.22f; /** so far round the shoulders go on a seat; past it he turns on the seat */ const val SEATED = 0.55f; /** and to the right, where the gun is: the arm folds and the wrist gives up first */ const val SEATED_R = 0.45f; /** the hip hold: how far the rifle is before the eye */ const val HIP_X = 0.20f; /** the other hand under it: which way the knuckles run and the back faces (ahead, left, up) */ val FORE_AXIS = floatArrayOf(0.267f, 0.964f, 0f); val FORE_BACK = floatArrayOf(-0.25f, 0.07f, -0.94f); /** as far as he leans out */ const val LEAN = 0.40f; private val WHEEL = floatArrayOf(1.07f, -0.42f, 1.16f, 0.19f) }
}
