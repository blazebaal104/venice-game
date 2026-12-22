// Streams the city in chunks (one chunk = one 256 m map tile) around the camera, like Minecraft's render distance:
// tiles inside `radius` are meshed on background threads and uploaded on the GL thread, tiles outside it are
// released from the GPU and from RAM. Built meshes are cached on the phone's storage, so the expensive meshing only
// ever happens once per tile; afterwards a tile is a straight file read (and the whole city can be pre-built
// from the settings page).
package com.blazebaal.venice.render

import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import kotlin.math.*

/** A chunk on the GPU. `full`: the whole detailed city; otherwise only the far-away version (lod: plain prisms). */
class GpuTile(
    val tx: Int, val ty: Int, val ox: Float, val oy: Float,
    val facade: Mesh?, val generic: Mesh?, val detail: Mesh?, val vegetation: Mesh?,
    val maskTex: Int, val classTex: Int, val hasMarsh: Boolean,
    val lod: Mesh?, val full: Boolean,
    /** Mesh triangles sorted into 64 m sub-cells (null: draw the whole mesh). */
    val genCells: SubCells? = null, val detCells: SubCells? = null,
    val facCells: SubCells? = null, val vegCells: SubCells? = null,
    val frontage: Mesh? = null,
    /** false: a full tile without its close-up detail mesh yet (it is loaded only near the camera, see TileStreamer) */
    val detOk: Boolean = true,
    val bounds: CityBounds = CityBounds(0f,0f,-2f,TILE_SIZE.toFloat(),TILE_SIZE.toFloat(),100f),
) {
    var lastVisibleNs = 0L
    val model = Mat4.translation(ox, oy, 0f)
    val groundModel = Mat4.translation(ox, oy, Z.GROUND)
    val marshModel = Mat4.translation(ox, oy, Z.MARSH)
    val cx = ox + TILE_SIZE / 2f; val cy = oy + TILE_SIZE / 2f
    fun releaseDetail() { facade?.release(); generic?.release(); detail?.release(); vegetation?.release(); frontage?.release() }
    fun release() {
        releaseDetail(); lod?.release()
        if (maskTex != 0) Tex.release(maskTex); if (classTex != 0) Tex.release(classTex)
    }
    /** the same chunk without its detail (it moved out of the detail radius): keeps the far version and the ground */
    fun farOnly(): GpuTile { releaseDetail(); return GpuTile(tx, ty, ox, oy, null, null, null, null, maskTex, classTex, hasMarsh, lod, false, bounds = bounds) }
    /** the same tile with its close-up detail mesh added (the other meshes are shared, not copied) */
    fun withDetail(det: Mesh?, cells: SubCells?, extra: CityBounds) = GpuTile(tx, ty, ox, oy, facade, generic, det, vegetation, maskTex, classTex, hasMarsh, lod, full,
        genCells, cells, facCells, vegCells, frontage, true, bounds.copy().also { it.include(extra.v) })
    /** the same tile without its close-up detail mesh (released): it left the detail distance */
    fun withoutDetail(): GpuTile { detail?.release(); return GpuTile(tx, ty, ox, oy, facade, generic, null, vegetation, maskTex, classTex, hasMarsh, lod, full,
        genCells, null, facCells, vegCells, frontage, false, bounds) }
}

private class Built(val t: TileData, val hasMarsh: Boolean, val fac: FloatBuffer?, val gen: FloatBuffer?, val det: FloatBuffer?, val veg: FloatBuffer?,
                    val lod: FloatBuffer?, val full: Boolean, val genCells: SubCells? = null, val detCells: SubCells? = null,
                    val facCells: SubCells? = null, val vegCells: SubCells? = null, val front: CityMesher.Waterfront? = null,
                    /** the detail mesh was read (false: left out, the tile is beyond the detail distance) */
                    val detOk: Boolean = true,
                    /** only the detail mesh, for a tile already on the GPU */
                    val detOnly: Boolean = false) {
    class Stream(src: FloatBuffer?, stride: Int) {
        // equal vertices first merged (core/MeshIndex: a wall's 6 corners are 4), then the normals packed. [count]: the
        // vertices written out, which is what the sub-cells number; without sharing, the plain list as before
        private val welded = if (src != null) MeshIndex.weldNear(src, stride) else null
        private val short = src?.let { b -> val w = welded; if (w == null) b else { b.position(0); b.limit(w.verts * stride); b.slice() } }
        val data = com.blazebaal.venice.core.CityNormals.compact(short, stride)
        val packed = data !== short
        val index: IntArray? = welded?.index
        val verts = welded?.verts ?: ((src?.capacity() ?: 0) / stride)
    }
    val bounds = CityBounds(0f,0f,-2f,TILE_SIZE.toFloat(),TILE_SIZE.toFloat(),2f).apply {
        fun mesh(buf: FloatBuffer?, stride: Int, cells: SubCells?) {
            if (cells != null) {
                for (i in cells.count.indices) if (cells.count[i] > 0) include(cells.box, i*6)
            } else if (buf != null) {
                var i=0
                while (i+2<buf.limit()) { include(buf[i],buf[i+1],buf[i+2]); i+=stride }
            }
        }
        mesh(fac,FSTRIDE,facCells); mesh(gen,STRIDE,genCells); mesh(det,STRIDE,detCells)
        mesh(veg,STRIDE,vegCells); mesh(lod,FSTRIDE,null)
        front?.vertices?.let { a -> var i=0; while(i+2<a.size) { include(a[i],a[i+1],a[i+2]); i+=STRIDE } }
    }
    val streams = arrayOf(Stream(fac,FSTRIDE), Stream(gen,STRIDE), Stream(det,STRIDE),
        Stream(veg,STRIDE), Stream(lod,FSTRIDE), Stream(front?.vertices?.let { FloatBuffer.wrap(it) },STRIDE))
    // Pack warm lamp pools into the existing ground lookup on the worker.
    val packedMask = if (detOnly) null else t.hard?.let { hard ->
        val marsh = requireNotNull(t.marsh)
        val stride = if (front == null) 2 else 4
        ByteArray(MASK_N * MASK_N * stride).also { rg ->
            for (i in 0 until MASK_N * MASK_N) {
                val j = i * stride
                rg[j] = hard[i]
                rg[j+1] = marsh[i]
                if (front != null) rg[j+2] = front.light[i]
            }
        }
    }
}

