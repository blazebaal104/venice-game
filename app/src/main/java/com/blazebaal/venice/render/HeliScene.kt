// The police helicopter drawn (tools/blender/jobs/helicopter.py): three bodies by distance, the rotors as the eye sees them turning,
// its lights, the searchlight's shaft. The flying is core/Heli's.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.Heli
import com.blazebaal.venice.core.Mat4
import com.blazebaal.venice.core.MeshIndex
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.jobs.HeliOps
import kotlin.math.*

class HeliScene(private val ctx: Context, /** the television's: red where the police's is blue, and no words */ private val tv: Boolean = false, private val who: () -> Heli? = { HeliOps.heli }) {
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "heli-models").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    private val made = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>(); private val parts = HashMap<String, Mesh>(); private var asked = false; @Volatile private var gen = 0
    private val names = listOf("heli_2", "heli_1", "heli_0", "heli_glass", "heli_in", "heli_head_1", "heli_head_0", "heli_tailhead", "heli_yoke", "heli_spot", "heli_spoton")
    private val me = FloatArray(16); private var h: Heli? = null; private var dist = 1e9f; private var time = 0f; private var rotor: Program? = null; private var rotorM: Mesh? = null; private var bad = false; private val loc = FloatArray(16); private var wasShown = false
    val on get() = h != null && parts.containsKey("heli_2")

    private fun television(d: FloatArray) { var o = 0; while (o + 36 <= d.size) { if (abs(d[o + 11] + 1.5f) < 0.02f && d[o + 8] > 0.7f) for (k in 1..2) for (i in 0..2) d[o + k * 12 + i] = d[o + i] else for (k in 0..2) { val q = o + k * 12; if (abs(d[q + 11] + 1.88f) < 0.02f && d[q + 10] > d[q + 8] * 2.2f) { val b = d[q + 10] / 0.27f; d[q + 8] = 0.36f * b; d[q + 9] = 0.018f * b; d[q + 10] = 0.028f * b } }; o += 36 } }
    private fun load() { if (asked) return; asked = true; val g = gen; worker.execute { for (n in names) { if (g != gen) return@execute; val d = readMeshFloats(ctx, "boats/heli/$n.mesh") ?: continue; if (tv) television(d); MeshIndex.prepare(d); made.add { if (g == gen) parts[n] = Mesh(d) } } } }
    /** (GL thread) all of it given back once the shift ends */
    fun release() { if (!asked) return; gen++; made.clear(); parts.values.forEach { it.release() }; parts.clear(); rotor = null; rotorM?.release(); rotorM = null; asked = false; h = null }
    fun lost() { gen++; made.clear(); parts.clear(); rotor = null; rotorM = null; asked = false }
    /** [soon]: a chase is on, it may be wanted: read before it is */
    fun update(dt: Float, soon: Boolean, camX: Float, camY: Float, camZ: Float) {
        if (soon || who() != null) load(); made.poll()?.invoke(); time += dt
        h = who(); h?.let { it.frame(me); dist = sqrt((it.x - camX) * (it.x - camX) + (it.y - camY) * (it.y - camY) + (it.z - camZ) * (it.z - camZ)) }
    }
    private fun place(x: Float, y: Float, z: Float, xx: Float, xy: Float, xz: Float, yx: Float, yy: Float, yz: Float, zx: Float, zy: Float, zz: Float): FloatArray {
        loc[0] = xx; loc[1] = xy; loc[2] = xz; loc[3] = 0f; loc[4] = yx; loc[5] = yy; loc[6] = yz; loc[7] = 0f; loc[8] = zx; loc[9] = zy; loc[10] = zz; loc[11] = 0f; loc[12] = x; loc[13] = y; loc[14] = z; loc[15] = 1f; return Mat4.mul(me, loc)
    }
    /** the disc's own frame on the mast: tilted against the body, then turned by [a] */
    private fun disc(h: Heli, a: Float): FloatArray {
        val tf = 0.087f + h.flapF; val tr = h.flapR; var zx = sin(tf); var zy = -sin(tr); var zz = sqrt(max(0.1f, 1f - zx * zx - zy * zy))
        val c = cos(a); val s = sin(a); val k = c * zx + s * zy; var xx = c - k * zx; var xy = s - k * zy; var xz = -k * zz; val n = sqrt(xx * xx + xy * xy + xz * xz); xx /= n; xy /= n; xz /= n
        return place(HEAD[0], HEAD[1], HEAD[2], xx, xy, xz, zy * xz - zz * xy, zz * xx - zx * xz, zx * xy - zy * xx, zx, zy, zz)
    }
    /** the solid parts, with the generic program */
    fun draw(p: Program, reflection: Boolean, simple: Boolean) {
        val h = h ?: return; if (dist > 2600f) return
        val far = reflection || dist > (if (simple) 60f else 170f); val lod = if (reflection || dist > 330f) "heli_2" else if (far) "heli_1" else "heli_0"; val body = parts[lod] ?: parts["heli_2"] ?: return
        glUniform4f(p.loc("uTilt"), 0f, 0f, 0f, 0f); p.f("uPaintOn", 0f); glUniform1f(p.loc("uDither"), 0f)
        p.mat4("uModel", me); body.draw(); if (lod == "heli_0") parts["heli_in"]?.draw()
        if (dist < 500f) {
            p.mat4("uModel", disc(h, h.spin)); (if (far) parts["heli_head_1"] else parts["heli_head_0"] ?: parts["heli_head_1"])?.draw()
            if (!reflection) {
                val c = cos(h.lampYaw); val s = sin(h.lampYaw); p.mat4("uModel", place(SPOT[0], SPOT[1], SPOT[2], c, s, 0f, -s, c, 0f, 0f, 0f, 1f)); parts["heli_yoke"]?.draw()
                val q = cos(h.lampPitch); val w = sin(h.lampPitch); p.mat4("uModel", place(SPOT[0], SPOT[1], SPOT[2], c * q, s * q, -w, -s, c, 0f, c * w, s * w, q)); parts["heli_spot"]?.draw(); if (h.lit) parts["heli_spoton"]?.draw()
            }
        }
    }
    fun glass(p: Program) { if (h == null || dist > 170f || !parts.containsKey("heli_0")) return; p.mat4("uModel", me); p.f("uDark", 0.55f); parts["heli_glass"]?.draw() }

    /** the turning blades: each smeared over the arc it covers while the eye (or a camera's shutter) is open */
    fun rotors(vp: FloatArray, sky: FloatArray, sun: FloatArray, lamp: Float, fog: FloatArray, fogDens: Float) {
        val h = h ?: return; if (bad || !on || dist > 1500f) return
        if (rotor == null) try { rotor = Program(VS, FS, "rotor"); rotorM = Mesh(ring(72, 6), 3, intArrayOf(3)) } catch (e: Throwable) { android.util.Log.e("Venice", "rotor", e); bad = true; return }
        val p = rotor ?: return; glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false); glDisable(GL_CULL_FACE); p.use(); p.mat4("uVP", vp)
        val f = exp(-dist * fogDens * 0.7f); p.vec3("uSkyC", sky[0], sky[1], sky[2]); p.vec3("uSunC", sun[0], sun[1], sun[2]); p.vec4("uFogC", fog[0], fog[1], fog[2], 1f - f); p.f("uLamp", lamp)
        p.mat4("uModel", disc(h, 0f)); p.vec4("uR", 0.55f, RADIUS, h.cone, 0.39f); p.vec4("uS", h.spin, Heli.OMEGA * h.rpm * SHUTTER, 5f, 0.05f); rotorM?.draw()
        if (dist < 420f) { p.mat4("uModel", place(TAIL[0], TAIL[1], TAIL[2], 1f, 0f, 0f, 0f, 0f, 1f, 0f, -1f, 0f)); p.vec4("uR", 0.22f, 1.36f, 0f, 0.2f); p.vec4("uS", h.spinTail, Heli.OMEGA * 4.86f * h.rpm * SHUTTER, 4f, 0.14f); rotorM?.draw() }
        glDepthMask(true); glDisable(GL_BLEND)
    }
    /** its lights: red left, green right, white at the tail, the red ones that beat and the white flash; the lamp's own glare seen from below */
    fun lights(n: NavLights, k: Float, camX: Float, camY: Float, camZ: Float) {
        val h = h ?: return; if (!on || dist > 2400f) return; val far = 1f + min(2.2f, dist / 260f); val a = 0.35f + 0.65f * k
        fun at(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, s: Float) { n.light(me[0] * x + me[4] * y + me[8] * z + me[12], me[1] * x + me[5] * y + me[9] * z + me[13], me[2] * x + me[6] * y + me[10] * z + me[14], r * a, g * a, b * a, s * far) }
        at(-7.20f, 2.16f, 2.14f, 1f, 0.07f, 0.04f, 0.13f); at(-7.20f, -2.16f, 2.14f, 0.05f, 0.95f, 0.45f, 0.13f); at(-9.05f, 0f, 3.52f, 0.95f, 0.9f, 0.78f, 0.11f)
        val t = time % 1.35f; if (t < 0.09f) at(-8.35f, 0f, 3.76f, 1.6f, 0.12f, 0.06f, 0.30f); if (t in 0.62f..0.71f) at(-0.4f, 0f, 0.38f, 1.6f, 0.12f, 0.06f, 0.30f); if (t in 0.30f..0.335f || t in 0.44f..0.475f) at(-8.35f, 0f, 3.85f, 2.2f, 2.3f, 2.5f, 0.34f)
        if (h.lit) {
            val dx = camX - h.lampAt[0]; val dy = camY - h.lampAt[1]; val dz = camZ - h.lampAt[2]; val d = max(1f, sqrt(dx * dx + dy * dy + dz * dz)); val c = (dx * h.lampDir[0] + dy * h.lampDir[1] + dz * h.lampDir[2]) / d
            val g = ((c - 0.55f) / 0.45f).coerceIn(0f, 1f); val e = 0.30f + g * g * g * 2.6f; n.light(h.lampAt[0] + h.lampDir[0] * 0.3f, h.lampAt[1] + h.lampDir[1] * 0.3f, h.lampAt[2] + h.lampDir[2] * 0.3f, 1.25f * e, 1.22f * e, 1.15f * e, 0.30f + 0.9f * g * g)
        }
    }
    /** for the world's light: where from, which way, how wide and how strong (0: off) */
    fun lightAt(p: FloatArray, d: FloatArray, k: Float) {
        val h = h; if (h == null || !on || !h.lit) { p[3] = 0f; return }
        for (i in 0..2) { p[i] = h.lampAt[i]; d[i] = h.lampDir[i] }; d[3] = 0.978f; p[3] = 330f * k
    }
    /** where its shaft runs: from, to (the water) */
    fun shaft(a: FloatArray, b: FloatArray): Boolean { val h = h ?: return false; if (!on || !h.lit) return false; val t = if (h.lampDir[2] < -0.06f) min(320f, (h.lampAt[2] - 0.2f) / -h.lampDir[2]) else 320f; for (i in 0..2) { a[i] = h.lampAt[i] + h.lampDir[i] * 0.25f; b[i] = h.lampAt[i] + h.lampDir[i] * t }; return true }

    companion object {
        val HEAD = floatArrayOf(0f, 0f, 3.50f); val TAIL = floatArrayOf(-8.43f, -0.42f, 3.52f); val SPOT = floatArrayOf(3.72f, -0.26f, 0.30f)
        const val RADIUS = 6.9f; private const val SHUTTER = 0.011f
        private fun ring(n: Int, m: Int): FloatArray { val d = FloatArray(n * m * 18); var o = 0; fun v(i: Int, j: Int) { val a = i.toFloat() / n * 2f * PI.toFloat(); d[o++] = cos(a); d[o++] = sin(a); d[o++] = j.toFloat() / m }; for (i in 0 until n) for (j in 0 until m) { v(i, j); v(i, j + 1); v(i + 1, j + 1); v(i, j); v(i + 1, j + 1); v(i + 1, j) }; return d }
        internal const val VS = """#version 300 es
layout(location=0) in vec3 aP; uniform mat4 uVP; uniform mat4 uModel; uniform highp vec4 uR; out highp vec2 vP;
void main() { float r = mix(uR.x, uR.y, aP.z); vP = aP.xy * r; gl_Position = uVP * uModel * vec4(aP.xy * r, uR.z * r * r / uR.y, 1.0); }
"""
        internal const val FS = """#version 300 es
precision highp float;
in highp vec2 vP; uniform highp vec4 uR; uniform highp vec4 uS; uniform vec3 uSkyC; uniform vec3 uSunC; uniform vec4 uFogC; uniform float uLamp; out vec4 o;
void main() {
    float r = length(vP); if (r > uR.y) discard;
    float step_ = 6.2831853 / uS.z; float w = uR.w / r * 0.5;                              // half the angle a blade covers here
    float a = mod(atan(vP.y, vP.x) - uS.x + step_ * 0.5, step_) - step_ * 0.5;              // against the nearest blade, where it is now
    float cov = 0.0;
    for (int i = -2; i <= 2; i++) { float b = float(i) * step_ - a; cov += max(0.0, min(b + w, uS.y) - max(b - w, 0.0)) / uS.y; }   // it was behind: the smear trails
    cov = clamp(cov, 0.0, 1.0);
    float aa = max(fwidth(r), 1e-4); float edge = clamp((uR.y - r) / aa, 0.0, 1.0);
    float tip = smoothstep(uR.y * 0.955, uR.y * 0.965, r) * (1.0 - smoothstep(uR.y * 0.985, uR.y * 0.995, r));   // the yellow band near the end
    vec3 c = mix(vec3(0.045, 0.048, 0.052), vec3(0.75, 0.48, 0.05), tip) * (uSkyC + uSunC * 0.55 + uLamp * 0.10);
    c = mix(c, uFogC.rgb, uFogC.a); o = vec4(c, (cov * 0.94 + uS.w * 0.30) * edge * (1.0 - uFogC.a * 0.6));
}
"""
    }
}
