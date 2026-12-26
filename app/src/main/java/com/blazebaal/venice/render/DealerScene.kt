// The boat dealer's showroom (core/Dealer, ui/DealerPage): a separate place with its own shaders, drawn instead of
// the city while you are inside. The hall comes from tools/blender/boats/venice/dealer_interior.py with its lighting
// baked into the vertex colours (two tiers: the Blender "core" set for Semplice, everything for the rest); here go on
// top only what changes: the speculars of the spot rig on every surface, the gloss of the floors, a reflective basin
// with the wake of your boat (a mirrored pass on the better tiers), fake light shafts, the turning stage under the hero
// boat, the boats themselves (lit live by the same spots) and the camera: the glide in from the gate, then the orbit
// round the boat you look at. Out of the windows and the gate: a light backdrop of Sant'Elena and the lagoon
// (dealer_outside.py) under the sky of the hour (DayCycle), with now and then a boat going by; the real city stays
// unloaded meanwhile.
// Streaming: decoded off the GL thread when you come near Sant'Elena (prefetch), uploaded on the way in, all of it
// freed again once you have driven away (release).
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.Boat
import com.blazebaal.venice.core.BoatGarage
import com.blazebaal.venice.core.BoatModels
import com.blazebaal.venice.core.Dealer
import com.blazebaal.venice.core.Mat4
import com.blazebaal.venice.ui.Controls
import kotlin.math.*

/** a hull of the catalogue (assets/dealer/boats/<mesh>.mesh, + _glass) with its outboard(s) on the transom; shared by
 *  the showroom and the open world (the boat you bought) */
class HullModel(val id: String, val data: FloatArray, val glass: FloatArray?) {
    var mesh: Mesh? = null; var glassMesh: Mesh? = null
    /** the hull's middle along x (the boat's centre for the physics), the transom's x and the height you clamp on */
    val centre: Float; val transomX: Float; val transomZ: Float; val length: Float
    init {
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        var i = 0
        while (i < data.size) { lo = min(lo, data[i]); hi = max(hi, data[i]); i += 12 }
        centre = (lo + hi) / 2f; transomX = lo; length = hi - lo
        var zt = 0.3f; i = 0
        while (i < data.size) { if (data[i] < lo + 0.15f && abs(data[i + 1]) < 0.3f) zt = max(zt, data[i + 2]); i += 12 }
        transomZ = min(zt, 1.1f)
    }
    fun upload(feed: MeshFeed? = null) { if (mesh == null) { mesh = feed?.take(data) ?: Mesh(data); glass?.let { if (it.isNotEmpty()) glassMesh = feed?.take(it) ?: Mesh(it) } } }
    fun release() { mesh?.release(); glassMesh?.release(); mesh = null; glassMesh = null }
    /** where the outboards go, in the hull's own units: x, y, z per engine */
    fun engines(n: Int): FloatArray = if (n <= 1) floatArrayOf(transomX + 0.02f, 0f, transomZ)
        else floatArrayOf(transomX + 0.02f, -0.42f, transomZ, transomX + 0.02f, 0.42f, transomZ)
    /** the outboard mesh is a 115 hp: smaller engines smaller, the big ones bigger (by the cube root of the power) */
    fun engineScale(hpEach: Int) = (hpEach / 115f).pow(1f / 3f).coerceIn(0.62f, 1.25f)

    companion object {
        fun load(ctx: Context, mesh: String): HullModel? {
            val d = readMeshFloats(ctx, "dealer/boats/$mesh.mesh") ?: return null
            val g = try { if (ctx.assets.list("dealer/boats")?.contains("${mesh}_glass.mesh") == true) readMeshFloats(ctx, "dealer/boats/${mesh}_glass.mesh") else null } catch (e: Exception) { null }
            return HullModel(mesh, d, g)
        }
    }
}

class DealerScene(private val ctx: Context) {
    private class Item(val kind: String, val mesh: String, val v: FloatArray) {
        val x get() = v[0]; val y get() = v[1]; val z get() = v.getOrElse(2) { 0f }; val h get() = v.getOrElse(3) { 0f }; val s get() = v.getOrElse(4) { 1f }
    }
    private class Loaded(val hi: Boolean, val interior: FloatArray, val glass: FloatArray?, val turntable: FloatArray?, val shafts: FloatArray?,
                         val layout: List<Item>, val hulls: Map<String, HullModel>, val outboard: FloatArray?, val starter: FloatArray?,
                         val outside: FloatArray?, val npc: FloatArray?) {
        val feed = MeshFeed(listOf(interior, glass, turntable, shafts, outboard, starter, outside, npc) + hulls.values.flatMap { listOf(it.data, it.glass) })
    }

    @Volatile private var loaded: Loaded? = null
    @Volatile private var loadingTier = -1
    private var tier = -1
    private var interior: Mesh? = null; private var glassM: Mesh? = null; private var turntable: Mesh? = null; private var shafts: Mesh? = null
    private var outboard: Mesh? = null; private var starter: Mesh? = null; private var outside: Mesh? = null; private var npc: Mesh? = null
    private var basinQuad: Mesh? = null; private var lagoonQuad: Mesh? = null
    private var layout: List<Item> = emptyList()
    private var hulls: Map<String, HullModel> = emptyMap()
    private var prog: Program? = null; private var waterP: Program? = null; private var shaftP: Program? = null
    private var refl: Target? = null
    val ready get() = interior != null

    // the hall's measures (layout.txt "hall", "basin"): half length, half width, the eaves; the basin's ends and half width
    private var HL = 36f; private var HW = 19f; private var EAVE = 10.5f
    private var BX0 = -8f; private var BX1 = 36f; private var BHW = 9f

    // ---------------------------------------------------------------- streaming
    /** decode everything off the GL thread (no-op if already there or on the way) */
    fun prefetch(hi: Boolean) {
        val want = if (hi) 1 else 0
        if (loadingTier == want || (tier == want && interior != null)) return
        if (loaded?.hi == hi) return                // decoded, on its way to the GPU
        loadingTier = want
        Thread {
            try {
                val am = ctx.assets
                val name = if (hi) "interior_hi" else "interior_lo"
                val inter = readMeshFloats(ctx, "dealer/$name.mesh") ?: return@Thread
                val gl = readMeshFloats(ctx, "dealer/${name}_glass.mesh")
                val items = am.open("dealer/layout.txt").bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map {
                    val p = it.trim().split(Regex("\\s+"))
                    Item(p[0], p[1], FloatArray(p.size - 2) { k -> p[k + 2].toFloat() })
                }
                val hs = HashMap<String, HullModel>()
                for (m in BoatModels.FOR_SALE) HullModel.load(ctx, m.mesh)?.let { hs[m.mesh] = it }
                val starterData = readMeshFloats(ctx, "boat.mesh")?.also { stretchStarter(it) }
                loaded = Loaded(hi, inter, gl, readMeshFloats(ctx, "dealer/turntable.mesh"), readMeshFloats(ctx, "dealer/shafts.mesh"), items, hs,
                    readMeshFloats(ctx, "dealer/outboard.mesh"), starterData, readMeshFloats(ctx, "dealer/outside.mesh"),
                    readMeshFloats(ctx, "live/motoscafo_lod.mesh"))
            } catch (e: Throwable) { android.util.Log.e("Venice", "dealer load", e) }
            finally { loadingTier = -1 }
        }.apply { name = "dealer-load"; priority = Thread.MIN_PRIORITY + 1 }.start()
    }

