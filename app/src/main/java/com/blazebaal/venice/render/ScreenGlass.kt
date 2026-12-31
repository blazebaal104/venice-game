// The launch's windscreen after it has been shot at: holes and cracks over the panes that stand, the pieces of those that don't (in the frame,
// in the air, lying on the dashboard and the deck). What is where comes from core/Windscreen; here it is only lit.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.WindscreenLife
import kotlin.math.*

class ScreenGlass(private val ctx: Context) {
    private var p: Program? = null; private var bad = false; private var lines: DynMesh? = null; private var bits: DynMesh? = null; private var linesRoom = 0; private var bitsRoom = 0; private var linesAt = -1; private var bitsAt = -1; private var moved = false; private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "windscreen").also { t -> t.isDaemon = true; t.priority = Thread.MIN_PRIORITY + 1 } }
    private val a = WindscreenLife.Tris(); private val b = WindscreenLife.Tris(); @Volatile private var reading = false

    init { WindscreenLife.aside = { worker.execute(it) } }
    /** once a frame, before anything is drawn: the pieces go on falling */
    fun update(dt: Float) {
        WindscreenLife.tick(dt); if (!WindscreenLife.wantsGround || reading) return; reading = true
        worker.execute { try { WindscreenLife.ground(listOf("launch_0", "interior_0").mapNotNull { readMeshFloats(ctx, "boats/police/$it.mesh") }) } catch (e: Throwable) { android.util.Log.e("Venice", "windscreen's ground", e); try { WindscreenLife.ground(emptyList()) } catch (_: Throwable) { } } finally { reading = false } }
    }
    /** after the boat's glass. [me]: the launch's frame; [sun] (towards it), [sunCol]: the light that has a direction, [sky]: the one that hasn't; [high]: the picture's height in pixels */
    fun draw(vp: FloatArray, me: FloatArray, sun: FloatArray, sunCol: FloatArray, sky: FloatArray, camX: Float, camY: Float, camZ: Float, high: Int = 1080) {
        if (bad || !WindscreenLife.any || me[15] == 0f) return
        if (p == null) try { p = Program(VS, FS, "windscreen") } catch (e: Throwable) { android.util.Log.e("Venice", "windscreen", e); bad = true; return }
        if (linesAt != WindscreenLife.lines) { linesAt = WindscreenLife.lines; WindscreenLife.lines(a); if (a.n > linesRoom) { drop(lines); linesRoom = a.n * 3 / 2; lines = mesh(linesRoom) }; lines?.upload(a.a, a.n) }
        val go = WindscreenLife.falling; if (go || moved || bitsAt != WindscreenLife.pieces) { moved = go; bitsAt = WindscreenLife.pieces; WindscreenLife.pieces(b); if (b.n > bitsRoom) { drop(bits); bitsRoom = b.n * 5 / 4; bits = mesh(bitsRoom) }; bits?.upload(b.a, b.n) }
        val q = p!!; glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false); glDisable(GL_CULL_FACE); q.use(); q.mat4("uVP", vp); q.mat4("uM", me); q.vec3("uSun", sun[0], sun[1], sun[2]); q.vec3("uSunCol", sunCol[0], sunCol[1], sunCol[2]); q.vec3("uSky", sky[0], sky[1], sky[2]); q.vec3("uCam", camX, camY, camZ)
        q.f("uNow", WindscreenLife.now); q.f("uPx", 2f / (max(0.05f, sqrt(vp[1] * vp[1] + vp[5] * vp[5] + vp[9] * vp[9])) * max(200, high)))
        bits?.draw(GL_TRIANGLES); lines?.draw(GL_TRIANGLES)
        glDepthMask(true); glDisable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
    }
    private fun mesh(room: Int) = DynMesh(WindscreenLife.OUT, intArrayOf(3, 3, 3, 4), room)
    private fun drop(m: DynMesh?) { if (m == null) return; glDeleteVertexArrays(1, intArrayOf(m.vao), 0); glDeleteBuffers(1, intArrayOf(m.vbo), 0) }
    /** the context went: nothing of it is left to give back */
    fun lost() { p = null; bad = false; lines = null; bits = null; linesRoom = 0; bitsRoom = 0; linesAt = -1; bitsAt = -1 }
    fun release() { drop(lines); drop(bits); val k = p; lost(); p = k }

    companion object {
        // A crack is a wall right through the sheet: from the side one sees the wall, straight on hardly a line. So its ribbon is as wide as that
        // wall looks from here, never narrower than a pixel (but then fainter).
        const val VS = """#version 300 es
precision highp float;
layout(location=0) in vec3 aP; layout(location=1) in vec3 aN; layout(location=2) in vec3 aT; layout(location=3) in vec4 aA;
uniform mat4 uVP; uniform mat4 uM; uniform vec3 uCam; uniform float uPx;
out vec3 vW; out vec3 vN; out vec3 vT; out vec4 vA; out vec3 vB; out float vL; flat out vec2 vK;
void main() {
    vec4 w = uM * vec4(aP, 1.0); vN = mat3(uM) * aN; vT = mat3(uM) * aT; vA = aA; vL = dot(aP, aT); vK = vec2(floor(aA.w), fract(aA.w));
    vec3 V = uCam - w.xyz; float d = length(V); V /= max(d, 1e-4); float px = d * uPx; vB = vec3(0.0, px, 0.0);
    if (vK.x < 0.5) {
        vec3 C = normalize(cross(vN, vT)); float h = clamp(0.0017 * abs(dot(V, C)) / max(0.3, abs(dot(V, vN))), 0.00034, 0.0015) * aA.z; float wide = max(h, px * 0.5) + px * 0.6;
        w.xyz += C * (aA.x * wide); vB = vec3(h, px, aA.x * wide);
    }
    vW = w.xyz; gl_Position = uVP * w; gl_Position.z -= 0.00005 * gl_Position.w;
}
"""
        const val FS = """#version 300 es
precision highp float;
in vec3 vW; in vec3 vN; in vec3 vT; in vec4 vA; in vec3 vB; in float vL; flat in vec2 vK;
uniform vec3 uSun; uniform vec3 uSunCol; uniform vec3 uSky; uniform vec3 uCam; uniform float uNow; out vec4 o;
float h1(float x) { return fract(sin(x * 91.7 + 1.3) * 4375.5); }
float h2(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.55); }
float ns(vec2 p) { vec2 i = floor(p); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f); return mix(mix(h2(i), h2(i + vec2(1.0, 0.0)), f.x), mix(h2(i + vec2(0.0, 1.0)), h2(i + vec2(1.0)), f.x), f.y); }
// broken: straight from corner to corner round the hole
float jag(float t, float s, float n) { float k = t / 6.2831853 * n; float i = floor(k); return mix(h1(mod(i, n) + s), h1(mod(i + 1.0, n) + s), fract(k)); }
// what a smooth face shows of the sky
vec3 above(vec3 r) { return uSky * mix(0.35, 1.15, smoothstep(-0.25, 0.35, r.z)); }
void main() {
    vec3 N = normalize(vN); vec3 V = normalize(uCam - vW); vec3 H = normalize(uSun + V); float px = vB.y; vec3 c = vec3(0.0); float a = 0.0;
    if (vK.x < 0.5) {                        // a crack
        if (vA.y > uNow) discard;
        float at = abs(vB.z); float cov = (1.0 - smoothstep(vB.x - px * 0.5, vB.x + px * 0.5, at)) * min(1.0, vB.x * 2.6 / px);
        float r = vK.y; float q = h1(r * 37.0); vec3 T = normalize(vT); vec3 C = normalize(cross(N, T) + N * (r - 0.5) * 0.9 + T * (q - 0.5) * 0.5);
        float gl = pow(abs(dot(H, C)), 40.0); float thro = pow(max(0.0, dot(-V, uSun)), 6.0); float f = 0.25 + 0.75 * pow(1.0 - abs(dot(V, C)), 2.0);
        // the wall isn't even: it glints here and there along its way, and its two edges more than its middle
        float al = vL; float g1 = mix(ns(vec2(al * 95.0, r * 61.0)), 0.5, smoothstep(0.004, 0.02, px)); float g3 = mix(ns(vec2(al * 420.0, r * 17.0)), 0.5, smoothstep(0.001, 0.005, px)); gl *= smoothstep(0.30, 0.85, g1) * 1.5;
        float lit = smoothstep(-0.9, 0.9, vB.z / max(vB.x, px)); float mid = 1.0 - smoothstep(0.35, 0.8, at / max(vB.x, 1e-5)); cov *= mix(1.0, 0.45 + 0.4 * g3, mid * smoothstep(1.0, 3.0, vB.x * 2.0 / px));
        a = cov * (0.36 + 0.28 * q + 0.22 * g1); c = above(reflect(-V, C)) * a * (0.30 + 0.62 * f * mix(0.55, 1.0, lit)) + uSunCol * cov * (gl * 0.95 + thro * 0.10 + 0.035); a = max(a, cov * gl);
    } else if (vK.x < 1.5) {                 // where a round went through. N points the way it flew
        vec2 uv = vA.xy; float r = length(uv); if (r > 1.0) discard; float R = vA.z; float t = atan(uv.y, uv.x) + 3.1415927; float s = vK.y * 57.0; float aa = px / R; float to = dot(N, V);
        float ho = 0.076 + 0.022 * jag(t, s, 9.0); float cru = 0.135 + 0.070 * jag(t, s + 3.0, 17.0) + 0.030 * jag(t, s + 5.0, 31.0); float cone = 0.23 + 0.16 * jag(t, s + 7.0, 7.0);
        float inH = 1.0 - smoothstep(ho - aa, ho + aa, r); float inC = 1.0 - smoothstep(cru - aa, cru + 0.02 + aa, r); float inS = (1.0 - smoothstep(cone - aa, cone + aa, r)) * (to > 0.0 ? 1.0 : 0.45);
        vec3 T = normalize(vT); vec3 B = cross(N, T); vec3 dir = (T * uv.x + B * uv.y) / max(r, 1e-3); vec3 F = to < 0.0 ? -N : N;
        // powder, then the cone it tore out on the far side: smooth hollows with steps in them
        float gr = mix(h2(floor(uv * 95.0) + s), 0.5, smoothstep(0.006, 0.02, aa)); float g2 = ns(uv * 34.0 + s);
        vec3 np = normalize(F + dir * 0.6 + (T * (gr - 0.5) + B * (g2 - 0.5)) * 1.8); float dp = max(0.0, dot(np, uSun)); float back = max(0.0, dot(-F, uSun));
        vec3 pow_ = vec3(0.80, 0.86, 0.87) * (uSky * (0.50 + 0.30 * gr) + uSunCol * (0.26 * dp + 0.10 * back)) + uSunCol * pow(max(0.0, dot(np, H)), 24.0) * 0.6;
        float rib = 0.5 + 0.5 * sin(r * 88.0 + 5.0 * jag(t, s + 9.0, 7.0)); float fc = floor(t / 6.2831853 * 9.0 + 0.4 * h1(s)); vec3 nc = normalize(F + dir * (0.7 + 0.35 * rib) + T * (h1(fc + s) - 0.5) * 0.8);
        vec3 con = above(reflect(-V, nc)) * (0.22 + 0.30 * rib * g2) + uSunCol * (pow(max(0.0, dot(nc, H)), 30.0) * 0.8 + 0.05 * max(0.0, dot(nc, uSun)));
        // fine splits all round, each its own length
        float n = 26.0; float k = t / 6.2831853 * n; float id = floor(k); float off = 0.25 + 0.5 * h1(id + s); float run = 0.26 + 0.70 * pow(h1(id * 1.7 + s + 2.0), 2.5); float w = abs(k - id - off) / n * 6.2831853 * r; float q = max(0.0035 * (1.1 - r / run), aa * 0.6);
        float sp = (1.0 - smoothstep(q * 0.5, q * 1.4, w)) * min(1.0, 0.0045 / max(q, 1e-4)) * (1.0 - smoothstep(run * 0.8, run, r)) * step(cru * 0.8, r); float hz = (1.0 - smoothstep(0.12, 0.62, r)); hz *= hz * 0.20;
        a = hz; c = uSky * hz * 0.75 + uSunCol * hz * 0.10 * (dp + back);
        float as = inS * 0.62; c = mix(c, con, as) ; a = mix(a, 1.0, inS * 0.42);
        float hs = h1(id * 3.1 + s); c += (uSky * 0.55 + uSunCol * (0.05 + 0.5 * step(0.8, hs) * pow(abs(dot(H, normalize(dir + N * (hs - 0.5)))), 8.0))) * sp * 0.6; a = max(a, sp * 0.55);
        float ac = inC * (0.70 + 0.28 * gr); c = mix(c, pow_, ac); a = mix(a, 1.0, ac);
        // through it: nothing but what is behind, and the sheet's green edge on the far side
        float wall = smoothstep(ho * 0.55, ho, r + 0.10 * dot(dir, -V)); c = mix(c, vec3(0.05, 0.10, 0.09) * (uSky + uSunCol * 0.2) * wall, inH); a = mix(a, 0.55 * wall, inH);
    } else if (vK.x < 2.5) {                 // a piece's face
        vec3 F = dot(N, V) < 0.0 ? -N : N; float nv = dot(F, V); vec3 R = reflect(-V, F); float f = 0.045 + 0.955 * pow(1.0 - nv, 5.0); f = min(1.0, f * 1.8);
        float rs = max(0.0, dot(R, uSun)); float sg = pow(rs, 900.0) * 14.0 + pow(rs, 60.0) * 0.35;
        float in_ = vA.x * vA.y; float w = max(0.0007, px * 0.55); float rim = (1.0 - smoothstep(w * 0.5, w * 1.5, in_)) * min(1.0, 0.0016 / w);        // its broken rim, worked fine and bright
        vec3 T = normalize(vT); float gr = h1(vK.y * 13.0 + floor(dot(T, vec3(7.0, 11.0, 5.0)) * 3.0)); float bit = 0.45 + 0.8 * mix(ns(vec2(vL * 160.0, vK.y * 50.0)), 0.5, smoothstep(0.003, 0.012, px)); float eg = pow(abs(dot(H, normalize(cross(F, T) + F * (gr + 0.2)))), 14.0);
        a = 0.055 + f * 0.9; c = above(R) * f + vec3(0.30, 0.52, 0.45) * uSky * 0.020 + uSunCol * sg * (0.3 + f);
        c += rim * (mix(vec3(0.62, 0.70, 0.69), vec3(0.40, 0.62, 0.55), gr) * uSky * (0.20 + 0.45 * gr) + uSunCol * (0.03 + 0.10 * gr + 0.9 * eg)) * bit; a = max(a, rim * (0.25 + 0.35 * gr) * bit); a = min(1.0, a + sg * 0.5);
    } else if (vK.x < 3.5) {                 // its edge: the green of glass seen through its length
        vec3 F = dot(N, V) < 0.0 ? -N : N; float gr = ns(vec2(vA.y * vA.z * 260.0, vA.x * 2.0) + vK.y * 91.0); vec3 T = normalize(vT); vec3 E = normalize(F + T * (vA.x - 0.5) * 1.1 + cross(F, T) * (gr - 0.5) * 0.9);
        float sp = pow(max(0.0, dot(E, H)), 50.0); float d = 0.35 + 0.65 * abs(vA.x * 2.0 - 1.0);
        c = vec3(0.20, 0.38, 0.33) * (uSky * (0.45 + 0.55 * gr) + uSunCol * 0.13 * (0.4 + max(0.0, dot(E, uSun)))) * d + above(reflect(-V, E)) * 0.13 + uSunCol * sp * 1.1; a = 0.80;
    } else { c = vec3(0.012) * (uSky + uSunCol * 0.3 * max(0.0, dot(N, uSun))); a = 1.0; }          // the ledge behind the dashboard
    if (a < 0.003) discard;
    o = vec4(min(c, vec3(6.0)), min(1.0, a));
}
"""
    }
}