/** A chunk mesh's triangles grouped by 64 m sub-cell (4 x 4 per chunk): cell i is vertices first[i] until
 *  first[i] + count[i], and box[i * 6 ..] its exact bounds (min x, y, z, max x, y, z, chunk-local) - the bounds
 *  of the triangles themselves, so a triangle hanging over the cell edge is still inside them. Lets the renderer
 *  draw only the parts of a chunk that are within the detail fade distance and inside the view. */
class SubCells(val first: IntArray, val count: IntArray, val box: FloatArray, val walls: FloatArray? = null) {
    companion object {
        const val N = 4
        const val SIZE = TILE_SIZE / N.toFloat()

        /** Reorders `src` (non-indexed triangles, `stride` floats a vertex, chunk-local positions first) by
         *  sub-cell of each triangle's centre; returns the new buffer and its cells. Runs on the builder threads. */
        fun split(src0: FloatBuffer?, stride: Int = STRIDE): Pair<FloatBuffer, SubCells>? {
            if (src0 == null) return null
            val src = if (!src0.isReadOnly) src0 else FloatBuffer.wrap(FloatArray(src0.capacity())).also { src0.position(0); it.put(src0); it.position(0); src0.position(0) }
            val walls = if (stride == FSTRIDE) WallCover.extract(src,stride) else null
            val tf = stride * 3
            val tris = src.capacity() / tf
            if (tris == 0) return null
            val cell = ByteArray(tris)
            val count = IntArray(N * N)
            val box = FloatArray(N * N * 6) { if (it % 6 < 3) Float.MAX_VALUE else -Float.MAX_VALUE }
            for (t in 0 until tris) {
                val b = t * tf
                var cx = 0f; var cy = 0f
                for (v in 0 until 3) { cx += src.get(b + v * stride); cy += src.get(b + v * stride + 1) }
                val i = ((cx / 3f / SIZE).toInt().coerceIn(0, N - 1)) + N * ((cy / 3f / SIZE).toInt().coerceIn(0, N - 1))
                cell[t] = i.toByte(); count[i] += 3
                for (v in 0 until 3) for (c in 0 until 3) {
                    val x = src.get(b + v * stride + c)
                    if (x < box[i * 6 + c]) box[i * 6 + c] = x
                    if (x > box[i * 6 + 3 + c]) box[i * 6 + 3 + c] = x
                }
            }
            val first = IntArray(N * N)
            for (i in 1 until N * N) first[i] = first[i - 1] + count[i - 1]
            val at = first.copyOf()
            // reordered in place (following the permutation's cycles): a second buffer the size of the mesh (up to
            // ~19 MB, a non-movable array on Android) could fail to find room in a fragmented heap
            val dest = IntArray(tris)
            for (t in 0 until tris) { val i = cell[t].toInt(); dest[t] = at[i] / 3; at[i] += 3 }
            val done = java.util.BitSet(tris)
            var a = FloatArray(tf); var b = FloatArray(tf)
            for (st in 0 until tris) {
                if (done.get(st)) continue
                if (dest[st] == st) { done.set(st); continue }
                src.position(st * tf); src.get(a)
                var cur = st
                while (true) {
                    val d = dest[cur]
                    src.position(d * tf); src.get(b)
                    src.position(d * tf); src.put(a); done.set(d)
                    if (d == st) break
                    val t2 = a; a = b; b = t2; cur = d
                }
            }
            src.position(0)
            return Pair(src, SubCells(first, count, box, walls))
        }
    }
}

/** On-disk cache of meshed tiles. Invalidated automatically when the map or the mesher version changes. */
/** Tile meshes, from (in order) the pre-baked assets in the APK (baker/), the phone's own cache, or nothing. */
class TileCache(root: File, key: String, private val assets: android.content.res.AssetManager? = null) {
    private val dir = File(root, "tiles-$key")
    init {
        try {
            dir.mkdirs()
            root.listFiles()?.forEach { if (it.isDirectory && it.name.startsWith("tiles-") && it.name != dir.name) it.deleteRecursively() }
        } catch (_: Exception) { }
    }
    private fun file(tx: Int, ty: Int) = File(dir, "${tx}_$ty.bin")
    fun has(tx: Int, ty: Int) = file(tx, ty).exists()

