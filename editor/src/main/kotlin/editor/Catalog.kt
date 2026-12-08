// Everything selectable in the city, with its shape: what the picking pass draws (each object in its own id
// colour), what the colour overlays draw, what selection, collisions and Claude's queries work from.
package editor

import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.render.*
import kotlin.math.*

/** One selectable object. Coordinates are world metres (x east, y north, z up). */
class Obj(
    val id: String, val type: String, val tx: Int, val ty: Int,
    /** footprint outline (world x y pairs), for buildings, pontoon outlines; a polyline for bridges / piers */
    val outline: FloatArray,
    val z0: Float, val z1: Float,
    val name: String,
    /** building kind, point type... */
    val sub: Int = 0,
    val width: Float = 0f,
) {
    val cx: Float; val cy: Float
    val minX: Float; val minY: Float; val maxX: Float; val maxY: Float
    init {
        var ax = Float.MAX_VALUE; var ay = Float.MAX_VALUE; var bx = -Float.MAX_VALUE; var by = -Float.MAX_VALUE; var sx = 0f; var sy = 0f
        val n = max(1, outline.size / 2)
        for (i in 0 until outline.size / 2) { val x = outline[i * 2]; val y = outline[i * 2 + 1]; ax = min(ax, x); ay = min(ay, y); bx = max(bx, x); by = max(by, y); sx += x; sy += y }
        minX = ax - width / 2; minY = ay - width / 2; maxX = bx + width / 2; maxY = by + width / 2; cx = sx / n; cy = sy / n
    }
    val cz get() = (z0 + z1) / 2
    val size get() = max(maxX - minX, maxY - minY)
}

/** the categories shown in the Layers panel / overlay colours */
fun category(type: String) = when (type) {
    "building" -> "Buildings"; "bridge", "hand-built bridge" -> "Bridges"; "landmark" -> "Landmarks"; "pontoon" -> "Pontoons"
    "pier", "pier area" -> "Piers"; "moored boat", "water bus" -> "Boats"; else -> "Points"
}

class Catalog(private val scene: Scene) {
    val objs = HashMap<String, Obj>()
    private val byTile = HashMap<Int, List<Obj>>()
    private val tileVersion = HashMap<Int, Int>()
    /** pick id (1..) -> object id; rebuilt with the tiles */
    private val pickIds = ArrayList<String>()
    private val pickIndex = HashMap<String, Int>()
    private val pickMesh = HashMap<Int, Mesh>()          // per tile, vertex colour = id
    private val colourMesh = HashMap<Int, Mesh>()        // per tile, overlay colours
    private var colourKey = ""
    private var placedMesh = HashMap<String, Obj>()
    /** the moored boats around the camera (map editor: selectable like the rest) and their picking boxes */
    private val boatIds = HashSet<String>()
    private var boatKey = -1
    private var boatPick: Mesh? = null

    private val world get() = scene.world

    fun idColour(i: Int) = floatArrayOf((i and 255) / 255f, ((i shr 8) and 255) / 255f, ((i shr 16) and 255) / 255f)
    private fun pickOf(id: String): Int = pickIndex.getOrPut(id) { pickIds.add(id); pickIds.size }
    fun idAt(pick: Int): String? = pickIds.getOrNull(pick - 1)

