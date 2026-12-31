// The thumb's buttons of a gunfight: draw or put away, fire (keep the finger there and drag: it aims), reload, the rounds left, what
// your boat can still take, and the mark of a hit. Nothing lies over the view but that mark, for a moment. Where they stand: core/HudItems.
package com.blazebaal.venice.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.blazebaal.venice.jobs.ArmedRun
import kotlin.math.*

class ArmedHud(private val ink: Ink) {
    /** the gun has the thumb: nothing else of the police's is drawn there */
    val takes get() = ArmedRun.may
    private var s = 1f; private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val arc = RectF()
    /** [scale] px a dp, [w] x [h] the screen */
    fun draw(c: Canvas, scale: Float, w: Float, h: Float) {
        s = scale; val g = ArmedRun.gun ?: return
        // the mark of a hit: four short strokes round the middle, red for the engine
        val t = ArmedRun.hitT; if (t < 0.22f) { val k = 1f - t / 0.22f; p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f * s; p.strokeCap = Paint.Cap.ROUND; p.color = if (ArmedRun.hitMotor) Color.argb((235 * k).toInt(), 255, 92, 72) else Color.argb((220 * k).toInt(), 255, 255, 255); val r0 = (9f + 4f * (1f - k)) * s; val r1 = r0 + 8f * s; for (i in 0..3) { val q = PI.toFloat() / 4f + i * PI.toFloat() / 2f; c.drawLine(w / 2 + cos(q) * r0, h / 2 + sin(q) * r0, w / 2 + cos(q) * r1, h / 2 + sin(q) * r1, p) } }
        if (!takes) return
        if (!g.wanted) { Hud.at("fuoco") { out(c, it, s) }; return }
        Hud.at("fuoco") { fire(c, it, s, g.rounds, g.mag, if (g.reload >= 0f) g.reload / g.load else -1f, g.sinceShot < 0.09f, g.ready && g.rounds > 0, ArmedRun.sound) }
        Hud.at("ricarica") { small(it, s, "RICARICA", g.rounds < g.mag) }; Hud.at("riponi") { small(it, s, "RIPONI", false) }
        // what is fitted to it, each with its own key
        val A = com.blazebaal.venice.jobs.Armory; val at = com.blazebaal.venice.jobs.RaidRun.aimed; for (k in A.keys(g.arm)) if ((k.action == "reticle" || k.action == "zoom") == at) when (k.action) { "light" -> Hud.at("arma-light") { icon(c, it, s, k, A.lightOn) }; "laser" -> Hud.at("arma-laser") { icon(c, it, s, k, A.laserOn) }; "reticle" -> Hud.at("arma-reticle") { icon(c, it, s, k, A.reticleOn) }; else -> Hud.at("arma-zoom") { icon(c, it, s, k, A.lit(k, g.arm), String.format(java.util.Locale.ITALY, "%.0fx", A.zoomNow(g))) } }
        // the other weapon: the pistol, or the one you carry
        val l = com.blazebaal.venice.jobs.Armory.rack; if (ArmedRun.a == null && l != null) Hud.at("arma") { small(it, s, if (g.arm.long) "PISTOLA" else "CAMBIA", com.blazebaal.venice.jobs.Armory.changing) }
    }
    /** the gun is not out yet: one key */
    fun out(c: Canvas, r: RectF, s: Float) { val x = r.centerX(); val y = r.centerY(); val q = 40f * s; p.style = Paint.Style.FILL; p.color = Color.argb(226, 178, 40, 34); c.drawCircle(x, y, q, p); p.style = Paint.Style.STROKE; p.strokeWidth = 2f * s; p.color = Color.argb(200, 255, 190, 180); c.drawCircle(x, y, q, p); ink.label("ESTRAI", x, y + 4f * s, 12f, Color.WHITE, Paint.Align.CENTER, Theme.black, spacing = 0.06f) }
    /** the trigger: the rounds round it, one tick each, the reload running about it; [load] 0..1, below 0 not loading; [sound] what is left of your own boat */
    fun fire(c: Canvas, r: RectF, s: Float, rounds: Int, mag: Int, load: Float, hot: Boolean, can: Boolean, sound: Float) {
        val fx = r.centerX(); val fy = r.centerY(); val fr = 40f * s; p.style = Paint.Style.FILL
        p.color = if (hot) Color.argb(240, 255, 150, 70) else if (can) Color.argb(214, 150, 34, 30) else Color.argb(170, 60, 40, 44); c.drawCircle(fx, fy, fr * (if (hot) 0.94f else 1f), p); p.style = Paint.Style.STROKE; p.strokeWidth = 2f * s; p.color = Color.argb(if (can) 220 else 90, 255, 200, 190); c.drawCircle(fx, fy, fr, p)
        for (i in 0 until mag) { val q = -PI.toFloat() / 2f + (i + 0.5f) * 2f * PI.toFloat() / mag; p.strokeWidth = min(3.4f, 190f / mag) * s; p.strokeCap = Paint.Cap.ROUND; p.color = if (i < rounds) Color.rgb(255, 214, 120) else Color.argb(80, 255, 255, 255); c.drawLine(fx + cos(q) * (fr + 4f * s), fy + sin(q) * (fr + 4f * s), fx + cos(q) * (fr + 8f * s), fy + sin(q) * (fr + 8f * s), p) }
        if (load >= 0f) { p.strokeWidth = 4f * s; p.color = Color.rgb(255, 214, 120); arc.set(fx - fr * 0.8f, fy - fr * 0.8f, fx + fr * 0.8f, fy + fr * 0.8f); c.drawArc(arc, -90f, 360f * load, false, p) }
        p.style = Paint.Style.FILL; ink.label(if (load >= 0f) "RICARICA" else "FUOCO", fx, fy + 4.5f * s, if (load >= 0f) 9.5f else 13f, Color.WHITE, Paint.Align.CENTER, Theme.black, spacing = 0.06f)
        // your own boat, only once it has been hit
        if (sound < 0.99f) { arc.set(fx - 21f * s, fy + 15f * s, fx + 21f * s, fy + 20f * s); p.color = Color.argb(150, 10, 16, 26); c.drawRoundRect(arc, 3f * s, 3f * s, p); p.color = if (sound < 0.35f) Color.rgb(255, 84, 72) else Color.rgb(120, 220, 170); arc.right = arc.left + arc.width() * sound.coerceIn(0f, 1f); c.drawRoundRect(arc, 3f * s, 3f * s, p) }
    }
    private val dst = RectF()
    fun icon(c: Canvas, r: RectF, s: Float, k: com.blazebaal.venice.core.GunLook.Key, lit: Boolean, t: String = "") { ink.glass(r, r.width() / 2, if (lit) Color.argb(225, 24, 62, 112) else Color.argb(170, 10, 16, 26)); val q = r.width() * 0.21f; GunPics.of(k.file)?.let { b -> dst.set(r.left + q, r.top + q, r.right - q, r.bottom - q); p.style = Paint.Style.FILL; p.color = Color.WHITE; p.alpha = if (lit) 255 else 130; p.isFilterBitmap = true; c.drawBitmap(b, null, dst, p); p.alpha = 255 } ?: ink.label(k.name.take(5).uppercase(), r.centerX(), r.centerY() + 3f * s, 7.5f, Theme.TEXT, Paint.Align.CENTER, Theme.black)
        if (t.isNotEmpty()) ink.label(t, r.right - 2 * s, r.bottom + 1 * s, 9f, Color.rgb(255, 214, 120), Paint.Align.RIGHT, Theme.black) }
    fun small(r: RectF, s: Float, t: String, lit: Boolean) { ink.glass(r, 14 * s, Color.argb(190, 10, 16, 26)); ink.label(t, r.centerX(), r.centerY() + 3.4f * s, 9.5f, if (lit) Color.rgb(255, 214, 120) else Theme.TEXT, Paint.Align.CENTER, Theme.black, spacing = 0.04f) }
    /** true: the touch is spent. The fire button leaves it free, so that the same finger can go on and aim */
    fun down(x: Float, y: Float): Boolean {
        if (!takes) return false; val g = ArmedRun.gun ?: return false; val b = Hud.places["fuoco"]; val on = b != null && b.shown && hypot(x - b.cx, y - b.cy) < b.w / 2
        if (!g.wanted) { if (on) ArmedRun.tapDraw = true; return on }
        if (Hud.near("ricarica", x, y, 3 * s)) { ArmedRun.tapReload = true; return true }; if (Hud.near("riponi", x, y, 3 * s)) { ArmedRun.tapDraw = true; return true }
        for (k in com.blazebaal.venice.jobs.Armory.keys(g.arm)) if ((k.action == "reticle" || k.action == "zoom") == com.blazebaal.venice.jobs.RaidRun.aimed && Hud.near(k.hud, x, y, 2 * s)) { com.blazebaal.venice.jobs.Armory.press(k, g.arm); return true }
        if (ArmedRun.a == null && com.blazebaal.venice.jobs.Armory.rack != null && Hud.near("arma", x, y, 3 * s)) { com.blazebaal.venice.jobs.Armory.tapSwap = true; return true }
        if (on) { ArmedRun.tapFire++; com.blazebaal.venice.jobs.RaidRun.held = true }
        return false
    }
}