    /** Returns (hasMarsh, facade, generic, detail, vegetation) or null. Buffers are direct, native order. */
    /** the APK's pre-baked copy of a tile (deflated, little-endian); null if the build didn't bake it */
    private fun readBaked(tx: Int, ty: Int, keep: Int = 15): Array<Any?>? {
        val am = assets ?: return null
        // the column format (GTC3) is read straight from the inflater into the final buffer, a piece at a time: no
        // copy of the whole tile on the heap (the biggest tiles inflate to ~30 MB, and that one array could fail
        // to fit in a busy heap)
        try {
            val r = java.util.zip.InflaterInputStream(am.open("tiles/${tx}_$ty.gtc"), java.util.zip.Inflater(), 1 shl 16).use { readColumns(it, keep) }
            if (r != null) return r
        } catch (e: java.io.IOException) { return null }
        return try {
            val bytes = java.util.zip.InflaterInputStream(am.open("tiles/${tx}_$ty.gtc"), java.util.zip.Inflater(), 1 shl 16).use { it.readBytes() }
            val head = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val size = if (head.getInt(0) == MAGIC3) 24 + (0 until 4).sumOf { head.getInt(8 + it * 4) } * 4 else bytes.size
            val buf = ByteBuffer.allocateDirect(size).order(ByteOrder.LITTLE_ENDIAN)
            if (head.getInt(0) == MAGIC3) {
                // columns back to interleaved floats: positions from cm, normals from int8
                buf.putInt(MAGIC); buf.putInt(head.getInt(4))
                val n = IntArray(4) { head.getInt(8 + it * 4) }
                for (k in 0 until 4) buf.putInt(n[k])
                var src = 24 + 16
                for (k in 0 until 4) {
                    val sf = head.getInt(24 + k * 4); val s = sf and 0xff; val qz = sf and 0x100 != 0
                    val verts = n[k] / s
                    val out = FloatArray(n[k])
                    for (c in 0 until s) {
                        when {
                            c < 3 && qz -> { for (v in 0 until verts) out[v * s + c] = head.getShort(src + v * 2) / 100f; src += verts * 2 }
                            c in 3..5 -> { for (v in 0 until verts) out[v * s + c] = bytes[src + v] / 127f; src += verts }
                            else -> { for (v in 0 until verts) out[v * s + c] = head.getFloat(src + v * 4); src += verts * 4 }
                        }
                    }
                    buf.asFloatBuffer().put(out); buf.position(buf.position() + out.size * 4)
                }
                buf.flip()
            } else if (head.getInt(0) == MAGIC2) {
                // un-shuffle the byte planes back into little-endian floats
                buf.put(bytes, 0, 24)
                var src = 24
                for (i in 0 until 4) {
                    val n = head.getInt(8 + i * 4)
                    val tmp = ByteArray(n * 4)
                    for (k in 0 until n) { tmp[k * 4] = bytes[src + k]; tmp[k * 4 + 1] = bytes[src + n + k]; tmp[k * 4 + 2] = bytes[src + 2 * n + k]; tmp[k * 4 + 3] = bytes[src + 3 * n + k] }
                    buf.put(tmp); src += n * 4
                }
                buf.flip(); buf.putInt(0, MAGIC)
            } else { buf.put(bytes); buf.flip() }
            parse(buf, ByteOrder.LITTLE_ENDIAN)
        } catch (e: java.io.IOException) { null }
    }

    /** GTC3 straight from the stream (see readBaked); null if the tile is in another format (read the old way) */
    private fun readColumns(inp: java.io.InputStream, keep: Int = 15): Array<Any?>? {
        val chunk = ByteArray(1 shl 16)
        fun fill(n: Int): ByteBuffer {
            var o = 0
            while (o < n) { val k = inp.read(chunk, o, n - o); if (k < 0) throw java.io.EOFException(); o += k }
            return ByteBuffer.wrap(chunk, 0, n).order(ByteOrder.LITTLE_ENDIAN)
        }
        val head = fill(40)
        if (head.getInt(0) != MAGIC3) return null
        val n = IntArray(4) { head.getInt(8 + it * 4) }
        val sfs = IntArray(4) { head.getInt(24 + it * 4) }
        // one direct buffer per mesh, not one for the whole tile: on Android a direct buffer is a non-movable array
        // in the Java heap, and one of ~30 MB can fail to find room (OutOfMemoryError) while smaller ones fit
        val out = arrayOfNulls<Any>(5); out[0] = head.getInt(4) == 1
        for (k in 0 until 4) {
            val s = sfs[k] and 0xff; val qz = sfs[k] and 0x100 != 0
            if (n[k] == 0 || s == 0) continue
            val verts = n[k] / s
            if (keep and (1 shl k) == 0) {
                // not wanted (the detail mesh of a far tile): read past its bytes without keeping them
                for (c in 0 until s) {
                    var left = verts * (when { c < 3 && qz -> 2; c in 3..5 -> 1; else -> 4 })
                    while (left > 0) { val m = minOf(chunk.size, left); fill(m); left -= m }
                }
                continue
            }
            val fb = directFloats(n[k])
            for (c in 0 until s) {
                val w = when { c < 3 && qz -> 2; c in 3..5 -> 1; else -> 4 }
                val per = chunk.size / w
                var v = 0
                while (v < verts) {
                    val m = minOf(per, verts - v)
                    val b = fill(m * w)
                    for (i in 0 until m) {
                        val f = when (w) { 2 -> b.getShort(i * 2) / 100f; 1 -> chunk[i] / 127f; else -> b.getFloat(i * 4) }
                        fb.put((v + i) * s + c, f)
                    }
                    v += m
                }
            }
            out[k + 1] = fb
        }
        return out
    }