    /** objects of the tiles now on screen; call every frame (cheap unless a tile changed) */
    fun sync() {
        val map = world.map
        val loaded = scene.streamer.tiles.values.filter { it.full }.map { it.ty * map.tilesX + it.tx }.toHashSet()
        // tiles gone
        val gone = byTile.keys.filter { it !in loaded }
        for (k in gone) { byTile.remove(k)?.forEach { objs.remove(it.id) }; pickMesh.remove(k)?.release(); colourMesh.remove(k)?.release(); tileVersion.remove(k) }
        for (k in loaded) {
            val ver = scene.editsVersionOf(k)
            if (byTile.containsKey(k) && tileVersion[k] == ver) continue
            val t = world.tile(k % map.tilesX, k / map.tilesX) ?: continue
            byTile.remove(k)?.forEach { objs.remove(it.id) }
            val list = tileObjects(t)
            byTile[k] = list
            for (o in list) objs[o.id] = o
            tileVersion[k] = ver
            pickMesh.remove(k)?.release(); colourMesh.remove(k)?.release()
            pickMesh[k] = geometry(list) { o -> idColour(pickOf(o.id)) + 1f }
        }
        // hand-built models: their box, placed (structures taken down in the editor leave the list)
        val here = scene.placed.mapTo(HashSet()) { it.id }
        objs.keys.removeAll { it.startsWith("ss:") && it !in here }
        for (pl in scene.placed) {
            if (pl.removed) { objs.remove(pl.id); continue }
            val m = pl.model; val b = pl.box
            val corners = FloatArray(8)
            for ((i, c) in listOf(Pair(b[0], b[1]), Pair(b[3], b[1]), Pair(b[3], b[4]), Pair(b[0], b[4])).withIndex()) {
                corners[i * 2] = m[0] * c.first + m[4] * c.second + m[12]; corners[i * 2 + 1] = m[1] * c.first + m[5] * c.second + m[13]
            }
            val type = when (pl.group) { "Landmarks" -> "landmark"; "Bridges" -> "hand-built bridge"; else -> "pontoon" }
            objs[pl.id] = Obj(pl.id, type, -1, -1, corners, m[14] + b[2] * m[10], m[14] + b[5] * m[10], pl.name)
            pickOf(pl.id)
        }
        syncBoats()
        syncBuses()
    }

    /** the vaporetti on the water now: selectable (their route and timetable), never editable */
    private val busIds = HashSet<String>()
    private fun syncBuses() {
        for (id in busIds) objs.remove(id)
        busIds.clear()
        val lv = scene.live ?: return
        if (!Layers.waterbuses) return
        for (b in lv.visibleBoats) {
            val id = "vb:${b.id}"
            val c = cos(b.h); val s = sin(b.h); val hl = b.kind.len / 2; val hb = b.kind.beam / 2
            val corners = FloatArray(8)
            for ((i, q) in listOf(Pair(-hl, -hb), Pair(hl, -hb), Pair(hl, hb), Pair(-hl, hb)).withIndex()) {
                corners[i * 2] = b.px + q.first * c - q.second * s; corners[i * 2 + 1] = b.py + q.first * s + q.second * c
            }
            objs[id] = Obj(id, "water bus", -1, -1, corners, 0f, 3.2f, "${b.line} → ${b.head}")
            busIds.add(id); pickOf(id)
        }
    }
    /** the live boat behind a "vb:" id */
    fun busOf(id: String): LiveBoats.Boat? {
        if (!id.startsWith("vb:")) return null
        return scene.live?.visibleBoats?.firstOrNull { it.id == id.substring(3) }
    }

    /** a route on the water: a ribbon along `pts` (x y pairs) and a square at each stop */
    fun drawRoute(p: Program, pts: FloatArray, stops: FloatArray, rgba: FloatArray) {
        val v = FloatList(pts.size * 20 + stops.size * 30)
        fun vert(x: Float, y: Float, z: Float) { v.add(x); v.add(y); v.add(z); v.add(rgba[0]); v.add(rgba[1]); v.add(rgba[2]); v.add(rgba[3]) }
        val hw = 1.2f; val z = 0.45f
        for (i in 0 until pts.size / 2 - 1) {
            val ax = pts[i * 2]; val ay = pts[i * 2 + 1]; val bx = pts[i * 2 + 2]; val by = pts[i * 2 + 3]
            val l = hypot(bx - ax, by - ay); if (l < 0.01f || l > 60f) continue      // a jump: the next leg starts elsewhere
            val nx = -(by - ay) / l * hw; val ny = (bx - ax) / l * hw
            vert(ax + nx, ay + ny, z); vert(bx + nx, by + ny, z); vert(bx - nx, by - ny, z)
            vert(ax + nx, ay + ny, z); vert(bx - nx, by - ny, z); vert(ax - nx, ay - ny, z)
        }
        val r = 4f
        for (i in 0 until stops.size / 2) {
            val x = stops[i * 2]; val y = stops[i * 2 + 1]
            vert(x - r, y - r, z + 0.1f); vert(x + r, y - r, z + 0.1f); vert(x + r, y + r, z + 0.1f)
            vert(x - r, y - r, z + 0.1f); vert(x + r, y + r, z + 0.1f); vert(x - r, y + r, z + 0.1f)
        }
        val a = v.toArray(); if (a.isEmpty()) return
        val m = Mesh(floatBuffer(a), a.size / 7, 7, intArrayOf(3, 4))
        p.use(); p.mat4("uVP", scene.vp); p.mat4("uModel", scene.ident)
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        // faint through buildings (the whole route is always readable), solid where it is in view
        glDisable(GL_DEPTH_TEST); glUniform4f(p.loc("uTint"), 1f, 1f, 1f, 0.35f); m.draw()
        glEnable(GL_DEPTH_TEST); glUniform4f(p.loc("uTint"), 1f, 1f, 1f, 1f); m.draw()
        glDepthMask(true); glDisable(GL_BLEND)
        m.release()
    }

