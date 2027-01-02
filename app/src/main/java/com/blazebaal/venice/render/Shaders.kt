// GLSL ES 3.00 shaders: PBR-lite lighting in linear HDR, photo-textured materials (texture arrays),
// planar-reflected water on the shared wave field, wake foam, spray particles, filmic post-processing.
package com.blazebaal.venice.render

import com.blazebaal.venice.core.Waves

object Shaders {
    internal val COMMON = """
uniform vec3 uSunDir; uniform vec3 uSunCol; uniform vec3 uSkyAmb; uniform vec3 uGroundAmb; uniform vec3 uFogCol; uniform vec3 uSkyZenith;
uniform float uFogDens; uniform vec3 uCam; uniform float uTime;
uniform float uFogStart; uniform float uFogEnd;     // render distance: fog is total at uFogEnd, where chunks unload
uniform float uWet;                                  // 0 dry .. 1 soaked
uniform float uWetK;                                 // 1: wet surfaces shine (soak), 0: rain only darkens, as it used to (the switch in Grafica)
uniform float uWinLit;                               // share of windows lit from inside (night, render/DayCycle)
uniform float uShopLit; uniform float uNightSeed;    // ground floors lit (shops, bars), a new choice every night
uniform highp sampler2DShadow uShadow; uniform mat4 uLightVP; uniform float uShadowOn;
uniform highp sampler2DShadow uShadowB; uniform mat4 uLightVPB;      // boat-only shadow, re-rendered every frame
uniform float uClipZ;
uniform float uLamp;                                 // quay lamps: 0 by day
uniform mediump sampler2DArray uAlb;   // rgb albedo (sRGB), a = paintable mask
uniform mediump sampler2DArray uNrm;   // rg normal (GL), b = roughness
uniform mediump sampler2D uNoise;      // baked noise (render/NoiseTex): r fbm, g value noise, b/a the sky's fbms
const float PI = 3.14159265;

float hash11(float p) { p = fract(p * .1031); p *= p + 33.33; p *= p + p; return fract(p); }
float hash21(vec2 p) { vec3 p3 = fract(vec3(p.xyx) * .1031); p3 += dot(p3, p3.yzx + 33.33); return fract((p3.x + p3.y) * p3.z); }
// value noise and 4-octave fbm, read from the baked texture (they were computed here: ~40 and ~170 instructions a call,
// several calls a pixel); 64 noise units per repeat of the texture
mediump float noise(vec2 p) { return texture(uNoise, p * (1.0 / 64.0)).g; }
mediump float fbm(vec2 p) { return texture(uNoise, p * (1.0 / 64.0)).r; }
vec3 lin(vec3 c) { return pow(c, vec3(2.2)); }
// the same curve for colours read from textures, without the two transcendentals per channel pow costs: within 1.8
// steps of 255 of pow(c, 2.2) once back on screen (constants keep lin(): the compiler folds those)
vec3 linT(vec3 c) { return c * c * (0.703 + 0.297 * c); }
// a channel that isn't a sane number (NaN fails every comparison, inf fails the upper bound) becomes 0 - written as
// comparisons on purpose: Mali / Adreno compilers may assume NaN never happens and drop isnan()/isinf() checks
float okf(float v, float hi) { return (v >= 0.0 && v <= hi) ? v : 0.0; }
vec3 ok3(vec3 c, float hi) { return vec3(okf(c.r, hi), okf(c.g, hi), okf(c.b, hi)); }
bool bad3(vec3 c, float hi) { return !(c.r >= 0.0 && c.r <= hi && c.g >= 0.0 && c.g <= hi && c.b >= 0.0 && c.b <= hi); }

uniform mediump sampler2D uClouds; uniform highp vec4 uCloudAt;      // the clouds' shade (render/CanalLight): place of the picture, size, how much sun a thick cloud takes (0: off)
float cloudShade(highp vec3 p) { return uCloudAt.w <= 0.0 ? 1.0 : 1.0 - uCloudAt.w * smoothstep(0.02, 0.75, textureLod(uClouds, p.xy * uCloudAt.z + uCloudAt.xy, 0.0).r); }
uniform mediump sampler2D uShoreT; uniform highp vec4 uShoreAt;     // what is land within 48 m of the eye: corner, 1 / size, on
uniform float uDance;                                                // the sun off the water on the walls: how strong (0: night, rain, overcast, off)
float sunShadow(vec3 wpos, vec3 n) {
    float cl = cloudShade(wpos);
    if (uShadowOn < 0.5) return cl;
    vec4 lp = uLightVP * vec4(wpos + n * 0.12, 1.0);
    vec3 c = lp.xyz / lp.w * 0.5 + 0.5;
    float s = 1.0;
    if (c.x > 0.0 && c.y > 0.0 && c.x < 1.0 && c.y < 1.0 && c.z < 1.0) {
        float d = c.z - 0.0008; vec2 t = vec2(1.0 / 2048.0);
        float k = texture(uShadow, vec3(c.xy + vec2(-0.5, -0.5) * t, d)) + texture(uShadow, vec3(c.xy + vec2(0.5, 0.5) * t, d));
        vec2 e = smoothstep(vec2(0.0), vec2(0.08), c.xy) * smoothstep(vec2(1.0), vec2(0.92), c.xy);
        s = mix(1.0, k * 0.5, e.x * e.y);
    }
    vec4 lb = uLightVPB * vec4(wpos + n * 0.03, 1.0);
    vec3 cb = lb.xyz / lb.w * 0.5 + 0.5;
    if (cb.x > 0.0 && cb.y > 0.0 && cb.x < 1.0 && cb.y < 1.0 && cb.z < 1.0) {
        // out towards the edge of its small map, and with the sun nearly on the horizon, it fades: a low sun used to lay a black slab as long as the map on the water beside the boat
        vec2 e = smoothstep(vec2(0.0), vec2(0.14), cb.xy) * smoothstep(vec2(1.0), vec2(0.86), cb.xy);
        s = min(s, mix(1.0, texture(uShadowB, vec3(cb.xy, cb.z - 0.001)), e.x * e.y * smoothstep(0.08, 0.34, uSunDir.z)));
    }
    return s * cl;
}
// how much of the ground at a place is land: 1 where the picture ends
float landAt(highp vec2 p) { highp vec2 t = (p - uShoreAt.xy) * uShoreAt.z; return min(t.x, t.y) < 0.01 || max(t.x, t.y) > 0.99 ? 1.0 : textureLod(uShoreT, t, 0.0).r; }
// is the water at a place in the sun: the city's shadow alone and one look at it (what it lights up is a blur; the whole of sunShadow a second
// time was a tenth of the wall shader, which already keeps more than a Mali has registers for)
float waterSun(highp vec2 p) {
    float cl = cloudShade(vec3(p, 0.1)); if (uShadowOn < 0.5) return cl;
    highp vec4 lp = uLightVP * vec4(p, 0.22, 1.0); highp vec3 c = lp.xyz / lp.w * 0.5 + 0.5;
    vec2 e = smoothstep(vec2(0.0), vec2(0.08), vec2(c.xy)) * smoothstep(vec2(1.0), vec2(0.92), vec2(c.xy));
    return c.z >= 1.0 ? cl : cl * mix(1.0, texture(uShadow, vec3(c.xy, c.z - 0.0008)), e.x * e.y);
}
// gibigiana: the net of light the canal throws up on what stands over it, within 6 m of the water, where the water below is in the
// sun. Two layers of the noise cross each other; where they are equal runs a bright thread
vec3 dance(vec3 alb, vec3 n, highp vec3 w) {
    if (uDance <= 0.0 || w.z > 6.0 || n.z > 0.55 || uShoreAt.w <= 0.0) return vec3(0.0);
    float far = 1.0 - smoothstep(26.0, 44.0, float(distance(w, uCam))); if (far <= 0.0) return vec3(0.0);
    float under = smoothstep(-0.25, -0.75, n.z);
    highp vec2 foot = w.xy + n.xy * (0.9 + 0.35 * max(w.z, 0.0)); float wet = 1.0 - landAt(foot); if (wet < 0.05) return vec3(0.0);
    vec2 side = normalize(vec2(-n.y, n.x) + 1e-4); highp vec2 q = mix(vec2(dot(w.xy, side), w.z * 0.55), w.xy, step(0.5, under));
    vec2 warp = vec2(sin(float(q.y) * 1.7 + uTime * 0.9) + sin(float(q.x) * 0.8 - uTime * 0.5), sin(float(q.x) * 1.9 - uTime * 0.7) + sin(float(q.y) * 0.7 + uTime * 0.6)) * 0.16;
    float a = noise(q * 1.9 + warp * 1.3 + vec2(uTime * 0.33, uTime * 0.12)), b = noise(q * 2.3 - warp * 1.1 + vec2(17.0 - uTime * 0.26, 5.0 + uTime * 0.19));
    float t = 1.0 - smoothstep(0.0, 0.16, abs(a - b)); t *= t;
    float lit = waterSun(foot - uSunDir.xy * 0.3);
    return alb * uSunCol * (uDance * far * wet * lit * (0.02 + t) * mix(0.25, 0.60, under) * (1.0 - smoothstep(0.5, 6.0, w.z)) * smoothstep(-0.05, 0.25, w.z));
}

// texture size in metres per layer group
float layerScale(float l) {
    if (l < 5.5) return 2.6;  if (l < 10.5) return 2.4;  if (l < 14.5) return 1.5;  if (l < 17.5) return 1.8;
    if (l < 21.5) return 2.2; if (l < 25.5) return 2.6;  if (l < 28.5) return 2.0;  if (l < 30.5) return 3.0;  return 1.5;
}
// sample a layer: linear albedo (paintable part tinted) in rgb, roughness in a; tangent-space normal in nOut
vec4 matSample(vec2 uv, float layer, vec3 tint, out vec3 nOut) {
    vec4 a = texture(uAlb, vec3(uv, layer));
    vec3 nr = texture(uNrm, vec3(uv, layer)).rgb;
    vec3 raw = linT(a.rgb);
    vec3 painted = tint * a.rgb * 2.0;               // stored as neutral detail averaging 0.5
    vec3 c = mix(raw * tint, painted, a.a);
    vec2 nxy = nr.rg * 2.0 - 1.0;
    nOut = vec3(nxy, sqrt(max(1.0 - dot(nxy, nxy), 0.0)));
    return vec4(c, nr.b);
}
vec3 perturb(vec3 n, vec3 t, vec3 b, vec3 tn, float strength) {
    return normalize(t * tn.x * strength + b * tn.y * strength + n * tn.z);
}

float gTown = 0.0;      // 1: a wet floor, that mirrors the houses round it low down and not the open sky
vec3 light(vec3 alb, vec3 n, vec3 wpos, float rough, float ao, float f0) {
    vec3 v = normalize(uCam - wpos);
    vec3 l = uSunDir; vec3 h = normalize(l + v);
    float nl = max(dot(n, l), 0.0), nv = max(dot(n, v), 1e-3), nh = max(dot(n, h), 0.0), vh = max(dot(v, h), 0.0);
    float sh = nl > 0.0 ? sunShadow(wpos, n) : 0.0;
    float a = max(rough * rough, 0.02); float a2 = a * a;
    float d = max(nh * nh * (a2 - 1.0) + 1.0, 1e-3); float D = a2 / (PI * d * d);
    float k = (rough + 1.0) * (rough + 1.0) / 8.0;
    float G = (nl / (nl * (1.0 - k) + k)) * (nv / (nv * (1.0 - k) + k));
    float fx = clamp(1.0 - vh, 0.0, 1.0); float F = f0 + (1.0 - f0) * fx * fx * fx * fx * fx;
    vec3 spec = nl > 0.0 ? uSunCol * min(D * G * F / max(4.0 * nl * nv, 1e-3), 200.0) * nl * sh : vec3(0.0);
    vec3 hemi = mix(uGroundAmb, uSkyAmb, n.z * 0.5 + 0.5);
    vec3 diff = alb * (uSunCol * nl * sh + hemi * ao) * (1.0 - F * 0.5);
    vec3 r = reflect(-v, n);
    // reflected environment: sky above the horizon, the dark canal/paving below it (soffits mirror water, not sky)
    vec3 env = r.z >= 0.0 ? mix(uFogCol, uSkyZenith, clamp(r.z * 1.5, 0.0, 1.0)) : mix(uFogCol * 0.5, uFogCol * 0.18, clamp(-r.z * 3.0, 0.0, 1.0));
    env *= 1.0 - gTown * (0.80 - 0.52 * smoothstep(0.05, 0.60, r.z));
    float ax = clamp(1.0 - nv, 0.0, 1.0); float Fa = f0 + (1.0 - f0) * ax * ax * ax * ax * ax;
    return clamp(diff + spec + env * Fa * clamp(1.0 - rough, 0.0, 1.0) * ao * 0.9, vec3(0.0), vec3(500.0));
}
// rain falls straight enough: under a bridge it stays dry. The two bridges nearest the eye (GameRenderer.shelters):
// A x, y, cos, sin of the span ; B half length, half width, underside in the middle, how much lower it is at the ends (B.x 0: none)
uniform highp vec4 uShA; uniform highp vec4 uShB; uniform highp vec4 uShC; uniform highp vec4 uShD;
mediump float shedOne(highp vec4 A, highp vec4 B, highp vec3 p) {
    if (B.x <= 0.0) return 0.0;
    highp vec2 d = p.xy - A.xy; highp vec2 l = abs(vec2(d.x * A.z + d.y * A.w, d.y * A.z - d.x * A.w)); highp float t = l.x / B.x;
    return float(step(t, 1.0) * smoothstep(B.y + 0.15, B.y - 0.45, l.y) * smoothstep(0.0, 0.25, B.z - B.w * t * t - p.z));
}
mediump float shed(highp vec3 p) { return max(shedOne(uShA, uShB, p), shedOne(uShC, uShD, p)); }
// rain on a surface: dark and glossy where it looks up, a third of that on walls (the more the nearer the ground), nothing
// underneath and under a bridge. n: the surface's own direction ; keep, least: how much of its roughness is left when soaked
void soak(inout vec3 alb, inout float rough, vec3 n, highp vec3 wpos, float keep, float least) {
    float wk = uWet * uWetK; if (wk < 0.004) return;
    float up = smoothstep(0.5, 0.9, n.z), side = step(-0.35, n.z) * (1.0 - up), foot = exp(-max(wpos.z - 1.1, 0.0) * 0.35);
    wk *= 1.0 - shed(wpos);
    alb *= 1.0 - 0.30 * wk * (up + side * (0.45 + 0.40 * foot)) * min(rough + 0.25, 1.0);
    rough = mix(rough, max(least, rough * keep), wk * (up + side * (0.24 + 0.16 * foot)));
    gTown = wk * up;
}
// after dark the public lamps wash the foot of the city: warm light in pools along the quays, fading with height.
// No real lamp positions - a fixed pattern, a few instructions per pixel; nothing on the water itself
vec3 lampGlow(vec3 alb, highp vec3 wpos, float fade) {
    if (uLamp <= 0.0) return vec3(0.0);
    highp vec2 q = wpos.xy * 0.37;
    float pool = 0.5 + 0.5 * sin(q.x + 1.7 * sin(q.y * 0.53)) * sin(q.y + 1.3 * sin(q.x * 0.47));
    float h = exp(-max(wpos.z - 1.6, 0.0) * fade) * smoothstep(-0.1, 0.9, wpos.z);
    return alb * vec3(1.0, 0.62, 0.30) * (uLamp * h * (0.18 + 0.82 * pool * pool));
}

// the boat's own lights (the workshop's spotlights, nav lights and deck strip; the taxi's searchlight): a real cone
// of light from the bow and a small coloured glow round the boat - on walls, posts, boats and the water. Off by day
// (power 0), two dot products a pixel when on
uniform highp vec4 uHeadP; uniform mediump vec4 uHeadD;    // the beam: where (world), power ; which way, cos of its half cone
uniform highp vec4 uHead2P; uniform mediump vec4 uHead2D;  // a second one, from the sky: the police helicopter's searchlight
uniform mediump float uBeamCut;                            // how far a police searchlight cuts through the fog (0 for any other boat)
float beamOn(highp vec4 P, mediump vec4 D, highp vec3 wpos, out highp vec3 L) {
    L = P.xyz - wpos; highp float d2 = max(dot(L, L), 0.01); L *= inversesqrt(d2);
    float cs = dot(-L, D.xyz);
    float t = clamp((cs - D.w) / (1.0 - D.w), 0.0, 1.0);                      // a hot heart, a soft skirt, a breath of light round it
    float cone = t * t * (0.22 + 0.78 * t * t) + 0.018 * smoothstep(0.80, 1.0, cs);
    highp float a = P.w * 40.0 / (d2 + 6.0);
    return cone * float(a / (1.0 + a * 0.30));                                 // near by the eye (and the lens) gives way: no burnt disc
}
// what a searchlight reaches is seen through the fog too
float beamClear(highp vec3 wpos) {
    if (uBeamCut <= 0.0) return 1.0;
    highp vec3 L; float b = 0.0;
    if (uHeadP.w > 0.0) b = beamOn(uHeadP, uHeadD, wpos, L);
    if (uHead2P.w > 0.0) b += beamOn(uHead2P, uHead2D, wpos, L);
    return 1.0 - uBeamCut * clamp(b * 1.6, 0.0, 1.0);
}
uniform highp vec4 uBoatG; uniform mediump vec3 uBoatGC;   // the glow: where, power ; its colour
vec3 boatRad(highp vec3 wpos, vec3 n) {
    vec3 c = vec3(0.0);
    if (uHeadP.w > 0.0) {
        highp vec3 L; float b = beamOn(uHeadP, uHeadD, wpos, L);
        c += vec3(1.0, 0.95, 0.86) * (b * max(dot(n, L), 0.0));
    }
    if (uHead2P.w > 0.0) {
        highp vec3 L; float b = beamOn(uHead2P, uHead2D, wpos, L);
        c += vec3(0.90, 0.96, 1.0) * (b * (0.25 + 0.75 * max(dot(n, L), 0.0)));
    }
    if (uBoatG.w > 0.0) {
        highp vec3 L = uBoatG.xyz - wpos; highp float d2 = max(dot(L, L), 0.01); L *= inversesqrt(d2);
        c += uBoatGC * (uBoatG.w * max(dot(n, L) * 0.75 + 0.25, 0.0) * 5.0 / (d2 + 2.5));
    }
    return c;
}
float fogF(vec3 wpos) {
    float d = length(wpos - uCam);
    float f = 1.0 - exp(-pow(max(d * uFogDens, 1e-6), 1.4));
    f = max(f, (1.0 - exp(-d * 0.00035)) * 0.35);   // light lagoon haze
    // caligo: the low mist that sits on the lagoon - thicker near the water, thinning out over the rooftops
    float low = exp(-max(wpos.z, 0.0) / 16.0);
    f = max(f, (1.0 - exp(-d * uFogDens * 0.9)) * (0.55 + 0.45 * low));
    // render distance: everything is fully inside the fog before the edge where chunks are unloaded
    if (uFogEnd > 1.0) {
        float e = smoothstep(uFogStart, uFogEnd, d);
        f = max(f, e * e * (3.0 - 2.0 * e) * (0.6 + 0.4 * low) + e * 0.4 * (1.0 - low));
    }
    return clamp(f, 0.0, 1.0);
}
vec3 fogBare(vec3 c, vec3 wpos) {
    float f = fogF(wpos);
    // a broken value anywhere upstream (NaN / inf in the lighting, e.g. a mediump underflow on Mali) must not
    // reach the frame: per channel it shows as a coloured speck. The fog colour takes its place
    if (bad3(c, 4000.0) || !(f >= 0.0 && f <= 10.0)) return uFogCol * 1.15;
    return mix(c, uFogCol * 1.15, f * beamClear(wpos));
}
// what has no wetness of its own (grass, foam, people) is only darker in the rain
vec3 fog(vec3 c, vec3 wpos) { return fogBare(c * (1.0 - 0.22 * uWet * step(0.05, wpos.z)), wpos); }
// what soak() has seen to isn't darkened twice
vec3 fogWet(vec3 c, vec3 wpos) { return fogBare(c * (1.0 - 0.22 * uWet * (1.0 - uWetK)), wpos); }
"""

    /** The same shader without a single `discard` in it. A shader that merely contains one - taken or not - makes a Mali (and
     *  most tile GPUs) hold back its depth until the pixel is shaded: no early depth writes, no killing of the pixels
     *  hidden behind it. So what can't dissolve, is not mirrored and has no cut-outs is drawn with this one. */
    fun opaque(fs: String) = fs.replaceFirst("#version 300 es\n", "#version 300 es\n#define OPAQUE\n")

