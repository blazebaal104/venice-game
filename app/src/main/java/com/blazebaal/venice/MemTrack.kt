// Where the memory goes, for the reports: the game's own GPU vertex buffers (counted as they are made and freed) and,
// every 15 s, the process's Java heap, native heap and graphics memory as Android counts them. The last snapshot is
// kept on the phone, so a "killed: out of memory" report from the next launch can say what was using the memory.
package com.blazebaal.venice

import android.content.Context
import android.os.Debug
import java.util.concurrent.atomic.AtomicLong

object MemTrack {
    /** bytes in vertex buffers (render/Gl.kt Mesh) right now */
    val vbo = AtomicLong()
    /** the largest it has been this run */
    val vboPeak = AtomicLong()
    fun vboAdd(bytes: Long) { val v = vbo.addAndGet(bytes); if (v > vboPeak.get()) vboPeak.set(v) }

    @Volatile var last = ""; private set
    @Volatile var lastPssMb=0; private set
    private var thread: Thread? = null

    /** start the 15 s snapshots (once) */
    fun start(ctx: Context) {
        if (thread != null) return
        val app = ctx.applicationContext
        thread = Thread({
            while (true) {
                try {
                    last = snapshot()
                    app.getSharedPreferences("reports", Context.MODE_PRIVATE).edit().putString("lastMem", last).apply()
                    Thread.sleep(15_000)
                } catch (_: InterruptedException) { break } catch (_: Throwable) { try { Thread.sleep(15_000) } catch (_: InterruptedException) { break } }
            }
        }, "memtrack").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    /** one line: what is using memory now (MB) */
    fun snapshot(): String {
        val rt = Runtime.getRuntime()
        val java = (rt.totalMemory() - rt.freeMemory()) shr 20
        val native = Debug.getNativeHeapAllocatedSize() shr 20
        val mi = Debug.MemoryInfo(); Debug.getMemoryInfo(mi)
        lastPssMb=mi.totalPss/1024
        fun stat(k: String) = (mi.getMemoryStat(k)?.toLongOrNull() ?: -1L) / 1024
        return "mem: total ${mi.totalPss / 1024} · java $java/${rt.maxMemory() shr 20} · native $native · graphics ${stat("summary.graphics")} · " +
            "code ${stat("summary.code")} · vbo ${vbo.get() shr 20} (peak ${vboPeak.get() shr 20}) MB"
    }

    /** the snapshot saved before the last exit (for that exit's report) */
    fun saved(ctx: Context): String = ctx.getSharedPreferences("reports", Context.MODE_PRIVATE).getString("lastMem", "") ?: ""
}