    /** the starter's hull stretched like the game's (GameRenderer.loadBoat): to a real runabout's size */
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

    /** GL thread: uploads what was decoded; true once the hall can be drawn */
    fun upload(): Boolean {
        val l = loaded ?: return ready
        if (!l.feed.step()) return ready
        loaded = null
        releaseMeshes()
        val f = l.feed
        interior = f.take(l.interior); glassM = f.take(l.glass)
        turntable = f.take(l.turntable); shafts = f.take(l.shafts); outboard = f.take(l.outboard); starter = f.take(l.starter)
        outside = f.take(l.outside); npc = f.take(l.npc)
        for (h in l.hulls.values) h.upload(f)
        hulls = l.hulls; layout = l.layout; tier = if (l.hi) 1 else 0
        // the hall's measures and your boat's ways in and out
        layout.firstOrNull { it.kind == "hall" }?.let { HL = it.x; HW = it.y; EAVE = it.z }
        layout.firstOrNull { it.kind == "basin" }?.let { BX0 = it.x; BX1 = it.y; BHW = it.z }
        val pin = layout.firstOrNull { it.kind == "path_in" }; val pout = layout.firstOrNull { it.kind == "path_out" }
        if (pin != null && pout != null) Dealer.setPaths(pin.v, pout.v)
        basinQuad?.release(); lagoonQuad?.release()
        basinQuad = Mesh(floatArrayOf(BX0, -BHW, BX1 + 2f, -BHW, BX1 + 2f, BHW, BX0, -BHW, BX1 + 2f, BHW, BX0, BHW), 2, intArrayOf(2))
        lagoonQuad = Mesh(floatArrayOf(-2600f, -2600f, 2600f, -2600f, 2600f, HW + 0.8f, -2600f, -2600f, 2600f, HW + 0.8f, -2600f, HW + 0.8f), 2, intArrayOf(2))
        return true
    }
    private fun releaseMeshes() {
        interior?.release(); glassM?.release(); turntable?.release(); shafts?.release(); outboard?.release(); starter?.release(); outside?.release(); npc?.release()
        interior = null; glassM = null; turntable = null; shafts = null; outboard = null; starter = null; outside = null; npc = null
        for (h in hulls.values) h.release(); hulls = emptyMap()
    }
    /** something of it is in memory, on the GPU or read and waiting (passing by the gate read 60 MB that nobody ever freed) */
    val held get() = tier >= 0 || loaded != null
    /** frees everything (GL thread): far from Sant'Elena, or the GL context going */
    fun release() {
        releaseMeshes(); loaded?.feed?.drop(); loaded = null; tier = -1
        refl?.release(); refl = null
        basinQuad?.release(); basinQuad = null; lagoonQuad?.release(); lagoonQuad = null
    }
    /** the context was lost: the GL names are gone, forget them without deleting */
    fun lost() {
        loaded?.feed?.forget()
        interior = null; glassM = null; turntable = null; shafts = null; outboard = null; starter = null; outside = null; npc = null
        hulls = emptyMap(); refl = null; basinQuad = null; lagoonQuad = null; prog = null; waterP = null; shaftP = null; tier = -1
    }
    val tierLoaded get() = tier

    // ---------------------------------------------------------------- shaders
    private val VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aN; layout(location=2) in vec2 aUv; layout(location=3) in vec4 aA;
uniform mat4 uVP; uniform mat4 uModel;
out vec3 vW; out vec3 vN; out vec4 vA; out vec2 vUv;
void main() {
    vec4 w = uModel * vec4(aP, 1.0);
    vW = w.xyz; vN = mat3(uModel) * aN; vA = aA; vUv = aUv;
    gl_Position = uVP * w;
}"""
    // attr.x: 17 the sky, 16.f a window outside (lit at night when f < the share of lit windows), >= 14.5 lamps and
    // screens (as they are), 10.5..14.5 baked with a procedural detail (terrazzo, brick, wood, marble; the fraction is the
    // gloss), < 0: -1 - gloss. uMode 1: the hall (baked), 0: a boat lit by the spots, 2: outside, lit by the sun and sky
    private fun fs(spots: Int) = """#version 300 es
precision highp float;
in vec3 vW; in vec3 vN; in vec4 vA; in vec2 vUv;
uniform vec3 uCam; uniform float uMode; uniform float uOut; uniform float uTime; uniform float uMirror;
uniform vec4 uSpotP[$spots]; uniform vec4 uSpotD[$spots]; uniform int uSpots;
uniform vec3 uSunDir; uniform vec3 uSunCol; uniform vec3 uSkyAmb; uniform vec3 uZen; uniform vec3 uHor; uniform float uNight; uniform float uWin;
uniform float uStars;
out vec4 o;
float hash(vec3 p) { p = fract(p * 0.3183099 + 0.1); p *= 17.0; return fract(p.x * p.y * p.z * (p.x + p.y + p.z)); }
float noise(vec3 x) { vec3 i = floor(x); vec3 f = fract(x); f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash(i), hash(i + vec3(1,0,0)), f.x), mix(hash(i + vec3(0,1,0)), hash(i + vec3(1,1,0)), f.x), f.y),
               mix(mix(hash(i + vec3(0,0,1)), hash(i + vec3(1,0,1)), f.x), mix(hash(i + vec3(0,1,1)), hash(i + vec3(1,1,1)), f.x), f.y), f.z); }
