// Fishing as it is seen: for every moment of core/Fishing where your body, both hands, the rod and its reel, the bait,
// the net and the fish are, and where the camera looks from - in the boat's own frame (metres, x to the bow, y to port,
// z up). One pure function of the session, so the body (render/Actor), the props (render/FishingGear) and the camera can
// never disagree, and the tests can watch the whole of it for jumps. Everything held is placed here, the hands go to it:
// the scene is right even while no body is loaded.
package com.blazebaal.venice.core

import kotlin.math.*

class FishStage(var deck: FishDeck = FishDeck.of("starter")) {
    companion object {
        const val PREPARE_S = 11.4f; const val REBAIT_S = 3.4f; const val WHIP_S = 0.30f; const val PICK_S = 1.5f; const val LAND_S = 6.8f; const val STOW_S = 2.8f; const val PACK_S = 5.8f
        private fun sm(u: Float): Float { val x = u.coerceIn(0f, 1f); return x * x * (3f - 2f * x) }
        private fun ramp(t: Float, a: Float, b: Float) = sm((t - a) / (b - a))
        /** there and back: up over a..b, down over c..d */
        private fun bump(t: Float, a: Float, b: Float, c: Float, d: Float) = ramp(t, a, b) * (1f - ramp(t, c, d))
        private fun lerp(a: Float, b: Float, k: Float) = a + (b - a) * k
        private const val PI2 = 1.5707964f
        /** the rod's seat above the floor when held, the reel's axis under it, and the handle's knob from that axis */
        private const val HOLD = 1.06f; const val REEL_Z = -0.076f; const val CRANK_X = -0.020f; const val CRANK_R = 0.060f; const val CRANK_Y = 0.068f
        private const val STANCE_E = 0.62f
    }
    /** the seat you get up from (x, y, z) */
    val seat = floatArrayOf(-1.1f, 0f, 0.5f)
    val act = Act()
    /** the rod: its reel seat, the way it points, the way its reel hangs from (all unit but the first) */
    val rodP = FloatArray(3); val rodD = floatArrayOf(1f, 0f, 0f); val rodU = floatArrayOf(0f, 0f, 1f)
    /** the reel: the handle's turn, the rotor's turn (rad), the bail 0 shut .. 1 open, the spool's stroke (m) */
    var crank = 0f; private set; var rotor = 0f; private set; var bail = 0f; private set; var spool = 0f; private set
    /** the bait's lid 0..1, the ice box's lid 0..1 */
    var baitLid = 1f; private set; var iceLid = 0f; private set
    /** the hook when it isn't out on the water, whether bait is on it; the bait between the fingers */
    val hook = FloatArray(3); var baited = false; private set; val pinch = FloatArray(3); var pinched = false; private set
    /** the landing net: its grip, the way its hoop points (unit), the roll about that (rad); at rest it lies in the boat */
    val netP = FloatArray(3); val netD = floatArrayOf(1f, 0f, 0f); var netRoll = 0f; private set; var netHeld = false; private set
    /** the fish out of the water: its middle, head's direction (unit), roll, how much its tail beats */
    var fishShown = false; private set; val fishP = FloatArray(3); val fishD = floatArrayOf(1f, 0f, 0f); var fishRoll = 0f; private set
    /** at the market: the visit, while it lasts; the crate with the catch, on the ice box and then in your hands (x, y, z, turn) */
    var visit: MarketVisit? = null; val crate = FloatArray(4)
    /** the net or a trap being worked at; the trap: its middle, how far it is tipped; the rope or the net: from the water over the rail to both hands and the deck (5 points) */
    var haul: SetGear? = null; var trapShown = false; private set; val trapP = FloatArray(3); var trapTip = 0f; private set; /** which way it lies, with the gunwale */ var trapYaw = 0f; private set; val rope = Array(5) { FloatArray(3) }; var roped = false; private set
    var fishWag = 0f; private set
    /** the camera: eye, what it looks at, field of view (deg), how fast it follows (1/s) */
    val eye = FloatArray(3); val look = FloatArray(3); var fov = 50f; private set; var follow = 2.2f; private set
    /** goes up at a cut: the camera is there at once instead of flying through the body */
    var cut = 0; private set
    private var shotNow = 0
    /** the body is up from the wheel */
    var up = false; private set
    private fun grip(r: Float, k: Grip.Kind = Grip.Kind.WRAP) = Grip(FloatArray(3), FloatArray(3), FloatArray(3), r, k)
    private val sh = grip(0.0126f); private val lh = grip(0.0126f); private val pin = grip(0.004f, Grip.Kind.PINCH); private val knob = grip(0.011f, Grip.Kind.PINCH)
    private val net = grip(0.013f); private val palm = grip(0.035f); private val palm2 = grip(0.035f)
    private val palm3 = Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0.014f, Grip.Kind.HOOK); private val palm4 = Grip(FloatArray(3), FloatArray(3), FloatArray(3), 0.014f, Grip.Kind.HOOK)
    // the body's own axes for this frame
    private var fx = 0f; private var fy = 1f; private var bx = 0f; private var by = 0f; private var fl = 0f
    // the rod as asked for this frame
    private var elev = 0.6f; private var side = 0f; private var fwd = 0.34f; private var left = -0.10f; private var high = HOLD
    // where everything was when the phase began: each phase starts from there
    private var lastPhase = Fishing.Phase.FREE; private var e0 = 0f; private var s0 = 0f; private var y0 = 0f; private var bend0 = 0f; private var tw0 = 0f; private var ln0 = 0f
    private var f0 = 0f; private var l0 = 0f; private var h0 = 0f
    private var clock = 0f
    private val rest = FloatArray(3); private val restD = FloatArray(3); private val q = FloatArray(3)

    private fun body(x: Float, y: Float, z: Float, yaw: Float) { act.x = x; act.y = y; act.z = z; act.yaw = yaw; bx = x; by = y; fl = z; fx = cos(yaw); fy = sin(yaw) }
    /** on the seat at the wheel */
    private fun sit() { body(seat[0], seat[1], deck.path[2], 0f); act.z = max(seat[2], deck.path[2] + 0.25f); act.seat = act.z - deck.path[2]; act.body = Act.Body.SIT }
    private fun standAt(yaw: Float) = body(deck.sx, deck.sy, deck.floor, yaw)
    private fun put(o: FloatArray, f: Float, l: Float, u: Float) { o[0] = bx + fx * f - fy * l; o[1] = by + fy * f + fx * l; o[2] = fl + u }
    private fun unit(v: FloatArray) { val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).coerceAtLeast(1e-5f); v[0] /= l; v[1] /= l; v[2] /= l }
    private fun set(g: Grip, p: FloatArray, axis: FloatArray, bX: Float, bY: Float, bZ: Float) { for (i in 0..2) { g.p[i] = p[i]; g.axis[i] = axis[i] }; g.back[0] = bX; g.back[1] = bY; g.back[2] = bZ; unit(g.back) }
    private fun hypot2(a: Float, b: Float) = sqrt(a * a + b * b)
    private fun wrap(a: Float): Float { var x = a; while (x > PI) x -= 2 * PI.toFloat(); while (x < -PI) x += 2 * PI.toFloat(); return x }
    private fun lerpA(a: Float, b: Float, k: Float) = a + wrap(b - a) * k
    /** a step towards something out of arm's reach, [k] 0..1 of it, then stand facing [yaw] */
    private fun stepTo(x: Float, y: Float, k: Float, yaw: Float) {
        val dx = x - deck.sx; val dy = y - deck.sy; val d = hypot2(dx, dy); val s = (d - 0.54f).coerceIn(0f, 0.70f) * k / max(0.1f, d)
        body(deck.sx + dx * s, deck.sy + dy * s, deck.floor, yaw); act.stance = 0.34f - 0.12f * k   // the knees together among the gear
    }
    private fun facing(x: Float, y: Float) = atan2(y - deck.sy, x - deck.sx)
    /** how far to bend for something [h] m over the floor */
    private fun reachDown(h: Float) = ((0.95f - h) / 0.95f).coerceIn(0.15f, 0.92f)

    /** the rod held in front of the body: elev up from level, side turned to the left (rad); its reel hangs below it */
    private fun hold() {
        put(rodP, fwd, left, high)
        val c = cos(elev); val cs = cos(side); val sn = sin(side)
        rodD[0] = (fx * cs - fy * sn) * c; rodD[1] = (fy * cs + fx * sn) * c; rodD[2] = sin(elev)
        // up = rod x (the body's left): it stays whole when the rod passes the vertical on its way back
        val sx = -fy * cs - fx * sn; val sy = fx * cs - fy * sn
        rodU[0] = -rodD[2] * sy; rodU[1] = rodD[2] * sx; rodU[2] = rodD[0] * sy - rodD[1] * sx; unit(rodU)
    }
    /** between the rod lying in the boat (0) and in hand (1) */
    private fun fromRest(k: Float) {
        hold()
        for (i in 0..2) { rodP[i] = lerp(rest[i], rodP[i], k); rodD[i] = lerp(restD[i], rodD[i], k); rodU[i] = lerp(if (i == 2) 1f else 0f, rodU[i], k) }
        rodP[2] += 0.12f * sin(PI.toFloat() * k)
        square()
    }
    private fun square() { unit(rodD); val d = rodU[0] * rodD[0] + rodU[1] * rodD[1] + rodU[2] * rodD[2]; for (i in 0..2) rodU[i] -= rodD[i] * d; unit(rodU) }
    private fun stowed() { for (i in 0..2) { rodP[i] = rest[i]; rodD[i] = restD[i]; rodU[i] = if (i == 2) 1f else 0f }; square() }
    private fun ease(e: Float, s: Float, f: Float, l: Float, h: Float, k: Float) { elev = lerp(e0, e, k); side = lerp(s0, s, k); fwd = lerp(f0, f, k); left = lerp(l0, l, k); high = lerp(h0, h, k) }

    /** the right hand round the reel seat, its back outwards; the left on the grip's end, or before the reel */
    private fun rightOnRod() { set(sh, rodP, rodD, rodU[0] * 0.5f + fy, rodU[1] * 0.5f - fx, rodU[2] * 0.5f); act.right = sh }
    private fun leftOnButt() { for (i in 0..2) q[i] = rodP[i] - rodD[i] * 0.30f; set(lh, q, rodD, rodU[0] - fy, rodU[1] + fx, rodU[2]); act.left = lh }
    /** to lift it from where it lies: the left hand on whichever side of the reel is to your left */
    private fun leftNear() { if (rodD[1] * fx - rodD[0] * fy < 0f) leftOnButt() else leftOnFore() }
    private fun leftOnFore() { for (i in 0..2) q[i] = rodP[i] + rodD[i] * 0.13f; set(lh, q, rodD, -rodU[0] - fy, -rodU[1] + fx, -rodU[2]); act.left = lh }
    /** the left hand on the handle's knob, going round with it */
    private fun leftOnKnob() {
        // to the rod's left: up x along
        val lx = rodU[1] * rodD[2] - rodU[2] * rodD[1]; val ly = rodU[2] * rodD[0] - rodU[0] * rodD[2]; val lz = rodU[0] * rodD[1] - rodU[1] * rodD[0]
        val a = CRANK_X - CRANK_R * sin(crank); val u = REEL_Z - CRANK_R * cos(crank)
        knob.p[0] = rodP[0] + rodD[0] * a + rodU[0] * u + lx * CRANK_Y; knob.p[1] = rodP[1] + rodD[1] * a + rodU[1] * u + ly * CRANK_Y; knob.p[2] = rodP[2] + rodD[2] * a + rodU[2] * u + lz * CRANK_Y
        knob.axis[0] = lx; knob.axis[1] = ly; knob.axis[2] = lz
        knob.back[0] = rodU[0] * 0.6f - fx * 0.2f + lx * 0.6f; knob.back[1] = rodU[1] * 0.6f - fy * 0.2f + ly * 0.6f; knob.back[2] = rodU[2] * 0.6f + lz * 0.6f; unit(knob.back)
        act.left = knob
    }
    /** which shot this is: from one to another the film cuts */
    private fun scene(n: Int) { if (n != shotNow) { shotNow = n; cut++ } }
    private fun turn(rad: Float) { val w = 2 * PI.toFloat(); crank = (crank + rad) % w; rotor = (rotor + rad * 5f) % w; spool = 0.006f * sin(crank * 0.5f) }

    private fun shot(ex: Float, ey: Float, ez: Float, tx: Float, ty: Float, tz: Float, f: Float, k: Float) { eye[0] = ex; eye[1] = ey; eye[2] = ez; look[0] = tx; look[1] = ty; look[2] = tz; fov = f; follow = k }
    /** from a place before the body ([d] ahead, [l] to its left, [u] up) */
    private fun shotAt(d: Float, l: Float, u: Float, tx: Float, ty: Float, tz: Float, f: Float, k: Float) { scene(2); put(q, d, l, u); shot(q[0], q[1], max(q[2], 0.7f), tx, ty, tz, f, k) }
    /** you from the water, the fish before you; [low] 1: wider and lower, while the rod is laid down with the fish in the net */
    private fun portrait(k: Float, low: Float = 0f) { put(q, 0.15f + 0.25f * low, 0f, 1.30f - 0.28f * low); val a = q[0]; val b = q[1]; val c = q[2]; shotAt(1.75f + 0.45f * low, 0.50f, 1.50f, a, b, c, 40f + 10f * low, k) }
    /** over the water off the side fished from: the whole of you from the wheel to the gear */
    private fun wide(t: Float, sideK: Float) {
        scene(0)
        val mx = (seat[0] + deck.sx) / 2f; val my = (seat[1] + deck.sy) / 2f; val d = 3.4f + 0.5f * abs(seat[0] - deck.sx)
        shot(mx + 0.9f - 0.25f * t, my + d * sideK, deck.floor + 1.55f, lerp(bx, mx, 0.4f), lerp(by, my, 0.4f), deck.floor + 0.95f, 46f, 2.4f)
    }
    /** behind the right shoulder, looking out along [dir] (rad): the reel and the hand on it to the left, the water beyond */
    private fun shoulder(dir: Float, k: Float) {
        scene(1); val dx = cos(dir); val dy = sin(dir)
        shot(deck.sx - dx * 1.15f + dy * 0.95f, deck.sy - dy * 1.15f - dx * 0.95f, fl + 1.72f, deck.sx + dx * 9f - dy * 1.0f, deck.sy + dy * 9f + dx * 1.0f, fl + 1.72f - 10.2f * 0.235f, 50f, k)
    }
    /** the same, turned towards the float */
    private fun chase(fl3: FloatArray, out: Float, k: Float) {
        val dx = fl3[0] - deck.sx; val dy = fl3[1] - deck.sy; val d = hypot2(dx, dy)
        shoulder(out + wrap(atan2(dy, dx) - out).coerceIn(-1.1f, 1.1f) * ramp(d, 2.5f, 5f), k)
        // a fish close in: look down at it
        look[2] -= 3.2f * (1f - ramp(d, 3f, 9f))
    }

    /** waiting and fighting: from beside you on the reel's side, a step back, no higher than your eyes: the reel and the hand
     *  winding it on the right of the picture, the float or the fish on the left */
    private fun beside(fl3: FloatArray, out: Float) {
        scene(3)
        val ox = fl3[0] - deck.sx; val oy = fl3[1] - deck.sy
        val dir = out + wrap(atan2(oy, ox) - out).coerceIn(-1.1f, 1.1f) * ramp(hypot2(ox, oy), 1.5f, 4f); val dx = cos(dir); val dy = sin(dir)
        val ex = deck.sx - dx * 0.62f - dy * 1.32f; val ey = deck.sy - dy * 0.62f + dx * 1.32f; val ez = fl + 1.42f
        // half way between the two, across and down
        val rx = deck.sx + dx * 0.36f + dy * 0.10f - ex; val ry = deck.sy + dy * 0.36f - dx * 0.10f - ey; val wx = fl3[0] - ex; val wy = fl3[1] - ey
        val ya = atan2(ry, rx); val yaw = ya + wrap(atan2(wy, wx) - ya) * 0.5f
        val pitch = (atan2(-0.36f, hypot2(rx, ry)) + atan2(fl3[2] - ez, hypot2(wx, wy))) * 0.5f
        shot(ex, ey, ez, ex + cos(yaw) * 4f, ey + sin(yaw) * 4f, ez + tan(pitch + 0.13f) * 4f, 58f, 2.6f)
    }

    /** the walk from the wheel to the fishing place, [k] 0..1; at its end you face [endYaw] */
    private fun walk(k: Float, endYaw: Float) {
        val p = deck.path; val n = p.size / 3
        fun px(i: Int) = if (i == 0) seat[0] + 0.36f else if (i > n) deck.sx else p[(i - 1) * 3]
        fun py(i: Int) = if (i == 0) seat[1] else if (i > n) deck.sy else p[(i - 1) * 3 + 1]
        fun pz(i: Int) = if (i == 0) p[2] else if (i > n) deck.floor else p[(i - 1) * 3 + 2]
        fun way(i: Int) = atan2(py(i + 1) - py(i), px(i + 1) - px(i))
        var len = 0f; for (i in 0..n) len += hypot2(px(i + 1) - px(i), py(i + 1) - py(i))
        var d = k * len; var i = 0
        while (i < n) { val l = hypot2(px(i + 1) - px(i), py(i + 1) - py(i)); if (d <= l) break; d -= l; i++ }
        val l = hypot2(px(i + 1) - px(i), py(i + 1) - py(i)).coerceAtLeast(1e-3f); val u = (d / l).coerceIn(0f, 1f)
        // round the corners as you come to them, never on the spot; at both ends the way you sat and the way you will stand
        val dir = way(i); var yaw = dir
        if (i > 0) yaw += wrap(way(i - 1) - dir) * 0.5f * (1f - ramp(u, 0f, 0.45f))
        if (i < n) yaw += wrap(way(i + 1) - dir) * 0.5f * ramp(u, 0.55f, 1f)
        yaw = lerpA(0f, yaw, ramp(k, 0f, 0.12f)); yaw = lerpA(yaw, endYaw, ramp(k, 0.80f, 1f))
        body(lerp(px(i), px(i + 1), u), lerp(py(i), py(i + 1), u), lerp(pz(i), pz(i + 1), ramp(u, 0f, 0.56f)), yaw); act.stance = 0.22f
    }

    /** [f] the session; [fl3] the float (or the fish on the line) in the boat's frame */
    fun update(dt: Float, f: Fishing, fl3: FloatArray) {
        clock += dt
        val p = f.phase; val t = f.t; val out = f.side * PI2
        if (p != lastPhase) { e0 = elev; s0 = side; f0 = fwd; l0 = left; h0 = high; y0 = act.yaw; bend0 = act.bend; tw0 = act.twist; ln0 = act.lean; lastPhase = p }
        for (i in 0..2) { rest[i] = deck.rod[i]; restD[i] = deck.rod[i + 3] - deck.rod[i] }; unit(restD)
        // what isn't said below: hands free, lids as they lie, the net where it is
        act.left = null; act.right = null; act.reach = 0.30f; act.body = Act.Body.STAND; act.stance = 0.34f; act.stride = 0.10f; act.side = 0f; act.lookYaw = 0f; act.lookPitch = 0f
        baitLid = 1f; iceLid = 0f; pinched = false; netHeld = false; fishShown = false; fishWag = 0f
        val n = deck.net; netP[0] = n[0] - cos(n[3]) * 0.75f; netP[1] = n[1] - sin(n[3]) * 0.75f; netP[2] = n[2] + 0.013f; netD[0] = cos(n[3]); netD[1] = sin(n[3]); netD[2] = 0f; netRoll = n[4]
        val v = visit
        crate[0] = deck.ice[0]; crate[1] = deck.ice[1]; crate[2] = deck.ice[2] + 0.35f; crate[3] = facing(crate[0], crate[1]) - PI2
        val hl = haul; trapShown = false; roped = false
        if (hl != null && hl.busy) { up = true; stowed(); baited = false; bail = 0f; hookHangs(); hauling(hl, out, f.side); return }
        if (v != null && v.aboard) { up = true; stowed(); baited = false; bail = 0f; hookHangs(); unload(v.t, v.side); return }
        up = p > Fishing.Phase.READY
        when (p) {
            Fishing.Phase.FREE, Fishing.Phase.READY -> { sit(); stowed(); act.bend = 0f; act.twist = 0f; act.lean = 0f; baited = false; bail = 0f; elev = 1.05f; side = 0f; fwd = 0.34f; left = -0.12f; high = HOLD; hookHangs(); wide(0f, f.side) }
            Fishing.Phase.PREPARE -> prepare(t, out, f.side)
            Fishing.Phase.STANCE, Fishing.Phase.CHARGE -> stance(f, out)
            Fishing.Phase.FLIGHT -> whip(f, t, out, fl3)
            Fishing.Phase.WAIT, Fishing.Phase.BITE -> wait(f, t, out, fl3, dt)
            Fishing.Phase.FIGHT -> fight(f, out, fl3, dt)
            Fishing.Phase.LAND -> land(f, t, out, fl3)
            Fishing.Phase.CARD -> { standAt(out); stowed(); hookHangs(); trophy(f, 1f); portrait(3f) }
            Fishing.Phase.STOW -> stow(f, t, out)
            Fishing.Phase.REBAIT -> rebait(t, out, f.rodDown)
            Fishing.Phase.PACK -> pack(t, out, f.side)
        }
    }

    // ---- hand over hand
    private val hr = grip(0.012f); private val hl0 = grip(0.012f); private val tl = grip(0.012f, Grip.Kind.HOOK); private val tr = grip(0.012f, Grip.Kind.HOOK)
    private fun mid(a: Float, b: Float, k: Float) = lerp(a, b, k)
    /** a hand on the rope: [k] 0 stretched out over the rail .. 1 in at the hip; [free]: on its way back, higher, letting go */
    private fun onRope(g: Grip, s: Float, k: Float, free: Float) { put(q, mid(0.60f, 0.20f, k), s * mid(0.05f, 0.12f, k), mid(1.00f, 0.98f, k) + 0.13f * free); g.p[0] = q[0]; g.p[1] = q[1]; g.p[2] = q[2]; g.axis[0] = fx * 0.95f; g.axis[1] = fy * 0.95f; g.axis[2] = -0.30f + 0.35f * k; unit(g.axis); g.back[0] = -fy * -s * 0.55f; g.back[1] = fx * -s * 0.55f; g.back[2] = 0.85f; val d = g.back[0] * g.axis[0] + g.back[1] * g.axis[1] + g.back[2] * g.axis[2]; for (i in 0..2) g.back[i] -= g.axis[i] * d; unit(g.back) }
    private fun hauling(h: SetGear, out: Float, sd: Float) {
        val t = h.t; val W = SetGear.WALK_S; trapYaw = out; act.bend = 0f; act.lean = 0f; act.twist = 0f
        when (h.step) {
            SetGear.Step.WALK -> { if (h.piece == null) { val a = act.yaw; body(deck.sx, deck.sy, deck.floor, out); put(trapP, rail(), 0f, onRail()); act.yaw = a; trapShown = true; trapTip = 0f }; walk(ramp(t, 0.5f, W - 0.2f), out); if (t < 0.45f) sit(); act.lean = 0.3f * bump(t, 0.05f, 0.4f, 0.5f, 0.9f); wide(min(t, 2.6f), sd) }
            SetGear.Step.BACK -> { val k = ramp(t, 0.1f, W - 0.6f); walk(1f - k, out); val e = ramp(t, W - 1.15f, W - 0.5f); act.yaw = act.yaw + wrap(PI.toFloat() * ramp(t, 0.1f, 0.7f)) * (1f - e); act.yaw = lerpA(act.yaw, 0f, e); if (t > W - 0.5f) sit(); wide(1f, sd) }
            SetGear.Step.HAUL, SetGear.Step.SORT -> {
                standAt(out); if (h.step == SetGear.Step.SORT && h.working == SetGear.Kind.TRAP) { put(trapP, rail(), 0f, onRail()); trapShown = true; trapTip = 0f }; act.stance = 0.46f; act.stride = 0.16f; val u = sm(h.pull); val e = sin(PI.toFloat() * h.pull.coerceIn(0f, 1f)); val on = h.step == SetGear.Step.HAUL
                // the hand that pulls comes in, the other goes out for the next length
                if (on) { val s = if (h.hand == 0) 1f else -1f; onRope(hl0, 1f, if (h.hand == 0) u else 1f - u, if (h.hand == 0) 0f else e); onRope(hr, -1f, if (h.hand == 1) u else 1f - u, if (h.hand == 1) 0f else e); act.left = hl0; act.right = hr; act.reach = 0.16f; act.twist = s * (0.22f * (u - 0.5f)) * (0.6f + 0.6f * h.load) }
                act.bend = 0.10f + 0.05f * h.load; act.lean = 0.10f - 0.20f * e * (0.35f + 0.65f * h.load); act.lookPitch = 0.42f
                if (on) { val a = if (h.hand == 0) hr else hl0; val b = if (h.hand == 0) hl0 else hr; val edge = FishDeck.side(deckId)
                    val lx = deck.sx; val sgn = if (sd > 0f) 1f else -1f; rope[0][0] = lx; rope[0][1] = sgn * (edge[0] + 0.30f); rope[0][2] = -0.05f; rope[1][0] = lx; rope[1][1] = sgn * (edge[0] - 0.02f); rope[1][2] = edge[2] + 0.02f; for (i in 0..2) { rope[2][i] = a.p[i]; rope[3][i] = b.p[i] }; put(q, 0.24f, 0.30f, 0.12f); q.copyInto(rope[4]); roped = true }
                val c = cos(out); val s = sin(out); shotOf(deck.sx + c * 2.9f - s * 1.7f, deck.sy + s * 2.9f + c * 1.7f, deck.floor + 1.62f, deck.sx + c * 0.40f, deck.sy + s * 0.40f, deck.floor + 0.90f, 50f, 3f)
            }
            SetGear.Step.DROP -> {
                standAt(out); act.stance = 0.44f; val lift = ramp(t, 0.9f, 2.0f); val over = ramp(t, 1.7f, 2.6f); val low = ramp(t, 2.5f, 3.1f)
                put(trapP, lerp(rail(), clear(), over), 0f, lerp(lerp(onRail(), onRail() + 0.32f, lift), onRail() - 0.02f, low)); val fall = max(0f, t - SetGear.FALLS); trapP[2] -= 4.9f * min(fall, 0.42f).let { it * it } + max(0f, fall - 0.42f) * 0.55f; trapShown = trapP[2] > -1.2f; trapTip = 0.10f * sin(t * 2f)
                val reach = bump(t, 0.1f, 0.85f, 0.95f, 1.9f); act.bend = reachDown(onRail() + 0.10f) * 0.8f * reach + 0.16f * low * (1f - ramp(t, 3.3f, 4.0f)); act.lean = 0.10f * over - 0.05f * lift * (1f - over); act.lookPitch = 0.45f
                if (t < SetGear.FALLS + 0.05f) carryTrap() else if (t < 4.7f) { // the rope runs out through one hand
                    onRope(hr, -1f, 0.25f + 0.20f * sin(t * 7f), 0f); act.right = hr; act.reach = 0.35f; ropeTo(hr, sd) }
                val c = cos(out); val s = sin(out); shotOf(deck.sx + c * 3.0f - s * 1.7f, deck.sy + s * 3.0f + c * 1.7f, deck.floor + 1.62f, deck.sx + c * 0.5f, deck.sy + s * 0.5f, deck.floor + 0.85f, 52f, 3f)
            }
            SetGear.Step.ABOARD -> {
                standAt(out); act.stance = 0.44f; val up1 = ramp(t, 0f, 0.95f); val inn = ramp(t, 0.8f, 1.6f); val down = ramp(t, 1.35f, 2.0f)
                put(trapP, lerp(clear(), rail(), inn), 0f, lerp(lerp(onRail() - 0.55f, onRail() + 0.30f, up1), onRail(), down)); trapShown = true; trapTip = 0.55f * bump(t, 2.2f, 2.6f, 2.9f, 3.3f)
                act.bend = 0.42f * (1f - up1) + reachDown(onRail() + 0.10f) * 0.8f * down * (1f - 0.6f * ramp(t, 2.9f, 3.4f)); act.lean = 0.10f * (1f - inn) - 0.08f * bump(t, 0.5f, 1f, 1.1f, 1.5f); act.lookPitch = 0.5f; if (t < 3.2f) carryTrap()
                val c = cos(out); val s = sin(out); shotOf(deck.sx + c * 2.9f - s * 1.7f, deck.sy + s * 2.9f + c * 1.7f, deck.floor + 1.62f, deck.sx + c * 0.45f, deck.sy + s * 0.45f, deck.floor + 0.85f, 50f, 3f)
            }
            else -> { sit(); wide(0f, sd) }
        }
    }
    /** how far before you the gunwale is, the trap lying on it (over the floor), and clear of the hull */
    private fun rail() = (FishDeck.side(deckId)[1] - abs(deck.sy)).coerceIn(0.26f, 0.60f)
    private fun onRail() = max(0.45f, FishDeck.side(deckId)[2] - deck.floor + 0.215f)
    private fun clear() = min(0.84f, max(rail() + 0.36f, FishDeck.side(deckId)[0] - abs(deck.sy) + 0.24f))
    /** both hands at the trap's ends */
    private fun carryTrap() { for (e in 0..1) { val g = if (e == 0) tl else tr; val s = if (e == 0) 1f else -1f; g.p[0] = trapP[0] - fy * s * 0.30f; g.p[1] = trapP[1] + fx * s * 0.30f; g.p[2] = trapP[2] + 0.10f; g.axis[0] = fx; g.axis[1] = fy; g.axis[2] = 0f; g.back[0] = -fy * s * 0.9f; g.back[1] = fx * s * 0.9f; g.back[2] = 0.3f; unit(g.back) }; act.left = tl; act.right = tr; act.reach = 0.35f }
    private fun ropeTo(g: Grip, sd: Float) { val e = FishDeck.side(deckId); val sgn = if (sd > 0f) 1f else -1f; rope[0][0] = deck.sx; rope[0][1] = sgn * (e[0] + 0.45f); rope[0][2] = -0.05f; rope[1][0] = deck.sx; rope[1][1] = sgn * (e[0] - 0.02f); rope[1][2] = e[2] + 0.02f; for (i in 0..2) { rope[2][i] = g.p[i]; rope[3][i] = g.p[i] }; put(q, 0.24f, 0.30f, 0.12f); q.copyInto(rope[4]); roped = true }
    /** whose rail it is (core/FishDeck) */
    var deckId = "starter"

    // ---- up, to the rod, the bait on the hook, the reel, the gunwale
    private fun prepare(t: Float, out: Float, sd: Float) {
        val rx = facing(rest[0], rest[1]); val bz = facing(deck.bait[0], deck.bait[1])
        walk(ramp(t, 0.9f, 2.9f), rx)
        // up from the seat: leaning forward first, as everybody does
        if (t < 0.55f) sit()
        act.lean = 0.35f * bump(t, 0.1f, 0.5f, 0.6f, 1.1f); act.twist = 0f
        if (t > 2.9f) stepTo(rest[0], rest[1], bump(t, 2.9f, 3.6f, 3.9f, 4.8f), if (t > 9.6f) lerpA(bz, out, ramp(t, 9.6f, 10.7f)) else lerpA(rx, bz, ramp(t, 4.1f, 5.0f)))
        if (t > 4.9f && t < 7f) stepTo(deck.bait[0], deck.bait[1], bump(t, 5.0f, 5.6f, 6.1f, 6.8f), bz)
        // down for the rod with both hands, up with it
        val low = bump(t, 2.8f, 3.6f, 3.8f, 4.7f); val toBox = bump(t, 5.0f, 5.7f, 6.1f, 6.8f)
        act.bend = max(low * reachDown(rest[2] - deck.floor), toBox * reachDown(deck.bait[2] - deck.floor)); act.lookPitch = 0.5f * max(low, toBox)
        elev = lerp(1.05f, STANCE_E, ramp(t, 9.8f, 11.2f)); side = 0f; fwd = 0.34f; left = -0.12f; high = HOLD
        fromRest(ramp(t, 3.7f, 4.8f))
        if (t > 3.3f) { act.reach = 0.35f; rightOnRod() }
        if (t > 3.3f && t < 5.0f) leftNear()
        // the bait: out of the box in two fingers, then threaded on the hook up close
        box(t, 5.0f); thread(t, 6.8f, 8.2f); baited = t > 7.7f
        // the reel: a turn of the handle back and forth, then the bail goes over with a click
        if (t in 8.3f..9.3f) { val a = 0.9f * sin((t - 8.3f) * 6.2832f); crank = if (a < 0f) a + 6.2831855f else a; rotor = crank; leftOnKnob() }
        else if (t in 9.3f..9.8f) { put(q, 0.40f, 0.02f, HOLD - 0.10f); set(pin, q, rodD, fx, fy, 0.4f); act.left = pin }
        else if (t > 9.8f) { leftOnButt(); act.stance = 0.42f }
        bail = ramp(t, 9.45f, 9.6f)
        val b = deck.bait
        when {
            t < 2.6f -> wide(t, sd)
            t < 5.4f -> shotAt(1.9f - 0.3f * ramp(t, 2.6f, 5.4f), 1.15f, 1.35f, lerp((rest[0] + rodP[0]) / 2f, bx, ramp(t, 3.9f, 4.6f)), lerp((rest[1] + rodP[1]) / 2f, by, ramp(t, 3.9f, 4.6f)), deck.floor + 0.65f + 0.35f * ramp(t, 3.9f, 4.6f), 50f, 3.0f)
            t < 6.8f -> { // up again with the fingers that hold the bait
                val k = ramp(t, 5.9f, 6.3f); shotAt(0.55f, 1.0f, max(1.30f, b[2] - deck.floor + 0.75f), lerp(b[0], pin.p[0], k), lerp(b[1], pin.p[1], k), lerp(b[2] + 0.12f, pin.p[2], k), 40f, 3.2f + 5f * k) }
            t < 8.4f -> shotAt(0.78f, 0.30f, 1.30f, hook[0], hook[1], hook[2] + 0.02f, 30f, 3.6f)
            t < 9.8f -> shotAt(0.75f, 0.62f, 1.18f, rodP[0], rodP[1], rodP[2] - 0.05f, 32f, 3.2f)
            else -> shoulder(out, 3.0f)
        }
    }
    /** the hook on its bit of line from the tip ring ([k] 1: drawn in to the hands while it is baited) */
    private fun hookHangs(k: Float = 0f) {
        put(hook, 0.36f, 0.16f, 1.16f)
        val z = max(rodP[2] + rodD[2] * RodBend.LEN - 0.65f, deck.floor + 0.05f)
        hook[0] = lerp(rodP[0] + rodD[0] * RodBend.LEN, hook[0], k); hook[1] = lerp(rodP[1] + rodD[1] * RodBend.LEN, hook[1], k); hook[2] = lerp(z, hook[2], k)
    }
    /** the left hand to the bait box and back up with a bait between two fingers, from [a] on */
    private fun box(t: Float, a: Float) {
        if (t < a || t > a + 1.9f) return
        val b = deck.bait; val k = bump(t, a, a + 0.7f, a + 1.05f, a + 1.8f)
        put(q, 0.36f, 0.16f, 1.16f)
        val dig = 0.012f * sin((t - a) * 26f) * bump(t, a + 0.6f, a + 0.7f, a + 1.0f, a + 1.1f)
        pin.p[0] = lerp(q[0], b[0] - 0.05f + dig, k); pin.p[1] = lerp(q[1], b[1] + dig, k); pin.p[2] = lerp(q[2], b[2] + 0.055f, k)
        pin.axis[0] = fx; pin.axis[1] = fy; pin.axis[2] = -0.2f; unit(pin.axis); pin.back[0] = fx * 0.3f; pin.back[1] = fy * 0.3f; pin.back[2] = 1f; unit(pin.back)
        act.left = pin
        if (t > a + 0.95f) { pinched = true; for (i in 0..2) pinch[i] = pin.p[i] }
    }
    /** the bait worked on to the hook between a..b: little pushes and turns of the fingers, the hook drawn in before you */
    private fun thread(t: Float, a: Float, b: Float) {
        hookHangs(bump(t, a - 1.6f, a - 0.2f, b + 0.1f, b + 0.9f))
        if (t < a || t > b + 0.1f) return
        val u = (t - a) / (b - a)
        val push = 0.028f * (1f - ramp(u, 0.05f, 0.9f)) + 0.006f * sin(u * 19f) * (1f - u); val tw = 0.5f * sin(u * 12f) * (1f - u * 0.6f)
        pin.p[0] = hook[0] - fx * 0.004f; pin.p[1] = hook[1] - fy * 0.004f; pin.p[2] = hook[2] - push
        pin.axis[0] = fx * cos(tw) - fy * sin(tw); pin.axis[1] = fy * cos(tw) + fx * sin(tw); pin.axis[2] = 0.35f; unit(pin.axis)
        pin.back[0] = -fy * 0.7f - fx * 0.3f; pin.back[1] = fx * 0.7f - fy * 0.3f; pin.back[2] = -0.5f; unit(pin.back)
        act.left = pin; act.lookPitch = 0.35f; act.reach = 0.2f
        if (u < 0.62f) { pinched = true; for (i in 0..2) pinch[i] = pin.p[i] }
    }
    private fun rebait(t0: Float, out: Float, down: Boolean) {
        // after a fish the rod lies in the boat: pick it up first
        val t = if (down) t0 - PICK_S else t0; val rx = facing(rest[0], rest[1]); val bz = facing(deck.bait[0], deck.bait[1])
        if (down) {
            val lead = bump(t0, 0.05f, 0.7f, 0.8f, 1.4f); val yaw = lerpA(lerpA(y0, rx, ramp(t0, 0f, 0.6f)), bz, ramp(t0, 1.0f, 1.7f))
            if (t < 0.05f) stepTo(rest[0], rest[1], lead, yaw) else stepTo(deck.bait[0], deck.bait[1], bump(t, 0.05f, 0.7f, 1.05f, 1.75f), lerpA(yaw, out, ramp(t, 2.4f, 3.2f)))
            act.twist = lerp(tw0, 0f, ramp(t0, 0f, 0.4f)); act.lean = lerp(ln0, 0f, ramp(t0, 0f, 0.4f))
            elev = lerp(1.05f, STANCE_E, ramp(t, 2.5f, 3.3f)); side = 0f; fwd = 0.34f; left = -0.12f; high = HOLD; fromRest(ramp(t0, 0.75f, 1.5f))
            act.bend = max(lead * reachDown(rest[2] - deck.floor), bump(t, 0.1f, 0.75f, 1.05f, 1.75f) * reachDown(deck.bait[2] - deck.floor))
            if (t0 > 0.35f) { rightOnRod(); if (t < 0f) leftNear() }
        } else {
            stepTo(deck.bait[0], deck.bait[1], bump(t, 0.05f, 0.7f, 1.05f, 1.75f), lerpA(lerpA(y0, out, ramp(t, 0f, 0.6f)), bz, 0.85f * bump(t, 0f, 0.6f, 2.4f, 3.2f)))
            act.twist = lerp(tw0, 0f, ramp(t, 0f, 0.4f)); act.lean = lerp(ln0, 0f, ramp(t, 0f, 0.4f))
            ease(1.05f, 0f, 0.34f, -0.12f, HOLD, ramp(t, 0f, 0.7f)); elev = lerp(elev, STANCE_E, ramp(t, 2.5f, 3.3f)); hold()
            act.bend = max(bend0 * (1f - ramp(t, 0f, 0.4f)), bump(t, 0.1f, 0.75f, 1.05f, 1.75f) * reachDown(deck.bait[2] - deck.floor)); rightOnRod()
        }
        box(t, 0f); thread(t, 1.6f, 2.4f); baited = t > 2.1f
        bail = ramp(t, 2.6f, 2.75f); if (t > 2.5f) leftOnButt()
        // from the water, on you and the bait; then the cut to behind your shoulder
        if (t < 2.55f) { val k = ramp(t, 0.9f, 1.7f); val c = cos(out); val s = sin(out); shotOf(deck.sx + c * (2.0f - 0.75f * k) - s * 0.9f, deck.sy + s * (2.0f - 0.75f * k) + c * 0.9f, deck.floor + 1.55f, lerp(deck.sx, hook[0], 0.8f * k), lerp(deck.sy, hook[1], 0.8f * k), lerp(deck.floor + 0.95f, hook[2], k), lerp(50f, 34f, k), 3f) }
        else shoulder(out, 3f)
    }
    private fun shotOf(ex: Float, ey: Float, ez: Float, tx: Float, ty: Float, tz: Float, f: Float, k: Float) { scene(4); shot(ex, ey, ez, tx, ty, tz, f, k) }

    // ---- the cast
    private fun stance(f: Fishing, out: Float) {
        val ch = f.phase == Fishing.Phase.CHARGE; val pw = if (ch) sm(f.power) else 0f
        val aim = f.aim.coerceIn(-Fishing.AIM, Fishing.AIM); val k = if (ch) min(1f, f.t * 5f) else ramp(f.t, 0f, 0.6f)
        standAt(lerpA(y0, out + aim * 0.75f, k))
        // the rod goes back over the shoulder as the arc fills, the body turns with it, the weight on the back foot
        ease(lerp(STANCE_E, 2.35f, pw), 0.25f * aim - 0.18f * pw, lerp(0.34f, 0.12f, pw), lerp(-0.12f, -0.24f, pw), lerp(HOLD, 1.42f, pw), k); hold()
        act.twist = lerp(tw0, -0.62f * pw, k); act.lean = lerp(ln0, -0.16f * pw, k); act.stride = 0.10f + 0.24f * pw; act.stance = 0.42f; act.bend = bend0 * (1f - k)
        rightOnRod(); leftOnButt(); bail = 1f; baited = true; hookHangs()
        shoulder(out + aim, 3.2f)
    }
    private fun whip(f: Fishing, t: Float, out: Float, fl3: FloatArray) {
        standAt(out + f.aim.coerceIn(-Fishing.AIM, Fishing.AIM) * 0.75f)
        val w = (t / WHIP_S).coerceIn(0f, 1f).let { it * it }; val after = ramp(t, WHIP_S, WHIP_S + 0.6f)
        ease(0.42f, 0.25f * f.aim, 0.46f, -0.08f, 1.22f, w); elev = lerp(elev, 0.55f, after); high -= 0.12f * after; hold()
        act.twist = lerp(lerp(tw0, 0.32f, w), 0.08f, after); act.lean = lerp(lerp(ln0, 0.22f, w), 0.05f, after); act.stride = lerp(0.34f, 0.12f, after); act.stance = 0.42f
        rightOnRod(); leftOnButt(); bail = 1f
        if (t < WHIP_S) hookHangs() else for (i in 0..2) hook[i] = fl3[i]
        if (t < WHIP_S) shoulder(out + f.aim, 3.4f) else chase(fl3, out, 3.0f)
    }
    private fun wait(f: Fishing, t: Float, out: Float, fl3: FloatArray, dt: Float) {
        val a = wrap(atan2(fl3[1] - deck.sy, fl3[0] - deck.sx) - out).coerceIn(-1.1f, 1.1f); val k = if (f.phase == Fishing.Phase.WAIT) ramp(t, 0f, 0.9f) else 1f
        standAt(lerpA(y0, out + a * 0.85f, k))
        ease(0.52f + 0.02f * sin(clock * 0.9f), a * 0.15f, 0.36f, -0.10f, HOLD, k); hold()
        act.twist = lerp(tw0, 0f, k); act.lean += ((if (f.phase == Fishing.Phase.BITE) 0.10f else 0.02f) - act.lean) * min(1f, dt * 6f); act.stance = 0.36f; act.lookPitch = 0.12f
        // the handle wound once: the bail snaps shut and the slack comes in
        if (f.phase == Fishing.Phase.WAIT) { if (t in 0.35f..1.1f) turn(dt * 5f); bail = 1f - ramp(t, 0.35f, 0.5f) } else bail = 0f
        rightOnRod(); leftOnKnob(); for (i in 0..2) hook[i] = fl3[i]
        beside(fl3, out)
    }

    // ---- the fight
    private fun fight(f: Fishing, out: Float, fl3: FloatArray, dt: Float) {
        val g = f.fight.gauge.coerceIn(0f, 1.1f); val a = wrap(atan2(fl3[1] - deck.sy, fl3[0] - deck.sx) - out).coerceIn(-1.2f, 1.2f)
        val yank = bump(f.t, 0f, 0.14f, 0.45f, 1.0f); val jump = if (f.fight.move == FishFight.Move.JUMP) 1f else 0f
        standAt(act.yaw + wrap(out + a * 0.8f + f.rod * 0.22f - act.yaw) * min(1f, dt * 4f))
        // the strike throws the rod up; then it is held high, lower when the fish jumps, over to the side it is steered to
        val e = 0.92f + 0.30f * yank - 0.38f * jump - 0.10f * abs(f.rod) - 0.12f * (g - 0.5f); val k = min(1f, dt * 7f)
        elev += (e - elev) * min(1f, dt * (if (f.t < 0.5f) 16f else 6f)); side += (f.rod * 0.85f - side) * k
        fwd += (0.34f - fwd) * k; left += (-0.10f + 0.06f * f.rod - left) * k; high += (HOLD + 0.10f * yank - high) * k; hold()
        act.lean += (-0.10f - 0.24f * g - 0.20f * yank + 0.16f * jump - act.lean) * k; act.twist += (f.rod * 0.35f - act.twist) * k
        act.stance = 0.48f; act.stride = 0.26f; act.bend += (0.05f + 0.08f * g - act.bend) * k; act.lookPitch = 0.10f
        // the handle turns with the winding; when the fish takes line only the spool shivers under the drag
        if (f.reeling) turn(dt * (5.5f + 5f * (1f - g).coerceIn(0f, 1f))) else if (f.fight.drag) spool = 0.002f * sin(clock * 90f)
        bail = 0f; act.reach = 0.12f
        rightOnRod(); leftOnKnob(); for (i in 0..2) hook[i] = fl3[i]
        beside(fl3, out)
    }

    // ---- the net, the fish up to the lens, the ice box
    private fun land(f: Fishing, t: Float, out: Float, fl3: FloatArray) {
        val k = ramp(t, 0f, 1.1f); val under = ramp(t, 1.0f, 1.9f); val lift = ramp(t, 2.1f, 3.3f); val lay = ramp(t, 3.7f, 4.6f); val show = ramp(t, 5.0f, 6.1f)
        if (t < 2.5f) stepTo(netP[0], netP[1], bump(t, 0f, 0.45f, 0.6f, 1.2f), lerpA(y0, out, ramp(t, 0f, 0.8f))) else stepTo(rest[0], rest[1], bump(t, 3.4f, 4.2f, 4.5f, 5.2f), lerpA(out, facing(rest[0], rest[1]), 0.6f * bump(t, 3.4f, 4.1f, 4.6f, 5.3f)))
        ease(1.15f - 0.10f * lift, -0.25f, 0.30f - 0.04f * lift, -0.20f, HOLD + 0.06f, ramp(t, 0f, 0.9f)); fromRest(1f - lay)
        // down to the water with the net in the left hand, then up with the weight in it
        act.twist = lerp(tw0, 0.18f, k) * (1f - show); act.lean = lerp(ln0, 0.10f * (1f - lift), k)
        act.bend = max(max(bend0 * (1f - ramp(t, 0f, 0.5f)), reachDown(deck.net[2] - deck.floor) * bump(t, 0f, 0.5f, 0.6f, 1.2f)), max(0.62f * bump(t, 0.6f, 1.7f, 2.1f, 3.1f), reachDown(rest[2] - deck.floor) * bump(t, 3.5f, 4.3f, 4.6f, 5.3f))); val alongside = bump(t, 0.5f, 1.2f, 2.4f, 3.4f); act.stance = lerp(act.stance, 0.46f, alongside); act.stride = 0.10f + 0.20f * alongside; act.lookPitch = 0.55f * (1f - show)
        if (t < 4.65f) rightOnRod()
        // where the fish lies beaten (an arm and a net from the side), and where it is brought up to
        put(q, 1.55f, 0.05f, 0f); val wx = q[0]; val wy = q[1]
        put(q, 0.62f, 0.10f, 1.16f - 0.25f * bump(t, 3.5f, 4.3f, 4.6f, 5.3f)); val ux = q[0]; val uy = q[1]; val uz = q[2]
        val hx = lerp(wx, ux, lift); val hy = lerp(wy, uy, lift); val hz = lerp(lerp(0.25f, -0.10f, under), uz - 0.12f, lift)
        put(q, 0.48f, 0.22f, lerp(0.72f, 1.05f - 0.25f * bump(t, 3.5f, 4.3f, 4.6f, 5.3f), lift)); val gx = q[0]; val gy = q[1]; val gz = q[2]
        val nk = ramp(t, 0.5f, 1.2f) * (1f - ramp(t, 5.7f, 6.5f))
        val dx = hx - gx; val dy = hy - gy; val dz = hz - gz; val dl = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-3f)
        netP[0] = lerp(netP[0], gx, nk); netP[1] = lerp(netP[1], gy, nk); netP[2] = lerp(netP[2], gz, nk)
        netD[0] = lerp(netD[0], dx / dl, nk); netD[1] = lerp(netD[1], dy / dl, nk); netD[2] = lerp(netD[2], dz / dl, nk); unit(netD)
        netRoll *= 1f - nk; netHeld = nk > 0.02f
        if (t in 0.35f..5.5f) { set(net, netP, netD, -fy, fx, 0.6f); act.left = net }
        // the fish: thrashing alongside, still in the net, then in the hands
        val th = (1f - under) * (0.6f + 0.4f * sin(clock * 5f))
        fishShown = true
        fishP[0] = lerp(lerp(fl3[0], wx, k), ux, lift); fishP[1] = lerp(lerp(fl3[1], wy, k), uy, lift); fishP[2] = lerp(0.10f + 0.04f * sin(clock * 13f) * th, uz - 0.05f, lift)   // its back out of the water: seen, not guessed
        val a = out + 2.4f - 0.83f * k + 0.5f * th * sin(clock * 9f)
        fishD[0] = cos(a); fishD[1] = sin(a); fishD[2] = 0.15f * th * sin(clock * 11f); unit(fishD); fishRoll = 0.7f * th * sin(clock * 6f); fishWag = 0.25f + 0.9f * th * (1f - lift)
        if (show > 0f) {
            val px = fishP[0]; val py = fishP[1]; val pz = fishP[2]; val d0 = fishD[0]; val d1 = fishD[1]; val d2 = fishD[2]; val r = fishRoll
            trophy(f, show)
            fishP[0] = lerp(px, fishP[0], show); fishP[1] = lerp(py, fishP[1], show); fishP[2] = lerp(pz, fishP[2], show)
            // half a turn, head to the right hand: round by the front, never end over end
            val b0 = atan2(d1, d0); val b1 = atan2(fishD[1], fishD[0]); val b = b0 + wrap(b1 - b0) * show; fishD[2] = lerp(d2, fishD[2], show); fishD[0] = cos(b); fishD[1] = sin(b); unit(fishD); fishRoll = lerp(r, fishRoll, show)
        }
        // along the boat's side: the fish thrashing in the water on the left of the picture, you on the right, the net between
        if (t < 3.6f) {
            val c = cos(out); val n = sin(out); val m = lerp(0.35f, 0.45f, lift)
            // it looks between the fish and you, wherever the fish is still being brought in from
            shotOf(deck.sx + c * 1.8f + n * 2.4f, deck.sy + n * 1.8f - c * 2.4f, max(1.15f, fl + 0.95f), lerp(fishP[0], deck.sx, m), lerp(fishP[1], deck.sy, m), lerp(fishP[2], fl + 1.15f, m), 52f, 4f)
        }
        else { act.lookPitch *= 0.5f; portrait(2.6f, 1f - ramp(t, 4.6f, 5.6f)) }
        baited = false; val half = 0.4f * f.hookedCm / 100f; for (i in 0..2) hook[i] = fishP[i] + fishD[i] * half
    }
    /** the fish held out to the lens on both palms, arms nearly straight: head to your right hand (a flatfish to your left:
     *  its eyes are on the other flank) */
    private fun trophy(f: Fishing, k: Float) {
        val sp = f.current?.sp ?: f.hooked; val len = (f.current?.cm ?: f.hookedCm) / 100f; val way = if (sp?.shape == "flat") -1f else 1f
        put(fishP, 0.45f + 0.16f * k, 0f, 1.27f + 0.012f * sin(clock * 1.1f)); fishD[0] = fy * way; fishD[1] = -fx * way; fishD[2] = 0.08f; unit(fishD); fishRoll = 0.18f + 0.06f * sin(clock * 0.8f); fishShown = true
        fishWag = 0.10f + 1.75f * max(0f, sin(clock * 0.7f) - 0.8f) * abs(sin(clock * 17f))
        act.bend *= 1f - k; act.lean = lerp(act.lean, 0.03f, k); act.lookPitch = 0.12f; act.twist *= 1f - k
        if (k > 0.25f) palms((len * 0.27f).coerceIn(0.085f, 0.19f), 0.09f * len)
    }
    /** right and left palm up under what lies at fishP, [apart] from its middle, [below] it */
    private fun palms(apart: Float, below: Float) {
        // to your right, level
        val rx = fy; val ry = -fx; val z = fishP[2] - below
        q[0] = fishP[0] + rx * apart; q[1] = fishP[1] + ry * apart; q[2] = z; ax[0] = rx; ax[1] = ry; ax[2] = 0f; set(palm, q, ax, fx * 0.25f, fy * 0.25f, -1f); act.right = palm
        q[0] = fishP[0] - rx * apart; q[1] = fishP[1] - ry * apart; ax[0] = -rx; ax[1] = -ry; set(palm2, q, ax, fx * 0.25f, fy * 0.25f, -1f); act.left = palm2
    }
    private val ax = FloatArray(3)
    private fun stow(f: Fishing, t: Float, out: Float) {
        val i = deck.ice
        if (f.kept) stepTo(i[0], i[1], bump(t, 0.1f, 1.0f, 1.8f, 2.7f), lerpA(out, facing(i[0], i[1]), bump(t, 0f, 0.7f, 2.2f, 2.8f))) else standAt(out)
        stowed(); hookHangs(); trophy(f, 1f)
        if (f.kept) {
            // round to the ice box, the lid up, the fish laid on the ice, the lid down
            iceLid = bump(t, 0.2f, 0.7f, 1.9f, 2.5f); val k = ramp(t, 0.5f, 1.5f)
            act.bend = reachDown(i[2] - deck.floor + 0.25f) * bump(t, 0.4f, 1.3f, 1.7f, 2.5f)
            for (n in 0..2) fishP[n] = lerp(fishP[n], if (n == 2) i[2] + 0.17f else i[n], k)
            val b0 = atan2(fishD[1], fishD[0]); val b = b0 + wrap(i[3] - b0) * k; fishD[2] = lerp(fishD[2], 0f, k); fishD[0] = cos(b); fishD[1] = sin(b); unit(fishD); fishRoll = lerp(fishRoll, 1.45f, k); fishWag *= 1f - k
            fishShown = t < 2.3f
            if (t < 1.6f) palms(0.09f, 0.02f) else { act.left = null; act.right = null }
            scene(5) // it stays where it is while you turn round to the box and back
            val a = facing(i[0], i[1]); val c = cos(a); val s = sin(a)
            shot(deck.sx + c * 1.45f - s * 1.05f, deck.sy + s * 1.45f + c * 1.05f, deck.floor + 1.6f, lerp(i[0], bx, 0.45f), lerp(i[1], by, 0.45f), i[2] + 0.68f, 54f, 3.4f)
        } else {
            // over the side, as low as the arms go; let go, a splash, a flick of the tail and it is gone
            val low = ramp(t, 0.1f, 1.1f); val fall = ((t - 1.25f) / 0.42f).coerceIn(0f, 1f); val gone = ramp(t, 1.6f, 2.4f); val hang = max(0.10f, fl + 0.20f)
            act.bend = 0.70f * bump(t, 0.1f, 1.0f, 1.5f, 2.4f); act.stance = 0.46f; act.stride = 0.3f
            put(q, 0.78f + 0.35f * fall + 2.2f * gone, -0.4f * gone, 0f); fishP[0] = lerp(fishP[0], q[0], low); fishP[1] = lerp(fishP[1], q[1], low); fishP[2] = lerp(fishP[2], lerp(hang, -0.03f, fall * fall) - 0.7f * gone, low)
            val a = out - PI2 + 1.3f * gone; val e = lerp(fishD[2], -0.35f, gone); fishD[0] = cos(a); fishD[1] = sin(a); fishD[2] = e; unit(fishD)
            fishRoll = lerp(fishRoll, 0f, low); fishWag = 0.3f + 0.7f * gone; fishShown = t < 2.35f
            if (t < 1.25f) palms(0.09f, 0.02f) else { act.left = null; act.right = null }
            // the fish away, then up to you looking after it
            val up = ramp(t, 1.6f, 2.2f); shotAt(2.7f, 1.3f, 0.95f, lerp(fishP[0], bx, up), lerp(fishP[1], by, up), lerp(lerp(fishP[2] - 0.15f, 0.12f, ramp(t, 0.9f, 1.6f)), fl + 1.0f, up), 46f, 4f + 2f * up)
        }
    }
    /** moored at the market: up from the wheel, to the ice box, the crate that stands on it into both hands */
    private fun unload(t: Float, sd: Float) {
        val i = deck.ice; val a = facing(i[0], i[1]); val near = bump(t, 2.1f, 2.7f, 3.0f, 3.8f)
        walk(ramp(t, 0.5f, 2.2f), a); if (t < 0.45f) sit(); if (t > 2.2f) stepTo(i[0], i[1], near, a)
        act.lean = 0.35f * bump(t, 0.1f, 0.4f, 0.5f, 0.9f); act.twist = 0f; act.bend = reachDown(crate[2] + 0.08f - deck.floor) * bump(t, 2.1f, 2.75f, 2.95f, 3.7f); act.lookPitch = 0.4f * near
        val k = ramp(t, 2.95f, 3.8f); put(q, 0.37f, 0f, 0.88f); crate[0] = lerp(crate[0], q[0], k); crate[1] = lerp(crate[1], q[1], k); crate[2] = lerp(crate[2], q[2], k) + 0.06f * sin(PI.toFloat() * k)
        if (t > 2.35f) { val c = cos(crate[3]); val s = sin(crate[3]); val z = crate[2] + 0.075f
            q[0] = crate[0] + c * 0.262f; q[1] = crate[1] + s * 0.262f; q[2] = z; ax[0] = -s; ax[1] = c; ax[2] = 0f; set(palm3, q, ax, c, s, -0.3f); act.right = palm3
            q[0] = crate[0] - c * 0.262f; q[1] = crate[1] - s * 0.262f; set(palm4, q, ax, -c, -s, -0.3f); act.left = palm4 }
        wide(min(t, 3f), -sd)
    }
    private fun pack(t: Float, out: Float, sd: Float) {
        val rx = facing(rest[0], rest[1])
        stepTo(rest[0], rest[1], bump(t, 0.6f, 1.6f, 1.8f, 2.4f), lerpA(y0, rx, ramp(t, 0f, 0.9f)))
        ease(1.0f, 0f, 0.34f, -0.12f, HOLD, ramp(t, 0f, 0.8f))
        act.twist = lerp(tw0, 0f, ramp(t, 0f, 0.4f)); act.lean = lerp(ln0, 0f, ramp(t, 0f, 0.4f))
        act.bend = max(bend0 * (1f - ramp(t, 0f, 0.4f)), bump(t, 0.9f, 1.8f, 2.0f, 2.7f) * reachDown(rest[2] - deck.floor))
        fromRest(1f - ramp(t, 0.8f, 1.8f)); if (t < 1.9f) { rightOnRod(); leftNear() }
        hookHangs(); baited = false; bail = 0f
        // back the way you came, facing where you go, and down on the seat
        if (t > 2.4f) { walk(1f - ramp(t, 2.7f, 5.1f), rx); act.yaw = lerpA(act.yaw, act.yaw + 3.1f, bump(t, 2.4f, 3.0f, 4.6f, 5.1f)); if (t > 5.2f) sit() }
        wide(1f, sd)
    }
}
