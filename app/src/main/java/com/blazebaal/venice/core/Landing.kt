// The landing of a fish, as bodies that touch: the net's bag is a grid of knots that hangs, drags in the water and is stretched by
// what lies in it; the fish is a chain of round pieces with its own weight, that swims on a short line, is pushed by the hoop and
// cannot go through a cord. It is caught only if the hoop really comes up round it. The player aims the hoop and lifts it.
// Pure, no allocation in the per-frame calls. All in the boat's frame turned to the side fished from: x to the bow, o outwards from
// the keel, z up from the water (metres). core/Fishing runs it, core/FishStage puts the hands to it, render/NetArt draws it.
package com.blazebaal.venice.core

import kotlin.math.*

/** the knots of the bag and the pieces of the fish, moved together */
class NetSim {
    companion object {
        /** round the hoop, and down (the last row is drawn together in one ring at the bottom) */
        const val N = 16; const val M = 7; const val K = (M + 1) * N
        /** the fish: pieces from the mouth to the tail */
        const val F = 6
        private const val G = 9.81f; private const val H = 1f / 180f
    }
    /** the knots, row 0 on the hoop; the fish's pieces, 0 the mouth */
    val p = FloatArray(K * 3); private val q = FloatArray(K * 3); private val v = FloatArray(K * 3)
    val fp = FloatArray(F * 3); private val fq = FloatArray(F * 3); val fv = FloatArray(F * 3); val fr = FloatArray(F)
    /** the hoop: middle, the way out of its opening (unit), its radius; how deep the bag is */
    val c = FloatArray(3); val n = floatArrayOf(0f, 0f, 1f); var r = 0.25f; private set; var deep = 0.45f; private set
    private val c0 = FloatArray(3); private val n0 = floatArrayOf(0f, 0f, 1f); private var fresh = true; private var now = false
    private val ex = FloatArray(3); private val ey = FloatArray(3)
    var len = 0.3f; private set; var kg = 0.4f; private set
    /** the fish is in the bag; it is there at all; it hangs from the line at its mouth ([tip], as long as [line]) */
    var inside = false; var fish = false; var hooked = false; val tip = FloatArray(3); var line = 2f
    /** what it does by itself: where to (x, o, z), how hard; and how wild it thrashes */
    val goal = FloatArray(3); var push = 0f; var wild = 0f
    /** the hoop touched the fish this frame (how hard, m/s); the most a piece of the fish went into the mesh (m): the tests look */
    var bumped = 0f; var through = 0f; private set
    // what stands about: the gunwale (from .. to outwards, its top), the floor, the person (x, o, how thick)
    var rail0 = 0.7f; var rail1 = 0.95f; var railZ = 0.5f; var floor = 0.1f; var bodyX = 0f; var bodyO = 0.3f; var bodyR = 0.17f
    /** the net lies where it is kept: only the floor is under it */ var laid = false
    private var clock = 0f; private var ropeR = 0f; private var ropeD = 0f