    // ================================================================== LOW-END SHADERS ("Semplice", and the far chunks)
    // Same inputs and uniform names as the full shaders, a fraction of the work: plain sun + sky light (no GGX, no
    // shadow map, no normal maps), at most one texture read, half-precision maths wherever positions aren't involved.
    internal val COMMON_LOW = """
uniform mediump vec3 uSunDir; uniform mediump vec3 uSunCol; uniform mediump vec3 uSkyAmb; uniform mediump vec3 uGroundAmb; uniform mediump vec3 uFogCol; uniform mediump vec3 uSkyZenith;
uniform highp float uFogDens; uniform highp vec3 uCam; uniform highp float uTime;
uniform highp float uFogStart; uniform highp float uFogEnd;
uniform mediump float uWet; uniform mediump float uWetK; uniform highp float uClipZ; uniform highp float uNightSeed;
#ifdef DAY
// by day no lamp is lit, no window, no searchlight: without the code for them a shader keeps to half the registers, and a Mali runs twice the pixels at once
const float uWinLit = 0.0; const float uShopLit = 0.0; const float uLamp = 0.0;
#else
uniform mediump float uWinLit; uniform mediump float uShopLit; uniform mediump float uLamp;
#endif
uniform mediump sampler2D uClouds; uniform highp vec4 uCloudAt;      // the clouds' shade (render/CanalLight): place of the picture, size, how much sun a thick cloud takes (0: off)
mediump float cloudShade(highp vec3 p) { return uCloudAt.w <= 0.0 ? 1.0 : 1.0 - uCloudAt.w * smoothstep(0.02, 0.75, textureLod(uClouds, p.xy * uCloudAt.z + uCloudAt.xy, 0.0).r); }
uniform mediump float uEmisK;     // light given off (windows): scaled like the sun and sky ("Semplice" draws everything dimmer, see lowK)
uniform mediump sampler2DArray uAlb;
float hash11(highp float p) { p = fract(p * .1031); p *= p + 33.33; p *= p + p; return fract(p); }
float hash21(highp vec2 p) { highp vec3 p3 = fract(vec3(p.xyx) * .1031); p3 += dot(p3, p3.yzx + 33.33); return fract((p3.x + p3.y) * p3.z); }
vec3 lin(vec3 c) { return c * c; }                              // gamma 2.0: close enough, much cheaper than pow
vec3 lightLowC(vec3 alb, vec3 n, float ao, float cl) {
    float nl = max(dot(n, uSunDir), 0.0) * cl;
    vec3 hemi = mix(uGroundAmb, uSkyAmb, n.z * 0.5 + 0.5);
    return alb * (uSunCol * nl * 0.92 + hemi * ao * 1.08);
}
vec3 lightLow(vec3 alb, vec3 n, float ao) { return lightLowC(alb, n, ao, 1.0); }
#ifdef DAY
vec3 lampGlow(vec3 alb, highp vec3 wpos, float fade) { return vec3(0.0); }
vec3 boatRad(highp vec3 wpos, vec3 n) { return vec3(0.0); }
float beamClear(highp vec3 wpos) { return 1.0; }
#else
// after dark the public lamps wash the foot of the city: warm light in pools along the quays, fading with height.
// No real lamp positions - a fixed pattern, a few instructions per pixel; nothing on the water itself
vec3 lampGlow(vec3 alb, highp vec3 wpos, float fade) {
    if (uLamp <= 0.0) return vec3(0.0);
    highp vec2 q = wpos.xy * 0.37;
    float pool = 0.5 + 0.5 * sin(q.x + 1.7 * sin(q.y * 0.53)) * sin(q.y + 1.3 * sin(q.x * 0.47));
    float h = exp(-max(wpos.z - 1.6, 0.0) * fade) * smoothstep(-0.1, 0.9, wpos.z);
    return alb * vec3(1.0, 0.62, 0.30) * (uLamp * h * (0.18 + 0.82 * pool * pool));
}

// the boat's own lights (the workshop's spotlights, nav lights and deck strip; the taxi's searchlight): a real cone
// of light from the bow and a small coloured glow round the boat - on walls, posts, boats and the water. Off by day
// (power 0), two dot products a pixel when on
uniform highp vec4 uHeadP; uniform mediump vec4 uHeadD;    // the beam: where (world), power ; which way, cos of its half cone
uniform highp vec4 uHead2P; uniform mediump vec4 uHead2D;  // a second one, from the sky: the police helicopter's searchlight
uniform mediump float uBeamCut;                            // how far a police searchlight cuts through the fog (0 for any other boat)
float beamOn(highp vec4 P, mediump vec4 D, highp vec3 wpos, out highp vec3 L) {
    L = P.xyz - wpos; highp float d2 = max(dot(L, L), 0.01); L *= inversesqrt(d2);
    float cs = dot(-L, D.xyz);
    float t = clamp((cs - D.w) / (1.0 - D.w), 0.0, 1.0);                      // a hot heart, a soft skirt, a breath of light round it
    float cone = t * t * (0.22 + 0.78 * t * t) + 0.018 * smoothstep(0.80, 1.0, cs);
    highp float a = P.w * 40.0 / (d2 + 6.0);
    return cone * float(a / (1.0 + a * 0.30));                                 // near by the eye (and the lens) gives way: no burnt disc
}
// what a searchlight reaches is seen through the fog too
float beamClear(highp vec3 wpos) {
    if (uBeamCut <= 0.0) return 1.0;
    highp vec3 L; float b = 0.0;
    if (uHeadP.w > 0.0) b = beamOn(uHeadP, uHeadD, wpos, L);
    if (uHead2P.w > 0.0) b += beamOn(uHead2P, uHead2D, wpos, L);
    return 1.0 - uBeamCut * clamp(b * 1.6, 0.0, 1.0);
}
uniform highp vec4 uBoatG; uniform mediump vec3 uBoatGC;   // the glow: where, power ; its colour
vec3 boatRad(highp vec3 wpos, vec3 n) {
    vec3 c = vec3(0.0);
    if (uHeadP.w > 0.0) {
        highp vec3 L; float b = beamOn(uHeadP, uHeadD, wpos, L);
        c += vec3(1.0, 0.95, 0.86) * (b * max(dot(n, L), 0.0));
    }
    if (uHead2P.w > 0.0) {
        highp vec3 L; float b = beamOn(uHead2P, uHead2D, wpos, L);
        c += vec3(0.90, 0.96, 1.0) * (b * (0.25 + 0.75 * max(dot(n, L), 0.0)));
    }
    if (uBoatG.w > 0.0) {
        highp vec3 L = uBoatG.xyz - wpos; highp float d2 = max(dot(L, L), 0.01); L *= inversesqrt(d2);
        c += uBoatGC * (uBoatG.w * max(dot(n, L) * 0.75 + 0.25, 0.0) * 5.0 / (d2 + 2.5));
    }
    return c;
}
#endif
float fogLowF(highp vec3 wpos) {
    highp float d = length(wpos - uCam);
    float f = 1.0 - exp(-d * uFogDens * 1.05);
    if (uFogEnd > 1.0) { float e = clamp((d - uFogStart) / max(uFogEnd - uFogStart, 1.0), 0.0, 1.0); f = max(f, e * e * (3.0 - 2.0 * e)); }
    return clamp(f, 0.0, 1.0);
}
vec3 fogLow(vec3 c, highp vec3 wpos) {
    return mix(c * (1.0 - 0.2 * uWet), uFogCol * 1.15, fogLowF(wpos) * beamClear(wpos));
}
// how dark the rain makes a surface: what soak() does to it in the full shaders, so that near and far agree
float wetDark(vec3 n) { return 1.0 - uWet * mix(0.2, n.z > 0.7 ? 0.25 : 0.14, uWetK); }
vec3 fogDone(vec3 c, highp vec3 wpos) { return mix(c, uFogCol * 1.15, fogLowF(wpos) * beamClear(wpos)); }
"""
    // The paint is a function of house seed in every wall program. A
    // vertex selects the same swatch as the fallback per-fragment path.
    private const val ISLAND_PAINT = """
vec3 islandPaint(highp float s) {
    highp vec3 hue = clamp(abs(fract(s + vec3(0.,.6666667,.3333333))*6.-3.)-1.,0.,1.);
    return mix(vec3(1.),hue,.56+.31*fract(s*47.))*(.76+.18*fract(s*13.));
}
"""
    val FACADE_LOW_FS = """#version 300 es
precision mediump float;
$COMMON_LOW
in highp vec3 vW; in vec3 vN; in highp vec2 vUv; in highp vec4 vA; flat in highp vec4 vS;
out vec4 o;
uniform highp float uLodSplit;   // > 0: facade LOD split distance (m) - full shader nearer, light shader beyond
// the LOD threshold of this pixel: the split +-7.5 m, dithered per pixel (identical in both facade shaders, so every
// pixel is drawn by exactly one of them: no line, no gap, no double)
highp float lodThreshold() {
    highp float ign = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    return uLodSplit + 15.0 * (ign - 0.5);
}
vec3 paint(float s) {
    vec3 p[10];
    p[0] = vec3(0.66, 0.35, 0.27); p[1] = vec3(0.80, 0.63, 0.43); p[2] = vec3(0.80, 0.60, 0.53); p[3] = vec3(0.82, 0.59, 0.46);
    p[4] = vec3(0.86, 0.80, 0.67); p[5] = vec3(0.83, 0.80, 0.73); p[6] = vec3(0.66, 0.40, 0.28); p[7] = vec3(0.79, 0.54, 0.37);
    p[8] = vec3(0.72, 0.71, 0.62); p[9] = vec3(0.72, 0.43, 0.38);
    int i = int(floor(s * 10.0)) % 10;
    return lin(p[i] * (0.92 + 0.16 * hash11(s * 91.7)));
}
// west Venice canal fronts (QA2): pink/salmon/orange intonaco reads toy-like on the industrial
// quarter -- weathered red / ochre / sienna instead, same seed so near/far agree
""" + ISLAND_PAINT + """
vec3 paintWest(float s, float wx) {
    if (wx > 5750.0 && wx < 6500.0 && vW.y > 5390.0 && vW.y < 6020.0) return lin(islandPaint(s));
    if (wx > -1400.0) return paint(s);
    int i = int(floor(s * 10.0)) % 10;
    vec3 c = paint(s);
    if (i == 2 || i == 9) c = lin(vec3(0.56, 0.36, 0.29) * (0.92 + 0.16 * hash11(s * 91.7)));       // pink -> weathered red (QA3 no orange houses)
    else if (i == 3) c = lin(vec3(0.64, 0.48, 0.35) * (0.92 + 0.16 * hash11(s * 91.7)));              // salmon -> muted ochre
    else if (i == 7) c = lin(vec3(0.60, 0.44, 0.33) * (0.92 + 0.16 * hash11(s * 91.7)));              // orange hut -> desaturated sienna
    else if (i == 0) c = lin(vec3(0.58, 0.38, 0.30) * (0.92 + 0.16 * hash11(s * 91.7)));              // rosso -> weathered
    else if (i == 5) c = lin(vec3(0.78, 0.75, 0.68) * (0.92 + 0.16 * hash11(s * 91.7)));              // white -> weathered cream
    c = mix(c, vec3(dot(c, vec3(0.333))), 0.28);                                                       // west frontage overall desaturated
    return c;
}
void main() {
#ifndef OPAQUE
    if (vW.z < uClipZ) discard;
    if (uLodSplit > 0.0 && length(vW - uCam) <= lodThreshold()) discard;
#endif
    vec3 n = normalize(vN);
    float kind = vA.z; highp float seed = vA.y;
    bool lod = vS.z < -0.5;
    vec3 alb; float ao = 1.0; vec3 emit = vec3(0.0);
    if (kind > 0.5 && kind < 1.5) {
        if (vS.x < -0.5) {
            int ind = int(floor(-vS.x)); int variant = int(fract(-vS.x) * 10.0 + 0.5);
            alb = ind == 4 ? lin(vec3(0.44, 0.44, 0.42)) : (ind == 3 && variant == 5 ? lin(vec3(0.46, 0.33, 0.27)) : lin(vec3(0.47, 0.47, 0.45)));
            vec2 seam = abs(fract(vUv / 12.0) - 0.5) * 12.0;
            alb *= 1.0 - 0.12 * step(min(seam.x, seam.y), 0.09);   // membrane seams / deck bay lines
            alb *= 0.97 + 0.06 * hash11(floor(vUv.x / 18.0) * 3.1 + floor(vUv.y / 18.0) * 7.7 + seed * 13.0);
        } else {
        // roof: terracotta, a little variation per house and a hint of the tile courses
        float h = hash11(seed * 3.3);
        alb = lin(mix(vec3(0.55, 0.28, 0.19), vec3(0.46, 0.31, 0.24), h)) * (0.84 + 0.16 * step(0.5, fract(vUv.x * 2.4)));
        if (vW.x < -1400.0) alb = mix(alb, vec3(dot(alb, vec3(0.333))) * vec3(1.02, 0.94, 0.88), 0.55);  // QA3 west roofs not orange
        }
    } else if (kind > 1.5 && kind < 2.5) {
        // quay wall: old stone, the Istrian stone course, the green tide line
        alb = lin(vec3(0.72, 0.69, 0.61));
        alb = mix(alb, lin(vec3(0.86, 0.84, 0.78)), step(0.52, vW.z) * step(vW.z, 0.72));
        alb = mix(alb, lin(vec3(0.16, 0.20, 0.12)), step(vW.z, 0.25));
    } else if (kind > 3.5) {
        alb = lin(vec3(0.56, 0.30, 0.22));
    } else if (kind > 2.5) {
        alb = lin(vec3(0.80, 0.78, 0.72)) * (n.z < -0.2 ? 0.7 : 1.0);
    } else {
        // wall: the house colour, plaster grain from one texture read (not at a distance), and its windows
        alb = paintWest(seed, vW.x);
        int ind = 0; int variant = 0;
        if (lod && vS.x < -0.5) { ind = int(floor(-vS.x)); variant = int(fract(-vS.x) * 10.0 + 0.5); }
        else if (!lod) { highp int c1i = int(vS.z + 0.5); ind = (c1i >> 18) & 7; variant = (c1i >> 21) & 7; }
        if (ind > 0) {
            // west industrial, light version: same bands and colours as the full shader
            highp float u = vUv.x; float rel = vUv.y - 1.1;
            float floorH = max(vS.y, 2.6);
            vec3 cladC = vec3(0.78, 0.79, 0.78);
            if (variant == 1) cladC = vec3(0.82, 0.76, 0.66); else if (variant == 2) cladC = vec3(0.66, 0.71, 0.69);  // sage-grey, not yellow-green (Bhoom hollow box)
            else if (variant == 3) cladC = vec3(0.54, 0.40, 0.34); else if (variant == 4) cladC = vec3(0.70, 0.74, 0.78);
            else if (variant == 5) cladC = vec3(0.62, 0.36, 0.28); else if (variant == 6) cladC = vec3(0.76, 0.72, 0.66);
            alb = lin(cladC) * (0.96 + 0.04 * sin(u * 7.85));       // 0.8 m cladding ribs, as the full shader
            if (rel < 0.9) alb = lin(vec3(0.50, 0.49, 0.46));
            // this bay's ground opening + centre (near code or far mask): doors and slab windows
            // sit in the same place as the full shader, so nothing shifts at the LOD split
            int gKind; highp float bayC; float bayW = vA.w;
            if (lod) {
                highp int mask = int(-vS.z) - 1;
                int k = clamp(int(floor(u / max(bayW, 0.05))), 0, 7);
                gKind = (mask >> (3 * k)) & 7; bayC = (float(k) + 0.5) * bayW;
            } else {
                highp int c1d = int(vS.z + 0.5);
                gKind = (c1d >> 9) & 7; bayC = vA.x;
            }
            float lu = u - bayC;
            float band = 0.0;
            // punched windows with piers between, not a continuous glowing strip (Bhoom 2026-12-17):
            // 3 m cells, 1.9 m glass; warehouses also get a low office row so low sheds are not blank
            float cell = step(abs(fract(u / 3.0) - 0.5) * 3.0, 0.95);
            if (ind == 1) band = cell * max(max(step(5.6, rel) * step(rel, 6.9), step(7.55, rel) * step(rel, 8.6)), step(2.45, rel) * step(rel, 3.65));
            else if (ind == 2) band = cell * max(step(4.8, rel) * step(rel, 6.4), step(8.4, rel) * step(rel, 10.0));
            else if (variant == 6) { float fz = mod(rel, floorH);   // Ferrovia: punched windows in stone piers
                band = step(0.95, fz) * step(fz, 2.55) * step(0.4, rel) * step(abs(fract(u / 3.6) - 0.5) * 3.6, 0.62); }
            else if (ind == 3 && variant == 5) { float fz = mod(rel, floorH);
                band = step(0.90, fz) * step(fz, 2.55) * step(0.4, rel) * step(abs(lu), 0.75); }
            else if (ind == 3) { float fz = mod(rel, floorH);
                band = step(0.80, fz) * step(fz, 2.60) * step(0.4, rel) * step(abs(lu), 1.05); }
            else if (ind == 5) band = step(0.15, rel) * step(rel, 4.9);
            if (band > 0.5) {
                float mull = step(abs(fract(u / 3.0) - 0.5) * 3.0, 0.06);
                alb = mix(lin(vec3(0.10, 0.15, 0.20)) + uSkyZenith * 0.25, lin(vec3(0.18, 0.20, 0.22)), mull);
                float litK = ind == 1 ? 0.30 : (ind == 2 ? 0.55 : 1.15);   // warehouses mostly dark at night
                if (uWinLit > 0.001 && hash11(floor(u / 3.0) * 3.7 + floor(rel / floorH) * 9.1 + seed * 41.0 + uNightSeed) < uWinLit * litK)
                    emit = vec3(1.0, 0.66, 0.34) * (ind == 1 ? 0.42 : (ind == 2 ? 0.62 : 0.95)) * (1.0 - mull);
            }
            // roller doors / glazed entrance in their bays: they no longer vanish beyond the LOD split
            {
                float doorTop = ind == 2 ? 4.2 : 4.9;
                if (gKind == 6 && rel < doorTop) {
                    float hw = min(bayW * 0.5 - 0.9, 3.1);
                    float door = step(abs(lu), hw) * step(0.02, rel);
                    vec3 dc = lin(vec3(0.56, 0.58, 0.60)) * (0.92 + 0.08 * sin(rel * 13.1));
                    float win = step(abs(rel - (doorTop - 1.0)), 0.32) * step(abs(fract(lu / 1.55) - 0.5) * 1.55, 0.55) * step(abs(lu), hw - 0.35);
                    dc = mix(dc, lin(vec3(0.08, 0.11, 0.14)), win);
                    alb = mix(alb, dc, door);
                }
                if (gKind == 7 && rel < 3.6) {
                    float hw = min(bayW * 0.5 - 0.2, 3.4);
                    float door = step(abs(lu), hw) * step(0.02, rel);
                    float mull2 = max(step(abs(fract(lu / 1.7) - 0.5) * 1.7, 0.05), step(abs(rel - 2.7), 0.06));
                    alb = mix(alb, mix(lin(vec3(0.10, 0.15, 0.20)) + uSkyZenith * 0.25, lin(vec3(0.18, 0.20, 0.22)), mull2), door);
                }
            }
            if (ind == 1 || ind == 2) {
                // bay pilasters + a muted signage fascia under the strip windows
                alb = mix(alb, lin(vec3(0.42, 0.43, 0.42)), step(bayW * 0.5 - 0.28, abs(lu)) * step(0.9, rel));
                float fascia = ind == 1 ? step(abs(rel - 5.08), 0.26) : step(abs(rel - 4.35), 0.24);
                alb = mix(alb, lin(variant % 2 == 0 ? vec3(0.15, 0.27, 0.30) : vec3(0.40, 0.16, 0.12)), fascia);
                if (gKind == 4 && rel < 2.6) {   // personnel door in blank/water-front bays: no hollow boxes
                    float door = step(abs(lu + bayW * 0.22), 0.58) * step(0.02, rel);
                    alb = mix(alb, lin(vec3(0.20, 0.27, 0.32)), door);
                    alb = mix(alb, lin(vec3(0.55, 0.56, 0.54)), step(abs(lu + bayW * 0.22), 0.72) * step(2.6, rel) * step(rel, 2.78));
                }
            }
            if (ind == 4) {
                float fz = mod(rel, floorH);
                alb = mix(lin(vec3(0.38, 0.39, 0.41)), lin(vec3(0.56, 0.55, 0.52)), step(fz, 0.58));
                float car = step(0.62, fz) * step(fz, 1.90) * step(hash11(floor(u / 5.2) * 7.3 + floor(rel / floorH) * 13.7 + seed * 31.0), 0.85)
                          * step(abs(fract(u / 5.2) - 0.5) * 5.2, 1.05);
                alb = mix(alb, lin(vec3(0.46, 0.48, 0.52)) * (0.60 + 0.8 * hash11(floor(u / 5.2) + seed)), car * step(0.58, fz));
                alb = mix(alb, lin(vec3(0.60, 0.61, 0.62)), step(abs(fz - 1.55), 0.06) * step(0.58, fz));
                alb = mix(alb, lin(vec3(0.56, 0.55, 0.52)), step(abs(fract(u / 8.0) - 0.5) * 8.0, 0.35));
                if (uWinLit > 0.001) emit = vec3(0.95, 0.82, 0.60) * 0.55 * step(abs(fz - (floorH - 0.28)), 0.07);
            }
            if (ind == 3 && variant == 5 && band < 0.5) alb = lin(vec3(0.58, 0.34, 0.26));
            if (variant == 6 && band < 0.5) {   // Ferrovia low: travertine panels, brick piers, arcade, signage
                float fz = mod(rel, floorH);
                alb = lin(vec3(0.76, 0.72, 0.64));
                alb = mix(alb, lin(vec3(0.58, 0.38, 0.30)), step(abs(fract(u / 3.6) - 0.5) * 3.6, 1.05) * step(0.62, abs(fract(u / 3.6) - 0.5) * 3.6));
                alb = mix(alb, lin(vec3(0.82, 0.79, 0.71)), max(step(fz, 0.22), step(rel, 0.9)));
                alb = mix(alb, lin(vec3(0.16, 0.17, 0.18)), step(rel, 2.9) * step(abs(fract(u / 3.6) - 0.5) * 3.6, 1.05) * step(0.35, rel));
                alb = mix(alb, lin(vec3(0.42, 0.10, 0.08)), step(abs(rel - 3.35), 0.16));
            }
            ao = 0.9;
        } else {
        if (!lod) {
            float layer = floor(hash11(seed * 5.77) * 6.0);
            vec4 a = texture(uAlb, vec3(vUv / 2.6, layer));
            alb *= mix(a.rgb, a.rgb * 2.0, a.a) * 0.5 + 0.5;
        }
        // the windows: the same ones the full facade shader draws when you come near - same place, same ground floor
        // (shop, door, grated window or nothing), same shutters and the same lamp on or off - so nothing changes as
        // the house loads in. A near wall says it per bay; a far wall (core/CityLod) packs up to 8 bays in its code.
        highp float u = vUv.x; float rel = vUv.y - 1.1;
        highp int c2b = int(vS.w + 0.5);
        float groundH = max(vS.x, 2.5), floorH = max(vS.y, 2.6);
        float bayC, bayW = vA.w, winW, winH;
        int gKind, jseed, shut; bool blank, pn, poly;
        float fl = rel < groundH ? 0.0 : 1.0;
        float fz = rel, flH = groundH;
        if (lod) {
            highp int mask = int(-vS.z) - 1;                 // (a whole number: adding 0.5 would round big ones up)
            int k = int(floor(u / max(bayW, 0.05)));
            k = clamp(k, 0, 7);
            bayC = (float(k) + 0.5) * bayW;
            gKind = (mask >> (3 * k)) & 7;
            blank = gKind == 5;
            jseed = ((c2b & 15) + (((c2b >> 4) & 63) + k) * 7) & 15;
            pn = ((c2b >> 10) & 1) == 1; shut = (c2b >> 11) & 3;
            winW = 0.70 + 0.05 * float((c2b >> 13) & 15); winH = 1.30 + 0.08 * float((c2b >> 17) & 15);
        } else {
            highp int c1 = int(vS.z + 0.5);
            bayC = vA.x;
            gKind = (c1 >> 9) & 7;
            blank = ((c1 >> 7) & 3) == 2;
            jseed = (c2b >> 16) & 15;
            pn = ((c1 >> 12) & 1) == 1; shut = (c1 >> 3) & 3;
            winW = float(c2b & 255) / 100.0; winH = float((c2b >> 8) & 255) * 0.02;
        }
        if (rel >= groundH) {
            float r2 = rel - groundH, h1 = floorH * (pn ? 1.22 : 1.0);
            if (r2 < h1) { fz = r2; flH = h1; }
            else { float r3 = r2 - h1; fl = 2.0 + floor(r3 / floorH); fz = mod(r3, floorH); flH = floorH; }
        }
        int ifl = int(fl + 0.5);
        int balBits = lod ? (c2b >> 21) & 3 : (((int(vS.z + 0.5) >> 7) & 3) == 1 ? (c2b >> 20) & 15 : 0);
        poly = ifl >= 1 && ifl <= 4 && ((balBits >> (ifl - 1)) & 1) == 1;
        float hw, y0, y1;
        bool door = ifl == 0 && (gKind == 1 || gKind == 3), shop = ifl == 0 && gKind == 2;
        if (ifl >= 1) {
            float sill = (ifl == 1 && pn) ? 0.75 : 0.9;
            hw = min(winW, bayW - 0.4) * 0.5; y0 = sill; y1 = min(flH - 0.45, sill + winH * (flH / floorH));
            if (poly) { hw = (bayW - 0.24) * 0.5; y0 = 0.5; y1 = min(flH - 0.5, 0.5 + winH * 1.1); }
        }
        else if (gKind == 0) { hw = min(winW, bayW - 0.5) * 0.5; y0 = 1.25; y1 = min(groundH - 0.4, 2.55); }
        else if (gKind == 1) { hw = min(bayW - 0.5, 1.25) * 0.5; y0 = 0.0; y1 = min(groundH - 0.45, 2.6); }
        else if (gKind == 2) { hw = (bayW - 0.55) * 0.5; y0 = 0.05; y1 = min(groundH - 0.6, 2.75); }
        else if (gKind == 3) { hw = min(bayW - 0.5, 2.4) * 0.5; y0 = -2.0; y1 = min(groundH - 0.55, 3.1); }
        else { hw = 0.0; y0 = 0.0; y1 = 0.0; }
        if (blank || y1 - y0 < 0.6) hw = 0.0;
        float lx = abs(u - bayC);
        if (hw > 0.15) {
            float inside = step(lx, hw) * step(y0, fz) * step(fz, y1);
            float frame = step(lx, hw + 0.1) * step(y0 - 0.08, fz) * step(fz, y1 + 0.1) - inside;
            alb = mix(alb, lin(vec3(0.86, 0.84, 0.78)), frame * 0.8);
            if (inside > 0.5) {
                highp float wid = float(jseed) + fl * 3.1 + seed * 17.0;
                bool closed = !poly && ifl >= 1 && shut != 0 && (jseed * 5 + ifl * 11) % 7 < 2;
                alb = mix(lin(vec3(0.05, 0.05, 0.05)), uSkyZenith * 0.5 + uFogCol * 0.2, 0.35 + 0.3 * hash11(wid));
                if (closed) alb = shut == 1 ? lin(vec3(0.15, 0.30, 0.20)) : (shut == 2 ? lin(vec3(0.36, 0.25, 0.18)) : lin(vec3(0.62, 0.62, 0.58)));
                else if (door) alb = lin(vec3(0.20, 0.16, 0.11));
                else if (uWinLit > 0.001 && hash11(wid * 5.31 + 0.7 + uNightSeed) < (ifl == 0 ? uShopLit * (shop ? 1.2 : 0.5) : uWinLit)) {
                    float tint = hash11(wid * 2.9);
                    vec3 lamp = tint > 0.8 ? vec3(0.95, 0.88, 0.75) : (tint > 0.35 ? vec3(1.0, 0.68, 0.36) : vec3(1.0, 0.58, 0.28));
                    emit = lamp * (shop ? 1.55 : (ifl == 0 ? 0.9 : 1.55)) * (0.7 + 0.6 * hash11(wid * 8.1));
                    if (!shop && hash11(wid * 1.7) > 0.55) emit *= 0.75;                  // through the curtains
                }
                ao = 0.8;
            }
        }
        }
    }
    alb *= wetDark(n);
    o = vec4(fogDone(lightLowC(alb, n, ao, cloudShade(vW)) + lampGlow(alb, vW, 0.32) + alb * boatRad(vW, n) * uEmisK + emit * uEmisK, vW), 1.0);
}
"""
    // ================================================================== THE FAST WALLS (every tile east of -1400, "Semplice" and
    // everything beyond the split): the same picture as FACADE_LOW_FS, worked out where it changes. House colour, light, the plan of
    // the bay (which floor, which opening, how wide) are one value for a whole triangle - checked over the whole city by the tests -
    // so the vertex shader does them; fog is even over a bay, so it is interpolated; what is left to a pixel is to say plaster,
    // frame or window. #define FAR: the light model of core/CityLod, up to eight bays packed in one wall. NIGHT: lamps, lit
    // windows, searchlights. MIRROR: cut at the water. SPLIT: dissolving into the full shader (Realistica).
    // The industrial west (its own cladding, doors and decks) stays with FACADE_LOW_FS.
    private const val WALL_PLAN = """
// the opening of a ground floor by its kind: half width (-9: none), foot (doors at 0 or below, shops at 0.05, windows higher), head
highp vec3 groundBox(int kind, highp float winW, highp float bayW, highp float groundH) {
    highp vec3 b = vec3(0.0);
    if (kind == 0) b = vec3(min(winW, bayW - 0.5) * 0.5, 1.25, min(groundH - 0.4, 2.55));
    else if (kind == 1) b = vec3(min(bayW - 0.5, 1.25) * 0.5, 0.0, min(groundH - 0.45, 2.6));
    else if (kind == 2) b = vec3((bayW - 0.55) * 0.5, 0.05, min(groundH - 0.6, 2.75));
    else if (kind == 3) b = vec3(min(bayW - 0.5, 2.4) * 0.5, -2.0, min(groundH - 0.55, 3.1));
    if (b.z - b.y < 0.6 || b.x <= 0.15) b.x = -9.0;
    return b;
}
"""
    val WALL_VS = """#version 300 es
precision highp float; precision highp int;
layout(location=0) in vec3 aPos; layout(location=1) in vec3 aNrm; layout(location=2) in vec2 aUv; layout(location=3) in vec4 aAttr; layout(location=4) in vec4 aStyle;
uniform mat4 uVP; uniform mat4 uModel; uniform mat4 uMirror;
uniform mediump vec3 uSunDir; uniform mediump vec3 uSunCol; uniform mediump vec3 uSkyAmb; uniform mediump vec3 uGroundAmb;
uniform highp float uFogDens; uniform highp vec3 uCam; uniform highp float uFogStart; uniform highp float uFogEnd; uniform mediump float uWet; uniform mediump float uWetK;
uniform mediump sampler2D uClouds; uniform highp vec4 uCloudAt;      // the clouds' shade (render/CanalLight): place of the picture, size, how much sun a thick cloud takes (0: off)
float cloudShade(highp vec3 p) { return uCloudAt.w <= 0.0 ? 1.0 : 1.0 - uCloudAt.w * smoothstep(0.02, 0.75, textureLod(uClouds, p.xy * uCloudAt.z + uCloudAt.xy, 0.0).r); }

#if defined(NIGHT) || defined(MIRROR) || defined(SPLIT)
out highp vec3 vW;
#endif
#ifdef NIGHT
flat out mediump vec3 fN; out mediump float vPool;
#endif
// what a pixel is told, packed: two halves of a number in one (the pixel reads them for nothing, and holds half the registers), so
// the six below travel as three and a half.  Mali pays for every one of these, and for the full-precision ones twice
out highp vec2 vUv;                    // across the whole wall, up from the pavement (quays: height over the sea)
out mediump vec2 vXF;                  // from the middle of the bay ; fog
vec4 fAlb;            // the colour ; layer of the plaster (walls ; + 0.25: it is peeling) or which other thing: -1 roof, -2 quay, -3 plain
vec4 fLit;            // the light on it ; how much of it is left inside a window's reveal
vec4 fA;              // ground floor's height, first floor's, the others' ; upper windows' half width
vec4 fB;              // first floor's window: foot, head ; the others' head ; half width of the balconies' tall openings
vec4 fC;              // ground floor's opening: half width, foot, head ; head of a tall opening on the first floor
flat out highp vec4 fD;                // the bay's own number ; bits: shuttered floors 1-13, balconies 19-22 (floors 1-4) ; head of the other tall openings
                                       // ; 1 / a floor's height. FAR: seed ; bits: balconies 19-20 ; head of the other tall openings ; the bays' mask. fC: bay's width, 1 / that, where the bays' count begins
out highp vec4 vT;                     // where to look: in the noise, for the house's age (xy) ; in the plaster's or the bricks' picture (zw)
vec4 fLeaf;          // its shutters' paint ; how high its dressed base reaches (-99: none)
flat out highp uvec2 gLook; flat out highp uvec2 gLit; flat out highp uvec4 gUp; flat out highp uvec4 gDown;      // fAlb ; fLit (by itself, read last: held all the way it cost the second thread) ; fA fB ; fC fLeaf
#ifdef FAR
flat out highp uvec4 gDoor;            // the ground floor's four kinds of opening: half widths (xy), heads (zw)
#endif
uvec4 two(vec4 a, vec4 b) { return uvec4(packHalf2x16(a.xy), packHalf2x16(a.zw), packHalf2x16(b.xy), packHalf2x16(b.zw)); }
$WALL_PLAN
float hash11(float p) { p = fract(p * .1031); p *= p + 33.33; p *= p + p; return fract(p); }
vec3 lin(vec3 c) { return c * c; }
// (no table: an array indexed on the fly is where old drivers fall over)
""" + ISLAND_PAINT + """
vec3 paint(float seed) { float i = floor(fract(seed) * 10.0);
    vec3 a = i < 1.0 ? vec3(0.66, 0.35, 0.27) : (i < 2.0 ? vec3(0.80, 0.63, 0.43) : (i < 3.0 ? vec3(0.80, 0.60, 0.53) : (i < 4.0 ? vec3(0.82, 0.59, 0.46) : vec3(0.86, 0.80, 0.67))));
    vec3 b = i < 6.0 ? vec3(0.83, 0.80, 0.73) : (i < 7.0 ? vec3(0.66, 0.40, 0.28) : (i < 8.0 ? vec3(0.79, 0.54, 0.37) : (i < 9.0 ? vec3(0.72, 0.71, 0.62) : vec3(0.72, 0.43, 0.38))));
    return i < 5.0 ? a : b; }
void main() {
    vec4 w = uModel * vec4(aPos, 1.0); vec3 n = normalize(mat3(uModel) * aNrm); gl_Position = uVP * uMirror * w;
#if defined(NIGHT) || defined(MIRROR) || defined(SPLIT)
    vW = w.xyz;
#endif
#ifdef NIGHT
    fN = n; vec2 lq = w.xy * 0.37; float lp = 0.5 + 0.5 * sin(lq.x + 1.7 * sin(lq.y * 0.53)) * sin(lq.y + 1.3 * sin(lq.x * 0.47)); vPool = 0.18 + 0.82 * lp * lp;
#endif
    float d = length(w.xyz - uCam); float f = 1.0 - exp(-d * uFogDens * 1.05);
    if (uFogEnd > 1.0) { float e = clamp((d - uFogStart) / max(uFogEnd - uFogStart, 1.0), 0.0, 1.0); f = max(f, e * e * (3.0 - 2.0 * e)); }
    float wetK = 1.0 - uWet * mix(0.2, n.z > 0.7 ? 0.25 : 0.14, uWetK);
    vec3 sun = uSunCol * (max(dot(n, uSunDir), 0.0) * 0.92 * wetK * cloudShade(w.xyz)), sky = mix(uGroundAmb, uSkyAmb, n.z * 0.5 + 0.5) * (1.08 * wetK);
    const vec3 L = vec3(0.3, 0.59, 0.11); fLit = vec4(sun + sky, 1.0 - 0.2 * dot(sky, L) / max(dot(sun + sky, L), 1e-4));
    float seed = aAttr.y, kind = aAttr.z; fLeaf = vec4(0.0, 0.0, 0.0, -99.0);
    vUv = vec2(aUv.x, aUv.y - 1.1); vT = vec4(aUv * vec2(0.0060, 0.0044) + seed * vec2(7.3, 3.1), aUv * 0.3846); vXF = vec2(0.0, clamp(f, 0.0, 1.0));
    fA = vec4(1.0); fB = vec4(0.0); fC = vec4(0.0); fD = vec4(0.0);
#ifdef FAR
    gDoor = uvec4(0u);
#endif
    if (kind > 0.5) {
        if (kind < 1.5) fAlb = vec4(lin(mix(vec3(0.55, 0.28, 0.19), vec3(0.46, 0.31, 0.24), hash11(seed * 3.3))), -1.0);
        else if (kind < 2.5) { fAlb = vec4(lin(vec3(0.72, 0.69, 0.61)), -2.0); vUv.y = w.z; }
        else if (kind > 3.5) fAlb = vec4(lin(vec3(0.56, 0.30, 0.22)), -3.0);
        else fAlb = vec4(lin(vec3(0.80, 0.78, 0.72)) * (n.z < -0.2 ? 0.7 : 1.0), -3.0);
    } else {
    fAlb = vec4(lin(paint(seed) * (0.92 + 0.16 * hash11(seed * 91.7))), floor(hash11(seed * 5.77) * 6.0));
    if (w.x > 5750.0 && w.x < 6500.0 && w.y > 5390.0 && w.y < 6020.0) fAlb.rgb = lin(islandPaint(seed));
    int c2 = int(aStyle.w + 0.5), bits; float bayW = aAttr.w, winW, winH; bool pn, blank = false; float groundH = max(aStyle.x, 2.5), floorH = max(aStyle.y, 2.6);
#ifdef FAR
    pn = ((c2 >> 10) & 1) == 1; winW = 0.70 + 0.05 * float((c2 >> 13) & 15); winH = 1.30 + 0.08 * float((c2 >> 17) & 15);
    bits = ((c2 >> 21) & 3) << 19; int shut = (c2 >> 11) & 3;
    { vec3 k0 = groundBox(0, winW, bayW, groundH), k1 = groundBox(1, winW, bayW, groundH), k2 = groundBox(2, winW, bayW, groundH), k3 = groundBox(3, winW, bayW, groundH); gDoor = two(vec4(k0.x, k1.x, k2.x, k3.x), vec4(k0.z, k1.z, k2.z, k3.z)); } fC.xyz = vec3(bayW, 1.0 / max(bayW, 0.05), float(((c2 & 15) + ((c2 >> 4) & 63) * 7) & 15)); fD.x = seed * 17.0; fD.w = float(int(-aStyle.z) - 1);
#else
    int c1 = int(aStyle.z + 0.5), w7 = (c1 >> 7) & 3, gk = (c1 >> 9) & 7, job = (c2 >> 16) & 15, shut = (c1 >> 3) & 3; vXF.x = aUv.x - aAttr.x;
    pn = ((c1 >> 12) & 1) == 1; winW = float(c2 & 255) / 100.0; winH = float((c2 >> 8) & 255) * 0.02; blank = w7 == 2;
    // closed where (job * 5 + floor * 11) % 7 < 2: every seventh floor and the second after it, from where this bay begins
    bits = ((shut != 0 ? (0x50a14285 >> ((job * 10) % 7)) & 0x3ffe : 0) | ((w7 == 1 ? (c2 >> 20) & 15 : 0) << 19));
    int mat = (c1 >> 13) & 3; bool rust = ((c1 >> 17) & 1) == 1; if (rust) fLeaf.w = groundH - 0.12;      // what the wall is made of, as the full shader has it: plaster, peeling plaster (+ 0.25), brick, stone
    if (mat == 1) { fAlb.w = floor(hash11(seed * 29.1) * 3.0) + 0.25; } else if (mat == 2) fAlb.w = 11.0 + floor(hash11(seed * 5.77) * 4.0); else if (mat == 3) fAlb.w = 15.0;
    fC.xyz = blank ? vec3(-9.0, 0.0, 0.0) : groundBox(gk, winW, bayW, groundH); fD.x = float(job) + seed * 17.0;
#endif
    { int sh = shut; float h = fract(seed * 17.31); vec3 c = sh == 1 ? mix(vec3(0.13, 0.24, 0.18), vec3(0.23, 0.33, 0.27), h) : (sh == 2 ? mix(vec3(0.27, 0.18, 0.13), vec3(0.38, 0.27, 0.19), h) : mix(vec3(0.44, 0.45, 0.43), vec3(0.55, 0.54, 0.49), h)); fLeaf.rgb = sh == 0 ? vec3(-1.0) : c * c; }
    vT.zw = aUv * (fAlb.w < 5.5 ? 0.3846 : (fAlb.w < 14.5 ? 0.6667 : 0.5556));
    fD.y = float(bits);                   // whole numbers under 2^24: a float carries them exactly
    float h1 = floorH * (pn ? 1.22 : 1.0); float hw = blank ? 0.0 : min(winW, bayW - 0.4) * 0.5; if (hw <= 0.15) hw = -9.0; fA = vec4(groundH, h1, floorH, hw);
    float s1 = pn ? 0.75 : 0.9, t1 = min(h1 - 0.45, s1 + winH * (h1 / floorH)), t2 = min(floorH - 0.45, 0.9 + winH); if (t1 - s1 < 0.6) t1 = -9.0; if (t2 - 0.9 < 0.6) t2 = -9.0;
    fB = vec4(s1, t1, t2, blank || bayW < 0.55 ? -9.0 : (bayW - 0.24) * 0.5); fC.w = min(h1 - 0.5, 0.5 + winH * 1.1); fD.z = min(floorH - 0.5, 0.5 + winH * 1.1);
#ifndef FAR
    fD.w = 1.0 / floorH;
#endif
    }
    { uvec4 a = two(fAlb, fLit); gLook = a.xy; gLit = a.zw; } gUp = two(fA, fB); gDown = two(fC, fLeaf);
}
"""
    val WALL_FS = """#version 300 es
precision mediump float; precision highp int;
$COMMON_LOW
// written for two threads a core: on a Mali a shader that needs more than half the registers runs one pixel at a time where it could run
// two (it did from 29 Dec to 30 Dec 2026). What few pixels need is worked out where they need it; the whole numbers are masked, not shifted
#if defined(NIGHT) || defined(MIRROR) || defined(SPLIT)
in highp vec3 vW;
#endif
#ifdef NIGHT
flat in mediump vec3 fN; in mediump float vPool;
#endif
in highp vec2 vUv; in mediump vec2 vXF; flat in highp uvec2 gLook; flat in highp uvec2 gLit; flat in highp uvec4 gUp; flat in highp uvec4 gDown;
#ifdef FAR
flat in highp uvec4 gDoor;
#endif
 flat in highp vec4 fD;
in highp vec4 vT; uniform mediump sampler2D uNoise;
out vec4 o;
#ifdef SPLIT
uniform highp float uLodSplit;
#endif
void main() {
#ifdef MIRROR
    if (vW.z < uClipZ) discard;
#endif
#ifdef SPLIT
    if (length(vW - uCam) <= uLodSplit + 15.0 * (fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) - 0.5)) discard;
#endif
    vec4 fAlb = vec4(unpackHalf2x16(gLook.x), unpackHalf2x16(gLook.y)); vec3 alb = fAlb.rgb; 
#ifdef NIGHT
    vec3 emit = vec3(0.0); float inside = 1.0;
#endif
    if (fAlb.w > -0.5) {
        vec4 fLeaf = vec4(unpackHalf2x16(gDown.z), unpackHalf2x16(gDown.w));
        // the same old wall the full shader paints (FACADE_FS): faded fields, and the brick where the plaster has let go
        vec3 old = texture(uNoise, vT.xy).rgb;
#ifndef FAR
        bool base = vUv.y < fLeaf.w;                        // the dressed base of a palazzo
        float lay = fAlb.w; highp vec3 at = vec3(vT.zw, lay); if (base) { lay = 17.0; at = vec3((vUv + vec2(0.0, 1.1)) * 0.5556, 17.0); alb = vec3(0.95); }
        vec4 a = texture(uAlb, at);
        alb *= mix(a.rgb * a.rgb, a.rgb * 2.0, a.a);
        if (lay < 5.5)
#endif
        {
            float gone = old.r * 0.45 + old.b * 0.55 - 0.014 + clamp(0.105 + 0.19 * (old.g - .5) - 0.051 * vUv.y, -0.024, 0.17);
#ifndef FAR
            gone += (a.g - 0.5) * 0.12 + fract(lay) * 0.14;
#endif
            if (gone > 0.608) {
                if (gone > 0.616) {
#ifdef FAR
                    const float brick = 0.6;
#else
                    highp float row = vUv.y * 3.93; vec2 wb = abs(vec2(fract(vUv.x * 1.55 + 0.5 * floor(mod(row, 2.0))), fract(row)) - 0.5); float brick = (0.35 + a.g * 0.75) * (max(wb.x, wb.y - 0.03) > 0.44 ? 1.45 : 0.92);
#endif
                    alb = vec3(0.225, 0.092, 0.055) * ((0.35 + 1.3 * old.g) * (0.55 + 0.7 * brick));
                } else alb = vec3(0.36, 0.29, 0.22) * (0.6 + 0.6 * old.b);
            } else alb = mix(alb, alb.g * vec3(1.16, 1.06, 0.92), clamp(old.r * 3.1 - 1.55, 0.0, 0.5)) * clamp(old.g * 1.2 + 0.4, 0.74, 1.26);
        }
#if !defined(FAR) && !defined(MIRROR)
        // Salt bloom follows an uneven capillary line. Use the existing
        // weather sample, with no second texture fetch or overlay geometry.
        if (vUv.y < 1.8) {
            float line = vUv.y - (old.b*.76 + old.g*.47 - .31);
            alb *= .71 + .29*smoothstep(-.67,.08,line);
            alb = mix(alb,vec3(.69,.64,.53),.29*(1.-smoothstep(.025,.16,abs(line)))*old.r);
            alb = mix(alb,vec3(.034,.064,.027),.63*(1.-smoothstep(-1.06,-.55,vUv.y-.24*old.g)));
        }
#endif
        vec4 fC = vec4(unpackHalf2x16(gDown.x), unpackHalf2x16(gDown.y));
#ifndef FAR
        float x = vXF.x;
#else
        // which of up to eight bays, and what is on its ground floor
        float bay = clamp(floor(float(vUv.x * fC.y)), 0.0, 7.0); float x = float(vUv.x - (bay + 0.5) * fC.x); int k = int(bay);
        int gk = (int(fD.w) >> (3 * k)) & 7;
#endif
        vec4 fA = vec4(unpackHalf2x16(gUp.x), unpackHalf2x16(gUp.y)), fB = vec4(unpackHalf2x16(gUp.z), unpackHalf2x16(gUp.w));
        // which floor, and this floor's window (half width, foot, head). Mixed by 0 and 1, not chosen: a choice costs a Mali four times a multiplication
        float rel = vUv.y, up = rel - fA.x, r = up - fA.y, first = r < 0.0 ? 1.0 : 0.0, ground = up < 0.0 ? 1.0 : 0.0;
#ifdef FAR
        float q = floor(r / fA.z);
#else
        float q = floor(float(r * fD.w));
#endif
        float fl = mix(2.0 + q, 1.0, first) * (1.0 - ground), fz = mix(mix(r - q * fA.z, up, first), rel, ground); int bits = int(fD.y), here = bits >> int(fl + 0.5);
        vec3 box = vec3(fA.w, mix(vec2(0.9, fB.z), fB.xy, first));
        // a balcony's tall opening
        bool tall = (here & 0x40000) != 0; box = mix(box, vec3(fB.w, 0.5, mix(float(fD.z), fC.w, first)), tall ? 1.0 : 0.0);
#ifdef FAR
        if (up < 0.0) {      // (feet: 1.25 0 0.05 -2)
            highp uvec3 w = gk < 2 ? uvec3(gDoor.xz, 0x00003D00u) : uvec3(gDoor.yw, 0xC0002A66u); w >>= uint(gk & 1) * 16u;
            box = vec3(gk < 4 ? unpackHalf2x16(w.x).x : -9.0, unpackHalf2x16(w.z).x, unpackHalf2x16(w.y).x);
        } else if (gk == 5) box.x = -9.0;
#else
        box = mix(box, fC.xyz, ground);
#endif
        // a shutter: how light (0: none; -1: a shop's, in the colour already there)
        float leaf = 0.0;
        // how far outside the opening, sideways and up or down
        float lx = abs(x), dx = lx - box.x, low = box.y - fz, dz = max(low, fz - box.z);
#ifdef FAR
        // which of sixteen this bay is, and whether its shutters are closed on this floor: (job * 5 + floor * 11) % 7 < 2, in fractions
        float job = fract((fC.z + bay * 7.0) * 0.0625) * 16.0; bool closed = fract((job * 5.0 + fl * 4.0) * 0.142857 + 0.05) < 0.264 && min(fLeaf.g, fl - 0.5) > 0.0;
#else
        bool closed = (here & 1) == 1;
#endif
        // Identical phase on the packed strip and an individual bay.
#ifdef FAR
        float phase = fract((fD.x + job)*.37 + fl*.23);
#else
        float phase = fract(fD.x*.37 + fl*.23);
#if !defined(MIRROR)
        float tear = max(0.,1.-abs(dx-.063)*12.) * max(0.,1.-low*(.76+old.g));
        if (low>0. && up>=0.) alb *= 1.-tear*(.14+.26*old.r);
        if (fl>0. && fz<.45) alb *= 1.-(.45-fz)*max(0.,old.r-.36)*.51;
#endif
#endif
        bool leafSide = (phase < .5) == (x < 0.);
        bool halfLeaf = phase > .68 && phase < .86;
        if (!closed && up>=0. && !tall && fLeaf.g>0. && leafSide)
            closed = phase < .16 || (halfLeaf && lx > box.x*.46);
        // the stone frame a hand wider than the opening; most of a wall is neither
        if (max(dx, max(low + 0.02, fz - box.z)) <= 0.1) {
            if (max(dx, dz) <= 0.0) {
                highp float wid = fD.x + fl * 3.1;
#ifdef FAR
                wid += job;
#endif
                float hw_ = hash11(wid); alb = mix(vec3(0.0025), uSkyZenith * 0.4 + uFogCol * 0.2, 0.10 + 0.22 * hw_);
                if (box.y < 0.03) alb = vec3(0.066, 0.038, 0.020) * (lx < 0.02 ? 0.5 : 1.0);           // a door
                else if (closed && !tall) leaf = lx < 0.02 ? 0.4 : 1.0;
                else if (box.y < 0.1 && uShopLit < 0.01) { alb = vec3(0.085, 0.080, 0.070); leaf = -1.0; }      // a shop, its shutter down
#if !defined(FAR) && !defined(MIRROR)
                else if (up >= 0.0 && !tall) { if (hw_ > 0.62 && lx > box.x * 0.42) alb += vec3(0.16, 0.145, 0.12); if (lx < 0.025) alb = vec3(0.10, 0.08, 0.06); }       // curtains, the casements' meeting
#endif
#ifndef NIGHT
                { float dim = unpackHalf2x16(gLit.y).y; alb *= dim; leaf *= leaf < 0.0 ? 1.0 : dim; }           // (by day the only light there is: one number fewer to hold than dimming the light)
#else
                inside = unpackHalf2x16(gLit.y).y;
                if (box.y >= 0.03 && leaf == 0.0) { bool shop = box.y < 0.1, below = fl < 0.5;
                    if (uWinLit > 0.001 && hash11(wid * 5.31 + 0.7 + uNightSeed) < (below ? uShopLit * (shop ? 1.2 : 0.5) : uWinLit)) {
                        float tint = hash11(wid * 2.9);
                        emit = (tint > 0.8 ? vec3(0.95, 0.88, 0.75) : (tint > 0.35 ? vec3(1.0, 0.68, 0.36) : vec3(1.0, 0.58, 0.28))) * (shop ? 1.55 : (below ? 0.9 : 1.55)) * (0.7 + 0.6 * hash11(wid * 8.1));
                        if (!shop && hash11(wid * 1.7) > 0.55) emit *= 0.75;
                    } }
#endif
            } else alb = mix(alb, vec3(0.62, 0.585, 0.50) * (0.7 + 0.5 * old.g), 0.85);
        } else if (dx < 0.54 && up >= 0.0 && !tall) {
            // the open shutters against the wall, and the rain's tears under the sill
            float lf = dx - 0.12;
            if (fLeaf.g > 0.0 && lf > 0.0 && lf < min(box.x, 0.42) && dz <= 0.0) { if (!closed && !(halfLeaf && leafSide)) leaf = 1.0; }
            else if (low > 0.0 && lf < 0.0) alb *= 0.74 + 0.24 * min(low, 1.08);
        }
        if (leaf != 0.0) { if (leaf > 0.0) alb = fLeaf.rgb * leaf;
#if defined(FAR) || defined(MIRROR)
            alb *= 0.85; }
#else
            float slat = fract(vUv.y * 6.667 + phase);
            float gain = 1.0-smoothstep(.04,.14,fwidth(vUv.y));
            alb *= mix(.85,slat < .35 ? .62 : 1.,gain) * (.83+.26*old.g); }
#endif
    } else if (fAlb.w > -1.5) alb *= 0.84 + 0.16 * step(0.5, float(fract(vUv.x * 2.4)));
    else if (fAlb.w > -2.5) { float z = vUv.y; if (z <= 0.25) alb = vec3(0.0256, 0.04, 0.0144); else if (z >= 0.52 && z <= 0.72) alb = vec3(0.7396, 0.7056, 0.6084); }
    vec3 c = alb * vec3(unpackHalf2x16(gLit.x), unpackHalf2x16(gLit.y).x);
#ifdef NIGHT
    c = c * inside + (alb * vec3(1.0, 0.62, 0.30) * (uLamp * vPool * exp(-max(float(vW.z) - 1.6, 0.0) * 0.32) * smoothstep(-0.1, 0.9, float(vW.z))) + alb * boatRad(vW, fN) * uEmisK + emit * uEmisK) * wetDark(fN);
    o = vec4(mix(c, uFogCol * 1.15, vXF.y * beamClear(vW)), 1.0);
#else
    o = vec4(mix(c, uFogCol * 1.15, vXF.y), 1.0);
#endif
}
"""
    /** the same source with some of its switches on */
    fun with(src: String, vararg d: String) = src.replaceFirst("#version 300 es\n", "#version 300 es\n" + d.filter { it.isNotEmpty() }.joinToString("") { "#define $it\n" })
    val GENERIC_LOW_FS = """#version 300 es
precision mediump float;
$COMMON_LOW
in highp vec3 vW; in vec3 vN; in highp vec2 vUv; in highp vec4 vA;
uniform mediump sampler2D uAtlas; uniform mediump sampler2D uSign; uniform highp vec4 uSignRect;
uniform highp float uFadeDist;
uniform float uPaintOn; uniform vec4 uPaint[6]; uniform highp mat4 uBoatInv;
uniform float uRecolor; uniform vec4 uRecolorFrom[6];     // the player's taxi: these modelled materials take uPaint[i]
uniform float uCut; uniform highp mat4 uCutInv;     // the player's taxi: its cabin's side windows cut out (world -> boat)
uniform float uDither;     // LOD cross-fade: > 0 keep that fraction of pixels, < 0 the other ones, 0 all
out vec4 o;
void main() {
#ifndef OPAQUE
    if (vW.z < uClipZ) discard;
    if (uCut > 0.5) {
        // the side windows, outer glass and inner lining both: open, the glass panes are drawn over them
        highp vec3 L = (uCutInv * vec4(vW, 1.0)).xyz;
        if (uCut < 1.5) { if (L.x > -2.95 && L.x < 0.0 && L.z > 1.07 && L.z < 1.32 && abs(L.y) > 0.78) discard; }
        // the starter's modelled outboard taken off when the workshop fitted another (uCutInv: world -> its model units)
        else if (uCut < 2.5) { if (L.x < 0.0 && abs(L.y) < 0.42 && L.z > -0.9) discard; }
        // the outboard's modelled prop blades (uCutInv: world -> the outboard's units): a turning prop is drawn instead
        else if (L.x < -0.6 && L.x > -0.84 && L.z < -0.5 && L.z > -0.9 && length(vec2(L.y, L.z + 0.69)) > 0.055) discard;
    }
    if (uDither != 0.0) {
        float bd = fract(dot(floor(gl_FragCoord.xy), vec2(0.7548777, 0.5698403)));      // a fine, even pixel pattern
        if (uDither > 0.0 ? bd >= uDither : bd < -uDither) discard;
    }
    if (uFadeDist > 0.0) {
        float a = 1.0 - smoothstep(uFadeDist * 0.78, uFadeDist, length(vW.xy - uCam.xy));
        if (hash11(dot(floor(gl_FragCoord.xy), vec2(1.0, 57.0))) > a) discard;
    }
#endif
    vec3 n = normalize(vN);
    if (!gl_FrontFacing) n = -n;
    vec4 A = vA;
#ifndef OPAQUE
    if (uPaintOn > 0.5 && vA.x < 0.0) {
        vec3 c = vA.yzw; int slot = -1;
        if (all(lessThan(abs(c - vec3(1.0, 0.0, 1.0)), vec3(0.002)))) slot = 0;
        else if (all(lessThan(abs(c - vec3(0.0, 1.0, 1.0)), vec3(0.002)))) slot = 1;
        else if (all(lessThan(abs(c - vec3(1.0, 1.0, 0.0)), vec3(0.002)))) slot = 2;
        else if (all(lessThan(abs(c - vec3(0.0, 0.0, 1.0)), vec3(0.002)))) slot = 3;
        else if (all(lessThan(abs(c - vec3(1.0, 0.0, 0.0)), vec3(0.002)))) slot = 4;
        else if (all(lessThan(abs(c - vec3(0.0, 1.0, 0.0)), vec3(0.002)))) slot = 5;
        if (slot >= 0) A = uPaint[slot];
        else if (uRecolor > 0.5) {
            for (int i = 0; i < 6; i++) if (abs(vA.x - uRecolorFrom[i].x) < 0.02 && all(lessThan(abs(vA.yzw - uRecolorFrom[i].yzw), vec3(0.007)))) { A = uPaint[i]; break; }
            if (A.x > 9000.0) discard;      // the player's cabin windows: cut away, the glass panes are drawn over them
        }
    }
#endif
    // a decal of the boat's own sheet (render/BoatLook): alpha-tested, then a flat colour like the hull
#ifndef OPAQUE
    if (A.x > 249.5 && A.x < 260.5) { vec4 dc = texture(uAtlas, vUv); if (dc.a < 0.5) discard; A = vec4(-1.5, dc.rgb); }
#endif
    float m = A.x;
    vec3 alb;
    if (m > 299.5) alb = lin(texture(uSign, uSignRect.xy + vec2(clamp(fract(vUv.x * 0.9999), 0.004, 0.996), clamp(vUv.y, 0.04, 0.96)) * uSignRect.zw).rgb);
    else if (m > 199.5) alb = lin(texture(uAtlas, vUv).rgb) * (m > 261.5 ? A.yzw : vec3(1.0));   // 262 + layer: the bridges' kit, its sheet times its own shade
    else if (m >= 0.0) {
        // one planar read along the dominant axis instead of three (triplanar) + three normal maps
        vec3 an = abs(n);
        highp vec3 wp = vW;
        // a boat's planks belong to the boat (uBoatInv: world -> boat): in the city's own coordinates they slid along it as it went
        if (uBoatInv[3][3] > 0.5) { wp = (uBoatInv * vec4(vW, 1.0)).xyz; an = abs((uBoatInv * vec4(n, 0.0)).xyz); }
        highp vec2 q = an.z > max(an.x, an.y) ? wp.xy : (an.x > an.y ? wp.yz : wp.xz);
        // west hero decks/roads were authored in trachyte (layer 25), whose alternating slabs read
        // as a checkerboard at quay scale: same tint family on the fine grain of layer 5, 5 m repeat
        bool westAsphalt = m > 24.5 && m < 25.5 && vW.x < -1400.0;
        vec4 a = texture(uAlb, vec3(q / (westAsphalt ? 5.0 : 2.2), westAsphalt ? 5.0 : m));
        alb = mix(lin(a.rgb) * A.yzw, A.yzw * (westAsphalt ? 0.28 : 1.0) * a.rgb * 2.0, a.a);
    } else alb = A.yzw;
#ifndef OPAQUE
    if (uPaintOn > 0.5 && vUv.x < -6.5) alb *= vUv.y;      // the boats' own shade, worked out when they are made (tools/boats)
#endif
    float wet = clamp((0.5 - vW.z) / 0.55, 0.0, 1.0);
    alb = mix(alb, alb * vec3(0.35, 0.45, 0.36), wet);
#ifndef DAY
    // the glass of the street lamps (core/CityMesher) shines after dark
    bool bulb = A.x < 0.0 && abs(A.x + 1.6) < 0.01 && all(lessThan(abs(A.yzw - vec3(0.9, 0.85, 0.6)), vec3(0.01)));
    vec3 glow = m >= 0.0 ? lampGlow(alb, vW, 0.16) + alb * boatRad(vW, n) * uEmisK : vec3(0.0);
    // flat codes that wake up after dark (tools/blender/jobs/police_stations.py): -2.0..-2.5 a window with a light behind it,
    // below -2.5 a sign or a lamp in its own colour, the stronger the lower
    if (m < -1.995) glow += (m > -2.505 ? vec3(0.95, 0.66, 0.36) * (0.55 + 0.5 * hash11(floor(vW.z * 0.4) * 3.1 + floor((vW.x + vW.y) * 0.35))) : A.yzw * (0.7 - (m + 2.5) * 5.0)) * (uLamp * 1.8);
#else
    vec3 glow = vec3(0.0); const bool bulb = false;
#endif
    if (m > -0.99 && m < -0.01) glow += A.yzw * 1.4;        // a boat's own lights (render/BoatLook: nav lights, LEDs)
    // bulb glass only: approach/arch lighting stays readable through rain fog at distance
    // (scoped: exact bulb encoding, night uLamp only; global fog unchanged, 45% fogged at full fog)
    vec3 bulbGlow = bulb && m < 0.0 ? vec3(1.0, 0.70, 0.36) * (uLamp * 3.0) * (1.0 - 0.45 * fogLowF(vW)) : vec3(0.0);
    o = vec4(fogDone((lightLowC(alb, n, 1.0, cloudShade(vW)) + glow) * wetDark(n), vW) + bulbGlow, 1.0);
}
"""
    val GROUND_LOW_FS = """#version 300 es
precision mediump float;
$COMMON_LOW
in highp vec3 vW; in highp vec2 vL;
uniform mediump sampler2D uMask; uniform mediump sampler2D uClass; uniform float uMarshPass; uniform float uGrassR;
out vec4 o;
void main() {
    if (vW.z < uClipZ) discard;
    vec2 uv = (vL + 1.0) / 258.0;
    vec3 mk = texture(uMask, uv).rgb;
    float cov = uMarshPass > 0.5 ? mk.g : mk.r;
    if (cov < 0.5) discard;
    if (uMarshPass > 0.5 && distance(vW.xy, uCam.xy) < uGrassR) discard;
    float c = texture(uClass, uv).r * 255.0;
    if (uMarshPass > 0.5 && c > 3.5) discard;   // marsh never blankets west aprons/ballast (QA2 Semplice throat)
    // west classes: 4 asphalt, 5 concrete, 6 ballast, 7 parking (core/WestOverlay). Asphalt and
    // concrete share the fine neutral grain of layer 5 at a 5 m repeat with close tones: the old
    // trachyte-checker / pale-marble pairing read as a light-grey checkerboard from the boat.
    bool west = uMarshPass < 0.5 && c > 3.5 && !(c > 5.5 && c < 6.5);
    float layer = uMarshPass > 0.5 ? 29.0 : (c > 1.5 && c < 2.5 ? 29.0 : (west ? 5.0 : (c > 2.5 ? 30.0 : 22.0)));
    vec3 tint = uMarshPass > 0.5 ? vec3(0.62, 0.58, 0.40)
        : (c > 3.5 && c < 4.5 ? vec3(0.096, 0.096, 0.102) : (c > 4.5 && c < 5.5 ? vec3(0.145, 0.140, 0.128)
        : (c > 5.5 && c < 6.5 ? vec3(0.34, 0.20, 0.12) : (c > 7.5 ? vec3(0.30, 0.27, 0.20) : (c > 6.5 ? vec3(0.112, 0.112, 0.116) : (c > 2.5 ? vec3(1.2, 1.08, 0.82) : vec3(1.0)))))));
    vec4 a = texture(uAlb, vec3(vW.xy / (west ? 5.0 : 2.6), layer));
    vec3 alb = mix(lin(a.rgb) * tint, tint * a.rgb * 2.0, a.a);
    if (west) {
        alb *= 0.94 + 0.12 * a.r;                                        // grain weathering, no slab checker
        if (c > 4.5 && c < 5.5) {                                       // concrete joints: 12 m, barely there
            vec2 j = abs(fract(vW.xy / 12.0) - 0.5) * 12.0;
            alb *= 1.0 - 0.05 * smoothstep(0.09, 0.03, min(j.x, j.y));
        }
        if (c > 7.5) {                                                   // fondamenta masegni joints 3.2 m + darker bands
            vec2 j = abs(fract(vW.xy / 3.2) - 0.5) * 3.2;
            alb *= 1.0 - 0.22 * smoothstep(0.10, 0.03, min(j.x, j.y));
            alb *= 0.92 + 0.16 * hash21(floor(vW.xy / 3.2));
        }
    }
    if (c > 5.5 && c < 6.5) {   // ballast: rusty-orange crushed stone with speckle (Santa Lucia)
        alb = mix(alb, vec3(dot(alb, vec3(0.333))), 0.35) * 0.92;
        alb *= 0.72 + 0.55 * hash21(floor(vW.xy * 5.5)) + 0.25 * hash21(floor(vW.xy * 23.0));
    }
    if (uMarshPass < 0.5 && c > 1.5 && c < 3.5 && vW.x < -1400.0)
        alb = mix(alb, vec3(dot(alb, vec3(0.333))) * vec3(0.42, 0.62, 0.34), 0.80);   // west lawns: deep olive, not pale neon
    if (uMarshPass < 0.5 && c < 1.5) {      // blocks of many ages, and the quays' edge of white Istrian stone (GROUND_FS)
        alb *= 0.80 + 0.40 * hash21(floor(vW.xy * vec2(0.76923, 1.53846)) + 7.0);
        alb = mix(alb, vec3(0.50, 0.46, 0.38) * (0.7 + 0.6 * a.r), smoothstep(0.80, 0.76, cov));
    }
    // the rain on flat stone: darker, and one cheap glance of the sky, stronger the lower you look; after dark the nearest lamp's too
    vec3 shine = vec3(0.0); float wk = uWet * uWetK;
    if (wk > 0.004 && uMarshPass < 0.5 && (c < 1.5 || c > 3.5) && !(c > 5.5 && c < 6.5)) {
        highp vec3 e = uCam - vW; float x = 1.0 - float(e.z * inversesqrt(dot(e, e))); x = clamp(x, 0.0, 1.0); x *= x; float x4 = x * x;
        alb *= 1.0 - 0.36 * wk; shine = mix(uFogCol, uSkyZenith, 0.35) * (wk * (0.02 + 0.17 * x4 * x) * (0.55 + 0.9 * a.g));
#ifndef DAY
        if (uLamp > 0.0 && e.z > 0.25) { highp vec2 at = uv - e.xy * (3.6 / 258.0 / e.z);
            if (min(at.x, at.y) > 0.003 && max(at.x, at.y) < 0.993) { float b = texture(uMask, at).b;
                // the pool is (1 - r2 / 30) squared: two more reads tell how far to the side the lamp is, and the glow becomes a streak
                if (b > 0.01) { vec2 r2 = 5.4772 * (sqrt(vec2(texture(uMask, at + vec2(1.0 / 258.0, 0.0)).b, texture(uMask, at + vec2(0.0, 1.0 / 258.0)).b)) - sqrt(b)) * 5.4772 + 1.0; vec2 dr = vec2(e.xy * inversesqrt(dot(e.xy, e.xy)));
                    float side = r2.x * dr.y - r2.y * dr.x; side = 1.0 / (1.0 + 1.1 * side * side); shine += vec3(1.0, 0.62, 0.30) * (uLamp * wk * smoothstep(0.0, 0.7, b) * side * side * (0.08 + 1.5 * x4)); } } }
#endif
    } else alb *= 1.0 - 0.2 * uWet;
    o = vec4(fogDone(lightLowC(alb, vec3(0.0, 0.0, 1.0), 0.95, cloudShade(vW)) + shine + (uMarshPass < 0.5 ? lampGlow(alb, vW, 0.32) + alb * boatRad(vW, vec3(0.0, 0.0, 1.0)) * uEmisK + vec3(1.0, 0.59, 0.24) * uLamp * mk.b * (alb + vec3(0.18 - 0.11 * wk)) * 2.4 : vec3(0.0)), vW), 1.0);
}
"""
    const val SKY_LOW_FS = """#version 300 es
precision mediump float;
in highp vec2 vP;
uniform highp mat4 uInvVP; uniform vec3 uSunDir; uniform vec3 uFogCol; uniform vec3 uSkyZenith; uniform vec3 uSunCol; uniform float uMirrorSky;
uniform highp float uTime; uniform float uCloudCover; uniform float uHazeH; uniform highp vec2 uCloudQ;
out vec4 o;
uniform vec3 uDithS;       // the scene's own steps: added (8 bits) or in proportion (packed float) - see GameRenderer.drawSky
uniform float uDithP;
vec3 skyDith(vec3 c) { highp float r = fract(52.9829189 * fract(dot(gl_FragCoord.xy + 17.0, vec2(0.06711056, 0.00583715)))); return max(c + (float(r) - 0.5) * uDithS * mix(vec3(1.0), c, uDithP), vec3(0.0)); }
float h21(highp vec2 p) { highp vec3 p3 = fract(vec3(p.xyx) * .1031); p3 += dot(p3, p3.yzx + 33.33); return fract((p3.x + p3.y) * p3.z); }
float vn(highp vec2 p) { highp vec2 i = floor(p); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
    return mix(mix(h21(i), h21(i + vec2(1, 0)), f.x), mix(h21(i + vec2(0, 1)), h21(i + vec2(1, 1)), f.x), f.y); }
void main() {
    highp vec4 a = uInvVP * vec4(vP, -1.0, 1.0); highp vec4 b = uInvVP * vec4(vP, 1.0, 1.0);
    vec3 d = normalize(b.xyz / b.w - a.xyz / a.w);
    if (uMirrorSky > 0.5) d.z = -d.z;
    float h = clamp(d.z, -0.2, 1.0);
    vec3 col = mix(uFogCol * 1.15, uSkyZenith, sqrt(max(h, 0.0)));
    float s = max(dot(d, uSunDir), 0.0); float s2 = s * s; float s8 = s2 * s2; s8 *= s8;
    col += uSunCol * (smoothstep(0.9993, 0.9997, s) * 20.0 + s8 * s8 * 0.25);
    if (d.z > 0.02) {
        highp vec2 q = d.xy / d.z * 1.6 + uCloudQ;
        float c = vn(q) * 0.65 + vn(q * 2.3 + 5.0) * 0.35;
        float den = smoothstep(0.55 - uCloudCover * 0.2, 0.85, c) * smoothstep(0.02, 0.25, d.z);
        col = mix(col, uSunCol * 0.3 + uSkyZenith * 0.8 + uFogCol * 0.35, den * 0.85);
    }
    col = mix(col, uFogCol * 1.15, (1.0 - smoothstep(0.0, max(uHazeH, 0.005), h)) * 0.95);
    o = vec4(skyDith(col), 1.0);
}
"""

