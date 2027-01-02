// In-game HUD + touch controls, drawn with Android Canvas over the GL view.
// Layout: speedometer + minimap (top left, tap the map for the full-screen map), place / weather / clock pill (top
// centre), camera + pause (top right) with the waypoint / trip card under them, throttle lever ("manetta") with the
// engine and trim controls (right), analog steering pad or arrows (bottom left).
package com.blazebaal.venice.ui

import com.blazebaal.venice.jobs.Jobs
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.blazebaal.venice.core.MapDeclutter
import com.blazebaal.venice.core.Places
import com.blazebaal.venice.live.Weather
import java.util.Calendar
import kotlin.math.*

class HudView(ctx: Context) : View(ctx) {
    private val ink = Ink(ctx)
    private val fishHud = FishingHud(ink, ctx) { haptic(); com.blazebaal.venice.audio.Audio.ui() }
    private val cargoHud = CargoHud(ink)
    private val ambHud = AmbulanceHud(ink)
    private val jobBanner = JobBannerView(ink)
    private val sceneHud = SceneHud(ink); private val policeHud = PoliceHud(ink, ctx); private val scopeHud = ScopeHud(ink, ctx)
    private val traghettoHud = RowingHud(ink)
    private val tutorialHud = TutorialHud(ink, ctx)
    private val base = ink.baseDp
    private val s get() = com.blazebaal.venice.core.HudSafe.scale(base, Settings.hudScale, width.toFloat(), height.toFloat())
    private lateinit var c: Canvas

    // touch tracking
    private var leverId = -1; private var leftId = -1; private var rightId = -1; private var camId = -1; private var padId = -1
    private var camLx = 0f; private var camLy = 0f
    private var tapX0 = 0f; private var tapY0 = 0f; private var tapT0 = 0L
    private var lastLeverTap = 0L; private var lastNeutral = true
    private var placeName = ""; private var placeAt = 0L
    private var clockMinute = -1; private var clockText = ""
    // trim buttons: tap = 1 step, hold = repeats, slowly at first and then faster
    private var trimId = -1; private var trimDir = 0; private var trimHoldStart = 0L; private var trimAcc = 0f; private var trimEnd = 0L

    init {
        MapLayer.load(ctx) { postInvalidate() }
        val tick = object : Runnable { override fun run() {
            if (trimDir != 0) holdTrim()
            if (jackDir != 0) holdJack()
            // not PAUSE: behind the pause page the game is frozen, so the blurred HUD is a
            // still picture -- redrawing it (full-screen blur + every canvas op) 30x/s was
            // pure heat. MainActivity invalidates once when the overlay opens/closes.
            if (Controls.screen == Screen.NONE || Controls.screen == Screen.HUD) invalidate()
            postDelayed(this, 33)
        } }
        post(tick)
    }

    private var jackId = -1; private var jackDir = 0; private var jackHoldStart = 0L; private var jackAcc = 0f
    private fun stepJack(d: Int) {
        val v = (Controls.jackPct + d).coerceIn(0, 100)
        if (v != Controls.jackPct) { Controls.jackPct = v; if (v % 10 == 0) haptic() }
    }
    private fun holdJack() {
        val held = (System.currentTimeMillis() - jackHoldStart) / 1000f
        if (held < 0.35f) return
        jackAcc += min(40f, 5f + (held - 0.35f) * 30f) * 0.033f
        while (jackAcc >= 1f) { jackAcc -= 1f; stepJack(jackDir) }
    }
    private fun stepTrim(d: Int) {
        if (com.blazebaal.venice.Bench.active) return          // the performance test drives at a fixed trim
        // past the end of the trim the same button goes on lifting the whole motor, after a moment (it is not where you want to be under way); down brings that back first
        if (Controls.hasTilt && (d < 0 && Controls.tiltPct > 0 || d > 0 && Controls.trimPct == 100)) { if (d > 0 && Controls.tiltPct == 0 && System.currentTimeMillis() - trimEnd < 550L) return
            val w = (Controls.tiltPct + d * 2).coerceIn(0, 100); if (w != Controls.tiltPct) { Controls.tiltPct = w; if (w % 10 == 0) haptic() }; return }
        val v = (Controls.trimPct + d).coerceIn(0, 100); if (v == 100 && Controls.trimPct < 100) trimEnd = System.currentTimeMillis()
        if (v != Controls.trimPct) { Controls.trimPct = v; if (v % 5 == 0 || v == 0 || v == 100) haptic() }
    }
    private fun holdTrim() {
        val held = (System.currentTimeMillis() - trimHoldStart) / 1000f
        if (held < 0.35f) return
        val rate = min(60f, 6f + (held - 0.35f) * 40f)      // steps per second
        trimAcc += rate * 0.033f
        while (trimAcc >= 1f) { trimAcc -= 1f; stepTrim(trimDir) }
    }

    private fun haptic() { if (Settings.vibration) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }

