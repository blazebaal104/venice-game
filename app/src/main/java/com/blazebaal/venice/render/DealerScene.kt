// The boat dealer's showroom (core/Dealer, ui/DealerPage): a separate place with its own shaders, drawn instead of
// the city while you are inside. The hall comes from tools/blender/boats/venice/dealer_interior.py with its lighting
// baked into the vertex colours (two tiers: the Blender "core" set for Semplice, everything for the rest); here go on
// top only what changes: the speculars of the spot rig on every surface, the gloss of the floors, a reflective basin
// (a mirrored pass on the better tiers), fake light shafts, the turning stage under the hero boat, the boats
// themselves (lit live by the same spots) and the camera: the glide in from the gate, then the orbit round the boat
// you look at.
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
    val centre: Float; val transomX: Float; val transomZ: Float
    init {
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        var i = 0
        while (i < data.size) { lo = min(lo, data[i]); hi = max(hi, data[i]); i += 12 }
        centre = (lo + hi) / 2f; transomX = lo
        var zt = 0.3f; i = 0
        while (i < data.size) { if (data[i] < lo + 0.15f && abs(data[i + 1]) < 0.3f) zt = max(zt, data[i + 2]); i += 12 }
        transomZ = min(zt, 1.1f)
    }
    fun upload() { if (mesh == null) { mesh = Mesh(data); glass?.let { if (it.isNotEmpty()) glassMesh = Mesh(it) } } }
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
    private class Item(val kind: String, val mesh: String, val x: Float, val y: Float, val z: Float, val h: Float, val s: Float)
    private class Loaded(val hi: Boolean, val interior: FloatArray, val glass: FloatArray?, val turntable: FloatArray?, val shafts: FloatArray?,
                         val layout: List<Item>, val hulls: Map<String, HullModel>, val outboard: FloatArray?, val starter: FloatArray?)

    @Volatile private var loaded: Loaded? = null
    @Volatile private var loadingTier = -1
    private var tier = -1
    private var interior: Mesh? = null; private var glassM: Mesh? = null; private var turntable: Mesh? = null; private var shafts: Mesh? = null
    private var outboard: Mesh? = null; private var starter: Mesh? = null; private var waterQuad: Mesh? = null
    private var layout: List<Item> = emptyList()
    private var hulls: Map<String, HullModel> = emptyMap()
    private var prog: Program? = null; private var waterP: Program? = null; private var shaftP: Program? = null
    private var refl: Target? = null
    val ready get() = interior != null

    // ---------------------------------------------------------------- streaming
    /** decode everything off the GL thread (no-op if already there or on the way) */
    fun prefetch(hi: Boolean) {
        val want = if (hi) 1 else 0
        if (loadingTier == want || (tier == want && interior != null)) return
        loadingTier = want
        Thread {
            try {
                val am = ctx.assets
                val name = if (hi) "interior_hi" else "interior_lo"
                val inter = readMeshFloats(ctx, "dealer/$name.mesh") ?: return@Thread
                val gl = readMeshFloats(ctx, "dealer/${name}_glass.mesh")
                val items = am.open("dealer/layout.txt").bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map {
                    val p = it.trim().split(Regex("\\s+"))
                    Item(p[0], p[1], p[2].toFloat(), p[3].toFloat(), p[4].toFloat(), p[5].toFloat(), p[6].toFloat())
                }
                val hs = HashMap<String, HullModel>()
                for (m in BoatModels.FOR_SALE) HullModel.load(ctx, m.mesh)?.let { hs[m.mesh] = it }
                val starterData = readMeshFloats(ctx, "boat.mesh")?.also { stretchStarter(it) }
                loaded = Loaded(hi, inter, gl, readMeshFloats(ctx, "dealer/turntable.mesh"), readMeshFloats(ctx, "dealer/shafts.mesh"), items, hs,
                    readMeshFloats(ctx, "dealer/outboard.mesh"), starterData)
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
        loaded = null
        releaseMeshes()
        interior = Mesh(l.interior); l.glass?.let { if (it.isNotEmpty()) glassM = Mesh(it) }
        l.turntable?.let { turntable = Mesh(it) }; l.shafts?.let { shafts = Mesh(it) }
        l.outboard?.let { outboard = Mesh(it) }; l.starter?.let { starter = Mesh(it) }
        for (h in l.hulls.values) h.upload()
        hulls = l.hulls; layout = l.layout; tier = if (l.hi) 1 else 0
        return true
    }
    private fun releaseMeshes() {
        interior?.release(); glassM?.release(); turntable?.release(); shafts?.release(); outboard?.release(); starter?.release()
        interior = null; glassM = null; turntable = null; shafts = null; outboard = null; starter = null
        for (h in hulls.values) h.release(); hulls = emptyMap()
    }
    /** frees everything (GL thread): far from Sant'Elena, or the GL context going */
    fun release() {
        releaseMeshes(); loaded = null; tier = -1
        refl?.release(); refl = null
        waterQuad?.release(); waterQuad = null
    }
    /** the context was lost: the GL names are gone, forget them without deleting */
    fun lost() { interior = null; glassM = null; turntable = null; shafts = null; outboard = null; starter = null; hulls = emptyMap(); refl = null; waterQuad = null; prog = null; waterP = null; shaftP = null; tier = -1 }
    val tierLoaded get() = tier

    // ---------------------------------------------------------------- shaders
    private val VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aN; layout(location=2) in vec2 aUv; layout(location=3) in vec4 aA;
uniform mat4 uVP; uniform mat4 uModel; uniform float uClip;
out vec3 vW; out vec3 vN; out vec4 vA; out vec2 vUv;
void main() {
    vec4 w = uModel * vec4(aP, 1.0);
    vW = w.xyz; vN = mat3(uModel) * aN; vA = aA; vUv = aUv;
    gl_Position = uVP * w;
}"""
    // attr.x: >= 14.5 lamps/screens (as they are), 10.5..14.5 baked with a procedural detail (terrazzo, brick, wood,
    // marble; the fraction is the gloss), < 0: -1 - gloss, baked (uBaked 1, the hall) or a boat lit here (uBaked 0)
    private fun fs(spots: Int) = """#version 300 es
precision highp float;
in vec3 vW; in vec3 vN; in vec4 vA; in vec2 vUv;
uniform vec3 uCam; uniform float uBaked; uniform float uOut; uniform float uTime; uniform float uClip; uniform float uMirror;
uniform vec4 uSpotP[$spots]; uniform vec4 uSpotD[$spots]; uniform int uSpots;
out vec4 o;
float hash(vec3 p) { p = fract(p * 0.3183099 + 0.1); p *= 17.0; return fract(p.x * p.y * p.z * (p.x + p.y + p.z)); }
float noise(vec3 x) { vec3 i = floor(x); vec3 f = fract(x); f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash(i), hash(i + vec3(1,0,0)), f.x), mix(hash(i + vec3(0,1,0)), hash(i + vec3(1,1,0)), f.x), f.y),
               mix(mix(hash(i + vec3(0,0,1)), hash(i + vec3(1,0,1)), f.x), mix(hash(i + vec3(0,1,1)), hash(i + vec3(1,1,1)), f.x), f.y), f.z); }
