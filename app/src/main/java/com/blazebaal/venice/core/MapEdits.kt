// Hand edits on top of the map data (made in the map editor, approved, then built into the game). Pure Kotlin.
//
// Every object of the map has a stable id:
//   b:tx:ty:i   building i of tile (tx, ty)        p:tx:ty:i   point (bricola, lamp, tree, bench...)
//   br:tx:ty:i  bridge line                         pi:tx:ty:i  pier line         pp:tx:ty:i  pontoon outline
//   lm:i        hand-built landmark (line i of landmarks/landmarks.txt)
//   hb:i        hand-built bridge (line i of bridges/bridges.txt)       st:i  ACTV stop (line i of landmarks/actv.txt)
//   mb:tx:ty:w_s moored boat (core/Moorings: quay line w, slot s = tenths of a metre along it; prop variant)
//   ss:<id>     a stop / canopy structure put up in the editor (core/StopBuilder: props; dx dy = where, rot)
//   n:<id>      a copy made in the editor (field `from` names the original)
// An edit is the object's final change from the original: removed, moved (dx, dy, dz metres), turned (rot radians
// round its own centre), stretched (sx along, sy across, sz height) and a few properties (height, kind, seed, name,
// width). The file is one object per line, `|`-separated, so the game, the baker and the editor read it with no
// library:  id|del|dx|dy|dz|rot|sx|sy|sz|from|key=value;key=value
package com.blazebaal.venice.core

import kotlin.math.*

class ObjEdit(val id: String) {
    var deleted = false
    var dx = 0f; var dy = 0f; var dz = 0f; var rot = 0f
    var sx = 1f; var sy = 1f; var sz = 1f
    var from: String? = null
    val props = LinkedHashMap<String, String>()

    fun isIdentity() = !deleted && from == null && dx == 0f && dy == 0f && dz == 0f && rot == 0f && sx == 1f && sy == 1f && sz == 1f && props.isEmpty()
    fun copy(newId: String = id) = ObjEdit(newId).also { c ->
        c.deleted = deleted; c.dx = dx; c.dy = dy; c.dz = dz; c.rot = rot; c.sx = sx; c.sy = sy; c.sz = sz; c.from = from; c.props.putAll(props)
    }

    fun line(): String {
        fun f(v: Float) = if (v == v.toInt().toFloat()) v.toInt().toString() else "%.4f".format(java.util.Locale.ROOT, v)
        val p = props.entries.joinToString(";") { "${it.key}=${it.value.replace("|", "/").replace(";", ",")}" }
        return listOf(id, if (deleted) "1" else "0", f(dx), f(dy), f(dz), f(rot), f(sx), f(sy), f(sz), from ?: "", p).joinToString("|")
    }

    /** a point of the original moved the way this edit moves it: turned and stretched round (cx, cy), then shifted.
     *  sx stretches along the object's own main direction `axis` (radians), sy across it. */
    fun apply(x: Float, y: Float, cx: Float, cy: Float, axis: Float, out: FloatArray, o: Int) {
        val ca = cos(axis); val sa = sin(axis)
        var u = (x - cx) * ca + (y - cy) * sa; var v = -(x - cx) * sa + (y - cy) * ca
        u *= sx; v *= sy
        val lx = u * ca - v * sa; val ly = u * sa + v * ca
        val cr = cos(rot); val sr = sin(rot)
        out[o] = cx + lx * cr - ly * sr + dx; out[o + 1] = cy + lx * sr + ly * cr + dy
    }

