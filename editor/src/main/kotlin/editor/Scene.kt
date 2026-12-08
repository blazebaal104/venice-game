// The editor's view of Venice: the game's own map, mesher, shaders and models, drawn from a free drone camera, with
// switches for every layer and colour overlays on top. Hand-built models (landmarks, bridges, pontoons) carry
// their map-edit placement; tiles are re-meshed when their edits change.
package editor

import android.content.Context
import android.opengl.GLES30.*
import com.blazebaal.venice.core.*
import com.blazebaal.venice.render.*
import java.io.DataInputStream
import java.util.zip.InflaterInputStream
import kotlin.math.*

/** A hand-built model placed in the city: a landmark, a bridge, an ACTV pontoon. */
class Placed(
    val id: String, val group: String, val name: String, var mesh: Mesh, var far: Mesh?, val base: FloatArray,
    val x: Float, val y: Float, val atlas: Int, val signRect: FloatArray, var r: Float,
    /** model-space box: min x y z, max x y z */
    var box: FloatArray,
) {
    /** the baked model, kept while a built one (core/StopBuilder) stands in for it */
    var baked: Triple<Mesh, Mesh?, FloatArray>? = null
    var builtKey = ""
    var model: FloatArray = base
    var removed = false
}

/** What is drawn, and how. Every switch of the editor's Layers panel. */
object Layers {
    var sky = true; var ground = true; var buildings = true; var details = true; var vegetation = true
    var landmarks = true; var bridges = true; var stops = true; var waterbuses = true; var moored = true
    var water = true; var textures = true; var fog = true; var heads = true; var labels = true; var grid = false
    /** hour of the day 0..24 */
    var hour = 15f
    /** colour overlay: 0 none, 1 categories, 2 building kind, 3 building height, 4 edited objects, 5 land / water */
    var overlay = 0
    var overlayAlpha = 0.55f
    var drawDistance = 1400f
    /** category colours (overlay 1), RGB 0..1 */
    val catColour = linkedMapOf(
        "Buildings" to floatArrayOf(0.85f, 0.55f, 0.35f), "Bridges" to floatArrayOf(0.35f, 0.75f, 0.95f),
        "Landmarks" to floatArrayOf(0.95f, 0.85f, 0.3f), "Pontoons" to floatArrayOf(0.95f, 0.35f, 0.4f),
        "Points" to floatArrayOf(0.5f, 0.95f, 0.5f), "Piers" to floatArrayOf(0.75f, 0.55f, 0.95f),
        "Boats" to floatArrayOf(0.95f, 0.6f, 0.85f),
    )
    val overlayNames = arrayOf("None", "Categories", "Building kind", "Building height", "Edited objects", "Land / water")
}

class Scene(val ctx: Context) {
    lateinit var world: WorldMap; private set
    lateinit var streamer: TileStreamer; private set
    var ready = false; private set
    var bootStage = ""; private set

    private lateinit var generic: Program; private lateinit var facade: Program; private lateinit var ground: Program
    private lateinit var sky: Program; private lateinit var waterP: Program; private lateinit var compP: Program
    lateinit var flat: Program; private set
    private var texArr = IntArray(2); private var whiteArr = IntArray(2); private var white = 0
    private var groundQuad: Mesh? = null; private var skyTri: Mesh? = null; private var flatWater: Mesh? = null
    private var waterN = 0
    private lateinit var shadowDummy: ShadowMap
    private var scene: com.blazebaal.venice.render.Target? = null
    val placed = ArrayList<Placed>()
    private var signTex = 0
    var moored: MooredBoats? = null; private set
    var live: LiveBoats? = null; private set
    private val fleetMeshes = arrayOfNulls<Mesh>(4); private val fleetLod = arrayOfNulls<Mesh>(4)
    private var stopExtras: Mesh? = null
    var stopList: List<StopLayout.Stop> = emptyList(); private set
    val ident = Mat4.identity()
    var time = 0f; private set

