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
uniform vec4 uSpotP[4]; uniform vec3 uLed; uniform vec3 uBoat; uniform vec4 uWake; uniform float uWakeT;
out vec4 o;
float h21(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float vnoise(vec2 p) { vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);
    return mix(mix(h21(i), h21(i + vec2(1, 0)), f.x), mix(h21(i + vec2(0, 1)), h21(i + vec2(1, 1)), f.x), f.y); }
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
    // the wake of the boat coming in: a V of broken water behind the transom and the white churn of the prop, fading
    // as she slows; the trail (uWakeT) lingers a few seconds after she stops
    if (uWake.w > 0.01 || uWakeT > 0.01) {
        float c0 = cos(uWake.z), s0 = sin(uWake.z);
        vec2 d = vW.xy - uWake.xy;
        float lx = d.x * c0 + d.y * s0;        // along the boat (+ ahead)
        float ly = -d.x * s0 + d.y * c0;
        float back = -lx - uBoat.z * 0.5;      // metres behind the transom
        if (back > -0.3 && back < 16.0) {
            float spd = clamp(uWake.w / 4.0, 0.0, 1.0);
            float edge = 0.35 + back * 0.36;
            float arms = smoothstep(0.5, 0.0, abs(abs(ly) - edge)) * exp(-back * 0.13);
            float churn = exp(-ly * ly * 3.5) * exp(-max(back, 0.0) * 0.32) * smoothstep(-0.3, 0.4, back);
            float nz = vnoise(vec2(back * 2.6 - uTime * 3.0, ly * 3.2)) * 0.6 + vnoise(vec2(back * 7.0 + uTime, ly * 9.0)) * 0.4;
            float foam = clamp((arms * 0.8 * (spd + uWakeT * 0.6) + churn * (spd * 1.2 + uWakeT * 0.3)) * smoothstep(0.35, 0.75, nz + 0.25), 0.0, 1.0);
            c = mix(c, vec3(0.78, 0.82, 0.83) * 0.55, foam * 0.85);
        }
    }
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
    private var orbitR = 8f; private var shift = 0f; private var shiftY = 0f; private var time = 0f; private var wakeT = 0f
    private val view = FloatArray(16); private val proj = FloatArray(16); private val vp = FloatArray(16)
    private val mirror = Mat4.identity().also { it[10] = -1f }
    private val ht = Mat4.HullTransform(); private val model = FloatArray(16); private val tmp = FloatArray(16); private val tmp2 = FloatArray(16)
    private val ident = Mat4.identity()

    /** the boat's frame in the hall: x, z of its centre, its length, its sheer */
    private fun boatLen() = hull?.length ?: BoatModels.STARTER.lengthM
    private var lastPart = ""; private var partT = 1f
    private var sheerMid = 0.9f


    // ================================================================ the hall in the world
    // The hall is drawn where it stands in the city (inside the workshop's building), in the same pass and on the same
    // water as everything else: the player's own boat is driven in by the autopilot (core/AutoPath) and lifted there.
    // The hall's own frame: x along the basin (the door at Workshop.inDoorX), y across, z up; hallToWorld maps it.
    fun hallToWorld(st: Workshop.Site, out: FloatArray): FloatArray {
        val c = cos(st.rot); val sn = sin(st.rot); val o = -Workshop.inDoorX
        out.fill(0f); out[0] = c; out[1] = sn; out[4] = -sn; out[5] = c; out[10] = 1f; out[15] = 1f
        out[12] = st.x + o * c; out[13] = st.y + o * sn
        return out
    }
    /** the camera's place and aim in the hall's frame (the renderer turns them into the world view) */
    val eye get() = floatArrayOf(camX, camY, camZ)
    val aim get() = floatArrayOf(tgtX, tgtY, tgtZ)
    val shiftX get() = shift
    val shiftUp get() = shiftY
    /** start the hall's camera where the city's camera is (hall frame), so nothing jumps */
    fun seedCamera(ex: Float, ey: Float, ez: Float, tx: Float, ty: Float, tz: Float) {
        camX = ex; camY = ey; camZ = ez; tgtX = tx; tgtY = ty; tgtZ = tz; shotInit = false
    }
    /** the hall's camera for this frame: [bx] the boat along the basin (hall frame), [bz] the lift */
    fun updateCamera(dt: Float, bx: Float, bz: Float) {
        val lay = layout
        val ph = Workshop.phase
        val len = boatLen()
        time += dt
        // ---- the camera
        if (ph != Workshop.Phase.MENU && ph != Workshop.Phase.CLOSING) shotInit = false
        val k = 1f - exp(-dt * 3.0f)
        val fz = lay?.f("floor", 0.95f) ?: 0.95f
        when (ph) {
            Workshop.Phase.ARRIVING -> {
                val u = (Workshop.t / Workshop.ARRIVE_S).coerceIn(0f, 1f)
                val cx = -6.5f + 3.5f * u; val cy = -5.6f + 0.6f * u; val cz = fz + 2.6f - 0.4f * u
                camX += (cx - camX) * k; camY += (cy - camY) * k; camZ += (cz - camZ) * k
                tgtX += (bx - tgtX) * k * 1.5f; tgtY += (0f - tgtY) * k; tgtZ += (1.0f - tgtZ) * k
                shift += (0f - shift) * k; shiftY += (0f - shiftY) * k
            }
            Workshop.Phase.LIFTING -> {
                val c = lay?.v("cam") ?: floatArrayOf(-6f, -6f, 3.4f)
                camX += (c[0] - camX) * k * 0.7f; camY += (c[1] - camY) * k * 0.7f; camZ += (c[2] + 0.6f - camZ) * k * 0.7f
                tgtX += (bx - tgtX) * k; tgtY += (0f - tgtY) * k; tgtZ += (bz + 0.9f - tgtZ) * k
                shift += (0f - shift) * k; shiftY += (0f - shiftY) * k
            }
            else -> menuCamera(dt, bx, bz, len, fz, lay)
        }
    }
    private val vpL = FloatArray(16)
    /** the hall, its rig, its glass and its light shafts into the world pass ([vpWorld] the city's view-projection) */
    fun drawInWorld(vpWorld: FloatArray, hall: FloatArray, cx: Float, cy: Float, cz: Float, bx: Float, bz: Float, outK: Float, simple: Boolean, quality: Int) {
        programs()
        val lay = layout
        val len = boatLen()
        val mid = BoatGarage.active; val mods = Controls.wsPreview ?: BoatGarage.modsOf(mid)
        val hullData = hull?.data ?: starterData
        if (hullData != null) look.update(mid, mods, hullData, if (hull != null) 1f else Boat.SCALE)
        Mat4.mul(vpWorld, hall, vpL)
        // the camera in the hall's frame (lighting, speculars)
        val savX = camX; val savY = camY; val savZ = camZ
        camX = cx; camY = cy; camZ = cz
        rig(bx, 0f, bz, len, if (simple) 4 else if (quality <= 1) 8 else 12)
        glDisable(GL_CULL_FACE); glEnable(GL_DEPTH_TEST); glDepthMask(true); glDisable(GL_BLEND)
        val pr = prog!!
        setCommon(pr, vpL, outK, false)
        pr.mat4("uModel", ident); pr.f("uBaked", 1f); pr.f("uRecolor", 0f)
        interior?.draw()
        pr.f("uBaked", 0f)
        slings(pr, bx, bz)
        glEnable(GL_BLEND); glDepthMask(false)
        glBlendColor(0f, 0f, 0f, 0.14f); glBlendFunc(GL_CONSTANT_ALPHA, GL_ONE_MINUS_CONSTANT_ALPHA)
        pr.use(); pr.mat4("uModel", ident); pr.f("uBaked", 1f); pr.f("uRecolor", 0f)
        glassM?.draw()
        if (!simple) {
            val sp = shaftP!!; sp.use(); sp.mat4("uVP", vpL); sp.mat4("uModel", ident); sp.f("uOut", outK); sp.f("uK", if (quality >= 2) 0.09f else 0.06f)
            glBlendFunc(GL_ONE, GL_ONE); shafts?.draw()
        }
        glDepthMask(true); glDisable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glEnable(GL_CULL_FACE)
        camX = savX; camY = savY; camZ = savZ
    }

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
        if (ph != Workshop.Phase.MENU && ph != Workshop.Phase.CLOSING) shotInit = false
        val k = 1f - exp(-dt * 3.0f)
        val fz = lay?.f("floor", 0.95f) ?: 0.95f
        when (ph) {
            Workshop.Phase.ARRIVING -> {
                val u = (Workshop.t / Workshop.ARRIVE_S).coerceIn(0f, 1f)
                val cx = -6.5f + 3.5f * u; val cy = -5.6f + 0.6f * u; val cz = fz + 2.6f - 0.4f * u
                camX += (cx - camX) * k; camY += (cy - camY) * k; camZ += (cz - camZ) * k
                tgtX += (bx - tgtX) * k * 1.5f; tgtY += (0f - tgtY) * k; tgtZ += (1.0f - tgtZ) * k
                shift += (0f - shift) * k; shiftY += (0f - shiftY) * k
            }
            Workshop.Phase.LIFTING -> {
                val c = lay?.v("cam") ?: floatArrayOf(-6f, -6f, 3.4f)
                camX += (c[0] - camX) * k * 0.7f; camY += (c[1] - camY) * k * 0.7f; camZ += (c[2] + 0.6f - camZ) * k * 0.7f
                tgtX += (bx - tgtX) * k; tgtY += (0f - tgtY) * k; tgtZ += (bz + 0.9f - tgtZ) * k
                shift += (0f - shift) * k; shiftY += (0f - shiftY) * k
            }
            else -> menuCamera(dt, bx, bz, len, fz, lay)
        }
        Mat4.lookAt(camX, camY, camZ, tgtX, tgtY, tgtZ, 0f, 0f, 1f, view)
        Mat4.perspective(Math.toRadians(52.0).toFloat(), w.toFloat() / h, 0.12f, 120f, proj)
        proj[8] += shift; proj[9] += shiftY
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
        // the wake follows the boat while she is under way; after she stops it dies away over ~4 s
        val sp = if (ph == Workshop.Phase.ARRIVING) p[3] else 0f
        wakeT = if (sp > 0.3f) 1f else max(0f, wakeT - dt / 4f)
        if (bz > 0.2f) wakeT = 0f
        glUniform4f(wp.loc("uWake"), bx, p[1], p[2], sp); wp.f("uWakeT", wakeT)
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

    // ---------------------------------------------------------------- the menu camera
    // A shot = where it looks (along the boat, height) and from where (yaw round it, pitch, distance). "overview" is
    // the free one, under the finger (orbit, pinch); the others are fixed close-ups of the part the job is about (the
    // engines from astern, the lights from the bow, the paint from low on the side...). Going from one to another
    // the camera travels on the sphere round the boat - yaw, pitch, distance and target eased together - and is pushed
    // out of a box round the hull, so it never passes through it.
    private class Shot(var tx: Float = 0f, var tz: Float = 0f, var yaw: Float = 0f, var pitch: Float = 0f, var r: Float = 6f)
    private val shotFrom = Shot(); private val shotNow = Shot(); private val shotWant = Shot()
    private var shotT = 1f; private var shotInit = false
    private fun want(part: String, bz: Float, len: Float, out: Shot) {
        val sheer = bz + sheerMid
        val half = PI.toFloat() / 2f
        when (part) {
            "motor", "stern" -> { out.tx = -len * 0.5f; out.tz = sheer - 0.1f; out.yaw = PI.toFloat() * 0.84f; out.pitch = 0.24f; out.r = 2.3f + len * 0.22f }
            "bow" -> { out.tx = len * 0.36f; out.tz = sheer + 0.05f; out.yaw = 0.5f; out.pitch = 0.3f; out.r = 2.4f + len * 0.3f }
            "deck", "cabin" -> { out.tx = 0f; out.tz = sheer + 0.15f; out.yaw = -0.95f; out.pitch = 0.78f; out.r = 2.6f + len * 0.55f }
            "paint", "hull" -> { out.tx = 0f; out.tz = bz + sheerMid * 0.55f; out.yaw = -half - 0.22f; out.pitch = 0.16f; out.r = 2.2f + len * 0.78f }
            "name" -> { out.tx = -len * 0.3f; out.tz = sheer - 0.15f; out.yaw = -half - 0.42f; out.pitch = 0.16f; out.r = 1.8f + len * 0.32f }
            "number" -> { out.tx = len * 0.22f; out.tz = sheer - 0.2f; out.yaw = -half + 0.35f; out.pitch = 0.16f; out.r = 1.9f + len * 0.32f }
            else -> {
                // the free view: wider, the whole boat on the stage, under the finger
                if (!Controls.dealerDragging) { Controls.dealerYaw += Controls.dealerSpin * dt0; Controls.dealerSpin *= exp(-dt0 * 2.5f) }
                out.tx = 0f; out.tz = sheer - 0.15f
                out.yaw = -0.9f + Controls.dealerYaw
                out.pitch = (0.3f + Controls.dealerPitch - 0.28f).coerceIn(0.04f, 1.15f)
                out.r = (2.6f + len * 0.9f) / sqrt(Controls.wsStageK.coerceIn(0.4f, 1f)) * Controls.dealerZoom
            }
        }
    }
    private var dt0 = 0f
    private fun wrapPi(a: Float): Float { var v = a; while (v > PI) v -= 2f * PI.toFloat(); while (v < -PI) v += 2f * PI.toFloat(); return v }
    private fun menuCamera(dt: Float, bx: Float, bz: Float, len: Float, fz: Float, lay: Layout?) {
        dt0 = dt
        val part = Controls.wsPart
        if (!shotInit) {
            // from wherever the lift left the camera
            shotInit = true
            val dx = camX - tgtX; val dy = camY - tgtY; val dz = camZ - tgtZ; val d = max(0.5f, sqrt(dx * dx + dy * dy + dz * dz))
            shotNow.tx = tgtX - bx; shotNow.tz = tgtZ; shotNow.yaw = atan2(dy, dx); shotNow.pitch = asin((dz / d).coerceIn(-1f, 1f)); shotNow.r = d
            lastPart = ""
        }
        if (part != lastPart) {
            lastPart = part; shotT = 0f
            shotFrom.tx = shotNow.tx; shotFrom.tz = shotNow.tz; shotFrom.yaw = shotNow.yaw; shotFrom.pitch = shotNow.pitch; shotFrom.r = shotNow.r
        }
        want(part, bz, len, shotWant)
        shotT = min(1f, shotT + dt / 1.05f)
        val e = shotT * shotT * shotT * (shotT * (shotT * 6f - 15f) + 10f)     // smootherstep: no jolt at either end
        if (shotT >= 1f) {
            // settled: follow the wanted shot directly (the finger, the zoom) with a light easing
            val kk = 1f - exp(-dt * 9f)
            shotNow.tx += (shotWant.tx - shotNow.tx) * kk; shotNow.tz += (shotWant.tz - shotNow.tz) * kk
            shotNow.yaw += wrapPi(shotWant.yaw - shotNow.yaw) * kk; shotNow.pitch += (shotWant.pitch - shotNow.pitch) * kk; shotNow.r += (shotWant.r - shotNow.r) * kk
        } else {
            shotNow.tx = shotFrom.tx + (shotWant.tx - shotFrom.tx) * e; shotNow.tz = shotFrom.tz + (shotWant.tz - shotFrom.tz) * e
            shotNow.yaw = shotFrom.yaw + wrapPi(shotWant.yaw - shotFrom.yaw) * e
            shotNow.pitch = shotFrom.pitch + (shotWant.pitch - shotFrom.pitch) * e
            // swing out a little on the way (an arc round the boat, not a cut across it)
            shotNow.r = shotFrom.r + (shotWant.r - shotFrom.r) * e + sin(e * PI.toFloat()) * len * 0.18f
        }
        tgtX = bx + shotNow.tx; tgtY = 0f; tgtZ = shotNow.tz
        var cx = tgtX + cos(shotNow.yaw) * cos(shotNow.pitch) * shotNow.r
        var cy = tgtY + sin(shotNow.yaw) * cos(shotNow.pitch) * shotNow.r
        var cz = tgtZ + sin(shotNow.pitch) * shotNow.r
        // never inside the boat: out of an ellipsoid round the hull (centre bx, mid height)
        val ax = len * 0.5f + 0.7f; val ay = 1.6f; val az = 1.6f; val mz = bz + sheerMid * 0.5f
        val qx = (cx - bx) / ax; val qy = cy / ay; val qz = (cz - mz) / az
        val q = sqrt(qx * qx + qy * qy + qz * qz)
        if (q < 1f) { val f = 1f / max(q, 0.05f); cx = bx + (cx - bx) * f; cy *= f; cz = mz + (cz - mz) * f }
        cx = cx.coerceIn(-9.4f, 9.4f); cy = cy.coerceIn(-7.5f, 7.5f); cz = cz.coerceIn(fz + 0.45f, (lay?.f("crane_z", 6.8f) ?: 6.8f) - 0.3f)
        camX = cx; camY = cy; camZ = cz
        val ks = 1f - exp(-dt * 3f)
        shift += (Controls.dealerShift - shift) * ks; shiftY += (Controls.wsShiftY - shiftY) * ks
    }
    private data class Quad(val a: Float, val b: Float, val c: Float, val d: Float)

    private fun boatMatrix(bx: Float, bz: Float) {
        val bob = if (bz < 0.05f) 0.03f * sin(time * 1.3f) else 0f
        val h = hull
        // under way (the arrival): the bow lifts a little with the speed and she leans into the S
        val sp = if (bz < 0.05f) Workshop.pose[3] else 0f
        val pitch = -0.011f * sp + 0.006f * sin(time * 1.7f)
        val roll = Workshop.pose[2] * 0.8f + 0.008f * sin(time * 1.1f)
        val by = if (bz < 0.05f) Workshop.pose[1] else 0f
        if (h != null) ht.set(bx, by, bz + bob, Workshop.pose[2], pitch, roll, 1f, h.centre, model)
        else ht.set(bx, by, bz + bob, Workshop.pose[2], pitch, roll, Boat.SCALE, Boat.MESH_CX, model)
    }

    private fun setCommon(pr: Program, m: FloatArray, outK: Float, mirrorPass: Boolean) {
        pr.use(); pr.mat4("uVP", m); pr.vec3("uCam", camX, camY, camZ); pr.f("uOut", outK); pr.f("uTime", time)
        pr.f("uMirror", if (mirrorPass) 1f else 0f); pr.f("uClip", -0.02f)
        glUniform4fv(pr.loc("uSpotP"), 12, spotP, 0); glUniform4fv(pr.loc("uSpotD"), 12, spotD, 0); pr.i("uSpots", nSpots)
        // high texture units: the hall is drawn inside the city's pass and must not unbind the city's textures
        glActiveTexture(GL_TEXTURE14); glBindTexture(GL_TEXTURE_2D, atlas); pr.i("uAtlas", 14)
        glActiveTexture(GL_TEXTURE15); glBindTexture(GL_TEXTURE_2D, look.tex); pr.i("uDecal", 15); glActiveTexture(GL_TEXTURE0)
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
        val o0 = Workshop.innerDoor; val open = o0 * o0 * (3f - 2f * o0)     // slow, quick, slow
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

    /** The lifting rig (crane, travel lift, towers): at each of two stations a cable from the crane down to an
     *  upside-down T - a short stem, a long spreader bar across the boat - and from both ends of the bar a thick rubber
     *  strap hanging in a U into the water. The two stems are tied together by a beam. The boat drives in over the slack
     *  straps; the cables pull, the straps close round the hull (the U shrinks onto its sides and keel), then the whole
     *  thing comes up slowly with the boat in it. For the squero a timber cradle rises from under the water instead. */
    private var strapMesh: Mesh? = null; private var steelMesh: Mesh? = null
    private val segM = FloatArray(16)
    /** a flat bar from (x, y0, z0) to (x, y1, z1) in the y-z plane: [w] along x, [th] thick */
    private fun segYZ(pr: Program, mesh: Mesh, x: Float, y0: Float, z0: Float, y1: Float, z1: Float, w: Float, th: Float) {
        val dy = y1 - y0; val dz = z1 - z0; val l = sqrt(dy * dy + dz * dz); if (l < 1e-4f) return
        val ny = -dz / l; val nz = dy / l
        val m = segM
        m[0] = w; m[1] = 0f; m[2] = 0f; m[3] = 0f
        m[4] = 0f; m[5] = ny * th; m[6] = nz * th; m[7] = 0f
        m[8] = 0f; m[9] = dy; m[10] = dz; m[11] = 0f
        m[12] = x; m[13] = y0; m[14] = z0; m[15] = 1f
        pr.mat4("uModel", m); mesh.draw()
    }
    /** an axis-aligned box: centre x, y, bottom z, half sizes */
    private fun boxAt(pr: Program, mesh: Mesh, x: Float, y: Float, z: Float, hx: Float, hy: Float, h: Float) {
        val m = segM; m.fill(0f); m[0] = hx * 2f; m[5] = hy * 2f; m[10] = h; m[12] = x; m[13] = y; m[14] = z; m[15] = 1f
        pr.mat4("uModel", m); mesh.draw()
    }
    private val hugY = FloatArray(9); private val hugZ = FloatArray(9)
    /** the hull's section at world x (the boat at the berth, heading 0): half-widths at 9 heights, sheer to keel */
    private fun section(wx: Float, bx: Float, bz: Float): Boolean {
        val sh = look.hullShape ?: return false
        val h = hull
        val sc = if (h != null) 1f else Boat.SCALE; val centre = h?.centre ?: Boat.MESH_CX
        val mx = ((wx - bx) / sc + centre).coerceIn(sh.x0 + 0.05f * sh.length, sh.x1 - 0.05f * sh.length)
        val top = sh.sheerAt(mx)
        var keel = top
        var z = top; val stp = (sh.z1 - sh.z0) / 60f
        while (z > sh.z0) { if (sh.halfAt(mx, z) > 0.02f / sc) keel = z; z -= stp }
        for (i in 0 until 9) {
            val zz = top + (keel - top) * i / 8f
            hugY[i] = (sh.halfAt(mx, zz) * sc + 0.035f) * (if (i == 8) 0f else 1f)
            hugZ[i] = bz + zz * sc - (if (i == 8) 0.04f else 0f)
        }
        // a hull narrowing to nothing at the keel line still gets a rounded bottom (the strap is not a knife)
        hugY[7] = max(hugY[7], 0.18f); hugY[6] = max(hugY[6], 0.3f)
        return true
    }
    private fun slings(pr: Program, bx: Float, bz: Float) {
        val lay = layout ?: return
        val box = unitBox ?: return; val rod = unitRod ?: return
        val strap = strapMesh ?: Mesh(BoatDress.Out().also { BoatDress.box(it, 0f, 0f, 0.5f, 0.5f, 0.5f, 0.5f, -1.15f, floatArrayOf(0.07f, 0.07f, 0.075f)) }.result()).also { strapMesh = it }
        val steel = steelMesh ?: Mesh(BoatDress.Out().also { BoatDress.box(it, 0f, 0f, 0.5f, 0.5f, 0.5f, 0.5f, -1.5f, floatArrayOf(0.95f, 0.68f, 0.08f)) }.result()).also { steelMesh = it }
        val sx = lay.v("sling_x") ?: floatArrayOf(-2f, 1.5f)
        val top = lay.f("crane_z", 6.8f)
        val tight = Workshop.slings
        val bw = (hull?.let { BoatModels.byId(BoatGarage.active)?.beamM } ?: 1.9f) * 0.5f
        if (lay.lift == "cradle") {
            // the cradle rises with the boat from under the water
            for (x in sx) boxAt(pr, box, bx + x, 0f, bz - 1.15f, 0.11f, bw * 1.1f, 0.9f)
            return
        }
        // the rig hangs at the berth (the boat drives in under the bar and over the straps)
        val berth = Workshop.inBerthX
        val lift = bz
        val barZ = lift + sheerMid + 1.7f
        val reach = bw + 0.5f
        val stemTop = barZ + 0.55f
        for (x in sx) {
            val wx = berth + x
            // the cable from the trolley to the stem, the stem, the spreader bar, its end eyes
            boxAt(pr, rod, wx, 0f, stemTop, 0.012f, 0.012f, max(0.05f, top - stemTop))
            boxAt(pr, steel, wx, 0f, barZ, 0.07f, 0.07f, stemTop - barZ)
            boxAt(pr, steel, wx, 0f, barZ - 0.07f, 0.07f, reach + 0.08f, 0.14f)
            boxAt(pr, steel, wx, 0f, stemTop - 0.05f, 0.12f, 0.12f, 0.16f)
            // the strap: a U from one end of the bar to the other, slack in the water, then hugging the hull
            val ok = section(wx, bx, lift)
            val n = 19
            var py = -reach; var pz = barZ - 0.07f
            for (i in 1 until n) {
                // i 0 and 18: the bar ends; 1..17 down one side, under the keel, up the other
                val sideIdx = if (i <= 9) i - 1 else 17 - i          // 0..8 down, 8..0 up
                val sgn = if (i <= 9) -1f else 1f
                val t = sideIdx / 8f
                // slack: a deep U hanging from the bar ends into the water
                val slY = sgn * reach * (1f - 0.55f * t * t)
                val slZ = (barZ - 0.3f) + ((-1.5f) - (barZ - 0.3f)) * sqrt(t)
                var y: Float; var z: Float
                if (i == n - 1) { y = reach; z = barZ - 0.07f }
                else if (ok) {
                    val hy = sgn * hugY[sideIdx]; val hz = hugZ[sideIdx]
                    y = slY + (hy - slY) * tight; z = slZ + (hz - slZ) * tight
                } else { y = slY; z = slZ }
                segYZ(pr, strap, wx, py, pz, y, z, 0.16f, 0.028f)
                py = y; pz = z
            }
        }
        // the beam that ties the two stems together (the rig stays square)
        if (sx.size >= 2) {
            val x0 = berth + sx.minOrNull()!!; val x1 = berth + sx.maxOrNull()!!
            val m = segM; m.fill(0f); m[0] = x1 - x0; m[5] = 0.12f; m[10] = 0.12f; m[12] = (x0 + x1) / 2f; m[13] = 0f; m[14] = stemTop - 0.18f; m[15] = 1f
            pr.mat4("uModel", m); steel.draw()
        }
    }
}
