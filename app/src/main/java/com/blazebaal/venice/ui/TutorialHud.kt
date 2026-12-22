// The tutorial on the HUD: the current first step as a card at the top (what to do, a step counter, SALTA), then the
// contextual hints, once each, fading after a while. Feeds core/Tutorial from what the HUD can see; saves its progress.
package com.blazebaal.venice.ui

import android.content.Context
import android.graphics.*
import com.blazebaal.venice.core.Tutorial
import kotlin.math.*

class TutorialHud(private val ink: Ink, private val ctx: Context) {
    private val st = Tutorial.State()
    private var lastCam = -1
    private var loaded = false
    private var w = 0f; private var s = 1f; private var margin = 0f

    private var under = 0f
    /** where the card ends, 0 when there is none (the event lines go under it) */
    var bottom = 0f; private set
    /** clear of the minimap, of the row under the buttons (or the job's banner) and of the throttle's column */
    private fun cardRect(): RectF { val x0 = margin + 226 * s; val x1 = w - margin - 168 * s; val cw = min(x1 - x0, 420 * s); val y = max(margin + 88 * s, under + 8 * s); val cx = (x0 + x1) / 2
        return RectF(cx - cw / 2, y, cx + cw / 2, y + 68 * s) }
    private fun skipRect(): RectF { val r = cardRect(); return RectF(r.right - 74 * s, r.bottom - 30 * s, r.right - 10 * s, r.bottom - 8 * s) }

    private fun save() { ctx.getSharedPreferences("venice", Context.MODE_PRIVATE).edit().putString("tutorialSteps", Tutorial.save()).apply() }

