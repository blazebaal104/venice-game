// The animation checker: looks at every pose core/BodyPose makes (BodyPose.watch), every frame, and says what no real person's body does.
// Limbs are capsules as thick as the character's own skin and clothes (BodyRig.thick), the trunk is its measured slices, boats and props are their
// own triangles. A test or a scene (BodyScenes) gives the name of the job and the movement and moves the people; every problem is reported once
// per movement with the body, the frame, the moment, how long and how deep. "Serious" is what somebody playing would see.
package baker

import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.BodyMath as M
import com.blazebaal.venice.core.hypot
import java.util.IdentityHashMap
import kotlin.math.*

object BodyCheck {
    class Found(val job: String, val body: String, val kind: String, val part: String, val limit: Float, val serious: Float, val unit: String) {
        var frame = 0; var t = 0f; var from = 0f; var worst = 0f; var frames = 0; var last = 0; var note = ""
        /** seen: deep enough, and for longer than an eye blink (a snap needs one frame) */ val bad get() = worst >= serious && (kind == "snap" || frames >= 3)
        override fun toString() = "%-34s %-11s %-10s %-34s frame %5d  %6.2f s  for %4d  %s%s".format(job.take(34), body, kind, part, frame, t, frames, if (unit == "cm") "%.1f cm".format(worst * 100) else if (unit == "deg") "%.0f deg".format(worst * 57.3f) else "%.2f %s".format(worst, unit), if (bad) "  SERIOUS" else "")
    }
    /** something that is not a person: triangles in the frame of the people's Act, or in their own, with the way into it */
    class Solid(val name: String, val tri: FloatArray, /** p in the act's frame -> its own */ var into: ((FloatArray) -> Unit)? = null, /** what may touch it: "hands", "feet", "seat" */ val touch: Set<String> = emptySet()) {
        private val cell = 0.12f; private val bins = HashMap<Long, IntArray>(); private var x0 = 9e9f; private var x1 = -9e9f; private var y0 = 9e9f; private var y1 = -9e9f
        private fun key(i: Int, j: Int) = (i.toLong() shl 32) xor (j.toLong() and 0xffffffffL)
        init { val b = HashMap<Long, ArrayList<Int>>(); for (t in 0 until tri.size / 9) { val o = t * 9; val ax = min(tri[o], min(tri[o + 3], tri[o + 6])); val bx = max(tri[o], max(tri[o + 3], tri[o + 6])); val ay = min(tri[o + 1], min(tri[o + 4], tri[o + 7])); val by = max(tri[o + 1], max(tri[o + 4], tri[o + 7]))
            x0 = min(x0, ax); x1 = max(x1, bx); y0 = min(y0, ay); y1 = max(y1, by); for (i in floor(ax / cell).toInt()..floor(bx / cell).toInt()) for (j in floor(ay / cell).toInt()..floor(by / cell).toInt()) b.getOrPut(key(i, j)) { ArrayList() }.add(t) }
            for ((k, v) in b) bins[k] = v.toIntArray() }
        private val p = FloatArray(3); private val q = FloatArray(3)
        /** how far past a surface the line a-b goes: the shorter end beyond the triangle it crosses; 0: it crosses none */
        fun cross(a: FloatArray, b: FloatArray): Float { a.copyInto(p, 0, 0, 3); b.copyInto(q, 0, 0, 3); into?.let { it(p); it(q) }
            val dx = q[0] - p[0]; val dy = q[1] - p[1]; val dz = q[2] - p[2]; val l = sqrt(dx * dx + dy * dy + dz * dz); if (l < 1e-4f || max(p[0], q[0]) < x0 || min(p[0], q[0]) > x1 || max(p[1], q[1]) < y0 || min(p[1], q[1]) > y1) return 0f
            var w = 0f; for (i in floor(min(p[0], q[0]) / cell).toInt()..floor(max(p[0], q[0]) / cell).toInt()) for (j in floor(min(p[1], q[1]) / cell).toInt()..floor(max(p[1], q[1]) / cell).toInt()) for (t in bins[key(i, j)] ?: continue) { val u = hit(t * 9, dx, dy, dz); if (u > 0f && u < 1f) w = max(w, min(u, 1f - u) * l) }
            return w }
        private fun hit(o: Int, dx: Float, dy: Float, dz: Float): Float { val e1x = tri[o + 3] - tri[o]; val e1y = tri[o + 4] - tri[o + 1]; val e1z = tri[o + 5] - tri[o + 2]; val e2x = tri[o + 6] - tri[o]; val e2y = tri[o + 7] - tri[o + 1]; val e2z = tri[o + 8] - tri[o + 2]
            val hx = dy * e2z - dz * e2y; val hy = dz * e2x - dx * e2z; val hz = dx * e2y - dy * e2x; val a = e1x * hx + e1y * hy + e1z * hz; if (abs(a) < 1e-9f) return -1f; val f = 1f / a; val sx = p[0] - tri[o]; val sy = p[1] - tri[o + 1]; val sz = p[2] - tri[o + 2]
            val u = f * (sx * hx + sy * hy + sz * hz); if (u < 0f || u > 1f) return -1f; val qx = sy * e1z - sz * e1y; val qy = sz * e1x - sx * e1z; val qz = sx * e1y - sy * e1x; val v = f * (dx * qx + dy * qy + dz * qz); if (v < 0f || u + v > 1f) return -1f; return f * (e2x * qx + e2y * qy + e2z * qz) }
    }
    /** the triangles of a mesh of the game (12 floats a corner) */
    fun solid(name: String, d: FloatArray, stride: Int = 12, touch: Set<String> = emptySet(), keep: (Float, Float, Float) -> Boolean = { _, _, _ -> true }): Solid { val o = ArrayList<Float>(); for (t in 0 until d.size / stride / 3) { val a = t * 3 * stride; val cx = (d[a] + d[a + stride] + d[a + 2 * stride]) / 3; val cy = (d[a + 1] + d[a + stride + 1] + d[a + 2 * stride + 1]) / 3; val cz = (d[a + 2] + d[a + stride + 2] + d[a + 2 * stride + 2]) / 3; if (keep(cx, cy, cz)) for (i in 0..2) for (q in 0..2) o.add(d[a + i * stride + q]) }; return Solid(name, o.toFloatArray(), null, touch) }

