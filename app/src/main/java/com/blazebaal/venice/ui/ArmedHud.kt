// The thumb's buttons of a gunfight: draw or put away, fire (keep the finger there and drag: it aims), reload, the rounds left, what
// your boat can still take, and the mark of a hit. Nothing lies over the view but that mark, for a moment.
package com.blazebaal.venice.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.blazebaal.venice.core.Armed
import com.blazebaal.venice.core.Sidearm
import com.blazebaal.venice.jobs.ArmedRun
import kotlin.math.*

class ArmedHud(private val ink: Ink) {
    /** it has the place of the police's three buttons */
    val takes get() = ArmedRun.may
    private var swap: RectF? = null; private val area = RectF(); private var s = 1f; private var shown = 0f; private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fx get() = area.centerX(); private val fy get() = area.bottom - 40f * s; private val fr get() = 40f * s
    private fun top(i: Int): RectF { val w = 48f * s; val g = 8f * s; val x = area.centerX() - w - g / 2 + i * (w + g); val y = fy - fr - 12f * s - 34f * s; return RectF(x, y, x + w, y + 34f * s) }
    /** [box]: where the three buttons were, in pixels */
    fun draw(c: Canvas, box: RectF, scale: Float, w: Float, h: Float) {
        area.set(box); s = scale; val g = ArmedRun.gun ?: return; shown = min(1f, shown + 0.08f)
        // the mark of a hit: four short strokes round the middle, red for the engine
        val t = ArmedRun.hitT; if (t < 0.22f) { val k = 1f - t / 0.22f; p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f * s; p.strokeCap = Paint.Cap.ROUND; p.color = if (ArmedRun.hitMotor) Color.argb((235 * k).toInt(), 255, 92, 72) else Color.argb((220 * k).toInt(), 255, 255, 255); val r0 = (9f + 4f * (1f - k)) * s; val r1 = r0 + 8f * s; for (i in 0..3) { val q = PI.toFloat() / 4f + i * PI.toFloat() / 2f; c.drawLine(w / 2 + cos(q) * r0, h / 2 + sin(q) * r0, w / 2 + cos(q) * r1, h / 2 + sin(q) * r1, p) } }
        if (!takes) return
        p.style = Paint.Style.FILL
        if (!g.wanted) { p.color = Color.argb(226, 178, 40, 34); c.drawCircle(fx, fy, fr, p); p.style = Paint.Style.STROKE; p.strokeWidth = 2f * s; p.color = Color.argb(200, 255, 190, 180); c.drawCircle(fx, fy, fr, p); ink.label("ESTRAI", fx, fy + 4f * s, 12f, Color.WHITE, Paint.Align.CENTER, Theme.black, spacing = 0.06f); return }
        val hot = g.sinceShot < 0.09f; val can = g.ready && g.rounds > 0
        p.color = if (hot) Color.argb(240, 255, 150, 70) else if (can) Color.argb(214, 150, 34, 30) else Color.argb(170, 60, 40, 44); c.drawCircle(fx, fy, fr * (if (hot) 0.94f else 1f), p); p.style = Paint.Style.STROKE; p.strokeWidth = 2f * s; p.color = Color.argb(if (can) 220 else 90, 255, 200, 190); c.drawCircle(fx, fy, fr, p)
        // the rounds round it, one tick each
        for (i in 0 until g.mag) { val q = -PI.toFloat() / 2f + (i + 0.5f) * 2f * PI.toFloat() / g.mag; p.strokeWidth = 3.4f * s; p.strokeCap = Paint.Cap.ROUND; p.color = if (i < g.rounds) Color.rgb(255, 214, 120) else Color.argb(80, 255, 255, 255); c.drawLine(fx + cos(q) * (fr + 5f * s), fy + sin(q) * (fr + 5f * s), fx + cos(q) * (fr + 9f * s), fy + sin(q) * (fr + 9f * s), p) }
        if (g.reload >= 0f) { p.strokeWidth = 4f * s; p.color = Color.rgb(255, 214, 120); c.drawArc(RectF(fx - fr * 0.8f, fy - fr * 0.8f, fx + fr * 0.8f, fy + fr * 0.8f), -90f, 360f * (g.reload / g.load), false, p) }
        p.style = Paint.Style.FILL; ink.label(if (g.reload >= 0f) "RICARICA" else "FUOCO", fx, fy + 4.5f * s, if (g.reload >= 0f) 9.5f else 13f, Color.WHITE, Paint.Align.CENTER, Theme.black, spacing = 0.06f)
        for (i in 0..1) { val r = top(i); ink.glass(r, 12 * s, Color.argb(176, 10, 16, 26)); ink.label(if (i == 0) "RICARICA" else "RIPONI", r.centerX(), r.centerY() + 3f * s, 8.5f, if (i == 0 && g.rounds < g.mag) Color.rgb(255, 214, 120) else Theme.TEXT_DIM, Paint.Align.CENTER, Theme.black, spacing = 0.04f) }
        // the other weapon
        val l = com.blazebaal.venice.jobs.Armory.rack; swap = if (ArmedRun.a == null && l != null) { val r = RectF(top(0).left, top(0).top - 44f * s, top(1).right, top(0).top - 10f * s); ink.glass(r, 12 * s, Color.argb(176, 10, 16, 26)); ink.label(if (g.arm.long) "PISTOLA" else (com.blazebaal.venice.core.Weapons.defs[l]?.name ?: "FUCILE").uppercase().take(18), r.centerX(), r.centerY() + 3f * s, 8.5f, Theme.TEXT, Paint.Align.CENTER, Theme.black, spacing = 0.04f); r } else null
        // your own boat, only once it has been hit
        if (ArmedRun.a != null && ArmedRun.sound < 0.99f) { val r = RectF(top(0).left, top(0).top - 13f * s, top(1).right, top(0).top - 8f * s); p.color = Color.argb(140, 10, 16, 26); c.drawRoundRect(r, 3f * s, 3f * s, p); p.color = if (ArmedRun.sound < 0.35f) Color.rgb(255, 84, 72) else Color.rgb(120, 220, 170); c.drawRoundRect(RectF(r.left, r.top, r.left + r.width() * ArmedRun.sound.coerceIn(0f, 1f), r.bottom), 3f * s, 3f * s, p) }
    }
    /** true: the touch is spent. The fire button leaves it free, so that the same finger can go on and aim */
    fun down(x: Float, y: Float): Boolean {
        if (!takes) return false; val g = ArmedRun.gun ?: return false; val d = hypot(x - fx, y - fy)
        if (!g.wanted) { if (d < fr * 1.2f) { ArmedRun.tapDraw = true; return true }; return false }
        if (d < fr * 1.25f) { ArmedRun.tapFire++; com.blazebaal.venice.jobs.RaidRun.held = true; return false }
        if (swap?.contains(x, y) == true) { com.blazebaal.venice.jobs.Armory.tapSwap = true; return true }
        if (top(0).contains(x, y)) { ArmedRun.tapReload = true; return true }; if (top(1).contains(x, y)) { ArmedRun.tapDraw = true; return true }
        return false
    }
}