    private fun syncBoats() {
        val mb = scene.moored
        val key = if (mb == null || !Layers.moored) -2 else mb.placesVersion
        if (key == boatKey) return
        boatKey = key
        for (id in boatIds) objs.remove(id)
        boatIds.clear()
        boatPick?.release(); boatPick = null
        if (mb == null || !Layers.moored) return
        val list = ArrayList<Obj>()
        for ((id, b) in mb.placed()) {
            val v = mb.catalog.variants.getOrNull(b[3].toInt()) ?: continue
            val c = cos(b[2]); val s = sin(b[2]); val hl = v.len / 2; val hb = v.beam / 2
            val corners = FloatArray(8)
            for ((i, q) in listOf(Pair(-hl, -hb), Pair(hl, -hb), Pair(hl, hb), Pair(-hl, hb)).withIndex()) {
                corners[i * 2] = b[0] + q.first * c - q.second * s; corners[i * 2 + 1] = b[1] + q.first * s + q.second * c
            }
            val (tx, ty) = scene.world.tileCoords(b[0], b[1])
            val o = Obj(id, "moored boat", tx, ty, corners, -0.3f, 1.4f, v.base, b[3].toInt())
            list.add(o); objs[id] = o; boatIds.add(id); pickOf(id)
        }
        if (list.isNotEmpty()) boatPick = geometry(list) { o -> idColour(pickOf(o.id)) + 1f }
    }

    private fun tileObjects(t: TileData): List<Obj> {
        val out = ArrayList<Obj>()
        val ox = t.ox; val oy = t.oy
        fun world(xy: FloatArray) = FloatArray(xy.size) { i -> xy[i] + if (i % 2 == 0) ox else oy }
        for ((i, b) in t.buildings.withIndex()) {
            val first = b.ringSizes.firstOrNull() ?: continue
            out.add(Obj(t.idOf(0, i), "building", t.tx, t.ty, world(b.xy.copyOf(first * 2)), Z.GROUND, Z.GROUND + b.height, "", b.kind))
        }
        for ((i, p) in t.points.withIndex()) {
            val r = when (p.type) { Feature.TREE -> 2.5f; Feature.STOP -> 3f; Feature.FOUNTAIN, Feature.WELL -> 1.2f; else -> 0.5f }
            val h = when (p.type) { Feature.TREE -> 8f; Feature.LAMP -> 4.5f; Feature.BRICOLA -> 3.5f; Feature.FLAGPOLE -> 10f; else -> 1.5f }
            val x = p.x + ox; val y = p.y + oy
            val z0 = if (t.solidAt(p.x, p.y) > 0.5f) Z.GROUND else -0.5f
            out.add(Obj(t.idOf(1, i), pointType(p.type), t.tx, t.ty, floatArrayOf(x - r, y - r, x + r, y - r, x + r, y + r, x - r, y + r), z0, z0 + h, p.name, p.type))
        }
        for ((i, l) in t.bridges.withIndex()) out.add(Obj(t.idOf(2, i), "bridge", t.tx, t.ty, world(l.xy), Z.GROUND - 0.4f, Z.GROUND + 1.6f, "", if (l.steps) 1 else 0, max(1.5f, l.width)))
        for ((i, l) in t.piers.withIndex()) out.add(Obj(t.idOf(3, i), "pier", t.tx, t.ty, world(l.xy), 0f, 1.0f, "", 0, max(1f, l.width)))
        for ((i, p) in t.pierPolys.withIndex()) out.add(Obj(t.idOf(4, i), "pier area", t.tx, t.ty, world(p.xy), 0f, 1.0f, ""))
        return out
    }

