// Test harness for scripted performance runs over adb. Completely inert unless the activity is launched with
// bench extras (players never do that), e.g.
//   adb shell am start -S -n com.blazebaal.venice/.MainActivity --es bench_mode simple --ez bench_perf true \
//       --ez bench_start true --ez bench_drive true --es bench_phases 60,600
// It can: force the graphics mode, skip the menu, drive the boat itself along the Grand Canal (Rialto <->
// Accademia, where the vaporetti are), set the hour, and log frame timing once per second with tag VenicePerf
// (average fps, 1% low, GPU time from GL timer queries, CPU time on the GL thread, draw calls, temperature).
package com.blazebaal.venice

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.opengl.GLES30
import android.os.BatteryManager
import android.os.PowerManager
import android.util.Log
import com.blazebaal.venice.core.BenchPlan
import com.blazebaal.venice.core.Places
import com.blazebaal.venice.ui.Controls
import com.blazebaal.venice.ui.GameState
import com.blazebaal.venice.ui.Screen
import com.blazebaal.venice.ui.Settings
import kotlin.math.*

object Bench {
    @Volatile var cullDebug=false
    @Volatile var experimentalOcclusion=false
    private var cameraTurns=false
    fun sweepYaw(now:Long):Float = if(cameraTurns && drive && inGame) kotlin.math.sin((now-runStart)/1e9f*2.2f)*1.5f else Float.NaN
    @Volatile var cullSnapshot:FloatArray?=null
    private val rawFrames=com.blazebaal.venice.core.FrameDistribution()
    private var rawCpu=0.0
    private var rawHitches=0; private var rawUploadHitches=0; private var rawRetargetHitches=0
    private var maxCpu=0.0
    private var minThermal=Int.MAX_VALUE
    private var maxThermal=0
    private var tileSum=0L
    private var tilePeak=0
    private var peakPss=0
    private var peakSampleAt=0L
    private var uiPhaseNs=0L; private var mapPhaseNs=0L; private var uiPhaseN=0L

    @Volatile var active = false
    @Volatile var perf = false
    /** the renderer's pixel-saving programs are in use (GameRenderer.fastPrograms) */
    @Volatile var fastWalls = false
    /** why not, in the driver's own words */
    @Volatile var fastWhy = ""
    @Volatile var autostart = false
    @Volatile var drive = false
    /** "simple" / "real" / "" (keep the saved one) */
    @Volatile var mode = ""
    @Volatile var hour = Float.NaN
    /** the camera to measure from (bench_cam: 0 chase, 1 high, 2 the helm); -1 the player's */
    @Volatile var cam = -1
    /** the character at the helm for the run (bench_char: a preset, e.g. rb_m01) */
    @Volatile var character = ""
    @Volatile var throttle = 0.55f
    @Volatile var gpuQueries = false
    private var phases = intArrayOf(60, 600)
    /** Settings the run changed, put back before they are saved */
    private var savedDamage = true
    private var savedTrim = 30

