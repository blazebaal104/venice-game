// The draft of map edits being made together: every change (yours, Claude's, anyone's in the room) goes through
// here, is undoable, re-meshes what it touches and is sent to the room.
package editor

import com.blazebaal.venice.core.*
import kotlin.math.*

class Session(private val scene: Scene) {
    val draft get() = scene.edits
    private class Change(val id: String, val before: ObjEdit?, val after: ObjEdit?, val by: String)
    private val undo = ArrayList<Change>(); private val redo = ArrayList<Change>()
    /** the room: a change made here, to send (line or removal) */
    var send: ((ObjEdit?, String) -> Unit)? = null
    /** recent changes, newest last: who did what (shown in the Draft panel) */
    val log = ArrayList<String>()

    fun current(id: String): ObjEdit = draft.get(id)?.copy() ?: ObjEdit(id)

    /** change made here: kept for undo, applied, sent */
    fun commit(after: ObjEdit, by: String, what: String) {
        if (after.id.startsWith("vb:")) return          // water buses follow the timetable: nothing to edit

        val before = draft.get(after.id)?.copy()
        undo.add(Change(after.id, before, after.copy(), by)); redo.clear()
        if (undo.size > 300) undo.removeAt(0)
        apply(after)
        note("$by: $what")
        send?.invoke(after, after.id)
    }
    private fun removeCommit(id: String, by: String, what: String) {
        val before = draft.get(id)?.copy() ?: return
        undo.add(Change(id, before, null, by)); redo.clear()
        applyRemove(id)
        note("$by: $what")
        send?.invoke(null, id)
    }
    fun note(s: String) { log.add(s); if (log.size > 200) log.removeAt(0) }

    /** a change from the room (already decided elsewhere): applied, not sent back */
    fun apply(e: ObjEdit) { draft.set(e.copy()); refresh(e.id, e.from) }
    fun applyRemove(id: String) { val from = draft.get(id)?.from; draft.remove(id); refresh(id, from) }
    /** the whole draft replaced (joining a room) */
    fun load(text: String) {
        val old = draft.objects.values.map { Pair(it.id, it.from) }
        draft.replaceAll(MapEdits.parse(text))
        for ((id, from) in old) refresh(id, from)
        for (e in draft.objects.values) refresh(e.id, e.from)
    }

    fun undo(by: String): Boolean {
        val c = undo.removeLastOrNull() ?: return false
        redo.add(c)
        if (c.before == null) { applyRemove(c.id); send?.invoke(null, c.id) } else { apply(c.before); send?.invoke(c.before, c.id) }
        note("$by: undo"); return true
    }
    fun redo(by: String): Boolean {
        val c = redo.removeLastOrNull() ?: return false
        undo.add(c)
        if (c.after == null) { applyRemove(c.id); send?.invoke(null, c.id) } else { apply(c.after); send?.invoke(c.after, c.id) }
        note("$by: redo"); return true
    }
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    // ---------------------------------------------------------------- what an id touches
    private val tileRe = Regex("^(b|p|br|pi|pp|mb):(-?\\d+):(-?\\d+):(\\d+|\\d+_\\d+)$")
    fun tileOf(id: String, from: String? = null): Pair<Int, Int>? {
        val m = tileRe.find(if (id.startsWith("n:")) (from ?: draft.get(id)?.from ?: return null) else id) ?: return null
        return Pair(m.groupValues[2].toInt(), m.groupValues[3].toInt())
    }
    private fun refresh(id: String, from: String?) {
        // moored boats: laid out again by render/MooredBoats on the edits' new version, no tile to re-mesh
        if (id.startsWith("mb:") || from?.startsWith("mb:") == true) return
        val t = tileOf(id, from)
        if (t != null) scene.retile(t.first, t.second) else scene.replace()
    }