    // ---- the sky, the water and the final picture of "Semplice", for the pixel's sake (counted with tools/bench/mali)
    /** the ray of a pixel runs evenly over the screen: worked out at the triangle's corners, not with two matrices a pixel */
    const val SKY_FAST_VS = """#version 300 es
layout(location=0) in vec2 aPos;
uniform highp mat4 uInvVP; uniform float uMirrorSky; out highp vec3 vD;
void main() {
    vec4 a = uInvVP * vec4(aPos, -1.0, 1.0); vec4 b = uInvVP * vec4(aPos, 1.0, 1.0); vD = b.xyz / b.w - a.xyz / a.w; if (uMirrorSky > 0.5) vD.z = -vD.z;
    gl_Position = vec4(aPos, 0.99999, 1.0);
}
"""
    const val SKY_FAST_FS = """#version 300 es
precision mediump float;
in highp vec3 vD; uniform vec3 uSunDir; uniform vec3 uFogCol; uniform vec3 uSkyZenith; uniform vec3 uSunCol;
uniform highp float uTime; uniform float uCloudCover; uniform float uHazeH; uniform highp vec2 uCloudQ; uniform mediump sampler2D uNoise;
out vec4 o;
uniform vec3 uDithS;       // the scene's own steps: added (8 bits) or in proportion (packed float) - see GameRenderer.drawSky
uniform float uDithP;
vec3 skyDith(vec3 c) { highp float r = fract(52.9829189 * fract(dot(gl_FragCoord.xy + 17.0, vec2(0.06711056, 0.00583715)))); return max(c + (float(r) - 0.5) * uDithS * mix(vec3(1.0), c, uDithP), vec3(0.0)); }
void main() {
    highp vec3 dh = vD * inversesqrt(dot(vD, vD)); vec3 d = dh;
    vec3 fog = uFogCol * 1.15; vec3 col = mix(fog, uSkyZenith, sqrt(clamp(d.z, 0.0, 1.0)));
    highp float s = max(dot(dh, uSunDir), 0.0); float s4 = float(s * s); s4 *= s4; float s16 = s4 * s4; s16 *= s16;
    // the disc by the angle's tangent, straight from the ray: a cosine this close to 1 is all rounding where 1/sqrt is only roughly right
    highp vec3 cr = cross(vD, uSunDir); highp float al = dot(vD, uSunDir); float disc = al > 0.0 ? float(1.0 - smoothstep(0.00060, 0.00140, dot(cr, cr) / (al * al))) : 0.0;
    col += uSunCol * (disc * 20.0 + s16 * 0.25);
    if (d.z > 0.02) {
        highp vec2 q = (dh.xy / dh.z * 1.6 + uCloudQ) / 64.0;
        float c = texture(uNoise, q).g * 0.65 + texture(uNoise, q * 2.3 + 0.078).g * 0.35;                // the value noise, baked (render/NoiseTex)
        float den = smoothstep(0.55 - uCloudCover * 0.2, 0.85, c) * smoothstep(0.02, 0.25, d.z);
        col = mix(col, uSunCol * 0.3 + uSkyZenith * 0.8 + uFogCol * 0.35, den * 0.85);
    }
    o = vec4(skyDith(mix(col, fog, (1.0 - smoothstep(0.0, max(uHazeH, 0.005), d.z)) * 0.95)), 1.0);
}
"""
    /** by day: the picture of WATER_FLAT_FS. What is one colour for the whole sheet comes from the CPU (uDeep, uShallow, uSkyR, uFoam),
     *  the way to the eye is measured once, and the wake's foam is only worked out where there is a wake */
    val WATER_FAST_FS = """#version 300 es
precision mediump float;
in highp vec3 vW; in mediump vec4 vField; in mediump float vBroadWake; in mediump float vWakeCrown; in highp vec3 vMirrorClip;
uniform vec3 uSunDir; uniform vec3 uSunCol; uniform vec3 uFogCol; uniform float uWet; uniform highp vec3 uCam; uniform highp float uTime;
uniform highp float uFogDens; uniform highp float uFogStart; uniform highp float uFogEnd;
uniform vec3 uDeep; uniform vec3 uShallow; uniform vec3 uSkyR; uniform vec3 uFoam;
uniform sampler2D uWaterN; uniform float uWaveAmp; uniform sampler2D uRefl; uniform float uReflOn; uniform highp vec4 uPropC; uniform float uRain;
out vec4 o;
void main() {
    highp vec2 p = vW.xy;
    vec2 r1 = texture(uWaterN, p * 0.028 + uTime * vec2(0.011, 0.006)).rg - 0.5;
    vec2 r2 = texture(uWaterN, p * 0.083 + uTime * vec2(-0.017, 0.013)).rg - 0.5;
    vec2 r = r1 * 0.65 + r2 * 0.45; float amp = (0.6 + uWaveAmp * 6.0) * 0.9; vec2 slope = vec2(0.0); float steep = 0.0;
    bool wake = abs(vField.x) + abs(vField.y) + abs(vField.z) + vField.w + vWakeCrown > 0.004;
    if (wake) { steep = length(vField.xy); amp *= 1.0 - 0.5 * max(vBroadWake * smoothstep(0.012, 0.085, steep), smoothstep(0.04, 0.27, steep)); slope = vField.xy * (1.16 + 0.62 * vBroadWake); }
    vec3 n = normalize(vec3(-r * amp - slope, 1.0));
    highp vec3 e = uCam - vW; highp float d2 = dot(e, e); highp float id = inversesqrt(d2); vec3 v = vec3(e * id); highp float d = d2 * id;
    float fx = clamp(1.0 - max(dot(v, n), 0.0), 0.0, 1.0); float f4 = fx * fx; f4 *= f4;
    vec3 col = mix(uDeep, uShallow, clamp(0.45 + (r.x + r.y) * 0.7, 0.0, 1.0));
    vec3 refl = uSkyR;
    if (uReflOn > 0.5) {
        highp vec2 uv = 0.5 + 0.5 * vMirrorClip.xy / max(vMirrorClip.z, 0.001) + r * vec2(0.010, 0.022) + n.xy * 0.035; float st = (0.006 + 0.010 * fx) * (1.0 + 1.8 * uRain);      // in the rain the mirror goes soft
        vec3 m = texture(uRefl, uv).rgb * 0.4 + (texture(uRefl, uv + vec2(0.0, st)).rgb + texture(uRefl, uv - vec2(0.0, st)).rgb) * 0.3;
        refl = mix(uSkyR, m, 0.85 - 0.15 * uRain);
    }
    col = mix(col, refl, min(0.125 + 0.55 * f4, 0.45));
    float hn = max(dot(n, normalize(uSunDir + v)), 0.0);
    if (hn > 0.7) { float s = hn * hn; s *= hn; s *= s; float s6 = s; s *= s; float s30 = s * s * s6; float s90 = s30 * s30 * s30; col += uSunCol * ((s90 * s90 * 2.5 + s30 * 0.08) * max(uSunDir.z, 0.0)); }
    float foam = 0.0;
    if (wake) {
        float lace = smoothstep(-0.08, 0.35, r2.x * 0.68 + r2.y * 0.32); float hz = vField.z;
        col *= 1.0 - 0.15 * smoothstep(0.085, 0.40, -hz);
        float crown = smoothstep(0.045, 0.31, vWakeCrown) * smoothstep(0.025, 0.19, hz) * (1.0 - smoothstep(0.11, 0.43, vField.w));
        col += uFoam * (0.075 * vBroadWake * smoothstep(0.018, 0.165, hz) + 0.074 * crown);
        float breaking = max(0.63 * smoothstep(0.048, 0.24, hz) * smoothstep(0.050, 0.26, steep), 0.62 * crown);
        float air = max(smoothstep(0.025, 0.68, vField.w), 0.39 * smoothstep(0.009, 0.18, vField.w));
        foam = breaking * (0.064 + 0.34 * lace) + air * (0.22 + 0.32 * lace); col = mix(col, uFoam * (0.72 + 0.12 * air), foam);
    }
    float f = 1.0 - exp(float(-d * uFogDens * 1.05)); float g = clamp(float((d - uFogStart) / max(uFogEnd - uFogStart, 1.0)), 0.0, 1.0); f = max(f, g * g * (3.0 - 2.0 * g));
    float al = 1.0; if (uPropC.w > 0.0) al = 1.0 - (1.0 - smoothstep(0.25, 0.85, float(length(p - uPropC.xy)))) * 0.68 * (1.0 - foam);
    o = vec4(mix(col * (1.0 - 0.2 * uWet), uFogCol * 1.15, f), al);
}
"""
    /** the final pass over an 8-bit scene (Semplice) with nothing special going on: MOBILE_FS in half precision, without the hunt for
     *  broken values (an 8-bit picture can't hold any), without bloom, scanner, wreck */
    const val MOBILE_LDR_FS = """#version 300 es
precision mediump float;
in highp vec2 vUv; uniform sampler2D uScene; uniform highp vec2 uTexel; uniform float uExposure; uniform float uSharpen; uniform float uBlack;
uniform vec3 uGradeGain; uniform vec3 uGradeLift; uniform float uGradeSat;
out vec4 o;
uniform float uDith;       // half a step of the screen's 256 up or down, a different one at each pixel: no bands in dark skies and fog (0: off)
float dith() { highp float r = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))); return (float(r) - 0.5) * uDith; }
void main() {
    vec3 c = texture(uScene, vUv).rgb;
    vec3 avg = (texture(uScene, vUv + uTexel * vec2(0.0, -1.0)).rgb + texture(uScene, vUv + uTexel * vec2(-0.8660254, 0.5)).rgb + texture(uScene, vUv + uTexel * vec2(0.8660254, 0.5)).rgb) * 0.33333;
    const vec3 L = vec3(0.299, 0.587, 0.114); vec3 dc = c - avg;
    float w = mix(uSharpen, -0.18, smoothstep(0.045, 0.19, abs(dot(dc, L)) / (1.0 + dot(c + avg, L))));
    vec3 x = max(vec3(0.0), c + w * dc) * uExposure;
    vec3 col = clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
    col = mix(vec3(dot(col, L)), col, 1.08 + uGradeSat);
    col = col * (vec3(1.02, 1.0, 0.97) * (1.0 + uGradeGain) - uGradeLift) + uGradeLift;
    vec2 vc = vec2(vUv) - 0.5; col *= (1.0 - dot(vc, vc) * 0.35) * (1.0 - uBlack);
    o = vec4(pow(clamp(col, 0.0, 1.0), vec3(1.0 / 2.2)) + dith(), 1.0);
}
"""
    const val STD_VS = """#version 300 es
layout(location=0) in vec3 aPos; layout(location=1) in vec3 aNrm; layout(location=2) in vec2 aUv; layout(location=3) in vec4 aAttr;
uniform mat4 uVP; uniform mat4 uModel; uniform mat4 uMirror;
uniform vec2 uRailWind;
uniform vec4 uTilt;      // the player's outboard: pivot x, pivot z, angle, 2 + the steering (only while the player's boat is drawn)
out vec3 vW; out vec3 vN; out vec2 vUv; out vec4 vA;
void main() {
    vec3 ap = aPos; vec3 an = aNrm;
    if (uTilt.w > 0.5 && ap.x < uTilt.x && abs(ap.y) < 0.36) {
        // the motor swings up about its tilt tube with the trim, like a real outboard
        float c = cos(uTilt.z), s = sin(uTilt.z);
        vec2 d = ap.xz - uTilt.xy;
        ap.xz = uTilt.xy + vec2(d.x * c + d.y * s, -d.x * s + d.y * c);
        an.xz = vec2(an.x * c + an.z * s, -an.x * s + an.z * c);
        // and it steers about its swivel (w = 2 + how far)
        float y = uTilt.w - 2.0; if (abs(y) < 0.9) { float cy = cos(y), sy = sin(y); vec2 q = ap.xy - vec2(uTilt.x - 0.06, 0.0); ap.xy = vec2(uTilt.x - 0.06, 0.0) + vec2(q.x * cy - q.y * sy, q.x * sy + q.y * cy); an.xy = vec2(an.x * cy - an.y * sy, an.x * sy + an.y * cy); }
    }
    if (aUv.y == -987.0) ap.xy += uRailWind * aUv.x;
    vec4 w = uModel * vec4(ap, 1.0); vW = w.xyz; vN = mat3(uModel) * an; vUv = aUv; vA = aAttr;
    gl_Position = uVP * uMirror * w;
}
"""