vec3 sky(vec3 d) {
    float h = clamp(d.z, -0.2, 1.0);
    vec3 c = mix(uHor, uZen, smoothstep(0.0, 0.5, h));
    float s = max(0.0, dot(d, uSunDir));
    c += uSunCol * (pow(s, 600.0) * 8.0 + pow(s, 12.0) * 0.12) * (1.0 - uNight * 0.8);
    if (uStars > 0.01) { vec3 q = floor(d * 420.0); float st = step(0.9975, hash(q)); c += vec3(st) * uStars * smoothstep(0.05, 0.3, h); }
    return c;
}
vec3 env(vec3 r) {
    // the hall seen in a gloss: dark timber above, warm walls round, the light of the windows
    float up = r.z;
    vec3 c = mix(vec3(0.20, 0.12, 0.08), vec3(0.10, 0.07, 0.05), smoothstep(0.2, 0.9, up));
    c += mix(uHor, vec3(1.0, 0.55, 0.30), 0.5) * 0.35 * smoothstep(0.25, 0.0, abs(up - 0.25)) * (0.5 + 0.5 * abs(r.y));
    c += vec3(0.9, 0.75, 0.5) * 0.25 * pow(max(0.0, sin(r.x * 9.0)), 30.0) * step(0.5, up);
    return c;
}
void main() {
    if (uMirror > 0.5 && vW.z < -0.02 && uMode < 1.5) discard;
    float code = vA.x;
    vec3 col = vA.yzw;
    if (code > 16.5) { o = vec4(sky(normalize(vW - uCam)) * uOut, 1.0); return; }
    if (code > 15.5) {
        // a window of the houses outside: dark glass reflecting the sky by day, warm light at night (some of them)
        vec3 v = normalize(uCam - vW);
        vec3 g = mix(col * 0.4, sky(reflect(-v, vec3(0.0, -1.0, 0.0))) * 0.5, 0.6);
        float lit = step(fract(code), uWin);
        g = mix(g, vec3(1.0, 0.72, 0.38) * 1.4, lit * uNight);
        float fogk = 1.0 - exp(-length(vW - uCam) / 1400.0);
        o = vec4(mix(g, uHor, fogk) * uOut, 1.0); return;
    }
    if (code > 14.5) {
        // lamps, LEDs, the signs, the screens (the sunset on the LED wall drifts)
        vec3 e = pow(col, vec3(2.2)) * 1.4;
        if (col.b > col.r * 1.6 && col.b > 0.6) e *= 0.85 + 0.15 * sin(vW.y * 0.8 + uTime * 0.6);
        o = vec4(e * uOut, 1.0); return;
    }
    float nl = length(vN);
    vec3 n = nl > 1e-5 ? vN / nl : vec3(0.0, 0.0, 1.0); if (!gl_FrontFacing) n = -n;
    vec3 v = normalize(uCam - vW);
    if (uMode > 1.5) {
        // outside: the sun, the sky, the haze of the distance
        float gl2 = clamp(-1.0 - code, 0.0, 0.95);
        vec3 alb = col * col;
        vec3 c = alb * (uSunCol * max(0.0, dot(n, uSunDir)) * 0.42 + uSkyAmb * (0.75 + 0.25 * n.z) * 0.9);
        c += uSunCol * pow(max(0.0, dot(n, normalize(uSunDir + v))), 60.0) * gl2 * 0.3;
        float fogk = 1.0 - exp(-length(vW - uCam) / 1400.0);
        o = vec4(mix(c, uHor, fogk) * uOut, 1.0); return;
    }
    float gloss; vec3 base;
    if (code > 10.5) {
        gloss = fract(code) * 2.0;
        float k = floor(code + 0.01);
        float d = 1.0;
        if (k < 11.5) {          // terrazzo: chips of marble in the cement
            float c1 = noise(vW * 38.0); float c2 = noise(vW * 31.0 + 3.1);
            d = 0.97 + 0.10 * step(0.78, c1) - 0.08 * step(0.82, c2) + 0.03 * (noise(vW * 90.0) - 0.5);
        } else if (k < 12.5) {   // brick: courses and mortar, every brick its own shade
            vec3 q = vW; float row = floor(q.z / 0.075);
            float al = (abs(n.x) > abs(n.y) ? q.y : q.x) / 0.25 + 0.5 * mod(row, 2.0);
            float mz = smoothstep(0.0, 0.12, fract(q.z / 0.075)) * smoothstep(1.0, 0.88, fract(q.z / 0.075));
            float mx = smoothstep(0.0, 0.05, fract(al)) * smoothstep(1.0, 0.95, fract(al));
            d = mix(1.25, 0.82 + 0.30 * hash(vec3(floor(al), row, 1.0)), mz * mx);
        } else if (k < 13.5) {   // planks along x: fine grain, a dark seam every 14 cm, each plank its own shade
            float across = (abs(n.z) > 0.5 ? vW.y : vW.z) / 0.14;
            float plank = floor(across);
            float grain = sin(vW.x * 23.0 + noise(vec3(vW.x * 0.7, plank, 0.0)) * 7.0 + plank * 1.7) * 0.5 + 0.5;
            float seam = smoothstep(0.0, 0.06, fract(across)) * smoothstep(1.0, 0.94, fract(across));
            d = (0.90 + 0.10 * hash(vec3(plank, 3.0, 7.0)) + 0.06 * grain) * mix(0.72, 1.0, seam);
        } else {                 // marble: soft veins
            float vn = abs(sin((vW.x + vW.y) * 3.0 + noise(vW * 2.0) * 6.0));
            d = 0.9 + 0.2 * smoothstep(0.85, 1.0, vn);
        }
        base = pow(col, vec3(2.2)) * d;
    } else {
        gloss = clamp(-1.0 - code, 0.0, 0.95);
        if (uMode > 0.5) base = pow(col, vec3(2.2));
        else {
            // a boat: lit here (no bake): the warm hall round it, a soft fill from above, the spots
            float hemi = 0.5 + 0.5 * n.z;
            vec3 amb = mix(vec3(0.20, 0.15, 0.12), vec3(0.50, 0.44, 0.38), hemi);
            vec3 dif = vec3(0.0);
            for (int i = 0; i < $spots; i++) {
                if (i >= uSpots) break;
                vec3 L = uSpotP[i].xyz - vW; float dl = length(L); L /= dl;
                float cone = smoothstep(uSpotD[i].w, uSpotD[i].w + 0.08, dot(-L, uSpotD[i].xyz));
                dif += vec3(1.0, 0.92, 0.80) * uSpotP[i].w * cone * max(0.0, dot(n, L)) * 30.0 / (dl * dl + 4.0);
            }
            base = col * col * (amb + dif) * 1.6;
        }
    }
    // the speculars of the spot rig and the gloss of the room
    vec3 spec = vec3(0.0);
    if (gloss > 0.02) {
        float pw = mix(12.0, 600.0, gloss * gloss);
        for (int i = 0; i < $spots; i++) {
            if (i >= uSpots) break;
            vec3 L = uSpotP[i].xyz - vW; float dl = length(L); L /= dl;
            float cone = smoothstep(uSpotD[i].w, uSpotD[i].w + 0.08, dot(-L, uSpotD[i].xyz));
            vec3 h = normalize(L + v);
            spec += vec3(1.0, 0.90, 0.74) * uSpotP[i].w * cone * pow(max(0.0, dot(n, h)), pw) * (pw + 8.0) / 25.0 * 7.0 / (dl * dl + 6.0);
        }
        float fr = 0.04 + 0.96 * pow(1.0 - max(0.0, dot(n, v)), 5.0);
        spec += env(reflect(-v, n)) * mix(0.15, 1.0, fr) * gloss;
        spec *= gloss;
    }
    o = vec4((base + spec) * uOut, 1.0);
}"""
    private val WATER_VS = """#version 300 es