    /** draw calls / vertices this frame (counted by the Mesh helpers) */
    @JvmField var draws = 0
    @JvmField var verts = 0L
    /** vertices per category this second (cat() sets the current one) */
    val CATS = arrayOf("other", "ground", "facade", "facadeLod", "generic", "detail", "veg", "landmarks", "vaporetti", "moored", "boat", "refl")
    @JvmField var cat = 0
    @JvmField val catVerts = LongArray(12)
    /** corners drawn by model file, while the self-test runs */ @JvmField val byName = HashMap<String, Long>()
    private val phCatVerts = LongArray(12)
    fun cat(c: Int) { cat = c }
    /** chunks uploaded / render targets re-created this frame (hitch attribution) */
    @JvmField var uploads = 0
    @JvmField var retargets = 0
    private var prevUploads = 0; private var prevRetargets = 0; private var prevCpu = 0.0
    private val frameSec = DoubleArray(21); private val prevFrameSec = DoubleArray(21)
    private var hitchUp = 0; private var hitchRt = 0; private var hitchOther = 0; private var hitchLogged = 0L
    /** diagnostics: passes left out (bench_skip=water,sky,ground,facade,generic,detail,veg,landmarks,boats,moored,refl,post,grass,gulls,fx) */
    @JvmField var skip = HashSet<String>()
    fun on(pass: String) = skip.isEmpty() || pass !in skip
    /** no frame cap: swap interval 0 and no limiter sleep (headroom measurement) */
    @Volatile var uncap = false
    /** fixed internal resolution scale (NaN: the dynamic one) */
    @Volatile var scaleLock = Float.NaN
    /** pass-cost cycle: the boat holds still, each listed pass is switched off in turn for 6 s (all on first) */
    private var cycle: List<String> = emptyList()
    private var cycIdx = -1; private var cycT0 = 0L; private var cycN = 0; private var cycInt = 0.0; private var cycCpu = 0.0; private var cycRound = 0
    val holding get() = cycle.isNotEmpty() || abl
    // ---- the player's test, part 2: what each part of the picture costs on THIS phone (no GPU timers on Mali, so it is the
    // only way to know there). The boat lies still on the Grand Canal, vsync and the cap are lifted, the resolution is held.
    // Each part is switched off for a second and a half, beside the whole picture, three times over in changing order
    // (core/BenchPlan.ablation): a phone's clocks wander by more than most parts cost, and the first version of this,
    // which measured each part once, gave negative costs. Then the same at four resolutions: what depends on the pixels
    // and what doesn't.
    private val PARTS = linkedMapOf("facade" to listOf("facade"), "landmarks" to listOf("landmarks"), "city" to listOf("generic", "detail", "veg", "grass"),
        "water" to listOf("water"), "refl" to listOf("refl"), "sky" to listOf("sky"), "ground" to listOf("ground"), "boats" to listOf("boats", "moored"),
        "post" to listOf("post"), "town" to listOf("town"), "fx" to listOf("fx", "gulls"), "dash" to listOf("dash"), "hud" to listOf("hud"), "shadow" to listOf("shadow", "boatshadow"), "bloom" to listOf("bloom"),
        // what the rain adds, measured with the city soaked (rainy)
        "wetstone" to listOf("wetstone"), "rings" to listOf("rings"), "dither" to listOf("dither"), "eye" to listOf("eye"), "canallight" to listOf("canallight"),
        // two of the renderer's own savings, taken away: a negative cost is what they save on this phone
        "x_opaque" to listOf("opaque"), "x_cull" to listOf("cull"), "x_walls" to listOf("fastwall"), "x_pixels" to listOf("fastpix"))
    private val SWEEP = floatArrayOf(1f, 0.75f, 0.67f, 0.5f)
    private const val ROUNDS = 3; private const val STEP_S = 1.5; private const val SETTLE_S = 0.45
    private var abl = false; private var ablSteps: List<String> = emptyList(); private var ablPairs = 0; private var ablIdx = 0
    /** the city as in a downpour, for the pictures these parts are measured on (and for the whole picture beside each) */
    @Volatile var rainy = false; private val WET = setOf("wetstone", "rings")
    private var ablT0 = 0L; private var ablN = 0; private val ablInt = DoubleArray(400); private var ablCpu = 0.0; private var ablHold = 1f
    private val ablMs = ArrayList<Double>(); private val ablCpuMs = ArrayList<Double>()
    @Volatile private var ablSwap = 0              // 1: the GL thread sets swap interval 0, 2: back to 1
    /** for the GL thread: the swap interval to set now (-1 none) */
    fun takeSwap(): Int { val v = ablSwap; ablSwap = 0; return when (v) { 1 -> 0; 2 -> 1; else -> -1 } }
    private fun ablStart(now: Long, scale: Float) {
        val parts = PARTS.keys.filter { !(Settings.simple && it in setOf("shadow", "bloom", "canallight")) }
        val steps = ArrayList(BenchPlan.ablation(parts, ROUNDS)); ablPairs = steps.size
        for (k in 0 until ROUNDS) for (q in (if (k % 2 == 0) SWEEP.indices.toList() else SWEEP.indices.reversed())) steps.add("res$q")
        ablSteps = steps; ablIdx = 0; ablMs.clear(); ablCpuMs.clear(); ablHold = scale
        abl = true; uncap = true; ablSwap = 1; ablSet(now)
        Log.i(TAG, "ablation start: ${steps.size} steps at scale $scale")
    }
    private fun ablSet(now: Long) {
        ablT0 = now; ablN = 0; ablCpu = 0.0; val s = ablSteps[ablIdx]
        rainy = !s.startsWith("res") && ablIdx < ablPairs && (s in WET || ablSteps[ablIdx xor 1] in WET)
        skip = HashSet(PARTS[s] ?: emptyList()); scaleLock = if (s.startsWith("res")) SWEEP[s.substring(3).toInt()] else ablHold
    }
    /** one frame of the ablation; true when it has finished */
    private fun ablStep(now: Long, interval: Double, cpu: Double): Boolean {
        val el = (now - ablT0) / 1e9
        if (el > SETTLE_S && ablN < ablInt.size) { ablInt[ablN++] = interval; ablCpu += cpu }
        if (el < STEP_S) return false
        // the mean of the middle four fifths: a single stutter is not the part's doing
        java.util.Arrays.sort(ablInt, 0, ablN); val cut = ablN / 10; var sum = 0.0; for (i in cut until ablN - cut) sum += ablInt[i]
        val ms = if (ablN - 2 * cut > 0) sum / (ablN - 2 * cut) else Double.NaN
        ablMs.add(ms); ablCpuMs.add(if (ablN > 0) ablCpu / ablN else Double.NaN)
        Log.i(TAG, String.format(java.util.Locale.US, "ABLATION step=%s frame=%.2fms cpu=%.2fms frames=%d", ablSteps[ablIdx], ms, if (ablN > 0) ablCpu / ablN else 0.0, ablN))
        if (++ablIdx >= ablSteps.size) return true
        ablSet(now); return false
    }
    private fun ablEnd() {
        abl = false; rainy = false; uncap = false; ablSwap = 2; scaleLock = Float.NaN; skip = HashSet()
    }
    private fun ablJson(): org.json.JSONObject {
        fun r(v: Double) = if (v.isNaN()) -1.0 else (v * 100).roundToInt() / 100.0
        val j = org.json.JSONObject(); val cost = org.json.JSONObject(); val spread = org.json.JSONObject(); val ranked = ArrayList<Pair<String, Double>>(); val sure = org.json.JSONArray()
        val steps = ablSteps.take(ablPairs)
        for ((name, c) in BenchPlan.costs(steps, ablMs)) { cost.put(name, r(c.ms)); spread.put(name, r(c.spread)); if (!name.startsWith("x_")) ranked.add(name to c.ms); if (c.sure) sure.put(name) }
        val full = steps.indices.filter { steps[it] == "none" && it < ablMs.size }
        j.put("v", 2).put("rounds", ROUNDS).put("fullMs", r(BenchPlan.median(full.map { ablMs[it] }))).put("fullCpuMs", r(BenchPlan.median(full.map { ablCpuMs[it] })))
        j.put("costMs", cost).put("spreadMs", spread).put("sure", sure).put("uncapped", true)
        j.put("ranked", org.json.JSONArray(ranked.sortedByDescending { it.second }.map { "${it.first} ${r(it.second)}" }))
        // the resolutions: frame time against megapixels
        val px = GameState.viewW.toDouble() * GameState.viewH * GameState.surfaceK * GameState.surfaceK / 1e6
        val mp = SWEEP.map { px * it * it }; val ms = SWEEP.indices.map { q -> BenchPlan.median(ablSteps.indices.filter { ablSteps[it] == "res$q" && it < ablMs.size }.map { ablMs[it] }) }
        j.put("resMpix", org.json.JSONArray(mp.map { r(it) })).put("resMs", org.json.JSONArray(ms.map { r(it) }))
        BenchPlan.fill(mp, ms)?.let { j.put("fixedMs", r(it[0])).put("msPerMpix", r(it[1])) }
        return j
    }

