// The crowd on the quays (render/Town): hundreds of people in a few draws. One table holds every movement (tools/town/moves.py); each person says which frame of it they are in,
// the vertex shader bends the body to it. Nothing about them is worked out on the CPU but where they stand and which frame.
package com.blazebaal.venice.render

object TownShaders {
    /** FAR: the small figure (one bone, the nearest frame); PROP: a thing carried, fixed to a bone */
    const val VS = """#version 300 es
precision highp float; precision highp int; precision highp sampler2D;
#ifdef PROP
layout(location=0) in vec3 aPos; layout(location=1) in vec3 aNrm; layout(location=2) in vec4 aCol;
#else
layout(location=0) in vec4 aPos; layout(location=1) in vec3 aNrm; layout(location=2) in float aShade; layout(location=3) in vec2 aUv; layout(location=4) in vec4 aBone;
#endif
layout(location=5) in vec4 iAt;      // where: x y z, which way they face
layout(location=6) in vec4 iRow;     // the two frames of the movement, the two of the one it blends into
layout(location=7) in vec4 iMix;     // how far between the first two, between the others, how much of the second movement; which body
layout(location=8) in vec4 iUp; layout(location=9) in vec4 iLow;      // the clothes' colours; their size; their hair
uniform mat4 uVP; uniform mat4 uMirror; uniform sampler2D uBones; uniform int uJoint; uniform vec4 uHang[2]; uniform vec3 uHair[5]; uniform vec3 uSkin[16]; uniform vec3 uMane[16];
out highp vec3 vW; out mediump vec3 vN; out mediump vec2 vUv; out mediump vec3 vTint; flat out mediump vec2 vK;
void bone(int row, int j, out vec4 q, out vec3 t) { ivec2 c = ivec2((row / 2048) * 44 + j * 2, row % 2048); q = texelFetch(uBones, c, 0); t = texelFetch(uBones, c + ivec2(1, 0), 0).xyz; }
vec3 turn(vec4 q, vec3 v) { vec3 t = 2.0 * cross(q.yzw, v); return v + q.x * t + cross(q.yzw, t); }
void move(float r0, float r1, float f, int j, vec3 p, vec3 n, out vec3 P, out vec3 N) {
    vec4 q; vec3 t; bone(int(r0 + 0.5), j, q, t);
#ifndef FAR
    if (f > 0.02) { vec4 q1; vec3 t1; bone(int(r1 + 0.5), j, q1, t1); if (dot(q, q1) < 0.0) q1 = -q1; q = normalize(mix(q, q1, f)); t = mix(t, t1, f); }
#endif
    P = turn(q, p) + t; N = turn(q, n);
}
void posed(int j, vec3 p, vec3 n, out vec3 P, out vec3 N) {
    move(iRow.x, iRow.y, iMix.x, j, p, n, P, N);
    if (iMix.z > 0.01) { vec3 P1, N1; move(iRow.z, iRow.w, iMix.y, j, p, n, P1, N1); P = mix(P, P1, iMix.z); N = mix(N, N1, iMix.z); }
}
// the hair's colour: their own, or one of four; on the picture it is grey, 0.23 on average
vec3 hair(int h, int b) { return h == 0 ? uMane[b] : uHair[h]; }
void main() {
    vec3 P, N; float body = floor(iMix.w * 255.0 + 0.5);
#ifdef PROP
    vec4 hang = uHang[body < 7.5 ? 0 : 1]; if (uJoint < 0) { P = aPos / 8192.0; N = aNrm; } else if (hang.w > 0.5) { posed(uJoint, hang.xyz, aNrm, P, N); P += aPos / 8192.0; N = aNrm; } else posed(uJoint, aPos / 8192.0, aNrm, P, N); vUv = vec2(0.0); vK = vec2(-1.0, body); vTint = aCol.a > 0.5 ? aCol.rgb * aCol.rgb : iLow.rgb * iLow.rgb * (aCol.r * 2.0);
#else
    vec3 p = aPos.xyz / 8192.0;
#ifdef FAR
    posed(int((aBone.z > 127.5 ? aBone.x : aBone.y) + 0.5), p, aNrm, P, N);
#else
    posed(int(aBone.x + 0.5), p, aNrm, P, N); float w = aBone.z / 255.0;
    if (w < 0.985) { vec3 P1, N1; posed(int(aBone.y + 0.5), p, aNrm, P1, N1); P = mix(P1, P, w); N = mix(N1, N, w); }
#endif
    // what it is made of: 0 skin, 1 what they wear above, 2 below, 3 shoes, 4 hair, 5 the coat
    float k = aPos.w; vUv = aUv; vec3 c = k < 0.5 ? (aShade < 0.01 ? uSkin[int(body)] : vec3(1.0)) : k < 1.5 || k > 4.5 ? iUp.rgb * iUp.rgb : k < 2.5 ? iLow.rgb * iLow.rgb : k < 3.5 ? (aShade < 0.01 ? vec3(0.018, 0.015, 0.013) : vec3(0.22, 0.17, 0.14)) : hair(int(iLow.a * 255.0 + 0.5), int(body)) * (aShade < 0.01 ? 1.0 : 4.35);
    vTint = c; vK = vec2(aShade < 0.01 ? -1.0 : k < 0.5 || k > 2.5 && k < 4.5 ? 0.0 : 1.0 / (aShade * aShade), body);
#endif
    // a little less broad than the bodies they are made from (the head stays as it is; along their way nothing changes, so no foot slides)
#ifdef PROP
    P.x *= body > 7.5 ? 0.89 : 0.95;
#else
    if (k > 0.5 && k < 3.5 || k > 4.5 || p.z < 1.42) P.x *= body > 7.5 ? 0.89 : 0.95;
#endif
    float s = iUp.a * 2.0; P *= s; float cs = cos(iAt.w), sn = sin(iAt.w);
    // the body faces -y; a heading of 0 looks along +x
    P = vec3(-P.y * cs - P.x * sn, -P.y * sn + P.x * cs, P.z); N = vec3(-N.y * cs - N.x * sn, -N.y * sn + N.x * cs, N.z);
    vec4 q = vec4(P + iAt.xyz, 1.0); vW = q.xyz; vN = N; gl_Position = uVP * uMirror * q;
}
"""
    private const val FS = """
in highp vec3 vW; in mediump vec3 vN; in mediump vec2 vUv; in mediump vec3 vTint; flat in mediump vec2 vK;
uniform mediump sampler2D uSheet; uniform float uShop;
out vec4 o;
void main() {
    if (vW.z < uClipZ) discard;
    vec3 alb = vTint; vec3 n = normalize(vN);
    if (vK.x > -0.5) {
        vec3 c = texture(uSheet, (clamp(vUv, 0.003, 0.997) + vec2(mod(vK.y, 4.0), floor(vK.y * 0.25))) * 0.25).rgb;
        c *= c; alb = vK.x > 0.0 ? vTint * clamp(dot(c, vec3(0.3, 0.59, 0.11)) * vK.x, 0.25, 2.2) : c * vTint;
    }
    if (!gl_FrontFacing) n = -n;
    LIT
}
"""
    fun fs(low: Boolean) = "#version 300 es\nprecision ${if (low) "mediump" else "highp"} float;\n" + (if (low) Shaders.COMMON_LOW else Shaders.COMMON) + FS.replace("LIT", if (low)
        "o = vec4(fogLow(lightLow(alb, n, 0.92) + lampGlow(alb, vW, 0.16) * 1.3 + alb * boatRad(vW, n) * uEmisK + alb * vec3(1.0, 0.72, 0.42) * uShop, vW), 1.0);" else
        "o = vec4(fog(light(alb, n, vW, 0.86, 0.92, 0.02) + lampGlow(alb, vW, 0.16) * 1.3 + alb * boatRad(vW, n) + alb * vec3(1.0, 0.72, 0.42) * uShop, vW), 1.0);")
    fun vs(vararg d: String) = VS.replaceFirst("#version 300 es\n", "#version 300 es\n" + d.joinToString("") { "#define $it\n" })
    /** the hair one can have but one's own (0): dark brown, chestnut, fair, grey; linear */
    val HAIR = floatArrayOf(0f, 0f, 0f, 0.028f, 0.017f, 0.011f, 0.11f, 0.048f, 0.022f, 0.36f, 0.24f, 0.11f, 0.33f, 0.32f, 0.31f)

