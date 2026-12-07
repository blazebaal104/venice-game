package editor

/** The editor's own small shaders (same GLSL ES 3.0 dialect as the game's). */
object EditorShaders {
    /** flat colour: overlays, selection, picking ids, heads. aPos + per-vertex colour (attribute 1, rgba) */
    const val FLAT_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec4 aCol;
uniform mat4 uVP; uniform mat4 uModel;
out vec4 vCol;
void main() { vCol = aCol; gl_Position = uVP * uModel * vec4(aPos, 1.0); }
"""
    const val FLAT_FS = """#version 300 es
precision highp float;
in vec4 vCol;
uniform vec4 uTint;      // multiplies the vertex colour; alpha < 0: use uTint as is (picking ids)
out vec4 o;
void main() { o = uTint.a < 0.0 ? vec4(uTint.rgb, 1.0) : vCol * uTint; }
"""
}