    // ---- the player's test, part 1: the scenes (core/BenchPlan), one after the other, the boat on its rails
    /** the test under way: the whole one or the two-minute one */ private var plan = com.blazebaal.venice.core.BenchPlan.SCENES; private var short = false
    private var sceneIdx = -1; private var sceneT = 0f; private var railD = 0f; private var measuring = false; private var allLoaded = 0f
    private val railAt = FloatArray(3); private var results = org.json.JSONArray(); private var mainResult: org.json.JSONObject? = null
    private var hourWas = Float.NaN; private var weatherWas = 0; private var lightsWas = false
    /** where the renderer holds the boat now (x, y, heading), and how fast it moves (m/s); null: it is free */
    fun rail(): FloatArray? = if (phone && sceneIdx >= 0) railAt else SelfTest.rail
    val railSpeed get() = if (SelfTest.rail != null) SelfTest.railSpeed else if (measuring) plan[sceneIdx].kmh / 3.6f else 0f
    private fun toScene(i: Int) {
        val s = plan[i]; sceneIdx = i; sceneT = 0f; railD = if (ablWait) BenchPlan.HOLD_AT else 0f; allLoaded = 0f; measuring = false; inGame = false
        GameState.hourOverride = s.hour; com.blazebaal.venice.live.Weather.override = s.weather
        Controls.lightsOn = s.hour > 20f || s.hour < 6f
        s.rail.pose(railD, railAt); Controls.teleportX = railAt[0]; Controls.teleportY = railAt[1]; teleportHeading = railAt[2]
        Log.i(TAG, "scene ${s.id}")
    }
    /** every frame before the boat is simulated (from autopilot) */
    private var railNs = 0L
    private fun railTick(frameDt: Float) {
        // the clock's own time, not the game's (which never steps by more than 50 ms): every phone sees the same stretch
        val now = System.nanoTime(); val dt = if (railNs == 0L) frameDt else ((now - railNs) / 1e9f).coerceIn(0f, 1f); railNs = now
        if (sceneIdx < 0) { toScene(0); return }
        val s = plan[sceneIdx]; steer = 0f; sceneT += dt
        if (abl) { thr = 0f; s.rail.pose(BenchPlan.HOLD_AT, railAt); return }
        if (measuring) { thr = 0.45f; railD += s.kmh / 3.6f * dt; s.rail.pose(railD, railAt); return }
        thr = 0f; s.rail.pose(railD, railAt)
        // begins when the place is there: all its chunks for a second and a half, or after 14 s whatever happens
        allLoaded = if (GameState.tilesLoaded >= GameState.tilesWanted && !GameState.loading) allLoaded + dt else 0f
        if (sceneT > 3.5f && allLoaded > 1.5f || sceneT > 14f) { measuring = true; startScene = true }
    }
    private var startScene = false
    /** the scene's time is up: its numbers, then the next, then the parts */
    private fun sceneEnd(now: Long, scale: Float) {
        val s = plan[sceneIdx]; commit(Long.MAX_VALUE); last = null; summary(now)
        last?.let { j -> j.put("scene", s.id).put("loadS", ((sceneT - s.seconds) * 10).roundToInt() / 10.0)
            if (mainResult == null) mainResult = j
            else { val c = org.json.JSONObject(); for (k in SCENE_KEYS) if (j.has(k)) c.put(k, j.get(k)); results.put(c) } }
        measuring = false; inGame = false
        if (sceneIdx + 1 < plan.size) { toScene(sceneIdx + 1); return }
        val m = mainResult; if (m != null && !short && Thermal.step == 0) { ablWait = true; toScene(0) } else finish()
    }
    private var ablWait = false
    private val SCENE_KEYS = listOf("scene", "secs", "frames", "fps", "low1", "low01", "p50Ms", "p95Ms", "p99Ms", "maxFrameMs", "over50ms", "cpuMs", "cpuThreadMs", "scaleAvg", "tilesAvg", "gcCount", "gcMs", "allocKbFrame", "loadS",
        "mem", "peakSampledPssMb", "tempTo", "fpsCap", "loadStep", "heatStep", "drawsPerFrame", "trianglesPerFrame", "trianglesByKind", "gpuFrameMs", "gpuPass", "cpuPass", "uploads")
    private fun finish() {
        val r = mainResult; val f = phoneDone
        if (r != null) {
            r.put("schema", 3).put("starts", org.json.JSONArray(GameState.starts())).put("short", short).put("scenes", results).put("spikes", org.json.JSONArray(spikes.sortedByDescending { it.first }.take(14).map { it.second })).put("spikeCauses", org.json.JSONObject(spikeCauses as Map<*, *>))
                .put("textures", try { com.blazebaal.venice.render.TexBook.json() } catch (_: Throwable) { org.json.JSONObject() }).put("vboMb", MemTrack.vbo.get() shr 20).put("vboPeakMb", MemTrack.vboPeak.get() shr 20)
                .put("fastPrograms", fastWalls).put("fastWhy", fastWhy.take(300)).put("resolutionSetting", Settings.resolution).put("viewPx", "${GameState.viewW}x${GameState.viewH}")
        }
        stopPhone(); if (r != null) f?.invoke(r)
    }
    // the late frames, each with what the frame before it was busy with
    private val spikes = ArrayList<Pair<Double, String>>(); private val spikeCauses = LinkedHashMap<String, Int>(); private val usualSec = DoubleArray(21); private var usualMs = 0.0
    private var gc0 = LongArray(3); private var gcSeen = 0L; private var upTotal = 0L; private var scaleSum = 0.0
    private fun stat(k: String) = try { android.os.Debug.getRuntimeStat(k)?.toLongOrNull() ?: 0L } catch (_: Throwable) { 0L }
    private fun gcNow() = longArrayOf(stat("art.gc.gc-count"), stat("art.gc.gc-time"), stat("art.gc.bytes-allocated"))
    private fun late(now: Long, interval: Double) {
        if (usualMs <= 0.0) usualMs = interval
        if (interval > 45.0 && interval > usualMs * 1.6 || interval > usualMs * 2.2 && interval > 20.0) {
            val g = stat("art.gc.gc-count"); val c = BenchPlan.cause(interval, g > gcSeen, prevRetargets > 0, prevUploads, prevFrameSec, usualSec, SEC); gcSeen = g
            spikeCauses[c] = (spikeCauses[c] ?: 0) + 1
            if (spikes.size < 200) spikes.add(interval to String.format(java.util.Locale.US, "%s %.1fs %.0fms %s cpu%.0f up%d", plan[sceneIdx].id, (now - phStart) / 1e9, interval, c, prevCpu, prevUploads))
        } else { usualMs += (interval - usualMs) * 0.05; for (i in 0 until NS) usualSec[i] += (prevFrameSec[i] - usualSec[i]) * 0.05 }
        if (measuredFrames % 30L == 0L) gcSeen = stat("art.gc.gc-count")
    }
    private fun cycleStep(now: Long, interval: Double, cpu: Double) {
        if (cycIdx < 0) { cycIdx = 0; cycT0 = now; skip = HashSet(); return }
        val el = (now - cycT0) / 1e9
        if (el > 2.0) { cycN++; cycInt += interval; cycCpu += cpu }
        if (el >= 6.0) {
            val name = if (cycIdx == 0) "none" else cycle[cycIdx - 1]
            if (cycN > 0) Log.i(TAG, String.format(java.util.Locale.US, "CYCLE round=%d off=%s frame=%.2fms fps=%.1f cpu=%.2fms frames=%d temp=%.1f therm=%d",
                cycRound, name, cycInt / cycN, 1000.0 * cycN / cycInt, cycCpu / cycN, cycN, temp(), thermal()))
            cycIdx++; if (cycIdx > cycle.size) { cycIdx = 0; cycRound++ }
            skip = if (cycIdx == 0) HashSet() else hashSetOf(cycle[cycIdx - 1])
            cycT0 = now; cycN = 0; cycInt = 0.0; cycCpu = 0.0
        }
    }

    fun init(ctx: Context, i: Intent?) {
        cullDebug=i?.getBooleanExtra("bench_cull_debug",false) ?: false
        experimentalOcclusion=i?.getBooleanExtra("bench_occlusion",false) ?: false
        cameraTurns=i?.getBooleanExtra("bench_turns",false) ?: false
        SelfTest.on = i?.getBooleanExtra("bench_selftest", false) ?: false
        SelfTest.background = i?.getBooleanExtra("bench_background", false) ?: false
        SelfTest.shots = i?.getStringExtra("bench_shots") ?: ""
        SelfTest.refuseFast = i?.getBooleanExtra("bench_no_fast", false) ?: false
        if (i == null || !SelfTest.on && !i.hasExtra("bench_perf") && !i.hasExtra("bench_mode") && !i.hasExtra("bench_start")) return
        active = true
        savedDamage = Settings.damage
        perf = i.getBooleanExtra("bench_perf", false)
        autostart = i.getBooleanExtra("bench_start", false)
        drive = i.getBooleanExtra("bench_drive", false)
        mode = i.getStringExtra("bench_mode") ?: ""
        hour = i.getStringExtra("bench_hour")?.toFloatOrNull() ?: Float.NaN
        cam = i.getStringExtra("bench_cam")?.toIntOrNull() ?: -1
        character = i.getStringExtra("bench_char") ?: ""
        gpuQueries = i.getBooleanExtra("bench_gpuq", false)
        i.getStringExtra("bench_throttle")?.toFloatOrNull()?.let { throttle = it }
        i.getStringExtra("bench_skip")?.let { s -> skip = s.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toHashSet() }
        if ("weld" in skip) com.blazebaal.venice.core.MeshIndex.enabled = false
        uncap = i.getBooleanExtra("bench_uncap", false)
        i.getStringExtra("bench_scale")?.toFloatOrNull()?.let { scaleLock = it }
        i.getStringExtra("bench_cycle")?.let { s -> cycle = s.split(",").map { it.trim() }.filter { it.isNotEmpty() } }
        i.getStringExtra("bench_phases")?.let { s -> phases = s.split(",").mapNotNull { it.trim().toIntOrNull() }.toIntArray() }
        appCtx = ctx.applicationContext
        // the mode before the GL surface exists (its size depends on it)
        if (mode == "simple" || mode == "real") Settings.applyMode(mode == "simple")
        Log.i(TAG, "bench on: mode=$mode perf=$perf start=$autostart drive=$drive hour=$hour phases=${phases.joinToString(",")} skip=$skip")
    }

