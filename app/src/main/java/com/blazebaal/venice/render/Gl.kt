// Thin OpenGL ES 3.0 helpers: programs, vertex buffers, textures.
package com.blazebaal.venice.render

import android.opengl.GLES30.*
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** see core/FastMath.kt: a plain sqrt instead of the slow library hypot (this one wins inside the package) */
fun hypot(x: Float, y: Float): Float = kotlin.math.sqrt(x * x + y * y)

class Program(vs: String, fs: String, name: String) {
    val id: Int
    private val locs = HashMap<String, Int>()

    init {
        fun compile(type: Int, src: String): Int {
            val s = glCreateShader(type)
            glShaderSource(s, src); glCompileShader(s)
            val ok = IntArray(1); glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) { val log = glGetShaderInfoLog(s); Log.e("Venice", "$name shader error: $log"); throw RuntimeException("$name: $log") }
            return s
        }
        id = glCreateProgram()
        glAttachShader(id, compile(GL_VERTEX_SHADER, vs)); glAttachShader(id, compile(GL_FRAGMENT_SHADER, fs))
        glLinkProgram(id)
        val ok = IntArray(1); glGetProgramiv(id, GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) { val log = glGetProgramInfoLog(id); Log.e("Venice", "$name link error: $log"); throw RuntimeException("$name: $log") }
    }

    // Redundant state never reaches the driver. Every common() call used to send ~25 uniforms and every chunk its
    // model matrix, changed or not. Each call is a JNI hop, and on ANGLE (the S26's Xclipse runs GLES as a layer over
    // Vulkan) any uniform write marks the program's whole uniform block dirty: the next draw copies all of it into a
    // fresh buffer and rebinds a descriptor set. So a value that is already set is skipped, and so is a program that
    // is already in use.
    fun use() { if (current != id) { glUseProgram(id); current = id } }
    private fun location(n: String) = locs.getOrPut(n) { glGetUniformLocation(id, n) }
    /** for code that calls glUniform* itself: that location is then never cached (it can change behind our back) */
    fun loc(n: String): Int { val l = location(n); if (l >= 0) slot(l)?.let { it[16] = EXTERNAL }; return l }
    private var cache = arrayOfNulls<FloatArray>(32)
    /** last values sent to [l] (16 floats; [16] = how many are valid, EXTERNAL = never cache), or null when too high */
    private fun slot(l: Int): FloatArray? {
        if (l >= 4096) return null
        if (l >= cache.size) cache = cache.copyOf(maxOf(l + 1, cache.size * 2))
        return cache[l] ?: FloatArray(17).also { cache[l] = it }
    }
    /** true when [l] already holds these [k] values (and remembers them otherwise) */
    private inline fun same(l: Int, k: Int, get: (Int) -> Float): Boolean {
        val s = slot(l) ?: return false
        if (s[16] == EXTERNAL) return false
        if (s[16] == k.toFloat()) {
            var eq = true
            for (j in 0 until k) if (s[j] != get(j)) { eq = false; break }
            if (eq) return true
        }
        for (j in 0 until k) s[j] = get(j)
        s[16] = k.toFloat()
        return false
    }
    fun mat4(n: String, m: FloatArray) { val l = location(n); if (l >= 0 && !same(l, 16) { m[it] }) glUniformMatrix4fv(l, 1, false, m, 0) }
    fun vec2(n: String, x: Float, y: Float) { val l = location(n); if (l >= 0 && !same(l, 2) { if (it == 0) x else y }) glUniform2f(l, x, y) }
    fun vec3(n: String, x: Float, y: Float, z: Float) { val l = location(n); if (l >= 0 && !same(l, 3) { when (it) { 0 -> x; 1 -> y; else -> z } }) glUniform3f(l, x, y, z) }
    fun vec3(n: String, v: FloatArray) { val l = location(n); if (l >= 0 && !same(l, 3) { v[it] }) glUniform3f(l, v[0], v[1], v[2]) }
    fun vec4(n: String, x: Float, y: Float, z: Float, w: Float) { val l = location(n); if (l >= 0 && !same(l, 4) { when (it) { 0 -> x; 1 -> y; 2 -> z; else -> w } }) glUniform4f(l, x, y, z, w) }
    fun f(n: String, v: Float) { val l = location(n); if (l >= 0 && !same(l, 1) { v }) glUniform1f(l, v) }
    fun i(n: String, v: Int) { val l = location(n); if (l >= 0 && !same(l, 1) { v.toFloat() }) glUniform1i(l, v) }

    companion object {
        private const val EXTERNAL = -1f
        /** the program in use (0 = unknown: the frame start and a new GL context reset it) */
        @JvmStatic var current = 0
    }
}

fun floatBuffer(a: FloatArray): FloatBuffer =
    ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }

