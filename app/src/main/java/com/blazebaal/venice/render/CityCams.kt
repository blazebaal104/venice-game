// The city's cameras on the control rooms' walls: six real places of the live city, drawn by the game's own renderer from there (GameRenderer.camBegin), one
// camera a turn, small and a few times a second on purpose, and only while somebody can see the screens. Then the wall: the six pictures side by side through
// a monitor's glass, a green frame round every player in view with their name. A frame shows only when the boat itself is seen: the graphics chip is
// asked whether anything of it came past the houses. GL thread, but for [pick] and what the painter leaves (render/StationScreens: the writing on top).
package com.blazebaal.venice.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES30.*
import com.blazebaal.venice.core.Mat4
import com.blazebaal.venice.core.WorldMap
import kotlin.math.*

class CityCams(private val world: WorldMap, cache: TileCache?, private val small: Boolean, private val lowRam: Boolean) {
    /** where it hangs (world), which way it looks, how high its lens is (degrees) */
    class Cam(val name: String, val x: Float, val y: Float, val z: Float, val yaw: Float, val pitch: Float, val fov: Float = 52f)
    class Pass(val id: Int, val type: String, val cam: Int, val at: Long)
    /** a player in the picture: 0..1 from the lower left */
    class Seen(val id: Int, val name: String, val r: FloatArray) { var query = 0; var known = false; var shown = false }
    companion object {
        val ALL = listOf(Cam("CANAL GRANDE · RIALTO", -285f, 412f, 9f, 3.75f, -0.12f), Cam("ACCADEMIA", -700f, -300f, 9f, 3.05f, -0.14f), Cam("SAN MARCO", 90f, -190f, 10f, 1.9f, -0.08f), Cam("CANNAREGIO · GUGLIE", -1110f, 1130f, 7f, 2.6f, -0.15f), Cam("SCALZI", -1290f, 780f, 9f, 0.5f, -0.12f), Cam("RIO DI SAN LORENZO", 409.6f, 317.8f, 7f, -0.9f, -0.12f))
        const val W = 1024; const val H = 576
        /** the camera you look at alone, -1: the whole wall */ @Volatile var pick = -1
        /** the self-test's players (id, state) */ @Volatile var fake: List<Pair<Int, FloatArray>>? = null
        /** how far each one sees the city, m */ const val RANGE = 330f; /** the same six: x y, which way */ val AT = ALL.map { floatArrayOf(it.x, it.y, it.yaw) }
        /** where you have turned each one: sideways, up (radians), how near (1..5); whom it follows, -1 nobody */ val aim = Array(7) { floatArrayOf(0f, 0f, 1f) }; @Volatile var follow = -1
        /** the players each camera has in view now, for a tap on them: id, name, x0 y0 x1 y1 (0..1 from the lower left) */ @Volatile var inView: List<Triple<Int, String, FloatArray>> = emptyList()
        /** has it sent a picture yet */ val live = BooleanArray(7)
        /** the seventh, which moves: an officer's own, the helicopter's: x y z yaw pitch lens, null: nobody has it on */ @Volatile var fly: FloatArray? = null; @Volatile var flyName = ""; /** it sees warmth; its searchlight */ @Volatile var thermal = false; @Volatile var lamp = true
        /** warm spots to be found: x y z, size */ @Volatile var hots: List<FloatArray> = emptyList(); /** a boat of the traffic that has been marked, -1 */ @Volatile var marked = -1
        /** boats of the traffic going by before the cameras just now */ @Volatile var passing: List<Pass> = emptyList(); const val NPC = 1000000
        /** where the city must be there to be filmed */ val eyes: List<FloatArray> get() { val f = fly; return if (pick == 6 && f != null) listOf(floatArrayOf(f[0], f[1], f[3])) else AT }
        fun turn(i: Int, dx: Float, dy: Float) { val a = aim[i]; follow = -1; a[0] = (a[0] + dx / a[2]).coerceIn(-1.15f, 1.15f); a[1] = (a[1] + dy / a[2]).coerceIn(-0.35f, 0.30f) }
        fun zoom(i: Int, k: Float) { aim[i][2] = (aim[i][2] * k).coerceIn(1f, 5f) }
        /** where camera [i] lies on the wall while [big] is the large one: x0 y0 x1 y1, 0..1024 x 0..576 from the top */
        fun cell(i: Int, big: Int): FloatArray { if (i == big) return floatArrayOf(2f, 2f, 680f, 382f); val k = if (i < big) i else i - 1; return if (k < 3) floatArrayOf(684f, 2f + k * 192f, 1022f, 190f + k * 192f) else floatArrayOf(2f + (k - 3) * 341f, 386f, 339f + (k - 3) * 341f, 574f) }
        /** the large one of the wall: they take turns */ @Volatile var big = 0
        /** for the settings' readout and the tests: how many pictures were taken, and what one costs the frame it is taken in (ms, on the processor) */ @Volatile var taken = 0; @Volatile var costMs = 0f; @Volatile var late = 1f
    }
    private val shots = arrayOfNulls<Target>(7); private val age = FloatArray(7) { 99f }; private val seen = Array(7) { ArrayList<Seen>() }; private var wall: Target? = null; private var t = 0f; private var wait = 0f; private var turn = 0; private var stamp = IntArray(7)
    /** the small scene the city is drawn into for a camera, and its water's mirror */ private var scene: Target? = null; private var mirror: Target? = null
    /** the chunks of the city round the cameras: the one each hangs in and its neighbours, the rest from afar */
    val city = TileStreamer(world, RANGE, cache).also { it.maxInFlight = if (lowRam) 1 else 2; it.keeps = AT; it.radius = RANGE; it.keepRadius = if (lowRam) -40f else if (small) 0f else 50f }
    fun scene(hdr: Boolean): Target { val w = if (pick >= 0) (if (small) 640 else 896) else 448; val h = w * 9 / 16; return scene?.takeIf { it.w == w } ?: run { scene?.release(); Target(w, h, hdr, true, packed = true).also { scene = it } } }
    fun mirror(hdr: Boolean): Target = mirror ?: Target(192, 108, hdr, true, packed = true).also { mirror = it }