    /** a tile mesh's floats: a plain array wrapped as a buffer, NOT a direct buffer. On Android a direct buffer is a
     *  non-movable array in a small part of the heap that is never compacted; the city's 8-18 MB meshes stopped fitting
     *  there ("failed due to fragmentation") once it was full of holes. A plain big array goes to the large-object space
     *  (no fragmentation), and the GL calls take it as it is. */
    private fun directFloats(n: Int): java.nio.FloatBuffer = java.nio.FloatBuffer.wrap(FloatArray(n))

    private fun parse(buf: ByteBuffer, order: ByteOrder): Array<Any?>? {
        if (buf.int != MAGIC) return null
        val hasMarsh = buf.int == 1
        val n = IntArray(4) { buf.int }
        var pos = buf.position()
        val out = arrayOfNulls<Any>(5); out[0] = hasMarsh
        for (i in 0 until 4) {
            if (n[i] == 0) { out[i + 1] = null; continue }
            buf.position(pos); buf.limit(pos + n[i] * 4)
            out[i + 1] = buf.slice().order(order).asFloatBuffer()
            buf.limit(buf.capacity()); pos += n[i] * 4
        }
        return out
    }

    /** true when this tile came pre-baked (nothing to build or to write) */
    fun baked(tx: Int, ty: Int): Boolean = assets != null && try { assets.open("tiles/${tx}_$ty.gtc").close(); true } catch (e: java.io.IOException) { false }

    /** [keep]: which meshes to read (bit 0 facade, 1 generic, 2 detail, 3 vegetation); the others come back null
     *  (the APK's tiles skip them without reading them into memory; the phone's own cache reads and drops them) */
    fun read(tx: Int, ty: Int, keep: Int = 15): Array<Any?>? {
        readBaked(tx, ty, keep)?.let { return it }
        return readCached(tx, ty)?.also { a -> for (k in 0 until 4) if (keep and (1 shl k) == 0) a[k + 1] = null }
    }
    private fun readCached(tx: Int, ty: Int): Array<Any?>? {
        val f = file(tx, ty)
        if (!f.exists()) return null
        return try {
            RandomAccessFile(f, "r").use { raf ->
                val ch = raf.channel
                // header, then each mesh straight into its own direct buffer (see readColumns: no single huge one)
                val head = ByteBuffer.allocate(24).order(ByteOrder.nativeOrder())
                while (head.hasRemaining()) if (ch.read(head) < 0) return null
                head.flip()
                if (head.int != MAGIC) return null
                val hasMarsh = head.int == 1
                val n = IntArray(4) { head.int }
                val out = arrayOfNulls<Any>(5); out[0] = hasMarsh
                for (i in 0 until 4) {
                    if (n[i] == 0) continue
                    val fb = directFloats(n[i])
                    val bb = ByteBuffer.allocate(1 shl 16).order(ByteOrder.nativeOrder())
                    var done = 0
                    while (done < n[i]) {
                        bb.clear(); bb.limit(minOf(bb.capacity(), (n[i] - done) * 4))
                        while (bb.hasRemaining()) if (ch.read(bb) < 0) return null
                        bb.flip()
                        val fv = bb.asFloatBuffer(); val m = fv.remaining()
                        for (j in 0 until m) fb.put(done + j, fv.get(j))
                        done += m
                    }
                    out[i + 1] = fb
                }
                out
            }
        } catch (e: Exception) { f.delete(); null }
    }

    fun write(tx: Int, ty: Int, m: TileMeshes) {
        try {
            val arrays = arrayOf(m.facade, m.generic, m.detail, m.vegetation)
            val bytes = 4 * 6 + arrays.sumOf { it.size } * 4
            val buf = ByteBuffer.allocate(bytes).order(ByteOrder.nativeOrder())
            buf.putInt(MAGIC); buf.putInt(if (m.hasMarsh) 1 else 0)
            for (a in arrays) buf.putInt(a.size)
            for (a in arrays) buf.asFloatBuffer().put(a).also { buf.position(buf.position() + a.size * 4) }
            val tmp = File(dir, "${tx}_$ty.${Thread.currentThread().id}.tmp")
            tmp.writeBytes(buf.array())
            tmp.renameTo(file(tx, ty))
        } catch (_: Exception) { }
    }

    fun clear() { try { dir.listFiles()?.forEach { it.delete() } } catch (_: Exception) { } }
    private var counted = 0; private var countedAt = 0L
    fun count(): Int {
        val now = System.currentTimeMillis()
        if (now - countedAt > 1000) { counted = dir.list()?.count { it.endsWith(".bin") } ?: 0; countedAt = now }
        return counted
    }

    companion object { const val MAGIC = 0x47544331; const val MAGIC2 = 0x47544332; const val MAGIC3 = 0x47544333 }  // "GTC1", "GTC2" (shuffled)
}

