// Fishing as it is seen: for every moment of core/Fishing where your body, both hands, the rod and its reel, the bait,
// the net and the fish are, and where the camera looks from - in the boat's own frame (metres, x to the bow, y to port,
// z up). One pure function of the session, so the body (render/Actor), the props (render/FishingGear) and the camera can
// never disagree, and the tests can watch the whole of it for jumps. Everything held is placed here, the hands go to it:
// the scene is right even while no body is loaded.
package com.blazebaal.venice.core

import kotlin.math.*

class FishStage(var deck: FishDeck = FishDeck.of("starter")) {
    companion object {
        const val PREPARE_S = 11.4f; const val REBAIT_S = 3.4f; const val PICK_S = 2.4f; const val STOW_S = 2.8f; /** with a fish for the ice: down on a knee and up again */ const val ICE_S = 5.0f; const val PACK_S = 6.2f
        private fun sm(u: Float): Float { val x = u.coerceIn(0f, 1f); return x * x * (3f - 2f * x) }
        private fun ramp(t: Float, a: Float, b: Float) = sm((t - a) / (b - a))
        /** there and back: up over a..b, down over c..d */
        private fun bump(t: Float, a: Float, b: Float, c: Float, d: Float) = ramp(t, a, b) * (1f - ramp(t, c, d))
        private fun lerp(a: Float, b: Float, k: Float) = a + (b - a) * k
        private const val PI2 = 1.5707964f
        /** the rod's seat above the floor when held, the reel's axis under it, and the handle's knob from that axis */
        private const val HOLD = 1.11f; const val REEL_Z = -0.076f; const val CRANK_X = -0.020f; const val CRANK_R = 0.050f; /** the handle is on the right: the left hand holds the rod */ const val CRANK_Y = -0.068f
        /** the rod as it is held while nothing happens (the recording's own first frame): up, to the left, ahead, and the right hand's place above the reel */
        private const val STANCE_E = 1.015f; private const val AHEAD = 0.31f; private const val LEFTW = 0.34f; private const val LEFT0 = -0.01f; private const val FORE = 0.13f; /** the belly of the figure that was recorded */ const val SLIM = 0.088f; private const val HIGH = 0.72f; private const val ICE_GAP = 0.66f; private const val KNEEL_DOWN = 1.75f; private const val KNEEL_UP = 1.85f; private val LEANS = floatArrayOf(-0.46f, -0.34f, 0.36f, 0.48f); /** shorter than this it goes in one hand (m) */ const val SMALL = 0.17f; /** the net folded in: from the hand to the hoop's middle */ const val REST_L = 0.75f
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
    private var elev = STANCE_E; private var side = LEFTW; private var fwd = AHEAD; private var left = LEFT0; private var high = HOLD
    // where everything was when the phase began: each phase starts from there
    private var lastPhase = Fishing.Phase.FREE; private var e0 = 0f; private var s0 = 0f; private var y0 = 0f; private var bend0 = 0f; private var tw0 = 0f; private var ln0 = 0f
    private var f0 = 0f; private var l0 = 0f; private var h0 = 0f
    private var clock = 0f
    private val rest = FloatArray(3); private val restD = FloatArray(3); private val q = FloatArray(3)

    private fun body(x: Float, y: Float, z: Float, yaw: Float) { act.x = x; act.y = y; act.z = z; act.yaw = yaw; bx = x; by = y; fl = z; fx = cos(yaw); fy = sin(yaw); act.ground = null }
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
    private fun stepTo(x: Float, y: Float, k: Float, yaw: Float, gap: Float = 0.54f) {
        val dx = x - deck.sx; val dy = y - deck.sy; val d = hypot2(dx, dy); val s = (d - gap).coerceIn(0f, 0.75f) * k / max(0.1f, d)
        body(deck.sx + dx * s, deck.sy + dy * s, deck.floor, yaw); act.stance = 0.34f - 0.12f * k   // the knees together among the gear
    }
    private fun facing(x: Float, y: Float) = atan2(y - deck.sy, x - deck.sx)
    /** how far to bend for something [h] m over the floor */
    private fun reachDown(h: Float) = ((1.02f - h) / 0.95f).coerceIn(0.15f, 0.96f)

    /** the rod held in front of the body: elev up from level, side turned to the left (rad); its reel hangs below it */
    private fun hold() {
        put(rodP, fwd + room, left, high)
        val c = cos(elev); val cs = cos(side); val sn = sin(side)
        rodD[0] = (fx * cs - fy * sn) * c; rodD[1] = (fy * cs + fx * sn) * c; rodD[2] = sin(elev)
        // up = rod x (the body's left): it stays whole when the rod passes the vertical on its way back
        val sx = -fy * cs - fx * sn; val sy = fx * cs - fy * sn
        rodU[0] = -rodD[2] * sy; rodU[1] = rodD[2] * sx; rodU[2] = rodD[0] * sy - rodD[1] * sx; unit(rodU)
    }
    /** between the rod lying in the boat (0) and in hand (1) */
    private fun fromRest(k: Float) {
        hold(); slide = HIGH * (1f - k)
        for (i in 0..2) { rodP[i] = lerp(rest[i], rodP[i], k); rodD[i] = lerp(restD[i], rodD[i], k); rodU[i] = lerp(if (i == 2) 1f else 0f, rodU[i], k) }
        rodP[2] += 0.06f * sin(PI.toFloat() * k)
        square()
    }
    private fun square() { unit(rodD); val d = rodU[0] * rodD[0] + rodU[1] * rodD[1] + rodU[2] * rodD[2]; for (i in 0..2) rodU[i] -= rodD[i] * d; unit(rodU) }
    private fun stowed() { for (i in 0..2) { rodP[i] = rest[i]; rodD[i] = restD[i]; rodU[i] = if (i == 2) 1f else 0f }; square() }
    private fun ease(e: Float, s: Float, f: Float, l: Float, h: Float, k: Float) { elev = lerp(e0, e, k); side = lerp(s0, s, k); fwd = lerp(f0, f, k); left = lerp(l0, l, k); high = lerp(h0, h, k) }

    /** across the rod, to the left of whoever holds it with the reel below */
    private fun acrossX() = rodU[1] * rodD[2] - rodU[2] * rodD[1]; private fun acrossY() = rodU[2] * rodD[0] - rodU[0] * rodD[2]; private fun acrossZ() = rodU[0] * rodD[1] - rodU[1] * rodD[0]
    /** the left hand round the reel seat, its back outwards; the right on the grip above it, or on its end. The backs of the hands go with the rod, not with the body: a rod behind the head is held as it is before it */
    /** how far up the rod the left hand is (m): a rod that leans is taken at chest height, and the hand slides down to the grip as it comes up */
    private var slide = 0f
    private fun leftOnRod() { for (i in 0..2) q[i] = rodP[i] + rodD[i] * slide; val x = acrossX(); val y = acrossY(); val z = acrossZ(); set(lh, q, rodD, x + rodU[0] * 0.35f, y + rodU[1] * 0.35f, z + rodU[2] * 0.35f); act.left = lh }
    private fun rightOnFore() { val x = acrossX(); val y = acrossY(); val z = acrossZ(); for (i in 0..2) q[i] = rodP[i] + rodD[i] * FORE; set(sh, q, rodD, -x + rodU[0] * 0.35f, -y + rodU[1] * 0.35f, -z + rodU[2] * 0.35f); act.right = sh }
    private fun rightOnButt() { val x = acrossX(); val y = acrossY(); val z = acrossZ(); for (i in 0..2) q[i] = rodP[i] - rodD[i] * 0.30f; set(sh, q, rodD, -x + rodU[0] * 0.35f, -y + rodU[1] * 0.35f, -z + rodU[2] * 0.35f); act.right = sh }
    /** to lift it from where it lies: the right hand on whichever side of the reel is to your right */
    private fun rightNear() { if (rodD[1] * fx - rodD[0] * fy > 0f) rightOnButt() else rightOnFore() }
    /** the right hand on the handle's knob, going round with it */
    private fun rightOnKnob() {
        // the handle is on the right, where the free hand is: to the rod's right
        val lx = -(rodU[1] * rodD[2] - rodU[2] * rodD[1]); val ly = -(rodU[2] * rodD[0] - rodU[0] * rodD[2]); val lz = -(rodU[0] * rodD[1] - rodU[1] * rodD[0])
        val a = CRANK_X - CRANK_R * sin(crank); val u = REEL_Z - CRANK_R * cos(crank)
        knob.p[0] = rodP[0] + rodD[0] * a + rodU[0] * u + lx * CRANK_Y; knob.p[1] = rodP[1] + rodD[1] * a + rodU[1] * u + ly * CRANK_Y; knob.p[2] = rodP[2] + rodD[2] * a + rodU[2] * u + lz * CRANK_Y
        knob.axis[0] = -lx; knob.axis[1] = -ly; knob.axis[2] = -lz
        knob.back[0] = rodU[0] * 0.5f + fx * 0.35f + lx * 0.45f; knob.back[1] = rodU[1] * 0.5f + fy * 0.35f + ly * 0.45f; knob.back[2] = 0.35f + rodU[2] * 0.5f + lz * 0.45f; unit(knob.back)
        act.right = knob
    }
    /** which shot this is: from one to another the film cuts */
    private fun scene(n: Int) { if (n != shotNow) { shotNow = n; cut++ } }
    private fun turn(rad: Float) { val w = 2 * PI.toFloat(); crank = (crank + rad) % w; rotor = (rotor + rad * 5f) % w; spool = 0.006f * sin(crank * 0.5f) }

    private fun shot(ex: Float, ey: Float, ez: Float, tx: Float, ty: Float, tz: Float, f: Float, k: Float) { eye[0] = ex; eye[1] = ey; eye[2] = ez; look[0] = tx; look[1] = ty; look[2] = tz; fov = f; follow = k }
    /** from a place before the body ([d] ahead, [l] to its left, [u] up) */
    private fun shotAt(d: Float, l: Float, u: Float, tx: Float, ty: Float, tz: Float, f: Float, k: Float) { scene(2); put(q, d, l, u); shot(q[0], q[1], max(q[2], 0.7f), tx, ty, tz, f, k) }
    /** you from the water, the fish before you; [low] 1: wider and lower, while the rod is laid down with the fish in the net */
    private fun portrait(k: Float, low: Float = 0f, small: Boolean = false) { val z = if (small) 1f else 0f; put(q, 0.20f + 0.16f * low, 0.40f, 1.27f - 0.20f * low); val a = q[0]; val b = q[1]; val c = q[2]; shotAt(1.92f + 0.28f * low - 0.05f * z, 0.50f - 0.05f * z, 1.50f + 0.10f * z, a, b, c + 0.12f * (1f - low), 42f + 10f * low , k) }
    /** over the water off the side fished from: the whole of you from the wheel to the gear */
    private fun wide(t: Float, sideK: Float) {
        scene(0)
        val mx = (seat[0] + deck.sx) / 2f; val my = (seat[1] + deck.sy) / 2f; val d = 3.4f + 0.5f * abs(seat[0] - deck.sx)
        shot(mx + 0.9f - 0.25f * t, my + d * sideK, deck.floor + 1.55f, lerp(bx, mx, 0.4f), lerp(by, my, 0.4f), deck.floor + 0.95f, 46f, 2.4f)
    }
    /** behind you and a little to the right, high enough to see over the shoulder: the whole of your upper body, the rod, and the water along [dir] (rad) */
    private fun behind(dir: Float, k: Float) {
        scene(1); val c = FishDeck.view(deckId); val dx = cos(dir); val dy = sin(dir)
        shot(deck.sx - dx * c[0] + dy * c[1], deck.sy - dy * c[0] - dx * c[1], fl + c[2], deck.sx + dx * 7f - dy * 0.5f, deck.sy + dy * 7f + dx * 0.5f, fl + c[2] - (7f + c[0]) * 0.17f, 56f, k)
    }
    /** from there after the float in the air, once the swing is over ([k] 0..1) */
    private fun followed(fl3: FloatArray, dir: Float, k: Float) { behind(dir, 3.2f); if (k > 0f) { val q0 = look[0]; val q1 = look[1]; val q2 = look[2]; val e0 = eye[0]; val e1 = eye[1]; val e2 = eye[2]; watching(fl3, dir, 0f, false); look[0] = lerp(q0, look[0], k); look[1] = lerp(q1, look[1], k); look[2] = lerp(q2, look[2], k); eye[0] = lerp(e0, eye[0], k); eye[1] = lerp(e1, eye[1], k); eye[2] = lerp(e2, eye[2], k); fov = lerp(56f, fov, k) } }
    /** you at the left of the picture and the float (or the fish) right of its middle: the farther it is the narrower the lens, so that it can always be read. [near] 0..1: drawn towards it */
    private fun watching(fl3: FloatArray, out: Float, near: Float, own: Boolean = true) {
        if (own) scene(1); close += (near - close) * min(1f, step * 1.8f)
        val c = FishDeck.view(deckId); val ox = fl3[0] - deck.sx; val oy = fl3[1] - deck.sy; val d = hypot2(ox, oy)
        val dir = out + wrap(atan2(oy, ox) - out).coerceIn(-1.1f, 1.1f) * ramp(d, 1.5f, 4f); val dx = cos(dir); val dy = sin(dir)
        // a little further out to the side than for the cast, so that the body leaves the float free
        val bk = c[0] * (1f - 0.35f * close); val sd = c[1] * (1.12f - 0.15f * close); val ex = deck.sx - dx * bk + dy * sd; val ey = deck.sy - dy * bk - dx * sd; val ez = fl + c[2] - 0.12f * close
        val far = ramp(d, 4f, 20f); val fv = lerp(53f, 25f, far) - 6f * close * far
        // between the body and the float across; down so that the float is a little over the middle
        val ya = atan2(deck.sy - ey, deck.sx - ex); val yf = atan2(fl3[1] - ey, fl3[0] - ex); val w = wrap(yf - ya); val yaw = yf - w * lerp(0.42f, 0.16f, max(far * 0.8f, close * 0.6f))
        val pf = atan2(fl3[2] - ez, hypot2(fl3[0] - ex, fl3[1] - ey)); val pitch = lerp(pf, -0.16f, 0.30f * (1f - close * 0.5f)) + 0.05f
        shot(ex, ey, ez, ex + cos(yaw) * 5f, ey + sin(yaw) * 5f, ez + tan(pitch.coerceIn(-0.9f, 0.3f)) * 5f, fv, 2.4f)
    }
    private var close = 0f

    private fun px(i: Int) = if (i == 0) seat[0] + (if (deckId == "topa") 0.14f else 0.36f) else if (i > deck.path.size / 3) deck.sx else deck.path[(i - 1) * 3]
    private fun py(i: Int) = if (i == 0) seat[1] else if (i > deck.path.size / 3) deck.sy else deck.path[(i - 1) * 3 + 1]
    private fun pz(i: Int) = if (i == 0) deck.path[2] else if (i > deck.path.size / 3) deck.floor else deck.path[(i - 1) * 3 + 2]
    /** decks at different heights along the way: a foot finds the one or the other, never the air in between */
    private val decks: (Float, Float) -> Float = { x, y -> var best = 1e9f; var z = deck.floor
        for (i in 0..deck.path.size / 3) { val ax = px(i); val ay = py(i); val ux = px(i + 1) - ax; val uy = py(i + 1) - ay; val u = ((x - ax) * ux + (y - ay) * uy) / max(1e-4f, ux * ux + uy * uy); val f = u.coerceIn(0f, 1f); val d = hypot2(x - ax - ux * f, y - ay - uy * f)
            if (d < best) { best = d; z = if (f < 0.28f) pz(i) else pz(i + 1) } }
        z }
    /** the walk from the wheel to the fishing place, [k] 0..1; at its end you face [endYaw] */
    private fun walk(k: Float, endYaw: Float) {
        val p = deck.path; val n = p.size / 3
        fun way(i: Int) = atan2(py(i + 1) - py(i), px(i + 1) - px(i))
        // (a high step takes as long as a metre or two on the flat)
        fun cost(i: Int) = hypot2(px(i + 1) - px(i), py(i + 1) - py(i)) + 2.6f * max(0f, abs(pz(i + 1) - pz(i)) - 0.08f)
        var len = 0f; for (i in 0..n) len += cost(i)
        var d = k * len; var i = 0
        while (i < n) { val l = cost(i); if (d <= l) break; d -= l; i++ }
        val l = cost(i).coerceAtLeast(1e-3f); val u = (d / l).coerceIn(0f, 1f)
        // round the corners as you come to them, never on the spot; at both ends the way you sat and the way you will stand
        val dir = way(i); var yaw = dir
        if (i > 0) yaw += wrap(way(i - 1) - dir) * 0.5f * (1f - ramp(u, 0f, 0.45f))
        if (i < n) yaw += wrap(way(i + 1) - dir) * 0.5f * ramp(u, 0.55f, 1f)
        yaw = lerpA(0f, yaw, ramp(k, 0f, 0.12f)); yaw = lerpA(yaw, endYaw, ramp(k, 0.80f, 1f))
        body(lerp(px(i), px(i + 1), u), lerp(py(i), py(i + 1), u), lerp(pz(i), pz(i + 1), ramp(u, 0f, 0.56f)), yaw); act.stance = 0.16f; act.ground = decks
    }

    /** [f] the session; [fl3] the float (or the fish on the line) in the boat's frame */
    fun update(dt: Float, f: Fishing, fl3: FloatArray, /** as it was so many seconds before now: a hurried frame is posed in small steps (core/SceneClock) */ late: Float = 0f) {
        this.late = late; clock += dt; step = dt; clipOn = false; deckId = f.deckId; if (dt > 0f) said(dt, f, fl3); recordings()
    }
    private var late = 0f
    private fun said(dt: Float, f: Fishing, fl3: FloatArray) {
        val p = f.phase; val t = max(0f, f.t - late); val out = f.side * PI2
        if (p != lastPhase) { e0 = elev; s0 = side; f0 = fwd; l0 = left; h0 = high; y0 = act.yaw; bend0 = act.bend; tw0 = act.twist; ln0 = act.lean; lastPhase = p }
        for (i in 0..2) { rest[i] = deck.rod[i]; restD[i] = deck.rod[i + 3] - deck.rod[i] }; unit(restD)
        leaning(f.side)
        // what isn't said below: hands free, lids as they lie, the net where it is
        act.left = null; act.right = null; act.reach = 0.30f; act.body = Act.Body.STAND; act.stance = 0.34f; act.stride = 0.10f; act.side = 0f; act.lookYaw = 0f; act.lookPitch = 0f
        slide = 0f; baitLid = 0f; iceLid = 0f; pinched = false; netHeld = false; fishShown = false; fishWag = 0f
        val n = deck.net; netP[0] = n[0] - cos(n[3]) * 0.75f; netP[1] = n[1] - sin(n[3]) * 0.75f; netP[2] = n[2] + 0.013f; netD[0] = cos(n[3]); netD[1] = sin(n[3]); netD[2] = 0f; netRoll = n[4]; hoopC[0] = n[0]; hoopC[1] = n[1]; hoopC[2] = n[2] + 0.02f; hoopL = REST_L; run { val c = cos(n[4]); val w = sin(n[4]); hoopN[0] = w * sin(n[3]); hoopN[1] = -w * cos(n[3]); hoopN[2] = c }
        val v = visit
        crate[0] = deck.ice[0]; crate[1] = deck.ice[1]; crate[2] = deck.ice[2] + 0.35f; crate[3] = facing(crate[0], crate[1]) - PI2
        val hl = haul; trapShown = false; roped = false
        if (hl != null && hl.busy) { up = true; stowed(); baited = false; bail = 0f; hookHangs(); hauling(hl, out, f.side); return }
        if (v != null && v.aboard) { up = true; stowed(); baited = false; bail = 0f; hookHangs(); if (v.home) reload(max(0f, v.homeT - late), v.side) else unload(max(0f, v.t - late), v.side); return }
        up = p > Fishing.Phase.READY
        when (p) {
            Fishing.Phase.FREE, Fishing.Phase.READY -> { sit(); stowed(); act.bend = 0f; act.twist = 0f; act.lean = 0f; baited = false; bail = 0f; elev = 1.05f; side = LEFTW; fwd = AHEAD; left = LEFT0; high = HOLD; hookHangs(); wide(0f, f.side) }
            Fishing.Phase.PREPARE -> prepare(t, out, f.side)
            Fishing.Phase.STANCE, Fishing.Phase.CHARGE -> stance(f, out)
            Fishing.Phase.FLIGHT -> whip(f, t, out, fl3)
            Fishing.Phase.WAIT, Fishing.Phase.BITE -> wait(f, t, out, fl3, dt)
            Fishing.Phase.FIGHT -> fight(f, out, fl3, dt)
            Fishing.Phase.LAND -> land(f, t, out, fl3)
            Fishing.Phase.CARD -> { standAt(out); stowed(); hookHangs(); trophy(f, 1f); portrait(3f, small = f.current?.let { it.cm / 100f < SMALL } == true) }
            Fishing.Phase.STOW -> stow(f, t, out)
            Fishing.Phase.REBAIT -> rebait(t, out, f.rodDown)
            Fishing.Phase.PACK -> pack(t, out, f.side)
        }
    }

    /** nobody's shins in the bait, the bucket or the ice at (x, y), or no nearer to them than at (x0, y0) */
    private fun free(x: Float, y: Float, r: Float, x0: Float, y0: Float): Boolean { for (b in arrayOf(deck.bucket, deck.ice)) { val d = hypot2(x - b[0], y - b[1]); if (d < r && d < hypot2(x0 - b[0], y0 - b[1]) - 0.02f) return false }; return true }
    /** against the gunwale, to your left, its butt on the floor: within the left hand's reach without letting go of the net */
    private fun leaning(sd: Float) { val e = FishDeck.side(deckId); var o = -0.46f; for (c in LEANS) { o = c; if (free(deck.sx + c * sd, (e[1] - 0.13f) * sd, 0.30f, 99f, 99f)) break }; rest[0] = deck.sx + o * sd; rest[1] = (e[1] - 0.13f) * sd; rest[2] = deck.floor + 0.27f; restD[0] = -0.16f * sd; restD[1] = 0.10f * sd; restD[2] = 0.98f; unit(restD) }
    // ---- hand over hand
    private val hr = grip(0.012f); private val hl0 = grip(0.012f); private val tl = grip(0.012f, Grip.Kind.HOOK); private val tr = grip(0.012f, Grip.Kind.HOOK)
    private fun mid(a: Float, b: Float, k: Float) = lerp(a, b, k)
    /** a hand on the rope: [k] 0 stretched out over the rail .. 1 in at the hip; [free]: on its way back, higher, letting go */
    private fun onRope(g: Grip, s: Float, k: Float, free: Float) { put(q, mid(0.62f, 0.30f, k) + room, s * mid(0.05f, 0.21f, k), mid(1.00f, 1.00f, k) + 0.13f * free); g.p[0] = q[0]; g.p[1] = q[1]; g.p[2] = q[2]; /* the forearm comes from its own side: the fist lies slantwise on the rope, the thumb inwards */ g.axis[0] = fx * 0.66f + fy * s * 0.70f; g.axis[1] = fy * 0.66f - fx * s * 0.70f; g.axis[2] = -0.22f + 0.30f * k; unit(g.axis); g.back[0] = -fy * -s * 0.55f; g.back[1] = fx * -s * 0.55f; g.back[2] = 0.85f; val d = g.back[0] * g.axis[0] + g.back[1] * g.axis[1] + g.back[2] * g.axis[2]; for (i in 0..2) g.back[i] -= g.axis[i] * d; unit(g.back) }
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
        if (t > 2.9f) stepTo(rest[0], rest[1], bump(t, 2.9f, 3.6f, 3.9f, 4.8f), if (t > 9.6f) out else lerpA(rx, out, ramp(t, 4.1f, 5.2f)))
        // down for the rod with both hands, up with it
        act.bend = 0f; act.lookPitch = 0.30f * bump(t, 5.0f, 5.4f, 6.0f, 6.6f)
        elev = lerp(1.05f, STANCE_E, ramp(t, 9.8f, 11.2f)); side = LEFTW; fwd = AHEAD; left = LEFT0; high = HOLD
        fromRest(ramp(t, 3.7f, 4.8f))
        if (t > 3.3f) { act.reach = 0.35f; leftOnRod() }
        // the bait: out of the box in two fingers, then threaded on the hook up close
        box(t, 5.0f); thread(t, 6.8f, 8.2f); baited = t > 7.7f
        // the reel: a turn of the handle back and forth, then the bail goes over with a click
        if (t in 8.3f..9.3f) { val a = 0.9f * sin((t - 8.3f) * 6.2832f); crank = if (a < 0f) a + 6.2831855f else a; rotor = crank; rightOnKnob() }
        else if (t in 9.3f..9.8f) { put(q, 0.36f, -0.06f, HOLD - 0.06f); set(pin, q, rodD, fx, fy, 0.4f); act.right = pin }
        else if (t > 9.8f) { rightOnFore(); act.stance = 0.42f }
        bail = ramp(t, 9.45f, 9.6f)
        val b = deck.bait
        when {
            t < 2.6f -> wide(t, sd)
            t < 5.4f -> { val c = cos(out); val s = sin(out); shotOf(deck.sx + c * 2.1f - s * 0.9f, deck.sy + s * 2.1f + c * 0.9f, deck.floor + 1.5f, lerp(bx, rodP[0], 0.3f), lerp(by, rodP[1], 0.3f), deck.floor + 1.02f, 50f, 3.0f) }
            t < 6.8f -> { // up again with the fingers that hold the bait
                val k = ramp(t, 5.9f, 6.3f); shotAt(1.05f, 0.55f, 1.35f, pin.p[0], pin.p[1], pin.p[2] + 0.08f, 44f, 3.2f + 5f * k) }
            t < 8.4f -> shotAt(1.10f, -0.25f, 1.38f, lerp(hook[0], bx, 0.2f), lerp(hook[1], by, 0.2f), hook[2] - 0.02f, 42f, 3.6f)
            t < 9.8f -> shotAt(1.35f, -0.55f, 1.30f, lerp(rodP[0], bx, 0.3f), lerp(rodP[1], by, 0.3f), rodP[2], 44f, 3.2f)
            else -> behind(out, 3.0f)
        }
    }
    private val pocket = FloatArray(3); private val pend = FloatArray(3); private val pendV = FloatArray(3); private var pendAt = -9f
    /** the hook on its bit of line from the tip ring, a weight on a thread ([k] 1: drawn in to the hands while it is baited) */
    private fun hookHangs(k: Float = 0f) {
        val tx = rodP[0] + rodD[0] * RodBend.LEN; val ty = rodP[1] + rodD[1] * RodBend.LEN; val tz = rodP[2] + rodD[2] * RodBend.LEN; val len = 0.65f
        if (clock - pendAt > 0.2f || step <= 0f) { pend[0] = tx; pend[1] = ty; pend[2] = max(tz - len, deck.floor + 0.05f); pendV.fill(0f) }
        pendAt = clock; var left = step
        while (left > 1e-5f) { val h = min(left, 0.008f); left -= h; val dr = exp(-1.6f * h)
            val x0 = pend[0]; val y0 = pend[1]; val z0 = pend[2]; pendV[2] -= 9.81f * h
            for (i in 0..2) { pendV[i] *= dr; pend[i] += pendV[i] * h }
            val dx = pend[0] - tx; val dy = pend[1] - ty; val dz = pend[2] - tz; val d = sqrt(dx * dx + dy * dy + dz * dz); if (d > len) { val q = len / d; pend[0] = tx + dx * q; pend[1] = ty + dy * q; pend[2] = tz + dz * q }
            pend[2] = max(pend[2], deck.floor + 0.05f)
            pendV[0] = ((pend[0] - x0) / h).coerceIn(-25f, 25f); pendV[1] = ((pend[1] - y0) / h).coerceIn(-25f, 25f); pendV[2] = ((pend[2] - z0) / h).coerceIn(-25f, 25f) }
        put(hook, 0.38f, -0.16f, 1.20f); for (i in 0..2) hook[i] = lerp(pend[i], hook[i], k)
    }
    /** the right hand to the jacket's pocket and back up with a bait between two fingers, from [a] on */
    private fun box(t: Float, a: Float) {
        if (t < a || t > a + 1.9f) return
        val k = bump(t, a, a + 0.6f, a + 1.05f, a + 1.8f); val b = pocket; put(b, 0.11f + 0.4f * room, -0.235f - 0.45f * room, 0.93f)
        put(q, 0.38f + 0.4f * room, -0.16f, 1.20f)
        val dig = 0.012f * sin((t - a) * 26f) * bump(t, a + 0.6f, a + 0.7f, a + 1.0f, a + 1.1f)
        pin.p[0] = lerp(q[0], b[0] + dig, k); pin.p[1] = lerp(q[1], b[1] + dig, k); pin.p[2] = lerp(q[2], b[2], k)
        // (at the pocket the fingers point down, the back of the hand to the side; up here they point across)
        pin.axis[0] = fx; pin.axis[1] = fy; pin.axis[2] = -0.2f + 0.95f * k; unit(pin.axis); pin.back[0] = lerp(fx * 0.3f, fy + fx * 0.35f, k); pin.back[1] = lerp(fy * 0.3f, -fx + fy * 0.35f, k); pin.back[2] = 1f - 0.55f * k; unit(pin.back)
        act.right = pin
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
        pin.back[0] = fy * 0.7f - fx * 0.3f; pin.back[1] = -fx * 0.7f - fy * 0.3f; pin.back[2] = -0.5f; unit(pin.back)
        act.right = pin; act.lookPitch = 0.35f; act.reach = 0.2f
        if (u < 0.62f) { pinched = true; for (i in 0..2) pinch[i] = pin.p[i] }
    }
    private fun rebait(t0: Float, out: Float, down: Boolean) {
        // after a fish the rod lies in the boat: pick it up first
        val t = if (down) t0 - PICK_S else t0; val rx = facing(rest[0], rest[1]); val bz = facing(deck.bait[0], deck.bait[1])
        if (down) {
            val lead = bump(t0, 0.05f, 0.7f, 0.8f, 1.4f); val yaw = lerpA(y0, out, ramp(t0, 0.1f, 1.3f))
            if (iced) stepTo(deck.ice[0], deck.ice[1], 1f - ramp(t0, 0.05f, 1.4f), yaw, ICE_GAP) else standAt(yaw)
            act.twist = lerp(tw0, 0f, ramp(t0, 0f, 0.4f)); act.lean = lerp(ln0, 0f, ramp(t0, 0f, 0.4f))
            elev = lerp(1.05f, STANCE_E, ramp(t, 2.5f, 3.3f)); side = LEFTW; fwd = AHEAD; left = LEFT0; high = HOLD; fromRest(ramp(t0, 1.65f, 2.5f))
            act.bend = 0f
            if (t0 > 1.15f) leftOnRod()
        } else {
            standAt(lerpA(y0, out, ramp(t, 0f, 0.6f)))
            act.twist = lerp(tw0, 0f, ramp(t, 0f, 0.4f)); act.lean = lerp(ln0, 0f, ramp(t, 0f, 0.4f))
            ease(1.05f, LEFTW, AHEAD, LEFT0, HOLD, ramp(t, 0f, 0.7f)); elev = lerp(elev, STANCE_E, ramp(t, 2.5f, 3.3f)); hold()
            act.bend = bend0 * (1f - ramp(t, 0f, 0.4f)); leftOnRod()
        }
        box(t, 0f); thread(t, 1.6f, 2.4f); baited = t > 2.1f
        bail = ramp(t, 2.6f, 2.75f); if (t > 2.5f) rightOnFore()
        // from the water, on you and the bait; then the cut to behind your shoulder
        if (t < 2.55f) { val k = ramp(t, 0.9f, 1.7f); val c = cos(out); val s = sin(out); shotOf(deck.sx + c * (2.0f - 0.75f * k) - s * 0.9f, deck.sy + s * (2.0f - 0.75f * k) + c * 0.9f, deck.floor + 1.55f, lerp(deck.sx, hook[0], 0.8f * k), lerp(deck.sy, hook[1], 0.8f * k), lerp(deck.floor + 0.95f, hook[2], k), lerp(50f, 34f, k), 3f) }
        else behind(out, 3f)
    }
    private fun shotOf(ex: Float, ey: Float, ez: Float, tx: Float, ty: Float, tz: Float, f: Float, k: Float) { scene(4); shot(ex, ey, ez, tx, ty, tz, f, k) }