    // ---- what is being played
    var job = ""
    /** the bodies' names, as given to [named] */
    private val who = IdentityHashMap<BodyPose, String>(); private val solids = IdentityHashMap<BodyPose, List<Solid>>()
    /** getting into place before it begins: not seen */ var quiet = false
    /** what this movement does on purpose: "kind|part" beginnings */ var allow: Set<String> = emptySet()
    val found = LinkedHashMap<String, Found>(); var frames = 0L; val played = LinkedHashMap<String, Long>()
    /** every frame looked at, for the pictures */ var also: ((BodyPose, Act, Float, Int) -> Unit)? = null
    fun named(b: BodyPose, name: String, around: List<Solid> = emptyList()) { who[b] = name; solids[b] = around }
    private val WATER = setOf("f_overbrd", "f_tread", "tread", "f_climb", "swim", "f_swim", "w_fall", "w_climb", "w_edge", "w_swim", "w_tread", "climb")
    fun start(name: String) { job = name; last.clear(); who.clear(); solids.clear(); allow = emptySet(); group = false; quiet = false }
    /** the people of this movement are in one place, seen together */ var group = false
    /** everybody in this movement, and what is round them */ fun cast(): List<BodyPose> = who.keys.filter { last[it] != null }
    fun solidsOf(b: BodyPose): List<Solid> = solids[b] ?: emptyList()
    fun nameOf(b: BodyPose) = who[b] ?: "?"
    fun on() { BodyPose.watch = { b, a, dt -> look(b, a, dt) } }
    fun off() { BodyPose.watch = null; last.clear() }
    fun clear() { found.clear(); played.clear(); frames = 0; last.clear() }

    private class Mem(n: Int) { var resets = 0; var t = 0f; var frame = 0; val turn = FloatArray(n * 9); val rate = FloatArray(n * 3); val pos = FloatArray(n * 3); val vel = FloatArray(n * 3); var good = 0
        val foot = Array(2) { FloatArray(6) }; val slid = FloatArray(2); val on = FloatArray(2); var x = 0f; var y = 0f; var yaw = 0f; var crab = 0f; var skate = 0f; val held = FloatArray(2); var name = "" ; var vx = 0f; var vy = 0f }
    private val last = IdentityHashMap<BodyPose, Mem>()

    private fun hit(m: Mem, kind: String, part: String, v: Float, limit: Float, serious: Float, unit: String) {
        if (quiet || !(v > limit)) return; if (allow.any { "$kind|$part".startsWith(it) }) return
        val k = "$job|${m.name}|$kind|$part"; val f = found.getOrPut(k) { Found(job, m.name, kind, part, limit, serious, unit).also { it.from = m.t } }
        f.frames++; f.last = m.frame; if (v > f.worst) { f.worst = v; f.frame = m.frame; f.t = m.t }
    }

    // ---- lines and distances, character space
    private val dA = FloatArray(3); private val dB = FloatArray(3); private val dR = FloatArray(3)
    private fun gap(p: FloatArray, a: Int, b: Int, c: Int, d: Int): Float { for (q in 0..2) { dA[q] = p[b + q] - p[a + q]; dB[q] = p[d + q] - p[c + q]; dR[q] = p[a + q] - p[c + q] }
        fun dot(u: FloatArray, v: FloatArray): Float { return u[0] * v[0] + u[1] * v[1] + u[2] * v[2] }; val aa = max(1e-9f, dot(dA, dA)); val ee = max(1e-9f, dot(dB, dB)); val f = dot(dB, dR); val cc = dot(dA, dR); val bb = dot(dA, dB); val dn = aa * ee - bb * bb
        var s = if (dn > 1e-9f) ((bb * f - cc * ee) / dn).coerceIn(0f, 1f) else 0f; var t = (bb * s + f) / ee; if (t < 0f) { t = 0f; s = (-cc / aa).coerceIn(0f, 1f) } else if (t > 1f) { t = 1f; s = ((bb - cc) / aa).coerceIn(0f, 1f) }
        su = s; tu = t; var l = 0f; for (q in 0..2) { val e = dR[q] + dA[q] * s - dB[q] * t; l += e * e }; return sqrt(l) }
    private var su = 0f; private var tu = 0f