vec3 env(vec3 r) {
    // the hall seen in a gloss: dark timber above, warm walls round, the dusk through the windows and the gate
    float up = r.z;
    vec3 c = mix(vec3(0.20, 0.12, 0.08), vec3(0.10, 0.07, 0.05), smoothstep(0.2, 0.9, up));
    c += vec3(1.0, 0.55, 0.30) * 0.35 * smoothstep(0.25, 0.0, abs(up - 0.25)) * (0.5 + 0.5 * abs(r.y));
    c += vec3(0.9, 0.75, 0.5) * 0.25 * pow(max(0.0, sin(r.x * 9.0)), 30.0) * step(0.5, up);
    return c;
}
void main() {
    if (uMirror > 0.5 && vW.z < uClip) discard;
    float code = vA.x;
    vec3 col = vA.yzw;
    if (code > 14.5) {
        // lamps, LEDs, the signs, the screens (the sunset on the LED wall drifts)
        vec3 e = pow(col, vec3(2.2)) * 1.4;
        if (col.b > col.r * 1.6 && col.b > 0.6) e *= 0.85 + 0.15 * sin(vW.y * 0.8 + uTime * 0.6);
        o = vec4(e * uOut, 1.0); return;
    }
    vec3 n = normalize(vN); if (!gl_FrontFacing) n = -n;
    vec3 v = normalize(uCam - vW);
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
            float along = (abs(n.x) > abs(n.y) ? q.y : q.x) / 0.25 + 0.5 * mod(row, 2.0);
            float mz = smoothstep(0.0, 0.12, fract(q.z / 0.075)) * smoothstep(1.0, 0.88, fract(q.z / 0.075));
            float mx = smoothstep(0.0, 0.05, fract(along)) * smoothstep(1.0, 0.95, fract(along));
            d = mix(1.25, 0.82 + 0.30 * hash(vec3(floor(along), row, 1.0)), mz * mx);
        } else if (k < 13.5) {   // wood: grain along the longest side
            // planks along x (the hall's long axis): fine grain along them, a dark seam every 14 cm across, each
            // plank its own shade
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
        if (uBaked > 0.5) base = pow(col, vec3(2.2));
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
uniform mat4 uVP; out vec3 vW;
void main() { vW = vec3(aP, 0.0); gl_Position = uVP * vec4(vW, 1.0); }"""
    private val WATER_FS = """#version 300 es
precision highp float;
in vec3 vW;
uniform vec3 uCam; uniform float uTime; uniform float uOut; uniform sampler2D uRefl; uniform float uHasRefl; uniform vec2 uScreen;
uniform vec4 uSpotP[4];
out vec4 o;
void main() {
    vec2 p = vW.xy;
    // small slow ripples: two drifting sine sets
    vec2 g = vec2(sin(p.x * 2.3 + uTime * 0.9) + sin(p.x * 3.7 - p.y * 2.1 + uTime * 1.3), sin(p.y * 2.9 - uTime * 0.7) + sin(p.y * 1.7 + p.x * 2.6 + uTime));
    vec3 n = normalize(vec3(g * 0.035, 1.0));
    vec3 v = normalize(uCam - vW);
    float fr = 0.03 + 0.97 * pow(1.0 - max(0.0, dot(n, v)), 4.0);
    vec3 deep = vec3(0.010, 0.040, 0.045);
    vec3 r;
    if (uHasRefl > 0.5) {
        vec2 uv = gl_FragCoord.xy / uScreen;
        uv += n.xy * 0.04;
        r = texture(uRefl, uv).rgb / max(uOut, 0.01);
    } else {
        vec3 rd = reflect(-v, n);
        r = mix(vec3(0.35, 0.22, 0.15), vec3(0.10, 0.07, 0.05), smoothstep(0.1, 0.7, rd.z));
    }
    vec3 c = mix(deep, r, clamp(0.35 + fr, 0.0, 1.0));
    for (int i = 0; i < 4; i++) {
        vec3 L = normalize(uSpotP[i].xyz - vW); vec3 h = normalize(L + v);
        c += vec3(1.0, 0.85, 0.6) * pow(max(0.0, dot(n, h)), 300.0) * 1.2 * uSpotP[i].w;
    }
    o = vec4(c * uOut, 1.0);
}"""
    private val SHAFT_FS = """#version 300 es
precision mediump float;
in vec3 vW; in vec3 vN; in vec4 vA; in vec2 vUv;
uniform vec3 uCam; uniform float uOut; uniform float uK;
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
            waterQuad = Mesh(floatArrayOf(-4f, -6.6f, 70f, -6.6f, 70f, 6.6f, -4f, -6.6f, 70f, 6.6f, -4f, 6.6f, 22f, -40f, 70f, -40f, 70f, 40f, 22f, -40f, 70f, 40f, 22f, 40f), 2, intArrayOf(2))
        }
    }

    // ---------------------------------------------------------------- the spot rig: over every display boat and three on the stage
    private val spotP = FloatArray(16 * 4); private val spotD = FloatArray(16 * 4); private var nSpots = 0
    private val EAVE = 8.6f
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
    private var lastSel = -1
    private val view = FloatArray(16); private val proj = FloatArray(16); private val vp = FloatArray(16); private val mvp = FloatArray(16)
    private val mirror = Mat4.identity().also { it[10] = -1f }
    private val ht = Mat4.HullTransform(); private val model = FloatArray(16); private val tmp = FloatArray(16)

    /** where the boat [sel] (0 = yours at the dock) stands: x, y, z, heading */
    private fun stand(sel: Int, playerX: Float, out: FloatArray): FloatArray {
        if (sel <= 0) { out[0] = playerX; out[1] = 0f; out[2] = 0f; out[3] = PI.toFloat(); return out }
        val m = BoatModels.FOR_SALE.getOrNull(sel - 1)
        val it = layout.firstOrNull { (it.kind == "water" || it.kind == "floor" || it.kind == "stage") && it.mesh == m?.mesh }
        if (it == null) { out[0] = playerX; out[1] = 0f; out[2] = 0f; out[3] = PI.toFloat(); return out }
        out[0] = it.x; out[1] = it.y; out[2] = it.z; out[3] = it.h; return out
    }
    private val st = FloatArray(4)

    /** one frame of the showroom into the bound target (w x h); [outK] scales the output (0.5 on 8-bit targets) */
    fun draw(dt: Float, w: Int, h: Int, outK: Float, simple: Boolean, quality: Int) {
        programs()
        glDisable(GL_CULL_FACE); glEnable(GL_DEPTH_TEST); glDepthMask(true); glDisable(GL_BLEND)
        time += dt
        val p = Dealer.pose
        val px = p[0]
        val phase = Dealer.phase
        val sel = Controls.dealerSel
        // ---- the camera
        val k = 1f - exp(-dt * 3.2f)
        if (phase == Dealer.Phase.SHOWROOM) {
            stand(sel, px, st)
            if (sel != lastSel) { lastSel = sel }
            if (!Controls.dealerDragging) { Controls.dealerYaw += Controls.dealerSpin * dt; Controls.dealerSpin *= exp(-dt * 2.5f) }
            val len = if (sel <= 0) BoatGarage.activeModel().lengthM else (BoatModels.FOR_SALE.getOrNull(sel - 1)?.lengthM ?: 6f)
            val r = (2.6f + len * 0.72f) * Controls.dealerZoom
            // a three-quarter view from the aisle side of where it stands (never from behind a wall or the LED screen)
            val ax = st[0] + 6f; val ay = if (abs(st[1]) < 1f) -3f else st[1] * 0.15f
            val yaw = atan2(ay - st[1], ax - st[0]) + 0.35f + Controls.dealerYaw
            val pitch = Controls.dealerPitch
            val wantTX = st[0]; val wantTY = st[1]; val wantTZ = st[2] + 0.9f
            tgtX += (wantTX - tgtX) * k; tgtY += (wantTY - tgtY) * k; tgtZ += (wantTZ - tgtZ) * k
            orbitR += (r - orbitR) * k
            var cx = tgtX + cos(yaw) * cos(pitch) * orbitR; var cy = tgtY + sin(yaw) * cos(pitch) * orbitR
            var cz = max(tgtZ + sin(pitch) * orbitR, 1.2f)
            // inside the hall, never through a wall or the roof
            cx = cx.coerceIn(-21.3f, 21.5f); cy = cy.coerceIn(-12.3f, 12.3f); cz = min(cz, 7.6f)
            camX += (cx - camX) * min(1f, k * 1.6f); camY += (cy - camY) * min(1f, k * 1.6f); camZ += (cz - camZ) * min(1f, k * 1.6f)
            shift += (Controls.dealerShift - shift) * k
        } else {
            // the glide in (or out): low over the basin by the gate, the boat coming up the water towards the stage
            val u = if (phase == Dealer.Phase.ARRIVING) (Dealer.t / Dealer.ARRIVE_S).coerceIn(0f, 1f) else 1f - (Dealer.t / Dealer.LEAVE_S).coerceIn(0f, 1f)
            val cx = 19f - 6f * u; val cy = -5.4f + 1.2f * u; val cz = 3.2f - 0.8f * u
            if (phase == Dealer.Phase.ARRIVING && Dealer.t < 0.05f) { camX = cx; camY = cy; camZ = cz; tgtX = px; tgtY = 0f; tgtZ = 1.2f; orbitR = 9f }
            camX += (cx - camX) * k; camY += (cy - camY) * k; camZ += (cz - camZ) * k
            tgtX += (px - 2f - tgtX) * k * 1.5f; tgtY += (0f - tgtY) * k; tgtZ += (1.4f - tgtZ) * k
            shift += (0f - shift) * k
        }
        Mat4.lookAt(camX, camY, camZ, tgtX, tgtY, tgtZ, 0f, 0f, 1f, view)
        Mat4.perspective(Math.toRadians(if (phase == Dealer.Phase.SHOWROOM) 50.0 else 46.0).toFloat(), w.toFloat() / h, 0.15f, 160f, proj)
        proj[8] += shift            // the boat in the middle of what the page leaves free
        Mat4.mul(proj, view, vp)
        val tx = if (phase == Dealer.Phase.SHOWROOM) st[0] else px
        rig(tx, if (phase == Dealer.Phase.SHOWROOM) st[1] else 0f, if (simple) 4 else if (quality <= 1) 8 else 16)
        ttAngle += dt * 0.18f

        val hiTier = !simple && quality >= 1
        // ---- the basin's reflection (better tiers): the hall mirrored in the water at half resolution
        val sw = w; val shh = h
        var hasRefl = false
        if (hiTier) {
            val rw = max(64, w / 2); val rh = max(64, h / 2)
            val r = refl?.takeIf { it.w == rw && it.h == rh } ?: run { refl?.release(); Target(rw, rh, false, true).also { refl = it } }
            val prev = IntArray(1); glGetIntegerv(GL_FRAMEBUFFER_BINDING, prev, 0)
            r.bind()
            glClearColor(0.02f, 0.02f, 0.03f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            val mvpM = Mat4.mul(vp, mirror)
            glFrontFace(GL_CW)
            drawAll(mvpM, outK, false, mirrorPass = true, simple = true)
            glFrontFace(GL_CCW)
            glBindFramebuffer(GL_FRAMEBUFFER, prev[0]); glViewport(0, 0, sw, shh)
            hasRefl = true
        }
        // ---- the hall, the boats
        glClearColor(0.02f, 0.02f, 0.03f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        drawAll(vp, outK, hiTier, mirrorPass = false, simple = simple)
        // ---- the water of the basin (and the lagoon through the gate)
        val wp = waterP!!
        wp.use(); wp.mat4("uVP", vp); wp.vec3("uCam", camX, camY, camZ); wp.f("uTime", time); wp.f("uOut", outK)
        wp.f("uHasRefl", if (hasRefl) 1f else 0f); glUniform2f(wp.loc("uScreen"), sw.toFloat(), shh.toFloat())
        glUniform4fv(wp.loc("uSpotP"), 4, spotP, 0)
        if (hasRefl) { glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, refl!!.tex); wp.i("uRefl", 0) }
        waterQuad?.draw()
        // ---- glass (windows, cabinets, windscreens) and the light shafts, blended
        glEnable(GL_BLEND); glDepthMask(false)
        val pr = prog!!
        pr.use()
        glBlendColor(0f, 0f, 0f, 0.12f)
        glBlendFunc(GL_CONSTANT_ALPHA, GL_ONE_MINUS_CONSTANT_ALPHA)
        pr.mat4("uModel", ident); pr.f("uBaked", 1f)
        glassM?.draw()
        if (!simple) {
            val sp = shaftP!!
            sp.use(); sp.mat4("uVP", vp); sp.mat4("uModel", ident); sp.f("uOut", outK); sp.f("uK", if (quality >= 2) 0.10f else 0.07f)
            glBlendFunc(GL_ONE, GL_ONE)
            shafts?.draw()
        }
        glDepthMask(true); glDisable(GL_BLEND)
    }
    private val ident = Mat4.identity()

    private fun setCommon(pr: Program, mvp: FloatArray, outK: Float, mirrorPass: Boolean) {
        pr.use(); pr.mat4("uVP", mvp); pr.vec3("uCam", camX, camY, camZ); pr.f("uOut", outK); pr.f("uTime", time)
        pr.f("uMirror", if (mirrorPass) 1f else 0f); pr.f("uClip", -0.02f)
        glUniform4fv(pr.loc("uSpotP"), 16, spotP, 0); glUniform4fv(pr.loc("uSpotD"), 16, spotD, 0); pr.i("uSpots", nSpots)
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
        // in the mirror only what stands over the water shows (the clip): the hall above, the boats
        pr.mat4("uModel", ident); pr.f("uBaked", 1f)
        interior?.draw()
        // the turning stage
        layout.firstOrNull { it.kind == "turntable" }?.let { t ->
            Mat4.mul(Mat4.translation(t.x, t.y, t.z), Mat4.rotZ(ttAngle), model)
            pr.mat4("uModel", model); turntable?.draw()
        }
        pr.f("uBaked", 0f)
        // the boats on show (the hero turns with its stage), the model in the case, the ones hanging from the trusses
        for (it in layout) {
            val hm = hulls[it.mesh] ?: continue
            // the mirror shows only what floats in the basin; Semplice leaves out the little models
            if (mirrorPass && it.kind != "water" && it.kind != "stage") continue
            if (simple && (it.kind == "case" || it.kind == "hang")) continue
            if (!visible(mvp, it.x, it.y, it.z + 1f, 6f * it.s)) continue
            val yaw = if (it.kind == "stage") it.h + ttAngle else it.h
            when (it.kind) {
                "water", "floor", "stage", "case", "hang" -> {
                    val bob = if (it.kind == "water") 0.03f * sin(time * 1.1f + it.x) else 0f
                    val roll = if (it.kind == "water") 0.012f * sin(time * 0.8f + it.y) else 0f
                    ht.set(it.x, it.y, it.z + bob, yaw, 0f, roll, it.s, hm.centre * 0f, model)
                    pr.mat4("uModel", model); hm.mesh?.draw()
                    if (it.kind != "hang" && it.kind != "case") BoatModels.FOR_SALE.firstOrNull { m -> m.mesh == it.mesh }?.let { bmod -> engines(pr, hm, model, bmod.engines, bmod.maxHp) }
                    if (boatsGlass) { glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); hm.glassMesh?.draw(); glDisable(GL_BLEND) }
                }
            }
        }
        // the engine wall
        if (!mirrorPass) for (it in layout) if (it.kind == "engine") {
            Mat4.mul(Mat4.translation(it.x, it.y, it.z), Mat4.mul(Mat4.rotZ(it.h), Mat4.identity().also { m -> m[0] = it.s; m[5] = it.s; m[10] = it.s }), model)
            pr.mat4("uModel", model); outboard?.draw()
        }
        // your boat at the dock (or gliding in/out)
        val p = Dealer.pose
        val bob = 0.03f * sin(time * 1.3f)
        val act = BoatGarage.activeModel()
        if (act.id == "starter") {
            ht.set(p[0], 0f, bob, p[2], 0f, 0f, Boat.SCALE, Boat.MESH_CX, model)
            pr.mat4("uModel", model); starter?.draw()
        } else hulls[act.mesh]?.let { hm ->
            ht.set(p[0], 0f, bob, p[2], 0f, 0f, 1f, hm.centre, model)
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