    fun draw(c: Canvas, width: Float, scale: Float, marg: Float, below: Float = 0f) {
        under = below; bottom = 0f
        if (!loaded) { loaded = true
            // the steps once shared the setting's own key ("tutorial", on or off): whichever was written last crashed the
            // other at the next start. Theirs is "tutorialSteps" now; what was saved under the old one is taken over
            val p = ctx.getSharedPreferences("venice", Context.MODE_PRIVATE); val all = p.all
            Tutorial.load(all["tutorialSteps"] as? String ?: all["tutorial"] as? String) }
        w = width; s = scale; margin = marg
        val now = System.currentTimeMillis()
        // what the tutorial sees
        st.engineOn = Controls.engineOn; st.lever = Controls.lever; st.steer = Controls.steer(); st.kmh = GameState.speedKmh
        if (Controls.screen == Screen.MAP) st.mapOpened = true
        if (Controls.screen == Screen.JOBS) st.jobsOpened = true
        if (lastCam >= 0 && Controls.cameraMode != lastCam) st.cameraChanged = true
        lastCam = Controls.cameraMode
        if (Tutorial.update(st, now)) save()
        // the situations for the hints
        var changed = false
        fun sit(id: String, cond: Boolean) { if (cond && Tutorial.situation(id, now)) changed = true }
        sit("fuel_near", GameState.fuelNearDist in 1f..35f)
        sit("fuel_low", GameState.fuelFrac in 0.001f..0.24f)
        sit("damage", GameState.hits >= 1)
        sit("moor_angle", GameState.moorHint.contains("parallelo") || GameState.errandHint.contains("parallelo"))
        sit("fish_zone", GameState.fishPhase == 1)
        sit("fish_reel", GameState.fishPhase == 5)
        sit("market_closed", GameState.fishMarket.isNotEmpty() && !GameState.fishMarketOpen)
        sit("traghetto", GameState.traghettoPhase >= 0)
        sit("police", GameState.policePhase == 2)
        sit("tow", Settings.damage && GameState.repairTowFee >= 0)
        if (changed) save()

        val r = cardRect()
        // at work the job's own banner says what to do: the first steps wait for the shift to end
        if (Tutorial.active && com.blazebaal.venice.jobs.JobBook.active != null) return
        if (Tutorial.active) {
            val stp = Tutorial.STEPS[Tutorial.step]; bottom = r.bottom
            ink.panel(r, 18 * s, Color.argb(200, 255, 214, 90))
            ink.label("TUTORIAL  ${Tutorial.step + 1}/${Tutorial.STEPS.size}", r.left + 14 * s, r.top + 18 * s, 8.5f, Theme.YELLOW, spacing = 0.14f)
            ink.label(stp.title.uppercase(), r.left + 14 * s, r.top + 36 * s, 14f, Theme.TEXT, face = Theme.black)
            fit(c, stp.text, r.left + 14 * s, r.top + 50 * s, r.width() - 100 * s, 10f)
            val sk = skipRect(); ink.panel(sk, 11 * s); ink.label("SALTA", sk.centerX(), sk.centerY() + 4 * s, 10f, Theme.TEXT_DIM, Paint.Align.CENTER, Theme.black, 0.08f)
            return
        }
        // a just-finished tutorial: a short well done
        if (now - Tutorial.stepDoneAt < 3500L && Tutorial.stepDoneAt > 0L && Tutorial.step == Tutorial.STEPS.size) {
            bottom = r.bottom
            ink.panel(r, 18 * s, Color.argb(200, 120, 230, 160))
            ink.label("TUTORIAL COMPLETATO", r.centerX(), r.centerY() - 2 * s, 14f, Theme.TEXT, Paint.Align.CENTER, Theme.black)
            ink.label("Puoi rivederlo in Impostazioni", r.centerX(), r.centerY() + 16 * s, 10.5f, Theme.TEXT_DIM, Paint.Align.CENTER)
            return
        }
        val h = Tutorial.hint ?: return
        val age = now - Tutorial.hintAt
        if (age > 9000L) { Tutorial.clearHint(); return }
        bottom = r.bottom
        val a = (min(1f, age / 300f) * min(1f, (9000L - age) / 600f)).coerceIn(0f, 1f)
        val layer = c.saveLayerAlpha(r.left - 4, r.top - 4, r.right + 4, r.bottom + 4, (255 * a).toInt())
        ink.panel(r, 18 * s, Color.argb(160, 120, 200, 255))
        ink.icon("info", r.left + 22 * s, r.top + 24 * s, Color.rgb(140, 200, 255), 0.9f)
        ink.label("SUGGERIMENTO", r.left + 42 * s, r.top + 24 * s, 8.5f, Color.rgb(140, 200, 255), spacing = 0.14f)
        fit(c, h, r.left + 14 * s, r.top + 46 * s, r.width() - 28 * s, 11f)
        c.restoreToCount(layer)
    }

    /** text over up to two lines */
    private fun fit(c: Canvas, text: String, x: Float, y: Float, maxW: Float, size: Float) {
        if (ink.width(text, size, Theme.condensed) <= maxW) { ink.label(text, x, y, size, Theme.TEXT_DIM, face = Theme.condensed); return }
        val words = text.split(" "); var line = ""; var k = 0
        for ((i, wd) in words.withIndex()) {
            val t = if (line.isEmpty()) wd else "$line $wd"
            if (ink.width(t, size, Theme.condensed) > maxW && line.isNotEmpty()) {
                ink.label(line, x, y + k * size * 1.25f * s, size, Theme.TEXT_DIM, face = Theme.condensed); k++; line = wd
                if (k == 1) { var rest = words.drop(i).joinToString(" "); var fs = size; while (fs > 8f && ink.width(rest, fs, Theme.condensed) > maxW) fs -= 0.5f
                    ink.label(rest, x, y + k * size * 1.25f * s, fs, Theme.TEXT_DIM, face = Theme.condensed); return }
            } else line = t
        }
        ink.label(line, x, y + k * size * 1.25f * s, size, Theme.TEXT_DIM, face = Theme.condensed)
    }

    fun down(x: Float, y: Float): Boolean {
        if (Tutorial.active && com.blazebaal.venice.jobs.JobBook.active == null && skipRect().contains(x, y)) { Tutorial.skip(); save(); return true }
        if (Tutorial.hint != null && cardRect().contains(x, y)) { Tutorial.clearHint(); return true }
        return false
    }
}
