package com.blazebaal.venice.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The wake solver on its own thread.
 *
 * WakeWaves steps a 224 x 224 grid (three wave bands, foam, the far field) 30 times a second and packs it into a
 * texture: about 1.5 ms of a desktop core, 3-4 ms of a phone's. On the render thread that landed on every fourth
 * frame at 120 fps (every second at 60): that frame missed its refresh while the others had time to spare - the
 * 75-80 fps ceiling of a 120 Hz phone even with nothing around. Now the render thread only hands over where the boats
 * are (a few floats) and uploads whatever finished field is ready; the solver works alongside the rendering.
 *
 * Results are published as a whole: the packed textures, their origins and (through WakeWaves.snapshotReads) the
 * surface the hulls float on all belong to the same step.
 */
class WakeWorker(private val world: WorldMap?) {
    /** a step request: where the field is centred, the sources (id, x, y, heading, speed, prop distance) and, per step,
     *  the wake debt left after it (it sets how far behind the propeller each source is laid) */
    private class Job {
        var bx = 0f; var by = 0f
        var steps = 0; val debts = FloatArray(MAX_STEPS)
        var n = 0; var src = FloatArray(6 * 64)
    }
    /** one finished field, ready to upload */
    class Field {
        val wake: ByteBuffer = ByteBuffer.allocateDirect(WakeWaves.N * WakeWaves.N * 2).order(ByteOrder.nativeOrder())
        val far: ByteBuffer = ByteBuffer.allocateDirect(FarWake.N * FarWake.N).order(ByteOrder.nativeOrder())
        var ox = Float.NaN; var oy = Float.NaN; var fox = Float.NaN; var foy = Float.NaN
        var farOn = false; var on = false
    }

    private val lock = Object()
    private val pending = Job()          // filled by the render thread
    private val running = Job()          // the worker's copy
    private var hasJob = false
    @Volatile private var busy = false
    private var clearReq = false
    private var front = Field(); private var back = Field()
    private var seq = 0                  // publishes so far (under lock)
    private var taken = 0                // the render thread's last upload
    private var packedRev = -1
    @Volatile private var alive = true

    private val thread = Thread({ loop() }, "wakes").apply { isDaemon = true; priority = Thread.NORM_PRIORITY; start() }

    init { WakeWaves.snapshotReads = true }

    /** the worker hasn't finished the last request yet */
    val isBusy get() = busy || synchronized(lock) { hasJob }

    /** starts a request; [add] puts the sources in. False (nothing queued) while the previous one is still running:
     *  the caller keeps its debt and asks again next frame. */
    fun submit(bx: Float, by: Float, steps: Int, debts: FloatArray, add: (Sources) -> Unit): Boolean {
        synchronized(lock) {
            if (hasJob || busy) return false; WakeWaves.snapshotReads = true // an older page that closes late turns it off
            pending.bx = bx; pending.by = by
            pending.steps = steps.coerceIn(1, MAX_STEPS)
            for (i in 0 until pending.steps) pending.debts[i] = debts[i]
            pending.n = 0
            add(sources)
            hasJob = true
            lock.notifyAll()
        }
        return true
    }

    /** where the render thread lists this step's sources */
    inner class Sources {
        fun add(id: Int, x: Float, y: Float, heading: Float, speed: Float, prop: Float) {
            val j = pending
            if ((j.n + 1) * 6 > j.src.size) j.src = j.src.copyOf(j.src.size * 2)
            val o = j.n * 6
            j.src[o] = id.toFloat(); j.src[o + 1] = x; j.src[o + 2] = y; j.src[o + 3] = heading; j.src[o + 4] = speed; j.src[o + 5] = prop
            j.n++
        }
    }
    private val sources = Sources()

    /** the newest finished field if it wasn't taken yet, handed to [use] while the worker can't swap it (the caller
     *  uploads it there: glTexSubImage2D copies the bytes before it returns) */
    fun takeFresh(use: (Field) -> Unit): Boolean = synchronized(lock) {
        if (seq == taken) return false
        taken = seq
        use(front)
        true
    }

    /** the field is wiped (a respawn, a teleport): done on the worker, before any later request */
    fun clear() = synchronized(lock) { clearReq = true; lock.notifyAll() }

    /** waits (briefly) until nothing is running - tests, and before the solver is used directly again */
    fun idle(timeoutMs: Long = 2000) {
        val until = System.currentTimeMillis() + timeoutMs
        synchronized(lock) { while ((hasJob || busy || clearReq) && System.currentTimeMillis() < until) lock.wait(5) }
    }

    fun shutdown() { alive = false; synchronized(lock) { lock.notifyAll() }; WakeWaves.snapshotReads = false }

    private fun loop() {
        while (alive) {
            val doClear: Boolean
            synchronized(lock) {
                while (alive && !hasJob && !clearReq) lock.wait()
                if (!alive) return
                doClear = clearReq; clearReq = false
                if (hasJob) {
                    running.bx = pending.bx; running.by = pending.by; running.steps = pending.steps
                    pending.debts.copyInto(running.debts)
                    if (running.src.size < pending.src.size) running.src = FloatArray(pending.src.size)
                    pending.src.copyInto(running.src, 0, 0, pending.n * 6); running.n = pending.n
                    hasJob = false
                } else running.steps = 0
                busy = true
            }
            try {
                if (doClear) { WakeWaves.clear(); WakeWaves.publishEmpty(); packedRev = -1 }
                run(running)
            } catch (t: Throwable) {
                // a solver fault must never take the game down: the wakes stop, the boats keep floating on 0
                android.util.Log.e("Venice", "wake worker", t)
            } finally {
                synchronized(lock) { busy = false; lock.notifyAll() }
            }
        }
    }

    private fun run(j: Job) {
        for (s in 0 until j.steps) {
            WakeWaves.begin(j.bx, j.by, world)
            val reach = if (WakeWaves.kelvinTrack) 75f else FarWake.SIZE * 0.5f - 5f
            for (k in 0 until j.n) {
                val o = k * 6
                val x = j.src[o + 1]; val y = j.src[o + 2]
                if (abs(x - j.bx) > reach || abs(y - j.by) > reach) continue
                val ang = j.src[o + 3]; val speed = j.src[o + 4]
                val d = j.src[o + 5] + speed * j.debts[s]
                WakeWaves.emit(j.src[o].toInt(), x - cos(ang) * d, y - sin(ang) * d, speed, world)
            }
            WakeWaves.step()
        }
        if (j.steps == 0 && packedRev != -1) return
        if (WakeWaves.textureRevision == packedRev) return
        packedRev = WakeWaves.textureRevision
        val f = back
        WakeWaves.pack(f.wake)
        f.on = WakeWaves.ox.isFinite() && WakeWaves.enabled
        f.ox = WakeWaves.ox; f.oy = WakeWaves.oy
        f.farOn = FarWake.ready && !WakeWaves.kelvinTrack && WakeWaves.enabled
        if (f.farOn) FarWake.pack(f.far)
        f.fox = FarWake.ox; f.foy = FarWake.oy
        synchronized(lock) { back = front; front = f; seq++ }
    }

    companion object { const val MAX_STEPS = 5 }
}
