// Keeps the phone cool. A phone has no fan: if the game runs it flat out, after a few minutes the system throttles the
// CPU and GPU hard (120 fps -> 40). Two things stop that before it happens:
//  1. A performance hint session (Android 12+, ADPF): every frame the render thread tells the system how long its work
//     took against the frame budget. The scheduler then runs it on the cores and clocks that just make the budget,
//     instead of boosting the big cores to their top frequency every frame (most of the heat).
//  2. A thermal governor: every 2 s it reads the thermal headroom (Android 11+, 0 = cold, 1 = the point where the
//     system starts throttling) and lowers the frame rate cap a step at a time once it is there: 120 -> 90 -> 60 -> 45,
//     and back up only when the phone has cooled down (with a margin, so it doesn't seesaw). Without a headroom value
//     (some phones), the thermal status does the same job, later.
// fps(): the frame rate to hold right now (the setting, or less while the phone is hot).
package com.blazebaal.venice

import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.blazebaal.venice.ui.Settings

object Thermal {
    private var pm: PowerManager? = null
    private var hint: Any? = null                 // PerformanceHintManager.Session (API 31+)
    private var hintBudget = 0L
    @Volatile var headroom = Float.NaN; private set
    @Volatile var status = 0; private set
    /** steps down from the setting: 0 = none, 1 = 90 cap, 2 = 60, 3 = 45 */
    @Volatile var step = 0; private set
    private var lastPoll = 0L
    private var stepSince = 0L

    private var hintManager: Any? = null

    /** the display's refresh rates at the current resolution (set by the activity), and the one it runs at now */
    @Volatile var modes: FloatArray? = null
    @Volatile var displayHz = 0f

    fun init(ctx: Context) {
        // the app's, not the page's, and once: Android kept every page that had ever asked, with its whole city (150 MB each)
        if (pm != null) return
        val app = ctx.applicationContext; pm = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (Build.VERSION.SDK_INT >= 31) try { hintManager = app.getSystemService(android.os.PerformanceHintManager::class.java) } catch (_: Throwable) { }
        if (Build.VERSION.SDK_INT >= 29) try { pm?.addThermalStatusListener { s -> status = s } } catch (_: Throwable) { }
    }

    /** the fastest the display offers right now (0 unknown). With Power saving on, or Samsung's "Motion smoothness:
     *  Standard", a 120 Hz phone offers only 60: asking for 120 then only made the dynamic resolution sink to its
     *  floor chasing frames the screen can't show (the S21 Ultra's reports: 60 Hz, target 120, 75 % resolution) */
    fun maxHz(): Int { val m = modes ?: return 0; var b = 0f; for (x in m) if (x > b) b = x; return (b + 0.5f).toInt() }
    /** Power saving on (it also caps the GPU clock on Samsung: an S21 Ultra's Mali at 403 of 858 MHz) */
    @Volatile var powerSave = false

    fun fps(): Int {
        val hzCap = maxHz().let { if (it >= 30) it else Int.MAX_VALUE }
        val set = minOf(if (Bench.testTarget > 0) Bench.testTarget else Settings.fpsTarget, hzCap)
        val heat = when (step) { 0 -> set; 1 -> 90; 2 -> 60; else -> 45 }
        // An explicit capacity test bypasses only load pacing. Heat limits remain active.
        if (Bench.testTarget > 0) return minOf(set, heat)
        // The player's setting is what we aim for. Above 60 the load never lowers it: the dynamic resolution takes the
        // load, and a phone that renders 90-110 runs 90-110, not a "steady" 60. (Rounding every step down to a rate the
        // panel shows evenly made one step from 120 on a 60/120 Hz screen a drop to 60, and the S26 stayed there.)
        // Only a 60 that can't be held (Semplice, weak GPUs) falls back to a steady 30, and only heat lowers the rest.
        val cap = minOf(heat, if (loadStep > 0 && set <= 60) 30 else set)
        // in a workshop's hall or the dealer's showroom (a menu over a still picture): never above 60 - a phone left
        // there at 120 only gets hot (a 30 setting stays 30)
        val place = if (com.blazebaal.venice.core.Workshop.inside() || com.blazebaal.venice.core.Dealer.inside()) 60 else Int.MAX_VALUE
        return minOf(minOf(set, cap), place).coerceAtLeast(minOf(30, set))
    }

