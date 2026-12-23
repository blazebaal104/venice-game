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
    private class Loaded(val id: String, val plan: StationPlan, val parts: Map<String, FloatArray>, val light: ByteBuffer, val lightN: Int, val tiles: Bitmap, val prints: Bitmap, val meta: FloatArray) { val feed = MeshFeed(parts.values.toList()) }
    @Volatile private var loaded: Loaded? = null; @Volatile private var loading: String? = null
    var plan: StationPlan? = null; private set
    val ready get() = plan != null
    private val parts = HashMap<String, Mesh>(); private var light = 0; private var tiles = 0; private var prints = 0; private var meta = FloatArray(64); private var prog: Program? = null; private var pane: Program? = null; private var blob: Program? = null; private var quad: Mesh? = null
    private val live = IntArray(10)
    /** the city seen from the windows: a picture and the matrix it was taken with */
    var outside = 0; val outVP = FloatArray(16); val outEye = FloatArray(3)

    fun prefetch(id: String, hi: Boolean) {
        if (loading == id || plan?.id == id || loaded?.id == id) return; loading = id
        Thread {
            try {
                val dir = "jobs/station/"; val names = ctx.assets.list("jobs/station")!!; val txt = ctx.assets.open("$dir$id.txt").bufferedReader().readLines(); val m = HashMap<String, FloatArray>()
                for (n in names) if (n.startsWith("${id}_") && n.endsWith(".mesh")) readMeshFloats(ctx, dir + n)?.let { m[n.substring(id.length + 1, n.length - 5)] = it }
                fun pic(n: String, half: Boolean): Bitmap { val o = BitmapFactory.Options(); if (half) o.inSampleSize = 2; return ctx.assets.open(dir + n).use { BitmapFactory.decodeStream(it, null, o) }!! }
                val a = pic("${id}_lamp.jpg", !hi); val d = pic("${id}_day.jpg", !hi); val n = a.width; val b = ByteBuffer.allocateDirect(n * n * 4).order(ByteOrder.nativeOrder()); val ra = IntArray(n); val rd = IntArray(n)
                for (y in 0 until n) { a.getPixels(ra, 0, n, 0, y, n, 1); d.getPixels(rd, 0, n, 0, y, n, 1); for (x in 0 until n) { val c = ra[x]; b.put((c shr 16).toByte()); b.put((c shr 8).toByte()); b.put(c.toByte()); b.put((rd[x] and 255).toByte()) } }
                b.flip(); a.recycle(); d.recycle(); val mt = FloatArray(64); ctx.assets.open("${dir}rooms.txt").bufferedReader().readLines().forEach { l -> val p = l.split(' '); if (p.size >= 5) { val i = p[0].toInt(); for (k in 0..3) mt[i * 4 + k] = p[1 + k].toFloat() } }
                loaded = Loaded(id, StationPlan(id, txt), m, b, n, pic("rooms.jpg", !hi), pic("prints.jpg", !hi), mt)
            } catch (e: Throwable) { android.util.Log.e("Venice", "station load", e) } finally { loading = null }
        }.apply { name = "station-load"; priority = Thread.MIN_PRIORITY + 1 }.start()
    }
    private var stage = 0
    /** GL thread, once a frame while it isn't ready: a piece at a time. True when it can be drawn */
    fun upload(): Boolean {
        val l = loaded ?: return ready
        if (!l.feed.step(2_500_000L)) return false
        // the pictures: one a frame
        when (stage++) {
            0 -> { drop(); val t = IntArray(1); glGenTextures(1, t, 0); light = t[0]; glBindTexture(GL_TEXTURE_2D, light); glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, l.lightN, l.lightN, 0, GL_RGBA, GL_UNSIGNED_BYTE, l.light); par(GL_LINEAR, false); return false }
            1 -> { tiles = tex(l.tiles); return false }
            2 -> { prints = tex(l.prints); return false }
        }
        stage = 0; for ((k, v) in l.parts) l.feed.take(v)?.let { parts[k] = it }; meta = l.meta; plan = l.plan; loaded = null; l.tiles.recycle(); l.prints.recycle(); return true
    }
    private fun par(min: Int, rep: Boolean) { glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, min); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR); val w = if (rep) GL_REPEAT else GL_CLAMP_TO_EDGE; glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, w); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, w) }
    private fun tex(b: Bitmap, old: Int = 0): Int {
        val w = b.width; val h = b.height; val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h); val o = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder()); val i = o.asIntBuffer(); for (k in px.indices) { val c = px[k]; px[k] = (c and 0xff00ff00.toInt()) or ((c shr 16) and 255) or ((c and 255) shl 16) }; i.put(px)
        val t = intArrayOf(old); if (old == 0) glGenTextures(1, t, 0); glBindTexture(GL_TEXTURE_2D, t[0]); glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, o); par(GL_LINEAR_MIPMAP_LINEAR, false); glGenerateMipmap(GL_TEXTURE_2D); return t[0]
    }
    /** a live picture (GL thread): 1 the queue's number, 2 the big map, 3.. the monitors */
    fun show(n: Int, b: Bitmap) { live[n] = tex(b, live[n]) }
    private fun drop() { for (m in parts.values) m.release(); parts.clear(); plan = null; val t = intArrayOf(light, tiles, prints) + live; glDeleteTextures(t.size, t, 0); light = 0; tiles = 0; prints = 0; live.fill(0) }
    fun release() { loaded?.feed?.drop(); loaded = null; stage = 0; drop(); refl?.release(); refl = null }
    /** the GL context went */
    fun lost() { loaded?.feed?.forget(); stage = 0; parts.clear(); plan = null; light = 0; tiles = 0; prints = 0; live.fill(0); prog = null; pane = null; blob = null; quad = null; refl = null; outside = 0 }

    // ---------------------------------------------------------------- shaders
    private val VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aN; layout(location=2) in vec2 aUv; layout(location=3) in vec4 aA;