class TileStreamer(private val world: WorldMap, var radius: Float = 640f, private val cache: TileCache? = null) {
    /** detail radius: inside it the full city, between it and `radius` only the far version of each chunk */
    var nearRadius = 384f
    /** tiles being read / built at once: each holds its meshes (up to ~30 MB) on the Java heap until uploaded, so a
     *  phone with a small heap gets fewer (set by the renderer from the heap size) */
    var maxInFlight = 8
    /** the close-up detail's draw distance (Settings.detailDistance): a full tile keeps its detail mesh (2/3 of the
     *  city's vertices) only within it (+ margins), not out to the whole detail radius */
    var detailDist = 240f
    private fun detailNeed() = detailDist + TILE_SIZE * 0.71f + 80f
    private fun detailKeep() = detailNeed() + 100f
    val tiles = HashMap<Int, GpuTile>()
    /** bumped whenever a tile is added or removed (the cached city shadow map uses it) */
    @Volatile var version = 0
    /** union of the centres of tiles changed since the shadow map last looked: a tile
     *  streaming in 600 m away used to force a full 2048^2 shadow redraw anyway */
    var dirtyMinX = Float.MAX_VALUE; var dirtyMinY = Float.MAX_VALUE
    var dirtyMaxX = -Float.MAX_VALUE; var dirtyMaxY = -Float.MAX_VALUE
    fun noteChanged(cx: Float, cy: Float) {
        if (cx < dirtyMinX) dirtyMinX = cx; if (cx > dirtyMaxX) dirtyMaxX = cx
        if (cy < dirtyMinY) dirtyMinY = cy; if (cy > dirtyMaxY) dirtyMaxY = cy
    }
    fun clearDirty() {
        dirtyMinX = Float.MAX_VALUE; dirtyMinY = Float.MAX_VALUE
        dirtyMaxX = -Float.MAX_VALUE; dirtyMaxY = -Float.MAX_VALUE
    }
    /** how many tiles the current radius wants (for the loading bar) */
    var wanted = 1; private set
    private val pending = HashSet<Int>()
    private val detailWant = ArrayList<Pair<Int, Float>>()
    private val ready = ConcurrentLinkedQueue<Built>()
    private val retry = ConcurrentLinkedQueue<Int>()
    private val pool = Executors.newFixedThreadPool(2) { r -> Thread(r, "tile-builder").apply { priority = Thread.MIN_PRIORITY + 1 } }
    private val meshers = ThreadLocal.withInitial { CityMesher() }
    private val collisionPool=Executors.newSingleThreadExecutor { r -> Thread(r,"collision-prefetch").apply { priority=Thread.NORM_PRIORITY-1; isDaemon=true } }
    private var physicsTx=Int.MIN_VALUE; private var physicsTy=Int.MIN_VALUE
    private val physicsBusy=java.util.concurrent.atomic.AtomicBoolean()
    fun prefetchPhysics(x:Float,y:Float) {
        val tx=floor((x-map.minX)/TILE_SIZE).toInt(); val ty=floor((y-map.minY)/TILE_SIZE).toInt()
        if(tx==physicsTx && ty==physicsTy || !physicsBusy.compareAndSet(false,true)) return
        physicsTx=tx; physicsTy=ty
        collisionPool.execute {
            try { world.prefetchCollision(tx,ty) }
            finally { physicsBusy.set(false) }
        }
    }
    private val map = world.map
    @Volatile private var prebuildThread: Thread? = null

    private fun direct(a: FloatArray) = if (a.isEmpty()) null else java.nio.FloatBuffer.wrap(a)      // see directFloats

    private val failures = java.util.concurrent.ConcurrentHashMap<Int, Int>()

    /** only the close-up detail mesh of a tile that is on the GPU without it */
    private fun buildDetail(tx: Int, ty: Int): Built? {
        val t = world.tile(tx, ty) ?: return null
        val c = cache?.read(tx, ty, 1 shl 2)
        val buf = if (c != null) c[3] as FloatBuffer? else direct(meshers.get()!!.build(t, false).detail)
        val d = SubCells.split(buf)
        return Built(t, false, null, null, d?.first ?: buf, null, null, true, null, d?.second, detOk = true, detOnly = true)
    }

    private fun buildTile(tx: Int, ty: Int, full: Boolean, withDetail: Boolean = true): Built? {
        val t = world.tile(tx, ty) ?: return null
        val k = ty * map.tilesX + tx
        val lod = direct(CityLod.build(t))
        if (!full) {
            var marsh = false
            t.marsh?.let { m -> for (b in m) if ((b.toInt() and 0xff) > 127) { marsh = true; break } }
            return Built(t, marsh, null, null, null, null, lod, false)
        }
        val minimal = (failures[k] ?: 0) >= 2
        val front = if (minimal) null else meshers.get()!!.waterfront(t)
        if (!minimal) cache?.read(tx, ty, if (withDetail) 15 else 15 and (1 shl 2).inv())?.let { c ->
            if (!withDetail) c[3] = null                 // (an older tile format reads every mesh: drop it here)
            val g = SubCells.split(c[2] as FloatBuffer?); val d = SubCells.split(c[3] as FloatBuffer?)
            val f = SubCells.split(c[1] as FloatBuffer?, FSTRIDE); val v = SubCells.split(c[4] as FloatBuffer?)
            return Built(t, c[0] as Boolean, f?.first ?: c[1] as FloatBuffer?, g?.first ?: c[2] as FloatBuffer?, d?.first ?: c[3] as FloatBuffer?, v?.first ?: c[4] as FloatBuffer?, lod, true, g?.second, d?.second, f?.second, v?.second, front,
                detOk = withDetail)
        }
        val m = meshers.get()!!.build(t, minimal)
        if (!minimal) cache?.write(tx, ty, m)
        // vertex data copied into direct buffers here, off the GL thread
        val g = SubCells.split(direct(m.generic)); val d = SubCells.split(direct(m.detail))
        val f = SubCells.split(direct(m.facade), FSTRIDE); val v = SubCells.split(direct(m.vegetation))
        return Built(t, m.hasMarsh, f?.first, g?.first, d?.first, v?.first, lod, true, g?.second, d?.second, f?.second, v?.second, front)
    }

