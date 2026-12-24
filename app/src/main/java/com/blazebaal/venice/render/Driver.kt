// The player's character at the helm: seated on the helm seat, both hands on the wheel (turning it with the
// steering), the head turning where the camera looks (not all the way round). In the helm view the camera is
// their eyes. Posed procedurally from the .chr's bind pose, so every preset (MetaHuman or Rocketbox) sits the same.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.Boat
import com.blazebaal.venice.core.LoadGate
import com.blazebaal.venice.core.Look
import com.blazebaal.venice.core.LookPalette
import com.blazebaal.venice.core.Mat4
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.*

/** Small 3x3 (row-major) and vector helpers for the poser. */
private object M3 {
    fun id() = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val o = FloatArray(9)
        for (r in 0..2) for (c in 0..2) o[r * 3 + c] = a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c]
        return o
    }
    fun apply(m: FloatArray, x: Float, y: Float, z: Float, out: FloatArray) {
        out[0] = m[0] * x + m[1] * y + m[2] * z; out[1] = m[3] * x + m[4] * y + m[5] * z; out[2] = m[6] * x + m[7] * y + m[8] * z
    }
    /** rotation by angle [a] about the unit axis (x, y, z) */
    fun axis(x: Float, y: Float, z: Float, a: Float): FloatArray {
        val c = cos(a); val s = sin(a); val t = 1f - c
        return floatArrayOf(t * x * x + c, t * x * y - s * z, t * x * z + s * y,
                            t * x * y + s * z, t * y * y + c, t * y * z - s * x,
                            t * x * z - s * y, t * y * z + s * x, t * z * z + c)
    }
    /** the shortest turn taking direction v0 onto v1 */
    fun swing(v0: FloatArray, v1: FloatArray): FloatArray {
        val l0 = len(v0); val l1 = len(v1)
        if (l0 < 1e-6f || l1 < 1e-6f) return id()
        val ax = v0[1] * v1[2] - v0[2] * v1[1]; val ay = v0[2] * v1[0] - v0[0] * v1[2]; val az = v0[0] * v1[1] - v0[1] * v1[0]
        val s = sqrt(ax * ax + ay * ay + az * az) / (l0 * l1); val c = (v0[0] * v1[0] + v0[1] * v1[1] + v0[2] * v1[2]) / (l0 * l1)
        if (s < 1e-5f) return id()
        val al = sqrt(ax * ax + ay * ay + az * az)
        return axis(ax / al, ay / al, az / al, atan2(s, c))
    }
    fun len(v: FloatArray) = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
}

/**
 * Poses a character procedurally. Every joint gets a turn away from its bind pose (world space, D) and a place
 * (P): a child's place follows its parent's turn, a child's turn is its parent's plus its own extra turn. The skin
 * matrix of a joint is then [D | P - D * rest position].
 */
class Poser(private val d: ChrData) {
    private val n = d.joints.size
    private val rp = FloatArray(n * 3)
    private val D = Array(n) { M3.id() }
    private val P = FloatArray(n * 3)
    private val kids = Array(n) { ArrayList<Int>() }
    private fun j(vararg names: String): Int { for (s in names) { val i = d.joint(s); if (i >= 0) return i }; return -1 }

    private val pelvis = j("pelvis", "Bip01 Pelvis")
    private val head = j("head", "Bip01 Head")
    private val necks = listOfNotNull(j("neck_01", "Bip01 Neck").takeIf { it >= 0 }, j("neck_02").takeIf { it >= 0 })
    class Limb(val a: Int, val b: Int, val c: Int, val end: Int)
    private val arms = listOf("l" to "L", "r" to "R").map { (s, S) -> Limb(j("upperarm_$s", "Bip01 $S UpperArm"), j("lowerarm_$s", "Bip01 $S Forearm"), j("hand_$s", "Bip01 $S Hand"), -1) }
    private val legs = listOf("l" to "L", "r" to "R").map { (s, S) -> Limb(j("thigh_$s", "Bip01 $S Thigh"), j("calf_$s", "Bip01 $S Calf"), j("foot_$s", "Bip01 $S Foot"), j("ball_$s", "Bip01 $S Toe0")) }
    /** the spine joints that can lean and twist: not those the legs hang from (Rocketbox's thighs hang off Spine) */
    private val spine: List<Int>
    private val fingers = HashSet<Int>(); private val thumbs = HashSet<Int>()
    /** each finger (and the thumb) below each hand: its joints, parents first */
    private val fingerChains = HashMap<Int, List<IntArray>>()
    /** each finger's curl last frame (by its first joint) */
    private val fingerBest = HashMap<Int, Float>()
    val ok: Boolean
    /** the bind pose's heights (model space, metres): pelvis, ankles; and how far apart the feet stand */
    val restPelvisZ get() = rp[pelvis * 3 + 2]
    val restFootZ get() = rp[legs[0].c * 3 + 2]
    val restFootX get() = abs(rp[legs[0].c * 3])
    val restHeadZ get() = rp[head * 3 + 2]
    /** posed, model space (before the height scale) */
    val headPos = FloatArray(3)
    /** the direction the face looks, model space */
    val headFwd = FloatArray(3)

    init {
        for (i in 0 until n) {
            val r = d.joints[i].rest; rp[i * 3] = r[12]; rp[i * 3 + 1] = r[13]; rp[i * 3 + 2] = r[14]
            val p = d.joints[i].parent; if (p >= 0) kids[p].add(i)
        }
        val legAnc = HashSet<Int>()
        for (l in legs) { var k = if (l.a >= 0) d.joints[l.a].parent else -1; while (k >= 0) { legAnc.add(k); k = d.joints[k].parent } }
        val sp = ArrayList<Int>()
        for (i in 0 until n) {
            val nm = d.joints[i].name
            if ((nm.startsWith("spine_") || nm.startsWith("Bip01 Spine")) && i !in legAnc) sp.add(i)
        }
        spine = sp
        for (a in arms) if (a.c >= 0) for (k in kids[a.c]) {
            val nm = d.joints[k].name
            val thumb = nm.startsWith("thumb") || nm.endsWith("Finger0")
            val set = if (thumb) thumbs else fingers
            fun walk(x: Int) { set.add(x); for (y in kids[x]) walk(y) }
            walk(k)
        }
        for (a in arms) if (a.c >= 0) fingerChains[a.c] = kids[a.c].filter { it in fingers || it in thumbs }.map { root ->
            val l = ArrayList<Int>(); fun walk(x: Int) { l.add(x); for (y in kids[x]) walk(y) }; walk(root); l.sorted().toIntArray() }
        ok = pelvis >= 0 && head >= 0 && arms.all { it.a >= 0 && it.b >= 0 && it.c >= 0 } && legs.all { it.a >= 0 && it.b >= 0 && it.c >= 0 }
    }

    private val t0 = FloatArray(3); private val t1 = FloatArray(3); private val t2 = FloatArray(3)