    /** called once the game has booted: force the mode (the auto-tune on a first start runs before this) */
    fun applyMode() {
        if (!active) return
        savedDamage = Settings.damage
        // a crash sequence (WASTED, respawn) would spoil the timing: no damage while the bench drives
        if (drive) Settings.damage = false          // (SelfTest switches it on for its crashes)
        if ((mode == "simple" || mode == "real") && Settings.simple != (mode == "simple")) Settings.applyMode(mode == "simple")
        if (!hour.isNaN()) GameState.hourOverride = hour
        if (cam >= 0) Controls.cameraMode = cam
        if (character.isNotEmpty()) Settings.character = com.blazebaal.venice.core.Look(character).encode()
    }
    /** Settings.save calls this first: the player's own damage setting is what gets saved */
    fun beforeSave() { if (drive && !SelfTest.on) { driveDamage = Settings.damage; Settings.damage = savedDamage } }
    fun afterSave() { if (drive && !SelfTest.on) Settings.damage = driveDamage }
    private var driveDamage = false

    // ------------------------------------------------------------------ the player's own test ("Prova prestazioni")
    /** a run started from the settings: 10 s to settle, 60 s measured, then the result goes to `phoneDone` (GL thread) */
    @Volatile var phone = false; private set
    @Volatile var testTarget = 0; private set
    private var phoneDone: ((org.json.JSONObject) -> Unit)? = null
    private var last: org.json.JSONObject? = null

    /** on the GL thread */
    fun startPhone(ctx: Context, target: Int = 0, brief: Boolean = false, done: (org.json.JSONObject) -> Unit) {
        if (active || phone) return
        appCtx = ctx.applicationContext; phoneDone = done; last = null; short = brief; plan = if (brief) BenchPlan.SHORT else BenchPlan.SCENES
        savedDamage = Settings.damage; Settings.damage = false
        // the same trim for every phone's run (and it can't be touched while the test drives)
        savedTrim = Controls.trimPct; Controls.trimPct = 30
        sceneIdx = -1; railNs = 0L; measuring = false; ablWait = false; startScene = false; results = org.json.JSONArray(); mainResult = null; spikes.clear(); spikeCauses.clear(); usualMs = 0.0; usualSec.fill(0.0)
        hourWas = GameState.hourOverride; weatherWas = com.blazebaal.venice.live.Weather.override; lightsWas = Controls.lightsOn
        phases = intArrayOf(); phIdx = 0; inGame = false; dlHead = 0; dlCount = 0; dropUntil = 0L
        lastFrameEnd = 0L; secStart = 0L; secN = 0; secInt = 0.0; secWorst = 0.0; secCpu = 0.0; secDraws = 0; secVerts = 0
        tpDone = false; tries = 0; stillT = 0f; reverseT = 0f; steer = 0f; thr = 0f
        legToAccademia=true; lastRoute=null; anchorX=GameState.x; anchorY=GameState.y; recoveries=0
        GameState.clearWaypoint()
        testTarget = target
        phone = true; drive = true; perf = true
    }
    /** finished, or the player opened a page: everything back as it was */
    fun stopPhone() {
        if (!phone) return
        if (abl) ablEnd()
        testTarget = 0
        phone = false; perf = false; drive = false; phoneDone = null; sceneIdx = -1; measuring = false; ablWait = false
        GameState.hourOverride = hourWas; com.blazebaal.venice.live.Weather.override = weatherWas; Controls.lightsOn = lightsWas
        Settings.damage = savedDamage; GameState.clearWaypoint(); Controls.lever = 0f; Controls.trimPct = savedTrim
    }

    // ------------------------------------------------------------------ autopilot (GL thread)
    private var legToAccademia = true
    private var stuckT = 0f; private var reverseT = 0f; private var started = false
    @Volatile var steer = 0f
    @Volatile var thr = 0f
    private var tpDone = false

    private fun place(lat: Double, lon: Double) = Places.project(lat, lon, GameState.lat0, GameState.lon0)

    /** once per game frame, before the boat is simulated */
    fun autopilot(dt: Float, x: Float, y: Float, heading: Float, kmh: Float) {
        if (!drive || Controls.screen != Screen.NONE) return
        if (phone) { railTick(dt); return }
        if (!tpDone) {
            tpDone = true
            val r = place(45.43800, 12.33590)        // Ponte di Rialto
            // start a little south-west of the bridge, on the canal
            Controls.teleportX = r[0] - 60f; Controls.teleportY = r[1] - 80f
            teleportHeading = atan2(80f, 60f)          // facing the bridge: the same view every run
            setLeg(true)
            return
        }
        if (!GameState.hasWaypoint()) setLeg(legToAccademia)
        // turn round 80 m before the end of a leg: the stops' pontoons are in the last metres
        if (GameState.route != null && GameState.routeLeft < 80f) setLeg(!legToAccademia)
        GameState.route?.let { lastRoute = it }
        val ax = GameState.aimX; val ay = GameState.aimY
        var want = 0f
        if (!ax.isNaN()) {
            var d = atan2(ay - y, ax - x) - heading
            while (d > PI) d -= (2 * PI).toFloat(); while (d < -PI) d += (2 * PI).toFloat()
            want = (d * 2.2f).coerceIn(-1f, 1f)
        }
        if (holding) { thr = 0f; steer = 0f; return }
        if (reverseT > 0f) {
            // backing off, steering away from where the route wants to go (the other way on the second try)
            reverseT -= dt; thr = -0.6f; steer = (if (tries % 2 == 1) -want else want).let { if (abs(it) < 0.5f) 0.8f * (if (tries % 2 == 1) 1f else -1f) else it }
            if (reverseT <= 0f) { anchorX = x; anchorY = y; stillT = 0f }
            return
        }
        // slow down in the turns
        thr = throttle * (1f - 0.5f * min(1f, abs(want)))
        steer = want
        // stuck: less than 1 m of movement in 3 s with the throttle on
        if (hypot(x - anchorX, y - anchorY) > 1f) { anchorX = x; anchorY = y; stillT = 0f } else stillT += dt
        // real progress since the last recovery clears the tries
        if (tries > 0 && hypot(x - triesX, y - triesY) > 30f) tries = 0
        if (stillT >= 3f) {
            stillT = 0f
            if (tries == 0) { triesX = x; triesY = y }
            recoveries++
            markRecovery()
            if (tries < 2) {
                tries++
                reverseT = 2f
                Log.i(TAG, "stuck at %.0f,%.0f: try %d, reverse 2 s steering away".format(x, y, tries))
            } else {
                tries = 0
                val p = nextRoutePoint(x, y)
                if (hypot(GameState.wpX - x, GameState.wpY - y) < 120f) {
                    // stuck at the end of the leg: on to the other end
                    setLeg(!legToAccademia)
                    Log.i(TAG, "stuck at %.0f,%.0f: still stuck after 2 tries, at the end of the leg: next leg".format(x, y))
                } else if (p != null) {
                    Controls.teleportX = p[0]; Controls.teleportY = p[1]; teleportHeading = p[2]
                    Log.i(TAG, "stuck at %.0f,%.0f: still stuck after 2 tries, teleport to the next route waypoint %.0f,%.0f".format(x, y, p[0], p[1]))
                } else {
                    // no route (yet): the other end of the canal leg
                    setLeg(!legToAccademia)
                    Log.i(TAG, "stuck at %.0f,%.0f: still stuck after 2 tries, no route: next leg".format(x, y))
                }
            }
        }
    }
    /** bench only: a heading for the boat to take with the next teleport (NaN: keep it) */
    @Volatile var teleportHeading = Float.NaN
    private var anchorX = 0f; private var anchorY = 0f; private var stillT = 0f
    private var tries = 0; private var triesX = 0f; private var triesY = 0f
    private var recoveries = 0
    private var lastRoute: FloatArray? = null