/** Triangle mesh with the 12-float layout (pos, normal, uv, attr) unless told otherwise.
 *  Built from an array it is welded (core/MeshIndex): equal vertices stored and shaded once, normals in 4 bytes instead
 *  of 12. [count] and the ranges given to drawRange still number the original, written-out vertices. */
class Mesh(buf: FloatBuffer?, val count: Int, private val stride: Int = 12, private val layout: IntArray = intArrayOf(3, 3, 2, 4), src: FloatArray? = null, packedNormals: Boolean = false, tenBit: Boolean = false,
           /** a ready index list ([count] entries into [verts] vertices, streamed in with fill / fillIndex) */
           indexed: Boolean = false, val verts: Int = count, weld: Boolean = src != null && stride >= 12 && count >= 60,
           /** will be changed in place by something that depends on the vertex alone (dents): stays welded */
           private val dynamic: Boolean = false) {
    val vao: Int; val vbo: Int
    private var ibo = 0; private var type = 0; private var isz = 0
    private var from: IntArray? = null; private var ten = false        // dynamic: where each distinct vertex comes from
    /** from an array: uploaded in pieces through one shared staging buffer (on Android a direct buffer is a block of the
     *  Java heap that can't move: one per mesh, thrown away at once, left that space full of holes until a city tile's
     *  big buffer no longer fit anywhere) */
    constructor(data: FloatArray, stride: Int = 12, layout: IntArray = intArrayOf(3, 3, 2, 4), dynamic: Boolean = false) : this(null, data.size / stride, stride, layout, data, dynamic = dynamic)

    companion object {
        /** meshes made so far (the bench logs it: standing still it must not move) */
        @JvmField var made = 0
        private const val STAGE = 1 shl 18          // floats (1 MB)
        private var stage: FloatBuffer? = null; private var stageI: java.nio.IntBuffer? = null; private var stageB: ByteBuffer? = null
        private val DEFAULT = intArrayOf(3, 3, 2, 4)
        private fun stage(): FloatBuffer {
            stage?.let { return it }
            val b = ByteBuffer.allocateDirect(STAGE * 4).order(ByteOrder.nativeOrder())
            stageB = b; stageI = b.asIntBuffer()
            return b.asFloatBuffer().also { stage = it }
        }
        /** data[from until from + n] into the bound GL_ARRAY_BUFFER at float offset `at`, a megabyte at a time (GL thread) */
        fun stream(data: FloatArray, from: Int, n: Int, at: Int) {
            val st = stage()
            var done = 0
            while (done < n) {
                val k = kotlin.math.min(STAGE, n - done)
                st.clear(); st.put(data, from + done, k); st.flip()
                glBufferSubData(GL_ARRAY_BUFFER, (at + done) * 4, k * 4, st)
                done += k
            }
        }
        /** index[from until from + n] into the bound GL_ELEMENT_ARRAY_BUFFER, as shorts or ints */
        private fun streamIndex(ix: IntArray, from: Int, n: Int, short: Boolean) {
            stage(); val sb = stageB!!; val cap = if (short) STAGE * 2 else STAGE
            var done = 0
            while (done < n) {
                val k = kotlin.math.min(cap, n - done)
                if (short) {
                    // (two indices an int, little-endian: every Android device)
                    val st = stageI!!; st.clear()
                    var i = 0
                    while (i + 1 < k) { st.put(ix[from + done + i] or (ix[from + done + i + 1] shl 16)); i += 2 }
                    if (i < k) st.put(ix[from + done + i])
                    sb.clear(); sb.limit(k * 2)
                    glBufferSubData(GL_ELEMENT_ARRAY_BUFFER, (from + done) * 2, k * 2, sb)
                } else {
                    val st = stageI!!; st.clear(); st.put(ix, from + done, k); st.flip()
                    glBufferSubData(GL_ELEMENT_ARRAY_BUFFER, (from + done) * 4, k * 4, st)
                }
                done += k
            }
        }
    }

    /** its size on the GPU (for MemTrack); declared before init, which sets it */
    private var bytes = 0L

    init {
        val a = IntArray(1)
        glGenVertexArrays(1, a, 0); vao = a[0]
        glGenBuffers(1, a, 0); vbo = a[0]
        made++
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        val w = if (weld && src != null && com.blazebaal.venice.core.MeshIndex.enabled) (com.blazebaal.venice.core.MeshIndex.take(src) ?: com.blazebaal.venice.core.MeshIndex.weld(src, count, stride))?.takeIf { it.verts < count * 0.86f } else null
        if (w != null && src != null) {
            // the shared layout: the normal in one word (as long as it is one)
            ten = stride == 12 && layout.contentEquals(DEFAULT) && unit(src, w.src!!, w.verts)
            val fs = if (ten) 10 else stride
            glBufferData(GL_ARRAY_BUFFER, w.verts * fs * 4, null, GL_STATIC_DRAW)
            gather(src, w.src!!, w.verts, fs)
            if (dynamic) from = w.src.copyOf(w.verts)
            attribs(fs, if (ten) 2 else 0)
            index(w.verts, w.index)
            track(w.verts.toLong() * fs * 4 + count.toLong() * isz)
        } else {
            if (buf != null) { buf.position(0); glBufferData(GL_ARRAY_BUFFER, count * stride * 4, buf, GL_STATIC_DRAW) }
            else { glBufferData(GL_ARRAY_BUFFER, verts * stride * 4, null, GL_STATIC_DRAW); if (src != null && count > 0) stream(src, 0, count * stride, 0) }
            attribs(stride, if (!packedNormals) 0 else if (tenBit) 2 else 1)
            if (indexed) index(verts, null)
            track(verts.toLong() * stride * 4 + (if (indexed) count.toLong() * isz else 0L))
        }
        glBindVertexArray(0)
    }
    /** the distinct vertices ([ix]: where each is in src) into the bound array buffer */
    private fun gather(src: FloatArray, ix: IntArray, nv: Int, fs: Int) {
        val st = stage(); val si = stageI!!; si.clear()          // (the index upload leaves its limit behind)
        var v = 0; val per = STAGE / fs
        while (v < nv) {
            val k = kotlin.math.min(per, nv - v)
            var at = 0
            for (i in 0 until k) {
                val o = ix[v + i] * stride
                st.clear(); st.position(at)
                if (ten) {
                    st.put(src, o, 3)
                    si.put(at + 3, com.blazebaal.venice.core.MeshIndex.normal10(src[o + 3], src[o + 4], src[o + 5]))
                    st.position(at + 4); st.put(src, o + 6, 6)
                } else st.put(src, o, stride)
                at += fs
            }
            st.position(0); st.limit(at)
            glBufferSubData(GL_ARRAY_BUFFER, v * fs * 4, k * fs * 4, st)
            v += k
        }
    }
    private fun unit(src: FloatArray, ix: IntArray, nv: Int): Boolean {
        for (v in 0 until nv) { val o = ix[v] * stride; for (k in 3..5) { val c = src[o + k]; if (!(c >= -1.001f && c <= 1.001f)) return false } }
        return true
    }
    private fun track(b: Long) { com.blazebaal.venice.MemTrack.vboAdd(b - bytes); bytes = b }
    /** the attributes of the bound VAO; [normals]: 0 three floats, 1 three signed bytes (the city), 2 10 bits an axis */
    private fun attribs(fs: Int, normals: Int) {
        var off = 0
        for ((loc, n) in layout.withIndex()) {
            glEnableVertexAttribArray(loc)
            if (normals != 0 && loc == 1) {
                if (normals == 1) glVertexAttribPointer(loc, 3, GL_BYTE, true, fs * 4, off * 4)
                else glVertexAttribPointer(loc, 4, GL_INT_2_10_10_10_REV, true, fs * 4, off * 4)
                off++
            } else {
                glVertexAttribPointer(loc, n, GL_FLOAT, false, fs * 4, off * 4)
                off += n
            }
        }
    }
    /** the index buffer of the bound VAO: 16-bit whenever the vertices fit */
    private fun index(nv: Int, ix: IntArray?) {
        val short = nv <= 65535
        type = if (short) GL_UNSIGNED_SHORT else GL_UNSIGNED_INT; isz = if (short) 2 else 4
        val a = IntArray(1); glGenBuffers(1, a, 0); ibo = a[0]
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo)
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, count * isz, null, GL_STATIC_DRAW)
        if (ix != null) streamIndex(ix, 0, count, short)
    }

    fun draw() { drawRange(0, count) }
    /** vertices first .. first+n only (one section of a model) */
    fun drawRange(first: Int, n: Int) {
        if (n <= 0) return
        glBindVertexArray(vao)
        if (ibo != 0) glDrawElements(GL_TRIANGLES, n, type, first * isz) else glDrawArrays(GL_TRIANGLES, first, n)
        com.blazebaal.venice.Bench.draws++; com.blazebaal.venice.Bench.verts += n; com.blazebaal.venice.Bench.catVerts[com.blazebaal.venice.Bench.cat] += n.toLong()
    }
    fun release() {
        glDeleteBuffers(if (ibo != 0) 2 else 1, intArrayOf(vbo, ibo), 0); glDeleteVertexArrays(1, intArrayOf(vao), 0)
        com.blazebaal.venice.MemTrack.vboAdd(-bytes); bytes = 0L
    }
    /** floats from .. from+n of src into the same place of this (empty-made) buffer: a big mesh uploaded a piece per
     *  call, spread over frames, instead of one 20 MB glBufferData that stalls the frame it lands in */
    fun fill(src: FloatBuffer, from: Int, n: Int) {
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        val st = stage()
        var done=0
        while(done<n) {
            val k=minOf(STAGE,n-done)
            val limit=src.limit()
            src.position(from+done); src.limit(from+done+k)
            st.clear(); st.put(src); st.flip()
            src.limit(limit); src.position(0)
            glBufferSubData(GL_ARRAY_BUFFER,(from+done)*4,k*4,st)
            done+=k
        }
    }
    /** indices from .. from+n (from even) of a mesh made with indexed = true */
    fun fillIndex(ix: IntArray, from: Int, n: Int) {
        glBindVertexArray(vao); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo)
        streamIndex(ix, from, n, isz == 2)
        glBindVertexArray(0)
    }
    /** a welded mesh changed: its shared vertices again if it is [dynamic], else written out, every vertex its own */
    private fun unweld(data: FloatArray) {
        from?.let { f ->
            // still the same corners shared: a dent moves equal vertices equally
            glBindBuffer(GL_ARRAY_BUFFER, vbo); gather(data, f, f.size, if (ten) 10 else stride)
            return
        }
        glBindVertexArray(vao); glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, count * stride * 4, null, GL_DYNAMIC_DRAW)
        stream(data, 0, kotlin.math.min(data.size, count * stride), 0)
        attribs(stride, 0)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0); glDeleteBuffers(1, intArrayOf(ibo), 0); ibo = 0
        glBindVertexArray(0)
        track(count.toLong() * stride * 4)
    }
    /** re-upload vertices first .. first+n from data (the same positions in it; data holds the whole mesh) */
    fun updateRange(data: FloatArray, first: Int, n: Int) {
        if (ibo != 0) { unweld(data); return }
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        // one scratch buffer, grown when needed (a direct buffer per dent piled up native memory)
        stream(data, first * 12, n * 12, first * 12)
    }
    /** new contents, same vertex count (a dent, a scratch) */
    fun update(data: FloatArray) {
        if (ibo != 0) { unweld(data); return }
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        stream(data, 0, kotlin.math.min(data.size, count * 12), 0)
    }
}