    /** a child's place from its parent's turn */
    private fun place(i: Int) {
        val p = d.joints[i].parent
        if (p < 0) return
        M3.apply(D[p], rp[i * 3] - rp[p * 3], rp[i * 3 + 1] - rp[p * 3 + 1], rp[i * 3 + 2] - rp[p * 3 + 2], t0)
        P[i * 3] = P[p * 3] + t0[0]; P[i * 3 + 1] = P[p * 3 + 1] + t0[1]; P[i * 3 + 2] = P[p * 3 + 2] + t0[2]
    }
    private fun bone(a: Int, b: Int, m: FloatArray) = floatArrayOf(rp[b * 3] - rp[a * 3], rp[b * 3 + 1] - rp[a * 3 + 1], rp[b * 3 + 2] - rp[a * 3 + 2]).also { M3.apply(m, it[0], it[1], it[2], it) }
    private fun len(a: Int, b: Int) = sqrt((rp[b * 3] - rp[a * 3]).pow(2) + (rp[b * 3 + 1] - rp[a * 3 + 1]).pow(2) + (rp[b * 3 + 2] - rp[a * 3 + 2]).pow(2))

    /** two-bone IK: where the middle joint goes, given the root, the target and the side it bends to */
    private fun ik(s: FloatArray, t: FloatArray, la: Float, lb: Float, pole: FloatArray): FloatArray {
        val dx = t[0] - s[0]; val dy = t[1] - s[1]; val dz = t[2] - s[2]
        val dl = sqrt(dx * dx + dy * dy + dz * dz).coerceIn(abs(la - lb) + 1e-3f, la + lb - 1e-3f)
        val l = max(1e-5f, sqrt(dx * dx + dy * dy + dz * dz))
        val ux = dx / l; val uy = dy / l; val uz = dz / l
        val pd = pole[0] * ux + pole[1] * uy + pole[2] * uz
        var wx = pole[0] - pd * ux; var wy = pole[1] - pd * uy; var wz = pole[2] - pd * uz
        val wl = max(1e-5f, sqrt(wx * wx + wy * wy + wz * wz)); wx /= wl; wy /= wl; wz /= wl
        val ca = ((la * la + dl * dl - lb * lb) / (2f * la * dl)).coerceIn(-1f, 1f); val sa = sqrt(1f - ca * ca)
        return floatArrayOf(s[0] + (ux * ca + wx * sa) * la, s[1] + (uy * ca + wy * sa) * la, s[2] + (uz * ca + wz * sa) * la)
    }

    /**
     * Seated at the helm. Targets are model space: [seat] where the pelvis sits, [grips] the two wrists (the +X one
     * first), [feet] the two ankles (+X first); [yaw] / [pitch] the head's turn (radians, already limited).
     */
    fun seated(seat: FloatArray, grips: Array<FloatArray>, feet: Array<FloatArray>, yaw: Float, pitch: Float, lean: Float, curl: Float, out: FloatArray,
               knuckles: Array<FloatArray>? = null, palms: Array<FloatArray>? = null, rimGap: ((Float, Float, Float) -> Float)? = null) {
        if (!ok) return
        for (i in 0 until n) { D[i] = M3.id() }
        // the root(s) and the pelvis: moved so the pelvis is on the seat
        val ox = seat[0] - rp[pelvis * 3]; val oy = seat[1] - rp[pelvis * 3 + 1]; val oz = seat[2] - rp[pelvis * 3 + 2]
        for (i in 0 until n) {
            val p = d.joints[i].parent
            if (p < 0) { P[i * 3] = rp[i * 3] + ox; P[i * 3 + 1] = rp[i * 3 + 1] + oy; P[i * 3 + 2] = rp[i * 3 + 2] + oz; D[i] = M3.id(); continue }
            place(i)
            var m = D[p]
            if (i in spine) {
                // lean towards the wheel and a share of the head's turn
                val k = 1f / spine.size
                m = M3.mul(M3.axis(1f, 0f, 0f, lean * k), m)
                m = M3.mul(M3.axis(0f, 0f, 1f, yaw * 0.25f * k), m)
            } else if (i in necks || i == head) {
                // the turn: a quarter in the back, the rest in the neck and head; the nod about the turned side axis
                val share = if (i == head) 0.45f else 0.3f / necks.size
                m = M3.mul(M3.axis(0f, 0f, 1f, yaw * share), m)
                val c = cos(yaw); val s = sin(yaw)
                m = M3.mul(M3.axis(c, s, 0f, pitch * (if (i == head) 0.6f else 0.4f / necks.size)), m)
            }
            D[i] = m
            // limbs: aimed by IK from here
            for (l in legs) {
                if (i == l.a) {
                    val s = floatArrayOf(P[i * 3], P[i * 3 + 1], P[i * 3 + 2])
                    val side = sign(rp[i * 3]).let { if (it == 0f) 1f else it }
                    val f = if (side > 0) feet[0] else feet[1]
                    val knee = ik(s, f, len(l.a, l.b), len(l.b, l.c), floatArrayOf(side * 0.15f, -1f, 0.6f))
                    D[i] = M3.mul(M3.swing(bone(l.a, l.b, D[p]), floatArrayOf(knee[0] - s[0], knee[1] - s[1], knee[2] - s[2])), D[p])
                } else if (i == l.b) {
                    val side = sign(rp[l.a * 3]).let { if (it == 0f) 1f else it }
                    val f = if (side > 0) feet[0] else feet[1]
                    D[i] = M3.mul(M3.swing(bone(l.b, l.c, D[p]), floatArrayOf(f[0] - P[i * 3], f[1] - P[i * 3 + 1], f[2] - P[i * 3 + 2])), D[p])
                } else if (i == l.c && l.end >= 0) {
                    // the foot flat on the deck, pointing forward
                    val b = bone(l.c, l.end, D[p]); val hl = sqrt(b[0] * b[0] + b[1] * b[1])
                    D[i] = M3.mul(M3.swing(b, floatArrayOf(b[0] * 0.3f, -max(hl, 0.08f), -0.02f)), D[p])
                }
            }
            for (a in arms) {
                if (i == a.a) {
                    val s = floatArrayOf(P[i * 3], P[i * 3 + 1], P[i * 3 + 2])
                    val side = sign(rp[i * 3]).let { if (it == 0f) 1f else it }
                    val g = if (side > 0) grips[0] else grips[1]
                    val el = ik(s, g, len(a.a, a.b), len(a.b, a.c), floatArrayOf(side * 0.8f, 0.2f, -1f))
                    D[i] = M3.mul(M3.swing(bone(a.a, a.b, D[p]), floatArrayOf(el[0] - s[0], el[1] - s[1], el[2] - s[2])), D[p])
                } else if (i == a.b) {
                    val side = sign(rp[a.a * 3]).let { if (it == 0f) 1f else it }
                    val g = if (side > 0) grips[0] else grips[1]
                    D[i] = M3.mul(M3.swing(bone(a.b, a.c, D[p]), floatArrayOf(g[0] - P[i * 3], g[1] - P[i * 3 + 1], g[2] - P[i * 3 + 2])), D[p])
                } else if (i == a.c) {
                    val side = sign(rp[a.a * 3]).let { if (it == 0f) 1f else it }
                    val gi = if (side > 0) 0 else 1
                    val mid = midKnuckle(i)
                    if (knuckles != null && palms != null && mid >= 0) {
                        // a grip: the hand aimed from the wrist (behind the rim) at the knuckles (just past it), then
                        // turned about itself so the palm faces the rim - the fingers then close round it
                        val k = knuckles[gi]
                        var m2 = M3.mul(M3.swing(bone(i, mid, D[p]), floatArrayOf(k[0] - P[i * 3], k[1] - P[i * 3 + 1], k[2] - P[i * 3 + 2])), D[p])
                        val nrm = palmNormal(i, m2)
                        if (nrm != null) {
                            val al = bone(i, mid, m2); val all = M3.len(al)
                            val ax = floatArrayOf(al[0] / all, al[1] / all, al[2] / all)
                            fun perp(v: FloatArray): FloatArray { val dd = v[0] * ax[0] + v[1] * ax[1] + v[2] * ax[2]; return floatArrayOf(v[0] - dd * ax[0], v[1] - dd * ax[1], v[2] - dd * ax[2]) }
                            val a0 = perp(nrm); val a1 = perp(palms[gi])
                            val cx = a0[1] * a1[2] - a0[2] * a1[1]; val cy = a0[2] * a1[0] - a0[0] * a1[2]; val cz = a0[0] * a1[1] - a0[1] * a1[0]
                            val ang = atan2(cx * ax[0] + cy * ax[1] + cz * ax[2], a0[0] * a1[0] + a0[1] * a1[1] + a0[2] * a1[2])
                            m2 = M3.mul(M3.axis(ax[0], ax[1], ax[2], ang), m2)
                        }
                        D[i] = m2
                    } else D[i] = M3.mul(M3.axis(1f, 0f, 0f, 0.15f), D[p])     // the wrist bent a little down onto the rim
                }
            }
            if (i in fingers || i in thumbs) {
                // curl round the rim: about the knuckles' line, towards the palm (the thumb's side)
                val hand = arms.firstOrNull { a -> var k = i; var hit = false; while (k >= 0) { if (k == a.c) { hit = true; break }; k = d.joints[k].parent }; hit }
                if (hand != null) {
                    val ax = handAxis(hand.c)
                    if (ax != null) m = M3.mul(M3.axis(ax[0], ax[1], ax[2], curl * (if (i in thumbs) 0.5f else 1f)), D[p])
                    D[i] = m
                }
            }
        }
        // each hand closes its fingers round the rim as far as they go without passing into it (hands differ in size:
        // one curl for all left some fingers through the wheel and others in the air)
        if (rimGap != null) for (a in arms) {
            val ax = handAxis(a.c) ?: continue
            // finger by finger (a short arm leaves the hand further back: its little finger wants less than its index)
            for (chain in fingerChains[a.c] ?: continue) {
                val thumb = chain[0] in thumbs
                fun curlTo(c: Float) {
                    for (j in chain) { val p = d.joints[j].parent; place(j); D[j] = M3.mul(M3.axis(ax[0], ax[1], ax[2], c * (if (thumb) 0.5f else 1f)), D[p]) }
                }
                // near last frame's answer (fine steps) plus a coarse pass over the whole range, so it can't get stuck
                // as the wheel turns: 13 tries instead of 35
                val prev = fingerBest[chain[0]]
                var best = curl; var bestS = Float.MAX_VALUE
                fun score(c: Float): Float {
                    curlTo(c)
                    var s = 0f
                    for (j in chain) {
                        val g = rimGap(P[j * 3], P[j * 3 + 1], P[j * 3 + 2])
                        if (g < 0.03f) s += (0.03f - g) * (0.03f - g) * 400f       // into the rim: the worst
                        else s += (g - 0.03f) * (g - 0.03f) * 0.5f                 // in the air: a little less closed than it could be
                    }
                    return s
                }
                fun tryC(c: Float) { val sc = score(c); if (sc < bestS) { bestS = sc; best = c } }
                if (prev == null) { var c = 0.1f; while (c <= 1.8f + 1e-4f) { tryC(c); c += 0.05f } }
                else {
                    var c = 0.1f; while (c <= 1.8f + 1e-4f) { tryC(c); c += 0.3f }
                    for (k in -3..3) tryC((prev + k * 0.05f).coerceIn(0.1f, 1.8f))
                    val mid = best; for (k in -2..2) if (k != 0) tryC((mid + k * 0.05f).coerceIn(0.1f, 1.8f))
                }
                curlTo(best)
                fingerBest[chain[0]] = best
            }
        }
        // the skin matrices
        for (i in 0 until min(n, out.size / 12)) {
            val m = D[i]; val o = i * 12
            M3.apply(m, rp[i * 3], rp[i * 3 + 1], rp[i * 3 + 2], t1)
            out[o] = m[0]; out[o + 1] = m[1]; out[o + 2] = m[2]; out[o + 3] = P[i * 3] - t1[0]
            out[o + 4] = m[3]; out[o + 5] = m[4]; out[o + 6] = m[5]; out[o + 7] = P[i * 3 + 1] - t1[1]
            out[o + 8] = m[6]; out[o + 9] = m[7]; out[o + 10] = m[8]; out[o + 11] = P[i * 3 + 2] - t1[2]
        }
        headPos[0] = P[head * 3]; headPos[1] = P[head * 3 + 1]; headPos[2] = P[head * 3 + 2]
        M3.apply(D[head], 0f, -1f, 0f, headFwd)
    }