    /** the first point of the planned route at least 40 m on from the route point nearest the boat, and the
     *  route's direction there: open water by construction (the planner routes over water) */
    private fun nextRoutePoint(x: Float, y: Float): FloatArray? {
        val r = GameState.route ?: lastRoute ?: return null
        val n = r.size / 2
        if (n < 2) return null
        var best = 0; var bd = Float.MAX_VALUE
        for (i in 0 until n) { val d = hypot(r[i * 2] - x, r[i * 2 + 1] - y); if (d < bd) { bd = d; best = i } }
        var i = best; var acc = 0f
        while (i < n - 1 && acc < 40f) { acc += hypot(r[i * 2 + 2] - r[i * 2], r[i * 2 + 3] - r[i * 2 + 1]); i++ }
        val j = min(i + 1, n - 1); val k = if (j == i) i - 1 else i
        val h = atan2(r[j * 2 + 1] - r[k * 2 + 1], r[j * 2] - r[k * 2])
        return floatArrayOf(r[i * 2], r[i * 2 + 1], h)
    }
    private fun setLeg(toAccademia: Boolean) {
        legToAccademia = toAccademia; lastRoute = null
        val p = if (toAccademia) place(45.43195, 12.32893) else place(45.43800, 12.33590)
        GameState.wpX = p[0]; GameState.wpY = p[1]; GameState.wpName = if (toAccademia) "Accademia" else "Rialto"
    }

    // ------------------------------------------------------------------ frame timing (GL thread)
    private const val TAG = "VenicePerf"
    private const val GL_TIME_ELAPSED = 0x88BF
    private const val GL_GPU_DISJOINT = 0x8FBB
    private var appCtx: Context? = null
    private var timerOk = -1
    private var frameT0 = 0L
    private var lastFrameEnd = 0L
    // this second
    private var secN = 0; private var secInt = 0.0; private var secWorst = 0.0; private var secCpu = 0.0
    private var secGpu = 0.0; private var secGpuN = 0; private var secDraws = 0L; private var secVerts = 0L; private var secStart = 0L
    // the current phase: histogram of frame intervals in 0.25 ms bins up to 100 ms
    private var over20ms = 0
    private val hist = IntArray(401); private var phN = 0L; private var phInt = 0.0; private var phCpu = 0.0
    private var phGpu = 0.0; private var phGpuN = 0L; private var phStart = 0L; private var phIdx = 0
    private var phT0Temp = 0f
    private var runStart = 0L
    private var inGame = false

    /** pass names for the per-section split (index = the number given to sec()) */
    val SEC = arrayOf("sim", "shadows", "city", "grass", "waterReal", "fx", "post", "composite",
        "reflection", "ground", "facadeNear", "facadeFar", "boats", "characters", "sky", "waterSimple",
        "streaming", "physics", "networkSync", "wake", "pose")
    private val NS = SEC.size
    @Volatile var localCosts = emptyList<String>()
        private set
    private val phaseDraws = LongArray(NS)
    private val phaseVertices = LongArray(NS)
    private val phaseTime = DoubleArray(NS)
    private var measuredFrames = 0L
    private var maxInterval = 0.0
    private var maxStreaming = 0.0
    private var over33 = 0L
    fun contextCreated() {
        // Query names and pending results belong to the old EGL context.
        timerOk = -1; curQ = -1; qHead = 0; qCount = 0; curSec = -1
    }
    private val byDraw = LongArray(NS)
    private val byVertex = LongArray(NS)
    private val samples = IntArray(NS)
    private val peak = DoubleArray(NS)
    private val av = IntArray(1)
    private val res = IntArray(1)
    private val dis = IntArray(1)
    private var startDraw = 0
    private var startVertex = 0L
    private var splitQueries = false
    private val uiTime = java.util.concurrent.atomic.AtomicLong()
    private val mapTime = java.util.concurrent.atomic.AtomicLong()
    private val uiFrames = java.util.concurrent.atomic.AtomicLong()
    fun hud(total:Long,map:Long) {
        uiTime.addAndGet(total-map)
        mapTime.addAndGet(map)
        uiFrames.incrementAndGet()
    }
    private val qIds = IntArray(64); private val qSec = IntArray(64); private var qHead = 0; private var qCount = 0
    private var curSec = -1; private var curQ = -1; private var secT0 = 0L
    private val cpuSecAcc = DoubleArray(21); private val gpuSecAcc = DoubleArray(21); private var gpuFrames = 0
    /** this phase: GPU ms per pass (sum and samples), for the player's test report */
    private val phGpuSec = DoubleArray(21); private val phGpuSecN = IntArray(21)
    private var frameGpu = 0.0; private var frameGpuParts = 0