object Tex {
    fun create(w: Int, h: Int, format: Int, data: ByteArray, linear: Boolean, internal: Int): Int {
        val t = IntArray(1); glGenTextures(1, t, 0)
        glBindTexture(GL_TEXTURE_2D, t[0])
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
        val buf = ByteBuffer.allocateDirect(data.size).order(ByteOrder.nativeOrder()).put(data); buf.position(0)
        glTexImage2D(GL_TEXTURE_2D, 0, internal, w, h, 0, format, GL_UNSIGNED_BYTE, buf)
        val f = if (linear) GL_LINEAR else GL_NEAREST
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, f); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, f)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        return t[0]
    }
    fun release(id: Int) = glDeleteTextures(1, intArrayOf(id), 0)
}

/** Anisotropic filtering (GL_EXT_texture_filter_anisotropic, on practically every phone GPU): keeps pavement, quays and
 *  facades sharp when seen at a grazing angle instead of smearing them into blur (a big part of the "low-res" look). */
object Aniso {
    private const val MAX_ANISOTROPY = 0x84FE
    private const val MAX_MAX_ANISOTROPY = 0x84FF
    private var max = -1f
    fun apply(target: Int, wanted: Float = 8f) {
        if (max < 0f) {
            max = 0f
            try {
                if ((glGetString(GL_EXTENSIONS) ?: "").contains("texture_filter_anisotropic")) {
                    val v = FloatArray(1); glGetFloatv(MAX_MAX_ANISOTROPY, v, 0); max = v[0]
                }
            } catch (_: Exception) { }
        }
        if (max >= 2f) glTexParameterf(target, MAX_ANISOTROPY, minOf(wanted, max))
    }
}

