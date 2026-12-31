// The inside of a police station (core/StationRoom): drawn instead of the city, like the workshops' halls (render/WorkshopScene). The rooms come from
// tools/blender/rooms with their light in one lightmap: rgb the lamps', alpha the day's, so that the hour only changes two numbers; the surfaces are 16 tiles in
// world metres, the printed things one sheet. On top: the floor's reflection (the rooms mirrored, at a third of the size), the highlights of the nearest lamps,
// the windows with the real city outside (a picture of it taken from there, seen in the right direction), what is alive on the screens, the clocks' hands.
// Read off the GL thread when you come near (prefetch), sent up in pieces (upload), freed when you go (release). Only the rooms one can see are drawn.
package com.blazebaal.venice.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class StationRoomScene(private val ctx: Context) {
    /** a room's light: how bright the lamps and the day are, eight bits each ([rg], [n] pixels a side: squared by the shader, so a coarser step shows as
     *  a patch in the dark), and beside it the lamps' tint alone, half as big and compressed (tools/textures/station.py). 2.5 bytes a pixel where there were 4 */
    private class Light(val n: Int, val rg: ByteBuffer, val tint: Etc.Data)
    private class Loaded(val id: String, val plan: StationPlan, val pics: List<Pair<String, Etc.Data>>, val parts: Map<String, FloatArray>, /** which light picture each piece reads */ val of: Map<String, Int>, val lights: List<Light>, val tiles: Etc.Data, val prints: Etc.Data, val meta: FloatArray, /** levels left out (a phone short of memory): the walls and the light ; the objects */ val drop: Int, val dropFine: Int) { val feed = MeshFeed(parts.values.toList()) }
    @Volatile private var loaded: Loaded? = null; @Volatile private var loading: String? = null
    var plan: StationPlan? = null; private set
    val ready get() = plan != null
    private val parts = HashMap<String, Mesh>(); private var lights = IntArray(0); private var tints = IntArray(0); private var of: Map<String, Int> = emptyMap(); private var tiles = 0; private var prints = 0; private var meta = FloatArray(64); private var prog: Program? = null; private var pane: Program? = null; private var blob: Program? = null; private var quad: Mesh? = null
    private val live = IntArray(10)
    /** the city seen from the windows: a picture and the matrix it was taken with */
    val outside = IntArray(StationPlan.VIEWS); val outVP = Array(StationPlan.VIEWS) { FloatArray(16) }; val outEye = Array(StationPlan.VIEWS) { FloatArray(3) }

    /** from where, and which way, the city is looked at through [w] by an eye at [e]: just outside the pane, where the look crosses it. x y z in the plan's frame */
    fun lookFrom(w: StationPlan.Window, e: FloatArray): FloatArray {
        val q = w.p; val cx = (q[0] + q[6]) / 2f; val cy = (q[1] + q[7]) / 2f; val cz = (q[2] + q[8]) / 2f; val nx = (q[4] - q[1]) * (q[11] - q[2]) - (q[5] - q[2]) * (q[10] - q[1]); val ny = (q[5] - q[2]) * (q[9] - q[0]) - (q[3] - q[0]) * (q[11] - q[2]); val nz = (q[3] - q[0]) * (q[10] - q[1]) - (q[4] - q[1]) * (q[9] - q[0]); val l = max(1e-5f, sqrt(nx * nx + ny * ny + nz * nz))
        // straight across from the eye to the pane, no further aside than the pane reaches
        var s = ((cx - e[0]) * nx + (cy - e[1]) * ny + (cz - e[2]) * nz) / l; val sg = if (s < 0f) -1f else 1f; s += sg * 0.35f; return floatArrayOf(e[0] + nx / l * s, e[1] + ny / l * s, e[2] + nz / l * s)
    }
    /** the pane of [w] as a plane, a step outside of it (past the wall it sits in), looking away from the eye [e]: nx ny nz d in the plan's frame */
    fun paneOf(w: StationPlan.Window, e: FloatArray): FloatArray {
        val q = w.p; var nx = (q[4] - q[1]) * (q[11] - q[2]) - (q[5] - q[2]) * (q[10] - q[1]); var ny = (q[5] - q[2]) * (q[9] - q[0]) - (q[3] - q[0]) * (q[11] - q[2]); var nz = (q[3] - q[0]) * (q[10] - q[1]) - (q[4] - q[1]) * (q[9] - q[0]); val l = sqrt(nx * nx + ny * ny + nz * nz); nx /= l; ny /= l; nz /= l
        val cx = (q[0] + q[6]) / 2f; val cy = (q[1] + q[7]) / 2f; val cz = (q[2] + q[8]) / 2f; if ((cx - e[0]) * nx + (cy - e[1]) * ny + (cz - e[2]) * nz < 0f) { nx = -nx; ny = -ny; nz = -nz }
        return floatArrayOf(nx, ny, nz, -(plan?.cityFrom(w, nx, ny, nz) ?: (cx * nx + cy * ny + cz * nz + 0.35f)))
    }
    /** picture [n] of the city has just been taken from [o] (the plan's frame) along [yaw], [pitch], [fov] degrees high, [asp] times as wide */
    fun look(n: Int, o: FloatArray, yaw: Float, pitch: Float, fov: Float, asp: Float) {
        for (i in 0..2) outEye[n][i] = o[i]; val c = cos(pitch); val v = Mat4.lookAt(o[0], o[1], o[2], o[0] + cos(yaw) * c, o[1] + sin(yaw) * c, o[2] + sin(pitch), 0f, 0f, 1f); Mat4.mul(Mat4.perspective(Math.toRadians(fov.toDouble()).toFloat(), asp, 0.1f, 400f), v, outVP[n])
    }
    /** the models' pictures at their full size (a phone with memory to spare) */ @Volatile var fine = true
    fun prefetch(id: String, hi: Boolean) {
        if (loading == id || plan?.id == id || loaded?.id == id) return; loading = id
        Thread {
            try {
                val dir = "jobs/station/"; val names = ctx.assets.list("jobs/station")!!; val m = HashMap<String, FloatArray>(); val of = HashMap<String, Int>()
                // the house itself (hq), then every room that came later (hq-operativa ..): each with a light picture of its own
                val sets = listOf(id) + names.filter { it.startsWith("$id-") && it.endsWith(".txt") }.map { it.dropLast(4) }.sorted(); val txt = sets.flatMap { s -> ctx.assets.open("$dir$s.txt").bufferedReader().readLines() }
                for ((i, s) in sets.withIndex()) for (n in names) if (n.startsWith("${s}_") && n.endsWith(".mesh")) readMeshFloats(ctx, dir + n)?.let { val k = n.substring(s.length + 1, n.length - 5); m[k] = it; of[k] = i }
                fun pic(n: String) = Etc.read(ctx, "$dir$n.etc") ?: throw java.io.IOException("$n.etc")
                fun light(s: String): Light {
                    val o = BitmapFactory.Options(); if (!hi) o.inSampleSize = 2; fun jpg(q: String) = ctx.assets.open("$dir${s}_$q.jpg").use { BitmapFactory.decodeStream(it, null, o) }!!
                    val a = jpg("lamp"); val n = a.width; val b = ByteArray(n * n * 2); val row = IntArray(n)
                    for (y in 0 until n) { a.getPixels(row, 0, n, 0, y, n, 1); for (x in 0 until n) { val c = row[x]; b[(y * n + x) * 2] = max((c shr 16) and 255, max((c shr 8) and 255, c and 255)).toByte() } }
                    a.recycle(); val d = jpg("day")
                    for (y in 0 until n) { d.getPixels(row, 0, n, 0, y, n, 1); for (x in 0 until n) b[(y * n + x) * 2 + 1] = row[x].toByte() }
                    d.recycle(); val g = ByteBuffer.allocateDirect(b.size).put(b); g.position(0); return Light(n, g, pic("${s}_tint"))
                }
                val lights = sets.map { light(it) }; val mt = FloatArray(64); ctx.assets.open("${dir}rooms.txt").bufferedReader().readLines().forEach { l -> val p = l.split(' '); if (p.size >= 5) { val i = p[0].toInt(); for (k in 0..3) mt[i * 4 + k] = p[1 + k].toFloat() } }
                val plan_ = StationPlan(id, txt); val pics = ArrayList<Pair<String, Etc.Data>>()
                for (n in plan_.props.map { it.name }.distinct()) { for (q in arrayOf("", "_far")) try { readMeshFloats(ctx, "${dir}props/$n$q.mesh")?.let { m["p:$n$q"] = it } } catch (_: Exception) {}; pics.add(n to pic("props/$n")) }
                loaded = Loaded(id, plan_, pics, m, of, lights, pic("rooms"), pic("prints"), mt, if (hi) 0 else 1, if (fine) 0 else 1)
            } catch (e: Throwable) { android.util.Log.e("Venice", "station load", e) } finally { loading = null }
        }.apply { name = "station-load"; priority = Thread.MIN_PRIORITY + 1 }.start()
    }
    private var stage = 0
    /** 0..1, for the loading screen: read from the APK, then piece by piece onto the GPU */
    val progress: Float get() { if (ready) return 1f; val l = loaded ?: return if (loading != null) 0.15f else 0f; return 0.4f + 0.3f * l.feed.progress + 0.3f * (stage / (4f + l.lights.size + l.pics.size)).coerceAtMost(1f) }
    /** GL thread, once a frame while it isn't ready: a piece at a time. True when it can be drawn */
    fun upload(): Boolean {
        val l = loaded ?: return ready
        if (!l.feed.step(2_500_000L)) return false
        // the pictures: one a frame
        when (val q = stage++) {
            0 -> { drop(); return false }
            1 -> { tiles = sheet(l.tiles, l.drop); return false }
            in 3 until 3 + l.lights.size -> {
                val e = l.lights[q - 3]; val t = IntArray(1); glGenTextures(1, t, 0); lights += t[0]; glBindTexture(GL_TEXTURE_2D, t[0])
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RG8, e.n, e.n, 0, GL_RG, GL_UNSIGNED_BYTE, e.rg); par(GL_LINEAR, false); tints += sheet(e.tint, l.drop, 1); return false }
            2 -> { prints = sheet(l.prints, l.drop); return false }
            in 3 + l.lights.size until 3 + l.lights.size + l.pics.size -> { val (n, b) = l.pics[q - 3 - l.lights.size]; stuff[n] = sheet(b, l.dropFine); return false }
        }
        stage = 0; for ((k, v) in l.parts) l.feed.take(v)?.let { parts[k] = it }; meta = l.meta; of = l.of; plan = l.plan; loaded = null; return true
    }
    private fun par(min: Int, rep: Boolean) { glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, min); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR); val w = if (rep) GL_REPEAT else GL_CLAMP_TO_EDGE; glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, w); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, w) }
    /** a compressed picture (tools/textures/station.py) from its level [drop] on, [most] levels of it: a quarter of the memory, and handed over in one frame
     *  where sixteen megabytes of plain pixels made the picture stick on the way in */
    private fun sheet(e: Etc.Data, drop: Int, most: Int = 99): Int {
        val t = IntArray(1); glGenTextures(1, t, 0); glBindTexture(GL_TEXTURE_2D, t[0]); val from = min(drop, e.levels.size - 1); val n = min(most, e.levels.size - from)
        for (k in 0 until n) { val b = e.levels[from + k]; b.position(0); glCompressedTexImage2D(GL_TEXTURE_2D, k, e.format, max(1, e.w shr (from + k)), max(1, e.h shr (from + k)), 0, b.capacity(), b) }
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, n - 1); par(if (n > 1) GL_LINEAR_MIPMAP_LINEAR else GL_LINEAR, false); return t[0]
    }
    private fun tex(b: Bitmap, old: Int = 0): Int {
        val w = b.width; val h = b.height; val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h); val o = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder()); val i = o.asIntBuffer(); for (k in px.indices) { val c = px[k]; px[k] = (c and 0xff00ff00.toInt()) or ((c shr 16) and 255) or ((c and 255) shl 16) }; i.put(px)
        val t = intArrayOf(old); if (old == 0) glGenTextures(1, t, 0); glBindTexture(GL_TEXTURE_2D, t[0]); glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, o); par(GL_LINEAR_MIPMAP_LINEAR, false); glGenerateMipmap(GL_TEXTURE_2D); return t[0]
    }
    /** a live picture (GL thread): 1 the queue's number, 2 the big map, 3.. the monitors */
    fun show(n: Int, b: Bitmap) {
        // the same picture again: only its pixels change
        if (live[n] != 0 && liveW[n] == b.width && liveH[n] == b.height) { glBindTexture(GL_TEXTURE_2D, live[n]); android.opengl.GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, b); glGenerateMipmap(GL_TEXTURE_2D) }
        else { live[n] = tex(b, live[n]); liveW[n] = b.width; liveH[n] = b.height }
    }
    /** a live picture that somebody else keeps */ fun live(n: Int, t: Int) { lent[n] = t }
    private val lent = IntArray(10)
    private val liveW = IntArray(10); private val liveH = IntArray(10); /** seconds, for what turns by itself */ var spin = 0f
    private fun drop() { for (m in sheets.values) m.release(); sheets.clear(); for (m in parts.values) m.release(); parts.clear(); plan = null; val t = intArrayOf(tiles, prints) + lights + tints + live + stuff.values.toIntArray(); stuff.clear(); glDeleteTextures(t.size, t, 0); lights = IntArray(0); tints = IntArray(0); tiles = 0; prints = 0; live.fill(0); lent.fill(0) }
    fun release() { loaded?.feed?.drop(); loaded = null; stage = 0; drop(); refl?.release(); refl = null; silverT?.release(); silverT = null }
    /** the GL context went */
    fun lost() { loaded?.feed?.forget(); stage = 0; parts.clear(); stuff.clear(); lent.fill(0); plan = null; lights = IntArray(0); tints = IntArray(0); tiles = 0; prints = 0; live.fill(0); prog = null; pane = null; blob = null; quad = null; refl = null; silverT = null; silverP = null; sheets.clear(); outside.fill(0) }

    // ---------------------------------------------------------------- shaders
    private val VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aN; layout(location=2) in vec2 aUv; layout(location=3) in vec4 aA;