    /** Call on the GL thread each frame. */
    private var scanX = Float.NaN; private var scanY = Float.NaN; private var scanNs = 0L; private var scanR = 0f; private var scanNear = 0f
    fun update(cx: Float, cy: Float, fx: Float, fy: Float, maxUploads: Int = 2) {
        // the scan over every chunk in range (hundreds at a long render distance) only when the camera has moved,
        // a few times a second otherwise; finished chunks are still uploaded every frame
        val now = System.nanoTime()
        val rescan = scanX.isNaN() || hypot(cx - scanX, cy - scanY) > 12f || now - scanNs > 300_000_000L || radius != scanR || nearRadius != scanNear || pending.isEmpty() && ready.isEmpty() && now - scanNs > 120_000_000L
        if (!rescan) { uploads(maxUploads); return }
        scanX = cx; scanY = cy; scanNs = now; scanR = radius; scanNear = nearRadius
        val (ctx, cty) = world.tileCoords(cx, cy)
        val rt = ceil(radius / TILE_SIZE).toInt() + 1
        val near = min(nearRadius, radius)
        // request nearest first (and a bit ahead of the camera); a chunk needs its detail inside the detail radius
        val want = ArrayList<Pair<Int, Float>>()
        detailWant.clear()
        var total = 0
        for (dy in -rt..rt) for (dx in -rt..rt) {
            val tx = ctx + dx; val ty = cty + dy
            if (!map.hasTile(tx, ty)) continue
            val (ox, oy) = map.tileOrigin(tx, ty)
            val mx = ox + TILE_SIZE / 2f - cx; val my = oy + TILE_SIZE / 2f - cy
            val d = hypot(mx, my)
            // a tile is wanted when any part of it is inside the radius (its centre within radius + half diagonal)
            if (d > radius + TILE_SIZE * 0.71f) continue
            total++
            val k = ty * map.tilesX + tx
            val needFull = d < near + TILE_SIZE * 0.71f
            val have = tiles[k]
            // a full tile without its detail that came near enough: the detail mesh alone
            if (have != null && have.full && !have.detOk && d < detailNeed() && !pending.contains(k)) { detailWant.add(Pair(k, d)); continue }
            if (pending.contains(k) || (have != null && (have.full || !needFull))) continue
            val ahead = (mx * fx + my * fy) / max(d, 1f)
            // missing chunks first (far version is quick), then detail upgrades
            want.add(Pair(k, d - ahead * 120f + (if (have != null) 2000f else 0f) + (if (needFull) 0f else 400f)))
        }
        wanted = max(1, total)
        // a second place kept ready (where the boat will reappear after a wreck): its chunks, at full detail, queued
        // right behind the ones round the camera, so nothing pops in when the picture comes back
        hold?.let { h ->
            val hr = holdRadius()
            val (hx, hy) = world.tileCoords(h[0], h[1])
            val ht = ceil(hr / TILE_SIZE).toInt() + 1
            for (dy in -ht..ht) for (dx in -ht..ht) {
                val tx = hx + dx; val ty = hy + dy
                if (!map.hasTile(tx, ty)) continue
                val (ox, oy) = map.tileOrigin(tx, ty)
                val d = hypot(ox + TILE_SIZE / 2f - h[0], oy + TILE_SIZE / 2f - h[1])
                if (d > hr + TILE_SIZE * 0.71f) continue
                val k = ty * map.tilesX + tx
                val have = tiles[k]
                if (pending.contains(k) || (have != null && have.full) || want.any { it.first == k }) continue
                want.add(Pair(k, 150f + d))
                holdFull.add(k)
            }
        }
        want.sortBy { it.second }
        for ((k, _) in want.take((maxInFlight - pending.size).coerceIn(0, 6))) {
            pending.add(k)
            val tx = k % map.tilesX; val ty = k / map.tilesX
            val (ox, oy) = map.tileOrigin(tx, ty)
            val dc = hypot(ox + TILE_SIZE / 2f - cx, oy + TILE_SIZE / 2f - cy)
            val full = dc < near + TILE_SIZE * 0.71f || holdFull.contains(k)
            val withDet = dc < detailNeed() || holdFull.contains(k)
            pool.execute {
                try { val b = buildTile(tx, ty, full, withDet); if (b != null) ready.add(b) else retry.add(k) }
                catch (e: Throwable) {
                    // never leave a hole: retry, and after two failures build it with ground and quays only
                    android.util.Log.e("Venice", "tile $tx,$ty failed", e)
                    failures[k] = (failures[k] ?: 0) + 1
                    retry.add(k)
                }
            }
        }
        // detail meshes for full tiles that came near, nearest first, in the slots left
        detailWant.sortBy { it.second }
        for ((k, _) in detailWant.take((maxInFlight - pending.size).coerceIn(0, 4))) {
            pending.add(k)
            val tx = k % map.tilesX; val ty = k / map.tilesX
            pool.execute {
                try { val b = buildDetail(tx, ty); if (b != null) ready.add(b) else retry.add(k) }
                catch (e: Throwable) { android.util.Log.e("Venice", "detail $tx,$ty failed", e); retry.add(k) }
            }
        }
        // failed builds go back in the queue
        while (true) { val k = retry.poll() ?: break; pending.remove(k) }
        uploads(maxUploads)
        // unload tiles that left the render distance (with a little hysteresis so they don't flicker at the edge);
        // drop the detail of the ones that left the detail radius, keeping their far version
        var releases = 0
        val it = tiles.entries.iterator()
        while (it.hasNext()) {
            val e = it.next(); val t = e.value
            val d = hypot(t.cx - cx, t.cy - cy)
            // Do not retain a whole old district for seconds after a teleport: far-away tiles
            // are retired immediately; during normal cruising throttle the nearby churn.
            if (inHold(t.cx, t.cy) || releases >= 1 && d <= radius + TILE_SIZE * 2f) continue
            if (d > radius + TILE_SIZE * 1.1f && t.bounds.distance2(cx-t.ox,cy-t.oy) > (radius+100f)*(radius+100f)) { t.release(); it.remove(); releases++; version++; noteChanged(t.cx, t.cy); com.blazebaal.venice.Bench.uploads++ }
            else if (t.full && d > near + TILE_SIZE * 1.1f && t.lod != null) { e.setValue(t.farOnly()); releases++; version++; noteChanged(t.cx, t.cy); com.blazebaal.venice.Bench.uploads++ }
            else if (t.full && t.detOk && t.detail != null && d > detailKeep()) { e.setValue(t.withoutDetail()); releases++; version++; noteChanged(t.cx, t.cy) }
        }
        if (hold == null) world.evictFar(cx, cy, rt + 2)
    }