    companion object {
        fun parse(line: String): ObjEdit? {
            val f = line.split("|")
            if (f.size < 9 || f[0].isBlank() || line.startsWith("#")) return null
            return try {
                ObjEdit(f[0]).apply {
                    deleted = f[1] == "1"
                    dx = f[2].toFloat(); dy = f[3].toFloat(); dz = f[4].toFloat(); rot = f[5].toFloat()
                    sx = f[6].toFloat(); sy = f[7].toFloat(); sz = f[8].toFloat()
                    from = f.getOrNull(9)?.takeIf { it.isNotBlank() }
                    f.getOrNull(10)?.split(";")?.forEach { kv -> val i = kv.indexOf('='); if (i > 0) props[kv.substring(0, i)] = kv.substring(i + 1) }
                }
            } catch (e: NumberFormatException) { null }
        }
    }
}

class MapEdits {
    val objects = LinkedHashMap<String, ObjEdit>()
    /** bumped on every change: caches keyed on it (tiles, collision) know when to rebuild */
    @Volatile var version = 0; private set

    fun get(id: String) = objects[id]
    fun set(e: ObjEdit) { if (e.isIdentity()) objects.remove(e.id) else objects[e.id] = e; version++ }
    fun remove(id: String) { if (objects.remove(id) != null) version++ }
    fun clear() { objects.clear(); version++ }
    fun replaceAll(other: MapEdits) { objects.clear(); objects.putAll(other.objects); version++ }

    fun text(): String = buildString {
        append("# Venice map edits (map editor). id|del|dx|dy|dz|rot|sx|sy|sz|from|props\n")
        for (e in objects.values) append(e.line()).append('\n')
    }
    /** a stable fingerprint (tile caches include it in their key) */
    fun hash(): Long { val c = java.util.zip.CRC32(); c.update(text().toByteArray()); return c.value }

    /** the copies made from objects of tile (tx, ty) */
    fun copiesIn(kind: String, tx: Int, ty: Int): List<ObjEdit> {
        val pre = "$kind:$tx:$ty:"
        return objects.values.filter { it.id.startsWith("n:") && !it.deleted && it.from?.startsWith(pre) == true }
    }

    // ---------------------------------------------------------------- applying the edits to one tile
    fun applyTo(t: TileData): TileData {
        if (objects.isEmpty()) return t
        val tx = t.tx; val ty = t.ty
        val ids = Array(5) { ArrayList<String>() }
        // each list: the originals (edited or not, minus the removed ones), then the copies; ids kept alongside
        fun <T> each(k: Int, src: List<T>, f: (T, ObjEdit) -> T): List<T> {
            val kind = KINDS[k]
            val out = ArrayList<T>(src.size)
            for ((i, o) in src.withIndex()) {
                val id = "$kind:$tx:$ty:$i"
                val e = objects[id]
                if (e != null && e.deleted) continue
                out.add(if (e == null) o else f(o, e)); ids[k].add(id)
            }
            for (c in copiesIn(kind, tx, ty)) {
                val i = c.from!!.substringAfterLast(':').toIntOrNull() ?: continue
                val o = src.getOrNull(i) ?: continue
                out.add(f(o, c)); ids[k].add(c.id)
            }
            return out
        }
        val buildings = each(0, t.buildings) { b, e -> building(b, e) }
        val points = each(1, t.points) { p, e -> point(p, e) }
        val bridges = each(2, t.bridges) { l, e -> line(l, e) }
        val piers = each(3, t.piers) { l, e -> line(l, e) }
        val polys = each(4, t.pierPolys) { p, e -> PolyData(moved(p.xy, e), p.tris) }
        return TileData(t.tx, t.ty, t.ox, t.oy, t.hard, t.marsh, t.cls, t.walls, buildings, points, bridges, piers, polys).also { it.ids = ids.map { l -> l as List<String> }.toTypedArray() }
    }

    /** A hand-built model (landmark, bridge, pontoon) placed by `base` with its origin at (x, y): its edited
     *  placement, or null if it was removed. Turned and stretched round its own origin, then moved. */
    fun modelFor(id: String, x: Float, y: Float, base: FloatArray): FloatArray? {
        val e = objects[id] ?: return base
        if (e.deleted) return null
        return placement(e, x, y, base)
    }