/** Texture arrays for the photo materials: albedo (RGBA, non-premultiplied) and normal/roughness. */
/** Pre-compressed ETC2 RGB textures (tools/textures/etc2.py): 4 bits per pixel on the GPU instead of 32, uploaded
 *  straight from the APK with no Bitmap decode (no big RAM spike while loading). */
object Etc {
    const val RGB8 = 0x9274          // GL_COMPRESSED_RGB8_ETC2
    class Data(val w: Int, val h: Int, val levels: List<ByteBuffer>)
    fun read(ctx: android.content.Context, asset: String): Data? = try {
        java.io.DataInputStream(ctx.assets.open(asset).buffered(1 shl 16)).use { d ->
            val magic = ByteArray(4); d.readFully(magic)
            if (String(magic) != "ETC2") null else {
                val w = d.readInt(); val h = d.readInt(); val n = d.readInt()
                Data(w, h, List(n) { val len = d.readInt(); val b = ByteArray(len); d.readFully(b); ByteBuffer.allocateDirect(len).order(ByteOrder.nativeOrder()).put(b).also { it.position(0) } })
            }
        }
    } catch (e: java.io.IOException) { null }
    /** a mipmapped 2D texture from an .etc asset; 0 if the asset is missing */
    fun load2D(ctx: android.content.Context, asset: String, repeat: Boolean = false, aniso: Float = 4f): Int = read(ctx, asset)?.let { upload(it, repeat, aniso) } ?: 0
    /** With "Qualità delle texture: Bassa" (the low tier's automatic choice) the big sheets start at their second level: a
     *  quarter of the memory, and at that tier's resolution the finest level was all but never the one read */
    fun upload(e: Data, repeat: Boolean = false, aniso: Float = 4f): Int {
        val t = IntArray(1); glGenTextures(1, t, 0); glBindTexture(GL_TEXTURE_2D, t[0])
        val drop = if (com.blazebaal.venice.ui.Settings.texQuality == 0 && e.w >= 2048 && e.levels.size > 2) 1 else 0
        var w = maxOf(1, e.w shr drop); var h = maxOf(1, e.h shr drop); val lv = e.levels.drop(drop)
        for ((n, b) in lv.withIndex()) { glCompressedTexImage2D(GL_TEXTURE_2D, n, RGB8, w, h, 0, b.capacity(), b); w = maxOf(1, w / 2); h = maxOf(1, h / 2) }
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, if (lv.size > 1) GL_LINEAR_MIPMAP_LINEAR else GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        val wrap = if (repeat) GL_REPEAT else GL_CLAMP_TO_EDGE
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, wrap); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, wrap)
        Aniso.apply(GL_TEXTURE_2D, aniso)
        return t[0]
    }
}