    // ---- the cast, the wait and the fight: the owner's two recordings (core/RodTrack, core/Mocap), whole bodies
    private val rk = FloatArray(RodTrack.N); private var clip: Mocap.Clip? = null; private var clipT = 0f; private var clipW = 0f; private var clipOn = false
    /** the rod when the recording it follows changed, and how far it is from there (0..1) */
    private val fromP = FloatArray(3); private val fromD = FloatArray(3); private val fromU = FloatArray(3); private var joinK = 1f; private var joinFor: Any? = null; private var step = 0f; private var wound = 0f
    /** the legs of whoever fishes (m): the recording is in leg lengths */
    var legs = 0.885f
    /** how much further out than the recording's slim figure this person must hold things (m): their belly and their jacket (BodyRig.belly) */
    var room = 0f
    private fun join(what: Any?) { if (what !== joinFor) { joinFor = what; joinK = 0f; rodP.copyInto(fromP); rodD.copyInto(fromD); rodU.copyInto(fromU) } }
    private fun joined(secs: Float) { if (joinK >= 1f) return; joinK = min(1f, joinK + step / secs); val k = sm(joinK); for (i in 0..2) { rodP[i] = lerp(fromP[i], rodP[i], k); rodD[i] = lerp(fromD[i], rodD[i], k); rodU[i] = lerp(fromU[i], rodU[i], k) }; square() }
    private fun play(name: String, t: Float) { Mocap.clip(name)?.let { clip = it; clipT = t; clipOn = true } }
    /** the rod where the recorded hands have it at [t]; leaves [rk] */
    private fun recorded(r: RodTrack, t: Float, loop: Boolean) {
        r.at(t, loop, rk); put(rodP, rk[0] * legs + room, rk[1] * legs - 0.05f, rk[2] * legs)
        for (k in 0..1) { val o = if (k == 0) rodD else rodU; val a = 3 + k * 3; o[0] = fx * rk[a] - fy * rk[a + 1]; o[1] = fy * rk[a] + fx * rk[a + 1]; o[2] = rk[a + 2] }
        // the recording had a short stick: this rod's tip stays over the gunwale and whatever stands in the boat
        val low = (max(FishDeck.side(deckId)[2], deck.floor + 0.75f) + 0.12f - rodP[2]) / RodBend.LEN
        if (rodD[2] < low + 0.12f) { val z = low + 0.12f * exp((rodD[2] - low - 0.12f) / 0.12f); val h = hypot2(rodD[0], rodD[1]).coerceAtLeast(1e-3f); val w = sqrt(max(0f, 1f - z * z)) / h; rodD[0] *= w; rodD[1] *= w; rodD[2] = z }
        square()
    }
    /** the two hands as recorded: both on the grip, or the right one on the handle */
    private fun hands(two: Float) { leftOnRod(); if (two > 0.5f) rightOnFore() else rightOnKnob() }
    private fun idling() { val r = RodTrack.idle; play("f_idle", clock); act.stance = 0.23f; act.stride = 0.33f; act.bend = 0f; act.twist = 0f; act.lean = 0f; if (r != null) recorded(r, clock, true) else { ease(STANCE_E, LEFTW, AHEAD, LEFT0, HOLD, 1f); hold(); rk[9] = 1f } }
    private fun casting(t: Float) { val r = RodTrack.cast; play("f_cast", t); act.stance = 0.23f; act.stride = 0.33f; act.bend = 0f; act.twist = 0f; act.lean = 0f; if (r != null) recorded(r, t, false) else { ease(STANCE_E, LEFTW, AHEAD, LEFT0, HOLD, 1f); hold(); rk[9] = 1f } }
    /** what the next movement takes over from: elev, side ... as the rod now is */
    private fun keepHold() { elev = asin(rodD[2].coerceIn(-1f, 1f)); side = wrap(atan2(rodD[1], rodD[0]) - act.yaw); val dx = rodP[0] - bx; val dy = rodP[1] - by; fwd = dx * fx + dy * fy - room; left = dy * fx - dx * fy; high = rodP[2] - fl }
    private fun stance(f: Fishing, out: Float) {
        val ch = f.phase == Fishing.Phase.CHARGE; val aim = f.aim.coerceIn(-Fishing.AIM, Fishing.AIM); val k = if (ch) min(1f, f.t * 5f) else ramp(f.t, 0f, 0.6f)
        standAt(lerpA(y0, out + aim * 0.85f, k))
        if (ch) { casting(f.castT); join(RodTrack.cast) } else { idling(); join(RodTrack.idle) }
        joined(if (ch) 0.18f else 0.5f); hands(1f); bail = 1f; baited = true; act.lookPitch = 0.05f; hookHangs(); keepHold()
        behind(out + aim, 3.2f)
    }
    private fun whip(f: Fishing, t: Float, out: Float, fl3: FloatArray) {
        standAt(out + f.aim.coerceIn(-Fishing.AIM, Fishing.AIM) * 0.85f); act.reach = 0.25f
        casting(f.castT); joined(0.18f); hands(rk[9]); bail = 1f
        if (t < f.whipS) hookHangs() else for (i in 0..2) hook[i] = fl3[i]
        keepHold(); followed(fl3, out + f.aim, ramp(t, f.whipS + 0.55f, f.whipS + 1.9f))
    }
    private fun wait(f: Fishing, t: Float, out: Float, fl3: FloatArray, dt: Float) {
        val a = wrap(atan2(fl3[1] - deck.sy, fl3[0] - deck.sx) - out).coerceIn(-1.1f, 1.1f); val k = if (f.phase == Fishing.Phase.WAIT) ramp(t, 0f, 0.9f) else 1f
        standAt(lerpA(y0, out + a * 0.9f, k)); act.lookPitch = 0.10f; val biting = f.phase == Fishing.Phase.BITE; act.reach = 0.32f
        if (f.castT < RodTrack.END && !biting) {
            casting(f.castT); joinFor = RodTrack.cast
            // the handle goes round with the recorded hand; the bail snaps shut as it takes it
            val c = rk[10]; if (c > wound) turn(c - wound); wound = c; hands(rk[9]); bail = 1f - ramp(f.castT, RodTrack.WIND - 0.12f, RodTrack.WIND)
        } else {
            idling(); join(RodTrack.idle); joined(0.55f); hands(1f); bail = 0f; wound = 0f
            // a fish at the bait: the body wakes, leans towards it
            act.clipLean += ((if (biting) 0.09f else 0f) - act.clipLean) * min(1f, dt * 6f)
        }
        for (i in 0..2) hook[i] = fl3[i]; keepHold(); watching(fl3, out, if (biting) 1f else 0f)
    }