    fun frameBegin() {
        if (!perf) return
        val now = System.nanoTime()
        if (timerOk < 0) {
            val ext = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
            // opt-in only: reading the results crashes the Mali-G78 r38 driver now and then (null deref in
            // gles_fb_flush_compute_nx); the GPU load comes from /sys/kernel/gpu/gpu_busy instead (run.sh)
            // the player's own test ("Prova prestazioni") measures the GPU per pass too, on every GPU but Mali's (whose
            // drivers are the ones that crashed reading the results)
            val rend = GLES30.glGetString(GLES30.GL_RENDERER) ?: ""
            timerOk = if ((gpuQueries && !rend.contains("Mali-G78", true) || phone && !rend.contains("Mali", true)) && "GL_EXT_disjoint_timer_query" in ext) 1 else 0
            if (timerOk == 1) GLES30.glGenQueries(64, qIds, 0)
            Log.i(TAG, "renderer=${GLES30.glGetString(GLES30.GL_RENDERER)} version=${GLES30.glGetString(GLES30.GL_VERSION)} timerQuery=${timerOk == 1}")
        }
        frameT0 = now; tcpu0 = android.os.Debug.threadCpuTimeNanos()
        draws = 0; verts = 0; presentMs = 0.0
        if (timerOk == 1) {
            // collect finished queries (oldest first) without stalling
            splitQueries = !splitQueries
            GLES30.glGetIntegerv(GL_GPU_DISJOINT, dis, 0)
            if (dis[0]!=0) qCount=0
            while (qCount > 0) {
                val idx = (qHead - qCount + 64) % 64
                GLES30.glGetQueryObjectuiv(qIds[idx], GLES30.GL_QUERY_RESULT_AVAILABLE, av, 0)
                if (av[0] == 0) break
                GLES30.glGetQueryObjectuiv(qIds[idx], GLES30.GL_QUERY_RESULT, res, 0)

                val ms = (res[0].toLong() and 0xffffffffL) / 1e6
                if (qSec[idx]>=0) { gpuSecAcc[qSec[idx]]+=ms; samples[qSec[idx]]++; if (inGame) { phGpuSec[qSec[idx]] += ms; phGpuSecN[qSec[idx]]++ } }
                else { secGpu += ms; secGpuN++; if (inGame) { phGpu += ms; phGpuN++ } }
                qCount--
            }
        }
        curSec = -1
        sec(0)
    }
    /** a new pass starts: closes the previous one's CPU time and GPU query */
    private var presentMs = 0.0
    private var tcpu0 = 0L; private var secTcpu = 0.0; private var phTcpu = 0.0
    fun sec(i: Int) {
        if (!perf) return
        val now = System.nanoTime()
        if (curSec >= 0) { val d = (now - secT0) / 1e6; cpuSecAcc[curSec] += d; frameSec[curSec] += d; if (curSec == 7) presentMs += d
            byDraw[curSec]+=(draws-startDraw).toLong(); byVertex[curSec]+=(verts-startVertex).toLong()
            if (inGame) {
                phaseDraws[curSec] += (draws-startDraw).toLong()
                phaseVertices[curSec] += (verts-startVertex).toLong()
            }
            peak[curSec]=max(peak[curSec],d) }
        // the query covers the offscreen passes only: one still pending on the window surface crashes the Mali driver
        // when that surface is resized (a mode switch) before the result is read
        if (timerOk == 1 && curQ >= 0 && (splitQueries || i < 0 || i == 7)) { GLES30.glEndQuery(GL_TIME_ELAPSED); curQ = -1 }
        val firstSection = curSec < 0
        curSec = i; secT0 = now; startDraw=draws; startVertex=verts
        // Alternate whole offscreen frames with per-pass samples. Never nest queries.
        val sample = if (splitQueries) i in 1..15 && i!=7 else i==0 && curQ<0 && firstSection
        if (sample && timerOk == 1 && qCount < 64) {
            curQ = qHead; qSec[qHead] = if (splitQueries) i else -1
            GLES30.glBeginQuery(GL_TIME_ELAPSED, qIds[qHead]); qHead = (qHead + 1) % 64; qCount++
        }
    }
    /** render targets are about to be deleted: the Mali driver crashes (null deref in gles_fb_flush) when a timer
     *  query still pending on a deleted framebuffer is read later, so finish everything and drop what is pending */
    fun drain() {
        if (!perf || timerOk != 1) return
        val s = curSec
        if (curQ >= 0) { GLES30.glEndQuery(GL_TIME_ELAPSED); curQ = -1 }
        GLES30.glFinish()
        qCount = 0; frameGpu = 0.0
        curSec = -1
        if (s >= 0) { secT0 = System.nanoTime(); curSec = s }
    }
    /** a new window surface: never read what was pending on the old one */
    fun surfaceChanged() { if (curQ < 0) qCount = 0 }
    /** the menu draws only some passes: the skipped ones still get an (empty) query so the frame total closes */
    private fun closeFrame() {
        sec(-1)
    }