    /** A tile changed (map editor): read it again and mesh it again; the old one stays drawn until the new one is up. */
    fun rebuild(tx: Int, ty: Int) {
        if (!map.hasTile(tx, ty)) return
        world.forget(tx, ty)
        val k = ty * map.tilesX + tx
        val full = tiles[k]?.full ?: return
        pending.add(k)
        pool.execute {
            try { val b = buildTile(tx, ty, full); if (b != null) ready.add(b) else retry.add(k) }
            catch (e: Throwable) { android.util.Log.e("Venice", "rebuild $tx,$ty failed", e); retry.add(k) }
        }
    }

    /** where to keep loaded besides the camera (x, y), or null */
    var hold: FloatArray? = null
        set(v) { field = v; holdFull.clear(); scanNs = 0L }
    private val holdFull = HashSet<Int>()
    private fun holdRadius() = min(nearRadius, 260f)
    private fun inHold(x: Float, y: Float): Boolean { val h = hold ?: return false; return hypot(x - h[0], y - h[1]) < holdRadius() + TILE_SIZE * 1.1f }
    /** every chunk round the held place is in, at full detail */
    fun holdReady(): Boolean {
        val h = hold ?: return true
        val hr = holdRadius()
        val (hx, hy) = world.tileCoords(h[0], h[1])
        val ht = ceil(hr / TILE_SIZE).toInt() + 1
        for (dy in -ht..ht) for (dx in -ht..ht) {
            val tx = hx + dx; val ty = hy + dy
            if (!map.hasTile(tx, ty)) continue
            val (ox, oy) = map.tileOrigin(tx, ty)
            if (hypot(ox + TILE_SIZE / 2f - h[0], oy + TILE_SIZE / 2f - h[1]) > hr + TILE_SIZE * 0.71f) continue
            val k = ty * map.tilesX + tx
            if (failures[k] ?: 0 >= 2) continue
            val t = tiles[k]
            if (pending.contains(k) || t == null || !t.full) return false
        }
        return true
    }

    /** Keep the old tile visible until every part of the replacement is resident.
     *  Yield between GL calls if the current frame has spent its streaming budget. */
    private class Upload(val b: Built) {
        companion object {
            /** floats per upload piece (256 KiB): the frame's adaptive streaming budget is checked between pieces */
            const val PIECE = 1 shl 16
            val FLAYOUT = intArrayOf(3, 3, 2, 4, 4); val SLAYOUT = intArrayOf(3, 3, 2, 4)
        }
        private var part = 0
        private var frontage: Mesh? = null
        private var mask = 0; private var cls = 0
        private var fac: Mesh? = null; private var gen: Mesh? = null
        private var det: Mesh? = null; private var veg: Mesh? = null; private var lod: Mesh? = null

        /** the mesh being uploaded a piece at a time, and how many of its floats are in */
        private var cur: Mesh? = null; private var curDone = 0

