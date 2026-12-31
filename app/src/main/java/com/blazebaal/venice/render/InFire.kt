// The fire that comes through the boat before your own eyes, a moment before she is seen from outside: a front of burning gas out of the stern, folding over itself, white where it is thickest,
// soot where it has burnt out, sparks ahead of it. One pass over the finished picture. Its size: GameState.fire, 0..1.
package com.blazebaal.venice.render

import android.opengl.GLES30.*

class InFire {
    private var p: Program? = null; private var bad = false
    fun lost() { p = null; bad = false }
    /** ready beforehand: it is wanted at once when it is wanted */ fun ready() { if (p == null && !bad) try { p = Program(VS, FS, "in the fire") } catch (e: Throwable) { android.util.Log.e("Venice", "in the fire", e); bad = true } }
    fun draw(k: Float, t: Float, aspect: Float, /** it thins out: 1 all there .. 0 */ left: Float = 1f): Boolean { ready(); val q = p ?: return false
        glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA); glDisable(GL_DEPTH_TEST); glDepthMask(false); glDisable(GL_CULL_FACE); q.use(); q.f("uK", k); q.f("uT", t); q.f("uA", aspect); q.f("uL", left); glBindVertexArray(0); glDrawArrays(GL_TRIANGLES, 0, 3); glDepthMask(true); glEnable(GL_DEPTH_TEST); glDisable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); return true }
    companion object {
        const val VS = """#version 300 es
out highp vec2 vP; void main() { vec2 q = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2)); vP = q; gl_Position = vec4(q * 2.0 - 1.0, 0.0, 1.0); }
"""
        const val FS = """#version 300 es
precision highp float; in highp vec2 vP; out vec4 o; uniform float uK; uniform float uT; uniform float uA; uniform float uL;
float h2(vec2 p) { vec3 q = fract(vec3(p.xyx) * 0.1031); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }
float n2(vec2 p) { vec2 i = floor(p); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f); return mix(mix(h2(i), h2(i + vec2(1, 0)), f.x), mix(h2(i + vec2(0, 1)), h2(i + vec2(1, 1)), f.x), f.y); }
// round lumps, not mist: the folds of a cloud of fire
float bil(vec2 p) { float s = 0.0; float a = 0.55; for (int i = 0; i < 4; i++) { s += a * (1.0 - abs(n2(p) * 2.0 - 1.0)); p = mat2(1.62, 1.18, -1.18, 1.62) * p + 7.3; a *= 0.5; } return s; }
void main() {
    vec2 c = vec2((vP.x - 0.5) * uA, vP.y - 0.40); float r = length(c * vec2(0.8, 1.0)); vec2 d = c / max(r, 0.001);
    // it swells towards you as it comes, and folds over itself
    float big = 1.0 / (0.34 + 1.05 * uK); vec2 q = c * 2.3 * big + vec2(3.7, 1.9 - uT * 0.55); vec2 w = vec2(n2(q * 1.1 + uT * 1.2), n2(q * 1.1 + 19.0 - uT * 1.1)) - 0.5; w += 0.5 * (vec2(n2(q * 2.7 - uT * 1.9 + 5.0), n2(q * 2.7 + uT * 1.6 + 41.0)) - 0.5); float f = bil(q + w * 1.35); float g = bil(q * 2.6 - w * 2.0 + 31.0);
    float front = uK * 1.75 - 0.30; float edge = front - r + (f - 0.55) * 0.85; float body = smoothstep(-0.02, 0.14, edge); float heat = clamp(min(edge, 0.62) * 0.95 + (g - 0.55) * 0.95 + (f - 0.55) * 1.35 + 0.08 - 0.10 * r, 0.0, 1.5);
    float lump = smoothstep(0.25, 0.80, f) * (0.55 + 0.45 * g);
    // soot, red, orange, yellow, nearly white
    vec3 col = mix(vec3(0.030, 0.014, 0.010), vec3(0.42, 0.055, 0.008), smoothstep(0.0, 0.28, heat)); col = mix(col, vec3(1.0, 0.30, 0.025), smoothstep(0.18, 0.52, heat)); col = mix(col, vec3(1.0, 0.68, 0.16), smoothstep(0.45, 0.88, heat)); col = mix(col, vec3(1.0, 0.95, 0.74), smoothstep(0.85, 1.35, heat));
    col *= 0.50 + 0.72 * lump; float dark = smoothstep(0.52, 0.20, f) * smoothstep(0.30, 0.9, uK); col = mix(col, vec3(0.05, 0.020, 0.012), dark * 0.75);
    // the glow on everything it hasn't reached yet
    vec3 glow = vec3(1.0, 0.42, 0.10) * (0.55 * uK) * exp(-max(0.0, -edge) * 3.2) * (1.0 - body);
    float sp = 0.0; for (int i = 0; i < 9; i++) { float k = float(i); float a = h2(vec2(k, 3.0)) * 6.283; float s = fract(uT * (0.9 + 0.7 * h2(vec2(k, 5.0))) + h2(vec2(k, 9.0))); vec2 at = vec2(cos(a), sin(a) * 0.8) * s * 1.35; vec2 e = c - at; float al = dot(e, normalize(at + 0.001)); float ac = length(e - normalize(at + 0.001) * al); sp += smoothstep(0.004 + 0.004 * s, 0.0, ac) * smoothstep(0.05 + 0.07 * s, 0.0, abs(al)); }
    col += vec3(1.0, 0.62, 0.22) * sp * uK; float al = clamp(body * 0.97 + sp * uK, 0.0, 1.0); o = vec4(col * al + glow * (1.0 - al), al) * smoothstep(0.0, 1.0, uL * 1.6 - 0.6 * (1.0 - f)); }
"""
    }
}