    /** whose turn it is, -1: nobody's. [on]: the screens are in sight; [frame], [target]: how long the frames take and should (s): late, and the cameras wait longer */
    fun next(dt: Float, on: Boolean, frame: Float, target: Float): Int {
        t += dt; big = (t / 9f).toInt() % 6; for (i in 0..6) age[i] += dt; if (!on) return -1
        val f = fly; if (pick == 6 && f != null) { val k = city.keeps.singleOrNull(); if (k == null || hypot(k[0] - f[0], k[1] - f[1]) > 40f) city.keeps = listOf(floatArrayOf(f[0], f[1], f[3])) } else if (city.keeps !== AT) city.keeps = AT
        late = if (frame > target * 1.12f) min(5f, late * (1f + 0.6f * dt)) else max(1f, late * (1f - 0.12f * dt))
        wait -= dt; if (wait > 0f) return -1
        if (pick == 6) { wait = (if (small) 0.12f else 0.066f) * late; return if (f != null && city.keptReady(0)) 6 else -1 }
        if (pick in 0..5) { wait = (if (small) 0.16f else 0.083f) * late; return if (city.keptReady(pick)) pick else -1 }
        wait = (if (small) 0.40f else 0.13f) * late; turn++
        // every other turn the large picture's; the small ones one after the other
        var i = if (turn % 2 == 0) laid else { val o = (0..5).filter { it != laid }; o[(turn / 2) % 5] }; if (!city.keptReady(i)) i = (0..5).firstOrNull { age[it] > 1f && city.keptReady(it) } ?: return -1; return i
    }
    /** its pose now: it turns slowly from side to side: x y z, yaw, pitch, lens */
    fun pose(i: Int, boats: List<Pair<Int, FloatArray>> = emptyList()): FloatArray { if (i == 6) return (fly ?: floatArrayOf(0f, 0f, 60f, 0f, -0.5f, 50f)).copyOf(); val c = ALL[i]; val a = aim[i]; val z = a[2]
        // whoever is followed stays in the middle for as long as the camera can turn to them
        if (follow >= 0 && i == pick) boats.firstOrNull { it.first == follow }?.second?.let { s -> val dx = s[0] - c.x; val dy = s[1] - c.y; val d = hypot(dx, dy); if (d < 300f) { var y = atan2(dy, dx) - c.yaw; while (y > PI) y -= 2f * PI.toFloat(); while (y < -PI) y += 2f * PI.toFloat(); val k = 0.30f; a[0] += (y.coerceIn(-1.15f, 1.15f) - a[0]) * k; a[1] += ((atan2(s[2] + 1f - c.z, d) - c.pitch).coerceIn(-0.6f, 0.3f) - a[1]) * k } }
        val own = abs(a[0]) < 0.01f && z < 1.05f && follow < 0; return floatArrayOf(c.x, c.y, c.z, c.yaw + a[0] + (if (own) 0.13f * sin(t * 0.16f + i * 1.7f) else 0f), c.pitch + a[1], c.fov / z) }