    /** a net that suits a fish of [cm]: from a small one for the small fry to one a big bass fits in */
    fun size(cm: Float, kg: Float, girth: Float) {
        len = max(0.05f, cm / 100f); this.kg = kg; r = (0.15f + 0.30f * len).coerceIn(0.17f, 0.36f); deep = r * 1.75f
        // the thickest a third of the way back, thin at the tail
        for (i in 0 until F) { val u = i / (F - 1f); fr[i] = max(0.006f, len * girth * (if (u < 0.35f) 0.55f + 0.45f * u / 0.35f else 1f - 0.78f * ((u - 0.35f) / 0.65f).pow(1.3f))) }
        ropeR = 2f * r * sin(PI.toFloat() / N) * 1.04f; ropeD = deep / M * 1.10f; fresh = true
    }
    fun reset() { fresh = true; inside = false; isIn.fill(false); over.fill(false); bumped = 0f; through = 0f }
    private fun axes() {
        // across the opening: ex as near to the bow as it goes
        val d = n[0]; ex[0] = 1f - n[0] * d; ex[1] = -n[1] * d; ex[2] = -n[2] * d; val l = sqrt(ex[0] * ex[0] + ex[1] * ex[1] + ex[2] * ex[2]).coerceAtLeast(1e-4f); for (i in 0..2) ex[i] /= l
        ey[0] = n[1] * ex[2] - n[2] * ex[1]; ey[1] = n[2] * ex[0] - n[0] * ex[2]; ey[2] = n[0] * ex[1] - n[1] * ex[0]
    }
    private fun hoop(i: Int, o: FloatArray, a: Int) { val t = i * 2f * PI.toFloat() / N; val cs = cos(t) * r; val sn = sin(t) * r; for (k in 0..2) o[a + k] = c[k] + ex[k] * cs + ey[k] * sn }
    /** the bag as it would hang by itself, at rest */
    private fun drape() {
        axes()
        for (j in 0..M) { val u = j / M.toFloat(); val w = 1f - 0.86f * u * u; for (i in 0 until N) { val t = i * 2f * PI.toFloat() / N; val a = (j * N + i) * 3; for (k in 0..2) p[a + k] = c[k] + (ex[k] * cos(t) + ey[k] * sin(t)) * r * w - (if (k == 2) deep * u * 0.92f else 0f) } }
        p.copyInto(q); v.fill(0f); c.copyInto(c0); n.copyInto(n0); fresh = false
    }
    /** the fish put in the water, its mouth at (x, o, z), its body away from the boat */
    fun put(x: Float, o: Float, z: Float) { for (i in 0 until F) { val a = i * 3; fp[a] = x + 0.25f * len * i / F; fp[a + 1] = o + len * 0.9f * i / (F - 1f); fp[a + 2] = z }; fp.copyInto(fq); fv.fill(0f); fish = true }

