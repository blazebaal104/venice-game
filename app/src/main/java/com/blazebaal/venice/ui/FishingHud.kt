// The fisherman's controls in their plain form: every step of the session can be played with them. (The full HUD - arc,
// drag to aim, rod steering, distance, stamina - is still to be made on the same calls of jobs/FishingRun.)
package com.blazebaal.venice.ui

import android.graphics.*
import com.blazebaal.venice.core.FishData
import com.blazebaal.venice.core.Fishing.Phase
import com.blazebaal.venice.jobs.FishingRun
import com.blazebaal.venice.jobs.JobBook
import kotlin.math.*

class FishingHud(private val ink: Ink) {
    private var holdId = -1
    private var s = 1f; private var w = 0f; private var h = 0f; private var margin = 0f
    private val act = RectF(); private val quit = RectF(); private val sell = RectF(); private val card = RectF(); private val keep = RectF(); private val free = RectF(); private val bar = RectF()

    private fun lay() {
        act.set(w / 2f - 92 * s, h - margin - 66 * s, w / 2f + 92 * s, h - margin - 14 * s); quit.set(act.right + 14 * s, act.top + 8 * s, act.right + 144 * s, act.bottom - 8 * s)
        sell.set(w / 2f - 80 * s, h - margin - 122 * s, w / 2f + 80 * s, h - margin - 80 * s)
        // to the right: the fish is held up in the middle of the picture
        val cw = min(w * 0.32f, 270 * s); card.set(w - margin - cw, h * 0.2f, w - margin, h * 0.2f + 190 * s)
        keep.set(card.centerX() + 5 * s, card.bottom - 50 * s, card.right - 12 * s, card.bottom - 12 * s); free.set(card.left + 12 * s, keep.top, card.centerX() - 5 * s, keep.bottom)
    }
    private fun button(c: Canvas, r: RectF, text: String, top: Int, bot: Int, size: Float) {
        ink.fill.style = Paint.Style.FILL; ink.fill.alpha = 255; ink.fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, top, bot, Shader.TileMode.CLAMP)
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, ink.fill); ink.fill.shader = null
        ink.label(text, r.centerX(), r.centerY() + size * 0.36f * s, size, Color.rgb(6, 26, 32), Paint.Align.CENTER, Theme.black, 0.05f)
    }
    private fun canQuit(p: Phase) = p == Phase.STANCE || p == Phase.WAIT || p == Phase.BITE || p == Phase.FIGHT

    fun draw(c: Canvas, width: Float, height: Float, scale: Float, marg: Float) {
        if (GameState.fishPhase < 0) return
        s = scale; w = width; h = height; margin = marg; lay()
        val f = JobBook.fishing; val ph = f.phase; val blue = Color.rgb(120, 236, 248); val deep = Color.rgb(16, 150, 176)
        if (GameState.fishMarket.isNotEmpty() && !f.away) { val o = GameState.fishMarketOpen; button(c, sell, if (o) "VENDI IL PESCATO" else "MERCATO CHIUSO", if (o) Color.rgb(120, 230, 160) else Color.GRAY, if (o) Color.rgb(30, 150, 90) else Color.DKGRAY, 12f) }
        val text = when (ph) { Phase.READY -> "PREPARA LA CANNA"; Phase.STANCE -> "TIENI PER CARICARE"; Phase.CHARGE -> "LASCIA!"; Phase.WAIT -> "RITIRA"; Phase.BITE -> "TIRA!"; Phase.FIGHT -> if (f.reeling) "RECUPERO…" else "MULINELLO"; else -> "" }
        if (text.isNotEmpty()) button(c, act, text, if (ph == Phase.BITE) Color.rgb(255, 120, 90) else blue, if (ph == Phase.BITE) Color.rgb(200, 30, 20) else deep, 14f)
        if (canQuit(ph)) { ink.panel(quit, 18 * s); ink.label("SMETTI DI PESCARE", quit.centerX(), quit.centerY() + 4 * s, 10f, Theme.TEXT, Paint.Align.CENTER, Theme.black) }
        if (ph == Phase.CHARGE || ph == Phase.FIGHT) {
            val k = (if (ph == Phase.CHARGE) f.power else f.fight.gauge).coerceIn(0f, 1f); bar.set(act.left, act.top - 28 * s, act.right, act.top - 14 * s)
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(150, 0, 0, 0); c.drawRoundRect(bar, 7 * s, 7 * s, ink.fill)
            val good = if (ph == Phase.CHARGE) k in FishData.sweet0..FishData.sweet1 else k in 0.12f..0.78f
            ink.fill.color = if (good) Color.rgb(110, 240, 160) else if (ph == Phase.FIGHT && k > 0.78f) Color.rgb(255, 70, 50) else Color.rgb(250, 220, 90)
            val r = bar.right; bar.right = bar.left + bar.width() * k; c.drawRoundRect(bar, 7 * s, 7 * s, ink.fill); bar.right = r
            if (ph == Phase.FIGHT) ink.label("${f.fight.hint(f.reeling, f.rod).text}  ${f.fight.dist.roundToInt()} m", bar.centerX(), bar.top - 8 * s, 15f, Theme.TEXT, Paint.Align.CENTER, Theme.black)
        }
        val k = f.current; if (ph != Phase.CARD || k == null) return
        ink.panel(card, 22 * s, if (FishingRun.cardRecord) Color.argb(220, 255, 214, 90) else Color.argb(120, 120, 230, 245))
        fun line(t: String, y: Float, size: Float, col: Int, face: Typeface = Theme.condensed) { var z = size; while (z > 8f && ink.width(t, z, face) > card.width() - 28 * s) z -= 0.5f; ink.label(t, card.left + 14 * s, card.top + y * s, z, col, face = face) }
        line(k.sp.it, 30f, 21f, Theme.TEXT, Theme.black); line(k.sp.sci, 47f, 11.5f, Theme.TEXT_DIM); line("In veneziano: «${k.sp.ven}»", 63f, 11.5f, Color.rgb(90, 220, 235), Theme.condensedBold)
        line("${String.format(java.util.Locale.ITALY, "%.1f", k.cm)} cm  ·  ${String.format(java.util.Locale.ITALY, "%.2f", k.kg)} kg", 90f, 17f, Theme.TEXT, Theme.black)
        line("${FishData.RARITY[k.sp.rarity]}  ·  qualità ${k.quality} su 5${if (FishingRun.cardRecord) "  ·  RECORD!" else ""}", 108f, 12f, Theme.YELLOW, Theme.condensedBold); line(k.place, 124f, 11f, Theme.TEXT_DIM)
        button(c, free, "RILASCIA", Color.rgb(210, 224, 232), Color.rgb(130, 150, 165), 12f); button(c, keep, if (f.fits) "TIENI" else "PIENA", if (f.fits) blue else Color.GRAY, if (f.fits) deep else Color.DKGRAY, 12f)
    }

    /** a finger down: true if the fishing HUD took it */
    fun down(id: Int, x: Float, y: Float): Boolean {
        if (GameState.fishPhase < 0) return false
        val f = JobBook.fishing; val ph = f.phase
        if (!f.away && GameState.fishMarket.isNotEmpty() && sell.contains(x, y)) { FishingRun.sell(); return true }
        if (ph == Phase.CARD) { if (keep.contains(x, y)) FishingRun.keep() else if (free.contains(x, y)) FishingRun.letGo(); return card.contains(x, y) }
        if (canQuit(ph) && quit.contains(x, y)) { FishingRun.quit(); return true }
        if (act.contains(x, y)) when (ph) {
            Phase.READY -> { FishingRun.prepare(); return true }
            Phase.STANCE -> { holdId = id; FishingRun.charge(); return true }
            Phase.WAIT -> { FishingRun.retrieve(); return true }
            Phase.BITE -> { FishingRun.strike(); return true }
            Phase.FIGHT -> { holdId = id; FishingRun.reel(true); return true }
            else -> {}
        }
        if (f.away) FishingRun.tap()
        return false
    }
    fun up(id: Int) { if (holdId >= 0 && (id == holdId || id == -2)) { holdId = -1; FishingRun.reel(false); FishingRun.release() } }
}

