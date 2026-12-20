// The inside of a boat workshop (core/Workshop, ui/WorkshopPage): a place of its own drawn instead of the city, like the
// dealer's showroom (render/DealerScene). The yard comes from tools/blender/workshops (the artist's .blend refined, two
// new ones) with its light baked into the vertex colours and the CC0 surface detail in one texture atlas (ETC2); here
// go on top what changes: the spot rig over the berth (real-time speculars and the boat lit live), the basin's water (a
// mirrored pass on the better tiers), fake light shafts from the skylights, the door rolling down, the slings and the
// lift, and the boat with everything the workshop does to it (render/BoatLook).
// Tiers like the dealer: Semplice loads the "_lo" mesh (no small props), the 1024 atlas, 4 spots, no reflection, no
// shafts; the rest the "_hi" mesh, the 2048 atlas, 12 spots, the mirrored water.
// Streaming: decoded off the GL thread when you come near a yard (prefetch), uploaded at the door, freed when you leave.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.ui.Controls
import kotlin.math.*

class WorkshopScene(private val ctx: Context) {
    class Layout(val kv: Map<String, FloatArray>, val lift: String, val name: String) {
        fun f(k: String, d: Float) = kv[k]?.getOrNull(0) ?: d
        fun v(k: String) = kv[k]
    }
    private class Loaded(val id: String, val hi: Boolean, val interior: FloatArray, val glass: FloatArray?, val shafts: FloatArray?, val layout: Layout,
                         val hull: HullModel?, val starter: FloatArray?, val outboard: FloatArray?)

    @Volatile private var loaded: Loaded? = null
    @Volatile private var loading: String? = null
    var siteId: String? = null; private set
    var layout: Layout? = null; private set
    private var tier = -1
    private var interior: Mesh? = null; private var glassM: Mesh? = null; private var shafts: Mesh? = null
    private var hull: HullModel? = null; private var starter: Mesh? = null; private var starterData: FloatArray? = null; private var outboard: Mesh? = null
    private var waterQuad: Mesh? = null; private var unitBox: Mesh? = null; private var unitRod: Mesh? = null
    private var atlas = 0; private var atlasHi = -1
    private var prog: Program? = null; private var waterP: Program? = null; private var shaftP: Program? = null
    private var refl: Target? = null
    val look = BoatLook()
    val ready get() = interior != null
    /** which boat the decoded hull belongs to (the boat you drive may change in the dealer) */
    private var boatId = ""

