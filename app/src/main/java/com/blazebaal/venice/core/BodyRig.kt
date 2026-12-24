// A character's skeleton as the poser needs it: which joint is which (MetaHuman and Rocketbox names), how long the bones
// are, how thick the fingers' and the palm's flesh is (measured from the skin), and for each kind and size of grip how far
// every finger closes until it touches. Model space of the .chr files: +X the person's left, -Y forward, +Z up, metres.
package com.blazebaal.venice.core

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class BodyRig(val names: Array<String>, val parent: IntArray, /** joints' places in the bind pose, 3 each */ val rest: FloatArray) {
    val n = names.size
    private fun j(a: String, b: String): Int { for (i in 0 until n) if (names[i] == a || names[i] == b) return i; return -1 }
    val head = j("head", "Bip01 Head")
    // [0] left (+X), [1] right
    val clav = intArrayOf(j("clavicle_l", "Bip01 L Clavicle"), j("clavicle_r", "Bip01 R Clavicle"))
    val upper = intArrayOf(j("upperarm_l", "Bip01 L UpperArm"), j("upperarm_r", "Bip01 R UpperArm"))
    val fore = intArrayOf(j("lowerarm_l", "Bip01 L Forearm"), j("lowerarm_r", "Bip01 R Forearm"))
    val hand = intArrayOf(j("hand_l", "Bip01 L Hand"), j("hand_r", "Bip01 R Hand"))
    val thigh = intArrayOf(j("thigh_l", "Bip01 L Thigh"), j("thigh_r", "Bip01 R Thigh"))
    val calf = intArrayOf(j("calf_l", "Bip01 L Calf"), j("calf_r", "Bip01 R Calf"))
    val foot = intArrayOf(j("foot_l", "Bip01 L Foot"), j("foot_r", "Bip01 R Foot"))
    val toe = intArrayOf(j("ball_l", "Bip01 L Toe0"), j("ball_r", "Bip01 R Toe0"))
    /** thumb, index, middle, ring, little: three joints each, [side * 15 + finger * 3 + k] */
    val finger = IntArray(30) { i ->
        val s = i / 15; val f = (i % 15) / 3; val k = i % 3; val nm = arrayOf("thumb", "index", "middle", "ring", "pinky")[f]
        j("${nm}_0${k + 1}_${if (s == 0) "l" else "r"}", "Bip01 ${if (s == 0) "L" else "R"} Finger$f${if (k == 0) "" else "$k"}")
    }
    /** the back's joints that bend, bottom first, up to the one the collarbones hang from (never those the legs hang from) */
    val spine: IntArray
    val spineShare: FloatArray
    /** between the back and the head */
    val neck: IntArray
    val ok: Boolean
    /** the joints that move with the hips as one piece */
    val hipJoint = BooleanArray(n)
    /** the middle between the two hip joints */
    val hipRest = FloatArray(3)
    val thighLen = FloatArray(2); val calfLen = FloatArray(2); val upperLen = FloatArray(2); val foreLen = FloatArray(2)
    val footZ get() = rest[foot[0] * 3 + 2]
    val chest get() = spine[spine.size - 1]

    fun d(a: Int, b: Int, k: Int) = rest[b * 3 + k] - rest[a * 3 + k]
    private fun len(a: Int, b: Int) = sqrt(d(a, b, 0).pow(2) + d(a, b, 1).pow(2) + d(a, b, 2).pow(2))

    init {
        var good = head >= 0
        for (s in 0..1) for (a in arrayOf(clav, upper, fore, hand, thigh, calf, foot, toe)) if (a[s] < 0) good = false
        for (f in finger) if (f < 0) good = false
        for (i in 0 until n) if (parent[i] >= i) good = false
        if (good) {
            var k = parent[thigh[0]]; while (k >= 0) { hipJoint[k] = true; k = parent[k] }
            for (i in 0 until n) if (parent[i] < 0) hipJoint[i] = true
            val sp = ArrayList<Int>(); k = parent[clav[0]]; while (k >= 0 && !hipJoint[k]) { sp.add(0, k); k = parent[k] }
            if (sp.isEmpty()) good = false
            spine = sp.toIntArray()
            spineShare = when (spine.size) { 5 -> floatArrayOf(0.20f, 0.22f, 0.22f, 0.20f, 0.16f); 3 -> floatArrayOf(0.48f, 0.42f, 0.10f); else -> FloatArray(spine.size) { 1f / spine.size } }
            val nk = ArrayList<Int>(); k = parent[head]; while (k >= 0 && !hipJoint[k] && k !in spine) { nk.add(0, k); k = parent[k] }
            neck = nk.toIntArray()
            for (q in 0..2) hipRest[q] = (rest[thigh[0] * 3 + q] + rest[thigh[1] * 3 + q]) * 0.5f
            for (s in 0..1) { thighLen[s] = len(thigh[s], calf[s]); calfLen[s] = len(calf[s], foot[s]); upperLen[s] = len(upper[s], fore[s]); foreLen[s] = len(fore[s], hand[s]) }
        } else { spine = IntArray(0); spineShare = FloatArray(0); neck = IntArray(0) }
        ok = good
    }

    /** each hand's own directions in the bind pose: rows = little finger to index, out of the back, (their cross) */
    val handFrame = Array(2) { FloatArray(9) }
    /** wrist to knuckles, square to the other two */
    val along = Array(2) { FloatArray(3) }
    /** the middle of the four knuckles, from the wrist */
    val knuckle = Array(2) { FloatArray(3) }
    /** the turn axis that closes the fingers, and the thumb's own hinge */
    val curl = Array(2) { FloatArray(3) }; val thumbHinge = Array(2) { FloatArray(3) }
    /** the flesh between a finger's bone and its inner surface, per finger and piece; the last piece's length to the tip */
    val flesh = FloatArray(30) { if (it % 15 < 3) 0.010f else 0.0085f }
    val tipLen = FloatArray(10) { 0.024f }
    /** how deep the palm's surface is under the knuckles' line */
    val palm = floatArrayOf(0.014f, 0.014f)
    /** the pieces' bind angle in the curling plane (0 along the hand, + towards the palm) and across it */
    private val bindFlex = FloatArray(30); private val bindSide = FloatArray(30); private val boneLen = FloatArray(30)
    private val bd = FloatArray(3)

    init {
        if (ok) for (s in 0..1) {
            val h = hand[s]; val ix = finger[s * 15 + 3]; val pk = finger[s * 15 + 12]; val th = finger[s * 15]
            for (q in 0..2) { var m = 0f; for (f in 1..4) m += d(h, finger[s * 15 + f * 3], q); knuckle[s][q] = m / 4f }
            val k = knuckle[s]; val ax = d(pk, ix, 0); val ay = d(pk, ix, 1); val az = d(pk, ix, 2)
            var nx = k[1] * az - k[2] * ay; var ny = k[2] * ax - k[0] * az; var nz = k[0] * ay - k[1] * ax
            // the thumb's root lies on the palm's side
            if (nx * d(h, th, 0) + ny * d(h, th, 1) + nz * d(h, th, 2) > nx * k[0] + ny * k[1] + nz * k[2]) { nx = -nx; ny = -ny; nz = -nz }
            BodyMath.frame(ax, ay, az, nx, ny, nz, handFrame[s], 0)
            val hf = handFrame[s]
            val sg = if (hf[6] * k[0] + hf[7] * k[1] + hf[8] * k[2] < 0f) -1f else 1f
            for (q in 0..2) along[s][q] = hf[6 + q] * sg
            // along x palm: a positive turn takes the fingers towards the palm
            val o = along[s]; val px = -hf[3]; val py = -hf[4]; val pz = -hf[5]
            curl[s][0] = o[1] * pz - o[2] * py; curl[s][1] = o[2] * px - o[0] * pz; curl[s][2] = o[0] * py - o[1] * px
            val a = finger[s * 15]; val b = finger[s * 15 + 1]; val c = finger[s * 15 + 2]
            val tx = d(a, b, 1) * d(b, c, 2) - d(a, b, 2) * d(b, c, 1); val ty = d(a, b, 2) * d(b, c, 0) - d(a, b, 0) * d(b, c, 2); val tz = d(a, b, 0) * d(b, c, 1) - d(a, b, 1) * d(b, c, 0)
            val tl = max(1e-9f, sqrt(tx * tx + ty * ty + tz * tz))
            thumbHinge[s][0] = tx / tl; thumbHinge[s][1] = ty / tl; thumbHinge[s][2] = tz / tl
            bones(s)
        }
    }

    /** the bind direction of a finger's piece (the last one goes on from the one before) */
    private fun boneDir(s: Int, f: Int, k: Int) {
        val i = s * 15 + f * 3
        val a = finger[i + min(k, 1)]; val b = finger[i + min(k, 1) + 1]
        val l = len(a, b); for (q in 0..2) bd[q] = d(a, b, q) / l
        if (k == 2 && f > 0) { // the last bone has no child: it bends on by about 0.6 of what the middle one does
            val p = finger[i]; val m = finger[i + 1]; val l0 = len(p, m)
            for (q in 0..2) bd[q] += (bd[q] - d(p, m, q) / l0) * 0.6f
            val e = sqrt(bd[0] * bd[0] + bd[1] * bd[1] + bd[2] * bd[2]); for (q in 0..2) bd[q] /= e
        }
    }
    private fun bones(s: Int) {
        val hf = handFrame[s]; val o = along[s]
        for (f in 0..4) for (k in 0..2) {
            boneDir(s, f, k); val i = s * 15 + f * 3 + k
            bindSide[i] = asin((bd[0] * hf[0] + bd[1] * hf[1] + bd[2] * hf[2]).coerceIn(-1f, 1f))
            bindFlex[i] = atan2(-(bd[0] * hf[3] + bd[1] * hf[4] + bd[2] * hf[5]), bd[0] * o[0] + bd[1] * o[1] + bd[2] * o[2])
            boneLen[i] = if (k < 2) len(finger[i], finger[i + 1]) else tipLen[s * 5 + f]
        }
    }

    /** the flesh from the skin itself: [verts] 32 bytes each (position 3f, ... joints 4 bytes at 24, weights 4 at 28) */
    /** how far the breastbone's skin or shirt is in front of the hips' middle (m, the bind pose): how high it is when lying */
    var front = 0f; private set
    // ---- the trunk: at each height of the bind pose (from the seat to the shoulders) half as wide as it is, its front and its back; the ears, the mouth
    private val slices = 24; private val zLow get() = hipRest[2] - 0.13f; private val zHigh get() = rest[clav[0] * 3 + 2] + 0.01f
    private val wide = FloatArray(slices); private val fore0 = FloatArray(slices) { 9f }; private val aft = FloatArray(slices) { -9f }; private var trunk = false
    /** how much the heavier look blows the skin up (render/Characters: uBuild) */ var pad = 0f
    /** the ears' outermost points (left, right) and the lips, from the head joint; z 0: not measured, a middling head */
    val ear = arrayOf(floatArrayOf(0.078f, 0.012f, 0.052f), floatArrayOf(-0.078f, 0.012f, 0.052f)); val mouth = floatArrayOf(0f, -0.105f, -0.005f)
    private val armish = BooleanArray(n)
    /** the skin or shirt of the trunk: [verts] as in [measure] */
    fun measureTrunk(verts: ByteBuffer, count: Int) {
        if (!ok) return
        for (i in 0 until n) { var k = i; while (k >= 0) { if (k == upper[0] || k == upper[1] || k == thigh[0] || k == thigh[1] || k == head) { armish[i] = true; break }; k = parent[k] } }
        for (v in 0 until count) { val o = v * 32; var best = 0; for (k in 1..3) if ((verts.get(o + 28 + k).toInt() and 255) > (verts.get(o + 28 + best).toInt() and 255)) best = k; val jt = verts.get(o + 24 + best).toInt() and 255; if (jt >= n || armish[jt]) continue
            val z = verts.getFloat(o + 8); val q = ((z - zLow) / (zHigh - zLow) * (slices - 1)).roundToInt(); if (q !in 0 until slices) continue
            val x = verts.getFloat(o); val y = verts.getFloat(o + 4); wide[q] = max(wide[q], abs(x)); fore0[q] = min(fore0[q], y); aft[q] = max(aft[q], y); trunk = true }
        // a slice without a point, or a narrow one between two wide ones (a coarse skin): as its neighbours
        if (trunk) for (q in 0 until slices) if (wide[q] == 0f || fore0[q] > 8f) { val k = (0 until slices).filter { wide[it] > 0f && fore0[it] < 8f }.minByOrNull { abs(it - q) } ?: return; wide[q] = wide[k]; fore0[q] = fore0[k]; aft[q] = aft[k] }
    }
    // ---- how thick the limbs are, skin and clothes: at the upper and the lower end of the upper arm, the forearm, the thigh, the calf (left), of the head half its width, depth and height
    private val limbs = Array(4) { Array(2) { ArrayList<Float>() } }
    /** [limb * 2 + end], m of height 1 */ val thick = floatArrayOf(0.050f, 0.040f, 0.042f, 0.028f, 0.080f, 0.056f, 0.056f, 0.040f)
    fun measureLimbs(verts: ByteBuffer, count: Int) {
        if (!ok) return; val ends = arrayOf(upper to fore, fore to hand, thigh to calf, calf to foot); val which = IntArray(n) { -1 }; for (l in 0..3) for (s in 0..1) which[ends[l].first[s]] = l * 2 + s
        for (v in 0 until count step 2) { val o = v * 32; var best = 0; for (k in 1..3) if ((verts.get(o + 28 + k).toInt() and 255) > (verts.get(o + 28 + best).toInt() and 255)) best = k; val jt = verts.get(o + 24 + best).toInt() and 255; if (jt >= n || which[jt] < 0) continue
            val l = which[jt] shr 1; val s = which[jt] and 1; val a = ends[l].first[s]; val b = ends[l].second[s]; val ln = len(a, b); var t = 0f; val p = FloatArray(3) { verts.getFloat(o + it * 4) - rest[a * 3 + it] }; for (q in 0..2) t += p[q] * d(a, b, q) / ln; val f = t / ln
            val e = if (f in 0.12f..0.42f) 0 else if (f in 0.62f..0.95f) 1 else continue; var r = 0f; for (q in 0..2) { val c = p[q] - d(a, b, q) / ln * t; r += c * c }; limbs[l][e].add(sqrt(r)) }
        for (l in 0..3) for (e in 0..1) { val x = limbs[l][e]; if (x.size >= 8) { x.sort(); thick[l * 2 + e] = x[(x.size * 0.55f).toInt()].coerceIn(0.022f, 0.12f) } }
    }
    /** the face's skin: where the ears and the lips are */
    fun measureHead(verts: ByteBuffer, count: Int) {
        if (!ok) return
        val hx = rest[head * 3]; val hy = rest[head * 3 + 1]; val hz = rest[head * 3 + 2]; var nose = 9f; var nz = 0f
        for (v in 0 until count) { val o = v * 32; val x = verts.getFloat(o) - hx; val y = verts.getFloat(o + 4) - hy; val z = verts.getFloat(o + 8) - hz
            if (abs(x) < 0.02f && z > -0.03f && z < 0.09f && y < nose) { nose = y; nz = z }
            if (z > 0.0f && z < 0.10f && y > -0.04f && y < 0.06f) { if (x > ear[0][0]) { ear[0][0] = x; ear[0][1] = y; ear[0][2] = z }; if (x < ear[1][0]) { ear[1][0] = x; ear[1][1] = y; ear[1][2] = z } } }
        if (nose < 8f) { mouth[1] = nose + 0.015f; mouth[2] = nz - 0.036f }
    }
    /** a point of the bind pose ([x], [y], [z]) with [r] of flesh round it: how deep it is in the trunk (0: outside), and which way out in [o] (x, y) */
    fun inTrunk(x: Float, y: Float, z: Float, r: Float, o: FloatArray): Float {
        if (!trunk || z < zLow || z > zHigh) return 0f
        val f = (z - zLow) / (zHigh - zLow) * (slices - 1); val i = min(slices - 2, f.toInt()); val k = f - i; val w = wide[i] + (wide[i + 1] - wide[i]) * k + pad + r; val a = fore0[i] + (fore0[i + 1] - fore0[i]) * k - pad - r; val b = aft[i] + (aft[i + 1] - aft[i]) * k + pad + r
        val c = (a + b) / 2f; val h = (b - a) / 2f; val u = x / w; val v = (y - c) / h; val e = sqrt(u * u + v * v); if (e >= 1f || h < 0.02f || w < 0.02f) return 0f
        val gx = u / w; val gy = v / h; val g = max(1e-5f, sqrt(gx * gx + gy * gy)); o[0] = gx / g; o[1] = gy / g; return hypot(x, y - c) * (1f / max(0.25f, e) - 1f)
    }
    /** how far the belly and the chest are in front of the hip joints (m of height 1), clothes and all: what somebody holds before them must be at least that far out */
    val belly: Float get() { if (!trunk) return 0.11f; var m = 0f; for (q in 4..18) m = max(m, hipRest[1] - fore0[q]); return m + pad }
    fun measureFront(verts: ByteBuffer, count: Int) {
        if (!ok) return
        val top = rest[clav[0] * 3 + 2] - 0.09f
        for (i in 0 until count) { val o = i * 32; val z = verts.getFloat(o + 8); if (abs(verts.getFloat(o)) < 0.06f && z < top && z > top - 0.13f) front = max(front, hipRest[1] - verts.getFloat(o + 4)) }
    }
    fun measure(verts: ByteBuffer, count: Int) {
        if (!ok) return
        val slot = IntArray(n) { -1 }; for (i in 0 until 30) slot[finger[i]] = i
        val palmSide = IntArray(n) { -1 }; palmSide[hand[0]] = 0; palmSide[hand[1]] = 1
        val tip = FloatArray(10); val deep = Array(32) { ArrayList<Float>() }
        for (v in 0 until count) {
            val o = v * 32; var best = 0
            for (k in 1..3) if ((verts.get(o + 28 + k).toInt() and 255) > (verts.get(o + 28 + best).toInt() and 255)) best = k
            val jt = verts.get(o + 24 + best).toInt() and 255; if (jt >= n) continue
            val x = verts.getFloat(o); val y = verts.getFloat(o + 4); val z = verts.getFloat(o + 8)
            val i = slot[jt]
            if (i >= 0) {
                val s = i / 15; val f = (i % 15) / 3; val k = i % 3
                boneDir(s, f, k)
                val dx = x - rest[jt * 3]; val dy = y - rest[jt * 3 + 1]; val dz = z - rest[jt * 3 + 2]
                val t = dx * bd[0] + dy * bd[1] + dz * bd[2]
                if (k == 2) tip[s * 5 + f] = max(tip[s * 5 + f], t)
                // the inner side: square to the bone, towards the palm (the thumb: any side)
                val rx = dx - t * bd[0]; val ry = dy - t * bd[1]; val rz = dz - t * bd[2]
                if (t < 0.004f || t > (if (k < 2) boneLen[i] else 0.02f)) continue
                if (f == 0) deep[i].add(sqrt(rx * rx + ry * ry + rz * rz))
                else { val c = curl[s]; val px = c[1] * bd[2] - c[2] * bd[1]; val py = c[2] * bd[0] - c[0] * bd[2]; val pz = c[0] * bd[1] - c[1] * bd[0]; val q = rx * px + ry * py + rz * pz; if (q > 0f) deep[i].add(q) }
            } else if (palmSide[jt] >= 0) {
                val s = palmSide[jt]; val hf = handFrame[s]; val kn = knuckle[s]; val o2 = along[s]
                val dx = x - rest[jt * 3] - kn[0]; val dy = y - rest[jt * 3 + 1] - kn[1]; val dz = z - rest[jt * 3 + 2] - kn[2]
                val t = dx * o2[0] + dy * o2[1] + dz * o2[2]; val a = dx * hf[0] + dy * hf[1] + dz * hf[2]
                val q = -(dx * hf[3] + dy * hf[4] + dz * hf[5])
                if (t > -0.03f && t < 0.015f && abs(a) < 0.03f && q > 0f) deep[30 + s].add(q)
            }
        }
        for (i in 0 until 30) if (deep[i].size >= 3) { deep[i].sort(); flesh[i] = deep[i][(deep[i].size * (if (i % 15 < 3) 0.35f else 0.8f)).toInt().coerceAtMost(deep[i].size - 1)].coerceIn(0.005f, 0.014f) }
        for (i in 0 until 10) if (tip[i] > 0.008f) tipLen[i] = tip[i].coerceIn(0.012f, 0.036f)
        for (s in 0..1) { if (deep[30 + s].size >= 3) { deep[30 + s].sort(); palm[s] = deep[30 + s][(deep[30 + s].size * 0.7f).toInt()].coerceIn(0.009f, 0.028f) }; bones(s) }
        cache.clear()
    }

    /**
     * How a hand is shaped: for each finger the three pieces' angle from the hand's own line (0 straight .. pi curled right
     * back) and how much its bind splay is kept; the thumb's root as a turn (about the hand's three directions) and its two
     * hinges. [hold]: the place, from the wrist, that lands on Grip.p. Numbers, so two shapes blend.
     */
    class Shape { val a = FloatArray(12); var splay = 1f; val thumb = FloatArray(5); val hold = FloatArray(3)
        fun set(o: Shape) { o.a.copyInto(a); splay = o.splay; o.thumb.copyInto(thumb); o.hold.copyInto(hold) }
        fun mix(p: Shape, q: Shape, t: Float) {
            for (i in a.indices) a[i] = p.a[i] + (q.a[i] - p.a[i]) * t
            for (i in thumb.indices) thumb[i] = p.thumb[i] + (q.thumb[i] - p.thumb[i]) * t
            for (i in 0..2) hold[i] = p.hold[i] + (q.hold[i] - p.hold[i]) * t
            splay = p.splay + (q.splay - p.splay) * t
        }
    }

    private val rad = PI.toFloat() / 180f
    /** a hand doing nothing: a little more closed towards the little finger */
    val relaxed = Shape().also { s -> for (f in 0..3) { s.a[f * 3] = (14f + 5f * f) * rad; s.a[f * 3 + 1] = (38f + 9f * f) * rad; s.a[f * 3 + 2] = (54f + 11f * f) * rad }; s.splay = 0.7f; s.thumb[3] = 0.08f; s.thumb[4] = 0.1f }
    /** open, on its way to something */
    val open = Shape().also { s -> for (f in 0..3) { s.a[f * 3] = 6f * rad; s.a[f * 3 + 1] = 22f * rad; s.a[f * 3 + 2] = 34f * rad }; s.splay = 1f }

    // ---- the finger's places in the hand (wrist at 0, the hand unturned)
    private val m1 = FloatArray(9); private val m2 = FloatArray(9)
    /** the turn, from the bind pose, of finger [f]'s piece [k] in the hand's own space */
    fun fingerTurn(s: Int, f: Int, k: Int, sh: Shape, o: FloatArray, oo: Int) {
        val hf = handFrame[s]; val al = along[s]
        if (f == 0) {
            val t = sh.thumb
            BodyMath.turn(hf[0] * t[0] + hf[3] * t[1] + al[0] * t[2], hf[1] * t[0] + hf[4] * t[1] + al[1] * t[2], hf[2] * t[0] + hf[5] * t[1] + al[2] * t[2], o, oo)
            if (k > 0) { val h = thumbHinge[s]; BodyMath.axis(h[0], h[1], h[2], t[3] + (if (k > 1) t[4] else 0f), m1, 0); BodyMath.mul(o, oo, m1, 0, o, oo) }
            return
        }
        val i = s * 15 + f * 3 + k; val c = curl[s]
        // to the hand's line (its bind curl undone), the splay taken out about the back's direction, then closed
        BodyMath.axis(c[0], c[1], c[2], -bindFlex[i], m1, 0)
        val sd = hf[3] * (al[1] * hf[2] - al[2] * hf[1]) + hf[4] * (al[2] * hf[0] - al[0] * hf[2]) + hf[5] * (al[0] * hf[1] - al[1] * hf[0])
        BodyMath.axis(hf[3], hf[4], hf[5], -bindSide[i] * (1f - sh.splay) * sign(sd), m2, 0)
        BodyMath.mul(m2, 0, m1, 0, m1, 0)
        BodyMath.axis(c[0], c[1], c[2], sh.a[(f - 1) * 3 + k], m2, 0)
        BodyMath.mul(m2, 0, m1, 0, o, oo)
    }
    private val ft = FloatArray(9)
    /** the four points of finger [f] (three joints and the tip), from the wrist, into [o] */
    fun fingerPoints(s: Int, f: Int, sh: Shape, o: FloatArray, oo: Int = 0) {
        val i = s * 15 + f * 3; for (q in 0..2) o[oo + q] = d(hand[s], finger[i], q)
        for (k in 0..2) {
            fingerTurn(s, f, k, sh, ft, 0); boneDir(s, f, k); val l = boneLen[i + k]
            BodyMath.apply(ft, 0, bd[0] * l, bd[1] * l, bd[2] * l, o, oo + k * 3 + 3)
            for (q in 0..2) o[oo + k * 3 + 3 + q] += o[oo + k * 3 + q]
        }
    }

    // ---- closing on something
    private val cache = HashMap<Int, Shape>()
    /** the hand closed on a thing of this kind and thickness (model units; worked out once) */
    fun shape(s: Int, kind: Grip.Kind, radius: Float): Shape {
        val r = (radius * 2000f).roundToInt().coerceIn(0, 200); val key = (kind.ordinal * 1000 + r) * 2 + s
        return cache[key] ?: close(s, kind, r / 2000f).also { cache[key] = it }
    }

    /** the middle of an empty hand's palm, from the wrist */
    val cup = Array(2) { s -> FloatArray(3).also { if (ok) at(s, 0f, 0.028f, it) } }
    private val fp = FloatArray(12); private val ip = FloatArray(12)
    /** a point of the hand: so far along it, so deep out of the palm, from the knuckles' middle */
    private fun at(s: Int, a: Float, depth: Float, o: FloatArray) { val hf = handFrame[s]; for (q in 0..2) o[q] = knuckle[s][q] + along[s][q] * a - hf[3 + q] * depth }

    private fun close(s: Int, kind: Grip.Kind, r: Float): Shape {
        val sh = Shape(); val h = sh.hold; val al = along[s]; val hf = handFrame[s]
        sh.splay = 0f
        val flat = kind == Grip.Kind.FLAT
        when (kind) {
            Grip.Kind.WRAP, Grip.Kind.GUN -> at(s, (0.016f - 0.35f * r).coerceAtLeast(0f), palm[s] + r, h)
            // the edge lies in the bend of the fingers, not in the palm
            Grip.Kind.HOOK -> { val a = 38f * rad; var l = 0f; var fl = 0f; for (f in 1..4) { l += boneLen[s * 15 + f * 3] / 4f; fl += flesh[s * 15 + f * 3] / 4f }
                val u = l * 0.72f; at(s, u * cos(a) - (r + fl) * sin(a), u * sin(a) + (r + fl) * cos(a), h) }
            Grip.Kind.FLAT -> { at(s, -0.03f, palm[s] + 0.001f, h); sh.splay = 0.8f }
            Grip.Kind.PINCH -> {
                // index and middle bent to meet the thumb: the thing is against the index's pad
                for (f in 0..3) { val c = if (f < 2) f * 3f else 14f + f * 5f; sh.a[f * 3] = (42f + c) * rad; sh.a[f * 3 + 1] = (84f + c * 1.6f) * rad; sh.a[f * 3 + 2] = (108f + c * 2f) * rad }
                sh.splay = 0.15f
                fingerPoints(s, 1, sh, fp); fingerPoints(s, 2, sh, ip)
                val b = sh.a[2]; val fl = flesh[s * 15 + 5] + r
                for (q in 0..2) h[q] = (fp[6 + q] * 0.45f + fp[9 + q] * 0.55f) * 0.7f + (ip[6 + q] * 0.45f + ip[9 + q] * 0.55f) * 0.3f + (-al[q] * sin(b) - hf[3 + q] * cos(b)) * fl
            }
        }
        if (kind != Grip.Kind.PINCH) for (f in 1..4) {
            val i = (f - 1) * 3
            for (k in 0..2) {
                // each piece turns on from the one before until it touches, or as far as the joint goes
                val from = if (k == 0) -8f * rad else sh.a[i + k - 1] - (if (flat) 6f * rad else 0f)
                val room = when { kind == Grip.Kind.HOOK && k == 0 -> 46f; k == 0 -> 88f; k == 1 -> 108f; else -> 62f } * rad
                var a = from; var hit = false; val step = 4f * rad
                while (a < from + room) { for (m in k..2) sh.a[i + m] = a; if (touches(s, f, k, sh, flat, r)) { hit = true; break }; a += step }
                if (hit) { var lo = max(from, a - step); var hi = a; repeat(9) { val mid = (lo + hi) * 0.5f; for (m in k..2) sh.a[i + m] = mid; if (touches(s, f, k, sh, flat, r)) hi = mid else lo = mid }; a = lo }
                else a = from + room * (if (k == 2) 0.75f else 1f)
                for (m in k..2) sh.a[i + m] = a
            }
        }
        if (kind == Grip.Kind.GUN) trigger(s, r, sh)
        thumb(s, kind, r, sh)
        return sh
    }

    /** the index off the grip and its pad on the trigger: the two bends that bring it nearest, without going into the grip */
    private fun trigger(s: Int, r: Float, sh: Shape) {
        val hf = handFrame[s]; val h = sh.hold; val q = FloatArray(3); val f = FloatArray(3); val u = FloatArray(3); val to = FloatArray(3); val fl = flesh[s * 15 + 5]
        // the gun as core/GunHold.hang lays it in this hand
        val y0 = -hf[3]; val y1 = -hf[4]; val y2 = -hf[5]; q[0] = y1 * hf[2] - y2 * hf[1]; q[1] = y2 * hf[0] - y0 * hf[2]; q[2] = y0 * hf[1] - y1 * hf[0]
        for (i in 0..2) { f[i] = GunHold.RAKE_U * q[i] - GunHold.RAKE_F * hf[i]; u[i] = GunHold.RAKE_F * q[i] + GunHold.RAKE_U * hf[i] }
        for (i in 0..2) to[i] = h[i] + f[i] * (GunHold.TRIGGER_X + fl - GunHold.PALM_X) + u[i] * (GunHold.TRIGGER_Z + GunHold.PALM_Z)
        var best = Float.MAX_VALUE; var b0 = 0f; var b1 = 0f
        for (i in -4..30) for (j in 0..40) { val a0 = i * 3f * rad; val a1 = a0 + j * 3f * rad; sh.a[0] = a0; sh.a[1] = a1; sh.a[2] = a1 + (a1 - a0) * 0.45f; fingerPoints(s, 1, sh, fp); var c = 0f
            for (k in 0..2) { val v = fp[6 + k] * 0.45f + fp[9 + k] * 0.55f - to[k]; c += v * v }; for (k in 1..2) { val g = barGap(fp, k * 3, s, h) - r - flesh[s * 15 + 3 + k]; if (g < 0f) c += g * g * 4f }; c += (a1 - a0) * (a1 - a0) * 2e-6f
            if (c < best) { best = c; b0 = a0; b1 = a1 } }
        sh.a[0] = b0; sh.a[1] = b1; sh.a[2] = b1 + (b1 - b0) * 0.45f
    }
    /** piece [k], or the straight rest of the finger beyond it (round a thick bar the tip gets there first) */
    private fun touches(s: Int, f: Int, k: Int, sh: Shape, flat: Boolean, r: Float): Boolean { for (m in k..(if (k == 0) 0 else 2)) if (gap(s, f, m, sh, flat, r) < 0f) return true; return false }
    /** how far piece [k] of finger [f] is from touching (negative: inside) */
    private fun gap(s: Int, f: Int, k: Int, sh: Shape, flat: Boolean, r: Float): Float {
        fingerPoints(s, f, sh, fp)
        val hf = handFrame[s]; val h = sh.hold; val fl = flesh[s * 15 + f * 3 + k]
        // depth under the palm's plane
        val e = k * 3 + 3; val dz = -((fp[e] - h[0]) * hf[3] + (fp[e + 1] - h[1]) * hf[4] + (fp[e + 2] - h[2]) * hf[5])
        if (flat) return -dz - fl
        val bar = barGap(fp, k * 3, s, h) - r - fl
        if (k == 0) return bar
        // a thin thing: the fingertips come to rest against the palm
        val al = along[s]; val kn = knuckle[s]
        val a = (fp[e] - kn[0]) * al[0] + (fp[e + 1] - kn[1]) * al[1] + (fp[e + 2] - kn[2]) * al[2]
        val deep = -((fp[e] - kn[0]) * hf[3] + (fp[e + 1] - kn[1]) * hf[4] + (fp[e + 2] - kn[2]) * hf[5]) - palm[s] * 1.1f - fl
        return if (a < 0.012f) min(bar, deep) else bar
    }
    /** from the piece of finger starting at [o] in [p] to the middle line of the thing held */
    private fun barGap(p: FloatArray, o: Int, s: Int, h: FloatArray): Float {
        val x = handFrame[s]; val l = 0.12f
        return BodyMath.segSeg(p, o, o + 3, h[0] - x[0] * l, h[1] - x[1] * l, h[2] - x[2] * l, h[0] + x[0] * l, h[1] + x[1] * l, h[2] + x[2] * l)
    }
    /** a closed hand checked from outside (tests): how far finger [f] (0 the thumb) is from a bar of radius [r]; negative = inside it */
    fun clearance(s: Int, f: Int, sh: Shape, r: Float): Float {
        fingerPoints(s, f, sh, fp); var g = Float.MAX_VALUE
        for (k in 0..2) g = min(g, barGap(fp, k * 3, s, sh.hold) - r - flesh[s * 15 + f * 3 + k])
        return g
    }

    /** the thumb: searched for the shape that touches, lies beside the index and strains least */
    private fun thumb(s: Int, kind: Grip.Kind, r: Float, sh: Shape) {
        fingerPoints(s, 1, sh, ip)
        val t = sh.thumb; var best = Float.MAX_VALUE; val top = FloatArray(5)
        for (start in 0..3) {
            t[0] = 0f; t[1] = 0f; t[2] = 0f; t[3] = 0.1f; t[4] = 0.2f
            if (start == 1) t[0] = 0.4f else if (start == 2) t[2] = 0.5f else if (start == 3) t[2] = -0.5f
            var c = thumbCost(s, kind, r, sh); var st = 0.3f
            while (st > 0.004f) {
                var moved = false
                for (i in 0..4) for (g in 0..1) {
                    val old = t[i]; t[i] = old + (if (g == 0) st else -st)
                    val lim = when { i < 3 -> t[i] in -1.0f..1.0f; i == 3 -> t[i] in -0.2f..0.95f; else -> t[i] in -0.2f..0.8f }
                    val c1 = if (lim) thumbCost(s, kind, r, sh) else Float.MAX_VALUE
                    if (c1 < c) { c = c1; moved = true } else t[i] = old
                }
                if (!moved) st *= 0.5f
            }
            if (c < best) { best = c; t.copyInto(top) }
        }
        top.copyInto(t)
    }
    private fun thumbCost(s: Int, kind: Grip.Kind, r: Float, sh: Shape): Float {
        fingerPoints(s, 0, sh, fp)
        val t = sh.thumb; val h = sh.hold; val hf = handFrame[s]; val al = along[s]; val k0 = s * 15
        var c = (t[0] * t[0] + t[1] * t[1] + t[2] * t[2]) * 0.12f + (t[3] - 0.15f).pow(2) * 0.12f + (t[4] - 0.25f).pow(2) * 0.12f
        // clear of the index finger
        if (kind != Grip.Kind.PINCH) for (k in 1..2) for (m in 0..2) {
            val g = BodyMath.segSeg(fp, k * 3, k * 3 + 3, ip[m * 3], ip[m * 3 + 1], ip[m * 3 + 2], ip[m * 3 + 3], ip[m * 3 + 4], ip[m * 3 + 5]) - (flesh[k0 + k] + flesh[k0 + 3 + m]) * 0.92f
            if (g < 0f) c += g * g * 2e5f
        }
        val tx = fp[9] - h[0]; val ty = fp[10] - h[1]; val tz = fp[11] - h[2]
        val across = tx * hf[0] + ty * hf[1] + tz * hf[2]; val deep = -(tx * hf[3] + ty * hf[4] + tz * hf[5]); val fwd = tx * al[0] + ty * al[1] + tz * al[2]
        when (kind) {
            Grip.Kind.WRAP, Grip.Kind.GUN -> {
                c += touch(barGap(fp, 3, s, h) - r - flesh[k0 + 1], 300f) + touch(barGap(fp, 6, s, h) - r - flesh[k0 + 2], 3e4f) + touch(barGap(fp, 0, s, h) - r - flesh[k0] * 0.8f, 0f)
                // over the far side of the bar, beside the index
                val ixa = (ip[0] - h[0]) * hf[0] + (ip[1] - h[1]) * hf[1] + (ip[2] - h[2]) * hf[2]
                c += (across - ixa - 0.008f).pow(2) * 250f + (deep - r - 0.006f).pow(2) * 300f + (fwd - r * 0.4f - 0.004f).let { if (it < 0f) it * it * 900f else 0f }
            }
            Grip.Kind.PINCH -> {
                // the pad against the thing from the other side
                val b = sh.a[2]; val e = r + flesh[k0 + 2]
                for (q in 0..2) { val pad = fp[6 + q] * 0.4f + fp[9 + q] * 0.6f; c += (pad - h[q] - (-al[q] * sin(b) - hf[3 + q] * cos(b)) * e).pow(2) * 3e4f }
            }
            Grip.Kind.HOOK -> for (k in 0..2) c += touch(barGap(fp, k * 3, s, h) - r - flesh[k0 + k] - 0.004f, 0f)
            Grip.Kind.FLAT -> c += touch(-deep - flesh[k0 + 2], 8e3f) + (across - 0.075f).pow(2) * 40f
        }
        return c
    }
    /** what being off a surface costs: a lot inside it, [w] in the air */
    private fun touch(g: Float, w: Float) = if (g < 0f) g * g * 4e5f else g * g * w

    companion object {
        /** the part of a character's skin a tool or a test needs */
        class Skin(val kind: Int, val tex: String, val nVerts: Int, val verts: ByteBuffer, val idx: IntArray)
        /** reads a .chr without its pictures (tools and tests: the game loads it with render/ChrData) */
        fun read(s: InputStream, skins: ArrayList<Skin>? = null): BodyRig {
            val b = ByteBuffer.wrap(java.util.zip.InflaterInputStream(s).use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN)
            fun str(): String { val a = ByteArray(b.short.toInt() and 0xffff); b.get(a); return String(a, Charsets.UTF_8) }
            b.position(4); val ver = b.short.toInt(); repeat(6) { b.float }
            val n = b.short.toInt() and 0xffff; val par = IntArray(n); val rest = FloatArray(n * 3)
            val names = Array(n) { i -> val nm = str(); par[i] = b.short.toInt(); val m = FloatArray(16) { b.float }; for (q in 0..2) rest[i * 3 + q] = m[12 + q]; nm }
            val rig = BodyRig(names, par, rest)
            repeat(b.short.toInt() and 0xffff) {
                val kind = b.get().toInt() and 255; val fl = b.get().toInt() and 255; val tex = str(); str(); str(); repeat(if (ver >= 2) 8 else 4) { b.float }
                val nv = b.int; val ni = b.int
                val v = b.slice().order(ByteOrder.LITTLE_ENDIAN); b.position(b.position() + nv * 32)
                val ix = IntArray(ni) { if (fl and 1 != 0) b.int else b.short.toInt() and 0xffff }
                skins?.add(Skin(kind, tex, nv, v, ix))
                if (kind == 2 || kind == 11) rig.measure(v, nv)
                if (kind == 2 || kind == 7 || kind == 11) rig.measureFront(v, nv)
                if (kind == 2 || kind == 7 || kind == 8 || kind == 10 || kind == 11) rig.measureLimbs(v, nv)
                if (kind == 2 || kind == 7 || kind == 8 || kind == 10 || kind == 11) rig.measureTrunk(v, nv) else if (kind == 1 || kind == 12) rig.measureHead(v, nv)
            }
            return rig
        }
    }
}