    /** the shops and what stands on the quays (render/TownKit): a model put down many times, or a square of 64 m of them gathered (aFlag from 128: then what is each thing's own is
     *  in its corners already). What is out only in the dry, when it is open or after closing folds away to nothing here; cloth moves in the wind */
    const val THING_VS = """#version 300 es
precision highp float; precision highp int;
layout(location=0) in vec3 aPos; layout(location=1) in vec2 aHow; layout(location=2) in vec3 aNrm; layout(location=3) in float aFlag; layout(location=4) in vec2 aUv; layout(location=5) in vec4 aCol;
layout(location=6) in vec4 iAt; layout(location=7) in vec4 iRect; layout(location=8) in vec4 iTint; layout(location=9) in vec4 iTint2; layout(location=10) in vec4 iMore;
uniform mat4 uVP; uniform mat4 uMirror; uniform float uScale; uniform vec4 uOpen; uniform float uRainy; uniform vec3 uWind; uniform float uClock;
out highp vec3 vW; out mediump vec3 vN; out highp vec2 vUv; out mediump vec3 vC; flat out highp vec4 vKind;
void main() {
    float k = floor(aHow.y + 0.5); float show = floor(k / 8.0); k -= show * 8.0; bool far = aFlag > 127.0; float cat = far ? aFlag - 128.0 : floor(iTint.a * 255.0 + 0.5);
    float open = cat < 0.5 ? uOpen.x : cat < 1.5 ? uOpen.y : cat < 2.5 ? uOpen.z : 1.0; float layer = floor(aCol.a * 255.0 + 0.5); vec2 uv = aUv / 2048.0; vec3 col = aCol.rgb; float room = floor((far ? aCol.r : iMore.x) * 255.0 + 0.5);
    if (!far) { if (aFlag > 0.5 && aFlag < 1.5) col *= iTint.rgb; else if (aFlag > 2.5) col *= iTint2.rgb; else if (aFlag > 1.5) { uv = mix(iRect.xy, iRect.zw, uv); layer = floor(iTint2.a * 255.0 + 0.5); } }
    vec3 p = aPos * uScale; p.x *= iMore.y * 255.0 / 128.0; float c = cos(iAt.w), s = sin(iAt.w); p = vec3(p.x * c - p.y * s, p.x * s + p.y * c, p.z) + iAt.xyz; vN = vec3(aNrm.x * c - aNrm.y * s, aNrm.x * s + aNrm.y * c, aNrm.z);
    vUv = uv; vC = col; vKind = vec4(k, open, layer, room);
    if (k > 2.5 && k < 3.5 && aHow.x > 0.5) { float a = aHow.x / 255.0; float t = uClock * 1.9 + dot(p.xy, vec2(1.3, 0.9)); vec2 d = uWind.xy * (0.55 + 0.45 * sin(t * 0.7)) + vec2(-uWind.y, uWind.x) * 0.35 * sin(t * 1.9 + p.x * 3.0); vec3 o = vec3(d * a, 0.0) * uWind.z; p += o; p.z += dot(o.xy, o.xy) * 0.5; }
    bool gone = show > 0.5 && (show < 1.5 ? uRainy > 0.5 || open < 0.5 : show < 2.5 ? open < 0.5 : open > 0.5);
    vW = p; gl_Position = gone ? vec4(2.0, 2.0, 2.0, 1.0) : uVP * uMirror * vec4(p, 1.0);
}
"""
    private const val THING_FS = """
in highp vec3 vW; in mediump vec3 vN; in highp vec2 vUv; in mediump vec3 vC; flat in highp vec4 vKind;
uniform mediump sampler2DArray uPic; uniform mediump sampler2DArray uGoods; uniform float uDark;
out vec4 o;
void main() {
    if (vW.z < uClipZ) discard;
    vec3 n = normalize(vN); vec3 own = vec3(0.0); float k = vKind.x; highp vec3 e = normalize(vW - uCam); vec3 alb = vC * vC; float rough = 0.85, f0 = 0.03, ao = 0.92;
    if (k > 4.5 && k < 5.5) {
        // behind the pane: a room's picture, its plane 2.6 m in, and before it the window's goods, 0.35 m in. Both seen from where this look meets them
        highp float into = max(-dot(e, n), 0.10); highp vec2 d = vec2(dot(e, vec3(-n.y, n.x, 0.0)), e.z) / into; highp vec2 a = vUv + d * 2.75; highp vec2 b = vUv + d * 0.50;
        highp vec2 q = vec2(a.x / 8.0 + 0.5, 0.5 - (a.y - 1.25) / 4.0); float edge = max(max(-q.x, q.x - 1.0) * 8.0, max(-q.y, q.y - 1.0) * 4.0); q = clamp(q, vec2(0.002), vec2(0.998)); float half_ = step(0.5, q.x); highp vec2 g = vec2(b.x / 5.6 + 0.5, 0.5 - (b.y - 1.35) / 2.8);
        highp vec2 dx = dFdx(vUv), dy = dFdy(vUv); vec3 pic = textureGrad(uPic, vec3(clamp(q.x * 2.0 - half_, 0.002, 0.998), q.y, 37.0 + vKind.w * 2.0 + half_), dx * vec2(0.25, 0.25) * 1.4, dy * vec2(0.25, 0.25) * 1.4).rgb; pic *= edge > 0.0 ? 0.6 * exp(-edge * 0.8) : 1.0;
        vec4 f = textureGrad(uGoods, vec3(clamp(g, vec2(0.001), vec2(0.999)), vKind.w), dx * vec2(0.18, 0.36) * 1.2, dy * vec2(0.18, 0.36) * 1.2); if (g.x < 0.0 || g.x > 1.0 || g.y < 0.0 || g.y > 1.0) f.a = 0.0; pic = mix(pic, f.rgb, f.a); pic *= pic;
        // open: its own lamps; shut: dark. On the glass the sky, and the dark houses across the water below it
        float fr = 0.15 + 0.78 * pow(max(1.0 - into, 0.0), 5.0); highp vec3 r = reflect(e, n); float sky = smoothstep(0.16, 0.24, r.z + 0.035 * sin(vW.x * 0.9 + r.x * 21.0) + 0.02 * sin(vW.y * 2.1 + r.y * 37.0)); float far_ = step(0.42, fract(vW.x * 0.31 + vW.y * 0.27 + r.x * 3.1 + r.y * 2.7)) * step(fract(r.z * 9.0 + vW.z * 0.25), 0.62); vec3 env = mix(uFogCol * mix(vec3(0.50, 0.39, 0.29), vec3(0.16, 0.17, 0.18), far_), mix(uFogCol, uSkyZenith, 0.35), sky);      // the houses across the water, their windows, the sky over them
        alb = pic * 0.12; own = pic * (vKind.y > 0.5 ? mix(0.62, 0.90, uDark) : 0.05 * (1.0 - uDark)) * LAMPK * vec3(1.0, 0.93, 0.82) * (1.0 - fr) + env * fr * 0.9; rough = 1.0; f0 = 0.0;
    } else {
        vec3 t = texture(uPic, vec3(vUv, vKind.z)).rgb; alb *= t * t;
        if (k > 0.5 && k < 1.5) { rough = 0.46; f0 = 0.04; if (vKind.z > 27.5 && vKind.z < 34.5) own = alb * vec3(1.0, 0.80, 0.55) * (uDark * vKind.y * 0.45 * LAMPK); }
        else if (k > 1.5 && k < 2.5) { rough = 0.34; f0 = 0.42; }
        else if (k > 2.5 && k < 3.5) { if (!gl_FrontFacing) n = -n; own = alb * uSunCol * max(-dot(n, uSunDir), 0.0) * 0.30; ao = 0.95; }
        else if (k > 3.5 && k < 4.5) { own = alb * (vKind.y * (0.30 + 1.6 * uDark)) * LAMPK; }
        else if (k > 5.5) { rough = 0.12; f0 = 0.05; }
    }
    LIT
}
"""
    fun thingFs(low: Boolean) = "#version 300 es\nprecision ${if (low) "mediump" else "highp"} float; precision mediump sampler2DArray;\n" + (if (low) Shaders.COMMON_LOW else Shaders.COMMON) + THING_FS.replace("LAMPK", if (low) "uEmisK" else "1.0").replace("LIT", if (low)
        "o = vec4(fogLow(lightLow(alb, n, ao) + own + lampGlow(alb, vW, 0.16) + alb * boatRad(vW, n) * uEmisK, vW), 1.0);" else
        "o = vec4(fog(light(alb, n, vW, rough, ao, f0) + own + lampGlow(alb, vW, 0.16) + alb * boatRad(vW, n), vW), 1.0);")