    // ---- the GPU can't hold the setting even at the lowest resolution: a lower, steady rate instead
    // (an S26 at "120" ran ~66 fps at the lowest resolution: uneven on a 120 Hz screen AND blurrier than needed; at
    // 90 or 60 the frames come evenly and the resolution climbs back up). Same steps as the heat: 90, 60.
    /** 0 = none, 1 = 90 cap, 2 = 60 cap (never lower for load alone: 45 is only for heat) */
    @Volatile var loadStep = 0; private set
    private var lateAtMin = 0f
    private var probeAt = 0L; private var probeWait = 20_000_000_000L; private var probing = false; private var probeT = 0f

    /** once a frame from the resolution scaler: [late] = frames over the budget, [atMin] = already at the lowest
     *  resolution, [atMax] = at the highest */
    fun load(dt: Float, late: Boolean, atMin: Boolean, atMax: Boolean) {
        val now = System.nanoTime()
        val lim = if (Settings.fpsTarget in 31..60 && Settings.simple) 1 else 0    // only Semplice's 60 -> 30
        if (loadStep > lim) loadStep = lim
        lateAtMin = if (late && atMin) lateAtMin + dt else max(0f, lateAtMin - dt * 0.5f)
        if (probing) {
            probeT += dt
            if (lateAtMin > 2f) { loadStep++; probing = false; lateAtMin = 0f; probeAt = now; probeWait = min(probeWait * 2, 600_000_000_000L) }  // it can't: back down, wait longer next time
            else if (probeT > 20f) { probing = false; probeWait = 20_000_000_000L }                                                                 // it holds: stay up
            return
        }
        if (lateAtMin > 3f && loadStep < lim) { loadStep++; lateAtMin = 0f; probeAt = now; return }
        // headroom: try the next rate up now and then (at the top resolution, after a while)
        if (loadStep > 0 && atMax && !late && now - probeAt > probeWait) { loadStep--; probing = true; probeT = 0f; lateAtMin = 0f }
    }
    private fun max(a: Float, b: Float) = if (a > b) a else b
    private fun min(a: Long, b: Long) = if (a < b) a else b

    /** call once per frame from the GL thread with the time the frame's work took (ns) */
    fun frame(workNs: Long) {
        val budget = 1_000_000_000L / fps()
        if (Build.VERSION.SDK_INT >= 31) try {
            if (hint == null) {
                val mgr = hintManager as? android.os.PerformanceHintManager
                hint = mgr?.createHintSession(intArrayOf(android.os.Process.myTid()), budget) ?: Unit
                hintBudget = budget
            }
            val s = hint as? android.os.PerformanceHintManager.Session
            if (s != null) {
                if (budget != hintBudget) { s.updateTargetWorkDuration(budget); hintBudget = budget }
                s.reportActualWorkDuration(workNs.coerceAtLeast(1L))
            }
        } catch (_: Throwable) { hint = Unit }
        val now = System.nanoTime()
        if (now - lastPoll < 2_000_000_000L) return
        lastPoll = now
        if (Build.VERSION.SDK_INT >= 30) try { headroom = pm?.getThermalHeadroom(10) ?: Float.NaN } catch (_: Throwable) { }
        try { powerSave = pm?.isPowerSaveMode == true } catch (_: Throwable) { }
        // what the heat says the step should be
        // Only once the system really throttles. Samsung reports "moderate" ("no impact yet", per Android) for a phone
        // that is merely warm - an S26 at ~39 C - and that used to mean a 60 cap a few minutes into every session with
        // 120 set. Now the setting holds until the system says severe (it is throttling): then 90, 60, 45 as it gets worse.
        val want = if (!headroom.isNaN() && headroom > 0f) when {
            headroom >= 1.15f -> 3
            headroom >= 1.05f -> 2
            headroom >= 0.95f -> 1
            else -> 0
        } else when {
            status >= PowerManager.THERMAL_STATUS_EMERGENCY -> 3
            status >= PowerManager.THERMAL_STATUS_CRITICAL -> 2
            status >= PowerManager.THERMAL_STATUS_SEVERE -> 1
            else -> 0
        }
        // down at once when hotter; up one step at a time, only after 20 s well below the threshold
        val cool = if (!headroom.isNaN() && headroom > 0f) headroom < when (step) { 1 -> 0.85f; 2 -> 0.95f; 3 -> 1.05f; else -> 0f } else want < step
        if (want > step) { step = want; stepSince = now }
        else if (step > 0 && cool && now - stepSince > 20_000_000_000L) { step--; stepSince = now }
    }
}
