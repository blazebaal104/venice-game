// What moves on a boat of the traffic besides the hull: its outboards (steered, trimmed, tilted, the propeller turning), its wheel, its throttle, the tiller, the oar.
// The wheel and the propeller are cut out of the models they came in (core/BoatCut), unless the boat has its own wheel_<model>, tiller_<model> meshes.
package com.blazebaal.venice.render

import com.blazebaal.venice.core.*
import kotlin.math.*

class BoatMovers(/** a part's mesh as it is in the files, null: none (any thread) */ private val file: (String) -> FloatArray?) {
    private val loose = java.util.concurrent.ConcurrentHashMap<String, FloatArray>(); private val meshes = HashMap<String, Mesh?>(); private val rigs = HashMap<Int, HelmRig?>()
    private val a = FloatArray(16); private val b = FloatArray(16); private val c = FloatArray(16); private val none = FloatArray(0); private val propOf = HashMap<String, String>()
    /** [d], just read as [name], without what is drawn on its own */
    fun strip(name: String, d: FloatArray): FloatArray { try {
        if (name.startsWith("hull_") && !name.endsWith("_lod")) { val m = name.substring(5); val l = BoatLayout.of(m) ?: return d; var out = d; val w = l.wheel
            if (w != null && !loose.containsKey("wheel_$m")) { val own = file("wheel_$m"); if (own != null) { loose["wheel_$m"] = own; whole.add("wheel_$m") } else if (l.wheelOwn) loose["wheel_$m"] = made(w) }
            if (w != null && !l.wheelOwn && loose["wheel_$m"].let { it == null || it.size == 0 || "wheel_$m" in cut }) BoatCut.wheel(out, w)?.let { out = it.first; loose["wheel_$m"] = it.second; cut.add("wheel_$m") }
            l.tiller?.let { t -> val own = file("tiller_$m"); if (own != null) { loose["tiller_$m"] = own; whole.add("tiller_$m") } else BoatCut.split(out) { x, y, z -> near(x, y, z, t) }?.let { out = it.first; loose["tiller_$m"] = it.second } }
            return out }
        if (name == "console") return BoatCut.wheel(d, CONSOLE)?.let { loose["wheel_console"] = it.second; it.first } ?: d
        if (name.startsWith("ob_")) file("prop_ob_${name.split('_')[1]}")?.let { loose["prop_$name"] = it; whole.add("prop_$name"); return d }
        if (name.startsWith("ob_")) return BoatCut.prop(d, name.split('_')[1].toFloat())?.let { loose["prop_$name"] = it.second; it.first } ?: d
    } catch (e: Exception) { android.util.Log.e("Venice", "boat parts $name", e) }; return d }
    /** came in a file of their own, which the boat's kit lists too */ private val whole: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val cut: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** what [strip] took off [name], for a boat drawn all in one piece */
    fun off(name: String): FloatArray? { val n = when { name.startsWith("ob_") -> "prop_$name"; name == "console" -> "wheel_console"; else -> name }; return if (n in whole) null else loose[n] }
    private fun near(x: Float, y: Float, z: Float, t: FloatArray): Boolean { val dx = t[3] - t[0]; val dy = t[4] - t[1]; val dz = t[5] - t[2]; val k = (((x - t[0]) * dx + (y - t[1]) * dy + (z - t[2]) * dz) / (dx * dx + dy * dy + dz * dz)).coerceIn(-0.12f, 0.92f); val ex = x - t[0] - dx * k; val ey = y - t[1] - dy * k; val ez = z - t[2] - dz * k; return ex * ex + ey * ey + ez * ez < 0.0036f }
    /** a plain wheel where the hull has none, on its short column */
    private fun made(w: FloatArray): FloatArray { val o = BoatDress.Out(); val s = sin(w[4]); val k = cos(w[4]); fun p(an: Float, r: Float, d: Float) = floatArrayOf(w[0] + s * cos(an) * r - k * d, w[1] + sin(an) * r, w[2] + k * cos(an) * r + s * d)
        val black = floatArrayOf(0.05f, 0.05f, 0.055f); val steel = floatArrayOf(0.55f, 0.56f, 0.58f); val n = 20
        for (i in 0 until n) { val q = p(i * 2f * PI.toFloat() / n, w[3], 0f); val e = p((i + 1) * 2f * PI.toFloat() / n, w[3], 0f); BoatDress.rod(o, q[0], q[1], q[2], e[0], e[1], e[2], 0.014f, -1.5f, black, 6) }
        for (i in 0..2) { val q = p(i * 2f * PI.toFloat() / 3f + PI.toFloat(), 0.02f, -0.02f); val e = p(i * 2f * PI.toFloat() / 3f + PI.toFloat(), w[3], 0f); BoatDress.rod(o, q[0], q[1], q[2], e[0], e[1], e[2], 0.010f, -1.85f, steel, 5) }
        val q = p(0f, 0f, 0.01f); val e = p(0f, 0f, -0.16f); BoatDress.rod(o, q[0], q[1], q[2], e[0], e[1], e[2], 0.032f, -1.6f, black, 8); return o.result() }
    /** the pedestal seats of [model] where the hull has none: a post, a foot, a cushion with a low back */
    fun stools(model: String): FloatArray { val l = BoatLayout.of(model) ?: return none; val o = BoatDress.Out(); val steel = floatArrayOf(0.55f, 0.56f, 0.58f); val vinyl = floatArrayOf(0.80f, 0.79f, 0.74f)
        for (s in listOf(l.helm) + l.seats) { if (s.kind != "stool") continue; val c = cos(s.yaw); val n = sin(s.yaw); val h = s.z - s.floor; val x = s.x - c * 0.03f; val y = s.y - n * 0.03f; if (h > 0.16f) { BoatDress.rod(o, x, y, s.floor, x, y, s.z - 0.07f, 0.035f, -1.85f, steel, 8); BoatDress.rod(o, x, y, s.floor, x, y, s.floor + 0.025f, 0.13f, -1.85f, steel, 12) }
            BoatDress.box(o, x, y, s.z - 0.045f, 0.19f, 0.20f, min(0.045f, h / 2f), -1.6f, vinyl); if (h > 0.3f) BoatDress.box(o, x - c * 0.21f, y - n * 0.21f, s.z + 0.10f, if (abs(c) > 0.7f) 0.03f else 0.18f, if (abs(c) > 0.7f) 0.18f else 0.03f, 0.10f, -1.6f, vinyl) }
        return o.result() }
    private fun mesh(n: String, d: () -> FloatArray?): Mesh? { meshes[n]?.let { return it }; if (n in meshes) return null; val q = d(); if (q == null) return null; return (if (q.isEmpty()) null else Mesh(q)).also { meshes[n] = it } }
    fun rig(v: BoatCatalog.Variant): HelmRig? = rigs.getOrPut(v.id) { BoatLayout.of(v.model)?.let { HelmRig(v, it) } }
    private fun turned(px: Float, py: Float, pz: Float, ax: Float, ay: Float, az: Float, an: Float, o: FloatArray) { val s = sin(an); val k = cos(an); val t = 1f - k; o.fill(0f); o[15] = 1f; o[0] = t * ax * ax + k; o[1] = t * ax * ay + s * az; o[2] = t * ax * az - s * ay; o[4] = t * ax * ay - s * az; o[5] = t * ay * ay + k; o[6] = t * ay * az + s * ax; o[8] = t * ax * az + s * ay; o[9] = t * ay * az - s * ax; o[10] = t * az * az + k
        o[12] = px - o[0] * px - o[4] * py - o[8] * pz; o[13] = py - o[1] * px - o[5] * py - o[9] * pz; o[14] = pz - o[2] * px - o[6] * py - o[10] * pz }
    /** the wheel of [model] turned by [an] (rad, + anticlockwise for whoever steers) in the hull's matrix [m] */
    fun wheel(p: Program, m: FloatArray, model: String, w: FloatArray, an: Float) { val q = mesh("wheel_$model") { loose["wheel_$model"] } ?: return; turned(w[0], w[1], w[2], -cos(w[4]), 0f, sin(w[4]), an, a); Mat4.mul(m, a, b); p.mat4("uModel", b); q.draw() }
    /** all that moves on [v], whose hull is at [m]; [part] gets a part's mesh data; [d] how far it is; [folk] who drives it, when they are there to see */
    fun draw(p: Program, m: FloatArray, v: BoatCatalog.Variant, r: BoatRide?, d: Float, part: (String) -> FloatArray?, folk: AboardFolk?) { val g = rig(v); val st = r?.steer ?: 0f
        for (q in g?.motors ?: emptyList()) { val hp = g!!.hp1; val o = mesh(q.name) { part(q.name) } ?: continue; Outboard.matrix(-st * Outboard.STEER, Outboard.angle(r?.trim ?: 0.12f, r?.tilt ?: 0f), a); a[12] += q.x; a[13] += q.y; a[14] += q.z + Outboard.drop(hp); Mat4.mul(m, a, b); p.mat4("uModel", b); o.draw()
            if (d < 60f) mesh(propOf.getOrPut(q.name) { "prop_${q.name}" }) { loose["prop_${q.name}"] ?: none }?.let { pr -> val h = Outboard.hub(hp); turned(h[0], h[1], h[2], 1f, 0f, 0f, r?.spin ?: 0f, a); Mat4.mul(b, a, c); p.mat4("uModel", c); pr.draw() } }
        if (d > 90f || g == null) return; val l = g.l; val con = v.parts.firstOrNull { it.name == "console" }
        if (con != null) { val q = mesh("wheel_console") { loose["wheel_console"] }; if (q != null) { turned(CONSOLE[0], CONSOLE[1], CONSOLE[2], -cos(CONSOLE[4]), 0f, sin(CONSOLE[4]), st * 2f, a); a[12] += con.x; a[13] += con.y; a[14] += con.z; Mat4.mul(m, a, b); p.mat4("uModel", b); q.draw() } }
        else l.wheel?.let { w -> wheel(p, m, v.model, w, st * 2f) }
        l.tiller?.let { t -> for (n in arrayOf("tiller_", "rudder_")) (if (n == "tiller_") mesh(n + v.model) { loose[n + v.model] ?: none } else if (v.parts.any { it.name == n + v.model }) mesh(n + v.model) { part(n + v.model) } else null)?.let { q -> turned(t[3], t[4], t[5], 0f, 0f, 1f, -st * 0.55f, a); Mat4.mul(m, a, b); p.mat4("uModel", b); q.draw() } }
        val pn = "prop_${v.model}"; if (d < 60f) l.prop?.let { h -> if (v.parts.any { it.name == pn }) mesh(pn) { part(pn) }?.let { q -> turned(h[0], h[1], h[2], 1f, 0f, 0f, r?.spin ?: 0f, a); Mat4.mul(m, a, b); p.mat4("uModel", b); q.draw() } }
        // the boat's own throttle: about its foot, the knob under the hand
        val ln = "lever_${v.model}"; val lev = if (v.parts.any { it.name == ln }) l.lever else null
        if (lev != null) mesh(ln) { part(ln) }?.let { q -> turned(lev[0], lev[1], lev[2] - 0.09f, 0f, 1f, 0f, (r?.throttle ?: 0f) * 0.7f, a); Mat4.mul(m, a, b); p.mat4("uModel", b); q.draw() }
        if (folk == null || d > 60f) return
        if (con == null && lev == null) g.knob(r?.throttle ?: 0f)?.let { k -> mesh("lever") { lever() }?.let { q -> turned(0f, 0f, 0f, 0f, 1f, 0f, (r?.throttle ?: 0f) * 0.7f, a); a[12] = k[0]; a[13] = k[1]; a[14] = k[2]; Mat4.mul(m, a, b); p.mat4("uModel", b); q.draw() } }
        if (folk.rows) mesh("oar") { oar() }?.let { q -> along(folk.oarP, folk.oarD, a); Mat4.mul(m, a, b); p.mat4("uModel", b); q.draw() } }
    private fun along(p: FloatArray, d: FloatArray, o: FloatArray) { val h = max(1e-4f, hypot(d[0], d[1])); o[0] = d[0]; o[1] = d[1]; o[2] = d[2]; o[3] = 0f; o[4] = -d[1] / h; o[5] = d[0] / h; o[6] = 0f; o[7] = 0f; o[8] = -d[2] * o[5]; o[9] = d[2] * o[4]; o[10] = h; o[11] = 0f; o[12] = p[0]; o[13] = p[1]; o[14] = p[2]; o[15] = 1f }
    private fun lever() = BoatDress.Out().also { o -> val k = floatArrayOf(0.05f, 0.05f, 0.055f); BoatDress.rod(o, 0f, 0f, -0.13f, 0f, 0f, 0f, 0.008f, -1.85f, floatArrayOf(0.6f, 0.61f, 0.63f), 6); BoatDress.rod(o, 0f, -0.045f, 0f, 0f, 0.045f, 0f, 0.017f, -1.5f, k, 8); BoatDress.box(o, 0f, 0f, -0.16f, 0.05f, 0.03f, 0.035f, -1.6f, k) }.result()
    private fun oar() = BoatDress.Out().also { o -> val w = floatArrayOf(0.62f, 0.40f, 0.20f); BoatDress.rod(o, 0f, 0f, 0f, FerryRower.OAR - 1.3f, 0f, 0f, 0.022f, -1.85f, w, 8); BoatDress.box(o, FerryRower.OAR - 0.65f, 0f, 0f, 0.66f, 0.008f, 0.075f, -1.85f, w) }.result()
    fun lost() { meshes.clear() }
    companion object { /** a part of [model] that is drawn here, not with its kit */ fun moves(n: String, model: String) = n.startsWith("prop_ob_") || n == "prop_$model" || n == "wheel_$model" || n == "lever_$model" || n == "tiller_$model" || n == "rudder_$model" && BoatLayout.of(model)?.tiller != null
        /** the wheel of the loose console (part console): x, y, z, radius, tilt in its own frame */ val CONSOLE = floatArrayOf(-0.355f, -0.05f, 0.79f, 0.171f, 0.5f) }
}