    // the body as lines: ends in [pt] (3 floats each), a radius at each end
    private val pt = FloatArray(3 * 64); private val nam = arrayOf("left", "right")
    private val m0 = FloatArray(9); private val m1 = FloatArray(9); private val v0 = FloatArray(3); private val v1 = FloatArray(3)
    private const val UP = 0
    private const val EL = 1
    private const val WR = 2
    private const val KN = 3
    private const val TIP = 4 
    private const val MID = 9 /* five middle joints */
    private const val SIDE = 14
    private const val HIP = 28
    private const val KNEE = 30
    private const val ANK = 32
    private const val BALL = 34
    private const val HEAD = 36
    private fun lines(b: BodyPose) { val r = b.rig; fun put(k: Int, j: Int) { for (q in 0..2) pt[k * 3 + q] = b.pos[j * 3 + q] }
        for (s in 0..1) { val o = s * SIDE; put(o + UP, r.upper[s]); put(o + EL, r.fore[s]); put(o + WR, r.hand[s]); for (q in 0..2) { var m = 0f; for (f in 1..4) m += b.pos[r.finger[s * 15 + f * 3] * 3 + q]; pt[(o + KN) * 3 + q] = m / 4f }
            for (f in 0..4) { val mid = r.finger[s * 15 + f * 3 + 1]; val e = r.finger[s * 15 + f * 3 + 2]; put(o + MID + f, mid); M.apply(b.turn, e * 9, r.d(mid, e, 0) * 0.8f, r.d(mid, e, 1) * 0.8f, r.d(mid, e, 2) * 0.8f, v0, 0); for (q in 0..2) pt[(o + TIP + f) * 3 + q] = b.pos[e * 3 + q] + v0[q] }
            put(HIP + s, r.thigh[s]); put(KNEE + s, r.calf[s]); put(ANK + s, r.foot[s]); put(BALL + s, r.toe[s]) }
        put(HEAD, r.head) }
    private fun deep(a: Int, b: Int, ra0: Float, ra1: Float, c: Int, d: Int, rc0: Float, rc1: Float): Float { val g = gap(pt, a * 3, b * 3, c * 3, d * 3); return ra0 + (ra1 - ra0) * su + rc0 + (rc1 - rc0) * tu - g }

    /** the twist about [d] (unit, bind space) in the turn m; what is left, bent, in v1 (a turn vector, in the space of the parent's bind) */
    private fun split(m: FloatArray, dx: Float, dy: Float, dz: Float): Float { M.log(m, 0, v0, 0); val an = sqrt(v0[0] * v0[0] + v0[1] * v0[1] + v0[2] * v0[2]); val s = if (an > 1e-5f) sin(an / 2) * (v0[0] * dx + v0[1] * dy + v0[2] * dz) / an else 0f; val t = 2f * atan2(s, cos(an / 2))
        M.axis(dx, dy, dz, -t, m1, 0); M.mul(m, 0, m1, 0, m1, 0); M.log(m1, 0, v1, 0); return t }
    private fun rel(b: BodyPose, p: Int, j: Int) = M.tmul(b.turn, p * 9, b.turn, j * 9, m0, 0)