    // ---------------------------------------------------------------- layout
    private val margin get() = 14 * s
    // ---- the phone's cutouts (the front camera's hole or notch): read from Android, the HUD moves out of their way
    private var cuts: List<FloatArray> = emptyList(); private var cutsW = -1; private var cutsH = -1; private var cutsS = -1f
    private var lay = com.blazebaal.venice.core.HudSafe.Layout(1f, 1f, 1f, emptyList())
    private fun updateCutouts() {
        if (width == cutsW && height == cutsH && s == cutsS) return
        cutsW = width; cutsH = height; cutsS = s
        val list = ArrayList<FloatArray>()
        if (android.os.Build.VERSION.SDK_INT >= 28) rootWindowInsets?.displayCutout?.boundingRects?.forEach { r ->
            // the view fills the window: the rects are in its own pixels; a little room round the hole's glass ring
            list.add(floatArrayOf(r.left.toFloat() - 4 * s, r.top.toFloat() - 4 * s, r.right.toFloat() + 4 * s, r.bottom.toFloat() + 4 * s))
        }
        cuts = list
        lay = com.blazebaal.venice.core.HudSafe.Layout(width.toFloat(), height.toFloat(), s, cuts)
    }
    override fun onApplyWindowInsets(insets: android.view.WindowInsets): android.view.WindowInsets { cutsW = -1; postInvalidate(); return super.onApplyWindowInsets(insets) }
    private fun speedoC() = PointF(margin + 48 * s, margin + 48 * s)
    private fun mapRect() = RectF(margin + 104 * s, margin, margin + 104 * s + 112 * s, margin + 112 * s)
    private fun leverRect() = RectF(width - margin - 48 * s, height * 0.40f, width - margin, height - margin - 36 * s)
    private fun sideX() = width - margin - 48 * s - 36 * s
    private fun engineBtn() = PointF(lay.engineC[0], lay.engineC[1])
    private fun trimUp() = PointF(lay.trimUpC[0], lay.trimUpC[1])
    private fun trimDown() = PointF(lay.trimDownC[0], lay.trimDownC[1])
    // the power lift's arrows and the lights' switch: a column left of the trim
    private fun jackUp() = PointF(sideX() - 58 * s, trimUp().y)
    private fun jackDown() = PointF(sideX() - 58 * s, trimDown().y)
    private fun lightsBtn() = PointF(sideX() - 58 * s, engineBtn().y)
    private fun pauseBtn() = PointF(width - margin - 23 * s, margin + 23 * s)
    private fun camBtn() = PointF(width - margin - 23 * s - 54 * s, margin + 23 * s)
    private fun jobsBtn() = PointF(width - margin - 23 * s - 108 * s, margin + 23 * s)
    private fun padRect() = RectF(margin, height - margin - 86 * s, margin + 250 * s, height - margin)
    private fun leftArrow() = RectF(margin + 4 * s, height - margin - 72 * s, margin + 76 * s, height - margin)
    private fun rightArrow() = RectF(margin + 88 * s, height - margin - 72 * s, margin + 160 * s, height - margin)
    /** ORMEGGIA, bottom centre, while a taxi call or drop-off is in reach */
    private fun moorRect(): RectF { val w = 96 * s; val h = 36 * s; return RectF(width / 2f - w / 2, height - margin - h - 14 * s, width / 2f + w / 2, height - margin - 14 * s) }
    private val taxiYellow = Color.rgb(255, 199, 44)
    // ---- fuel (core/Fuel): the gauge card under the damage card, the cans' button beside it, the nearest station's hint
    // beside that, and one pill at the bottom centre (the pump on offer, or the tow when dry)
    // the fuel gauge: a round dial in litres under the damage card (its reserve lamp, the cans' button beside it)
    /** the fuel gauge's pill (set where it is drawn: the row under the top-right buttons, left of the money) */
    private val fuelR = RectF()
    private fun canBtn(): PointF = lay.can().let { PointF((it[0] + it[2]) / 2, (it[1] + it[3]) / 2) }
    private fun fuelPill(): RectF {
        val txt = fuelPillText(); val w = ink.width(txt, 13f, spacing = 0.05f) + 58 * s; val h = 40 * s
        val bottom = if (GameState.taxiOn) moorRect().top - 10 * s else height - margin - 14 * s
        return RectF(width / 2f - w / 2, bottom - h, width / 2f + w / 2, bottom)
    }
    private fun fuelPillText() = when {
        GameState.fuelOffer.isNotEmpty() -> "FAI RIFORNIMENTO"
        GameState.fuelDry && GameState.fuelCans == 0 -> if (GameState.fuelTowFree) "CHIAMA IL SOCCORSO (GRATIS)" else "CHIAMA IL SOCCORSO · € %d,%02d".format(GameState.fuelTowFee / 100, GameState.fuelTowFee % 100)
        else -> ""
    }
    private var fuelShown = -1f
    private var fuelNeedle = -1f; private var fuelNeedleV = 0f
    private val tmpPath = android.graphics.Path()
    private fun fuelGauge() {
        val c = ink.c
        val now = System.nanoTime() / 1e9f
        val F = com.blazebaal.venice.core.Fuel
        val f = GameState.fuelFrac
        fuelShown = if (fuelShown < 0f) f else fuelShown + (f - fuelShown) * 0.12f
        val shiver = if (GameState.fuelCough) sin(now * 47f) * 0.01f else 0f
        val low = f < F.warnSoft; val crit = f < F.warnHard
        val blink = 0.5f + 0.5f * sin(now * 10f)
        val levelCol = when { crit || GameState.fuelDry -> Theme.RED; low -> Color.rgb(255, 150, 30); else -> Color.rgb(64, 214, 140) }
        // ---- the gauge: a slim pill - the pump lamp, a bar in litres (the reserve marked), the litres in figures
        // under the speedometer, where it was before (and under the damage card when that's on)
        lay.fuelPill().let { fuelR.set(it[0], it[1], it[2], it[3]) }
        val r = fuelR
        val bg = if (crit || GameState.fuelDry) blendA(Theme.GLASS, Color.argb(220, 110, 16, 12), blink * 0.55f) else Theme.GLASS
        ink.glass(r, r.height() / 2, bg)
        val lampOn = when { crit || GameState.fuelDry -> blink > 0.45f; low -> true; else -> false }
        val lx = r.left + 14 * s; val ly = r.centerY()
        if (lampOn) { ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(110, Color.red(levelCol), Color.green(levelCol), Color.blue(levelCol)); c.drawCircle(lx, ly, 10 * s, ink.fill) }
        ink.icon("pump", lx, ly, if (lampOn) levelCol else Theme.TEXT, 0.62f)
        val lit = if (GameState.fuelDry) "VUOTO" else "${GameState.fuelL.roundToInt()} L"
        val tw = ink.width(lit, 11.5f, Theme.black)
        val bx0 = r.left + 27 * s; val bx1 = max(r.left + 34 * s, r.right - 10 * s - tw - 6 * s)
        val bh = 6 * s; val by = ly - bh / 2
        ink.fill.style = Paint.Style.FILL
        ink.fill.color = Color.argb(55, 255, 255, 255); c.drawRoundRect(RectF(bx0, by, bx1, by + bh), bh / 2, bh / 2, ink.fill)
        // the reserve's stretch of the bar, tinted, so you see it coming
        ink.fill.color = Color.argb(70, 255, 150, 30); c.drawRect(bx0 + (bx1 - bx0) * F.warnHard, by, bx0 + (bx1 - bx0) * F.warnSoft, by + bh, ink.fill)
        ink.fill.color = Color.argb(90, 255, 60, 50); c.drawRoundRect(RectF(bx0, by, bx0 + (bx1 - bx0) * F.warnHard, by + bh), bh / 2, bh / 2, ink.fill)
        val fx = bx0 + (bx1 - bx0) * (fuelShown + shiver).coerceIn(0.03f, 1f)
        ink.fill.color = levelCol; c.drawRoundRect(RectF(bx0, by, fx, by + bh), bh / 2, bh / 2, ink.fill)
        // quarter marks
        ink.fill.color = Color.argb(120, 10, 16, 26); for (k in 1..3) { val x = bx0 + (bx1 - bx0) * k / 4f; c.drawRect(x - 0.6f * s, by, x + 0.6f * s, by + bh, ink.fill) }
        ink.label(lit, r.right - 10 * s, ly + 4.2f * s, 11.5f, if (low || GameState.fuelDry) levelCol else Theme.TEXT, Paint.Align.RIGHT, Theme.black)
    }
    private fun drawFuel() {
        lay.fuelPill().let { fuelR.set(it[0], it[1], it[2], it[3]) }
        val c = ink.c
        val now = System.nanoTime() / 1e9f
        val F = com.blazebaal.venice.core.Fuel
        val f = GameState.fuelFrac
        val low = f < F.warnSoft; val crit = f < F.warnHard
        val blink = 0.5f + 0.5f * sin(now * 10f)
        val levelCol = when { crit || GameState.fuelDry -> Theme.RED; low -> Color.rgb(255, 150, 30); else -> Color.rgb(64, 214, 140) }
        Hud.at("carburante") { fuelGauge() }
        // the cans: a round button with the count; a ring fills while one pours
        if (GameState.fuelCans > 0 || GameState.fuelPourK > 0f) Hud.at("taniche") {
            val b = canBtn(); val pulse = GameState.fuelDry || crit
            ink.glassCircle(b.x, b.y, 18 * s, if (pulse) blendA(Theme.GLASS, Color.argb(230, 150, 30, 20), blink) else Theme.GLASS)
            ink.icon("can", b.x, b.y, Theme.TEXT, 0.8f)
            if (GameState.fuelPourK > 0f) {
                ink.rect.set(b.x - 18 * s, b.y - 18 * s, b.x + 18 * s, b.y + 18 * s)
                ink.stroke.color = Theme.YELLOW; ink.stroke.strokeWidth = 3 * s; c.drawArc(ink.rect, -90f, 360f * GameState.fuelPourK, false, ink.stroke)
            }
            ink.fill.color = Theme.YELLOW; c.drawCircle(b.x + 13 * s, b.y - 13 * s, 8 * s, ink.fill)
            ink.label("${GameState.fuelCans}", b.x + 13 * s, b.y - 9.5f * s, 9.5f, Theme.INK, Paint.Align.CENTER, Theme.black)
        }
        // low: which way the nearest station is, and how far (under the panel, beside the damage card)
        if (low && F.hints && GameState.fuelNearName.isNotEmpty()) {
            val name = GameState.fuelNearName; val dd = dist(GameState.fuelNearDist)
            val w = max(ink.width(name, 10f), ink.width(dd, 10f)) + 40 * s
            val x0 = fuelR.left
            val y0 = (if (Settings.damage) lay.damage()[3] else fuelR.bottom + (if (GameState.fuelCans > 0) 26 * s else 0f)) + 8 * s
            val hr = RectF(x0, y0, x0 + w, y0 + 36 * s); Hud.at("carburante") {
            ink.glass(hr, 10 * s)
            val ax = hr.left + 15 * s; val ay = hr.centerY(); val a = GameState.fuelNearBearing
            tmpPath.reset()
            tmpPath.moveTo(ax + sin(a) * 9 * s, ay - cos(a) * 9 * s); tmpPath.lineTo(ax + sin(a + 2.5f) * 7 * s, ay - cos(a + 2.5f) * 7 * s)
            tmpPath.lineTo(ax, ay); tmpPath.lineTo(ax + sin(a - 2.5f) * 7 * s, ay - cos(a - 2.5f) * 7 * s); tmpPath.close()
            ink.fill.color = levelCol; c.drawPath(tmpPath, ink.fill)
            ink.label(name, hr.left + 30 * s, hr.top + 15 * s, 10f, Theme.TEXT)
            ink.label(dd, hr.left + 30 * s, hr.top + 29 * s, 10f, Theme.TEXT_DIM, face = Theme.condensed) }
        }
        // the pill: the pump on offer, or the tow
        val txt = fuelPillText()
        if (txt.isNotEmpty()) Hud.at("lavoro") {
            val pp = fuelPill(); val k = 0.5f + 0.5f * sin(now * 4f)
            ink.fill.color = Color.argb(70, 0, 0, 0); c.drawRoundRect(RectF(pp.left + 2 * s, pp.top + 3 * s, pp.right - 2 * s, pp.bottom + 3 * s), pp.height() / 2, pp.height() / 2, ink.fill)
            ink.fill.color = if (GameState.fuelOffer.isNotEmpty()) blend(Theme.YELLOW, Color.WHITE, 0.15f * k) else blend(Theme.RED, Color.WHITE, 0.12f * k)
            c.drawRoundRect(pp, pp.height() / 2, pp.height() / 2, ink.fill)
            ink.icon(if (GameState.fuelOffer.isNotEmpty()) "pump" else "can", pp.left + 22 * s, pp.centerY(), Theme.INK, 0.85f)
            ink.label(txt, pp.left + 40 * s, pp.centerY() + 4.5f * s, 13f, Theme.INK, spacing = 0.05f)
            if (GameState.fuelOffer.isNotEmpty()) ink.label(GameState.fuelOffer, pp.centerX(), pp.top - 6 * s, 10f, Theme.TEXT, Paint.Align.CENTER)
        }
        postInvalidateOnAnimation()
    }
    private fun blendA(a: Int, b: Int, f: Float) = Color.argb((Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * f).toInt(), (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt())
    private fun drawTaxiHud() {
        if (!GameState.taxiOn) return
        val c = ink.c; val ph = GameState.taxiPhase
        // a slim chip under the place pill: a pulsing badge, what is happening, the shift's money - and a moving
        // sheen along its foot so it reads as alive; stars appear while a fare is aboard
        val t = (System.nanoTime() / 1e6 % 100000).toFloat()
        // the button, or what is missing for it
        if (ph == 1 || ph == 4) {
            if (GameState.moorCan) Hud.at("lavoro") {
                // a yellow pill that breathes, with a ring spreading from it: hard to miss, small on the screen
                val b = moorRect(); val pk = 0.5f + 0.5f * sin(t / 220f)
                val ring = (t / 1100f) % 1f
                ink.stroke.color = Color.argb(((1f - ring) * 160).toInt(), 255, 199, 44); ink.stroke.strokeWidth = 2 * s
                c.drawRoundRect(RectF(b.left - ring * 12 * s, b.top - ring * 8 * s, b.right + ring * 12 * s, b.bottom + ring * 8 * s), 18 * s + ring * 8 * s, 18 * s + ring * 8 * s, ink.stroke)
                val sv = c.save(); c.scale(1f + 0.04f * pk, 1f + 0.04f * pk, b.centerX(), b.centerY())
                ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(90, 0, 0, 0); c.drawRoundRect(RectF(b.left, b.top + 3 * s, b.right, b.bottom + 3 * s), 18 * s, 18 * s, ink.fill)
                ink.fill.alpha = 255; ink.fill.shader = LinearGradient(0f, b.top, 0f, b.bottom, Color.rgb(255, 222, 100), Color.rgb(240, 168, 18), Shader.TileMode.CLAMP)
                c.drawRoundRect(b, 18 * s, 18 * s, ink.fill); ink.fill.shader = null
                ink.label("ORMEGGIA", b.centerX(), b.centerY() + 4 * s, 12f, Color.rgb(30, 22, 4), Paint.Align.CENTER, Theme.black, 0.1f)
                c.restoreToCount(sv)
            } else if (GameState.moorHint.isNotEmpty() && GameState.moorHint != "Avvicinati al punto" && GameState.moorHint != "Avvicinati alla destinazione") {
                Hud.at("lavoro") { ink.label(GameState.moorHint.uppercase(), width / 2f, height - margin - 30 * s, 12f, Theme.TEXT, Paint.Align.CENTER, spacing = 0.06f) }
            }
        }
        // what the passengers say is a white pop-up line with a speech emoji (ui/Events, posted by GameRenderer)
        // the result of the ride: a small card that slides in at the top right (under the buttons), its stars lighting
        // one by one, the money counting up; then coins fly off it to the money in the taxi chip, and it slides away
        val ra = System.currentTimeMillis() - GameState.taxiResultAt
        if (GameState.taxiResult.isNotEmpty() && ra < 7000L) {
            val p = GameState.taxiResult.split('|')
            if (p.size >= 5) {
                val fare = p[0].toFloatOrNull() ?: 0f; val tip = p[1].toFloatOrNull() ?: 0f
                val stv = p[2].replace(',', '.').toFloatOrNull() ?: 5f
                val tin = (ra / 380f).coerceIn(0f, 1f); val tout = ((ra - 6400f) / 600f).coerceIn(0f, 1f)
                val slide = (1f - (1f - tin) * (1f - tin) * (1f - tin)) - tout * tout
                val bw = 190 * s; val bh = 78 * s
                val x1 = width - margin; val x0 = x1 - bw
                val off = (1f - slide) * (bw + margin + 10 * s)
                val b = RectF(x0 + off, margin + 54 * s, x1 + off, margin + 54 * s + bh)
                ink.glass(b, 18 * s, Color.argb(225, 13, 31, 56))
                ink.stroke.color = Color.argb(160, 255, 199, 44); ink.stroke.strokeWidth = 1.4f * s; c.drawRoundRect(b, 18 * s, 18 * s, ink.stroke)
                ink.label("CORSA COMPLETATA", b.left + 14 * s, b.top + 18 * s, 8.5f, taxiYellow, spacing = 0.16f)
                // the stars, each popping in after the one before
                for (q in 0 until 5) {
                    val at = 350f + q * 170f; val kq = ((ra - at) / 220f).coerceIn(0f, 1f)
                    val full = q + 1 <= stv; val half = !full && q + 0.5f <= stv
                    val cx = b.left + 22 * s + q * 21 * s; val cy = b.top + 34 * s
                    val pop = if (kq <= 0f) 0.6f else 1f + 0.35f * sin(PI.toFloat() * kq)
                    starPath(cx, cy, 8.5f * s * pop)
                    ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(60, 255, 255, 255); c.drawPath(ink.path, ink.fill)
                    if (kq > 0f && (full || half)) {
                        val sv = c.save(); if (half) c.clipRect(cx - 10 * s, cy - 10 * s, cx, cy + 10 * s)
                        ink.fill.color = Color.argb((kq * 255).toInt(), 255, 199, 44); c.drawPath(ink.path, ink.fill); c.restoreToCount(sv)
                    }
                }
                // the money counting up
                val cnt = ((ra - 1300f) / 900f).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) }
                ink.coin(b.left + 24 * s, b.top + 59 * s, 9 * s)
                ink.label("€ " + String.format("%.2f", (fare + tip) * cnt).replace('.', ','), b.left + 40 * s, b.top + 65 * s, 17f, Theme.TEXT, face = Theme.black)
                val tipT = if (tip > 0.005f) "mancia € " + String.format("%.2f", tip).replace('.', ',') else p[3]
                var tt = tipT; while (tt.length > 4 && ink.width(tt, 9.5f, Theme.condensedBold) > 80 * s) tt = tt.dropLast(2).trimEnd() + "…"
                ink.label(tt, b.right - 12 * s, b.top + 64 * s, 9.5f, if (tip > 0.005f) Theme.TEAL else Theme.TEXT_DIM, Paint.Align.RIGHT, Theme.condensedBold)
                // coins flying to the shift's money in the chip
                val fly = ((ra - 2400f) / 900f)
                if (fly in 0f..1.4f) {
                    val tx = width / 2f + 60 * s; val ty = margin + 15 * s
                    for (q in 0 until 6) {
                        val f = ((fly - q * 0.08f) / 1f).coerceIn(0f, 1f); if (f <= 0f || f >= 1f) continue
                        val e = f * f * (3f - 2f * f)
                        val sx = b.left + 24 * s; val sy = b.top + 59 * s
                        val qx = sx + (tx - sx) * e; val qy = sy + (ty - sy) * e - sin(PI.toFloat() * e) * 40 * s
                        ink.coin(qx, qy, 6.5f * s * (1f - 0.3f * e))
                    }
                }
            }
        }
    }
    private fun starPath(cx: Float, cy: Float, r: Float) {
        ink.path.reset()
        for (k in 0 until 10) { val a = -PI / 2 + k * PI / 5; val rr = if (k % 2 == 0) r else r * 0.45f; val px = cx + cos(a).toFloat() * rr; val py = cy + sin(a).toFloat() * rr; if (k == 0) ink.path.moveTo(px, py) else ink.path.lineTo(px, py) }
        ink.path.close()
    }
    private fun on(id: String, p: PointF, x: Float, y: Float) = Hud.shown(id) && hypot(Hud.x(id, x) - p.x, Hud.y(id, y) - p.y) < 26 * s

    // ---------------------------------------------------------------- input
    @SuppressLint("ClickableViewAccessibility")
    override fun onAttachedToWindow() { super.onAttachedToWindow(); com.blazebaal.venice.SelfTest.glass = java.lang.ref.WeakReference(this) }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (Controls.screen == Screen.HUD) { if (editor.isOpen) { release(-2); updateCutouts(); Hud.begin(null, lay); editor.touch(e); invalidate() }; return true }
        if (Controls.screen != Screen.NONE || com.blazebaal.venice.core.Dealer.scripted() || com.blazebaal.venice.core.Workshop.scripted() || com.blazebaal.venice.core.Fuel.Stop.scripted()) { release(-2); return false }
        if (com.blazebaal.venice.core.Scope.active) { release(-2); if (scopeHud.touch(e)) { haptic(); com.blazebaal.venice.audio.Audio.ui() }; invalidate(); return true }
        if (com.blazebaal.venice.jobs.RaceRun.filming) { release(-2); if (e.actionMasked == MotionEvent.ACTION_DOWN) { if (skipBox?.contains(e.x, e.y) == true && com.blazebaal.venice.jobs.Cut.on) { haptic(); com.blazebaal.venice.audio.Audio.ui(); com.blazebaal.venice.jobs.Cut.skip() } else if (raceHud.down(e.x, e.y)) { haptic(); com.blazebaal.venice.audio.Audio.ui() } }; invalidate(); return true }
        val idx = e.actionIndex; updateCutouts(); Hud.begin(null, lay)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val id = e.getPointerId(idx); val x = e.getX(idx); val y = e.getY(idx)
                val lr = leverRect(); val lx = Hud.x("leva", x); val ly = Hud.y("leva", y); val tx = Hud.x("timone", x); val ty = Hud.y("timone", y); val wheel = Hud.shown("timone")
                when {
                    skipBox?.contains(x, y) == true && com.blazebaal.venice.jobs.Cut.on -> { haptic(); com.blazebaal.venice.audio.Audio.ui(); com.blazebaal.venice.jobs.Cut.skip() }
                    // the way back to the menus comes before anything somebody may have put over it
                    !stopping() && Hud.near("pausa", x, y, 3 * s) -> { release(-2); Controls.screen = Screen.PAUSE; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    !stationKey.isEmpty && Hud.hit("azione", stationKey, x, y) -> { haptic(); com.blazebaal.venice.audio.Audio.ui(); com.blazebaal.venice.jobs.StationVisit.wantIn = true }
                    raceHud.down(x, y) -> { haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    Settings.tutorial && tutorialHud.down(x, y) -> { haptic() }
                    Settings.damage && GameState.repairTowFee >= 0 && Hud.hit("lavoro", towRect(), x, y) -> { Controls.repairTow = true; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    fishHud.down(id, x, y) -> {}
                    ambHud.down(id, x, y) -> { haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    com.blazebaal.venice.jobs.PoliceRun.on && sceneHud.down(x, y) -> { haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    policeHud.patrol.noteDown(id, x, y) -> {}
                    policeHud.patrol.hold(id, x, y) -> haptic()
                    policeHud.crew.grab(id, x, y) -> haptic()
                    policeHud.down(x, y) -> { haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    stopping() -> if (camId < 0) { camId = id; camLx = x; camLy = y; Controls.camHeld = true; tapT0 = 0L }
                    cargoHud.down(id, x, y) -> { haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    traghettoHud.down(id, x, y) -> { haptic() }
                    com.blazebaal.venice.jobs.CrewRun.riding && !Hud.hit("mappa", x, y) && !Hud.near("lavori", x, y, 3 * s) && !Hud.near("camera", x, y, 3 * s) -> if (camId < 0) { camId = id; camLx = x; camLy = y; Controls.camHeld = true; tapT0 = 0L }      // carried: nothing to steer, every finger looks round
                    Hud.shown("leva") && RectF(lr.left - 10 * s, lr.top - 20 * s, lr.right + 8 * s, lr.bottom + 30 * s).contains(lx, ly) -> {
                        val now = System.currentTimeMillis()
                        if (now - lastLeverTap < 300) { Controls.lever = 0f; haptic() } else { leverId = id; setLever(ly) }   // double tap: neutral
                        lastLeverTap = now
                    }
                    wheel && Settings.steerMode == 2 && hypot(tx - wheelCx(), ty - wheelCy()) < wheelR() * 1.15f -> { wheelId = id; wheelLast = atan2(ty - wheelCy(), tx - wheelCx()) }
                    wheel && Settings.steerMode == 0 && padRect().contains(tx, ty) -> { padId = id; setPad(tx) }
                    wheel && Settings.steerMode == 1 && leftArrow().contains(tx, ty) -> { leftId = id; Controls.leftHeld = true }
                    wheel && Settings.steerMode == 1 && rightArrow().contains(tx, ty) -> { rightId = id; Controls.rightHeld = true }
                    fuelPillText().isNotEmpty() && Hud.hit("lavoro", fuelPill(), x, y) -> { if (GameState.fuelOffer.isNotEmpty()) Controls.fuelDock = true else Controls.fuelTow = true; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    (GameState.fuelCans > 0) && Hud.near("taniche", x, y, 6 * s) -> { Controls.fuelPour = true; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    GameState.taxiOn && GameState.moorCan && (GameState.taxiPhase == 1 || GameState.taxiPhase == 4) && Hud.hit("lavoro", moorRect(), x, y) -> { GameState.moorRequest = true; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    Hud.hit("mappa", x, y) -> { Controls.screen = Screen.MAP; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    Hud.near("lavori", x, y, 3 * s) -> { Controls.screen = Screen.JOBS; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    Hud.near("camera", x, y, 3 * s) -> { Controls.cameraMode = (Controls.cameraMode + 1) % 3; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    Hud.near("motore", x, y, 4 * s) -> { if (GameState.keyT < 0f) { Controls.keyRequest = true; haptic() } }
                    Controls.hasJack && on("lift", jackUp(), x, y) -> { jackId = id; jackDir = 1; jackHoldStart = System.currentTimeMillis(); jackAcc = 0f; stepJack(1); haptic() }
                    Controls.hasJack && on("lift", jackDown(), x, y) -> { jackId = id; jackDir = -1; jackHoldStart = System.currentTimeMillis(); jackAcc = 0f; stepJack(-1); haptic() }
                    Controls.hasLights && on("luci", lightsBtn(), x, y) -> { Controls.lightsOn = !Controls.lightsOn; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    on("trim", trimUp(), x, y) -> { trimId = id; trimDir = 1; trimHoldStart = System.currentTimeMillis(); trimAcc = 0f; stepTrim(1); haptic() }
                    on("trim", trimDown(), x, y) -> { trimId = id; trimDir = -1; trimHoldStart = System.currentTimeMillis(); trimAcc = 0f; stepTrim(-1); haptic() }
                    camId < 0 -> { camId = id; camLx = x; camLy = y; Controls.camHeld = true; tapX0 = x; tapY0 = y; tapT0 = System.currentTimeMillis() }
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) {
                val id = e.getPointerId(i); val x = e.getX(i); val y = e.getY(i)
                if (traghettoHud.move(id, x, y)) continue
                if (cargoHud.move(id, x, y)) continue
                if (policeHud.crew.move(id, x, y)) continue
                if (policeHud.patrol.noteMove(id, y)) continue
                fishHud.move(id, x, y)
                when (id) {
                    leverId -> setLever(Hud.y("leva", y))
                    padId -> setPad(Hud.x("timone", x))
                    wheelId -> turnWheel(Hud.x("timone", x), Hud.y("timone", y))
                    camId -> {
                        val fine = if (com.blazebaal.venice.jobs.ArmedRun.gunOut) 0.45f - 0.33f * com.blazebaal.venice.jobs.RaidRun.sight else 1f          // a pistol wants a finer thumb
                        Controls.camYawDelta += -(x - camLx) * 0.006f * fine
                        Controls.camPitchDelta += (y - camLy) * 0.004f * fine
                        camLx = x; camLy = y
                    }
                    leftId -> if (!Hud.hit("timone", leftArrow(), x, y)) { leftId = -1; Controls.leftHeld = false }
                    rightId -> if (!Hud.hit("timone", rightArrow(), x, y)) { rightId = -1; Controls.rightHeld = false }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                val id = e.getPointerId(idx)
                if (e.actionMasked == MotionEvent.ACTION_CANCEL) release(-2) else release(id)
            }
        }
        return true
    }

    /** lever travel: top = full ahead, a neutral notch, bottom fifth = reverse */
    private fun setLever(y: Float) {
        if (!Controls.engineOn) return
        val r = leverRect()
        val t = ((r.bottom - y) / r.height()).coerceIn(0f, 1f)      // 0 bottom .. 1 top
        val n = 0.2f                                                   // neutral position
        var v = if (t >= n) (t - n) / (1f - n) else -(n - t) / n * 0.6f
        if (abs(t - n) < 0.03f) v = 0f
        val neutral = v == 0f
        if (neutral && !lastNeutral) haptic()                          // a click in the neutral notch
        lastNeutral = neutral
        Controls.lever = v.coerceIn(-0.6f, 1f)
    }

    // ---- steering wheel: grab it anywhere on the rim, turn; it stops at ±90° (no endless circling), springs back
    private var wheelId = -1; private var wheelAngle = 0f; private var wheelLast = 0f; private var wheelNs = 0L
    private fun wheelR() = 74 * s
    private fun wheelCx() = margin + wheelR() + 8 * s
    private fun wheelCy() = height - margin - wheelR() - 6 * s
    private fun turnWheel(x: Float, y: Float) {
        val a = atan2(y - wheelCy(), x - wheelCx())
        var d = a - wheelLast
        while (d > PI) d -= (2 * PI).toFloat(); while (d < -PI) d += (2 * PI).toFloat()
        wheelLast = a
        wheelAngle = (wheelAngle + d).coerceIn(-PI.toFloat() / 2, PI.toFloat() / 2)
        Controls.steerAnalog = wheelAngle / (PI.toFloat() / 2)
    }
    private fun drawWheel() {
        val now = System.nanoTime(); val dt = if (wheelNs == 0L) 0f else ((now - wheelNs) / 1e9f).coerceAtMost(0.05f); wheelNs = now
        if (wheelId < 0) { wheelAngle *= exp(-dt * 9f); if (abs(wheelAngle) < 0.002f) wheelAngle = 0f; else invalidate() }
        val cx = wheelCx(); val cy = wheelCy(); val r = wheelR()
        c.save(); c.rotate(Math.toDegrees(wheelAngle.toDouble()).toFloat(), cx, cy)
        ink.glassCircle(cx, cy, r * 0.42f, Theme.GLASS)
        ink.stroke.color = Color.argb(225, 22, 26, 34); ink.stroke.strokeWidth = 16 * s; c.drawCircle(cx, cy, r - 8 * s, ink.stroke)
        ink.stroke.color = if (wheelId >= 0) Theme.YELLOW else Theme.TEXT; ink.stroke.strokeWidth = 3 * s; c.drawCircle(cx, cy, r - 8 * s, ink.stroke)
        ink.stroke.color = Color.argb(200, 22, 26, 34); ink.stroke.strokeWidth = 9 * s
        for (k in 0 until 3) { val a = (PI / 2 + k * 2 * PI / 3).toFloat(); c.drawLine(cx + cos(a) * r * 0.3f, cy + sin(a) * r * 0.3f, cx + cos(a) * (r - 14 * s), cy + sin(a) * (r - 14 * s), ink.stroke) }
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW
        c.drawRoundRect(RectF(cx - 7 * s, cy - r - 2 * s, cx + 7 * s, cy - r + 14 * s), 3 * s, 3 * s, ink.fill)     // top mark
        c.restore()
        ink.label("VOLANTE", cx, cy + 4 * s, 9f, Theme.TEXT, Paint.Align.CENTER, spacing = 0.12f)
    }

    private fun setPad(x: Float) {
        val r = padRect()
        Controls.steerAnalog = ((x - r.centerX()) / (r.width() / 2 - 20 * s)).coerceIn(-1f, 1f)
    }

    private fun release(id: Int) {
        com.blazebaal.venice.jobs.RaidRun.held = false
        fishHud.up(id); traghettoHud.up(id); ambHud.up(id); policeHud.patrol.up(id); policeHud.crew.up(id); cargoHud.up(id)
        if (id == leftId || id == -2) { leftId = -1; Controls.leftHeld = false }
        if (id == rightId || id == -2) { rightId = -1; Controls.rightHeld = false }
        if (id == leverId || id == -2) leverId = -1
        if (id == camId || id == -2) {
            if (id == camId && Controls.cameraMode == 2 && System.currentTimeMillis() - tapT0 < 350 && hypot(camLx - tapX0, camLy - tapY0) < 14 * s) {
                Controls.dashTapX = tapX0 / max(1, width); Controls.dashTapY = tapY0 / max(1, height); haptic()
            }
            camId = -1; Controls.camHeld = false
        }
        if (id == padId || id == -2) { padId = -1; Controls.steerAnalog = Float.NaN }
        if (id == wheelId || id == -2) { wheelId = -1; Controls.steerAnalog = Float.NaN; invalidate() }
        if (id == trimId || id == -2) { trimId = -1; trimDir = 0 }
        if (id == jackId || id == -2) { jackId = -1; jackDir = 0 }
    }

    // ---------------------------------------------------------------- drawing
    /** face to face with somebody you stopped, or away from the wheel for it: no wheel, no lever, no map. All of it, also the stops with only the papers' card (the wheel used to be drawn over that one) */
    private fun stopping() = com.blazebaal.venice.jobs.PoliceRun.let { p -> p.on && !GameState.wrecked && Controls.screen == Screen.NONE && (com.blazebaal.venice.jobs.SceneRun.open || p.away || p.run?.let { it.phase == com.blazebaal.venice.core.Pursuit.Phase.CHECK || it.custody } == true) }
    private var stopWas = false
    private var hudBlurred = false
    /** the HUD fades back in (throttle, wheel, map) after a cutscene or a page, never pops on in one frame */
    private var hudHiddenWas = false; private var hudShownAt = 0L
    /** a page has the whole screen: nothing of the HUD; and what the last picture of it was made for, so that MainActivity can ask for another if they differ (it stayed over the station's rooms once) */
    private val hiddenNow get() = Controls.screen == Screen.MENU || Controls.screen == Screen.CHARACTER || Controls.screen == Screen.ARMORY || Controls.screen == Screen.DEALER || Controls.screen == Screen.WORKSHOP || Controls.screen == Screen.FUEL || Controls.screen == Screen.STATION || com.blazebaal.venice.core.Fuel.Stop.scripted() || com.blazebaal.venice.core.Dealer.scripted() || com.blazebaal.venice.core.Workshop.scripted()
    private var drewHidden = false; val stale get() = drewHidden != hiddenNow
    override fun onDraw(canvas: Canvas) {
        if (!com.blazebaal.venice.Bench.on("hud")) { postInvalidateOnAnimation(); return }          // the performance test: what drawing all this costs
        if (Controls.screen == Screen.HUD) { arrange(canvas); return }; if (editor.isOpen) editor.finish()
        val hidden = hiddenNow; drewHidden = hidden
        if (hidden) { hudHiddenWas = true; return }
        // eyes in the police's scanner: only what the machine draws over its picture (nothing at all on the way in and out)
        if (com.blazebaal.venice.core.Scope.active && !GameState.wrecked) { hudHiddenWas = true; c = canvas; ink.c = canvas; ink.dp = s; updateCutouts(); Hud.begin(canvas, lay); val sv = canvas.save()
            try { scopeHud.draw(lay) } catch (e: Throwable) { android.util.Log.e("Venice", "scope hud", e); com.blazebaal.venice.jobs.PoliceRun.hudFault = e }; canvas.restoreToCount(sv); ink.dp = base; postInvalidateOnAnimation(); return }
        // the cut to the engine: nothing but the picture
        if (com.blazebaal.venice.jobs.Cut.bare) { hudHiddenWas = true; c = canvas; ink.c = canvas; ink.dp = s; updateCutouts(); Hud.begin(canvas, lay); if (com.blazebaal.venice.jobs.RaceRun.filming) { veil(); val sv = canvas.save(); try { raceHud.film(lay) } catch (e: Throwable) { android.util.Log.e("Venice", "race film", e); com.blazebaal.venice.SelfTest.fault("race film: $e") }; canvas.restoreToCount(sv); if (Controls.screen == Screen.NONE) skipKey() } else skipKey(); ink.dp = base; postInvalidateOnAnimation(); return }
        // face to face with somebody you stopped: only the talk, no wheel, no lever, no map under it
        val stop = stopping(); if (stop && !stopWas) { release(-2); Controls.lever = 0f }; stopWas = stop
        if (com.blazebaal.venice.jobs.SceneRun.open && Controls.screen == Screen.NONE) { hudHiddenWas = true; c = canvas; ink.c = canvas; ink.dp = s; updateCutouts(); Hud.begin(canvas, lay); try { sceneHud.talk(lay) } catch (e: Throwable) { android.util.Log.e("Venice", "scene hud", e) }; ink.dp = base; postInvalidateOnAnimation(); return }
        if (stop) { hudHiddenWas = true; c = canvas; ink.c = canvas; ink.dp = s; updateCutouts(); Hud.begin(canvas, lay); policeHud.draw(lay, margin); drawEvents(); skipKey(); ink.dp = base; postInvalidateOnAnimation(); return }
        val now = android.os.SystemClock.uptimeMillis()
        if (hudHiddenWas) { hudHiddenWas = false; hudShownAt = now }
        val f = ((now - hudShownAt) / 650f).coerceIn(0f, 1f)
        if (f >= 1f) { drawHud(canvas); return }
        val e = f * f * (3f - 2f * f)
        val layer = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * e).toInt())
        try { drawHud(canvas) } finally { canvas.restoreToCount(layer) }
        postInvalidateOnAnimation()
    }
    // ---------------------------------------------------------------- "Personalizza HUD": the same drawing, on the frozen game, with samples of what only a job shows
    private val editor = HudEditor(ink, { haptic(); com.blazebaal.venice.audio.Audio.ui() }) { Settings.save(ctx); if (Controls.screen == Screen.HUD) Controls.screen = Screen.SETTINGS }
    private fun arrange(canvas: Canvas) {
        if (hudBlurred) { hudBlurred = false; if (android.os.Build.VERSION.SDK_INT >= 31) setRenderEffect(null); alpha = 1f }
        c = canvas; ink.c = canvas; ink.dp = s; updateCutouts()
        if (!editor.isOpen) { val J = com.blazebaal.venice.jobs.JobBook.active; Hud.leaveEditor = { editor.finish() }
            editor.open(if (Controls.menuContext) com.blazebaal.venice.core.HudMode.DRIVE else Hud.mode(), com.blazebaal.venice.core.HudItems.run { when { Controls.menuContext -> FREE; com.blazebaal.venice.jobs.PoliceRun.on -> POLICE; com.blazebaal.venice.jobs.AmbulanceRun.on -> AMBULANCE; com.blazebaal.venice.jobs.CargoRun.on -> CARGO; J == "pesca" -> FISHING; GameState.traghettoPhase >= 0 -> GONDOLA; else -> FREE } }) }
        stand(); Hud.begin(canvas, lay); editor.draw(lay) { p, r -> try { sample(p.item, r) } catch (e: Throwable) { android.util.Log.e("Venice", "hud sample ${p.item.id}", e) } }; ink.dp = base
    }
    private fun pill(r: RectF, t: String, col: Int, z: Float = 11f) { val q = min(r.height() / 2, 14 * s); ink.fill.shader = null; ink.fill.style = Paint.Style.FILL; ink.fill.color = col; c.drawRoundRect(r, q, q, ink.fill); var k = z; while (k > 6f && ink.width(t, k, Theme.black) > r.width() - 8 * s) k -= 0.5f; ink.label(t, r.centerX(), r.centerY() + k * 0.36f * s, k, if (Color.red(col) * 0.3f + Color.green(col) * 0.59f + Color.blue(col) * 0.11f > 130f) Theme.INK else Color.WHITE, Paint.Align.CENTER, Theme.black) }
    private fun disc(r: RectF, t: String, col: Int, z: Float) { val q = min(r.width(), r.height()) / 2; ink.fill.shader = null; ink.fill.style = Paint.Style.FILL; ink.fill.color = col; c.drawCircle(r.centerX(), r.centerY(), q - 1 * s, ink.fill); ink.stroke.color = Color.argb(170, 255, 255, 255); ink.stroke.strokeWidth = 2 * s; c.drawCircle(r.centerX(), r.centerY(), q - 2 * s, ink.stroke); ink.label(t, r.centerX(), r.centerY() + z * 0.36f * s, z, Theme.TEXT, Paint.Align.CENTER, Theme.black) }
    private fun card(r: RectF, a: String, b: String) { ink.glass(r, 13 * s); ink.label(a, r.left + 12 * s, r.top + 17 * s, 9f, Theme.YELLOW, face = Theme.black, spacing = 0.08f); if (b.isNotEmpty()) ink.label(b, r.left + 12 * s, r.top + 33 * s, 11.5f, Theme.TEXT) }
    /** one thing as the game draws it; what needs a job, a gun or a crew: the look of it */
    private fun sample(i: com.blazebaal.venice.core.HudItem, r: RectF) {
        val red = Color.rgb(214, 62, 52); val blue = Color.rgb(76, 141, 255); val navy = Color.argb(225, 40, 52, 74); val gold = taxiYellow; val foot = RectF(r.left, r.bottom - 46 * s, r.right, r.bottom)
        when (i.id) {
            "pausa" -> round(pauseBtn(), "pause"); "camera" -> round(camBtn(), "camera"); "lavori" -> round(jobsBtn(), "jobs"); "soldi" -> drawRow()
            "tachimetro" -> drawSpeedo(); "mappa" -> drawMinimap(); "carburante" -> fuelGauge(); "danni" -> drawHull(); "elica" -> drawPropOut()
            "taniche" -> { ink.glassCircle(r.centerX(), r.centerY(), 18 * s); ink.icon("can", r.centerX(), r.centerY(), Theme.TEXT, 0.8f) }
            "leva" -> drawLever(); "timone" -> when (Settings.steerMode) { 0 -> drawPad(); 1 -> drawArrows(); else -> drawWheel() }
            "motore" -> { val e = engineBtn(); ink.glassCircle(e.x, e.y, 22 * s); ink.icon("power", e.x, e.y, Theme.TEAL) }; "trim" -> drawTrim(); "lift" -> drawJack(); "luci" -> drawLights()
            "striscione" -> { ink.glass(r, 14 * s); ink.badge(r.left + 23 * s, r.centerY(), 14 * s, gold, "flag"); ink.label("IL LAVORO CHE STAI FACENDO", r.left + 46 * s, r.top + 18 * s, 10f, gold, face = Theme.black); ink.label("Dove andare e cosa fare", r.left + 46 * s, r.top + 35 * s, 13f, Theme.TEXT) }
            "avvisi" -> { card(RectF(r.left, r.top, r.right, r.top + 50 * s), "CENTRALE", "Chi ti chiama e cosa ti dice"); val q = RectF(r.left, r.bottom - 22 * s, r.left + r.width() * 0.8f, r.bottom); ink.glass(q, 11 * s); ink.label("Gli avvisi, qui sotto", q.left + 12 * s, q.centerY() + 4 * s, 10.5f, Theme.TEXT) }
            "messaggi" -> ink.label("MESSAGGI DEL GIOCO", r.centerX(), r.bottom - 6 * s, 13.6f, gold, Paint.Align.CENTER, Theme.black, 0.06f)
            "freccia" -> { val x = r.centerX(); val y = r.top + 24 * s; ink.fill.shader = null; ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW; ink.path.reset(); ink.path.moveTo(x, y - 22 * s); ink.path.lineTo(x + 16 * s, y + 13 * s); ink.path.lineTo(x, y + 5 * s); ink.path.lineTo(x - 16 * s, y + 13 * s); ink.path.close(); c.drawPath(ink.path, ink.fill); ink.label("350 m", x, y + 34 * s, 11f, Theme.TEXT, Paint.Align.CENTER) }
            "lavoro" -> pill(RectF(r.centerX() - 60 * s, r.bottom - 54 * s, r.centerX() + 60 * s, r.bottom - 14 * s), "ORMEGGIA", gold, 13f); "approda" -> pill(r, "APPRODA", gold, 15f)
            "azione" -> pill(foot, "ACCOSTA!", red, 15f); "sirena" -> pill(r, "SIRENA", blue, 10f); "faro" -> pill(r, "RADIO", Color.rgb(120, 230, 150), 10f); "laser" -> pill(r, "LASER", Color.rgb(90, 200, 255), 10f); "parla" -> pill(r, "PARLA", navy, 10.5f)
            "fuoco" -> if (Hud.editing == com.blazebaal.venice.core.HudMode.GUNS) policeHud.armed.fire(c, r, s, 11, 15, -1f, false, true, 1f) else policeHud.armed.out(c, r, s)
            "ricarica" -> policeHud.armed.small(r, s, "RICARICA", true); "riponi" -> policeHud.armed.small(r, s, "RIPONI", false); "mira" -> pill(r, "MIRINO", navy); "entra" -> pill(r, "ENTRA", navy, 10.5f); "estrai" -> pill(r, "ARMA", red, 10f); "faromano" -> pill(r, "FARO A MANO", navy, 10f); "voce" -> pill(r, "ALTOPARLANTE", navy, 10f); "arma" -> pill(r, "CAMBIA", navy, 10.5f); "rastrelliera" -> pill(r, "ARMERIA", navy, 10.5f); "arma-light", "arma-laser", "arma-reticle", "arma-zoom" -> com.blazebaal.venice.core.GunLook.keys.firstOrNull { it.hud == i.id }?.let { policeHud.armed.icon(c, r, s, it, true) }
            "arresta" -> { pill(foot, "ARRESTA", gold, 14f); pill(RectF(r.left, r.top, r.right, r.top + 38 * s), "MANDA IL COLLEGA", blue, 10.5f) }
            "bordo" -> { card(r, "A BORDO CON UN AMICO", "Il tuo posto"); pill(RectF(r.right - 74 * s, r.top + 8 * s, r.right - 8 * s, r.bottom - 8 * s), "SCENDI", red, 10.5f) }
            "cabina" -> pill(r, "SIEDITI", blue, 12f); "lato" -> pill(r, "LATO", navy, 10.5f); "scendi" -> pill(r, "SCENDI", red, 10.5f); "risali" -> pill(r, "SALI A BORDO", gold, 13f)
            "passi" -> { ink.glassCircle(r.centerX(), r.centerY(), r.width() / 2, Color.argb(120, 10, 16, 26)); ink.fill.color = Color.argb(215, 236, 240, 246); c.drawCircle(r.centerX(), r.centerY(), r.width() * 0.18f, ink.fill) }
            "nuota" -> disc(r, "NUOTA", Color.argb(170, 18, 60, 120), 14f); "mulinello" -> disc(r, "MULINELLO", Color.rgb(38, 130, 88), 13f); "lampeggianti" -> disc(r, "SIRENA", Color.rgb(20, 80, 200), 6.5f); "equilibrio" -> disc(r, "EQUILIBRIO", Theme.GLASS, 7f)
            "canna" -> { ink.glass(r, 24 * s); ink.label("CANNA · trascina", r.centerX(), r.top + 18 * s, 10f, Theme.TEXT_DIM, Paint.Align.CENTER); ink.fill.color = blue; c.drawCircle(r.centerX(), r.centerY() + 6 * s, 20 * s, ink.fill) }
            "remo" -> { val q = RectF(r.centerX() - 40 * s, r.top, r.centerX() + 40 * s, r.bottom); ink.glass(q, 40 * s, Color.argb(215, 62, 42, 32)); disc(RectF(q.left + 7 * s, q.top + 9 * s, q.right - 7 * s, q.top + 75 * s), "REMO", Color.rgb(178, 118, 62), 10f) }
            "paziente" -> card(r, "IL PAZIENTE", "92 battiti")
            else -> { ink.glass(r, 12 * s); ink.label(i.name, r.centerX(), r.centerY() + 4 * s, 10f, Theme.TEXT, Paint.Align.CENTER) }
        }
    }
    /** SALTA, low on the right, over whatever takes the picture away (jobs/Cut); null: nothing to skip */
    private var skipBox: RectF? = null
    private val veilPaint = Paint(); private var veilOf = 0L
    /** the sky's own light over the whole picture, while a race takes one somewhere (jobs/RaceRun.veil) */
    private fun veil() { val k = com.blazebaal.venice.jobs.RaceRun.veil; if (k < 0.004f) return; val D = com.blazebaal.venice.render.DayCycle; fun q(v: Float) = (255f * (v * 1.15f).coerceIn(0f, 1f).toDouble().pow(1.0 / 2.2)).toInt().coerceIn(0, 255)
        val a = Color.rgb(q(D.zenith[0]), q(D.zenith[1]), q(D.zenith[2])); val b = Color.rgb(q(D.horizon[0]), q(D.horizon[1]), q(D.horizon[2])); val key = a * 31L + b + height
        if (key != veilOf) { veilOf = key; veilPaint.shader = android.graphics.LinearGradient(0f, 0f, 0f, height.toFloat(), a, b, android.graphics.Shader.TileMode.CLAMP) }; veilPaint.alpha = (255 * k).toInt().coerceIn(0, 255); c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), veilPaint) }
    private fun skipKey(off: Float = 0f) { if (!com.blazebaal.venice.jobs.Cut.on) { skipBox = null; return }; val r = RectF(lay.w - lay.margin - 92 * s - off, lay.h - lay.margin - 40 * s, lay.w - lay.margin - off, lay.h - lay.margin); skipBox = r; ink.glass(r, 12 * s, Color.argb(190, 14, 22, 36)); ink.label("SALTA", r.centerX(), r.centerY() + 4.6f * s, 13f, Theme.TEXT, Paint.Align.CENTER, Theme.black, 0.06f) }
    private var awayWas = false; private val raceHud = RaceHud(ink)
    companion object { /** the page of the races is to open on this course */ @Volatile var raceOpen = "" }
    private fun drawHud(canvas: Canvas) {
        // a page is open over the game: the HUD is blurred with everything else (dimmed too), not drawn sharp on top
        val overlay = Controls.screen != Screen.NONE
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            if (overlay != hudBlurred) {
                hudBlurred = overlay
                setRenderEffect(if (overlay) android.graphics.RenderEffect.createBlurEffect(22 * s, 22 * s, android.graphics.Shader.TileMode.CLAMP) else null)
                alpha = if (overlay) 0.55f else 1f
            }
        } else if (overlay) return
        c = canvas; ink.c = canvas; ink.dp = s
        updateCutouts(); Hud.begin(canvas, lay)
        // the wreck: no HUD at all, only WASTED over the red slow motion
        if (GameState.wrecked) { drawWasted(); ink.dp = base; return }
        val profile = com.blazebaal.venice.Bench.perf
        val startUi = if (profile) System.nanoTime() else 0L
        drawSpeedStreaks()
        // up from the wheel to fish: nothing of the driving is left on the screen, and no finger still holds any of it
        val away = com.blazebaal.venice.jobs.FishingRun.away
        if (away && !awayWas) { release(-2); Controls.lever = 0f }
        awayWas = away
        if (!GameState.noMotor && !away) Hud.at("tachimetro") { drawSpeedo() }
        if (Settings.damage && !away && !GameState.noMotor) { Hud.at("danni") { drawHull() }; if (com.blazebaal.venice.jobs.JobBook.active == null) Hud.at("lavoro") { drawRepairTow() } }
        val startMap = if (profile) System.nanoTime() else 0L
        if (!away) Hud.at("mappa") { drawMinimap() }
        val mapNs = if (profile) System.nanoTime()-startMap else 0L
        drawTags()
        drawTopRight()
        traghettoHud.draw(c, width.toFloat(), height.toFloat(), s, margin)
        if (GameState.propOut && !away && !GameState.noMotor) Hud.at("elica") { drawPropOut() }
        if (!GameState.serviceBoat && !away) drawFuel() else fuelR.setEmpty()
        val carried = com.blazebaal.venice.jobs.CrewRun.riding
        if (!GameState.noMotor && !away && !carried) drawRightColumn()
        val rv = c.save(); try { raceHud.draw(lay); if (raceHud.openOn.isNotEmpty()) { raceOpen = raceHud.openOn; raceHud.openOn = "" } } catch (e: Throwable) { android.util.Log.e("Venice", "race hud", e); com.blazebaal.venice.SelfTest.fault("race hud: $e") }; c.restoreToCount(rv)
        if (raceHud.bottom <= 0f || com.blazebaal.venice.jobs.Banners.now() != null) Hud.at("striscione") { jobBanner.draw(c, lay, com.blazebaal.venice.jobs.Banners.now(), wayTurn(), dist(GameState.waypointDistance())) }
        val sv = c.save(); try { ambHud.draw(c, lay, jobBanner.bottom) } catch (e: Throwable) { android.util.Log.e("Venice", "ambulance hud", e); com.blazebaal.venice.jobs.AmbulanceRun.hudFault = e }; c.restoreToCount(sv)
        val sc = c.save(); try { cargoHud.draw(c, lay, jobBanner.bottom) } catch (e: Throwable) { android.util.Log.e("Venice", "cargo hud", e); com.blazebaal.venice.jobs.CargoRun.hudFault = e }; c.restoreToCount(sc)
        policeHud.draw(lay, jobBanner.bottom); if (com.blazebaal.venice.jobs.PoliceRun.on) try { sceneHud.draw(lay, jobBanner.bottom) } catch (e: Throwable) { android.util.Log.e("Venice", "scene hud", e) }
        val fv = c.save(); try { fishHud.draw(lay, jobBanner.bottom) } catch (e: Throwable) { android.util.Log.e("Venice", "fishing hud", e); com.blazebaal.venice.jobs.FishingRun.hudFault = e }; c.restoreToCount(fv)
        if (Settings.tutorial) tutorialHud.draw(c, width.toFloat(), s, margin, jobBanner.bottom)
        com.blazebaal.venice.jobs.Profile.tick(context)
        if (!away && !carried && !GameState.noMotor) Hud.at("timone") { when (Settings.steerMode) { 0 -> drawPad(); 1 -> drawArrows(); else -> drawWheel() } }
        if (GameState.hasWaypoint() && !GameState.wpJob && !away) Hud.at("freccia") { drawWaypointArrow() }
        drawEvents()
        skipKey(104 * s)          // (beside the lever and the trim, not over them)
        kotlin.math.max(com.blazebaal.venice.jobs.ArmedRun.black, com.blazebaal.venice.jobs.RaidRun.black).let { k -> if (k > 0.003f) c.drawColor(Color.argb((255 * k).toInt().coerceIn(0, 255), 0, 0, 0)) }
        com.blazebaal.venice.jobs.PoliceRun.let { p -> if (p.buzz != 0) { if (Settings.vibration) performHapticFeedback(if (p.buzz == 1) HapticFeedbackConstants.KEYBOARD_TAP else HapticFeedbackConstants.LONG_PRESS); p.buzz = 0 } }
        // (not over the catch, its card or the receipt: they are there to be read)
        if (Settings.showFps && !(com.blazebaal.venice.jobs.FishingRun.away && com.blazebaal.venice.jobs.FishingRun.reading)) drawFps()
        veil()
        if (GameState.loading && !com.blazebaal.venice.jobs.RaceRun.locked && !com.blazebaal.venice.jobs.FishingRun.away) drawLoading()
        if (profile) com.blazebaal.venice.Bench.hud(System.nanoTime()-startUi,mapNs)
        ink.dp = base
    }

    /** the FPS line, small, at the end of the row under the top-right buttons (it used to be squeezed under the map) */
    private fun drawFps() {
        val t = "${GameState.fps.roundToInt()}/${com.blazebaal.venice.Thermal.fps()} FPS${when { com.blazebaal.venice.Thermal.step > 0 -> " · calore"; com.blazebaal.venice.Bench.testTarget == 0 && com.blazebaal.venice.Thermal.loadStep > 0 -> " · carico"; else -> "" }} · ${(GameState.renderScale * 100).roundToInt()}% · ${GameState.tilesLoaded} chunk"
        ink.text.setShadowLayer(3 * s, 0f, 1 * s, Color.BLACK)
        ink.label(t, width - margin, margin + (if (com.blazebaal.venice.jobs.PoliceRun.on) 134 else if (jobBanner.bottom > 0f && Settings.online) 130 else 95) * s, 9f, Theme.TEXT_DIM, Paint.Align.RIGHT, Theme.condensed)
        ink.text.clearShadowLayer()
    }

    private fun chip(t: String, cx: Float, cy: Float, col: Int) {
        val w = ink.width(t, 11f, spacing = 0.06f) + 24 * s
        val r = RectF(cx - w / 2, cy - 12 * s, cx + w / 2, cy + 12 * s)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = col; c.drawRoundRect(r, 12 * s, 12 * s, ink.fill)
        ink.label(t, cx, cy + 4 * s, 11f, Theme.INK, Paint.Align.CENTER, spacing = 0.06f)
    }

    /** Faint white streaks rushing past the screen edges above ~70 km/h. */
    private val streakSeed = FloatArray(24) { (it * 0.6180339f) % 1f }
    private fun drawSpeedStreaks() {
        val k = ((GameState.speedKmh - 70f) / 70f).coerceIn(0f, 1f)
        if (k <= 0f) return
        val t = (System.nanoTime() / 1e9).toFloat()
        val cx = width / 2f; val cy = height * 0.55f
        ink.stroke.strokeWidth = 1.5f * s
        for (i in streakSeed.indices) {
            val a = streakSeed[i] * 6.283f
            val ph = ((t * (1.6f + streakSeed[(i + 7) % 24] * 1.2f) + streakSeed[(i + 3) % 24]) % 1f)
            val r0 = 0.55f + ph * 0.6f; val r1 = r0 + 0.08f + 0.12f * k
            val ex = cos(a) * width * 0.55f; val ey = sin(a) * height * 0.62f
            ink.stroke.color = Color.argb((90 * k * (1f - ph)).toInt(), 255, 255, 255)
            c.drawLine(cx + ex * r0, cy + ey * r0, cx + ex * r1, cy + ey * r1, ink.stroke)
        }
    }

    /** WASTED, as in a film: black bars slide in top and bottom, a dark band across the middle, and the word
     *  settles from large and faint to its size, a little apart letter by letter, with a hard shadow */
    private val wastedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD); textAlign = Paint.Align.CENTER }
    private fun drawWasted() {
        val f = GameState.fire; if (f > 0.01f && !GameState.fireSeen) { // the fire is over you
            val t = (System.currentTimeMillis() % 100000L) / 1000f; ink.fill.style = Paint.Style.FILL; val r = width * (0.35f + 0.45f * f)
            for (i in 0..4) { val x = width * (0.5f + 0.38f * sin(t * (3.1f + i) + i * 1.9f)); val y = height * (0.62f - 0.30f * f + 0.30f * cos(t * (2.3f + i * 0.7f) + i)); ink.fill.shader = RadialGradient(x, y, r * (0.6f + 0.13f * i), intArrayOf(Color.argb((235 * f).toInt(), 255, 236 - 22 * i, 150 - 26 * i), Color.argb((170 * f).toInt(), 255, 132, 24), Color.argb(0, 120, 24, 0)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), ink.fill) }; ink.fill.shader = null }
        val fade = 1f - GameState.black
        // the bars come in with the slow motion, before the word
        val bar = height * 0.11f * min(1f, GameState.wasted * 3f + (if (GameState.wasted > 0f) 0.3f else 0.15f)) * fade
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb((255 * fade).toInt(), 0, 0, 0)
        c.drawRect(0f, 0f, width.toFloat(), bar, ink.fill); c.drawRect(0f, height - bar, width.toFloat(), height.toFloat(), ink.fill)
        val w = GameState.wasted; if (w <= 0.01f) return
        val e = 1f - (1f - w) * (1f - w) * (1f - w)                  // ease out
        val a = e * fade
        val size = height * 0.16f * (1f + 0.6f * (1f - e))
        val x = width / 2f; val y = height * 0.5f + size * 0.34f
        // the band behind it
        ink.fill.color = Color.argb((110 * a).toInt(), 0, 0, 0)
        c.drawRect(0f, height * 0.5f - size * 0.62f, width.toFloat(), height * 0.5f + size * 0.62f, ink.fill)
        wastedPaint.textSize = size; wastedPaint.textSkewX = -0.06f; wastedPaint.letterSpacing = 0.02f + 0.18f * (1f - e)
        wastedPaint.style = Paint.Style.FILL; wastedPaint.color = Color.argb((200 * a).toInt(), 0, 0, 0)
        c.drawText("WASTED", x + size * 0.04f, y + size * 0.05f, wastedPaint)
        wastedPaint.style = Paint.Style.STROKE; wastedPaint.strokeWidth = size * 0.08f; wastedPaint.strokeJoin = Paint.Join.ROUND
        wastedPaint.color = Color.argb((240 * a).toInt(), 0, 0, 0); c.drawText("WASTED", x, y, wastedPaint)
        wastedPaint.style = Paint.Style.FILL
        wastedPaint.color = Color.argb((255 * a).toInt(), 255, 255, 255); c.drawText("WASTED", x, y, wastedPaint)
    }

    /** The crashes so far: five dots under the speedo, grey, each real crash turns one red (flashing white as it
     *  does); the last one left pulses. */
    /** the damage panel: a small glass card under the speedometer (and under the FPS line), "DANNI" over five
     *  dots - red for every major crash counted, the newest flashing; with four, the last grey one pulses */
    private fun drawHull() {
        val n = GameState.hits.coerceIn(0, 5)
        val t = (System.nanoTime() / 1e9).toFloat()
        val left = lay.damage()[0]; val top = lay.damage()[1]
        val w = 96 * s; val h = lay.damage()[3] - top
        ink.glass(RectF(left, top, left + w, top + h), 10 * s)
        ink.label("DANNI", left + 10 * s, top + 13 * s, 9f, if (n >= 4) Color.rgb(255, 120, 110) else Theme.TEXT_DIM, spacing = 0.18f)
        ink.label("$n/5", left + w - 10 * s, top + 13 * s, 9f, Theme.TEXT_FAINT, Paint.Align.RIGHT)
        val rr = 4.0f * s; val gap = 11f * s
        val y = top + 25 * s
        // the hull seen from above, its four zones coloured by their health (core/HullZones)
        run {
            val z = GameState.zones
            val hx = left + w - 22 * s; val hy = top + 23 * s; val hl = 13 * s; val hb = 5.5f * s
            fun zc(v: Float) = if (v > 70f) Color.argb(150, 200, 210, 210) else if (v > 35f) Color.rgb(250, 190, 60) else Color.rgb(240, 70, 55)
            ink.fill.style = Paint.Style.FILL
            // bow (a point to the right), the two sides, the stern
            ink.path.reset(); ink.path.moveTo(hx + hl, hy); ink.path.lineTo(hx + hl * 0.45f, hy - hb); ink.path.lineTo(hx + hl * 0.45f, hy + hb); ink.path.close()
            ink.fill.color = zc(z[0]); c.drawPath(ink.path, ink.fill)
            ink.fill.color = zc(z[1]); c.drawRect(hx - hl * 0.55f, hy - hb, hx + hl * 0.42f, hy - 0.6f * s, ink.fill)
            ink.fill.color = zc(z[2]); c.drawRect(hx - hl * 0.55f, hy + 0.6f * s, hx + hl * 0.42f, hy + hb, ink.fill)
            ink.fill.color = zc(z[3]); c.drawRect(hx - hl, hy - hb, hx - hl * 0.58f, hy + hb, ink.fill)
        }
        for (k in 0 until 5) {
            val x = left + 14 * s + k * gap
            val hit = k < n
            ink.fill.style = Paint.Style.FILL
            var col = if (hit) Color.rgb(232, 48, 40) else Color.argb(110, 200, 200, 200)
            if (hit && k == n - 1 && GameState.healthFlash > 0f) col = blend(col, Color.WHITE, GameState.healthFlash)
            if (!hit && n == 4) col = Color.argb((110 + 110 * (0.5f + 0.5f * sin(t * 8f))).toInt(), 255, 120, 110)
            ink.fill.color = col
            c.drawCircle(x, y, rr * (if (hit && k == n - 1) 1f + 0.5f * GameState.healthFlash else 1f), ink.fill)
            ink.stroke.strokeWidth = 1.2f * s; ink.stroke.color = Color.argb(150, 0, 0, 0); c.drawCircle(x, y, rr, ink.stroke)
        }
    }
    private fun towRect() = RectF(width / 2f - 95 * s, height - margin - 112 * s, width / 2f + 95 * s, height - margin - 76 * s)
    private fun drawRepairTow() {
        val fee = GameState.repairTowFee; if (fee < 0) return
        val r = towRect(); val t = (System.nanoTime() / 1e6 % 1e7).toFloat()
        val pk = 0.5f + 0.5f * sin(t / 300f)
        ink.fill.style = Paint.Style.FILL; ink.fill.alpha = 255
        ink.fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, Color.rgb(255, 150, 90), Color.rgb(200, 60, 30), Shader.TileMode.CLAMP)
        val sv = c.save(); c.scale(1f + 0.03f * pk, 1f + 0.03f * pk, r.centerX(), r.centerY())
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, ink.fill); ink.fill.shader = null
        ink.label("SOCCORSO IN OFFICINA" + if (fee == 0) " · GRATIS" else " · € $fee", r.centerX(), r.centerY() + 4 * s, 11f, Color.rgb(30, 10, 4), Paint.Align.CENTER, Theme.black, 0.05f)
        c.restoreToCount(sv)
    }
    private fun blend(a: Int, b: Int, f: Float) = Color.rgb((Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(), (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt())

    /** the propeller turns in the air: a small lit plate beside the gauges, under the minimap */
    private fun drawPropOut() { val b = lay.propOut(); val r = RectF(b[0], b[1], b[2], b[3]); val k = 0.55f + 0.45f * sin(System.nanoTime() / 1e9f * 9f); ink.glass(r, 8 * s, Color.argb((120 + 90 * k).toInt(), 150, 20, 14))
        val x = r.left + 12 * s; val y = r.centerY(); val a = System.nanoTime() / 1e9f * 14f; ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.TEXT; for (i in 0..2) { val g = a + i * 2.094f; c.drawOval(RectF(x + cos(g) * 4.2f * s - 2.9f * s, y + sin(g) * 4.2f * s - 2.9f * s, x + cos(g) * 4.2f * s + 2.9f * s, y + sin(g) * 4.2f * s + 2.9f * s), ink.fill) }
        ink.label("ELICA FUORI", r.left + 22 * s, y - 1.5f * s, 8.5f, Theme.TEXT, Paint.Align.LEFT, Theme.black); ink.label("DALL'ACQUA", r.left + 22 * s, y + 8.5f * s, 8.5f, Theme.TEXT, Paint.Align.LEFT, Theme.black) }

    private fun drawSpeedo() {
        val ctr = speedoC(); val r = 48 * s
        ink.glassCircle(ctr.x, ctr.y, r)
        // dial: 240 degree sweep, ticks every 10 km/h, progress arc
        val a0 = 150f; val sweep = 240f; val maxKmh = 150f
        ink.rect.set(ctr.x - r + 7 * s, ctr.y - r + 7 * s, ctr.x + r - 7 * s, ctr.y + r - 7 * s)
        ink.stroke.strokeWidth = 4 * s; ink.stroke.color = Color.argb(50, 255, 255, 255); c.drawArc(ink.rect, a0, sweep, false, ink.stroke)
        val f = (GameState.speedKmh / maxKmh).coerceIn(0f, 1f)
        ink.stroke.color = if (GameState.speedKmh > 120f) Theme.RED else Theme.YELLOW; c.drawArc(ink.rect, a0, sweep * f, false, ink.stroke)
        ink.stroke.strokeWidth = 1.2f * s
        for (k in 0..15) {
            val a = Math.toRadians((a0 + sweep * k / 15f).toDouble())
            val r1 = r - 15 * s; val r2 = r - (if (k % 5 == 0) 21 else 18) * s
            ink.stroke.color = if (k % 5 == 0) Theme.TEXT else Theme.TEXT_FAINT
            c.drawLine(ctr.x + cos(a).toFloat() * r1, ctr.y + sin(a).toFloat() * r1, ctr.x + cos(a).toFloat() * r2, ctr.y + sin(a).toFloat() * r2, ink.stroke)
        }
        ink.label("${Settings.speed(GameState.speedKmh).roundToInt()}", ctr.x, ctr.y + 10 * s, 30f, Theme.TEXT, Paint.Align.CENTER, Theme.black)
        ink.label(Settings.speedLabel(), ctr.x, ctr.y + 25 * s, 9f, Theme.TEXT_DIM, Paint.Align.CENTER, spacing = 0.15f)
    }

    private var miniPrefetchAt = 0L
    private var lastMapX = 0f; private var lastMapY = 0f; private var lastMapZoom = 0f
    private var lastSatellite = false
    private val miniMarks = ArrayList<MapDeclutter.Mark>()
    private val tileReady: () -> Unit = { postInvalidate() }
    private fun drawMinimap() {
        val r = mapRect(); val rad = 16 * s
        ink.glass(r, rad)
        val save = c.save()
        ink.path.reset(); ink.path.addRoundRect(RectF(r.left + 3 * s, r.top + 3 * s, r.right - 3 * s, r.bottom - 3 * s), rad - 3 * s, rad - 3 * s, Path.Direction.CW)
        c.clipPath(ink.path)
        val cx = r.centerX(); val cy = r.centerY()
        // zoom to the water around you: in the Canal Grande both banks stay in view (you see if you're in the
        // middle or near one side), in a narrow rio it zooms right in; some look-ahead when fast
        val want = (GameState.canalWidth * 1.35f + 45f).coerceIn(110f, 720f) + 120f * (GameState.speedKmh / 140f).coerceIn(0f, 1f)
        miniAcross += (want - miniAcross) * 0.06f
        val across = miniAcross
        val pxPerM = r.width() / across
        val rot = if (Settings.minimapNorthUp) 0f else Math.toDegrees(GameState.heading.toDouble()).toFloat() - 90f
        c.translate(cx, cy)
        // vector map around the boat: tiles are built in the background, drawn crisp at this zoom
        val halfM = across * 0.75f
        // Raster tiles are already cached. Keep drawing traffic at HUD frequency while
        // avoiding repeated identical requests and re-checking missing tiles periodically.
        val now = android.os.SystemClock.uptimeMillis()
        if (now >= miniPrefetchAt || abs(GameState.x-lastMapX)>2f || abs(GameState.y-lastMapY)>2f ||
            abs(pxPerM-lastMapZoom)>0.02f*pxPerM || lastSatellite != Settings.mapSatellite) {
            lastMapX = GameState.x; lastMapY = GameState.y; lastMapZoom = pxPerM
            lastSatellite = Settings.mapSatellite; miniPrefetchAt = now + 200L
            MapLayer.prefetch(lastMapX-halfM,lastMapY-halfM,lastMapX+halfM,lastMapY+halfM,pxPerM,pin=true,done=tileReady)
        }
        MapLayer.draw(ink, GameState.x, GameState.y, pxPerM, rot, halfM)
        // Explicit ADB diagnostic; never allocates/draws these marks in a normal session.
        com.blazebaal.venice.Bench.cullSnapshot?.takeIf { com.blazebaal.venice.Bench.cullDebug }?.let { d ->
            fun pt(x:Float,y:Float)=MapLayer.toScreen(x,y,GameState.x,GameState.y,pxPerM,rot)
            val paint=ink.stroke
            paint.strokeWidth=1.5f*s
            var i=5
            while(i+4<d.size) {
                val a=pt(d[i],d[i+1]); val b=pt(d[i+2],d[i+1])
                val cc=pt(d[i+2],d[i+3]); val e=pt(d[i],d[i+3])
                paint.color=when(d[i+4].toInt()) { 2->0xff4fe9a3.toInt(); 1->0xffffcc55.toInt(); else->0xffe56969.toInt() }
                c.drawLine(a.x,a.y,b.x,b.y,paint); c.drawLine(b.x,b.y,cc.x,cc.y,paint)
                c.drawLine(cc.x,cc.y,e.x,e.y,paint); c.drawLine(e.x,e.y,a.x,a.y,paint)
                i+=5
            }
            val o=pt(d[0],d[1])
            for(j in 3..4) {
                paint.color=if(j==3) 0xffffffff.toInt() else 0xff4ddcff.toInt()
                for(sign in -1..1 step 2) {
                    val a=d[2]+sign*d[j]
                    val t=pt(d[0]+cos(a)*halfM*2,d[1]+sin(a)*halfM*2)
                    c.drawLine(o.x,o.y,t.x,t.y,paint)
                }
            }
        }

        ShoalMap.draw(ink, s, 9f, r.width(), r.height(), pxPerM, null) { x, y -> MapLayer.toScreen(x, y, GameState.x, GameState.y, pxPerM, rot) }
        // the boat workshops: an orange wrench badge at the door (only those in view)
        for (st in com.blazebaal.venice.core.Workshop.SITES) {
            val q = MapLayer.toScreen(st.beaconX, st.beaconY, GameState.x, GameState.y, pxPerM, rot)
            if (abs(q.x) > r.width() * 0.5f || abs(q.y) > r.height() * 0.5f) continue
            ink.ringBadge(q.x, q.y, 7 * s, Theme.C_ORANGE, "garage")
        }
        for (st in com.blazebaal.venice.core.Station.sites) {
            val q = MapLayer.toScreen(st.x, st.y, GameState.x, GameState.y, pxPerM, rot)
            if (abs(q.x) < r.width() * 0.5f && abs(q.y) < r.height() * 0.5f) ink.ringBadge(q.x, q.y, 6 * s, Theme.C_BLUE, "shield")
        }
        // the fuel stations: a green pump badge; low on fuel, the nearest one pulses and stays pinned to the edge of the
        // minimap when it is out of view (a compass to it)
        run {
            val F = com.blazebaal.venice.core.Fuel
            val low = GameState.fuelFrac < F.warnSoft && F.hints
            for (st in F.stations) {
                val q = MapLayer.toScreen(st.berthX, st.berthYw, GameState.x, GameState.y, pxPerM, rot)
                val near = low && st.name == GameState.fuelNearName
                val hx = r.width() * 0.5f - 9 * s; val hy = r.height() * 0.5f - 9 * s
                if (abs(q.x) > hx || abs(q.y) > hy) {
                    if (!near) continue
                    val k = min(hx / max(1e-3f, abs(q.x)), hy / max(1e-3f, abs(q.y))); q.x *= k; q.y *= k
                }
                val pr = if (near) 7 * s * (1.15f + 0.2f * sin(now / 160f)) else 6 * s
                ink.ringBadge(q.x, q.y, pr, if (near) Theme.RED else Theme.C_GREEN, "pump")
            }
        }
        run {
            val q = MapLayer.toScreen(com.blazebaal.venice.core.Dealer.markerX, com.blazebaal.venice.core.Dealer.markerY, GameState.x, GameState.y, pxPerM, rot)
            if (abs(q.x) <= r.width() * 0.5f && abs(q.y) <= r.height() * 0.5f) ink.ringBadge(q.x, q.y, 7 * s, android.graphics.Color.rgb(20, 170, 160), "tag")
        }
        // live vaporetti on the minimap, clustered so chips never pile up unreadably
        if (Settings.liveVaporetti) {
            val fleet = com.blazebaal.venice.render.LiveBoats.markers
            val marks = miniMarks; marks.clear()
            for ((i, v) in fleet.withIndex()) {
                val q = MapLayer.toScreen(v.x, v.y, GameState.x, GameState.y, pxPerM, rot)
                if (abs(q.x) > r.width() / 2 || abs(q.y) > r.height() / 2) continue
                marks.add(MapDeclutter.Mark(i, q.x, q.y))
            }
            for (g in MapDeclutter.cluster(marks, 17f * s)) {
                ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW; c.drawCircle(g.x, g.y, 6.5f * s, ink.fill)
                ink.stroke.color = Theme.INK; ink.stroke.strokeWidth = 1.2f * s; c.drawCircle(g.x, g.y, 6.5f * s, ink.stroke)
                val txt = if (g.count > 1) "${g.count}" else fleet[g.firstId].line
                ink.label(txt, g.x, g.y + 2.8f * s, if (txt.length > 2) 6f else 7.5f, Theme.INK, Paint.Align.CENTER)
            }
        }
        for (e in GameState.emergency) {
            val q = MapLayer.toScreen(e.x, e.y, GameState.x, GameState.y, pxPerM, rot)
            if (abs(q.x) > r.width() / 2 || abs(q.y) > r.height() / 2) continue
            MapIcons.emergency(ink, q.x, q.y, e.kind, 6.5f * s)
        }
        // the other players: a cyan dot with their initial
        for (p in GameState.players) {
            val q = MapLayer.toScreen(p.x, p.y, GameState.x, GameState.y, pxPerM, rot)
            if (abs(q.x) > r.width() / 2 || abs(q.y) > r.height() / 2) continue
            ink.fill.style = Paint.Style.FILL; ink.fill.color = PLAYER; c.drawCircle(q.x, q.y, 7f * s, ink.fill)
            if (p.inside.isNotEmpty()) { ink.stroke.color = PLAYER; ink.stroke.strokeWidth = 1.6f * s; c.drawRoundRect(q.x - 10.5f * s, q.y - 10.5f * s, q.x + 10.5f * s, q.y + 10.5f * s, 3f * s, 3f * s, ink.stroke) }   // in a building
            ink.stroke.color = Theme.INK; ink.stroke.strokeWidth = 1.2f * s; c.drawCircle(q.x, q.y, 7f * s, ink.stroke)
            ink.label(p.name.take(1).uppercase(), q.x, q.y + 3f * s, 8f, Theme.INK, Paint.Align.CENTER, Theme.black)
        }
        // the races: my course, and the marks where one signs up
        com.blazebaal.venice.jobs.RaceRun.view.let { v -> v.race?.takeIf { it.live && v.step != com.blazebaal.venice.jobs.RaceRun.Step.DONE }?.route?.let { q -> RaceMap.draw(ink, q, s * 0.8f, v.me?.done ?: 0, false) { x, y -> MapLayer.toScreen(x, y, GameState.x, GameState.y, pxPerM, rot) } }
            if (v.step == com.blazebaal.venice.jobs.RaceRun.Step.NONE) for (m in RaceMap.marks()) { if (abs(m.mark[0] - GameState.x) > across || abs(m.mark[1] - GameState.y) > across || m.night && !com.blazebaal.venice.jobs.RaceRun.nightNow()) continue; val q = MapLayer.toScreen(m.mark[0], m.mark[1], GameState.x, GameState.y, pxPerM, rot); if (abs(q.x) <= r.width() / 2 && abs(q.y) <= r.height() / 2) ink.ringBadge(q.x, q.y, 7 * s, if (m.night) RaceMap.NIGHT else Color.rgb(196, 140, 20), "flag") } }
        // canal names on the water
        Canals.draw(ink, 7.5f, 0f, 70 * s, { x, y -> MapLayer.toScreen(x, y, GameState.x, GameState.y, pxPerM, rot) }, { q -> abs(q.x) < r.width() / 2 + 20 * s && abs(q.y) < r.height() / 2 + 10 * s })
        // waypoint: the navigator's route along the canals (no straight line through the houses) + pin
        if (GameState.hasWaypoint()) {
            GameState.routeDraw?.let { rt -> routePath(rt, pxPerM, rot)
                // dashed = no route through the water was found, only the direction of the pin (may cross land)
                if (GameState.routeDashed) ink.stroke.pathEffect = DashPathEffect(floatArrayOf(7 * s, 6 * s), 0f)
                ink.stroke.color = Color.argb(200, 10, 30, 50); ink.stroke.strokeWidth = 5.5f * s; c.drawPath(ink.path, ink.stroke)
                ink.stroke.color = Theme.YELLOW; ink.stroke.strokeWidth = 3 * s; c.drawPath(ink.path, ink.stroke); ink.stroke.pathEffect = null }
            val p = MapLayer.toScreen(GameState.wpX, GameState.wpY, GameState.x, GameState.y, pxPerM, rot)
            val lim = r.width() / 2 - 12 * s
            val d = hypot(p.x, p.y); val k = if (d > lim) lim / d else 1f
            ink.icon("pin", p.x * k, p.y * k - 6 * s, Theme.YELLOW, 0.9f)
        }
        c.restoreToCount(save)
        // boat arrow (heading-up: always pointing up)
        val ha = if (Settings.minimapNorthUp) -Math.toDegrees(GameState.heading.toDouble()).toFloat() + 90f else 0f
        val sv = c.save(); c.translate(cx, cy); c.rotate(ha)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW
        ink.path.reset(); ink.path.moveTo(0f, -9 * s); ink.path.lineTo(6.5f * s, 7 * s); ink.path.lineTo(0f, 3 * s); ink.path.lineTo(-6.5f * s, 7 * s); ink.path.close()
        c.drawPath(ink.path, ink.fill)
        ink.stroke.color = Theme.INK; ink.stroke.strokeWidth = 1.2f * s; c.drawPath(ink.path, ink.stroke)
        c.restoreToCount(sv)
        // north marker on the rim
        val na = if (Settings.minimapNorthUp) -PI.toFloat() / 2 else GameState.heading - PI.toFloat()
        val nx = (cx + cos(na) * 48 * s).coerceIn(r.left + 10 * s, r.right - 10 * s); val ny = (cy + sin(na) * 48 * s).coerceIn(r.top + 10 * s, r.bottom - 23 * s)
        ink.glassCircle(nx, ny, 8 * s, Theme.INK)
        ink.label("N", nx, ny + 3.5f * s, 10f, Theme.YELLOW, Paint.Align.CENTER)
        // expand hint
        if (Settings.mapSatellite) ink.label("Powered by Esri", r.left + 7 * s, r.bottom - 7 * s, 7f, Theme.TEXT_DIM)
        ink.label("MAPPA", r.right - 8 * s, r.bottom - 7 * s, 8f, Theme.TEXT_DIM, Paint.Align.RIGHT, spacing = 0.1f)
    }

    private var miniAcross = 250f
    /** the route as a path in minimap space (into ink.path) */
    private fun routePath(rt: FloatArray, pxPerM: Float, rot: Float) {
        ink.path.reset()
        ink.stroke.strokeJoin = Paint.Join.ROUND; ink.stroke.strokeCap = Paint.Cap.ROUND
        for (i in 0 until rt.size / 2) {
            // the first point is the boat: where it is now, under the arrow, not where it was when the line was built
            val q = if (i == 0) MapLayer.toScreen(GameState.x, GameState.y, GameState.x, GameState.y, pxPerM, rot) else MapLayer.toScreen(rt[i * 2], rt[i * 2 + 1], GameState.x, GameState.y, pxPerM, rot)
            if (i == 0) ink.path.moveTo(q.x, q.y) else ink.path.lineTo(q.x, q.y)
        }
    }

    /** the other players' names over their boats (and how far), fading out with distance */
    private val tagBoxes = ArrayList<RectF>()
    private fun drawTags() {
        val tags = GameState.tags
        if (tags.isEmpty()) return
        tagBoxes.clear(); for (t in tags.sortedBy { it.dist }) {
            val a = (1f - (t.dist - 300f) / 600f).coerceIn(0.35f, 1f)
            val x = t.x * width; val y = t.y * height
            val dist = if (t.dist < 1000f) "${t.dist.roundToInt()} m" else String.format("%.1f km", t.dist / 1000f)
            val nm = if (t.place > 0) "${t.place}°  ${t.name}" else t.name
            val nw = ink.width(nm, 11f); val dw = ink.width(dist, 9f)
            val r = RectF(x - (nw + dw) / 2 - 14 * s, y - 24 * s, x + (nw + dw) / 2 + 14 * s, y)
            // boats lying together (a grid): one name above the other, the nearest where it belongs
            var up = 0; while (up < 6 && tagBoxes.any { RectF.intersects(it, r) }) { r.offset(0f, -26 * s); up++ }; if (up == 6 && t.dist > 120f || Hud.box("mappa").let { q -> q != null && r.right > q.left && r.left < q.right && r.top < q.bottom + 30 * s && r.bottom > q.top }) continue; tagBoxes.add(RectF(r))
            ink.glass(r, 9 * s, Color.argb(((if (t.ghost) 80 else 150) * a).toInt(), 10, 14, 20))
            ink.label(nm, r.left + 9 * s, r.top + 16 * s, 11f, if (t.place == 1) Color.argb((255 * a).toInt(), 255, 214, 60) else Color.argb(((if (t.ghost) 170 else 255) * a).toInt(), 255, 255, 255), face = Theme.condensedBold)
            // somebody one goes through: he is racing and you aren't, or the other way round
            if (t.ghost && t.place == 0 && t.dist < 160f) ink.label(if (com.blazebaal.venice.jobs.RaceRun.locked) "FUORI GARA" else "IN GARA", x, r.top - 4 * s, 7.5f, Color.argb(200, 255, 214, 60), Paint.Align.CENTER, spacing = 0.12f)
            ink.label(dist, r.right - 9 * s, r.top + 16 * s, 9f, Color.argb((255 * a).toInt(), 255, 199, 44), Paint.Align.RIGHT, Theme.condensed)
            if (t.wrecked) ink.label("AFFONDATO", x, r.top - 4 * s, 8f, Theme.RED, Paint.Align.CENTER, spacing = 0.15f)
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb((150 * a).toInt(), 10, 14, 20)
            c.drawCircle(x, y + 4 * s, 2.5f * s, ink.fill)
        }
    }

    /** online: which room, how many, the code to invite more (private rooms) - under the place and clock */
    /** online: a small square to the right of the place/weather box - two figures, how many are in the room, a dot
     *  (green connected, yellow connecting). The room's name and code are in the pause menu (ONLINE · INVITA) */
    /** online: a small pill ending at [right] - two figures, how many are in the room, a dot (green connected, yellow
     *  connecting). The room's name and code are in the pause menu (ONLINE · INVITA) */
    /** the room's players, right-aligned at [right]; returns its left edge ([right] + 8 dp when not shown) */
    private fun drawOnlineChip(right: Float, top: Float, bottom: Float): Float {
        val O = com.blazebaal.venice.core.net.Online
        if (!Settings.online || O.room.isEmpty()) return right + 8 * s
        val on = O.players > 0
        val t = if (on) "${O.players}" else "…"
        val r = RectF(right - (ink.width(t, 13f, Theme.black) + 46 * s), top, right, bottom)
        ink.glass(r, 14 * s)
        val fx = r.left + 17 * s; val fy = r.centerY()
        ink.fill.style = Paint.Style.FILL
        ink.fill.color = Color.argb(150, Color.red(Theme.TEXT), Color.green(Theme.TEXT), Color.blue(Theme.TEXT))
        c.drawCircle(fx + 4 * s, fy - 4.5f * s, 2.8f * s, ink.fill)
        c.drawArc(RectF(fx, fy - 0.5f * s, fx + 8.5f * s, fy + 8.5f * s), 180f, 180f, true, ink.fill)
        ink.fill.color = Theme.TEXT
        c.drawCircle(fx - 2.5f * s, fy - 4 * s, 3.4f * s, ink.fill)
        c.drawArc(RectF(fx - 8 * s, fy + 0.5f * s, fx + 3 * s, fy + 10 * s), 180f, 180f, true, ink.fill)
        ink.label(t, r.left + 30 * s, fy + 5 * s, 13f, Theme.TEXT, face = Theme.black)
        ink.fill.color = if (on) Color.rgb(80, 220, 120) else Theme.YELLOW
        c.drawCircle(r.right - 7 * s, r.top + 7 * s, 2.6f * s, ink.fill)
        return r.left
    }

    private val PLAYER = Color.rgb(64, 214, 255)

    private fun topW() = max(170 * s, ink.width(placeName, 10.5f, spacing = 0.1f) + 92 * s)
    /** place and weather in one slim pill (the clock is gone: the phone has one) */
    private fun drawTopCentre() {
        val now = System.currentTimeMillis()
        if (now - placeAt > 1000) { placeName = Places.nameAt(GameState.x, GameState.y, GameState.lat0, GameState.lon0).uppercase(); placeAt = now }
        val cx = width / 2f; val w = topW()
        val r = RectF(cx - w / 2, margin, cx + w / 2, margin + 36 * s)
        ink.glass(r, 18 * s)
        ink.weatherIcon(Weather.icon(), r.left + 24 * s, r.centerY(), Theme.TEXT, 0.8f)
        ink.label("${Weather.temperature.roundToInt()}°", r.left + 40 * s, r.centerY() + 6 * s, 15f, Theme.TEXT, face = Theme.black)
        ink.stroke.color = Theme.EDGE; ink.stroke.strokeWidth = 1 * s; c.drawLine(r.left + 74 * s, r.top + 9 * s, r.left + 74 * s, r.bottom - 9 * s, ink.stroke)
        ink.label(placeName, r.left + 86 * s, r.centerY() + 4 * s, 10.5f, Theme.YELLOW, spacing = 0.1f)
    }

    private fun round(p: PointF, icon: String) { ink.glassCircle(p.x, p.y, 22 * s); ink.icon(icon, p.x, p.y) }
    private fun drawTopRight() {
        Hud.at("pausa") { round(pauseBtn(), "pause") }; Hud.at("camera") { round(camBtn(), "camera") }; Hud.at("lavori") { round(jobsBtn(), "jobs") }
        if (fishHud.cardUp) { rowLeft = width - margin - 118 * s; return }          // the catch card's place
        // the weather, small, under the buttons: its icon and the temperature (the ride's result card takes the place
        // while it shows)
        if (GameState.taxiResult.isNotEmpty() && System.currentTimeMillis() - GameState.taxiResultAt < 7000L) { rowLeft = width - margin - 118 * s; return }
        rowLeft = width - margin - 118 * s; Hud.at("soldi") { drawRow() }
    }
    private fun drawRow() {
        // one row under the buttons, right to left: the weather, the bank account (all the money you have, counting
        // up to a new total when a fare is paid), and the online room's players
        val onJob = jobBanner.bottom > 0f            // the banner needs the room: only the money stays in the row
        val txt = "${Weather.temperature.roundToInt()}°"
        val w = if (onJob) -8 * s else ink.width(txt, 13f, Theme.black) + 44 * s
        val r = RectF(width - margin - w, margin + 54 * s, width - margin, margin + 82 * s)
        if (!onJob) {
            ink.glass(r, 14 * s)
            ink.weatherIcon(Weather.icon(), r.left + 17 * s, r.centerY(), Theme.TEXT, 0.72f)
            ink.label(txt, r.left + 31 * s, r.centerY() + 5 * s, 13f, Theme.TEXT, face = Theme.black)
        }
        val target = com.blazebaal.venice.jobs.Jobs.cents.toFloat()
        if (shownCents < 0f || abs(target - shownCents) < 1f) shownCents = target else { shownCents += (target - shownCents) * 0.08f; postInvalidateOnAnimation() }
        val up = target > shownCents + 1f
        val mt = com.blazebaal.venice.jobs.Jobs.money(shownCents.roundToLong()).removePrefix("€ ")
        val mw = ink.width(mt, 13f, Theme.black) + 42 * s
        val wr = RectF(r.left - 8 * s - mw, r.top, r.left - 8 * s, r.bottom)
        ink.glass(wr, 14 * s)
        if (up) { ink.stroke.color = Color.argb(170, 255, 199, 44); ink.stroke.strokeWidth = 1.5f * s; c.drawRoundRect(wr, 14 * s, 14 * s, ink.stroke) }
        ink.coin(wr.left + 15 * s, wr.centerY(), 8.5f * s)
        ink.label(mt, wr.left + 29 * s, wr.centerY() + 5 * s, 13f, Theme.YELLOW, face = Theme.black)
        rowLeft = if (onJob && com.blazebaal.venice.jobs.PoliceRun.on) drawOnlineChip(wr.left - 8 * s, wr.top, wr.bottom) /* (under the money are the police's keys: it used to lie behind SIRENA) */ else if (onJob) { drawOnlineChip(width - margin, wr.bottom + 6 * s, wr.bottom + 34 * s); wr.left } else drawOnlineChip(wr.left - 8 * s, wr.top, wr.bottom)
    }
    /** where the top-right row (weather, money, online) ends on the left */
    private var rowLeft = 0f
    private var shownCents = -1f

    /** where to steer for the pin, degrees from straight ahead (clockwise) */
    private fun wayTurn(): Float {
        if (!GameState.hasWaypoint()) return 0f
        // along the navigator's route when there is one (it points where to steer now), straight at the pin otherwise
        val tx = if (GameState.route != null && !GameState.aimX.isNaN()) GameState.aimX else GameState.wpX
        val ty = if (GameState.route != null && !GameState.aimY.isNaN()) GameState.aimY else GameState.wpY
        val bearing = atan2(ty - GameState.y, tx - GameState.x)
        var rel = Math.toDegrees((GameState.heading - bearing).toDouble()).toFloat()
        while (rel > 180f) rel -= 360f; while (rel < -180f) rel += 360f
        return rel
    }
    /** Floating arrow under the top-centre pill pointing where to steer for the waypoint (relative to the boat). */
    private var arrowRot = Float.NaN
    private fun drawWaypointArrow() {
        val rel = wayTurn()
        // smooth the rotation so it doesn't twitch with every wave
        if (arrowRot.isNaN()) arrowRot = rel
        var d = rel - arrowRot; while (d > 180f) d -= 360f; while (d < -180f) d += 360f
        arrowRot += d * 0.25f
        val cx = width / 2f; val cy = max(margin + 30 * s, jobBanner.bottom + 30 * s)
        val bob = sin(System.nanoTime() / 4e8).toFloat() * 2 * s
        val sv = c.save(); c.translate(cx, cy + bob); c.rotate(arrowRot)
        ink.fill.style = Paint.Style.FILL
        // soft shadow, then the arrow
        ink.fill.color = Color.argb(90, 0, 0, 0)
        ink.path.reset(); ink.path.moveTo(1.5f * s, -20 * s); ink.path.lineTo(17.5f * s, 15 * s); ink.path.lineTo(1.5f * s, 7 * s); ink.path.lineTo(-14.5f * s, 15 * s); ink.path.close(); c.drawPath(ink.path, ink.fill)
        ink.fill.color = Theme.YELLOW
        ink.path.reset(); ink.path.moveTo(0f, -22 * s); ink.path.lineTo(16 * s, 13 * s); ink.path.lineTo(0f, 5 * s); ink.path.lineTo(-16 * s, 13 * s); ink.path.close(); c.drawPath(ink.path, ink.fill)
        ink.stroke.color = Theme.INK; ink.stroke.strokeWidth = 1.5f * s; c.drawPath(ink.path, ink.stroke)
        c.restoreToCount(sv)
        ink.text.setShadowLayer(3 * s, 0f, 1 * s, Color.BLACK)
        ink.label(dist(GameState.waypointDistance()), cx, cy + 34 * s, 11f, Theme.TEXT, Paint.Align.CENTER)
        ink.text.clearShadowLayer()
    }

    /** alongside a police station: the way in (jobs/StationVisit), a key over the ones that leave the berth */
    private val stationKey = RectF()
    private fun drawStationKey() {
        if (com.blazebaal.venice.jobs.StationVisit.offer == null || Controls.screen != Screen.NONE) { stationKey.setEmpty(); return }
        // in the column of RIPARTI and FINE TURNO (core/PoliceBoxes), over them
        val kr = width - margin - 170 * s; val kh = 34 * s; stationKey.set(kr - 124 * s, height - margin - 134 * s, kr, height - margin - 100 * s)
        Hud.at("azione") {
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(225, 20, 52, 96); c.drawRoundRect(stationKey, kh / 2f, kh / 2f, ink.fill); ink.stroke.color = Color.argb(150, 150, 200, 255); ink.stroke.strokeWidth = 1.2f * s; c.drawRoundRect(stationKey, kh / 2f, kh / 2f, ink.stroke)
        ink.label("ENTRA", stationKey.centerX(), stationKey.centerY() + 4.4f * s, 13f, Theme.TEXT, Paint.Align.CENTER) }
    }
    /** what somebody says, under the map; then the boat's own words: big, coloured, no box, they pop in, hold and fade out */
    private fun drawEvents() {
        drawTaxiHud(); drawStationKey(); drawVoice(); drawWords()
    }
    /** what the notices have to stand beside, on the left */
    private fun stand() { com.blazebaal.venice.core.PoliceBoxes.aside = if (com.blazebaal.venice.jobs.CrewRun.riding) 104f else if (Settings.steerMode == 2) 172f else if (Settings.damage && !GameState.noMotor) 104f else 0f }
    private fun drawVoice() {
        val now = System.currentTimeMillis()
        val (cur, out, outT0) = Events.snapshot(now, true)
        if (cur == null && out == null) return
        stand(); val job = com.blazebaal.venice.jobs.PoliceRun.on; val most = if (job && (com.blazebaal.venice.jobs.RaidRun.offer != null || com.blazebaal.venice.jobs.PoliceRun.missionOffer != null)) 1 else 3
        if (out != null) { val k = ((now - outT0).toFloat() / Events.OUT_MS).coerceIn(0f, 1f); notice.line(lay, out, 1f - 0.6f * k, (1f - k) * (1f - k), most) }
        if (cur != null) { val t = (now - cur.t0).toFloat(); val inK = (t / 220f).coerceIn(0f, 1f); val endK = ((t - (cur.life - 320f)) / 320f).coerceIn(0f, 1f); notice.line(lay, cur, inK * (2f - inK), min(1f, t / 140f) * (1f - endK) * (if (out != null) ((now - outT0).toFloat() / Events.OUT_MS).coerceIn(0f, 1f) else 1f), most) }
    }
    private fun drawWords() {
        val now = System.currentTimeMillis(); val (cur, out, outT0) = Events.snapshot(now, false); if (cur == null && out == null) return
        // under the navigator's arrow and its distance, never on them (under the top-right row too: a long line used to run into the
        // fuel and money pills); from the helm, a small chip up in the top row, never floating over the windscreen
        val helm = Controls.cameraMode == 2
        val y = if (Settings.tutorial && tutorialHud.bottom > 0f) tutorialHud.bottom + 26 * s
                else if (jobBanner.bottom > 0f) max(jobBanner.bottom + 30 * s, margin + 104 * s) + (if (GameState.hasWaypoint() && !GameState.wpJob) 60 * s else 0f)
                else if (helm && !GameState.hasWaypoint()) margin + 27 * s else margin + 104 * s
        // the catch card: the face and the fish are where the words would be; they go to the foot of the picture
        val card = com.blazebaal.venice.jobs.JobBook.active == "pesca" && com.blazebaal.venice.jobs.JobBook.fishing.phase == com.blazebaal.venice.core.Fishing.Phase.CARD
        Hud.at("messaggi") { eventLines(now, cur, out, outT0, if (card) height - margin - 14 * s else y) }
    }
    private fun eventLines(now: Long, cur: Events.E?, out: Events.E?, outT0: Long, y: Float) {
        // the one being replaced: lifts up a little, grows and fades out quickly
        if (out != null) {
            val k = ((now - outT0).toFloat() / Events.OUT_MS).coerceIn(0f, 1f)
            eventText(out, y - 6 * s * k, 1f + 0.12f * k, (1f - k) * (1f - k))
        }
        if (cur != null) {
            val t = (now - cur.t0).toFloat()
            // pops in from small to big (ease-out with a slight overshoot), then fades and shrinks a touch at the end
            val inK = (t / 240f).coerceIn(0f, 1f)
            val pop = 1f + 1.7f * (inK - 1f).let { it * it * it } + 0.7f * (inK - 1f).let { it * it }      // easeOutBack
            val endK = ((t - (cur.life - 320f)) / 320f).coerceIn(0f, 1f)
            val scale = (0.45f + 0.55f * pop) * (1f - 0.08f * endK)
            val alpha = min(1f, t / 120f) * (1f - endK) * (if (out != null) 0.4f + 0.6f * ((now - outT0).toFloat() / Events.OUT_MS).coerceIn(0f, 1f) else 1f)
            eventText(cur, y, scale, alpha)
        }
    }

    private fun eventText(e: Events.E, y: Float, scale: Float, a: Float) {
        if (a <= 0.01f) return
        val c = ink.c
        if (Controls.cameraMode == 2) {
            // a chip: dark glass, a dot of the event's colour, the words in it - clearly the HUD's, not the world's
            val txt = e.text
            var sz = 11f
            val maxW = (rowLeft - 16 * s - (margin + 228 * s)).coerceAtLeast(160 * s) - 40 * s
            while (sz > 8f && ink.width(txt, sz, Theme.black, 0.06f) > maxW) sz -= 0.5f
            val tw = min(ink.width(txt, sz, Theme.black, 0.06f), maxW)
            val col = e.color
            val cr = RectF(width / 2f - tw / 2 - 24 * s, y - 15 * s, width / 2f + tw / 2 + 14 * s, y + 9 * s)
            c.save(); c.scale(scale, scale, cr.centerX(), cr.centerY())
            val layer = c.saveLayerAlpha(cr.left - 4 * s, cr.top - 4 * s, cr.right + 4 * s, cr.bottom + 4 * s, (a * 255).toInt())
            ink.glass(cr, cr.height() / 2)
            ink.fill.style = Paint.Style.FILL; ink.fill.color = col; c.drawCircle(cr.left + 12 * s, cr.centerY(), 3.6f * s, ink.fill)
            ink.label(txt, cr.left + 21 * s, cr.centerY() + sz * 0.36f * s, sz, col, Paint.Align.LEFT, Theme.black, 0.06f)
            c.restoreToCount(layer); c.restore()
            return
        }
        c.save(); c.scale(scale, scale, width / 2f, y - 5 * s)
        ink.text.textScaleX = 1.18f                     // stretched a little horizontally
        ink.text.setShadowLayer(6 * s, 0f, 2 * s, Color.argb((a * 190).toInt(), 0, 0, 0))
        ink.label(e.text, width / 2f, y, 13.6f, Color.argb((a * 255).toInt(), Color.red(e.color), Color.green(e.color), Color.blue(e.color)), Paint.Align.CENTER, Theme.black, 0.06f)
        ink.text.clearShadowLayer(); ink.text.textScaleX = 1f
        c.restore()
    }
    private val notice = Notice(ink)

    private fun dist(d: Float) = if (d < 1000f) "${d.roundToInt()} m" else String.format("%.1f km", d / 1000f).replace('.', ',')

    /** a slim rail behind a pair of round buttons (trim, power lift), with a thin level line down its side */
    private fun spine(x: Float, top: Float, bottom: Float, level: Float, col: Int) {
        val c = ink.c
        val r = RectF(x - 23 * s, top - 4 * s, x + 23 * s, bottom + 4 * s)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(70, 8, 14, 24); c.drawRoundRect(r, 23 * s, 23 * s, ink.fill)
        ink.stroke.style = Paint.Style.STROKE; ink.stroke.strokeWidth = 1f * s; ink.stroke.color = Color.argb(45, 255, 255, 255); c.drawRoundRect(r, 23 * s, 23 * s, ink.stroke)
        // the level: a hairline on the rail's outer edge, filled from the bottom button up to the setting
        val y0 = bottom - 22 * s; val y1 = top + 22 * s
        if (y0 > y1) {
            val lx = r.left + 3.5f * s
            ink.stroke.strokeCap = Paint.Cap.ROUND; ink.stroke.strokeWidth = 2.2f * s
            ink.stroke.color = Color.argb(50, 255, 255, 255); c.drawLine(lx, y0, lx, y1, ink.stroke)
            ink.stroke.color = col; c.drawLine(lx, y0, lx, y0 - (y0 - y1) * level.coerceIn(0f, 1f), ink.stroke)
        }
    }
    /** a small outboard and an arrow: [tilt] the trim (the leg swings up or down about the bracket, a curved arrow),
     *  otherwise the power lift (the whole motor up or down, a straight arrow); [dir] +1 up, -1 down */
    private fun motorGlyph(cx: Float, cy: Float, dir: Int, tilt: Boolean) {
        val c = ink.c; val k = s
        val col = Theme.TEXT
        c.save()
        c.translate(cx - 4 * k, cy + (if (!tilt) -dir * 2f * k else 0f))
        if (tilt) c.rotate(if (dir > 0) 24f else -6f, 2f * k, -6f * k)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = col
        // the cowl, the leg, the cavitation plate, the skeg
        c.drawRoundRect(RectF(-4.5f * k, -10f * k, 4.5f * k, -3f * k), 2.5f * k, 2.5f * k, ink.fill)
        c.drawRect(-1.4f * k, -3f * k, 1.4f * k, 7f * k, ink.fill)
        c.drawRoundRect(RectF(-3.5f * k, 2.5f * k, 3.5f * k, 4f * k), 0.8f * k, 0.8f * k, ink.fill)
        c.drawRect(-0.9f * k, 7f * k, 0.9f * k, 10f * k, ink.fill)
        c.restore()
        // the arrow, right of the motor
        val ax = cx + 7.5f * k
        ink.stroke.style = Paint.Style.STROKE; ink.stroke.color = Theme.TEAL; ink.stroke.strokeWidth = 2.2f * k
        ink.stroke.strokeCap = Paint.Cap.ROUND; ink.stroke.strokeJoin = Paint.Join.ROUND
        val p = android.graphics.Path()
        if (tilt) {
            val o = RectF(ax - 9 * k, cy - 7 * k, ax + 3 * k, cy + 7 * k)
            if (dir > 0) { p.addArc(o, 60f, -110f) } else { p.addArc(o, -60f, 110f) }
            c.drawPath(p, ink.stroke)
            // the head at the arc's end
            val a = Math.toRadians(if (dir > 0) -50.0 else 50.0); val hx = o.centerX() + o.width() / 2 * kotlin.math.cos(a).toFloat(); val hy = o.centerY() + o.height() / 2 * kotlin.math.sin(a).toFloat()
            val h = android.graphics.Path(); val d = if (dir > 0) -1f else 1f
            h.moveTo(hx - 3.2f * k, hy - d * 0.5f * k); h.lineTo(hx + 0.6f * k, hy + d * 2.6f * k); h.lineTo(hx + 3.0f * k, hy - d * 1.6f * k)
            c.drawPath(h, ink.stroke)
        } else {
            val d = -dir.toFloat()
            p.moveTo(ax, cy - d * 7 * k); p.lineTo(ax, cy + d * 6 * k)
            p.moveTo(ax - 3.5f * k, cy + d * 2.5f * k); p.lineTo(ax, cy + d * 6.5f * k); p.lineTo(ax + 3.5f * k, cy + d * 2.5f * k)
            c.drawPath(p, ink.stroke)
        }
    }

    /** the name, the number and (for the trim) the coloured bar between a pair of buttons, sized to the room there really is */
    private fun between(up: PointF, dn: PointF, name: String, value: String, col: Int, at: Float, bands: Boolean) {
        val y0 = up.y + 20 * s; val gap = dn.y - 20 * s - y0; val cx = up.x
        val bar = bands && gap >= 44 * s
        val nameH = if (gap >= 30 * s) 11 * s else 0f; val barH = if (bar) 10 * s else 0f
        val num = min(17f, (gap - nameH - barH - 7 * s) / s).coerceAtLeast(10f)
        var y = y0 + (gap - nameH - barH - num * 0.74f * s - (if (nameH > 0f) 3 * s else 0f)) / 2
        if (nameH > 0f) {
            var z = 8f; while (z > 5.5f && ink.width(name, z, Theme.condensedBold, 0.06f) > 42 * s) z -= 0.25f
            ink.label(name, cx, y + 7.5f * s, z, if (col == Theme.TEXT) Theme.TEXT_DIM else col, Paint.Align.CENTER, Theme.condensedBold, 0.06f); y += nameH + 3 * s
        }
        ink.label(value, cx, y + num * 0.74f * s, num, col, Paint.Align.CENTER, Theme.black); y += num * 0.74f * s
        if (!bar) return
        // green = top speed (40-60), yellow = the tall column of water (60-80), red = porpoising (85-100)
        val b = RectF(cx - 17 * s, y + 6 * s, cx + 17 * s, y + 10 * s)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(60, 255, 255, 255); c.drawRoundRect(b, 2 * s, 2 * s, ink.fill)
        ink.fill.color = Color.argb(170, 46, 196, 112); c.drawRect(b.left + b.width() * 0.40f, b.top, b.left + b.width() * 0.60f, b.bottom, ink.fill)
        ink.fill.color = Color.argb(170, 255, 196, 40); c.drawRect(b.left + b.width() * 0.60f, b.top, b.left + b.width() * 0.80f, b.bottom, ink.fill)
        ink.fill.color = Color.argb(170, 255, 90, 78); c.drawRect(b.left + b.width() * 0.85f, b.top, b.right, b.bottom, ink.fill)
        ink.fill.color = Theme.TEXT; val kx = b.left + b.width() * at; c.drawRoundRect(RectF(kx - 1.5f * s, b.top - 2 * s, kx + 1.5f * s, b.bottom + 2 * s), 1.5f * s, 1.5f * s, ink.fill)
    }

    private fun drawRightColumn() {
        // engine
        Hud.at("motore") { val e = engineBtn(); ink.glassCircle(e.x, e.y, 22 * s); ink.icon("power", e.x, e.y, if (Controls.engineOn) Theme.TEAL else Theme.RED) }
        // trim: + / - and a gauge showing the motor angle and the boat's attitude between them
        Hud.at("trim") { drawTrim() }
        if (Controls.hasLights || Hud.editing != null) Hud.at("luci") { drawLights() }
        if (Controls.hasJack || Hud.editing != null) Hud.at("lift") { drawJack() }
        Hud.at("leva") { drawLever() }
    }
    private fun drawTrim() {
        val up = trimUp(); val dn = trimDown()
        // the two buttons on one rail (a single control, not three loose things), the buttons the same size as always
        spine(up.x, up.y, dn.y, Controls.trimPct / 100f, if (Controls.trimPct >= 85) Theme.RED else if (Controls.trimPct >= 60) Theme.YELLOW else Theme.TEAL)
        ink.glassCircle(up.x, up.y, 20 * s); motorGlyph(up.x, up.y, 1, tilt = true)
        ink.glassCircle(dn.x, dn.y, 20 * s); motorGlyph(dn.x, dn.y, -1, tilt = true)
        val tp = Controls.trimPct; val ti = Controls.tiltPct
        if (ti > 0) between(up, dn, "TILT", "$ti", Theme.RED, ti / 100f, false) else between(up, dn, "TRIM", "$tp", if (tp >= 85) Theme.RED else if (tp >= 60) Theme.YELLOW else Theme.TEXT, tp / 100f, true)
    }
    /** the lights' switch */
    private fun drawLights() {
            val l = lightsBtn(); ink.glassCircle(l.x, l.y, 20 * s)
            ink.icon("bulb", l.x, l.y, if (Controls.lightsOn) Theme.YELLOW else Theme.TEXT_DIM)
    }
    /** the power lift: an arrow up, an arrow down, the % between them, and a warning when the prop is ventilating */
    private fun drawJack() {
            val ju = jackUp(); val jd = jackDown()
            val vent = GameState.propVent
            spine(ju.x, ju.y, jd.y, Controls.jackPct / 100f, if (vent > 0.3f) Theme.RED else if (vent > 0.05f) Theme.YELLOW else Theme.TEAL)
            ink.glassCircle(ju.x, ju.y, 20 * s); ink.glassCircle(jd.x, jd.y, 20 * s)
            motorGlyph(ju.x, ju.y, 1, tilt = false); motorGlyph(jd.x, jd.y, -1, tilt = false)
            between(ju, jd, if (vent > 0.3f) "ELICA FUORI" else if (vent > 0.05f) "VENTILA" else "LIFT", "${Controls.jackPct}", if (vent > 0.3f) Theme.RED else if (vent > 0.05f) Theme.YELLOW else Theme.TEXT, Controls.jackPct / 100f, false)
    }
    private fun drawLever() {
        val r = leverRect()
        ink.glass(r, 16 * s)
        val trackX = r.centerX()
        ink.stroke.color = Color.argb(70, 255, 255, 255); ink.stroke.strokeWidth = 5 * s
        c.drawLine(trackX, r.top + 14 * s, trackX, r.bottom - 14 * s, ink.stroke)
        val n = 0.2f
        val inner = RectF(r.left, r.top + 14 * s, r.right, r.bottom - 14 * s)
        val yNeutral = inner.bottom - inner.height() * n
        ink.stroke.strokeWidth = 1.5f * s
        for (k in 0..10) { val y = yNeutral - (yNeutral - inner.top) * k / 10f; ink.stroke.color = if (k % 5 == 0) Theme.TEXT_DIM else Theme.TEXT_FAINT; c.drawLine(r.left + 9 * s, y, r.left + (if (k % 5 == 0) 18 else 13) * s, y, ink.stroke) }


        val v = Controls.lever
        val hy = if (v >= 0) yNeutral - (yNeutral - inner.top) * v else yNeutral + (inner.bottom - yNeutral) * (-v / 0.6f)
        ink.stroke.color = if (v >= 0) Theme.YELLOW else Theme.RED; ink.stroke.strokeWidth = 5 * s
        c.drawLine(trackX, yNeutral, trackX, hy, ink.stroke)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.TEXT
        ink.rect.set(r.left + 6 * s, hy - 10 * s, r.right - 6 * s, hy + 10 * s); c.drawRoundRect(ink.rect, 6 * s, 6 * s, ink.fill)
        ink.fill.color = Theme.INK; for (k in -1..1) c.drawRect(r.left + 14 * s, hy + k * 4 * s - 0.6f * s, r.right - 14 * s, hy + k * 4 * s + 0.6f * s, ink.fill)
        // N and R beside the lever, on a small tag of their own: the handle never covers them
        for ((l, y, col) in listOf(Triple("N", yNeutral, Theme.TEXT), Triple("R", inner.bottom, Theme.RED))) {
            ink.fill.color = Color.argb(150, 8, 14, 24); c.drawRoundRect(RectF(r.left - 11 * s, y - 6 * s, r.left + 1 * s, y + 6 * s), 4 * s, 4 * s, ink.fill)
            ink.label(l, r.left - 5 * s, y + 3.2f * s, 9f, col, Paint.Align.CENTER, Theme.black)
        }
        // value badge
        val badge = RectF(r.left - 4 * s, r.bottom + 8 * s, r.right + 4 * s, r.bottom + 30 * s)
        ink.fill.color = if (v < 0) Theme.RED else Theme.YELLOW; c.drawRoundRect(badge, 11 * s, 11 * s, ink.fill)
        val lbl = if (!Controls.engineOn) "OFF" else if (v < 0) "R ${(-v / 0.6f * 100).roundToInt()}%" else "${(v * 100).roundToInt()}%"
        ink.label(lbl, badge.centerX(), badge.centerY() + 4.5f * s, 12f, Theme.INK, Paint.Align.CENTER)
    }

    private fun drawPad() {
        val r = padRect()
        ink.glass(r, r.height() / 2)
        val a = Controls.steerAnalog
        ink.stroke.color = Theme.TEXT_FAINT; ink.stroke.strokeWidth = 1.5f * s
        c.drawLine(r.centerX(), r.top + 18 * s, r.centerX(), r.bottom - 18 * s, ink.stroke)
        ink.icon("back", r.left + 26 * s, r.centerY(), Theme.TEXT_DIM); ink.icon("next", r.right - 26 * s, r.centerY(), Theme.TEXT_DIM)
        val travel = r.width() / 2 - 20 * s - 10 * s
        val kx = r.centerX() + (if (a.isNaN()) 0f else a) * travel
        if (!a.isNaN()) { ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW_DIM; c.drawRoundRect(min(kx, r.centerX()), r.centerY() - 4 * s, max(kx, r.centerX()), r.centerY() + 4 * s, 4 * s, 4 * s, ink.fill) }
        ink.fill.style = Paint.Style.FILL; ink.fill.color = if (a.isNaN()) Theme.TEXT else Theme.YELLOW
        c.drawCircle(kx, r.centerY(), 24 * s, ink.fill)
        ink.label("TIMONE", kx, r.centerY() + 3.5f * s, 9f, Theme.INK, Paint.Align.CENTER, spacing = 0.1f)
    }

    private fun drawArrows() {
        for ((i, r) in listOf(leftArrow(), rightArrow()).withIndex()) {
            val held = if (i == 0) Controls.leftHeld else Controls.rightHeld
            ink.glass(r, 20 * s, if (held) Theme.GLASS_HI else Theme.GLASS)
            ink.fill.style = Paint.Style.FILL; ink.fill.color = if (held) Theme.YELLOW else Theme.TEXT
            val cx = r.centerX(); val cy = r.centerY(); val sg = if (i == 0) -1f else 1f
            ink.path.reset(); ink.path.moveTo(cx + sg * 14 * s, cy); ink.path.lineTo(cx - sg * 9 * s, cy - 15 * s); ink.path.lineTo(cx - sg * 9 * s, cy + 15 * s); ink.path.close()
            c.drawPath(ink.path, ink.fill)
        }
    }

    private fun drawLoading() {
        val w = 260 * s; val r = RectF(width / 2f - w / 2, height * 0.42f, width / 2f + w / 2, height * 0.42f + 56 * s)
        ink.glass(r, 14 * s)
        ink.label("CARICAMENTO DI VENEZIA…", r.centerX(), r.top + 22 * s, 12f, Theme.TEXT, Paint.Align.CENTER, spacing = 0.08f)
        val f = (GameState.tilesLoaded.toFloat() / max(1, min(4, GameState.tilesWanted))).coerceIn(0f, 1f)
        val bar = RectF(r.left + 18 * s, r.bottom - 18 * s, r.right - 18 * s, r.bottom - 12 * s)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(60, 255, 255, 255); c.drawRoundRect(bar, 3 * s, 3 * s, ink.fill)
        ink.stripes(RectF(bar.left, bar.top, bar.left + bar.width() * f, bar.bottom), 4f)
    }
}