object TexArrays {
    /** drop = 1: half resolution (256 px instead of 512), a quarter of the memory and texture traffic - for low-end GPUs */
    fun load(ctx: android.content.Context, count: Int, drop: Int = 0): IntArray {
        val ids = IntArray(2); glGenTextures(2, ids, 0)
        val size = 512 shr drop
        for ((k, prefix) in listOf(Pair("c_", "png"), Pair("n_", "jpg")).withIndex()) {
            glBindTexture(GL_TEXTURE_2D_ARRAY, ids[k])
            if (k == 1) {
                while (glGetError() != GL_NO_ERROR) { }
                val ok = loadEtcArray(ctx, count, drop)
                var err = 0; while (true) { val e = glGetError(); if (e == GL_NO_ERROR) break; if (err == 0) err = e }
                if (ok && err == 0) continue
                // a driver that refuses compressed arrays (or a layer missing): the plain pictures, in a fresh texture
                // (the storage of the old one is fixed) - otherwise every wall would be lit by garbage
                Log.w("Venice", "compressed texture array refused (0x${Integer.toHexString(err)}): using the plain ones")
                glDeleteTextures(1, ids, 1); glGenTextures(1, ids, 1); glBindTexture(GL_TEXTURE_2D_ARRAY, ids[1])
            }
            glTexStorage3D(GL_TEXTURE_2D_ARRAY, 10 - drop, GL_RGBA8, size, size, count)
            val buf = ByteBuffer.allocateDirect(size * size * 4).order(ByteOrder.nativeOrder())
            for (i in 0 until count) {
                val opts = android.graphics.BitmapFactory.Options().apply { inPremultiplied = false; inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888 }
                // half size straight from the decoder (inSampleSize): no Canvas involved, which refuses the
                // non-premultiplied bitmaps the textures need (that was the crash at "Carico pietra, intonaco e legno")
                opts.inSampleSize = 1 shl drop
                val bmp = ctx.assets.open("tex/${prefix.first}${"%02d".format(i)}.${prefix.second}").use { android.graphics.BitmapFactory.decodeStream(it, null, opts)!! }
                if (bmp.width != size || bmp.height != size) { bmp.recycle(); throw IllegalStateException("texture $i: ${bmp.width} px, wanted $size") }
                buf.position(0); bmp.copyPixelsToBuffer(buf); buf.position(0)
                glTexSubImage3D(GL_TEXTURE_2D_ARRAY, 0, 0, 0, i, size, size, 1, GL_RGBA, GL_UNSIGNED_BYTE, buf)
                bmp.recycle()
            }
            glGenerateMipmap(GL_TEXTURE_2D_ARRAY)
            glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
            glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_WRAP_S, GL_REPEAT); glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_WRAP_T, GL_REPEAT)
            Aniso.apply(GL_TEXTURE_2D_ARRAY, 8f)
        }
        return ids
    }

    /** the normal/roughness layers pre-compressed (n_XX.etc): 8x less GPU memory than RGBA8 */
    private fun loadEtcArray(ctx: android.content.Context, count: Int, drop: Int): Boolean {
        val first = Etc.read(ctx, "tex/n_00.etc") ?: return false
        if (first.levels.size <= drop) return false
        // dropping the top mip levels = the same texture at half (quarter...) resolution, no re-encoding
        glTexStorage3D(GL_TEXTURE_2D_ARRAY, first.levels.size - drop, Etc.RGB8, first.w shr drop, first.h shr drop, count)
        for (i in 0 until count) {
            val e = if (i == 0) first else (Etc.read(ctx, "tex/n_${"%02d".format(i)}.etc") ?: return false)
            var w = e.w; var h = e.h
            for ((lv, b) in e.levels.withIndex()) {
                if (lv >= drop) glCompressedTexSubImage3D(GL_TEXTURE_2D_ARRAY, lv - drop, 0, 0, i, w, h, 1, Etc.RGB8, b.capacity(), b)
                w = maxOf(1, w / 2); h = maxOf(1, h / 2)
            }
        }
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_WRAP_S, GL_REPEAT); glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_WRAP_T, GL_REPEAT)
        Aniso.apply(GL_TEXTURE_2D_ARRAY, 8f)
        return true
    }
}