/** the errand jobs' HUD (cargo, water ambulance): the chip with the job, where to, the clock or the patient's health,
 *  the load; the ORMEGGIA button (or what is missing for it) */
class ErrandHud(private val ink: Ink) {
    private var s = 1f; private var w = 0f; private var h = 0f; private var margin = 0f
    private fun moorRect() = RectF(w / 2f - 60 * s, h - margin - 54 * s, w / 2f + 60 * s, h - margin - 14 * s)

    fun draw(c: Canvas, width: Float, height: Float, scale: Float, marg: Float) {
        val ph = GameState.errandPhase; if (ph < 0) return
        val r = com.blazebaal.venice.jobs.ErrandRun.run ?: return
        s = scale; w = width; h = height; margin = marg
        val t = (System.nanoTime() / 1e6 % 1e7).toFloat()
        if (ph == 0 || ph == 3) {
            if (GameState.errandCan) {
                val b = moorRect(); val pk = 0.5f + 0.5f * sin(t / 220f)
                val sv = c.save(); c.scale(1f + 0.04f * pk, 1f + 0.04f * pk, b.centerX(), b.centerY())
                ink.fill.style = Paint.Style.FILL; ink.fill.alpha = 255
                ink.fill.shader = LinearGradient(0f, b.top, 0f, b.bottom, Color.rgb(255, 222, 100), Color.rgb(240, 168, 18), Shader.TileMode.CLAMP)
                c.drawRoundRect(b, 20 * s, 20 * s, ink.fill); ink.fill.shader = null
                ink.label("ORMEGGIA", b.centerX(), b.centerY() + 4 * s, 12f, Color.rgb(30, 22, 4), Paint.Align.CENTER, Theme.black, 0.1f)
                c.restoreToCount(sv)
            } else if (GameState.errandHint.isNotEmpty() && GameState.errandHint != "Avvicinati al punto") {
                ink.label(GameState.errandHint.uppercase(), w / 2f, h - margin - 30 * s, 12f, Theme.TEXT, Paint.Align.CENTER, spacing = 0.06f)
            }
        }
    }
    fun down(x: Float, y: Float): Boolean {
        val ph = GameState.errandPhase
        if ((ph == 0 || ph == 3) && GameState.errandCan && moorRect().contains(x, y)) { GameState.errandMoor = true; return true }
        return false
    }
}