    /** the middle finger's first joint below this hand (its knuckle), or -1 */
    /** a hand as it was last posed, through [m]: wrist, middle knuckle, out of the palm; [left] or right */
    fun handNow(left: Boolean, m: FloatArray, w: FloatArray, k: FloatArray, n: FloatArray): Boolean {
        val a = arms.firstOrNull { (rp[it.a * 3] > 0f) == left } ?: return false; val mid = midKnuckle(a.c); if (mid < 0) return false; val p = palmNormal(a.c, D[a.c]) ?: return false; val b = bone(a.c, mid, D[a.c])
        for (i in 0..2) { w[i] = m[i] * P[a.c * 3] + m[4 + i] * P[a.c * 3 + 1] + m[8 + i] * P[a.c * 3 + 2] + m[12 + i]; k[i] = w[i] + m[i] * b[0] + m[4 + i] * b[1] + m[8 + i] * b[2]; n[i] = m[i] * p[0] + m[4 + i] * p[1] + m[8 + i] * p[2] }; val l = sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]).coerceAtLeast(1e-5f); for (i in 0..2) n[i] /= l; return true }
    private fun midKnuckle(hand: Int): Int {
        val fk = kids[hand].filter { it in fingers }
        if (fk.isEmpty()) return -1
        return fk.firstOrNull { d.joints[it].name.contains("middle") || d.joints[it].name.endsWith("Finger2") } ?: fk[fk.size / 2]
    }
    /** which way the palm faces with the hand turned by [m] (unit), or null if the hand has no fingers to tell */
    private fun palmNormal(hand: Int, m: FloatArray): FloatArray? {
        val fk = kids[hand].filter { it in fingers }
        val th = kids[hand].firstOrNull { it in thumbs } ?: return null
        if (fk.size < 2) return null
        val across = bone(fk.first(), fk.last(), m); val along = bone(hand, midKnuckle(hand), m); val toThumb = bone(hand, th, m)
        var nx = along[1] * across[2] - along[2] * across[1]; var ny = along[2] * across[0] - along[0] * across[2]; var nz = along[0] * across[1] - along[1] * across[0]
        // the thumb's root sits a little on the palm's side: that tells which way the normal points
        if (nx * toThumb[0] + ny * toThumb[1] + nz * toThumb[2] < 0f) { nx = -nx; ny = -ny; nz = -nz }
        val l = sqrt(nx * nx + ny * ny + nz * nz); if (l < 1e-6f) return null
        return floatArrayOf(nx / l, ny / l, nz / l)
    }

    /** the axis the fingers of this hand curl about (posed), signed so a positive turn closes them towards the palm */
    private fun handAxis(hand: Int): FloatArray? {
        val fk = kids[hand].filter { it in fingers }
        val th = kids[hand].firstOrNull { it in thumbs } ?: return null
        if (fk.size < 2) return null
        val a = fk.first(); val b = fk.last()
        val dh = D[hand]
        val across = bone(a, b, dh)                                       // index -> pinky knuckles
        val mid = fk[fk.size / 2]
        val along = bone(hand, mid, dh)                                   // wrist -> middle knuckle
        val toThumb = bone(hand, th, dh)
        val al = M3.len(across); if (al < 1e-5f) return null
        val ax = floatArrayOf(across[0] / al, across[1] / al, across[2] / al)
        // palm normal: along x across; the thumb sits on the palm side
        val nx = along[1] * ax[2] - along[2] * ax[1]; val ny = along[2] * ax[0] - along[0] * ax[2]; val nz = along[0] * ax[1] - along[1] * ax[0]
        val s = sign(nx * toThumb[0] + ny * toThumb[1] + nz * toThumb[2])
        // a positive turn about ax moves 'along' towards -(along x ax): flip so it moves towards the palm (+s n)
        return if (s > 0) floatArrayOf(-ax[0], -ax[1], -ax[2]) else ax
    }
}