    fun look(b: BodyPose, act: Act, dt: Float) {
        val r = b.rig; if (!r.ok || dt <= 0f) return; var m = last[b]; if (m == null) { m = Mem(r.n); m.name = who[b] ?: "?"; last[b] = m }
        val h = b.tallness; m.frame++; m.t += dt; frames++; played.merge(job, 1L) { x, y -> x + y }; lines(b); val lie = act.body == Act.Body.LIE
        fun hit(kind: String, part: String, v: Float, limit: Float, serious: Float, unit: String) = hit(m, kind, part, v, limit, serious, unit)
        val th = r.thick
        // ---- into oneself
        if (!lie) for (s in 0..1) { val o = s * SIDE; val n = nam[s]; val x = (1 - s) * SIDE
            var w = 0f; for (i in 1..5) { val f = 0.15f + 0.17f * i; fun c(q: Int): Float { return pt[(o + EL) * 3 + q] + (pt[(o + WR) * 3 + q] - pt[(o + EL) * 3 + q]) * f }; w = max(w, b.trunkDeep(c(0), c(1), c(2), 0.6f * (th[2] + (th[3] - th[2]) * f))) }; hit("into", "$n forearm in the trunk", w * h, 0.02f, 0.035f, "cm")
            w = max(b.trunkDeep(pt[(o + KN) * 3], pt[(o + KN) * 3 + 1], pt[(o + KN) * 3 + 2], 0.010f), b.trunkDeep(pt[(o + WR) * 3], pt[(o + WR) * 3 + 1], pt[(o + WR) * 3 + 2], 0.016f)); hit("into", "$n hand in the trunk", w * h, 0.02f, 0.035f, "cm")
            w = 0f; for (f in 0..4) w = max(w, max(b.trunkDeep(pt[(o + TIP + f) * 3], pt[(o + TIP + f) * 3 + 1], pt[(o + TIP + f) * 3 + 2], 0.004f), b.trunkDeep(pt[(o + MID + f) * 3], pt[(o + MID + f) * 3 + 1], pt[(o + MID + f) * 3 + 2], 0.004f))); hit("into", "$n fingers in the trunk", w * h, 0.02f, 0.035f, "cm")
            hit("into", "$n elbow in the ribs", b.upperIn(s) * h, 0.03f, 0.05f, "cm")
            // the head: an egg round its middle, the base of the skull at the joint
            fun head(k: Int, k2: Int, rad: Float): Float { var d = 0f; for (i in 0..3) { for (q in 0..2) v0[q] = pt[k * 3 + q] + (pt[k2 * 3 + q] - pt[k * 3 + q]) * i / 3f - pt[HEAD * 3 + q]; M.unapply(b.turn, r.head * 9, v0[0], v0[1], v0[2], v1, 0); val ex = v1[0] / (0.070f + rad); val ey = (v1[1] + 0.008f) / (0.092f + rad); val ez = (v1[2] - 0.055f) / (0.115f + rad); val e = sqrt(ex * ex + ey * ey + ez * ez); if (e < 1f) d = max(d, (1f - e) * (0.080f + rad)) }; return d }
            hit("into", "$n hand in the head", max(head(o + WR, o + KN, 0.012f), (0..4).maxOf { head(o + MID + it, o + TIP + it, 0.004f) }) * h, 0.018f, 0.03f, "cm"); hit("into", "$n forearm in the head", head(o + EL, o + WR, 0.02f) * h, 0.018f, 0.03f, "cm")
            for (l in 0..1) { val k = HIP + l; val kn = KNEE + l; val ln = nam[l]
                hit("into", "$n forearm in the $ln thigh", deep(o + EL, o + WR, th[2] * 0.7f, th[3] * 0.7f, k, kn, th[4] * 0.75f, th[5] * 0.85f) * h, 0.02f, 0.035f, "cm"); hit("into", "$n hand in the $ln thigh", deep(o + WR, o + KN, 0.012f, 0.008f, k, kn, th[4] * 0.8f, th[5] * 0.9f) * h, 0.02f, 0.035f, "cm")
                hit("into", "$n fingers in the $ln thigh", (0..4).maxOf { deep(o + MID + it, o + TIP + it, 0.004f, 0.004f, k, kn, th[4] * 0.8f, th[5] * 0.9f) } * h, 0.02f, 0.035f, "cm")
                hit("into", "$n arm in the $ln shin", deep(o + EL, o + KN, th[2] * 0.7f, 0.012f, KNEE + l, ANK + l, th[6] * 0.8f, th[7] * 0.8f) * h, 0.02f, 0.035f, "cm") }
            if (s == 0) { hit("into", "forearm in forearm", deep(o + EL, o + WR, th[2] * 0.75f, th[3] * 0.8f, x + EL, x + WR, th[2] * 0.75f, th[3] * 0.8f) * h, 0.012f, 0.03f, "cm"); hit("into", "hand in hand", deep(o + WR, o + KN, 0.012f, 0.012f, x + WR, x + KN, 0.012f, 0.012f) * h, 0.012f, 0.02f, "cm")
                hit("into", "knee in knee", deep(HIP, KNEE, 0f, th[5] * 0.9f, HIP + 1, KNEE + 1, 0f, th[5] * 0.9f) * h, 0.02f, 0.04f, "cm"); hit("into", "shin in shin", deep(KNEE, ANK, th[6] * 0.85f, th[7] * 0.9f, KNEE + 1, ANK + 1, th[6] * 0.85f, th[7] * 0.9f) * h, 0.02f, 0.04f, "cm"); hit("into", "foot in foot", deep(ANK, BALL, 0.032f, 0.036f, ANK + 1, BALL + 1, 0.032f, 0.036f) * h, 0.02f, 0.035f, "cm") }
            hit("into", "$n hand in the other arm", max(deep(o + WR, o + KN, 0.012f, 0.012f, x + EL, x + WR, th[2] * 0.75f, th[3] * 0.8f), deep(o + WR, o + KN, 0.012f, 0.012f, x + UP, x + EL, th[0] * 0.75f, th[1] * 0.8f)) * h, 0.015f, 0.03f, "cm") }
        // ---- joints past what a person's do
        for (s in 0..1) { val n = nam[s]; val U = r.upper[s]; val F = r.fore[s]; val H = r.hand[s]
            val ax = r.d(U, F, 0); val ay = r.d(U, F, 1); val az = r.d(U, F, 2); val bx = r.d(F, H, 0); val by = r.d(F, H, 1); val bz = r.d(F, H, 2); val lb = r.foreLen[s]; val la = r.upperLen[s]
            var kx = ay * bz - az * by; var ky = az * bx - ax * bz; var kz = ax * by - ay * bx; val kl = max(1e-6f, sqrt(kx * kx + ky * ky + kz * kz)); kx /= kl; ky /= kl; kz /= kl; val bind = acos(((ax * bx + ay * by + az * bz) / la / lb).coerceIn(-1f, 1f))
            rel(b, U, F); val rollF = split(m0, bx / lb, by / lb, bz / lb); val flex = v1[0] * kx + v1[1] * ky + v1[2] * kz; val off = sqrt(max(0f, v1[0] * v1[0] + v1[1] * v1[1] + v1[2] * v1[2] - flex * flex))
            val o = s * SIDE; var dt0 = 0f; for (q in 0..2) dt0 += (pt[(o + EL) * 3 + q] - pt[(o + UP) * 3 + q]) * (pt[(o + WR) * 3 + q] - pt[(o + EL) * 3 + q]); val open = acos((dt0 / la / lb).coerceIn(-1f, 1f))
            hit("joint", "$n elbow folded", open, 2.62f, 2.75f, "deg"); if (open > 0.15f) hit("joint", "$n elbow bent backwards", -(flex + bind), 0.12f, 0.26f, "deg"); hit("joint", "$n elbow bent sideways", off, 0.40f, 0.65f, "deg")
            rel(b, F, H); val rollH = split(m0, bx / lb, by / lb, bz / lb); val c = r.curl[s]; val hf = r.handFrame[s]; hit("joint", "$n wrist bent", abs(v1[0] * c[0] + v1[1] * c[1] + v1[2] * c[2]), 1.20f, 1.40f, "deg"); hit("joint", "$n wrist sideways", abs(v1[0] * hf[3] + v1[1] * hf[4] + v1[2] * hf[5]), 0.60f, 0.80f, "deg")
            hit("joint", "$n wrist wrung", abs(rollH), 0.98f, 1.25f, "deg"); hit("joint", "$n forearm turned over", abs(M.wrap(rollF + rollH)), 1.95f, 2.25f, "deg")
            // the upper arm against the chest: behind the back, across the chest, above the head
            M.apply(b.turn, U * 9, ax / la, ay / la, az / la, v0, 0); M.unapply(b.turn, r.chest * 9, v0[0], v0[1], v0[2], v1, 0); val sd = if (s == 0) 1f else -1f; hit("joint", "$n shoulder behind the back", asin(v1[1].coerceIn(-1f, 1f)), 1.05f, 1.25f, "deg"); hit("joint", "$n shoulder across the chest", asin((-sd * v1[0]).coerceIn(-1f, 1f)), 0.75f, 0.95f, "deg")
            if (v1[1] > 0.25f) hit("joint", "$n shoulder up behind", asin(v1[2].coerceIn(-1f, 1f)), 0.35f, 0.6f, "deg")
            // hip, knee, ankle
            val T = r.thigh[s]; val K = r.calf[s]; val A = r.foot[s]; val lt = r.thighLen[s]; val lc = r.calfLen[s]; val P = r.parent[T]
            M.apply(b.turn, T * 9, r.d(T, K, 0) / lt, r.d(T, K, 1) / lt, r.d(T, K, 2) / lt, v0, 0); M.unapply(b.turn, P * 9, v0[0], v0[1], v0[2], v1, 0); val fw = atan2(-v1[1], -v1[2])
            hit("joint", "$n hip too far up", if (fw < -1.9f) fw + 2 * PI.toFloat() else fw, 2.25f, 2.45f, "deg"); if (fw > -1.9f) hit("joint", "$n leg behind", -fw, 0.62f, 0.85f, "deg"); hit("joint", "$n leg out", asin((sd * v1[0]).coerceIn(-1f, 1f)), 0.90f, 1.10f, "deg"); hit("joint", "$n leg across", asin((-sd * v1[0]).coerceIn(-1f, 1f)), 0.45f, 0.62f, "deg")
            rel(b, T, K); val rk = split(m0, r.d(K, A, 0) / lc, r.d(K, A, 1) / lc, r.d(K, A, 2) / lc); hit("joint", "$n knee folded", abs(v1[0]), 2.70f, 2.85f, "deg"); hit("joint", "$n knee bent backwards", -v1[0], 0.14f, 0.26f, "deg"); hit("joint", "$n knee bent sideways", sqrt(v1[1] * v1[1] + v1[2] * v1[2]), 0.25f, 0.4f, "deg"); hit("joint", "$n knee turned", abs(rk), 0.5f, 0.75f, "deg")
            rel(b, K, A); split(m0, r.d(K, A, 0) / lc, r.d(K, A, 1) / lc, r.d(K, A, 2) / lc).let { hit("joint", "$n foot turned", abs(it), 0.75f, 1.0f, "deg") }; hit("joint", "$n ankle bent", abs(v1[0]), 1.05f, 1.3f, "deg") }
        rel(b, r.parent[r.spine[0]], r.chest); M.log(m0, 0, v0, 0); hit("joint", "back bent back", -v0[0], 0.50f, 0.7f, "deg"); hit("joint", "back turned", abs(v0[2]), 0.95f, 1.2f, "deg"); hit("joint", "back bent sideways", abs(v0[1]), 0.65f, 0.85f, "deg")
        rel(b, r.chest, r.head); M.log(m0, 0, v0, 0); hit("joint", "head turned", abs(v0[2]), 1.35f, 1.55f, "deg"); hit("joint", "head bent", max(abs(v0[0]) - 0.1f, abs(v0[1]) + 0.2f), 1.0f, 1.2f, "deg")
        // ---- hands on what they hold
        for (s in 0..1) { val g = if (s == 0) act.left else act.right; if (g == null || b.arrived(s) < 1f || g.face > 0f) { m.held[s] = 0f; continue }; m.held[s] += dt; if (m.held[s] < 0.1f) continue; val q = b.hands[s]; val d = sqrt((q[0] - g.p[0]).pow(2) + (q[1] - g.p[1]).pow(2) + (q[2] - g.p[2]).pow(2)); if (g.slips) hit("grip", "${nam[s]} hand off what it holds", d, 0.025f, 0.05f, "cm") else hit("grip", "${nam[s]} hand off its place", d, 0.05f, 0.10f, "cm") }
        // ---- the ground, the feet, the way it walks
        val cut = b.fresh0; val c = cos(b.yaw); val sn = sin(b.yaw); fun out(k: Int, o: FloatArray, dz: Float = 0f) { o[0] = b.x + h * (-pt[k * 3 + 1] * c - pt[k * 3] * sn); o[1] = b.y + h * (-pt[k * 3 + 1] * sn + pt[k * 3] * c); o[2] = b.z + h * (pt[k * 3 + 2] + dz) }
        val vx = (b.x - m.x) / dt; val vy = (b.y - m.y) / dt; val v = hypot(vx, vy); val jump = m.good == 0 || hypot(b.x - m.x, b.y - m.y) > 0.4f
        if (!lie) { val p = FloatArray(3); var low = 9f; var under = 0f; var carry = 9f; val floor = if (act.body == Act.Body.SIT) act.z - act.seat else act.z
            for (s in 0..1) { val A = r.foot[s]; val T = r.toe[s]; val now = FloatArray(6); val hgt = FloatArray(2)
                // heel and ball, on the sole
                for (e in 0..1) { val J = if (e == 0) A else T; if (e == 0) M.apply(b.turn, A * 9, 0f, 0.045f, -r.footZ, v0, 0) else M.apply(b.turn, T * 9, 0f, 0f, -r.rest[T * 3 + 2], v0, 0); for (q in 0..2) pt[45 * 3 + q] = b.pos[J * 3 + q] + v0[q]; out(45, p); val f = if (act.body == Act.Body.STAND) act.ground?.invoke(p[0], p[1]) ?: floor else floor; hgt[e] = p[2] - f; for (q in 0..2) now[e * 3 + q] = p[q] }
                val lowest = min(hgt[0], hgt[1]); low = min(low, lowest); if (act.ground == null) under = max(under, -lowest)
                // a foot in the air passes a finger over the ground, fast; one that stands doesn't move: the foot that carries, and a foot dragged slowly along the floor
                val was = m.foot[s]; if (!jump && m.good > 0 && act.body == Act.Body.STAND) { var sp = 9f; var drag = 0f; for (e in 0..1) if (hgt[e] < (if (act.ground != null) 0.055f else 0.03f)) { val v0 = hypot(now[e * 3] - was[e * 3], now[e * 3 + 1] - was[e * 3 + 1]) / dt; sp = min(sp, v0) }; if (hgt[0] < 0.008f && hgt[1] < 0.012f && sp in 0.08f..0.7f) drag = sp
                    carry = min(carry, sp); m.slid[s] = m.slid[s] * exp(-dt * 3f) + drag * dt; if (act.hold < 0) hit("feet", "${nam[s]} foot drags", m.slid[s], 0.04f, 0.07f, "cm") } else m.slid[s] = 0f
                now.copyInto(was) }
            if (!jump && m.good > 0 && act.body == Act.Body.STAND && act.hold < 0 && !(act.clipLegs > 0.3f && act.clip?.name in WATER)) { m.skate = m.skate * exp(-dt * 3f) + (if (carry in 0.06f..5f) carry * dt else 0f); hit("feet", "slides on the foot it stands on", m.skate, 0.04f, 0.07f, "cm") } else m.skate = 0f
            // (in the water, or on the way there, nobody stands on anything)
            val afloat = act.clipLegs > 0.3f && act.clip?.name in WATER
            if (act.hold < 0 && !jump && !afloat) { if (act.body == Act.Body.STAND) hit("feet", "floating over the ground", low, 0.03f, 0.06f, "cm"); hit("feet", "sunk in the ground", under, 0.03f, 0.05f, "cm") }
            if (act.body == Act.Body.STAND && v > 0.35f && v < 4f && !jump) { val a = abs(M.wrap(atan2(vy, vx) - b.yaw)); m.crab = if (a > 0.61f && b.walkShare > 0.5f || a > 0.87f && a < 2.3f && v > 0.65f) m.crab + dt else max(0f, m.crab - 2 * dt); hit("feet", "walks sideways", m.crab, 0.30f, 0.55f, "s") } else m.crab = 0f }
        if (m.resets != b.resets) { m.resets = b.resets; m.good = 0 }
        // ---- nothing jumps
        if (cut || jump) m.good = 0
        val k60 = (dt * 60f).coerceIn(0.5f, 3f); for (j in 0 until r.n) { val pj = r.parent[j]; if (pj < 0) continue
            // (against the hips' own frame for the first of each chain, against its parent for the rest)
            rel(b, pj, j); if (m.good > 0) { M.tmul(m.turn, j * 9, m0, 0, m1, 0); M.log(m1, 0, v0, 0); var d = 0f; for (q in 0..2) { val w = v0[q]; if (m.good > 1) { val e = w - m.rate[j * 3 + q]; d += e * e }; m.rate[j * 3 + q] = w }
                val part = part(r, j); if (part != null) hit("snap", part, sqrt(d) / k60, 0.20f, 0.35f, "deg") }
            M.copy(m0, 0, m.turn, j * 9) }
        for (s in 0..1) for ((nn, j) in listOf("${nam[s]} hand" to r.hand[s], "${nam[s]} foot" to r.foot[s])) { b.joint(j, v0); if (m.good > 0) { var d = 0f; for (q in 0..2) { val w = v0[q] - m.pos[j * 3 + q]; if (m.good > 1) { val e = w - m.vel[j * 3 + q]; d += e * e }; m.vel[j * 3 + q] = w }; hit("snap", "$nn moved", sqrt(d) / k60, 0.035f, 0.07f, "cm") }; v0.copyInto(m.pos, j * 3) }
        // ---- through a boat, a seat, a prop
        solids[b]?.let { l -> if (l.isNotEmpty()) solid(b, m, l, act) { k, o, dz -> out(k, o, dz) } }
        m.good++; m.x = b.x; m.y = b.y; m.yaw = b.yaw; m.vx = vx; m.vy = vy
        also?.invoke(b, act, m.t, m.frame)
    }
    private val parts = IdentityHashMap<BodyRig, Array<String?>>()
    private fun part(r: BodyRig, j: Int): String? = parts.getOrPut(r) { Array(r.n) { i -> when { i == r.head -> "head"; i in r.neck -> "neck"; i in r.spine -> "back"; else -> { var o: String? = null; for (s in 0..1) { val n = nam[s]; if (i == r.upper[s]) o = "$n shoulder"; if (i == r.fore[s]) o = "$n elbow"; if (i == r.hand[s]) o = "$n wrist"; if (i == r.thigh[s]) o = "$n hip"; if (i == r.calf[s]) o = "$n knee"; if (i == r.foot[s]) o = "$n ankle"; if ((0..14).any { r.finger[s * 15 + it] == i }) o = "$n fingers" }; o } } } }[j]