layout(location=0) in vec2 aP;
uniform mat4 uVP; uniform float uZ; out vec3 vW;
void main() { vW = vec3(aP, uZ); gl_Position = uVP * vec4(vW, 1.0); }"""
    // the basin (inside: the hall mirrored, or a warm gradient) and the lagoon outside (the sky); both with the wake of
    // your boat: the two arms of a Kelvin wake, a churned strip behind it, the swell of its bow
    private val WATER_FS = """#version 300 es
precision highp float;
in vec3 vW;
uniform vec3 uCam; uniform float uTime; uniform float uOut; uniform sampler2D uRefl; uniform float uHasRefl; uniform vec2 uScreen;
uniform float uOutside; uniform vec3 uZen; uniform vec3 uHor; uniform vec3 uSunDir; uniform vec3 uSunCol; uniform float uNight;
uniform vec4 uSpotP[4]; uniform vec4 uBoat; uniform float uBoatLen;
out vec4 o;
void main() {
    vec2 p = vW.xy;
    vec2 g = vec2(sin(p.x * 2.3 + uTime * 0.9) + sin(p.x * 3.7 - p.y * 2.1 + uTime * 1.3), sin(p.y * 2.9 - uTime * 0.7) + sin(p.y * 1.7 + p.x * 2.6 + uTime));
    g *= (uOutside > 0.5 ? 0.06 : 0.035);
    // the wake
    float foam = 0.0;
    float sp = clamp(uBoat.w / 6.0, 0.0, 1.5);
    if (sp > 0.02) {
        vec2 f = vec2(cos(uBoat.z), sin(uBoat.z)); vec2 r = vec2(-f.y, f.x);
        vec2 d = p - uBoat.xy;
        float al = dot(d, f) + uBoatLen * 0.5; float si = dot(d, r);
        if (al < 0.0) {
            float b = -al;
            float arm = abs(si) - b * 0.36;
            float w = exp(-b / 14.0) * exp(-arm * arm / (0.25 + 0.04 * b));
            float wave = sin(b * 4.5 - uTime * 7.0 + abs(si) * 2.0);
            g += normalize(-f + r * (si >= 0.0 ? 1.5 : -1.5)) * wave * w * 0.35 * sp;
            float trail = exp(-b / 6.0) * exp(-si * si / (0.18 + 0.04 * b));
            foam += trail * sp * 0.45 * (0.55 + 0.45 * sin(b * 9.0 + uTime * 5.0 + si * 7.0));
            foam += w * sp * 0.35 * max(0.0, wave);
        }
        // the bow pushing water aside
        float bowd = length(d - f * uBoatLen * 0.45);
        foam += exp(-bowd * bowd / 0.35) * sp * 0.3;
    }
    vec3 n = normalize(vec3(g, 1.0));
    vec3 v = normalize(uCam - vW);
    float fr = 0.03 + 0.97 * pow(1.0 - max(0.0, dot(n, v)), 4.0);
    vec3 r;
    vec3 deep;
    if (uOutside > 0.5) {
        vec3 rd = reflect(-v, n);
        r = mix(uHor, uZen, smoothstep(0.0, 0.5, rd.z));
        r += uSunCol * pow(max(0.0, dot(rd, uSunDir)), 300.0) * 4.0 * (1.0 - uNight);
        deep = mix(vec3(0.03, 0.10, 0.10), uHor * 0.25, 0.5);
    } else if (uHasRefl > 0.5) {
        vec2 uv = gl_FragCoord.xy / uScreen + n.xy * 0.04;
        r = texture(uRefl, uv).rgb / max(uOut, 0.01);
        deep = vec3(0.010, 0.040, 0.045);
    } else {
        vec3 rd = reflect(-v, n);
        r = mix(vec3(0.35, 0.22, 0.15), vec3(0.10, 0.07, 0.05), smoothstep(0.1, 0.7, rd.z));
        deep = vec3(0.010, 0.040, 0.045);
    }
    vec3 c = mix(deep, r, clamp(0.35 + fr, 0.0, 1.0));
    if (uOutside < 0.5) for (int i = 0; i < 4; i++) {
        vec3 L = normalize(uSpotP[i].xyz - vW); vec3 h = normalize(L + v);
        c += vec3(1.0, 0.85, 0.6) * pow(max(0.0, dot(n, h)), 300.0) * 1.2 * uSpotP[i].w;
    }
    c = mix(c, vec3(0.85, 0.88, 0.86) * (uOutside > 0.5 ? (0.25 + 0.6 * (1.0 - uNight)) : 0.55), clamp(foam, 0.0, 0.85));
    if (uOutside > 0.5) c = mix(c, uHor, 1.0 - exp(-length(vW - uCam) / 1400.0));
    o = vec4(c * uOut, 1.0);
}"""
    private val SHAFT_FS = """#version 300 es
