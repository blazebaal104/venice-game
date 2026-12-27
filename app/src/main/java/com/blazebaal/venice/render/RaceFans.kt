// The public of the great races: people on the banks and the bridges along the course (assets/race/public.bin, on ground one can reach on foot: tools/race/public.py), who stand
// about until the boats come and then jump, wave and clap (assets/race/fans.bin: Mixamo, tools/race/fans.py). Bodies and shaders are the town's (assets/town/people.bin, TownShaders).
// Read when such a race is looked at or run, given back when it is over; a few draws for all of them, only those near.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.core.hypot
import com.blazebaal.venice.ui.Settings
import java.nio.*
import kotlin.math.*

class RaceFans(private val ctx: Context, private val small: Boolean) {
    private class Raw(val v: ByteBuffer, val i: ByteBuffer, val n: Int); private class M(val vao: Int, val vbo: Int, val ibo: Int, val n: Int, val bytes: Int)
    private class Files(val clips: Map<String, FloatArray>, val frames: Int, val rows: Int, val bones: ByteBuffer, val skel: IntArray, val near: List<Raw>, val far: List<Raw>, val sheets: List<ByteBuffer>, val people: Map<String, FloatArray>)
    private class One(val x: Float, val y: Float, val z: Float, val yaw: Float, val seed: Int) { var a = 0; var b = 0; var ta = 0f; var tb = 0f; var w = 0f; var next = 0f; var d = 0f; var hot = false; var heat = 0f }
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "race public").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 2 } }
    @Volatile private var files: Files? = null; @Volatile private var asked = false; private var gen = 0; private var id = ""; private var all: List<One> = emptyList(); private var idle = 0f; private var bad = false
    private var near: Array<M>? = null; private var far: Array<M>? = null; private var bones = 0; private var sheet = 0; private var inst = 0; private var step = 0; private val made = ArrayList<M>(); private var clip = emptyArray<FloatArray>(); private var calm = IntArray(0); private var wild = IntArray(0); private var skel = IntArray(0); private var frames = 0; private val ib = ByteBuffer.allocateDirect(36 * MOST).order(ByteOrder.nativeOrder()); private var ni = 0
    val ready get() = near != null; var shown = 0; private set

    private fun buf(a: ByteArray, o: Int, n: Int): ByteBuffer = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder()).put(a, o, n).also { it.position(0) }
    private fun inflate(n: String) = java.util.zip.InflaterInputStream(ctx.assets.open(n)).use { it.readBytes() }
    private fun name(b: ByteBuffer, n: Int): String { val q = ByteArray(n); b.get(q); return String(q).trimEnd('\u0000') }
    private fun read(): Files {
        val d = inflate("town/people.bin"); val b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN); b.position(4); val nj = b.int; val nf = b.int; val nc = b.int; for (k in 0 until nc) { b.position(b.position() + 36); val r = b.int; b.position(b.position() + 8 * r) }; b.position(b.position() + 2 * nf * nj * 16)
        val skel = IntArray(b.int) { name(b, 8); val s = b.int; b.float; s }; fun raw(keep: Boolean): Raw? { val nv = b.int; val ni = b.int; val p = b.position(); val q = p + nv * 20; b.position(q + ni * 2 + ni % 2 * 2); return if (keep) Raw(buf(d, p, nv * 20), buf(d, q, ni * 2), ni) else null }
        // (the fine body in summer clothes and in a jacket; the middle ones of the town are too thin to be used here)
        val near = ArrayList<Raw>(); for (k in 0 until skel.size * 6) raw(k % 6 == 0 || k % 6 == 2)?.let { near.add(it) }; val far = ArrayList<Raw>(); for (k in 0 until 6) far.add(raw(true)!!)
        val f = ByteBuffer.wrap(inflate("race/fans.bin")).order(ByteOrder.LITTLE_ENDIAN); f.position(4); require(f.int == 22); val fr = f.int; val clips = LinkedHashMap<String, FloatArray>(); repeat(f.int) { val n = name(f, 12); val at = f.int; val len = f.int; f.int; clips[n] = floatArrayOf(at.toFloat(), len.toFloat(), f.float) }
        val rows = 2 * fr; val cols = (rows + 2047) / 2048; val tex = ByteBuffer.allocateDirect(cols * 44 * 2048 * 8).order(ByteOrder.nativeOrder()); val line = ByteArray(44 * 8); for (r in 0 until rows) { f.get(line); tex.position(((r % 2048) * cols * 44 + (r / 2048) * 44) * 8); tex.put(line) }; tex.position(0)
        val e = ctx.assets.open("town/people.etc").use { it.readBytes() }; val sheets = ArrayList<ByteBuffer>(); var at = 16; for (k in 0..5) { val w = (512 shr k) / 4; if (k >= 1) { val o = ByteArray(w * w * 80); for (q in 0 until 10) for (y in 0 until w) System.arraycopy(e, at + (q * w + y) * w * 8, o, ((q / 2 * w + y) * 2 * w + (q % 2) * w) * 8, w * 8); sheets.add(buf(o, 0, o.size)) }; at += w * w * 80 }
        val p = ByteBuffer.wrap(ctx.assets.open("race/public.bin").use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN); p.position(4); val people = HashMap<String, FloatArray>(); repeat(p.int) { val n = name(p, 16); people[n] = FloatArray(p.int * 4) { p.float } }
        return Files(clips, fr, rows, tex, skel, near, far, sheets, people)
    }
    private fun mesh(r: Raw): M { val g = IntArray(3); glGenVertexArrays(1, g, 0); glGenBuffers(2, g, 1); glBindVertexArray(g[0]); glBindBuffer(GL_ARRAY_BUFFER, g[1]); glBufferData(GL_ARRAY_BUFFER, r.v.capacity(), r.v, GL_STATIC_DRAW); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, g[2]); glBufferData(GL_ELEMENT_ARRAY_BUFFER, r.i.capacity(), r.i, GL_STATIC_DRAW)
        fun a(k: Int, n: Int, t: Int, norm: Boolean, o: Int) { glEnableVertexAttribArray(k); glVertexAttribPointer(k, n, t, norm, 20, o) }; a(0, 4, GL_SHORT, false, 0); a(1, 3, GL_BYTE, true, 8); a(2, 1, GL_UNSIGNED_BYTE, true, 11); a(3, 2, GL_UNSIGNED_SHORT, true, 12); a(4, 4, GL_UNSIGNED_BYTE, false, 16)
        for (k in 5..9) { glEnableVertexAttribArray(k); glVertexAttribDivisor(k, 1) }; glBindVertexArray(0); val n = r.v.capacity() + r.i.capacity(); com.blazebaal.venice.MemTrack.vboAdd(n.toLong()); return M(g[0], g[1], g[2], r.n, n).also { made.add(it) } }
    /** a little a frame */
    private fun build(f: Files) { when (val s = step++) {
        0 -> { val t = IntArray(1); glGenTextures(1, t, 0); bones = t[0]; glActiveTexture(GL_TEXTURE12); glBindTexture(GL_TEXTURE_2D, bones); glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, (f.rows + 2047) / 2048 * 44, 2048, 0, GL_RGBA, GL_HALF_FLOAT, f.bones); for (p in intArrayOf(GL_TEXTURE_MIN_FILTER, GL_TEXTURE_MAG_FILTER)) glTexParameteri(GL_TEXTURE_2D, p, GL_NEAREST); for (p in intArrayOf(GL_TEXTURE_WRAP_S, GL_TEXTURE_WRAP_T)) glTexParameteri(GL_TEXTURE_2D, p, GL_CLAMP_TO_EDGE); glActiveTexture(GL_TEXTURE0) }
        1 -> { val t = IntArray(1); glGenTextures(1, t, 0); sheet = t[0]; glActiveTexture(GL_TEXTURE12); glBindTexture(GL_TEXTURE_2D, sheet); for (l in f.sheets.indices) glCompressedTexImage2D(GL_TEXTURE_2D, l, Etc.RGB8, 512 shr l, 1280 shr l, 0, f.sheets[l].capacity(), f.sheets[l]); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, f.sheets.size - 1); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR); for (p in intArrayOf(GL_TEXTURE_WRAP_S, GL_TEXTURE_WRAP_T)) glTexParameteri(GL_TEXTURE_2D, p, GL_CLAMP_TO_EDGE); glActiveTexture(GL_TEXTURE0) }
        in 2 until 2 + f.near.size -> { if (s == 2) tmp = arrayOfNulls(f.near.size); tmp!![s - 2] = mesh(f.near[s - 2]) }
        else -> { val g = IntArray(1); glGenBuffers(1, g, 0); inst = g[0]; far = Array(6) { mesh(f.far[it]) }; clip = f.clips.values.toTypedArray(); val k = f.clips.keys.toList(); calm = CALM.map { k.indexOf(it) }.filter { it >= 0 }.toIntArray(); wild = WILD.map { k.indexOf(it) }.filter { it >= 0 }.toIntArray(); skel = f.skel; frames = f.frames; people = f.people; near = Array(f.near.size) { tmp!![it]!! }; tmp = null; files = null } } }
    private var tmp: Array<M?>? = null; private var people: Map<String, FloatArray> = emptyMap()
    private fun h(s: Int, k: Int): Float { var v = s * 374761393 + k * 668265263; v = (v xor (v ushr 13)) * 1274126177; return ((v xor (v ushr 16)) ushr 4 and 0xffff) / 65536f }

    /** [route] "" none: what was read is let go after a while. [boats]: where the racers are, x y; [party]: everybody is up (the start, the finish) */
    fun update(dt: Float, route: String, x: Float, y: Float, boats: List<FloatArray>, party: Boolean) {
        if (bad) return; if (route.isEmpty()) { idle += dt; if (idle > 20f && made.isNotEmpty()) release(); all = emptyList(); id = ""; return }; idle = 0f
        if (near == null) { val f = files; if (f != null) try { build(f) } catch (e: Throwable) { android.util.Log.e("Venice", "race public", e); bad = true } else if (!asked) { asked = true; val g = gen; worker.execute { try { val q = read(); if (g == gen) files = q } catch (e: Throwable) { android.util.Log.e("Venice", "race public files", e); com.blazebaal.venice.SelfTest.fault("race public: $e") } } }; if (near == null) return }
        if (id != route) { id = route; val p = people[route] ?: FloatArray(0); all = List(p.size / 4) { k -> One(p[k * 4], p[k * 4 + 1], p[k * 4 + 2], p[k * 4 + 3], k * 7 + 3).also { o -> o.a = calm[(h(o.seed, 1) * calm.size).toInt()]; o.ta = h(o.seed, 2) * clip[o.a][2]; o.next = h(o.seed, 3) * 4f } } }
        val reach = if (small) 130f else if (Settings.simple) 160f else 230f
        for (o in all) { o.d = hypot(o.x - x, o.y - y); if (o.d > reach) continue; o.ta += dt; o.tb += dt; o.w = max(0f, o.w - dt / 0.45f); o.next -= dt
            // the boats are coming: one after the other they are up, and stay up a while after they have gone by
            var n = 1e9f; for (b in boats) n = min(n, hypot(b[0] - o.x, b[1] - o.y)); val up = party || n < 70f + 60f * h(o.seed, 4); o.heat = if (up) min(1f, o.heat + dt * (0.6f + h(o.seed, 5))) else max(0f, o.heat - dt * 0.16f); val hot = o.heat > 0.5f
            if (hot != o.hot || o.next <= 0f) { val l = if (hot) wild else calm; val c = l[(h(o.seed, (o.ta * 10f).toInt() + 11) * l.size).toInt().coerceAtMost(l.size - 1)]; o.hot = hot; o.next = (if (hot) 3f else 5f) + h(o.seed, (o.tb * 7f).toInt() + 5) * 6f; if (c != o.a) { o.b = o.a; o.tb = o.ta; o.a = c; o.ta = h(o.seed, 9) * clip[c][2]; o.w = 1f } } }
    }
    private var fa = 0f
    private fun row(c: Int, t: Float, s: Int): Int { val q = clip[c]; val n = q[1].toInt(); val u = (t % q[2]) / q[2] * (n - 1); val i = min(n - 2, u.toInt()); fa = u - i; return s * frames + q[0].toInt() + i }
    private fun rgb(c: Int) { ib.put((c shr 16).toByte()); ib.put((c shr 8).toByte()); ib.put(c.toByte()) }
    private val groups = Array(26) { ArrayList<One>() }; private val runs = ArrayList<IntArray>()
    fun draw(p: Array<Program>, set: (Program) -> Unit, seen: (Float, Float, Float) -> Boolean, night: Float) {
        shown = 0; if (near == null || all.isEmpty()) return; val reach = if (small) 130f else if (Settings.simple) 160f else 230f; val fine = if (small) 12f else if (Settings.simple) 15f else 36f; var room = if (small) 6 else if (Settings.simple) 9 else 24
        for (g in groups) g.clear(); val l = all.filter { it.d < reach && seen(it.x, it.y, 1.4f) }.sortedBy { it.d }.take(if (small) 90 else if (Settings.simple) 130 else MOST); if (l.isEmpty()) return
        for (o in l) { val body = (h(o.seed, 21) * skel.size).toInt(); val fit = if (h(o.seed, 22) < 0.45f) 0 else 1; if (o.d < fine && room > 0) { room--; groups[body * 2 + fit].add(o) } else groups[20 + skel[body] * 3 + fit].add(o) }
        ib.clear(); ni = 0; runs.clear()
        for ((k, g) in groups.withIndex()) { if (g.isEmpty()) continue; runs.add(intArrayOf(k, ni, g.size)); for (o in g) { val body = (h(o.seed, 21) * skel.size).toInt(); ib.putFloat(o.x); ib.putFloat(o.y); ib.putFloat(o.z); ib.putFloat(o.yaw); val a = row(o.a, o.ta, skel[body]); val f0 = fa; val b = if (o.w > 0.01f) row(o.b, o.tb, skel[body]) else a; val f1 = fa; ib.putShort(a.toShort()); ib.putShort((a + 1).toShort()); ib.putShort(b.toShort()); ib.putShort((b + 1).toShort())
            val w = o.w * o.w * (3f - 2f * o.w); ib.put((f0 * 255f).toInt().toByte()); ib.put((f1 * 255f).toInt().toByte()); ib.put((w * 255f).toInt().toByte()); ib.put(body.toByte()); rgb(UP[(h(o.seed, 23) * UP.size).toInt()]); ib.put(((0.95f + 0.09f * h(o.seed, 24)) * 127.5f).roundToInt().toByte()); rgb(LOW[(h(o.seed, 25) * LOW.size).toInt()]); ib.put((h(o.seed, 26) * 5f).toInt().toByte()); ni++ } }
        ib.flip(); glBindBuffer(GL_ARRAY_BUFFER, inst); glBufferData(GL_ARRAY_BUFFER, 36 * MOST, null, GL_STREAM_DRAW); glBufferSubData(GL_ARRAY_BUFFER, 0, ni * 36, ib); shown = ni
        glActiveTexture(GL_TEXTURE11); glBindTexture(GL_TEXTURE_2D, bones); glActiveTexture(GL_TEXTURE12); glBindTexture(GL_TEXTURE_2D, sheet); var was = -1
        for (u in runs) { val t = if (u[0] < 20) 0 else 1; val q = p[t]; if (t != was) { was = t; q.use(); set(q); q.i("uBones", 11); q.i("uSheet", 12); q.f("uShop", night * 0.10f); glUniform3fv(q.loc("uHair"), 5, TownShaders.HAIR, 0); glUniform3fv(q.loc("uSkin"), 10, TownShaders.SKIN, 0); glUniform3fv(q.loc("uMane"), 10, TownShaders.MANE, 0) }
            val m = if (t == 0) near!![u[0]] else far!![u[0] - 20]; glBindVertexArray(m.vao); glBindBuffer(GL_ARRAY_BUFFER, inst); val o = u[1] * 36; glVertexAttribPointer(5, 4, GL_FLOAT, false, 36, o); glVertexAttribPointer(6, 4, GL_UNSIGNED_SHORT, false, 36, o + 16); glVertexAttribPointer(7, 4, GL_UNSIGNED_BYTE, true, 36, o + 24); glVertexAttribPointer(8, 4, GL_UNSIGNED_BYTE, true, 36, o + 28); glVertexAttribPointer(9, 4, GL_UNSIGNED_BYTE, true, 36, o + 32); glDrawElementsInstanced(GL_TRIANGLES, m.n, GL_UNSIGNED_SHORT, 0, u[2]) }
        glBindVertexArray(0); glActiveTexture(GL_TEXTURE0)
    }
    /** is somebody near enough to be heard? where they are, how many of them are up */
    fun noise(o: FloatArray): Boolean { var n = 0f; var x = 0f; var y = 0f; for (q in all) if (q.d < 90f && q.hot) { val k = 1f / (1f + q.d * q.d / 400f); n += k; x += q.x * k; y += q.y * k }; if (n < 0.6f) return false; o[0] = x / n; o[1] = y / n; o[2] = min(1f, n / 14f); return true }
    fun release() { gen++; files = null; asked = false; step = 0; tmp = null; for (m in made) { glDeleteVertexArrays(1, intArrayOf(m.vao), 0); glDeleteBuffers(2, intArrayOf(m.vbo, m.ibo), 0); com.blazebaal.venice.MemTrack.vboAdd(-m.bytes.toLong()) }; made.clear(); if (bones != 0) glDeleteTextures(2, intArrayOf(bones, sheet), 0); if (inst != 0) glDeleteBuffers(1, intArrayOf(inst), 0); bones = 0; sheet = 0; inst = 0; near = null; far = null; all = emptyList(); id = "" }
    fun lost() { gen++; files = null; asked = false; step = 0; tmp = null; made.clear(); bones = 0; sheet = 0; inst = 0; near = null; far = null; all = emptyList(); id = "" }
    private companion object { const val MOST = 240; val CALM = listOf("idle", "look", "clap", "point", "react"); val WILD = listOf("cheer", "clap", "victory", "excited", "happy", "waveb", "cheer", "dance", "waveb", "dance2", "point", "victory")
        val UP = intArrayOf(0xC8372D, 0x2F5D8C, 0xE9E5DB, 0xE0A93A, 0x3E7A52, 0x6B4A8A, 0x2B3036, 0xD96A8B, 0x4FA3C7, 0xF1D24B, 0x8C2F39, 0xB9C4CC); val LOW = intArrayOf(0x26344A, 0x3A3D42, 0x5A4B3C, 0x1E2126, 0x8A8374, 0x44546B) }
}
