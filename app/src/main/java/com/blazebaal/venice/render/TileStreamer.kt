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
                    val detOnly: Boolean = false,
                    /** the four meshes as the APK brings them, sorted and welded by the baker (instead of fac, gen, det, veg) */
                    baked: Array<TilePack.Mesh?>? = null) {
    class Stream(src: FloatBuffer?, stride: Int, baked: TilePack.Mesh? = null) {
        // equal vertices first merged (core/MeshIndex: a wall's 6 corners are 4), then the normals packed. [count]: the
        // vertices written out, which is what the sub-cells number; without sharing, the plain list as before
        private val welded = if (src != null) MeshIndex.weldNear(src, stride) else null
        private val short = if (baked != null) FloatBuffer.wrap(baked.corners) else src?.let { b -> val w = welded; if (w == null) b else { b.position(0); b.limit(w.verts * stride); b.slice() } }
        val data = com.blazebaal.venice.core.CityNormals.compact(short, stride)
        val packed = data !== short
        val index: IntArray? = baked?.index ?: welded?.index
        val verts = baked?.let { it.corners.size / stride } ?: welded?.verts ?: ((src?.capacity() ?: 0) / stride)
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
    /** each let go as soon as it is on the GPU */ val streams = arrayOf<Stream?>(Stream(fac,FSTRIDE,baked?.get(0)), Stream(gen,STRIDE,baked?.get(1)), Stream(det,STRIDE,baked?.get(2)),
        Stream(veg,STRIDE,baked?.get(3)), Stream(lod,FSTRIDE), Stream(front?.vertices?.let { FloatBuffer.wrap(it) },STRIDE))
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

    /** the APK's pre-baked copy of a tile, null if the build didn't bake it; [keep]: which meshes (bit 0 facade, 1 generic,
     *  2 detail, 3 vegetation), the others are read past and come back null */
    fun baked(tx: Int, ty: Int, keep: Int): TilePack.Tile? {
        val am = assets ?: return null
        // straight from the inflater, a piece at a time: no copy of the whole tile on the heap
        val z = java.util.zip.Inflater()
        return try { java.util.zip.InflaterInputStream(am.open("tiles/${tx}_$ty.gtc"), z, 1 shl 16).use { TilePack.read(it, keep) } }
            catch (e: java.io.IOException) { null } finally { z.end() }
    }

    /** a tile mesh's floats: a plain array wrapped as a buffer, NOT a direct buffer. On Android a direct buffer is a
     *  non-movable array in a small part of the heap that is never compacted; the city's 8-18 MB meshes stopped fitting
     *  there ("failed due to fragmentation") once it was full of holes. A plain big array goes to the large-object space
     *  (no fragmentation), and the GL calls take it as it is. */
    private fun directFloats(n: Int): java.nio.FloatBuffer = java.nio.FloatBuffer.wrap(FloatArray(n))

    /** true when this tile came pre-baked (nothing to build or to write) */
    fun baked(tx: Int, ty: Int): Boolean = assets != null && try { assets.open("tiles/${tx}_$ty.gtc").close(); true } catch (e: java.io.IOException) { false }

    /** the phone's own copy: (hasMarsh, facade, generic, detail, vegetation) */
    fun read(tx: Int, ty: Int, keep: Int = 15): Array<Any?>? =
        readCached(tx, ty)?.also { a -> for (k in 0 until 4) if (keep and (1 shl k) == 0) a[k + 1] = null }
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

    companion object { const val MAGIC = 0x47544331 }  // "GTC1", the phone's own cache
}

class TileStreamer(private val world: WorldMap, var radius: Float = 640f, val cache: TileCache? = null) {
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
    /** chunks within the draw distance: out on the open lagoon there may be none, and then nothing is missing */
    var inRange = 1; private set
    /** the city round you isn't there yet */
    val lacking get() = inRange > 0 && tiles.size < min(4, inRange)
    private val pending = HashSet<Int>()
    private val detailWant = ArrayList<Pair<Int, Float>>()
    private val ready = ConcurrentLinkedQueue<Built>()
    private val retry = ConcurrentLinkedQueue<Int>()
    private val builders = java.util.Collections.synchronizedList(ArrayList<Thread>())
    private val pool = Executors.newFixedThreadPool(2) { r -> Thread(r, "tile-builder").apply { priority = if (rush) Thread.NORM_PRIORITY else Thread.MIN_PRIORITY + 1; builders.add(this) } } as java.util.concurrent.ThreadPoolExecutor
    /** the loading screen is up and nothing else is drawn: more hands, and none of them in the last row; the held place before what is round the camera */
    @Volatile var rush = false
        set(v) { if (field == v) return; field = v; val n = if (v && maxInFlight >= 6) (Runtime.getRuntime().availableProcessors() - 2).coerceIn(2, 4) else 2
            if (n > pool.maximumPoolSize) { pool.maximumPoolSize = n; pool.corePoolSize = n } else { pool.corePoolSize = n; pool.maximumPoolSize = n }
            synchronized(builders) { builders.removeAll { !it.isAlive && it.state != Thread.State.NEW }; for (t in builders) try { t.priority = if (v) Thread.NORM_PRIORITY else Thread.MIN_PRIORITY + 1 } catch (_: Exception) { } }; scanNs = 0L }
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
        cache?.baked(tx, ty, 1 shl 2)?.let { return Built(t, false, null, null, null, null, null, true, null, it.meshes[2]?.cells, detOk = true, detOnly = true, baked = it.meshes) }
        val c = cache?.read(tx, ty, 1 shl 2)
        val buf = if (c != null) c[3] as FloatBuffer? else direct(meshers.get()!!.let { q -> q.build(t, false).detail.also { q.trim() } })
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
        if (!minimal) cache?.baked(tx, ty, if (withDetail) 15 else 15 and (1 shl 2).inv())?.let { c -> val m = c.meshes
            return Built(t, c.marsh, null, null, null, null, lod, true, m[1]?.cells, m[2]?.cells, m[0]?.cells, m[3]?.cells, front, detOk = withDetail, baked = m) }
        if (!minimal) cache?.read(tx, ty, if (withDetail) 15 else 15 and (1 shl 2).inv())?.let { c ->
            if (!withDetail) c[3] = null                 // (an older tile format reads every mesh: drop it here)
            val g = SubCells.split(c[2] as FloatBuffer?); val d = SubCells.split(c[3] as FloatBuffer?)
            val f = SubCells.split(c[1] as FloatBuffer?, FSTRIDE); val v = SubCells.split(c[4] as FloatBuffer?)
            return Built(t, c[0] as Boolean, f?.first ?: c[1] as FloatBuffer?, g?.first ?: c[2] as FloatBuffer?, d?.first ?: c[3] as FloatBuffer?, v?.first ?: c[4] as FloatBuffer?, lod, true, g?.second, d?.second, f?.second, v?.second, front,
                detOk = withDetail)
        }
        val m = meshers.get()!!.let { q -> q.build(t, minimal).also { q.trim() } }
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
        val rescan = scanX.isNaN() || (rush && now - scanNs > 30_000_000L || hold != null && now - scanNs > 90_000_000L) && pending.size - ready.size < pool.corePoolSize + 1 || hypot(cx - scanX, cy - scanY) > 12f || now - scanNs > 300_000_000L || radius != scanR || nearRadius != scanNear || pending.isEmpty() && ready.isEmpty() && now - scanNs > 120_000_000L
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
        wanted = max(1, total); inRange = total
        // a second place kept ready (where the boat will reappear after a wreck): its chunks, at full detail, queued
        // right behind the ones round the camera, so nothing pops in when the picture comes back
        hold?.let { h ->
            val hr = holdRadius(); val ring = if (rush) max(hr, min(RING, radius)) else hr       // on the way there: the houses farther off as well, in their light version
            val (hx, hy) = world.tileCoords(h[0], h[1])
            val ht = ceil(ring / TILE_SIZE).toInt() + 1
            for (dy in -ht..ht) for (dx in -ht..ht) {
                val tx = hx + dx; val ty = hy + dy
                if (!map.hasTile(tx, ty)) continue
                val (ox, oy) = map.tileOrigin(tx, ty)
                val d = hypot(ox + TILE_SIZE / 2f - h[0], oy + TILE_SIZE / 2f - h[1])
                if (d > ring + TILE_SIZE * 0.71f) continue
                val k = ty * map.tilesX + tx; val whole = d <= hr + TILE_SIZE * 0.71f
                val have = tiles[k]
                if (pending.contains(k) || (have != null && (have.full || !whole)) || want.any { it.first == k }) continue
                want.add(Pair(k, if (rush) d - 3000f else 150f + d))
                if (whole) holdFull.add(k)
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
            if (inRange < 4 && tiles.size <= 6 && d < radius + 2500f) continue      // out on the lagoon the last ones stay: coming back, the city is there
            if (inHold(t.cx, t.cy) || releases >= 1 && d <= radius + TILE_SIZE * 2f) continue
            if (d > radius + TILE_SIZE * 1.1f && t.bounds.distance2(cx-t.ox,cy-t.oy) > (radius+100f)*(radius+100f)) { t.release(); it.remove(); releases++; version++; noteChanged(t.cx, t.cy); com.blazebaal.venice.Bench.uploads++ }
            else if (t.full && d > near + TILE_SIZE * 1.1f && t.lod != null) { e.setValue(t.farOnly()); releases++; version++; noteChanged(t.cx, t.cy); com.blazebaal.venice.Bench.uploads++ }
            else if (t.full && t.detOk && t.detail != null && d > detailKeep()) { e.setValue(t.withoutDetail()); releases++; version++; noteChanged(t.cx, t.cy) }
        }
        if (hold == null) world.evictFar(cx, cy, rt + 2)
    }

    /** places looked at from afar by a picture of their own (the city's cameras): x, y, which way (radians), instead of one camera that moves. Their chunks
     *  only: in front, within [radius], at full detail within [keepRadius] of the lens's own chunk; all of them stay */
    var keeps: List<FloatArray> = emptyList(); var keepRadius = 0f; /** the one whose chunks come first */ var keepFirst = 0
    private var keepNs = 0L; private val keepWant = ArrayList<Triple<Int, Float, Boolean>>()
    private fun eachKept(c: FloatArray, f: (Int, Float) -> Unit) {
        val (cx, cy) = world.tileCoords(c[0], c[1]); val r = ceil(radius / TILE_SIZE).toInt() + 1; val half = TILE_SIZE * 0.71f
        for (ty in cy - r..cy + r) for (tx in cx - r..cx + r) { if (!map.hasTile(tx, ty)) continue; val (ox, oy) = map.tileOrigin(tx, ty); val dx = ox + TILE_SIZE / 2f - c[0]; val dy = oy + TILE_SIZE / 2f - c[1]; val d = hypot(dx, dy); if (d > radius + half * 0.6f) continue
            // in its picture at all? (the lens turns a little: 40 degrees to a side with it)
            if (d > half) { val a = abs(atan2(sin(atan2(dy, dx) - c[2]), cos(atan2(dy, dx) - c[2]))); if (a > 0.70f + asin(min(1f, half / d))) continue }
            f(ty * map.tilesX + tx, d) }
    }
    /** every chunk that place [i] shows near by is in */
    fun keptReady(i: Int): Boolean { var ok = true; eachKept(keeps[i]) { k, d -> if (d < TILE_SIZE * 0.72f && tiles[k] == null && (failures[k] ?: 0) < 2) ok = false }; return ok }
    fun updateKept(maxUploads: Int = 1) {
        val now = System.nanoTime(); if (now - keepNs < 150_000_000L) { uploads(maxUploads); return }; keepNs = now; keepWant.clear()
        for ((n, c) in keeps.withIndex()) eachKept(c) { k, q -> val d = q; val late = if (n == keepFirst) 0f else 250f + 90f * n; val full = d < TILE_SIZE * 0.5f + keepRadius; val t = tiles[k]; if (!pending.contains(k) && (t == null || full && !t.full)) keepWant.add(Triple(k, d + late + (if (t != null) 700f else 0f), full)) }
        keepWant.sortBy { it.second }
        for ((k, _, full) in keepWant.distinctBy { it.first }.take((maxInFlight - pending.size).coerceIn(0, 2))) { pending.add(k); val tx = k % map.tilesX; val ty = k / map.tilesX
            pool.execute { try { val b = buildTile(tx, ty, full, false); if (b != null) ready.add(b) else retry.add(k) } catch (e: Throwable) { android.util.Log.e("Venice", "camera tile $tx,$ty", e); failures[k] = (failures[k] ?: 0) + 1; retry.add(k) } } }
        while (true) { val k = retry.poll() ?: break; pending.remove(k) }
        uploads(maxUploads)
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
    /** what one sees at once reaches so far */ private val RING = 330f
    private fun holdRadius() = min(nearRadius, 260f)
    private fun inHold(x: Float, y: Float): Boolean { val h = hold ?: return false; return hypot(x - h[0], y - h[1]) < (if (rush) max(holdRadius(), RING) else holdRadius()) + TILE_SIZE * 1.1f }
    /** how much of what one sees first at (x, y) is there, 0..1: the city in full within two hundred metres, and, once the camera is there ([round]), something of all
     *  that stands within three hundred and thirty. What lies farther comes in while you drive */
    fun firstView(x: Float, y: Float, round: Boolean): Float {
        val half = TILE_SIZE * 0.71f; val full = min(200f, min(nearRadius, radius)); val any = if (round) min(RING, radius) else full
        val (hx, hy) = world.tileCoords(x, y); val ht = ceil(any / TILE_SIZE).toInt() + 1; var all = 0f; var got = 0f
        for (ty in hy - ht..hy + ht) for (tx in hx - ht..hx + ht) {
            if (!map.hasTile(tx, ty)) continue
            val (ox, oy) = map.tileOrigin(tx, ty); val d = hypot(ox + TILE_SIZE / 2f - x, oy + TILE_SIZE / 2f - y); if (d > any + half * 0.8f) continue
            val k = ty * map.tilesX + tx; val near = d < full + half * 0.8f; val w = if (near) 4f else 1f; val t = tiles[k]; all += w
            if (t != null && (t.full || !near) || (failures[k] ?: 0) >= 2) got += w else if (pending.contains(k)) got += w * 0.2f
        }
        return if (all <= 0f) 1f else got / all
    }
    /** "Riprova": what failed may be tried again */ fun again() { failures.clear(); scanNs = 0L }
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
            val stream = b.streams[part-2] ?: return true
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
            cur = null; b.streams[part-2] = null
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
            if (keeps.isEmpty() && hypot(x - scanX, y - scanY) > radius + TILE_SIZE * 1.1f && b.bounds.distance2(scanX-b.t.ox,scanY-b.t.oy)>(radius+100f)*(radius+100f) && !inHold(x, y)) {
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
