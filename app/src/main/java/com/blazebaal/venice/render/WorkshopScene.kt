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
                         val hull: HullModel?, val starter: FloatArray?, val outboard: FloatArray?, /** the sheet of its pictures */ val sheet: Etc.Data?) {
        val feed = MeshFeed(listOf(interior, glass, shafts, outboard, hull?.data, hull?.glass, starter))
    }

    private fun sheetOf(hi: Boolean) = if (hi) "workshop/ws_atlas.etc" else "workshop/ws_atlas_lo.etc"
    @Volatile private var loaded: Loaded? = null
    @Volatile private var loading: String? = null
    var siteId: String? = null; private set
    var layout: Layout? = null; private set
    private var tier = -1
    private var interior: Mesh? = null; private var glassM: Mesh? = null; private var shafts: Mesh? = null
    private var hull: HullModel? = null; private var starter: Mesh? = null; private var starterData: FloatArray? = null; private var outboard: Mesh? = null
    private val detailNames = listOf("engine_base", "engine_cowl", "engine_powerhead", "engine_prop3", "engine_prop4", "engine_prop5", "engine_diesel", "engine_ecu_stock", "engine_ecu_sport", "engine_exhaust_stock", "engine_exhaust_sport", "engine_jack")
    private val details = arrayOfNulls<Mesh>(detailNames.size)
    @Volatile private var decodedDetails: List<FloatArray?>? = null
    @Volatile private var detailLoading = false
    private fun loadEngineDetails() {
        if (details[0] != null || detailLoading) return
        val decoded = decodedDetails
        if (decoded != null) {
            decodedDetails = null
            decoded.forEachIndexed { i, d -> if (d != null) details[i] = Mesh(d) }
        } else {
            detailLoading = true
            Thread {
                try { decodedDetails = detailNames.map { n -> readMeshFloats(ctx, "workshop/$n.mesh")?.also { MeshIndex.prepare(it) } } }
                catch (e: Exception) { android.util.Log.e("Venice", "engine workshop details", e) }
                finally { detailLoading = false }
            }.apply { name = "workshop-engine-detail"; priority = Thread.MIN_PRIORITY + 1 }.start()
        }
    }
    private var wire = 0f; private var openCowl = 0f; private var propPull = 0f
    private var displayMods: BoatMods? = null
    private var swap = 0f
    private var swapOut = false
    private var propSwap = false
    private var swapFrom: BoatMods? = null
    private var swapTo: BoatMods? = null
    private var viewTab = -1
    private var exitProp = false
    private var componentT = 1f
    private var componentKey = ""
    private var oldComponentLevel = 0
    private var newComponentLevel = 0
    private fun smooth(v: Float) = v * v * (3f - 2f * v)
    private fun propMatrix(pull: Float, y: Float, z: Float): FloatArray {
        val angle = pull * 4f * PI.toFloat()
        val r = Mat4.identity().also { it[5] = cos(angle); it[6] = sin(angle); it[9] = -sin(angle); it[10] = cos(angle) }
        return Mat4.mul(Mat4.translation(-0.49f * pull, y, -0.655f + z), Mat4.mul(r, Mat4.translation(0f, 0f, 0.655f)))
    }
    private var particleP: Program? = null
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
                loaded = Loaded(site, hi, inter, gl, sh, Layout(kv, lift, name), hm, st, readMeshFloats(ctx, "dealer/outboard.mesh"), if (atlas == 0 || atlasHi != (if (hi) 1 else 0)) Etc.read(ctx, sheetOf(hi)) else null)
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
    /** 0..1, for the loading screen */ val progress: Float get() = if (ready) 1f else loaded?.let { 0.5f + 0.5f * it.feed.progress } ?: 0.15f
    /** GL thread: uploads what was decoded */
    fun upload(): Boolean {
        val l = loaded ?: return ready
        if (!l.feed.step()) return ready
        loaded = null
        releaseMeshes()
        val fd = l.feed
        interior = fd.take(l.interior); glassM = fd.take(l.glass); shafts = fd.take(l.shafts)
        outboard = fd.take(l.outboard)
        l.hull?.upload(fd); hull = l.hull
        starterData = l.starter; starter = fd.take(l.starter)
        // the gunwale amidships (the camera looks at the deck from just above it)
        (l.hull?.data ?: l.starter)?.let { d -> val sh = BoatDress.Shape(d, if (l.hull != null) 1f else Boat.SCALE); sheerMid = sh.sheerAt((sh.x0 + sh.x1) / 2) * (if (l.hull != null) 1f else Boat.SCALE) }
        layout = l.layout; siteId = l.id; tier = if (l.hi) 1 else 0; boatId = BoatGarage.active
        if (atlas == 0 || atlasHi != tier) {
            if (atlas != 0) glDeleteTextures(1, intArrayOf(atlas), 0)
            atlas = (l.sheet ?: Etc.read(ctx, sheetOf(l.hi)))?.let { Etc.upload(it, repeat = false, aniso = if (l.hi) 4f else 1f) } ?: 0; atlasHi = tier
        }
        Workshop.inDoorX = l.layout.f("door_x", -10f); Workshop.inBerthX = l.layout.v("berth")?.get(0) ?: 0f
        Workshop.boatLen = l.hull?.length ?: BoatModels.STARTER.lengthM
        // high enough to see the bottom from a natural angle (the antifouling), under the crane with room for the rig
        val craneZ = l.layout.f("crane_z", 6.8f)
        Workshop.liftH = if (l.layout.lift == "cradle") 1.4f else (craneZ - 4.0f).coerceIn(2.0f, 3.0f)
        return true
    }
    private fun releaseMeshes() {
        interior?.release(); glassM?.release(); shafts?.release(); outboard?.release(); starter?.release(); hull?.release()
        interior = null; glassM = null; shafts = null; outboard = null; starter = null; hull = null; starterData = null
        details.indices.forEach { details[it]?.release(); details[it] = null }
        displayMods = null; swapFrom = null; swapTo = null; viewTab = -1; exitProp = false; componentKey = ""; swap = 0f; swapOut = false; wire = 0f; openCowl = 0f; propPull = 0f
        look.release()
    }
    fun release() {
        releaseMeshes(); loaded?.feed?.drop(); loaded = null; tier = -1; siteId = null
        refl?.release(); refl = null; waterQuad?.release(); waterQuad = null; unitBox?.release(); unitBox = null; unitRod?.release(); unitRod = null
        strapMesh?.release(); strapMesh = null; steelMesh?.release(); steelMesh = null
        if (atlas != 0) { glDeleteTextures(1, intArrayOf(atlas), 0); atlas = 0 }
    }
    fun lost() { loaded?.feed?.forget(); cone = null; lampM = null; backP = null; backQ = null; backdrop = 0; interior = null; glassM = null; shafts = null; outboard = null; starter = null; hull = null; refl = null; waterQuad = null; unitBox = null; unitRod = null
        // the rig's yellow steel and its straps too: kept across a lost GL context they drew nothing, so after the app had
        // been in the background the crane's bars and cables were missing in every yard
        strapMesh = null; steelMesh = null
        details.fill(null); swapFrom = null; swapTo = null; viewTab = -1; exitProp = false; componentKey = ""; displayMods = null; wire = 0f; swap = 0f; swapOut = false; openCowl = 0f; propPull = 0f; particleP = null; atlas = 0; prog = null; waterP = null; shaftP = null; tier = -1; siteId = null; look.lost() }
    val tierLoaded get() = tier

    // ---------------------------------------------------------------- shaders
    private val VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aN; layout(location=2) in vec2 aUv; layout(location=3) in vec4 aA;
uniform mat4 uVP; uniform mat4 uModel;
out vec3 vW; out vec3 vN; out vec4 vA; out vec2 vUv; out vec3 vL; out vec3 vBary;
void main() {
    vec4 w = uModel * vec4(aP, 1.0);
    vW = w.xyz; vN = mat3(uModel) * aN; vA = aA; vUv = aUv; vL = aP;
    int k = gl_VertexID % 3;
    vBary = vec3(k == 0 ? 1.0 : 0.0, k == 1 ? 1.0 : 0.0, k == 2 ? 1.0 : 0.0);
    gl_Position = uVP * w;
}"""
    private fun fs(spots: Int) = """#version 300 es
