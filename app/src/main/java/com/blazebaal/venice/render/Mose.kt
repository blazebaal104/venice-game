// Mosè in the picture: the cat of core/CatLife with a coat of real strands (a few thin shells over the skin while you are close), and the player's own arm when
// he is stroked. The model: "Cat" by Vr-cvantorium (CC BY 4.0), made smaller, given lids and ears that move (tools/blender/cat_*.py).
package com.blazebaal.venice.render

import android.content.Context
import android.graphics.BitmapFactory
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class Mose(private val ctx: Context) {
    companion object { /** which way he lies on his lid (radians, 0: looking along -y) */ const val TURN = -1.15f }
    /** a small phone: no shells */ var simple = false
    var life: CatLife? = null; private set; private var data: CatData? = null
    private var vao = 0; private val bufs = IntArray(2); private var tex = 0; private var prog: Program? = null; private val m = FloatArray(16)
    private fun load(): CatLife = life ?: CatLife(ctx.assets.open("jobs/station/mose.bin").use { CatData(it) }.also { data = it }).also { life = it }

    // ---- the hand: the player's own body, seen without its head
    private var me: Actor? = null; private val act = Act(); private val grip = Grip(FloatArray(3), floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, 0f, 1f), 0.012f, Grip.Kind.FLAT, slips = false); private val spot = FloatArray(6); private val one = FloatArray(16).also { for (i in 0..3) it[i * 5] = 1f }; private var handK = 0f
    /** where the cat is */ private fun place(p: StationPlan): StationPlan.Spot? = p.spot("cat")?.also { val c = cos(TURN); val s = sin(TURN); m.fill(0f); m[0] = c; m[1] = s; m[4] = -s; m[5] = c; m[10] = 1f; m[15] = 1f; m[12] = it.x; m[13] = it.y; m[14] = it.z - 0.100f }
    /** [look]: the player's own look; [x] [y] [yaw] [eye]: where they stand */
    fun update(p: StationPlan, dt: Float, look: String, x: Float, y: Float, yaw: Float, eye: Float, floor: Float) {
        val s = place(p) ?: return; val l = load(); val c = cos(TURN); val n = sin(TURN); val dx = x - s.x; val dy = y - s.y; l.update(dt, dx * c + dy * n, -dx * n + dy * c, eye - m[14], hypot(dx, dy) < 2.6f)
        if (!l.stroking) { handK = 0f; if (me != null && !l.stroking) { me?.release(); me = null }; return }
        if (look.isEmpty()) return; val a = me ?: Actor(ctx).also { it.want(look); me = it }
        l.back(0.04f + 0.62f * l.strokeAt, spot); val up = l.lifted(); val hx = m[12] + c * spot[0] - n * spot[1]; val hy = m[13] + n * spot[0] + c * spot[1]; val hz = m[14] + spot[2] + 0.012f + 0.10f * up
        val f = floatArrayOf(cos(yaw), sin(yaw)); val rest = 1f - min(1f, (l.strokeT - 0.35f).coerceAtLeast(0f) / 0.7f) * min(1f, max(0f, CatLife.STROKE - l.strokeT) / 0.6f); handK += (1f - rest - handK) * (1f - exp(-dt * 8f))
        act.body = Act.Body.STAND; act.x = x - f[0] * 0.40f; act.y = y - f[1] * 0.40f; act.z = floor; act.yaw = yaw; act.bend = 0.13f * handK; act.lean = 0.10f * handK; act.lookPitch = -0.6f; act.twist = 0.16f * handK; act.reach = 0.25f
        // it comes from beside the hip up over him and goes back there
        val sx = x + f[0] * 0.35f + f[1] * 0.24f; val sy = y + f[1] * 0.35f - f[0] * 0.24f; val sz = floor + 0.85f; grip.p[0] = sx + (hx - sx) * handK; grip.p[1] = sy + (hy - sy) * handK; grip.p[2] = sz + (hz - sz) * handK + 0.10f * sin(PI.toFloat() * handK)
        grip.axis[0] = -f[1]; grip.axis[1] = f[0]; grip.axis[2] = 0.06f; val q = 1f / sqrt(1.0036f); for (i in 0..2) grip.axis[i] *= q; grip.back[0] = 0f; grip.back[1] = 0f; grip.back[2] = 1f; act.right = grip; act.left = null; a.update(one, act, dt)
    }
    private val VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aN; layout(location=2) in vec2 aUv; layout(location=3) in vec4 aB; layout(location=4) in vec4 aW;