    // ---------------------------------------------------------------- who is in the picture
    private var box: Program? = null
    private val BOX_VS = "#version 300 es\nuniform mat4 uVP; uniform vec4 uAt; uniform vec4 uSize; void main() { int i = gl_VertexID; int f = i / 6; int k = i % 6; vec2 q = vec2(k == 1 || k == 2 || k == 4 ? 1.0 : -1.0, k == 2 || k == 4 || k == 5 ? 1.0 : -1.0); vec3 p = f == 0 ? vec3(1.0, q) : f == 1 ? vec3(-1.0, q) : f == 2 ? vec3(q.x, 1.0, q.y) : f == 3 ? vec3(q.x, -1.0, q.y) : f == 4 ? vec3(q, 1.0) : vec3(q, -1.0); p *= uSize.xyz; float c = cos(uAt.w), s = sin(uAt.w); gl_Position = uVP * vec4(uAt.x + c * p.x - s * p.y, uAt.y + s * p.x + c * p.y, uAt.z + p.z, 1.0); }"
    private val BOX_FS = "#version 300 es\nprecision mediump float; out vec4 o; void main() { o = vec4(1.0); }"
    private var none = 0
    /** while the city stands in the bound target with its depth: [boats] (id, x y z heading) that may be seen by camera [i] */
    fun look(i: Int, vp: FloatArray, boats: List<Pair<Int, FloatArray>>, name: (Int) -> String) {
        val l = seen[i]; val old = l.toList(); l.clear(); if (none == 0) none = IntArray(1).also { glGenVertexArrays(1, it, 0) }[0]; val c = if (i == 6) (fly ?: return).let { Cam("", it[0], it[1], it[2], it[3], it[4]) } else ALL[i]
        for ((id, s) in boats) {
            if (s[9] > 0.5f || hypot(s[0] - c.x, s[1] - c.y) > 260f) continue
            var x0 = 9f; var y0 = 9f; var x1 = -9f; var y1 = -9f; var ok = true; val cs = cos(s[3]); val sn = sin(s[3])
            for (k in 0..7) { val a = if (k and 1 == 0) -3.3f else 3.3f; val b = if (k and 2 == 0) -1.25f else 1.25f; val z = s[2] + if (k and 4 == 0) -0.1f else 2.1f; val x = s[0] + cs * a - sn * b; val y = s[1] + sn * a + cs * b; val w = vp[3] * x + vp[7] * y + vp[11] * z + vp[15]; if (w < 0.5f) { ok = false; break }
                val u = (vp[0] * x + vp[4] * y + vp[8] * z + vp[12]) / w * 0.5f + 0.5f; val v = (vp[1] * x + vp[5] * y + vp[9] * z + vp[13]) / w * 0.5f + 0.5f; x0 = min(x0, u); x1 = max(x1, u); y0 = min(y0, v); y1 = max(y1, v) }
            if (!ok || x1 < 0.01f || x0 > 0.99f || y1 < 0.01f || y0 > 0.99f) continue
            val q = Seen(id, name(id), floatArrayOf(x0.coerceIn(0.005f, 0.995f), y0.coerceIn(0.005f, 0.995f), x1.coerceIn(0.005f, 0.995f), y1.coerceIn(0.005f, 0.995f))); old.firstOrNull { it.id == id }?.let { q.shown = it.shown }
            // does anything of a box round the boat come past what stands in between?
            val p = box ?: Program(BOX_VS, BOX_FS, "camBox").also { box = it }; p.use(); p.mat4("uVP", vp); glUniform4f(p.loc("uAt"), s[0], s[1], s[2] + 1.1f, s[3]); glUniform4f(p.loc("uSize"), 3.3f, 1.25f, 0.8f, 0f)
            glColorMask(false, false, false, false); glDepthMask(false); glEnable(GL_DEPTH_TEST); glDepthFunc(GL_LEQUAL); glDisable(GL_CULL_FACE); val n = IntArray(1); glGenQueries(1, n, 0); q.query = n[0]; glBindVertexArray(none); glBeginQuery(GL_ANY_SAMPLES_PASSED, n[0]); glDrawArrays(GL_TRIANGLES, 0, 36); glEndQuery(GL_ANY_SAMPLES_PASSED); glBindVertexArray(0)
            glColorMask(true, true, true, true); glDepthMask(true); glDepthFunc(GL_LESS); l.add(q)
        }
        // the warm spots, seen or hidden by a wall
        if (i == 6) for ((n, h) in hots.withIndex()) { val w = vp[3] * h[0] + vp[7] * h[1] + vp[11] * h[2] + vp[15]; if (w < 1f) continue; val u = (vp[0] * h[0] + vp[4] * h[1] + vp[8] * h[2] + vp[12]) / w * 0.5f + 0.5f; val v = (vp[1] * h[0] + vp[5] * h[1] + vp[9] * h[2] + vp[13]) / w * 0.5f + 0.5f; if (u !in 0.01f..0.99f || v !in 0.01f..0.99f) continue; val z = max(0.006f, 0.55f * h[3] / w)
            val q = Seen(HOT + n, "", floatArrayOf(u - z * 0.6f, v - z * 1.1f, u + z * 0.6f, v + z * 1.1f)); old.firstOrNull { it.id == q.id }?.let { q.shown = it.shown }; val p = box ?: Program(BOX_VS, BOX_FS, "camBox").also { box = it }; p.use(); p.mat4("uVP", vp); glUniform4f(p.loc("uAt"), h[0], h[1], h[2], 0f); glUniform4f(p.loc("uSize"), 0.3f, 0.3f, 0.75f, 0f)
            glColorMask(false, false, false, false); glDepthMask(false); glEnable(GL_DEPTH_TEST); glDepthFunc(GL_LEQUAL); glDisable(GL_CULL_FACE); val k = IntArray(1); glGenQueries(1, k, 0); q.query = k[0]; glBindVertexArray(none); glBeginQuery(GL_ANY_SAMPLES_PASSED, k[0]); glDrawArrays(GL_TRIANGLES, 0, 36); glEndQuery(GL_ANY_SAMPLES_PASSED); glBindVertexArray(0); glColorMask(true, true, true, true); glDepthMask(true); glDepthFunc(GL_LESS); l.add(q) }
        for (o in old) if (o.query != 0) glDeleteQueries(1, intArrayOf(o.query), 0)
    }
    private fun answers() { val r = IntArray(1); for (l in seen) for (q in l) if (q.query != 0) { glGetQueryObjectuiv(q.query, GL_QUERY_RESULT_AVAILABLE, r, 0); if (r[0] == 0) continue; glGetQueryObjectuiv(q.query, GL_QUERY_RESULT, r, 0); q.shown = r[0] != 0; glDeleteQueries(1, intArrayOf(q.query), 0); q.query = 0 } ; inView = if (pick in 0..6) seen[pick].filter { it.shown }.map { Triple(it.id, if (it.id >= NPC) "" else it.name, it.r) } else emptyList() }

