// The fisherman's HUD: a chip with the zone and the hold, the one big action button (cast, strike, the reel held
// down), the power bar of the cast, the line's tension gauge while reeling, the catch card with the fish in 3D, and
// the SELL button at a market's dock. It reads the session (jobs/JobBook.fishing) and writes taps to GameState.
package com.blazebaal.venice.ui

import android.graphics.*
import com.blazebaal.venice.core.FishData
import com.blazebaal.venice.core.Fishing
import com.blazebaal.venice.jobs.FishingRun
import com.blazebaal.venice.jobs.JobBook
import kotlin.math.*

class FishingHud(private val ink: Ink) {
    private val teal = Color.rgb(90, 220, 235)
    private var reelId = -1
    private var s = 1f; private var w = 0f; private var h = 0f; private var margin = 0f

    private fun actionRect() = RectF(w / 2f - 78 * s, h - margin - 66 * s, w / 2f + 78 * s, h - margin - 14 * s)
    private fun sellRect() = RectF(w / 2f - 70 * s, h - margin - 120 * s, w / 2f + 70 * s, h - margin - 80 * s)
    private fun cardRect(): RectF { val cw = min(w * 0.62f, 520 * s); val ch = min(h * 0.62f, 300 * s); return RectF(w / 2 - cw / 2, h * 0.16f, w / 2 + cw / 2, h * 0.16f + ch) }
    private fun keepRect(): RectF { val r = cardRect(); return RectF(r.centerX() + 8 * s, r.bottom - 54 * s, r.right - 16 * s, r.bottom - 14 * s) }
    private fun freeRect(): RectF { val r = cardRect(); return RectF(r.left + 16 * s, r.bottom - 54 * s, r.centerX() - 8 * s, r.bottom - 14 * s) }

