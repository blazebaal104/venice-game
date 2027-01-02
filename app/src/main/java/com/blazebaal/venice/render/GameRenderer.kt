// Main GL renderer + game loop.
// Per frame: boat shadow (small, every frame; the city shadow map is cached and only redrawn when
// the shadowed area moves) -> mirrored reflection (low res, near city only) -> HDR scene at an internal resolution
// that adapts to hold the target frame rate -> bloom -> filmic tone map + FXAA, upscaled to the screen.
package com.blazebaal.venice.render

import android.content.Context
import android.opengl.GLES30.*
import android.opengl.GLSurfaceView
import com.blazebaal.venice.jobs.StationVisit
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.*
import com.blazebaal.venice.jobs.Jobs
import com.blazebaal.venice.live.Weather
import com.blazebaal.venice.ui.Screen
import com.blazebaal.venice.ui.Events
import com.blazebaal.venice.ui.Controls
import com.blazebaal.venice.ui.GameState
import com.blazebaal.venice.ui.Settings
import com.blazebaal.venice.Bench
import com.blazebaal.venice.Reports
import com.blazebaal.venice.SelfTest
import java.io.DataInputStream
import java.util.zip.InflaterInputStream
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

/** a hand-built model in the world; `far`: its light far-away version (tools/lod/decimate.py), `r`: bounding radius (m) */
class Landmark(val mesh: Mesh?, val model: FloatArray, val x: Float, val y: Float, private val tex: Int, val signRect: FloatArray = floatArrayOf(0f, 0f, 0f, 0f),
               val far: Mesh? = null, val r: Float = 30f,
               /** the hand-built monuments (landmarks.txt): their models are on the GPU only while near enough to be
                *  drawn (see LmModel) - instead of the plain mesh / far fields */
               val fullM: LmModel? = null, val lodM: LmModel? = null,
               /** its distance levels (core/LodSteps): the ones after `far`, streamed or (the stops', the bridges', shared) always there; the close-up pieces */
               val steps: LodSteps? = null, val lowM: List<LmModel> = emptyList(), val low: List<Mesh?> = emptyList(), val fine: List<LmModel> = emptyList(),
               /** its models serve other places too (the bridges' kit): streamed by the nearest of them all */
               val shared: Boolean = false, /** its picture sheet, when it comes and goes with the distance */ val sheet: LmAtlas? = null) {
    val atlas: Int get() = sheet?.id ?: tex
    /** level 0 the full model, 1 the light one, 2... lighter still; null: not on the GPU */
    fun level(k: Int): Mesh? = if (k == 0) nearMesh else if (k == 1) farMesh else lowM.getOrNull(k - 2)?.mesh ?: low.getOrNull(k - 2)
    /** level [k], or while it isn't loaded the nearest that is, a lighter one first */
    fun levelOr(k: Int): Mesh? { val n = (steps?.at?.size ?: 1); for (i in k..n) level(i)?.let { return it }; for (i in k - 1 downTo 0) level(i)?.let { return it }; return null }
    private val c = kotlin.math.sqrt(model[0] * model[0] + model[1] * model[1]).coerceAtLeast(1e-4f)
    /** world -> the model's own coordinates (turned and moved only) */
    fun ownX(px: Float, py: Float) = ((px - model[12]) * model[0] + (py - model[13]) * model[1]) / c
    fun ownY(px: Float, py: Float) = (-(px - model[12]) * model[1] + (py - model[13]) * model[0]) / c
    /** metres from (px, py) to it */
    fun away(px: Float, py: Float): Float = steps?.box?.let { LodSteps.toBox(it, ownX(px, py), ownY(px, py)) } ?: max(0f, hypot(x - px, y - py) - r)
    /** the detailed model, if on the GPU now */
    val nearMesh: Mesh? get() = fullM?.mesh ?: mesh
    /** the light model, if on the GPU now */
    val farMesh: Mesh? get() = lodM?.mesh ?: far
    /** what to draw: the light model when [wantFar] (or when the detailed one isn't loaded), else the detailed one
     *  (or the light one while the detailed one is still loading); null: nothing loaded yet */
    fun pick(wantFar: Boolean): Mesh? = if (wantFar) farMesh ?: levelOr(2) else nearMesh ?: farMesh ?: levelOr(2)
}

class GameRenderer(private val ctx: Context) : GLSurfaceView.Renderer {
    private lateinit var world: WorldMap
    lateinit var streamer: TileStreamer; private set
    @Volatile var ready = false; private set
    private lateinit var generic: Program; private lateinit var facade: Program; private lateinit var ground: Program
    private lateinit var genericFull: Program; private lateinit var facadeFull: Program; private lateinit var groundFull: Program; private lateinit var skyFull: Program
    // the fast walls (Shaders.WALL_*): 1 the far model, 2 after dark, 4 cut at the water (the mirror), 8 dissolving into the full shader
    private val wallP = arrayOfNulls<Program>(16)
    private fun wallMake(i: Int, no: MutableList<String>? = null): Program? { val d = arrayOf(if (i and 1 != 0) "FAR" else "", if (i and 2 != 0) "NIGHT" else "", if (i and 4 != 0) "MIRROR" else "", if (i and 8 != 0) "SPLIT" else "")
        if (wallNo and (1 shl i) != 0) return null
        return try { if (SelfTest.refuseFast) throw RuntimeException("walls $i: refused by the test"); Program(Shaders.with(Shaders.WALL_VS, *d), Shaders.with(Shaders.WALL_FS, *d), "walls $i").also { wallP[i] = it } }
            catch (e: Throwable) { wallNo = wallNo or (1 shl i); android.util.Log.e("Venice", "without walls $i", e); no?.add((e.message ?: "walls $i").take(160)); null } }
    /** those this phone won't have (a bit each): asked for once, not every frame */ private var wallNo = 0
    private fun wallProg(far: Boolean, mirror: Boolean, split: Boolean): Program? {
        val dark = litNow()
        val i = (if (far) 1 else 0) or (if (dark) 2 else 0) or (if (mirror) 4 else 0) or (if (split) 8 else 0); return wallP[i] ?: wallMake(i) }
    /** the programs already given this pass's uniforms (wallFor), and the one in use */
    private val wallBegun = ArrayList<Program>(4); private var wallNow: Program? = null
    /** the program for a chunk's walls: the fast one, or [old] in the industrial west (its cladding, doors and decks are only there) */
    private fun wallFor(t: GpuTile, old: Program, far: Boolean, mirror: Boolean, split: Float, vp: FloatArray, mir: FloatArray, clipZ: Float, shadows: Boolean): Program {
        val f = fastP; val q = if (t.ox < -1400f || f == null || !Bench.on("fastwall")) old else if (old === facadeFull) f.facadeEast else if (old === f.facadeOpaque) f.facadeEastOpaque else wallProg(far, mirror, split > 0f) ?: old
        if (q !== wallNow) { wallNow = q; q.use(); if (wallBegun.none { it === q }) { wallBegun.add(q); common(q, vp, mir, clipZ, shadows); q.f("uLodSplit", split) } }
        return q
    }
    private fun wallPass() { wallBegun.clear(); wallNow = null }
    /** The pixel-saving programs; one a phone refuses is the old program it stands in for. Never `lateinit`: on the phones that went without, even
     *  comparing with one closed the game (build 640, Galaxy A15: `w === waterFast` in the fallback). Whoever wants one asks [fastP], which may be null.
     *  ...Opaque: without a single discard, for what can't dissolve (Shaders.opaque); East: the full walls without the west's industry; ...Day: no lamps */
    private class FastPrograms(var facadeEast: Program, var facadeEastOpaque: Program, var genericOpaque: Program, var facadeOpaque: Program, val genericLowOpaque: Program, val facadeLowOpaque: Program,
                               val genericLowDay: Program, val genericLowDayOpaque: Program, val groundLowDay: Program, val skyFast: Program, val waterFast: Program, val mobileLdr: Program)
    private var fastP: FastPrograms? = null
    /** what only the full graphics draw with, still to be compiled: while the game loads if they are on, else when they are switched on, one a
     *  frame. A Galaxy A16 plays in Semplice and never needs any of it: three of them are the longest shaders there are */
    private val fullTodo = java.util.ArrayDeque<() -> Unit>()
    private fun fullNext() { fullTodo.poll()?.invoke() }
    private lateinit var genericLow: Program; private lateinit var facadeLow: Program; private lateinit var groundLow: Program; private lateinit var skyLow: Program
    private var fast = false; private var day = false
    /** the pixel-saving programs can be trusted on this phone. They draw the same picture as the ones they stand in for: if a
     *  driver won't compile one, or the game died twice in a row within its first frames with them on (this build), the old ones are used */
    private var fastOk = false; private var fastFrames = 0
    private suspend fun SequenceScope<Unit>.fastPrograms() {
        fullTodo.clear(); for (q in listOf(genericFull, facadeFull, groundFull, water, skyFull)) fullTodo.add { q.build() }
        val p = ctx.getSharedPreferences("reports", Context.MODE_PRIVATE)
        // only a driver that crashed counts: the player leaving, the system wanting the memory or a fault of the game's own say nothing about shaders
        val tries = if (driverDied()) p.getInt(FAST_KEY, 0) else 0; fastFrames = 0; fastP = null; val no = ArrayList<String>()
        if (tries >= 2) no.add("two starts in a row died in the driver")
        else {
            // one that is refused is replaced by the program it stands in for: the same picture, a little slower
            fun make(old: Program, vs: String, fs: String, n: String): Program = try { if (SelfTest.refuseFast) throw RuntimeException("$n: refused by the test"); Program(vs, fs, n) }
                catch (e: Throwable) { android.util.Log.e("Venice", "without $n", e); no.add((e.message ?: e.javaClass.simpleName).take(160)); old }
            val low = Shaders.GENERIC_LOW_FS
            // (the full walls' and props' versions come with the full set: until then they are the ones they stand in for)
            val g0 = make(genericLow, Shaders.STD_VS, Shaders.opaque(low), "generic-low, whole"); yield(Unit)
            val f0 = make(facadeLow, Shaders.FACADE_VS, Shaders.opaque(Shaders.FACADE_LOW_FS), "facade-low, whole"); yield(Unit)
            val g1 = make(genericLow, Shaders.STD_VS, Shaders.with(low, "DAY"), "generic-low, day"); yield(Unit)
            val g2 = make(genericLow, Shaders.STD_VS, Shaders.with(low, "DAY", "OPAQUE"), "generic-low, day, whole"); yield(Unit)
            val f = FastPrograms(facadeFull, facadeFull, genericFull, facadeFull, g0, f0, g1, g2,
                make(groundLow, Shaders.GROUND_VS, Shaders.with(Shaders.GROUND_LOW_FS, "DAY"), "ground-low, day"), make(skyLow, Shaders.SKY_FAST_VS, Shaders.SKY_FAST_FS, "sky-fast"),
                make(waterSimple, Shaders.WATER_FLAT_VS, Shaders.WATER_FAST_FS, "water-fast"), make(mobileComposite, Shaders.POST_VS, Shaders.MOBILE_LDR_FS, "final picture, light")); yield(Unit)
            fullTodo.add { f.facadeEast = make(facadeFull, Shaders.FACADE_VS, Shaders.with(Shaders.FACADE_FS, "EAST"), "facade, east") }
            fullTodo.add { f.facadeEastOpaque = make(facadeFull, Shaders.FACADE_VS, Shaders.with(Shaders.FACADE_FS, "EAST", "OPAQUE"), "facade, east, whole") }
            fullTodo.add { f.genericOpaque = make(genericFull, Shaders.STD_VS, Shaders.opaque(Shaders.GENERIC_FS), "generic, whole") }
            fullTodo.add { f.facadeOpaque = make(facadeFull, Shaders.FACADE_VS, Shaders.opaque(Shaders.FACADE_FS), "facade, whole") }
            wallP.fill(null); wallNo = 0; for (i in intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 10)) { wallMake(i, no); yield(Unit) }
            fastP = f
        }
        fastOk = fastP != null; fastWhy = no.joinToString("\n")
        if (fastOk) p.edit().putInt(FAST_KEY, tries + 1).commit()          // written now: a driver that dies takes the game with it
        Bench.fastWalls = fastOk && wallP.any { it != null }; Bench.fastWhy = fastWhy
        // a phone that goes without is slower for good: the owner has to hear of it, with the driver's own words, once a build
        if (no.isNotEmpty() && !SelfTest.refuseFast && p.getInt("fastTold", 0) != com.blazebaal.venice.BuildConfig.VERSION_CODE) { p.edit().putInt("fastTold", com.blazebaal.venice.BuildConfig.VERSION_CODE).apply()
            try { Reports.log(ctx, Reports.base(ctx, "exit").put("title", "fast shaders refused").put("body", "${no.size} refused\n$fastWhy".take(5000))) } catch (_: Exception) { } }
    }
    /** did the last run end in a native crash? (true as well where Android can't say) */
    private fun driverDied(): Boolean { if (android.os.Build.VERSION.SDK_INT < 30) return true
        return try { (ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()?.reason == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE } catch (_: Exception) { true } }
    private var fastWhy = ""
    /** 200 frames on the water: they work here */
    private fun fastProven() { if (fastOk && ++fastFrames == 200) fastTrusted(ctx) }
    /** any lamp, lit window or searchlight on */
    private fun litNow() = lampLit > 0f || winLit > 0f || headP[3] > 0f || head2P[3] > 0f || blGlowP[3] > 0f
    /** the programs this frame draws with: the full set, or the cheap one in "Semplice" */
    private fun selectPrograms() {
        val low = Settings.simple
        // by day the light look has no lamps to work out (Shaders, DAY); the pixel-saving sky, water and final picture go with it
        val F = fastP; fast = low && F != null && Bench.on("fastpix"); day = fast && !litNow()
        generic = if (low) (if (day) F!!.genericLowDay else genericLow) else genericFull; facade = if (low) facadeLow else facadeFull
        ground = if (low) (if (day) F!!.groundLowDay else groundLow) else groundFull; sky = if (low) (if (fast) F!!.skyFast else skyLow) else skyFull
    }
    private lateinit var water: Program; private lateinit var sky: Program; private lateinit var depth: Program
    private lateinit var sprayP: Program
    private lateinit var brightP: Program; private lateinit var blurP: Program; private lateinit var compP: Program
    private lateinit var mobileComposite: Program
    private var groundQuad: Mesh? = null; private var waterNear: WaterMesh? = null; private var waterMid: WaterMesh? = null; private var waterFar: WaterMesh? = null
    private var skyTri: Mesh? = null; private var boatMesh: Mesh? = null
    private val landmarks = ArrayList<Landmark>()
    private var texArr = IntArray(2)
    private lateinit var boat: Boat
    private val fx = Effects()
    private lateinit var sprayMesh: InstMesh
    private val sprayData = FloatArray(Effects.MAX_P * 8)

    private var npcPress = 0f
    private var waterN = 0; private var foamT = 0

    private var width = 1; private var height = 1
    private var scale = 0.85f; private var targetsScale = -1f; private var targetsSimple = false; private var reflScaleNow = -1f
    private var scene: Target? = null; private var refl: Target? = null; private var bloomA: Target? = null; private var bloomB: Target? = null
    private lateinit var cityShadow: ShadowMap; private lateinit var boatShadow: ShadowMap
    private var lightVP = Mat4.identity(); private var lightVPB = Mat4.identity()
    private var shadowCx = Float.NaN; private var shadowCy = Float.NaN; private var shadowVersion = -1
    private val mirror = Mat4.identity().also { it[10] = -1f }
    private val ident = Mat4.identity()
    private val visible = ArrayList<GpuTile>(128)

    private var lastNs = 0L; private var time = 0f
    private var fpsAcc = 0f; private var fpsN = 0
    private val scaler = com.blazebaal.venice.core.ResScaler()
    private var camX = 0f; private var camY = 0f; private var camZ = 3f
    private var camOffX = Float.NaN; private var camOffY = 0f; private var camOffZ = 0f
    /** the helm view's pitch: + looking down, - up (radians) */
    /** looking a little down by default: the dash and the wheel in the lower part of the view, the water above, like a
     *  real driver's eyes (it was 0.1: the gauges sat on the screen's bottom edge) */
    private var helmPitch = 0.30f
    private var camSYaw = 0f; private var camYawOff = 0f; private var camPitch = 0.2f; private var camDist = 8f; private var camFov = 56f
    private var distance = 0.0

    // lighting (linear HDR): Venetian late-afternoon sun from the south-west
    private val afternoonSun = run { val az = Math.toRadians(228.0); val el = Math.toRadians(32.0); floatArrayOf((sin(az) * cos(el)).toFloat(), (cos(az) * cos(el)).toFloat(), sin(el).toFloat()) }
    /** the light of this moment (render/DayCycle), or the fixed afternoon with "Sempre giorno" */
    private val sunDir = afternoonSun.copyOf()
    private var lightInit = false
    private val sunClear = floatArrayOf(3.3f, 2.95f, 2.45f)
    private val sunCol = sunClear.copyOf()
    private val skyAmb = floatArrayOf(0.34f, 0.42f, 0.56f)
    private val rain by lazy { Rain() }
    private var wet = 0f; private var rainNow = 0f; private var firstWet = true; private var flash = 0f; private var nextBolt = 6f; private var boltT = -1f
    private val groundAmb = floatArrayOf(0.20f, 0.18f, 0.15f)
    // clear-day values; blended towards overcast / fog by the live weather every frame
    private val fogClear = floatArrayOf(0.62f, 0.68f, 0.76f); private val fogGrey = floatArrayOf(0.66f, 0.68f, 0.70f)
    private val zenithClear = floatArrayOf(0.16f, 0.30f, 0.62f); private val zenithGrey = floatArrayOf(0.42f, 0.46f, 0.52f)
    private val fogGreyDay = fogGrey.copyOf(); private val zenithGreyDay = zenithGrey.copyOf()
    private val fogCol = fogClear.copyOf()
    private val zenith = zenithClear.copyOf()
    private var fogDens = 1f / 640f
    private var fogStart = 400f; private var fogEnd = 640f
    /** = Settings.renderDistance, read once per frame */
    private var drawDist = 640f
    private var lowRamDevice=false
    private var tripTime = 0f; private var topKmh = 0f

    // ================================================================ boot: one step per frame, with progress
    // Everything is loaded in small steps spread over frames (the loading screen animates meanwhile and memory never
    // peaks with several big things decoded at once). Effects that fail to build are switched off, never fatal.
    private var bootStep = 0
    private var mapEdits = MapEdits()
/** a stage of the loading. It hands the screen back (`yield`) between one thing and the next: Android waits for this thread
     *  whenever the window changes or the game goes to the background, and after five seconds calls the game frozen (build 767, a Nothing A001T) */
    private fun stage(label: String, run: suspend SequenceScope<Unit>.() -> Unit) = label to run
        private val boot: List<Pair<String, suspend SequenceScope<Unit>.() -> Unit>> = listOf(
        stage("Leggo la mappa di Venezia") {
            Ahead.now?.close(); Ahead.now = Ahead(ctx.applicationContext, bootMeshes(), (Runtime.getRuntime().availableProcessors() - 2).coerceIn(1, 3), if (deviceRamMb() in 1..4500) 3 else 6)
            NoiseTex.start()            // baked on two threads while the rest loads (render/NoiseTex)
            // one map for as long as the app lives: a page made again finds it there, and whatever still held the old page's (route planners, the jobs) holds this same one
            world = oneWorld ?: MapData.shared { ctx.assets.open("venice.map") }.let { m -> mapCrc = m.crc; WorldMap(m).also { oneWorld = it } }
            // the approved changes from the map editor (core/MapEdits): tiles, landmarks, bridges, pontoons
            com.blazebaal.venice.SelfTest.canalViews = { try { ctx.assets.open("selftest/canali.txt").bufferedReader().readLines().filter { it.isNotBlank() }.map { it.split(" ") } } catch (e: Exception) { emptyList() } }
            mapEdits = try { ctx.assets.open("map_edits.txt").bufferedReader().readText().let { MapEdits.parse(it) } } catch (e: Exception) { MapEdits() }
            if (mapEdits.objects.isNotEmpty()) world.edits = mapEdits
            val map = world.map
            GameState.minX = map.minX; GameState.minY = map.minY; GameState.lat0 = map.lat0; GameState.lon0 = map.lon0
            try { com.blazebaal.venice.jobs.FishingRun.load(ctx.assets, map.lat0, map.lon0, ctx) } catch (e: Exception) { android.util.Log.e("Venice", "fishing data", e) }
        },
        stage("Preparo la cache dei quartieri") {
            // meshed tiles are cached on the phone; the key changes with the map data and with every app build
            val crc = mapCrc
            // the key no longer has the app build in it: an update keeps the phone's cache unless the mesher changed
            // (and most tiles come pre-baked in the APK anyway)
            streamer = TileStreamer(world, Settings.renderDistance, TileCache(ctx.filesDir, "${java.lang.Long.toHexString(crc)}-m$MESHER_VERSION-e${java.lang.Long.toHexString(mapEdits.hash())}", ctx.assets))
            // a phone with 4 GB (Galaxy A15, Tab S6 Lite) ran out of memory with 8 tiles decoding at once: fewer there
            val ram=deviceRamMb(); lowRamDevice=ram in 1..4500
            streamer.maxInFlight = when (ram) { in 1..4999 -> 2; in 5000..7999 -> 4; else -> 6 }
        },
        stage("Compilo gli shader della città") {
            // the cheap set: "Semplice" draws everything with them, and the far chunks always do
            genericLow = Program(Shaders.STD_VS, Shaders.GENERIC_LOW_FS, "generic-low"); yield(Unit)
            facadeLow = Program(Shaders.FACADE_VS, Shaders.FACADE_LOW_FS, "facade-low"); yield(Unit)
            groundLow = Program(Shaders.GROUND_VS, Shaders.GROUND_LOW_FS, "ground-low"); yield(Unit)
            // the full set only where it is drawn with (fullPrograms)
            genericFull = Program(Shaders.STD_VS, Shaders.GENERIC_FS, "generic", later = true); generic = genericFull
            facadeFull = Program(Shaders.FACADE_VS, Shaders.FACADE_FS, "facade", later = true); facade = facadeFull
            groundFull = Program(Shaders.GROUND_VS, Shaders.GROUND_FS, "ground", later = true); ground = groundFull
        },
        stage("Compilo acqua e cielo") {
            water = Program(Shaders.WATER_VS, Shaders.WATER_FS, "water", later = true)
            waterSimple = Program(Shaders.WATER_FLAT_VS, Shaders.WATER_FLAT_FS, "water-flat"); yield(Unit)
            skyFull = Program(Shaders.SKY_VS, Shaders.SKY_FS, "sky", later = true); sky = skyFull
            skyLow = Program(Shaders.SKY_VS, Shaders.SKY_LOW_FS, "sky-low")
            depth = Program(Shaders.DEPTH_VS, Shaders.DEPTH_FS, "depth")
        },
        stage("Compilo luce ed effetti") {
            sprayP = Program(Shaders.SPRAY_VS, Shaders.SPRAY_FS, "spray"); yield(Unit)
            brightP = Program(Shaders.POST_VS, Shaders.BRIGHT_FS, "bright")
            blurP = Program(Shaders.POST_VS, Shaders.BLUR_FS, "blur")
            compP = Program(Shaders.POST_VS, Shaders.COMPOSITE_FS, "composite")          // (the menu's, in every mode)
            mobileComposite = Program(Shaders.POST_VS, Shaders.MOBILE_FS, "mobile composite")
            dimP = Program(Shaders.POST_VS, Shaders.DIM_FS, "dim"); stageP = Program(Shaders.POST_VS, Shaders.STAGE_FS, "stage")
            copyP = Program(Shaders.POST_VS, Shaders.COPY_FS, "copy"); yield(Unit)
            fastPrograms()
            if (!Settings.simple) while (fullTodo.isNotEmpty()) { fullNext(); yield(Unit) }
            smokeP = try { Program(Shaders.SMOKE_VS, Shaders.SMOKE_FS, "smoke") } catch (e: Throwable) { android.util.Log.e("Venice", "smoke off", e); null }
            blastP = try { Program(Shaders.BLAST_VS, Shaders.BLAST_FS, "blast") } catch (e: Throwable) { android.util.Log.e("Venice", "blast off", e); null }; yield(Unit)
            blastT = loadAtlasBitmap("fx/blast_atlas.png")

        },
        stage("Carico pietra, intonaco e legno") { with(TexArrays) { load(ctx, L.COUNT, if (Settings.texQuality == 0) 1 else 0, texArr) } },
        stage("Preparo ombre e acqua") {
            NoiseTex.upload()
            cityShadow = ShadowMap(1); boatShadow = ShadowMap(1)
            shadowStamp = 0L
            groundQuad = Mesh(floatArrayOf(0f, 0f, 0f, 256f, 0f, 0f, 256f, 256f, 0f, 0f, 0f, 0f, 256f, 256f, 0f, 0f, 256f, 0f), 3, intArrayOf(3))
            skyTri = Mesh(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f), 2, intArrayOf(2))
            // Fine grid near the camera for ambient chop, coarser rings outside.
            waterNear = WaterMesh(LagoonGrid(56f, 0.5f, 0f, 8), LagoonGrid(56f, 0.5f, 0f, 8, coarse = true)).also { nearBlocks = it.blocks }
            waterMid = WaterMesh(LagoonGrid(160f, 2f, 56f, 8)).also { midBlocks = it.blocks }
            waterFar = WaterMesh(LagoonGrid(1000f, 40f, 160f, 1))
            sprayMesh = InstMesh(8, intArrayOf(3, 3, 2), Effects.MAX_P)

            waterN = WaterNormals.create()
            foamT = loadData("water/foam.png")
            initWakeTexture(); sprayT = loadData("water/spray.png")
            for (t in intArrayOf(sprayT)) if (t != 0) { glBindTexture(GL_TEXTURE_2D, t); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE) }
            decalP = try { Program(Shaders.DECAL_VS, Shaders.DECAL_FS, "decal") } catch (e: Throwable) { android.util.Log.e("Venice", "wake decals off", e); null }
            sprayDecalMesh = DynMesh(WakeDecals.F, intArrayOf(3, 4), WakeDecals.SPRAY_V * WakeDecals.F)
            trailDecalMesh = DynMesh(WakeDecals.F, intArrayOf(3, 4), WakeDecals.TRAIL_V * WakeDecals.F)
        },
        stage("Varo la tua barca") { loadBoat() },
        stage("San Marco, Rialto e i monumenti") { loadLandmarks() },
        stage("I ponti") { loadBridges() },
        stage("Gli imbarcaderi ACTV") { loadStops() },
        // the taxi's call points: no boat is ever moored in front of one (the taxi moors there)
        stage("I punti dei taxi") { try {
            val pts = CallPoint.parse(ctx.assets.open("taxi_points.txt").bufferedReader().readLines()) + FerryStops.stops.map { CallPoint(it.berthX, it.berthY, it.nx, it.ny, 0, it.name) }
            Obstacles.reserved = listOf(com.blazebaal.venice.core.Pescheria.berth())
            Moorings.keepClear = com.blazebaal.venice.core.Pescheria.clear() + FloatArray(pts.size * 3 + Workshop.SITES.size * 6).also { k -> for ((i, q) in pts.withIndex()) { k[i * 3] = q.x; k[i * 3 + 1] = q.y; k[i * 3 + 2] = 17f }
                // and the water in front of the workshops' doors (the way in and out)
                var o = pts.size * 3
                for (ws in Workshop.SITES) for (d in floatArrayOf(-6f, -22f)) { k[o] = ws.wx(d, 0f); k[o + 1] = ws.wy(d, 0f); k[o + 2] = 16f; o += 3 } }
        } catch (e: Exception) { android.util.Log.e("Venice", "taxi points", e) } },
        stage("Le barene") { grassP = Program(Shaders.GRASS_VS, Shaders.GRASS_FS, "grass"); grass = MarshGrass(world) },
        stage("I gabbiani") { try { gullP = Program(Shaders.GULL_VS, Shaders.GULL_FS, "gulls"); gulls = Gulls(world) } catch (e: Throwable) { android.util.Log.e("Venice", "gulls", e); gullP = null; gulls = null }; SelfTest.townSeen = townSays; try { town = Town(ctx, com.blazebaal.venice.MemTrack.small) } catch (e: Throwable) { android.util.Log.e("Venice", "town", e); town = null } },
        stage("La flotta ACTV") {
            Obstacles.stops = stopBoxes + com.blazebaal.venice.core.Pescheria.box(); LiveBoats.cacheDir = ctx.filesDir
            // the vaporetti plan round the moored boats too (same placement as render/MooredBoats, tile by tile)
            val cat = try { BoatCatalog(ctx.assets.open("boats/catalog.txt").bufferedReader().readLines()) } catch (e: Exception) { null }
            if (cat != null && cat.variants.isNotEmpty()) Navigator.moored = FleetBake.moored(cat)
            LiveBoats.bundled = { try { ctx.assets.open(FleetBake.ASSET) } catch (e: Exception) { null } }
            live = LiveBoats(world); live.same = same; live.setStops(stopList); stopLay = stopList
            for ((i, n) in listOf("motobattello", "motoscafo", "motonave", "lancione").withIndex()) { fleetMeshes[i] = loadMesh("live/$n.mesh"); fleetLod[i] = loadMesh("live/${n}_lod.mesh"); fleetSteps[i] = lodSteps("live/$n"); fleetLow[i] = lowMeshes("live/$n") }

            smokeMesh = InstMesh(6, intArrayOf(3, 3), LiveBoats.MAX_SMOKE)
        },
        // the routes today's timetable needs: baked into the app, or planned here once (in the background, the loading
        // screen waits for them in bootFrame) - never while playing
        stage(ROUTES) {},
        stage("Le barche ormeggiate") { moored = MooredBoats(ctx, world).also { it.init { a -> loadAtlasBitmap(a) }; SelfTest.boats = it } },
        stage("Le barche in giro") {
            // people going about their day by boat (core/NpcRunner), on the moored boats' hulls
            val mb = moored
            if (mb != null && mb.catalog.variants.isNotEmpty()) {
                val actv = try { ctx.assets.open("landmarks/actv.txt").bufferedReader().use { it.readLines() } } catch (e: Exception) { emptyList() }
                com.blazebaal.venice.online.Lobby.traffic = Traffic.VERSION
                npcBoats = NpcRunner(world, mb.catalog, Destinations.build(Places.named(world.map.lat0, world.map.lon0), actv)).also { it.clock = trafficClock; it.start(); SelfTest.traffic = it }
            }
        },
        // what appears while one plays, ready before: each of these was compiled the first time it was seen, and the picture stood still for it
        stage("Ultimi ritocchi") {
            val low = Settings.simple; val t = TownShaders.fs(low)
            val all = arrayListOf(Triple(TownShaders.vs(), t, "town people"), Triple(TownShaders.vs("FAR"), t, "town far"), Triple(TownShaders.vs("PROP"), t, "town things carried"), Triple(TownShaders.THING_VS, TownShaders.thingFs(low), "town shops"),
                Triple(Shaders.GLOW_VS, Shaders.GLOW_FS, "glow"), Triple(Rain.VS, Rain.FS, "rain"), Triple(Shaders.TINT_VS, Shaders.TINT_FS, "tint"), Triple(HelmParts.VS, HelmParts.FS, "helm parts"), Triple(DashRender.VS, DashRender.FS, "dash"),
                Triple(DashRender.VS, DashRender.GLASS_FS, "dash glass"), Triple(CharacterStudio.VS, CharacterStudio.FS, "driver"), Triple(Beacon.VS, Beacon.FS, "beacon"), Triple(HeliScene.VS, HeliScene.FS, "rotor"), Triple(MenuScene.VS, MenuScene.FS, "menu"))
            if (!low) all.add(Triple(Shaders.POST_VS, EyeMeter.METER_FS, "eye"))
            for ((vs, fs, n) in all) { Program.warm(vs, fs, n); yield(Unit) }
        },
        stage("Metto in acqua") {
            boat = back?.let { Boat(it[0], it[1], it[2]) } ?: Boat(SPAWN_X, SPAWN_Y, SPAWN_H); back = null
            // a shift the old page had begun: its boat, its people and its fares went with that page
            if (com.blazebaal.venice.jobs.JobBook.active != null) { try { endJob() } catch (e: Throwable) { android.util.Log.e("Venice", "old shift", e); com.blazebaal.venice.jobs.JobBook.active = null }; Events.post("TURNO FINITO", Events.INFO, "Il telefono aveva chiuso il gioco nello sfondo") }
            Obstacles.stops = stopBoxes + com.blazebaal.venice.core.Pescheria.box()
            findWater()
            camX = boat.x - 9f; camY = boat.y; camZ = 3.2f
        },
    )

    /** this renderer has had its context */ private var used = false; /** and lost it */ @Volatile private var gone = false
    /** Android took the GL context away while the game was in the background (short of memory). Some two hundred meshes, textures and programs
     *  went with it; one forgotten name drew from nothing and closed the game 20 s after coming back. So nothing is mended here: the
     *  page is made again with a new renderer, and the boat is put back where it was */
    private fun goneContext() {
        if (gone) return
        gone = true; if (ready) back = floatArrayOf(boat.x, boat.y, boat.heading)
        ready = false; GameState.bootProgress = 0f; GameState.bootStage = boot[0].first; GameState.booted = false
        quitCity(); android.util.Log.w("Venice", "the GL context went: a new page"); (ctx as? android.app.Activity)?.let { a -> a.runOnUiThread { a.recreate() } }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        Bench.contextCreated()
        Program.current = 0
        latest = this
        if (Bench.uncap) try { android.opengl.EGL14.eglSwapInterval(android.opengl.EGL14.eglGetCurrentDisplay(), 0) } catch (_: Exception) { }
        // a new GL context (first start, or the old one was lost): everything is rebuilt, step by step
        if (used) { goneContext(); return }
        used = true; ready = false; bootStep = 0; bootRun = null; routesThread = null; BootLog.start(ctx)
        quitCity(); com.blazebaal.venice.MemTrack.vboClear(); TexBook.lost(); PeopleTex.lost(); Program.lost(); canalLight.lost()           // (its buffers went with the context)
        // GL names from the lost context must never be deleted in the replacement context.
        if (!sceneBad) scenes.lost(); cams?.lost(); cams = null; camLow = null; keptCity = null; camShot = -1
        scene = null; refl = null; reflLow = null; bloomA = null; bloomB = null; eyeMeter = null; eyeBad = false
        targetsScale = -1f; reflValid = false; shadowCx = Float.NaN
        frzTex = 0; frozen = false; GameState.frozen = false
        frameDue = 0L
        studio?.dropContext(); studio = null
        dealerScene?.lost(); ownHull = null; ownVer = -1; ownOutboard = null; ownOutboardTried = false; propMesh = null; fishing.lost(); ferry.lost(); errandProps = ErrandProps(); ambArt?.dropContext(); ambArt = null; cargoArt?.dropContext(); cargoArt = null; helmParts.lost(); dash.lost()
        rooms?.lost(); roomFolk?.lost(); roomShot.fill(null); roomNo = -1; StationVisit.lostGl()
        wsScene?.lost(); wsCap = null; scopeCap = null; wsCaptured = false; ownLook.lost(); remoteTabArt.lost(); wsDoor = null; ownLabelsVer = -1
        driver?.dropContext(); driver = null; wheelMesh = null
        remoteDrivers.values.forEach { it.dropContext() }; remoteDrivers.clear(); parkedDrivers.forEach { it.dropContext() }; parkedDrivers.clear(); police.lost(); station.lost(); raid.lost(); paneGlass.lost(); inFire.lost(); armScene = null; crew.lost(); folk.lost(); fuelBoats.lost(); races.lost(); raceGlow.lost(); raceFans.lost(); tvHelis.forEach { it.lost() }; tvHelis = emptyList(); tvPilots.clear(); raceBad = false; heli.lost(); gunfight.lost()
        GameState.bootProgress = 0f; GameState.bootStage = boot[0].first; GameState.booted = false
        Etc.halveBig = Settings.texQuality == 0
        glEnable(GL_DEPTH_TEST); glDisable(GL_CULL_FACE)
        Reports.setGpu(ctx, glGetString(GL_RENDERER) ?: "")
        // first start, or the update that brought the far city: choose the look this phone can actually carry
        if (Settings.needsTune) {
            val gpu = (glGetString(GL_RENDERER) ?: "") + " " + (glGetString(GL_VENDOR) ?: "")
            val mi = android.app.ActivityManager.MemoryInfo()
            (ctx.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)?.getMemoryInfo(mi)
            Settings.autoTune(gpu, mi.totalMem / (1024L * 1024L))
            Settings.needsTune = false
            Settings.save(ctx)
            android.util.Log.i("Venice", "tuned for $gpu, ${mi.totalMem / 1048576} MB: simple=${Settings.simple}")
        }
        if (Settings.needsFpsRetune) {
            Settings.needsFpsRetune = false
            val gpu = (glGetString(GL_RENDERER) ?: "") + " " + (glGetString(GL_VENDOR) ?: "")
            val mi = android.app.ActivityManager.MemoryInfo()
            (ctx.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)?.getMemoryInfo(mi)
            if (Settings.fpsTarget == 60 && !Settings.simple && Settings.tier(gpu, mi.totalMem / (1024L * 1024L)) >= Settings.TIER_HIGH) Settings.fpsTarget = 120
            Settings.save(ctx)
        }
    }

    /** the models the loading asks for, in that order (the boat, the monuments, the bridges, the stops) */
    private fun bootMeshes(): List<String> = try {
        fun names(f: String) = ctx.assets.open(f).bufferedReader().useLines { l -> l.filter { it.isNotBlank() && !it.startsWith("#") }.map { it.trim().substringBefore(' ').substringBefore('\t') }.toList() }
        val there = (ctx.assets.list("bridges") ?: emptyArray()).toHashSet(); val out = ArrayList<String>(); out.add("boat.mesh")
        for (n in names("landmarks/landmarks.txt")) if (!n.startsWith("z_")) out.add("landmarks/$n.mesh")
        // (a bridge's light models are read with it: five hundred small files, and opening one after another was most of the wait)
        for (n in names("bridges/bridges.txt").distinct()) { out.add(if (n.startsWith("bridge_k_")) "bridges/${n}_hull.mesh" else "bridges/$n.mesh"); for (k in 2..5) "$n${LodSteps.file(k)}.mesh".let { if (it in there) out.add("bridges/$it") } }
        for (l in intArrayOf(12, 16, 22)) out.add("landmarks/actv$l.mesh")
        out
    } catch (e: Exception) { emptyList() }

    /** runs a piece of the loading; true when everything is loaded */
    private fun bootFrame(): Boolean {
        if (bootStep < boot.size) {
            val (label, step) = boot[bootStep]
            if (label != ROUTES || routesThread == null) GameState.bootStage = label
            if (label == ROUTES) {
                val th = routesThread
                if (th == null) {
                    routesThread = Thread({
                        try { live.prepare(8000L) { done, total -> GameState.bootStage = "$ROUTES · $done/$total" } } catch (e: Throwable) { android.util.Log.e("Venice", "routes", e) }
                    }, "routes").apply { priority = Thread.NORM_PRIORITY; start() }
                    return false
                }
                if (th.isAlive) return false
            }
            // a piece at a time until a twentieth of a second has gone: then the screen, Android and the loading bar get their turn
            val run = bootRun ?: run { SelfTest.gl("before", label); BootLog.begin(label); iterator { step() }.also { bootRun = it } }
            val from = System.nanoTime(); var more = true
            while (more) { val t = System.nanoTime(); more = run.hasNext(); if (more) run.next(); BootLog.piece((System.nanoTime() - t) / 1000000L); if (System.nanoTime() - from > 50_000_000L) break }
            if (more) return false
            bootRun = null; BootLog.end(label); SelfTest.gl("loading", label)
            bootStep++
            GameState.bootProgress = bootStep.toFloat() / boot.size
            if (bootStep < boot.size) GameState.bootStage = boot[bootStep].first
            if (bootStep == boot.size) {
                lastNs = System.nanoTime(); scale = Settings.maxScale()
                ready = true; Ahead.now?.close(); Ahead.now = null; BootLog.done(ctx)
            }
        }
        return ready
    }

    /** the stage under way */ private var bootRun: Iterator<Unit>? = null
    @Volatile private var routesThread: Thread? = null

    /** the phone's total memory (MB), 0 if unknown */
    private fun deviceRamMb(): Long = try {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val mi = android.app.ActivityManager.MemoryInfo(); am.getMemoryInfo(mi); mi.totalMem / (1024L * 1024L)
    } catch (e: Exception) { 0L }

    // scratch arrays for the characters' light (were three new arrays per character per frame)
    private val sunK = FloatArray(3); private val skyK = FloatArray(3); private val camP = FloatArray(3)
    private fun litSun(k: Float): FloatArray { sunK[0] = sunCol[0] * k; sunK[1] = sunCol[1] * k; sunK[2] = sunCol[2] * k; return sunK }
    private fun litSky(k: Float): FloatArray { skyK[0] = skyAmb[0] * k; skyK[1] = skyAmb[1] * k; skyK[2] = skyAmb[2] * k; return skyK }
    private fun litCam(): FloatArray { camP[0] = camX; camP[1] = camY; camP[2] = camZ; return camP }

    // ---------------------------------------------------------------- landmark models streamed by distance
    private val lmPool = java.util.concurrent.Executors.newFixedThreadPool(1) { r -> Thread(r, "landmarks").apply { priority = if (lmMost > 1) Thread.NORM_PRIORITY else Thread.MIN_PRIORITY; isDaemon = true } } as java.util.concurrent.ThreadPoolExecutor
    /** models being read at once: one while you drive; behind the loading screen (nothing else to do) three, two on a small phone */ @Volatile private var lmMost = 1
    private fun lmHands(rush: Boolean) { val n = if (!rush) 1 else if (com.blazebaal.venice.MemTrack.small) 2 else 3; if (n == lmMost) return; lmMost = n; if (n > lmPool.maximumPoolSize) { lmPool.maximumPoolSize = n; lmPool.corePoolSize = n } else { lmPool.corePoolSize = n; lmPool.maximumPoolSize = n } }
    private fun lmTake(): Boolean { while (true) { val n = landmarkInFlight.get(); if (n >= lmMost) return false; if (landmarkInFlight.compareAndSet(n, n + 1)) return true } }
    /** puts on the GPU the landmark models the camera at (fx, fy) can show and drops the ones it can't: the detailed
     *  model inside [farAt] (+ a margin to load it in time), the light one inside the draw distance. One upload a frame. */
    private var railway: RailScene? = null
    private val landmarkInFlight=java.util.concurrent.atomic.AtomicInteger()
    /** how near a palace or a bridge is drawn in full: past it the light model, an eighth of it (by the Rialto it alone was a third of the picture) */
    private fun fullLandmark() = if (!Settings.simple) 200f else if (com.blazebaal.venice.MemTrack.small) 70f else 110f
    /** the distances of the levels against the full graphics' */
    private fun lodScale() = if (!Settings.simple) 1f else if (com.blazebaal.venice.MemTrack.small) 0.5f else 0.7f
    private val lodPick = LodSteps.Pick()
    /** the models dissolving from one level into the next this pass, and those with close-up pieces in reach */
    private val lodFade = ArrayList<Landmark>(); private val lodFine = ArrayList<Landmark>()
    private fun levelOf(l: Landmark, st: LodSteps, d: Float, farAt: Float): LodSteps.Pick =
        if (st.box != null) st.pick(l.away(camX, camY), lodScale(), 0f, lodPick)
        // the others: the light model takes over where it always did, the lighter ones by the distance to the model itself
        else if (d - l.r * 0.5f < farAt * (1f + LodSteps.BAND)) st.pick(d - l.r * 0.5f, lodScale(), farAt, lodPick) else st.pick(max(d - l.r, farAt * 1.07f), lodScale(), farAt, lodPick)
    private fun lodSteps(asset: String): LodSteps? = stepsOf.getOrPut(asset) { java.util.Optional.ofNullable(try { ctx.assets.open("$asset.lods").bufferedReader().use { LodSteps.parse(it.readLines()) } } catch (e: Exception) { null }) }.orElse(null)
    private val stepsOf = HashMap<String, java.util.Optional<LodSteps>>()
    private val lowOf = HashMap<String, List<Mesh?>>()
    /** the lighter levels of a model many places share (stops, bridges): small, always there */
    private fun lowMeshes(asset: String): List<Mesh?> = lowOf.getOrPut(asset) { val s = lodSteps(asset); if (s == null) emptyList() else List(max(0, s.at.size - 1)) { loadMesh(asset + LodSteps.file(it + 2) + ".mesh") } }
    /** [first]: nothing farther than this is asked for yet (what one sees at once comes before the rest) */
    private fun streamLandmarks(fx: Float, fy: Float, farAt: Float, drawTo: Float, first: Float = 1e9f) {
        // Camera inside the concourse gets its floor before distant scenery.
        var uploaded = railway?.stream(fx,fy,camZ,GameState.hourOverride,::stream) == true
        // At most one bounded transfer and at most one newly decoded model held at a time.
        // Far versions are requested before details so a turn never waits for a huge detailed mesh.
        for (l in landmarks) l.sheet?.let { s -> var e = hypot(l.x - fx, l.y - fy) - l.r; if (cams != null) for (c in CityCams.eyes) e = min(e, hypot(l.x - c[0], l.y - c[1]) - l.r)
            if (s.stream(e < LmAtlas.NEAR, e < LmAtlas.FAR, !uploaded, lmPool)) uploaded = true }
        for (pass in 0..1) for (i in landmarks.indices) {
            val l=landmarks[i]; if(l.shared) continue
            val d=hypot(l.x-fx,l.y-fy); val soon=d-l.r<first
            // the simple model of what the city's cameras see too, while they are watched
            if(pass==0) l.lodM?.let { if (cams != null && CityCams.eyes.any { c -> hypot(l.x-c[0],l.y-c[1]) - l.r < CityCams.RANGE }) { if (stream(it, true, true, !uploaded)) uploaded = true; return@let }
                // with lighter levels behind it, it is only needed as far as the first of them
                val end=if(l.lowM.isEmpty()) drawTo else min(drawTo,l.steps!!.at[1]*lodScale()*(1f+LodSteps.BAND))
                val e=if(l.steps?.box!=null) l.away(fx,fy) else d-l.r
                for(m in l.lowM) if(stream(m,soon&&d-l.r<drawTo+260f,d-l.r<drawTo+460f,!uploaded)) uploaded=true
                if(stream(it,soon&&e<end+120f,e<end+260f,!uploaded)) uploaded=true }
            else {
                val b=l.steps?.box
                if(b==null) l.fullM?.let { if(stream(it,soon&&d-l.r*0.5f<farAt+220f,d-l.r*0.5f<farAt+420f,!uploaded)) uploaded=true }
                else { val s=l.steps; val e=l.away(fx,fy); val end=if(farAt<0f) -1e9f else s.at[0]*lodScale()
                    l.fullM?.let { if(stream(it,soon&&e<end+90f,e<end+200f,!uploaded)) uploaded=true }
                    // the close-up pieces: only those one could be standing before in a moment
                    val ox=l.ownX(fx,fy); val oy=l.ownY(fx,fy); val near=if(farAt<0f) -1e9f else s.detail*lodScale()
                    for((k,m) in l.fine.withIndex()) { val p=LodSteps.toBox(s.pieces[k].box,ox,oy); if(stream(m,soon&&p<near+25f,p<near+60f,!uploaded)) uploaded=true } }
            }
        }
    }
    /** the kit's bridges: a model is there while the nearest bridge that uses it is */
    private val kitUse = LinkedHashMap<LmModel, ArrayList<Landmark>>()
    /** a model of the kit, how far its nearest bridge is, and within what distance it is wanted ; the nearest come first, or on arriving
     *  somewhere the bridge in front of you waited for a hundred others behind the houses */
    private class KitWant(val m: LmModel, var e: Float, var end: Float, var fine: Boolean)
    private var kitWants: Array<KitWant> = emptyArray(); private var kitX = Float.NaN; private var kitY = 0f; private var kitFar = 0f; private var kitAge = 0
    private fun streamKit(fx: Float, fy: Float, farAt: Float) {
        if (kitUse.isEmpty()) return
        if (kitWants.size != kitUse.size * 2) { kitWants = kitUse.flatMap { (full, use) -> listOf(KitWant(full, 0f, 0f, true), KitWant(use[0].lodM!!, 0f, 0f, false)) }.toTypedArray(); kitX = Float.NaN }
        if (kitX.isNaN() || kitAge++ > 30 || hypot(fx - kitX, fy - kitY) > 6f || farAt != kitFar) {
            kitX = fx; kitY = fy; kitFar = farAt; kitAge = 0; val k = lodScale(); val at = HashMap<LmModel, FloatArray>(kitUse.size * 2)
            for ((full, use) in kitUse) { var a = Float.MAX_VALUE; for (l in use) a = min(a, hypot(l.x - fx, l.y - fy) - l.r)
                var b = a; cams?.let { for (l in use) for (c in CityCams.eyes) b = min(b, hypot(l.x - c[0], l.y - c[1]) - l.r) }
                val st = use[0].steps?.at; at[full] = floatArrayOf(a, if (farAt < 0f || st == null) -1e9f else st[0] * k); at[use[0].lodM!!] = floatArrayOf(b, if (st == null) -1e9f else (st.getOrNull(1) ?: 230f) * k * (1f + LodSteps.BAND)) }
            for (w in kitWants) { val q = at[w.m]!!; w.e = q[0]; w.end = q[1] }
            // first what stands within sixty metres, in full; then the middle level of the rest, from near to far
            kitWants.sortBy { it.e + if (it.fine) 0f else 25f }
        }
        var up = false; for (w in kitWants) if (stream(w.m, w.e < w.end + (if (w.fine) 50f else 60f), w.e < w.end + (if (w.fine) 120f else 160f), !up)) up = true
    }
    /** GL thread. The reservation spans decoding AND upload, bounding CPU-side mesh memory. */
    private fun stream(m:LmModel,need:Boolean,keep:Boolean,mayUpload:Boolean):Boolean {
        if(!keep) {
            m.mesh?.release(); m.mesh=null
            m.partial?.release(); m.partial=null; m.uploadedFloats=0
            // Do not release a decoder's reservation until it returns.
            synchronized(m) {
                if(m.state==1) { m.gen++; m.state=3 }
                else if(m.state==2) { m.data=null; m.state=0; landmarkInFlight.decrementAndGet() }
            }
            return false
        }
        if(m.mesh!=null) return false
        if(m.state==0 && need && System.nanoTime()>=m.retryAtNs && lmTake()) {
            m.state=1; val g=m.gen
            lmPool.execute {
                val data=try { readMeshFloats(ctx,m.asset)?.takeIf { it.isNotEmpty() && it.size%12==0 }?.let { LmModel.Welded(it) } } catch (_:OutOfMemoryError) { null }
                synchronized(m) {
                    if(g==m.gen && m.state==1 && data!=null) { m.data=data; m.state=2 }
                    else { if(g==m.gen && m.state==1) m.retryAtNs=System.nanoTime()+10_000_000_000L; m.state=0; landmarkInFlight.decrementAndGet() }
                }
            }
        }
        if(m.state==2 && mayUpload) {
            val data=m.data ?: return false
            // Allocation of storage is a separate operation from a 256 KiB transfer.
            val partial=m.partial
            if(partial==null) {
                m.partial=Mesh(null,data.count,data.stride,packedNormals=data.packed,tenBit=true,indexed=data.index!=null,verts=data.verts)
                m.uploadedFloats=0
            } else {
                val ix=data.index; val all=data.floats+(ix?.size ?: 0)
                if(m.uploadedFloats<data.floats) {
                    val n=minOf(65520,data.floats-m.uploadedFloats)
                    partial.fill(data.buf,m.uploadedFloats,n)
                    m.uploadedFloats+=n
                } else if(ix!=null && m.uploadedFloats<all) {
                    val at=m.uploadedFloats-data.floats; val n=minOf(65536,ix.size-at)
                    partial.fillIndex(ix,at,n)
                    m.uploadedFloats+=n
                }
                if(m.uploadedFloats>=all) {
                    partial.runs=data.runs; if(SelfTest.on) partial.name=m.asset; m.mesh=partial; m.partial=null; m.data=null; m.state=0
                    landmarkInFlight.decrementAndGet()
                }
            }
            Bench.uploads++
            return true
        }
        return false
    }

    companion object {
        /** the page whose city is on the screen */ @Volatile private var latest: GameRenderer? = null
        private val FAST_KEY = "fastTries" + com.blazebaal.venice.BuildConfig.VERSION_CODE
        /** they work here, or the player simply left the game: only starts that end in a crash count against them */
        fun fastTrusted(ctx: Context) { ctx.getSharedPreferences("reports", Context.MODE_PRIVATE).edit().putInt(FAST_KEY, 0).apply() }
        /** the menu flyover: past this the landmarks are drawn with their light model. The camera orbits ~1 km out:
         *  the light models are all it ever needs (no 150 MB of detailed models loaded for the title screen) */
        const val MENU_FAR_AT = -10000f
        @Volatile private var oneWorld: WorldMap? = null; private var mapCrc = 0L
        /** where the boat was when the last page lost its GL context (x, y, heading) */ @Volatile var back: FloatArray? = null
        const val ROUTES = "Le rotte dei vaporetti"
        /** the multiplayer room (tools/play, deployed as the venice-play worker) */
        const val ONLINE_URL = "wss://venice-play.perlospam696.workers.dev/room/venezia/ws"
        /** metres a chunk's detail may stick out past its square */
        const val BOX_MARGIN = 24f
        /** Realistica: the full facade shader within this distance (m), the light one beyond */
        const val FACADE_LOD_M = 70f
        const val LAMP_POWER = 0.55f      // strength of the quay lamps' light at full night
        /** light scale in "Semplice" (8-bit scene): keeps a sunlit facade well under 1.0 */
        const val LOW_K = 0.4f

        /** bump whenever CityMesher output changes, so cached tiles on players' phones are rebuilt */
        const val MESHER_VERSION = 23   // 23: the dock before the station gone, its stops on water (MapFixes.piersGone, water, gangways); 22: canals cut open (MapFixes.canals)
        //  21: quay walls clipped exactly at the workshop doors (MapFixes.segIn)
        //  20:  build273 bridge/apron fix (ee510db changed CityMesher/WestOverlay without bumping; stale phone tile cache)
    }

    private fun loadMesh(asset: String): Mesh? = readMeshFloats(ctx, asset)?.let { Mesh(it) }

    /** Baked albedo atlas of a hand-built landmark (sRGB JPEG, mipmapped). 0 if the landmark has none. */
    /** a tileable data texture (linear, repeating, mipmapped) */
    private fun loadData(asset: String): Int = try {
        val opts = android.graphics.BitmapFactory.Options().apply { inPremultiplied = false; inScaled = false }
        val bmp = ctx.assets.open(asset).use { android.graphics.BitmapFactory.decodeStream(it, null, opts)!! }
        val t = IntArray(1); glGenTextures(1, t, 0)
        glBindTexture(GL_TEXTURE_2D, t[0])
        bitmapTex(GL_TEXTURE_2D, 0, bmp, 0); bmp.recycle()
        glGenerateMipmap(GL_TEXTURE_2D)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT)
        t[0]
    } catch (e: Exception) { 0 }

    private fun loadAtlas(asset: String): Int {
        // pre-compressed copy first (8x less GPU memory, no Bitmap decode), the JPEG/PNG only as a fallback
        if (asset.endsWith(".jpg")) Etc.load2D(ctx, asset.removeSuffix(".jpg") + ".etc").let { if (it != 0) return it }
        // lettering (the ACTV signs, the boats' decals) keeps its uncompressed picture where there is memory for it
        else if (Settings.texQuality == 0) Etc.load2D(ctx, asset.removeSuffix(".png") + ".etc").let { if (it != 0) return it }
        return loadAtlasBitmap(asset)
    }

    private fun loadAtlasBitmap(asset: String): Int = try { SelfTest.stall(asset)
        val bmp = ctx.assets.open(asset).use { android.graphics.BitmapFactory.decodeStream(it)!! }
        val t = IntArray(1); glGenTextures(1, t, 0)
        glBindTexture(GL_TEXTURE_2D, t[0])
        bitmapTex(GL_TEXTURE_2D, 0, bmp, 0); bmp.recycle()
        glGenerateMipmap(GL_TEXTURE_2D)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        Aniso.apply(GL_TEXTURE_2D, 4f)
        t[0]
    } catch (e: Exception) { 0 }

    private var signTex = 0
    private var moored: MooredBoats? = null
    /** the NPC boats, simulated on their own thread at 30 Hz (core/NpcRunner); this frame's interpolated view */
    private var npcBoats: NpcRunner? = null; private var oddSaid = 0; private var goneT = 0f
    /** the traffic's time: the room's clock online, else the phone's put right by the game's servers. From one to the other it slides (6 % faster or slower), so no boat jumps */
    private val trafficClock: () -> Double = object : () -> Double { private var off = Double.NaN; private var at = 0L
        @Synchronized override fun invoke(): Double { val ns = System.nanoTime(); val t = ns / 1e6; val n = net; val want = (if (n != null && n.online) n.serverNow() else com.blazebaal.venice.live.Vaporetti.syncedNowMs().toDouble()) - t
            val d = want - off; if (off.isNaN() || abs(d) > 2500) off = want else off += d.coerceIn(-(ns - at) / 1e6 * 0.06, (ns - at) / 1e6 * 0.06); at = ns; return t + off } }
    private var emergAt = 0L
    private val npcPoses = ArrayList<FloatArray>(); private val npcIds = ArrayList<Int>(); private val npcSizes = ArrayList<FloatArray>()
    // ---- multiplayer (core/net, tools/play): the link, the other players as they are drawn this frame
    private var net: com.blazebaal.venice.core.net.NetSession? = null
    private var netRoom = ""
    /** everybody in the room sees the same boats: the vaporetti, and what each phone alone knows of (core/net/SameBoats) */
    private val same = com.blazebaal.venice.core.net.SameBoats(com.blazebaal.venice.core.net.Wire.post) { com.blazebaal.venice.core.net.Wire.now() }
    private val ownIds = ArrayList<Int>(); private val ownPoses = ArrayList<FloatArray>(); private val ownSizes = ArrayList<FloatArray>(); private var oddAt = HashMap<Int, Long>(); private var warnT = 0f
    /** the boats only this phone makes go to the others; theirs come into the traffic's lists, seen and solid at once, never one without the other */
    private fun sameOwn() {
        val on = net?.online == true && !com.blazebaal.venice.jobs.RaceRun.apart; if (!on) return; ownIds.clear(); ownPoses.clear(); ownSizes.clear()
        for (i in npcIds.indices) { val id = npcIds[i]; val mine = !com.blazebaal.venice.jobs.CrewRun.riding && (id in 990010..990059 || id == 990001 && (com.blazebaal.venice.jobs.PoliceRun.shown?.call?.npc ?: -1) < 0); if (mine) { ownIds.add(id); ownPoses.add(npcPoses[i]); ownSizes.add(npcSizes[i]) } }
        same.tellOwn(ownIds, ownPoses, ownSizes, remotes.map { floatArrayOf(it.second[0], it.second[1]) })
        val vs = moored?.catalog?.variants?.size ?: 0; val dr = com.blazebaal.venice.jobs.CrewRun.let { if (it.riding) it.driverWho else 0 }
        for (q in same.ownBoats { who, kind -> who == dr && (kind == 990001 || kind in 990020..990049) }) { if (q.pose[3].toInt() !in 0 until vs) continue; npcIds.add(q.id); npcPoses.add(q.pose); npcSizes.add(floatArrayOf(q.half, q.beam)) }
    }
    /** what is drawn of the others' own boats is solid, and nothing else */
    private fun sameSolid() { if (net?.online != true || com.blazebaal.venice.jobs.RaceRun.apart) return; val l = same.ownBoats { who, kind -> com.blazebaal.venice.jobs.CrewRun.riding && who == com.blazebaal.venice.jobs.CrewRun.driverWho && kind == 990001 }.filter { hypot(it.pose[0] - boat.x, it.pose[1] - boat.y) < 150f }; if (l.isNotEmpty()) Obstacles.npc = Obstacles.npc + l.map { floatArrayOf(it.pose[0], it.pose[1], it.pose[2], it.half * 0.94f, it.beam / 2f, 5f, cos(it.pose[2]) * it.pose[4], sin(it.pose[2]) * it.pose[4]) } }
    /** friends with another version of the game: said when they come, again every three minutes, and in the online page all the time */
    private fun versions(dt: Float) {
        warnT -= dt; if (warnT > 0f) return; warnT = 1f; val w = com.blazebaal.venice.core.net.Wire; if (w.build == 0) w.build = com.blazebaal.venice.Updater.installed(ctx); val l = if (net?.online == true) w.odd() else emptyList(); val now = System.currentTimeMillis()
        com.blazebaal.venice.core.net.Online.warn = if (l.isEmpty()) "" else if (l.any { it.second }) "La tua versione del gioco è vecchia: aggiornala per giocare insieme" else l.joinToString(", ") { it.first.name } + (if (l.size == 1) " ha" else " hanno") + " una versione vecchia del gioco"
        for ((c, old) in l) { if (now - (oddAt[c.who] ?: 0L) < 180_000L) continue; oddAt[c.who] = now
            if (old) Events.post("AGGIORNA IL GIOCO", Events.WARN, "${c.name} ha una versione più nuova della tua: non vedete le stesse cose", cooldownMs = 0, life = 9000L, key = "ver") else Events.post("VERSIONE DIVERSA", Events.WARN, "${c.name} deve aggiornare il gioco: non vedete le stesse cose", cooldownMs = 0, life = 9000L, key = "ver") }
        oddAt.keys.retainAll(l.map { it.first.who }.toSet())
    }
    private var knownNames: Map<Int, String> = emptyMap()
    private val remotes = ArrayList<Pair<Int, FloatArray>>()
    private val remoteModel = FloatArray(16)
    private val windScratch = FloatArray(2)
    private var npcHour = 12; private var npcHourT = 0f
    private lateinit var live: LiveBoats
    private val fleetMeshes = arrayOfNulls<Mesh>(4); private val fleetLod = arrayOfNulls<Mesh>(4); private val fleetLow = arrayOfNulls<List<Mesh?>>(4); private val fleetSteps = arrayOfNulls<LodSteps>(4)
    private val boatModel = FloatArray(16)
    private var smokeP: Program? = null; private var blastP: Program? = null; private var blastT = 0
    private var decalP: Program? = null; private var sprayT = 0
    private lateinit var sprayDecalMesh: DynMesh
    private lateinit var trailDecalMesh: DynMesh
    private val decals = WakeDecals()
    private lateinit var smokeMesh: InstMesh
    private val smokeData = FloatArray(LiveBoats.MAX_SMOKE * 6)
    private val stopBoxes = ArrayList<FloatArray>()
    private var stopList: List<StopLayout.Stop> = emptyList()
    private var stopExtras: Mesh? = null

    /** ACTV vaporetto stops (see landmarks/actv.txt): pontoon models by length, names from a shared sign sheet.
     *  Each stop is also a solid obstacle for the boat. */
    private suspend fun SequenceScope<Unit>.loadStops() {
        val lens = intArrayOf(12, 16, 22)
        val variants = lens.map { l -> loadMeshData("landmarks/actv$l.mesh")?.let { d -> Triple(Mesh(d), loadAtlas("landmarks/actv${l}_atlas.jpg"), radiusOf(d)) } }
        if (variants.all { it == null }) return
        signTex = loadAtlas("landmarks/actv_signs.png")
        val lines = try { ctx.assets.open("landmarks/actv.txt").bufferedReader().readLines() } catch (e: Exception) { emptyList() }
        val lay = StopLayout.build(mapEdits.stopLines(lines), world)
        yield(Unit)
        for (st in lay.stops) {
            val (mesh, atlas, rad) = variants[lens.indexOf(st.len)] ?: continue
            val model = Mat4.mul(Mat4.translation(st.x, st.y, 0f), Mat4.rotZ(st.rot))
            val rect = floatArrayOf((st.slot % 4) * 0.25f, (st.slot / 4) / 32f, 0.25f, 1f / 32f)
            landmarks.add(Landmark(mesh, model, st.x, st.y, atlas, rect, farOf("landmarks/actv${st.len}.mesh"), rad, steps = lodSteps("landmarks/actv${st.len}"), low = lowMeshes("landmarks/actv${st.len}")))
        }
        stopBoxes.addAll(lay.boxes)
        stopList = lay.stops
        Ground.stops = lay.stops; Ground.world = world
        val extra = lay.extras
        if (extra.count > 0) stopExtras = Mesh(extra.floats())
    }

    private val lmHeights = ArrayList<LmGrid>()

    private suspend fun SequenceScope<Unit>.loadLandmarks() {
        railway = RailScene(ctx)
        val lmBlocks = ArrayList<FloatArray>()
        lmHeights.clear()
        // each line: name, world x, world y, rotation (deg); local +X runs along the structure
        val lines = try { ctx.assets.open("landmarks/landmarks.txt").bufferedReader().readLines() } catch (e: Exception) { emptyList() }
        val zones = ArrayList<FloatArray>()
        for ((li, line) in lines.withIndex()) {
            if (line.isBlank() || line.startsWith("#")) continue
            yield(Unit)
            val p = line.trim().split(Regex("\\s+"))
            // map editor: moved / turned / stretched or removed (lm:<line>)
            val ed = mapEdits.adjust("lm:$li", p[1].toFloat(), p[2].toFloat(), Math.toRadians(p[3].toDouble()).toFloat()) ?: continue
            if (p.size >= 6) zones.add(floatArrayOf(ed[0], ed[1], ed[2], p[4].toFloat(), p[5].toFloat()))
            if (p[0].startsWith("z_")) continue            // only a zone to keep clear: it has no model of its own
            val data = loadMeshData("landmarks/${p[0]}.mesh") ?: continue
            val x = ed[0]; val y = ed[1]; val rot = ed[2]
            val lmModel = Mat4.mul(Mat4.mul(Mat4.translation(x, y, ed[6]), Mat4.rotZ(rot)), Mat4.identity().also { it[0] = ed[3]; it[5] = ed[4]; it[10] = ed[5] })
            // not uploaded here: streamLandmarks() puts the models on the GPU while they are near enough to be seen
            val lodAsset = "landmarks/${p[0]}_lod.mesh"; val steps = lodSteps("landmarks/${p[0]}")
            val sheet = LmAtlas(ctx, "landmarks/${p[0]}_atlas.etc").takeIf { assetExists(it.asset) && it.init() }; yield(Unit)
            landmarks.add(Landmark(null, lmModel, x, y, 0, sheet = sheet, r = radiusOf(data, ed[3], ed[4], ed[5]),
                fullM = LmModel("landmarks/${p[0]}.mesh"), lodM = if (assetExists(lodAsset)) LmModel(lodAsset) else null, steps = steps,
                lowM = List(max(0, (steps?.at?.size ?: 0) - 1)) { LmModel("landmarks/${p[0]}${LodSteps.file(it + 2)}.mesh") }, fine = steps?.pieces?.map { LmModel("landmarks/${it.name}.mesh") } ?: emptyList()))
            roofOf(p[0], data, ed)
            if (p[0] == "rialto_pescheria") com.blazebaal.venice.core.Pescheria.put(x, y, rot)
            if (p[0] in FleetBake.LANDMARK_BRIDGES) {
                // a bridge (the Rialto): the camera goes over or under it like the other bridges, boats can't pass
                // through its stone ends
                val sh = bridgeShape(data)
                bridgeCol.add(BridgeInst(x, y, cos(rot), sin(rot), 1f, 1f, 1f, 0f, sh, hypot(max(abs(sh.minX), abs(sh.maxX)), sh.halfW) + 3f))
                BridgeBlocks.blocks(data, x, y, rot, 1f, 1f, 1f, 0f, lmBlocks) { px, py -> world.solid(px, py) < 0.3f }
            } else if (!p[0].startsWith("west_")) lmHeights.add(LmGrid.of(data, x, y, rot))
            // west hero chunks (landmarks/west_*): no height grid (the camera sails under their decks);
            // their piers and camera deck segments come from the generator's sidecar files below
        }
        try {
            lmBlocks.addAll(FleetBake.westHeroBlocks(ctx.assets.open("landmarks/west_blocks.txt").bufferedReader().readLines()))
            for (line in ctx.assets.open("landmarks/west_decks.txt").bufferedReader().readLines()) {
                if (line.isBlank() || line.startsWith("#")) continue
                val p = line.trim().split(Regex("\\s+")); if (p.size < 7) continue
                val hl = p[3].toFloat(); val hw = p[4].toFloat(); val lo = p[5].toFloat(); val hi = p[6].toFloat()
                val rot = Math.toRadians(p[2].toDouble()).toFloat()
                val sh = BridgeShape(-hl, hl, hw, FloatArray(NB) { lo }, FloatArray(NB) { hi })
                bridgeCol.add(BridgeInst(p[0].toFloat(), p[1].toFloat(), cos(rot), sin(rot), 1f, 1f, 1f, 0f, sh, hypot(hl, hw) + 3f))
            }
        } catch (e: Exception) { android.util.Log.e("Venice", "west hero blocks/decks", e) }
        lmBlocks.addAll(Dealer.blocks())      // the boat dealer's hall at Sant'Elena: only its gate lets you in
        for (ws in Workshop.SITES) lmBlocks.addAll(ws.blocks())     // the workshops: only their doors let you in
        if (Fuel.loaded) for (fs in Fuel.stations) lmBlocks.addAll(fs.blocks())      // the fuel stations' pontoons (their berths stay open)
        lmBlocks.addAll(Station.blocks())     // the police stations' pontoons
        Obstacles.landmarkBridges = lmBlocks
        Exclusions.zones = zones
    }

    /** Hand-built bridge types (assets/bridges): one line per instance `mesh x y rotDeg sx sy sz`, the mesh is
     *  stretched along the walkway (sx), across (sy) and in height about the quay level (sz). One shared atlas. */
    private suspend fun SequenceScope<Unit>.loadBridges() {
        val lines = try { ctx.assets.open("bridges/bridges.txt").bufferedReader().readLines() } catch (e: Exception) { return }
        val atlas = loadAtlas("bridges/bridges_atlas.jpg"); if (atlas == 0) return
        val meshes = HashMap<String, Triple<Mesh?, BridgeShape, FloatArray>?>(); val kits = HashMap<String, Pair<LmModel, LmModel>>()
        val own = (ctx.assets.list("bridges") ?: emptyArray()).filter { it.endsWith("_atlas.jpg") || it.endsWith("_atlas.etc") }.map { it.substringBeforeLast("_atlas.") }.filter { it != "bridges" }.distinct().associateWith { loadAtlas("bridges/${it}_atlas.jpg") }  // models baked on their own sheet
        val g = 1.1f
        val headroom = ArrayList<FloatArray>(); val blocks = ArrayList<FloatArray>()
        // where boats fit under them and where their feet stand: worked out when the app was built
        val baked = try { com.blazebaal.venice.core.BridgeBake.read(ctx.assets.open("bridges/blocks.bin")) } catch (e: Exception) { android.util.Log.w("Venice", "bridges not baked: $e"); null }
        baked?.let { headroom.addAll(it.headroom); blocks.addAll(it.blocks) }
        for ((li, line) in lines.withIndex()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val p = line.trim().split(Regex("\\s+")); if (p.size < 7) continue
            yield(Unit)
            // an 8th field lifts the bridge by that many metres and drops its piles: a walkway hung high over a water
            // gate (the Arsenale's), boats pass under it
            val lift = p.getOrNull(7)?.toFloatOrNull() ?: 0f
            val key = if (lift != 0f) p[0] + "#hung" else p[0]
            val skew = p.getOrNull(8)?.toFloatOrNull() ?: 0f
            // the city's own kit (tools/bridges): many models, each on the GPU only near one of its bridges; its outline (_hull) is all that is read here
            val kit = p[0].startsWith("bridge_k_")
            val ms = meshes.getOrPut(key) { if (kit) loadMeshData("bridges/${p[0]}_hull.mesh")?.let { Triple(null, bridgeShape(it), it) } else loadMeshData("bridges/${p[0]}.mesh")?.let { if (lift != 0f) BridgeBlocks.withoutPiles(it) else it }?.let { Triple(Mesh(it), bridgeShape(it), it) } } ?: continue
            val mesh = ms.first
            // map editor: moved / turned / stretched or removed (hb:<line>)
            val ed = mapEdits.adjust("hb:$li", p[1].toFloat(), p[2].toFloat(), Math.toRadians(p[3].toDouble()).toFloat(), p[4].toFloat(), p[5].toFloat(), p[6].toFloat()) ?: continue
            val x = ed[0]; val y = ed[1]; val rot = ed[2]
            val sx = ed[3]; val sy = ed[4]; val sz = ed[5]
            val sc = Mat4.identity().also { it[0] = sx; it[5] = sy; it[10] = sz; it[14] = g * (1f - sz); it[4] = skew * sy }
            val model = Mat4.mul(Mat4.mul(Mat4.translation(x, y, ed[6] + lift), Mat4.rotZ(rot)), sc)
            if (kit) { val m = kits.getOrPut(p[0]) { LmModel("bridges/${p[0]}.mesh") to LmModel("bridges/${p[0]}_lod.mesh") }
                val l = Landmark(null, model, x, y, own["bridge_k"] ?: atlas, r = radiusOf(ms.third, sx, sy, sz), fullM = m.first, lodM = m.second, steps = lodSteps("bridges/${p[0]}"), low = lowMeshes("bridges/${p[0]}"), shared = true)
                landmarks.add(l); kitUse.getOrPut(m.first) { ArrayList() }.add(l) }
            else landmarks.add(Landmark(mesh, model, x, y, own[p[0]] ?: own[p[0].substringBeforeLast('_')] ?: atlas, far = farOf("bridges/${p[0]}.mesh"), r = radiusOf(ms.third, sx, sy, sz),
                steps = if (lift != 0f) null else lodSteps("bridges/${p[0]}"), low = if (lift != 0f) emptyList() else lowMeshes("bridges/${p[0]}")))
            val sh = ms.second
            bridgeCol.add(BridgeInst(x, y, cos(rot), sin(rot), sx, sy, sz, g * (1f - sz) + lift, sh, hypot(max(abs(sh.minX), abs(sh.maxX)) * sx, sh.halfW * sy) + 3f))
            if (baked == null) com.blazebaal.venice.core.BridgeBake.place(li, line, mapEdits)?.let { q -> val (room, b) = com.blazebaal.venice.core.BridgeBake.one(q, ms.third, world); room?.let { headroom.add(it) }; blocks.addAll(b) }
        }
        // the Arsenale's water gate: the wall the hung walkway is on, with its arch (render/ArsenaleGate)
        try {
            landmarks.add(Landmark(ArsenaleGate.mesh(), ArsenaleGate.model(), ArsenaleGate.cx, ArsenaleGate.cy, atlas, r = ArsenaleGate.HALF_LEN + 4f))
            ArsenaleGate.blocks(blocks)
        } catch (e: Throwable) { android.util.Log.e("Venice", "arsenale gate", e) }
        // the Ponte della Liberta decks are the west_liberta_* hero landmarks (loadLandmarks),
        // with pier blocks from west_blocks.txt; the west overlay builds no causeway of its own
        Obstacles.headroom = headroom; Obstacles.bridges = blocks
    }

    // ---------------------------------------------------------------- camera collision
    /** a bridge model's shape for the camera: along its span (local x), the underside and the top of the deck */
    private class BridgeShape(val minX: Float, val maxX: Float, val halfW: Float, val lo: FloatArray, val hi: FloatArray) {
        private var arch: FloatArray? = null
        /** the underside as a parabola: its height in the middle, and how much lower it is at the ends (for the shaders: where the rain doesn't fall) */
        fun under(): FloatArray = arch ?: com.blazebaal.venice.core.Shelter.arch(lo).also { arch = it }
    }
    private class BridgeInst(val x: Float, val y: Float, val c: Float, val s: Float, val sx: Float, val sy: Float, val sz: Float, val z0: Float, val shape: BridgeShape, val r: Float)
    private val bridgeCol = ArrayList<BridgeInst>()
    private val NB = 32
    private fun bridgeShape(d: FloatArray): BridgeShape {
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var hw = 0f
        var i = 0
        while (i < d.size) { minX = min(minX, d[i]); maxX = max(maxX, d[i]); hw = max(hw, abs(d[i + 1])); i += STRIDE }
        val lo = FloatArray(NB) { Float.MAX_VALUE }; val hi = FloatArray(NB) { -Float.MAX_VALUE }
        val span = max(maxX - minX, 0.1f)
        i = 0
        while (i < d.size) {
            val k = ((d[i] - minX) / span * (NB - 1)).roundToInt().coerceIn(0, NB - 1)
            lo[k] = min(lo[k], d[i + 2]); hi[k] = max(hi[k], d[i + 2]); i += STRIDE
        }
        // bins no vertex fell in: take the neighbours'
        for (k in 0 until NB) if (lo[k] == Float.MAX_VALUE) {
            var a = k - 1; while (a >= 0 && lo[a] == Float.MAX_VALUE) a--
            var b = k + 1; while (b < NB && lo[b] == Float.MAX_VALUE) b++
            val src = if (a >= 0 && (b >= NB || k - a <= b - k)) a else b
            if (src in 0 until NB) { lo[k] = lo[src]; hi[k] = hi[src] } else { lo[k] = 0f; hi[k] = 0f }
        }
        return BridgeShape(minX, maxX, hw, lo, hi)
    }
    /** bounding radius of a model (model space, about its origin), scaled */
    private fun radiusOf(d: FloatArray, sx: Float = 1f, sy: Float = 1f, sz: Float = 1f): Float {
        var r = 0f; var i = 0
        while (i < d.size) { r = max(r, d[i] * d[i] * sx * sx + d[i + 1] * d[i + 1] * sy * sy + d[i + 2] * d[i + 2] * sz * sz); i += STRIDE }
        return sqrt(r)
    }
    private val farMeshes = HashMap<String, Mesh?>()
    private fun farOf(asset: String): Mesh? = farMeshes.getOrPut(asset) { if (assetExists(asset.removeSuffix(".mesh") + "_lod.mesh")) loadMesh(asset.removeSuffix(".mesh") + "_lod.mesh") else null }
    private fun assetExists(a: String) = try { ctx.assets.open(a).close(); true } catch (e: Exception) { false }

    // ---------------------------------------------------------------- damage, the wreck, the WASTED sequence
    private val ownDamage = Damage(); private val svcDamage = Damage()
    /** the boat you are in now: yours keeps its own count while you work in the job's */
    private var damage = ownDamage
    /** where the hull is hurt (core/HullZones): bow, sides, stern - each slows, pulls or weakens the boat its own way */
    private val ownZones = HullZones(); private val svcZones = HullZones()
    private val zones get() = if (damage === ownDamage) ownZones else svcZones
    private val blast = Blast()
    /** another player's death, seen from here: its own Blast so it never fights ours (engine smoke, our wreck) */
    private val remoteBlast = Blast()
    private var remoteShake = 0f
    /** remoteExploded ids are gone (no boat, no tag) until respawn: from outside there is no crash second,
     *  the fireball is instant at the impact (the slow motion is only on the dying player's screen) */
    private val remoteExploded = HashSet<Int>()
    private val remoteWasAlive = HashSet<Int>()
    private var glassMesh: Mesh? = null; private var cowlMesh: Mesh? = null; private var engineMesh: Mesh? = null
    private var glassOrig: FloatArray? = null
    /** the boat in 16 sections (4 along, 2 across, low / high), each a range of the one body buffer */
    private var bodyMesh: Mesh? = null; private var bodyData: FloatArray? = null; private var bodyOrig: FloatArray? = null
    private val chunkFirst = ArrayList<Int>(); private val chunkCount = ArrayList<Int>()
    private val chunkCentres = ArrayList<FloatArray>()
    private val chunkBin = ArrayList<IntArray>()            // ix (0 stern .. 3 bow), iy, iz
    /** what is left of your own boat (core/HullParts) */ private val parts = HullParts()
    private val dirtyChunk = HashSet<Int>()
    private var blastMesh: InstMesh? = null; private val blastData = FloatArray(Blast.MAX * Blast.OUT)
    private var wreckT = -1f              // seconds (real time) since the fatal crash; -1 none
    /** it happens before your own eyes: the fire comes through the boat first, and only then you see her from outside */ private var wreckIn = false; private var fireT = -1f; private val inFire = InFire(); private var wreckSeen = false
    private var exploded = false; private var blastFlash = 0f; private var blackIn = 0f
    private val solidFn: (Float, Float) -> Float = { x, y -> world.solid(x, y) }
    private val SPAWN_X get() = if (Settings.spawnCustom) Settings.spawnX else -330f
    private val SPAWN_Y get() = if (Settings.spawnCustom) Settings.spawnY else 380f
    private val SPAWN_H get() = if (Settings.spawnCustom) Settings.spawnH else Math.toRadians(41.0).toFloat()
    /** open water near (x0, y0) where a boat fits (6 m clear all round), searched in widening rings, and the heading
     *  along the canal there (the direction with the longest run of water). Null if there is none within 500 m. */
    fun waterNear(x0: Float, y0: Float): FloatArray? {
        val w = world
        fun clear(x: Float, y: Float) = w.solid(x, y) < 0.05f && w.solid(x + 6f, y) < 0.05f && w.solid(x - 6f, y) < 0.05f && w.solid(x, y + 6f) < 0.05f && w.solid(x, y - 6f) < 0.05f
        var r = 0f
        while (r < 500f) {
            val n = if (r == 0f) 1 else 24
            for (k in 0 until n) {
                val a = k * 2f * PI.toFloat() / n; val x = x0 + cos(a) * r; val y = y0 + sin(a) * r
                if (!clear(x, y)) continue
                var bestA = 0f; var bestD = -1f
                for (j in 0 until 16) {
                    val h = j * PI.toFloat() / 8; var d = 0f
                    while (d < 150f && w.solid(x + cos(h) * d, y + sin(h) * d) < 0.3f) d += 3f
                    if (d > bestD) { bestD = d; bestA = h }
                }
                return floatArrayOf(x, y, bestA)
            }
            r += 3f
        }
        return null
    }
    private var respawnHold = 0f          // black, waiting for the start to be loaded
    private var subjX = 0f; private var subjY = 0f; private var subjZ = 0f
    private var lookX = 0f; private var lookY = 0f; private var lookZ = 0f
    private val povs = Array(3) { FloatArray(3) }
    // the wreck itself (the boat's remains) after the fatal crash: free flight, then the water
    private var hvx = 0f; private var hvy = 0f; private var hvz = 0f; private var hYaw = 0f; private var hPitch = 0f; private var hRoll = 0f
    private var hulkWet = false

    private fun loadBoat() {
        val d = loadMeshData("boat.mesh") ?: run { boatMesh = loadMesh("boat.mesh"); return }
        // the hull stretched to a real runabout's length and beam (Boat.KX, KY); the outboard (aft of the transom,
        // within its 21 cm) keeps its shape. Normals follow the stretch (inverse scale, renormalised).
        run {
            var i = 0
            while (i + STRIDE <= d.size) {
                val x = d[i]; val y = d[i + 1]
                val engine = x < 0.02f && (abs(y) < 0.24f || (x < -0.02f && abs(y) < 0.36f))   // the outboard (a wider window aft of the transom: the cowl is 0.7 m wide)
                if (engine) {
                    // the outboard at a real 115's size (~1.5 m tall): grown about its tilt tube
                    d[i] = -0.08f + (x + 0.08f) * Boat.EK; d[i + 1] = y * Boat.EK; d[i + 2] = 0.55f + (d[i + 2] - 0.55f) * Boat.EK
                } else {
                    if (x > 0f) d[i] = x * Boat.KX
                    d[i + 1] = y * Boat.KY
                    val nx = d[i + 3] / (if (x > 0f) Boat.KX else 1f); val ny = d[i + 4] / Boat.KY; val nz = d[i + 5]
                    val l = max(1e-6f, sqrt(nx * nx + ny * ny + nz * nz)); d[i + 3] = nx / l; d[i + 4] = ny / l; d[i + 5] = nz / l
                }
                i += STRIDE
            }
        }
        val tri = STRIDE * 3
        val nt = d.size / tri
        // pass 1: which part each triangle belongs to (-1 glass, -2 the engine cover, 0..15 a hull section);
        // straight into float arrays (boxed lists of ~2.5 M floats used to take seconds and ~100 MB of garbage)
        val part = IntArray(nt); val cnt = IntArray(19)
        for (k in 0 until nt) {
            val t = k * tri
            // the windscreen: the tinted glass (dark blue-grey); the outboard's cover: the near-black shell behind
            // (attribute layout: 8 = material code, 9 10 11 = colour)
            val gl = abs(d[t + 9] - 0.1f) < 0.01f && abs(d[t + 10] - 0.12f) < 0.01f && abs(d[t + 11] - 0.13f) < 0.01f
            val cw = ((abs(d[t + 9] - 0.05f) < 0.01f && abs(d[t + 11] - 0.06f) < 0.01f) || (abs(d[t + 9] - 0.44f) < 0.004f && abs(d[t + 11] - 0.48f) < 0.004f)) && d[t] < 0f   // the old black cowl, or the Yamaha-grey one
            // the steering wheel (rim, spokes, hub, knob): its own mesh, turned with the steering
            val wh = run {
                val cx = (d[t] + d[t + STRIDE] + d[t + 2 * STRIDE]) / 3f / Boat.KX - Driver.WHEEL_X; val cy = (d[t + 1] + d[t + STRIDE + 1] + d[t + 2 * STRIDE + 1]) / 3f / Boat.KY - Driver.WHEEL_Y_FILE
                val cz = (d[t + 2] + d[t + STRIDE + 2] + d[t + 2 * STRIDE + 2]) / 3f - Driver.WHEEL_Z
                val along = cx * Driver.NX + cz * Driver.NZ
                val rx = cx - along * Driver.NX; val rz = cz - along * Driver.NZ
                val rr = sqrt(rx * rx + cy * cy + rz * rz)
                // the rim, spokes and hub; and the shaft and its bezel down to the dash (they move with it)
                // ... and only if every corner is as close to the shaft as the rim: the dash's big triangles have their middle
                // right behind the wheel, and taken with it they turned with it (a black wedge inside the wheel)
                fun small(v: Int): Boolean {
                    val o = t + v * STRIDE
                    val vx = d[o] / Boat.KX - Driver.WHEEL_X; val vy = d[o + 1] / Boat.KY - Driver.WHEEL_Y_FILE; val vz = d[o + 2] - Driver.WHEEL_Z
                    val al = vx * Driver.NX + vz * Driver.NZ
                    val px = vx - al * Driver.NX; val pz = vz - al * Driver.NZ
                    return px * px + vy * vy + pz * pz < 0.21f * 0.21f
                }
                d[t] > 0f && ((along > -0.035f && along < 0.09f && rr < 0.205f) || (along > -0.13f && along <= -0.035f && rr < 0.062f)) && small(0) && small(1) && small(2)
            }
            val pi = if (gl) 16 else if (cw) 17 else if (wh) 18 else {
                val cx = (d[t] + d[t + STRIDE] + d[t + 2 * STRIDE]) / 3f; val cy = (d[t + 1] + d[t + STRIDE + 1] + d[t + 2 * STRIDE + 1]) / 3f
                val cz = (d[t + 2] + d[t + STRIDE + 2] + d[t + 2 * STRIDE + 2]) / 3f
                val ix = ((cx + 0.6f) / (0.6f + 4.47f * Boat.KX) * 4f).toInt().coerceIn(0, 3); val iy = if (cy < 0f) 0 else 1; val iz = if (cz < 0.45f) 0 else 1
                ix * 4 + iy * 2 + iz
            }
            part[k] = pi; cnt[pi]++
        }
        // pass 2: the sections one after another in ONE buffer (the whole boat is one draw; a section is a range)
        chunkFirst.clear(); chunkCount.clear(); chunkCentres.clear(); chunkBin.clear()
        val slot = IntArray(18) { -1 }
        val off = IntArray(18); var bodyTris = 0
        for (ci in 0 until 16) if (cnt[ci] > 0) { slot[ci] = chunkFirst.size; off[ci] = bodyTris; chunkFirst.add(bodyTris * 3); chunkCount.add(cnt[ci] * 3); chunkBin.add(intArrayOf(ci / 4, (ci / 2) % 2, ci % 2)); bodyTris += cnt[ci] }
        val body = FloatArray(bodyTris * tri); val glass = FloatArray(cnt[16] * tri); val cowl = FloatArray(cnt[17] * tri); val wheel = FloatArray(cnt[18] * tri)
        var gi = 0; var wi = 0; var hi = 0
        val sums = Array(16) { FloatArray(3) }
        for (k in 0 until nt) {
            val t = k * tri; val pi = part[k]
            when (pi) {
                16 -> { System.arraycopy(d, t, glass, gi, tri); gi += tri }
                17 -> { System.arraycopy(d, t, cowl, wi, tri); wi += tri }
                18 -> {
                    System.arraycopy(d, t, wheel, hi, tri)
                    // to the middle of the console (Driver.WHEEL_Y)
                    for (v in 0 until 3) wheel[hi + v * STRIDE + 1] += (Driver.WHEEL_Y - Driver.WHEEL_Y_FILE) * Boat.KY
                    hi += tri
                }
                else -> {
                    System.arraycopy(d, t, body, off[pi] * tri, tri); off[pi]++
                    val sm = sums[pi]; for (v in 0 until 3) { sm[0] += d[t + v * STRIDE]; sm[1] += d[t + v * STRIDE + 1]; sm[2] += d[t + v * STRIDE + 2] }
                }
            }
        }
        for (ci in 0 until 16) if (cnt[ci] > 0) { val n = cnt[ci] * 3f; chunkCentres.add(floatArrayOf(sums[ci][0] / n, sums[ci][1] / n, sums[ci][2] / n)) }
        if (glass.isNotEmpty()) { glassOrig = glass; glassMesh = Mesh(glass) }
        if (cowl.isNotEmpty()) cowlMesh = Mesh(cowl)
        wheelMesh = if (wheel.isNotEmpty()) Mesh(wheel) else null
        engineMesh = Mesh(engineBlock())
        bodyOrig = body; bodyData = body // the same one until the first dent (8 MB)
        bodyMesh = Mesh(bodyData!!, dynamic = true)
        parts.made(chunkFirst.size); parts.glass = false
        boatMesh = null
        blastMesh = InstMesh(Blast.OUT, intArrayOf(3, 3, 3), Blast.MAX)
    }

    /** what's under the outboard's cover: the block, the flywheel, the carburettors, plugs and a red cap - seen
     *  when the cover has been torn off */
    private fun engineBlock(): FloatArray {
        val out = ArrayList<Float>()
        fun box(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, r: Float, g: Float, b: Float) {
            val v = arrayOf(floatArrayOf(x0, y0, z0), floatArrayOf(x1, y0, z0), floatArrayOf(x1, y1, z0), floatArrayOf(x0, y1, z0),
                floatArrayOf(x0, y0, z1), floatArrayOf(x1, y0, z1), floatArrayOf(x1, y1, z1), floatArrayOf(x0, y1, z1))
            val faces = arrayOf(intArrayOf(0, 3, 2, 1) to floatArrayOf(0f, 0f, -1f), intArrayOf(4, 5, 6, 7) to floatArrayOf(0f, 0f, 1f), intArrayOf(0, 1, 5, 4) to floatArrayOf(0f, -1f, 0f),
                intArrayOf(2, 3, 7, 6) to floatArrayOf(0f, 1f, 0f), intArrayOf(1, 2, 6, 5) to floatArrayOf(1f, 0f, 0f), intArrayOf(3, 0, 4, 7) to floatArrayOf(-1f, 0f, 0f))
            for ((f, nrm) in faces) for (k in intArrayOf(0, 1, 2, 0, 2, 3)) {
                val p = v[f[k]]; out.add(p[0]); out.add(p[1]); out.add(p[2]); out.add(nrm[0]); out.add(nrm[1]); out.add(nrm[2]); out.add(0f); out.add(0f)
                out.add(-1.42f); out.add(r); out.add(g); out.add(b)
            }
        }
        box(-0.95f, -0.17f, 0.95f, -0.30f, 0.17f, 1.38f, 0.16f, 0.16f, 0.17f)         // block
        box(-0.90f, -0.20f, 1.38f, -0.34f, 0.20f, 1.46f, 0.35f, 0.35f, 0.37f)         // flywheel cover
        box(-0.28f, -0.12f, 1.0f, -0.14f, 0.12f, 1.3f, 0.55f, 0.56f, 0.58f)           // throttle body / intake
        for (k in 0 until 4) box(-0.84f + k * 0.14f, 0.17f, 1.1f, -0.78f + k * 0.14f, 0.22f, 1.18f, 0.85f, 0.85f, 0.8f)   // coils
        box(-0.62f, -0.06f, 1.46f, -0.50f, 0.06f, 1.5f, 0.75f, 0.08f, 0.05f)          // red oil cap
        return out.toFloatArray()
    }
    /** the boat's sections still on it, plus the windscreen and the cover (whatever program and model are set) */
    private fun drawBoatBody() {
        boatMesh?.draw()
        drawBodyRanges()
        wheelMesh?.draw()
        if (!damage.cowlLost) cowlMesh?.draw()
        glassMesh?.draw()
    }
    private fun drawBodyRanges() {
        bodyMesh?.let { bm ->
            if (parts.all) bm.draw()
            else {
                // what's left: neighbouring sections merged into one range each
                var i = 0
                while (i < chunkFirst.size) {
                    if (!parts[i]) { i++; continue }
                    val first = chunkFirst[i]; var n = chunkCount[i]; var j = i + 1
                    while (j < chunkFirst.size && parts[j]) { n += chunkCount[j]; j++ }
                    bm.drawRange(first, n); i = j
                }
            }
        }
    }
    private fun objToWorld(m: FloatArray, x: Float, y: Float, z: Float) =
        floatArrayOf(m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14])
    private fun boatVel(): FloatArray { val c = cos(boat.heading); val sn = sin(boat.heading); return floatArrayOf(boat.surge * c - boat.sway * sn, boat.surge * sn + boat.sway * c) }

    /** A dent where the hull hit (object coordinates: x along the boat 0..4.5, y across). The look - the crumpled
     *  hollow, its creases catching the light, the paint scratched through in fine lines along the hull - is drawn
     *  per pixel by the boat's shader from the list of marks (per-vertex paint was blotchy at the hull's 3 cm
     *  triangles); the hull itself is only pushed in a little so the outline is bent too. */
    private val dents = FloatArray(8 * 8); private var dentN = 0
    private var dentedAny = false
    private fun dent(ox: Float, oy: Float, depth: Float, along: Float, speed: Float) {
        if (bigBoat) return          // the job's boat: your own bodywork stays as it was
        // the mark: oldest replaced once there are eight
        val k = if (dentN < 8) dentN++ else { System.arraycopy(dents, 8, dents, 0, 7 * 8); 7 }
        val r = if (depth > 0.03f) 0.28f + depth * 1.6f else 0f
        val o = k * 8
        dents[o] = ox; dents[o + 1] = oy; dents[o + 2] = 0.5f; dents[o + 3] = r
        dents[o + 4] = depth; dents[o + 5] = (ox * 17.3f + oy * 31.1f + dentN * 5.7f) % 6.283f
        dents[o + 6] = 0.35f + depth * 4f + speed * 0.05f; dents[o + 7] = along
        if (r <= 0f) return
        val a = bodyData?.let { d -> if (d === bodyOrig) d.copyOf().also { bodyData = it } else d } ?: return
        val inX = Boat.MESH_CX - ox; val inY = -oy; val il = max(1e-3f, hypot(inX, inY))
        val ux = inX / il; val uy = inY / il
        for (ci in chunkFirst.indices) {
            val c = chunkCentres[ci]; if (abs(c[0] - ox) > r + 1.3f || abs(c[1] - oy) > r + 1.3f) continue
            val first = chunkFirst[ci]; val n = chunkCount[ci]
            var changed = false
            for (v in first until first + n) {
                val i = v * STRIDE
                val dx = a[i] - ox; val dy = a[i + 1] - oy; val dz = a[i + 2] - 0.5f
                val d = sqrt(dx * dx + dy * dy + dz * dz * 1.7f)
                if (d >= r) continue
                val f = 1f - d / r; val push = depth * 0.6f * f * f * (3f - 2f * f)
                a[i] += ux * push; a[i + 1] += uy * push; changed = true
            }
            if (changed) { dirtyChunk.add(ci); dentedAny = true }
        }
    }
    /** the marks for the boat's shader (with the world -> boat transform), or none */
    private fun dentUniforms(bm: FloatArray?) {
        val p = generic
        if (bm == null || dentN == 0 || !Settings.damage) { p.i("uDentN", 0); return }
        p.i("uDentN", dentN)
        val a = FloatArray(dentN * 4); val b = FloatArray(dentN * 4)
        for (k in 0 until dentN) { for (j in 0 until 4) { a[k * 4 + j] = dents[k * 8 + j]; b[k * 4 + j] = dents[k * 8 + 4 + j] } }
        glUniform4fv(p.loc("uDent"), dentN, a, 0); glUniform4fv(p.loc("uDentB"), dentN, b, 0)
        p.mat4("uDentInv", Mat4.invert(bm))
    }

    /** the windscreen breaking where it was hit: holes punched through, the glass round them crazed white */
    private fun shatterGlass(seed: Int) {
        if (bigBoat) return; val g = glassOrig ?: return; val out = ArrayList<Float>(g.size)
        val rnd = java.util.Random(seed.toLong())
        val holes = Array(3 + rnd.nextInt(3)) { floatArrayOf(1.8f + rnd.nextFloat() * 0.35f, -0.28f + rnd.nextFloat() * 0.56f, 0.95f + rnd.nextFloat() * 0.33f, 0.05f + rnd.nextFloat() * 0.07f) }
        val tri = STRIDE * 3; var t = 0
        while (t + tri <= g.size) {
            val cx = (g[t] + g[t + STRIDE] + g[t + 2 * STRIDE]) / 3f; val cy = (g[t + 1] + g[t + STRIDE + 1] + g[t + 2 * STRIDE + 1]) / 3f; val cz = (g[t + 2] + g[t + STRIDE + 2] + g[t + 2 * STRIDE + 2]) / 3f
            var near = 9f; var hole = false
            for (h in holes) { val d = sqrt((cx - h[0]).pow(2) + (cy - h[1]).pow(2) + (cz - h[2]).pow(2)); if (d < h[3]) hole = true; near = min(near, d / (h[3] * 3.5f)) }
            if (!hole && rnd.nextFloat() > 0.06f) {
                // crazed: white crack lines radiating from the holes, cloudy round them
                val crack = (sin(atan2(cy - holes[0][1], cz - holes[0][2]) * 11f) > 0.82f || near < 0.45f)
                val w = if (crack) 0.75f else (1f - near).coerceIn(0f, 0.5f)
                for (k in 0 until 3) {
                    val o = t + k * STRIDE
                    for (q in 0 until STRIDE) out.add(g[o + q])
                    val base = out.size - STRIDE
                    out[base + 9] = g[o + 9] + (0.82f - g[o + 9]) * w; out[base + 10] = g[o + 10] + (0.85f - g[o + 10]) * w; out[base + 11] = g[o + 11] + (0.86f - g[o + 11]) * w
                }
            }
            t += tri
        }
        glassMesh?.release(); glassMesh = if (out.isEmpty()) null else Mesh(out.toFloatArray())
        parts.glass = true
    }

    /** a section coming off: thrown out along the blow (n) and up, tumbling */
    private fun detach(ci: Int, nx: Float, ny: Float, sp: Float, up: Float, burn: Float) {
        if (!parts.off(ci, bigBoat)) return
        val bm = boatModel(); val c = chunkCentres[ci]; val w = objToWorld(bm, c[0], c[1], c[2])
        val v = boatVel()
        val rnd = java.util.Random()
        blast.fling(Blast.Piece(ci, bm, w[0], w[1], w[2]), v[0] * 0.5f + nx * sp + (rnd.nextFloat() - 0.5f) * 3f, v[1] * 0.5f + ny * sp + (rnd.nextFloat() - 0.5f) * 3f, up, 2f + rnd.nextFloat() * 6f, burn)
    }

    /** what the last crash did to the boat: a knock leaves a mark; a real crash counts (one of five) */
    private fun takeHit() {
        if (wreckT >= 0f || !Settings.damage) return
        val bm = boatModel()
        val v = boatVel()
        val sev = damage.severity(boat.impact, boat.impactKind, boat.impactHeadOn)
        val ox = boat.impactLX / Boat.SCALE + Boat.MESH_CX; val oy = boat.impactLY / Boat.SCALE
        // every knock harder than a nudge leaves its mark on the paint, the hard ones a dent
        // scratches trail away from the blow the way the obstacle slid along the hull (to the stern going ahead)
        val alongDir = if (boat.surge >= 0f) -1f else 1f
        if (sev > 2.5f) dent(ox, oy, if (sev > 6.5f) min(0.16f, 0.07f + sev * 0.005f) else 0.012f, alongDir, boat.impact)
        // the boat we hit takes a mark too (scratched paint for a knock, a dent for a crash)
        if (boat.impactKind in 5..8 || boat.impactKind in 15..18) {
            val c = cos(boat.heading); val sn = sin(boat.heading)
            moored?.hit(boat.x + c * boat.impactLX - sn * boat.impactLY, boat.y + sn * boat.impactLX + c * boat.impactLY, boat.impact, -alongDir)
        }
        // the paint wears with every knock (the workshop's "graffi" repair), the armour takes part of the crash
        if (!bigBoat) BoatGarage.wear(min(6f, sev * 0.45f), 0f)
        val hullK = if (bigBoat) jobHullK() else ownHullK
        if (sev > 2.5f) { val z = zones.hit(boat.impactLX, boat.impactLY, if (boat.hullL > 0f) boat.hullL else Boat.HALF_LEN, if (boat.hullB > 0f) boat.hullB else Boat.HALF_BEAM, sev * hullK); GameState.zones = zones.health.copyOf()
            if (zones.health[z] < 35f && sev > 6.5f) Events.post(HullZones.NAMES[z].uppercase() + " DANNEGGIATA", Events.WARN, when (z) { HullZones.BOW -> "la barca va più piano"; HullZones.STERN -> "il motore perde potenza"; else -> "la barca tira da un lato" }, "zona$z") }
        val counted = damage.hit(boat.impact * hullK, boat.impactKind, boat.impactHeadOn, time.toDouble())
        if (!counted) return
        val wp = objToWorld(bm, ox, oy, 0.6f)
        blast.crumble(wp[0], wp[1], wp[2], boat.impactNx, boat.impactNy, min(1f, sev / 14f))
        if (svc != null) { damage.glassJustBroke = false; damage.cowlJustLost = false }
        if (damage.glassJustBroke) {
            damage.glassJustBroke = false
            shatterGlass((boat.x * 13 + boat.y * 7).toInt())
            val g = objToWorld(bm, 2.0f, 0f, 1.1f); blast.shards(g[0], g[1], g[2], v[0], v[1])
            Audio.event(Audio.EV_GLASS, 1f, g[0], g[1])
            Events.post("PARABREZZA IN FRANTUMI", Events.BAD, "terzo urto", "danni")
        }
        if (damage.cowlJustLost) {
            damage.cowlJustLost = false
            val c = objToWorld(bm, -0.32f, 0f, 0.72f)
            blast.fling(Blast.Piece(-1, bm, c[0], c[1], c[2]), v[0] * 0.4f - cos(boat.heading) * 2.5f, v[1] * 0.4f - sin(boat.heading) * 2.5f, 4.5f, 6f, 0f)
            // on the fourth crash, sometimes one section by the blow comes away too
            if (Math.random() < 0.5) {
                var best = -1; var bd = 1.3f
                for (ci in chunkBin.indices) { val b = chunkBin[ci]; if (b[2] == 0 && b[0] in 1..2) continue; val cc = chunkCentres[ci]; val dd = hypot(cc[0] - ox, cc[1] - oy); if (dd < bd) { bd = dd; best = ci } }
                if (best >= 0) detach(best, boat.impactNx, boat.impactNy, 2f + sev * 0.2f, 2.5f, 0f)
            }
            Events.post("COFANO DEL MOTORE PERSO", Events.BAD, "un altro urto e la barca esplode", "danni")
        } else if (!damage.dead) Events.post("URTO GRAVE", Events.BAD, "${damage.hits} su ${Damage.MAX}", "danni")
        if (damage.dead) startWreck()
    }

    /** The fatal crash: how the hull goes on is decided by how it hit. Bow up into a wall: it rides up the wall,
     *  rearing over. Bow down: it buries its nose and goes down. Off a post (a bricola works as a ramp): it is
     *  launched. A glancing blow: it spins away. The bow crumples at once; the explosion comes a moment later. */
    private fun startWreck() {
        wreckT = 0f; wreckJob = bigBoat; exploded = false; hulkWet = false; wreckIn = Controls.cameraMode == 2 && !Scope.outside; fireT = -1f; GameState.fire = 0f; if (wreckIn) inFire.ready()
        com.blazebaal.venice.jobs.FishingRun.wreck()
        // the place the boat comes back at: loaded (at full detail) while the crash plays
        streamer.hold = if (com.blazebaal.venice.jobs.RaceRun.locked) null else floatArrayOf(SPAWN_X, SPAWN_Y)
        // the fatal blow: the hull caving in and the fuel going up
        Audio.event(Audio.EV_CRASH, 1f, boat.x, boat.y)
        val v = boatVel(); val s = boat.impact
        val c = cos(boat.heading); val sn = sin(boat.heading)
        val nx = boat.impactNx; val ny = boat.impactNy
        val head = boat.impactHeadOn
        val rnd = java.util.Random()
        hYaw = boat.yawRate; hRoll = (rnd.nextFloat() - 0.5f) * 0.6f
        when {
            boat.impactKind == 4 && boat.pitch > -0.05f -> {          // a bricola: a ramp
                hvx = c * s * 0.65f; hvy = sn * s * 0.65f; hvz = s * (0.35f + max(0f, boat.pitch) * 0.8f); hPitch = 1.2f + s * 0.03f; hRoll = (rnd.nextFloat() - 0.5f) * 2f
            }
            boat.pitch > 0.03f && head > 0.35f -> {                     // rides up the wall
                hvx = nx * s * 0.08f; hvy = ny * s * 0.08f; hvz = s * (0.35f + 0.6f * min(1f, boat.pitch / 0.4f)); hPitch = s * 0.11f
            }
            boat.pitch < -0.01f && head > 0.35f -> {                    // buries its nose
                hvx = nx * s * 0.06f + c * s * 0.1f; hvy = ny * s * 0.06f + sn * s * 0.1f; hvz = -s * 0.12f; hPitch = -s * 0.07f
            }
            else -> {                                                   // a glancing blow: spun away
                hvx = v[0] * 0.7f + nx * s * 0.2f; hvy = v[1] * 0.7f + ny * s * 0.2f; hvz = s * 0.12f; hYaw = (if (rnd.nextBoolean()) 1f else -1f) * s * 0.18f; hRoll = s * 0.08f
            }
        }
        // the bow (and whatever the blow reached) crumples off straight away
        val ox = boat.impactLX / Boat.SCALE + Boat.MESH_CX; val oy = boat.impactLY / Boat.SCALE
        dent(ox, oy, 0.3f, if (boat.surge >= 0f) -1f else 1f, s)
        for (ci in chunkBin.indices) {
            val b = chunkBin[ci]; val cc = chunkCentres[ci]
            if (b[0] == 3 && head > 0.35f || hypot(cc[0] - ox, cc[1] - oy) < 0.9f) detach(ci, nx, ny, 2f + s * 0.25f, 1f + rnd.nextFloat() * 4f + max(0f, hvz) * 0.6f, if (rnd.nextFloat() < 0.4f) 3f else 0f)
        }
        val wp = objToWorld(boatModel(), ox, oy, 0.6f)
        blast.crumble(wp[0], wp[1], wp[2], nx, ny, 1f)
        subjX = boat.x; subjY = boat.y; subjZ = boat.z + 1.0f
        lookX = subjX; lookY = subjY; lookZ = subjZ
        pickPovs()
        GameState.wasted = 0f
    }

    /** the remains of the boat between the crash and the explosion: a free body in the air, then in the water */
    private fun hulk(dt: Float) {
        if (dt <= 0f) return
        boat.x += hvx * dt; boat.y += hvy * dt; boat.z += hvz * dt
        boat.heading += hYaw * dt; boat.pitch += hPitch * dt; boat.roll += hRoll * dt
        if (boat.z > 0f || hvz > 0f) hvz -= 9.8f * dt
        if (boat.z < 0f && !hulkWet && hvz < 0f) { hulkWet = true; fx.burst(boat.x, boat.y, 1f); Audio.event(Audio.EV_SPLASH, 3f) }
        if (hulkWet) {
            val k = exp(-dt * 2.5f); hvx *= k; hvy *= k; hvz = -0.6f; hYaw *= k; hPitch *= k; hRoll *= k
            boat.z = max(boat.z, -2.5f)
        }
        boat.surge = 0f; boat.sway = 0f
    }

    /** Ten set-ups round the wreck in three kinds (close and low for the crash, wider for WASTED, high and far for
     *  the pieces coming down). Each is checked along the whole line from the wreck with a margin all round -
     *  buildings, monuments, bridges, posts, moored boats, pontoons, vaporetti, the water: anything that isn't
     *  air - and turned a little either way if blocked; where only part of the line is free the camera stops
     *  well short of the obstacle; too little room and that shot is out. A narrow rio leaves the shots from above. */
    private fun pickPovs() {
        val h0 = boat.heading
        val close = arrayOf(floatArrayOf(90f, 6f, 10f), floatArrayOf(-90f, 6f, 10f), floatArrayOf(135f, 2f, 9f), floatArrayOf(-135f, 3f, 9f), floatArrayOf(60f, 12f, 11f), floatArrayOf(-60f, 12f, 11f), floatArrayOf(180f, 10f, 11f))
        val wide = arrayOf(floatArrayOf(45f, 28f, 19f), floatArrayOf(-45f, 28f, 19f), floatArrayOf(160f, 35f, 22f), floatArrayOf(-160f, 35f, 22f), floatArrayOf(100f, 22f, 20f), floatArrayOf(-100f, 22f, 20f))
        val high = arrayOf(floatArrayOf(30f, 62f, 32f), floatArrayOf(-30f, 62f, 32f), floatArrayOf(150f, 58f, 34f), floatArrayOf(-150f, 58f, 34f), floatArrayOf(0f, 86f, 30f))
        val rnd = java.util.Random()
        fun find(list: Array<FloatArray>, minFrac: Float): FloatArray? {
            for (st in list.toList().shuffled(rnd)) {
                for (turn in floatArrayOf(0f, 15f, -15f, 30f, -30f, 50f, -50f)) for (lift in floatArrayOf(0f, 10f, 22f)) {
                    val az = h0 + Math.toRadians((st[0] + turn).toDouble()).toFloat()
                    val el = Math.toRadians(min(88.0, (st[1] + lift).toDouble())).toFloat()
                    val dx = cos(az) * cos(el); val dy = sin(az) * cos(el); val dz = sin(el)
                    val free = povFree(subjX, subjY, subjZ, dx, dy, dz, st[2])
                    val dist = min(st[2], free - 2.0f)
                    if (dist >= max(6f, st[2] * minFrac)) return floatArrayOf(subjX + dx * dist, subjY + dy * dist, subjZ + dz * dist)
                }
            }
            return null
        }
        val shots = arrayOf(find(close, 0.55f), find(wide, 0.5f), find(high, 0.45f))
        for (k in 0 until 3) {
            // nothing fits (a narrow rio under the roofs): straight above, as high as the air goes
            val q = shots[k] ?: run {
                val a = h0 + k * 0.6f; val up = povFree(subjX, subjY, subjZ, 0.02f * cos(a), 0.02f * sin(a), 1f, 30f) - 2f
                floatArrayOf(subjX + cos(a) * 0.8f, subjY + sin(a) * 0.8f, subjZ + max(3f, min(10f + k * 8f, up)))
            }
            povs[k][0] = q[0]; povs[k][1] = q[1]; povs[k][2] = q[2]
        }
    }
    /** how far (m, up to max) from (x, y, z) along (dx, dy, dz) the air is clear, with a 1 m margin all round */
    private fun povFree(x: Float, y: Float, z: Float, dx: Float, dy: Float, dz: Float, max: Float): Float {
        gatherProps(x, y, max + 6f)
        var d = 2.5f
        while (d <= max + 2f) {
            if (!airClear(x + dx * d, y + dy * d, z + dz * d, 1.0f)) return d
            d += 0.5f
        }
        return max + 2f
    }

    // ---- "is this air?": everything solid the camera must never be inside
    // The props near the boat are gathered once (when it has moved ~20 m), the bridges among them too, and the boxes
    // keep their sin / cos: the test itself is then a few dozen comparisons, no trig, no allocation.
    private val propPosts = ArrayList<FloatArray>()
    private var boxN = 0; private var boxA = FloatArray(6 * 64)      // x y cos sin halfL halfW
    private val propBridges = ArrayList<BridgeInst>()
    private var propX = Float.NaN; private var propY = 0f; private var propR = 0f
    private val tmpBoxes = ArrayList<FloatArray>(); private val tmpPolys = ArrayList<FloatArray>()
    /** the small solid things around (x, y): posts, pontoons, gangways and piers, moored boats, vaporetti */
    private fun gatherProps(x: Float, y: Float, r: Float) {
        // vaporetti move: the list is refreshed at least twice a second
        if (!propX.isNaN() && hypot(x - propX, y - propY) + r <= propR && time - propT < 0.5f) return
        propX = x; propY = y; propR = r + 20f; propT = time
        world.posts(x, y, propR, propPosts)
        tmpBoxes.clear(); tmpPolys.clear()
        world.piers(x, y, tmpBoxes, tmpPolys)
        boxN = 0
        fun add(o: FloatArray) {
            if (boxN * 6 + 6 > boxA.size) boxA = boxA.copyOf(boxA.size * 2)
            val i = boxN * 6; boxA[i] = o[0]; boxA[i + 1] = o[1]; boxA[i + 2] = cos(o[2]); boxA[i + 3] = sin(o[2]); boxA[i + 4] = o[3]; boxA[i + 5] = o[4]; boxN++
        }
        for (o in tmpBoxes) if (hypot(o[0] - x, o[1] - y) < propR + o[3]) add(o)
        for (list in arrayOf(Obstacles.stops, Obstacles.moored, Obstacles.boats)) for (o in list) if (hypot(o[0] - x, o[1] - y) < propR + o[3]) add(o)
        propBridges.clear()
        for (b in bridgeCol) if (abs(b.x - x) < propR + b.r && abs(b.y - y) < propR + b.r) propBridges.add(b)
    }
    private var propT = -100f
    /** Air with a margin r all round (the lens needs room: the near plane is 30 cm in front of it and, at the widest
     *  field of view on a wide phone, ~0.6 m across to each side). One pass: the water and the roofs under the lens
     *  sampled at the centre and four points r away; the bridges, posts and boxes grown by r. */
    private fun airClear(x: Float, y: Float, z: Float, r: Float): Boolean {
        val zl = z - r * 0.6f
        if (zl < waterTop) return false
        if (zl < topCached(x, y) || zl < topCached(x + r, y) || zl < topCached(x - r, y) || zl < topCached(x, y + r) || zl < topCached(x, y - r)) return false
        if (insideBridgeIn(propBridges, x, y, z, r)) return false
        if (zl < 4.5f) { val rr = (0.5f + r) * (0.5f + r); for (pp in propPosts) { val dx = pp[0] - x; val dy = pp[1] - y; if (dx * dx + dy * dy < rr) return false } }
        if (zl < 3.8f) {
            val a = boxA
            for (k in 0 until boxN) {
                val i = k * 6; val dx = x - a[i]; val dy = y - a[i + 1]
                if (abs(dx * a[i + 2] + dy * a[i + 3]) < a[i + 4] + r && abs(-dx * a[i + 3] + dy * a[i + 2]) < a[i + 5] + r) return false
            }
        }
        return true
    }
    /** the top of the swell round here (it moves; the camera keeps above its highest) */
    private val waterTop get() = 0.12f + boat.waveAmp * 0.6f

    // what stands at (x, y), cached on a 0.5 m grid: a direct-mapped table, no allocation; only answers from a
    // loaded tile are kept (an unloaded one isn't known yet)
    private val topKey = LongArray(1 shl 14) { Long.MIN_VALUE }; private val topVal = FloatArray(1 shl 14)
    private fun topCached(x: Float, y: Float): Float {
        val ix = floor(x * 2f).toInt(); val iy = floor(y * 2f).toInt()
        val key = (ix.toLong() shl 32) or (iy.toLong() and 0xffffffffL)
        val slot = ((ix * 73856093) xor (iy * 19349663)) and ((1 shl 14) - 1)
        if (topKey[slot] == key) return topVal[slot]
        val cx = (ix + 0.5f) * 0.5f; val cy = (iy + 0.5f) * 0.5f
        val (tx, ty) = world.tileCoords(cx, cy)
        val v = obstacleTop(cx, cy)
        if (world.tile(tx, ty) != null) { topKey[slot] = key; topVal[slot] = v }
        return v
    }

    /** The sequence, in real time (5 s): red at once; a cut every 1.5 s (close on the crash, wider for WASTED, high
     *  over the pieces coming down); slow motion held flat on the impact, then picking up sharply to full speed as
     *  it blows apart; from 3.4 s the fade to black; back at the start by Rialto, the picture coming back only once
     *  the boat is there and the city round it is loaded. */
    private fun timeScale(): Float {
        if (wreckT < 0f) return 1f
        if (wreckIn) return 0.35f + 0.65f * smooth(((wreckT - 0.45f) / 0.2f).coerceIn(0f, 1f))
        return 0.13f + 0.87f * smooth(((wreckT - 1.15f) / 0.6f).coerceIn(0f, 1f))
    }
    private fun smooth(x: Float) = x * x * (3f - 2f * x)
    /** the station's pontoon is there to walk on */
    private fun gangReady(): Boolean { val w = com.blazebaal.venice.jobs.CrewRun.walk ?: return true; return landmarks.none { l -> l.fullM?.asset?.contains(w.site.id + "_dock") == true && l.nearMesh == null && l.farMesh == null } }
    // ---- getting somewhere (core/StartLoad, ui/LoadingView): you are there already, behind the loading screen, and see it only when what one sees first is up
    private val load get() = StartLoad.it
    /** what the screen says when it wasn't a job: title, a line */ private var arriveAs = arrayOf("Si riparte", "")
    private var viewAt = 0L; private var afloat = false
    private fun arriving() {
        GameState.black = 1f; val now = System.nanoTime(); unwatch()
        if (!load.busy) { viewAt = 0L; load.begin("", arriveAs[0], arriveAs[1], false, listOf(StartLoad.Part("vista", "Preparo la città intorno a te", 1f))); load.fromBlack = true }
        if (load.takeCancel()) { jobBack(); return }; if (load.takeRetry()) streamer.again()
        val v = streamer.firstView(boat.x, boat.y, true); val m = marksUp()
        if (v < 1f) viewAt = 0L else if (viewAt == 0L) viewAt = now
        // the palaces and bridges near by are waited for a little, the pontoon one walks on a little longer; the city itself always
        val since = if (viewAt == 0L) 0f else (now - viewAt) / 1e9f; val all = v >= 1f && (m >= 1f || since > 1.5f) && (gangReady() || since > 6f)
        if (SelfTest.on) { if (v < 1f) load.note = "city %.2f".format(v) else if (m < 1f) load.note = "city there after %.1f s, monuments %.2f".format(load.age(), m) }
        load.set("vista", if (all) 1f else min(0.97f, v * 0.75f + m * 0.25f))
        if (all && load.settled() || load.phase == StartLoad.Phase.FAILED && !load.cancellable) {
            if (!gangReady()) com.blazebaal.venice.jobs.CrewRun.skipWalk()
            respawnHold = 0f; blackIn = 0.55f; GameState.black = 0f; streamer.hold = null; peeked = ""; viewAt = 0L; load.open(); com.blazebaal.venice.StartLog.add(ctx, load.story(), load.age()); jobFrom = null; arriveAs = arrayOf("Si riparte", "")
        }
    }
    /** of the monuments, bridges and stops one would see at once from the boat, how many have a model on the GPU */
    private fun marksUp(x: Float = boat.x, y: Float = boat.y): Float { var all = 0; var up = 0; for (l in landmarks) { if (hypot(l.x - x, l.y - y) - l.r > 110f || l.fullM == null && l.lodM == null) continue; all++; if (l.nearMesh != null || l.farMesh != null) up++ }; return if (all == 0) 1f else up.toFloat() / all }
    // ---- any other black that lasts (a station's rooms, a workshop's hall, a colleague's scene): the same screen, never a plain black one
    private var blackSince = 0L; private var waiting = false; private var lightNs = 0L
    private fun blackNow() = max(max(StationVisit.black(), 0f), max(max(max(max(max(GameState.black, GameState.jobBlack), blackIn), Dealer.black()), Workshop.black()), GameState.fuelBlack))
    private fun hallMissing() = Workshop.inside() && wsScene?.let { it.ready && it.siteId == Workshop.current?.id } != true
    /** a start or an arrival of its own takes over from the black that was only being watched */ private fun unwatch() { if (waiting) { waiting = false; load.stop() } }
    private fun watchBlack() {
        val now = System.nanoTime(); if (wreckT < 0f && respawnHold <= 0f) GameState.lighten(((now - lightNs) / 1e9f).coerceIn(0f, 0.1f)); lightNs = now; val dark = blackNow() > 0.98f || hallMissing()
        if (!dark) { blackSince = 0L; if (waiting) { waiting = false; load.open() }; return }
        if (load.busy && !waiting) return; if (blackSince == 0L) blackSince = now
        val st = StationVisit.phase; val coming = st == StationVisit.Phase.COMING
        if (!waiting) { if (now - blackSince < 120_000_000L || jobGo != null || respawnHold > 0f) return
            val (t, w) = when { coming -> (StationVisit.site?.name ?: "Stazione") to "Preparo le stanze"; StationVisit.black() > 0.98f -> "Torni fuori" to "Preparo la città intorno a te"; Workshop.scripted() -> "Cantiere" to "Preparo l'officina"; Dealer.scripted() -> "Concessionario" to "Preparo il salone"; else -> "Un momento" to "Preparo la scena" }
            waiting = load.begin("", t, if (coming) "In centrale trovi missioni, casi e colleghi." else "", coming, listOf(StartLoad.Part("attesa", w, 1f))); if (!waiting) return; load.fromBlack = true }
        if (coming && load.takeCancel()) { waiting = false; load.stop(); StationVisit.giveUp(); return }; if (load.takeRetry()) { streamer.again(); rooms?.release() }
        val h = streamer.hold; load.set("attesa", 0.98f * when { coming -> (rooms?.progress ?: 0f) * 0.6f + (if (h == null) 0f else streamer.firstView(h[0], h[1], false)) * 0.4f; hallMissing() -> wsScene?.progress ?: 0f; else -> streamer.firstView(boat.x, boat.y, true) })
    }
    private fun updateWreck(rdt: Float, sdt: Float) {
        if (respawnHold > 0f) arriving() else if (blackIn > 0f) blackIn = max(0f, blackIn - rdt * 1.25f)
        // a stale "keep the start loaded" (left to the menu mid-crash...) must never pin tiles for good
        if (wreckT < 0f && respawnHold <= 0f && jobGo == null && peeked.isEmpty() && streamer.hold != null && !StationVisit.on && StationVisit.black() <= 0f) streamer.hold = null
        GameState.wrecked = wreckT >= 0f || respawnHold > 0f || blackIn > 0.4f
        blastFlash = max(0f, blastFlash - rdt * 1.8f)
        if (SelfTest.boom) { SelfTest.boom = false; if (wreckT < 0f) startWreck() }
        if (wreckT < 0f) return
        wreckT += rdt
        if (!exploded && !com.blazebaal.venice.jobs.CrewRun.riding) hulk(sdt)
        // through your own eyes: the engine goes up and the fire fills the boat, and with it over you the picture goes outside (everybody aboard is dead by then)
        val late = if (wreckIn) IN_S else 0f; val w = wreckT - late
        if (wreckIn && !exploded && wreckT >= 0.5f) { val c = cos(boat.heading); val s = sin(boat.heading); if (fireT < 0f) { fireT = 0f; blastFlash = 0.7f; Audio.event(Audio.EV_EXPLODE, 1f, boat.x, boat.y) }; val was = fireT; fireT += rdt
            if ((was / 0.12f).toInt() != (fireT / 0.12f).toInt() || was == 0f) blast.inside(camX, camY, camZ, camX + c * 1.9f, camY + s * 1.9f, camZ - 0.55f); GameState.fire = (fireT / 0.55f).coerceIn(0f, 1f) }
        if (!exploded && w >= 1.0f) explodeNow()
        if (exploded) GameState.fire = max(0f, GameState.fire - rdt * 5f)
        GameState.wasted = when { w < 1.5f -> 0f; else -> min(1f, (w - 1.5f) / 0.5f) }
        // carried: the wreck stays on the screen, seen from all round, until whoever drives has a boat again; you used to be put back aboard the sunk one
        val c = com.blazebaal.venice.jobs.CrewRun
        if (c.riding) { if (c.wreck && w < 30f || w < 3.4f) wreckOut = 0f else { wreckOut += rdt; GameState.black = smooth((wreckOut / 0.6f).coerceIn(0f, 1f)); if (wreckOut >= 0.7f) respawn() }; return }
        GameState.black = smooth(((w - 3.4f) / 1.5f).coerceIn(0f, 1f))
        if (w >= 5.0f) respawn()
    }

    private var wreckOut = 0f; private val wreckOrbit = WreckOrbit()
    private fun explodeNow() {
        exploded = true; if (wreckIn) { subjX = boat.x; subjY = boat.y; lookX = subjX; lookY = subjY; lookZ = max(1f, boat.z + 0.8f) }
        val bm = boatModel()
        subjX = boat.x; subjY = boat.y; subjZ = max(1f, boat.z + 0.8f)
        blast.explode(boat.x, boat.y, max(0.3f, boat.z + 0.7f), hvx, hvy)
        val rnd = java.util.Random()
        // every section still together is thrown off by the blast, out from the centre and up
        for (ci in chunkBin.indices) {
            if (!parts.off(ci, bigBoat)) continue
            val cc = chunkCentres[ci]; val w = objToWorld(bm, cc[0], cc[1], cc[2])
            val ox = w[0] - boat.x; val oy = w[1] - boat.y; val ol = max(0.3f, hypot(ox, oy))
            val sp = 5f + rnd.nextFloat() * 9f
            blast.fling(Blast.Piece(ci, bm, w[0], w[1], w[2]), hvx * 0.5f + ox / ol * sp, hvy * 0.5f + oy / ol * sp, max(0f, hvz) * 0.5f + 5f + rnd.nextFloat() * 10f, 2f + rnd.nextFloat() * 8f, if (rnd.nextFloat() < 0.55f) 3f + rnd.nextFloat() * 5f else 0f)
        }
        if (!damage.cowlLost) { val cw = objToWorld(bm, -0.32f, 0f, 0.72f); blast.fling(Blast.Piece(-1, bm, cw[0], cw[1], cw[2]), hvx * 0.3f, hvy * 0.3f, 12f, 8f, 4f) }
        val ew = objToWorld(bm, -0.3f, 0f, 0.6f); blast.fling(Blast.Piece(-2, bm, ew[0], ew[1], ew[2]), hvx * 0.3f - cos(boat.heading) * 4f, hvy * 0.3f - sin(boat.heading) * 4f, 9f, 5f, 6f)
        if (glassMesh != null) { val g = objToWorld(bm, 2.0f, 0f, 1.1f); blast.shards(g[0], g[1], g[2], hvx, hvy); if (parts.smash(bigBoat)) { glassMesh?.release(); glassMesh = null } }
        fx.burst(boat.x, boat.y, 1f)
        blastFlash = 1f
        Audio.event(Audio.EV_EXPLODE, 1f, boat.x, boat.y)
    }

    private fun respawn() {
        if (police.on && !com.blazebaal.venice.jobs.CrewRun.riding) com.blazebaal.venice.jobs.PaneLink.mend()
        wreckT = -1f; exploded = false; GameState.fire = 0f; wreckIn = false
        // carried: you come back where whoever drives comes back, with his boat, and it isn't yours to pay for
        if (com.blazebaal.venice.jobs.CrewRun.riding) { remoteBlast.absorb(blast); restoreBoat(); cameraHome(); GameState.wasted = 0f; GameState.black = 1f; com.blazebaal.venice.jobs.CrewRun.jump = true; return }
        // the salvage: your boat brought back and rebuilt, paid by you and your insurance (core/Insurance). The job's boat is the company's
        if (Settings.damage && !wreckJob) {
            val price = BoatGarage.activeModel().price
            val pay = Insurance.youPay(price); val total = Insurance.salvage(price)
            val took = min(pay.toLong() * 100L, Jobs.cents); if (took > 0) Jobs.spend(took)
            Events.post("RECUPERO DELLA BARCA: € $pay", if (pay < total) Events.GOOD else Events.WARN,
                if (Insurance.level > 0) "l'assicurazione ha pagato € ${total - pay}" else "senza assicurazione: si può fare nelle impostazioni", cooldownMs = 0)
        }
        val home = svc?.let { sv -> com.blazebaal.venice.jobs.JobPoints.points?.let { JobRules.start(sv.job, it, boat.x, boat.y) } }
        if (com.blazebaal.venice.jobs.RaceRun.locked) { boat.resetMotion(); boat.resetWakeContact(); com.blazebaal.venice.jobs.RaceRun.back(); restoreBoat(); cameraHome(); GameState.wasted = 0f; GameState.black = 1f; respawnHold = 1.2f; return }
        arriveAs = arrayOf(if (home != null) "Si riparte" else "Si riparte", if (home != null) "Il lavoro continua: torni al pontile con la barca riparata." else "La barca è stata recuperata: riparti da qui.")
        if (home != null) { boat.x = home.x; boat.y = home.y; boat.heading = home.h; boat.resetMotion() }
        else { boat.x = SPAWN_X; boat.y = SPAWN_Y; boat.heading = SPAWN_H; boat.resetMotion(); findWater(true) }
        remoteBlast.absorb(blast)   // our burning debris stays afloat in the world, visible when we return
        restoreBoat()
        cameraHome()
        GameState.wasted = 0f; GameState.black = 1f
        respawnHold = 4f
    }
    private fun cameraHome() {
        // the camera straight to its place behind the boat (it must not glide across the city from the wreck)
        camX = boat.x - cos(boat.heading) * 8f; camY = boat.y - sin(boat.heading) * 8f; camZ = 3.2f
        camSX = camX; camSY = camY; camSZ = camZ; camSYaw = boat.heading; camOffX = Float.NaN; camArm = 1f; camLift = 0f; camYawOff = 0f
        propX = Float.NaN
    }
    private fun restoreBoat() {
        damage.reset(); blast.clear(); zones.reset(); GameState.zones = zones.health.copyOf()
        if (bigBoat || wreckJob) { wreckJob = false; return }      // (the job's boat has been mended: nothing has happened to yours)
        mendOwn()
    }
    /** the wreck was of a job's boat, whatever has become of the job since */ private var wreckJob = false
    /** your own boat whole again: her hull, her paint, her windscreen */
    private fun mendOwn() {
        val bo = bodyOrig; val bd = bodyData
        if (bo != null && bd != null && dentedAny) { bodyData = bo; bodyMesh?.update(bo) }
        parts.mend(); dirtyChunk.clear(); dentedAny = false; dentN = 0
        glassOrig?.let { if (parts.glass) { glassMesh?.release(); glassMesh = Mesh(it); parts.glass = false } }
    }

    private fun drawBlast(vp: FloatArray, src: Blast = blast) {
        val bmh = blastMesh ?: return
        if (src.pieces.isNotEmpty()) {
            generic.use()
            for (pc in src.pieces) {
                generic.mat4("uModel", pc.model())
                when (pc.mesh) {
                    -1 -> cowlMesh?.draw(); -2 -> engineMesh?.draw()
                    else -> if (pc.mesh < chunkFirst.size) bodyMesh?.drawRange(chunkFirst[pc.mesh], chunkCount[pc.mesh])
                }
            }
        }
        val sp = blastP ?: return
        if (blastT == 0) return
        glEnable(GL_BLEND); glDepthMask(false)
        sp.use(); common(sp, vp, ident, -1000f, false); sp.f("uEmisK", lowK())
        glActiveTexture(GL_TEXTURE11); glBindTexture(GL_TEXTURE_2D, blastT); sp.i("uBlastT", 11)
        // smoke/shockwave/debris normal-blended far-to-near, then fire/embers additive on top
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        var n = src.build(blastData, camX, camY, camZ, false)
        if (n > 0) { bmh.upload(blastData, n); bmh.draw() }
        glBlendFunc(GL_SRC_ALPHA, GL_ONE)
        n = src.build(blastData, camX, camY, camZ, true)
        if (n > 0) { bmh.upload(blastData, n); bmh.draw() }
        glDepthMask(true); glDisable(GL_BLEND)
    }

    private fun loadMeshData(asset: String): FloatArray? = readMeshFloats(ctx, asset)

    private var camBridge = -1; private var camBridgeUp = true; private var camBridgeT = 0f
    /** the height the camera must be at, at x, y, so it isn't inside a bridge: over the deck or under the arch,
     *  whichever it is nearer (decided once per bridge, so it doesn't flip-flop) */
    /** is (x, y, z) inside a bridge's stone (deck, arch, parapets, steps), with a margin m - no side effects */
    private fun insideBridge(x: Float, y: Float, z: Float, m: Float): Boolean = insideBridgeIn(bridgeCol, x, y, z, m)
    private fun insideBridgeIn(list: ArrayList<BridgeInst>, x: Float, y: Float, z: Float, m: Float): Boolean {
        for (i in 0 until list.size) { val b = list[i]
            val dx = x - b.x; val dy = y - b.y
            if (abs(dx) > b.r || abs(dy) > b.r) continue
            val sh = b.shape
            val lx = (dx * b.c + dy * b.s) / b.sx; val ly = (-dx * b.s + dy * b.c) / b.sy
            if (lx < sh.minX - m / b.sx || lx > sh.maxX + m / b.sx || abs(ly) > sh.halfW + m / b.sy) continue
            val f = ((lx - sh.minX) / max(sh.maxX - sh.minX, 0.1f) * (NB - 1)).coerceIn(0f, NB - 1f)
            val k = f.toInt().coerceAtMost(NB - 2); val t = f - k
            val lo = b.z0 + b.sz * (sh.lo[k] + (sh.lo[k + 1] - sh.lo[k]) * t)
            val hi = b.z0 + b.sz * (sh.hi[k] + (sh.hi[k + 1] - sh.hi[k]) * t)
            if (z > lo - m && z < hi + m) return true
        }
        return false
    }
    private fun bridgeClear(x: Float, y: Float, z: Float, floor: Float): Float {
        fun under(b: BridgeInst): Boolean {
            val dx = boat.x - b.x; val dy = boat.y - b.y
            val lx = (dx * b.c + dy * b.s) / b.sx; val ly = (-dx * b.s + dy * b.c) / b.sy
            return lx > b.shape.minX && lx < b.shape.maxX && abs(ly) < b.shape.halfW + 1f / b.sy
        }
        for ((i, b) in bridgeCol.withIndex()) {
            val dx = x - b.x; val dy = y - b.y
            if (abs(dx) > b.r || abs(dy) > b.r) continue
            val sh = b.shape
            val lx = (dx * b.c + dy * b.s) / b.sx; val ly = (-dx * b.s + dy * b.c) / b.sy
            // a generous box round the bridge: the camera starts easing down well before the arch, not at its edge
            if (lx < sh.minX - 1.5f / b.sx || lx > sh.maxX + 1.5f / b.sx || abs(ly) > sh.halfW + 2.6f / b.sy) continue
            val f = ((lx - sh.minX) / max(sh.maxX - sh.minX, 0.1f) * (NB - 1)).coerceIn(0f, NB - 1f)
            val k = f.toInt().coerceAtMost(NB - 2); val t = f - k
            val lo = b.z0 + b.sz * (sh.lo[k] + (sh.lo[k + 1] - sh.lo[k]) * t)
            val hi = b.z0 + b.sz * (sh.hi[k] + (sh.hi[k + 1] - sh.hi[k]) * t)
            val m = 0.6f
            if (z <= lo - m || z >= hi + m) continue
            // under the arch whenever there is room under it (going over and back made the jump after a bridge);
            // over only a bridge too low to pass under
            if (camBridge != i) { camBridge = i; camBridgeUp = !(lo - m > floor + 0.4f) }
            camBridgeT = 1.2f
            return if (camBridgeUp || lo - m < floor + 0.2f) hi + m else lo - m
        }
        return z
    }

    private val bboxCache = HashMap<BuildingData, FloatArray>()
    /** what the camera has to stay above at x, y: a building's roofs, the quay, or nothing (water) */
    private fun obstacleTop(x: Float, y: Float): Float {
        // the monuments first (the Basilica, the Campanile, the Doge's Palace...: real models, not footprints)
        var lm = -100f
        for (g in lmHeights) { val z = g.top(x, y); if (z > lm) lm = z }
        if (lm > -50f) return lm + 0.8f
        if (world.solid(x, y) < 0.5f) return -10f
        val (tx, ty) = world.tileCoords(x, y)
        val t = world.tile(tx, ty) ?: return Z.GROUND + 1f
        val lx = x - t.ox; val ly = y - t.oy
        for (b in t.buildings) {
            val n = b.ringSizes.firstOrNull() ?: continue
            val bb = bboxCache.getOrPut(b) {
                var a = Float.MAX_VALUE; var c = Float.MAX_VALUE; var e = -Float.MAX_VALUE; var f = -Float.MAX_VALUE
                for (k in 0 until n) { a = min(a, b.xy[k * 2]); c = min(c, b.xy[k * 2 + 1]); e = max(e, b.xy[k * 2]); f = max(f, b.xy[k * 2 + 1]) }
                floatArrayOf(a, c, e, f)
            }
            if (lx < bb[0] || ly < bb[1] || lx > bb[2] || ly > bb[3]) continue
            var inside = false; var j = n - 1
            for (k in 0 until n) {
                val xi = b.xy[k * 2]; val yi = b.xy[k * 2 + 1]; val xj = b.xy[j * 2]; val yj = b.xy[j * 2 + 1]
                if ((yi > ly) != (yj > ly) && lx < (xj - xi) * (ly - yi) / (yj - yi) + xi) inside = !inside
                j = k
            }
            if (inside) return Z.GROUND + b.height + 4f            // plus the roof
        }
        return Z.GROUND + 1.1f                                       // fondamenta, campo: over it, not through it
    }
    /** how far (0..1) the camera can go from the pivot towards `to` before it would enter a building */
    private fun armFree(px: Float, py: Float, pz: Float, qx: Float, qy: Float, qz: Float): Float {
        val len = hypot(qx - px, qy - py)
        val n = max(2, (len / 0.45f).toInt())
        for (k in 1..n) {
            val f = k / n.toFloat()
            if (f * len < 1.8f) continue                  // the boat's own footprint: it may be touching a wall
            val x = px + (qx - px) * f; val y = py + (qy - py) * f; val z = pz + (qz - pz) * f
            if (!airClear(x, y, z, CAM_R)) return max(0f, (k - 1) / n.toFloat() - 0.35f / max(len, 0.1f))
        }
        return 1f
    }
    /** how much later the boat bursts when you are in it with your eyes open: the fire takes that long to reach you */ private val IN_S = 0.35f
    private var camSX = Float.NaN; private var camSY = 0f; private var camSZ = 0f
    /** the lens' clearance: the near plane's corners (0.3 m ahead, up to ~0.6 m to the side) plus a little */
    private val CAM_R = 0.75f
    private var camArm = 1f; private var camLift = 0f; private var camTouchT = -100f

    private class WaterMesh(grid: LagoonGrid, low: LagoonGrid? = null) {
        val coarse = low?.let { g -> SubCells(IntArray(g.first.size) { grid.used + g.first[it] }, g.count, g.box) }
        private val mesh = Mesh(grid.positions, 3, intArrayOf(3))
        private val size = grid.used
        val blocks = SubCells(grid.first, grid.count, grid.box)
        init {
            val bytes = (size + (low?.used ?: 0)) * 2
            val data = java.nio.ByteBuffer.allocateDirect(bytes).order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
            data.put(grid.indices, 0, size)
            if (low != null) data.put(low.indices, 0, low.used)
            data.position(0)
            val id = IntArray(1)
            glGenBuffers(1, id, 0)
            glBindVertexArray(mesh.vao)
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, id[0])
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, bytes, data, GL_STATIC_DRAW)
            glBindVertexArray(0)
        }
        fun draw() = drawRange(0, size)
        fun drawRange(first: Int, n: Int) {
            glBindVertexArray(mesh.vao)
            glDrawElements(GL_TRIANGLES, n, GL_UNSIGNED_SHORT, first * 2)
            Bench.draws++
            Bench.verts += n
            Bench.catVerts[Bench.cat] += n.toLong()
        }
    }
    private var nearBlocks: SubCells? = null; private var midBlocks: SubCells? = null
    /** a water grid, only the blocks in view (bounds +-4 m in height for the waves and the wake, 1 m sideways for
     *  the chop): the blocks behind and beside the camera were vertex-shaded for ambient waves for nothing */
    private fun drawGrid(m: WaterMesh?, c: SubCells?, cx: Float, cy: Float) {
        m ?: return
        if (c == null || !Bench.on("wcull")) { m.draw(); return }
        var runFirst = 0; var runCount = 0
        val low = if ((Settings.simple || Settings.quality <= Settings.BALANCED) && Bench.on("waterLod")) m.coarse else null
        for (i in c.count.indices) {
            if (c.count[i] == 0) continue
            val hx = (c.box[i * 4 + 2] - c.box[i * 4]) * 0.5f + 1f; val hy = (c.box[i * 4 + 3] - c.box[i * 4 + 1]) * 0.5f + 1f
            val x = cx + c.box[i * 4] + hx - 1f; val y = cy + c.box[i * 4 + 1] + hy - 1f
            if (!boxVisible(x - hx, y - hy, -4f, x + hx, y + hy, 4f)) continue
            val block = if (low != null && max(abs(x-cx),abs(y-cy)) > 20f &&
                !WakeWaves.disturbedAt(x,y,hx,hy)) low else c
            val n = block.count[i]
            if (runCount > 0 && runFirst + runCount == block.first[i]) runCount += n
            else { if (runCount > 0) m.drawRange(runFirst, runCount); runFirst = block.first[i]; runCount = n }
        }
        if (runCount > 0) m.drawRange(runFirst, runCount)
    }

    /** Puts the boat on open water: only if it is on land, or (strict) anywhere that is not clear on all sides. */
    private fun findWater(strict: Boolean = false) {
        fun clear(x: Float, y: Float, r: Float) = world.solid(x, y) < 0.05f && world.solid(x + r, y) < 0.05f && world.solid(x - r, y) < 0.05f && world.solid(x, y + r) < 0.05f && world.solid(x, y - r) < 0.05f
        val r0 = if (strict) 6f else 4f
        if (!strict && world.solid(boat.x, boat.y) < 0.2f) return
        if (strict && clear(boat.x, boat.y, r0)) return
        for (r in 1..300) for (k in 0 until 16) {
            val a = k * PI.toFloat() / 8
            val x = boat.x + cos(a) * r; val y = boat.y + sin(a) * r
            if (clear(x, y, r0)) { boat.x = x; boat.y = y; return }
        }
    }

    // ---------------------------------------------------------------- what's happening, as HUD texts
    private var ears: Ears? = null
    private var scrapeSnd = 0f; private var vzMin = 0f; private var slapCd = 0f
    private fun feedAudio(paused: Boolean) {
        Audio.paused = paused; Audio.menu = false
        Audio.master = Settings.volMaster; Audio.engineVol = Settings.volEngine; Audio.ambienceVol = Settings.volAmbience; Audio.sfxVol = Settings.volSfx; Audio.radioVol = Settings.volVoice; Audio.sirenVol = Settings.volSiren; Audio.trafficVol = Settings.volTraffic
        com.blazebaal.venice.audio.Music.volume = Settings.volMusic; Audio.waterVol = Settings.volWater / 0.8f; Audio.waterBow = Settings.waterBow; Audio.waterLap = Settings.waterLap; Audio.waterFx = Settings.waterFx
        val e = ears ?: Ears(world).also { ears = it }; e.mine(svc?.model, taxiMode, police.on, max(5f, boat.topSpeed()), if (Settings.damage && svc == null) damage.hits else 0); e.place(0.0167f, boat.x, boat.y, boat.heading)
        Audio.siren = com.blazebaal.venice.jobs.AmbulanceRun.sirenOn; policeNoise()
        Audio.sirenAmb = com.blazebaal.venice.jobs.AmbulanceRun.sirenOn
        Audio.boatMute = wreckT >= 0f || respawnHold > 0f || com.blazebaal.venice.jobs.RaceRun.unseen
        Audio.starving = svc == null && Controls.engineOn && (Fuel.sputtering || Fuel.dry); Audio.engineOn = Controls.engineOn && !rowing && !Fuel.dry && !(Fuel.sputtering && Fuel.power < 0.5f); Audio.throttle = Controls.throttle() * Fuel.power; Audio.speed = abs(boat.surge)
        Audio.trim = Controls.trim; Audio.airborne = boat.airborne
        Audio.revBlip = boat.slam
        // rising off a wave the prop comes up (load drops), slamming down it bites hard again
        Audio.propLoad = if (boat.airborne) 0f else (1f - boat.ventilation) * (1f - ((boat.vz - 0.25f) * 0.7f).coerceIn(0f, 0.85f)) * (if (boat.vz < -0.8f) 1f else 1f)
        Audio.nearLand = ((0.11f - boat.waveAmp) / 0.075f).coerceIn(0f, 1f)
        Audio.waveAmp = boat.waveAmp
        Audio.tangle = boat.entangle.coerceIn(0f, 1f)
        // nearest pontoon (they creak only when you're close)
        val pts = LiveBoats.pontoons
        var pd = 1e9f; var pxN = 0f; var pyN = 0f
        var i = 0
        while (i + 1 < pts.size) { val d = hypot(pts[i] - boat.x, pts[i + 1] - boat.y); if (d < pd) { pd = d; pxN = pts[i]; pyN = pts[i + 1] }; i += 2 }
        Audio.pontoonX = pxN; Audio.pontoonY = pyN; Audio.pontoonD = pd
        val wx = (Settings.liveWeather && Weather.live) || Weather.override > 0
        Audio.rain = if (wx) Weather.rainIntensity() else 0f
        Audio.wind = if (wx) { val w = Weather.windVecInto(windScratch); (hypot(w[0], w[1]) * 3.6f / 45f).coerceIn(0f, 1f) } else 0.1f
        Audio.lx = camX; Audio.ly = camY; Audio.lyaw = boat.heading + camYawOff
        val near = e.boats(LiveBoats.audio, npcPoses, npcIds, moored?.catalog?.variants, remotes, remoteExploded, ::hullOf, ::officerSeat)
        Audio.boats = com.blazebaal.venice.jobs.RaidRun.sounds(if (police.on) com.blazebaal.venice.jobs.PoliceRun.sounds(near) else near, boat.x, boat.y)
        while (true) {
            val c = LiveBoats.cues.poll() ?: break
            when (c[0]) {
                LiveBoats.CUE_DOCK -> Audio.event(Audio.EV_DOCK, 1f, c[1], c[2])
                LiveBoats.CUE_DEPART -> Audio.event(Audio.EV_DEPART, 1f, c[1], c[2])
                LiveBoats.CUE_HORN -> Audio.event(Audio.EV_HORN, c[3], c[1], c[2], c[4])
                LiveBoats.CUE_WAKE -> Audio.event(Audio.EV_WAKE, c[3])
            }
        }
    }
    private var wakeKind = 0; private var wakeHold = 0f
    private var planArmed = true; private var trimCat = -1; private var airT = 0f; private var lastEngine = true; private var lastLever = 0f
    private fun watchEvents(dt: Float) {
        val kmh = boat.speedKmh()
        if (planArmed && kmh > 32f && boat.surge > 0f && System.currentTimeMillis() - com.blazebaal.venice.jobs.RaceRun.goAt > 6000L) { Events.post("PLANATA", Events.GOOD, "lo scafo è sul plano"); planArmed = false }
        if (kmh < 22f) planArmed = true
        // the water column / wake type follows the trim
        val tp = Controls.trimPct
        // the trim gauge: 40-60 the fastest, 60-80 the column of water grows tall, from 85 the hull porpoises
        val cat = when { tp < 40 -> 0; tp < 60 -> 1; tp < 80 -> 2; tp < 85 -> 3; else -> 4 }
        if (kmh > 45f && cat != trimCat) {
            when (cat) {
                0 -> Events.post("SCIA BASSA", Events.WATER, "trim giù · prua nell'acqua, più presa in curva", "trimcat", 1200)
                1 -> Events.post("ASSETTO DA VELOCITÀ", Events.GOOD, "massima velocità", "trimcat", 1200)
                2 -> Events.post("COLONNA D'ACQUA", Events.WATER, "il motore alza una colonna d'acqua", "trimcat", 1200)
                3 -> Events.post("COLONNA ALTA", Events.WARN, "ancora un po' e la prua comincia a saltare", "trimcat", 1200)
                else -> Events.post("SCOLONNI", Events.BAD, "la barca salta e sbatte sull'acqua · abbassa il trim", "trimcat", 1200)
            }
            trimCat = cat
        }
        if (kmh < 35f) trimCat = -1
        // the wake changes with speed and how you steer: a blue note each time it turns into another kind
        val wk = when {
            boat.surge < -0.5f -> 0
            kmh < 5f -> 1
            kmh < 18f -> 2
            kmh < 32f -> 3
            kmh < 70f -> 4
            else -> 5
        }
        val wkNow = wk
        if (wkNow == wakeKind) wakeHold = 0f else { wakeHold += dt; if (wakeHold > 0.5f) { wakeHold = 0f; wakeKind = wkNow
            when (wkNow) {
                2 -> Events.post("SCIA CALMA", Events.WATER, "piccole onde a V dietro lo scafo", "wake", 800)
                3 -> Events.post("ONDA DI PRUA", Events.WATER, "lo scafo spinge l'acqua: onda alta, scia larga", "wake", 800)
                4 -> Events.post("SCIA BIANCA LUNGA", Events.WATER, "sei sul plano: la scia si allunga e si stringe", "wake", 800)
                5 -> Events.post("SCIA STRETTA", Events.WATER, "più veloce, più sottile, più bianca", "wake", 800)
            } } }
        if (boat.porpoise > 0.35f) Events.post("ASSETTO TROPPO ALTO", Events.BAD, "abbassa il trim", cooldownMs = 5000)
        if (boat.impact > 0f) {
            when (boat.impactKind) {
                3 -> Events.post("URTO CON IL VAPORETTO", Events.BAD, "${(boat.impact * 3.6f).roundToInt()} km/h", "urto")
                2 -> Events.post("URTO CONTRO IL PONTILE", Events.WARN, "${(boat.impact * 3.6f).roundToInt()} km/h", "urto")
                4 -> Events.post("URTO CONTRO UNA BRICOLA", Events.WARN, "${(boat.impact * 3.6f).roundToInt()} km/h", "urto")
                5, 6, 7, 8 -> Events.post("URTO CON UNA BARCA ORMEGGIATA", Events.WARN, "${(boat.impact * 3.6f).roundToInt()} km/h", "urto")
                15, 16, 17, 18 -> Events.post("URTO CON UN'ALTRA BARCA", Events.BAD, "${(boat.impact * 3.6f).roundToInt()} km/h", "urto")
                else -> Events.post("URTO", Events.WARN, "contro la fondamenta · ${(boat.impact * 3.6f).roundToInt()} km/h", "urto")
            }
            Audio.event(Audio.EV_IMPACT, boat.impact, kind = (if (boat.impactKind >= 15) boat.impactKind - 10 else boat.impactKind).toFloat())
            takeHit()
            boat.impact = 0f
        }
        if (boat.scrape > 0.25f) Events.post("STRISCIATA", Events.WARN, "sul marmo della fondamenta", cooldownMs = 2500)
        scrapeSnd -= dt
        if (boat.scrape > 0.1f && scrapeSnd <= 0f) { Audio.event(Audio.EV_SCRAPE, 1f); scrapeSnd = 0.45f }
        // the hull meeting a wave: at the bottom of each drop, a slap as loud as the drop was fast
        slapCd -= dt
        if (!boat.airborne) {
            if (boat.vz < vzMin) vzMin = boat.vz
            if (boat.vz > -0.02f && vzMin < -0.08f) {
                if (slapCd <= 0f && abs(boat.surge) < 12f) { Audio.event(Audio.EV_SLAP, -vzMin); slapCd = 0.2f }
                vzMin = 0f
            }
        } else vzMin = 0f
        if (boat.airborne) airT += dt else { if (airT > 0.45f) Events.post("SALTO", Events.GOOD, String.format("%.1f s in aria", airT).replace('.', ',')); airT = 0f }
        if (kmh > 138f) Events.post("VELOCITÀ MASSIMA", Events.GOOD, "140 km/h", cooldownMs = 20000)
        if (Controls.engineOn != lastEngine) { Events.post(if (Controls.engineOn) "MOTORE ACCESO" else "MOTORE SPENTO", Events.INFO, key = "engine", cooldownMs = 300); lastEngine = Controls.engineOn }
        val lv = Controls.throttle()
        if (lv < -0.05f && lastLever >= -0.05f) Events.post("RETROMARCIA", Events.GOOD, cooldownMs = 2000)
        lastLever = lv
        // waypoint reached: it disappears
        // Taxi guidance stays visible all the way to ORMEGGIA (9 m), even after a missed approach.
        if (GameState.hasWaypoint() && !(taxiMode && taxiWpFor?.let { it.cx == GameState.wpX && it.cy == GameState.wpY } == true)
            && hypot(GameState.wpX - boat.x, GameState.wpY - boat.y) < 28f) {
            // (the police's own card already says where you are and what to do there)
            if (!police.on) Events.post("ARRIVATO", Events.WATER, GameState.wpName.uppercase(), cooldownMs = 500)
            GameState.clearWaypoint()
        }
    }

    /** Fog distances from the render distance + fog setting, and fog / sky colours from the live weather. */
    private fun dayLight() {
        if (Settings.dayNight == 1 && GameState.hourOverride.isNaN()) {
            afternoonSun.copyInto(sunDir)
            floatArrayOf(3.3f, 2.95f, 2.45f).copyInto(sunClear); floatArrayOf(0.62f, 0.68f, 0.76f).copyInto(fogClear); floatArrayOf(0.16f, 0.30f, 0.62f).copyInto(zenithClear)
            floatArrayOf(0.34f, 0.42f, 0.56f).copyInto(skyAmb); floatArrayOf(0.20f, 0.18f, 0.15f).copyInto(groundAmb)
            winLit = 0f; lampLit = 0f; stars = 0f; dusk = 0f; nightExposure = 1f
            for (i in 0..2) { fogGrey[i] = fogGreyDay[i]; zenithGrey[i] = zenithGreyDay[i] }
            return
        }
        DayCycle.update(GameState.hourOverride)
        DayCycle.sunDir.copyInto(sunDir); DayCycle.sunCol.copyInto(sunClear); DayCycle.horizon.copyInto(fogClear); DayCycle.zenith.copyInto(zenithClear)
        DayCycle.skyAmb.copyInto(skyAmb); DayCycle.groundAmb.copyInto(groundAmb)
        // overcast at night is dark too: the grey targets scale with how much light there is
        val lum = (fogClear[0] * 0.3f + fogClear[1] * 0.59f + fogClear[2] * 0.11f) / 0.67f
        for (i in 0..2) { fogGrey[i] = fogGreyDay[i] * min(1f, lum); zenithGrey[i] = zenithGreyDay[i] * min(1f, lum) }
        winLit = DayCycle.windows; lampLit = DayCycle.night; stars = if (Settings.simple) 0f else DayCycle.stars; dusk = if (Settings.simple) 0f else DayCycle.dusk
        // at night the light you see by is the city's: among the houses the windows, lamps and the glow on the
        // clouds; out on the lagoon almost nothing - the stars if it's clear, darker still under cloud. The eye adapts
        // less where there is nothing to adapt to
        val n = DayCycle.night
        if (n > 0f) {
            val cloud = if ((Settings.liveWeather && Weather.live) || Weather.override > 0) Weather.clouds() else 0.4f
            val urban = if (gala) 1f else urban; val lit = (0.22f + 0.78f * urban) * (1f - 0.35f * cloud * (1f - urban))
            val kAmb = 1f - n * (1f - lit)
            for (i in 0..2) { skyAmb[i] *= kAmb; groundAmb[i] *= kAmb; fogClear[i] *= (1f - n * (1f - (0.3f + 0.7f * lit))) }
            if (gala) for (i in 0..2) { val q = 1f + n * (if (i == 2) 1.1f else 1.35f); skyAmb[i] *= q; groundAmb[i] *= q }      // (a great event by night: the floodlights and the fireworks light the water)
            nightExposure = 1f + (DayCycle.exposure - 1f) * (0.45f + 0.55f * urban)
            stars *= (1f - 0.9f * cloud)
        } else nightExposure = DayCycle.exposure
    }
    /** 0 open lagoon .. 1 among the houses: land around the camera, out to ~300 m (2 Hz) */
    private val gala get() = com.blazebaal.venice.jobs.RaceRun.apart && (raceNow()?.champ ?: 0) > 0
    private var urban = 1f; private var urbanT = 0f
    private fun updateUrban(dt: Float) {
        urbanT -= dt
        if (urbanT > 0f) return
        urbanT = 0.5f
        var land = 0f; var n = 0
        for (r in floatArrayOf(40f, 110f, 220f, 320f)) for (k in 0 until 12) {
            val a = k * PI.toFloat() / 6f + r
            land += if (world.solid(camX + cos(a) * r, camY + sin(a) * r) > 0.5f) 1f else 0f; n++
        }
        val target = (land / n / 0.35f).coerceIn(0f, 1f)        // a third of the ring on land = fully in town
        urban += (target - urban) * 0.25f
    }
    private var winLit = 0f; private var lampLit = 0f; private var stars = 0f; private var dusk = 0f; private var nightExposure = 1f
    private var dayClock = 0f

    /** the gunfight's things for this frame, and your boat's scars: kept, and gone once it has lain by a boatyard */
    private fun gunTick(dt: Float) {
        val m = moored?.playerModel ?: return; if (m[15] == 0f) return; val g = gunfight; val pf = ctx.getSharedPreferences("venice", Context.MODE_PRIVATE); if (holesT < 0f) { holesT = 0f; g.restore(pf.getString("police_holes", "") ?: "") }
        val v = ArmedScene.GameSpeed.v; v[0] = cos(boat.heading) * boat.surge; v[1] = sin(boat.heading) * boat.surge; val h = police.theirHull()
        com.blazebaal.venice.jobs.RaidRun.let { q -> for (e in q.bursts) blast.motor(e[0], e[1], e[2], e[3], e[4]); q.bursts.clear(); for (e in q.splashes) fx.burst(e[0], e[1], e[2]); q.splashes.clear() }
        val before = com.blazebaal.venice.jobs.ArmedRun.out.any { it === com.blazebaal.venice.core.Armed.Ev.Burst }; if (before) com.blazebaal.venice.jobs.ArmedRun.a?.let { a -> val q = a.spot(a.motorAt); blast.motor(q[0], q[1], q[2] + 0.1f, cos(a.p.boat.heading) * a.p.boat.surge, sin(a.p.boat.heading) * a.p.boat.surge) }
        ArmedScene.GameSpeed.dt = dt
        g.update(dt, m, h?.first, h?.second, h?.third, police::motors) { x, y, s -> fx.burst(x, y, s) }
        g.hand(if (exploded || driverBroken) null else driver, m, com.blazebaal.venice.jobs.ArmedRun.eye, boat.heading, if (com.blazebaal.venice.jobs.CrewRun.riding) crew else null)
        if ((g.mine.isNotEmpty() || WindscreenLife.any) && com.blazebaal.venice.jobs.ArmedRun.a == null && abs(boat.surge) < 1.5f && Workshop.SITES.any { hypot(boat.x - it.wx(0f, 0f), boat.y - it.wy(0f, 0f)) < 45f }) { holesT += dt; if (holesT > 3f) { holesT = 0f; com.blazebaal.venice.jobs.PaneLink.mend(); g.mine.clear(); g.dirty = true; Events.post("BARCA RIPARATA", Events.GOOD, "i fori sono stati chiusi", cooldownMs = 0) } } else holesT = 0f
        paneGlass.update(dt); com.blazebaal.venice.jobs.PaneLink.tick(dt, pf) { g.place(m, it) }
        if (SelfTest.on) SelfTest.holes = g.count
        if (g.dirty) { g.dirty = false; pf.edit().putString("police_holes", g.save()).apply() }
    }
    /** the light of this picture for the weapons (render/GunPaint) */ private fun gunLight() { val k = lowK(); val s = litSun(k); val a = litSky(k); gunfight.paint.light(gunVp, sunDir, s, a, floatArrayOf(groundAmb[0] * k, groundAmb[1] * k, groundAmb[2] * k), camX, camY, camZ) }
    private val gunVp = FloatArray(16); private val paneGlass by lazy { ScreenGlass(ctx) }
    /** how far something solid is from [o] along [d], for a laser's dot */ private fun ahead(o: FloatArray, d: FloatArray): Float? { com.blazebaal.venice.jobs.RaidRun.raid?.let { val m = it.ray(o, d, Obstacles.npc + Obstacles.moored, 90f); return if (m.what > 1) m.t else null }; var t = 1.2f; while (t < 60f) { val z = o[2] + d[2] * t; if (z <= 0f) return null; if (z < 9f && world.solid(o[0] + d[0] * t, o[1] + d[1] * t) > 0.5f) return t; t += 0.5f }; return null }
    /** the rack in the launch, yours or the one you ride in, and in the launches near by: a gun that somebody has in his hands isn't in it */
    private fun rackDraw() {
        val A = com.blazebaal.venice.jobs.Armory; val R = com.blazebaal.venice.jobs.RaidRun; val W = com.blazebaal.venice.core.net.Wire; val me = moored?.playerModel ?: return; val C = com.blazebaal.venice.jobs.CrewRun
        fun out(who: Int) = if (who == W.me) (R.gun?.let { it.arm.long && it.up > 0.03f } == true) else R.gunOf(who)?.let { it.arm.long && it.up > 0.03f } == true
        if (me[15] != 0f && !Scope.outside) { gunLight(); val l = ArrayList<Pair<Arm, String>>(); A.rack?.let { if (!out(W.me)) l.add(it to A.skin(it)) }; for (w in (C.aboard.map { it.first } + (if (C.riding) listOf(C.driverWho) else emptyList())).distinct()) A.of(w).let { k -> k.long?.let { a -> if (!out(w)) l.add(a to k.skin2) } }; gunfight.rack(generic, me, l, true) }
        if (Settings.simple) return; for ((id, s) in remotes) { if (hypot(s[0] - camX, s[1] - camY) > 16f || !officerSeat(id)) continue; val w = com.blazebaal.venice.jobs.NetTie.who(id); val k = A.of(w); gunfight.rack(generic, transforms.set(s[0], s[1], s[2], s[3], -s[4], s[5], 1f, 0f, rackM), k.long?.let { a -> if (out(w)) emptyList() else listOf(a to k.skin2) } ?: emptyList(), false) }
    }
    private val rackM = FloatArray(16)
    private fun DayFogNow() { com.blazebaal.venice.jobs.DayFog.now = (fogDens / 0.012f).coerceIn(0f, 1f) }
    /** the sirens in the air: yours, and the patrols' that are on their way somewhere, each from where it is */
    private fun policeNoise() {
        val pr = com.blazebaal.venice.jobs.PoliceRun
        // behind the panes at the wheel of a boat with a cabin: the launch, the taxi, the ambulance, the barge
        if (!pr.on) { if (Audio.movers.isNotEmpty()) Audio.movers = emptyList(); Audio.cabin += ((if (Controls.cameraMode == 2 && bigBoat && !rowing) 0.85f else 0f) - Audio.cabin) * 0.06f; return }
        val out = ArrayList<FloatArray>(4)
        fun put(id: Float, kind: Float, x: Float, y: Float, z: Float, h: Float, w: Float) { if (out.size < 4) out.add(floatArrayOf(id, kind, x, y, z, h, w)) }
        if (pr.sirenOn) put(0f, Audio.MOVE_SIREN, boat.x, boat.y, 2f, boat.heading, 1f)
        for (q in pr.sirens()) put(q[0], Audio.MOVE_SIREN, q[1], q[2], 2f, 0f, 1f)
        com.blazebaal.venice.jobs.HeliOps.heli?.let { h -> out.add(floatArrayOf(90f, Audio.MOVE_HELI, h.x, h.y, h.z, h.yaw, h.load)) }
        Audio.movers = out; Audio.cabin += ((if (Controls.cameraMode == 2 && !police.helmEmpty) 1f else 0f) - Audio.cabin) * 0.06f
    }

    // ---- the boat's own lights, cast on the world (Shaders.boatRad / boatOnWater): the beam from the bow (the
    // workshop's spotlight bar, or the searchlight switch on the dash), the glow round the boat (nav lights and the
    // deck strip; the taxi's own lights), the underwater LEDs. Brighter in the dark, nothing by day
    private val headP = FloatArray(4); private val headD = FloatArray(4); private val blGlowP = FloatArray(4); private val blGlowC = FloatArray(3)
    private val subP = FloatArray(4); private val subC = FloatArray(4); private val head2P = FloatArray(4); private val head2D = FloatArray(4); private var beamCut = 0f
    private val gunfight by lazy { ArmedScene(ctx).also { police.armed = it } }; private val aimPull = FloatArray(2); private var cutShot = false; private var holesT = -1f
    private val raid by lazy { RaidScene(ctx).also { it.launchOf = ::launchOf; it.dressOf = ::dressOf } }; private val faults = Faults { w, e -> android.util.Log.e("Venice", "raid $w", e); com.blazebaal.venice.StartLog.fault(ctx, w, e); SelfTest.fault("raid $w: ${e.javaClass.simpleName} ${e.message}") }; /** the others' boats, with those of whoever is carried by somebody else */ private val everybody = ArrayList<Pair<Int, FloatArray>>(); private val crew by lazy { CrewScene(ctx) }; private val folk by lazy { NearFolk(ctx).also { police.folkNear = it } }; private var camYawNow = 0f; private val raidP = Array(8) { FloatArray(6 + NpcBoats.RIDER_F) }; private val raidS = Array(8) { FloatArray(2) }
    /** a fault in the robberies ends the robbery, not the game */
    private inline fun raidSafe(what: String, f: () -> Unit) { if (!faults.may(what)) return; try { f(); faults.well(what) } catch (e: Throwable) { faults.bad(what, e) } }
    private val heli by lazy { HeliScene(ctx) }; private val shaft = FloatArray(6); private val shaftA = FloatArray(3); private val shaftB = FloatArray(3)
    private fun boatLights() {
        head2P[3] = 0f; beamCut = 0f; headP[3] = 0f; blGlowP[3] = 0f; subP[3] = 0f
        val dark = DayCycle.night * 0.9f + 0.1f * DayCycle.dusk
        if (dark <= 0.02f || exploded) return
        val bm = BoatGarage.activeModel(); val mods = BoatGarage.modsOf(bm.id)
        val len = svc?.length ?: if (taxiMode) 10.2f else bm.lengthM
        val lights = Controls.lightsOn; val his = if (police.on && com.blazebaal.venice.jobs.CrewRun.riding) com.blazebaal.venice.jobs.OwnerKit.mine else null      // a friend's boat has his lights on it, not yours
        val beam = if (his != null) false else (!bigBoat && lights && WorkshopCatalog.loaded && mods.level("spot_bar") > 0) || dash.spotOn
        val ch = cos(boat.heading); val sh = sin(boat.heading)
        val k = dark * (if (Settings.simple) 0.8f else 1f)
        if (beam) {
            val fx = len * 0.42f; val hz = if (bigBoat) 1.6f else 0.95f + 0.04f * len
            headP[0] = boat.x + ch * fx; headP[1] = boat.y + sh * fx; headP[2] = boat.z + hz; headP[3] = (if (taxiMode) 6.4f else 5.6f + 0.10f * len) * k
            // aimed ahead and a little down (it lights the water from ~15 m out), lifted as the bow rises
            val down = -0.07f + boat.pitch * 0.8f
            val cp = cos(down)
            headD[0] = ch * cp; headD[1] = sh * cp; headD[2] = sin(down); headD[3] = 0.93f
        }
        var gr = 0f; var gg = 0f; var gb = 0f
        if (lights) {
            if (taxiMode) { gr += 0.55f; gg += 0.55f; gb += 0.5f }
            else if (if (his != null) his.nav || his.strip else WorkshopCatalog.loaded) {
                if (his?.nav ?: (mods.level("nav_lights") > 0)) { gr += 0.35f; gg += 0.35f; gb += 0.32f }
                if (his?.strip ?: (mods.level("ambient") > 0)) { gr += 0.9f; gg += 0.6f; gb += 0.28f }
            }
            (if (his != null) his.led else ownLook.ledSub)?.let { c -> subP[0] = boat.x; subP[1] = boat.y; subP[2] = boat.heading; subP[3] = 1.15f * k; subC[0] = c[0]; subC[1] = c[1]; subC[2] = c[2]; subC[3] = len / 2f }
        }
        // nobody's under your own hull: those of the nearest friend's boat, so near that they are seen
        if (subP[3] <= 0f) remotes.minByOrNull { hypot(it.second[0] - boat.x, it.second[1] - boat.y) }?.let { (id, q) -> if (hypot(q[0] - boat.x, q[1] - boat.y) < 45f) com.blazebaal.venice.jobs.OwnerKit.of(com.blazebaal.venice.jobs.NetTie.who(id))?.led?.let { c -> subP[0] = q[0]; subP[1] = q[1]; subP[2] = q[3]; subP[3] = 1.15f * k; subC[0] = c[0]; subC[1] = c[1]; subC[2] = c[2]; subC[3] = 3f } }
        // the police launch: its own searchlight on the roof, wherever it is turned (render/PoliceScene)
        if (police.on && police.lit) { police.lightAt(headP, headD); headP[3] = 150f * k; beamCut = 0.88f }
        if (police.on && !police.lit && DayCycle.night > 0.12f) gunfight.lamps.minByOrNull { hypot(it.first[0] - camX, it.first[1] - camY) }?.let { (o, b, a) -> val q = a.beam; o.copyInto(headP, 0, 0, 3); headP[3] = q[0] * k; b.copyInto(headD, 0, 0, 3); headD[3] = q[2]; beamCut = q[1] }
        val myLamp = com.blazebaal.venice.jobs.Armory.light; if (police.on && myLamp != null && DayCycle.night > 0.12f && Controls.cameraMode == 2) { val q = myLamp.beam; val b = com.blazebaal.venice.jobs.ArmedRun.barrel; headP[0] = camX + b[0] * 0.5f; headP[1] = camY + b[1] * 0.5f; headP[2] = camZ - 0.15f; headP[3] = q[0] * k; headD[0] = b[0]; headD[1] = b[1]; headD[2] = b[2]; headD[3] = q[2]; beamCut = q[1] }
        if (police.on) { heli.lightAt(head2P, head2D, k); if (head2P[3] > 0f) beamCut = 0.88f }
        if (gunfight.flash[3] > 0f) { val f = gunfight.flash; blGlowP[0] = f[0]; blGlowP[1] = f[1]; blGlowP[2] = f[2]; blGlowP[3] = 1f; val fk = f[3] * Settings.flashes; blGlowC[0] = 5.2f * fk; blGlowC[1] = 3.3f * fk; blGlowC[2] = 1.4f * fk; return }
        if (gr + gg + gb > 0f) {
            blGlowP[0] = boat.x; blGlowP[1] = boat.y; blGlowP[2] = boat.z + 0.9f; blGlowP[3] = k
            blGlowC[0] = gr; blGlowC[1] = gg; blGlowC[2] = gb
        }
    }
    /** the lamp over the fishmonger's bench, while you are near it: the glow the boat isn't using */
    private val stallAt = FloatArray(3)
    private fun stallLight() {
        // fishing in the dark: the work light over the side, on you, the net and the water by the boat
        if (fishing.on && !fishing.market.feet && DayCycle.night > 0.05f && fishing.workLight(stallAt)) {
            blGlowP[0] = stallAt[0]; blGlowP[1] = stallAt[1]; blGlowP[2] = stallAt[2]; blGlowP[3] = DayCycle.night * 1.9f; blGlowC[0] = 1f; blGlowC[1] = 0.90f; blGlowC[2] = 0.72f; return
        }
        if (!fishing.on || DayCycle.night < 0.05f || !fishing.market.lamp(stallAt) || hypot(stallAt[0] - camX, stallAt[1] - camY) > 70f) return
        blGlowP[0] = stallAt[0]; blGlowP[1] = stallAt[1]; blGlowP[2] = stallAt[2] - 0.1f; blGlowP[3] = DayCycle.night * 1.5f; blGlowC[0] = 1f; blGlowC[1] = 0.80f; blGlowC[2] = 0.52f
    }
    private fun setBoatLights(p: Program, k: Float) {
        com.blazebaal.venice.jobs.HeliOps.heli.let { h -> if (h == null || h.z > 75f) p.vec4("uWash", 0f, 0f, 1f, 0f) else p.vec4("uWash", h.x - h.vx * 0.9f, h.y - h.vy * 0.9f, 15f + h.z * 0.12f, (1.5f - h.z / 55f).coerceIn(0f, 1f) * (1f - h.speed / 34f).coerceIn(0.15f, 1f)) }
        p.vec4("uHeadP", headP[0], headP[1], headP[2], headP[3]); p.vec4("uHeadD", headD[0], headD[1], headD[2], headD[3])
        p.vec4("uHead2P", head2P[0], head2P[1], head2P[2], head2P[3]); p.vec4("uHead2D", head2D[0], head2D[1], head2D[2], head2D[3]); p.f("uBeamCut", beamCut)
        p.vec4("uBoatG", blGlowP[0], blGlowP[1], blGlowP[2], blGlowP[3]); p.vec3("uBoatGC", blGlowC[0], blGlowC[1], blGlowC[2])
        p.vec4("uSub", subP[0], subP[1], subP[2], subP[3]); p.vec4("uSubC", subC[0], subC[1], subC[2], subC[3])
    }

    private fun updateAtmosphere(frameDt: Float) {
        val dt = if (SelfTest.on && !SelfTest.wetTest.isNaN()) 9f else frameDt          // a picture of a given weather: there at once
        updateUrban(dt)
        boatLights(); stallLight()
        dayClock -= dt
        if (dayClock <= 0f || !lightInit) { dayClock = 1f; dayLight() }
        if (!lightInit) { lightInit = true; sunClear.copyInto(sunCol); fogClear.copyInto(fogCol); zenithClear.copyInto(zenith) }
        val live = (Settings.liveWeather && Weather.live) || Weather.override > 0
        val grey = if (live) Weather.gloom() else 0f
        // overcast dims the sun; rain soaks the city slowly and it dries slowly
        for (i in 0..2) sunCol[i] += (sunClear[i] * (1f - 0.65f * grey) - sunCol[i]) * (1f - exp(-dt * 0.5f))
        val rainI = if (live) Weather.rainIntensity() else 0f
        rainNow = rainI; wet = if (firstWet) com.blazebaal.venice.core.Shelter.soaked(rainI) else com.blazebaal.venice.core.Shelter.wetness(wet, rainI, dt); firstWet = false
        // storms: lightning every 8-25 s, a double flicker, thunder a moment later
        if (live && Weather.isStorm()) {
            nextBolt -= dt
            if (nextBolt <= 0f) { nextBolt = 8f + Math.random().toFloat() * 17f; boltT = 0f }
        }
        if (boltT >= 0f) {
            boltT += dt
            flash = if (boltT < 0.08f) 1f else if (boltT < 0.14f) 0.2f else if (boltT < 0.22f) 0.8f else max(0f, 0.8f - (boltT - 0.22f) * 3f)
            if (boltT > 1.2f && boltT - dt <= 1.2f) com.blazebaal.venice.audio.Audio.event(com.blazebaal.venice.audio.Audio.EV_THUNDER, 1f)
            if (boltT > 2f) boltT = -1f
        } else flash = 0f
        val k = 1f - exp(-dt * 0.5f)   // ease weather changes in over a few seconds
        for (i in 0..2) {
            fogCol[i] += (fogClear[i] + (fogGrey[i] - fogClear[i]) * grey - fogCol[i]) * k
            zenith[i] += (zenithClear[i] + (zenithGrey[i] - zenithClear[i]) * grey * 0.85f - zenith[i]) * k
        }
        val wf = if (Settings.liveWeather || Weather.override > 0) Weather.fogFactor() else 1f
        fogEnd = drawDist * 0.97f
        val startK = when (Settings.fogDensity) { 0 -> 0.72f; 2 -> 0.3f; else -> 0.5f } / sqrt(wf)
        fogStart = fogEnd * startK.coerceIn(0.08f, 0.9f)
        fogDens = wf / (drawDist * 1.25f) * when (Settings.fogDensity) { 0 -> 0.8f; 2 -> 1.3f; else -> 1f }
        // never hand the shaders a broken value (a NaN here turns everything it touches black)
        fun ok(a: FloatArray, d: FloatArray) { for (k in a.indices) if (!a[k].isFinite()) a[k] = d[k] }
        ok(sunCol, sunClear); ok(fogCol, fogClear); ok(zenith, zenithClear)
        if (!wet.isFinite()) wet = 0f
        if (SelfTest.on && !SelfTest.wetTest.isNaN()) wet = SelfTest.wetTest
        if (!fogEnd.isFinite() || fogEnd < 50f) fogEnd = 600f
        if (!fogStart.isFinite() || fogStart >= fogEnd) fogStart = fogEnd * 0.5f
        if (!fogDens.isFinite() || fogDens < 0f) fogDens = 1f / 800f
        if (!flash.isFinite()) flash = 0f
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        Bench.surfaceChanged()
        width = w; height = h
        targetsScale = -1f
    }

    private fun ensureTargets() {
        if (abs(targetsScale - scale) < 0.001f && targetsSimple == Settings.simple && reflScaleNow == Settings.reflectionScale()) return
        targetsScale = scale; targetsSimple = Settings.simple
        Bench.retargets++
        val w = max(64, (width * scale).toInt()); val h = max(64, (height * scale).toInt())
        Bench.drain()
        scene?.release(); refl?.release(); bloomA?.release(); bloomB?.release()
        scene = Target(w, h, !Settings.simple, true, packed = true)          // "Semplice": 8-bit colour, half the memory traffic of HDR
        val rs = Settings.reflectionScale(); reflScaleNow = rs
        if (!Settings.simple) { reflLow?.release(); reflLow = null }
        refl = if (Settings.simple) null else Target(max(32, (w * rs).toInt()), max(32, (h * rs).toInt()), true, true, packed = true)
        reflValid = false
        bloomA = Target(w / 4, h / 4, true, false, packed = true); bloomB = Target(w / 4, h / 4, true, false, packed = true)
        GameState.renderScale = scale * GameState.surfaceK
    }

    /** Lower the internal resolution when frames are late, raise it again when there is headroom. */
    /** how many real bodies the phone has room for just now, the traffic's: one more or less every two seconds, none while it is late or hot, so that people never cost a frame */
    private var bodies = 0; private var bodiesT = 0f
    private fun peopleRoom(dt: Float): Int {
        if (SelfTest.extra.isNotEmpty()) return 8; bodiesT += dt; if (bodiesT < 2f) return bodies; bodiesT = 0f; val minS = Settings.minShare(); val free = if (minS > 0.98f) 1f else ((scale - minS) / (1f - minS)).coerceIn(0f, 1f); val most = if (scaler.late || com.blazebaal.venice.Thermal.fps() < 40) 0 else if (free < 0.25f) 0 else if (free < 0.6f) 2 else if (Settings.simple) 2 else if (police.on) 7 else 4
        raid.room = if (scaler.late || free < 0.25f) 4 else if (Settings.simple) 5 else 9; bodies += (most - bodies).coerceIn(-2, 1); return bodies
    }
    private fun adaptResolution(dt: Float) {
        val target = 1f / com.blazebaal.venice.Thermal.fps()
        // the surface is already the preset's largest internal resolution (MainActivity): 1 = all of it
        val maxS = 1f
        // Only on 4GB-class phones in automatic Semplice, let the scaler try 360px on a
        // 600px surface before Thermal.load deliberately falls to 30 FPS. No change to Alta.
        val minS = if(lowRamDevice && Settings.simple && Settings.resolution==0) min(Settings.minShare(),0.60f) else Settings.minShare()
        scale = scaler.step(dt, target, scale, minS, maxS)
        // still late at the lowest resolution: a lower steady frame rate (Thermal.load), not an uneven one
        if (!Bench.active && Bench.testTarget == 0) com.blazebaal.venice.Thermal.load(dt, scaler.late, scale <= minS + 0.01f, scale >= maxS - 0.01f)
    }

    private var menuScene: MenuScene? = null; private var menuT = 0f; 
    private lateinit var dimP: Program; private lateinit var stageP: Program; private lateinit var copyP: Program; private lateinit var waterSimple: Program
    private lateinit var grassP: Program; private lateinit var grass: MarshGrass
    // ---- the life of the quays (render/Town): anything that goes wrong in it takes it away, never the game
    private var town: Town? = null; private val townBoth = arrayOfNulls<Array<Program>>(2); private val townWind = floatArrayOf(2.5f, 1.2f)
    val townNow get() = town
    private inline fun townSafe(what: String, f: (Town) -> Unit) { val t = town ?: return; try { f(t) } catch (e: Throwable) { android.util.Log.e("Venice", "town $what", e); SelfTest.fault("town $what: $e"); town = null } }
    private var stopLay: List<StopLayout.Stop> = emptyList(); private var townBoats = FloatArray(64)
    /** a phone that is late even at its lowest resolution shows fewer people, down to a third; they come back slowly when it has time again */
    private var townEase = 1f
    private fun updateTown(dt: Float) = townSafe("update") { t -> val low = scale <= Settings.minShare() + 0.02f; if (SelfTest.townNow.isNaN() && !Bench.active) townEase = (townEase + (if (scaler.late && low) -0.07f else if (!scaler.late) 0.02f else 0f) * dt).coerceIn(0.33f, 1f)
        t.level(Settings.simple, com.blazebaal.venice.MemTrack.tight > 0, (if (Settings.quality <= Settings.PERFORMANCE && !Settings.simple) 0.8f else 1f) * townEase)
        t.life?.let { l -> if (l.stops == null && stopLay.isNotEmpty()) l.stops = com.blazebaal.venice.core.TownStops(l, stopLay, world)
            var n = 0; for (b in live.visibleBoats) if (b.docked && n < 60 && hypot(b.px - camX, b.py - camY) < 160f) { val o = n * 8; if (townBoats.size < o + 8) townBoats = townBoats.copyOf(o + 64); townBoats[o] = b.berthIdx.toFloat(); townBoats[o + 1] = b.kind.ordinal.toFloat(); townBoats[o + 2] = b.px; townBoats[o + 3] = b.py; townBoats[o + 4] = b.h; townBoats[o + 5] = 1f; townBoats[o + 6] = b.stateT; n++; if (SelfTest.zoom == 62f && SelfTest.townDock == null && b.stateT < 1.5f && t.life?.stops?.has(b.berthIdx) == true) stopLay.getOrNull(b.berthIdx)?.let { s -> val c = cos(s.rot); val e = sin(s.rot); val g = com.blazebaal.venice.core.TownStops.gate(s.len); fun p(x: Float, y: Float, z: Float) = floatArrayOf(s.x + c * x - e * y, s.y + e * x + c * y, z)
                SelfTest.townDock = p(g + 0.3f, 7.4f, 3.0f) + p(g - 1.4f, -2.6f, 1.1f) } }; l.boats = townBoats; l.boatsN = n }
        t.life?.let { l -> l.hour = DayCycle.hour; l.raining = Weather.isRain(); l.foggy = Weather.isFog(); l.warmth = if (Settings.liveWeather || Weather.override > 0) Weather.temperature else 10f }
        val w = if ((Settings.liveWeather && Weather.live) || Weather.override > 0) Weather.windVecInto(windScratch) else windScratch.also { it[0] = 2.5f; it[1] = 1.2f }; townWind[0] = w[0]; townWind[1] = w[1]
        t.update(if (SelfTest.townNow.isNaN()) com.blazebaal.venice.core.net.Wire.now() / 1000.0 else SelfTest.townNow, dt, camX, camY, seenFn, DayCycle.night, boat.x, boat.y, abs(boat.surge)); lendTown(t, dt); t.life?.let { l -> com.blazebaal.venice.audio.TownSound.tell(l.heard, t.birds?.rush ?: 0, t.birds?.rushX ?: 0f, t.birds?.rushY ?: 0f) }; t.drawn = 0; t.calls = 0 }
    /** the people aboard the traffic near by who have no full body (render/NearFolk) are the town's, in winter clothes, not the plain figures */
    private val lendM = FloatArray(16)
    private fun lendTown(t: Town, dt: Float) { val mb = moored ?: return; mb.lent.clear(); val l = t.life ?: return; if (!t.ready) return; val now = if (SelfTest.townNow.isNaN()) com.blazebaal.venice.core.net.Wire.now() / 1000.0 else SelfTest.townNow
        for (i in npcIds.indices) { val id = npcIds[i]; val q = npcPoses.getOrNull(i) ?: continue; if (id < 0 || id >= 990000 || q.size < 6 + com.blazebaal.venice.core.NpcBoats.RIDER_F || q[5] < 1f) continue; val d = hypot(q[0] - camX, q[1] - camY); if (d > 110f) continue; val v = mb.catalog.variants.getOrNull(q[3].toInt()) ?: continue
            if (v.hp <= 0f) continue      // (who rows keeps the oar in hand: MooredBoats)
            mb.frameOf(q, v, boat.time, boat.waveAmp, lendM, id); val n = min(q[5].toInt(), (q.size - 6) / com.blazebaal.venice.core.NpcBoats.RIDER_F); mb.lent.add(id)
            for (k in (mb.bodied[id] ?: 0) until n) { val o = 6 + k * com.blazebaal.venice.core.NpcBoats.RIDER_F; val m = lendM; val x = q[o + 1]; val y = q[o + 2]; val stands = q[o] > 0.5f; val z = q[o + 3] - (if (stands) 0f else 0.46f)
                val wx = m[0] * x + m[4] * y + m[8] * z + m[12]; val wy = m[1] * x + m[5] * y + m[9] * z + m[13]; if (world.solid(wx, wy) > 0.5f) continue       // (a boat half under a quay: nobody sits in the paving)
                l.aboard(id, k, wx, wy, m[2] * x + m[6] * y + m[10] * z + m[14], atan2(m[1], m[0]) + q[o + 4], stands, d, mb.personPaint?.invoke(id, k, v), now, dt) } } }
    private fun townPrograms(): Array<Program> { val low = scene?.isHdr == false; townBoth[if (low) 1 else 0]?.let { return it }; val fs = TownShaders.fs(low); return arrayOf(Program(TownShaders.vs(), fs, "town people"), Program(TownShaders.vs("FAR"), fs, "town far"), Program(TownShaders.vs("PROP"), fs, "town things carried"), Program(TownShaders.THING_VS, TownShaders.thingFs(low), "town shops"), Program(TownShaders.BIRD_VS, TownShaders.birdFs(low), "town pigeons"), Program(TownShaders.DARK_VS, TownShaders.DARK_FS, "town shadows")).also { townBoth[if (low) 1 else 0] = it } }
    private val townSays = { town?.let { t -> val l = t.life; "${l?.shown?.size} people, ${t.birds?.count} pigeons, ${t.drawn} triangles in ${t.calls} draws, ${t.bytes / 1024} KB of meshes" } ?: "no town" }
    private fun drawTown(vp: FloatArray, mir: FloatArray, clipZ: Float, reflection: Boolean) = townSafe("draw") { t -> if (!t.ready || !Bench.on("town")) return@townSafe; val p = townPrograms(); glDisable(GL_CULL_FACE); glDisable(GL_BLEND); val set = { q: Program -> common(q, vp, mir, clipZ, !reflection) }
        if (!reflection && camShot < 0) t.shadows(p[5], set, camX, camY, seenFn) { x, y, top -> frustum.sphere(x, y, top * 0.5f, 46f + top * 0.4f) }
        t.things(p[3], set, camX, camY, townWind[0], townWind[1], boat.time, DayCycle.night, if (reflection) 120f else t.wide, reflection, { x, y, top -> frustum.sphere(x, y, top * 0.5f, 46f + top * 0.4f) }, { x, y, z, r -> frustum.sphere(x, y, z, r) })
        val life = t.life
        val count = life?.shown?.size ?: 0
        try {
            if (!reflection && life!=null) railway?.passengers(life,camX,camY)
            if (!reflection || !Settings.simple) t.people(p, set, seenFn, if (reflection) 70f else 999f)
        } finally {
            if (life!=null) while (life.shown.size>count) life.shown.removeAt(life.shown.lastIndex)
        }
        if (!reflection) t.pigeons(p[4], set)
        glActiveTexture(GL_TEXTURE0)
    }
    private var gullP: Program? = null; private var gulls: Gulls? = null
    private var towT = 0f; private var weedWarned = false

    // ---- frozen background while a page is open: the last frame, blurred, and no more rendering
    private var frozen = false; private var frzTex = 0; private var frzW = 0; private var frzH = 0
    private fun playingOnline() = Settings.online && net?.online == true
    private fun overlayOpen() = Controls.screen == Screen.PAUSE || Controls.screen == Screen.SETTINGS || Controls.screen == Screen.CREDITS || Controls.screen == Screen.MAP || Controls.screen == Screen.ONLINE || Controls.screen == Screen.RACE || Controls.screen == Screen.HUD

    /** copies the frame just drawn, blurs it (quarter resolution, 3 widening passes) and shows it darkened */
    private fun freezeFrame() {
        if (frzTex == 0 || frzW != width || frzH != height) {
            if (frzTex != 0) glDeleteTextures(1, intArrayOf(frzTex), 0)
            val t = IntArray(1); glGenTextures(1, t, 0); frzTex = t[0]; frzW = width; frzH = height
            glBindTexture(GL_TEXTURE_2D, frzTex)
            glTexStorage2D(GL_TEXTURE_2D, 1, if (HdrScreen.live) GL_RGBA16F else GL_RGBA8, width, height)      // (a float window can only be copied to a float picture)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glBindTexture(GL_TEXTURE_2D, frzTex); glCopyTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height)
        ensureTargets()
        val ba = bloomA!!; val bb = bloomB!!
        glDisable(GL_DEPTH_TEST); glDisable(GL_BLEND)
        ba.bind(); copyP.use(); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, frzTex); copyP.i("uTex", 0); copyP.vec3("uTint", 1f, 1f, 1f); skyTri?.draw()
        blurP.use(); blurP.i("uTex", 0)
        for (r in floatArrayOf(1.2f, 2.4f, 4f, 6.5f, 9f)) {
            bb.bind(); glBindTexture(GL_TEXTURE_2D, ba.tex); glUniform2f(blurP.loc("uDir"), r / ba.w, 0f); skyTri?.draw()
            ba.bind(); glBindTexture(GL_TEXTURE_2D, bb.tex); glUniform2f(blurP.loc("uDir"), 0f, r / ba.h); skyTri?.draw()
        }
        frozen = true; GameState.frozen = true
        drawFrozen()
    }
    private fun drawFrozen() {
        glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, width, height); glDisable(GL_DEPTH_TEST)
        copyP.use(); glActiveTexture(GL_TEXTURE0); val sharp = Controls.screen == Screen.HUD && frzTex != 0      // the HUD is arranged over the game as it looks, not over a blur
        glBindTexture(GL_TEXTURE_2D, if (sharp) frzTex else bloomA!!.tex); copyP.i("uTex", 0); if (sharp) copyP.vec3("uTint", 0.9f, 0.9f, 0.9f) else copyP.vec3("uTint", 0.72f, 0.72f, 0.75f); skyTri?.draw()
        glEnable(GL_DEPTH_TEST)
    }
    private var mirrorPitch = 0f; private var mirrorFov = 0f
    private val mirrorScratch = FloatArray(16)
    private val cachedMirrorVP = Mat4.identity()
    private var mirrorTime = 0L
    private var reflCamX = 0f; private var reflCamY = 0f; private var reflCamZ = 0f; private var reflYaw = 0f; private var reflAge = 0; private var reflValid = false

    private fun drawMenu(dt: Float) {
        adaptResolution(dt.coerceAtMost(0.1f))
        ensureTargets()
        resetState()
        // the cockpit photographs skip the menu's city (an 8 MB upload the emulator's checked JNI chokes on)
        if (SelfTest.shots.isNotEmpty() && !SelfTest.shots.startsWith("jobs")) { glClearColor(0.05f, 0.05f, 0.07f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT); GameState.menuFrames++; return }
        if (Controls.menuTaxi && Controls.menuBoatRect.let { it[2] > it[0] && it[3] > it[1] }) { drawTaxiStage(dt); return }
        val ms = menuScene ?: MenuScene(ctx).also { menuScene = it }
        menuT += dt
        GameState.menuFrames++
        updateAtmosphere(dt)
        val sc = scene!!
        val e = ms.camera(menuT)
        val view = Mat4.lookAt(e[0], e[1], e[2], e[3], e[4], e[5], 0f, 0f, 1f)
        val proj = Mat4.perspective(Math.toRadians(50.0).toFloat(), sc.w.toFloat() / sc.h, 20f, 9000f)
        val vp = Mat4.mul(proj, view)
        val savedDist = drawDist; drawDist = 4000f
        val cx = camX; val cy = camY; val cz = camZ
        camX = e[0]; camY = e[1]; camZ = e[2]
        sc.bind()
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        drawSky(vp, false)
        ms.draw(vp, e, menuT, sunDir, sunCol, skyAmb, fogCol)
        streamLandmarks(e[3], e[4], MENU_FAR_AT, 2600f); streamKit(e[3], e[4], MENU_FAR_AT)
        // the hand-built landmarks, bridges and pontoons on top (the light model has no Basilica, Campanile...)
        val saveStart = fogStart; val saveEnd = fogEnd; val saveDens = fogDens
        fogStart = 1700f; fogEnd = 5200f; fogDens = 1f / 6000f
        generic.use(); common(generic, vp, ident, -1000f, false); generic.f("uFadeDist", 0f)
        generic.i("uAtlas", 6); generic.i("uSign", 8)
        glActiveTexture(GL_TEXTURE8); glBindTexture(GL_TEXTURE_2D, signTex)
        for (l in landmarks) if (hypot(l.x - e[3], l.y - e[4]) < 2600f) {
            glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, l.atlas)
            glUniform4f(generic.loc("uSignRect"), l.signRect[0], l.signRect[1], l.signRect[2], l.signRect[3])
            generic.mat4("uModel", l.model); val st = l.steps
            if (st == null) l.pick(true)?.draw() else l.levelOr(max(1, st.pick(max(0f, hypot(l.x - e[3], l.y - e[4]) - l.r), 1f, 0f, lodPick).level))?.draw()
        }
        // the player's boat, floating in its own little viewport and turning slowly (drag to turn it)
        val r = Controls.menuBoatRect
        if (r[2] > r[0] && r[3] > r[1] && width > 0) {
            val kx = sc.w.toFloat() / (if (GameState.viewW > 0) GameState.viewW else width); val ky = sc.h.toFloat() / (if (GameState.viewH > 0) GameState.viewH else height)   // the rect is in view pixels; the GL surface may be smaller
            val vx = (r[0] * kx).toInt(); val vw = ((r[2] - r[0]) * kx).toInt(); val vh = ((r[3] - r[1]) * ky).toInt(); val vy = sc.h - (r[3] * ky).toInt()
            glEnable(GL_SCISSOR_TEST); glScissor(vx, vy, vw, vh); glViewport(vx, vy, vw, vh)
            // no water, no box: the city behind is dimmed to the card's glass tone and the model floats over it
            glClear(GL_DEPTH_BUFFER_BIT)
            glDisable(GL_DEPTH_TEST); glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
            dimP.use(); glUniform4f(dimP.loc("uCol"), 0.004f, 0.007f, 0.012f, 0.84f); skyTri?.draw()
            glDisable(GL_BLEND); glEnable(GL_DEPTH_TEST)
            menuSpin(dt)
            val yaw = Controls.menuBoatYaw
            val bob = sin(menuT * 1.3f) * 0.04f
            // as close as the window allows: ~7.8 m across, ~3.2 m tall in view (the model fills the card)
            val aspect = vw.toFloat() / max(1, vh); val t15 = tan(Math.toRadians(15.0)).toFloat()
            val fit = Boat.SCALE * Boat.KX / 1.44f * 1.05f      // the boat's size, and 5% more room so the bow and stern stay inside the card
            val camD = max(6.0f * fit, 3.9f * fit / (t15 * aspect)); val camA = 0.42f
            val bvp = Mat4.mul(Mat4.perspective(Math.toRadians(30.0).toFloat(), vw.toFloat() / max(1, vh), 0.5f, 100f),
                Mat4.lookAt(-cos(camA) * camD, 0f, sin(camA) * camD + 0.6f * fit, 0f, 0f, 0.55f * fit, 0f, 0f, 1f))
            fogStart = 1e5f; fogEnd = 0f; fogDens = 0f
            generic.use()                      // the dim pass above switched programs
            common(generic, bvp, ident, -1000f, false)
            generic.vec3("uCam", -cos(camA) * camD, 0f, sin(camA) * camD + 0.6f * fit)
            var m = Mat4.mul(Mat4.translation(0f, 0f, bob), Mat4.rotZ(yaw))
            m = Mat4.mul(m, Mat4.rotY(-0.03f + sin(menuT * 0.9f) * 0.012f))
            val s = Mat4.identity(); s[0] = Boat.SCALE; s[5] = Boat.SCALE; s[10] = Boat.SCALE
            m = Mat4.mul(Mat4.mul(m, s), Mat4.translation(-Boat.MESH_CX, 0f, 0f))
            generic.mat4("uModel", m); if (ownHull?.mesh != null) drawOwn(generic, m) else drawBoatBody()
            glDisable(GL_SCISSOR_TEST); glViewport(0, 0, sc.w, sc.h)
        }
        fogStart = saveStart; fogEnd = saveEnd; fogDens = saveDens
        camX = cx; camY = cy; camZ = cz; drawDist = savedDist
        menuPost(sc, (if (sc.isHdr) 0.85f else 1.45f) * nightExposure)
    }


    /** the model in the window: the finger sets the speed; released, it coasts and slows to a stop, then a slow idle
     *  turn resumes */
    private fun menuSpin(dt: Float) {
        val sinceTouch = (System.nanoTime() - Controls.menuBoatTouchT) / 1e9f
        if (Controls.menuBoatDragging) { if (sinceTouch > 0.08f) Controls.menuBoatSpin *= exp(-dt * 10f) }
        else {
            Controls.menuBoatSpin *= exp(-dt * 1.1f)
            if (sinceTouch > 3f) Controls.menuBoatSpin += (0.22f - Controls.menuBoatSpin) * (1f - exp(-dt * 0.5f))
        }
        Controls.menuBoatYaw += Controls.menuBoatSpin * dt
    }

    /** Lavori page: only the taxi's window shows of the 3D, so only that is drawn - the taxi floating on a stage of its
     *  job's colour, no city behind it. The stage fills the whole picture: while the list scrolls the hole in the page
     *  can be a frame ahead of this. The light is always the afternoon's, whatever the hour out on the water. */
    private fun drawTaxiStage(dt: Float) {
        menuT += dt; GameState.menuFrames++
        val sc = scene!!; val r = Controls.menuBoatRect
        val kx = sc.w.toFloat() / (if (GameState.viewW > 0) GameState.viewW else width); val ky = sc.h.toFloat() / (if (GameState.viewH > 0) GameState.viewH else height)
        val vx = (r[0] * kx).toInt(); val vw = max(1, ((r[2] - r[0]) * kx).toInt()); val vh = max(1, ((r[3] - r[1]) * ky).toInt()); val vy = sc.h - (r[3] * ky).toInt()
        val exposure = if (sc.isHdr) 0.85f else 0.80f / lowK()
        sc.bind(); glViewport(0, 0, sc.w, sc.h); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        glDisable(GL_DEPTH_TEST); glDisable(GL_BLEND)
        stageP.use()
        stageP.vec3("uTop", 0.66f, 0.43f, 0.10f); stageP.vec3("uBottom", 0.30f, 0.16f, 0.03f); stageP.vec3("uGlow", 0.93f, 0.70f, 0.24f)
        glUniform4f(stageP.loc("uWin"), vx.toFloat() / sc.w, vy.toFloat() / sc.h, vw.toFloat() / sc.w, vh.toFloat() / sc.h)
        stageP.f("uExp", exposure); stageP.f("uT", menuT % 1000f); skyTri?.draw()
        glEnable(GL_DEPTH_TEST)
        glEnable(GL_SCISSOR_TEST); glScissor(vx, vy, vw, vh); glViewport(vx, vy, vw, vh)
        menuSpin(dt)
        val sd = sunDir.copyOf(); val su = sunCol.copyOf(); val sk = skyAmb.copyOf(); val ga = groundAmb.copyOf()
        val f0 = fogStart; val f1 = fogEnd; val f2 = fogDens; val cx = camX; val cy = camY; val cz = camZ; val wl = winLit; val ll = lampLit
        afternoonSun.copyInto(sunDir); sunClear.copyInto(sunCol)
        skyAmb[0] = 0.42f; skyAmb[1] = 0.42f; skyAmb[2] = 0.44f; groundAmb[0] = 0.30f; groundAmb[1] = 0.22f; groundAmb[2] = 0.10f
        fogStart = 1e5f; fogEnd = 0f; fogDens = 0f; winLit = 0f; lampLit = 0f; camX = 0f; camY = 0f; camZ = 0f
        try { drawTaxiPreview(vw, vh, Controls.menuBoatYaw, dt) }
        finally {
            sd.copyInto(sunDir); su.copyInto(sunCol); sk.copyInto(skyAmb); ga.copyInto(groundAmb)
            fogStart = f0; fogEnd = f1; fogDens = f2; camX = cx; camY = cy; camZ = cz; winLit = wl; lampLit = ll
            glDisable(GL_SCISSOR_TEST); glViewport(0, 0, sc.w, sc.h)
        }
        menuPost(sc, exposure)
    }

    /** the menu's last pass: tone map and sharpen straight to the screen, no bloom */
    private fun menuPost(sc: Target, exposure: Float) {
        glDisable(GL_DEPTH_TEST); glDisable(GL_BLEND)
        glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, width, height)
        compP.use()
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, sc.tex); compP.i("uScene", 0)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, bloomA!!.tex); compP.i("uBloom", 1)
        glUniform2f(compP.loc("uTexel"), 1f / sc.w, 1f / sc.h); compP.f("uExposure", exposure)
        compP.f("uSharpen", Settings.sharpen); compP.f("uBloomK", 0f); compP.f("uWasted", 0f); compP.f("uBlack", 0f)
        skyTri?.draw()
        glEnable(GL_DEPTH_TEST)
    }

    /** Lavori page: your taxi as it is now (paint, fit-out, the wheel) turning on its stand, you at the helm */
    private fun drawTaxiPreview(vw: Int, vh: Int, yaw: Float, dt: Float) {
        val mb = moored ?: return
        val aspect = vw.toFloat() / max(1, vh); val t15 = tan(Math.toRadians(15.0)).toFloat()
        val camD = max(11.5f, 6.3f / (t15 * aspect)); val camA = 0.30f
        val camZ0 = sin(camA) * camD + 0.9f
        val bvp = Mat4.mul(Mat4.perspective(Math.toRadians(30.0).toFloat(), aspect, 0.5f, 120f),
            Mat4.lookAt(-cos(camA) * camD, 0f, camZ0, 0f, 0f, 0.95f, 0f, 0f, 1f))
        generic.use(); common(generic, bvp, ident, -1000f, false)
        generic.vec3("uCam", -cos(camA) * camD, 0f, camZ0)
        // the paint and kit of the taxi, with no waves under it and no heading of the world
        taxiLook(mb); mb.drawPlayer(generic, 0f, 0f, yaw, 0f, menuT, 0.02f)
        val pm = mb.playerModel
        drawGlassWith(bvp, pm, -cos(camA) * camD, 0f, camZ0)
        generic.use(); common(generic, bvp, ident, -1000f, false); generic.vec3("uCam", -cos(camA) * camD, 0f, camZ0)
        generic.mat4("uModel", pm); glUniform4f(generic.loc("uTilt"), 0f, 0f, 0f, 0f); generic.f("uPaintOn", 0f)
        TaxiRig.stage(TaxiRig.stageOf()).draw()
        // you, at the helm
        val drv = if (driverBroken || Settings.character.isEmpty()) null else try { driver ?: Driver(ctx).also { driver = it } } catch (e: Throwable) { driverBroken = true; null }
        if (drv != null) {
            drv.want(Settings.character)
            try {
                drv.taxi = true
                drv.update(pm, 0f, 0f, 0.1f, dt, 0f)
                if (drv.ready) {
                    drv.draw(bvp, false, sunDir, floatArrayOf(sunCol[0], sunCol[1], sunCol[2]), floatArrayOf(skyAmb[0], skyAmb[1], skyAmb[2]), floatArrayOf(-cos(camA) * camD, 0f, camZ0), 1f)
                    resetState(); generic.use(); common(generic, bvp, ident, -1000f, false)
                }
            } catch (e: Throwable) { android.util.Log.e("Venice", "taxi preview driver", e); driverBroken = true }
        }
    }
    // ---------------------------------------------------------------- the armoury (ui/ArmoryPage): the weapon in front of a dark wall, turned by the finger
    private var armScene: Target? = null; private var armT = 0f; private val armM = FloatArray(16); private val armOut = FloatArray(3); private var armAt = Arm.PISTOL; private var armDraw = 0f; private var armCam = 0f
    private fun drawArmory(dt: Float) {
        if (!com.blazebaal.venice.ui.ArmoryView.aboard) { adaptResolution(dt.coerceAtMost(0.1f)); ensureTargets() }; resetState()
        // a picture of its own, finer than the screen: a weapon is all small edges, and there is nothing else to draw
        val aw = min(2560, width * 2) and -2; val ah = max(2, aw * height / max(1, width)) and -2; val sc = armScene?.takeIf { it.w == aw && it.h == ah } ?: run { armScene?.release(); Target(aw, ah, !Settings.simple, true).also { armScene = it } }; armT += dt; val V = com.blazebaal.venice.ui.ArmoryView; val exposure = if (sc.isHdr) 0.9f else 0.85f / lowK()
        sc.bind(); glViewport(0, 0, sc.w, sc.h); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT); glDisable(GL_DEPTH_TEST); glDisable(GL_BLEND); stageP.use(); stageP.vec3("uTop", 0.022f, 0.036f, 0.070f); stageP.vec3("uBottom", 0.006f, 0.009f, 0.016f); stageP.vec3("uGlow", 0.085f, 0.125f, 0.205f); glUniform4f(stageP.loc("uWin"), 0f, 0f, 1f, 1f); stageP.f("uExp", exposure); stageP.f("uT", 0f); skyTri?.draw(); glEnable(GL_DEPTH_TEST)
        // a slow turn of its own once it has been let go
        if (!V.held) { V.yaw += V.spin * dt; V.spin *= exp(-dt * 2.2f) }; if (armAt != V.arm) { armAt = V.arm; armDraw = 0f }; armDraw = min(1f, armDraw + dt * 3f); val fit = V.worn()
        // the whole of it in the picture, whatever its length: from the end of the stock to the muzzle
        val mz = Weapons.muzzle(V.arm, fit); val back = if (V.arm.long) (if (V.arm == Arm.RIFLE) -0.30f else -0.33f) else -0.058f; val optic = fit.any { it.slot == Weapons.Slot.OPTIC }; val low = if (fit.any { it.slot == Weapons.Slot.MAG }) -0.115f else -0.080f; val top = if (V.arm.long) (if (optic) 0.188f else 0.138f) else (if (optic) 0.105f else 0.074f)
        val midX = (mz[0] + back) / 2f; val midZ = (top + low) / 2f; val aspect = sc.w.toFloat() / sc.h; val t = tan(Math.toRadians(13.0)).toFloat()
        // all of it inside the part of the page that is free, in its middle, with air round it; two fingers bring it nearer
        val ro = V.room; val wide = (mz[0] - back) * 1.12f / ((ro[2] - ro[0]).coerceAtLeast(0.2f) * 2f * t * aspect); val tall = (top - low + (mz[0] - back) * 0.10f) * 1.02f / ((ro[3] - ro[1]).coerceAtLeast(0.2f) * 2f * t); val want = max(wide, tall).coerceAtLeast(0.4f); if (armDraw < 0.02f || armCam <= 0f) armCam = want; armCam += (want - armCam) * (1f - exp(-dt * 6f)); val d = armCam / V.zoom
        val cx = -((ro[0] + ro[2]) - 1f) * t * aspect * d; val cz = -(1f - (ro[1] + ro[3])) * t * d; val vp = Mat4.mul(Mat4.perspective(Math.toRadians(26.0).toFloat(), aspect, 0.03f, 20f), Mat4.lookAt(cx, -d, cz + d * 0.10f, cx, 0f, cz, 0f, 0f, 1f))
        val cy = cos(V.yaw); val sy = sin(V.yaw); val cp = cos(V.pitch); val sp = sin(V.pitch); val e = 1f - (1f - armDraw) * (1f - armDraw); val M = armM
        // its own axes: the barrel to the right, turned about the upright, then leaned towards you
        M[0] = cy; M[1] = sy * cp; M[2] = sy * sp; M[3] = 0f; M[4] = -sy; M[5] = cy * cp; M[6] = cy * sp; M[7] = 0f; M[8] = 0f; M[9] = -sp; M[10] = cp; M[11] = 0f; for (i in 0..2) M[12 + i] = -(M[i] * midX + M[8 + i] * midZ); M[14] -= (1f - e) * 0.08f; M[15] = 1f
        val sd = sunDir.copyOf(); val su = sunCol.copyOf(); val sk = skyAmb.copyOf(); val ga = groundAmb.copyOf(); val f0 = fogStart; val f1 = fogEnd; val f2 = fogDens; val x0 = camX; val y0 = camY; val z0 = camZ; val wl = winLit; val ll = lampLit
        sunDir[0] = -0.36f; sunDir[1] = -0.62f; sunDir[2] = 0.70f; sunCol[0] = 6.0f; sunCol[1] = 5.8f; sunCol[2] = 5.4f; skyAmb[0] = 1.25f; skyAmb[1] = 1.38f; skyAmb[2] = 1.65f; groundAmb[0] = 0.30f; groundAmb[1] = 0.28f; groundAmb[2] = 0.27f; fogStart = 1e5f; fogEnd = 0f; fogDens = 0f; winLit = 0f; lampLit = 0f; camX = cx; camY = -d; camZ = cz + d * 0.10f
        try { gunfight.poll(); generic.use(); common(generic, vp, ident, -1000f, false); generic.vec3("uCam", cx, -d, cz + d * 0.10f); glUniform4f(generic.loc("uTilt"), 0f, 0f, 0f, 0f); generic.f("uPaintOn", 0f); glUniform1f(generic.loc("uDither"), 0f); glDisable(GL_CULL_FACE); val k = lowK(); gunfight.paint.light(vp, floatArrayOf(-0.36f, -0.62f, 0.70f), floatArrayOf(3.2f * k, 3.1f * k, 2.9f * k), floatArrayOf(0.62f * k, 0.70f * k, 0.84f * k), floatArrayOf(0.16f * k, 0.15f * k, 0.145f * k), cx, -d, cz + d * 0.10f, 1f); gunfight.weapon(generic, V.arm, fit, M, M, skin = V.finish()) }
        finally { sd.copyInto(sunDir); su.copyInto(sunCol); sk.copyInto(skyAmb); ga.copyInto(groundAmb); fogStart = f0; fogEnd = f1; fogDens = f2; camX = x0; camY = y0; camZ = z0; winLit = wl; lampLit = ll }
        // where each thing goes on it, for the page
        for (q in Weapons.Slot.values()) { val o = V.at[q.ordinal]; if (Weapons.atts.none { it.slot == q && V.arm in it.on }) { o[0] = Float.NaN; continue }; val a = Weapons.point(V.arm, q.id).let { if (q == Weapons.Slot.MAG && it[0] == 0f) floatArrayOf(if (V.arm.long) 0.105f else -0.012f, 0f, if (V.arm.long) 0.0f else -0.06f) else it }; for (i in 0..2) armOut[i] = M[i] * a[0] + M[4 + i] * a[1] + M[8 + i] * a[2] + M[12 + i]
            val w = vp[3] * armOut[0] + vp[7] * armOut[1] + vp[11] * armOut[2] + vp[15]; o[1] = 0.5f - (vp[1] * armOut[0] + vp[5] * armOut[1] + vp[9] * armOut[2] + vp[13]) / w * 0.5f; o[0] = (vp[0] * armOut[0] + vp[4] * armOut[1] + vp[8] * armOut[2] + vp[12]) / w * 0.5f + 0.5f }
        menuPost(sc, exposure)
    }
    /** the armoury's wall in a station's rooms, with what hangs in your locker on it ([m] the picture, [e] the eye) */
    private fun armoryWall(m: FloatArray, e: FloatArray) {
        val w = com.blazebaal.venice.jobs.Armory.wallOf(StationVisit.crew?.plan?.id ?: return) ?: return; if (hypot(w[0] - e[0], w[1] - e[1]) > 9f) return; val A = com.blazebaal.venice.jobs.Armory; gunfight.poll()
        val sd = sunDir.copyOf(); val su = sunCol.copyOf(); val sk = skyAmb.copyOf(); val ga = groundAmb.copyOf(); val f0 = fogStart; val f1 = fogEnd; val f2 = fogDens; val x0 = camX; val y0 = camY; val z0 = camZ; val wl = winLit; val ll = lampLit
        sunDir[0] = 0.45f * cos(w[2]); sunDir[1] = 0.45f * sin(w[2]); sunDir[2] = 0.89f; sunCol[0] = 1.1f; sunCol[1] = 1.05f; sunCol[2] = 0.96f; skyAmb[0] = 0.30f; skyAmb[1] = 0.31f; skyAmb[2] = 0.33f; groundAmb[0] = 0.14f; groundAmb[1] = 0.13f; groundAmb[2] = 0.12f; fogStart = 1e5f; fogEnd = 0f; fogDens = 0f; winLit = 0f; lampLit = 0f; camX = e[0]; camY = e[1]; camZ = e[2]
        try { val c = cos(w[2]); val s = sin(w[2]); val f = floatArrayOf(c, s, 0f, 0f, -s, c, 0f, 0f, 0f, 0f, 1f, 0f, w[0], w[1], 0.62f, 1f); generic.use(); common(generic, m, ident, -1000f, false); generic.vec3("uCam", e[0], e[1], e[2]); glUniform4f(generic.loc("uTilt"), 0f, 0f, 0f, 0f); generic.f("uPaintOn", 0f); glUniform1f(generic.loc("uDither"), 0f)
            gunfight.paint.light(m, sunDir, sunCol, skyAmb, groundAmb, e[0], e[1], e[2]); gunfight.wall(generic, f, Arm.values().filter { A.has(it.id) && (!it.long || A.long != it) }.map { it to A.skin(it) }) }
        finally { sd.copyInto(sunDir); su.copyInto(sunCol); sk.copyInto(skyAmb); ga.copyInto(groundAmb); fogStart = f0; fogEnd = f1; fogDens = f2; camX = x0; camY = y0; camZ = z0; winLit = wl; lampLit = ll }
    }
    private var studio: CharacterStudio? = null
    private fun drawStudio(dt: Float) {
        adaptResolution(dt.coerceAtMost(0.1f))
        ensureTargets()
        resetState()
        val sc = scene!!
        if (studioBroken) { Controls.charLoading = false; sc.bind(); glClearColor(0.03f, 0.035f, 0.045f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT); composeStudio(sc); return }
        val st = try { studio ?: CharacterStudio(ctx).also { it.skyTri = skyTri!!; studio = it } }
            catch (e: Throwable) { android.util.Log.e("Venice", "character studio", e); GameState.studioError = "${e.javaClass.simpleName}: ${e.message}"; studioBroken = true; return }
        val look = Controls.charLook
        st.want(look, Settings.texQuality == 0)
        Controls.charLoading = st.busy
        // the finger turns the person; let go, the turn coasts to a stop
        if (!Controls.charDragging) Controls.charSpin *= exp(-dt * 3.5f)
        else if ((System.nanoTime() - Controls.charTouchT) / 1e9f > 0.08f) Controls.charSpin *= exp(-dt * 10f)
        Controls.charYaw += Controls.charSpin * dt
        sc.bind()
        glClearColor(0f, 0f, 0f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        try { st.draw(dt, look, sc.w, sc.h, Controls.charCentre, Controls.charFocus, Controls.charYaw, if (sc.isHdr) 1f else 0.5f) }
        catch (e: Throwable) { android.util.Log.e("Venice", "character studio", e); GameState.studioError = "${e.javaClass.simpleName}: ${e.message}"; studioBroken = true; resetState() }
        composeStudio(sc)
    }
    private var studioBroken = false
    private fun composeStudio(sc: Target) {
        glDisable(GL_DEPTH_TEST)
        glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, width, height)
        compP.use()
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, sc.tex); compP.i("uScene", 0)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, bloomA!!.tex); compP.i("uBloom", 1)
        glUniform2f(compP.loc("uTexel"), 1f / sc.w, 1f / sc.h); compP.f("uExposure", if (sc.isHdr) 1.0f else 2.0f)
        compP.f("uSharpen", Settings.sharpen * 0.5f); compP.f("uBloomK", 0f); compP.f("uWasted", 0f); compP.f("uBlack", 0f)
        skyTri?.draw()
        glEnable(GL_DEPTH_TEST)
    }

    // ---- the boat dealer (core/Dealer, render/DealerScene, ui/DealerPage) and the boat you bought there
    private var dealerScene: DealerScene? = null
    private val dealerTeal = floatArrayOf(0.15f, 0.85f, 0.95f)
    private var dealerCamOn = false; private val dealerCam = FloatArray(3)
    private var lastDealerPhase = Dealer.Phase.OUTSIDE
    private var dealerSkyT = 0f
    private val dealerWp = FloatArray(4)
    private fun dealerTick(dt: Float) {
        val ds = dealerScene ?: DealerScene(ctx).also { dealerScene = it }
        ownTick()
        if (Dealer.phase == Dealer.Phase.OUTSIDE) {
            val d = hypot(boat.x - Dealer.zoneX, boat.y - Dealer.zoneY)
            // stream the hall in on the way there, free it once you've gone
            if (d < 260f) ds.prefetch(!Settings.simple) else if (d > 400f && ds.held) ds.release()
            val can = Controls.screen == Screen.NONE && !com.blazebaal.venice.jobs.RaceRun.locked && !bigBoat && wreckT < 0f && respawnHold <= 0f && !exploded && !SelfTest.on && !Bench.active
            if (Dealer.watch(boat.x, boat.y, boat.heading, boat.surge, can)) { ds.prefetch(!Settings.simple); Audio.event(Audio.EV_DEPART, 0.6f) }
        } else Dealer.update(dt)
        val ph = Dealer.phase
        if (Dealer.scripted()) {
            // under the dealer's hand (the autopilot): the real boat follows the scripted pose - at the real gate, then in
            // the showroom out on the lagoon (Dealer.worldPose), on the city's own water
            val wp = Dealer.worldPose(dealerWp)
            boat.x = wp[0]; boat.y = wp[1]; boat.heading = wp[2]
            boat.surge = wp[3]; boat.sway = 0f; boat.yawRate = 0f
        }
        if (lastDealerPhase != Dealer.Phase.OUTSIDE && ph == Dealer.Phase.OUTSIDE) {
            // out of the gate: the helm is yours again, under way, the camera behind
            boat.x = Dealer.pose[0]; boat.y = Dealer.pose[1]; boat.heading = Dealer.pose[2]; boat.surge = Dealer.pose[3]
            boat.sway = 0f; boat.yawRate = 0f; boat.resetWakeContact()
            camYawOff = 0f; camX = boat.x - cos(boat.heading) * 9f; camY = boat.y - sin(boat.heading) * 9f
            Audio.menu = false
        }
        lastDealerPhase = ph
        if (Dealer.scripted()) ds.upload()
        if (Dealer.inside()) { if (Controls.screen != Screen.DEALER) Controls.screen = Screen.DEALER }
        else if (Controls.screen == Screen.DEALER) Controls.screen = Screen.NONE
    }
    private fun drawDealer(dt: Float) {
        adaptResolution(dt.coerceAtMost(0.1f))
        ensureTargets()
        resetState()
        val sc = scene!!
        val ds = dealerScene!!
        // the sky out of the windows follows the clock (the city's own update doesn't run in here)
        dealerSkyT -= dt; if (dealerSkyT <= 0f) { dealerSkyT = 2f; DayCycle.update(GameState.hourOverride) }
        sc.bind()
        if (!ds.ready) { ds.prefetch(!Settings.simple); ds.upload() }
        if (!ds.ready) { glClearColor(0f, 0f, 0f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT) }
        else try { ds.draw(dt, sc.w, sc.h, if (sc.isHdr) 1f else 0.5f, Settings.simple, Settings.quality) }
        catch (e: Throwable) { android.util.Log.e("Venice", "dealer draw", e); Dealer.exit() }
        resetState()
        glDisable(GL_DEPTH_TEST)
        val ba = bloomA!!; val bb = bloomB!!
        val bloom = Settings.bloom && !Settings.simple
        if (bloom) {
            ba.bind(); brightP.use(); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, sc.tex); brightP.i("uTex", 0)
            glUniform2f(brightP.loc("uTexel"), 1f / sc.w, 1f / sc.h); skyTri?.draw()
            blurP.use(); blurP.i("uTex", 0)
            bb.bind(); glBindTexture(GL_TEXTURE_2D, ba.tex); glUniform2f(blurP.loc("uDir"), 1.5f / ba.w, 0f); skyTri?.draw()
            ba.bind(); glBindTexture(GL_TEXTURE_2D, bb.tex); glUniform2f(blurP.loc("uDir"), 0f, 1.5f / ba.h); skyTri?.draw()
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, width, height)
        val cp = if (Settings.simple || Settings.quality <= Settings.BALANCED) mobileComposite else compP
        cp.use()
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, sc.tex); cp.i("uScene", 0)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, ba.tex); cp.i("uBloom", 1)
        glUniform2f(cp.loc("uTexel"), 1f / sc.w, 1f / sc.h); cp.f("uExposure", if (sc.isHdr) 1.15f else 2.3f)
        cp.f("uSharpen", Settings.sharpen * 0.4f); cp.f("uBloomK", if (bloom) 0.6f else 0f); cp.f("uWasted", 0f); cp.f("uBlack", Dealer.black())
        skyTri?.draw()
        glEnable(GL_DEPTH_TEST)
    }

    // ---- fuel (core/Fuel): the burn on the boat you drive, the stations' pumps (a short autopilot to the berth, the page
    // over the live city, a cast-off), the jerry cans, the tow when dry; the HUD's numbers
    private val fuelWallet = object : BoatGarage.Wallet { override fun cents() = Jobs.cents; override fun spend(cents: Long) = Jobs.spend(cents) }
    private var lastStopPhase = Fuel.Stop.Phase.OUTSIDE
    private var fuelWarn = 0; private var fuelAlarmT = 0f; private var fuelCoughT = 0f; private var fuelHudT = 0f
    private var fuelTowT = -1f; private var fuelTowTo: Fuel.Station? = null
    /** the tow to the nearest workshop when the boat is too damaged to go on (the fuel tow's fade) */
    private var towWs: Workshop.Site? = null
    private var fuelCamOn = false; private val fuelCam = FloatArray(3); private val fuelLook = FloatArray(3); private val fuelVel = FloatArray(6)
    private fun fuelId() = if (taxiMode) Fuel.TAXI else BoatGarage.active
    /** returns the share of the throttle the engine can deliver */
    private fun fuelTick(dt: Float, sdt: Float, thr: Float, helm: Boolean): Float {
        if (svc != null) { GameState.fuelOffer = ""; GameState.fuelDry = false; GameState.fuelCough = false; Audio.engineOn = Controls.engineOn && !rowing; return 1f }
        if (!Fuel.loaded || SelfTest.on || Bench.active) { GameState.fuelOffer = ""; return 1f }
        val id = fuelId(); GameState.fuelBoatId = id
        val stop = Fuel.Stop
        if (stop.phase == Fuel.Stop.Phase.OUTSIDE) {
            val can = Controls.screen == Screen.NONE && !com.blazebaal.venice.jobs.RaceRun.locked && wreckT < 0f && respawnHold <= 0f && !exploded && !Dealer.scripted() && !Workshop.scripted() &&
                shift?.auto == null && fuelTowT < 0f && (GameState.taxiPhase == 0 || GameState.taxiPhase == 1 || GameState.taxiPhase == 4 || GameState.taxiPhase == 7)
            stop.watch(boat.x, boat.y, boat.surge, can)
            if (Controls.fuelDock) stop.offer?.let { st ->
                val bm = BoatGarage.activeModel()
                stop.dock(st, boat.x, boat.y, boat.heading, boat.surge, if (taxiMode) 10.2f else bm.lengthM, if (taxiMode) 1.35f else bm.beamM / 2f); Controls.lever = 0f
                Audio.event(Audio.EV_DEPART, 0.5f)
            }
        } else stop.update(dt)
        Controls.fuelDock = false
        if (Controls.fuelLeave) { Controls.fuelLeave = false; stop.leave(); Audio.event(Audio.EV_DEPART, 0.6f) }
        if (stop.scripted()) {
            boat.x = stop.pose[0]; boat.y = stop.pose[1]; boat.heading = stop.pose[2]
            boat.surge = stop.pose[3]; boat.sway = 0f; boat.yawRate = 0f
        }
        if (lastStopPhase != Fuel.Stop.Phase.OUTSIDE && stop.phase == Fuel.Stop.Phase.OUTSIDE) {
            // cast off: the helm is yours again, under way and clear of the pontoon
            boat.surge = stop.pose[3]; boat.resetWakeContact(); camYawOff = 0f; Audio.menu = false
            Fuel.save()
        }
        lastStopPhase = stop.phase
        if (stop.pageOpen()) { if (Controls.screen != Screen.FUEL) { Controls.screen = Screen.FUEL; Audio.event(Audio.EV_DOCK, 0.5f) } }
        else if (Controls.screen == Screen.FUEL) Controls.screen = Screen.NONE
        GameState.fuelOffer = stop.offer?.name ?: ""

        // the burn
        val burning = helm && Controls.engineOn && !stop.scripted() && !Dealer.scripted() && !Workshop.scripted() && wreckT < 0f && sdt > 0f
        val pow = if (stop.scripted() || Dealer.scripted() || Workshop.scripted()) 1f else Fuel.tick(id, sdt, thr, burning, BoatGarage.modsVersion)
        Audio.engineOn = Controls.engineOn && !Fuel.dry && !(Fuel.sputtering && pow < 0.5f)
        if (Fuel.sputtering) { fuelCoughT -= dt; if (fuelCoughT <= 0f) { fuelCoughT = 0.9f + Math.random().toFloat() * 1.3f; Audio.event(Audio.EV_COUGH, 0.8f) } }
        // the warnings: once at a quarter, then the alarm at a tenth (every 12 s while it lasts), then dry
        val f = Fuel.fraction(id)
        val stage = when { Fuel.dry -> 3; f < Fuel.warnHard -> 2; f < Fuel.warnSoft -> 1; else -> 0 }
        if (stage > fuelWarn && burning) {
            val near = Fuel.nearest(boat.x, boat.y)
            when (stage) {
                1 -> Events.post("CARBURANTE IN RISERVA", Events.WARN, near?.let { "Distributore più vicino: ${it.name}" } ?: "", cooldownMs = 0)
                2 -> { Events.post("CARBURANTE QUASI FINITO", Events.WARN, near?.let { "${it.name} · ${it.where}" } ?: "", cooldownMs = 0); Audio.event(Audio.EV_FUEL_ALARM, 1f); fuelAlarmT = 12f }
                3 -> Events.post("SERBATOIO VUOTO", Events.WARN, if (Fuel.canToUse(id) >= 0) "Usa una tanica" else "Chiama il soccorso", cooldownMs = 0)
            }
        }
        if (stage < fuelWarn) fuelWarn = stage else if (burning || stage == 3) fuelWarn = stage
        if (stage == 2) { fuelAlarmT -= dt; if (fuelAlarmT <= 0f) { fuelAlarmT = 12f; Audio.event(Audio.EV_FUEL_ALARM, 0.7f) } }
        // the cans
        if (Controls.fuelPour) {
            Controls.fuelPour = false
            if (stop.scripted() || fuelTowT >= 0f) {}
            else if (Fuel.pouring()) {}
            else if (Fuel.canToUse(id) < 0) Events.post(if (Fuel.canLitres() == 0) "NESSUNA TANICA" else "SERBATOIO PIENO", Events.INFO, "", cooldownMs = 0)
            else { Fuel.startPour(id); Controls.lever = 0f; Events.post("RIFORNIMENTO CON LA TANICA…", Events.INFO, "", cooldownMs = 0) }
        }
        if (Fuel.pouring() && abs(boat.surge) > 2.5f) { Fuel.cancelPour(); Events.post("TANICA: FERMATI PRIMA", Events.WARN, "", cooldownMs = 0) }
        val added = Fuel.updatePour(id, dt)
        if (added > 0f) { Events.post("+%.0f L DALLA TANICA".format(added), Events.GOOD, "", cooldownMs = 0); Audio.ui() }
        // the tow: a fade, the boat at the nearest station's pump, the page open
        val offer = if (Fuel.dry) Fuel.towOffer(id, boat.x, boat.y, fuelWallet) else null
        GameState.fuelTowFee = offer?.fee ?: 0L; GameState.fuelTowFree = offer?.free ?: false
        if (Controls.fuelTow) {
            Controls.fuelTow = false
            if (offer != null && fuelTowT < 0f && !stop.scripted() && Fuel.takeTow(id, offer, fuelWallet)) {
                fuelTowT = 0f; fuelTowTo = offer.station; Controls.lever = 0f
                Events.post("ARRIVA IL SOCCORSO", Events.INFO, if (offer.free) "Rimorchio gratuito" + (if (offer.giftLitres > 0f) " e %.0f L offerti".format(offer.giftLitres) else "") else "€ %d,%02d".format(offer.fee / 100, offer.fee % 100), cooldownMs = 0)
            }
        }
        // badly hurt: the tow to the nearest workshop (free with insurance)
        val badly = Settings.damage && svc == null && (damage.hits >= 3 || zones.worst < 30f) && wreckT < 0f
        val ws = if (badly) Workshop.SITES.minByOrNull { hypot(it.beaconX - boat.x, it.beaconY - boat.y) } else null
        GameState.repairTowFee = if (ws != null) Insurance.tow(hypot(ws.beaconX - boat.x, ws.beaconY - boat.y)) else -1
        if (Controls.repairTow) {
            Controls.repairTow = false
            if (ws != null && fuelTowT < 0f && !stop.scripted()) {
                val fee = GameState.repairTowFee
                if (fee == 0 || Jobs.spend(fee * 100L)) {
                    fuelTowT = 0f; towWs = ws; Controls.lever = 0f
                    Events.post("ARRIVA IL RIMORCHIO", Events.INFO, (if (fee == 0) "coperto dall'assicurazione" else "€ $fee") + " · verso ${ws.name}", cooldownMs = 0)
                } else Events.post("SERVONO € $fee PER IL RIMORCHIO", Events.WARN, cooldownMs = 0)
            }
        }
        var black = 0f
        if (fuelTowT >= 0f) {
            fuelTowT += dt
            black = when { fuelTowT < 0.9f -> fuelTowT / 0.9f; fuelTowT < 1.8f -> 1f; else -> (1f - (fuelTowT - 1.8f) / 0.8f).coerceAtLeast(0f) }
            if (fuelTowT >= 1.2f && fuelTowTo != null) {
                val st = fuelTowTo!!; fuelTowTo = null
                stop.towedTo(st)
                boat.x = st.berthX; boat.y = st.berthYw; boat.heading = st.rot; boat.surge = 0f; boat.sway = 0f; boat.yawRate = 0f; boat.resetWakeContact()
                camX = boat.x - cos(boat.heading) * 9f; camY = boat.y - sin(boat.heading) * 9f
            }
            if (fuelTowT >= 1.2f && towWs != null) {
                val w = towWs!!; towWs = null
                // at the workshop's door, bow to it, ready to go in for the repair
                boat.x = w.beaconX; boat.y = w.beaconY; boat.heading = w.rot; boat.surge = 0f; boat.sway = 0f; boat.yawRate = 0f; boat.resetWakeContact()
                camX = boat.x - cos(boat.heading) * 9f; camY = boat.y - sin(boat.heading) * 9f
            }
            if (fuelTowT > 2.6f) fuelTowT = -1f
        }
        GameState.fuelBlack = max(black, Fuel.Stop.fadeK())
        // the HUD's numbers (a few times a second is plenty)
        fuelHudT -= dt
        if (fuelHudT <= 0f) {
            fuelHudT = 0.1f
            GameState.fuelFrac = f; GameState.fuelL = Fuel.litres(id); GameState.fuelCap = Fuel.capacity(id); GameState.fuelName = Fuel.kindOf(id).label
            GameState.fuelDry = Fuel.dry; GameState.fuelCough = Fuel.sputtering; GameState.fuelCans = Fuel.cans.sum(); GameState.fuelCanL = Fuel.canLitres()
            Fuel.nearest(boat.x, boat.y)?.let { n ->
                GameState.fuelNearName = n.name; GameState.fuelNearDist = hypot(n.berthX - boat.x, n.berthYw - boat.y)
                var b = atan2(n.berthYw - boat.y, n.berthX - boat.x) - boat.heading
                while (b > PI.toFloat()) b -= 2 * PI.toFloat(); while (b < -PI.toFloat()) b += 2 * PI.toFloat()
                GameState.fuelNearBearing = -b
            }
        }
        GameState.fuelPourK = Fuel.pourProgress()
        return pow
    }

    // ---- the dashboard: the ignition key (the hand on the dash, then the engine starts or stops at the turn), the
    // revs, the engine's temperature, the oil lamp, this boat's top speed for the speedometer's scale
    private var keyTo = true; private var keyFired = false
    // ---- every boat's helm (core/Helms): the driver's seat and wheel or tiller, the start, the dashboard (render/HelmParts)
    private val helmParts = HelmParts()
    private var helmFor = ""; private var helmNow: Helms.Helm = Helms.STARTER
    /** the helm of the boat you're at now (the taxi's in a shift, the bought hull's, else the starter's) */
    private fun currentHelm(): Helms.Helm {
        val h = ownHull
        val key = if (taxiMode) "taxi" else if (svcHelm != null) "service#" + svc!!.model else if (h != null) BoatGarage.active + "#" + h.id + "#" + BoatGarage.modsVersion else "starter"
        if (key != helmFor) {
            helmFor = key
            helmNow = when {
                taxiMode -> Helms.TAXI
                svcHelm != null -> svcHelm!!
                h != null -> {
                    val am = BoatGarage.activeModel()
                    val swapped = WorkshopCatalog.loaded && BoatGarage.modsOf(am.id).engine != "stock"
                    val k = if (swapped) ownLook.engineScale() else h.engineScale(am.maxHp / max(1, am.engines))
                    Helms.forBoat(am.id, h.centre, h.transomX + 0.02f, h.transomZ, k) ?: Helms.STARTER
                }
                else -> Helms.STARTER
            }
        }
        return helmNow
    }
    /** a job boat's own helm, null: the player's boat (or a job boat with its wheelhouse closed) */
    private val svcHelm: Helms.Helm? get() = svc?.let { Helms.service(it.model) }
    /** the helm the driver poses at: the bought hull's own (the starter and the taxi keep the driver's built-in one) */
    private fun driverHelm(): Helms.Helm? = if (taxiMode) null else currentHelm()
    // ---- the real dashboard of the boat you're at (core/Dashes, core/Instruments, render/DashRender)
    private val dash = DashRender()
    private var outT = 0f; private var beepT = 0f; private var tiltTold = false; private var ramT = 0f
    /** the boat's physics steps this frame: at most ~9 ms each. It was always 3 a frame (2.8 ms steps at 120 fps: three
     *  times the physics an S26 needed, and 1.5-3.3 ms of an S21 Ultra's frame); the logic tests run it at 16.7 ms */
    private fun physicsSteps(sdt: Float) = kotlin.math.ceil(sdt / 0.009f).toInt().coerceIn(1, 4)
    private var powerSaveSaid = false
    /** the dash draws the wheel (the starter's and the bought hulls'; the taxi keeps its own) */
    private val dashWheel get() = !bigBoat
    private var lastVp: FloatArray? = null; private var lastFrame: FloatArray? = null
    private val tapP = FloatArray(2)
    private var inScope = false
    private val tapVp = FloatArray(16); private val tapFrame = FloatArray(16)
    /** a tap on the dash in the helm view: the nearest switch, the key or the lanyard under the finger works */
    private var focusK = 0f; private val sailed = FloatArray(2); private var scopeThr = 0f; private var scopeCap: Target? = null; private val swAt = FloatArray(3)
    private fun dashTap(x: Float, y: Float) {
        if (Scope.active) return
        val d = currentDash() ?: return; val vp = lastVp ?: return; val fr = lastFrame ?: return
        var best = 0.045f; var what = ""
        fun test(p: FloatArray, w: String) { dash.project(vp, fr, p, tapP); if (tapP[0].isNaN()) return
            val dd = hypot((tapP[0] - x) * sceneAspect, tapP[1] - y); if (dd < best) { best = dd; what = w } }
        d.sub?.let { s -> for (sw in d.switches) test(s.at(sw.x, sw.y, 0.015f), "sw:" + sw.s.name) }
        test(currentHelm().start.p1, "key")
        if (police.on && com.blazebaal.venice.jobs.PoliceRun.run == null && !com.blazebaal.venice.jobs.CrewRun.riding) test(Telelaser.BUTTON, "laser")        // the scanner's own button, over the driver's head
        d.sub?.let { s -> test(s.at(-s.w / 2 + 0.02f, -s.h / 2 + 0.01f, 0.02f), "lanyard") }
        when {
            what == "laser" -> com.blazebaal.venice.jobs.PoliceRun.tapScan = true
            what == "key" -> Controls.keyRequest = true
            what == "lanyard" -> { dash.lanyard = !dash.lanyard; Audio.event(Audio.EV_KEY, 0.5f) }
            what.startsWith("sw:") -> { swAsked = Dashes.Sw.valueOf(what.substring(3)); swAskedT = 0f }
        }
    }
    /** the scanner's photograph: the target cut out of the finished picture, once */
    private fun evidence() {
        val l = com.blazebaal.venice.jobs.PoliceRun.lock; if (l == null || !l.live) { police.snap = 0; return }
        val w = (width * (if (Scope.outside) 0.42f else 0.20f)).toInt().coerceIn(64, 1100); val h = w * 130 / 292; val x = (l.sx * width - w / 2).toInt().coerceIn(0, max(0, width - w)); val y = ((1f - l.sy) * height - h / 2).toInt().coerceIn(0, max(0, height - h))
        val b = java.nio.ByteBuffer.allocateDirect(w * h * 4).order(java.nio.ByteOrder.nativeOrder())
        if (HdrScreen.live) {       // a float window can't be read as bytes: through an ordinary picture
            val t = Target(w, h, false, false); glBindFramebuffer(GL_READ_FRAMEBUFFER, 0); glBindFramebuffer(GL_DRAW_FRAMEBUFFER, t.fbo); glBlitFramebuffer(x, y, x + w, y + h, 0, 0, w, h, GL_COLOR_BUFFER_BIT, GL_NEAREST)
            t.bind(); glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, b); glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, width, height); t.release()
        } else glReadPixels(x, y, w, h, GL_RGBA, GL_UNSIGNED_BYTE, b); while (glGetError() != GL_NO_ERROR) { }
        val px = IntArray(w * h); for (j in 0 until h) for (i in 0 until w) { val o = ((h - 1 - j) * w + i) * 4; px[j * w + i] = (255 shl 24) or ((b.get(o).toInt() and 255) shl 16) or ((b.get(o + 1).toInt() and 255) shl 8) or (b.get(o + 2).toInt() and 255) }
        police.photo(android.graphics.Bitmap.createScaledBitmap(android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888), 292, 130, true))
    }
    // ---- the switches: what they work, and the hand that flicks them (render/Driver.flick)
    private var swAsked: Dashes.Sw? = null; private var swAskedT = 0f; private var swFor = ""; private var airPressed = false
    private fun switchFlip(s: Dashes.Sw) {
        val amb = com.blazebaal.venice.jobs.AmbulanceRun
        when (s) {
            Dashes.Sw.NAV -> Controls.lightsOn = !Controls.lightsOn
            Dashes.Sw.ANCHOR -> dash.anchorOn = !dash.anchorOn
            Dashes.Sw.BILGE -> dash.bilgeOn = !dash.bilgeOn
            Dashes.Sw.SPOT -> if (police.on) Controls.lightsOn = !Controls.lightsOn else dash.spotOn = !dash.spotOn
            Dashes.Sw.HORN -> Audio.event(Audio.EV_HORN, 1f, boat.x, boat.y, if (bigBoat) Audio.HORN_BOAT else Audio.HORN_SMALL)
            Dashes.Sw.BEACON -> if (police.on) com.blazebaal.venice.jobs.PoliceRun.tapSiren = true else amb.run?.let { it.beacons = !it.beacons }
            Dashes.Sw.SIREN -> if (police.on) com.blazebaal.venice.jobs.PoliceRun.tapSiren = true else amb.run?.let { it.siren = !it.siren }
            Dashes.Sw.RADIO -> if (police.on) com.blazebaal.venice.jobs.PoliceRun.tapRadio = true else if (com.blazebaal.venice.jobs.CargoRun.on) com.blazebaal.venice.jobs.CargoRun.let { it.radioOn = !it.radioOn } else if (amb.on) amb.radioOn = !amb.radioOn else if (!dash.otherOn.remove(s)) dash.otherOn.add(s)
            else -> if (!dash.otherOn.remove(s)) dash.otherOn.add(s)
        }
    }
    /** once a frame: a lever that isn't where its state says gets the driver's hand, one at a time; with nobody at the
     *  helm it just moves */
    private fun switchTick(dt: Float) {
        val d = currentDash() ?: return; val id = dashId(); val amb = com.blazebaal.venice.jobs.AmbulanceRun
        if (id != swFor) { swFor = id; dash.shown.clear(); swAsked = null; airPressed = false }
        if (amb.on) {
            fun put(s: Dashes.Sw, on: Boolean) { if (on) dash.otherOn.add(s) else dash.otherOn.remove(s) }
            put(Dashes.Sw.BEACON, amb.beaconsOn); put(Dashes.Sw.SIREN, amb.run?.siren == true); put(Dashes.Sw.RADIO, amb.radioOn)
        }
        val car = com.blazebaal.venice.jobs.CargoRun
        if (car.on) { if (car.radioOn) dash.otherOn.add(Dashes.Sw.RADIO) else dash.otherOn.remove(Dashes.Sw.RADIO); if (car.pump) dash.otherOn.add(Dashes.Sw.PUMP) else dash.otherOn.remove(Dashes.Sw.PUMP) }
        if (police.on) { val pr = com.blazebaal.venice.jobs.PoliceRun; for ((q, on) in listOf(Dashes.Sw.BEACON to pr.flashing, Dashes.Sw.SIREN to pr.sirenOn, Dashes.Sw.RADIO to pr.radioOn)) if (on) dash.otherOn.add(q) else dash.otherOn.remove(q) }
        val s = d.sub ?: return; val drv = driver
        val there = drv != null && drv.ready && !driverBroken && !exploded && ambArt?.meAway != true && cargoArt?.meAway != true && !police.helmEmpty && !fishing.feet
        fun at(w: Dashes.Switch) = s.at(w.x, w.y, 0.010f)
        val ask = swAsked
        if (ask != null) {
            swAskedT += dt
            val w = d.switches.firstOrNull { it.s == ask }
            if (w == null) swAsked = null else {
                val push = ask == Dashes.Sw.HORN; val to = !dash.swOn(ask, Controls.lightsOn)
                val hit = { switchFlip(ask); if (!push) dash.shown[ask] = to; Audio.event(Audio.EV_KEY, 0.45f) }
                if (!there || swAskedT > 1.2f) { swAsked = null; hit() } else if (drv!!.flick(at(w), s.n, s.uy, push || to, if (push) 0.35f else 0f, hit = hit)) swAsked = null
            }
            return
        }
        // the push-to-talk: the hand goes to the radio when the driver answers
        if (amb.on) { if (!(amb.airMe && amb.airT > 0f)) airPressed = false else if (!airPressed && there) d.screens.firstOrNull { it.kind == Dashes.Scr.RADIO }?.let { r ->
            if (drv!!.flick(d.face.at(r.x - 0.03f, r.y - r.h / 2 - 0.004f, 0.006f), d.face.n, d.face.uy, true, min(2.2f, amb.airT)) { Audio.event(Audio.EV_KEY, 0.3f) }) airPressed = true } }
        for (w in d.switches) {
            if (w.s == Dashes.Sw.HORN) continue
            val on = dash.swOn(w.s, Controls.lightsOn); val was = dash.shown[w.s]
            if (was == null) { dash.shown[w.s] = on; continue }
            if (was == on) continue
            if (!there) { dash.shown[w.s] = on; continue }
            if (drv!!.flick(at(w), s.n, s.uy, on) { dash.shown[w.s] = on; Audio.event(Audio.EV_KEY, 0.45f) }) return
        }
    }
    private val sceneAspect get() = (scene?.let { it.w.toFloat() / max(1, it.h) } ?: 2.1f)
    /** a bought hull without its built-in rim (the dash draws a real wheel at the same place, turned with the helm) */
    private fun stripRim(h: HullModel, id: String): HullModel {
        val hm = Helms.forBoat(id, 0f) ?: return h
        val w = hm.wheel ?: return h
        val ax = floatArrayOf(hm.toward[0], 0f, hm.toward[1])
        val d = h.data; val out = FloatArray(d.size); var n = 0
        fun onRim(o: Int): Boolean {
            val qx = d[o] - w[0]; val qy = d[o + 1] - w[1]; val qz = d[o + 2] - w[2]
            val al = qx * ax[0] + qz * ax[2]
            val rx = qx - al * ax[0]; val rz = qz - al * ax[2]
            val rad = sqrt(rx * rx + qy * qy + rz * rz)
            return abs(al) < 0.035f && abs(rad - w[3]) < 0.03f
        }
        var t = 0; val tri = 36
        while (t + tri <= d.size) {
            if (!(onRim(t) && onRim(t + 12) && onRim(t + 24))) { System.arraycopy(d, t, out, n, tri); n += tri }
            t += tri
        }
        return if (n == d.size) h else HullModel(h.id, out.copyOf(n), h.glass)
    }
    private var dashWarm = false
    private var tripM = 0f; private var hoursSaveT = 0f
    private fun dashId() = if (taxiMode) "taxi" else if (svcHelm != null) svc!!.model else if (ownHull != null) BoatGarage.active else "starter"
    private fun currentDash(): Dashes.Dash? = try { Dashes.forHelm(dashId(), currentHelm(), ownHull?.centre ?: 0f) } catch (e: Throwable) { null }
    /** the dash's own instruments, every frame, from the real state of the boat, the fuel and the engine */
    private fun instrumentsTick(dt: Float) {
        val d = currentDash() ?: return
        val ins = dash.inst; val i = ins.input
        if (!dashWarm) { dashWarm = true; if (Controls.engineOn) ins.warmStart() }
        val sd = currentHelm().start
        val t = GameState.keyT
        i.key = Helms.power(sd, t, keyTo, if (t >= 0f) !keyTo else Controls.engineOn)
        i.running = Controls.engineOn && !Fuel.dry
        i.cranking = t >= 0f && keyTo && sd.crankAt(true).any { t >= it } && t < sd.fireAt(true) + 0.05f
        i.kmh = boat.speedKmh(); i.speedMax = d.speedMax
        i.rpm = GameState.rpm; i.rpmScale = d.rpmMax; i.redline = d.redline
        i.fuel = GameState.fuelFrac; i.litres = GameState.fuelL; i.reserve = Fuel.warnSoft; i.critical = Fuel.warnHard
        i.engineC = GameState.engineTemp; i.oilWarn = GameState.oilWarn
        i.trim = Controls.trimPct / 100f
        i.depth = Instruments.depthOf(GameState.canalWidth)
        i.heading = boat.heading; i.navLights = Controls.lightsOn; i.night = DayCycle.night
        i.anchor = dash.anchorOn; i.spot = dash.spotOn; i.bilge = dash.bilgeOn; i.lanyard = dash.lanyard
        i.fare = !com.blazebaal.venice.jobs.CargoRun.on || com.blazebaal.venice.jobs.CargoRun.pump; dash.cargo = com.blazebaal.venice.jobs.CargoRun.job?.hold
        i.beacons = com.blazebaal.venice.jobs.AmbulanceRun.beaconsOn; i.siren = com.blazebaal.venice.jobs.AmbulanceRun.on && com.blazebaal.venice.jobs.AmbulanceRun.run?.siren == true
        dash.bx = boat.x; dash.by = boat.y; dash.goalName = if (GameState.hasWaypoint()) GameState.wpName else ""; dash.goalM = GameState.waypointDistance()
        if (dash.map == null && d.screens.any { it.kind == Dashes.Scr.MAP }) dash.map = DashMap(world)
        if (d.screens.any { it.kind == Dashes.Scr.MAP }) dash.map?.want(boat.x, boat.y, GameState.routeDraw, System.nanoTime() / 1e9)
        i.wear = if (!bigBoat && WorkshopCatalog.loaded) BoatGarage.modsOf().engineWear / 100f else 0f
        i.pitchRate = boat.pitch * 4f
        ins.update(dt)
        if (ins.beeps > 0) { ins.beeps = 0; Audio.event(Audio.EV_FUEL_ALARM, 0.25f) }
        // the lanyard pulled: the engine stops at once, like a real kill switch
        if (!dash.lanyard && Controls.engineOn) { Controls.engineOn = false; Controls.lever = 0f; Events.post("CORDINO DI EMERGENZA STACCATO", Events.WARN, "riattaccalo sul cruscotto per ripartire", cooldownMs = 0) }
        // the readouts: trip, engine hours (kept per boat), the clock, the water
        tripM += abs(boat.surge) * dt
        if (Controls.engineOn) { BoatGarage.addHours(dashId(), dt / 3600f); hoursSaveT += dt; if (hoursSaveT > 60f) { hoursSaveT = 0f; BoatGarage.saveHours() } }
        dash.tripKm = tripM / 1000f; dash.hours = BoatGarage.hours(dashId())
        val cal = java.util.Calendar.getInstance()
        val hr = if (GameState.hourOverride.isNaN()) cal.get(java.util.Calendar.HOUR_OF_DAY) + cal.get(java.util.Calendar.MINUTE) / 60f else GameState.hourOverride
        dash.clock = "%02d:%02d".format(hr.toInt() % 24, ((hr - hr.toInt()) * 60f).toInt())
        dash.waterC = Instruments.waterC(cal.get(java.util.Calendar.MONTH) + 1, hr)
        dash.heading = boat.heading; dash.depth = i.depth; dash.litres = GameState.fuelL; dash.trimPct = Controls.trimPct
        dash.engines = if (taxiMode) 1 else BoatGarage.activeModel().engines
    }
    private fun dashTick(dt: Float, thr: Float) {
        if (Controls.keyRequest) {
            Controls.keyRequest = false
            if (GameState.keyT < 0f) {
                keyTo = !Controls.engineOn; keyFired = false
                GameState.keyOn = keyTo; GameState.keyT = 0f
                // the hand on the boat's own key / button / cord, on the start's timeline (core/Helms)
                val hm = currentHelm()
                driver?.startEngine(hm.start, keyTo)
                helmParts.state.startT = 0f; helmParts.state.startOn = keyTo; helmParts.state.runningBefore = Controls.engineOn
            }
        }
        if (GameState.keyT >= 0f) {
            val sd = currentHelm().start
            val t0 = GameState.keyT; val t = t0 + dt; GameState.keyT = t; helmParts.state.startT = t
            val clickAt = if (sd.kind == Helms.Kind.KEY || sd.kind == Helms.Kind.KEY2) 0.36f else -1f
            if (clickAt > 0f && t0 < clickAt && t >= clickAt) Audio.event(Audio.EV_KEY, 1f)
            if (sd.kind == Helms.Kind.KEY2 && keyTo && t0 < 2.62f && t >= 2.62f) Audio.event(Audio.EV_KEY, 1f)
            // the key on to START (the click of the solenoid), the relay when the power comes on
            if ((sd.kind == Helms.Kind.KEY || sd.kind == Helms.Kind.KEY2) && keyTo && t0 < 1.86f && t >= 1.86f) Audio.event(Audio.EV_KEY, 0.8f)
            if (keyTo && sd.kind != Helms.Kind.CORD && t0 < sd.powerAt(true) + 0.05f && t >= sd.powerAt(true) + 0.05f) Audio.event(Audio.EV_KEY, 0.35f)
            if (sd.kind != Helms.Kind.KEY && sd.kind != Helms.Kind.KEY2 && sd.kind != Helms.Kind.CORD && keyTo && t0 < 1.85f && t >= 1.85f) Audio.event(Audio.EV_KEY, 0.7f)
            if (sd.kind != Helms.Kind.KEY && sd.kind != Helms.Kind.KEY2 && sd.kind != Helms.Kind.CORD && t0 < 0.33f && t >= 0.33f) Audio.event(Audio.EV_KEY, 0.7f)
            if (keyTo) for (ca in sd.crankAt(true)) if (t0 < ca && t >= ca) Audio.event(Audio.EV_CRANK, if (Fuel.dry) 0.6f else 1f)
            val fire = sd.fireAt(keyTo)
            if (!keyFired && t >= fire) {
                keyFired = true
                // without the lanyard on its switch the engine cranks but never catches
                if (keyTo && !dash.lanyard) Events.post("ATTACCA IL CORDINO DI EMERGENZA", Events.WARN, "tocca il cordino rosso sul cruscotto", cooldownMs = 0)
                else { Controls.engineOn = keyTo; if (!keyTo) Controls.lever = 0f }
            }
            if (t > sd.duration(keyTo)) { GameState.keyT = -1f; helmParts.state.startT = -1f }
        }
        // the revs: idle, then with the throttle and the speed (a prop loads the engine: on the plane it pulls the revs up
        // with the speed; a ventilating prop races)
        val diesel = Fuel.loaded && Fuel.kindOf(fuelId()) == Fuel.Kind.DIESEL
        val rmax = if (diesel) 3800f else 6000f; val idle = if (diesel) 750f else 850f
        val top = max(1f, boat.topSpeed())
        val running = Controls.engineOn && !Fuel.dry
        val want = if (!running) 0f else idle + (rmax - idle) * (0.35f * abs(thr) + 0.65f * (abs(boat.surge) / top).coerceIn(0f, 1f) * (abs(thr) * 0.4f + 0.6f) + 0.25f * boat.ventilation).coerceIn(0f, 1.04f)
        val k = 1f - exp(-dt * (if (want > GameState.rpm) 4f else 2.5f))
        GameState.rpm += (want - GameState.rpm) * k + (if (Fuel.sputtering) (Math.random().toFloat() - 0.5f) * 600f else 0f) * k
        GameState.rpmMax = rmax
        // the temperature: warms up to ~80 degrees, more flat out, more with a worn engine; cools slowly when off
        val wear = if (!bigBoat && WorkshopCatalog.loaded) BoatGarage.modsOf().engineWear else 0f
        val tTarget = if (running) 78f + 14f * abs(thr) * abs(thr) + 0.18f * wear * abs(thr) else 18f
        GameState.engineTemp += (tTarget - GameState.engineTemp) * (1f - exp(-dt / (if (running) 25f else 90f)))
        GameState.oilWarn = wear > 70f
        instrumentsTick(dt); switchTick(dt)
        if (!Controls.dashTapX.isNaN()) { val x = Controls.dashTapX; val y = Controls.dashTapY; Controls.dashTapX = Float.NaN; if (Controls.cameraMode == 2) dashTap(x, y) }
        GameState.topKmh = top * 3.6f
    }

    // ---- the boat workshops (core/Workshop, render/WorkshopScene, ui/WorkshopPage) and their doors on the map
    private var wsScene: WorkshopScene? = null
    private val wsOrange = floatArrayOf(1.0f, 0.55f, 0.08f)
    private val wsBlue = floatArrayOf(0.15f, 0.55f, 1.0f)
    private val wsRing = FloatArray(Workshop.SITES.size)
    private var wsCamOn = false; private val wsCam = FloatArray(3); private val wsLook3 = FloatArray(3); private val wsVel = FloatArray(6)
    private val chaseLook = FloatArray(3); private var lastWsCamPhase = Workshop.Phase.OUTSIDE
    private val wsFreeze = FloatArray(3)
    private var wsCaptured = false; private var wsCaptureNow = false; private var wsCap: Target? = null
    private var wsHallCam = false; private var wsShiftOn = false; private var wsShiftX = 0f; private var wsShiftY = 0f
    private fun smoother(u: Float) = u * u * u * (u * (u * 6f - 15f) + 10f)
    private var lastWsPhase = Workshop.Phase.OUTSIDE
    private var wearSaveT = 0f
    /** how much of a crash the hull takes (the workshop's armour) */
    private var ownHullK = 1f
    private fun ownPhysics(): WorkshopCatalog.Physics {
        val m = BoatGarage.activeModel()
        if (!WorkshopCatalog.loaded) { val p = BoatModels.physicsOf(m); ownHullK = 1f; return WorkshopCatalog.Physics(p.topK, p.thrustK, p.turnK, 1f) }
        return WorkshopCatalog.physics(m, BoatGarage.modsOf(m.id)).also { ownHullK = it.hullK }
    }
    private fun wearEngine(dt: Float) {
        val m = BoatGarage.activeModel(); val mods = BoatGarage.modsOf(m.id)
        val rel = if (WorkshopCatalog.loaded) WorkshopCatalog.stats(m, mods).reliability else 85f
        // about 12 % an hour flat out on a healthy engine, twice that on a tired, tuned one
        BoatGarage.wear(0f, dt / 3600f * 12f * (1f + (90f - rel).coerceAtLeast(0f) / 30f))
        wearSaveT += dt; if (wearSaveT > 20f) { wearSaveT = 0f; BoatGarage.saveWear(); ownVer = -1 }
    }
    private fun workshopTick(dt: Float) {
        val ws = wsScene ?: WorkshopScene(ctx).also { wsScene = it }
        if (Workshop.phase == Workshop.Phase.OUTSIDE) {
            // stream the nearest yard in on the way there; free it once you are far from all of them
            var near: Workshop.Site? = null; var nd = Float.MAX_VALUE
            for (st in Workshop.SITES) { val d = hypot(boat.x - st.x, boat.y - st.y); if (d < nd) { nd = d; near = st } }
            if (near != null && nd < 220f) { ws.prefetch(near.id, !Settings.simple && Settings.quality >= 2); ws.upload() } else if (nd > 380f && ws.tierLoaded >= 0) ws.release()
            val can = Controls.screen == Screen.NONE && !com.blazebaal.venice.jobs.RaceRun.locked && !bigBoat && wreckT < 0f && respawnHold <= 0f && !exploded && !SelfTest.on && !Bench.active && !Dealer.scripted()
            Workshop.watch(boat.x, boat.y, boat.heading, boat.surge, can, dt)?.let { st ->
                ws.prefetch(st.id, !Settings.simple && Settings.quality >= 2); Audio.event(Audio.EV_DEPART, 0.6f)
                Workshop.damage = WorkshopCatalog.Damage(damage.hits, dentN, parts.glass || damage.glassBroken, damage.cowlLost)
                Workshop.boatLen = BoatGarage.activeModel().lengthM
            }
        } else Workshop.update(dt)
        val ph = Workshop.phase
        if (Workshop.scripted() && !Workshop.inside()) {
            // the autopilot has the helm (core/AutoPath): the real boat, on the real water, driven to the door (or out)
            boat.x = Workshop.pose[0]; boat.y = Workshop.pose[1]; boat.heading = Workshop.pose[2]
            boat.surge = Workshop.pose[3]; boat.sway = 0f; boat.yawRate = 0f
        }
        if (lastWsPhase != Workshop.Phase.OUTSIDE && ph == Workshop.Phase.OUTSIDE) {
            // the helm is yours again, under way, the camera behind (the handover already brought it there)
            boat.x = Workshop.pose[0]; boat.y = Workshop.pose[1]; boat.heading = Workshop.pose[2]; boat.surge = Workshop.pose[3]
            boat.sway = 0f; boat.yawRate = 0f; boat.resetWakeContact(); camYawOff = 0f
            Audio.menu = false; Controls.wsPreview = null; BoatGarage.saveWear()
        }
        lastWsPhase = ph
        if (Workshop.mendRequest) { Workshop.mendRequest = false; restoreBoat(); Workshop.damage = WorkshopCatalog.Damage(0, 0, false, false) }
        if (Workshop.scripted()) ws.upload()
        if (Workshop.inside()) { if (Controls.screen != Screen.WORKSHOP) Controls.screen = Screen.WORKSHOP }
        else if (Controls.screen == Screen.WORKSHOP) Controls.screen = Screen.NONE
    }
    // ---- inside a police station (jobs/StationVisit, render/StationRoom, render/StationPeople): a place of its own, like a workshop's hall
    private var rooms: StationRoomScene? = null; private var roomFolk: StationPeople? = null; private var roomShot = arrayOfNulls<Target>(com.blazebaal.venice.core.StationPlan.VIEWS); private val roomF = StationRoomScene.Frame(); private var roomNo = -1; private var roomDayT = 0f; private var roomWall: StationScreens? = null
    private fun stationTick(dt: Float) {
        try {
            StationVisit.request?.let { r -> if (!StationVisit.on) { StationVisit.request = null; if (com.blazebaal.venice.jobs.PoliceRun.on && com.blazebaal.venice.jobs.PoliceRun.mission == null) com.blazebaal.venice.jobs.PoliceRun.testMission(r.first, world, r.second, r.third) } }
            if (!StationVisit.on) { roomNo = -1; roomWall?.let { it.stop(); roomWall = null }
                if (Controls.screen == Screen.STATION) Controls.screen = Screen.NONE
                if (Controls.screen == Screen.NONE) { StationVisit.wantTest?.let { StationVisit.wantTest = null; StationVisit.enter(it) }; if (StationVisit.wantIn) { StationVisit.wantIn = false; StationVisit.offer?.let { StationVisit.enter(it) } }; if (StationVisit.wantBack && ready && respawnHold <= 0f) { StationVisit.wantBack = false; StationVisit.resume(ctx) } }
                com.blazebaal.venice.jobs.Cases.watch(com.blazebaal.venice.jobs.PoliceRun.on, ctx); com.blazebaal.venice.core.Telelaser.quick = com.blazebaal.venice.jobs.Cases.scan
                StationVisit.tick(dt, false, null, 1f - DayCycle.night, ctx); StationVisit.watch(boat, Controls.screen == Screen.NONE && ready && wreckT < 0f && respawnHold <= 0f && !Dealer.scripted() && !Workshop.scripted() && !Fuel.Stop.scripted())
                // near enough to go in: the rooms are read; well away: given back
                val s = com.blazebaal.venice.core.Station.nearest(boat.x, boat.y); val d = hypot(s.x - boat.x, s.y - boat.y); if (d < 45f && StationVisit.offer != null) (rooms ?: StationRoomScene(ctx).also { it.fine = !Settings.simple && Settings.quality > Settings.BALANCED && !lowRamDevice; rooms = it }).prefetch(if (s === com.blazebaal.venice.core.Station.HQ) "hq" else "sl", !Settings.simple)
                else if (d > 260f && rooms != null) { rooms?.release(); rooms = null; roomFolk?.release(); roomFolk = null; roomShot.forEach { it?.release() }; roomShot.fill(null) }
                return
            }
            if (Controls.screen != Screen.STATION && Controls.screen != Screen.ARMORY) Controls.screen = Screen.STATION
            val r = rooms ?: StationRoomScene(ctx).also { it.fine = !Settings.simple && Settings.quality > Settings.BALANCED && !lowRamDevice; rooms = it }; if (r.plan?.id != StationVisit.id) { r.prefetch(StationVisit.id, !Settings.simple); r.upload() }
            roomDayT -= dt; if (roomDayT <= 0f) { roomDayT = 2f; DayCycle.update(GameState.hourOverride) }
            StationVisit.tick(dt, r.plan?.id == StationVisit.id, r.plan, 1f - DayCycle.night, ctx)
            r.have = com.blazebaal.venice.jobs.StationDeeds::have; r.swing = com.blazebaal.venice.jobs.StationDeeds::swing
            if (StationVisit.inside) { r.spin = (r.spin + dt) % 1000f; com.blazebaal.venice.jobs.StationWatch.tick(dt, world, boat.x, boat.y) { who, text, _ -> StationVisit.hear(who, text) }
                // the walls of screens are painted only while one could see them
                val at = StationVisit.you.room?.name; if (at == "operativa" || at == "hall") (roomWall ?: StationScreens(ctx, StationVisit.feed, StationVisit.id != "hq").also { roomWall = it }).let { it.start(); it.give(r) } else roomWall?.stop()
                val f = roomFolk ?: StationPeople(ctx).also { roomFolk = it }; f.month = java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) + 1; f.cat.simple = Settings.simple || Settings.quality <= Settings.PERFORMANCE; f.myLook = Settings.character.ifEmpty { com.blazebaal.venice.core.Look(preset = "mhp_ada").encode() }; StationVisit.crew?.let { f.update(it, dt) }; f.mates(StationVisit.mates.all, dt) { com.blazebaal.venice.jobs.NetTie.look(it) }; if (r.plan?.id == StationVisit.id) r.plan?.let { p -> StationVisit.catLife = f.cat.life; f.pet(p, StationVisit.you, dt) }; Audio.menu = false; Audio.paused = false }
        } catch (e: Throwable) { StationVisit.fault(e) }
    }
    // ---- the real city outside the windows: drawn from where your look crosses the pane, about twenty times a second, only while a window is in sight
    /** what is drawn this frame: x y z in the plan's frame, yaw, pitch, the lens (degrees high), which side */ private var outLook: FloatArray? = null
    /** the pane it is seen through, a plane of the world: what is this side of it (the house itself) isn't drawn; and the picture's matrix without that, for the sky */ private var outPane: FloatArray? = null; private var skyVP: FloatArray? = null
    private var lookT = 0f; private var lookTurn = 0; private var lookDone = 0; private var roomCityDt = 0f
    private fun stationLook(dt: Float) {
        outLook = null; outPane = null; skyVP = null
        if (!StationVisit.on) { lookDone = 0; roomCityDt = 0f
            if (StationVisit.black() > 0f) { if (streamer.hold == null || hypot(streamer.hold!![0] - boat.x, streamer.hold!![1] - boat.y) > 30f) streamer.hold = floatArrayOf(boat.x, boat.y); StationVisit.cityUp = streamer.holdReady() }; return }
        val r = rooms ?: return; val p = r.plan ?: return
        if (StationVisit.shooting) {
            // black: first the streets round the station, then a look out of every side
            val o = p.outlooks[0] ?: return; if (streamer.hold == null || abs(streamer.hold!![0] - o.p[3]) > 1f) { streamer.hold = floatArrayOf(o.p[3], o.p[4]); lookDone = 0 }
            val n = p.outlooks.indices.firstOrNull { p.outlooks[it] != null && lookDone and (1 shl it) == 0 && p.windows.any { w -> w.view == it } }
            if (n == null) { StationVisit.seen = true; return }; val w = p.windows.first { it.view == n }; val q = p.roomOf(w); val at = floatArrayOf(q.cx, q.cy, q.z + 1.6f); val a = atan2((w.p[1] + w.p[7]) / 2f - at[1], (w.p[0] + w.p[6]) / 2f - at[0]); outPane = p.outlooks[n]!!.plane(r.paneOf(w, at)); val up = n == 2
            outLook = floatArrayOf(at[0], at[1], at[2], a, if (up) 1.1f else 0f, 72f, n.toFloat()); if (!streamer.holdReady()) lookHold = true else lookHold = false; return
        }
        if (!StationVisit.inside) return
        roomCityDt = min(0.2f, roomCityDt + dt); lookT -= dt; if (lookT > 0f) return
        val y = StationVisit.you; val e = floatArrayOf(y.x, y.y, y.eye); val l = p.outOf(y.room, e, y.yaw, y.pitch); if (l.isEmpty()) return
        lookT = 0.045f; val w = l[(lookTurn++) % min(2, l.size)].first; val at = e; outPane = p.outlooks[w.view]!!.plane(r.paneOf(w, e)); outLook = floatArrayOf(at[0], at[1], at[2], y.yaw, y.pitch, 74f, w.view.toFloat())
    }
    private var lookHold = false
    // ---- the city's cameras (render/CityCams): in a frame of theirs the city is drawn from one of them, small, with its own chunks, instead of from a window
    private var cams: CityCams? = null; private var camsBroken = false; /** which one this frame, -1: none */ private var camShot = -1; private var camPose = FloatArray(6); private var camLow: Target? = null; private var camOff = 0f; private var camLast = false
    private var keptScene: Target? = null; private var keptRefl: Target? = null; private var keptLow: Target? = null; private var keptCity: TileStreamer? = null; private var keptDist = 0f; private var camNs = 0L
    /** their page is open: they are the whole screen, the room isn't drawn */ private fun camPage() = cams != null && StationVisit.inside && (StationVisit.card == StationVisit.Card.SCREEN && StationVisit.wall == 1 || StationVisit.card == StationVisit.Card.DUTY && CityCams.pick == 6)
    private fun camTick(dt: Float, rawDt: Float) {
        camShot = -1; val p = rooms?.plan; val y = StationVisit.you; val s = p?.spots?.firstOrNull { it.kind == "cams" }; val room = s?.let { p.roomAt(it.x, it.y, 0.5f) }
        // one could see the screens: in their room, or in one that opens onto it, and looking that way
        val near = StationVisit.inside && !camsBroken && s != null && room != null && p.sees(y.room, room); val want = near && (camPage() || run { val dx = s!!.x - y.x; val dy = s.y - y.y; val d = hypot(dx, dy); d < 3f || (dx * cos(y.yaw) + dy * sin(y.yaw)) / d > 0.55f })
        if (!near) { camOff += dt; if (cams != null && (camOff > 12f || !StationVisit.on)) { cams?.release(); cams = null; camLow?.release(); camLow = null; rooms?.live(3, 0) }; return }; camOff = 0f
        val c = cams ?: CityCams(world, streamer.cache, Settings.simple || Settings.quality <= Settings.PERFORMANCE, lowRamDevice).also { cams = it }
        c.city.uploadBudgetNs = 2_500_000L; c.city.keepFirst = if (CityCams.pick == 6) 0 else if (CityCams.pick >= 0) CityCams.pick else c.laid; c.city.updateKept(2); roomWall?.ink { b, big -> c.writing(b); c.laid = big }
        // the windows and the cameras take turns: on a slow phone every frame could be a window's
        if (camPage()) { outLook = null; outPane = null; skyVP = null }
        if (outLook == null || camLast) camShot = c.next(dt, want, rawDt, 1f / max(20, com.blazebaal.venice.Thermal.fps())); if (camShot >= 0) { c.pose(camShot, remotes).copyInto(camPose); outLook = null; outPane = null; skyVP = null }; camLast = outLook != null
        if (want && !camPage()) rooms?.live(3, c.wallTex(DayCycle.night)); resetState()
    }
    private fun camBegin() {
        val c = cams!!; camNs = System.nanoTime(); keptScene = scene; keptRefl = refl; keptLow = reflLow; keptCity = streamer; keptDist = drawDist; val hdr = scene!!.isHdr
        scene = c.scene(hdr); refl = if (Settings.simple) null else c.mirror(hdr); reflLow = camLow; streamer = c.city; drawDist = CityCams.RANGE; reflValid = false; camX = camPose[0]; camY = camPose[1]; camZ = camPose[2]; CityCams.fake?.let { remotes.clear(); remotes.addAll(it) }; resetState()
    }
    private fun camTook(vp: FloatArray, sc: Target) {
        val c = cams!!; val n = net?.names; c.look(camShot, vp, (if (net?.online == true || CityCams.fake != null) remotes else emptyList()) + camBoats()) { id -> if (id >= CityCams.NPC) "SEGNALATA" else n?.get(id) ?: "Giocatore" }
        c.took(camShot, sc, (if (sc.isHdr) 0.85f else 0.80f / lowK()) * nightExposure, DayCycle.night); CityCams.costMs += ((System.nanoTime() - camNs) / 1e6f - CityCams.costMs) * 0.1f; camEnd()
    }
    /** the traffic's boats near this camera, the nearest eight: they can be tapped, and are looked for (jobs/Duty) */
    private fun camBoats(): List<Pair<Int, FloatArray>> {
        if (!com.blazebaal.venice.jobs.Duty.on) return emptyList(); val vs = moored?.catalog?.variants ?: return emptyList(); val cx = camPose[0]; val cy = camPose[1]; val a = camPose[3]; val l = ArrayList<Pair<Int, FloatArray>>(); val now = System.currentTimeMillis()
        for (i in npcPoses.indices) { val p = npcPoses[i]; if (npcIds[i] >= 900000) continue; val dx = p[0] - cx; val dy = p[1] - cy; val d = hypot(dx, dy); if (d > 190f || (dx * cos(a) + dy * sin(a)) < d * 0.82f) continue; l.add((CityCams.NPC + npcIds[i]) to floatArrayOf(p[0], p[1], 0.1f, p[2], 0f, 0f, p[4], 0f, 0f, 0f)) }
        l.sortBy { hypot(it.second[0] - cx, it.second[1] - cy) }; val near = l.take(8); val shot = camShot
        if (shot in 0..5) CityCams.passing = CityCams.passing.filter { it.cam != shot && now - it.at < 25000L } + near.filter { hypot(it.second[0] - cx, it.second[1] - cy) < 130f }.map { q -> val i = npcIds.indexOf(q.first - CityCams.NPC); CityCams.Pass(q.first - CityCams.NPC, com.blazebaal.venice.core.BoatTypes.of(vs[npcPoses[i][3].toInt()].base), shot, now) }
        return near
    }
    private fun camEnd() {
        val k = keptCity ?: return; camLow = reflLow; scene = keptScene; refl = keptRefl; reflLow = keptLow; streamer = k; drawDist = keptDist; keptCity = null; keptScene = null; keptRefl = null; keptLow = null; reflValid = false; previousCullYaw = Float.NaN; camShot = -1; resetState()
    }
    private fun camScreen(dt: Float) { adaptResolution(dt.coerceAtMost(0.1f)); ensureTargets(); resetState(); cams?.full(width, height, DayCycle.night, StationVisit.black()); resetState(); glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, width, height); glActiveTexture(GL_TEXTURE0) }
    private fun drawStation(dt: Float, adapt: Boolean = true) {
        if (adapt) { adaptResolution(dt.coerceAtMost(0.1f)); ensureTargets() }; resetState(); val sc = scene!!; val r = rooms!!; val f = roomF; val y = StationVisit.you; val c = StationVisit.crew
        f.eye[0] = y.x; f.eye[1] = y.y; f.eye[2] = y.eye; f.yaw = y.yaw; f.pitch = y.pitch; f.fov = 60f; f.hour = DayCycle.hour; f.seconds = (System.currentTimeMillis() / 1000L % 60L).toFloat(); f.reflect = !Settings.simple && Settings.quality >= 1
        // the sun's height drives the day in the rooms: full from 12 degrees up, gone at -7
        StationLight.day(f, StationVisit.id ?: "hq", smooth(((DayCycle.sunElev + 7f) / 19f).coerceIn(0f, 1f)), Weather.clouds(), y.room?.name, StationVisit.black() > 0.9f); for (i in roomShot.indices) r.outside[i] = roomShot[i]?.tex ?: 0
        try {
            if (c != null && c.calling != roomNo) { roomNo = c.calling; val b = android.graphics.Bitmap.createBitmap(300, 120, android.graphics.Bitmap.Config.ARGB_8888); val q = android.graphics.Canvas(b); q.drawColor(android.graphics.Color.rgb(14, 8, 8)); q.drawText("A " + "%02d".format(roomNo), 150f, 92f, android.graphics.Paint(1).apply { color = android.graphics.Color.rgb(255, 66, 40); textSize = 92f; textAlign = android.graphics.Paint.Align.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD }); r.show(1, b); b.recycle() }
            val k = if (sc.isHdr) 1f else 0.5f; f.shadows = if (c != null) roomFolk?.shadows(c) ?: emptyList() else emptyList()
            r.draw(sc, k, f) { m, e, mir -> if (!mir) try { armoryWall(m, e) } catch (t: Throwable) { android.util.Log.e("Venice", "armoury", t) }; if (c != null) roomFolk?.let { q -> q.draw(c, m, e, f, k, mir, r); if (StationVisit.mates.all.isNotEmpty() || StationVisit.heads.isNotEmpty()) q.drawMates(StationVisit.mates.all, c.plan, m, e, f, k, mir) } }
        } catch (e: Throwable) { StationVisit.fault(e); return }
        resetState(); glDisable(GL_DEPTH_TEST); val ba = bloomA!!; val bb = bloomB!!; val bloom = Settings.bloom && !Settings.simple
        if (bloom) {
            ba.bind(); brightP.use(); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, sc.tex); brightP.i("uTex", 0); glUniform2f(brightP.loc("uTexel"), 1f / sc.w, 1f / sc.h); skyTri?.draw(); blurP.use(); blurP.i("uTex", 0)
            bb.bind(); glBindTexture(GL_TEXTURE_2D, ba.tex); glUniform2f(blurP.loc("uDir"), 1.5f / ba.w, 0f); skyTri?.draw(); ba.bind(); glBindTexture(GL_TEXTURE_2D, bb.tex); glUniform2f(blurP.loc("uDir"), 0f, 1.5f / ba.h); skyTri?.draw()
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, width, height); val cp = if (Settings.simple || Settings.quality <= Settings.BALANCED) mobileComposite else compP; cp.use()
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, sc.tex); cp.i("uScene", 0); glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, ba.tex); cp.i("uBloom", 1); glUniform2f(cp.loc("uTexel"), 1f / sc.w, 1f / sc.h); cp.f("uExposure", if (sc.isHdr) 1.1f else 2.2f)
        cp.f("uSharpen", Settings.sharpen * 0.4f); cp.f("uBloomK", if (bloom) 0.35f else 0f); cp.f("uWasted", 0f); cp.f("uBlack", StationVisit.black()); skyTri?.draw(); glEnable(GL_DEPTH_TEST); glActiveTexture(GL_TEXTURE0)
    }
    /** the city as the windows see it, out of the frame just drawn for it (black on the screen): linear, brought to the rooms' exposure */
    private fun stationShot(sc: Target, expo: Float) {
        val l = outLook ?: return; val n = l[6].toInt(); val tw = 1024; val th = max(64, tw * sc.h / sc.w); val t = roomShot[n]?.takeIf { it.w == tw && it.h == th } ?: run { roomShot[n]?.release(); Target(tw, th, sc.isHdr, false).also { roomShot[n] = it } }
        t.bind(); glDisable(GL_DEPTH_TEST); copyP.use(); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, sc.tex); copyP.i("uTex", 0); val k = expo / (if (sc.isHdr) 1.1f else 2.2f); copyP.vec3("uTint", k, k, k); skyTri?.draw(); glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, width, height)
        rooms?.look(n, l, l[3], l[4], l[5], sc.w.toFloat() / sc.h); lookDone = lookDone or (1 shl n)
    }
    private fun drawWorkshop(dt: Float) {
        adaptResolution(dt.coerceAtMost(0.1f))
        ensureTargets()
        resetState()
        val sc = scene!!
        val ws = wsScene!!
        sc.bind()
        val want = Workshop.current?.id
        if (want != null && (!ws.ready || ws.siteId != want)) { ws.prefetch(want, !Settings.simple && Settings.quality >= 2); ws.upload() }
        if (!ws.ready || ws.siteId != want) { glClearColor(0f, 0f, 0f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT) }
        else try { ws.draw(dt, sc.w, sc.h, if (sc.isHdr) 1f else 0.5f, Settings.simple, Settings.quality) }
        catch (e: Throwable) { android.util.Log.e("Venice", "workshop draw", e); Workshop.exit() }
        resetState()
        glDisable(GL_DEPTH_TEST)
        val ba = bloomA!!; val bb = bloomB!!
        val bloom = Settings.bloom && !Settings.simple
        if (bloom) {
            ba.bind(); brightP.use(); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, sc.tex); brightP.i("uTex", 0)
            glUniform2f(brightP.loc("uTexel"), 1f / sc.w, 1f / sc.h); skyTri?.draw()
            blurP.use(); blurP.i("uTex", 0)
            bb.bind(); glBindTexture(GL_TEXTURE_2D, ba.tex); glUniform2f(blurP.loc("uDir"), 1.5f / ba.w, 0f); skyTri?.draw()
            ba.bind(); glBindTexture(GL_TEXTURE_2D, bb.tex); glUniform2f(blurP.loc("uDir"), 0f, 1.5f / ba.h); skyTri?.draw()
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, width, height)
        val cp = if (Settings.simple || Settings.quality <= Settings.BALANCED) mobileComposite else compP
        cp.use()
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, sc.tex); cp.i("uScene", 0)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, ba.tex); cp.i("uBloom", 1)
        glUniform2f(cp.loc("uTexel"), 1f / sc.w, 1f / sc.h); cp.f("uExposure", if (sc.isHdr) 1.1f else 2.2f)
        cp.f("uSharpen", Settings.sharpen * 0.4f); cp.f("uBloomK", if (bloom) 0.5f else 0f); cp.f("uWasted", 0f); cp.f("uBlack", Workshop.black())
        skyTri?.draw()
        glEnable(GL_DEPTH_TEST)
    }
    /** the doors of the workshops: a roll-up shutter that rises into its drum, an amber light turning while it moves */
    private var wsDoor: Mesh? = null
    private val wsM = FloatArray(16)
    private fun drawWorkshopDoors() {
        val unit = wsDoor ?: Mesh(BoatDress.Out().also { o ->
            // a unit shutter: 1 wide (y -0.5..0.5), 1 tall (z 0..1), slats; the drum on top
            for (k in 0 until 20) BoatDress.box(o, 0f, 0f, k * 0.05f + 0.025f, 0.03f, 0.5f, 0.022f, -1.55f, floatArrayOf(0.62f, 0.64f, 0.66f))
        }.result()).also { wsDoor = it }
        val lamp = wsLampMesh ?: Mesh(BoatDress.Out().also { o -> BoatDress.box(o, 0f, 0f, 0f, 0.12f, 0.12f, 0.12f, -0.5f, floatArrayOf(1f, 0.55f, 0.06f)) }.result()).also { wsLampMesh = it }
        for ((i, st) in Workshop.SITES.withIndex()) {
            if (hypot(camX - st.x, camY - st.y) > 600f) continue
            val dh = 5.4f; val dw = (st.halfW + 0.4f) * 2f
            // the shutter's motor: slow to start, quicker, slow into the stop
            val r0 = Workshop.door[i]; val open = r0 * r0 * (3f - 2f * r0)
            val h = dh * (1f - open)
            if (h > 0.05f) {
                // the curtain hangs from the drum: its bottom edge at dh * open
                Mat4.mul(Mat4.translation(st.x + st.c * 0.15f, st.y + st.s * 0.15f, dh * open), Mat4.mul(Mat4.rotZ(st.rot), Mat4.identity().also { it[0] = 1f; it[5] = dw; it[10] = h }), wsM)
                generic.mat4("uModel", wsM); unit.draw()
            }
            if (Workshop.doorMoving(i) || (Workshop.door[i] > 0.02f && Workshop.door[i] < 0.98f)) {
                val blink = if (((time * 3f) % 1f) < 0.5f) 1f else 0f
                if (blink > 0f) for (a in floatArrayOf(-1f, 1f)) {
                    Mat4.mul(Mat4.translation(st.wx(-0.3f, a * (st.halfW + 0.9f)), st.wy(-0.3f, a * (st.halfW + 0.9f)), dh + 0.35f), Mat4.identity(), wsM)
                    generic.mat4("uModel", wsM); lamp.draw()
                }
            }
        }
    }
    private var wsLampMesh: Mesh? = null
    private val wsHall = FloatArray(16)
    /** the workshop whose hall is drawn: the one you are in, or the nearest with its shutter up and you close by */
    private fun hallSite(): Workshop.Site? {
        Workshop.current?.let { if (Workshop.scripted()) return it }
        for ((i, st) in Workshop.SITES.withIndex()) if (Workshop.door[i] > 0.01f && hypot(camX - st.x, camY - st.y) < 140f) return st
        return null
    }
    private val dlHall = FloatArray(16)
    private var lastDt = 0.016f
    /** the dealer's showroom out on the lagoon, in the city's pass (only while you are in it) */
    private fun drawDealerHall(vp: FloatArray, reflection: Boolean) {
        if (!Dealer.inside()) return
        val ds = dealerScene ?: return
        if (!ds.ready) return
        ds.toWorld(dlHall)
        val dx = camX - Dealer.ABS_X; val dy = camY - Dealer.ABS_Y; val c = cos(Dealer.ABS_ROT); val sn = sin(Dealer.ABS_ROT)
        try { ds.drawInWorld(vp, dlHall, dx * c + dy * sn, -dx * sn + dy * c, camZ, if (scene?.isHdr == true) 1f else 0.5f, Settings.simple || reflection, Settings.quality, if (reflection) 0f else lastDt) }
        catch (e: Throwable) { android.util.Log.e("Venice", "dealer hall", e) }
        generic.use()
    }
    /** the hall inside the building, in the city's pass: the same light, fog and water round it */
    private fun drawWorkshopHall(vp: FloatArray, reflection: Boolean) {
        val ws = wsScene ?: return
        val st = hallSite() ?: return
        if (!ws.ready || ws.siteId != st.id) return
        ws.hallToWorld(st, wsHall)
        // the camera in the hall's frame (a rotation about z and a shift: its inverse by hand)
        val dx = camX - wsHall[12]; val dy = camY - wsHall[13]; val c = wsHall[0]; val sn = wsHall[1]
        val lc = floatArrayOf(dx * c + dy * sn, -dx * sn + dy * c, camZ)
        val inThis = Workshop.scripted() && Workshop.current === st
        val bx = if (inThis) st.depthOf(boat.x, boat.y) + Workshop.inDoorX else Workshop.inBerthX
        val bz = if (inThis) Workshop.lift else 0f
        try { ws.drawInWorld(vp, wsHall, lc[0], lc[1], lc[2], bx, bz, if (scene?.isHdr == true) 1f else 0.5f, Settings.simple || reflection, Settings.quality) }
        catch (e: Throwable) { android.util.Log.e("Venice", "workshop hall", e) }
        generic.use()
    }

    /** the workshop's work on the boat you drive, seen in the city (render/BoatLook) */
    private val ownLook = BoatLook()
    private var ownLabelsVer = -1
    @Volatile private var starterOwn: com.blazebaal.venice.core.BoatDress.Shape? = null; @Volatile private var starterOwnAsked = false
    private fun ownLookUpdate() {
        val m = BoatGarage.activeModel()
        // in the workshop's menu the boat wears what you are looking at (the preview), on the real boat in the hall
        val mods = (if (Workshop.menuOpen()) Controls.wsPreview else null) ?: BoatGarage.modsOf(m.id)
        if (!WorkshopCatalog.loaded) return
        if (taxiMode) return
        val data = ownHull?.data; val own = starterOwn
        // (inflating the 9 MB of it here held the first frames up)
        if (data == null && own == null && !starterOwnAsked) { starterOwnAsked = true; lmPool.execute { try { readMeshFloats(ctx, "boat.mesh")?.let { d -> stretchStarterCopy(d); starterOwn = com.blazebaal.venice.core.BoatDress.Shape(d, Boat.SCALE) } } catch (_: OutOfMemoryError) { starterOwnAsked = false } } }
        if (data != null) ownLook.update(m.id, mods, data, 1f, Controls.lightsOn || Workshop.inside()) else if (own != null) ownLook.update(m.id, mods, own, Controls.lightsOn || Workshop.inside())
    }
    private fun stretchStarterCopy(d: FloatArray) {
        var i = 0
        while (i + 12 <= d.size) {
            val x = d[i]; val y = d[i + 1]
            val engine = x < 0.02f && (abs(y) < 0.24f || (x < -0.02f && abs(y) < 0.36f))
            if (engine) { d[i] = -0.08f + (x + 0.08f) * Boat.EK; d[i + 1] = y * Boat.EK; d[i + 2] = 0.55f + (d[i + 2] - 0.55f) * Boat.EK }
            else { if (x > 0f) d[i] = x * Boat.KX; d[i + 1] = y * Boat.KY }
            i += 12
        }
    }
    private fun ownRecolor(p: Program, on: Boolean) {
        if (p !== generic) return
        val r = ownLook.recolor
        if (on && r.n > 0) { p.f("uPaintOn", 1f); p.f("uRecolor", 1f); glUniform4fv(p.loc("uRecolorFrom"), 6, r.from, 0); glUniform4fv(p.loc("uPaint"), 6, r.to, 0) }
        else { p.f("uPaintOn", 0f); p.f("uRecolor", 0f) }
    }
    /** the starter with a workshop engine: its own outboard cut away, the new one(s) on the transom */
    private fun starterSwapped() = !bigBoat && BoatGarage.active == "starter" && WorkshopCatalog.loaded &&
        (BoatGarage.modsOf().engine != "stock" || BoatGarage.modsOf().level("power_lift") > 0)
    private fun drawStarterExtras(p: Program, bm: FloatArray) {
        if (p !== generic || taxiMode) return
        ownLook.tabPort = boat.tab[0]; ownLook.tabStar = boat.tab[2]
        if (starterSwapped()) ownLook.let { lk ->
            outboardTick()
            ownOutboard?.let { ob ->
                val n = lk.engineCount; val k = lk.engineScale() / Boat.SCALE
                val sc = Mat4.identity().also { it[0] = k; it[5] = k; it[10] = k }
                val ys = if (n > 1) floatArrayOf(-0.42f, 0.42f) else floatArrayOf(0f)
                p.f("uPaintOn", if (lk.cowlN > 0) 1f else 0f); p.f("uRecolor", if (lk.cowlN > 0) 1f else 0f)
                glUniform4fv(p.loc("uRecolorFrom"), 6, lk.cowlFrom, 0); glUniform4fv(p.loc("uPaint"), 6, lk.cowlTo, 0)
                for (y in ys) { Mat4.mul(bm, Mat4.mul(Mat4.translation(0.02f, y, 0.55f + boat.jack * 0.14f / Boat.SCALE), Mat4.mul(sc, trimTilt())), ownE); drawOutboard(p, ob, ownE); lk.drawLabel(p, ownE, 6) }
                p.f("uPaintOn", 0f); p.f("uRecolor", 0f)
            }
        }
        ownLook.drawExtras(p, bm, 6)
        p.mat4("uModel", bm)
    }

    /** an outboard of the boat you drive, its modelled prop blades cut away and a prop that turns drawn in their place:
     *  with the throttle, the other way astern, still when the engine is off - and plain to see spinning in the air when
     *  the power lift has it out of the water */
    private var propMesh: Mesh? = null
    /** the trim on any outboard (a workshop engine, a bought boat's): the motor swings about its tilt tube at the
     *  bracket's top (outboard units: x 0.08, z 0.45), the same angle as the starter's own motor (render: uTilt) */
    private val tiltBuf = FloatArray(16)
    private fun trimTilt(): FloatArray {
        val a = if (taxiMode) 0f else boat.leg; return tiltOf(a, ownYaw()) }
    /** your motor's steering, as the wheel is turned */ private fun ownYaw() = -(wheelAng / 1.7f).coerceIn(-1f, 1f) * Outboard.STEER
    private fun tiltOf(a: Float, yaw: Float): FloatArray {
        val c = cos(a); val sn = sin(a); val px = 0.08f; val pz = 0.45f
        val m = tiltBuf; m.fill(0f); m[0] = c; m[2] = -sn; m[5] = 1f; m[8] = sn; m[10] = c; m[15] = 1f
        // about the pivot: x' = px + (x-px) c + (z-pz) s, z' = pz - (x-px) s + (z-pz) c
        m[12] = px - px * c - pz * sn; m[14] = pz + px * sn - pz * c
        if (yaw == 0f) return m
        val cy = cos(yaw); val sy = sin(yaw); val r = Mat4.identity(); r[0] = cy; r[1] = sy; r[4] = -sy; r[5] = cy; r[12] = 0.02f - 0.02f * cy; r[13] = -0.02f * sy
        return Mat4.mul(m, r)
    }
    /** where the prop's hub is in the world this frame (the water shows it through, render: uPropC) */
    private val propHub = FloatArray(4)
    private val propM = FloatArray(16); private val propInv = FloatArray(16)
    private fun drawOutboard(p: Program, ob: Mesh, m: FloatArray) {
        val turning = p === generic
        if (turning) { Mat4.invert(m)?.copyInto(propInv); p.mat4("uCutInv", propInv); p.f("uCut", 3f) }
        p.mat4("uModel", m); ob.draw()
        if (!turning) return
        p.f("uCut", 0f)
        val pm = propMesh ?: Mesh(BoatDress.Out().also { o ->
            BoatDress.rod(o, -0.66f, 0f, 0f, -0.8f, 0f, 0f, 0.05f, -1.8f, floatArrayOf(0.55f, 0.56f, 0.58f), 10)
            for (k in 0 until 3) {
                val a = k * 2f * PI.toFloat() / 3f
                fun pt(r: Float, da: Float, x: Float) = floatArrayOf(x, cos(a + da) * r, sin(a + da) * r)
                // a blade: wide at mid-span, twisted (its leading edge forward)
                val q = arrayOf(pt(0.045f, -0.32f, -0.70f), pt(0.17f, -0.22f, -0.68f), pt(0.17f, 0.28f, -0.76f), pt(0.045f, 0.36f, -0.75f))
                BoatDress.quad(o, q, floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f), -1.85f, floatArrayOf(0.6f, 0.62f, 0.64f))
                BoatDress.quad(o, arrayOf(q[3], q[2], q[1], q[0]), floatArrayOf(-1f, 0f, 0f), floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f), -1.85f, floatArrayOf(0.6f, 0.62f, 0.64f))
            }
        }.result()).also { propMesh = it }
        // about the hub's axis (along x at y 0, z -0.69 in the outboard's units)
        val r = Mat4.identity(); val ca = cos(boat.propAngle); val sa = sin(boat.propAngle)
        r[5] = ca; r[6] = sa; r[9] = -sa; r[10] = ca
        Mat4.mul(m, Mat4.mul(Mat4.translation(0f, 0f, -0.69f), r), propM)
        p.mat4("uModel", propM); pm.draw()
        // the hub (x -0.73 along the axis): its world position, for the clear water round it
        propHub[0] = propM[0] * -0.73f + propM[12]; propHub[1] = propM[1] * -0.73f + propM[13]; propHub[2] = propM[2] * -0.73f + propM[14]; propHub[3] = 1f
        p.mat4("uModel", m)
    }

    /** the boat you drive when it isn't the starter: its hull from the catalogue with its outboard(s) */
    private var ownHull: HullModel? = null; private var ownVer = -1
    @Volatile private var ownPending: HullModel? = null
    private var ownOutboard: Mesh? = null; private var ownOutboardTried = false
    private val ownM = FloatArray(16); private val ownE = FloatArray(16)
    private fun ownTick() {
        if (BoatGarage.version + BoatGarage.modsVersion * 7919 != ownVer) {
            ownVer = BoatGarage.version + BoatGarage.modsVersion * 7919
            val m = BoatGarage.activeModel()
            val ph = ownPhysics()
            boat.topK = ph.topK; boat.thrustK = ph.thrustK; boat.turnK = ph.turnK
            if (m.id == "starter") { ownHull?.release(); ownHull = null; ownPending = null }
            else if (ownHull?.id != m.mesh) {
                val want = m.mesh
                val wantId = m.id
                Thread { HullModel.load(ctx, want)?.let { stripRim(it, wantId) }?.let { MeshIndex.prepare(it.data); MeshIndex.prepare(it.glass); if (BoatGarage.activeModel().mesh == want) ownPending = it } }.apply { name = "own-boat" }.start()
            }
        }
        val sv = svc
        if (taxiTuned && !taxiMode) { taxiTuned = false; boat.topK = 1f; boat.thrustK = 1f; boat.turnK = 1f }
        if (sv != null) {
            // the job's boat: its speed is its tuning (assets/jobs/jobs.txt), and a load makes it slow to start, stop and turn
            val lv = com.blazebaal.venice.jobs.JobBook.ALL.firstOrNull { it.id == sv.job }?.let { com.blazebaal.venice.jobs.JobBook.lv(it, 0) } ?: 0
            val load = com.blazebaal.venice.jobs.CargoRun.loadK()
            boat.topK = sv.topK(lv) * (1f - 0.28f * load); boat.thrustK = sv.thrustK(lv); boat.turnK = sv.turn * (1f - 0.12f * load)
        }
        // the taxi's engine is tuned to the speed that has been paid for: it runs out of push there, nothing holds it back
        else if (taxiMode) { taxiTuned = true; boat.topK = Jobs.topSpeedKmh() / 3.6f / Boat.TOP_SPEED; boat.thrustK = 0.8f; boat.turnK = 1f }
        else if (!bigBoat && boat.topK == 1f && boat.thrustK == 1f && (ownHull != null || !BoatGarage.modsOf().isStock())) { val ph = ownPhysics(); boat.topK = ph.topK; boat.thrustK = ph.thrustK; boat.turnK = ph.turnK }
        ownPending?.let { p -> ownPending = null; ownHull?.release(); p.upload(); ownHull = p }
        ownLookUpdate()
        if (ownHull != null) outboardTick()
    }
    /** the outboard for the transom: decoded and welded on the loader thread, uploaded here once ready */
    @Volatile private var ownOutboardData: FloatArray? = null
    private fun outboardTick() {
        if (ownOutboard != null) return
        val d = ownOutboardData
        if (d != null) { ownOutboardData = null; ownOutboard = Mesh(d) }
        else if (!ownOutboardTried) { ownOutboardTried = true; lmPool.execute { try { ownOutboardData = readMeshFloats(ctx, "dealer/outboard.mesh")?.also { MeshIndex.prepare(it) } } catch (_: OutOfMemoryError) { ownOutboardTried = false } } }
    }
    /** draws the bought boat with program [p] in the starter's frame [bm] (its matrix re-made for the real hull) */
    private fun drawOwn(p: Program, bm: FloatArray) {
        val h = ownHull ?: return
        // bm = T R S(SCALE) T(-MESH_CX): the hull wants T R T(-centre), so bm * T(MESH_CX) S(1/SCALE) T(-centre)
        val k = 1f / Boat.SCALE
        val c = Mat4.identity(); c[0] = k; c[5] = k; c[10] = k; c[12] = Boat.MESH_CX - h.centre * k
        Mat4.mul(bm, c, ownM)
        p.mat4("uModel", ownM)
        if (p === generic) glUniform4f(generic.loc("uTilt"), 0f, 0f, 0f, 0f)
        // the workshop's repaint, its fittings and decals, its engine (render/BoatLook)
        ownRecolor(p, !bigBoat)
        h.mesh?.draw()
        ownRecolor(p, false)
        ownLook.tabPort = boat.tab[0]; ownLook.tabStar = boat.tab[2]
        if (p === generic && !bigBoat) ownLook.drawExtras(p, ownM, 6)
        p.mat4("uModel", ownM)
        if (!(WorkshopCatalog.loaded && ownLook.inboard && !bigBoat)) ownOutboard?.let { ob ->
            val am = BoatGarage.activeModel()
            val swapped = WorkshopCatalog.loaded && !bigBoat && BoatGarage.modsOf(am.id).engine != "stock"
            val n = if (swapped) ownLook.engineCount else am.engines
            val e = h.engines(n)
            val k = if (swapped) ownLook.engineScale() else h.engineScale(am.maxHp / max(1, am.engines))
            val sc = Mat4.identity().also { it[0] = k; it[5] = k; it[10] = k }
            if (swapped && p === generic && ownLook.cowlN > 0) { p.f("uPaintOn", 1f); p.f("uRecolor", 1f); glUniform4fv(p.loc("uRecolorFrom"), 6, ownLook.cowlFrom, 0); glUniform4fv(p.loc("uPaint"), 6, ownLook.cowlTo, 0) }
            var i = 0
            while (i < e.size) { Mat4.mul(ownM, Mat4.mul(Mat4.translation(e[i], e[i + 1], e[i + 2] + boat.jack * 0.14f), Mat4.mul(sc, trimTilt())), ownE); drawOutboard(p, ob, ownE); if (swapped && p === generic) ownLook.drawLabel(p, ownE, 6); i += 3 }
            if (p === generic) { p.f("uPaintOn", 0f); p.f("uRecolor", 0f) }
        }
        h.glassMesh?.let { g -> p.mat4("uModel", ownM); g.draw() }
        p.mat4("uModel", bm)
    }

    private val transforms = Mat4.HullTransform()
    private val sceneView = FloatArray(16)
    private val sceneProjection = FloatArray(16)
    private val sceneVP = FloatArray(16)
    private val playerFrame = FloatArray(16)
    private val playerHull = FloatArray(16)
    private fun boatModel(out:FloatArray=FloatArray(16)): FloatArray {
        // flat out the bow rides high, ~15 deg in all: the physics gives the planing attitude (~5 deg) and this adds
        // the rest about the transom (the stern stays in the water, the bow climbs), from 75 % of top speed up
        val f = (abs(boat.surge) / Boat.TOP_SPEED).coerceIn(0f, 1f)
        val extra = 0.17f * smoothstep(0.75f, 1f, f) * (1f - 0.5f * boat.porpoise)
        visPitch += (extra - visPitch) * 0.08f
        return transforms.set(boat.x,boat.y,boat.z+boat.porpZ,boat.heading,-(boat.pitch+boat.porpPitch),
            boat.roll,Boat.SCALE,Boat.MESH_CX,out,-Boat.HALF_LEN*0.85f,-visPitch)
    }
    private var visPitch = 0f
    private var lastSplash = 0f
    /** the boat's frame in the world (metres, x to the bow), as boatModel() places the hull, without its mesh scale */
    private fun boatFrame() = transforms.set(boat.x,boat.y,boat.z+boat.porpZ,boat.heading,
        -(boat.pitch+boat.porpPitch),boat.roll,1f,0f,playerFrame,-Boat.HALF_LEN*0.85f,-visPitch)

    // ---- the taxi shift (core/TaxiShift is the logic; here: the calls of the world, the boat taken over while mooring,
    // the beacon, the people and the visible upgrades)
    private var shift: TaxiShift? = null
    private val beacon = Beacon()
    private val INTRO_S = 4.2f
    private val passengers by lazy { Passengers(ctx) }
    /** the police job's boat, suspect, officer and lights (render/PoliceScene) */
    private val police = PoliceScene(ctx); private val station = StationScene(ctx); private val fuelBoats = FuelBoatScene(ctx)
    /** a fault in the police's picture ends the shift and leaves GL as the next pass expects it: it never closes the game */
    private var stationBad = false
    // ---- the events' people on the quays (jobs/SceneRun, render/SceneArt)
    private val scenes by lazy { SceneArt(ctx) }; private var sceneBad = false
    private inline fun sceneSafe(what: String, f: () -> Unit) { if (!sceneBad) try { f() } catch (e: Throwable) { android.util.Log.e("Venice", "scene $what", e); SelfTest.fault("scene $what: ${e.javaClass.simpleName} ${e.message}"); sceneBad = true; resetState(); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glActiveTexture(GL_TEXTURE0) } }
    private val sceneP = Array(4) { FloatArray(6) }; private val sceneSize = Array(4) { FloatArray(2) }
    private val replayP = Array(6) { FloatArray(6 + NpcBoats.RIDER_F) }
    /** the boats the events are about, tied up where they are; those of a chase shown again */
    private fun scenePoses(poses: MutableList<FloatArray>, ids: MutableList<Int>, sizes: MutableList<FloatArray>) {
        val vs = moored?.catalog?.variants ?: return; var k = 0
        if (camShot >= 0) for ((i, b) in com.blazebaal.venice.jobs.Replay.boats.take(replayP.size).withIndex()) { val pol = b[4] == 0f; if (patrolV == -2) patrolV = vs.indexOfFirst { it.model.endsWith("polizia_locale") }; val n = bigV.getOrPut("barchino") { vs.withIndex().filter { it.value.base == "barchino" && it.value.propulsion != "row" && !it.value.covered }.map { it.index } }; val vi = if (pol) patrolV else n.firstOrNull() ?: -1; if (vi < 0) continue
            val p = replayP[i]; patrolP[0].copyInto(p); p[0] = b[0]; p[1] = b[1]; p[2] = b[2]; p[3] = vi.toFloat(); p[4] = b[3]; p[5] = 1f; p[6] = 1f; p[7] = 0.2f; p[8] = -0.4f; p[9] = 0.45f; p[10] = 0f; p[11] = (if (pol) 0x2C4A86 else 0x101114).toFloat(); p[12] = 0x20242E.toFloat(); p[13] = 0xC68F6E.toFloat(); p[14] = 0x2A211C.toFloat(); poses.add(p); ids.add(990070 + i); sizes.add(patrolSize) }
        for (q in com.blazebaal.venice.jobs.SceneRun.all) { val b = q.e.boat ?: continue; if (k >= sceneP.size || hypot(b[0] - camX, b[1] - camY) > 400f) continue; val base = q.e.kind.boat.ifEmpty { "topa" }
            val n = bigV.getOrPut(base) { vs.withIndex().filter { it.value.base == base && it.value.propulsion != "row" && !it.value.covered && "polizia" !in it.value.model }.map { it.index }.ifEmpty { listOf(vs.indexOfFirst { it.base == "barchino" }) } }; val vi = n[((q.e.seed and 0xffff) % n.size).toInt()]; if (vi < 0) continue
            val p = sceneP[k]; val w = vs[vi]; p[0] = b[0]; p[1] = b[1]; p[2] = b[2]; p[3] = vi.toFloat(); p[4] = 0f; p[5] = 0f; sceneSize[k][0] = w.len / 2f; sceneSize[k][1] = w.beam; poses.add(p); ids.add(990060 + k); sizes.add(sceneSize[k]); k++ }
    }
    private inline fun stationSafe(what: String, f: () -> Unit) { if (!stationBad) try { f() } catch (e: Throwable) { android.util.Log.e("Venice", "station $what", e); SelfTest.fault("station $what: ${e.javaClass.simpleName} ${e.message}"); stationBad = true; resetState(); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glBindVertexArray(0) } }
    private inline fun policeSafe(what: String, f: () -> Unit) {
        try { f() } catch (e: Throwable) {
            android.util.Log.e("Venice", "police $what", e); SelfTest.fault("police $what: ${e.javaClass.simpleName} ${e.message}")
            resetState(); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glBindVertexArray(0)
            if (police.on) try { jobFault() } catch (q: Throwable) { com.blazebaal.venice.jobs.PoliceRun.stop(); svc = null; damage = ownDamage }
        }
    }
    private val seenFn: (Float, Float, Float) -> Boolean = { x, y, r -> sphereVisible(x, y, 1.5f, r) }
    private val taxiYellow = floatArrayOf(1.0f, 0.62f, 0.05f)
    private var taxiWpFor: CallPoint? = null; private var taxiWpPhase = TaxiShift.Phase.OFF
    private val taxiMode get() = shift?.on == true
    /** the job's own vessel you are driving (police, ambulance, cargo barge, gondola: core/JobRules), null in your boat */
    private var svc: JobRules.BoatRule? = null
    private val bigBoat get() = taxiMode || svc != null
    private var taxiGlass: Mesh? = null
    private var firstCall: java.util.concurrent.Future<CallPoint?>? = null
    private var shiftX = 0f; private var shiftY = 0f

    /** only the points a boat can really lie at (not in a landmark, behind a walkway or in a corner) */
    /** every berth of the city: ready made in the APK (core/BerthBake); without the file, worked out here, which takes a phone many seconds */
    private fun berths(): List<CallPoint> = try { com.blazebaal.venice.core.BerthBake.read(ctx.assets.open("jobs/berths.bin")) } catch (e: Exception) {
        android.util.Log.w("Venice", "berths not baked: $e")
        com.blazebaal.venice.core.BerthBake.all(ctx.assets.open("taxi_points.txt").bufferedReader().readLines(), stopList, world, lmHeights)
    }
    private fun taxiShift(): TaxiShift? {
        shift?.let { return it }
        return try {
            val pts = com.blazebaal.venice.jobs.JobPoints.points ?: berths().also { com.blazebaal.venice.jobs.JobPoints.points = it }
            val places = Destinations.build(Places.named(world.map.lat0, world.map.lon0), try { ctx.assets.open("landmarks/actv.txt").bufferedReader().readLines() } catch (e: Exception) { emptyList() })
            TaxiShift(world, pts, places, System.nanoTime()).also { shift = it }
        } catch (e: Throwable) { android.util.Log.e("Venice", "taxi shift", e); null }
    }

    private fun taxiTick(dt: Float) {
        try { taxiTickInner(dt) } catch (e: Throwable) {
            // a fault in the shift must never take the game down: it ends, and the game goes on
            android.util.Log.e("Venice", "taxi shift", e); shift?.stop(); GameState.taxiOn = false; GameState.taxiPhase = 0; GameState.clearWaypoint()
            SelfTest.fault("taxi: ${e.javaClass.simpleName} ${e.message}")
        }
    }
    private fun taxiTickInner(dt: Float) {
        val req = GameState.taxiRequest
        if (req != 0) {
            GameState.taxiRequest = 0
            firstCall?.cancel(true); firstCall = null
            if (req == 1 && !wrecked() && !taxiMode) {
                taxiShift()?.let { sh ->
                    sh.avoidPreset = try { Look.decode(Settings.character)?.preset ?: "" } catch (e: Exception) { "" }
                    val x = boat.x; val y = boat.y
                    shiftX = x; shiftY = y
                    firstCall = navExec.submit<CallPoint?> { sh.firstPickup(x, y, planner) }
                    Events.post("CERCO CLIENTI", Events.INFO, "entro 1,5 km di navigazione", cooldownMs = 0)
                }
            } else if (req == 2) { shift?.stop(); passengers.clear(); GameState.clearWaypoint(); taxiWpFor = null; taxiWpPhase = TaxiShift.Phase.OFF; Events.post("TURNO TERMINATO", Events.INFO, "", cooldownMs = 0) }
        }
        val sh = shift
        firstCall?.let { pending ->
            if (wrecked()) { pending.cancel(true); firstCall = null }
            else if (pending.isDone && sh != null) {
                firstCall = null
                val point = pending.get()
                passengers.clear()
                sh.start(shiftX, shiftY, npcHour, point); if (Fuel.loaded) Fuel.taxiShiftStart()
                if (sh.on) {
                    taxiWpFor = null
                    if (Controls.cameraMode == 2) Controls.cameraMode = 0
                    Events.post("TURNO TAXI INIZIATO", Events.GOOD, "segui il punto giallo", cooldownMs = 0)
                } else Events.post("NESSUN CLIENTE ENTRO 1,5 KM", Events.WARN, "avvicinati a una zona abitata e riprova", cooldownMs = 0).also { com.blazebaal.venice.jobs.JobBook.active = null }
            }
        }
        GameState.taxiOn = sh?.on == true
        if (sh == null || !sh.on) { GameState.taxiPhase = 0; GameState.moorCan = false; GameState.moorHint = ""; GameState.moorRequest = false; return }
        sh.tipShare = Jobs.tipShare(); sh.knockScale = Jobs.hullTake()
        val evs = sh.update(dt, boat.x, boat.y, boat.heading, boat.surge, boat.yawRate, boat.impact, npcHour, Jobs.payMultiplier())
        // the boat is carried while mooring and held while the people get on or off
        sh.auto?.let { a ->
            boat.x = a.x; boat.y = a.y; boat.heading = a.h
            boat.surge = 0f; boat.sway = 0f; boat.yawRate = 0f
            boat.vz = 0f; boat.pitchRate = 0f; boat.rollRate = 0f
            boat.z = 0f; boat.pitch = 0f; boat.roll = 0f; boat.airborne = false
            boat.splash = 0f; boat.slam = 0f; boat.porpZ = 0f; boat.porpPitch = 0f
        }
        for (e in evs) when (e) {
            is TaxiShift.Ev.Say -> { GameState.taxiSay = e.text; GameState.taxiSayWho = e.who; GameState.taxiSayAt = System.currentTimeMillis(); com.blazebaal.venice.ui.Events.post(e.text, android.graphics.Color.WHITE, e.who, cooldownMs = 0L, life = (3400L + e.text.length * 55L).coerceAtMost(6500L), speech = true) }
            is TaxiShift.Ev.Dock -> when (e.kind) {
                0 -> Audio.event(Audio.EV_DOCK, 1f, boat.x, boat.y)
                1 -> { Audio.event(Audio.EV_DOCK, 1f, boat.x, boat.y); Audio.event(Audio.EV_SCRAPE, 0.7f, boat.x, boat.y); Events.post("ORMEGGIO BRUSCO", Events.WARN, "entra piano e parallelo alla riva", cooldownMs = 0) }
                else -> Audio.event(Audio.EV_DEPART, 1f, boat.x, boat.y)
            }
            is TaxiShift.Ev.Info -> Events.post(e.text.uppercase(), if (e.good) Events.GOOD else Events.WARN, "", cooldownMs = 0)
            is TaxiShift.Ev.Knock -> Events.post(if (e.half >= 3) "URTO FORTE: -1,5 STELLE" else if (e.half == 2) "URTO: -1 STELLA" else "URTO LIEVE", Events.WARN, "il cliente se ne accorge", cooldownMs = 800)
            is TaxiShift.Ev.Paid -> {
                Jobs.earn(e.fare + e.tip, e.stars.roundToInt()); com.blazebaal.venice.jobs.JobStats.task("taxi", e.fare + e.tip, e.stars)
                GameState.taxiResult = "%.2f|%.2f|%.1f|%s|%s".format(java.util.Locale.ROOT, e.fare, e.tip, e.stars, e.method, e.line)
                GameState.taxiResultAt = System.currentTimeMillis()
                // the card at the top right shows the stars and the money; what the passenger says as they go is a line
                if (e.line.isNotEmpty()) Events.post(e.line, android.graphics.Color.WHITE, sh.arch?.label ?: "Cliente", cooldownMs = 0L, life = 4600L, speech = true)
            }
        }
        GameState.taxiPhase = when (sh.phase) { TaxiShift.Phase.TO_PICKUP -> 1; TaxiShift.Phase.MOOR_IN -> 2; TaxiShift.Phase.BOARD -> 3; TaxiShift.Phase.RIDE -> 4; TaxiShift.Phase.MOOR_OUT -> 5; TaxiShift.Phase.ALIGHT -> 6; TaxiShift.Phase.RESULT -> 7; else -> 0 }
        GameState.moorCan = sh.canMoor; GameState.moorHint = sh.moorHint; GameState.taxiStars = sh.rating; GameState.taxiDest = sh.destName
        GameState.taxiEarned = sh.earnedToday; GameState.taxiRides = sh.ridesToday
        if (GameState.moorRequest) { GameState.moorRequest = false; if (sh.moor(boat.x, boat.y, boat.heading)) { GameState.clearWaypoint(); taxiWpFor = null } }
        // the navigator follows the job: the call point on the way there, the destination with the people aboard
        val target = sh.moorTarget
        if ((target !== taxiWpFor || sh.phase != taxiWpPhase) && target != null && (sh.phase == TaxiShift.Phase.TO_PICKUP || sh.phase == TaxiShift.Phase.RIDE)) {
            taxiWpFor = target; taxiWpPhase = sh.phase
            GameState.jobWaypoint(target.cx, target.cy, if (sh.phase == TaxiShift.Phase.TO_PICKUP) target.name else sh.destName)
            GameState.planHook?.invoke(target.cx, target.cy)
        }
        if (sh.phase == TaxiShift.Phase.RESULT || sh.phase == TaxiShift.Phase.OFF) { taxiWpFor = null }
        passengers.update(sh, dt, sh.auto?.x ?: boat.x, sh.auto?.y ?: boat.y, sh.auto?.h ?: boat.heading)
    }
    private fun wrecked() = wreckT >= 0f

    // ---- starting and ending any job (GameState.jobRequest: a job's id, "-" to end): the picture fades to black, you are
    // at the job's base in the job's boat and clothes, it fades back with a short look round the boat. Your own boat comes
    // back at the end exactly as you left it: its tank, its damage, its fittings
    private var jobGo: String? = null; private var jobT0 = 0L; /** where you were when you chose it: x, y, heading */ private var jobFrom: FloatArray? = null
    private var holdAt = FloatArray(2); /** the job whose pontoon is being got ready while its card is on the screen */ private var peeked = ""; private var peekT = 0L
    /** the city round (x, y) is read besides the one round you, and stays */
    private fun holdFor(q: FloatArray) { if (streamer.hold === holdAt && hypot(holdAt[0] - q[0], holdAt[1] - q[1]) < 25f) return; holdAt = floatArrayOf(q[0], q[1]); streamer.hold = holdAt }
    /** where a job would put you now ("-": where the shift you are in ends) */
    private fun destOf(id: String): FloatArray? {
        val job = if (id == "-") com.blazebaal.venice.jobs.JobBook.active ?: (if (taxiMode) "taxi" else return null) else id
        if (id == "polizia") { val st = com.blazebaal.venice.core.Station.nearest(boat.x, boat.y); val q = st.world(st.launch); return floatArrayOf(q[0], q[1]) }
        val st = JobRules.start(job, com.blazebaal.venice.jobs.JobPoints.points ?: return null, boat.x, boat.y) ?: return null
        if (id == "traghetto") { val q = com.blazebaal.venice.core.FerryStops.nearest(st.x, st.y).second; return floatArrayOf(q.x, q.y) }
        return floatArrayOf(st.x, st.y)
    }
    /** the Lavori page is open on a job: its pontoon is read already, and kept for a while after the page is shut */
    private fun peekTick() {
        val id = GameState.jobPeek; val now = System.nanoTime()
        if (id.isEmpty()) { if (peeked.isNotEmpty() && jobGo == null && respawnHold <= 0f && now - peekT > 20_000_000_000L) { peeked = ""; if (streamer.hold === holdAt) streamer.hold = null }; return }
        if (load.busy || wrecked() || respawnHold > 0f || StationVisit.on || com.blazebaal.venice.jobs.RaceRun.locked || com.blazebaal.venice.jobs.CrewRun.riding) return
        peekT = now; if (com.blazebaal.venice.jobs.JobPoints.points == null) { jobPointsLoad(); return }; destOf(id)?.let { holdFor(it); if (peeked != id) { peeked = id; dashAhead(id) } }
    }
    /** the dashboard of the job's boat, painted on another core while the rest is read */
    private fun dashAhead(job: String) { if (job == "-") { if (ownHull == null) try { Dashes.forHelm("starter", Helms.STARTER, 0f)?.let { dash.ahead(it, !Settings.simple && Settings.quality > Settings.PERFORMANCE) } } catch (e: Throwable) { }; return }
        val id = JobRules.boats[job]?.model ?: return; val h = if (id == "taxi") Helms.TAXI else Helms.service(id) ?: return
        try { Dashes.forHelm(id, h, ownHull?.centre ?: 0f)?.let { dash.ahead(it, !Settings.simple && Settings.quality > Settings.PERFORMANCE) } } catch (e: Throwable) { android.util.Log.w("Venice", "dash ahead", e) } }
    /** given up when the job had begun behind the screen: off again, back to where you were */
    private fun jobBack() {
        val f = jobFrom ?: return; load.stop(); endJob(); if (svc != null) { svc = null; damage = ownDamage; GameState.zones = zones.health.copyOf() }
        boat.x = f[0]; boat.y = f[1]; boat.heading = f[2]; boat.resetMotion(); boat.resetWakeContact(); introT = -1f; jobFrom = null; viewAt = 0L; peeked = ""; streamer.hold = null; cameraHome(); arriveAs = arrayOf("Torni dov'eri", "Il lavoro è annullato: puoi sceglierne un altro quando vuoi.")
    }
    private var introT = -1f
    private val rowing get() = svc?.model == "gondola"
    private var lookBase = ""; private var lookJob = ""; private var lookCode = ""
    /** your character, dressed for the job */
    /** the officers in this launch and in the others' (render/CrewScene) */
    /** the launch's heading a moment ago, while you ride in it (NaN: you don't) */ private val aimHold = AimHold(); private var rideSat = false
    private val gangEye = FloatArray(3); private val gangEye2 = FloatArray(3)
    private fun crewFrame(dt: Float) {
        for (w in com.blazebaal.venice.jobs.RaidRun.shooters) { crew.fired(w); gunfight.fired(w) }; com.blazebaal.venice.jobs.RaidRun.shooters.clear(); val c = com.blazebaal.venice.jobs.CrewRun; if (!c.riding && !online()) { crew.release(); return }
        var low = 99f; for (h in Obstacles.headroom) { if (hypot(h[0] - boat.x, h[1] - boat.y) > 16f + h[3]) continue; val ax = boat.x + cos(boat.heading) * 1.5f - h[0]; val ay = boat.y + sin(boat.heading) * 1.5f - h[1]; if (abs(ax * cos(h[2]) + ay * sin(h[2])) < h[3] + 2f && abs(-ax * sin(h[2]) + ay * cos(h[2])) < h[4] + 6f) low = min(low, h[5]) }
        crew.walker = police.walker.let { if (it == 0) (if (c.riding) c.driverWho else com.blazebaal.venice.core.net.Wire.me) else it }; crew.door = police::door; police.lasers = { crew.lasers(Controls.cameraMode == 2 && !cutShot) }; police.mates = { crew.dressed(Controls.cameraMode == 2 && !cutShot) }; com.blazebaal.venice.jobs.CrewLink.hold(dt, camYawNow, -helmPitch)
        crew.update(dt, if (police.on) moored?.playerModel?.takeIf { it[15] != 0f } else null, everybody, { s -> if (s < 0) mineOnDuty() else uniformed(net?.looks?.get(s) ?: "") }, camYawNow, if (Controls.cameraMode == 2) helmPitch else 0.05f, low, camX, camY, if (police.on) gunfight else null)
        if (police.on) c.tellBody(dt) { crew.mine0 ?: com.blazebaal.venice.core.net.MateBody(null, HelmWalk.SEAT[0], HelmWalk.SEAT[1], HelmWalk.SEAT[2], 0f, LiveBoats.wrap(camYawOff), if (Controls.cameraMode == 2) helmPitch else 0.12f, c.wears) }
    }
    private var saysWas = false; private fun driverHelmSeat() = if (police.on) HelmWalk.SEAT else null
    private fun online() = net?.online == true
    /** the speed gun in the hand of whoever rides (core/HandLaser): what lies near the middle of the picture */
    private fun handLaser(dt: Float, view: FloatArray) {
        val L = HandLaser; val c = com.blazebaal.venice.jobs.CrewRun; val P = com.blazebaal.venice.jobs.PoliceRun; val r = P.run; val R = com.blazebaal.venice.jobs.RaidRun
        val may = police.on && c.riding && c.walk == null && !R.busy && !R.down && R.gun?.wanted != true && !StationVisit.on && (r == null || r.call.kind == PoliceCall.Kind.SPEED && r.phase == Pursuit.Phase.SPOT && r.measured == 0f)
        if (P.tapScan && c.riding) { P.tapScan = false; if (may) { L.toggle(); if (L.open) Controls.cameraMode = 2 } }; if (L.open && (!may || Controls.cameraMode != 2)) L.close(); c.wears = if (L.open || L.up > 0.05f) c.wears or com.blazebaal.venice.core.net.MateBody.LASER else c.wears and com.blazebaal.venice.core.net.MateBody.LASER.inv(); if (!L.open && L.up <= 0f) return
        val fx = -view[2]; val fy = -view[6]; val fz = -view[10]; fun off(x: Float, y: Float): Float { val dx = x - camX; val dy = y - camY; val dz = 0.9f - camZ; val n = max(0.1f, sqrt(dx * dx + dy * dy + dz * dz)); return acos(((dx * fx + dy * fy + dz * fz) / n).coerceIn(-1f, 1f)) }
        val l = ArrayList<HandLaser.Seen>(); if (r != null) l.add(HandLaser.Seen(HandLaser.CALL, off(r.boat.x, r.boat.y), hypot(r.boat.x - camX, r.boat.y - camY), abs(r.boat.surge) * 3.6f, r.seen)) else for (t in P.tracks) if (t.live) l.add(HandLaser.Seen(t.id, off(t.x, t.y), t.dist, t.kmh, t.seen))
        if (L.update(dt, l)) { com.blazebaal.venice.jobs.CrewLink.send(com.blazebaal.venice.core.net.CrewDo.SAVED, L.id, L.kmh); if (L.id != HandLaser.CALL) P.measured(L.id, L.kmh, "") }
        if (L.sound != 0) { Audio.event(Audio.EV_BEEP, if (L.sound == 2) 1f else 0.35f + 0.4f * L.hold); L.sound = 0 }
    }
    // ---- an officer's launch (his own, or the one of whoever carries him) and his clothes, for the arrests (render/RaidScene)
    private val launches = HashMap<Int, FloatArray>(); private val launchXf by lazy { Mat4.HullTransform() }
    private fun launchOf(who: Int): FloatArray? { val w = com.blazebaal.venice.core.net.Wire; val q = com.blazebaal.venice.jobs.CrewRun.crews; val own = moored?.playerModel?.takeIf { police.on && it[15] != 0f }; if (who == w.me) return own
        val c = w.of(who) ?: return null; val dr = if (c.crew.isEmpty()) who else q?.crew(c.crew)?.driver ?: who; if (dr == w.me || com.blazebaal.venice.jobs.CrewRun.riding && q?.crew(q.id)?.driver == dr) return own
        val s = everybody.firstOrNull { it.first == (w.of(dr)?.seat ?: -1) }?.second ?: return null; return launchXf.set(s[0], s[1], s[2], s[3], -s[4], s[5], 1f, 0f, launches.getOrPut(dr) { FloatArray(16) }) }
    private fun dressOf(who: Int): String? = if (who == com.blazebaal.venice.core.net.Wire.me) mineOnDuty() else com.blazebaal.venice.core.net.Wire.of(who)?.let { uniformed(net?.looks?.get(it.seat) ?: "") }
    /** whoever goes over to the stopped boat, when it isn't the driver */
    private fun boarderLook(): String = com.blazebaal.venice.jobs.PoliceRun.boarder.let { b -> if (b == com.blazebaal.venice.core.net.Wire.me) mineOnDuty() else dressOf(b) ?: "" }
    private fun mineOnDuty() = uniformed(meNow())
    /** your character; an officer who never chose one is somebody all the same: there must be hands for the wheel and the gun */
    private fun meNow() = Settings.character.ifEmpty { if (com.blazebaal.venice.jobs.JobBook.active == "polizia") NOBODY else "" }
    private val NOBODY by lazy { com.blazebaal.venice.core.Presets.all.first { it.canClothes }.let { Look(it.id).encode() } }
    private fun jobLook(): String {
        com.blazebaal.venice.jobs.CrewRun.let { c -> if (c.riding) net?.looks?.get(c.driverSeat)?.takeIf { it.isNotEmpty() }?.let { return uniformed(it) } }      // whoever carries you is at the wheel
        val base = meNow(); val job = com.blazebaal.venice.jobs.JobBook.active ?: ""
        if (base.isEmpty() || job.isEmpty()) return base
        if (base != lookBase || job != lookJob) {
            lookBase = base; lookJob = job
            val u = JobRules.uniforms[job]
            lookCode = if (u == null) base else try { Look.decode(base)?.let { u.on(it).encode() } ?: base } catch (e: Exception) { base }
        }
        return lookCode
    }
    /** a knock's share that gets through the job boat's hull: its hull ladder (the taxi's or the third one) */
    private fun jobHullK(): Float = if (taxiMode) com.blazebaal.venice.jobs.Jobs.hullTake()
        else svc?.let { sv -> com.blazebaal.venice.jobs.JobBook.ALL.firstOrNull { it.id == sv.job }?.let { 1f - 0.09f * com.blazebaal.venice.jobs.JobBook.lv(it, 2) } } ?: 1f
    private fun holdBoat(x: Float, y: Float, h: Float) {
        boat.x = x; boat.y = y; boat.heading = h; boat.surge = 0f; boat.sway = 0f; boat.yawRate = 0f
        boat.vz = 0f; boat.pitchRate = 0f; boat.rollRate = 0f; boat.z = 0f; boat.pitch = 0f; boat.roll = 0f; boat.airborne = false
    }
    /** the police shift that begins or ends while a colleague carries you (jobs/CrewRun): the job's rules and clothes, no station, no launch of your own put in the water */
    private fun aboard(on: Boolean) {
        endJob(); jobGo = null; GameState.jobBlack = 0f; GameState.jobRequest = null; boat.resetMotion()
        if (on) { val rule = JobRules.boats["polizia"]; if (rule != null) { svc = rule; svcDamage.reset(); svcZones.reset(); damage = svcDamage; GameState.zones = zones.health.copyOf() }; jobPointsLoad(); introT = -1f; Controls.engineOn = true; com.blazebaal.venice.jobs.JobStats.shift("polizia"); com.blazebaal.venice.jobs.PoliceRun.cat = moored?.catalog; com.blazebaal.venice.jobs.PoliceRun.start(); com.blazebaal.venice.jobs.StationRun.afloat(ctx) }
        else { svc = null; damage = ownDamage; GameState.zones = zones.health.copyOf() }
    }
    private var taxiTuned = false
    private fun jobFault() { endJob(); svc = null; damage = ownDamage; boat.topK = 1f; boat.thrustK = 1f; boat.turnK = 1f; Events.post("TURNO INTERROTTO", Events.WARN, "", cooldownMs = 0) }
    private fun endJob() {
        com.blazebaal.venice.jobs.CargoRun.stop(); com.blazebaal.venice.jobs.AmbulanceRun.stop(); com.blazebaal.venice.jobs.PoliceRun.stop(); com.blazebaal.venice.jobs.TraghettoRun.stop(); com.blazebaal.venice.jobs.FishingRun.stop(ctx)
        if (taxiMode || firstCall != null) { firstCall?.cancel(true); firstCall = null; shift?.stop(); passengers.clear(); taxiWpFor = null; taxiWpPhase = TaxiShift.Phase.OFF; GameState.taxiOn = false }
        boat.topK = 1f; boat.thrustK = 1f; boat.turnK = 1f          // your own boat puts its own back (above)
        com.blazebaal.venice.jobs.JobBook.active = null; GameState.clearWaypoint()
    }
    private val pointsBusy = java.util.concurrent.atomic.AtomicBoolean()
    private fun jobPointsLoad() {
        if (com.blazebaal.venice.jobs.JobPoints.points != null) return
        // not in the navigator's queue: it may be planning a way across the lagoon
        if (!pointsBusy.compareAndSet(false, true)) return
        Thread({ try { com.blazebaal.venice.jobs.JobPoints.points = berths() } catch (e: Throwable) { android.util.Log.e("Venice", "job points", e) } finally { pointsBusy.set(false) } }, "berths").start()
    }
    private fun jobShiftTick(dt: Float) {
        if (introT >= 0f) { introT += dt; if (introT > INTRO_S || Controls.camHeld) introT = -1f }
        val req = GameState.jobRequest
        if (req != null && com.blazebaal.venice.jobs.RaceRun.locked) { GameState.jobRequest = null; raceNo(); return }
        if (req != null && jobGo == null) unwatch()                       // asked for from inside a station: the black of its door is no reason to say no
        if (req != null && (jobGo != null || load.busy)) GameState.jobRequest = null           // on its way already: another tap is nothing
        else if (req != null) {
            GameState.jobRequest = null
            if (com.blazebaal.venice.jobs.CrewRun.riding) { com.blazebaal.venice.jobs.CrewRun.then = req; return }      // first off the colleague's boat
            if (wrecked() || respawnHold > 0f) { Events.post("UN MOMENTO", Events.WARN, "aspetta di essere di nuovo in acqua, poi scegli il lavoro", cooldownMs = 0); return }
            jobGo = req; jobT0 = System.nanoTime(); jobFrom = floatArrayOf(boat.x, boat.y, boat.heading); jobPointsLoad(); val c = JobRules.card(req); viewAt = 0L; dashAhead(req)
            load.begin(req, c[0], c[1], true, listOf(StartLoad.Part("posti", if (req == "polizia") "Chiedo un posto al pontile" else "Cerco il pontile", 1f), StartLoad.Part("città", if (req == "-") "Torno al pontile" else "Preparo la città intorno al pontile", 6f), StartLoad.Part("vista", "Metto la barca in acqua", 3f)))
        }
        val go = jobGo ?: run { GameState.jobBlack = 0f; return }
        val gone = (System.nanoTime() - jobT0) / 1e9f; Controls.lever = 0f
        GameState.jobBlack = smooth((gone / 0.3f).coerceIn(0f, 1f))
        // you and your boat are where you were until it is all ready: to give up is to have the picture back
        if (load.takeCancel()) { jobGo = null; GameState.jobBlack = 0f; blackIn = 0.55f; streamer.hold = null; peeked = ""; jobFrom = null; load.stop(); if (go == "polizia") com.blazebaal.venice.jobs.StationRun.unask(); return }
        if (load.takeRetry()) { streamer.again(); jobPointsLoad() }
        val pts = com.blazebaal.venice.jobs.JobPoints.points ?: return                       // the first time: the berths are being read
        val here = com.blazebaal.venice.jobs.StationRun.let { q -> q.world = world; go != "polizia" || q.ready(boat.x, boat.y) || gone > 5f }      // a berth of one's own
        load.set("posti", if (here) 1f else 0.3f)
        val to = destOf(go) ?: floatArrayOf(boat.x, boat.y); holdFor(to); load.set("città", streamer.firstView(to[0], to[1], true) * 0.85f + marksUp(to[0], to[1]) * 0.1f + 0.05f)
        // the monuments near by may still be on their way: they are waited for a moment there (arriving)
        if (!here || streamer.firstView(to[0], to[1], true) < 1f || gone < 0.3f) return; load.set("città", 1f)
        jobGo = null; GameState.jobBlack = 0f
        val was = com.blazebaal.venice.jobs.JobBook.active ?: if (taxiMode) "taxi" else null
        val job = if (go == "-") was else go
        if (job == null) { blackIn = 0.55f; load.stop(); return }
        val st = if (job == "polizia" && go != "-") com.blazebaal.venice.jobs.StationRun.start(boat.x, boat.y) else JobRules.start(job, pts, boat.x, boat.y)
        endJob()
        if (st != null) { boat.x = st.x; boat.y = st.y; boat.heading = st.h }
        boat.resetMotion(); boat.resetWakeContact()
        val rule = JobRules.boats[job]
        if (go != "-" && rule?.service == true) { svc = rule; svcDamage.reset(); svcZones.reset(); damage = svcDamage; GameState.zones = zones.health.copyOf() }
        else if (svc != null) { svc = null; damage = ownDamage; GameState.zones = zones.health.copyOf(); boat.topK = 1f; boat.thrustK = 1f; boat.turnK = 1f }
        if (Controls.cameraMode == 2) Controls.cameraMode = 0
        cameraHome(); GameState.black = 1f; respawnHold = 1f; if (go == "-") load.noReturn()
        if (go == "-") { Events.post("TURNO FINITO", Events.GOOD, "hai guadagnato € ${com.blazebaal.venice.jobs.JobStats.euro(com.blazebaal.venice.jobs.JobStats.shiftEarned)} · la tua barca è come l'hai lasciata", cooldownMs = 0); return }
        introT = 0f; Controls.engineOn = true; com.blazebaal.venice.jobs.JobStats.shift(go)
        when (go) {
            "taxi" -> { com.blazebaal.venice.jobs.JobBook.active = "taxi"; GameState.taxiRequest = 1 }
            "merci" -> { com.blazebaal.venice.jobs.CargoRun.start(world, ctx); cargo().warm() }
            "ambulanza" -> { com.blazebaal.venice.jobs.AmbulanceRun.start(world); ambulance().warm() }
            "polizia" -> { com.blazebaal.venice.jobs.PoliceRun.cat = moored?.catalog; com.blazebaal.venice.jobs.PoliceRun.start(); com.blazebaal.venice.jobs.StationRun.begin(ctx) }
            "traghetto" -> { com.blazebaal.venice.jobs.TraghettoRun.start(world, boat); cameraHome() }
            "pesca" -> { com.blazebaal.venice.jobs.FishingRun.solid = world::solid; com.blazebaal.venice.jobs.FishingRun.start(ctx.assets, world.map.lat0, world.map.lon0, boat.x, boat.y, ctx) }
        }
        if (st != null) Events.post(st.label.uppercase(), android.graphics.Color.WHITE, "", cooldownMs = 0)
    }
    /** the other patrols near enough to be seen, each with somebody at the wheel, drawn with the traffic */
    private var takenId = -1
    private val bigP = Array(12) { FloatArray(6 + 2 * NpcBoats.RIDER_F) }; private val bigSize = Array(12) { FloatArray(2) }; private val bigV = HashMap<String, List<Int>>(); private val SHIRT = intArrayOf(0x8E1E22, 0x3B5B92, 0xF1F1EE, 0x2F5A3A, 0x101114, 0xE6B83A)
    private val mateP = Array(3) { FloatArray(6 + NpcBoats.RIDER_F) }; private val patrolP = Array(6) { FloatArray(6 + NpcBoats.RIDER_F) }; private val patrolSize = floatArrayOf(4.2f, 2.55f); private var patrolV = -2
    private fun patrolPoses(poses: MutableList<FloatArray>, ids: MutableList<Int>, sizes: MutableList<FloatArray>) {
        val r = com.blazebaal.venice.jobs.PoliceRun.radio ?: return
        if (patrolV == -2) patrolV = moored?.catalog?.variants?.indexOfFirst { it.model.endsWith("polizia_locale") } ?: -2
        if (patrolV < 0) return
        for (i in r.patrols.indices) { val p = r.patrols[i]; if (i >= patrolP.size || hypot(p.x - camX, p.y - camY) > 700f) continue
            if (com.blazebaal.venice.jobs.ArmedRun.a?.mates?.any { it.name == p.name } == true) continue
            val q = patrolP[i]; q[0] = p.x; q[1] = p.y; q[2] = p.h; q[3] = patrolV.toFloat(); q[4] = p.v; q[5] = 1f; q[6] = 1f; q[7] = 0.2f; q[8] = -0.4f; q[9] = 0.45f; q[10] = 0f; q[11] = 0x2C4A86.toFloat(); q[12] = 0x20242E.toFloat(); q[13] = 0xC68F6E.toFloat(); q[14] = 0x2A211C.toFloat()
            poses.add(q); ids.add(990010 + i); sizes.add(patrolSize) }
        // those that have come to help with armed people
        com.blazebaal.venice.jobs.ArmedRun.a?.let { a -> for ((i, m) in a.mates.withIndex()) { if (i >= mateP.size) break; val b = m.boat; val q = mateP[i]; patrolP[0].copyInto(q); q[0] = b.x; q[1] = b.y; q[2] = b.heading; q[3] = patrolV.toFloat(); q[4] = b.surge; q[5] = 1f; q[6] = 1f; q[7] = 0.2f; q[8] = -0.4f; q[9] = 0.45f; q[10] = 0f; q[11] = 0x2C4A86.toFloat(); q[12] = 0x20242E.toFloat(); q[13] = 0xC68F6E.toFloat(); poses.add(q); ids.add(990050 + i); sizes.add(patrolSize) } }
        // the boats of a big call: the taxi under escort, those to be sent away, the one that burns
        val m = com.blazebaal.venice.jobs.PoliceRun.mission ?: return; val vs = moored?.catalog?.variants ?: return
        fun put(slot: Int, id: Int, base: String, x: Float, y: Float, h: Float, v: Float, crew: Int) {
            if (slot >= bigP.size || hypot(x - camX, y - camY) > 600f) return
            val n = bigV.getOrPut(base) { vs.withIndex().filter { it.value.base == base && it.value.propulsion != "row" && !it.value.covered && "polizia" !in it.value.model }.map { it.index }.ifEmpty { listOf(vs.indexOfFirst { it.base == "barchino" }) } }; val vi = n[id % n.size]; if (vi < 0) return
            val q = bigP[slot]; val w = vs[vi]; q[0] = x; q[1] = y; q[2] = h; q[3] = vi.toFloat(); q[4] = v; q[5] = crew.toFloat()
            for (i in 0 until crew) { val o = 6 + i * NpcBoats.RIDER_F; q[o] = 1f; q[o + 1] = -w.len * 0.22f + i * 1.3f; q[o + 2] = if (i == 0) 0f else 0.3f; q[o + 3] = 0.40f; q[o + 4] = 0f; q[o + 5] = SHIRT[(id + i) % SHIRT.size].toFloat(); q[o + 6] = 0x2A2E38.toFloat(); q[o + 7] = 0xC68F6E.toFloat(); q[o + 8] = 0x2A211C.toFloat() }
            bigSize[slot][0] = w.len / 2f; bigSize[slot][1] = w.beam; poses.add(q); ids.add(id); sizes.add(bigSize[slot])
        }
        var k = 0; for (b in m.boats) if (!b.gone) put(k++, b.id, b.base, b.x, b.y, b.h, b.v, 1)
        m.fire?.let { put(bigP.size - 1, 990040, "topa", it[0], it[1], it[2], 0f, 0) }
    }
    /** the robberies' boats among the others: for the wake, the spray, the traffic that minds them. Drawn by render/RaidScene; the patrols by the traffic's own model where the launch isn't loaded */
    private fun raidPoses() {
        if (patrolV == -2) patrolV = moored?.catalog?.variants?.indexOfFirst { it.model.endsWith("polizia_locale") } ?: -2; if (suspectV < 0) suspectV = moored?.catalog?.variants?.indexOfFirst { it.base == "barchino" && it.propulsion != "row" && !it.covered } ?: -1; if (suspectV < 0 || patrolV < 0) return; var n = 0
        raid.poses { id, c -> if (n < raidP.size) { val stand = c.police && !police.on; val q = raidP[n]; val z = raidS[n]; n++; q[0] = c.boat.x; q[1] = c.boat.y; q[2] = c.boat.heading; q[3] = (if (c.police) patrolV else suspectV).toFloat(); q[4] = c.boat.surge; q[5] = 0f; z[0] = c.len / 2f; z[1] = c.beam; npcPoses.add(q); npcIds.add(if (stand) 990060 + id % 10 else id); npcSizes.add(z) } }
        if (!police.on) for ((id, q) in remotes) { if (n >= raidP.size) break; if (!officerSeat(id)) continue; val o = raidP[n]; val z = raidS[n]; n++; o[0] = q[0]; o[1] = q[1]; o[2] = q[3]; o[3] = patrolV.toFloat(); o[4] = q[6]; o[5] = 0f; z[0] = 4.2f; z[1] = 2.55f; npcPoses.add(o); npcIds.add(990070 + id % 30); npcSizes.add(z) }
    }
    /** another player of the room who is on police duty: he goes about in a launch like yours */
    private fun officerSeat(id: Int): Boolean = com.blazebaal.venice.core.net.Wire.officers().any { it.seat == id && it.crew.isEmpty() }
    // ---- a boat the police let go: it stays where it is, with whoever is aboard, until the traffic has it again, and then it goes over to where that has it little by little
    private var goingId = -1; private var goingP = FloatArray(0); private var goingT = 0f; private var goingSeen = false; private val goingS = FloatArray(2); private var goX = 0f; private var goY = 0f; private var goH = 0f
    private fun goingOn(dt: Float) { val i = npcIds.indexOf(goingId); val q = goingP; goingT += dt
        if (i < 0) { if (goingSeen || goingT > 8f) { goingId = -1; return }; q[0] += cos(q[2]) * q[4] * dt; q[1] += sin(q[2]) * q[4] * dt; val v = moored?.catalog?.variants?.getOrNull(q[3].toInt()); goingS[0] = (v?.len ?: 6f) / 2f; goingS[1] = v?.beam ?: 2f; npcPoses.add(q); npcIds.add(goingId); npcSizes.add(goingS); return }
        val p = npcPoses[i]; if (!goingSeen) { goingSeen = true; goingT = 0f; goX = q[0] - p[0]; goY = q[1] - p[1]; goH = LiveBoats.wrap(q[2] - p[2]); if (hypot(goX, goY) > 40f) { goingId = -1; return } }
        val k = exp(-goingT * 1.4f); p[0] += goX * k; p[1] += goY * k; p[2] += goH * k; if (k < 0.01f) goingId = -1 }
    private val suspectP = FloatArray(6); private val suspectSize = FloatArray(2); private var suspectV = -1
    private fun suspectPose(p: Pursuit): FloatArray? {
        // a boat of the traffic keeps its own looks and its own people (until the real ones are up: PoliceScene.cast)
        p.call.pose?.let { q -> q[0] = p.boat.x; q[1] = p.boat.y; q[2] = p.boat.heading; q[4] = p.boat.surge; q[5] = if (police.castReady || p.call.npc in folk.shown) 0f else p.call.pose!!.let { ((it.size - 6) / NpcBoats.RIDER_F).toFloat() }; suspectSize[0] = p.call.model.lengthM / 2f; suspectSize[1] = p.call.model.beamM; return q }
        if (suspectV < 0) suspectV = moored?.catalog?.variants?.indexOfFirst { it.base == "barchino" && it.propulsion != "row" && !it.covered } ?: -1
        if (suspectV < 0) return null
        suspectP[0] = p.boat.x; suspectP[1] = p.boat.y; suspectP[2] = p.boat.heading; suspectP[3] = suspectV.toFloat(); suspectP[4] = p.boat.surge; suspectP[5] = 0f
        suspectSize[0] = p.call.model.lengthM / 2f; suspectSize[1] = p.call.model.beamM; return suspectP
    }
    /** the job's boat in the main pass (the gondola is render/FerryScene's) */
    private fun drawService(reflection: Boolean) {
        val mb = moored ?: return; val sv = svc ?: return
        mb.playerVehicle = sv.model
        if (ambArt != null) { ambSafe("boat") { mb.posePlayer(boat.x, boat.y, boat.heading, boat.surge, boat.time, boat.waveAmp); ambArt?.draw(generic, mb.playerModel, camX, camY, camZ, boat.time, reflection, Settings.simple) }; return }
        if (cargoArt != null) { cargoSafe("boat") { mb.posePlayer(boat.x, boat.y, boat.heading, boat.surge, boat.time, boat.waveAmp); cargoArt?.draw(generic, mb.playerModel, camX, camY, camZ, boat.time, reflection, Settings.simple) }; return }
        mb.drawPlayer(generic, boat.x, boat.y, boat.heading, boat.surge, boat.time, boat.waveAmp)
        glActiveTexture(GL_TEXTURE8); glBindTexture(GL_TEXTURE_2D, signTex)
    }

    /** what the upgrades look like on the taxi (jobs/Jobs ladders -> MooredBoats.playerPaint): the drive leg under the
     *  stern takes the engine's colour, the bottom paint and the varnish follow the hull, the sole turns to teak and
     *  the windows go mirror-dark with the comfort */
    private val engineCols = arrayOf(floatArrayOf(-1.7f, 0.03f, 0.03f, 0.03f), floatArrayOf(-1.8f, 0.13f, 0.14f, 0.15f), floatArrayOf(-1.85f, 0.14f, 0.24f, 0.5f),
        floatArrayOf(-1.85f, 0.36f, 0.37f, 0.4f), floatArrayOf(-1.9f, 0.62f, 0.63f, 0.66f), floatArrayOf(-1.93f, 0.86f, 0.87f, 0.9f))
    private val bottomCols = arrayOf(floatArrayOf(-1.65f, 0.9f, 0.9f, 0.87f), floatArrayOf(-1.65f, 0.9f, 0.9f, 0.87f), floatArrayOf(-1.7f, 0.62f, 0.64f, 0.68f),
        floatArrayOf(-1.7f, 0.08f, 0.12f, 0.26f), floatArrayOf(-1.9f, 0.66f, 0.33f, 0.15f), floatArrayOf(-1.95f, 0.76f, 0.4f, 0.19f))
    private fun taxiLook(mb: MooredBoats) {
        mb.playerVehicle = "taxi"
        val p = mb.playerPaint
        fun set(slot: Int, q: FloatArray) { for (k in 0..3) p[slot * 4 + k] = q[k] }
        set(4, engineCols[Jobs.engineLevel().coerceIn(0, 5)])
        val h = Jobs.hullLevel().coerceIn(0, 5)
        set(0, bottomCols[h])
        // topsides and cabin: the varnish deepens and shines from "Mogano verniciato" on, mirror-bright at the top
        if (h >= 3) { set(1, floatArrayOf(if (h >= 5) -1.97f else -1.92f, 0.46f, 0.14f, 0.05f)); set(2, floatArrayOf(if (h >= 5) -1.97f else -1.92f, 0.5f, 0.17f, 0.06f)) }
        else { set(1, floatArrayOf(-1.9f, 0.72f, 0.42f, 0.16f)); set(2, floatArrayOf(-1.88f, 0.40f, 0.15f, 0.05f)) }     // yours: honey topsides, dark cabin
        val cf = Jobs.comfortLevel()
        set(3, if (cf >= 1) floatArrayOf(26f, 0.62f, 0.4f, 0.18f) else floatArrayOf(-1.75f, 0.92f, 0.92f, 0.89f))
        set(5, floatArrayOf(9999f, 0f, 0f, 0f))        // the windows: cut away, glass panes drawn over (drawTaxiGlass)
        mb.playerFenders = h >= 1
    }

    /** the taxi in the main pass: hull and kit (darker wood), the visible fit-out, the people's props */
    private fun drawTaxiMine(reflection: Boolean) {
        val mb = moored ?: return
        taxiLook(mb); mb.drawPlayer(generic, boat.x, boat.y, boat.heading, boat.surge, boat.time, boat.waveAmp)
        generic.mat4("uModel", mb.playerModel)
        glUniform4f(generic.loc("uTilt"), 0f, 0f, 0f, 0f)
        generic.f("uPaintOn", 0f)
        TaxiRig.stage(TaxiRig.stageOf()).draw()
        // (the roof sign and the second wheel are gone: the sign glowed oddly, the hull has its own wheel at the helm)
        if (!reflection) {
            passengers.hullFrame(mb.playerModel, boat.x, boat.y, boat.heading)
            for (it in passengers.items) {
                generic.mat4("uModel", passengers.modelFor(it.model, it.aboard))
                it.mesh.draw()
            }
        }
        if (!reflection) drawRope(mb.playerModel)
    }
    private val wheelM = FloatArray(16)
    private val ropeBox by lazy { Boxes().box(0.5f, 0f, 0f, 1f, 1f, 1f, 0.62f, 0.5f, 0.32f).mesh() }
    private val ropeM = FloatArray(16)
    /** the fisherman's gear, body, line, float, fish and camera (render/FishingScene) */
    private val fishing = FishingScene(ctx)
    /** the game's own field of view while the film shows another (NaN: it doesn't) */
    private var filmFov = Float.NaN
    /** a fault in the fisherman's picture ends the shift and leaves GL as the next pass expects it: it never closes the game */
    private inline fun fishSafe(what: String, f: () -> Unit) {
        try { f() } catch (e: Throwable) {
            android.util.Log.e("Venice", "fishing $what", e); SelfTest.fault("fishing $what: ${e.javaClass.simpleName} ${e.message}")
            resetState(); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glBindVertexArray(0)
            if (fishing.on) try { jobFault() } catch (q: Throwable) { com.blazebaal.venice.jobs.JobBook.fishing.abort(); com.blazebaal.venice.jobs.JobBook.active = null; svc = null; damage = ownDamage }
            try { fishing.release() } catch (q: Throwable) { fishing.lost() }
        }
    }
    private var errandProps = ErrandProps()
    // ---- the water ambulance: its boat and people (render/AmbulanceArt) while its shift is on (jobs/AmbulanceRun)
    private var ambArt: AmbulanceArt? = null
    private var cargoArt: CargoArt? = null
    private fun cargo() = cargoArt ?: CargoArt(ctx).also { cargoArt = it; if (SelfTest.on) SelfTest.cargoSeen = { cargoArt?.seen ?: "no art" }; val rm = com.blazebaal.venice.core.CargoRoom(world); it.clear = { x, y -> rm.clear(x, y) } }
    private val cargoLoad = FloatArray(3)
    /** a fault of the cargo job, wherever it happens in the frame, ends the shift and never the game */
    private inline fun cargoSafe(what: String, f: () -> Unit) {
        try { f() } catch (e: Throwable) {
            android.util.Log.e("Venice", "cargo $what", e); SelfTest.fault("cargo $what: $e"); resetState()
            try { cargoArt?.release() } catch (q: Throwable) { android.util.Log.e("Venice", "cargo release", q) }
            cargoArt = null; moored?.playerLoad = null; boat.load(1f, 0f, 0f, 0f)
            try { jobFault() } catch (q: Throwable) { com.blazebaal.venice.jobs.CargoRun.stop(); com.blazebaal.venice.jobs.JobBook.active = null; svc = null; damage = ownDamage }
        }
    }
    private fun cargoTick(dt: Float) {
        val run = com.blazebaal.venice.jobs.CargoRun; val j = run.job
        if (j == null || !run.on) { cargoArt?.let { it.release(); cargoArt = null; moored?.playerLoad = null; boat.load(1f, 0f, 0f, 0f) }; return }
        run.hudFault?.let { throw IllegalStateException("cargo hud", it) }
        run.tick(dt, boat, moored?.playerModel, world)
        j.auto?.let { a -> holdBoat(a.x, a.y, a.h) }
        cargoLoad[0] = j.hold.sink; cargoLoad[1] = j.hold.list; cargoLoad[2] = j.hold.trim; moored?.playerLoad = cargoLoad
        val a = cargo(); val lv = com.blazebaal.venice.jobs.JobBook; val d = lv.CARGO; a.job = j; a.engine = lv.lv(d, 0); a.loadLv = lv.lv(d, 1); a.hullLv = lv.lv(d, 2); a.hand = run.byHand && !run.hurry
        a.meCode = jobLook(); a.menCodes[0] = run.men[0]; a.menCodes[1] = run.men[1]; a.bossCode = run.boss; a.customerCode = run.customer; a.ownWheel = currentDash() == null || !Bench.on("dash")
    }
    private fun ambulance() = ambArt ?: AmbulanceArt(ctx).also { ambArt = it }
    /** a fault in the ambulance's picture ends the shift and leaves GL as the next pass expects it: it never closes the game */
    private inline fun ambSafe(what: String, f: () -> Unit) {
        try { f() } catch (e: Throwable) {
            android.util.Log.e("Venice", "ambulance $what", e); SelfTest.fault("ambulance $what: ${e.javaClass.simpleName} ${e.message}")
            resetState(); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glBindVertexArray(0)
            try { ambArt?.release() } catch (q: Throwable) { android.util.Log.e("Venice", "ambulance release", q) }
            ambArt = null
            try { jobFault() } catch (q: Throwable) { com.blazebaal.venice.jobs.AmbulanceRun.stop(); com.blazebaal.venice.jobs.JobBook.active = null; svc = null; damage = ownDamage }
        }
    }
    private fun ambulanceTick(dt: Float) {
        val run = com.blazebaal.venice.jobs.AmbulanceRun; val r = run.run
        if (r == null || !run.on) { ambArt?.let { it.release(); ambArt = null }; return }
        run.hudFault?.let { throw IllegalStateException("ambulance hud", it) }
        run.tick(dt, boat.x, boat.y, boat.heading, boat.surge, boat.yawRate, boat.impact, boat.slam, world)
        if (r.held) holdBoat(r.auto[0], r.auto[1], r.auto[2])
        val a = ambulance(); val lv = com.blazebaal.venice.jobs.JobBook; val d = lv.AMBULANCE
        a.engine = lv.lv(d, 0); a.medical = lv.lv(d, 1); a.suspension = lv.lv(d, 2); a.flashing = r.beacons; a.ownWheel = currentDash() == null || !Bench.on("dash"); a.scene = r.scene; a.pace = r.pace; a.berth = if (r.berth[0].isNaN()) null else r.berth
        a.meCode = if (r.scene?.meAway == true || r.phase.ordinal in 1..4 || r.phase.ordinal >= 6) jobLook() else ""; a.paraCode = run.para
        a.nurseCode = if (r.careLevel >= 5) run.doctorAboard else if (r.careLevel >= 4 || r.call?.code == com.blazebaal.venice.core.TriageCode.RED) run.nurse else ""; a.patientCode = run.patient
        val rescue = r.scene?.rescue != false; for (i in 0..1) a.otherCodes[i] = if (!rescue) run.doctors[i] else if (i < (r.call?.relatives ?: 0) && !(i > 0 && Settings.simple)) run.kin[i] else ""
    }
    /** the gondola ferries: their stages, and on a shift the gondola and everybody on her */
    private val ferry by lazy { FerryScene(ctx) { loadAtlas(it) } }
    private val oarTip = FloatArray(3)
    private val gradeK = FloatArray(7)
    /** the mooring line: thrown from the boat's stern cleat over the bricola (or the bollard on the quay), then taut with a sag */
    private fun drawRope(bm: FloatArray) {
        val sh = shift ?: return
        if (!sh.ropeOn || sh.ropeT <= 0.01f) return
        // bow line first (thrown a little earlier), then the stern line
        drawLine(bm, 3.6f, sh.ropeSide, sh.ropeX, sh.ropeY, sh.ropeZ, (sh.ropeT * 1.25f).coerceAtMost(1f))
        drawLine(bm, -3.6f, sh.ropeSide, sh.rope2X, sh.rope2Y, sh.rope2Z, ((sh.ropeT - 0.2f) * 1.25f).coerceIn(0f, 1f))
    }
    private fun drawLine(bm: FloatArray, lx: Float, sd: Float, bx: Float, by: Float, bz: Float, t: Float) {
        if (t <= 0.01f) return
        // the cleat, boat frame -> world
        val ly = sd * 1.15f; val lz = 0.95f
        val ax = bm[0] * lx + bm[4] * ly + bm[8] * lz + bm[12]; val ay = bm[1] * lx + bm[5] * ly + bm[9] * lz + bm[13]; val az = bm[2] * lx + bm[6] * ly + bm[10] * lz + bm[14]
        val n = 10
        var px = ax; var py = ay; var pz = az
        for (i in 1..n) {
            val u = i.toFloat() / n * t
            val qx = ax + (bx - ax) * u; val qy = ay + (by - ay) * u
            // the arc of the throw, settling into the sag of a rope under its own weight
            val arc = sin(PI.toFloat() * u) * (if (t < 1f) 1.6f * (1f - t) + 0.25f else 0.25f)
            val qz = az + (bz - az) * u + arc - 0.12f * sin(PI.toFloat() * i.toFloat() / n) * t
            var dx = qx - px; var dy = qy - py; var dz = qz - pz
            val l = sqrt(dx * dx + dy * dy + dz * dz); if (l < 1e-4f) continue
            dx /= l; dy /= l; dz /= l
            // y axis perpendicular to the segment (about the up direction), z axis completing the frame, both 4 cm thick
            var ex = -dy; var ey = dx; var ez = 0f; val el = sqrt(ex * ex + ey * ey)
            if (el < 1e-3f) { ex = 1f; ey = 0f } else { ex /= el; ey /= el }
            val fx = dy * ez - dz * ey; val fy = dz * ex - dx * ez; val fz = dx * ey - dy * ex
            val th = 0.035f
            ropeM.fill(0f)
            ropeM[0] = dx * l; ropeM[1] = dy * l; ropeM[2] = dz * l
            ropeM[4] = ex * th; ropeM[5] = ey * th; ropeM[6] = ez * th
            ropeM[8] = fx * th; ropeM[9] = fy * th; ropeM[10] = fz * th
            ropeM[12] = px; ropeM[13] = py; ropeM[14] = pz; ropeM[15] = 1f
            generic.mat4("uModel", ropeM); ropeBox.draw()
            px = qx; py = qy; pz = qz
        }
    }
    private val tintP by lazy { try { Program(Shaders.TINT_VS, Shaders.TINT_FS, "tint") } catch (e: Throwable) { null } }
    /** after the people are drawn: the darkened glass (blended over them) */
    private fun drawGlassWith(vp: FloatArray, model: FloatArray, cx: Float, cy: Float, cz: Float) {
        val p = tintP ?: return
        val g = taxiGlass ?: TaxiRig.glass().also { taxiGlass = it }
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        p.use(); p.mat4("uVP", vp); p.mat4("uModel", model); p.vec3("uSky", skyAmb[0], skyAmb[1], skyAmb[2]); p.vec3("uCam", cx, cy, cz)
        p.f("uDark", if (Jobs.comfortLevel() >= 4) 1f else 0f)
        g.draw()
        glDepthMask(true); glDisable(GL_BLEND)
    }
    private fun drawTaxiGlass(vp: FloatArray) {
        val mb = moored ?: return; val p = tintP ?: return
        val g = taxiGlass ?: TaxiRig.glass().also { taxiGlass = it }
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        p.use(); p.mat4("uVP", vp); p.mat4("uModel", mb.playerModel); p.vec3("uSky", skyAmb[0], skyAmb[1], skyAmb[2]); p.vec3("uCam", camX, camY, camZ)
        p.f("uDark", if (Jobs.comfortLevel() >= 4) 1f else 0f)
        g.draw()
        glDepthMask(true); glDisable(GL_BLEND)
    }
    /** the beacon where the shift wants the boat (the call, or the drop-off), and the lamps lit inside */
    private val beaconCols = mapOf("polizia" to floatArrayOf(1f, 0.12f, 0.1f), "ambulanza" to floatArrayOf(1f, 0.32f, 0.08f), "merci" to floatArrayOf(1f, 0.5f, 0.12f), "traghetto" to floatArrayOf(0.95f, 0.85f, 0.6f), "pesca" to floatArrayOf(0.15f, 0.75f, 1f))
    /** every job's destination: the ray in the job's colour, the ring on the water where to stop */
    private fun drawJobBeacon(vp: FloatArray) {
        val job = com.blazebaal.venice.jobs.JobBook.active ?: return
        if (!GameState.wpJob || !GameState.hasWaypoint() || job == "taxi") return
        // the police's stands on the boat itself, beating, and goes out as you come up to it
        val sus = if (job == "polizia") com.blazebaal.venice.jobs.PoliceRun.run?.boat else null
        if (sus != null) beacon.draw(vp, camX, camY, camZ, sus.x, sus.y, time, beaconCols[job] ?: return, ((hypot(sus.x - boat.x, sus.y - boat.y) - 30f) / 70f).coerceIn(0f, 1f) * (0.72f + 0.28f * sin(time * 5f)))
        else beacon.draw(vp, camX, camY, camZ, GameState.wpX, GameState.wpY, time, beaconCols[job] ?: return, 1f)
    }
    private fun drawTaxiBeacon(vp: FloatArray) {
        val sh = shift ?: return
        val b = sh.beacon ?: return
        beacon.draw(vp, camX, camY, camZ, b.cx, b.cy, time, taxiYellow, if (sh.phase == TaxiShift.Phase.TO_PICKUP || sh.phase == TaxiShift.Phase.RIDE) 1f else 0.45f)
    }
    // ---- the player's character at the helm (render/Driver.kt)
    private var driver: Driver? = null
    private var driverBroken = false
    /** the wheel's turn (radians, + = anticlockwise for the driver), eased towards the steering */
    private var wheelAng = 0f
    /** the steering wheel's own triangles (turned about its shaft); see loadBoat */
    private var wheelMesh: Mesh? = null
    private fun wheelModel(bm: FloatArray): FloatArray {
        // the wheel turns about its shaft in the mesh's own (unstretched) units: stretched, that is S R S^-1
        val cx = Driver.WHEEL_X * Boat.KX; val cy = Driver.WHEEL_Y * Boat.KY; val cz = Driver.WHEEL_Z
        val r = Mat4.identity()
        val ax = Driver.NX; val az = Driver.NZ; val c = cos(wheelAng); val sn = sin(wheelAng); val t = 1f - c
        // rotation about (ax, 0, az), column-major
        val m3 = floatArrayOf(t * ax * ax + c, az * sn, t * ax * az, -az * sn, c, ax * sn, t * ax * az, -ax * sn, t * az * az + c)
        val k = floatArrayOf(Boat.KX, Boat.KY, 1f)
        for (col in 0..2) for (row in 0..2) r[col * 4 + row] = m3[col * 3 + row] * k[row] / k[col]
        var m = Mat4.mul(bm, Mat4.translation(cx, cy, cz)); m = Mat4.mul(m, r)
        return Mat4.mul(m, Mat4.translation(-cx, -cy, -cz))
    }


    override fun onDrawFrame(gl: GL10?) {
        if (gone) { glClearColor(0.05f, 0.03f, 0.08f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT); return }
        if (!ready) {
            // loading: the loading screen (ScreenView) covers this; one step per frame
            glClearColor(0.05f, 0.03f, 0.08f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            try { bootFrame() } catch (e: Throwable) { GameState.bootError = "${e.javaClass.simpleName}: ${e.message}"; throw e }
            return
        }
        if (!Settings.simple && fullTodo.isNotEmpty()) { fullNext(); if (frozen) drawFrozen() else { glClearColor(0.05f, 0.03f, 0.08f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT) }; lastNs = System.nanoTime(); frameDue = 0L; return }
        // a page is open: one more frame is drawn, frozen and blurred, then nothing is rendered until it closes
        // online the world can't stop for your menu: no frozen frame, the game runs on behind it
        // (nor while it is looking for the room: frozen, it would never find it again)
        val overlay = overlayOpen() && !(Settings.online && com.blazebaal.venice.core.net.Online.room.isNotEmpty()) && !(com.blazebaal.venice.jobs.RaceRun.apart && (com.blazebaal.venice.jobs.RaceRun.place!!.isNotEmpty() || Controls.screen == Screen.RACE)) && !com.blazebaal.venice.jobs.RaceRun.going && !SelfTest.on      // (the trial run goes on behind a page: frozen, it would wait there for ever)
        if (frozen && !overlay) {
            frozen = false; GameState.frozen = false; frameDue = 0L
            lastNs = System.nanoTime()
            // the fleet catches up by itself (LiveBoats measures the real time that went by)
        }
        wire()
        if (frozen) { drawFrozen(); return }
        val workStart = System.nanoTime()
        Bench.frameBegin()
        try { frameBody() } catch (e: Throwable) { if (camShot < 0) throw e; camsBroken = true; android.util.Log.e("Venice", "city camera", e) } finally { camEnd() }
        Bench.frameEnd(Controls.screen == Screen.NONE, scale, streamer.tiles.size)
        Bench.takeSwap().let { si -> if (si >= 0) try { android.opengl.EGL14.eglSwapInterval(android.opengl.EGL14.eglGetCurrentDisplay(), si) } catch (_: Exception) { } }
        if (overlay) freezeFrame()
        // hold the chosen frame rate instead of racing the display's 90/120 Hz: a phone that isn't working flat out
        // stays cool and doesn't throttle its CPU and GPU after a few minutes
        // paced on a fixed timeline (each frame due one budget after the last one was due), not "sleep whatever is
        // left": Thread.sleep rounds to whole milliseconds and the error used to land on the next frame, so frames
        // alternated short/long. A frame that is late just restarts the timeline - no catching up in a burst.
        // The target comes from Thermal (lower when the phone is hot), which also gets the frame's own work time.
        val budget = 1_000_000_000L / max(20, com.blazebaal.venice.Thermal.fps())
        val now = System.nanoTime()
        com.blazebaal.venice.Thermal.frame(now - workStart)
        frameDue = FrameTiming.deadline(frameDue, workStart, now, budget, lastBudget)
        lastBudget = budget
        // the display already refreshes at the target rate: the buffer swap waits for vsync and paces every frame
        // exactly. The timer on top wasn't locked to vsync: it drifted against it and now and then a frame missed its
        // refresh (a hitch every few seconds at a steady 60 or 120).
        if (Bench.uncap || com.blazebaal.venice.core.FramePace.vsyncPaced(com.blazebaal.venice.Thermal.displayHz, com.blazebaal.venice.Thermal.fps())) { frameDue = 0L; return }
        val wait = frameDue - now - 700_000L         // leave a little for the buffer swap
        // hand the frame to the GPU before sleeping: the last pass (the final picture) was only sent at the swap,
        // after the sleep, so the GPU sat idle while the CPU slept and the frame came late
        if (wait > 300_000L) { glFlush(); java.util.concurrent.locks.LockSupport.parkNanos(wait) }
    }
    private var frameDue = 0L
    private var lastBudget = 0L
    private var dtSmooth = 1f / 60f; private var dtDebt = 0f

    /** a known GL state at the start of every frame: whatever a pass left behind can't carry over */
    private fun resetState() {
        Program.current = 0          // whatever ran before (another view, a new context): set the next program for sure
        glDepthMask(true); glColorMask(true, true, true, true); glDisable(GL_BLEND); glDisable(GL_SCISSOR_TEST)
        glEnable(GL_DEPTH_TEST); glDepthFunc(GL_LESS); glDisable(GL_CULL_FACE)
    }

    private fun frameBody() {
        resetState()
        selectPrograms()
        val now = System.nanoTime()
        val rawDt = (now - lastNs) / 1e9f
        // the step the world moves by: frames that come a little early or late (vsync, the swap) are evened out so
        // the camera and boats glide instead of jittering; a real hitch still passes straight through. The small
        // difference is carried over (dtDebt), so over a second nothing is gained or lost against the clock.
        val ideal = 1f / max(20, com.blazebaal.venice.Thermal.fps())
        val dt = if (rawDt > ideal * 0.55f && rawDt < ideal * 1.6f && !(SelfTest.on && !SelfTest.filmDt.isNaN())) {
            dtSmooth += (rawDt - dtSmooth) * 0.2f
            val step = (dtSmooth + dtDebt * 0.1f).coerceIn(0.001f, 0.05f)
            dtDebt += rawDt - step; dtDebt = dtDebt.coerceIn(-0.05f, 0.05f); step
        } else rawDt.coerceIn(0.001f, 0.05f).let { if (SelfTest.on && !SelfTest.filmDt.isNaN()) SelfTest.filmStep() else it }
        lastNs = now; lastDt = dt
        fpsAcc += rawDt; fpsN++
        if (fpsAcc > 0.5f) {
            GameState.fps = fpsN / fpsAcc; fpsAcc = 0f; fpsN = 0
            com.blazebaal.venice.MemTrack.where = "${boat.x.toInt()},${boat.y.toInt()} ${Controls.screen} ${com.blazebaal.venice.jobs.JobBook.active}${if (StationVisit.inside) " station" else ""}${if (Settings.online) " online" else ""} ${GameState.fps.toInt()} fps"
        }
        // bad weather: the fog closes in and the render distance drops with it (fewer chunks = steady FPS)
        drawDist = if (Settings.liveWeather || Weather.override > 0) min(Settings.renderDistance, Weather.renderCap()) else Settings.renderDistance
        streamer.radius = drawDist
        streamer.nearRadius = Settings.detailRadius()
        streamer.detailDist = Settings.detailDistance
        streamer.prefetchPhysics(boat.x,boat.y)
        if (load.tick()) { android.util.Log.w("Venice", "start hangs: ${load.story()}"); com.blazebaal.venice.StartLog.hung(ctx, load.story()) }
        watchBlack(); peekTick(); streamer.rush = load.hidden && (jobGo != null || respawnHold > 0f) || StationVisit.shooting && (rooms?.plan == null || lookHold) && Controls.screen == Screen.STATION
        dealerTick(dt)
        workshopTick(dt); doorstepTick(if (Audio.paused) 0f else dt)
        if (Workshop.inside()) {
            // a workshop's hall: a place of its own (render/WorkshopScene), light, lit for the boat, the city not drawn
            Audio.menu = true
            drawWorkshop(dt)
            return
        }
        stationTick(dt); stationLook(dt); camTick(dt, rawDt); if (Controls.screen != Screen.ARMORY) armScene?.let { it.release(); armScene = null }
        // inside: the rooms alone, but for the frames that draw the city outside their windows first
        if (Controls.screen == Screen.ARMORY && !com.blazebaal.venice.ui.ArmoryView.aboard) { Audio.menu = !StationVisit.inside; drawArmory(dt); if (SelfTest.on) { SelfTest.gl("armory", ""); SelfTest.frame(dt, boat, world) }; return }
        val through = StationVisit.inside && (outLook != null || camShot >= 0); if (StationVisit.inside && rooms?.ready == true && !through) { if (camPage()) camScreen(dt) else drawStation(dt); if (SelfTest.on) SelfTest.frame(dt, boat, world); return }
        // (the dealer's showroom is drawn in the city now: drawDealerHall in the world pass, out on the lagoon)
        if (Controls.screen == Screen.CHARACTER) {
            // the character creator: a photo studio instead of the city (which keeps streaming in behind it)
            streamer.update(boat.x, boat.y, cos(boat.heading), sin(boat.heading), 2)
            GameState.tilesLoaded = streamer.tiles.size; GameState.tilesWanted = streamer.wanted
            GameState.loading = streamer.lacking
            Audio.menu = true
            drawStudio(dt)
            SelfTest.gl("studio", Controls.charLook.preset)
            if (SelfTest.on) SelfTest.frame(dt, boat, world)
            return
        } else if (studio?.holding == true) studio?.release()     // its pictures are big: let them go
        if (Controls.screen == Screen.MENU || Controls.screen == Screen.JOBS || (Controls.menuContext && Controls.screen != Screen.NONE)) {
            if (Controls.screen != Screen.JOBS) GameState.jobPeek = ""
            streamer.uploadBudgetNs = if (GameState.jobPeek.isNotEmpty()) 3_500_000L else 1_500_000L          // the city itself isn't drawn here: the pontoon of the card gets more of the frame
            // title screen: an orbiting flyover of the whole city (light model, no streaming work for it) while the
            // chunks around the start position stream in, so "Gioca" drops you straight into a loaded Venice
            streamer.update(boat.x, boat.y, cos(boat.heading), sin(boat.heading), 2)
            GameState.tilesLoaded = streamer.tiles.size; GameState.tilesWanted = streamer.wanted
            GameState.loading = streamer.lacking
            Audio.menu = true
            updateAtmosphere(dt)
            drawMenu(dt)
            SelfTest.gl("menu", "")
            if (SelfTest.on && (Controls.screen == Screen.MENU || SelfTest.shots.startsWith("jobs"))) SelfTest.frame(dt, boat, world)
            return
        }
        // on the water (not the menu's flyover, which streams for its own camera)
        adaptResolution(rawDt.coerceAtMost(0.1f)); fastProven()
        if (!Bench.scaleLock.isNaN()) scale = Bench.scaleLock
        if (!Bench.on("res70")) scale = 0.7f          // bench: what 70 % internal resolution would give
        if (!Bench.on("res75")) scale = 0.75f         // bench: Realistica's dynamic floor
        ensureTargets()
        // online, a menu doesn't stop your boat: it carries on at the throttle you left (stopping dead from 140 km/h
        // in front of the others looked broken); offline the game pauses as before
        if (camShot >= 0) camBegin()
        val paused = Controls.paused && !playingOnline() || through
        val cityDt = if (through) roomCityDt.also { roomCityDt = 0f } else 0f
        // the fatal crash plays in slow motion (the camera cuts keep real time)
        val sdt = if (paused) 0f else dt * timeScale() * com.blazebaal.venice.jobs.ArmedRun.timeK()
        updateWreck(if (paused) 0f else dt, sdt)
        time += if (through) cityDt else sdt
        // one-shot requests from the menus
        if (Controls.requestRespawn) { Controls.requestRespawn = false; boat.surge = 0f; boat.sway = 0f; boat.yawRate = 0f; findWater(true) }
        com.blazebaal.venice.jobs.RaceRun.moved?.let { m -> com.blazebaal.venice.jobs.RaceRun.moved = null; if (wreckT < 0f) { holdBoat(m[0], m[1], m[2]); boat.resetWakeContact(); Controls.lever = 0f; cameraHome(); if (Controls.cameraMode == 2) helmPitch = 0.10f } }
        if (com.blazebaal.venice.jobs.RaceRun.locked) { if (!Controls.teleportX.isNaN()) { Controls.teleportX = Float.NaN; Controls.teleportY = Float.NaN; raceNo() }; if (Controls.requestRespawn) { Controls.requestRespawn = false; com.blazebaal.venice.jobs.RaceRun.back() } }
        com.blazebaal.venice.jobs.PoliceRun.moved?.let { m -> com.blazebaal.venice.jobs.PoliceRun.moved = null; holdBoat(m[0], m[1], m[2]); boat.surge = m[3]; boat.resetWakeContact(); camYawOff = 0f; helmPitch = 0.10f; Controls.lever = 0.25f; camSX = Float.NaN }
        if (!Controls.teleportX.isNaN()) {
            com.blazebaal.venice.jobs.FishingRun.wreck()
            boat.x = Controls.teleportX; boat.y = Controls.teleportY; boat.surge = 0f; boat.sway = 0f
            Controls.teleportX = Float.NaN; Controls.teleportY = Float.NaN
            if (!Bench.teleportHeading.isNaN()) { boat.heading = Bench.teleportHeading; Bench.teleportHeading = Float.NaN; boat.yawRate = 0f }
            findWater(true); camX = boat.x - 9f; camY = boat.y
            Controls.teleportName?.let { n -> Controls.teleportName = null; if (wreckT < 0f && respawnHold <= 0f && !load.busy && streamer.firstView(boat.x, boat.y, true) < 1f) { arriveAs = arrayOf("Teletrasporto", n); cameraHome(); GameState.black = 1f; respawnHold = 1f } }
            // the navigator stays on: the route is planned again from here
            if (GameState.hasWaypoint()) { GameState.route = null; GameState.routeDraw = null; replanT = 0f; routeSeg = 0 }
        }
        if (!Controls.setSpawnX.isNaN()) {
            val sx = Controls.setSpawnX; val sy = Controls.setSpawnY; val nm = Controls.setSpawnName
            Controls.setSpawnX = Float.NaN; Controls.setSpawnY = Float.NaN
            val p = waterNear(sx, sy)
            if (p == null) Events.post("NESSUN POSTO BARCA VICINO", Events.WARN, nm)
            else {
                Settings.spawnX = p[0]; Settings.spawnY = p[1]; Settings.spawnH = p[2]; Settings.spawnName = nm; Settings.spawnCustom = true
                Settings.save(ctx)
                Events.post("PARTENZA IMPOSTATA", Events.GOOD, nm)
            }
        }
        updateAtmosphere(if (through) max(dt, cityDt) else dt)

        // ---- simulate
        val wrecked = wreckT >= 0f
        // no driving while wrecked, nor blind while the screen is black at the start
        val noHelm = wrecked || respawnHold > 0f || com.blazebaal.venice.jobs.RaceRun.held || com.blazebaal.venice.jobs.RaceRun.ashore || com.blazebaal.venice.jobs.RaceRun.film == com.blazebaal.venice.jobs.RaceRun.Film.PREVIEW || com.blazebaal.venice.jobs.FishingRun.away || police.on && (com.blazebaal.venice.jobs.PoliceRun.away || com.blazebaal.venice.jobs.RaidRun.still || com.blazebaal.venice.jobs.CrewRun.riding)
        if (SelfTest.on) SelfTest.frame(dt, boat, world) else Bench.autopilot(dt, boat.x, boat.y, boat.heading, boat.speedKmh())
        var thr = if (noHelm) 0f else Controls.throttle() * damage.power() * zones.powerFactor; var st = if (noHelm) 0f else Controls.steer()
        // the fuel: what the engine can give (coughing on the last drops, nothing when dry), the stations, the cans, the tow
        GameState.serviceBoat = svc != null; GameState.noMotor = rowing
        if (rowing) { thr = 0f; Controls.lever = 0f }
        // eyes in the scanner, hands off the wheel: the boat lies there, or sails itself the first metres after the one you chose
        if (Scope.active) {
            if (noHelm || !police.on) { Scope.abort(); com.blazebaal.venice.jobs.PoliceRun.sailed() } else { Controls.cameraMode = 2; thr = 0f; st = 0f; Controls.lever = 0f; camYawOff = 0f; helmPitch = 0.05f
                if (Scope.driving && !paused) { com.blazebaal.venice.jobs.PoliceRun.sailing(sdt, boat, sailed); thr = sailed[0]; st = sailed[1] }; scopeThr = if (Scope.driving) thr else 0f }
        } else if (scopeThr != 0f) { if (scopeThr > 0f && police.on) Controls.lever = min(scopeThr, 0.45f); scopeThr = 0f }        // yours again, still under way
        thr *= com.blazebaal.venice.jobs.RaceRun.launch
        thr *= fuelTick(dt, if (paused) 0f else sdt, thr, !noHelm)
        dashTick(dt, thr)
        if (!paused) {
            boat.trim = Controls.trim
            run {
                // the workshop's extras on the boat you drive: the power lift (its HUD arrows, the physics) and the lights
                val am = BoatGarage.activeModel(); val amods = BoatGarage.modsOf(am.id)
                val hasJ = !bigBoat && WorkshopCatalog.loaded && amods.level("power_lift") > 0 && !WorkshopCatalog.engineOf(am, amods).first.inboard
                Controls.hasJack = hasJ; boat.hasJack = hasJ
                boat.tabKit = if (!bigBoat && !rowing && svc == null && WorkshopCatalog.loaded && TrimTabs.of(am.id) != null) amods.level(TrimTabs.ID) else 0
                // the hydraulic ram: 14 cm in about 9 s
                val want = if (hasJ) Controls.jackPct / 100f else 0f
                boat.jack += (want - boat.jack).coerceIn(-dt / 9f, dt / 9f)
                boat.engineRunning = Controls.engineOn && !rowing && (svc != null || !Fuel.dry)
                GameState.propVent = boat.ventilation
                boat.outboard = !bigBoat && !rowing && ambArt == null && cargoArt == null && svc == null && (am.id == "starter" && !WorkshopCatalog.loaded || !WorkshopCatalog.loaded || !WorkshopCatalog.engineOf(am, amods).first.inboard); Controls.hasTilt = boat.outboard; if (!boat.outboard) Controls.tiltPct = 0
                boat.tilt = Controls.tiltPct / 100f
                // the rams of the trim and the tilt: heard while they work
                ramT -= dt; if (boat.rams != 0 && !noHelm) { if (ramT <= 0f) { ramT = 0.42f; Audio.event(Audio.EV_RAMS, if (Controls.tiltPct > 0) 1f else 0.6f, boat.x, boat.y, boat.rams.toFloat()) } } else if (ramT < 0f) ramT = 0f
                // the prop in the air: said once, plainly (again only after it has been back in the water a while)
                outT = if (boat.ventilation > 0.55f && Controls.engineOn && boat.outboard) min(0.6f, outT + dt) else max(0f, outT - dt * (if (boat.ventilation < 0.1f) 2f else 0f)); beepT -= dt
                if (outT > 0.25f && !GameState.propOut) { GameState.propOut = true; if (beepT <= 0f) { beepT = 3f; Audio.event(Audio.EV_BEEP, 1f); if (Controls.tiltPct > 0 && !tiltTold) { tiltTold = true; Events.post("MOTORE ALZATO", Events.WARN, "tieni premuto il trim in giù per riportare l'elica in acqua", cooldownMs = 0, life = 5000L) } } } else if (outT <= 0f) GameState.propOut = false
                // Power saving: said once a session, it halves what the phone can do (60 Hz screen, GPU clock capped)
                if (com.blazebaal.venice.Thermal.powerSave && !powerSaveSaid && tripTime > 4f) { powerSaveSaid = true; Events.post("RISPARMIO ENERGETICO ATTIVO", Events.WARN, "schermo a 60 Hz e grafica più lenta: disattivalo per giocare fluido", cooldownMs = 0, life = 6000L) }
                Controls.hasLights = bigBoat && !rowing || WorkshopCatalog.loaded && (amods.level("nav_lights") > 0 || amods.level("spot_bar") > 0 ||
                    amods.level("ambient") > 0 || amods.inGroup("led_sub") != null)
            }
            boat.weatherWaves = if (Settings.liveWeather || Weather.override > 0) Weather.waveFactor() else 1f
            tripTime += sdt
            val ox = boat.x; val oy = boat.y
            boat.marsh = world.marsh(boat.x, boat.y)
            boat.taxiHull = taxiMode; boat.hullL = svc?.let { it.length * 0.4f } ?: 0f; boat.hullB = svc?.let { it.beam * 0.5f } ?: 0f
            // the launch and the ambulance collide with their own length and beam (a bow used to go two metres into what it hit)
            if (police.on) { boat.hitL = 1.45f; boat.hitB = 1.42f } else if (ambArt != null) { boat.hitL = 1.55f; boat.hitB = 1.42f } else if (cargoArt != null) { boat.hitL = 1.95f; boat.hitB = 1.6f } else { boat.hitL = 1f; boat.hitB = 1f }
            Bench.sec(17)
            if (!wrecked && !rowing && !com.blazebaal.venice.jobs.CrewRun.riding && shift?.auto == null && !Dealer.scripted() && !Workshop.scripted() && !Fuel.Stop.scripted()) { val n = physicsSteps(sdt); for (k in 0 until n) boat.update(sdt / n, if (Controls.engineOn) thr else 0f, st, world);
                // put in the water behind the loading screen: three seconds of floating at once, so that nobody sees it find its height (the lagoon stood in the hold of the cargo boat)
                if (respawnHold <= 0f) afloat = false else if (!afloat && load.phase == StartLoad.Phase.SETTLING) { afloat = true; val x = boat.x; val y = boat.y; val h = boat.heading; repeat(90) { boat.update(1f / 30f, 0f, 0f, world); boat.x = x; boat.y = y; boat.heading = h; boat.surge = 0f; boat.sway = 0f; boat.yawRate = 0f } } }
            else { boat.time += sdt; boat.resetWakeContact() }
            // the performance test: the physics did its work, the place is the track's
            Bench.rail()?.let { q -> boat.x = q[0]; boat.y = q[1]; boat.heading = q[2]; boat.surge = Bench.railSpeed; boat.sway = 0f; boat.yawRate = 0f }
            // the hurt zones: a stove-in bow drags (less top speed), a bent side pulls the boat towards it
            if (!wrecked && Settings.damage && zones.worst < 99.5f) {
                if (boat.surge > 0f && zones.speedFactor < 0.999f) boat.surge -= boat.surge * sdt * (1f - zones.speedFactor) * 0.6f
                boat.heading += zones.pull * boat.surge * sdt
            }
            // the engine wears with the hours at high revs, faster on a tuned engine (the workshop's "revisione motore")
            if (!wrecked && !Workshop.scripted() && !bigBoat && abs(thr) > 0.6f && Controls.engineOn) wearEngine(sdt * abs(thr))
            Bench.sec(0)
            // the hurt engine smokes from under its cover (or what's left of it)
            if (damage.hits >= 2 && !wrecked) {
                val bmm = boatModel(); val e = objToWorld(bmm, -0.32f, 0f, if (damage.cowlLost) 0.6f else 1.0f)
                val c = cos(boat.heading); val sn = sin(boat.heading)
                if (!exploded) blast.engineSmoke(sdt, e[0], e[1], e[2], boat.surge * c - boat.sway * sn, boat.surge * sn + boat.sway * c, damage.smokeHealth)
            }
            blast.quality = if (Settings.simple) 0.45f else 1f; remoteBlast.quality = blast.quality; fx.quality = blast.quality; live.simple = Settings.simple; decals.simple = Settings.simple   // spray/rooster droplets scale with the blast puffs in Semplice
            if (blast.active || remoteBlast.active) {
                val wv = if ((Settings.liveWeather && Weather.live) || Weather.override > 0) Weather.windVecInto(windScratch) else windScratch.also { it[0] = 2.5f; it[1] = 1.2f }
                if (blast.active) blast.update(sdt, wv[0], wv[1], solidFn)
                if (remoteBlast.active) remoteBlast.update(dt, wv[0], wv[1], solidFn)   // real time: our slow motion is ours alone
                for (sp in blast.splashes) { fx.burst(sp[0], sp[1], sp[2]); Audio.event(Audio.EV_SPLASH, 1f + sp[2] * 2f) }
                blast.splashes.clear()
                for (sp in remoteBlast.splashes) { fx.burst(sp[0], sp[1], sp[2]); Audio.event(Audio.EV_SPLASH, 1f + sp[2] * 2f) }
                remoteBlast.splashes.clear()
            }
            remoteShake = max(0f, remoteShake - sdt * 1.4f)
            // damage switched off in the settings: the boat is whole again, nothing smokes
            if (!Settings.damage && !bigBoat && wreckT < 0f && (damage.hits > 0 || !parts.all || parts.glass || dentedAny || dentN > 0)) restoreBoat()
            if (parts.check(wreckT >= 0f || exploded, bigBoat)) { mendOwn(); android.util.Log.e("Venice", "her hull was gone"); SelfTest.fault("her hull was gone, and nobody had blown her up") }
            if (dirtyChunk.isNotEmpty()) { bodyData?.let { bd -> bodyMesh?.update(bd) }; dirtyChunk.clear() }
            damage.hitFlash = max(0f, damage.hitFlash - sdt * 1.5f)
            GameState.hits = damage.hits; GameState.healthFlash = damage.hitFlash
            weed(sdt)

            navigate(sdt)
            taxiTick(sdt)
            jobShiftTick(dt)
            val JX = "Venice"
            cargoSafe("job") { cargoTick(sdt) }
            try { ambulanceTick(sdt) } catch (e: Throwable) { android.util.Log.e(JX, "ambulance", e); jobFault() }
            // the traghetto: only the oar moves the gondola (core/Rowing has her physics, the motorboat's don't run)
            try {
                if (com.blazebaal.venice.jobs.TraghettoRun.on) ferry.bladeTip(oarTip)
                com.blazebaal.venice.jobs.TraghettoRun.tick(sdt, boat, fx, oarTip, ctx)
                ferry.update(com.blazebaal.venice.jobs.TraghettoRun.run?.takeIf { com.blazebaal.venice.jobs.TraghettoRun.on }, boat.x, boat.y, boat.heading, boat.time, boat.waveAmp, jobLook(), Look.decode(Settings.character).preset, Settings.simple, sdt)
            } catch (e: Throwable) { android.util.Log.e(JX, "traghetto", e); jobFault() }
            Station.duty = com.blazebaal.venice.jobs.PoliceRun.on; com.blazebaal.venice.jobs.StationRun.world = world
            try { com.blazebaal.venice.jobs.PoliceRun.tick(sdt, boat, physicsSteps(sdt), world, ctx); com.blazebaal.venice.jobs.PoliceRun.auto?.let { a -> holdBoat(a.x, a.y, a.h) }
                com.blazebaal.venice.jobs.PoliceRun.mission?.fire?.let { f -> if (hypot(f[0] - boat.x, f[1] - boat.y) < 500f) blast.engineSmoke(sdt, f[0], f[1], 1.1f, 0f, 0f, 8f) }
                police.smoke()?.let { e -> com.blazebaal.venice.jobs.PoliceRun.shown?.let { p -> blast.engineSmoke(sdt, e[0], e[1], e[2], cos(p.boat.heading) * p.boat.surge, sin(p.boat.heading) * p.boat.surge, if (p.armed != null && p.engine <= 0f) min(38f, 8f + p.armed!!.goneT * 0.9f) else p.engine * 55f) } } }
            catch (e: Throwable) { android.util.Log.e(JX, "police", e); jobFault() }
            try { if (com.blazebaal.venice.jobs.FishingRun.solid == null) com.blazebaal.venice.jobs.FishingRun.solid = world::solid; com.blazebaal.venice.jobs.FishingRun.tick(sdt, boat.x, boat.y, boat.heading, boat.surge, boat.time, boat.waveAmp, ctx); com.blazebaal.venice.jobs.FishingRun.hold(boat) }
            catch (e: Throwable) { android.util.Log.e(JX, "fishing", e); jobFault() }
            if (boat.splash > 1.5f) Audio.event(Audio.EV_SPLASH, boat.splash)
            distance += hypot(boat.x - ox, boat.y - oy)
            fx.update(sdt, boat, if (Controls.engineOn && shift?.auto == null) thr * (1f - boat.ventilation) else 0f, playerProp)

        }
        LiveBoats.away = com.blazebaal.venice.jobs.RaceRun.apart; if (com.blazebaal.venice.jobs.RaceRun.apart && Obstacles.boats.isNotEmpty()) Obstacles.boats = emptyList()
        LiveBoats.playerX = boat.x; LiveBoats.playerY = boat.y
        live.players = if (net?.online == true) everybody.map { floatArrayOf(it.second[0], it.second[1]) } else emptyList()
        live.update(if (through) cityDt else if (paused) 0f else dt, camX, camY)
        moored?.keep = if (cams != null) CityCams.eyes else emptyList(); moored?.update(camX, camY, if (camShot >= 0) min(150f, mooredDist()) else mooredDist())
        npcBoats?.let { nb ->
            npcHourT -= dt
            if (npcHourT <= 0f) { npcHourT = 30f; npcHour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
            // the siren (police chase, ambulance on a run): the traffic gives way
            val sirenOn = Audio.siren || com.blazebaal.venice.jobs.PoliceRun.sirenOn || com.blazebaal.venice.jobs.AmbulanceRun.sirenOn
            // a chase with guns: everybody gets out of its way too, wherever in the city this phone is
            val hot = if (sirenOn) null else com.blazebaal.venice.jobs.RaidRun.hot()
            nb.sirenX = if (sirenOn) boat.x else hot?.x ?: Float.NaN; nb.sirenY = if (sirenOn) boat.y else hot?.y ?: Float.NaN
            nb.eyes = if (cams != null) CityCams.eyes else emptyList(); nb.see = if (Settings.simple) (if (net?.online == true) 420f else 330f) else if (Settings.quality <= Settings.PERFORMANCE) 420f else NpcRunner.SEE; nb.here = net?.inside == null && !StationVisit.inside && !exploded
            nb.want = if (Settings.simple) 9 else if (Settings.quality <= Settings.PERFORMANCE) 12 else 15; nb.look = boat.heading + camYawOff; nb.hour = GameState.hourOverride.let { h -> if (h >= 0f) h else -1f }
            val on = net?.online == true; nb.myId = if (on) net!!.myId else -1
            nb.input(boat.x, boat.y, boat.heading, boat.surge, if (on) remotes.filter { it.second[9] <= 0.5f }.map { (_, q) -> floatArrayOf(q[0], q[1], q[3], cos(q[3]) * q[6], sin(q[3]) * q[6]) } else emptyList())
            // pressed by a boat for more than a moment (it came on slowly, no bang): it stops all the same, and as
            // long as we touch it keeps stopping - an NPC never shoves us along the canal
            npcPress = if (boat.contact >= 10) npcPress + dt else max(0f, npcPress - dt * 0.5f)
            if (boat.impact > 1f || (boat.contact >= 10 && npcPress > 0.25f)) nb.rammed(boat.x, boat.y, max(1f, boat.impact))
            // last resort (a boat that somebody else's phone has, on a bad line): after a
            // second and a half of being pushed, our hull lets moving boats through until they've passed
            if (npcPress > 1.5f) boat.ghostMoving = true else if (npcPress < 0.6f) boat.ghostMoving = false
            run {   // a patrol: the traffic minds the limits; a boat stopped is the police's until it is let go
                val pr = com.blazebaal.venice.jobs.PoliceRun; nb.law = police.on; pr.mayTake = true
                if (pr.taking >= 0 && pr.taking != takenId) { takenId = pr.taking; nb.take(takenId) }
                if (takenId >= 0) pr.shown?.let { if (it.call.npc == takenId) nb.place(takenId, it.boat.x, it.boat.y, it.boat.heading, it.boat.surge) }
                pr.giving?.let { (id, q) -> pr.giving = null; pr.taking = -1; takenId = -1; nb.give(id, q[0], q[1], q[2], q[4]); goingId = id; goingP = q; goingT = 0f; goingSeen = false; q[5] = ((q.size - 6) / NpcBoats.RIDER_F).toFloat() }
                // seized, or its people taken in: it is not there any more
                goneT = if (takenId >= 0 && pr.run == null && pr.shown == null) goneT + dt else 0f; if (goneT > 2f) { nb.drop(takenId); if (pr.taking == takenId) pr.taking = -1; takenId = -1 }
                if (nb.refused >= 0) { if (nb.refused == takenId) { takenId = -1; pr.lost() }; nb.refused = -1 }
                if (!police.on) takenId = -1
            }
            nb.sample(npcPoses, npcIds, npcSizes); if (com.blazebaal.venice.jobs.RaceRun.apart) { npcPoses.clear(); npcIds.clear(); npcSizes.clear() }      // (nobody else on the water of a race)
            if (takenId >= 0) { val i = npcIds.indexOf(takenId); if (i >= 0) { npcIds.removeAt(i); npcPoses.removeAt(i); npcSizes.removeAt(i) } }
            if (com.blazebaal.venice.jobs.CrewRun.riding) com.blazebaal.venice.jobs.PoliceRun.shown?.call?.npc?.let { t -> val i = npcIds.indexOf(t); if (t >= 0 && i >= 0) { npcIds.removeAt(i); npcPoses.removeAt(i); npcSizes.removeAt(i) } }      // (his phone has taken it out of the traffic)
            for ((id, q) in SelfTest.extra) { npcPoses.add(q); npcIds.add(id); npcSizes.add(floatArrayOf(4f, 2f)) }
            if (goingId >= 0) goingOn(if (paused) 0f else dt)
            run {   // ambulance / police / fire boats for the map badges, 4 times a second
                val nowNs = System.nanoTime()
                if (nowNs - emergAt > 250_000_000L) {
                    emergAt = nowNs
                    val vs = moored?.catalog?.variants
                    val out = ArrayList<GameState.Emerg>()
                    if (vs != null) for (p in npcPoses) {
                        val v = vs.getOrNull(p[3].toInt()) ?: continue
                        val k = com.blazebaal.venice.ui.MapIcons.kindOf(v.model)
                        if (k >= 0) out.add(GameState.Emerg(p[0], p[1], p[2], k))
                    }
                    GameState.emergency = out
                }
            }
            // the police job's suspect, one more boat of the traffic
            // (its hull is drawn by render/PoliceScene: here only for its wake, its spray, its lights - and for the others in the room)
            if (police.on) patrolPoses(npcPoses, npcIds, npcSizes)
            scenePoses(npcPoses, npcIds, npcSizes); raceSafe("crowd") { crowdPoses(npcPoses, npcIds, npcSizes) }
            raidSafe("poses") { raidPoses() }
            com.blazebaal.venice.jobs.PoliceRun.shown?.let { p -> suspectPose(p)?.let { npcPoses.add(it); npcIds.add(990001); npcSizes.add(suspectSize) } }
            sameOwn()
            moored?.let { mb -> mb.sameId = 990001; mb.sameAs = com.blazebaal.venice.jobs.PoliceRun.shown?.call?.npc ?: -1; if (police.hullFrame == null) police.hullFrame = { q, m, now -> mb.catalog.variants.getOrNull(q[3].toInt())?.also { v -> mb.frameOf(q, v, boat.time, boat.waveAmp, m, 990001); mb.ride(990001)?.into(now, asin(m[6].coerceIn(-1f, 1f)), asin(m[2].coerceIn(-1f, 1f)), q[4]) } }; if (mb.aboard == null) mb.aboard = { folk.folkOf(it) ?: police.folkOf(it) } }
            moored?.hiddenId = if (police.hullReady) 990001 else -1
            moored?.damageOn = Settings.damage; moored?.trafficIds = npcIds; moored?.traffic = npcPoses   // same GL thread: no copy needed, refilled before next use
            Obstacles.npc = if (com.blazebaal.venice.jobs.RaceRun.apart) emptyList() else nb.boxes()
        }
        Bench.sec(18)
        updateNet(); sameSolid(); versions(dt); raceTick(dt, paused)
        moored?.let { mb -> mb.ride(if (paused) 0f else dt, camX, camY, boat.time, boat.waveAmp); mb.playerWheel = wheelAng
            if (!paused) mb.inTheWay(dt, boat.x, boat.y, abs(boat.surge)) { x, y -> Audio.event(Audio.EV_HORN, 1f, x, y, Audio.HORN_SMALL) } }
        raidSafe("folk") { moored?.let { mb -> folk.update(if (paused) 0f else dt, npcIds, npcPoses, mb, boat.time, boat.waveAmp, camX, camY, if (police.on && Scope.active) com.blazebaal.venice.jobs.PoliceRun.lock?.id ?: -1 else -1, if (com.blazebaal.venice.jobs.RaidRun.marks.isNotEmpty() || StationVisit.on) 0 else peopleRoom(dt)); mb.bodied = folk.shown; MooredBoats.SEEN_M = if (Settings.simple) 245f else 410f; if (mb.personPaint == null) mb.personPaint = { id, k, v -> com.blazebaal.venice.jobs.NpcPeople.let { n -> n.paint(id, n.of(id, v.hp.toInt(), v.len), k, com.blazebaal.venice.core.PoliceFleet.isPolice(v.model)) } } } }
        raidSafe("crew") { com.blazebaal.venice.jobs.CrewRun.let { c -> if (c.shift == null) c.shift = { aboard(it) }; c.tick(dt, boat, everybody) }; if (com.blazebaal.venice.jobs.CrewRun.jump) { com.blazebaal.venice.jobs.CrewRun.jump = false; GameState.black = 1f; respawnHold = 6f; arriveAs = arrayOf(if (com.blazebaal.venice.jobs.CrewRun.riding) "Sali a bordo" else "Torni alla tua barca", ""); cameraHome(); com.blazebaal.venice.jobs.CrewRun.walk?.let { w -> respawnHold = 10f; camYawOff = LiveBoats.wrap(w.face(boat.x, boat.y) - boat.heading) } } }
        raidSafe("run") { com.blazebaal.venice.jobs.RaidRun.eyeAt.let { e -> e[0] = camX; e[1] = camY }; if (com.blazebaal.venice.jobs.StationRun.variantOf == null) moored?.catalog?.let { cat -> com.blazebaal.venice.jobs.StationRun.variantOf = { m, sd -> Station.variant(cat, null, m, sd) } }; if (!paused) com.blazebaal.venice.jobs.RaidRun.tick(sdt, boat, world, ctx, everybody); if (police.on) moored?.let { mb -> mb.playerVehicle = svc?.model ?: "taxi"; mb.posePlayer(boat.x, boat.y, boat.heading, boat.surge, boat.time, boat.waveAmp) }; raid.update(if (paused) 0f else dt, camX, camY, if (police.on) gunfight else null); com.blazebaal.venice.jobs.RaidRun.let { q -> if (q.quiet != 0 && !q.dressed) q.raid?.let { rd -> if (rd.id == q.quiet && raid.ready(rd)) q.dressed = true } }; if (!paused) raid.smokes { x, y, z, vx, vy -> if (hypot(x - camX, y - camY) < 400f) blast.engineSmoke(sdt, x, y, z, vx, vy, 20f) } }
        Bench.sec(0)
        gulls?.let { gl ->
            val w = if ((Settings.liveWeather && Weather.live) || Weather.override > 0) Weather.windVecInto(windScratch) else windScratch.also { it[0] = 2.5f; it[1] = 1.2f }
            gl.shoal = if (fishing.on) fishing.shoals.gulls() else null
            gl.update(if (through) cityDt else if (paused) 0f else dt, camX, camY, boat.x, boat.y, abs(boat.surge), ((0.11f - boat.waveAmp) / 0.075f).coerceIn(0f, 1f), w[0], w[1], LiveBoats.audio)
            for (c in gl.calls) Audio.event(if (c.size > 3 && c[3] > 0.5f) Audio.EV_SWALLOW else Audio.EV_GULL, c[2], c[0], c[1])
            gl.calls.clear()
        }
        updateTown(dt)
        if (!paused) { Bench.sec(19); advanceWakes(sdt); Bench.sec(0); watchEvents(sdt) }
        moored?.taxiPhysics = if (taxiMode && shift?.auto == null || svc != null) boat else null
        if (!through) feedAudio(paused)
        GameState.x = boat.x; GameState.y = boat.y; GameState.heading = boat.heading; GameState.speedKmh = boat.speedKmh()
        GameState.distanceM = distance.toFloat()
        topKmh = max(topKmh, boat.speedKmh()); GameState.topSpeedKmh = topKmh; GameState.tripSeconds = tripTime
        GameState.boatPitch = boat.pitch; GameState.porpoising = boat.porpoise

        // ---- camera: zoomed in when slow, pulled back (and wider) as the speed builds up
        // look around: drag left/right to swing round the boat (profile, bow on); hold it there as long as you like,
        // let go and after ~5 s it eases back behind the boat
        if (Controls.camYawDelta != 0f || Controls.camPitchDelta != 0f || Controls.camHeld) camTouchT = time
        if (police.on && police.swimming) { police.lookBy(Controls.camYawDelta * Settings.cameraSensitivity); camYawOff = 0f } else camYawOff += Controls.camYawDelta * Settings.cameraSensitivity
        Controls.camYawDelta = 0f
        // whoever rides looks where he looks: the boat turns under him, not his view (his body follows, core/Fighter.deck). Seated beside the driver it goes with the boat
        // and with a gun up everybody does, at the wheel too (core/AimHold)
        val armed = (com.blazebaal.venice.jobs.ArmedRun.gun?.let { it.wanted || it.up > 0.05f } == true); camYawOff = aimHold.step(Controls.cameraMode == 2 && police.talk <= 0f && (armed || com.blazebaal.venice.jobs.CrewRun.riding && !com.blazebaal.venice.jobs.CrewRun.sitting), boat.heading, camYawOff)
        // sitting down beside the driver, or getting up again: you look ahead
        com.blazebaal.venice.jobs.CrewRun.let { if (it.riding && it.sitting != rideSat && Controls.cameraMode == 2 && !armed) { camYawOff = 0f; helmPitch = 0f }; rideSat = it.riding && it.sitting }
        // over on the other boat your eyes go with your body: where you were looking aboard counts no more, only what the finger adds
        if (com.blazebaal.venice.jobs.CrewRun.riding && police.talk > 0f && time - camTouchT > 0.6f) { val q = exp(-dt * 4f); camYawOff *= q; helmPitch *= q }
        camYawOff = LiveBoats.wrap(camYawOff)
        // from the helm too the view goes all the way round, like outside: the head turns with it up to its limit and,
        // past straight behind, swings over to look over the other shoulder (the same wrap as the outside camera)
        // ---- the player at the helm: posed now, so the helm view sits exactly in their eyes this frame
        wheelAng += (st * 1.7f - wheelAng) * (1f - exp(-dt * 7f))
        Bench.sec(20)
        police.blown = exploded; raid.blown = exploded; policeSafe("update") { if (police.on) moored?.let { mb -> mb.playerVehicle = svc?.model ?: "taxi"; mb.posePlayer(boat.x, boat.y, boat.heading, boat.surge, boat.time, boat.waveAmp); police.boarderLook = ::boarderLook; police.selfLook = ::mineOnDuty; police.update(if (paused) 0f else dt, mb.playerModel, wheelAng, thr, jobLook(), seenFn) }
        else { police.release(); heli.release(); gunfight.release(); paneGlass.release() }
        stationSafe("fuel boats") { fuelBoats.update(camX, camY, boat.time, boat.waveAmp) }
        stationSafe("update") { station.update(if (paused) 0f else sdt, camX, camY) }
        sceneSafe("update") { scenes.update(if (paused) 0f else sdt, if (camShot >= 0) camPose[0] else camX, if (camShot >= 0) camPose[1] else camY, java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) + 1, police.landM, police.benchReady, ::dressOf) { police.held = it }; scenes.smoke()?.let { f -> blast.engineSmoke(sdt, f[0], f[1], 1.1f, 0f, 0f, 8f) } }
        police.solid = { x, y -> world.solid(x, y) > 0.35f }; for (w in police.wet) { fx.burst(w[0], w[1], w[2]); Audio.event(Audio.EV_SPLASH, 0.35f + w[2] * 1.4f) }; police.wet.clear()
        // his launch blows up with you in it: the same end for both, each through his own eyes
        com.blazebaal.venice.jobs.CrewRun.let { c -> if (c.riding) { if (c.wreck && !wreckSeen && wreckT < 0f && respawnHold <= 0f) { wreckSeen = true; hvx = cos(boat.heading) * boat.surge; hvy = sin(boat.heading) * boat.surge; startWreck() }; if (!c.wreck && wreckT < 0f) wreckSeen = false } else wreckSeen = false }
        raidSafe("riders") { if (exploded) crew.release() else crewFrame(if (paused) 0f else dt) }          // (after the launch has its place for this frame: they stand on it)
        if (police.on) { police.folk(if (paused) 0f else dt, boat.time, boat.waveAmp); DayFogNow(); gunTick(if (paused) 0f else sdt); heli.update(if (paused) 0f else dt, com.blazebaal.venice.jobs.PoliceRun.chasing, camX, camY, camZ) } }
        fishSafe("update") { fishing.update(if (paused) 0f else dt, boatFrame(), BoatGarage.active, if (fishing.on) driverHelm()?.seat else null, if (fishing.on) jobLook() else "", boat.time, boat.waveAmp, fx) }
        val drv = if (driverBroken || meNow().isEmpty() || exploded) null else try { driver ?: Driver(ctx).also { driver = it } } catch (e: Throwable) { android.util.Log.e("Venice", "driver", e); driverBroken = true; null }
        if (drv != null) {
            drv.want(jobLook())
            // whoever carries you looks where he looks and holds what he holds: his phone says so ten times a second (core/net/MateBody)
            val his = com.blazebaal.venice.jobs.CrewRun.let { c -> if (c.riding) c.driverWho else 0 }; val hb = if (his != 0) com.blazebaal.venice.jobs.CrewRun.body(his) else null; val lookDown = if (his != 0) hb?.pitch ?: 0.12f else if (Controls.cameraMode == 2) helmPitch else 0.12f; val lookTo = if (his != 0) hb?.look ?: 0f else camYawOff
            val says = if (his != 0) hb?.has(com.blazebaal.venice.core.net.MateBody.TALK) == true else police.on && com.blazebaal.venice.jobs.CrewRun.talkT > 0f; if (says && !saysWas && bigBoat) driverHelmSeat()?.let { q -> drv.flick(floatArrayOf(q[0] + 0.17f, q[1] + 0.12f, q[2] + 0.50f), floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 0f, 1f), true, 1.7f, 0.35f) { } }; saysWas = says
            if (his != 0) gunfight.wheelArm(drv, com.blazebaal.venice.jobs.RaidRun.gunOf(his))
            // the taxi's matrix for this very frame, before the driver and the eye are placed in it
            moored?.playerVehicle = svc?.model ?: "taxi"
            if (bigBoat) moored?.posePlayer(boat.x, boat.y, boat.heading, boat.surge, boat.time, boat.waveAmp)
            try { val pm = moored?.playerModel; drv.taxi = bigBoat && pm != null && pm[15] != 0f; drv.helm = svc?.let { Helms.service(it.model) } ?: if (drv.taxi) null else driverHelm(); drv.update(if (drv.taxi) pm!! else boatFrame(), wheelAng, lookTo, lookDown, dt, boat.surge); if (his != 0) gunfight.wheelGun(drv, his) } catch (e: Throwable) { android.util.Log.e("Venice", "driver", e); driverBroken = true; drv.release() }
        } else if (driver?.ready == true && (meNow().isEmpty() || exploded)) driver?.release()
        ambArt?.let { a -> ambSafe("people") { moored?.let { mb -> if (drv == null && svc != null) { mb.playerVehicle = svc!!.model; mb.posePlayer(boat.x, boat.y, boat.heading, boat.surge, boat.time, boat.waveAmp) }; a.wheel = wheelAng; a.pose(mb.playerModel, if (paused) 0f else dt, camX, camY) } } }
        Bench.sec(0)
        cargoArt?.let { a -> cargoSafe("people") { moored?.let { mb -> mb.playerVehicle = "trasporti"; mb.posePlayer(boat.x, boat.y, boat.heading, boat.surge, boat.time, boat.waveAmp); a.wheel = wheelAng; a.pose(mb.playerModel, if (paused) 0f else dt, camX, camY) } } }
        // from the helm: up to 60 deg up and 48 deg down (outside, the camera's height over the boat as before)
        if (Controls.cameraMode == 2) helmPitch = (helmPitch + Controls.camPitchDelta * Settings.cameraSensitivity * 1.4f).coerceIn(-1.05f, 0.84f)
        else camPitch = (camPitch + Controls.camPitchDelta * Settings.cameraSensitivity).coerceIn(0.04f, 0.72f)
        Controls.camPitchDelta = 0f
        val sceneYaw = if (cargoArt != null) com.blazebaal.venice.jobs.CargoRun.view(Controls.cameraMode == 2) else com.blazebaal.venice.jobs.AmbulanceRun.view()
        if (!sceneYaw.isNaN()) { if (time - camTouchT > 2.5f) camYawOff += (sceneYaw - camYawOff) * (1f - exp(-dt * 1.1f)) } else
        if (time - camTouchT > 5f && !com.blazebaal.venice.jobs.ArmedRun.gunOut && !(com.blazebaal.venice.jobs.CrewRun.riding && Controls.cameraMode == 2)) camYawOff *= exp(-dt * 0.9f)
        val sweep=Bench.sweepYaw(now); if(!sweep.isNaN()) camYawOff=sweep
        if (introT >= 0f && respawnHold <= 0f) {
            // the job's boat presented: from off the bow, slowly round to the usual place astern
            camYawOff = 2.5f * (1f - smooth((introT / INTRO_S).coerceIn(0f, 1f))); camSYaw = boat.heading + camYawOff; camPitch = 0.16f + 0.1f * (introT / INTRO_S)
        } else if (introT >= 0f) introT = 0f
        val yaw = boat.heading + camYawOff
        // speed feel: the camera used to pull far back as you sped up, which made 130 km/h feel like 70. Now it stays
        // low and close behind the boat, the field of view widens and the water rushes past at the screen edges.
        val sp = (boat.speedKmh() / 140f).coerceIn(0f, 1f)
        val spS = sp * sp * (3f - 2f * sp)
        val mode = Controls.cameraMode
        // the taxi is twice the runabout's length (10.2 m): from the same distance it filled the screen
        // further back than it was for every boat (more of the city in view, the HUD covers less of the boat), and a
        // good deal more for the 10 m taxi
        val big = svc?.let { 1.3f * (0.9f + 0.05f * it.length) } ?: if (taxiMode) 1.3f * 1.4f else 1.3f
        val wantDist = when (mode) { 1 -> (15f + 3f * spS) * Boat.CAM_K * big; 2 -> 0f; else -> (7.2f + 1.8f * spS) * Boat.CAM_K * big }
        val wantFov = when (mode) { 2 -> (70f + 12f * spS) * (1f - 0.38f * HandLaser.up); else -> 56f + 26f * spS }
        if (!filmFov.isNaN()) { camFov = filmFov; filmFov = Float.NaN }
        camDist += (wantDist - camDist) * (1f - exp(-dt * 1.6f))
        camFov += (wantFov - camFov) * (1f - exp(-dt * (if (HandLaser.up > 0f) 5f else 1.6f)))
        var view: FloatArray
        if (mode == 2) {
            // helm view: standing at the console, looking over the bow
            val c = cos(boat.heading); val s = sin(boat.heading)
            camX = boat.x - c * 0.9f * Boat.SCALE; camY = boat.y - s * 0.9f * Boat.SCALE; camZ = boat.z + 1.75f * Boat.SCALE
            // with a character at the helm: their eyes
            driver?.let { d -> if (d.ready && !d.eye[0].isNaN() && !driverBroken) { camX = d.eye[0]; camY = d.eye[1]; camZ = d.eye[2] } }
            ambArt?.let { a -> if (a.meAway && !a.meEye[0].isNaN()) { camX = a.meEye[0]; camY = a.meEye[1]; camZ = a.meEye[2] } }
            cargoArt?.let { a -> if (a.meAway && !a.meEye[0].isNaN()) { camX = a.meEye[0]; camY = a.meEye[1]; camZ = a.meEye[2] } }
            if (rowing) ferry.eye?.let { e -> if (!e[0].isNaN()) { camX = e[0]; camY = e[1]; camZ = e[2] } }
            camYawNow = LiveBoats.wrap(yaw - boat.heading); com.blazebaal.venice.jobs.CrewRun.lookNow = camYawNow; if (com.blazebaal.venice.jobs.CrewRun.riding) crew.eye?.let { e -> camX = e[0] + cos(yaw) * 0.09f; camY = e[1] + sin(yaw) * 0.09f; camZ = e[2]; com.blazebaal.venice.jobs.CrewRun.walk?.let { w -> gangEye[0] = camX; gangEye[1] = camY; gangEye[2] = camZ; w.eye(gangEye, gangEye2); camX = gangEye2[0]; camY = gangEye2[1]; camZ = gangEye2[2] } }
            val hp = aimHold.pitch(helmPitch, boat.pitch, com.blazebaal.venice.jobs.ArmedRun.gun?.up ?: 0f).coerceIn(-1.2f, 1.0f)
            // never over the open collar (core/NeckView), never through the cabin's ceiling
            if (com.blazebaal.venice.jobs.CrewRun.walk == null && !rowing) { val n = if (com.blazebaal.venice.jobs.CrewRun.riding) crew.neck else if (ambArt?.meAway == true || cargoArt?.meAway == true) null else driver?.takeIf { it.ready && !driverBroken }?.neck()
                if (n != null && !n[0].isNaN()) { gangEye[0] = camX; gangEye[1] = camY; gangEye[2] = camZ; NeckView.clear(gangEye, n, (if (com.blazebaal.venice.jobs.CrewRun.riding) crew.nape else driver?.nape()) ?: n, yaw, hp, (com.blazebaal.venice.jobs.ArmedRun.gun?.up ?: 0f) < 0.05f); camX = gangEye[0]; camY = gangEye[1] }
                if (police.on) moored?.playerModel?.let { m -> if (m[15] != 0f) { val a = camX - m[12]; val b = camY - m[13]; val q = camZ - m[14]; val lx0 = m[0] * a + m[1] * b + m[2] * q; val ly0 = m[4] * a + m[5] * b + m[6] * q; val lz0 = m[8] * a + m[9] * b + m[10] * q; val over = lz0 - (Aboard.roof(lx0, ly0) - 0.10f); if (over > 0f) { camX -= m[8] * over; camY -= m[9] * over; camZ -= m[10] * over } } } }
            var lx = cos(yaw) * cos(hp); var ly = sin(yaw) * cos(hp); var lz = -sin(hp)
            // a pistol up: it points where you look, drawn a little towards the engine when it is nearly there; its kick lifts the view
            com.blazebaal.venice.jobs.ArmedRun.gun?.let { g -> val a = com.blazebaal.venice.jobs.ArmedRun.a; if (g.up > 0.01f) { val e = com.blazebaal.venice.jobs.ArmedRun.eye; e[0] = camX; e[1] = camY; e[2] = camZ; moored?.playerModel?.let { pm -> if (pm[15] != 0f) gunfight.look(pm, camX, camY, camZ) }; g.yaw = LiveBoats.wrap(yaw - boat.heading); g.pitch = -hp; g.aim(boat.heading, com.blazebaal.venice.jobs.ArmedRun.barrel)
                val y2 = yaw - g.kickSide * 0.25f * Settings.shake; val p2 = hp - g.kick * 0.30f * Settings.shake; lx = cos(y2) * cos(p2); ly = sin(y2) * cos(p2); lz = -sin(p2) } else com.blazebaal.venice.jobs.ArmedRun.eye[0] = Float.NaN }
            // leaning to the police's scanner: the eyes in front of it, the look on it (render/PoliceScene.lean)
            focusK = 0f; if (police.on) policeSafe("lean") { police.lean(if (paused) 0f else dt, boat.heading, width / max(1f, height.toFloat()), if (driverBroken || exploded) null else driver); val f = police.focus; focusK = f
                if (f > 0f) { val e = police.focusEye; val a = police.focusAt; camX += (e[0] - camX) * f; camY += (e[1] - camY) * f; camZ += (e[2] - camZ) * f
                    val ax = a[0] - camX; val ay = a[1] - camY; val az = a[2] - camZ; val al = max(1e-3f, sqrt(ax * ax + ay * ay + az * az)); lx += (ax / al - lx) * f; ly += (ay / al - ly) * f; lz += (az / al - lz) * f }
                // a glance down at the hand on the switches
                if (Scope.glance > 0f) { police.at(Scope.SWITCHES[1], swAt); val gx = swAt[0] - camX; val gy = swAt[1] - camY; val gz = swAt[2] - camZ; val gl = max(1e-3f, sqrt(gx * gx + gy * gy + gz * gz)); val g = 0.42f * Scope.glance; lx += (gx / gl - lx) * g; ly += (gy / gl - ly) * g; lz += (gz / gl - lz) * g }
                // and through it: its own eye over the roof, your boat not there (PoliceScene draws nothing of it)
                if (Scope.outside) { focusK = 0f; camX = police.scopeEye[0]; camY = police.scopeEye[1]; camZ = police.scopeEye[2]; camFov = Scope.fov; lx = cos(Scope.yaw) * cos(Scope.pitch); ly = sin(Scope.yaw) * cos(Scope.pitch); lz = sin(Scope.pitch); inScope = true }
                else if (inScope) { inScope = false; camFov = wantFov } }
            if (!police.on) inScope = false
            moored?.zoom = if (Scope.outside) (0.53f / tan(Math.toRadians(camFov / 2.0).toFloat())).coerceIn(1f, 9f) else 1f
            com.blazebaal.venice.jobs.HeliOps.camera()?.let { v -> camX = v[0]; camY = v[1]; camZ = v[2]; val ax = v[3] - camX; val ay = v[4] - camY; val az = v[5] - camZ; val n = max(0.1f, sqrt(ax * ax + ay * ay + az * az)); lx = ax / n; ly = ay / n; lz = az / n }
            view = Mat4.lookAt(camX, camY, camZ, camX + lx * 10f, camY + ly * 10f, camZ + lz * 10f, 0f, 0f, 1f,sceneView)
        } else {
            val pitch = (camPitch + (if (mode == 1) 0.25f else 0f) - spS * 0.11f).coerceIn(0.03f, 1.0f)
            val k = 1f - exp(-dt * (5f + 4f * spS))
            // the free (unobstructed) camera follows smoothly; the obstacles are applied after, so they never feed
            // back into the smoothing (that was the shaking when near a wall).
            // It swings ROUND the boat: the angle is eased (the short way round, wrapped), never the position. Easing
            // the position took the camera straight through the boat when it was swung to the bow, where the
            // "boxed in" rescue kicked in and the view went mad.
            if (camSX.isNaN() || hypot(camSX - boat.x, camSY - boat.y) > 80f) { camSX = camX; camSY = camY; camSZ = camZ; camSYaw = yaw }
            camSYaw = LiveBoats.wrap(camSYaw + LiveBoats.wrap(yaw - camSYaw) * k)
            val tx = boat.x - cos(camSYaw) * camDist * cos(pitch); val ty = boat.y - sin(camSYaw) * camDist * cos(pitch)
            val tz = 1.6f * Boat.CAM_K * (if (bigBoat) 1.35f else 1f) + camDist * sin(pitch) + boat.z * 0.6f
            val prevSX = camSX; val prevSY = camSY
            camSX = tx; camSY = ty; camSZ += (tz - camSZ) * (1f - exp(-dt * 3f))
            val floor = Waves.height(camSX, camSY, boat.time, boat.waveAmp) + 0.6f
            // bridges: seen coming (where the camera will be in half a second), it eases over the deck or down under
            // the arch - whichever side of the bridge it is on - instead of cutting through it
            camBridgeT -= dt; if (camBridgeT <= 0f) camBridge = -1
            val vx = (camSX - prevSX) / max(dt, 1e-3f); val vy = (camSY - prevSY) / max(dt, 1e-3f)
            // where the camera will be in 0.5 and 1.2 s: it has time to ease down under an arch
            val zAhead = min(bridgeClear(camSX + vx * 0.5f, camSY + vy * 0.5f, camSZ, floor), bridgeClear(camSX + vx * 1.2f, camSY + vy * 1.2f, camSZ, floor))
            val zHere = bridgeClear(camSX, camSY, camSZ + camLift, floor)
            val wantLift = (if (zHere != camSZ + camLift) zHere else zAhead) - camSZ
            camLift += (wantLift - camLift) * (1f - exp(-dt * (if (wantLift < camLift) 3.5f else 1.8f)))     // down in time, back up slowly
            var ez = max(camSZ + camLift, floor)
            val hardZ = bridgeClear(camSX, camSY, ez, floor); if (hardZ != ez) ez = hardZ     // never inside a deck
            // buildings: the camera can't go inside one - it stops at the wall (the boat keeps going) and comes back
            // out gently when there's room again
            val pz = 2.6f + boat.z * 0.6f                   // above the fondamenta: only buildings stop the camera
            gatherProps(boat.x, boat.y, 30f)
            val free = armFree(boat.x, boat.y, pz, camSX, camSY, ez)
            camArm = if (free < camArm) free else camArm + (free - camArm) * (1f - exp(-dt * 2.5f))
            val armLen = hypot(camSX - boat.x, camSY - boat.y) * camArm
            camX = boat.x + (camSX - boat.x) * camArm; camY = boat.y + (camSY - boat.y) * camArm
            var cz = pz + (ez - pz) * camArm
            // boxed in against a wall: rise and look down at the boat instead of ending up inside it
            if (armLen < 3f) cz += (1f - armLen / 3f) * 3.5f
            camZ = max(bridgeClear(camX, camY, cz, floor), floor)
            // last check: the lens itself in clear air (with room for the near plane). If not - a pole, an eave, a
            // moored boat right there - pull in along the arm until it is, or rise straight above the boat.
            if (!airClear(camX, camY, camZ, CAM_R)) {
                var ok = false
                var f = 0.9f
                while (f > 0.15f) {
                    val qx = boat.x + (camX - boat.x) * f; val qy = boat.y + (camY - boat.y) * f; val qz = pz + (camZ - pz) * f + (1f - f) * 2.5f
                    if (airClear(qx, qy, qz, CAM_R)) { camX = qx; camY = qy; camZ = qz; ok = true; break }
                    f -= 0.1f
                }
                if (!ok) { camX = boat.x - cos(boat.heading) * 1.5f; camY = boat.y - sin(boat.heading) * 1.5f; camZ = boat.z + 5f
                    while (camZ > boat.z + 2.5f && insideBridge(camX, camY, camZ, 0.4f)) camZ -= 0.5f }
                camArm = min(camArm, hypot(camX - boat.x, camY - boat.y) / max(0.1f, hypot(camSX - boat.x, camSY - boat.y)))
            }
            // the last word: the camera's place relative to the boat is eased, so the rescues above (a wall, a pole, the
            // boat seen from straight above) can never make it jump from one frame to the next
            val rx = camX - boat.x; val ry = camY - boat.y; val rz = camZ - boat.z
            if (camOffX.isNaN() || hypot(rx - camOffX, ry - camOffY) > 40f) { camOffX = rx; camOffY = ry; camOffZ = rz }
            val ko = 1f - exp(-dt * 8f)
            camOffX += (rx - camOffX) * ko; camOffY += (ry - camOffY) * ko; camOffZ += (rz - camOffZ) * ko
            camX = boat.x + camOffX; camY = boat.y + camOffY; camZ = max(boat.z + camOffZ, floor)
            val shake = Settings.shake * (boat.bump * 0.05f + spS * spS * 0.028f + boat.porpoise * 0.06f + remoteShake * 0.14f)
            // swung round to the bow: look at the boat itself; straight above it: a point ahead (never a degenerate view)
            val ahead = max(3f * max(0f, cos(camYawOff)), (1f - armLen / 3f).coerceIn(0f, 1f) * 2.5f)
            chaseLook[0] = boat.x + cos(boat.heading) * ahead; chaseLook[1] = boat.y + sin(boat.heading) * ahead; chaseLook[2] = 1.2f + boat.z * 0.7f
            view = Mat4.lookAt(camX + sin(time * 40) * shake, camY, camZ + cos(time * 37) * shake, boat.x + cos(boat.heading) * ahead, boat.y + sin(boat.heading) * ahead, 1.2f + boat.z * 0.7f, 0f, 0f, 1f,sceneView)
        }
        if (wreckT >= 0f && (!wreckIn || exploded)) {
            // the WASTED shots: a cut every 1.5 s, each drifting in a little; the lens follows the action - the
            // wreck, then the middle of the flying pieces
            val wt = wreckT - (if (wreckIn) IN_S else 0f); val shot = when { wt < 1.5f -> 0; wt < 3.0f -> 1; else -> 2 }
            val q = povs[shot]; val k = 1f - 0.04f * (wt - shot * 1.5f)
            var tx = boat.x; var ty = boat.y; var tz = boat.z + 0.8f
            if (exploded) {
                var n = 0; var ax = 0f; var ay = 0f; var az = 0f
                for (pc in blast.pieces) if (hypot(pc.x - subjX, pc.y - subjY) < 40f) { ax += pc.x; ay += pc.y; az += pc.z; n++ }
                if (n > 0) { tx = subjX * 0.5f + ax / n * 0.5f; ty = subjY * 0.5f + ay / n * 0.5f; tz = max(1f, subjZ * 0.5f + az / n * 0.5f) } else { tx = subjX; ty = subjY; tz = subjZ }
            }
            val lk = 1f - exp(-dt * 6f)
            lookX += (tx - lookX) * lk; lookY += (ty - lookY) * lk; lookZ += (tz - lookZ) * lk
            camX = subjX + (q[0] - subjX) * k; camY = subjY + (q[1] - subjY) * k; camZ = subjZ + (q[2] - subjZ) * k
            camFov = if (shot == 0) 46f else 54f
            // and then round it, on and on
            if (wt >= 1.5f) { wreckOrbit.update(dt, subjX, subjY, max(0.3f, subjZ - 0.6f), camX, camY) { x, y, z -> z < 13f && world.solid(x, y) > 0.3f || insideBridge(x, y, z, 0.5f) }; val e = wreckOrbit.eye; camX = e[0]; camY = e[1]; camZ = e[2]; camFov = 52f; lookX += (subjX - lookX) * lk; lookY += (subjY - lookY) * lk; lookZ += (0.9f - lookZ) * lk } else wreckOrbit.reset()
            view = Mat4.lookAt(camX, camY, camZ, lookX + 0.001f, lookY, lookZ, 0f, 0f, 1f,sceneView)
        } else wreckOrbit.reset()
        if (Dealer.inside()) dealerScene?.let { ds ->
            // in the showroom: its own camera (render/DealerScene.updateCamera), turned into the world
            ds.updateCamera(dt)
            val c = cos(Dealer.ABS_ROT); val sn = sin(Dealer.ABS_ROT)
            val e = ds.eye; val a = ds.aim
            camX = Dealer.ABS_X + e[0] * c - e[1] * sn; camY = Dealer.ABS_Y + e[0] * sn + e[1] * c; camZ = e[2]
            val ax = Dealer.ABS_X + a[0] * c - a[1] * sn; val ay = Dealer.ABS_Y + a[0] * sn + a[1] * c
            view = Mat4.lookAt(camX, camY, camZ, ax, ay + 0.001f, a[2], 0f, 0f, 1f, sceneView)
            camFov = ds.fovDeg
            wsShiftOn = true; wsShiftX = ds.shiftX; wsShiftY = 0f
        }
        outLook?.let { l -> rooms?.plan?.outlooks?.get(l[6].toInt())?.let { o -> camX = o.x(l[0], l[1]); camY = o.y(l[0], l[1]); camZ = o.z(l[2]); val a = o.yaw(l[3]); val c = cos(l[4]); view = Mat4.lookAt(camX, camY, camZ, camX + cos(a) * c, camY + sin(a) * c, camZ + sin(l[4]), 0f, 0f, 1f, sceneView); camFov = l[5] } }
        if (camShot >= 0) { val q = camPose; camX = q[0]; camY = q[1]; camZ = q[2]; val c = cos(q[4]); view = Mat4.lookAt(camX, camY, camZ, camX + cos(q[3]) * c, camY + sin(q[3]) * c, camZ + sin(q[4]), 0f, 0f, 1f, sceneView); camFov = q[5] }
        if (Dealer.scripted() && !Dealer.inside()) {
            // the drive in (and out) at the dealer's gate: a camera on the water by the hall watching the boat
            val qx = Dealer.worldX(Dealer.FRONT + 19f, Dealer.GATE_Y - 13f); val qy = Dealer.worldY(Dealer.FRONT + 19f, Dealer.GATE_Y - 13f)
            val kq = 1f - exp(-dt * 2.2f)
            if (!dealerCamOn) { dealerCamOn = true; dealerCam[0] = camX; dealerCam[1] = camY; dealerCam[2] = camZ }
            dealerCam[0] += (qx - dealerCam[0]) * kq; dealerCam[1] += (qy - dealerCam[1]) * kq; dealerCam[2] += (4.2f - dealerCam[2]) * kq
            camX = dealerCam[0]; camY = dealerCam[1]; camZ = dealerCam[2]
            view = Mat4.lookAt(camX, camY, camZ, boat.x, boat.y + 0.001f, 1.4f, 0f, 0f, 1f, sceneView)
            camFov = 42f
        } else dealerCamOn = false
        if (Fuel.Stop.scripted()) Fuel.Stop.station?.let { st ->
            // at the pump: a camera out on the water square to the berth, looking at the boat's side, the boat left of
            // centre (the card is on the right). It glides there on springs while the boat comes alongside; casting off,
            // it glides round behind the boat into the very place the chase camera is, then hands over: no jump.
            val S = Fuel.Stop; val L = S.boatLen
            val d = 4.6f + 0.75f * L
            val sideX = st.wx(S.berthLx, st.berthY - d); val sideY = st.wy(S.berthLx, st.berthY - d); val sideZ = 2.0f + 0.12f * L
            // the aim: the boat's middle, pushed to the right of the frame by a third of the view's half-width
            val ox = st.wx(1f, 0f) - st.x; val oy = st.wy(1f, 0f) - st.y
            val aimX = boat.x + ox * d * 0.34f; val aimY = boat.y + oy * d * 0.34f; val aimZ = 1.0f
            val chaseX = camX; val chaseY = camY; val chaseZ = camZ; val chaseFov = camFov
            val w = if (S.phase == Fuel.Stop.Phase.LEAVING) smoother(S.leaveK()) else 0f
            val qx = sideX + (chaseX - sideX) * w; val qy = sideY + (chaseY - sideY) * w; val qz = sideZ + (chaseZ - sideZ) * w
            val lx = aimX + (chaseLook[0] - aimX) * w; val ly = aimY + (chaseLook[1] - aimY) * w; val lz = aimZ + (chaseLook[2] - aimZ) * w
            if (!fuelCamOn) { fuelCamOn = true; fuelCam[0] = camX; fuelCam[1] = camY; fuelCam[2] = camZ; fuelLook[0] = chaseLook[0]; fuelLook[1] = chaseLook[1]; fuelLook[2] = chaseLook[2]; fuelVel.fill(0f) }
            val sdt = dt.coerceAtMost(0.05f)
            // critically damped springs; in the handover they tighten so the last frame is the chase camera's own
            val kp = 1.8f + 6f * w * w
            fun spring(i: Int, x: Float, target: Float, k: Float): Float { fuelVel[i] += ((target - x) * k * k - 2f * k * fuelVel[i]) * sdt; return x + fuelVel[i] * sdt }
            fuelCam[0] = spring(0, fuelCam[0], qx, kp); fuelCam[1] = spring(1, fuelCam[1], qy, kp); fuelCam[2] = spring(2, fuelCam[2], qz, kp)
            fuelLook[0] = spring(3, fuelLook[0], lx, kp + 1f); fuelLook[1] = spring(4, fuelLook[1], ly, kp + 1f); fuelLook[2] = spring(5, fuelLook[2], lz, kp + 1f)
            // the very end of the handover: exactly the chase camera
            val e = ((w - 0.85f) / 0.15f).coerceIn(0f, 1f)
            camX = fuelCam[0] + (chaseX - fuelCam[0]) * e; camY = fuelCam[1] + (chaseY - fuelCam[1]) * e; camZ = fuelCam[2] + (chaseZ - fuelCam[2]) * e
            val ax = fuelLook[0] + (chaseLook[0] - fuelLook[0]) * e; val ay = fuelLook[1] + (chaseLook[1] - fuelLook[1]) * e; val az = fuelLook[2] + (chaseLook[2] - fuelLook[2]) * e
            if (e < 1f) {
                view = Mat4.lookAt(camX, camY, camZ, ax, ay + 0.001f, az, 0f, 0f, 1f, sceneView)
                camFov = 46f + (chaseFov - 46f) * w
            }
        } else if (fuelCamOn) {
            fuelCamOn = false
        }
        if (!Dealer.inside()) wsShiftOn = false
        if (Workshop.scripted() && Workshop.inside()) Workshop.current?.let { st ->
            // in the hall: its own camera (render/WorkshopScene: the arrival, the lift, the menu's shots), in the hall's
            // frame, seeded from wherever the city camera was so the move in is one continuous shot
            val ws = wsScene
            if (ws != null) {
                ws.hallToWorld(st, wsHall)
                val c = wsHall[0]; val sn = wsHall[1]; val ox = wsHall[12]; val oy = wsHall[13]
                fun toL(x: Float, y: Float) = floatArrayOf((x - ox) * c + (y - oy) * sn, -(x - ox) * sn + (y - oy) * c)
                if (!wsHallCam) {
                    wsHallCam = true
                    val e = toL(camX, camY); val a = toL(wsLook3[0], wsLook3[1])
                    ws.seedCamera(e[0], e[1], camZ, a[0], a[1], wsLook3[2])
                }
                val lbx = st.depthOf(boat.x, boat.y) + Workshop.inDoorX
                ws.updateCamera(dt, lbx, Workshop.lift)
                val e = ws.eye; val a = ws.aim
                camX = ox + e[0] * c - e[1] * sn; camY = oy + e[0] * sn + e[1] * c; camZ = e[2]
                val ax = ox + a[0] * c - a[1] * sn; val ay = oy + a[0] * sn + a[1] * c
                view = Mat4.lookAt(camX, camY, camZ, ax, ay + 0.001f, a[2], 0f, 0f, 1f, sceneView)
                camFov = 52f
                wsShiftOn = true; wsShiftX = ws.shiftX; wsShiftY = ws.shiftUp
                wsCam[0] = camX; wsCam[1] = camY; wsCam[2] = camZ; wsLook3[0] = ax; wsLook3[1] = ay; wsLook3[2] = a[2]
            }
        } else if (Workshop.scripted()) Workshop.current?.let { st ->
            wsHallCam = false
            // In: a camera on the water beside the door watching the boat go in. Out: looking at the shut door; the door
            // opens, the boat comes out, and the camera glides round behind it into the usual chase position. All of it on
            // critically damped springs (position and aim keep their velocity across the phases: no kinks), and in the
            // handover the springs hand over to the live chase camera with a smootherstep, so the last frame of the
            // cutscene IS the first frame of play: no jump, no pop.
            val chaseX = camX; val chaseY = camY; val chaseZ = camZ; val chaseFov = camFov
            val ph = Workshop.phase
            var qx: Float; var qy: Float; var qz: Float; var lx: Float; var ly: Float; var lz: Float
            when (ph) {
                Workshop.Phase.ENTERING -> {
                    // beside the door watching the boat come; as the bow reaches the door the camera moves in behind it,
                    // on the axis, through the door's middle (never through the wall), and into the hall
                    // the camera stops where it was when the beacon took the helm and turns to watch the boat go in
                    qx = wsFreeze[0]; qy = wsFreeze[1]; qz = wsFreeze[2]
                    lx = boat.x; ly = boat.y; lz = 1.4f
                }
                else -> {
                    // EXITING / HANDOVER: from the shot of the door to the chase camera, by how far the drive out has got
                    val drive = if (ph == Workshop.Phase.HANDOVER) 1f else ((Workshop.t - (Workshop.FADE_S * 0.6f + Workshop.EXIT_DOOR_S)) / Workshop.EXIT_DRIVE_S).coerceIn(0f, 1f)
                    val wPos = smoother(((drive - 0.3f) / 0.7f).coerceIn(0f, 1f))
                    val wAim = smoother((drive / 0.35f).coerceIn(0f, 1f))
                    val ox = st.wx(-24f, -8f); val oy = st.wy(-24f, -8f)
                    qx = ox + (chaseX - ox) * wPos; qy = oy + (chaseY - oy) * wPos; qz = 3.4f + (chaseZ - 3.4f) * wPos
                    lx = st.x + (boat.x - st.x) * wAim; ly = st.y + (boat.y - st.y) * wAim; lz = 2.2f + (1.3f - 2.2f) * wAim
                    lx += (chaseLook[0] - lx) * wPos; ly += (chaseLook[1] - ly) * wPos; lz += (chaseLook[2] - lz) * wPos
                }
            }
            if (!wsCamOn) { wsFreeze[0] = camX; wsFreeze[1] = camY; wsFreeze[2] = max(camZ, 1.6f) }
            val first = !wsCamOn || (ph == Workshop.Phase.EXITING && Workshop.t < 0.05f && lastWsCamPhase != Workshop.Phase.EXITING)
            if (first) {
                wsCamOn = true
                if (ph == Workshop.Phase.EXITING) { wsCam[0] = qx; wsCam[1] = qy; wsCam[2] = qz; wsLook3[0] = lx; wsLook3[1] = ly; wsLook3[2] = lz }
                else { wsCam[0] = camX; wsCam[1] = camY; wsCam[2] = camZ; wsLook3[0] = chaseLook[0]; wsLook3[1] = chaseLook[1]; wsLook3[2] = chaseLook[2] }
                wsVel.fill(0f)
            }
            lastWsCamPhase = ph
            val sdt = dt.coerceAtMost(0.05f)
            fun spring(i: Int, x: Float, target: Float, k: Float): Float {
                wsVel[i] += ((target - x) * k * k - 2f * k * wsVel[i]) * sdt
                return x + wsVel[i] * sdt
            }
            val kp = if (ph == Workshop.Phase.ENTERING) 1.6f else 2.4f
            wsCam[0] = spring(0, wsCam[0], qx, kp); wsCam[1] = spring(1, wsCam[1], qy, kp); wsCam[2] = spring(2, wsCam[2], qz, kp)
            wsLook3[0] = spring(3, wsLook3[0], lx, 3.2f); wsLook3[1] = spring(4, wsLook3[1], ly, 3.2f); wsLook3[2] = spring(5, wsLook3[2], lz, 3.2f)
            var ex = wsCam[0]; var ey = wsCam[1]; var ez = wsCam[2]
            var ax = wsLook3[0]; var ay = wsLook3[1]; var az = wsLook3[2]
            var fov = 44f
            if (ph == Workshop.Phase.HANDOVER) {
                val w = smoother((Workshop.t / Workshop.HANDOVER_S).coerceIn(0f, 1f))
                ex += (chaseX - ex) * w; ey += (chaseY - ey) * w; ez += (chaseZ - ez) * w
                ax += (chaseLook[0] - ax) * w; ay += (chaseLook[1] - ay) * w; az += (chaseLook[2] - az) * w
                fov = 44f + (chaseFov - 44f) * w
            } else if (ph == Workshop.Phase.EXITING) {
                val drive = ((Workshop.t - (Workshop.FADE_S * 0.6f + Workshop.EXIT_DOOR_S)) / Workshop.EXIT_DRIVE_S).coerceIn(0f, 1f)
                fov = 44f + (chaseFov - 44f) * smoother(((drive - 0.3f) / 0.7f).coerceIn(0f, 1f))
            }
            camX = ex; camY = ey; camZ = ez
            view = Mat4.lookAt(camX, camY, camZ, ax, ay + 0.001f, az, 0f, 0f, 1f, sceneView)
            camFov = fov
            // the last black frame of the way in: rendered from just inside the door looking out, kept for the hall
            // (WorkshopScene puts it outside its own door: the real Venice of that spot, seen through it)
            if (ph == Workshop.Phase.ENTERING && Workshop.black() > 0.96f && !wsCaptured) {
                wsCaptureNow = true; wsCaptured = true
                camX = st.wx(0.5f, 0f); camY = st.wy(0.5f, 0f); camZ = 1.9f
                view = Mat4.lookAt(camX, camY, camZ, st.wx(-40f, 0f), st.wy(-40f, 0f), 2.6f, 0f, 0f, 1f, sceneView)
                camFov = 78f
            }
        } else { wsCamOn = false; wsHallCam = false; if (Workshop.phase == Workshop.Phase.OUTSIDE) wsCaptured = false }
        var filming = false
        if (wreckT < 0f && !exploded) fishSafe("camera") {
            if (fishing.film(if (paused) 0f else dt, view, camX, camY, camZ, camFov)) {
                filming = true; val e = fishing.eye; val a = fishing.look; camX = e[0]; camY = e[1]; camZ = e[2]
                view = Mat4.lookAt(camX, camY, camZ, a[0], a[1] + 0.001f, a[2], 0f, 0f, 1f, sceneView)
                filmFov = camFov; camFov = fishing.fov
            }
        }
        // on your feet for the police: the picture is what your own eyes see (never an empty seat with somebody else walking off)
        val eyesK = if (police.on && !exploded && wreckT < 0f && !police.talkEye[0].isNaN()) police.talk * police.talk * (3f - 2f * police.talk) else 0f
        if (eyesK > 0.001f) {
            val e = police.talkEye; val d = police.talkDir; camX += (e[0] - camX) * eyesK; camY += (e[1] - camY) * eyesK; camZ += (e[2] - camZ) * eyesK
            val cy = cos(camYawOff); val sy = sin(camYawOff); val dx = d[0] * cy - d[1] * sy; val dy = d[0] * sy + d[1] * cy; val dz = d[2] - (if (mode == 2) helmPitch - 0.02f else 0f)
            val lx = -view[2] + (dx + view[2]) * eyesK; val ly = -view[6] + (dy + view[6]) * eyesK; val lz = -view[10] + (dz + view[10]) * eyesK
            if (eyesK > 0.6f && police.neck[0].let { !it.isNaN() }) { gangEye[0] = camX; gangEye[1] = camY; gangEye[2] = camZ; NeckView.clear(gangEye, police.neck, police.nape, atan2(ly, lx), asin((-lz).coerceIn(-1f, 1f)), true); val k = ((eyesK - 0.6f) / 0.4f); camX += (gangEye[0] - camX) * k; camY += (gangEye[1] - camY) * k }
            view = Mat4.lookAt(camX, camY, camZ, camX + lx * 10f, camY + ly * 10f, camZ + lz * 10f, 0f, 0f, 1f, sceneView)
        }
        val sc = scene!!
        if (mode != 2) focusK = 0f
        val sg = if (mode == 2 && !cutShot) com.blazebaal.venice.jobs.RaidRun.sight else 0f; val sz = (com.blazebaal.venice.jobs.RaidRun.gun ?: com.blazebaal.venice.jobs.ArmedRun.gun)?.let { com.blazebaal.venice.jobs.Armory.zoomNow(it) } ?: 1f; val sf = if (com.blazebaal.venice.jobs.Armory.scoped) 52f / sz else 42f / sz
        // a race's film: over the game's own camera by as much as it says
        val film = com.blazebaal.venice.jobs.RaceRun.shot; val fk = film?.get(7) ?: 0f
        val proj = Mat4.perspective(Math.toRadians((if (SelfTest.zoom > 0f) SelfTest.zoom else (camFov + (sf - camFov) * sg + (46f - camFov) * focusK + (52f - camFov) * eyesK).let { if (film != null) it + (film[6] - it) * fk else it }).toDouble()).toFloat(), sc.w.toFloat() / sc.h, if (mode == 2 || filming || eyesK > 0f) 0.1f else 0.3f, max(700f, drawDist * 1.6f),sceneProjection)
        if (wsShiftOn) { proj[8] += wsShiftX; proj[9] += wsShiftY }
        cutShot = (com.blazebaal.venice.jobs.ArmedRun.camera() ?: com.blazebaal.venice.jobs.RaidRun.camera() ?: com.blazebaal.venice.jobs.StationRun.camera() ?: FuelBoats.view)?.also { v -> camX = v[0]; camY = v[1]; camZ = v[2]; view = Mat4.lookAt(camX, camY, camZ, v[3], v[4] + 0.001f, v[5], 0f, 0f, 1f, sceneView); camSX = Float.NaN } != null
        if (film != null && fk > 0f) { val fx = -view[2]; val fy = -view[6]; val fz = -view[10]; val l = max(0.1f, sqrt((film[3] - film[0]).pow(2) + (film[4] - film[1]).pow(2) + (film[5] - film[2]).pow(2))); val dx = fx + ((film[3] - film[0]) / l - fx) * fk; val dy = fy + ((film[4] - film[1]) / l - fy) * fk; val dz = fz + ((film[5] - film[2]) / l - fz) * fk
            camX += (film[0] - camX) * fk; camY += (film[1] - camY) * fk; camZ += (film[2] - camZ) * fk; view = Mat4.lookAt(camX, camY, camZ, camX + dx * 10f, camY + dy * 10f + 0.001f, camZ + dz * 10f, 0f, 0f, 1f, sceneView); cutShot = cutShot || fk > 0.25f; if (fk > 0.98f) { camSX = Float.NaN; camYawOff = 0f } }
        filmFar = fk > 0.3f && hypot(camX - boat.x, camY - boat.y) > 45f
        run { val e = com.blazebaal.venice.jobs.RaceRun.eyeNow; e[0] = camX; e[1] = camY; e[2] = camZ; e[3] = atan2(-view[6], -view[2]) }
        outPane?.let { skyVP = Mat4.mul(proj, view); Mat4.oblique(proj, view, it) }
        val vp = Mat4.mul(proj, view,sceneVP)
        val cullYaw=atan2(-view[6],-view[2])
        cullPadding=CityFrustum.padding(if(previousCullYaw.isNaN() || camShot >= 0) 0f else LiveBoats.wrap(cullYaw-previousCullYaw),rawDt)
        previousCullYaw=cullYaw
        if (camShot < 0) publishTags(vp)
        view.copyInto(lastView); lastFovPix = (2f * tan(Math.toRadians(camFov / 2.0).toFloat())) / max(1, sc.h)

        Bench.sec(16)
        val rush = streamer.rush; val goal = if (rush && jobGo != null && streamer.hold === holdAt) holdAt else if (rush && StationVisit.shooting) streamer.hold else null; val lx = goal?.get(0) ?: camX; val ly = goal?.get(1) ?: camY
        lmHands(rush); val first = if (rush && marksUp(lx, ly) < 1f) 160f else 1e9f
        if (camShot >= 0) streamLandmarks(boat.x, boat.y, fullLandmark(), 400f) else streamLandmarks(lx, ly, fullLandmark(), drawDist, first)
        if (camShot >= 0) streamKit(boat.x, boat.y, fullLandmark()) else streamKit(lx, ly, fullLandmark())
        // nothing is drawn behind the loading screen: the whole frame is for what has to come in
        if (rush) { val until = System.nanoTime() + 10_000_000L; var n = 0; while (n++ < 6 && System.nanoTime() < until) { streamLandmarks(lx, ly, fullLandmark(), drawDist, first); streamKit(lx, ly, fullLandmark()) } }
        streamer.uploadBudgetNs = if (rush) 14_000_000L else minOf(1_500_000L, 90_000_000L / com.blazebaal.venice.Thermal.fps())
        val lead = (boat.surge / 36f).coerceIn(-1f, 1f)
        if (camShot < 0) { if (fk > 0.5f) streamer.update(camX, camY, cos(cullYaw), sin(cullYaw), 2) else streamer.update(camX, camY, cos(yaw) + lead*cos(boat.heading), sin(yaw) + lead*sin(boat.heading), if (rush) 12 else if (boat.speedKmh() > 60f) 2 else 1)
        com.blazebaal.venice.jobs.RaceRun.cityReady = !streamer.lacking && streamer.tiles.size >= min(7, streamer.wanted)
        Bench.sec(0)
        GameState.tilesLoaded = streamer.tiles.size; GameState.tilesWanted = streamer.wanted
        GameState.loading = streamer.lacking }
        if (rush) { glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, width, height); glClearColor(0f, 0f, 0f, 1f); glClear(GL_COLOR_BUFFER_BIT); return }

        val bm = boatModel(playerHull)
        Bench.sec(1)
        // Keep complete comparison samplers bound even in shadow-free modes.
        val shadowsOn = Settings.shadows && !Settings.simple
        val hullSize = if (!shadowsOn) 1 else if (Settings.quality <= Settings.BALANCED) 768 else 1024
        if (boatShadow.size != hullSize) {
            Bench.drain()
            if (cityShadow.size != (if (shadowsOn) 2048 else 1)) {
                cityShadow.release()
                cityShadow = ShadowMap(if (shadowsOn) 2048 else 1)
                shadowCx = Float.NaN
            }
            boatShadow.release(); boatShadow = ShadowMap(hullSize)
            shadowStamp = 0L
        }
        if (camShot < 0 && Settings.shadows && !Settings.simple && Bench.on("shadow")) renderCityShadow(camX + cos(yaw) * 120f, camY + sin(yaw) * 120f)
        if (camShot < 0 && Settings.shadows && !Settings.simple && !noBoat && Bench.on("boatshadow")) renderBoatShadow(bm)
        lightCanals()

        Bench.sec(8)
        // The mobile mirror uses elapsed time as well as motion. Reproject from the
        // camera that rendered it, with immediate invalidation on large changes.
        // (the mode can flip on the UI thread between ensureTargets and here: one frame with the light mirror, no crash)
        val r = refl?.takeIf { !Settings.simple } ?: reflLowTarget()
        val camMove = hypot(camX - reflCamX, camY - reflCamY) + abs(camZ - reflCamZ)
        val turn = abs(LiveBoats.wrap(yaw - reflYaw))
        val reprojection = (Settings.simple || Settings.quality <= Settings.BALANCED) && Bench.on("mirrorCache")
        val refreshMirror = MirrorSchedule.due(Settings.simple, Settings.reflectionReuse(), reflAge,
            now - mirrorTime, camMove, turn)
        // In helm mode the player can tilt in place without moving the boat.
        if (abs(view[10] - mirrorPitch) > 0.012f || abs(camFov - mirrorFov) > 0.5f) reflValid = false
        if (Settings.simple) {
            // Semplice uses the facade-only target, without a second HDR mirror.
            val rl = r
            if (Bench.on("refl") && (!reflValid || (if (reprojection) refreshMirror else camMove > 0.5f || turn > 0.02f || reflAge >= 2))) {
                rl.bind(); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                drawFacadeMirror(vp, min(140f, drawDist)); drawTown(vp, mirror, -0.05f, true)
                drawSky(vp, true)
                rl.dropDepth()
                vp.copyInto(cachedMirrorVP); mirrorTime = now; reflCamX = camX; reflCamY = camY; reflCamZ = camZ; reflYaw = yaw; mirrorPitch = view[10]; mirrorFov = camFov; reflAge = 0; reflValid = true
            } else reflAge++
        }
        else if (!reflValid || (if (reprojection) refreshMirror else reflAge >= 2 || ((camMove > 0.35f || turn > 0.012f) && reflAge >= Settings.reflectionReuse()))) {
            r.bind()
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            if (Settings.reflections && Bench.on("refl")) drawOpaque(vp, mirror, -0.05f, min(Settings.reflectionDistance(), drawDist), bm, true)
            if (Settings.reflections && Bench.on("refl")) drawTown(vp, mirror, -0.05f, true)
            drawSky(vp, true)                // after the city: only the sky pixels that are actually visible get shaded
            r.dropDepth()
            vp.copyInto(cachedMirrorVP); mirrorTime = now; reflCamX = camX; reflCamY = camY; reflCamZ = camZ; reflYaw = yaw; mirrorPitch = view[10]; mirrorFov = camFov; reflAge = 0; reflValid = true
        } else reflAge++

        // ---- main HDR scene: opaque first, then the sky only where nothing covers it (early depth rejection)
        Bench.cat(0); Bench.sec(2)
        sc.bind()
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        drawOpaque(vp, ident, -1000f, drawDist, bm, false)
        Bench.sec(13)
        if (!noBoat && !driverBroken && !com.blazebaal.venice.jobs.RaidRun.hides && !(com.blazebaal.venice.jobs.RaidRun.taking && !com.blazebaal.venice.jobs.CrewRun.riding) && !StationVisit.on && !police.helmEmpty && !fishing.feet && !inScope && ambArt?.meAway != true && cargoArt?.meAway != true && (svc == null || Helms.service(svc!!.model) != null)) driver?.let { d ->
            if (d.ready) try {
                val k = lowK()
                d.draw(vp, Controls.cameraMode == 2 && !cutShot && !com.blazebaal.venice.jobs.CrewRun.riding, sunDir, litSun(k), litSky(k), litCam(), 1f)
            } catch (e: Throwable) { android.util.Log.e("Venice", "driver", e); driverBroken = true }
            resetState()
            glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, cityShadow.tex); glActiveTexture(GL_TEXTURE0)
        }
        // the helm's working parts (the key, the buttons, the cord, the tiller) and its dashboard, live
        if (!noBoat && wreckT < 0f && !inScope && !com.blazebaal.venice.jobs.TraghettoRun.on) try {
            val hm = currentHelm()
            val pm = moored?.playerModel
            val frame = if (svc != null && currentDash() == null) null else if (taxiMode || svc != null) (if (pm != null && pm[15] != 0f) pm else null) else boatFrame()
            if (frame != null) {
                val hs = helmParts.state
                hs.kmh = boat.speedKmh(); hs.topKmh = GameState.topKmh; hs.rpm = GameState.rpm; hs.rpmMax = GameState.rpmMax
                hs.fuel = GameState.fuelFrac; hs.litres = GameState.fuelL; hs.temp = GameState.engineTemp; hs.heading = boat.heading
                hs.running = Controls.engineOn && !Fuel.dry; hs.oil = GameState.oilWarn; hs.night = DayCycle.night
                val k = lowK()
                // the key, buttons, cover, cord and tiller (the old painted panel is gone: render/DashRender draws the dash)
                helmParts.draw(vp, frame.copyOf(), hm, sunDir, litSun(k), litSky(k), dt, false)
                resetState()
                if (Bench.on("dash")) currentDash()?.let { dd ->
                    val hv = Controls.cameraMode == 2
                    run {
                        val hi = !Settings.simple && Settings.quality > Settings.PERFORMANCE
                        dash.draw(vp, frame, dd, hm, wheelAng, litCam(), sunDir, litSun(k), litSky(k), if (scene?.isHdr == false) lowK() else 1f, DayCycle.night,
                            Controls.lightsOn, dt, hv, hi, !bigBoat || svc != null)
                        vp.copyInto(tapVp); frame.copyInto(tapFrame); lastVp = tapVp; lastFrame = tapFrame
                    }
                    resetState()
                }
                glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, cityShadow.tex); glActiveTexture(GL_TEXTURE0)
            }
        } catch (e: Throwable) { android.util.Log.e("Venice", "helm parts", e) }
        cargoArt?.let { a -> if (!noBoat) { val k = lowK(); cargoSafe("people") { a.people(vp, Controls.cameraMode == 2, sunDir, litSun(k), litSky(k), litCam()) }; resetState(); glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, cityShadow.tex); glActiveTexture(GL_TEXTURE0) } }
        ambArt?.let { a -> if (!noBoat) {
            val k = lowK()
            ambSafe("people and glass") { a.people(vp, Controls.cameraMode == 2, sunDir, litSun(k), litSky(k), litCam()); resetState(); a.glass(vp, litCam(), sunDir, litSun(k), litSky(k), DayCycle.night) }
            resetState(); glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, cityShadow.tex); glActiveTexture(GL_TEXTURE0)
        } }
        if (rowing && !noBoat) {
            val k = lowK()
            ferry.drawPeople(vp, Controls.cameraMode == 2, sunDir, litSun(k), litSky(k), litCam()) { x, y, z -> sphereVisible(x, y, z, 1.2f) }
            resetState()
            glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, cityShadow.tex); glActiveTexture(GL_TEXTURE0)
        }
        if (taxiMode && !noBoat) {
            val k = lowK()
            passengers.draw(vp, sunDir, litSun(k), litSky(k), litCam(), 1f)
            resetState()
            glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, cityShadow.tex); glActiveTexture(GL_TEXTURE0)
            drawTaxiGlass(vp)
        }
        if (fishing.on && !noBoat) fishSafe("people") {
            val k = lowK()
            // under the fishmonger's lamp in the dark, and only there
            val sk = litSky(k); if (fishing.market.feet || DayCycle.night > 0.05f && fishing.workLight(stallAt)) { val e = 0.55f * k * DayCycle.night; sk[0] += e; sk[1] += e * 0.82f; sk[2] += e * 0.58f }
            fishing.people(vp, sunDir, litSun(k), sk, litCam()); resetState()
            fishing.fishes(vp, sunDir, litSun(k), sk, litCam()); resetState()
            fishing.faces(vp, litCam(), sk, DayCycle.night, 0.85f * k); resetState(); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glActiveTexture(GL_TEXTURE0)
        }
        if (scenes.any) sceneSafe("people") { val k = lowK(); scenes.draw(vp, sunDir, litSun(k), litSky(k), litCam(), DayCycle.night, k / max(0.6f, nightExposure), seenFn); resetState(); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glActiveTexture(GL_TEXTURE0) }
        if (station.on) stationSafe("people") { val k = lowK(); station.draw(vp, sunDir, litSun(k), litSky(k), litCam(), DayCycle.night, k / max(0.6f, nightExposure), seenFn); resetState(); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glActiveTexture(GL_TEXTURE0) }
        raidSafe("people") { folk.draw(vp, sunDir, litSun(lowK()), litSky(lowK()), litCam(), seenFn); crew.draw(vp, Controls.cameraMode == 2 && !cutShot, sunDir, litSun(lowK()), litSky(lowK()), litCam(), seenFn); raid.people(vp, sunDir, litSun(lowK()), litSky(lowK()), litCam(), 0f, seenFn); resetState(); glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, cityShadow.tex); glActiveTexture(GL_TEXTURE0) }
        if (police.on) policeSafe("people and glass") {
            val k = lowK()
            moored?.catalog?.variants?.let { vs -> com.blazebaal.venice.jobs.PoliceRun.watch(npcIds, npcPoses, vp, boat.x, boat.y, world, vs, dt) }; handLaser(if (paused) 0f else dt, view)
            police.scanner(if (paused) 0f else dt, vp, world, if (driverBroken || exploded) null else driver, mode == 2)
            police.screen(vp, width / max(1f, height.toFloat()), litCam(), sunDir, litSun(k), litSky(k), if (scene?.isHdr == false) lowK() else 1f, DayCycle.night); resetState()
            police.draw(vp, sunDir, litSun(k), litSky(k), litCam(), seenFn)
            resetState(); glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, cityShadow.tex); glActiveTexture(GL_TEXTURE0)
            tintP?.let { p -> glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false); p.use(); p.mat4("uVP", vp); p.vec3("uSky", skyAmb[0], skyAmb[1], skyAmb[2]); p.vec3("uCam", camX, camY, camZ); police.glass(p); heli.glass(p); glDepthMask(true); glDisable(GL_BLEND) }
            raid.glass(vp, litCam(), sunDir, litSun(lowK()), litSky(lowK()), DayCycle.night)
            if (!Scope.outside) moored?.playerModel?.let { pm -> if (pm[15] != 0f) { paneGlass.draw(vp, pm, sunDir, litSun(k), litSky(k), camX, camY, camZ, height); resetState(); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA) } }
        }
        // the windows and windscreens of the boats near by, over the people inside
        if (moored?.hasGlass == true) tintP?.let { p -> glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false); p.use(); p.mat4("uVP", vp); p.vec3("uSky", skyAmb[0], skyAmb[1], skyAmb[2]); p.vec3("uCam", camX, camY, camZ); moored?.glass(p); glDepthMask(true); glDisable(GL_BLEND) }
        glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, cityShadow.tex); glActiveTexture(GL_TEXTURE0)
        if (!driverBroken && remotes.isNotEmpty()) {
            SelfTest.gl("before the bodies", ""); try { drawRemoteDrivers(vp, dt); SelfTest.gl("the others' bodies", "") } catch (e: Throwable) { android.util.Log.e("Venice", "remote drivers", e); driverBroken = true }
            resetState()
            glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, cityShadow.tex); glActiveTexture(GL_TEXTURE0)
        }
        Bench.cat(0)
        Bench.sec(3)
        if (Bench.on("grass")) drawGrass(vp)
        if (Bench.on("gulls")) drawGulls(vp)
        drawTown(vp, ident, -1000f, false); raceSafe("public") { if (raceFans.ready) { val q = townPrograms(); glDisable(GL_CULL_FACE); glDisable(GL_BLEND); raceFans.draw(q, { u -> common(u, vp, ident, -1000f, true) }, seenFn, DayCycle.night); glActiveTexture(GL_TEXTURE0) } }
        Bench.sec(14)
        drawSky(vp, false)
        Bench.sec(if (Settings.simple) 15 else 4)
        drawWater(vp, r)
        Bench.sec(5)
        if (Bench.on("fx")) { drawWakeDecals(vp); drawSpray(vp); drawSmoke(vp) }
        drawNavLights(vp)
        if (fishing.on) fishSafe("rings") { fishing.rings(vp, litSky(lowK())) }
        if (police.on) policeSafe("beam") {
            val hh = police.theirHull(); val lamp = DayCycle.night * 0.35f; gunfight.holes(vp, moored?.playerModel ?: bm, hh?.first, police::motors, sunDir, sunCol, floatArrayOf(skyAmb[0] + lamp, skyAmb[1] + lamp, skyAmb[2] + lamp), camX, camY, camZ, raid.holed()); raid.pools(gunfight.gore); gunfight.gore.draw(vp, camX, camY, camZ, litSky(lowK()).let { q -> val u = litSun(lowK()); val w = sunDir[2].coerceIn(0f, 1f) * 0.8f; floatArrayOf(q[0] + u[0] * w + lamp, q[1] + u[1] * w + lamp, q[2] + u[2] * w + lamp) }); gunfight.fx(vp, camX, camY, camZ, DayCycle.night); resetState()
            if (heli.on) { heli.rotors(vp, skyAmb, litSun(1f), DayCycle.night, fogCol, fogDens); resetState() }
            val sh = heli.shaft(shaftA, shaftB); if (sh) for (i in 0..2) { shaft[i] = shaftA[i]; shaft[i + 3] = shaftB[i] }
            police.beam(vp, camX, camY, camZ, DayCycle.night, (fogDens / 0.012f).coerceIn(0f, 1f), if (sh) shaft else null) }
        raceSafe("light") { if (raceGlow.any) { raceGlow.draw(vp, camX, camY, camZ, fogCol, fogDens, DayCycle.night, raceNow(), seenFn); resetState() }; for (h in tvHelis) if (h.on) { h.rotors(vp, skyAmb, litSun(1f), DayCycle.night, fogCol, fogDens); resetState() } }
        drawTaxiBeacon(vp); if (com.blazebaal.venice.jobs.ArmedRun.a == null && com.blazebaal.venice.jobs.RaidRun.marks.isEmpty()) drawJobBeacon(vp)          // (a boat you are shooting at needs no column over it)
        if (rowing) { ferry.drawLine(vp, time); resetState() }
        if (Dealer.phase == Dealer.Phase.OUTSIDE && !bigBoat && hypot(boat.x - Dealer.zoneX, boat.y - Dealer.zoneY) < 900f)
            beacon.draw(vp, camX, camY, camZ, Dealer.markerX, Dealer.markerY, time, dealerTeal, 0.75f)
        // the workshops: a blue ring on the water in front of the door, only once the shutter is all the way up (no ray:
        // you are already there); it fades in, and out again as the door comes down
        for ((i, st) in Workshop.SITES.withIndex()) {
            val want = if (Workshop.phase == Workshop.Phase.OUTSIDE && !bigBoat && Workshop.door[i] >= 0.98f) 1f else 0f
            wsRing[i] = if (want > wsRing[i]) min(1f, wsRing[i] + dt / 0.6f) else max(0f, wsRing[i] - dt / 0.35f)
            if (wsRing[i] > 0.01f && hypot(boat.x - st.x, boat.y - st.y) < 400f)
                beacon.draw(vp, camX, camY, camZ, st.beaconX, st.beaconY, time, wsBlue, 0.85f * wsRing[i], column = false, radius = Workshop.BEACON_R)
        }
        drawBlast(vp); drawBlast(vp, remoteBlast)
        if (Settings.liveWeather || Weather.override > 0) { val w = Weather.windVecInto(windScratch); if (Weather.rainIntensity() > 0.01f && shelterT != boat.time) { shelterT = boat.time; shelters() }; rain.draw(vp, camX, camY, camZ, boat.time, Weather.rainIntensity(), w[0] * 0.6f, w[1] * 0.6f, fogCol, shelter) }
        if (camShot >= 0) { camTook(vp, sc); if (camPage()) camScreen(dt) else drawStation(dt, false); return }
        sc.dropDepth()

        // ---- post
        Bench.sec(6)
        glDisable(GL_DEPTH_TEST)
        val ba = bloomA!!; val bb = bloomB!!
        if (Settings.bloom && Bench.on("bloom")) {
        ba.bind(); brightP.use(); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, sc.tex); brightP.i("uTex", 0)
        glUniform2f(brightP.loc("uTexel"), 1f / sc.w, 1f / sc.h); skyTri?.draw()
        blurP.use(); blurP.i("uTex", 0)
        bb.bind(); glBindTexture(GL_TEXTURE_2D, ba.tex); glUniform2f(blurP.loc("uDir"), 1.5f / ba.w, 0f); skyTri?.draw()
        ba.bind(); glBindTexture(GL_TEXTURE_2D, bb.tex); glUniform2f(blurP.loc("uDir"), 0f, 1.5f / ba.h); skyTri?.draw()
        }
        // the eye gets used to the light (Realistica: core/EyeAdapt)
        val eyeK = if (!sc.isHdr || !Settings.eye || !Bench.on("eye")) { eyeMeter?.eye?.forget(); 1f } else if (eyeBad) 1f else try { (eyeMeter ?: EyeMeter().also { eyeMeter = it }).step(sc.tex, skyTri, dt) } catch (e: Exception) { android.util.Log.e("Venice", "eye", e); eyeBad = true; 1f }
        Bench.sec(7)
        glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, width, height)
        if (!Bench.on("post")) {
            copyP.use(); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, sc.tex); copyP.i("uTex", 0); copyP.vec3("uTint", 2f, 2f, 2f)
            skyTri?.draw(); glEnable(GL_DEPTH_TEST); return
        }
        val plain = fast && !sc.isHdr && !Settings.bloom && wreckT < 0f && focusK <= 0f && !(police.on && (Scope.outside || police.grab || police.snap != 0))
        val compP = if (plain && Bench.on("mobilePost") && fastP != null) fastP!!.mobileLdr else if ((Settings.simple || Settings.quality <= Settings.BALANCED) && Bench.on("mobilePost")) mobileComposite else this.compP
        compP.use()
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, sc.tex); compP.i("uScene", 0)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, ba.tex); compP.i("uBloom", 1)
        glUniform2f(compP.loc("uTexel"), 1f / sc.w, 1f / sc.h); compP.f("uExposure", (if (sc.isHdr) 0.85f else 0.80f / lowK()) * (1f + flash * 1.6f + blastFlash * 0.9f) * nightExposure * eyeK)
        if (outLook != null && !(lookHold && StationVisit.shooting)) { stationShot(sc, (if (sc.isHdr) 0.85f else 0.80f / lowK()) * nightExposure); if (through) { drawStation(dt, false); return }; compP.use(); glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, ba.tex); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, sc.tex) }
        compP.f("uWasted", if (wreckT < 0f) 0f else if (wreckIn) (if (exploded) ((wreckT - IN_S - 0.5f) / 0.5f).coerceIn(0f, 1f) else 0f) else 1f); compP.f("uBlack", blackNow())
        // sharpen more when the internal resolution is lower
        // (8-bit at night: less - it sharpens the steps between the few dark levels into speckle)
        compP.f("uSharpen", Settings.sharpen * 0.5f * (1f + (1f - min(1f, scale * GameState.surfaceK)) * 1.5f) * (if (sc.isHdr) 1f else 1f - 0.7f * DayCycle.night))
        compP.f("uDith", if (Settings.dither && Bench.on("dither")) 1f / 255f else 0f)
        compP.f("uBloomK", if (Settings.bloom && Bench.on("bloom")) 1f else 0f)
        // the colour grade by the hour and the weather (core/Grade, docs/style-guide.md): free, on the same pixel
        if (Settings.colorGrade) Grade.of(DayCycle.sunElev, DayCycle.night, Weather.rainIntensity(), Weather.clouds(), gradeK) else gradeK.fill(0f)
        glUniform3f(compP.loc("uGradeGain"), gradeK[0], gradeK[1], gradeK[2]); glUniform3f(compP.loc("uGradeLift"), gradeK[3], gradeK[4], gradeK[5]); compP.f("uGradeSat", gradeK[6])
        // leaning to the scanner: what is round it goes a little out of focus
        compP.f("uFocusK", focusK); if (focusK > 0f) { val a = police.focusAt; val w = vp[3] * a[0] + vp[7] * a[1] + vp[11] * a[2] + vp[15]
            if (w < 0.05f) compP.f("uFocusK", 0f) else { val q = 0.155f / (w * tan(Math.toRadians((camFov + (46f - camFov) * focusK) / 2.0).toFloat())) / 2f; glUniform4f(compP.loc("uFocus"), (vp[0] * a[0] + vp[4] * a[1] + vp[8] * a[2] + vp[12]) / w * 0.5f + 0.5f, (vp[1] * a[0] + vp[5] * a[1] + vp[9] * a[2] + vp[13]) / w * 0.5f + 0.5f, q * height / max(1f, width.toFloat()), q * 0.63f) } }
        // brighter than white, where the screen can (render/HdrScreen); by night lamps and windows count, by day only what outshines a white wall in the sun
        val hdrOut = HdrScreen.live && sc.isHdr && HdrScreen.peak > 1f && wreckT < 0f && !(police.on && Scope.outside)
        glUniform2f(compP.loc("uHdr"), if (hdrOut) HdrScreen.peak else 0f, 2.7f - 1.4f * DayCycle.night)
        val sight = police.on && Scope.outside; if (sight) glUniform3f(compP.loc("uScope"), 1f, time % 60f, Scope.wipe)
        skyTri?.draw()
        if (hdrOut) glUniform2f(compP.loc("uHdr"), 0f, 1f)          // (the same pass draws ordinary pictures too)
        if (focusK > 0f) compP.f("uFocusK", 0f)
        if (police.on && police.snap != 0) policeSafe("photo") { evidence() }
        // the sight's last picture, for the screen it shrinks back into
        if (police.on && police.grab) { val cap = scopeCap ?: Target(960, (960f * height / max(1f, width.toFloat())).toInt().coerceIn(200, 960), false, false).also { scopeCap = it }
            cap.bind(); skyTri?.draw(); glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, width, height); police.grabbed(cap.tex) }
        if (sight) glUniform3f(compP.loc("uScope"), 0f, 0f, 1f)
        if (wsCaptureNow) {
            // the same composite once more, not faded, into the doorway's picture
            wsCaptureNow = false
            val cap = wsCap ?: Target(768, 432, false, false).also { wsCap = it }
            cap.bind(); compP.f("uBlack", 0f); skyTri?.draw()
            glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, width, height)
            wsScene?.backdrop = cap.tex
        }
        glEnable(GL_DEPTH_TEST)
        if (GameState.fire > 0.01f) { GameState.fireSeen = inFire.draw(if (exploded) 1f else GameState.fire, fireT.coerceAtLeast(0f) + 3f, width / max(1f, height.toFloat()), if (exploded) GameState.fire else 1f); resetState() }
        // the armoury over the rack aboard: the boat goes on underneath, for you and for whoever is with you
        if (Controls.screen == Screen.ARMORY) { drawArmory(dt); return }
        if (fishing.on && Controls.screen == Screen.NONE) fishSafe("card") { resetState(); fishing.card(width, height); resetState(); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glActiveTexture(GL_TEXTURE0) }
    }

    private var reflLow: Target? = null; private var eyeMeter: EyeMeter? = null; private var eyeBad = false
    private fun reflLowTarget(): Target {
        val sc = scene!!
        val w = max(32, sc.w / 4); val h = max(32, sc.h / 4)
        reflLow?.let { if (it.w == w && it.h == h) return it; Bench.drain(); it.release() }
        Bench.retargets++
        return Target(w, h, false, true).also { reflLow = it; reflValid = false }
    }
    /** the mirrored facades (detailed chunks and far ones) for the simple water's reflection */
    private fun drawFacadeMirror(vp: FloatArray, maxDist: Float) {
        val pv = Mat4.mul(vp, mirror, mirrorScratch)
        setPlanes(pv,cullPadding)
        Bench.cat(11); wallPass()
        for (t in streamer.tiles.values) {
            if (!tileInRange(t,maxDist) || !frustum.box(t.bounds,t.ox,t.oy)) continue
            val m = (if (t.full) t.facade else t.lod) ?: continue
            wallFor(t, facadeLow, !t.full, true, 0f, vp, mirror, -0.05f, false).mat4("uModel", t.model); drawCityCells(m, if (t.full) t.facCells else null, t)
        }
        glDisable(GL_CULL_FACE); glFrontFace(GL_CCW)
    }

    private fun drawSky(vp: FloatArray, mirrored: Boolean) {
        if (!Bench.on("sky")) return
        glDepthMask(false)
        val k = lowK()
        sky.use(); sky.mat4("uInvVP", Mat4.invert(skyVP ?: vp)); sky.vec3("uSunDir", sunDir); sky.vec3("uFogCol", fogCol[0] * k, fogCol[1] * k, fogCol[2] * k)
        sky.vec3("uSkyZenith", zenith[0] * k, zenith[1] * k, zenith[2] * k); sky.vec3("uSunCol", sunCol[0] * k, sunCol[1] * k, sunCol[2] * k)
        sky.f("uMirrorSky", if (mirrored) 1f else 0f); sky.f("uTime", time)
        // the sky is a gradient over the whole screen: a step of the scene's own format up or down, or it shows in bands (Shaders.skyDith)
        val sd = if (Settings.dither && Bench.on("dither")) 1f else 0f; if (scene?.isHdr == true) { sky.vec3("uDithS", sd / 64f, sd / 64f, sd / 32f); sky.f("uDithP", 1f) } else { sky.vec3("uDithS", sd / 255f, sd / 255f, sd / 255f); sky.f("uDithP", 0f) }
        sky.f("uStars", stars); sky.f("uDusk", dusk); sky.vec3("uTrueSun", DayCycle.trueSun)
        NoiseTex.bind(); sky.i("uNoise", NoiseTex.UNIT)
        sky.f("uCloudCover", if (Settings.liveWeather || Weather.override > 0) Weather.clouds() else 0.55f)
        sky.f("uHazeH", (34f / drawDist).coerceIn(0.02f, 0.25f))
        sky.vec2("uCloudQ", camX * com.blazebaal.venice.core.CloudShade.PER_M + canalLight.driftX, camY * com.blazebaal.venice.core.CloudShade.PER_M + canalLight.driftY)
        skyTri?.draw()
        glDepthMask(true)
    }

    // "Semplice" (8-bit, linear): by day everything is scaled down so the sun doesn't clip; at night that left the dark
    // city in the bottom few of the 256 levels and the final pass blew them up ~4x - blotches of red, green and blue
    // where each channel jumped a step on its own. So at night the scene is drawn up to 3x brighter (there is little
    // to clip in the dark) and the final pass brings back less: the same picture, with the darks in many more levels
    /** what the rain does to the picture: how hard it falls on the water, and the two bridges near the eye it doesn't get under */
    private val shelter = FloatArray(16); private var shelterT = -1f
    private fun rainOn(p: Program) {
        val r = if (Settings.wetWater && Bench.on("rings")) (if (Bench.rainy) 1f else rainNow) else 0f
        p.f("uRain", r)
        if (wet <= 0f && r <= 0f && !Bench.rainy) return          // dry: the shaders don't look at these
        if (shelterT != boat.time) { shelterT = boat.time; shelters() }
        p.vec4("uShA", shelter[0], shelter[1], shelter[2], shelter[3]); p.vec4("uShB", shelter[4], shelter[5], shelter[6], shelter[7])
        p.vec4("uShC", shelter[8], shelter[9], shelter[10], shelter[11]); p.vec4("uShD", shelter[12], shelter[13], shelter[14], shelter[15])
    }
    /** the roofs of the open halls (the fish market, the boat dealer's, the workshops, the fuel stations), each as a flat box like a bridge's */
    private val roofs = ArrayList<FloatArray>(); private var dryBoxes: List<FloatArray> = emptyList()
    private fun roofOf(name: String, d: FloatArray, ed: FloatArray) {
        if (name != "rialto_pescheria" && !name.startsWith("dealer_") && !name.startsWith("ws_") && !name.startsWith("fuel_")) return
        val r = com.blazebaal.venice.core.Shelter.roof(d, STRIDE) ?: return; val c = cos(ed[2]); val s = sin(ed[2]); val mx = r[0] * ed[3]; val my = r[1] * ed[4]
        roofs.add(floatArrayOf(ed[0] + mx * c - my * s, ed[1] + mx * s + my * c, c, s, r[2] * ed[3], r[3] * ed[4], ed[6] + r[4] * ed[5], 0f))
    }
    private fun shelters() {
        if (dryBoxes.size != bridgeCol.size + roofs.size) dryBoxes = bridgeCol.map { q -> val f = q.shape.under(); val mid = (q.shape.minX + q.shape.maxX) / 2f * q.sx
            floatArrayOf(q.x + q.c * mid, q.y + q.s * mid, q.c, q.s, (q.shape.maxX - q.shape.minX) / 2f * q.sx, q.shape.halfW * q.sy, q.z0 + q.sz * f[0], q.sz * f[1]) } + roofs
        shelter.fill(0f); var a: FloatArray? = null; var b: FloatArray? = null; var da = 90f; var db = da
        for (i in dryBoxes.indices) { val q = dryBoxes[i]; val d = hypot(q[0] - camX, q[1] - camY) - q[4]
            if (d < da) { b = a; db = da; a = q; da = d } else if (d < db) { b = q; db = d } }
        a?.copyInto(shelter, 0); b?.copyInto(shelter, 8)
    }

    // ---- the canals' own light: cloud shade, the sun dancing on walls, the water's dark edge (render/CanalLight)
    private val canalLight = CanalLight(); private val cloudWind = FloatArray(2); private var lightT = Float.NaN; private val lightCam = FloatArray(2)
    private fun lightCanals() {
        val dt = if (lightT.isNaN()) 0f else (time - lightT).coerceIn(0f, 0.5f); lightT = time
        if ((Settings.liveWeather && Weather.live) || Weather.override > 0) { val w = Weather.windVecInto(windScratch); cloudWind[0] = w[0] * 0.4f; cloudWind[1] = w[1] * 0.4f } else { cloudWind[0] = 1f; cloudWind[1] = 0.375f }
        lightCam[0] = camX; lightCam[1] = camY; val cover = if (Settings.liveWeather || Weather.override > 0) Weather.clouds() else 0.55f
        canalLight.update(dt, world, lightCam, sunDir, sunCol[1], cloudWind, cover, DayCycle.night, wet, Settings.canalLight && !Settings.simple && Bench.on("canallight")) { NoiseTex.clouds }
    }

    private fun lowK() = if (scene?.isHdr == false) LOW_K * (1f + 2f * DayCycle.night) else 1f
    private fun common(p: Program, vp: FloatArray, mir: FloatArray, clipZ: Float, shadows: Boolean = true) {
        p.mat4("uVP", vp); p.mat4("uMirror", mir)
        // "Semplice" renders into an 8-bit target: all light is scaled down so nothing clips there (the washed-out,
        // over-exposed look), and the final pass scales it back up before the tone curve
        val k = lowK()
        p.vec3("uSunDir", sunDir); p.vec3("uSunCol", sunCol[0] * k, sunCol[1] * k, sunCol[2] * k); p.vec3("uSkyAmb", skyAmb[0] * k, skyAmb[1] * k, skyAmb[2] * k)
        p.vec3("uGroundAmb", groundAmb[0] * k, groundAmb[1] * k, groundAmb[2] * k)
        p.vec3("uFogCol", fogCol[0] * k, fogCol[1] * k, fogCol[2] * k); p.vec3("uSkyZenith", zenith[0] * k, zenith[1] * k, zenith[2] * k); p.f("uFogDens", fogDens); p.f("uFogStart", fogStart); p.f("uFogEnd", fogEnd); p.f("uWet", if (Bench.rainy) 1f else wet); p.f("uWetK", if (Settings.wetStone && Bench.on("wetstone")) 1f else 0f); rainOn(p); p.vec3("uCam", camX, camY, camZ); p.f("uTime", boat.time)
        p.f("uClipZ", clipZ); p.f("uEmisK", k); p.f("uLamp", lampLit * LAMP_POWER * k); p.f("uWinLit", winLit); p.f("uShopLit", if (winLit > 0f) DayCycle.shops else 0f); p.f("uNightSeed", DayCycle.nightSeed)
        glActiveTexture(GL_TEXTURE2); glBindTexture(GL_TEXTURE_2D, cityShadow.tex); p.i("uShadow", 2)
        glActiveTexture(GL_TEXTURE9); glBindTexture(GL_TEXTURE_2D, boatShadow.tex); p.i("uShadowB", 9)
        glActiveTexture(GL_TEXTURE3); glBindTexture(GL_TEXTURE_2D_ARRAY, texArr[0]); p.i("uAlb", 3)
        glActiveTexture(GL_TEXTURE4); glBindTexture(GL_TEXTURE_2D_ARRAY, texArr[1]); p.i("uNrm", 4)
        NoiseTex.bind(); p.i("uNoise", NoiseTex.UNIT); canalLight.bind(p)
        setBoatLights(p, k)
        p.mat4("uLightVP", lightVP); p.mat4("uLightVPB", lightVPB); p.f("uShadowOn", if (shadows && Settings.shadows && !Settings.simple && cityShadow.tex != 0) 1f else 0f)
    }

    private fun drawOpaque(vp: FloatArray, mir: FloatArray, clipZ: Float, maxDist: Float, bm: FloatArray, reflection: Boolean) {
        // the water's mirror image (small, broken up by the ripples) is drawn with the light programs: it ran the full
        // facade and generic shaders on every reflected wall at any distance, while the main view keeps the full facade
        // shader to the nearest ~70 m. The member is swapped (not shadowed) so the helpers called in here use it too
        val keepGeneric = generic
        if (reflection) generic = genericLow
        try { drawOpaqueIn(vp, mir, clipZ, maxDist, bm, reflection) }
        finally { generic = keepGeneric; cover.reset(camX,camY,camZ) }
    }
    private val cover = WallCover()
    private fun drawOpaqueIn(vp: FloatArray, mir: FloatArray, clipZ: Float, maxDist: Float, bm: FloatArray, reflection: Boolean) {
        // bench: what the light facade shader everywhere would give (bench_skip=faclow)
        val facade = if (!Bench.on("faclow") || reflection || camShot >= 0) facadeLow else this.facade
        val pv = if (mir === ident) vp else Mat4.mul(vp, mir, mirrorScratch)
        setPlanes(pv,cullPadding)
        visible.clear()
        val visNow = System.nanoTime()
        for (t in streamer.tiles.values) {
            if (!tileInRange(t,maxDist)) continue
            val inside = frustum.box(t.bounds,t.ox,t.oy)
            if (!reflection && inside) t.lastVisibleNs = visNow
            if (inside || !reflection && t.lastVisibleNs != 0L && visNow-t.lastVisibleNs < 200_000_000L) visible.add(t)
        }
        if (!reflection && Bench.cullDebug) publishCullDebug()
        // nearest chunks first: their walls fill the depth buffer, so the (expensive) facade shader is not run for
        // walls hidden behind them - the hash map's order drew far chunks first about half the time
        if (Bench.on("sort")) sortVisible()
        cover.reset(camX,camY,camZ)
        if (!reflection && Bench.on("facade") && Bench.experimentalOcclusion && Bench.on("occlusion")) {
            for (t in visible) if (t.full && t.facade != null && boxDist(t) < 40f)
                t.facCells?.walls?.let { cover.add(it,t.ox,t.oy) }
        }
        // ground: full shader on the detailed chunks (unless "Semplice"), the cheap one on the far ones
        Bench.cat(if (reflection) 11 else 1)
        if (!reflection) Bench.sec(9)
        if (!reflection && Bench.on("ground")) {
            for (pass in 0..1) {
                val gp = if (pass == 0 && camShot < 0) ground else (fastP?.groundLowDay?.takeIf { day } ?: groundLow)
                if (pass == 1 && gp === ground) break
                var started = false
                for (t in visible) {
                    if (t.maskTex == 0) continue
                    if (pass == 0 && !t.full && ground !== groundLow && ground !== fastP?.groundLowDay) continue
                    if (pass == 1 && t.full) continue
                    if (!started) { started = true; gp.use(); common(gp, vp, mir, clipZ); gp.i("uMask", 0); gp.i("uClass", 1) }
                    glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, t.maskTex)
                    glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, t.classTex)
                    gp.f("uMarshPass", 0f); gp.mat4("uModel", t.groundModel); groundQuad?.draw()
                    if (t.hasMarsh) { gp.f("uMarshPass", 1f); gp.f("uGrassR", if (clipZ > -999f) 0f else grassRadius()); gp.mat4("uModel", t.marshModel); groundQuad?.draw() }
                }
            }
        }
        // Realistica facade LOD: the full procedural facade shader only within ~70 m, the light one beyond, crossfaded
        // with a per-pixel dither over 15 m (each pixel drawn by exactly one of the two)
        if (!reflection) Bench.sec(10)
        val split = if (!reflection && camShot < 0 && !Settings.simple && Bench.on("faclod")) Settings.facadeDetailM() else 0f
        // walls and roofs are closed and all wound outwards (core/faceOut): their backs are never seen. Not in the mirror:
        // there the ground is missing, and the far walls' backs are what colours the water along the quays
        if (!reflection && Bench.on("cull")) { glEnable(GL_CULL_FACE); glCullFace(GL_BACK); glFrontFace(GL_CCW) }
        // whole: this pass neither mirrors nor cuts at the water, so what is not in the band between the two facade
        // shaders is drawn by the programs without discard
        val whole = !reflection && clipZ < -999f && fastOk && Bench.on("opaque")
        val nearF = if (!whole) facade else if (facade === facadeLow) fastP!!.facadeLowOpaque else fastP!!.facadeOpaque
        if (!reflection) Bench.cat(2)
        if (Bench.on("facade")) for (band in 0..1) {
            if (split <= 0f && band == 1 || band == 0 && !whole && split > 0f) continue
            val p = if (band == 0 && whole) nearF else facade
            wallPass()
            for (t in visible) {
                val m = t.facade ?: continue
                if (split > 0f && (!Bench.on("citycells") || t.facCells == null) && (band == 0 || boxDist(t) > split + 8f + BOX_MARGIN)) continue
                if (split > 0f && boxDist(t) > split + 8f + BOX_MARGIN) continue
                // the light walls (Semplice, the mirror) are the fast ones; Realistica's near ones keep the full shader
                wallFor(t, p, false, !whole, if (band == 0) 0f else split, vp, mir, clipZ, !reflection).mat4("uModel", t.model)
                if (split <= 0f) drawCityCells(m, t.facCells, t, fadeDist = maxDist)
                else if (band == 0) drawCityCells(m, t.facCells, t, fadeDist = maxDist, inside = split - 8f)
                else drawCityCells(m, t.facCells, t, fadeDist = maxDist, lodMin = if (whole) split - 8f else 0f, lodMax = split + 8f)
            }
        }
        if (!reflection) Bench.sec(11)
        if (split > 0f && Bench.on("facade")) for (band in 0..1) {
            if (band == 1 && !whole) continue
            // 0: the band where the two dissolve into each other (or everything beyond the split); 1: all that lies beyond the band
            val p = if (band == 0) facadeLow else fastP?.facadeLowOpaque ?: facadeLow
            wallPass()
            for (t in visible) {
                val m = t.facade ?: continue
                val cells = Bench.on("citycells") && t.facCells != null
                if (!cells && (band == 1 || farDist(t) < split - 8f)) continue
                wallFor(t, p, false, false, if (band == 0) split else 0f, vp, mir, clipZ, false).mat4("uModel", t.model)
                if (band == 0) drawCityCells(m, t.facCells, t, fadeDist = maxDist, lodMin = split - 8f, lodMax = if (whole && cells) split + 8f else Float.MAX_VALUE)
                else drawCityCells(m, t.facCells, t, fadeDist = maxDist, beyond = split + 8f)
            }
        }
        facadeLow.use(); facadeLow.f("uLodSplit", 0f)
        // the far chunks: plain prisms with the cheap facade shader
        run {
            val p = fastP?.facadeLowOpaque?.takeIf { whole } ?: facadeLow; wallPass(); if (!reflection) Bench.cat(3)
            for (t in visible) {
                if (t.full) continue
                val m = t.lod ?: continue
                wallFor(t, p, true, !whole, 0f, vp, mir, clipZ, false).mat4("uModel", t.model); m.draw()
            }
        }
        glDisable(GL_CULL_FACE); glFrontFace(GL_CCW)
        if (!reflection) { Bench.cat(4); Bench.sec(2) }
        generic.use(); common(generic, vp, mir, clipZ, !reflection)
        generic.f("uFadeDist", 0f)
        val leanMirror = reflection && Settings.quality <= Settings.BALANCED && Bench.on("mirrorDetail")
        val genDist = if (leanMirror) 75f else if (reflection) 140f else maxDist
        val gen = if (!whole) generic else fastP!!.let { f -> if (generic === f.genericLowDay) f.genericLowDayOpaque else if (generic === genericLow) f.genericLowOpaque else f.genericOpaque }
        if (whole) { gen.use(); common(gen, vp, mir, clipZ, true); gen.i("uAtlas", 6); gen.i("uSign", 8) }
        for (t in visible) {
            if (!t.full || !tileInRange(t,genDist) || !Bench.on("generic")) continue
            if (t.generic == null && t.frontage == null) continue
            gen.mat4("uModel", t.model)
            t.generic?.let { drawCells(it, t.genCells, t, genDist) }
            t.frontage?.draw()
        }
        // close-up detail (balconies, shutters, sills, chimney pots, antennas) and vegetation: their own, shorter
        // distances, dissolving out with a dither instead of popping
        if (!reflection) Bench.cat(5)
        if (!reflection && Bench.on("detail")) {
            val dd = min(Settings.detailDistance, maxDist)
            // the cells wholly nearer than where the dissolving begins (78 %, in the shader) can't dissolve
            val solid = dd * 0.77f
            if (whole) for (t in visible) if (t.full && t.detCells != null && boxDist(t) < solid) t.detail?.let { d -> gen.mat4("uModel", t.model); drawCells(d, t.detCells, t, dd, inside = solid) }
            generic.use(); generic.f("uFadeDist", dd)
            for (t in visible) if (t.full && boxDist(t) < dd + BOX_MARGIN) t.detail?.let { d -> generic.mat4("uModel", t.model); drawCells(d, t.detCells, t, dd, lodMin = if (whole && t.detCells != null) solid else 0f) }
        }
        val vd = if (leanMirror) min(45f, Settings.vegetationDistance) else if (reflection) min(90f, Settings.vegetationDistance) else min(Settings.vegetationDistance, maxDist)
        if (!reflection) Bench.cat(6)
        val solidV = vd * 0.77f
        if (whole && Bench.on("veg")) { gen.use(); for (t in visible) if (t.full && t.vegCells != null && boxDist(t) < solidV) t.vegetation?.let { v -> gen.mat4("uModel", t.model); drawCityCells(v, t.vegCells, t, fadeDist = vd, inside = solidV) } }
        generic.use(); generic.f("uFadeDist", vd)
        if (Bench.on("veg")) for (t in visible) if (t.full && boxDist(t) < vd + BOX_MARGIN) t.vegetation?.let { v -> generic.mat4("uModel", t.model); drawCityCells(v, t.vegCells, t, fadeDist = vd, lodMin = if (whole && t.vegCells != null) solidV else 0f) }
        generic.f("uFadeDist", 0f)
        if (!reflection) Bench.cat(7)
        stopExtras?.let { generic.mat4("uModel", ident); it.draw() }
        generic.i("uAtlas", 6); generic.i("uSign", 8)
        glActiveTexture(GL_TEXTURE8); glBindTexture(GL_TEXTURE_2D, signTex)
        val lmDist = if (reflection) 200f else maxDist + 60f
        // too small on screen to matter: skipped; far away: the light version
        val minSize = if (Settings.simple) 0.012f else 0.006f
        val farAt = fullLandmark()
        var lastAtlas = -1
        if (whole) { gen.use(); gen.i("uAtlas", 6); gen.i("uSign", 8) }
        val gust = .004f * sin(boat.time * 2.3f)
        gen.vec2("uRailWind", townWind[0]*gust, townWind[1]*gust)
        if (whole) { generic.use(); generic.vec2("uRailWind",townWind[0]*gust,townWind[1]*gust); gen.use() }
        for (l in landmarks) {
            if (!Bench.on("landmarks")) break
            val d = hypot(l.x - camX, l.y - camY)
            if (d > lmDist + l.r || l.r < d * minSize || !sphereVisible(l.model[12], l.model[13], l.model[14], l.r)) continue
            if (l.atlas != lastAtlas) { glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, l.atlas); lastAtlas = l.atlas }
            glUniform4f(gen.loc("uSignRect"), l.signRect[0], l.signRect[1], l.signRect[2], l.signRect[3])
            gen.mat4("uModel", l.model)
            val st = l.steps
            if (st == null) { l.pick(reflection || d - l.r * 0.5f > farAt)?.let { drawSeen(it, l.model) }; continue }
            val q = levelOf(l, st, d, farAt)
            // the water shows it a level lighter
            if (reflection) { l.levelOr(min(q.level + 1, st.at.size))?.let { drawSeen(it, l.model) }; continue }
            if (l.fine.isNotEmpty() && q.level == 0 && l.away(camX, camY) < st.detail * lodScale()) lodFine.add(l)
            if (q.next >= 0 && l.level(q.level) != null && l.level(q.next) != null) { lodFade.add(l); continue }
            l.levelOr(q.level)?.let { drawSeen(it, l.model) }
        }
        generic.use()
        // (the shader for whole surfaces can't leave pixels out: these are drawn with the ordinary one)
        if (lodFade.isNotEmpty() || lodFine.isNotEmpty()) {
            val dith = generic.loc("uDither"); generic.i("uAtlas", 6); generic.i("uSign", 8)
            fun set(l: Landmark) { glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, l.atlas); glUniform4f(generic.loc("uSignRect"), l.signRect[0], l.signRect[1], l.signRect[2], l.signRect[3]); generic.mat4("uModel", l.model) }
            for (l in lodFade) { set(l); val q = levelOf(l, l.steps!!, hypot(l.x - camX, l.y - camY), farAt); val a = l.level(q.level); val b = l.level(q.next); val m = q.mix.coerceIn(0.02f, 0.98f)
                glUniform1f(dith, 1f - m); a?.let { drawSeen(it, l.model) }; glUniform1f(dith, -(1f - m)); b?.let { drawSeen(it, l.model) } }
            for (l in lodFine) { set(l); val st = l.steps!!; val reach = st.detail * lodScale(); val ox = l.ownX(camX, camY); val oy = l.ownY(camX, camY)
                for ((k, m) in l.fine.withIndex()) { val b = st.pieces[k].box; val e = LodSteps.toBox(b, ox, oy); if (e >= reach) continue; val mesh = m.mesh ?: continue
                    val u = (b[0] + b[2]) / 2; val v = (b[1] + b[3]) / 2; val z = (b[4] + b[5]) / 2
                    if (!sphereVisible(l.model[12] + l.model[0] * u + l.model[4] * v, l.model[13] + l.model[1] * u + l.model[5] * v, l.model[14] + z, hypot(hypot(b[2] - b[0], b[3] - b[1]), b[5] - b[4]) / 2)) continue
                    val f = ((reach - e) / (reach * 0.3f)).coerceIn(0f, 1f); glUniform1f(dith, if (f < 1f) max(f, 0.01f) else 0f); mesh.draw() } }
            glUniform1f(dith, 0f); lodFade.clear(); lodFine.clear()
        }
        if (!reflection) railway?.draw(generic,camX,camY,camZ,maxDist,::sphereVisible)
        // live ACTV vaporetti (plain-colour materials, no atlas)
        run {
            val vd = if (leanMirror) 110f else if (reflection) 160f else maxDist + 30f
            if (!reflection) { Bench.cat(8); Bench.sec(12) }
            // dissolve in/out at the draw edge instead of a whole vaporetto appearing out of the haze
            generic.f("uFadeDist", vd)
            val ditherLoc = generic.loc("uDither")
            for (b in live.visibleBoats) {
                if (!Bench.on("boats")) break
                val d = hypot(b.px - camX, b.py - camY)
                if (d > vd || !sphereVisible(b.px, b.py, 2f, b.kind.len * 0.6f)) continue
                live.model(b, boat.time, boat.waveAmp, boatModel)
                generic.mat4("uModel", boatModel)
                // full detail only up close; the reflection and anything past ~70 m get the 8x lighter model,
                // crossfaded on complementary pixels over 55-85 m so the swap itself never pops
                // 'Semplice' graphics: always the simple model; 'Realistica': the detailed one up close
                val full = fleetMeshes[b.kind.ordinal]; var lod = fleetLod[b.kind.ordinal]
                fleetSteps[b.kind.ordinal]?.let { s -> val k = s.pick(if (reflection) d * 2f else d, lodScale(), 0f, lodPick).level; if (k >= 2) fleetLow[b.kind.ordinal]?.getOrNull(k - 2)?.let { lod = it } }
                val f = if (Settings.simple || reflection) 0f else ((85f - d) / 30f).coerceIn(0f, 1f)
                if (f > 0f && full != null) { glUniform1f(ditherLoc, if (f < 1f) f else 0f); full.draw() }
                if ((f < 1f || full == null) && lod != null) { glUniform1f(ditherLoc, if (f > 0f && full != null) -f else 0f); lod!!.draw() }
            }
            glUniform1f(ditherLoc, 0f)
            generic.f("uFadeDist", 0f)
        }
        // boats moored along the quays: full detail up close, the light hull further out and in the reflection
        if (!reflection) Bench.cat(9)
        if (Bench.on("moored")) moored?.let { mb ->
            mb.draw(generic, camX, camY, boat.time, boat.waveAmp, if (leanMirror) 50f else if (reflection) 90f else mooredDist(), if (Settings.simple) 20f else 48f, reflection,
                if (leanMirror) 50f else if (reflection) 90f else min(maxDist, if (Settings.simple) 260f else 430f)) { x, y, r -> sphereVisible(x, y, 1.5f, r) }
            glActiveTexture(GL_TEXTURE8); glBindTexture(GL_TEXTURE_2D, signTex)
        }
        drawWorkshopDoors()
        if (!reflection || !Settings.simple) drawDealerHall(vp, reflection)
        if (!reflection) Bench.cat(10)
        if (!reflection && !noBoat && cargoArt != null) cargoSafe("ropes") { com.blazebaal.venice.jobs.CargoRun.job?.let { r -> moored?.playerModel?.let { pm -> if (pm[15] != 0f) errandProps.ropes(generic, pm, r.linesOn, r.lineT, r.lines, r.side, 4.95f, -5.35f, 1.0f) } } }
        if (!reflection && !noBoat && ambArt != null) ambSafe("ropes") { com.blazebaal.venice.jobs.AmbulanceRun.run?.let { r -> moored?.playerModel?.let { pm -> if (pm[15] != 0f) errandProps.ropes(generic, pm, r.linesOn, r.lineT, r.lines, r.side) } } }
        if (!reflection && fishing.on && !noBoat) fishSafe("ropes") { com.blazebaal.venice.jobs.FishingRun.visit.let { r -> if (r.linesOn) errandProps.ropes(generic, boatFrame(), true, r.lineT, r.lines, r.side, 1.9f, 0.55f) } }
        if (fishing.on && !noBoat && !(reflection && Settings.simple)) fishSafe("gear") { fishing.draw(generic, reflection, camX, camY, camZ) }
        ferry.drawStages(generic, camX, camY, reflection, Settings.simple) { x, y, r -> sphereVisible(x, y, 2f, r) }
        if (rowing) { if (!noBoat) ferry.drawBoat(generic, camX, camY, reflection, Settings.simple) }
        else if (!noBoat && police.on && svc != null) policeSafe("launch") { police.launch(generic, reflection, Settings.simple) }
        else if (!noBoat && svc != null) drawService(reflection)
        else if (!noBoat && taxiMode) drawTaxiMine(reflection)
        else if (!noBoat && ownHull?.mesh != null) { bare(); drawOwn(generic, bm) }
        else if (!noBoat) { bare()
            generic.mat4("uModel", bm)
            // trim up = the outboard swings up (about -3 deg trimmed in to +20 deg trimmed out)
            glUniform4f(generic.loc("uTilt"), -0.08f, 0.55f, boat.leg, 2f + ownYaw())
            val swapped = starterSwapped()
            if (swapped) { generic.mat4("uCutInv", Mat4.invert(bm)); generic.f("uCut", 2f) }
            ownRecolor(generic, !bigBoat)
            boatMesh?.draw()
            dentUniforms(bm)
            drawBodyRanges()
            dentUniforms(null)
            ownRecolor(generic, false)
            if (swapped) generic.f("uCut", 0f)
            glUniform4f(generic.loc("uTilt"), 0f, 0f, 0f, 0f)
            drawStarterExtras(generic, bm)
            // (the starter's own wheel only where the dash's real one isn't drawn)
            if (!dashWheel) wheelMesh?.let { wm -> generic.mat4("uModel", wheelModel(bm)); wm.draw(); generic.mat4("uModel", bm) }
            if (swapped) {}
            else if (!damage.cowlLost) cowlMesh?.draw()
            else engineMesh?.let { em ->
                // the bare engine shaking on its mounts
                val j = 0.004f * (0.4f + abs(Controls.throttle()))
                generic.mat4("uModel", Mat4.mul(bm, Mat4.translation(sin(time * 97f) * j, cos(time * 83f) * j, sin(time * 71f) * j))); em.draw()
                generic.mat4("uModel", bm)
            }
            glassMesh?.draw()
            glUniform4f(generic.loc("uTilt"), 0f, 0f, 0f, 0f)
        }
        if (remotes.isNotEmpty()) drawRemotes(reflection)
        raceSafe("things") { races.draw(generic, reflection, camX, camY, seenFn); for (h in tvHelis) h.draw(generic, reflection, Settings.simple) }
        stationSafe("fuel boats") { fuelBoats.draw(generic, reflection, camX, camY, seenFn) }
        if (!reflection && station.on) stationSafe("things") { station.things(generic, seenFn) }
        if (!reflection) com.blazebaal.venice.jobs.SceneRun.land?.let { g -> if (g.line > 0.01f) sceneSafe("lines") { moored?.playerModel?.let { pm -> if (pm[15] != 0f) errandProps.ropes(generic, pm, true, g.line, g.lines, g.side, com.blazebaal.venice.core.GoAshore.CLEAT, -com.blazebaal.venice.core.GoAshore.CLEAT, 1.05f) } } }
        if (!reflection && scenes.on) sceneSafe("things") { scenes.things(generic, police.landM, seenFn) }
        raidSafe("boats") { raid.draw(generic, reflection, camX, camY, boat.time, boat.waveAmp, seenFn) { m, d, r -> police.on && police.launchAt(generic, m, d, r, true) } }
        if (police.on) policeSafe("others") {
            police.others(generic, reflection, camX, camY, boat.time, boat.waveAmp, seenFn)
            heli.draw(generic, reflection, Settings.simple)
            if (!reflection) { vp.copyInto(gunVp); if (gunfight.lands == null) gunfight.lands = ::ahead; rackDraw(); gunfight.draw(generic, Controls.cameraMode == 2 && !cutShot) }
            if (!reflection && !StationVisit.on) police.kit(generic, if (exploded || driverBroken) null else driver, Controls.cameraMode == 2 && !com.blazebaal.venice.jobs.CrewRun.riding, seenFn)
            if (!reflection) raidSafe("rope") { raid.rope { m, x, y, z -> drawLine(m, -3.95f, 0f, x, y, z, 1f) } }
            if (!reflection) moored?.playerModel?.let { pm -> police.rope { lx, sd, x, y, z, t -> drawLine(pm, lx, sd, x, y, z, t) } }
        }
    }
    /** nothing of what fades, is cut or dissolved in the city or on another boat is left for your own (render/CargoArt, AmbulanceArt do the same for theirs) */
    private fun bare() { glUniform1f(generic.loc("uDither"), 0f); generic.f("uFadeDist", 0f); generic.f("uCut", 0f) }
    /** distance from the camera to the nearest point of a chunk's square (0 inside it). Detail and vegetation fade
     *  out completely at their distance (dithered discard in the shader), so a chunk whose square is entirely past
     *  it draws nothing visible: skipping it saves the vertex work. The old test (centre within distance + half
     *  diagonal) let up to four whole chunks of balconies, shutters and antennas through - 1.5 M vertices a frame
     *  in "Semplice", half of everything drawn. BOX_MARGIN covers props hanging a little over the chunk edge. */
    private fun boxDist(t: GpuTile): Float {
        return sqrt(t.bounds.distance2(camX-t.ox,camY-t.oy))
    }
    /** A chunk mesh, only its sub-cells (see SubCells) that are inside the view and nearer than `fadeDist` (their
     *  exact bounds: a triangle past it is dithered out entirely by the shader, one outside the view is clipped
     *  anyway), so nothing visible changes. Neighbouring cells are merged into one draw. Uses the planes of the
     *  current setPlanes(). */
    private fun drawCityCells(m: Mesh, c: SubCells?, t: GpuTile, fadeDist: Float = Float.MAX_VALUE, lodMin: Float = 0f, lodMax: Float = Float.MAX_VALUE, inside: Float = 0f, beyond: Float = 0f) {
        if (!Bench.on("citycells")) { m.draw(); return }
        drawCells(m, c, t, fadeDist, lodMin, lodMax, inside, beyond)
    }
    private fun drawCells(m: Mesh, c: SubCells?, t: GpuTile, fadeDist: Float, lodMin: Float = 0f, lodMax: Float = Float.MAX_VALUE, inside: Float = 0f, beyond: Float = 0f) {
        if (c == null || !Bench.on("cells")) { m.draw(); return }
        var runFirst = 0; var runCount = 0
        // a run may jump over cells that are only off-screen (their triangles are clipped before any pixel work): a
        // few thousand extra vertices cost far less than another draw call (on ANGLE, the S26's GL-over-Vulkan
        // layer, each one is a validated Vulkan draw). Cells left out for any other reason (hidden behind a wall, past
        // a LOD split or the fade) would shade pixels: they always end the run.
        var bridge = true
        for (i in 0 until SubCells.N * SubCells.N) {
            val n = c.count[i]; if (n == 0) continue
            val b = i * 6
            val x0 = t.ox + c.box[b]; val y0 = t.oy + c.box[b + 1]; val z0 = c.box[b + 2]
            val x1 = t.ox + c.box[b + 3]; val y1 = t.oy + c.box[b + 4]; val z1 = c.box[b + 5]
            var show = true
            if (fadeDist < Float.MAX_VALUE) {
                val dx = max(0f, max(x0 - camX, camX - x1)); val dy = max(0f, max(y0 - camY, camY - y1))
                show = dx * dx + dy * dy < (fadeDist + 1f) * (fadeDist + 1f)
            }
            // Facade shaders use 3D distance and a complementary +/-7.5 m dither band.
            // Cull only cells completely outside a shader pass, using their actual geometry bounds.
            if (show && lodMax < Float.MAX_VALUE) {
                val dx = max(0f, max(x0 - camX, camX - x1)); val dy = max(0f, max(y0 - camY, camY - y1)); val dz = max(0f, max(z0 - camZ, camZ - z1))
                show = dx * dx + dy * dy + dz * dz <= lodMax * lodMax
            }
            if (show && lodMin > 0f) {
                val dx = max(abs(x0 - camX), abs(x1 - camX)); val dy = max(abs(y0 - camY), abs(y1 - camY)); val dz = max(abs(z0 - camZ), abs(z1 - camZ))
                show = dx * dx + dy * dy + dz * dz >= lodMin * lodMin
            }
            // only the cells wholly nearer than [inside], only those wholly further than [beyond]
            if (show && inside > 0f) { val dx = max(abs(x0 - camX), abs(x1 - camX)); val dy = max(abs(y0 - camY), abs(y1 - camY)); val dz = max(abs(z0 - camZ), abs(z1 - camZ)); show = dx * dx + dy * dy + dz * dz < inside * inside }
            if (show && beyond > 0f) { val dx = max(0f, max(x0 - camX, camX - x1)); val dy = max(0f, max(y0 - camY, camY - y1)); val dz = max(0f, max(z0 - camZ, camZ - z1)); show = dx * dx + dy * dy + dz * dz > beyond * beyond }
            if (!show) { bridge = false; continue }
            if (!boxVisible(x0, y0, z0, x1, y1, z1)) continue                       // off-screen only: may be bridged
            if (cover.hides(x0,y0,z0,x1,y1,z1)) { bridge = false; continue }
            val end = runFirst + runCount
            if (runCount > 0 && end == c.first[i]) runCount += n
            else if (runCount > 0 && bridge && Bench.on("bridge") && c.first[i] > end && c.first[i] - end <= CELL_BRIDGE) runCount = c.first[i] + n - runFirst
            else { if (runCount > 0) m.drawRange(runFirst, runCount); runFirst = c.first[i]; runCount = n }
            bridge = true
        }
        if (runCount > 0) m.drawRange(runFirst, runCount)
    }
    /** most vertices a draw run may jump over (off-screen cells only) instead of being split in two */
    private val CELL_BRIDGE = 6144
    /** distance from the camera to the farthest corner of a chunk's square */
    private fun farDist(t: GpuTile): Float {
        val b=t.bounds.v
        // Facade split is 3D, including high roofs.
        val dx=max(abs(camX-t.ox-b[0]),abs(camX-t.ox-b[3]))
        val dy=max(abs(camY-t.oy-b[1]),abs(camY-t.oy-b[4]))
        val dz=max(abs(camZ-b[2]),abs(camZ-b[5]))
        return sqrt(dx*dx+dy*dy+dz*dz)
    }
    private fun mooredDist() = min(Settings.detailDistance, if (Settings.simple) 90f else 230f)

    private val playerProp get() = svc?.let { it.length * 0.46f } ?: if (taxiMode) WakeWaves.TAXI else WakeWaves.RUNABOUT
    private var wakeDebt = 0f
    private var wakeTexture = 0
    private var farWakeTexture = 0
    private var uploaded = -1
    private val wakePixels = java.nio.ByteBuffer.allocateDirect(WakeWaves.N*WakeWaves.N*2)
    private val farWakePixels = java.nio.ByteBuffer.allocateDirect(FarWake.N*FarWake.N)

    private fun makeWakeTexture(n: Int, format: Int): Int {
        val ids = IntArray(1)
        glGenTextures(1, ids, 0)
        glBindTexture(GL_TEXTURE_2D, ids[0])
        glTexStorage2D(GL_TEXTURE_2D, 1, format, n, n)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    private fun initWakeTexture() {
        wakeWorker?.clear() ?: WakeWaves.clear(); uploaded = -1; wakeDebt = 0f
        wakeTexture = makeWakeTexture(WakeWaves.N,GL_RG8)
        farWakeTexture = makeWakeTexture(FarWake.N,GL_R8)
    }

    private fun bindWakes(p: Program) {
        val ww = wakeWorker
        if (ww != null) {
            // the newest finished field, uploaded once; its origins come with it (never a texture from one step
            // placed with the origin of another)
            glActiveTexture(GL_TEXTURE12); glBindTexture(GL_TEXTURE_2D, farWakeTexture)
            glActiveTexture(GL_TEXTURE11); glBindTexture(GL_TEXTURE_2D, wakeTexture)
            ww.takeFresh { f ->
                glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, WakeWaves.N, WakeWaves.N, GL_RG, GL_UNSIGNED_BYTE, f.wake)
                if (f.farOn) {
                    glActiveTexture(GL_TEXTURE12)
                    glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, FarWake.N, FarWake.N, GL_RED, GL_UNSIGNED_BYTE, f.far)
                    glActiveTexture(GL_TEXTURE11)
                }
                fieldOn = f.on; fieldOx = f.ox; fieldOy = f.oy
                farFieldOn = f.farOn; farOx = f.fox; farOy = f.foy
            }
            p.i("uField", 11)
            if (fieldOn) p.vec3("uFieldBox", fieldOx, fieldOy, 1f/(WakeWaves.N*WakeWaves.CELL)) else p.vec3("uFieldBox", 0f, 0f, 0f)
            p.i("uFarField", 12)
            glUniform2f(p.loc("uFieldBlend"),FarWake.BLEND_IN,FarWake.BLEND_OUT)
            if (farFieldOn) p.vec3("uFarFieldBox", farOx, farOy, 1f/FarWake.SIZE) else p.vec3("uFarFieldBox",0f,0f,0f)
            return
        }
        val dirty = uploaded != WakeWaves.textureRevision
        glActiveTexture(GL_TEXTURE11); glBindTexture(GL_TEXTURE_2D, wakeTexture)
        if (dirty) {
            WakeWaves.pack(wakePixels)
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, WakeWaves.N, WakeWaves.N, GL_RG, GL_UNSIGNED_BYTE, wakePixels)
        }
        p.i("uField", 11)
        if (WakeWaves.ox.isFinite() && WakeWaves.enabled)
            p.vec3("uFieldBox", WakeWaves.ox, WakeWaves.oy, 1f/(WakeWaves.N*WakeWaves.CELL))
        else p.vec3("uFieldBox", 0f, 0f, 0f)

        glActiveTexture(GL_TEXTURE12); glBindTexture(GL_TEXTURE_2D, farWakeTexture)
        val farOn = FarWake.ready && !WakeWaves.kelvinTrack && WakeWaves.enabled
        if (dirty && farOn) {
            FarWake.pack(farWakePixels)
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, FarWake.N, FarWake.N, GL_RED, GL_UNSIGNED_BYTE, farWakePixels)
        }
        p.i("uFarField", 12)
        glUniform2f(p.loc("uFieldBlend"),FarWake.BLEND_IN,FarWake.BLEND_OUT)
        if (farOn) p.vec3("uFarFieldBox",FarWake.ox,FarWake.oy,1f/FarWake.SIZE)
        else p.vec3("uFarFieldBox",0f,0f,0f)
        if (dirty) uploaded = WakeWaves.textureRevision
    }

    private fun source(id: Int, x: Float, y: Float, angle: Float, speed: Float, prop: Float) {
        val reach = if (WakeWaves.kelvinTrack) 75f else FarWake.SIZE*0.5f-5f
        if (abs(x-boat.x)>reach || abs(y-boat.y)>reach) return
        val d = prop + speed*wakeDebt
        val px = x-cos(angle)*d; val py = y-sin(angle)*d
        WakeWaves.emit(id, px, py, speed, world)
    }

    /** the wake solver's own thread (core/WakeWorker): the render thread only lists the boats and uploads results */
    private var wakeWorker: com.blazebaal.venice.core.WakeWorker? = null
    private val wakeDebts = FloatArray(com.blazebaal.venice.core.WakeWorker.MAX_STEPS)
    private var fieldOn = false; private var fieldOx = 0f; private var fieldOy = 0f
    private var farFieldOn = false; private var farOx = 0f; private var farOy = 0f
    private fun advanceWakes(dt: Float) {
        wakeDebt = min(0.14f, wakeDebt+dt)
        if (wakeWorker == null && Bench.on("wakeThread")) wakeWorker = try { com.blazebaal.venice.core.WakeWorker(world) } catch (e: Throwable) { null }
        val ww = wakeWorker
        if (ww != null) {
            if (wakeDebt < WakeWaves.STEP) return
            var steps = 0; val keep = wakeDebt
            while (wakeDebt >= WakeWaves.STEP && steps < wakeDebts.size) { wakeDebt -= WakeWaves.STEP; wakeDebts[steps++] = wakeDebt }
            val sent = ww.submit(boat.x, boat.y, steps, wakeDebts) { s ->
                if (!noBoat && shift?.auto == null && !boat.airborne) s.add(-1, boat.x, boat.y, boat.heading, boat.surge, playerProp)
                for ((id,q) in remotes) if (id !in remoteExploded)
                    s.add(200000+id, q[0], q[1], q[3], q[6], if (q[9] < -0.5f) WakeWaves.TAXI else WakeWaves.RUNABOUT)
                val mb = moored
                if (mb != null) for (i in npcPoses.indices) {
                    val q = npcPoses[i]
                    val variant = mb.catalog.variants.getOrNull(q[3].toInt()) ?: continue
                    s.add(npcIds[i], q[0], q[1], q[2], q[4], mb.propDistance(variant, npcIds[i]))
                }
                for (w in live.wakes) s.add(300000+w[6].toInt(), w[0], w[1], w[2], w[3], w[4])
            }
            if (!sent) wakeDebt = keep                    // still busy with the last one: ask again next frame
            return
        }
        while (wakeDebt >= WakeWaves.STEP) {
            wakeDebt -= WakeWaves.STEP
            WakeWaves.begin(boat.x,boat.y,world)
            if (!noBoat && shift?.auto == null && !boat.airborne)
                source(-1,boat.x,boat.y,boat.heading,boat.surge,playerProp)
            for ((id,q) in remotes) if (id !in remoteExploded)
                source(200000+id,q[0],q[1],q[3],q[6],if (q[9] < -0.5f) WakeWaves.TAXI else WakeWaves.RUNABOUT)
            val mb = moored
            if (mb != null) for (i in npcPoses.indices) {
                val q = npcPoses[i]
                val variant = mb.catalog.variants.getOrNull(q[3].toInt()) ?: continue
                source(npcIds[i],q[0],q[1],q[2],q[4],mb.propDistance(variant,npcIds[i]))
            }
            for (w in live.wakes) source(300000+w[6].toInt(),w[0],w[1],w[2],w[3],w[4])
            WakeWaves.step()
        }
    }

    private fun drawWater(vp: FloatArray, r: Target) {
        if (!Bench.on("water")) return
        // lids over the open moored and passing boats, depth only: the water can't show inside their hulls
        moored?.let { mb -> generic.use(); common(generic, vp, ident, -1000f); mb.drawLids(generic) }
        if (rowing && !noBoat) { generic.use(); if (moored == null) common(generic, vp, ident, -1000f); ferry.drawLid(generic) }
        if (!noBoat) cargoArt?.let { a -> generic.use(); if (moored == null) common(generic, vp, ident, -1000f); cargoSafe("lid") { a.drawLid(generic) } }
        // Keep the entire height field in the fine grid, including when the camera turns.
        val cx = floor((if (camShot >= 0 || filmFar) camX else boat.x) / 4f)*4f; val cy = floor((if (camShot >= 0 || filmFar) camY else boat.y) / 4f)*4f
        if (Settings.simple) {
            val hh = com.blazebaal.venice.jobs.HeliOps.heli; val wf = fastP?.waterFast; val w = if (day && wf != null && subP[3] <= 0f && (hh == null || hh.z > 75f)) wf else waterSimple
            w.use(); common(w, vp, ident, -1000f, false)
            if (w === wf) { val k = lowK()          // one colour for the whole sheet (WATER_FLAT_FS worked them out per pixel)
                fun one(n: String, r: Float, g: Float, b: Float) = w.vec3(n, r * r * (skyAmb[0] * 1.05f + sunCol[0] * 0.20f) * k, g * g * (skyAmb[1] * 1.05f + sunCol[1] * 0.20f) * k, b * b * (skyAmb[2] * 1.05f + sunCol[2] * 0.20f) * k)
                one("uDeep", 0.07f, 0.19f, 0.25f); one("uShallow", 0.12f, 0.29f, 0.33f); one("uFoam", 1f, 1f, 1f)
                w.vec3("uSkyR", (fogCol[0] * 0.55f + zenith[0] * 0.45f) * k, (fogCol[1] * 0.55f + zenith[1] * 0.45f) * k, (fogCol[2] * 0.55f + zenith[2] * 0.45f) * k) }
            w.mat4("uMirrorVP", cachedMirrorVP); bindWakes(w); w.vec3("uCenter", cx, cy, 0f); w.f("uWaveAmp", boat.waveAmp)
            glActiveTexture(GL_TEXTURE10); glBindTexture(GL_TEXTURE_2D, waterN); w.i("uWaterN", 10)
            val rl = reflLow
            w.f("uReflOn", if (rl != null && reflValid) 1f else 0f)
            if (rl != null) { glActiveTexture(GL_TEXTURE5); glBindTexture(GL_TEXTURE_2D, rl.tex); w.i("uRefl", 5); glUniform2f(w.loc("uScreen"), scene!!.w.toFloat(), scene!!.h.toFloat()) }
            setPlanes(vp)
            propClearOn(w)
            drawGrid(waterNear, nearBlocks, cx, cy)
            drawGrid(waterMid, midBlocks, cx, cy)
            waterFar?.draw()
            propClearOff()
            return
        }
        water.use(); common(water, vp, ident, -1000f)
        water.mat4("uMirrorVP", cachedMirrorVP); bindWakes(water)
        water.vec3("uCenter", cx, cy, 0f); water.f("uWaveAmp", boat.waveAmp)
        glActiveTexture(GL_TEXTURE5); glBindTexture(GL_TEXTURE_2D, r.tex); water.i("uRefl", 5)

        glActiveTexture(GL_TEXTURE10); glBindTexture(GL_TEXTURE_2D, waterN); water.i("uWaterN", 10)

        glUniform4f(water.loc("uBoat"), boat.x, boat.y, boat.heading, abs(boat.surge)); glUniform2f(water.loc("uHull"), playerProp, svc?.let { it.beam / 2f } ?: if (taxiMode) TaxiShift.HALF_BEAM else Boat.HALF_BEAM)
        glUniform2f(water.loc("uScreen"), scene!!.w.toFloat(), scene!!.h.toFloat())
        setPlanes(vp)
        propClearOn(water)
        water.f("uGridHalf", 1e6f); drawGrid(waterNear, nearBlocks, cx, cy)
        water.f("uGridHalf", 160f); drawGrid(waterMid, midBlocks, cx, cy)
        water.f("uGridHalf", 1f); waterFar?.draw()
        propClearOff()
    }
    /** the clear water round the prop (Shaders.propClear): the water blended over what is under it there */
    private var propBlend = false
    private fun propClearOn(p: Program) {
        val on = propHub[3] > 0f && !bigBoat && !noBoat && hypot(propHub[0] - boat.x, propHub[1] - boat.y) < 12f
        p.vec4("uPropC", propHub[0], propHub[1], propHub[2], if (on) 1f else 0f)
        propBlend = on
        if (on) { glEnable(GL_BLEND); glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE) }
        propHub[3] = 0f       // set again by the next frame's prop
    }
    private fun propClearOff() { if (propBlend) { glDisable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); propBlend = false } }

    // ---------------------------------------------------------------- navigator + canal width
    private val planner by lazy { RoutePlanner(world) }
    private val navExec = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "navigator").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    @Volatile private var planning = false
    private var plannedX = Float.NaN; private var plannedY = Float.NaN; private var replanT = 0f; private var routeSeg = 0; private var widthT = 0f

    private fun navigate(dt: Float) {
        widthT -= dt
        if (widthT <= 0f) {
            widthT = 0.25f
            // water across the boat: both sides, perpendicular to the heading, up to 350 m
            val px = -sin(boat.heading); val py = cos(boat.heading)
            var w = 0f
            for (sg in intArrayOf(-1, 1)) { var d = 2f; while (d < 350f && world.solid(boat.x + px * d * sg, boat.y + py * d * sg) < 0.5f) d += if (d < 40f) 2f else 6f; w += d }
            GameState.canalWidth = w
        }
        if (!GameState.hasWaypoint()) { GameState.route = null; GameState.routeDraw = null; GameState.routeDashed = false; plannedX = Float.NaN; return }
        val wx = GameState.wpX; val wy = GameState.wpY
        if (com.blazebaal.venice.jobs.PoliceRun.direct) { GameState.route = null; GameState.routeDraw = null; GameState.routeDashed = false; GameState.aimX = wx; GameState.aimY = wy; plannedX = Float.NaN; return }
        replanT -= dt
        val route = GameState.route
        val newPin = wx != plannedX || wy != plannedY
        // plan again: a new pin, the boat well off the line, no route at all, or only the dashed straight line
        // (the last search failed: keep retrying, a real route may open up as the boat moves)
        if (!planning && (newPin || replanT <= 0f && (route == null || GameState.routeDashed || offRoute(route) > 30f))) {
            planning = true; plannedX = wx; plannedY = wy; replanT = 2.5f
            // (a boat that moves on: the old way is good until the new one is there)
            if (newPin) { planFails = 0; if (!com.blazebaal.venice.jobs.PoliceRun.on) GameState.route = null; GameState.routeDashed = false; routeSeg = 0 }
            val sx = boat.x; val sy = boat.y; val fails = planFails
            val taxiPin = GameState.wpJob || taxiWpFor?.let { it.cx == wx && it.cy == wy } == true
            navExec.execute {
                // a failed search is tried again (coarser); while there is none no line is drawn: never one over land
                val real = plan(sx, sy, wx, wy, taxiPin, fails)
                val r = real
                if (GameState.wpX == wx && GameState.wpY == wy) {
                    if (r != null) { GameState.route = if (taxiPin) r else smoothRoute(r); GameState.routeDashed = false; routeSeg = 0; planFails = 0 } else { planFails++; if (planFails == 3) Events.post("NESSUNA ROTTA VIA ACQUA", Events.WARN, "questo punto non si raggiunge in barca", cooldownMs = 8000) }
                }
                planning = false
            }
        }
        val r = GameState.route ?: run { GameState.aimX = wx; GameState.aimY = wy; GameState.routeDraw = null; return }
        // progress: nearest segment (searching forward from the last one), aim 45 m further along, distance left
        val n = r.size / 2
        var best = routeSeg; var bd = Float.MAX_VALUE
        for (i in max(0, routeSeg - 3) until min(n - 1, routeSeg + 48)) { val d = segDist(r, i, boat.x, boat.y); if (d < bd) { bd = d; best = i } }
        routeSeg = best
        val ax = r[best * 2]; val ay = r[best * 2 + 1]; val bx = r[best * 2 + 2]; val by = r[best * 2 + 3]
        val l = max(hypot(bx - ax, by - ay), 1e-3f)
        val t = (((boat.x - ax) * (bx - ax) + (boat.y - ay) * (by - ay)) / (l * l)).coerceIn(0f, 1f)
        var left = l * (1 - t)
        for (i in best + 1 until n - 1) left += hypot(r[i * 2 + 2] - r[i * 2], r[i * 2 + 3] - r[i * 2 + 1])
        GameState.routeLeft = left + bd
        fun ahead(dist: Float, out: FloatArray): Int {
            var need = dist; var i = best; var px = ax + (bx - ax) * t; var py = ay + (by - ay) * t
            while (i < n - 1) {
                val ex = r[i * 2 + 2]; val ey = r[i * 2 + 3]; val sl = hypot(ex - px, ey - py)
                if (sl >= need) { px += (ex - px) * need / sl; py += (ey - py) * need / sl; break }
                need -= sl; px = ex; py = ey; i++
            }
            out[0] = px; out[1] = py; return i
        }
        val o = FloatArray(2)
        ahead(45f, o); GameState.aimX = o[0]; GameState.aimY = o[1]
        // The taxi route has already been checked against the real quay, piers and bridge supports. Do not
        // draw a cosmetic Bézier shortcut across one just because the player is off the route.
        val taxiPin = GameState.wpJob || taxiWpFor?.let { it.cx == wx && it.cy == wy } == true
        GameState.routeDraw = if (taxiPin && !GameState.routeDashed) {
            r.copyOfRange(best * 2, r.size).also { it[0] = ax + (bx - ax) * t; it[1] = ay + (by - ay) * t }
        } else drawLine(r, best, t, bd, ::ahead)
    }
    @Volatile private var planFails = 0
    /** a way by water, or null: for a job one its boat fits through (width, bridges), else the player's sat-nav */
    private fun plan(sx: Float, sy: Float, wx: Float, wy: Float, job: Boolean, fails: Int): FloatArray? = try {
        val sv = svc
        if (sv != null && GameState.wpJob) planner.routeFit(sx, sy, wx, wy, sv.beam, sv.air) ?: planner.routeTaxi(sx, sy, wx, wy)
        else if (job) planner.routeTaxi(sx, sy, wx, wy)
        else planner.route(sx, sy, wx, wy, if (fails == 0) 1f else 2f)
    } catch (e: Throwable) { null }

    /** The route to a pin chosen on the map is planned at once, while the game is still frozen behind the map page
     *  (navigate() only runs while the game does): the yellow line is there the moment you press NAVIGA. */
    private fun planFromMap(wx: Float, wy: Float) {
        plannedX = wx; plannedY = wy; replanT = 2.5f; routeSeg = 0; GameState.route = null; GameState.routeDraw = null; GameState.routeDashed = false
        val sx = boat.x; val sy = boat.y
        val taxiPin = GameState.wpJob || taxiWpFor?.let { it.cx == wx && it.cy == wy } == true
        navExec.execute {
            val r = plan(sx, sy, wx, wy, taxiPin, 0)
            if (r == null) planFails = 1
            else if (GameState.wpX == wx && GameState.wpY == wy) {
                val s = if (taxiPin) r else smoothRoute(r)
                var len = 0f; for (i in 0 until s.size / 2 - 1) len += hypot(s[i * 2 + 2] - s[i * 2], s[i * 2 + 3] - s[i * 2 + 1])
                GameState.routeLeft = len; GameState.route = s; GameState.routeDraw = s; GameState.routeDashed = false; routeSeg = 0; planFails = 0
            }
        }
    }
    init { GameState.planHook = { x, y -> planFromMap(x, y) } }

    /** the line the maps show: it starts under the boat's arrow, leaves along the bow and joins the route some way
     *  ahead (further the more off the route the boat is) with a smooth curve, then follows the route to the pin */
    private fun drawLine(r: FloatArray, best: Int, t: Float, off: Float, ahead: (Float, FloatArray) -> Int): FloatArray {
        val n = r.size / 2
        val left = GameState.routeLeft
        val far = min(left, (28f + off * 1.2f + abs(boat.surge) * 2f).coerceAtMost(110f))
        val j = FloatArray(2); val j2 = FloatArray(2); val curve = FloatArray(30)
        var ji = 0
        // the join: as far ahead as the curve can reach without crossing a building (round a corner it comes closer)
        for (joinD in floatArrayOf(far, far * 0.6f, far * 0.35f, min(left, 8f))) {
            ji = ahead(joinD, j); ahead(joinD + 6f, j2)
            var tx = j2[0] - j[0]; var ty = j2[1] - j[1]
            if (hypot(tx, ty) < 1e-3f) { tx = j[0] - boat.x; ty = j[1] - boat.y }
            val tn = max(hypot(tx, ty), 1e-3f); tx /= tn; ty /= tn
            val k = hypot(j[0] - boat.x, j[1] - boat.y) * 0.42f
            var hx = cos(boat.heading); var hy = sin(boat.heading)
            // the route behind the boat (sailing away from it): the line leaves from the stern, straight back
            // towards it, instead of looping out ahead of the bow into a U-turn
            if (hx * (j[0] - boat.x) + hy * (j[1] - boat.y) < 0f) { hx = -hx; hy = -hy }
            val p1x = boat.x + hx * k; val p1y = boat.y + hy * k
            val p2x = j[0] - tx * k; val p2y = j[1] - ty * k
            var dry = false
            for (q in 0..14) {
                val u = q / 14f; val v = 1f - u
                val x = v * v * v * boat.x + 3 * v * v * u * p1x + 3 * v * u * u * p2x + u * u * u * j[0]
                val y = v * v * v * boat.y + 3 * v * v * u * p1y + 3 * v * u * u * p2y + u * u * u * j[1]
                curve[q * 2] = x; curve[q * 2 + 1] = y
                if (q in 2..13 && world.solid(x, y) > 0.5f) dry = true
            }
            if (!dry) break
        }
        val tail = (ji + 1) * 2
        val out = curve.copyOf(curve.size + r.size - tail)
        r.copyInto(out, curve.size, tail)
        return out
    }

    /** a straight stretch stays on water with ~3 m to spare either side */
    private fun openWater(ax: Float, ay: Float, bx: Float, by: Float): Boolean {
        val l = hypot(bx - ax, by - ay); val n = max(1, (l / 2f).toInt())
        for (i in 0..n) { val x = ax + (bx - ax) * i / n; val y = ay + (by - ay) * i / n
            if (world.solid(x, y) > 0.3f || world.solid(x + 3f, y) > 0.3f || world.solid(x - 3f, y) > 0.3f || world.solid(x, y + 3f) > 0.3f || world.solid(x, y - 3f) > 0.3f) return false }
        return true
    }

    /** the planner's line has corners at every turn: rounded (corner cutting, ends kept) so it reads like a course */
    private fun smoothRoute(p0: FloatArray): FloatArray {
        var p = p0
        repeat(3) {
            val n = p.size / 2; if (n < 3) return p
            val o = ArrayList<Float>(n * 4); o.add(p[0]); o.add(p[1])
            for (i in 0 until n - 1) {
                val ax = p[i * 2]; val ay = p[i * 2 + 1]; val bx = p[i * 2 + 2]; val by = p[i * 2 + 3]
                val l = max(hypot(bx - ax, by - ay), 1e-3f)
                val c = min(0.25f, 14f / l)          // rounds the corner over at most ~14 m either side
                if (i > 0) { o.add(ax + (bx - ax) * c); o.add(ay + (by - ay) * c) }
                if (i < n - 2) {
                    // the corner at b is only rounded where the cut stays on open water, clear of the buildings
                    val nx = p[i * 2 + 4]; val ny = p[i * 2 + 5]; val l2 = max(hypot(nx - bx, ny - by), 1e-3f); val c2 = min(0.25f, 14f / l2)
                    val qx = bx - (bx - ax) * c; val qy = by - (by - ay) * c; val rx = bx + (nx - bx) * c2; val ry = by + (ny - by) * c2
                    if (openWater(qx, qy, rx, ry)) { o.add(qx); o.add(qy) } else { o.add(bx); o.add(by) }
                }
            }
            o.add(p[p.size - 2]); o.add(p[p.size - 1])
            p = o.toFloatArray()
        }
        return p
    }
    private fun segDist(r: FloatArray, i: Int, x: Float, y: Float): Float {
        val ax = r[i * 2]; val ay = r[i * 2 + 1]; val bx = r[i * 2 + 2]; val by = r[i * 2 + 3]
        val l2 = max((bx - ax) * (bx - ax) + (by - ay) * (by - ay), 1e-6f)
        val t = (((x - ax) * (bx - ax) + (y - ay) * (by - ay)) / l2).coerceIn(0f, 1f)
        return hypot(ax + (bx - ax) * t - x, ay + (by - ay) * t - y)
    }
    private fun offRoute(r: FloatArray): Float { var m = Float.MAX_VALUE; for (i in max(0, routeSeg - 3) until min(r.size / 2 - 1, routeSeg + 48)) m = min(m, segDist(r, i, boat.x, boat.y)); return m }



    private fun drawGulls(vp: FloatArray) {
        val p = gullP ?: return; val g = gulls ?: return
        p.use(); common(p, vp, ident, -1000f, false)
        g.draw()
    }

    private fun grassRadius() = if (Settings.simple) 32f else 60f
    private fun drawGrass(vp: FloatArray) {
        grass.radius = grassRadius(); grass.update(camX, camY)
        grassP.use(); common(grassP, vp, ident, -1000f, false)
        val w = if ((Settings.liveWeather && Weather.live) || Weather.override > 0) Weather.windVecInto(windScratch) else windScratch.also { it[0] = 2.5f; it[1] = 1.2f }
        grassP.vec2("uWind", w[0], w[1]); grassP.f("uRadius", grass.radius)
        grass.draw()
    }

    /** barene: weed wraps round the prop; fully tangled, the boat is towed out to open water */
    private fun weed(dt: Float) {
        if (boat.entangle > 0.3f && !weedWarned) { weedWarned = true; Events.post("ALGHE NELL'ELICA", Events.WARN, key = "weed") }
        if (boat.entangle < 0.1f) weedWarned = false
        if (boat.entangle >= 1f) {
            if (towT == 0f) Events.post("ELICA IMPIGLIATA", Events.BAD, key = "tangled")
            towT += dt
            if (towT > 2.5f) {
                // nearest open water clear of the barene, searched in widening rings
                var done = false
                var r = 10f
                while (!done && r < 600f) {
                    for (k in 0 until 24) {
                        val a = k * 0.2618f; val x = boat.x + cos(a) * r; val y = boat.y + sin(a) * r
                        if (world.marsh(x, y) < 0.05f && world.solid(x, y) < 0.05f && world.marsh(x + 6f, y) < 0.1f && world.marsh(x - 6f, y) < 0.1f && world.solid(x + 4f, y) < 0.1f && world.solid(x, y + 4f) < 0.1f) {
                            boat.x = x; boat.y = y; boat.heading = a; done = true; break
                        }
                    }
                    r += 10f
                }
                boat.surge = 0f; boat.sway = 0f; boat.entangle = 0f; towT = 0f
                Events.post("RIMORCHIATO FUORI", Events.INFO, key = "towed")
            }
        } else towT = 0f
    }



    // ---- in and out of buildings (core/Doorstep): the others see no boat of yours meanwhile, and it comes out when there is room
    private val doorstepPeers = ArrayList<Pair<Int, FloatArray>>()
    /** the others on the water now, x, y, half length: straight from the link, since inside a hall the city's own lists stand still */
    private fun afloat(): List<FloatArray> {
        val n = net; val o = ArrayList<FloatArray>()
        if (n != null && n.online) { n.players.sample(n.serverNow(), doorstepPeers); for ((_, s) in doorstepPeers) if (s[9] <= 0.5f) o.add(floatArrayOf(s[0], s[1], 3.2f)) }
        val v = moored?.catalog?.variants
        npcBoats?.sample(npcPoses, npcIds, npcSizes); for (p in npcPoses) if (p.size > 3) o.add(floatArrayOf(p[0], p[1], (v?.getOrNull(p[3].toInt())?.len ?: 6f) / 2f))
        return o
    }
    /** the room's post, every frame wherever you are (a station, a menu): core/net/Wire */
    private fun wire() {
        com.blazebaal.venice.core.net.Wire.let { w -> w.name = Settings.playerName.ifBlank { "Marinaio" }; if (w.role != com.blazebaal.venice.core.net.Role.DISPATCHER && w.role != com.blazebaal.venice.core.net.Role.PILOT) w.role = if (com.blazebaal.venice.jobs.PoliceRun.on) com.blazebaal.venice.core.net.Role.OFFICER else com.blazebaal.venice.core.net.Role.NONE; w.homeX = floor(boat.x / 40f) * 40f; w.homeY = floor(boat.y / 40f) * 40f; w.frame(net) }
    }
    private fun doorstepTick(frameDt: Float) {
        if (Workshop.scripted()) Workshop.wayFree = { Workshop.current.let { s -> s == null || !Doorstep.taken(s.wx(0f, 0f), s.wy(0f, 0f), s.rot + PI.toFloat(), 20f, afloat()) } }
        if (Dealer.scripted()) Dealer.wayFree = { !Doorstep.taken(Dealer.worldX(Dealer.FRONT, Dealer.GATE_Y), Dealer.worldY(Dealer.FRONT, Dealer.GATE_Y), Dealer.ROT, 14f, afloat()) }
        if (StationVisit.on) StationVisit.wayFree = { !Doorstep.taken(boat.x, boat.y, boat.heading, 1f, afloat()) }
        net?.inside = if (com.blazebaal.venice.jobs.RaceRun.unseen) offWater else Doorstep.update(if (StationVisit.on) StationVisit.site else null)
        // the stations' wall is told who is really out there; and the others what you are doing
        val w = com.blazebaal.venice.jobs.StationWatch; val n = net?.takeIf { it.online }
        val tie = com.blazebaal.venice.jobs.NetTie; tie.refresh(n)
        if (!w.test) { w.names = tie.names; w.sailing = if (n == null) emptyList() else remotes.filter { it.second[9] <= 0.5f }.map { (id, s) -> floatArrayOf(Float.fromBits(tie.who(id)), s[0], s[1], s[3], s[6]) }
        w.indoor = n?.indoors?.map { (id, q) -> com.blazebaal.venice.jobs.StationWatch.Indoor(tie.who(id), q.x, q.y, q.name) } ?: emptyList() }
        com.blazebaal.venice.core.Others.pump(); com.blazebaal.venice.jobs.Duty.presence()
        sceneSafe("run") { com.blazebaal.venice.jobs.SceneRun.tick(frameDt, boat, world, ctx, !StationVisit.on && !com.blazebaal.venice.jobs.RaceRun.apart, Controls.screen == Screen.NONE && !noBoat && !police.feet && com.blazebaal.venice.jobs.PoliceRun.run == null && com.blazebaal.venice.jobs.PoliceRun.mission == null && !com.blazebaal.venice.jobs.RaidRun.busy && !com.blazebaal.venice.jobs.CrewRun.riding && com.blazebaal.venice.jobs.StationRun.dock == com.blazebaal.venice.jobs.StationRun.Dock.OFF); com.blazebaal.venice.jobs.Duty.tick(frameDt, boat, world, ctx); com.blazebaal.venice.jobs.Replay.tick(frameDt, boat) }
    }

    /** Multiplayer, every frame: start or stop the link with the setting, send this boat, and take the others (and,
     *  unless this phone is the room's host, the NPC boats) from the room, interpolated. The host runs the NPCs here
     *  as in single player and sends them up. */
    private val whoIsHere = com.blazebaal.venice.core.net.Presence()
    private fun updateNet() {
        val Online = com.blazebaal.venice.core.net.Online
        val want = com.blazebaal.venice.jobs.RaceRun.place ?: if (Settings.online && Online.room.isNotEmpty()) Online.room else ""       // (a race has a place of its own)
        // a different room (or none): leave this one first
        if (net != null && want != netRoom) { net?.stop(); net = null; npcBoats?.tell = null; remotes.clear(); Online.status = "Spento"; Online.players = 0; GameState.players = emptyList(); GameState.tags = emptyList() }
        if (want.isNotEmpty() && net == null) { net = com.blazebaal.venice.core.net.NetSession(com.blazebaal.venice.online.Lobby.wsUrl(want), wireName(), (if (npcBoats != null) Traffic.VERSION else 0), com.blazebaal.venice.core.net.Wire.post).also { q -> q.onRace = com.blazebaal.venice.jobs.RaceRun::hear; npcBoats?.let { nb -> q.onTraffic = nb::hear; q.onLink = nb::relink; nb.tell = q::tellTraffic }; q.start() }; netRoom = want; oddSaid = 0 }
        val n = net ?: return rivalsIn()
        if (n.name != wireName()) n.name = wireName()   // renamed, or a new character: the room hears it
        Online.players = if (n.online) n.names.size else 0
        if (n.online) {
            val now = n.names
            if (knownNames.isNotEmpty()) {                  // (the first list is who was already there: no news)
                whoIsHere.tick(now.filterKeys { it != n.myId }.values, System.nanoTime() / 1e9) { nm, came -> if (came) Events.post("${nm.uppercase()} È ARRIVATO", Events.GOOD, Online.label(), key = "join$nm") else Events.post("${nm.uppercase()} È USCITO", Events.INFO, Online.label(), key = "left$nm") }
            } else whoIsHere.start(now.filterKeys { it != n.myId }.values)
            knownNames = now
        } else knownNames = emptyMap()
        Online.status = when {
            n.online -> Online.label() + " · ${n.names.size} in Venezia" + " · ${n.rttMs.roundToInt()} ms"
            n.status.startsWith("connecting") -> "Mi collego..."
            else -> "Non raggiungibile, riprovo (${n.status.removePrefix("offline: ").take(40)})"
        }
        n.state(boat.x, boat.y, boat.z + boat.porpZ, boat.heading, boat.pitch + boat.porpPitch, boat.roll, boat.surge, if (boat.outboard) Outboard.packedOf(boat.leg) else 0.12f, Controls.throttle(), if (wreckT >= 0f) 1 else if (taxiMode) -(1 + TaxiRig.stageOf()) else 0)
        TabNet.frame(if (boat.tabKit > 0 && wreckT < 0f) BoatGarage.active else null, boat.tab)
        if (!n.online) { remotes.clear(); everybody.clear(); GameState.players = emptyList(); return }
        if (n.odd > oddSaid && com.blazebaal.venice.core.net.Online.warn.isEmpty()) Events.post(if (n.odd == 1) "UN GIOCATORE HA UN'ALTRA VERSIONE" else "${n.odd} GIOCATORI HANNO UN'ALTRA VERSIONE", Events.WARN, "vedono barche diverse: aggiornate il gioco", life = 8000L, key = "odd"); oddSaid = n.odd
        n.players.sample(n.serverNow(), remotes)   // per-peer delay inside Interp
        smoothRemotes(); everybody.clear(); everybody.addAll(remotes); com.blazebaal.venice.jobs.CrewRun.hide(remotes)      // before the map, the names and what is solid: who is carried has no boat
        val nm = n.names
        GameState.players = remotes.map { (id, s) -> GameState.Player(s[0], s[1], s[3], nm[id] ?: "Giocatore") }

        GameState.players = GameState.players + n.indoors.map { (id, q) -> GameState.Player(q.x, q.y, 0f, nm[id] ?: "Giocatore", q.name) }
        com.blazebaal.venice.jobs.RaidRun.pins.let { l -> if (l.isNotEmpty()) GameState.players = GameState.players + l.map { GameState.Player(it.x, it.y, 0f, (when (it.kind) { com.blazebaal.venice.core.net.Ping.Kind.HELP -> "AIUTO"; com.blazebaal.venice.core.net.Ping.Kind.SUSPECT -> "SOSPETTI"; com.blazebaal.venice.core.net.Ping.Kind.BLOCK -> "BLOCCO"; com.blazebaal.venice.core.net.Ping.Kind.DANGER -> "PERICOLO"; else -> "QUI" }) + " · " + it.name) } }
        // the other players' boats are solid too, with their velocity (a ram imparts its knock: Boat.collide);
        // a wrecked one is not (it used to stay solid while invisible)
        if (remotes.isNotEmpty()) Obstacles.npc = Obstacles.npc + remotes.filter { it.second[9] <= 0.5f && touches(it.first, it.second) }
            .map { (id, s) -> val hb = hullOf(id); floatArrayOf(s[0], s[1], s[3], RaceScene.halfLen(hb), RaceScene.halfBeam(hb), 5f, cos(s[3]) * s[6], sin(s[3]) * s[6]) }
        if (Doorstep.ghost) Obstacles.npc = Doorstep.solid(boat.x, boat.y, Obstacles.npc)
        watchRemoteDeaths()
    }

    // ---- the races (jobs/RaceRun, render/RaceScene): who one can touch, whose boat is whose, the race's own things
    private val races = RaceScene(ctx); private var raceBad = false; private val through1 = HashSet<Int>(); private var hulls: Map<Int, String> = emptyMap(); private var hullT = 9f; private val raceNear = ArrayList<FloatArray>()
    /** a race's film looks at another place than the boat's: the water and the shadows are made there */ private var filmFar = false
    private val noBoat get() = exploded || com.blazebaal.venice.jobs.RaceRun.unseen
    private val offWater = com.blazebaal.venice.core.net.Protocol.Indoors(9, 0f, 0f, "gara")
    // ---- the great events' helicopters, their public, the gates' light
    private val raceGlow = RaceGlow(); private val raceFans = RaceFans(ctx, com.blazebaal.venice.MemTrack.small); private val tvPilots = ArrayList<Heli>(); private var tvHelis: List<HeliScene> = emptyList(); private var cheerT = 0f; private val cheerAt = FloatArray(3)
    private val tvSky by lazy { Skyline(world) }
    private fun raceNow(): RaceRoute? = com.blazebaal.venice.jobs.RaceRun.let { it.view.race?.route ?: it.showing }
    private fun raceFrame(dt: Float) { val rr = com.blazebaal.venice.jobs.RaceRun; rr.remotes = remotes; val r = raceNow(); raceGlow.update(dt, r); for (b in raceGlow.bangs) { val d = hypot(b[0] - camX, b[1] - camY); Audio.event(Audio.EV_EXPLODE, (0.42f * b[2] / (1f + d / 260f)).coerceIn(0.05f, 0.5f), b[0], b[1]) }; raceGlow.bangs.clear()
        val hs = rr.helis; if (hs.isEmpty()) { if (tvHelis.isNotEmpty()) { tvHelis.forEach { it.release() }; tvHelis = emptyList(); tvPilots.clear() } } else { while (tvPilots.size < hs.size) { val q = Heli(tvSky, 7L + tvPilots.size, hs[tvPilots.size][0], hs[tvPilots.size][1], boat.x, boat.y); tvPilots.add(q); tvHelis = tvHelis + HeliScene(ctx, tv = true) { q } }
            for ((i, s) in hs.withIndex()) { tvPilots[i].follow(max(dt, 1e-4f), s.copyOf(), true) }; for (h in tvHelis) h.update(dt, true, camX, camY, camZ) }
        val great = if (rr.film != com.blazebaal.venice.jobs.RaceRun.Film.PAGE && r != null && r.champ > 0 && (rr.apart || rr.film != com.blazebaal.venice.jobs.RaceRun.Film.NONE)) r.id else ""; val near = ArrayList<FloatArray>(); if (great.isNotEmpty()) { if (!rr.unseen) near.add(floatArrayOf(boat.x, boat.y)); for ((_, s) in remotes) near.add(s) }
        raceFans.update(dt, great, camX, camY, near, rr.film == com.blazebaal.venice.jobs.RaceRun.Film.LINE || rr.film == com.blazebaal.venice.jobs.RaceRun.Film.HOME); cheerT -= dt; if (cheerT <= 0f && great.isNotEmpty() && raceFans.noise(cheerAt)) { cheerT = Audio.PARTY_S * 0.8f; Audio.event(Audio.EV_PARTY, 0.25f + 0.55f * cheerAt[2], cheerAt[0], cheerAt[1]) } }
    /** racing without a room: the computer's boats take the place of the other players' */
    private fun rivalsIn() { val l = com.blazebaal.venice.jobs.RaceRun.rivals; if (l.isEmpty()) { if (remotes.isNotEmpty() && net == null) { remotes.clear(); GameState.players = emptyList() }; return }
        remotes.clear(); remotes.addAll(l); GameState.players = l.map { (id, s) -> GameState.Player(s[0], s[1], s[3], com.blazebaal.venice.jobs.RaceRun.nameOf(id) ?: "") }
        Obstacles.npc = Obstacles.npc + l.filter { touches(it.first, it.second) }.map { (id, s) -> val hb = hullOf(id); floatArrayOf(s[0], s[1], s[3], RaceScene.halfLen(hb), RaceScene.halfBeam(hb), 5f, cos(s[3]) * s[6], sin(s[3]) * s[6]) } }
    private val rivalLooks: Map<Int, String> by lazy { val l = Presets.all.filter { !it.metahuman }; (0 until 12).associate { RaceRival.SEAT + it to Look(l[it * 5 % l.size].id).encode() } }
    private inline fun raceSafe(what: String, f: () -> Unit) { if (!raceBad) try { f() } catch (e: Throwable) { android.util.Log.e("Venice", "race $what", e); SelfTest.fault("race $what: ${e.javaClass.simpleName} ${e.message}"); raceBad = true; resetState(); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glBindVertexArray(0) } }
    private fun raceNo() = Events.post("SEI IN GARA", Events.WARN, "prima arriva in fondo, o abbandona la gara", cooldownMs = 2500)
    private fun hullOf(id: Int): String = hulls[id] ?: com.blazebaal.venice.jobs.RaceRun.boatOf(id).takeIf { RaceScene.known(it) } ?: "starter"
    /** a boat one goes through (in a race when we aren't, or the other way round) turns solid only once it is clear of ours */
    private fun touches(id: Int, s: FloatArray): Boolean { if (!com.blazebaal.venice.jobs.RaceRun.solid(id)) { through1.add(id); return false }; if (id in through1) { if (hypot(s[0] - boat.x, s[1] - boat.y) < 9f) return false; through1.remove(id) }; return true }
    private fun raceTick(dt: Float, paused: Boolean) {
        hullT += dt; if (hullT > 0.7f) { hullT = 0f; Others.keep("hull", BoatGarage.active.toByteArray()); val md = BoatGarage.modsOf(BoatGarage.activeModel().id); val ld = WorkshopCatalog.loaded; com.blazebaal.venice.jobs.OwnerKit.tell(if (ld) ownLook.ledColor else null, ld && md.level("spot_bar") > 0, ld && md.level("nav_lights") > 0, ld && md.level("ambient") > 0); hulls = Others.all("hull").mapValues { String(it.value).take(16) }.filterValues { RaceScene.known(it) } }
        raceSafe("tick") { com.blazebaal.venice.jobs.RaceRun.tick(dt, boat, net, ctx); raceFrame(if (paused) 0f else dt)
            raceNear.clear(); raceNear.add(floatArrayOf(boat.x, boat.y)); for ((_, s) in remotes) if (hypot(s[0] - camX, s[1] - camY) < 120f) raceNear.add(s)
            races.update(if (paused) 0f else dt, camX, camY, boat.time, boat.waveAmp, DayCycle.night, raceNear) }
    }
    private val crowdP = Array(14) { FloatArray(6 + 2 * NpcBoats.RIDER_F) }; private val crowdSize = Array(14) { FloatArray(2) }
    /** people come to watch from their boats, along the course */
    private fun crowdPoses(poses: MutableList<FloatArray>, ids: MutableList<Int>, sizes: MutableList<FloatArray>) {
        if (RaceWater.courses.isEmpty() || com.blazebaal.venice.jobs.RaceRun.apart) return; val vs = moored?.catalog?.variants ?: return; var k = 0; val most = if (Settings.simple) 5 else crowdP.size
        for (r in RaceWater.courses) for ((i, c) in r.crowd.withIndex()) { if (k >= most) return; if (hypot(c[0] - camX, c[1] - camY) > 330f) continue
            val base = CROWD[(i * 7 + r.id.length) % CROWD.size]; val n = bigV.getOrPut(base) { vs.withIndex().filter { it.value.base == base && it.value.propulsion != "row" && !it.value.covered && "polizia" !in it.value.model }.map { it.index }.ifEmpty { listOf(vs.indexOfFirst { it.base == "barchino" }) } }; val vi = n[(i * 5 + r.gates.size) % n.size]; if (vi < 0) continue
            val w = vs[vi]; val p = crowdP[k]; p[0] = c[0]; p[1] = c[1]; p[2] = c[2]; p[3] = vi.toFloat(); p[4] = 0f; p[5] = 2f
            for (q in 0..1) { val o = 6 + q * NpcBoats.RIDER_F; p[o] = 1f; p[o + 1] = if (q == 0) -0.5f else 0.7f; p[o + 2] = if (q == 0) 0.35f else -0.30f; p[o + 3] = 0.42f; p[o + 4] = 1.57f + 0.3f * sin(time * 0.6f + i + q); p[o + 5] = CROWD_C[(i * 3 + q) % CROWD_C.size].toFloat(); p[o + 6] = 0x20242E.toFloat(); p[o + 7] = 0xC68F6E.toFloat(); p[o + 8] = (if ((i + q) % 3 == 0) 0x6B4A2A else 0x2A211C).toFloat() }
            crowdSize[k][0] = w.len / 2f; crowdSize[k][1] = w.beam; poses.add(p); ids.add(990080 + k); sizes.add(crowdSize[k]); k++ }
    }
    /** Another player dying, seen from here. His flags go to 1 at the fatal crash and stay until respawn (the
     *  same signal old clients use to hide him). From outside the boat blows up INSTANTLY at the impact:
     *  fireball, shockwave, the hull in burning pieces that float and sink, his tag gone. The crash second
     *  and its slow motion exist only on his own WASTED screen. Joining mid-wreck (never seen alive) does
     *  not replay an explosion that already happened. */
    private fun watchRemoteDeaths() {
        val seen = HashSet<Int>()
        for ((id, s) in remotes) {
            seen.add(id)
            if (s[9] > 0.5f) {
                if (id in remoteWasAlive && id !in remoteExploded) { remoteExploded.add(id); spawnRemoteExplosion(s) }
            } else {
                remoteWasAlive.add(id); remoteExploded.remove(id)
            }
        }
        remoteWasAlive.retainAll(seen); remoteExploded.retainAll(seen)
    }

    private fun spawnRemoteExplosion(s: FloatArray) {
        val d = hypot(s[0] - boat.x, s[1] - boat.y)
        if (d > 700f) return
        val vx = cos(s[3]) * s[6]; val vy = sin(s[3]) * s[6]
        remoteBlast.explode(s[0], s[1], max(0.3f, s[2] + 0.7f), vx, vy)
        val bm = remoteMatrix(s)
        val rnd = java.util.Random()
        // the whole hull in pieces, thrown out from the centre and up, burning as they fly and float
        for (ci in chunkBin.indices) {
            val cc = chunkCentres[ci]; val w = objToWorld(bm, cc[0], cc[1], cc[2])
            val ox = w[0] - s[0]; val oy = w[1] - s[1]; val ol = max(0.3f, hypot(ox, oy))
            val sp = 5f + rnd.nextFloat() * 10f
            remoteBlast.fling(Blast.Piece(ci, bm, w[0], w[1], w[2]), vx * 0.5f + ox / ol * sp, vy * 0.5f + oy / ol * sp,
                5f + rnd.nextFloat() * 11f, 2f + rnd.nextFloat() * 9f, if (rnd.nextFloat() < 0.6f) 3f + rnd.nextFloat() * 5f else 0f)
        }
        val cw = objToWorld(bm, -0.32f, 0f, 0.72f); remoteBlast.fling(Blast.Piece(-1, bm, cw[0], cw[1], cw[2]), vx * 0.3f, vy * 0.3f, 13f, 8f, 4f)
        val ew = objToWorld(bm, -0.3f, 0f, 0.6f); remoteBlast.fling(Blast.Piece(-2, bm, ew[0], ew[1], ew[2]), vx * 0.3f - cos(s[3]) * 4f, vy * 0.3f - sin(s[3]) * 4f, 10f, 5f, 6f)
        val g = objToWorld(bm, 2.0f, 0f, 1.1f); remoteBlast.shards(g[0], g[1], g[2], vx, vy)
        fx.burst(s[0], s[1], 1f)
        // flash and shake by distance: blinding across the rio, a flicker across the lagoon
        val k = (1f - d / 160f).coerceIn(0f, 1f)
        blastFlash = max(blastFlash, k * k)
        remoteShake = max(remoteShake, k * k)
        Audio.event(Audio.EV_EXPLODE, 1f, s[0], s[1])
    }

    /** the others' boats come 30 times a second with the bob of THEIR phone's waves: height, pitch and roll blended
     *  between packets that way shook the boat. They are eased here (a fraction of a second), and a boat that jumped
     *  (respawn, teleport) is taken as it is. Position and heading stay exact. */
    private val remoteEase = HashMap<Int, FloatArray>()
    private var remoteEaseT = 0L
    private fun smoothRemotes() {
        val now = System.nanoTime(); val dt = ((now - remoteEaseT) / 1e9f).coerceIn(0f, 0.1f); remoteEaseT = now
        val k = 1f - exp(-dt / 0.18f)
        val seen = HashSet<Int>()
        for (i in remotes.indices) {
            val (id, s) = remotes[i]; seen.add(id)
            val e = remoteEase[id]
            if (e == null || hypot(s[0] - e[0], s[1] - e[1]) > 30f) { remoteEase[id] = floatArrayOf(s[0], s[1], s[2], s[4], s[5]); continue }
            e[0] = s[0]; e[1] = s[1]
            e[2] += (s[2] - e[2]) * k; e[3] += (s[4] - e[3]) * k; e[4] += (s[5] - e[4]) * k
            val c = s.copyOf(); c[2] = e[2]; c[4] = e[3]; c[5] = e[4]
            remotes[i] = id to c
        }
        remoteEase.keys.retainAll(seen)
    }

    /** the other players' boats: the same model as ours, its outboard tilted by their trim */
    /** the other players' names over their boats: where each lands on the screen (0..1), for the HUD to draw */
    private fun publishTags(vp: FloatArray) {
        val n = net
        val now = System.currentTimeMillis(); val marks = com.blazebaal.venice.jobs.Duty.marks.filter { now - it.at < 60000L }; if (remotes.isEmpty() && marks.isEmpty()) { if (GameState.tags.isNotEmpty()) GameState.tags = emptyList(); return }
        val names = n?.names ?: emptyMap(); val out = ArrayList<GameState.Tag>(remotes.size)
        for ((id, s) in remotes) {
            if (id in remoteExploded) continue                     // his tag vanishes with the boat
            val d = hypot(s[0] - boat.x, s[1] - boat.y)
            if (d > 900f) continue
            val x = s[0]; val y = s[1]; val z = s[2] + 2.6f
            val cw = vp[3] * x + vp[7] * y + vp[11] * z + vp[15]
            if (cw < 0.5f) continue
            val nx = (vp[0] * x + vp[4] * y + vp[8] * z + vp[12]) / cw; val ny = (vp[1] * x + vp[5] * y + vp[9] * z + vp[13]) / cw
            if (nx < -1.1f || nx > 1.1f || ny < -1.1f || ny > 1.1f) continue
            out.add(GameState.Tag(nx * 0.5f + 0.5f, 0.5f - ny * 0.5f, names[id] ?: com.blazebaal.venice.jobs.RaceRun.nameOf(id) ?: "Giocatore", d, s[9] > 0.5f, com.blazebaal.venice.jobs.RaceRun.view.let { v -> v.race?.let { q -> if (q.live) v.order.indexOfFirst { it.seat == id && it.out.isEmpty() } + 1 else 0 } ?: 0 }, !com.blazebaal.venice.jobs.RaceRun.solid(id)))
        }
        for (q in marks) { val z = 5f; val cw = vp[3] * q.x + vp[7] * q.y + vp[11] * z + vp[15]; if (cw < 0.5f) continue; val nx = (vp[0] * q.x + vp[4] * q.y + vp[8] * z + vp[12]) / cw; val ny = (vp[1] * q.x + vp[5] * q.y + vp[9] * z + vp[13]) / cw; if (abs(nx) < 1.1f && abs(ny) < 1.1f) out.add(GameState.Tag(nx * 0.5f + 0.5f, 0.5f - ny * 0.5f, q.text, hypot(q.x - boat.x, q.y - boat.y), false)) }
        GameState.tags = out
    }

    /** another player's boat: the same pose matrix as ours (boatModel), from what the room sent */
    /** the name the room gets: the player's name and their character (others see who is at your helm) */
    private fun wireName() = Settings.playerName.ifBlank { "Marinaio" } + (if (Settings.character.isNotEmpty()) com.blazebaal.venice.core.net.Protocol.LOOK_SEP + Settings.character else "")
    /** the other players' characters at their helms: the nearest few, loaded as they come close */
    private val remoteDrivers = HashMap<Int, Driver>()
    /** bodies nobody needs now: their model is let go, the shader and the worker wait for the next one (each used to be built again, and its shader never freed) */
    private val parkedDrivers = ArrayList<Driver>()
    private fun park(d: Driver) { d.release(); if (parkedDrivers.size < 4) parkedDrivers.add(d) else d.shutdown() }
    private val driverSlots = IntArray(4)
    private val driverDistances = FloatArray(4)
    private val driverTransforms = Array(4) { FloatArray(16) }
    private fun drawRemoteDrivers(vp: FloatArray, dt: Float) {
        val n = net
        if ((n == null || !n.online) && com.blazebaal.venice.jobs.RaceRun.rivals.isEmpty() || remotes.isEmpty() || driverBroken) { if (remoteDrivers.isNotEmpty()) { remoteDrivers.values.forEach { park(it) }; remoteDrivers.clear() }; return }
        val looks = if (com.blazebaal.venice.jobs.RaceRun.rivals.isNotEmpty()) rivalLooks else n!!.looks
        // who: within 60 m, in view, at most 4 (each is a few MB and a few thousand triangles)
        var count = 0
        for (i in remotes.indices) {
            val (id,s) = remotes[i]
            if (s[9] >= 0.5f || s[9] <= -0.5f || looks[id] == null) continue
            val dx = s[0]-camX; val dy = s[1]-camY
            // (who has a body already keeps it unless another is clearly closer: in a race the order of the nearest changes all the time)
            val dist = (dx*dx + dy*dy) * (if (id in remoteDrivers) 0.55f else 1f)
            if (dist >= 3600f) continue
            var pos = count
            while (pos > 0 && driverDistances[pos-1] > dist) {
                if (pos < 4) {
                    driverSlots[pos] = driverSlots[pos-1]
                    driverDistances[pos] = driverDistances[pos-1]
                }
                pos--
            }
            if (pos < 4) {
                driverSlots[pos] = i; driverDistances[pos] = dist
                count = min(4,count+1)
            }
        }
        val entries = remoteDrivers.entries.iterator()
        while (entries.hasNext()) {
            val entry = entries.next()
            if ((0 until count).none { remotes[driverSlots[it]].first == entry.key }) {
                park(entry.value)
                entries.remove()
            }
        }
        val k = lowK()
        for (slot in 0 until count) {
            val (id,s) = remotes[driverSlots[slot]]
            val d = remoteDrivers.getOrPut(id) { parkedDrivers.removeLastOrNull() ?: Driver(ctx) }
            val duty = officerSeat(id); if (d.ready || d.reading || remoteDrivers.values.none { it.reading }) d.want(if (duty) uniformed(looks[id] ?: "") else looks[id] ?: "") /* one body read and sent to the GPU at a time: a grid full of boats used to ask for four in one frame */; d.helm = if (duty) Helms.PILOTINA else helmOf(hullOf(id))
            val f = transforms.set(s[0],s[1],s[2],s[3],-s[4],s[5],1f,0f,driverTransforms[slot])
            val seen = sphereVisible(s[0], s[1], 1f, 3f)
            val arm = if (duty) com.blazebaal.venice.core.net.Wire.others().firstOrNull { it.seat == id }?.let { com.blazebaal.venice.jobs.RaidRun.gunOf(it.who) } else null; gunfight.wheelArm(d, arm.takeIf { police.on })      // the pistol in his hand is seen here too
            val hb = if (duty) com.blazebaal.venice.jobs.CrewRun.body(com.blazebaal.venice.jobs.NetTie.who(id)) else null
            d.update(f, if (seen && s[9] >= -0.5f) -remoteYaw(id, s) / Outboard.STEER * 1.7f else 0f, hb?.look ?: 0f, hb?.pitch ?: 0.12f, dt, s[6], visible = seen); if (d.ready) com.blazebaal.venice.jobs.NetTie.who(id).let { w -> if (w != 0) com.blazebaal.venice.core.net.Party.sees(w, d.eye[0], d.eye[1], d.eye[2]) }; if (police.on && seen) gunfight.wheelGun(d, com.blazebaal.venice.jobs.NetTie.who(id))
            if (d.ready && seen && !(duty && com.blazebaal.venice.core.net.Wire.others().firstOrNull { it.seat == id }?.let { com.blazebaal.venice.jobs.RaidRun.away(it.who) || com.blazebaal.venice.jobs.SceneRun.afoot(it.who) } == true))      // (he is over there making an arrest)
                d.draw(vp, false, sunDir, litSun(k), litSky(k), litCam(), 1f)
        }
    }
    private val helmsOf = HashMap<String, Helms.Helm?>()
    /** where one sits in that boat; null: the first boat's own */ private fun helmOf(b: String): Helms.Helm? = if (b == "starter") null else helmsOf.getOrPut(b) { RaceScene.helm(b) }
    private val uniforms = HashMap<String, String>()
    private fun uniformed(l: String) = if (l.isEmpty()) l else uniforms.getOrPut(l) { try { Look.decode(l).let { JobRules.uniforms["polizia"]?.on(it)?.encode() } ?: l } catch (e: Exception) { l } }
    private fun remoteMatrix(s: FloatArray, out: FloatArray = FloatArray(16)) =
        transforms.set(s[0],s[1],s[2],s[3],-s[4],s[5],Boat.SCALE,Boat.MESH_CX,out)
    private val CROWD = arrayOf("barchino", "topa", "taxi", "cofano", "barchino", "topetta"); private val CROWD_C = intArrayOf(0xB5342B, 0x2F5D8C, 0xE8E4DA, 0x3E6B4A, 0xD9A441, 0x5B4A7A, 0x24292F)
    private val yawOf = HashMap<Int, FloatArray>()
    /** how another player's motor is steered: read off the way their boat turns */
    private fun remoteYaw(id: Int, s: FloatArray): Float { val q = yawOf.getOrPut(id) { floatArrayOf(s[3], 0f, boat.time) }; val dt = boat.time - q[2]; if (dt > 0.01f) { val w = (LiveBoats.wrap(s[3] - q[0]) / dt).coerceIn(-1.5f, 1.5f); val want = -(w / (0.16f + 0.05f * min(abs(s[6]), 9f))).coerceIn(-1f, 1f) * Outboard.STEER; q[1] += (want - q[1]) * min(1f, dt * 4f); q[0] = s[3]; q[2] = boat.time }; return q[1] }
    /** another player's trim tabs, where he has them now (the matrix of his hull is the one just used: about its middle, in metres) */
    private val remoteTabArt = TabArt(); private val tabM = FloatArray(16)
    private fun remoteTabs(id: Int, hull: String, dist: Float, reflection: Boolean, see: Float) {
        if (reflection || dist > 70f) return; val q = TabNet.of(com.blazebaal.venice.jobs.NetTie.who(id), hull) ?: return; val f = TrimTabs.of(hull) ?: return; val s = remotes.firstOrNull { it.first == id }?.second ?: return
        transforms.set(s[0], s[1], s[2], s[3], -s[4], s[5], 1f, 0f, tabM); for (i in 0..2) tabM[12 + i] -= tabM[i] * f.mid
        glUniform4f(generic.loc("uTilt"), 0f, 0f, 0f, 0f); generic.f("uPaintOn", 0f); if (see < 1f) glUniform1f(generic.loc("uDither"), see); remoteTabArt.draw(generic, hull, tabM, 1f, q[0], q[2]); if (see < 1f) glUniform1f(generic.loc("uDither"), 0f)
    }
    private fun drawRemotes(reflection: Boolean) {
        for ((id, s) in remotes) {
            if (id in remoteExploded) continue                     // blown up: pieces and smoke, no boat
            if (hypot(s[0] - camX, s[1] - camY) > drawDist || !sphereVisible(s[0], s[1], 1f, 6f)) continue
            if (s[9] in -0.5f..0.5f && officerSeat(id)) { if (!police.on) continue; if (police.launchAt(generic, transforms.set(s[0], s[1], s[2], s[3], -s[4], s[5], 1f, 0f, remoteModel), hypot(s[0] - camX, s[1] - camY), false, com.blazebaal.venice.jobs.RaidRun.busy, com.blazebaal.venice.jobs.OwnerKit.of(com.blazebaal.venice.jobs.NetTie.who(id)))) continue }
            if (s[9] < -0.5f) {
                // another player on a taxi shift: the hull, and the fit-out they have paid for
                val mb = moored ?: continue
                mb.drawPlayer(generic, s[0], s[1], s[3], s[6], boat.time, boat.waveAmp, mine = false)
                generic.mat4("uModel", mb.otherModel); glUniform4f(generic.loc("uTilt"), 0f, 0f, 0f, 0f)
                TaxiRig.stage((-s[9] - 1f).roundToInt().coerceIn(0, 4)).draw()
                continue
            }
            val dist = hypot(s[0] - camX, s[1] - camY); val hb = hullOf(id); val see = if (com.blazebaal.venice.jobs.RaceRun.solid(id) || com.blazebaal.venice.jobs.RaceRun.view.let { it.step == com.blazebaal.venice.jobs.RaceRun.Step.COUNT || it.step == com.blazebaal.venice.jobs.RaceRun.Step.RACE && it.race?.men?.any { m -> m.seat == id } == true }) 1f else 0.55f
            // his own boat, light enough for a whole grid (the first boat right beside us keeps its full model, with the engine that steers)
            if (hb != "starter" || see < 1f || dist > 16f || com.blazebaal.venice.jobs.RaceRun.locked) { var ok = false; raceSafe("boats") { ok = races.boat(generic, hb, transforms.set(s[0], s[1], s[2], s[3], -s[4], s[5], 1f, 0f, remoteModel), dist, reflection, see) }; if (ok) { remoteTabs(id, hb, dist, reflection, see); continue } }
            remoteTabs(id, hb, dist, reflection, 1f)
            remoteMatrix(s, remoteModel)
            generic.mat4("uModel", remoteModel)
            glUniform4f(generic.loc("uTilt"), -0.08f, 0.55f, Outboard.unpack(s[7]), 2f + remoteYaw(id, s))
            bodyMesh?.draw(); wheelMesh?.draw(); cowlMesh?.draw(); glassMesh?.draw()
        }
        glUniform4f(generic.loc("uTilt"), 0f, 0f, 0f, 0f)
    }

    /** the column of water behind our outboard: it comes with the trim up past half and the speed past ~45 km/h,
     *  and grows with both (trimmed right out at top speed: a tall rooster tail) */
    private fun playerColumn(kmh: Float, trim01: Float) = smoothstep(45f, 115f, kmh) * (0.25f * smoothstep(0.3f, 0.5f, trim01) + 0.75f * smoothstep(0.55f, 0.82f, trim01))
    /** spray at the bow: when the hull is pushing water (planing hump, trimmed in), less with the bow trimmed out */
    // the bow throws sheets of spray while it pushes water (getting on the plane, ~15-55 km/h); on the plane it rides clear
    private fun playerBow(kmh: Float, trim01: Float) = smoothstep(15f, 30f, kmh) * (1f - smoothstep(45f, 70f, kmh)) * (1f - 0.55f * trim01)
    private fun smoothstep(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    private val lastView = FloatArray(16); private var lastFovPix = 0.001f
    private val nav = NavLights()
    private var glowP: Program? = null
    private var glowMesh: DynMesh? = null
    /** navigation lights on every boat under way after dark (render/NavLights), one additive draw */
    private fun drawNavLights(vp: FloatArray) {
        val lightsOn = com.blazebaal.venice.ui.Settings.navLights
        val k = if (!lightsOn) 0f else ((DayCycle.night - 0.25f) / 0.5f).coerceIn(0f, 1f).let { if (com.blazebaal.venice.ui.Settings.dayNight == 1) 0f else it }
        val raiding = com.blazebaal.venice.jobs.RaidRun.near(camX, camY, 420f).isNotEmpty()
        if (k <= 0f && !bigBoat && !fishing.on && !raiding && remotes.none { it.second[9] < -0.5f }) return
        if (glowP == null) { glowP = try { Program(Shaders.GLOW_VS, Shaders.GLOW_FS, "glow") } catch (e: Throwable) { null }; glowMesh = DynMesh(NavLights.F, intArrayOf(3, 2, 3, 1), NavLights.MAX * NavLights.F) }
        val p = glowP ?: return; val mesh = glowMesh ?: return
        nav.begin(camX, camY)
        if (fishing.on) { fishing.shoals.lights(nav, camX, camY, DayCycle.night); if (DayCycle.night > 0.1f && fishing.market.lamp(stallAt)) nav.light(stallAt[0], stallAt[1], stallAt[2], 1.2f * DayCycle.night, 0.95f * DayCycle.night, 0.55f * DayCycle.night, 0.16f) }
        if (raiding) raidSafe("lights") { raid.lights(nav, k) }
        val cat = moored?.catalog
        // the NPC boats and the other players (a light only where there is a boat to see: the traffic's hulls end before the city does)
        if (k > 0f) for (i in npcPoses.indices) {
            val q = npcPoses[i]
            if (hypot(q[0] - camX, q[1] - camY) > min(drawDist, MooredBoats.SEEN_M) || npcIds[i] >= 990060) continue
            val base = cat?.variants?.getOrNull(q[3].toInt())?.base ?: continue
            val (sideZ, whiteZ) = when (base) { "taxi" -> 1.25f to 2.0f; "mototopo" -> 1.4f to 2.6f; "barge" -> 2.4f to 2.9f; "gondola" -> 0.9f to 1.2f; "sandolo", "sciopon" -> 0.55f to 1.1f; else -> 0.8f to 1.4f }
            nav.boat(q[0], q[1], 0f, q[2], npcSizes[i][0], npcSizes[i][1] / 2, sideZ, whiteZ, k)
        }
        if (k > 0f) for ((_, q) in remotes) if (q[9] < 0.5f && q[9] > -0.5f) nav.hull(remoteMatrix(q,remoteModel), k)
        // the vaporetti (masthead lights high up on the wheelhouse)
        if (k > 0f) for (o in Obstacles.boats) if (hypot(o[0] - camX, o[1] - camY) < drawDist) nav.boat(o[0], o[1], 0f, o[2], o[3], o[4], 2.6f, 3.6f, k, true)
        // taxis of ours, ours and the other players': yellow roof light, and from the second fit-out stage warm lamps inside
        for ((_, q) in remotes) if (q[9] < -0.5f && hypot(q[0] - camX, q[1] - camY) < drawDist) taxiLights(q[0], q[1], q[3], (-q[9] - 1f).roundToInt(), k)
        // ours
        if (!noBoat) { if (taxiMode) taxiLights(boat.x, boat.y, boat.heading, TaxiRig.stageOf(), k) else if (police.on) policeSafe("lights") { police.lights(nav, k); heli.lights(nav, k, camX, camY, camZ) } else if (k > 0f && ambArt == null) nav.ownBoat(boatModel(), k) }
        // the ambulance's blue lamps: their glow by day too, stronger in the dark
        ambArt?.let { a -> val g = a.lit(boat.time); val pm = moored?.playerModel; if (g >= 0 && pm != null && pm[15] != 0f) { val q = AmbulanceArt.LAMPS[g]; val e = 0.55f + 0.45f * DayCycle.night; for (i in 0..2) { val x = q[i * 3]; val y = q[i * 3 + 1]; val z = q[i * 3 + 2]; nav.light(pm[0] * x + pm[4] * y + pm[8] * z + pm[12], pm[1] * x + pm[5] * y + pm[9] * z + pm[13], pm[2] * x + pm[6] * y + pm[10] * z + pm[14], 0.10f * e, 0.32f * e, 1.0f * e, 0.24f) } } }
        if (nav.n == 0) return
        mesh.upload(nav.data, nav.n * NavLights.F)
        glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE); glDepthMask(false)
        p.use(); p.mat4("uVP", vp); p.vec3("uCam", camX, camY, camZ); p.f("uTime", time); p.f("uPix", lastFovPix)
        p.vec3("uCamR", lastView[0], lastView[4], lastView[8]); p.vec3("uCamU", lastView[1], lastView[5], lastView[9])
        mesh.draw(GL_TRIANGLES)
        glDepthMask(true); glDisable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
    }

    /** a taxi of ours: the side lights and the stern light as any boat's, a yellow all-round light on the roof sign
     *  (always a little lit), and from stage 2 the warm lamps of the cabin */
    /** the taxi's lights where the hull has them, carried by the hull's own matrix (they used to stay put in the air
     *  while the bow rose): red and green sidelights on the cockpit's sides, the cabin's lamps inside. No white
     *  masthead and no roof sign glow (they floated over the boat). */
    private fun taxiLights(x: Float, y: Float, h: Float, stage: Int, k: Float) {
        val m = moored?.playerModel ?: return
        if (m[15] == 0f) return
        fun at(lx: Float, ly: Float, lz: Float, r: Float, g: Float, b: Float, size: Float) =
            nav.light(m[0] * lx + m[4] * ly + m[8] * lz + m[12], m[1] * lx + m[5] * ly + m[9] * lz + m[13], m[2] * lx + m[6] * ly + m[10] * lz + m[14], r, g, b, size)
        if (k > 0f) { at(1.55f, 0.86f, 0.98f, 1.0f * k, 0.08f * k, 0.06f * k, 0.09f); at(1.55f, -0.86f, 0.98f, 0.08f * k, 0.9f * k, 0.25f * k, 0.09f) }
        if (stage >= 2) for (l in TaxiRig.lamps) at(l[0], l[1], l[2], 1.0f * (0.25f + 0.75f * k), 0.78f * (0.25f + 0.75f * k), 0.45f * (0.25f + 0.75f * k), 0.09f)
    }

    /** Airborne spray and the older, textured propeller trail, draped over the new water field. */
    private fun drawWakeDecals(vp: FloatArray) {
        val p = decalP ?: return
        decals.begin()
        decals.simple = Settings.simple
        val cat = moored?.catalog
        if (!noBoat && !rowing && shift?.auto == null) {
            val beam = if (taxiMode) TaxiShift.HALF_BEAM else Boat.HALF_BEAM
            decals.boat(-1,boat.x,boat.y,boat.heading,if (boat.airborne || boat.ventilation > 0.85f) 0f else boat.surge,
                playerProp,2f*beam,Boat.TOP_SPEED,true,boat.time,foamOnly=true,world=world)
        }
        if (!noBoat && !rowing && shift?.auto == null && abs(boat.surge)>0.65f) {
            val hl = if (taxiMode) 5.1f else Boat.HALF_LEN
            val hb = if (taxiMode) TaxiShift.HALF_BEAM else Boat.HALF_BEAM
            val kmh = boat.speedKmh(); val tr = Controls.trimPct / 100f
            // Effects handles local prop spray; the baked layer is only for
            // bow sheets and impact spray here, not a second stern column.
            val bow = if (boat.airborne) 0f else playerBow(kmh, tr)
            decals.throwUp(-1, boat.x, boat.y, boat.heading, hl, hb, 0f, bow, camX, camY, boat.time, playerProp)
            // a slam (porpoising, or landing from a jump): a burst of spray left on the water where the hull hit
            if (boat.splash > lastSplash + 0.4f && boat.splash > 0.9f && boat.speedKmh() > 12f)
                decals.slam(boat.x, boat.y, boat.heading, hl, hb, boat.splash / 2.6f, boat.time)
            lastSplash = boat.splash
        }
        decals.bursts(boat.time)
        // A 0.4 m spray feature below two internal pixels. Leave hull physics and wake history alone.
        val sprayRange = (0.2f / lastFovPix).coerceIn(90f,350f)
        for ((id, q) in remotes) if (hypot(q[0] - camX, q[1] - camY) < 350f) {
            if (id in remoteExploded) continue
            val taxi = q[9] < -0.5f
            val prop = if (taxi) WakeWaves.TAXI else WakeWaves.RUNABOUT
            val beam = if (taxi) TaxiShift.HALF_BEAM else Boat.HALF_BEAM
            if (hypot(q[0]-camX,q[1]-camY)<125f && (taxi || q[7] < 1.15f)) decals.boat(200000+id,q[0],q[1],q[3],q[6],
                prop,2f*beam,Boat.TOP_SPEED,true,boat.time,foamOnly=true,world=world)
            if (abs(q[6])<0.65f || hypot(q[0]-camX,q[1]-camY)>sprayRange || !sphereVisible(q[0],q[1],2f,20f)) continue
            decals.throwUp(200000 + id, q[0], q[1], q[3], if (taxi) 5.1f else Boat.HALF_LEN, if (taxi) TaxiShift.HALF_BEAM else Boat.HALF_BEAM, if (q[7] > 1.1f) 0f else playerColumn(q[6] * 3.6f, min(1f, q[7])), playerBow(q[6] * 3.6f, min(1f, q[7])), camX, camY, boat.time, prop)
        }
        for (i in npcPoses.indices) {
            val q = npcPoses[i]
            val dNpc = hypot(q[0] - camX, q[1] - camY)
            if (dNpc > 350f) continue
            val variant = cat?.variants?.getOrNull(q[3].toInt()) ?: continue
            val top = NpcBoats.top(variant.base); val planing = top > 8f
            val prop = moored?.propDistance(variant,npcIds[i]) ?: continue
            if (dNpc < 78f) decals.boat(npcIds[i],q[0],q[1],q[2],q[4],prop,npcSizes[i][1],top,
                planing,boat.time,foamOnly=true,world=world)
            if (planing && dNpc < sprayRange && sphereVisible(q[0], q[1], 2f, 20f)) {
                // the prop wash: a low column once it is moving (taxis in the canal too), tall flat out; the bow sheets over the hump
                val f = q[4] / top
                val col = (0.22f * smoothstep(0.08f, 0.3f, f) + 0.5f * smoothstep(0.6f, 1f, f)) * smoothstep(0.5f, 2f, q[4]) * (1f - (moored?.ride(npcIds[i])?.air ?: 0f))
                decals.throwUp(npcIds[i], q[0], q[1], q[2], npcSizes[i][0], npcSizes[i][1] / 2, col, 0.8f * smoothstep(0.1f, 0.3f, f) * (1f - smoothstep(0.4f, 0.65f, f)), camX, camY, boat.time, prop)
            }
        }
        for (w in live.wakes) if (hypot(w[0]-camX,w[1]-camY)<112f)
            decals.boat(300000+w[6].toInt(),w[0],w[1],w[2],w[3],w[4],w[5],6f,false,boat.time,foamOnly=true,world=world)
        decals.end(boat.time)
        if (decals.sprayN == 0 && decals.wakeN == 0) return
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        p.use(); common(p, vp, ident, -1000f, false)
        p.f("uWaveOn", if (Settings.simple) 0f else 1f); p.f("uWaveAmp", boat.waveAmp)
        p.i("uTex", 7); glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, foamT); p.i("uFoamT", 6)
        if (decals.wakeN > 0) {
            bindWakes(p)
            p.vec3("uCenter",floor(boat.x/4f)*4f,floor(boat.y/4f)*4f,0f)
            p.f("uMode",3f)
            trailDecalMesh.upload(decals.wake,decals.wakeN*WakeDecals.F); trailDecalMesh.draw(GL_TRIANGLES)
        }
        if (decals.sprayN > 0) {
            p.vec3("uCenter",floor(camX/40f)*40f,floor(camY/40f)*40f,0f)
            glActiveTexture(GL_TEXTURE7); glBindTexture(GL_TEXTURE_2D, sprayT); p.f("uMode", 1f)
            sprayDecalMesh.upload(decals.spray, decals.sprayN * WakeDecals.F); sprayDecalMesh.draw(GL_TRIANGLES)
        }
        glDepthMask(true); glDisable(GL_BLEND)
    }

    private fun foam(p: Program) { glActiveTexture(GL_TEXTURE11); glBindTexture(GL_TEXTURE_2D, foamT); p.i("uFoamT", 11) }

    private fun drawSmoke(vp: FloatArray) {
        if (Settings.simple) return   // Semplice has no smoke: don't build/upload it every frame either
        val src = live.smokeP; var n = 0
        for (i in 0 until live.smokeN) {
            val o = i * 9; val t = src[o + 5] / src[o + 6]
            val q = n * 6
            smokeData[q] = src[o]; smokeData[q + 1] = src[o + 1]; smokeData[q + 2] = src[o + 2]
            smokeData[q + 3] = src[o + 7] * (1f + t * 2.5f)                       // puffs grow as they rise
            smokeData[q + 4] = (0.10f + 0.30f * src[o + 8]) * min(1f, t * 8f) * (1f - t) // fade in, then out
            smokeData[q + 5] = src[o + 8] * (1f - t * 0.7f)
            n++
        }
        if (n == 0) return
        val sp = smokeP ?: return
        smokeMesh.upload(smokeData, n)
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        sp.use(); common(sp, vp, ident, -1000f, false); foam(sp)
        smokeMesh.draw()
        glDepthMask(true); glDisable(GL_BLEND)
    }

    private fun drawSpray(vp: FloatArray) {
        val n = fx.buildInstances(sprayData)
        if (n == 0) return
        sprayMesh.upload(sprayData, n)
        glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
        sprayP.use(); common(sprayP, vp, ident, -1000f); foam(sprayP)
        sprayMesh.draw()
        glDepthMask(true); glDisable(GL_BLEND)
    }

    /** City sun shadow: ~460 m square ahead of the camera, cached; redrawn only when that square moves (96 m grid)
     *  or new tiles arrive inside it. */
    private fun renderCityShadow(cx: Float, cy: Float) {
        if (cityShadow.tex == 0) return
        // a 96 m grid (was 64): a third fewer redraws (each one is the whole square's casters in one frame); the 460 m
        // square centred 120 m ahead still covers 62 m behind the camera and 182 m to either side at worst
        val sx = floor(cx / 96f) * 96f + 48f; val sy = floor(cy / 96f) * 96f + 48f
        val half = 230f
        if (sx == shadowCx && sy == shadowCy) {
            if (streamer.version == shadowVersion) return
            // tiles changed, but did any of them land in (or near) the shadow square?
            // The draw below takes tiles whose centre is within half+200 of the square's
            // centre, so changes beyond that cannot alter a single shadow texel.
            val reach = half + 200f
            if (streamer.dirtyMaxX < sx - reach || streamer.dirtyMinX > sx + reach ||
                streamer.dirtyMaxY < sy - reach || streamer.dirtyMinY > sy + reach) {
                shadowVersion = streamer.version; streamer.clearDirty(); return
            }
        }
        shadowCx = sx; shadowCy = sy; shadowVersion = streamer.version; streamer.clearDirty()
        val dist = 400f
        val view = Mat4.lookAt(sx + sunDir[0] * dist, sy + sunDir[1] * dist, sunDir[2] * dist, sx, sy, 0f, 0f, 0f, 1f)
        lightVP = Mat4.mul(Mat4.ortho(-half, half, -half, half, 1f, dist * 2f), view)
        cityShadow.bind()
        glClear(GL_DEPTH_BUFFER_BIT)
        glEnable(GL_POLYGON_OFFSET_FILL); glPolygonOffset(1.6f, 2.5f)
        depth.use(); depth.mat4("uLightVP", lightVP)
        setPlanes(lightVP) // the shadow camera, never the player camera: off-screen shadow casters still count
        for (t in streamer.tiles.values) {
            if (abs(t.ox + 128 - sx) > half + 200 || abs(t.oy + 128 - sy) > half + 200) continue
            depth.mat4("uModel", t.model)
            t.facade?.let { drawCityCells(it, t.facCells, t) }
            t.generic?.let { drawCityCells(it, t.genCells, t) }
            t.frontage?.draw()
            // the close-up detail (balconies, shutters...) only where it is drawn: it is ~2/3 of the city's vertices, and
            // every one of them in an ~860 m square went through this pass each time it was redrawn (every 64 m)
            val td = hypot(t.cx - camX, t.cy - camY)
            if (td < Settings.detailDistance + 182) t.detail?.let { drawCityCells(it, t.detCells, t, Settings.detailDistance + 100f) }
            if (td < Settings.vegetationDistance + 182) t.vegetation?.let { drawCityCells(it, t.vegCells, t, Settings.vegetationDistance + 100f) }
        }
        for (l in landmarks) if (abs(l.x - sx) < half + 80 && abs(l.y - sy) < half + 80) { val m = l.nearMesh ?: l.farMesh ?: continue; depth.mat4("uModel", l.model); drawSeen(m, l.model) }          // (the planes are the shadow camera's)
        glDisable(GL_POLYGON_OFFSET_FILL)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    /** The boat's own shadow (on its deck and the water around it), every frame into a small map. */
    private var shadowStamp = 0L
    private val lastCaster = FloatArray(16)
    private fun renderBoatShadow(bm: FloatArray) {
        if (boatShadow.tex == 0) return
        val stamp = System.nanoTime()
        if (shadowStamp != 0L && stamp-shadowStamp < 50_000_000L && Bench.on("shadowCache")) {
            var same = true
            for (i in bm.indices) if (abs(lastCaster[i]-bm[i]) > (if (i>=12) 0.012f else 0.001f)) {
                same = false; break
            }
            if (same) return
        }
        shadowStamp = stamp; bm.copyInto(lastCaster)
        val half = 9f; val dist = 40f
        val view = Mat4.lookAt(boat.x + sunDir[0] * dist, boat.y + sunDir[1] * dist, sunDir[2] * dist, boat.x, boat.y, 0f, 0f, 0f, 1f)
        lightVPB = Mat4.mul(Mat4.ortho(-half, half, -half, half, 1f, dist * 2f), view)
        boatShadow.bind()
        glClear(GL_DEPTH_BUFFER_BIT)
        glEnable(GL_POLYGON_OFFSET_FILL); glPolygonOffset(1.2f, 2f)
        depth.use(); depth.mat4("uLightVP", lightVPB); depth.mat4("uModel", bm); if (rowing) ferry.shadow(depth) else if (police.on) policeSafe("shadow") { police.launch(depth, false, true, shadow = true) } else if (ambArt != null) ambSafe("shadow") { moored?.playerModel?.let { pm -> ambArt?.shadow(depth, pm) } } else if (cargoArt != null) cargoSafe("shadow") { moored?.playerModel?.let { pm -> cargoArt?.shadow(depth, pm) } } else if (ownHull?.mesh != null) drawOwn(depth, bm) else drawBoatBody()
        if (fishing.on) fishSafe("shadow") { fishing.shadow(depth) }
        glDisable(GL_POLYGON_OFFSET_FILL)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    private val frustum = CityFrustum()
    private var cullPadding = 1.05f
    private var previousCullYaw = Float.NaN
    private fun tileInRange(t:GpuTile,dist:Float):Boolean =
        t.bounds.distance2(camX-t.ox,camY-t.oy) <= (dist+24f)*(dist+24f)
    /** the 5 frustum planes (left, right, bottom, top, near) of a view-projection, normalised */
    /** nearest first; an insertion sort on precomputed distances (the list is short and already almost in order
     *  from the last frame), with no boxed keys or comparator garbage every pass */
    private var visD = FloatArray(128)
    private fun sortVisible() {
        val n = visible.size
        if (visD.size < n) visD = FloatArray(n * 2)
        for (i in 0 until n) { val t = visible[i]; val dx = t.cx - camX; val dy = t.cy - camY; visD[i] = dx * dx + dy * dy }
        for (i in 1 until n) {
            val d = visD[i]; val t = visible[i]; var j = i - 1
            while (j >= 0 && visD[j] > d) { visD[j + 1] = visD[j]; visible[j + 1] = visible[j]; j-- }
            visD[j + 1] = d; visible[j + 1] = t
        }
    }
    private fun setPlanes(vp: FloatArray, padding:Float = 1f) = frustum.set(vp,padding)
    private fun boxVisible(x0:Float,y0:Float,z0:Float,x1:Float,y1:Float,z1:Float) =
        frustum.box(x0,y0,z0,x1,y1,z1)
    /** a landmark's model, only what of it is in the picture */
    private fun drawSeen(m: Mesh, model: FloatArray) { val q = m.runs; if (q == null || !Bench.on("runs")) m.draw() else q.each(model, { x, y, z, r -> frustum.sphere(x, y, z, r) }) { f, n -> m.drawRange(f, n) } }
    private fun sphereVisible(x:Float,y:Float,z:Float,r:Float) = frustum.sphere(x,y,z,r)

    /** Debug only: minimap shows real bounds for resident tiles and the camera's two horizontal view wedges. */
    private var cullDebugAt=0L
    private fun publishCullDebug() {
        val now=System.nanoTime()
        if(now-cullDebugAt<100_000_000L) return
        cullDebugAt=now
        val tiles=FloatArray(streamer.tiles.size*5)
        var i=0
        for(t in streamer.tiles.values) {
            val b=t.bounds.v
            tiles[i++]=t.ox+b[0]; tiles[i++]=t.oy+b[1]
            tiles[i++]=t.ox+b[3]; tiles[i++]=t.oy+b[4]
            tiles[i++]=if(visible.contains(t)) (if(t.full) 2f else 1f) else 0f
        }
        val yaw=previousCullYaw
        val half=atan(tan(Math.toRadians(camFov.toDouble()/2).toFloat())*width/max(1f,height.toFloat()))
        Bench.cullSnapshot= floatArrayOf(camX,camY,yaw,half,atan(tan(half)*cullPadding))+tiles
    }

    /** the city's own threads stop: a new context or a new page builds the city again, and the old one went on planning boats behind it with all its memory */
    private fun quitCity() { if (::streamer.isInitialized) streamer.shutdown(); if (::live.isInitialized) live.shutdown(); npcBoats?.stop(); npcBoats = null; wakeWorker?.shutdown(); wakeWorker = null; if (latest === this) unhook(); net?.let { n -> Thread { try { n.stop() } catch (_: Throwable) { } }.start() }; net = null; netRoom = "" }
    /** what others keep of this page. Not when a newer page has already put its own there: Android closes the old one after the new one has started */
    private fun unhook() { com.blazebaal.venice.jobs.FishingRun.solid = null; com.blazebaal.venice.jobs.StationRun.variantOf = null; com.blazebaal.venice.jobs.CrewRun.shift = null; LiveBoats.bundled = null; com.blazebaal.venice.jobs.StationVisit.wayFree = { true }; Workshop.wayFree = { true }; Dealer.wayFree = { true }; SelfTest.townSeen = { "" }; SelfTest.boats = null; SelfTest.traffic = null; SelfTest.cargoSeen = { "" } }
    fun shutdown() { quitCity(); town?.forget(); town = null; if (latest === this) latest = null; lmPool.shutdown(); navExec.shutdown(); studio?.shutdown(); studio = null; driver?.shutdown(); driver = null }
}
