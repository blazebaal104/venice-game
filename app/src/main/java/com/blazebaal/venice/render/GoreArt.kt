// What a round does to somebody: drops thrown the way it went and a short mist, and under whoever stays down a dark patch that spreads on the boards. Blended like paint, not
// like light (render/ArmedScene's sparks add up, dark red would not show). GL thread.
package com.blazebaal.venice.render

import android.opengl.GLES30.*
import com.blazebaal.venice.core.hypot
import kotlin.math.*

class GoreArt {
    private class Drop(val p: FloatArray, val v: FloatArray, val life: Float, val w: Float, val mist: Boolean, val tone: Float) { var t = 0f }
    private val drops = ArrayList<Drop>(); private val r = java.util.Random(); private var prog: Program? = null; private var mesh: DynMesh? = null; private var bad = false; private val d = FloatArray(MOST * 54)
    /** the patches of this frame: a place (3) and two half axes (3 each), how far it has spread 0..1 */ val pools = ArrayList<FloatArray>()
    val busy get() = drops.isNotEmpty() || pools.isNotEmpty()
    private fun rr(a: Float, b: Float) = a + (b - a) * r.nextFloat()
    /** a round went into somebody at (x, y, z), flying along [f]; [v]: how fast he goes himself; [k] 1 an arm .. 2 the head */
    fun hit(x: Float, y: Float, z: Float, f: FloatArray, v: FloatArray, k: Float) {
        val n = (13 * k).toInt(); repeat(n) { val back = r.nextFloat() < 0.28f; val s = if (back) -rr(0.5f, 1.8f) else rr(1.0f, 4.6f); val wide = if (back) 0.9f else 0.34f
            drops.add(Drop(floatArrayOf(x, y, z), FloatArray(3) { (f[it] + rr(-wide, wide)) * s + v[it] + (if (it == 2) rr(0.2f, 1.3f) else 0f) }, rr(0.5f, 1.0f), rr(0.0045f, 0.013f), false, rr(0.6f, 1f))) }
        repeat(3) { drops.add(Drop(FloatArray(3) { q -> (if (q == 0) x else if (q == 1) y else z) + rr(-0.03f, 0.03f) }, FloatArray(3) { f[it] * rr(0.4f, 1.3f) + v[it] }, rr(0.22f, 0.40f), rr(0.05f, 0.09f) * sqrt(k), true, rr(0.7f, 1f))) }
        while (drops.size > MOST - 12) drops.removeAt(0)
    }
    fun update(dt: Float) { var i = 0; while (i < drops.size) { val q = drops[i]; q.t += dt; if (q.t > q.life || q.p[2] < 0.01f) { drops.removeAt(i); continue }; q.v[2] -= (if (q.mist) 1.2f else 9.8f) * dt; for (k in 0..2) q.p[k] += q.v[k] * dt; i++ } }
    fun lost() { prog = null; mesh = null; drops.clear() }
    fun release() { drops.clear(); pools.clear() }
    /** [light]: how bright the scene is here, r g b */
    fun draw(vp: FloatArray, cx: Float, cy: Float, cz: Float, light: FloatArray) {
        if (bad || !busy) return; if (prog == null) try { prog = Program(VS, FS, "blood"); mesh = DynMesh(9, intArrayOf(3, 3, 2, 1), d.size) } catch (e: Throwable) { android.util.Log.e("Venice", "blood", e); bad = true; return }
        var o = 0; val a = FloatArray(3); val b = FloatArray(3)
        fun quad(p: FloatArray, tone: Float, alpha: Float, kind: Float) { if (o + 54 > d.size) return; fun v(u: Float, w: Float) { for (i in 0..2) d[o++] = p[i] + a[i] * u + b[i] * w; d[o++] = 0.23f * tone * light[0]; d[o++] = 0.012f * tone * light[1]; d[o++] = 0.010f * tone * light[2]; d[o++] = u; d[o++] = w; d[o++] = kind + alpha.coerceIn(0f, 0.99f) }; v(-1f, -1f); v(1f, -1f); v(1f, 1f); v(-1f, -1f); v(1f, 1f); v(-1f, 1f) }
        for (q in pools) { for (i in 0..2) { a[i] = q[3 + i]; b[i] = q[6 + i] }; quad(floatArrayOf(q[0], q[1], q[2]), 0.55f, 0.85f * q[9].coerceIn(0f, 1f), 2f) }
        for (q in drops) { val nx = cx - q.p[0]; val ny = cy - q.p[1]; val nz = cz - q.p[2]; val l = max(0.05f, sqrt(nx * nx + ny * ny + nz * nz)); val h = max(1e-3f, hypot(nx, ny)); val k = 1f - q.t / q.life
            if (q.mist) { val s = q.w * (1f + 2.2f * (1f - k)); a[0] = -ny / h * s; a[1] = nx / h * s; a[2] = 0f; b[0] = -nz / l * nx / h * s; b[1] = -nz / l * ny / h * s; b[2] = h / l * s; quad(q.p, q.tone, 0.45f * k, 1f) }
            else { val sp = max(0.05f, sqrt(q.v[0] * q.v[0] + q.v[1] * q.v[1] + q.v[2] * q.v[2])); val len = q.w + min(0.05f, sp * 0.008f); for (i in 0..2) a[i] = q.v[i] / sp * len; val x = (ny * a[2] - nz * a[1]) / l; val y = (nz * a[0] - nx * a[2]) / l; val z = (nx * a[1] - ny * a[0]) / l; val c = max(1e-4f, sqrt(x * x + y * y + z * z)); val w = max(q.w, l * 0.0010f); b[0] = x / c * w; b[1] = y / c * w; b[2] = z / c * w; quad(q.p, q.tone, min(1f, k * 3f) * 0.95f, 0f) } }
        if (o == 0) return; val p = prog!!; val m = mesh!!; m.upload(d, o); glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false); glDisable(GL_CULL_FACE); glEnable(GL_POLYGON_OFFSET_FILL); glPolygonOffset(-1f, -4f); p.use(); p.mat4("uVP", vp); m.draw(GL_TRIANGLES); glDisable(GL_POLYGON_OFFSET_FILL); glDepthMask(true); glDisable(GL_BLEND)
    }
    private companion object { const val MOST = 170
        const val VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aC; layout(location=2) in vec2 aU; layout(location=3) in float aK;
uniform mat4 uVP; out vec3 vC; out vec2 vU; flat out float vK;
void main() { vC = aC; vU = aU; vK = aK; gl_Position = uVP * vec4(aP, 1.0); }"""
        const val FS = """#version 300 es
precision mediump float;
in vec3 vC; in vec2 vU; flat in float vK; out vec4 o;
void main() { float k = floor(vK); float a = fract(vK); float r = length(vU); float s;
  if (k < 0.5) s = smoothstep(1.0, 0.7, r);
  else if (k < 1.5) s = pow(max(0.0, 1.0 - r), 1.6);
  else { float t = atan(vU.y, vU.x); float e = 0.74 + 0.10 * sin(t * 3.0 + 0.7) + 0.07 * sin(t * 5.0 + 2.1) + 0.05 * sin(t * 9.0); s = smoothstep(e, e - 0.12, r); }
  if (a * s < 0.01) discard; o = vec4(vC, a * s); }"""
    }
}