        /** one piece of the current mesh part (2..6): true when that mesh is complete */
        private fun piece(originalStride: Int, layout: IntArray): Boolean {
            val stream = b.streams[part-2]
            val buf = stream.data
            val stride = if (stream.packed) originalStride-2 else originalStride
            if (buf == null || buf.capacity() < stride) return true
            val ix = stream.index
            val total = stream.verts * stride
            val m = cur
            if (m == null) {
                cur = Mesh(null, ix?.size ?: stream.verts, stride, layout, packedNormals = stream.packed, indexed = ix != null, verts = stream.verts)
                curDone = 0
                return false // budget is re-checked after allocating driver storage
            }
            if (curDone < total) {
                val k = minOf(PIECE, total - curDone)
                m.fill(buf, curDone, k); curDone += k
                if (curDone < total || ix != null) return false
            } else if (ix != null) {
                val at = curDone - total; val k = minOf(PIECE, ix.size - at)
                m.fillIndex(ix, at, k); curDone += k
                if (curDone < total + ix.size) return false
            }
            when (part) { 2 -> fac = m; 3 -> gen = m; 4 -> det = m; 5 -> veg = m; 6 -> lod = m; 7 -> frontage = m }
            cur = null
            return true
        }

        fun advance(deadline: Long): GpuTile? {
            val t = b.t
            do {
                when (part) {
                    0 -> { b.packedMask?.let {
                        mask = if (b.front == null) Tex.create(MASK_N, MASK_N, GL_RG, it, true, GL_RG8)
                            else Tex.create(MASK_N, MASK_N, GL_RGBA, it, true, GL_RGBA8)
                    }; part++ }
                    1 -> { if (b.packedMask != null) cls = Tex.create(MASK_N, MASK_N, GL_RED, t.cls!!, false, GL_R8); part++ }
                    2 -> if (piece(FSTRIDE, FLAYOUT)) part++
                    3 -> if (piece(STRIDE, SLAYOUT)) part++
                    4 -> if (piece(STRIDE, SLAYOUT)) part++
                    5 -> if (piece(STRIDE, SLAYOUT)) part++
                    6 -> if (piece(FSTRIDE, FLAYOUT)) part++
                    7 -> if (piece(STRIDE, SLAYOUT)) part++
                }
            } while (part < 8 && System.nanoTime() < deadline)
            if (part < 8) return null
            return GpuTile(t.tx, t.ty, t.ox, t.oy, fac, gen, det, veg, mask, cls, b.hasMarsh, lod, b.full,
                b.genCells, b.detCells, b.facCells, b.vegCells, frontage, b.detOk, b.bounds)
        }

        fun discard() {
            cur?.release(); cur = null
            fac?.release(); gen?.release(); det?.release(); veg?.release(); frontage?.release(); lod?.release()
            if (mask != 0) Tex.release(mask)
            if (cls != 0) Tex.release(cls)
        }
    }

    private var uploading: Upload? = null
    var uploadBudgetNs = 1_500_000L
    private fun uploads(maxUploads: Int) {
        var n = 0
        val deadline = System.nanoTime() + uploadBudgetNs
        while (n < maxUploads && System.nanoTime() < deadline) {
            val job = uploading ?: Upload(ready.poll() ?: break).also { uploading = it }
            val b = job.b
            val k = b.t.ty * map.tilesX + b.t.tx
            val x = b.t.ox + TILE_SIZE / 2f
            val y = b.t.oy + TILE_SIZE / 2f
            if (hypot(x - scanX, y - scanY) > radius + TILE_SIZE * 1.1f && b.bounds.distance2(scanX-b.t.ox,scanY-b.t.oy)>(radius+100f)*(radius+100f) && !inHold(x, y)) {
                job.discard(); pending.remove(k); uploading = null
                continue
            }
            com.blazebaal.venice.Bench.uploads++
            val replacement = job.advance(deadline) ?: return
            if (b.detOnly) {
                // the detail mesh joins the tile already there (if it is still there, full and without one)
                val old = tiles[k]
                if (old != null && old.full && !old.detOk) tiles[k] = old.withDetail(replacement.detail, b.detCells, b.bounds)
                else replacement.detail?.release()
                uploading = null; pending.remove(k); version++; noteChanged(x, y); n++
                continue
            }
            tiles.put(k, replacement)?.release()
            uploading = null; pending.remove(k)
            version++; noteChanged(x, y)
            n++
        }
    }

    /** Mesh every tile of the map into the storage cache on a background thread (progress 0..1 via callback). */
    fun prebuildAll(progress: (Float) -> Unit) {
        val c = cache ?: return
        if (prebuildThread != null) return
        prebuildThread = Thread({
            val keys = map.tileKeys().toList()
            val mesher = CityMesher()
            for ((i, k) in keys.withIndex()) {
                if (Thread.currentThread().isInterrupted) break
                val tx = k % map.tilesX; val ty = k / map.tilesX
                if (!c.has(tx, ty)) try { map.load(tx, ty)?.let { c.write(tx, ty, mesher.build(it)) } } catch (_: Throwable) { }
                progress((i + 1f) / keys.size)
            }
            progress(-1f)
            prebuildThread = null
        }, "prebuild").apply { priority = Thread.MIN_PRIORITY; isDaemon = true; start() }
    }

    fun cachedCount() = cache?.count() ?: 0
    fun clearCache() { cache?.clear() }
    fun totalTiles() = map.tileKeys().size
    fun pendingCount() = pending.size
    fun shutdown() { collisionPool.shutdownNow(); pool.shutdownNow(); prebuildThread?.interrupt() }
}