uniform mat4 uVP; uniform mat4 uM; out vec3 vW; out vec3 vN; out vec3 vT; out vec2 vUv; flat out float vC; out vec3 vA;
void main() { vec4 w = uM * vec4(aP, 1.0); vW = w.xyz; vN = mat3(uM) * aN; vT = aP; vUv = aUv; vC = aA.x; vA = aA.yzw; gl_Position = uVP * w; }"""
    private val FS = """#version 300 es
precision highp float;
in vec3 vW; in vec3 vN; in vec3 vT; in vec2 vUv; flat in float vC; in vec3 vA;
uniform vec3 uCam; uniform float uOut; uniform vec3 uDay; uniform float uLamp; uniform float uDark; uniform float uMirror; uniform float uHasRefl; uniform vec2 uScreen; uniform float uAlpha; uniform vec4 uProbe;
uniform sampler2D uLight; uniform sampler2D uTint; uniform sampler2D uTiles; uniform sampler2D uPrints; uniform sampler2D uRefl; uniform sampler2D uLive;
uniform vec4 uMeta[16]; uniform vec4 uCube[6]; uniform vec4 uL[8]; uniform vec3 uLC[8];
out vec4 o;
void main() {
    if (uMirror > 0.5 && vW.z < 0.001) discard;
    vec3 n = normalize(vN); if (!gl_FrontFacing) n = -n;
    vec3 v = normalize(uCam - vW); float c = vC;
    vec3 own = vec3(0.0); bool model = c > 79.5;
    if (!model && c > 69.5) { o = vec4(pow(vA, vec3(2.2)) * mix(0.10, 2.6, uLamp) * uOut, 1.0); return; }
    if (!model && c > 59.5) { vec3 s = pow(texture(uLive, vUv).rgb, vec3(2.2)); float f = 0.05 + 0.95 * pow(1.0 - abs(dot(n, v)), 5.0); o = vec4((s * vA.x * 1.15 + 0.03 * f) * uOut, 1.0); return; }
    if (!model && c > 49.5) { vec3 s = pow(texture(uPrints, vUv).rgb, vec3(2.2)); o = vec4(s * vA.x * mix(1.0, uDark, vA.y) * 1.1 * uOut, 1.0); return; }
    vec2 lu = vUv; vec3 base; float gloss; bool print = !model && c > 39.5;
    if (model) { vec4 s = texture(uLive, vUv); if (s.a < 0.28) discard; base = pow(s.rgb, vec3(2.2)); gloss = clamp((s.a - 0.5) * 2.0, 0.0, 0.92); vec3 q = n * n; vec4 e = q.x * uCube[n.x > 0.0 ? 0 : 1] + q.y * uCube[n.y > 0.0 ? 2 : 3] + q.z * uCube[n.z > 0.0 ? 4 : 5]; own = (e.rgb * uLamp + e.a * uDay) * vA.x; }
    else if (print) { base = pow(texture(uPrints, vUv).rgb, vec3(2.2)); gloss = (c - 40.0) / 0.9; lu = vA.xy; }
    else if (c > 9.5) {
        float tf = floor(c - 10.0 + 0.001); gloss = fract(c) / 0.9; int t = int(tf);
        // (which way it lies is settled with a lean, and the slopes come before it: on a bevel of 45 degrees neighbouring pixels chose differently)
        vec3 an = abs(n) * vec3(1.02, 1.0, 1.05); int ax = an.z > max(an.x, an.y) ? 2 : an.x > an.y ? 0 : 1; vec3 tX = dFdx(vT) / uMeta[t].x, tY = dFdy(vT) / uMeta[t].x;
        vec2 q = (ax == 2 ? vT.xy : ax == 0 ? vT.yz : vT.xz) / uMeta[t].x, qx = ax == 2 ? tX.xy : ax == 0 ? tX.yz : tX.xz, qy = ax == 2 ? tY.xy : ax == 0 ? tY.yz : tY.xz;
        vec2 org = vec2(mod(tf, 4.0), floor(tf / 4.0)) * 0.25; float inner = 0.25 * 30.0 / 32.0;
        vec3 tx = textureGrad(uTiles, org + 0.25 / 32.0 + fract(q) * inner, qx * inner, qy * inner).rgb;
        base = pow(vA, vec3(2.2)) * clamp(pow(tx, vec3(2.2)) / max(uMeta[t].yzw, vec3(0.02)), 0.0, 3.0);
        // the grain catches the light: the picture's own brightness as a height
        float h = dot(tx, vec3(0.4)); vec3 px = dFdx(vW), py = dFdy(vW); vec3 g = (cross(py, n) * dFdx(h) + cross(n, px) * dFdy(h)); float det = dot(px, cross(py, n)); float fade = exp(-length(uCam - vW) * 0.45);
        if (gloss < 0.5 && t != 2) n = normalize(n - g * sign(det) / max(abs(det), 1e-7) * 0.0022 * fade);
    } else { gloss = clamp(-1.0 - c, 0.0, 0.95); base = pow(vA, vec3(2.2)); }
    vec2 l = texture(uLight, lu).rg; vec3 lt = texture(uTint, lu).rgb * l.r; vec3 lamp = lt * lt * 4.0 * uLamp; vec3 day = l.g * l.g * 4.0 * uDay; vec3 E = model ? own : uProbe.w > 0.5 ? uProbe.rgb : lamp + day;
    vec3 col = base * E;
    if (gloss > 0.04) {
        float nv = max(0.0, dot(n, v)); float fr = 0.035 + 0.965 * pow(1.0 - nv, 5.0); vec3 r = reflect(-v, n); float pw = mix(12.0, 420.0, gloss * gloss); vec3 sp = vec3(0.0);
        for (int i = 0; i < 8; i++) { vec3 L = uL[i].xyz - vW; float d = length(L); L /= d; float wide = pw / (1.0 + pw * uL[i].w * uL[i].w / (d * d) * 0.35); sp += uLC[i] * pow(max(0.0, dot(r, L)), wide) * min(1.0, wide / pw * 6.0) * smoothstep(0.0, 0.25, dot(n, L)) * smoothstep(9.0, 2.0, d); }
        col += sp * gloss * gloss * mix(0.10, 0.9, fr) * (model ? vA.x * vA.x : 1.0);
        // what a shine mirrors: the floor the rooms themselves, the rest the room's own light, brighter above
        if (uHasRefl > 0.5 && n.z > 0.9 && abs(vW.z) < 0.03) { vec2 s = gl_FragCoord.xy / uScreen; float b = (1.0 - gloss) * 0.020 + 0.0016; vec3 q = vec3(0.0); for (int i = 0; i < 5; i++) { float a = float(i) * 2.4; q += texture(uRefl, vec2(s.x, 1.0 - s.y) + vec2(cos(a), sin(a)) * b * sqrt(float(i)) * 0.8).rgb; } col += q / 5.0 / max(uOut, 0.01) * mix(0.10, 1.0, fr) * gloss; }
        else col += (E * mix(0.35, 1.25, smoothstep(-0.2, 0.9, r.z)) * 0.5) * fr * gloss;
    }
    o = vec4(col * uOut, uAlpha);
}"""
    private val PANE = """#version 300 es