    /** A hand-built model's placement parameters (x, y, rotation rad, stretch sx sy sz) with its edit applied:
     *  x', y', rot', sx', sy', sz', dz - or null if it was removed. Same result as modelFor. */
    fun adjust(id: String, x: Float, y: Float, rot: Float, sx: Float = 1f, sy: Float = 1f, sz: Float = 1f): FloatArray? {
        val e = objects[id] ?: return floatArrayOf(x, y, rot, sx, sy, sz, 0f)
        if (e.deleted) return null
        return floatArrayOf(x + e.dx, y + e.dy, rot + e.rot, sx * e.sx, sy * e.sy, sz * e.sz, e.dz)
    }

    /** ACTV stop lines (landmarks/actv.txt, tab-separated: name x y rotDeg ...) with their edits (st:i, i counting the
     *  valid lines): moved / turned, removed ones dropped */
    fun stopLines(lines: List<String>): List<String> {
        if (objects.isEmpty()) return lines
        val out = ArrayList<String>(lines.size); var i = 0
        for (l in lines) {
            val p = l.split('\t')
            if (p.size < 7) { out.add(l); continue }
            val a = adjust("st:${i++}", p[1].toFloat(), p[2].toFloat(), Math.toRadians(p[3].toDouble()).toFloat()) ?: continue
            out.add((listOf(p[0], a[0].toString(), a[1].toString(), Math.toDegrees(a[2].toDouble()).toString()) + p.drop(4)).joinToString("\t"))
        }
        return out
    }

    /** the ids (st:i) of the stops stopLines keeps, in the same order */
    fun stopIds(lines: List<String>): List<String> {
        val out = ArrayList<String>(); var i = 0
        for (l in lines) {
            if (l.split('\t').size < 7) continue
            val id = "st:${i++}"
            if (objects[id]?.deleted == true) continue
            out.add(id)
        }
        return out
    }

    /** structures put up in the map editor (ss:<id>): stops and canopies built by core/StopBuilder from their props,
     *  placed at (dx, dy) turned by rot */
    fun structures(): List<ObjEdit> = objects.values.filter { it.id.startsWith("ss:") && !it.deleted }

    private fun line(l: LineData, e: ObjEdit) =
        LineData((e.props["width"]?.toFloatOrNull() ?: l.width) * e.sy, e.props["steps"]?.let { it == "1" } ?: l.steps, moved(grown(l.xy, e), e))

    /** A pier made longer or given new sections: `extend` metres added to (or, negative, taken off) its last
     *  segment, then `sections` "len:turn,len:turn" - each a new straight piece of len metres, turned turn degrees
     *  (counter-clockwise, seen from above) from the direction before it. */
    private fun grown(xy: FloatArray, e: ObjEdit): FloatArray {
        val ext = e.props["extend"]?.toFloatOrNull() ?: 0f
        val sec = e.props["sections"]?.split(',')?.mapNotNull { s -> val q = s.split(':'); val len = q[0].toFloatOrNull() ?: return@mapNotNull null; Pair(len, q.getOrNull(1)?.toFloatOrNull() ?: 0f) } ?: emptyList()
        val n = xy.size / 2
        if (n < 2 || (ext == 0f && sec.isEmpty())) return xy
        val out = ArrayList<Float>(xy.size + sec.size * 2); for (v in xy) out.add(v)
        // the last segment, lengthened or shortened (never below half a metre)
        val ax = xy[n * 2 - 4]; val ay = xy[n * 2 - 3]; val bx = xy[n * 2 - 2]; val by = xy[n * 2 - 1]
        val l = hypot(bx - ax, by - ay)
        var dir = atan2(by - ay, bx - ax)
        if (l > 1e-3f && ext != 0f) {
            val nl = max(0.5f, l + ext)
            out[out.size - 2] = ax + cos(dir) * nl; out[out.size - 1] = ay + sin(dir) * nl
        }
        for ((len, turn) in sec) {
            if (len <= 0f) continue
            dir += Math.toRadians(turn.toDouble()).toFloat()
            val px = out[out.size - 2]; val py = out[out.size - 1]
            out.add(px + cos(dir) * len); out.add(py + sin(dir) * len)
        }
        return out.toFloatArray()
    }

