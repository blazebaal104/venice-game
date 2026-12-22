// GTACTV look: dark smoked-glass panels, ACTV yellow as the accent (the colour of every vaporetto stop), lagoon teal
// as the second colour, condensed bold type. Shared by the HUD and every menu so the whole game reads as one thing.
package com.blazebaal.venice.ui

import android.content.Context
import android.graphics.*
import kotlin.math.*

object Theme {
    val YELLOW = Color.rgb(255, 199, 44)
    val YELLOW_DIM = Color.argb(120, 255, 199, 44)
    val TEAL = Color.rgb(46, 196, 182)
    val RED = Color.rgb(255, 90, 78)
    val INK = Color.rgb(12, 16, 24)
    // night-lagoon navy: every panel of the game (HUD a little more see-through than the menus)
    val GLASS = Color.argb(206, 13, 31, 56)
    val GLASS_HI = Color.argb(232, 26, 56, 92)
    val EDGE = Color.argb(70, 120, 196, 255)
    val TEXT = Color.rgb(242, 246, 250)
    val TEXT_DIM = Color.argb(178, 214, 228, 244)
    val TEXT_FAINT = Color.argb(105, 214, 228, 244)
    /** selection and secondary actions: lagoon cyan (the yellow stays for money, the taxi and the big "play" buttons) */
    val ACCENT = Color.rgb(70, 200, 240)
    val ACCENT_DK = Color.rgb(22, 116, 176)
    /** the menus' backdrop and card colours */
    val NAVY_TOP = Color.rgb(14, 38, 68); val NAVY_BOT = Color.rgb(6, 17, 34)
    val CARD = Color.rgb(16, 40, 70); val CARD_LO = Color.rgb(10, 27, 50)
    // one colour per kind of thing, the same on every page (category badges, banners)
    val C_BLUE = Color.rgb(58, 140, 235); val C_ORANGE = Color.rgb(240, 128, 40); val C_PURPLE = Color.rgb(138, 96, 232)
    val C_GREEN = Color.rgb(48, 178, 118); val C_TEAL = Color.rgb(30, 172, 188); val C_RED = Color.rgb(232, 72, 84)
    val C_GOLD = Color.rgb(240, 176, 28); val C_PINK = Color.rgb(226, 74, 128); val C_GREY = Color.rgb(112, 128, 154)

    val condensedBold: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    val condensed: Typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
    val black: Typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
}

