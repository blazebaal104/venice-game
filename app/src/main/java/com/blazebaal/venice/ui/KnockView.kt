// "X vuole salire": the question a colleague puts to you (jobs/CrewRun.knock), on a layer of its own above everything the game draws - the
// HUD, the menus, the map, the stations, the loading pictures, the black, the frame counter - and the first to get a touch that lands on it.
// Anything else goes through to what is underneath. It keeps clear of the camera's hole and of the navigation bar.
package com.blazebaal.venice.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.blazebaal.venice.audio.Audio
import com.blazebaal.venice.jobs.CrewRun
import kotlin.math.*

class KnockView(ctx: Context) : View(ctx) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG); private val text = Paint(Paint.ANTI_ALIAS_FLAG); private val card = RectF(); private val yes = RectF(); private val no = RectF(); private var name = ""; private var shown = 0f; private var last = 0L; private var beep = 0; private var held = 0; private var dead = 0L
    private val look = object : Runnable { override fun run() { if (CrewRun.knock.isNotEmpty() || shown > 0f) { frame(); postOnAnimation(this) } else postDelayed(this, 90) } }
    init { isClickable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES; elevation = 1000f; outlineProvider = null }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(look) }
    override fun onDetachedFromWindow() { removeCallbacks(look); super.onDetachedFromWindow() }
    private fun frame() {
        val t = System.nanoTime(); val dt = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceIn(0f, 0.1f); last = t; val on = CrewRun.knock.isNotEmpty() && System.currentTimeMillis() > dead
        if (on && CrewRun.knock != name) { name = CrewRun.knock; beep = -1; announceForAccessibility("$name vuole salire sulla tua lancia") }
        if (on) { val n = (CrewRun.knockT * 25f).toInt() / 5; if (n != beep) { beep = n; Audio.event(if (n == 0) Audio.EV_RADIO else Audio.EV_BEEP, if (n == 0) 1f else 0.8f); if (n == 0) performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) } }
        shown = (shown + (if (on) dt else -dt) * 6f).coerceIn(0f, 1f); if (shown == 0f) { name = ""; held = 0 }; invalidate()
    }
    override fun onDraw(c: Canvas) {
        if (shown <= 0f || width == 0) return; val s = min(height / 390f, width / 640f); val e = 1f - (1f - shown) * (1f - shown); var left = 0f; var right = width.toFloat(); var top = 0f; var bottom = height.toFloat()
        val i = rootWindowInsets; if (i != null) { if (android.os.Build.VERSION.SDK_INT >= 28) i.displayCutout?.let { left = max(left, it.safeInsetLeft.toFloat()); right = min(right, width - it.safeInsetRight.toFloat()); top = max(top, it.safeInsetTop.toFloat()) }
            if (android.os.Build.VERSION.SDK_INT >= 30) i.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars()).let { left = max(left, it.left.toFloat()); right = min(right, width - it.right.toFloat()); bottom -= it.bottom } }
        val w = min(right - left - 24 * s, 452 * s); val h = 124 * s; val x = (left + right - w) / 2f; val y = top + 12 * s - (1f - e) * (h + 20 * s); card.set(x, y, x + w, y + h)
        fill.style = Paint.Style.FILL; fill.color = Color.argb(70, 0, 0, 0); c.drawRoundRect(card.left - 3 * s, card.top + 3 * s, card.right + 3 * s, card.bottom + 7 * s, 22 * s, 22 * s, fill); fill.color = Color.rgb(15, 23, 38); c.drawRoundRect(card, 20 * s, 20 * s, fill)
        fill.style = Paint.Style.STROKE; fill.strokeWidth = 1.6f * s; fill.color = Color.rgb(76, 141, 255); c.drawRoundRect(card, 20 * s, 20 * s, fill); fill.style = Paint.Style.FILL
        val left01 = (1f - CrewRun.knockT).coerceIn(0f, 1f); val secs = ceil(left01 * 25f).toInt(); val cx = x + 38 * s; val cy = y + 35 * s
        fill.style = Paint.Style.STROKE; fill.strokeWidth = 4 * s; fill.color = Color.rgb(44, 58, 84); c.drawCircle(cx, cy, 19 * s, fill); fill.color = if (secs <= 5) Color.rgb(240, 96, 80) else Color.rgb(76, 141, 255); fill.strokeCap = Paint.Cap.ROUND; c.drawArc(cx - 19 * s, cy - 19 * s, cx + 19 * s, cy + 19 * s, -90f, 360f * left01, false, fill); fill.style = Paint.Style.FILL
        label(c, "$secs", cx, cy + 5.5f * s, 15 * s, Color.WHITE, Theme.black, Paint.Align.CENTER, 40 * s); label(c, name, x + 68 * s, y + 32 * s, 19 * s, Color.WHITE, Theme.black, Paint.Align.LEFT, w - 84 * s)
        val q = CrewRun.queue; label(c, "vuole salire sulla tua lancia" + if (q > 0) "  ·  altri $q in attesa" else "", x + 68 * s, y + 51 * s, 13 * s, Color.rgb(176, 192, 220), Theme.condensedBold, Paint.Align.LEFT, w - 84 * s)
        val by = y + 66 * s; no.set(x + 12 * s, by, x + w * 0.42f, y + h - 10 * s); yes.set(no.right + 10 * s, by, x + w - 12 * s, y + h - 10 * s); key(c, no, "RIFIUTA", if (held == 2) Color.rgb(70, 78, 92) else Color.rgb(96, 104, 118), s); key(c, yes, "FALLO SALIRE", if (held == 1) Color.rgb(64, 150, 92) else Color.rgb(82, 186, 116), s)
    }
    private fun key(c: Canvas, r: RectF, t: String, col: Int, s: Float) { fill.color = col; c.drawRoundRect(r, 14 * s, 14 * s, fill); label(c, t, r.centerX(), r.centerY() + 5.6f * s, 16 * s, Color.WHITE, Theme.black, Paint.Align.CENTER, r.width() - 16 * s) }
    private fun label(c: Canvas, t: String, x: Float, y: Float, z: Float, col: Int, f: android.graphics.Typeface, a: Paint.Align, w: Float) { text.typeface = f; text.color = col; text.textAlign = a; text.textSize = z; val m = text.measureText(t); if (m > w) text.textSize = z * w / m; c.drawText(t, x, y, text) }
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (shown < 0.5f || name.isEmpty()) return false; val i = ev.actionIndex; val x = ev.getX(i); val y = ev.getY(i)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if (!card.contains(x, y)) return false; held = if (yes.contains(x, y)) 1 else if (no.contains(x, y)) 2 else 0; return true }
            MotionEvent.ACTION_UP -> { val h = held; held = 0; if (CrewRun.knock == name) { if (h == 1 && yes.contains(x, y)) { CrewRun.tapYes = true; dead = System.currentTimeMillis() + 450; Audio.ui(); performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY) } else if (h == 2 && no.contains(x, y)) { CrewRun.tapNo = true; dead = System.currentTimeMillis() + 450; Audio.ui() } }; return true }
            MotionEvent.ACTION_CANCEL -> { held = 0; return true } }
        return true
    }
}