    // ------------------------------------------------------------------ generic (props, bridges, piers, landmarks, boat)
    val GENERIC_FS = """#version 300 es
precision highp float;
$COMMON
in vec3 vW; in vec3 vN; in vec2 vUv; in vec4 vA;
uniform sampler2D uAtlas; uniform sampler2D uSign; uniform vec4 uSignRect;
uniform float uFadeDist;     // > 0: dissolve out (dithered) towards this distance - vegetation and close-up detail
uniform float uPaintOn; uniform vec4 uPaint[6]; uniform highp mat4 uBoatInv;
uniform float uRecolor; uniform vec4 uRecolorFrom[6];     // the player's taxi: these modelled materials take uPaint[i]
uniform float uCut; uniform highp mat4 uCutInv;     // the player's taxi: its cabin's side windows cut out (world -> boat)
uniform float uDither;     // LOD cross-fade: > 0 keep that fraction of pixels, < 0 the other ones, 0 all
// the player's boat's damage, per pixel: up to 8 marks in the boat's own coordinates (uDentInv: world -> boat).
// uDent: centre xyz, crumple radius; uDentB: depth, seed, scratch length, scratch direction (+1 / -1 along x)
uniform int uDentN; uniform vec4 uDent[8]; uniform vec4 uDentB[8]; uniform mat4 uDentInv;
out vec4 o;
void main() {
#ifndef OPAQUE
    if (vW.z < uClipZ) discard;
    if (uCut > 0.5) {
        // the side windows, outer glass and inner lining both: open, the glass panes are drawn over them
        highp vec3 L = (uCutInv * vec4(vW, 1.0)).xyz;
        if (uCut < 1.5) { if (L.x > -2.95 && L.x < 0.0 && L.z > 1.07 && L.z < 1.32 && abs(L.y) > 0.78) discard; }
        // the starter's modelled outboard taken off when the workshop fitted another (uCutInv: world -> its model units)
        else if (uCut < 2.5) { if (L.x < 0.0 && abs(L.y) < 0.42 && L.z > -0.9) discard; }
        // the outboard's modelled prop blades (uCutInv: world -> the outboard's units): a turning prop is drawn instead
        else if (L.x < -0.6 && L.x > -0.84 && L.z < -0.5 && L.z > -0.9 && length(vec2(L.y, L.z + 0.69)) > 0.055) discard;
    }
    if (uDither != 0.0) {
        float bd = fract(dot(floor(gl_FragCoord.xy), vec2(0.7548777, 0.5698403)));      // a fine, even pixel pattern
        if (uDither > 0.0 ? bd >= uDither : bd < -uDither) discard;
    }
    if (uFadeDist > 0.0) {
        float a = 1.0 - smoothstep(uFadeDist * 0.78, uFadeDist, length(vW.xy - uCam.xy));
        if (hash21(floor(gl_FragCoord.xy)) > a) discard;
    }
#endif
    vec3 n = normalize(vN);
    if (!gl_FrontFacing) n = -n;
    // moored boats: plain-colour vertices in one of six marker colours take the variant's paint (render/MooredBoats)
    vec4 A = vA;
    if (uPaintOn > 0.5 && vA.x < 0.0) {
        vec3 c = vA.yzw;
        int slot = -1;
        if (all(lessThan(abs(c - vec3(1.0, 0.0, 1.0)), vec3(0.002)))) slot = 0;
        else if (all(lessThan(abs(c - vec3(0.0, 1.0, 1.0)), vec3(0.002)))) slot = 1;
        else if (all(lessThan(abs(c - vec3(1.0, 1.0, 0.0)), vec3(0.002)))) slot = 2;
        else if (all(lessThan(abs(c - vec3(0.0, 0.0, 1.0)), vec3(0.002)))) slot = 3;
        else if (all(lessThan(abs(c - vec3(1.0, 0.0, 0.0)), vec3(0.002)))) slot = 4;
        else if (all(lessThan(abs(c - vec3(0.0, 1.0, 0.0)), vec3(0.002)))) slot = 5;
        if (slot >= 0) A = uPaint[slot];
        else if (uRecolor > 0.5) {
            for (int i = 0; i < 6; i++) if (abs(vA.x - uRecolorFrom[i].x) < 0.02 && all(lessThan(abs(vA.yzw - uRecolorFrom[i].yzw), vec3(0.007)))) { A = uPaint[i]; break; }
#ifndef OPAQUE
            if (A.x > 9000.0) discard;      // the player's cabin windows: cut away, the glass panes are drawn over them
#endif
        }
    }
#ifndef OPAQUE
    if (A.x > 249.5 && A.x < 260.5) { vec4 dc = texture(uAtlas, vUv); if (dc.a < 0.5) discard; A = vec4(-1.5, dc.rgb); }
#endif
    float m = A.x;
    vec3 alb; float rough; float f0 = 0.04; float keep = 0.6, least = 0.08; vec3 ng = n;
    if (m >= 0.0) {
        // m >= 200: hand-built landmark - albedo (with baked weathering/AO) from its own atlas,
        // micro normal + roughness from texture layer (m - 200)
        bool sign = m > 299.5;
        bool atlas = m > 199.5 && !sign; bool kit = atlas && m > 261.5;      // 262 + layer: the bridges' kit (tools/bridges), its sheet times its own shade
        float layer = sign ? m - 300.0 : (kit ? m - 262.0 : atlas ? m - 200.0 : m);
        bool glass = layer > 33.5;                 // landmark glazing: smooth, glossy
        if (glass) layer = 33.0;
        keep = atlas || (layer > 14.5 && layer < 17.5) || (layer > 21.5 && layer < 25.5) ? 0.34 : (layer < 14.5 ? 0.65 : (layer > 28.5 && layer < 30.5 ? 0.9 : 0.55)); least = 0.14;
        // west hero decks/roads in trachyte (layer 25) read as alternating checker slabs from the
        // boat: fine neutral grain (layer 5) at a 5 m repeat instead, tint scaled to asphalt
        bool westAsphalt = !atlas && !sign && layer > 24.5 && layer < 25.5 && vW.x < -1400.0;
        vec3 tintG = A.yzw * (westAsphalt ? 0.28 : 1.0);
        if (westAsphalt) layer = 5.0;
        float s = westAsphalt ? 0.2 : 1.0 / layerScale(layer);
        highp vec3 wp = vW; vec3 wn = n;
        if (uBoatInv[3][3] > 0.5) { wp = (uBoatInv * vec4(vW, 1.0)).xyz; wn = (uBoatInv * vec4(n, 0.0)).xyz; }      // a boat's planks belong to the boat
        vec3 w = pow(abs(wn), vec3(4.0)); w /= (w.x + w.y + w.z);
        vec3 nx, ny, nz;
        vec4 ax = matSample(wp.yz * s, layer, tintG, nx);
        vec4 ay = matSample(wp.xz * s, layer, tintG, ny);
        vec4 az = matSample(wp.xy * s, layer, tintG, nz);
        vec4 a = ax * w.x + ay * w.y + az * w.z;
        alb = a.rgb; rough = a.a;

        vec3 tn = normalize(vec3(nx.xy * w.x + ny.xy * w.y + nz.xy * w.z, 1.0));
        if (sign) { alb = linT(texture(uSign, uSignRect.xy + vec2(clamp(fract(vUv.x * 0.9999), 0.004, 0.996), clamp(vUv.y, 0.04, 0.96)) * uSignRect.zw).rgb); rough = 0.6; tn = vec3(0.0, 0.0, 1.0); }
        if (atlas) {
            // baked albedo, modulated by the detail layer's own light/dark pattern (bricks, veining, grain) at close range
            vec3 avg = linT(textureLod(uAlb, vec3(0.5, 0.5, layer), 9.0).rgb);
            float dl = dot(a.rgb, vec3(0.3, 0.55, 0.15)) / max(dot(avg, vec3(0.3, 0.55, 0.15)), 0.02);
            bool tintLayer = layer < 5.5 || (layer > 31.5 && layer < 32.5);
            float detail = tintLayer ? 1.0 : clamp(mix(1.0, dl, 0.55), 0.6, 1.4);
            alb = linT(texture(uAtlas, vUv).rgb) * detail * (kit ? A.yzw : vec3(1.0));
            tn = normalize(mix(vec3(0.0, 0.0, 1.0), tn, 0.4));
            rough = max(rough, 0.72);              // weathered stone, brick, lead: matte
            if (glass) { rough = 0.07; f0 = 0.05; tn = vec3(0.0, 0.0, 1.0); }
        }
        vec3 t = abs(n.z) > 0.9 ? vec3(1, 0, 0) : normalize(vec3(-n.y, n.x, 0.0));
        n = perturb(n, t, cross(n, t), tn, 0.8);
    } else {
        alb = A.yzw; float gloss = -m - 1.0; rough = mix(0.85, 0.12, clamp(gloss, 0.0, 1.0)); f0 = gloss > 0.6 ? 0.08 : 0.04;
        alb *= 0.93 + 0.14 * noise(vW.xy * 3.1 + vW.z * 2.7);
        if (uDentN > 0) {
            vec3 op = (uDentInv * vec4(vW, 1.0)).xyz;
            float h = 0.0; float hollow = 0.0; float scr = 0.0;
            for (int i = 0; i < 8; i++) {
                if (i >= uDentN) break;
                vec4 D = uDent[i]; vec4 B = uDentB[i];
                vec3 q = op - D.xyz;
                // the crumple: a hollow folded into creases across the blow
                float d = length(vec3(q.x, q.y, q.z * 1.3));
                if (d < D.w) {
                    float f = 1.0 - d / D.w; float bowl = f * f * (3.0 - 2.0 * f);
                    // accordion folds (sharp creases, a little warped), like a hull pushed in along its length
                    float warp = (noise(vec2(q.x * 6.0 + B.y, q.z * 6.0)) - 0.5) * 0.096;
                    float fold = 0.5 - abs(sin((q.x + q.z * 0.35 + warp) * 22.0 + B.y));
                    h -= B.x * (bowl + 0.45 * fold * f);
                    hollow = max(hollow, bowl);
                }
                // the scrape: fine scratches through the paint, running along the hull from the blow, fading out
                float along = q.x * B.w;
                if (along > -0.04 && along < B.z && abs(q.y) < 0.9) {
                    float t = clamp(along / B.z, 0.0, 1.0);
                    float zz = q.z - along * 0.05 * sin(B.y);
                    float band = 0.12 * (1.0 - 0.55 * t) + 0.02;
                    if (abs(zz) < band) {
                        float k = zz * 70.0 + (noise(vec2(op.x * 5.0, B.y)) - 0.5) * 2.5;
                        float li = floor(k);
                        float line = 1.0 - smoothstep(0.06, 0.2, abs(fract(k) - 0.5));
                        line *= step(0.4, hash21(vec2(li, B.y)));                                 // some lines missing
                        line *= smoothstep(0.25, 0.55, noise(vec2(op.x * 9.0, li * 3.1 + B.y)));     // broken along
                        scr = max(scr, line * (1.0 - t * t) * smoothstep(band, band * 0.5, abs(zz)));
                    }
                }
            }
            // through the paint: a dark primer grey on light paint, the pale gelcoat under dark or coloured paint
            float lum = dot(alb, vec3(0.3, 0.55, 0.15));
            alb = mix(alb, lum > 0.25 ? vec3(0.07, 0.068, 0.064) : vec3(0.55, 0.53, 0.5), scr * 0.9);
            rough = mix(rough, 0.85, max(scr, hollow * 0.6));
            alb *= 1.0 - 0.35 * hollow;
            // the creases lit per pixel (the height's slope turned into a normal; boat coordinates x0.85 (Boat.SCALE) = metres)
            vec3 dpx = dFdx(vW), dpy = dFdy(vW); float hx = dFdx(h) * 0.85, hy = dFdy(h) * 0.85;
            vec3 r1 = cross(dpy, n), r2 = cross(n, dpx); float det = dot(dpx, r1);
            if (abs(det) > 1e-12) n = normalize(abs(det) * n - sign(det) * (hx * r1 + hy * r2) * 1.6);
        }
    }
    if (uPaintOn > 0.5 && vUv.x < -6.5) alb *= vUv.y;      // the boats' own shade, worked out when they are made (tools/boats)
    soak(alb, rough, ng, vW, keep, least);
    float wet = smoothstep(0.5, -0.05, vW.z);
    alb = mix(alb, alb * vec3(0.35, 0.45, 0.36), wet); rough = mix(rough, 0.25, wet);
    float ao = mix(0.7, 1.0, smoothstep(0.0, 1.6, vW.z));
    // the glass of the street lamps (core/CityMesher) shines after dark
    bool bulb = A.x < 0.0 && abs(A.x + 1.6) < 0.01 && all(lessThan(abs(A.yzw - vec3(0.9, 0.85, 0.6)), vec3(0.01)));
    vec3 glow = m >= 0.0 ? lampGlow(alb, vW, 0.16) + alb * boatRad(vW, n) : vec3(0.0);
    // flat codes that wake up after dark (tools/blender/jobs/police_stations.py): -2.0..-2.5 a window with a light behind it,
    // below -2.5 a sign or a lamp in its own colour, the stronger the lower
    if (m < -1.995) glow += (m > -2.505 ? vec3(0.95, 0.66, 0.36) * (0.55 + 0.5 * hash11(floor(vW.z * 0.4) * 3.1 + floor((vW.x + vW.y) * 0.35))) : A.yzw * (0.7 - (m + 2.5) * 5.0)) * (uLamp * 1.8);
    if (m > -0.99 && m < -0.01) glow += A.yzw * 1.4;        // a boat's own lights (render/BoatLook: nav lights, LEDs)
    vec3 bulbGlow = (m < 0.0 && bulb) ? vec3(1.0, 0.70, 0.36) * (uLamp * 3.0) * (1.0 - 0.45 * fogF(vW)) : vec3(0.0);
    o = vec4(fogWet(light(alb, n, vW, rough, ao, f0) + (m >= 0.0 ? dance(alb, ng, vW) : vec3(0.0)) + glow, vW) + bulbGlow, 1.0);
}
"""

    // ------------------------------------------------------------------ facades, roofs, cornices, quay walls
    const val FACADE_VS = """#version 300 es
layout(location=0) in vec3 aPos; layout(location=1) in vec3 aNrm; layout(location=2) in vec2 aUv; layout(location=3) in vec4 aAttr; layout(location=4) in vec4 aStyle;
uniform mat4 uVP; uniform mat4 uModel; uniform mat4 uMirror;
out vec3 vW; out vec3 vN; out vec2 vUv; out vec4 vA; flat out vec4 vS;
void main() {
    vec4 w = uModel * vec4(aPos, 1.0); vW = w.xyz; vN = mat3(uModel) * aNrm; vUv = aUv; vA = aAttr; vS = aStyle;
    gl_Position = uVP * uMirror * w;
}
"""
    val FACADE_FS = """#version 300 es
precision highp float;
precision highp int;
$COMMON
in vec3 vW; in vec3 vN; in vec2 vUv; in vec4 vA; flat in vec4 vS;
out vec4 o;
uniform highp float uLodSplit;   // > 0: facade LOD split distance (m) - full shader nearer, light shader beyond
// the LOD threshold of this pixel: the split +-7.5 m, dithered per pixel (identical in both facade shaders, so every
// pixel is drawn by exactly one of them: no line, no gap, no double)
highp float lodThreshold() {
    highp float ign = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    return uLodSplit + 15.0 * (ign - 0.5);
}

// painted wood, faded by the sun: dark green (Venice's own), brown, grey - no two houses the same tin
vec3 leafCol(int shut, float seed) {
    float h = hash11(seed * 13.7); vec3 c = shut == 1 ? mix(vec3(0.13, 0.24, 0.18), vec3(0.23, 0.33, 0.27), h) : (shut == 2 ? mix(vec3(0.27, 0.18, 0.13), vec3(0.38, 0.27, 0.19), h) : mix(vec3(0.44, 0.45, 0.43), vec3(0.55, 0.54, 0.49), h));
    return lin(c);
}
// opening outline: 0 rectangular, 1 round arch, 2 pointed (gothic), 3 ogee (Venetian gothic), 4/5 rectangular with a
// triangular / segmental pediment, 6 cusped gothic. Returns the height of the opening's top edge at |x| = ax.
float archTop(int shape, float ax, float hw, float y1) {
    if (shape == 1) { float ys = y1 - hw; return ys + sqrt(max(hw * hw - ax * ax, 0.0)); }
    if (shape == 2 || shape == 6) { float rise = hw * 1.2; float R = (rise * rise + hw * hw) / (2.0 * hw); float ys = y1 - rise;
        return ys + sqrt(max(R * R - (ax + R - hw) * (ax + R - hw), 0.0)); }
    if (shape == 3) { float rise = hw * 1.35; float ys = y1 - rise; float t = clamp(ax / hw, 0.0, 1.0);
        return ys + rise * (1.0 - smoothstep(0.0, 1.0, t)) + 0.1 * hw * sin(t * PI); }
    return y1;
}

// Venetian intonaco palette (sRGB): rosso veneziano, ochre, pink, salmon, cream, white, sienna, orange, grey-green, faded red
vec3 paint(float s) {
    float i = float(int(floor(s * 10.0)) % 10);
    vec3 a = i < 1.0 ? vec3(0.66, 0.35, 0.27) : (i < 2.0 ? vec3(0.80, 0.63, 0.43) : (i < 3.0 ? vec3(0.80, 0.60, 0.53) : (i < 4.0 ? vec3(0.82, 0.59, 0.46) : vec3(0.86, 0.80, 0.67))));
    vec3 b = i < 6.0 ? vec3(0.83, 0.80, 0.73) : (i < 7.0 ? vec3(0.66, 0.40, 0.28) : (i < 8.0 ? vec3(0.79, 0.54, 0.37) : (i < 9.0 ? vec3(0.72, 0.71, 0.62) : vec3(0.72, 0.43, 0.38))));
    return lin((i < 5.0 ? a : b) * (0.92 + 0.16 * hash11(s * 91.7)));
}
// west Venice canal fronts (QA2): pink/salmon/orange intonaco reads toy-like on the industrial
// quarter -- weathered red / ochre / sienna instead, same seed so near/far agree
""" + ISLAND_PAINT + """
vec3 paintWest(float s, float wx) {
    if (wx > 5750.0 && wx < 6500.0 && vW.y > 5390.0 && vW.y < 6020.0) return lin(islandPaint(s));
    if (wx > -1400.0) return paint(s);
    int i = int(floor(s * 10.0)) % 10;
    vec3 c = paint(s);
    if (i == 2 || i == 9) c = lin(vec3(0.56, 0.36, 0.29) * (0.92 + 0.16 * hash11(s * 91.7)));       // pink -> weathered red (QA3 no orange houses)
    else if (i == 3) c = lin(vec3(0.64, 0.48, 0.35) * (0.92 + 0.16 * hash11(s * 91.7)));              // salmon -> muted ochre
    else if (i == 7) c = lin(vec3(0.60, 0.44, 0.33) * (0.92 + 0.16 * hash11(s * 91.7)));              // orange hut -> desaturated sienna
    else if (i == 0) c = lin(vec3(0.58, 0.38, 0.30) * (0.92 + 0.16 * hash11(s * 91.7)));              // rosso -> weathered
    else if (i == 5) c = lin(vec3(0.78, 0.75, 0.68) * (0.92 + 0.16 * hash11(s * 91.7)));              // white -> weathered cream
    c = mix(c, vec3(dot(c, vec3(0.333))), 0.28);                                                       // west frontage overall desaturated
    return c;
}

void main() {
#ifndef OPAQUE
    if (vW.z < uClipZ) discard;
    if (uLodSplit > 0.0 && length(vW - uCam) > lodThreshold()) discard;
#endif
    vec3 n = normalize(vN);
    float kind = vA.z; float seed = vA.y;
    vec3 alb; float rough = 0.8; float ao = 1.0; float f0 = 0.04;
    vec3 tn = vec3(0.0, 0.0, 1.0);
    vec3 t = abs(n.z) > 0.9 ? vec3(1, 0, 0) : normalize(vec3(-n.y, n.x, 0.0));
    vec3 b = cross(n, t);

#ifdef EAST
    if (false) {
#else
    if (kind > 0.5 && kind < 1.5 && vS.x < -0.5) {
#endif
        // ---- flat industrial roof (-class.variant in vS.x): membrane, seams, skylights; deck = asphalt
        int ind = int(floor(-vS.x)); int variant = int(fract(-vS.x) * 10.0 + 0.5);
        vec2 q = vW.xy;
        if (ind == 4) {
            // parking-deck roof: weathered concrete, bay lines in the building's own frame
            vec4 g = matSample(q / 5.0, 5.0, lin(vec3(0.48, 0.48, 0.46)), tn);
            alb = g.rgb * (0.90 + 0.20 * fbm(q * 0.05)); rough = 0.92;
            float bay = step(abs(fract(vUv.x / 2.6) - 0.5) * 2.6, 0.055) + step(abs(fract(vUv.y / 6.5) - 0.5) * 6.5, 0.06);
            alb = mix(alb, lin(vec3(0.72, 0.72, 0.69)), clamp(bay, 0.0, 1.0) * 0.20);
            alb *= 1.0 - 0.18 * smoothstep(0.55, 0.85, fbm(q * 0.09 + 2.0));   // oil stains
        } else if (ind == 3 && variant == 5) {
            float layer = 18.0 + floor(hash11(seed * 3.3) * 4.0);
            vec4 m = matSample(vUv.yx / layerScale(layer), layer, vec3(1.0), tn);
            alb = m.rgb * (0.88 + 0.2 * fbm(vUv * 0.12)); rough = m.a;
        } else {
            vec4 g = matSample(q / 5.0, 5.0, lin(vec3(0.50, 0.50, 0.48)), tn);
            alb = g.rgb * (0.90 + 0.20 * fbm(q * 0.04 + seed * 5.0));
            vec2 j = abs(fract(vUv / 12.0) - 0.5) * 12.0;
            alb *= 1.0 - 0.13 * smoothstep(0.09, 0.03, min(j.x, j.y));      // membrane seams, building frame
            alb *= 1.0 - 0.18 * smoothstep(0.6, 0.85, fbm(q * 0.08 + 3.0)); // ponding stains
            rough = 0.88;
        }
    } else if (kind > 0.5 && kind < 1.5) {
        // ---- roof: coppi in courses, 4 tile families, aged
        float layer = 18.0 + floor(hash11(seed * 3.3) * 4.0);
        vec2 q = vUv.yx;
        vec4 m = matSample(q / layerScale(layer), layer, vec3(1.0), tn);
        alb = m.rgb * (0.8 + 0.35 * fbm(vUv * 0.12 + seed * 9.0));
        alb = mix(alb, lin(vec3(0.42, 0.40, 0.33)), smoothstep(0.62, 0.82, fbm(vUv * 0.35 + 7.0)) * 0.45);
        if (vW.x < -1400.0) alb = mix(alb, vec3(dot(alb, vec3(0.333))) * vec3(1.02, 0.94, 0.88), 0.50);  // QA3 west roofs not orange
        rough = m.a;
    } else if (kind > 1.5 && kind < 2.5) {
        // ---- quay wall: brick with an Istrian stone course, algae and the tide line
        vec2 q = vec2(vUv.x, vW.z);
        float layer = 11.0 + floor(hash11(floor(vUv.x / 40.0) + 3.0) * 2.0);
        vec4 m = matSample(q / layerScale(layer), layer, vec3(1.0), tn);
        alb = m.rgb; rough = m.a;
        float stone = smoothstep(0.52, 0.56, vW.z);
        vec3 tn2; vec4 st = matSample(q / layerScale(15.0), 15.0, vec3(1.0), tn2);
        alb = mix(alb, st.rgb, stone); tn = mix(tn, tn2, stone);
        float tide = 0.15 + 0.12 * noise(vec2(vUv.x * 0.7, 3.0));
        float algae = smoothstep(tide + 0.25, tide - 0.05, vW.z);
        alb = mix(alb, lin(vec3(0.10, 0.15, 0.08)) * (0.7 + 0.6 * noise(q * 3.0)), algae);
        alb = mix(alb, alb * vec3(0.6, 0.66, 0.55), smoothstep(tide + 0.65, tide + 0.2, vW.z) * 0.6);
        rough = mix(rough, 0.2, algae);
        if (distance(vW, uCam) < 55.0) {
            float u = vUv.x, z = vW.z;
            // tide marks: pale lines of dried salt where the last high waters stood, wavering a little
            float mk = 0.60 + 0.03 * noise(vec2(u * 0.35, 21.0)); alb = mix(alb, alb * 1.28 + 0.02, (1.0 - smoothstep(0.006, 0.022, abs(z - mk))) * 0.5 + (1.0 - smoothstep(0.005, 0.016, abs(z - mk + 0.09))) * 0.3);
            // the blocks of the stone course: joints, and corners worn away by centuries of ropes and boats
            float cell = floor(u / 1.35), bx = abs(fract(u / 1.35) - 0.5) * 1.35, chip = noise(vec2(u * 3.1, 40.0 + cell));
            alb *= 1.0 - 0.45 * stone * smoothstep(0.655, 0.672, bx);
            float worn = stone * smoothstep(0.80 - 0.10 * chip, 0.88, z) * smoothstep(0.45, 0.75, chip); alb *= 1.0 - 0.30 * worn; rough = mix(rough, 0.9, worn * 0.6);
            // a drain every ten metres or so: a round hole in a stone collar, with its dark trickle down the wall
            float dc = floor(u / 10.0), dh = hash11(dc * 1.37 + 4.0); vec2 dq = vec2(u - (dc + 0.15 + 0.7 * dh) * 10.0, z - 0.585);
            if (dh < 0.8 && abs(dq.x) < 0.3) { float r = length(dq);
                alb = mix(alb, lin(vec3(0.20, 0.21, 0.16)), 0.75 * smoothstep(0.075, 0.02, abs(dq.x + 0.02 * sin(z * 17.0))) * step(dq.y, 0.0) * step(0.05, r));
                alb = mix(alb, lin(vec3(0.74, 0.72, 0.66)), smoothstep(0.105, 0.095, r) * 0.8); alb = mix(alb, vec3(0.006), smoothstep(0.066, 0.056, r)); rough = mix(rough, 0.95, step(r, 0.06)); }
            // an iron mooring ring every eight metres: the eye, the ring hanging from it, rust running down the stone
            float rc = floor(u / 8.0), rh = hash11(rc * 2.71 + 9.0); vec2 rq = vec2(u - (rc + 0.15 + 0.7 * rh) * 8.0, z - 0.72);
            if (rh > 0.25 && abs(rq.x) < 0.2) { float ring = abs(length(rq - vec2(0.0, -0.075)) - 0.075), eye = length(rq);
                alb = mix(alb, lin(vec3(0.42, 0.24, 0.13)), 0.55 * smoothstep(0.09, 0.0, abs(rq.x)) * step(rq.y, -0.06) * (0.5 + 0.5 * noise(vec2(u * 9.0, z * 2.0))));
                float iron = max(smoothstep(0.017, 0.010, ring), smoothstep(0.036, 0.028, eye)); alb = mix(alb, lin(vec3(0.16, 0.11, 0.09)), iron); rough = mix(rough, 0.55, iron); tn = mix(tn, vec3(0.0, 0.0, 1.0), iron); }
            // ivy and capers hanging from the edge of the quay, here and there
            float ic = floor(u / 16.0), ih = hash11(ic * 3.17 + 2.0);
            if (ih < 0.14) { float iu = fract(u / 16.0) * 16.0 - 8.0, w0 = 1.2 + 2.6 * hash11(ic + 0.5), drop = (0.25 + 0.55 * noise(vec2(u * 1.7, 60.0)) + 0.25 * noise(vec2(u * 6.0, 71.0))) * smoothstep(w0, w0 * 0.4, abs(iu));
                float leaf = noise(vec2(u, z) * 15.0), leaf2 = noise(vec2(u, z) * 31.0 + 7.0); float ivy = smoothstep(0.92 - drop - 0.02, 0.92 - drop + 0.10, z) * smoothstep(0.30, 0.42, leaf * 0.6 + leaf2 * 0.4 + 0.12);
                ivy *= step(0.05, drop); alb = mix(alb, lin(mix(vec3(0.10, 0.15, 0.07), vec3(0.19, 0.25, 0.12), leaf2)) * (0.35 + 1.0 * leaf), ivy); rough = mix(rough, 0.6, ivy); tn = normalize(mix(tn, vec3((leaf - 0.5) * 2.0, (leaf2 - 0.5) * 2.0, 1.0), ivy)); }
        }
    } else if (kind > 3.5) {
        // ---- campanile: brick shaft, stone corner lesene, string courses, belfry arcade under the cornice
        float segLen = vA.x; float u = vUv.x; float z = vUv.y; float top = vA.w;
        vec2 uv = vec2(u, z);
        float layer = 11.0 + floor(hash11(seed * 5.0) * 4.0);
        vec4 m = matSample(uv / layerScale(layer), layer, vec3(1.0), tn);
        alb = m.rgb * (0.9 + 0.2 * fbm(uv * 0.1 + seed)); rough = m.a;
        vec3 tnI; vec4 ist = matSample(uv / layerScale(15.0), 15.0, vec3(1.0), tnI);
        float edge = min(u, segLen - u);
        float bz0 = top - 2.6 - segLen * 0.9;
        float stone = max(step(abs(z - bz0), 0.28), step(top - 1.3, z));
        float belfry = step(bz0, z);
        float les = step(edge, 0.6) * (1.0 - belfry);
        alb = mix(alb, alb * 0.82, les); // lesene catch less light: slightly darker relief
        float nA = max(1.0, floor((segLen - 1.0) / 2.2)); float sp = (segLen - 1.0) / nA;
        float lu = mod(u - 0.5, sp) - sp * 0.5; float hw = sp * 0.3;
        float y0 = bz0 + 0.9, y1 = top - 1.3 - hw - 0.4;
        float head = y1 + sqrt(max(hw * hw - lu * lu, 0.0));
        float open = step(abs(lu), hw) * step(y0, z) * step(z, head) * step(0.5, u) * step(u, segLen - 0.5);
        float jamb = step(abs(lu), hw + 0.18) * step(y0 - 0.15, z) * step(z, head + 0.18) * step(0.5, u) * step(u, segLen - 0.5) - open;
        alb = mix(alb, ist.rgb, max(stone, jamb) * 0.92 + belfry * (1.0 - open) * 0.25);
        tn = mix(tn, tnI, max(stone, jamb)); rough = mix(rough, ist.a, max(stone, jamb));
        float slit = step(abs(mod(u, segLen) - segLen * 0.5), 0.12) * step(0.6, fract(z / 9.0)) * step(fract(z / 9.0), 0.78) * (1.0 - belfry) * step(4.0, z);
        if (open > 0.5) { alb = lin(vec3(0.03, 0.028, 0.025)); rough = 1.0; ao = 0.35; }
        if (slit > 0.5) { alb = lin(vec3(0.04)); ao = 0.5; }
        float tide = 0.2 + 0.15 * noise(vec2(u * 0.6, 1.0));
        alb = mix(alb, lin(vec3(0.10, 0.14, 0.08)), smoothstep(tide + 0.25, tide - 0.05, z));
    } else if (kind > 2.5) {
        // ---- cornice: Istrian stone with dentils on the underside
        vec4 m = matSample(vec2(vUv.x, vW.z) / layerScale(16.0), 16.0, vec3(0.82), tn);
        float dent = step(0.5, fract(vUv.x / 0.22));
        alb = m.rgb * (n.z < -0.2 ? 0.65 + 0.2 * dent : 1.0);
        rough = m.a;
        if (n.z > 0.5) {
            // top of the eave is covered by the last course of roof tiles, not bare stone
            float layer = 18.0 + floor(hash11(seed * 3.3) * 4.0);
            vec4 rm = matSample(vW.xy / layerScale(layer), layer, vec3(1.0), tn);
            alb = rm.rgb * 0.85; rough = rm.a;
        }
    } else {
        // ---- wall: every quad is one bay of a building; its codes say what opens on each floor
        int c1 = int(vS.z + 0.5), c2 = int(vS.w + 0.5);
        int winType = c1 & 7, shut = (c1 >> 3) & 3, frameT = (c1 >> 5) & 3, bayKind = (c1 >> 7) & 3, gKind = (c1 >> 9) & 7;
        bool pn = ((c1 >> 12) & 1) == 1; int matC = (c1 >> 13) & 3; int strC = (c1 >> 15) & 3; bool rust = ((c1 >> 17) & 1) == 1;
        float winW = float(c2 & 255) / 100.0, winH = float((c2 >> 8) & 255) * 0.02;
        int jseed = (c2 >> 16) & 15; int balMask = (c2 >> 20) & 15;
        
#ifdef EAST
        const int ind = 0; const int variant = 0;               // no industry east of -1400 (checked by the tests)
#else
        int ind = (c1 >> 18) & 7; int variant = (c1 >> 21) & 7;
#endif
        float u = vUv.x; float z = vUv.y; float rel = z - 1.1;
        float bayC = vA.x, bayW = vA.w; float lu = u - bayC;
        if (ind > 0) {
            // ---- west industrial: warehouse / terminal / modern slab / parking deck / station.
            // No shutters, no balconies: cladding ribs, strip windows, roller doors, open decks.
            float groundH = max(vS.x, 2.5), floorH = max(vS.y, 2.6);
            vec3 cladC = vec3(0.78, 0.79, 0.78);
            if (variant == 1) cladC = vec3(0.82, 0.76, 0.66); else if (variant == 2) cladC = vec3(0.66, 0.71, 0.69);  // sage-grey, not yellow-green (Bhoom hollow box)
            else if (variant == 3) cladC = vec3(0.54, 0.40, 0.34); else if (variant == 4) cladC = vec3(0.70, 0.74, 0.78);
            else if (variant == 5) cladC = vec3(0.62, 0.36, 0.28); else if (variant == 6) cladC = vec3(0.76, 0.72, 0.66);
            vec3 base = lin(cladC * (0.92 + 0.14 * hash11(seed * 13.7)));
            // cladding at boat scale: 0.8 m ribs and 3 m panel joints, low contrast - the old
            // 28 cm ribs + 1.2 m seams aliased into dense striping from across the basin
            float rib = 0.94 + 0.06 * sin(u * 7.85);
            float seam = max(smoothstep(0.05, 0.0, abs(fract(u / 3.0) - 0.5) * 3.0 - 1.44),
                             smoothstep(0.05, 0.0, abs(fract(rel / 3.4) - 0.5) * 3.4 - 1.64));
            alb = base * rib * (1.0 - 0.10 * seam) * (0.92 + 0.16 * fbm(vec2(u, rel) * 0.16 + seed * 7.0));
            rough = 0.48; f0 = 0.06;
            vec3 tnI2; vec4 conc = matSample(vec2(u, z) / 5.0, 5.0, lin(vec3(0.50, 0.49, 0.46)), tnI2);
            if (rel < 0.9) { alb = conc.rgb; rough = 0.85; tn = tnI2; }    // concrete plinth
            vec3 vdir = normalize(uCam - vW);
            vec3 r = reflect(-vdir, n);
            vec3 env = mix(uFogCol, uSkyZenith, clamp(r.z * 1.4 + 0.2, 0.0, 1.0));
            float gx = clamp(1.0 - dot(n, vdir), 0.0, 1.0); float fres = 0.10 + 0.90 * gx * gx * gx * gx;
            // strip-window bands: warehouse/terminal high bands, slab every floor, station curtain
            float band = 0.0;
            // punched windows with cladding piers between, not a continuous glowing strip
            // (Bhoom 2026-12-17): 3 m cells, 1.9 m glass; warehouses get a low office row too,
            // so a low shed on the water is never a blank hollow box
            float cell = step(abs(fract(u / 3.0) - 0.5) * 3.0, 0.95);
            if (ind == 1) band = cell * max(max(step(5.6, rel) * step(rel, 6.9), step(7.55, rel) * step(rel, 8.6)),
                                           step(2.45, rel) * step(rel, 3.65) * step(3.35, abs(lu)));  // low row flanks the roller door
            else if (ind == 2) band = cell * max(step(groundH + 0.2, rel) * step(rel, groundH + 1.8),
                                           step(groundH + floorH + 0.2, rel) * step(rel, groundH + floorH + 1.8));
            else if (variant == 6) { float fz = mod(rel, floorH);   // Ferrovia: punched windows, stone piers between
                band = step(0.95, fz) * step(fz, 2.55) * step(0.4, rel) * step(abs(lu), 0.62); }
            else if (ind == 3 && variant == 5) { float fz = mod(rel, floorH);   // Questura: punched windows, brick piers between
                band = step(0.90, fz) * step(fz, 2.55) * step(0.4, rel) * step(abs(lu), 0.75); }
            else if (ind == 3) { float fz = mod(rel, floorH);              // slab: one big window per 4.8 m bay, piers between
                band = step(0.80, fz) * step(fz, 2.60) * step(0.4, rel) * step(abs(lu), 1.05); }
            else if (ind == 5) band = step(0.15, rel) * step(rel, 4.9);
            // mullions at 3 m pitch (station curtain 2.4 m both ways): fewer, thicker, readable
            float mull = step(abs(fract(u / 3.0) - 0.5) * 3.0, 0.06);
            if (ind == 5) mull = max(step(abs(fract(u / 2.4) - 0.5) * 2.4, 0.06),
                                     step(abs(fract(rel / 2.4) - 0.5) * 2.4, 0.05));
            if (band > 0.5 && bayKind != 2) {
                float litK = ind == 1 ? 0.30 : (ind == 2 ? 0.55 : 0.8);   // warehouses mostly dark at night
                float lit = step(hash11(floor(u / 3.0) * 3.7 + floor(rel / floorH) * 9.1 + seed * 41.0 + uNightSeed), uWinLit * litK);
                vec3 glass = lin(vec3(0.07, 0.10, 0.13)) + env * fres * 0.85
                    + uSunCol * pow(max(dot(reflect(-uSunDir, n), vdir), 0.0), 300.0) * sunShadow(vW, n) * 3.0
                    + vec3(1.0, 0.66, 0.34) * lit * (ind == 1 ? 0.55 : (ind == 2 ? 0.85 : 1.5));
                alb = mix(glass, lin(vec3(0.16, 0.18, 0.20)), mull); rough = 0.12; f0 = 0.06;
                o = vec4(fogWet(glass * (1.0 - mull) + alb * mull, vW), 1.0); return;
            }
            if (ind == 4) {
                // open parking deck: concrete slab edges, dark recessed levels, columns, guardrail lines
                float fz = mod(rel, floorH);
                float slab = step(fz, 0.58);
                alb = mix(lin(vec3(0.26, 0.27, 0.29)) * (0.80 + 0.4 * fbm(vec2(u * 0.4, rel))), conc.rgb * 1.05, slab);
                float col = step(abs(fract(u / 8.0) - 0.5) * 8.0, 0.35);
                alb = mix(alb, conc.rgb, col * (1.0 - slab));
                float rail = max(step(abs(fz - 1.05), 0.07), step(abs(fz - 1.55), 0.06));
                alb = mix(alb, lin(vec3(0.55, 0.58, 0.60)), rail * (1.0 - slab) * (1.0 - col));
                // parked-car silhouettes in the gloom: one per 5.2 m bay, not a checker of panels
                float car = step(0.62, fz) * step(fz, 1.90) * step(hash11(floor(u / 5.2) * 7.3 + floor(rel / floorH) * 13.7 + seed * 31.0), 0.85)
                          * step(abs(fract(u / 5.2) - 0.5) * 5.2, 1.05);
                alb = mix(alb, lin(vec3(0.46, 0.48, 0.52)) * (0.60 + 0.8 * hash11(floor(u / 5.2) + seed)), car * (1.0 - slab));
                rough = slab > 0.5 ? 0.85 : 0.6; tn = tnI2;
                if (rel < 0.35) alb = conc.rgb * 0.9;
            }
            float doorTop = ind == 2 ? 4.2 : 4.9;
            if (gKind == 6 && rel < doorTop) {
                // roller shutter door at loading-dock scale (bays are 10-12 m now): 6.2 m wide,
                // 0.48 m slats and a row of big windows, all readable from the water
                float hw = min(bayW * 0.5 - 0.9, 3.1);
                float door = step(abs(lu), hw) * step(0.02, rel);
                float slat = 0.90 + 0.10 * sin(rel * 13.1);
                vec3 dc = lin(vec3(0.56, 0.58, 0.60)) * slat;
                float win = step(abs(rel - (doorTop - 1.0)), 0.32) * step(abs(fract(lu / 1.55) - 0.5) * 1.55, 0.55) * step(abs(lu), hw - 0.35);
                dc = mix(dc, lin(vec3(0.08, 0.11, 0.14)) + env * fres * 0.5, win);
                float frame = step(abs(lu), hw + 0.18) - door;
                alb = mix(alb, dc, door); alb = mix(alb, conc.rgb * 0.85, frame * step(rel, doorTop + 0.1));
                rough = door > 0.5 ? 0.42 : rough;
                if (rel < 0.12 && door > 0.5) alb *= 0.55;                  // worn threshold
            }
            if (gKind == 7 && rel < 3.6) {
                // glazed entrance
                float hw = min(bayW * 0.5 - 0.2, 3.4);
                float door = step(abs(lu), hw) * step(0.02, rel);
                float mull2 = max(step(abs(fract(lu / 1.7) - 0.5) * 1.7, 0.05), step(abs(rel - 2.7), 0.06));
                vec3 glass = lin(vec3(0.10, 0.14, 0.17)) + env * fres * 0.8
                    + vec3(1.0, 0.68, 0.36) * step(hash11(seed * 51.0 + uNightSeed), uShopLit) * 1.6;
                alb = mix(alb, mix(glass, lin(vec3(0.18, 0.20, 0.22)), mull2), door);
                rough = door > 0.5 ? 0.12 : rough;
            }
            if (ind == 1 || ind == 2) {
                // bay pilasters + muted signage fascia; personnel door in blank/water-front bays
                alb = mix(alb, conc.rgb * 0.92, step(bayW * 0.5 - 0.28, abs(lu)) * step(0.9, rel));
                float fascia = ind == 1 ? step(abs(rel - 5.08), 0.26) : step(abs(rel - (groundH - 0.25)), 0.24);
                alb = mix(alb, lin(variant % 2 == 0 ? vec3(0.15, 0.27, 0.30) : vec3(0.40, 0.16, 0.12)), fascia);
                if (gKind == 4 && rel < 2.6) {
                    float door = step(abs(lu + bayW * 0.22), 0.58) * step(0.02, rel);
                    vec3 dg = lin(vec3(0.16, 0.22, 0.27)) + env * fres * 0.6
                        + vec3(1.0, 0.68, 0.36) * step(hash11(seed * 43.0 + bayC + uNightSeed), uShopLit * 0.5) * 0.7 * step(1.7, rel);
                    alb = mix(alb, dg, door); rough = door > 0.5 ? 0.2 : rough;
                    alb = mix(alb, conc.rgb, step(abs(lu + bayW * 0.22), 0.72) * step(2.6, rel) * step(rel, 2.78));  // lintel
                }
            }
            if (variant == 6) {
                // Ferrovia station-side: travertine panel field, brick bay piers, cream string
                // courses, dark ground arcade and a station-red signage band (readable from a boat)
                vec4 br = matSample(vec2(u, z) / 1.5, 11.0 + floor(hash11(seed * 5.0) * 4.0), vec3(1.0), tn);
                float fz = mod(rel, floorH);
                alb = lin(vec3(0.78, 0.74, 0.66)) * (0.90 + 0.16 * fbm(vec2(u, rel) * 0.2));
                alb = mix(alb, br.rgb * 0.92, step(bayW * 0.5 - 0.42, abs(lu)) * step(0.9, rel));
                alb = mix(alb, lin(vec3(0.84, 0.81, 0.74)), max(step(fz, 0.22), step(rel, 0.9)));
                float arcade = step(rel, 2.9) * step(0.35, rel) * step(abs(lu), bayW * 0.5 - 0.55);
                alb = mix(alb, lin(vec3(0.13, 0.15, 0.17)), arcade);
                alb = mix(alb, lin(vec3(0.42, 0.10, 0.08)), step(abs(rel - 3.35), 0.16));
                rough = 0.78;
            }
            if (ind == 3 && variant == 5) {
                // the Questura: brick courtyard block, cream string courses and bay piers
                vec4 br = matSample(vec2(u, z) / 1.5, 11.0 + floor(hash11(seed * 5.0) * 4.0), vec3(1.0), tn);
                float fz = mod(rel, floorH);
                alb = br.rgb * (0.9 + 0.2 * fbm(vec2(u, rel) * 0.2));
                alb = mix(alb, conc.rgb, max(step(fz, 0.22), step(bayW * 0.5 - 0.20, abs(lu))));
                rough = 0.8;
            }
            float tide = 0.2 + 0.15 * noise(vec2(u * 0.6, 1.0));
            alb = mix(alb, lin(vec3(0.10, 0.14, 0.08)), smoothstep(tide + 0.25, tide - 0.05, z));
            ao = mix(0.72, 1.0, smoothstep(0.4, 5.0, rel));
        } else {
        float groundH = max(vS.x, 2.5), floorH = max(vS.y, 2.6);
        vec2 uv = vec2(u, z);
        vec3 tint = paintWest(seed, vW.x);
        float lsel = hash11(seed * 5.77);
        float layer = matC == 0 ? floor(lsel * 6.0) : (matC == 1 ? floor(hash11(seed * 29.1) * 3.0) : (matC == 2 ? 11.0 + floor(lsel * 4.0) : 15.0));
        vec4 m = matSample(uv / layerScale(layer), layer, tint, tn);
        alb = m.rgb; rough = m.a;
        // a century of salt and rain: old repairs and faded fields, streaks, and the brick where the plaster has let go -
        // the lower the more. (The fast walls, WALL_FS, read the same two pictures in the same places)
        if (matC < 2) {
            vec4 old = texture(uNoise, uv * vec2(0.0060, 0.0044) + seed * vec2(7.3, 3.1));
            float grey = dot(alb, vec3(0.333));
            alb = mix(alb, grey * vec3(1.16, 1.06, 0.92), 0.50 * smoothstep(0.50, 0.66, old.r));
            alb *= 0.74 + 0.52 * smoothstep(0.28, 0.72, old.g);
            float gone = old.r * 0.45 + old.b * 0.55 - 0.014 + (.105 + .19 * (old.g-.5)) * (1.-smoothstep(0.,2.8,rel)) - 0.016 * smoothstep(5.0, 9.0, rel) + (matC == 1 ? 0.035 : 0.0) - 0.012 * smoothstep(4.0, 6.0, rel) + (noise(uv * 3.1) - 0.5) * 0.040 + (noise(uv * 11.0) - 0.5) * 0.030;
            float bare = smoothstep(0.610, 0.622, gone);
            if (bare > 0.0) {
                // small hand-made bricks, each its own red, laid in broken bond; the joints go out where they are smaller than a pixel
                highp vec2 bk = uv * vec2(4.0, 11.8); float row = floor(bk.y); bk.x += 0.5 * mod(row, 2.0) + 0.13 * hash11(row);
                float px = max(fwidth(uv.x), fwidth(uv.y)); vec2 jt = abs(fract(bk) - 0.5) * vec2(0.25, 0.0847); float near = 1.0 - smoothstep(0.014, 0.050, px);
                float mortar = near * max(smoothstep(0.1130 - px * 0.5, 0.1190 + px * 0.5, jt.x), smoothstep(0.0315 - px * 0.5, 0.0375 + px * 0.5, jt.y));
                float each = hash21(vec2(floor(bk.x), row) + seed * 17.0), lay = noise(uv * vec2(1.3, 2.6) + 9.0);
                vec3 br = mix(vec3(0.185, 0.068, 0.041), vec3(0.300, 0.128, 0.074), each * near + 0.5 * (1.0 - near)) * (0.55 + 0.90 * lay);
                // from a boat single bricks are too small to see: what one makes out are the courses in threes, darker and paler lengths of them, the joints washed out between
                highp vec2 b3 = uv * vec2(1.55, 3.93); float r3 = floor(b3.y); b3.x += 0.5 * mod(r3, 2.0) + 0.4 * hash11(r3 + 3.0); float mid = (1.0 - near) * (1.0 - smoothstep(0.075, 0.17, px));
                vec2 j3 = abs(fract(b3) - 0.5) * vec2(0.645, 0.254); float m3 = max(smoothstep(0.300 - px * 0.4, 0.312 + px * 0.4, j3.x) * 0.7, smoothstep(0.106 - px * 0.4, 0.118 + px * 0.4, j3.y));
                br *= mix(1.0, 0.70 + 0.62 * hash21(vec2(floor(b3.x), r3) + seed * 11.0), mid); mortar = max(mortar, m3 * mid * 0.85);
                br = mix(br, vec3(0.36, 0.30, 0.235) * (0.55 + 0.6 * lay), 0.62 * mortar); br = mix(br, vec3(0.38, 0.31, 0.24), 0.34 * smoothstep(0.62, 0.80, noise(uv * 2.3 + 31.0)));      // rags of lime still on it
                br *= 1.0 - 0.45 * smoothstep(0.638, 0.618, gone);      // set back behind the thickness of the plaster
                alb = mix(alb, br, bare); rough = 0.85;
            }
            alb = mix(alb, vec3(0.42, 0.37, 0.30), 0.55 * smoothstep(0.578 + 0.022 * noise(uv * 1.7), 0.606, gone) * (1.0 - bare));      // the lime under the paint, where it breaks off
        }
        float streak = noise(vec2(u * 1.9 + seed * 40.0, z * 0.07)) * smoothstep(0.2, 0.9, fbm(vec2(u * 0.4, z * 0.15) + 3.0));
        alb *= 1.0 - 0.34 * streak;
        alb *= 0.88 + 0.24 * fbm(uv * 0.2 + seed * 3.0);
        vec3 tnI; vec4 ist = matSample(uv / layerScale(15.0), 15.0, vec3(1.0), tnI);
        ist.rgb = mix(ist.rgb, dot(ist.rgb, vec3(0.333)) * vec3(1.10, 1.03, 0.90), 0.85);      // Istrian stone is a warm white, not blue
        if (rust && rel < groundH - 0.12) {
            // rusticated Istrian base (bugnato)
            vec3 tnA; vec4 as2 = matSample(uv / layerScale(17.0), 17.0, vec3(0.95), tnA);
            alb = as2.rgb; rough = as2.a; tn = tnA;
        }
        // ---- floors
        float pnF = pn ? 1.22 : 1.0;
        int fl; float fz, flH;
        if (rel < groundH) { fl = 0; fz = rel; flH = groundH; }
        else {
            float r2 = rel - groundH; float h1 = floorH * pnF;
            if (r2 < h1) { fl = 1; fz = r2; flH = h1; }
            else { float r3 = r2 - h1; fl = 2 + int(floor(r3 / floorH)); fz = mod(r3, floorH); flH = floorH; }
        }
        // string courses: a stone band at each floor line
        bool course = (strC == 1 && fl >= 1 && fz < 0.16) || (strC == 2 && fl == 1 && fz < 0.2);
        if (course) { alb = mix(alb, ist.rgb, 0.95); tn = tnI; rough = ist.a; ao = 0.92; }
        // ---- the opening of this bay on this floor
        bool has = bayKind != 2;
        bool door = false, shop = false, waterDoor = false, grille = false;
        bool balHere = fl >= 1 && fl <= 4 && ((balMask >> (fl - 1)) & 1) == 1;
        bool poly = bayKind == 1 && balHere;
        float ow = 1.0, y0 = 0.0, y1 = 0.0; int shape = winType; float xoff = 0.0;
        if (fl == 0) {
            if (gKind == 4) has = false;
            else if (gKind == 3) { waterDoor = true; ow = min(bayW - 0.5, 2.4); y0 = -2.0; y1 = min(groundH - 0.55, 3.1); shape = (winType == 2 || winType == 3 || winType == 6) ? winType : 1; }
            else if (gKind == 1) { door = true; ow = min(bayW - 0.5, 1.25); y0 = 0.0; y1 = min(groundH - 0.45, 2.6); shape = (winType == 0 || winType >= 4) ? 0 : (winType == 1 ? 1 : 2); }
            else if (gKind == 2) { shop = true; ow = bayW - 0.55; y0 = 0.05; y1 = min(groundH - 0.6, 2.75); shape = 0; }
            else { grille = true; ow = min(winW, bayW - 0.5); y0 = 1.25; y1 = min(groundH - 0.4, 2.55); shape = winType >= 4 ? 0 : winType; }
        } else if (bayKind == 1) {
            if (poly) { ow = bayW - 0.24; y0 = 0.5; y1 = min(flH - 0.5, 0.5 + winH * 1.1); shape = winType == 0 ? 1 : winType; }
            else { ow = min(winW, bayW - 0.4); y0 = 0.85; y1 = min(flH - 0.45, 0.85 + winH * (flH / floorH)); }
        } else {
            ow = min(winW, bayW - 0.4);
            float sill = (fl == 1 && pn) ? 0.75 : 0.9;
            y0 = balHere ? 0.05 : sill; y1 = min(flH - 0.45, sill + winH * (flH / floorH));
            float jit = float((jseed * 7 + fl * 13) % 17) / 16.0 - 0.5;
            xoff = (pn || matC == 3) ? 0.0 : jit * max(0.0, bayW - ow - 0.6) * 0.35;
        }
        if (y1 - y0 < 0.6) has = false;
        float hw = ow * 0.5;
        float lx = lu - xoff; float ax = abs(lx);
        float fw = frameT == 1 ? 0.15 : 0.11;
        float topE = archTop(shape, ax, hw, y1);
        float inside = (has && ax < hw && fz > y0 && fz < topE) ? 1.0 : 0.0;
        float topF = archTop(shape, ax * hw / (hw + fw), hw, y1) + fw;
        float outer = (has && ax < hw + fw && fz > y0 - (door || shop || waterDoor ? 0.0 : 0.09) && fz < topF) ? 1.0 : 0.0;
        float frame = outer - inside;
        // stone sill under windows, pediments over the baroque ones
        float sill2 = (has && !door && !shop && !waterDoor && !balHere && ax < hw + 0.14 && fz > y0 - 0.11 && fz < y0) ? 1.0 : 0.0;
        float ped = 0.0;
        if (has && fl >= 1 && (winType == 4 || winType == 5) && !poly) {
            float pw = hw + 0.22; float pz = y1 + fw + 0.05;
            float ph = winType == 4 ? 0.42 * (1.0 - ax / pw) : 0.2 + 0.1 * sqrt(max(1.0 - ax * ax / (pw * pw), 0.0));
            ped = (ax < pw && fz > pz && fz < pz + ph) ? 1.0 : 0.0;
            if (ax < pw && fz > pz - 0.04 && fz < pz) ao = 0.55;            // shadow under the pediment
        }
        // polifora columns between the lights
        if (poly && ax > hw && fz > y0 && fz < y1) frame = 1.0;
        float phase = fract((float(jseed)+seed*17.)*.37+float(fl)*.23);
        bool sideLeaf = ((phase < .5)==(lx < 0.)) && (phase < .16 || (phase > .68 && phase < .86));
        float stone = max(max(frame, sill2), ped);
        if (has && fl >= 1) {
            // rain off the sills: long dirty tears below the window
            if (fz < y0 && ax < hw + 0.16) alb *= 1.0 - 0.42 * smoothstep(1.15, 0.0, y0 - fz) * (0.6 + 0.4 * sin(u * 23.0) * sin(u * 9.1));
            // the open shutters, folded back against the wall
            if (!sideLeaf && shut != 0 && !balHere && !poly && (winType == 0 || winType >= 4) && (jseed * 5 + fl * 11) % 7 >= 2) {
                float in0 = hw + fw + 0.01, lw = min(hw, bayW * 0.5 - in0 - abs(xoff) - 0.04), lf = ax - in0;
                if (lw > 0.16 && lf > -0.01 && lf < lw + 0.05 && fz > y0 - 0.06 && fz < y1 + 0.02) {
                    if (lf < lw && fz > y0 - 0.01) { alb = leafCol(shut, seed); float slat = 0.55 + 0.45 * smoothstep(0.1, 0.7, fract(fz / 0.075));
                        float rail = max(step(lf, 0.05) + step(lw - 0.05, lf), step(abs(fz - (y0 + y1) * 0.5), 0.05) + step(y1 - 0.06, fz) + step(fz, y0 + 0.07)); alb *= mix(slat, 0.95, min(rail, 1.0)); rough = 0.6; tn = vec3(0.0, 0.0, 1.0); }
                    else ao = 0.55;                                    // its shadow on the plaster
                }
            }
        }
        vec3 frameCol = frameT == 2 ? alb * 0.8 : ist.rgb * 0.95;
        alb = mix(alb, frameCol, stone); tn = mix(tn, tnI, stone); rough = mix(rough, ist.a, stone);
        if (stone > 0.5 && fz < y0 + 0.02 && sill2 > 0.5) ao = 0.8;
        if (inside > 0.5) {
            vec3 vdir = normalize(uCam - vW);
            // the opening has depth: look into it through the jambs (parallax reveal)
            vec3 vt = vec3(dot(vdir, t), dot(vdir, b), max(dot(vdir, n), 0.12));
            float depthO = waterDoor ? 0.6 : (door || shop ? 0.18 : 0.22);
            vec2 q = vec2(lx, fz) - vt.xy / vt.z * depthO;
            float back = (abs(q.x) < hw && q.y > y0 && q.y < archTop(shape, abs(q.x), hw, y1)) ? 1.0 : 0.0;
            bool closed = !poly && fl >= 1 && shut != 0 && ((jseed * 5 + fl * 11) % 7 < 2 || (sideLeaf && !balHere && (phase < .16 || ax > hw*.46)));
            if (back < 0.5) {
                // jamb / soffit of the reveal, in shade
                alb = alb * 0.55; ao = 0.6; rough = 0.9;
            } else if (closed) {
                vec3 sc2 = leafCol(shut, seed);
                alb = sc2 * (0.55 + 0.45 * smoothstep(0.1, 0.7, fract(fz / 0.075))); rough = 0.6; tn = vec3(0.0, 0.0, 1.0);
                if (hw - abs(lx) < 0.05 || abs(abs(lx) - 0.03) < 0.025 || abs(fz - (y0 + y1) * 0.5) < 0.05 || fz < y0 + 0.07) alb = sc2 * 0.95;
                if (abs(lx) < 0.015) alb *= 0.4;                          // the two leaves meet
            } else if (shop && hash11(seed * 23.0 + float(jseed) * 1.7) < 0.62) {
                // a shop that is shut: the rolling shutter, painted, scuffed at the foot
                float sh3 = hash11(seed * 31.0 + float(jseed)); vec3 rc = sh3 < 0.4 ? vec3(0.44, 0.45, 0.45) : (sh3 < 0.75 ? vec3(0.17, 0.26, 0.21) : vec3(0.36, 0.25, 0.19));
                alb = lin(rc) * (0.62 + 0.38 * sin(fz * 78.0)) * (0.6 + 0.4 * smoothstep(0.0, 0.7, fz)); rough = 0.5;
            } else if (door) {
                // painted wooden door with panels and a stone step
                vec3 dc = hash11(seed * 7.7 + float(jseed)) > 0.5 ? lin(vec3(0.17, 0.24, 0.18)) : lin(vec3(0.30, 0.18, 0.10));
                vec2 pn2 = vec2(abs(abs(q.x) - hw * 0.5) - hw * 0.30, abs(fract(q.y / 0.86) - 0.5) * 0.86 - 0.31); float pd = max(pn2.x, pn2.y);      // two leaves, sunk panels
                alb = dc * (pd < 0.0 ? 0.86 : 1.0) * (abs(pd) < 0.014 ? 0.45 : 1.0) * (0.62 + 0.38 * smoothstep(0.0, 0.5, q.y)); rough = 0.55;
                if (abs(q.x) < 0.012) alb *= 0.35;
                if (length(vec2(q.x - 0.07, q.y - 1.02)) < 0.035) { alb = lin(vec3(0.62, 0.48, 0.22)); rough = 0.3; }      // brass knob
            } else if (waterDoor) {
                // portone da acqua: dark wet boathouse behind an old wooden gate
                float bars = step(0.85, fract(q.x / 0.22)) * step(fz, y1 - 0.4);
                alb = mix(lin(vec3(0.02, 0.025, 0.02)), lin(vec3(0.20, 0.13, 0.08)), bars * step(0.4, fz)); rough = 0.4;
            } else {
                vec3 r = reflect(-vdir, n);
                vec3 env = mix(uFogCol, uSkyZenith, clamp(r.z * 1.4 + 0.2, 0.0, 1.0));
                float gx = clamp(1.0 - dot(n, vdir), 0.0, 1.0); float fres = 0.08 + 0.92 * gx * gx * gx * gx;
                float wid = float(jseed) + float(fl) * 3.1 + seed * 17.0;
                vec3 interior = lin(vec3(0.05, 0.045, 0.04)) * (0.6 + 0.8 * noise(vec2(wid, 1.0)));
                if (hash11(wid) > 0.72) interior = lin(vec3(0.55, 0.50, 0.42)) * 0.35;
                if (shop) interior = lin(vec3(0.30, 0.23, 0.16)) * (0.25 + 0.55 * smoothstep(0.2, 2.2, q.y));      // a dim room behind clean glass
                if (shop && q.y < 1.15) interior = lin(vec3(0.62, 0.58, 0.50)) * (0.30 + 0.05 * sin(q.x * 42.0));      // a half curtain on its rod
                // curtains drawn to the sides of some windows
                if (!shop && hash11(wid * 1.7) > 0.55 && abs(q.x) > hw * (0.5 + 0.2 * hash11(wid * 3.1))) interior = lin(vec3(0.78, 0.74, 0.66)) * (0.45 + 0.1 * sin(q.x * 60.0));
                // glazing bars: two casements and a transom; leaded roundels in gothic lights
                float mull = 0.0;
                if (shape == 0 || shape >= 4) mull = max(step(abs(lx), 0.02), step(abs(fz - (y0 + (y1 - y0) * 0.72)), 0.02));
                else mull = step(abs(lx), 0.015);
                if (shop) mull = max(step(abs(fz - min(2.2, y1 - 0.35)), 0.035), step(hw - 0.05, abs(lx)));
                vec3 glass = interior * (uSkyAmb + uSunCol * 0.2) + env * fres * 0.9
                    + uSunCol * pow(max(dot(reflect(-uSunDir, n), vdir), 0.0), 400.0) * sunShadow(vW, n) * 4.0;
                if (shape == 2 || shape == 3 || shape == 6) { vec2 rd = fract(vec2(lx, fz) / 0.11) - 0.5; glass *= 0.85 + 0.3 * smoothstep(0.35, 0.5, length(rd)); }
                glass = mix(glass, lin(vec3(0.28, 0.24, 0.20)) * (uSkyAmb + uSunCol * 0.3), mull);
                // after dark: rooms lit from inside - warm lamps, a few cooler ones, curtains glowing, shops brightest
                if (uWinLit > 0.001) {
                    // each window its own bedtime this night; the ground floor goes by the shops' and bars' hours
                    float on = step(hash11(wid * 5.31 + 0.7 + uNightSeed), fl == 0 ? uShopLit * (shop ? 1.2 : 0.5) : uWinLit);
                    if (on > 0.5) {
                        float tint = hash11(wid * 2.9);
                        vec3 lamp = tint > 0.8 ? vec3(0.95, 0.88, 0.75) : (tint > 0.35 ? vec3(1.0, 0.68, 0.36) : vec3(1.0, 0.58, 0.28));
                        float pool = 0.55 + 0.45 * smoothstep(-0.2, 0.9, q.y - (y1 - y0) * 0.35) * (1.0 - 0.5 * abs(lx) / max(hw, 0.1));
                        vec3 emit = lamp * (shop ? 1.9 : 1.9) * pool * (0.7 + 0.6 * hash11(wid * 8.1));
                        if (!shop && hash11(wid * 1.7) > 0.55) emit *= 0.75;           // through the curtains
                        // (a shop's light falls on what is on the shelves)
                        glass += emit * (shop ? interior * 3.0 + 0.05 : vec3(1.0)) * (1.0 - mull) * (grille ? 0.55 : 1.0);
                    }
                }
                if (grille) { float gb = max(step(abs(fract(lx / 0.13) - 0.5), 0.07), step(abs(fract(fz / 0.45) - 0.5), 0.04)); glass = mix(glass, lin(vec3(0.03)) * uSkyAmb, gb); }
                o = vec4(fogWet(glass, vW), 1.0);
                return;
            }
        }
        // shop sign board above the shop window
        if (shop && fl == 0 && abs(lu) < hw && fz > y1 + 0.1 && fz < y1 + 0.5) {
            float sh2 = hash11(seed * 3.9 + float(jseed));
            alb = sh2 > 0.66 ? lin(vec3(0.14, 0.22, 0.16)) : (sh2 > 0.33 ? lin(vec3(0.35, 0.10, 0.08)) : lin(vec3(0.85, 0.80, 0.70)));
            if (abs(fz - y1 - 0.3) > 0.16 || abs(lu) > hw - 0.05) alb *= 0.6; rough = 0.6;      // an old painted board, its name long faded
        }
        // rising damp and salt (efflorescence) at the foot of the walls, algae and the tide line on canal walls
        float tide = 0.2 + 0.15 * noise(vec2(u * 0.6, 1.0));
        float algae = smoothstep(tide + 0.25, tide - 0.05, z);
        alb = mix(alb, lin(vec3(0.10, 0.14, 0.08)), algae); rough = mix(rough, 0.25, algae);
        alb = mix(alb, alb * vec3(0.72, 0.74, 0.65) + 0.04, smoothstep(tide + 1.5, tide + 0.3, z) * 0.6);
        if (z < 2.7 && z > 0.5 && inside < 0.5) {      // salt only near the foot of the wall (the noise read skipped elsewhere)
            float salt = smoothstep(1.1 + 1.6, 1.1 + 0.4, z) * smoothstep(0.45, 0.7, fbm(uv * vec2(1.3, 2.2) + seed * 7.0));
            alb = mix(alb, lin(vec3(0.82, 0.80, 0.74)), salt * 0.45);
        }
        ao = min(ao, mix(0.65, 1.0, smoothstep(0.5, 7.0, rel)));
        }
    }
    soak(alb, rough, n, vW, 0.6, 0.15);
    n = perturb(n, t, b, tn, 0.9);
    o = vec4(fogWet(light(alb, n, vW, rough, ao, f0) + dance(alb, normalize(vN), vW) + lampGlow(alb, vW, 0.32) + alb * boatRad(vW, n), vW), 1.0);
}
"""