    /** [dt] on, with the hoop now at [hc] opening towards [hn]; [water]: the surface's height here */
    fun update(dt: Float, hc: FloatArray, hn: FloatArray, water: Float) {
        bumped *= exp(-dt * 6f); if (fresh) { hc.copyInto(c); hn.copyInto(n); drape() }
        val steps = max(1, ceil(min(dt, 0.05f) / H).toInt()); val h = min(dt, 0.05f) / steps; if (h <= 0f) return
        val a = c0; val b = n0; c.copyInto(a); n.copyInto(b)
        for (s in 1..steps) { val k = s / steps.toFloat(); for (i in 0..2) { c[i] = a[i] + (hc[i] - a[i]) * k; n[i] = b[i] + (hn[i] - b[i]) * k }
            val l = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]); for (i in 0..2) n[i] /= l
            sub(h, water, (hc[0] - a[0]) / dt, (hc[1] - a[1]) / dt, (hc[2] - a[2]) / dt) }
    }
    private fun sub(h: Float, water: Float, hx: Float, ho: Float, hz: Float) {
        clock += h; axes(); p.copyInto(q)
        for (i in 0 until N) hoop(i, p, i * 3)
        for (i in N until K) { val a = i * 3; val wet = p[a + 2] < water; val d = exp(-h * (if (wet) 7f else 1.1f)); v[a + 2] -= G * h * (if (wet) 0.22f else 1f)
            for (k in 0..2) { v[a + k] *= d; p[a + k] += v[a + k] * h } }
        if (fish) swim(h, water)
        for (it in 0 until 9) {
            // cords: they pull, they don't push
            for (j in 0..M) { val row = j * N; val lim = ropeR * (1f - 0.80f * (j / M.toFloat()).let { it * it }) ; for (i in 0 until N) { if (j > 0) cord(row + i, row + (i + 1) % N, lim, 1f); if (j < M) cord(row + i, row + N + i, ropeD, 1f) } }
            if (fish) { spine(); if (hooked) tether(); touch(it == 8) }
        }
        if (fish) { crossed(); contain() }
        for (i in N until K) solid(p, i * 3, 0.004f)
        if (fish) for (i in 0 until F) solid(fp, i * 3, fr[i] * 0.8f)
        for (i in N * 3 until K * 3) v[i] = ((p[i] - q[i]) / h).coerceIn(-9f, 9f)
        // what pushes a body out of another doesn't throw it: no more than a metre a second or so is added at once
        if (fish) for (i in 0 until F * 3) { val w = (fp[i] - fq[i]) / h; fv[i] = (fv[i] + (w - fv[i]).coerceIn(-0.9f, 0.9f)).coerceIn(-7f, 7f) }
    }
    private fun cord(a0: Int, b0: Int, most: Float, k: Float) {
        val a = a0 * 3; val b = b0 * 3; val dx = p[b] - p[a]; val dy = p[b + 1] - p[a + 1]; val dz = p[b + 2] - p[a + 2]; val d2 = dx * dx + dy * dy + dz * dz; if (d2 <= most * most) return
        val d = sqrt(d2); val g = (d - most) / d * k; val wa = if (a0 < N) 0f else 1f; val s = wa + 1f; val fa = g * wa / s; val fb = g / s
        p[a] += dx * fa; p[a + 1] += dy * fa; p[a + 2] += dz * fa; p[b] -= dx * fb; p[b + 1] -= dy * fb; p[b + 2] -= dz * fb
    }
    // ---- the fish
    private fun swim(h: Float, water: Float) {
        fp.copyInto(fq); val hx = fp[0] - fp[3]; val ho = fp[1] - fp[4]; val hl = sqrt(hx * hx + ho * ho).coerceAtLeast(1e-3f); val sx = -ho / hl; val so = hx / hl
        val gx = goal[0] - fp[0]; val go = goal[1] - fp[1]; val gz = goal[2] - fp[2]; val gl = sqrt(gx * gx + go * go + gz * gz).coerceAtLeast(0.08f)
        for (i in 0 until F) { val a = i * 3; val wet = fp[a + 2] < water + fr[i] * 0.3f; val u = i / (F - 1f)
            if (wet) { val d = exp(-h * 3.2f); for (k in 0..2) fv[a + k] *= d; fv[a + 2] += (if (fp[a + 2] > water - fr[i] * 0.4f) -G * 0.5f else 0.10f) * h
                if (i < 2 && !inside) { fv[a] += gx / gl * push * h; fv[a + 1] += go / gl * push * h; fv[a + 2] += gz / gl * push * h } }
            else { val d = exp(-h * 0.5f); for (k in 0..2) fv[a + k] *= d; fv[a + 2] -= G * h }
            // it beats: head and tail against the middle
            val beat = wild * (if (inside) 17f else 34f) * len.pow(0.35f) * sin(clock * (if (inside) 21f else 17f) - u * 3.0f) * (abs(u - 0.45f) + 0.15f); fv[a] += sx * beat * h; fv[a + 1] += so * beat * h
            if (inside) fv[a + 2] += wild * 5f * max(0f, sin(clock * 9f + u)) * h * (if (wet) 0.3f else 1f)
            for (k in 0..2) fp[a + k] += fv[a + k] * h }
    }
    private fun spine() {
        val l = len * 0.90f / (F - 1)
        for (i in 0 until F - 1) { val a = i * 3; val b = a + 3; val dx = fp[b] - fp[a]; val dy = fp[b + 1] - fp[a + 1]; val dz = fp[b + 2] - fp[a + 2]; val d = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f); val g = (d - l) / d * 0.5f
            fp[a] += dx * g; fp[a + 1] += dy * g; fp[a + 2] += dz * g; fp[b] -= dx * g; fp[b + 1] -= dy * g; fp[b + 2] -= dz * g }
        // it bends, it doesn't fold
        for (i in 0 until F - 2) { val a = i * 3; val b = a + 6; val dx = fp[b] - fp[a]; val dy = fp[b + 1] - fp[a + 1]; val dz = fp[b + 2] - fp[a + 2]; val d = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f); val least = l * 1.84f; if (d >= least) continue; val g = (d - least) / d * 0.35f
            fp[a] += dx * g; fp[a + 1] += dy * g; fp[a + 2] += dz * g; fp[b] -= dx * g; fp[b + 1] -= dy * g; fp[b + 2] -= dz * g }
    }
    private fun tether() { val dx = fp[0] - tip[0]; val dy = fp[1] - tip[1]; val dz = fp[2] - tip[2]; val d = sqrt(dx * dx + dy * dy + dz * dz); if (d > line) { val g = max(line / d, 1f - 0.02f / d); fp[0] = tip[0] + dx * g; fp[1] = tip[1] + dy * g; fp[2] = tip[2] + dz * g } }
    /** each piece of the fish against the bag's faces and the hoop. In the bag it stays on its inner side, out of it on the outer */
    private fun touch(last: Boolean) {
        var most = 0f
        for (f in 0 until F) { val a = f * 3; val rr = fr[f]; now = isIn[f]
            if (!inside) { // the hoop: a ring as thick as a finger
                val dx = fp[a] - c[0]; val dy = fp[a + 1] - c[1]; val dz = fp[a + 2] - c[2]; val up = dx * n[0] + dy * n[1] + dz * n[2]; val fx = dx - n[0] * up; val fy = dy - n[1] * up; val fz = dz - n[2] * up; val fl = sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-4f)
                val ox = fl - r; val d = sqrt(ox * ox + up * up); val need = rr + 0.008f
                if (d < need && d > 1e-4f) { val g = need - d; val gx = fx / fl * ox / d + n[0] * up / d; val gy = fy / fl * ox / d + n[1] * up / d; val gz = fz / fl * ox / d + n[2] * up / d; fp[a] += gx * g; fp[a + 1] += gy * g; fp[a + 2] += gz * g; bumped = max(bumped, g * 60f) }
            }
            if (over[f]) continue
            for (j in 0 until M) for (i in 0 until N) { val i1 = (i + 1) % N; val k0 = (j * N + i) * 3
                // far from this face altogether?
                val ddx = p[k0] - fp[a]; val ddy = p[k0 + 1] - fp[a + 1]; val ddz = p[k0 + 2] - fp[a + 2]; val far = rr + 0.16f; if (ddx * ddx + ddy * ddy + ddz * ddz > far * far) continue
                val x = face(j * N + i, j * N + i1, (j + 1) * N + i, a, rr); val y = face(j * N + i1, (j + 1) * N + i1, (j + 1) * N + i, a, rr); if (last) most = max(most, max(x, y)) }
        }
        if (last) through = most
    }
    /** a face of the bag and a round piece of the fish: pushed apart, the fish little and the cords much. Returns how deep it was */
    private fun face(ia: Int, ib: Int, ic: Int, f: Int, rr: Float): Float {
        val a = ia * 3; val b = ib * 3; val d = ic * 3; val x1 = p[b] - p[a]; val y1 = p[b + 1] - p[a + 1]; val z1 = p[b + 2] - p[a + 2]; val x2 = p[d] - p[a]; val y2 = p[d + 1] - p[a + 1]; val z2 = p[d + 2] - p[a + 2]
        var nx = y1 * z2 - z1 * y2; var ny = z1 * x2 - x1 * z2; var nz = x1 * y2 - y1 * x2; val nl = sqrt(nx * nx + ny * ny + nz * nz); if (nl < 1e-8f) return 0f; nx /= nl; ny /= nl; nz /= nl
        // inwards: towards the bag's middle axis
        val px = fp[f] - p[a]; val py = fp[f + 1] - p[a + 1]; val pz = fp[f + 2] - p[a + 2]; var s = px * nx + py * ny + pz * nz
        val mx = c[0] - n[0] * deep * 0.45f - p[a]; val my = c[1] - n[1] * deep * 0.45f - p[a + 1]; val mz = c[2] - n[2] * deep * 0.45f - p[a + 2]; if (mx * nx + my * ny + mz * nz < 0f) { nx = -nx; ny = -ny; nz = -nz; s = -s }
        val sg = if (now) 1f else -1f; val dist = s * sg; if (dist > rr || dist < -0.09f) return 0f
        // over this face?
        val qx = px - nx * s; val qy = py - ny * s; val qz = pz - nz * s; val d00 = x1 * x1 + y1 * y1 + z1 * z1; val d01 = x1 * x2 + y1 * y2 + z1 * z2; val d11 = x2 * x2 + y2 * y2 + z2 * z2; val d20 = qx * x1 + qy * y1 + qz * z1; val d21 = qx * x2 + qy * y2 + qz * z2; val den = d00 * d11 - d01 * d01; if (abs(den) < 1e-12f) return 0f
        val u = (d11 * d20 - d01 * d21) / den; val w = (d00 * d21 - d01 * d20) / den; if (u < -0.12f || w < -0.12f || u + w > 1.12f) return 0f
        val g = (rr - dist) * sg; val fk = if (now) 0.30f else 0.55f; fp[f] += nx * g * fk; fp[f + 1] += ny * g * fk; fp[f + 2] += nz * g * fk
        val ca = (1f - u - w).coerceIn(0f, 1f); val cb = u.coerceIn(0f, 1f); val cc = w.coerceIn(0f, 1f); val den2 = ca * ca + cb * cb + cc * cc; val e = -g * (1f - fk) / max(0.2f, den2)
        if (ia >= N) { p[a] += nx * e * ca; p[a + 1] += ny * e * ca; p[a + 2] += nz * e * ca }; if (ib >= N) { p[b] += nx * e * cb; p[b + 1] += ny * e * cb; p[b + 2] += nz * e * cb }; if (ic >= N) { p[d] += nx * e * cc; p[d + 1] += ny * e * cc; p[d + 2] += nz * e * cc }
        return max(0f, -dist)
    }
    /** through the opening into the bag: most of the body past the hoop's plane, inside the ring. In the bag it can't be deeper or wider than the cords reach */
    private fun contain() {
        for (f in 0 until F) { if (!isIn[f]) continue; val a = f * 3; val dx = fp[a] - c[0]; val dy = fp[a + 1] - c[1]; val dz = fp[a + 2] - c[2]; val up = dx * n[0] + dy * n[1] + dz * n[2]; val fl = sqrt(max(0f, dx * dx + dy * dy + dz * dz - up * up))
            val lim = r * sqrt((1f - 0.80f * (-up / (deep * 1.15f)).coerceIn(0f, 1f).pow(2)).coerceAtLeast(0.05f)) * 1.08f - fr[f] * 0.5f
            if (up < 0f && fl > lim && lim > 0f) { val g = lim / fl; for (k in 0..2) { val ax = n[k] * up; val d = fp[a + k] - c[k] - ax; fp[a + k] = c[k] + ax + d * g } }
            val lo = -deep * 1.12f + fr[f]; if (up < lo) for (k in 0..2) fp[a + k] += n[k] * (lo - up)
            // it may lift its head out of the opening, not climb out of it
            val hi = 0.20f * r; if (inside && up > hi) { for (k in 0..2) fp[a + k] -= n[k] * (up - hi); if (fl > r * 0.8f) { val g = r * 0.8f / fl; for (k in 0..2) { val d = fp[a + k] - c[k] - n[k] * hi; fp[a + k] = c[k] + n[k] * hi + d * g } } } }
    }
    /** which pieces came in through the opening: from over the hoop's plane to under it inside the ring */
    private val isIn = BooleanArray(F); private val over = BooleanArray(F)
    private fun crossed() {
        var k = 0
        for (f in 0 until F) { val a = f * 3; val dx = fp[a] - c[0]; val dy = fp[a + 1] - c[1]; val dz = fp[a + 2] - c[2]; val up = dx * n[0] + dy * n[1] + dz * n[2]; val fl = sqrt(max(0f, dx * dx + dy * dy + dz * dz - up * up))
            val o = up >= 0f; if (over[f] && !o) isIn[f] = fl < r; if (o && !inside) isIn[f] = false; over[f] = o; if (isIn[f]) k++ }
        if (!inside && k >= F - 1) { inside = true; isIn.fill(true) } else if (inside) isIn.fill(true)
    }
    /** out of what is solid: the gunwale, the floor, whoever stands there */
    private fun solid(o: FloatArray, a: Int, rr: Float) {
        val y = o[a + 1]; val z = o[a + 2]
        if (laid) { if (z < floor + rr) o[a + 2] = floor + rr; return }
        if (y > rail0 - rr && y < rail1 + rr && z < railZ + rr) { val up = railZ + rr - z; val out = rail1 + rr - y; val inn = y - rail0 + rr; if (up <= out && up <= inn) o[a + 2] = railZ + rr else if (out <= inn) o[a + 1] = rail1 + rr else if (z > floor) o[a + 1] = rail0 - rr }
        if (y <= rail0 && z < floor + rr) o[a + 2] = floor + rr
        val dx = o[a] - bodyX; val dy = y - bodyO; val d = sqrt(dx * dx + dy * dy); val need = bodyR + rr; if (d < need && d > 1e-4f && z > floor && z < floor + 1.5f) { o[a] = bodyX + dx / d * need; o[a + 1] = bodyO + dy / d * need }
    }
}