    // ---- the fight
    private fun fight(f: Fishing, out: Float, fl3: FloatArray, dt: Float) {
        val g = f.fight.gauge.coerceIn(0f, 1.1f); val a = wrap(atan2(fl3[1] - deck.sy, fl3[0] - deck.sx) - out).coerceIn(-1.2f, 1.2f)
        val yank = bump(f.t, 0f, 0.14f, 0.45f, 1.0f); val jump = if (f.fight.move == FishFight.Move.JUMP) 1f else 0f; val big = (f.hookedCm / 60f).coerceIn(0.25f, 1.3f)
        standAt(act.yaw + wrap(out + a * 0.8f + f.rod * 0.22f - act.yaw) * min(1f, dt * 4f))
        // the strike throws the rod up; then it is held high, lower when the fish jumps, over to the side it is steered to
        val e = 0.98f + 0.30f * yank - 0.38f * jump - 0.10f * abs(f.rod) - 0.12f * (g - 0.5f); val k = min(1f, dt * 7f)
        elev += (e - elev) * min(1f, dt * (if (f.t < 0.5f) 16f else 6f)); side += (0.12f + f.rod * 0.85f - side) * k
        fwd += (0.33f - fwd) * k; left += (0.02f + 0.06f * f.rod - left) * k; high += (HOLD + 0.10f * yank + 0.03f * g - high) * k; hold(); joinFor = this
        // the whole body against it: back on the heels, hips lower, the shoulders with the rod; a heavy one more, and it shakes
        play("f_idle", clock); act.stance = 0.23f; act.stride = 0.33f; act.bend = 0f; act.twist = 0f; act.lean = 0f
        val shake = if (f.fight.move == FishFight.Move.THRASH) 0.018f * sin(clock * 23f) * big else 0f
        act.clipLean += ((-0.04f - 0.18f * g * big - 0.16f * yank + 0.16f * jump) + shake - act.clipLean) * k; act.clipTwist += (f.rod * 0.30f - act.clipTwist) * k; act.clipLow += ((0.02f + 0.07f * g * big) - act.clipLow) * k; act.clipSide += (-0.10f * f.rod * g - act.clipSide) * k; act.lookPitch = 0.10f
        // the handle turns with the winding; when the fish takes line only the spool shivers under the drag
        if (f.reeling) turn(dt * (5.5f + 5f * (1f - g).coerceIn(0f, 1f))) else if (f.fight.drag) spool = 0.002f * sin(clock * 90f)
        bail = 0f; act.reach = 0.12f
        leftOnRod(); rightOnKnob(); for (i in 0..2) hook[i] = fl3[i]
        watching(fl3, out, 0.35f)
    }
    /** once every branch has said its part: the recording comes in and goes out over half a second, never in one frame */
    private fun recordings() {
        clipW = (clipW + (if (clipOn) step else -step) / 0.45f).coerceIn(0f, 1f); if (!clipOn && clipW <= 0f) clip = null
        val k = sm(clipW); act.clip = clip; act.clipT = clipT; act.clipLegs = k; act.clipBack = k; act.clipHead = 0.55f; act.clipMirror = false
        if (!clipOn) { val r = exp(-step * 6f); act.clipLean *= r; act.clipSide *= r; act.clipTwist *= r; act.clipLow *= r }
    }

