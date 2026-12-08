// The editor window: the city from a drone, panels (ImGui), mouse and keyboard, the room (other people and
// Claude, their heads), and the answers to Claude's requests.
package editor

import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.render.*
import imgui.ImColor
import imgui.ImGui
import imgui.flag.ImGuiCond
import imgui.flag.ImGuiWindowFlags
import imgui.gl3.ImGuiImplGl3
import imgui.glfw.ImGuiImplGlfw
import imgui.type.ImInt
import imgui.type.ImString
import org.json.JSONArray
import org.json.JSONObject
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import java.io.File
import java.util.Properties
import kotlin.math.*

class App {
    lateinit var scene: Scene; private set
    lateinit var catalog: Catalog; private set
    lateinit var session: Session; private set
    val cam = Camera()
    var selection: String? = null
    private var pointed: List<String> = emptyList(); private var pointedBy = ""; private var pointedUntil = 0L
    val peers = HashMap<String, Peer>()
    val claude = Peer("claude").also { it.name = "Claude"; it.role = "claude"; it.colour = floatArrayOf(0.85f, 0.47f, 0.34f) }
    private var claudeTarget: FloatArray? = null
    private var net: Net? = null
    private lateinit var tools: Tools
    private var window = 0L
    private val imguiGlfw = ImGuiImplGlfw(); private val imguiGl3 = ImGuiImplGl3()

    // settings (dataDir/settings.properties)
    private val settingsFile = File(dataDir(), "settings.properties")
    private val props = Properties()
    val myName get() = props.getProperty("name", "Elena")
    private var showConnect = false
    private val inServer = ImString(256); private val inRoom = ImString(64); private val inKey = ImString(128); private val inName = ImString(64)

