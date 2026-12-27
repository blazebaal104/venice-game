// The light of the races: the gates one aims for (an arch of light a metre and a bit thick between its two buoys, clear enough to see the water and the boats through it), the burst as
// one goes through, the finish's chequered one; at the great events the fireworks and the beams in the sky. Its own small programs, drawn after the water; nothing is worked out
// on the CPU but which gates and which rockets. What is seen is what counts: the arch stands where the referee's gate is and is as wide (core/RaceRoutes, RaceGate.MORE).
package com.blazebaal.venice.render

import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.jobs.RaceRun
import com.blazebaal.venice.ui.Settings
import kotlin.math.*

class RaceGlow {
    private var arch: Program? = null; private var film: Mesh? = null; private var rim: Mesh? = null; private var strip: Mesh? = null; private var fire: Program? = null; private var stars: Mesh? = null; private var ray: Program? = null; private var cone: Mesh? = null; private var bad = false; private var t = 0f
    /** a gate one has just gone through: it, seconds since */ private class Pop(val g: FloatArray, val end: Boolean) { var t = 0f }; private val pops = ArrayList<Pop>(); private var popAt = 0L; private var lastNext: FloatArray? = null; private var fresh = 0f
    private class Rocket(val x: Float, val y: Float, val top: Float, val seed: Float, val r: Float, val g: Float, val b: Float, val kind: Int, val size: Float) { var t = 0f; var said = false }; private val rockets = ArrayList<Rocket>(); private var nextT = 0f; private val rnd = java.util.Random(5)
    /** (GL thread) sounds of the rockets: x, y, how loud */ val bangs = ArrayList<FloatArray>()

    fun update(dt: Float, race: RaceRoute?) {
        t = (t + dt) % 3600f; val v = RaceRun.view
        // the next gate comes up as the last one goes
        if (v.gate !== lastNext) { lastNext = v.gate; fresh = 0f }; fresh = min(1f, fresh + dt * 2.2f)
        if (RaceRun.passedAt != popAt) { popAt = RaceRun.passedAt; val r = v.race?.route; val k = v.me?.done ?: 0; if (r != null && k > 0) pops.add(Pop(r.gate(k - 1), k >= r.total || r.loop && k % r.gates.size == 0)) }
        val i = pops.iterator(); while (i.hasNext()) { val p = i.next(); p.t += dt; if (p.t > 0.9f) i.remove() }
        // ---- the fireworks: at the line-up, as somebody comes home, all along on the greatest night
        val great = race?.champ ?: 0; val f = RaceRun.film; val party = when { great == 0 || Settings.simple && rockets.size > 3 -> 0f; f == RaceRun.Film.HOME -> 2.2f * great; f == RaceRun.Film.LINE || System.currentTimeMillis() - RaceRun.goAt < 7000L && v.step == RaceRun.Step.RACE -> 0.45f * great; great >= 3 && (RaceRun.apart || f == RaceRun.Film.PREVIEW) && f != RaceRun.Film.PAGE -> 0.55f; else -> 0f }
        nextT -= dt * party; if (party > 0f && nextT <= 0f && race != null && rockets.size < 14) { nextT = 0.5f + rnd.nextFloat() * 0.9f
            val e = RaceRun.eyeNow; val near = hypot(race.start[0] - e[0], race.start[1] - e[1]) < 500f; val a = e[3] + (rnd.nextFloat() - 0.5f) * 1.5f; val d = 170f + rnd.nextFloat() * 150f; val x = if (near && f == RaceRun.Film.LINE) race.start[0] + cos(race.start[2] + (rnd.nextFloat() - 0.5f) * 1.3f) * d else e[0] + cos(a) * d; val y = if (near && f == RaceRun.Film.LINE) race.start[1] + sin(race.start[2] + (rnd.nextFloat() - 0.5f) * 1.3f) * d else e[1] + sin(a) * d
            val c = COLOURS[rnd.nextInt(COLOURS.size)]; rockets.add(Rocket(x, y, 62f + rnd.nextFloat() * 48f, rnd.nextFloat(), c[0], c[1], c[2], rnd.nextInt(3), 26f + rnd.nextFloat() * 20f + great * 4f)) }
        val q = rockets.iterator(); while (q.hasNext()) { val k = q.next(); k.t += dt; if (!k.said && k.t > RISE) { k.said = true; bangs.add(floatArrayOf(k.x, k.y, k.size / 40f)) }; if (k.t > RISE + 2.9f) q.remove() }
        if (great == 0) { rockets.clear() }
    }
    val any get() = !bad && (rockets.isNotEmpty() || pops.isNotEmpty() || RaceRun.view.gate != null || RaceRun.showing != null)