/** Off-screen colour target with depth; tries half-float HDR first. */
/** [packed]: colour only (RGB, never negative, alpha never read) - may use the 32-bit packed float format */
class Target(val w: Int, val h: Int, hdr: Boolean, depth: Boolean, packed: Boolean = false) {
    val fbo: Int; val tex: Int; private var rb = 0
    var isHdr = false
    init {
        val t = IntArray(1); glGenTextures(1, t, 0); tex = t[0]
        val f = IntArray(1); glGenFramebuffers(1, f, 0); fbo = f[0]
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        if (depth) {
            val r = IntArray(1); glGenRenderbuffers(1, r, 0); rb = r[0]
            glBindRenderbuffer(GL_RENDERBUFFER, rb); glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, w, h)
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, rb)
        }
        fun alloc(internal: Int, type: Int, format: Int = GL_RGBA) {
            glBindTexture(GL_TEXTURE_2D, tex)
            glTexImage2D(GL_TEXTURE_2D, 0, internal, w, h, 0, format, type, null)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0)
        }
        // HDR: packed 32-bit float colour (R11G11B10) where the GPU can render to it - half the memory traffic of
        // RGBA16F on every pass that writes or reads the scene (nothing reads the scene's alpha); else RGBA16F
        if (hdr && packed && packedHdrOk) { while (glGetError() != GL_NO_ERROR) { }; alloc(GL_R11F_G11F_B10F, GL_HALF_FLOAT, GL_RGB); isHdr = glGetError() == GL_NO_ERROR && glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE; if (!isHdr) packedHdrOk = false }
        if (hdr && !isHdr) { alloc(GL_RGBA16F, GL_HALF_FLOAT); isHdr = glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE }
        if (!isHdr) alloc(GL_RGBA8, GL_UNSIGNED_BYTE)
        // never leave fresh video memory uninitialised (it can hold NaNs that leak into later passes)
        glViewport(0, 0, w, h); glClearColor(0f, 0f, 0f, 1f); glClear(GL_COLOR_BUFFER_BIT or (if (depth) GL_DEPTH_BUFFER_BIT else 0))
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }
    fun bind() { glBindFramebuffer(GL_FRAMEBUFFER, fbo); glViewport(0, 0, w, h) }
    /** the depth of this pass is not needed any more: tile-based GPUs (Mali, PowerVR, Adreno) then never write it
     *  back to memory - a whole screen of bandwidth saved per pass */
    fun dropDepth() { if (rb != 0) { glBindFramebuffer(GL_FRAMEBUFFER, fbo); glInvalidateFramebuffer(GL_FRAMEBUFFER, 1, DEPTH, 0) } }
    companion object {
        private val DEPTH = intArrayOf(GL_DEPTH_ATTACHMENT)
        /** cleared the first time the packed format fails on this GPU (then RGBA16F, as before) */
        @Volatile var packedHdrOk = true
    }
    fun release() {
        glDeleteFramebuffers(1, intArrayOf(fbo), 0); glDeleteTextures(1, intArrayOf(tex), 0)
        if (rb != 0) glDeleteRenderbuffers(1, intArrayOf(rb), 0)
    }
}