    fun pointType(t: Int) = when (t) {
        Feature.BENCH -> "bench"; Feature.WELL -> "well"; Feature.BRICOLA -> "bricola (mooring pole)"; Feature.TREE -> "tree"
        Feature.LAMP -> "street lamp"; Feature.STOP -> "stop marker"; Feature.FLAGPOLE -> "flagpole"; Feature.BIN -> "bin"
        Feature.FOUNTAIN -> "fountain"; else -> "point"
    }

    // ---------------------------------------------------------------- geometry (pos + colour), one mesh per tile
    /** prisms for outlines, slabs along polylines; colour per object from `col` (rgba) */
    fun geometry(list: List<Obj>, col: (Obj) -> FloatArray): Mesh {
        val v = FloatList(list.size * 120)
        for (o in list) {
            val c = col(o)
            if (c[3] <= 0f) continue
            shape(o, v, c)
        }
        val a = v.toArray()
        return Mesh(floatBuffer(if (a.isEmpty()) FloatArray(7 * 3) else a), max(3, a.size / 7), 7, intArrayOf(3, 4))
    }

    private fun shape(o: Obj, v: FloatList, c: FloatArray) {
        fun vert(x: Float, y: Float, z: Float) { v.add(x); v.add(y); v.add(z); v.add(c[0]); v.add(c[1]); v.add(c[2]); v.add(c[3]) }
        fun quad(ax: Float, ay: Float, bx: Float, by: Float, z0: Float, z1: Float) { vert(ax, ay, z0); vert(bx, by, z0); vert(bx, by, z1); vert(ax, ay, z0); vert(bx, by, z1); vert(ax, ay, z1) }
        val p = o.outline; val n = p.size / 2
        if (o.type == "bridge" || o.type == "pier") {
            // a slab along each segment
            val hw = o.width / 2
            for (i in 0 until n - 1) {
                val ax = p[i * 2]; val ay = p[i * 2 + 1]; val bx = p[i * 2 + 2]; val by = p[i * 2 + 3]
                val l = hypot(bx - ax, by - ay); if (l < 0.01f) continue
                val nx = -(by - ay) / l * hw; val ny = (bx - ax) / l * hw
                val q = floatArrayOf(ax + nx, ay + ny, bx + nx, by + ny, bx - nx, by - ny, ax - nx, ay - ny)
                for (k in 0 until 4) quad(q[k * 2], q[k * 2 + 1], q[(k + 1) % 4 * 2], q[(k + 1) % 4 * 2 + 1], o.z0, o.z1)
                for (z in floatArrayOf(o.z0, o.z1)) { vert(q[0], q[1], z); vert(q[2], q[3], z); vert(q[4], q[5], z); vert(q[0], q[1], z); vert(q[4], q[5], z); vert(q[6], q[7], z) }
            }
            return
        }
        for (i in 0 until n) { val j = (i + 1) % n; quad(p[i * 2], p[i * 2 + 1], p[j * 2], p[j * 2 + 1], o.z0, o.z1) }
        // the cap (and the floor), a fan: fine for the mostly convex footprints; ear-cut for the rest
        val tris = earcut(p)
        for (z in floatArrayOf(o.z1, o.z0)) for (t in tris) vert(p[t * 2], p[t * 2 + 1], z)
    }