    // ---------------------------------------------------------------- streaming
    fun prefetch(site: String, hi: Boolean) {
        val want = "$site/${if (hi) 1 else 0}/${BoatGarage.active}"
        if (loading == want || (siteId == site && tier == (if (hi) 1 else 0) && interior != null && boatId == BoatGarage.active)) return
        // decoded and waiting for the GL thread: nothing to do
        loaded?.let { if (it.id == site && it.hi == hi) return }
        loading = want
        Thread {
            try {
                // the core for every tier; the better tiers add the detail (small props, clutter)
                val core = readMeshFloats(ctx, "workshop/${site}_core.mesh") ?: return@Thread
                val inter = if (hi) readMeshFloats(ctx, "workshop/${site}_detail.mesh")?.let { d -> core + d } ?: core else core
                val gl = readMeshFloats(ctx, "workshop/${site}_glass.mesh")
                val sh = if (hi) readMeshFloats(ctx, "workshop/${site}_shafts.mesh") else null
                val kv = HashMap<String, FloatArray>(); var lift = "crane"; var name = site
                ctx.assets.open("workshop/$site.txt").bufferedReader().readLines().forEach { line ->
                    val p = line.trim().split(Regex("\\s+")); if (p.size < 2) return@forEach
                    when (p[0]) { "lift" -> lift = p[1]; "name" -> name = p.drop(1).joinToString(" ")
                        else -> p.drop(1).mapNotNull { it.toFloatOrNull() }.toFloatArray().let { if (it.isNotEmpty()) kv[p[0]] = it } }
                }
                val m = BoatGarage.activeModel()
                val hm = if (m.id == "starter") null else HullModel.load(ctx, m.mesh)
                val st = if (m.id == "starter") readMeshFloats(ctx, "boat.mesh")?.also { stretchStarter(it) } else null
                loaded = Loaded(site, hi, inter, gl, sh, Layout(kv, lift, name), hm, st, readMeshFloats(ctx, "dealer/outboard.mesh"))
            } catch (e: Throwable) { android.util.Log.e("Venice", "workshop load", e) }
            finally { loading = null }
        }.apply { name = "workshop-load"; priority = Thread.MIN_PRIORITY + 1 }.start()
    }
    private fun stretchStarter(d: FloatArray) {
        var i = 0
        while (i + 12 <= d.size) {
            val x = d[i]; val y = d[i + 1]
            val engine = x < 0.02f && (abs(y) < 0.24f || (x < -0.02f && abs(y) < 0.36f))
            if (engine) { d[i] = -0.08f + (x + 0.08f) * Boat.EK; d[i + 1] = y * Boat.EK; d[i + 2] = 0.55f + (d[i + 2] - 0.55f) * Boat.EK }
            else { if (x > 0f) d[i] = x * Boat.KX; d[i + 1] = y * Boat.KY }
            i += 12
        }
    }
    /** GL thread: uploads what was decoded */
    fun upload(): Boolean {
        val l = loaded ?: return ready
        loaded = null
        releaseMeshes()
        interior = Mesh(l.interior); l.glass?.let { if (it.isNotEmpty()) glassM = Mesh(it) }; l.shafts?.let { if (it.isNotEmpty()) shafts = Mesh(it) }
        l.outboard?.let { outboard = Mesh(it) }
        l.hull?.upload(); hull = l.hull
        starterData = l.starter; l.starter?.let { starter = Mesh(it) }
        // the gunwale amidships (the camera looks at the deck from just above it)
        (l.hull?.data ?: l.starter)?.let { d -> val sh = BoatDress.Shape(d, if (l.hull != null) 1f else Boat.SCALE); sheerMid = sh.sheerAt((sh.x0 + sh.x1) / 2) * (if (l.hull != null) 1f else Boat.SCALE) }
        layout = l.layout; siteId = l.id; tier = if (l.hi) 1 else 0; boatId = BoatGarage.active
        if (atlas == 0 || atlasHi != tier) {
            if (atlas != 0) glDeleteTextures(1, intArrayOf(atlas), 0)
            atlas = Etc.load2D(ctx, if (l.hi) "workshop/ws_atlas.etc" else "workshop/ws_atlas_lo.etc", repeat = false, aniso = if (l.hi) 4f else 1f); atlasHi = tier
        }
        Workshop.inDoorX = l.layout.f("door_x", -10f); Workshop.inBerthX = l.layout.v("berth")?.get(0) ?: 0f
        Workshop.boatLen = l.hull?.length ?: BoatModels.STARTER.lengthM
        Workshop.liftH = if (l.layout.lift == "cradle") 1.25f else 1.6f
        return true
    }
    private fun releaseMeshes() {
        interior?.release(); glassM?.release(); shafts?.release(); outboard?.release(); starter?.release(); hull?.release()
        interior = null; glassM = null; shafts = null; outboard = null; starter = null; hull = null; starterData = null
        look.release()
    }
    fun release() {
        releaseMeshes(); loaded = null; tier = -1; siteId = null
        refl?.release(); refl = null; waterQuad?.release(); waterQuad = null; unitBox?.release(); unitBox = null; unitRod?.release(); unitRod = null
        if (atlas != 0) { glDeleteTextures(1, intArrayOf(atlas), 0); atlas = 0 }
    }
    fun lost() { interior = null; glassM = null; shafts = null; outboard = null; starter = null; hull = null; refl = null; waterQuad = null; unitBox = null; unitRod = null
        atlas = 0; prog = null; waterP = null; shaftP = null; tier = -1; siteId = null; look.lost() }
    val tierLoaded get() = tier