    fun run() {
        try { settingsFile.inputStream().use { props.load(it) } } catch (_: Exception) { }
        check(glfwInit()) { "GLFW failed" }
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 4); glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3)
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE); glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE)
        glfwWindowHint(GLFW_MAXIMIZED, GLFW_TRUE); glfwWindowHint(GLFW_SAMPLES, 0)
        window = glfwCreateWindow(1600, 900, "Venice Map Editor", 0, 0)
        if (window == 0L) error("This computer's graphics driver has no OpenGL 4.3: update the graphics driver.")
        glfwMakeContextCurrent(window); GL.createCapabilities(); glfwSwapInterval(1)
        glfwSetScrollCallback(window) { _, _, dy -> if (!ImGui.getIO().wantCaptureMouse) scroll += dy.toFloat() }
        ImGui.createContext()
        ImGui.getIO().iniFilename = File(dataDir(), "layout.ini").path
        ImGui.styleColorsDark()
        ImGui.getStyle().windowRounding = 6f; ImGui.getStyle().frameRounding = 4f
        imguiGlfw.init(window, true); imguiGl3.init("#version 410 core")

        scene = Scene(android.content.Context(assetRoot(), dataDir()))
        catalog = Catalog(scene)
        session = Session(scene)
        session.labeller = { id -> catalog.objs[id]?.let { o -> if (o.name.isNotBlank()) "${o.type} \"${o.name}\"" else "${o.type} $id" } ?: id }
        tools = Tools(this)
        cam.x = props.getProperty("camX")?.toFloatOrNull() ?: -330f; cam.y = props.getProperty("camY")?.toFloatOrNull() ?: 380f
        cam.z = props.getProperty("camZ")?.toFloatOrNull() ?: 60f; cam.yaw = props.getProperty("camYaw")?.toFloatOrNull() ?: 0.7f
        cam.pitch = props.getProperty("camPitch")?.toFloatOrNull() ?: -0.45f
        showConnect = props.getProperty("key").isNullOrBlank()

        var last = System.nanoTime()
        while (!glfwWindowShouldClose(window)) {
            glfwPollEvents()
            val now = System.nanoTime(); val dt = ((now - last) / 1e9f).coerceIn(0.0001f, 0.1f); last = now
            val wa = IntArray(1); val ha = IntArray(1); glfwGetFramebufferSize(window, wa, ha)
            val w = max(1, wa[0]); val h = max(1, ha[0])
            imguiGlfw.newFrame(); ImGui.newFrame()
            if (!scene.ready) {
                scene.bootStep()
                glViewport(0, 0, w, h); glClearColor(0.06f, 0.07f, 0.1f, 1f); glClear(GL_COLOR_BUFFER_BIT)
                loadingUi(w, h)
                if (scene.ready) { session.send = { e, id -> sendEdit(e, id) }; connect() }
            } else {
                frame(dt, w, h)
            }
            ImGui.render(); imguiGl3.renderDrawData(ImGui.getDrawData())
            autoTest(w, h)
            glfwSwapBuffers(window)
        }
        saveSettings()
        net?.stop()
        imguiGl3.dispose(); imguiGlfw.dispose(); ImGui.destroyContext()
        glfwTerminate()
        System.exit(0)
    }

    // testing on the build machine: VENICE_AUTOTEST=/path.png selects what's in the middle, saves the window, quits
    private var testFrames = 0
    private fun autoTest(w: Int, h: Int) {
        System.getenv("VENICE_LIVESHOT")?.let { if (scene.ready && ++testFrames % 60 == 0) File(it).writeBytes(Shot.png(w, h, 1600)) }
        val out = System.getenv("VENICE_AUTOTEST") ?: return
        if (!scene.ready) return
        testFrames++
        if (testFrames == 100) { selection = catalog.pick(scene.flat, w / 2, h / 2)?.first; Layers.overlay = System.getenv("VENICE_OVERLAY")?.toIntOrNull() ?: 0
            moveClaude(floatArrayOf(cam.x + 40f, cam.y - 10f, cam.z - 15f, cam.yaw + 2.5f, -0.2f), false); claude.saying = "Looking at the Rialto"; claude.sayingUntil = Long.MAX_VALUE
            System.getenv("VENICE_TOOL")?.split(" ;; ")?.forEach { t -> val r = tools.handle(t.substringBefore(' '), JSONObject(t.substringAfter(' ', "{}"))); for (i in 0 until r.length()) { val c = r.getJSONObject(i); if (c.optString("type") == "text") println(c.optString("text")) else println("[image ${c.optString("data").length} b64 chars]") } }
        }
        if (testFrames == 200) { File(out).writeBytes(Shot.png(w, h, 1600)); println("autotest saved; selected $selection"); glfwSetWindowShouldClose(window, true) }
    }

    private fun saveSettings() {
        props.setProperty("camX", cam.x.toString()); props.setProperty("camY", cam.y.toString()); props.setProperty("camZ", cam.z.toString())
        props.setProperty("camYaw", cam.yaw.toString()); props.setProperty("camPitch", cam.pitch.toString())
        try { settingsFile.outputStream().use { props.store(it, "Venice Map Editor") } } catch (_: Exception) { }
    }

    private fun loadingUi(w: Int, h: Int) {
        ImGui.setNextWindowPos(w / 2f - 220f, h / 2f - 50f); ImGui.setNextWindowSize(440f, 100f)
        ImGui.begin("Loading Venice", ImGuiWindowFlags.NoDecoration)
        ImGui.text("Venice Map Editor"); ImGui.text(scene.bootStage)
        ImGui.progressBar(scene.bootProgress)
        ImGui.end()
    }

    // ---------------------------------------------------------------- the room
    private fun connect() {
        net?.stop(); net = null
        val key = props.getProperty("key") ?: return
        val n = Net(props.getProperty("server", DEFAULT_SERVER), props.getProperty("room", "venice"), key, myName)
        net = n; n.start()
    }
    private fun sendEdit(e: ObjEdit?, id: String) {
        val o = JSONObject().put("t", "edit").put("what", session.log.lastOrNull()?.substringAfter(": ") ?: "an edit")
        if (e == null || (e.id.startsWith("n:") && e.deleted)) o.put("remove", id) else o.put("line", e.line())
        net?.send(o)
    }
    fun pointAt(ids: List<String>, by: String = "Claude", send: Boolean = true) {
        pointed = ids; pointedBy = by; pointedUntil = System.currentTimeMillis() + 60_000
        if (send) net?.send(JSONObject().put("t", "point").put("ids", JSONArray(ids)).put("by", by))
    }
    fun moveClaude(target: FloatArray, send: Boolean = true) {
        claudeTarget = target.copyOf()
        if (claude.pose[0].isNaN()) { val start = floatArrayOf(cam.x + 30f, cam.y, cam.z + 20f, cam.yaw, cam.pitch); start.copyInto(claude.pose); start.copyInto(claude.shown) }
        if (send) net?.send(JSONObject().put("t", "claude_pose").put("pose", JSONArray(target.toList())))
    }

    private var poseClock = 0f
    private fun pumpNet(dt: Float) {
        val n = net ?: return
        while (true) {
            val m = n.inbox.poll() ?: break
            when (m.optString("t")) {
                "welcome" -> {
                    m.optJSONObject("state")?.let { st ->
                        session.load(st.optString("edits", ""))
                        st.optJSONArray("claude")?.let { a -> if (a.length() == 5) moveClaude(FloatArray(5) { a.getDouble(it).toFloat() }, false) }
                        approvedInfo = st.optString("approved", "")
                    }
                    m.optJSONArray("peers")?.let { a -> for (i in 0 until a.length()) peer(a.getJSONObject(i)) }
                    session.note("joined the room '${props.getProperty("room", "venice")}'")
                }
                "peer" -> peer(m)
                "left" -> peers.remove(m.optString("id"))?.let { session.note("${it.name} left") }
                "edit" -> {
                    if (m.optString("from") == n.myId) continue
                    val line = m.optString("line", "")
                    if (line.isNotBlank()) ObjEdit.parse(line)?.let { session.apply(it) } else session.applyRemove(m.optString("remove"))
                    session.note("${m.optString("by", "someone")}: ${m.optString("what", "an edit")}")
                }
                "edits" -> session.load(m.optString("edits", ""))
                "claude_pose" -> m.optJSONArray("pose")?.let { a -> if (a.length() == 5) moveClaude(FloatArray(5) { a.getDouble(it).toFloat() }, false) }
                "point" -> { val a = m.optJSONArray("ids"); pointAt(if (a == null) emptyList() else (0 until a.length()).map { a.getString(it) }, m.optString("by", "Claude"), false) }
                "say" -> { claude.saying = m.optString("text"); claude.sayingUntil = System.currentTimeMillis() + 12_000; session.note("Claude: ${claude.saying}") }
                "approved" -> { approvedInfo = m.optString("info"); session.note("Draft approved: $approvedInfo") }
                "rpc" -> {
                    val res = try { tools.handle(m.optString("method"), m.optJSONObject("params") ?: JSONObject()) }
                    catch (e: Throwable) { e.printStackTrace(); JSONArray().put(JSONObject().put("type", "text").put("text", "The editor failed: ${e.javaClass.simpleName} ${e.message}")) }
                    n.send(JSONObject().put("t", "rpc_result").put("id", m.optString("id")).put("content", res))
                }
            }
        }
        poseClock -= dt
        if (poseClock <= 0f) {
            poseClock = 0.1f
            n.send(JSONObject().put("t", "pose").put("pose", JSONArray(listOf(cam.x, cam.y, cam.z, cam.yaw, cam.pitch))).put("sel", selection ?: JSONObject.NULL))
        }
    }
    private var approvedInfo = ""
    private fun peer(o: JSONObject) {
        val id = o.optString("id"); if (id.isBlank() || id == net?.myId) return
        val p = peers.getOrPut(id) { Peer(id).also { session.note("${o.optString("name", "someone")} joined") } }
        p.name = o.optString("name", p.name); p.role = o.optString("role", p.role)
        o.optJSONArray("colour")?.let { a -> p.colour = FloatArray(3) { a.getDouble(it).toFloat() } }
        o.optJSONArray("pose")?.let { a -> if (a.length() == 5) for (i in 0 until 5) p.pose[i] = a.getDouble(i).toFloat() }
        p.selection = o.optString("sel", "").ifBlank { null }
        p.lastSeen = System.currentTimeMillis()
    }

    // ---------------------------------------------------------------- one frame
    private var scroll = 0f
    private var speed = 40f
    private var lastMx = 0.0; private var lastMy = 0.0
    private var looking = false
    private var drag: Drag? = null
    private class Drag(val id: String, val mode: Char, val pivotX: Float, val pivotY: Float, val z: Float, val startX: Float, val startY: Float, val startMx: Double) {
        var dx = 0f; var dy = 0f; var rot = 0f; var scale = 1f
    }
    private var hover: String? = null
    private var fps = 0f
    private var collisions: List<String> = emptyList(); private var collisionsFor = ""

    private fun frame(dt: Float, w: Int, h: Int) {
        fps += (1f / dt - fps) * 0.05f
        pumpNet(dt)
        input(dt, w, h)
        cam.stepFlight(dt)
        if (followBus) selection?.let { catalog.busOf(it) }?.let { b ->
            // behind and above the boat, looking along its heading
            cam.x = b.px - cos(b.h) * 45f; cam.y = b.py - sin(b.h) * 45f; cam.z = 22f; cam.yaw = b.h; cam.pitch = -0.38f; cam.flyTo = null
        }
        animateClaude(dt)
        catalog.sync()
        if (selection != collisionsFor) { collisionsFor = selection ?: ""; collisions = selection?.let { s -> catalog.objs[s]?.let { catalog.collisions(it) } } ?: emptyList() }
        scene.frame(dt, cam, w, h) { overlays() }
        heads(w, h)
        ui(w, h)
    }

    private fun overlays() {
        catalog.drawOverlay(scene.flat, session.draft)
        if (System.currentTimeMillis() < pointedUntil && pointed.isNotEmpty()) catalog.drawHighlight(scene.flat, pointed, floatArrayOf(1f, 0.55f, 0.2f, 0.55f))
        if (collisions.isNotEmpty()) catalog.drawHighlight(scene.flat, collisions, floatArrayOf(1f, 0.15f, 0.1f, 0.45f))
        for (p in peers.values) p.selection?.let { if (it != selection) catalog.drawHighlight(scene.flat, listOf(it), floatArrayOf(p.colour[0], p.colour[1], p.colour[2], 0.35f)) }
        selection?.let { s ->
            val d = drag
            val model = if (d != null && d.id == s) ghost(d) else scene.ident
            catalog.drawHighlight(scene.flat, listOf(s), floatArrayOf(0.25f, 0.85f, 1f, 0.45f), model)
        }
        hover?.let { if (it != selection && drag == null) catalog.drawHighlight(scene.flat, listOf(it), floatArrayOf(1f, 1f, 1f, 0.12f)) }
        // a water bus selected: its whole route for today's trip, and its stops
        selection?.let { s -> catalog.busOf(s) }?.let { b ->
            val now = System.currentTimeMillis()
            if (routeFor != b.id || now - routeAt > 2000) { routeFor = b.id; routeAt = now; route = scene.live?.routeOf(b) }
            route?.let { r -> catalog.drawRoute(scene.flat, r.first, r.second, floatArrayOf(1f, 0.78f, 0.1f, 0.85f)) }
        }
        drawHeadMeshes()
    }
    private var routeFor = ""; private var routeAt = 0L
    private var route: Pair<FloatArray, FloatArray>? = null
    /** the camera rides along with the selected water bus */
    private var followBus = false
    private fun ghost(d: Drag): FloatArray {
        val s = Mat4.identity(); s[0] = d.scale; s[5] = d.scale; s[10] = d.scale
        return Mat4.mul(Mat4.mul(Mat4.mul(Mat4.translation(d.pivotX + d.dx, d.pivotY + d.dy, 0f), Mat4.rotZ(d.rot)), s), Mat4.translation(-d.pivotX, -d.pivotY, 0f))
    }

    // ---------------------------------------------------------------- input
    private fun key(k: Int) = glfwGetKey(window, k) == GLFW_PRESS
    private val pressed = HashSet<Int>()
    private fun once(k: Int): Boolean { val d = key(k); val was = pressed.contains(k); if (d) pressed.add(k) else pressed.remove(k); return d && !was }

    private fun input(dt: Float, w: Int, h: Int) {
        val io = ImGui.getIO()
        val mx = DoubleArray(1); val my = DoubleArray(1); glfwGetCursorPos(window, mx, my)
        // window coords -> framebuffer pixels (high-DPI screens)
        val ww = IntArray(1); val wh = IntArray(1); glfwGetWindowSize(window, ww, wh)
        val kx = w.toDouble() / max(1, ww[0]); val ky = h.toDouble() / max(1, wh[0])
        val px = mx[0] * kx; val py = my[0] * ky
        val rmb = glfwGetMouseButton(window, GLFW_MOUSE_BUTTON_RIGHT) == GLFW_PRESS
        val lmb = glfwGetMouseButton(window, GLFW_MOUSE_BUTTON_LEFT) == GLFW_PRESS
        // look around: right button held
        if (rmb && (looking || !io.wantCaptureMouse)) {
            if (!looking) { looking = true; glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_DISABLED) }
            else { cam.yaw -= ((mx[0] - lastMx) * 0.0032).toFloat(); cam.pitch = (cam.pitch - ((my[0] - lastMy) * 0.0032).toFloat()).coerceIn(-1.55f, 1.55f) }
            cam.flyTo = null
        } else if (looking) { looking = false; glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_NORMAL) }
        lastMx = mx[0]; lastMy = my[0]
        if (!io.wantCaptureKeyboard) {
            val ctrl = key(GLFW_KEY_LEFT_CONTROL) || key(GLFW_KEY_RIGHT_CONTROL)
            if (!ctrl) {
                val f = cam.forward(); val fx = cos(cam.yaw); val fy = sin(cam.yaw)
                var v = speed * (if (key(GLFW_KEY_LEFT_SHIFT)) 4f else 1f) * (if (key(GLFW_KEY_LEFT_ALT)) 0.2f else 1f) * dt
                var moved = false
                if (key(GLFW_KEY_W)) { cam.x += f[0] * v; cam.y += f[1] * v; cam.z += f[2] * v; moved = true }
                if (key(GLFW_KEY_S) && drag == null) { cam.x -= f[0] * v; cam.y -= f[1] * v; cam.z -= f[2] * v; moved = true }
                if (key(GLFW_KEY_A)) { cam.x -= fy * v; cam.y += fx * v; moved = true }
                if (key(GLFW_KEY_D)) { cam.x += fy * v; cam.y -= fx * v; moved = true }
                if (key(GLFW_KEY_E) || key(GLFW_KEY_SPACE)) { cam.z += v; moved = true }
                if (key(GLFW_KEY_Q) || key(GLFW_KEY_C)) { cam.z = max(0.5f, cam.z - v); moved = true }
                if (moved) cam.flyTo = null
                if (once(GLFW_KEY_F)) selection?.let { focus(it) }
                if (once(GLFW_KEY_DELETE) || once(GLFW_KEY_BACKSPACE)) selection?.let { session.delete(it, myName); selection = null }
                if (once(GLFW_KEY_ESCAPE)) { selection = null; drag = null }
                if (once(GLFW_KEY_H)) showUi = !showUi
            } else {
                if (once(GLFW_KEY_Z)) session.undo(myName)
                if (once(GLFW_KEY_Y)) session.redo(myName)
                if (once(GLFW_KEY_D)) selection?.let { s -> session.duplicate(s, myName)?.let { selection = it } }
            }
        }
        if (scroll != 0f) { speed = (speed * (1f + scroll * 0.15f)).coerceIn(2f, 600f); scroll = 0f }
        // selection and moving things: left button
        val overUi = io.wantCaptureMouse
        if (!lmb && drag != null) finishDrag()
        if (lmb && !overUi && !looking) {
            if (drag == null && !leftWasDown) {
                val hit = catalog.pick(scene.flat, px.toInt().coerceIn(0, w - 1), py.toInt().coerceIn(0, h - 1))?.first
                val sel = selection
                val mode = when { key(GLFW_KEY_R) -> 'r'; key(GLFW_KEY_T) -> 's'; else -> 'g' }
                if (hit != null && hit == sel && !hit.startsWith("vb:")) {
                    val o = catalog.objs[hit]
                    if (o != null) {
                        val g = groundPoint(px, py, o.z0, w, h)
                        drag = Drag(hit, mode, o.cx, o.cy, o.z0, g?.get(0) ?: o.cx, g?.get(1) ?: o.cy, px)
                    }
                } else selection = hit
            } else drag?.let { d ->
                when (d.mode) {
                    'g' -> groundPoint(px, py, d.z, w, h)?.let { g -> d.dx = g[0] - d.startX; d.dy = g[1] - d.startY }
                    'r' -> d.rot = ((px - d.startMx) * 0.008).toFloat()
                    's' -> d.scale = exp(((px - d.startMx) * 0.004).toFloat()).coerceIn(0.1f, 10f)
                }
            }
        } else if (!overUi && !looking && !lmb) {
            // hover highlight, a few times a second
            // only when the mouse has moved (the id pass redraws the whole city)
            hoverClock -= dt
            if (hoverClock <= 0f && (abs(px - hoverX) + abs(py - hoverY) > 2.0)) {
                hoverClock = 0.1f; hoverX = px; hoverY = py
                hover = catalog.pick(scene.flat, px.toInt().coerceIn(0, w - 1), py.toInt().coerceIn(0, h - 1))?.first
            }
        }
        leftWasDown = lmb
    }
    private var leftWasDown = false
    private var hoverClock = 0f; private var hoverX = -1.0; private var hoverY = -1.0

    private fun finishDrag() {
        val d = drag ?: return; drag = null
        when (d.mode) {
            'g' -> if (hypot(d.dx, d.dy) > 0.05f) session.moveBy(d.id, d.dx, d.dy, 0f, myName)
            'r' -> if (abs(d.rot) > 0.002f) session.rotateBy(d.id, d.rot, myName)
            's' -> if (abs(d.scale - 1f) > 0.005f) session.scaleBy(d.id, d.scale, d.scale, d.scale, myName)
        }
        collisionsFor = ""
    }

    /** where the mouse ray meets the horizontal plane at height z */
    private fun groundPoint(px: Double, py: Double, z: Float, w: Int, h: Int): FloatArray? {
        val inv = Mat4.invert(scene.vp)
        val nx = (px / w * 2 - 1).toFloat(); val ny = (1 - py / h * 2).toFloat()
        fun un(zc: Float): FloatArray { val v = floatArrayOf(nx, ny, zc, 1f); val o = FloatArray(4); for (i in 0..3) o[i] = inv[i] * v[0] + inv[4 + i] * v[1] + inv[8 + i] * v[2] + inv[12 + i] * v[3]; return floatArrayOf(o[0] / o[3], o[1] / o[3], o[2] / o[3]) }
        val a = un(-1f); val b = un(1f)
        val dz = b[2] - a[2]; if (abs(dz) < 1e-6f) return null
        val t = (z - a[2]) / dz; if (t < 0) return null
        return floatArrayOf(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)
    }

    fun focus(id: String) {
        val o = catalog.objs[id] ?: return
        cam.flyTo = cam.poseLookingAt(o.cx, o.cy, o.cz, max(25f, o.size * 1.8f))
    }

    // ---------------------------------------------------------------- Claude's views (requests from the room)
    class ViewShot(val png: ByteArray?, val centre: String?, val visible: List<Pair<String, Obj>>)

    /** draws the city from `c` (someone's eyes) into the window's back buffer, reads it, and puts the window back */
    fun renderView(c: Camera, imageWidth: Int): ViewShot {
        val w = scene.width; val h = scene.height
        // the area around that view may not be loaded yet: let the streamer catch up for up to ~3 s
        var tries = 0
        do { scene.frame(0f, c, w, h) { }; tries++; if (tries > 1) Thread.sleep(30) } while (scene.streamer.pendingCount() > 0 && tries < 90)
        catalog.sync()
        scene.frame(0f, c, w, h) { catalog.drawOverlay(scene.flat, session.draft); if (pointed.isNotEmpty()) catalog.drawHighlight(scene.flat, pointed, floatArrayOf(1f, 0.55f, 0.2f, 0.5f)); drawHeadMeshes() }
        val png = if (imageWidth > 0) crosshairPng(w, h, imageWidth) else null
        val centre = catalog.pick(scene.flat, w / 2, h / 2)?.first
        // what else is in view: objects whose centre projects inside the picture, nearest the middle first
        val vis = ArrayList<Triple<Float, String, Obj>>()
        for (o in catalog.objs.values) {
            val d = hypot(o.cx - c.x, o.cy - c.y); if (d > 600f) continue
            val p = project(o.cx, o.cy, o.cz, w, h) ?: continue
            if (p[0] < 0 || p[0] > w || p[1] < 0 || p[1] > h) continue
            if (o.type != "building" && o.type != "landmark" && o.type != "hand-built bridge" && o.type != "bridge" && o.type != "pontoon" && d > 120f) continue
            if (o.type == "building" && o.size < 6f && d > 80f) continue
            val horiz = if (p[0] < w * 0.33f) "left" else if (p[0] > w * 0.66f) "right" else "centre"
            val vert = if (p[1] < h * 0.33f) "top" else if (p[1] > h * 0.66f) "bottom" else "middle"
            val score = hypot(p[0] - w / 2f, p[1] - h / 2f) / w + d / 400f
            vis.add(Triple(score, "$vert $horiz", o))
        }
        vis.sortBy { it.first }
        // the window's own view again next frame
        return ViewShot(png, centre, vis.filter { it.third.id != centre }.map { Pair(it.second, it.third) })
    }
    fun pickFrom(c: Camera, fx: Float, fy: Float): String? {
        val w = scene.width; val h = scene.height
        scene.frame(0f, c, w, h) { }
        catalog.sync()
        return catalog.pick(scene.flat, (fx * w).toInt().coerceIn(0, w - 1), (fy * h).toInt().coerceIn(0, h - 1))?.first
    }
    private fun crosshairPng(w: Int, h: Int, maxW: Int): ByteArray {
        // a small cross in the middle so the picture shows exactly what "the middle of the view" is
        glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, w, h)
        glEnable(GL_SCISSOR_TEST)
        glClearColor(1f, 0.55f, 0.2f, 1f)
        glScissor(w / 2 - 12, h / 2 - 1, 24, 3); glClear(GL_COLOR_BUFFER_BIT)
        glScissor(w / 2 - 1, h / 2 - 12, 3, 24); glClear(GL_COLOR_BUFFER_BIT)
        glDisable(GL_SCISSOR_TEST)
        return Shot.jpeg(w, h, maxW)
    }
    private fun project(x: Float, y: Float, z: Float, w: Int, h: Int): FloatArray? {
        val m = scene.vp
        val cx = m[0] * x + m[4] * y + m[8] * z + m[12]; val cy = m[1] * x + m[5] * y + m[9] * z + m[13]; val cw = m[3] * x + m[7] * y + m[11] * z + m[15]
        if (cw < 0.1f) return null
        return floatArrayOf((cx / cw * 0.5f + 0.5f) * w, (1f - (cy / cw * 0.5f + 0.5f)) * h)
    }

    // ---------------------------------------------------------------- heads
    private var headMesh: Mesh? = null
    private fun animateClaude(dt: Float) {
        val t = claudeTarget ?: return
        val p = claude.pose
        if (p[0].isNaN()) { t.copyInto(p); return }
        val k = 1f - exp(-dt * 1.6f)
        for (i in 0..2) p[i] += (t[i] - p[i]) * k
        var dy = t[3] - p[3]; while (dy > PI) dy -= (2 * PI).toFloat(); while (dy < -PI) dy += (2 * PI).toFloat()
        p[3] += dy * k; p[4] += (t[4] - p[4]) * k
    }
    private fun everyone(): List<Peer> {
        val now = System.currentTimeMillis()
        return peers.values.filter { !it.pose[0].isNaN() && now - it.lastSeen < 30_000 } + (if (!claude.pose[0].isNaN()) listOf(claude) else emptyList())
    }
    private fun drawHeadMeshes() {
        if (!Layers.heads) return
        val m = headMesh ?: Mesh(floatBuffer(Heads.mesh()), Heads.mesh().size / 7, 7, intArrayOf(3, 4)).also { headMesh = it }
        val p = scene.flat
        p.use(); p.mat4("uVP", scene.vp)
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        for (pr in everyone()) {
            // smooth movement between the 10-a-second updates
            val s = pr.shown; val t = pr.pose
            if (s[0].isNaN()) t.copyInto(s) else for (i in 0..4) s[i] += (t[i] - s[i]) * 0.2f
            val d = hypot(s[0] - cam.x, s[1] - cam.y) + abs(s[2] - cam.z)
            val size = (d * 0.035f).coerceIn(2f, 25f)          // stays visible from afar
            var model = Mat4.mul(Mat4.translation(s[0], s[1], s[2]), Mat4.rotZ(s[3]))
            model = Mat4.mul(model, Mat4.rotY(-s[4]))
            val sc = Mat4.identity(); sc[0] = size; sc[5] = size; sc[10] = size
            p.mat4("uModel", Mat4.mul(model, sc))
            glUniform4f(p.loc("uTint"), pr.colour[0] * 2.2f, pr.colour[1] * 2.2f, pr.colour[2] * 2.2f, 0.82f)
            m.draw()
        }
        glDisable(GL_BLEND)
    }
    /** names over the heads, and arrows at the edge for those off screen */
    private fun heads(w: Int, h: Int) {
        if (!Layers.heads || !Layers.labels) return
        val dl = ImGui.getForegroundDrawList()
        val ww = IntArray(1); val wh = IntArray(1); glfwGetWindowSize(window, ww, wh)
        val kx = ww[0].toFloat() / w; val ky = wh[0].toFloat() / h
        for (pr in everyone()) {
            val s = pr.shown; if (s[0].isNaN()) continue
            val col = ImColor.rgba(pr.colour[0], pr.colour[1], pr.colour[2], 1f)
            val d = hypot(s[0] - cam.x, s[1] - cam.y)
            val pt = project(s[0], s[1], s[2] + (d * 0.035f).coerceIn(2f, 25f) * 0.9f, w, h)
            val label = "${pr.name}  ${d.roundToInt()} m" + if (System.currentTimeMillis() < pr.sayingUntil) "\n\"${pr.saying}\"" else ""
            if (pt != null && pt[0] in 0f..w.toFloat() && pt[1] in 0f..h.toFloat()) {
                val x = pt[0] * kx; val y = pt[1] * ky
                dl.addRectFilled(x - 4f, y - 22f, x + ImGui.calcTextSize(label).x + 8f, y - 22f + ImGui.calcTextSize(label).y + 6f, ImColor.rgba(0f, 0f, 0f, 0.6f), 4f)
                dl.addText(x, y - 19f, col, label)
            } else {
                // off screen: a marker on the edge, towards them
                val dx = s[0] - cam.x; val dy = s[1] - cam.y
                val rel = atan2(dy, dx) - cam.yaw
                val sx = -sin(rel); val sy = -cos(rel)
                val cx = ww[0] / 2f + sx * (ww[0] / 2f - 60f); val cy = wh[0] / 2f + sy * (wh[0] / 2f - 40f)
                dl.addCircleFilled(cx, cy, 9f, col)
                dl.addText(cx + 12f, cy - 7f, col, pr.name)
            }
        }
    }

    // ---------------------------------------------------------------- panels
    private var showUi = true
    private val overlayIdx = ImInt()
    private val tmpF = FloatArray(1)
    private val fields = HashMap<String, FloatArray>()
    private fun f1(key: String, v: Float) = fields.getOrPut(key) { floatArrayOf(v) }

    private fun ui(w: Int, h: Int) {
        val ww = IntArray(1); val wh = IntArray(1); glfwGetWindowSize(window, ww, wh)
        statusBar(ww[0].toFloat(), wh[0].toFloat())
        if (!showUi) return
        layersPanel()
        selectionPanel(ww[0].toFloat())
        roomPanel(ww[0].toFloat(), wh[0].toFloat())
        if (showConnect) connectPanel(ww[0].toFloat(), wh[0].toFloat())
    }

    private fun statusBar(W: Float, H: Float) {
        ImGui.setNextWindowPos(0f, H - 28f); ImGui.setNextWindowSize(W, 28f)
        ImGui.begin("##status", ImGuiWindowFlags.NoDecoration or ImGuiWindowFlags.NoInputs or ImGuiWindowFlags.NoBackground)
        val n = net
        val room = if (n == null) "not connected" else "room '${props.getProperty("room", "venice")}': ${n.status}"
        ImGui.text("(${cam.x.roundToInt()}, ${cam.y.roundToInt()}) ${cam.z.roundToInt()} m · speed ${speed.roundToInt()} m/s · ${fps.roundToInt()} fps · $room · " +
            "RMB look · WASD fly · E/Q up/down · Shift fast · wheel speed · click select · drag move (R+drag turn, T+drag size) · Del remove · Ctrl+D copy · Ctrl+Z undo · F focus · H hide panels")
        ImGui.end()
    }

    private fun layersPanel() {
        ImGui.setNextWindowPos(10f, 10f, ImGuiCond.FirstUseEver); ImGui.setNextWindowSize(270f, 640f, ImGuiCond.FirstUseEver)
        ImGui.begin("Layers")
        fun cb(label: String, v: Boolean, set: (Boolean) -> Unit) { if (ImGui.checkbox(label, v)) set(!v) }
        cb("Sky", Layers.sky) { Layers.sky = it }; cb("Ground and quays", Layers.ground) { Layers.ground = it }
        cb("Buildings", Layers.buildings) { Layers.buildings = it }; cb("Balconies, shutters, chimneys", Layers.details) { Layers.details = it }
        cb("Trees and plants", Layers.vegetation) { Layers.vegetation = it }; cb("Landmarks", Layers.landmarks) { Layers.landmarks = it }
        cb("Hand-built bridges", Layers.bridges) { Layers.bridges = it }; cb("ACTV pontoons", Layers.stops) { Layers.stops = it }
        cb("Waterbuses (live)", Layers.waterbuses) { Layers.waterbuses = it }; cb("Moored boats", Layers.moored) { Layers.moored = it }
        cb("Water", Layers.water) { Layers.water = it }; cb("Textures", Layers.textures) { Layers.textures = it }
        cb("Fog", Layers.fog) { Layers.fog = it }; cb("Heads and names", Layers.heads) { Layers.heads = it }
        ImGui.separator()
        tmpF[0] = Layers.hour; if (ImGui.sliderFloat("Hour", tmpF, 0f, 24f, "%.1f")) Layers.hour = tmpF[0]
        scene.live?.let { lv ->
            // the water buses at another time of day: the timetable then (live reports only at the real time)
            val now = lv.clockSecs()
            tmpF[0] = now / 3600f
            if (ImGui.sliderFloat("Fleet time", tmpF, 0f, 26f, clock(now.toInt()))) LiveBoats.clockOffset += (tmpF[0] * 3600f - now)
            if (ImGui.button("-10 min")) LiveBoats.clockOffset -= 600f; ImGui.sameLine()
            if (ImGui.button("+10 min")) LiveBoats.clockOffset += 600f; ImGui.sameLine()
            if (ImGui.button("Live now")) LiveBoats.clockOffset = 0f
            ImGui.sameLine(); ImGui.text(if (LiveBoats.clockOffset == 0f) "live" else "timetable")
            if (ImGui.button("Light to fleet time")) Layers.hour = (now / 3600f) % 24f
        }
        ImGui.text("Put up a new stop where you look:")
        if (ImGui.button("On the water")) putUpHere(true); ImGui.sameLine()
        if (ImGui.button("On the quay (canopy)")) putUpHere(false)
        tmpF[0] = Layers.drawDistance; if (ImGui.sliderFloat("Distance", tmpF, 300f, 3000f, "%.0f m")) Layers.drawDistance = tmpF[0]
        tmpF[0] = cam.fov; if (ImGui.sliderFloat("Field of view", tmpF, 30f, 100f, "%.0f°")) cam.fov = tmpF[0]
        ImGui.separator()
        overlayIdx.set(Layers.overlay)
        if (ImGui.combo("Colours", overlayIdx, Layers.overlayNames)) Layers.overlay = overlayIdx.get()
        if (Layers.overlay != 0) {
            tmpF[0] = Layers.overlayAlpha; if (ImGui.sliderFloat("Strength", tmpF, 0.1f, 1f)) Layers.overlayAlpha = tmpF[0]
        }
        if (Layers.overlay == 1) for ((k, c) in Layers.catColour) ImGui.colorEdit3(k, c)
        if (Layers.overlay == 2) ImGui.textWrapped("Each building kind (the map's building class) has its own colour.")
        if (Layers.overlay == 3) ImGui.textWrapped("Blue low, red tall (30 m and up).")
        if (Layers.overlay == 4) ImGui.textWrapped("Orange: everything changed in the draft.")
        if (Layers.overlay == 5) ImGui.textWrapped("Green on land, blue in the water.")
        ImGui.end()
    }

    /** a vaporetto: its line, how late it runs, its stops with the timetable, the route on the water */
    private fun busPanel(o: Obj) {
        val b = catalog.busOf(o.id)
        val lv = scene.live
        ImGui.separator()
        if (b == null || lv == null) { ImGui.textWrapped("This trip has ended."); return }
        ImGui.text("Line ${b.line} to ${b.head}")
        ImGui.text("${b.kind.name.lowercase()} · ${"%.1f".format(b.speed * 3.6f)} km/h · ${b.state.name.lowercase()}" + (if (b.matricola.isNotBlank()) " · boat ${b.matricola}" else ""))
        ImGui.text(if (!b.delayKnown) "No live report: on the timetable" else if (abs(b.delay) < 30f) "On time (live)" else "${(b.delay / 60f).roundToInt()} min ${if (b.delay > 0) "late" else "early"} (live)")
        if (ImGui.checkbox("Follow with the camera", followBus)) followBus = !followBus
        ImGui.textWrapped("Its route is drawn in yellow on the water.")
        ImGui.separator()
        val now = lv.clockSecs()
        for ((i, st) in lv.stopsOf(b).withIndex()) {
            val t = if (i == 0) st.third else st.second
            val passed = t + b.delay < now - 30
            val here = i == b.stopIdx && b.docked
            val txt = "${clock(t)}  ${st.first}" + if (here) "  ← here" else ""
            if (here) ImGui.textColored(1f, 0.8f, 0.2f, 1f, txt) else if (passed) ImGui.textDisabled(txt) else ImGui.text(txt)
        }
    }
    /** an ACTV stop or a structure put up here: built in code (core/StopBuilder) from these properties */
    private fun stopPanel(o: Obj, e: ObjEdit) {
        val id = o.id
        val built = StopBuilder.isBuilt(e.props)
        ImGui.separator()
        if (id.startsWith("st:")) {
            if (ImGui.checkbox("Build it here (instead of the baked model)", built))
                session.setProps(id, if (built) StopBuilder.run { mapOf("build" to null, "floating" to null, "len" to null, "width" to null, "height" to null, "roof" to null, "fascia" to null, "cabin" to null, "posts" to null, "deck" to null, "booth" to null, "railing" to null, "open" to null, "signs" to null) } else mapOf("build" to "cabin"), myName, if (built) "put back the baked ${o.name}" else "rebuilt ${o.name}")
            if (!built) { ImGui.textWrapped("Tick it to change its shape, size and colours."); return }
        }
        val sp = StopBuilder.spec(e.props)
        fun set(k: String, v: String?) = session.setProp(id, k, v, myName)
        val types = arrayOf("cabin", "canopy", "deck")
        val ti = ImInt(types.indexOf(sp.build).coerceAtLeast(0))
        if (ImGui.combo("Type", ti, arrayOf("Waiting room + open end", "Open canopy on posts", "Just the deck"))) set("build", types[ti.get()])
        if (ImGui.checkbox("Floating pontoon", sp.floating)) set("floating", if (sp.floating) "0" else "1")
        fun num(label: String, key: String, v: Float, speed: Float, lo: Float, hi: Float) {
            val a = f1("$id/$key", v)
            if (!ImGui.isAnyItemActive()) a[0] = v
            ImGui.dragFloat(label, a, speed, lo, hi, "%.1f")
            if (ImGui.isItemDeactivatedAfterEdit()) set(key, "%.1f".format(java.util.Locale.ROOT, a[0].coerceIn(lo, hi)))
        }
        num("Length (m)", "len", sp.len, 0.1f, 3f, 120f)
        num("Width (m)", "width", sp.width, 0.05f, 1.5f, 20f)
        if (sp.build != "deck") num("Height under the roof (m)", "height", sp.height, 0.05f, 2f, 8f)
        if (sp.build == "cabin") num("Open end (m)", "open", sp.open, 0.1f, 0f, 60f)
        fun col(label: String, key: String, c: FloatArray) {
            val a = f3("$id/$key", c)
            if (!ImGui.isAnyItemActive()) { a[0] = c[0]; a[1] = c[1]; a[2] = c[2] }
            ImGui.colorEdit3(label, a)
            if (ImGui.isItemDeactivatedAfterEdit()) set(key, StopBuilder.hex(a))
        }
        if (sp.build != "deck") { col("Roof", "roof", sp.roof); col("Band round the roof", "fascia", sp.fascia) }
        if (sp.build == "cabin") col("Cabin panels", "cabin", sp.cabin)
        if (sp.build != "deck") col("Posts", "posts", sp.posts)
        val decks = arrayOf("wood", "steel", "stone")
        val di = ImInt(decks.indexOf(sp.deck).coerceAtLeast(0))
        if (ImGui.combo("Deck", di, arrayOf("Wooden planks", "Steel", "Istrian stone"))) set("deck", decks[di.get()])
        if (ImGui.checkbox("Ticket booth", sp.booth)) set("booth", if (sp.booth) "0" else "1")
        if (ImGui.checkbox("Railings on the land side", sp.railing)) set("railing", if (sp.railing) "0" else "1")
        if (id.startsWith("st:") && sp.build != "deck" && ImGui.checkbox("Name on the band", sp.signs)) set("signs", if (sp.signs) "0" else "1")
        if (ImGui.button("ACTV yellow")) session.setProps(id, mapOf("fascia" to "#f2c200", "roof" to "#5c5e61"), myName, "ACTV colours"); ImGui.sameLine()
        if (ImGui.button("Rialto canopy")) session.setProps(id, mapOf("build" to "canopy", "fascia" to "#d9661f", "roof" to "#55585a", "deck" to "wood", "booth" to "1", "railing" to "0", "height" to "2.8"), myName, "Rialto-style canopy")
    }
    private val fields3 = HashMap<String, FloatArray>()
    private fun f3(key: String, v: FloatArray) = fields3.getOrPut(key) { floatArrayOf(v[0], v[1], v[2]) }

    /** a new stop structure where the camera looks, on the water or the quay */
    private fun putUpHere(floating: Boolean) {
        val f = cam.forward()
        val z = if (floating) 0f else Z.GROUND
        val t = if (f[2] < -0.05f) (z - cam.z) / f[2] else 40f
        val x = cam.x + f[0] * t; val y = cam.y + f[1] * t
        val props = if (floating) mapOf("build" to "cabin", "floating" to "1") else mapOf("build" to "canopy", "floating" to "0", "deck" to "wood", "railing" to "0")
        selection = session.create(x, y, cam.yaw, props, myName)
    }

    private fun clock(secs: Int): String { val s = ((secs % 86400) + 86400) % 86400; return "%02d:%02d".format(s / 3600, (s / 60) % 60) }

    private fun selectionPanel(W: Float) {
        ImGui.setNextWindowPos(W - 350f, 10f, ImGuiCond.FirstUseEver); ImGui.setNextWindowSize(340f, 520f, ImGuiCond.FirstUseEver)
        ImGui.begin("Selection")
        val id = selection
        val o = id?.let { catalog.objs[it] }
        if (o == null) { ImGui.textWrapped("Click something in the city to select it."); ImGui.end(); return }
        ImGui.textWrapped(tools.describe(o))
        if (o.type == "water bus") { busPanel(o); ImGui.end(); return }
        val e = session.current(o.id)
        ImGui.separator()
        ImGui.text("Change (from the original):")
        fun field(label: String, key: String, v: Float, speed: Float, apply: (Float) -> Unit) {
            val a = f1("$id/$key", v)
            if (!ImGui.isAnyItemActive()) a[0] = v
            if (ImGui.dragFloat(label, a, speed)) { }
            if (ImGui.isItemDeactivatedAfterEdit()) apply(a[0])
        }
        field("East (m)", "dx", e.dx, 0.1f) { v -> session.setTransform(o.id, e.copy().also { it.dx = v }, myName) }
        field("North (m)", "dy", e.dy, 0.1f) { v -> session.setTransform(o.id, e.copy().also { it.dy = v }, myName) }
        if (session.tileOf(o.id) == null) field("Up (m)", "dz", e.dz, 0.05f) { v -> session.setTransform(o.id, e.copy().also { it.dz = v }, myName) }
        field("Turn (°)", "rot", Math.toDegrees(e.rot.toDouble()).toFloat(), 0.5f) { v -> session.setTransform(o.id, e.copy().also { it.rot = Math.toRadians(v.toDouble()).toFloat() }, myName) }
        field("Stretch along", "sx", e.sx, 0.01f) { v -> session.setTransform(o.id, e.copy().also { it.sx = v.coerceIn(0.05f, 20f) }, myName) }
        field("Stretch across", "sy", e.sy, 0.01f) { v -> session.setTransform(o.id, e.copy().also { it.sy = v.coerceIn(0.05f, 20f) }, myName) }
        field("Stretch height", "sz", e.sz, 0.01f) { v -> session.setTransform(o.id, e.copy().also { it.sz = v.coerceIn(0.05f, 20f) }, myName) }
        if (o.type == "building") {
            field("Height (m)", "h", e.props["height"]?.toFloatOrNull() ?: (o.z1 - o.z0) / e.sz, 0.1f) { v -> session.setProp(o.id, "height", "%.2f".format(java.util.Locale.ROOT, v), myName) }
            field("Kind", "kind", (e.props["kind"]?.toIntOrNull() ?: o.sub).toFloat(), 0.05f) { v -> session.setProp(o.id, "kind", v.roundToInt().coerceIn(0, 15).toString(), myName) }
            if (ImGui.button("New look (facade colours, windows)")) session.setProp(o.id, "seed", (Math.random() * 1e6).toInt().toString(), myName)
            // architecture, wall and roof chosen here instead of by the seed ("Auto": as the seed picks)
            fun choice(label: String, key: String, names: Array<String>) {
                val cur = (e.props[key]?.toIntOrNull() ?: -1) + 1
                val sel = ImInt(cur)
                if (ImGui.combo(label, sel, arrayOf("Auto") + names) && sel.get() != cur) session.setProp(o.id, key, if (sel.get() == 0) null else (sel.get() - 1).toString(), myName)
            }
            choice("Architecture", "style", arrayOf("House", "Gothic palazzo", "Renaissance", "Baroque", "19th century"))
            choice("Wall", "wall", arrayOf("Plaster", "Peeling plaster", "Brick", "Istrian stone"))
            choice("Roof", "roof", arrayOf("Hipped", "Gabled", "Flat"))
            // a "building" that is really a covered landing (Rialto...): taken down, an open canopy in its footprint
            if (ImGui.button("Replace with an open canopy")) {
                val f = MapEdits.frame(o.outline); val ca = cos(f[2]); val sa = sin(f[2])
                var a0 = Float.MAX_VALUE; var a1 = -Float.MAX_VALUE; var b0 = Float.MAX_VALUE; var b1 = -Float.MAX_VALUE
                for (i in 0 until o.outline.size / 2) {
                    val dx = o.outline[i * 2] - f[0]; val dy = o.outline[i * 2 + 1] - f[1]
                    val u = dx * ca + dy * sa; val v = -dx * sa + dy * ca
                    a0 = min(a0, u); a1 = max(a1, u); b0 = min(b0, v); b1 = max(b1, v)
                }
                val cx = f[0] + ca * (a0 + a1) / 2 - sa * (b0 + b1) / 2; val cy = f[1] + sa * (a0 + a1) / 2 + ca * (b0 + b1) / 2
                val floating = scene.world.solid(cx, cy) < 0.5f
                session.delete(o.id, myName)
                selection = session.create(cx, cy, f[2], mapOf("build" to "canopy", "floating" to if (floating) "1" else "0", "len" to "%.1f".format(java.util.Locale.ROOT, a1 - a0),
                    "width" to "%.1f".format(java.util.Locale.ROOT, b1 - b0), "deck" to "wood", "railing" to "0"), myName)
                ImGui.end(); return
            }
        }
        if (o.type == "bridge" || o.type == "pier") {
            field("Width (m)", "w", e.props["width"]?.toFloatOrNull() ?: o.width, 0.05f) { v -> session.setProp(o.id, "width", "%.2f".format(java.util.Locale.ROOT, v), myName) }
            if (o.type == "bridge" && ImGui.checkbox("Steps", o.sub == 1)) session.setProp(o.id, "steps", if (o.sub == 1) "0" else "1", myName)
        }
        if (o.type == "pier") {
            // longer / shorter at its far end, and new sections built on from there
            val ext = e.props["extend"]?.toFloatOrNull() ?: 0f
            fun extend(by: Float) = session.setProp(o.id, "extend", "%.1f".format(java.util.Locale.ROOT, ext + by).let { if (it == "0.0") null else it }, myName)
            ImGui.text("Length at the end: ${"%+.1f".format(ext)} m")
            if (ImGui.button("Longer +1 m")) extend(1f); ImGui.sameLine()
            if (ImGui.button("Shorter -1 m")) extend(-1f)
            val secs = e.props["sections"]?.split(',')?.filter { it.isNotBlank() } ?: emptyList()
            ImGui.text("Added sections: ${secs.size}")
            val sl = f1("$id/secLen", 6f); ImGui.dragFloat("Section length (m)", sl, 0.1f, 0.5f, 60f)
            val sa = f1("$id/secTurn", 0f); ImGui.dragFloat("Section turn (°, + left)", sa, 1f, -180f, 180f)
            if (ImGui.button("Add section")) session.setProp(o.id, "sections", (secs + "%.1f:%.0f".format(java.util.Locale.ROOT, sl[0], sa[0])).joinToString(","), myName)
            if (secs.isNotEmpty()) { ImGui.sameLine(); if (ImGui.button("Remove last section")) session.setProp(o.id, "sections", secs.dropLast(1).joinToString(",").ifBlank { null }, myName) }
        }
        if (o.type == "pontoon") stopPanel(o, e)
        if (o.type == "moored boat") scene.moored?.catalog?.let { cat ->
            val n = cat.variants.size
            if (n > 0) {
                val cur = e.props["variant"]?.toIntOrNull() ?: o.sub
                ImGui.text("Boat: ${o.name} (type ${cur + 1} of $n)")
                if (ImGui.button("< Type")) session.setProp(o.id, "variant", ((cur - 1 + n) % n).toString(), myName); ImGui.sameLine()
                if (ImGui.button("Type >")) session.setProp(o.id, "variant", ((cur + 1) % n).toString(), myName); ImGui.sameLine()
                if (ImGui.button("Random")) session.setProp(o.id, "variant", (Math.random() * n).toInt().coerceIn(0, n - 1).toString(), myName)
            }
        }
        ImGui.separator()
        if (ImGui.button("Turn -15°")) session.rotateBy(o.id, -0.2618f, myName); ImGui.sameLine()
        if (ImGui.button("Turn +15°")) session.rotateBy(o.id, 0.2618f, myName)
        if (ImGui.button("Focus (F)")) focus(o.id); ImGui.sameLine()
        if (ImGui.button("Copy (Ctrl+D)")) session.duplicate(o.id, myName)?.let { selection = it }; ImGui.sameLine()
        if (ImGui.button("Remove (Del)")) { session.delete(o.id, myName); selection = null }
        if (session.draft.get(o.id) != null && !o.id.startsWith("n:") && ImGui.button("Put back as it was")) session.restore(o.id, myName)
        ImGui.separator()
        if (collisions.isEmpty()) ImGui.textColored(0.5f, 1f, 0.5f, 1f, "No collisions") else {
            ImGui.textColored(1f, 0.4f, 0.3f, 1f, "Collides with ${collisions.size}:")
            for (c in collisions.take(12)) if (ImGui.selectable("  ${catalog.objs[c]?.type ?: ""} $c")) { selection = c }
        }
        if (o.type == "building") ImGui.text("Over water: ${(catalog.waterShare(o) * 100).roundToInt()} %")
        ImGui.end()
    }

    private fun roomPanel(W: Float, H: Float) {
        ImGui.setNextWindowPos(W - 350f, 540f, ImGuiCond.FirstUseEver); ImGui.setNextWindowSize(340f, H - 580f, ImGuiCond.FirstUseEver)
        ImGui.begin("Room and draft")
        val n = net
        ImGui.text(if (n == null) "Not connected" else "Room '${props.getProperty("room", "venice")}': ${n.status}")
        ImGui.sameLine(); if (ImGui.smallButton("Settings")) { showConnect = true }
        ImGui.textColored(0.3f, 0.6f, 1f, 1f, "$myName (you)")
        for (p in everyone()) {
            ImGui.textColored(p.colour[0], p.colour[1], p.colour[2], 1f, p.name)
            ImGui.sameLine(); if (ImGui.smallButton("Go to##${p.id}")) cam.flyTo = floatArrayOf(p.shown[0] - cos(p.shown[3]) * 6f, p.shown[1] - sin(p.shown[3]) * 6f, p.shown[2] + 2f, p.shown[3], p.shown[4])
            if (System.currentTimeMillis() < p.sayingUntil) ImGui.textWrapped("   \"${p.saying}\"")
        }
        ImGui.separator()
        ImGui.text("Draft: ${session.draft.objects.size} changed objects")
        if (ImGui.button("Undo") ) session.undo(myName); ImGui.sameLine(); if (ImGui.button("Redo")) session.redo(myName)
        ImGui.sameLine()
        if (ImGui.button("Approve draft for the game")) approving = true
        if (approving) {
            ImGui.textWrapped("Put these ${session.draft.objects.size} changes into the next game build? The game updates itself within about 20 minutes.")
            if (ImGui.button("Yes, approve")) { net?.send(JSONObject().put("t", "approve").put("by", myName)); approving = false }
            ImGui.sameLine(); if (ImGui.button("Not yet")) approving = false
        }
        if (approvedInfo.isNotBlank()) ImGui.textWrapped("Last approved: $approvedInfo")
        ImGui.separator()
        ImGui.beginChild("log")
        for (l in session.log.asReversed().take(60)) ImGui.textWrapped(l)
        ImGui.endChild()
        ImGui.end()
    }
    private var approving = false

    private fun connectPanel(W: Float, H: Float) {
        ImGui.setNextWindowPos(W / 2 - 230f, H / 2 - 140f, ImGuiCond.Appearing); ImGui.setNextWindowSize(460f, 260f, ImGuiCond.Appearing)
        ImGui.begin("Join the co-working room")
        if (inServer.get().isEmpty()) { inServer.set(props.getProperty("server", DEFAULT_SERVER)); inRoom.set(props.getProperty("room", "venice")); inKey.set(props.getProperty("key", "")); inName.set(myName) }
        ImGui.textWrapped("The room is where you, Claude and friends meet: positions, edits and Claude's requests go through it.")
        ImGui.inputText("Server", inServer); ImGui.inputText("Room", inRoom); ImGui.inputText("Room key", inKey); ImGui.inputText("Your name", inName)
        if (ImGui.button("Join")) {
            props.setProperty("server", inServer.get().trim()); props.setProperty("room", inRoom.get().trim()); props.setProperty("key", inKey.get().trim()); props.setProperty("name", inName.get().trim().ifBlank { "Elena" })
            saveSettings(); showConnect = false; if (scene.ready) connect()
        }
        ImGui.sameLine(); if (ImGui.button("Work offline")) showConnect = false
        ImGui.end()
    }

    companion object {
        const val DEFAULT_SERVER = "https://venice-cowork.perlospam696.workers.dev"
    }
}
