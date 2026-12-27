// Rain: a few thousand streaks in a 36 x 36 x 22 m box that wraps around the camera (no CPU work per frame: the
// vertex shader moves and wraps them), slanted by the real wind, longer and denser the heavier the rain.
package com.blazebaal.venice.render

import android.opengl.GLES30.*
import kotlin.math.*

class Rain {
    private val count = 3000
    private val mesh: Mesh
    private val prog = Program(VS, FS, "rain")

    init {
        val r = java.util.Random(11)
        val d = FloatArray(count * 6 * 5)
        val corners = floatArrayOf(-1f, 0f, 1f, 0f, 1f, 1f, -1f, 0f, 1f, 1f, -1f, 1f)
        var o = 0
        for (i in 0 until count) {
            val sx = r.nextFloat(); val sy = r.nextFloat(); val sz = r.nextFloat()
            for (k in 0 until 6) { d[o++] = sx; d[o++] = sy; d[o++] = sz; d[o++] = corners[k * 2]; d[o++] = corners[k * 2 + 1] }
        }
        mesh = Mesh(d, 5, intArrayOf(3, 2))
    }

    /** intensity 0..1, wind in m/s (x, y) ; sh: the two bridges nearest the eye, under which no drop falls (GameRenderer.shelters) */
    fun draw(vp: FloatArray, camX: Float, camY: Float, camZ: Float, time: Float, intensity: Float, windX: Float, windY: Float, fog: FloatArray, sh: FloatArray) {
        if (intensity <= 0.01f) return
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        prog.use()
        prog.mat4("uVP", vp); prog.vec3("uCam", camX, camY, camZ); prog.f("uTime", time)
        prog.vec2("uWind", windX, windY); prog.f("uFall", 8.5f + 2f * intensity); prog.f("uLen", 0.35f + 0.5f * intensity)
        prog.f("uDensity", (0.25f + 0.75f * intensity).coerceIn(0f, 1f)); prog.vec3("uTint", fog)
        prog.vec4("uShA", sh[0], sh[1], sh[2], sh[3]); prog.vec4("uShB", sh[4], sh[5], sh[6], sh[7]); prog.vec4("uShC", sh[8], sh[9], sh[10], sh[11]); prog.vec4("uShD", sh[12], sh[13], sh[14], sh[15])
        mesh.draw()
        glDepthMask(true); glDisable(GL_BLEND)
    }

    companion object {
        const val VS = """#version 300 es
layout(location = 0) in vec3 aSeed; layout(location = 1) in vec2 aCorner;
uniform mat4 uVP; uniform vec3 uCam; uniform float uTime; uniform vec2 uWind; uniform float uFall; uniform float uLen; uniform float uDensity;
uniform vec4 uShA; uniform vec4 uShB; uniform vec4 uShC; uniform vec4 uShD;
out float vA;
// under a bridge, from its underside down to the water: the same box as Shaders.shed, with a hard edge
bool under(vec4 A, vec4 B, vec3 p) {
    if (B.x <= 0.0) return false;
    vec2 d = p.xy - A.xy; vec2 l = abs(vec2(d.x * A.z + d.y * A.w, d.y * A.z - d.x * A.w)); float t = l.x / B.x;
    return t < 1.0 && l.y < B.y - 0.1 && p.z < B.z - B.w * t * t + 0.1;
}
void main() {
    vec3 box = vec3(36.0, 36.0, 22.0);
    vec3 vel = vec3(uWind, -uFall);
    vec3 base = uCam - box * 0.5;
    vec3 p = mod(aSeed * box + vel * uTime - base, box) + base;
    float keep = step(fract(aSeed.x * 91.7 + aSeed.y * 37.3 + aSeed.z * 13.1), uDensity);
    if (under(uShA, uShB, p) || under(uShC, uShD, p)) keep = 0.0;
    vec3 dir = normalize(vel);
    vec3 tail = p - dir * uLen;
    vec3 pos = mix(p, tail, aCorner.y);
    vec3 side = normalize(cross(dir, p - uCam + vec3(0.0001)));
    pos += side * aCorner.x * 0.008 * (1.0 + length(p - uCam) * 0.03);
    float d = length(p - uCam);
    vA = keep * step(0.0, p.z) * (1.0 - smoothstep(10.0, 18.0, d)) * smoothstep(0.6, 2.0, d) * mix(0.35, 0.05, aCorner.y);
    gl_Position = keep > 0.5 ? uVP * vec4(pos, 1.0) : vec4(2.0, 2.0, 2.0, 1.0);
}"""
        const val FS = """#version 300 es
precision mediump float;
in float vA; uniform vec3 uTint; out vec4 o;
void main() { o = vec4(mix(vec3(0.82, 0.85, 0.9), uTint, 0.3), vA); }"""
    }
}