    /** simple ear clipping (footprints have up to a few dozen corners) */
    fun earcut(p: FloatArray): IntArray {
        val n = p.size / 2
        if (n < 3) return IntArray(0)
        var area = 0f
        for (i in 0 until n) { val j = (i + 1) % n; area += p[i * 2] * p[j * 2 + 1] - p[j * 2] * p[i * 2 + 1] }
        val idx = ArrayList<Int>((0 until n).toList()); if (area < 0) idx.reverse()
        val out = ArrayList<Int>()
        var guard = 0
        while (idx.size > 3 && guard++ < n * n) {
            var cut = false
            for (k in idx.indices) {
                val a = idx[(k + idx.size - 1) % idx.size]; val b = idx[k]; val c = idx[(k + 1) % idx.size]
                val ax = p[a * 2]; val ay = p[a * 2 + 1]; val bx = p[b * 2]; val by = p[b * 2 + 1]; val cx = p[c * 2]; val cy = p[c * 2 + 1]
                if ((bx - ax) * (cy - ay) - (by - ay) * (cx - ax) <= 0f) continue
                var inside = false
                for (m in idx) { if (m == a || m == b || m == c) continue; if (inTri(p[m * 2], p[m * 2 + 1], ax, ay, bx, by, cx, cy)) { inside = true; break } }
                if (inside) continue
                out.add(a); out.add(b); out.add(c); idx.removeAt(k); cut = true; break
            }
            if (!cut) break
        }
        if (idx.size == 3) { out.add(idx[0]); out.add(idx[1]); out.add(idx[2]) }
        else if (idx.size > 3) for (k in 1 until idx.size - 1) { out.add(idx[0]); out.add(idx[k]); out.add(idx[k + 1]) }
        return out.toIntArray()
    }
    private fun inTri(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float): Boolean {
        val d1 = (px - bx) * (ay - by) - (ax - bx) * (py - by); val d2 = (px - cx) * (by - cy) - (bx - cx) * (py - cy); val d3 = (px - ax) * (cy - ay) - (cx - ax) * (py - ay)
        return !((d1 < 0 || d2 < 0 || d3 < 0) && (d1 > 0 || d2 > 0 || d3 > 0))
    }

    // ---------------------------------------------------------------- drawing
    /** the colour overlay of the Layers panel */
    fun drawOverlay(p: Program, edits: MapEdits) {
        val mode = Layers.overlay
        if (mode == 0) return
        val key = "$mode/${Layers.overlayAlpha}/${Layers.catColour.values.joinToString { it.joinToString() }}/${edits.version}"
        if (key != colourKey) { colourMesh.values.forEach { it.release() }; colourMesh.clear(); colourKey = key }
        p.use(); p.mat4("uVP", scene.vp); p.mat4("uModel", scene.ident); glUniform4f(p.loc("uTint"), 1.8f, 1.8f, 1.8f, 1f)
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        glEnable(GL_POLYGON_OFFSET_FILL); glPolygonOffset(-1f, -4f)
        for ((k, list) in byTile) {
            val m = colourMesh.getOrPut(k) { geometry(list) { o -> overlayColour(o, edits) } }
            m.draw()
        }
        // hand-built ones as their boxes
        val pl = objs.values.filter { it.tx < 0 || it.type == "moored boat" }
        if (pl.isNotEmpty()) geometry(pl) { o -> overlayColour(o, edits) }.also { it.draw(); it.release() }
        glDisable(GL_POLYGON_OFFSET_FILL); glDepthMask(true); glDisable(GL_BLEND)
    }