    fun draw(c: Canvas, width: Float, height: Float, scale: Float, marg: Float) {
        val ph = GameState.fishPhase; if (ph < 0) return
        s = scale; w = width; h = height; margin = marg
        val f = JobBook.fishing
        val t = (System.nanoTime() / 1e6 % 1e7).toFloat()
        // ---- the chip, top centre
        val chip = RectF(w / 2 - 150 * s, margin + 6 * s, w / 2 + 150 * s, margin + 48 * s)
        ink.panel(chip, 21 * s)
        ink.icon("fish", chip.left + 22 * s, chip.centerY(), teal, 0.9f)
        val zone = GameState.fishZone
        ink.label("PESCA" + (if (zone.isNotEmpty()) "  ·  ${zone.uppercase()}" else ""), chip.left + 42 * s, chip.top + 16 * s, 8.5f, teal, spacing = 0.12f)
        val line = when (ph) {
            0 -> if (GameState.fishMarket.isNotEmpty()) GameState.fishMarket else "Vai in una zona di pesca"
            1 -> "Fermo in zona: lancia"
            2 -> "Tocca per lanciare"
            3 -> "In attesa dell'abboccata…"
            4 -> "ABBOCCA! FERRA!"
            5 -> "Tieni premuto per recuperare"
            else -> "Preso!"
        }
        ink.label(line.uppercase(), chip.left + 42 * s, chip.top + 33 * s, 11f, Theme.TEXT, face = Theme.black)
        ink.label("${String.format("%.1f", f.holdKg)}/${f.holdCap.toInt()} kg", chip.right - 14 * s, chip.centerY() + 4 * s, 11f, Theme.YELLOW, Paint.Align.RIGHT, Theme.black)
        // ---- the market's dock
        if (GameState.fishMarket.isNotEmpty() && ph <= 1) {
            val b = sellRect()
            val open = GameState.fishMarketOpen
            ink.fill.style = Paint.Style.FILL; ink.fill.alpha = 255
            ink.fill.shader = LinearGradient(0f, b.top, 0f, b.bottom, if (open) Color.rgb(120, 230, 160) else Color.rgb(120, 130, 140), if (open) Color.rgb(30, 150, 90) else Color.rgb(60, 70, 80), Shader.TileMode.CLAMP)
            c.drawRoundRect(b, 20 * s, 20 * s, ink.fill); ink.fill.shader = null
            ink.label(if (open) "VENDI IL PESCATO" else "MERCATO CHIUSO", b.centerX(), b.centerY() + 4 * s, 12f, Color.rgb(8, 24, 14), Paint.Align.CENTER, Theme.black, 0.06f)
        }
        // ---- the action button
        if (ph in 1..5) {
            val b = actionRect()
            val urgent = ph == 4
            val pk = if (urgent) 0.5f + 0.5f * sin(t / 60f) else 0.5f + 0.5f * sin(t / 300f)
            val held = ph == 5 && GameState.fishReel
            val top = if (urgent) Color.rgb(255, 120, 90) else if (held) Color.rgb(140, 250, 255) else Color.rgb(120, 236, 248)
            val bot = if (urgent) Color.rgb(200, 30, 20) else Color.rgb(16, 150, 176)
            val sv = c.save(); c.scale(1f + 0.05f * pk, 1f + 0.05f * pk, b.centerX(), b.centerY())
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(90, 0, 0, 0); c.drawRoundRect(RectF(b.left, b.top + 3 * s, b.right, b.bottom + 3 * s), 26 * s, 26 * s, ink.fill)
            ink.fill.alpha = 255; ink.fill.shader = LinearGradient(0f, b.top, 0f, b.bottom, top, bot, Shader.TileMode.CLAMP)
            c.drawRoundRect(b, 26 * s, 26 * s, ink.fill); ink.fill.shader = null
            val label = when (ph) { 1 -> "LANCIA"; 2 -> "LANCIA!"; 3 -> "RITIRA"; 4 -> "FERRA!"; else -> if (held) "RECUPERO…" else "MULINELLO" }
            ink.label(label, b.centerX(), b.centerY() + 6 * s, 17f, Color.rgb(6, 26, 32), Paint.Align.CENTER, Theme.black, 0.08f)
            c.restoreToCount(sv)
        }
        // the cast's power bar
        if (ph == 2) {
            val b = actionRect(); val bar = RectF(b.left, b.top - 26 * s, b.right, b.top - 12 * s)
            ink.fill.color = Color.argb(150, 0, 0, 0); c.drawRoundRect(bar, 7 * s, 7 * s, ink.fill)
            val p = f.power
            ink.fill.color = Color.rgb((80 + 175 * p).toInt(), (230 - 90 * p).toInt(), 90); c.drawRoundRect(RectF(bar.left, bar.top, bar.left + bar.width() * p, bar.bottom), 7 * s, 7 * s, ink.fill)
            ink.label("${(4f + (FishData.lv(FishData.cast, f.gearLv) - 4f) * p).roundToInt()} m", bar.right + 8 * s, bar.bottom, 11f, Theme.TEXT, face = Theme.black)
        }
        // the tension gauge and the distance while reeling
        if (ph == 5) {
            val b = actionRect()
            val cx = b.centerX(); val cy = b.top - 52 * s; val rr = 44 * s
            val k = (f.tension / f.lineMax).coerceIn(0f, 1.05f)
            ink.stroke.strokeWidth = 9 * s; ink.stroke.strokeCap = Paint.Cap.ROUND
            ink.stroke.color = Color.argb(140, 0, 0, 0); c.drawArc(RectF(cx - rr, cy - rr, cx + rr, cy + rr), 150f, 240f, false, ink.stroke)
            // the danger zone
            ink.stroke.color = Color.argb(160, 230, 40, 30); c.drawArc(RectF(cx - rr, cy - rr, cx + rr, cy + rr), 150f + 240f * 0.8f, 240f * 0.2f, false, ink.stroke)
            val col = if (k > 0.8f) Color.rgb(255, 70, 50) else if (k < 0.15f) Color.rgb(250, 220, 90) else Color.rgb(110, 240, 160)
            ink.stroke.color = col; c.drawArc(RectF(cx - rr, cy - rr, cx + rr, cy + rr), 150f, 240f * k.coerceAtMost(1f), false, ink.stroke)
            ink.stroke.strokeCap = Paint.Cap.BUTT
            ink.label("${f.dist.roundToInt()} m", cx, cy + 2 * s, 18f, Theme.TEXT, Paint.Align.CENTER, Theme.black)
            ink.label(if (k > 0.8f) "MOLLA!" else if (f.slack > 1.2f) "TROPPO LENTA" else if (f.surge > 0.5f) "TIRA!" else "TENSIONE", cx, cy + 18 * s, 9f, col, Paint.Align.CENTER, spacing = 0.1f)
        }
        if (ph == 3) {
            val b = actionRect()
            ink.label("${f.dist.roundToInt()} m · aspetta che il galleggiante vada sotto", b.centerX(), b.top - 12 * s, 11f, Theme.TEXT_DIM, Paint.Align.CENTER)
        }
        // ---- the catch card
        val card = FishingRun.card
        if (ph == 6 && card != null) drawCard(c, card, t)
    }

