// Keeps the phone cool. A phone has no fan: if the game runs it flat out, after a few minutes the system throttles the
// CPU and GPU hard (120 fps -> 40). Two things stop that before it happens:
//  1. A performance hint session (Android 12+, ADPF): every frame the render thread tells the system how long its work
//     took against the frame budget. The scheduler then runs it on the cores and clocks that just make the budget,
//     instead of boosting the big cores to their top frequency every frame (most of the heat).
//  2. A thermal governor: every 2 s it reads the thermal headroom (Android 11+, 0 = cold, 1 = the point where the
//     system starts throttling) and lowers the frame rate cap a step at a time BEFORE that point: 120 -> 90 -> 60 -> 45,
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

    fun init(ctx: Context) {
        pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (Build.VERSION.SDK_INT >= 31) try { hintManager = ctx.getSystemService(android.os.PerformanceHintManager::class.java) } catch (_: Throwable) { }
        if (Build.VERSION.SDK_INT >= 29) try { pm?.addThermalStatusListener { s -> status = s } } catch (_: Throwable) { }
    }

    fun fps(): Int {
        val set = Settings.fpsTarget
        val cap = when (step) { 0 -> set; 1 -> 90; 2 -> 60; else -> 45 }
        return minOf(set, cap).coerceAtLeast(30)
    }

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
        // what the heat says the step should be
        val want = if (!headroom.isNaN() && headroom > 0f) when {
            headroom >= 0.95f -> 3
            headroom >= 0.85f -> 2
            headroom >= 0.72f -> 1
            else -> 0
        } else when {
            status >= PowerManager.THERMAL_STATUS_SEVERE -> 3
            status >= PowerManager.THERMAL_STATUS_MODERATE -> 2
            status >= PowerManager.THERMAL_STATUS_LIGHT -> 1
            else -> 0
        }
        // down at once when hotter; up one step at a time, only after 20 s well below the threshold
        val cool = if (!headroom.isNaN() && headroom > 0f) headroom < when (step) { 1 -> 0.62f; 2 -> 0.75f; 3 -> 0.85f; else -> 0f } else want < step
        if (want > step) { step = want; stepSince = now }
        else if (step > 0 && cool && now - stepSince > 20_000_000_000L) { step--; stepSince = now }
    }
}