    private fun make() { if (arch != null) return
        arch = Program(ARCH_VS, ARCH_FS, "race gate"); fire = Program(FIRE_VS, FIRE_FS, "fireworks"); ray = Program(RAY_VS, RAY_FS, "sky beams")
        // (u across, v up, which of its two faces); the band between the faces: (round the arch, across it)
        val a = ArrayList<Float>(); val n = 28; fun v(u: Float, w: Float, d: Float, k: Float) { a.add(u); a.add(w); a.add(d); a.add(k) }
        for (d in floatArrayOf(-1f, 1f)) for (i in 0 until n) for (j in 0 until 5) { val u0 = -1f + 2f * i / n; val u1 = -1f + 2f * (i + 1) / n; val v0 = j / 5f; val v1 = (j + 1) / 5f; v(u0, v0, d, 0f); v(u1, v0, d, 0f); v(u1, v1, d, 0f); v(u0, v0, d, 0f); v(u1, v1, d, 0f); v(u0, v1, d, 0f) }
        film = Mesh(a.toFloatArray(), 4, intArrayOf(4)); a.clear()
        val m = 40; for (i in 0 until m) { val p = i / m.toFloat(); val q = (i + 1) / m.toFloat(); for (s in 0 until 6) { val b0 = s / 6f; val b1 = (s + 1) / 6f; for (e in floatArrayOf(-1f, 1f)) { v(p, b0, e, 2f); v(q, b0, e, 2f); v(q, b1, e, 2f); v(p, b0, e, 2f); v(q, b1, e, 2f); v(p, b1, e, 2f) } }; v(p, -1f, 0f, 1f); v(q, -1f, 0f, 1f); v(q, 1f, 0f, 1f); v(p, -1f, 0f, 1f); v(q, 1f, 0f, 1f); v(p, 1f, 0f, 1f) }
        rim = Mesh(a.toFloatArray(), 4, intArrayOf(4)); a.clear()
        for (i in 0 until 12) { val u0 = -1f + i / 6f; val u1 = u0 + 1f / 6f; v(u0, -1f, 0f, 3f); v(u1, -1f, 0f, 3f); v(u1, 1f, 0f, 3f); v(u0, -1f, 0f, 3f); v(u1, 1f, 0f, 3f); v(u0, 1f, 0f, 3f) }; strip = Mesh(a.toFloatArray(), 4, intArrayOf(4)); a.clear()
        // the sparks: where each goes (a little uneven ball), its own number
        val r = java.util.Random(9); for (i in 0 until 132) { val z = 1f - 2f * (i + 0.5f) / 132f; val h = i * 2.39996f; val q = sqrt(1f - z * z); val s = 0.82f + r.nextFloat() * 0.3f; a.add(cos(h) * q * s); a.add(sin(h) * q * s); a.add(z * s); a.add(r.nextFloat()) }; stars = Mesh(a.toFloatArray(), 4, intArrayOf(4)); a.clear()
        for (i in 0 until 14) { val h0 = i / 14f * 6.28319f; val h1 = (i + 1) / 14f * 6.28319f; for (w in listOf(h0 to 0f, h1 to 0f, h1 to 1f, h0 to 0f, h1 to 1f, h0 to 1f)) { a.add(cos(w.first)); a.add(sin(w.first)); a.add(w.second); a.add(0f) } }; cone = Mesh(a.toFloatArray(), 4, intArrayOf(4)) }

    private fun gate(p: Program, g: FloatArray, col: FloatArray, a: Float, pop: Float, end: Float, cx: Float, cy: Float) { val d = hypot(g[0] - cx, g[1] - cy); if (d > 1500f || a <= 0.01f) return
        val w = g[3]; val h = 5.6f + min(4f, w * 0.22f); p.vec4("uGate", g[0], g[1], g[2], w); p.vec4("uSize", h, 0.62f, max(0.075f, d * 0.0017f), pop); p.vec3("uCol", col[0], col[1], col[2]); p.vec4("uHow", a, end, d, 0f)
        if (d < 520f) film?.draw(); rim?.draw(); if (d < 260f) strip?.draw() }

