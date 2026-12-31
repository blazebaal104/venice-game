// How long the loading took and where it was, written down as it happens: a freeze at the start is reported by the next
// launch (Reports), and until now it said nothing of what the game was doing.
package com.blazebaal.venice.render

import com.blazebaal.venice.SelfTest

object BootLog {
    private var t0 = 0L; private var at = 0L; private var worst = 0L; private var worstAt = ""; private var piece = 0L; private var sum = 0L; private var label = ""
    private val slow = StringBuilder(); private var file: java.io.File? = null; private var last = ""
    @Volatile private var on = false

    /** what the last run's loading left behind ("" if it went through): read once, before this run writes its own */
    fun before(ctx: android.content.Context): String { if (file == null) open(ctx); return last }
    @Synchronized private fun open(ctx: android.content.Context) { if (file != null) return; val f = java.io.File(ctx.filesDir, "boot.txt"); last = try { f.readText() } catch (_: Exception) { "" }; file = f }
    fun start(ctx: android.content.Context) { open(ctx); Program.timed = ::shader; on = true; t0 = System.nanoTime(); worst = 0; worstAt = ""; slow.setLength(0) }
    fun begin(l: String) { label = l; at = System.nanoTime(); piece = 0; sum = 0; keep() }
    fun piece(ms: Long) { sum += ms; if (ms > piece) piece = ms; if (ms > worst) { worst = ms; worstAt = label } }
    fun shader(name: String, ms: Long) { if (on && ms >= 100) slow.append(name).append(' ').append(ms).append("; "); if (SelfTest.on) android.util.Log.i("VeniceTest", "TOP SHADER $ms ms $name") }
    fun end(l: String) { if (SelfTest.on) android.util.Log.i("VeniceTest", "TOP BOOT $sum ms, longest piece $piece ms, $l") }
    private fun keep() { val s = "loading, ${(System.nanoTime() - t0) / 1000000L} ms in, at \"$label\" · longest piece so far $worst ms ($worstAt) · shaders $slow"; try { file?.writeText(s) } catch (_: Exception) { } }
    /** through: the time goes into the memory line of the reports */
    fun done(ctx: android.content.Context) { on = false; val s = "loaded in ${(System.nanoTime() - t0) / 1000000L} ms, longest piece $worst ms ($worstAt) · shaders $slow"
        if (SelfTest.on) android.util.Log.i("VeniceTest", "TOP BOOTED $s"); try { file?.writeText(s) } catch (_: Exception) { } }
}