    // ------------------------------------------------------------------ ground (masked quad per tile)
    const val GROUND_VS = """#version 300 es
layout(location=0) in vec3 aPos;
uniform mat4 uVP; uniform mat4 uModel; uniform mat4 uMirror;
out vec3 vW; out vec2 vL;
void main() { vec4 w = uModel * vec4(aPos, 1.0); vW = w.xyz; vL = aPos.xy; gl_Position = uVP * uMirror * w; }
"""
    val GROUND_FS = """#version 300 es
precision highp float;
$COMMON
in vec3 vW; in vec2 vL;
uniform sampler2D uMask; uniform sampler2D uClass; uniform float uMarshPass; uniform float uGrassR;
out vec4 o;
// The lamps on wet paving. The mask keeps every lamp's pool of light as (1 - r2 / 30) squared (core/CityMesher), so three
// reads of it, where the glance off the ground reaches a lamp's height, give the lamp's own place back - and with it a
// true highlight, that a glossy floor draws out towards you into a long soft streak
const float LAMP_H = 3.6;
float lampPool(highp vec2 a) { return min(a.x, a.y) < 0.003 || max(a.x, a.y) > 0.993 ? 0.0 : texture(uMask, a).b; }
vec3 lampStreak(vec3 n, float rough, highp vec2 at) {
    highp vec3 e = uCam - vW; if (uLamp <= 0.0 || e.z < 0.25) return vec3(0.0);
    vec2 q = -e.xy * (LAMP_H / e.z); q *= min(1.0, 45.0 / max(length(q), 0.1));
    // and 7 and 14 m short of it and beyond (a pool is 11 m wide): the look that lands nearest a lamp knows best where it is
    // (the further looks count for less: with two lamps in a row the one this stone really mirrors must win)
    vec2 st = q * (7.0 / max(length(q), 7.0)), go = q; float b = lampPool(at + q / 258.0), w = b, c;
    c = lampPool(at + (q - st) / 258.0); if (c * 0.8 > w) { b = c; w = c * 0.8; go = q - st; } c = lampPool(at + (q + st) / 258.0); if (c * 0.8 > w) { b = c; w = c * 0.8; go = q + st; }
    c = lampPool(at + (q - 2.0 * st) / 258.0); if (c * 0.3 > w) { b = c; w = c * 0.3; go = q - 2.0 * st; } c = lampPool(at + (q + 2.0 * st) / 258.0); if (c * 0.3 > w) { b = c; go = q + 2.0 * st; }
    if (b < 0.004) return vec3(0.0);
    q = go; highp vec2 a0 = at + q / 258.0;
    vec3 r2 = 30.0 - 30.0 * sqrt(vec3(b, texture(uMask, a0 + vec2(1.0 / 258.0, 0.0)).b, texture(uMask, a0 + vec2(0.0, 1.0 / 258.0)).b));
    vec3 l = vec3(q - 0.5 * (r2.yz - r2.x - 1.0), LAMP_H); float d2 = dot(l, l); l *= inversesqrt(d2); vec3 v = normalize(e), h = normalize(l + v);
    float a = max(rough * 0.62, 0.03), a2 = a * a, nh = max(dot(n, h), 0.0), D = nh * nh * (a2 - 1.0) + 1.0; D = a2 / max(PI * D * D, 1e-5);
    float soft = smoothstep(0.980, 0.9995, h.z);
    float fx = 1.0 - max(dot(v, h), 0.0), f2 = fx * fx, F = 0.04 + 0.96 * f2 * f2 * fx;
    float nl = max(dot(n, l), 0.0), nv = max(dot(n, v), 0.02), g = 0.25 / max(mix(nl * nv, 0.5 * (nl + nv), a), 1e-3);
    return vec3(1.0, 0.66, 0.34) * (min(D * F * g * nl, 40.0) * smoothstep(0.0, 0.28, b) * soft * soft * uLamp * 42.0 / (d2 + 2.0));
}
void main() {
    if (vW.z < uClipZ) discard;
    vec2 uv = (vL + 1.0) / 258.0;
    vec3 mk = texture(uMask, uv).rgb;
    float cov = uMarshPass > 0.5 ? mk.g : mk.r;
    if (cov < 0.5) discard;
    if (uMarshPass > 0.5) {
        // up close the barena is real grass standing in the water (MarshGrass): dithered hand-over
        float th = fract(sin(dot(floor(gl_FragCoord.xy), vec2(12.9898, 78.233))) * 43758.5453);
        if (distance(vW.xy, uCam.xy) < uGrassR * (0.8 + 0.2 * th)) discard;
    }
    vec3 alb; float rough; vec3 tn; float soft = 1.0, joint = 0.5;     // soft: earth and grass drink the rain; joint: 0 in the joints between the stones, 1 on them
    vec2 q = vW.xy;
    if (uMarshPass > 0.5) {
        vec4 g = matSample(q / 3.0, 29.0, lin(vec3(0.75, 0.70, 0.45)), tn);
        vec3 tn2; vec4 mud = matSample(q / 3.0, 30.0, vec3(0.7), tn2);
        float f = smoothstep(0.35, 0.65, fbm(q * 0.15));
        alb = mix(mud.rgb, g.rgb, f); rough = mix(0.4, g.a, f);
    } else {
        float c = texture(uClass, uv).r * 255.0;
        if (c > 1.5 && c < 2.5) {
            vec4 g = matSample(q / 3.0, 29.0, vec3(1.0), tn);
            vec3 tn2; vec4 gr = matSample(q / 3.0, 30.0, vec3(1.0), tn2);
            float f = smoothstep(0.4, 0.6, fbm(q * 0.2));
            alb = mix(gr.rgb, g.rgb, f); rough = g.a; soft = 0.12;
            if (q.x < -1400.0) alb = mix(alb, vec3(dot(alb, vec3(0.333))) * vec3(0.40, 0.60, 0.32), 0.85);  // west lawns: deep olive, not pale neon
        } else if (c > 2.5 && c < 3.5) {
            vec4 g = matSample(q / 3.0, 30.0, lin(q.x < -1400.0 ? vec3(0.80, 0.78, 0.68) : vec3(1.25, 1.12, 0.85)), tn); alb = g.rgb; rough = 0.9; soft = 0.3;
        } else if (c > 3.5) {
            // west Venice (core/WestOverlay): 4 asphalt, 5 concrete apron, 6 rail ballast, 7 parking.
            // Asphalt, parking and concrete share the fine neutral grain of layer 5 at a 5 m repeat
            // and sit close in tone (weathered asphalt / mid concrete): the old dark trachyte-checker
            // against pale marble at 4x the albedo read as a light-grey checkerboard on every quay,
            // and the 1 m class mask's stepped edge made the teeth. Neighbouring classes are blended
            // over ~2 m so that edge is a worn boundary, not a staircase.
            float speck = hash21(floor(q * 14.0)) * 0.5 + hash21(floor(q * 47.0)) * 0.5;
            vec3 tnW; vec4 grain = matSample(q / 5.0, 5.0, vec3(1.0), tnW);
            float weather = 0.90 + 0.20 * fbm(q * 0.045);
            vec3 albAsphalt = lin(vec3(0.340, 0.340, 0.350)) * grain.rgb * weather * (0.94 + 0.12 * speck);
            float seam = smoothstep(0.03, 0.0, abs(fract(q.x / 14.0 + fbm(q * 0.02)) - 0.5) * 14.0 - 6.92);
            albAsphalt *= 1.0 - 0.16 * seam;                                // tar seams, faint
            vec3 albParking = lin(vec3(0.370, 0.370, 0.375)) * grain.rgb * weather * (0.94 + 0.12 * speck);
            albParking *= 1.06 - 0.18 * smoothstep(0.55, 0.8, fbm(q * 0.11 + 4.0));   // oil stains
            vec3 albConcrete = lin(vec3(0.405, 0.395, 0.365)) * grain.rgb * (0.84 + 0.30 * fbm(q * 0.03)) * (0.90 + 0.20 * fbm(q * 0.13 + 7.0)) * (0.95 + 0.10 * speck); // QA: mid warm concrete, not pale square slabs
            vec2 jq = q + vec2(fbm(q * 0.02 + 3.0), fbm(q * 0.02 + 11.0)) * 3.0; // warped joints: no perfect square grid
            vec2 j = abs(fract(jq / 12.0) - 0.5) * 12.0;
            albConcrete *= 1.0 - 0.05 * smoothstep(0.09, 0.03, min(j.x, j.y));
            albConcrete *= 1.0 - 0.16 * smoothstep(0.6, 0.85, fbm(q * 0.07 + 9.0));   // tyre-polished stains
            // fondamenta masegni (class 8): warm pale stone, ~3x asphalt linear albedo, slab joints
            // + per-slab tone so the Questura quay reads as paving, not a road, in rain at 40 m
            vec3 albFond = lin(vec3(0.56, 0.52, 0.45)) * grain.rgb * (0.88 + 0.24 * fbm(q * 0.05)) * (0.94 + 0.12 * speck);
            vec2 fj = abs(fract(q / 3.2) - 0.5) * 3.2;
            albFond *= 1.0 - 0.24 * smoothstep(0.10, 0.03, min(fj.x, fj.y));
            albFond *= 0.90 + 0.20 * hash21(floor(q / 3.2));
            vec2 bj = abs(fract(q / 12.8) - 0.5) * 12.8;
            albFond *= 1.0 - 0.14 * smoothstep(0.28, 0.10, min(bj.x, bj.y));
            vec3 tnB; vec4 bal = matSample(q / 3.0, 30.0, lin(vec3(0.56, 0.38, 0.25)), tnB);   // rusty ballast
            vec3 albBallast = bal.rgb * (0.62 + 0.68 * hash21(floor(q * 5.5))) * (0.8 + 0.4 * fbm(q * 0.2));
            albBallast = mix(albBallast, vec3(dot(albBallast, vec3(0.333))), 0.30);
            // class weights from the mask at +-0.55 / +-1.65 m, centre heaviest: a ~3 m worn blend
            vec4 wgt = vec4(0.0); float wFond = 0.0;
            for (int k = 0; k < 9; k++) {
                vec2 off = k == 0 ? vec2(0.0) : (k < 5 ? vec2(k == 1 ? 0.55 : (k == 2 ? -0.55 : 0.0), k == 3 ? 0.55 : (k == 4 ? -0.55 : 0.0))
                                                        : vec2(k == 5 ? 1.65 : (k == 6 ? -1.65 : 0.0), k == 7 ? 1.65 : (k == 8 ? -1.65 : 0.0)));
                float ck = k == 0 ? c : texture(uClass, uv + off / 258.0).r * 255.0;
                float wk = k == 0 ? 2.0 : (k < 5 ? 1.0 : 0.5);
                if (ck > 3.5 && ck < 4.5) wgt.x += wk; else if (ck > 4.5 && ck < 5.5) wgt.y += wk;
                else if (ck > 5.5 && ck < 6.5) wgt.z += wk; else if (ck > 7.5) wFond += wk; else if (ck > 6.5) wgt.w += wk;
            }
            float wsum = max(wgt.x + wgt.y + wgt.z + wgt.w + wFond, 1.0);
            alb = (albAsphalt * wgt.x + albConcrete * wgt.y + albBallast * wgt.z + albParking * wgt.w + albFond * wFond) / wsum;
            rough = (0.92 * (wgt.x + wgt.w) + 0.85 * wgt.y + 1.0 * wgt.z + 0.80 * wFond) / wsum;
            tn = mix(tnW, tnB, wgt.z / wsum); soft = 1.0 - 0.8 * wgt.z / wsum;
            float wet = smoothstep(0.8, 0.55, cov);
            alb = mix(alb, alb * 0.55, wet); rough = mix(rough, 0.18, wet);
        } else {
            // paving: trachyte masegni with zones of herring-bone and old brick (campi), worn by footfall
            float z1 = fbm(q * 0.006 + 3.1), z2 = fbm(q * 0.011 + 8.7);
            float layer = z1 > 0.62 ? 23.0 : (z2 > 0.66 ? 24.0 : (z2 < 0.3 ? 25.0 : 22.0));
            vec4 g = matSample(q / layerScale(layer), layer, vec3(1.0), tn);
            alb = g.rgb * (0.72 + 0.22 * fbm(q * 0.05)); rough = g.a; joint = smoothstep(0.055, 0.135, dot(g.rgb, vec3(0.3, 0.59, 0.11)));
            // no two courses alike: blocks relaid at different times, paths worn pale by feet, dark where water stands; seen from the water it is what tells stone from a grey sheet
            highp vec2 sl = q * vec2(0.76923, 1.53846); sl.x += 0.5 * mod(floor(sl.y), 2.0); vec2 sj = abs(fract(sl) - 0.5) * vec2(1.3, 0.65); vec2 sp = max(fwidth(q) * 0.7, vec2(0.004));
            alb *= 1.0 - 0.42 * max(smoothstep(0.638 - sp.x, 0.644 + sp.x, sj.x) * clamp(0.03 / sp.x, 0.0, 1.0), smoothstep(0.313 - sp.y, 0.319 + sp.y, sj.y) * clamp(0.03 / sp.y, 0.0, 1.0));
            alb *= (0.70 + 0.60 * hash21(floor(sl) + 7.0)) * (0.66 + 0.68 * smoothstep(0.32, 0.68, fbm(q * 0.13 + 2.3))) * (0.82 + 0.36 * hash21(floor(q * vec2(0.19, 0.23)) + 3.0));
            {   // the Piazza and the Piazzetta: Istrian lines laid in long rectangles along the square (Tirali, 1723)
                vec2 c = vec2(dot(q, vec2(0.927, 0.375)), dot(q, vec2(-0.375, 0.927))); float inSq = step(length(q - vec2(20.0, -18.0)), 92.0) * step(q.y, 60.0);
                vec2 g2 = abs(fract(c / vec2(5.2, 15.6)) - 0.5) * vec2(5.2, 15.6); float ln = max(smoothstep(0.24, 0.20, g2.x), smoothstep(0.24, 0.20, g2.y)) * inSq;
                // and the Riva degli Schiavoni's: a line along the water every few metres, one across it every twenty
                vec2 rv = vec2(dot(q, vec2(0.994, 0.109)), dot(q, vec2(-0.109, 0.994))); float onR = step(118.0, q.x) * step(q.x, 560.0) * step(abs(rv.y + 52.0), 46.0); vec2 g3 = abs(fract(rv / vec2(19.0, 6.4)) - 0.5) * vec2(19.0, 6.4); ln = max(ln, max(smoothstep(0.24, 0.19, g3.x), smoothstep(0.20, 0.16, g3.y)) * onR);
                alb = mix(alb, vec3(0.40, 0.375, 0.32) * (0.7 + 0.5 * fbm(q * 0.7)), ln * 0.9); }
            alb = mix(alb, alb * vec3(1.16, 1.05, 0.90), smoothstep(0.35, 0.65, fbm(q * 0.031 + 21.0)) * 0.8);
            // the edge of every quay: long blocks of Istrian stone, white and rubbed
            float edge = smoothstep(0.80, 0.77, cov);
            if (edge > 0.0) { vec3 tnE; vec4 is = matSample(q / 1.8, 15.0, vec3(0.98), tnE); alb = mix(alb, is.rgb * (0.78 + 0.22 * fbm(q * 0.8)) * (1.0 - 0.45 * smoothstep(0.022, 0.012, abs(cov - 0.785))), edge); rough = mix(rough, is.a, edge); tn = mix(tn, tnE, edge); joint = mix(joint, 1.0, edge); }
        }
    }
    // the rain on it: the joints fill first and dry last, the backs of the stones the other way round; where the ground dips
    // the water stands (a tenth to a fifth of the paving, once it is soaked)
    vec3 streak = vec3(0.0); float wetAll = 0.0; bool wetNow = uMarshPass < 0.5 && uWet * uWetK > 0.004;
    if (wetNow) {
        float open = soft * (1.0 - shed(vW));
        float w = open * smoothstep(0.0, 1.0, clamp(uWet * 1.75 - 0.75 * (0.6 * joint + 0.4 * smoothstep(0.35, 0.65, fbm(q * 0.31 + 5.3))), 0.0, 1.0));
        float pool = open * smoothstep(0.585, 0.635, fbm(q * 0.21 + 17.7)) * smoothstep(0.45, 0.95, uWet);
        alb *= 1.0 - 0.42 * max(w, pool) - 0.22 * pool; rough = mix(mix(rough, max(0.12, rough * 0.30), w), 0.05, pool);
        wetAll = w; tn = mix(tn, vec3(0.0, 0.0, 1.0), max(0.40 * w, 0.96 * pool)); gTown = w * (1.0 - 0.22 * pool);
    }
    vec3 n = perturb(vec3(0, 0, 1), vec3(1, 0, 0), vec3(0, 1, 0), tn, 0.9);
    if (wetNow) {
        vec3 dn = fwidth(n); rough = sqrt(min(rough * rough + 0.35 * min(dot(dn, dn), 0.25), 1.0));       // stones smaller than a pixel: a softer shine, not a sparkling one
        streak = lampStreak(n, rough, uv) * wetAll;
    }
    o = vec4(fogWet(light(alb, n, vW, rough, 0.95, 0.04) + streak + (uMarshPass < 0.5 ? lampGlow(alb, vW, 0.32) + alb * boatRad(vW, n) + vec3(1.0, 0.59, 0.24) * uLamp * mk.b * (alb + vec3(0.18 - 0.11 * wetAll)) * 2.4 : vec3(0.0)), vW), 1.0);
}
"""

