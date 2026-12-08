// Claude's side of the room: the requests Claude's MCP tools send (through the room) and this editor answers -
// what someone is looking at, finding and describing objects, editing them, flying Claude's head around, switches.
// Answers are MCP tool contents: text, and pictures of a view when asked.
package editor

import com.blazebaal.venice.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import kotlin.math.*

class Tools(private val app: App) {
    private val scene get() = app.scene
    private val cat get() = app.catalog
    private val session get() = app.session

    fun handle(method: String, p: JSONObject): JSONArray = when (method) {
        "view" -> view(p)
        "find" -> find(p)
        "object" -> obj(p)
        "edit" -> edit(p)
        "goto" -> goto(p)
        "point" -> point(p)
        "layers" -> layers(p)
        "pick" -> pick(p)
        "draft" -> draft()
        "undo" -> text(if (session.undo("Claude")) "Undone." else "Nothing to undo.")
        "redo" -> text(if (session.redo("Claude")) "Redone." else "Nothing to redo.")
        else -> text("Unknown request '$method'.")
    }

    private fun text(s: String) = JSONArray().put(JSONObject().put("type", "text").put("text", s))

    // ---------------------------------------------------------------- whose eyes
    /** the pose of a participant: "user" (the person at this editor, default), "claude", or a name */
    private fun poseOf(who: String?): Pair<String, FloatArray>? {
        val w = (who ?: "user").lowercase()
        if (w == "claude") return app.claude.pose.takeIf { !it[0].isNaN() }?.let { Pair("Claude", it.copyOf()) }
        if (w == "user" || w == "me" || w == app.myName.lowercase()) return Pair(app.myName, floatArrayOf(app.cam.x, app.cam.y, app.cam.z, app.cam.yaw, app.cam.pitch))
        val pr = app.peers.values.firstOrNull { it.name.equals(who, true) } ?: return null
        return Pair(pr.name, pr.pose.copyOf())
    }

    private fun compass(yaw: Float): String {
        // map x east, y north: yaw 0 = east
        val d = ((90.0 - Math.toDegrees(yaw.toDouble())) % 360 + 360) % 360
        val names = arrayOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")
        return names[((d + 22.5) / 45).toInt() % 8] + " (${d.roundToInt()}°)"
    }

    fun describe(o: Obj, fromX: Float = app.cam.x, fromY: Float = app.cam.y): String {
        val sb = StringBuilder()
        sb.append("${o.id} · ${o.type}")
        if (o.name.isNotBlank()) sb.append(" \"${o.name}\"")
        if (o.type == "building") sb.append(" · kind ${o.sub} · ${"%.1f".format(o.z1 - o.z0)} m tall · footprint ${"%.0f".format(area(o.outline))} m²")
        if (o.width > 0f) sb.append(" · ${"%.1f".format(o.width)} m wide")
        sb.append(" · centre (${o.cx.roundToInt()}, ${o.cy.roundToInt()}) · ${hypot(o.cx - fromX, o.cy - fromY).roundToInt()} m away")
        val e = session.draft.get(o.id)
        if (e != null) sb.append(" · EDITED")
        return sb.toString()
    }
    private fun area(p: FloatArray): Float { var a = 0f; val n = p.size / 2; for (i in 0 until n) { val j = (i + 1) % n; a += p[i * 2] * p[j * 2 + 1] - p[j * 2] * p[i * 2 + 1] }; return abs(a) / 2 }