    private fun building(b: BuildingData, e: ObjEdit): BuildingData {
        val h = (e.props["height"]?.toFloatOrNull() ?: b.height) * e.sz
        val kind = e.props["kind"]?.toIntOrNull() ?: b.kind
        val seed = e.props["seed"]?.toIntOrNull() ?: b.seed
        return BuildingData(kind, h, seed, b.ringSizes, moved(b.xy, e), b.roofTris).also { o ->
            o.styleOverride = e.props["style"]?.toIntOrNull()?.takeIf { it in 0..4 } ?: b.styleOverride
            o.wallOverride = e.props["wall"]?.toIntOrNull()?.takeIf { it in 0..3 } ?: b.wallOverride
            o.roofOverride = e.props["roof"]?.toIntOrNull()?.takeIf { it in 0..2 } ?: b.roofOverride
        }
    }

    private fun point(p: PointData, e: ObjEdit): PointData {
        val o = FloatArray(2); e.apply(p.x, p.y, p.x, p.y, 0f, o, 0)
        return PointData(e.props["type"]?.toIntOrNull() ?: p.type, o[0], o[1], p.dir + e.rot, e.props["name"] ?: p.name)
    }

    companion object {
        /** id prefixes of the tile lists, in TileData.ids order */
        val KINDS = arrayOf("b", "p", "br", "pi", "pp")

        fun parse(text: String): MapEdits = MapEdits().also { m -> text.lineSequence().mapNotNull { ObjEdit.parse(it.trim()) }.forEach { m.objects[it.id] = it } }

        /** centre and main direction of an outline (x y pairs): the pivot and the "along" axis of an edit */
        fun frame(xy: FloatArray): FloatArray {
            val n = xy.size / 2
            if (n == 0) return floatArrayOf(0f, 0f, 0f)
            var cx = 0f; var cy = 0f
            for (i in 0 until n) { cx += xy[i * 2]; cy += xy[i * 2 + 1] }
            cx /= n; cy /= n
            // the longest edge gives the axis (a building's long side, a bridge's span)
            var best = -1f; var ax = 0f
            for (i in 0 until n - 1) {
                val ex = xy[i * 2 + 2] - xy[i * 2]; val ey = xy[i * 2 + 3] - xy[i * 2 + 1]
                val l = ex * ex + ey * ey
                if (l > best) { best = l; ax = atan2(ey, ex) }
            }
            if (n == 2 || best < 0f) ax = atan2(xy[xy.size - 1] - xy[1], xy[xy.size - 2] - xy[0])
            return floatArrayOf(cx, cy, ax)
        }

        fun placement(e: ObjEdit, x: Float, y: Float, base: FloatArray): FloatArray {
            // T(x+dx, y+dy, dz) * Rz(rot) * T(-x, -y) * base * S(sx, sy, sz): the stretch in the model's own axes
            val s = Mat4.identity(); s[0] = e.sx; s[5] = e.sy; s[10] = e.sz
            val m = Mat4.mul(Mat4.mul(Mat4.translation(x + e.dx, y + e.dy, e.dz), Mat4.rotZ(e.rot)), Mat4.translation(-x, -y, 0f))
            return Mat4.mul(Mat4.mul(m, base), s)
        }

        fun moved(xy: FloatArray, e: ObjEdit): FloatArray {
            val f = frame(xy)
            val out = FloatArray(xy.size)
            for (i in 0 until xy.size / 2) e.apply(xy[i * 2], xy[i * 2 + 1], f[0], f[1], f[2], out, i * 2)
            return out
        }
    }
}