precision highp float;
in vec3 vW; in vec3 vN; in vec3 vT; in vec2 vUv; flat in float vC; in vec3 vA;
uniform vec3 uCam; uniform float uOut; uniform sampler2D uOutside; uniform mat4 uOutVP; uniform float uGround; uniform float uHas; uniform vec3 uSky; uniform float uRoom; uniform float uMirror;
out vec4 o;
void main() {
    vec3 d = normalize(vW - uCam); vec3 c;
    // what one sees in this direction: the ground out there where the look meets it, or something 40 m off; found again in the picture taken from uOutEye
    float t = 40.0; if (d.z < -0.001) t = min(t, max(0.2, (uGround - uCam.z) / d.z)); vec4 q = uOutVP * vec4(uCam + d * t, 1.0); vec2 s = q.xy / max(q.w, 0.001) * 0.5 + 0.5; bool in_ = uHas > 0.5 && q.w > 0.0;
    c = in_ ? texture(uOutside, clamp(s, 0.004, 0.996)).rgb : mix(uSky * 0.35, uSky, smoothstep(-0.15, 0.25, d.z)) * uOut;
    float f = 0.04 + 0.5 * pow(1.0 - abs(dot(normalize(vN), d)), 4.0); c += vec3(0.9, 0.85, 0.75) * uRoom * f * uOut * 0.35;
    o = vec4(c, 1.0);
}"""
    private val GLASS = """#version 300 es