    // ---------------------------------------------------------------- operations (all relative to the original)
    fun moveBy(id: String, dx: Float, dy: Float, dz: Float, by: String) {
        val e = current(id); e.dx += dx; e.dy += dy; e.dz += dz
        commit(e, by, "moved ${label(id)} by ${fmt(hypot(dx, dy))} m" + if (dz != 0f) ", ${fmt(dz)} m up" else "")
    }
    fun rotateBy(id: String, rad: Float, by: String) {
        val e = current(id); e.rot = wrap(e.rot + rad)
        commit(e, by, "turned ${label(id)} by ${fmt(Math.toDegrees(rad.toDouble()).toFloat())}°")
    }
    fun scaleBy(id: String, fx: Float, fy: Float, fz: Float, by: String) {
        val e = current(id); e.sx = (e.sx * fx).coerceIn(0.05f, 20f); e.sy = (e.sy * fy).coerceIn(0.05f, 20f); e.sz = (e.sz * fz).coerceIn(0.05f, 20f)
        commit(e, by, "stretched ${label(id)}")
    }
    fun setProp(id: String, key: String, value: String?, by: String) {
        val e = current(id)
        if (value == null || value.isBlank()) e.props.remove(key) else e.props[key] = value
        commit(e, by, "set $key of ${label(id)} to ${value ?: "original"}")
    }
    /** several properties in one change (null removes one) */
    fun setProps(id: String, props: Map<String, String?>, by: String, what: String) {
        val e = current(id)
        for ((k, v) in props) if (v == null || v.isBlank()) e.props.remove(k) else e.props[k] = v
        commit(e, by, what)
    }
    fun setTransform(id: String, t: ObjEdit, by: String) {
        val e = current(id)
        e.dx = t.dx; e.dy = t.dy; e.dz = t.dz; e.rot = t.rot; e.sx = t.sx; e.sy = t.sy; e.sz = t.sz
        commit(e, by, "placed ${label(id)}")
    }
    fun delete(id: String, by: String) {
        if (id.startsWith("ss:")) { removeCommit(id, by, "took down ${label(id)}"); return }
        if (id.startsWith("n:")) { removeCommit(id, by, "removed the copy ${label(id)}"); return }
        val e = current(id); e.deleted = true
        commit(e, by, "removed ${label(id)}")
    }
    fun restore(id: String, by: String) {
        if (id.startsWith("n:") || id.startsWith("ss:")) return
        if (draft.get(id) == null) return
        removeCommit(id, by, "put ${label(id)} back as it was")
    }
    /** a copy of a map object, `off` metres east; null if this kind can't be copied (hand-built models) */
    fun duplicate(id: String, by: String, off: Float = 6f): String? {
        // a stop: the copy is a new structure (ss:) built from the same props, next to it
        if (id.startsWith("st:") || id.startsWith("ss:")) return putUp(id, by, off)
        val src: ObjEdit
        if (id.startsWith("n:")) src = current(id)
        else { if (tileOf(id) == null) return null; src = current(id).also { it.from = id; it.deleted = false } }
        val nid = "n:" + java.util.UUID.randomUUID().toString().substring(0, 8)
        val c = src.copy(nid); c.dx += off; c.deleted = false
        commit(c, by, "copied ${label(id)}")
        return nid
    }

    /** a new stop / canopy structure where (x, y), facing rot; returns its id */
    fun create(x: Float, y: Float, rot: Float, props: Map<String, String>, by: String): String {
        val e = ObjEdit("ss:" + java.util.UUID.randomUUID().toString().substring(0, 8))
        e.dx = x; e.dy = y; e.rot = rot; e.props.putAll(props)
        commit(e, by, "put up a new ${props["build"] ?: "stop"}")
        return e.id
    }
    private fun putUp(id: String, by: String, off: Float): String? {
        val pl = scene.placed.firstOrNull { it.id == id } ?: return null
        val m = pl.model
        val rot = atan2(m[1], m[0])
        val props = LinkedHashMap(draft.get(id)?.props ?: emptyMap<String, String>())
        if (!StopBuilder.isBuilt(props)) props["build"] = "cabin"
        props.remove("name")
        // along the stop's own length: the copy lies in line with it
        return create(m[12] + cos(rot) * (off + StopBuilder.spec(props).len), m[13] + sin(rot) * (off + StopBuilder.spec(props).len), rot, props, by)
    }

    var labeller: (String) -> String = { it }
    private fun label(id: String) = labeller(id)
    private fun fmt(v: Float) = if (abs(v) >= 10f) "%.0f".format(v) else "%.1f".format(v)
    private fun wrap(a: Float): Float { var r = a; while (r > PI) r -= (2 * PI).toFloat(); while (r < -PI) r += (2 * PI).toFloat(); return r }
}