uniform mat4 uVP; uniform mat4 uM; out vec3 vW; out vec3 vN; out vec3 vT; out vec2 vUv; flat out float vC; out vec3 vA;
void main() { vec4 w = uM * vec4(aP, 1.0); vW = w.xyz; vN = mat3(uM) * aN; vT = aP; vUv = aUv; vC = aA.x; vA = aA.yzw; gl_Position = uVP * w; }"""
    private val FS = """#version 300 es
precision highp float;
in vec3 vW; in vec3 vN; in vec3 vT; in vec2 vUv; flat in float vC; in vec3 vA;
uniform vec3 uCam; uniform float uOut; uniform vec3 uDay; uniform float uLamp; uniform float uDark; uniform float uMirror; uniform float uHasRefl; uniform vec2 uScreen; uniform float uAlpha; uniform vec4 uProbe;
uniform sampler2D uLight; uniform sampler2D uTiles; uniform sampler2D uPrints; uniform sampler2D uRefl; uniform sampler2D uLive;
uniform vec4 uMeta[16]; uniform vec4 uL[8]; uniform vec3 uLC[8];
out vec4 o;
void main() {
    if (uMirror > 0.5 && vW.z < 0.001) discard;
    vec3 n = normalize(vN); if (!gl_FrontFacing) n = -n;
    vec3 v = normalize(uCam - vW); float c = vC;
    if (c > 69.5) { o = vec4(pow(vA, vec3(2.2)) * mix(0.10, 2.6, uLamp) * uOut, 1.0); return; }
    if (c > 59.5) { vec3 s = pow(texture(uLive, vUv).rgb, vec3(2.2)); float f = 0.05 + 0.95 * pow(1.0 - abs(dot(n, v)), 5.0); o = vec4((s * vA.x * 1.15 + 0.03 * f) * uOut, 1.0); return; }
    if (c > 49.5) { vec3 s = pow(texture(uPrints, vUv).rgb, vec3(2.2)); o = vec4(s * vA.x * mix(1.0, uDark, vA.y) * 1.1 * uOut, 1.0); return; }
    vec2 lu = vUv; vec3 base; float gloss; bool print = c > 39.5;
    if (print) { base = pow(texture(uPrints, vUv).rgb, vec3(2.2)); gloss = (c - 40.0) / 0.9; lu = vA.xy; }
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
    vec4 l = texture(uLight, lu); vec3 lamp = l.rgb * l.rgb * 4.0 * uLamp; vec3 day = l.a * l.a * 4.0 * uDay; vec3 E = uProbe.w > 0.5 ? uProbe.rgb : lamp + day;
    vec3 col = base * E;
    if (gloss > 0.04) {
        float nv = max(0.0, dot(n, v)); float fr = 0.035 + 0.965 * pow(1.0 - nv, 5.0); vec3 r = reflect(-v, n); float pw = mix(12.0, 420.0, gloss * gloss); vec3 sp = vec3(0.0);
        for (int i = 0; i < 8; i++) { vec3 L = uL[i].xyz - vW; float d = length(L); L /= d; float wide = pw / (1.0 + pw * uL[i].w * uL[i].w / (d * d) * 0.35); sp += uLC[i] * pow(max(0.0, dot(r, L)), wide) * min(1.0, wide / pw * 6.0) * smoothstep(0.0, 0.25, dot(n, L)) * smoothstep(9.0, 2.0, d); }
        col += sp * gloss * gloss * mix(0.10, 0.9, fr);
        // what a shine mirrors: the floor the rooms themselves, the rest the room's own light, brighter above
        if (uHasRefl > 0.5 && n.z > 0.9 && vW.z < 0.03) { vec2 s = gl_FragCoord.xy / uScreen; float b = (1.0 - gloss) * 0.020 + 0.0016; vec3 q = vec3(0.0); for (int i = 0; i < 5; i++) { float a = float(i) * 2.4; q += texture(uRefl, vec2(s.x, 1.0 - s.y) + vec2(cos(a), sin(a)) * b * sqrt(float(i)) * 0.8).rgb; } col += q / 5.0 / max(uOut, 0.01) * mix(0.10, 1.0, fr) * gloss; }
        else col += (E * mix(0.35, 1.25, smoothstep(-0.2, 0.9, r.z)) * 0.5) * fr * gloss;
    }
    o = vec4(col * uOut, uAlpha);
}"""
    private val PANE = """#version 300 es