    // ---------------------------------------------------------------- shaders
    private val VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aN; layout(location=2) in vec2 aUv; layout(location=3) in vec4 aA;
uniform mat4 uVP; uniform mat4 uModel;
out vec3 vW; out vec3 vN; out vec4 vA; out vec2 vUv; out vec3 vL;
void main() {
    vec4 w = uModel * vec4(aP, 1.0);
    vW = w.xyz; vN = mat3(uModel) * aN; vA = aA; vUv = aUv; vL = aP;
    gl_Position = uVP * w;
}"""
    private fun fs(spots: Int) = """#version 300 es
precision highp float;
in vec3 vW; in vec3 vN; in vec4 vA; in vec2 vUv; in vec3 vL;
uniform vec3 uCam; uniform float uBaked; uniform float uOut; uniform float uTime; uniform float uClip; uniform float uMirror;
uniform vec4 uSpotP[$spots]; uniform vec4 uSpotD[$spots]; uniform int uSpots;
uniform sampler2D uAtlas; uniform sampler2D uDecal; uniform vec3 uTileMean[16]; uniform float uTileM[16]; uniform float uAtlasPx;
uniform float uRecolor; uniform vec4 uRecolorFrom[6]; uniform vec4 uPaint[6];
uniform float uCutEngine; uniform float uGlassDark;
out vec4 o;
vec3 env(vec3 r) {
    // the workshop seen in a gloss: the roof lights above, the dim walls round, the open door bright
    float up = r.z;
    vec3 c = mix(vec3(0.16, 0.17, 0.18), vec3(0.55, 0.58, 0.62), smoothstep(0.3, 0.95, up));
    c += vec3(0.9, 0.92, 0.95) * 0.8 * pow(max(0.0, sin(r.x * 7.0 + r.y * 3.0)), 40.0) * step(0.55, up);
    c += vec3(0.65, 0.72, 0.82) * 0.4 * smoothstep(0.7, 1.0, -r.x) * smoothstep(0.4, 0.0, abs(up - 0.15));
    return c;
}
void main() {
    if (uMirror > 0.5 && vW.z < uClip) discard;
    if (uCutEngine > 0.5 && vL.x < 0.0 && abs(vL.y) < 0.42 && vL.z > -0.9) discard;
    vec4 A = vA;
    if (uRecolor > 0.5 && A.x < 0.0) {
        for (int i = 0; i < 6; i++) if (abs(A.x - uRecolorFrom[i].x) < 0.02 && all(lessThan(abs(A.yzw - uRecolorFrom[i].yzw), vec3(0.007)))) { A = uPaint[i]; break; }
    }
    float code = A.x;
    if (code > 249.5 && code < 260.5) { vec4 d = texture(uDecal, vUv); if (d.a < 0.5) discard; A = vec4(-1.5, d.rgb); code = -1.5; }
    vec3 col = A.yzw;
    if (code > 99.5 || (code > -0.99 && code < -0.01)) { o = vec4(pow(col, vec3(2.2)) * 1.6 * uOut, 1.0); return; }
    vec3 n = normalize(vN); if (!gl_FrontFacing) n = -n;
    vec3 v = normalize(uCam - vW);
    float gloss; vec3 base;
    if (code > 19.5) {
        float tf = floor(code - 20.0 + 0.001);
        gloss = fract(code) / 0.9;
        int t = int(mod(tf, 16.0)); float strength = 1.0 / (1.0 + floor(tf / 16.0));
        vec3 an = abs(n);
        vec2 q = (an.z > max(an.x, an.y) ? vW.xy : (an.x > an.y ? vW.yz : vW.xz)) / uTileM[t];
        // a tile of the atlas (4 x 4, each with a wrapped 1/32 border): the inner part repeats, sampled with the
        // un-wrapped derivatives so the mip level never jumps at the seam
        vec2 org = vec2(mod(float(t), 4.0), floor(float(t) / 4.0)) * 0.25;
        float inner = 0.25 * 30.0 / 32.0; float pad = 0.25 / 32.0;
        vec2 uv = org + pad + fract(q) * inner;
        vec3 tx = textureGrad(uAtlas, uv, dFdx(q) * inner, dFdy(q) * inner).rgb;
        vec3 det = pow(tx, vec3(2.2)) / max(uTileMean[t], vec3(0.02));
        base = pow(col, vec3(2.2)) * mix(vec3(1.0), clamp(det, 0.0, 3.0), strength);
    } else {
        gloss = clamp(-1.0 - code, 0.0, 0.95);
        if (uBaked > 0.5) base = pow(col, vec3(2.2));
        else {
            float hemi = 0.5 + 0.5 * n.z;
            vec3 amb = mix(vec3(0.16, 0.16, 0.17), vec3(0.55, 0.56, 0.58), hemi);
            vec3 dif = vec3(0.0);
            for (int i = 0; i < $spots; i++) {
                if (i >= uSpots) break;
                vec3 L = uSpotP[i].xyz - vW; float dl = length(L); L /= dl;
                float cone = smoothstep(uSpotD[i].w, uSpotD[i].w + 0.1, dot(-L, uSpotD[i].xyz));
                dif += vec3(1.0, 0.95, 0.88) * uSpotP[i].w * cone * max(0.0, dot(n, L)) * 26.0 / (dl * dl + 4.0);
            }
            base = col * col * (amb + dif) * 1.5;
        }
    }
    vec3 spec = vec3(0.0);
    if (gloss > 0.02) {
        float pw = mix(10.0, 500.0, gloss * gloss);
        for (int i = 0; i < $spots; i++) {
            if (i >= uSpots) break;
            vec3 L = uSpotP[i].xyz - vW; float dl = length(L); L /= dl;
            float cone = smoothstep(uSpotD[i].w, uSpotD[i].w + 0.1, dot(-L, uSpotD[i].xyz));
            vec3 h = normalize(L + v);
            spec += vec3(1.0, 0.94, 0.85) * uSpotP[i].w * cone * pow(max(0.0, dot(n, h)), pw) * (pw + 8.0) / 25.0 * 6.0 / (dl * dl + 6.0);
        }
        float fr = 0.04 + 0.96 * pow(1.0 - max(0.0, dot(n, v)), 5.0);
        spec += env(reflect(-v, n)) * mix(0.12, 1.0, fr) * gloss;
        spec *= gloss;
    }
    o = vec4((base + spec) * uOut, 1.0);
}"""
    private val WATER_VS = """#version 300 es
layout(location=0) in vec2 aP;
uniform mat4 uVP; out vec3 vW;
void main() { vW = vec3(aP, 0.0); gl_Position = uVP * vec4(vW, 1.0); }"""
    private val WATER_FS = """#version 300 es
precision highp float;
in vec3 vW;
uniform vec3 uCam; uniform float uTime; uniform float uOut; uniform sampler2D uRefl; uniform float uHasRefl; uniform vec2 uScreen;
uniform vec4 uSpotP[4]; uniform vec3 uLed; uniform vec3 uBoat;
out vec4 o;
void main() {
    vec2 p = vW.xy;
    vec2 g = vec2(sin(p.x * 2.1 + uTime * 0.8) + sin(p.x * 3.3 - p.y * 2.0 + uTime * 1.2), sin(p.y * 2.7 - uTime * 0.6) + sin(p.y * 1.6 + p.x * 2.4 + uTime));
    vec3 n = normalize(vec3(g * 0.03, 1.0));
    vec3 v = normalize(uCam - vW);
    float fr = 0.03 + 0.97 * pow(1.0 - max(0.0, dot(n, v)), 4.0);
    vec3 deep = vec3(0.012, 0.045, 0.05);
    vec3 r;
    if (uHasRefl > 0.5) { vec2 uv = gl_FragCoord.xy / uScreen + n.xy * 0.035; r = texture(uRefl, uv).rgb / max(uOut, 0.01); }
    else { vec3 rd = reflect(-v, n); r = mix(vec3(0.25, 0.27, 0.28), vec3(0.45, 0.48, 0.5), smoothstep(0.1, 0.8, rd.z)); }
    vec3 c = mix(deep, r, clamp(0.3 + fr, 0.0, 1.0));
    for (int i = 0; i < 4; i++) { vec3 L = normalize(uSpotP[i].xyz - vW); vec3 h = normalize(L + v); c += vec3(1.0, 0.9, 0.75) * pow(max(0.0, dot(n, h)), 260.0) * 1.1 * uSpotP[i].w; }
    // the boat's underwater LEDs: a glow on the water round the hull
    float dl = length((vW.xy - uBoat.xy) / vec2(uBoat.z * 0.62, 1.6));
    c += uLed * 0.9 * exp(-dl * dl * 1.8);
    o = vec4(c * uOut, 1.0);
}"""
    private val SHAFT_FS = """#version 300 es
precision mediump float;
in vec3 vW; in vec3 vN; in vec4 vA; in vec2 vUv; in vec3 vL;
uniform float uOut; uniform float uK;
out vec4 o;
void main() { float a = vUv.y * vUv.y * uK; o = vec4(vec3(1.0, 0.92, 0.78) * a * uOut, 1.0); }"""

    private val tileMean = FloatArray(48); private val tileM = FloatArray(16)
    private fun programs() {
        if (prog != null) return
        prog = Program(VS, fs(12), "workshop")
        waterP = Program(WATER_VS, WATER_FS, "workshopWater")
        shaftP = Program(VS, SHAFT_FS, "workshopShaft")
        // the atlas tiles' metres and mean colours (tools/blender/workshops/atlas_meta.json, means measured at build)
        try {
            val txt = ctx.assets.open("workshop/atlas_meta.txt").bufferedReader().readLines()
            for (l in txt) { val p = l.trim().split(Regex("\\s+")); if (p.size < 5) continue; val t = p[0].toInt(); tileM[t] = p[1].toFloat(); tileMean[t * 3] = p[2].toFloat(); tileMean[t * 3 + 1] = p[3].toFloat(); tileMean[t * 3 + 2] = p[4].toFloat() }
        } catch (e: Exception) { for (t in 0 until 16) { tileM[t] = 2f; tileMean[t * 3] = 0.25f; tileMean[t * 3 + 1] = 0.25f; tileMean[t * 3 + 2] = 0.25f } }
        val bw = 3.3f
        waterQuad = Mesh(floatArrayOf(-30f, -bw, 12f, -bw, 12f, bw, -30f, -bw, 12f, bw, -30f, bw), 2, intArrayOf(2))
        unitBox = Mesh(BoatDress.Out().also { BoatDress.box(it, 0f, 0f, 0.5f, 0.5f, 0.5f, 0.5f, -1.3f, floatArrayOf(1f, 1f, 1f)) }.result())
        unitRod = Mesh(BoatDress.Out().also { BoatDress.rod(it, 0f, 0f, 0f, 0f, 0f, 1f, 1f, -1.7f, floatArrayOf(0.62f, 0.64f, 0.66f), 8) }.result())
    }

    // ---------------------------------------------------------------- the spot rig: round the berth, a ring over the boat
    private val spotP = FloatArray(12 * 4); private val spotD = FloatArray(12 * 4); private var nSpots = 0
    private fun rig(bx: Float, by: Float, bz: Float, len: Float, max: Int) {
        val all = ArrayList<FloatArray>()
        val top = (layout?.f("crane_z", 6.8f) ?: 6.8f) - 0.6f
        for (k in 0 until 6) { val a = k * PI.toFloat() / 3f + 0.4f; all.add(floatArrayOf(bx + cos(a) * (len * 0.45f + 1.5f), by + sin(a) * 3.6f, top, bx + cos(a) * len * 0.2f, by, bz + 0.6f, 1.15f, 0.82f)) }
        for (k in 0 until 6) { val x = bx - len * 0.6f + k * len * 0.24f; val sy = if (k % 2 == 0) 1f else -1f; all.add(floatArrayOf(x, sy * 5.5f, top - 1.2f, x, sy * 6.5f, 0.95f, 0.7f, 0.7f)) }
        nSpots = min(min(max, 12), all.size)
        for (i in 0 until nSpots) {
            val s = all[i]
            spotP[i * 4] = s[0]; spotP[i * 4 + 1] = s[1]; spotP[i * 4 + 2] = s[2]; spotP[i * 4 + 3] = s[6]
            var dx = s[3] - s[0]; var dy = s[4] - s[1]; var dz = s[5] - s[2]; val l = sqrt(dx * dx + dy * dy + dz * dz); dx /= l; dy /= l; dz /= l
            spotD[i * 4] = dx; spotD[i * 4 + 1] = dy; spotD[i * 4 + 2] = dz; spotD[i * 4 + 3] = s[7]
        }
    }

    // ---------------------------------------------------------------- the camera
    private var camX = -8f; private var camY = -4f; private var camZ = 3f
    private var tgtX = 0f; private var tgtY = 0f; private var tgtZ = 1.5f
    private var orbitR = 8f; private var shift = 0f; private var time = 0f
    private val view = FloatArray(16); private val proj = FloatArray(16); private val vp = FloatArray(16)
    private val mirror = Mat4.identity().also { it[10] = -1f }
    private val ht = Mat4.HullTransform(); private val model = FloatArray(16); private val tmp = FloatArray(16); private val tmp2 = FloatArray(16)
    private val ident = Mat4.identity()

    /** the boat's frame in the hall: x, z of its centre, its length, its sheer */
    private fun boatLen() = hull?.length ?: BoatModels.STARTER.lengthM
    private var lastPart = ""; private var partT = 1f
    private var sheerMid = 0.9f

    /** one frame into the bound target */
    fun draw(dt: Float, w: Int, h: Int, outK: Float, simple: Boolean, quality: Int) {
        programs()
        glDisable(GL_CULL_FACE); glEnable(GL_DEPTH_TEST); glDepthMask(true); glDisable(GL_BLEND)
        time += dt
        val lay = layout
        val p = Workshop.pose; val ph = Workshop.phase
        val bx = p[0]; val bz = Workshop.lift
        val len = boatLen()
        // the boat's look (rebuilt only when its fitting changes)
        val mid = BoatGarage.active; val mods = Controls.wsPreview ?: BoatGarage.modsOf(mid)
        val hullData = hull?.data ?: starterData
        if (hullData != null) look.update(mid, mods, hullData, if (hull != null) 1f else Boat.SCALE)
        // ---- the camera
        val k = 1f - exp(-dt * 3.0f)
        val fz = lay?.f("floor", 0.95f) ?: 0.95f
        when (ph) {
            Workshop.Phase.ARRIVING -> {
                val u = (Workshop.t / Workshop.ARRIVE_S).coerceIn(0f, 1f)
                val cx = -6.5f + 3.5f * u; val cy = -5.6f + 0.6f * u; val cz = fz + 2.6f - 0.4f * u
                if (Workshop.t < 0.05f) { camX = cx; camY = cy; camZ = cz; tgtX = bx; tgtY = 0f; tgtZ = 1.0f }
                camX += (cx - camX) * k; camY += (cy - camY) * k; camZ += (cz - camZ) * k
                tgtX += (bx - tgtX) * k * 1.5f; tgtY += (0f - tgtY) * k; tgtZ += (1.0f - tgtZ) * k
                shift += (0f - shift) * k
            }
            Workshop.Phase.LIFTING -> {
                val c = lay?.v("cam") ?: floatArrayOf(-6f, -6f, 3.4f)
                camX += (c[0] - camX) * k * 0.7f; camY += (c[1] - camY) * k * 0.7f; camZ += (c[2] + 0.6f - camZ) * k * 0.7f
                tgtX += (bx - tgtX) * k; tgtY += (0f - tgtY) * k; tgtZ += (bz + 0.9f - tgtZ) * k
                shift += (0f - shift) * k
            }
            else -> {
                // the menu: round the boat, looking at the part of the category open (the stern for the engine, the
                // bow for the lights...), the orbit under the player's finger
                val part = Controls.wsPart
                if (part != lastPart) { lastPart = part; partT = 0f }
                partT = min(1f, partT + dt * 1.5f)
                val sheer = bz + sheerMid
                val (fx, fzz, yaw0, pitch0) = when (part) {
                    "stern", "motor" -> Quad(-len * 0.5f - 0.3f, sheer - 0.2f, PI.toFloat() * 0.82f, 0.22f)
                    "bow" -> Quad(len * 0.38f, sheer, 0.55f, 0.25f)
                    "deck", "cabin" -> Quad(0f, sheer + 0.2f, -1.2f, 0.75f)
                    "hull" -> Quad(0f, bz + 0.25f, -1.45f, 0.08f)
                    else -> Quad(0f, sheer - 0.1f, -0.85f, 0.3f)
                }
                if (!Controls.dealerDragging) { Controls.dealerYaw += Controls.dealerSpin * dt; Controls.dealerSpin *= exp(-dt * 2.5f) }
                val r = (2.4f + len * 0.62f) * Controls.dealerZoom * (if (part == "motor" || part == "stern") 0.75f else 1f)
                val yaw = yaw0 + Controls.dealerYaw
                val pitch = (pitch0 + Controls.dealerPitch - 0.28f).coerceIn(0.02f, 1.2f)
                tgtX += (bx + fx - tgtX) * k; tgtY += (0f - tgtY) * k; tgtZ += (fzz - tgtZ) * k
                orbitR += (r - orbitR) * k
                var cx = tgtX + cos(yaw) * cos(pitch) * orbitR; var cy = tgtY + sin(yaw) * cos(pitch) * orbitR
                var cz = max(tgtZ + sin(pitch) * orbitR, fz + 0.6f)
                cx = cx.coerceIn(-9.4f, 9.4f); cy = cy.coerceIn(-7.5f, 7.5f); cz = cz.coerceIn(fz + 0.5f, (lay?.f("crane_z", 6.8f) ?: 6.8f) - 0.3f)
                val kk = min(1f, k * 1.6f)
                camX += (cx - camX) * kk; camY += (cy - camY) * kk; camZ += (cz - camZ) * kk
                shift += (Controls.dealerShift - shift) * k
            }
        }
        Mat4.lookAt(camX, camY, camZ, tgtX, tgtY, tgtZ, 0f, 0f, 1f, view)
        Mat4.perspective(Math.toRadians(52.0).toFloat(), w.toFloat() / h, 0.12f, 120f, proj)
        proj[8] += shift
        Mat4.mul(proj, view, vp)
        rig(bx, 0f, bz, len, if (simple) 4 else if (quality <= 1) 8 else 12)
        val hiTier = !simple && quality >= 1
        var hasRefl = false
        if (hiTier) {
            val rw = max(64, w / 2); val rh = max(64, h / 2)
            val r = refl?.takeIf { it.w == rw && it.h == rh } ?: run { refl?.release(); Target(rw, rh, false, true).also { refl = it } }
            val prev = IntArray(1); glGetIntegerv(GL_FRAMEBUFFER_BINDING, prev, 0)
            r.bind(); glClearColor(0.02f, 0.02f, 0.03f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            glFrontFace(GL_CW); drawAll(Mat4.mul(vp, mirror), outK, true, mods); glFrontFace(GL_CCW)
            glBindFramebuffer(GL_FRAMEBUFFER, prev[0]); glViewport(0, 0, w, h); hasRefl = true
        }
        glClearColor(0.02f, 0.02f, 0.03f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        drawAll(vp, outK, false, mods)
        // ---- the water of the basin
        val wp = waterP!!
        wp.use(); wp.mat4("uVP", vp); wp.vec3("uCam", camX, camY, camZ); wp.f("uTime", time); wp.f("uOut", outK)
        wp.f("uHasRefl", if (hasRefl) 1f else 0f); glUniform2f(wp.loc("uScreen"), w.toFloat(), h.toFloat())
        glUniform4fv(wp.loc("uSpotP"), 4, spotP, 0)
        val led = look.ledSub; val ledK = if (bz < 0.3f) 1f else max(0f, 1f - bz)
        if (led != null) wp.vec3("uLed", led[0] * ledK, led[1] * ledK, led[2] * ledK) else wp.vec3("uLed", 0f, 0f, 0f)
        wp.vec3("uBoat", bx, 0f, len)
        if (hasRefl) { glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, refl!!.tex); wp.i("uRefl", 0) }
        waterQuad?.draw()
        // ---- glass, the boat's glass (tinted by the workshop), the shafts
        glEnable(GL_BLEND); glDepthMask(false)
        val pr = prog!!; pr.use()
        glBlendColor(0f, 0f, 0f, 0.14f); glBlendFunc(GL_CONSTANT_ALPHA, GL_ONE_MINUS_CONSTANT_ALPHA)
        pr.mat4("uModel", ident); pr.f("uBaked", 1f); pr.f("uRecolor", 0f)
        glassM?.draw()
        hull?.glassMesh?.let { g ->
            glBlendColor(0f, 0f, 0f, 0.22f + 0.6f * look.glassDark)
            boatMatrix(bx, bz); pr.mat4("uModel", model); pr.f("uBaked", 0f); g.draw()
        }
        if (!simple) {
            val sp = shaftP!!; sp.use(); sp.mat4("uVP", vp); sp.mat4("uModel", ident); sp.f("uOut", outK); sp.f("uK", if (quality >= 2) 0.09f else 0.06f)
            glBlendFunc(GL_ONE, GL_ONE); shafts?.draw()
        }
        glDepthMask(true); glDisable(GL_BLEND)
    }
    private data class Quad(val a: Float, val b: Float, val c: Float, val d: Float)

    private fun boatMatrix(bx: Float, bz: Float) {
        val bob = if (bz < 0.05f) 0.03f * sin(time * 1.3f) else 0f
        val h = hull
        if (h != null) ht.set(bx, 0f, bz + bob, Workshop.pose[2], 0f, 0f, 1f, h.centre, model)
        else ht.set(bx, 0f, bz + bob, Workshop.pose[2], 0f, 0f, Boat.SCALE, Boat.MESH_CX, model)
    }

    private fun setCommon(pr: Program, m: FloatArray, outK: Float, mirrorPass: Boolean) {
        pr.use(); pr.mat4("uVP", m); pr.vec3("uCam", camX, camY, camZ); pr.f("uOut", outK); pr.f("uTime", time)
        pr.f("uMirror", if (mirrorPass) 1f else 0f); pr.f("uClip", -0.02f)
        glUniform4fv(pr.loc("uSpotP"), 12, spotP, 0); glUniform4fv(pr.loc("uSpotD"), 12, spotD, 0); pr.i("uSpots", nSpots)
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, atlas); pr.i("uAtlas", 0)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, look.tex); pr.i("uDecal", 1); glActiveTexture(GL_TEXTURE0)
        glUniform3fv(pr.loc("uTileMean"), 16, tileMean, 0); glUniform1fv(pr.loc("uTileM"), 16, tileM, 0)
        pr.f("uCutEngine", 0f)
    }

    private fun drawAll(m: FloatArray, outK: Float, mirrorPass: Boolean, mods: BoatMods) {
        val pr = prog!!
        setCommon(pr, m, outK, mirrorPass)
        pr.mat4("uModel", ident); pr.f("uBaked", 1f); pr.f("uRecolor", 0f)
        interior?.draw()
        // ---- the door rolling down behind the boat
        val lay = layout
        val dx = lay?.f("door_x", -10f) ?: -10f; val dhw = (lay?.f("door_hw", 3.3f) ?: 3.3f) + 0.35f; val dh = lay?.f("door_h", 5.0f) ?: 5f
        val open = Workshop.innerDoor
        val bottom = dh * open
        if (bottom < dh - 0.05f) {
            pr.f("uBaked", 0f)
            val panel = Mat4.mul(Mat4.translation(dx + 0.05f, -dhw, bottom), Mat4.identity().also { it[0] = 0.08f; it[5] = dhw * 2f; it[10] = dh - bottom })
            // the unit box is centred on x, y at 0 .. 1 in z: shift it to the panel's corner
            Mat4.mul(panel, Mat4.translation(0f, 0.5f, 0f), tmp); pr.mat4("uModel", tmp); unitBox?.draw()
        }
        // ---- the boat, its fittings, its engines; the slings and the lift
        val bx = Workshop.pose[0]; val bz = Workshop.lift
        boatMatrix(bx, bz)
        pr.f("uBaked", 0f)
        pr.f("uRecolor", if (look.recolor.n > 0) 1f else 0f)
        glUniform4fv(pr.loc("uRecolorFrom"), 6, look.recolor.from, 0); glUniform4fv(pr.loc("uPaint"), 6, look.recolor.to, 0)
        pr.mat4("uModel", model)
        val h = hull
        // the starter's own outboard comes off when the workshop fitted another
        val swapped = h == null && mods.engine != "stock"
        pr.f("uCutEngine", if (swapped) 1f else 0f)
        if (h != null) h.mesh?.draw() else { starter?.draw() }
        pr.f("uCutEngine", 0f)
        pr.f("uRecolor", 0f)
        look.extras?.let { pr.mat4("uModel", model); it.draw() }
        // engines on the transom (none for an inboard)
        if (!look.inboard && (h != null || swapped)) outboard?.let { ob ->
            pr.f("uRecolor", if (look.cowlN > 0) 1f else 0f)
            glUniform4fv(pr.loc("uRecolorFrom"), 6, look.cowlFrom, 0); glUniform4fv(pr.loc("uPaint"), 6, look.cowlTo, 0)
            val n = look.engineCount; val sc = look.engineScale()
            val pos = if (h != null) h.engines(n) else floatArrayOf(0.02f, 0f, 0.55f).let { if (n > 1) floatArrayOf(0.02f, -0.42f, 0.55f, 0.02f, 0.42f, 0.55f) else it }
            val unitK = if (h != null) sc else sc / Boat.SCALE
            val scm = Mat4.identity().also { it[0] = unitK; it[5] = unitK; it[10] = unitK }
            var i = 0
            while (i < pos.size) {
                Mat4.mul(model, Mat4.mul(Mat4.translation(pos[i], pos[i + 1], pos[i + 2]), scm), tmp)
                pr.mat4("uModel", tmp); ob.draw()
                look.labels?.let { pr.f("uRecolor", 0f); pr.mat4("uModel", tmp); it.draw(); pr.f("uRecolor", if (look.cowlN > 0) 1f else 0f) }
                i += 3
            }
            pr.f("uRecolor", 0f)
        }
        if (!mirrorPass) slings(pr, bx, bz)
    }

    /** two straps under the hull and the cables up to the crane's hooks; for the squero a timber cradle */
    private fun slings(pr: Program, bx: Float, bz: Float) {
        val lay = layout ?: return
        val box = unitBox ?: return; val rod = unitRod ?: return
        val sx = lay.v("sling_x") ?: floatArrayOf(-2f, 1.5f)
        val top = lay.f("crane_z", 6.8f)
        val s = Workshop.slings
        val bw = (hull?.let { BoatModels.byId(BoatGarage.active)?.beamM } ?: 1.8f) * 0.5f + 0.06f
        if (lay.lift == "cradle") {
            // the cradle rises with the boat from under the water
            for (x in sx) {
                val cz = bz - 0.25f
                Mat4.mul(Mat4.translation(bx + x, 0f, cz - 0.9f), Mat4.identity().also { it[0] = 0.22f; it[5] = bw * 2.2f; it[10] = 0.9f }, tmp)
                Mat4.mul(tmp, Mat4.translation(0f, 0f, 0f), tmp2); pr.mat4("uModel", tmp2); box.draw()
            }
            return
        }
        for (x in sx) {
            val hookZ = top - (top - (bz + 1.25f)) * s
            // the hook block
            Mat4.mul(Mat4.translation(bx + x, 0f, hookZ), Mat4.identity().also { it[0] = 0.3f; it[5] = 0.5f; it[10] = 0.35f }, tmp); pr.mat4("uModel", tmp); box.draw()
            // the cable from the trolley to the block
            Mat4.mul(Mat4.translation(bx + x, 0f, hookZ + 0.35f), Mat4.identity().also { it[0] = 0.02f; it[5] = 0.02f; it[10] = max(0.05f, top - hookZ - 0.35f) }, tmp); pr.mat4("uModel", tmp); rod.draw()
            if (s > 0.95f) {
                // the two legs of the strap from the block down the sides and under the keel
                for (side in floatArrayOf(-1f, 1f)) {
                    val legTop = hookZ; val legBot = bz - 0.15f
                    val ax = bx + x; val ay = side * bw
                    val l = sqrt((legTop - legBot) * (legTop - legBot) + bw * bw)
                    val ang = atan2(bw, legTop - legBot)
                    Mat4.mul(Mat4.translation(ax, 0f, legTop), Mat4.mul(Mat4.rotX(side * ang), Mat4.identity().also { it[0] = 0.09f; it[5] = 0.015f; it[10] = -l }), tmp)
                    pr.mat4("uModel", tmp); rod.draw()
                }
                Mat4.mul(Mat4.translation(bx + x, -bw, bz - 0.18f), Mat4.identity().also { it[0] = 0.18f; it[5] = bw * 2f; it[10] = 0.04f }, tmp)
                Mat4.mul(tmp, Mat4.translation(0f, 0.5f, 0f), tmp2); pr.mat4("uModel", tmp2); box.draw()
            }
        }
    }
}