    /** inGame: the player is on the water (not the menu): only those frames count for the phases */
    fun frameEnd(playing: Boolean, scale: Float, tiles: Int) {
        if (!perf) return
        val end = System.nanoTime()
        val inGameNow = playing && (!phone || measuring || abl)
        if (startScene) { startScene = false; lastFrameEnd = 0L }
        if (phone && ablWait && measuring && !abl) { ablWait = false; measuring = false; ablStart(end, scale) }
        closeFrame()
        val cpu = (end - frameT0) / 1e6 - presentMs
        // the CPU time this thread really used (the wall time above also counts waiting for the driver)
        val tc = (android.os.Debug.threadCpuTimeNanos() - tcpu0) / 1e6
        secTcpu += tc; if (inGameNow) phTcpu += tc
        // frame interval: start of this frame to the start of the previous one (includes the limiter's sleep and the swap)
        val interval = if (lastFrameEnd == 0L) 16.7 else (frameT0 - lastFrameEnd) / 1e6
        lastFrameEnd = frameT0
        if (secStart == 0L) secStart = end
        secN++; secInt += interval; secWorst = max(secWorst, interval); secCpu += cpu; secDraws += draws; secVerts += verts
        if (inGameNow && !inGame) { inGame = true; runStart = end; startPhase(end) }
        if (inGameNow) {
            rawFrames.add(interval); rawCpu+=cpu; maxCpu=max(maxCpu,cpu)
            if(interval>22.0) {
                rawHitches++
                if(prevRetargets>0) rawRetargetHitches++ else if(prevUploads>0) rawUploadHitches++
            }
            if (phone && !abl) late(end, interval)
            upTotal += prevUploads; scaleSum += scale * GameState.surfaceK
            tileSum+=tiles; tilePeak=max(tilePeak,tiles)
            minThermal=min(minThermal,Thermal.status); maxThermal=max(maxThermal,Thermal.status)
            // Use the already off-thread memory sampler, no Debug.getMemoryInfo on the rendering thread.
            if(end-peakSampleAt>1_000_000_000L) { peakSampleAt=end; peakPss=max(peakPss,MemTrack.lastPssMb) }
            measuredFrames++
            maxInterval=max(maxInterval,interval)
            maxStreaming=max(maxStreaming,frameSec[16])
            if (interval > 33.0) over33++
            for (i in SEC.indices) phaseTime[i]+=frameSec[i]
        }
        if (inGame && cycle.isNotEmpty()) cycleStep(end, interval, cpu)
        if (abl) {
            if (ablStep(end, interval, cpu)) {
                ablEnd()
                mainResult?.let { r ->
                    val a = ablJson(); r.put("ablation", a)
                    val top = (0 until min(5, a.getJSONArray("ranked").length())).map { a.getJSONArray("ranked").getString(it) }
                    if (top.isNotEmpty()) localCosts = localCosts + ("Costo per parte (ms): " + top.joinToString(" · "))
                }
                finish()
            }
            return
        }
        if (inGame) {
            // into the delay line; committed to the phase statistics 3 s later unless a recovery drops it
            val cls = if (interval <= 22.0) 0 else if (prevRetargets > 0) 2 else if (prevUploads > 0) 1 else 3
            pending(end, interval, cpu, cls)
            commit(end - 3_000_000_000L)
            // a long interval belongs to the frame before this one: what did that frame do?
            if (interval > 22.0) {
                if (end - hitchLogged > 250_000_000L) {
                    hitchLogged = end
                    Log.i(TAG, String.format(java.util.Locale.US, "hitch %.1fms: prev frame cpu=%.1fms uploads=%d retargets=%d ", interval, prevCpu, prevUploads, prevRetargets) +
                        SEC.indices.joinToString(" ") { String.format(java.util.Locale.US, "%s=%.1f", SEC[it], prevFrameSec[it]) })
                }
            }
        }
        if (phone && measuring && !ablWait && inGame && (end - phStart) / 1e9 >= plan[sceneIdx].seconds) sceneEnd(end, scale)
        prevUploads = uploads; prevRetargets = retargets; prevCpu = cpu; uploads = 0; retargets = 0
        System.arraycopy(frameSec, 0, prevFrameSec, 0, NS); frameSec.fill(0.0)
        if (end - secStart >= 1_000_000_000L) {
            val t = if (inGame) (end - runStart) / 1e9 else -1.0
            val fps = secN * 1000.0 / max(0.001, secInt)
            Log.i(TAG, String.format(java.util.Locale.US,
                "t=%.0f fps=%.1f worst=%.1fms cpu=%.2fms tcpu=%.2fms gpu=%s draws=%d kverts=%d scale=%.2f tiles=%d simple=%b temp=%.1f therm=%d x=%.0f y=%.0f kmh=%.0f made=%d",
                t, fps, secWorst, secCpu / secN, secTcpu / secN, if (secGpuN > 0) String.format(java.util.Locale.US, "%.2fms", secGpu / secGpuN) else "n/a",
                secDraws / secN, secVerts / secN / 1000, scale, tiles, Settings.simple, temp(), thermal(), GameState.x, GameState.y, GameState.speedKmh, com.blazebaal.venice.render.Mesh.made))
            val ff = max(1, secN)
            Log.i(TAG, "  cpu/pass " + SEC.indices.joinToString(" ") { String.format(java.util.Locale.US, "%s=%.2f", SEC[it], cpuSecAcc[it] / ff) })
            // GPU samples arrive asynchronously. Report sample counts, never divide by CPU frames.
            Log.i(TAG, "pass cpuMs/maxMs/gpuMs/samples/draws/tris " + SEC.indices.joinToString(" ") { i ->
                val gpu = if (samples[i]==0) "-" else String.format(java.util.Locale.US,"%.3f",gpuSecAcc[i]/samples[i])
                String.format(java.util.Locale.US,"%s=%.3f/%.3f/%s/%d/%.1f/%.1f", SEC[i],
                    cpuSecAcc[i]/ff,peak[i],gpu,samples[i],byDraw[i].toDouble()/ff,byVertex[i]/(3.0*ff))
            })
            val ui=uiFrames.getAndSet(0)
            if (ui>0) {
                val u=uiTime.getAndSet(0); val m=mapTime.getAndSet(0)
                if(inGame) { uiPhaseNs+=u; mapPhaseNs+=m; uiPhaseN+=ui }
                Log.i(TAG,"UI ms/draw HUD=${u/(ui*1e6)} minimap=${m/(ui*1e6)}")
            }
            byDraw.fill(0); byVertex.fill(0); samples.fill(0); peak.fill(0.0); gpuSecAcc.fill(0.0)
            cpuSecAcc.fill(0.0)
            Log.i(TAG, "  kverts/cat " + CATS.indices.joinToString(" ") { "${CATS[it]}=${catVerts[it] / ff / 1000}" })
            if (inGame) for (i in CATS.indices) phCatVerts[i] += catVerts[i]
            catVerts.fill(0)
            secN = 0; secInt = 0.0; secWorst = 0.0; secCpu = 0.0; secTcpu = 0.0; secGpu = 0.0; secGpuN = 0; secDraws = 0; secVerts = 0; secStart = end
            if (inGame && phIdx < phases.size && (end - phStart) / 1e9 >= phases[phIdx]) {
                commit(Long.MAX_VALUE); summary(end); phIdx++; startPhase(end)
            }
        }
    }
    // ---- delay line (frames of the last 3 s, not yet in the phase statistics)
    private const val DL = 1024
    private val dlT = LongArray(DL); private val dlInt = DoubleArray(DL); private val dlCpu = DoubleArray(DL)
    private val dlCls = IntArray(DL); private val dlDrop = BooleanArray(DL)
    private var dlHead = 0; private var dlCount = 0
    private var dropUntil = 0L; private var droppedFrames = 0L; private var phRecoveries = 0
    private fun pending(t: Long, interval: Double, cpu: Double, cls: Int) {
        if (dlCount == DL) commit(Long.MAX_VALUE, 1)
        val i = (dlHead + dlCount) % DL
        dlT[i] = t; dlInt[i] = interval; dlCpu[i] = cpu; dlCls[i] = cls; dlDrop[i] = t < dropUntil
        dlCount++
    }
    /** frames up to time `upTo` (at most `max` of them) into the phase statistics */
    private fun commit(upTo: Long, max: Int = Int.MAX_VALUE) {
        var n = 0
        while (dlCount > 0 && n < max && dlT[dlHead] <= upTo) {
            if (dlDrop[dlHead]) droppedFrames++
            else {
                val interval = dlInt[dlHead]
                if (interval > 20.0) over20ms++
                phN++; phInt += interval; phCpu += dlCpu[dlHead]
                hist[min(400, (interval * 4).toInt())]++
                when (dlCls[dlHead]) { 1 -> hitchUp++; 2 -> hitchRt++; 3 -> hitchOther++ }
            }
            dlHead = (dlHead + 1) % DL; dlCount--; n++
        }
    }
    /** a stuck recovery now: the 2.5 s before it and the 2.5 s after it don't count */
    private fun markRecovery() {
        val now = System.nanoTime()
        for (k in 0 until dlCount) { val i = (dlHead + k) % DL; if (dlT[i] >= now - 2_500_000_000L) dlDrop[i] = true }
        dropUntil = now + 2_500_000_000L
        phRecoveries++
    }