precision highp float;
in vec3 vW; in vec3 vN; in vec4 vA; in vec2 vUv; in vec3 vL;
uniform vec3 uCam; uniform float uBaked; uniform float uOut; uniform float uTime; uniform float uClip; uniform float uMirror;
uniform vec4 uSpotP[$spots]; uniform vec4 uSpotD[$spots]; uniform int uSpots;
uniform sampler2D uAtlas; uniform sampler2D uDecal; uniform vec3 uTileMean[16]; uniform float uTileM[16]; uniform float uAtlasPx;
uniform float uRecolor; uniform vec4 uRecolorFrom[6]; uniform vec4 uPaint[6];
uniform vec4 uInspectPlane; uniform float uCutEngine; uniform float uGlassDark; uniform float uWire; uniform float uHero; uniform float uHeroFade; uniform float uHeroPaint; uniform vec3 uHeroCowl; in vec3 vBary;
out vec4 o;
vec3 env(vec3 r) {
    // the workshop seen in a gloss: the roof lights above, the dim walls round, the open door bright
    float up = r.z;
    vec3 c = mix(vec3(0.16, 0.17, 0.18), vec3(0.55, 0.58, 0.62), smoothstep(0.3, 0.95, up));
    c += vec3(0.9, 0.92, 0.95) * 0.8 * pow(max(0.0, sin(r.x * 7.0 + r.y * 3.0)), 40.0) * step(0.55, up);
    c += vec3(0.65, 0.72, 0.82) * 0.4 * smoothstep(0.7, 1.0, -r.x) * smoothstep(0.4, 0.0, abs(up - 0.15));
    return c;
}
vec3 wireColor() {
    vec3 fw = max(fwidth(vBary), vec3(0.0001));
    vec3 a = smoothstep(vec3(0.0), fw * 1.1, vBary);
    float e = 1.0 - min(a.x, min(a.y, a.z));
    float dotK = smoothstep(0.91, 0.99, max(vBary.x, max(vBary.y, vBary.z)));
    float pulse = 0.50 + 0.25 * sin(vW.z * 2.4 + vW.x * 0.9 - uTime * 1.7);
    float wave = pow(max(0.0, sin(vW.z * 1.3 + vW.x * 0.24 - uTime * 1.25)), 12.0);
    float sweep = sin(uWire * 3.14159) * exp(-pow((fract(vW.z * 0.12 + 0.13) - uWire) * 7.0, 2.0));
    return vec3(0.86, 0.90, 0.96) * (e * (pulse * 0.48 + wave * 0.20 + sweep * 1.2) + dotK * 0.25);
}
void main() {
    if (uMirror > 0.5 && vW.z < uClip) discard;
    // An inspection cutaway, not a physical wall collision. Remove foreground geometry
    // progressively as the environment turns into its wireframe.
    if (uWire > .01 && dot(uInspectPlane.xyz,vW) < uInspectPlane.w) discard;
    if (uCutEngine > 0.5 && vL.x < 0.0 && abs(vL.y) < 0.42 && vL.z > -0.9) discard;
    vec3 wc = uWire > 0.001 ? wireColor() : vec3(0.0);
    if (uWire > 0.999) { o = vec4(wc, 1.0); return; }
    vec4 A = vA;
    if (uRecolor > 0.5 && A.x < 0.0) {
        for (int i = 0; i < 6; i++) if (abs(A.x - uRecolorFrom[i].x) < 0.02 && all(lessThan(abs(A.yzw - uRecolorFrom[i].yzw), vec3(0.007)))) { A = uPaint[i]; break; }
    }
    float code = A.x;
    if (code > 249.5 && code < 260.5) { vec4 d = texture(uDecal, vUv); if (d.a < 0.5) discard; A = vec4(-1.5, d.rgb); code = -1.5; }
    vec3 col = A.yzw;
    if (code > 99.5 || (code > -0.99 && code < -0.01)) { o = vec4(mix(pow(col, vec3(2.2)) * 1.6 * uOut, wc, uWire), 1.0); return; }
    vec3 n = normalize(vN); if (!gl_FrontFacing) n = -n;
    vec3 v = normalize(uCam - vW);
    if (uHero > 0.5) {
        if (uHeroFade < .999 && fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(.06711056,.00583715)))) > uHeroFade) discard;
        if (uHeroPaint > .5 && abs(vA.x+1.75)<.02 && abs(vA.y-.44)<.015) col=uHeroCowl;
        if (uHeroPaint > 1.5 && abs(vA.x+1.7)<.02 && vA.y>.9) col=uHeroCowl;
        float g = clamp(-1.0 - code, 0.0, 0.92);
        vec3 key = normalize(vec3(-0.60, 0.45, 0.87));
        vec3 fill = normalize(vec3(0.25, -0.78, 0.45));
        float diffuse = 0.20 + 0.72 * max(0.0, dot(n,key)) + 0.36 * max(0.0,dot(n,fill));
        float s = pow(max(0.0,dot(n,normalize(key+v))), mix(18.0,110.0,g)) * g;
        float rim = pow(1.0-max(0.0,dot(n,v)),3.0)*g;
        vec3 albedo = pow(clamp(col,0.0,1.0),vec3(2.2));
        vec3 lit = albedo * diffuse + vec3(0.65,0.78,0.90) * (s * .16 + rim * .045);
        o = vec4(lit * min(uOut, 1.0) * 0.78,1.0); return;
    }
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
    o = vec4(mix((base + spec) * uOut, wc, uWire), 1.0);
}"""
    private val WATER_VS = """#version 300 es
layout(location=0) in vec2 aP;
uniform mat4 uVP; out vec3 vW;
void main() { vW = vec3(aP, 0.0); gl_Position = uVP * vec4(vW, 1.0); }"""
    private val WATER_FS = """#version 300 es