/** the landing from the moment the beaten fish lies alongside: the net out, aimed, lifted; the fish aboard, or away again */
class Landing(private val rnd: java.util.Random) {
    enum class Step { /** the right hand fetches the net and puts it in */ FETCH, /** yours: where the hoop is */ AIM, /** up under the fish */ LIFT, /** nothing in it: down again */ BACK, /** over the side with it */ RAISE, /** the rod laid down, the hand in the bag, the fish out of it */ TAKE, /** the net shaken and put away */ STOW, DONE }
    enum class Out { NONE, ABOARD, AWAY, OFF }
    val sim = NetSim(); var step = Step.DONE; private set; var t = 0f; private set
    /** how it ended (the session takes it) */
    var out = Out.NONE; private set
    /** the hoop: middle, opening; its handle pushed out (0 in .. 1 out) */
    val c = FloatArray(3); val n = floatArrayOf(0f, 0f, 1f); var long = 0f; private set
    /** where the player wants it: along the boat and out from its side (m) */
    @Volatile var aimX = 0f; @Volatile var aimO = 0.6f
    var tries = 0; private set; var strain = 0f; private set
    /** heard and seen: a splash (how big), the net's touch */
    var splash = 0f; val splashAt = FloatArray(3)
    private var side1 = 0.92f; private var rail = 0.41f; private var inner = 0.76f; private var floor = 0.05f; private var x0 = 0f; private var stand = 0.4f
    /** where the net lies when nobody needs it (its hoop's middle, x, o, z) */
    val rest = FloatArray(3)
    /** which way along the boat the left hand is from the right one: +1, -1 when fishing from the other side (they face the other way) */ var hand = 1f
    /** the person's belly past a slim one's (m): the net that much further from them */ var room = 0f
    private var flurry = 0f; private var calm = 2f; private var strength = 0.5f; private var easy = false; private var gx = 0f; private var go = 0f; private var gz = -0.12f; private var wander = 0f; private var wasIn = false
    private val from = FloatArray(3); private val fromN = FloatArray(3); private var time = 0f
    val holding get() = step != Step.DONE
    /** where the person stands for it: up against the side (x, o) */
    val standX get() = x0; val standO get() = stand      // (the place each deck was measured for: clear of seats, boxes and the side)
    /** the boat: how far out its side is and where the gunwale's inner edge, how high; the floor; where you stand */
    fun place(outer: Float, inner: Float, rail: Float, floor: Float, x: Float, o: Float) { side1 = outer; this.inner = inner; this.rail = rail; this.floor = floor; x0 = x; stand = o }
    private fun go(s: Step) { step = s; t = 0f; c.copyInto(from); n.copyInto(fromN) }
    private fun sm(u: Float): Float { val q = u.coerceIn(0f, 1f); return q * q * (3f - 2f * q) }