    private fun startPhase(now: Long) {
        hitchUp = 0; hitchRt = 0; hitchOther = 0; droppedFrames = 0; phRecoveries = 0
        gc0 = gcNow(); gcSeen = gc0[0]; upTotal = 0L; scaleSum = 0.0; frameSec.fill(0.0)
        rawFrames.reset(); rawHitches=0; rawUploadHitches=0; rawRetargetHitches=0; rawCpu=0.0; maxCpu=0.0; minThermal=Int.MAX_VALUE; maxThermal=0
        tileSum=0L; tilePeak=0; peakPss=MemTrack.lastPssMb; peakSampleAt=0L
        uiPhaseNs=0L; mapPhaseNs=0L; uiPhaseN=0L
        phCatVerts.fill(0L); catVerts.fill(0L); phaseDraws.fill(0L); phaseVertices.fill(0L)
        phaseTime.fill(0.0); measuredFrames=0L; maxInterval=0.0; maxStreaming=0.0; over33=0L
        phGpuSec.fill(0.0); phGpuSecN.fill(0); phTcpu = 0.0
        over20ms = 0
        hist.fill(0); phN = 0; phInt = 0.0; phCpu = 0.0; phGpu = 0.0; phGpuN = 0; phStart = now; phT0Temp = temp()
    }
    private fun summary(now: Long) {
        if (rawFrames.count == 0L) return
        // 1% low: the fps of the slowest 1% of frames (99th percentile interval)
        var acc = 0L; var p99 = 100.0; val lim = (phN * 99 + 99) / 100
        for (b in hist.indices) { acc += hist[b]; if (acc >= lim) { p99 = (b + 1) / 4.0; break } }
        val secs = (now - phStart) / 1e9
        // Raw render-thread sections include recovery frames, unlike the filtered FPS series.
        val top = SEC.indices.sortedByDescending { phaseTime[it] }.take(5).map {
            SEC[it]+"   "+String.format(java.util.Locale.US,"%.3f ms",phaseTime[it]/maxOf(1L,measuredFrames))
        }
        val gpuTop = SEC.indices.filter { phGpuSecN[it] >= 10 }.sortedByDescending { phGpuSec[it] / phGpuSecN[it] }.take(5)
            .joinToString(" · ") { String.format(java.util.Locale.US, "%s %.2f", SEC[it], phGpuSec[it] / phGpuSecN[it]) }
        localCosts = top + String.format(java.util.Locale.US,"Picco %.1f ms · Chunk %.2f ms · Oltre 33 ms %d",maxInterval,maxStreaming,over33) +
            (if (gpuTop.isNotEmpty()) listOf("GPU (ms): $gpuTop") else emptyList())
        val rawN=maxOf(1L,rawFrames.count)
        val rawP99=rawFrames.percentile(0.99)
        val rawP999=rawFrames.percentile(0.999)
        fun round(v:Double)=(v*100).roundToInt()/100.0
        last = org.json.JSONObject().put("schema",2).put("scene",if(cameraTurns) "grand_canal_camera_sweep" else "grand_canal_rialto_accademia")
            .put("secs", secs.roundToInt()).put("frames",rawFrames.count)
            .put("fps",round(rawFrames.fps())).put("low1",round(1000.0/max(0.25,rawP99)))
            .put("low01",round(1000.0/max(0.25,rawP999)))
            .put("p50Ms",rawFrames.percentile(0.5)).put("p95Ms",rawFrames.percentile(0.95))
            .put("p99Ms",rawP99).put("p999Ms",rawP999)
            .put("over50ms",rawFrames.over50).put("over2xMedian",rawFrames.aboveTwiceMedian())
            .put("below60Ms",round(rawFrames.below60Ms)).put("below90Ms",round(rawFrames.below90Ms))
            .put("below60Count",rawFrames.below60Count).put("below90Count",rawFrames.below90Count)
            .put("filteredFps",round(phN*1000.0/max(1.0,phInt))).put("filteredLow1",if(phN>0) round(1000.0/p99) else -1.0)
            .put("recoveryExcludedFrames",droppedFrames)
            .put("scaleAvg", round(scaleSum / rawN * 100)).put("uploads", upTotal).also { val g = gcNow(); it.put("gcCount", g[0] - gc0[0]).put("gcMs", g[1] - gc0[1]).put("allocKbFrame", round((g[2] - gc0[2]) / 1024.0 / rawN)) }
            .put("batteryEndPct",batteryPct).put("charging",charging)
            .put("thermalMin",if(minThermal==Int.MAX_VALUE) -1 else minThermal).put("thermalMax",maxThermal)
            .put("tilesAvg",round(tileSum.toDouble()/rawN)).put("tilesPeak",tilePeak)
            .put("peakSampledPssMb",peakPss).put("maxCpuMs",round(maxCpu))
            .put("hudMs",if(uiPhaseN>0) round(uiPhaseNs/(uiPhaseN*1e6)) else -1.0)
            .put("minimapMs",if(uiPhaseN>0) round(mapPhaseNs/(uiPhaseN*1e6)) else -1.0)
            .put("over20ms",rawFrames.over20).put("cpuMs",round(rawCpu/rawN)).put("cpuThreadMs",round(phTcpu/rawN)).put("hitches",rawHitches).put("hitchUpload",rawUploadHitches).put("hitchRetarget",rawRetargetHitches)
            .put("tempFrom", phT0Temp.toDouble()).put("tempTo", temp().toDouble()).put("thermal", thermal()).put("fpsTarget", if (testTarget > 0) testTarget else Settings.fpsTarget).put("testTarget",testTarget).put("recoveries", phRecoveries)
            .put("mem", MemTrack.last).put("fpsCap", Thermal.fps()).put("loadStep", Thermal.loadStep).put("heatStep", Thermal.step)
            .put("scale", (com.blazebaal.venice.ui.GameState.renderScale * 100).roundToInt()).put("quality", Settings.quality)
            .put("drawsPerFrame", org.json.JSONObject().also { j ->
                for (i in SEC.indices) if (phaseDraws[i]>0) j.put(SEC[i],phaseDraws[i].toDouble()/maxOf(1L,measuredFrames))
            })
            .put("trianglesByKind", org.json.JSONObject().also { j -> for (i in CATS.indices) if (phCatVerts[i] > 0) j.put(CATS[i], (phCatVerts[i] / (3.0 * maxOf(1L, measuredFrames))).roundToInt()) })
            .put("trianglesPerFrame", org.json.JSONObject().also { j ->
                for (i in SEC.indices) if (phaseVertices[i]>0) j.put(SEC[i],(phaseVertices[i]/(3.0*maxOf(1L,measuredFrames))).roundToInt())
            })
            .put("powerSave", Thermal.powerSave).put("maxHz", Thermal.maxHz()).put("headroom", if (Thermal.headroom.isNaN()) -1.0 else (Thermal.headroom * 100).roundToInt() / 100.0).put("displayHz", Thermal.displayHz.toDouble()).put("modes", Thermal.modes?.joinToString("/") { it.roundToInt().toString() } ?: "")
            .put("vsyncPaced", com.blazebaal.venice.core.FramePace.vsyncPaced(Thermal.displayHz, Thermal.fps()))
            .put("surfaceK", (com.blazebaal.venice.ui.GameState.surfaceK * 100).roundToInt())
            .put("maxStreamingMs",maxStreaming).put("over33ms",rawFrames.over33).put("maxFrameMs",rawFrames.maxMs)
            .put("gpuFrameSamples",phGpuN).put("gpuFrameMs", if (phGpuN > 0) (phGpu / phGpuN * 100).roundToInt() / 100.0 else -1.0)
            .put("gpuPassSamples",org.json.JSONObject().also { j -> for(i in SEC.indices) if(phGpuSecN[i]>0) j.put(SEC[i],phGpuSecN[i]) })
            .put("gpuPass", org.json.JSONObject().also { j -> for (i in SEC.indices) if (phGpuSecN[i] >= 10) j.put(SEC[i], (phGpuSec[i] / phGpuSecN[i] * 100).roundToInt() / 100.0) })
            .put("cpuPass", org.json.JSONObject().also { j -> for (i in SEC.indices) if (phaseTime[i] > 0) j.put(SEC[i], (phaseTime[i] / maxOf(1L, measuredFrames) * 100).roundToInt() / 100.0) })
        Log.i(TAG, String.format(java.util.Locale.US,
            "SUMMARY phase=%d secs=%.0f frames=%d avgfps=%.1f low1=%.1f p99=%.2fms cpu=%.2fms gpu=%s simple=%b temp=%.1f->%.1f therm=%d",
            phIdx, secs, phN, if (phInt > 0) phN * 1000.0 / phInt else 0.0, 1000.0 / p99, p99, phCpu / maxOf(1L,phN),
            if (phGpuN > 0) String.format(java.util.Locale.US, "%.2fms", phGpu / phGpuN) else "n/a", Settings.simple, phT0Temp, temp(), thermal()) +
            " hitches>22ms: after-upload=$hitchUp after-retarget=$hitchRt other=$hitchOther stuck-recoveries=$phRecoveries dropped-frames=$droppedFrames")
    }

    private var tempAt = 0L; private var tempV = 0f
    private var batteryPct=-1; private var charging=false
    private fun temp(): Float {
        val now = System.nanoTime()
        if (now - tempAt > 5_000_000_000L) {
            tempAt = now
            try { appCtx?.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { tempV = it.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f; batteryPct=it.getIntExtra(BatteryManager.EXTRA_LEVEL,-1); charging=it.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0 } } catch (_: Exception) { }
        }
        return tempV
    }
    private fun thermal(): Int = try {
        if (android.os.Build.VERSION.SDK_INT >= 29) (appCtx?.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.currentThermalStatus ?: -1 else -1
    } catch (_: Exception) { -1 }
}
