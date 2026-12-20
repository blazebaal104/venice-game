// The call point's beacon, as in Minecraft: a ray of light into the sky that thins out and fades high up, a glowing
// disc at its foot, a ring that keeps spreading from the ray out to the edge of the area, and that edge itself as a
// thick (3D) ring. Yellow, taxi yellow. All additive, no lighting; one small program, four static meshes.
package com.blazebaal.venice.render

import android.opengl.GLES30.*
import kotlin.math.*

class Beacon {
    companion object {
        /** the ring as drawn: a little inside the area where ORMEGGIA is on offer (core/TaxiShift.REACH, 13 m) and a
         *  clear 2 m short of the quay or pontoon (the beacon stands core/CallPoint.OUT = 10 m out from the edge) */
        const val RADIUS = 5.5f
        const val HEIGHT = 260f
        private const val VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec2 aUv;
uniform mat4 uVP; uniform vec3 uAt; uniform vec3 uScale; uniform vec3 uCam;
out vec2 vUv; out float vD;
void main() {
    vec3 w = uAt + aP * uScale;
    vUv = aUv; vD = distance(w, uCam);
    gl_Position = uVP * vec4(w, 1.0);
}
"""
        private const val FS = """#version 300 es
precision mediump float;
in vec2 vUv; in float vD;
uniform vec3 uCol; uniform float uKind; uniform float uTime; uniform float uA;
out vec4 o;
void main() {
    float a = 0.0;
    if (uKind < 0.5) {
        // the ray: bright at the foot, thinning with height (gone well before the top), slow bands rising along it
        float h = vUv.y;
        float fade = pow(1.0 - h, 2.2);
        float band = 0.8 + 0.2 * sin(h * 70.0 - uTime * 5.0);
        float edge = 0.6 + 0.4 * sin(vUv.x * 6.2832 * 3.0 + uTime) * 0.0 + 0.4;
        a = fade * band * edge * 1.6;
    } else if (uKind < 1.5) {
        // the disc at the foot: a bright core, soft towards its rim, a slow pulse
        float r = vUv.x;
        a = (smoothstep(1.0, 0.15, r) * 0.9 + smoothstep(0.35, 0.0, r) * 0.8) * (0.8 + 0.2 * sin(uTime * 3.0));
    } else if (uKind < 2.5) {
        // the spreading ring: a bright band at radius vUv.x = 1 (the mesh is scaled), thin
        float r = vUv.x;
        a = smoothstep(0.86, 0.97, r) * smoothstep(1.0, 0.975, r) * 1.5;
    } else {
        // the area's edge, a tube: brightest along its crest
        float c = 1.0 - abs(vUv.y - 0.5) * 2.0;
        a = (0.35 + 0.65 * c * c) * 1.4 * (0.8 + 0.2 * sin(vUv.x * 6.2832 * 24.0 - uTime * 2.0));
    }
    // far away it must still read: a little brighter with distance (the screen size drops)
    a *= uA * (1.0 + min(vD / 400.0, 1.5) * 0.5);
    o = vec4(uCol * a, 1.0);
}
"""
        private fun cylinder(seg: Int): FloatArray {
            val d = FloatArray(seg * 6 * 5); var o = 0
            fun v(i: Int, top: Boolean) { val a = i.toFloat() / seg * 2f * PI.toFloat(); d[o++] = cos(a); d[o++] = sin(a); d[o++] = if (top) 1f else 0f; d[o++] = i.toFloat() / seg; d[o++] = if (top) 1f else 0f }
            for (i in 0 until seg) { v(i, false); v(i + 1, false); v(i + 1, true); v(i, false); v(i + 1, true); v(i, true) }
            return d
        }
        /** a flat disc (uv.x = radius 0..1) */
        private fun disc(seg: Int): FloatArray {
            val d = FloatArray(seg * 3 * 5); var o = 0
            for (i in 0 until seg) {
                val a0 = i.toFloat() / seg * 2f * PI.toFloat(); val a1 = (i + 1f) / seg * 2f * PI.toFloat()
                d[o++] = 0f; d[o++] = 0f; d[o++] = 0f; d[o++] = 0f; d[o++] = 0f
                d[o++] = cos(a0); d[o++] = sin(a0); d[o++] = 0f; d[o++] = 1f; d[o++] = 0f
                d[o++] = cos(a1); d[o++] = sin(a1); d[o++] = 0f; d[o++] = 1f; d[o++] = 0f
            }
            return d
        }
        /** a tube round the unit circle, in x/y (tube radius t in z/radial, so it scales with the area) */
        private fun torus(seg: Int, ring: Int, t: Float): FloatArray {
            val d = FloatArray(seg * ring * 6 * 5); var o = 0
            fun v(i: Int, j: Int) {
                val a = i.toFloat() / seg * 2f * PI.toFloat(); val b = j.toFloat() / ring * 2f * PI.toFloat()
                val r = 1f + t * cos(b)
                d[o++] = r * cos(a); d[o++] = r * sin(a); d[o++] = t * sin(b); d[o++] = i.toFloat() / seg; d[o++] = j.toFloat() / ring
            }
            for (i in 0 until seg) for (j in 0 until ring) { v(i, j); v(i + 1, j); v(i + 1, j + 1); v(i, j); v(i + 1, j + 1); v(i, j + 1) }
            return d
        }
    }

    private var prog: Program? = null
    private var column: Mesh? = null; private var foot: Mesh? = null; private var wave: Mesh? = null; private var edge: Mesh? = null
    private var broken = false
    private val lay = intArrayOf(3, 2)

    /** [vp] camera view-projection; the beacon stands at (x, y) on the water; [time] seconds; [col] linear colour */
    /** [column] false: only the ring on the water (no tall ray), [radius] of the ring */
    fun draw(vp: FloatArray, camX: Float, camY: Float, camZ: Float, x: Float, y: Float, time: Float, col: FloatArray, strength: Float = 1f,
             column: Boolean = true, radius: Float = RADIUS) {
        if (broken) return
        val d = hypot(x - camX, y - camY)
        if (d > 6000f) return
        try {
            if (prog == null) {
                prog = Program(VS, FS, "beacon")
                this.column = Mesh(cylinder(28), 5, lay); foot = Mesh(disc(48), 5, lay); wave = Mesh(disc(64), 5, lay); edge = Mesh(torus(96, 8, 0.018f), 5, lay)
            }
        } catch (e: Throwable) { android.util.Log.e("Venice", "beacon", e); broken = true; return }
        val p = prog ?: return
        glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE); glDepthMask(false); glDisable(GL_CULL_FACE)
        p.use(); p.mat4("uVP", vp); p.vec3("uCam", camX, camY, camZ); p.f("uTime", time); p.vec3("uCol", col[0], col[1], col[2]); p.f("uA", strength)
        val z = 0.12f
        // the ray: a little wider with distance so it never thins out to nothing on screen
        val w = 0.55f + d * 0.0035f
        if (column) { p.f("uKind", 0f); p.vec3("uAt", x, y, z); p.vec3("uScale", w, w, HEIGHT); this.column?.draw() }
        p.f("uKind", 1f); p.vec3("uAt", x, y, z); p.vec3("uScale", 3.2f, 3.2f, 1f); foot?.draw()
        // the ring spreading from the ray to the edge of the area, then again (two at once, half a cycle apart)
        for (k in 0..1) {
            val ph = ((time * 0.33f + k * 0.5f) % 1f)
            val r = 1.2f + (radius - 1.2f) * ph
            p.f("uKind", 2f); p.f("uA", strength * (1f - ph) * (1f - ph) * 1.4f)
            p.vec3("uAt", x, y, z + 0.02f); p.vec3("uScale", r, r, 1f); wave?.draw()
        }
        p.f("uA", strength)
        // the edge: a thick ring, its tube a little over a metre across
        p.f("uKind", 3f); p.vec3("uAt", x, y, z + 0.35f); p.vec3("uScale", radius, radius, radius); edge?.draw()
        glDepthMask(true); glDisable(GL_BLEND); glEnable(GL_CULL_FACE); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
    }
}