precision highp float;
in vec3 vW; in vec3 vN; in vec3 vT; in vec2 vUv; flat in float vC; in vec3 vA; uniform vec3 uCam; uniform float uOut; uniform float uRoom; out vec4 o;
void main() { vec3 v = normalize(uCam - vW); float f = 0.05 + 0.75 * pow(1.0 - abs(dot(normalize(vN), v)), 4.0); float frost = vA.x > 0.8 ? 0.5 : 0.0; o = vec4(vA * vA * uRoom * uOut * 0.55, min(0.92, f * 0.8 + 0.05 + frost)); }"""
    private var glassP: Program? = null
    private val BLOB_FS = """#version 300 es
precision mediump float; in vec3 vW; in vec3 vN; in vec3 vT; in vec2 vUv; flat in float vC; in vec3 vA; out vec4 o;
void main() { float r = length(vUv); o = vec4(0.0, 0.0, 0.0, vA.x * pow(max(0.0, 1.0 - r), 1.6)); }"""
    private fun programs() { if (prog == null) { prog = Program(VS, FS, "station"); pane = Program(VS, PANE, "stationPane"); glassP = Program(VS, GLASS, "stationGlass"); blob = Program(VS, BLOB_FS, "stationBlob") } }

    // ---------------------------------------------------------------- the picture
    class Frame { val eye = FloatArray(3); var yaw = 0f; var pitch = 0f; /** vertical, degrees */ var fov = 62f; /** the day's light through the windows */ val day = floatArrayOf(1f, 1f, 1f); val sky = floatArrayOf(0.6f, 0.75f, 0.95f); /** the lamps, 0..1 */ var lamp = 1f; /** the time, hours */ var hour = 10f; var seconds = 0f; var reflect = true
        /** who is in there: x, y, how big the shadow under them */ var shadows: List<FloatArray> = emptyList() }
    private var refl: Target? = null; private val proj = FloatArray(16); private val view = FloatArray(16); private val vp = FloatArray(16); private val mv = FloatArray(16); private val id = FloatArray(16).also { for (i in 0..3) it[i * 5] = 1f }; private val m4 = FloatArray(16)
    val lastVP get() = vp
    /** which of the things that come and go are there (item_NAME), and how far what is hinged stands open, radians (hinge_NAME) */
    var have: (String) -> Boolean = { false }; var swing: (String) -> Float = { 0f }
    private fun loose(q: Program, p: StationPlan, from: StationPlan.Room?) {
        for (k in p.spots) { val item = k.kind.startsWith("item_"); if (!item && !k.kind.startsWith("hinge_")) continue; val v = parts[k.kind] ?: continue; val rm = p.roomAt(k.x, k.y, 0.5f); if (from != null && (rm == null || !p.sees(from, rm)) || item && !have(k.kind)) continue
            lit(k.kind); if (item) { q.mat4("uM", id); v.draw() } else { val a = swing(k.kind); val c = cos(a); val s = sin(a); m4.fill(0f); m4[0] = c; m4[1] = s; m4[4] = -s; m4[5] = c; m4[10] = 1f; m4[15] = 1f; m4[12] = k.x - c * k.x + s * k.y; m4[13] = k.y - s * k.x - c * k.y; q.mat4("uM", m4); v.draw() } }
        q.mat4("uM", id)
    }
    /** the bound target is [w] x [h]. [people]: draws whoever is there with this matrix */
    fun draw(target: Target, outK: Float, f: Frame, people: (FloatArray, FloatArray, Boolean) -> Unit) {
        val p = plan ?: return; programs(); val w = target.w; val h = target.h
        val c = cos(f.yaw) * cos(f.pitch); val s = sin(f.yaw) * cos(f.pitch); val u = sin(f.pitch); val e = f.eye
        Mat4.perspective(Math.toRadians(f.fov.toDouble()).toFloat(), w.toFloat() / h, 0.05f, 80f, proj); Mat4.lookAt(e[0], e[1], e[2], e[0] + c, e[1] + s, e[2] + u, 0f, 0f, 1f, view); Mat4.mul(proj, view, vp)
        val from = p.roomAt(e[0], e[1], 0.3f)
        glDisable(GL_BLEND); glEnable(GL_DEPTH_TEST); glDepthMask(true)
        if (f.reflect) {
            val rw = max(64, w / 3); val rh = max(64, h / 3); val r = refl?.takeIf { it.w == rw && it.h == rh } ?: run { refl?.release(); Target(rw, rh, target.isHdr, true).also { refl = it } }
            r.bind(); glClearColor(0f, 0f, 0f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            Mat4.lookAt(e[0], e[1], -e[2], e[0] + c, e[1] + s, -e[2] - u, 0f, 0f, 1f, view); Mat4.mul(proj, view, mv); val me = floatArrayOf(e[0], e[1], -e[2])
            all(p, from, mv, me, f, outK, true, rw, rh); people(mv, me, true)
        }
        val glass = looking(p, from, e, f, w, h, outK, target.isHdr, people)
        target.bind(); glClearColor(0f, 0f, 0f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        all(p, from, vp, e, f, outK, false, w, h); if (glass != null) for (k in p.spots) if (k.kind == "mirror" && abs(cos(k.a - glass.a) - 1f) < 1e-3f && abs((k.x - glass.x) * cos(glass.a) + (k.y - glass.y) * sin(glass.a)) < 0.01f) silver(k, vp, e, outK, w, h); shades(f, vp); people(vp, e, false); panes(p, from, vp, e, f, outK)
    }
    // ---- the real models: each kind once, with a picture of its own; the small version from a few steps away
    private val stuff = HashMap<String, Int>()
    private fun models(q: Program, p: StationPlan, from: StationPlan.Room?, e: FloatArray) {
        for (k in p.props) {
            val t = stuff[k.name] ?: continue; if (k.tag != "-" && !have(k.tag)) continue; if (from != null && !p.sees(from, p.nearest(k.x, k.y))) continue; val d = hypot(k.x - e[0], k.y - e[1])
            val v = (if (d > 4.5f) parts["p:${k.name}_far"] else null) ?: parts["p:${k.name}"] ?: continue; q.mat4("uM", k.m); glUniform4fv(q.loc("uCube[0]"), 6, k.cube, 0); bind(4, t); v.draw()
        }
        q.mat4("uM", id); bind(4, live[1])
    }
    // ---- mirrors: the room once more, from behind the glass (one at a time: the nearest you look into)
    private var silverT: Target? = null; private var silverP: Program? = null; private val sp = FloatArray(16); private val sv = FloatArray(16); private val sm = FloatArray(16); private val pane4 = FloatArray(4)
    private fun looking(p: StationPlan, from: StationPlan.Room?, e: FloatArray, f: Frame, w: Int, h: Int, outK: Float, hdr: Boolean, people: (FloatArray, FloatArray, Boolean) -> Unit): StationPlan.Spot? {
        var best: StationPlan.Spot? = null; var bd = 7f
        for (k in p.spots) { if (k.kind != "mirror") continue; val nx = cos(k.a); val ny = sin(k.a); val dx = e[0] - k.x; val dy = e[1] - k.y; val out = dx * nx + dy * ny; if (out < 0.02f) continue; val rm = p.roomAt(k.x + nx * 0.2f, k.y + ny * 0.2f, 0.3f); if (from != null && (rm == null || !p.sees(from, rm))) continue
            val d = hypot(dx, dy); val hw = (k.kv["w"] ?: 1f) / 2f; var seen = d < 1.2f; for (s in -1..1) { val ax = k.x - ny * hw * s - e[0]; val ay = k.y + nx * hw * s - e[1]; if ((ax * cos(f.yaw) + ay * sin(f.yaw)) / max(0.05f, hypot(ax, ay)) > 0.62f) seen = true }; if (seen && d < bd) { bd = d; best = k } }
        val k = best ?: return null; val nx = cos(k.a); val ny = sin(k.a); val o = (e[0] - k.x) * nx + (e[1] - k.y) * ny; val c = cos(f.yaw) * cos(f.pitch); val s = sin(f.yaw) * cos(f.pitch); val u = sin(f.pitch); val q = c * nx + s * ny; val me = floatArrayOf(e[0] - 2f * o * nx, e[1] - 2f * o * ny, e[2])
        val rw = max(96, w / 2); val rh = max(54, h / 2); val t = silverT?.takeIf { it.w == rw && it.h == rh } ?: run { silverT?.release(); Target(rw, rh, hdr, true).also { silverT = it } }
        t.bind(); glClearColor(0f, 0f, 0f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT); Mat4.perspective(Math.toRadians(f.fov.toDouble()).toFloat(), w.toFloat() / h, 0.05f, 60f, sp); Mat4.lookAt(me[0], me[1], me[2], me[0] + c - 2f * q * nx, me[1] + s - 2f * q * ny, me[2] + u, 0f, 0f, 1f, sv)
        pane4[0] = nx; pane4[1] = ny; pane4[2] = 0f; pane4[3] = -(k.x * nx + k.y * ny) - 0.004f; Mat4.oblique(sp, sv, pane4); Mat4.mul(sp, sv, sm); all(p, p.roomAt(k.x + nx * 0.2f, k.y + ny * 0.2f, 0.3f), sm, me, f, outK, true, rw, rh, false); people(sm, me, true); return k
    }
    private val SILVER = """#version 300 es
