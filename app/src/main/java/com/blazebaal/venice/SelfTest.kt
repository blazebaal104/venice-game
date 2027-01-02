// The game testing itself: a scripted run through everything a player does, checked as it goes. Inert unless launched
// with bench_selftest (CI does, on every build, in an emulator - tools/selftest/run.sh; works on a phone over adb too):
//   adb shell am start -S -n com.blazebaal.venice/.MainActivity --ez bench_selftest true --ez bench_start true \
//       --ez bench_drive true --es bench_mode simple
// Drives the Canal Grande, visits far corners of the map, crashes five times, WASTED, respawn, drives on, then the
// realistic graphics. Log tag VeniceTest: "SHOT name" when there is something to photograph, "PROBLEM ..." for
// everything wrong, and "RESULT PASS" or "RESULT FAIL n" at the end. Steps count simulated time, not real time: an
// emulator draws a few frames a second and must get through the same script as a phone.
package com.blazebaal.venice

import com.blazebaal.venice.core.Ambulance.Phase as AmbPhase
import android.opengl.GLES30
import android.util.Log
import com.blazebaal.venice.core.Boat
import com.blazebaal.venice.core.Places
import com.blazebaal.venice.core.WorldMap
import com.blazebaal.venice.ui.Controls
import com.blazebaal.venice.ui.GameState
import com.blazebaal.venice.ui.Settings
import com.blazebaal.venice.ui.Screen
import com.blazebaal.venice.core.Look
import com.blazebaal.venice.jobs.RaceRun.Step as RS
import com.blazebaal.venice.core.PatrolCheck.Act as PA
import com.blazebaal.venice.core.Pursuit.Phase as PH
import kotlin.math.*

object SelfTest {
    private const val TAG = "VeniceTest"
    private const val SPAWN_X = -330f; private const val SPAWN_Y = 380f      // GameRenderer.SPAWN_X / Y
    @Volatile var on = false
    /** the script that launched us sends the app to the background and back when asked */
    @Volatile var background = false
    /** times the game came back from the background (MainActivity.onResume) */
    @Volatile var resumes = 0
    /** play as on a phone whose driver won't have the pixel-saving programs (GameRenderer.fastPrograms) */
    @Volatile var refuseFast = false
    /** the next time the game goes to the background its GL context goes too, as when the phone needs the memory (MainActivity.onPause) */
    @Volatile var dropGl = false
    /** a vaporetto has just come alongside where the picture looks */ @Volatile var townDock: FloatArray? = null
    /** a narrower view for a picture, degrees; 0: as it is */ @Volatile var zoom = 0f
    /** the clock of the people on the quays, held for a picture; NaN: the real one */ @Volatile var townNow = Double.NaN
    /** where a thing of the HUD is (its name: left, top, right, bottom), said by who draws it, and the HUD itself, for a real finger on it */ val spots = java.util.concurrent.ConcurrentHashMap<String, FloatArray>(); @Volatile var glass: java.lang.ref.WeakReference<android.view.View>? = null
    fun spot(n: String, r: android.graphics.RectF) { if (on) spots[n] = floatArrayOf(r.left, r.top, r.right, r.bottom) }
    private var pressT = 0L
    /** one finger: 0 down, 2 moved, 1 up */
    fun finger(what: Int, x: Float, y: Float) { val v = glass?.get() ?: return; v.post { val now = android.os.SystemClock.uptimeMillis(); if (what == 0) pressT = now; val e = android.view.MotionEvent.obtain(pressT, now, what, x, y, 0); v.dispatchTouchEvent(e); e.recycle() } }
    /** a film taken picture by picture: how far the world moves for each (s), and one step of it asked for; NaN: the real clock */ @Volatile var filmDt = Float.NaN; @Volatile private var filmGo = false
    fun filmStep(): Float { val g = filmGo; filmGo = false; return if (g) filmDt else 0.0004f }
    /** how soaked the city is, for a picture (GameRenderer.wet); NaN: as the weather made it */ @Volatile var wetTest = Float.NaN
    /** where the boat is held for a film (x, y, heading), and its speed, m/s */ @Volatile var rail: FloatArray? = null; @Volatile var railSpeed = 0f
    /** and the page is closed: the next start makes a new one in the same process */ @Volatile var renew = false
    /** "cockpit": instead of the full run, photograph every boat's dashboard from the helm (day, dusk, night; engine off,
     *  key on, running) - tools/selftest/cockpit.sh, workflow "Cockpit shots" */
    @Volatile var shots = ""
    /** the Lavori page brings this job's card to the top; [jobsUp] opens a job's upgrades (its id, the ladder) */
    @Volatile var jobsCard: String? = null
    @Volatile var jobsUp: Pair<String, Int>? = null

    private val problems = LinkedHashSet<String>()
    private fun problem(m: String) { if (problems.size < 40 && problems.add("$stepName: $m")) Log.e(TAG, "PROBLEM $stepName: $m") }
    /** a fault caught somewhere in the game that the test has to hear about */
    fun fault(m: String) { if (on) problem(m) else Log.e(TAG, m) }
    private fun shot(n: String) { Log.i(TAG, "SHOT $n") }

    /** the holes in your launch, as the renderer counts them */ @Volatile var holes = ""
    /** your boat is to blow up now */ @Volatile var boom = false
    @Volatile var cargoSeen: () -> String = { "" }
    private val slowLoads = HashSet<String>()
    /** a file read by the drawing thread while playing: on a slow phone that is a frame that sticks (a line each in the log) */
    fun stall(asset: String) { if (on && GameState.booted && Thread.currentThread().name.startsWith("GLThread") && slowLoads.add(asset)) Log.i(TAG, "TOP STALL $stepName: $asset") }

    /** an OpenGL error so far? (while loading and in the menu, where the script isn't running yet) */
    fun gl(what: String, detail: String) {
        if (!on) return
        val e = GLES30.glGetError(); if (e != GLES30.GL_NO_ERROR) problem("OpenGL error 0x${Integer.toHexString(e)} $what $detail")
    }

    /** one step: `run` is called every frame and returns true when done; `limit` in simulated seconds */
    private class Step(val name: String, val limit: Float, val enter: () -> Unit = {}, val run: () -> Boolean)
    /** the boats tied up, for their pictures */ @Volatile var boats: com.blazebaal.venice.render.MooredBoats? = null
    /** boats put among the traffic for their pictures: number, pose (core/NpcBoats) */ @Volatile var extra: List<Pair<Int, FloatArray>> = emptyList()
    /** the city's boats, for their own test */ @Volatile var traffic: com.blazebaal.venice.core.NpcRunner? = null
    private lateinit var boat: Boat; private lateinit var world: WorldMap
    private var steps: List<Step> = emptyList()
    private var idx = -1; private var t = 0f; private var frames = 0; private var t0 = 0L
    private val stepName get() = steps.getOrNull(idx)?.name ?: "start"
    private var lastX = Float.NaN; private var lastY = 0f; private var sailed = 0f
    private var done = false

    private fun go(x: Float, y: Float, heading: Float) { Controls.teleportX = x; Controls.teleportY = y; Bench.teleportHeading = heading; lastX = Float.NaN }
    private fun helm(thr: Float, steer: Float) { Bench.thr = thr; Bench.steer = steer }
    private fun at(lat: Double, lon: Double) = Places.project(lat, lon, GameState.lat0, GameState.lon0)

    // ---- crashing: a wall with a run-up, straight ahead
    private var tries = 0; private var tryT = 0f; private var hitsSeen = 0
    private fun aimAtWall() {
        // directions from the start point with stone 18 - 70 m away, tried in turn
        val dirs = (0 until 48).map { it * PI.toFloat() / 24 }.filter { a ->
            var r = 0f; while (r < 80f && world.solid(SPAWN_X + cos(a) * r, SPAWN_Y + sin(a) * r) < 0.5f) r += 1f
            r in 18f..70f
        }
        if (dirs.isEmpty()) { problem("no wall near the start"); return }
        go(SPAWN_X, SPAWN_Y, dirs[(tries * 7) % dirs.size]); tries++; tryT = 0f
    }

    /** the nearest open water to a point (a photo spot given by eye may fall on the pavement) */
    private fun water(x: Float, y: Float): FloatArray {
        for (r in 0..60) for (k in 0 until 24) {
            val a = k * PI.toFloat() / 12f; val px = x + cos(a) * r * 3f; val py = y + sin(a) * r * 3f
            if ((0..7).all { world.solid(px + cos(it * 0.785f) * 4f, py + sin(it * 0.785f) * 4f) < 0.2f }) return floatArrayOf(px, py)
        }
        return floatArrayOf(x, y)
    }

    private fun script(): List<Step> {
        val l = ArrayList<Step>()
        // the character creator: a MetaHuman as made, one changed everywhere (face blend, skin, hair, clothes, body),
        // a Rocketbox avatar; each photographed once it has arrived
        val looks = listOf("personaggio-mh" to Look("rb_m01"),
            "personaggio-mh-mod" to Look("rb_m01", skin = 0.8f, hair = 8, height = 1.05f, build = 0.6f),
            "personaggio-rb" to Look("rb_f17", hair = 12))
        l += Step("menu", 40f, { Controls.screen = Screen.MENU; shotAt = 0L }) {
            if (Controls.screen != Screen.MENU) Controls.screen = Screen.MENU      // the bench's autostart may have left it
            if (frames == 40) { shotAt = System.nanoTime(); shot("menu") }
            shotAt != 0L && System.nanoTime() - shotAt > 3_000_000_000L
        }
        for ((n, look) in looks) l += Step(n, 90f, { Controls.charLook = look; Controls.charFocus = 0f; Controls.screen = Screen.CHARACTER; shotAt = 0L; charReady = 0 }) {
            if (frames > 3 && !Controls.charLoading) charReady++
            if (charReady == 10) { shotAt = System.nanoTime(); shot(n) }
            shotAt != 0L && System.nanoTime() - shotAt > 4_000_000_000L
        }
        l += Step("personaggio-volto", 60f, { Controls.charFocus = 1f; shotAt = 0L }) {
            if (frames == 30) { shotAt = System.nanoTime(); shot("personaggio-volto") }
            shotAt != 0L && System.nanoTime() - shotAt > 4_000_000_000L
        }
        l += Step("personaggio-chiudi", 10f, { Controls.screen = Screen.NONE }) { frames > 3 }
        // the character at the helm: from the side (the wheel turned), then their own eyes, then looking left
        var savedChar = ""
        fun turnCam(r: Float) { Controls.camYawDelta += r / max(0.05f, Settings.cameraSensitivity) }
        l += Step("pilota-lato", 90f, { savedChar = Settings.character; Settings.character = Look("rb_m01").encode(); Controls.cameraMode = 0; helm(0f, 0.8f); shotAt = 0L; turnCam(1.4f) }) {
            if (frames % 20 == 0 && frames < 70) Controls.camHeld = true
            if (frames == 70) { shotAt = System.nanoTime(); shot("pilota-lato") }
            shotAt != 0L && System.nanoTime() - shotAt > 3_000_000_000L
        }
        l += Step("pilota-cabina", 60f, { Controls.camHeld = false; turnCam(-1.4f); Controls.cameraMode = 2; helm(0f, -0.6f); shotAt = 0L }) {
            if (frames == 45) { shotAt = System.nanoTime(); shot("pilota-cabina") }
            shotAt != 0L && System.nanoTime() - shotAt > 3_000_000_000L
        }
        l += Step("pilota-sguardo", 60f, { turnCam(1.2f); shotAt = 0L }) {
            Controls.camHeld = true
            if (frames == 30) { shotAt = System.nanoTime(); shot("pilota-sguardo") }
            shotAt != 0L && System.nanoTime() - shotAt > 3_000_000_000L
        }
        l += Step("pilota-fine", 10f, { Controls.camHeld = false; turnCam(-1.2f); Controls.cameraMode = 0; helm(0f, 0f); Settings.character = savedChar }) { frames > 3 }
        l += Step("canal-grande", 120f, { Settings.damage = false; sailed = 0f }) {
            Bench.autopilot(dt, boat.x, boat.y, boat.heading, boat.speedKmh())
            if (frames == 25) shot("canal-grande")
            sailed > 200f
        }
        for ((n, la, lo) in listOf(Triple("san-marco", 45.43150, 12.34000), Triple("giudecca", 45.42800, 12.32500), Triple("murano", 45.45700, 12.35000), Triple("lido", 45.41900, 12.36300)))
            l += Step(n, 60f, { val p = at(la, lo); GameState.clearWaypoint(); helm(0f, 0f); shotAt = 0L; go(p[0], p[1], 1.2f) }) {
                // long enough for the city there to stream in, then a short drive
                helm(if (frames > 20) 0.4f else 0f, 0f)
                if (shotAt == 0L && frames > 30 && !GameState.loading) { shotAt = System.nanoTime(); shot(n) }
                // stay a few real seconds: the photographer outside is slower than we are
                shotAt != 0L && System.nanoTime() - shotAt > 5_000_000_000L
            }
        l += Step("five-crashes", 400f, { Settings.damage = true; tries = 0; hitsSeen = 0; aimAtWall() }) {
            helm(1f, 0f); tryT += dt
            if (GameState.hits > hitsSeen) {
                if (GameState.hits != hitsSeen + 1) problem("hits went from $hitsSeen to ${GameState.hits}")
                hitsSeen = GameState.hits; Log.i(TAG, "crash $hitsSeen")
                if (hitsSeen == 3) shot("damaged")
                if (hitsSeen < 5) aimAtWall()
            } else if (tryT > 8f) aimAtWall()
            GameState.hits >= 5 || GameState.wrecked
        }
        l += Step("wasted", 20f, { if (!GameState.wrecked && hitsSeen < 5) problem("five crashes didn't wreck the boat") }) {
            if (GameState.wasted >= 0.5f && !wastedShot) { wastedShot = true; shot("wasted") }
            frames > 3 && !GameState.wrecked
        }
        l += Step("respawn", 30f, {
            if (!wastedShot) problem("WASTED never showed")
            if (GameState.hits != 0) problem("${GameState.hits} hits left after the respawn")
            val d = hypot(boat.x - SPAWN_X, boat.y - SPAWN_Y); if (d > 40f) problem("came back %.0f m from the start".format(d))
            Settings.damage = false; sailed = 0f; GameState.clearWaypoint()
        }) { helm(0.5f, 0.1f); if (frames == 12) shot("respawn"); sailed > 12f }
        // the water a boat makes, photographed in the Canale della Giudecca (wide, straight, east-west): slow, on the
        // plane, trimmed right out (porpoising), and coasting to a stop (the foam must fade, not blink out)
        fun wake(tag: String) {
            l += Step("scia-lenta-$tag", 60f, { Controls.trimPct = 30; val p = at(45.42800, 12.32500); GameState.clearWaypoint(); helm(0f, 0f); go(p[0], p[1], 0.1f) }) {
                helm(if (frames > 20) 0.22f else 0f, 0f)
                if (frames == 120) shot("scia-lenta-$tag")
                frames > 125
            }
            l += Step("scia-plano-$tag", 60f, { shotAt = 0L; Controls.trimPct = 50 }) {
                helm(1f, 0f)
                if (frames > 30 && boat.speedKmh() > 75f && shotAt == 0L) { shotAt = 1L; shot("scia-plano-$tag") }
                shotAt != 0L && frames > 8
            }
            l += Step("scia-trim100-$tag", 40f, { shotAt = 0L; Controls.trimPct = 100 }) {
                helm(1f, 0f)
                if (frames == 70) shot("scia-trim-$tag")
                frames > 75
            }
            l += Step("scia-ferma-$tag", 60f, { shotAt = 0L; Controls.trimPct = 30 }) {
                helm(0f, 0f)
                if (frames > 20 && boat.speedKmh() < 4f && shotAt == 0L) { shotAt = 1L; shot("scia-ferma-$tag") }
                shotAt != 0L && frames > 3
            }
        }
        wake("semplice")
        if (background) l += Step("background", 600f, { helm(0f, 0f); resumed0 = resumes; Log.i(TAG, "BACKGROUND") }) { resumes > resumed0 && ++back > 12 }
        l += Step("realistic", 60f, { Settings.applyMode(false); go(SPAWN_X, SPAWN_Y, Math.toRadians(41.0).toFloat()) }) {
            helm(0.4f, 0f)
            if (frames == 25) shot("realistic")
            frames > 32
        }
        wake("realistica")
        // the same places at fixed hours (the clock of the machine building the app is whatever it is)
        val south = -Math.PI.toFloat() / 2f
        for ((n, hour, where) in listOf(
                Triple("ora-alba-rialto", 8.6f, floatArrayOf(SPAWN_X, SPAWN_Y, Math.toRadians(41.0).toFloat())),
                Triple("ora-alba-giudecca", 8.6f, at(45.42800, 12.32500) + south * -0.3f),
                Triple("ora-giorno-accademia", 13f, at(45.43150, 12.32900) + 1.2f),
                Triple("ora-notte-rialto", 21f, floatArrayOf(SPAWN_X, SPAWN_Y, Math.toRadians(41.0).toFloat()))))
            l += Step(n, 200f, { GameState.hourOverride = hour; GameState.clearWaypoint(); helm(0f, 0f); shotAt = 0L; val w = water(where[0], where[1]); go(w[0], w[1], where[2]) }) {
                if (shotAt == 0L && frames > 40 && !GameState.loading) { shotAt = System.nanoTime(); shot(n) }
                shotAt != 0L && System.nanoTime() - shotAt > 5_000_000_000L
            }
        // a whole taxi shift: the call, mooring, boarding, the ride, mooring again, getting off, the fare
        var tx = 0
        l += Step("taxi-turno", 240f, { GameState.hourOverride = 11f; GameState.clearWaypoint(); helm(0f, 0f); tx = 0; GameState.taxiRequest = 1 }) {
            var fin = false
            when (GameState.taxiPhase) {
                1 -> {
                    if (tx == 0 && GameState.hasWaypoint() && frames > 10) { val w = water(GameState.wpX, GameState.wpY); go(w[0], w[1], 0f); tx = 1; frames = 11 }
                    if (tx == 1 && frames > 90 && GameState.moorCan) GameState.moorRequest = true
                }
                3 -> if (tx == 1) { tx = 2; shot("taxi-salita") }
                4 -> {
                    if (tx == 2) { tx = 3; frames = 0; shot("taxi-corsa") }
                    if (tx == 3 && GameState.hasWaypoint() && frames > 30) { val w = water(GameState.wpX, GameState.wpY); go(w[0], w[1], 0f); tx = 4; frames = 0 }
                    if (tx == 4 && frames > 90 && GameState.moorCan) GameState.moorRequest = true
                }
                7 -> { shot("taxi-pagato"); GameState.taxiRequest = 2; fin = true }
            }
            fin
        }
        l += Step("ora-fine", 10f, { GameState.hourOverride = Float.NaN }) { frames > 3 }
        return l
    }
    private var charReady = 0