    /** a pigeon: walking with its head going, pecking, or in the air */
    /** the soft dark under whatever stands on the ground: a quad a thing, multiplied on the paving */
    const val DARK_VS = """#version 300 es
layout(location=0) in vec3 aPos; layout(location=1) in vec3 aAt;
uniform mat4 uVP; uniform mat4 uMirror; uniform highp vec3 uCam; uniform float uSpread;      // the parasols: 1 open
out mediump vec3 vAt;
void main() { vAt = vec3(aAt.xy, (aAt.z < 0.0 ? -aAt.z * uSpread : aAt.z) * clamp((62.0 - distance(aPos, uCam)) / 20.0, 0.0, 1.0)); gl_Position = uVP * uMirror * vec4(aPos, 1.0); }
"""
    const val DARK_FS = """#version 300 es
precision mediump float;
in mediump vec3 vAt; out vec4 o;
void main() { float k = clamp((1.0 - length(vAt.xy)) * 1.75, 0.0, 1.0); o = vec4(0.0, 0.0, 0.0, min(vAt.z * 1.35, 0.85) * k * k * (3.0 - 2.0 * k)); }
"""
    const val BIRD_VS = """#version 300 es
precision highp float;
layout(location=0) in vec4 aPos; layout(location=1) in vec4 iAt; layout(location=2) in vec4 iHow;
uniform mat4 uVP; uniform float uClock; out highp vec3 vW; out float vPart; out float vSpan;
void main() {
    vec3 p = aPos.xyz; float part = aPos.w; float span = abs(p.y); float sg = p.y < 0.0 ? -1.0 : 1.0; float open = iHow.y;
    if (part > 0.5 && part < 1.5) { float a = sin(iHow.x) * 0.95 * open; vec3 w = vec3(p.x, sg * (0.03 + (span - 0.03) * cos(a)), p.z + (span - 0.03) * sin(a)); vec3 f = vec3(p.x - (span - 0.03) * 0.55 + 0.01, sg * (0.045 + (span - 0.03) * 0.03), p.z - 0.012); p = mix(f, w, open); }
    if (part > 1.5 && part < 3.5) { float bob = open < 0.5 ? 0.018 * sin(uClock * 15.0 + iHow.x * 3.0) * (1.0 - iHow.w) : 0.0; p.x += bob; float a = iHow.w * 1.25; vec2 q = p.xz - vec2(0.06, 0.03); p.xz = vec2(0.06, 0.03) + vec2(q.x * cos(a) + q.y * sin(a), -q.x * sin(a) + q.y * cos(a)); }
    float cb = cos(iHow.z), sb = sin(iHow.z); p = vec3(p.x, p.y * cb - p.z * sb, p.y * sb + p.z * cb); if (part > 3.5 && open > 0.5) p.z = 0.0; p.z += 0.115;
    float c = cos(iAt.w), s = sin(iAt.w); vW = iAt.xyz + vec3(p.x * c - p.y * s, p.x * s + p.y * c, p.z); vPart = part; vSpan = span; gl_Position = uVP * vec4(vW, 1.0);
}
"""
    private const val BIRD_FS = """
in highp vec3 vW; in float vPart; in float vSpan; out vec4 o;
void main() {
    vec3 n = normalize(cross(dFdx(vW), dFdy(vW))); if (dot(n, uCam - vW) < 0.0) n = -n;
    vec3 alb = vPart < 0.5 ? vec3(0.17, 0.19, 0.22) : vPart < 1.5 ? (vSpan > 0.22 ? vec3(0.05, 0.05, 0.06) : vec3(0.27, 0.29, 0.32)) : vPart < 2.5 ? vec3(0.07, 0.10, 0.10) : vPart < 3.5 ? vec3(0.25, 0.22, 0.20) : vec3(0.36, 0.10, 0.08);
    LIT
}
"""
    fun birdFs(low: Boolean) = "#version 300 es\nprecision highp float;\n" + (if (low) Shaders.COMMON_LOW else Shaders.COMMON) + BIRD_FS.replace("LIT", if (low) "o = vec4(fogLow(lightLow(alb, n, 1.0), vW), 1.0);" else "o = vec4(fog(alb * (uSkyAmb * 1.1 + uSunCol * max(dot(n, uSunDir), 0.0)), vW), 1.0);")
    /** its triangles: x forward, z up; the fourth number: 0 body and tail, 1 wings, 2 head and neck, 3 bill, 4 legs */
    fun pigeon(): FloatArray { val v = ArrayList<Float>(); fun t(a: FloatArray, b: FloatArray, c: FloatArray, k: Float) { for (p in arrayOf(a, b, c)) { v.add(p[0]); v.add(p[1]); v.add(p[2]); v.add(k) } }; fun p(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)
        fun spindle(x0: Float, z0: Float, x1: Float, z1: Float, xm: Float, zm: Float, r: Float, k: Float, h: Float = 1f) { val n = 6; val a = p(x0, 0f, z0); val b = p(x1, 0f, z1); val g = Array(n) { val q = it * 6.2832f / n; p(xm, r * kotlin.math.cos(q), zm + r * h * kotlin.math.sin(q)) }; for (i in 0 until n) { t(a, g[(i + 1) % n], g[i], k); t(b, g[i], g[(i + 1) % n], k) } }
        spindle(0.10f, 0.02f, -0.13f, 0.005f, 0.0f, 0.0f, 0.052f, 0f); t(p(-0.10f, 0.02f, 0.01f), p(-0.205f, 0.032f, -0.005f), p(-0.205f, -0.032f, -0.005f), 0f); t(p(-0.10f, 0.02f, 0.01f), p(-0.205f, -0.032f, -0.005f), p(-0.10f, -0.02f, 0.01f), 0f)
        spindle(0.055f, 0.0f, 0.105f, 0.10f, 0.082f, 0.05f, 0.024f, 2f); spindle(0.085f, 0.09f, 0.135f, 0.092f, 0.108f, 0.095f, 0.020f, 2f); t(p(0.128f, 0.007f, 0.094f), p(0.158f, 0f, 0.086f), p(0.128f, -0.007f, 0.090f), 3f)
        for (s in floatArrayOf(1f, -1f)) { t(p(0.05f, 0.03f * s, 0.03f), p(0.055f, 0.17f * s, 0.03f), p(-0.055f, 0.03f * s, 0.025f), 1f); t(p(-0.055f, 0.03f * s, 0.025f), p(0.055f, 0.17f * s, 0.03f), p(-0.045f, 0.18f * s, 0.025f), 1f); t(p(0.055f, 0.17f * s, 0.03f), p(-0.03f, 0.31f * s, 0.025f), p(-0.045f, 0.18f * s, 0.025f), 1f); t(p(0.0f, 0.018f * s, -0.045f), p(0.006f, 0.022f * s, -0.045f), p(0.006f, 0.022f * s, -0.115f), 4f); t(p(0.006f, 0.022f * s, -0.113f), p(0.034f, 0.010f * s, -0.114f), p(0.034f, 0.034f * s, -0.114f), 4f) }
        return v.toFloatArray() }
}