/** Vertex buffer rewritten every frame (wake ribbons, spray points). */
class DynMesh(val stride: Int, layout: IntArray, capacityFloats: Int) {
    val vao: Int; val vbo: Int
    private val buf = ByteBuffer.allocateDirect(capacityFloats * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    var count = 0
    init {
        val a = IntArray(1); glGenVertexArrays(1, a, 0); vao = a[0]; glGenBuffers(1, a, 0); vbo = a[0]
        glBindVertexArray(vao); glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, capacityFloats * 4, null, GL_DYNAMIC_DRAW)
        var off = 0
        for ((loc, n) in layout.withIndex()) { glEnableVertexAttribArray(loc); glVertexAttribPointer(loc, n, GL_FLOAT, false, stride * 4, off * 4); off += n }
        glBindVertexArray(0)
    }
    fun upload(data: FloatArray, floats: Int) {
        val n = minOf(floats, buf.capacity())
        buf.position(0); buf.put(data, 0, n); buf.position(0)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        // orphan first: rewriting a buffer the GPU may still be reading from last frame stalls on mobile drivers
        glBufferData(GL_ARRAY_BUFFER, buf.capacity() * 4, null, GL_STREAM_DRAW)
        glBufferSubData(GL_ARRAY_BUFFER, 0, n * 4, buf)
        count = n / stride
    }
    fun draw(mode: Int) { if (count == 0) return; glBindVertexArray(vao); glDrawArrays(mode, 0, count); com.blazebaal.venice.Bench.draws++; com.blazebaal.venice.Bench.verts += count; com.blazebaal.venice.Bench.catVerts[com.blazebaal.venice.Bench.cat] += count.toLong() }
}

/** Instanced quads: a static 6-vertex corner buffer (location 3) + per-instance data rewritten every frame. */
class InstMesh(val stride: Int, layout: IntArray, val maxInstances: Int) {
    val vao: Int; private val vbo: Int; private val cornerVbo: Int
    private val buf = ByteBuffer.allocateDirect(maxInstances * stride * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    var count = 0
    init {
        val a = IntArray(1); glGenVertexArrays(1, a, 0); vao = a[0]
        glGenBuffers(1, a, 0); vbo = a[0]; glGenBuffers(1, a, 0); cornerVbo = a[0]
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, cornerVbo)
        glBufferData(GL_ARRAY_BUFFER, 12 * 4, floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f)), GL_STATIC_DRAW)
        glEnableVertexAttribArray(3); glVertexAttribPointer(3, 2, GL_FLOAT, false, 8, 0)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, maxInstances * stride * 4, null, GL_STREAM_DRAW)
        var off = 0
        for ((loc, n) in layout.withIndex()) {
            glEnableVertexAttribArray(loc); glVertexAttribPointer(loc, n, GL_FLOAT, false, stride * 4, off * 4)
            glVertexAttribDivisor(loc, 1); off += n
        }
        glBindVertexArray(0)
    }
    fun upload(data: FloatArray, instances: Int) {
        count = minOf(instances, maxInstances)
        if (count == 0) return
        buf.position(0); buf.put(data, 0, count * stride); buf.position(0)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, maxInstances * stride * 4, null, GL_STREAM_DRAW)   // orphan: no sync stall
        glBufferSubData(GL_ARRAY_BUFFER, 0, count * stride * 4, buf)
    }
    fun draw() { if (count == 0) return; glBindVertexArray(vao); glDrawArraysInstanced(GL_TRIANGLES, 0, 6, count); com.blazebaal.venice.Bench.draws++; com.blazebaal.venice.Bench.verts += 6L*count }
}

/** Depth-only shadow map (hardware PCF compare). */
class ShadowMap(val size: Int) {
    var tex = 0; var fbo = 0
    init {
        val t = IntArray(1); glGenTextures(1, t, 0); tex = t[0]
        glBindTexture(GL_TEXTURE_2D, tex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT24, size, size, 0, GL_DEPTH_COMPONENT, GL_UNSIGNED_INT, null)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_COMPARE_MODE, GL_COMPARE_REF_TO_TEXTURE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_COMPARE_FUNC, GL_LEQUAL)
        val f = IntArray(1); glGenFramebuffers(1, f, 0); fbo = f[0]
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, tex, 0)
        glDrawBuffers(1, intArrayOf(GL_NONE), 0); glReadBuffer(GL_NONE)
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) { Log.e("Venice", "shadow FBO incomplete"); tex = 0 }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }
    fun release() {
        glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        glDeleteTextures(1, intArrayOf(tex), 0)
    }
    fun bind() { glBindFramebuffer(GL_FRAMEBUFFER, fbo); glViewport(0, 0, size, size) }
}

/** A scene's models on their way to the GPU: welded where they are decoded (make this on that thread), then uploaded a
 *  few milliseconds a frame instead of all in the frame you reach the door. */
class MeshFeed(arrays: List<FloatArray?>) {
    private val todo = arrays.filter { it != null && it.isNotEmpty() }.map { it!! }
    private val done = java.util.IdentityHashMap<FloatArray, Mesh>()
    private var next = 0
    init { for (a in todo) com.blazebaal.venice.core.MeshIndex.prepare(a) }
    /** GL thread, once a frame: true when everything is up */
    fun step(budgetNs: Long = 3_000_000L): Boolean {
        val t0 = System.nanoTime()
        while (next < todo.size) {
            val a = todo[next++]
            if (done[a] == null) done[a] = Mesh(a)
            if (System.nanoTime() - t0 > budgetNs) break
        }
        return next >= todo.size
    }
    fun take(a: FloatArray?): Mesh? = if (a == null || a.isEmpty()) null else done.remove(a) ?: Mesh(a)
    fun drop() { for (m in done.values) m.release(); forget() }
    /** the GL context went: start over, nothing to delete */
    fun forget() { done.clear(); next = 0 }
}

