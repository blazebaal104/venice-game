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

    /** the GL context went, and every buffer with it */
    fun vboClear() { vbo.set(0) }

    @Volatile var last = ""; private set
    @Volatile var lastPssMb=0; private set
    private var thread: Thread? = null
    private val born = android.os.SystemClock.elapsedRealtime()
    @Volatile private var before = ""
    /** what the player is doing (render/GameRenderer): place, page, job */
    @Volatile var where = ""

    /** how short of memory the phone is: 0 no, 1 getting there, 2 the system is about to close somebody. Whoever keeps things for later
     *  (boats' hulls, shops, the city ahead) keeps less of them meanwhile */
    @Volatile var tight = 0; private set
    @Volatile private var tightAt = 0L; private var am: android.app.ActivityManager? = null; private val mi = android.app.ActivityManager.MemoryInfo()
    /** a phone with 4 GB or less */ @Volatile var small = false; private set
    /** the system says so (MainActivity.onTrimMemory) */
    fun warn(level: Int) { if (level >= tight) { tight = level; tightAt = android.os.SystemClock.elapsedRealtime() } }
    /** free memory against the mark at which Android starts closing apps; an alarm lasts at least 40 s */
    private fun look() { val a = am ?: return; a.getMemoryInfo(mi); small = mi.totalMem / 1048576 in 1..4500; val n = level(mi.availMem, mi.threshold, mi.lowMemory)
        if (n > 0 && tight == 0) com.blazebaal.venice.core.PlanRoom.forget(); if (n >= tight) { if (n > 0) warn(n) } else if (android.os.SystemClock.elapsedRealtime() - tightAt > 40_000) tight = n }
    fun level(avail: Long, mark: Long, low: Boolean) = if (low || avail < mark + (mark shr 2)) 2 else if (avail < mark * 2) 1 else 0

    /** start the 15 s snapshots (once) */
    fun start(ctx: Context) {
        if (thread != null) return
        val app = ctx.applicationContext; am = app.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        // the last run's words are put aside before this run writes its own over them: an out-of-memory report used to
        // carry the 17 MB of the launch that sent it (Galaxy A15, build 585)
        val p = app.getSharedPreferences("reports", Context.MODE_PRIVATE)
        before = p.getString("lastMem", "") ?: ""; p.edit().putString("lastMem", "").apply()
        thread = Thread({
            while (true) {
                try {
                    last = snapshot()
                    app.getSharedPreferences("reports", Context.MODE_PRIVATE).edit().putString("lastMem", "$last · $where · ${(android.os.SystemClock.elapsedRealtime() - born) / 60000} min").apply()
                    for (i in 0..4) { look(); Thread.sleep(3_000) }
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
            "code ${stat("summary.code")} · vbo ${vbo.get() shr 20} (peak ${vboPeak.get() shr 20}) · tex ${com.blazebaal.venice.render.TexBook.bytes shr 20} in ${com.blazebaal.venice.render.TexBook.count} MB" + (if (tight > 0) " · tight $tight" else "") + (if (this.mi.totalMem > 0) " · free ${this.mi.availMem shr 20} of ${this.mi.totalMem shr 20}, mark ${this.mi.threshold shr 20}" else "")
    }

    /** the last snapshot of the run before this one (for the report of how it ended) */
    fun saved(): String = before
}
