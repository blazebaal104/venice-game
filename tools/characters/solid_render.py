"""Solid shaded triangle renderer for look previews and wardrobe thumbnails.

The old chr_preview/look_preview renderers draw barycentric point splats, so
every model looks like it is made of dots and small skin-through-cloth patches
are hard to judge. This renders real filled triangles with textures and a
z-buffer on an offscreen GL context (Mesa llvmpipe is fine), so what you see
is the fitted assembly as solid surfaces, like on the phone minus game lighting.

Needs moderngl + a display or Xvfb:
    python3 -m venv ~/workspace/tools/render-venv
    ~/workspace/tools/render-venv/bin/pip install moderngl numpy pillow scipy
    xvfb-run -a ~/workspace/tools/render-venv/bin/python -I make_thumbs.py
"""
import os
import numpy as np
from PIL import Image

_ctx = None
_prog = None
_tex_cache = {}

VERT = """
#version 330
in vec3 pos; in vec3 nrm; in vec2 uv; in vec3 col;
out vec3 vN; out vec2 vUv; out vec3 vCol;
uniform vec4 frame;   // cx, cz, span, yaw
void main() {
    float cy = cos(frame.w), sy = sin(frame.w);
    float x = (pos.x - frame.x) * cy - pos.y * sy;
    float d = (pos.x - frame.x) * sy + pos.y * cy;
    vN = vec3(nrm.x * cy - nrm.y * sy, nrm.z, nrm.x * sy + nrm.y * cy);
    vUv = uv; vCol = col;
    gl_Position = vec4(x / frame.z * 2.0, (pos.z - frame.y) / frame.z * 2.0, d * 0.5, 1.0);
}
"""
FRAG = """
#version 330
in vec3 vN; in vec2 vUv; in vec3 vCol;
out vec4 frag;
uniform sampler2D tex;
uniform vec3 tint;
uniform float useTex;
uniform float flatCol;
void main() {
    if (flatCol > 0.5) { frag = vec4(vCol, 1.0); return; }
    vec4 c = useTex > 0.5 ? texture(tex, fract(vUv)) : vec4(0.72, 0.72, 0.72, 1.0);
    if (c.a < 0.08) discard;  // game: alpha-test cut 0.5 then blend pass cut 0.02; 0.45 here made hair look bald
    vec3 N = normalize(vN);
    if (!gl_FrontFacing) N = -N;
    vec3 L = normalize(vec3(-0.45, 0.62, -0.75));
    float sh = 0.52 + 0.80 * clamp(dot(N, L) * 0.85 + 0.25, 0.0, 1.0);
    frag = vec4(c.rgb * tint * sh, 1.0);
}
"""


def _gl():
    global _ctx, _prog
    if _ctx is None:
        import moderngl
        _ctx = moderngl.create_standalone_context()
        _prog = _ctx.program(vertex_shader=VERT, fragment_shader=FRAG)
    return _ctx, _prog


def _texture(ctx, texdir, name):
    if name not in _tex_cache:
        im = Image.open(os.path.join(texdir, name)).convert('RGBA')
        t = ctx.texture(im.size, 4, im.tobytes())
        t.filter = (ctx.LINEAR_MIPMAP_LINEAR, ctx.LINEAR)
        t.build_mipmaps()
        _tex_cache[name] = t
    return _tex_cache[name]


def render_solid(c, path=None, size=700, yaw=0.0, build=0.0, frame=30, focus=None,
                 texdir=None, tint=None, flat=False):
    """Render an assembled character dict (look_preview.assemble*) as solid triangles.

    focus: (x0, z0, x1, z1) in metres, same convention as look_preview.render.
    Returns a PIL Image; also saves to path if given.
    """
    from chr_preview import posed
    if texdir is None:
        from look_preview import ROOT
        texdir = os.path.join(ROOT, 'tex')
    ctx, prog = _gl()
    parts = posed(c, frame, build=build * 0.028 if build >= 0 else build * 0.014)
    allq = np.concatenate([q for _, q, _ in parts])
    lo, hi = allq.min(0), allq.max(0)
    if focus is not None:
        lo = np.array([focus[0], lo[1], focus[1]])
        hi = np.array([focus[2], hi[1], focus[3]])
    span = max(hi[2] - lo[2], hi[0] - lo[0]) * 1.06
    cx, cz = (lo[0] + hi[0]) / 2, (lo[2] + hi[2]) / 2

    fbo = ctx.framebuffer(color_attachments=[ctx.texture((size, size), 4)],
                          depth_attachment=ctx.depth_renderbuffer((size, size)))
    fbo.use()
    ctx.viewport = (0, 0, size, size)
    ctx.clear(0.10, 0.11, 0.13, 1.0)
    ctx.enable(ctx.DEPTH_TEST)
    prog['frame'].value = (float(cx), float(cz), float(span), float(yaw))
    prog['flatCol'].value = 1.0 if flat else 0.0
    for p, Q, N in parts:
        # per-part tint mirrors Driver.bindPart's per-part uTint (hair vs beard colour)
        prog['tint'].value = p.get('tint') or tint or (1.0, 1.0, 1.0)
        idx = p['idx'].astype(np.int32)
        if len(idx) == 0:
            continue
        col = p.get('col')
        if col is None:
            col = np.full((len(Q), 3), 0.72, np.float32)
        data = np.hstack([Q.astype(np.float32), N.astype(np.float32),
                          p['v']['uv'].astype(np.float32), col.astype(np.float32)]).tobytes()
        vbo = ctx.buffer(data)
        ibo = ctx.buffer(idx.tobytes())
        vao = ctx.vertex_array(prog, [(vbo, '3f 3f 2f 3f', 'pos', 'nrm', 'uv', 'col')], ibo)
        if p['tex']:
            _texture(ctx, texdir, p['tex']).use(0)
            prog['useTex'].value = 1.0
        else:
            prog['useTex'].value = 0.0
        if p['flags'] & 8:  # twoSided, same flag the game checks
            ctx.disable(ctx.CULL_FACE)
        else:
            ctx.enable(ctx.CULL_FACE)
            ctx.cull_face = 'back'
        vao.render()
        vao.release(); vbo.release(); ibo.release()
    raw = fbo.read(components=3)
    fbo.release()
    im = Image.frombytes('RGB', (size, size), raw).transpose(Image.FLIP_TOP_BOTTOM)
    if path:
        im.save(path)
    return im