    fun start(cm: Float, kg: Float, girth: Float, strength: Float, easy: Boolean) {
        sim.size(cm, kg, girth); sim.reset(); this.strength = strength; this.easy = easy; tries = 0; out = Out.NONE; strain = 0f; time = 0f; splash = 0f; wasIn = false
        sim.rail0 = inner - 0.04f; sim.rail1 = side1; sim.railZ = rail; sim.floor = floor; sim.bodyX = standX; sim.bodyO = standO
        sim.fish = true; sim.hooked = true; sim.inside = false; sim.put(x0 + 0.20f, side1 + 0.70f, -0.10f); sim.tip[0] = x0 + 0.1f; sim.tip[1] = standO + 1.2f; sim.tip[2] = floor + 3.4f
        aimX = -0.45f; aimO = 0.55f; long = 0f; n[0] = 0f; n[1] = 0f; n[2] = 1f; gx = x0 + 0.2f; go = side1 + 0.6f; calm = 2.2f
        // the picture opens with the net in the hand, beside you: nobody wants to see it picked up off the floor
        c[0] = x0 - 0.12f * hand; c[1] = max(inner - 0.10f - sim.r * 0.25f, standO + sim.bodyR + sim.r + 0.09f); c[2] = max(rail + sim.deep * 1.18f + 0.08f, floor + 1.0f); go(Step.FETCH); t = PICK_S
    }
    /** let go of the net: up with it */
    fun lift() { if (step == Step.AIM && t > 0.25f) go(Step.LIFT) }
    /** a careful hand for the tests and the game's own trial run: the hoop under the middle of the fish, a moment to settle, up */
    fun pilot() { if (step != Step.AIM) return; val f = sim.fp; val fx = (f[6] + f[9]) / 2; val fo = (f[7] + f[10]) / 2; aimX = (fx - standX).coerceIn(-0.95f, 0.95f); aimO = ((fo - side1 - sim.r * 0.75f) / 0.95f).coerceIn(0f, 1f); if (t > 0.9f && hypot(c[0] - fx, c[1] - fo) < max(0.06f, sim.r * 0.4f)) lift() }
    fun abort() { step = Step.DONE; sim.fish = false; sim.reset() }