    private fun drawCard(c: Canvas, k: Fishing.Catch, t: Float) {
        val r = cardRect()
        val age = (System.currentTimeMillis() - FishingRun.cardAt) / 1000f
        val e = (age / 0.35f).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) }
        val sv = c.save(); c.translate(0f, (1f - e) * 40 * s)
        ink.panel(r, 24 * s, if (FishingRun.cardRecord) Color.argb(220, 255, 214, 90) else Color.argb(120, 120, 230, 245))
        val win = RectF(r.left + 14 * s, r.top + 14 * s, r.left + r.width() * 0.52f, r.bottom - 66 * s)
        ink.fill.style = Paint.Style.FILL; ink.fill.alpha = 255
        ink.fill.shader = RadialGradient(win.centerX(), win.centerY(), win.width() * 0.7f, Color.rgb(24, 70, 92), Color.rgb(6, 22, 34), Shader.TileMode.CLAMP)
        c.drawRoundRect(win, 16 * s, 16 * s, ink.fill); ink.fill.shader = null
        FishView.draw(c, k.sp, win, t / 900f, 0.35f + 0.15f * sin(t / 1300f), 0)
        if (FishingRun.cardRecord) ink.label("NUOVO RECORD!", win.centerX(), win.top + 22 * s, 13f, Theme.YELLOW, Paint.Align.CENTER, Theme.black, 0.1f)
        val tx = win.right + 16 * s; val tw = r.right - 16 * s - tx
        fun fit(text: String, y: Float, size: Float, col: Int, face: Typeface = Theme.condensed) {
            var fs = size; while (fs > 8f && ink.width(text, fs, face) > tw) fs -= 0.5f
            ink.label(text, tx, y, fs, col, face = face)
        }
        fit(k.sp.it, r.top + 38 * s, 22f, Theme.TEXT, Theme.black)
        fit(k.sp.sci, r.top + 58 * s, 12f, Theme.TEXT_DIM)
        fit("In veneziano: «${k.sp.ven}»", r.top + 76 * s, 12f, teal, Theme.condensedBold)
        fit("${String.format("%.1f", k.cm)} cm  ·  ${String.format("%.2f", k.kg)} kg", r.top + 108 * s, 18f, Theme.TEXT, Theme.black)
        val v = k.value(System.currentTimeMillis(), JobBook.fishing.iceH, 1f)
        fit("Vale circa € ${String.format("%.2f", v)} a Rialto", r.top + 130 * s, 12.5f, Theme.YELLOW, Theme.condensedBold)
        val bestCm = JobBook.fishing.best[k.sp.id] ?: k.cm
        fit("Record: ${String.format("%.1f", bestCm)} cm  ·  pescati ${JobBook.fishing.count[k.sp.id] ?: 1}", r.top + 150 * s, 11f, Theme.TEXT_DIM)
        // the buttons
        val fb = freeRect(); val kb = keepRect()
        ink.panel(fb, 20 * s); ink.label("LIBERA", fb.centerX(), fb.centerY() + 5 * s, 13f, Theme.TEXT, Paint.Align.CENTER, Theme.black, 0.08f)
        val room = JobBook.fishing.holdKg + k.kg <= JobBook.fishing.holdCap
        ink.fill.style = Paint.Style.FILL; ink.fill.alpha = 255
        ink.fill.shader = LinearGradient(0f, kb.top, 0f, kb.bottom, if (room) Color.rgb(120, 236, 248) else Color.rgb(120, 130, 140), if (room) Color.rgb(16, 150, 176) else Color.rgb(60, 70, 80), Shader.TileMode.CLAMP)
        c.drawRoundRect(kb, 20 * s, 20 * s, ink.fill); ink.fill.shader = null
        ink.label(if (room) "IN STIVA" else "STIVA PIENA", kb.centerX(), kb.centerY() + 5 * s, 13f, Color.rgb(6, 26, 32), Paint.Align.CENTER, Theme.black, 0.08f)
        c.restoreToCount(sv)
    }

    /** a finger down: true if the fishing HUD took it */
    fun down(id: Int, x: Float, y: Float): Boolean {
        val ph = GameState.fishPhase; if (ph < 0) return false
        if (ph == 6) {
            if (keepRect().contains(x, y)) { GameState.fishKeep = 1; return true }
            if (freeRect().contains(x, y)) { GameState.fishKeep = 2; return true }
            return cardRect().contains(x, y)
        }
        if (GameState.fishMarket.isNotEmpty() && ph <= 1 && sellRect().contains(x, y)) { GameState.fishSell = true; return true }
        if (ph in 1..5 && actionRect().contains(x, y)) {
            if (ph == 5) { reelId = id; GameState.fishReel = true } else GameState.fishPress = true
            return true
        }
        return false
    }
    fun up(id: Int) { if (id == reelId || id == -2) { reelId = -1; GameState.fishReel = false } }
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
        val amb = r.def.health
        val col = if (amb) Color.rgb(255, 110, 110) else Color.rgb(255, 176, 90)
        val chip = RectF(w / 2 - 160 * s, margin + 6 * s, w / 2 + 160 * s, margin + 52 * s)
        ink.panel(chip, 22 * s)
        ink.icon(if (amb) "plus" else "box", chip.left + 22 * s, chip.centerY(), col, 0.9f)
        val to = when (ph) { 0, 1, 2 -> r.a?.name ?: ""; 3, 4, 5 -> r.b?.name ?: ""; else -> "" }
        val what = when (ph) { 0 -> if (amb) "Raggiungi il paziente" else "Vai a caricare"; 1, 4 -> "Ormeggio…"; 2 -> if (amb) "Il paziente sale" else "Carico…"; 3 -> if (amb) "Al pronto soccorso!" else "Consegna"; 5 -> if (amb) "Paziente consegnato" else "Scarico…"; else -> "Fatto" }
        ink.label("${r.def.title.uppercase()}  ·  $what", chip.left + 42 * s, chip.top + 17 * s, 8.5f, col, spacing = 0.1f)
        var fs = 12f; while (fs > 8.5f && ink.width(to.uppercase(), fs, Theme.black) > chip.width() - 130 * s) fs -= 0.5f
        ink.label(to.uppercase(), chip.left + 42 * s, chip.top + 35 * s, fs, Theme.TEXT, face = Theme.black)
        if (ph == 3) {
            if (amb) {
                // the patient's health: a bar that pulses red when low
                val bx = chip.right - 92 * s; val bar = RectF(bx, chip.centerY() - 5 * s, chip.right - 14 * s, chip.centerY() + 5 * s)
                ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(150, 0, 0, 0); c.drawRoundRect(bar, 5 * s, 5 * s, ink.fill)
                val k = (r.health / 100f).coerceIn(0f, 1f)
                val low = k < 0.3f && sin(t / 120f) > 0f
                ink.fill.color = if (low) Color.rgb(255, 60, 50) else Color.rgb((255 * (1 - k)).toInt().coerceIn(60, 255), (230 * k).toInt().coerceIn(60, 230), 80)
                c.drawRoundRect(RectF(bar.left, bar.top, bar.left + bar.width() * k, bar.bottom), 5 * s, 5 * s, ink.fill)
                ink.label("${r.health.toInt()}%", bar.centerX(), bar.top - 4 * s, 9f, Theme.TEXT, Paint.Align.CENTER, Theme.black)
            } else {
                val left = r.allowed - r.clock
                val mm = (kotlin.math.abs(left) / 60).toInt(); val ss = (kotlin.math.abs(left) % 60).toInt()
                ink.label((if (left < 0) "+" else "") + String.format("%d:%02d", mm, ss), chip.right - 14 * s, chip.top + 22 * s, 13f, if (left < 0) Color.rgb(255, 110, 90) else Theme.YELLOW, Paint.Align.RIGHT, Theme.black)
                ink.label("${r.kg.toInt()} kg · ${(r.intact * 100).toInt()}%", chip.right - 14 * s, chip.top + 38 * s, 9f, Theme.TEXT_DIM, Paint.Align.RIGHT)
            }
        }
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