/** Paints + drawing helpers bound to a canvas and a dp scale. */
class Ink(ctx: Context) {
    var dp = ctx.resources.displayMetrics.density
    val baseDp = dp
    lateinit var c: Canvas
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Theme.TEXT; typeface = Theme.condensedBold }
    val bmp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val path = Path(); val rect = RectF()

    // the glass panels' gradients, kept: a new LinearGradient for every panel 30 times a second was a steady stream of
    // garbage (and a shader to set up each time) on the UI thread - the GC pauses showed on old phones
    private val gradients = HashMap<Long, LinearGradient>()
    private fun gradient(top: Float, bottom: Float, hi: Int, lo: Int): LinearGradient {
        val k = ((top.toInt().toLong() and 0xffff) shl 48) or ((bottom.toInt().toLong() and 0xffff) shl 32) or ((hi.toLong() * 31 + lo.toLong()) and 0xffffffffL)
        gradients[k]?.let { return it }
        if (gradients.size > 256) gradients.clear()
        return LinearGradient(0f, top, 0f, bottom, hi, lo, Shader.TileMode.CLAMP).also { gradients[k] = it }
    }
    fun glass(r: RectF, radius: Float = 14 * dp, color: Int = Theme.GLASS) {
        // smoked glass with a depth to it: a little lighter at the top, deeper at the bottom, a fine bright rim above
        val a = Color.alpha(color)
        val hi = Color.argb(a, min(255, Color.red(color) + 14), min(255, Color.green(color) + 18), min(255, Color.blue(color) + 28))
        val lo = Color.argb(min(255, a + 14), max(0, Color.red(color) - 4), max(0, Color.green(color) - 6), max(0, Color.blue(color) - 8))
        fill.style = Paint.Style.FILL
        fill.alpha = 255; fill.shader = gradient(r.top, r.bottom, hi, lo)
        c.drawRoundRect(r, radius, radius, fill); fill.shader = null
        stroke.color = Theme.EDGE; stroke.strokeWidth = 1f * dp; c.drawRoundRect(r, radius, radius, stroke)
        if (r.height() > 24 * dp) {
            stroke.color = Color.argb(46, 255, 255, 255); stroke.strokeWidth = 1f * dp
            c.drawLine(r.left + radius * 0.8f, r.top + 1.5f * dp, r.right - radius * 0.8f, r.top + 1.5f * dp, stroke)
        }
    }
    /** a coin: gold, with a rim and the euro sign - the game's money everywhere */
    fun coin(cx: Float, cy: Float, r: Float) {
        fill.style = Paint.Style.FILL
        fill.alpha = 255; fill.shader = RadialGradient(cx - r * 0.3f, cy - r * 0.35f, r * 1.4f, Color.rgb(255, 232, 130), Color.rgb(222, 140, 20), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill); fill.shader = null
        stroke.color = Color.rgb(168, 98, 8); stroke.strokeWidth = max(1f, r * 0.12f); c.drawCircle(cx, cy, r - stroke.strokeWidth / 2, stroke)
        stroke.color = Color.argb(120, 255, 244, 190); stroke.strokeWidth = max(1f, r * 0.08f); c.drawCircle(cx, cy, r * 0.72f, stroke)
        text.textSize = r * 1.15f; text.color = Color.rgb(142, 78, 4); text.textAlign = Paint.Align.CENTER; text.typeface = Theme.black
        c.drawText("€", cx, cy + r * 0.4f, text)
    }
    /** a round coloured badge with an icon in it (category lists, upgrade cards) */
    fun badge(cx: Float, cy: Float, r: Float, color: Int, icon: String) {
        fill.style = Paint.Style.FILL
        fill.alpha = 255; fill.shader = LinearGradient(cx, cy - r, cx, cy + r, Color.argb(255, min(255, Color.red(color) + 40), min(255, Color.green(color) + 40), min(255, Color.blue(color) + 40)), color, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill); fill.shader = null
        stroke.color = Color.argb(70, 255, 255, 255); stroke.strokeWidth = 1f * dp; c.drawCircle(cx, cy, r, stroke)
        icon(icon, cx, cy, Color.WHITE, r / (14 * dp))
    }
    fun glassCircle(x: Float, y: Float, r: Float, color: Int = Theme.GLASS) {
        fill.style = Paint.Style.FILL; fill.color = color; c.drawCircle(x, y, r, fill)
        stroke.color = Theme.EDGE; stroke.strokeWidth = 1f * dp; c.drawCircle(x, y, r, stroke)
    }
    fun label(s: String, x: Float, y: Float, size: Float, color: Int = Theme.TEXT, align: Paint.Align = Paint.Align.LEFT, face: Typeface = Theme.condensedBold, spacing: Float = 0f) {
        text.textSize = size * dp; text.color = color; text.textAlign = align; text.typeface = face; text.letterSpacing = spacing
        c.drawText(s, x, y, text)
        text.letterSpacing = 0f
    }
    fun width(s: String, size: Float, face: Typeface = Theme.condensedBold, spacing: Float = 0f): Float {
        text.textSize = size * dp; text.typeface = face; text.letterSpacing = spacing
        val w = text.measureText(s); text.letterSpacing = 0f; return w
    }
    /** ACTV pontoon hazard stripes (yellow / black, 45 degrees) clipped to a rect: the game's signature motif. */
    fun stripes(r: RectF, step: Float = 9f) {
        val save = c.save(); c.clipRect(r)
        fill.style = Paint.Style.FILL; fill.color = Theme.YELLOW; c.drawRect(r, fill)
        fill.color = Theme.INK
        var x = r.left - r.height()
        val s = step * dp
        while (x < r.right) {
            path.reset(); path.moveTo(x, r.bottom); path.lineTo(x + s, r.bottom); path.lineTo(x + s + r.height(), r.top); path.lineTo(x + r.height(), r.top); path.close()
            c.drawPath(path, fill); x += s * 2
        }
        c.restoreToCount(save)
    }

    // ---------------------------------------------------------------- the menus' design system
    private fun lighter(col: Int, k: Int) = Color.rgb(min(255, Color.red(col) + k), min(255, Color.green(col) + k), min(255, Color.blue(col) + k))
    private fun darker(col: Int, f: Float) = Color.rgb((Color.red(col) * f).toInt(), (Color.green(col) * f).toInt(), (Color.blue(col) * f).toInt())
    private val shRect = RectF()

    /** a menu card: deep navy, a little lighter at the top, a cyan rim and a soft shadow under it */
    fun panel(r: RectF, radius: Float = 20 * dp, rim: Int = Theme.EDGE, top: Int = Theme.CARD, bottom: Int = Theme.CARD_LO) {
        fill.style = Paint.Style.FILL; fill.color = Color.argb(70, 0, 0, 0)
        shRect.set(r.left + 1 * dp, r.top + 3 * dp, r.right - 1 * dp, r.bottom + 4 * dp); c.drawRoundRect(shRect, radius, radius, fill)
        fill.alpha = 255; fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, top, bottom, Shader.TileMode.CLAMP)
        c.drawRoundRect(r, radius, radius, fill); fill.shader = null
        stroke.color = rim; stroke.strokeWidth = 1.2f * dp; c.drawRoundRect(r, radius, radius, stroke)
        if (r.height() > 30 * dp) { stroke.color = Color.argb(40, 255, 255, 255); stroke.strokeWidth = 1f * dp; c.drawLine(r.left + radius, r.top + 1.6f * dp, r.right - radius, r.top + 1.6f * dp, stroke) }
    }

    /** the full-screen backdrop of a menu page: night navy, a glow from the top left */
    fun backdrop(w: Float, h: Float, alpha: Int = 245) {
        fill.style = Paint.Style.FILL
        fill.alpha = 255; fill.shader = LinearGradient(0f, 0f, 0f, h, Color.argb(alpha, Color.red(Theme.NAVY_TOP), Color.green(Theme.NAVY_TOP), Color.blue(Theme.NAVY_TOP)),
            Color.argb(alpha, Color.red(Theme.NAVY_BOT), Color.green(Theme.NAVY_BOT), Color.blue(Theme.NAVY_BOT)), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, fill)
        fill.alpha = 255; fill.shader = RadialGradient(w * 0.18f, h * 0.05f, max(w, h) * 0.6f, Color.argb(60, 70, 170, 255), Color.argb(0, 70, 170, 255), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, fill); fill.shader = null
    }

    /** a round icon disc with a coloured ring (category rows): the colour of its kind, a lighter centre */
    fun ringBadge(cx: Float, cy: Float, r: Float, color: Int, icon: String) {
        // a solid, saturated disc with a crisp white icon: readable at a glance on the navy (no pale ring fading into
        // the background any more); a thin dark rim and a small highlight give it some body
        val vivid = saturate(color)
        fill.style = Paint.Style.FILL; fill.color = Color.argb(90, 0, 0, 0); c.drawCircle(cx, cy + r * 0.08f, r * 1.02f, fill)
        fill.alpha = 255; fill.shader = LinearGradient(cx, cy - r, cx, cy + r, lighter(vivid, 28), darker(vivid, 0.82f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill); fill.shader = null
        fill.color = Color.argb(55, 255, 255, 255); c.drawOval(cx - r * 0.62f, cy - r * 0.86f, cx + r * 0.62f, cy - r * 0.18f, fill)
        stroke.color = darker(vivid, 0.55f); stroke.strokeWidth = 1.2f * dp; c.drawCircle(cx, cy, r - 0.6f * dp, stroke)
        icon(icon, cx, cy, Color.WHITE, r / (15 * dp))
    }
    private fun saturate(col: Int): Int {
        val hsv = FloatArray(3); Color.colorToHSV(col, hsv)
        hsv[1] = min(1f, hsv[1] * 1.15f + 0.05f); hsv[2] = min(1f, max(hsv[2], 0.82f))
        return Color.HSVToColor(hsv)
    }

    /** a stat chip: dark see-through pill with an icon, a bold value and a small label under it. Returns its width. */
    fun chip(x: Float, y: Float, h: Float, icon: String?, value: String, label: String, onColour: Boolean = true): Float {
        val vs = h / dp * 0.36f; val ls = h / dp * 0.19f
        val tw = max(width(value, vs, Theme.black), width(label, ls, Theme.condensedBold, 0.14f))
        val w = (if (icon != null) h * 0.72f else h * 0.32f) + tw + h * 0.38f
        rect.set(x, y, x + w, y + h)
        fill.style = Paint.Style.FILL; fill.color = if (onColour) Color.argb(70, 0, 10, 30) else Color.argb(150, 8, 22, 42)
        c.drawRoundRect(rect, h / 2, h / 2, fill)
        stroke.color = Color.argb(60, 255, 255, 255); stroke.strokeWidth = 1f * dp; c.drawRoundRect(rect, h / 2, h / 2, stroke)
        var tx = x + h * 0.32f
        if (icon != null) { icon(icon, x + h * 0.42f, y + h / 2, Color.WHITE, h / (24 * dp) * 0.62f); tx = x + h * 0.72f }
        label(value, tx, y + h * 0.53f, vs, Theme.TEXT, face = Theme.black)
        label(label.uppercase(), tx, y + h * 0.8f, ls, Theme.TEXT_DIM, spacing = 0.14f)
        return w
    }

    /** The big coloured card at the top of a page's right side: a small kicker, the title, one line of description,
     *  a row of chips; a big faded icon drawn into its right end. [anim] 0..1 slides its contents in. */
    fun banner(r: RectF, color: Int, kicker: String, title: String, desc: String, chips: List<Triple<String?, String, String>>, deco: String, anim: Float = 1f) {
        val rad = 20 * dp
        fill.style = Paint.Style.FILL; fill.color = Color.argb(80, 0, 0, 0)
        shRect.set(r.left + 2 * dp, r.top + 4 * dp, r.right - 2 * dp, r.bottom + 5 * dp); c.drawRoundRect(shRect, rad, rad, fill)
        fill.alpha = 255; fill.shader = LinearGradient(r.left, r.top, r.right, r.bottom, lighter(color, 30), darker(color, 0.55f), Shader.TileMode.CLAMP)
        c.drawRoundRect(r, rad, rad, fill); fill.shader = null
        // the faded mark on the right, and a sheen across the top
        val sv = c.save(); path.reset(); path.addRoundRect(r, rad, rad, Path.Direction.CW); c.clipPath(path)
        val ds = r.height() / (24 * dp) * 1.15f
        icon(deco, r.right - r.height() * 0.42f, r.centerY() + r.height() * 0.06f, Color.argb(48, 255, 255, 255), ds)
        fill.alpha = 255; fill.shader = LinearGradient(0f, r.top, 0f, r.top + r.height() * 0.5f, Color.argb(46, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP)
        c.drawRect(r.left, r.top, r.right, r.top + r.height() * 0.5f, fill); fill.shader = null
        c.restoreToCount(sv)
        stroke.color = Color.argb(90, 255, 255, 255); stroke.strokeWidth = 1.2f * dp; c.drawRoundRect(r, rad, rad, stroke)
        val e = 1f - (1f - anim) * (1f - anim)
        val x = r.left + 18 * dp - (1f - e) * 14 * dp
        val a = (e * 255).toInt()
        var y = r.top + 20 * dp
        if (kicker.isNotEmpty()) { label(kicker.uppercase(), x, y, 8.5f, Color.argb((a * 0.8f).toInt(), 255, 255, 255), spacing = 0.22f); y += 6 * dp }
        val maxW = r.width() - 36 * dp - r.height() * 0.55f
        var ts = min(28f, r.height() / dp * 0.24f); while (ts > 14f && width(title, ts, Theme.black) > maxW) ts -= 1f
        y += ts * dp * 0.95f
        label(title, x, y, ts, Color.argb(a, 255, 255, 255), face = Theme.black)
        if (desc.isNotEmpty()) {
            var ds2 = 11.5f; var d2 = desc
            while (ds2 > 9f && width(d2, ds2, Theme.condensed) > maxW) ds2 -= 0.5f
            while (d2.length > 4 && width(d2, ds2, Theme.condensed) > maxW) d2 = d2.dropLast(2).trimEnd() + "…"
            y += 18 * dp; label(d2, x, y, ds2, Color.argb((a * 0.85f).toInt(), 255, 255, 255), face = Theme.condensed)
        }
        if (chips.isNotEmpty()) {
            val ch = min(36 * dp, r.bottom - y - 14 * dp)
            if (ch >= 24 * dp) {
                var cx = x; val cy = r.bottom - ch - 12 * dp
                for (q in chips) { if (cx > r.right - 60 * dp) break; cx += chip(cx, cy, ch, q.first, q.second, q.third) + 8 * dp }
            }
        }
    }

    /** a row of milestones joined by a line: ticks for the ones reached, the next one ringed, the rest dim */
    fun milestones(x0: Float, x1: Float, y: Float, n: Int, done: Int, labels: List<String>, color: Int = Theme.ACCENT) {
        if (n <= 0) return
        val r = 10 * dp
        val step = if (n > 1) (x1 - x0 - 2 * r) / (n - 1) else 0f
        for (i in 0 until n - 1) {
            val ax = x0 + r + i * step + r; val bx = x0 + r + (i + 1) * step - r
            stroke.color = if (i < done - 1) color else Color.argb(60, 255, 255, 255); stroke.strokeWidth = 3 * dp
            c.drawLine(ax + 2 * dp, y, bx - 2 * dp, y, stroke)
        }
        for (i in 0 until n) {
            val cx = x0 + r + i * step
            fill.style = Paint.Style.FILL
            when {
                i < done -> { fill.color = color; c.drawCircle(cx, y, r, fill)
                    stroke.color = Color.WHITE; stroke.strokeWidth = 2.2f * dp
                    path.reset(); path.moveTo(cx - 4.5f * dp, y); path.lineTo(cx - 1 * dp, y + 3.5f * dp); path.lineTo(cx + 5 * dp, y - 3.5f * dp); c.drawPath(path, stroke) }
                i == done -> { fill.color = Theme.CARD_LO; c.drawCircle(cx, y, r, fill); stroke.color = Color.WHITE; stroke.strokeWidth = 2 * dp; c.drawCircle(cx, y, r - 1 * dp, stroke)
                    label("${i + 1}", cx, y + 3.5f * dp, 10f, Theme.TEXT, Paint.Align.CENTER, Theme.black) }
                else -> { fill.color = Color.argb(50, 255, 255, 255); c.drawCircle(cx, y, r * 0.85f, fill); label("${i + 1}", cx, y + 3.5f * dp, 9f, Theme.TEXT_FAINT, Paint.Align.CENTER, Theme.black) }
            }
            if (i < labels.size) label(labels[i], cx, y + r + 13 * dp, 8.5f, if (i < done) color else Theme.TEXT_DIM, Paint.Align.CENTER, spacing = 0.04f)
        }
    }

    /** the wallet: a coin and the money in a dark pill; returns its left edge */
    fun coinPill(right: Float, top: Float, h: Float, text: String): Float {
        val w = h * 1.05f + width(text, h / dp * 0.44f, Theme.black) + h * 0.45f
        rect.set(right - w, top, right, top + h)
        fill.style = Paint.Style.FILL; fill.color = Color.argb(210, 8, 22, 42); c.drawRoundRect(rect, h / 2, h / 2, fill)
        stroke.color = Color.argb(120, 255, 210, 90); stroke.strokeWidth = 1.2f * dp; c.drawRoundRect(rect, h / 2, h / 2, stroke)
        coin(right - w + h * 0.52f, top + h / 2, h * 0.34f)
        label(text, right - w + h * 0.98f, top + h * 0.66f, h / dp * 0.44f, Theme.TEXT, face = Theme.black)
        return right - w
    }

    // ---------------------------------------------------------------- icons (stroked, 24 dp grid centred on x, y)
    fun icon(kind: String, x: Float, y: Float, color: Int = Theme.TEXT, s: Float = 1f) {
        val u = dp * s
        stroke.color = color; stroke.strokeWidth = 2f * u; fill.color = color; fill.style = Paint.Style.FILL
        when (kind) {
            "jobs" -> {     // a briefcase
                c.drawRoundRect(x - 8 * u, y - 4 * u, x + 8 * u, y + 7 * u, 2 * u, 2 * u, stroke)
                c.drawRoundRect(x - 3 * u, y - 8 * u, x + 3 * u, y - 4 * u, 1.5f * u, 1.5f * u, stroke)
                c.drawLine(x - 8 * u, y + 0.5f * u, x + 8 * u, y + 0.5f * u, stroke)
            }
            "pause" -> { c.drawRoundRect(x - 6 * u, y - 7 * u, x - 2 * u, y + 7 * u, 1 * u, 1 * u, fill); c.drawRoundRect(x + 2 * u, y - 7 * u, x + 6 * u, y + 7 * u, 1 * u, 1 * u, fill) }
            "camera" -> {
                rect.set(x - 9 * u, y - 5 * u, x + 9 * u, y + 7 * u); c.drawRoundRect(rect, 2.5f * u, 2.5f * u, stroke)
                path.reset(); path.moveTo(x - 4 * u, y - 5 * u); path.lineTo(x - 2 * u, y - 8 * u); path.lineTo(x + 3 * u, y - 8 * u); path.lineTo(x + 5 * u, y - 5 * u); c.drawPath(path, stroke)
                c.drawCircle(x, y + 1 * u, 3.2f * u, stroke)
            }
            "power" -> { rect.set(x - 8 * u, y - 8 * u, x + 8 * u, y + 8 * u); c.drawArc(rect, -60f, 300f, false, stroke); c.drawLine(x, y - 10 * u, x, y - 1 * u, stroke) }
            "plus" -> { c.drawLine(x - 6 * u, y, x + 6 * u, y, stroke); c.drawLine(x, y - 6 * u, x, y + 6 * u, stroke) }
            "minus" -> c.drawLine(x - 6 * u, y, x + 6 * u, y, stroke)
            "close" -> { c.drawLine(x - 6 * u, y - 6 * u, x + 6 * u, y + 6 * u, stroke); c.drawLine(x - 6 * u, y + 6 * u, x + 6 * u, y - 6 * u, stroke) }
            "back" -> { path.reset(); path.moveTo(x + 3 * u, y - 7 * u); path.lineTo(x - 4 * u, y); path.lineTo(x + 3 * u, y + 7 * u); c.drawPath(path, stroke) }
            "next" -> { path.reset(); path.moveTo(x - 3 * u, y - 7 * u); path.lineTo(x + 4 * u, y); path.lineTo(x - 3 * u, y + 7 * u); c.drawPath(path, stroke) }
            "target" -> { c.drawCircle(x, y, 7 * u, stroke); c.drawCircle(x, y, 2 * u, fill); for (k in 0 until 4) { val a = k * PI / 2; c.drawLine(x + cos(a).toFloat() * 8 * u, y + sin(a).toFloat() * 8 * u, x + cos(a).toFloat() * 11 * u, y + sin(a).toFloat() * 11 * u, stroke) } }
            "pin" -> {
                path.reset(); path.moveTo(x, y + 9 * u); path.cubicTo(x - 9 * u, y - 1 * u, x - 7 * u, y - 10 * u, x, y - 10 * u); path.cubicTo(x + 7 * u, y - 10 * u, x + 9 * u, y - 1 * u, x, y + 9 * u); path.close()
                c.drawPath(path, fill); fill.color = Theme.INK; c.drawCircle(x, y - 3 * u, 2.6f * u, fill)
            }
            "map" -> {
                path.reset(); path.moveTo(x - 9 * u, y - 6 * u); path.lineTo(x - 3 * u, y - 8 * u); path.lineTo(x + 3 * u, y - 6 * u); path.lineTo(x + 9 * u, y - 8 * u)
                path.lineTo(x + 9 * u, y + 6 * u); path.lineTo(x + 3 * u, y + 8 * u); path.lineTo(x - 3 * u, y + 6 * u); path.lineTo(x - 9 * u, y + 8 * u); path.close(); c.drawPath(path, stroke)
                c.drawLine(x - 3 * u, y - 8 * u, x - 3 * u, y + 6 * u, stroke); c.drawLine(x + 3 * u, y - 6 * u, x + 3 * u, y + 8 * u, stroke)
            }
            "gear" -> { c.drawCircle(x, y, 3.5f * u, stroke); for (k in 0 until 8) { val a = k * PI / 4; c.drawLine(x + cos(a).toFloat() * 6.5f * u, y + sin(a).toFloat() * 6.5f * u, x + cos(a).toFloat() * 9.5f * u, y + sin(a).toFloat() * 9.5f * u, stroke) }; c.drawCircle(x, y, 7 * u, stroke) }
            "boat" -> {
                path.reset(); path.moveTo(x - 10 * u, y + 1 * u); path.lineTo(x + 6 * u, y + 1 * u); path.lineTo(x + 10 * u, y - 3 * u); path.lineTo(x - 9 * u, y - 3 * u); path.close(); c.drawPath(path, stroke)
                c.drawLine(x - 2 * u, y - 3 * u, x - 2 * u, y - 8 * u, stroke); c.drawLine(x - 2 * u, y - 8 * u, x + 3 * u, y - 6 * u, stroke)
                path.reset(); path.moveTo(x - 10 * u, y + 6 * u); path.quadTo(x - 6 * u, y + 3 * u, x - 2 * u, y + 6 * u); path.quadTo(x + 2 * u, y + 9 * u, x + 6 * u, y + 6 * u); c.drawPath(path, stroke)
            }
            "info" -> { c.drawCircle(x, y, 9 * u, stroke); c.drawLine(x, y - 1 * u, x, y + 5 * u, stroke); c.drawCircle(x, y - 5 * u, 1.3f * u, fill) }
            "home" -> { path.reset(); path.moveTo(x - 8 * u, y - 1 * u); path.lineTo(x, y - 8 * u); path.lineTo(x + 8 * u, y - 1 * u); c.drawPath(path, stroke); rect.set(x - 6 * u, y - 2 * u, x + 6 * u, y + 8 * u); c.drawRect(rect, stroke) }
            "water" -> for (k in 0..2) { val yy = y - 5 * u + k * 5 * u; path.reset(); path.moveTo(x - 9 * u, yy); path.quadTo(x - 4.5f * u, yy - 3 * u, x, yy); path.quadTo(x + 4.5f * u, yy + 3 * u, x + 9 * u, yy); c.drawPath(path, stroke) }
            "teleport" -> { c.drawCircle(x, y - 2 * u, 5 * u, stroke); path.reset(); path.moveTo(x - 9 * u, y + 7 * u); path.quadTo(x, y + 2 * u, x + 9 * u, y + 7 * u); c.drawPath(path, stroke) }
            // a head and shoulders
            "person" -> {
                c.drawCircle(x, y - 4.5f * u, 4.2f * u, stroke)
                rect.set(x - 9 * u, y + 2.5f * u, x + 9 * u, y + 17 * u); c.drawArc(rect, 180f, 180f, false, stroke)
            }
            // a globe: outline, equator, a meridian
            "globe" -> {
                c.drawCircle(x, y, 9 * u, stroke); c.drawLine(x - 9 * u, y, x + 9 * u, y, stroke)
                rect.set(x - 4 * u, y - 9 * u, x + 4 * u, y + 9 * u); c.drawOval(rect, stroke)
                c.drawLine(x - 7.8f * u, y - 4.5f * u, x + 7.8f * u, y - 4.5f * u, stroke); c.drawLine(x - 7.8f * u, y + 4.5f * u, x + 7.8f * u, y + 4.5f * u, stroke)
            }
            // a cog with square teeth
            "cog" -> {
                c.drawCircle(x, y, 6.2f * u, stroke); c.drawCircle(x, y, 2.4f * u, stroke)
                val sw = stroke.strokeWidth; stroke.strokeWidth = 3.2f * u
                for (k in 0 until 8) { val a = k * PI / 4; c.drawLine(x + cos(a).toFloat() * 6.5f * u, y + sin(a).toFloat() * 6.5f * u, x + cos(a).toFloat() * 9.6f * u, y + sin(a).toFloat() * 9.6f * u, stroke) }
                stroke.strokeWidth = sw
            }
            // a fuel pump: the body with its window, the hose looping to the nozzle on the side (the fuel stations)
            "pump" -> {
                c.drawRoundRect(x - 7 * u, y - 8 * u, x + 2 * u, y + 9 * u, 1.5f * u, 1.5f * u, stroke)
                c.drawRect(x - 4.5f * u, y - 5.5f * u, x - 0.5f * u, y - 1.5f * u, fill)
                c.drawLine(x - 9 * u, y + 9 * u, x + 4 * u, y + 9 * u, stroke)
                path.reset(); path.moveTo(x + 2 * u, y - 4 * u); path.lineTo(x + 5 * u, y - 4 * u); path.quadTo(x + 7.5f * u, y - 4 * u, x + 7.5f * u, y - 1 * u)
                path.lineTo(x + 7.5f * u, y + 4 * u); path.quadTo(x + 7.5f * u, y + 6 * u, x + 5.5f * u, y + 5 * u); c.drawPath(path, stroke)
                c.drawLine(x + 7.5f * u, y - 1 * u, x + 9 * u, y - 4.5f * u, stroke)
            }
            // a jerry can: the slanted body, the X on its side, the spout and handle on top
            "can" -> {
                path.reset(); path.moveTo(x - 7 * u, y - 4 * u); path.lineTo(x - 2 * u, y - 8 * u); path.lineTo(x + 7 * u, y - 8 * u); path.lineTo(x + 7 * u, y + 9 * u)
                path.lineTo(x - 7 * u, y + 9 * u); path.close(); c.drawPath(path, stroke)
                c.drawLine(x - 3.5f * u, y - 1 * u, x + 3.5f * u, y + 6 * u, stroke); c.drawLine(x + 3.5f * u, y - 1 * u, x - 3.5f * u, y + 6 * u, stroke)
                c.drawLine(x + 2 * u, y - 8 * u, x + 2 * u, y - 10.5f * u, stroke)
            }
            // a light bulb (the boat's lights)
            "bulb" -> {
                c.drawCircle(x, y - 2.5f * u, 6 * u, stroke)
                c.drawLine(x - 3 * u, y + 5 * u, x + 3 * u, y + 5 * u, stroke); c.drawLine(x - 2.5f * u, y + 8 * u, x + 2.5f * u, y + 8 * u, stroke)
                for (k in 0 until 3) { val a = (-150 + k * 60) * Math.PI.toFloat() / 180f; c.drawLine(x + cos(a) * 9 * u, y - 2.5f * u + sin(a) * 9 * u, x + cos(a) * 11.5f * u, y - 2.5f * u + sin(a) * 11.5f * u, stroke) }
            }
            // a boathouse: pitched roof, a roller shutter with slats, water lines under it (the workshops)
            "garage" -> {
                path.reset(); path.moveTo(x - 9.5f * u, y - 1.5f * u); path.lineTo(x, y - 9 * u); path.lineTo(x + 9.5f * u, y - 1.5f * u); c.drawPath(path, stroke)
                c.drawLine(x - 7.5f * u, y - 3 * u, x - 7.5f * u, y + 5 * u, stroke); c.drawLine(x + 7.5f * u, y - 3 * u, x + 7.5f * u, y + 5 * u, stroke)
                val sw = stroke.strokeWidth; stroke.strokeWidth = sw * 0.75f
                for (k in 0..2) { val yy = y - 1.2f * u + k * 2.3f * u; c.drawLine(x - 4.8f * u, yy, x + 4.8f * u, yy, stroke) }
                stroke.strokeWidth = sw
                path.reset(); path.moveTo(x - 9 * u, y + 8 * u); path.quadTo(x - 4.5f * u, y + 5.5f * u, x, y + 8 * u); path.quadTo(x + 4.5f * u, y + 10.5f * u, x + 9 * u, y + 8 * u); c.drawPath(path, stroke)
            }
            // a price tag with a hole (the boat dealer)
            "tag" -> {
                path.reset(); path.moveTo(x - 8 * u, y - 8 * u); path.lineTo(x + 0.5f * u, y - 8 * u); path.lineTo(x + 9 * u, y + 0.5f * u)
                path.lineTo(x + 0.5f * u, y + 9 * u); path.lineTo(x - 8 * u, y + 0.5f * u); path.close(); c.drawPath(path, stroke)
                c.drawCircle(x - 3.6f * u, y - 3.6f * u, 1.8f * u, fill)
            }
            // a star (credits)
            "star" -> {
                path.reset()
                for (k in 0 until 10) { val a = -PI / 2 + k * PI / 5; val rr = if (k % 2 == 0) 9.5f * u else 4f * u; val px = x + cos(a).toFloat() * rr; val py = y + 1 * u + sin(a).toFloat() * rr; if (k == 0) path.moveTo(px, py) else path.lineTo(px, py) }
                path.close(); c.drawPath(path, stroke)
            }
            "sound" -> { path.reset(); path.moveTo(x - 8 * u, y - 3 * u); path.lineTo(x - 4 * u, y - 3 * u); path.lineTo(x + 1 * u, y - 7 * u); path.lineTo(x + 1 * u, y + 7 * u); path.lineTo(x - 4 * u, y + 3 * u); path.lineTo(x - 8 * u, y + 3 * u); path.close(); c.drawPath(path, fill)
                rect.set(x - 2 * u, y - 5 * u, x + 6 * u, y + 5 * u); c.drawArc(rect, -50f, 100f, false, stroke); rect.set(x - 3 * u, y - 8 * u, x + 9 * u, y + 8 * u); c.drawArc(rect, -45f, 90f, false, stroke) }
            "cloud" -> { path.reset(); path.addCircle(x - 4 * u, y + 1 * u, 3.6f * u, Path.Direction.CW); path.addCircle(x + 0.5f * u, y - 2 * u, 5f * u, Path.Direction.CW); path.addCircle(x + 5 * u, y + 1.2f * u, 3.4f * u, Path.Direction.CW); path.addRect(x - 4 * u, y + 1 * u, x + 5 * u, y + 4.6f * u, Path.Direction.CW); c.drawPath(path, fill) }
            "box" -> { c.drawRoundRect(x - 8 * u, y - 7 * u, x + 8 * u, y - 2 * u, 1.5f * u, 1.5f * u, stroke); c.drawRect(x - 6 * u, y - 2 * u, x + 6 * u, y + 7 * u, stroke); c.drawLine(x - 2 * u, y + 1 * u, x + 2 * u, y + 1 * u, stroke) }
            "engine" -> { c.drawRoundRect(x - 6 * u, y - 4 * u, x + 6 * u, y + 6 * u, 2 * u, 2 * u, stroke); c.drawLine(x - 3 * u, y - 4 * u, x - 3 * u, y - 7 * u, stroke); c.drawLine(x + 3 * u, y - 4 * u, x + 3 * u, y - 7 * u, stroke); c.drawLine(x - 9 * u, y + 1 * u, x - 6 * u, y + 1 * u, stroke); c.drawLine(x + 6 * u, y + 1 * u, x + 9 * u, y + 1 * u, stroke) }
            "seat" -> { c.drawRoundRect(x - 5 * u, y - 8 * u, x + 3 * u, y + 2 * u, 3 * u, 3 * u, stroke); c.drawRoundRect(x - 7 * u, y + 2 * u, x + 8 * u, y + 7 * u, 2 * u, 2 * u, stroke) }
            "shield" -> { path.reset(); path.moveTo(x, y - 8 * u); path.lineTo(x + 7 * u, y - 5 * u); path.lineTo(x + 6 * u, y + 3 * u); path.lineTo(x, y + 8 * u); path.lineTo(x - 6 * u, y + 3 * u); path.lineTo(x - 7 * u, y - 5 * u); path.close(); c.drawPath(path, stroke) }
            "trophy" -> { path.reset(); path.moveTo(x - 6 * u, y - 8 * u); path.lineTo(x + 6 * u, y - 8 * u); path.lineTo(x + 5 * u, y - 1 * u); path.quadTo(x, y + 3 * u, x - 5 * u, y - 1 * u); path.close(); c.drawPath(path, fill)
                rect.set(x - 10 * u, y - 7 * u, x - 3 * u, y - 1 * u); c.drawArc(rect, 90f, 180f, false, stroke); rect.set(x + 3 * u, y - 7 * u, x + 10 * u, y - 1 * u); c.drawArc(rect, -90f, 180f, false, stroke)
                c.drawLine(x, y + 1 * u, x, y + 5 * u, stroke); c.drawRoundRect(x - 5 * u, y + 5 * u, x + 5 * u, y + 8 * u, 1 * u, 1 * u, fill) }
            "flag" -> { c.drawLine(x - 6 * u, y - 9 * u, x - 6 * u, y + 9 * u, stroke); path.reset(); path.moveTo(x - 6 * u, y - 8 * u); path.lineTo(x + 8 * u, y - 5 * u); path.lineTo(x - 6 * u, y + 1 * u); path.close(); c.drawPath(path, fill) }
            "bolt" -> { path.reset(); path.moveTo(x + 2 * u, y - 10 * u); path.lineTo(x - 6 * u, y + 2 * u); path.lineTo(x - 0.5f * u, y + 2 * u); path.lineTo(x - 2 * u, y + 10 * u); path.lineTo(x + 6 * u, y - 2 * u); path.lineTo(x + 0.5f * u, y - 2 * u); path.close(); c.drawPath(path, fill) }
            "exit" -> { rect.set(x - 8 * u, y - 8 * u, x + 2 * u, y + 8 * u); c.drawRoundRect(rect, 2 * u, 2 * u, stroke); c.drawLine(x - 2 * u, y, x + 9 * u, y, stroke); path.reset(); path.moveTo(x + 5 * u, y - 4 * u); path.lineTo(x + 9 * u, y); path.lineTo(x + 5 * u, y + 4 * u); c.drawPath(path, stroke) }
            "play" -> { path.reset(); path.moveTo(x - 5 * u, y - 8 * u); path.lineTo(x + 8 * u, y); path.lineTo(x - 5 * u, y + 8 * u); path.close(); c.drawPath(path, fill) }
            "hook" -> {     // a fish hook with its line
                c.drawCircle(x + 4 * u, y - 8 * u, 1.6f * u, stroke); path.reset(); path.moveTo(x + 4 * u, y - 6 * u); path.lineTo(x + 4 * u, y + 3 * u)
                path.cubicTo(x + 4 * u, y + 11 * u, x - 7 * u, y + 11 * u, x - 7 * u, y + 2 * u); path.lineTo(x - 3 * u, y + 5 * u); c.drawPath(path, stroke)
            }
            "fish" -> { path.reset(); path.moveTo(x + 9 * u, y); path.quadTo(x + 2 * u, y - 7 * u, x - 4 * u, y); path.quadTo(x + 2 * u, y + 7 * u, x + 9 * u, y); path.close(); c.drawPath(path, fill)
                path.reset(); path.moveTo(x - 3 * u, y); path.lineTo(x - 9 * u, y - 5 * u); path.lineTo(x - 9 * u, y + 5 * u); path.close(); c.drawPath(path, fill) }
        }
    }

    /** Weather glyphs, see Weather.icon(). */
    fun weatherIcon(kind: Int, x: Float, y: Float, color: Int = Theme.TEXT, s: Float = 1f) {
        val u = dp * s
        stroke.color = color; stroke.strokeWidth = 1.6f * u; fill.color = color; fill.style = Paint.Style.FILL
        fun sun(cx: Float, cy: Float, r: Float) { c.drawCircle(cx, cy, r, fill); for (k in 0 until 8) { val a = k * PI / 4; c.drawLine(cx + cos(a).toFloat() * (r + 2 * u), cy + sin(a).toFloat() * (r + 2 * u), cx + cos(a).toFloat() * (r + 4 * u), cy + sin(a).toFloat() * (r + 4 * u), stroke) } }
        fun cloud(cx: Float, cy: Float, k: Float) {
            path.reset()
            path.addCircle(cx - 4 * u * k, cy + 1 * u * k, 3.6f * u * k, Path.Direction.CW); path.addCircle(cx + 0.5f * u * k, cy - 1.5f * u * k, 4.6f * u * k, Path.Direction.CW)
            path.addCircle(cx + 5 * u * k, cy + 1.2f * u * k, 3.4f * u * k, Path.Direction.CW); path.addRect(cx - 4 * u * k, cy + 1 * u * k, cx + 5 * u * k, cy + 4.6f * u * k, Path.Direction.CW)
            c.drawPath(path, fill)
        }
        when (kind) {
            0 -> sun(x, y, 3.6f * u)
            7 -> { c.drawCircle(x, y, 5 * u, fill); fill.color = Theme.INK; c.drawCircle(x + 2.6f * u, y - 1.8f * u, 4.4f * u, fill) }
            1 -> { sun(x - 3 * u, y - 3 * u, 2.8f * u); cloud(x + 1.5f * u, y + 1.5f * u, 0.85f) }
            2 -> cloud(x, y, 1f)
            3 -> { cloud(x, y - 2 * u, 1f); for (k in -1..1) c.drawLine(x + k * 4 * u, y + 5 * u, x + k * 4 * u - 1.5f * u, y + 9 * u, stroke) }
            4 -> for (k in 0..3) c.drawLine(x - (8 - k % 2 * 2) * u, y - 5 * u + k * 3.4f * u, x + (8 - (k + 1) % 2 * 2) * u, y - 5 * u + k * 3.4f * u, stroke)
            5 -> { cloud(x, y - 2 * u, 1f); fill.color = Theme.YELLOW; path.reset(); path.moveTo(x, y + 2 * u); path.lineTo(x - 3 * u, y + 7 * u); path.lineTo(x, y + 7 * u); path.lineTo(x - 2 * u, y + 11 * u); path.lineTo(x + 3 * u, y + 5 * u); path.lineTo(x, y + 5 * u); path.close(); c.drawPath(path, fill) }
            6 -> { cloud(x, y - 2 * u, 1f); for (k in -1..1) c.drawCircle(x + k * 4 * u, y + 7 * u, 1.2f * u, fill) }
        }
    }

    /** Top-down drawing of the red runabout (title screen boat card, map marker style). Bow points to +x. */
    fun boatTopDown(cx: Float, cy: Float, len: Float, angleDeg: Float = 0f) {
        val save = c.save(); c.translate(cx, cy); c.rotate(angleDeg)
        val h = len / 2; val b = len * 0.2f
        // hull
        path.reset(); path.moveTo(h, 0f)
        path.cubicTo(h * 0.75f, -b * 0.95f, h * 0.2f, -b, -h * 0.55f, -b); path.lineTo(-h, -b * 0.9f); path.lineTo(-h, b * 0.9f); path.lineTo(-h * 0.55f, b)
        path.cubicTo(h * 0.2f, b, h * 0.75f, b * 0.95f, h, 0f); path.close()
        fill.style = Paint.Style.FILL; fill.color = Color.rgb(214, 38, 38); c.drawPath(path, fill)
        // white deck inset
        c.save(); c.scale(0.86f, 0.8f); fill.color = Color.rgb(240, 241, 238); c.drawPath(path, fill); c.restore()
        fill.color = Color.rgb(205, 218, 214); c.drawRoundRect(-h * 0.5f, -b * 0.55f, h * 0.15f, b * 0.55f, b * 0.2f, b * 0.2f, fill)
        // console + windscreen
        fill.color = Color.rgb(40, 44, 50); c.drawRoundRect(-h * 0.02f, -b * 0.38f, h * 0.18f, b * 0.38f, b * 0.1f, b * 0.1f, fill)
        stroke.color = Color.argb(200, 160, 200, 220); stroke.strokeWidth = len * 0.012f; c.drawArc(RectF(h * 0.08f, -b * 0.5f, h * 0.34f, b * 0.5f), -70f, 140f, false, stroke)
        // seats
        fill.color = Color.rgb(226, 228, 226); c.drawRoundRect(-h * 0.3f, -b * 0.32f, -h * 0.12f, b * 0.32f, b * 0.12f, b * 0.12f, fill)
        c.drawRoundRect(-h * 0.85f, -b * 0.7f, -h * 0.62f, b * 0.7f, b * 0.12f, b * 0.12f, fill)
        // outboard
        fill.color = Color.rgb(30, 32, 36); c.drawRoundRect(-h * 1.14f, -b * 0.3f, -h * 0.94f, b * 0.3f, b * 0.15f, b * 0.15f, fill)
        c.restoreToCount(save)
    }
}