    // ------------------------------------------------------------------ water (shared wave field + planar reflection)
    private const val FIELD = """
uniform highp sampler2D uField;
uniform highp sampler2D uFarField;
uniform vec3 uFieldBox;
uniform vec3 uFarFieldBox;
uniform vec2 uFieldBlend;
out mediump vec4 vField;
out mediump float vBroadWake;
out mediump float vWakeCrown;
float wakeAt(highp sampler2D tex,vec2 uv) { return (textureLod(tex,uv,0.0).r*255.0-128.0)/192.0; }
vec4 broadWake(vec2 p) {
    if (uFarFieldBox.z <= 0.0) return vec4(0.0);
    vec2 uv = (p-uFarFieldBox.xy)*uFarFieldBox.z;
    vec2 d = abs(uv-0.5);
    float edge = max(d.x,d.y);
    if (edge >= 0.5) return vec4(0.0);
    vec2 cell = vec2(2.0*uFarFieldBox.z,0.0);
    // Four metres between samples, so use a quarter of the difference
    // to produce the same physical slope units as the close field.
    float r = wakeAt(uFarField,uv+cell), l = wakeAt(uFarField,uv-cell);
    float t = wakeAt(uFarField,uv+cell.yx), b = wakeAt(uFarField,uv-cell.yx);
    float h = wakeAt(uFarField,uv);
    vec2 g = 0.25*vec2(r-l,t-b);
    float taper = 1.0-smoothstep(0.5-15.0*uFarFieldBox.z,0.5,edge);
    return vec4(g,h,0.25*(4.0*h-r-l-t-b))*taper;
}
float displace(vec2 p) {
    vField = vec4(0.0);
    vBroadWake = 0.0;
    vWakeCrown = 0.0;
    if (uFieldBox.z <= 0.0) return 0.0;
    vec4 result = vec4(0.0);
    float crown = 0.0;
    vec2 uv = (p-uFieldBox.xy)*uFieldBox.z;
    vec2 d = abs(uv-0.5);
    float outer = uFarFieldBox.z > 0.0 ? smoothstep(uFieldBlend.x,uFieldBlend.y,max(d.x,d.y)/uFieldBox.z) : 0.0;
    if (outer < 1.0 && all(lessThan(d,vec2(0.5)))) {
        vec2 cell = vec2(0.5*uFieldBox.z,0.0);
        vec2 hw = textureLod(uField,uv,0.0).rg;
        float h = (hw.r*255.0-128.0)/192.0;
        float r = wakeAt(uField,uv+cell), l = wakeAt(uField,uv-cell);
        float t = wakeAt(uField,uv+cell.yx), b = wakeAt(uField,uv-cell.yx);
        result = vec4(r-l,t-b,h,hw.g);
        crown = (4.0*h-r-l-t-b)*4.0;
    }
    if (outer > 0.0) {
        vec4 far = broadWake(p);
        result = mix(result,vec4(far.xyz,0.0),outer);
        crown = mix(crown,far.w,outer);
    }
    vWakeCrown = crown;
    vBroadWake = outer;
    vField = result;
    return result.z;
}
"""
    val WATER_VS = """#version 300 es
layout(location=0) in vec3 aPos;
uniform mat4 uVP; uniform vec3 uCenter; uniform float uTime; uniform float uWaveAmp; uniform float uGridHalf;

uniform vec4 uBoat; uniform vec2 uHull;          // the player's hull: x, y, heading, speed ; half length, half beam
out vec3 vW; out float vFade;
uniform mat4 uMirrorVP; out highp vec3 vMirrorClip;
$FIELD
${Waves.glsl()}
void main() {
    vec3 w = aPos + vec3(uCenter.xy, 0.0);
    float edge = max(abs(aPos.x), abs(aPos.y)) / uGridHalf;
    vFade = 1.0 - smoothstep(0.7, 1.0, edge);
    w.z = waveH(w.xy, uTime, uWaveAmp) * vFade + displace(w.xy);
    vW = w; vMirrorClip = (uMirrorVP * vec4(vW, 1.0)).xyw; gl_Position = uVP * vec4(w, 1.0);
}
"""
    val WATER_FS = """#version 300 es
precision highp float;
$COMMON
${Waves.glsl()}
in vec3 vW; in float vFade;
in mediump vec4 vField;
in mediump float vBroadWake;
in mediump float vWakeCrown;
uniform sampler2D uRefl; uniform vec2 uScreen; uniform float uWaveAmp;

uniform sampler2D uWaterN;                       // tileable ripple slopes (rg), baked once at start-up

uniform vec4 uBoat; uniform vec2 uHull;          // x, y, heading, speed ; half length, half beam
out vec4 o;

// round the prop of the boat you drive the water is clear enough to see it turn under the surface (the frame is blended
// there: what is under shows through, tinted by the water). Off (w 0) when there is no prop to show
uniform highp vec4 uPropC;
float propClear(highp vec3 w) {
    if (uPropC.w <= 0.0) return 0.0;
    float d = length(w.xy - uPropC.xy);
    return (1.0 - smoothstep(0.25, 0.85, d)) * 0.68;
}
vec2 ripple(vec2 uv) { return texture(uWaterN, uv).rg * 2.0 - 1.0; }
// the rain on the water: how hard (0: dry, or switched off). Squares of 25 cm, each with a drop at a moment and a place of its
// own: a ring grows to 6-10 cm in six tenths of a second and is gone. Two layers, turned, so that the squares can't be seen.
// Gives the slope the rings add ; splash: the white dot where a drop has just struck
uniform float uRain;
vec2 rings(highp vec2 p, highp float t, float many, float px, inout float splash) {
    highp vec2 q = p * 4.0, c = floor(q); float h = hash21(c);
    highp float k = t * 1.15 + h * 7.0, turn = floor(k); float age = float(k - turn) / 0.69;
    highp vec2 id = c + mod(turn, 251.0) * vec2(3.17, 7.71);
    if (age >= 1.0 || hash21(id + 31.7) > many) return vec2(0.0);
    vec2 at = vec2(hash21(id), hash21(id + 11.3)) - 0.5; vec2 d = (vec2(q - c) - 0.5 - at * 0.2) * 0.25;
    float l = length(d), big = 0.06 + 0.04 * h, w = max(0.0075, px), x = (l - big * sqrt(age)) / w;
    splash += smoothstep(0.22, 0.05, age) * smoothstep(max(0.010, px), 0.004, l);
    return d / max(l, 0.002) * (-1.5 * x * exp(-x * x) * (1.0 - age) * (1.0 - age) * min(1.0, 0.012 / w));
}

// the boat's lights on the water: the beam's pool and its glints on the ripples, the glow, and the underwater LEDs -
// coloured light under the surface round the hull, broken into moving caustics (two drifting layers of the ripple map)
uniform highp vec4 uSub; uniform mediump vec4 uSubC;      // boat x, y, heading, power ; colour, half length
uniform highp vec4 uWash;                                // under the helicopter: x, y, how wide, how hard the air comes down
vec3 boatOnWater(highp vec3 wpos, vec3 n, vec3 v) {
    vec3 c = vec3(0.0);
    if (uHeadP.w > 0.0) {
        highp vec3 L; float b = beamOn(uHeadP, uHeadD, wpos, L);
        vec3 hh = normalize(L + v);
        float sp = pow(max(dot(n, hh), 0.0), 90.0) * 6.0 + pow(max(dot(n, hh), 0.0), 14.0) * 0.12;
        c += vec3(1.0, 0.95, 0.86) * (b * (0.05 * max(dot(n, L), 0.0) + sp)) + vec3(0.62, 0.92, 0.74) * (b * uBeamCut * (0.30 + 0.5 * max(dot(n.xy, L.xy), 0.0)));   // the green of the water comes up in it
    }
    if (uHead2P.w > 0.0) {
        highp vec3 L; float b = beamOn(uHead2P, uHead2D, wpos, L);
        vec3 hh = normalize(L + v);
        float sp = pow(max(dot(n, hh), 0.0), 60.0) * 3.0 + pow(max(dot(n, hh), 0.0), 10.0) * 0.12;
        c += vec3(0.86, 0.96, 1.0) * (b * sp) + vec3(0.60, 0.94, 0.82) * (b * (0.36 + 0.5 * max(dot(n.xy, L.xy), 0.0)));
    }
    if (uBoatG.w > 0.0) {
        highp vec3 L = uBoatG.xyz - wpos; highp float d2 = max(dot(L, L), 0.01); L *= inversesqrt(d2);
        vec3 hh = normalize(L + v);
        c += uBoatGC * (uBoatG.w * 5.0 / (d2 + 2.5)) * (0.05 + pow(max(dot(n, hh), 0.0), 40.0) * 2.0);
    }
    if (uSub.w > 0.0) {
        highp vec2 d = wpos.xy - uSub.xy; float ch = cos(uSub.z), sh = sin(uSub.z);
        highp vec2 l = vec2(d.x * ch + d.y * sh, -d.x * sh + d.y * ch);
        float hl = uSubC.w; vec2 q = max(abs(l) - vec2(hl * 0.8, hl * 0.26), 0.0);
        float out_ = length(q);
        float glow = exp(-out_ * 0.75) * (1.0 - smoothstep(hl * 0.15, hl * 0.6, out_));
        if (glow > 0.003) {
            highp vec2 p = wpos.xy;
            vec2 a = texture(uWaterN, p * 0.31 + vec2(uTime * 0.045, uTime * 0.028)).rg - 0.5;
            vec2 b = texture(uWaterN, p * 0.47 - vec2(uTime * 0.036, -uTime * 0.052)).rg - 0.5;
            float k1 = clamp(1.0 - abs(a.x + b.y) * 4.0, 0.0, 1.0); float k2 = clamp(1.0 - abs(a.y - b.x) * 4.0, 0.0, 1.0);
            float cau = k1 * k1 * k1 * k1 + 0.6 * k2 * k2 * k2 * k2;
            c += uSubC.rgb * (uSub.w * glow * (0.30 + 1.6 * cau));
        }
    }
    return c;
}
in highp vec3 vMirrorClip;
void main() {
    highp vec2 mirrorUV = 0.5 + 0.5 * vMirrorClip.xy / max(vMirrorClip.z,0.001);
    vec2 p = vW.xy;
    float wakeSlope = length(vField.xy);
    float face = smoothstep(0.04,0.26,wakeSlope);
    float broadFace = vBroadWake * smoothstep(0.012,0.085,wakeSlope);
    vec2 g = waveG(p, uTime, uWaveAmp) * max(vFade, 0.35) * (1.0-0.62*face) * (1.0-0.64*broadFace);
    g += vField.xy * mix(1.30,1.90,vBroadWake);
    float wakeE = clamp(length(vField.xy)*2.5 + vField.w,0.0,1.0);
    // churned water right next to a moving hull (no mirror beside a boat at speed)
    {
        vec2 d = p - uBoat.xy; float ch = cos(uBoat.z), sh = sin(uBoat.z);
        vec2 l = vec2(d.x * ch + d.y * sh, -d.x * sh + d.y * ch);
        float outD = max(abs(l.x) - uHull.x, abs(l.y) - uHull.y);
        wakeE = max(wakeE, (1.0 - clamp(outD / 3.0, 0.0, 1.0)) * clamp(uBoat.w / 8.0, 0.0, 1.0) * 1.3);
    }

    // wake waves carry short, steep wavelets: much rougher surface where the wake energy is
    if (wakeE > 0.01) g += (ripple(p * 0.55 + vec2(uTime * 0.13, -uTime * 0.09)) * 0.16 + ripple(p * 1.1 - vec2(uTime * 0.11, uTime * 0.16)) * 0.09) * wakeE;

    g += (ripple(p * 0.085 + vec2(uTime * 0.021, uTime * 0.012)) * 0.075 + ripple(p * 0.23 - vec2(uTime * 0.017, -uTime * 0.03)) * 0.045);
    // the air from the rotor: beaten flat in the middle, ruffled in rings that run outward
    if (uWash.w > 0.01) { highp vec2 wd = p - uWash.xy; highp float wq = length(wd); float wk = uWash.w * exp(-wq * wq / (uWash.z * uWash.z));
        if (wk > 0.01) { vec2 wn = vec2(wd / max(wq, 0.5)); highp float ph = wq * 1.7 - uTime * 10.0; g += (wn * (sin(ph) * 0.09 + sin(ph * 2.3 + 1.0) * 0.05) * smoothstep(1.0, 7.0, wq) + (ripple(p * 0.42 - wn * fract(uTime * 0.25) * 2.0) * 0.22 + ripple(p * 0.9 - wn * uTime * 0.02) * 0.16)) * wk; } }
    float drops = 0.0, rough = 0.0;
    if (uRain > 0.01) {
        float px = length(fwidth(p)), fall = uRain * (1.0 - shed(vW)); highp float bd = distance(p, uBoat.xy);
        // near the boat its rings, one by one; further off they are too small to see: a rougher water, that blurs what it mirrors
        float near = (1.0 - smoothstep(11.0, 15.0, float(bd))) * (1.0 - smoothstep(0.035, 0.10, px));
        rough = fall * mix(1.0, 0.45, near);
        if (near * fall > 0.01) {
            float many = 0.05 + 0.80 * fall * fall; highp vec2 p2 = vec2(p.x * 0.8253 - p.y * 0.5646, p.x * 0.5646 + p.y * 0.8253) + 0.137;
            g += (rings(p, uTime, many, px, drops) + rings(p2, uTime * 0.93 + 3.3, many, px, drops)) * (0.85 * near);
            drops *= smoothstep(0.55, 0.9, fall) * (1.0 - smoothstep(4.5, 6.0, float(bd)));
        }
    }
    vec3 n = normalize(vec3(-g, 1.0));
    vec3 v = normalize(uCam - vW);
    float nv = max(dot(n, v), 0.0);
    float wx5 = clamp(1.0 - nv, 0.0, 1.0); float fres = 0.02 + 0.98 * wx5 * wx5 * wx5 * wx5 * wx5;
    // what a ripple does to the mirror image: tilted towards you or away it throws it far up and down the screen, tilted
    // sideways hardly at all, the less the flatter you look (that is what draws a lamp out into a long broken streak on
    // a canal at night). It can't show what is under the horizon: no further up than the horizon is
    vec3 dn = fwidth(n); float nvar = dot(dn, dn);          // how much of the ripple is lost inside this pixel
    vec2 away = normalize(vW.xy - uCam.xy + 1e-4);
    float even = 1.0 / (1.0 + 1400.0 * nvar);               // far off the ripples blur the light instead of throwing it about
    float calm = even * (1.0 + 1.2 * wakeE);
    float tip = dot(n.xy, away) * 0.26 * calm, side = (n.x * away.y - n.y * away.x) * (0.018 + 0.16 * v.z) * calm;
    vec2 push = vec2(clamp(side, -0.04, 0.04), clamp(tip, -0.12, min(0.12, 0.45 * v.z)));
    vec2 smear = vec2(0.0, 0.004 + min(0.026, 0.50 * sqrt(nvar)));
    vec2 suv = mirrorUV + push;
    vec3 refl;
    if (rough > 0.01) {      // five looks instead of three, wider: the palaces go soft, a lamp's streak stays a streak
        smear.y += 0.020 * rough; vec2 sx = vec2(0.0055 * rough, 0.0);
        refl = 0.24 * texture(uRefl, suv).rgb + 0.21 * (texture(uRefl, suv + smear * 0.55 + sx).rgb + texture(uRefl, suv - smear * 0.6 - sx).rgb)
             + 0.17 * (texture(uRefl, suv + smear * 1.15 - sx).rgb + texture(uRefl, suv - smear * 1.3 + sx).rgb);
        fres *= 1.0 - 0.22 * rough;
    } else refl = 0.4 * texture(uRefl, suv).rgb + 0.3 * (texture(uRefl, suv + smear * 0.8).rgb + texture(uRefl, suv - smear).rgb);
    float sh = sunShadow(vW, vec3(0, 0, 1));
    vec3 deep = vec3(0.008, 0.026, 0.021);
    float crest = clamp(dot(n.xy, -uSunDir.xy) * 4.0 + 0.3, 0.0, 1.0);
    vec3 scatter = vec3(0.020, 0.058, 0.040) * (0.4 + 0.6 * crest) * (0.45 + 0.55 * sh);
    vec3 body = (deep + scatter) * (uSkyAmb * 1.2 + uSunCol * 0.25 * sh);
    vec3 col = mix(body, refl, fres);
    vec3 h = normalize(uSunDir + v);
    float nh = max(dot(n, h), 0.0);
    // specular anti-aliasing: where the normal changes within a pixel (distance, ripples, the camera turning) the
    // sun's highlight widens and dims instead of sparkling pixel to pixel
    float sk = 1.0 / (1.0 + 900.0 * nvar);
    float p1 = max(600.0 * sk, 30.0);
    float spec = pow(nh, p1) * 40.0 * (p1 / 600.0) + pow(nh, max(80.0 * sk, 12.0)) * 0.6 * max(sk, 0.35);
    col += uSunCol * spec * sh * fres * 4.0;
    // Shade the displaced faces even in overcast light. Broken foam is limited to crests.
    float ridge = smoothstep(0.044,0.225,vField.z);
    float hollow = smoothstep(0.09,0.38,-vField.z);
    col *= 1.0 - 0.13*hollow;
    // Shade the sloping water faces even in soft light, without turning
    // this extra contour into a band of crest foam.
    float slopeShade = clamp(dot(vField.xy, -uSunDir.xy)*2.1,-0.5,0.5);
    col *= 1.0 + 0.44*slopeShade*max(face,broadFace);
    // Reflected light reveals the fine crests even when they don't break.
    float litFace = clamp(dot(n.xy, -uSunDir.xy)*2.1 + 0.48,0.1,1.0);
    col += vec3(0.064,0.093,0.108)*ridge*(0.47+0.53*litFace)*(0.65+0.35*sh);
    // Keep broad crests visible in the reflections without extending foam
    // or the short ripple pattern into the low-resolution field.
    float broadRidge = vBroadWake * smoothstep(0.018,0.165,vField.z);
    col += vec3(0.052,0.081,0.094)*broadRidge*(0.40+0.60*litFace)*(0.65+0.35*sh);
    // The finer foam stops resolving before the large swells. Fade it by
    // distance instead of making the far crests flicker as white lines.
    float fineDetail = 1.0-smoothstep(44.0,105.0,length(uCam-vW));
    float outsideWash = 1.0-smoothstep(0.11,0.43,vField.w);
    float crown = smoothstep(0.045,0.31,vWakeCrown)*smoothstep(0.025,0.19,vField.z)*outsideWash;
    float saddle = smoothstep(0.035,0.29,-vWakeCrown)*smoothstep(0.025,0.18,-vField.z)*outsideWash;
    col *= 1.0 - 0.15*saddle;
    col += vec3(0.057,0.078,0.090)*crown*(0.48+0.52*litFace);
    float breaking = max(0.63*ridge*smoothstep(0.045,0.23,wakeSlope),0.62*crown)*fineDetail;
    vec2 flecks = ripple(p*0.65+vec2(uTime*0.025,-uTime*0.043));
    float lace = smoothstep(-0.14,0.68,flecks.x*0.59+flecks.y*0.41);
    float air = max(smoothstep(0.025,0.68,vField.w),0.39*smoothstep(0.009,0.18,vField.w));
    float foam = breaking*(0.064+0.34*lace) + air*(0.22+0.32*lace);
    // the foot of a wall: the water beside the stone is darker (it mirrors wet, green stone and its own shade), and where a wave
    // or a wake arrives a thin broken line of foam runs along it - never a constant white outline
    if (uShoreAt.w > 0.0) {
        highp vec2 bt = (p - uShoreAt.xy) * uShoreAt.z; float bank = min(bt.x, bt.y) < 0.01 || max(bt.x, bt.y) > 0.99 ? 0.0 : smoothstep(0.04, 0.55, textureLod(uShoreT, bt, 0.0).r);
        if (bank > 0.0) { col *= 1.0 - 0.36 * bank; float beat = smoothstep(0.030, 0.16, abs(vField.z) + 0.6 * wakeSlope + 0.25 * vField.w); foam = max(foam, bank * beat * smoothstep(0.25, 0.75, lace) * 0.42 * fineDetail); }
    }
    col = mix(col, (uSkyAmb+0.38*uSunCol*sh)*(0.72+0.12*air), foam);
    col += boatOnWater(vW, n, v) * (1.0 - 0.6 * foam);
    if (drops > 0.0) col += (uSkyAmb + 0.25 * uSunCol) * (0.55 * min(drops, 1.0));
    o = vec4(fogBare(col, vW), 1.0 - propClear(vW) * (1.0 - foam));
}
"""

    // ------------------------------------------------------------------ GPU wake simulation (one step per draw, ping-pong)
    const val WAKESIM_VS = """#version 300 es
layout(location=0) in vec2 aPos;
void main() { gl_Position = vec4(aPos, 0.0, 1.0); }
"""
    const val WAKESIM_FS = """#version 300 es
precision highp float;
precision highp int;
uniform highp sampler2D uState;      // r height, g previous height, b foam, a aeration (nearest)
uniform lowp sampler2D uSolid;       // r > 0.5: land / quay wall
uniform int uN; uniform float uCell; uniform vec2 uOrigin; uniform ivec2 uShift;
uniform float uDt; uniform float uK; uniform float uBeta; uniform float uNu; uniform float uDamp; uniform float uSpongeMin;
uniform float uFoamDiff; uniform float uAerDiff;
uniform vec4 uB0; uniform vec4 uB0b; uniform vec4 uB1; uniform vec4 uB1b; uniform vec2 uHull;
uniform vec4 uSplat[16]; uniform int uNSplat;
// ACTV boats inside the window: pose now / one step ago (x, y, heading, depth), (throttle, 0, speed, 0), half size
uniform vec4 uV0[4]; uniform vec4 uV0b[4]; uniform vec4 uV1[4]; uniform vec2 uVH[4]; uniform int uNV;
out vec4 o;
const float PI = 3.14159265;
vec4 S(ivec2 c) { c += uShift; if (c.x < 0 || c.y < 0 || c.x >= uN || c.y >= uN) return vec4(0.0); return texelFetch(uState, c, 0); }
// hull "occupancy" (displacement depth) at world point p for a boat pose: B = x, y, heading, depth; Bb = throttle, planing
float occH(vec4 B, vec4 Bb, vec2 p, vec2 hull) {
    vec2 d = p - B.xy; float ch = cos(B.z), sh = sin(B.z);
    float lx = d.x * ch + d.y * sh, ly = -d.x * sh + d.y * ch;
    float hl = hull.x, hb = hull.y;
    if (B.w <= 0.0 || abs(lx) > hl + 7.0 || abs(ly) > hl + 7.0) return 0.0;
    if (lx < -hl) {
        // behind the transom: the outboard throws water up into a mound, then it falls into a hollow
        float bk = -hl - lx;
        float qm = ly / (hb * 0.45), qh = ly / (hb * 0.95);
        float latM = max(0.0, 1.0 - qm * qm), latH = max(0.0, 1.0 - qh * qh);
        if (latH <= 0.0 || bk > 6.5) return 0.0;
        float thr = abs(Bb.x), pl = Bb.y;
        float mound = (0.05 + 0.10 * pl) * thr * (bk < 2.0 ? sin(PI * bk / 2.0) : 0.0) * latM;
        float hollow = (0.07 + 0.10 * pl) * thr * (bk >= 2.0 ? sin(PI * (bk - 2.0) / 4.5) : 0.0) * latH;
        return hollow - mound;
    }
    float t = clamp(lx / hl, -1.0, 1.0);
    float beam = hb * (t > 0.0 ? sqrt(max(0.0, 1.0 - t * t * t)) : 1.0);
    float outD = max(abs(lx) - hl, abs(ly) - beam);
    if (outD > 0.4) return 0.0;
    float aft = 1.0 - Bb.y * 0.6 * max(0.0, t);
    float qi = ly / (beam + 0.8);
    float inside = max(0.0, 1.0 - qi * qi) * (1.0 - t * t * 0.3);
    float soft = outD > 0.0 ? pow(1.0 - outD / 0.4, 2.0) : 1.0;
    return B.w * inside * aft * soft;
}
float occ(vec4 B, vec4 Bb, vec2 p) { return occH(B, Bb, p, uHull); }
void main() {
    ivec2 c = ivec2(gl_FragCoord.xy);
    vec2 p = uOrigin + (vec2(c) + 0.5) * uCell;
    vec4 s0 = S(c);
    vec4 sE = S(c + ivec2(1, 0)), sW = S(c - ivec2(1, 0)), sN = S(c + ivec2(0, 1)), sS = S(c - ivec2(0, 1));
    float dg = S(c + ivec2(1, 1)).r + S(c + ivec2(-1, 1)).r + S(c + ivec2(1, -1)).r + S(c + ivec2(-1, -1)).r;
    float d2 = S(c + ivec2(2, 0)).r + S(c - ivec2(2, 0)).r + S(c + ivec2(0, 2)).r + S(c - ivec2(0, 2)).r;
    float u0 = s0.r, up0 = s0.g;
    float n4 = sE.r + sW.r + sN.r + sS.r;
    float lap = n4 - 4.0 * u0;
    float lap2 = 20.0 * u0 - 8.0 * n4 + 2.0 * dg + d2;           // biharmonic: weak dispersion (short waves lag)
    float lapP = sE.g + sW.g + sN.g + sS.g - 4.0 * up0;
    float v = 2.0 * u0 - up0 + uK * lap + uBeta * lap2 + uNu * (lap - lapP);
    // moving hull: its change of footprint is a volume-conserving height displacement (no velocity kick)
    float dOcc = occ(uB0, uB0b, p) - occ(uB1, uB1b, p);
    float gateV = 0.0;
    for (int k = 0; k < 4; k++) {
        if (k >= uNV) break;
        if (distance(p, uV0[k].xy) > uVH[k].x + 9.0) continue;
        dOcc += occH(uV0[k], uV0b[k], p, uVH[k]) - occH(uV1[k], uV0b[k], p, uVH[k]);
        gateV = max(gateV, 1.0 - clamp((distance(p, uV0[k].xy) - uVH[k].x - 4.0) / 10.0, 0.0, 1.0) * step(0.8, uV0b[k].z));
    }
    v -= dOcc; float uc = u0 - dOcc;
    int edge = min(min(c.x, c.y), min(uN - 1 - c.x, uN - 1 - c.y));
    v *= edge < 16 ? mix(uSpongeMin, uDamp, float(edge) / 16.0) : uDamp;
    if (edge == 0) { v = 0.0; uc = 0.0; }
    bool solid = texelFetch(uSolid, c, 0).r > 0.5;
    // foam: breaking crests near the boat; fresh white foam bleaches fast, aeration lingers and spreads
    float steep = length(vec2(sE.r - sW.r, sN.r - sS.r)) / (2.0 * uCell);
    float fAvg = (sE.b + sW.b + sN.b + sS.b) * 0.25;
    float f0 = s0.b + (fAvg - s0.b) * uFoamDiff;
    float q = 1.0 - min(f0, 1.0);
    float gate = max(1.0 - clamp((distance(p, uB0.xy) - 10.0) / 10.0, 0.0, 1.0), gateV);
    float f = f0 * exp(-uDt / (1.1 + 4.0 * q * q)) + (max(0.0, steep - 0.12) * 3.0 + max(0.0, u0 - 0.16) * 3.0) * uDt * gate;
    float aAvg = (sE.a + sW.a + sN.a + sS.a) * 0.25;
    float a = (s0.a + (aAvg - s0.a) * uAerDiff) * exp(-uDt / 25.0);
    for (int k = 0; k < 16; k++) {
        if (k >= uNSplat) break;
        vec4 sp = uSplat[k];
        float dd = distance(p, sp.xy) / sp.z;
        if (dd < 1.0) { float w = sp.w * (1.0 - dd * dd); f += w; a = min(1.0, a + w * 0.5); }
    }
    if (solid) { v = 0.0; f = 0.0; a = 0.0; }
    // never let a bad value live on: one NaN or runaway cell spreads over the whole grid in a second, and the water
    // mesh displaced by it shoots up into black walls. Reset it, and keep heights physical (a wake is centimetres)
    if (isnan(v) || isinf(v) || isnan(uc) || isinf(uc)) { v = 0.0; uc = 0.0; }
    if (isnan(f) || isinf(f)) f = 0.0;
    if (isnan(a) || isinf(a)) a = 0.0;
    o = vec4(clamp(v, -1.0, 1.0), clamp(uc, -1.0, 1.0), clamp(f, 0.0, 1.0), clamp(a, 0.0, 1.0));
}
"""

    // ------------------------------------------------------------------ wake foam ribbons
    const val WAKE_VS = """#version 300 es
layout(location=0) in vec3 aPos; layout(location=1) in vec3 aInfo;
uniform mat4 uVP; uniform vec3 uCam;
out vec3 vW; out vec3 vI;
// pulled slightly toward the camera so the wave surface between ribbon vertices never cuts through the foam
void main() { vW = aPos; vI = aInfo; gl_Position = uVP * vec4(aPos + normalize(uCam - aPos) * 0.18, 1.0); }
"""
    val WAKE_FS = """#version 300 es
precision highp float;
$COMMON
in vec3 vW; in vec3 vI;
out vec4 o;
void main() {
    // lacy foam: coverage threshold drops with intensity, so fresh wash is solid white and old wake breaks into lace
    float across = abs(vI.y);
    float prof = 1.0 - smoothstep(0.35, 1.0, across);
    float I = clamp(vI.z, 0.0, 1.3) * prof;
    vec2 q = vW.xy;
    float lace = fbm(q * 0.85 + vec2(vI.x * 0.07, uTime * 0.04)) * 0.62 + noise(q * 3.6) * 0.30 + noise(q * 9.0) * 0.12;
    float thr = 1.10 - I * 0.56;
    float foam = smoothstep(thr - 0.06, thr + 0.10, lace);
    float milk = I * 0.22;                                  // aerated, lighter water around the foam
    float a = max(foam * 0.92, milk * 0.5);
    if (a < 0.015) discard;
    float sh = sunShadow(vW, vec3(0, 0, 1));
    vec3 white = vec3(0.80, 0.83, 0.82) * (uSunCol * 0.6 * sh + uSkyAmb * 1.1);
    vec3 aer = vec3(0.10, 0.24, 0.20) * (uSunCol * 0.35 * sh + uSkyAmb * 1.2);
    vec3 c = mix(aer, white, foam);
    o = vec4(fog(c, vW), a);
}
"""