    private fun overlayColour(o: Obj, edits: MapEdits): FloatArray {
        val a = Layers.overlayAlpha
        return when (Layers.overlay) {
            1 -> (Layers.catColour[category(o.type)] ?: floatArrayOf(1f, 1f, 1f)) + a
            2 -> if (o.type != "building") floatArrayOf(0f, 0f, 0f, 0f) else kindColour(o.sub) + a
            3 -> if (o.type != "building") floatArrayOf(0f, 0f, 0f, 0f) else { val h = ((o.z1 - o.z0) / 30f).coerceIn(0f, 1f); floatArrayOf(h, 0.3f + 0.4f * (1 - abs(h - 0.5f) * 2), 1f - h, a) }
            4 -> if (edits.get(o.id) != null || o.id.startsWith("n:")) floatArrayOf(1f, 0.3f, 0.05f, a) else floatArrayOf(0f, 0f, 0f, 0f)
            5 -> { val land = world.solid(o.cx, o.cy) > 0.5f; if (land) floatArrayOf(0.5f, 0.85f, 0.4f, a) else floatArrayOf(0.2f, 0.45f, 1f, a) }
            else -> floatArrayOf(0f, 0f, 0f, 0f)
        }
    }
    fun kindColour(k: Int): FloatArray {
        val h = (k * 0.618034f) % 1f
        val r = abs(h * 6 - 3) - 1; val g = 2 - abs(h * 6 - 2); val b = 2 - abs(h * 6 - 4)
        return floatArrayOf(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }

    /** highlight of some objects (selection, collisions, what Claude points at), optionally moved by `model` */
    fun drawHighlight(p: Program, ids: Collection<String>, rgba: FloatArray, model: FloatArray = scene.ident) {
        val list = ids.mapNotNull { objs[it] }
        if (list.isEmpty()) return
        val m = geometry(list) { rgba }
        p.use(); p.mat4("uVP", scene.vp); p.mat4("uModel", model); glUniform4f(p.loc("uTint"), 1f, 1f, 1f, 1f)
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        // through walls a little (always findable), stronger where visible
        glDisable(GL_DEPTH_TEST); glUniform4f(p.loc("uTint"), 1f, 1f, 1f, 0.25f); m.draw()
        glEnable(GL_DEPTH_TEST); glEnable(GL_POLYGON_OFFSET_FILL); glPolygonOffset(-1f, -8f); glUniform4f(p.loc("uTint"), 1f, 1f, 1f, 1f); m.draw()
        glDisable(GL_POLYGON_OFFSET_FILL); glDepthMask(true); glDisable(GL_BLEND)
        m.release()
    }

    // ---------------------------------------------------------------- picking
    private var pickFbo: com.blazebaal.venice.render.Target? = null
    /** which object is under window pixel (px, py) (top-left origin), with the hit distance; draws the id pass */
    fun pick(p: Program, px: Int, py: Int): Pair<String, Float>? {
        val w = scene.width; val h = scene.height
        val t = pickFbo?.takeIf { it.w == w && it.h == h } ?: run { pickFbo?.release(); com.blazebaal.venice.render.Target(w, h, false, true).also { pickFbo = it } }
        t.bind()
        glDisable(GL_BLEND); glEnable(GL_DEPTH_TEST); glDepthMask(true)
        glClearColor(0f, 0f, 0f, 0f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        p.use(); p.mat4("uVP", scene.vp); p.mat4("uModel", scene.ident); glUniform4f(p.loc("uTint"), 1f, 1f, 1f, 1f)
        for (m in pickMesh.values) m.draw()
        boatPick?.draw()
        // the vaporetti move: their boxes are made for this pick only
        val buses = busIds.mapNotNull { objs[it] }
        if (buses.isNotEmpty()) geometry(buses) { o -> idColour(pickOf(o.id)) + 1f }.also { it.draw(); it.release() }
        // hand-built models with their real shape
        for (pl in scene.placed) {
            if (pl.removed || !scene.groupOn(pl.group)) continue
            val c = idColour(pickOf(pl.id))
            glUniform4f(p.loc("uTint"), c[0], c[1], c[2], -1f)
            p.mat4("uModel", pl.model); pl.mesh.draw()
        }
        val buf = java.nio.ByteBuffer.allocateDirect(4).order(java.nio.ByteOrder.nativeOrder())
        glReadPixels(px, h - 1 - py, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, buf)
        val dbuf = java.nio.ByteBuffer.allocateDirect(4).order(java.nio.ByteOrder.nativeOrder())
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        val i = (buf.get(0).toInt() and 255) or ((buf.get(1).toInt() and 255) shl 8) or ((buf.get(2).toInt() and 255) shl 16)
        val id = idAt(i) ?: return null
        val o = objs[id] ?: return Pair(id, 0f)
        return Pair(id, hypot(o.cx - scene.camX, o.cy - scene.camY))
    }

    // ---------------------------------------------------------------- queries
    fun near(x: Float, y: Float, r: Float, type: String? = null, name: String? = null): List<Obj> =
        objs.values.filter { o ->
            o.maxX > x - r && o.minX < x + r && o.maxY > y - r && o.minY < y + r &&
                (type == null || o.type.contains(type, true) || category(o.type).equals(type, true)) &&
                (name == null || o.name.contains(name, true))
        }.sortedBy { hypot(it.cx - x, it.cy - y) }

    /** what overlaps `o`: other objects whose footprints cross it, and whether it stands in the water */
    fun collisions(o: Obj): List<String> {
        val out = ArrayList<String>()
        for (q in near(o.cx, o.cy, o.size + 10f)) {
            if (q.id == o.id) continue
            if (q.maxX < o.minX || q.minX > o.maxX || q.maxY < o.minY || q.minY > o.maxY) continue
            if (q.z1 < o.z0 || q.z0 > o.z1) continue
            if (overlap(o, q)) out.add(q.id)
        }
        return out
    }
    /** share (0..1) of the footprint over open water */
    fun waterShare(o: Obj): Float {
        var n = 0; var wet = 0
        val steps = 6
        for (i in 0..steps) for (j in 0..steps) {
            val x = o.minX + (o.maxX - o.minX) * i / steps; val y = o.minY + (o.maxY - o.minY) * j / steps
            if (o.type == "building" && !inside(o.outline, x, y)) continue
            n++; if (world.solid(x, y) < 0.5f) wet++
        }
        return if (n == 0) 0f else wet.toFloat() / n
    }
    private fun overlap(a: Obj, b: Obj): Boolean {
        val pa = polygon(a); val pb = polygon(b)
        for (i in 0 until pa.size / 2) if (inside(pb, pa[i * 2], pa[i * 2 + 1])) return true
        for (i in 0 until pb.size / 2) if (inside(pa, pb[i * 2], pb[i * 2 + 1])) return true
        // edges crossing
        val na = pa.size / 2; val nb = pb.size / 2
        for (i in 0 until na) for (j in 0 until nb) {
            if (cross(pa[i * 2], pa[i * 2 + 1], pa[(i + 1) % na * 2], pa[(i + 1) % na * 2 + 1], pb[j * 2], pb[j * 2 + 1], pb[(j + 1) % nb * 2], pb[(j + 1) % nb * 2 + 1])) return true
        }
        return false
    }
    /** outline as a closed polygon (a slab round a polyline) */
    private fun polygon(o: Obj): FloatArray {
        if (o.type != "bridge" && o.type != "pier") return o.outline
        return floatArrayOf(o.minX, o.minY, o.maxX, o.minY, o.maxX, o.maxY, o.minX, o.maxY)
    }
    fun inside(p: FloatArray, x: Float, y: Float): Boolean {
        var c = false; val n = p.size / 2; var j = n - 1
        for (i in 0 until n) {
            val yi = p[i * 2 + 1]; val yj = p[j * 2 + 1]
            if ((yi > y) != (yj > y) && x < (p[j * 2] - p[i * 2]) * (y - yi) / (yj - yi) + p[i * 2]) c = !c
            j = i
        }
        return c
    }
    private fun cross(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, dx: Float, dy: Float): Boolean {
        fun o(px: Float, py: Float, qx: Float, qy: Float, rx: Float, ry: Float) = sign((qx - px) * (ry - py) - (qy - py) * (rx - px))
        return o(ax, ay, bx, by, cx, cy) != o(ax, ay, bx, by, dx, dy) && o(cx, cy, dx, dy, ax, ay) != o(cx, cy, dx, dy, bx, by)
    }
}

/** a growable float array (no boxing: the picking meshes hold millions of floats) */
class FloatList(cap: Int = 1024) {
    private var a = FloatArray(max(16, cap)); var size = 0; private set
    fun add(f: Float) { if (size == a.size) a = a.copyOf(a.size * 2); a[size++] = f }
    fun toArray() = a.copyOf(size)
}