    /** the renderer's savings (no discard, no backs of walls) taken away and put back at the same places, in both looks, the
     *  camera nailed down: the pictures must be the same (tools/bench/same.py) */
    private fun compare(): List<Step> {
        val l = ArrayList<Step>(); val p = FloatArray(3); val sc = com.blazebaal.venice.core.BenchPlan.SCENES; var n = 0; var f0 = 0; var clock0 = 0L
        l += Step("pronti", 90f, { Settings.character = Look("rb_m01").encode(); Settings.damage = false; Controls.screen = Screen.NONE; Controls.lightsOn = false; com.blazebaal.venice.live.Weather.override = 1 }) { frames > 25 && !GameState.loading }
        for (simple in listOf(true, false)) for ((i, q) in listOf(0 to 60f, 1 to 30f, 2 to 40f, 3 to 25f, 0 to 200f, 5 to 100f).withIndex()) {
            val nm = "confronto-${if (simple) "semplice" else "realistica"}-$i"
            l += Step("$nm-arrivo", 90f, { if (Settings.simple != simple) Settings.applyMode(simple); GameState.hourOverride = if (i == 5) 21.5f else 13f; Bench.skip = HashSet(); helm(0f, 0f); sc[q.first].rail.pose(q.second, p); go(p[0], p[1], p[2])
                val a = if (i == 4) p[2] + 1.2f else p[2]; val z = if (i == 1) 14f else 4f; com.blazebaal.venice.core.FuelBoats.view = floatArrayOf(p[0], p[1], z, p[0] + cos(a) * 30f, p[1] + sin(a) * 30f, 5f) }) { t > 9f && frames > 25 && !GameState.loading && GameState.tilesLoaded >= GameState.tilesWanted || t > 60f }
            for (v in listOf("a", "b", "c")) l += Step("$nm-$v", 30f, { n = 0; f0 = 0; Bench.skip = if (v == "b") hashSetOf("opaque", "cull", "fastwall", "fastpix") else HashSet() }) {
                if (frames == 6) { f0 = frames; clock0 = System.nanoTime() }; if (frames >= 24 && n == 0) { n = 1; Log.i(TAG, "TOP $nm-$v %.1f ms a frame (software renderer)".format((System.nanoTime() - clock0) / 1e6 / (frames - f0))); f0 = frames; shot("$nm-$v") }; n == 1 && frames > f0 + 4 && t > 3f }
        }
        l += Step("fine", 10f, { Bench.skip = HashSet(); com.blazebaal.venice.core.FuelBoats.view = null }) { frames > 3 }
        return l
    }
    /** every job: its card, its upgrades, the change of shift, its base and boat, the banner at each step, the map with the
     *  way, the top speed on the speedometer (stock and fully upgraded), and your own boat back as it was */
    /** where the memory goes: the whole city twice over, then every place with models of its own and every job, then the start again.
     *  At each: what Android counts, the vertex buffers, the textures (MEM lines in the log). What the second round has more than the first is a leak. */
    /** The heavy places, standing still, by day, by night and in the rain, both graphics: what a frame there sends to the GPU and
     *  how much memory the place takes. None of it depends on the emulator's speed, so builds compare one to one (tools/bench/limits.py) */
    private fun places(simple: Boolean): List<Step> {
        val l = ArrayList<Step>()
        l += Step("luoghi-pronti", 120f, { Settings.character = Look("rb_m01").encode(); Settings.damage = false; Controls.screen = Screen.NONE; helm(0f, 0f) }) { frames > 25 && !GameState.loading }
        // where the boat lies, what it looks at (latitude, longitude)
        val spots = listOf(Triple("santalucia", 45.44045 to 12.32190, 45.44120 to 12.32080), Triple("liberta", 45.44560 to 12.30450, 45.45000 to 12.29900), Triple("rialto", 45.43690 to 12.33480, 45.43800 to 12.33590),
            Triple("sanmarco", 45.43180 to 12.34080, 45.43370 to 12.33980), Triple("canalgrande", 45.43210 to 12.32960, 45.43130 to 12.33180))
        for ((when_, hour, wx) in listOf(Triple("giorno", 13f, 1), Triple("notte", 22.5f, 1), Triple("pioggia", 17f, 3))) for ((n, p, to) in spots) {
            val g = if (simple) "semplice" else "realistica"; var d0 = 0; var v0 = 0L; var c0 = 0L; var f0 = -1; var ok = 0; var shotAt = 0; val cats = LongArray(Bench.catVerts.size)
            l += Step("luogo-$n-$when_-$g", 260f, { f0 = -1; ok = 0; shotAt = 0; if (Settings.simple != simple) Settings.applyMode(simple); GameState.hourOverride = hour; com.blazebaal.venice.live.Weather.override = wx
                val a = at(p.first, p.second); val w = water(a[0], a[1]); val b = at(to.first, to.second); go(w[0], w[1], atan2(b[1] - w[1], b[0] - w[0])); helm(0f, 0f) }) {
                if (shotAt > 0) return@Step frames > shotAt + 12          // (the picture is taken from outside: stay until it is)
                if (GameState.loading || GameState.tilesLoaded < GameState.tilesWanted) ok = frames
                if (f0 < 0 && t > 12f && frames > ok + 40) { f0 = frames; d0 = Bench.draws; v0 = Bench.verts; Bench.catVerts.copyInto(cats); Bench.byName.clear(); c0 = android.os.Debug.threadCpuTimeNanos() }
                if (f0 < 0 || frames < f0 + 20) return@Step false
                val f = frames - f0; val s = com.blazebaal.venice.MemTrack.snapshot(); val x = com.blazebaal.venice.render.TexBook.json()
                Log.i(TAG, "TOP PLACE $n $when_ $g draws %.0f ktris %.0f cpu %.1f tex ${x.optInt("mb")} | $s | ".format((Bench.draws - d0) / f.toFloat(), (Bench.verts - v0) / 3000f / f, (android.os.Debug.threadCpuTimeNanos() - c0) / 1e6f / f) +
                    Bench.CATS.indices.filter { Bench.catVerts[it] > cats[it] }.joinToString(" ") { "${Bench.CATS[it]}=${(Bench.catVerts[it] - cats[it]) / 3000 / f}" })
                Log.i(TAG, "TOP MODELS $n $when_ $g " + Bench.byName.entries.sortedByDescending { it.value }.take(14).joinToString(" ") { "${it.key.substringAfterLast('/').removeSuffix(".mesh")}=%.1f".format(it.value / 3000f / f) })
                shot("luogo-$n-$when_-${g.take(4)}"); shotAt = frames; false }
        }
        l += Step("luoghi-fine", 5f, {}) { true }
        return l
    }
    /** the speed-up ("fretta"): the same rescue and hand-over at 1x and with the button held, pictures at the same moments of the scene; then the same with the button pressed again and again */
    private fun hurried(): List<Step> {
        val l = ArrayList<Step>(); val AR = com.blazebaal.venice.jobs.AmbulanceRun; var trip: com.blazebaal.venice.core.JobTrip? = null; var n = 0; var at0 = 0f; var long = 0f; var worst = 0f
        l += Step("fretta-pronti", 400f, { Controls.menuContext = false; Settings.damage = false; Settings.tutorial = false; Controls.screen = Screen.NONE; Controls.cameraMode = 0; GameState.hourOverride = 11f; com.blazebaal.venice.live.Weather.override = 1 }) { frames > 25 && !GameState.loading }
        l += Step("fretta-turno", 400f, { GameState.jobRequest = "ambulanza" }) { AR.run?.call != null && frames > 20 && GameState.black < 0.1f && !com.blazebaal.venice.ui.LoadingView.up }
        fun moor(what: String, to: (com.blazebaal.venice.core.Ambulance) -> com.blazebaal.venice.core.CallPoint?) { l += Step("fretta-$what", 400f, { n = 0; at0 = -9f; helm(0f, 0f) }) { val r = AR.run
            if (r == null) { problem("the shift ended"); true } else { if (r.phase == AmbPhase.CALL) AR.acceptTap = true; val p = to(r)
                if (r.driving && p != null && GameState.black < 0.1f && !com.blazebaal.venice.ui.LoadingView.up) { if (t - at0 > 14f) { at0 = t; go(p.cx, p.cy, atan2(p.nx, -p.ny)) } else if (r.canMoor && t - at0 > 3f) AR.moorTap = true }
                r.phase == AmbPhase.MOOR_A || r.phase == AmbPhase.MOOR_B } } }
        for ((name, how) in listOf("1x" to 0, "3x" to 1, "scatti" to 2)) {
            l += Step("fretta-$name-chiamata", 60f, { AR.hurry = false; if (trip == null) trip = AR.run?.call?.trip else trip?.let { AR.run?.assign(it) } }) { frames > 3 }
            for ((part, rescue) in listOf("paziente" to true, "ospedale" to false)) {
                moor("$name-$part") { it.target }
                l += Step("fretta-$name-$part-scena", 600f, { n = 0; long = 0f; worst = 0f }) { val r = AR.run; val sc = r?.scene
                    if (r == null || sc == null) { problem("the scene is gone"); return@Step true }
                    val on = r.phase == (if (rescue) AmbPhase.RESCUE else AmbPhase.HANDOVER); AR.hurry = on && (how == 1 || how == 2 && (t * 0.9f).toInt() % 2 == 1)
                    if (on) { long += dt; if (r.t >= 2f + n * 2f) { Log.i(TAG, "HURRY $name $part picture $n scene %.2f rate %.2f steps ${r.pace.steps}".format(r.t, r.pace.rate)); shot("fretta-$part-${"%02d".format(n)}-$name"); while (r.t >= 2f + n * 2f) n++ } }
                    val end = r.phase == (if (rescue) AmbPhase.TO_HOSPITAL else AmbPhase.RESULT); if (end) { AR.hurry = false; Log.i(TAG, "HURRY $name $part done in %.1f s of play".format(long)) }; end }
            }
            l += Step("fretta-$name-fine", 60f, { AR.closeTap = false }) { if (t > 3f) AR.closeTap = true; AR.run?.phase == AmbPhase.IDLE || AR.run?.phase == AmbPhase.CALL || t > 40f }
        }
        return l
    }
    /** the taxi's fenders ("parabordi"): from both sides, from ahead, turning at speed */
    private fun fenders(): List<Step> {
        val l = ArrayList<Step>(); fun turnCam(r: Float) { Controls.camYawDelta += r / max(0.05f, Settings.cameraSensitivity) }
        l += Step("parabordi-pronti", 400f, { Controls.menuContext = false; Settings.damage = false; Settings.tutorial = false; Controls.screen = Screen.NONE; Controls.cameraMode = 0; GameState.hourOverride = 11f }) { frames > 25 && !GameState.loading }
        l += Step("parabordi-turno", 400f, { com.blazebaal.venice.jobs.Jobs.tryHull(1); GameState.jobRequest = "taxi" }) { GameState.taxiOn && frames > 40 && GameState.black < 0.1f && !com.blazebaal.venice.ui.LoadingView.up }
        l += Step("parabordi-largo", 200f, { go(2300f, -1500f, 0.6f) }) { frames > 40 && GameState.black < 0.1f && !com.blazebaal.venice.ui.LoadingView.up }
        for ((n, a) in listOf("dietro" to 0f, "sinistra" to 1.3f, "davanti" to 1.2f, "destra" to 2.2f)) l += Step("parabordi-$n", 60f, { Controls.camHeld = true; helm(0f, 0f); turnCam(a) }) { if (frames == 30) shot("parabordi-$n"); frames > 34 }
        // (turning: the fenders once went round with the wheel)
        for ((n, st) in listOf("corsa" to 0.35f, "virata" to -0.8f)) l += Step("parabordi-$n", 90f, { helm(0.8f, st) }) { if (frames == 60 || frames == 85) turnCam(1.5f); if (frames in listOf(30, 55, 80, 105)) shot("parabordi-$n-$frames"); frames > 108 }
        l += Step("parabordi-fine", 60f, { helm(0f, 0f); Controls.camHeld = false; GameState.jobRequest = "-" }) { frames > 10 }
        return l
    }
    /** the trim tabs ("flap"): close up on every hull, in and down, then under way with the trim going from one end to the other */
    private fun flaps(): List<Step> {
        val l = ArrayList<Step>(); val G = com.blazebaal.venice.core.BoatGarage; val TT = com.blazebaal.venice.core.TrimTabs; val FB = com.blazebaal.venice.core.FuelBoats; var n = 0; var at0 = 0f; var lift = 0f; val lastV = HashMap<String, Float>()
        /** the camera off the boat's stern: [a] round it, [d] away, [h] up; looking at the tabs */
        fun eye(id: String, a: Float, d: Float, h: Float, side: Float) { val f = TT.of(id) ?: return; val c = cos(boat.heading); val s = sin(boat.heading); val lx = f.x - f.mid - 0.10f; val ly = side * (f.y0 + f.y1) / 2f; val lz = (f.z0 + f.top) / 2f; val ex = lx - cos(a) * d; val ey = ly - sin(a) * d; val z = boat.z; FB.view = floatArrayOf(boat.x + ex * c - ey * s, boat.y + ex * s + ey * c, z + lz + h, boat.x + lx * c - ly * s, boat.y + lx * s + ly * c, z + lz) }
        l += Step("flap-pronti", 200f, { Settings.character = Look("rb_m01").encode(); Settings.nameChosen = true; Settings.playerName = "Io"; Settings.tutorial = false; Settings.damage = false; Controls.menuContext = false; Controls.screen = Screen.NONE; Controls.cameraMode = 0; com.blazebaal.venice.live.Weather.override = 1; GameState.hourOverride = 13f; helm(0f, 0f); val w = at(45.42780, 12.33000); go(w[0], w[1], 1.2f) }) { t > 12f && frames > 30 && !GameState.loading }
        for (m in com.blazebaal.venice.core.BoatModels.ALL) { val id = m.id
            l += Step("flap-$id", 120f, { n = 0; at0 = 0f; lift = 0f; G.testUse(id); val q = G.modsOf(id).copy(); q.levels[TT.ID] = 2; G.setMods(id, q); helm(0f, 0f); Controls.engineOn = false }) {
                // (held out of the water, to be seen)
                if (t > 2.5f) { boat.z = 0.62f; boat.vz = 0f; boat.pitch = 0f; boat.roll = 0f }; val dn = n in 2..3; val v = if (dn) 1f else 0f; if (t > 2f) { boat.tab[0] = v; boat.tab[2] = v; boat.tab[1] = 0f; boat.tab[3] = 0f }
                if (n % 2 == 0) eye(id, -0.85f, 1.05f, 0.42f, -1f) else eye(id, -0.30f, 2.1f, 0.30f, 0f)
                if (t > 7f && t - at0 > 1.6f && n < 4 && boat.tabKit > 0) { at0 = t; shot("flap-$id-${if (dn) "giu" else "su"}-${n % 2}"); n++ }; if (t > 115f) problem("$id: no tabs, kit ${boat.tabKit}"); n >= 4 && t - at0 > 0.5f } }
        // under way: bow down, then bow up, then a turn: each ram by itself; the numbers of every picture in the log
        l += Step("flap-corsa", 170f, { n = 0; at0 = 0f; G.testUse("selemar"); Controls.engineOn = true; Controls.trimPct = 0; val w = at(45.41500, 12.33500); go(w[0], w[1], 0.9f) }) {
            val u = t - 8f; if (u > 0f) helm(1f, if (u > 16f) 0.7f else 0f); Controls.trimPct = if (u < 5f) 0 else if (u < 11f) ((u - 5f) / 6f * 100f).toInt() else 40; eye("selemar", -0.55f, 1.7f, 0.75f, -0.4f)
            if (u > 0f && t - at0 > 0.9f && n < 22) { at0 = t; n++; Log.i(TAG, "TOP FLAP $n trim ${Controls.trimPct} v %.1f tabs %.2f %.2f roll %.1f pitch %.1f".format(boat.surge, boat.tab[0], boat.tab[2], boat.roll * 57.3f, boat.pitch * 57.3f)); shot("flap-corsa-%02d".format(n)) }; n >= 22 }
        l += Step("flap-fine", 20f, { FB.view = null; helm(0f, 0f); Controls.trimPct = 50 }) { frames > 4 }
        return l
    }
    /** the notes of a police stop ("note"): a real stop, entries one after the other, a real finger that drags them while the picture must not move */
    private fun notes(): List<Step> {
        val l = letGo().take(3).toMutableList(); val PR = com.blazebaal.venice.jobs.PoliceRun; var n = 0; var at0 = 0f; var yaw0 = 0f
        l += Step("note-lista", 120f, { n = 0; at0 = 0f }) { val k = PR.run?.check ?: return@Step (t > 110f).also { if (it) problem("no check") }; k.ask?.let { k.answer(0) }
            val txt = listOf("Alcol: 0,92 g/l, oltre il limite", "Patente nautica scaduta a marzo", "Una sacca sotto la panca, non dice di chi sia", "Hashish, 14 grammi", "Assicurazione falsa", "Numero di scafo limato"); val b = SelfTest.spots["note"]
            if (t > 3f && t - at0 > 2.2f) { at0 = t
                if (n < 6) { k.findings.add(com.blazebaal.venice.core.PatrolCheck.Finding(null, txt[n], n % 2 == 0, PA.DOCUMENTS)) } else if (n == 7 && b != null) { yaw0 = Controls.camYawDelta; finger(0, (b[0] + b[2]) / 2, b[3] - 4f) } else if (n == 8 && b != null) { for (i in 1..12) finger(2, (b[0] + b[2]) / 2 + i * 9f, b[3] - 4f + i * (b[3] - b[1]) * 0.07f); if (Controls.camHeld) problem("the notes' finger holds the picture") } else if (n == 9 && b != null) { finger(1, (b[0] + b[2]) / 2, b[3]); if (Controls.camHeld || Controls.leftHeld || Controls.rightHeld) problem("the notes' finger steers") }
                else if (n == 10) k.findings.add(com.blazebaal.venice.core.PatrolCheck.Finding(null, "Ultima: arma non denunciata", true, PA.DOCUMENTS)); n++ }
            else if (t - at0 > 1.5f && n in 1..11 && shotN != n) { shotN = n; shot("note-%02d".format(n)) }; n >= 12 }
        l += Step("note-fine", 30f, { GameState.jobRequest = "-" }) { t > 6f }
        return l
    }
    private var shotN = 0
    /** how long a job takes to start, by the clock on the wall ("avvii"): each job from the other side of the lagoon with nothing ready (the first shift since the
     *  game was opened), again from far, and from its own pontoon; then the start button tapped over and over. "TOP START job case seconds, the longest frame" */
    private fun starts(): List<Step> {
        val l = ArrayList<Step>(); val JB = com.blazebaal.venice.jobs.JobBook; val JP = com.blazebaal.venice.jobs.JobPoints; var at0 = 0L; var last = 0L; var worst = 0L; var ptsAt = 0L; var began = 0; var wasOn = false
        val SL = com.blazebaal.venice.core.StartLoad.it; var pictured = false; var darkAt = 0L; var darkest = 0L
        /** the picture black and no loading screen over it: how long, on the clock */
        fun dark(now: Long) { if (max(GameState.black, max(GameState.jobBlack, com.blazebaal.venice.jobs.StationVisit.black())) > 0.98f && !com.blazebaal.venice.ui.LoadingView.up) { if (darkAt == 0L) darkAt = now; darkest = max(darkest, now - darkAt) } else darkAt = 0L }
        fun ended() = !GameState.wrecked && GameState.jobBlack <= 0f && GameState.black < 0.1f
        fun off(n: String) = Step("avvio-fine-$n", 400f, { GameState.jobRequest = "-" }) { frames > 6 && JB.active == null && !GameState.taxiOn && ended() && GameState.jobRequest == null }
        fun away() = Step("avvio-lontano", 400f, { GameState.jobRequest = null; go(5200f, -3300f, 1f) }) { frames > 12 && ended() && (GameState.tilesLoaded >= GameState.tilesWanted || frames > 60) }
        fun start(id: String, how: String, cold: Boolean, taps: Int = 1) = Step("avvio-$id-$how", 900f, { helm(0f, 0f); if (cold) JP.points = null; at0 = System.nanoTime(); last = at0; worst = 0L; ptsAt = 0L; began = 0; wasOn = false; pictured = false; darkAt = 0L; darkest = 0L; GameState.jobRequest = id }) {
            val now = System.nanoTime(); worst = max(worst, now - last); last = now; if (ptsAt == 0L && JP.points != null) ptsAt = now
            if (taps > 1 && frames % 4 == 0 && frames / 4 < taps) GameState.jobRequest = id
            dark(now); if (!pictured && com.blazebaal.venice.ui.LoadingView.up && SL.busy) { pictured = true; shot("carico-$id-$how") }
            val on = JB.active == id && ended(); if (on && !wasOn) began++; wasOn = on
            if (on && began == 1 && !told) { told = true; Log.i(TAG, "TOP START $id $how %.2f s, longest frame %d ms, $frames frames, the berths known after %.2f s, tiles ${GameState.tilesLoaded}/${GameState.tilesWanted}, plain black ${darkest / 1000000} ms; ${SL.story()}".format((now - at0) / 1e9, worst / 1000000, (ptsAt - at0) / 1e9)); shot("avvio-$id-$how"); endAt = now }
            if (!told) return@Step false
            val rest = if (taps > 1) 25_000_000_000L else 2_000_000_000L
            if (now - endAt <= rest) return@Step false
            if (taps > 1) { Log.i(TAG, "TOP TAPS $id $taps taps, it began $began times"); if (began != 1) problem("$taps taps began $id $began times") }
            true
        }
        // what the game's thread is at when a frame takes long
        val gl = Thread.currentThread(); beat = System.nanoTime(); Thread({ val n = HashMap<String, Int>(); var all = 0; var phase = ""; while (!done) { try { Thread.sleep(40) } catch (e: InterruptedException) { }
            // behind the loading screen: where the time goes, by the line of the game it is at
            val part = if (SL.hidden) SL.parts.firstOrNull { it.done < 1f }?.id ?: "" else if (SL.busy) "si parte" else ""
            if (part != phase) { if (all > 8) Log.i(TAG, "TOP WHERE ${SL.key} $phase ${all * 40} ms: " + n.entries.sortedByDescending { it.value }.take(9).joinToString(" | ") { "${it.value * 100 / all}% ${it.key}" } + "; ${SL.note}"); n.clear(); all = 0; phase = part }
            if (part.isNotEmpty()) { val k = gl.stackTrace.filter { it.className.startsWith("com.blazebaal") }.take(3).joinToString("<") { "${it.fileName?.removeSuffix(".kt")}:${it.lineNumber}" }; n[k] = (n[k] ?: 0) + 1; all++ } } }, "samples").apply { isDaemon = true }.start()
        Thread({ while (!done) { try { Thread.sleep(200) } catch (e: InterruptedException) { }; val age = (System.nanoTime() - beat) / 1000000
            if (age > 600) Log.i(TAG, "TOP STALL ${steps.getOrNull(idx)?.name} $age ms ${gl.stackTrace.filter { it.className.startsWith("com.blazebaal") || it === gl.stackTrace.firstOrNull() }.take(5).joinToString(" < ") { "${it.fileName}:${it.lineNumber} ${it.methodName}" }}") } }, "stalls").apply { isDaemon = true }.start()
        l += Step("avvio-pronti", 400f, { Controls.menuContext = false; Settings.character = Look("rb_m01").encode(); Settings.damage = false; Settings.showFps = true; Settings.tutorial = false; Controls.screen = Screen.NONE; Controls.cameraMode = 0; GameState.hourOverride = 14f }) { frames > 25 && !GameState.loading }
        for (id in listOf("polizia", "taxi", "merci", "ambulanza", "traghetto", "pesca")) {
            l += away(); l += Step("azzera", 5f, { told = false }) { true }; l += start(id, "primo-lontano", true); l += off(id)
            l += Step("azzera", 5f, { told = false }) { true }; l += start(id, "vicino", false); l += off(id)
        }
        l += away(); l += Step("azzera", 5f, { told = false }) { true }; l += start("merci", "tocchi", true, 6); l += off("merci")
        // as one does it: the page open on the job for three seconds, then the button
        l += away(); l += Step("avvio-scheda", 400f, { at0 = System.nanoTime(); GameState.jobPeek = "taxi" }) { GameState.jobPeek = "taxi"; (System.nanoTime() - at0) > 3_000_000_000L }
        l += Step("azzera", 5f, { told = false; GameState.jobPeek = "" }) { true }; l += start("taxi", "dalla-scheda", false); l += off("taxi")
        // given up half way: you are where you were, no job, and the next one begins as ever
        var bx = 0f; var by = 0f; var n = 0
        l += away(); l += Step("avvio-annulla", 400f, { n = 0; JP.points = null; bx = boat.x; by = boat.y; at0 = System.nanoTime(); GameState.jobRequest = "ambulanza" }) {
            if (n == 0 && SL.busy && com.blazebaal.venice.ui.LoadingView.up) { n = 1; SL.askCancel() }
            if (n == 1 && !SL.busy && ended()) { n = 2; endAt = System.nanoTime(); if (hypot(boat.x - bx, boat.y - by) > 25f) problem("given up, yet moved by ${hypot(boat.x - bx, boat.y - by)} m"); if (JB.active != null) problem("given up, yet in service: ${JB.active}"); shot("avvio-annullato") }
            if (n == 0 && JB.active == "ambulanza" && ended()) { n = 2; endAt = System.nanoTime(); Log.i(TAG, "TOP CANCEL it was over before one could give it up"); GameState.jobRequest = "-" }
            n == 2 && System.nanoTime() - endAt > 6_000_000_000L }
        l += Step("azzera", 5f, { told = false }) { true }; l += start("ambulanza", "dopo-annulla", false); l += off("ambulanza")
        l += Step("avvio-teletrasporto", 400f, { n = 0; darkAt = 0L; darkest = 0L; at0 = System.nanoTime(); Controls.teleportName = "Murano"; go(1650f, 2150f, 1f) }) { dark(System.nanoTime()); if (n == 0 && com.blazebaal.venice.ui.LoadingView.up) { n = 1; shot("carico-teletrasporto") }; frames > 4 && ended() && !SL.busy }
        l += Step("avvio-teletrasportato", 60f, { Log.i(TAG, "TOP START teletrasporto %.2f s, plain black ${darkest / 1000000} ms".format((System.nanoTime() - at0) / 1e9)); shot("avvio-teletrasporto") }) { frames > 12 }
        val SV = com.blazebaal.venice.jobs.StationVisit
        l += Step("avvio-stazione", 400f, { n = 0; darkAt = 0L; darkest = 0L; at0 = System.nanoTime(); SV.wantTest = com.blazebaal.venice.core.Station.sites[1] }) { dark(System.nanoTime()); if (n == 0 && com.blazebaal.venice.ui.LoadingView.up) { n = 1; shot("carico-stazione") }; SV.inside && SV.black() < 0.1f }
        l += Step("avvio-stazionato", 60f, { Log.i(TAG, "TOP START stazione %.2f s, plain black ${darkest / 1000000} ms".format((System.nanoTime() - at0) / 1e9)); shot("avvio-stazione"); darkest = 0L; SV.tapExit = true }) { dark(System.nanoTime()); if (!SV.on && SV.black() < 0.1f) { Log.i(TAG, "TOP START uscita, plain black ${darkest / 1000000} ms"); true } else false }
        return l
    }
    private var told = false; private var endAt = 0L; @Volatile private var beat = 0L
    private fun memoryTour(): List<Step> {
        val l = ArrayList<Step>(); var top = 0
        fun mem(n: String, ready: () -> Boolean = { t > 14f && frames > 25 }, limit: Float = 120f, enter: () -> Unit) { var from = 0L; var f0 = 0; var gc = 0; var at = 0
            l += Step("mem-$n", limit, { from = System.nanoTime(); f0 = 0; gc = 0; enter() }) {
                if (!ready()) return@Step t > limit - 3f && true.also { problem("never ready") }
                if (gc == 0) { Runtime.getRuntime().gc(); gc = 1; at = frames }; if (frames < at + 6) return@Step false
                if (n.endsWith("inizio")) Log.i(TAG, "HEAP $n")
                val s = com.blazebaal.venice.MemTrack.snapshot(); top = max(top, com.blazebaal.venice.MemTrack.lastPssMb); val x = com.blazebaal.venice.render.TexBook.json()
                Log.i(TAG, "TOP MEM $n | $s | tex ${x.optInt("mb")} in ${x.optInt("count")} | %.1f fps".format(frames / ((System.nanoTime() - from) / 1e9f)))
                if (n.endsWith("inizio") || n.startsWith("officina") || n.startsWith("lavoro") || n.startsWith("stazione") || n.startsWith("sala")) Log.i(TAG, "TOP TEX $n ${x.optJSONObject("byFormat")} ${(0 until min(30, x.optJSONArray("top")?.length() ?: 0)).joinToString(";") { x.getJSONArray("top").getString(it) }}")
                true } }
        l += Step("pronti", 120f, { Settings.character = Look("rb_m01").encode(); Settings.damage = false; Controls.screen = Screen.NONE; com.blazebaal.venice.live.Weather.override = 1; GameState.hourOverride = 11f }) { frames > 25 && !GameState.loading }
        val tour = listOf("rialto" to (45.43800 to 12.33570), "bacino" to (45.43170 to 12.34050), "arsenale" to (45.43300 to 12.35200), "giudecca" to (45.42700 to 12.32900), "tronchetto" to (45.44100 to 12.30300), "cannaregio" to (45.44600 to 12.32700),
            "murano" to (45.45600 to 12.35300), "burano" to (45.48400 to 12.41700), "lido" to (45.41700 to 12.36900), "chioggia" to (45.22000 to 12.28000), "marghera" to (45.45500 to 12.26500), "sanmarco" to (45.43280 to 12.33400))
        for (r in 1..2) { mem("$r-inizio") { go(SPAWN_X, SPAWN_Y, 0.7f) }
            for ((n, q) in if (r == 1) tour else tour.take(5)) mem("$r-$n") { val a = at(q.first, q.second); val w = water(a[0], a[1]); go(w[0], w[1], 0.6f); helm(0f, 0f) } }
        val V = com.blazebaal.venice.jobs.StationVisit; val S = com.blazebaal.venice.core.Station
        for ((i, s) in listOf(S.HQ, S.SAN_MARCO).withIndex()) {
            var in0 = -1f; mem("stazione-$i", { if (V.inside && in0 < 0f) in0 = t; in0 >= 0f && t - in0 > 10f && frames > 40 }, 240f) { in0 = -1f; Controls.menuContext = false; if (!V.enter(s)) problem("cannot go in: ${V.mayEnter()}") }
            mem("sala-$i", { t > 25f && frames > 60 }) { V.goRoom = "operativa" }
            l += Step("stazione-$i-fuori", 60f, { V.tapExit = true }) { !V.on && t > 4f } }
        mem("officina", { t > 12f && frames > 60 }) { val s = com.blazebaal.venice.core.Workshop.SITES[0]; val w = water(s.x, s.y); go(w[0], w[1], 0f) }        // (beside it: the test may not go in by itself, but the yard's models are here)
        mem("concessionario", { t > 12f && frames > 60 }) { val w = water(com.blazebaal.venice.core.Dealer.zoneX, com.blazebaal.venice.core.Dealer.zoneY); go(w[0], w[1], 0f) }
        mem("dopo-negozi") { Controls.screen = Screen.NONE; go(SPAWN_X, SPAWN_Y, 0.7f) }
        for (id in listOf("taxi", "pesca", "traghetto", "polizia", "ambulanza", "merci")) { var went = false
            mem("lavoro-$id", { if (GameState.jobBlack > 0.5f) went = true; went && com.blazebaal.venice.jobs.JobBook.active == id && GameState.black < 0.1f && t > 20f && frames > 40 }, 180f) { went = false; GameState.jobRequest = id } }
        l += Step("fine-turno", 60f, { GameState.jobRequest = "-" }) { t > 12f }
        mem("3-inizio") { go(SPAWN_X, SPAWN_Y, 0.7f) }
        l += Step("mem-fine", 5f, { Log.i(TAG, "TOP MEM peak $top MB") }) { true }
        return l
    }
    private fun stationSurvey(bridge: Boolean): List<Step> {
        val steps = ArrayList<Step>()
        var captured = 0L
        steps += Step("station-start", 120f, {
            Settings.character = Look("rb_m01").encode()
            Settings.damage = false
            Settings.applyMode(false)
            Settings.online = false
            Controls.screen = Screen.NONE
            Bench.skip = hashSetOf("hud")
            Bench.scaleLock = 1f
            helm(0f, 0f)
        }) { frames > 25 && !GameState.loading }
        fun view(label: String, hour: Float, vararg eye: Float) {
            steps += Step("station-$label", 300f, {
                captured = 0L
                GameState.hourOverride = hour
                com.blazebaal.venice.live.Weather.override = 1
                val w = water(eye[0], eye[1])
                go(w[0], w[1], atan2(eye[4] - eye[1], eye[3] - eye[0]))
                com.blazebaal.venice.core.FuelBoats.view = eye
                zoom = 58f
            }) {
                if (captured == 0L && frames > 65 && t > 5f &&
                    (GameState.tilesLoaded >= GameState.tilesWanted || t > 15f)) {
                    shot("station-$label")
                    captured = System.nanoTime()
                }
                captured != 0L && System.nanoTime() - captured > 2_500_000_000L
            }
        }
        if (bridge) {
            view("road", 16.08f, -2586.54f,1753.21f,8.15f, -2621.76f,1781.22f,8.15f)
            view("arches", 16f, -2113f,1368f,1.9f, -2154f,1427.75f,4f)
            view("lagoon", 10.026f, -2470f,1865f,29f, -2636.8f,1832f,6f)
            view("span", 10.026f, -2063f,1426f,2.4f, -2154f,1427.75f,4f)
        } else {
            view("hall", 12f, -1395f,796.5f,5f, -1417.6f,814.6f,5.5f)
            view("arcade", 12.1f, -1454.99f,772.78f,5f, -1428.73f,805.56f,5.24f)
            view("express", 12.1f, -1451.16f,796.63f,4.56f, -1484.1f,821.4f,4.9f)
            view("shops", 12f, -1399.3f,842.2f,5f, -1442.5f,788.4f,5f)
            view("platform", 12f, -1450f,801f,5f, -1550f,871f,5f)
            view("night", 21f, -1450f,801f,5f, -1550f,871f,5f)
            view("yard", 14f, -1380f,740f,50f, -1580f,907f,1f)
        }
        steps += Step("station-end", 10f, {
            zoom = 0f
            Bench.skip = HashSet()
            Bench.scaleLock = Float.NaN
            com.blazebaal.venice.core.FuelBoats.view = null
        }) { frames > 3 }
        return steps
    }