    // ------------------------------------------------------------------ spray particles (point sprites)
    const val SPRAY_VS = """#version 300 es
layout(location=0) in vec3 aPos; layout(location=1) in vec3 aVel; layout(location=2) in vec2 aInfo; layout(location=3) in vec2 aCorner;
uniform mat4 uVP; uniform vec3 uCam;
out float vA; out vec3 vW; out vec2 vC; out float vSize;
void main() {
    // camera-facing quad stretched along the droplet's velocity (reads as a moving streak, not a dot)
    vec3 view = normalize(aPos - uCam);
    vec3 vel = aVel; vec3 vp = vel - view * dot(vel, view); float sp = length(vp);
    vec3 along = sp > 0.2 ? vp / sp : normalize(cross(view, vec3(0.0, 0.0, 1.0)));
    vec3 side = normalize(cross(view, along));
    float size = aInfo.y;
    float stretch = 1.0 + min(sp * 0.03 / max(size, 0.03), 2.2);
    vec3 p = aPos + along * aCorner.y * size * stretch + side * aCorner.x * size;
    vW = p;
    p += normalize(uCam - p) * min(0.5, size * 2.0);   // keep the sprite from being cut by the water surface
    vA = aInfo.x; vC = aCorner; vSize = size;
    gl_Position = uVP * vec4(p, 1.0);
}
"""
    val SPRAY_FS = """#version 300 es
precision highp float;
$COMMON
uniform sampler2D uFoamT;
in float vA; in vec3 vW; in vec2 vC; in float vSize;
out vec4 o;
void main() {
    float r = dot(vC, vC);
    float ragged = r * (0.85 + 0.4 * texture(uFoamT, vC * 0.25 + vW.xy * 0.9).g);
    if (ragged > 1.0) discard;
    bool mist = vSize > 0.25;
    float near = smoothstep(1.2, 4.5, distance(vW, uCam));        // mist on the lens = full-screen overdraw: fade it
    float a = exp(-ragged * (mist ? 2.5 : 3.5)) * smoothstep(0.0, 0.3, vA) * (mist ? 0.08 * near : 0.38);
    if (a < 0.004) discard;
    float sh = sunShadow(vW, vec3(0, 0, 1));
    vec3 v = normalize(uCam - vW);
    float fwd = pow(max(dot(-v, uSunDir), 0.0), 6.0);       // droplets glow when backlit
    vec3 col = vec3(0.90, 0.94, 0.95) * (uSunCol * (0.55 + 1.4 * fwd) * sh + uSkyAmb * 1.25);
    o = vec4(fog(col, vW), a);
}
"""

    // ------------------------------------------------------------------ ACTV exhaust smoke (instanced soft puffs)
    const val SMOKE_VS = """#version 300 es
layout(location=0) in vec3 aPos; layout(location=1) in vec3 aInfo; layout(location=3) in vec2 aCorner;
uniform mat4 uVP; uniform vec3 uCam;
out vec3 vW; out vec2 vC; out float vA; out float vDark; out vec2 vT;
void main() {
    float dist = distance(aPos, uCam);
    // puffs right in front of the lens are the expensive ones (full-screen overdraw): fade them out and drop them
    float a = aInfo.y * smoothstep(3.0, 9.0, dist);
    if (a < 0.004) { gl_Position = vec4(2.0, 2.0, 2.0, 1.0); return; }
    vec3 view = (aPos - uCam) / dist;
    vec3 side = normalize(cross(view, vec3(0.0, 0.0, 1.0)));
    vec3 up = cross(side, view);
    vec3 p = aPos + (side * aCorner.x + up * aCorner.y) * aInfo.x;
    vW = p; vC = aCorner; vA = a; vDark = aInfo.z;
    // the noise drifts only slowly with the puff (a fast puff sliding through it flickered like a spark)
    vT = aCorner * 0.2 + aPos.xy * 0.015;
    gl_Position = uVP * vec4(p, 1.0);
}
"""
    val SMOKE_FS = """#version 300 es
precision highp float;
$COMMON
uniform sampler2D uFoamT; uniform float uEmisK;
in vec3 vW; in vec2 vC; in float vA; in float vDark; in vec2 vT;
out vec4 o;
void main() {
    float r = dot(vC, vC);
    float d = r * (0.8 + 0.5 * texture(uFoamT, vT).b);
    if (d > 1.0) discard;
    float a = (1.0 - d) * (1.0 - d) * vA;
    if (vDark < 0.0) {
        // fire (darkness sent as minus the heat): white-yellow at the core of a hot puff, orange to deep red as it
        // cools, glowing on its own; licks of flame from the noise texture
        float heat = -vDark;
        float core = (1.0 - d) * heat;
        vec3 c1 = mix(vec3(0.55, 0.06, 0.01), vec3(1.0, 0.36, 0.04), smoothstep(0.1, 0.55, core));
        vec3 fc = mix(c1, vec3(1.0, 0.85, 0.45), smoothstep(0.5, 0.95, core));
        // licks of flame: the noise read at a large scale and slowly (fast, fine flicker on small puffs looks like
        // sparks); the glow kept to a bright-but-dense fireball rather than white specks
        float flick = 0.88 + 0.24 * texture(uFoamT, vT * 0.6).g;
        float soot = smoothstep(0.55, 1.0, d) * (1.0 - heat);           // the cooler rim: dark, sooty
        o = vec4(fog(mix(fc * (1.3 + 4.5 * heat * heat) * flick * uEmisK, vec3(0.05, 0.04, 0.035), soot), vW), a * (0.7 + 0.3 * heat));
        return;
    }
    vec3 base = mix(vec3(0.62, 0.63, 0.64), vec3(0.16, 0.16, 0.17), vDark);
    o = vec4(fog(base * (uSunCol * 0.55 + uSkyAmb * 1.2), vW), a);
}
"""

    // ------------------------------------------------------------------ explosion puffs (baked atlas, tools/fx)
    // Instanced billboards sampling fx/blast_atlas.png (R density, G erosion, B baked top-light, A shape).
    // Rows: 0-1 smoke variants, 2 fire, 3 flame licks. Alpha erodes with age so smoke thins and evaporates
    // instead of just fading as a disc; fire is coloured from density x heat and drawn additive.
    const val BLAST_VS = """#version 300 es
layout(location=0) in vec3 aPos; layout(location=1) in vec3 aInfo; layout(location=2) in vec3 aSeed; layout(location=3) in vec2 aCorner;
uniform mat4 uVP; uniform vec3 uCam;
out vec3 vW; out vec2 vUv; out float vA; out float vDark; out float vT; out float vKind;
void main() {
    float dist = distance(aPos, uCam);
    float a = aInfo.y * smoothstep(2.5, 8.0, dist);
    if (a < 0.004) { gl_Position = vec4(2.0, 2.0, 2.0, 1.0); vUv = vec2(0.0); vW = aPos; vA = 0.0; vDark = 0.0; vT = 0.0; vKind = 0.0; return; }
    vec3 view = (aPos - uCam) / dist;
    vec3 side = normalize(cross(view, vec3(0.0, 0.0, 1.0)));
    vec3 up = cross(side, view);
    float c = cos(aSeed.y), sn = sin(aSeed.y);
    vec2 corner = mat2(c, -sn, sn, c) * aCorner;
    vec3 p = aPos + (side * corner.x + up * corner.y) * aInfo.x;
    float kind = floor(aSeed.z / 10.0 + 0.5);
    float cell = kind < 0.5 ? 8.0 + floor(aSeed.x * 3.99) : kind < 1.5 ? floor(aSeed.x * 7.99) : kind < 2.5 ? 12.0 + floor(aSeed.x * 3.99) : floor(aSeed.x * 7.99);
    vec2 cellXY = vec2(mod(cell, 4.0), floor(cell / 4.0));
    vUv = (cellXY + aCorner * 0.5 + 0.5) * 0.25;
    vW = p; vA = a; vDark = aInfo.z; vT = fract(aSeed.z); vKind = kind;
    gl_Position = uVP * vec4(p, 1.0);
}
"""
    val BLAST_FS = """#version 300 es
precision highp float;
$COMMON
uniform sampler2D uBlastT; uniform float uEmisK;
in vec3 vW; in vec2 vUv; in float vA; in float vDark; in float vT; in float vKind;
out vec4 o;
void main() {
    vec4 tx = texture(uBlastT, vUv);
    // erosion: as the puff ages the thin parts eat away first, so it breaks up and evaporates
    float erode = vT * vT * 0.85;
    float shape = smoothstep(erode, erode + 0.45, tx.a * (0.35 + 0.85 * tx.g));
    float a = shape * vA;
    if (a < 0.004) discard;
    if (vDark < 0.0) {
        float heat = -vDark;
        float core = tx.r * heat * (0.92 - vT * 0.42);
        vec3 c1 = mix(vec3(0.42, 0.03, 0.005), vec3(1.0, 0.32, 0.03), smoothstep(0.08, 0.5, core));
        vec3 fc = mix(c1, vec3(1.0, 0.82, 0.42), smoothstep(0.62, 1.0, core));
        fc = mix(fc, vec3(1.0, 0.97, 0.88), smoothstep(0.9, 1.25, core));
        float soot = smoothstep(0.5, 0.95, 1.0 - tx.r) * (1.0 - heat);
        vec3 col = mix(fc * (0.9 + 3.2 * heat * heat) * uEmisK, vec3(0.04, 0.035, 0.03), soot * 0.8);
        o = vec4(fog(col, vW), a * (0.3 + 0.32 * heat));
        return;
    }
    // smoke: baked top-light shading modulated by the scene sun/sky, warm underlight while young
    vec3 base = mix(vec3(0.58, 0.59, 0.60), vec3(0.09, 0.09, 0.10), vDark);
    float shade = 0.45 + 0.85 * tx.b;
    vec3 col = base * shade * (uSunCol * 0.5 + uSkyAmb * 1.25);
    col += vec3(1.0, 0.42, 0.12) * (1.0 - smoothstep(0.0, 0.35, vT)) * (1.0 - tx.b) * 0.55 * uEmisK;
    o = vec4(fog(col, vW), a * (0.35 + 0.65 * tx.r));
}
"""

    // ------------------------------------------------------------------ foam trails behind the ACTV boats
    val TRAIL_VS = """#version 300 es
layout(location=0) in vec2 aPos; layout(location=1) in vec3 aInfo;
uniform mat4 uVP; uniform vec3 uCenter; uniform float uTime; uniform float uWaveAmp; uniform float uWaveOn;
uniform sampler2D uWake; uniform vec3 uWakeO;
out vec3 vW; out vec3 vInfo;
${Waves.glsl()}
void main() {
    // the foam lies on the water as it is drawn: the same waves (fading out where the water mesh flattens) and
    // the same wake heights, a little above them, so the swell can't roll over it
    float z = 0.07;
    if (uWaveOn > 0.5) {
        vec2 d = abs(aPos - uCenter.xy); float e = max(d.x, d.y);
        float fade = e < 56.0 ? 1.0 : 1.0 - smoothstep(0.7, 1.0, e / 160.0);
        float wk = 0.0;
        vec2 wuv = (aPos - uWakeO.xy) / uWakeO.z;
        if (wuv.x > 0.0 && wuv.y > 0.0 && wuv.x < 1.0 && wuv.y < 1.0) { wk = textureLod(uWake, wuv, 0.0).r; if (isnan(wk) || isinf(wk)) wk = 0.0; wk = clamp(wk, -0.8, 0.8); }
        z = waveH(aPos, uTime, uWaveAmp) * fade + wk + 0.14;
    }
    vW = vec3(aPos, z); vInfo = aInfo; gl_Position = uVP * vec4(vW, 1.0);
}
"""
    val TRAIL_FS = """#version 300 es
precision highp float;
$COMMON
uniform sampler2D uFoamT;
in vec3 vW; in vec3 vInfo;
out vec4 o;
void main() {
    float age = vInfo.x, across = abs(vInfo.y), str = vInfo.z;
    // churned core right behind the stern, breaking up into streaks and patches as it ages and spreads
    float n1 = texture(uFoamT, vW.xy * 0.069).r, n2 = texture(uFoamT, vW.xy * 0.26 + 0.37).g;
    float core = smoothstep(1.0, 0.25 + 0.4 * age, across);
    float edge = smoothstep(0.55, 0.95, across) * smoothstep(1.0, 0.92, across) * 0.6;
    float breakup = smoothstep(0.25 + 0.55 * age, 0.85, n1 * 0.6 + n2 * 0.4);
    float a = (core + edge) * breakup * str * pow(1.0 - age, 1.6) * 0.75;
    if (a < 0.01) discard;
    vec3 col = vec3(0.93, 0.95, 0.96) * (uSunCol * 0.6 + uSkyAmb * 1.3);
    o = vec4(fog(col, vW), min(a, 0.85));
}
"""

    /** "Realistico" boat trail: churned water at the stern, a turbulent centre wake that breaks into streaks along
     *  the direction of travel, lacy foam lines where the wake meets calm water, and the long glassy slick the wake
     *  leaves behind once the foam has gone. Soft edges everywhere: no ribbon. */
    val TRAIL_REAL_FS = """#version 300 es
precision highp float;
$COMMON
uniform sampler2D uFoamT;
in vec3 vW; in vec3 vInfo;
out vec4 o;
void main() {
    float age = vInfo.x, side = vInfo.y, across = abs(side), str = vInfo.z;
    float fade = pow(1.0 - age, 1.3);
    // flow-aligned coordinates: along the trail (its age) and across it, so the foam streaks run with the wake
    float streak = texture(uFoamT, vec2(age * 7.0, side * 0.75 + 0.13)).r;
    float lace = texture(uFoamT, vW.xy * 0.21 + vec2(0.31, 0.7)).g;
    float fine = texture(uFoamT, vW.xy * 0.73).r;
    float wob = (lace - 0.5) * 0.22 + (streak - 0.5) * 0.18;
    float a2 = across + wob;
    // churned white water right behind the stern
    float churn = (1.0 - smoothstep(0.0, 0.07, age)) * (1.0 - smoothstep(0.25, 1.0, a2));
    // turbulent centre wake: narrower than the trail, torn into streaks, thinning out with age
    float centre = (1.0 - smoothstep(0.15, 0.7, a2)) * smoothstep(0.3 + 0.55 * age, 0.85, streak * 0.55 + lace * 0.45);
    // lacy lines at the outer edges, broken up
    float d = (a2 - 0.84) / 0.075;
    float edge = exp(-d * d) * smoothstep(0.4, 0.75, fine * 0.5 + streak * 0.5) * (1.0 - age);
    float foam = clamp(churn * 1.3 + centre + edge * 0.6, 0.0, 1.0) * str * fade;
    foam *= smoothstep(0.35, 0.65, fine * 0.4 + lace * 0.6 + churn);        // sparkle holes in the foam
    // the slick: smoothed, darker water that lingers long after the foam has gone
    float slick = (1.0 - smoothstep(0.35, 1.0, a2)) * (1.0 - 0.6 * age) * 0.16 * min(1.0, str * 1.5);
    float a = max(foam * 0.88, slick);
    a *= 1.0 - smoothstep(0.82, 1.0, across);
    if (a < 0.008) discard;
    vec3 foamCol = vec3(0.92, 0.95, 0.96) * (uSunCol * 0.55 + uSkyAmb * 1.3);
    vec3 slickCol = vec3(0.02, 0.05, 0.06) * (uSkyAmb * 2.2 + uSunCol * 0.1);
    vec3 col = mix(slickCol, foamCol, clamp(foam * 0.88 / max(a, 1e-4), 0.0, 1.0));
    o = vec4(fog(col, vW), min(a, 0.9));
}
"""

    // ------------------------------------------------------------------ pre-baked wakes and water columns (render/WakeDecals)
    val DECAL_VS = """#version 300 es
layout(location=0) in vec3 aPos; layout(location=1) in vec4 aInfo;
uniform mat4 uVP; uniform vec3 uCenter; uniform float uTime; uniform float uWaveAmp; uniform float uWaveOn; uniform float uMode;

out vec3 vW; out vec4 vInfo; out float vLight;
$FIELD
${Waves.glsl()}
void main() {
    vLight = 0.5;
    if (uMode > 2.5) {
        vec2 d = abs(aPos.xy-uCenter.xy);
        float fade = 1.0-smoothstep(56.0,160.0,max(d.x,d.y));
        float hw = displace(aPos.xy);
        float ambient = uWaveOn > 0.5 ? waveH(aPos.xy,uTime,uWaveAmp)*fade : 0.0;
        // A small clearance follows the real hollow rather than bridging above it.
        vW = vec3(aPos.xy,hw+ambient+0.022);
        vInfo = aInfo;
        gl_Position = uVP * vec4(vW,1.0);
        return;
    }
    // Match the ambient swell, estimating cell clearance from the lighting gradient.
    float wz = 0.0;
    if (uWaveOn > 0.5) {
        vec2 d = abs(aPos.xy - uCenter.xy); float e = max(d.x, d.y);
        float fade = e < 56.0 ? 1.0 : 1.0 - smoothstep(0.7, 1.0, e / 160.0);

        vec2 q = aPos.xy;
        float hw = waveH(q, uTime, uWaveAmp);
        vec2 g = waveG(q, uTime, uWaveAmp) * fade;
        wz = hw * fade + 0.7 * max(abs(g.x), abs(g.y)) + 0.06 + 0.35 * uWaveAmp * fade;
        vLight = 0.5 + 2.5 * dot(normalize(vec3(-g, 1.0)).xy, vec2(0.45, -0.55)) + 4.0 * hw * fade;
    } else wz = 0.05;
    vW = vec3(aPos.xy, aPos.z + wz); vInfo = aInfo; gl_Position = uVP * vec4(vW, 1.0);
}
"""
    val DECAL_FS = """#version 300 es
precision highp float;
$COMMON
uniform sampler2D uTex; uniform float uMode; uniform sampler2D uFoamT;
in vec3 vW; in vec4 vInfo; in float vLight;
in mediump vec4 vField; in mediump float vWakeCrown;
out vec4 o;
void main() {
    if (uMode > 2.5) {
        // A path gives the aerated water its direction; the wave field gives
        // it light, depth and continuity with the water underneath.
        float side = vInfo.x*2.0-1.0, age = vInfo.y, run = vInfo.w;
        vec2 flow = vec2(run*0.31-uTime*0.037,side*0.83+0.13);
        float streak = texture(uFoamT,flow).r;
        vec2 lace = texture(uFoamT,vW.xy*0.19+vec2(0.31,0.70)).gb;
        float fine = texture(uFoamT,vW.xy*0.68+vec2(uTime*0.021,-uTime*0.026)).r;
        // A twisting, interrupted transition into clear water, not parallel rails.
        float bend = (lace.x-0.5)*0.27+(streak-0.5)*0.20;
        float across = abs(side+bend)+(lace.y-0.5)*0.27;
        float core = 1.0-smoothstep(0.06,0.77,across);
        float clusters = smoothstep(0.27+0.19*age,0.79,streak*0.48+lace.x*0.34+fine*0.18);
        float edgeD = (across-(0.71+0.11*(streak-0.5)))/0.14;
        float laceGate = smoothstep(0.41,0.77,fine*0.44+lace.y*0.26+streak*0.30);
        float edge = exp(-edgeD*edgeD)*laceGate;
        float height = vField.z;
        float crown = smoothstep(0.045,0.24,vWakeCrown)*smoothstep(0.008,0.10,height);
        float hollow = (1.0-smoothstep(-0.15,-0.020,height))*(1.0-smoothstep(0.8,3.8,run));
        float face = clamp(0.49+dot(vField.xy,-uSunDir.xy)*2.1,0.12,0.88);
        float fade = (1.0-smoothstep(0.22,1.0,age))*(1.0-smoothstep(0.76,1.0,abs(side)));
        float vent = mix(0.28,1.0,smoothstep(0.20,2.4,run))*(1.0-0.56*hollow);
        float existing = 1.0-0.34*smoothstep(0.04,0.68,vField.w);
        float foam = (core*(0.39+0.65*clusters)+edge*(0.39+0.28*crown))*vInfo.z*fade*vent*existing;
        float whiteA = foam*0.77;
        float slick = core*(0.068+0.11*hollow)*vInfo.z*fade;
        float alpha = max(whiteA,slick);
        if (alpha < 0.008) discard;
        vec3 white = vec3(0.85,0.91,0.92)*(uSunCol*(0.30+0.23*face)+uSkyAmb*(1.08+0.14*crown));
        vec3 dark = vec3(0.036,0.078,0.087)*(uSkyAmb*1.85+uSunCol*0.12);
        o = vec4(fog(mix(dark,white,whiteA/max(alpha,1e-4)),vW),min(alpha,0.60));
        return;
    }
    vec4 t = texture(uTex, vInfo.xy);
    float waveLight = vLight;
    vec3 white = vec3(0.92, 0.95, 0.96) * (uSunCol * 0.6 + uSkyAmb * 1.3);
    if (uMode < 0.5) {
        // the wake: the Kelvin waves catching the light (any speed), white water (planing), the slick
        float amp = vInfo.z, fast = vInfo.w;
        float slowReach = mix(t.a, 1.0, fast);                  // a slow boat's waves die out sooner
        // the white water is narrower the faster the boat (1.3 beams on the plane, a ribbon flat out): the baked foam
        // is read with the strip's width squeezed towards its middle
        float fu = 0.5 + (vInfo.x - 0.5) * (1.0 + 2.6 * fast * fast);
        vec4 tf = (fu > 0.0 && fu < 1.0) ? texture(uTex, vec2(fu, vInfo.y)) : vec4(0.0);
        t.r = tf.r;
        float crestNoise = texture(uFoamT, vW.xy * 0.13 + vec2(0.0, uTime * 0.02)).b;
        float crest = t.g * amp * slowReach * (0.35 + 0.65 * smoothstep(0.3, 0.7, crestNoise));   // broken wavelets, not lane lines
        // white water breaks up into streaks running aft and thins out down the wake (not a solid white carpet)
        float streak = texture(uFoamT, vec2(vInfo.x * 2.3, vInfo.y * 5.0 + 0.37)).g * 0.6 + texture(uFoamT, vW.xy * 0.21).r * 0.5;
        // erodes with age down the wake: torn, lacy edges, ~0.85 at the transom falling to ~0.2
        float age = vInfo.y;
        float foam = t.r * fast * smoothstep(0.15 + 0.55 * age, 0.45 + 0.4 * age, streak) * (0.85 * exp(-2.2 * age) + 0.12);
        // Two broken ridges and their shaded inner faces share the existing noise samples.
        float across = abs(vInfo.x * 2.0 - 1.0);
        float r = across + (crestNoise - 0.5) * 0.075;
        float edge = 1.0 - smoothstep(0.012, 0.088, abs(r - 0.85));
        float echo = 1.0 - smoothstep(0.01, 0.065, abs(r - 0.62));
        float trough = 1.0 - smoothstep(0.015, 0.085, abs(r - 0.742));
        float reach = amp * (1.0 - smoothstep(0.38, 1.0, age));
        float broken = 0.35 + 0.65 * smoothstep(0.18, 0.8, streak);
        crest = max(crest, (edge + 0.55 * echo) * reach * broken);
        float wash = 1.0 - smoothstep(0.025, 0.055 + 0.20 / (1.0 + age * 10.0), across);
        foam = max(foam, wash * reach * broken * (0.32 + 0.56 * fast));
        float slick = max(t.b * (0.35 + 0.65 * fast) * amp, trough * reach * 1.35);
        foam *= 1.0 - smoothstep(0.74, 1.0, age);
        slick *= 1.0 - smoothstep(0.74, 1.0, age);
        crest *= 1.0 - smoothstep(0.74, 1.0, age);
        vec3 crestCol = vec3(0.60, 0.72, 0.76) * (uSkyAmb * 1.5 + uSunCol * 0.5);
        vec3 slickCol = vec3(0.02, 0.05, 0.07) * (uSkyAmb * 2.0 + uSunCol * 0.1);
        float a = max(max(foam * 0.8, crest * 0.55), slick * 0.2);
        if (a < 0.01) discard;
        vec3 col = mix(slickCol, crestCol, clamp(crest * 0.55 / max(a, 1e-3), 0.0, 1.0));
        // the foam lit by the waves it lies on: brighter on the crests, greyer in the troughs; off-white
        float lit = 0.85 + 0.3 * clamp(waveLight, 0.0, 1.0);
        col = mix(col, white * vec3(0.95, 0.97, 0.97) * lit, clamp(foam * 0.8 / max(a, 1e-3), 0.0, 1.0));
        o = vec4(fog(col, vW), min(a, 0.92));
    } else if (uMode > 1.5) {
        // the water at the hull: churned foam from the baked foam texture, drifting and boiling (two layers moving
        // against each other), shaped by where it is on the quad
        float u = vInfo.x, v = vInfo.y, str = vInfo.z;
        vec2 q = vW.xy;
        float f1 = texture(uFoamT, q * 0.31 + vec2(uTime * 0.13, -uTime * 0.07)).g;
        float f2 = texture(uFoamT, q * 0.73 - vec2(uTime * 0.21, uTime * 0.17)).r;
        float lace = texture(uFoamT, q * 0.12).b;
        float shape;
        if (vInfo.w < 0.5) shape = (1.0 - smoothstep(0.55, 1.0, abs(u * 2.0 - 1.0))) * (1.0 - smoothstep(0.55, 1.0, v)) * smoothstep(0.0, 0.08, v);
        else shape = (1.0 - smoothstep(0.35, 1.0, u)) * smoothstep(0.0, 0.25, v) * (1.0 - smoothstep(0.75, 1.0, v));
        float raw = (f1 * 0.65 + f2 * 0.55 + lace * 0.3) * 1.25 - 0.35 * (1.0 - str);
        // eroded by the noise towards its edges: no straight polygon borders
        float foam = smoothstep(0.55 - 0.45 * shape, 0.9 - 0.3 * shape, raw) * shape * str;
        if (foam < 0.02) discard;
        vec3 col = white * (0.85 + 0.25 * f2);
        o = vec4(fog(col, vW), min(foam * 1.15, 0.95));
    } else {
        // thrown-up water: the sprite's droplets and mist, lit like foam
        // thrown-up water: bright white droplets and sheet, translucent, lit from the sky side (never smoke grey)
        float a = t.a * vInfo.z * 0.7;
        if (a < 0.02) discard;
        vec3 c = white * mix(vec3(1.0), t.rgb, 0.35) * 1.25;
        o = vec4(mix(fog(c, vW), c, 0.6), min(a, 0.75));
    }
}
"""

    // ------------------------------------------------------------------ navigation lights (render/NavLights)
    /** the taxi's darkened glass: a dark pane with a faint sky sheen, blended over what is behind it */
    const val TINT_VS = """#version 300 es
layout(location=0) in vec3 aP; layout(location=1) in vec3 aN;
uniform mat4 uVP; uniform mat4 uModel; uniform vec3 uCam;
out vec3 vN; out vec3 vV;
void main() {
    vec4 w = uModel * vec4(aP, 1.0);
    vN = mat3(uModel) * aN; vV = normalize(uCam - w.xyz);
    gl_Position = uVP * w;
}
"""
    const val TINT_FS = """#version 300 es
precision mediump float;
in vec3 vN; in vec3 vV;
uniform vec3 uSky; uniform float uDark;
out vec4 o;
void main() {
    float f = pow(1.0 - abs(dot(normalize(vN), normalize(vV))), 3.0);
    // one-way glass: dark from outside, a sky sheen across it (the passengers see out, nobody sees in)
    o = vec4(vec3(0.008, 0.011, 0.016) + uSky * 0.36 * f, mix(0.2, 0.84, uDark) + 0.14 * f);
}
"""
    const val GLOW_VS = """#version 300 es
layout(location=0) in vec3 aC; layout(location=1) in vec2 aQ; layout(location=2) in vec3 aCol; layout(location=3) in float aSize;
uniform mat4 uVP; uniform vec3 uCamR; uniform vec3 uCamU; uniform vec3 uCam; uniform float uPix;
out vec2 vQ; out vec3 vCol; out float vStreak;
void main() {
    float d = distance(aC, uCam);
    float sz = abs(aSize);
    // never smaller than ~3 pixels: a light is seen far beyond the size of its lens
    sz = max(sz * 2.4, d * uPix * 2.5);
    vec3 p;
    if (aSize < 0.0) {
        // the reflection: a vertical-ish streak on the water, stretched towards the camera's down direction
        p = aC + uCamR * aQ.x * sz * 0.35 + vec3(0.0, 0.0, -1.0) * 0.0 + normalize(vec3((aC - uCam).xy, 0.0)) * aQ.y * sz * 2.2;
        vStreak = 1.0;
    } else { p = aC + uCamR * aQ.x * sz + uCamU * aQ.y * sz; vStreak = 0.0; }
    vQ = aQ; vCol = aCol;
    gl_Position = uVP * vec4(p, 1.0);
}
"""
    const val GLOW_FS = """#version 300 es
precision mediump float;
in vec2 vQ; in vec3 vCol; in float vStreak;
uniform float uTime;
out vec4 o;
void main() {
    float r = length(vQ * (vStreak > 0.5 ? vec2(1.0, 0.45) : vec2(1.0)));
    // a lamp at night: a small white-hot centre, its colour around it, then a faint wide glow in the damp air
    float core = exp(-r * r * 60.0) * 3.5;
    float mid = exp(-r * r * 14.0) * 0.9;
    float halo = exp(-r * r * 3.0) * 0.18;
    vec3 c = vCol * (mid + halo) + mix(vCol, vec3(length(vCol) * 0.6), 0.55) * core;
    if (vStreak > 0.5) {
        // broken up by the ripples: brighter crests sliding along the streak
        float w = 0.55 + 0.45 * sin(vQ.y * 17.0 + uTime * 3.3) * sin(vQ.y * 6.0 - uTime * 1.7 + vQ.x * 3.0);
        c = vCol * (exp(-r * r * 3.0) * 0.8) * w;
    }
    float a = max(c.r, max(c.g, c.b));
    if (a < 0.004) discard;
    o = vec4(c, 1.0);
}
"""

    // ------------------------------------------------------------------ shadow depth
    const val DEPTH_VS = """#version 300 es
layout(location=0) in vec3 aPos;
uniform mat4 uLightVP; uniform mat4 uModel;
void main() { gl_Position = uLightVP * uModel * vec4(aPos, 1.0); }
"""
    const val DEPTH_FS = """#version 300 es
precision mediump float;
out vec4 o;
void main() { o = vec4(1.0); }
"""

    // ------------------------------------------------------------------ sky (HDR)
    const val SKY_VS = """#version 300 es
layout(location=0) in vec2 aPos;
out vec2 vP;
void main() { vP = aPos; gl_Position = vec4(aPos, 0.9999, 1.0); }
"""
    const val SKY_FS = """#version 300 es
precision highp float;
in vec2 vP;
uniform mat4 uInvVP; uniform vec3 uSunDir; uniform vec3 uFogCol; uniform vec3 uSkyZenith; uniform vec3 uSunCol; uniform float uMirrorSky;
uniform float uTime; uniform float uCloudCover; uniform float uHazeH; uniform highp vec2 uCloudQ;     // where over the city the eye is, and how far the clouds have drifted (render/CanalLight)
uniform float uStars; uniform float uDusk; uniform vec3 uTrueSun;
uniform mediump sampler2D uNoise;      // baked noise (render/NoiseTex): b fbm 5 octaves, a fbm 3
out vec4 o;
uniform vec3 uDithS;       // the scene's own steps: added (8 bits) or in proportion (packed float) - see GameRenderer.drawSky
uniform float uDithP;
vec3 skyDith(vec3 c) { highp float r = fract(52.9829189 * fract(dot(gl_FragCoord.xy + 17.0, vec2(0.06711056, 0.00583715)))); return max(c + (float(r) - 0.5) * uDithS * mix(vec3(1.0), c, uDithP), vec3(0.0)); }
float h31(vec3 p) { p = fract(p * vec3(.1031, .1030, .0973)); p += dot(p, p.yxz + 33.33); return fract((p.x + p.y) * p.z); }
// the clouds' fbms from the baked texture: a cloudy sky pixel computed ~27 value noises (~950 instructions) before
float fbm5(vec2 p) { return texture(uNoise, p * (1.0 / 64.0)).b; }
float fbm3(vec2 p) { return texture(uNoise, p * (1.0 / 64.0)).a; }
// fair-weather cumulus: domain-warped fbm thresholded into puffy cells with soft, broken edges
float cumulus(vec2 q) {
    vec2 w = vec2(fbm3(q * 0.55 + 3.1), fbm3(q * 0.55 + 7.7));
    float d = fbm5(q + (w - 0.5) * 1.3);
    return smoothstep(0.58 - uCloudCover * 0.18, 0.80, d);
}
void main() {
    vec4 a = uInvVP * vec4(vP, -1.0, 1.0); vec4 b = uInvVP * vec4(vP, 1.0, 1.0);
    vec3 d = normalize(b.xyz / b.w - a.xyz / a.w);
    if (uMirrorSky > 0.5) d.z = -d.z;
    float h = clamp(d.z, -0.2, 1.0);
    vec3 col = mix(uFogCol * 1.15, uSkyZenith, pow(max(h, 0.0), 0.5));
    float s = max(dot(d, uSunDir), 0.0);
    col += uSunCol * (pow(s, 1800.0) * 60.0 + pow(s, 64.0) * 0.5 + pow(s, 6.0) * 0.18);
    // around sunset and dawn: the glowing band on the horizon under the sun, and the pink belt opposite it
    if (uDusk > 0.001) {
        vec2 sd = normalize(uTrueSun.xy + 1e-4); vec2 hd = normalize(d.xy + 1e-4);
        float toward = max(dot(hd, sd), 0.0);
        float low = 1.0 - smoothstep(0.0, 0.32, h);
        col += vec3(1.0, 0.42, 0.14) * uDusk * low * (0.25 + 0.9 * pow(toward, 3.0)) * 0.55;
        col += vec3(0.55, 0.30, 0.42) * uDusk * (1.0 - smoothstep(0.02, 0.25, h)) * pow(max(-dot(hd, sd), 0.0), 2.0) * 0.18;
    }
    // night: stars (fewer near the hazy horizon), twinkling
    if (uStars > 0.001 && d.z > 0.0) {
        vec3 sp = d * 420.0; vec3 cell = floor(sp);
        float hs = h31(cell);
        if (hs > 0.9975) {
            vec3 c = cell + 0.5 + (vec3(h31(cell + 1.3), h31(cell + 2.7), h31(cell + 5.1)) - 0.5) * 0.6;
            float r = length(sp - c);
            float mag = (hs - 0.9975) / 0.0025;
            float tw = 0.75 + 0.25 * sin(uTime * (2.0 + 5.0 * h31(cell + 9.0)) + hs * 60.0);
            col += vec3(0.85 + 0.15 * h31(cell + 4.0), 0.88, 1.0) * smoothstep(0.55, 0.0, r) * (0.3 + 1.6 * mag * mag) * tw * uStars * smoothstep(0.03, 0.3, d.z);
        }
        // the Milky Way, faint
        col += vec3(0.010, 0.011, 0.016) * uStars * smoothstep(0.55, 0.85, fbm3(d.xy / (d.z + 0.35) * 2.2 + 3.0)) * smoothstep(0.05, 0.4, d.z);
    }
    if (d.z > 0.015) {
        // cloud layer ~1.5 km up, drifting with the wind
        vec2 P = d.xy / d.z * 1.5;                      // km on the cloud deck
        vec2 q = P * 1.1 + uCloudQ;
        float den = cumulus(q);
        // thin cirrus higher up
        vec2 cq = d.xy / d.z * 3.0 * vec2(0.35, 1.4) + uCloudQ * 0.6;
        float ci = smoothstep(0.55, 0.85, fbm5(cq + 11.0)) * 0.35;
        if (den > 0.001 || ci > 0.001) {
            // self-shadowing: density a little way towards the sun darkens the cloud; thin edges glow (silver lining)
            // (not in the water's mirror image, where the ripples hide it: a second, costly sample of the cloud field)
            float toward = uMirrorSky > 0.5 || den <= 0.001 ? den : cumulus(q + normalize(uSunDir.xy + 1e-4) * 0.06);
            float lit = clamp(1.0 - toward * 0.85, 0.0, 1.0);
            vec3 sunLit = uSunCol * (0.55 + 0.45 * lit) * 0.42;
            vec3 shade = mix(uSkyZenith * 0.9, uFogCol * 0.85, 0.5) * 0.85;
            float edge = 1.0 - smoothstep(0.0, 0.6, den);
            vec3 cc = mix(shade, sunLit + shade * 0.4, lit) + uSunCol * pow(s, 8.0) * edge * 0.9;
            float far = smoothstep(0.015, 0.22, d.z);   // clouds near the horizon melt into the haze
            col = mix(col, cc, den * 0.92 * far);
            col = mix(col, uSunCol * 0.28 + uSkyZenith * 0.5, ci * far * (1.0 - den));
        }
    }
    // haze band on the horizon, as tall as the fogged skyline at the render distance: the fogged buildings at the
    // edge melt into it instead of standing out as flat grey cut-outs against the blue
    col = mix(col, uFogCol * 1.15, (1.0 - smoothstep(0.0, max(uHazeH, 0.005), h)) * 0.95);
    col = mix(col, uFogCol * 1.15, smoothstep(0.02, -0.15, d.z));
    o = vec4(skyDith(col), 1.0);
}
"""

