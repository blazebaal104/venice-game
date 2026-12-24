// What a gunfight on the water looks like (jobs/ArmedRun, core/Armed): the pistol in your hand and in theirs, flashes, streaks, sparks,
// splinters, the cases, the holes that stay where the rounds went in. The people are PoliceScene's.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.jobs.ArmedRun
import kotlin.math.*

class ArmedScene(private val ctx: Context) {
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "armed-models").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val made = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>(); private val parts = HashMap<String, Mesh>(); private var asked = false; @Volatile private var gen = 0; @Volatile private var myHull: FloatArray? = null
    private val r = java.util.Random(4); private var time = 0f
    private fun load() { if (asked) return; asked = true; val g = gen; worker.execute { for (n in listOf("pistol", "pistol_slide", "pistol_mag", "pistol_case")) { val d = readMeshFloats(ctx, "jobs/gun/$n.mesh") ?: continue; MeshIndex.prepare(d); made.add { if (g == gen) parts[n] = Mesh(d) } }; for (k in 0..15) if (k and 8 == 0) { val d = Guns.rifle(k and 1 != 0, k and 2 != 0, k and 4 != 0); MeshIndex.prepare(d); made.add { if (g == gen) parts["rifle$k"] = Mesh(d) } }; for (k in 0..1) { val d = Guns.magazine(k == 1); MeshIndex.prepare(d); made.add { if (g == gen) parts["rifle_mag$k"] = Mesh(d) } }; myHull = readMeshFloats(ctx, "boats/police/launch_2.mesh") } }
    fun lost() { gen++; made.clear(); parts.clear(); asked = false; fxP = null; fxM = null; holeP = null; holeM = null }
    fun release() { if (!asked) return; gen++; made.clear(); parts.values.forEach { it.release() }; parts.clear(); asked = false; bits.clear(); cases.clear(); guns.clear(); theirs.clear() }

    // ---------------------------------------------------------------- what is left behind
    /** a hole: where (the boat's frame), which way the surface faces, how big, what in (0 hull, 1 glass, 2 metal), its own turn */
    class Hole(val p: FloatArray, val n: FloatArray, val size: Float, val kind: Int, val turn: Float)
    /** in your boat, until it is repaired; in theirs */
    val mine = ArrayList<Hole>(); private val theirs = ArrayList<Hole>(); private var theirOf: Pursuit? = null
    private fun hole(l: ArrayList<Hole>, m: FloatArray, e: Armed.Ev.Hit, kind: Int) {
        val x = e.x - m[12]; val y = e.y - m[13]; val z = e.z - m[14]; val p = floatArrayOf(x * m[0] + y * m[1] + z * m[2], x * m[4] + y * m[5] + z * m[6], x * m[8] + y * m[9] + z * m[10]); val n = floatArrayOf(e.nx * m[0] + e.ny * m[1] + e.nz * m[2], e.nx * m[4] + e.ny * m[5] + e.nz * m[6], e.nx * m[8] + e.ny * m[9] + e.nz * m[10])
        l.add(Hole(p, n, when (kind) { 1 -> 0.15f; 2 -> 0.045f; else -> 0.055f } * (0.85f + 0.3f * r.nextFloat()), kind, r.nextFloat() * 6.28f)); while (l.size > 40) l.removeAt(0)
    }
    /** a round that went in where a ray met a hull: [q] = how far, the normal */
    fun pierce(l: ArrayList<Hole>, m: FloatArray, o: FloatArray, d: FloatArray, q: FloatArray, kind: Int) = hole(l, m, Armed.Ev.Hit(Armed.On.HULL, o[0] + d[0] * q[0], o[1] + d[1] * q[0], o[2] + d[2] * q[0], q[1], q[2], q[3], false), kind)
    fun save() = mine.joinToString(";") { h -> (h.p + h.n + floatArrayOf(h.size, h.kind.toFloat(), h.turn)).joinToString(",") { "%.3f".format(java.util.Locale.US, it) } }
    fun restore(s: String) { mine.clear(); for (q in s.split(';')) { val f = q.split(',').mapNotNull { it.toFloatOrNull() }; if (f.size == 9) mine.add(Hole(floatArrayOf(f[0], f[1], f[2]), floatArrayOf(f[3], f[4], f[5]), f[6], f[7].toInt(), f[8])) } }

    // ---------------------------------------------------------------- what flies
    /** a spark, a splinter, a drop: x y z, speed, life, its length, colour; heavy: falls */
    private class Bit(val p: FloatArray, val v: FloatArray, val life: Float, val w: Float, val c: FloatArray, val fall: Float, val kind: Int) { var t = 0f }
    private val bits = ArrayList<Bit>()
    private class Loose(val p: FloatArray, val v: FloatArray, val what: String, var a: Float, val w: Float) { var t = 0f; var rang = false }
    private val cases = ArrayList<Loose>(); private val guns = ArrayList<Loose>()
    /** a flash's light on the world: where, how strong (0: none) */
    val flash = FloatArray(4)
    private fun rr(a: Float, b: Float) = a + (b - a) * r.nextFloat()
    private fun spray(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, n: Int, v0: Float, v1: Float, life: Float, w: Float, c: FloatArray, fall: Float, wide: Float) {
        repeat(n) { val s = rr(v0, v1); bits.add(Bit(floatArrayOf(x, y, z), floatArrayOf((nx + rr(-wide, wide)) * s, (ny + rr(-wide, wide)) * s, (nz + rr(-wide, wide) + 0.25f) * s), life * rr(0.5f, 1.2f), w, c, fall, 0)) }
        while (bits.size > 260) bits.removeAt(0)
    }
    private fun muzzle(x: Float, y: Float, z: Float, d: FloatArray, big: Float) {
        bits.add(Bit(floatArrayOf(x + d[0] * 0.06f, y + d[1] * 0.06f, z + d[2] * 0.06f), FloatArray(3), 0.055f, 0.34f * big, floatArrayOf(3.2f, 2.1f, 0.9f), 0f, 1)); bits.add(Bit(floatArrayOf(x + d[0] * 0.16f, y + d[1] * 0.16f, z + d[2] * 0.16f), FloatArray(3), 0.045f, 0.55f * big, floatArrayOf(1.5f, 0.8f, 0.25f), 0f, 2))
        spray(x, y, z, d[0], d[1], d[2], 5, 5f, 14f, 0.10f, 0.006f, floatArrayOf(2.4f, 1.3f, 0.4f), 0f, 0.22f); flash[0] = x; flash[1] = y; flash[2] = z; flash[3] = 1f
    }

    // ---------------------------------------------------------------- a frame
    private val inv = FloatArray(16); private var myFrame = FloatArray(16); private val gunAt = FloatArray(16); private var gunShown = false; private val magAt = FloatArray(16); private var magShown = false
    /** [me], [his]: the frames of the two boats' meshes; [hisData], [hisGlass]: theirs as numbers; [splash]: water thrown up at (x, y) */
    fun update(dt: Float, me: FloatArray, his: FloatArray?, hisData: FloatArray?, hisGlass: FloatArray?, splash: (Float, Float, Float) -> Unit) {
        time += dt; made.poll()?.invoke(); val a = ArmedRun.a; me.copyInto(myFrame); flash[3] = max(0f, flash[3] - dt / 0.06f)
        if (ArmedRun.gun != null) load()
        if (a != null) { load(); if (theirOf !== a.p) { theirOf = a.p; theirs.clear() }
            a.surface = { o, d, m -> if (m) myHull?.let { RayMesh.hit(it, myFrame, o, d, 160f) }?.copyOf(4) else if (his != null && hisData != null) { val h = RayMesh.hit(hisData, his, o, d, 260f); val g = hisGlass?.let { RayMesh.hit(it, his, o, d, 260f) }; if (g != null && (h == null || g[0] < h[0])) { g[4] = 1f; g } else h?.also { it[4] = 0f } } else null }
        }
        for (e in ArmedRun.out) when (e) {
            is Armed.Ev.Hit -> { val big = !e.by
                when (e.on) {
                    Armed.On.WATER -> { splash(e.x, e.y, 0.10f); spray(e.x, e.y, 0.05f, 0f, 0f, 1f, 9, 2f, 6.5f, 0.5f, 0.018f, WET, 9.8f, 0.18f) }
                    Armed.On.WALL -> { spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 8, 2f, 7f, 0.3f, 0.008f, SPARK, 6f, 0.7f); spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 7, 1f, 3f, 0.6f, 0.02f, DUST, 6f, 0.5f) }
                    Armed.On.HULL -> { his?.let { hole(theirs, it, e, 0) }; spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 12, 1.5f, 6f, 0.7f, 0.012f, CHIP, 9.8f, 0.6f); spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 4, 4f, 9f, 0.15f, 0.007f, SPARK, 4f, 0.5f) }
                    Armed.On.GLASS -> { his?.let { hole(theirs, it, e, 1) }; spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 16, 1.5f, 5f, 0.6f, 0.009f, GLASS, 9.8f, 0.8f) }
                    Armed.On.MOTOR -> { his?.let { hole(theirs, it, e, 2) }; spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 22, 3f, 12f, 0.32f, 0.010f, SPARK, 9.8f, 0.8f); bits.add(Bit(floatArrayOf(e.x, e.y, e.z), FloatArray(3), 0.07f, 0.4f, floatArrayOf(1.6f, 1.0f, 0.4f), 0f, 2)) }
                    Armed.On.MINE -> { hole(mine, me, e, 0); dirty = true; spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 14, 1.5f, 6f, 0.7f, 0.012f, CHIP, 9.8f, 0.6f); spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 6, 4f, 10f, 0.16f, 0.007f, SPARK, 4f, 0.5f) }
                    Armed.On.OTHER -> if (big || e.z < 4f) spray(e.x, e.y, e.z, e.nx, e.ny, e.nz, 8, 2f, 6f, 0.4f, 0.01f, CHIP, 9.8f, 0.6f)
                } }
            is Armed.Ev.Theirs -> { val d = floatArrayOf(e.tx - e.x, e.ty - e.y, e.tz - e.z); val n = max(0.1f, sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2])); for (i in 0..2) d[i] /= n; muzzle(e.x + d[0] * 0.5f, e.y + d[1] * 0.5f, e.z + d[2] * 0.5f, d, 1.7f)
                // the round itself, for the eye: a thread of light, gone at once
                bits.add(Bit(floatArrayOf(e.x + d[0] * 2f, e.y + d[1] * 2f, e.z + d[2] * 2f), floatArrayOf(d[0] * 260f, d[1] * 260f, d[2] * 260f), min(0.35f, n / 260f), 0.012f, floatArrayOf(0.9f, 0.6f, 0.25f), 0f, 0)) }
            Armed.Ev.Burst -> { val m = a?.spot(a.motorAt); if (m != null) { spray(m[0], m[1], m[2], 0f, 0f, 1f, 70, 5f, 19f, 1.1f, 0.016f, SPARK, 9.8f, 0.9f); spray(m[0], m[1], m[2], 0f, 0f, 1f, 26, 4f, 13f, 1.6f, 0.05f, SOOT, 9.8f, 0.7f); flash[0] = m[0]; flash[1] = m[1]; flash[2] = m[2] + 0.6f; flash[3] = 4f } }
            else -> { }
        }
        ArmedRun.out.clear()
        for (e in ArmedRun.gunOut2) { if (e == Sidearm.Ev.SHOT && gunShown) { val d = floatArrayOf(gunAt[0], gunAt[1], gunAt[2]); val mx = if (ArmedRun.gun?.arm == Arm.RIFLE) Guns.MUZZLE_X else 0.14f; val mz = if (ArmedRun.gun?.arm == Arm.RIFLE) Guns.BORE_Z else 0.0545f; muzzle(gunAt[12] + gunAt[0] * mx + gunAt[8] * mz, gunAt[13] + gunAt[1] * mx + gunAt[9] * mz, gunAt[14] + gunAt[2] * mx + gunAt[10] * mz, d, 1f)
                val b = ArmedRun.a?.let { GameSpeed.v } ?: GameSpeed.v; cases.add(Loose(FloatArray(3) { gunAt[12 + it] + gunAt[it] * 0.036f - gunAt[4 + it] * 0.014f + gunAt[8 + it] * 0.06f }, FloatArray(3) { -gunAt[4 + it] * rr(1.4f, 2.1f) + gunAt[8 + it] * rr(1.2f, 1.9f) - gunAt[it] * rr(0.2f, 0.6f) + b[it] }, "pistol_case", 0f, rr(14f, 26f))); while (cases.size > 14) cases.removeAt(0) }
            if (e == Sidearm.Ev.MAG_OUT && gunShown) cases.add(Loose(FloatArray(3) { gunAt[12 + it] }, FloatArray(3) { -gunAt[8 + it] * 0.7f + GameSpeed.v[it] }, "pistol_mag", 0f, 3f)) }
        ArmedRun.gunOut2.clear()
        var i = 0; while (i < bits.size) { val b = bits[i]; b.t += dt; if (b.t > b.life) { bits.removeAt(i); continue }; b.v[2] -= b.fall * dt; val k = exp(-dt * (if (b.fall > 0f) 1.4f else 0f)); for (q in 0..2) { b.v[q] *= k; b.p[q] += b.v[q] * dt }; if (b.p[2] < 0f && b.fall > 0f) b.t = b.life; i++ }
        for (l in listOf(cases, guns)) { i = 0; while (i < l.size) { val c = l[i]; c.t += dt; c.v[2] -= 9.8f * dt; for (q in 0..2) c.p[q] += c.v[q] * dt; c.a += c.w * dt
            // the deck of your boat catches a case: it rings, hops, lies there a while
            if (l === cases && !c.rang) { val x = c.p[0] - me[12]; val y = c.p[1] - me[13]; val z = c.p[2] - me[14]; val lz = x * me[8] + y * me[9] + z * me[10]; val lx = x * me[0] + y * me[1] + z * me[2]; if (lz < 0.72f && abs(lx) < 3.6f) { c.rang = true; c.t = 5f } }
            if (c.p[2] < -0.05f) { if (l === guns) { splash(c.p[0], c.p[1], 0.35f); com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_SPLASH, 1.2f, c.p[0], c.p[1]) }; c.t = 99f }
            if (c.t > 4.9f) l.removeAt(i) else i++ } }
    }
    /** your boat's holes have changed: to be kept */ var dirty = false

    // ---------------------------------------------------------------- the gun in your hand
    private fun sm(x: Float): Float { val q = x.coerceIn(0f, 1f); return q * q * (3f - 2f * q) }
    private val W = FloatArray(3); private val K = FloatArray(3); private val L = FloatArray(3)
    /** puts the arm where the gun is: [eye] and [head] (your boat's heading) in the world; the gun follows core/Sidearm */
    fun hand(d: Driver?, me: FloatArray, eye: FloatArray, head: Float, crew: CrewScene? = null) {
        crew?.holds = false
        // the eye was taken in the last frame: kept in the boat's own frame since, or at speed the gun would trail behind the hand
        if (!eyeL[0].isNaN() && !eye[0].isNaN()) { for (i in 0..2) eyeW[i] = me[i] * eyeL[0] + me[4 + i] * eyeL[1] + me[8 + i] * eyeL[2] + me[12 + i]; hold(d, me, eyeW, head, crew) } else hold(d, me, eye, head, crew)
    }
    private val eyeL = floatArrayOf(Float.NaN, 0f, 0f); private val eyeW = FloatArray(3)
    /** where the eye is, in the frame of the boat it is on, as the camera is set */
    fun look(me: FloatArray, x: Float, y: Float, z: Float) { val a = x - me[12]; val b = y - me[13]; val c = z - me[14]; for (i in 0..2) eyeL[i] = me[i * 4] * a + me[i * 4 + 1] * b + me[i * 4 + 2] * c }
    private fun hold(d: Driver?, me: FloatArray, eye: FloatArray, head: Float, crew: CrewScene?) {
        val g = ArmedRun.gun; if (g == null || g.up <= 0.01f || crew == null && (d == null || !d.ready) || eye[0].isNaN()) { drv = null; gunShown = false; magShown = false; d?.reach = null; return }
        val b = ArmedRun.barrel; val up = g.up * g.up * (3f - 2f * g.up); val rl = if (g.reload < 0f) 0f else { val t = g.reload; sm(t / 0.38f) * (1f - sm((t - 1.32f) / 0.33f)) }
        val pit = asin(b[2].coerceIn(-1f, 1f)) + g.kick * 0.75f - 1.15f * (1f - up) + 0.34f * rl; val yaw = atan2(b[1], b[0]) + 0.42f * rl; val f = floatArrayOf(cos(yaw) * cos(pit), sin(yaw) * cos(pit), sin(pit)); val rt = floatArrayOf(sin(yaw), -cos(yaw), 0f); var u = floatArrayOf(rt[1] * f[2] - rt[2] * f[1], rt[2] * f[0] - rt[0] * f[2], rt[0] * f[1] - rt[1] * f[0]); if (u[2] < 0f) u = floatArrayOf(-u[0], -u[1], -u[2])
        // rolled inward while it is reloaded, a hair of cant otherwise
        val cant = -0.05f - 0.75f * rl; val cc = cos(cant); val sc = sin(cant); val u2 = FloatArray(3) { u[it] * cc + rt[it] * sc }; val l2 = FloatArray(3) { -rt[it] * cc + u[it] * sc }
        val by = floatArrayOf(b[0], b[1], b[2]); val br = floatArrayOf(rt[0], rt[1], 0f); val out = 0.50f - 0.035f * min(1f, g.kick * 6f) - 0.12f * rl; val side = 0.004f + 0.24f * (1f - up) + 0.03f * rl; val drop = 0.079f + 0.50f * (1f - up) + 0.10f * rl - 0.02f * min(1f, g.kick * 5f)
        val long = g.arm == Arm.RIFLE; val sg = com.blazebaal.venice.jobs.RaidRun.sight
        for (i in 0..2) { gunAt[i] = f[i]; gunAt[4 + i] = l2[i]; gunAt[8 + i] = u2[i]; gunAt[12 + i] = eye[i] + by[i] * out * (0.45f + 0.55f * up) + br[i] * side - (if (i == 2) drop else 0f) }; gunAt[3] = 0f; gunAt[7] = 0f; gunAt[11] = 0f; gunAt[15] = 1f; gunShown = true
        if (long) for (i in 0..2) { val hip = eye[i] + by[i] * Fighter.HIP_X + br[i] * (0.115f + 0.20f * (1f - up)) - (if (i == 2) 0.225f + 0.45f * (1f - up) + 0.05f * rl else 0f); val ads = eye[i] + by[i] * 0.185f - u2[i] * Guns.SIGHT_Z; gunAt[12 + i] = hip + (ads - hip) * sg - by[i] * min(0.05f, g.kick * 0.35f) }
        fun boat(p: FloatArray, o: FloatArray, at: Boolean) { val x = p[0] - (if (at) me[12] else 0f); val y = p[1] - (if (at) me[13] else 0f); val z = p[2] - (if (at) me[14] else 0f); o[0] = x * me[0] + y * me[1] + z * me[2]; o[1] = x * me[4] + y * me[5] + z * me[6]; o[2] = x * me[8] + y * me[9] + z * me[10] }
        if (crew != null) { val h = crew.hold; boat(b, bl, false); val y = atan2(bl[1], bl[0]); val p = asin(bl[2].coerceIn(-1f, 1f)); for (i in 0..2) el[i] = eyeL[i]; el[0] -= cos(y) * 0.09f; el[1] -= sin(y) * 0.09f        // the camera stands a little before the eyes
            h.aim(el, y, p, g.up, g.kick, g.reload, g.load / 1.65f, g.arm, true, crew.knee, GameSpeed.dt, sg); crew.holds = true; magShown = h.magIn; put(me, h); drv = null; d?.reach = null; return }
        if (d == null) return
        // the wrist behind and under the grip, the knuckles round its front, the palm on its right side
        val q = d.reach ?: Driver.Reach().also { d.reach = it }; drv = q; boat(FloatArray(3) { gunAt[12 + it] - f[it] * 0.075f - u2[it] * 0.030f - l2[it] * 0.008f }, W, true); boat(FloatArray(3) { gunAt[12 + it] + f[it] * 0.020f - u2[it] * 0.018f - l2[it] * 0.012f }, K, true); boat(l2, L, false)
        boat(FloatArray(3) { gunAt[12 + it] + u2[it] * 0.018f + f[it] * 0.006f }, q.g0, true); boat(FloatArray(3) { gunAt[12 + it] - u2[it] * 0.078f - f[it] * 0.020f }, q.g1, true); q.grip = true
        W.copyInto(q.wrist); K.copyInto(q.knuckles); L.copyInto(q.palm); q.w = min(1f, g.up * 3f)
        // the other hand brings the magazine
        val t = g.reload; q.left = if (t < 0f) 0f else { sm((t - 0.22f) / 0.40f) * (1f - sm((t - 1.35f) / 0.30f)) }
        magShown = g.reload < 0f || t > 0.62f; val away = if (t < 0f || t > 0.95f) 0f else (0.95f - t) / 0.33f; drvAway = away
        for (i in 0..15) magAt[i] = gunAt[i]; for (i in 0..2) magAt[12 + i] = gunAt[12 + i] - u2[i] * 0.16f * away - f[i] * 0.03f * away
        if (q.left > 0f) { boat(FloatArray(3) { magAt[12 + it] - u2[it] * 0.135f - f[it] * 0.085f + l2[it] * 0.02f }, q.wrist2, true); boat(FloatArray(3) { magAt[12 + it] - u2[it] * 0.085f - f[it] * 0.02f + l2[it] * 0.014f }, q.knuckles2, true); boat(FloatArray(3) { u2[it] * 0.8f - l2[it] * 0.6f }, q.palm2, false) }
    }
    private val bl = FloatArray(3); private val el = FloatArray(3); private var drv: Driver.Reach? = null; private var drvAway = 0f
    /** a hold's gun, from the frame [m] it is kept in to the world */
    private fun world(m: FloatArray, a: FloatArray, o: FloatArray) { for (c in 0..3) for (r in 0..2) o[c * 4 + r] = m[r] * a[c * 4] + m[4 + r] * a[c * 4 + 1] + m[8 + r] * a[c * 4 + 2] + (if (c == 3) m[12 + r] else 0f); o[3] = 0f; o[7] = 0f; o[11] = 0f; o[15] = 1f }
    /** your own gun as it hangs in your hand, once the body is posed */
    fun put(m: FloatArray, h: GunHold) { world(m, h.gun, gunAt); world(m, h.mag, magAt); gunShown = true }
    /** somebody else's */
    fun held(m: FloatArray, h: GunHold, arm: Arm) { val o = Other(arm, h.magIn); world(m, h.gun, o.gun); world(m, h.mag, o.mag); others.add(o) }
    private class Other(val arm: Arm, val magIn: Boolean) { val gun = FloatArray(16); val mag = FloatArray(16) }
    private val others = ArrayList<Other>()
    /** the pistol of whoever sits at a wheel, hung from the hand as render/Driver posed it: the wrist, the knuckles, the palm say how it lies */
    private fun hang(q: Driver.Reach, o: FloatArray) {
        if (!q.got || q.w < 0.05f) return; var x = q.gotK[0] - q.gotW[0]; var y = q.gotK[1] - q.gotW[1]; var z = q.gotK[2] - q.gotW[2]; val n = max(1e-4f, sqrt(x * x + y * y + z * z)); x /= n; y /= n; z /= n; val p = q.gotP; val k = p[0] * x + p[1] * y + p[2] * z; var lx = p[0] - x * k; var ly = p[1] - y * k; var lz = p[2] - z * k; val m = max(1e-4f, sqrt(lx * lx + ly * ly + lz * lz)); lx /= m; ly /= m; lz /= m
        val vx = y * lz - z * ly; val vy = z * lx - x * lz; val vz = x * ly - y * lx; val f = floatArrayOf(0.992f * x - 0.125f * vx, 0.992f * y - 0.125f * vy, 0.992f * z - 0.125f * vz); val u = floatArrayOf(0.125f * x + 0.992f * vx, 0.125f * y + 0.992f * vy, 0.125f * z + 0.992f * vz); val l = floatArrayOf(lx, ly, lz)
        for (i in 0..2) { o[i] = f[i]; o[4 + i] = l[i]; o[8 + i] = u[i]; o[12 + i] = q.gotW[i] + f[i] * 0.075f + u[i] * 0.030f + l[i] * 0.008f }; o[3] = 0f; o[7] = 0f; o[11] = 0f; o[15] = 1f
    }
    /** another player at his wheel with a pistol up: where his hand is to go ([yaw], [pitch] in his boat's frame, [me] that frame); then, once he is posed, the pistol in it */
    fun wheelArm(d: Driver, me: FloatArray, yaw: Float, pitch: Float, up: Float) {
        if (up < 0.02f) { d.reach = null; return }; val q = d.reach ?: Driver.Reach().also { d.reach = it }; val e = sm(up); val ex = 0.18f; val a = yaw; val p = pitch - 1.15f * (1f - e); val f = floatArrayOf(cos(a) * cos(p), sin(a) * cos(p), sin(p)); val l = floatArrayOf(-sin(a), cos(a), 0f); val u = floatArrayOf(-cos(a) * sin(p), -sin(a) * sin(p), cos(p))
        val w = d.eye; if (w[0].isNaN()) return; val o = FloatArray(3); val dx = w[0] - me[12]; val dy = w[1] - me[13]; val dz = w[2] - me[14]; for (i in 0..2) o[i] = me[i * 4] * dx + me[i * 4 + 1] * dy + me[i * 4 + 2] * dz
        val g = FloatArray(3) { o[it] + (if (it == 0) cos(a) else if (it == 1) sin(a) else sin(pitch)) * 0.46f * (0.45f + 0.55f * e) - l[it] * (0.02f + ex * (1f - e)) }; g[2] -= 0.085f + 0.42f * (1f - e)
        for (i in 0..2) { q.wrist[i] = g[i] - f[i] * 0.075f - u[i] * 0.030f - l[i] * 0.008f; q.knuckles[i] = g[i] + f[i] * 0.020f - u[i] * 0.018f - l[i] * 0.012f; q.palm[i] = l[i]; q.g0[i] = g[i] + u[i] * 0.018f + f[i] * 0.006f; q.g1[i] = g[i] - u[i] * 0.078f - f[i] * 0.020f }; q.grip = true; q.left = 0f; q.w = min(1f, up * 3f)
    }
    fun wheelGun(d: Driver) { val q = d.reach ?: return; if (!q.got || q.w < 0.3f) return; val o = Other(Arm.PISTOL, true); hang(q, o.gun); o.gun.copyInto(o.mag); others.add(o) }
    /** let go: from there it falls */
    fun dropped(p: FloatArray, vx: Float, vy: Float) { guns.add(Loose(p.copyOf(3), floatArrayOf(vx, vy, 0.4f), "pistol", 0f, rr(2f, 5f))) }

    /** the solid things, with the generic program */
    fun draw(p: Program, inside: Boolean) {
        if (parts.isEmpty()) { others.clear(); return }; drv?.let { q -> if (gunShown && q.got) { hang(q, gunAt); gunAt.copyInto(magAt); for (i in 0..2) magAt[12 + i] = gunAt[12 + i] - gunAt[8 + i] * 0.16f * drvAway - gunAt[i] * 0.03f * drvAway } }; glUniform4f(p.loc("uTilt"), 0f, 0f, 0f, 0f); p.f("uPaintOn", 0f); glUniform1f(p.loc("uDither"), 0f)
        if (gunShown && ArmedRun.gun?.arm == Arm.RIFLE) { if (!inside || com.blazebaal.venice.jobs.RaidRun.sight < 0.72f || !com.blazebaal.venice.jobs.RaidRun.fitted(com.blazebaal.venice.jobs.RaidRun.Part.SCOPE)) { val R = com.blazebaal.venice.jobs.RaidRun; p.mat4("uModel", gunAt); parts["rifle" + ((if (R.fitted(com.blazebaal.venice.jobs.RaidRun.Part.SCOPE)) 1 else 0) + (if (R.fitted(com.blazebaal.venice.jobs.RaidRun.Part.LIGHT)) 2 else 0) + (if (R.fitted(com.blazebaal.venice.jobs.RaidRun.Part.GRIP)) 4 else 0))]?.draw(); if (magShown) { p.mat4("uModel", magAt); parts["rifle_mag" + (if (R.fitted(com.blazebaal.venice.jobs.RaidRun.Part.MAGAZINE)) 1 else 0)]?.draw() } } }
        else if (gunShown) gun(p, gunAt, ArmedRun.gun?.slide ?: 0f, if (magShown) magAt else null)
        for (o in others) if (o.arm == Arm.RIFLE) { p.mat4("uModel", o.gun); parts["rifle1"]?.draw(); if (o.magIn) { p.mat4("uModel", o.mag); parts["rifle_mag0"]?.draw() } } else gun(p, o.gun, 0f, if (o.magIn) o.mag else null); others.clear()
        for (l in listOf(cases, guns)) for (c in l) { val s = sin(c.a); val q = cos(c.a); val m = floatArrayOf(q, s * 0.8f, s * 0.6f, 0f, -s * 0.8f, q, 0f, 0f, -s * 0.6f, 0f, q, 0f, c.p[0], c.p[1], c.p[2], 1f); if (c.what == "pistol") gun(p, m, 0f, m) else { p.mat4("uModel", m); parts[c.what]?.draw() } }
    }
    private val sl = FloatArray(16)
    private fun gun(p: Program, m: FloatArray, slide: Float, mag: FloatArray?) { p.mat4("uModel", m); parts["pistol"]?.draw(); m.copyInto(sl); for (i in 0..2) sl[12 + i] = m[12 + i] - m[i] * 0.036f * slide; p.mat4("uModel", sl); parts["pistol_slide"]?.draw(); mag?.let { p.mat4("uModel", it); parts["pistol_mag"]?.draw() } }

    // ---------------------------------------------------------------- light and holes
    private var fxP: Program? = null; private var fxM: DynMesh? = null; private var holeP: Program? = null; private var holeM: DynMesh? = null; private val fd = FloatArray(280 * 6 * 9); private val hd = FloatArray(82 * 6 * 7); private var bad = false
    fun holes(vp: FloatArray, me: FloatArray, his: FloatArray?, light: FloatArray, camX: Float, camY: Float, camZ: Float, more: List<Pair<List<Hole>, FloatArray>> = emptyList()) {
        if (bad || mine.isEmpty() && theirs.isEmpty() && more.isEmpty()) return; if (holeP == null) try { holeP = Program(HVS, HFS, "hole"); holeM = DynMesh(7, intArrayOf(3, 2, 2), hd.size) } catch (e: Throwable) { android.util.Log.e("Venice", "holes", e); bad = true; return }
        var o = 0
        fun put(l: List<Hole>, m: FloatArray) { for (h in l) { if (o + 42 > hd.size) return
            fun w(x: Float, y: Float, z: Float, at: Boolean) = FloatArray(3) { m[it] * x + m[4 + it] * y + m[8 + it] * z + (if (at) m[12 + it] else 0f) }
            val c = w(h.p[0], h.p[1], h.p[2], true); val n = w(h.n[0], h.n[1], h.n[2], false); if (n[0] * (camX - c[0]) + n[1] * (camY - c[1]) + n[2] * (camZ - c[2]) < 0f && h.kind != 1) continue
            val a = if (abs(n[2]) < 0.8f) floatArrayOf(-n[1], n[0], 0f) else floatArrayOf(1f, 0f, 0f); val al = max(1e-3f, sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])); for (i in 0..2) a[i] /= al; val b = floatArrayOf(n[1] * a[2] - n[2] * a[1], n[2] * a[0] - n[0] * a[2], n[0] * a[1] - n[1] * a[0])
            fun v(u: Float, q: Float) { for (i in 0..2) hd[o++] = c[i] + n[i] * 0.005f + (a[i] * u + b[i] * q) * h.size; hd[o++] = u; hd[o++] = q; hd[o++] = h.kind.toFloat(); hd[o++] = h.turn }
            v(-1f, -1f); v(1f, -1f); v(1f, 1f); v(-1f, -1f); v(1f, 1f); v(-1f, 1f) } }
        put(mine, me); his?.let { put(theirs, it) }; for ((l, m) in more) put(l, m); if (o == 0) return; val p = holeP!!; val m = holeM!!; m.upload(hd, o); glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false); glDisable(GL_CULL_FACE); p.use(); p.mat4("uVP", vp); p.vec3("uLight", light[0], light[1], light[2]); m.draw(GL_TRIANGLES); glDepthMask(true); glDisable(GL_BLEND)
    }
    fun fx(vp: FloatArray, camX: Float, camY: Float, camZ: Float, night: Float) {
        if (bad || bits.isEmpty()) return; if (fxP == null) try { fxP = Program(FVS, FFS, "gunfx"); fxM = DynMesh(9, intArrayOf(3, 3, 2, 1), fd.size) } catch (e: Throwable) { android.util.Log.e("Venice", "gunfx", e); bad = true; return }
        var o = 0; val a = FloatArray(3); val b = FloatArray(3)
        for (s in bits) { if (o + 54 > fd.size) break; val k = 1f - s.t / s.life; val vx = camX - s.p[0]; val vy = camY - s.p[1]; val vz = camZ - s.p[2]; val vl = max(0.05f, sqrt(vx * vx + vy * vy + vz * vz)); val n = floatArrayOf(vx / vl, vy / vl, vz / vl); val sp = sqrt(s.v[0] * s.v[0] + s.v[1] * s.v[1] + s.v[2] * s.v[2])
            if (s.kind == 0 && sp > 0.01f) { val len = min(sp * 0.018f, 2.4f) + s.w; for (i in 0..2) a[i] = s.v[i] / sp * len; val cx = n[1] * a[2] - n[2] * a[1]; val cy = n[2] * a[0] - n[0] * a[2]; val cz = n[0] * a[1] - n[1] * a[0]; val cl = max(1e-4f, sqrt(cx * cx + cy * cy + cz * cz)); val w = max(s.w, vl * 0.0011f); b[0] = cx / cl * w; b[1] = cy / cl * w; b[2] = cz / cl * w }
            else { val h = max(1e-3f, hypot(n[0], n[1])); val c = cos(s.p[0] * 90f + s.p[1] * 70f); val z = sin(s.p[0] * 90f + s.p[1] * 70f); val rx = -n[1] / h; val ry = n[0] / h; val ux = -n[2] * ry; val uy = n[2] * rx; val uz = n[0] * ry - n[1] * rx; val q = s.w * (if (s.kind == 1) 0.75f + 0.25f * k else 1f); a[0] = (rx * c + ux * z) * q; a[1] = (ry * c + uy * z) * q; a[2] = uz * z * q; b[0] = (-rx * z + ux * c) * q; b[1] = (-ry * z + uy * c) * q; b[2] = uz * c * q }
            val f = if (s.kind == 0) min(1f, k * 1.6f) * (if (s.fall > 5f && s.c[0] < 1f) 0.25f + 0.75f * (1f - night * 0.75f) else 1f) else k * (0.25f + 0.75f * com.blazebaal.venice.ui.Settings.flashes)
            fun v(u: Float, w: Float) { for (i in 0..2) fd[o++] = s.p[i] + a[i] * u + b[i] * w; for (i in 0..2) fd[o++] = s.c[i] * f; fd[o++] = u; fd[o++] = w; fd[o++] = s.kind.toFloat() }
            v(-1f, -1f); v(1f, -1f); v(1f, 1f); v(-1f, -1f); v(1f, 1f); v(-1f, 1f) }
        if (o == 0) return; val p = fxP!!; val m = fxM!!; m.upload(fd, o); glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE); glDepthMask(false); glDisable(GL_CULL_FACE); p.use(); p.mat4("uVP", vp); m.draw(GL_TRIANGLES); glDepthMask(true); glDisable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
    }
    /** how fast your boat goes, for what leaves the gun */ object GameSpeed { val v = FloatArray(3); /** this frame's time */ var dt = 0.016f }
    companion object {
        private val SPARK = floatArrayOf(2.6f, 1.5f, 0.5f); private val CHIP = floatArrayOf(0.55f, 0.53f, 0.48f); private val GLASS = floatArrayOf(0.55f, 0.66f, 0.70f); private val WET = floatArrayOf(0.42f, 0.48f, 0.50f); private val DUST = floatArrayOf(0.30f, 0.24f, 0.18f); private val SOOT = floatArrayOf(0.9f, 0.32f, 0.08f)
        private const val FVS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aC; layout(location=2) in vec2 aUv; layout(location=3) in float aK; uniform mat4 uVP; out mediump vec3 vC; out highp vec2 vUv; flat out mediump float vK;
void main() { vC = aC; vUv = aUv; vK = aK; gl_Position = uVP * vec4(aP, 1.0); }
"""
        private const val FFS = """#version 300 es
precision mediump float;
in mediump vec3 vC; in highp vec2 vUv; flat in mediump float vK; out vec4 o;
void main() {
    float a;
    if (vK < 0.5) { a = (1.0 - vUv.y * vUv.y) * smoothstep(-1.0, 0.7, vUv.x) * (1.0 - smoothstep(0.85, 1.0, vUv.x)); }
    else if (vK < 1.5) { highp float r = length(vUv); highp float t = atan(vUv.y, vUv.x); float ray = pow(abs(cos(t * 2.5)), 7.0) * 0.8 + pow(abs(cos(t * 1.5 + 0.8)), 11.0) * 0.6; a = clamp(1.0 - r / (0.28 + 0.72 * ray), 0.0, 1.0); a = a * a * 1.4 + pow(max(0.0, 1.0 - r * 2.6), 2.0) * 2.0; }
    else { float r = clamp(1.0 - length(vUv), 0.0, 1.0); a = r * r * 0.9; }
    o = vec4(vC * a, 1.0);
}
"""
        private const val HVS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec2 aUv; layout(location=2) in vec2 aK; uniform mat4 uVP; out highp vec2 vUv; flat out highp vec2 vK;
void main() { vUv = aUv; vK = aK; gl_Position = uVP * vec4(aP, 1.0); gl_Position.z -= 0.00004 * gl_Position.w; }
"""
        private const val HFS = """#version 300 es
precision highp float;
in highp vec2 vUv; flat in highp vec2 vK; uniform vec3 uLight; out vec4 o;
float n1(float x) { return fract(sin(x * 91.7) * 4375.5); }
float ring(float t, float s) { float k = t / 6.2831853 * 13.0; float i = floor(k); float f = fract(k); return mix(n1(mod(i, 13.0) + s), n1(mod(i + 1.0, 13.0) + s), f * f * (3.0 - 2.0 * f)); }
void main() {
    float r = length(vUv); float t = atan(vUv.y, vUv.x) + 3.1415927; float e = ring(t, vK.y); vec3 c; float a;
    if (vK.x < 0.5) {            // resin and wood: a black hole, the gelcoat chipped pale round it, a grey bruise
        float h = 0.20 + 0.07 * e; float chip = 0.34 + 0.30 * e;
        a = 1.0 - smoothstep(0.62, 1.0, r); a *= r > chip ? 0.35 : 1.0; c = r < h ? vec3(0.004) : r < chip ? mix(vec3(0.42, 0.38, 0.30), vec3(0.66, 0.64, 0.58), smoothstep(h, chip, r)) * (0.65 + 0.5 * e) : vec3(0.05);
    } else if (vK.x < 1.5) {     // glass: a small hole, a white crush, cracks running out of it
        float h = 0.06 + 0.02 * e; float cr = 0.0; for (int i = 0; i < 9; i++) { float an = (float(i) + n1(float(i) + vK.y) * 0.8) * 0.698; float d = abs(sin(t - an + 0.10 * sin(r * 9.0 + float(i)))) * r; float on = step(0.0, cos(t - an)); cr = max(cr, on * (1.0 - smoothstep(0.006, 0.018, d)) * (1.0 - smoothstep(0.45 + 0.5 * n1(float(i) * 3.1 + vK.y), 1.0, r))); }
        float web = (1.0 - smoothstep(0.008, 0.02, abs(r - 0.30 - 0.05 * e))) * 0.7; float cru = 1.0 - smoothstep(0.08, 0.22 + 0.06 * e, r); a = max(max(cr * 0.85, web), cru * 0.9); c = r < h ? vec3(0.01) : vec3(0.75, 0.80, 0.82); if (r < h) a = 1.0;
    } else {                     // metal: a dark hole, its lip bent bright, the paint gone
        float h = 0.26 + 0.03 * e; a = 1.0 - smoothstep(0.55 + 0.15 * e, 0.75 + 0.2 * e, r); c = r < h ? vec3(0.003) : r < h + 0.13 ? vec3(0.80) * (0.55 + 0.45 * sin(t + 0.8)) : vec3(0.22, 0.22, 0.23);
    }
    o = vec4(c * uLight, a);
}
"""
    }
}