precision mediump float;
in vec3 vW; in vec3 vN; in vec4 vA; in vec2 vUv;
uniform float uOut; uniform float uK;
out vec4 o;
void main() {
    // brightest at the lamp, gone at the floor; faint, dust-in-the-light
    float a = vUv.y * vUv.y * uK;
    o = vec4(vec3(1.0, 0.86, 0.62) * a * uOut, 1.0);
}"""

    private fun programs() {
        if (prog == null) {
            prog = Program(VS, fs(16), "dealer")
            waterP = Program(WATER_VS, WATER_FS, "dealerWater")
            shaftP = Program(VS, SHAFT_FS, "dealerShaft")
        }
    }

    // ---------------------------------------------------------------- the spot rig: over every display boat and three on the stage
    private val spotP = FloatArray(16 * 4); private val spotD = FloatArray(16 * 4); private var nSpots = 0
    private fun rig(selX: Float, selY: Float, max: Int) {
        // the spots nearest the boat looked at (all of them on the better tiers)
        val all = ArrayList<FloatArray>()
        for (it in layout) when (it.kind) {
            "water", "floor" -> all.add(floatArrayOf(it.x, it.y * 0.85f, EAVE - 0.9f, it.x, it.y, it.z, 1f, 0.82f))
            "stage" -> for (k in 0 until 3) { val a = k * 2.1f; all.add(floatArrayOf(it.x + 5.5f * cos(a), it.y + 5.5f * sin(a), EAVE - 0.8f, it.x, it.y, it.z + 1f, 1.3f, 0.84f)) }
        }
        all.sortBy { hypot(it[3] - selX, it[4] - selY) }
        nSpots = min(min(max, 16), all.size)
        for (i in 0 until nSpots) {
            val s = all[i]
            spotP[i * 4] = s[0]; spotP[i * 4 + 1] = s[1]; spotP[i * 4 + 2] = s[2]; spotP[i * 4 + 3] = s[6]
            var dx = s[3] - s[0]; var dy = s[4] - s[1]; var dz = s[5] - s[2]; val l = sqrt(dx * dx + dy * dy + dz * dz); dx /= l; dy /= l; dz /= l
            spotD[i * 4] = dx; spotD[i * 4 + 1] = dy; spotD[i * 4 + 2] = dz; spotD[i * 4 + 3] = s[7]
        }
    }

    // ---------------------------------------------------------------- the camera
    private var camX = 30f; private var camY = -8f; private var camZ = 5f
    private var tgtX = 4f; private var tgtY = 0f; private var tgtZ = 1.5f
    private var orbitR = 9f; private var shift = 0f
    private var ttAngle = 0f; private var time = 0f
    private var lastPhase = Dealer.Phase.OUTSIDE
    private val view = FloatArray(16); private val proj = FloatArray(16); private val vp = FloatArray(16)
    private val mirror = Mat4.identity().also { it[10] = -1f }
    private val ht = Mat4.HullTransform(); private val model = FloatArray(16); private val tmp = FloatArray(16)
    private val st = FloatArray(4)
    private var prevHead = 0f; private var roll = 0f

    /** where the boat [sel] (0 = yours, in the berth) stands: x, y, z, heading */
    private fun stand(sel: Int, out: FloatArray): FloatArray {
        val m = Dealer.showroomAt(sel)
        val it = if (m == null) null else layout.firstOrNull { (it.kind == "water" || it.kind == "floor" || it.kind == "stage") && it.mesh == m.mesh }
        if (it == null) { out[0] = Dealer.pose[0]; out[1] = Dealer.pose[1]; out[2] = 0f; out[3] = Dealer.pose[2]; return out }
        out[0] = it.x; out[1] = it.y; out[2] = it.z; out[3] = it.h; return out
    }
    private fun lengthOf(sel: Int): Float {
        if (sel <= 0) { val a = BoatGarage.activeModel(); return if (a.id == "starter") 5.5f else (hulls[a.mesh]?.length ?: a.lengthM) }
        val m = Dealer.showroomAt(sel) ?: return 6f
        return hulls[m.mesh]?.length ?: m.lengthM
    }


    // ================================================================ the showroom in the world
    // Drawn in the city's own pass, out on the lagoon (core/Dealer.ABS_X/Y): the city's water fills the basin and the
    // lagoon round it, the player's own boat is the real one. The showroom's frame is turned into the world by toWorld.
    fun toWorld(out: FloatArray): FloatArray {
        val c = cos(Dealer.ABS_ROT); val sn = sin(Dealer.ABS_ROT)
        out.fill(0f); out[0] = c; out[1] = sn; out[4] = -sn; out[5] = c; out[10] = 1f; out[15] = 1f; out[12] = Dealer.ABS_X; out[13] = Dealer.ABS_Y
        return out
    }
    val eye get() = floatArrayOf(camX, camY, camZ)
    val aim get() = floatArrayOf(tgtX, tgtY, tgtZ)
    val shiftX get() = -shift
    val fovDeg get() = if (Dealer.phase == Dealer.Phase.SHOWROOM) 50f else 48f
    /** the showroom's camera for this frame (showroom frame) */
    fun updateCamera(dt: Float) {
        time += dt
        val p = Dealer.pose
        val phase = Dealer.phase
        val sel = Controls.dealerSel
        // ---- the camera
        val k = 1f - exp(-dt * 3.2f)
        if (phase == Dealer.Phase.SHOWROOM) {
            stand(sel, st)
            if (!Controls.dealerDragging) { Controls.dealerYaw += Controls.dealerSpin * dt; Controls.dealerSpin *= exp(-dt * 2.5f) }
            val len = lengthOf(sel)
            val r = (3.6f + len * 1.05f) * Controls.dealerZoom
            // a three-quarter view from the aisle side of where it stands (never from behind a wall or the LED screen):
            // boats on the water are looked at from the channel, boats on the floor from the walkway along the basin
            val ay = when {
                abs(st[1]) < 1f -> -3f
                abs(st[1]) < 9f -> st[1] - sign(st[1]) * 4f
                else -> st[1] - sign(st[1]) * 5f
            }
            // from the bow quarter (the boats face the back of the hall); the hero on its stage from the front
            val dx = if (abs(st[1]) < 1f) 6f else -6f
            val yaw = atan2(ay - st[1], dx) - 0.30f * sign(st[1] + 0.01f) * sign(dx) + Controls.dealerYaw
            val pitch = Controls.dealerPitch
            val wantTX = st[0]; val wantTY = st[1]; val wantTZ = st[2] + 0.9f
            if (lastPhase != Dealer.Phase.SHOWROOM) { tgtX = wantTX; tgtY = wantTY; tgtZ = wantTZ }
            tgtX += (wantTX - tgtX) * k; tgtY += (wantTY - tgtY) * k; tgtZ += (wantTZ - tgtZ) * k
            orbitR += (r - orbitR) * k
            var cx = tgtX + cos(yaw) * cos(pitch) * orbitR; var cy = tgtY + sin(yaw) * cos(pitch) * orbitR
            var cz = max(tgtZ + sin(pitch) * orbitR, 1.2f)
            // inside the hall, never through a wall or the roof
            cx = cx.coerceIn(-HL + 0.8f, HL - 0.6f); cy = cy.coerceIn(-HW + 0.8f, HW - 0.8f); cz = min(cz, EAVE - 1.2f)
            camX += (cx - camX) * min(1f, k * 1.6f); camY += (cy - camY) * min(1f, k * 1.6f); camZ += (cz - camZ) * min(1f, k * 1.6f)
            shift += (Controls.dealerShift - shift) * k
        } else {
            // the glide in (or out): from the corner by the gate, the camera following your boat round the basin
            val cx = HL - 4.5f; val cy = BHW - 1.2f; val cz = 4.4f
            if (lastPhase != phase) { camX = cx; camY = cy; camZ = cz; tgtX = p[0]; tgtY = p[1]; tgtZ = 1.0f }
            val tx = p[0] + cos(p[2]) * 2.5f; val ty = p[1] + sin(p[2]) * 2.5f
            val drift = if (phase == Dealer.Phase.ARRIVING) (Dealer.t / Dealer.ARRIVE_S).coerceIn(0f, 1f) else 0.4f
            camX += (cx - 3f * drift - camX) * k; camY += (cy - camY) * k; camZ += (cz - 0.8f * drift - camZ) * k
            tgtX += (tx - tgtX) * k * 1.5f; tgtY += (ty - tgtY) * k * 1.5f; tgtZ += (1.0f - tgtZ) * k
            shift += (0f - shift) * k
        }
        lastPhase = phase
    }
    private val vpW = FloatArray(16); private val gateM = FloatArray(16)
    private var gateMesh: Mesh? = null
    /** the hall, its boats and its glass into the world pass; the gate's shutter; not the water (the city's), not your boat */
    fun drawInWorld(vpWorld: FloatArray, m: FloatArray, cx: Float, cy: Float, cz: Float, outK: Float, simple: Boolean, quality: Int, dt: Float) {
        programs()
        val savX = camX; val savY = camY; val savZ = camZ
        camX = cx; camY = cy; camZ = cz
        Mat4.mul(vpWorld, m, vpW)
        val p = Dealer.pose
        val sel = Controls.dealerSel
        if (Dealer.phase == Dealer.Phase.SHOWROOM) stand(sel, st)
        val selX = if (Dealer.phase == Dealer.Phase.SHOWROOM) st[0] else p[0]; val selY = if (Dealer.phase == Dealer.Phase.SHOWROOM) st[1] else p[1]
        rig(selX, selY, if (simple) 4 else if (quality <= 1) 8 else 16)
        ttAngle += dt * 0.35f
        glDisable(GL_CULL_FACE); glEnable(GL_DEPTH_TEST); glDepthMask(true); glDisable(GL_BLEND)
        ownInScene = false
        drawAll(vpW, outK, !simple && quality >= 1, mirrorPass = false, simple = simple)
        ownInScene = true
        // the gate's roll-up shutter: comes down behind you (slow, quick, slow), up again for the way out
        val g0 = Dealer.gate; val g = g0 * g0 * (3f - 2f * g0)
        val gh = 5.25f; val bottom = gh * g
        if (bottom < gh - 0.03f) {
            val gm = gateMesh ?: Mesh(com.blazebaal.venice.core.BoatDress.Out().also { o ->
                for (k in 0 until 24) com.blazebaal.venice.core.BoatDress.box(o, 0f, 0f, k / 24f + 0.5f / 24f, 0.03f, 0.5f, 0.45f / 24f, -1.55f, floatArrayOf(0.6f, 0.62f, 0.64f))
            }.result()).also { gateMesh = it }
            val pr = prog!!
            pr.f("uMode", 0f)
            gateM.fill(0f); gateM[0] = 1f; gateM[5] = 13.6f; gateM[10] = gh - bottom; gateM[12] = Dealer.GATE_X + 0.3f; gateM[14] = bottom; gateM[15] = 1f
            pr.mat4("uModel", gateM); gm.draw()
        }
        glEnable(GL_BLEND); glDepthMask(false)
        val pr = prog!!
        pr.use()
        glBlendColor(0f, 0f, 0f, 0.12f); glBlendFunc(GL_CONSTANT_ALPHA, GL_ONE_MINUS_CONSTANT_ALPHA)
        pr.mat4("uModel", ident); pr.f("uMode", 1f)
        glassM?.draw()
        if (!simple) {
            val sp = shaftP!!
            sp.use(); sp.mat4("uVP", vpW); sp.mat4("uModel", ident); sp.f("uOut", outK); sp.f("uK", (if (quality >= 2) 0.10f else 0.07f) * (0.6f + 0.4f * DayCycle.night))
            glBlendFunc(GL_ONE, GL_ONE); shafts?.draw()
        }
        glDepthMask(true); glDisable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glEnable(GL_CULL_FACE)
        camX = savX; camY = savY; camZ = savZ
    }
    /** false while the showroom is drawn in the world: your boat is the city's own then */
    private var ownInScene = true

    /** one frame of the showroom into the bound target (w x h); [outK] scales the output (0.5 on 8-bit targets) */
    fun draw(dt: Float, w: Int, h: Int, outK: Float, simple: Boolean, quality: Int) {
        programs()
        glDisable(GL_CULL_FACE); glEnable(GL_DEPTH_TEST); glDepthMask(true); glDisable(GL_BLEND)
        time += dt
        val p = Dealer.pose
        val phase = Dealer.phase
        val sel = Controls.dealerSel
        // ---- the camera
        val k = 1f - exp(-dt * 3.2f)
        if (phase == Dealer.Phase.SHOWROOM) {
            stand(sel, st)
            if (!Controls.dealerDragging) { Controls.dealerYaw += Controls.dealerSpin * dt; Controls.dealerSpin *= exp(-dt * 2.5f) }
            val len = lengthOf(sel)
            val r = (3.6f + len * 1.05f) * Controls.dealerZoom
            // a three-quarter view from the aisle side of where it stands (never from behind a wall or the LED screen):
            // boats on the water are looked at from the channel, boats on the floor from the walkway along the basin
            val ay = when {
                abs(st[1]) < 1f -> -3f
                abs(st[1]) < 9f -> st[1] - sign(st[1]) * 4f
                else -> st[1] - sign(st[1]) * 5f
            }
            // from the bow quarter (the boats face the back of the hall); the hero on its stage from the front
            val dx = if (abs(st[1]) < 1f) 6f else -6f
            val yaw = atan2(ay - st[1], dx) - 0.30f * sign(st[1] + 0.01f) * sign(dx) + Controls.dealerYaw
            val pitch = Controls.dealerPitch
            val wantTX = st[0]; val wantTY = st[1]; val wantTZ = st[2] + 0.9f
            if (lastPhase != Dealer.Phase.SHOWROOM) { tgtX = wantTX; tgtY = wantTY; tgtZ = wantTZ }
            tgtX += (wantTX - tgtX) * k; tgtY += (wantTY - tgtY) * k; tgtZ += (wantTZ - tgtZ) * k
            orbitR += (r - orbitR) * k
            var cx = tgtX + cos(yaw) * cos(pitch) * orbitR; var cy = tgtY + sin(yaw) * cos(pitch) * orbitR
            var cz = max(tgtZ + sin(pitch) * orbitR, 1.2f)
            // inside the hall, never through a wall or the roof
            cx = cx.coerceIn(-HL + 0.8f, HL - 0.6f); cy = cy.coerceIn(-HW + 0.8f, HW - 0.8f); cz = min(cz, EAVE - 1.2f)
            camX += (cx - camX) * min(1f, k * 1.6f); camY += (cy - camY) * min(1f, k * 1.6f); camZ += (cz - camZ) * min(1f, k * 1.6f)
            shift += (Controls.dealerShift - shift) * k
        } else {
            // the glide in (or out): from the corner by the gate, the camera following your boat round the basin
            val cx = HL - 4.5f; val cy = BHW - 1.2f; val cz = 4.4f
            if (lastPhase != phase) { camX = cx; camY = cy; camZ = cz; tgtX = p[0]; tgtY = p[1]; tgtZ = 1.0f }
            val tx = p[0] + cos(p[2]) * 2.5f; val ty = p[1] + sin(p[2]) * 2.5f
            val drift = if (phase == Dealer.Phase.ARRIVING) (Dealer.t / Dealer.ARRIVE_S).coerceIn(0f, 1f) else 0.4f
            camX += (cx - 3f * drift - camX) * k; camY += (cy - camY) * k; camZ += (cz - 0.8f * drift - camZ) * k
            tgtX += (tx - tgtX) * k * 1.5f; tgtY += (ty - tgtY) * k * 1.5f; tgtZ += (1.0f - tgtZ) * k
            shift += (0f - shift) * k
        }
        lastPhase = phase
        Mat4.lookAt(camX, camY, camZ, tgtX, tgtY, tgtZ, 0f, 0f, 1f, view)
        Mat4.perspective(Math.toRadians(if (phase == Dealer.Phase.SHOWROOM) 50.0 else 48.0).toFloat(), w.toFloat() / h, 0.25f, 4000f, proj)
        // the boat in the middle of what the page leaves free: x_ndc = (... + m8 z) / -z, so -m8 moves the picture
        proj[8] -= shift
        Mat4.mul(proj, view, vp)
        val selX = if (phase == Dealer.Phase.SHOWROOM) st[0] else p[0]; val selY = if (phase == Dealer.Phase.SHOWROOM) st[1] else p[1]
        rig(selX, selY, if (simple) 4 else if (quality <= 1) 8 else 16)
        // the Albatro's stage turns all the time: a full turn every 18 s
        ttAngle += dt * 0.35f
        // your boat: rolls into its turns, lifts its bow a little under way
        var dh = p[2] - prevHead; if (dh > PI) dh -= (2 * PI).toFloat(); if (dh < -PI) dh += (2 * PI).toFloat()
        prevHead = p[2]
        roll += ((if (dt > 0f) -dh / dt * 0.35f else 0f).coerceIn(-0.12f, 0.12f) - roll) * min(1f, dt * 3f)

        val hiTier = !simple && quality >= 1
        var hasRefl = false
        if (hiTier) {
            // ---- the basin's reflection: the hall (and the sky through the gate) mirrored in the water at half resolution
            val rw = max(64, w / 2); val rh = max(64, h / 2)
            val r = refl?.takeIf { it.w == rw && it.h == rh } ?: run { refl?.release(); Target(rw, rh, false, true).also { refl = it } }
            val prev = IntArray(1); glGetIntegerv(GL_FRAMEBUFFER_BINDING, prev, 0)
            r.bind()
            glClearColor(0.02f, 0.02f, 0.03f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            val mvpM = Mat4.mul(vp, mirror)
            drawOutside(mvpM, outK, true)
            drawAll(mvpM, outK, false, mirrorPass = true, simple = true)
            glBindFramebuffer(GL_FRAMEBUFFER, prev[0]); glViewport(0, 0, w, h)
            hasRefl = true
        }
        glClearColor(0.02f, 0.02f, 0.03f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        // ---- outside: the sky, Sant'Elena, the lagoon, a boat going by
        drawOutside(vp, outK, false)
        water(vp, outK, outside = true, hasRefl = false, w = w, h = h)
        // ---- the hall, the boats
        drawAll(vp, outK, hiTier, mirrorPass = false, simple = simple)
        // ---- the water of the basin
        water(vp, outK, outside = false, hasRefl = hasRefl, w = w, h = h)
        // ---- glass (windows, cabinets, windscreens) and the light shafts, blended
        glEnable(GL_BLEND); glDepthMask(false)
        val pr = prog!!
        pr.use()
        glBlendColor(0f, 0f, 0f, 0.12f)
        glBlendFunc(GL_CONSTANT_ALPHA, GL_ONE_MINUS_CONSTANT_ALPHA)
        pr.mat4("uModel", ident); pr.f("uMode", 1f)
        glassM?.draw()
        if (!simple) {
            val sp = shaftP!!
            sp.use(); sp.mat4("uVP", vp); sp.mat4("uModel", ident); sp.f("uOut", outK); sp.f("uK", (if (quality >= 2) 0.10f else 0.07f) * (0.6f + 0.4f * DayCycle.night))
            glBlendFunc(GL_ONE, GL_ONE)
            shafts?.draw()
        }
        glDepthMask(true); glDisable(GL_BLEND)
    }
    private val ident = Mat4.identity()

    /** the sun in the hall's own frame: the hall runs along the shore at Dealer.ROT, so the world's direction turns
     *  by -ROT (the light through the windows comes from where it really is) */
    private val sunLocal = FloatArray(3)
    private fun sun(pr: Program) {
        val c = cos(-Dealer.ABS_ROT); val s = sin(-Dealer.ABS_ROT); val d = DayCycle.sunDir
        sunLocal[0] = d[0] * c - d[1] * s; sunLocal[1] = d[0] * s + d[1] * c; sunLocal[2] = d[2]
        pr.vec3("uSunDir", sunLocal); pr.vec3("uSunCol", DayCycle.sunCol); pr.vec3("uSkyAmb", DayCycle.skyAmb)
        pr.vec3("uZen", DayCycle.zenith); pr.vec3("uHor", DayCycle.horizon); pr.f("uNight", DayCycle.night)
    }

    private fun water(mvp: FloatArray, outK: Float, outside: Boolean, hasRefl: Boolean, w: Int, h: Int) {
        val wp = waterP ?: return
        wp.use(); wp.mat4("uVP", mvp); wp.vec3("uCam", camX, camY, camZ); wp.f("uTime", time); wp.f("uOut", outK)
        wp.f("uZ", if (outside) -0.05f else 0f)
        wp.f("uOutside", if (outside) 1f else 0f); sun(wp)
        wp.f("uHasRefl", if (hasRefl) 1f else 0f); glUniform2f(wp.loc("uScreen"), w.toFloat(), h.toFloat())
        glUniform4fv(wp.loc("uSpotP"), 4, spotP, 0)
        val p = Dealer.pose
        val moving = Dealer.phase == Dealer.Phase.ARRIVING || Dealer.phase == Dealer.Phase.LEAVING
        glUniform4f(wp.loc("uBoat"), p[0], p[1], p[2], if (moving) p[3] else 0f)
        wp.f("uBoatLen", lengthOf(0))
        if (hasRefl) { glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, refl!!.tex); wp.i("uRefl", 0) }
        (if (outside) lagoonQuad else basinQuad)?.draw()
    }

    private fun setCommon(pr: Program, mvp: FloatArray, outK: Float, mirrorPass: Boolean) {
        pr.use(); pr.mat4("uVP", mvp); pr.vec3("uCam", camX, camY, camZ); pr.f("uOut", outK); pr.f("uTime", time)
        pr.f("uMirror", if (mirrorPass) 1f else 0f)
        glUniform4fv(pr.loc("uSpotP"), 16, spotP, 0); glUniform4fv(pr.loc("uSpotD"), 16, spotD, 0); pr.i("uSpots", nSpots)
        sun(pr); pr.f("uWin", DayCycle.windows); pr.f("uStars", DayCycle.stars)
    }

    /** the backdrop out of the windows, and now and then an ACTV motoscafo crossing the lagoon */
    private val npcRuns = arrayOf(floatArrayOf(70f, -78f, 1f, 0f), floatArrayOf(95f, -122f, -1f, 40f))
    private fun drawOutside(mvp: FloatArray, outK: Float, mirrorPass: Boolean) {
        val pr = prog ?: return
        setCommon(pr, mvp, outK, mirrorPass)
        pr.f("uMode", 2f); pr.mat4("uModel", ident)
        outside?.draw()
        npc?.let { m ->
            for (run in npcRuns) {
                val period = run[0]; val y = run[1]; val dir = run[2]; val off = run[3]
                val u = ((time + off) % period) / period
                val x = if (dir > 0f) -420f + u * 940f else 520f - u * 940f
                ht.set(x, y, 0.05f * sin(time * 1.3f + off), if (dir > 0f) 0f else PI.toFloat(), 0f, 0f, 1f, 0f, model)
                pr.mat4("uModel", model); m.draw()
            }
        }
    }

    /** roughly in view: the boat's bounding sphere against the sides of the frustum (clip space, with margin) */
    private fun visible(m: FloatArray, x: Float, y: Float, z: Float, r: Float): Boolean {
        val cx = m[0] * x + m[4] * y + m[8] * z + m[12]; val cy = m[1] * x + m[5] * y + m[9] * z + m[13]; val cw = m[3] * x + m[7] * y + m[11] * z + m[15]
        if (cw < -r) return false
        val lim = cw + r * 2.2f
        return abs(cx) < lim && abs(cy) < lim
    }

    private fun drawAll(mvp: FloatArray, outK: Float, boatsGlass: Boolean, mirrorPass: Boolean, simple: Boolean) {
        val pr = prog!!
        setCommon(pr, mvp, outK, mirrorPass)
        // in the mirror only what stands over the water shows: the hall above, the boats
        pr.mat4("uModel", ident); pr.f("uMode", 1f)
        interior?.draw()
        // the turning stage
        layout.firstOrNull { it.kind == "turntable" }?.let { t ->
            Mat4.mul(Mat4.translation(t.x, t.y, t.z), Mat4.rotZ(ttAngle), model)
            pr.mat4("uModel", model); turntable?.draw()
        }
        pr.f("uMode", 0f)
        // the boats on show (the hero turns with its stage), the model in the case, the ones hanging from the trusses
        for (it in layout) {
            if (it.kind != "water" && it.kind != "floor" && it.kind != "stage" && it.kind != "case" && it.kind != "hang") continue
            val hm = hulls[it.mesh] ?: continue
            // the mirror shows only what floats in the basin; Semplice leaves out the little models
            if (mirrorPass && it.kind != "water" && it.kind != "stage") continue
            if (simple && (it.kind == "case" || it.kind == "hang")) continue
            if (!visible(mvp, it.x, it.y, it.z + 1f, 6f * it.s)) continue
            val yaw = if (it.kind == "stage") it.h + ttAngle else it.h
            val bob = if (it.kind == "water") 0.03f * sin(time * 1.1f + it.x) else 0f
            val rl = if (it.kind == "water") 0.012f * sin(time * 0.8f + it.y) else 0f
            ht.set(it.x, it.y, it.z + bob, yaw, 0f, rl, it.s, 0f, model)
            pr.mat4("uModel", model); hm.mesh?.draw()
            if (it.kind != "hang" && it.kind != "case") BoatModels.FOR_SALE.firstOrNull { m -> m.mesh == it.mesh }?.let { bm -> engines(pr, hm, model, bm.engines, bm.maxHp) }
            if (boatsGlass) { glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); hm.glassMesh?.draw(); glDisable(GL_BLEND) }
        }
        // the engine wall
        if (!mirrorPass) for (it in layout) if (it.kind == "engine") {
            Mat4.mul(Mat4.translation(it.x, it.y, it.z), Mat4.mul(Mat4.rotZ(it.h), Mat4.identity().also { m -> m[0] = it.s; m[5] = it.s; m[10] = it.s }), model)
            pr.mat4("uModel", model); outboard?.draw()
        }
        // your boat: in its berth, or gliding in / out (only in the old separate scene: in the world it is the real one)
        if (!ownInScene) return
        val p = Dealer.pose
        val under = (p[3] / 6f).coerceIn(0f, 1.3f)
        val bob = 0.03f * sin(time * 1.3f) + 0.02f * under
        val pitch = -0.035f * under + 0.01f * sin(time * 1.7f)
        val act = BoatGarage.activeModel()
        if (act.id == "starter") {
            ht.set(p[0], p[1], bob, p[2], pitch, roll, Boat.SCALE, Boat.MESH_CX, model)
            pr.mat4("uModel", model); starter?.draw()
        } else hulls[act.mesh]?.let { hm ->
            ht.set(p[0], p[1], bob, p[2], pitch, roll, 1f, hm.centre, model)
            pr.mat4("uModel", model); hm.mesh?.draw(); engines(pr, hm, model, act.engines, act.maxHp)
        }
    }
    private fun engines(pr: Program, hm: HullModel, m: FloatArray, n: Int, hp: Int) {
        val ob = outboard ?: return
        val e = hm.engines(n)
        val k = hm.engineScale(hp / max(1, n))
        val sc = Mat4.identity().also { it[0] = k; it[5] = k; it[10] = k }
        var i = 0
        while (i < e.size) {
            Mat4.mul(m, Mat4.mul(Mat4.translation(e[i], e[i + 1], e[i + 2]), sc), tmp)
            pr.mat4("uModel", tmp); ob.draw()
            i += 3
        }
        pr.mat4("uModel", m)
    }
}