    /** what someone sees: where they are, what is in the middle of their view, what else is in view (and a picture) */
    private fun view(p: JSONObject): JSONArray {
        val (who, pose) = poseOf(p.optString("who", "user")) ?: return text("Nobody called '${p.optString("who")}' is in the room.")
        val out = JSONArray()
        val cam = Camera(pose[0], pose[1], pose[2], pose[3], pose[4]).also { it.fov = app.cam.fov }
        val w = scene.width; val h = scene.height
        // centre object and visible ones: picked from that pose
        val shot = app.renderView(cam, if (p.optBoolean("image", true)) p.optInt("width", 1100) else 0)
        val sb = StringBuilder()
        sb.append("$who is at (${pose[0].roundToInt()}, ${pose[1].roundToInt()}), ${pose[2].roundToInt()} m up, facing ${compass(pose[3])}, looking ${if (pose[4] < -0.15f) "down ${(-Math.toDegrees(pose[4].toDouble())).roundToInt()}°" else if (pose[4] > 0.15f) "up" else "level"}.\n")
        val centre = shot.centre
        if (centre != null) cat.objs[centre]?.let { sb.append("In the middle of the view: ${describe(it, pose[0], pose[1])}\n") } else sb.append("In the middle of the view: sky or open water.\n")
        val sel = if (who == app.myName) app.selection else app.peers.values.firstOrNull { it.name == who }?.selection
        sel?.let { s -> cat.objs[s]?.let { sb.append("Selected: ${describe(it, pose[0], pose[1])}\n") } }
        if (shot.visible.isNotEmpty()) {
            sb.append("Also in view (screen position, then the object):\n")
            for ((pos, o) in shot.visible.take(p.optInt("limit", 14))) sb.append("- $pos: ${describe(o, pose[0], pose[1])}\n")
        }
        out.put(JSONObject().put("type", "text").put("text", sb.toString()))
        shot.png?.let { out.put(JSONObject().put("type", "image").put("mimeType", "image/jpeg").put("data", Base64.getEncoder().encodeToString(it))) }
        return out
    }

    /** what is at a point of someone's view (fractions 0..1 from the top-left), e.g. "the building on the left" */
    private fun pick(p: JSONObject): JSONArray {
        val (who, pose) = poseOf(p.optString("who", "user")) ?: return text("No such participant.")
        val cam = Camera(pose[0], pose[1], pose[2], pose[3], pose[4]).also { it.fov = app.cam.fov }
        val id = app.pickFrom(cam, p.optDouble("x", 0.5).toFloat(), p.optDouble("y", 0.5).toFloat()) ?: return text("Nothing there in $who's view (sky or water).")
        val o = cat.objs[id] ?: return text("$id (not loaded)")
        return text(describe(o, pose[0], pose[1]))
    }

    private fun find(p: JSONObject): JSONArray {
        var x = p.optDouble("x", Double.NaN).toFloat(); var y = p.optDouble("y", Double.NaN).toFloat()
        p.optString("near_id", "").takeIf { it.isNotBlank() }?.let { cat.objs[it]?.let { o -> x = o.cx; y = o.cy } }
        if (x.isNaN()) { val pose = poseOf(p.optString("who", "user"))?.second; x = pose?.get(0) ?: app.cam.x; y = pose?.get(1) ?: app.cam.y }
        val r = p.optDouble("radius", 120.0).toFloat()
        val list = cat.near(x, y, r, p.optString("type", "").ifBlank { null }, p.optString("name", "").ifBlank { null })
        if (list.isEmpty()) return text("Nothing like that within ${r.roundToInt()} m of (${x.roundToInt()}, ${y.roundToInt()}). Only the area around the editor's camera is loaded; fly closer (goto) to search elsewhere.")
        val sb = StringBuilder("${list.size} found within ${r.roundToInt()} m of (${x.roundToInt()}, ${y.roundToInt()}), nearest first:\n")
        for (o in list.take(p.optInt("limit", 25))) sb.append("- ${describe(o, x, y)}\n")
        return text(sb.toString())
    }

