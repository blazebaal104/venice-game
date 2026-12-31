// The windscreen of the launch you are on (core/Windscreen), the same for both of you: whoever breaks something of it says how it is now, the other takes it over; hers when you ride, yours
// when you are back at your own wheel, kept until the yard mends it.
package com.blazebaal.venice.jobs

import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.core.Others
import com.blazebaal.venice.core.WindscreenLife
import com.blazebaal.venice.core.net.Wire

object PaneLink {
    private var of = 0; private var told = -1; private var took: ByteArray? = null; private var mine: ByteArray? = null; private var read = false; private var gone = 0; private var saveT = 0f
    /** once a frame on the police's duty; [at]: a place of the launch in the world */
    fun tick(dt: Float, prefs: android.content.SharedPreferences, at: (FloatArray) -> FloatArray) {
        val W = WindscreenLife; if (W.screen == null) return; if (!read) { read = true; prefs.getString("police_pane", "")!!.takeIf { it.isNotEmpty() }?.let { try { mine = android.util.Base64.decode(it, android.util.Base64.NO_WRAP) } catch (e: IllegalArgumentException) { } }; of = Wire.me; W.board(mine); gone = broken() }
        val r = CrewRun.riding; val who = if (r) CrewRun.driverWho else Wire.me
        // from one launch to another: hers as she is, yours as you left it
        if (who != of) { if (of == Wire.me || !r) { if (of == Wire.me) mine = W.pack() }; of = who; took = null; told = -1; W.board(if (r) Others.all("pane")[who] else mine); gone = broken(); W.clinks.clear(); W.chips.clear() }
        for (w in if (r) listOf(who) else CrewRun.aboard.map { it.first }) Others.all("pane")[w]?.let { b -> if (b !== took) { took = b; W.take(b) } }
        if (W.version != told) { told = W.version; if (r || CrewRun.aboard.isNotEmpty() || W.any) Others.keep("pane", W.pack()); saveT = 1.5f }
        if (saveT > 0f) { saveT -= dt; if (saveT <= 0f && !r) { mine = W.pack(); prefs.edit().putString("police_pane", mine?.let { android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP) } ?: "").apply() } }
        val n = broken(); if (n > gone) { val p = at(floatArrayOf(1.9f, 0f, 1.4f)); Audio.event(Audio.EV_GUN, 1f, p[0], p[1], 18f) }; gone = n
        for (c in W.clinks) { val p = at(c); Audio.event(Audio.EV_GUN, c[3], p[0], p[1], 17f) }; W.clinks.clear()
    }
    private fun broken() = (0..2).count { WindscreenLife.gone(it) }
    /** the yard has been at it, or she is a new launch */ fun mend() { WindscreenLife.mend() }
}