    /** the app sent away and called back everywhere (tools/selftest/cockpit.sh does it when it reads LIFE): as it is, with its GL context lost, and
     *  with the page itself thrown away and made again, while driving, in a station, at a job, online */
    /** the life of the quays from a boat: by day, in the evening, at night, in the rain, at dawn; and stretches of film, five pictures a second of the people's own time */
    private fun town(simple: Boolean): List<Step> { val l = ArrayList<Step>(); var n = 0; var mark = 0; var at = 0L;
        class Place(val n: String, val ex: Float, val ey: Float, val ez: Float, val tx: Float, val ty: Float, val tz: Float, val fov: Float = 34f); val V = Place("vin", -293f, 402f, 2.6f, -303f, 414f, 2.3f, 44f); val E = Place("erbaria", -232f, 548f, 2.4f, -262f, 545f, 2.4f, 30f); val R = Place("ponte", -290f, 402f, 2.8f, -243f, 453f, 8.0f, 24f); val M = Place("molo", 62f, -118f, 2.6f, 78f, -60f, 2.8f, 26f); val S = Place("schiavoni", 205f, -92f, 2.6f, 178f, -48f, 2.4f, 28f); val Z = Place("scalzi", -1330f, 752f, 2.6f, -1362f, 786f, 3f, 34f)
        l += Step("citta-pronti", 120f, { Settings.character = Look("rb_m01").encode(); Settings.damage = false; Settings.applyMode(simple); Controls.screen = Screen.NONE; Settings.online = false; Bench.skip = hashSetOf("hud"); Bench.scaleLock = 1f; helm(0f, 0f) }) { frames > 25 && !GameState.loading }
        fun look(p: Place, tag: String, hour: Float, wx: Int, film: Int) { l += Step("citta-${p.n}-$tag", 200f, { n = 0; /* (the harness puts its own mode back once the game has booted) */ if (Settings.simple != simple) Settings.applyMode(simple); Settings.reflections = true; GameState.hourOverride = hour; com.blazebaal.venice.live.Weather.override = wx; if (wx > 0) com.blazebaal.venice.live.Weather.temperature = 7f; val w = water(p.ex, p.ey); go(w[0], w[1], atan2(p.ty - p.ey, p.tx - p.ex)); townNow = Double.NaN; com.blazebaal.venice.core.FuelBoats.view = floatArrayOf(p.ex, p.ey, p.ez, p.tx, p.ty, p.tz); zoom = p.fov }) { if (Settings.simple != simple) Settings.applyMode(simple);
            if (n == 0) { if (t > 12f && frames > 18 && GameState.tilesLoaded >= GameState.tilesWanted || t > 90f) { townNow = com.blazebaal.venice.core.net.Wire.now() / 1000.0; n = 1; at = System.nanoTime() } }
            else if (System.nanoTime() - at > (if (n == 1) 1_500_000_000L else 2_600_000_000L)) { at = System.nanoTime(); if (n % 2 == 1) { shot("citta-${p.n}-$tag" + if (film > 0) "-%02d".format(n / 2) else ""); if (n == 1) Log.i(TAG, "TOP citta ${p.n} $tag: ${townSeen()} ${if (Settings.simple) "semplice" else "realistica"}") } else townNow += 0.2; n++ }; n > 2 * max(1, film) }  }
        val B = Place("fermata", -346f, 359f, 2.4f, -333f, 343f, 2.0f, 44f); look(Place("vetrina", -291f, 432f, 2.5f, -297f, 441f, 2.2f, 44f), "giorno", 12.2f, 1, 0); look(Place("banco", -247.5f, 527.5f, 2.3f, -256.5f, 527f, 1.6f, 48f), "mercato", 10f, 1, 0); look(Place("pescheria", -334f, 662f, 2.7f, -353f, 640f, 5.4f, 56f), "mercato", 10f, 1, 0); look(Place("riva", 215f, -62f, 2.8f, 200f, -25f, 2.6f, 36f), "giorno", 12f, 1, 0); look(Place("piazzetta", 49f, -98f, 2.7f, 34f, -45f, 2.6f, 40f), "giorno", 14f, 1, 0); look(Place("vetrina", -291f, 432f, 2.5f, -297f, 441f, 2.2f, 44f), "sera", 18.5f, 1, 0); look(V, "giorno", 12.2f, 1, 12); look(B, "giorno", 12.4f, 1, 24); look(E, "mercato", 10f, 1, 12); look(R, "giorno", 13f, 1, 0); look(M, "giorno", 15f, 1, 8); look(S, "giorno", 12f, 2, 0); look(Z, "giorno", 9f, 1, 0); look(V, "sera", 19f, 1, 6); look(S, "sera", 18.5f, 1, 0); look(E, "notte", 23.6f, 1, 0); look(V, "pioggia", 15f, 3, 8); look(R, "pioggia", 16.5f, 3, 0); look(M, "alba", 5.6f, 1, 0); look(V, "nebbia", 9f, 5, 0)
        // the rest of the city: one view an area, by day and one after dark
        for (p in listOf(Place("cannaregio", -1152f, 1144f, 2.5f, -1136.5f, 1157.9f, 3.2f, 52f), Place("misericordia", -806f, 1262f, 2.5f, -809.6f, 1279.7f, 3.4f, 52f), Place("zattere", -886f, -552f, 2.6f, -885f, -526.1f, 3.6f, 50f), Place("murano", 844f, 1938f, 2.5f, 831.5f, 1953.7f, 3.0f, 52f), Place("muranovetri", 1079f, 2340f, 2.5f, 1097.4f, 2340.5f, 3.0f, 52f), Place("giudecca", -689f, -908f, 2.6f, -686f, -930.5f, 3.4f, 50f), Place("lido", 2244f, -1924f, 2.6f, 2249f, -1949.3f, 3.2f, 46f))) look(p, "giorno", 12.3f, 1, 0)
        look(Place("zattere", -886f, -552f, 2.6f, -885f, -526.1f, 3.6f, 50f), "sera", 18.6f, 1, 0)
        // what it costs: the same view with and without the life of the quays, turn by turn on the same machine
        for (p in listOf(V, M)) { val got = FloatArray(8); l += Step("citta-costo-${p.n}", 260f, { n = -1; at = 0L; got.fill(0f); GameState.hourOverride = 12.2f; com.blazebaal.venice.live.Weather.override = 1; townNow = Double.NaN; zoom = 0f; val w = water(p.ex, p.ey); go(w[0], w[1], 0f); com.blazebaal.venice.core.FuelBoats.view = floatArrayOf(p.ex, p.ey, p.ez, p.tx, p.ty, p.tz) }) {
            if (n < 0) { if (t > 25f) { n = 0; at = System.nanoTime(); mark = frames; Bench.skip = hashSetOf("hud") } } else if (System.nanoTime() - at > 11_000_000_000L) { got[n] = (System.nanoTime() - at) / 1e6f / max(1, frames - mark); n++; Bench.skip = if (n % 2 == 1) hashSetOf("hud", "town") else hashSetOf("hud"); at = System.nanoTime(); mark = frames; if (n == 8) Log.i(TAG, "TOP citta costo ${p.n}: with ${"%.0f %.0f %.0f %.0f".format(got[0], got[2], got[4], got[6])} ms a frame, without ${"%.0f %.0f %.0f %.0f".format(got[1], got[3], got[5], got[7])}; ${townSeen()}") }; n >= 8 } }
        // a vaporetto comes alongside: off and on. The real clock, a picture every second and a half
        l += Step("citta-imbarco", 420f, { n = 0; GameState.hourOverride = 12.5f; com.blazebaal.venice.live.Weather.override = 1; val w = water(-346f, 359f); go(w[0], w[1], 0f); townNow = Double.NaN; zoom = 62f; townDock = null; com.blazebaal.venice.core.FuelBoats.view = floatArrayOf(-305f, 365f, 6f, -290f, 385f, 1.1f) }) { if (n == 0) { val dk = townDock; if (dk != null) com.blazebaal.venice.core.FuelBoats.view = dk; if (dk != null || t > 330f) { if (dk == null) Log.i(TAG, "TOP citta imbarco: no boat came"); n = 1; at = 0L } } else if (System.nanoTime() - at > 1_500_000_000L) { at = System.nanoTime(); shot("citta-imbarco-%02d".format(n - 1)); n++ }; n > 22 }
        l += Step("citta-fine", 10f, { townNow = Double.NaN; zoom = 0f; Bench.skip = HashSet(); Bench.scaleLock = Float.NaN; com.blazebaal.venice.core.FuelBoats.view = null }) { frames > 3 }; return l }
    /** every canal and every bridge from the water (assets/selftest/canali.txt, made by tools/canals/views.py). "a".."m": a thirteenth of the places each, in
     *  Semplice; "r": every thirtieth in Realistica; "riva", "rivas": the real bridges by day (in Semplice at sunset and at night too).
     *  "-3" after it: only the fourth lot of them (the emulator's memory doesn't last for more: the script starts the game again for each) */
    private fun canals(name: String): List<Step> { val part = name.substringBefore('-'); val lot = name.substringAfter('-', "").toIntOrNull(); val l = ArrayList<Step>(); var at = 0L; var n = 0; val W = com.blazebaal.venice.live.Weather
        val all = canalViews?.invoke() ?: emptyList(); val simple = part != "r" && part != "riva"; val riva = part.startsWith("riva")
        val some = if (riva) all.filter { it[0] in REAL } else if (part == "r") all.filterIndexed { i, _ -> i % 30 == 0 } else all.filterIndexed { i, _ -> i % 13 == part.first() - 'a' }
        val size = if (simple) (if (riva) 8 else 14) else 6; val mine = if (lot == null) some else some.drop(lot * size).take(size); if (mine.isEmpty()) return listOf(Step("canali-vuoto", 5f) { true })
        fun look() { if (Settings.simple != simple) Settings.applyMode(simple); Settings.reflections = true }
        l += Step("canali-pronti", 120f, { Settings.character = Look("rb_m01").encode(); Settings.damage = false; Settings.applyMode(simple); Settings.tutorial = false; Settings.online = false; Controls.screen = Screen.NONE; Bench.skip = hashSetOf("hud"); GameState.hourOverride = 11f; W.override = 1; helm(0f, 0f) }) { look(); frames > 25 && t > 3f && !GameState.loading }
        for (h in if (riva && simple) listOf(11f, 17.2f, 21f) else listOf(11f)) for (v in mine) { val e = FloatArray(6) { v[it + 2].toFloat() }
            // (your boat waits behind the camera, so that it is never in the picture)
            l += Step("canali-${v[0]}-${h.toInt()}", 80f, { look(); n = 0; GameState.hourOverride = h; val a = atan2(e[4] - e[1], e[3] - e[0]); val w = water(e[0] - cos(a) * 14f, e[1] - sin(a) * 14f); go(w[0], w[1], a); com.blazebaal.venice.core.FuelBoats.view = e }) {
                if (n == 0 && (t > 7f && frames > 60 && GameState.tilesLoaded >= GameState.tilesWanted && !GameState.loading || t > 60f)) { n = 1; at = System.nanoTime(); shot("canali-$part-${v[0]}-${h.toInt()}") }; n == 1 && System.nanoTime() - at > 1_400_000_000L } }
        l += Step("canali-fine", 10f, { Bench.skip = HashSet(); com.blazebaal.venice.core.FuelBoats.view = null }) { frames > 3 }; return l }
    /** the lines of assets/selftest/canali.txt, set by the renderer */
    @Volatile var canalViews: (() -> List<List<String>>)? = null
    private val REAL = setOf("p361", "p332", "p331", "p411", "p381", "p388", "p029", "p115", "p066", "p061", "p376", "p424", "p432", "p815", "p836", "p900", "p901")
    /** rain: a quay by the Rialto and a narrow canal, at 15:00 and at 22:00, dry, in light and in heavy rain and half dry again, always from the same place;
     *  the sky and the fog for their bands; then two films, a boat going slowly in heavy rain at night, and one going under a bridge */
    private fun rain(simple: Boolean): List<Step> { val l = ArrayList<Step>(); var n = 0; var at = 0L; val W = com.blazebaal.venice.live.Weather; val tag = if (simple) "s" else "r"
        class Cam(val n: String, val bx: Float, val by: Float, val bh: Float, vararg val eye: Float); class Sky(val n: String, val wx: Int, val rain: Float, val wet: Float)
        val cams = listOf(Cam("riva", -286f, 404f, 0.72f, -299.5f, 407f, 2.7f, -284f, 425f, 1.0f), Cam("rio", -773f, 301f, 1.75f, -769f, 291f, 2.3f, -779f, 330f, 1.4f))
        val skies = listOf(Sky("asciutto", 2, Float.NaN, 0f), Sky("leggera", 3, 0.3f, 0.75f), Sky("forte", 4, 1f, 1f), Sky("mezzo", 2, Float.NaN, 0.45f))
        // (the harness puts its own mode back once the game has booted: Bench.applyMode)
        fun look() { if (Settings.simple != simple) Settings.applyMode(simple); Settings.reflections = true }
        fun hush() { W.temperature = 8f; W.override = 0; W.rainTest = Float.NaN }
        l += Step("pioggia-pronti", 120f, { Settings.character = Look("rb_m01").encode(); Settings.damage = false; Settings.applyMode(simple); Settings.reflections = true; Settings.tutorial = false; Settings.online = false; Controls.screen = Screen.NONE; Controls.lightsOn = false; Bench.skip = hashSetOf("hud"); Bench.scaleLock = 1f; helm(0f, 0f) }) { look(); t > 4f && frames > 25 && !GameState.loading }
        for (c in cams) { l += Step("pioggia-${c.n}-arrivo", 200f, { look(); val w = water(c.bx, c.by); go(w[0], w[1], c.bh); GameState.hourOverride = 15f; W.override = 2; com.blazebaal.venice.core.FuelBoats.view = c.eye }) { t > 6f && frames > 40 && GameState.tilesLoaded >= GameState.tilesWanted && !GameState.loading || t > 90f }
            for (h in listOf(15f, 22f)) for (s in skies) l += Step("pioggia-${c.n}-${h.toInt()}-${s.n}", 200f, { n = 0; at = System.nanoTime(); GameState.hourOverride = h; W.override = s.wx; W.rainTest = s.rain; wetTest = s.wet }) {
                if (n == 0 && frames > 16 && System.nanoTime() - at > 4_000_000_000L) { n = 1; at = System.nanoTime(); if (Settings.simple != simple) problem("the wrong look"); shot("pioggia-$tag-${c.n}-${h.toInt()}-${s.n}") }; n == 1 && System.nanoTime() - at > 2_500_000_000L } }
        // the sky of a rainy night, and the fog by day: the log's pictures of these get their contrast raised (workflow)
        for ((q, h) in listOf("notte" to 22f, "nebbia" to 9f)) l += Step("pioggia-cielo-$q", 200f, { n = 0; at = System.nanoTime(); GameState.hourOverride = h; W.override = if (h > 20f) 3 else 5; W.rainTest = 0f; wetTest = 0f; com.blazebaal.venice.core.FuelBoats.view = floatArrayOf(700f, -420f, 9f, 730f, -450f, 21f) }) {
            if (n == 0 && frames > 16 && System.nanoTime() - at > 5_000_000_000L) { n = 1; at = System.nanoTime(); shot("pioggia-$tag-cielo-$q") }; n == 1 && System.nanoTime() - at > 2_500_000_000L }
        // the films, twelve pictures a second of the world's own time
        fun film(name: String, ms: Float, count: Int, cam: Int, vararg way: Float) { val r = com.blazebaal.venice.core.BenchPlan.Rail(*way); val p = FloatArray(3); l += Step("pioggia-film-$name", 1e9f, { look(); n = 0; at = System.nanoTime(); com.blazebaal.venice.core.FuelBoats.view = null; Controls.cameraMode = cam; GameState.hourOverride = 22f; W.override = 4; W.rainTest = 1f; wetTest = 1f; Controls.lightsOn = true; r.pose(0f, p); go(p[0], p[1], p[2]); railSpeed = ms; rail = p }) {
            if (n == 0) { if (System.nanoTime() - at > 9_000_000_000L && frames > 40 && GameState.tilesLoaded >= GameState.tilesWanted || System.nanoTime() - at > 60_000_000_000L) { filmDt = 1f / 12f; n = 1; at = System.nanoTime() } }
            else if (System.nanoTime() - at > (if (n % 2 == 1) 700_000_000L else 1_900_000_000L)) { at = System.nanoTime(); if (n % 2 == 0) shot("pioggia-$tag-$name-%03d".format(n / 2)) else { r.pose((n / 2 + 1) * ms / 12f, p); filmGo = true }; n++ }
            if (n > count * 2) { filmDt = Float.NaN; rail = null; true } else false } }
        film("lenta", 2.2f, 72, 0, -330f, 364f, -560f, 260f, -700f, 197f); film("ponte", 3.0f, 108, 0, -773f, 301f, -777f, 314f, -779f, 330f, -791f, 381f)
        l += Step("pioggia-fine", 10f, { hush(); wetTest = Float.NaN; Bench.skip = HashSet(); Bench.scaleLock = Float.NaN; com.blazebaal.venice.core.FuelBoats.view = null }) { frames > 3 }; return l }
    @Volatile var townSeen: () -> String = { "" }
    private fun lifecycle(pages: Boolean = false): List<Step> {
        val l = ArrayList<Step>(); val V = com.blazebaal.venice.jobs.StationVisit
        fun away(n: String, how: String) { var r0 = 0; var back = 0; var from = 0L
            l += Step("vita-$n-$how", 200f, { Controls.screen = Screen.NONE; r0 = resumes; back = 0; dropGl = how == "perso"; renew = how == "nuovo"; from = System.nanoTime(); Log.i(TAG, "LIFE $how") }) {
                if (resumes > r0) { if (Controls.screen == Screen.PAUSE) Controls.screen = Screen.NONE; back++ } else if (System.nanoTime() - from > 120_000_000_000L) { problem("never came back"); return@Step true }
                if (back == 59 && how == "nuovo" && n != "vuoto") { Runtime.getRuntime().gc(); Log.i(TAG, "HEAP $n") }
                if (back == 60) { dropGl = false; val s = com.blazebaal.venice.MemTrack.snapshot(); Log.i(TAG, "TOP LIFE: $n $how | $s | threads ${Thread.activeCount()}: ${count("npc-runner")} runner, ${count("tile-builder")} builders"); if (count("npc-runner") > 1) problem("${count("npc-runner")} cities are running") }
                back > 60 } }
        l += Step("vita-pronti", 120f, { Settings.character = Look("rb_m01").encode(); Settings.damage = false; Controls.screen = Screen.NONE; com.blazebaal.venice.live.Weather.override = 1; GameState.hourOverride = 11f; helm(0.4f, 0f) }) { frames > 40 && t > 5f }
        val ways = listOf("via", "perso", "nuovo")
        // the same quiet page closed and opened again: the memory must not climb (render/CleanContext)
        if (pages) { for (h in listOf("nuovo", "via", "nuovo", "via", "nuovo", "via", "perso", "via", "perso", "via", "nuovo")) { away("vuoto", h); l += Step("vita-vuoto-poi", 60f) { t > 6f } }; return l }
        for (h in ways) away("guida", h)
        l += Step("vita-dentro", 240f, { Controls.menuContext = false; helm(0f, 0f); if (!V.enter(com.blazebaal.venice.core.Station.HQ)) problem("cannot go in: ${V.mayEnter()}") }) { V.inside && frames > 60 }
        away("stazione", "via"); away("stazione", "perso")
        l += Step("vita-fuori", 90f, { if (V.on) V.tapExit = true }) { !V.on && t > 4f }
        for (id in listOf("polizia", "merci")) { l += Step("vita-$id", 180f, { GameState.jobRequest = id }) { com.blazebaal.venice.jobs.JobBook.active == id && GameState.black < 0.1f && t > 15f }; for (h in ways) away(id, h) }
        l += Step("vita-fine-turno", 60f, { GameState.jobRequest = "-" }) { t > 8f }
        l += Step("vita-rete", 120f, { com.blazebaal.venice.core.net.Online.room = "p-v" + java.lang.Long.toString(System.nanoTime() % 60466176L, 36).padStart(5, '0'); Settings.online = true }) { com.blazebaal.venice.core.net.Online.players > 0 && t > 8f }
        for (h in ways) { away("rete", h); l += Step("vita-rete-$h-di-nuovo", 120f) { com.blazebaal.venice.core.net.Online.players > 0 && t > 5f } }
        l += Step("vita-fine", 20f, { Settings.online = false; go(SPAWN_X, SPAWN_Y, 0.7f) }) { t > 8f }
        return l
    }
    private fun count(name: String): Int { val a = arrayOfNulls<Thread>(Thread.activeCount() + 40); val n = Thread.enumerate(a); return (0 until n).count { a[it]?.name == name && a[it]?.isAlive == true } }
    /** the control rooms' walls and the city's cameras on them: by day, by night, one alone, two players in view and one behind the houses */
    private fun cameras(): List<Step> {
        val V = com.blazebaal.venice.jobs.StationVisit; val C = com.blazebaal.venice.render.CityCams; val S = com.blazebaal.venice.core.Station; val l = ArrayList<Step>(); var n = 0; var at0 = 0f; var t1 = 0L; var k0 = 0
        fun player(cam: Int, d: Float, side: Float, id: Int): Pair<Int, FloatArray> { val c = C.ALL[cam]; val a = c.yaw + side; return id to FloatArray(10).also { it[0] = c.x + cos(a) * d; it[1] = c.y + sin(a) * d; it[2] = 0.1f; it[3] = c.yaw + 1.2f; it[6] = 6f } }
        fun page(tag: String, hour: Float, cam: Int) { l += Step(tag, 90f, { GameState.hourOverride = hour; at0 = 0f; n = 0; V.wall = 1; V.card = com.blazebaal.venice.jobs.StationVisit.Card.SCREEN; C.pick = cam }) { if (n == 0 && t > 4f && frames > 60) { n = 1; at0 = t; shot(tag); Log.i(TAG, "cameras: ${C.taken} pictures, ${"%.1f".format(C.costMs)} ms each, waiting x${"%.1f".format(C.late)}") }; n == 1 && t - at0 > 1.5f } }
        for ((i, q) in listOf(floatArrayOf(18.2f, 4.45f, 0f), floatArrayOf(12.2f, 7.45f, PI.toFloat())).withIndex()) {
            val s = if (i == 0) S.HQ else S.SAN_MARCO; val id = if (i == 0) "hq" else "sl"
            l += Step("camere-$id-dentro", 240f, { Controls.menuContext = false; Controls.screen = Screen.NONE; n = 0; at0 = 0f; GameState.hourOverride = 11f; C.fake = listOf(player(0, 45f, 0.05f, 1), player(0, 70f, -0.12f, 2), player(0, 120f, 0.9f, 3), player(2, 60f, 0f, 4)); if (!V.enter(s, q[0], q[1], q[2])) problem("cannot go in: ${V.mayEnter()}") }) {
                if (V.inside && at0 == 0f) { at0 = t; t1 = System.nanoTime(); k0 = C.taken }
                if (at0 > 0f && n == 0 && System.nanoTime() - t1 > 45_000_000_000L) { n = 1; at0 = t; shot("camere-$id-dentro"); if (C.taken - k0 < 6) problem("the cameras took only ${C.taken - k0} pictures") }; n == 1 && t - at0 > 1.5f }
            l += Step("camere-$id-notte", 60f, { n = 0; GameState.hourOverride = 22.5f; at0 = 0f }) { if (n == 0 && t > 8f && frames > 60) { n = 1; at0 = t; shot("camere-$id-notte") }; n == 1 && t - at0 > 1.5f }
            if (i == 0) { page("camere-parete", 11f, -1); for (c in 0..5) page("camere-${c + 1}", 11f, c); l += Step("camere-asciutto", 5f, { com.blazebaal.venice.live.Weather.override = 1 }) { t > 1f }; page("camere-notte", 22.5f, 0); l += Step("camere-zoom-on", 5f, { C.pick = 0; C.follow = 1; C.zoom(0, 2.6f) }) { t > 1f }; page("camere-zoom", 22.5f, 0); l += Step("camere-zoom-off", 5f, { C.follow = -1; C.zoom(0, 0.1f); C.aim[0][0] = 0f; C.aim[0][1] = 0f }) { t > 1f }; page("camere-notte-parete", 22.5f, -1); page("camere-tramonto", 18.4f, 2)
                l += Step("camere-nebbia-on", 5f, { com.blazebaal.venice.live.Weather.override = 5 }) { t > 1f }; page("camere-nebbia", 11f, 2); page("camere-nebbia-notte", 22.5f, 0); l += Step("camere-pioggia-on", 5f, { com.blazebaal.venice.live.Weather.override = 3 }) { t > 1f }; page("camere-pioggia", 22.5f, 1); l += Step("camere-sereno", 5f, { com.blazebaal.venice.live.Weather.override = 1 }) { t > 1f }
                l += Step("mappa-grande", 60f, { GameState.hourOverride = 11f; n = 0; at0 = 0f; C.pick = -1; V.wall = 0; V.card = com.blazebaal.venice.jobs.StationVisit.Card.SCREEN
                    val w = com.blazebaal.venice.jobs.StationWatch; com.blazebaal.venice.core.Others.join(object : com.blazebaal.venice.core.Others.Link { override val me = 1; override val here = setOf(1, 2, 3, 4, 5); override fun send(topic: String, data: ByteArray) {}; override fun keep(topic: String, data: ByteArray?) {} })
                    for ((i, q) in com.blazebaal.venice.core.Doing.What.values().filter { it.ordinal in listOf(1, 2, 4, 5) }.withIndex()) com.blazebaal.venice.core.Others.hear(i + 2, "who", com.blazebaal.venice.core.Doing(q, hot = i == 0).pack(), true); w.test = true
                    w.names = mapOf(2 to "Alvise", 3 to "Nina", 4 to "Marco", 5 to "Giulia"); w.sailing = listOf(floatArrayOf(Float.fromBits(2), -300f, 380f, 0.7f, 12f), floatArrayOf(Float.fromBits(3), 500f, -500f, 2f, 6f), floatArrayOf(Float.fromBits(4), 1900f, 1200f, -1f, 0f)); w.indoor = listOf(com.blazebaal.venice.jobs.StationWatch.Indoor(5, 409f, 330f, "Commissariato San Marco")); V.picked = "PLAYER3" }) { if (n == 0 && t > 3f && frames > 40) { n = 1; at0 = t; shot("mappa-grande") }; n == 1 && t - at0 > 1.5f } }
            l += Step("camere-$id-fuori", 60f, { C.pick = -1; V.card = com.blazebaal.venice.jobs.StationVisit.Card.NONE; V.tapExit = true }) { !V.on && t > 4f }
        }
        return l
    }
    /** another player, inside this very phone, over the real server: his own link, his own post */
    private class Bot(val name: String, room: String) {
        val post = com.blazebaal.venice.core.net.Post(); val net = com.blazebaal.venice.core.net.NetSession(com.blazebaal.venice.online.Lobby.wsUrl(room), name, 0, post).also { it.start() }; val me get() = post.me; val heard = ArrayList<String>(); var carded = false; var where = ""
        init { post.on("b!ev") { m -> heard.add(String(m.data)) } }
        fun hex() = com.blazebaal.venice.core.net.Post.hex(me)
        fun keep(topic: String, d: ByteArray) = post.set("b/$topic/${hex()}", d, ttl = 3); fun tell(topic: String, d: ByteArray) = post.event("b!$topic", d)
        fun frame() { if (net.online && !carded) { carded = true; post.set(com.blazebaal.venice.core.net.Card.topic(me), com.blazebaal.venice.core.net.Card(me, net.myId, name, com.blazebaal.venice.core.net.Role.OFFICER).write(), ttl = 3); keep("who", com.blazebaal.venice.core.Doing(com.blazebaal.venice.core.Doing.What.POLICE, station = where).pack()) }; ; post.pump() }
        fun stop() { net.stop() }
    }
    /** three players on the real server: what one does at an event the others have, one leaves and his event goes on, three in one station and one seat for one */
    /** away from the berth where the shift begins: true, you are */
    private fun cast(): Boolean { val s = com.blazebaal.venice.jobs.StationRun; if (s.dock == com.blazebaal.venice.jobs.StationRun.Dock.TIED) Controls.lever = 0.3f; val go = s.dock == com.blazebaal.venice.jobs.StationRun.Dock.OFF; if (go) helm(0f, 0f); return go }
    private fun together(): List<Step> {
        val V = com.blazebaal.venice.jobs.StationVisit; val R = com.blazebaal.venice.jobs.SceneRun; val M = com.blazebaal.venice.core.StationMates; val l = ArrayList<Step>(); var a: Bot? = null; var b: Bot? = null; var n = 0; var at0 = 0f; val room = "p-t" + java.lang.Long.toString(System.nanoTime() % 60466176L, 36).padStart(5, '0'); var q: com.blazebaal.venice.jobs.SceneRun.Entry? = null; var theirs = ""
        fun bots() { a?.frame(); b?.frame() }
        l += Step("insieme-stanza", 120f, { Controls.cameraMode = 0; helm(0f, 0f); com.blazebaal.venice.live.Weather.override = 1; GameState.hourOverride = 11f; com.blazebaal.venice.core.net.Online.room = room; Settings.online = true; a = Bot("Alvise", room); b = Bot("Nina", room); GameState.jobRequest = "polizia" }) { bots(); if (t > 110f) problem("not together: me ${com.blazebaal.venice.core.Others.me}, ${com.blazebaal.venice.core.Others.link.here.size} here, ${a!!.net.status}, ${b!!.net.status}"); t > 10f && com.blazebaal.venice.core.Others.link.here.size >= 3 && com.blazebaal.venice.jobs.PoliceRun.radio != null && R.officers() == 3 && cast() }
        // one of yours: they see it, one of them does something about it
        l += Step("insieme-evento", 120f, { n = 0; q = R.test(com.blazebaal.venice.core.SceneKind.PICKPOCKET, boat); if (q == null) problem("no event") else { val e = q!!.e.at; go(e.cx, e.cy, atan2(e.nx, -e.ny)) } }) { bots(); val e = q!!.e
            if (n == 0 && t > 4f) { val s = a!!.post.under("b/evs/").map { String(it.data) }; if (s.any { it.contains(e.id) }) { n = 1; a!!.tell("ev", "${e.id}\u001ftake:${a!!.me}".toByteArray()); a!!.tell("ev", "${e.id}\u001ftalk:1".toByteArray()); b!!.tell("ev", "${e.id}\u001flook".toByteArray()) } }
            if (n == 1 && e.did("talk:1") && e.did("look") && a!!.me in q!!.on) { n = 2; at0 = t }; if (n == 2 && R.offer) { n = 3; R.tap = "open" }; if (n == 3 && R.open && t - at0 > 5f) { n = 4; at0 = t; R.tap = "talk:0" }; if (n == 4 && t - at0 > 2f && a!!.heard.any { it == "${e.id}\u001ftalk:0" } && b!!.heard.any { it.endsWith("talk:0") }) { n = 5; at0 = t; shot("insieme-evento"); R.tap = "drop" }
            if (t > 115f) problem("the event is not shared: step $n, ${e.log}, ${a!!.heard.size} heard"); n == 5 && t - at0 > 1.5f }
        // one of theirs: you have it, he goes, it is still there and ends
        l += Step("insieme-suo", 120f, { n = 0; val e = R.make(boat); if (e == null) problem("no event") else { theirs = e.id; a!!.keep("evs", e.pack()) } }) { bots(); val e = R.all.firstOrNull { it.e.id == theirs }
            if (n == 0 && e != null) { n = 1; at0 = t; if (e.owner != a!!.me) problem("whose is it: ${e.owner}"); a!!.stop() }; if (n == 1 && t - at0 > 12f) { n = 2; at0 = t; if (e == null) problem("his event went with him") else if (e.owner == a!!.me) problem("nobody took it over"); a = null }; if (t > 115f) problem("his event never came: ${R.all.size}"); n == 2 && t - at0 > 1f }
        // all in one station
        l += Step("insieme-stazione", 240f, { n = 0; at0 = 0f; a = Bot("Alvise", room); a!!.where = com.blazebaal.venice.core.Station.HQ.id; b!!.where = a!!.where; b!!.carded = false; if (!V.enter(com.blazebaal.venice.core.Station.HQ, 18.2f, 4.45f, 0f)) problem("cannot go in: ${V.mayEnter()}") }) { bots(); val y = V.you
            if (V.inside && at0 == 0f) at0 = t; if (at0 > 0f && n < 3) { val u = t - at0; val w = 0.6f * sin(u * 0.8f); a!!.post.cast("b!st", M.pack(0, com.blazebaal.venice.core.StationMates.Now(18.2f + 1.7f, 4.45f - 0.6f + w, 3.1f, 0f, -1, if (u > 12f) 1 else -1, if (u > 12f) 3 else 1, false))); b!!.post.cast("b!st", M.pack(0, com.blazebaal.venice.core.StationMates.Now(18.2f + 1.9f, 4.45f + 0.8f, 2.9f, 0f, -1, -1, 1, true))) }
            if (n == 0 && at0 > 0f && t - at0 > 13.5f && frames > 60) { n = 1; at0 = t - 13.5f; if (V.mates.all.size != 2) problem("${V.mates.all.size} of 2 are in here"); shot("insieme-stazione") }; if (n == 1 && t - at0 > 15f) { n = 3; at0 = t }; if (t > 230f && n == 0) problem("never in"); n == 3 && t - at0 > 8f && (V.mates.all.isEmpty().also { if (!it) problem("they are gone and still seen") }) || t > 235f }
        l += Step("insieme-fuori", 60f, { a?.stop(); b?.stop(); Settings.online = false; V.tapExit = true }) { !V.on && t > 4f }
        return l
    }
    /** the races: the page, the mark, a lobby with five others (real links to a room on the machine that films), the grid, the start, the way, the finish; then an illegal one by night */
    private fun races(): List<Step> {
        val R = com.blazebaal.venice.jobs.RaceRun; val O = com.blazebaal.venice.core.net.Online; val L = com.blazebaal.venice.online.Lobby; val l = ArrayList<Step>(); var bots: List<com.blazebaal.venice.core.RaceBot> = emptyList(); val room = "p-gareaa"; var n = 0; var at0 = 0f; var ns = 0L; val names = listOf("Alvise", "Nina", "Marco", "Giulia", "Tommaso"); val hulls = listOf("adriatic", "shadow", "montauk", "topa", "albatro")
        val o = FloatArray(3)
        fun run() { val q = System.nanoTime(); val dt = ((q - ns) / 1e9f).coerceIn(0f, 0.4f); ns = q; bots.forEach { it.frame(dt) } }
        /** our boat along the course at a steady pace: the emulator is too slow to be steered */
        fun ride(pace: Float) { val v = R.view; val r = v.race?.route ?: return; val m = v.me ?: return; val u = -v.toGo; if (v.step != RS.RACE || u < 0f || m.slot < 0) return; val g = r.grid[m.slot]; val a = r.start; val d0 = (g[0] - a[0]) * cos(a[2]) + (g[1] - a[1]) * sin(a[2]); val side = (-(g[0] - a[0]) * sin(a[2]) + (g[1] - a[1]) * cos(a[2])).coerceIn(-6f, 6f); val d = d0 + pace * max(0f, u - 1.2f)
            if (d < 0f) { o[0] = a[0] + cos(a[2]) * d; o[1] = a[1] + sin(a[2]) * d; o[2] = a[2] } else r.point(min(d, r.length + (if (r.loop) 30f else 0f)), o); boat.x = o[0] - sin(o[2]) * side; boat.y = o[1] + cos(o[2]) * side; boat.heading = o[2]; boat.surge = pace; Controls.lever = 0.6f }
        val F = com.blazebaal.venice.jobs.RaceRun.Film.values().associateBy { it.name }; val hall = "g-provaaaa"; var x0 = 0f; var y0 = 0f
        l += Step("gare-pronti", 120f, { Settings.character = Look("rb_m01").encode(); Settings.nameChosen = true; Settings.playerName = "Io"; Settings.tutorial = false; Settings.damage = true; Settings.friendCode = "ABC234"; Controls.menuContext = false; Controls.screen = Screen.NONE; Controls.cameraMode = 0; helm(0f, 0f); com.blazebaal.venice.live.Weather.override = 1; GameState.hourOverride = 15f; L.test = "ws://10.0.2.2:8787"; O.room = ""; Settings.online = false; com.blazebaal.venice.jobs.Jobs.credit(3000f); com.blazebaal.venice.core.Fuel.setLitres(com.blazebaal.venice.core.BoatGarage.active, 60f)
            bots = names.indices.map { com.blazebaal.venice.core.RaceBot(names[it], L.wsUrl(hall), "%016x".format(0x1111111111111111L * (it + 1)), hulls[it], 19f + it * 1.1f, room = hall) } }) { run(); if (t > 110f) problem("no referee: ${bots.map { it.net.status }}"); bots.all { it.ready } && frames > 25 }
        l += Step("gare-menu", 90f, { n = 0; x0 = boat.x; y0 = boat.y; bots[1].client.create("bacino", true, false); Controls.screen = Screen.RACE }) { run(); if (n == 0 && t > 12f && frames > 30 && R.open.isNotEmpty()) { n = 1; at0 = t; shot("gare-menu") }; if (t > 80f) { problem("no open race in the list: up ${R.serverUp}"); n = 1; at0 = 0f }; n == 1 && t - at0 > 2f }
        l += Step("gare-percorso", 90f, { n = 0; com.blazebaal.venice.ui.HudView.raceOpen = "gransanmarco"; Controls.screen = Screen.NONE }) { run(); if (n == 0 && frames > 3) { n = 1; Controls.screen = Screen.RACE }; if (n == 1 && t > 9f && frames > 30) { n = 2; at0 = t; shot("gare-percorso") }; n == 2 && t - at0 > 1.5f }
        l += Step("gare-anteprima", 420f, { n = 0; at0 = 0f; R.preview("gransanmarco") }) { run(); if (R.film == F["PREVIEW"] && R.veil < 0.03f && t - at0 > 4.5f && n < 12) { n++; at0 = t; shot("gare-anteprima-$n") }; if (t > 400f) problem("the preview never ends"); n >= 4 && Controls.screen == Screen.RACE && !R.going }
        l += Step("gare-entra", 90f, { n = 0; val q = R.open.firstOrNull { it.lobby }; if (q == null) problem("nothing to join") else R.join(q) }) { run(); if (n == 0 && t > 0.5f && R.veil > 0.4f) n = 1; if (t > 80f) problem("not in: ${R.place} ${R.view.step} ${O.status}"); R.view.step == RS.LOBBY }
        l += Step("gare-attesa", 120f, { n = 0; val id = R.view.race?.id ?: ""; for (i in listOf(0, 2, 3, 4)) bots[i].client.join(id); bots[0].client.ready(true); bots[3].client.ready(true) }) { run(); if (n == 0 && t > 14f && (R.view.race?.men?.size ?: 0) == 6 && frames > 25 && R.cityReady) { n = 1; at0 = t; shot("gare-attesa") }; if (t > 100f) problem("${R.view.race?.men?.size} of 6 are in, city ${R.cityReady}"); n == 1 && t - at0 > 1.5f }
        fun line(name: String, secs: Float, begin: () -> Unit) = Step(name, secs, { n = 0; at0 = 0f; Controls.lever = 0f; Controls.engineOn = true; begin() }) { run(); val v = R.view; if (R.film == F["LINE"] && R.veil < 0.05f && v.step == RS.COUNT && R.gas == null && v.toGo > 4f && t - at0 > 1.1f && n < 11) { n++; at0 = t; shot("$name-linea-$n") }
            if (R.gas != null && n < 50) { n = 50; at0 = t; shot("$name-gas"); val g = v.race?.route?.grid?.getOrNull(v.me?.slot ?: 0); if (g == null || hypot(boat.x - g[0], boat.y - g[1]) > 4f) problem("not on the line") }; if (n == 50 && t - at0 > 1.6f) { n = 51; Controls.lever = 1f }; if (n == 51 && v.toGo < 2.7f) { n = 52; shot("$name-tre") }; if (t > secs - 8f) problem("no start: ${v.step} ${v.toGo} ${R.film} ${R.gas} lever ${Controls.lever}"); if (v.step == RS.RACE) ride(22f); n == 52 && v.step == RS.RACE && v.toGo < -0.3f }
        l += line("gare", 180f) { bots.forEach { it.client.ready(true) }; R.ready(true) }
        l += Step("gare-corsa", 240f, { n = 0; at0 = 0f; shot("gare-via") }) { run(); ride(22f); val v = R.view; val d = v.me?.done ?: 0; val u = -v.toGo; val gd = v.gate?.let { hypot(it[0] - boat.x, it[1] - boat.y) } ?: 999f; if (n == 0 && u > 5f && gd < 120f) { n = 1; shot("gare-porta-lontana") }; if (n == 1 && gd < 38f) { n = 2; shot("gare-porta-vicina") }; if (n == 2 && d >= 1) { n = 3; shot("gare-porta-presa") }; if (n == 3 && u > 24f) { n = 4; Controls.cameraMode = 2 }; if (n == 4 && u > 29f && gd < 90f) { n = 5; shot("gare-dal-volante"); Controls.cameraMode = 0 }; val r = v.race?.route
            if (n == 5 && r != null && d >= r.total - 1 && gd < 75f) { n = 6; shot("gare-traguardo") }; if (R.film == F["HOME"] && t - at0 > 0.9f && n < 20) { n++; at0 = t; shot("gare-arrivo-${n - 6}") }; if (u > 200f) problem("not home after ${u.toInt()} s: gate $d of ${r?.total}, ${v.me?.out}"); R.film == F["PAGE"] || u > 200f }
        l += Step("gare-risultati", 90f, { n = 0; if (abs(boat.surge) > 0.5f || Controls.lever != 0f) problem("the boat isn't stopped: ${boat.surge} ${Controls.lever}") }) { run(); if (n == 0 && Controls.screen == Screen.RACE && R.result != null && t > 6f && frames > 20) { n = 1; at0 = t; shot("gare-risultati"); val z = R.result; if (z == null || z.place < 1) problem("no place: ${z?.place}") }; if (t > 80f) problem("no results: ${Controls.screen} ${R.result?.place}"); n == 1 && t - at0 > 2f }
        l += Step("gare-ancora", 90f, { n = 0; R.again() }) { run(); if (n == 0 && R.view.step == RS.LOBBY && t > 5f) { n = 1; at0 = t; shot("gare-ancora") }; if (t > 80f) problem("no new lobby: ${R.view.step}"); n == 1 && t - at0 > 1.5f }
        l += Step("gare-ritorno", 120f, { n = 0; R.leave() }) { run(); if (n == 0 && R.veil in 0.2f..0.95f) { n = 1; shot("gare-ritorno-cielo") }; if (t > 110f) problem("not back: ${R.place} ${R.film}"); if (R.place == null && !R.going && R.veil < 0.01f && n < 2) { n = 2; at0 = t; shot("gare-ritorno"); if (hypot(boat.x - x0, boat.y - y0) > 25f) problem("back in another place: ${hypot(boat.x - x0, boat.y - y0)} m off") }; n == 2 && t - at0 > 1f }
        // somebody else's race, looked at
        l += Step("gare-guarda", 240f, { n = 0; at0 = 0f; bots[1].client.leave(); bots.forEach { it.client.leave() }; }) { run(); if (n == 0 && t > 2f) { n = 1; bots[0].client.create("bacino", false, false) }; if (n == 1 && t > 4f) { n = 2; val id = bots[0].client.mine; for (i in 1..4) bots[i].client.join(id) }; if (n == 2 && t > 6f && bots.all { it.client.mine.isNotEmpty() }) { n = 3; bots.forEach { it.client.ready(true) } }; if (n in 1..3) R.look()
            if (n == 3) R.open.firstOrNull { !it.lobby }?.let { n = 4; R.watch(it) }; if (n == 4 && t > 60f && R.place == null && !R.going) n = 3; if (n == 4 && R.film == F["WATCH"] && !R.going && R.view.list.any { it.running } && R.watched.isNotEmpty()) { n = 5; at0 = t }; if (n in 5..7 && t - at0 > 6f) { shot("gare-guarda-${n - 4}"); at0 = t; n++; if (n < 8) R.way = com.blazebaal.venice.core.RaceEye.Way.values()[n - 5] else { R.leave() } }; if (t > 230f) problem("nothing to watch: $n ${R.film} ${R.open.size}, ${R.view.list.map { it.id + (if (it.running) "+" else if (it.over) "x" else "-") }}, '${R.watched}', ${R.place} ${O.status}, ${bots.map { it.client.mine }}"); n == 8 && R.place == null && !R.going }
        // the great events, against the computer
        for ((id, tag) in listOf("gransanmarco" to "gare-evento", "redentore" to "gare-redentore")) { l += line(tag, 420f) { bots.forEach { it.drop() }; bots = emptyList(); Controls.screen = Screen.NONE; R.practice(id, 5) }
            l += Step("$tag-corsa", 300f, { n = 0; at0 = 0f }) { ride(24f); val u = -R.view.toGo; if (n == 0 && u > 4f) { n = 1; shot("$tag-corsa-1") }; if (n == 1 && u > 9f) { n = 2; shot("$tag-corsa-2"); R.tv = true }; if (n == 2 && u > 13f) { n = 3; shot("$tag-tv"); R.tv = false }; if (n == 3 && u > 18f) { n = 4; shot("$tag-corsa-3") }; if (n == 4 && u > 24f) { n = 5; shot("$tag-corsa-4") }; if (t > 290f) problem("$tag stops at $u"); n == 5 }
            // the public, close by
            val folk = if (id == "redentore") floatArrayOf(-1221f, -450.4f, 1.2f, -2.2f) else floatArrayOf(-5.6f, -120.6f, 1.2f, -1.0f)
            l += Step("$tag-gente", 90f, { n = 0; at0 = 0f; go(folk[0] + 40f * cos(folk[3]), folk[1] + 40f * sin(folk[3]), folk[3] + 1.57f); R.testEye = floatArrayOf(folk[0] + 9f * cos(folk[3] + 0.35f), folk[1] + 9f * sin(folk[3] + 0.35f), folk[2] + 2.2f, folk[0], folk[1], folk[2] + 1.0f, 55f, 1f) }) { helm(0f, 0f); if (t > 14f && t - at0 > 0.8f && n < 5) { n++; at0 = t; shot("$tag-gente-$n") }; if (n == 5) R.testEye = null; n == 5 && t - at0 > 0.6f }
            l += Step("$tag-fine", 120f, { n = 0; at0 = 0f; com.blazebaal.venice.ui.RaceHud.press = true }) { ride(8f); if (n == 0 && t > 0.22f) { n = 1; shot("$tag-abbandona") }; if (n == 1 && t > 0.55f) { n = 2; if (R.place == null || R.going) problem("left after one touch"); com.blazebaal.venice.ui.RaceHud.press = true }; if (t > 110f) problem("not back: $n ${R.place} ${R.film}"); n == 2 && t > 4f && R.place == null && !R.going } }
        l += Step("gare-notte", 240f, { n = 0; Controls.screen = Screen.NONE; GameState.hourOverride = 23f; at0 = 0f }) { if (n == 0 && t > 4f && DayNight() > 0.6f) { n = 1; R.practice("nottevignole") }; val v = R.view; if (R.gas != null) Controls.lever = 1f; if (n == 1 && v.step == RS.RACE) { ride(18f); if (v.toGo < -8f) { n = 3; at0 = t; shot("gare-notte-corsa") } }; if (t > 230f) problem("no night race: $n ${v.step}"); n == 3 && t - at0 > 1f }
        l += Step("gare-fine", 90f, { R.leave(); Settings.online = false; O.room = ""; GameState.hourOverride = 15f }) { R.view.step == RS.NONE && R.place == null && t > 3f }
        return l
    }
    /** a picture of every course from the air, for its card (tools/race/cards.py cuts them) */
    private fun raceCards(): List<Step> { val R = com.blazebaal.venice.jobs.RaceRun; var n = 0; var at0 = 0f; val l = ArrayList<Step>(); l += Step("foto-pronti", 60f, { Settings.character = Look("rb_m01").encode(); Settings.nameChosen = true; Settings.tutorial = false; Controls.menuContext = false; Controls.screen = Screen.NONE; com.blazebaal.venice.live.Weather.override = 1; GameState.hourOverride = 17.2f; Settings.online = false }) { t > 6f && frames > 20 && com.blazebaal.venice.core.RaceRoute.all.isNotEmpty() }
        for (id in RACES) l += Step("carta-$id", 70f, { n = 0; at0 = 0f; GameState.hourOverride = if (id.startsWith("notte") || id == "redentore") 17.6f else 14.6f; R.testEye = cardEye(id); R.preview(id) }) { if (n == 0 && R.film.name == "PREVIEW" && R.veil < 0.02f && R.cityReady) { n = 1; at0 = t }; if (n == 1 && t - at0 > 4.5f && frames > 25) { n = 2; shot("carta-$id"); at0 = t }; if (n == 2 && t - at0 > 0.7f) { n = 3; at0 = t; R.endPreview() }; if (t > 66f) problem("no picture of $id: ${R.film} ${R.veil}"); n == 3 && !R.going && t - at0 > 0.6f }
        l += Step("carte-fine", 5f, { R.testEye = null }) { true }; return l }
    /** over the course, before the gate with most of the city round it */
    private fun cardEye(id: String): FloatArray? { val r = com.blazebaal.venice.core.RaceRoute.all.firstOrNull { it.id == id } ?: return null; val a = FloatArray(3); val b = FloatArray(3); var best = -1f; var o: FloatArray? = null; var s = 0f
        while (s < r.lap - 90f) { r.point(s, a); r.point(s + 85f, b); val h = kotlin.math.atan2(b[1] - a[1], b[0] - a[0]); var land = 0; for (k in -4..4) for (d in 3..14) if (world.solid(a[0] + cos(h + k * 0.12f) * d * 28f, a[1] + sin(h + k * 0.12f) * d * 28f) > 0.5f) land++
            val near = r.gates.minOf { hypot(it[0] - b[0], it[1] - b[1]) }; val q = min(land / 108f, 0.55f) - near * 0.004f; if (q > best) { best = q; o = floatArrayOf(a[0], a[1], 17f, b[0], b[1], 2f, 62f, 1f) }; s += 12f }
        return o }
    private val RACES = "sanmichele giudecca sangiorgio vetro murano certosa lido castello slalom trifoglio canalgrande rialtosalute cannaregio rionovo arsenale fondamente zattere bacino sanmarcolido malamocco poveglia santerasmo aeroporto puntavela quattroisole periplo nottegrande nottetronchetto nottevignole nottemurano nottelazzaretto gransanmarco coppacanal vetrai redentore".split(' ')
    private fun DayNight() = com.blazebaal.venice.render.DayCycle.night
    /** the control room's desks, one after the other, each with a question and an answer; two other players in the room with you */
    private fun room(): List<Step> {
        val V = com.blazebaal.venice.jobs.StationVisit; val D = com.blazebaal.venice.jobs.Duty; val C = com.blazebaal.venice.render.CityCams; val l = ArrayList<Step>(); var n = 0; var at0 = 0f; var asked = ""
        l += Step("sala-turno", 120f, { Controls.cameraMode = 0; helm(0f, 0f); com.blazebaal.venice.live.Weather.override = 1; GameState.hourOverride = 21.5f; GameState.jobRequest = "polizia" }) { t > 9f && com.blazebaal.venice.jobs.PoliceRun.radio != null && frames > 20 && !GameState.wrecked }
        l += Step("sala-dentro", 240f, { n = 0; at0 = 0f; if (!V.enter(com.blazebaal.venice.core.Station.HQ, 18.2f, 4.45f, 0f)) problem("cannot go in: ${V.mayEnter()}") }) { if (V.inside && at0 == 0f) { at0 = t; com.blazebaal.venice.jobs.StationWatch.test = true; com.blazebaal.venice.jobs.StationWatch.names = mapOf(5 to "Alvise", 6 to "Nina") }
            if (at0 > 0f && n == 0 && t - at0 > 2f) { val y = V.you; val now = com.blazebaal.venice.core.StationMates.Now(y.x + 1.5f, y.y - 0.4f, 3.0f, 0f, -1, if (t - at0 > 9f) 0 else -1, if (t - at0 > 9f) 2 else 1, false); V.mates.hear(5, now); V.mates.hear(6, com.blazebaal.venice.core.StationMates.Now(y.x + 1.6f, y.y + 0.75f, 2.9f, 0f, -1, -1, 1, true)) }
            if (n == 0 && at0 > 0f && t - at0 > 10f && frames > 60) { n = 1; at0 = t; if (V.heads.size < 2) problem("only ${V.heads.size} of the two players are seen"); shot("sala-dentro") }; n == 1 && t - at0 > 1.5f }
        l += Step("sala-briefing", 80f, { n = 0; at0 = 0f; com.blazebaal.venice.jobs.Briefing.call() }) { val b = com.blazebaal.venice.jobs.Briefing; if (n < 3 && t - at0 > 3.5f) { at0 = t; n++; shot("sala-briefing-$n") }; if (t > 60f) problem("the briefing never ends"); if (b.now == null && t > 6f && b.zone == null) problem("no zone after the briefing"); b.now == null && t > 6f || t > 62f }
        l += Step("sala-lavagna", 60f, { n = 0; V.card = com.blazebaal.venice.jobs.StationVisit.Card.DUTY }) { if (n == 0 && t > 2.5f && frames > 20) { n = 1; at0 = t; shot("sala-lavagna") }; n == 1 && t - at0 > 1f }
        for (d in com.blazebaal.venice.core.Desk.values()) l += Step("sala-${d.id}", 170f, { n = 0; at0 = 0f; asked = ""; D.guide = false; if (!D.take(d)) problem("no desk ${d.id}"); V.card = com.blazebaal.venice.jobs.StationVisit.Card.DUTY }) {
            if (n == 0 && t > 2.5f) { n = 1; if (D.guide) shot("sala-${d.id}-guida"); D.tap = "guide"; at0 = t }
            if (n == 1 && t - at0 > 6f && D.shift?.task != null) { n = 2; at0 = t; asked = D.shift!!.task!!.title }; if (n == 1 && t - at0 > 140f) { n = 3; at0 = t; problem("${d.id} is asked nothing: ${D.hint}"); shot("sala-${d.id}") }
            if (n == 3 && d == com.blazebaal.venice.core.Desk.FALCO && t - at0 > 3f && !C.thermal) D.tap = "heat"
            if (n == 2 && t - at0 > 9f) { n = 3; at0 = t; shot("sala-${d.id}"); if (d == com.blazebaal.venice.core.Desk.FALCO) { } else D.tap = "a${D.shift?.task?.best ?: 0}" }
            if (n == 3 && t - at0 > (if (d == com.blazebaal.venice.core.Desk.FALCO) 6f else 1.4f)) { n = 4; at0 = t; shot("sala-${d.id}-poi"); val s = D.shift; if (s == null) problem("${d.id}: put out of the seat") else if (d != com.blazebaal.venice.core.Desk.FALCO && d != com.blazebaal.venice.core.Desk.CAMERAS && s.right == 0) problem("${d.id}: '$asked' answered right and nothing counted"); D.leave(); V.card = com.blazebaal.venice.jobs.StationVisit.Card.NONE }; n == 4 && t - at0 > 1.2f }
        l += Step("sala-blocco", 60f, { n = 0; D.guide = false; D.take(com.blazebaal.venice.core.Desk.DISPATCH); D.tap = "guide"; V.card = com.blazebaal.venice.jobs.StationVisit.Card.DUTY }) {
            if (n == 0 && t > 1.5f) { n = 1; at0 = t; D.shift?.let { s -> if (com.blazebaal.venice.core.DeskWork.block(s, "Il rapinatore", 480f, -120f, 2.6f, com.blazebaal.venice.jobs.JobPoints.points!!, "x") == null) problem("nowhere to close") } }; if (n == 1 && t - at0 > 3f) { n = 2; at0 = t; shot("sala-blocco") }; n == 2 && t - at0 > 6f }
        l += Step("sala-fuori", 60f, { com.blazebaal.venice.jobs.StationWatch.test = false; V.tapExit = true }) { !V.on && t > 4f }
        // carried by a colleague who is under way: up on your feet, about the deck, back to your place
        l += Step("bordo-cammina", 120f, { n = 0; at0 = 0f; Controls.cameraMode = 2; GameState.hourOverride = 11f; val w = water(-330f, 380f); go(w[0], w[1], 0.7f) }) { val CR = com.blazebaal.venice.jobs.CrewRun; val f = CR.film
            if (f == null && n == 0 && t > 4f) { CR.film = floatArrayOf(boat.x, boat.y, 0f, boat.heading, 0f, 0f, 2f, 0f, 0f, 0f); at0 = t } else if (f != null) { f[4] = 0.05f * sin(t * 1.7f); f[5] = 0.07f * sin(t * 1.1f); val k = 1f / 20f; f[0] += cos(f[3]) * 1.2f * k; f[1] += sin(f[3]) * 1.2f * k }
            if (n == 0 && f != null && CR.riding && CR.walk == null && t - at0 > 4f) { shot("bordo-posto"); CR.tapFeet = true; n = 1; at0 = t }
            if (n in 1..9 && CR.deck != null) { CR.stickY = if (n % 4 == 0) 0f else 1f; CR.stickX = if (n > 5) 0.6f else 0f; if (t - at0 > 1.3f) { at0 = t; shot("bordo-cammina-$n"); n++; Controls.camYawDelta = 0.9f / Settings.cameraSensitivity } } else if (n == 1 && t - at0 > 8f) { problem("cannot get up aboard"); n = 12 }
            if (n == 10) { n = 11; CR.tapFeet = true; at0 = t }; if (n == 11 && (CR.deck == null || t - at0 > 20f)) { if (CR.deck != null) problem("never back in the place"); shot("bordo-ritorno"); n = 12; at0 = t }; if (n == 12 && t - at0 > 2f || t > 110f) { CR.film = null; true } else false }
        return l
    }
    /** events with people on the quay, played as a player would: the way in, the talk, a search, an arrest, the card at the end */
    private fun events(): List<Step> {
        val R = com.blazebaal.venice.jobs.SceneRun; val l = ArrayList<Step>(); var n = 0; var at0 = 0f; var q: com.blazebaal.venice.jobs.SceneRun.Entry? = null
        l += Step("eventi-turno", 120f, { Controls.cameraMode = 0; helm(0f, 0f); com.blazebaal.venice.live.Weather.override = 1; GameState.hourOverride = 11f; GameState.jobRequest = "polizia" }) { t > 9f && com.blazebaal.venice.jobs.PoliceRun.radio != null && frames > 20 && cast() }
        for ((i, k) in listOf("FIGHT", "CIGARETTES", "ILL", "DRUNK").map { com.blazebaal.venice.core.SceneKind.valueOf(it) }.withIndex()) { val tag = "eventi-${k.name.lowercase()}"
            l += Step("$tag-arrivo", 150f, { n = 0; at0 = 0f; GameState.hourOverride = if (i % 3 == 1) 22.5f else 11f; R.done = null; q = R.test(k, boat); val e = q?.e; if (e == null) problem("no event ${k.name}") else { val a = e.at; go(a.cx, a.cy, atan2(a.nx, -a.ny)) } }) {
                if (n == 0 && t > 14f && R.offer && frames > 60) { n = 1; at0 = t; shot("$tag-arrivo") }; if (n == 1 && t - at0 > 1f) { n = 2; R.tap = "open"; at0 = t }; if (t > 140f && n == 0) problem("the button never came: ${R.mine != null} ${R.offer}"); n == 2 && t - at0 > 0.5f || t > 142f }
            // ashore as a player would go: moored, over the rail, up to each of them; what is done to them; back at the wheel
            val todo = ArrayDeque<String>(); var side = 0; var every = 0f; var last = ""
            l += Step("$tag-scena", 300f, { n = 0; at0 = 0f; side = 0; every = 0f; last = ""; todo.clear(); val e = q!!.e; val c = e.culprits.firstOrNull(); val v = e.people.first(); if (e.ill(v)) todo.add("help:${v.n}") else todo.add("talk:${v.n}"); todo.add("look"); if (c != null) { if (c !== v) todo.add("talk:${c.n}"); if (c.balks) todo.add("scan:${c.n}"); todo.add("scan:${c.n}"); todo.add("search:${c.n}")
                if (e.wrong.right == com.blazebaal.venice.core.Hand.ARREST) { todo.add("arrest:${c.n}"); todo.add((if (i == 0) "aboard" else "pickup") + ":${c.n}") } else todo.add("ticket:${c.n}.${(0..2).first { com.blazebaal.venice.core.Ticket.right(e, c, it) }}") }; todo.add("end") }) {
                val e = q!!.e; val g = R.land; if (g != null && !g.ashore && t - every > 1.6f && side < 26) { every = t; shot("$tag-${g.step.name.lowercase()}-${side++}") }
                if (g != null && g.ashore && t - every > (if (R.lead != null) 1.6f else 4f) && side < 60) { every = t; shot("$tag-${(R.lead?.c?.step?.name ?: last.substringBefore(':')).lowercase()}-${side++}") }
                if (R.open && R.close && R.busy == null && R.lead == null && t - at0 > 2.6f && todo.isNotEmpty()) { at0 = t; last = todo.removeFirst(); last.substringAfter(':', "").substringBefore('.').toIntOrNull()?.let { R.pick = it }; if (last.startsWith("ticket")) shot("$tag-prima-${side++}"); R.tap = last }
                if (t > 290f) problem("never back at the wheel: ${g?.step} ${R.lead?.c?.step} ${e.log}"); n == 0 && todo.isEmpty() && t - at0 > 4f && g == null || t > 292f }
            // who was arrested leaves with somebody, and the others walk home
            if (i == 1) l += Step("$tag-trasporto", 260f, { at0 = 0f; side = 0 }) { val e = q!!.e; val c = e.culprits.first(); val j = com.blazebaal.venice.jobs.RaidRun.tows?.job(R.fetchId(e, c)); val w = j?.ways?.firstOrNull(); val at = e.at; com.blazebaal.venice.jobs.RaidRun.watch = floatArrayOf(at.x + at.nx * 9f - at.ny * 5f, at.y + at.ny * 9f + at.nx * 5f, 4.2f, at.x, at.y, 1.2f)
                if (w == null) { if (e.fled(c)) { Log.i(TAG, "${c.name} ran away: nobody to fetch"); return@Step true }; if (side == 0 && t > 20f) { side = 1; go(at.cx + at.nx * 14f - at.ny * 26f, at.cy + at.ny * 14f + at.nx * 26f, atan2(at.nx, -at.ny)) } /* your own launch may be in the only place there is */; if (t > 90f) problem("nobody came for them at ${e.place}: '${R.word}', ${e.log}"); t > 92f } else { val u = w.time(com.blazebaal.venice.core.net.Wire.now()); val o = FloatArray(4); w.pose(0, u, o); com.blazebaal.venice.jobs.RaidRun.watch = floatArrayOf(o[0] + at.nx * 8f - at.ny * 4f, o[1] + at.ny * 8f + at.nx * 4f, 3.8f, o[0] - at.nx * 1.5f, o[1] - at.ny * 1.5f, 1.2f); if (u > w.there - 4f && t - at0 > 2.4f && side < 34) { at0 = t; shot("$tag-trasporto-${side++}") }; if (u > w.pulls + 8f || t > 250f) com.blazebaal.venice.jobs.RaidRun.watch = null; u > w.pulls + 8f || t > 250f } }
        }
        l += Step("eventi-fine", 60f, { GameState.jobRequest = "-" }) { t > 6f }
        return l
    }
    /** every room of both stations as one walks into it, and Mosè stroked */
    private fun stationRooms(): List<Step> {
        val V = com.blazebaal.venice.jobs.StationVisit; val S = com.blazebaal.venice.core.Station; val l = ArrayList<Step>(); var n = 0; var at0 = 0f
        for ((i, rooms) in listOf(listOf("lobby", "hall", "operativa", "comandante", "spogliatoio", "celle", "interrogatori", "armeria", "reperti"), listOf("lobby", "hall", "operativa", "comandante", "spogliatoio", "celle", "interrogatori", "reperti")).withIndex()) {
            val id = if (i == 0) "hq" else "sl"
            l += Step("stanze-$id-dentro", 240f, { Controls.menuContext = false; Controls.screen = Screen.NONE; at0 = 0f; GameState.hourOverride = 11f; if (!V.enter(if (i == 0) S.HQ else S.SAN_MARCO)) problem("cannot go in: ${V.mayEnter()}") }) { if (V.inside && at0 == 0f) at0 = t; at0 > 0f && t - at0 > 4f }
            for (r in rooms) l += Step("stanze-$id-$r", 60f, { n = 0; V.goRoom = r }) { if (n == 0 && t > 3.2f && frames > 40) { n = 1; at0 = t; shot("stanze-$id-$r"); if (V.you.room?.name != r) problem("not in $r but in ${V.you.room?.name}") }; n == 1 && t - at0 > 0.8f }
            if (i == 1) l += Step("stanze-mose", 60f, { n = 0; at0 = 0f; V.goRoom = "hall" }) {
                if (t > 1.5f && n == 0) { V.you.put(9.05f, 0.05f, 0.05f); n = 1 }
                if (t > 3f && n == 1) { n = 2; if (V.aim?.kind != "cat") problem("the cat is not what one looks at: ${V.aim?.kind}"); shot("stanze-mose-0"); V.tapDo = true; at0 = t }
                if (n in 2..5 && t - at0 > 1.7f) { shot("stanze-mose-${n - 1}"); n++; at0 = t }; n == 6 && t - at0 > 1.5f }
            l += Step("stanze-$id-fuori", 60f, { V.tapExit = true }) { !V.on && t > 4f }
        }
        return l
    }
    /** the shared traffic (core/Traffic): boats where the timetable has them, one that finds this boat in its way, and what it all costs */
    private fun traffic(): List<Step> {
        val l = ArrayList<Step>(); var n = 0; var k = 0
        for ((i, q) in listOf(45.43805 to 12.33560, 45.43300 to 12.33900, 45.43090 to 12.32700, 45.44200 to 12.32500).withIndex()) l += Step("traffico-$i", 60f, { Controls.menuContext = false; Controls.screen = Screen.NONE; GameState.hourOverride = 11f; Settings.showFps = true; n = 0; val a = at(q.first, q.second); val w = water(a[0], a[1]); go(w[0], w[1], 0.6f + i) }) {
            if (n < 3 && t > 7f + n * 5f) { shot("traffico-$i-$n"); n++; val r = traffic; Log.i(TAG, "TRAFFIC $i: ${r?.boxes()?.size} within 150 m, ${r?.minding} minded, step %.2f ms".format(r?.costMs ?: 0f)) }; n == 3 && t > 18.5f }
        // every classic boat (tools/procedural/classic.py), three at a time in open water
        val kinds = listOf("gondola", "sandolo", "topa", "barchino", "lancia", "rib", "motoscafo", "cruiser", "bragozzo", "barge", "caorlina", "puparin", "passera", "dinghy", "sciopon")
        for (g in 0 until 5) l += Step("barche-$g", 60f, { n = 0; val (bx, by) = at(45.43050, 12.34400); go(bx, by, 0f)
            boats?.let { mb -> mb.parade = (0 until 3).map { j -> val id = mb.catalog.variants.first { v -> v.base == kinds[g * 3 + j] && v.model == v.base && !v.covered }.id
                floatArrayOf(bx + 11f + (j % 2) * 3f, by + (j - 1) * 9f, 2.2f, id.toFloat()) } } }) {
            if (n < 2 && t > 9f + n * 3f) { shot("barche-$g-$n"); n++ }; if (n == 2) boats?.parade = emptyList(); n == 2 }
        // across the way of the nearest boat that goes
        l += Step("traffico-incontro", 90f, { n = 0; k = 0 }) {
            val r = traffic; if (n == 0 && t > 1f) { val b = r?.ahead(boat.x, boat.y, 14f); if (b != null) { go(b[0], b[1], b[2] + 1.57f); n = 1 } else if (t > 40f) { problem("no boat goes anywhere near"); n = 9 } }
            if (n == 1 && k < 6 && t > 8f + k * 4f) { shot("traffico-incontro-$k"); k++; Log.i(TAG, "TRAFFIC meeting: ${r?.minding} minded, boat ${boat.x} ${boat.y}") }; n == 9 || k == 6 }
        return l
    }
    /** the police boats (core/PoliceFleet): each kind close by, some at their berths, and one on its round */
    private fun volanti(): List<Step> {
        val l = ArrayList<Step>(); var n = 0; var k0 = 0f; val F = com.blazebaal.venice.core.PoliceFleet; val kinds = listOf("polizia_locale", "polizia", "carabinieri", "guardia_finanza", "polizia_rib", "polizia_tender", "polizia_moto", "polizia_squalo", "guardia_pattugliatore"); fun set() { Controls.menuContext = false; Controls.screen = Screen.NONE; GameState.hourOverride = 11f; com.blazebaal.venice.live.Weather.override = 1; Settings.showFps = true; Settings.tutorial = false; Controls.cameraMode = 0; n = 0 }
        for ((g, k) in kinds.withIndex()) l += Step("volanti-$g", 60f, { set(); val (bx, by) = at(45.42780, 12.33000); go(bx, by, 0f); boats?.let { mb -> val v = mb.catalog.byModel(k)!!; val rn = java.util.Random(3); val crew = F.crew(v, List(3) { com.blazebaal.venice.core.NpcCatalog.pick(11, rn) }, rn) ?: emptyList()
            mb.parade = listOf(floatArrayOf(bx + 4f + v.len * 0.45f, by + 1.6f + v.len * 0.22f, 0.45f, v.id.toFloat(), 0f, crew.size.toFloat()) + crew.flatMap { listOf(if (it.stand) 1f else 0f, it.x, it.y, it.z, it.yaw, it.type.shirt.toFloat(), it.type.trousers.toFloat(), it.type.skin.toFloat(), it.type.hair.toFloat()) }.toFloatArray()) } }) {
            if (n < 1 && t > (if (g == 0) 14f else 7f)) { shot("volanti-$k"); n++ }; if (n == 1 && t > (if (g == 0) 15f else 8f)) { boats?.parade = emptyList(); n = 2 }; n == 2 }
        for ((i, b) in F.berths.withIndex()) if (i in listOf(0, 6, 8, 11)) l += Step("volanti-molo-$i", 60f, { set(); val L = (boats?.catalog?.byModel(b.model)?.len ?: 10f); val c = kotlin.math.cos(b.h); val s = kotlin.math.sin(b.h); val o = 6f + L * 0.35f
            val sd = if (water(b.x - s * o, b.y + c * o).let { hypot(it[0] - b.x + s * o, it[1] - b.y - c * o) } < water(b.x + s * o, b.y - c * o).let { hypot(it[0] - b.x - s * o, it[1] - b.y + c * o) }) 1f else -1f; go(b.x - s * o * sd - c * L, b.y + c * o * sd - s * L, b.h) }) { if (n < 1 && t > 12f) { shot("volanti-molo-$i"); n++ }; n == 1 && t > 13f }
        l += Step("volanti-giro", 90f, { set() }) { val q = traffic?.patrol(); if (n == 0 && t > 0.5f) { if (q == null) { if (t > 60f) n = 9 } else { go(q[0] + kotlin.math.cos(q[2]) * (q[3] * 7f + 2f) - kotlin.math.sin(q[2]) * 7f, q[1] + kotlin.math.sin(q[2]) * (q[3] * 7f + 2f) + kotlin.math.cos(q[2]) * 6.5f, q[2]); n = 1; k0 = t } }
            if (n in 1..3 && t > k0 + 6f + n * 1.6f) { shot("volanti-giro-$n"); n++ }; n >= 4 }
        return l
    }
    /** everybody at their places on the boats of the traffic: under way, the helm hard over one way and the other, on small waves and on big ones */
    private fun aboard(): List<Step> {
        val l = ArrayList<Step>(); var n = 0; val L = com.blazebaal.venice.core.BoatLayout; val N = com.blazebaal.venice.core.NpcBoats; val C = com.blazebaal.venice.core.NpcCatalog; var bx = 0f; var by = 0f; val mine = ArrayList<FloatArray>()
        val kinds = listOf("barchino", "mototopo", "taxi", "topa", "sandolo", "open_70", "polizia", "mascareta", "gondola", "bragozzo", "carabinieri", "rib_80", "lancia", "sciopon", "vigili_fuoco", "polizia_rib")
        for ((g, k) in kinds.withIndex()) l += Step("equipaggi-$k", 90f, { n = 0; Controls.menuContext = false; Controls.screen = Screen.NONE; GameState.hourOverride = 11f; com.blazebaal.venice.live.Weather.override = 1; Settings.showFps = true; Settings.tutorial = false; Controls.cameraMode = 0; val q = at(45.42780, 12.33000); bx = q[0]; by = q[1]; go(bx, by, 0f); mine.clear()
            boats?.let { mb -> val v = mb.catalog.variants.firstOrNull { v -> v.model == k && !v.covered && L.of(k)?.let { N.steers(v, it) } == true }; val b = L.of(k); if (v == null || b == null) { problem("no $k to steer"); return@let }; val r = java.util.Random(g + 3L); val who = N.places(v, b, List(4) { C.pick(11, r) }, min(b.max, 6), r)
                mine.add(floatArrayOf(bx + 3.5f + v.len * 0.45f, by + 1.2f + v.len * 0.24f, 0.45f, v.id.toFloat(), 0f, who.size.toFloat()) + who.flatMap { listOf(if (it.stand) 1f else 0f, it.x, it.y, it.z, it.yaw, it.type.shirt.toFloat(), it.type.trousers.toFloat(), it.type.skin.toFloat(), it.type.hair.toFloat()) }.toFloatArray()); extra = listOf(700000 + g * 24 to mine[0]) } }) {
            mine.firstOrNull()?.let { p -> val a = t * 0.9f; p[2] = 0.45f + 0.35f * kotlin.math.sin(a); p[4] = 3.2f }
            // from close by: the driver from ahead, from behind the shoulder, then everybody, and the stern with its motor
            val from = if (g == 0) 18f else 9f; val q = L.of(k); val hv = boats?.catalog?.variants?.getOrNull(mine.firstOrNull()?.get(3)?.toInt() ?: -1); val f = if (q != null && hv != null) com.blazebaal.venice.core.AboardFolk(hv, q) else null
            mine.firstOrNull()?.let { p -> f?.spot(0)?.let { s -> val far = max(3.2f, (hv?.len ?: 6f) * 0.62f); val st = -(hv?.len ?: 6f) / 2f
                val v = when (n) { 0 -> floatArrayOf(s.x + 1.9f, s.y + 1.7f, s.floor + 1.9f, s.x, s.y, s.floor + 0.95f); 1 -> floatArrayOf(s.x - 1.3f, s.y - 1.5f, s.floor + 2.1f, s.x + 0.4f, s.y, s.floor + 0.8f); 2 -> floatArrayOf(0.5f, far + 0.8f, 2.6f, 0f, 0f, 0.5f); else -> floatArrayOf(st - 2.4f, 1.8f, 1.5f, st, 0f, 0.2f) }
                val c = kotlin.math.cos(p[2]); val o = kotlin.math.sin(p[2]); com.blazebaal.venice.core.FuelBoats.view = floatArrayOf(p[0] + c * v[0] - o * v[1], p[1] + o * v[0] + c * v[1], v[2], p[0] + c * v[3] - o * v[4], p[1] + o * v[3] + c * v[4], v[5]) } }
            if (n < 4 && t > from + n * 2f && frames > 12) { shot("equipaggi-$k-$n"); n++ }; if (n == 4 && t > from + 8f) { extra = emptyList(); com.blazebaal.venice.core.FuelBoats.view = null; true } else false }
        return l
    }
    /** two in one launch, in a real room (tools/play/test/server.mjs on the machine that runs the emulator): first you ride with core/CrewBot at the wheel, then he rides with you */
    /** your own boat after a shift that went wrong: the launch blown up, and out; each boat you may have, and each job */
    private fun ownHulls(): List<Step> {
        val l = ArrayList<Step>(); val G = com.blazebaal.venice.core.BoatGarage; val J = com.blazebaal.venice.jobs.JobBook; var stage = 0; var at0 = 0f; val base = at(45.43150, 12.33800)
        fun boatOf(k: Int) { val m = com.blazebaal.venice.core.BoatGarage.modsOf("starter"); m.engine = if (k == 1) (com.blazebaal.venice.core.WorkshopCatalog.engines.firstOrNull { it.id != "stock" }?.id ?: "stock") else "stock"; G.testUse(com.blazebaal.venice.core.Dealer.SHOWROOM.first().id); if (k != 2) G.testUse("starter") }
        l += Step("scafi-pronti", 120f, { Settings.character = Look("rb_m01").encode(); Settings.nameChosen = true; Settings.playerName = "Anna"; Settings.tutorial = false; Settings.online = false; Settings.damage = true; Settings.showFps = true; Controls.menuContext = false; Controls.screen = Screen.NONE; Controls.cameraMode = 0; helm(0f, 0f); com.blazebaal.venice.live.Weather.override = 1; GameState.hourOverride = 11f; go(base[0], base[1], 0.3f) }) { t > 14f && com.blazebaal.venice.jobs.JobPoints.points != null }
        val runs = listOf("polizia" to 0, "polizia" to 1, "polizia" to 2, "merci" to 0, "ambulanza" to 0, "taxi" to 0, "pesca" to 0, "traghetto" to 0)
        for ((i, r) in runs.withIndex()) { val (job, own) = r; val n = "$job-${listOf("sua", "motore", "comprata")[own]}"
            l += Step("scafi-$n", 170f, { stage = 0; at0 = 0f; boatOf(own); GameState.jobRequest = job }) {
                Settings.damage = true       // (as it is played: without damage she was mended by herself)
                when (stage) { 0 -> if (J.active == job && t > 8f && !GameState.wrecked && GameState.black < 0.05f) { stage = 1; at0 = t; boom = true }
                    1 -> if (t - at0 > 4f && !GameState.wrecked && GameState.black < 0.05f) { stage = 2; at0 = t; GameState.jobRequest = "-" }
                    2 -> if (t - at0 > 6f && !GameState.wrecked && GameState.black < 0.05f) { stage = 3; at0 = t; if (J.active != null) problem("still at work: ${J.active}") }
                    3 -> if (t - at0 > 2f) { shot("scafi-$n-1"); stage = 4; at0 = t; Controls.camYawDelta = 1.2f / Settings.cameraSensitivity }
                    4 -> if (t - at0 > 2f) { shot("scafi-$n-2"); stage = 5; at0 = t } }
                if (t > 165f) { problem("not finished: stage $stage job ${J.active} wrecked ${GameState.wrecked} black ${GameState.black}"); true } else stage == 5 && t - at0 > 1f } }
        return l }
    private fun pair(second: Boolean = false, third: Boolean = false, /** ashore, and the launch blown up */ fourth: Boolean = false, /** what the owner and his friend ran into on 31 Dec 2026 */ fifth: Boolean = false, /** hands at full speed, the sat-nav, a passenger's keys: 1 Jan 2027 */ sixth: Boolean = false): List<Step> {
        val l = ArrayList<Step>(); val PR = com.blazebaal.venice.jobs.PoliceRun; val CR = com.blazebaal.venice.jobs.CrewRun; val CL = com.blazebaal.venice.jobs.CrewLink; val RR = com.blazebaal.venice.jobs.RaidRun; val AR = com.blazebaal.venice.jobs.ArmedRun; val A = com.blazebaal.venice.jobs.Armory; val W = com.blazebaal.venice.core.net.Wire; val D = com.blazebaal.venice.core.net.CrewDo.values().associateBy { it.name }; val Arms = com.blazebaal.venice.core.Arm.values(); val L = com.blazebaal.venice.online.Lobby; val V = com.blazebaal.venice.core.PatrolCheck.Verdict.ARREST
        var bot: com.blazebaal.venice.core.CrewBot? = null; var n = 0; var at0 = 0f; var stage = 0; var h0 = 0f; var b0 = 0f; val base = at(45.43150, 12.33800)
        fun look(a: Float) { Controls.camYawDelta = a / Settings.cameraSensitivity }; fun pic(q: String, every: Float, most: Int): Boolean { if (t - at0 < every || n >= most) return false; at0 = t; n++; shot("coppia-$q-$n"); return true }
        fun step(name: String, limit: Float, enter: () -> Unit = {}, f: () -> Boolean) { l += Step("coppia-$name", limit, { n = 0; at0 = 0f; stage = 0; enter() }) { bot?.update(dt.coerceIn(0f, 0.3f)); val ok = f(); if (!ok && t > limit - 1.5f) { problem("not finished: stage $stage n $n run ${PR.run?.phase} riding ${CR.riding} bot ${bot?.crews?.state} ${bot?.run?.phase} ${bot?.done} ${bot?.faults}"); true } else ok } }
        /** the nearest boat of the traffic with somebody at its wheel: its number and its pose as they are now */
        fun near(x: Float, y: Float): Pair<Int, FloatArray>? { val mb = boats ?: return null; val ids = mb.trafficIds; return mb.traffic.indices.filter { i -> i < ids.size && ids[i] in 0 until 990000 && mb.traffic[i].let { it.size >= 6 + com.blazebaal.venice.core.NpcBoats.RIDER_F && it[5] >= 1f } && mb.catalog.variants[mb.traffic[i][3].toInt()].let { v -> v.hp > 0f && v.len < 8f && com.blazebaal.venice.core.BoatLayout.of(v.model) != null && "polizia" !in v.model } }.minByOrNull { hypot(mb.traffic[it][0] - x, mb.traffic[it][1] - y) }?.let { ids[it] to mb.traffic[it].copyOf() } }
        step("turno", 150f, { Settings.character = Look("rb_m01").encode(); Settings.nameChosen = true; Settings.playerName = "Anna"; Settings.tutorial = false; Settings.showFps = true; Controls.menuContext = false; Controls.screen = Screen.NONE; Controls.cameraMode = 0; helm(0f, 0f); com.blazebaal.venice.live.Weather.override = 1; GameState.hourOverride = 11f; L.test = "ws://10.0.2.2:8787"; com.blazebaal.venice.core.net.Online.room = "coppia"; Settings.online = true; go(base[0], base[1], 0.3f); GameState.jobRequest = "polizia" }) {
            if (t > 14f && bot == null && com.blazebaal.venice.jobs.JobPoints.points != null) { A.drawn = true; RR.film(90); com.blazebaal.venice.jobs.Jobs.credit(60000f); for (q in Arms) A.buy(q.id); for (q in com.blazebaal.venice.core.Weapons.atts) A.buy(q.id); bot = com.blazebaal.venice.core.CrewBot("Marco", L.wsUrl("coppia"), world, com.blazebaal.venice.jobs.JobPoints.points!!, W.build, Look("mhp_mateo").encode()).also { it.x = base[0] + 12f; it.y = base[1] + 6f; it.h = 0.3f } }
            bot?.let { b -> b.net.online && b.mates().isNotEmpty() && W.others().any { it.name == "Marco" } } == true }
        step("sale", 60f, { bot!!.v = 4f; bot!!.turn = 0.11f; CR.tapAsk = bot!!.me }) { if (!CR.riding && t > 25f && stage == 0) { stage = 1; CR.tapAsk = bot!!.me }; CR.riding && CR.walk == null && t > 8f }
        if (sixth) {
            val MB = com.blazebaal.venice.core.net.MateBody; val S = com.blazebaal.venice.core.Spot.values().associateBy { it.name }; fun tilt(a: Float) { Controls.camPitchDelta = a / (Settings.cameraSensitivity * 1.4f) }
            fun w(x: Float, y: Float, z: Float) = floatArrayOf(boat.x + cos(boat.heading) * x - sin(boat.heading) * y, boat.y + sin(boat.heading) * x + cos(boat.heading) * y, z)
            // his guest: on deck, in the cabin on your feet, in the seat; then the sat-nav as he goes flat out and turns
            step("g-ponte", 40f, { bot!!.v = 12f; bot!!.turn = 0.05f; val q = at(45.41700, 12.34500); bot!!.x = q[0]; bot!!.y = q[1] }) { if (t > 3f) pic("g-ponte", 1f, 2); n >= 2 }
            step("g-cabina", 60f, { CR.tapCabin = true }) { if (stage == 0 && CR.indoors && CR.deck?.going == false) { stage = 1; at0 = t }; if (stage == 1) { pic("g-cabina", 1f, 2); if (n >= 2) { stage = 2; val d = CR.deck; if (d != null) CR.tapFeet = true } }; if (stage == 2 && !CR.seated && t - at0 > 2f) { at0 = t; CR.tapFeet = true }; stage == 2 && CR.seated }
            step("g-seduto", 90f, { val q = at(45.41700, 12.34500); bot!!.x = q[0]; bot!!.y = q[1]; bot!!.v = 27f; bot!!.turn = 0.12f; look(-CR.lookNow - 0.62f); tilt(0.55f) }) { val b = bot!!; if (t > 3f) pic("g-seduto", 0.3f, 24); if (n == 12) b.turn = -0.35f; n >= 24 }
            step("g-scende", 40f, { bot!!.v = 0f; CR.tapOff = true; tilt(-0.62f) }) { !CR.riding && t > 6f }
            step("g-lui", 80f, { bot!!.let { it.v = 0f; it.x = boat.x + 10f; it.y = boat.y; it.crews.leave() }; Controls.cameraMode = 0; val q = water(-330f, 380f); go(q[0], q[1], 0.7f) }) { val b = bot!!; if (stage == 0 && t > 8f) { stage = 1; b.crews.ask(W.me) }; if (CR.knock.isNotEmpty() && t > 9f) CR.tapYes = true; b.crews.state == com.blazebaal.venice.core.net.Crews.State.SEATED && CR.aboard.isNotEmpty() }
            // you steer flat out: him with each gun and grip, low and up, and your own sat-nav
            step("g-armato", 120f, { val q = at(45.41700, 12.34500); go(q[0], q[1], 0.7f); helm(1f, 0.1f) }) { val b = bot!!; boat.surge = 27f; val a = listOf(0.4f, 1.6f, -1.4f, 2.8f)[n % 4]; val g = n / 4; b.gun = Arms[if (g < 3) 1 else 2]; b.fit = com.blazebaal.venice.core.Weapons.mask(listOfNotNull(com.blazebaal.venice.core.Weapons.att(listOf("optic_scope4", "under_grip", "under_angled", "optic_scope8")[g.coerceAtMost(3)]))); b.yaw = a; b.up = if (n % 4 == 3) 0.1f else 1f; b.body = com.blazebaal.venice.core.net.MateBody(S["FEET"], -1.95f, 0.1f, 0.36f, com.blazebaal.venice.render.LiveBoats.wrap(a + 0.9f), a, 0f, 0)
                RR.watch = w(-1.95f + 1.9f * cos(a + 0.9f), 0.1f + 1.9f * sin(a + 0.9f), 1.95f) + w(-1.95f + 0.25f * cos(a), 0.1f + 0.25f * sin(a), 1.55f); if (t > 4f) pic("g-armato", 1.4f, 16); if (n >= 16) { b.up = 0f; b.gun = null; RR.watch = null; boat.surge = 0f }; n >= 16 }
            step("g-mappa", 90f, { val q = at(45.41700, 12.34500); go(q[0], q[1], 0.7f); Controls.cameraMode = 2; helm(1f, 0.25f); tilt(0.5f) }) { boat.surge = 27f; if (stage == 0 && t > 1f) { stage = 1; look(0.25f) }; if (t > 3f) pic("g-mappa", 0.3f, 24); if (n == 12) helm(1f, -0.6f); n >= 24 }
            step("g-basta", 20f, { helm(0f, 0f); bot!!.stop(); GameState.jobRequest = "-"; Settings.online = false }) { t > 5f }; return l }
        if (fifth) {
            val SR = com.blazebaal.venice.jobs.StationRun; val MB = com.blazebaal.venice.core.net.MateBody; val S = com.blazebaal.venice.core.Spot.values().associateBy { it.name }; val WL = com.blazebaal.venice.core.WindscreenLife
            fun w(x: Float, y: Float, z: Float) = floatArrayOf(boat.x + cos(boat.heading) * x - sin(boat.heading) * y, boat.y + sin(boat.heading) * x + cos(boat.heading) * y, z)
            // riding, in his cabin: on foot under the roof, round and round, and then through the glass
            step("e-cabina", 60f, { CR.tapCabin = true }) { val b = bot!!; b.turn = 0.25f; if (stage == 0 && CR.indoors && CR.deck?.going == false) { stage = 1; at0 = t }; if (stage == 1) { look(0.035f); CR.stickY = if ((t * 0.7f).toInt() % 2 == 0) 0.7f else -0.7f; pic("e-cabina", 0.7f, 8) }; if (n >= 8) CR.stickY = 0f; n >= 8 }
            step("e-mira", 60f, { AR.tapDraw = true; h0 = Float.NaN }) { val g = RR.gun; if (stage == 0 && g != null && g.up > 0.97f) { stage = 1; look(boat.heading.let { 0f } - CR.lookNow); at0 = t }; if (stage == 1 && t - at0 > 1f) { stage = 2; b0 = atan2(AR.barrel[1], AR.barrel[0]); h0 = boat.heading; at0 = t }; if (stage == 2) pic("e-mira", 1.2f, 4); if (stage == 2 && n >= 4) { stage = 3; val z = { a: Float -> com.blazebaal.venice.render.LiveBoats.wrap(a) }; val db = z(atan2(AR.barrel[1], AR.barrel[0]) - b0); val dh = z(boat.heading - h0); Log.e(TAG, "PAIR in the cabin the boat turned $dh rad, the aim $db"); if (abs(dh) < 0.15f) problem("the boat hardly turned: $dh"); if (abs(db) > 0.05f) problem("the aim went with the boat: $db of $dh") }; stage == 3 }
            step("e-vetro", 60f, { bot!!.turn = 0f; bot!!.v = 0f }) { if (stage == 0 && t > 1f) { stage = 1; look(-CR.lookNow); at0 = t }; val e = AR.eye; if (stage in 1..10 && t - at0 > 0.8f && !e[0].isNaN()) { at0 = t; if (WL.gone(0)) stage = 11 else { AR.through(e.copyOf(), AR.barrel.copyOf(), 60f, 1f); shot("coppia-e-vetro-$stage"); stage++; if (stage == 11) problem("the glass holds after ten rounds from the cabin: version ${WL.version}") } }; if (stage >= 11 && t - at0 > 2f) { shot("coppia-e-vetro-rotto"); stage = 12; AR.tapDraw = true }; stage == 12 }
            // his launch blows up with you in it: the wreck from all round until he is back
            step("e-scoppio", 60f, { bot!!.v = 5f }) { val b = bot!!; if (stage == 0 && t > 3f) { stage = 1; b.dead = true; b.v = 0f; at0 = t }; if (stage == 1) { pic("e-scoppio", 1.1f, 11); if (n >= 11) { stage = 2; if (!GameState.wrecked || GameState.wasted < 0.9f) problem("back aboard the sunk boat: wasted ${GameState.wasted}"); b.dead = false; b.x = base[0]; b.y = base[1]; at0 = t } }; if (stage == 2) pic("e-dopo", 1f, 14); stage == 2 && !GameState.wrecked && t - at0 > 1f && n >= 13 }
            step("e-scende", 40f, { CR.tapOff = true }) { !CR.riding && t > 6f }
            step("e-lui", 80f, { bot!!.let { it.v = 0f; it.x = boat.x + 10f; it.y = boat.y; it.crews.leave() }; Controls.cameraMode = 0; val q = water(-330f, 380f); go(q[0], q[1], 0.7f) }) { val b = bot!!; if (stage == 0 && t > 8f) { stage = 1; b.crews.ask(W.me) }; if (CR.knock.isNotEmpty() && t > 9f) CR.tapYes = true; b.crews.state == com.blazebaal.venice.core.net.Crews.State.SEATED && CR.aboard.isNotEmpty() }
            // he walks one way and aims another, with each gun
            step("e-mani", 90f, { helm(0f, 0f) }) { val b = bot!!; val a = n * 0.79f; b.gun = Arms[if (n < 8) 1 else if (n < 11) 0 else 2]; b.yaw = com.blazebaal.venice.render.LiveBoats.wrap(a); b.up = (b.up + dt / 0.5f).coerceAtMost(1f); b.body = com.blazebaal.venice.core.net.MateBody(S["FEET"], -1.95f, 0.1f, 0.36f, com.blazebaal.venice.render.LiveBoats.wrap(a + 2.2f), b.yaw, 0f, if (n == 12) MB.HURT else 0); RR.watch = w(-1.95f + 2.3f * cos(a + 0.9f), 0.1f + 2.3f * sin(a + 0.9f), 1.9f) + w(-1.95f, 0.1f, 1.45f); pic("e-mani", 1.5f, 14); if (n >= 14) { b.up = 0f; b.gun = null }; n >= 14 }
            // two of them on the bench, at full speed
            step("e-panca", 90f, { SR.bring(4242, listOf(0 to 11, 1 to 12, 2 to 13), listOf(Look("rb_m01").encode(), Look("mhp_mateo").encode(), Look("mhp_ada").encode()), boat.x, boat.y); helm(if (n >= 0) 1f else 0f, 0.15f) }) { if (n == 0 && t < 5f) { RR.watch = null } else { RR.watch = when (n) { 0 -> w(-0.9f, 0.0f, 1.9f) + w(-2.95f, 0f, 1.1f); 1 -> w(-4.9f, 1.2f, 1.7f) + w(-3f, 0.4f, 1.0f); 2 -> w(-3.62f, 0.30f, 1.75f) + w(-3.10f, 0.56f, 1.02f); 3 -> w(-3.62f, -0.25f, 1.75f) + w(-3.10f, -0.56f, 1.02f); else -> w(-1.2f, 1.7f, 1.8f) + w(-2.95f, 0f, 1.1f) }; pic("e-panca", 1.3f, 6) }; if (n >= 6 && SR.hold.size != 3) problem("on the bench: ${SR.hold.size}"); n >= 6 }
            // somebody is shot: the hit, what it does to him, the ambulance, and off to the hospital
            step("e-ferito", 60f, { RR.watch = null; helm(0f, 0f); val q = water(-330f, 380f); go(q[0], q[1], 0.7f) }) { val r = RR.raid; if (stage == 0 && t > 8f) { stage = 1; val p = w(9f, 5f, 0f); RR.filmHurt(p[0], p[1], boat.heading + 0.3f); at0 = t }; if (r != null && stage >= 1) { val b = r.craft[0].boat; val m = r.men[0]; val s = r.spot(m); val e = r.world(r.craft[0], s[0] + 1.9f, s[1] + 1.6f, 1.9f); val q = r.world(r.craft[0], s[0], s[1], s[2] + 0.9f); RR.watch = e + q; if (stage in 1..4 && t - at0 > 3f) { val k = listOf(0, 2, 4, 1)[stage - 1]; RR.wound(0, k, if (stage == 4) 0.8f else 0.1f); stage++; at0 = t; n = 0 } else if (stage in 2..5) { if (n < 5 && t - at0 > 0.12f + n * 0.28f) { n++; shot("coppia-e-colpo-${stage - 1}-$n") } }; if (stage == 5 && t - at0 > 4f) { if (m.does != com.blazebaal.venice.core.Raid.Does.DOWN) problem("he stands: ${m.does}"); stage = 6 } }; stage == 6 }
            step("e-falco", 60f, { RR.watch = null; com.blazebaal.venice.jobs.HeliOps.force = true }) { val H = com.blazebaal.venice.jobs.HeliOps; val h = H.heli; if (h != null) { val c = RR.raid?.craft?.get(0)?.boat; if (c != null) RR.watch = floatArrayOf(boat.x, boat.y, 3f, h.x, h.y, h.z); if (h.phase == com.blazebaal.venice.core.Heli.Phase.ON) pic("e-falco", 1.5f, 3) }; if (n >= 3) Log.e(TAG, "HELI over them after $t s"); n >= 3 }
            step("e-ambulanza", 200f, { RR.watch = null }) { val r = RR.raid; val k = r?.craft?.firstOrNull { it.medic }; if (k != null) { val b = k.boat; val m = r!!.craft[0].boat; val far = hypot(b.x - m.x, b.y - m.y); val side = if (k.burst >= 0f) 1f else 0f; val dx = m.x - b.x; val dy = m.y - b.y; val l = hypot(dx, dy).coerceAtLeast(0.1f); val px = m.x + dx / l * 4.5f - cos(b.heading) * 5.5f; val py = m.y + dy / l * 4.5f - sin(b.heading) * 5.5f; if (far < 45f) RR.watch = if (side > 0f) floatArrayOf(px, py, 3.6f, (b.x * 0.6f + m.x * 0.4f) - cos(b.heading) * 2.5f, (b.y * 0.6f + m.y * 0.4f) - sin(b.heading) * 2.5f, 0.9f) else floatArrayOf(m.x + 7f, m.y + 7f, 3.2f, b.x, b.y, 1.2f)
                    if (far < 45f && k.burst < 0f && stage == 0) pic("e-arriva", 2f, 3); if (k.burst >= 0f && stage == 0) { stage = 1; n = 0 }; if (stage == 1 && k.burst > n * 1.45f && n < 14) { n++; shot("coppia-e-cura-$n") }; if (stage == 1 && k.burst < 0f) { stage = 2; n = 0; at0 = t } ; if (stage == 2) pic("e-parte", 1.6f, 3) }
                if (stage == 2 && n >= 3) { if (r?.men?.get(0)?.by?.let { it <= -10 } != true) problem("nobody has him") }; stage == 2 && n >= 3 }
            step("e-basta", 20f, { RR.watch = null; RR.tapLeave = true; bot!!.stop(); GameState.jobRequest = "-"; Settings.online = false }) { t > 5f }; return l }
        if (third) {
            val S = com.blazebaal.venice.core.Spot.values().associateBy { it.name }; val MB = com.blazebaal.venice.core.net.MateBody.Companion; fun his(look: Float, pitch: Float, f: Int = 0) { bot!!.body = com.blazebaal.venice.core.net.MateBody(null, 0.55f, -0.42f, 0.86f, 0f, look, pitch, f) }
            fun tilt(a: Float) { Controls.camPitchDelta = a / (Settings.cameraSensitivity * 1.4f) }
            // looking everywhere through your own eyes, on your feet: nobody is ever seen from the inside
            step("occhi", 60f, { bot!!.v = 0f; bot!!.turn = 0f; tilt(2f) }) { if (pic("occhi", 1.1f, 8)) look(PI.toFloat() / 4f); n >= 8 }
            step("lato", 60f, { tilt(-0.75f); CR.tapSide = true }) { pic("lato", 0.45f, 6); if (n >= 6 && stage == 0 && CR.deck?.going != true) { stage = 1; if ((CR.deck?.y ?: 9f) > -0.2f) problem("he didn't change sides: ${CR.deck?.y}"); if (CR.near != S["LEAN_R"]) problem("no place to lean at: ${CR.near}"); CR.tapFeet = true }; if (stage == 1) pic("appoggiato", 1.2f, 8); if (n >= 8 && stage == 1) { stage = 2; if (CR.spot != S["LEAN_R"]) problem("he isn't leaning: ${CR.spot}"); CR.tapFeet = true }; stage == 2 && CR.deck != null }
            step("panca", 60f, { CR.stickX = 0f }) { val d = CR.deck; if (stage == 0 && d != null) { val a = atan2(-0.56f - d.y, -2.42f - d.x) - CR.lookNow; CR.stickY = cos(a); CR.stickX = sin(a); if (CR.near == S["BENCH_R"]) { CR.stickX = 0f; CR.stickY = 0f; stage = 1; CR.tapFeet = true; at0 = t } }; if (stage == 1 && CR.spot == S["BENCH_R"]) pic("panca", 1.2f, 4); if (n == 4 && stage == 1) { stage = 2; CR.tapFeet = true }; stage == 2 && CR.deck != null }
            // in the cabin: on his feet under the low roof, looking up, down and back; then beside the driver, who looks round, talks and takes his gun
            step("dentro", 90f, { CR.tapCabin = true; look(-CR.lookNow) }) { if (stage == 0) { pic("dentro", 0.5f, 8); if (CR.indoors && CR.deck?.going == false && n >= 6) { stage = 1; n = 8; at0 = t; tilt(-1f) } }; if (stage == 1 && pic("in-piedi", 1.2f, 13)) { if (n == 9) tilt(2f); if (n == 10) { tilt(-0.75f); look(-0.9f) }; if (n == 11) { look(PI.toFloat()) }; if (n == 12) look(-PI.toFloat() + 0.9f) }; if (n >= 13 && stage == 1) { stage = 2; if (CR.near != S["CABIN"]) problem("no seat near: ${CR.near}"); CR.tapFeet = true }; stage == 2 && CR.seated }
            step("accanto", 90f, { his(0f, 0.1f) }) { val b = bot!!; if (stage == 0 && t > 0.8f) { stage = 1; look(-1.25f) }; if (pic("accanto", 1.3f, 9)) { if (n == 1) his(0.9f, 0f); if (n == 2) his(-1.0f, 0.3f); if (n == 3) his(0f, 0f, MB.TALK); if (n == 5) { his(0f, 0f); b.gun = Arms[0]; b.yaw = 0.9f }; if (n == 7) b.yaw = -0.7f }; b.up = (b.up + (if (b.gun != null) dt else -dt) / 0.5f).coerceIn(0f, 1f); if (n >= 9) b.gun = null; n >= 9 && b.up <= 0f }
            step("arma-cabina", 60f, { look(1.6f); AR.tapDraw = true }) { if (stage == 0 && (RR.gun?.up ?: 0f) > 0.95f) { stage = 1; at0 = t - 1f }; if (stage == 1) pic("arma-cabina", 1.2f, 3); if (n == 3 && stage == 1) { stage = 2; AR.tapDraw = true }; stage == 2 && (RR.gun?.up ?: 0f) <= 0.01f }
            step("fuori", 60f, { look(-0.65f); CR.tapFeet = true }) { if (stage == 0 && CR.deck != null) { stage = 1; CR.tapCabin = true }; if (stage == 1) pic("fuori", 0.6f, 6); n >= 6 && !CR.indoors && CR.deck?.going == false }
            // his own words, his own laser on a boat of the traffic
            step("parla", 30f, { RR.tapWord = 0; n = 0 }) { if (stage == 0 && t > 0.3f) { stage = 1; shot("coppia-parla-0"); if (com.blazebaal.venice.ui.Events.snapshot(System.currentTimeMillis(), true).first?.text != com.blazebaal.venice.jobs.RaidRun.Word.GO.text) problem("his words aren't on the screen") }; pic("parla", 0.7f, 3); n >= 3 }
            step("laser", 90f, { his(1.3f, 0f) }) { val b = bot!!; if (stage == 0 && t > 1f) near(b.x, b.y)?.let { (_, p) -> b.x = p[0] - cos(p[2]) * 6f - sin(p[2]) * 14f; b.y = p[1] - sin(p[2]) * 6f + cos(p[2]) * 14f; b.h = p[2]; stage = 1; at0 = t }; if (stage == 1 && t - at0 > 3f) { stage = 2; PR.tapScan = true; at0 = t }
                val L = com.blazebaal.venice.core.HandLaser; if (stage >= 2) { val k = near(boat.x, boat.y); if (k != null) { val a = com.blazebaal.venice.render.LiveBoats.wrap(atan2(k.second[1] - boat.y, k.second[0] - boat.x) - boat.heading - CR.lookNow); look(a.coerceIn(-0.12f, 0.12f)) }; pic("laser", 1f, 8) }; if (stage == 2 && n >= 8) { stage = 3; if (L.kmh <= 0f) problem("nothing measured: ${L.id} ${L.hold}"); if (b.done.none { it.startsWith("SAVED") }) problem("the driver doesn't know: ${b.done}"); PR.tapScan = true }; stage == 3 && L.up <= 0f }
            // the two of them at an event on the quay: his launch lies alongside, you get off by yourself, each has his own person
            val SR = com.blazebaal.venice.jobs.SceneRun; val GA = com.blazebaal.venice.core.GoAshore; var q: com.blazebaal.venice.jobs.SceneRun.Entry? = null; var his = 0; var fists = ArrayDeque<String>()
            step("a-terra", 260f, { q = SR.test(com.blazebaal.venice.core.SceneKind.FIGHT, boat); val b = bot!!; q?.e?.let { e -> b.tell("ev", "${e.id}\u001ftake:${b.me}"); b.x = e.at.cx; b.y = e.at.cy; b.h = atan2(e.at.nx, -e.at.ny) }; b.v = 0f; b.turn = 0f }) { val b = bot!!; val e = q?.e ?: run { problem("no event"); return@step true }
                if (stage == 0 && t > 12f) SR.paving(e.at)?.let { pv -> GA.berth(world, pv, e.at, b.h, SR.bodies(q!!), emptyList())?.let { k -> b.x = k.x; b.y = k.y; b.h = k.h; val o = java.nio.ByteBuffer.allocate(40 + e.id.length); for (v in floatArrayOf(k.x, k.y, k.h, k.side, k.footX, k.footY, k.z, k.edge, k.nx, k.ny)) o.putFloat(v); o.put(e.id.toByteArray()); b.kept["moor"] = o.array(); stage = 1; at0 = t } }
                if (stage == 1 && SR.offer && t - at0 > 4f) { shot("coppia-a-terra-prima"); SR.tap = "open"; stage = 2; at0 = t }
                if (stage == 2) { pic("a-terra", 1f, 8); if (SR.open) { stage = 3; at0 = t; his = e.people.first { it.n != SR.pick }.n; b.kept["with"] = "${e.id}\u001f$his".toByteArray(); fists = ArrayDeque(listOf("pick:$his", "talk:${SR.pick}", "scan:${SR.pick}", "search:${SR.pick}", "arrest:${SR.pick}", "aboard:${SR.pick}")) } }
                if (stage == 3 && t - at0 > 3f && SR.close && SR.busy == null && SR.lead == null) { at0 = t; if (fists.isEmpty()) stage = 4 else { val a = fists.removeFirst(); val was = SR.pick; if (a.startsWith("pick")) { if (SR.with(q!!, his) != b.me) problem("nobody knows he is with $his"); SR.tap = a } else { if (a.startsWith("talk") && was == his) problem("two at the same person"); SR.tap = a }; shot("coppia-a-terra-${a.substringBefore(':')}") } }
                if (stage in 3..4 && SR.lead != null) pic("a-terra-porta", 1.6f, 22); if (stage == 4 && SR.lead == null && t - at0 > 3f) { if (b.took.isEmpty()) problem("the prisoner never got to his launch: ${e.log}"); shot("coppia-a-terra-fine"); stage = 5; b.kept.remove("with"); SR.tap = "shut" }
                stage == 5 && SR.land == null && CR.deck != null }
            // his launch blows up with you in it, through your own eyes; then the same as you steer, from outside
            step("scoppio", 40f, { Controls.cameraMode = 2; bot!!.kept.clear(); bot!!.v = 6f }) { val b = bot!!; if (stage == 0 && t > 4f) { stage = 1; b.dead = true; b.v = 0f; at0 = t }; if (stage == 1) { pic("scoppio", 0.22f, 14); if (t - at0 > 0.8f && n >= 14) { stage = 2; b.dead = false; b.x = base[0]; b.y = base[1] } }; stage == 2 && !GameState.wrecked && t > 14f }
            step("scende", 30f, { CR.tapOff = true }) { !CR.riding && t > 6f }
            for (m in listOf(2, 0)) step("scoppio-mio-$m", 40f, { Controls.cameraMode = m; bot!!.crews.leave(); helm(0.5f, 0f) }) { if (stage == 0 && t > 4f) { stage = 1; boom = true; at0 = t }; if (stage == 1) pic("scoppio-mio-$m", 0.25f, 14); n >= 14 && !GameState.wrecked && t > 16f }
            step("basta", 20f, { bot!!.stop(); GameState.jobRequest = "-"; Settings.online = false }) { t > 5f }; val late = { q: Step -> listOf("a-terra", "scoppio", "scende", "scoppio-mio").any { q.name.startsWith("coppia-$it") } }; l.removeAll { q -> !q.name.startsWith("coppia-turno") && !q.name.startsWith("coppia-sale") && !q.name.startsWith("coppia-basta") && late(q) != fourth }; return l }
        step("poppa", 70f, { h0 = boat.heading }) { if (stage == 0 && t > 3f) { stage = 1; look(0.9f) }; pic("poppa", 2.5f, 5); if (n == 2 && stage == 1) { stage = 2; Controls.camPitchDelta = 0.7f }; if (n == 3 && stage == 2) { stage = 3; Controls.camPitchDelta = -0.7f }; n >= 5 }
        // the gun out: where it points stays put in the world while the boat goes round
        step("mira", 90f, { AR.tapDraw = true }) { val g = RR.gun; if (stage == 0 && g != null && g.up > 0.97f) { stage = 1; b0 = atan2(AR.barrel[1], AR.barrel[0]); h0 = boat.heading; at0 = t }; if (stage == 1) pic("mira", 1.6f, 4); if (stage == 1 && n >= 4) { stage = 2; val w = { a: Float -> com.blazebaal.venice.render.LiveBoats.wrap(a) }; val db = w(atan2(AR.barrel[1], AR.barrel[0]) - b0); val dh = w(boat.heading - h0); Log.i(TAG, "PAIR the boat turned $dh rad, the aim $db"); if (abs(dh) < 0.15f) problem("the boat hardly turned: $dh"); if (abs(db) > 0.05f) problem("the aim went with the boat: $db rad of $dh") }; stage == 2 }
        for (q in listOf(Arms[1], Arms[2])) step("arma-${q.id}", 90f, { A.carry(q); for (s in com.blazebaal.venice.core.Weapons.Slot.values()) com.blazebaal.venice.core.Weapons.atts.firstOrNull { it.slot == s && q in it.on && (s != com.blazebaal.venice.core.Weapons.Slot.OPTIC || it.id == (if (q == Arms[1]) "optic_holo" else "optic_scope4")) }?.let { a -> if (A.fittedIn(q, s) !== a) A.toggle(q, a) }; if (RR.arm != Arms[0]) A.tapSwap = true }) {
            if (stage == 0 && RR.gun?.arm == Arms[0] && RR.gun?.up!! > 0.9f) { stage = 1; A.tapSwap = true; at0 = t }; if (stage == 1) { pic("${q.id}-cambio", 0.28f, 4); if (n >= 4 && RR.gun?.arm == q && RR.gun!!.up > 0.95f) { stage = 2; at0 = t } }; if (stage == 2 && pic("${q.id}-anca", 1f, 5)) { RR.aimed = true; stage = 3 }; if (stage == 3 && t - at0 > 2.4f && pic("${q.id}-mirino", 0.1f, 6)) { stage = 33 }; if (stage == 33 && t - at0 > 2f) { RR.aimed = false; stage = 4; RR.gun?.keep(1) }
            if (stage == 4 && t - at0 > 0.8f) { stage = 5; AR.tapReload = true; at0 = t }; if (stage == 5) pic("${q.id}-ricarica", 0.45f, 11); n >= 11 }
        step("ripone", 30f, { AR.tapDraw = true }) { pic("ripone", 0.3f, 4); n >= 4 && RR.gun?.wanted != true }
        step("cabina", 60f, { CR.tapCabin = true }) { if (!CR.seated) pic("entra", 0.7f, 5); if (CR.near == com.blazebaal.venice.core.Spot.CABIN && CR.deck?.going == false && !CR.seated) CR.tapFeet = true; if (CR.seated && stage == 0) { stage = 1; at0 = t; n = 5; look(-0.9f) }; if (stage == 1) pic("cabina", 1.6f, 7); if (n >= 7 && stage == 1) { stage = 2; CL.lampSwitch(); PR.tapSiren = true; CL.speaker(0); at0 = t }; if (stage == 2) pic("cabina-faro", 1.8f, 9); if (n >= 9 && stage == 2) { stage = 3; if (bot!!.done.none { it.startsWith("SIREN") }) problem("the siren didn't get there: ${bot!!.done}"); if (bot!!.lamp == null) problem("nobody turned the lamp"); CL.lampSwitch(); PR.tapSiren = true; CR.tapFeet = true }; if (stage == 3 && CR.spot == com.blazebaal.venice.core.Spot.FEET && CR.deck != null) { stage = 4; CR.tapCabin = true }; stage == 4 && !CR.indoors && CR.deck?.going == false }
        // the radio, answered from the stern
        step("radio", 120f) { val o = PR.line?.open == true; if (o && stage == 0) { stage = 1; at0 = t }; if (stage == 1 && pic("radio", 1.2f, 1)) { stage = 2; PR.answer = 1 }; stage == 2 && bot!!.done.any { it == "ANSWER 1" } && t - at0 > 1.5f }
        for (mine in listOf(true, false)) { val who = if (mine) "io" else "lui"
            step("ferma-$who", 100f, { bot!!.v = 0f; bot!!.turn = 0f }) { val b = bot!!; if (stage == 0 && t > 4f) near(b.x, b.y)?.let { (id, p) -> val v = boats!!.catalog.variants[p[3].toInt()]; b.x = p[0] - sin(p[2]) * 9f; b.y = p[1] + cos(p[2]) * 9f; b.h = p[2]; b.after(id, v, p, com.blazebaal.venice.jobs.NpcPeople.of(id, v.hp.toInt(), v.len), false); stage = 1; at0 = t }
                if (stage == 1 && PR.run?.canOrder == true && t - at0 > 2f) { at0 = t; PR.tapOrder = true }; val r = b.run; if (stage == 1 && r != null && r.phase == PH.STOPPED) { stage = 2; val q = r.boat; b.x = q.x - sin(q.heading) * 4.3f; b.y = q.y + cos(q.heading) * 4.3f; b.h = q.heading; at0 = t }
                if (stage == 2 && t - at0 > 1f && PR.canBoard) { at0 = t; shot("coppia-fermo-$who"); if (mine) PR.tapBoard = true else { b.boarder = 0; b.run!!.board(b.x, b.y, b.h, 0f, ArrayList()) }; stage = 3 }; if (r == null && stage in 1..2 && b.gone?.phase == PH.LOST) stage = 0; stage == 3 }
            step("sale-$who", 150f, { if (!mine) { AR.tapDraw = true } }) { val r = PR.run; if (r != null && r.phase >= PH.BOARD) pic(if (mine) "sale-io" else "copro", 1.5f, 14); if (r != null && r.phase == PH.CHECK && stage == 0 && (PR.mineToBoard != mine)) { stage = 1; problem("the wrong one goes over: ${PR.boarder}") }; if (r?.phase == PH.CHECK && r.check != null && n >= 5 && stage < 2) { stage = 2; PR.tapAct = com.blazebaal.venice.core.PatrolCheck.Act.values().first { it.name.startsWith("BREATH") || it.name.startsWith("ALCO") || it.label.contains("Etilo", true) } }
                if (r?.check?.ask != null && t.toInt() % 3 == 0) PR.tapAnswer = 0; n >= 14 }
            // the handcuffs: the one who covered puts them on the second time
            step("manette-$who", 120f, { PR.tapVerdict = V }) { pic("manette-$who", 1.3f, 18); if (stage == 0 && t > 6f) { stage = 1; if (bot!!.boarder != W.me) problem("whoever said so isn't the one with the handcuffs") }; n >= 18 && bot!!.patient <= 0f }
            step("riparte-$who", 60f) { if (stage == 0) { stage = 1; if (RR.gun?.wanted == true) AR.tapDraw = true }; bot!!.run == null && t > 5f } }
        if (!second) { step("basta", 20f, { bot!!.stop(); GameState.jobRequest = "-"; Settings.online = false }) { t > 5f }; return l }; l.removeAll { q -> listOf("poppa", "mira", "arma-", "ripone", "cabina", "radio", "ferma-", "sale-io", "sale-lui", "manette-", "riparte-").any { q.name.startsWith("coppia-$it") } }
        step("scende", 40f, { CR.tapOff = true }) { !CR.riding && t > 6f }
        // ---- he rides with you
        step("sale-lui-da-me", 80f, { bot!!.let { it.v = 0f; it.x = boat.x + 10f; it.y = boat.y; it.crews.leave() }; Controls.cameraMode = 0; go(base[0], base[1], 0.3f) }) { val b = bot!!; if (stage == 0 && t > 8f) { stage = 1; b.crews.ask(W.me) }; if (CR.knock.isNotEmpty() && t > 9f) CR.tapYes = true; b.crews.state == com.blazebaal.venice.core.net.Crews.State.SEATED && CR.aboard.isNotEmpty() }
        step("con-lui", 90f, { helm(0.3f, 0.2f); look(2.4f); bot!!.lit = 2; bot!!.kept["gun"] = byteArrayOf(2, 0, 0, 0, 0, 0, 0, 0, 0, 5, 7); bot!!.body = com.blazebaal.venice.core.net.MateBody(com.blazebaal.venice.core.Spot.FEET, -1.95f, 0.5f, 0.36f, 1.2f, 1.2f, 0f, com.blazebaal.venice.core.net.MateBody.HELMET or com.blazebaal.venice.core.net.MateBody.ARMOUR) }) { val b = bot!!; pic("con-lui", 1.6f, 14); if (n == 2) { b.gun = Arms[2]; b.fit = com.blazebaal.venice.core.Weapons.mask(listOfNotNull(com.blazebaal.venice.core.Weapons.att("optic_scope8"), com.blazebaal.venice.core.Weapons.att("muzzle_suppressor"))); b.yaw = 1.2f }; b.up = (b.up + (if (b.gun != null) dt else -dt) / 0.5f).coerceIn(0f, 1f); if (n in 6..7) b.gun = Arms[1]; if (n == 8 && stage == 0) { stage = 1; b.gun = null; Controls.cameraMode = 2; look(2.6f) }; if (n == 10 && stage == 1) { stage = 2; b.gun = Arms[0] }; if (n == 11 && stage == 2) { stage = 3; b.body = com.blazebaal.venice.core.net.MateBody(com.blazebaal.venice.core.Spot.CABIN, 0.1f, 0.06f, 0.36f, 0f, 0.8f, 0.1f, 0); b.gun = null; look(-2.0f) }; if (n == 13 && stage == 3) { stage = 4; b.act(D.getValue("SIREN")); b.body = null }; n >= 14 && t - at0 > 1.5f }
        step("comanda", 30f) { val b = bot!!; if (stage == 0) { stage = 1; if (!PR.freeSiren) problem("his siren isn't on"); b.act(D.getValue("SIREN")); if (b.states < 3) problem("he hears nothing: ${b.states} ${b.faults}") }; helm(0f, 0f); t > 6f }
        step("fermo-mio", 240f, { Controls.cameraMode = 0; val w = water(-330f, 380f); go(w[0], w[1], 0.7f) }) { val b = bot!!; val r = PR.run; if (r == null && t > 12f && t - at0 > 4f) { at0 = t; PR.testLock()?.let { k -> if (k.dist > 26f) { val w = water(k.x - cos(k.pose[2]) * 16f, k.y - sin(k.pose[2]) * 16f); go(w[0], w[1], k.pose[2]) } else b.act(D.getValue("STOP"), k.id) } }
            if (r?.phase == PH.STOPPED && t - at0 > 2f) { at0 = t; val q = r.boat; val w = water(q.x - sin(q.heading) * 4.5f, q.y + cos(q.heading) * 4.5f); go(w[0], w[1], q.heading) }; if (b.state?.canBoard == true && r?.phase == PH.STOPPED && t - at0 > 0.8f) b.act(D.getValue("BOARD")); r?.phase == PH.CHECK && r.check != null }
        step("lui-sale", 150f, { Controls.cameraMode = 2; look(2.3f) }) { val b = bot!!; pic("lui-sale", 1.6f, 9); if (stage == 0 && n >= 4) { stage = 1; if (PR.boarder != b.me) problem("it isn't he who goes"); b.act(D.getValue("ACT"), 0) }; if (n == 6 && stage == 1) { stage = 2; Controls.cameraMode = 0 }; val q = b.state?.run?.check?.log?.size ?: -1; if (n >= 9 && stage == 2) { stage = 3; if (q < 1) problem("he sees nothing of the check: $q ${b.faults}"); if (PR.away) problem("the wheel is empty") }; stage == 3 }
        step("lui-ammanetta", 150f, { bot!!.act(D.getValue("VERDICT"), V.ordinal) }) { pic("lui-ammanetta", 1.5f, 14); n >= 14 && (PR.run == null || t > 60f) }
        // rounds into your own launch: the holes on its sides and its panes, from outside and from the wheel
        step("fori", 90f, { helm(0f, 0f); Controls.cameraMode = 0; look(1.35f) }) { val AO = com.blazebaal.venice.jobs.ArmedRun.out; if (stage < 5 && t > 1f + stage * 1.5f) { stage++; val c = cos(boat.heading); val s = sin(boat.heading); fun w(x: Float, y: Float, z: Float) = floatArrayOf(boat.x + c * x - s * y, boat.y + s * x + c * y, z)
                for (k in 0..3) { val y = if (k % 2 == 0) 16f else -16f; val f = w(-6f + 5f * k, y, 1.5f); val g = if (k == 3) w(0.2f + 0.25f * stage, 0f, 1.45f) else w(-2.4f + 1.1f * stage, 0f, 0.35f + 0.28f * k); AO.add(com.blazebaal.venice.core.Armed.Ev.Hit(com.blazebaal.venice.core.Armed.On.MINE, g[0], g[1], g[2], 0f, 0f, 1f, false, f)) }; at0 = t }
            if (stage >= 5) { val c = cos(boat.heading); val q = sin(boat.heading); fun w(x: Float, y: Float, z: Float) = floatArrayOf(boat.x + c * x - q * y, boat.y + q * x + c * y, z)
                fun eye(a: FloatArray, b: FloatArray) { com.blazebaal.venice.jobs.RaidRun.watch = a + b }
                when (n) { 0 -> eye(w(0.5f, 3.6f, 1.5f), w(0.3f, 0f, 0.9f)); 1 -> eye(w(0.5f, -3.6f, 1.5f), w(0.3f, 0f, 0.9f)); 2 -> eye(w(1.3f, 2.1f, 1.7f), w(0.6f, 0.9f, 1.3f)); 3 -> eye(w(-1.0f, -2.0f, 1.0f), w(-0.8f, -1.2f, 0.6f)); 4 -> eye(w(2.6f, 1.9f, 1.0f), w(1.8f, 1.2f, 0.6f)); else -> eye(w(-0.2f, 0.1f, 1.55f), w(0.6f, 0.95f, 1.4f)) }
                if (t - at0 > 2f) pic("fori", 2.2f, 6) }; if (n >= 6) com.blazebaal.venice.jobs.RaidRun.watch = null; if (n >= 6 && t - at0 > 1f) { Log.i(TAG, "HOLES $holes"); if (holes.startsWith("0") || "laid" !in holes) problem("no holes in the launch: $holes") }; n >= 6 && t - at0 > 1f }
        step("fine", 40f, { bot!!.stop(); GameState.jobRequest = "-"; Settings.online = false }) { t > 7f }
        // ---- the armoury: every weapon as it comes, then with all that fits on it
        for (q in Arms) { step("armeria-${q.id}", 40f, { Controls.screen = Screen.ARMORY; com.blazebaal.venice.ui.ArmoryView.show(q) }) { if (t > 3f) pic("armeria-${q.id}", 1f, 2); if (n == 2 && stage == 0) { stage = 1; com.blazebaal.venice.ui.ArmoryView.let { it.slot = com.blazebaal.venice.core.Weapons.Slot.OPTIC; it.preview = com.blazebaal.venice.core.Weapons.atts.lastOrNull { a -> a.slot == com.blazebaal.venice.core.Weapons.Slot.OPTIC && q in a.on }; it.yaw = -0.7f; it.pitch = 0.3f }; at0 = t }; if (stage == 1) pic("armeria-${q.id}", 1.5f, 4); n >= 4 && t - at0 > 1f } }
        step("armeria-chiudi", 10f, { Controls.screen = Screen.NONE }) { frames > 3 }
        val SV = com.blazebaal.venice.jobs.StationVisit; val S = com.blazebaal.venice.core.Station
        for ((id, site) in listOf("hq" to S.HQ, "sl" to S.SAN_MARCO)) { step("$id-entra", 240f, { if (!SV.enter(site)) problem("cannot go in: ${SV.mayEnter()}") }) { SV.inside && t > 6f }
            step("parete-$id", 90f, { SV.goRoom = "armeria" }) { val w = A.wallOf(id)!!; if (t > 3.5f && SV.crew?.plan?.id != id) { problem("not in the armoury: ${SV.crew?.plan?.id}"); true } else { if (t > 3.5f) { val y = w[2] + PI.toFloat() + (if (n == 1) 0.4f else 0f); if (stage != n + 1) { stage = n + 1; SV.you.put(w[0] + cos(w[2]) * 1.5f, w[1] + sin(w[2]) * 1.5f, y) }; pic("parete-$id", 2f, 2); if (n == 1 && t - at0 > 1.5f && SV.aim?.kind != "arms") problem("the wall isn't what one looks at: ${SV.aim?.kind}") }; n >= 2 && t - at0 > 1f } }
            step("$id-esce", 60f, { SV.tapExit = true }) { !SV.on && t > 4f } }
        return l
    }
    /** a boat of the traffic stopped, checked and let go: the same boat with the same people the whole time, never away from the picture, never a jump */
    private fun letGo(): List<Step> {
        val l = ArrayList<Step>(); val PR = com.blazebaal.venice.jobs.PoliceRun; var n = 0; var at0 = 0f; var id = -1; val was = FloatArray(3); var had = false; var out = 0; var most = 0f; var whenJ = ""; var lastT = 0f
        // where it is drawn this frame, whoever has it
        fun follow() { val mb = boats ?: return; if (id < 0) return; val ids = mb.trafficIds; var i = ids.indexOf(id); if (i < 0 && mb.sameAs == id) i = ids.indexOf(990001); if (i < 0 || i >= mb.traffic.size) { if (had && hypot(was[0] - boat.x, was[1] - boat.y) < 250f) { out++; Log.i(TAG, "LETGO not there, phase ${PR.run?.phase}") }; return }
            val p = mb.traffic[i]; if (had) { val j = hypot(p[0] - was[0], p[1] - was[1]) - (abs(p[4]) + 1f) * (t - lastT).coerceIn(0f, 0.5f); if (j > most) { most = j; whenJ = "${PR.run?.phase} at ${p[4]} m/s, ${t - lastT} s after" } }; was[0] = p[0]; was[1] = p[1]; had = true; lastT = t }
        l += Step("rilascio-turno", 120f, { Controls.menuContext = false; Controls.screen = Screen.NONE; Settings.tutorial = false; Settings.showFps = true; Controls.cameraMode = 0; helm(0f, 0f); com.blazebaal.venice.live.Weather.override = 1; GameState.hourOverride = 11f; GameState.jobRequest = "polizia" }) { t > 10f && PR.radio != null && cast() }
        for (round in 0..1) {
            l += Step("rilascio-cerca-$round", 240f, { id = -1; had = false; helm(0f, 0f); val w = water(-330f, 380f); go(w[0], w[1], 0.7f); at0 = 0f }) {
                if (PR.run == null && t > 12f && t - at0 > 4f) { at0 = t; PR.testLock()?.let { k -> if (k.dist > 26f) { val w = water(k.x - cos(k.pose[2]) * 16f, k.y - sin(k.pose[2]) * 16f); go(w[0], w[1], k.pose[2]) } else PR.tapStop = true } }
                val r = PR.run; if (r != null) { id = r.call.npc; follow() }; r?.phase == PH.STOPPED || r?.phase == PH.FLEE || r?.phase == PH.LOST }
            l += Step("rilascio-accosta-$round", 90f, { at0 = 0f }) { follow(); val r = PR.run; if (r == null) true else { if (r.phase == PH.STOPPED && t - at0 > 2f) { at0 = t; val b = r.boat; val w = water(b.x - sin(b.heading) * 4.5f, b.y + cos(b.heading) * 4.5f); go(w[0], w[1], b.heading) }; if (PR.canBoard && t - at0 > 0.8f) PR.tapBoard = true; r.phase == PH.CHECK && r.check != null } }
            l += Step("rilascio-via-$round", 150f, { n = 0; at0 = 0f; lastT = 0f }) { follow(); val r = PR.run; if (r?.phase == PH.CHECK && t > 5f) { r.check?.ask?.let { r.check?.answer(0) }; PR.tapVerdict = com.blazebaal.venice.core.PatrolCheck.Verdict.RELEASE }
                if (t - at0 > 1.4f && n < 20 && t > 4f) { at0 = t; n++; shot("rilascio-$round-$n") }; val done = r == null && t > 25f && n >= 14; if (done || t > 145f) { if (id >= 0) { Log.i(TAG, "LETGO round $round boat $id: $out frames without it, the biggest jump $most m"); if (out > 0) problem("the boat let go wasn't there for $out frames"); if (most > 1.5f) problem("it jumped $most m, $whenJ") } else problem("nobody was stopped") }; done || t > 146f }
        }
        l += Step("rilascio-fine", 30f, { GameState.jobRequest = "-" }) { t > 6f }
        return l
    }
    /** the power tilt of your own motor, and between two players */
    private fun motor(): List<Step> {
        val l = ArrayList<Step>(); var n = 0
        l += Step("motore-inizio", 60f, { Controls.menuContext = false; Controls.screen = Screen.NONE; GameState.hourOverride = 11f; com.blazebaal.venice.live.Weather.override = 1; Settings.showFps = true; Settings.tutorial = false; Controls.cameraMode = 0 }) { t > 6f }
        // your own motor: trimmed out, tilted while the engine runs, back in the water
        for ((g, q) in listOf(100 to 0, 100 to 45, 100 to 100, 30 to 0).withIndex()) l += Step("motore-$g", 60f, { n = 0; if (g == 0) { val w = at(45.42780, 12.33000); go(w[0], w[1], 0f) }; Controls.engineOn = true; Controls.trimPct = q.first; Controls.tiltPct = q.second }) {
            helm(if (g == 2) 0.6f else 0f, 0.55f); if (n == 0 && t > 7f) { shot("motore-$g"); Log.i(TAG, "PROP trim ${q.first} tilt ${q.second}: cover ${boat.propCover} air ${boat.ventilation} speed ${boat.surge} turn ${boat.yawRate}"); n = 1 }; if (n == 1) { boat.let { b -> val c = kotlin.math.cos(b.heading); val o = kotlin.math.sin(b.heading); com.blazebaal.venice.core.FuelBoats.view = floatArrayOf(b.x - c * 5.2f - o * 2.2f, b.y - o * 5.2f + c * 2.2f, 1.7f, b.x - c * 2.6f, b.y - o * 2.6f, 0.2f) }; if (t > 9f) { shot("motore-$g-vicino"); n = 2 } }
            if (n == 2 && t > 9.6f) { com.blazebaal.venice.core.FuelBoats.view = null; helm(0f, 0f); true } else false }
        // and between two players: each sees the other's motor lifted, on the real server
        var bot: Bot? = null; val got = ArrayList<Pair<Int, FloatArray>>()
        l += Step("motore-due", 90f, { n = 0; com.blazebaal.venice.core.net.Online.room = "p-t"; Settings.online = true; bot = Bot("Alvise", "p-t"); Controls.engineOn = true; Controls.trimPct = 100; Controls.tiltPct = 100; helm(0f, 0f) }) {
            val b = bot!!; b.post.pump(); val c = kotlin.math.cos(boat.heading); val o = kotlin.math.sin(boat.heading); b.net.state(boat.x + c * 1.5f - o * 5f, boat.y + o * 1.5f + c * 5f, 0f, boat.heading, 0f, 0f, 0f, if (t < 45f) 1.9f else 0.3f, 0f, 0)
            got.clear(); b.net.players.sample(b.net.serverNow() - 150.0, got); val me = got.firstOrNull()?.second
            com.blazebaal.venice.core.FuelBoats.view = floatArrayOf(boat.x - c * 6.5f - o * 3f, boat.y - o * 6.5f + c * 3f, 2.6f, boat.x - o * 2.4f, boat.y - o * 0.4f + c * 2.4f, 0.4f)
            if (n == 0 && t > 25f && me != null && me[7] > 1.8f) { shot("motore-due-su"); Log.i(TAG, "PROP the other sees my motor at ${me[7]}"); n = 1 }; if (n == 1 && t > 60f) { shot("motore-due-giu"); n = 2 }; if (t > 85f) problem("the other never saw my motor: ${me?.toList()} ${b.net.status}")
            if (n == 2 && t > 62f || t > 86f) { com.blazebaal.venice.core.FuelBoats.view = null; Settings.online = false; b.stop(); Controls.tiltPct = 0; Controls.trimPct = 30; true } else false }
        return l
    }
    /** the armoury: every weapon as the town's light had it and in its own, then with its attachments and finishes; the rack in the cabin, the helmet and the vest on you; each gun at the wheel,
     *  at its sights, its lamp and its laser by night */
    private fun armoury(): List<Step> {
        val l = ArrayList<Step>(); var n = 0; var at0 = 0f; var stage = 0; val A = com.blazebaal.venice.jobs.Armory; val PR = com.blazebaal.venice.jobs.PoliceRun; val RR = com.blazebaal.venice.jobs.RaidRun; val AR = com.blazebaal.venice.jobs.ArmedRun; val V = com.blazebaal.venice.ui.ArmoryView; val W = com.blazebaal.venice.core.Weapons; val L = com.blazebaal.venice.core.GunLook; val G = com.blazebaal.venice.render.GunPaint; val Arms = com.blazebaal.venice.core.Arm.values()
        fun step(name: String, limit: Float, enter: () -> Unit = {}, f: () -> Boolean) { l += Step("armerie-$name", limit, { n = 0; at0 = 0f; stage = 0; enter() }) { val ok = f(); if (!ok && t > limit - 1.5f) { problem("not finished: stage $stage n $n gun ${RR.gun?.arm} ${RR.gun?.up}"); true } else ok } }
        fun pic(q: String, every: Float, most: Int): Boolean { if (t - at0 < every || n >= most) return false; at0 = t; n++; shot("armerie-$q-$n"); return true }
        fun wear(q: com.blazebaal.venice.core.Arm, ids: List<String>) { for (a in A.fitted(q)) A.toggle(q, a); for (i in ids) W.att(i)?.let { if (q in it.on) A.toggle(q, it) } }
        step("turno", 120f, { Settings.character = Look("rb_m01").encode(); Settings.nameChosen = true; Settings.tutorial = false; Settings.showFps = true; Controls.menuContext = false; Controls.screen = Screen.NONE; Controls.cameraMode = 0; com.blazebaal.venice.live.Weather.override = 1; GameState.hourOverride = 11f; GameState.jobRequest = "polizia"; val w = water(-483f, 735f); go(w[0], w[1], 5.76f) }) {
            if (PR.on && t > 10f && stage == 0) { stage = 1; PR.test = "ferma"; RR.film(90); com.blazebaal.venice.jobs.Jobs.credit(200000f); for (q in Arms) A.buy(q.id); for (q in W.atts) A.buy(q.id); for (q in L.skins) A.buy(q.own); A.drawn = true; if (L.skins.any { !A.has(it.own) }) problem("a finish can't be bought") }; stage == 1 && t > 14f }
        val on = mapOf(Arms[0] to listOf("optic_reddot", "side_laser_light", "muzzle_comp"), Arms[1] to listOf("optic_holo", "under_grip", "mag_drum", "side_light_spot", "stock_heavy"), Arms[2] to listOf("optic_scope8", "muzzle_suppressor", "side_laser_green", "under_angled"))
        for (q in Arms) { for (old in listOf(true, false)) step("${if (old) "prima" else "dopo"}-${q.id}", 40f, { wear(q, emptyList()); A.paint(q, L.skins[0]); G.plain = old; V.aboard = false; Controls.screen = Screen.ARMORY; V.show(q) }) { V.yaw = if (n == 0) 0.35f else -0.75f; V.pitch = if (n == 0) 0.12f else 0.35f; if (t > 3f) pic("${if (old) "prima" else "dopo"}-${q.id}", 1.2f, 2); n >= 2 }
            step("tutto-${q.id}", 60f, { G.plain = false; wear(q, on.getValue(q)); V.show(q); V.skins = true }) { V.yaw = 0.35f; val s = L.skins[1 + (n * 3 + q.ordinal) % (L.skins.size - 1)]; if (V.look !== s) { V.look = s; at0 = t }; if (t > 3f) pic("tutto-${q.id}", 2f, 4); n >= 4 } }
        step("finiture", 60f, { V.show(Arms[1]); V.skins = true }) { val s = L.skins[(n + 1).coerceAtMost(12)]; if (V.look !== s) { V.look = s; at0 = t }; pic("finiture", 1.6f, 12); n >= 12 }
        // aboard: the rack behind the wheel, what hangs beside it, on you
        step("bordo", 40f, { Controls.screen = Screen.NONE; V.show(Arms[1]); A.carry(Arms[1]); A.paint(Arms[1], L.skin("marea")); A.paint(Arms[0], L.skin("doge")); A.paint(Arms[2], L.skin("bricola")) }) { if (stage == 0 && t > 2f) { stage = 1; if (!A.atRack) problem("no way to the rack: speed ${GameState.speedKmh}"); A.openRack(); at0 = t }; if (stage == 1 && t > 4f) pic("bordo", 1.5f, 1); if (n == 1 && stage == 1) { stage = 2; A.helmet = true; A.vest = true; at0 = t }; if (stage == 2) pic("bordo", 1.2f, 2); n >= 2 }
        step("addosso", 50f, { Controls.screen = Screen.NONE; Controls.cameraMode = 0; helm(0f, 0f) }) { val c = cos(boat.heading); val s = sin(boat.heading); fun w(x: Float, y: Float, z: Float) = floatArrayOf(boat.x + c * x - s * y, boat.y + s * x + c * y, z)
            RR.watch = when (n) { 0 -> w(1.55f, 0.35f, 1.62f) + w(0.4f, 0.44f, 1.38f); 1 -> w(0.75f, 2.1f, 1.6f) + w(0.4f, 0.44f, 1.35f); 2 -> w(-0.75f, 0.15f, 1.6f) + w(0.4f, 0.44f, 1.35f); else -> w(-1.9f, 0.1f, 1.6f) + w(-0.5f, -0.44f, 1.1f) }; if (t > 4f) pic("addosso", 1.6f, 4); if (n >= 4) RR.watch = null; n >= 4 }
        for (q in Arms) { step("mano-${q.id}", 90f, { Controls.cameraMode = 2; wear(q, on.getValue(q)); if (q.long) A.carry(q); RR.arm = q; AR.tapDraw = true }) { if (stage == 0 && RR.gun?.arm == q && RR.gun!!.up > 0.97f) { stage = 1; at0 = t }; if (stage == 1) pic("mano-${q.id}", 1f, 2); if (n == 2 && stage == 1) { stage = 2; RR.aimed = true; at0 = t }; if (stage == 2 && t - at0 > 0.8f) pic("mano-${q.id}", 0.8f, 4); if (n == 4 && stage == 2) { stage = 3; RR.aimed = false; val s = sin(boat.heading); val c = cos(boat.heading); Controls.cameraMode = 0; RR.watch = floatArrayOf(boat.x + c * 2.6f - s * 1.7f, boat.y + s * 2.6f + c * 1.7f, 1.8f, boat.x + c * 0.6f - s * 0.4f, boat.y + s * 0.6f + c * 0.4f, 1.35f); at0 = t }; if (stage == 3) pic("mano-${q.id}", 1.4f, 6); if (n >= 6) RR.watch = null; n >= 6 }
            step("via-${q.id}", 20f, { AR.tapDraw = true; Controls.cameraMode = 2 }) { (RR.gun?.up ?: 0f) <= 0.02f } }
        // by night: the lamps and the lasers, one after the other, on a wall
        for (id in listOf("side_light", "side_light_wide", "side_light_spot", "side_laser_green", "side_laser_light")) step("notte-$id", 60f, { GameState.hourOverride = 22.5f; Controls.cameraMode = 2; Controls.lightsOn = false; wear(Arms[1], listOf(id)); A.carry(Arms[1]); RR.arm = Arms[1]; if (RR.gun?.wanted != true) AR.tapDraw = true }) { if ((RR.gun?.up ?: 0f) > 0.97f && t > 4f) pic("notte-$id", 1f, 1); n >= 1 }
        // rounds through your own windscreen: holes, cracks, and then it goes; the pieces on the dashboard and the foredeck
        val WL = com.blazebaal.venice.core.WindscreenLife; step("vetro", 90f, { GameState.hourOverride = 11f; com.blazebaal.venice.jobs.PaneLink.mend(); Controls.cameraMode = 2; wear(Arms[0], emptyList()); RR.arm = Arms[0] }) { val e = AR.eye; val b = AR.barrel; if (stage == 0 && RR.gun?.wanted != true && t > 2f && t - at0 > 1f) { at0 = t; AR.tapDraw = true }
            if (stage < 12 && (RR.gun?.up ?: 0f) > 0.97f && RR.gun?.arm == Arms[0] && !e[0].isNaN() && t - at0 > 1.1f) { at0 = t; val u = 0.16f * sin(stage * 2.3f); val v = 0.07f * cos(stage * 1.7f) + 0.03f; val d = floatArrayOf(b[0] - b[1] * u, b[1] + b[0] * u, b[2] + v); val q = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]); for (i in 0..2) d[i] /= q; if (!WL.gone(0)) { AR.through(e.copyOf(), d, 60f, 1f); stage++ } else stage = 12 }
            if (stage in 1..12 && n < 12 && t - at0 > 0.45f) { if (n < stage) { n++; shot("armerie-vetro-$n") } }; if (stage == 12 && t - at0 > 3f) { stage = 13; if (!WL.gone(0)) problem("the windscreen holds: version ${WL.version}"); shot("armerie-vetro-dentro"); val c = cos(boat.heading); val s = sin(boat.heading); Controls.cameraMode = 0; RR.watch = floatArrayOf(boat.x + c * 4.2f - s * 1.3f, boat.y + s * 4.2f + c * 1.3f, 2.5f, boat.x + c * 1.7f, boat.y + s * 1.7f, 1.25f); at0 = t }; if (stage == 13 && t - at0 > 2f) { shot("armerie-vetro-fuori"); RR.watch = null; stage = 14 }; stage == 14 }
        step("fine", 15f, { GameState.hourOverride = 11f; if (RR.gun?.wanted == true) AR.tapDraw = true; A.drawn = false; A.helmet = false; A.vest = false }) { t > 3f }
        return l
    }
    /** the pistol at the wheel through your own eyes and from outside: ahead, at the sights, to both sides, reloading */
    private fun guns(): List<Step> {
        val l = ArrayList<Step>(); var n = 0; var at0 = 0f; val AR = com.blazebaal.venice.jobs.ArmedRun; val PR = com.blazebaal.venice.jobs.PoliceRun; val RR = com.blazebaal.venice.jobs.RaidRun; var looked = 0f
        fun face(a: Float) { Controls.camYawDelta += (a - looked) / max(0.05f, Settings.cameraSensitivity); looked = a }
        for ((who, all) in listOf("rb_m01" to true, "mhp_ada" to false)) {
        l += Step("armi-inizio-$who", 90f, { Settings.character = Look(who).encode(); Controls.menuContext = false; Controls.screen = Screen.NONE; Settings.tutorial = false; GameState.hourOverride = 11f; com.blazebaal.venice.live.Weather.override = 1; GameState.jobRequest = "polizia" }) { PR.on && t > 8f }
        l += Step("armi-estrae-$who", 150f, { n = 0; PR.test = "ferma"; Controls.cameraMode = 2; val w = water(-483f, 735f); go(w[0], w[1], 5.76f) }) { val a = AR.a
            if (t > 7f && a == null && n == 0) { n = 1; PR.test = "spari" }; if (a != null && !a.gun.wanted && AR.canDraw) AR.tapDraw = true; if (a != null && a.gun.up in 0.05f..0.95f && n < 5) { n++; shot("armi-$who-estrae-$n") }; a != null && a.gun.up > 0.99f }
        val looks = listOf("avanti" to 0f, "mirino" to 0f, "sinistra" to 0.8f, "sinistra2" to 1.6f, "destra" to -0.8f, "destra2" to -1.5f)
        for (m in listOf(2, 0)) for ((k, y) in looks) { if (m == 0 && k == "mirino" || !all && (m == 0 || k == "sinistra2")) continue; l += Step("armi-$who-$m-$k", 30f, { n = 0; Controls.cameraMode = m; RR.aimed = k == "mirino"; face(y); AR.a?.gun?.let { if (it.wanted) it.yaw = y } }) { AR.a?.gun?.let { if (!it.wanted) AR.tapDraw = true }; if (t > 3.5f && n == 0) { n = 1; if (AR.a == null) problem("the chase is over"); shot("armi-$who-$m-$k") }; n == 1 && t > 4f } }
        l += Step("armi-ricarica-$who", 40f, { n = 0; at0 = 0f; Controls.cameraMode = 2; RR.aimed = false; face(0f) }) { val g = AR.a?.gun; if (g != null && g.rounds == g.mag && t > 1.5f) AR.tapFire = 1; if (g != null && g.rounds < g.mag && g.reload < 0f && n == 0 && t > 2.5f) { AR.tapReload = true; n = 1 }; if (g != null && g.reload > 0.15f && n in 1..7 && t - at0 > 0.12f) { at0 = t; shot("armi-$who-ricarica-$n"); n++ }; n > 7 || t > 30f }
        l += Step("armi-fine-$who", 10f, { PR.test = "ferma" }) { frames > 4 } }
        return l
    }
    /** the tow, from where they were arrested to the station's door: what it looks like at every stage (core/Convoy) */
    private fun tow(): List<Step> {
        val l = ArrayList<Step>(); val PR = com.blazebaal.venice.jobs.PoliceRun; val RR = com.blazebaal.venice.jobs.RaidRun; var id = 0; var at0 = 0f; val o = FloatArray(4); val c = FloatArray(6); val last = HashMap<String, Int>()
        val s = com.blazebaal.venice.core.Station.SAN_MARCO
        l += Step("traino-inizio", 90f, { Settings.character = Look("rb_m01").encode(); Controls.menuContext = false; Controls.screen = Screen.NONE; Settings.tutorial = false; GameState.hourOverride = 11f; com.blazebaal.venice.live.Weather.override = 1; GameState.jobRequest = "polizia" }) { PR.on && t > 8f }
        l += Step("traino-parte", 60f, { PR.test = "ferma"; Controls.cameraMode = 0; id = 0; at0 = 0f; val w = water(s.wx(60f, 60f), s.wy(60f, 60f)); go(w[0] + 14f, w[1], 0f) }) { if (t > 6f && id == 0) { val w = water(s.wx(60f, 60f), s.wy(60f, 60f)); for (k in 0..7) if (id == 0) id = RR.filmTow(w[0] + 9f * (k % 3 - 1), w[1] + 9f * (k / 3 - 1), k * 0.785f); if (id == 0) problem("no tow from here") }; id != 0 && RR.tows?.job(id)?.ways?.isNotEmpty() == true }
        l += Step("traino", 420f, { at0 = 0f }) {
            val j = RR.tows?.job(id); val w = j?.ways?.firstOrNull { it.prizes.isNotEmpty() }; if (j == null || w == null) { RR.watch = null; return@Step t > 5f }
            val q = w.time(com.blazebaal.venice.core.net.Wire.now()); w.pose(0, q, o); val ph = w.phase(q); val site = ph >= com.blazebaal.venice.core.Convoy.Phase.MOOR && ph != com.blazebaal.venice.core.Convoy.Phase.OUT
            if (site) { val a = if (ph == com.blazebaal.venice.core.Convoy.Phase.ASHORE && q > w.moored + 22f) floatArrayOf(-3f, 5.5f, 3.4f, -4.5f, -4f, 1.6f) else floatArrayOf(-15f, 6.5f, 4.2f, 2f, 1.5f, 1f); c[0] = s.wx(a[0], a[1]); c[1] = s.wy(a[0], a[1]); c[2] = a[2]; c[3] = s.wx(a[3], a[4]); c[4] = s.wy(a[3], a[4]); c[5] = a[5] }
            else { val h = o[2]; val back = if (ph == com.blazebaal.venice.core.Convoy.Phase.OUT) 9f else 13f; c[0] = o[0] - cos(h) * back + sin(h) * 2.2f; c[1] = o[1] - sin(h) * back - cos(h) * 2.2f; c[2] = 4.6f; c[3] = o[0] - cos(h) * 4f; c[4] = o[1] - sin(h) * 4f; c[5] = 0.8f }
            RR.watch = c; val n = last[ph.name] ?: 0; val every = if (ph == com.blazebaal.venice.core.Convoy.Phase.ASHORE) 2.2f else 5f
            if (t - at0 > every && n < (if (ph == com.blazebaal.venice.core.Convoy.Phase.ASHORE) 16 else 6)) { at0 = t; last[ph.name] = n + 1; shot("traino-${ph.name.lowercase()}-${n + 1}") }
            ph == com.blazebaal.venice.core.Convoy.Phase.DONE || (last["OUT"] ?: 0) >= 3 }
        l += Step("traino-fine", 10f, { RR.watch = null; PR.test = "ferma" }) { frames > 4 }
        return l
    }
    private fun jobs(only: String): List<Step> {
        if (only == "memoria") return memoryTour()
        if (only == "avvii") return starts()
        if (only == "parabordi") return fenders()
        if (only == "flap") return flaps()
        if (only == "note") return notes()
        if (only == "fretta") return hurried()
        if (only == "luoghi" || only == "luoghir") return places(only == "luoghi")
        if (only.startsWith("canali")) return canals(only.removePrefix("canali"))
        if (only == "vita") return lifecycle()
        if (only == "station" || only == "liberta") return stationSurvey(only == "liberta")
        if (only == "citta" || only == "cittar") return town(only == "citta"); val sets = mapOf("cittaf" to "vetrina-giorno banco pescheria", "cittag" to "riva piazzetta-giorno vin-giorno", "cittah" to "cannaregio misericordia zattere-giorno", "cittai" to "murano-giorno muranovetri vetrina-sera", "cittal" to "lido giudecca", "cittam" to "molo schiavoni erbaria ponte"); sets[only]?.let { l -> return town(false).filter { q -> q.name == "citta-pronti" || q.name == "citta-fine" || l.split(" ").any { q.name.startsWith("citta-$it") } } }
        if (only == "imbarco") return town(false).filter { it.name in setOf("citta-pronti", "citta-ponte-giorno", "citta-imbarco", "citta-costo-vin", "citta-costo-molo", "citta-fine") }
        if (only == "pagine") return lifecycle(true)
        if (only == "pioggia" || only == "pioggias") return rain(only == "pioggias")
        if (only == "camere") return cameras()
        if (only == "stanze") return stationRooms()
        if (only == "eventi") return events()
        if (only == "sala") return room()
        if (only == "insieme") return together()
        if (only == "traffico") return traffic()
        if (only == "volanti") return volanti()
        if (only == "equipaggi") return aboard()
        if (only == "coppia") return pair()
        if (only == "coppiab") return pair(true)
        if (only == "coppiac") return pair(false, true)
        if (only == "coppiae") return pair(fifth = true)
        if (only == "coppiag") return pair(sixth = true)
        if (only == "scafi") return ownHulls()
        if (only == "coppiaf") return pair(fifth = true).filter { q -> listOf("e-cabina", "e-mira", "e-vetro", "e-scoppio", "e-panca", "e-ferito", "e-falco", "e-ambulanza").none { q.name == "coppia-$it" } }
        if (only == "armerie") return armoury()
        if (only == "coppiad") return pair(false, true, true)
        if (only == "motore") return motor()
        if (only == "rilascio") return letGo()
        if (only == "gare") return races()
        if (only == "garefoto") return raceCards()
        if (only == "armi") return guns()
        if (only == "traino") return tow()
        val JB = com.blazebaal.venice.jobs.JobBook; val l = ArrayList<Step>()
        fun hold(n: String, sec: Float = 3f, limit: Float = 90f, ready: () -> Boolean, each: () -> Unit = {}, enter: () -> Unit = {}) {
            l += Step(n, limit, { shotAt = 0L; enter() }) {
                each()
                if (shotAt == 0L && ready()) { shotAt = System.nanoTime(); shot(n) }
                shotAt != 0L && System.nanoTime() - shotAt > (sec * 1e9f).toLong()
            }
        }
        val all = listOf("taxi", "pesca", "traghetto", "polizia", "ambulanza", "merci"); val menu = only.isEmpty() || only == "menu"
        val arm = only == "armati"; val sta = only == "stazioni"; val fb = only == "barche"; val rap = only == "rapina"; val ids = if (only.isEmpty()) all else if (arm || sta || fb || rap) listOf("polizia") else all.filter { it == only }
        if (only == "confronto") return compare()
        val lagoon = at(45.42650, 12.35200)                                // the open water south of San Marco, room to run
        l += Step("pronti", 90f, { Settings.character = Look("rb_m01").encode(); Settings.damage = true; Settings.showFps = true; Controls.screen = Screen.NONE; GameState.hourOverride = 15f }) { frames > 25 && !GameState.loading }
        if (menu) for (id in all) hold("lavori-$id", 3.5f, ready = { frames > 24 }) { Controls.screen = Screen.JOBS; jobsCard = id }
        if (menu) for ((id, tr) in listOf("polizia" to 0, "pesca" to 1, "merci" to 2)) hold("potenzia-$id", 3f, ready = { frames > 14 }) { Controls.screen = Screen.JOBS; jobsUp = id to tr }
        l += Step("lavori-chiudi", 10f, { Controls.screen = Screen.NONE; Controls.fuelPour = false }) { frames > 3 }
        if (ids.isEmpty()) return l
        // your boat gets a dent and a place, to be found again at the end
        var fuel0 = 0f; var hits0 = 0
        for (id in ids) {
            var went = false
            l += Step("inizio-$id", 120f, { if (id == "traghetto" || id == only) { fuel0 = GameState.fuelL; hits0 = GameState.hits }; Controls.cameraMode = 0; helm(0f, 0f); went = false; GameState.jobRequest = id }) {
                if (GameState.jobBlack > 0.5f) went = true
                went && JB.active == id && GameState.black < 0.1f && frames > 5
            }
            hold("base-$id", 4f, ready = { frames > 12 })
            if (id == "pesca" && only == "pesca") { fishingDay(l); continue }
            // what the banner says while there is a way to go, then the map with it
            hold("banner-$id", 3f, 120f, ready = { frames > 30 && !(id != "polizia" && id != "pesca" && !GameState.hasWaypoint()) && (GameState.route != null || id == "polizia" || t > 60f) })
            if (id != "polizia") hold("mappa-$id", 3f, ready = { frames > 25 }, enter = { Controls.screen = Screen.MAP })
            l += Step("mappa-chiudi", 10f, { Controls.screen = Screen.NONE }) { frames > 3 }
            if (id != "traghetto") for (lv in if (id == "taxi" || id == "pesca") listOf(0) else listOf(0, 5)) {
                var top = 0f; var still = 0f
                l += Step("velocita-$id-$lv", 150f, { JB.testLevels = lv; top = 0f; still = 0f; val w = water(lagoon[0], lagoon[1]); go(w[0], w[1], -0.35f) }) {
                    if (frames > 12) helm(1f, 0f)
                    // the lagoon ends: turn round before the shore
                    val ahead = (1..12).any { world.solid(boat.x + cos(boat.heading) * it * 15f, boat.y + sin(boat.heading) * it * 15f) > 0.3f }
                    if (ahead) helm(1f, 0.7f) else if (frames > 12) helm(1f, 0f)
                    Controls.trimPct = 50
                    if (GameState.speedKmh > top + 0.3f) { top = GameState.speedKmh; still = 0f } else still += dt
                    val end = (still > 9f && t > 14f) || t > 60f
                    if (end) { Log.i(TAG, "TOP $id level $lv: %.0f km/h on the speedometer".format(top)); Log.i(TAG, "TOP boat $id $lv: ${cargoSeen()}"); shot("velocita-$id-$lv"); helm(0f, 0f) }
                    end
                }
            }
            if (id == "polizia") {
                // a boat of the traffic stopped, its people in motion from outside and through your eyes; then people in the water
                val PR = com.blazebaal.venice.jobs.PoliceRun; var n = 0; var at0 = 0f
                if (rap) {
                    // a robbery from the alert to the last picture, by day and by night (jobs/RaidRun)
                    val RR = com.blazebaal.venice.jobs.RaidRun; val RD = com.blazebaal.venice.core.Raid.Does.HANDS; val trail = ArrayDeque<FloatArray>(); var logT = 0f; var shootT = 0f; var phase = 0; var pics = 0; var openT = 0f; var turned = false
                    for (s in com.blazebaal.venice.core.Station.sites) l += Step("rapina-imbarco-${s.id}", 60f, { n = 0; at0 = 0f; PR.test = "ferma"; GameState.hourOverride = 11f; val CR = com.blazebaal.venice.jobs.CrewRun; CR.film = null; Controls.cameraMode = 2; val q = s.world(s.launch); go(q[0], q[1], q[2]) }) {
                        val CR = com.blazebaal.venice.jobs.CrewRun; if (at0 == 0f && t > 3f) { at0 = t; val q = s.world(s.launch); CR.film = floatArrayOf(q[0], q[1], 0f, q[2], 0f, 0f, 0f, 0f, 0f, 0f) }; if (at0 > 0f && CR.riding && GameState.black < 0.5f && t - at0 > 0.35f && n < 30) { at0 = t; n++; shot("imbarco-${s.id}-$n"); Log.i(TAG, "GANG ${CR.walk?.t}") }; if (at0 > 0f && n >= 14 && CR.walk == null || t > 56f) { if (CR.walk != null) problem("still walking"); CR.film = null; true } else false }
                    for ((name, hour) in listOf("bordo" to 15f, "giorno" to 11f)) l += Step("rapina-$name", 420f, { n = 0; at0 = 0f; phase = 0; pics = 0; logT = 0f; openT = 0f; turned = false; trail.clear(); PR.test = "ferma"; GameState.hourOverride = hour; RR.film(if (name == "bordo") 20 else 0); com.blazebaal.venice.jobs.CrewRun.film = null; Controls.lightsOn = hour > 20f; Controls.cameraMode = 2; val w = water(-483f, 735f); go(w[0], w[1], 5.76f) }) {
                        val ride = name == "bordo"; fun go(x: Float, y: Float, h: Float) { if (!ride) this.go(x, y, h) else { com.blazebaal.venice.jobs.CrewRun.film = floatArrayOf(x, y, 0f, h + 1.25f, 0f, 0f, 0f, 0f, 0f, 0f); if (!turned) { turned = true; Controls.camYawDelta = -1.25f / Settings.cameraSensitivity } } }
                        fun pic(q: String, every: Float, most: Int): Boolean { if (t - at0 < every || n >= most) return false; at0 = t; n++; pics++; shot("rapina-$name-$q-$n"); return true }
                        val rd = RR.raid; val b = rd?.craft?.firstOrNull { !it.police && !it.empty }?.boat
                        if (t - logT > 4f) { logT = t; Log.i(TAG, "RAID $name $phase: ${rd?.stage} ${rd?.men?.map { "${it.nature} ${it.does} ${"%.2f".format(it.nerve)}" }} motor ${rd?.craft?.map { "%.2f v%.0f".format(it.motor, it.boat.surge) }} boss ${RR.case?.boss} hp ${RR.hp} marks ${RR.marks.size}") }
                        if (b != null) { if (trail.isEmpty() || hypot(trail.last()[0] - b.x, trail.last()[1] - b.y) > 3f) trail.addLast(floatArrayOf(b.x, b.y)); while (trail.size > 9) trail.removeFirst() }
                        when (phase) {
                            0 -> { if (t > 6f && openT == 0f) { openT = t; PR.test = "rapina" }; if (RR.offer != null && pic("allarme", 1.2f, 2) && n == 2) { RR.tapAnswer = 1; phase = 1; n = 0 }; if (openT > 0f && t - openT > 40f) { problem("no robbery offered"); return@Step true } }
                            1 -> if (b != null) { val w = water(b.x - cos(b.heading) * 30f, b.y - sin(b.heading) * 30f); go(w[0], w[1], atan2(b.y - w[1], b.x - w[0])); phase = 2; at0 = t + 4f }
                            2 -> { pic("arrivo", 1.5f, 3); if (n >= 3 && rd != null && rd.stage >= com.blazebaal.venice.core.Raid.Stage.CHASE) { phase = 3; n = 0; at0 = t + 5f; shootT = t } }
                            3 -> if (rd != null && b != null) { val d = hypot(b.x - boat.x, b.y - boat.y); if (d > 38f && t > shootT + 2f && trail.size > 6) { shootT = t; val q = trail.first(); go(q[0], q[1], atan2(b.y - q[1], b.x - q[0])) }
                                if (RR.gun?.wanted != true && RR.may && n >= 2) com.blazebaal.venice.jobs.ArmedRun.tapDraw = true
                                if (ride && n == 3 && turned) { turned = false; Controls.camYawDelta = -1.25f / Settings.cameraSensitivity }; if (ride && n == 5) RR.aimed = true; if (ride && n == 7) { RR.aimed = false; com.blazebaal.venice.jobs.ArmedRun.tapReload = true }; if (pic("caccia", if (ride && n in 7..8) 0.7f else 2.2f, 10)) { com.blazebaal.venice.jobs.ArmedRun.tapFire = 1; if (n > 4) RR.raids?.hitMotor(RR.case!!, 0, 0.2f) }
                                if (rd.stage >= com.blazebaal.venice.core.Raid.Stage.STOPPED || n >= 10) { phase = 4; n = 0; at0 = t } }
                            4 -> if (rd == null && t - at0 > 40f) { phase = 6; n = 0; at0 = t } else if (rd != null && b != null) { val given = rd.men.any { it.does == RD }; if (t > shootT + 6f && hypot(b.x - boat.x, b.y - boat.y) > (if (given) 11f else 24f)) { shootT = t; val dd = if (given) 7.5f else 16f; val w = water(b.x - sin(b.heading) * dd, b.y + cos(b.heading) * dd); go(w[0], w[1], atan2(b.y - w[1], b.x - w[0])); at0 = t + 0.5f }
                                pic(if (given) "resa" else "fermi", 1.6f, 16); if (RR.canCuff && n > 9) RR.tapCuff = true; if (RR.scene >= 0f) { phase = 5; n = 0; at0 = t } }
                            // (nothing to be seen of the tow from where you are: it is over all the same)
                            5 -> { pic("scena", 1.1f, 9); if (RR.scene < 0f) { phase = 6; n = 0; at0 = t } }
                            6 -> { pic("fine", 1.5f, 2); if (n >= 2) { Log.i(TAG, "RAID $name done, result ${PR.result?.eur} ${PR.result?.line}"); if (PR.result == null) problem("no pay for the robbery"); return@Step true } } }
                        if (t > 400f) problem("the robbery did not end: phase $phase ${rd?.stage}"); false }
                    l += Step("rapina-fine", 10f, { PR.test = "ferma"; com.blazebaal.venice.jobs.CrewRun.film = null }) { frames > 4 }
                } else if (fb) {
                    // the boats at the fuel stations: each from the bow, the stern and above, near and as one sees them passing
                    for ((i, f) in com.blazebaal.venice.core.FuelBoats.ALL.withIndex()) for ((k, v) in listOf(floatArrayOf(4.4f, 3.6f, 2.3f), floatArrayOf(-4.8f, 3.2f, 2.4f), floatArrayOf(-0.6f, 2.3f, 3.1f), floatArrayOf(-9f, 16f, 3.5f), floatArrayOf(14f, 44f, 5f)).withIndex()) l += Step("barche-$i-$k", 60f, { n = 0; GameState.hourOverride = 11f; com.blazebaal.venice.live.Weather.override = 1; Controls.lightsOn = false; Controls.cameraMode = 0
                        val st = com.blazebaal.venice.core.Fuel.stations.first { it.id == f.station }; val b = com.blazebaal.venice.core.FuelBoats.place(listOf(st)).first { it.g === f }; val sd = if (f.model == 0) -1f else 1f; val c = cos(b.yaw); val s = sin(b.yaw)
                        fun w(x: Float, y: Float) = floatArrayOf(b.x + c * x - s * y * sd, b.y + s * x + c * y * sd)
                        val e = w(v[0], v[1]); val h = w(if (k == 1) -0.8f else 0f, 0f); com.blazebaal.venice.core.FuelBoats.view = floatArrayOf(e[0], e[1], v[2], h[0], h[1], 0.45f); val me = w(-6f, 34f); go(me[0], me[1], b.yaw) }) { if (t > (if (k == 0) 9f else 3f) && frames > (if (k == 0) 16 else 6) && n == 0) { n = 1; at0 = t; shot("barche-$i-$k") }; (n == 1 && t - at0 > 1f).also { if (it) com.blazebaal.venice.core.FuelBoats.view = null } }
                } else if (sta) {
                // the two stations: the officers, somebody handed over, from the water and from the helm
                val SR = com.blazebaal.venice.jobs.StationRun
                    l += Step("stazione-inizio", 90f, { n = 0; GameState.hourOverride = 11f; GameState.jobRequest = "polizia" }) { if (t > 6f && n == 0 && (SR.dock == com.blazebaal.venice.jobs.StationRun.Dock.TIED || t > 60f)) { n = 1; at0 = t; shot("stazione-inizio"); if (SR.dock != com.blazebaal.venice.jobs.StationRun.Dock.TIED) problem("the shift does not start at the station: ${SR.dock}"); SR.tap = true }; n == 1 && t - at0 > 6f }
                for ((i, site) in com.blazebaal.venice.core.Station.sites.withIndex()) {
                    l += Step("stazione-$i-arrivo", 60f, { n = 0; GameState.hourOverride = if (i == 0) 15f else 21.5f; Controls.lightsOn = i == 1; com.blazebaal.venice.live.Weather.override = 1; Controls.cameraMode = 0; val q = site.world(site.launch); val o = 5f; go(q[0] - kotlin.math.sin(q[2]) * o, q[1] + kotlin.math.cos(q[2]) * o, q[2]) }) { if (t > 6f && frames > 12 && n == 0) { n = 1; at0 = t; shot("stazione-$i-arrivo"); if (SR.life == null) problem("nobody at ${site.name}"); if (SR.button.isEmpty()) problem("no button: ${SR.hint}") }; n == 1 && t - at0 > 1f }
                    l += Step("stazione-$i-consegna", 200f, { n = 0; at0 = 0f; SR.take("Prova Rossi", true, -1, boat.x, boat.y); SR.hisLook = com.blazebaal.venice.core.Look(preset = "mhp_victor").encode() }) { val f = SR.life; if (f != null && f.busy && f.step >= com.blazebaal.venice.core.StationLife.Step.RISE && n < 18 && t - at0 > 1.5f) { at0 = t; n++; if (n == 14) Controls.cameraMode = 2; shot("stazione-$i-consegna-$n") }; val end = f?.step == com.blazebaal.venice.core.StationLife.Step.GONE && t - at0 > 1f; if (end && SR.aboard != null) problem("still aboard"); if (end && !SR.swapped) problem("the prisoner was never drawn"); end }
                    l += Step("stazione-$i-riparti", 30f, { SR.tap = true }) { if (t > 6f && SR.dock != com.blazebaal.venice.jobs.StationRun.Dock.OFF) problem("the boat is not let go: ${SR.dock}"); t > 6f }
                }
                } else if (!arm) {
                l += Step("controllo-cerca", 240f, { JB.testLevels = -1; helm(0f, 0f); Controls.cameraMode = 0; val w = water(-330f, 380f); go(w[0], w[1], 0.7f); at0 = 0f }) {
                    if (PR.run == null && t > 12f && t - at0 > 4f) { at0 = t; PR.testLock()?.let { k -> if (k.dist > 26f) { val w = water(k.x - cos(k.pose[2]) * 16f, k.y - sin(k.pose[2]) * 16f); go(w[0], w[1], k.pose[2]) } else PR.tapStop = true } }
                    val r = PR.run; if (r != null && r.phase == PH.FLEE) { problem("ran away"); true } else r?.phase == PH.STOPPED }
                l += Step("controllo-accosta", 90f, { at0 = 0f }) { val r = PR.run; if (r == null) true else { if (r.phase == PH.STOPPED && t - at0 > 2f) { at0 = t; val b = r.boat; val w = water(b.x - sin(b.heading) * 4.5f, b.y + cos(b.heading) * 4.5f); go(w[0], w[1], b.heading) }; if (PR.canBoard && t - at0 > 0.8f) PR.tapBoard = true; r.phase == PH.CHECK && r.check != null } }
                for ((cam, act) in listOf(0 to PA.WHERE, 0 to PA.DOCUMENTS, 2 to PA.WHOSE, 2 to PA.BREATH)) l += Step("controllo-$cam-${act.name.lowercase()}", 60f, { Controls.cameraMode = cam; n = 0; at0 = 0f; PR.run?.check?.let { k -> k.ask?.let { k.answer(0) }; PR.tapAct = act } }) {
                    if (t > 1.2f && t - at0 > 0.9f && n < 7) { at0 = t; n++; shot("controllo-$cam-${act.name.lowercase()}-$n") }; n >= 7 && t - at0 > 1.5f || PR.run?.check == null }
                // under arrest: cuffed, brought over, on the bench; the colleague goes over to their wheel
                l += Step("controllo-arresto", 120f, { Controls.cameraMode = 0; n = 0; at0 = 0f; PR.tapVerdict = com.blazebaal.venice.core.PatrolCheck.Verdict.ARREST }) { if (t > 3f && PR.run?.phase == PH.CHECK) PR.tapVerdict = com.blazebaal.venice.core.PatrolCheck.Verdict.ARREST
                    if (t > 1f && t - at0 > 1.7f && n < 34) { at0 = t; n++; shot("controllo-arresto-" + (if (PR.relief) "collega-" else "") + n) }; if (t > 110f) problem("the arrest at the check does not end: ${PR.run?.phase} relief ${PR.relief} away ${PR.away}"); PR.run == null && !PR.away && !PR.relief && t > 12f || t > 112f }
                l += Step("missione-incendio", 90f, { Controls.cameraMode = 0; n = 0; at0 = 0f; if (PR.run != null) problem("the stop is still on"); PR.testMission(com.blazebaal.venice.core.PoliceMission.Kind.FIRE, world, boat.x, boat.y) }) {
                    val m = PR.mission; if (m == null) true else { if (t > 1f && at0 == 0f) { at0 = t; val s = m.swimmers.first(); val w = water(s.x - 9f, s.y); go(w[0], w[1], atan2(s.y - w[1], s.x - w[0])) }
                        if (at0 > 0f && t - at0 > 1.6f && n < 6) { at0 = t; n++; shot("missione-acqua-$n") } else if (n == 6 && t - at0 > 1.5f) { n = 7; at0 = t; val s = m.swimmers.first(); val w = water(s.x, s.y - 2.6f); go(w[0], w[1], 0f) } else if (n in 7..11 && t - at0 > 0.9f) { at0 = t; n++; shot("missione-bordo-$n") }; n >= 12 && t - at0 > 1.5f } }
                l += Step("missione-chiudi", 10f, { PR.tapMission = 3 }) { frames > 6 }
                // the searchlight by the lights' switch: off and on, from outside and from the helm, on a clear night and in the fog, in a canal
                for ((name, cam, on, wx, place) in listOf(Lamp("spento", 0, false, 0, 0), Lamp("notte", 0, true, 0, 0), Lamp("notte-timone", 2, true, 0, 0), Lamp("nebbia", 0, true, 1, 0), Lamp("nebbia-timone", 2, true, 1, 0), Lamp("canale", 0, true, 0, 1), Lamp("canale-timone", 2, true, 0, 1)))
                    l += Step("faro-$name", 90f, { n = 0; GameState.hourOverride = 23.2f; com.blazebaal.venice.live.Weather.override = if (wx == 1) 5 else 1; Controls.cameraMode = cam; Controls.lightsOn = on; val w = if (place == 1) water(-1146f, 1143f) else water(-483f, 735f); go(w[0], w[1], if (place == 1) 2.62f else 5.76f) }) { if (t > 7f && frames > 14 && n == 0) { n = 1; at0 = t; shot("faro-$name") }; n == 1 && t - at0 > 1.2f }
                l += Step("faro-fine", 10f, { GameState.hourOverride = 15f; com.blazebaal.venice.live.Weather.override = 0; Controls.lightsOn = false; Controls.cameraMode = 0 }) { frames > 4 }
                } else {
                // the helicopter: near it by day and by night, from the water, from away, and as you see it from the helm and from behind your boat
                val HO = com.blazebaal.venice.jobs.HeliOps
                for ((name, v, hour, wx) in listOf(Fly("giorno-davanti", 1, 11f, 1), Fly("giorno-dietro", 2, 11f, 1), Fly("giorno-sotto", 3, 11f, 1), Fly("notte-davanti", 1, 23.2f, 1), Fly("notte-acqua", 4, 23.2f, 1), Fly("notte-lontano", 5, 23.2f, 1), Fly("nebbia-lontano", 5, 23.2f, 5), Fly("notte-timone", 0, 23.2f, 1), Fly("notte-barca", -1, 23.2f, 1)))
                    l += Step("elicottero-$name", 120f, { n = 0; at0 = 0f; GameState.hourOverride = hour; com.blazebaal.venice.live.Weather.override = wx; Controls.lightsOn = v <= 0 && hour > 20f; Controls.cameraMode = if (v < 0) 0 else 2; val w = water(-483f, 735f); go(w[0], w[1], 5.76f); HO.view = max(0, v); HO.bait = floatArrayOf(w[0] + cos(5.76f) * 45f, w[1] + sin(5.76f) * 45f, 5.76f, if (v <= 0) 0.3f else 2.5f) }) {
                        if (t > 6f && frames > 12 && n < 3 && t - at0 > 1.2f) { at0 = t; n++; shot("elicottero-$name-$n") }; n == 3 && t - at0 > 1.2f }
                l += Step("elicottero-fine", 10f, { HO.stop() }) { frames > 3 }
                l += Step("voci", 60f, { val e = com.blazebaal.venice.jobs.PoliceVoice.check { Log.i(TAG, "VOICES $it") }; if (e.isNotEmpty()) problem("voices: $e") }) { frames > 3 }
                // armed people: the fight from the helm, the engine going up, the surrender, day and night
                val AR = com.blazebaal.venice.jobs.ArmedRun
                for ((name, how, hour) in listOf(Triple("giorno", "spari", 11f), Triple("notte", "spari", 23.2f))) l += Step("armati-$name", 150f, { n = 0; at0 = 0f; PR.test = "ferma"; GameState.hourOverride = hour; Controls.lightsOn = hour > 20f; Controls.cameraMode = 2; val w = water(-483f, 735f); go(w[0], w[1], 5.76f) }) {
                    val a = AR.a; if (t > 7f && a == null && n == 0) { n = 1; at0 = t; PR.test = how } else if (a != null && n in 1..14 && t - at0 > 0.8f) { at0 = t; n++; if (!a.gun.wanted && AR.canDraw) AR.tapDraw = true; if (a.gun.wanted) { val m = a.spot(a.motorAt); AR.tapFire = 1; a.gun.yaw = 0f; Controls.camYawDelta = 0f }; shot("armati-$name-$n") }
                    n > 14 && t - at0 > 1.2f }
                l += Step("armati-ricarica", 150f, { n = 0; at0 = 0f; PR.test = "ferma"; GameState.hourOverride = 11f; Controls.lightsOn = false; Controls.cameraMode = 2; val w = water(-483f, 735f); go(w[0], w[1], 5.76f) }) {
                    val a = AR.a; if (t > 7f && a == null && n == 0) { n = 1; at0 = t; PR.test = "spari" } else if (a != null && n == 1) { if (!a.gun.wanted && AR.canDraw) AR.tapDraw = true; if (a.gun.ready) { AR.tapFire = 1; if (a.gun.rounds < com.blazebaal.venice.core.Sidearm.MAG - 1) { n = 2; at0 = t; AR.tapReload = true } } } else if (a != null && n in 2..13 && t - at0 > 0.12f) { at0 = t; n++; Log.i(TAG, "RELOAD $n at ${a.gun.reload} rounds ${a.gun.rounds}"); shot("armati-ricarica-$n") }
                    if (n > 13 && a != null && a.gun.reload < 0f && a.gun.rounds != com.blazebaal.venice.core.Sidearm.MAG) problem("the magazine is not full: ${a.gun.rounds}"); n > 13 && t - at0 > 1.2f }
                var best = 0f; l += Step("armati-ritirata", 120f, { n = 0; at0 = 0f }) { val a = AR.a
                    if (n == 0) { n = 1; at0 = t; if (a == null) problem("no armed chase to lose") else AR.jump(com.blazebaal.venice.core.Armed.Step.FAILED) } else if (n in 1..18 && t - at0 > 0.55f) { at0 = t; n++; PR.run?.let { r -> if (n > 8) best = max(best, r.boat.surge); Log.i(TAG, "SUSPECT $n ${r.phase} ${r.boat.surge} m/s, asks for a way: ${r.want != null}") }; shot("armati-ritirata-$n") }
                    if (n > 18 && t - at0 > 1f) { val r = PR.run; if (best < 8f) problem("the suspect is not running: $best at most"); if (a == null || r == null || a.p !== r) problem("no second try: ${a != null} ${r?.phase}") else { Log.i(TAG, "AGAIN ${a.step} ${r.phase} ${hypot(r.boat.x - boat.x, r.boat.y - boat.y)} m, black ${AR.black}"); if (AR.black > 0.01f) problem("still black") }; true } else false }
                l += Step("armati-motore", 120f, { n = 0; at0 = 0f; PR.test = "motore" }) { if (AR.cut >= 0f && n < 9 && t - at0 > 0.35f) { at0 = t; n++; shot("armati-motore-$n") }; n >= 9 || n > 0 && AR.cut < 0f || t > 100f }
                l += Step("armati-resa", 160f, { n = 0; at0 = 0f; PR.test = "resa" }) { val a = AR.a; if (a != null && a.step >= com.blazebaal.venice.core.Armed.Step.SURRENDER && n < 16 && t - at0 > 0.7f) { at0 = t; n++; if (n == 1) { val b = a.p.boat; val w = water(b.x - sin(b.heading) * 9f, b.y + cos(b.heading) * 9f); go(w[0], w[1], atan2(b.y - w[1], b.x - w[0])) }; shot("armati-resa-$n") }; n >= 16 && t - at0 > 1.2f }
                l += Step("armati-luce", 5f, { GameState.hourOverride = 15f; Controls.lightsOn = false }) { true }
                l += Step("armati-fine", 10f, { PR.test = "ferma" }) { frames > 4 }
                }
            }
            l += Step("fermo-$id", 40f, { JB.testLevels = -1; helm(0f, 0f) }) { t > 3f }
            if (id == "polizia") hold("cambia-turno", 4f, ready = { frames > 20 }) { Controls.screen = Screen.JOBS; jobsCard = "merci"; jobsAsk = "merci" }
            l += Step("cambia-chiudi", 10f, { Controls.screen = Screen.NONE }) { frames > 3 }
        }
        var ended = false
        l += Step("fine-turno", 120f, { ended = false; GameState.jobRequest = "-" }) { if (GameState.jobBlack > 0.5f) ended = true; ended && GameState.black < 0.1f && frames > 5 }
        hold("fine-barca", 4f, ready = { frames > 20 })
        l += Step("controlli", 10f) {
            if (JB.active != null || GameState.serviceBoat) problem("still on a job after ending the shift")
            if (only != "pesca" && abs(GameState.fuelL - fuel0) > 0.5f) problem("the tank changed: $fuel0 -> ${GameState.fuelL} l")
            if (GameState.hits != hits0) problem("the damage changed: $hits0 -> ${GameState.hits}")
            true
        }
        return l
    }
    /** the fisherman's day from the wheel to the receipt, played by a careful hand: a picture at every moment that matters, from the game's own camera */
    private fun fishingDay(l: ArrayList<Step>) {
        val FR = com.blazebaal.venice.jobs.FishingRun; val f = com.blazebaal.venice.jobs.JobBook.fishing; val P = com.blazebaal.venice.core.Fishing.Phase.values(); val L = com.blazebaal.venice.core.Landing.Step.values(); val taken = HashSet<String>(); var slow = 0f
        /** once: the picture [n] when [at] holds */
        fun pic(n: String, at: Boolean) { if (at && taken.add(n)) shot("pesca-$n") }
        for (round in 0..1) {
            var had = 0
            l += Step("pesca-secca-$round", 90f, { Controls.cameraMode = 0; taken.clear(); had = f.hold.size; val z = f.zones.nearest(boat.x, boat.y); if (z != null) go(z.x, z.y, 0.4f); helm(0f, 0f) }) { frames > 14 && f.phase == com.blazebaal.venice.core.Fishing.Phase.READY }
            l += Step("pesca-giro-$round", 260f, { FR.prepare(); slow = 0f; Controls.cameraMode = if (round == 1) 2 else 0 }) {
                helm(0f, 0f); val p = f.phase; val t = f.t; val a = f.landing; val r = round
                if (GameState.loading && frames > 40) problem("the city says it is loading in the middle of the fishing (${GameState.tilesLoaded} of ${GameState.tilesWanted})")
                when (p.name) {
                    "PREPARE" -> { pic("$r-01-esca", t > 7.4f); if (t > 9f) FR.tap() }
                    "STANCE" -> { pic("$r-02-pronto", t > 0.9f); if (t > 1.3f) FR.charge() }
                    "CHARGE" -> { pic("$r-03-carica", t > 1.0f); if (f.power > 0.84f) FR.release() }
                    "FLIGHT" -> { pic("$r-04-frusta", t > f.whipS - 0.06f); pic("$r-05-lenza", t > f.whipS + 0.22f); pic("$r-06-volo", t > f.whipS + 1.1f) }
                    "WAIT" -> { pic("$r-07-manovella", f.castT > 5.6f); pic("$r-08-attesa", f.castT >= 8.75f) }
                    "BITE" -> { pic("$r-09-abbocca-${f.biteStyle.name.lowercase()}", t > 0.35f); if (t > 0.7f) FR.strike() }
                    "FIGHT" -> { pic("$r-10-lotta", t > 1.2f); pic("$r-11-lotta", t > 4f); val h = f.fight.hint(f.reeling, f.rod).name; FR.reel(h != "GIVE" && h != "JUMP"); FR.rod(if (h == "ROD_LEFT") 1f else if (h == "ROD_RIGHT") -1f else 0f) }
                    "LAND" -> { a.pilot(); when (a.step.name) { "FETCH" -> pic("$r-12-prende-guadino", a.t > 1.2f); "AIM" -> pic("$r-13-mira", a.t > 0.6f); "LIFT" -> pic("$r-14-alza", a.t > 0.3f); "RAISE" -> { pic("$r-15-a-bordo", a.t > 0.5f); pic("$r-16-a-bordo", a.t > 1.3f) }; "TAKE" -> { pic("$r-17-canna-giu", a.t > 0.8f); pic("$r-18-mano-nel-guadino", a.t > 1.65f); pic("$r-19-pesce-fuori", a.t > 2.3f) }; "STOW" -> pic("$r-20-ripone", a.t > 1.9f); else -> {} } }
                    "CARD" -> { pic("$r-21-scheda", t > 1.0f); if (t > 2.5f) { if (r == 0 || f.fits) FR.keep() } }
                    "STOW" -> pic("$r-22-ghiaccio", t > 1.2f)
                    "REBAIT" -> if (f.hold.size > had) { pic("$r-23-canna-su", t > 1.0f); FR.quit() }
                    "PACK" -> pic("$r-24-ripone-canna", t > 1.7f)
                    else -> {}
                }
                f.hold.size > had && !f.away
            }
        }
        // to the market: the berth free, alongside, ashore, over the scale, paid, back aboard
        val M = com.blazebaal.venice.core.Pescheria
        l += Step("pesca-ormeggio-vista", 120f, { Controls.cameraMode = 0; taken.clear(); go(M.wx(M.STEPS, M.EDGE - 9f), M.wy(M.STEPS, M.EDGE - 9f), M.rot) }) { helm(0f, 0f); pic("30-ormeggio", frames > 30 && !GameState.loading); "pesca-30".let { taken.isNotEmpty() && t > 6f } }
        l += Step("pesca-ormeggia", 200f, { go(M.wx(M.STEPS, M.EDGE - 2.6f), M.wy(M.STEPS, M.EDGE - 2.6f), M.rot) }) {
            helm(0f, 0f); if (frames > 12 && FR.canMoor && !FR.visit.busy && taken.none { it.startsWith("4") }) FR.moor(); val v = FR.visit
            pic("31-pronto-a-ormeggiare", frames > 10 && FR.canMoor); val T = v.t
            when (v.phase.name) { "MOOR" -> pic("40-accosta", T > 0.8f); "UNLOAD" -> { pic("41-cassa", T > 3.2f); pic("42-scende", T > 5.0f); pic("43-cammina", T > 7.5f); pic("44-banco", T > 10.9f) }; "WEIGH" -> { pic("45-bilancia", T > 0.9f) }; "PAID" -> { pic("46-pagato", T > 1.2f); if (T > 3.5f) FR.leave() }; "BACK" -> { pic("47-torna", T > 2.2f); pic("48-sale", T > 6.0f) }; "PUSH" -> pic("49-riparte", T > 0.5f); else -> {} }
            taken.any { it.startsWith("46") } && !v.busy
        }
    }
    @Volatile var jobsAsk: String? = null
    private data class Fly(val name: String, val view: Int, val hour: Float, val weather: Int)
    private data class Lamp(val name: String, val cam: Int, val on: Boolean, val wx: Int, val place: Int)

    /** every boat's dash from the driver's eyes: engine off, the key on (the gauge check), running, at dusk and at night */
    private fun cockpit(): List<Step> {
        val l = ArrayList<Step>()
        val ids = listOf("starter") + com.blazebaal.venice.core.BoatModels.FOR_SALE.map { it.id }
        l += Step("pronti", 60f, { Settings.character = Look("rb_m01").encode(); Settings.damage = false; Controls.screen = Screen.NONE; Controls.cameraMode = 2 }) { frames > 20 && !GameState.loading }
        // the Canal Grande ahead, at the start
        fun place() { go(SPAWN_X, SPAWN_Y, Math.toRadians(41.0).toFloat()); GameState.clearWaypoint() }
        fun snap(n: String, frames0: Int, setup: () -> Unit, each: () -> Unit = {}) {
            l += Step(n, 120f, { setup(); shotAt = 0L }) {
                each()
                if (frames == frames0 && shotAt == 0L) { shotAt = System.nanoTime(); shot(n) }
                shotAt != 0L && System.nanoTime() - shotAt > 2_500_000_000L
            }
        }
        for (id in ids) {
            snap("$id-giorno-spento", 30, { com.blazebaal.venice.core.BoatGarage.testUse(id); place(); GameState.hourOverride = 13f; Controls.engineOn = false; Controls.lightsOn = false
                GameState.fuelFrac = if (id == "adriatic") 0.18f else if (id == "shadow") 0.06f else 0.72f
                GameState.fuelL = GameState.fuelFrac * (com.blazebaal.venice.core.BoatModels.byId(id)?.tankL ?: 30); helm(0f, 0f) })
            // the key: photographed during the gauge check, the needles on their way up
            snap("$id-giorno-chiave", 4, { Controls.keyRequest = true })
            snap("$id-giorno-moto", 40, { }, { helm(if (frames > 10) 0.35f else 0f, 0f) })
            snap("$id-tramonto", 14, { GameState.hourOverride = 19.4f; place() }, { helm(0f, 0f) })
            snap("$id-notte", 14, { GameState.hourOverride = 22.5f; Controls.lightsOn = true; place() }, { helm(0f, 0f) })
        }
        // the HUD from outside the boat (for the cutout check the script turns the phone)
        snap("hud-esterno", 30, { com.blazebaal.venice.core.BoatGarage.testUse("starter"); Controls.cameraMode = 0; GameState.hourOverride = 13f; place() }, { helm(0.3f, 0f) })
        l += Step("fine", 10f, { GameState.hourOverride = Float.NaN }) { frames > 3 }
        return l
    }
    private var shotAt = 0L; private var wastedShot = false; private var resumed0 = 0; private var back = 0
    private var dt = 0f

    /** once per game frame on the GL thread, in place of the bench autopilot */
    fun frame(dt: Float, boat: Boat, world: WorldMap) {
        if (done) { helm(0f, 0f); return }
        this.dt = dt; this.boat = boat; this.world = world; beat = System.nanoTime()
        if (steps.isEmpty()) { t0 = System.nanoTime(); steps = if (shots.startsWith("jobs")) jobs(shots.substringAfter("jobs-", "")) else when (shots) { "cockpit" -> cockpit(); "water" -> script().dropWhile { it.name != "canal-grande" }; else -> script() }; next() }
        // ---- what must hold on every frame
        gl("while playing", "")
        if (!(boat.x.isFinite() && boat.y.isFinite() && boat.z.isFinite() && boat.heading.isFinite() && boat.surge.isFinite())) { problem("the boat's position is not a number"); finish(); return }
        if (!GameState.wrecked && Controls.teleportX.isNaN() && world.solid(boat.x, boat.y) > 0.95f) problem("the boat is on land at %.0f, %.0f".format(boat.x, boat.y))
        if (!lastX.isNaN()) { val d = hypot(boat.x - lastX, boat.y - lastY); if (d < 15f) sailed += d }
        lastX = boat.x; lastY = boat.y
        // ---- the script
        t += dt; frames++
        val s = steps[idx]
        if (s.run()) { Log.i(TAG, "done ${s.name}: %.0f s simulated, %d frames, fps %.1f, %s".format(t, frames, GameState.fps, memory())); next() }
        else if (t > s.limit) { problem("not finished after %.0f simulated s (at %.0f, %.0f, %.0f km/h, hits ${GameState.hits}, loading ${GameState.loading})".format(t, boat.x, boat.y, boat.speedKmh())); next() }
    }
    private fun next() {
        idx++; t = 0f; frames = 0
        if (idx >= steps.size) { finish(); return }
        Log.i(TAG, "step ${steps[idx].name}"); steps[idx].enter()
    }
    private fun memory(): String { val r = Runtime.getRuntime(); return "heap ${(r.totalMemory() - r.freeMemory()) / 1048576} MB, native ${android.os.Debug.getNativeHeapAllocatedSize() / 1048576} MB" }
    private fun finish() {
        done = true
        Log.i(TAG, "RESULT " + (if (problems.isEmpty()) "PASS" else "FAIL ${problems.size}") + " in ${(System.nanoTime() - t0) / 1_000_000_000L} s")
    }
}