    // ---------------------------------------------------------------- the pictures
    private val VS = "#version 300 es\nout vec2 u; uniform vec4 uRect; void main() { vec2 p = vec2(gl_VertexID == 1 || gl_VertexID == 3 ? 1.0 : 0.0, gl_VertexID > 1 ? 1.0 : 0.0); u = p; gl_Position = vec4(mix(uRect.xy, uRect.zw, p) * 2.0 - 1.0, 0.0, 1.0); }"
    /** the camera sets its own exposure: the middle brightness of what it sees (64 places, by their logarithm) is brought to what the hour should look like */
    private val EXPO = "#version 300 es\nprecision highp float; out vec2 u; flat out float k; uniform sampler2D uTex; uniform float uK; uniform float uWant; void main() { vec2 p = vec2(gl_VertexID == 1 || gl_VertexID == 3 ? 1.0 : 0.0, gl_VertexID > 1 ? 1.0 : 0.0); u = p; float s = 0.0; for (int i = 0; i < 64; i++) { vec2 q = (vec2(float(i % 8), float(i / 8)) + 0.5) / 8.0; s += log(0.002 + dot(textureLod(uTex, q, 0.0).rgb, vec3(0.30, 0.59, 0.11)) * uK); } k = uK * clamp(uWant / exp(s / 64.0), 0.18, 3.0); gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0); }"
    private val TAKE = "#version 300 es\nprecision highp float; in vec2 u; flat in float k; uniform sampler2D uTex; out vec4 o; vec3 aces(vec3 x) { return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); } void main() { o = vec4(pow(aces(texture(uTex, u).rgb * k), vec3(1.0 / 2.2)) + (fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) - 0.5) / 255.0, 1.0); }"
    /** the monitor: a glass that bulges a little, a breath of noise (more in the dark), and the players' frames. No colour of its own: by night one sees the city's lamps */
    private val GLASS = """#version 300 es
precision highp float; in vec2 u; uniform sampler2D uTex; uniform float uT; uniform float uNight; uniform float uHave; uniform vec2 uPx; uniform vec4 uBox[8]; uniform int uN; uniform vec4 uHot[4]; uniform int uM; uniform float uHeat; uniform float uLamp; out vec4 o;
float h(vec2 p) { p = fract(p * vec2(0.1031, 0.1130)); p += dot(p, p.yx + 33.33); return fract((p.x + p.y) * p.x * 17.0); }
void main() {
    vec2 c = u * 2.0 - 1.0; c *= 1.0 + 0.012 * c.yx * c.yx; vec2 q = c * 0.5 + 0.5; vec2 ed = smoothstep(vec2(0.0), vec2(0.006, 0.010), q) * smoothstep(vec2(0.0), vec2(0.006, 0.010), 1.0 - q); float in_ = ed.x * ed.y;
    vec2 cell = floor(q * vec2(426.0, 240.0)); float n = h(cell + floor(uT * 12.0) * 7.31); vec3 s;
    if (uHave < 0.5) { s = vec3(0.020, 0.030, 0.046) + 0.025 * n; } else {
        float sh = (h(vec2(cell.y, floor(uT * 9.0))) - 0.5) * 0.0016; q.x += sh; vec2 e = vec2(0.0004, 0.0); s = vec3(texture(uTex, q + e).r, texture(uTex, q).g, texture(uTex, q - e).b);
        float y = dot(s, vec3(0.30, 0.59, 0.11)); s = mix(vec3(y), s, mix(0.95, 0.88, uNight)); s = mix(vec3(0.012), vec3(0.985), s); s += (n - 0.5) * mix(0.016, 0.034, uNight) * (1.0 - 0.6 * y);
    }
    if (uHeat > 0.5) { float w = dot(s, vec3(0.33)); s = vec3(0.03, 0.05, 0.10) + vec3(0.34, 0.38, 0.46) * smoothstep(0.0, 0.9, w); for (int i = 0; i < uM && i < 4; i++) { vec4 b = uHot[i]; vec2 d = (q - (b.xy + b.zw) * 0.5) / max((b.zw - b.xy) * 0.5, vec2(0.002)); float g = exp(-dot(d, d) * 1.2); s = mix(s, vec3(1.0, 0.97, 0.86), clamp(g * 1.5, 0.0, 1.0)); } }
    else if (uLamp > 0.0) { vec2 d = (q - vec2(0.5, 0.44)) * vec2(1.7778, 1.0); float g = smoothstep(0.27, 0.10, length(d)); s = mix(s * 0.88, min(vec3(1.0), s * 2.3 + 0.05 * vec3(1.0, 0.98, 0.9)), g * uLamp); }
    float bar = fract(q.y + uT * 0.07); s *= 1.0 + 0.018 * smoothstep(0.0, 0.05, bar) * smoothstep(0.12, 0.05, bar);
    float fine = clamp(1.6 - fwidth(q.y * 240.0) * 1.3, 0.0, 1.0); s *= 1.0 - 0.06 * fine * (0.5 + 0.5 * cos(q.y * 240.0 * 6.2832)); s *= 1.0 - 0.14 * dot(c, c) * 0.5;
    for (int i = 0; i < uN && i < 8; i++) { vec4 b = uBox[i]; vec2 d = max(b.xy - q, q - b.zw); float e = max(d.x / uPx.x, d.y / uPx.y); vec2 m = min(q - b.xy, b.zw - q) / (b.zw - b.xy); float corner = step(min(m.x, 1.0), 0.28) * step(min(m.y, 1.0), 0.28); float line = smoothstep(1.7, 0.9, abs(e)); s = mix(s, vec3(0.16, 1.0, 0.34), line * mix(0.45, 1.0, corner)); }
    o = vec4(s * in_, 1.0);
}"""
    private val OVER = "#version 300 es\nprecision mediump float; in vec2 u; uniform sampler2D uTex; uniform float uA; out vec4 o; void main() { vec4 t = texture(uTex, vec2(u.x, 1.0 - u.y)); o = vec4(t.rgb, t.a) * uA; }"
    private var take: Program? = null; private var glass: Program? = null; private var over: Program? = null
    private fun rect(p: Program, x0: Float, y0: Float, x1: Float, y1: Float) { glUniform4f(p.loc("uRect"), x0, y0, x1, y1); glBindVertexArray(none); glDrawArrays(GL_TRIANGLE_STRIP, 0, 4) }
    /** what the city's pass has drawn for camera [i] is its new picture; [k] the exposure */
    fun took(i: Int, from: Target, k: Float, night: Float) {
        val s = shots[i]?.takeIf { it.w == from.w } ?: run { shots[i]?.release(); Target(from.w, from.h, false, false).also { shots[i] = it } }
        if (none == 0) none = IntArray(1).also { glGenVertexArrays(1, it, 0) }[0]; s.bind(); glDisable(GL_DEPTH_TEST); glDisable(GL_CULL_FACE); glDisable(GL_BLEND); val p = take ?: Program(EXPO, TAKE, "camTake").also { take = it }; p.use(); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, from.tex); p.i("uTex", 0); p.f("uK", k); p.f("uWant", 0.20f + (0.052f - 0.20f) * night); glBindVertexArray(none); glDrawArrays(GL_TRIANGLE_STRIP, 0, 4); live[i] = true; glBindVertexArray(0); age[i] = 0f; stamp[i]++; taken++
    }
    private val tags = HashMap<String, FloatArray>()
    /** a name in green, drawn once: texture, width, height */
    private fun tag(n: String): FloatArray = tags.getOrPut(n) { val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD); textSize = 30f; color = android.graphics.Color.rgb(40, 255, 90) }; val s = n.take(18); val w = p.measureText(s).toInt() + 14; val b = Bitmap.createBitmap(w, 38, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(android.graphics.Color.argb(150, 0, 14, 4)); c.drawText(s, 7f, 29f, p)
        val t = IntArray(1); glGenTextures(1, t, 0); glBindTexture(GL_TEXTURE_2D, t[0]); bitmapTex(GL_TEXTURE_2D, 0, b, 0); for (q in intArrayOf(GL_TEXTURE_MIN_FILTER, GL_TEXTURE_MAG_FILTER)) glTexParameteri(GL_TEXTURE_2D, q, GL_LINEAR); for (q in intArrayOf(GL_TEXTURE_WRAP_S, GL_TEXTURE_WRAP_T)) glTexParameteri(GL_TEXTURE_2D, q, GL_CLAMP_TO_EDGE); b.recycle(); floatArrayOf(t[0].toFloat(), w.toFloat(), 38f) }
    private val boxes = FloatArray(32); private val heat = FloatArray(16); private val HOT = 2000000
    /** camera [i] through its monitor into x0 y0 x1 y1 (0..1, from the lower left) of the bound target, which is [tw] x [th] */
    private fun monitor(i: Int, x0: Float, y0: Float, x1: Float, y1: Float, tw: Float, th: Float, night: Float) {
        val s = shots[i]; val p = glass ?: Program(VS, GLASS, "camGlass").also { glass = it }; p.use(); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, s?.tex ?: 0); p.i("uTex", 0); p.f("uHave", if (s != null && age[i] < 20f) 1f else 0f); p.f("uNight", night)
        // its time stands still between two pictures: that is what makes it look like one
        p.f("uT", (if (s != null) stamp[i] * 0.21f else t) % 600f); glUniform2f(p.loc("uPx"), 1f / ((x1 - x0) * tw), 1f / ((y1 - y0) * th)); val hot = seen[i].filter { it.shown && it.id >= HOT }.take(4); for ((k, q) in hot.withIndex()) q.r.copyInto(heat, k * 4); if (hot.isNotEmpty()) glUniform4fv(p.loc("uHot[0]"), hot.size, heat, 0); p.i("uM", hot.size); p.f("uHeat", if (i == 6 && thermal) 1f else 0f); p.f("uLamp", if (i == 6 && lamp && !thermal && flyName.startsWith("FALCO")) night else 0f); val l = seen[i].filter { it.shown && it.id < HOT && (it.id < NPC || it.id - NPC == marked) }.take(8); for ((k, q) in l.withIndex()) q.r.copyInto(boxes, k * 4); if (l.isNotEmpty()) glUniform4fv(p.loc("uBox[0]"), l.size, boxes, 0); p.i("uN", l.size); rect(p, x0, y0, x1, y1)
        if (l.isEmpty()) return; val o = over ?: Program(VS, OVER, "camOver").also { over = it }; val g = l.map { tag(it.name) }; o.use(); o.i("uTex", 0); o.f("uA", 1f); glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA); val hh = max(0.040f, 15f / ((y1 - y0) * th))
        for ((k, q) in l.withIndex()) { glBindTexture(GL_TEXTURE_2D, g[k][0].toInt()); val w = hh * g[k][1] / g[k][2] * ((y1 - y0) * th) / ((x1 - x0) * tw); val a = q.r[0].coerceAtMost(1f - w); val b = if (q.r[3] + hh < 0.93f) q.r[3] + 0.006f else q.r[1] - hh - 0.006f; rect(o, x0 + a * (x1 - x0), y0 + b * (y1 - y0), x0 + (a + w) * (x1 - x0), y0 + (b + hh) * (y1 - y0)) }; glDisable(GL_BLEND)
    }
    private var ink = 0; private var inkW = 0
    /** the writing of the wall, from its painter */
    fun writing(b: Bitmap) { if (ink != 0 && inkW == b.width) { glBindTexture(GL_TEXTURE_2D, ink); android.opengl.GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, b); return }; val t = IntArray(1); glGenTextures(1, t, 0); ink = t[0]; inkW = b.width; glBindTexture(GL_TEXTURE_2D, ink); bitmapTex(GL_TEXTURE_2D, 0, b, 0); for (q in intArrayOf(GL_TEXTURE_MIN_FILTER, GL_TEXTURE_MAG_FILTER)) glTexParameteri(GL_TEXTURE_2D, q, GL_LINEAR); for (q in intArrayOf(GL_TEXTURE_WRAP_S, GL_TEXTURE_WRAP_T)) glTexParameteri(GL_TEXTURE_2D, q, GL_CLAMP_TO_EDGE) }
    /** the large one in the writing that is up now: the pictures lie as that says */ var laid = 0; private var drawn = -1
    /** the wall as a picture for the room's screens: painted again only when one of the six has changed. Its texture */
    fun wallTex(night: Float): Int {
        answers(); val w = wall ?: Target(W, H, false, false).also { wall = it; glBindTexture(GL_TEXTURE_2D, it.tex); glGenerateMipmap(GL_TEXTURE_2D); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR) }
        val key = stamp.sum() * 2 + (t * 4f).toInt() * 64; if (key == drawn) return w.tex; drawn = key; if (none == 0) none = IntArray(1).also { glGenVertexArrays(1, it, 0) }[0]
        w.bind(); glDisable(GL_DEPTH_TEST); glDisable(GL_CULL_FACE); glDisable(GL_BLEND); glClearColor(0.012f, 0.016f, 0.024f, 1f); glClear(GL_COLOR_BUFFER_BIT); for (i in 0..5) { val c = cell(i, laid); monitor(i, c[0] / W, 1f - c[3] / H, c[2] / W, 1f - c[1] / H, W.toFloat(), H.toFloat(), night) }
        if (ink != 0) { val o = over ?: Program(VS, OVER, "camOver").also { over = it }; o.use(); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, ink); o.i("uTex", 0); o.f("uA", 1f); glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA); rect(o, 0f, 0f, 1f, 1f); glDisable(GL_BLEND) }
        glBindVertexArray(0); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, w.tex); glGenerateMipmap(GL_TEXTURE_2D); return w.tex
    }
    /** the wall, or the camera picked, over the whole screen instead of the room */
    fun full(sw: Int, sh: Int, night: Float, black: Float) {
        val tex = if (pick < 0) wallTex(night) else 0; answers(); glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, sw, sh); glDisable(GL_DEPTH_TEST); glDisable(GL_CULL_FACE); glDisable(GL_BLEND); glClearColor(0f, 0f, 0f, 1f); glClear(GL_COLOR_BUFFER_BIT); if (black > 0.98f) return; if (none == 0) none = IntArray(1).also { glGenVertexArrays(1, it, 0) }[0]
        val a = W.toFloat() / H; val s = sw.toFloat() / sh; val w = if (s > a) a / s else 1f; val h = if (s > a) 1f else s / a; val x0 = 0.5f - w / 2f; val y0 = 0.5f - h / 2f
        if (pick >= 0) monitor(pick, x0, y0, x0 + w, y0 + h, sw.toFloat(), sh.toFloat(), night)
        else { val o = over ?: Program(VS, OVER, "camOver").also { over = it }; o.use(); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, tex); o.i("uTex", 0); o.f("uA", 1f); rect(o, x0, y0 + h, x0 + w, y0) }
        glBindVertexArray(0); glEnable(GL_DEPTH_TEST)
    }
    /** nobody looks any more: everything back */
    fun release() {
        for (s in shots) s?.release(); shots.fill(null); wall?.release(); wall = null; scene?.release(); scene = null; mirror?.release(); mirror = null; for (l in seen) { for (q in l) if (q.query != 0) glDeleteQueries(1, intArrayOf(q.query), 0); l.clear() }
        val t = tags.values.map { it[0].toInt() } + ink; glDeleteTextures(t.size, t.toIntArray(), 0); tags.clear(); ink = 0; for (g in city.tiles.values) g.release(); city.tiles.clear(); city.shutdown(); pick = -1
    }
    /** the GL context went, and everything in it */
    fun lost() { shots.fill(null); wall = null; scene = null; mirror = null; seen.forEach { it.clear() }; tags.clear(); city.tiles.clear(); city.shutdown(); pick = -1 }
}