    fun update(dt: Float, water: Float) {
        if (step == Step.DONE || dt <= 0f) return
        t += dt; time += dt; splash = 0f; val s = sim; val f = s.fp
        val ax = x0 + aimX.coerceIn(-0.95f, 0.95f); val ao = side1 + s.r * 0.75f + aimO.coerceIn(0f, 1f) * 0.95f; val dn = water - 0.24f - s.r * 0.35f
        val tired = 0.35f + 0.65f * strength
        // ---- the fish: it lies on the short line, tired; now and then it tries again
        if (step.ordinal <= Step.BACK.ordinal) {
            wander -= dt; if (wander <= 0f) { wander = 1.2f + 1.6f * rnd.nextFloat(); gx = x0 + (rnd.nextFloat() - 0.5f) * 0.9f; go = side1 + 0.30f + s.r + 0.40f * rnd.nextFloat(); gz = water - 0.06f - 0.12f * rnd.nextFloat() }
            calm -= dt; if (calm <= 0f && flurry <= 0f && step != Step.LIFT) { flurry = 0.5f + 0.6f * strength; calm = (if (easy) 6f else 3.2f) + 3f * rnd.nextFloat(); gx = x0 + (if (rnd.nextBoolean()) 0.6f else -0.6f); go = side1 + 0.90f; gz = water - 0.5f; splashAtFish(0.35f + 0.5f * strength) }
            flurry = max(0f, flurry - dt); s.goal[0] = gx; s.goal[1] = go; s.goal[2] = gz; s.push = if (flurry > 0f) 7f * tired else 0.9f; s.wild = if (flurry > 0f) 0.9f * tired else 0.10f
            // the line gives and is drawn in at a hand's pace: the fish is led, never snatched
            val want = dist(s.tip, gx, go, water - 0.05f).coerceAtLeast(0.5f) + (if (flurry > 0f) 0.35f else 0.05f); val now = dist(s.tip, f[0], f[1], f[2]); if (s.line < now) s.line = now; s.line += (want - s.line).coerceIn(-0.55f * dt, 1.6f * dt)
        }
        when (step) {
            Step.FETCH -> { // up from where it lies, over the side, head first into the water beside the fish
                val u = t - PICK_S; val a = sm(u / 0.55f); val b = sm((u - 0.50f) / 0.75f); val d = sm((u - 1.10f) / 0.6f); long = sm((u - 0.3f) / 0.8f); val high = max(rail + s.deep * 1.18f + 0.08f, floor + 0.9f)
                val mx = from[0] + (ax - from[0]) * b; val my = from[1] + (ao - from[1]) * b; put(mx, my, (from[2] + (high - from[2]) * a) * (1f - d) + dn * d); tilt(0.35f * b, d); if (u > 1.75f) go(Step.AIM) }
            Step.AIM -> { val k = 1f - exp(-dt * 7f); val v = 1.5f * dt; put(c[0] + ((ax - c[0]) * k).coerceIn(-v, v), c[1] + ((ao - c[1]) * k).coerceIn(-v, v), c[2] + (dn - c[2]) * k); tilt(0.30f, 1f) }
            Step.LIFT -> { // up from below; a little help sideways, as an eye on it gives
                val u = sm(t / LIFT_S); val help = (if (easy) 0.55f else 0.28f) * dt; val mx = (f[6] + f[9]) / 2; val my = (f[7] + f[10]) / 2; put(c[0] + (mx - c[0]).coerceIn(-help, help), c[1] + (my - c[1]).coerceIn(-help, help).let { if (c[1] + it < side1 + s.r + 0.03f) max(0f, it) else it }, from[2] + (water + 0.17f - from[2]) * u); tilt(0.30f * (1f - u), 1f)
                s.push = 0.4f
                if (t > LIFT_S + 0.10f && s.inside) go(Step.RAISE) else if (t > LIFT_S + 0.40f) missed() }
            Step.BACK -> { val u = sm(t / 0.55f); put(from[0] + (ax - from[0]) * u, from[1] + (ao - from[1]) * u, from[2] + (dn - from[2]) * u); tilt(0.30f * u, 1f); if (t > 0.55f) go(Step.AIM) }
            Step.RAISE -> { // out of the water with its weight in it, high enough over the gunwale, in
                val w = (0.25f + 0.75f * (s.kg / 3f).coerceIn(0f, 1f)); val secs = 1.2f + 0.9f * w; val a = sm(t / (secs * 0.62f)); val b = sm((t - secs * 0.50f) / (secs * 0.5f)); val top = max(rail + s.deep * 1.18f + 0.07f, floor + 0.56f + s.deep); strain = w * (1f - 0.6f * b)
                val shake = 0.012f * w * sin(time * 17f) * (1f - b); val inn = max(inner - 0.10f - s.r * 0.25f, standO + s.bodyR + s.r + 0.09f + room)
                put(from[0] + (x0 - 0.12f * hand - from[0]) * b, from[1] + (side1 + s.r + 0.06f - from[1]) * a * (1f - b) + (inn - from[1]) * b, from[2] + (top - from[2]) * a + shake); tilt(0f, 1f); long = 1f - b
                s.hooked = false; s.push = 0f; s.wild = (0.9f * tired * exp(-t * 0.55f)); if (t > secs + 0.25f) { go(Step.TAKE) } }
            Step.TAKE -> { // the rod goes down first; then the hand in the bag, and the fish up through the opening
                strain *= exp(-dt * 3f); put(from[0], from[1], from[2] + (max(from[2], floor + 1.36f) - from[2]) * sm(t / 1.2f)); tilt(0f, 1f); long = 0f; s.wild = 0.25f * tired * exp(-t * 0.8f)
                if (t > TAKE_AT && !wasIn) { wasIn = true; s.fish = false; s.inside = false }
                if (t > TAKE_S) { out = Out.ABOARD; go(Step.STOW) } }
            Step.STOW -> { // the picture is on you and your fish by now: it lies where it is kept
                put(rest[0], rest[1], rest[2] + 0.03f); if (t > STOW_S) step = Step.DONE }
            Step.DONE -> {}
        }
        s.laid = step == Step.STOW
        s.update(dt, c, n, water)
        // breaking the surface
        if (step == Step.RAISE && t - dt <= 0f) splashAtFish(0.4f + 0.4f * strength)
    }
    private fun missed() {
        // brushed or missed: it takes fright. The harder the knock, the likelier the hook gives
        tries++; val hit = sim.bumped; val r = rnd.nextFloat(); splashAtFish(0.6f + 0.4f * strength)
        if (hit > 0.05f && !easy && r < 0.10f + 0.10f * tries + 0.12f * strength) { out = Out.OFF; sim.hooked = false; go(Step.STOW); return }
        if (tries >= (if (easy) 4 else 2)) { out = Out.AWAY; go(Step.STOW); return }
        flurry = 0.9f; calm = 4f; gx = x0 + (if (r < 0.5f) 0.65f else -0.65f); go = side1 + 0.95f; gz = -0.55f; go(Step.BACK)
    }
    fun taken(): Out { val o = out; out = Out.NONE; return o }
    private fun splashAtFish(k: Float) { splash = k; for (i in 0..2) splashAt[i] = sim.fp[6 + i] }
    private fun dist(a: FloatArray, x: Float, o: Float, z: Float) = sqrt((a[0] - x).pow(2) + (a[1] - o).pow(2) + (a[2] - z).pow(2))
    private fun put(x: Float, o: Float, z: Float) { c[0] = x; c[1] = o; c[2] = z }
    /** the opening: up, leaning outwards by [a] */
    private fun tilt(a: Float, k: Float) { n[0] = 0f; n[1] = sin(a) * k; n[2] = cos(a * k); val l = sqrt(n[1] * n[1] + n[2] * n[2]); n[1] /= l; n[2] /= l }
    companion object { const val LIFT_S = 0.48f; const val TAKE_AT = 1.7f; const val TAKE_S = 2.7f; const val STOW_S = 1.0f; /** the step to where the net is kept, before it is lifted */ const val PICK_S = 0.65f
        /** half as thick as the body is long, by its shape (assets/jobs/fishing.txt) */
        fun girth(shape: String) = when (shape) { "eel" -> 0.030f; "flat" -> 0.065f; "junk" -> 0.16f; "cuttle" -> 0.15f; "mantis" -> 0.09f; "crab" -> 0.30f; else -> 0.095f } }
}