    private fun solid(b: BodyPose, m: Mem, l: List<Solid>, act: Act, out: (Int, FloatArray, Float) -> Unit) {
        val p = FloatArray(3); val q = FloatArray(3); fun line(part: String, a: Int, e: Int, f0: Float, f1: Float, w: Solid, limit: Float, serious: Float) { out(a, p, 0f); out(e, q, 0f); for (i in 0..2) { val u = p[i]; val z = q[i]; p[i] = u + (z - u) * f0; q[i] = u + (z - u) * f1 }; hit(m, "through", "$part through ${w.name}", w.cross(p, q), limit, serious, "cm") }
        for (w in l) { for (s in 0..1) { val o = s * SIDE; val n = nam[s]
            line("$n upper arm", o + UP, o + EL, 0.1f, 1f, w, 0.01f, 0.04f); line("$n forearm", o + EL, o + WR, 0f, 1f, w, 0.01f, 0.035f); if ("hands" !in w.touch) { line("$n hand", o + WR, o + KN, 0f, 1f, w, 0.01f, 0.025f); for (f in 1..4 step 3) line("$n fingers", o + MID + f, o + TIP + f, 0f, 1f, w, 0.012f, 0.02f) }
            line("$n thigh", HIP + s, KNEE + s, if ("seat" in w.touch) 0.4f else 0.15f, 1f, w, 0.01f, 0.04f); line("$n shin", KNEE + s, ANK + s, 0f, 0.95f, w, 0.01f, 0.04f); if ("feet" !in w.touch) line("$n foot", ANK + s, BALL + s, 0f, 1f, w, 0.015f, 0.035f) }
            // the trunk: from between the hips to the neck, and the head
            for (e in 0..2) { pt[46 * 3 + e] = (pt[HIP * 3 + e] + pt[(HIP + 1) * 3 + e]) / 2 }; line("trunk", 46, HEAD, 0.12f, 1f, w, 0.01f, 0.04f); for (e in 0..2) v0[e] = 0f; M.apply(b.turn, b.rig.head * 9, 0f, 0f, 0.17f, v0, 0); for (e in 0..2) pt[47 * 3 + e] = pt[HEAD * 3 + e] + v0[e]; line("head", HEAD, 47, 0f, 1f, w, 0.01f, 0.025f) }
    }