precision highp float;
in vec3 vW; in vec3 vN; in vec3 vT; in vec2 vUv; flat in float vC; in vec3 vA;
uniform vec3 uCam; uniform float uOut; uniform sampler2D uOutside; uniform mat4 uOutVP; uniform vec3 uOutEye; uniform float uHas; uniform vec3 uSky; uniform float uRoom; uniform float uMirror;
out vec4 o;
void main() {
    vec3 d = normalize(vW - uCam); vec3 c;
    // the picture was taken from uOutEye: look at what lies 30 m out in this direction
    vec3 far = uCam + d * 30.0; vec4 q = uOutVP * vec4(uOutEye + normalize(far - uOutEye) * 30.0, 1.0); vec2 s = q.xy / max(q.w, 0.001) * 0.5 + 0.5; bool in_ = uHas > 0.5 && q.w > 0.0;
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
        target.bind(); glClearColor(0f, 0f, 0f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        all(p, from, vp, e, f, outK, false, w, h); shades(f, vp); people(vp, e, false); panes(p, from, vp, e, f, outK)
    }
    private val near = FloatArray(32); private val nearC = FloatArray(24)
    private fun common(q: Program, m: FloatArray, cam: FloatArray, outK: Float) { q.use(); q.mat4("uVP", m); q.mat4("uM", id); q.vec3("uCam", cam[0], cam[1], cam[2]); q.f("uOut", outK) }
    private fun all(p: StationPlan, from: StationPlan.Room?, m: FloatArray, cam: FloatArray, f: Frame, outK: Float, mirror: Boolean, w: Int, h: Int) {
        val q = prog!!; common(q, m, cam, outK); q.vec3("uDay", f.day[0], f.day[1], f.day[2]); q.f("uLamp", f.lamp); q.f("uDark", 1f - min(1f, f.day[1])); q.f("uMirror", if (mirror) 1f else 0f); q.f("uAlpha", 1f); glUniform4f(q.loc("uProbe"), 0f, 0f, 0f, 0f); val r = refl; q.f("uHasRefl", if (!mirror && f.reflect && r != null) 1f else 0f); glUniform2f(q.loc("uScreen"), w.toFloat(), h.toFloat())
        glUniform4fv(q.loc("uMeta[0]"), 16, meta, 0)
        val l = p.lamps.sortedBy { val dx = it[0] - f.eye[0] - cos(f.yaw) * 1.5f; val dy = it[1] - f.eye[1] - sin(f.yaw) * 1.5f; dx * dx + dy * dy }; for (i in 0..7) { val a = l.getOrNull(i); if (a == null) { near[i * 4 + 2] = -99f; for (k in 0..2) nearC[i * 3 + k] = 0f } else { near[i * 4] = a[0]; near[i * 4 + 1] = a[1]; near[i * 4 + 2] = a[2]; near[i * 4 + 3] = a[3]; val k = f.lamp * (0.5f + a[4] * 0.016f); nearC[i * 3] = k; nearC[i * 3 + 1] = k * 0.94f; nearC[i * 3 + 2] = k * 0.84f } }
        // the two brightest windows too, by day
        for (i in 0 until min(2, p.windows.size)) { val a = p.windows.sortedBy { hypot(it.p[0] - f.eye[0], it.p[1] - f.eye[1]) }[i].p; val j = 6 + i; near[j * 4] = (a[0] + a[6]) / 2f; near[j * 4 + 1] = (a[1] + a[7]) / 2f; near[j * 4 + 2] = (a[2] + a[8]) / 2f; near[j * 4 + 3] = abs(a[8] - a[2]) * 0.6f; for (k in 0..2) nearC[j * 3 + k] = f.day[k] * 0.9f }
        glUniform4fv(q.loc("uL[0]"), 8, near, 0); glUniform3fv(q.loc("uLC[0]"), 8, nearC, 0)
        bind(0, light); q.i("uLight", 0); bind(1, tiles); q.i("uTiles", 1); bind(2, prints); q.i("uPrints", 2); bind(3, if (!mirror && r != null) r.tex else 0); q.i("uRefl", 3); q.i("uLive", 4); bind(4, live[1])
        for (rm in p.rooms) if (p.sees(from, rm)) parts[rm.name]?.draw()
        for ((k, v) in parts) if (k.startsWith("live_")) { val n = k.substringAfterLast('_').toInt(); val rm = k.substring(5, k.length - 2); if (live[n] != 0 && (from == null || p.rooms.firstOrNull { it.name == rm }?.let { p.sees(from, it) } == true)) { bind(4, live[n]); v.draw() } }
        for (d in p.doors) if (seen(p, from, d)) { leaf(d); q.mat4("uM", m4); parts["door_${d.name}"]?.draw() }
        for (k in p.spots) if (k.kind == "clock" && (from == null || from.has(k.x, k.y, 0.2f))) hands(q, k, f); q.mat4("uM", id)
        glActiveTexture(GL_TEXTURE0)
    }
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
        for (s in f.shadows) { m4.fill(0f); m4[0] = s[2]; m4[5] = s[2]; m4[10] = 1f; m4[12] = s[0]; m4[13] = s[1]; m4[14] = 0.006f; m4[15] = 1f; q.mat4("uM", m4); b.draw() }
        glDepthMask(true); glDisable(GL_BLEND)
    }
    private val paneM = HashMap<StationPlan.Window, Mesh>()
    private fun panes(p: StationPlan, from: StationPlan.Room?, m: FloatArray, cam: FloatArray, f: Frame, outK: Float) {
        val q = pane!!; common(q, m, cam, outK); q.vec3("uSky", f.sky[0], f.sky[1], f.sky[2]); q.f("uRoom", f.lamp); q.mat4("uOutVP", outVP); q.vec3("uOutEye", outEye); q.f("uHas", if (outside != 0) 1f else 0f); bind(0, outside); q.i("uOutside", 0)
        if (paneM.keys.any { it !in p.windows }) { paneM.values.forEach { it.release() }; paneM.clear() }
        for (w in p.windows) paneM.getOrPut(w) { val a = w.p; val nx = -(a[4] - a[1]); val ny = a[3] - a[0]; val l = hypot(nx, ny); Mesh(FloatArray(72).also { o -> for ((i, k) in intArrayOf(0, 1, 2, 0, 2, 3).withIndex()) { for (j in 0..2) o[i * 12 + j] = a[k * 3 + j]; o[i * 12 + 3] = nx / l; o[i * 12 + 4] = ny / l } }) }.draw()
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
    fun set(f: StationRoomScene.Frame, id: String, hour: Float, cloud: Float) {
        // up between 6.30 and 8, down between 16.30 and 18.30 (a winter's day; the game's own sun drives it through [day])
        val up = sm(((hour - 6.3f) / 1.8f).coerceIn(0f, 1f)) * (1f - sm(((hour - 16.2f) / 2.2f).coerceIn(0f, 1f))); day(f, id, up, cloud)
    }
    /** [up]: 0 night .. 1 full day */
    fun day(f: StationRoomScene.Frame, id: String, up: Float, cloud: Float) {
        // the eye gets used to it: a white hall with a glass front is looked at with a narrower pupil than a beamed room with two windows
        val e = 1f - (if (id == "hq") 0.50f else 0.20f) * up
        val low = up * (1f - up) * 4f; val k = up * (1f - 0.45f * cloud) * 1.05f * e
        f.day[0] = k * (1f + 0.30f * low) + 0.010f; f.day[1] = k * (1f - 0.04f * low) + 0.013f; f.day[2] = k * (1f - 0.30f * low) + 0.024f
        f.sky[0] = 0.62f * k + 0.30f * low + 0.006f; f.sky[1] = 0.78f * k + 0.05f * low + 0.010f; f.sky[2] = 1.0f * k + 0.022f
        // by day half the lamps' light is enough
        f.lamp = (0.62f + 0.16f * low - 0.24f * up) * e
    }
}