uniform mat4 uVP; uniform mat4 uM; uniform vec4 uB[120]; uniform float uShells; out vec3 vN; out vec2 vUv; out vec3 vW; out float vS;
void main() {
    vec4 r0 = vec4(0.0), r1 = vec4(0.0), r2 = vec4(0.0); for (int i = 0; i < 4; i++) { int j = int(aB[i] + 0.5) * 3; r0 += uB[j] * aW[i]; r1 += uB[j + 1] * aW[i]; r2 += uB[j + 2] * aW[i]; }
    vec4 q = vec4(aP, 1.0); vec3 p = vec3(dot(r0, q), dot(r1, q), dot(r2, q)); vec3 n = normalize(vec3(dot(r0.xyz, aN), dot(r1.xyz, aN), dot(r2.xyz, aN)));
    // what he lies on flattens him a little
    float s = uShells > 1.5 ? float(gl_InstanceID) / (uShells - 1.0) : 0.0; bool coat = aUv.x < 0.8; if (coat) { vec3 t = normalize(vec3(0.0, 0.7, -0.45) - n * dot(vec3(0.0, 0.7, -0.45), n) + 1e-4); p += (n * 0.0062 + t * 0.0040 * s) * s; }
    p.z = max(p.z, 0.0008 + 0.0012 * clamp((p.z + 0.02) * 40.0, 0.0, 1.0)); vec4 w = uM * vec4(p, 1.0); vW = w.xyz; vN = mat3(uM) * n; vUv = aUv; vS = coat ? s : 0.0; gl_Position = uVP * w; if (!coat && gl_InstanceID > 0) gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
}"""
    private val FS = """#version 300 es