    private fun obj(p: JSONObject): JSONArray {
        val id = p.optString("id"); val o = cat.objs[id] ?: return text("No loaded object '$id'.")
        val sb = StringBuilder(describe(o)).append('\n')
        sb.append("Height: ground ${"%.1f".format(o.z0)} m to top ${"%.1f".format(o.z1)} m. Box: x ${o.minX.roundToInt()}..${o.maxX.roundToInt()}, y ${o.minY.roundToInt()}..${o.maxY.roundToInt()}.\n")
        session.draft.get(id)?.let { e -> sb.append("Edit: moved (${"%.1f".format(e.dx)}, ${"%.1f".format(e.dy)}, ${"%.1f".format(e.dz)}) m, turned ${"%.0f".format(Math.toDegrees(e.rot.toDouble()))}°, stretched ${e.sx}/${e.sy}/${e.sz}" + (if (e.deleted) ", REMOVED" else "") + (if (e.props.isNotEmpty()) ", props ${e.props}" else "") + (e.from?.let { ", copy of $it" } ?: "") + "\n") }
        val hits = cat.collisions(o)
        sb.append(if (hits.isEmpty()) "Collisions: none.\n" else "Collisions with: ${hits.joinToString { h -> cat.objs[h]?.let { "${it.id} (${it.type})" } ?: h }}\n")
        if (o.type == "building" || o.type == "landmark") sb.append("Over water: ${(cat.waterShare(o) * 100).roundToInt()} % of the footprint.\n")
        sb.append("Editable: move/turn/stretch, remove" + (if (session.tileOf(id) != null || id.startsWith("n:")) ", copy" else "") + (if (o.type == "building") ", properties height / kind (a number) / seed (changes facade colours and windows) / style (architecture 0 house, 1 gothic, 2 renaissance, 3 baroque, 4 19th century) / wall (0 plaster, 1 peeling plaster, 2 brick, 3 Istrian stone) / roof (0 hipped, 1 gabled, 2 flat)" else "") + (if (o.type == "bridge" || o.type == "pier") ", width, steps (1/0)" else "") + (if (o.type == "pier") ", extend (metres added to its far end, negative shortens), sections (new pieces built on from the end: \"len:turnDeg,len:turnDeg\", turn counter-clockwise from the piece before)" else "") + (if (o.type == "pontoon") ", build in code with props build (cabin | canopy | deck; set it on an ACTV stop to replace the baked model, remove it to go back) / floating (1|0) / len / width / height / open (cabin: open end, m) / roof / fascia / cabin / posts (#rrggbb) / deck (wood|steel|stone) / booth (1|0) / railing (1|0) / signs (1|0); duplicate puts up a new structure (ss:) next to it" else "") + (if (o.type == "moored boat") ", property variant (boat model number 0..${(scene.moored?.catalog?.variants?.size ?: 1) - 1}); stretching has no effect" else "") + ".")
        return text(sb.toString().replace("\${KINDS}", "15"))
    }

    private fun edit(p: JSONObject): JSONArray {
        val id = p.optString("id"); val op = p.optString("op")
        if (cat.objs[id] == null && session.draft.get(id) == null) return text("No loaded object '$id' (fly near it first).")
        val by = "Claude"
        when (op) {
            "move_by" -> session.moveBy(id, p.optDouble("dx", 0.0).toFloat(), p.optDouble("dy", 0.0).toFloat(), p.optDouble("dz", 0.0).toFloat(), by)
            "move_to" -> { val o = cat.objs[id] ?: return text("not loaded"); session.moveBy(id, p.optDouble("x", o.cx.toDouble()).toFloat() - o.cx, p.optDouble("y", o.cy.toDouble()).toFloat() - o.cy, 0f, by) }
            "rotate_by" -> session.rotateBy(id, Math.toRadians(p.optDouble("degrees", 0.0)).toFloat(), by)
            "scale_by" -> session.scaleBy(id, p.optDouble("along", 1.0).toFloat(), p.optDouble("across", 1.0).toFloat(), p.optDouble("height", 1.0).toFloat(), by)
            "set" -> {
                val props = p.optJSONObject("props") ?: return text("'set' needs props, e.g. {\"height\": \"18\"}")
                for (k in props.keys()) session.setProp(id, k, props.optString(k).ifBlank { null }, by)
            }
            "delete" -> session.delete(id, by)
            "restore" -> session.restore(id, by)
            "duplicate" -> { val n = session.duplicate(id, by, p.optDouble("offset", 6.0).toFloat()) ?: return text("This kind of object can't be copied yet (map buildings, points, bridges, piers, moored boats and stops can)."); return text("Copied as $n (6 m east of the original; move it with move_by).") }
            else -> return text("Unknown op '$op'. Use move_by, move_to, rotate_by, scale_by, set, delete, restore, duplicate.")
        }
        app.pointAt(listOf(id))
        return text("Done: ${session.log.lastOrNull() ?: op}. The change is in the draft (not in the game until approved).")
    }