/** the police chase's HUD: the arrest bar, how far the suspect is, the clock */
class PoliceHud(private val ink: Ink) {
    fun draw(c: Canvas, w: Float, h: Float, s: Float, margin: Float) {
        val ph = GameState.policePhase
        if (ph < 0 && !com.blazebaal.venice.jobs.PoliceRun.on) return
        val ch = com.blazebaal.venice.jobs.PoliceRun.chase
        val chip = RectF(w / 2 - 160 * s, margin + 6 * s, w / 2 + 160 * s, margin + 52 * s)
        ink.panel(chip, 22 * s)
        val t = (System.nanoTime() / 1e6 % 1e7).toFloat()
        val blue = if ((t / 250f).toInt() % 2 == 0) Color.rgb(90, 150, 255) else Color.rgb(255, 80, 80)
        ink.icon("target", chip.left + 22 * s, chip.centerY(), blue, 0.9f)
        if (ch == null || ph >= 2 || ph < 0) {
            ink.label("POLIZIA LOCALE", chip.left + 42 * s, chip.top + 17 * s, 8.5f, Color.rgb(140, 180, 255), spacing = 0.1f)
            ink.label("IN ATTESA DI CHIAMATA…", chip.left + 42 * s, chip.top + 35 * s, 12f, Theme.TEXT, face = Theme.black)
            return
        }
        ink.label("INSEGUIMENTO  ·  ${ch.dist.toInt()} m", chip.left + 42 * s, chip.top + 17 * s, 8.5f, blue, spacing = 0.1f)
        ink.label(if (ch.dist < 15f) "AFFIANCALO E TIENI LA SUA VELOCITÀ" else "RAGGIUNGI IL SOSPETTATO", chip.left + 42 * s, chip.top + 35 * s, 10.5f, Theme.TEXT, face = Theme.black)
        val left = (ch.limit - ch.clock).coerceAtLeast(0f)
        ink.label(String.format("%d:%02d", (left / 60).toInt(), (left % 60).toInt()), chip.right - 14 * s, chip.top + 20 * s, 12f, Theme.YELLOW, Paint.Align.RIGHT, Theme.black)
        val bar = RectF(chip.right - 90 * s, chip.top + 30 * s, chip.right - 14 * s, chip.top + 40 * s)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(150, 0, 0, 0); c.drawRoundRect(bar, 5 * s, 5 * s, ink.fill)
        ink.fill.color = Color.rgb(100, 170, 255); c.drawRoundRect(RectF(bar.left, bar.top, bar.left + bar.width() * ch.bar, bar.bottom), 5 * s, 5 * s, ink.fill)
        if (ch.lost > 1f) ink.label("LO STAI PERDENDO!", w / 2f, chip.bottom + 18 * s, 12f, Color.rgb(255, 110, 90), Paint.Align.CENTER, Theme.black)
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
        val chip = RectF(w / 2 - 170 * s, margin + 6 * s, w / 2 + 170 * s, margin + 52 * s)
        ink.panel(chip, 22 * s)
        ink.icon("person", chip.left + 22 * s, chip.centerY(), Color.rgb(230, 210, 150), 0.9f)
        val what = when (ph) { 0 -> "Vai all'approdo"; 1, 4 -> "Approdo…"; 2 -> "Salgono: ${r.aboard}/${r.want}"; 3 -> "Rema!"; 5 -> "Scendono…"; else -> "Fatto" }
        ink.label("TRAGHETTO  ·  $what", chip.left + 42 * s, chip.top + 17 * s, 8.5f, Color.rgb(230, 210, 150), spacing = 0.1f)
        var fs = 12f; while (fs > 8f && ink.width(r.name.uppercase(), fs, Theme.black) > chip.width() - 110 * s) fs -= 0.5f
        ink.label(r.name.uppercase(), chip.left + 42 * s, chip.top + 35 * s, fs, Theme.TEXT, face = Theme.black)
        ink.label("${r.aboard}/${r.want}", chip.right - 14 * s, chip.centerY() + 5 * s, 13f, Theme.YELLOW, Paint.Align.RIGHT, Theme.black)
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
