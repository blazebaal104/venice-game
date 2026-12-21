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
    private val base = ink.baseDp
    private val s get() = base * Settings.hudScale
    private lateinit var c: Canvas

    // touch tracking
    private var leverId = -1; private var leftId = -1; private var rightId = -1; private var camId = -1; private var padId = -1
    private var camLx = 0f; private var camLy = 0f
    private var lastLeverTap = 0L; private var lastNeutral = true
    private var placeName = ""; private var placeAt = 0L
    private var clockMinute = -1; private var clockText = ""
    // trim buttons: tap = 1 step, hold = repeats, slowly at first and then faster
    private var trimId = -1; private var trimDir = 0; private var trimHoldStart = 0L; private var trimAcc = 0f

    init {
        MapLayer.load(ctx) { postInvalidate() }
        val tick = object : Runnable { override fun run() {
            if (trimDir != 0) holdTrim()
            if (jackDir != 0) holdJack()
            // not PAUSE: behind the pause page the game is frozen, so the blurred HUD is a
            // still picture -- redrawing it (full-screen blur + every canvas op) 30x/s was
            // pure heat. MainActivity invalidates once when the overlay opens/closes.
            if (Controls.screen == Screen.NONE) invalidate()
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
        val v = (Controls.trimPct + d).coerceIn(0, 100)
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
    private fun speedoC() = PointF(margin + 48 * s, margin + 48 * s)
    private fun mapRect() = RectF(margin + 104 * s, margin, margin + 104 * s + 112 * s, margin + 112 * s)
    private fun leverRect() = RectF(width - margin - 48 * s, height * 0.40f, width - margin, height - margin - 36 * s)
    private fun sideX() = width - margin - 48 * s - 36 * s
    private fun engineBtn() = PointF(sideX(), height * 0.40f + 22 * s)
    private fun trimUp() = PointF(sideX(), height * 0.40f + 82 * s)
    private fun trimDown() = PointF(sideX(), height - margin - 58 * s)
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
    // the dashboard: the speedometer top left; under it the fuel gauge (a dial in litres with its reserve lamp) and the
    // instrument panel (revs, engine temperature, compass, warning lamps); the cans' button at the panel's end
    private fun fuelDialC() = PointF(margin + 34 * s, margin + 142 * s)
    private fun sensorRect() = RectF(margin + 74 * s, margin + 118 * s, margin + 216 * s, margin + 174 * s)
    private fun canBtn(): PointF { val r = sensorRect(); return PointF(r.right + 24 * s, r.centerY()) }
    private fun belowDash() = margin + 182 * s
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
    private fun drawFuel() {
        val c = ink.c
        val now = System.nanoTime() / 1e9f
        val F = com.blazebaal.venice.core.Fuel
        val f = GameState.fuelFrac
        fuelShown = if (fuelShown < 0f) f else fuelShown + (f - fuelShown) * 0.12f
        // the needle: a sprung pointer (it settles with a little bounce, and shivers while the engine coughs)
        if (fuelNeedle < 0f) fuelNeedle = f
        fuelNeedleV += ((f - fuelNeedle) * 60f - fuelNeedleV * 9f) * 0.016f; fuelNeedle += fuelNeedleV * 0.016f
        val shiver = if (GameState.fuelCough) sin(now * 47f) * 0.015f else 0f
        val low = f < F.warnSoft; val crit = f < F.warnHard
        val blink = 0.5f + 0.5f * sin(now * 10f)
        val levelCol = when { crit -> Theme.RED; low -> Color.rgb(255, 150, 30); else -> Color.rgb(64, 214, 140) }
        // ---- the fuel dial: a 200 degree arc E .. F, the reserve band orange, the last tenth red
        val d = fuelDialC(); val r = 32 * s
        ink.glassCircle(d.x, d.y, r, if (crit) blendA(Theme.GLASS, Color.argb(220, 110, 16, 12), blink * 0.6f) else Theme.GLASS)
        val a0 = 170f; val sw = 200f
        ink.rect.set(d.x - r + 6 * s, d.y - r + 6 * s, d.x + r - 6 * s, d.y + r - 6 * s)
        ink.stroke.strokeCap = Paint.Cap.BUTT
        ink.stroke.strokeWidth = 4 * s
        ink.stroke.color = Color.argb(160, 255, 70, 60); c.drawArc(ink.rect, a0, sw * F.warnHard, false, ink.stroke)
        ink.stroke.color = Color.argb(150, 255, 150, 30); c.drawArc(ink.rect, a0 + sw * F.warnHard, sw * (F.warnSoft - F.warnHard), false, ink.stroke)
        ink.stroke.color = Color.argb(50, 255, 255, 255); c.drawArc(ink.rect, a0 + sw * F.warnSoft, sw * (1f - F.warnSoft), false, ink.stroke)
        // the level itself, a brighter inner arc with a soft glow
        ink.rect.inset(5 * s, 5 * s)
        ink.stroke.strokeWidth = 5 * s; ink.stroke.color = Color.argb(60, Color.red(levelCol), Color.green(levelCol), Color.blue(levelCol)); c.drawArc(ink.rect, a0, sw * fuelShown.coerceIn(0f, 1f), false, ink.stroke)
        ink.stroke.strokeWidth = 2.4f * s; ink.stroke.color = levelCol; c.drawArc(ink.rect, a0, sw * fuelShown.coerceIn(0f, 1f), false, ink.stroke)
        ink.stroke.strokeCap = Paint.Cap.ROUND
        // ticks: E, 1/4, 1/2, 3/4, F
        ink.stroke.strokeWidth = 1.2f * s
        for (k in 0..4) {
            val a = Math.toRadians((a0 + sw * k / 4f).toDouble()); val r1 = r - 4 * s; val r2 = r - (if (k % 2 == 0) 9 else 7) * s
            ink.stroke.color = if (k % 2 == 0) Theme.TEXT else Theme.TEXT_FAINT
            c.drawLine(d.x + cos(a).toFloat() * r1, d.y + sin(a).toFloat() * r1, d.x + cos(a).toFloat() * r2, d.y + sin(a).toFloat() * r2, ink.stroke)
        }
        ink.label("E", d.x - r + 10 * s, d.y + 9 * s, 7.5f, if (low) levelCol else Theme.TEXT_DIM, Paint.Align.CENTER)
        ink.label("F", d.x + r - 10 * s, d.y + 9 * s, 7.5f, Theme.TEXT_DIM, Paint.Align.CENTER)
        // the needle
        val na = Math.toRadians((a0 + sw * (fuelNeedle + shiver).coerceIn(0f, 1f)).toDouble()).toFloat()
        ink.stroke.strokeWidth = 2.2f * s; ink.stroke.color = if (low) levelCol else Theme.TEXT
        c.drawLine(d.x - cos(na) * 4 * s, d.y - sin(na) * 4 * s, d.x + cos(na) * (r - 9 * s), d.y + sin(na) * (r - 9 * s), ink.stroke)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.rgb(30, 44, 62); c.drawCircle(d.x, d.y, 3.6f * s, ink.fill)
        ink.stroke.strokeWidth = 1.2f * s; ink.stroke.color = Theme.TEXT_DIM; c.drawCircle(d.x, d.y, 3.6f * s, ink.stroke)
        // the litres under the hub, and the reserve lamp: dark, orange in reserve, red and blinking when nearly dry
        val lit = if (GameState.fuelDry) "VUOTO" else "${GameState.fuelL.roundToInt()} L"
        ink.label(lit, d.x, d.y + 15 * s, 10.5f, if (low) levelCol else Theme.TEXT, Paint.Align.CENTER, Theme.black)
        val lampOn = when { crit || GameState.fuelDry -> blink > 0.45f; low -> true; else -> false }
        val lampCol = if (crit || GameState.fuelDry) Theme.RED else Color.rgb(255, 150, 30)
        val ly = d.y + 25 * s
        if (lampOn) { ink.fill.color = Color.argb(90, Color.red(lampCol), Color.green(lampCol), Color.blue(lampCol)); c.drawCircle(d.x, ly - 1 * s, 8 * s, ink.fill) }
        ink.icon("pump", d.x, ly - 1 * s, if (lampOn) lampCol else Color.argb(80, 214, 228, 244), 0.45f)

        // ---- the instrument panel
        val pr = sensorRect()
        ink.glass(pr, 12 * s)
        val px = pr.left + 9 * s; val pw = pr.width() - 18 * s
        // revs: a segmented bar, green, amber, red at the top with a shift light
        val rpm = GameState.rpm; val rmax = max(1000f, GameState.rpmMax); val rk = (rpm / rmax).coerceIn(0f, 1f)
        ink.label("GIRI", px, pr.top + 12 * s, 7.5f, Theme.TEXT_DIM, spacing = 0.15f)
        ink.label("%.1f".format(rpm / 1000f).replace('.', ',') + " ×1000", px + pw, pr.top + 12 * s, 8.5f, if (rk > 0.9f) Theme.RED else Theme.TEXT, Paint.Align.RIGHT, Theme.black)
        val segN = 18; val sg = pw / segN
        for (k in 0 until segN) {
            val on = k < (rk * segN).roundToInt()
            val col = when { k >= segN * 0.85f -> Theme.RED; k >= segN * 0.68f -> Color.rgb(255, 190, 40); else -> Color.rgb(64, 214, 140) }
            ink.fill.color = if (on) (if (rk > 0.92f && k >= segN * 0.85f) blend(col, Color.WHITE, blink * 0.5f) else col) else Color.argb(40, 255, 255, 255)
            c.drawRoundRect(RectF(px + k * sg + 0.6f * s, pr.top + 16 * s, px + (k + 1) * sg - 0.6f * s, pr.top + 23 * s), 1.2f * s, 1.2f * s, ink.fill)
        }
        // engine temperature: a short bar, blue cold, white warm, red hot
        val tmp = GameState.engineTemp
        val tk = ((tmp - 40f) / 80f).coerceIn(0f, 1f)
        val tcol = when { tmp > 100f -> Theme.RED; tmp < 60f -> Color.rgb(90, 170, 255); else -> Theme.TEXT }
        ink.label("TEMP", px, pr.top + 36 * s, 7.5f, Theme.TEXT_DIM, spacing = 0.15f)
        val tb = RectF(px + 27 * s, pr.top + 31 * s, px + pw * 0.52f, pr.top + 35 * s)
        ink.fill.color = Color.argb(45, 255, 255, 255); c.drawRoundRect(tb, 2 * s, 2 * s, ink.fill)
        ink.fill.color = tcol; c.drawRoundRect(RectF(tb.left, tb.top, tb.left + max(tb.height(), tb.width() * tk), tb.bottom), 2 * s, 2 * s, ink.fill)
        ink.label("${tmp.roundToInt()}°", px + pw * 0.52f + 4 * s, pr.top + 36 * s, 8.5f, tcol)
        // the compass: the heading in degrees and its point
        val hd = ((90f - Math.toDegrees(GameState.heading.toDouble()).toFloat()) % 360f + 360f) % 360f
        val pts = arrayOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
        ink.label("${pts[((hd + 22.5f) / 45f).toInt() % 8]} ${"%03d".format(hd.roundToInt() % 360)}°", px + pw, pr.top + 36 * s, 9f, Theme.TEXT, Paint.Align.RIGHT, Theme.black)
        // the warning lamps: oil (a tired engine), temperature, battery (engine off), fuel reserve
        val lamps = listOf(
            Triple("oil", GameState.oilWarn, Theme.RED),
            Triple("temp", tmp > 100f, Theme.RED),
            Triple("batt", !Controls.engineOn, Color.rgb(255, 150, 30)),
            Triple("fuel", low || GameState.fuelDry, if (crit || GameState.fuelDry) Theme.RED else Color.rgb(255, 150, 30)))
        val lw = pw / lamps.size
        for ((i, l) in lamps.withIndex()) {
            val cx = px + lw * (i + 0.5f); val cy = pr.bottom - 10 * s
            val on = l.second && (l.third != Theme.RED || blink > 0.3f || l.first == "oil")
            if (on) { ink.fill.color = Color.argb(80, Color.red(l.third), Color.green(l.third), Color.blue(l.third)); c.drawRoundRect(RectF(cx - 12 * s, cy - 7 * s, cx + 12 * s, cy + 7 * s), 4 * s, 4 * s, ink.fill) }
            lampIcon(l.first, cx, cy, if (on) l.third else Color.argb(70, 214, 228, 244))
        }

        // the cans: a round button with the count; a ring fills while one pours
        if (GameState.fuelCans > 0 || GameState.fuelPourK > 0f) {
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
            val hr = RectF(pr.left + 30 * s, belowDash(), pr.left + 30 * s + w, belowDash() + 36 * s)
            ink.glass(hr, 10 * s)
            val ax = hr.left + 15 * s; val ay = hr.centerY(); val a = GameState.fuelNearBearing
            tmpPath.reset()
            tmpPath.moveTo(ax + sin(a) * 9 * s, ay - cos(a) * 9 * s); tmpPath.lineTo(ax + sin(a + 2.5f) * 7 * s, ay - cos(a + 2.5f) * 7 * s)
            tmpPath.lineTo(ax, ay); tmpPath.lineTo(ax + sin(a - 2.5f) * 7 * s, ay - cos(a - 2.5f) * 7 * s); tmpPath.close()
            ink.fill.color = levelCol; c.drawPath(tmpPath, ink.fill)
            ink.label(name, hr.left + 30 * s, hr.top + 15 * s, 10f, Theme.TEXT)
            ink.label(dd, hr.left + 30 * s, hr.top + 29 * s, 10f, Theme.TEXT_DIM, face = Theme.condensed)
        }
        // the pill: the pump on offer, or the tow
        val txt = fuelPillText()
        if (txt.isNotEmpty()) {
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
    /** the ignition: a round barrel with OFF / ON / START marked round it and the key in it, turned by the hand on the
     *  dash (GameState.keyT): to START and back to ON when starting, back to OFF when stopping. Green rim running. */
    private fun drawKey(e: PointF) {
        val c = ink.c; val r = 22 * s
        val kt = GameState.keyT
        val on = Controls.engineOn
        ink.glassCircle(e.x, e.y, r)
        ink.stroke.strokeWidth = 2.2f * s
        ink.stroke.color = if (on) Color.argb(220, 64, 214, 140) else Color.argb(200, 255, 90, 78); c.drawCircle(e.x, e.y, r - 1.5f * s, ink.stroke)
        // marks: OFF at -60 deg, ON at 0, START at +40 (from straight up)
        for ((ang, lab) in listOf(-60f to "OFF", 0f to "ON", 40f to "ST")) {
            val a = Math.toRadians((ang - 90f).toDouble()); val rr = r - 6 * s
            ink.fill.color = Theme.TEXT_FAINT; c.drawCircle(e.x + cos(a).toFloat() * rr, e.y + sin(a).toFloat() * rr, 1.2f * s, ink.fill)
        }
        // the key's angle: settled at ON or OFF, or the turn in progress
        val rest = if (on) 0f else -60f
        val ang = if (kt < 0f) rest else {
            fun ease(u: Float) = u * u * (3f - 2f * u)
            if (GameState.keyOn) when {                              // OFF -> START (held while it cranks) -> ON
                kt < 0.35f -> -60f
                kt < 0.55f -> -60f + 100f * ease((kt - 0.35f) / 0.2f)
                kt < 0.95f -> 40f + sin(kt * 60f) * 1.5f
                kt < 1.1f -> 40f - 40f * ease((kt - 0.95f) / 0.15f)
                else -> 0f
            } else when {                                            // ON -> OFF
                kt < 0.35f -> 0f
                kt < 0.55f -> -60f * ease((kt - 0.35f) / 0.2f)
                else -> -60f
            }
        }
        val sv = c.save(); c.rotate(ang, e.x, e.y)
        ink.fill.color = Color.rgb(200, 206, 214)
        c.drawRoundRect(RectF(e.x - 2.2f * s, e.y - 11 * s, e.x + 2.2f * s, e.y + 4 * s), 1.2f * s, 1.2f * s, ink.fill)        // the blade
        ink.fill.color = Color.rgb(28, 32, 40); c.drawRoundRect(RectF(e.x - 7 * s, e.y + 2 * s, e.x + 7 * s, e.y + 12 * s), 3 * s, 3 * s, ink.fill)  // the head
        ink.fill.color = if (on) Color.rgb(64, 214, 140) else Color.rgb(255, 90, 78); c.drawCircle(e.x, e.y + 7 * s, 1.6f * s, ink.fill)
        c.restoreToCount(sv)
        if (kt >= 0f) postInvalidateOnAnimation()
    }
    /** the dashboard's warning symbols, small and line-drawn */
    private fun lampIcon(kind: String, x: Float, y: Float, col: Int) {
        val c = ink.c; val u = s
        ink.stroke.color = col; ink.stroke.strokeWidth = 1.4f * u; ink.fill.color = col; ink.fill.style = Paint.Style.FILL
        when (kind) {
            "oil" -> {   // the oil can with its drop
                tmpPath.reset(); tmpPath.moveTo(x - 7 * u, y + 3 * u); tmpPath.lineTo(x + 3 * u, y + 3 * u); tmpPath.lineTo(x + 7 * u, y - 2 * u)
                tmpPath.lineTo(x + 2 * u, y - 1 * u); tmpPath.lineTo(x - 1 * u, y - 3 * u); tmpPath.lineTo(x - 7 * u, y - 3 * u); tmpPath.close(); c.drawPath(tmpPath, ink.stroke)
                c.drawCircle(x + 7.5f * u, y + 2.5f * u, 1.1f * u, ink.fill)
            }
            "temp" -> {  // the thermometer in waves
                c.drawLine(x, y - 5 * u, x, y + 2 * u, ink.stroke); c.drawCircle(x, y + 3.5f * u, 2 * u, ink.fill)
                c.drawLine(x + 2 * u, y - 3 * u, x + 4 * u, y - 3 * u, ink.stroke); c.drawLine(x + 2 * u, y - 0.5f * u, x + 4 * u, y - 0.5f * u, ink.stroke)
            }
            "batt" -> {  // the battery with + and -
                c.drawRect(x - 7 * u, y - 4 * u, x + 7 * u, y + 4.5f * u, ink.stroke)
                c.drawLine(x - 4 * u, y - 5.5f * u, x - 4 * u, y - 4 * u, ink.stroke); c.drawLine(x + 4 * u, y - 5.5f * u, x + 4 * u, y - 4 * u, ink.stroke)
                c.drawLine(x - 5 * u, y, x - 2 * u, y, ink.stroke); c.drawLine(x + 2 * u, y, x + 5 * u, y, ink.stroke); c.drawLine(x + 3.5f * u, y - 1.5f * u, x + 3.5f * u, y + 1.5f * u, ink.stroke)
            }
            else -> ink.icon("pump", x, y, col, 0.5f)
        }
    }
    private fun blendA(a: Int, b: Int, f: Float) = Color.argb((Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * f).toInt(), (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt())
    private fun drawTaxiHud() {
        if (!GameState.taxiOn) return
        val c = ink.c; val ph = GameState.taxiPhase
        // a slim chip under the place pill: a pulsing badge, what is happening, the shift's money - and a moving
        // sheen along its foot so it reads as alive; stars appear while a fare is aboard
        val t = (System.nanoTime() / 1e6 % 100000).toFloat()
        val line = when (ph) { 1 -> "In arrivo dal cliente"; 2, 3 -> "Ormeggio e salita"; 4 -> GameState.taxiDest; 5 -> "Ormeggio"; 6 -> "Scendono"; else -> "Prossima chiamata…" }
        // the job's bar sits at the very top, where the place/weather pill used to be (that is gone: the weather is a
        // small chip under the buttons, the place is on the map)
        val w = 236 * s; val r = RectF(width / 2f - w / 2, margin, width / 2f + w / 2, margin + 40 * s)
        ink.glass(r, 20 * s)
        val pulse = 0.5f + 0.5f * sin(t / 260f)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb((60 + 70 * pulse).toInt(), 255, 199, 44)
        c.drawCircle(r.left + 22 * s, r.centerY(), (17 + 3 * pulse) * s, ink.fill)
        ink.badge(r.left + 22 * s, r.centerY(), 14 * s, taxiYellow, "jobs")
        val stars = GameState.taxiStars
        val st = if (ph == 4 || ph == 5) "★".repeat(stars.toInt()) + (if (stars % 1f > 0.4f) "½" else "") else ""
        ink.label("TAXI" + (if (st.isNotEmpty()) "  $st" else ""), r.left + 46 * s, r.top + 15 * s, 8.5f, taxiYellow, spacing = 0.14f)
        val txtW = r.width() - 46 * s - 78 * s
        var fs = 12f; while (fs > 9f && ink.width(line.uppercase(), fs, Theme.black) > txtW) fs -= 0.5f
        ink.label(line.uppercase().take(24), r.left + 46 * s, r.top + 31 * s, fs, Theme.TEXT, face = Theme.black)
        ink.coin(r.right - 62 * s, r.centerY(), 8.5f * s)
        ink.label(String.format("%.2f", GameState.taxiEarned).replace('.', ','), r.right - 14 * s, r.centerY() + 5 * s, 12.5f, Theme.YELLOW, Paint.Align.RIGHT, Theme.black)
        // the sheen: a short bright bar sliding along the foot of the chip
        val sx = r.left + 24 * s + ((t / 1400f) % 1f) * (r.width() - 48 * s)
        ink.fill.color = Color.argb(150, 255, 214, 90)
        c.drawRoundRect(RectF(sx - 14 * s, r.bottom - 5 * s, sx + 14 * s, r.bottom - 3 * s), 1 * s, 1 * s, ink.fill)
        // the button, or what is missing for it
        if (ph == 1 || ph == 4) {
            if (GameState.moorCan) {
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
                ink.label(GameState.moorHint.uppercase(), width / 2f, height - margin - 30 * s, 12f, Theme.TEXT, Paint.Align.CENTER, spacing = 0.06f)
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
                    val tx = width / 2f + 236 * s / 2 - 62 * s; val ty = margin + 20 * s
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
    private fun hit(p: PointF, x: Float, y: Float) = hypot(x - p.x, y - p.y) < 26 * s

    // ---------------------------------------------------------------- input
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (Controls.screen != Screen.NONE || com.blazebaal.venice.core.Dealer.scripted() || com.blazebaal.venice.core.Workshop.scripted() || com.blazebaal.venice.core.Fuel.Stop.scripted()) { release(-2); return false }
        val idx = e.actionIndex
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val id = e.getPointerId(idx); val x = e.getX(idx); val y = e.getY(idx)
                val lr = leverRect()
                when {
                    RectF(lr.left - 10 * s, lr.top - 20 * s, lr.right + 8 * s, lr.bottom + 30 * s).contains(x, y) -> {
                        val now = System.currentTimeMillis()
                        if (now - lastLeverTap < 300) { Controls.lever = 0f; haptic() } else { leverId = id; setLever(y) }   // double tap: neutral
                        lastLeverTap = now
                    }
                    Settings.steerMode == 2 && hypot(x - wheelCx(), y - wheelCy()) < wheelR() * 1.15f -> { wheelId = id; wheelLast = atan2(y - wheelCy(), x - wheelCx()) }
                    Settings.steerMode == 0 && padRect().contains(x, y) -> { padId = id; setPad(x) }
                    Settings.steerMode == 1 && leftArrow().contains(x, y) -> { leftId = id; Controls.leftHeld = true }
                    Settings.steerMode == 1 && rightArrow().contains(x, y) -> { rightId = id; Controls.rightHeld = true }
                    fuelPillText().isNotEmpty() && fuelPill().contains(x, y) -> { if (GameState.fuelOffer.isNotEmpty()) Controls.fuelDock = true else Controls.fuelTow = true; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    (GameState.fuelCans > 0) && hit(canBtn(), x, y) -> { Controls.fuelPour = true; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    GameState.taxiOn && GameState.moorCan && (GameState.taxiPhase == 1 || GameState.taxiPhase == 4) && moorRect().contains(x, y) -> { GameState.moorRequest = true; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    mapRect().contains(x, y) -> { Controls.screen = Screen.MAP; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    hit(pauseBtn(), x, y) -> { Controls.screen = Screen.PAUSE; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    hit(jobsBtn(), x, y) -> { Controls.screen = Screen.JOBS; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    hit(camBtn(), x, y) -> { Controls.cameraMode = (Controls.cameraMode + 1) % 3; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    hit(engineBtn(), x, y) -> { if (GameState.keyT < 0f) { Controls.keyRequest = true; haptic() } }
                    Controls.hasJack && hit(jackUp(), x, y) -> { jackId = id; jackDir = 1; jackHoldStart = System.currentTimeMillis(); jackAcc = 0f; stepJack(1); haptic() }
                    Controls.hasJack && hit(jackDown(), x, y) -> { jackId = id; jackDir = -1; jackHoldStart = System.currentTimeMillis(); jackAcc = 0f; stepJack(-1); haptic() }
                    Controls.hasLights && hit(lightsBtn(), x, y) -> { Controls.lightsOn = !Controls.lightsOn; haptic(); com.blazebaal.venice.audio.Audio.ui() }
                    hit(trimUp(), x, y) -> { trimId = id; trimDir = 1; trimHoldStart = System.currentTimeMillis(); trimAcc = 0f; stepTrim(1); haptic() }
                    hit(trimDown(), x, y) -> { trimId = id; trimDir = -1; trimHoldStart = System.currentTimeMillis(); trimAcc = 0f; stepTrim(-1); haptic() }
                    camId < 0 -> { camId = id; camLx = x; camLy = y; Controls.camHeld = true }
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) {
                val id = e.getPointerId(i); val x = e.getX(i); val y = e.getY(i)
                when (id) {
                    leverId -> setLever(y)
                    padId -> setPad(x)
                    wheelId -> turnWheel(x, y)
                    camId -> {
                        Controls.camYawDelta += -(x - camLx) * 0.006f
                        Controls.camPitchDelta += (y - camLy) * 0.004f
                        camLx = x; camLy = y
                    }
                    leftId -> if (!leftArrow().contains(x, y)) { leftId = -1; Controls.leftHeld = false }
                    rightId -> if (!rightArrow().contains(x, y)) { rightId = -1; Controls.rightHeld = false }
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
        if (id == leftId || id == -2) { leftId = -1; Controls.leftHeld = false }
        if (id == rightId || id == -2) { rightId = -1; Controls.rightHeld = false }
        if (id == leverId || id == -2) leverId = -1
        if (id == camId || id == -2) { camId = -1; Controls.camHeld = false }
        if (id == padId || id == -2) { padId = -1; Controls.steerAnalog = Float.NaN }
        if (id == wheelId || id == -2) { wheelId = -1; Controls.steerAnalog = Float.NaN; invalidate() }
        if (id == trimId || id == -2) { trimId = -1; trimDir = 0 }
        if (id == jackId || id == -2) { jackId = -1; jackDir = 0 }
    }

    // ---------------------------------------------------------------- drawing
    private var hudBlurred = false
    /** the HUD fades back in (throttle, wheel, map) after a cutscene or a page, never pops on in one frame */
    private var hudHiddenWas = false; private var hudShownAt = 0L
    override fun onDraw(canvas: Canvas) {
        val hidden = Controls.screen == Screen.MENU || Controls.screen == Screen.CHARACTER || Controls.screen == Screen.DEALER || Controls.screen == Screen.WORKSHOP || Controls.screen == Screen.FUEL || com.blazebaal.venice.core.Fuel.Stop.scripted() || com.blazebaal.venice.core.Dealer.scripted() || com.blazebaal.venice.core.Workshop.scripted()
        if (hidden) { hudHiddenWas = true; return }
        val now = android.os.SystemClock.uptimeMillis()
        if (hudHiddenWas) { hudHiddenWas = false; hudShownAt = now }
        val f = ((now - hudShownAt) / 650f).coerceIn(0f, 1f)
        if (f >= 1f) { drawHud(canvas); return }
        val e = f * f * (3f - 2f * f)
        val layer = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * e).toInt())
        try { drawHud(canvas) } finally { canvas.restoreToCount(layer) }
        postInvalidateOnAnimation()
    }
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
        // the wreck: no HUD at all, only WASTED over the red slow motion
        if (GameState.wrecked) { drawWasted(); ink.dp = base; return }
        val profile = com.blazebaal.venice.Bench.perf
        val startUi = if (profile) System.nanoTime() else 0L
        drawSpeedStreaks()
        drawSpeedo()
        if (Settings.damage) drawHull()
        drawFuel()
        val startMap = if (profile) System.nanoTime() else 0L
        drawMinimap()
        val mapNs = if (profile) System.nanoTime()-startMap else 0L
        drawTags()
        drawTopRight()
        drawRightColumn()
        when (Settings.steerMode) { 0 -> drawPad(); 1 -> drawArrows(); else -> drawWheel() }
        if (GameState.hasWaypoint()) drawWaypointArrow()
        drawEvents()
        if (Settings.showFps) ink.label("${GameState.fps.roundToInt()}/${com.blazebaal.venice.Thermal.fps()} FPS${when { com.blazebaal.venice.Thermal.step > 0 -> " · calore"; com.blazebaal.venice.Bench.testTarget == 0 && com.blazebaal.venice.Thermal.loadStep > 0 -> " · carico"; else -> "" }} · ${(GameState.renderScale * 100).roundToInt()}% · ${GameState.tilesLoaded} chunk", margin + 2 * s, belowDash() + (if (Settings.damage) 48 * s else 10 * s), 10f, Theme.TEXT_DIM, face = Theme.condensed)
        if (GameState.loading) drawLoading()
        if (profile) com.blazebaal.venice.Bench.hud(System.nanoTime()-startUi,mapNs)
        ink.dp = base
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
        val left = margin; val top = belowDash()
        val w = 96 * s; val h = 36 * s
        ink.glass(RectF(left, top, left + w, top + h), 10 * s)
        ink.label("DANNI", left + 10 * s, top + 13 * s, 9f, if (n >= 4) Color.rgb(255, 120, 110) else Theme.TEXT_DIM, spacing = 0.18f)
        ink.label("$n/5", left + w - 10 * s, top + 13 * s, 9f, Theme.TEXT_FAINT, Paint.Align.RIGHT)
        val rr = 4.6f * s; val gap = 16.5f * s
        val y = top + 25 * s
        for (k in 0 until 5) {
            val x = left + w / 2 + (k - 2) * gap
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
    private fun blend(a: Int, b: Int, f: Float) = Color.rgb((Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(), (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt())

    private var speedNeedle = 0f; private var speedNeedleV = 0f
    private fun drawSpeedo() {
        val c = ink.c
        val ctr = speedoC(); val r = 48 * s
        val now = System.nanoTime() / 1e9f
        val kmh = GameState.speedKmh
        val top = max(60f, GameState.topKmh)
        // the dial's scale: round tens above the boat's top speed (a topetta's dial isn't a race boat's)
        val maxKmh = max(60f, ceil((top * 1.12f) / 20f) * 20f)
        val redFrom = top * 0.85f
        // the needle: sprung, a little overshoot, a shiver near the top
        speedNeedleV += ((kmh - speedNeedle) * 70f - speedNeedleV * 11f) * 0.016f; speedNeedle += speedNeedleV * 0.016f
        val hot = ((kmh - redFrom) / max(1f, top - redFrom)).coerceIn(0f, 1f)
        val shake = if (hot > 0f) sin(now * 53f) * 0.6f * hot else 0f
        ink.glassCircle(ctr.x, ctr.y, r, if (hot > 0.5f) blendA(Theme.GLASS, Color.argb(220, 90, 14, 10), (hot - 0.5f) * 0.6f) else Theme.GLASS)
        val a0 = 135f; val sweep = 270f
        // the red band on the rim: the last 15 % of this boat's top speed
        ink.rect.set(ctr.x - r + 5 * s, ctr.y - r + 5 * s, ctr.x + r - 5 * s, ctr.y + r - 5 * s)
        ink.stroke.strokeCap = Paint.Cap.BUTT
        ink.stroke.strokeWidth = 3.5f * s; ink.stroke.color = Color.argb(50, 255, 255, 255); c.drawArc(ink.rect, a0, sweep * redFrom / maxKmh, false, ink.stroke)
        ink.stroke.color = Color.argb((150 + 100 * hot * (0.5f + 0.5f * sin(now * 12f))).toInt(), 255, 60, 50)
        c.drawArc(ink.rect, a0 + sweep * redFrom / maxKmh, sweep * (1f - redFrom / maxKmh), false, ink.stroke)
        // the speed arc inside it: cyan -> yellow -> red with a glow
        val f = (kmh / maxKmh).coerceIn(0f, 1f)
        ink.rect.inset(6 * s, 6 * s)
        val sc = when { kmh >= redFrom -> Theme.RED; kmh >= top * 0.6f -> Theme.YELLOW; else -> Theme.ACCENT }
        ink.stroke.strokeWidth = 7 * s; ink.stroke.color = Color.argb(55, Color.red(sc), Color.green(sc), Color.blue(sc)); c.drawArc(ink.rect, a0, sweep * f, false, ink.stroke)
        ink.stroke.strokeWidth = 3 * s
        ink.stroke.shader = android.graphics.SweepGradient(ctr.x, ctr.y, intArrayOf(Theme.ACCENT, Theme.ACCENT, Theme.YELLOW, Theme.RED, Theme.ACCENT), floatArrayOf(0f, 0.375f, 0.375f + 0.75f * 0.6f, 0.375f + 0.75f * 0.85f, 1f))
        c.drawArc(ink.rect, a0, sweep * f, false, ink.stroke); ink.stroke.shader = null
        ink.stroke.strokeCap = Paint.Cap.ROUND
        // ticks every 10, numbers every 20 or 40
        val stepN = if (maxKmh > 160f) 40 else 20
        ink.stroke.strokeWidth = 1.1f * s
        var v = 0
        while (v <= maxKmh.toInt()) {
            val a = Math.toRadians((a0 + sweep * v / maxKmh).toDouble())
            val major = v % stepN == 0
            val r1 = r - 14 * s; val r2 = r - (if (major) 20 else 17) * s
            ink.stroke.color = if (v >= redFrom) Color.argb(220, 255, 110, 100) else if (major) Theme.TEXT else Theme.TEXT_FAINT
            c.drawLine(ctr.x + cos(a).toFloat() * r1, ctr.y + sin(a).toFloat() * r1, ctr.x + cos(a).toFloat() * r2, ctr.y + sin(a).toFloat() * r2, ink.stroke)
            if (major && v > 0 && v < maxKmh.toInt()) {
                val rt = r - 27 * s
                ink.label("${Settings.speed(v.toFloat()).roundToInt()}", ctr.x + cos(a).toFloat() * rt, ctr.y + sin(a).toFloat() * rt + 3 * s, 7f, Theme.TEXT_FAINT, Paint.Align.CENTER)
            }
            v += 10
        }
        // the needle
        val na = Math.toRadians((a0 + sweep * ((speedNeedle + shake) / maxKmh).coerceIn(0f, 1.02f)).toDouble()).toFloat()
        ink.stroke.strokeWidth = 2.6f * s; ink.stroke.color = if (hot > 0f) Theme.RED else Color.rgb(255, 120, 60)
        c.drawLine(ctr.x - cos(na) * 6 * s, ctr.y - sin(na) * 6 * s, ctr.x + cos(na) * (r - 11 * s), ctr.y + sin(na) * (r - 11 * s), ink.stroke)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.rgb(30, 44, 62); c.drawCircle(ctr.x, ctr.y, 5 * s, ink.fill)
        // the digits under the hub
        ink.label("${Settings.speed(kmh).roundToInt()}", ctr.x, ctr.y + 24 * s, 17f, if (hot > 0f) Theme.RED else Theme.TEXT, Paint.Align.CENTER, Theme.black)
        ink.label(Settings.speedLabel(), ctr.x, ctr.y + 35 * s, 7.5f, Theme.TEXT_DIM, Paint.Align.CENTER, spacing = 0.15f)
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
        // the boat workshops: an orange wrench badge at the door (only those in view)
        for (st in com.blazebaal.venice.core.Workshop.SITES) {
            val q = MapLayer.toScreen(st.beaconX, st.beaconY, GameState.x, GameState.y, pxPerM, rot)
            if (abs(q.x) > r.width() * 0.5f || abs(q.y) > r.height() * 0.5f) continue
            ink.ringBadge(q.x, q.y, 7 * s, Theme.C_ORANGE, "garage")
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
            ink.stroke.color = Theme.INK; ink.stroke.strokeWidth = 1.2f * s; c.drawCircle(q.x, q.y, 7f * s, ink.stroke)
            ink.label(p.name.take(1).uppercase(), q.x, q.y + 3f * s, 8f, Theme.INK, Paint.Align.CENTER, Theme.black)
        }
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
        val nx = (cx + cos(na) * 48 * s).coerceIn(r.left + 10 * s, r.right - 10 * s); val ny = (cy + sin(na) * 48 * s).coerceIn(r.top + 10 * s, r.bottom - 10 * s)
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
    private fun drawTags() {
        val tags = GameState.tags
        if (tags.isEmpty()) return
        for (t in tags) {
            val a = (1f - (t.dist - 300f) / 600f).coerceIn(0.35f, 1f)
            val x = t.x * width; val y = t.y * height
            val dist = if (t.dist < 1000f) "${t.dist.roundToInt()} m" else String.format("%.1f km", t.dist / 1000f)
            val nw = ink.width(t.name, 11f); val dw = ink.width(dist, 9f)
            val r = RectF(x - (nw + dw) / 2 - 14 * s, y - 24 * s, x + (nw + dw) / 2 + 14 * s, y)
            ink.glass(r, 9 * s, Color.argb((150 * a).toInt(), 10, 14, 20))
            ink.label(t.name, r.left + 9 * s, r.top + 16 * s, 11f, Color.argb((255 * a).toInt(), 255, 255, 255), face = Theme.condensedBold)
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
    private fun drawOnlineChip(right: Float, top: Float, bottom: Float) {
        val O = com.blazebaal.venice.core.net.Online
        if (!Settings.online || O.room.isEmpty()) return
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

    private fun drawTopRight() {
        for ((p, ic) in listOf(pauseBtn() to "pause", camBtn() to "camera", jobsBtn() to "jobs")) { ink.glassCircle(p.x, p.y, 22 * s); ink.icon(ic, p.x, p.y) }
        // the weather, small, under the buttons: its icon and the temperature (the ride's result card takes the place
        // while it shows)
        if (GameState.taxiResult.isNotEmpty() && System.currentTimeMillis() - GameState.taxiResultAt < 7000L) return
        // one row under the buttons, right to left: the weather, the bank account (all the money you have, counting
        // up to a new total when a fare is paid), and the online room's players
        val txt = "${Weather.temperature.roundToInt()}°"
        val w = ink.width(txt, 13f, Theme.black) + 44 * s
        val r = RectF(width - margin - w, margin + 54 * s, width - margin, margin + 82 * s)
        ink.glass(r, 14 * s)
        ink.weatherIcon(Weather.icon(), r.left + 17 * s, r.centerY(), Theme.TEXT, 0.72f)
        ink.label(txt, r.left + 31 * s, r.centerY() + 5 * s, 13f, Theme.TEXT, face = Theme.black)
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
        drawOnlineChip(wr.left - 8 * s, wr.top, wr.bottom)
    }
    private var shownCents = -1f

    /** Floating arrow under the top-centre pill pointing where to steer for the waypoint (relative to the boat). */
    private var arrowRot = Float.NaN
    private fun drawWaypointArrow() {
        // along the navigator's route when there is one (it points where to steer now), straight at the pin otherwise
        val tx = if (GameState.route != null && !GameState.aimX.isNaN()) GameState.aimX else GameState.wpX
        val ty = if (GameState.route != null && !GameState.aimY.isNaN()) GameState.aimY else GameState.wpY
        val bearing = atan2(ty - GameState.y, tx - GameState.x)
        var rel = Math.toDegrees((GameState.heading - bearing).toDouble()).toFloat()
        while (rel > 180f) rel -= 360f; while (rel < -180f) rel += 360f
        // smooth the rotation so it doesn't twitch with every wave
        if (arrowRot.isNaN()) arrowRot = rel
        var d = rel - arrowRot; while (d > 180f) d -= 360f; while (d < -180f) d += 360f
        arrowRot += d * 0.25f
        val cx = width / 2f; val cy = margin + (if (GameState.taxiOn) 78 else 30) * s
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

    /** Event texts: big coloured words that fade + slide in, hold, and fade out. No boxes. */
    private fun drawEvents() {
        drawTaxiHud()
        val now = System.currentTimeMillis()
        val (cur, out, outT0) = Events.snapshot(now)
        if (cur == null && out == null) return
        // under the navigator's arrow and its distance, never on them
        val y = if (GameState.hasWaypoint()) margin + (if (GameState.taxiOn) 150 else 104) * s else margin + (if (GameState.taxiOn) 84 else 60) * s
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

    private val emoji = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val lines2 = ArrayList<String>(2)
    private fun eventText(e: Events.E, y: Float, scale: Float, a: Float) {
        if (a <= 0.01f) return
        val c = ink.c
        c.save(); c.scale(scale, scale, width / 2f, y - 5 * s)
        if (e.speech) {
            // a passenger speaking: exactly the boat's event words (heavy, stretched, the same pop), in white and in
            // capitals, wrapped to two lines when long, with the speech emoji beside the first line
            val txt = e.text.uppercase()
            val maxW = width * 0.62f / 1.18f
            val sz0 = 13.6f; var sz = sz0
            lines2.clear()
            if (ink.width(txt, sz, Theme.black, 0.06f) <= maxW) lines2.add(txt)
            else {
                val words = txt.split(' ')
                var best = 1; var bd = Float.MAX_VALUE
                for (i in 1 until words.size) { val l = ink.width(words.take(i).joinToString(" "), sz, Theme.black, 0.06f); val r = ink.width(words.drop(i).joinToString(" "), sz, Theme.black, 0.06f); if (abs(l - r) < bd) { bd = abs(l - r); best = i } }
                lines2.add(words.take(best).joinToString(" ")); lines2.add(words.drop(best).joinToString(" "))
            }
            while (sz > 10f && lines2.any { ink.width(it, sz, Theme.black, 0.06f) > maxW }) sz -= 0.5f
            val lh = sz * 1.25f * s
            val w0 = ink.width(lines2[0], sz, Theme.black, 0.06f) * 1.18f
            ink.text.textScaleX = 1.18f
            ink.text.setShadowLayer(6 * s, 0f, 2 * s, Color.argb((a * 190).toInt(), 0, 0, 0))
            for ((i, l) in lines2.withIndex()) ink.label(l, width / 2f, y + i * lh, sz, Color.argb((a * 255).toInt(), 255, 255, 255), Paint.Align.CENTER, Theme.black, 0.06f)
            ink.text.clearShadowLayer(); ink.text.textScaleX = 1f
            emoji.textSize = sz * 1.35f * s; emoji.alpha = (a * 255).toInt()
            c.drawText("\uD83D\uDCAC", width / 2f - w0 / 2 - 14 * s, y + 1 * s, emoji)
            c.restore(); return
        }
        ink.text.textScaleX = 1.18f                     // stretched a little horizontally
        ink.text.setShadowLayer(6 * s, 0f, 2 * s, Color.argb((a * 190).toInt(), 0, 0, 0))
        ink.label(e.text, width / 2f, y, 13.6f, Color.argb((a * 255).toInt(), Color.red(e.color), Color.green(e.color), Color.blue(e.color)), Paint.Align.CENTER, Theme.black, 0.06f)
        ink.text.clearShadowLayer(); ink.text.textScaleX = 1f
        c.restore()
    }

    private fun dist(d: Float) = if (d < 1000f) "${d.roundToInt()} m" else String.format("%.1f km", d / 1000f).replace('.', ',')

    private fun drawRightColumn() {
        // engine
        val e = engineBtn(); drawKey(e)
        // trim: + / - and a gauge showing the motor angle and the boat's attitude between them
        val up = trimUp(); val dn = trimDown()
        ink.glassCircle(up.x, up.y, 20 * s); ink.icon("plus", up.x, up.y)
        ink.glassCircle(dn.x, dn.y, 20 * s); ink.icon("minus", dn.x, dn.y)
        // value between the buttons + a small bar: green band = best top speed, red = porpoising
        val mid = (up.y + dn.y) / 2
        val tp = Controls.trimPct
        ink.label("TRIM", e.x, mid - 12 * s, 8.5f, Theme.TEXT_DIM, Paint.Align.CENTER, spacing = 0.12f)
        ink.label("$tp", e.x, mid + 8 * s, 17f, if (tp >= 85) Theme.RED else if (tp >= 60) Theme.YELLOW else Theme.TEXT, Paint.Align.CENTER, Theme.black)
        val bar = RectF(e.x - 17 * s, mid + 15 * s, e.x + 17 * s, mid + 19 * s)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(60, 255, 255, 255); c.drawRoundRect(bar, 2 * s, 2 * s, ink.fill)
        // green = top speed (40-60), yellow = the tall column of water (60-80), red = porpoising (85-100)
        ink.fill.color = Color.argb(150, 46, 196, 112); c.drawRect(bar.left + bar.width() * 0.40f, bar.top, bar.left + bar.width() * 0.60f, bar.bottom, ink.fill)
        ink.fill.color = Color.argb(150, 255, 196, 40); c.drawRect(bar.left + bar.width() * 0.60f, bar.top, bar.left + bar.width() * 0.80f, bar.bottom, ink.fill)
        ink.fill.color = Color.argb(150, 255, 90, 78); c.drawRect(bar.left + bar.width() * 0.85f, bar.top, bar.right, bar.bottom, ink.fill)
        ink.fill.color = Theme.TEXT; val kx = bar.left + bar.width() * tp / 100f; c.drawRect(kx - 1.5f * s, bar.top - 3 * s, kx + 1.5f * s, bar.bottom + 3 * s, ink.fill)

        // the lights' switch
        if (Controls.hasLights) {
            val l = lightsBtn(); ink.glassCircle(l.x, l.y, 20 * s)
            ink.icon("bulb", l.x, l.y, if (Controls.lightsOn) Theme.YELLOW else Theme.TEXT_DIM)
        }
        // the power lift: an arrow up, an arrow down, the % between them, and a warning when the prop is ventilating
        if (Controls.hasJack) {
            val ju = jackUp(); val jd = jackDown()
            ink.glassCircle(ju.x, ju.y, 20 * s); ink.glassCircle(jd.x, jd.y, 20 * s)
            fun arrow(cx: Float, cy: Float, up: Boolean) {
                val p = android.graphics.Path(); val k = if (up) -1f else 1f
                p.moveTo(cx - 8 * s, cy - 3 * s * k); p.lineTo(cx, cy + 5 * s * k); p.lineTo(cx + 8 * s, cy - 3 * s * k)
                ink.stroke.color = Theme.TEXT; ink.stroke.strokeWidth = 3 * s; ink.stroke.strokeCap = Paint.Cap.ROUND; ink.stroke.strokeJoin = Paint.Join.ROUND
                c.drawPath(p, ink.stroke)
            }
            arrow(ju.x, ju.y, true); arrow(jd.x, jd.y, false)
            val jm = (ju.y + jd.y) / 2; val jp = Controls.jackPct
            val vent = GameState.propVent
            ink.label("LIFT", ju.x, jm - 12 * s, 8.5f, Theme.TEXT_DIM, Paint.Align.CENTER, spacing = 0.12f)
            ink.label("$jp", ju.x, jm + 8 * s, 17f, if (vent > 0.6f) Theme.RED else if (vent > 0.05f) Theme.YELLOW else Theme.TEXT, Paint.Align.CENTER, Theme.black)
            if (vent > 0.05f) ink.label(if (vent > 0.9f) "ELICA FUORI" else "VENTILA", ju.x, jm + 24 * s, 7.5f, if (vent > 0.6f) Theme.RED else Theme.YELLOW, Paint.Align.CENTER, Theme.condensedBold, 0.08f)
        }

        // throttle lever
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
        ink.label("N", r.right - 9 * s, yNeutral + 4 * s, 9f, Theme.TEXT_DIM, Paint.Align.RIGHT)
        ink.label("R", r.left + 9 * s, inner.bottom - 2 * s, 9f, Theme.RED)
        val v = Controls.lever
        val hy = if (v >= 0) yNeutral - (yNeutral - inner.top) * v else yNeutral + (inner.bottom - yNeutral) * (-v / 0.6f)
        ink.stroke.color = if (v >= 0) Theme.YELLOW else Theme.RED; ink.stroke.strokeWidth = 5 * s
        c.drawLine(trackX, yNeutral, trackX, hy, ink.stroke)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.TEXT
        ink.rect.set(r.left + 6 * s, hy - 10 * s, r.right - 6 * s, hy + 10 * s); c.drawRoundRect(ink.rect, 6 * s, 6 * s, ink.fill)
        ink.fill.color = Theme.INK; for (k in -1..1) c.drawRect(r.left + 14 * s, hy + k * 4 * s - 0.6f * s, r.right - 14 * s, hy + k * 4 * s + 0.6f * s, ink.fill)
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
