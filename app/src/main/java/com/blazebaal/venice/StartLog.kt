// How long the starts take on real phones: the last ones are kept and go out with the performance test (Impostazioni, Archivio, Prova prestazioni, Invia); one that hangs, or
// takes longer than anybody should wait, makes a report of its own.
package com.blazebaal.venice

import android.content.Context

object StartLog {
    private const val KEEP = 14; private const val SLOW_S = 10f
    private fun prefs(c: Context) = c.getSharedPreferences("starts", Context.MODE_PRIVATE)
    fun add(c: Context, story: String, seconds: Float) {
        android.util.Log.i("Venice", "START $story"); try { prefs(c).edit().putString("last", (all(c) + story).takeLast(KEEP).joinToString("\n")).apply() } catch (_: Exception) { }
        if (seconds > SLOW_S) say(c, "slow start", story)
    }
    fun install(c: Context) { val x = c.applicationContext; com.blazebaal.venice.ui.GameState.starts = { all(x) } }
    private val told = HashSet<String>()
    /** a part of the picture's frame that failed: what and where, once each time the game is opened */
    fun fault(c: Context, what: String, e: Throwable) { if (!told.add(what)) return; say(c, "fault: $what", e.toString() + "\n" + e.stackTrace.take(9).joinToString("\n")) }
    fun hung(c: Context, story: String) = say(c, "start hangs", story)
    fun all(c: Context): List<String> = prefs(c).getString("last", "")!!.split("\n").filter { it.isNotEmpty() }
    private fun say(c: Context, title: String, story: String) { if (SelfTest.on) return; val x = c.applicationContext; Thread({ try { Reports.log(x, Reports.base(x, "exit").put("title", title).put("body", story)) } catch (_: Exception) { } }, "start-report").start() }
}