    // ---- the net: the rod high in the left hand, the net in the right (core/Landing says where the hoop is); the rod leaned
    // against the side, the fish out of the bag, the net put away
    /** the hoop: middle, opening (unit), the way the handle goes to it; how far the hand is from it. Drawn whenever the gear is */
    val hoopC = FloatArray(3); val hoopN = floatArrayOf(0f, 0f, 1f)
    var hoopL = 0.62f; private set
    private var lowNow = 0f; private val bag = FloatArray(3); private val handR = FloatArray(3)
    private fun land(f: Fishing, t: Float, out: Float, fl3: FloatArray) {
        val l = f.landing; val s = l.sim; val sd = f.side; val st = l.step; val q0 = l.t; val go = ramp(t, 0f, 0.8f); val aim = st.ordinal <= Landing.Step.BACK.ordinal
        // up against the side; down again to where the net is kept, once the fish is out of it
        val home = 0f
        // a step to the net's grip where it lies, and back
        val near = 0f
        val gx = deck.net[0] - cos(deck.net[3]) * REST_L; val bx0 = lerp(deck.sx, l.standX, go); val by0 = lerp(deck.sy, l.standO * sd, go * (1f - home)); val gy = (deck.net[1] - sin(deck.net[3]) * REST_L).let { if (it * sd > by0 * sd) by0 else it }; val gd = hypot2(gx - bx0, gy - by0); var gs = (gd - 0.46f).coerceIn(0f, 0.95f) * near / max(0.1f, gd); for (i in 0..11) { if (free(bx0 + (gx - bx0) * gs, by0 + (gy - by0) * gs, 0.46f, bx0, by0)) break; gs *= if (i > 8) 0f else 0.8f }
        body(bx0 + (gx - bx0) * gs, by0 + (gy - by0) * gs, deck.floor, lerpA(lerpA(y0, out, ramp(t, 0f, 0.6f)), atan2(gy - by0, gx - bx0), 0.5f * near)); act.stance = 0.27f; act.stride = 0.12f
        val taking = st == Landing.Step.TAKE || st == Landing.Step.STOW; val laid = if (st == Landing.Step.TAKE) ramp(q0, 0.20f, 1.0f) else if (st == Landing.Step.STOW) 1f else 0f
        // the rod up and out of the way, bent by the fish; then leaned
        val lift = if (st == Landing.Step.LIFT) sm(q0 / Landing.LIFT_S) else if (st.ordinal > Landing.Step.BACK.ordinal) 1f else 0f
        val lowTo = if (st == Landing.Step.FETCH) ramp(q0, Landing.PICK_S + 0.9f, Landing.PICK_S + 1.6f) else 1f - lift; if (t <= step * 1.5f) lowNow = 0f; lowNow += (lowTo - lowNow) * (1f - exp(-step * 7f)); val low = lowNow; val stoop = 0f
        val pull = l.strain; val down = low * ramp(t, 1.2f, 2.2f)
        ease(1.18f - 0.10f * down, 0.55f, 0.38f + 0.08f * down, 0.24f + 0.10f * down, HOLD + 0.16f - 0.34f * down, ramp(t, 0f, 0.7f)); fromRest(1f - laid)
        act.bend = max(max(bend0 * (1f - ramp(t, 0f, 0.5f)), stoop * reachDown(l.rest[2] - deck.floor)), 0.10f * low + 0.05f * pull) + home * reachDown(l.rest[2] - deck.floor) * (1f - ramp(q0, 2.1f, 2.5f)) * 0.75f
        act.lean = lerp(ln0, 0.08f * low - 0.12f * pull, ramp(t, 0f, 0.6f)); act.side = -0.06f * low + 0.05f * pull; act.twist = lerp(tw0, -0.14f * low, ramp(t, 0f, 0.5f)); act.lookPitch = 0.42f * low + 0.18f; act.lookYaw = -0.10f
        if (laid < 0.985f || st == Landing.Step.TAKE && q0 < 1.15f) { // the hand slides up the grip as the rod goes down
            for (i in 0..2) q[i] = rodP[i] + rodD[i] * HIGH * laid; val x = acrossX(); val y = acrossY(); val z = acrossZ(); set(lh, q, rodD, x + rodU[0] * 0.35f, y + rodU[1] * 0.35f, z + rodU[2] * 0.35f); act.left = lh }
        // the hand on the handle: where the arm likes to be, but the handle never through the gunwale
        hoopC[0] = l.c[0]; hoopC[1] = l.c[1] * sd; hoopC[2] = l.c[2]; hoopN[0] = l.n[0]; hoopN[1] = l.n[1] * sd; hoopN[2] = l.n[2]
        val e = FishDeck.side(deckId); val clearO = e[0] + 0.03f; l.room = room; l.hand = sd; var ho = l.standO + room + lerp(0.46f, 0.33f, max(pull, if (taking) 1f else 0f)); var hz = deck.floor + lerp(0.90f, if (taking) 1.20f else 1.06f, if (aim) 0f else 1f); val hx = l.standX + 0.20f * sd
        for (i in 0..7) { val u = ((clearO - ho) / (l.c[1] - ho)).let { if (it.isFinite()) it else 0f }; if (l.c[1] <= clearO || u <= 0f || u >= 1f) break; val z = hz + (l.c[2] - hz) * u; if (z > e[2] + 0.07f) break; hz += 0.06f; ho += 0.035f }
        // (it moves as an arm does: never from one place to another in a frame)
        val hk = if (t <= step * 1.5f) 1f else 1f - exp(-step * 9f); handR[0] += (hx - handR[0]) * hk; handR[1] += (ho * sd - handR[1]) * hk; handR[2] += (hz - handR[2]) * hk
        var dx = hoopC[0] - handR[0]; var dy = hoopC[1] - handR[1]; var dz = hoopC[2] - handR[2]; var dl = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-3f); hoopL = dl.coerceIn(s.r + 0.30f, 2.1f)
        // where it is kept it lies its own way, folded in
        val kept = if (st == Landing.Step.STOW) 1f else 0f; val n = deck.net; if (kept > 0f) { dx = lerp(dx / dl, cos(n[3]), kept); dy = lerp(dy / dl, sin(n[3]), kept); dz = lerp(dz / dl, 0f, kept); dl = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-3f); hoopL = lerp(hoopL, REST_L, kept); val c = cos(n[4]); val w = sin(n[4]); hoopN[0] = lerp(hoopN[0], w * sin(n[3]), kept); hoopN[1] = lerp(hoopN[1], -w * cos(n[3]), kept); hoopN[2] = lerp(hoopN[2], c, kept); unit(hoopN) }
        netD[0] = dx / dl; netD[1] = dy / dl; netD[2] = dz / dl; for (i in 0..2) netP[i] = hoopC[i] - netD[i] * hoopL
        netHeld = st != Landing.Step.STOW
        // leaning as far as that hand needs: the shoulder comes after it
        val far = hypot2(netP[0] - bx, netP[1] - by); if (netHeld) act.bend = min(0.95f, act.bend + ((far - 0.58f) * 1.1f).coerceIn(0f, 0.36f))
        if (netHeld) { set(net, netP, netD, fy, -fx, 1.5f); act.right = net; act.reach = 0.24f }
        // the line goes to its mouth as long as it is on the hook
        s.tip[0] = rodP[0] + rodD[0] * 2.45f; s.tip[1] = (rodP[1] + rodD[1] * 2.45f) * sd; s.tip[2] = rodP[2] + rodD[2] * 2.45f - 0.10f
        val g = s.fp; fishShown = s.fish; if (s.fish) { for (i in 0..2) bag[i] = g[6 + i] * 0.6f + g[9 + i] * 0.4f; bag[1] = bag[1] * sd; bag.copyInto(fishP); for (i in 0..2) fishD[i] = g[i] - g[6 + i]; fishD[1] *= sd; unit(fishD); fishRoll += ((if (s.inside) 1.25f else 0.35f + 0.95f * (1f - s.push / 7f).coerceIn(0f, 1f)) - fishRoll) * min(1f, step * 3f); fishWag = 0.15f + 0.9f * s.wild; bendOf(g, sd) }
        // out of the bag: the left hand in under it, up through the opening, in before you
        if (taking) { val k = if (st == Landing.Step.STOW) 1f else ramp(q0, Landing.TAKE_AT, Landing.TAKE_S); val dip = if (st == Landing.Step.STOW) 1f else ramp(q0, 1.15f, Landing.TAKE_AT - 0.05f)
            val into = dip * (1f - k); act.bend = max(act.bend, into * min(0.22f, reachDown(bag[2] - deck.floor + 0.10f)))
            act.lean += 0.14f * into; act.side += 0.10f * into
            if (dip > 0f) { fishShown = true; val px = bag[0]; val py = bag[1]; val pz = bag[2]
                if (k <= 0f) { set(palm2, floatArrayOf(px, py, pz - 0.02f), floatArrayOf(-fy, fx, 0f), fx * 0.2f, fy * 0.2f, -1f); act.left = palm2; act.reach = 0.42f }
                else { val b0 = atan2(fishD[1], fishD[0]); val d2 = fishD[2]; val r0 = fishRoll; held(f, k, 1f); val hiX = hoopC[0]; val hiY = hoopC[1]; val hiZ = hoopC[2] + 0.16f; val u = 1f - k
                    for (i in 0..2) { val m = if (i == 0) hiX else if (i == 1) hiY else hiZ; val a0 = if (i == 0) px else if (i == 1) py else pz; fishP[i] = a0 * u * u + 2f * u * k * m + fishP[i] * k * k }
                    val b = b0 + wrap(atan2(fishD[1], fishD[0]) - b0) * k; fishD[2] = lerp(d2, fishD[2], k); fishD[0] = cos(b); fishD[1] = sin(b); unit(fishD); fishRoll = lerp(r0, fishRoll, k); for (i in 0..1) fishBend[i] *= 1f - k; one(f) } } }
        // the net put away, the other hand comes to the fish
        if (st == Landing.Step.STOW) { trophy(f, 1f, 1f - ramp(q0, 0.05f, 0.7f)); act.reach = 0.45f }
        baited = false; for (i in 0..2) hook[i] = if (s.hooked) (if (i == 1) g[1] * sd else g[i]) else rodP[i] + rodD[i] * 2.45f
        // from the bow side of you, over the water: rod, line, fish and net all in it; then you and your fish
        val c = cos(out); val w = sin(out); val m = if (taking) ramp(if (st == Landing.Step.STOW) 3f + q0 else q0, 0.8f, 3.2f) else 0f
        // half way between you and what goes on in the water: the hoop, and the fish a little less
        val fw = if (st == Landing.Step.FETCH) 1f - 0.55f * ramp(q0, 1.4f, 2.3f) else 0.45f
        val wx = lerp(l.c[0], if (s.fish) g[6] else l.c[0], fw); val wo = lerp(l.c[1], if (s.fish) g[7] else l.c[1], fw); val wz = lerp(l.c[2], 0f, 0.3f); val z0 = lerp(fl + 1.25f, wz, 0.56f)
        if (st != Landing.Step.STOW) shotOf(l.standX + lerp(2.15f, 1.05f, m), (l.standO + lerp(2.60f, 1.75f, m)) * sd, max(1.15f, fl + lerp(1.45f, 1.25f, m)), lerp(lerp(l.standX, wx, 0.62f), l.standX + 0.05f, m), lerp(lerp(l.standO, wo, 0.62f), l.standO + 0.40f, m) * sd, lerp(z0, fl + 1.12f, m), lerp(if (st == Landing.Step.FETCH) 72f - 4f * ramp(q0, 1.4f, 2.4f) else 62f, 48f, m), 3.6f)
        else portrait(2.2f, 0f)
        if (abs(c) + abs(w) == 0f) return
    }
    /** how the fish on the short line, or in the bag, is bent: to its side and upwards, at the tail, in body lengths */
    val fishBend = FloatArray(2)
    private fun bendOf(g: FloatArray, sd: Float) {
        // the tail against the straight continuation of the front half
        val n = (NetSim.F - 1) * 3; val dx = fishD[0]; val dy = fishD[1]; val dz = fishD[2]; val h = hypot2(dx, dy).coerceAtLeast(1e-3f); val lx = -dy / h; val ly = dx / h; val ux = -dz * ly; val uy = dz * lx; val uz = dx * ly - dy * lx
        var l2 = 0f; for (i in 0 until NetSim.F - 1) { val a = i * 3; l2 += sqrt((g[a] - g[a + 3]).pow(2) + (g[a + 1] - g[a + 4]).pow(2) + (g[a + 2] - g[a + 5]).pow(2)) }; l2 = l2.coerceAtLeast(0.02f)
        val tx = g[n] - g[0] + dx * l2; val ty = (g[n + 1] - g[1]) * sd + dy * l2; val tz = g[n + 2] - g[2] + dz * l2; val a = (tx * lx + ty * ly) / l2; val b = (tx * ux + ty * uy + tz * uz) / l2; val c = cos(fishRoll); val s = sin(fishRoll); val k = min(1f, step * 12f)
        fishBend[0] += ((a * c + b * s).coerceIn(-0.6f, 0.6f) - fishBend[0]) * k; fishBend[1] += ((b * c - a * s).coerceIn(-0.6f, 0.6f) - fishBend[1]) * k
    }

    /** the fish as you hold it, at its real size: a small one in the hollow of one hand, near the eyes; a middling one on both palms, a big one with an arm's
     *  length between them and against the weight. [one]: the right hand is busy, the left has it alone */
    private fun held(f: Fishing, k: Float, alone: Float = 0f) {
        val sp = f.current?.sp ?: f.hooked; val len = (f.current?.cm ?: f.hookedCm) / 100f; val way = if (sp?.shape == "flat") -1f else 1f; val small = len < SMALL; val heavy = ((len - 0.45f) / 0.4f).coerceIn(0f, 1f)
        val a = if (small) 0.40f else 0.43f + 0.05f * k - 0.05f * heavy; put(fishP, (if (small) a else a - 0.06f * alone) + room + 0.015f, if (small) 0.06f else 0.10f * alone, (if (small) 1.13f else 1.12f - 0.06f * heavy) - 0.62f * act.bend * alone + 0.010f * sin(clock * 1.1f))
        fishD[0] = fy * way; fishD[1] = -fx * way; fishD[2] = if (small) 0.02f else 0.08f; unit(fishD); fishRoll = (if (small) 0.55f else 0.18f) + 0.05f * sin(clock * 0.8f); fishShown = true
        fishWag = 0.10f + 1.75f * max(0f, sin(clock * 0.7f) - 0.8f) * abs(sin(clock * 17f))
    }
    private fun one(f: Fishing) { val len = (f.current?.cm ?: f.hookedCm) / 100f; val th = Landing.girth((f.current?.sp ?: f.hooked)?.shape ?: "fish") * len
        if (len < SMALL) cupped(th) else { q[0] = fishP[0]; q[1] = fishP[1]; q[2] = fishP[2] - th * 0.95f; ax[0] = -fy; ax[1] = fx; ax[2] = 0f; set(palm2, q, ax, fx * 0.25f, fy * 0.25f, -1f); act.left = palm2 } }
    /** one palm up under it, the fingers a little round it */
    private fun cupped(th: Float) { q[0] = fishP[0] - fx * 0.012f; q[1] = fishP[1] - fy * 0.012f; q[2] = fishP[2] - th - 0.004f; ax[0] = -fy * 0.75f + fx * 0.66f; ax[1] = fx * 0.75f + fy * 0.66f; ax[2] = 0f; set(palm2, q, ax, 0f, 0f, -1f); act.left = palm2 }
    /** held out to the lens: head to your right hand (a flatfish to your left: its eyes are on the other flank) */
    private fun trophy(f: Fishing, k: Float, alone: Float = 0f) {
        val len = (f.current?.cm ?: f.hookedCm) / 100f; held(f, k, alone); for (i in 0..1) fishBend[i] *= exp(-step * 5f); val heavy = ((len - 0.45f) / 0.4f).coerceIn(0f, 1f)
        act.bend *= 1f - k * (1f - alone); act.lean = lerp(act.lean, 0.03f - 0.10f * heavy, k * (1f - alone)); act.lookPitch = if (len < SMALL) 0.30f else 0.12f; act.twist *= 1f - k; act.reach = 0.35f
        if (k > 0.25f) { val th = Landing.girth((f.current?.sp ?: f.hooked)?.shape ?: "fish") * len; if (len < SMALL) cupped(th) else palms((len * (0.24f + 0.05f * heavy)).coerceIn(0.075f, 0.25f), th * 0.95f) }
    }
    /** right and left palm up under what lies at fishP, [apart] from its middle, [below] it */
    private fun palms(apart: Float, below: Float) {
        // to your right, level
        val rx = fy; val ry = -fx; val z = fishP[2] - below
        q[0] = fishP[0] + rx * apart; q[1] = fishP[1] + ry * apart; q[2] = z; ax[0] = rx; ax[1] = ry; ax[2] = 0f; set(palm, q, ax, fx * 0.25f, fy * 0.25f, -1f); act.right = palm
        q[0] = fishP[0] - rx * apart; q[1] = fishP[1] - ry * apart; ax[0] = -rx; ax[1] = -ry; set(palm2, q, ax, fx * 0.25f, fy * 0.25f, -1f); act.left = palm2
    }
    private val ax = FloatArray(3)
    private var iced = false
    /** down on one knee and up again, recorded: from t = 0, [stay] s down there. False before and after */
    private fun kneel(t: Float, stay: Float): Boolean {
        if (t < 0f || t > KNEEL_DOWN + stay + KNEEL_UP) return false
        if (t < KNEEL_DOWN + stay) play("kneeling", 0.35f + min(t, KNEEL_DOWN)) else play("rising", 0.10f + t - KNEEL_DOWN - stay)
        return true
    }
    private fun both(f: Fishing) { val len = (f.current?.cm ?: f.hookedCm) / 100f; val th = Landing.girth((f.current?.sp ?: f.hooked)?.shape ?: "fish") * len; if (len < SMALL) { cupped(th); act.right = null } else palms((len * 0.22f).coerceIn(0.075f, 0.115f), th * 0.95f) }
    private fun stow(f: Fishing, t: Float, out: Float) {
        val i = deck.ice
        iced = f.kept; if (f.kept) stepTo(i[0], i[1], ramp(t, 0.05f, 0.85f), lerpA(out, facing(i[0], i[1]), ramp(t, 0f, 0.7f)), ICE_GAP) else standAt(out)
        stowed(); hookHangs(); trophy(f, 1f)
        if (f.kept) {
            // round to the ice box, the lid up, the fish laid on the ice, the lid down
            iceLid = bump(t, 0.5f, 1.1f, 3.1f, 3.7f); val k = ramp(t, 1.7f, 2.7f)
            act.bend = 0f; kneel(t - 0.75f, 0.55f)
            for (n in 0..2) fishP[n] = lerp(fishP[n], if (n == 2) i[2] + 0.17f else i[n], k)
            val b0 = atan2(fishD[1], fishD[0]); val b = b0 + wrap(i[3] - b0) * k; fishD[2] = lerp(fishD[2], 0f, k); fishD[0] = cos(b); fishD[1] = sin(b); unit(fishD); fishRoll = lerp(fishRoll, 1.45f, k); fishWag *= 1f - k
            fishShown = t < 3.5f
            // (it slides off the hands the last bit of the way: an arm only goes so deep from one knee)
            if (t < 2.32f) { val z = fishP[2]; fishP[2] = max(z, deck.floor + 0.40f); both(f); fishP[2] = z } else { act.left = null; act.right = null }
            scene(5) // it stays where it is while you turn round to the box and back
            val a = facing(i[0], i[1]); val c = cos(a); val s = sin(a)
            shot(deck.sx + c * 1.45f - s * 1.05f, deck.sy + s * 1.45f + c * 1.05f, deck.floor + 1.6f, lerp(i[0], bx, 0.45f), lerp(i[1], by, 0.45f), i[2] + 0.68f, 54f, 3.4f)
        } else {
            // over the side, as low as the arms go; let go, a splash, a flick of the tail and it is gone
            val low = ramp(t, 0.1f, 1.1f); val fall = ((t - 1.25f) / 0.42f).coerceIn(0f, 1f); val gone = ramp(t, 1.6f, 2.4f); val hang = max(FishDeck.side(deckId)[2] + 0.06f, fl + 0.42f)
            act.bend = 0.70f * bump(t, 0.1f, 1.0f, 1.5f, 2.4f); act.stance = 0.46f; act.stride = 0.3f
            put(q, 0.60f + 0.50f * fall + 2.2f * gone, -0.4f * gone, 0f); fishP[0] = lerp(fishP[0], q[0], low); fishP[1] = lerp(fishP[1], q[1], low); fishP[2] = lerp(fishP[2], lerp(hang, -0.03f, fall * fall) - 0.7f * gone, low)
            val a = out - PI2 + 1.3f * gone; val e = lerp(fishD[2], -0.35f, gone); fishD[0] = cos(a); fishD[1] = sin(a); fishD[2] = e; unit(fishD)
            fishRoll = lerp(fishRoll, 0f, low); fishWag = 0.3f + 0.7f * gone; fishShown = t < 2.35f
            if (t < 1.25f) both(f) else { act.left = null; act.right = null }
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
    /** the empty crate down on the ice box, and back to the wheel */
    private fun reload(t: Float, sd: Float) {
        val i = deck.ice; val a = facing(i[0], i[1]); val near = 1f - ramp(t, 1.2f, 1.8f); standAt(a); stepTo(i[0], i[1], near, a)
        val k = 1f - ramp(t, 0.15f, 0.95f); act.bend = reachDown(crate[2] + 0.08f - deck.floor) * bump(t, 0.1f, 0.85f, 1.05f, 1.7f); act.lean = 0f; act.twist = 0f; act.lookPitch = 0.4f * near
        put(q, 0.37f, 0f, 0.88f); crate[0] = lerp(crate[0], q[0], k); crate[1] = lerp(crate[1], q[1], k); crate[2] = lerp(crate[2], q[2], k) + 0.05f * sin(PI.toFloat() * k)
        if (t < 1.1f) { val c = cos(crate[3]); val s = sin(crate[3]); val z = crate[2] + 0.075f
            q[0] = crate[0] + c * 0.262f; q[1] = crate[1] + s * 0.262f; q[2] = z; ax[0] = -s; ax[1] = c; ax[2] = 0f; set(palm3, q, ax, c, s, -0.3f); act.right = palm3
            q[0] = crate[0] - c * 0.262f; q[1] = crate[1] - s * 0.262f; set(palm4, q, ax, -c, -s, -0.3f); act.left = palm4 }
        if (t > 1.8f) { walk(1f - ramp(t, 2.0f, 3.6f), a); act.yaw = lerpA(act.yaw, act.yaw + 3.1f, bump(t, 1.8f, 2.4f, 3.1f, 3.6f)); if (t > 3.65f) sit() }
        wide(1f, -sd)
    }
    private fun pack(t: Float, out: Float, sd: Float) {
        val rx = facing(rest[0], rest[1])
        standAt(lerpA(y0, rx, ramp(t, 0f, 0.9f)))
        ease(1.05f, LEFTW, AHEAD, LEFT0, HOLD, ramp(t, 0f, 0.8f))
        act.twist = lerp(tw0, 0f, ramp(t, 0f, 0.4f)); act.lean = lerp(ln0, 0f, ramp(t, 0f, 0.4f))
        act.bend = max(bend0 * (1f - ramp(t, 0f, 0.4f)), 0f)
        fromRest(1f - ramp(t, 0.8f, 2.0f)); if (t < 2.1f) leftOnRod()
        hookHangs(); baited = false; bail = 0f
        // back the way you came, facing where you go, and down on the seat
        if (t > 2.4f) { walk(1f - ramp(t, 2.6f, 5.5f), rx); act.yaw = lerpA(act.yaw, act.yaw + 3.1f, bump(t, 2.4f, 3.05f, 5.0f, 5.5f)); if (t > 5.6f) sit() }
        wide(1f, sd)
    }
}