    /** people who are close to each other, all posed for this moment in one frame: nobody's arm, leg or head in somebody else */
    fun together(l: List<BodyPose>) { group = true; val p = FloatArray(3); for (a in l) for (o in l) if (a !== o) { val m = last[a] ?: continue; val om = last[o] ?: continue; if (m.good == 0 || hypot(a.x - o.x, a.y - o.y) > 2.2f) continue; lines(a); val h = a.tallness; val c = cos(a.yaw); val sn = sin(a.yaw)
        fun at(k: Int, e: Int, f: Float) { val x = pt[k * 3] + (pt[e * 3] - pt[k * 3]) * f; val y = pt[k * 3 + 1] + (pt[e * 3 + 1] - pt[k * 3 + 1]) * f; val z = pt[k * 3 + 2] + (pt[e * 3 + 2] - pt[k * 3 + 2]) * f; p[0] = a.x + h * (-y * c - x * sn); p[1] = a.y + h * (-y * sn + x * c); p[2] = a.z + h * z }
        for (s in 0..1) { val i = s * SIDE; val n = nam[s]; var w = 0f; for (f in 0..4) { at(i + EL, i + WR, f / 4f); w = max(w, o.inBody(p, 0.022f)) }; hit(m, "others", "$n forearm in ${om.name}", w, 0.025f, 0.045f, "cm"); w = 0f; for (f in 0..2) { at(i + WR, i + KN, f / 2f); w = max(w, o.inBody(p, 0.010f)) }; for (f in 0..4) { at(i + TIP + f, i + TIP + f, 0f); w = max(w, o.inBody(p, 0.004f)) }; hit(m, "others", "$n hand in ${om.name}", w, 0.025f, 0.045f, "cm")
            w = 0f; for (f in 1..4) { at(HIP + s, KNEE + s, f / 4f); w = max(w, o.inBody(p, 0.045f)); at(KNEE + s, ANK + s, f / 4f); w = max(w, o.inBody(p, 0.035f)) }; hit(m, "others", "$n leg in ${om.name}", w, 0.03f, 0.05f, "cm") }
        at(HEAD, HEAD, 0f); hit(m, "others", "head in ${om.name}", o.inBody(p, 0.07f), 0.03f, 0.05f, "cm"); val d = hypot(a.x - o.x, a.y - o.y); if (abs(a.z - o.z) < 0.6f && a.inBody(floatArrayOf(o.x, o.y, o.z + 1.1f * o.tallness), 0.09f) > 0f) hit(m, "others", "trunk in ${om.name}", 0.30f - d, 0.03f, 0.08f, "cm") } }

    // ---- what it says
    fun serious() = found.values.filter { it.bad }
    fun report(all: Boolean = false, most: Int = 99999): String { val sb = StringBuilder(); val by = found.values.groupBy { it.job }; val jobs = played.keys.sortedByDescending { j -> by[j]?.count { it.bad } ?: 0 }
        sb.append("%-52s %8s %8s %7s  %s\n".format("movement", "frames", "serious", "slight", "what")); for (j in jobs) { val l = by[j] ?: emptyList(); sb.append("%-52s %8d %8d %7d  %s\n".format(j.take(52), played[j], l.count { it.bad }, l.count { !it.bad }, l.filter { it.bad }.groupBy { it.kind }.entries.joinToString(", ") { "${it.value.size} ${it.key}" })) }
        sb.append("in all: $frames frames, ${serious().size} serious, ${found.size - serious().size} slight\n"); var n = 0; for (f in found.values.sortedWith(compareBy({ !it.bad }, { -(it.worst / it.serious) }))) { if (!f.bad && !all || n++ >= most) break; sb.append(f).append('\n') }; return sb.toString() }
}
