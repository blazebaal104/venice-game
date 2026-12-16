// Tiny immediate-mode widget kit on Canvas for the menus: every frame the page draws its widgets and a widget
// reports whether it was tapped / changed. Handles taps vs. drags (scrolling lists) and slider dragging.
package com.blazebaal.venice.ui

import android.graphics.*
import android.view.MotionEvent
import kotlin.math.*

class Gui(val ink: Ink) {
    private val dp get() = ink.dp
    // pointer state
    var downX = -1f; var downY = -1f; var curX = -1f; var curY = -1f
    var pressed = false; private var dragging = false
    /** gesture direction, decided once the finger has moved past the slop: 0 undecided, 1 vertical (scroll), 2 horizontal */
    private var axis = 0
    // fling: the list keeps gliding after a quick swipe and slows down
    private var flingV = 0f; private var lastMoveNs = 0L; private var lastFrameNs = 0L
    private var tapX = -1f; private var tapY = -1f
    var scrollDy = 0f
    private var activeSlider: String? = null
    var onFeedback: (() -> Unit)? = null
    /** where the last gesture started: a list only scrolls if the finger went down on it */
    private var ownX = -1f; private var ownY = -1f

    fun touch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { ownX = e.x; ownY = e.y; downX = e.x; downY = e.y; curX = e.x; curY = e.y; pressed = true; dragging = false; activeSlider = null; axis = 0; flingV = 0f; lastMoveNs = System.nanoTime() }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && hypot(e.x - downX, e.y - downY) > 9 * dp) {
                    dragging = true
                    // the first clear direction wins: up/down always scrolls, even starting on a slider
                    axis = if (abs(e.x - downX) > abs(e.y - downY) * 1.2f) 2 else 1
                }
                if (dragging && axis == 1) {
                    val dy = e.y - curY; scrollDy += dy
                    val now = System.nanoTime(); val dt = max(1L, now - lastMoveNs) / 1e9f; lastMoveNs = now
                    flingV = flingV * 0.6f + (dy / dt) * 0.4f
                }
                curX = e.x; curY = e.y
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging) { tapX = e.x; tapY = e.y; flingV = 0f }
                if (System.nanoTime() - lastMoveNs > 80_000_000L) flingV = 0f
                pressed = false; dragging = false; activeSlider = null; axis = 0
            }
            MotionEvent.ACTION_CANCEL -> { pressed = false; dragging = false; activeSlider = null; axis = 0; flingV = 0f }
        }
    }

    /** Call after drawing a frame: a tap only counts for the frame that follows it. */
    fun endFrame() { tapX = -1f; tapY = -1f }
    fun consumeScroll(): Float {
        val now = System.nanoTime(); val dt = if (lastFrameNs == 0L) 0f else ((now - lastFrameNs) / 1e9f).coerceAtMost(0.05f); lastFrameNs = now
        if (!pressed && abs(flingV) > 20f) { scrollDy += flingV * dt; flingV *= exp(-dt * 3.2f) } else if (!pressed) flingV = 0f
        val d = scrollDy; scrollDy = 0f; return d
    }
    /** like consumeScroll, but only for a gesture that started inside [area]; anything else is thrown away (the column of
     *  categories must not move the page of options next to it) */
    fun consumeScrollIn(area: RectF): Float {
        val d = consumeScroll()
        if (!area.contains(ownX, ownY)) { flingV = 0f; return 0f }
        return d
    }
    /** did the current (or last) gesture start inside [area]? (two lists on one page: each takes only its own) */
    fun startedIn(area: RectF) = area.contains(ownX, ownY)
    /** stop a glide (page changed, list hit its end) */
    fun stopFling() { flingV = 0f }
    val gliding get() = abs(flingV) > 20f

    fun tapped(r: RectF): Boolean {
        if (tapX >= 0 && r.contains(tapX, tapY)) { tapX = -1f; tapY = -1f; onFeedback?.invoke(); return true }
        return false
    }
    fun tappedAnywhere(): PointF? = if (tapX >= 0) PointF(tapX, tapY).also { tapX = -1f; tapY = -1f } else null
    private fun held(r: RectF) = pressed && !dragging && r.contains(downX, downY) && r.contains(curX, curY)

    private val sheenPath = Path()
    // ---------------------------------------------------------------- widgets
    /** Big menu button. style 0 = glass, 1 = primary (yellow), 2 = danger outline */
    fun button(r: RectF, label: String, style: Int = 0, icon: String? = null, sub: String? = null): Boolean {
        val c = ink.c; val h = held(r)
        val rad = 16 * dp
        when (style) {
            1 -> {
                // primary: taxi yellow with a light top and a deeper bottom, a thin highlight and a soft shadow under it
                ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(70, 0, 0, 0)
                c.drawRoundRect(RectF(r.left + 2 * dp, r.top + 4 * dp, r.right - 2 * dp, r.bottom + 3 * dp), rad, rad, ink.fill)
                ink.fill.alpha = 255; ink.fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, if (h) Color.rgb(240, 190, 50) else Color.rgb(255, 219, 92), if (h) Color.rgb(214, 150, 14) else Color.rgb(247, 178, 22), Shader.TileMode.CLAMP)
                c.drawRoundRect(r, rad, rad, ink.fill); ink.fill.shader = null
                ink.stroke.color = Color.argb(150, 255, 244, 190); ink.stroke.strokeWidth = 1f * dp; c.drawLine(r.left + rad, r.top + 1.5f * dp, r.right - rad, r.top + 1.5f * dp, ink.stroke)
                // a sheen sweeping across every few seconds: the button you're meant to press
                val ph = ((System.nanoTime() / 1e6 % 3200.0) / 3200.0).toFloat()
                if (ph < 0.35f) {
                    val sv = c.save(); sheenPath.reset(); sheenPath.addRoundRect(r, rad, rad, Path.Direction.CW); c.clipPath(sheenPath)
                    val sx = r.left - r.height() + (r.width() + 2 * r.height()) * (ph / 0.35f)
                    ink.fill.alpha = 255; ink.fill.shader = LinearGradient(sx - r.height() * 0.6f, 0f, sx + r.height() * 0.6f, 0f, intArrayOf(Color.argb(0, 255, 255, 255), Color.argb(110, 255, 255, 255), Color.argb(0, 255, 255, 255)), null, Shader.TileMode.CLAMP)
                    c.drawRect(r, ink.fill); ink.fill.shader = null
                    c.restoreToCount(sv)
                }
            }
            else -> ink.panel(r, rad, if (style == 2) Color.argb(150, 255, 110, 100) else if (h) Color.argb(150, 120, 200, 255) else Theme.EDGE, if (h) Theme.GLASS_HI else Theme.CARD, Theme.CARD_LO)
        }
        val fg = when (style) { 1 -> Theme.INK; 2 -> Theme.RED; else -> Theme.TEXT }
        var x = r.left + 18 * dp
        if (icon != null) { ink.icon(icon, x + 10 * dp, r.centerY(), fg); x += 32 * dp }
        var big = min(20f, r.height() / dp * 0.36f)
        // never past the button's edge: shrink long labels (IMPOSTAZIONI on a half-width button)
        while (big > 10f && ink.width(label, big * (if (sub == null) 1f else 0.9f), spacing = 0.04f) > r.right - x - 14 * dp) big -= 0.5f
        if (sub == null) ink.label(label, x, r.centerY() + big * 0.36f * dp, big, fg, spacing = 0.04f)
        else {
            ink.label(label, x, r.centerY() - 1 * dp, big * 0.9f, fg, spacing = 0.04f)
            ink.label(sub, x, r.centerY() + 15 * dp, 11f, if (style == 1) Color.argb(170, 12, 16, 24) else Theme.TEXT_DIM, face = Theme.condensed)
        }
        return tapped(r)
    }

    /** A row of a category list: a ringed round icon in the category's colour, the name and a line under it;
     *  the open one filled with lagoon cyan and a bright rim. [count] a small number badge on the right. */
    fun navItem(r: RectF, label: String, icon: String, color: Int, selected: Boolean, sub: String? = null, count: String? = null): Boolean {
        val c = ink.c; val h = held(r)
        val rad = 16 * dp
        if (selected) {
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(90, 40, 170, 230)
            c.drawRoundRect(RectF(r.left - 1 * dp, r.top - 1 * dp, r.right + 1 * dp, r.bottom + 3 * dp), rad, rad, ink.fill)
            ink.fill.alpha = 255; ink.fill.shader = LinearGradient(r.left, r.top, r.right, r.bottom, Color.rgb(40, 150, 205), Color.rgb(18, 88, 140), Shader.TileMode.CLAMP)
            c.drawRoundRect(r, rad, rad, ink.fill); ink.fill.shader = null
            ink.stroke.color = Color.argb(230, 150, 230, 255); ink.stroke.strokeWidth = 1.6f * dp; c.drawRoundRect(r, rad, rad, ink.stroke)
        } else ink.panel(r, rad, if (h) Color.argb(140, 120, 200, 255) else Theme.EDGE, if (h) Theme.GLASS_HI else Theme.CARD, Theme.CARD_LO)
        val br = min(r.height() * 0.36f, 20 * dp)
        val bx = r.left + 10 * dp + br
        ink.ringBadge(bx, r.centerY(), br, color, icon)
        val tx = bx + br + 10 * dp
        val right = r.right - 10 * dp - (if (count != null) 30 * dp else 0f)
        var ls = if (sub != null) 14f else 15f
        while (ls > 9f && ink.width(label, ls, Theme.black) > right - tx) ls -= 0.5f
        if (sub == null) ink.label(label, tx, r.centerY() + ls * 0.36f * dp, ls, Theme.TEXT, face = Theme.black)
        else {
            ink.label(label, tx, r.centerY() - 1 * dp, ls, Theme.TEXT, face = Theme.black)
            var ss = 10f; var st: String = sub
            while (ss > 8f && ink.width(st, ss, Theme.condensedBold) > right - tx) ss -= 0.5f
            while (st.length > 4 && ink.width(st, ss, Theme.condensedBold) > right - tx) st = st.dropLast(2).trimEnd() + "…"
            ink.label(st, tx, r.centerY() + 13 * dp, ss, if (selected) Color.argb(220, 230, 245, 255) else Theme.TEXT_DIM, face = Theme.condensedBold)
        }
        if (count != null) {
            val cx = r.right - 22 * dp
            ink.fill.style = Paint.Style.FILL; ink.fill.color = Theme.YELLOW; c.drawCircle(cx, r.centerY(), 10 * dp, ink.fill)
            ink.label(count, cx, r.centerY() + 3.5f * dp, 10f, Theme.INK, Paint.Align.CENTER, Theme.black)
        }
        return tapped(r)
    }

    /** the cyan "Fine" pill that closes a page */
    fun donePill(r: RectF, label: String = "Fine"): Boolean {
        val c = ink.c; val h = held(r)
        ink.fill.style = Paint.Style.FILL
        ink.fill.alpha = 255; ink.fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, if (h) Color.rgb(60, 170, 215) else Color.rgb(102, 214, 250), if (h) Color.rgb(20, 110, 160) else Color.rgb(34, 150, 210), Shader.TileMode.CLAMP)
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, ink.fill); ink.fill.shader = null
        ink.stroke.color = Color.argb(150, 220, 248, 255); ink.stroke.strokeWidth = 1f * dp; c.drawRoundRect(r, r.height() / 2, r.height() / 2, ink.stroke)
        ink.label(label, r.centerX(), r.centerY() + r.height() * 0.17f, r.height() / dp * 0.42f, Color.WHITE, Paint.Align.CENTER, Theme.black)
        return tapped(r)
    }

    /** the money shown in the wallet: it rolls to the new amount instead of jumping */
    private var shownCents = Float.NaN; private var moneyNs = 0L
    fun rollingMoney(cents: Long): String {
        val now = System.nanoTime(); val dt = if (moneyNs == 0L) 0f else ((now - moneyNs) / 1e9f).coerceAtMost(0.1f); moneyNs = now
        if (shownCents.isNaN() || abs(shownCents - cents) < 1f) shownCents = cents.toFloat()
        else shownCents += (cents - shownCents) * (1f - exp(-dt * 6f))
        val v = shownCents.roundToLong()
        return String.format(java.util.Locale.ITALY, "%,d", v / 100) + " €"
    }
    val moneyRolling get() = !shownCents.isNaN() && abs(shownCents - com.blazebaal.venice.jobs.Jobs.cents) >= 1f

    /** A page's top bar: its title on the left, the wallet and "Fine" on the right. Returns true when Fine was tapped. */
    fun topBar(title: String, w: Float, m: Float, done: String = "Fine", wallet: Boolean = true): Boolean {
        val h = 36 * dp
        ink.text.setShadowLayer(6 * dp, 0f, 2 * dp, Color.argb(120, 0, 0, 0))
        ink.label(title, m + 4 * dp, m + h * 0.78f, 26f, Theme.TEXT, face = Theme.black)
        ink.text.clearShadowLayer()
        val fw = max(76 * dp, ink.width(done, h / dp * 0.42f, Theme.black) + 32 * dp)
        val fr = RectF(w - m - fw, m, w - m, m + h)
        if (wallet) ink.coinPill(fr.left - 10 * dp, m, h, rollingMoney(com.blazebaal.venice.jobs.Jobs.cents))
        return donePill(fr, done)
    }

    /** A square-ish tile: a big icon (or a round picture) over a short label; [badge] is a small yellow tag on top. */
    fun tile(r: RectF, label: String, icon: String, picture: android.graphics.Bitmap? = null, badge: String? = null): Boolean {
        val c = ink.c; val h = held(r)
        val rad = 14 * dp
        ink.glass(r, rad, if (h) Theme.GLASS_HI else Theme.GLASS)
        // a thin yellow line along the top edge: the menu's accent
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(if (h) 255 else 170, 255, 199, 44)
        c.drawRoundRect(RectF(r.left + rad, r.top, r.right - rad, r.top + 2.5f * dp), 1.2f * dp, 1.2f * dp, ink.fill)
        val iconY = r.top + r.height() * 0.42f
        val s = (r.height() / dp / 46f).coerceIn(0.9f, 1.5f)
        if (picture != null) {
            val rr = 15 * dp * s
            val sv = c.save()
            val clip = Path().apply { addCircle(r.centerX(), iconY, rr, Path.Direction.CW) }
            c.clipPath(clip)
            val pw = picture.width.toFloat(); val ph = picture.height.toFloat()
            val src = Rect(0, 0, picture.width, (min(pw, ph)).toInt())
            c.drawBitmap(picture, src, RectF(r.centerX() - rr, iconY - rr, r.centerX() + rr, iconY + rr), ink.bmp)
            c.restoreToCount(sv)
            ink.stroke.color = Theme.YELLOW; ink.stroke.strokeWidth = 2 * dp; c.drawCircle(r.centerX(), iconY, rr, ink.stroke)
        } else ink.icon(icon, r.centerX(), iconY, Theme.TEXT, s)
        var ls = 11.5f
        while (ls > 8f && ink.width(label, ls, Theme.condensedBold, 0.12f) > r.width() - 12 * dp) ls -= 0.5f
        ink.label(label, r.centerX(), r.bottom - 10 * dp, ls, Theme.TEXT, Paint.Align.CENTER, Theme.condensedBold, spacing = 0.12f)
        if (badge != null) {
            val bw = ink.width(badge, 8f, Theme.condensedBold, 0.12f) + 12 * dp
            val br = RectF(r.right - bw - 6 * dp, r.top + 7 * dp, r.right - 6 * dp, r.top + 23 * dp)
            ink.fill.color = Theme.YELLOW; c.drawRoundRect(br, 8 * dp, 8 * dp, ink.fill)
            ink.label(badge, br.centerX(), br.bottom - 5 * dp, 8f, Theme.INK, Paint.Align.CENTER, Theme.condensedBold, spacing = 0.12f)
        }
        return tapped(r)
    }

    fun iconButton(cx: Float, cy: Float, radius: Float, icon: String, active: Boolean = false): Boolean {
        val r = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        val h = held(r)
        ink.glassCircle(cx, cy, radius, if (h) Theme.GLASS_HI else Theme.GLASS)
        ink.icon(icon, cx, cy, if (active) Theme.YELLOW else Theme.TEXT)
        return tapped(r)
    }

    /** Row of choices; returns the selected index (changed if one was tapped). */
    fun segmented(r: RectF, options: List<String>, sel: Int): Int {
        val c = ink.c; var out = sel
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(60, 255, 255, 255)
        c.drawRoundRect(r, 9 * dp, 9 * dp, ink.fill)
        val w = r.width() / options.size
        for ((i, o) in options.withIndex()) {
            val cell = RectF(r.left + i * w + 2 * dp, r.top + 2 * dp, r.left + (i + 1) * w - 2 * dp, r.bottom - 2 * dp)
            if (i == sel) { ink.fill.color = Theme.ACCENT; c.drawRoundRect(cell, 7 * dp, 7 * dp, ink.fill) }
            var sz = 13f
            while (sz > 8.5f && ink.width(o, sz) > cell.width() - 8 * dp) sz -= 0.5f
            ink.label(o, cell.centerX(), cell.centerY() + sz * 0.35f * dp, sz, if (i == sel) Color.rgb(4, 30, 52) else Theme.TEXT, Paint.Align.CENTER)
            if (i != sel && tapped(cell)) out = i
        }
        return out
    }

    fun toggle(r: RectF, on: Boolean): Boolean {
        val c = ink.c
        val tw = 46 * dp; val th = 26 * dp
        val tr = RectF(r.right - tw, r.centerY() - th / 2, r.right, r.centerY() + th / 2)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = if (on) Theme.ACCENT else Color.argb(80, 255, 255, 255)
        c.drawRoundRect(tr, th / 2, th / 2, ink.fill)
        ink.fill.color = Color.WHITE
        c.drawCircle(if (on) tr.right - th / 2 else tr.left + th / 2, tr.centerY(), th / 2 - 4 * dp, ink.fill)
        return if (tapped(r)) !on else on
    }

    /** Horizontal slider; drag anywhere on the track. */
    fun slider(id: String, r: RectF, v: Float, min: Float, max: Float, step: Float = 0f): Float {
        val c = ink.c
        val track = RectF(r.left + 10 * dp, r.centerY() - 3 * dp, r.right - 10 * dp, r.centerY() + 3 * dp)
        var value = v
        val hit = RectF(track.left - 14 * dp, track.centerY() - 22 * dp, track.right + 14 * dp, track.centerY() + 22 * dp)
        if (pressed && activeSlider == null && axis == 2 && hit.contains(downX, downY)) activeSlider = id
        if (tapX >= 0 && hit.contains(tapX, tapY)) {
            curX = tapX; activeSlider = id
            var tt = ((curX - track.left) / track.width()).coerceIn(0f, 1f)
            value = min + (max - min) * tt
            if (step > 0f) value = (round((value - min) / step) * step + min).coerceIn(min, max)
            tapX = -1f; tapY = -1f; activeSlider = null; onFeedback?.invoke()
        }
        if (pressed && activeSlider == id) {
            var t = ((curX - track.left) / track.width()).coerceIn(0f, 1f)
            value = min + (max - min) * t
            if (step > 0f) value = (round((value - min) / step) * step + min).coerceIn(min, max)
            t = (value - min) / (max - min)
        }
        val t = ((value - min) / (max - min)).coerceIn(0f, 1f)
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(70, 255, 255, 255); c.drawRoundRect(track, 3 * dp, 3 * dp, ink.fill)
        ink.fill.color = Theme.ACCENT; c.drawRoundRect(RectF(track.left, track.top, track.left + track.width() * t, track.bottom), 3 * dp, 3 * dp, ink.fill)
        val kx = track.left + track.width() * t
        ink.fill.color = Theme.TEXT; c.drawCircle(kx, track.centerY(), 10 * dp, ink.fill)
        ink.fill.color = Theme.ACCENT; c.drawCircle(kx, track.centerY(), 4 * dp, ink.fill)
        return value
    }

    val isDraggingSlider get() = activeSlider != null

    /** "‹ value ›" picker for long option lists; returns the new index. */
    fun stepper(r: RectF, options: List<String>, sel: Int): Int {
        val c = ink.c
        ink.fill.style = Paint.Style.FILL; ink.fill.color = Color.argb(60, 255, 255, 255)
        c.drawRoundRect(r, 9 * dp, 9 * dp, ink.fill)
        val bw = r.height()
        val left = RectF(r.left, r.top, r.left + bw, r.bottom); val right = RectF(r.right - bw, r.top, r.right, r.bottom)
        ink.icon("back", left.centerX(), left.centerY(), Theme.ACCENT); ink.icon("next", right.centerX(), right.centerY(), Theme.ACCENT)
        var sz = 13.5f; val t = options[sel]
        while (sz > 9f && ink.width(t, sz) > r.width() - 2 * bw - 8 * dp) sz -= 0.5f
        ink.label(t, r.centerX(), r.centerY() + sz * 0.35f * dp, sz, Theme.TEXT, Paint.Align.CENTER)
        if (tapped(left)) return (sel + options.size - 1) % options.size
        if (tapped(right)) return (sel + 1) % options.size
        return sel
    }
}