    // light
    private val sunDir = floatArrayOf(0.4f, -0.5f, 0.7f); private val sunCol = FloatArray(3); private val skyAmb = FloatArray(3)
    private val groundAmb = FloatArray(3); private val fogCol = FloatArray(3); private val zenith = FloatArray(3)
    private var winLit = 0f; private var stars = 0f; private var dusk = 0f; private var exposure = 1f

    // the camera of the frame being drawn
    var vp = Mat4.identity(); private set
    var camX = 0f; private set; var camY = 0f; private set; var camZ = 0f; private set
    var width = 1; private set; var height = 1; private set

    // ---------------------------------------------------------------- boot, one step per frame
    var edits: MapEdits = MapEdits()
    private val steps: List<Pair<String, () -> Unit>> = listOf(
        "Reading the map" to {
            val bytes = ctx.assets.open("venice.map").use { it.readBytes() }
            world = WorldMap(MapData(java.io.ByteArrayInputStream(bytes)))
            world.edits = edits
            com.blazebaal.venice.ui.GameState.lat0 = world.map.lat0; com.blazebaal.venice.ui.GameState.lon0 = world.map.lon0
            // no tile cache: every tile is meshed here, from the map with its edits (desktop CPUs do it in a blink)
            streamer = TileStreamer(world, Layers.drawDistance, null)
            streamer.nearRadius = 700f
        },
        "Compiling shaders" to {
            generic = Program(Shaders.STD_VS, Shaders.GENERIC_FS, "generic")
            facade = Program(Shaders.FACADE_VS, Shaders.FACADE_FS, "facade")
            ground = Program(Shaders.GROUND_VS, Shaders.GROUND_FS, "ground")
            sky = Program(Shaders.SKY_VS, Shaders.SKY_FS, "sky")
            waterP = Program(Shaders.WATER_FLAT_VS, Shaders.WATER_FLAT_FS, "water-flat")
            compP = Program(Shaders.POST_VS, Shaders.COMPOSITE_FS, "composite")
            flat = Program(EditorShaders.FLAT_VS, EditorShaders.FLAT_FS, "flat")
        },
        "Stone, plaster and wood" to {
            texArr = TexArrays.load(ctx, L.COUNT, 0)
            whiteArr = whiteArrays(L.COUNT)
            white = whiteTex()
        },
        "Sky and water" to {
            groundQuad = Mesh(floatArrayOf(0f, 0f, 0f, 256f, 0f, 0f, 256f, 256f, 0f, 0f, 0f, 0f, 256f, 256f, 0f, 0f, 256f, 0f), 3, intArrayOf(3))
            skyTri = Mesh(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f), 2, intArrayOf(2))
            flatWater = Mesh(floatArrayOf(-3000f, -3000f, 0f, 3000f, -3000f, 0f, 3000f, 3000f, 0f, -3000f, -3000f, 0f, 3000f, 3000f, 0f, -3000f, 3000f, 0f), 3, intArrayOf(3))
            waterN = WaterNormals.create()
            shadowDummy = ShadowMap(16)
        },
        "Landmarks" to { loadLandmarks() },
        "Bridges" to { loadBridges() },
        "ACTV pontoons" to { loadStops() },
        "Moored boats" to { moored = MooredBoats(ctx, world).also { it.init { a -> loadAtlas(a) } } },
        "The ACTV fleet" to {
            try {
                Obstacles.stops = stopBoxes
                val cat = try { BoatCatalog(ctx.assets.open("boats/catalog.txt").bufferedReader().readLines()) } catch (e: Exception) { null }
                if (cat != null && cat.variants.isNotEmpty()) Navigator.moored = FleetBake.moored(cat) { world.edits }
                LiveBoats.cacheDir = ctx.filesDir
                LiveBoats.bundled = { try { ctx.assets.open(FleetBake.ASSET) } catch (e: Exception) { null } }
                com.blazebaal.venice.live.Vaporetti.start(ctx)
                live = LiveBoats(world).also { it.setStops(stopList) }
                for ((i, n) in listOf("motobattello", "motoscafo", "motonave", "lancione").withIndex()) { fleetMeshes[i] = loadMesh("live/$n.mesh"); fleetLod[i] = loadMesh("live/${n}_lod.mesh") }
                // the day's routes in the background: the boats appear when they are planned
                Thread({ try { live?.prepare(15000L) { _, _ -> } } catch (e: Throwable) { e.printStackTrace() } }, "routes").apply { isDaemon = true }.start()
            } catch (e: Throwable) { e.printStackTrace(); live = null }
        },
    )
    private var step = 0
    val bootProgress get() = step.toFloat() / steps.size

    /** one loading step per call; true when everything is in */
    fun bootStep(): Boolean {
        if (ready) return true
        val (name, f) = steps[step]
        bootStage = name
        f()
        step++
        if (step >= steps.size) { ready = true; bootStage = "" }
        return ready
    }

    // ---------------------------------------------------------------- assets
    fun meshData(asset: String): FloatArray? = try {
        DataInputStream(InflaterInputStream(ctx.assets.open(asset)).buffered(1 shl 16)).use { d -> val n = d.readInt(); FloatArray(n * STRIDE) { d.readFloat() } }
    } catch (e: Exception) { null }
    private fun loadMesh(asset: String): Mesh? = meshData(asset)?.let { Mesh(it) }
    private val atlases = HashMap<String, Int>()
    fun loadAtlas(asset: String): Int = atlases.getOrPut(asset) {
        if (asset.endsWith(".jpg")) Etc.load2D(ctx, asset.removeSuffix(".jpg") + ".etc").let { if (it != 0) return@getOrPut it }
        Images.texture(ctx, asset, false)
    }
    private val farMeshes = HashMap<String, Mesh?>()
    private fun farOf(asset: String): Mesh? = farMeshes.getOrPut(asset) { loadMesh(asset.removeSuffix(".mesh") + "_lod.mesh") }
    private fun box(d: FloatArray, sx: Float = 1f, sy: Float = 1f, sz: Float = 1f): FloatArray {
        val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        var i = 0
        while (i < d.size) {
            val x = d[i] * sx; val y = d[i + 1] * sy; val z = d[i + 2] * sz
            b[0] = min(b[0], x); b[1] = min(b[1], y); b[2] = min(b[2], z); b[3] = max(b[3], x); b[4] = max(b[4], y); b[5] = max(b[5], z)
            i += STRIDE
        }
        return b
    }
    private fun radius(b: FloatArray) = sqrt(max(b[0] * b[0], b[3] * b[3]) + max(b[1] * b[1], b[4] * b[4]) + max(b[2] * b[2], b[5] * b[5]))

    private val stopBoxes = ArrayList<FloatArray>()
    private fun loadStops() {
        val lens = intArrayOf(12, 16, 22)
        val variants = lens.map { l -> meshData("landmarks/actv$l.mesh")?.let { d -> Triple(Mesh(d), loadAtlas("landmarks/actv${l}_atlas.jpg"), box(d)) } }
        if (variants.all { it == null }) return
        signTex = loadAtlas("landmarks/actv_signs.png")
        val lines = try { ctx.assets.open("landmarks/actv.txt").bufferedReader().readLines() } catch (e: Exception) { emptyList() }
        val lay = StopLayout.build(lines, world)
        for ((i, st) in lay.stops.withIndex()) {
            val (mesh, atlas, b) = variants[lens.indexOf(st.len)] ?: continue
            val model = Mat4.mul(Mat4.translation(st.x, st.y, 0f), Mat4.rotZ(st.rot))
            val rect = floatArrayOf((st.slot % 4) * 0.25f, (st.slot / 4) / 32f, 0.25f, 1f / 32f)
            placed.add(Placed("st:$i", "Pontoons", st.name.ifBlank { "ACTV pontoon" }, mesh, farOf("landmarks/actv${st.len}.mesh"), model, st.x, st.y, atlas, rect, radius(b), b))
        }
        stopBoxes.addAll(lay.boxes)
        stopList = lay.stops
        if (lay.extras.count > 0) stopExtras = Mesh(lay.extras.floats())
    }

    private fun loadLandmarks() {
        val lines = try { ctx.assets.open("landmarks/landmarks.txt").bufferedReader().readLines() } catch (e: Exception) { emptyList() }
        for ((li, line) in lines.withIndex()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val p = line.trim().split(Regex("\\s+"))
            val data = meshData("landmarks/${p[0]}.mesh") ?: continue
            val x = p[1].toFloat(); val y = p[2].toFloat(); val rot = Math.toRadians(p[3].toDouble()).toFloat()
            val b = box(data)
            placed.add(Placed("lm:$li", "Landmarks", p[0], Mesh(data), farOf("landmarks/${p[0]}.mesh"), Mat4.mul(Mat4.translation(x, y, 0f), Mat4.rotZ(rot)),
                x, y, loadAtlas("landmarks/${p[0]}_atlas.jpg"), floatArrayOf(0f, 0f, 0f, 0f), radius(b), b))
        }
    }

    private fun loadBridges() {
        val lines = try { ctx.assets.open("bridges/bridges.txt").bufferedReader().readLines() } catch (e: Exception) { return }
        val atlas = loadAtlas("bridges/bridges_atlas.jpg"); if (atlas == 0) return
        val own = ctx.assets.list("bridges").filter { it.endsWith("_atlas.jpg") && it != "bridges_atlas.jpg" }.associate { it.removeSuffix("_atlas.jpg") to loadAtlas("bridges/$it") }
        val meshes = HashMap<String, Pair<Mesh, FloatArray>?>()
        val g = 1.1f
        for ((li, line) in lines.withIndex()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val p = line.trim().split(Regex("\\s+")); if (p.size < 7) continue
            val ms = meshes.getOrPut(p[0]) { meshData("bridges/${p[0]}.mesh")?.let { Pair(Mesh(it), it) } } ?: continue
            val x = p[1].toFloat(); val y = p[2].toFloat(); val rot = Math.toRadians(p[3].toDouble()).toFloat()
            val sx = p[4].toFloat(); val sy = p[5].toFloat(); val sz = p[6].toFloat()
            val sc = Mat4.identity().also { it[0] = sx; it[5] = sy; it[10] = sz; it[14] = g * (1f - sz) }
            val model = Mat4.mul(Mat4.mul(Mat4.translation(x, y, 0f), Mat4.rotZ(rot)), sc)
            val b = box(ms.second, sx, sy, sz)
            placed.add(Placed("hb:$li", "Bridges", p[0], ms.first, farOf("bridges/${p[0]}.mesh"), model, x, y, own[p[0]] ?: atlas, floatArrayOf(0f, 0f, 0f, 0f), radius(b), box(ms.second)))
        }
    }

    /** per tile: bumped when its edits change (the catalogue re-reads the tile) */
    private val tileVer = HashMap<Int, Int>()
    fun editsVersionOf(k: Int) = tileVer[k] ?: 0
    /** a tile's edits changed: read and mesh it again */
    fun retile(tx: Int, ty: Int) {
        if (!world.map.hasTile(tx, ty)) return
        val k = ty * world.map.tilesX + tx
        tileVer[k] = (tileVer[k] ?: 0) + 1
        world.forget(tx, ty)
        streamer.rebuild(tx, ty)
    }

    /** the edits changed: every hand-built model takes its new placement; stops rebuilt from their props */
    fun replace() {
        // the structures put up in the editor (ss:): laid out again from the edits
        val gone = placed.filter { it.id.startsWith("ss:") }
        for (pl in gone) pl.mesh.release()
        placed.removeAll(gone)
        for (e in edits.structures()) {
            val sp = StopBuilder.spec(e.props); val d = StopBuilder.build(sp, false); val b = box(d)
            placed.add(Placed(e.id, "Pontoons", e.props["name"] ?: "new ${sp.build}", Mesh(d), null,
                Mat4.mul(Mat4.translation(e.dx, e.dy, 0f), Mat4.rotZ(e.rot)), e.dx, e.dy, white, floatArrayOf(0f, 0f, 0f, 0f), radius(b), b))
        }
        for (pl in placed) {
            if (pl.id.startsWith("ss:")) continue
            if (pl.id.startsWith("st:")) restop(pl)
            val m = edits.modelFor(pl.id, pl.x, pl.y, pl.base)
            pl.removed = m == null
            if (m != null) pl.model = m
        }
    }

    /** an ACTV stop: built from its props (core/StopBuilder) when it has them, the baked model otherwise */
    private fun restop(pl: Placed) {
        val props = edits.get(pl.id)?.props
        val built = props != null && StopBuilder.isBuilt(props)
        val key = if (built) props!!.entries.joinToString(";") else ""
        if (key == pl.builtKey) return
        if (pl.baked == null) pl.baked = Triple(pl.mesh, pl.far, pl.box)
        if (pl.builtKey.isNotEmpty()) pl.mesh.release()
        pl.builtKey = key
        if (built) {
            val d = StopBuilder.build(StopBuilder.spec(props!!), true); val b = box(d)
            pl.mesh = Mesh(d); pl.far = null; pl.box = b; pl.r = radius(b)
        } else pl.baked?.let { (m, f, b) -> pl.mesh = m; pl.far = f; pl.box = b; pl.r = radius(b) }
    }

    // ---------------------------------------------------------------- textures for "textures off"
    private fun whiteArrays(count: Int): IntArray {
        val ids = IntArray(2); glGenTextures(2, ids, 0)
        val size = 4
        for (k in 0..1) {
            glBindTexture(GL_TEXTURE_2D_ARRAY, ids[k])
            glTexStorage3D(GL_TEXTURE_2D_ARRAY, 1, GL_RGBA8, size, size, count)
            // albedo: light grey; normal/roughness: flat normal, mid roughness
            val px = if (k == 0) byteArrayOf(200.toByte(), 200.toByte(), 196.toByte(), 255.toByte()) else byteArrayOf(128.toByte(), 128.toByte(), 255.toByte(), 150.toByte())
            val buf = java.nio.ByteBuffer.allocateDirect(size * size * 4).order(java.nio.ByteOrder.nativeOrder())
            repeat(size * size) { buf.put(px) }; buf.position(0)
            for (i in 0 until count) { buf.position(0); glTexSubImage3D(GL_TEXTURE_2D_ARRAY, 0, 0, 0, i, size, size, 1, GL_RGBA, GL_UNSIGNED_BYTE, buf) }
            glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MIN_FILTER, GL_NEAREST); glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        }
        return ids
    }
    private fun whiteTex(): Int {
        val buf = java.nio.ByteBuffer.allocateDirect(4).order(java.nio.ByteOrder.nativeOrder()); buf.put(byteArrayOf(-1, -1, -1, -1)); buf.position(0)
        return Tex.create(1, 1, GL_RGBA, ByteArray(4) { -1 }, false, GL_RGBA8)
    }

    // ---------------------------------------------------------------- light
    private fun light() {
        DayCycle.update(Layers.hour)
        DayCycle.sunDir.copyInto(sunDir); DayCycle.sunCol.copyInto(sunCol); DayCycle.horizon.copyInto(fogCol); DayCycle.zenith.copyInto(zenith)
        DayCycle.skyAmb.copyInto(skyAmb); DayCycle.groundAmb.copyInto(groundAmb)
        winLit = DayCycle.windows; stars = DayCycle.stars; dusk = DayCycle.dusk; exposure = DayCycle.exposure
    }

    private fun common(p: Program) {
        p.mat4("uVP", vp); p.mat4("uMirror", ident)
        p.vec3("uSunDir", sunDir); p.vec3("uSunCol", sunCol); p.vec3("uSkyAmb", skyAmb); p.vec3("uGroundAmb", groundAmb)
        p.vec3("uFogCol", fogCol); p.vec3("uSkyZenith", zenith)
        val far = Layers.drawDistance
        if (Layers.fog) { p.f("uFogDens", 1f / (far * 1.25f)); p.f("uFogStart", far * 0.5f); p.f("uFogEnd", far * 0.97f) }
        else { p.f("uFogDens", 0f); p.f("uFogStart", 1e6f); p.f("uFogEnd", 2e6f) }
        p.f("uWet", 0f); p.vec3("uCam", camX, camY, camZ); p.f("uTime", time)
        p.f("uClipZ", -1000f); p.f("uWinLit", winLit)
        glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, shadowDummy.tex); p.i("uShadow", 2)
        glActiveTexture(GL_TEXTURE9); glBindTexture(GL_TEXTURE_2D, shadowDummy.tex); p.i("uShadowB", 9)
        val arr = if (Layers.textures) texArr else whiteArr
        glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D_ARRAY, arr[0]); p.i("uAlb", 3)
        glActiveTexture(GL_TEXTURE4); glBindTexture(GL_TEXTURE_2D_ARRAY, arr[1]); p.i("uNrm", 4)
        p.mat4("uLightVP", ident); p.mat4("uLightVPB", ident); p.f("uShadowOn", 0f)
    }

    // ---------------------------------------------------------------- one frame
    /** Updates and draws the city into the scene target; `overlays` draws on top (selection, heads, colours) before
     *  the picture is tone-mapped to the window. */
    fun frame(dt: Float, cam: Camera, w: Int, h: Int, overlays: () -> Unit) {
        time += dt
        width = w; height = h
        camX = cam.x; camY = cam.y; camZ = cam.z
        val view = cam.view()
        val proj = Mat4.perspective(Math.toRadians(cam.fov.toDouble()).toFloat(), w.toFloat() / max(1, h), 0.3f, 9000f)
        vp = Mat4.mul(proj, view)
        light()
        streamer.radius = Layers.drawDistance
        val f = cam.forward()
        streamer.update(cam.x, cam.y, f[0], f[1], 4)
        moored?.update(cam.x, cam.y, 260f)
        try { live?.update(dt, cam.x, cam.y) } catch (e: Throwable) { }

        val sc = scene?.takeIf { it.w == w && it.h == h } ?: run { scene?.release(); Target(max(64, w), max(64, h), true, true).also { scene = it } }
        sc.bind()
        glEnable(GL_DEPTH_TEST); glDisable(GL_CULL_FACE); glDisable(GL_BLEND); glDepthMask(true)
        glClearColor(fogCol[0], fogCol[1], fogCol[2], 1f)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        if (Layers.sky) drawSky()
        drawCity()
        if (Layers.water) drawWater()
        overlays()
        // tone map to the window
        glDisable(GL_DEPTH_TEST)
        glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, w, h)
        compP.use()
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, sc.tex); compP.i("uScene", 0)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, sc.tex); compP.i("uBloom", 1)
        glUniform2f(compP.loc("uTexel"), 1f / sc.w, 1f / sc.h); compP.f("uExposure", 0.85f * exposure)
        compP.f("uSharpen", 0.2f); compP.f("uBloomK", 0f); compP.f("uWasted", 0f); compP.f("uBlack", 0f)
        skyTri?.draw()
        glEnable(GL_DEPTH_TEST)
    }

    /** the scene target of the last frame (the picking pass reuses its size) */
    val target: com.blazebaal.venice.render.Target? get() = scene

    private fun drawSky() {
        glDepthMask(false)
        sky.use(); sky.mat4("uInvVP", Mat4.invert(vp)); sky.vec3("uSunDir", sunDir); sky.vec3("uFogCol", fogCol)
        sky.vec3("uSkyZenith", zenith); sky.vec3("uSunCol", sunCol)
        sky.f("uMirrorSky", 0f); sky.f("uTime", time)
        sky.f("uStars", stars); sky.f("uDusk", dusk); sky.vec3("uTrueSun", DayCycle.trueSun)
        sky.f("uCloudCover", 0.4f); sky.f("uHazeH", (34f / Layers.drawDistance).coerceIn(0.02f, 0.25f)); sky.vec2("uWind", 1f, 0.375f)
        skyTri?.draw()
        glDepthMask(true)
    }

    val visible = ArrayList<GpuTile>()
    private fun drawCity() {
        visible.clear()
        for (t in streamer.tiles.values) if (hypot(t.cx - camX, t.cy - camY) < Layers.drawDistance + 182) visible.add(t)
        visible.sortBy { (it.cx - camX) * (it.cx - camX) + (it.cy - camY) * (it.cy - camY) }
        if (Layers.ground) {
            ground.use(); common(ground); ground.i("uMask", 0); ground.i("uClass", 1)
            for (t in visible) {
                if (t.maskTex == 0) continue
                glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, t.maskTex)
                glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, t.classTex)
                ground.f("uMarshPass", 0f); ground.mat4("uModel", t.groundModel); groundQuad?.draw()
                if (t.hasMarsh) { ground.f("uMarshPass", 1f); ground.f("uGrassR", 0f); ground.mat4("uModel", t.marshModel); groundQuad?.draw() }
            }
        }
        if (Layers.buildings) {
            facade.use(); common(facade); facade.f("uLodSplit", 0f)
            for (t in visible) { val m = (if (t.full) t.facade else t.lod) ?: continue; facade.mat4("uModel", t.model); m.draw() }
        }
        generic.use(); common(generic)
        generic.f("uFadeDist", 0f); generic.f("uDither", 0f); generic.f("uPaintOn", 0f); generic.i("uDentN", 0)
        generic.i("uAtlas", 6); generic.i("uSign", 8)
        if (Layers.buildings) for (t in visible) { if (!t.full) continue; t.generic?.let { generic.mat4("uModel", t.model); it.draw() } }
        if (Layers.details) for (t in visible) { if (!t.full) continue; t.detail?.let { generic.mat4("uModel", t.model); it.draw() } }
        if (Layers.vegetation) for (t in visible) { if (!t.full) continue; t.vegetation?.let { generic.mat4("uModel", t.model); it.draw() } }
        if (Layers.stops) stopExtras?.let { generic.mat4("uModel", ident); it.draw() }
        glActiveTexture(GL_TEXTURE8); glBindTexture(GL_TEXTURE_2D, if (signTex != 0) signTex else white)
        for (l in placed) {
            if (l.removed || !groupOn(l.group)) continue
            val d = hypot(l.x - camX, l.y - camY)
            if (d > Layers.drawDistance + l.r) continue
            glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, if (Layers.textures && l.atlas != 0) l.atlas else white)
            glUniform4f(generic.loc("uSignRect"), l.signRect[0], l.signRect[1], l.signRect[2], l.signRect[3])
            generic.mat4("uModel", l.model)
            (if (d - l.r * 0.5f > 260f) l.far ?: l.mesh else l.mesh).draw()
        }
        if (Layers.waterbuses) live?.let { lv ->
            val out = FloatArray(16)
            for (b in lv.visibleBoats) {
                val d = hypot(b.px - camX, b.py - camY)
                if (d > Layers.drawDistance) continue
                val vm = (if (d > 90f) fleetLod[b.kind.ordinal] else null) ?: fleetMeshes[b.kind.ordinal] ?: continue
                lv.model(b, time, 0.3f, out)
                generic.mat4("uModel", out); vm.draw()
            }
        }
        if (Layers.moored) moored?.let { mb ->
            mb.draw(generic, camX, camY, time, 0.3f, 260f, 60f, false) { _, _, _ -> true }
            generic.f("uPaintOn", 0f); generic.f("uDither", 0f)
        }
    }

    fun groupOn(g: String) = when (g) { "Landmarks" -> Layers.landmarks; "Bridges" -> Layers.bridges; "Pontoons" -> Layers.stops; else -> true }

    private fun drawWater() {
        waterP.use(); common(waterP)
        waterP.vec3("uCenter", floor(camX / 40f) * 40f, floor(camY / 40f) * 40f, 0f); waterP.f("uWaveAmp", 0.3f)
        glActiveTexture(GL_TEXTURE10); glBindTexture(GL_TEXTURE_2D, waterN); waterP.i("uWaterN", 10)
        waterP.f("uReflOn", 0f)
        glActiveTexture(GL_TEXTURE5); glBindTexture(GL_TEXTURE_2D, white); waterP.i("uRefl", 5)
        glUniform2f(waterP.loc("uScreen"), width.toFloat(), height.toFloat())
        flatWater?.let { m -> waterP.mat4("uModel", Mat4.translation(camX, camY, 0f)); m.draw() }
    }
}
