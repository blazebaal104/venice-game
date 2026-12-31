// The weapons' own light: steel that mirrors the sky, the water and the lamps round it, a coat with a grain, rubber that stays dull, and the finishes of
// the armoury laid on them (core/GunLook). The town's program took them for walls: grey, flat, all of one stuff. Used by render/ArmedScene for every gun,
// in the hand, in the rack, on the wall and in the armoury.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import android.opengl.GLUtils
import com.blazebaal.venice.core.*

class GunPaint(private val ctx: Context) {
    private var p: Program? = null; private var bad = false; private val tex = HashMap<String, Int>(); private val sought = HashSet<String>(); private val made = java.util.concurrent.ConcurrentLinkedQueue<Pair<String, android.graphics.Bitmap>>()
    private val vp = FloatArray(16); private val sun = FloatArray(3); private val sunC = FloatArray(3); private val sky = FloatArray(3); private val ground = FloatArray(3); private val cam = FloatArray(3); private var studio = 0f; private var set = false; private var fog = floatArrayOf(0f, 0f, 0f, 0f)
    /** the light of this picture; [studio] 1: the lamps of the armoury's page, big and soft */
    fun light(vp: FloatArray, sun: FloatArray, sunC: FloatArray, sky: FloatArray, ground: FloatArray, x: Float, y: Float, z: Float, studio: Float = 0f, fogCol: FloatArray? = null, dens: Float = 0f) { vp.copyInto(this.vp); sun.copyInto(this.sun, 0, 0, 3); sunC.copyInto(this.sunC, 0, 0, 3); sky.copyInto(this.sky, 0, 0, 3); ground.copyInto(this.ground, 0, 0, 3); cam[0] = x; cam[1] = y; cam[2] = z; this.studio = studio; if (fogCol != null) fogCol.copyInto(fog, 0, 0, 3); fog[3] = dens; set = true }
    fun lost() { p = null; tex.clear(); sought.clear(); made.clear(); set = false }
    fun release() { p?.let { glDeleteProgram(it.id) }; for (t in tex.values) glDeleteTextures(1, intArrayOf(t), 0); lost() }
    /** its program in use, null: it can't be had, draw as before. [shade] how much of the sun gets there */
    fun begin(arm: Arm, skin: String, shade: Float): Program? {
        if (bad || !set || plain) return null; val q = p ?: try { Program(VS, FS, "guns").also { p = it } } catch (e: Throwable) { android.util.Log.e("Venice", "gun paint", e); bad = true; return null }
        while (true) { val (n, b) = made.poll() ?: break; val t = IntArray(1); glGenTextures(1, t, 0); glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, t[0]); GLUtils.texImage2D(GL_TEXTURE_2D, 0, b, 0); glGenerateMipmap(GL_TEXTURE_2D); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT); tex[n] = t[0]; b.recycle(); glActiveTexture(GL_TEXTURE0) }
        val s = GunLook.skin(skin); val t = if (s.file.isEmpty()) 0 else tex[s.file] ?: run { if (sought.add(s.file)) worker.execute { try { ctx.assets.open("jobs/gun/${s.file}").use { android.graphics.BitmapFactory.decodeStream(it) }?.let { b -> made.add(s.file to if (b.config == android.graphics.Bitmap.Config.ARGB_8888) b else b.copy(android.graphics.Bitmap.Config.ARGB_8888, false)) } } catch (e: Throwable) { android.util.Log.e("Venice", "gun finish ${s.id}", e) } }; 0 }
        q.use(); q.mat4("uVP", vp); q.vec3("uSun", sun[0], sun[1], sun[2]); q.vec3("uSunC", sunC[0] * shade, sunC[1] * shade, sunC[2] * shade); val a = 0.45f + 0.55f * shade; q.vec3("uSky", sky[0] * a, sky[1] * a, sky[2] * a); q.vec3("uGround", ground[0], ground[1], ground[2]); q.vec3("uCam", cam[0], cam[1], cam[2]); q.f("uStudio", studio); glUniform4f(q.loc("uFog"), fog[0], fog[1], fog[2], fog[3])
        glUniform3f(q.loc("uSkin"), if (t != 0) 1f else 0f, 1f / GunLook.SIZE, GunLook.offset(arm)); q.i("uTex", 6); if (t != 0) { glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, t); glActiveTexture(GL_TEXTURE0) }; return q
    }
    fun end() { }
    companion object {
        /** the self-test's, to compare: the town's own light on them, as it was */ @Volatile var plain = false
        private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "gun-paint").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
        const val VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aN; layout(location=3) in vec4 aA; uniform mat4 uVP; uniform mat4 uModel; uniform float uPart;