/** Draws a character's parts with the character program (bones already bound). Shared by the studio and the boat. */
object ChrDraw {
    val NO_KIT = FloatArray(12)
    fun isHead(kind: Int) = kind == ChrData.SKIN_FACE || kind == ChrData.TEETH || kind == ChrData.EYE || kind == ChrData.LASH ||
        kind == ChrData.HAIR || kind == ChrData.RB_HEAD || kind == ChrData.RB_HAIR

    fun parts(skin: Program, m: ChrModel, look: Look, noHead: Boolean, hairWind: FloatArray? = null, far: Boolean = false) {
        skin.i("uTex", 0); skin.i("uTex2", 1); skin.i("uMask", 2)
        val mh = look.p.metahuman
        val skinOn = look.skin >= 0f
        val target = if (skinOn) LookPalette.skinAt(look.skin) else floatArrayOf(0f, 0f, 0f)
        fun cloth(idx: Int) = if (idx >= 0) LookPalette.rgb(LookPalette.cloth[idx]) else null
        fun hairCol(idx: Int) = if (idx >= 0) LookPalette.rgb(LookPalette.hair[idx]) else null
        // beard and moustache follow the hair colour until the player gives them their own
        val beardCol = hairCol(if (look.beardColour >= 0) look.beardColour else look.hair)
        val shoeDefault = when (look.shoeStyle) { 1 -> 0x6B4A35; 2 -> 0x2A1D16; 3 -> 0xC8B08A; else -> 0xF1F1EE }
        val shoeCol = cloth(look.shoeColour) ?: LookPalette.rgb(shoeDefault)
        val outfit = look.topGarment > 0 && com.blazebaal.venice.core.Wardrobe.top.getOrNull(look.topGarment - 1)?.slot == "outfit" ||
            look.bottomGarment > 0 && com.blazebaal.venice.core.Wardrobe.bottom.getOrNull(look.bottomGarment - 1)?.slot == "outfit"
        /** pass: 0 the part itself, 1 sleeves redrawn from the body, 2 trouser legs from the body, 3 a jacket's inner shirt */
        fun bindPart(gp: ChrModel.GpuPart, pass: Int = 0) {
            val p = gp.p
            glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, m.tex(p.tex))
            glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, if (p.tex2.isNotEmpty()) m.tex(p.tex2) else 0)
            glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, if (p.mask.isNotEmpty()) m.tex(p.mask) else 0)
            val kind = when (pass) { 1, 3 -> ChrData.TOP; 2 -> ChrData.BOTTOM; else -> p.kind }
            skin.i("uKind", kind); skin.f("uHasOrm", if (p.tex2.isNotEmpty()) 1f else 0f); skin.f("uHasMask", if (p.mask.isNotEmpty()) 1f else 0f)
            glUniform4f(skin.loc("uBase"), p.params[0], p.params[1], p.params[2], p.params[3])
            val col: FloatArray? = when {
                pass == 1 -> cloth(look.top)
                pass == 2 -> cloth(look.bottom)
                pass == 3 -> LookPalette.rgb(LookPalette.cloth[1])          // the shirt under an open jacket
                p.kind == ChrData.SKIN_FACE || p.kind == ChrData.SKIN_BODY || p.kind == ChrData.RB_BODY || p.kind == ChrData.RB_HEAD ->
                    if (skinOn) target else null
                p.kind == ChrData.HAIR -> if (p.role == ChrData.ROLE_HAIR) hairCol(look.hair) else beardCol
                p.kind == ChrData.RB_HAIR -> hairCol(look.hair)
                p.kind == ChrData.EYE -> if (look.eyes >= 0) LookPalette.rgb(LookPalette.eyes[look.eyes]) else null
                p.kind == ChrData.TOP || p.kind == ChrData.OUTFIT -> cloth(look.top)
                p.kind == ChrData.BOTTOM -> cloth(look.bottom)
                p.kind == ChrData.SHOES -> if (p.garment && look.shoeColour < 0) null else shoeCol
                else -> null
            }
            if (col != null) glUniform4f(skin.loc("uTint"), col[0], col[1], col[2], 1f) else glUniform4f(skin.loc("uTint"), 0f, 0f, 0f, 0f)
            glUniform4f(skin.loc("uBase2"), p.params[4], p.params[5], p.params[6], 0f)
            if ((p.kind == ChrData.HAIR || p.kind == ChrData.RB_HAIR) && p.role != ChrData.ROLE_BEARD && p.role != ChrData.ROLE_MUSTACHE && hairWind != null)
                glUniform4f(skin.loc("uHairWind"), hairWind[0], hairWind[1], hairWind[2], hairWind[3])
            else glUniform4f(skin.loc("uHairWind"), 0f, 0f, 0f, 0f)
            if (p.kind == ChrData.RB_HEAD && look.hair >= 0) { val h = LookPalette.rgb(LookPalette.hair[look.hair]); glUniform4f(skin.loc("uTint2"), h[0], h[1], h[2], 1f) }
            else glUniform4f(skin.loc("uTint2"), 0f, 0f, 0f, 0f)
            // the clothing styles, for the shader's cuts and patterns (off for Rocketbox and pack garments)
            if (mh) glUniform4f(skin.loc("uStyle"), look.topStyle.toFloat(), look.bottomStyle.toFloat(), look.topPattern.toFloat(), look.bottomPattern.toFloat())
            else glUniform4f(skin.loc("uStyle"), -1f, -1f, 0f, 0f)
            skin.f("uClothPass", pass.toFloat()); skin.f("uNoCut", if (p.role == 4) 1f else 0f); skin.f("uGarment", if (p.garment) 1f else 0f)
            skin.f("uShoeStyle", look.shoeStyle.toFloat())
            glUniform4f(skin.loc("uMetrics"), m.metrics[0], m.metrics[1], m.metrics[2], m.metrics[3])
            skin.f("uInflate", when {
                pass == 1 -> if (look.topStyle == 3) 0.012f else if (look.topPattern >= com.blazebaal.venice.core.ClothStyles.POLICE_SHIRT) 0.011f else 0.007f
                pass == 2 -> if (look.bottomStyle == 3) 0.0035f else 0.009f
                pass == 3 -> 0f
                p.kind == ChrData.TOP && !p.garment -> when (look.topStyle) { 3 -> 0.014f; 4 -> 0.012f; 5 -> 0.004f; else -> 0f }
                p.garment -> when (p.kind) { ChrData.SHOES -> 0.002f; ChrData.TOP, ChrData.OUTFIT -> 0.007f; else -> 0.003f }  // layer separation: tops proud of bottoms, plus motion headroom
                else -> 0f
            })
            if (p.twoSided) glDisable(GL_CULL_FACE) else { glEnable(GL_CULL_FACE); glCullFace(GL_BACK) }
            glBindVertexArray(gp.vao)
        }
        fun drawPart(gp: ChrModel.GpuPart) {
            if (far && gp.farN > 0) {
                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, gp.farIbo); glDrawElements(GL_TRIANGLES, gp.farN, GL_UNSIGNED_INT, 0)
                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, gp.ibo)                     // the VAO remembers it
            } else glDrawElements(GL_TRIANGLES, gp.p.nIdx, if (gp.p.idx32) GL_UNSIGNED_INT else GL_UNSIGNED_SHORT, 0)
        }
        fun shown(gp: ChrModel.GpuPart) = !(noHead && isHead(gp.p.kind)) && !(far && (gp.p.kind == ChrData.LASH || gp.p.kind == ChrData.TEETH))
        glFrontFace(GL_CCW)
        skin.f("uCut", 0f); skin.f("uPass", 0f)
        // a jacket's inner shirt first, then everything opaque, then the cloth redrawn over arms and legs
        if (mh && look.topStyle == 4 && look.topGarment == 0)
            for (gp in m.parts) if (shown(gp) && gp.p.kind == ChrData.TOP && !gp.p.garment) { bindPart(gp, 3); drawPart(gp) }
        for (gp in m.parts) if (shown(gp) && !gp.p.blend && !gp.p.alphaTest) { bindPart(gp); drawPart(gp) }
        if (mh) {
            val body = m.parts.firstOrNull { it.p.kind == ChrData.SKIN_BODY }
            if (body != null && shown(body)) {
                if (look.topStyle >= 2 && look.topGarment == 0 && !outfit) { bindPart(body, 1); drawPart(body) }
                if (look.bottomStyle in 1..3 && look.bottomGarment == 0 && !outfit) { bindPart(body, 2); drawPart(body) }
            }
        }
        for (gp in m.parts) if (shown(gp) && gp.p.alphaTest) { bindPart(gp); skin.f("uCut", 0.5f); skin.f("uPass", 0f); drawPart(gp) }
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        for (gp in m.parts) if (shown(gp) && gp.p.blend) { bindPart(gp); skin.f("uCut", 0.02f); skin.f("uPass", if (gp.p.alphaTest) 1f else 0f); drawPart(gp) }
        glDepthMask(true); glDisable(GL_BLEND); glDisable(GL_CULL_FACE)
        glBindVertexArray(0)
        for (u in 0..3) { glActiveTexture(GL_TEXTURE0 + u); glBindTexture(GL_TEXTURE_2D, 0) }
        glActiveTexture(GL_TEXTURE0)
    }
}