precision highp float;
in vec3 vW;
uniform vec3 uCam; uniform float uTime; uniform float uOut; uniform sampler2D uRefl; uniform float uHasRefl; uniform vec2 uScreen;
uniform vec4 uSpotP[4]; uniform vec3 uLed; uniform vec3 uBoat; uniform vec4 uWake; uniform float uWakeT; uniform float uWire;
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
    vec2 grid = abs(fract(p * 0.8 - 0.5) - 0.5);
    float line = 1.0 - smoothstep(0.0, 0.012, min(grid.x, grid.y));
    o = vec4(mix(c * uOut, vec3(0.34, 0.37, 0.40) * line, uWire), 1.0);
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
        particleP = Program("""#version 300 es
uniform mat4 uVP; uniform float uTime; uniform float uX;
float hash(float n) { return fract(sin(n * 127.1) * 43758.5453); }
void main() {
    float i = float(gl_VertexID);
    vec3 p = vec3(uX + (hash(i + 1.0) - 0.5) * 15.0, (hash(i + 2.0) - 0.5) * 12.0, 0.4 + 5.0 * fract(hash(i + 3.0) + uTime * 0.045));
    p.xy += vec2(sin(uTime * 0.68 + i), cos(uTime * 0.52 + i)) * 0.55;
    gl_Position = uVP * vec4(p, 1.0); gl_PointSize = 1.5 + hash(i + 4.0) * 1.8;
}""", """#version 300 es
precision mediump float;
uniform float uK; out vec4 o;
void main() { float a = max(0.0, 1.0 - length(gl_PointCoord - 0.5) * 2.0); o = vec4(vec3(a * uK * 0.65), 1.0); }
""", "workshopParticles")
        // the atlas tiles' metres and mean colours (tools/blender/workshops/atlas_meta.json, means measured at build)
        try {
            val txt = ctx.assets.open("workshop/atlas_meta.txt").bufferedReader().readLines()
            for (l in txt) { val p = l.trim().split(Regex("\\s+")); if (p.size < 5) continue; val t = p[0].toInt(); tileM[t] = p[1].toFloat(); tileMean[t * 3] = p[2].toFloat(); tileMean[t * 3 + 1] = p[3].toFloat(); tileMean[t * 3 + 2] = p[4].toFloat() }
        } catch (e: Exception) { for (t in 0 until 16) { tileM[t] = 2f; tileMean[t * 3] = 0.25f; tileMean[t * 3 + 1] = 0.25f; tileMean[t * 3 + 2] = 0.25f } }
        units()
    }
    /** the shared little meshes (water sheet, unit box, unit rod): rebuilt whenever a release dropped them - they were
     *  only made with the programs, so after leaving one yard for another the lifting rig and the basin's water were
     *  gone for good */
    private fun units() {
        if (waterQuad != null && unitBox != null && unitRod != null) return
        val bw = 3.3f
        // the basin, and out of the door a wide sheet of water to the picture of the real spot
        waterQuad = Mesh(floatArrayOf(-56f, -bw, 12f, -bw, 12f, bw, -56f, -bw, 12f, bw, -56f, bw,
            -56f, -40f, -10.2f, -40f, -10.2f, -bw, -56f, -40f, -10.2f, -bw, -56f, -bw,
            -56f, bw, -10.2f, bw, -10.2f, 40f, -56f, bw, -10.2f, 40f, -56f, 40f), 2, intArrayOf(2))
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
        // the show lights (aimed at the boat once it is up) go first: they are what lights the boat
        for (k in 0 until showN) all.add(k, floatArrayOf(showP[k * 3], showP[k * 3 + 1], showP[k * 3 + 2], showT[k * 3], showT[k * 3 + 1], showT[k * 3 + 2], 1.9f, 0.9f))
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
        setCommon(pr, vpL, outK, false); pr.f("uWire", 0f)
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
        val mid = BoatGarage.active; val requested = Controls.wsPreview ?: BoatGarage.modsOf(mid)
        val active = Workshop.engineView >= 0 && ph == Workshop.Phase.MENU
        // Load on the way up the lift, not in the open-world workshop shell.
        if (ph == Workshop.Phase.LIFTING || active) loadEngineDetails()
        val wTarget = if (active && details[0] != null) 1f else 0f
        fun approach(v: Float, target: Float, duration: Float): Float = if (v < target) min(target, v + dt / duration) else max(target, v - dt / duration)
        val fitted = BoatGarage.modsOf(mid)
        val targetTab = if (active) Workshop.engineView else -1
        // On leaving the prop page, discard its preview and refit the installed part before moving the camera.
        if (viewTab == 1 && targetTab != 1 && propPull > 0.001f) exitProp = true
        if (!exitProp) viewTab = targetTab
        val desired = if (exitProp) fitted else requested
        val current = displayMods ?: fitted
        val propDifferent = current.inGroup("prop") != desired.inGroup("prop")
        propPull = approach(propPull, if (viewTab == 1 && (!exitProp && (!Workshop.enginePropSeated || propDifferent) || exitProp && propDifferent)) 1f else 0f, 0.48f)
        if (exitProp && !propDifferent && propPull <= 0.001f && swap <= 0.001f) { exitProp = false; viewTab = targetTab }
        wire = approach(wire, if (exitProp) 1f else wTarget, 0.65f)
        openCowl = approach(openCowl, if (viewTab >= 2) 1f else 0f, 0.65f)
        if (!active && !exitProp) { displayMods = requested; swap = 0f; swapOut = false; swapFrom = null; swapTo = null; componentKey = ""; componentT = 1f }
        else {
            if (displayMods == null) displayMods = fitted
            val shown = displayMods!!
            val different = shown.engine != desired.engine || shown.engineCount != desired.engineCount || shown.inGroup("prop") != desired.inGroup("prop")
            if (different && !swapOut && swap <= 0.001f) { swapOut = true; swapFrom = shown; swapTo = desired; propSwap = shown.engine == desired.engine && shown.engineCount == desired.engineCount }
            if (swapOut) {
                swap = min(1f, swap + dt / 0.38f)
                if (swap >= 1f) { displayMods = swapTo ?: desired; swapOut = false }
            } else {
                swap = max(0f, swap - dt / 0.42f)
                if (swap <= .001f) { swapFrom = null; swapTo = null; if (!different) displayMods = desired }
            }
            val key = when (Controls.wsPart) { "engine_ecu" -> "ecu"; "engine_exhaust" -> "exhaust"; "engine_jack" -> "jack_plate"; else -> "" }
            val old = fitted.level(key); val next = desired.level(key)
            if (viewTab == 2 && key.isNotEmpty()) {
                if (key != componentKey || next != newComponentLevel) { componentKey = key; oldComponentLevel = old; newComponentLevel = next; componentT = 0f }
                componentT = min(1f, componentT + dt / 0.72f)
            } else { componentKey = ""; componentT = 1f }
        }
        val mods = displayMods ?: requested
        val hullData = hull?.data ?: starterData
        if (hullData != null) look.update(mid, mods, hullData, if (hull != null) 1f else Boat.SCALE)
        // ---- the camera
        if (ph != Workshop.Phase.MENU && ph != Workshop.Phase.CLOSING) shotInit = false
        val k = 1f - exp(-dt * 3.0f)
        val fz = lay?.f("floor", 0.95f) ?: 0.95f
        when (ph) {
            Workshop.Phase.ARRIVING -> {
                // already in the hall: from the corner by the door, watching the boat come in through it and settle
                val dx0 = Workshop.inDoorX
                val cx = dx0 + 3.2f + 0.8f * (Workshop.t / 6f).coerceIn(0f, 1f); val cy = -5.4f; val cz = fz + 2.6f
                if (Workshop.t < 0.05f) { camX = cx; camY = cy; camZ = cz; tgtX = bx; tgtY = p[1]; tgtZ = 1.0f }
                val k2 = 1f - exp(-dt * 2.2f)
                camX += (cx - camX) * k2; camY += (cy - camY) * k2; camZ += (cz - camZ) * k2
                tgtX += (bx - tgtX) * k2 * 1.5f; tgtY += (p[1] - tgtY) * k2; tgtZ += (1.0f - tgtZ) * k2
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
        Mat4.perspective(Math.toRadians(52.0).toFloat(), w.toFloat() / h, if (viewTab >= 0) .22f else .12f, 120f, proj)
        proj[8] += shift; proj[9] += shiftY
        Mat4.mul(proj, view, vp)
        showLights(dt, bx, bz, len, fz)
        stepDt = dt.coerceIn(1f / 240f, 1f / 30f)
        if (ph == Workshop.Phase.ARRIVING && Workshop.t < 0.05f) { chain[0].reset(); chain[1].reset() }
        rig(bx, 0f, bz, len, if (simple) 6 else if (quality <= 1) 8 else 12)
        // light: no mirrored pass (the hall is a menu backdrop; it must not heat the phone)
        val hiTier = false
        var hasRefl = false
        if (hiTier) {
            val rw = max(64, w / 2); val rh = max(64, h / 2)
            val r = refl?.takeIf { it.w == rw && it.h == rh } ?: run { refl?.release(); Target(rw, rh, false, true).also { refl = it } }
            val prev = IntArray(1); glGetIntegerv(GL_FRAMEBUFFER_BINDING, prev, 0)
            r.bind(); glClearColor(0.02f, 0.02f, 0.03f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            glFrontFace(GL_CW); drawAll(Mat4.mul(vp, mirror), outK, true, mods); glFrontFace(GL_CCW)
            glBindFramebuffer(GL_FRAMEBUFFER, prev[0]); glViewport(0, 0, w, h); hasRefl = true
        }
        // the void round the hall: a dusky sky colour; out of the door the picture of the real spot (taken as you went in)
        glClearColor(0.10f * outK * (1f - wire), 0.12f * outK * (1f - wire), 0.15f * outK * (1f - wire), 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        if (wire < 0.05f) drawBackdrop(vp, outK)
        drawAll(vp, outK, false, mods)
        // ---- the water of the basin
        val wp = waterP!!
        wp.use(); wp.mat4("uVP", vp); wp.vec3("uCam", camX, camY, camZ); wp.f("uTime", time); wp.f("uOut", outK)
        wp.f("uWire", wire); wp.f("uHasRefl", if (hasRefl) 1f else 0f); glUniform2f(wp.loc("uScreen"), w.toFloat(), h.toFloat())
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
        units(); waterQuad?.draw()
        // ---- glass, the boat's glass (tinted by the workshop), the shafts
        glEnable(GL_BLEND); glDepthMask(false)
        val pr = prog!!; pr.use()
        glBlendColor(0f, 0f, 0f, 0.14f); glBlendFunc(GL_CONSTANT_ALPHA, GL_ONE_MINUS_CONSTANT_ALPHA)
        pr.mat4("uModel", ident); pr.f("uBaked", 1f); pr.f("uRecolor", 0f)
        pr.f("uWire", wire)
        glassM?.draw()
        hull?.glassMesh?.let { g ->
            glBlendColor(0f, 0f, 0f, 0.22f + 0.6f * look.glassDark)
            boatMatrix(bx, bz); pr.mat4("uModel", model); pr.f("uBaked", 0f); g.draw()
        }
        if (wire < 0.05f) showBeams(vp, outK, bx, bz, len)
        if (wire < 0.05f && !simple && quality >= 2) {
            val sp = shaftP!!; sp.use(); sp.mat4("uVP", vp); sp.mat4("uModel", ident); sp.f("uOut", outK); sp.f("uK", if (quality >= 2) 0.09f else 0.06f)
            glBlendFunc(GL_ONE, GL_ONE); shafts?.draw()
        }
        if (wire > 0.01f) particleP?.let { pp ->
            pp.use(); pp.mat4("uVP", vp); pp.f("uTime", time); pp.f("uX", bx); pp.f("uK", wire)
            glBlendFunc(GL_ONE, GL_ONE); glBindVertexArray(0); glDrawArrays(GL_POINTS, 0, if (simple) 100 else 240)
        }
        glDepthMask(true); glDisable(GL_BLEND)
        if (inspectionReady()) {
            // The monochrome workshop is the backdrop, not an occluder. Preserve its color;
            // reset depth so pillars, slings and hull can never hide the inspected subject.
            glClear(GL_DEPTH_BUFFER_BIT)
            setCommon(pr, vp, outK, false)
            pr.f("uBaked", 0f)
            boatMatrix(bx, bz)
            drawEngines(pr, mods, true, bx, bz)
        }
    }

    // ---------------------------------------------------------------- the menu camera
    // A shot = where it looks (along the boat, height) and from where (yaw round it, pitch, distance). "overview" is
    // the free one, under the finger (orbit, pinch); the others are fixed close-ups of the part the job is about (the
    // engines from astern, the lights from the bow, the paint from low on the side...). Going from one to another
    // the camera travels on the sphere round the boat - yaw, pitch, distance and target eased together - and is pushed
    // out of a box round the hull, so it never passes through it.
    private class Shot(var tx: Float = 0f, var ty: Float = 0f, var tz: Float = 0f, var yaw: Float = 0f, var pitch: Float = 0f, var r: Float = 6f)
    private val shotFrom = Shot(); private val shotNow = Shot(); private val shotWant = Shot()
    private var shotT = 1f; private var shotInit = false
    private var armR = 6f
    // The shots: each looks at a point ON the hull (its stern, its bow, low on its side for the antifouling...) from a
    // fixed distance OFF it - the same 3 m or so whatever the boat, so a bigger hull puts the camera further from its
    // middle, never closer to its detail. The finger can still turn round (and pinch) from any of them; changing the
    // part starts again from its shot.
    private fun want(part: String, bx: Float, bz: Float, len: Float, out: Shot) {
        val sh = look.hullShape
        val sc = if (hull != null) 1f else Boat.SCALE; val centre = hull?.centre ?: Boat.MESH_CX
        fun hx(mx: Float) = bx + (mx - centre) * sc
        val x0 = sh?.x0 ?: (centre - len / 2f / sc); val x1 = sh?.x1 ?: (centre + len / 2f / sc); val L = x1 - x0
        fun sheer(mx: Float) = bz + (sh?.sheerAt(mx) ?: (sheerMid / sc)) * sc
        fun half(mx: Float, wz: Float) = (sh?.halfAt(mx, (wz - bz) / sc) ?: (0.9f / sc)) * sc
        var keel = sheer(x0 + L / 2f); run { val m = x0 + L / 2f; var z = keel; while (z > bz - 1.2f) { if (half(m, z) > 0.05f) keel = z; z -= 0.05f } }
        val halfPi = PI.toFloat() / 2f
        val d = 3.0f
        val size = look.engineScale()
        val mount = hull?.engines(look.engineCount)
        val mx = if (look.inboard) bx - len * .5f - .35f else hx(mount?.getOrNull(0) ?: 0.02f) - 0.32f
        val mz = if (look.inboard) bz + .85f else bz + (mount?.getOrNull(2) ?: 0.55f) * sc
        val frame = Workshop.engineFrameH
        val mountY = if (mount != null && mount.size >= 6) (mount[1]+mount[mount.size-2])*.5f*sc else 0f
        val fit = (1.72f * size / (0.975f * frame) * 1.12f).coerceIn(2.6f, 5.6f)
        when (part) {
            "engine_prop" -> { out.tx = mx - 0.96f * size; out.ty = mountY; out.tz = mz - .62f * size; out.yaw = -2.7f; out.pitch = 0.19f; out.r = (size / frame * 1.06f).coerceIn(1.65f, 3.4f) }
            "engine_open", "engine_ecu", "engine_exhaust", "engine_jack" -> {
                out.tx = mx - (if (part == "engine_jack") .12f else .49f) * size
                out.ty = mountY; out.tz = mz + (if (part == "engine_jack") .09f else .51f) * size
                out.yaw = if (part == "engine_ecu") -2.13f else if (part == "engine_jack") 1.95f else 2.38f
                out.pitch = .25f; out.r = (size / frame * 0.98f).coerceIn(1.6f, 3.2f)
            }
            "motor", "stern" -> {
                out.tx = if (viewTab >= 0) mx - .46f * size else hx(x0)
                out.ty = if (viewTab >= 0) mountY else 0f; out.tz = if (viewTab >= 0) mz - .025f * size else sheer(x0) - .1f
                out.yaw = if (viewTab >= 0) -2.65f else PI.toFloat() * .86f; out.pitch = if (viewTab >= 0) .18f else .13f
                out.r = if (viewTab >= 0) fit + (if (look.engineCount > 1) .45f else 0f) else d
            }
            "bow" -> { val m = x1 - 0.06f * L; out.tx = hx(m); out.ty = 0f; out.tz = sheer(m); out.yaw = 0.55f; out.pitch = 0.28f; out.r = d }
            "deck", "cabin" -> { val m = x0 + 0.5f * L; out.tx = hx(m); out.ty = 0f; out.tz = sheer(m) + 0.1f; out.yaw = -1.0f; out.pitch = 0.85f; out.r = d + len * 0.25f }
            "paint", "hull" -> { val m = x0 + 0.5f * L; val z = (sheer(m) + keel) / 2f; out.tx = hx(m); out.ty = -half(m, z); out.tz = z; out.yaw = -halfPi - 0.25f; out.pitch = 0.1f; out.r = d + len * 0.18f }
            "bottom" -> { val m = x0 + 0.5f * L; out.tx = hx(m); out.ty = -half(m, keel + 0.15f) * 0.5f; out.tz = keel + 0.15f; out.yaw = -halfPi - 0.35f; out.pitch = -0.16f; out.r = d + len * 0.22f }
            "number" -> { val m = x1 - 0.3f * L; val z = sheer(m) - 0.3f; out.tx = hx(m); out.ty = -half(m, z); out.tz = z; out.yaw = -halfPi + 0.15f; out.pitch = 0.08f; out.r = d }
            "name" -> { val m = x0 + 0.07f * L + 0.4f / sc; val z = sheer(m) - 0.2f; out.tx = hx(m); out.ty = -half(m, z); out.tz = z; out.yaw = -halfPi - 0.15f; out.pitch = 0.08f; out.r = d }
            else -> { val m = x0 + 0.5f * L; out.tx = hx(m); out.ty = 0f; out.tz = sheer(m) - 0.2f; out.yaw = -0.9f; out.pitch = 0.3f; out.r = len * 0.5f + 4.2f }
        }
        // the finger: turns round the point, tilts, pinches
        if (!Controls.dealerDragging) { Controls.dealerYaw += Controls.dealerSpin * dt0; Controls.dealerSpin *= exp(-dt0 * 2.5f) }
        out.yaw = wrapPi(out.yaw + Controls.dealerYaw)
        out.pitch = (out.pitch + Controls.dealerPitch - 0.28f).coerceIn(-0.6f, 1.2f)
        out.r *= Controls.dealerZoom
        if (viewTab >= 0) {
            out.pitch = out.pitch.coerceIn(-.65f,1.12f)
            out.r = out.r.coerceIn(max(1.25f, size * 1.15f), 9f)
        }
    }
    private var dt0 = 0f
    private fun wrapPi(a: Float): Float { var v = a; while (v > PI) v -= 2f * PI.toFloat(); while (v < -PI) v += 2f * PI.toFloat(); return v }
    /** inside the hall's walls (and over the water or the floor), half a metre clear of them */
    private fun free(x: Float, y: Float, z: Float, fz: Float, lay: Layout?): Boolean {
        val bhw = lay?.f("basin_hw", 3.3f) ?: 3.3f
        val zMin = if (abs(y) < bhw - 0.2f) 0.45f else fz + 0.5f
        val top = (lay?.f("crane_z", 6.8f) ?: 6.8f) - 0.5f
        return x > Workshop.inDoorX + 0.5f && x < 9.3f && abs(y) < 7.4f && z > zMin && z < top
    }
    private fun menuCamera(dt: Float, bx: Float, bz: Float, len: Float, fz: Float, lay: Layout?) {
        dt0 = dt
        val part = if (exitProp) "engine_prop" else Controls.wsPart
        if (!shotInit) {
            shotInit = true
            val dx = camX - tgtX; val dy = camY - tgtY; val dz = camZ - tgtZ; val d = max(0.5f, sqrt(dx * dx + dy * dy + dz * dz))
            shotNow.tx = tgtX; shotNow.ty = tgtY; shotNow.tz = tgtZ; shotNow.yaw = atan2(dy, dx); shotNow.pitch = asin((dz / d).coerceIn(-1f, 1f)); shotNow.r = d
            armR = d; lastPart = ""
        }
        if (part != lastPart) {
            if (lastPart.isNotEmpty()) { Controls.dealerYaw = 0f; Controls.dealerPitch = 0.28f; Controls.dealerZoom = 1f; Controls.dealerSpin = 0f }
            lastPart = part; shotT = 0f
            shotFrom.tx = shotNow.tx; shotFrom.ty = shotNow.ty; shotFrom.tz = shotNow.tz; shotFrom.yaw = shotNow.yaw; shotFrom.pitch = shotNow.pitch; shotFrom.r = shotNow.r
        }
        want(part, bx, bz, len, shotWant)
        shotT = if (viewTab >= 0 && Controls.dealerDragging) 1f else min(1f, shotT + dt / (if (viewTab >= 0) .68f else 1.1f))
        val e = shotT * shotT * shotT * (shotT * (shotT * 6f - 15f) + 10f)
        if (shotT >= 1f) {
            val kk = 1f - exp(-dt * (if (viewTab >= 0 && Controls.dealerDragging) 28f else if (viewTab >= 0) 16f else 10f))
            shotNow.tx += (shotWant.tx - shotNow.tx) * kk; shotNow.ty += (shotWant.ty - shotNow.ty) * kk; shotNow.tz += (shotWant.tz - shotNow.tz) * kk
            shotNow.yaw += wrapPi(shotWant.yaw - shotNow.yaw) * kk; shotNow.pitch += (shotWant.pitch - shotNow.pitch) * kk; shotNow.r += (shotWant.r - shotNow.r) * kk
        } else {
            shotNow.tx = shotFrom.tx + (shotWant.tx - shotFrom.tx) * e; shotNow.ty = shotFrom.ty + (shotWant.ty - shotFrom.ty) * e; shotNow.tz = shotFrom.tz + (shotWant.tz - shotFrom.tz) * e
            shotNow.yaw = shotFrom.yaw + wrapPi(shotWant.yaw - shotFrom.yaw) * e
            shotNow.pitch = shotFrom.pitch + (shotWant.pitch - shotFrom.pitch) * e
            shotNow.r = shotFrom.r + (shotWant.r - shotFrom.r) * e + sin(e * PI.toFloat()) * len * (if (viewTab >= 0) .025f else .15f)
        }
        tgtX = shotNow.tx; tgtY = shotNow.ty; tgtZ = shotNow.tz
        val dxu = cos(shotNow.yaw) * cos(shotNow.pitch); val dyu = sin(shotNow.yaw) * cos(shotNow.pitch); val dzu = sin(shotNow.pitch)
        // the arm: as long as wanted, shortened where a wall, the roof, the floor or the water is in the way (half a
        // metre short of it); it shrinks at once and grows back gently, so the camera never pops through anything
        var r = shotNow.r
        if (viewTab < 0 && !free(tgtX + dxu * r, tgtY + dyu * r, tgtZ + dzu * r, fz, lay)) {
            var lo = 0.4f; var hi = r
            repeat(12) { val m = (lo + hi) / 2f; if (free(tgtX + dxu * m, tgtY + dyu * m, tgtZ + dzu * m, fz, lay)) lo = m else hi = m }
            r = lo
        }
        armR += (r - armR) * (if (viewTab >= 0) 1f - exp(-dt * 18f) else if (r < armR) 1f - exp(-dt * 14f) else 1f - exp(-dt * 4f))
        var cx = tgtX + dxu * armR; var cy = tgtY + dyu * armR; var cz = tgtZ + dzu * armR
        // never inside the boat
        val ax = len * 0.5f + 0.5f; val ay = 1.4f; val az = 1.3f; val mz = bz + sheerMid * 0.5f
        val qx = (cx - bx) / ax; val qy = cy / ay; val qz = (cz - mz) / az
        val q = sqrt(qx * qx + qy * qy + qz * qz)
        if (viewTab < 0 && q < 1f) { val f = 1f / max(q, 0.05f); cx = bx + (cx - bx) * f; cy *= f; cz = mz + (cz - mz) * f }
        camX = cx; camY = cy; camZ = cz
        val ks = 1f - exp(-dt * 3f)
        shift += (Controls.dealerShift - shift) * ks; shiftY += (Controls.wsShiftY - shiftY) * ks
    }

    // ---------------------------------------------------------------- the show lights
    // 4 (the old yards) or 6 lamps (the modern ones) high over the quays. While the boat comes in and goes up they point
    // at the floor; once it hangs in the slings they swing round onto it, their beams sweeping across the floor and up
    // the hull. They are the spots the boat is lit by (rig()), and each draws a faint visible beam.
    private var showN = 0; private val showP = FloatArray(18); private val showT = FloatArray(18)
    private var aimT = 0f
    private fun showLights(dt: Float, bx: Float, bz: Float, len: Float, fz: Float) {
        val lay = layout
        val modern = lay?.lift == "travel" || lay?.lift == "towers" || siteId == "corse"
        showN = if (modern) 6 else 4
        val top = (lay?.f("crane_z", 6.8f) ?: 6.8f) - 0.4f
        val up = Workshop.phase == Workshop.Phase.MENU || Workshop.phase == Workshop.Phase.CLOSING ||
            (Workshop.phase == Workshop.Phase.LIFTING && Workshop.t > Workshop.LIFT_S - 0.2f)
        aimT = if (up) min(1f, aimT + dt / 1.6f) else max(0f, aimT - dt / 0.6f)
        val e = aimT * aimT * (3f - 2f * aimT)
        val bxB = Workshop.inBerthX
        for (k in 0 until showN) {
            val col = if (showN == 6) k % 3 else k % 2; val sy = if (k < showN / 2) -1f else 1f
            val fx = if (showN == 6) -0.55f + col * 0.55f else -0.4f + col * 0.8f
            val lx = bxB + fx * len; val ly = sy * 4.6f
            showP[k * 3] = lx; showP[k * 3 + 1] = ly; showP[k * 3 + 2] = top
            // the floor under it, then the boat (the side facing the lamp, above the waterline)
            val floorX = lx; val floorY = sy * 5.6f; val floorZ = fz
            val boatX = bxB + fx * len * 0.85f; val boatY = sy * 0.5f; val boatZ = bz + sheerMid * 0.6f
            showT[k * 3] = floorX + (boatX - floorX) * e; showT[k * 3 + 1] = floorY + (boatY - floorY) * e; showT[k * 3 + 2] = floorZ + (boatZ - floorZ) * e
        }
    }
    private var cone: Mesh? = null; private var lampM: Mesh? = null
    private val beamM = FloatArray(16)
    /** the lamps themselves and their beams (additive, brighter at the lamp) */
    private fun showBeams(vp: FloatArray, outK: Float, bx: Float, bz: Float, len: Float) {
        if (showN == 0) return
        val cn = cone ?: Mesh(BoatDress.Out().also { o ->
            val n = 18
            for (i in 0 until n) {
                val a0 = 2f * PI.toFloat() * i / n; val a1 = 2f * PI.toFloat() * (i + 1) / n
                BoatDress.quad(o, arrayOf(floatArrayOf(0f, 0f, 0f), floatArrayOf(0f, 0f, 0f), floatArrayOf(cos(a1), sin(a1), 1f), floatArrayOf(cos(a0), sin(a0), 1f)),
                    floatArrayOf(cos(a0), sin(a0), 0f), floatArrayOf(0f, 1f, 0f, 1f, 0f, 0.05f, 0f, 0.05f), -1.5f, floatArrayOf(1f, 1f, 1f))
            }
        }.result()).also { cone = it }
        val lm = lampM ?: Mesh(BoatDress.Out().also { o -> BoatDress.box(o, 0f, 0f, 0f, 0.16f, 0.16f, 0.14f, -1.2f, floatArrayOf(0.1f, 0.1f, 0.11f))
            BoatDress.box(o, 0f, 0f, -0.15f, 0.12f, 0.12f, 0.01f, -0.5f, floatArrayOf(1f, 0.95f, 0.85f)) }.result()).also { lampM = it }
        val pr = prog!!; pr.use(); pr.f("uBaked", 0f); pr.f("uRecolor", 0f)
        for (k in 0 until showN) { val m = beamM; m.fill(0f); m[0] = 1f; m[5] = 1f; m[10] = 1f; m[15] = 1f; m[12] = showP[k * 3]; m[13] = showP[k * 3 + 1]; m[14] = showP[k * 3 + 2]; pr.mat4("uModel", m); lm.draw() }
        val sp = shaftP!!; sp.use(); sp.mat4("uVP", vp); sp.f("uOut", outK); sp.f("uK", 0.16f)
        glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE); glDepthMask(false)
        for (k in 0 until showN) {
            val px = showP[k * 3]; val py = showP[k * 3 + 1]; val pz = showP[k * 3 + 2]
            var dx = showT[k * 3] - px; var dy = showT[k * 3 + 1] - py; var dz = showT[k * 3 + 2] - pz
            val l = sqrt(dx * dx + dy * dy + dz * dz); if (l < 0.1f) continue
            dx /= l; dy /= l; dz /= l
            // a basis round the beam's axis
            var ux = -dy; var uy = dx; var uz = 0f; var ul = sqrt(ux * ux + uy * uy); if (ul < 1e-3f) { ux = 1f; uy = 0f; ul = 1f }; ux /= ul; uy /= ul
            val vx = dy * uz - dz * uy; val vy = dz * ux - dx * uz; val vz = dx * uy - dy * ux
            val r = l * 0.42f
            val m = beamM
            m[0] = ux * r; m[1] = uy * r; m[2] = uz * r; m[3] = 0f
            m[4] = vx * r; m[5] = vy * r; m[6] = vz * r; m[7] = 0f
            m[8] = dx * l; m[9] = dy * l; m[10] = dz * l; m[11] = 0f
            m[12] = px; m[13] = py; m[14] = pz; m[15] = 1f
            sp.mat4("uModel", m); cn.draw()
        }
        glDepthMask(true); glDisable(GL_BLEND)
    }

    // ---------------------------------------------------------------- the picture out of the door
    /** the frame the city drew from just inside the real door looking out, as you went in (GameRenderer) */
    @Volatile var backdrop = 0
    private var backP: Program? = null; private var backQ: Mesh? = null
    private fun drawBackdrop(vp: FloatArray, outK: Float) {
        val tex = backdrop
        val dx = Workshop.inDoorX
        // the city's frame was 78 deg high, 16:9, taken 1.9 m up: at 45 m out it fills this
        val d = 45f; val h = 2f * d * tan(Math.toRadians(39.0).toFloat()); val w = h * 768f / 432f
        val bp = backP ?: Program("""#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec2 aT;
uniform mat4 uVP; out vec2 vT;
void main() { vT = aT; gl_Position = uVP * vec4(aP, 1.0); }""", """#version 300 es
precision mediump float;
in vec2 vT; uniform sampler2D uTex; uniform float uOut; uniform float uHas;
out vec4 o;
void main() { vec3 c = uHas > 0.5 ? texture(uTex, vT).rgb : mix(vec3(0.16, 0.18, 0.2), vec3(0.5, 0.6, 0.7), vT.y);
    o = vec4(c * uOut * 0.9, 1.0); }""", "wsBackdrop").also { backP = it }
        val q = backQ ?: run {
            val x = dx - d; val z0 = 1.9f - h / 2f; val z1 = 1.9f + h / 2f
            // the texture's v runs up (a framebuffer); u from the picture's left (+y in the hall, looking out to -x)
            Mesh(floatArrayOf(x, w / 2f, z0, 0f, 0f, x, -w / 2f, z0, 1f, 0f, x, -w / 2f, z1, 1f, 1f,
                              x, w / 2f, z0, 0f, 0f, x, -w / 2f, z1, 1f, 1f, x, w / 2f, z1, 0f, 1f), 5, intArrayOf(3, 2))
        }.also { backQ = it }
        bp.use(); bp.mat4("uVP", vp); bp.f("uOut", outK); bp.f("uHas", if (tex != 0) 1f else 0f)
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, tex); bp.i("uTex", 0)
        q.draw()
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
        val vx = tgtX-camX; val vy = tgtY-camY; val vz = tgtZ-camZ
        val inv = 1f / sqrt(vx*vx+vy*vy+vz*vz).coerceAtLeast(.001f)
        val nx=vx*inv; val ny=vy*inv; val nz=vz*inv
        val cut = nx*tgtX+ny*tgtY+nz*tgtZ - (20f-19.15f*smooth(wire))
        glUniform4f(pr.loc("uInspectPlane"),nx,ny,nz,cut)
        pr.f("uCutEngine", 0f); pr.f("uHero", 0f); pr.f("uHeroFade", 1f); pr.f("uHeroPaint", 0f); pr.f("uWire", if (mirrorPass) 0f else wire)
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
        val swapped = h == null && (mods.engine != "stock" || wire > 0.01f)
        pr.f("uCutEngine", if (swapped) 1f else 0f)
        if (h != null) h.mesh?.draw() else { starter?.draw() }
        pr.f("uCutEngine", 0f)
        pr.f("uRecolor", 0f)
        look.extras?.let { pr.mat4("uModel", model); it.draw() }
        // (looking at the stern the tabs are tried out: down, a moment, up again)
        run { val t = if (Controls.wsPart == "stern") (0.5f - 0.75f * cos(time * 1.1f)).coerceIn(0f, 1f) else TrimTabs.FLUSH; look.tabPort = t; look.tabStar = t; look.drawTabs(pr, model); pr.mat4("uModel", model) }
        if (!inspectionReady()) drawEngines(pr, mods, false, bx, bz)
        pr.f("uWire", if (mirrorPass) 0f else wire)
        if (!mirrorPass) slings(pr, bx, bz)
    }

    private fun inspectionReady() = wire > .01f && details.all { it != null }

    private fun drawEngines(pr: Program, mods: BoatMods, detailReady: Boolean, bx: Float, bz: Float) {
        val h = hull
        val swapped = h == null && (mods.engine != "stock" || wire > .01f)
        // A live pair of meshes travels across the stage during the short swap; only the hero models use this light.
        val boat = BoatGarage.activeModel()
        val progress = if (swapOut) swap * .5f else 1f - swap * .5f
        val transition = swapFrom != null && swapTo != null && (swapOut || swap > .001f)
        fun blade(mo: BoatMods) = when (mo.inGroup("prop")) { "prop_inox4" -> 4; "prop_race", "prop_premium" -> 5; else -> 3 }
        val pp = smooth(propPull)
        fun drawProp(em: FloatArray, mo: BoatMods) {
            fun moving(config: BoatMods, dy: Float, fade: Float) {
                if (fade <= .001f) return
                pr.f("uHeroFade", fade)
                pr.mat4("uModel", Mat4.mul(em, propMatrix(pp, dy + sin(time * 1.7f) * .013f * pp, sin(time * 2f) * .012f * pp)))
                details[blade(config)]?.draw()
            }
            if (transition && propSwap) {
                moving(swapFrom!!, smooth(progress) * .95f, 1f - smooth(((progress - .38f) / .62f).coerceIn(0f,1f)))
                moving(swapTo!!, -smooth(1f-progress) * .95f, smooth((progress / .62f).coerceIn(0f,1f)))
            } else moving(mo, 0f, 1f)
        }
        fun drawHero(config: BoatMods, dy: Float, fade: Float) {
            if (fade <= .001f) return
            val (selected,n) = WorkshopCatalog.engineOf(boat, config)
            pr.f("uWire", 0f); pr.f("uHero", 1f); pr.f("uHeroFade", fade); pr.f("uRecolor", 0f)
            if (selected.inboard) {
                val dm = Mat4.translation(bx - boat.lengthM * .5f - .35f, dy, bz + .85f - 1.8f * (1f - smooth(wire)))
                pr.mat4("uModel", dm); details[6]?.draw()
                if (viewTab == 1) drawProp(Mat4.mul(dm, Mat4.translation(-.65f,0f,.75f)), config)
                return
            }
            val scale = (selected.hp / 115f).pow(1f/3f).coerceIn(.62f,1.3f)
            val family = WorkshopCatalog.powerFamily(selected)
            val unit = if (h != null) 1f else Boat.SCALE
            val pos = if (h != null) h.engines(n) else if (n > 1) floatArrayOf(.02f,-.42f,.55f,.02f,.42f,.55f) else floatArrayOf(.02f,0f,.55f)
            val scm = Mat4.identity().also {
                it[0] = scale / unit * (if (family == "large") 1.10f else if (family == "compact") .90f else 1f)
                it[5] = scale / unit * (if (family == "large") 1.13f else if (family == "compact") .88f else 1f)
                it[10] = scale / unit
            }
            var i = 0
            while (i < pos.size) {
                pr.f("uHeroFade", fade)
                val em = Mat4.mul(model, Mat4.mul(Mat4.translation(pos[i] - .32f * smooth(wire) / unit, pos[i+1] + dy / unit, pos[i+2]), scm))
                pr.mat4("uModel", em); details[0]?.draw()
                val oc = smooth(openCowl)
                if (oc > .005f) {
                    details[2]?.draw()
                    fun component(key: String, stock: Int, sport: Int, dx: Float, dy: Float, dz: Float) {
                        val level = config.level(key)
                        fun part(lv: Int, slide: Float, f: Float, lift: Float = 0f) {
                            val idx = if (lv > 0) sport else stock
                            if (idx >= 0 && f > .001f) {
                                pr.f("uHeroFade", fade * f)
                                pr.mat4("uModel", Mat4.mul(em, Mat4.translation(dx * slide, dy * slide, dz * slide + lift)))
                                details[idx]?.draw()
                            }
                        }
                        val changing = componentKey == key && componentT < 1f && oldComponentLevel != newComponentLevel
                        if (changing) {
                            part(oldComponentLevel, smooth(componentT), 1f - smooth(((componentT-.28f)/.72f).coerceIn(0f,1f)))
                            part(level, smooth(1f-componentT), smooth((componentT/.72f).coerceIn(0f,1f)), .22f * smooth(1f-componentT))
                        } else part(level,0f,1f)
                    }
                    component("ecu",7,8,0f,-.34f,.03f)
                    component("exhaust",9,10,-.30f,.12f,.05f)
                    component("jack_plate",-1,11,.26f,0f,-.22f)
                }
                pr.f("uHeroFade", fade)
                val cm = Mat4.mul(em, Mat4.translation(-.12f * oc,.54f * oc,.85f * oc))
                pr.f("uHeroPaint", if (config.engine == "stock") 1f else 2f)
                if (config.engine == "stock") pr.vec3("uHeroCowl", .34f,.38f,.43f) else pr.vec3("uHeroCowl",selected.cowl)
                pr.mat4("uModel", cm); details[1]?.draw()
                pr.f("uHeroPaint", 0f)
                if (!transition && look.labels != null) {
                    pr.mat4("uModel", Mat4.mul(cm,Mat4.translation(-.012f,0f,0f))); look.labels?.draw()
                }
                if (transition && propSwap) drawProp(em,config) else {
                    pr.mat4("uModel", Mat4.mul(em,propMatrix(pp, sin(time*1.7f)*.013f*pp,sin(time*2f)*.012f*pp)))
                    details[blade(config)]?.draw()
                }
                i += 3
            }
        }
        if (detailReady) {
            if (transition && !propSwap) {
                val t = smooth(progress)
                drawHero(swapFrom!!, t * 2.2f, 1f - smooth(((progress-.34f)/.66f).coerceIn(0f,1f)))
                drawHero(swapTo!!, -(1f-t) * 2.2f, smooth((progress/.66f).coerceIn(0f,1f)))
            } else drawHero(mods,0f,1f)
        } else if (!look.inboard && (h != null || swapped)) outboard?.let { ob ->
            pr.f("uRecolor", if (look.cowlN > 0) 1f else 0f)
            glUniform4fv(pr.loc("uRecolorFrom"), 6, look.cowlFrom, 0); glUniform4fv(pr.loc("uPaint"), 6, look.cowlTo, 0)
            pr.f("uWire", 0f)
            val n = look.engineCount
            val pos = if (h != null) h.engines(n) else if (n > 1) floatArrayOf(.02f,-.42f,.55f,.02f,.42f,.55f) else floatArrayOf(.02f,0f,.55f)
            val unit = if (h != null) 1f else Boat.SCALE
            val sc = look.engineScale()/unit
            val scm = Mat4.identity().also { it[0]=sc; it[5]=sc; it[10]=sc }
            var i=0
            while (i<pos.size) {
                val em=Mat4.mul(model,Mat4.mul(Mat4.translation(pos[i],pos[i+1],pos[i+2]),scm))
                pr.mat4("uModel",em); ob.draw()
                look.labels?.let { pr.f("uRecolor",0f); it.draw(); pr.f("uRecolor",if (look.cowlN>0) 1f else 0f) }
                i+=3
            }
            pr.f("uRecolor",0f)
        }
        pr.f("uHero",0f); pr.f("uHeroFade",1f); pr.f("uHeroPaint",0f); pr.f("uWire",wire)
    }

    /** The lifting rig (crane, travel lift, towers): at each of two stations a cable from the crane down to an
     *  upside-down T - a short stem, a long spreader bar across the boat - and from both ends of the bar a thick rubber
     *  strap hanging in a U into the water. The two stems are tied together by a beam. The boat drives in over the slack
     *  straps; the cables pull, the straps close round the hull (the U shrinks onto its sides and keel), then the whole
     *  thing comes up slowly with the boat in it. For the squero a timber cradle rises from under the water instead. */
    private var strapMesh: Mesh? = null; private var steelMesh: Mesh? = null
    private val segM = FloatArray(16)
    /** a flat bar from (x, y0, z0) to (x, y1, z1) in the y-z plane: [w] along x, [th] thick */
    private fun segYZ(pr: Program, mesh: Mesh, x: Float, y0i: Float, z0i: Float, y1i: Float, z1i: Float, w: Float, th: Float) {
        // each piece runs a strap's thickness past both its ends: the joints overlap instead of opening into notches
        val dy0 = y1i - y0i; val dz0 = z1i - z0i; val l0 = sqrt(dy0 * dy0 + dz0 * dz0); if (l0 < 1e-4f) return
        val ex = th * 0.9f / l0
        val y0 = y0i - dy0 * ex; val z0 = z0i - dz0 * ex; val y1 = y1i + dy0 * ex; val z1 = z1i + dz0 * ex
        val dy = y1 - y0; val dz = z1 - z0; val l = sqrt(dy * dy + dz * dz)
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
    private val NS = 17
    private val hugY = FloatArray(17); private val hugZ = FloatArray(17)
    /** the hull's section at hall x (the boat at the berth, heading 0): half-widths at 17 heights from the sheer to the
     *  keel, smoothed and made to only narrow going down (a strap pulled tight wraps a hull like that: no dents, no steps) */
    private fun section(wx: Float, bx: Float, bz: Float): Boolean {
        val sh = look.hullShape ?: return false
        val h = hull
        val sc = if (h != null) 1f else Boat.SCALE; val centre = h?.centre ?: Boat.MESH_CX
        val mx0 = (wx - bx) / sc + centre
        if (mx0 < sh.x0 + 0.03f * sh.length || mx0 > sh.x1 - 0.03f * sh.length) return false
        val mx = mx0
        val top = sh.sheerAt(mx)
        var keel = top
        var z = top; val stp = (sh.z1 - sh.z0) / 80f
        while (z > sh.z0) { if (sh.halfAt(mx, z) > 0.02f / sc) keel = z; z -= stp }
        val raw = FloatArray(NS)
        // the widest at each height over a short stretch of the boat (the strap is 16 cm wide)
        for (i in 0 until NS) {
            val zz = top + (keel - top) * i / (NS - 1f)
            var w = 0f; for (dx in floatArrayOf(-0.08f, 0f, 0.08f)) w = max(w, sh.halfAt(mx + dx / sc, zz))
            raw[i] = w * sc; hugZ[i] = bz + zz * sc
        }
        // only narrowing below the widest point; then two passes of smoothing
        var widest = 0; for (i in 1 until NS) if (raw[i] > raw[widest]) widest = i
        for (i in 0 until widest) raw[i] = max(raw[i], raw[widest] * (0.94f + 0.06f * i / max(1, widest)))
        for (i in widest + 1 until NS) raw[i] = min(raw[i], raw[i - 1])
        repeat(2) { val t = raw.copyOf(); for (i in 1 until NS - 1) raw[i] = (t[i - 1] + 2f * t[i] + t[i + 1]) / 4f }
        // a rounded bottom (the strap is not a knife), and a little clearance off the paint
        for (i in 0 until NS) {
            val u = i / (NS - 1f)
            val floorW = 0.34f * sqrt(max(0f, 1f - u * u * u))
            hugY[i] = max(raw[i], floorW) + 0.03f
        }
        hugY[NS - 1] = 0f; hugZ[NS - 1] -= 0.035f
        return true
    }
    /** A strap as a chain of points (Verlet): pinned at the bar's two ends, gravity, fixed link lengths, and pushed out of
     *  the hull's section wherever it would go in - so it hangs slack in the water, then as the winch pulls it meets the
     *  bottom of the hull, slides round it and goes taut by itself, whatever the hull's shape. */
    private class Chain {
        val n = 34
        val py = FloatArray(n); val pz = FloatArray(n); val oy = FloatArray(n); val oz = FloatArray(n)
        var rest = 0.1f; var sized = false
        fun size(length: Float, y0: Float, y1: Float, z: Float) {
            rest = length / (n - 1); sized = true
            // start hanging: a deep U between the ends (then let it settle)
            for (i in 0 until n) { val u = i / (n - 1f); py[i] = y0 + (y1 - y0) * u; pz[i] = z - length * 0.5f * sin(u * PI.toFloat()) * 0.62f; oy[i] = py[i]; oz[i] = pz[i] }
        }
        fun step(dt: Float, y0: Float, y1: Float, z: Float, hull: WorkshopScene?) {
            val sub = 4; val h = dt / sub
            repeat(sub) {
                for (i in 1 until n - 1) {
                    val vy = (py[i] - oy[i]) * 0.985f; val vz = (pz[i] - oz[i]) * 0.985f
                    oy[i] = py[i]; oz[i] = pz[i]
                    py[i] += vy; pz[i] += vz - 9.8f * h * h
                }
                py[0] = y0; pz[0] = z; py[n - 1] = y1; pz[n - 1] = z
                repeat(10) {
                    for (i in 0 until n - 1) {
                        val dy = py[i + 1] - py[i]; val dz = pz[i + 1] - pz[i]; val d = sqrt(dy * dy + dz * dz).coerceAtLeast(1e-5f)
                        val f = (d - rest) / d * 0.5f
                        val a = if (i == 0) 0f else 1f; val b = if (i + 1 == n - 1) 0f else 1f
                        val wa = if (a + b > 0f) a / (a + b) * 2f else 0f; val wb = if (a + b > 0f) b / (a + b) * 2f else 0f
                        py[i] += dy * f * wa; pz[i] += dz * f * wa; py[i + 1] -= dy * f * wb; pz[i + 1] -= dz * f * wb
                    }
                    if (hull != null) for (i in 1 until n - 1) hull.pushOut(py, pz, i)
                }
            }
        }
        fun reset() { sized = false }
    }
    private val chain = arrayOf(Chain(), Chain())
    private var stepDt = 1f / 60f
    /** a point of a strap inside the hull's section: out to the nearest of its side or its bottom */
    private fun pushOut(py: FloatArray, pz: FloatArray, i: Int) {
        val y = py[i]; val z = pz[i]
        val zTop = hugZ[0]; val zKeel = hugZ[NS - 1]
        if (z > zTop || z < zKeel - 0.02f) return
        // the half width at this height (the section runs from the sheer down to the keel)
        val f = ((zTop - z) / (zTop - zKeel).coerceAtLeast(1e-3f)) * (NS - 1)
        val k = f.toInt().coerceIn(0, NS - 2); val t = f - k
        val half = hugY[k] + (hugY[min(k + 1, NS - 2)] - hugY[k]) * t
        if (abs(y) >= half) return
        val outSide = half - abs(y); val outBottom = z - (zKeel - 0.02f)
        if (outSide < outBottom) py[i] = if (y >= 0f) half else -half else pz[i] = zKeel - 0.02f
    }
    private fun slings(pr: Program, bx: Float, bz: Float) {
        units()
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
        // a yard with no crane of its own in the hall (the Squero: a timber slipway shed) gets a yellow steel gantry over the
        // berth - two portal frames on the quays, a rail along each side - for the cables and straps to hang from (it
        // had two white blocks rising under the boat, and no crane)
        if (lay.f("gantry", 0f) > 0.5f) {
            val fl = lay.f("floor", 0.95f); val py = lay.f("basin_hw", 3.3f) + 0.3f
            val berth0 = Workshop.inBerthX
            for (x in sx) {
                val wx = berth0 + x
                for (sg in floatArrayOf(-1f, 1f)) boxAt(pr, steel, wx, sg * py, fl, 0.1f, 0.1f, top - fl)
                boxAt(pr, steel, wx, 0f, top - 0.12f, 0.11f, py + 0.12f, 0.26f)
            }
            if (sx.size >= 2) {
                val x0 = berth0 + sx.minOrNull()!! - 0.6f; val x1 = berth0 + sx.maxOrNull()!! + 0.6f
                for (sg in floatArrayOf(-1f, 1f)) {
                    val m = segM; m.fill(0f); m[0] = x1 - x0; m[5] = 0.16f; m[10] = 0.2f; m[12] = (x0 + x1) / 2f; m[13] = sg * py; m[14] = top - 0.08f; m[15] = 1f
                    pr.mat4("uModel", m); steel.draw()
                }
            }
        }
        // the rig hangs at the berth (the boat drives in under the bar and over the straps). The bar's height comes from
        // the winch (Workshop.bar: 0 is where the straps are just taut round the floating boat); the straps are simulated
        val berth = Workshop.inBerthX
        val reach = bw + 0.5f
        val barTaut = sheerMid + 1.7f                         // over the water, the boat floating
        val barZ = barTaut + Workshop.bar
        val stemTop = barZ + 0.55f
        for ((si, x) in sx.withIndex()) {
            if (si >= 2) break
            val wx = berth + x
            boxAt(pr, rod, wx, 0f, stemTop, 0.012f, 0.012f, max(0.05f, top - stemTop))
            boxAt(pr, steel, wx, 0f, barZ, 0.07f, 0.07f, stemTop - barZ)
            boxAt(pr, steel, wx, 0f, barZ - 0.07f, 0.07f, reach + 0.08f, 0.14f)
            boxAt(pr, steel, wx, 0f, stemTop - 0.05f, 0.12f, 0.12f, 0.16f)
            val ok = section(wx, bx, bz)
            val c = chain[si]
            // the strap's length: exactly the taut way round this hull section with the boat floating (from one bar end
            // down to the sheer, round the hull to the keel and back up) - set once per visit
            if (!c.sized) {
                if (!section(wx, Workshop.inBerthX, 0f)) continue
                var len = kotlin.math.hypot(reach - hugY[0], (barTaut - 0.07f) - hugZ[0])
                for (k in 1 until NS) len += kotlin.math.hypot(hugY[k] - hugY[k - 1], hugZ[k] - hugZ[k - 1])
                c.size(2f * len, -reach, reach, barZ - 0.07f)
                section(wx, bx, bz)
            }
            c.step(stepDt, -reach, reach, barZ - 0.07f, if (ok) this else null)
            // a strap that went bad (NaN from a degenerate hull section) vanished for the rest of the visit: hang it again
            if (!(c.py[c.n / 2].isFinite() && c.pz[c.n / 2].isFinite())) { c.sized = false; continue }
            for (k in 1 until c.n) segYZ(pr, strap, wx, c.py[k - 1], c.pz[k - 1], c.py[k], c.pz[k], 0.16f, 0.03f)
        }
        // the beam that ties the two stems together (the rig stays square)
        if (sx.size >= 2) {
            val x0 = berth + sx.minOrNull()!!; val x1 = berth + sx.maxOrNull()!!
            val m = segM; m.fill(0f); m[0] = x1 - x0; m[5] = 0.12f; m[10] = 0.12f; m[12] = (x0 + x1) / 2f; m[13] = 0f; m[14] = stemTop - 0.18f; m[15] = 1f
            pr.mat4("uModel", m); steel.draw()
        }
    }
}

