// The cargo job on screen: the barge of tools/blender/jobs/cargo_boat.py with whatever the upgrades have added, its crane moved
// joint by joint (core/CargoCrane) and the four levers with it, the goods on the quay, in the arms, on the hook and in the
// hold (core/CargoWork, core/CargoHold), the gangplank, the depot's board, and the four people. Same shape as
// render/AmbulanceArt: everything is read on a worker, drawn once it is up.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.*

class CargoArt(private val ctx: Context) {
    /** set by the renderer every frame: the shift, the looks (core/Look codes), the upgrades 0..5 */
    var job: CargoJob? = null
    var meCode = ""; val menCodes = arrayOf("", ""); var bossCode = ""; var customerCode = ""
    var engine = 0; var loadLv = 0; var hullLv = 0; var hand = false
    /** the rim is drawn by the dash (its spokes leave the dials free) */
    var ownWheel = true; var wheel = 0f
    /** whether something may stand on the quay there (world) */
    var clear: (Float, Float) -> Boolean = { _, _ -> true }

    // ------------------------------------------------------------------ loading
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "cargo").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val data = ConcurrentHashMap<String, FloatArray>(); private val asked = HashSet<String>(); private val meshes = HashMap<String, Mesh>(); private val none = ConcurrentHashMap<String, Boolean>()
    @Volatile private var broken: Throwable? = null
    private class Pic { @Volatile var bmp: Sheet? = null; var asked = false; var tex = 0 }
    private val pics = HashMap<String, Pic>(); private var uploads = 0

    private fun mesh(name: String): Mesh? {
        meshes[name]?.let { return it }
        val d = data[name]
        if (d != null) { if (uploads >= 3) return null; uploads++; data.remove(name); return Mesh(d).also { meshes[name] = it } }
        if (asked.add(name)) worker.execute { read(name) }
        return null
    }
    private fun read(name: String) {
        try {
            if (name.startsWith("lever")) return            // comes with the crane's foot
            var d = FleetBake.readMesh(ctx.assets.open("jobs/cargo/$name.mesh"))
            if (name.endsWith("_base_0")) d = splitLevers(d, name.substring(0, 6))
            if (name.endsWith("_boom_0")) ring(d)
            MeshIndex.prepare(d); data[name] = d
        } catch (e: Throwable) { android.util.Log.e("Venice", "cargo $name", e); if (name == "hull_0" || name == "shelter_0") broken = e else none[name] = true }
    }
    /** the four levers cut out of the valve block, each about its own pivot, so that they can be pulled */
    private fun splitLevers(d: FloatArray, crane: String): FloatArray {
        val out = Array(5) { FloatArray(d.size) }; val n = IntArray(5); val tri = 36; var t = 0
        while (t + tri <= d.size) {
            val x = (d[t] + d[t + 12] + d[t + 24]) / 3f; val y = (d[t + 1] + d[t + 13] + d[t + 25]) / 3f; val z = (d[t + 2] + d[t + 14] + d[t + 26]) / 3f; var k = 4
            if (z > 0.648f && y < -0.28f && y > -0.46f) for (i in 0..3) if (abs(x + CargoCrane.X - CargoWork.LEVER_X[i]) < 0.02f) k = i
            System.arraycopy(d, t, out[k], n[k], tri)
            if (k < 4) for (v in 0..2) { val o = n[k] + v * 12; out[k][o] += CargoCrane.X - CargoWork.LEVER_X[k]; out[k][o + 1] -= CargoWork.LEVER_Y; out[k][o + 2] += CargoCrane.Z - CargoWork.LEVER_Z }
            n[k] += tri; t += tri
        }
        for (i in 0..3) if (n[i] > 0) { val l = out[i].copyOf(n[i]); MeshIndex.prepare(l); data["lever${i}_$crane"] = l }
        return out[4].copyOf(n[4])
    }
    /** the mark over the place the hook has to go: a flat ring in the crane's own yellow */
    private fun ring(boom: FloatArray) {
        if (data.containsKey("ring")) return
        // the biggest triangle of the boom is plain paint
        var best = 0; var area = 0f; var t = 0
        while (t + 36 <= boom.size) { val ax = boom[t + 12] - boom[t]; val az = boom[t + 14] - boom[t + 2]; val bx = boom[t + 24] - boom[t]; val bz = boom[t + 26] - boom[t + 2]; val a = abs(ax * bz - az * bx); if (a > area) { area = a; best = t }; t += 36 }
        val v = FloatArray(12); for (k in 0 until 12) v[k] = (boom[best + k] + boom[best + 12 + k] + boom[best + 24 + k]) / 3f; v[3] = 0f; v[4] = 0f; v[5] = 1f
        val n = 28; val o = FloatArray(n * 6 * 12); var i = 0
        fun p(a: Float, r: Float) { v.copyInto(o, i); o[i] = cos(a) * r; o[i + 1] = sin(a) * r; o[i + 2] = 0f; i += 12 }
        for (k in 0 until n) { val a = 2 * PI.toFloat() * k / n; val b = 2 * PI.toFloat() * (k + 1) / n; p(a, 0.30f); p(a, 0.42f); p(b, 0.42f); p(a, 0.30f); p(b, 0.42f); p(b, 0.30f) }
        MeshIndex.prepare(o); data["ring"] = o
    }
    private fun bind(name: String, p: Program): Boolean {
        val q = pics.getOrPut(name) { Pic() }
        if (q.tex == 0) {
            val b = q.bmp
            if (b == null) { if (!q.asked) { q.asked = true; worker.execute { try { q.bmp = Sheet.read(ctx, "jobs/cargo/$name.webp") } catch (e: Throwable) { android.util.Log.e("Venice", "cargo $name", e); broken = e } } }; return false }
            glActiveTexture(GL_TEXTURE6); q.tex = b.upload(); q.bmp = null
        }
        glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, q.tex); p.i("uAtlas", 6); return true
    }
    private val paint get() = if (hullLv >= 5) "boat_2" else if (hullLv >= 3) "boat_1" else "boat_0"
    /** what the last picture of the boat was made of, for the self-test */ var seen = ""
    fun warm() { for (n in listOf("hull", "shelter", "engine_a", "cranea_base", "cranea_boom")) mesh("${n}_0") }

    // ------------------------------------------------------------------ drawing
    private val frame = FloatArray(16); private val a = FloatArray(16); private val b = FloatArray(16); private val c = FloatArray(16); private val idle = CargoCrane()
    private fun part(p: Program, name: String, l: Int, m: FloatArray) {
        val q = mesh("${name}_$l") ?: (if (l != 0) meshes["${name}_0"] else null) ?: return; p.mat4("uModel", m); q.draw()
    }
    /** [m] is in the boat's frame */
    private fun onBoat(p: Program, name: String, l: Int, m: FloatArray) { Mat4.mul(frame, m, c); part(p, name, l, c) }
    private fun at(x: Float, y: Float, z: Float, yaw: Float, o: FloatArray, sx: Float = 1f, sy: Float = 1f, sz: Float = 1f): FloatArray { val cs = cos(yaw); val sn = sin(yaw); o.fill(0f); o[0] = cs * sx; o[1] = sn * sx; o[4] = -sn * sy; o[5] = cs * sy; o[10] = sz; o[12] = x; o[13] = y; o[14] = z; o[15] = 1f; return o }
    private fun lod(d: Float, simple: Boolean) = if (d < (if (simple) 12f else 24f)) 0 else if (d < 50f) 1 else if (d < 110f) 2 else 3

    fun draw(p: Program, bm: FloatArray, camX: Float, camY: Float, camZ: Float, time: Float, reflection: Boolean, simple: Boolean) {
        if (!reflection && com.blazebaal.venice.SelfTest.on) seen = "at %.1f %.1f %.2f w %.1f, camera %.1f %.1f %.1f, job %b, broken %s, paint %d, hull %s, meshes %d".format(bm[12], bm[13], bm[14], bm[15], camX, camY, camZ, job != null, broken, pics[paint]?.tex ?: -1, meshes.keys.filter { it.startsWith("hull") }, meshes.size)
        if (bm[15] == 0f) return
        broken?.let { throw IllegalStateException("cargo art", it) }
        if (!reflection) uploads = 0
        bm.copyInto(frame); val j = job ?: return
        val d = sqrt((camX - bm[12]).pow(2) + (camY - bm[13]).pow(2) + (camZ - bm[14]).pow(2)); val l = if (reflection) 3 else lod(d, simple)
        glUniform1f(p.loc("uDither"), 0f); p.f("uFadeDist", 0f); p.f("uCut", 0f)      // (what fades in the city left the boat half drawn, or not at all)
        if (bind(paint, p)) {
            part(p, "hull", l, frame); part(p, "shelter", l, frame); part(p, if (engine >= 4) "engine_c" else if (engine >= 2) "engine_b" else "engine_a", l, frame)
            if (hullLv >= 1) part(p, "fenders", l, frame); if (hullLv >= 2) part(p, "steel_belt", l, frame)
            if (loadLv >= 2) part(p, "stakes", l, frame); if (loadLv >= 4) part(p, "tarp", l, frame); if (loadLv >= 5 && l < 3) part(p, "floor_mat", l, frame)
            if (ownWheel && l < 2) { val cs = cos(-wheel); val sn = sin(-wheel); val dx = 0.866f; val dz = -0.5f; a.fill(0f); a[0] = dx; a[2] = dz; a[4] = -dz * sn; a[5] = cs; a[6] = dx * sn; a[8] = -dz * cs; a[9] = -sn; a[10] = dx * cs; a[12] = -3.72f; a[14] = 1.30f; a[15] = 1f; onBoat(p, "wheel", l, a) }
            crane(p, j, l, reflection, time)
        }
        if (!bind("goods", p)) return
        goods(p, j, camX, camY, reflection, simple)
        p.mat4("uModel", frame)
    }
    private fun working(j: CargoJob) = j.phase.ordinal in CargoJob.Phase.ORDERS.ordinal..CargoJob.Phase.LOAD.ordinal || j.phase.ordinal in CargoJob.Phase.UNLOAD.ordinal..CargoJob.Phase.SIGN.ordinal || j.phase == CargoJob.Phase.RESULT && j.linesOn
    private fun crane(p: Program, j: CargoJob, l: Int, reflection: Boolean, time: Float) {
        val w = j.work; val k = w?.crane ?: idle; val n = if (loadLv >= 3) "craneb" else "cranea"
        at(CargoCrane.X, 0f, CargoCrane.Z, 0f, a); onBoat(p, "${n}_base", l, a)
        k.column(a); onBoat(p, "${n}_col", l, a); k.boomM(a); onBoat(p, "${n}_boom", l, a); k.jibM(a); onBoat(p, "${n}_jib", l, a)
        if (l < 3) { k.beam(0, a); onBoat(p, "${n}_ext1", l, a); k.beam(1, a); onBoat(p, "${n}_ext2", l, a); k.hook(a); onBoat(p, "${n}_hook", l, a); k.ram(false, a); onBoat(p, "ram_body", l, a); k.ram(true, a); onBoat(p, "ram_rod", l, a) }
        if (l > 0) return
        for (i in 0..3) {
            val q = mesh("lever${i}_$n") ?: continue; val t = k.levers[i] * CargoWork.TILT; val cs = cos(t); val sn = sin(t)
            a.fill(0f); a[0] = 1f; a[5] = cs; a[6] = sn; a[9] = -sn; a[10] = cs; a[12] = CargoWork.LEVER_X[i]; a[13] = CargoWork.LEVER_Y; a[14] = CargoWork.LEVER_Z; a[15] = 1f
            Mat4.mul(frame, a, c); p.mat4("uModel", c); q.draw()
        }
        // the rope from the sheave to the block
        rope(p, k, l)
        if (!reflection && w != null && hand && w.craneOn && w.stage in listOf(1, 2, 5, 6)) mesh("ring")?.let { q ->
            val s = 1f + 0.08f * sin(time * 5f); at(w.aimAt[0], w.aimAt[1], w.markZ + 0.05f, 0f, a, s, s, 1f); Mat4.mul(frame, a, c); p.mat4("uModel", c); glDisable(GL_CULL_FACE); q.draw() }
    }
    private fun rope(p: Program, k: CargoCrane, l: Int) {
        // the ram's thin rod, stretched, does for the wire
        val q = mesh("ram_rod_$l") ?: return; val x1 = k.tip[0] + k.swingX; val y1 = k.tip[1] + k.swingY; val dx = x1 - k.tip[0]; val dy = y1 - k.tip[1]
        // local x (-0.62 .. 0.036) runs up the rope
        val len = k.wire / 0.656f; a.fill(0f); a[0] = -dx / 0.656f; a[1] = -dy / 0.656f; a[2] = len; a[4] = 0.22f; a[9] = 0.22f; a[12] = k.tip[0]; a[13] = k.tip[1]; a[14] = k.tip[2] - 0.036f * len; a[15] = 1f
        Mat4.mul(frame, a, c); p.mat4("uModel", c); q.draw()
    }

    private fun goods(p: Program, j: CargoJob, camX: Float, camY: Float, reflection: Boolean, simple: Boolean) {
        val w = j.work; val busy = w != null && (w.working || j.phase.ordinal >= CargoJob.Phase.UNLOAD.ordinal)
        fun one(k: Cargo.Kind, m: FloatArray) { val d = hypot(m[12] - camX, m[13] - camY); if (d < 170f) part(p, k.id, if (reflection) 3 else lod(d * 1.6f, simple), m) }
        for (q in j.hold.pieces) {
            if (busy && w!!.where.containsKey(q)) { w.matrix(q, b); one(q.kind, b) }
            else if (q.aboard) { j.hold.matrix(q, a); Mat4.mul(frame, a, b); one(q.kind, b) }
        }
        if (!reflection && loadLv >= 1) for (q in j.hold.pieces) if (q.aboard && q.toppled == 0 && !q.fell && j.hold.pieces.none { it.on === q }) {
            at(q.x, q.y, CargoHold.FLOOR, 0f, a, 1f, (q.hw * 2f + 0.02f) / 1.32f, (q.z + q.kind.h - CargoHold.FLOOR) / 1.004f + 0.004f); onBoat(p, "lash", 0, a) }
        w?.slung?.let { q -> if (!reflection) { w.matrix(q, b); val s = w.sling(q); at(0f, 0f, q.kind.h + s, 0f, a, q.hl / 0.509f, q.hw / 0.509f, s / 1.005f); Mat4.mul(b, a, c); part(p, "sling", 0, c) } }
        // what was left on the last quay stays there until it is out of sight
        val left = j.left; if (left != null && !reflection) for ((q, v) in left.where) if (v == 0) { left.matrix(q, b); one(q.kind, b) }
        if (reflection) return
        for (s in listOf(w, left)) if (s != null && hypot(s.ex - camX, s.ey - camY) < 150f) site(p, s, simple, camX, camY)
        if (w != null && working(j)) {
            w.plank(pa, pb); val dx = pb[0] - pa[0]; val dy = pb[1] - pa[1]; val dz = pb[2] - pa[2]; val r = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.1f); val hx = hypot(dx, dy).coerceAtLeast(0.01f)
            a.fill(0f); a[0] = dx / r; a[1] = dy / r; a[2] = dz / r; a[4] = -dy / hx; a[5] = dx / hx; a[8] = -dz / r * dx / hx; a[9] = -dz / r * dy / hx; a[10] = hx / r; a[12] = pa[0]; a[13] = pa[1]; a[14] = pa[2]; a[15] = 1f
            part(p, "gangplank", 0, a); at(CargoHold.GATE, 0.37f * w.side, CargoHold.FLOOR, 0f, a); onBoat(p, "step", 0, a)
        }
        // the sheet in the boss's or the customer's hand, and the pen when they sign
        if (w != null && men[2].ready && shownWork === w) { val h = men[2].handL; val act = w.people[2].act; at(h[0] + cos(act.yaw) * 0.10f - sin(act.yaw) * -0.09f, h[1] + sin(act.yaw) * 0.10f + cos(act.yaw) * -0.09f, h[2] + 0.02f, act.yaw + PI.toFloat() / 2f, a); part(p, "clipboard", 0, a)
            if (w.people[2].writing > 0.05f) { val r = men[2].handR; at(r[0], r[1], r[2] - 0.05f, act.yaw, a); part(p, "pen", 0, a) } }
    }
    private val pa = FloatArray(3); private val pb = FloatArray(3)
    // ---- the depot's things ashore: only where there is room for them
    private val props = HashMap<CargoWork, List<Pair<String, FloatArray>>>()
    private fun site(p: Program, w: CargoWork, simple: Boolean, camX: Float, camY: Float) {
        if (w.drop) return
        if (props.size > 4) props.keys.retainAll { it === w || it === job?.work || it === job?.left }
        val l = props.getOrPut(w) {
            val out = ArrayList<Pair<String, FloatArray>>(); val back = CargoWork.EDGE + min(w.depth - 0.55f, 2.6f)
            fun put(n: String, x: Float, q: Float, yaw: Float, r: Float) { val X = w.worldX(x, q); val Y = w.worldY(x, q); if ((0..7).all { clear(X + cos(it * 0.785f) * r, Y + sin(it * 0.785f) * r) }) out.add(n to at(X, Y, w.quayZ, w.worldYaw(yaw), FloatArray(16))) }
            put("board", -5.75f, back, -PI.toFloat() / 2, 0.6f); put("trolley", -6.9f, back - 0.2f, 0.6f, 0.4f); put("pallets", 5.3f, back, 0.1f, 0.8f); put("pallets", 6.8f, back - 0.1f, 0f, 0.8f); out
        }
        for ((n, m) in l) part(p, n, lod(hypot(m[12] - camX, m[13] - camY) * 1.4f, simple), m)
    }
    fun shadow(p: Program, bm: FloatArray): Boolean { if (bm[15] == 0f) return false; val m = meshes["hull_2"] ?: meshes["hull_0"] ?: return false; p.mat4("uModel", bm); m.draw(); (meshes["shelter_2"] ?: meshes["shelter_0"])?.draw(); return true }

    // ------------------------------------------------------------------ the people
    private val men = Array(3) { Actor(ctx) }; private val me = Actor(ctx); private val ident = Mat4.identity(); private var shownWork: CargoWork? = null
    val meAway get() = job?.let { j -> working(j) && j.work?.meAway == true } == true && me.ready
    val meEye get() = me.eye
    private val through: (CargoWork, Float) -> Unit = { q, h -> if (q === shownWork) for (i in 0..2) men[i].between(ident, q.people[i].act, h); if (q === job?.work && meCode.isNotEmpty()) me.between(ident, q.me.act, h) }
    fun pose(bm: FloatArray, dt: Float, camX: Float, camY: Float) {
        val j = job ?: return; if (bm[15] == 0f) return; bm.copyInto(frame)
        val w = j.work; val l = j.left; val s = if (w != null && hypot(w.ex - camX, w.ey - camY) < 120f) w else if (l != null && hypot(l.ex - camX, l.ey - camY) < 120f) l else null
        shownWork = s
        // (hurried, the work takes several small steps a frame: the bodies were there for all of them but the last, which is this one)
        j.between = through
        val dt = if (dt > 0f && j.pace.running) j.pace.step else dt
        if (s != null) for (i in 0..2) { men[i].want(if (i < 2) menCodes[i] else if (s.drop) customerCode else bossCode); men[i].update(ident, s.people[i].act, dt) }
        me.want(if (w != null && (working(j) || j.phase == CargoJob.Phase.MOOR_IN || j.phase == CargoJob.Phase.MOOR_OUT)) meCode else ""); if (w != null && meCode.isNotEmpty()) me.update(ident, w.me.act, dt)
    }
    /** an invisible lid under the hold's rail (depth only, before the water): its floor is under the waterline, so without it the canal shows inside */
    private var lid: Mesh? = null
    fun drawLid(p: Program) {
        if (job == null || frame[15] == 0f) return
        val l = lid ?: run {
            val o = ArrayList<Float>(); val xs = floatArrayOf(-5.2f, -2.4f, 2.5f); val hw = floatArrayOf(1.16f, 1.36f, 1.36f)
            fun v(i: Int, s: Int) { o.add(xs[i]); o.add(s * hw[i]); o.add(0.58f); o.add(0f); o.add(0f); o.add(1f); for (k in 0 until 6) o.add(if (k == 2) -1.1f else 0f) }
            for (i in 0 until xs.size - 1) { v(i, -1); v(i + 1, -1); v(i + 1, 1); v(i, -1); v(i + 1, 1); v(i, 1) }
            Mesh(o.toFloatArray()).also { lid = it }
        }
        android.opengl.GLES30.glColorMask(false, false, false, false); p.mat4("uModel", frame); l.draw(); android.opengl.GLES30.glColorMask(true, true, true, true)
    }

    fun people(vp: FloatArray, helmView: Boolean, sun: FloatArray, sunCol: FloatArray, sky: FloatArray, cam: FloatArray) {
        if (shownWork != null) for (q in men) if (q.ready) q.draw(vp, false, sun, sunCol, sky, cam, 1f)
        if (meAway) me.draw(vp, helmView, sun, sunCol, sky, cam, 1f)
    }

    fun release() {
        for (q in men) q.release(); me.release(); lid?.release(); lid = null; for (m in meshes.values) m.release(); meshes.clear(); asked.clear(); data.clear(); job?.between = null; job = null; frame[15] = 0f
        for (q in pics.values) if (q.tex != 0) glDeleteTextures(1, intArrayOf(q.tex), 0); pics.clear(); props.clear(); worker.shutdownNow()
    }
    fun dropContext() { for (q in men) q.dropContext(); me.dropContext(); worker.shutdownNow() }
}