/**
 * The player's character on their boat. Loads the saved look's preset on a worker thread (half-size pictures: it
 * is never seen closer than the helm), poses it at the helm every frame and draws it lit by the sun.
 */
class Driver(private val ctx: Context) {
    private val skin = Program(CharacterStudio.VS, CharacterStudio.FS, "driver")
    private val boneTex: Int
    private val boneBuf: FloatBuffer = ByteBuffer.allocateDirect(CharacterStudio.MAXJ * 48).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "driver").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private var loading: Future<ChrData>? = null
    private val gate = LoadGate<Look>()   // coalesced latest look, no stale queue, no failed-load retry loop
    private var model: ChrModel? = null
    private var poser: Poser? = null
    private var pose = FloatArray(0)
    var look = Look(); private set
    /** the eyes this frame (world), for the helm view; NaN when there is no one */
    val eye = floatArrayOf(Float.NaN, 0f, 0f)
    private var yawS = 0f; private var pitchS = 0f

    init {
        val a = IntArray(1); glGenTextures(1, a, 0); boneTex = a[0]
        glBindTexture(GL_TEXTURE_2D, boneTex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA32F, CharacterStudio.MAXJ * 3, 1, 0, GL_RGBA, GL_FLOAT, null)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glBindTexture(GL_TEXTURE_2D, 0)
    }

    val ready get() = model != null && poser?.ok == true

    /** the look to show (a saved code); empty = nobody at the helm */
    fun want(code: String) {
        val l = if (code.isEmpty()) null else Look.decode(code)
        if (l == null) { release(); return }
        look = l
        if (gate.want(l.modelKey(), l))
            loading = worker.submit<ChrData> { ChrData.loadLook(ctx, l, true) }
    }

    private fun poll() {
        val f = loading ?: return
        if (!f.isDone) return
        loading = null
        val d = try { f.get() } catch (e: Exception) { android.util.Log.e("Venice", "driver load", e); null }
            catch (e: OutOfMemoryError) { android.util.Log.e("Venice", "driver load OOM", e); null }
        if (d != null) { model?.release(); model = ChrModel(d); poser = Poser(d); pose = FloatArray(d.joints.size * 12) }
        gate.finished(d != null)?.let { (_, q) -> want(q.encode()) }
    }

    fun release() { flickFail(); loading?.cancel(true); loading = null; gate.reset(); model?.release(); model = null; poser = null; eye[0] = Float.NaN; posed = false }
    fun shutdown() { release(); worker.shutdownNow() }
    fun dropContext() { loading?.cancel(true); worker.shutdownNow() }

    // ---- the helm, in the boat's own frame (metres; x forward, y to port, z up), from tools/blender/build_boat.py:
    // mesh (x, y, z) -> ((x * KX - MESH_CX) * SCALE, y * KY * SCALE, z * SCALE) for x > 0
    /** in a taxi (the Lavori shift and its preview) the helm is the taxi's, in the boat's own metres */
    var taxi = false
    /** a bought boat's own helm (core/Helms, boat metres): its seat, its wheel or tiller, its feet. Null: the starter's
     *  (or the taxi's) as before */
    var helm: com.blazebaal.venice.core.Helms.Helm? = null
    /** somebody being chased: how far they crouch behind the wheel (0..1), and hold both hands up (0..1) */
    var duck = 0f; var handsUp = 0f
    /** the start in progress: what it is, seconds since the request (-1 none), on or off, the engine running before */
    private var startT = -1f; private var startOn = true; private var startRunning = false
    private var startDef: com.blazebaal.venice.core.Helms.Start? = null
    fun startEngine(def: com.blazebaal.venice.core.Helms.Start, on: Boolean) { startDef = def; startOn = on; startRunning = !on; flickFail(); startT = 0f }
    // ---- a switch flicked: the hand leaves the wheel, the finger pushes the lever up or down, the hand comes back
    private var flickT = -1f; private val flickP = FloatArray(3); private val flickN = FloatArray(3); private val flickU = FloatArray(3); private var flickSide = 1; private var flickUp = 1f; private var flickHit: (() -> Unit)? = null; private var flickHold = 0f
    private var flickGo = FLICK_GO
    val busy get() = flickT >= 0f || startT >= 0f
    /** [p] the lever (boat frame), [n] out of its panel, [u] the panel's up; [up]: pushed up (on); [hold] s kept there;
     *  [hit] when the finger gets there. False: the hands are busy, or there is no one */
    fun flick(p: FloatArray, n: FloatArray, u: FloatArray, up: Boolean, hold: Float = 0f, go: Float = FLICK_GO, hit: () -> Unit): Boolean {
        if (busy || !ready || !posed) return false
        p.copyInto(flickP); n.copyInto(flickN); u.copyInto(flickU); flickUp = if (up) 1f else -1f; flickHold = hold; flickGo = go; flickHit = hit; flickT = 0f
        flickSide = if (helm?.tiller != null) 0 else if (p[1] > (helm?.wheel?.get(1) ?: if (taxi) TAXI_WHEEL[1] else 0f) + 0.10f) 0 else 1
        return true
    }
    private fun flickFail() { flickT = -1f; flickHit?.let { flickHit = null; it() } }
    /** the right hand put somewhere (a pistol held up), and the left brought to it (a magazine): boat frame; [w], [left]: how much, 0..1 */
    class Reach { val wrist = FloatArray(3); val knuckles = FloatArray(3); val palm = FloatArray(3); var w = 0f; val wrist2 = FloatArray(3); val knuckles2 = FloatArray(3); val palm2 = FloatArray(3); var left = 0f
        /** what the right hand closes round (the frame's own): the ends of the grip's middle line; the fingers stop at it */ val g0 = FloatArray(3); val g1 = FloatArray(3); var grip = false
        /** the right hand as it came out (the world): the wrist, the knuckles, out of the palm */ val gotW = FloatArray(3); val gotK = FloatArray(3); val gotP = FloatArray(3); var got = false }
    var reach: Reach? = null
    private val goal = com.blazebaal.venice.core.Helms.Goal()
    private val metric get() = taxi || helm != null
    private fun bx(x: Float) = if (metric) x else (x * Boat.KX - Boat.MESH_CX) * Boat.SCALE
    private fun by(y: Float) = if (metric) y else y * Boat.KY * Boat.SCALE
    private fun bz(z: Float) = if (metric) z else z * Boat.SCALE
    /** where the person sits: the front half of the helm cushion, in line with the wheel (the taxi: its helm seat) */
    private val seatRun = floatArrayOf(((1.36f * Boat.KX - Boat.MESH_CX) * Boat.SCALE), WHEEL_Y * Boat.KY * Boat.SCALE, 0.49f * Boat.SCALE)
    private val seatB get() = helm?.seat ?: if (taxi) TAXI_SEAT else seatRun
    private val wX get() = helm?.wheel?.get(0) ?: if (taxi) TAXI_WHEEL[0] else WHEEL_X
    private val wY get() = helm?.wheel?.get(1) ?: if (taxi) TAXI_WHEEL[1] else WHEEL_Y
    private val wZ get() = helm?.wheel?.get(2) ?: if (taxi) TAXI_WHEEL[2] else WHEEL_Z
    private val wR get() = helm?.wheel?.get(3) ?: if (taxi) TAXI_WHEEL[3] else WHEEL_R
    // the wheel's 'up' and its axis towards the driver (the bought hulls lean theirs the other way)
    private val upX get() = helm?.up?.get(0) ?: DASH_X
    private val upZ get() = helm?.up?.get(1) ?: DASH_Z
    private val twX get() = helm?.toward?.get(0) ?: NX
    private val twZ get() = helm?.toward?.get(1) ?: NZ

    /** a point of the boat (its frame) into this character's model space (it faces the bow: -Y is forward) */
    private fun toModel(b: FloatArray, h: Float) = floatArrayOf((b[1] - seatB[1]) / h, -(b[0] - seatB[0]) / h, (b[2] - seatB[2]) / h)

    private val model4 = FloatArray(16)
    /** how far a point (this character's model space) is from the middle of the wheel's rim tube, in metres-ish
     *  (the wheel's own units; it is stretched a little with the hull) */
    private var gapH = 1f
    private val gap: (Float, Float, Float) -> Float = { x, y, z ->
        val h = gapH
        val bX = seatB[0] - h * y; val bY = seatB[1] + h * x; val bZ = seatB[2] + h * z
        val mx = if (metric) bX - wX else (bX / Boat.SCALE + Boat.MESH_CX) / Boat.KX - wX
        val my = if (metric) bY - wY else bY / (Boat.SCALE * Boat.KY) - wY
        val mz = if (metric) bZ - wZ else bZ / Boat.SCALE - wZ
        val al = mx * twX + mz * twZ
        val rx = mx - al * twX; val rz = mz - al * twZ
        // the rim turns with the wheel, but it is a circle: turning doesn't move it
        val rim = hypot(al, sqrt(rx * rx + my * my + rz * rz) - wR); val q = reach
        // a gun's grip is far from the wheel: whichever is nearer is what this finger closes round
        if (q == null || !q.grip || q.w < 0.3f) rim else { val dx = q.g1[0] - q.g0[0]; val dy = q.g1[1] - q.g0[1]; val dz = q.g1[2] - q.g0[2]; val t = (((bX - q.g0[0]) * dx + (bY - q.g0[1]) * dy + (bZ - q.g0[2]) * dz) / max(1e-6f, dx * dx + dy * dy + dz * dz)).coerceIn(-0.3f, 1.3f); val ex = bX - q.g0[0] - dx * t; val ey = bY - q.g0[1] - dy * t; val ez = bZ - q.g0[2] - dz * t; min(rim, sqrt(ex * ex + ey * ey + ez * ez) + 0.004f) }
    }

    /**
     * Poses (call before the camera is placed). [frame] the boat's frame (world from boat, no mesh scale); [wheel]
     * the wheel's turn (radians, + = anticlockwise as the driver sees it); [lookYaw] / [lookPitch] where the camera
     * looks relative to the bow (radians; pitch + = down).
     */
    fun update(frame: FloatArray, wheel: Float, lookYaw: Float, lookPitch: Float, dt: Float, speed: Float = 0f, visible: Boolean = true) {
        poll()
        if (!visible) return                       // out of view: keep the last pose, skip the work
        val m = model ?: return; val ps = poser ?: return
        if (!ps.ok) return
        if (m.data.id == look.preset) m.applyFace(look.faceWeights())
        val h = look.height; gapH = h
        // the head follows the camera, but a person can't look straight behind: about 115 deg each way at most
        val yawT = lookYaw.coerceIn(-2.0f, 2.0f); val pitchT = lookPitch.coerceIn(-0.75f, 0.75f)
        val kk = 1f - exp(-dt * 12f)
        yawS += (yawT - yawS) * kk; pitchS += (pitchT - pitchS) * kk
        // the wheel's grips (10 and 2 o'clock, turned with the wheel), the wrists just off the rim towards the driver
        // the rim point at 10 and 2 o'clock (turned with the wheel), its outward direction, and the wheel's axis
        // towards the driver (all in the wheel's own, unstretched units, then through the boat's stretch)
        fun rim(gi: Int, out: Float, toward: Float): FloatArray {
            val side = if (gi == 0) 1f else -1f                    // +X in model space = to port
            val a = Math.toRadians(58.0).toFloat() * side + wheel
            val r = wR + out
            return toModel(floatArrayOf(bx(wX + r * cos(a) * upX + twX * toward), by(wY + r * sin(a)), bz(wZ + r * cos(a) * upZ + twZ * toward)), h)
        }
        val grips = Array(2) { gi -> rim(gi, 0.045f, 0.06f) }                      // the wrist: behind and outside the rim
        val knuck = Array(2) { gi -> rim(gi, 0.035f, -0.02f) }                     // the knuckles: just past the rim
        val palms = Array(2) { gi ->                                               // the palm faces the hub
            val o = rim(gi, 0f, 0f); val c = rim(gi, -wR, 0f)
            val v = floatArrayOf(c[0] - o[0], c[1] - o[1], c[2] - o[2]); val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
            floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
        }
        // a tiller boat: the right hand on the tiller's grip (the palm down on it), the left on the knee
        helm?.tiller?.let { tg ->
            val gp = toModel(floatArrayOf(tg[0] - 0.05f, tg[1] - 0.04f, tg[2] + 0.03f), h); val kp = toModel(floatArrayOf(tg[0] + 0.03f, tg[1], tg[2] + 0.01f), h)
            for (q in 0..2) { grips[1][q] = gp[q]; knuck[1][q] = kp[q] }
            palms[1][0] = 0f; palms[1][1] = 0f; palms[1][2] = -1f
            val st = helm!!.seat
            val kw = toModel(floatArrayOf(st[0] + 0.22f, st[1] + 0.16f, st[2] + 0.13f), h); val kk = toModel(floatArrayOf(st[0] + 0.32f, st[1] + 0.17f, st[2] + 0.11f), h)
            for (q in 0..2) { grips[0][q] = kw[q]; knuck[0][q] = kk[q] }
            palms[0][0] = 0f; palms[0][1] = 0f; palms[0][2] = -1f
        }
        if (handsUp > 0.01f) for (gi in 0..1) {
            // both hands up beside the head, the palms forward
            val sd = if (gi == 0) 1f else -1f; val st = seatB
            val w = toModel(floatArrayOf(st[0] + 0.16f, st[1] + sd * 0.34f, st[2] + 0.86f), h); val k2 = toModel(floatArrayOf(st[0] + 0.17f, st[1] + sd * 0.36f, st[2] + 0.98f), h)
            for (q in 0..2) { grips[gi][q] += (w[q] - grips[gi][q]) * handsUp; knuck[gi][q] += (k2[q] - knuck[gi][q]) * handsUp; palms[gi][q] += ((if (q == 1) -1f else 0f) - palms[gi][q]) * handsUp }
        }
        // the engine's start: the hand leaves the wheel (or the tiller), goes to the key / button / cord and works it on the
        // same timeline as the parts (core/Helms), then comes back
        val sd = startDef
        if (startT >= 0f && sd != null) {
            startT += dt
            if (startT > sd.duration(startOn)) startT = -1f
            else {
                com.blazebaal.venice.core.Helms.goal(sd, startT, startOn, startRunning, goal)
                val w = goal.w; val hi = sd.hand.coerceIn(0, 1)
                if (w > 0f) {
                    val f = goal.face; val tp = goal.tip
                    // the wrist out from the surface along its face (a little to the hand's own side), the fingertips on it
                    val side = if (hi == 1) -1f else 1f
                    val wrist = toModel(floatArrayOf(tp[0] + f[0] * 0.10f, tp[1] + f[1] * 0.10f + side * 0.02f, tp[2] + f[2] * 0.10f + 0.02f), h)
                    val tip = toModel(floatArrayOf(tp[0] + f[0] * 0.012f, tp[1] + f[1] * 0.012f, tp[2] + f[2] * 0.012f), h)
                    // the palm faces across the key (a pinch), rolled round the forearm by the turn
                    val ax = floatArrayOf(tip[0] - wrist[0], tip[1] - wrist[1], tip[2] - wrist[2]); val al = sqrt(ax[0] * ax[0] + ax[1] * ax[1] + ax[2] * ax[2]).coerceAtLeast(1e-4f)
                    for (q in 0..2) ax[q] /= al
                    val ref = if (abs(ax[2]) < 0.8f) floatArrayOf(0f, 0f, 1f) else floatArrayOf(1f, 0f, 0f)
                    // a vector across the forearm: the palm's rest, then the roll
                    val px0 = floatArrayOf(ax[1] * ref[2] - ax[2] * ref[1], ax[2] * ref[0] - ax[0] * ref[2], ax[0] * ref[1] - ax[1] * ref[0])
                    val pl0 = sqrt(px0[0] * px0[0] + px0[1] * px0[1] + px0[2] * px0[2]).coerceAtLeast(1e-4f); for (q in 0..2) px0[q] = px0[q] / pl0 * -side
                    val palm = FloatArray(3); M3.apply(M3.axis(ax[0], ax[1], ax[2], goal.roll * -side), px0[0], px0[1], px0[2], palm)
                    for (q in 0..2) {
                        grips[hi][q] += (wrist[q] - grips[hi][q]) * w
                        knuck[hi][q] += (tip[q] - knuck[hi][q]) * w
                        palms[hi][q] += (palm[q] - palms[hi][q]) * w
                    }
                    val pl = sqrt(palms[hi][0] * palms[hi][0] + palms[hi][1] * palms[hi][1] + palms[hi][2] * palms[hi][2]).coerceAtLeast(1e-4f)
                    for (q in 0..2) palms[hi][q] /= pl
                }
            }
        }
        if (flickT >= 0f) {
            flickT += dt; val a = flickGo; val b = a + 0.10f + flickHold; val hi = flickSide
            if (flickT >= a + 0.05f) flickHit?.let { flickHit = null; it() }
            fun sm(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
            val w = if (flickT < a) sm(flickT / a) else if (flickT < b) 1f else 1f - sm((flickT - b) / 0.26f)
            // the fingertip starts on one side of the lever and ends on the other
            val k = (sm((flickT - a) / 0.09f) * 2f - 1f) * flickUp * 0.013f; val f = flickN; val u = flickU; val side = if (hi == 1) -1f else 1f
            val tip = toModel(FloatArray(3) { flickP[it] + f[it] * 0.020f + u[it] * k }, h)
            val wrist = toModel(floatArrayOf(flickP[0] + f[0] * 0.105f - u[0] * 0.075f, flickP[1] + f[1] * 0.105f + side * 0.015f, flickP[2] + f[2] * 0.105f - u[2] * 0.075f), h)
            // the palm down on the panel
            val pl = toModel(FloatArray(3) { seatB[it] - f[it] * h }, h)
            for (q in 0..2) { grips[hi][q] += (wrist[q] - grips[hi][q]) * w; knuck[hi][q] += (tip[q] - knuck[hi][q]) * w; palms[hi][q] += (pl[q] - palms[hi][q]) * w }
            val l = sqrt(palms[hi][0] * palms[hi][0] + palms[hi][1] * palms[hi][1] + palms[hi][2] * palms[hi][2]).coerceAtLeast(1e-4f); for (q in 0..2) palms[hi][q] /= l
            if (flickT > b + 0.26f) flickT = -1f
        }
        reach?.let { q -> for (hi in 0..1) { val w = if (hi == 1) q.w else q.left; if (w <= 0f) continue; val a = toModel(if (hi == 1) q.wrist else q.wrist2, h); val b = toModel(if (hi == 1) q.knuckles else q.knuckles2, h); val n = if (hi == 1) q.palm else q.palm2; val pl = toModel(FloatArray(3) { seatB[it] + n[it] * h }, h)
            for (k in 0..2) { grips[hi][k] += (a[k] - grips[hi][k]) * w; knuck[hi][k] += (b[k] - knuck[hi][k]) * w; palms[hi][k] += (pl[k] - palms[hi][k]) * w }; val l = sqrt(palms[hi][0] * palms[hi][0] + palms[hi][1] * palms[hi][1] + palms[hi][2] * palms[hi][2]).coerceAtLeast(1e-4f); for (k in 0..2) palms[hi][k] /= l } }
        val fX = helm?.feet?.get(0) ?: if (taxi) 0.66f else 1.62f; val fZ = helm?.feet?.get(1) ?: if (taxi) 0.32f else 0.17f
        val feet = arrayOf(toModel(floatArrayOf(bx(fX), by(wY + 0.12f), bz(fZ)), h), toModel(floatArrayOf(bx(fX), by(wY - 0.12f), bz(fZ)), h))
        val seat = floatArrayOf(0f, 0f, 0.095f / h)
        ps.seated(seat, grips, feet, yawS, pitchS + 0.35f * duck, 0.32f + 0.55f * duck, if (handsUp > 0.4f) 0.12f else 1.0f, pose, knuck, palms, if (handsUp > 0.4f) null else gap)
        // ---- model: the boat's frame, to the seat, turned to face the bow, the person's height
        var mm = Mat4.mul(frame, Mat4.translation(seatB[0], seatB[1], seatB[2]))
        mm = Mat4.mul(mm, Mat4.rotZ(PI.toFloat() / 2f))
        val s = Mat4.identity(); s[0] = h; s[5] = h; s[10] = h
        mm = Mat4.mul(mm, s)
        mm.copyInto(model4)
        reach?.let { q -> q.got = ps.handNow(false, mm, q.gotW, q.gotK, q.gotP) }
        // the eyes: a little in front of and above the head joint, along the face
        val ex = ps.headPos[0] + ps.headFwd[0] * 0.09f; val ey = ps.headPos[1] + ps.headFwd[1] * 0.09f; val ez = ps.headPos[2] + 0.07f
        eye[0] = mm[0] * ex + mm[4] * ey + mm[8] * ez + mm[12]; eye[1] = mm[1] * ex + mm[5] * ey + mm[9] * ez + mm[13]; eye[2] = mm[2] * ex + mm[6] * ey + mm[10] * ez + mm[14]
        // the air over the boat: the ends of long hair stream back (model space: +Y is aft), more the faster
        time += dt
        val sp = (abs(speed) / 30f).coerceIn(0f, 1f)
        windS += (sp - windS) * (1f - exp(-dt * 2f))
        hairWind[0] = 0f; hairWind[1] = 0.04f + 0.30f * windS; hairWind[2] = 0f; hairWind[3] = time
        hairTop = ps.headPos[2] + 0.1f
        posed = true
    }
    private var posed = false
    private var time = 0f; private var windS = 0f
    private val hairWind = FloatArray(4); private var hairTop = 0f

    /** what a police officer wears (core/PoliceKit): the cap's and vest's numbers for the shader, null: nothing */
    var kit: FloatArray? = null
    /** the character on show, for whoever fits something to it */
    val chr: ChrData? get() = if (posed) model?.data else null
    /** where a mesh built in the bind pose goes to hang on joint [j] (world, column-major); false: nobody yet */
    fun jointMatrix(j: Int, out: FloatArray): Boolean { if (!posed || j * 12 + 12 > pose.size) return false; com.blazebaal.venice.core.PoliceKit.joint(model4, pose, j, out); return true }

    /** draws the pose of update() lit by the sun. [noHead]: the helm view, the camera is inside the head */
    fun draw(vp: FloatArray, noHead: Boolean, sunDir: FloatArray, sunCol: FloatArray, skyAmb: FloatArray, cam: FloatArray, k: Float) {
        val m = model ?: return
        if (!posed) return
        boneBuf.clear(); boneBuf.put(pose, 0, min(pose.size, CharacterStudio.MAXJ * 12)); boneBuf.flip()
        glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D, boneTex)
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, boneBuf.limit() / 4, 1, GL_RGBA, GL_FLOAT, boneBuf)
        skin.use(); skin.i("uBones", 3)
        skin.mat4("uVP", vp); skin.mat4("uModel", model4)
        skin.vec3("uCam", cam[0], cam[1], cam[2])
        skin.f("uBuild", if (look.build >= 0f) look.build * 0.028f else look.build * 0.014f)
        skin.f("uK", k); skin.f("uWorld", 1f)
        skin.vec3("uSunDir", sunDir); skin.vec3("uSunCol", sunCol[0], sunCol[1], sunCol[2]); skin.vec3("uSkyAmb", skyAmb[0], skyAmb[1], skyAmb[2])
        skin.f("uHairTop", hairTop); glUniform4fv(skin.loc("uKit[0]"), 3, kit ?: ChrDraw.NO_KIT, 0)
        ChrDraw.parts(skin, m, look, noHead, hairWind)
        glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D, 0); glActiveTexture(GL_TEXTURE0)
    }

    companion object {
        /** the hand's way to a switch (s) */
        const val FLICK_GO = 0.24f
        // the wheel (mesh units, before the hull stretch): see build_console() in build_boat.py
        const val DASH_X = 0.8480f; const val DASH_Z = 0.5300f          // the dash's slope = the wheel's 'up'
        const val NX = -0.5300f; const val NZ = 0.8480f                 // the wheel's axis, towards the driver
        // the boat file has the wheel 13 cm to starboard of the console; it is moved to the console's middle (and the
        // driver with it) when the boat loads - WHEEL_Y_FILE finds it, WHEEL_Y is where it is drawn and held
        const val WHEEL_X = 1.8010f; const val WHEEL_Y = 0f; const val WHEEL_Y_FILE = -0.13f; const val WHEEL_Z = 0.9785f
        const val WHEEL_R = 0.170f
        /** the taxi's helm, boat metres: the seat cushion's top; the wheel's centre and radius */
        // the helm is in the open cockpit ahead of the cabin, to starboard (tools/blender/boats/taxi_geo.py build_helm:
        // seat at XW-0.95, wheel at XW-0.55, y -0.48): there the driver sees out over the windscreen
        val TAXI_SEAT = floatArrayOf(1.0f, -0.48f, 0.87f)
        val TAXI_WHEEL = floatArrayOf(1.40f, -0.48f, 1.0f, 0.20f)
    }
}
