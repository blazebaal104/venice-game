// Runs the NPC boats (core/NpcBoats) on their own thread, 30 times a second, off the render thread: the render thread
// only hands over where the player is and reads back the latest two frames, interpolating between them so the boats
// still move smoothly at 60-120 fps. Everything NpcBoats owns is touched by this thread only; what crosses over is
// immutable (Frame) or volatile.
package com.blazebaal.venice.core

import kotlin.math.*

class NpcRunner(private val boats: NpcBoats) {
    /** one published step: the boats' poses (NpcBoats.pose copies), their ids, sizes, and the player's collision boxes */
    class Frame(val ns: Long, val ids: IntArray, val poses: List<FloatArray>, val halfLen: FloatArray, val beam: FloatArray, val boxes: List<FloatArray>)

    companion object { const val HZ = 30; const val STEP_NS = 1_000_000_000L / HZ }

    // ---- in (written by the render thread)
    @Volatile private var px = 0f; @Volatile private var py = 0f; @Volatile private var ph = 0f; @Volatile private var pv = 0f
    @Volatile private var camH = Float.NaN
    /** boats to take over on becoming host (id, pose), applied by the worker before the next step */
    @Volatile private var adoptQ: List<Pair<Int, FloatArray>>? = null
    @Volatile private var hour = 12
    @Volatile var paused = false
    /** places that are looked at though nobody is there (the city's cameras): x, y, which way */ @Volatile var eyes: List<FloatArray> = emptyList()
    @Volatile var target = 12
    /** the player's siren (NaN when off): handed to the boats each step */
    @Volatile var sirenX = Float.NaN; @Volatile var sirenY = Float.NaN
    /** the police are on patrol (NpcBoats.law) */ @Volatile var law = false
    private val takeQ = java.util.concurrent.ConcurrentLinkedQueue<Int>()
    /** the police stop boat [id]: it is theirs from now on, until adopt gives it back */
    fun take(id: Int) { takeQ.add(id) }
    @Volatile private var ramX = Float.NaN; @Volatile private var ramY = Float.NaN
    @Volatile private var moored: List<FloatArray> = emptyList()
    /** the other players in the room (host only): x, y, heading, vx, vy — the NPCs belong to the room */
    @Volatile private var others: List<FloatArray> = emptyList()

    // ---- out (written by the worker)
    @Volatile private var prev: Frame? = null
    @Volatile private var cur: Frame? = null

    @Volatile private var running = false
    private var thread: Thread? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "npc-runner").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1; start() }
    }
    fun stop() { running = false; thread?.interrupt(); thread = null }

    /** the render thread, every frame: where the player is */
    fun input(x: Float, y: Float, heading: Float, speed: Float, hour: Int, moored: List<FloatArray>, others: List<FloatArray> = emptyList(), camHeading: Float = Float.NaN) {
        px = x; py = y; ph = heading; pv = speed; this.hour = hour; this.moored = moored; this.others = others; camH = camHeading
        lastInput = System.nanoTime()
    }
    /** this phone just became the room's host: keep the traffic everyone already sees (see NpcBoats.adopt) */
    fun adopt(poses: List<Pair<Int, FloatArray>>) { adoptQ = poses.map { it.first to it.second.copyOf() } }
    /** when the render thread last spoke: if it stops (app in the background, a page open), the worker rests */
    @Volatile private var lastInput = 0L
    /** the player hit a boat near (x, y) */
    fun rammed(x: Float, y: Float) { ramX = x; ramY = y }

    private fun loop() {
        var last = System.nanoTime()
        while (running) {
            val now = System.nanoTime()
            if (now - lastInput > 500_000_000L) { last = now; try { Thread.sleep(200) } catch (_: InterruptedException) { if (!running) return }; continue }
            val dt = ((now - last) / 1e9f).coerceIn(0f, 0.1f); last = now
            try {
                boats.target = target
                val rx = ramX
                if (!rx.isNaN()) { boats.rammed(rx, ramY); ramX = Float.NaN }
                adoptQ?.let { adoptQ = null; boats.adopt(it, hour) }
                boats.law = law; while (true) { boats.give(takeQ.poll() ?: break) }
                boats.sirenX = sirenX; boats.sirenY = sirenY
                boats.eyes = eyes
                if (!paused) boats.update(dt, px, py, ph, pv, hour, moored, others, camH)
                publish(System.nanoTime())
            } catch (e: Throwable) { /* never take the game down: skip this step */ }
            val sleep = STEP_NS - (System.nanoTime() - now)
            if (sleep > 0) try { Thread.sleep(sleep / 1_000_000L, (sleep % 1_000_000L).toInt()) } catch (_: InterruptedException) { if (!running) return }
        }
    }

    private fun publish(ns: Long) {
        val act = boats.npcs.filter { it.state != NpcBoats.PLANNING }
        val ids = IntArray(act.size) { act[it].id }
        val poses = act.map { it.pose.copyOf() }
        val hl = FloatArray(act.size) { act[it].halfLen }
        val bm = FloatArray(act.size) { act[it].variant.beam }
        val f = Frame(ns, ids, poses, hl, bm, boats.boxes.map { it.copyOf() })
        prev = cur; cur = f
    }

    /** The boats as they are at time `ns` (System.nanoTime of the render frame): the two latest steps blended (the
     *  render shows the world one step, 33 ms, behind the simulation, so there is always a step on each side).
     *  out: poses to draw; ids/halfLen/beam in the same order (for the wakes). Returns the count. */
    // pooled sample arrays, refilled every frame: the caller uses them within the frame
    // (the net layer copies what it sends), so a fresh copyOf + size array per boat per
    // render frame -- up to 120 a second -- was pure garbage
    private val posePool = ArrayList<FloatArray>(); private val sizePool = ArrayList<FloatArray>()
    fun sample(ns: Long, out: ArrayList<FloatArray>, ids: ArrayList<Int>, sizes: ArrayList<FloatArray>): Int {
        out.clear(); ids.clear(); sizes.clear()
        val b = cur ?: return 0
        val a = prev
        val t = if (a == null || b.ns <= a.ns) 1f else ((ns - STEP_NS - a.ns).toFloat() / (b.ns - a.ns)).coerceIn(0f, 1f)
        for (i in b.ids.indices) {
            val pb = b.poses[i]
            // the two frames almost always hold the same boats in the same order
            val ia = if (a != null && i < a.ids.size && a.ids[i] == b.ids[i]) i else a?.ids?.indexOf(b.ids[i]) ?: -1
            while (posePool.size <= i) { posePool.add(FloatArray(0)); sizePool.add(FloatArray(2)) }
            var p = posePool[i]
            if (p.size != pb.size) { p = FloatArray(pb.size); posePool[i] = p }
            pb.copyInto(p)
            if (ia >= 0) {
                val pa = a!!.poses[ia]
                p[0] = pa[0] + (pb[0] - pa[0]) * t; p[1] = pa[1] + (pb[1] - pa[1]) * t
                var dh = pb[2] - pa[2]; while (dh > PI) dh -= (2 * PI).toFloat(); while (dh < -PI) dh += (2 * PI).toFloat()
                p[2] = pa[2] + dh * t; p[4] = pa[4] + (pb[4] - pa[4]) * t
            }
            val sz = sizePool[i]; sz[0] = b.halfLen[i]; sz[1] = b.beam[i]
            out.add(p); ids.add(b.ids[i]); sizes.add(sz)
        }
        return out.size
    }

    /** the player's collision boxes from the latest step */
    fun boxes(): List<FloatArray> = cur?.boxes ?: emptyList()
}