/** What the textures of this GL context take, asked of the driver itself (the performance test and the self-test; it walks
 *  every name, so never while playing). MB by format and the biggest ones. */
object TexAudit {
    private fun bits(f: Int) = when (f) {
        0x9274, 0x9276, 0x8D64 -> 4; 0x9278 -> 8                                  // ETC2 RGB, RGB+A1, ETC1, RGBA
        GL_R8, GL_LUMINANCE -> 8; GL_RG8, GL_RGB565, GL_R16F, GL_RGBA4, GL_LUMINANCE_ALPHA, GL_DEPTH_COMPONENT16 -> 16; GL_RGBA16F -> 64; GL_RGBA32F -> 128
        in 0x93B0..0x93DD -> 4; else -> 32 }
    fun json(): org.json.JSONObject {
        val j = org.json.JSONObject(); val was = IntArray(2); glGetIntegerv(GL_TEXTURE_BINDING_2D, was, 0); glGetIntegerv(GL_TEXTURE_BINDING_2D_ARRAY, was, 1)
        val by = HashMap<String, Double>(); val all = ArrayList<Pair<Double, String>>(); var sum = 0.0; val v = IntArray(4); while (glGetError() != GL_NO_ERROR) { }
        for (id in 1..6000) {
            if (!glIsTexture(id)) continue
            var tg = GL_TEXTURE_2D; glBindTexture(tg, id); if (glGetError() != GL_NO_ERROR) { tg = GL_TEXTURE_2D_ARRAY; glBindTexture(tg, id); if (glGetError() != GL_NO_ERROR) continue }
            var px = 0.0; var lv = 0; var w0 = 0; var h0 = 0; var f = 0; var d = 1
            while (lv < 14) { android.opengl.GLES31.glGetTexLevelParameteriv(tg, lv, android.opengl.GLES31.GL_TEXTURE_WIDTH, v, 0); android.opengl.GLES31.glGetTexLevelParameteriv(tg, lv, android.opengl.GLES31.GL_TEXTURE_HEIGHT, v, 1)
                if (glGetError() != GL_NO_ERROR || v[0] <= 0 || v[1] <= 0) break
                if (lv == 0) { w0 = v[0]; h0 = v[1]; android.opengl.GLES31.glGetTexLevelParameteriv(tg, 0, android.opengl.GLES31.GL_TEXTURE_INTERNAL_FORMAT, v, 2); f = v[2]; android.opengl.GLES31.glGetTexLevelParameteriv(tg, 0, android.opengl.GLES31.GL_TEXTURE_DEPTH, v, 3); d = maxOf(1, v[3]) }
                px += v[0].toDouble() * v[1] * d; lv++ }
            if (px <= 0) continue
            val mb = px * bits(f) / 8e6; val fn = Integer.toHexString(f); sum += mb; by[fn] = (by[fn] ?: 0.0) + mb; all.add(mb to "%dx%d%s %s %.1f".format(java.util.Locale.US, w0, h0, if (d > 1) "x$d" else "", fn, mb))
        }
        glBindTexture(GL_TEXTURE_2D, was[0]); glBindTexture(GL_TEXTURE_2D_ARRAY, was[1]); while (glGetError() != GL_NO_ERROR) { }
        j.put("mb", Math.round(sum)).put("count", all.size).put("byFormat", org.json.JSONObject(by.mapValues { Math.round(it.value) } as Map<*, *>)).put("top", org.json.JSONArray(all.sortedByDescending { it.first }.take(40).map { it.second }))
        return j
    }
}

/** A model's sheet, read on a worker and put on the GPU in one call: the ETC2 copy next to it when there is one (an eighth
 *  of the memory, nothing to decode), else the picture itself. */
class Sheet private constructor(private val etc: Etc.Data?, private val bmp: android.graphics.Bitmap?) {
    /** on the GL thread, once; bound to the active unit */
    fun upload(): Int = if (etc != null) Etc.upload(etc) else PropSet.texture(bmp!!).also { bmp.recycle() }
    companion object { fun read(ctx: android.content.Context, asset: String): Sheet? {
        Etc.read(ctx, asset.substringBeforeLast('.') + ".etc")?.let { return Sheet(it, null) }
        return ctx.assets.open(asset).use { android.graphics.BitmapFactory.decodeStream(it) }?.let { Sheet(null, it) } } }
}