out highp vec3 vL; out highp vec3 vW; out highp vec3 vN; flat out mediump vec4 vA; flat out mediump vec3 vF;
void main() { vec4 w = uModel * vec4(aP, 1.0); vL = aP; vW = w.xyz; vN = mat3(uModel) * aN; vA = aA; vF = vec3(uPart, 0.0, 0.0); gl_Position = uVP * w; }
"""
        // A corner's 4 numbers: -(1 + how smooth), then its colour. Smooth and dark is blued steel, smooth and light bare steel, dull is polymer and rubber.
        const val FS = """#version 300 es
precision highp float; precision highp int;
in highp vec3 vL; in highp vec3 vW; in highp vec3 vN; flat in mediump vec4 vA; flat in mediump vec3 vF; out vec4 o;
uniform vec3 uSun; uniform vec3 uSunC; uniform vec3 uSky; uniform vec3 uGround; uniform vec3 uCam; uniform float uStudio; uniform vec3 uSkin; uniform vec4 uFog; uniform mediump sampler2D uTex;
float h3(vec3 p) { p = fract(p * vec3(0.1031, 0.1030, 0.0973)); p += dot(p, p.yxz + 33.33); return fract((p.x + p.y) * p.z); }
float n3(vec3 p) { vec3 i = floor(p); vec3 f = fract(p); f = f * f * (3.0 - 2.0 * f); return mix(mix(mix(h3(i), h3(i + vec3(1,0,0)), f.x), mix(h3(i + vec3(0,1,0)), h3(i + vec3(1,1,0)), f.x), f.y), mix(mix(h3(i + vec3(0,0,1)), h3(i + vec3(1,0,1)), f.x), mix(h3(i + vec3(0,1,1)), h3(i + vec3(1,1,1)), f.x), f.y), f.z); }
// what is round it, as far as metal of that roughness can tell
vec3 around(vec3 r, float rough) {
    float w = 0.06 + 0.55 * rough; vec3 c = mix(uGround * 0.9, uSky * 1.15, smoothstep(-w, w + 0.12, r.z)); c += uSky * 0.55 * smoothstep(0.35 + w, -0.05, abs(r.z - 0.10));       // the pale band over the horizon
    if (uStudio > 0.5) { // two long lamps, one before it and over it, one behind
        vec2 a = vec2(r.x * 0.55, r.z - 0.62); float box = smoothstep(0.55 + w, 0.55 - w * 0.6, abs(a.x) * 1.6) * smoothstep(0.17 + w * 0.7, 0.17 - w * 0.5, abs(a.y)) * step(r.y, 0.55); float back = smoothstep(0.14 + w * 0.6, 0.0, abs(r.z - 0.38)) * smoothstep(0.1, 0.8, r.y);
        float low = smoothstep(0.16 + w * 0.5, 0.0, abs(r.z + 0.42)) * smoothstep(-0.2, -0.8, r.y); c = c * 0.55 + (vec3(1.0, 0.97, 0.92) * box * 6.5 + vec3(0.62, 0.78, 1.0) * back * 4.2 + vec3(0.8, 0.86, 1.0) * low * 0.9) / (1.0 + 2.2 * rough); }
    return c; }