    // ------------------------------------------------------------------ post: bright pass, blur, composite
    const val POST_VS = """#version 300 es
layout(location=0) in vec2 aPos;
out vec2 vUv;
void main() { vUv = aPos * 0.5 + 0.5; gl_Position = vec4(aPos, 0.0, 1.0); }
"""
    /** the taxi's stage on the Lavori page: the job's own colour, darker towards the bottom, a glow behind the boat and
     *  light drifting on the water. The colours are given as they must look; the final pass's tone curve is undone here */
    const val STAGE_FS = """#version 300 es
precision highp float;
uniform vec3 uTop; uniform vec3 uBottom; uniform vec3 uGlow; uniform vec4 uWin; uniform float uExp; uniform float uT;
in vec2 vUv; out vec4 o;
void main() {
    vec2 p = (vUv - uWin.xy) / uWin.zw;
    vec3 c = mix(uBottom, uTop, clamp(p.y, 0.0, 1.0));
    vec2 q = (p - vec2(0.5, 0.46)) * vec2(1.0, 1.15);
    c = mix(c, uGlow, 0.62 * (1.0 - smoothstep(0.0, 0.62, length(q))));
    float y = clamp((0.40 - p.y) / 0.40, 0.0, 1.0);
    float row = floor(y * 9.0), k = fract(row * 0.618 + 0.13);
    float line = smoothstep(0.10, 0.0, abs(fract(y * 9.0) - 0.5)) * smoothstep(0.05 + 0.09 * k, 0.0, abs(p.x - fract(row * 0.382 + 0.2) - 0.03 * sin(uT * 0.8 + row)));
    c += vec3(0.16) * line * step(0.001, y) * (0.5 + 0.5 * sin(uT * 1.4 + row * 1.7));
    vec3 v = pow(clamp(c, vec3(0.0), vec3(0.93)), vec3(2.2));
    vec3 A = 2.43 * v - 2.51, B = 0.59 * v - 0.03;
    o = vec4((-B - sqrt(max(vec3(0.0), B * B - 4.0 * A * 0.14 * v))) / (2.0 * A) / uExp, 1.0);
}
"""
    const val DIM_FS = """#version 300 es
precision mediump float;
uniform vec4 uCol; in vec2 vUv; out vec4 o;
void main() { o = uCol; }
"""
    const val BRIGHT_FS = """#version 300 es
precision mediump float;
in vec2 vUv; uniform sampler2D uTex; uniform vec2 uTexel;
out vec4 o;
// standalone (no COMMON): its own copy of the NaN/inf guard used below
float okf(float v, float hi) { return (v >= 0.0 && v <= hi) ? v : 0.0; }
vec3 ok3(vec3 c, float hi) { return vec3(okf(c.r, hi), okf(c.g, hi), okf(c.b, hi)); }
void main() {
    vec3 c = (min(ok3(texture(uTex, vUv + uTexel * vec2(-1, -1)).rgb, 60000.0), vec3(64.0)) + min(ok3(texture(uTex, vUv + uTexel * vec2(1, -1)).rgb, 60000.0), vec3(64.0))
            + min(ok3(texture(uTex, vUv + uTexel * vec2(-1, 1)).rgb, 60000.0), vec3(64.0)) + min(ok3(texture(uTex, vUv + uTexel * vec2(1, 1)).rgb, 60000.0), vec3(64.0))) * 0.25;
    float l = max(c.r, max(c.g, c.b));
    float k = clamp((l - 2.2) / 2.5, 0.0, 1.0);
    o = vec4(c * k * k, 1.0);
}
"""
    // ------------------------------------------------------------------ "Semplice" water (low-end phones)
    val WATER_FLAT_VS = """#version 300 es
layout(location=0) in vec3 aPos;
uniform mat4 uVP; uniform vec3 uCenter;
out vec3 vW;
uniform mat4 uMirrorVP; out highp vec3 vMirrorClip;
$FIELD
void main() {
    vec2 p = aPos.xy + uCenter.xy;
    vW = vec3(p,displace(p));
    vMirrorClip = (uMirrorVP * vec4(vW, 1.0)).xyw; gl_Position = uVP * vec4(vW,1.0);
}
"""
    val WATER_FLAT_FS = """#version 300 es
precision mediump float;
$COMMON_LOW
in highp vec3 vW;
in mediump vec4 vField;
in mediump float vBroadWake;
in mediump float vWakeCrown;
uniform mediump sampler2D uWaterN; uniform float uWaveAmp;
uniform mediump sampler2D uRefl; uniform highp vec2 uScreen; uniform float uReflOn; uniform float uRain;
out vec4 o;

// round the prop of the boat you drive the water is clear enough to see it turn under the surface (the frame is blended
// there: what is under shows through, tinted by the water). Off (w 0) when there is no prop to show
uniform highp vec4 uPropC;
float propClear(highp vec3 w) {
    if (uPropC.w <= 0.0) return 0.0;
    float d = length(w.xy - uPropC.xy);
    return (1.0 - smoothstep(0.25, 0.85, d)) * 0.68;
}

// the boat's lights on the water: the beam's pool and its glints on the ripples, the glow, and the underwater LEDs -
// coloured light under the surface round the hull, broken into moving caustics (two drifting layers of the ripple map)
uniform highp vec4 uSub; uniform mediump vec4 uSubC;      // boat x, y, heading, power ; colour, half length
uniform highp vec4 uWash;                                // under the helicopter: x, y, how wide, how hard the air comes down
vec3 boatOnWater(highp vec3 wpos, vec3 n, vec3 v) {
    vec3 c = vec3(0.0);
    if (uHeadP.w > 0.0) {
        highp vec3 L; float b = beamOn(uHeadP, uHeadD, wpos, L);
        vec3 hh = normalize(L + v);
        float sp = pow(max(dot(n, hh), 0.0), 90.0) * 6.0 + pow(max(dot(n, hh), 0.0), 14.0) * 0.12;
        c += vec3(1.0, 0.95, 0.86) * (b * (0.05 * max(dot(n, L), 0.0) + sp)) + vec3(0.62, 0.92, 0.74) * (b * uBeamCut * (0.30 + 0.5 * max(dot(n.xy, L.xy), 0.0)));   // the green of the water comes up in it
    }
    if (uHead2P.w > 0.0) {
        highp vec3 L; float b = beamOn(uHead2P, uHead2D, wpos, L);
        vec3 hh = normalize(L + v);
        float sp = pow(max(dot(n, hh), 0.0), 60.0) * 3.0 + pow(max(dot(n, hh), 0.0), 10.0) * 0.12;
        c += vec3(0.86, 0.96, 1.0) * (b * sp) + vec3(0.60, 0.94, 0.82) * (b * (0.36 + 0.5 * max(dot(n.xy, L.xy), 0.0)));
    }
    if (uBoatG.w > 0.0) {
        highp vec3 L = uBoatG.xyz - wpos; highp float d2 = max(dot(L, L), 0.01); L *= inversesqrt(d2);
        vec3 hh = normalize(L + v);
        c += uBoatGC * (uBoatG.w * 5.0 / (d2 + 2.5)) * (0.05 + pow(max(dot(n, hh), 0.0), 40.0) * 2.0);
    }
    if (uSub.w > 0.0) {
        highp vec2 d = wpos.xy - uSub.xy; float ch = cos(uSub.z), sh = sin(uSub.z);
        highp vec2 l = vec2(d.x * ch + d.y * sh, -d.x * sh + d.y * ch);
        float hl = uSubC.w; vec2 q = max(abs(l) - vec2(hl * 0.8, hl * 0.26), 0.0);
        float out_ = length(q);
        float glow = exp(-out_ * 0.75) * (1.0 - smoothstep(hl * 0.15, hl * 0.6, out_));
        if (glow > 0.003) {
            highp vec2 p = wpos.xy;
            vec2 a = texture(uWaterN, p * 0.31 + vec2(uTime * 0.045, uTime * 0.028)).rg - 0.5;
            vec2 b = texture(uWaterN, p * 0.47 - vec2(uTime * 0.036, -uTime * 0.052)).rg - 0.5;
            float k1 = clamp(1.0 - abs(a.x + b.y) * 4.0, 0.0, 1.0); float k2 = clamp(1.0 - abs(a.y - b.x) * 4.0, 0.0, 1.0);
            float cau = k1 * k1 * k1 * k1 + 0.6 * k2 * k2 * k2 * k2;
            c += uSubC.rgb * (uSub.w * glow * (0.30 + 1.6 * cau));
        }
    }
    return c;
}
in highp vec3 vMirrorClip;
void main() {
    highp vec2 mirrorUV = 0.5 + 0.5 * vMirrorClip.xy / max(vMirrorClip.z,0.001);
    highp vec2 p = vW.xy;
    // "Semplice": no wave field to compute, but the waves are visible: two layers of the baked ripple map drifting
    // across each other at different scales and speeds, read as a normal (shading, the sky and the sun glint follow
    // them). The colour of the lagoon a natural blue-green, darker in deep water
    vec2 r1 = texture(uWaterN, p * 0.028 + vec2(uTime * 0.011, uTime * 0.006)).rg - 0.5;
    vec2 r2 = texture(uWaterN, p * 0.083 + vec2(-uTime * 0.017, uTime * 0.013)).rg - 0.5;
    vec2 r = r1 * 0.65 + r2 * 0.45;
    if (uWash.w > 0.01) { highp vec2 wd = p - uWash.xy; highp float wq = length(wd); float wk = uWash.w * exp(-wq * wq / (uWash.z * uWash.z)); vec2 wn = vec2(wd / max(wq, 0.5)); highp float ph = wq * 1.7 - uTime * 10.0; r += (wn * (sin(ph) * 0.13 + sin(ph * 2.3 + 1.0) * 0.07) * smoothstep(1.0, 7.0, wq) + (texture(uWaterN, p * 0.42 - wn * 0.3).rg - 0.5) * 0.5) * wk; }
    float amp = 0.6 + uWaveAmp * 6.0;
    float broadFace = vBroadWake*smoothstep(0.012,0.085,length(vField.xy));
    float wakeFace = smoothstep(0.04,0.27,length(vField.xy));
    vec3 n = normalize(vec3(-r * amp * (0.9-0.45*max(broadFace,wakeFace)) - vField.xy*mix(1.16,1.78,vBroadWake), 1.0));
    vec3 v = normalize(uCam - vW);
    float fx = clamp(1.0 - max(dot(v, n), 0.0), 0.0, 1.0); float fres = 0.025 + 0.55 * fx * fx * fx * fx;
    vec3 light = uSkyAmb * 1.05 + uSunCol * 0.20;
    vec3 deep = lin(vec3(0.07, 0.19, 0.25)) * light;
    vec3 shallow = lin(vec3(0.12, 0.29, 0.33)) * light;
    float pat = r.x + r.y;
    vec3 col = mix(deep, shallow, clamp(0.45 + pat * 0.7, 0.0, 1.0));
    vec3 sky = mix(uFogCol, uSkyZenith, 0.45);
    vec3 refl = sky;
    if (uReflOn > 0.5) {
        // the mirror image pulled into vertical streaks, as lights on a canal look at night (the ripples move it up
        // and down a lot, sideways a little): one even sheet of reflection over all the water, not blots of it where
        // a big sideways shift happened to land on a lit window
        vec2 uv = mirrorUV + vec2(r.x * 0.010, r.y * 0.022) + n.xy * 0.035;
        float st = (0.006 + 0.010 * fx) * (1.0 + 1.8 * uRain);      // in the rain the mirror goes soft
        vec3 m = texture(uRefl, uv).rgb * 0.4 + texture(uRefl, uv + vec2(0.0, st)).rgb * 0.3 + texture(uRefl, uv - vec2(0.0, st)).rgb * 0.3;
        refl = mix(sky, m, 0.85 - 0.15 * uRain);
    }
    // a floor under the Fresnel term: the water near the boat reflects a little too, so there's no line where the
    // reflection starts
    col = mix(col, refl, clamp(0.10 + fres, 0.0, 0.45));
    // the sun on the wave faces
    vec3 h = normalize(uSunDir + v);
    float sp = pow(max(dot(n, h), 0.0), 180.0) * 2.5 + pow(max(dot(n, h), 0.0), 30.0) * 0.08;
    col += uSunCol * sp * max(uSunDir.z, 0.0);
    col *= 1.0 - 0.15*smoothstep(0.085,0.40,-vField.z);
    col += light*0.075*vBroadWake*smoothstep(0.018,0.165,vField.z);
    float crown = smoothstep(0.045,0.31,vWakeCrown)*smoothstep(0.025,0.19,vField.z)*(1.0-smoothstep(0.11,0.43,vField.w));
    col += light*0.074*crown;
    float breaking = max(0.63*smoothstep(0.048,0.24,vField.z)*smoothstep(0.050,0.26,length(vField.xy)),0.62*crown);
    float lace = smoothstep(-0.08,0.35,r2.x*0.68+r2.y*0.32);
    float air = max(smoothstep(0.025,0.68,vField.w),0.39*smoothstep(0.009,0.18,vField.w));
    float foam = breaking*(0.064+0.34*lace) + air*(0.22+0.32*lace);
    col = mix(col,light*(0.72+0.12*air),foam);
    col += boatOnWater(vW, n, v) * uEmisK * (1.0 - 0.6 * foam);
    o = vec4(fogLow(col, vW), 1.0 - propClear(vW) * (1.0 - foam));
}
"""

    // ------------------------------------------------------------------ barene grass (instanced clumps)
    const val GRASS_VS = """#version 300 es
layout(location=0) in vec3 aPos; layout(location=2) in vec4 aInst;
uniform mat4 uVP; uniform vec3 uCam; uniform vec2 uWind; uniform float uTime; uniform float uRadius;
out vec3 vW; out float vZ; out float vSeed; out float vBlade;
void main() {
    float s = aInst.w; float ang = s * 43.98;
    float bl = fract(sin(float(gl_VertexID / 3) * 12.9898 + s * 78.233) * 43758.5453);   // this blade
    float c = cos(ang), sn = sin(ang);
    vec2 lp = vec2(aPos.x * c - aPos.y * sn, aPos.x * sn + aPos.y * c);
    float d = distance(aInst.xy, uCam.xy);
    float h = aInst.z * (1.0 - smoothstep(uRadius * 0.85, uRadius, d));    // sinks away at the hand-over edge
    float z = aPos.z;
    float w = length(uWind);
    vec2 wd = w > 0.05 ? uWind / w : vec2(0.8, 0.6);
    // gusts rolling across the field downwind + each blade's own flutter; stronger wind = bent further over
    float gust = sin(dot(aInst.xy, wd) * 0.32 - uTime * (1.1 + w * 0.22)) * 0.5 + 0.5;
    float flutter = sin(uTime * (2.2 + s * 1.9) + s * 40.0);
    float bend = (0.06 + w * 0.045) * (0.45 + gust);
    // the taller the stem, the further it bends and the more it waves
    vec2 off = (wd * bend + vec2(-wd.y, wd.x) * flutter * (0.03 + w * 0.006)) * z * z * (0.2 + 1.5 * h);
    vec3 p = vec3(aInst.xy + lp * (0.8 + 0.4 * h) + off, -0.18 + z * (h * (0.75 + 0.5 * bl) + 0.18));
    vW = p; vZ = z; vSeed = s; vBlade = bl;
    gl_Position = uVP * vec4(p, 1.0);
}
"""
    val GRASS_FS = """#version 300 es
precision highp float;
$COMMON
in vec3 vW; in float vZ; in float vSeed; in float vBlade;
out vec4 o;
void main() {
    // the barene as they look most of the year: grey-green, straw, pale ochre, a little rust of salicornia
    vec3 c0 = vec3(0.30, 0.33, 0.22), c1 = vec3(0.42, 0.43, 0.34), c2 = vec3(0.55, 0.50, 0.33), c3 = vec3(0.62, 0.53, 0.30), c4 = vec3(0.45, 0.26, 0.18);
    float s = fract(vSeed * 0.7 + vBlade * 0.45);
    vec3 col = s < 0.3 ? mix(c0, c1, s / 0.3) : (s < 0.62 ? mix(c1, c2, (s - 0.3) / 0.32) : (s < 0.93 ? mix(c2, c3, (s - 0.62) / 0.31) : c4));
    col *= 0.85 + 0.3 * vBlade;                                // blade to blade
    col *= 0.5 + 0.6 * vZ;                                     // darker, wet bases; sunlit tips
    vec3 lit = col * (uSkyAmb * 1.25 + uSunCol * (0.35 + 0.45 * max(uSunDir.z, 0.0)));
    lit += uSunCol * col * 0.25 * vZ * vZ;                       // light through the blades
    o = vec4(fog(lit, vW), 1.0);
}
"""

    // ------------------------------------------------------------------ gulls (instanced, wing beat in the vertex shader)
    const val GULL_VS = """#version 300 es
layout(location=0) in vec4 aPos; layout(location=2) in vec4 aI0; layout(location=4) in vec4 aI1;
uniform mat4 uVP;
out vec3 vW; out float vPart; out float vSpan; out float vSw;
void main() {
    float phase = aI1.x, amp = aI1.y, fold = aI1.z, bank = aI1.w;
    // a swallow (fold sent as -1 - fold): the same body, much smaller and slimmer, dark above, pale below
    float sw = 0.0; if (fold < -0.5) { sw = 1.0; fold = -fold - 1.0; }
    vec3 p = aPos.xyz * (sw > 0.5 ? vec3(0.40, 0.46, 0.36) : vec3(1.1)); float part = aPos.w;
    // perched (wings folded), the 4th value is the long call instead of the bank: head thrown up, bill open,
    // wings held a little away from the body
    float call = fold > 0.95 ? bank : 0.0;
    if (fold > 0.95) bank = 0.0;
    if (call > 0.0 && (part < 0.5 || part > 2.5) && p.x > 0.13) {
        float a = call * 1.05 + (part > 2.5 && p.z < 0.052 ? call * 0.45 : 0.0);
        vec2 q = p.xz - vec2(0.11, 0.06);
        p.xz = vec2(0.11, 0.06) + vec2(q.x * cos(a) - q.y * sin(a), q.x * sin(a) + q.y * cos(a));
    }
    if (call > 0.0 && part > 0.5 && part < 2.5) fold -= call * 0.22;
    float span = abs(p.y); float sg = p.y < 0.0 ? -1.0 : 1.0;
    if (part > 0.5 && part < 2.5) {
        float sh = 0.06, el = 0.40;
        // the arm about the shoulder, the hand about the elbow, a little behind it (the wing tip lags)
        float a1 = amp * 0.75 * sin(phase);
        float a2 = a1 + amp * 0.45 * sin(phase - 0.7);
        float r1 = min(span, el) - sh;
        float yy = sh + r1 * cos(a1); float zz = p.z + r1 * sin(a1);
        if (span > el) { float r2 = span - el; yy += r2 * cos(a2); zz += r2 * sin(a2); }
        vec3 spread = vec3(p.x, sg * yy, zz);
        // folded: laid back along the body, the tips crossed over the tail
        vec3 folded = vec3(p.x - (span - sh) * 0.62, sg * (sh + (span - sh) * 0.10), p.z + 0.03 + (span - sh) * 0.04);
        p = mix(spread, folded, fold);
    }
    float cb = cos(bank), sb = sin(bank);
    p = vec3(p.x, p.y * cb - p.z * sb, p.y * sb + p.z * cb);
    float ch = cos(aI0.w), shh = sin(aI0.w);
    vec3 w = vec3(aI0.x + p.x * ch - p.y * shh, aI0.y + p.x * shh + p.y * ch, aI0.z + p.z);
    vW = w; vPart = part; vSpan = span; vSw = sw;
    gl_Position = uVP * vec4(w, 1.0);
}
"""
    val GULL_FS = """#version 300 es
precision highp float;
$COMMON
in vec3 vW; in float vPart; in float vSpan; in float vSw;
out vec4 o;
void main() {
    vec3 n = normalize(cross(dFdx(vW), dFdy(vW)));
    vec3 v = normalize(uCam - vW);
    if (dot(n, v) < 0.0) n = -n;
    vec3 col = vec3(0.88, 0.89, 0.88);                                   // white head and body
    if (vPart > 0.5 && vPart < 2.5) {
        col = n.z > 0.0 ? vec3(0.55, 0.60, 0.65) : vec3(0.82, 0.83, 0.83); // grey mantle above, white below
        if (vSpan > 0.60) col = vec3(0.05);                              // black wing tips
    }
    if (vPart > 2.5) col = vec3(0.90, 0.72, 0.12);                       // yellow bill
    if (vSw > 0.5) col = n.z > 0.2 ? vec3(0.06, 0.08, 0.16) : vec3(0.78, 0.74, 0.68);   // swallow: blue-black, cream belly
    col = lin(col);
    float dif = max(dot(n, uSunDir), 0.0);
    vec3 lit = col * (uSkyAmb * 1.2 + uSunCol * 0.5 * dif);
    o = vec4(fog(lit, vW), 1.0);
}
"""

    const val COPY_FS = """#version 300 es
precision mediump float;
in vec2 vUv; uniform sampler2D uTex; uniform vec3 uTint;
out vec4 o;
void main() { o = vec4(texture(uTex, vUv).rgb * uTint, 1.0); }
"""
    const val BLUR_FS = """#version 300 es
precision mediump float;
in vec2 vUv; uniform sampler2D uTex; uniform vec2 uDir;
out vec4 o;
void main() {
    vec3 c = texture(uTex, vUv).rgb * 0.227;
    c += (texture(uTex, vUv + uDir * 1.385).rgb + texture(uTex, vUv - uDir * 1.385).rgb) * 0.316;
    c += (texture(uTex, vUv + uDir * 3.231).rgb + texture(uTex, vUv - uDir * 3.231).rgb) * 0.070;
    o = vec4(c, 1.0);
}
"""
    const val MOBILE_FS = """#version 300 es
precision highp float;
in vec2 vUv; uniform sampler2D uScene; uniform sampler2D uBloom; uniform vec2 uTexel; uniform float uExposure;
uniform float uSharpen; uniform float uBloomK; uniform float uWasted; uniform float uBlack;
// the grade by time of day and weather (core/Grade): 0 = the look as before
uniform vec3 uGradeGain; uniform vec3 uGradeLift; uniform float uGradeSat;
// seen through the police's scanner: how much, time, how far the picture is open; 0 = off
uniform vec3 uScope;
out vec4 o;
uniform float uDith;       // half a step of the screen's 256 up or down, a different one at each pixel: no bands in dark skies and fog (0: off)
float dith() { highp float r = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))); return (float(r) - 0.5) * uDith; }
// the HDR screen (render/HdrScreen): x = how many times brighter than white it can go (0 or 1: an ordinary picture, nothing
// changes), y = from what light on. Only what is far brighter than a sunlit wall goes past white
uniform vec2 uHdr;
float hdrBoost(vec3 x) { if (uHdr.x <= 1.0) return 1.0; float d = max(0.0, max(x.r, max(x.g, x.b)) / max(uHdr.y, 0.1) - 1.0); return 1.0 + (uHdr.x - 1.0) * d * d / (d * d + d + 1.0); }
vec3 aces(vec3 x) { const float a = 2.51, b = 0.03, c = 2.43, d = 0.59, e = 0.14; return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0); }
float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
// a sample that isn't a sane number (NaN / inf in a channel: the coloured specks on Mali GPUs) - by comparison,
// because those compilers may drop isnan(); flagged by a negative red so it can be repaired from its neighbours
vec3 tap(vec2 uv) {
    vec3 c = texture(uScene, uv).rgb;
    bool good = c.r >= 0.0 && c.r <= 60000.0 && c.g >= 0.0 && c.g <= 60000.0 && c.b >= 0.0 && c.b <= 60000.0;
    return good ? min(c, vec3(64.0)) : vec3(-1.0);
}
void main() {
    vec3 c = tap(vUv);
    vec3 a = tap(vUv + uTexel * vec2(0.0, -1.0));
    vec3 b = tap(vUv + uTexel * vec2(-0.8660254, 0.5));
    vec3 d = tap(vUv + uTexel * vec2(0.8660254, 0.5));
    vec3 ok = step(vec3(0.0), vec3(a.r,b.r,d.r));
    vec3 avg = (a*ok.x + b*ok.y + d*ok.z) / max(1.0, dot(ok,vec3(1.0)));
    if (c.r < 0.0) c = avg;
    float contrast = abs(luma(c-avg)) / (1.0 + luma(c+avg));
    // Blend hard edges, sharpen low-contrast detail in the same four samples.
    float weight = mix(uSharpen, -0.18, smoothstep(0.045,0.19,contrast));
    vec3 col = max(vec3(0.0), c + weight*(c-avg));
    // a branch, not a multiply: with bloom off the bloom buffer may hold garbage, and NaN * 0 is still NaN
    if (uBloomK > 0.0) { vec3 bl = texture(uBloom, vUv).rgb; if (bl.r >= 0.0 && bl.r <= 64.0 && bl.g >= 0.0 && bl.g <= 64.0 && bl.b >= 0.0 && bl.b <= 64.0) col += bl * 0.35 * uBloomK; }
    if (!(col.r >= 0.0 && col.r <= 64.0 && col.g >= 0.0 && col.g <= 64.0 && col.b >= 0.0 && col.b <= 64.0)) col = avg;
    col = clamp(col, vec3(0.0), vec3(64.0));
    float past = hdrBoost(col * uExposure);
    col = aces(col * uExposure);
    col = mix(vec3(luma(col)), col, 1.08 + uGradeSat);
    col = col * vec3(1.02, 1.0, 0.97) * (1.0 + uGradeGain) + uGradeLift * (1.0 - col);
    vec2 vc = vUv - 0.5;
    col *= 1.0 - dot(vc, vc) * 0.35;
    // WASTED: everything drained to a hard red (and the edges darker), then down to black
    if (uWasted > 0.0) {
        float l = luma(col);
        vec3 red = vec3(min(1.0, l * 1.35 + 0.05), l * 0.22, l * 0.2);
        col = mix(col, red, 0.9 * uWasted) * (1.0 - dot(vc, vc) * 0.6 * uWasted);
    }
    if (uScope.x > 0.0) {
        col = mix(col, luma(col) * vec3(0.82, 1.03, 1.12), 0.40 * uScope.x) * (1.08 - dot(vc, vc) * 0.55 * uScope.x);
        vec2 px = floor(gl_FragCoord.xy * 0.5); float gr = fract(sin(dot(px + floor(uScope.y * 12.0) * 7.0, vec2(12.9898, 78.233))) * 43758.5);
        col = (col + (gr - 0.5) * 0.022 * uScope.x) * (1.0 - 0.10 * uScope.x * step(2.0, mod(gl_FragCoord.y, 4.0)));
        float e = abs(vc.y) * 2.0; if (e > uScope.z) col = vec3(0.004, 0.007, 0.010);
        if (uScope.z < 0.995) col += vec3(0.45, 0.85, 1.0) * smoothstep(0.03, 0.0, abs(e - uScope.z));
    }
    col *= 1.0 - uBlack;
    o = vec4(pow(clamp(col, vec3(0.0), vec3(1.0)) * past, vec3(1.0 / 2.2)) + dith(), 1.0);
}
"""

    const val COMPOSITE_FS = """#version 300 es
precision highp float;
in vec2 vUv; uniform sampler2D uScene; uniform sampler2D uBloom; uniform vec2 uTexel; uniform float uExposure;
uniform float uSharpen; uniform float uBloomK; uniform float uWasted; uniform float uBlack;
// the grade by time of day and weather (core/Grade): 0 = the look as before
uniform vec3 uGradeGain; uniform vec3 uGradeLift; uniform float uGradeSat;
// seen through the police's scanner: how much, time, how far the picture is open; 0 = off
uniform vec3 uScope;
// looking closely at one thing (the police's scanner): sharp inside uFocus (middle, half size), soft round it; 0 = off
uniform vec4 uFocus; uniform float uFocusK;
out vec4 o;
uniform float uDith;       // half a step of the screen's 256 up or down, a different one at each pixel: no bands in dark skies and fog (0: off)
float dith() { highp float r = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))); return (float(r) - 0.5) * uDith; }
// the HDR screen (render/HdrScreen): x = how many times brighter than white it can go (0 or 1: an ordinary picture, nothing
// changes), y = from what light on. Only what is far brighter than a sunlit wall goes past white
uniform vec2 uHdr;
float hdrBoost(vec3 x) { if (uHdr.x <= 1.0) return 1.0; float d = max(0.0, max(x.r, max(x.g, x.b)) / max(uHdr.y, 0.1) - 1.0); return 1.0 + (uHdr.x - 1.0) * d * d / (d * d + d + 1.0); }
vec3 aces(vec3 x) { const float a = 2.51, b = 0.03, c = 2.43, d = 0.59, e = 0.14; return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0); }
float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
// a sample that isn't a sane number (NaN / inf in a channel: the coloured specks on Mali GPUs) - by comparison,
// because those compilers may drop isnan(); flagged by a negative red so it can be repaired from its neighbours
vec3 tap(vec2 uv) {
    vec3 c = texture(uScene, uv).rgb;
    bool good = c.r >= 0.0 && c.r <= 60000.0 && c.g >= 0.0 && c.g <= 60000.0 && c.b >= 0.0 && c.b <= 60000.0;
    return good ? min(c, vec3(64.0)) : vec3(-1.0);
}
void main() {
    vec3 cM = tap(vUv);
    vec3 cN = tap(vUv + vec2(0.0, uTexel.y)), cS = tap(vUv - vec2(0.0, uTexel.y));
    vec3 cE = tap(vUv + vec2(uTexel.x, 0.0)), cW = tap(vUv - vec2(uTexel.x, 0.0));
    // repair broken samples from the good neighbours (a lone bad pixel disappears instead of showing as a speck)
    vec3 sum = vec3(0.0); float cnt = 0.0;
    if (cN.r >= 0.0) { sum += cN; cnt += 1.0; } if (cS.r >= 0.0) { sum += cS; cnt += 1.0; }
    if (cE.r >= 0.0) { sum += cE; cnt += 1.0; } if (cW.r >= 0.0) { sum += cW; cnt += 1.0; }
    vec3 nb = cnt > 0.0 ? sum / cnt : vec3(0.3, 0.32, 0.34);
    if (cM.r < 0.0) cM = nb;
    if (cN.r < 0.0) cN = nb; if (cS.r < 0.0) cS = nb; if (cE.r < 0.0) cE = nb; if (cW.r < 0.0) cW = nb;
    float lM = luma(cM / (1.0 + cM)), lN = luma(cN / (1.0 + cN)), lS = luma(cS / (1.0 + cS)), lE = luma(cE / (1.0 + cE)), lW = luma(cW / (1.0 + cW));
    float range = max(max(lN, lS), max(max(lE, lW), lM)) - min(min(lN, lS), min(min(lE, lW), lM));
    vec3 col = cM;
    if (range > 0.08) {
        vec2 dir = normalize(vec2(-((lN + lS) - (lE + lW)), (lN - lS) + (lE - lW) + 1e-4)) * uTexel;
        vec3 a = tap(vUv + dir * 0.5), b = tap(vUv - dir * 0.5);
        col = ((a.r >= 0.0 ? a : cM) + (b.r >= 0.0 ? b : cM) + cM) / 3.0;
    }
    // contrast-adaptive sharpening: restores the crispness lost to the internal resolution and FXAA
    if (uSharpen > 0.0) {
        vec3 avg = (cN + cS + cE + cW) * 0.25;
        float amt = uSharpen * (1.0 - smoothstep(0.15, 0.6, range));     // less on hard edges (no halos)
        col = max(col + (col - avg) * amt * 1.6, vec3(0.0));
    }
    if (uFocusK > 0.0) {
        vec2 fd = max(abs(vUv - uFocus.xy) - uFocus.zw, vec2(0.0)); float fr = smoothstep(0.0, 0.16, length(fd)) * uFocusK;
        if (fr > 0.01) {
            vec3 fs = col; float fn = 1.0;
            for (int i = 0; i < 12; i++) { float an = float(i) * 2.39996; vec3 q = tap(vUv + vec2(cos(an), sin(an)) * uTexel * (1.5 + 0.72 * float(i)) * fr); if (q.r >= 0.0) { fs += q; fn += 1.0; } }
            col = fs / fn;
        }
    }
    // a branch, not a multiply: with bloom off the bloom buffer may hold garbage, and NaN * 0 is still NaN
    if (uBloomK > 0.0) { vec3 bl = texture(uBloom, vUv).rgb; if (bl.r >= 0.0 && bl.r <= 64.0 && bl.g >= 0.0 && bl.g <= 64.0 && bl.b >= 0.0 && bl.b <= 64.0) col += bl * 0.35 * uBloomK; }
    if (!(col.r >= 0.0 && col.r <= 64.0 && col.g >= 0.0 && col.g <= 64.0 && col.b >= 0.0 && col.b <= 64.0)) col = nb;
    col = clamp(col, vec3(0.0), vec3(64.0));
    float past = hdrBoost(col * uExposure);
    col = aces(col * uExposure);
    col = mix(vec3(luma(col)), col, 1.08 + uGradeSat);
    col = col * vec3(1.02, 1.0, 0.97) * (1.0 + uGradeGain) + uGradeLift * (1.0 - col);
    vec2 vc = vUv - 0.5;
    col *= 1.0 - dot(vc, vc) * 0.35;
    // WASTED: everything drained to a hard red (and the edges darker), then down to black
    if (uWasted > 0.0) {
        float l = luma(col);
        vec3 red = vec3(min(1.0, l * 1.35 + 0.05), l * 0.22, l * 0.2);
        col = mix(col, red, 0.9 * uWasted) * (1.0 - dot(vc, vc) * 0.6 * uWasted);
    }
    if (uScope.x > 0.0) {
        col = mix(col, luma(col) * vec3(0.82, 1.03, 1.12), 0.40 * uScope.x) * (1.08 - dot(vc, vc) * 0.55 * uScope.x);
        vec2 px = floor(gl_FragCoord.xy * 0.5); float gr = fract(sin(dot(px + floor(uScope.y * 12.0) * 7.0, vec2(12.9898, 78.233))) * 43758.5);
        col = (col + (gr - 0.5) * 0.022 * uScope.x) * (1.0 - 0.10 * uScope.x * step(2.0, mod(gl_FragCoord.y, 4.0)));
        float e = abs(vc.y) * 2.0; if (e > uScope.z) col = vec3(0.004, 0.007, 0.010);
        if (uScope.z < 0.995) col += vec3(0.45, 0.85, 1.0) * smoothstep(0.03, 0.0, abs(e - uScope.z));
    }
    col *= 1.0 - uBlack;
    o = vec4(pow(clamp(col, vec3(0.0), vec3(1.0)) * past, vec3(1.0 / 2.2)) + dith(), 1.0);
}
"""
}