/** the traghetto's HUD: the crossing, the passengers, the oar button with the stroke's rhythm, the moor button */
class TraghettoHud(private val ink: Ink) {
    private var s = 1f; private var w = 0f; private var h = 0f; private var margin = 0f
    private fun oarRect() = RectF(w / 2f + 70 * s, h - margin - 92 * s, w / 2f + 170 * s, h - margin - 14 * s)
    private fun moorRect() = RectF(w / 2f - 60 * s, h - margin - 54 * s, w / 2f + 60 * s, h - margin - 14 * s)

    fun draw(c: Canvas, width: Float, height: Float, scale: Float, marg: Float) {
        val ph = GameState.traghettoPhase; if (ph < 0) return
        val r = com.blazebaal.venice.jobs.TraghettoRun.run ?: return
        s = scale; w = width; h = height; margin = marg
        val t = (System.nanoTime() / 1e6 % 1e7).toFloat()
        // the oar: a round button that breathes with the beat; the rhythm ring fills with good strokes
        if (ph == 0 || ph == 3) {
            val b = oarRect(); val cx = b.centerX(); val cy = b.centerY(); val rr = b.width() / 2
            val beatK = (r.sinceStroke / r.beat).coerceIn(0f, 2f)
            val ready = kotlin.math.abs(beatK - 1f) < 0.25f
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(90, 0, 0, 0); c.drawCircle(cx, cy + 3 * s, rr, ink.fill)
            ink.fill.color = if (ready) Color.rgb(250, 214, 110) else Color.rgb(70, 60, 44); c.drawCircle(cx, cy, rr, ink.fill)
            ink.stroke.strokeWidth = 6 * s; ink.stroke.strokeCap = Paint.Cap.ROUND
            ink.stroke.color = Color.argb(120, 0, 0, 0); c.drawCircle(cx, cy, rr - 6 * s, ink.stroke)
            ink.stroke.color = Color.rgb(120, 230, 150); c.drawArc(RectF(cx - rr + 6 * s, cy - rr + 6 * s, cx + rr - 6 * s, cy + rr - 6 * s), -90f, 360f * r.rhythm, false, ink.stroke)
            ink.stroke.strokeCap = Paint.Cap.BUTT
            // the beat marker: a dot going round once a beat
            val a = (beatK.coerceAtMost(1f) * 360f - 90f) * kotlin.math.PI.toFloat() / 180f
            ink.fill.color = Color.WHITE; c.drawCircle(cx + kotlin.math.cos(a) * (rr - 6 * s), cy + kotlin.math.sin(a) * (rr - 6 * s), 4 * s, ink.fill)
            ink.label("REMA", cx, cy + 5 * s, 14f, if (ready) Color.rgb(40, 26, 4) else Theme.TEXT, Paint.Align.CENTER, Theme.black, 0.08f)
            ink.label("${String.format("%.1f", r.rowSpeed * 3.6f)} km/h", cx, b.top - 6 * s, 10f, Theme.TEXT_DIM, Paint.Align.CENTER)
        }
        if (ph == 0 || ph == 3) {
            if (GameState.errandCan) {
                val b = moorRect(); val pk = 0.5f + 0.5f * kotlin.math.sin(t / 220f)
                val sv = c.save(); c.scale(1f + 0.04f * pk, 1f + 0.04f * pk, b.centerX(), b.centerY())
                ink.fill.style = Paint.Style.FILL; ink.fill.alpha = 255
                ink.fill.shader = LinearGradient(0f, b.top, 0f, b.bottom, Color.rgb(255, 222, 100), Color.rgb(240, 168, 18), Shader.TileMode.CLAMP)
                c.drawRoundRect(b, 20 * s, 20 * s, ink.fill); ink.fill.shader = null
                ink.label("APPRODA", b.centerX(), b.centerY() + 4 * s, 12f, Color.rgb(30, 22, 4), Paint.Align.CENTER, Theme.black, 0.1f)
                c.restoreToCount(sv)
            } else if (GameState.errandHint.isNotEmpty() && GameState.errandHint != "Avvicinati all'approdo") {
                ink.label(GameState.errandHint.uppercase(), w / 2f, h - margin - 30 * s, 12f, Theme.TEXT, Paint.Align.CENTER, spacing = 0.06f)
            }
        }
    }
    fun down(x: Float, y: Float): Boolean {
        val ph = GameState.traghettoPhase; if (ph < 0) return false
        if ((ph == 0 || ph == 3) && kotlin.math.hypot(x - oarRect().centerX(), y - oarRect().centerY()) < oarRect().width() / 2) { GameState.oarStroke = true; return true }
        if ((ph == 0 || ph == 3) && GameState.errandCan && moorRect().contains(x, y)) { GameState.errandMoor = true; return true }
        return false
    }
}