void main() {
    vec3 V = normalize(uCam - vW); vec3 N = normalize(vN); if (dot(N, V) < 0.0 && dot(N, V) > -0.02) N = -N; float dist = length(uCam - vW);
    float smooth_ = clamp(-vA.x - 1.0, 0.0, 1.0); vec3 base = vA.yzw; float metal = smoothstep(0.45, 0.62, smooth_); float near = clamp(1.6 - dist * 1.1, 0.0, 1.0);
    bool paint = uSkin.x > 0.5 && vF.x < 0.5 && vA.y >= 0.031 && vA.y <= 0.15 && vA.x > -1.85; float rough = mix(0.86, 0.24, smooth_);
    // the grain: a stipple in the polymer, the marks of the tool along the steel, wear where hands go
    vec3 fl = fwidth(vL); near *= smoothstep(0.0011, 0.00045, max(fl.x, max(fl.y, fl.z)));       // (finer than a point of the screen it would only glitter)
    vec3 nx = dFdx(N); vec3 ny = dFdy(N); float turn = min(0.35, 0.6 * (dot(nx, nx) + dot(ny, ny)));
    float g = 0.0; if (near > 0.0) { g = n3(metal > 0.5 ? vL * vec3(260.0, 1500.0, 1500.0) : vL * 1150.0) - 0.5;
        vec3 dx = dFdx(vW); vec3 dy = dFdy(vW); vec3 r1 = cross(dy, N); vec3 r2 = cross(N, dx); float det = dot(dx, r1); vec3 q = sign(det) * (dFdx(g) * r1 + dFdy(g) * r2); N = normalize(abs(det) * N - q * near * (metal > 0.5 ? 0.000055 : 0.00015) * (paint ? 0.4 : 1.0)); }
    float big = n3(vL * 60.0);
    vec3 diff; vec3 f0;
    if (paint) { vec2 uv = vec2((vL.x + 0.35 * vL.y) * uSkin.y, (-vL.z + 0.35 * vL.y + uSkin.z) * uSkin.y); vec3 t = texture(uTex, uv).rgb; t = t * t * (0.72 + 0.28 * t); diff = t * (0.92 + 0.16 * big); f0 = vec3(0.045); rough = mix(0.58, 0.44, smooth_) + 0.10 * (big - 0.5); metal = 0.0; }
    else { diff = base * (1.0 - 0.75 * metal) * (0.86 + 0.28 * big) * (1.0 + 0.35 * g * near); f0 = mix(vec3(0.034), base * 2.2 + 0.055, metal); rough = clamp(rough + 0.16 * (big - 0.5) * (0.4 + metal), 0.10, 0.95); }
    // small edges turn faster than the screen can show: their shine is spread instead of flickering
    rough = clamp(sqrt(rough * rough + turn), 0.0, 1.0);
    float nv = clamp(dot(N, V), 0.02, 1.0); vec3 R = reflect(-V, N); float ao = 0.72 + 0.28 * smoothstep(-0.9, 0.35, N.z);
    vec3 F = f0 + (max(vec3(1.0 - rough), f0) - f0) * pow(1.0 - nv, 5.0);
    vec3 amb = mix(uGround, uSky, 0.5 + 0.5 * N.z) * ao; if (uStudio > 0.5) amb = amb * 0.55 + vec3(0.9, 0.93, 1.0) * 0.38 * clamp(0.35 - N.y * 0.65, 0.0, 1.0);
    vec3 c = diff * amb * (1.0 - F) + around(R, rough) * F * ao * (1.0 - 0.62 * rough * (1.0 - metal));
    vec3 L = normalize(uSun); float nl = clamp(dot(N, L), 0.0, 1.0); if (nl > 0.0) { vec3 H = normalize(L + V); float nh = clamp(dot(N, H), 0.0, 1.0); float a = rough * rough; float a2 = a * a; float d = nh * nh * (a2 - 1.0) + 1.0; float D = a2 / (3.1416 * d * d); float k = a * 0.5 + 0.02; float G = 1.0 / ((nl * (1.0 - k) + k) * (nv * (1.0 - k) + k)); vec3 Fs = f0 + (1.0 - f0) * pow(1.0 - clamp(dot(H, V), 0.0, 1.0), 5.0); c += uSunC * nl * (diff * (1.0 - Fs) / 3.1416 * 2.6 + min(D * G * 0.25, 12.0) * Fs); }
    if (uFog.w > 0.0) c = mix(uFog.rgb, c, exp(-dist * uFog.w)); o = vec4(max(c, 0.0), 1.0);
}
"""
    }
}