precision highp float; in vec3 vW; in vec3 vN; in vec3 vT; in vec2 vUv; flat in float vC; in vec3 vA; uniform sampler2D uLive; uniform vec2 uScreen; uniform float uDim; uniform vec3 uCam; out vec4 o;
void main() { vec2 s = gl_FragCoord.xy / uScreen; s.x = 1.0 - s.x; vec2 e = min(vUv, 1.0 - vUv) * vA.xy; float rim = 1.0 - smoothstep(0.0, 0.012, min(e.x, e.y)); vec3 c = texture(uLive, s).rgb; o = vec4(c * vec3(0.90, 0.935, 0.92) * uDim + rim * c * 0.12, 1.0); }"""
    private val sheets = HashMap<StationPlan.Spot, Mesh>()
    private fun silver(k: StationPlan.Spot, m: FloatArray, e: FloatArray, outK: Float, w: Int, h: Int) {
        val v = sheets.getOrPut(k) { val hw = (k.kv["w"] ?: 1f) / 2f; val hh = k.kv["h"] ?: 1f; val nx = cos(k.a); val ny = sin(k.a); val a = FloatArray(72); for ((i, c) in floatArrayOf(-1f, 0f, 1f, 0f, 1f, 1f, -1f, 0f, 1f, 1f, -1f, 1f).toList().chunked(2).withIndex()) { a[i * 12] = k.x - ny * hw * c[0] + nx * 0.002f; a[i * 12 + 1] = k.y + nx * hw * c[0] + ny * 0.002f; a[i * 12 + 2] = k.z + hh * c[1]; a[i * 12 + 3] = nx; a[i * 12 + 4] = ny; a[i * 12 + 6] = c[0] * 0.5f + 0.5f; a[i * 12 + 7] = c[1]; a[i * 12 + 9] = hw * 2f; a[i * 12 + 10] = hh }; Mesh(a) }
        val q = silverP ?: Program(VS, SILVER, "stationMirror").also { silverP = it }; common(q, m, e, outK); bind(4, silverT!!.tex); q.i("uLive", 4); glUniform2f(q.loc("uScreen"), w.toFloat(), h.toFloat()); q.f("uDim", if ((k.kv["dark"] ?: 0f) > 0.5f) 0.62f else 0.95f); v.draw(); glActiveTexture(GL_TEXTURE0)
    }
    private val near = FloatArray(32); private val nearC = FloatArray(24)
    private fun common(q: Program, m: FloatArray, cam: FloatArray, outK: Float) { q.use(); q.mat4("uVP", m); q.mat4("uM", id); q.vec3("uCam", cam[0], cam[1], cam[2]); q.f("uOut", outK) }
    private fun all(p: StationPlan, from: StationPlan.Room?, m: FloatArray, cam: FloatArray, f: Frame, outK: Float, mirror: Boolean, w: Int, h: Int, under: Boolean = mirror) {
        val q = prog!!; common(q, m, cam, outK); q.vec3("uDay", f.day[0], f.day[1], f.day[2]); q.f("uLamp", f.lamp); q.f("uDark", 1f - min(1f, f.day[1])); q.f("uMirror", if (under) 1f else 0f); q.f("uAlpha", 1f); glUniform4f(q.loc("uProbe"), 0f, 0f, 0f, 0f); val r = refl; q.f("uHasRefl", if (!mirror && f.reflect && r != null) 1f else 0f); glUniform2f(q.loc("uScreen"), w.toFloat(), h.toFloat())
        glUniform4fv(q.loc("uMeta[0]"), 16, meta, 0)
        val l = p.lamps.sortedBy { val dx = it[0] - f.eye[0] - cos(f.yaw) * 1.5f; val dy = it[1] - f.eye[1] - sin(f.yaw) * 1.5f; dx * dx + dy * dy }; for (i in 0..7) { val a = l.getOrNull(i); if (a == null) { near[i * 4 + 2] = -99f; for (k in 0..2) nearC[i * 3 + k] = 0f } else { near[i * 4] = a[0]; near[i * 4 + 1] = a[1]; near[i * 4 + 2] = a[2]; near[i * 4 + 3] = a[3]; val k = f.lamp * (0.5f + a[4] * 0.016f); nearC[i * 3] = k; nearC[i * 3 + 1] = k * 0.94f; nearC[i * 3 + 2] = k * 0.84f } }
        // the two brightest windows too, by day
        for (i in 0 until min(2, p.windows.size)) { val a = p.windows.filter { p.sees(from, p.roomOf(it)) }.sortedBy { hypot(it.p[0] - f.eye[0], it.p[1] - f.eye[1]) }.getOrNull(i)?.p ?: continue; val j = 6 + i; near[j * 4] = (a[0] + a[6]) / 2f; near[j * 4 + 1] = (a[1] + a[7]) / 2f; near[j * 4 + 2] = (a[2] + a[8]) / 2f; near[j * 4 + 3] = abs(a[8] - a[2]) * 0.6f; for (k in 0..2) nearC[j * 3 + k] = f.day[k] * 0.9f }
        glUniform4fv(q.loc("uL[0]"), 8, near, 0); glUniform3fv(q.loc("uLC[0]"), 8, nearC, 0)
        q.i("uLight", 0); q.i("uTint", 5); bind(1, tiles); q.i("uTiles", 1); bind(2, prints); q.i("uPrints", 2); bind(3, if (!mirror && r != null) r.tex else 0); q.i("uRefl", 3); q.i("uLive", 4); bind(4, live[1])
        for (rm in p.rooms) if (p.sees(from, rm)) { lit(rm.name); parts[rm.name]?.draw() }
        for ((k, v) in parts) if (k.startsWith("live_")) { val n = k.substringAfterLast('_').toInt(); val rm = k.substring(5, k.length - 2); val pic = if (lent[n] != 0) lent[n] else live[n]; if (pic != 0 && (from == null || p.rooms.firstOrNull { it.name == rm }?.let { p.sees(from, it) } == true)) { bind(4, pic); v.draw() } }
        for (d in p.doors) if (seen(p, from, d)) { leaf(d); q.mat4("uM", m4); lit("door_${d.name}"); parts["door_${d.name}"]?.draw() }
        loose(q, p, from)
        for (k in p.spots) if (k.kind == "fan" && (from == null || p.roomAt(k.x, k.y)?.let { p.sees(from, it) } == true)) for ((n, v) in parts) if (n.startsWith("spin_")) { val a = spin * 5.2f; val ca = cos(a); val sa = sin(a); m4.fill(0f); m4[0] = ca; m4[1] = sa; m4[4] = -sa; m4[5] = ca; m4[10] = 1f; m4[15] = 1f; m4[12] = k.x - ca * k.x + sa * k.y; m4[13] = k.y - sa * k.x - ca * k.y; q.mat4("uM", m4); lit(n); v.draw() }
        models(q, p, from, f.eye)
        for (k in p.spots) if (k.kind == "clock" && (from == null || from.has(k.x, k.y, 0.2f))) hands(q, k, f); q.mat4("uM", id)
        glActiveTexture(GL_TEXTURE0)
    }
    private fun lit(part: String) { val i = of[part] ?: 0; bind(5, tints.getOrElse(i) { 0 }); bind(0, lights.getOrElse(i) { 0 }) }
    private fun bind(u: Int, t: Int) { glActiveTexture(GL_TEXTURE0 + u); glBindTexture(GL_TEXTURE_2D, t) }
    private fun seen(p: StationPlan, from: StationPlan.Room?, d: StationPlan.Door) = from == null || d.rooms.any { it != null && p.sees(from, it) } || d.main && from === p.rooms[0]
    private fun leaf(d: StationPlan.Door) { val c = cos(d.turn); val s = sin(d.turn); m4.fill(0f); m4[0] = c; m4[1] = s; m4[4] = -s; m4[5] = c; m4[10] = 1f; m4[15] = 1f; m4[12] = d.x - c * d.x + s * d.y; m4[13] = d.y - s * d.x - c * d.y }
    private var rod: Mesh? = null
    private fun hands(q: Program, k: StationPlan.Spot, f: Frame) {
        val b = rod ?: Mesh(FloatArray(6 * 12).also { a -> val P = floatArrayOf(-.5f, 0f, -.12f, .5f, 0f, -.12f, .5f, 0f, 1f, -.5f, 0f, -.12f, .5f, 0f, 1f, -.5f, 0f, 1f); for (i in 0..5) { a[i * 12] = P[i * 3]; a[i * 12 + 1] = P[i * 3 + 1]; a[i * 12 + 2] = P[i * 3 + 2]; a[i * 12 + 4] = 1f; a[i * 12 + 8] = 70f } }).also { rod = it }
        val r = k.kv["r"] ?: 0.17f; val hx = cos(k.a - PI.toFloat() / 2f); val hy = sin(k.a - PI.toFloat() / 2f); val nx = cos(k.a); val ny = sin(k.a)
        for (i in 0..2) { val t = when (i) { 0 -> f.hour / 12f; 1 -> f.hour % 1f; else -> floor(f.seconds) / 60f } * 2f * PI.toFloat(); val len = r * floatArrayOf(.52f, .80f, .84f)[i]; val wd = floatArrayOf(.016f, .011f, .004f)[i]; val c = cos(t); val s = sin(t); val o = 0.001f + 0.0015f * i
            // the dial's right, seen from in front, is -hx
            val rx = -hx; val ry = -hy; m4.fill(0f); m4[0] = rx * c * wd; m4[1] = ry * c * wd; m4[2] = -s * wd; m4[4] = nx; m4[5] = ny; m4[8] = rx * s * len; m4[9] = ry * s * len; m4[10] = c * len; m4[12] = k.x + nx * o; m4[13] = k.y + ny * o; m4[14] = k.z; m4[15] = 1f; q.mat4("uM", m4); b.draw() }
    }
    /** something in somebody's hand, lit by [e]: the last all() has set the rest */
    fun prop(name: String, vpm: FloatArray, cam: FloatArray, outK: Float, m: FloatArray, e: FloatArray) { val h = parts[name] ?: return; val q = prog!!; common(q, vpm, cam, outK); q.f("uHasRefl", 0f); glUniform4f(q.loc("uProbe"), e[0], e[1], e[2], 1f); q.mat4("uM", m); bind(1, tiles); bind(2, prints); h.draw(); q.mat4("uM", id); glUniform4f(q.loc("uProbe"), 0f, 0f, 0f, 0f); glActiveTexture(GL_TEXTURE0) }
    private fun shades(f: Frame, m: FloatArray) {
        if (f.shadows.isEmpty()) return
        val b = quad ?: Mesh(FloatArray(6 * 12).also { a -> val P = floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f); for (i in 0..5) { a[i * 12] = P[i * 2]; a[i * 12 + 1] = P[i * 2 + 1]; a[i * 12 + 5] = 1f; a[i * 12 + 6] = P[i * 2]; a[i * 12 + 7] = P[i * 2 + 1]; a[i * 12 + 9] = 0.55f } }).also { quad = it }
        val q = blob!!; q.use(); q.mat4("uVP", m); glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        for (s in f.shadows) { m4.fill(0f); m4[0] = s[2]; m4[5] = s[2]; m4[10] = 1f; m4[12] = s[0]; m4[13] = s[1]; m4[14] = (s.getOrNull(3) ?: 0f) + 0.006f; m4[15] = 1f; q.mat4("uM", m4); b.draw() }
        glDepthMask(true); glDisable(GL_BLEND)
    }
    private val paneM = HashMap<StationPlan.Window, Mesh>()
    private fun panes(p: StationPlan, from: StationPlan.Room?, m: FloatArray, cam: FloatArray, f: Frame, outK: Float) {
        val q = pane!!; common(q, m, cam, outK); q.vec3("uSky", f.sky[0], f.sky[1], f.sky[2]); q.f("uRoom", f.lamp); q.i("uOutside", 0)
        if (paneM.keys.any { it !in p.windows }) { paneM.values.forEach { it.release() }; paneM.clear() }
        for (w in p.windows) if (p.sees(from, p.roomOf(w))) { val k = w.view.coerceIn(0, StationPlan.VIEWS - 1); q.mat4("uOutVP", outVP[k]); q.f("uGround", p.outlooks[k]?.ground ?: 0f); q.f("uHas", if (outside[k] != 0) 1f else 0f); bind(0, outside[k]); paneM.getOrPut(w) { val a = w.p; val nx = -(a[4] - a[1]); val ny = a[3] - a[0]; val l = hypot(nx, ny); Mesh(FloatArray(72).also { o -> for ((i, k) in intArrayOf(0, 1, 2, 0, 2, 3).withIndex()) { for (j in 0..2) o[i * 12 + j] = a[k * 3 + j]; o[i * 12 + 3] = nx / l; o[i * 12 + 4] = ny / l } }) }.draw() }
        val g = glassP!!; common(g, m, cam, outK); g.f("uRoom", f.lamp * 0.6f + f.day[1] * 0.4f); glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        for (rm in p.rooms) if (p.sees(from, rm)) parts["${rm.name}_glass"]?.draw()
        for (d in p.doors) if (seen(p, from, d)) parts["door_${d.name}_glass"]?.let { leaf(d); g.mat4("uM", m4); it.draw() }
        glDepthMask(true); glDisable(GL_BLEND)
    }
}

/** the light in the rooms by the hour: how much day comes in, its colour, and the lamps */
object StationLight {
    private fun sm(v: Float) = v * v * (3f - 2f * v)
    /** [hour] 0..24, [cloud] 0..1 */
    fun set(f: StationRoomScene.Frame, id: String, hour: Float, cloud: Float, room: String? = "lobby") {
        // up between 6.30 and 8, down between 16.30 and 18.30 (a winter's day; the game's own sun drives it through [day])
        val up = sm(((hour - 6.3f) / 1.8f).coerceIn(0f, 1f)) * (1f - sm(((hour - 16.2f) / 2.2f).coerceIn(0f, 1f))); day(f, id, up, cloud, room)
    }
    /** [up]: 0 night .. 1 full day */
    private val NODAY = setOf("spogliatoio", "celle", "scala", "interrogatori", "armeria", "reperti"); private var eye = 1f
    fun day(f: StationRoomScene.Frame, id: String, up: Float, cloud: Float, room: String? = "lobby", quick: Boolean = true) {
        // the eye gets used to it: a white hall with a glass front is looked at with a narrower pupil than a beamed room with two windows
        val open = when (room) { "lobby", null -> if (id == "hq") 0.60f else 0.20f; "hall" -> if (id == "hq") 0.10f else 0.10f; "operativa" -> if (id == "hq") 0f else 0.25f; else -> 0.20f }
        // it takes a moment to get used to another room
        val want = (if (room == "operativa" && id == "hq") 1.35f else if (room == "hall" && id != "hq") 1.25f - 0.25f * up else if (room == "comandante") 1.3f - 0.3f * up else 1f) - open * up; eye = if (quick) want else eye + (want - eye) * 0.035f; val e = eye
        val low = up * (1f - up) * 4f; val k = up * (1f - 0.45f * cloud) * 1.05f * e
        f.day[0] = k * (1f + 0.30f * low) + 0.010f; f.day[1] = k * (1f - 0.04f * low) + 0.013f; f.day[2] = k * (1f - 0.30f * low) + 0.024f
        f.sky[0] = 0.62f * k + 0.30f * low + 0.006f; f.sky[1] = 0.78f * k + 0.05f * low + 0.010f; f.sky[2] = 1.0f * k + 0.022f
        // by day half the lamps' light is enough
        f.lamp = (0.62f + 0.16f * low - 0.24f * up) * e
        // no window: the lamps are all there is, day and night
        if (room in NODAY) f.lamp = (if (room == "interrogatori" || room == "scala") 0.80f else 0.95f) * (if (quick) 1f else eye / max(0.2f, want))
    }
}