    fun draw(vp: FloatArray, cx: Float, cy: Float, cz: Float, fog: FloatArray, dens: Float, night: Float, race: RaceRoute?, seen: (Float, Float, Float) -> Boolean) {
        if (!any) return; try { make() } catch (e: Throwable) { android.util.Log.e("Venice", "race glow", e); com.blazebaal.venice.SelfTest.fault("race glow: ${e.message}"); bad = true; return }
        glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false); glDisable(GL_CULL_FACE)
        val p = arch!!; p.use(); p.mat4("uVP", vp); p.vec3("uCam", cx, cy, cz); p.f("uTime", t); p.vec4("uFog", fog[0], fog[1], fog[2], dens); val day = 1f - night; p.f("uBright", 0.55f + 0.75f * day)
        val v = RaceRun.view; val r = v.race?.route ?: race; val f = RaceRun.film
        if (r != null) { val last = r.gates.size - 1; val see = r === race || v.step != RaceRun.Step.NONE
            if (see) when {
                // looked over, waited at: all of them, softly; the finish as it will be
                f == RaceRun.Film.PREVIEW || f == RaceRun.Film.LOBBY || f == RaceRun.Film.WATCH || f == RaceRun.Film.LINE && v.gate == null -> for (k in r.gates.indices) { val g = r.gates[k]; if (hypot(g[0] - cx, g[1] - cy) > 700f || !seen(g[0], g[1], g[3] + 9f)) continue; val end = k == last && !r.loop || k == 0 && r.loop; gate(p, g, if (end) GOLD else if (r.night) PINK else NEXT, if (end) 0.9f else 0.6f, 0f, if (end) 1f else 0f, cx, cy) }
                v.step == RaceRun.Step.RACE || v.step == RaceRun.Step.COUNT && f == RaceRun.Film.LINE -> { val done = v.me?.done ?: 0; v.after?.let { g -> val end = done + 2 >= r.total; gate(p, g, if (end) GOLD else if (r.night) PINK else AFTER, 0.30f, 0f, if (end) 1f else 0f, cx, cy) }
                    v.gate?.let { g -> val end = done + 1 >= r.total; gate(p, g, if (end) GOLD else if (r.night) PINK else NEXT, 0.4f + 0.6f * fresh, 0f, if (end) 1f else 0f, cx, cy) } } }
            for (q in pops) gate(p, q.g, if (q.end) GOLD else DONE, (1f - q.t / 0.9f).pow(1.5f) * 1.25f, 1f - (1f - q.t / 0.9f).pow(3), if (q.end) 1f else 0f, cx, cy) }
        // ---- the great events
        if (race != null && race.champ >= 2 && night > 0.35f && f != RaceRun.Film.PAGE && !Settings.simple) { val q = ray!!; glBlendFunc(GL_ONE, GL_ONE); q.use(); q.mat4("uVP", vp); q.f("uA", (0.10f + 0.035f * race.champ) * ((night - 0.35f) / 0.4f).coerceIn(0f, 1f)); val s = race.start
            for (k in 0 until race.champ * 2) { val sd = if (k % 2 == 0) 1f else -1f; val o = race.crowd.getOrNull(k) ?: continue; val a = s[2] + sd * (0.9f + 0.5f * sin(t * 0.31f + k * 2f)); val l = 0.42f + 0.16f * sin(t * 0.23f + k); q.vec3("uFrom", o[0], o[1], 1.5f); q.vec3("uTo", cos(a) * sin(l), sin(a) * sin(l), cos(l)); cone?.draw() } }
        if (rockets.isNotEmpty()) { val q = fire!!; glBlendFunc(GL_ONE, GL_ONE); q.use(); q.mat4("uVP", vp); q.vec3("uCam", cx, cy, cz); q.f("uBright", 0.7f + 0.9f * day)
            for (k in rockets) { if (!seen(k.x, k.y, k.size + 60f) && hypot(k.x - cx, k.y - cy) > 60f) continue; q.vec3("uAt", k.x, k.y, k.top); q.vec4("uWhen", min(1f, k.t / RISE), max(0f, k.t - RISE), k.seed, k.kind.toFloat()); q.vec4("uCol", k.r, k.g, k.b, k.size); stars?.let { m -> glBindVertexArray(m.vao); glDrawArrays(GL_POINTS, 0, if (k.t < RISE) 14 else 132); glBindVertexArray(0) } } }
        glDepthMask(true); glDisable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
    }
    fun lost() { arch = null; film = null; rim = null; strip = null; fire = null; stars = null; ray = null; cone = null }

    private companion object { const val RISE = 1.15f
        val NEXT = floatArrayOf(0.05f, 0.85f, 1f); val AFTER = floatArrayOf(0.35f, 0.62f, 0.85f); val PINK = floatArrayOf(1f, 0.10f, 0.48f); val GOLD = floatArrayOf(1f, 0.68f, 0.10f); val DONE = floatArrayOf(0.25f, 1f, 0.45f)
        val COLOURS = listOf(floatArrayOf(1f, 0.62f, 0.16f), floatArrayOf(1f, 0.12f, 0.10f), floatArrayOf(0.15f, 0.95f, 0.35f), floatArrayOf(0.25f, 0.45f, 1f), floatArrayOf(0.85f, 0.25f, 1f), floatArrayOf(1f, 0.95f, 0.85f))
        const val ARCH_VS = """#version 300 es
precision highp float;
layout(location=0) in vec4 aP;
uniform mat4 uVP; uniform vec4 uGate; uniform vec4 uSize; uniform float uTime; uniform vec3 uCam;
out vec4 vP; out highp vec3 vW; out float vRim;
const float N = 3.6;
vec2 arch(float t) { float a = 3.14159265 * t; float c = cos(a), s = sin(a); return vec2(sign(c) * pow(abs(c), 2.0 / N), pow(abs(s), 2.0 / N)); }
void main() {
    float W = uGate.w, H = uSize.x, th = uSize.y, r = uSize.z; float grow = 1.0 + 0.16 * uSize.w; vec3 q; vRim = 1.0;
    if (aP.w < 0.5) { float top = pow(max(0.0, 1.0 - pow(abs(aP.x), N)), 1.0 / N); q = vec3(aP.x * W, aP.z * th, aP.y * top * H); vRim = top; }
    else if (aP.w < 1.5) { vec2 a = arch(aP.x); q = vec3(a.x * W, aP.y * th, a.y * H); }
    else if (aP.w < 2.5) { vec2 a = arch(aP.x); vec2 n = normalize(vec2(sign(a.x) * pow(abs(a.x), N - 1.0) / W, pow(abs(a.y), N - 1.0) / H) + vec2(1e-5)); float f = aP.y * 6.2831853; q = vec3(a.x * W + n.x * cos(f) * r, aP.z * th + sin(f) * r, a.y * H + n.y * cos(f) * r); }
    else { q = vec3(aP.x * W, aP.y * (th + 1.4), 0.10); }
    q.x *= grow; q.z *= grow;
    vec2 d = vec2(cos(uGate.z), sin(uGate.z)); vW = vec3(uGate.xy + d * q.y + vec2(-d.y, d.x) * q.x, q.z); vP = aP; gl_Position = uVP * vec4(vW, 1.0);
}
"""
        const val ARCH_FS = """#version 300 es
precision highp float;
in vec4 vP; in highp vec3 vW; in float vRim;
uniform vec4 uGate; uniform vec4 uSize; uniform vec3 uCol; uniform vec4 uHow; uniform float uTime; uniform float uBright; uniform vec3 uCam; uniform vec4 uFog;
out vec4 o;
void main() {
    float a, g; vec3 c = uCol; float W = uGate.w;
    if (vP.w < 0.5) {
        // the film: next to nothing in the middle, more towards the arch, thin waves of light that climb
        float e = max(abs(vP.x), vP.y); float edge = pow(e, 11.0); float wave = pow(0.5 + 0.5 * sin(vP.y * 15.0 - uTime * 3.2 + abs(vP.x) * 5.0), 8.0);
        a = 0.022 + 0.15 * edge + 0.022 * wave; g = 0.022 + 0.30 * edge + 0.055 * wave;
        if (uHow.y > 0.5) { vec2 k = floor(vec2(vP.x * W, vP.y * vRim * uSize.x) / 0.95); float ch = mod(k.x + k.y, 2.0), band = smoothstep(0.60, 0.66, vP.y); c = mix(c, vec3(ch), band); a = mix(a, 0.34, band); g = mix(g, 0.30 * ch + 0.02, band); }
        // (right in front of the eyes it opens, so that nobody is blinded as he goes through)
        float n = smoothstep(1.5, 13.0, distance(vW, uCam)); a *= n; g *= n;
    } else if (vP.w < 1.5) { float s = 1.0 - abs(vP.y); a = 0.10 + 0.10 * s; g = 0.45 + 0.25 * sin(vP.x * 60.0 - uTime * 6.0); }
    else if (vP.w < 2.5) { a = 0.55; g = 1.35; }
    else { float s = pow(1.0 - abs(vP.y), 2.0) * (1.0 - pow(abs(vP.x), 6.0)); a = 0.16 * s; g = 0.7 * s; }
    float d = distance(vW, uCam), f = exp(-d * uFog.w * 0.55); a *= uHow.x * f; g *= uHow.x * f;
    o = vec4(c * (a + g * uBright), a);
}
"""
        const val FIRE_VS = """#version 300 es
precision highp float;
layout(location=0) in vec4 aP;
uniform mat4 uVP; uniform vec3 uAt; uniform vec4 uWhen; uniform vec4 uCol; uniform vec3 uCam;
out vec4 vC;
void main() {
    float up = uWhen.x, t = uWhen.y; vec3 w; float s, l; vec3 c = uCol.rgb;
    if (t <= 0.0) { float k = max(0.0, up - aP.w * 0.09); float e = 1.0 - (1.0 - k) * (1.0 - k); w = vec3(uAt.xy + vec2(sin(k * 9.0 + uWhen.z * 6.0)) * 0.5, uAt.z * e); s = 0.55; l = (1.0 - aP.w) * 0.8; c = vec3(1.0, 0.7, 0.35); }
    else {
        // out fast, held by the air, falling; a willow hangs longer, a ring lies flat
        float drag = uWhen.w > 1.5 ? 1.5 : 2.3; float r = uCol.w * (1.0 - exp(-t * drag)); vec3 d = aP.xyz; if (uWhen.w > 0.5 && uWhen.w < 1.5) { d.z *= 0.18; d = normalize(d) * 1.05; }
        w = uAt + d * r - vec3(0.0, 0.0, (uWhen.w > 1.5 ? 5.0 : 3.0) * t * t); float life = 1.9 + aP.w * 0.9; l = clamp(1.0 - t / life, 0.0, 1.0); l *= l; l *= 1.0 + 0.8 * step(0.75, fract(aP.w * 17.0 + t * 7.0)); s = 1.15; c = mix(vec3(1.0, 0.95, 0.85), c, smoothstep(0.0, 0.35, t)); if (aP.w > 0.86) c = vec3(1.0, 0.9, 0.7);
    }
    vC = vec4(c * l, 1.0); gl_Position = uVP * vec4(w, 1.0); gl_PointSize = clamp(s * 900.0 / max(1.0, gl_Position.w), 1.5, 22.0);
}
"""
        const val FIRE_FS = """#version 300 es
precision mediump float;
in vec4 vC; uniform float uBright; out vec4 o;
void main() { vec2 p = gl_PointCoord * 2.0 - 1.0; float d = dot(p, p); if (d > 1.0) discard; float k = pow(1.0 - d, 2.0); o = vec4((vC.rgb * k * 1.6 + vec3(k * k * k) * vC.rgb) * uBright, 1.0); }
"""
        const val RAY_VS = """#version 300 es
precision highp float;
layout(location=0) in vec4 aP; uniform mat4 uVP; uniform vec3 uFrom; uniform vec3 uTo; out float vH; out float vE;
void main() { vec3 a = normalize(cross(uTo, vec3(0.0, 1.0, 0.13))), b = cross(uTo, a); float l = aP.z * 420.0; vec3 w = uFrom + uTo * l + (a * aP.x + b * aP.y) * (0.7 + l * 0.030); vH = aP.z; vE = 0.0; gl_Position = uVP * vec4(w, 1.0); }
"""
        const val RAY_FS = """#version 300 es
precision mediump float;
in float vH; in float vE; uniform float uA; out vec4 o;
void main() { float k = pow(1.0 - vH, 1.7) * uA * 0.5; o = vec4(vec3(0.75, 0.85, 1.0) * k, 1.0); }
"""
    }
}