    /** Claude's head flies somewhere: to an object, to a participant's side, or to coordinates */
    private fun goto(p: JSONObject): JSONArray {
        val c = app.claude
        val target: FloatArray
        val id = p.optString("id", "")
        val follow = p.optString("follow", "")
        if (id.isNotBlank()) {
            val o = cat.objs[id] ?: return text("No loaded object '$id'.")
            val from = Camera(if (c.pose[0].isNaN()) app.cam.x else c.pose[0], if (c.pose[0].isNaN()) app.cam.y else c.pose[1], 0f)
            target = from.poseLookingAt(o.cx, o.cy, o.cz, max(18f, o.size * 1.6f))
        } else if (follow.isNotBlank()) {
            val (_, pose) = poseOf(follow) ?: return text("No such participant.")
            // just beside them, looking the same way
            val sx = -sin(pose[3]) * 3f; val sy = cos(pose[3]) * 3f
            target = floatArrayOf(pose[0] + sx, pose[1] + sy, pose[2] + 0.5f, pose[3], pose[4])
        } else {
            target = floatArrayOf(p.optDouble("x", app.cam.x.toDouble()).toFloat(), p.optDouble("y", app.cam.y.toDouble()).toFloat(), p.optDouble("z", 60.0).toFloat(),
                Math.toRadians(90.0 - p.optDouble("heading", 0.0)).toFloat(), Math.toRadians(p.optDouble("pitch", -30.0)).toFloat())
        }
        app.moveClaude(target)
        return text("Claude's head is flying to (${target[0].roundToInt()}, ${target[1].roundToInt()}, ${target[2].roundToInt()} m), facing ${compass(target[3])}.")
    }

    private fun point(p: JSONObject): JSONArray {
        val ids = p.optJSONArray("ids")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: listOfNotNull(p.optString("id").ifBlank { null })
        app.pointAt(ids)
        return text(if (ids.isEmpty()) "Pointing cleared." else "Highlighted in orange for everyone: ${ids.joinToString()}.")
    }

    private fun layers(p: JSONObject): JSONArray {
        val set = p.optJSONObject("set")
        if (set != null) for (k in set.keys()) {
            val v = set.optBoolean(k)
            when (k.lowercase()) {
                "sky" -> Layers.sky = v; "ground" -> Layers.ground = v; "buildings" -> Layers.buildings = v; "details" -> Layers.details = v
                "vegetation" -> Layers.vegetation = v; "landmarks" -> Layers.landmarks = v; "bridges" -> Layers.bridges = v; "pontoons", "stops" -> Layers.stops = v
                "waterbuses", "vaporetti" -> Layers.waterbuses = v; "moored", "moored boats" -> Layers.moored = v; "water" -> Layers.water = v
                "textures" -> Layers.textures = v; "fog" -> Layers.fog = v
            }
        }
        if (p.has("overlay")) { val o = p.optString("overlay"); Layers.overlay = Layers.overlayNames.indexOfFirst { it.equals(o, true) }.takeIf { it >= 0 } ?: o.toIntOrNull() ?: Layers.overlay }
        if (p.has("hour")) Layers.hour = p.optDouble("hour", 15.0).toFloat().coerceIn(0f, 24f)
        return text("Layers now: sky ${Layers.sky}, ground ${Layers.ground}, buildings ${Layers.buildings}, details ${Layers.details}, vegetation ${Layers.vegetation}, landmarks ${Layers.landmarks}, bridges ${Layers.bridges}, pontoons ${Layers.stops}, waterbuses ${Layers.waterbuses}, moored ${Layers.moored}, water ${Layers.water}, textures ${Layers.textures}, fog ${Layers.fog}; overlay '${Layers.overlayNames[Layers.overlay]}'; hour ${Layers.hour}. (These are the switches on this editor only.)")
    }

    private fun draft(): JSONArray {
        val d = session.draft
        val sb = StringBuilder("Draft: ${d.objects.size} changed objects.\n")
        for (e in d.objects.values.take(80)) sb.append("- ${e.line()}\n")
        if (session.log.isNotEmpty()) { sb.append("Latest changes:\n"); for (l in session.log.takeLast(15)) sb.append("- $l\n") }
        return text(sb.toString())
    }
}