precision highp float; in vec3 vN; in vec2 vUv; in vec3 vW; in float vS; uniform sampler2D uTex; uniform vec3 uCam; uniform vec3 uSunDir; uniform vec3 uSun; uniform vec3 uAmb; uniform float uK; out vec4 o;
float h(vec2 p) { p = fract(p * vec2(0.1031, 0.1030)); p += dot(p, p.yx + 33.33); return fract((p.x + p.y) * p.x * 19.0); }
void main() {
    vec3 n = normalize(vN); vec3 v = normalize(uCam - vW); bool eye = vUv.x > 0.8; float a = 1.0;
    // strands: each a little cell of the coat, thinner towards its tip
    if (!eye) { vec2 c = vUv * vec2(1280.0, 1024.0) * 0.62; float l = h(floor(c)); vec2 d = fract(c) - 0.5; if (vS > 0.01 && (l < vS * 0.92 || length(d) > 0.62 * (1.15 - vS))) discard; }
    vec3 b = pow(texture(uTex, vUv).rgb, vec3(2.2)); if (!eye) b *= 1.25 * mix(0.72, 1.12, vS);
    float nl = dot(n, uSunDir); vec3 L = uAmb * (0.72 + 0.28 * n.z) + uSun * max(0.0, (nl + 0.30) / 1.30) * 1.2; vec3 col = b * L;
    if (eye) { vec3 r = reflect(-v, n); col = b * L * 1.6 + (uSun + uAmb) * pow(max(0.0, dot(r, uSunDir)), 60.0) * 0.9 + (uAmb + uSun * 0.3) * 0.10 * pow(1.0 - max(0.0, dot(n, v)), 3.0); }
    else { float f = pow(1.0 - max(0.0, dot(n, v)), 2.5); col += (uAmb + uSun * max(0.0, nl * 0.5 + 0.5)) * mix(b, vec3(0.30, 0.26, 0.20), 0.5) * f * 0.55 * (0.4 + vS); }
    o = vec4(col * uK, 1.0);
}"""
    private fun gl() {
        val d = data!!; val a = IntArray(1); glGenVertexArrays(1, a, 0); vao = a[0]; glGenBuffers(2, bufs, 0); glBindVertexArray(vao); glBindBuffer(GL_ARRAY_BUFFER, bufs[0]); val b = ByteBuffer.allocateDirect(d.corners.size * 4).order(ByteOrder.nativeOrder()); b.asFloatBuffer().put(d.corners); glBufferData(GL_ARRAY_BUFFER, d.corners.size * 4, b, GL_STATIC_DRAW)
        var o = 0; for ((i, n) in intArrayOf(3, 3, 2, 4, 4).withIndex()) { glEnableVertexAttribArray(i); glVertexAttribPointer(i, n, GL_FLOAT, false, 64, o); o += n * 4 }; glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, bufs[1]); val e = ByteBuffer.allocateDirect(d.index.size * 2).order(ByteOrder.nativeOrder()); e.asShortBuffer().put(d.index); glBufferData(GL_ELEMENT_ARRAY_BUFFER, d.index.size * 2, e, GL_STATIC_DRAW); glBindVertexArray(0)
        val p = ctx.assets.open("jobs/station/mose.jpg").use { BitmapFactory.decodeStream(it) }; val w = p.width; val h = p.height; val px = IntArray(w * h); p.getPixels(px, 0, w, 0, 0, w, h); p.recycle(); val c = ByteBuffer.allocateDirect(w * h * 3); for (q in px) { c.put((q shr 16).toByte()); c.put((q shr 8).toByte()); c.put(q.toByte()) }; c.flip()
        glGenTextures(1, a, 0); tex = a[0]; glBindTexture(GL_TEXTURE_2D, tex); glPixelStorei(GL_UNPACK_ALIGNMENT, 1); glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB8, w, h, 0, GL_RGB, GL_UNSIGNED_BYTE, c); glPixelStorei(GL_UNPACK_ALIGNMENT, 4); glGenerateMipmap(GL_TEXTURE_2D); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR); for (q in intArrayOf(GL_TEXTURE_WRAP_S, GL_TEXTURE_WRAP_T)) glTexParameteri(GL_TEXTURE_2D, q, GL_CLAMP_TO_EDGE)
        prog = Program(VS, FS, "mose")
    }
    /** where he is, for the light there: null when this house has no cat */ fun at(p: StationPlan): FloatArray? = place(p)?.let { floatArrayOf(it.x, it.y, m[14] + 0.15f) }
    fun draw(vp: FloatArray, eye: FloatArray, sunDir: FloatArray, sun: FloatArray, amb: FloatArray, k: Float, mirror: Boolean) {
        val l = life ?: return; if (vao == 0) gl(); val d = sqrt((eye[0] - m[12]).pow(2) + (eye[1] - m[13]).pow(2) + (eye[2] - m[14]).pow(2)); if (mirror && d > 5f) return; val sh = if (mirror || simple) 1 else if (d < 1.6f) 9 else if (d < 3f) 6 else if (d < 5f) 3 else 1
        val q = prog!!; q.use(); q.mat4("uVP", vp); q.mat4("uM", m); glUniform4fv(q.loc("uB[0]"), 120, l.skin, 0); q.f("uShells", sh.toFloat()); q.vec3("uCam", eye[0], eye[1], eye[2]); q.vec3("uSunDir", sunDir); q.vec3("uSun", sun[0], sun[1], sun[2]); q.vec3("uAmb", amb[0], amb[1], amb[2]); q.f("uK", k); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, tex); q.i("uTex", 0)
        glBindVertexArray(vao); glDrawElementsInstanced(GL_TRIANGLES, data!!.index.size, GL_UNSIGNED_SHORT, 0, sh); glBindVertexArray(0)
        if (!mirror && l.stroking) me?.let { if (it.ready) it.draw(vp, true, sunDir, sun, amb, eye, k) }
    }
    fun release() { if (vao != 0) { glDeleteVertexArrays(1, intArrayOf(vao), 0); glDeleteBuffers(2, bufs, 0); glDeleteTextures(1, intArrayOf(tex), 0) }; vao = 0; tex = 0; prog = null; me?.release(); me = null }
    fun lost() { vao = 0; tex = 0; prog = null; me?.dropContext(); me = null }
}
