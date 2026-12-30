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
    private fun load() { if (asked) return; asked = true; for (n in listOf("pistol", "pistol_slide", "pistol_mag", "pistol_case")) part(n) }
    private val sought = HashSet<String>()
    /** the piece of that name, once it is read: jobs/gun/<name>.mesh, or as long as there is no such file the stand-in of the same name (core/Guns). null: not yet, or there is none */
    fun part(n: String): Mesh? { parts[n]?.let { return it }; if (!sought.add(n)) return null; val g = gen; worker.execute { try { val d = readMeshFloats(ctx, "jobs/gun/$n.mesh") ?: Guns.stand(n); if (d != null) { MeshIndex.prepare(d); made.add { if (g == gen) parts[n] = Mesh(d) } } } catch (e: Throwable) { android.util.Log.e("Venice", "gun $n", e) } }; return null }
    fun poll() { made.poll()?.invoke() }
    private val pm = FloatArray(16); private val at = FloatArray(16)
    /** a weapon with everything on it, its frame [m]; [mag] the magazine's (null: out of it); [slide] 0..1 back, [bolt] 0..1 worked; [far] from some way off; [noOptic] its lens is at your eye */
    fun weapon(p: Program, arm: Arm, fit: List<Weapons.Att>, m: FloatArray, mag: FloatArray?, slide: Float = 0f, bolt: Float = 0f, far: Boolean = false) {
        val id = arm.id; p.mat4("uModel", m); val whole = if (far) part(id + "_lod") else null; (whole ?: part(id))?.draw(); val big = fit.firstOrNull { it.slot == Weapons.Slot.MAG }
        if (mag != null && whole == null) { if (big != null) { mounted(mag, arm, "mag", pm); p.mat4("uModel", pm); part(big.part)?.draw() } else { p.mat4("uModel", mag); part(id + "_mag")?.draw() } }; if (far) { fit.firstOrNull { it.slot == Weapons.Slot.OPTIC }?.let { mounted(m, arm, "optic", pm); p.mat4("uModel", pm); part(it.part)?.draw() }; return }
        if (arm == Arm.PISTOL) { back(m, 0.036f * slide); p.mat4("uModel", pm); part("pistol_slide")?.draw() } else if (arm == Arm.RIFLE) { back(m, 0.060f * slide); p.mat4("uModel", pm); part("rifle_bolt")?.draw() }
        else { // up by a third of a turn, back, and down again
            val up = (bolt / 0.35f).coerceIn(0f, 1f) * -1.047f; val bk = ((bolt - 0.35f) / 0.65f).coerceIn(0f, 1f) * 0.07f; val z = 0.084f; val c = cos(up); val q = sin(up); for (i in 0..2) { val y = m[4 + i]; val u = m[8 + i]; pm[i] = m[i]; pm[4 + i] = y * c - u * q; pm[8 + i] = y * q + u * c; pm[12 + i] = m[12 + i] - m[i] * bk + u * z - pm[8 + i] * z }; pm[3] = 0f; pm[7] = 0f; pm[11] = 0f; pm[15] = 1f; p.mat4("uModel", pm); part("sniper_bolt")?.draw() }
        for (a in fit) if (a.slot != Weapons.Slot.MAG && arm in a.on) { mounted(m, arm, a.slot.id, pm); p.mat4("uModel", pm); part(a.part)?.draw() }
    }
    private fun back(m: FloatArray, k: Float) { m.copyInto(pm); for (i in 0..2) pm[12 + i] = m[12 + i] - m[i] * k }
    private fun mounted(m: FloatArray, arm: Arm, point: String, o: FloatArray) { val a = Weapons.point(arm, point); m.copyInto(o); for (i in 0..2) o[12 + i] = m[12 + i] + m[i] * a[0] + m[4 + i] * a[1] + m[8 + i] * a[2] }
    /** the rack behind the pilot with what stands in it: [long] the crew's guns, those somebody has in his hands not there; [m] the launch's frame */
    fun rack(p: Program, m: FloatArray, long: List<Pair<Arm, List<Weapons.Att>>>, near: Boolean) {
        // it faces ahead, towards the pilot's back; the guns stand muzzle up, rolled on their side: along the gun is up, its left is out, its top to the left
        val r = at; m.copyInto(r); for (i in 0..2) r[12 + i] = m[12 + i] + m[i] * RACK[0] + m[4 + i] * RACK[1] + m[8 + i] * RACK[2]; p.mat4("uModel", r); part("rack")?.draw(); val used = HashSet<String>()
        for (q in long) { val at = (listOf(q.first.id) + listOf("rifle", "sniper")).firstOrNull { it !in used && (it != "pistol" || q.first == Arm.PISTOL) } ?: continue; if (!q.first.long && at != "pistol") continue; used.add(at); val a = Weapons.at("rack", at) ?: continue; val g = FloatArray(16); for (i in 0..2) { g[i] = r[8 + i]; g[4 + i] = r[i]; g[8 + i] = r[4 + i]; g[12 + i] = r[12 + i] + r[i] * a[0] + r[4 + i] * a[1] + r[8 + i] * a[2] }; g[15] = 1f; weapon(p, q.first, emptyList(), g, g, far = !near) }
    }
    /** a weapon on the armoury's wall or its shelf, muzzle to the right; [w] the wall's frame */
    fun wall(p: Program, w: FloatArray, arms: List<Pair<Arm, List<Weapons.Att>>>) { p.mat4("uModel", w); part("armory_wall")?.draw()
        for ((arm, fit) in arms) { val a = Weapons.at("wall", arm.id) ?: continue; val g = FloatArray(16); for (i in 0..2) { g[i] = w[4 + i]; g[4 + i] = -w[i]; g[8 + i] = w[8 + i]; g[12 + i] = w[12 + i] + w[i] * a[0] + w[4 + i] * a[1] + w[8 + i] * a[2] }; g[15] = 1f; weapon(p, arm, emptyList(), g, g) } }
    fun lost() { gen++; made.clear(); parts.clear(); sought.clear(); asked = false; fxP = null; fxM = null; holeP = null; holeM = null }
    fun release() { if (!asked) return; gen++; made.clear(); parts.values.forEach { it.release() }; parts.clear(); sought.clear(); asked = false; bits.clear(); cases.clear(); guns.clear(); theirs.clear() }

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
        for (e in ArmedRun.gunOut2) { if (e == Sidearm.Ev.SHOT && gunShown) { val d = floatArrayOf(gunAt[0], gunAt[1], gunAt[2]); val arm = ArmedRun.gun?.arm ?: Arm.PISTOL; val fit = com.blazebaal.venice.jobs.Armory.fitted(arm); val mu = Weapons.muzzle(arm, fit); val ej = Weapons.point(arm, "eject"); muzzle(gunAt[12] + gunAt[0] * mu[0] + gunAt[4] * mu[1] + gunAt[8] * mu[2], gunAt[13] + gunAt[1] * mu[0] + gunAt[5] * mu[1] + gunAt[9] * mu[2], gunAt[14] + gunAt[2] * mu[0] + gunAt[6] * mu[1] + gunAt[10] * mu[2], d, if (ArmedRun.gun?.st?.quiet == true) 0.28f else if (arm == Arm.SNIPER) 1.5f else 1f); if (ArmedRun.gun?.st?.quiet == true) flash[3] = 0.12f
                val b = ArmedRun.a?.let { GameSpeed.v } ?: GameSpeed.v; cases.add(Loose(FloatArray(3) { gunAt[12 + it] + gunAt[it] * ej[0] + gunAt[4 + it] * ej[1] + gunAt[8 + it] * ej[2] }, FloatArray(3) { -gunAt[4 + it] * rr(1.4f, 2.1f) + gunAt[8 + it] * rr(1.2f, 1.9f) - gunAt[it] * rr(0.2f, 0.6f) + b[it] }, arm.id + "_case", 0f, rr(14f, 26f))); while (cases.size > 14) cases.removeAt(0) }
            if (e == Sidearm.Ev.MAG_OUT && gunShown) cases.add(Loose(FloatArray(3) { gunAt[12 + it] }, FloatArray(3) { -gunAt[8 + it] * 0.7f + GameSpeed.v[it] }, (ArmedRun.gun?.arm ?: Arm.PISTOL).id + "_mag", 0f, 3f)) }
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
        val g = ArmedRun.gun; val hg = d?.gun; if (g == null || g.up <= 0.01f || crew == null && (hg == null || !d.ready) || eye[0].isNaN()) { drv = null; gunShown = false; magShown = false; hg?.up = 0f; return }
        val b = ArmedRun.barrel; bl[0] = b[0] * me[0] + b[1] * me[1] + b[2] * me[2]; bl[1] = b[0] * me[4] + b[1] * me[5] + b[2] * me[6]; bl[2] = b[0] * me[8] + b[1] * me[9] + b[2] * me[10]; val y = atan2(bl[1], bl[0]); val p = asin(bl[2].coerceIn(-1f, 1f))
        if (crew != null) { val h = crew.hold; for (i in 0..2) el[i] = eyeL[i]; el[0] -= cos(y) * 0.09f; el[1] -= sin(y) * 0.09f        // the camera stands a little before the eyes
            val long = g.arm.long; val st = Weapons.sight(g.arm, com.blazebaal.venice.jobs.Armory.fitted(g.arm)); h.aim(el, y, p, g.up, g.kick, g.reload, g.load / 1.65f, g.arm, true, crew.knee, GameSpeed.dt, if (long) com.blazebaal.venice.jobs.RaidRun.sight else if (g.reload < 0f) sm((g.up - 0.55f) / 0.45f) else 0f, sightZ = st[2]); crew.holds = true; magShown = h.magIn; put(me, h); drv = null; hg?.up = 0f; return }
        ask(hg!!, y, p, g.up, g.kick, g.reload, g.load); drv = d; gunShown = true
    }
    private fun ask(h: HelmGun, yaw: Float, pitch: Float, up: Float, kick: Float, reload: Float, load: Float) { h.yaw = yaw; h.pitch = pitch; h.up = up; h.kick = kick; h.reload = reload; h.load = load }
    private val bl = FloatArray(3); private val el = FloatArray(3); private var drv: Driver? = null
    /** a hold's gun, from the frame [m] it is kept in to the world */
    private fun world(m: FloatArray, a: FloatArray, o: FloatArray) { for (c in 0..3) for (r in 0..2) o[c * 4 + r] = m[r] * a[c * 4] + m[4 + r] * a[c * 4 + 1] + m[8 + r] * a[c * 4 + 2] + (if (c == 3) m[12 + r] else 0f); o[3] = 0f; o[7] = 0f; o[11] = 0f; o[15] = 1f }
    /** your own gun as it hangs in your hand, once the body is posed */
    fun put(m: FloatArray, h: GunHold) { world(m, h.gun, gunAt); world(m, h.mag, magAt); gunShown = true }
    /** somebody else's */
    fun held(m: FloatArray, h: GunHold, arm: Arm, fit: List<Weapons.Att> = emptyList()) { val o = Other(arm, h.magIn, fit); world(m, h.gun, o.gun); world(m, h.mag, o.mag); others.add(o) }
    private class Other(val arm: Arm, val magIn: Boolean, val fit: List<Weapons.Att>) { val gun = FloatArray(16); val mag = FloatArray(16) }
    private val others = ArrayList<Other>()
    /** another player at his wheel with a pistol up, as he told ([yaw], [pitch] in his boat's frame), before he is posed; then, once he is, the pistol in his hand */
    fun wheelArm(d: Driver, a: com.blazebaal.venice.jobs.RaidRun.Held?) { val h = d.gun ?: return; if (a == null || a.arm != Arm.PISTOL) h.up = 0f else ask(h, a.yaw, a.pitch, h.up + (a.up - h.up) * 0.35f, a.kick, a.reload, Sidearm.RELOAD) }
    fun wheelGun(d: Driver, fit: List<Weapons.Att> = emptyList()) { val h = d.gun ?: return; if (h.w < 0.35f) return; held(d.frameNow, h.hold, Arm.PISTOL, fit) }
    /** let go: from there it falls */
    fun dropped(p: FloatArray, vx: Float, vy: Float) { guns.add(Loose(p.copyOf(3), floatArrayOf(vx, vy, 0.4f), "pistol", 0f, rr(2f, 5f))) }

    /** the solid things, with the generic program */
    fun draw(p: Program, inside: Boolean) {
        if (parts.isEmpty()) { others.clear(); return }; drv?.let { d -> val h = d.gun; if (h != null && h.w >= 0.35f && d.ready) { put(d.frameNow, h.hold); magShown = h.hold.magIn } else gunShown = false }; glUniform4f(p.loc("uTilt"), 0f, 0f, 0f, 0f); p.f("uPaintOn", 0f); glUniform1f(p.loc("uDither"), 0f)
        if (gunShown) ArmedRun.gun?.let { g -> val A = com.blazebaal.venice.jobs.Armory; if (!(inside && A.scoped && com.blazebaal.venice.jobs.RaidRun.sight > 0.72f)) weapon(p, g.arm, A.fitted(g.arm), gunAt, if (magShown) magAt else null, g.slide, g.bolt)
            if (A.laser) { val s = Weapons.point(g.arm, "side"); val o = FloatArray(3) { gunAt[12 + it] + gunAt[it] * (s[0] + 0.03f) + gunAt[4 + it] * s[1] + gunAt[8 + it] * s[2] }; bits.add(Bit(o, FloatArray(3) { gunAt[it] * 120f }, 0.012f, 0.0016f, floatArrayOf(1.7f, 0.05f, 0.04f), 0f, 0)) } }
        for (o in others) weapon(p, o.arm, o.fit, o.gun, if (o.magIn) o.mag else null, far = o.arm.long && hypot(o.gun[12] - eyeW[0], o.gun[13] - eyeW[1]) > 9f); others.clear()
        for (l in listOf(cases, guns)) for (c in l) { val s = sin(c.a); val q = cos(c.a); val m = floatArrayOf(q, s * 0.8f, s * 0.6f, 0f, -s * 0.8f, q, 0f, 0f, -s * 0.6f, 0f, q, 0f, c.p[0], c.p[1], c.p[2], 1f); if (c.what == "pistol") gun(p, m, 0f, m) else { p.mat4("uModel", m); part(c.what)?.draw() } }
    }
    private fun gun(p: Program, m: FloatArray, slide: Float, mag: FloatArray?) = weapon(p, Arm.PISTOL, emptyList(), m, mag, slide)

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
        /** the rack's place aboard: behind the pilot, by the cabin's side */ private val RACK = floatArrayOf(-0.55f, -0.44f, 0.84f)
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
